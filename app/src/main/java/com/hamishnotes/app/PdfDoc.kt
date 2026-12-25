package com.hamishnotes.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

/**
 * صفحة في المستند. src:
 *  "main"          الملف الأصلي
 *  "part:<ملف>"    ملف PDF أُضيف لاحقًا
 *  "blank:<قالب>"  صفحة فارغة
 */
data class PageRef(val src: String, val index: Int, val ratio: Float) {
    /**
     * الصفحة نفسها، ولو تغيّر مقاسها المؤقت إلى الحقيقي. الصفحات الفارغة لا رقم يميّزها (قالب واحد لصفحات كثيرة)،
     * ومقاسها معروف دائمًا، فتُقارن بالكائن نفسه.
     */
    fun samePage(o: PageRef?): Boolean =
        this === o || o != null && !src.startsWith("blank:") && src == o.src && index == o.index
}

/**
 * ذاكرة مؤقتة للصفحات المرسومة، بحد أقصى للذاكرة حتى لا تمتلئ مع الملفات الكبيرة.
 * النسخ الصغيرة (معاينة سريعة أثناء التمرير والمصغرات) في ذاكرة منفصلة حتى لا تطردها الصفحات الكبيرة.
 */
object PageCache {
    private val cache = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 5L).coerceAtMost(160L * 1024L * 1024L).toInt()
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val small = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 12L).coerceAtMost(40L * 1024L * 1024L).toInt()
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private fun isSmall(key: String) = key.substringAfterLast(':').toIntOrNull()?.let { it <= SMALL_MAX } ?: false

    fun get(key: String): Bitmap? = if (isSmall(key)) small.get(key) else cache.get(key)

    fun put(key: String, bmp: Bitmap) {
        if (isSmall(key)) small.put(key, bmp) else cache.put(key, bmp)
    }

    fun removePrefix(prefix: String) {
        cache.snapshot().keys.filter { it.startsWith(prefix) }.forEach { cache.remove(it) }
        small.snapshot().keys.filter { it.startsWith(prefix) }.forEach { small.remove(it) }
    }

    private const val SMALL_MAX = 480
}

/** عرض نسخة المعاينة السريعة (تظهر فورًا أثناء التمرير السريع، ثم تُستبدل بالنسخة الواضحة). */
const val PREVIEW_W = 360

/** كل عروض الصفحات التي قد تكون محفوظة (المعاينة، ونتائج [renderWidthFor])، من الأصغر. */
private val cachedWidths = (listOf(PREVIEW_W) + (200..2400 step 200)).sorted()

/** عرض الرسم الواضح لصفحة معروضة بعرض wPx (مقرّب حتى تُعاد الاستفادة من الذاكرة المؤقتة). */
fun renderWidthFor(wPx: Int): Int = if (wPx <= 0) 0 else (((wPx + 199) / 200) * 200).coerceAtMost(2400)

/** ذاكرة مؤقتة للصور المضافة فوق الصفحات. */
object ImageCache {
    private val cache = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 8L).coerceAtMost(96L * 1024L * 1024L).toInt()
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun get(key: String): Bitmap? = cache.get(key)

    fun put(key: String, bmp: Bitmap) {
        cache.put(key, bmp)
    }
}

/** ملف صفحات مفتوح. لا يُستعمل إلا من خيط واحد في الوقت نفسه (PdfDoc يضمن ذلك). */
interface PageSource {
    val pageCount: Int

    /** عرض الصفحة ÷ ارتفاعها. */
    fun ratio(index: Int): Float

    /** يرسم الصفحة على خلفية بيضاء في الصورة التي يعيدها [target] لمقاسها (وتحويلها إن وُجد). */
    fun render(index: Int, target: (Int, Int) -> Pair<Bitmap, Matrix?>): Bitmap

    fun close()
}

/** ملف PDF على الجهاز. يرمي استثناءً إن كان تالفًا أو محميًا. */
class PdfFileSource(file: File) : PageSource {
    private val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = try {
        PdfRenderer(pfd)
    } catch (t: Throwable) {
        try {
            pfd.close()
        } catch (e: Throwable) {
        }
        throw t
    }

    override val pageCount: Int = renderer.pageCount

    override fun ratio(index: Int): Float {
        val p = renderer.openPage(index)
        try {
            return if (p.height > 0) p.width.toFloat() / p.height.toFloat() else PdfDoc.DEFAULT_RATIO
        } finally {
            p.close()
        }
    }

    override fun render(index: Int, target: (Int, Int) -> Pair<Bitmap, Matrix?>): Bitmap {
        val p = renderer.openPage(index)
        try {
            val (b, m) = target(p.width, p.height)
            b.eraseColor(android.graphics.Color.WHITE)
            p.render(b, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            return b
        } finally {
            p.close()
        }
    }

    override fun close() {
        try {
            renderer.close()
        } catch (e: Throwable) {
        }
        try {
            pfd.close()
        } catch (e: Throwable) {
        }
    }
}

class PdfDoc private constructor(private val id: String, private val opener: (File) -> PageSource) {
    private val sources = HashMap<String, PageSource>()
    @Volatile private var closed = false
    private var released = false

    /** قائمة الصفحات الظاهرة بالترتيب (حالة يراقبها الواجهة). */
    var pages by mutableStateOf<List<PageRef>>(emptyList())
        private set

    val count: Int get() = pages.size

    fun ratio(i: Int): Float = pages.getOrNull(i)?.ratio ?: 0.707f

    fun replacePages(list: List<PageRef>) {
        pages = list
    }

    private fun key(ref: PageRef, widthPx: Int): String = "$id:${ref.src}:${ref.index}:$widthPx"

    fun cached(ref: PageRef?, widthPx: Int): Bitmap? =
        if (ref == null) null else PageCache.get(key(ref, widthPx))

    /** أي صورة محفوظة للصفحة دون رسم جديد: أقرب عرض يكفي [want]، وإلا أكبر ما يوجد دونه. */
    fun bestCached(ref: PageRef?, want: Int): Bitmap? {
        if (ref == null) return null
        for (w in cachedWidths) if (w >= want) cached(ref, w)?.let { return it }
        for (w in cachedWidths.asReversed()) if (w < want) cached(ref, w)?.let { return it }
        return null
    }

    /** يفتح ملف PDF كمصدر صفحات ويعيد صفحاته بمقاساتها. خارج الخيط الرئيسي. */
    fun addSource(srcKey: String, file: File): List<PageRef> {
        val n = openSource(srcKey, file)
        val refs = (0 until n).map { PageRef(srcKey, it, 0f) }
        refs.forEach { probe(it) }
        return refs.map { it.copy(ratio = known(it) ?: DEFAULT_RATIO) }
    }

    /** يفتح الملف دون فتح صفحاته، ويعيد عددها. */
    private fun openSource(srcKey: String, file: File): Int {
        val s = opener(file)
        synchronized(this) {
            if (closed) {
                s.close()
                return 0
            }
            sources[srcKey] = s
            ratios[srcKey] = FloatArray(s.pageCount)
        }
        return s.pageCount
    }

    // ---------- مقاسات الصفحات ----------

    /**
     * نسبة كل صفحة في كل ملف مصدر؛ 0 = لم تُعرف بعد. تُقرأ دون قفل PdfDoc: القفل محجوز طوال رسم الصفحة،
     * والخيط الرئيسي لا ينتظره.
     */
    private val ratios = java.util.concurrent.ConcurrentHashMap<String, FloatArray>()

    /** نسبة الصفحة المعروفة (الصفحات الفارغة تحمل نسبتها معها)، أو null إن لم تُعرف بعد. */
    private fun known(ref: PageRef): Float? {
        if (ref.src.startsWith("blank:")) return ref.ratio
        return ratios[ref.src]?.getOrNull(ref.index)?.takeIf { it > 0f }
    }

    /** مقاسها في القائمة مؤقت، ويمكن قراءته من ملفها. */
    fun needsProbe(ref: PageRef): Boolean = ratios[ref.src]?.getOrNull(ref.index)?.let { it <= 0f } ?: false

    /** يقرأ مقاس صفحة واحدة من الملف إن لم يُعرف. خارج الخيط الرئيسي. */
    fun probe(ref: PageRef) {
        synchronized(this) {
            val list = ratios[ref.src] ?: return
            if (closed || ref.index !in list.indices || list[ref.index] > 0f) return
            // صفحة تالفة: تأخذ المقاس المعتاد، ولا تمنع فتح بقية الملف
            list[ref.index] = try {
                sources[ref.src]?.ratio(ref.index)?.takeIf { it > 0f && it.isFinite() } ?: DEFAULT_RATIO
            } catch (t: Throwable) {
                DEFAULT_RATIO
            }
        }
    }

    /** يضع المقاسات المعروفة مكان المؤقتة في القائمة. ترتيب الصفحات لا يتغيّر. من الخيط الرئيسي. */
    fun applyKnownRatios() {
        var changed = false
        val next = pages.map { r ->
            val k = known(r)
            if (k == null || k == r.ratio) r else { changed = true; r.copy(ratio = k) }
        }
        if (changed) pages = next
    }

    /** المقاسات كما عُرفت حتى الآن، لحفظها للفتح القادم. */
    fun knownRatios(): Map<String, FloatArray> = ratios.mapValues { it.value.copyOf() }

    private fun seed(srcKey: String, saved: FloatArray?) {
        val list = ratios[srcKey] ?: return
        if (saved != null && saved.size == list.size) saved.copyInto(list)
    }

    private fun draw(ref: PageRef, widthPx: Int): Bitmap? {
        if (ref.src.startsWith("blank:")) {
            val h = (widthPx / ref.ratio).toInt().coerceAtLeast(1)
            val b = Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888)
            val style = Templates.parse(ref.src)
            Templates.draw(Canvas(b), widthPx.toFloat(), h.toFloat(), style.first, style.second)
            return b
        }
        val src = sources[ref.src] ?: return null
        if (ref.index < 0 || ref.index >= src.pageCount) return null
        return src.render(ref.index) { pw, ph ->
            val h = (widthPx * ph.toFloat() / pw).toInt().coerceAtLeast(1)
            Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888) to null
        }
    }

    /**
     * للعرض على الشاشة: تُخزَّن في الذاكرة المؤقتة.
     * alive: إن أصبح false أثناء انتظار الدور (الصفحة خرجت من الشاشة بالتمرير السريع) يُلغى الرسم.
     */
    fun render(ref: PageRef?, widthPx: Int, alive: () -> Boolean = { true }): Bitmap? {
        if (ref == null || widthPx <= 0) return null
        val k = key(ref, widthPx)
        PageCache.get(k)?.let { return it }
        waiting.incrementAndGet()
        val bmp: Bitmap = try {
            synchronized(this) {
                if (closed || !alive()) return null
                // ربما رسمها طلب آخر أثناء الانتظار
                PageCache.get(k)?.let { return it }
                draw(ref, widthPx)
            } ?: return null
        } finally {
            waiting.decrementAndGet()
        }
        if (closed) return null
        PageCache.put(k, bmp)
        return bmp
    }

    /**
     * جزء من الصفحة بدقة الشاشة (للتكبير الكبير): الصفحة كلها بعرض fullW، ويُرسم منها المستطيل
     * (left, top, w, h) فقط. صورة جديدة غير مخزّنة، يجب على المستدعي تحريرها بـ recycle().
     */
    fun renderRegion(ref: PageRef?, fullW: Int, left: Int, top: Int, w: Int, h: Int, alive: () -> Boolean = { true }): Bitmap? {
        if (ref == null || fullW <= 0 || w <= 0 || h <= 0) return null
        waiting.incrementAndGet()
        try {
            return region(ref, fullW, left, top, w, h, alive)
        } finally {
            waiting.decrementAndGet()
        }
    }

    private fun region(ref: PageRef, fullW: Int, left: Int, top: Int, w: Int, h: Int, alive: () -> Boolean): Bitmap? {
        return synchronized(this) {
            if (closed || !alive()) return null
            if (ref.src.startsWith("blank:")) {
                val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val fullH = fullW / ref.ratio
                val c = Canvas(b)
                c.translate(-left.toFloat(), -top.toFloat())
                val style = Templates.parse(ref.src)
                Templates.draw(c, fullW.toFloat(), fullH, style.first, style.second)
                return b
            }
            val src = sources[ref.src] ?: return null
            if (ref.index < 0 || ref.index >= src.pageCount) return null
            src.render(ref.index) { pw, _ ->
                val k = fullW.toFloat() / pw
                val m = Matrix()
                m.setScale(k, k)
                m.postTranslate(-left.toFloat(), -top.toFloat())
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) to m
            }
        }
    }

    /** رسوم للشاشة تنتظر القفل أو تُرسم الآن: القراءة في الخلفية تتنحى عنها. */
    private val waiting = java.util.concurrent.atomic.AtomicInteger()

    /**
     * للقراءة في الخلفية: كصورة [renderFresh]، لكن على أجزاء يُترك القفل بينها، فلا تنتظر صفحة تظهر على الشاشة
     * إلا جزءًا واحدًا على الأكثر. null إن توقفت ([alive]) أو تعذرت.
     */
    fun renderForReading(ref: PageRef, widthPx: Int, alive: () -> Boolean): Bitmap? {
        if (ref.src.startsWith("blank:")) return if (alive()) renderFresh(ref, widthPx) else null
        probe(ref)
        val h = (widthPx / (known(ref) ?: return null)).toInt().coerceAtLeast(1)
        val band = (h + READ_BANDS - 1) / READ_BANDS
        var strip: Bitmap? = null
        val out = Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888)
        var done = false
        try {
            val part = Bitmap.createBitmap(widthPx, band, Bitmap.Config.ARGB_8888).also { strip = it }
            val canvas = Canvas(out)
            for (top in 0 until h step band) {
                while (waiting.get() > 0 && alive() && !closed) Thread.sleep(8)
                synchronized(this) {
                    if (closed || !alive()) return null
                    val src = sources[ref.src] ?: return null
                    if (ref.index < 0 || ref.index >= src.pageCount) return null
                    src.render(ref.index) { pw, _ ->
                        val k = widthPx.toFloat() / pw
                        part to Matrix().apply { setScale(k, k); postTranslate(0f, -top.toFloat()) }
                    }
                }
                canvas.drawBitmap(part, 0f, top.toFloat(), null)
            }
            done = true
            return out
        } finally {
            strip?.recycle()
            if (!done) out.recycle()
        }
    }

    /** للقراءة الضوئية: صورة جديدة غير مخزّنة، يجب على المستدعي تحريرها بـ recycle(). */
    fun renderFresh(ref: PageRef?, widthPx: Int): Bitmap? {
        if (ref == null || widthPx <= 0) return null
        return synchronized(this) {
            if (closed) return null
            draw(ref, widthPx)
        }
    }

    /** لا رسم جديدًا بعد الآن. يعود فورًا، ثم [close] خارج الخيط الرئيسي. */
    fun stop() {
        closed = true
        PageCache.removePrefix("$id:")
    }

    fun close() {
        val first = !closed
        closed = true
        synchronized(this) {
            if (!released) {
                released = true
                sources.values.forEach { it.close() }
                sources.clear()
            }
        }
        // بعد stop قد يكون المستند نفسه فُتح من جديد: صوره له
        if (first) PageCache.removePrefix("$id:")
    }

    companion object {
        const val DEFAULT_RATIO = 0.707f
        private const val READ_BANDS = 3

        /**
         * يفتح المستند دون انتظار مقاسات كل الصفحات: تُقرأ مقاسات الصفحة [at] وما حولها فقط، وتأخذ البقية
         * مقاسها مؤقتًا حتى تُقرأ في الخلفية (probe ثم applyKnownRatios).
         *
         * @param saved قائمة الصفحات المحفوظة (null = المستند لم يُعدَّل، فكل صفحات الملف الأصلي بالترتيب).
         *   نسبة 0 فيها = لم تكن معروفة عند الحفظ.
         * @param sizes مقاسات محفوظة من فتح سابق (ملف المصدر ← نسبة كل صفحة)
         */
        fun open(
            id: String,
            main: File,
            partsDir: File,
            saved: List<PageRef>?,
            at: Int = 0,
            sizes: Map<String, FloatArray> = emptyMap(),
            opener: (File) -> PageSource = ::PdfFileSource
        ): PdfDoc {
            val doc = PdfDoc(id, opener)
            try {
                val n = doc.openSource("main", main)
                doc.seed("main", sizes["main"])
                val all = (0 until n).map { PageRef("main", it, 0f) }
                var list = all
                if (saved != null) {
                    val failed = HashSet<String>()
                    saved.map { it.src }
                        .filter { it.startsWith("part:") }
                        .distinct()
                        .forEach { k ->
                            try {
                                doc.openSource(k, File(partsDir, k.removePrefix("part:")))
                                doc.seed(k, sizes[k])
                            } catch (e: Throwable) {
                                failed.add(k)
                            }
                        }
                    // المقاسات المحفوظة مع ترتيب الصفحات صحيحة: لا تُقرأ من الملف مرة أخرى
                    for (r in saved) {
                        val a = doc.ratios[r.src] ?: continue
                        if (r.ratio > 0f && r.index in a.indices && a[r.index] <= 0f) a[r.index] = r.ratio
                    }
                    list = saved.filter { it.src !in failed }.ifEmpty { all }
                }
                val here = at.coerceIn(0, maxOf(0, list.lastIndex))
                for (i in here - 1..here + 2) list.getOrNull(i)?.let { doc.probe(it) }
                val guess = list.getOrNull(here)?.let { doc.known(it) } ?: DEFAULT_RATIO
                doc.replacePages(list.map { it.copy(ratio = doc.known(it) ?: guess) })
                return doc
            } catch (t: Throwable) {
                doc.close()
                throw t
            }
        }
    }
}
