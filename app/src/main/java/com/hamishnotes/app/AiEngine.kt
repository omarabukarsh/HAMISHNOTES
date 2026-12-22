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
 * نموذج الدراسة المدرَّب: يصل داخل التطبيق نفسه (assets/study)، بلا تنزيل ولا إنترنت.
 * يُنسخ مرة واحدة إلى مساحة التطبيق لأن المشغّل يفتحه بمساره. لا يخرج أي نص من الجهاز.
 */
object Ai {
    private const val DIR = "study"
    /** يكفي أطول جزء وجوابه، وهو السياق الذي حُزم به النموذج. */
    private const val CONTEXT = 1024

    private lateinit var ctx: Context
    private val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private var engine: Engine? = null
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

    /** بصمة النموذج وحجمه بالبايت: «بصمة-حجم». تدخل في مفاتيح الذاكرة، فنموذج جديد لا يأخذ أجوبة القديم. */
    var version = ""
        private set

    fun init(context: Context) {
        if (::ctx.isInitialized) return
        ctx = context.applicationContext
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        version = try { ctx.assets.open("$DIR/version.txt").bufferedReader().use { it.readText().trim() } } catch (t: Throwable) { "" }
        ready = version.isNotEmpty() && !am.isLowRamDevice && Build.SUPPORTED_ABIS.any { it == "arm64-v8a" || it == "x86_64" }
        // النماذج الكبيرة التي كانت تُنزَّل أُلغيت: تُحذف ملفاتها لتعود مساحتها (غيغابايتات)
        AppController.scope.launch(Dispatchers.IO) { try { File(ctx.filesDir, "models").deleteRecursively() } catch (t: Throwable) {} }
    }

    private fun file(): File {
        val size = version.substringAfter('-').toLong()
        val dir = File(ctx.noBackupFilesDir, DIR).apply { mkdirs() }
        val out = File(dir, "$version.litertlm")
        if (out.length() == size) return out
        // نسخة أقدم من النموذج، أو نسخ لم يكتمل
        dir.listFiles()?.forEach { it.delete() }
        val tmp = File(dir, "part")
        tmp.outputStream().use { o -> ctx.assets.open("$DIR/model.litertlm").use { it.copyTo(o, 1 shl 20) } }
        check(tmp.length() == size && tmp.renameTo(out)) { "study model copy" }
        return out
    }

    private suspend fun open(): Engine {
        engine?.let { return it }
        engineStatus = L("تجهيز النموذج…", "Preparing the model…")
        try {
            RichReader.release()
            return withContext(dispatcher) {
                val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)
                val cache = File(ctx.cacheDir, DIR).apply { mkdirs() }
                val e = Engine(EngineConfig(modelPath = file().path, backend = Backend.CPU(threads), maxNumTokens = CONTEXT, cacheDir = cache.path))
                try {
                    e.initialize()
                } catch (t: Throwable) {
                    e.close()
                    throw t
                }
                loaded = true
                engine = e
                e
            }
        } finally {
            engineStatus = ""
        }
    }

    /** سؤال واحد وجواب واحد بالصيغة التي دُرّب عليها النموذج (StudyGen). الأول فالأول. */
    suspend fun ask(prompt: String, maxChars: Int): String {
        running.incrementAndGet()
        idleJob?.cancel()
        try {
            return turn.withLock {
                val e = open()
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
        engine?.close()
        engine = null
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
