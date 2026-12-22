package com.hamishnotes.app

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.InputData
import com.google.ai.edge.litertlm.ResponseCallback
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.SessionConfig
import java.io.File
import java.util.concurrent.CountDownLatch

/**
 * النموذج اللغوي على الجهاز. يصل مقسّمًا داخل حزمة التطبيق (assets/study)، ويُجمع مرة واحدة في ملف
 * لأن المشغّل يفتحه بمساره. لا اتصال بالإنترنت، ولا يخرج أي نص من الجهاز.
 */
class StudyModel internal constructor(private val engine: Engine) : StudyLm, AutoCloseable {

    override fun ask(prompt: String, maxChars: Int): String {
        val greedy = SessionConfig(SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0))
        engine.createSession(greedy).use { s ->
            val sb = StringBuilder()
            val done = CountDownLatch(1)
            var failed: Throwable? = null
            s.generateContentStream(listOf(InputData.Text(prompt)), object : ResponseCallback {
                override fun onNext(response: String) {
                    sb.append(response)
                    // حد للطول: جواب لا ينتهي يُقطع
                    if (sb.length > maxChars) s.cancelProcess()
                }
                override fun onDone() = done.countDown()
                override fun onError(throwable: Throwable) {
                    failed = throwable
                    done.countDown()
                }
            })
            done.await()
            if (sb.isEmpty()) failed?.let { throw it }
            return sb.toString().trim()
        }
    }

    override fun close() = engine.close()

    companion object {
        private const val DIR = "study"
        /** سياق كافٍ لأطول جزء وجوابه، وذاكرة أقل من سياق النموذج الكامل. */
        private const val CONTEXT = 1024

        private fun parts(ctx: Context) = ctx.assets.list(DIR).orEmpty().filter { it.startsWith("model.") }.sorted()

        /** الحزمة موجودة، والجهاز 64 بت وذاكرته تكفي. */
        fun available(ctx: Context): Boolean {
            if (Build.SUPPORTED_ABIS.none { it == "arm64-v8a" || it == "x86_64" }) return false
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            return !am.isLowRamDevice && parts(ctx).isNotEmpty()
        }

        private fun file(ctx: Context): File {
            val id = ctx.assets.open("$DIR/version.txt").bufferedReader().use { it.readText().trim() }
            val size = id.substringAfter('-').toLong()
            val dir = File(ctx.noBackupFilesDir, DIR).apply { mkdirs() }
            val out = File(dir, "$id.litertlm")
            if (out.length() == size) return out
            // نسخة أقدم من النموذج أو نسخ لم يكتمل
            dir.listFiles()?.forEach { it.delete() }
            val tmp = File(dir, "part")
            tmp.outputStream().use { o -> parts(ctx).forEach { p -> ctx.assets.open("$DIR/$p").use { it.copyTo(o, 1 shl 20) } } }
            check(tmp.length() == size && tmp.renameTo(out)) { "study model copy" }
            return out
        }

        /** يحمّل النموذج (خارج خيط الواجهة). أغلقه عند الانتهاء ليعيد الذاكرة. */
        fun open(ctx: Context): StudyModel {
            val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)
            val cache = File(ctx.cacheDir, DIR).apply { mkdirs() }
            val e = Engine(EngineConfig(modelPath = file(ctx).path, backend = Backend.CPU(threads), maxNumTokens = CONTEXT, cacheDir = cache.path))
            try {
                e.initialize()
            } catch (t: Throwable) {
                e.close()
                throw t
            }
            return StudyModel(e)
        }
    }
}
