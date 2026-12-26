package com.hamishnotes.app

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.async
import kotlin.math.roundToInt

/** ما يظهر فوق كل شيء من أول إطار بعد الضغط على تبويب، حتى تجهز شاشته الحية. */
internal sealed interface Cover

/** مكان صفحة على الشاشة نسبةً لمنطقة الصفحات. */
internal class PageSpot(val index: Int, val rect: Rect)

/**
 * نسخة سريعة من نوت لا صورة لها: صفحاتها الظاهرة في أماكنها نفسها، بصورها الصغيرة (صفحة وكتابة).
 * الصور من [PageThumbs] (بحدّها الثابت)، فلا ذاكرة جديدة.
 */
internal class Quick(val area: Rect, val pages: List<Page>, val night: Boolean, val over: Float = 0f) : Cover {
    class Page(val spot: PageSpot, val image: ImageBitmap, val paper: Color)
}

/**
 * أماكن الصفحات الظاهرة كما ستضعها قائمة الصفحات في PageArea تمامًا (الهوامش والفواصل نفسها)،
 * ومنها أن آخر المستند لا يرتفع عن أسفل الشاشة.
 * [over]: ما يظهر من الصفحات فوق هذه المنطقة، خلف الشريط العائم.
 */
internal fun pageSpots(
    count: Int, ratio: (Int) -> Float, first: Int, offset: Int, scale: Float, panX: Float,
    vw: Float, vh: Float, pad: Float, gap: Float, padBottom: Float, over: Float = 0f
): List<PageSpot> {
    if (count <= 0 || vw <= 0f || vh <= 0f) return emptyList()
    val w = (vw * scale).roundToInt().toFloat()
    val pw = (w - 2f * pad).coerceAtLeast(1f)
    val x = (if (w < vw) (vw - w) / 2f else -panX) + pad
    fun h(i: Int) = pw / ratio(i).coerceAtLeast(0.01f)
    val start = first.coerceIn(0, count - 1)
    val out = ArrayList<PageSpot>()
    var y = pad - offset
    var i = start
    while (i < count && y < vh) {
        out.add(PageSpot(i, Rect(x, y, x + pw, y + h(i))))
        y += h(i) + gap
        i++
    }
    // قبل أول صفحة: ما يظهر في الهامش العلوي، أو ما ينزل لأن المستند انتهى قبل أسفل الشاشة
    var down = if (i >= count) (vh - padBottom - (y - gap)).coerceAtLeast(0f) else 0f
    var top = pad - offset
    var k = start - 1
    while (k >= 0 && top + down > gap - over) {
        top -= h(k) + gap
        out.add(0, PageSpot(k, Rect(x, top, x + pw, top + h(k))))
        k--
    }
    if (k < 0) down = down.coerceAtMost((pad - top).coerceAtLeast(0f))
    return out.map { PageSpot(it.index, it.rect.translate(0f, down)) }.filter { it.rect.bottom > -over && it.rect.top < vh }
}

internal object QuickPages {
    /** يظهر في منطقة الصفحات غير الصفحات، أو لا يحق عرضه: لا نسخة سريعة. */
    fun allowed(s: DocSession): Boolean = s.status is SessionStatus.Ready && !s.isMap && s.pdf != null &&
        !s.drawerOpen && !s.summaryOpen && !s.pageMenuOpen && !s.searchOpen && s.zoomBox == null &&
        AppController.library.any { it.id == s.id } && !AppController.isLockedNow(s.id)

    private fun key(s: DocSession, i: Int) =
        ThumbKey(s.pdf?.pages?.getOrNull(i), s.annotations[i], s.marks[i], s.texts[i], s.images[i], s.notes[i], s.tapes[i])

    /** في الوضع الليلي ألوان الصور والملاحظات لا تُعكس مع الصفحة: لا نسخة سريعة لها. */
    private fun plain(s: DocSession, i: Int) = !AppController.nightPages || (s.images[i].isNullOrEmpty() && s.notes[i].isNullOrEmpty())

    /** المنطقة تبدأ تحت الشريط العائم، والصفحات تمتد خلفه إلى أعلى الشاشة. */
    private fun over(area: Rect) = if (FloatBar.on && !AppController.focusMode) area.top else 0f

    private fun spots(s: DocSession, area: Rect, density: Float, padBottom: Float): List<PageSpot> {
        val pdf = s.pdf ?: return emptyList()
        return pageSpots(
            pdf.count, pdf::ratio, s.listState.firstVisibleItemIndex, s.listState.firstVisibleItemScrollOffset,
            s.scale, s.panX, area.width, area.height, 12f * density, 14f * density, padBottom, over(area)
        )
    }

    /** النسخة إن كانت كل صورها جاهزة. */
    fun ready(s: DocSession, area: Rect, density: Float, padBottom: Float): Quick? {
        if (!allowed(s) || area.isEmpty) return null
        val list = spots(s, area, density, padBottom)
        if (list.isEmpty()) return null
        return Quick(area, list.map { sp ->
            if (!plain(s, sp.index)) return null
            val b = PageThumbs.get(s.id, sp.index, key(s, sp.index)) ?: return null
            Quick.Page(sp, b.asImageBitmap(), paperOf(s.pdf?.pages?.getOrNull(sp.index)))
        }, AppController.nightPages, over(area))
    }

    /** يجهّز الصور الناقصة في الخلفية ثم يعيد النسخة. الإلغاء يترك الانتظار وحده، والصورة تُحفظ للمرة التالية. */
    suspend fun prepare(s: DocSession, area: Rect, density: Float, padBottom: Float): Quick? {
        if (!allowed(s) || area.isEmpty) return null
        val pdf = s.pdf ?: return null
        val list = spots(s, area, density, padBottom)
        if (list.size > MAX_PAGES || list.any { !plain(s, it.index) }) return null
        list.map { sp ->
            val k = key(s, sp.index)
            AppController.scope.async(PageThumbs.dispatcher) {
                if (PageThumbs.get(s.id, sp.index, k) == null) try {
                    PageThumbs.render(s.id, pdf, k)?.let { PageThumbs.put(s.id, sp.index, k, it) }
                } catch (t: Throwable) {
                }
            }
        }.forEach { it.await() }
        return ready(s, area, density, padBottom)
    }

    /** تصغير شديد يُظهر صفحات كثيرة: تجهيزها أبطأ من الشاشة نفسها. */
    private const val MAX_PAGES = 6
}

private val nightPage by lazy { ColorFilter.colorMatrix(ColorMatrix(NightMatrix)) }

/** [full]: لا شريط أدوات حي تحتها (من المكتبة)، فيُرسم مكانه لونه. */
internal fun DrawScope.drawQuick(q: Quick, full: Boolean) {
    if (full && q.over == 0f) drawRect(Palette.ChromeRail)
    clipRect(q.area.left, q.area.top - q.over, q.area.right, q.area.bottom) {
        drawRect(Palette.ReaderDesk, q.area.topLeft - Offset(0f, q.over), Size(q.area.width, q.area.height + q.over))
        for (p in q.pages) {
            val r = p.spot.rect.translate(q.area.topLeft)
            drawRect(if (q.night) nightOf(p.paper) else p.paper, r.topLeft, r.size)
            drawImage(
                p.image, dstOffset = IntOffset(r.left.roundToInt(), r.top.roundToInt()), dstSize = IntSize(r.width.roundToInt(), r.height.roundToInt()),
                colorFilter = if (q.night) nightPage else null, filterQuality = FilterQuality.Medium
            )
        }
    }
    if (q.over > 0f) {
        val at = Offset(q.area.left, q.area.top - q.over)
        drawTopFade(q.over, at, q.area.width)
        if (full) drawFloatBar(q.over, at, q.area.width)
    }
}

/**
 * الأشرطة العائمة فوق الصفحات: تبقى ظاهرة حيّةً من خلال الغطاء فلا تختفي وتعود عند التنقل.
 */
internal object OverCover {
    private data class Spot(val bounds: Rect, val shape: Shape)

    private val spots = mutableStateMapOf<Any, Spot>()

    fun set(key: Any, bounds: Rect, shape: Shape) { spots[key] = Spot(bounds, shape) }

    fun remove(key: Any) { spots.remove(key) }

    /** مسار الأشرطة بإحداثيات لوحة أصلها [origin] في النافذة. */
    fun path(scope: DrawScope, origin: Offset): Path? {
        val path = Path()
        for (s in spots.values) if (!s.bounds.isEmpty) {
            val one = Path().apply { addOutline(s.shape.createOutline(Size(s.bounds.width, s.bounds.height), scope.layoutDirection, scope)) }
            path.addPath(one, s.bounds.topLeft - origin)
        }
        return path.takeIf { !it.isEmpty }
    }
}

internal fun Modifier.overCover(shape: Shape): Modifier = composed {
    val key = remember { Any() }
    DisposableEffect(key) { onDispose { OverCover.remove(key) } }
    onGloballyPositioned { OverCover.set(key, it.boundsInWindow(), shape) }
}

internal fun DrawScope.exceptBars(origin: Offset, block: DrawScope.() -> Unit) {
    val p = OverCover.path(this, origin)
    if (p == null) block() else clipPath(p, ClipOp.Difference, block)
}
