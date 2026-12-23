package com.hamishnotes.app

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.InputData
import com.google.ai.edge.litertlm.ResponseCallback
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.SessionConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * نموذج الدراسة المدرَّب، ومعه نموذج يحكم على البطاقات: يصلان داخل التطبيق نفسه (assets/study)، بلا تنزيل ولا إنترنت.
 * يُنسخ مرة واحدة إلى مساحة التطبيق لأن المشغّل يفتحه بمساره. لا يخرج أي نص من الجهاز.
 */
object Ai {
    private const val DIR = "study"
    /** يكفي أطول جزء وجوابه، وهو السياق الذي حُزم به النموذج. */
    private const val CONTEXT = 1024

    private lateinit var ctx: Context
    private val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    /** نموذج داخل الحزمة، وملف نصي بجانبه فيه «بصمة-حجم»، ثم إن وُجد: أماكن ما يطابق نموذج الدراسة (بداية وطول) فلا يُخزَّن مرتين. */
    private class Model(val asset: String, val stamp: String) { var version = ""; var shared = emptyList<Long>(); var engine: Engine? = null }
    private val study = Model("model.litertlm", "version.txt")
    private val judge = Model("judge.litertlm", "judge.txt")
    private var idleJob: Job? = null

    /** الجهاز 64 بت وذاكرته تكفي، والنموذج داخل الحزمة. */
    var ready by mutableStateOf(false)
        private set

    /** ما يجري عند أول تشغيل، وإلا "". */
    var engineStatus by mutableStateOf("")
        private set

    private val running = java.util.concurrent.atomic.AtomicInteger(0)
    /** طلبات تعمل الآن: القراءة المحسّنة تنتظرها (لا يجتمع النموذجان في الذاكرة). */
    val busy: Boolean get() = running.get() > 0
    @Volatile var loaded = false
        private set

    /** بصمة النموذجين. تدخل في مفاتيح الذاكرة، فنموذج جديد لا يأخذ أجوبة القديم. */
    var version = ""
        private set

    fun init(context: Context) {
        if (::ctx.isInitialized) return
        ctx = context.applicationContext
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        for (m in listOf(study, judge)) try {
            val l = ctx.assets.open("$DIR/${m.stamp}").bufferedReader().use { it.readText().trim() }.lines()
            m.shared = l.drop(1).flatMap { it.split(' ') }.filter { it.isNotEmpty() }.map { it.toLong() }
            m.version = l[0].trim()
        } catch (t: Throwable) { m.version = "" }
        version = study.version + "|" + judge.version
        ready = study.version.isNotEmpty() && judge.version.isNotEmpty() && !am.isLowRamDevice && Build.SUPPORTED_ABIS.any { it == "arm64-v8a" || it == "x86_64" }
        // النماذج الكبيرة التي كانت تُنزَّل أُلغيت: تُحذف ملفاتها لتعود مساحتها (غيغابايتات)
        AppController.scope.launch(Dispatchers.IO) { try { File(ctx.filesDir, "models").deleteRecursively() } catch (t: Throwable) {} }
    }

    private fun file(m: Model): File {
        val size = m.version.substringAfter('-').toLong()
        val dir = File(ctx.noBackupFilesDir, DIR).apply { mkdirs() }
        val out = File(dir, "${m.version}.litertlm")
        if (out.length() == size) return out
        // نسخة أقدم من النموذج، أو نسخ لم يكتمل
        dir.listFiles()?.filter { it.name != "${study.version}.litertlm" && it.name != "${judge.version}.litertlm" }?.forEach { it.delete() }
        val tmp = File(dir, "part")
        val sha = java.security.MessageDigest.getInstance("SHA-256")
        java.security.DigestOutputStream(tmp.outputStream(), sha).use { o ->
            ctx.assets.open("$DIR/${m.asset}").use { own ->
                if (m.shared.isEmpty()) own.copyTo(o, 1 shl 20) else ctx.assets.open("$DIR/${study.asset}").use { join(own, it, m.shared, o) }
            }
        }
        check(tmp.length() == size && sha.digest().joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }.startsWith(m.version.substringBefore('-')) && tmp.renameTo(out)) { "study model copy" }
        return out
    }

    /** يعيد تركيب ملف: ما في [shared] (بداية وطول، بالترتيب) من [base] بمكانه نفسه، والباقي من [own] متتاليًا. */
    internal fun join(own: java.io.InputStream, base: java.io.InputStream, shared: List<Long>, out: java.io.OutputStream) {
        val buf = ByteArray(1 shl 20)
        fun move(from: java.io.InputStream, count: Long, to: java.io.OutputStream?) {
            var left = count
            while (left > 0) {
                val n = from.read(buf, 0, minOf(left, buf.size.toLong()).toInt())
                if (n < 0) throw java.io.EOFException("study model")
                to?.write(buf, 0, n)
                left -= n
            }
        }
        var at = 0L
        for ((start, len) in shared.chunked(2).map { it[0] to it[1] }) {
            move(own, start - at, out)
            move(base, start - at, null)
            move(base, len, out)
            at = start + len
        }
        own.copyTo(out, buf.size)
    }

    private suspend fun open(m: Model): Engine {
        m.engine?.let { return it }
        engineStatus = L("تجهيز النموذج…", "Preparing the model…")
        try {
            RichReader.release()
            return withContext(dispatcher) {
                val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)
                val cache = File(ctx.cacheDir, DIR).apply { mkdirs() }
                val e = Engine(EngineConfig(modelPath = file(m).path, backend = Backend.CPU(threads), maxNumTokens = CONTEXT, cacheDir = cache.path))
                try {
                    e.initialize()
                } catch (t: Throwable) {
                    e.close()
                    throw t
                }
                loaded = true
                m.engine = e
                e
            }
        } finally {
            engineStatus = ""
        }
    }

    /** سؤال واحد وجواب واحد بالصيغة التي دُرّب عليها النموذج (StudyGen). الأول فالأول. الحكم على البطاقات له نموذجه. */
    suspend fun ask(prompt: String, maxChars: Int): String {
        running.incrementAndGet()
        idleJob?.cancel()
        try {
            return turn.withLock {
                val e = open(if (prompt.startsWith("judge\n")) judge else study)
                withContext(dispatcher) { run(e, prompt, maxChars) }
            }
        } finally {
            if (running.decrementAndGet() == 0) idleRelease()
        }
    }

    private val turn = kotlinx.coroutines.sync.Mutex()
    private suspend fun <T> kotlinx.coroutines.sync.Mutex.withLock(f: suspend () -> T): T {
        lock()
        try { return f() } finally { unlock() }
    }

    internal suspend fun run(e: Engine, prompt: String, maxChars: Int): String {
        val s = e.createSession(SessionConfig(SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0)))
        try {
            return suspendCancellableCoroutine { k ->
                val sb = StringBuilder()
                val once = AtomicBoolean()
                s.generateContentStream(listOf(InputData.Text(prompt)), object : ResponseCallback {
                    override fun onNext(response: String) {
                        sb.append(response)
                        // جواب لا ينتهي يُقطع، والإيقاف يوقفه حالًا
                        if (sb.length > maxChars || !k.isActive) s.cancelProcess()
                    }
                    override fun onDone() { if (once.compareAndSet(false, true)) k.resume(sb.toString().trim()) }
                    override fun onError(throwable: Throwable) {
                        if (once.compareAndSet(false, true)) if (sb.isEmpty()) k.resumeWithException(throwable) else k.resume(sb.toString().trim())
                    }
                })
                k.invokeOnCancellation { try { s.cancelProcess() } catch (t: Throwable) {} }
            }
        } finally {
            s.close()
        }
    }

    suspend fun closeEngine() = withContext(dispatcher) {
        for (m in listOf(study, judge)) { m.engine?.close(); m.engine = null }
        loaded = false
    }

    /** بعد دقيقة بلا طلب تعود ذاكرته للجهاز. */
    private fun idleRelease() {
        idleJob?.cancel()
        idleJob = AppController.scope.launch {
            delay(60_000)
            if (!busy) closeEngine()
        }
    }
}
