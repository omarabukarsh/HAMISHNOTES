package com.hamishnotes.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** ناتج «مراجعة ذكية» المحفوظ لملف واحد. */
data class StudySaved(
    /** بصمة النص المظلل الذي صُنع منه. */
    val key: Int,
    val topics: List<StudyTopic>,
    /** أجوبة النموذج لكل جزء: التظليل الجديد وحده يُرسل إليه عند الإكمال. */
    val memo: Map<String, String> = emptyMap(),
    /** تعديل المستخدم لنقطة (نصها الأصلي ← نصها الجديد)، والفارغ محذوفة. يبقى بعد الإكمال. */
    val edits: Map<String, String> = emptyMap(),
    /** أسئلة أُضيفت تلقائيًا من قبل: ما حذفه المستخدم لا يعود. */
    val carded: Set<String> = emptySet(),
    /** نتيجة التحقق من الإنترنت لكل نقطة ظاهرة. */
    val checks: Map<String, StudyCheck> = emptyMap()
) {
    /** المواضيع بعد تعديلات المستخدم. */
    val shown: List<StudyTopic> by lazy {
        if (edits.isEmpty()) topics else topics.map { t ->
            t.copy(points = t.points.mapNotNull { p -> (edits[p] ?: p).ifBlank { null } })
        }.filter { it.points.isNotEmpty() || it.cards.isNotEmpty() }
    }

    fun json(): String = JSONObject().put("key", key).put("memo", JSONObject(memo)).put("edits", JSONObject(edits)).put("carded", JSONArray(carded.toList()))
        .put("checks", JSONArray(checks.values.map { JSONArray(listOf(it.point, it.verdict.name, it.quote, it.title, it.url, it.old, it.new)) }))
        .put("topics", JSONArray(topics.map { t ->
            JSONObject().put("t", t.title).put("p", JSONArray(t.points)).put("a", JSONArray(t.all))
                .put("c", JSONArray(t.cards.map { JSONArray(listOf(it.front, it.back)) }))
        })).toString()

    companion object {
        private fun strings(a: JSONArray) = List(a.length()) { a.getString(it) }
        private fun map(o: JSONObject) = o.keys().asSequence().associateWith { o.getString(it) }
        fun parse(s: String): StudySaved {
            val o = JSONObject(s)
            val ts = o.getJSONArray("topics")
            return StudySaved(
                o.getInt("key"),
                List(ts.length()) { i ->
                    val t = ts.getJSONObject(i)
                    val c = t.getJSONArray("c")
                    StudyTopic(t.getString("t"), strings(t.getJSONArray("p")), List(c.length()) { j -> c.getJSONArray(j).let { StudyCard(it.getString(0), it.getString(1)) } }, strings(t.getJSONArray("a")))
                },
                map(o.getJSONObject("memo")), map(o.getJSONObject("edits")), strings(o.getJSONArray("carded")).toSet(),
                o.getJSONArray("checks").let { a -> List(a.length()) { strings(a.getJSONArray(it)) } }
                    .associate { it[0] to StudyCheck(it[0], Verdict.valueOf(it[1]), it[2], it[3], it[4], it[5], it[6]) }
            )
        }
    }
}

/** يجيب من الذاكرة إن سُئل النموذج السؤال نفسه من قبل، ولا يفتح النموذج إلا عند أول سؤال جديد. */
class MemoLm(private val old: Map<String, String>, private val open: () -> StudyLm) : StudyLm {
    val used = LinkedHashMap<String, String>()
    private val lm by lazy { open() }
    override fun ask(prompt: String, maxChars: Int): String =
        used.getOrPut(prompt) { old[prompt] ?: lm.ask(prompt, maxChars) }
}

/** يشغّل «مراجعة ذكية» لملف واحد في كل مرة ويحفظ ناتجها. */
object StudyAi {
    var runningDoc by mutableStateOf<String?>(null)
        private set
    var progress by mutableStateOf(0f)
        private set
    /** ما اكتمل حتى الآن أثناء العمل. */
    var live by mutableStateOf<List<StudyTopic>>(emptyList())
        private set
    val failed = mutableStateMapOf<String, Boolean>()
    private val saved = mutableStateMapOf<String, StudySaved?>()
    private var job: Job? = null

    private fun prefs() = AppController.appContext.getSharedPreferences("study_ai", Context.MODE_PRIVATE)
    var auto by mutableStateOf(prefs().getBoolean("auto", false))
        private set
    var autoCards by mutableStateOf(prefs().getBoolean("auto_cards", false))
        private set
    /** التحقق من الإنترنت: مطفأ حتى يوافق المستخدم على ما يُرسل. */
    var web by mutableStateOf(prefs().getBoolean("web", false))
        private set
    var checking by mutableStateOf(false)
        private set
    fun setWebOn(on: Boolean) { web = on; prefs().edit().putBoolean("web", on).apply() }
    fun toggleAuto() { auto = !auto; prefs().edit().putBoolean("auto", auto).apply() }
    fun toggleAutoCards() { autoCards = !autoCards; prefs().edit().putBoolean("auto_cards", autoCards).apply() }

    fun file(ctx: Context, docId: String) = File(File(ctx.filesDir, "study"), "$docId.json")

    /** أقسام الملف كما في «مرتّب»، بلا تصفية ألوان. */
    fun sections(s: DocSession) = StudyGen.sections(Summary.display(s.allMarks(), true, s.summaryEdits, null, false) { "" })

    fun keyOf(sections: List<StudyGen.Section>) = sections.map { it.heading to it.units }.hashCode()

    fun result(docId: String): StudySaved? = saved.getOrPut(docId) {
        val f = file(AppController.appContext, docId)
        if (f.exists()) runCatching { StudySaved.parse(f.readText()) }.getOrNull() else null
    }

    private fun save(docId: String, r: StudySaved) {
        saved[docId] = r
        AppController.scope.launch(Dispatchers.IO) {
            runCatching {
                val f = file(AppController.appContext, docId).also { it.parentFile?.mkdirs() }
                val tmp = File(f.path + ".tmp")
                tmp.writeText(r.json())
                tmp.renameTo(f)
            }
        }
    }

    fun editPoint(docId: String, shown: String, text: String) {
        val r = result(docId) ?: return
        // نقطة عُدّلت من قبل: يبقى مفتاحها نصها الأصلي
        val origin = r.edits.entries.firstOrNull { it.value == shown }?.key ?: shown
        save(docId, r.copy(edits = r.edits + (origin to text.trim())))
    }

    /** يصنع المراجعة أو يكملها بما ظُلّل بعدها، ثم يتحقق منها إن فُعّل الإنترنت. */
    fun start(s: DocSession, sections: List<StudyGen.Section>, quiet: Boolean = false) = work(s.id, quiet) { open ->
        if (sections.isEmpty()) return@work
        val before = result(s.id)
        val lm = MemoLm(before?.memo.orEmpty(), open)
        val topics = withContext(Dispatchers.Default) {
            StudyGen(lm).run(sections, stop = { !isActive }) { all, p ->
                launch(Dispatchers.Main) { live = all; progress = p.coerceAtMost(0.99f) }
            }
        }
        val now = result(s.id)
        var r = StudySaved(keyOf(sections), topics, lm.used.toMap(), now?.edits.orEmpty(), now?.carded.orEmpty(), now?.checks.orEmpty())
        if (autoCards) {
            val fresh = topics.flatMap { it.cards }.filter { it.front !in r.carded }
            if (fresh.isNotEmpty()) s.addStudyCards(fresh)
            r = r.copy(carded = r.carded + fresh.map { it.front })
        }
        save(s.id, r)
        if (web) verify(s.id, open)
    }

    /** يتحقق من النقاط التي لم يُتحقق منها بعد. */
    fun check(s: DocSession) = work(s.id, false) { open -> verify(s.id, open) }

    private suspend fun verify(docId: String, open: () -> StudyLm) {
        val r = result(docId) ?: return
        checking = true
        progress = 0f
        val todo = r.shown.flatMap { t -> t.points.map { t.title to it } }.filter { (_, p) -> StudyGen.words(p) >= 4 && p !in r.checks }
        val src = SourceCheck(SourceCheck::http)
        var online = todo.isEmpty()
        for ((i, x) in todo.withIndex()) {
            val c = withContext(Dispatchers.IO) { src.check(object : StudyLm { override fun ask(prompt: String, maxChars: Int) = open().ask(prompt, maxChars) }, x.first, x.second) }
            online = online || src.reached
            // بلا اتصال: لا تُحفظ نتيجة، فيُعاد التحقق لاحقًا
            if (!online) break
            val cur = result(docId) ?: return
            save(docId, cur.copy(checks = cur.checks + (x.second to c)))
            progress = (i + 1f) / todo.size
        }
        if (!online) AppController.say(MsgKind.ERROR, L("لا اتصال بالمصادر الآن. تحقق من الإنترنت ثم أعد المحاولة.", "Can’t reach the sources now. Check your connection and try again."))
    }

    /** يطبق التصحيح على النقطة، وعلى نص الملخص والبطاقات التي أُخذت منها. ملف PDF نفسه لا يتغير. */
    fun fix(s: DocSession, c: StudyCheck) {
        val r = result(s.id) ?: return
        val done = c.copy(verdict = Verdict.OK)
        if (c.old.isEmpty()) {
            val text = c.quote.trim()
            editPoint(s.id, c.point, text)
            result(s.id)?.let { save(s.id, it.copy(checks = it.checks - c.point + (text to done.copy(point = text)))) }
            return
        }
        val point = SourceCheck.replace(c.point, c.old, c.new)
        // الموضع الذي جاءت منه النقطة: أقرب نص مظلل فيه الرقم نفسه
        val mark = s.allMarks().filter { SourceCheck.replace(it.text, c.old, c.new) != it.text }.maxByOrNull { StudyGen.ground(c.point, it.text) }
            ?.takeIf { StudyGen.ground(c.point, it.text) >= 0.7 }
        if (mark != null) {
            // الجملة وحدها: الرقم نفسه قد يكون صحيحًا في جملة أخرى
            val sentence = StudyGen.sentences(mark.text).filter { SourceCheck.replace(it, c.old, c.new) != it }.maxByOrNull { StudyGen.ground(c.point, it) }
            if (sentence != null) s.updateMarkText(mark.id, mark.text.replaceFirst(sentence, SourceCheck.replace(sentence, c.old, c.new)))
        }
        s.customCards.filter { StudyGen.ground(it.back, c.point) >= 0.8 && StudyGen.ground(c.point, it.front + " " + it.back) >= 0.6 }.forEach {
            val b = SourceCheck.replace(it.back, c.old, c.new)
            if (b != it.back) s.updateCustomCard(it.id, it.front, b)
        }
        save(s.id, r.copy(edits = r.edits + ((r.edits.entries.firstOrNull { it.value == c.point }?.key ?: c.point) to point), checks = r.checks - c.point + (point to done.copy(point = point))))
        AppController.say(MsgKind.DONE, if (mark != null) L("صُحّح في الملخص والمراجعة", "Corrected in the summary and the review") else L("صُحّح في المراجعة", "Corrected in the review"))
    }

    /** المستخدم يرى أن نقطته صحيحة. */
    fun dismiss(docId: String, c: StudyCheck) {
        val r = result(docId) ?: return
        save(docId, r.copy(checks = r.checks + (c.point to StudyCheck(c.point, Verdict.UNKNOWN))))
    }

    private fun work(docId: String, quiet: Boolean, f: suspend kotlinx.coroutines.CoroutineScope.(open: () -> StudyLm) -> Unit) {
        if (job?.isActive == true) return
        runningDoc = docId
        progress = 0f
        live = emptyList()
        failed.remove(docId)
        var model: StudyModel? = null
        job = AppController.scope.launch {
            try {
                f { model ?: StudyModel.open(AppController.appContext).also { model = it } }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                if (!quiet) failed[docId] = true
            } finally {
                withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Default) { model?.close() }
                runningDoc = null
                checking = false
                live = emptyList()
            }
        }
    }

    fun stop() { job?.cancel() }
}
