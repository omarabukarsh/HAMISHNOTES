package com.hamishnotes.app

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * الصفحات أثناء القرصة. القائمة لا يوجد فيها إلا ما كان ظاهرًا قبل القرصة، فالتصغير دون إفلات كان يكشف
 * خلفية سوداء مكان الصفحات المجاورة. هنا تُرسم خلف القائمة، في أماكنها، من صورها المحفوظة فقط:
 * لا تُرسم صفحة من جديد قبل رفع الأصابع.
 */

/** موضع صفحة بإحداثيات القائمة قبل تحويل القرصة. */
internal class PinchPage(val index: Int, val left: Int, val top: Int, val width: Int, val height: Int)

/**
 * الصفحات التي تكشفها القرصة خارج القائمة ([0, vh]): موضع الشاشة = موضع القائمة × k + ty.
 * @param first أول صفحة ظاهرة، و[firstOffset] ما اختفى منها فوق الحافة
 */
internal fun pagesUnderPinch(
    count: Int, ratio: (Int) -> Float, first: Int, firstOffset: Int,
    listLeft: Int, listWidth: Int, vh: Int, pad: Int, gap: Int, k: Float, ty: Float
): List<PinchPage> {
    if (count <= 0 || k <= 0f || first !in 0 until count) return emptyList()
    val from = -ty / k
    val to = (vh - ty) / k
    if (from >= 0f && to <= vh) return emptyList()
    val w = (listWidth - 2 * pad).coerceAtLeast(1)
    fun h(i: Int) = (w / ratio(i)).roundToInt().coerceAtLeast(1)
    val out = ArrayList<PinchPage>()
    fun add(i: Int, top: Int, h: Int) {
        // الصفحة كلها داخل القائمة: القائمة ترسمها
        if ((top < 0 && top + h > from) || (top + h > vh && top < to)) out.add(PinchPage(i, listLeft + pad, top, w, h))
    }
    val y0 = pad - firstOffset
    var y = y0
    var i = first
    while (i < count && y < to) {
        val ph = h(i)
        add(i, y, ph)
        y += ph + gap
        i++
    }
    y = y0
    i = first - 1
    while (i >= 0 && y - gap > from) {
        val ph = h(i)
        y -= ph + gap
        add(i, y, ph)
        i--
    }
    return out
}

/** نتيجة تطبيق التكبير: المقياس والإزاحة الأفقية وموضع التمرير. */
internal class ZoomSpot(val scale: Float, val pan: Float, val page: Int, val offset: Int)

/**
 * موضع المستند بعد تكبير بنسبة [rIn] مع إبقاء نقطة المحتوى التي كانت تحت [prev] تحت [now].
 * الحساب مطلق (فهرس صفحة + إزاحة) فلا يتأثر بتأخر التخطيط.
 */
internal fun zoomSpot(
    count: Int, ratio: (Int) -> Float, s0: Float, pan: Float, first: Int, firstOffset: Int,
    vw: Float, pad: Float, gap: Float, rIn: Float, prev: Offset, now: Offset, minScale: Float, maxScale: Float
): ZoomSpot {
    fun pageH(i: Int, sc: Float): Float = (vw * sc - 2f * pad).coerceAtLeast(1f) / ratio(i)
    val s1 = (s0 * rIn).coerceIn(minScale, maxScale)
    val r = s1 / s0

    // أفقي
    val newPan = if (s1 <= 1.001f) 0f
    else ((pan + prev.x) * r - now.x).coerceIn(0f, vw * (s1 - 1f))

    // رأسي: نحدد الصفحة والنسبة داخلها تحت أصابعنا قبل التكبير
    var dFirst = 0f
    for (k in 0 until first) dFirst += pageH(k, s0) + gap
    val yc = dFirst + firstOffset + prev.y - pad
    var p = 0
    var d = 0f
    while (p < count - 1 && d + pageH(p, s0) + gap <= yc) {
        d += pageH(p, s0) + gap
        p++
    }
    val frac = if (yc <= 0f) 0f else ((yc - d) / pageH(p, s0)).coerceIn(0f, 1f)

    // ثم نحسب موضع التمرير الجديد بحيث تبقى نفس النقطة تحت now
    var d1 = 0f
    for (k in 0 until p) d1 += pageH(k, s1) + gap
    val newPos = (d1 + frac * pageH(p, s1) - now.y + pad).coerceAtLeast(0f)
    var q = 0
    var dq = 0f
    while (q < count - 1 && dq + pageH(q, s1) + gap <= newPos) {
        dq += pageH(q, s1) + gap
        q++
    }
    return ZoomSpot(s1, newPan, q, (newPos - dq).roundToInt().coerceAtLeast(0))
}

/**
 * ما أُضيف فوق الصفحة (صور، هايلايتر، نص، خط اليد، ملاحظات) في صورة شفافة واحدة، تُجهَّز وقت السكون.
 * التمييز والأشرطة اللاصقة ليست فيها: تُرسم مباشرة، فلا ينكشف ما تحت شريط لم تجهز صورته.
 */
internal object PinchLayers {
    const val WIDTH = 900

    class Entry(val key: ThumbKey, val night: Boolean, val bmp: Bitmap) {
        val img: ImageBitmap = bmp.asImageBitmap()
    }

    private val cache = object : LruCache<String, Entry>(
        (Runtime.getRuntime().maxMemory() / 10L).coerceAtMost(48L * 1024L * 1024L).toInt()
    ) {
        override fun sizeOf(key: String, value: Entry): Int = value.bmp.byteCount
    }

    fun has(k: ThumbKey): Boolean = !k.ink.isNullOrEmpty() || !k.texts.isNullOrEmpty() || !k.images.isNullOrEmpty() || !k.notes.isNullOrEmpty()

    fun ready(doc: String, page: Int, key: ThumbKey, night: Boolean): Boolean =
        cache.get("$doc/$page")?.let { it.night == night && it.key == key } == true

    /** صورة هذه الصفحة، ولو سبقت آخر تعديل عليها بلحظات؛ لا صورة صفحة أخرى أخذت رقمها. */
    fun get(doc: String, page: Int, ref: PageRef?, night: Boolean): Entry? =
        cache.get("$doc/$page")?.takeIf { it.night == night && ref != null && it.key.ref?.samePage(ref) == true }

    fun put(doc: String, page: Int, e: Entry) { cache.put("$doc/$page", e) }

    fun render(doc: String, k: ThumbKey, ratio: Float, night: Boolean): Entry {
        val b = Bitmap.createBitmap(WIDTH, (WIDTH / ratio).roundToInt().coerceIn(1, 4 * WIDTH), Bitmap.Config.ARGB_8888)
        fun c(col: Color) = if (night) nightOf(col) else col
        fun inks(l: List<Ink>) = if (night) l.map { it.copy(color = nightOf(it.color)) } else l
        Exporter.drawPageLayers(
            android.graphics.Canvas(b), WIDTH.toFloat(), doc, emptyList(), k.images ?: emptyList(), inks(k.ink ?: emptyList()),
            // الملاحظة المطوية والرابط أيقونتان في القارئ، لا نص على الصفحة
            (k.texts ?: emptyList()).filter { !it.sticky && it.linkDoc == null }.map { it.copy(color = c(it.color)) },
            (k.notes ?: emptyList()).map { it.copy(color = c(Color(it.color)).toArgb(), ink = inks(it.ink)) },
            emptyList()
        )
        return Entry(k, night, b)
    }
}

internal fun DocSession.layersKey(pdf: PdfDoc, i: Int) =
    ThumbKey(pdf.pages.getOrNull(i), annotations[i], marks[i], texts[i], images[i], notes[i], tapes[i])

/** لون ورق الصفحة: أبيض، أو لون قالب الصفحة الفارغة. */
internal fun paperOf(ref: PageRef?): Color {
    val src = ref?.src
    return if (src != null && src.startsWith("blank:")) Color(Templates.parse(src).second) else Color.White
}

/** ما بعد آخر تمرير أو كتابة قبل تجهيز صور الطبقات. */
private const val PREPARE_DELAY_MS = 900L
/** كم صفحة قبل الظاهر وبعده تكفي لأصغر تصغير. */
internal const val PINCH_AROUND = 6

/** ترسم خلف القائمة الصفحات التي كشفتها القرصة. توضع بحجم القائمة نفسه وقبلها. */
@Composable
internal fun PinchBackdrop(s: DocSession, pdf: PdfDoc, k: () -> Float, tx: () -> Float, ty: () -> Float) {
    LaunchedEffect(s, pdf) {
        snapshotFlow {
            val still = k() == 1f && !s.listState.isScrollInProgress
            val first = s.listState.firstVisibleItemIndex
            val last = first + s.listState.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1) - 1
            // قراءة الخرائط هنا تعيد التجهيز بعد كل تعديل
            listOf<Any?>(still, first, last, AppController.nightPages, pdf.pages, IdentityKey(s.annotations), IdentityKey(s.texts), IdentityKey(s.images), IdentityKey(s.notes))
        }.collectLatest { v ->
            if (v[0] != true) return@collectLatest
            delay(PREPARE_DELAY_MS)
            val first = v[1] as Int
            val last = v[2] as Int
            val night = v[3] as Boolean
            // الظاهر أولًا ثم الأقرب فالأقرب
            val order = (first - PINCH_AROUND..last + PINCH_AROUND).filter { it in 0 until pdf.count }
                .sortedBy { if (it < first) first - it else if (it > last) it - last else 0 }
            for (i in order) {
                val key = s.layersKey(pdf, i)
                if (key.ref == null || !PinchLayers.has(key) || PinchLayers.ready(s.id, i, key, night)) continue
                val ratio = pdf.ratio(i)
                val e = withContext(PageThumbs.dispatcher) {
                    try {
                        PinchLayers.render(s.id, key, ratio, night)
                    } catch (t: Throwable) {
                        null
                    }
                }
                if (e != null) PinchLayers.put(s.id, i, e)
            }
        }
    }
    // صور الصفحات التي اختيرت لهذه القرصة (تبقى هي نفسها حتى نهايتها)
    val held = remember(s, pdf) { HashMap<Int, ImageBitmap>() }
    Canvas(Modifier.fillMaxSize()) {
        val kk = k()
        val x = tx()
        val y = ty()
        if (kk == 1f && x == 0f && y == 0f) {
            held.clear()
            return@Canvas
        }
        val listW = (size.width * s.scale).roundToInt().coerceAtLeast(1)
        val left = if (listW < size.width) (size.width.roundToInt() - listW) / 2 else -s.panX.roundToInt()
        val pages = pagesUnderPinch(
            pdf.count, pdf::ratio, s.listState.firstVisibleItemIndex, s.listState.firstVisibleItemScrollOffset,
            left, listW, size.height.roundToInt(), 12.dp.roundToPx(), 14.dp.roundToPx(), kk, y
        )
        if (pages.isEmpty()) return@Canvas
        val night = AppController.nightPages
        withTransform({
            translate(x, y)
            scale(kk, kk, Offset.Zero)
        }) {
            for (p in pages) drawSavedPage(s, pdf, p, night, held)
        }
    }
}

private class IdentityKey(private val o: Any) {
    override fun equals(other: Any?) = other is IdentityKey && other.o === o
    override fun hashCode() = System.identityHashCode(o)
}

private val nightFilter by lazy { ColorFilter.colorMatrix(ColorMatrix(NightMatrix)) }

private fun DrawScope.drawSavedPage(s: DocSession, pdf: PdfDoc, p: PinchPage, night: Boolean, held: HashMap<Int, ImageBitmap>) {
    val ref = pdf.pages.getOrNull(p.index) ?: return
    val at = IntOffset(p.left, p.top)
    val dst = IntSize(p.width, p.height)
    val w = p.width.toFloat()
    val paper = paperOf(ref)
    drawRect(if (night) nightOf(paper) else paper, Offset(p.left.toFloat(), p.top.toFloat()), Size(w, p.height.toFloat()))
    val img = held[p.index] ?: pdf.bestCached(ref, renderWidthFor(p.width))?.asImageBitmap()?.also { held[p.index] = it }
    if (img != null) drawImage(img, IntOffset.Zero, IntSize(img.width, img.height), at, dst, colorFilter = if (night) nightFilter else null)
    translate(p.left.toFloat(), p.top.toFloat()) {
        s.marks[p.index]?.forEach { m ->
            val strong = Exporter.markColor(m.color, strong = true)
            val col = if (m.level >= 2) strong else Exporter.markColor(m.color, strong = false)
            for (r in m.rects) drawMarkRect(col, r, w, night)
            if (m.level < 2) for (r in m.strongRects) drawMarkRect(strong, r, w, night)
        }
    }
    PinchLayers.get(s.id, p.index, ref, night)?.let {
        drawImage(it.img, IntOffset.Zero, IntSize(it.img.width, it.img.height), at, dst)
    }
    val tapes = s.tapes[p.index]
    if (!tapes.isNullOrEmpty()) translate(p.left.toFloat(), p.top.toFloat()) {
        drawIntoCanvas { cv -> tapes.forEach { drawTapeNative(cv.nativeCanvas, it, w) } }
    }
}
