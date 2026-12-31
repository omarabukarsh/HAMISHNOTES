package com.hamishnotes.app

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * طبقة الخطوط المثبّتة كصورة: خطوط الصفحة تُرسم مرة واحدة في Bitmap، وتُعرض بأمر drawImage واحد.
 *  - الصورة الأساسية للصفحة كاملة بعرض حتى 2400 (مثل صورة صفحة PDF)، بأحجام مقرّبة كل 200 بكسل
 *    فالتغيّرات الصغيرة في الحجم لا تعيد الرسم
 *  - خط جديد في آخر القائمة: يُرسم وحده فوق نسخة من الصورة في الخلفية (لا على الخيط الرئيسي)
 *  - أي تغيير آخر (مسح، تراجع، تلوين، الوضع الليلي): إعادة رسم كاملة في الخلفية،
 *    وتبقى الصورة القديمة ظاهرة حتى تجهز الجديدة (مرة كل 100 ms على الأكثر أثناء المسح)
 *  - عند التكبير أكثر من دقة الصورة الأساسية: طبقة حادة بحجم الجزء الظاهر فقط تُرسم بدقة الشاشة
 *    بعد توقف الحركة
 *  - الصفحة الفارغة بلا صورة، والصورة تبقى في ذاكرة مشتركة بعد خروج الصفحة فتعود فورًا
 * الرسم بنفس drawInk، فشكل الخطوط لا يتغير.
 */
private const val MAX_W = 2400
private const val MAX_PIXELS = 2400L * 3400L
private const val RENDER_GAP_MS = 100L
/** إعادة الرسم بالحجم الجديد بعد أن يتوقف التقريب/التصغير؛ وقبلها تبقى الصورة الحالية مكبّرة. */
private const val RESIZE_DELAY_MS = 250L
/** الطبقة الحادة تُرسم بعد أن يثبت الجزء الظاهر هذه المدة. */
private const val SHARP_DELAY_MS = 150L
/** أقصى انتظار للصورة الحادة قبل عرض الأساسية وفيها خط جديد. */
private const val WAIT_SHARP_MS = 400L
/** الطبقة الحادة فقط إذا كانت الصفحة على الشاشة أعرض من الصورة الأساسية بهذه النسبة. */
internal const val SHARP_MIN_RATIO = 1.15f

/**
 * حجم الصورة الأساسية لصفحة معروضة بحجم w×h بكسل: عرض مقرّب كل 200 بحد 2400، وحد للبكسلات.
 * [exact]: بعرض الصفحة نفسه بلا تقريب (صفحة فيها رصاص): حبيباته بعد التحجيم تختلف عما ظهر تحت القلم.
 */
internal fun inkBitmapSize(w: Int, h: Int, exact: Boolean = false): IntSize {
    if (w <= 0 || h <= 0) return IntSize.Zero
    var bw = (if (exact) w else renderWidthFor(w)).coerceAtMost(MAX_W).toDouble()
    var bh = h.toDouble() * bw / w
    if (bw * bh > MAX_PIXELS) {
        val f = sqrt(MAX_PIXELS / (bw * bh))
        bw *= f
        bh *= f
    }
    return IntSize(bw.toInt().coerceAtLeast(1), bh.toInt().coerceAtLeast(1))
}

/**
 * موضع الصورة من الصفحة: بكسل الصورة = نقطة الصفحة × scale + (dx, dy)
 * (نقاط الخطوط نسبية لعرض الصفحة).
 */
private data class Spec(val w: Int, val h: Int, val scale: Float, val dx: Float, val dy: Float)

/** يرسم الخطوط فوق صورة موجودة (نفس drawInk المستعمل على الشاشة). */
private fun drawStrokesInto(bmp: Bitmap, strokes: List<Ink>, night: Boolean, spec: Spec, under: Boolean, density: PencilDensity? = null, check: () -> Unit = {}) {
    inkRenders.incrementAndGet()
    val canvas = androidx.compose.ui.graphics.Canvas(bmp.asImageBitmap())
    CanvasDrawScope().draw(
        Density(1f), LayoutDirection.Ltr, canvas, Size(bmp.width.toFloat(), bmp.height.toFloat())
    ) {
        translate(spec.dx, spec.dy) {
            for (s in strokes) {
                check()
                val col = if (night) nightOf(s.color) else s.color
                if (under) drawUnder(s, col, scaleW = spec.scale) else drawStroke(s, col, scaleW = spec.scale, density = density)
            }
        }
    }
}

/** تراكم الرصاص لهذه الصورة، أو null إن لم يكن في [strokes] رصاص. */
private fun densityFor(spec: Spec, strokes: List<Ink>): PencilDensity? =
    if (strokes.none { it.isPencil() }) null
    else PencilDensity.of(android.graphics.RectF(-spec.dx, -spec.dy, spec.w - spec.dx, spec.h - spec.dy), spec.scale)

/** خطوط هذه القائمة هي خطوط old كما هي ثم خطوط جديدة بعدها. */
private fun extends(old: List<Ink>, new: List<Ink>): Boolean {
    if (new.size < old.size) return false
    for (i in old.indices) if (new[i] !== old[i]) return false
    return true
}

private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

/** صورة أساسية محفوظة لصفحة خرجت من الشاشة. */
private class StoredInk(val bitmap: Bitmap, val drawn: List<Ink>, val night: Boolean, val spec: Spec, val density: PencilDensity? = null)

/** ذاكرة مشتركة لصور الحبر، بحد أقصى للذاكرة؛ الصورة المطرودة تُحرَّر. */
private object InkStore {
    private val cache = object : LruCache<String, StoredInk>(
        (Runtime.getRuntime().maxMemory() / 8L).coerceAtMost(96L * 1024L * 1024L).toInt()
    ) {
        override fun sizeOf(key: String, value: StoredInk): Int = value.bitmap.byteCount + (value.density?.bytes ?: 0)

        override fun entryRemoved(evicted: Boolean, key: String, oldValue: StoredInk, newValue: StoredInk?) {
            // take() يأخذ الصورة لاستعمالها، فلا تُحرَّر إلا عند الطرد أو الاستبدال
            if (evicted || (newValue != null && newValue.bitmap !== oldValue.bitmap)) oldValue.bitmap.recycle()
        }
    }

    fun take(key: String): StoredInk? = cache.remove(key)

    /** نظرة فقط: الصورة تبقى للذاكرة، وقد تُحرَّر لاحقًا. */
    fun peek(key: String): StoredInk? = cache.get(key)

    fun put(key: String, v: StoredInk) {
        cache.put(key, v)
    }
}

/** كم مرة رُسمت صورة خطوط (للاختبارات). */
internal val inkRenders = java.util.concurrent.atomic.AtomicInteger()

/**
 * صور الخطوط الجاهزة كما هي الآن، لمن يعرض الصفحة خارج مكانها (القرصة) دون رسمها من جديد:
 * صورة الصفحة الموجودة في القائمة، أو المحفوظة لصفحة خرجت منها. على الخيط الرئيسي.
 */
internal object ReadyInk {
    class Result(val bitmap: Bitmap?, val image: ImageBitmap?)

    private val none = Result(null, null)
    private val live = HashMap<String, Raster>()

    private fun attach(key: String, r: Raster) { live[key] = r }

    private fun detach(key: String, r: Raster) { if (live[key] === r) live.remove(key) }

    @Composable
    fun Track(key: String, r: Any) {
        DisposableEffect(key, r) {
            attach(key, r as Raster)
            onDispose { detach(key, r) }
        }
    }

    /**
     * ما تراكم من الرصاص في صورة الصفحة الظاهرة (للخط الحي فوقها)؛ لا يتغير بعد نشره.
     * [without]: خط معلّق لا يُحسب على نفسه إن سبقت إحدى الصورتين (الأساسية والحادة) الأخرى إليه.
     */
    fun density(key: String, without: Ink? = null): PencilDensity? {
        val all = listOfNotNull(live["$key#"]?.takeIf { it.bitmap != null }, live[key])
        return (all.firstOrNull { r -> without == null || r.drawn.takeLast(20).none { it === without } } ?: all.lastOrNull())?.density
    }

    /**
     * أين لا يزال الخط المعلّق [ink] غائبًا عن المعروض من صور الصفحة، وعرضها الآن [pageW]؛ يُرسم فوقها
     * هناك وحده. ظهوره في الصورة وفوقها معًا، ولو إطارًا واحدًا، يغمّق الأقلام الشفافة.
     */
    fun drawMissing(ds: DrawScope, key: String, ink: Ink, pageW: Float, draw: () -> Unit) {
        fun has(r: Raster): Boolean = r.drawn.indexOfLast { it === ink } >= 0
        val base = live[key]
        if (base?.image == null) return draw()
        val inBase = has(base)
        val sharp = live["$key#"]
        val area = sharp?.shownFor(pageW)
        if (sharp == null || area == null) {
            if (!inBase) draw()
            return
        }
        val inSharp = has(sharp)
        if (inBase && inSharp) return
        if (!inBase && !inSharp) return draw()
        ds.clipRect(area.left, area.top, area.right, area.bottom, if (inSharp) ClipOp.Difference else ClipOp.Intersect) { draw() }
    }

    /** null = لا صورة تطابق [strokes]؛ ونتيجة بلا صورة = لا خطوط. */
    fun of(key: String, strokes: List<Ink>, night: Boolean): Result? {
        if (strokes.isEmpty()) return none
        live[key]?.let { r ->
            // تتبع الكتابة والمسح بنفسها في الخلفية
            val b = r.bitmap ?: return null
            return if (b.isRecycled) null else Result(b, r.image)
        }
        val s = InkStore.peek(key) ?: return null
        if (s.bitmap.isRecycled || s.night != night || s.drawn.size != strokes.size || !extends(s.drawn, strokes)) return null
        return Result(s.bitmap, s.bitmap.asImageBitmap())
    }
}

/** صورة واحدة مرسومة من خطوط الصفحة حسب Spec، تُحدَّث في الخلفية. */
private class Raster(
    private val scope: CoroutineScope,
    private val settleMs: Long,
    /** طبقة الخلفية (الهايلايتر وملء الأشكال) بدل الكتابة. */
    private val under: Boolean,
    /** صورة أخرى أوضح لم تجهز بعد: تنتظرها هذه (قليلًا) فلا تظهر باهتة قبلها. */
    private val waits: (List<Ink>) -> Boolean = { false },
    private val sharpShown: kotlinx.coroutines.flow.Flow<Int> = kotlinx.coroutines.flow.emptyFlow(),
    private val onDrawn: () -> Unit
) {
    var bitmap: Bitmap? = null
        private set
    var image: ImageBitmap? = null
        private set
    /** Spec الصورة الحالية. */
    var spec: Spec? = null
        private set
    var drawn: List<Ink> = emptyList()
        private set
    private var drawnNight = false
    /** تراكم الرصاص بعد [drawn]: نسخة جديدة مع كل رسم، فمن يقرؤها لا تتغير تحته. */
    var density: PencilDensity? = null
        private set
    /** صورة سابقة بنفس الحجم يُعاد استعمالها بدل حجز صورة جديدة. */
    private var spare: Bitmap? = null

    private var wantStrokes: List<Ink> = emptyList()
    private var wantNight = false
    private var wantSpec: Spec? = null
    private var specChangedAt = 0L
    private var lastRenderAt = 0L
    private var job: Job? = null
    private var disposed = false

    /** مكان هذه الصورة (الحادة) من الصفحة، أو null إن لم تُرسم بعرضها الحالي [pageW]. */
    fun shownFor(pageW: Float): Rect? {
        val s = spec
        if (s == null || image == null || abs(s.scale - pageW) >= 0.5f) return null
        return Rect(-s.dx, -s.dy, -s.dx + s.w, -s.dy + s.h)
    }

    fun adopt(s: StoredInk) {
        bitmap = s.bitmap
        image = s.bitmap.asImageBitmap()
        spec = s.spec
        drawn = s.drawn
        drawnNight = s.night
        density = s.density
    }

    fun update(strokes: List<Ink>, night: Boolean, spec: Spec?) {
        if (disposed) return
        if (spec != wantSpec) specChangedAt = System.currentTimeMillis()
        wantStrokes = strokes
        wantNight = night
        wantSpec = spec
        if (job?.isActive != true && needsWork()) job = scope.launch { loop() }
    }

    private fun needsWork(): Boolean {
        val ws = wantSpec ?: return bitmap != null
        if (wantStrokes.isEmpty()) return bitmap != null || drawn !== wantStrokes
        return bitmap == null || drawn !== wantStrokes || drawnNight != wantNight || spec != ws
    }

    /** على الخيط الرئيسي: الصورة الاحتياطية إن كان حجمها مناسبًا. */
    private fun takeSpare(s: Spec): Bitmap? {
        val sp = spare ?: return null
        spare = null
        if (!sp.isRecycled && sp.width == s.w && sp.height == s.h) return sp
        sp.recycle()
        return null
    }

    /** في الخلفية: صورة فارغة بحجم s (الاحتياطية بعد مسحها، أو جديدة). */
    private fun blank(reuse: Bitmap?, s: Spec): Bitmap =
        reuse?.also { it.eraseColor(0) } ?: Bitmap.createBitmap(s.w, s.h, Bitmap.Config.ARGB_8888)

    private fun show(fresh: Bitmap?, strokes: List<Ink>, night: Boolean, s: Spec?, pencil: PencilDensity? = null) {
        val old = bitmap
        bitmap = fresh
        image = fresh?.asImageBitmap()
        spec = s
        drawn = strokes
        drawnNight = night
        density = pencil
        onDrawn()
        if (old != null && old !== fresh) scope.launch {
            // الصورة القديمة قد تكون في الإطار الجاري رسمه؛ تُحفظ للاستعمال التالي بعد إطارين
            withFrameNanos { }
            withFrameNanos { }
            if (disposed) {
                old.recycle()
            } else {
                spare?.takeIf { it !== old }?.recycle()
                spare = old
            }
        }
    }

    /** الصورة الجاهزة من الخلفية: تُعرض ويُبلَّغ بها صاحب الصفحة على الخيط الرئيسي معًا. */
    private suspend fun publish(fresh: Bitmap, strokes: List<Ink>, night: Boolean, s: Spec, pencil: PencilDensity?) =
        withContext(Dispatchers.Main.immediate) {
            if (waits(strokes)) kotlinx.coroutines.withTimeoutOrNull(WAIT_SHARP_MS) { sharpShown.firstOrNull { disposed || !waits(strokes) } }
            if (disposed) fresh.recycle() else show(fresh, strokes, night, s, pencil)
        }

    /** تُراد صورة لهذا المقاس وليست جاهزة بعد. */
    fun late(): Boolean = wantSpec?.let { image == null || spec?.scale != it.scale } ?: false

    private suspend fun loop() {
        while (!disposed) {
            if (!needsWork()) return
            val s = wantSpec
            // خط آخره ما زال ينتشر (InkSpread.kt) لا يدخل الصورة بعرضه الكامل قبل أن يكتمل؛ وما قبله يدخل
            val strokes = InkSpread.ready(wantStrokes)
            val night = wantNight
            if (strokes !== wantStrokes && drawn.size == strokes.size && extends(drawn, strokes) &&
                (strokes.isEmpty() || (drawnNight == night && spec == s))
            ) {
                delay(InkSpread.wait())
                continue
            }
            // لا خطوط أو لا شيء ظاهر: بلا صورة
            if (s == null || strokes.isEmpty()) {
                show(null, strokes, night, s)
                continue
            }
            val cur = bitmap
            val curSpec = spec
            // خطوط أضيفت في آخر القائمة: تُرسم وحدها فوق نسخة من الصورة الحالية
            if (cur != null && curSpec == s && drawnNight == night && extends(drawn, strokes)) {
                val added = strokes.subList(drawn.size, strokes.size)
                val reuse = takeSpare(s)
                val before = density
                val (fresh, pencil) = withContext(Dispatchers.Default) {
                    val b = blank(reuse, s)
                    val d = if (under || added.none { it.isPencil() }) before else before?.copy() ?: densityFor(s, added)
                    android.graphics.Canvas(b).drawBitmap(cur, 0f, 0f, null)
                    drawStrokesInto(b, added, night, s, under, d)
                    b to d
                }
                publish(fresh, strokes, night, s, pencil)
                continue
            }
            val now = System.currentTimeMillis()
            val onlySpec = cur != null && drawn === strokes && drawnNight == night
            // تغيّر الحجم/الموضع وحده: الانتظار حتى تتوقف الحركة
            if (onlySpec && now - specChangedAt < settleMs) {
                delay(settleMs - (now - specChangedAt))
                continue
            }
            // إعادة رسم كاملة مرة كل 100 ms على الأكثر (المسح المتواصل)
            if (cur != null && now - lastRenderAt < RENDER_GAP_MS) {
                delay(RENDER_GAP_MS - (now - lastRenderAt))
                continue
            }
            lastRenderAt = now
            val reuse = takeSpare(s)
            val (fresh, pencil) = withContext(Dispatchers.Default) {
                val b = blank(reuse, s)
                val d = if (under) null else densityFor(s, strokes)
                drawStrokesInto(b, strokes, night, s, under, d) { ensureActive() }
                b to d
            }
            publish(fresh, strokes, night, s, pencil)
        }
    }

    /** إيقاف العمل؛ ثم release(keep) بعد انتهاء أي رسم جارٍ في الخلفية يستعمل الصورة. */
    fun dispose(release: () -> Unit) {
        disposed = true
        val j = job
        if (j != null && !j.isCompleted) {
            j.cancel()
            j.invokeOnCompletion { mainHandler.post(release) }
        } else {
            release()
        }
    }

    /** يعطي الصورة الحالية لمن يحتفظ بها (أو null) ويحرر الباقي. */
    fun release(keep: (Bitmap, List<Ink>, Boolean, Spec, PencilDensity?) -> Boolean) {
        val b = bitmap
        val s = spec
        if (b != null && s != null && !b.isRecycled && !keep(b, drawn, drawnNight, s, density)) b.recycle()
        bitmap = null
        image = null
        density = null
        spare?.recycle()
        spare = null
    }
}

/**
 * طبقة الخطوط المثبّتة لصفحة واحدة ظاهرة.
 * @param key مفتاح الصفحة في الذاكرة المشتركة (المستند والصفحة)
 * @param visible الجزء الظاهر من الصفحة بالبكسل بإحداثياتها (للطبقة الحادة عند التكبير)
 * @param pending خطوط يرسمها صاحب الصفحة فوقها حتى تظهر هنا: لا تُرسم مباشرة قبل جهوز الصورة الأولى
 * @param onDrawn يُستدعى مع كل تحديث للصور (قبل الإطار الذي يعرضه) بقوائم الخطوط المرسومة في كل صورة ظاهرة
 */
@Composable
fun InkLayer(
    key: String,
    strokes: List<Ink>,
    night: Boolean,
    visible: State<Rect>,
    modifier: Modifier = Modifier,
    under: Boolean = false,
    pending: List<Ink> = emptyList(),
    onDrawn: (List<List<Ink>>) -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    val onDrawnNow by rememberUpdatedState(onDrawn)
    // إبلاغ الصفحة في لحظة التبديل نفسها، فيختفي خطها المؤقت في الإطار الذي تظهر فيه الصورة لا بعده
    val rasters = remember { arrayOfNulls<Raster>(2) }
    fun report() {
        val b = rasters[0] ?: return
        val s = rasters[1]
        onDrawnNow(if (s?.image != null) listOf(b.drawn, s.drawn) else listOf(b.drawn))
    }
    val pendingNow by rememberUpdatedState(pending)
    val sharpShown = remember { kotlinx.coroutines.flow.MutableStateFlow(0) }
    val base = remember {
        // خط رُفع عنه القلم الآن: لا يُستبدل بصورة أقل وضوحًا قبل الحادة
        val waits = { all: List<Ink> -> rasters[1]?.late() == true && pendingNow.any { p -> all.indexOfLast { it === p } >= 0 } }
        Raster(scope, RESIZE_DELAY_MS, under, waits, sharpShown) { version++; report() }.also { r ->
            InkStore.take(key)?.let { st ->
                if (st.drawn === strokes || extends(st.drawn, strokes)) r.adopt(st) else st.bitmap.recycle()
            }
        }
    }
    ReadyInk.Track(key, base)
    val sharp = remember { Raster(scope, SHARP_DELAY_MS, under) { version++; report(); sharpShown.value++ } }
    rasters[0] = base
    rasters[1] = sharp
    ReadyInk.Track("$key#", sharp)
    var layout by remember { mutableStateOf(IntSize.Zero) }

    // الصورة المحفوظة من قبل
    LaunchedEffect(base) { report() }

    val exact = remember(strokes) { !under && strokes.any { it.isPencil() } }

    fun sharpSpec(size: IntSize, vis: Rect, exact: Boolean): Spec? {
        val bs = inkBitmapSize(size.width, size.height, exact)
        if (size.width <= 0 || bs.width <= 0) return null
        if (if (exact) size.width <= bs.width else size.width < bs.width * SHARP_MIN_RATIO) return null
        val l = floor(vis.left.coerceIn(0f, size.width.toFloat()))
        val t = floor(vis.top.coerceIn(0f, size.height.toFloat()))
        val r = ceil(vis.right.coerceIn(0f, size.width.toFloat()))
        val b = ceil(vis.bottom.coerceIn(0f, size.height.toFloat()))
        if (r - l < 1f || b - t < 1f) return null
        return Spec((r - l).toInt(), (b - t).toInt(), size.width.toFloat(), -l, -t)
    }

    SideEffect {
        val bs = inkBitmapSize(layout.width, layout.height, exact)
        // قبل معرفة الحجم: لا تحديث (حتى لا تضيع الصورة المحفوظة)
        if (bs.width > 0) base.update(strokes, night, Spec(bs.width, bs.height, bs.width.toFloat(), 0f, 0f))
        sharp.update(strokes, night, sharpSpec(layout, visible.value, exact))
    }
    // الجزء الظاهر يتغير مع التمرير دون إعادة تركيب
    val strokesNow by rememberUpdatedState(strokes)
    val nightNow by rememberUpdatedState(night)
    val exactNow by rememberUpdatedState(exact)
    // الحجم يُعرف بعد أول قياس، وتغيّره لا يعيد تركيب هذه الدالة (layout لا يُقرأ أثناء التركيب).
    // لذلك تُحدَّث الصورة الأساسية هنا أيضًا: بدونه تبقى الصفحة بلا صورة وتُرسم خطوطها كلها في كل إطار
    // (بطء واضح في الصفحات المكتوبة بعد فتح التطبيق) حتى يعيد التركيبَ تغييرٌ آخر مثل كتابة خط جديد.
    LaunchedEffect(base, sharp) {
        snapshotFlow { visible.value to layout }.collect { (vis, sz) ->
            val bs = inkBitmapSize(sz.width, sz.height, exactNow)
            if (bs.width > 0) base.update(strokesNow, nightNow, Spec(bs.width, bs.height, bs.width.toFloat(), 0f, 0f))
            sharp.update(strokesNow, nightNow, sharpSpec(sz, vis, exactNow))
        }
    }
    DisposableEffect(base) {
        onDispose {
            base.dispose {
                base.release { b, d, n, s, p ->
                    if (d.isEmpty()) false else {
                        InkStore.put(key, StoredInk(b, d, n, s, p))
                        true
                    }
                }
            }
            sharp.dispose { sharp.release { _, _, _, _, _ -> false } }
        }
    }
    Canvas(modifier.fillMaxSize().graphicsLayer().onSizeChanged { layout = it }) {
        @Suppress("UNUSED_VARIABLE")
        val v = version
        val img = base.image
        if (img == null) {
            // قبل جهوز الصورة الأولى: الرسم المباشر
            val strokes = if (pending.isEmpty()) strokes else strokes.filter { s -> pending.none { it === s } }
            var i = 0
            while (i < strokes.size) {
                val s = strokes[i]
                val col = if (night) nightOf(s.color) else s.color
                var j = i + 1
                if (!under && s.tool == Tool.PENCIL && !s.fill) {
                    while (j < strokes.size && strokes[j].tool == Tool.PENCIL && !strokes[j].fill && strokes[j].color == s.color) j++
                    drawIntoCanvas { PencilInk.drawQuick(it.nativeCanvas, strokes.subList(i, j), col.toArgb(), size.width) }
                } else if (under) drawUnder(s, col) else drawStroke(s, col)
                i = j
            }
            return@Canvas
        }
        val full = IntSize(size.width.roundToInt(), size.height.roundToInt())
        // الطبقة الحادة صالحة ما دام عرض الصفحة كما رُسمت به (موضعها بإحداثيات الصفحة)
        val sp = sharp.spec
        val sImg = sharp.image
        val useSharp = sImg != null && sp != null && abs(sp.scale - size.width) < 0.5f
        if (useSharp && sp != null && sImg != null) {
            val l = -sp.dx
            val t = -sp.dy
            clipRect(l, t, l + sp.w, t + sp.h, ClipOp.Difference) {
                drawImage(img, IntOffset.Zero, IntSize(img.width, img.height), IntOffset.Zero, full)
            }
            drawImage(
                sImg, IntOffset.Zero, IntSize(sImg.width, sImg.height),
                IntOffset(l.roundToInt(), t.roundToInt()), IntSize(sp.w, sp.h)
            )
        } else {
            drawImage(img, IntOffset.Zero, IntSize(img.width, img.height), IntOffset.Zero, full)
        }
    }
}
