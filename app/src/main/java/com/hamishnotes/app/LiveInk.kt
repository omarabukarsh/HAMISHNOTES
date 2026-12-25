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

    /** قلم الرصاص: الصورة تحمل «الشدة» وحدها (PencilInk)، والحبيبات واللون عند العرض، فيطابق المحفوظ. */
    private fun drawPencil(ds: DrawScope, cur: Bitmap, pts: List<Pt>, color: Color, width: Float, l: Int, t: Int, r: Int, b: Int) {
        val w = ds.size.width
        val n = pts.size
        val px = width * w
        if (done == 0) cur.eraseColor(0xFF000000.toInt())
        val from = maxOf(1, done)
        val upTo = n - 2
        if (upTo >= from) {
            val c = android.graphics.Canvas(cur)
            c.translate(-l.toFloat(), -t.toFloat())
            PencilInk.drawField(c, PencilInk.runs(pts, w, from, upTo), px)
            done = upTo + 1
        }
        val box = PencilInk.boxOf(pts, w, maxOf(px, 1f) * 0.6f + 2f)
        if (!box.intersect(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat())) return
        val tail = PencilInk.runs(pts, w, maxOf(1, n - 1), n - 1)
        ds.drawIntoCanvas { cv ->
            PencilInk.layer(cv.nativeCanvas, box, color.toArgb(), w) { c ->
                c.drawBitmap(cur, l.toFloat(), t.toFloat(), null)
                PencilInk.drawField(c, tail, px)
            }
        }
    }

    /** يُرسم تراكميًا فقط الخط المتصل العادي (غير المتقطع، وغير الشكل). */
    fun handles(style: Int, sharp: Boolean): Boolean = style == LineStyle.SOLID && !sharp

    fun release() {
        bmp?.recycle()
        bmp = null
        img = null
        outline = null
    }

    /**
     * يرسم الخط الحي في ds (حجمها حجم الصفحة). visible: الجزء الظاهر من الصفحة بإحداثياتها.
     * gen: رقم الخط الحالي (يتغير مع كل خط جديد).
     */
    fun draw(ds: DrawScope, pts: List<Pt>, color: Color, width: Float, tool: Tool, visible: Rect, gen: Int) {
        val n = pts.size
        if (n == 0) return
        val w = ds.size.width
        val l = floor(visible.left.coerceIn(0f, ds.size.width)).toInt()
        val t = floor(visible.top.coerceIn(0f, ds.size.height)).toInt()
        val r = ceil(visible.right.coerceIn(0f, ds.size.width)).toInt()
        val b = ceil(visible.bottom.coerceIn(0f, ds.size.height)).toInt()
        if (r - l < 1 || b - t < 1) return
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

        if (tool == Tool.PENCIL) {
            drawPencil(ds, cur, pts, color, width, l, t, r, b)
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
        val o: PenOutline? = if (pen) outline ?: PenOutline(w, width, tool).also { outline = it; done = 0 } else null
        if (o != null) {
            for (i in done until n) o.add(pts[i])
            done = n
            val sink = PathSink()
            if (o.flush(sink)) {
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
                o.tail(sink)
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
