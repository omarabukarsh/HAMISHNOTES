package com.hamishnotes.app

import android.content.Context
import android.graphics.Bitmap
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc
import java.io.File
import java.nio.channels.FileChannel

/**
 * القراءة المحسّنة على الجهاز: يفتح النماذج من ملف التطبيق عند الحاجة، ويقرأ صفحة واحدة في كل مرة،
 * ويغلق النماذج بعد التوقف عن القراءة حتى لا تبقى في الذاكرة.
 */
object RichReader {
    private val lock = Mutex()
    private var models: RichModels? = null
    private var analyzer: RichAnalyzer? = null
    private var closing: Job? = null

    /** تعذّر تشغيل المكتبات على هذا الجهاز: تبقى الملخصات على القراءة العادية. */
    @Volatile var unavailable = false
        private set

    private fun open(c: Context): RichAnalyzer {
        analyzer?.let { return it }
        if (!OpenCVLoader.initLocal()) throw UnsatisfiedLinkError("opencv")
        val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
        val m = RichModels({ name ->
            c.assets.openFd("rich/$name").use { fd ->
                java.io.FileInputStream(fd.fileDescriptor).channel.use { it.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength) }
            }
        }, { name -> c.assets.open("rich/$name").use { it.readBytes().toString(Charsets.UTF_8) } }, threads)
        models = m
        return RichAnalyzer(RichNets(m)).also { analyzer = it }
    }

    /**
     * @param page صورة الصفحة، أو null لصفحة فارغة (قالب): لا يُقرأ منها إلا كتابة المستخدم
     * @param ink كتابة المستخدم وحدها على أبيض، أو null
     * يعيد null عند الفشل.
     */
    suspend fun read(c: Context, page: Bitmap?, height: Int, printed: List<OcrWord>, typed: Boolean, hand: List<OcrWord>, ink: Bitmap?): RichPage? {
        while (!unavailable) {
            // نموذج الدراسة يعمل الآن: ننتظره. ثم تُفرَّغ ذاكرته قبل فتح نماذج القراءة (8GB لا تتسع للاثنين براحة)
            while (Ai.busy) delay(300)
            lock.withLock {
                if (!Ai.busy) {
                    if (Ai.loaded) Ai.closeEngine()
                    return readLocked(c, page, height, printed, typed, hand, ink)
                }
            }
        }
        return null
    }

    /** يغلق نماذج القراءة (بعد انتهاء الصفحة الجارية) قبل تحميل نموذج الدراسة. */
    suspend fun release() {
        lock.withLock {
            closing?.cancel()
            withContext(Dispatchers.Default) { models?.close() }
            models = null
            analyzer = null
        }
    }

    private suspend fun readLocked(c: Context, page: Bitmap?, height: Int, printed: List<OcrWord>, typed: Boolean, hand: List<OcrWord>, ink: Bitmap?): RichPage? {
        return run {
            closing?.cancel()
            try {
                withContext(Dispatchers.Default) {
                    val a = open(c)
                    val img = page?.let { bgr(it) } ?: Mat(height, WIDTH, CvType.CV_8UC3, Scalar(255.0, 255.0, 255.0))
                    val pen = ink?.let { bgr(it) }
                    try {
                        a.read(img, printed, typed || page == null, hand, pen, RichPage.READER)
                    } finally {
                        img.release()
                        pen?.release()
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: LinkageError) {
                unavailable = true
                null
            } catch (t: Throwable) {
                android.util.Log.w("RichReader", "page failed", t)
                null
            } finally {
                closing = AppController.scope.launch {
                    delay(30_000)
                    lock.withLock {
                        withContext(Dispatchers.Default) { models?.close() }
                        models = null
                        analyzer = null
                    }
                }
            }
        }
    }

    const val WIDTH = 1800

    private fun bgr(b: Bitmap): Mat {
        val rgba = Mat()
        Utils.bitmapToMat(b, rgba)
        return Mat().also {
            Imgproc.cvtColor(rgba, it, Imgproc.COLOR_RGBA2BGR)
            rgba.release()
        }
    }

    /** بطارية منخفضة دون شحن، أو حرارة عالية: تنتظر القراءة في الخلفية. */
    fun deviceBusy(c: Context): Boolean = try {
        val bm = c.getSystemService(BatteryManager::class.java)
        val level = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 100
        val low = level in 1..15 && bm?.isCharging == false
        val hot = Build.VERSION.SDK_INT >= 29 &&
            (c.getSystemService(PowerManager::class.java)?.currentThermalStatus ?: 0) >= PowerManager.THERMAL_STATUS_SEVERE
        low || hot
    } catch (t: Throwable) {
        false
    }
}

/**
 * القراءة المحسّنة المحفوظة لمستند. اسم كل ملف بصمة محتوى الصفحة (مصدرها وكلماتها وكتابتها)، فلا يتأثر
 * بترتيب الصفحات أو إدراجها، وتغيّر الصفحة يعطي بصمة جديدة فتُقرأ هي وحدها من جديد.
 */
class RichStore(private val dir: File) {
    private val keys: MutableSet<Long> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private val cache = object : android.util.LruCache<Long, RichPage>(12) {}

    init {
        dir.list()?.forEach { n -> if (n.endsWith(".json")) n.removeSuffix(".json").toULongOrNull(16)?.let { keys.add(it.toLong()) } }
    }

    private fun file(key: Long) = File(dir, key.toULong().toString(16) + ".json")

    fun has(key: Long) = key in keys

    fun get(key: Long): RichPage? {
        if (key !in keys) return null
        cache.get(key)?.let { return it }
        return try {
            RichPage.fromJson(file(key).readText()).also { cache.put(key, it) }
        } catch (t: Throwable) {
            keys.remove(key)
            null
        }
    }

    fun put(key: Long, page: RichPage) {
        dir.mkdirs()
        val tmp = File(dir, file(key).name + ".tmp")
        tmp.writeText(page.toJson())
        if (!tmp.renameTo(file(key))) return
        cache.put(key, page)
        keys.add(key)
    }

    /** يحذف قراءات صفحات تغيّرت أو حُذفت. */
    fun keepOnly(used: Set<Long>) {
        for (k in keys.toList()) if (k !in used) {
            keys.remove(k)
            cache.remove(k)
            file(k).delete()
        }
    }

    fun clear() = keepOnly(emptySet())

    companion object {
        fun key(ref: PageRef, ocr: OcrPage): Long {
            var h = RichPage.READER * 1_000_003L + ref.src.hashCode()
            fun add(v: Int) { h = (h xor v.toLong()) * 1099511628211L; h = h xor (h ushr 32) }
            add(ref.index)
            add(ocr.version)
            for (w in ocr.words) {
                add(w.text.hashCode())
                add(w.l.toRawBits()); add(w.t.toRawBits()); add(w.r.toRawBits()); add(w.b.toRawBits())
            }
            return h
        }
    }
}
