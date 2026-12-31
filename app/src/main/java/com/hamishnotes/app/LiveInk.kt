package com.hamishnotes.app

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.ceil
import kotlin.math.floor

/**
 * خطوط رصاص رُفع عنها القلم ولم تجهز صورتها، وقد بدأ خط بعدها: كل خط صورة صغيرة بحجمه تُرسم مرة واحدة.
 * لا تُرسم مروراته مباشرة على الشاشة: كرت الشاشة ينفذ الأوامر بعد انتهائها كلها، فيرى كل مرور
 * التراكم الأخير لا ما كان تحته، فيغمق الخط لحظة.
 */
internal class PencilStills {
    private class Still(val bmp: Bitmap?, val left: Float, val top: Float, val w: Float, val color: Color, val visible: Rect)

    private val map = java.util.IdentityHashMap<Ink, Still>()

    fun draw(ds: DrawScope, ink: Ink, color: Color, visible: Rect, density: PencilDensity?, live: LiveInkRaster) {
        val w = ds.size.width
        val s = map[ink]?.takeIf { it.w == w && it.color == color && it.visible == visible }
            ?: make(ds, ink, color, visible, density, live).also { map[ink] = it }
        s.bmp?.let { b -> ds.drawIntoCanvas { it.nativeCanvas.drawBitmap(b, s.left, s.top, null) } }
    }

    private fun make(ds: DrawScope, ink: Ink, color: Color, visible: Rect, density: PencilDensity?, live: LiveInkRaster): Still {
        val w = ds.size.width
        val box = PencilInk.boxOf(ink.pts, w, PencilInk.padOf(ink.width * w, false))
        if (!box.intersect(visible.left, visible.top, visible.right, visible.bottom)) return Still(null, 0f, 0f, w, color, visible)
        val l = floor(box.left)
        val t = floor(box.top)
        val b = Bitmap.createBitmap((ceil(box.right) - l).toInt().coerceAtLeast(1), (ceil(box.bottom) - t).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(b).apply { translate(-l, -t) }
        if (!live.show(c, ink.pts, color, ink.width, w, visible, density))
            PencilInk.draw(c, ink.pts, color.toArgb(), ink.width, w, density = density, keep = false)
        return Still(b, l, t, w, color, visible)
    }

    /** ينسى ما لم يعد معلّقًا (بلا recycle: قد تكون الصورة في الإطار الجاري). */
    fun keep(pending: List<Ink>) {
        if (map.isNotEmpty()) map.keys.removeAll { k -> pending.none { it === k } }
    }
}

/**
 * الخط الحي أثناء الكتابة، مرسوم تراكميًا: كل مقطع يُرسم مرة واحدة في صورة بحجم الجزء الظاهر
 * من الصفحة (بدقة الشاشة)، وفي كل إطار تُرسم المقاطع الجديدة فقط، فلا يثقل الرسم مع طول الخط.
 * الشكل مطابق لـ drawInk: نفس المنحنيات عبر منتصفات النقاط ونفس السماكة، وقلم الحبر والفرشاة
 * بنفس الشكل المملوء (PenOutline: أجزاؤه النهائية في الصورة والذيل فقط في كل إطار).
 * كل الأقلام تُرسم بلون كامل في الصورة وتُطبَّق شفافيتها على الصورة كلها (فلا تتداخل المقاطع داكنةً).
 */
internal class LiveInkRaster {
    private var bmp: Bitmap? = null
    private var img: ImageBitmap? = null
    private val scope = CanvasDrawScope()
    private var left = 0
    private var top = 0
    private var scaleW = 0f
    private var gen = -1
    /** عدد النقاط التي رُسمت مقاطعها النهائية في الصورة. */
    private var done = 0
    /** قلم الحبر والفرشاة: شكل الخط التراكمي، وعدد النقاط التي أُدخلت فيه. */
    private var outline: PenOutline? = null
    /** انتشار الحبر (InkSpread.kt): بداية توقيت الخط الحالي، وهل ينتشر. */
    private var t0 = 0L
    private var spread = false

    /** قلم الرصاص: ما اكتمل من مرورات الخط على نفسه (صورة جاهزة)، وتراكمها فوق ما قبلها. */
    private var baked: Bitmap? = null
    private var hasBaked = false
    private var under: PencilDensity? = null
    private var splitter: PassSplitter? = null
    /** أول قطعة في المرور الحالي. */
    private var passFrom = 1
    /** ما رُسم هنا آخر مرة: عدد نقاطه، وأولها وأوسطها وآخرها. */
    private var lastN = 0
    private var last: List<Pt> = emptyList()

    /**
     * الخط الذي رُفع عنه القلم هو ما رُسم هنا، وقد زادت في آخره نقاط وصلت مع الرفع: يُعرض من هنا
     * حتى تجهز صورته، ولا يُرسم من جديد إلا ما زاد.
     */
    fun holds(pts: List<Pt>): Boolean =
        bmp != null && lastN in 1..pts.size && last[0] === pts[0] && last[1] === pts[lastN - 1] && last[2] === pts[lastN / 2]

    /**
     * قلم الرصاص: الصورة تحمل «شدة» المرور الحالي وحدها (PencilInk)، والحبيبات واللون عند العرض، فيطابق
     * المحفوظ. حين يعود القلم فوق خطه يُثبَّت المرور السابق مرة واحدة ويبدأ آخر فوقه.
     */
    private fun drawPencil(out0: android.graphics.Canvas, w: Float, cur: Bitmap, pts: List<Pt>, color: Color, width: Float, l: Int, t: Int, r: Int, b: Int, before: PencilDensity?) {
        val n = pts.size
        val px = width * w
        val pad = PencilInk.padOf(px, false)
        val argb = color.toArgb()
        val field = android.graphics.Canvas(cur).apply { translate(-l.toFloat(), -t.toFloat()) }
        if (done == 0) {
            cur.eraseColor(0xFF000000.toInt())
            if (hasBaked) baked?.eraseColor(0)
            hasBaked = false
            under = null
            splitter = PassSplitter(width)
            passFrom = 1
        }
        val sp = splitter ?: PassSplitter(width).also { splitter = it }
        fun visibleBox(a: Int, z: Int): android.graphics.RectF? =
            PencilInk.boxOf(pts.subList(a, z + 1), w, pad).takeIf { it.intersect(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat()) }
        fun paint(from: Int, to: Int) {
            if (to >= from) PencilInk.drawField(field, PencilInk.runs(pts, w, from, to), px)
        }
        var from = maxOf(1, done)
        // القطعة الأخيرة تتغير مع النقطة التالية، فلا تُثبَّت
        val upTo = n - 2
        for (k in sp.count..maxOf(0, upTo)) {
            if (!sp.add(pts[k].x, pts[k].y)) continue
            paint(from, k - 1)
            from = k
            val pass = passFrom
            val box = visibleBox(pass - 1, k - 1)
            passFrom = k
            if (box == null) continue
            val d = under ?: (before?.copy() ?: PencilDensity.of(android.graphics.RectF(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat()), w) ?: continue).also { under = it }
            val out = baked?.takeIf { it.width == cur.width && it.height == cur.height }
                ?: Bitmap.createBitmap(cur.width, cur.height, Bitmap.Config.ARGB_8888).also { baked?.recycle(); baked = it }
            hasBaked = true
            val c = android.graphics.Canvas(out).apply { translate(-l.toFloat(), -t.toFloat()) }
            PencilInk.layer(c, box, argb, w, d, w) { it.drawBitmap(cur, l.toFloat(), t.toFloat(), null) }
            out.markChanged()
            val s = d.w / w
            d.deposit(listOf(android.graphics.RectF(box.left * s, box.top * s, box.right * s, box.bottom * s))) {
                PencilInk.drawField(it, PencilInk.runs(pts, d.w, pass, k - 1), width * d.w)
            }
            field.drawRect(box.left - 1f, box.top - 1f, box.right + 1f, box.bottom + 1f, android.graphics.Paint().apply { this.color = 0xFF000000.toInt() })
        }
        if (upTo >= from) {
            paint(from, upTo)
            from = upTo + 1
        }
        done = maxOf(done, from)
        val tail = PencilInk.runs(pts, w, maxOf(1, n - 1), n - 1)
        if (hasBaked) baked?.let { out0.drawBitmap(it, l.toFloat(), t.toFloat(), null) }
        val box = visibleBox(minOf(passFrom, n - 1).coerceAtLeast(1) - 1, n - 1) ?: return
        PencilInk.layer(out0, box, argb, w, under ?: before, w) { c ->
            c.drawBitmap(cur, l.toFloat(), t.toFloat(), null)
            PencilInk.drawField(c, tail, px)
        }
    }

    /** يرسم خط الرصاص الذي هنا (holds) على لوحة أخرى بإحداثيات الصفحة، إن كان المكان والعرض كما هما. */
    fun show(c: android.graphics.Canvas, pts: List<Pt>, color: Color, width: Float, w: Float, visible: Rect, before: PencilDensity?): Boolean {
        val cur = bmp ?: return false
        if (!holds(pts) || w != scaleW || left != floor(visible.left.coerceAtLeast(0f)).toInt() || top != floor(visible.top.coerceAtLeast(0f)).toInt()) return false
        drawPencil(c, w, cur, pts, color, width, left, top, left + cur.width, top + cur.height, before)
        lastN = pts.size
        last = listOf(pts[0], pts[lastN - 1], pts[lastN / 2])
        return true
    }

    /** هل ما زال جزء من الخط الحي ينتشر؟ */
    fun growing(): Boolean = spread && outline?.growing((InkSpread.clock() - t0).toFloat()) == true

    /** رُفع القلم: آخر الخط يكمل انتشاره وحده، والصورة تعود لخط جديد. null = اكتمل. */
    fun lift(ink: Ink): SpreadTail? {
        val o = outline ?: return null
        if (!spread || done > ink.pts.size) return null
        val now = (InkSpread.clock() - t0).toFloat()
        for (i in done until ink.pts.size) o.add(ink.pts[i], if (InkSpread.resting) InkSpread.OLD else now)
        if (!o.growing(now)) return null
        outline = null
        done = 0
        gen = -1
        InkSpread.hold(ink, t0 + (o.newest() + InkSpread.MS).toLong() + 1L)
        return SpreadTail(ink, o, scaleW, t0)
    }

    /** يُرسم تراكميًا فقط الخط المتصل العادي (غير المتقطع، وغير الشكل). */
    fun handles(style: Int, sharp: Boolean): Boolean = style == LineStyle.SOLID && !sharp

    fun release() {
        bmp?.recycle()
        bmp = null
        img = null
        outline = null
        baked?.recycle()
        baked = null
        hasBaked = false
        under = null
    }

    /**
     * يرسم الخط الحي في ds (حجمها حجم الصفحة). visible: الجزء الظاهر من الصفحة بإحداثياتها.
     * gen: رقم الخط الحالي (يتغير مع كل خط جديد). before: تراكم الرصاص المثبّت تحته.
     */
    fun draw(ds: DrawScope, pts: List<Pt>, color: Color, width: Float, tool: Tool, visible: Rect, gen: Int, before: PencilDensity? = null, spreads: Boolean = false) {
        val n = pts.size
        if (n == 0) return
        val w = ds.size.width
        val l = floor(visible.left.coerceIn(0f, ds.size.width)).toInt()
        val t = floor(visible.top.coerceIn(0f, ds.size.height)).toInt()
        val r = ceil(visible.right.coerceIn(0f, ds.size.width)).toInt()
        val b = ceil(visible.bottom.coerceIn(0f, ds.size.height)).toInt()
        if (r - l < 1 || b - t < 1) return
        val fresh = gen != this.gen
        if (fresh) { t0 = InkSpread.clock(); spread = spreads }
        val now = if (spread) (InkSpread.clock() - t0).toFloat() else 0f
        var cur = bmp
        if (cur == null || cur.width != r - l || cur.height != b - t) {
            cur?.recycle()
            cur = Bitmap.createBitmap(r - l, b - t, Bitmap.Config.ARGB_8888)
            bmp = cur
            img = cur.asImageBitmap()
            done = 0
            outline = null
        } else if (l != left || t != top || w != scaleW || gen != this.gen || n < done) {
            cur.eraseColor(0)
            done = 0
            outline = null
        }
        left = l
        top = t
        scaleW = w
        this.gen = gen

        lastN = if (tool == Tool.PENCIL) n else 0
        last = if (tool == Tool.PENCIL) listOf(pts[0], pts[n - 1], pts[n / 2]) else emptyList()
        if (tool == Tool.PENCIL) {
            ds.drawIntoCanvas { drawPencil(it.nativeCanvas, w, cur, pts, color, width, l, t, r, b, before) }
            return
        }
        val pen = tool == Tool.FOUNTAIN || tool == Tool.BRUSH
        // لون كامل في الصورة، والشفافية (الأقلام الشفافة ولون المستخدم) على الطبقة كلها
        val layerAlpha = when (tool) {
            Tool.HIGHLIGHTER -> 0.35f
            else -> color.alpha
        }
        val c = color.copy(alpha = 1f)
        val strokePx = width * w
        fun at(i: Int) = Offset(pts[i].x * w, pts[i].y * w)
        fun mid(i: Int) = Offset((pts[i].x + pts[i + 1].x) / 2f * w, (pts[i].y + pts[i + 1].y) / 2f * w)
        /** بداية القطعة k في buildPath: النقطة الأولى أو منتصف (k-1, k). */
        fun start(k: Int) = if (k == 1) at(0) else mid(k - 1)

        // قلم الحبر والفرشاة: الأجزاء النهائية الجديدة من الشكل المملوء فقط (InkOutline.kt)
        val o: PenOutline? = if (pen) outline ?: PenOutline(w, width, tool).also { it.spread = spread; outline = it; done = 0 } else null
        if (o != null) {
            // ما رُسم من قبل (تغيّر الجزء الظاهر) يعود مكتملًا؛ وكذلك إن تأخر الجهاز
            val born = if (!spread || InkSpread.resting || (done == 0 && !fresh)) InkSpread.OLD else now
            for (i in done until n) o.add(pts[i], born)
            done = n
            val sink = PathSink()
            if (o.flush(sink, now)) {
                val path = sink.path.asComposePath()
                scope.draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(img!!), Size(cur.width.toFloat(), cur.height.toFloat())) {
                    translate(-l.toFloat(), -t.toFloat()) { drawPath(path, c) }
                }
            }
        }

        // المقاطع النهائية الجديدة فقط
        val upTo = n - 2
        if (!pen && upTo >= maxOf(1, done)) {
            val from = maxOf(1, done)
            scope.draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(img!!), Size(cur.width.toFloat(), cur.height.toFloat())) {
                translate(-l.toFloat(), -t.toFloat()) {
                    for (i in from..upTo) {
                        val p = Path()
                        val s = start(i)
                        val e = mid(i)
                        p.moveTo(s.x, s.y)
                        p.quadraticBezierTo(at(i).x, at(i).y, e.x, e.y)
                        drawPath(p, c, style = Stroke(strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
            }
            done = upTo + 1
        }

        // عرض الصورة + الذيل الحي (آخر قطعة تتغير مع النقطة التالية)
        fun drawTail(d: DrawScope) {
            if (o != null) {
                val sink = PathSink()
                o.tail(sink, now)
                d.drawPath(sink.path.asComposePath(), c)
                return
            }
            val p = Path()
            val s = if (n == 1) at(0) else start(n - 1)
            val e = at(n - 1)
            p.moveTo(s.x, s.y)
            p.lineTo(if (n == 1) e.x + 0.01f else e.x, e.y)
            d.drawPath(p, c, style = Stroke(strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        val image = img ?: return
        if (layerAlpha < 1f) {
            ds.drawIntoCanvas { cv ->
                cv.saveLayer(
                    androidx.compose.ui.geometry.Rect(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat()),
                    Paint().apply { alpha = layerAlpha }
                )
                ds.drawImage(image, IntOffset.Zero, IntSize(image.width, image.height), IntOffset(l, t), IntSize(r - l, b - t))
                drawTail(ds)
                cv.restore()
            }
        } else {
            ds.drawImage(image, IntOffset.Zero, IntSize(image.width, image.height), IntOffset(l, t), IntSize(r - l, b - t))
            drawTail(ds)
        }
    }
}
