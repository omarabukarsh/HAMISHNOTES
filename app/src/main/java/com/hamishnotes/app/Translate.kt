package com.hamishnotes.app

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** قواعد الترجمة: تهيئة النص واختيار اللغتين. */
object Translate {
    /**
     * تهيئة النص قبل الترجمة: فك الاختصارات الشائعة في المحاضرات (i.e، e.g، vit…)
     * ثم تقسيمه إلى جمل، لأن الترجمة على الجهاز تخطئ كثيرًا مع الاختصارات والجمل الطويلة.
     */
    fun prepare(text: String): List<String> {
        if (isArabic(text)) return listOf(text)
        var t = text.replace(Regex("\\s+"), " ").trim()
        val rules = listOf(
            "\\(?\\bi\\.\\s?e\\.?,?\\)?(?=\\s)" to ". That is,",
            "\\be\\.\\s?g\\.?,?(?=\\s)" to "for example,",
            "\\bvs\\.?(?=\\s)" to "versus",
            "\\betc\\.?(?=\\s|$)" to "and so on",
            "\\bapprox\\.?(?=\\s)" to "approximately",
            "\\bvits?\\.?(?=\\s)" to "vitamin",
            "\\bw/o\\b" to "without",
            "\\bw/(?=\\s)" to "with",
            "\\bwith out\\b" to "without",
            "\\ba prolong\\b" to "a prolonged",
            "\\bpts\\b" to "patients",
            "\\bpt\\b" to "patient",
            "\\bdx\\b" to "diagnosis",
            "\\btx\\b" to "treatment",
            "\\bhx\\b" to "history",
            "\\bsx\\b" to "symptoms",
            "\\bb/c\\b" to "because",
            "\\bdec\\.?(?=\\s)" to "decreased",
            "\\binc\\.?(?=\\s)" to "increased"
        )
        for ((re, rep) in rules) t = t.replace(Regex(re, RegexOption.IGNORE_CASE), rep)
        t = t.replace(Regex("\\s*\\.\\s*\\.\\s*"), ". ").replace(Regex("^\\.\\s*"), "").replace(Regex("\\s+\\."), ".")
        // «vitamin k» → «vitamin K»
        t = t.replace(Regex("\\bvitamin ([a-z])\\b")) { "vitamin " + it.groupValues[1].uppercase() }
        return t.split(Regex("(?<=[.!?;])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
    }

    fun isArabic(text: String) = text.count { it in '\u0600'..'\u06FF' } * 2 >= text.count { it.isLetter() }

    /** لغة الترجمة لنص لغته from: المختارة؛ والنص الذي هو بها أصلًا يُترجم إلى الإنجليزية، والإنجليزي إلى لغة التطبيق. */
    fun targetFor(from: String?, chosen: String, app: String): String = when {
        from != chosen -> chosen
        chosen != I18n.EN -> I18n.EN
        app != I18n.EN -> app
        else -> I18n.AR
    }

    /** لغة الترجمة قبل أن يختارها المستخدم: العربية كما كانت، ولبقية لغات التطبيق لغته. */
    fun defaultTarget(app: String): String = if (app == I18n.EN) I18n.AR else app

    /**
     * لغة النص من تخمينات المكتبة (الرمز ودرجة الثقة)، أو null إن لم تُعرف فيختارها المستخدم.
     * الاختصارات والعبارات القصيرة تُضلّل المكتبة: ما لم تكن واثقة فالنص بحروف إنجليزية فقط إنجليزي، والعربي عربي.
     */
    fun pickLanguage(text: String, guesses: List<Pair<String, Float>>, known: Collection<String>): String? {
        if (text.none { it.isLetter() }) return null
        val top = guesses.map { it.first.substringBefore('-').let { c -> if (c == "nb") "no" else if (c == "fil") "tl" else if (c == "iw") "he" else c } to it.second }
            .filter { it.first in known }.maxByOrNull { it.second }
        val sure = top != null && top.second >= 0.8f && text.count { it.isLetter() } >= 12
        return when {
            isArabic(text) -> if (sure && (top!!.first == "fa" || top.first == "ur")) top.first else I18n.AR
            sure -> top!!.first
            text.all { !it.isLetter() || it.code < 0x80 } -> I18n.EN
            else -> top?.takeIf { it.second >= 0.5f }?.first
        }
    }
}

/** لغة الترجمة التي اختارها المستخدم من الإعدادات. */
object TranslatePrefs {
    private var prefs: SharedPreferences? = null
    private var chosen by mutableStateOf<String?>(null)

    val target: String get() = chosen ?: Translate.defaultTarget(I18n.lang)

    fun init(p: SharedPreferences) {
        prefs = p
        chosen = p.getString("tr_target", null)
    }

    fun change(code: String) {
        chosen = code
        prefs?.edit()?.putString("tr_target", code)?.apply()
    }
}

/** محرك الترجمة. الأخطاء تُرمى. */
interface TranslateEngine {
    val languages: List<String>
    suspend fun detect(text: String): String?
    suspend fun downloaded(): Set<String>
    suspend fun download(lang: String)
    suspend fun translate(text: String, from: String, to: String): String
}

/** ترجمة على الجهاز بـ ML Kit: حزمة كل لغة تُنزَّل مرة واحدة، والإنجليزية مضمّنة. */
object MlKitTranslate : TranslateEngine {
    override val languages: List<String> get() = TranslateLanguage.getAllLanguages()

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c ->
        addOnCompleteListener { t ->
            if (!c.isActive) return@addOnCompleteListener
            if (t.isSuccessful) c.resume(t.result) else c.resumeWithException(t.exception ?: IllegalStateException("task"))
        }
    }

    override suspend fun detect(text: String): String? {
        val guesses = try {
            val id = LanguageIdentification.getClient()
            try {
                id.identifyPossibleLanguages(text).await().map { it.languageTag to it.confidence }
            } finally {
                id.close()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            emptyList()
        }
        return Translate.pickLanguage(text, guesses, languages)
    }

    override suspend fun downloaded(): Set<String> =
        RemoteModelManager.getInstance().getDownloadedModels(TranslateRemoteModel::class.java).await().map { it.language }.toSet() + I18n.EN

    override suspend fun download(lang: String) {
        RemoteModelManager.getInstance().download(TranslateRemoteModel.Builder(lang).build(), DownloadConditions.Builder().build()).await()
    }

    override suspend fun translate(text: String, from: String, to: String): String {
        val tr = Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(from).setTargetLanguage(to).build())
        try {
            val parts = if (from == I18n.EN) Translate.prepare(text) else listOf(text)
            return parts.map { tr.translate(it).await() }.joinToString(" ")
        } finally {
            tr.close()
        }
    }
}

/**
 * حالة نافذة الترجمة: النص وترجمته، وكلاهما يُعدَّل. تعديل المستخدم للترجمة لا يُستبدل أبدًا إلا بطلبه،
 * ولكل لغة ترجمتها وتعديلها ما دامت النافذة مفتوحة. المستند نفسه لا يتغير.
 */
class TranslateState(
    val original: String,
    private val scope: CoroutineScope,
    private val engine: TranslateEngine,
    private val chosen: String,
    private val app: String,
    /** يُسأل قبل كل ترجمة: هل ما زالت الميزة متاحة. */
    private val allowed: () -> Boolean = { true }
) {
    /** ترجمة إلى لغة: نصها، وهل عدّلها المستخدم، والنص واللغة اللذان تُرجم منهما. */
    data class Out(val text: String, val edited: Boolean, val source: String, val from: String)

    enum class Problem { DOWNLOAD, TRANSLATE, PREMIUM, NEED_LANGUAGE }

    var source by mutableStateOf(original)
        private set
    var from by mutableStateOf<String?>(null)
        private set
    var to by mutableStateOf(chosen)
        private set
    private val outs = mutableStateMapOf<String, Out>()
    val out: Out? get() = outs[to]

    /** اللغة التي تُنزَّل الآن. */
    var downloading by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var problem by mutableStateOf<Problem?>(null)
        private set
    /** الترجمة المعدّلة التي استُبدلت بطلب المستخدم، للتراجع. */
    var replaced by mutableStateOf<Out?>(null)
        private set

    private var fromPicked = false
    private var toPicked = false
    private var job: Job? = null

    /** تغيّر النص أو لغته بعد أن عدّل المستخدم الترجمة: تبقى كما هي حتى يطلب غيرها. */
    val outdated: Boolean get() = out?.let { it.edited && !fresh(it) } == true
    val canRestore: Boolean get() = source != original
    /** لا يُنسخ ما لا يطابق النص المكتوب، إلا تعديل المستخدم. */
    val canCopy: Boolean get() = out?.let { it.text.isNotBlank() && (it.edited || !busy && fresh(it)) } == true

    private fun fresh(o: Out) = o.source == source && o.from == from

    init { run(0) }

    fun editSource(text: String) {
        if (text == source) return
        source = text
        replaced = null
        refresh(PAUSE)
    }

    fun restore() {
        source = original
        replaced = null
        refresh(0)
    }

    fun editOut(text: String) {
        val o = out ?: return
        if (text == o.text) return
        outs[to] = o.copy(text = text, edited = true)
        replaced = null
        // ترجمة كانت تتحدث: ما كتبه المستخدم أولى
        job?.cancel()
        settle()
    }

    fun pickFrom(lang: String) {
        fromPicked = true
        from = lang
        if (to == lang) to = Translate.targetFor(lang, chosen, app)
        replaced = null
        refresh(0)
    }

    fun pickTo(lang: String) {
        if (lang == to) return
        toPicked = true
        to = lang
        replaced = null
        refresh(0)
    }

    /** «ترجم من جديد»: يستبدل تعديل المستخدم بترجمة النص الحالي، ويمكن التراجع. */
    fun again() {
        val old = out?.takeIf { it.edited }
        run(0, old)
    }

    fun undo() {
        val o = replaced ?: return
        job?.cancel()
        settle()
        outs[to] = o
        replaced = null
    }

    fun retry() = run(0)

    private fun settle() {
        busy = false
        downloading = null
        problem = null
    }

    private fun refresh(wait: Long) {
        val o = out
        if (o != null && (o.edited || fresh(o) && fromPicked)) {
            job?.cancel()
            settle()
        } else run(wait)
    }

    private fun run(wait: Long, replacing: Out? = null) {
        job?.cancel()
        settle()
        if (source.isBlank()) {
            outs.remove(to)
            return
        }
        busy = true
        job = scope.launch {
            try {
                if (wait > 0) delay(wait)
                val text = source
                if (!fromPicked) {
                    from = engine.detect(text)
                    if (!toPicked) to = Translate.targetFor(from, chosen, app)
                    else if (to == from) to = Translate.targetFor(from, to, app)
                }
                val f = from
                if (f == null) {
                    fail(Problem.NEED_LANGUAGE)
                    return@launch
                }
                val have = out
                if (have != null && replacing == null && (have.edited || fresh(have))) {
                    settle()
                    return@launch
                }
                val t = to
                val ready = try { engine.downloaded() } catch (e: CancellationException) { throw e } catch (e: Throwable) { emptySet() }
                for (l in listOf(f, t)) if (l !in ready && l != I18n.EN) {
                    downloading = l
                    try {
                        engine.download(l)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        fail(Problem.DOWNLOAD)
                        return@launch
                    }
                }
                downloading = null
                if (!allowed()) {
                    fail(Problem.PREMIUM)
                    return@launch
                }
                val r = engine.translate(text, f, t)
                outs[t] = Out(r, false, text, f)
                replaced = replacing
                settle()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                fail(Problem.TRANSLATE)
            }
        }
    }

    private fun fail(p: Problem) {
        settle()
        problem = p
    }

    companion object {
        /** تتحدث الترجمة بعد أن يتوقف المستخدم عن الكتابة. */
        const val PAUSE = 700L
    }
}
