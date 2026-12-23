package com.hamishnotes.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * ترتيب الملخص بالذكاء الاصطناعي. النتيجة تُحفظ منفصلة لكل مستند، والملخص الأصلي لا يتغير أبدًا.
 */
object AiOrganizer {
    /** حالة الترتيب الجاري (واحد فقط في كل مرة). */
    var runningDoc by mutableStateOf<String?>(null)
        private set
    var stepText by mutableStateOf("")
        private set
    var partial by mutableStateOf("")
        private set
    var stepFraction by mutableStateOf(0f)
        private set
    fun cancelRunning() { job?.cancel() }
    private var job: Job? = null

    /** النتائج المحفوظة (تُحمَّل عند الطلب). */
    private val results = mutableStateMapOf<String, String>()

    private fun file(docId: String) = File(File(AppController.appContext.filesDir, "ai").also { it.mkdirs() }, "$docId.txt")

    fun result(docId: String): String? {
        if (!results.containsKey(docId)) {
            val f = file(docId)
            results[docId] = if (f.exists()) f.readText() else ""
        }
        return results[docId]?.takeIf { it.isNotBlank() }
    }

    fun save(docId: String, text: String) {
        results[docId] = text
        AppController.scope.launch(Dispatchers.IO) {
            val f = file(docId)
            if (text.isBlank()) f.delete() else f.writeText(text)
        }
    }

    /**
     * يحوّل الملخص المرتّب بالذكاء الاصطناعي إلى أجزاء ملخص (عناوين، فقرات، جداول)
     * بنفس قواعد عرضه في الدرج، ليُحفظ PDF بنفس شكل ملفات الملخص الأخرى.
     */
    /** يفصل **المهم** عن النص: (النص بدون النجوم، الأجزاء المهمة). */
    fun boldParts(s: String): Pair<String, List<String>> {
        if (!s.contains("**")) return Pair(s, emptyList())
        val em = ArrayList<String>()
        val sb = StringBuilder()
        val parts = s.split("**")
        parts.forEachIndexed { k, part ->
            if (k % 2 == 1 && k < parts.lastIndex) em.add(part)
            sb.append(part)
        }
        return Pair(sb.toString(), em.filter { it.isNotBlank() })
    }

    fun toBlocks(text: String): List<SBlock> {
        val out = ArrayList<SBlock>()
        val lines = text.lines()
        var i = 0
        while (i < lines.size) {
            val l = lines[i].trim()
            when {
                l.isEmpty() -> {}
                l.startsWith("## ") -> out.add(SHeading(l.removePrefix("## ").trim(), emptyList(), "ai$i"))
                l.startsWith("# ") -> out.add(SHeading(l.removePrefix("# ").trim(), emptyList(), "ai$i"))
                l.contains(" | ") -> {
                    val start = i
                    val rows = ArrayList<List<String>>()
                    while (i < lines.size && lines[i].contains(" | ")) {
                        rows.add(lines[i].trim().replace("**", "").split(" | ").map { it.trim() })
                        i++
                    }
                    i--
                    out.add(STable(rows, emptyList(), "ai$start", header = true))
                }
                l.startsWith("- ") -> { val (tx, em) = boldParts("•  " + l.removePrefix("- ").trim()); out.add(SPara(tx, em, emptyList(), "ai$i")) }
                else -> { val (tx, em) = boldParts(l); out.add(SPara(tx, em, emptyList(), "ai$i")) }
            }
            i++
        }
        return out
    }

    /** ينظّف مخرجات النموذج إلى صيغة العرض: عناوين، نقاط، جداول بـ " | ". */
    /** النماذج تكتب أحيانًا رموز LaTeX مثل $\\beta$ و $\\rightarrow$: تُحوّل إلى رموزها. */
    fun latex(s: String): String {
        if (!s.contains('$') && !s.contains('\\')) return s
        val map = mapOf(
            "\\beta" to "β", "\\alpha" to "α", "\\gamma" to "γ", "\\delta" to "δ", "\\mu" to "µ",
            "\\rightarrow" to "→", "\\to" to "→", "\\leftarrow" to "←", "\\uparrow" to "↑", "\\downarrow" to "↓",
            "\\approx" to "≈", "\\ge" to "≥", "\\geq" to "≥", "\\le" to "≤", "\\leq" to "≤", "\\times" to "×",
            "\\pm" to "±", "\\%" to "%", "\\frac{1}{2}" to "½"
        )
        var out = Regex("\\$([^$\\n]{1,40})\\$").replace(s) { m ->
            var x = m.groupValues[1]
            map.entries.sortedByDescending { it.key.length }.forEach { (k, v) -> x = x.replace(k, v) }
            x.replace(Regex("_\\{([^}]*)\\}"), "$1").replace("{", "").replace("}", "").trim()
        }
        map.entries.sortedByDescending { it.key.length }.forEach { (k, v) -> out = out.replace(k, v) }
        return out
    }

    fun clean(raw: String): String {
        val lines = latex(raw).replace("```", "").lines().map { it.trimEnd() }
        val out = ArrayList<String>()
        for (l0 in lines) {
            var l = l0.replace("**", "").replace("__", "")
            val t = l.trim()
            // سطر فاصل في جداول markdown مثل |---|---|
            if (t.isNotEmpty() && t.all { it == '|' || it == '-' || it == ':' || it == ' ' }) continue
            if (t.startsWith("|") && t.endsWith("|") && t.length > 2) {
                l = t.removePrefix("|").removeSuffix("|").split("|").joinToString(" | ") { it.trim() }
            }
            if (t.startsWith("* ") || t.startsWith("• ")) l = "- " + t.substring(2)
            out.add(l)
        }
        return out.joinToString("\n").replace(Regex("\n{3,}"), "\n\n").trim()
    }

    // ---------- المتابعة: ما رُتّب من التمييزات (معرّف التمييز ← نصه عند الترتيب) ----------

    private fun doneFile(docId: String) = File(File(AppController.appContext.filesDir, "ai").also { it.mkdirs() }, "$docId.done.json")
    private val doneCache = HashMap<String, Map<String, String>>()

    /** عدد التمييزات الجديدة منذ آخر ترتيب (للعرض). */
    val pendingCount = mutableStateMapOf<String, Int>()

    fun processed(docId: String): Map<String, String> = doneCache.getOrPut(docId) {
        try {
            val f = doneFile(docId)
            if (!f.exists()) emptyMap() else {
                val o = org.json.JSONObject(f.readText())
                o.keys().asSequence().associateWith { o.getString(it) }
            }
        } catch (t: Throwable) {
            emptyMap()
        }
    }

    private fun setProcessed(docId: String, m: Map<String, String>) {
        doneCache[docId] = m
        AppController.scope.launch(Dispatchers.IO) {
            try {
                val f = doneFile(docId)
                if (m.isEmpty()) f.delete() else f.writeText(org.json.JSONObject(m).toString())
            } catch (t: Throwable) {
            }
        }
    }

    /** هل الإكمال ممكن: يوجد ملخص مرتّب ومعروف ما رُتّب منه. */
    fun canContinue(docId: String) = result(docId) != null && processed(docId).isNotEmpty()

    /** التمييزات الجديدة، أو الجزء الذي أضيف إلى تمييز قديم، منذ آخر ترتيب. */
    fun pendingMarks(s: DocSession): List<TextMark> {
        val done = processed(s.id)
        return s.allMarks().filter { it.image == null }.mapNotNull { m ->
            val old = done[m.id]
            when {
                old == null -> m
                old == m.text -> null
                old.isNotBlank() && m.text.contains(old) -> m.copy(text = m.text.replace(old, "").trim()).takeIf { it.text.isNotBlank() }
                else -> m
            }
        }
    }

    fun refreshPending(s: DocSession) {
        pendingCount[s.id] = if (canContinue(s.id)) pendingMarks(s).size else 0
    }

    private fun notesOf(marks: List<TextMark>): String =
        Summary.plainText("", Summary.display(marks, true, SummaryEdits(), null, false) { AppController.labelOf(it) })

    /** هل الإكمال التلقائي مفعّل (بعد التظليل الجديد). */
    var autoContinue by mutableStateOf(prefs().getBoolean("auto_continue", false))
        private set
    fun toggleAutoContinue(on: Boolean) { autoContinue = on; prefs().edit().putBoolean("auto_continue", on).apply() }

    /** بطاقات مراجعة تلقائية بالذكاء الاصطناعي من النصوص المظللة. */
    var autoCards by mutableStateOf(prefs().getBoolean("auto_cards", true))
        private set
    fun toggleAutoCards(on: Boolean) { autoCards = on; prefs().edit().putBoolean("auto_cards", on).apply() }

    /** خريطة ذهنية تلقائية: تُبنى وتُحفظ بعد كل ترتيب أو إكمال للملخص (الأقسام الجديدة فقط). */
    var autoMindMap by mutableStateOf(prefs().getBoolean("auto_mindmap", true))
        private set
    fun toggleAutoMindMap(on: Boolean) { autoMindMap = on; prefs().edit().putBoolean("auto_mindmap", on).apply() }

    /** بصمات نقاط الملخص التي صُنعت لها بطاقات: لا تُصنع لها بطاقات ثانية عند إضافة تظليل جديد. */
    private fun cardedFile(docId: String) = File(File(AppController.appContext.filesDir, "ai/cards").also { it.mkdirs() }, "$docId.txt")
    private fun loadCarded(docId: String): MutableSet<String> = try {
        val f = cardedFile(docId)
        if (f.exists()) f.readLines().filter { it.isNotBlank() }.toMutableSet() else HashSet()
    } catch (t: Throwable) {
        HashSet()
    }
    private fun saveCarded(docId: String, set: Set<String>) {
        try { cardedFile(docId).writeText(set.joinToString("\n")) } catch (t: Throwable) {}
    }
    private fun pointKey(line: String): String =
        AiStructure.hash(line.replace("**", "").lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim())

    private fun prefs() = AppController.appContext.getSharedPreferences("mynotes_ai", Context.MODE_PRIVATE)

    private fun normHead(h: String) = h.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    /** يدمج ملخص التمييزات الجديدة في الملخص القائم: تحت نفس العنوان إن وُجد، وإلا في آخره. */
    /**
     * يضيف محتوى قسم إلى قسم موجود: ما تحت عنوان فرعي «## » موجود يُضاف في آخر ذلك العنوان الفرعي،
     * والعنوان الفرعي الجديد وما بلا عنوان فرعي يُضاف في آخر القسم.
     */
    private fun mergeSubs(target: MutableList<String>, addition: List<String>) {
        // أجزاء الإضافة: (عنوان فرعي أو null، أسطره)
        val chunks = ArrayList<Pair<String?, MutableList<String>>>()
        chunks.add(null to ArrayList())
        for (l in addition) if (l.trim().startsWith("## ")) chunks.add(l.trim() to ArrayList()) else chunks.last().second.add(l)
        for ((sub, lines) in chunks) {
            val content = lines.joinToString("\n").trim()
            while (target.isNotEmpty() && target.last().isBlank()) target.removeAt(target.lastIndex)
            if (sub == null) {
                if (content.isNotEmpty()) target.add(content)
                continue
            }
            val at = target.indexOfFirst { it.trim().startsWith("## ") && normHead(it.trim().removePrefix("## ")) == normHead(sub.removePrefix("## ")) }
            if (at < 0) {
                target.add("")
                target.add(sub)
                if (content.isNotEmpty()) target.add(content)
            } else if (content.isNotEmpty()) {
                // نهاية العنوان الفرعي: قبل العنوان الفرعي التالي أو آخر القسم
                var end = target.size
                for (k in at + 1 until target.size) if (target[k].trim().startsWith("## ")) { end = k; break }
                while (end > at + 1 && target[end - 1].isBlank()) end--
                target.add(end, content)
            }
        }
        target.add("")
    }

    fun merge(existing: String, addition: String): String {
        fun sections(text: String): MutableList<Pair<String?, MutableList<String>>> {
            val out = ArrayList<Pair<String?, MutableList<String>>>()
            out.add(null to ArrayList<String>())
            for (l in text.lines()) {
                if (l.trim().startsWith("# ")) out.add(l.trim() to ArrayList<String>()) else out.last().second.add(l)
            }
            return out
        }
        val base = sections(existing)
        for ((h, body) in sections(addition)) {
            val content = body.joinToString("\n").trim()
            if (h == null) {
                if (content.isNotEmpty()) base.last().second.addAll(listOf("", content))
                continue
            }
            val match = base.firstOrNull { it.first != null && normHead(it.first!!.removePrefix("# ")) == normHead(h.removePrefix("# ")) }
            if (match != null) {
                mergeSubs(match.second, body)
            } else {
                base.add(h to mutableListOf<String>().apply { if (content.isNotEmpty()) add(content); add("") })
            }
        }
        return base.joinToString("\n") { (h, body) ->
            (if (h != null) h + "\n" else "") + body.joinToString("\n")
        }.replace(Regex("\n{3,}"), "\n\n").trim()
    }

    /** ترتيب كامل للملخص (append = false) أو إكمال بالتمييزات الجديدة فقط (append = true). */
    fun start(s: DocSession, notes: String) = organize(s, notes, append = false, asked = s.allMarks())

    /** ترتيب كامل تلقائي (أول مرة، أو بعد حذف تظليل)، بهدوء. */
    fun startAuto(s: DocSession) {
        val marks = s.allMarks()
        if (marks.isEmpty()) return
        organize(s, notesOf(marks), append = false, asked = marks, quiet = true)
    }

    /**
     * ما يلزم تلقائيًا: "full" = لا ملخص بعد، أو ملخص قديم، أو حُذف تظليل منذ آخر ترتيب؛
     * "continue" = تظليل جديد فقط؛ null = لا شيء.
     */
    fun autoMode(s: DocSession): String? {
        if (!canContinue(s.id)) return "full"
        val ids = s.allMarks().map { it.id }.toSet()
        if (processed(s.id).keys.any { it !in ids }) return "full"
        return if (pendingMarks(s).isNotEmpty()) "continue" else null
    }

    /** يكمل الملخص المرتّب بما ظُلّل بعده. */
    fun continueSummary(s: DocSession, quiet: Boolean = false) {
        if (!canContinue(s.id)) return
        val news = pendingMarks(s)
        if (news.isEmpty()) {
            if (!quiet) AppController.say(MsgKind.TIP, L("لا توجد تظليلات جديدة", "No new highlights"))
            return
        }
        organize(s, notesOf(news), append = true, asked = news, quiet = quiet)
    }

    // ---------- ذاكرة الأجزاء المرتّبة (لإعادة الترتيب السريعة) ----------

    private fun memoFile(docId: String) = File(File(AppController.appContext.filesDir, "ai/memo").also { it.mkdirs() }, "$docId.json")

    private fun loadMemo(docId: String): MutableMap<String, String> = try {
        val f = memoFile(docId)
        if (!f.exists()) HashMap() else {
            val o = org.json.JSONObject(f.readText())
            o.keys().asSequence().associateWith { o.getString(it) }.toMutableMap()
        }
    } catch (t: Throwable) {
        HashMap()
    }

    private fun saveMemo(docId: String, m: Map<String, String>) {
        try {
            // حد أعلى حتى لا يكبر الملف بلا نهاية
            val keep = if (m.size > 600) m.entries.toList().takeLast(600).associate { it.toPair() } else m
            memoFile(docId).writeText(org.json.JSONObject(keep).toString())
        } catch (t: Throwable) {
        }
    }

    private fun organize(s: DocSession, notes: String, append: Boolean, asked: List<TextMark>, quiet: Boolean = false) {
        // الصور المقصوصة تبقى في «مرتّب»؛ النموذج يرتب النص فقط
        var marks = asked.filter { it.image == null }
        if (job?.isActive == true) return
        if (!Ai.ready || marks.isEmpty() || notes.isBlank()) return
        val docId = s.id
        val budget = if (notes.count { it in '؀'..'ۿ' } > notes.length / 4) 1300 else 2400
        val explicit = !quiet
        // ما رُتّب: نص كل تمييز كما هو الآن (للتمييز الذي أضيف إليه نص: نصه الكامل)
        fun textsNow() = s.allMarks().filter { m -> marks.any { it.id == m.id } }.associate { it.id to it.text }
        var snapshot = textsNow()
        val before = if (append) result(docId) ?: "" else ""
        runningDoc = docId
        partial = ""
        stepFraction = 0f
        job = AppController.scope.launch {
            val done = ArrayList<Triple<String?, String?, String>>()
            val cards = ArrayList<Pair<String, String>>()
            // ذاكرة الأجزاء: ما لم يتغير لا يُعاد إرساله للنموذج
            val memo = withContext(Dispatchers.IO) { loadMemo(docId) }
            // نقاط سبق أن صُنعت لها بطاقات (إكمال الملخص لا يعيد صنعها)؛ الترتيب الكامل من جديد يبدأ بذاكرة فارغة
            val carded = withContext(Dispatchers.IO) { if (append) loadCarded(docId) else HashSet() }
            if (!append) {
                // ما يُحفظ أثناء الكتابة ملخص ناقص إن أُغلق التطبيق: لا إكمال عليه، بل يُعاد الترتيب (والذاكرة تجعله سريعًا)
                setProcessed(docId, emptyMap())
            }
            val gen = StudyGen { p, n -> Ai.ask(p, n) }
            fun shown(extra: Triple<String?, String?, String>? = null): String {
                val cur = AiStructure.assemble(if (extra == null) done else done + extra)
                return if (append) merge(before, cur) else cur
            }
            try {
                // الصفحات التي فيها تمييزات تُقرأ إن لم تكن مقروءة: منها تُؤخذ عناوين المحاضرة ورؤوس الجداول
                stepText = L("جارٍ قراءة صفحات المستند…", "Reading the document pages…")
                marks.map { it.page }.distinct().forEach { p -> if (s.ocr[p] == null) s.ocrPage(p) }
                // القراءة المحسّنة لصفحات التظليل قبل تحميل النموذج: عربية الصور والأعمدة والجداول والأسهم
                val pages = marks.map { it.page }.distinct().sorted()
                val unread = pages.filter { s.richOf(it) == null }
                unread.forEachIndexed { k, pg ->
                    stepText = L("قراءة محسّنة لصفحات التظليل (${k + 1} من ${unread.size})", "Enhanced reading of highlighted pages (${k + 1} of ${unread.size})")
                    s.readForAi(pg)
                }
                // القراءة قد حسّنت نص تمييزات جديدة: نأخذ نصها الحالي (والجزء المضاف إلى تمييز قديم يبقى جزءًا)
                val now = s.allMarks().associateBy { it.id }
                marks = marks.mapNotNull { m -> if (m.text == snapshot[m.id]) now[m.id] else m }
                snapshot = textsNow()
                marks = marks.map { s.forAi(it) }
                if (marks.isEmpty()) return@launch
                // بنية الموضوع من الإنترنت (اختياري، الضغط الصريح فقط): لمعرفة العناوين الرئيسية والفرعية
                val web = if (explicit && WebOutline.enabled) {
                    stepText = L("جارٍ البحث عن بنية الموضوع في الإنترنت…", "Looking up the topic outline online…")
                    try {
                        val firstHead = s.outlineEntries().firstOrNull()?.title
                        WebOutline.levels(docId, listOfNotNull(WebOutline.topicFrom(s.title), firstHead))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        emptyMap()
                    }
                } else emptyMap()
                val parts = AiStructure.parts(s, marks, budget, web)
                parts.forEachIndexed { i, p ->
                    stepFraction = i / parts.size.toFloat()
                    stepText = when {
                        append -> L("جارٍ إكمال الملخص بالتظليل الجديد…", "Adding new highlights to the summary…")
                        else -> L("جارٍ الترتيب: ${p.sub ?: p.title ?: "…"} (${i + 1} من ${parts.size})", "Organizing: ${p.sub ?: p.title ?: "…"} (${i + 1} of ${parts.size})")
                    }
                    // الترتيب بالعناوين والجداول، والنموذج يقسم النقاط الطويلة إلى نقاط أقصر ويكتب عنوانًا لما لا عنوان له، بلا فقد معلومة
                    val body = AiStructure.emphasize(p.table ?: rephrase(AiStructure.fallback(p.notes), gen, memo), p.emphasis)
                    val title = p.title ?: if (p.sub != null || p.table != null || AiStructure.trivial(p)) null else {
                        val key = "title:" + AiStructure.hash(Ai.version + "|" + p.notes)
                        memo[key]?.ifEmpty { null } ?: if (key in memo) null else gen.title(p.notes).also { memo[key] = it ?: "" }
                    }
                    done.add(Triple(title, p.sub, body))
                    partial = shown()
                    // حفظ تدريجي: ما كتبه الذكاء يبقى إن أُغلق التطبيق في منتصف العمل
                    save(docId, partial)
                    withContext(Dispatchers.IO) { saveMemo(docId, memo) }
                    if (autoCards) {
                        // ما صُنعت له بطاقات من قبل لا يُعاد عند الإكمال
                        val fresh = body.lines().filter { it.isNotBlank() && pointKey(it) !in carded }
                        carded.addAll(fresh.map { pointKey(it) })
                        if (fresh.isNotEmpty()) {
                            stepText = L("جارٍ إعداد بطاقات المراجعة…", "Making review cards…")
                            val h = listOfNotNull(title?.let { "# $it" }, p.sub?.let { "## $it" })
                            // جدول أُضيفت إليه صفوف: يُعاد كاملًا برأسه، والمكرر يُحذف
                            cards.addAll(cardsFrom((h + if (p.table != null) body.lines() else fresh).joinToString("\n"), memo) { q, n -> Ai.ask(q, n) })
                        }
                    }
                }
                if (autoCards) withContext(Dispatchers.IO) { saveCarded(docId, carded) }
                val finalCards = AiStructure.dedupeCards(cards)
                cards.clear()
                cards.addAll(finalCards)
                withContext(Dispatchers.IO) { saveMemo(docId, memo) }
                save(docId, shown())
                setProcessed(docId, if (append) processed(docId) + snapshot else snapshot)
                if (autoCards) s.putAiCards(cards, replace = !append)
                refreshPending(s)
                // خريطة ذهنية تلقائية: تُبنى وتُحفظ الآن (الأقسام التي تغيرت فقط)، فتفتح فورًا
                if (autoMindMap) {
                    stepText = L("جارٍ بناء الخريطة الذهنية…", "Building the mind map…")
                    try {
                        val n = putMap(s, result(docId) ?: "", replace = !append)
                        if (n > 0) AppController.say(MsgKind.DONE, L("أُضيفت $n نقطة إلى الخريطة الذهنية", "$n points added to the mind map"))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                    }
                }
                if (explicit && WebOutline.enabled) AppController.say(MsgKind.DONE,
                    if (web.isNotEmpty()) L("استُعملت بنية الموضوع «${WebOutline.lastTopic ?: ""}» من ويكيبيديا لترتيب العناوين", "Used the outline of “${WebOutline.lastTopic ?: ""}” from Wikipedia to order headings")
                    else L("لم تُوجد بنية للموضوع في الإنترنت (أو لا اتصال)؛ رُتّب من الملف وحده", "No online outline found (or no connection); organized from the file only")
                )
                AppController.say(MsgKind.DONE,
                    when {
                        append && cards.isNotEmpty() -> L("أُكمل الملخص وأُضيفت ${cards.size} بطاقة مراجعة", "Summary updated, ${cards.size} review cards added")
                        append -> L("أُكمل الملخص بالتظليل الجديد", "Summary updated with new highlights")
                        cards.isNotEmpty() -> L("اكتمل ترتيب الملخص و${cards.size} بطاقة مراجعة. راجعها قبل الاعتماد عليها", "Summary organized with ${cards.size} review cards. Review before relying on them")
                        else -> L("اكتمل ترتيب الملخص. راجعه قبل الاعتماد عليه", "Summary organized. Review it before relying on it")
                    }
                )
            } catch (e: CancellationException) {
                // ترتيب كامل لم يكتمل: يُحفظ ما كُتب، ولا يُعرف ما رُتّب فيُطفأ الإكمال حتى يُعاد الترتيب
                withContext(NonCancellable + Dispatchers.IO) { saveMemo(docId, memo) }
                if (!append && done.isNotEmpty()) {
                    save(docId, shown())
                    setProcessed(docId, emptyMap())
                }
            } catch (t: Throwable) {
                if (!quiet) AppController.say(MsgKind.ERROR,
                    L("تعذر تشغيل النموذج. أغلق تطبيقات أخرى لتحرير الذاكرة ثم أعد المحاولة.", "Could not run the model. Close other apps to free memory and try again.")
                )
            } finally {
                runningDoc = null
                stepText = ""
                partial = ""
            }
        }
    }

    /**
     * بطاقات من ملخص: صفوف الجداول ونقاط «بند: تفصيل» بالكود، ولكل نقطة أخرى سؤال من النموذج جوابه منسوخ منها.
     * كل بطاقة تُفحص مقابل نصها ويُحذف المكرر. [memo] = أجوبة سابقة للنقاط نفسها.
     */
    suspend fun cardsFrom(
        text: String, memo: MutableMap<String, String> = HashMap(), onStep: (Float) -> Unit = {}, ask: suspend (String, Int) -> String
    ): List<Pair<String, String>> {
        class Group(val head: String?, val lines: List<String>)
        val gen = StudyGen(ask)
        val byCode = ArrayList<Pair<String, String>>()
        val groups = ArrayList<Group>()
        var h1: String? = null
        var h2: String? = null
        val pts = ArrayList<String>()
        val table = ArrayList<String>()
        fun close() {
            if (table.isNotEmpty()) byCode.addAll(AiStructure.tableCards(table.joinToString("\n"), table.size >= 2, h2 ?: h1))
            table.clear()
            if (pts.isNotEmpty()) groups.add(Group(h2 ?: h1, pts.toList()))
            pts.clear()
        }
        for (raw in text.lines()) {
            val l = raw.trim()
            if (table.isNotEmpty() && !l.contains(" | ")) close()
            when {
                l.isEmpty() -> {}
                l.startsWith("## ") -> { close(); h2 = l.removePrefix("## ").trim() }
                l.startsWith("# ") -> { close(); h1 = l.removePrefix("# ").trim(); h2 = null }
                l.contains(" | ") -> table.add(l)
                else -> {
                    val c = AiStructure.keyedCards(listOf("- " + l.removePrefix("- ").removePrefix("• ").trim()), h2 ?: h1)
                    if (c.isNotEmpty()) byCode.addAll(c) else pts.add(l.removePrefix("- ").removePrefix("• ").replace("**", "").trim())
                }
            }
        }
        close()
        val made = ArrayList<Pair<String, String>>()
        val total = groups.sumOf { it.lines.size }.coerceAtLeast(1)
        var n = 0
        for (g in groups) {
            val src = (listOfNotNull(g.head?.let { "## $it" }) + g.lines.map { "- $it" }).joinToString("\n")
            g.lines.forEachIndexed { i, line ->
                onStep(n++ / total.toFloat())
                if (StudyGen.words(line) < 4) return@forEachIndexed
                StudyGen.definition(line, src)?.let { made.add(it); return@forEachIndexed }
                val key = "card2:" + AiStructure.hash(Ai.version + "|" + g.lines.subList((i - 2).coerceAtLeast(0), (i + 2).coerceAtMost(g.lines.size)).joinToString("\n") + "|" + line)
                val old = memo[key]
                val c = if (old != null) old.split('\t').takeIf { it.size == 2 }?.let { it[0] to it[1] } else {
                    suspend fun written(alone: Boolean) = gen.card(g.lines, i, alone)
                        ?.let { (q, a) -> AiStructure.arabicQuestion(q, a) to a }?.takeIf { (q, a) -> AiStructure.cardOk(q, a, src) }
                    // لا سؤال مقبولًا من النموذج: النقطة التي فيها رقم تصير «أكمل الفراغ»، وغيرها يُسأل عنها مرة ثانية
                    written(false) ?: StudyGen.gap(line) ?: written(true)
                }
                if (old == null) memo[key] = c?.let { (q, a) -> q.replace('\t', ' ') + "\t" + a.replace('\t', ' ') } ?: ""
                c?.let { made.add(it) }
            }
        }
        return AiStructure.dedupeCards(made + byCode)
    }

    /** ما تصنعه الآن شاشة البطاقات أو الخريطة: "cards" أو "map"، وإلا null. */
    var making by mutableStateOf<String?>(null)
        private set

    /** يمكن صنع البطاقات والخريطة الآن: نموذج جاهز، وتظليل في الملف، ولا عمل آخر جارٍ. */
    fun canMake(s: DocSession): Boolean =
        Ai.ready && runningDoc == null && s.allMarks().any { it.image == null && it.text.isNotBlank() }

    /**
     * النص الذي تُصنع منه البطاقات والخريطة: الملخص المرتّب ومعه التظليل الجديد بعده،
     * أو (قبل أي ترتيب) التظليل نفسه تحت عناوين المستند، بلا نموذج.
     */
    private suspend fun source(s: DocSession): String {
        val ready = result(s.id)
        val marks = (if (ready == null) s.allMarks() else if (canContinue(s.id)) pendingMarks(s) else emptyList()).filter { it.image == null && it.text.isNotBlank() }
        if (marks.isEmpty()) return ready ?: ""
        marks.map { it.page }.distinct().forEach { p -> if (s.ocr[p] == null) s.ocrPage(p) }
        val text = marks.joinToString(" ") { it.text }
        val budget = if (text.count { it in '؀'..'ۿ' } > text.length / 4) 1300 else 2400
        val raw = AiStructure.assemble(AiStructure.parts(s, marks.map { s.forAi(it) }, budget).map { p -> Triple(p.title, p.sub, p.table ?: AiStructure.fallback(p.notes)) })
        return if (ready == null) raw else merge(ready, raw)
    }

    /** النقاط الطويلة تُعاد صياغتها نقاطًا أقصر، وما لم يجتز الفحص يبقى بكلماته. */
    private suspend fun rephrase(body: String, gen: StudyGen, memo: MutableMap<String, String>): String = body.lines().flatMap { l ->
        if (l.contains(" | ") || !l.trim().startsWith("- ") || StudyGen.words(l) < 17) return@flatMap listOf(l)
        val key = "split:" + AiStructure.hash(Ai.version + "|" + l)
        val pad = l.takeWhile { it == ' ' }
        (memo[key] ?: gen.split(l.trim().removePrefix("- ")).joinToString("\n").also { memo[key] = it }).lines().map { "$pad- $it" }
    }.joinToString("\n")

    // ---------- تعديل الملخص بتعليمات، وتصحيحه من المصادر ----------

    /** الملخص قبل آخر تعديل أو تصحيح (للتراجع). */
    private val undo = mutableStateMapOf<String, String>()
    fun canUndo(docId: String) = undo[docId] != null
    fun undoEdit(docId: String) { undo.remove(docId)?.let { save(docId, it) } }
    private fun edited(docId: String, before: String, after: String) { undo[docId] = before; save(docId, after) }

    private suspend fun translator(text: String): Pair<suspend (String) -> String, () -> Unit> {
        val tr = Translate.client(text)
        suspend fun <T> com.google.android.gms.tasks.Task<T>.get(): T = kotlinx.coroutines.suspendCancellableCoroutine { k ->
            addOnSuccessListener { k.resumeWith(Result.success(it)) }.addOnFailureListener { k.resumeWith(Result.failure(it)) }
        }
        try { tr.downloadModelIfNeeded().get() } catch (t: Throwable) { tr.close(); throw t }
        val f: suspend (String) -> String = { l -> if (l.none { it.isLetter() }) l else Translate.prepare(l).map { tr.translate(it).get() }.joinToString(" ") }
        return f to { tr.close() }
    }

    /** ينفذ تعليمات المستخدم على الملخص المرتّب. */
    fun editWithInstruction(s: DocSession, instruction: String) {
        val before = result(s.id) ?: return
        val orders = StudyEdit.parse(instruction)
        if (orders.isEmpty()) {
            AppController.say(MsgKind.TIP, L("لم أفهم الطلب. أقدر على: اختصر، قسّم النقاط، جدول، عناوين، ترجم، احذف …، استبدل … بـ …، ميّز …", "I didn’t understand. I can: shorten, split points, table, headings, translate, delete …, replace … with …, bold …"))
            return
        }
        val docId = s.id
        make(s, "edit", L("جارٍ تعديل الملخص…", "Editing the summary…")) {
            var text = before
            for (o in orders) {
                val tr = if (o.op != StudyEdit.Op.TRANSLATE) null else try { translator(text) } catch (e: CancellationException) { throw e } catch (t: Throwable) {
                    AppController.say(MsgKind.ERROR, L("تعذر تنزيل حزمة الترجمة. تحتاج الإنترنت أول مرة", "Could not download the translation pack. It needs internet the first time"))
                    return@make
                }
                text = try { StudyEdit.apply(text, o, StudyGen { p, n -> Ai.ask(p, n) }, { stepFraction = it }, tr?.first ?: { it }) } finally { tr?.second?.invoke() }
            }
            if (text == before || text.isBlank()) AppController.say(MsgKind.TIP, L("لم يتغير شيء: لا يوجد في الملخص ما ينطبق عليه الطلب", "Nothing changed: the request matches nothing in the summary"))
            else {
                edited(docId, before, text)
                AppController.say(MsgKind.DONE, L("عُدّل الملخص. راجعه، ويمكنك التراجع", "Summary edited. Review it; you can undo"))
            }
        }
    }

    private val fixes = mutableStateMapOf<String, List<StudyFix>>()
    private fun fixFile(docId: String) = File(File(AppController.appContext.filesDir, "ai/web").also { it.mkdirs() }, "$docId.check.json")
    fun fixesOf(docId: String): List<StudyFix> = fixes.getOrPut(docId) {
        try { fixFile(docId).let { if (it.exists()) StudyCheck.fromJson(it.readText()) else emptyList() } } catch (t: Throwable) { emptyList() }
    }
    private fun setFixes(docId: String, l: List<StudyFix>) {
        fixes[docId] = l
        try { if (l.isEmpty()) fixFile(docId).delete() else fixFile(docId).writeText(StudyCheck.toJson(l)) } catch (t: Throwable) {}
    }
    fun dismissFix(docId: String, f: StudyFix) = setFixes(docId, fixesOf(docId) - f)
    fun applyFix(docId: String, f: StudyFix) {
        val before = result(docId) ?: return
        val after = StudyCheck.apply(before, f)
        if (after == before) AppController.say(MsgKind.TIP, L("تغيّرت النقطة بعد الفحص، فلم يُصحَّح شيء", "The point changed after the check, so nothing was corrected"))
        else edited(docId, before, after)
        dismissFix(docId, f)
    }

    /** يقارن نقاط الملخص بالمصادر المعتمدة ويعرض ما خالفها. تُرسل كلمات البحث وحدها. */
    fun checkOnline(s: DocSession) {
        val text = result(s.id) ?: return
        if (!WebSearch.enabled) return
        make(s, "check", L("جارٍ المقارنة بالمصادر…", "Comparing with the sources…")) {
            var head = ""
            val points = text.lines().mapNotNull { l ->
                if (l.startsWith("#")) { head = l.trimStart('#', ' '); null }
                else if (l.contains(" | ") || StudyGen.words(l) < 5) null else head to l.trim().removePrefix("- ")
            }.take(60)
            val ck = StudyCheck(TrustedSources.live, StudyGen { p, n -> Ai.ask(p, n) })
            val doc = WebOutline.topicFrom(s.title)
            val bad = ArrayList<StudyFix>()
            points.forEachIndexed { i, (h, p) ->
                stepFraction = i / points.size.toFloat()
                stepText = L("جارٍ المقارنة بالمصادر (${i + 1} من ${points.size})", "Comparing with the sources (${i + 1} of ${points.size})")
                val ps = withContext(Dispatchers.IO) { TrustedSources.live.passages(h.ifBlank { doc }, p, 0.6) }
                ck.check(h, p) { _, _ -> ps }?.let { bad.add(it) }
            }
            setFixes(s.id, bad)
            when {
                ck.found == 0 -> AppController.say(MsgKind.TIP, L("لم توجد مصادر عن هذه النقاط، أو لا اتصال بالإنترنت", "No sources found for these points, or no internet connection"))
                bad.isEmpty() -> AppController.say(MsgKind.DONE, L("لم يظهر خلاف مع المصادر. وافقت ${ck.agreed} نقطة من ${points.size}، والباقي لم يُحسم", "No conflict found. ${ck.agreed} of ${points.size} points agree; the rest are undecided"))
                else -> AppController.say(MsgKind.DONE, L("${bad.size} نقطة قد تخالف المصادر. راجعها تحت الملخص", "${bad.size} points may conflict with the sources. Review them below the summary"))
            }
        }
    }

    /** يبني خريطة الذكاء ويضعها في خريطة المستند. يعيد عدد النقاط المضافة. */
    private suspend fun putMap(s: DocSession, text: String, replace: Boolean): Int {
        if (text.isBlank()) return 0
        val root = MindMapAi.build(s.id, s.title, text)
        val keys = MindMap.aiKeys(root).map { it.first }.toSet()
        if (keys.isEmpty()) return 0
        val n = s.mapPutAi(root, replace, MindMapAi.seen(s.id))
        withContext(Dispatchers.IO) { MindMapAi.remember(s.id, keys) }
        return n
    }

    private fun make(s: DocSession, what: String, first: String, work: suspend () -> Unit) {
        if (job?.isActive == true || runningDoc != null || !Ai.ready) return
        runningDoc = s.id
        making = what
        partial = ""
        stepFraction = 0f
        stepText = first
        job = AppController.scope.launch {
            try {
                work()
            } catch (e: CancellationException) {
            } catch (t: Throwable) {
                AppController.say(MsgKind.ERROR, L("تعذر تشغيل النموذج. أغلق تطبيقات أخرى ثم أعد المحاولة", "Could not run the model. Close other apps and try again"))
            } finally {
                runningDoc = null
                making = null
                stepText = ""
                partial = ""
            }
        }
    }

    /** «✦ اصنعها بالذكاء» في الخريطة: النقاط المهمة عقدًا في الخريطة نفسها، تُنقل وتُعدّل كأي عقدة. */
    fun makeMap(s: DocSession) = make(s, "map", L("جارٍ رسم الخريطة…", "Drawing the map…")) {
        val had = s.summaryEdits.map
        putMap(s, source(s), replace = true)
        val total = s.summaryEdits.map.free.keys.count { it.startsWith(MindMap.AI_PREFIX) }
        when {
            total == 0 -> AppController.say(MsgKind.ERROR, L("لم تُوجد نقاط واضحة في هذا الملخص للخريطة", "No clear points for a map in this summary"))
            had == s.summaryEdits.map -> AppController.say(MsgKind.DONE, L("الخريطة محدّثة، لا جديد", "The map is up to date"))
            else -> AppController.say(MsgKind.DONE, L("الخريطة جاهزة. راجعها قبل الاعتماد عليها", "The map is ready. Review it before relying on it"))
        }
    }

    /** «✦ اصنعها بالذكاء» في البطاقات: تُضاف إلى بطاقات الملف نفسها. */
    fun makeCards(s: DocSession) = make(s, "cards", L("جارٍ إعداد البطاقات…", "Making the cards…")) {
        val text = source(s)
        val memo = withContext(Dispatchers.IO) { loadMemo(s.id) }
        val cards = if (text.isBlank()) emptyList() else cardsFrom(text, memo, { stepFraction = it }) { p, n -> Ai.ask(p, n) }
        withContext(Dispatchers.IO) { saveMemo(s.id, memo) }
        if (cards.isEmpty()) AppController.say(MsgKind.ERROR, L("لم تخرج بطاقات دقيقة من هذا الملخص، فلم يُضف شيء", "No accurate cards came out of this summary, so nothing was added"))
        else {
            s.putAiCards(cards, replace = true)
            // إكمال الملخص لاحقًا يصنع بطاقات للنقاط الجديدة وحدها
            withContext(Dispatchers.IO) { saveCarded(s.id, text.lines().filter { it.isNotBlank() }.map { pointKey(it) }.toSet()) }
            AppController.say(MsgKind.DONE, L("${cards.size} بطاقة جاهزة. راجعها قبل الاعتماد عليها", "${cards.size} cards ready. Review them before relying on them"))
        }
    }

    fun stop() {
        job?.cancel()
    }

    // ---------- شرح نص محدد ----------

    /** شرح بمصادر الإنترنت: شرح للنص المحدد أولًا، ثم «إضافة من مصدر» بمعلومات من المصادر فقط وبأرقامها. */
}

/** يعرض الملخص المرتّب: عناوين، نقاط، فقرات، وجداول. */
/** **المهم** بخط عريض وتظليل ذهبي فاتح، كما في الملخص العادي. */
fun richText(s: String, unsure: List<AiRich.Unsure> = emptyList()): androidx.compose.ui.text.AnnotatedString {
    val (plain, em) = AiOrganizer.boldParts(s)
    return marked(emphasized(plain, em), plain, unsure)
}

/** رقم لم تتفق عليه القراءات: تحته خط بلون التنبيه (يزول حين يؤكده المستخدم في «مرتّب»). */
private fun marked(t: androidx.compose.ui.text.AnnotatedString, context: String, unsure: List<AiRich.Unsure>): androidx.compose.ui.text.AnnotatedString {
    val at = AiRich.unsureIn(t.text, context, unsure)
    if (at.isEmpty()) return t
    return androidx.compose.ui.text.AnnotatedString.Builder(t).apply {
        at.forEach {
            addStyle(
                androidx.compose.ui.text.SpanStyle(color = Palette.Doubt, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline),
                it.first, it.last + 1
            )
        }
    }.toAnnotatedString()
}

@Composable
fun AiSummaryText(text: String, unsure: List<AiRich.Unsure> = emptyList()) {
    val lines = text.lines()
    var i = 0
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        while (i < lines.size) {
            val l = lines[i].trim()
            when {
                l.isEmpty() -> Spacer(Modifier.height(4.dp))
                l.startsWith("## ") -> Text(
                    l.removePrefix("## "), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Palette.GoldDeep,
                    modifier = Modifier.padding(top = 6.dp)
                )
                l.startsWith("# ") -> Text(
                    l.removePrefix("# "), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Palette.NavyText,
                    modifier = Modifier.padding(top = 10.dp)
                )
                l.contains(" | ") -> {
                    // جدول: الأسطر المتتالية التي فيها " | "
                    val rows = ArrayList<List<String>>()
                    while (i < lines.size && lines[i].contains(" | ")) {
                        rows.add(lines[i].replace("**", "").split(" | ").map { it.trim() })
                        i++
                    }
                    i--
                    AiTable(rows, unsure)
                }
                l.startsWith("- ") -> Row {
                    Text("•  ", fontSize = 14.sp, color = Palette.GoldDeep)
                    Text(richText(l.removePrefix("- "), unsure), fontSize = 14.sp, lineHeight = 21.sp, color = Palette.TextPrimary)
                }
                else -> Text(richText(l, unsure), fontSize = 14.sp, lineHeight = 21.sp, color = Palette.TextPrimary)
            }
            i++
        }
    }
}

@Composable
private fun AiTable(rows: List<List<String>>, unsure: List<AiRich.Unsure> = emptyList()) {
    val cols = rows.maxOf { it.size }
    val shape = RoundedCornerShape(6.dp)
    Column(
        Modifier.padding(vertical = 4.dp).horizontalScroll(rememberScrollState())
            .clip(shape).border(1.dp, Palette.Divider, shape)
    ) {
        rows.forEachIndexed { r, row ->
            Row(Modifier.background(if (r == 0) Palette.GoldSoft else Palette.Surface)) {
                for (k in 0 until cols) {
                    Text(
                        (row.getOrNull(k) ?: "").let { marked(androidx.compose.ui.text.AnnotatedString(it), row.joinToString(" "), unsure) },
                        fontSize = 12.sp, lineHeight = 17.sp,
                        fontWeight = if (r == 0) FontWeight.Bold else FontWeight.Normal,
                        color = Palette.TextPrimary,
                        modifier = Modifier.widthIn(min = 70.dp, max = 160.dp).border(0.5.dp, Palette.Divider).padding(6.dp)
                    )
                }
            }
        }
    }
}

/** لوحة «بالذكاء الاصطناعي» داخل درج الملخصات. */
@Composable
fun AiSummaryPanel(s: DocSession, notes: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val c = AppController
    val running = AiOrganizer.runningDoc == s.id
    val busyElsewhere = AiOrganizer.runningDoc != null && !running
    val saved = AiOrganizer.result(s.id)
    var editing by remember { mutableStateOf(false) }
    var aiSettings by remember { mutableStateOf(false) }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        // بطاقة «قراءة الصفحة بالذكاء» أُزيلت بطلب المستخدم: الصفحات تُقرأ تلقائيًا (في الخلفية وقبل الترتيب)
        // تنبيه دائم: اقتراح يُراجع
        Text(
            L("ترتيب مقترح من نموذج داخل البرنامج، يعمل دون إنترنت. ", "Suggested by a model inside the app, offline. ") +
                L("ملخصك الأصلي لا يتغير. راجع المعلومات قبل الاعتماد عليها.", "Your original summary is unchanged. Review the information before relying on it."),
            fontSize = 12.sp, lineHeight = 18.sp, color = Palette.TextSecondary
        )
        Spacer(Modifier.height(10.dp))
        when {
            !Ai.ready -> Text(L("الذكاء لا يعمل على هذا الجهاز: يحتاج معالجًا 64 بت وذاكرة أكبر.", "The AI cannot run on this device: it needs a 64-bit processor and more memory."), fontSize = 14.sp, color = Palette.NavyText)
            running -> {
                Text(AiOrganizer.stepText.ifEmpty { Ai.engineStatus }, fontSize = 14.sp, color = Palette.NavyText, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { AiOrganizer.stepFraction },
                    modifier = Modifier.fillMaxWidth(), color = Palette.Gold
                )
                if (Ai.engineStatus.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(Ai.engineStatus, fontSize = 12.sp, color = Palette.TextSecondary)
                }
                TextButton(onClick = { AiOrganizer.stop() }) { Text(L("إيقاف", "Stop"), color = Palette.Danger) }
                if (AiOrganizer.partial.isNotBlank()) AiSummaryText(AiOrganizer.partial)
            }
            else -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    // زر الطلب الصريح الوحيد: الذكاء لا يعمل على الملخص إلا بالضغط عليه (أو بتفعيل المحفزات التلقائية من الإعدادات)
                    val mode = AiOrganizer.autoMode(s)
                    if (mode == "full") {
                        Button(
                            enabled = notes.isNotBlank() && !busyElsewhere,
                            onClick = { AiOrganizer.start(s, notes) },
                            colors = ButtonDefaults.buttonColors(containerColor = Palette.Navy)
                        ) { Text(if (saved == null) L("رتّب الملخص", "Organize summary") else L("أعد ترتيب الملخص", "Re-organize summary")) }
                    }
                    if (saved != null) {
                        TextButton(onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("MyNotes Pro", saved))
                            c.say(MsgKind.DONE, L("تم النسخ", "Copied"))
                        }) { Text(L("نسخ", "Copy")) }
                        TextButton(onClick = { editing = true }) { Text(L("تعديل", "Edit")) }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { aiSettings = true }) { Text(L("⚙ إعدادات", "⚙ Settings"), color = Palette.GoldDeep) }
                }
                // إكمال الملخص بما ظُلّل بعد آخر ترتيب
                val pending = AiOrganizer.pendingCount[s.id] ?: 0
                if (saved != null && AiOrganizer.autoMode(s) == "continue" && pending > 0) {
                    Spacer(Modifier.height(6.dp))
                    Button(
                        enabled = !busyElsewhere,
                        onClick = { AiOrganizer.continueSummary(s) },
                        colors = ButtonDefaults.buttonColors(containerColor = Palette.Navy)
                    ) { Text(L("✦ أكمل الملخص ($pending تظليل جديد)", "✦ Continue summary ($pending new highlights)")) }
                }
                if (saved != null) AiEditBox(s, !busyElsewhere)
                if (busyElsewhere) {
                    Text(L("يعمل الذكاء الاصطناعي على مستند آخر الآن", "AI is working on another document now"), fontSize = 12.sp, color = Palette.TextSecondary)
                }
                if (notes.isBlank()) {
                    Text(L("لا توجد ملخصات في هذا المستند بعد", "No summaries in this document yet"), fontSize = 13.sp, color = Palette.TextSecondary)
                }
                Spacer(Modifier.height(12.dp))
                if (saved != null) {
                    Box(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Palette.Ivory)
                            .padding(14.dp)
                    ) {
                        val unsure = remember(s.marks) { AiRich.unsure(s.allMarks()) }
                        Column {
                            AiSummaryText(saved, unsure)
                            if (unsure.isNotEmpty() && saved.lines().any { AiRich.unsureIn(it, it, unsure).isNotEmpty() }) Text(
                                L("الأرقام التي تحتها خط لم تتفق عليها القراءات: قارنها بالصفحة.", "Underlined numbers were read differently each time: check them against the page."),
                                fontSize = 12.sp, color = Palette.Doubt, modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                    }
                    AiFixes(s)
                }
            }
        }
    }
    if (aiSettings) {
        AlertDialog(
            onDismissRequest = { aiSettings = false },
            title = { Text(L("⚙ إعدادات الذكاء الاصطناعي", "⚙ AI settings")) },
            text = {
                Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                    AiToggle(
                        L("كتابة الملخص وإكماله تلقائيًا بعد التظليل", "Write and continue the summary automatically after highlighting"),
                        AiOrganizer.autoContinue
                    ) { AiOrganizer.toggleAutoContinue(!AiOrganizer.autoContinue) }
                    AiToggle(
                        L("بعد الترتيب: بطاقات جديدة في «بطاقات»", "After organizing: new cards in “Cards”"),
                        AiOrganizer.autoCards
                    ) { AiOrganizer.toggleAutoCards(!AiOrganizer.autoCards) }
                    AiToggle(
                        L("بعد الترتيب: نقاط جديدة في «خريطة»", "After organizing: new points in “Map”"),
                        AiOrganizer.autoMindMap
                    ) { AiOrganizer.toggleAutoMindMap(!AiOrganizer.autoMindMap) }
                }
            },
            confirmButton = { TextButton(onClick = { aiSettings = false }) { Text(L("تم", "Done")) } }
        )
    }
    if (editing && saved != null) {
        var t by remember { mutableStateOf(saved) }
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text(L("تعديل الملخص المرتّب", "Edit organized summary")) },
            text = {
                OutlinedTextField(
                    value = t, onValueChange = { t = it },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 260.dp, max = 520.dp)
                )
            },
            confirmButton = { TextButton(onClick = { AiOrganizer.save(s.id, t); editing = false }) { Text(L("حفظ", "Save")) } },
            dismissButton = { TextButton(onClick = { editing = false }) { Text(L("إلغاء", "Cancel")) } }
        )
    }
}

/** «✦ عدّل الملخص»: تعليمات مكتوبة أو جاهزة، ومقارنة الملخص بالمصادر، والتراجع. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun AiEditBox(s: DocSession, enabled: Boolean) {
    var instr by remember { mutableStateOf("") }
    var ask by remember { mutableStateOf(false) }
    Spacer(Modifier.height(10.dp))
    Text(L("✦ عدّل الملخص", "✦ Edit the summary"), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Palette.NavyText)
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 6.dp)) {
        listOf(L("اختصر", "Shorten"), L("قسّم النقاط", "Split points"), L("ضعه في جدول", "Put in a table"), L("ترجم", "Translate")).forEach { t ->
            val shape = RoundedCornerShape(10.dp)
            Text(
                t, fontSize = 13.sp, color = Palette.NavyText, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(shape).background(Palette.NavySoft).clickable(enabled = enabled) { AiOrganizer.editWithInstruction(s, t) }.padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }
    }
    OutlinedTextField(
        value = instr, onValueChange = { instr = it },
        placeholder = { Text(L("مثال: احذف النقاط التي فيها … · استبدل … بـ …", "e.g. delete points about … · replace … with …"), fontSize = 12.sp) },
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Button(
            enabled = instr.isNotBlank() && enabled, onClick = { AiOrganizer.editWithInstruction(s, instr.trim()); instr = "" },
            colors = ButtonDefaults.buttonColors(containerColor = Palette.Navy)
        ) { Text(L("نفّذ التعديل", "Apply edit")) }
        if (AiOrganizer.canUndo(s.id)) TextButton(onClick = { AiOrganizer.undoEdit(s.id) }) { Text(L("تراجع", "Undo"), color = Palette.NavyText) }
        Spacer(Modifier.weight(1f))
        TextButton(enabled = enabled, onClick = { if (WebSearch.enabled) AiOrganizer.checkOnline(s) else ask = true }) {
            Text(L("✦ صحّح من المصادر", "✦ Check with sources"), color = Palette.GoldDeep)
        }
    }
    if (ask) AlertDialog(
        onDismissRequest = { ask = false },
        title = { Text(L("تشغيل البحث في المصادر؟", "Turn on source search?")) },
        text = { Text(L("تُرسل كلمات البحث من نقاط ملخصك إلى مصادر معتمدة (ويكيبيديا وMedlinePlus وopenFDA وEurope PMC). لا تُرسل ملفاتك، ولا يُغيَّر الملخص إلا بضغطك.",
            "Search words from your summary points are sent to trusted sources (Wikipedia, MedlinePlus, openFDA, Europe PMC). Your files are not sent, and the summary changes only when you tap."), fontSize = 14.sp, lineHeight = 21.sp) },
        confirmButton = { TextButton(onClick = { ask = false; WebSearch.toggle(true); AiOrganizer.checkOnline(s) }) { Text(L("شغّل البحث", "Turn on"), color = Palette.NavyText) } },
        dismissButton = { TextButton(onClick = { ask = false }) { Text(L("إلغاء", "Cancel")) } }
    )
}

/** النقاط التي قد تخالف المصادر: النقطة، ونص المصدر ورابطه، وزر التصحيح إن كان واضحًا. */
@Composable
private fun AiFixes(s: DocSession) {
    val list = AiOrganizer.fixesOf(s.id)
    if (list.isEmpty()) return
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    Spacer(Modifier.height(14.dp))
    Text(L("نقاط قد تخالف المصادر (${list.size})", "Points that may conflict with sources (${list.size})"), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Palette.NavyText)
    Text(L("قد يخطئ النموذج في الحكم: اقرأ نص المصدر قبل التصحيح.", "The model may be wrong: read the source text before correcting."), fontSize = 12.sp, color = Palette.TextSecondary)
    list.forEach { f ->
        val shape = RoundedCornerShape(10.dp)
        Column(Modifier.padding(top = 8.dp).fillMaxWidth().clip(shape).background(Palette.Surface).border(1.dp, Palette.Divider, shape).padding(12.dp)) {
            Text(richText(f.point), fontSize = 14.sp, lineHeight = 21.sp, color = Palette.TextPrimary)
            Text("«${f.quote}»", fontSize = 13.sp, lineHeight = 20.sp, color = Palette.TextSecondary, modifier = Modifier.padding(top = 6.dp))
            Text(f.title, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Palette.NavyText, modifier = Modifier.clickable { try { uri.openUri(f.url) } catch (t: Throwable) {} }.padding(vertical = 6.dp))
            Row {
                if (f.old.isNotEmpty()) TextButton(onClick = { AiOrganizer.applyFix(s.id, f) }) { Text(L("صحّح ${f.old} إلى ${f.new}", "Change ${f.old} to ${f.new}"), color = Palette.NavyText) }
                TextButton(onClick = { AiOrganizer.dismissFix(s.id, f) }) { Text(L("تجاهل", "Dismiss"), color = Palette.TextSecondary) }
            }
        }
    }
}

@Composable
fun AiToggle(label: String, on: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onToggle() }.padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 13.sp, color = Palette.TextPrimary, modifier = Modifier.weight(1f))
        androidx.compose.material3.Switch(checked = on, onCheckedChange = { onToggle() })
    }
}

/** جمل النص [near] التي تتحدث عن [text] وما بعد كل منها (بعد العنوان: نقاطه)، ليشرح النموذج منها. */
internal fun about(text: String, near: String): String {
    val want = TrustedSources.terms(text).toSet()
    val ss = StudyGen.sentences(near)
    if (want.isEmpty()) return ""
    val hit = ss.indices.filter { i -> TrustedSources.terms(ss[i]).toSet().count { it in want } >= minOf(2, want.size) }
    return hit.flatMap { i -> if (StudyGen.words(ss[i]) <= 6 && ss[i].last() !in ".!?؟") (i..i + 4).toList() else listOf(i, i + 1) }
        .distinct().sorted().filter { it in ss.indices }.take(10).joinToString("\n") { ss[it] }
}

/** صفحة من ملف المستخدم: كلماتها للبحث السريع، ونصها المرتب عند الحاجة. */
internal class FilePage(val page: Int, val words: String, val text: () -> String)

private val defining = Regex("^(?: \\S+){0,3} (?:is|are|was|were|means?|refers|هو|هي|هم|تعني|يعني|عباره)(?: |$)")

/** ما قاله الملف نفسه عن [term]: أفضل [max] صفحات، وأولها التي تعرّفه. [here] الصفحة التي حُدّد فيها النص. */
internal fun fileSources(term: String, pages: List<FilePage>, here: Int, max: Int = 3): List<ExplainSource> {
    val want = TrustedSources.terms(term).toSet()
    if (want.isEmpty()) return emptyList()
    val name = TrustedSources.norm(term)
    val need = if (want.size <= 4) 1.0 else 0.5
    return pages.filter { TrustedSources.cover(want, it.words) >= need }.mapNotNull { p ->
        val clean = p.text().lines().map { it.replace("**", "").replace(" | ", " — ").trim().trimStart('#', '•', '-', '*', ' ') }.filter { it.isNotBlank() && isContent(it) }
        // النص المحدد نفسه لا يشرح نفسه
        val told = StudyGen.sentences(about(term, clean.joinToString("\n"))).filter { x -> TrustedSources.terms(x).toSet().let { it.isNotEmpty() && TrustedSources.cover(it, term) < 1.0 } }
        if (told.isEmpty()) return@mapNotNull null
        val defines = told.any { StudyGen.words(it) >= 5 && defining.containsMatchIn(TrustedSources.norm(it).removePrefix("the ").removePrefix("a ").removePrefix("an ").takeIf { x -> x.startsWith("$name ") }?.removePrefix(name) ?: "") }
        val score = told.count { TrustedSources.cover(want, it) >= need }.coerceAtMost(4) + (if (defines) 5 else 0) + (if (p.page == here) 2 else 0)
        score to ExplainSource(L("صفحة ${p.page + 1}", "Page ${p.page + 1}"), "", told.joinToString("\n"), p.page)
    }.sortedWith(compareBy({ -it.first }, { kotlin.math.abs(it.second.page - here) })).take(max).map { it.second }
}

/** صفحات الملف المقروءة حتى الآن (النص الرقمي أو القراءة الضوئية، ومعها خط اليد). */
internal fun filePages(s: DocSession): List<FilePage> = s.ocr.toMap().toSortedMap().map { (p, o) ->
    FilePage(p, o.words.joinToString(" ") { it.text }) { s.richOf(p)?.let { AiRich.pageText(it) }?.takeIf { it.isNotBlank() } ?: TextLayout.buildText(o.words, o.words.indices.toList()) }
}

/** سطر ليس من المادة: رابط أو بريد أو حقوق نشر أو رقم صفحة. */
private val notContent = Regex("(?i)https?://|www\\.|\\S+@\\S+\\.\\S+|\\b[\\w-]+\\.(?:com|org|net|edu)\\b|privacy.?policy|copyright|all rights reserved|©|(?:جميع )?الحقوق محفوظ|^[\\d\\s./-]+$|^(?:learn|read|find out|discover|see|shop|buy|get|click|skip|reviewed|sign up|subscribe|watch)\\b(?!ing)[^.]*(?:\\b(?:how|more|about|info|here|now|online|our|what)\\b)")
internal fun isContent(line: String) = !notContent.containsMatchIn(line)

/** [page] رقم صفحة في ملف المستخدم، أو -1 لمصدر من الإنترنت. */
internal class ExplainSource(val title: String, val url: String, val text: String, val page: Int = -1)

internal fun explainSources(e: WebSearch.Evidence): List<ExplainSource> {
    if (e.empty) return emptyList()
    return e.text.split(Regex("\\n\\n(?=\\[\\d+\\])")).mapIndexedNotNull { i, part ->
        val (title, url) = e.sources.getOrNull(i) ?: return@mapIndexedNotNull null
        // النص مقصوص عند حد الطول: ينتهي عند آخر جملة كاملة
        val ss = StudyGen.sentences(part.substringAfter('\n').trim())
        val whole = if (ss.size > 1 && ss.last().last() !in ".!?؟…\"»)") ss.dropLast(1) else ss
        whole.filter(::isContent).joinToString(" ").takeIf { it.isNotBlank() }?.let { ExplainSource(title, url, it) }
    }
}

/** نقاط الشرح بلا روابط ولا تكرار. إن لم يكتب النموذج ما يكفي: أول جمل المصدر الأول، فلا يبقى الشرح فارغًا. */
internal fun explainPoints(term: String, made: List<String>, sources: List<ExplainSource>): List<String> {
    val out = ArrayList<String>()
    fun put(p: String) {
        val t = p.trim().trimStart('•', '-', ' ')
        val w = TrustedSources.terms(t).toSet()
        if (w.size >= 2 && isContent(t) && t.last() !in "?؟" && TrustedSources.cover(w, term) < 1.0 && out.none { TrustedSources.cover(w, it) > 0.8 }) out.add(t)
    }
    // التعريف أولًا: أول جملة في أول مصدر تذكر المصطلح، إن لم تكن بين نقاط النموذج
    val want = TrustedSources.terms(term).toSet()
    val lead = if (want.size !in 1..6) null else sources.firstOrNull()?.let { s ->
        StudyGen.sentences(s.text).take(3).firstOrNull { TrustedSources.words(it) >= 5 && it.last() !in "?؟" && (TrustedSources.cover(want, it) >= 0.8 || TrustedSources.sameTopic(s.title.substringBefore(" — "), term)) }
    }
    val same = lead?.let { l -> val w = TrustedSources.terms(l).toSet(); made.firstOrNull { m -> TrustedSources.cover(TrustedSources.terms(m).toSet().ifEmpty { setOf("-") }, l) > 0.8 && TrustedSources.cover(w, m) > 0.4 } }
    (same ?: lead)?.let(::put)
    made.forEach(::put)
    if (out.size < 2) sources.firstOrNull()?.let { s -> StudyGen.sentences(s.text).take(3).forEach(::put) }
    return out.take(6)
}

/**
 * «اشرح» لنص محدد، في تبويبين: «الشرح» نقاط من ملف المستخدم ثم من المصادر المعتمدة، و«المصادر» صفحات الملف والمواقع.
 * كل نقطة تُفحص مقابل النص الذي أُخذت منه، فلا يُكتب شيء من خارجه.
 */
@Composable
fun AiExplainDialog(text: String, s: DocSession, here: Int, onDismiss: () -> Unit) {
    var own by remember { mutableStateOf<List<String>?>(null) }
    var pages by remember { mutableStateOf<List<ExplainSource>>(emptyList()) }
    var said by remember { mutableStateOf<List<String>?>(null) }
    var found by remember { mutableStateOf<List<ExplainSource>?>(null) }
    val on = WebSearch.enabled
    val gen = remember { StudyGen { p, n -> Ai.ask(p, n) } }
    suspend fun points(from: List<ExplainSource>, max: Int): List<String> {
        if (from.isEmpty()) return emptyList()
        val made = if (!Ai.ready) emptyList() else try {
            gen.points(from.take(2).joinToString("\n") { it.text }, max)
        } catch (e: CancellationException) { throw e } catch (t: Throwable) { emptyList() }
        return explainPoints(text, made, from).take(max)
    }
    // الملف أولًا: يظهر شرحه ولو كان البحث بطيئًا أو بلا اتصال
    androidx.compose.runtime.LaunchedEffect(text) {
        val all = filePages(s)
        pages = withContext(Dispatchers.Default) { fileSources(text, all, here) }
        own = points(pages, 4)
    }
    androidx.compose.runtime.LaunchedEffect(text, on) {
        said = null
        found = if (!on) emptyList() else null
        val src = if (!on) emptyList() else try {
            explainSources(WebSearch.evidence(text.split(Regex("\\s+")).take(14).joinToString(" "), 2600, pages = 2, claims = text, explain = true))
        } catch (e: CancellationException) { throw e } catch (t: Throwable) { emptyList() }
        found = src
        said = points(src, 4)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Palette.Surface,
        title = { ExplainTitle() },
        text = {
            ExplainBody(text, own, pages, said, found, on, unread = (s.pdf?.count ?: 0) - s.ocr.size) { p ->
                onDismiss()
                AppController.openPage(s.id, p)
            }
        },
        confirmButton = {
            if (on) TextButton(onClick = onDismiss) { Text(L("إغلاق", "Close"), color = Palette.NavyText) }
            else TextButton(onClick = { WebSearch.toggle(true) }) { Text(L("تشغيل البحث", "Turn on search"), color = Palette.NavyText) }
        },
        dismissButton = { if (!on) TextButton(onClick = onDismiss) { Text(L("إغلاق", "Close"), color = Palette.NavyText) } }
    )
}

/** نص اتجاهه من لغته: العربي من اليمين والإنجليزي من اليسار، مهما كانت لغة الواجهة. */
@Composable
private fun OwnDirection(t: String, content: @Composable () -> Unit) {
    val ar = t.count { it in '\u0600'..'\u06FF' } * 2 > t.count { it.isLetter() }
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalLayoutDirection provides if (ar) androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr
    ) { content() }
}

@Composable
internal fun ExplainTitle() = OwnDirection(L("شرح", "Explain")) { Text(L("✦ شرح", "✦ Explain"), color = Palette.TextPrimary, modifier = Modifier.fillMaxWidth()) }

/** own وpages من الملف، وsaid وfound من الإنترنت. القيمة null: ما زال يُجهَّز. [unread] صفحات لم تُقرأ بعد. */
@Composable
internal fun ExplainBody(
    text: String, own: List<String>?, pages: List<ExplainSource>, said: List<String>?, found: List<ExplainSource>?, on: Boolean, first: Int = 0, unread: Int = 0, onPage: (Int) -> Unit = {}
) = OwnDirection(L("شرح", "Explain")) {
    var tab by remember { mutableStateOf(first) }
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    @Composable
    fun waiting(t: String) = Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(18.dp), color = Palette.NavyText, strokeWidth = 2.dp)
        Spacer(Modifier.width(10.dp))
        Text(t, fontSize = 14.sp, color = Palette.TextPrimary)
    }
    Column(Modifier.fillMaxWidth()) {
        OwnDirection(text) {
            Text(
                text.replace(Regex("\\s+"), " ").trim(), fontSize = 14.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold, color = Palette.TextPrimary, maxLines = 3,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Palette.NavySoft).padding(horizontal = 14.dp, vertical = 10.dp)
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, Palette.Divider, RoundedCornerShape(12.dp)).padding(4.dp)) {
            val n = pages.size + (found?.size ?: 0)
            listOf(L("الشرح", "Explanation"), L("المصادر", "Sources") + if (n > 0) " ($n)" else "").forEachIndexed { i, name ->
                Text(
                    name, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    color = if (tab == i) Color.White else Palette.TextSecondary,
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(9.dp)).background(if (tab == i) Palette.Navy else Color.Transparent)
                        .clickable { tab = i }.padding(vertical = 11.dp)
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        androidx.compose.runtime.key(tab) {
            Column(Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 380.dp).verticalScroll(rememberScrollState())) {
                val small = Modifier.fillMaxWidth()
                @Composable
                fun head(t: String) = Text(t, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Palette.NavyText, modifier = small.padding(bottom = 8.dp))
                @Composable
                fun note(t: String) = Text(t, fontSize = 14.sp, lineHeight = 22.sp, color = Palette.TextPrimary, modifier = small.padding(bottom = 12.dp))
                @Composable
                fun list(ps: List<String>) = ps.forEach { p ->
                    OwnDirection(p) {
                        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                            androidx.compose.foundation.layout.Box(Modifier.padding(top = 9.dp).size(6.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Palette.Navy))
                            Spacer(Modifier.width(12.dp))
                            Text(p, fontSize = 15.sp, lineHeight = 24.sp, color = Palette.TextPrimary, modifier = Modifier.weight(1f))
                        }
                    }
                }
                // ما قاله الملف لا يُعاد من الإنترنت
                val more = said?.filter { p -> own.orEmpty().none { TrustedSources.cover(TrustedSources.terms(p).toSet().ifEmpty { setOf("-") }, it) > 0.8 } }
                if (tab == 0) {
                    if (own == null) waiting(L("جارٍ القراءة من ملفك…", "Reading your file…"))
                    else if (own.isNotEmpty()) { head(L("من ملفك", "From your file")); list(own) }
                    if (more == null) waiting(if (found == null) L("جارٍ البحث في المصادر…", "Searching the sources…") else L("جارٍ كتابة الشرح…", "Writing the explanation…"))
                    else if (more.isNotEmpty()) { head(L("من مصادر معتمدة", "From trusted sources")); list(more) }
                    if (own != null && more != null) {
                        if (own.isEmpty() && more.isEmpty()) note(
                            if (on) L("لم يُوجد شرح لهذا النص في ملفك ولا في المصادر. جرّب تحديد المصطلح وحده.", "No explanation found in your file or in the sources. Try selecting only the term.")
                            else L("لا يوجد في ملفك ما يكفي لشرحه. شغّل البحث لشرح من مصادر معتمدة.", "Your file does not say enough about it. Turn on search for an explanation from trusted sources.")
                        ) else Text(L("راجع الشرح قبل الاعتماد عليه.", "Review the explanation before relying on it."), fontSize = 12.sp, color = Palette.TextSecondary, modifier = small)
                    }
                    if (unread > 0) Text(L("لم تُقرأ $unread صفحة من ملفك بعد.", "$unread pages of your file are not read yet."), fontSize = 12.sp, color = Palette.TextSecondary, modifier = small)
                } else {
                    @Composable
                    fun card(x: ExplainSource, open: String, go: () -> Unit) = OwnDirection(x.text) {
                        Column(
                            Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, Palette.Divider, RoundedCornerShape(12.dp)).clickable { go() }.padding(14.dp)
                        ) {
                            Text(x.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Palette.NavyText, modifier = small)
                            Spacer(Modifier.height(6.dp))
                            Text(x.text, fontSize = 14.sp, lineHeight = 22.sp, color = Palette.TextPrimary, maxLines = 8, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = small)
                            Spacer(Modifier.height(8.dp))
                            Text(open, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Palette.NavyText)
                        }
                    }
                    if (pages.isNotEmpty()) {
                        head(L("من ملفك", "From your file"))
                        pages.forEach { x -> card(x, L("افتح الصفحة", "Open page")) { onPage(x.page) } }
                        Spacer(Modifier.height(4.dp))
                    }
                    if (pages.isNotEmpty() || on) head(L("من الإنترنت", "From the internet"))
                    when {
                        !on -> note(
                            L("مصادر معتمدة على الإنترنت (مثل ويكيبيديا وMedlinePlus). تُرسل كلمات النص المحدد للبحث فقط، لا ملفاتك.",
                                "Trusted internet sources (such as Wikipedia and MedlinePlus). Only the words of the selected text are sent to search, never your files.")
                        )
                        found == null -> waiting(L("جارٍ البحث في المصادر…", "Searching the sources…"))
                        found.isEmpty() -> note(L("لم يُوجد مصدر عن هذا النص، أو لا اتصال بالإنترنت.", "No source found for this text, or no internet connection."))
                        else -> found.forEach { x -> card(x, L("افتح المصدر ↗", "Open source ↗")) { try { uri.openUri(x.url) } catch (t: Throwable) {} } }
                    }
                }
            }
        }
    }
}

/** زر «✦ اصنعها بالذكاء» داخل البطاقات والخريطة. يعطل بلا تظليل. */
@Composable
fun AiMakeButton(s: DocSession, map: Boolean, again: Boolean, short: Boolean = false) {
    if (!Ai.ready || AiOrganizer.runningDoc == s.id) return
    val can = AiOrganizer.canMake(s)
    val shape = RoundedCornerShape(12.dp)
    Text(
        if (short) "✦" else if (again) L("✦ حدّثها بالذكاء", "✦ Update with AI") else L("✦ اصنعها بالذكاء", "✦ Make with AI"),
        fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, softWrap = false,
        modifier = Modifier.clip(shape).background(if (can) Palette.Navy else Palette.TextSecondary.copy(alpha = 0.55f))
            .clickable {
                when {
                    can -> if (map) AiOrganizer.makeMap(s) else AiOrganizer.makeCards(s)
                    AiOrganizer.runningDoc != null ->
                        AppController.say(MsgKind.TIP, L("الذكاء يعمل الآن، انتظر حتى ينتهي", "The AI is working now; wait until it finishes"))
                    else -> AppController.say(MsgKind.TIP, L("ظلّل النقاط المهمة في الملف أولًا", "Highlight the important points in the file first"))
                }
            }
            .padding(horizontal = 12.dp, vertical = 9.dp)
    )
}

/** ما يفعله الذكاء الآن لهذا الملف، مع زر الإيقاف. */
@Composable
fun AiMakeStrip(s: DocSession, modifier: Modifier = Modifier) {
    if (AiOrganizer.runningDoc != s.id) return
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Palette.NavySoft).padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), color = Palette.NavyText, strokeWidth = 2.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            "✦ " + Ai.engineStatus.ifEmpty { MindMapAi.step.ifEmpty { AiOrganizer.stepText } },
            fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Palette.NavyText, modifier = Modifier.weight(1f), maxLines = 1
        )
        TextButton(onClick = { AiOrganizer.stop() }) { Text(L("إيقاف", "Stop"), color = if (ThemeState.light) Palette.Danger else Color(0xFFF87171)) }
    }
}
