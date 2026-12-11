package com.hamishnotes.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Typeface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * مُشغّل بسيط لملفات الرسم المتجهي من ويندوز (EMF و WMF) — كود خاص بالتطبيق بلا مكتبات خارجية.
 * يكفي للمعاينات الشائعة داخل العروض: الرسوم البيانية، القصاصات الفنية، الأشكال والنصوص والصور النقطية.
 * سجلات EMF+ تُتجاهل لأن الملفات المزدوجة تحمل دائماً نسخة EMF عادية.
 */
internal object Metafile {

    fun isEmf(b: ByteArray) = b.size >= 88 && le32(b, 0) == 1 && le32(b, 40) == 0x464D4520
    fun isWmf(b: ByteArray) = b.size >= 18 && (le32(b, 0) == 0x9AC6CDD7.toInt() ||
        ((le16(b, 0) == 1 || le16(b, 0) == 2) && le16(b, 2) == 9))

    /** يرسم الملف إلى صورة شفافة لا يتجاوز أكبر بعديها maxPx. */
    fun toBitmap(data: ByteArray, maxPx: Int = 1600, wmfBounds: RectF? = null): Bitmap? = try {
        val frame = frameOf(data, wmfBounds)
        if (frame == null || frame.width() <= 0f || frame.height() <= 0f) null else {
            val k = maxPx / max(frame.width(), frame.height())
            val w = (frame.width() * k).roundToInt().coerceIn(1, maxPx)
            val h = (frame.height() * k).roundToInt().coerceIn(1, maxPx)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            draw(Canvas(bmp), data, RectF(0f, 0f, w.toFloat(), h.toFloat()), wmfBounds)
            bmp
        }
    } catch (t: Throwable) {
        null
    }

    /** نسبة العرض إلى الارتفاع للإطار المنطقي (لمعرفة الحجم الطبيعي). */
    fun frameOf(data: ByteArray, wmfBounds: RectF? = null): RectF? = when {
        isEmf(data) -> Emf(data).deviceFrame()
        isWmf(data) || wmfBounds != null -> Wmf(data, wmfBounds).frame()
        else -> null
    }

    fun draw(c: Canvas, data: ByteArray, dst: RectF, wmfBounds: RectF? = null) {
        c.save()
        c.clipRect(dst)
        try {
            if (isEmf(data)) Emf(data).play(c, dst) else Wmf(data, wmfBounds).play(c, dst)
        } catch (_: Throwable) {
        }
        c.restore()
    }

    // ================================================================== الحالة المشتركة

    private fun le16(b: ByteArray, o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)
    private fun le32(b: ByteArray, o: Int) = le16(b, o) or (le16(b, o + 2) shl 16)
    private fun s16(b: ByteArray, o: Int) = le16(b, o).toShort().toInt()
    private fun f32(b: ByteArray, o: Int) = java.lang.Float.intBitsToFloat(le32(b, o))
    private fun colorRef(v: Int) = Color.rgb(v and 0xFF, (v ushr 8) and 0xFF, (v ushr 16) and 0xFF)

    private class Pen(val style: Int, val width: Float, val color: Int)
    private class Brush(val style: Int, val color: Int, val hatch: Int = 0, val bmp: Bitmap? = null)
    private class Font(val height: Float, val escapement: Float, val weight: Int, val italic: Boolean, val underline: Boolean, val strike: Boolean, val face: String)

    private class State(
        var pen: Pen = Pen(0, 0f, Color.BLACK),
        var brush: Brush = Brush(0, Color.WHITE),
        var font: Font = Font(12f, 0f, 400, false, false, false, "Arial"),
        var textColor: Int = Color.BLACK,
        var bkColor: Int = Color.WHITE,
        var bkMode: Int = 1,
        var textAlign: Int = 0,
        var fillMode: Path.FillType = Path.FillType.EVEN_ODD,
        var mapMode: Int = 1,
        var winOrg: PointF = PointF(0f, 0f),
        var winExt: PointF = PointF(1f, 1f),
        var vpOrg: PointF = PointF(0f, 0f),
        var vpExt: PointF = PointF(1f, 1f),
        var winSet: Boolean = false,
        var world: Matrix = Matrix(),
        var clip: RectF? = null,
        var cur: PointF = PointF(0f, 0f),
    ) {
        fun copy() = State(pen, brush, font, textColor, bkColor, bkMode, textAlign, fillMode, mapMode,
            PointF(winOrg.x, winOrg.y), PointF(winExt.x, winExt.y), PointF(vpOrg.x, vpOrg.y), PointF(vpExt.x, vpExt.y),
            winSet, Matrix(world), clip?.let { RectF(it) }, PointF(cur.x, cur.y))
    }

    /** يحوي منطق الرسم؛ EMF و WMF يغذّيانه بالأوامر. */
    private abstract class Player {
        lateinit var canvas: Canvas
        var st = State()
        val stack = ArrayList<State>()
        val objects = HashMap<Int, Any>()
        var devToDst = Matrix()
        var path: Path? = null       // أثناء BEGINPATH
        var devPerMm = 1f            // EMF فقط: لوحدات القياس المترية

        /** منطقي ← جهاز (بكسلات الملف). */
        open fun toDevice(): Matrix {
            val m = Matrix(st.world)
            when (st.mapMode) {
                1 -> m.postTranslate(-st.winOrg.x + st.vpOrg.x, -st.winOrg.y + st.vpOrg.y)
                7, 8 -> {
                    var sx = if (st.winExt.x != 0f) st.vpExt.x / st.winExt.x else 1f
                    var sy = if (st.winExt.y != 0f) st.vpExt.y / st.winExt.y else 1f
                    if (st.mapMode == 7) { // متساوي الخواص: أصغر المقياسين
                        val s = min(abs(sx), abs(sy)); sx = s * Math.signum(sx); sy = s * Math.signum(sy)
                    }
                    m.postTranslate(-st.winOrg.x, -st.winOrg.y); m.postScale(sx, sy); m.postTranslate(st.vpOrg.x, st.vpOrg.y)
                }
                else -> {
                    val mm = when (st.mapMode) { 2 -> 0.1f; 3 -> 0.01f; 4 -> 0.254f; 5 -> 0.0254f; 6 -> 25.4f / 1440f; else -> 1f }
                    val s = mm * devPerMm
                    m.postTranslate(-st.winOrg.x, -st.winOrg.y); m.postScale(s, -s); m.postTranslate(st.vpOrg.x, st.vpOrg.y)
                }
            }
            return m
        }

        fun full(): Matrix = toDevice().apply { postConcat(devToDst) }

        fun scaleOf(m: Matrix): Float {
            val v = floatArrayOf(1f, 0f, 0f, 1f); m.mapVectors(v)
            return (sqrt(v[0] * v[0] + v[1] * v[1]) + sqrt(v[2] * v[2] + v[3] * v[3])) / 2f
        }

        fun penPaint(m: Matrix): Paint? {
            val p = st.pen
            if ((p.style and 0xF) == 5) return null
            return Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; color = p.color
                strokeWidth = max(p.width * scaleOf(m), 0.6f)
                val dash = when (p.style and 0xF) { 1 -> floatArrayOf(6f, 3f); 2 -> floatArrayOf(1.5f, 2f); 3 -> floatArrayOf(6f, 2f, 1.5f, 2f); 4 -> floatArrayOf(6f, 2f, 1.5f, 2f, 1.5f, 2f); else -> null }
                if (dash != null) pathEffect = DashPathEffect(dash.map { it * max(1f, strokeWidth) }.toFloatArray(), 0f)
                strokeCap = when ((p.style ushr 8) and 0xF) { 1 -> Paint.Cap.SQUARE; 2 -> Paint.Cap.BUTT; else -> Paint.Cap.ROUND }
                strokeJoin = when ((p.style ushr 12) and 0xF) { 1 -> Paint.Join.BEVEL; 2 -> Paint.Join.MITER; else -> Paint.Join.ROUND }
            }
        }

        fun brushPaint(): Paint? {
            val b = st.brush
            return when (b.style) {
                1 -> null
                2 -> Paint(Paint.ANTI_ALIAS_FLAG).apply { color = b.color; alpha = 110 } // تظليل خطوط ← لون مخفف
                3, 5, 6 -> Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = b.color
                    b.bmp?.let { shader = android.graphics.BitmapShader(it, android.graphics.Shader.TileMode.REPEAT, android.graphics.Shader.TileMode.REPEAT) }
                }
                else -> Paint(Paint.ANTI_ALIAS_FLAG).apply { color = b.color }
            }
        }

        inline fun clipped(block: () -> Unit) {
            val cl = st.clip
            if (cl != null) {
                canvas.save()
                val r = RectF(); full().mapRect(r, cl); canvas.clipRect(r)
            }
            block()
            if (cl != null) canvas.restore()
        }

        /** يرسم مساراً بإحداثيات منطقية (أو يضيفه لمسار BEGINPATH). */
        fun shape(p: Path, fill: Boolean, stroke: Boolean) {
            path?.let { it.addPath(p); return }
            val m = full()
            val dp = Path(p); dp.transform(m); dp.fillType = st.fillMode
            clipped {
                if (fill) brushPaint()?.let { canvas.drawPath(dp, it) }
                if (stroke) penPaint(m)?.let { canvas.drawPath(dp, it) }
            }
        }

        fun poly(pts: FloatArray, close: Boolean, fill: Boolean) {
            if (pts.size < 4) return
            val p = Path(); p.moveTo(pts[0], pts[1])
            var i = 2; while (i + 1 < pts.size) { p.lineTo(pts[i], pts[i + 1]); i += 2 }
            if (close) p.close()
            shape(p, fill, true)
        }

        fun polyPoly(polys: List<FloatArray>, close: Boolean) {
            val p = Path()
            for (pts in polys) {
                if (pts.size < 4) continue
                p.moveTo(pts[0], pts[1])
                var i = 2; while (i + 1 < pts.size) { p.lineTo(pts[i], pts[i + 1]); i += 2 }
                if (close) p.close()
            }
            shape(p, close, true)
        }

        fun bezier(pts: FloatArray, from: Boolean) {
            val p = Path()
            var i = 0
            if (from) p.moveTo(st.cur.x, st.cur.y) else { if (pts.size < 2) return; p.moveTo(pts[0], pts[1]); i = 2 }
            while (i + 5 < pts.size) { p.cubicTo(pts[i], pts[i + 1], pts[i + 2], pts[i + 3], pts[i + 4], pts[i + 5]); i += 6 }
            if (from && pts.size >= 2) st.cur.set(pts[pts.size - 2], pts[pts.size - 1])
            if (path != null) { path!!.addPath(p); return }
            shape(p, false, true)
        }

        fun lineTo(x: Float, y: Float) {
            val p = Path(); p.moveTo(st.cur.x, st.cur.y); p.lineTo(x, y)
            if (path != null) path!!.lineTo(x, y) else shape(p, false, true)
            st.cur.set(x, y)
        }

        fun moveTo(x: Float, y: Float) { st.cur.set(x, y); path?.moveTo(x, y) }

        fun rect(l: Float, t: Float, r: Float, b: Float) {
            val p = Path(); p.addRect(min(l, r), min(t, b), max(l, r), max(t, b), Path.Direction.CW); shape(p, true, true)
        }

        fun ellipse(l: Float, t: Float, r: Float, b: Float) {
            val p = Path(); p.addOval(RectF(min(l, r), min(t, b), max(l, r), max(t, b)), Path.Direction.CW); shape(p, true, true)
        }

        fun roundRect(l: Float, t: Float, r: Float, b: Float, rw: Float, rh: Float) {
            val p = Path(); p.addRoundRect(RectF(min(l, r), min(t, b), max(l, r), max(t, b)), rw / 2, rh / 2, Path.Direction.CW); shape(p, true, true)
        }

        /** kind: 0 قوس، 1 وتر، 2 قطاع. الاتجاه عكس عقارب الساعة كما في GDI الافتراضي. */
        fun arc(l: Float, t: Float, r: Float, b: Float, x1: Float, y1: Float, x2: Float, y2: Float, kind: Int) {
            val box = RectF(min(l, r), min(t, b), max(l, r), max(t, b))
            val cx = box.centerX(); val cy = box.centerY()
            val a1 = Math.toDegrees(atan2((y1 - cy).toDouble() * box.width() / max(box.height(), 1e-3f), (x1 - cx).toDouble())).toFloat()
            val a2 = Math.toDegrees(atan2((y2 - cy).toDouble() * box.width() / max(box.height(), 1e-3f), (x2 - cx).toDouble())).toFloat()
            var sweep = a2 - a1
            // عكس عقارب الساعة على الشاشة (y للأسفل) = زاوية متناقصة
            while (sweep >= 0f) sweep -= 360f
            if (sweep < -360f) sweep += 360f
            val p = Path()
            if (kind == 2) p.moveTo(cx, cy)
            p.arcTo(box, a1, sweep, kind != 2 && path == null)
            if (kind != 0) p.close()
            shape(p, kind != 0, true)
        }

        fun text(x: Float, y: Float, s: String, dx: FloatArray?) {
            if (s.isBlank()) return
            val f = st.font
            val m = full()
            val fi = PptxConverter.faceFor(f.face.ifBlank { "Arial" }, f.weight >= 600, f.italic)
            val sy = scaleOf(m)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                typeface = fi.tf
                textSize = max(abs(f.height) * sy * (if (f.height > 0) 0.82f else 1f), 1f)
                color = st.textColor
                textScaleX = fi.scaleX
                isUnderlineText = f.underline; isStrikeThruText = f.strike
            }
            val pt = floatArrayOf(x, y); m.mapPoints(pt)
            val total = if (dx != null && dx.isNotEmpty()) dx.sum() * sy else paint.measureText(s)
            val ta = st.textAlign
            val h = when (ta and 6) { 6 -> -total / 2; 2 -> -total; else -> 0f }
            val fm = paint.fontMetrics
            val v = when (ta and 24) { 24 -> 0f; 8 -> -fm.descent; else -> -fm.ascent }
            clipped {
                canvas.save()
                canvas.translate(pt[0], pt[1])
                // الدوران: قيمة الهروب بأعشار الدرجة عكس عقارب الساعة، مع مراعاة انعكاس المحور
                val flipY = run { val vv = floatArrayOf(0f, 1f); m.mapVectors(vv); vv[1] < 0 }
                if (f.escapement != 0f) canvas.rotate(if (flipY) f.escapement / 10f else -f.escapement / 10f)
                if (st.bkMode == 2) canvas.drawRect(h, v + fm.ascent, h + total, v + fm.descent, Paint().apply { color = st.bkColor })
                val rtl = s.any { Character.getDirectionality(it).let { d -> d == Character.DIRECTIONALITY_RIGHT_TO_LEFT || d == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC } }
                if (dx != null && dx.size >= s.length && !rtl) {
                    var cx = h
                    for (i in s.indices) { canvas.drawText(s, i, i + 1, cx, v, paint); cx += dx[i] * sy }
                } else {
                    if (dx != null && dx.isNotEmpty()) {
                        val nat = paint.measureText(s)
                        if (nat > 0f && total > 0f) paint.textScaleX *= (total / nat).coerceIn(0.5f, 2f)
                    }
                    canvas.drawText(s, h, v, paint)
                }
                canvas.restore()
            }
        }

        fun image(bmp: Bitmap?, x: Float, y: Float, w: Float, h: Float, sx: Int, sy: Int, sw: Int, sh: Int) {
            if (bmp == null) {
                // نسخ نمط الفرشاة بلا صورة (PATCOPY)
                rect(x, y, x + w, y + h); return
            }
            val m = full()
            val r = RectF(min(x, x + w), min(y, y + h), max(x, x + w), max(y, y + h))
            val dr = RectF(); m.mapRect(dr, r)
            val src = android.graphics.Rect(sx.coerceAtLeast(0), sy.coerceAtLeast(0),
                (sx + (if (sw <= 0) bmp.width else sw)).coerceAtMost(bmp.width), (sy + (if (sh <= 0) bmp.height else sh)).coerceAtMost(bmp.height))
            clipped {
                canvas.save()
                canvas.translate(dr.left, dr.top)
                // صور DIB مقلوبة رأسياً أصلاً يعالجها BitmapFactory؛ هنا نعكس فقط إن كانت الأبعاد سالبة
                if (w < 0 || h < 0) canvas.scale(if (w < 0) -1f else 1f, if (h < 0) -1f else 1f, dr.width() / 2, dr.height() / 2)
                canvas.drawBitmap(bmp, src, RectF(0f, 0f, dr.width(), dr.height()), Paint(Paint.FILTER_BITMAP_FLAG))
                canvas.restore()
            }
        }

        fun fillPath(fill: Boolean, stroke: Boolean) {
            val p = path ?: return
            path = null
            shape(p, fill, stroke)
        }

        fun save() { stack.add(st.copy()) }
        fun restore(n: Int) {
            val idx = if (n < 0) stack.size + n else n - 1
            if (idx in stack.indices) { st = stack[idx]; while (stack.size > idx) stack.removeAt(stack.size - 1) }
        }

        fun select(o: Any?) {
            when (o) {
                is Pen -> st.pen = o
                is Brush -> st.brush = o
                is Font -> st.font = o
            }
        }
    }

    /** DIB (BITMAPINFO + بتات) ← Bitmap. */
    fun dib(b: ByteArray, bmiOff: Int, bmiLen: Int, bitsOff: Int, bitsLen: Int): Bitmap? {
        if (bmiLen < 12 || bmiOff + bmiLen > b.size || bitsOff + bitsLen > b.size) return null
        val out = ByteArray(14 + bmiLen + bitsLen)
        out[0] = 'B'.code.toByte(); out[1] = 'M'.code.toByte()
        ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN).apply { putInt(2, out.size); putInt(10, 14 + bmiLen) }
        System.arraycopy(b, bmiOff, out, 14, bmiLen)
        System.arraycopy(b, bitsOff, out, 14 + bmiLen, bitsLen)
        return try { BitmapFactory.decodeByteArray(out, 0, out.size) } catch (_: Throwable) { null }
    }

    /** طول ترويسة DIB (مع جدول الألوان) من داخل سجل WMF. */
    private fun dibHeaderLen(b: ByteArray, o: Int, usage: Int = 0): Int {
        val hs = le32(b, o)
        if (hs == 12) { val bits = le16(b, o + 10); return 12 + (if (bits <= 8) (1 shl bits) * 3 else 0) }
        val bits = le16(b, o + 14); val comp = le32(b, o + 16)
        var colors = le32(b, o + 32)
        if (colors == 0 && bits <= 8) colors = 1 shl bits
        val extra = if (comp == 3 && hs == 40) 12 else 0
        return hs + extra + colors * (if (usage == 1) 2 else 4)
    }

    // ================================================================== EMF

    private class Emf(val b: ByteArray) : Player() {
        fun deviceFrame(): RectF {
            // rclFrame بوحدة 0.01 مم ← بكسلات الجهاز
            val devX = le32(b, 72).toFloat(); val devY = le32(b, 76).toFloat()
            val mmX = le32(b, 80).toFloat(); val mmY = le32(b, 84).toFloat()
            val kx = if (mmX > 0) devX / (mmX * 100f) else 1f
            val ky = if (mmY > 0) devY / (mmY * 100f) else 1f
            val f = RectF(le32(b, 24) * kx, le32(b, 28) * ky, le32(b, 32) * kx, le32(b, 36) * ky)
            if (f.width() <= 0f || f.height() <= 0f) {
                f.set(le32(b, 8).toFloat(), le32(b, 12).toFloat(), le32(b, 16) + 1f, le32(b, 20) + 1f)
            }
            return f
        }

        fun play(c: Canvas, dst: RectF) {
            canvas = c
            val mmX = le32(b, 80).toFloat()
            devPerMm = if (mmX > 0) le32(b, 72) / mmX else 3.78f
            devToDst = Matrix().apply { setRectToRect(deviceFrame(), dst, Matrix.ScaleToFit.FILL) }
            var o = 0
            var guard = 0
            while (o + 8 <= b.size && guard++ < 2_000_000) {
                val type = le32(b, o); val size = le32(b, o + 4)
                if (size < 8 || o + size > b.size) break
                record(type, o, size)
                if (type == 14) break
                o += size
            }
        }

        private fun pts32(o: Int, n: Int): FloatArray { val a = FloatArray(n * 2); for (i in 0 until n * 2) a[i] = le32(b, o + i * 4).toFloat(); return a }
        private fun pts16(o: Int, n: Int): FloatArray { val a = FloatArray(n * 2); for (i in 0 until n * 2) a[i] = s16(b, o + i * 2).toFloat(); return a }
        private fun xform(o: Int) = Matrix().apply { setValues(floatArrayOf(f32(b, o), f32(b, o + 8), f32(b, o + 16), f32(b, o + 4), f32(b, o + 12), f32(b, o + 20), 0f, 0f, 1f)) }
        private fun stock(i: Int): Any? = when (i and 0x7FFFFFFF) {
            0 -> Brush(0, Color.WHITE); 1 -> Brush(0, Color.LTGRAY); 2 -> Brush(0, Color.GRAY); 3 -> Brush(0, Color.DKGRAY)
            4 -> Brush(0, Color.BLACK); 5 -> Brush(1, 0); 6 -> Pen(0, 0f, Color.WHITE); 7 -> Pen(0, 0f, Color.BLACK); 8 -> Pen(5, 0f, 0)
            else -> null
        }

        private fun record(t: Int, o: Int, size: Int) {
            when (t) {
                2, 3, 4, 5, 6 -> { // POLYBEZIER, POLYGON, POLYLINE, POLYBEZIERTO, POLYLINETO
                    val n = le32(b, o + 24); if (28 + n * 8 > size) return
                    val p = pts32(o + 28, n); emitPoly(t - 1, p)
                }
                85, 86, 87, 88, 89 -> {
                    val n = le32(b, o + 24); if (28 + n * 4 > size) return
                    val p = pts16(o + 28, n); emitPoly(t - 84, p)
                }
                7, 8, 90, 91 -> { // POLYPOLYLINE/POLYGON (32 و16)
                    val np = le32(b, o + 24); val total = le32(b, o + 28)
                    val wide = t == 7 || t == 8
                    val ps = if (wide) 8 else 4
                    if (32 + np * 4 + total * ps > size) return
                    var po = o + 32 + np * 4
                    val polys = ArrayList<FloatArray>()
                    for (i in 0 until np) {
                        val c = le32(b, o + 32 + i * 4)
                        polys.add(if (wide) pts32(po, c) else pts16(po, c)); po += c * ps
                    }
                    val close = t == 8 || t == 91
                    if (path != null) polys.forEach { poly -> if (poly.size >= 2) { path!!.moveTo(poly[0], poly[1]); var i = 2; while (i + 1 < poly.size) { path!!.lineTo(poly[i], poly[i + 1]); i += 2 }; if (close) path!!.close() } }
                    else polyPoly(polys, close)
                }
                9 -> { st.winExt.set(le32(b, o + 8).toFloat(), le32(b, o + 12).toFloat()); st.winSet = true }
                10 -> st.winOrg.set(le32(b, o + 8).toFloat(), le32(b, o + 12).toFloat())
                11 -> st.vpExt.set(le32(b, o + 8).toFloat(), le32(b, o + 12).toFloat())
                12 -> st.vpOrg.set(le32(b, o + 8).toFloat(), le32(b, o + 12).toFloat())
                17 -> st.mapMode = le32(b, o + 8)
                18 -> st.bkMode = le32(b, o + 8)
                19 -> st.fillMode = if (le32(b, o + 8) == 2) Path.FillType.WINDING else Path.FillType.EVEN_ODD
                22 -> st.textAlign = le32(b, o + 8)
                24 -> st.textColor = colorRef(le32(b, o + 8))
                25 -> st.bkColor = colorRef(le32(b, o + 8))
                27 -> moveTo(le32(b, o + 8).toFloat(), le32(b, o + 12).toFloat())
                54 -> lineTo(le32(b, o + 8).toFloat(), le32(b, o + 12).toFloat())
                30 -> { // INTERSECTCLIPRECT
                    val r = RectF(le32(b, o + 8).toFloat(), le32(b, o + 12).toFloat(), le32(b, o + 16).toFloat(), le32(b, o + 20).toFloat())
                    // نخزن القصّ بإحداثيات منطقية ونحوّله عند الرسم
                    st.clip = st.clip?.let { cl -> RectF(cl).apply { if (!intersect(r)) set(0f, 0f, 0f, 0f) } } ?: r
                }
                75 -> { if (le32(b, o + 8) == 0) st.clip = null } // EXTSELECTCLIPRGN بلا منطقة = إلغاء القص
                33 -> save()
                34 -> restore(le32(b, o + 8))
                35 -> st.world = xform(o + 8)
                36 -> {
                    val x = xform(o + 8)
                    when (le32(b, o + 32)) {
                        1 -> st.world = Matrix()
                        2 -> st.world = Matrix(st.world).apply { preConcat(x) }
                        3 -> st.world = Matrix(st.world).apply { postConcat(x) }
                        4 -> st.world = x
                    }
                }
                37 -> { val i = le32(b, o + 8); select(if (i < 0) stock(i) else objects[i]) }
                38 -> objects[le32(b, o + 8)] = Pen(le32(b, o + 12), le32(b, o + 16).toFloat(), colorRef(le32(b, o + 24)))
                95 -> objects[le32(b, o + 8)] =
                    if (le32(b, o + 36) == 1) Pen(5, 0f, 0) else Pen(le32(b, o + 28), le32(b, o + 32).toFloat(), colorRef(le32(b, o + 40)))
                39 -> objects[le32(b, o + 8)] = Brush(le32(b, o + 12), colorRef(le32(b, o + 16)), le32(b, o + 20))
                93, 94 -> { // CREATEMONOBRUSH / CREATEDIBPATTERNBRUSHPT
                    val bmp = dib(b, o + le32(b, o + 16), le32(b, o + 20), o + le32(b, o + 24), le32(b, o + 28))
                    objects[le32(b, o + 8)] = Brush(3, Color.GRAY, 0, bmp)
                }
                40 -> objects.remove(le32(b, o + 8))
                82 -> {
                    val ih = le32(b, o + 8); val lf = o + 12
                    val sb = StringBuilder()
                    for (i in 0 until 32) { val ch = le16(b, lf + 28 + i * 2); if (ch == 0 || lf + 30 + i * 2 > o + size) break; sb.append(ch.toChar()) }
                    objects[ih] = Font(le32(b, lf).toFloat(), le32(b, lf + 8).toFloat(), le32(b, lf + 16), b[lf + 20].toInt() != 0,
                        b[lf + 21].toInt() != 0, b[lf + 22].toInt() != 0, sb.toString())
                }
                84, 83 -> { // EXTTEXTOUTW / A
                    val e = o + 36
                    val x = le32(b, e).toFloat(); val y = le32(b, e + 4).toFloat()
                    val n = le32(b, e + 8); val off = le32(b, e + 12); val dxOff = le32(b, e + 36)
                    if (n <= 0 || o + off + n * (if (t == 84) 2 else 1) > o + size) return
                    val s = if (t == 84) String(CharArray(n) { le16(b, o + off + it * 2).toChar() })
                    else String(b, o + off, n, Charsets.ISO_8859_1)
                    val dx = if (dxOff > 0 && o + dxOff + n * 4 <= o + size) FloatArray(n) { le32(b, o + dxOff + it * 4).toFloat() } else null
                    val opts = le32(b, e + 16)
                    if (opts and 0x4 != 0) { // ETO_CLIPPED
                        val save = st.clip
                        st.clip = RectF(le32(b, e + 20).toFloat(), le32(b, e + 24).toFloat(), le32(b, e + 28).toFloat(), le32(b, e + 32).toFloat())
                        textAt(x, y, s, dx); st.clip = save
                    } else textAt(x, y, s, dx)
                }
                42 -> ellipse(le32(b, o + 8).toFloat(), le32(b, o + 12).toFloat(), le32(b, o + 16).toFloat(), le32(b, o + 20).toFloat())
                43 -> rect(le32(b, o + 8).toFloat(), le32(b, o + 12).toFloat(), le32(b, o + 16).toFloat(), le32(b, o + 20).toFloat())
                44 -> roundRect(le32(b, o + 8).toFloat(), le32(b, o + 12).toFloat(), le32(b, o + 16).toFloat(), le32(b, o + 20).toFloat(), le32(b, o + 24).toFloat(), le32(b, o + 28).toFloat())
                45, 46, 47, 55 -> arc(le32(b, o + 8).toFloat(), le32(b, o + 12).toFloat(), le32(b, o + 16).toFloat(), le32(b, o + 20).toFloat(),
                    le32(b, o + 24).toFloat(), le32(b, o + 28).toFloat(), le32(b, o + 32).toFloat(), le32(b, o + 36).toFloat(),
                    when (t) { 46 -> 1; 47 -> 2; else -> 0 })
                59 -> path = Path().apply { moveTo(st.cur.x, st.cur.y) }
                60 -> {}
                61 -> path?.close()
                62 -> fillPath(true, false)
                63 -> fillPath(true, true)
                64 -> fillPath(false, true)
                65 -> path = null // ABORTPATH
                67 -> { path?.let { p -> val r = RectF(); p.computeBounds(r, true); st.clip = r }; path = null } // SELECTCLIPPATH ← تقريب بالإطار
                76, 77 -> { // BITBLT / STRETCHBLT
                    val xd = le32(b, o + 24).toFloat(); val yd = le32(b, o + 28).toFloat()
                    val cx = le32(b, o + 32).toFloat(); val cy = le32(b, o + 36).toFloat()
                    val cbBmi = if (size >= 100) le32(b, o + 88) else 0
                    val bmp = if (cbBmi > 0) dib(b, o + le32(b, o + 84), cbBmi, o + le32(b, o + 92), le32(b, o + 96)) else null
                    val rop = le32(b, o + 40)
                    if (bmp == null && cbBmi > 0) return
                    if (bmp == null && rop != 0x00F00021) return // نتجاهل عمليات النسخ غير المفهومة
                    image(bmp, xd, yd, cx, cy, le32(b, o + 44), le32(b, o + 48),
                        if (t == 77 && size >= 108) le32(b, o + 100) else cx.toInt(), if (t == 77 && size >= 108) le32(b, o + 104) else cy.toInt())
                }
                81 -> { // STRETCHDIBITS
                    val bmp = dib(b, o + le32(b, o + 48), le32(b, o + 52), o + le32(b, o + 56), le32(b, o + 60))
                    image(bmp, le32(b, o + 24).toFloat(), le32(b, o + 28).toFloat(), le32(b, o + 72).toFloat(), le32(b, o + 76).toFloat(),
                        le32(b, o + 32), flippedY(bmp, le32(b, o + 36), le32(b, o + 44)), le32(b, o + 40), le32(b, o + 44))
                }
                80 -> { // SETDIBITSTODEVICE
                    val bmp = dib(b, o + le32(b, o + 48), le32(b, o + 52), o + le32(b, o + 56), le32(b, o + 60))
                    val w = le32(b, o + 40).toFloat(); val h = le32(b, o + 44).toFloat()
                    image(bmp, le32(b, o + 24).toFloat(), le32(b, o + 28).toFloat(), w, h, le32(b, o + 32), flippedY(bmp, le32(b, o + 36), h.toInt()), w.toInt(), h.toInt())
                }
            }
        }

        /** ySrc في DIB يُقاس من الأسفل؛ BitmapFactory يقلب الصورة فنعكس الإزاحة. */
        private fun flippedY(bmp: Bitmap?, ySrc: Int, h: Int) = if (bmp == null) ySrc else (bmp.height - ySrc - h).coerceAtLeast(0)

        private fun textAt(x: Float, y: Float, s: String, dx: FloatArray?) {
            if (st.textAlign and 1 != 0) { text(st.cur.x, st.cur.y, s, dx) } else text(x, y, s, dx)
        }

        /** kind: 1 بيزييه، 2 مضلع، 3 خط متعدد، 4 بيزييه من الموضع الحالي، 5 خطوط من الموضع الحالي. */
        private fun emitPoly(kind: Int, p: FloatArray) {
            when (kind) {
                1 -> bezier(p, false)
                2 -> if (path != null) { if (p.size >= 2) { path!!.moveTo(p[0], p[1]); var i = 2; while (i + 1 < p.size) { path!!.lineTo(p[i], p[i + 1]); i += 2 }; path!!.close() } } else poly(p, true, true)
                3 -> if (path != null) { if (p.size >= 2) { path!!.moveTo(p[0], p[1]); var i = 2; while (i + 1 < p.size) { path!!.lineTo(p[i], p[i + 1]); i += 2 } } } else poly(p, false, false)
                4 -> bezier(p, true)
                5 -> { var i = 0; while (i + 1 < p.size) { lineTo(p[i], p[i + 1]); i += 2 } }
            }
        }
    }

    // ================================================================== WMF

    private class Wmf(val b: ByteArray, val hint: RectF?) : Player() {
        val placeable = b.size >= 22 && le32(b, 0) == 0x9AC6CDD7.toInt()
        val start = if (placeable) 22 else 0

        fun frame(): RectF {
            if (placeable) return RectF(s16(b, 6).toFloat(), s16(b, 8).toFloat(), s16(b, 10).toFloat(), s16(b, 12).toFloat())
            // بلا ترويسة: نبحث عن أول SETWINDOWORG/EXT
            var org = PointF(0f, 0f); var ext: PointF? = null
            var o = start + le16(b, start + 2) * 2
            while (o + 6 <= b.size) {
                val sz = le32(b, o) * 2; val fn = le16(b, o + 4)
                if (sz < 6) break
                if (fn == 0x020B) org = PointF(s16(b, o + 8).toFloat(), s16(b, o + 6).toFloat())
                if (fn == 0x020C) { ext = PointF(s16(b, o + 8).toFloat(), s16(b, o + 6).toFloat()); break }
                o += sz
            }
            return ext?.let { RectF(org.x, org.y, org.x + it.x, org.y + it.y).apply { sort() } } ?: hint ?: RectF(0f, 0f, 1000f, 1000f)
        }

        private val slots = ArrayList<Any?>()
        private fun add(o: Any?) { val i = slots.indexOf(null); if (i >= 0) slots[i] = o ?: Unit else slots.add(o ?: Unit) }

        fun play(c: Canvas, dst: RectF) {
            canvas = c
            this.dst = RectF(dst)
            baseMap = Matrix().apply { setRectToRect(frame(), dst, Matrix.ScaleToFit.FILL) }
            devToDst = Matrix()
            var o = start + le16(b, start + 2) * 2
            var guard = 0
            while (o + 6 <= b.size && guard++ < 2_000_000) {
                val sz = le32(b, o) * 2; val fn = le16(b, o + 4)
                if (sz < 6 || o + sz > b.size) break
                if (fn == 0) break
                record(fn, o + 6, sz - 6)
                o += sz
            }
        }

        private fun pts(o: Int, n: Int): FloatArray { val a = FloatArray(n * 2); for (i in 0 until n * 2) a[i] = s16(b, o + i * 2).toFloat(); return a }
        private fun p(o: Int, i: Int) = s16(b, o + i * 2).toFloat()

        private var dst = RectF()
        private var baseMap = Matrix()

        /** في WMF تُربط النافذة (بإشاراتها) بمستطيل الإخراج كاملاً؛ بلا نافذة نستعمل الإطار. */
        override fun toDevice(): Matrix {
            if (!st.winSet || st.winExt.x == 0f || st.winExt.y == 0f) return Matrix(baseMap)
            return Matrix().apply {
                setTranslate(-st.winOrg.x, -st.winOrg.y)
                postScale(dst.width() / st.winExt.x, dst.height() / st.winExt.y)
                postTranslate(dst.left, dst.top)
            }
        }

        private fun record(fn: Int, o: Int, n: Int) {
            when (fn) {
                0x020B -> st.winOrg.set(p(o, 1), p(o, 0))
                0x020C -> { st.winExt.set(p(o, 1), p(o, 0)); st.winSet = true }
                0x020D -> st.vpOrg.set(p(o, 1), p(o, 0))
                0x020E -> st.vpExt.set(p(o, 1), p(o, 0))
                // في WMF نربط الإطار مباشرة بالنافذة؛ نحتفظ بالتحويل بين النافذة والإطار الأول
                0x0103 -> {}
                0x0102 -> st.bkMode = le16(b, o)
                0x0106 -> st.fillMode = if (le16(b, o) == 2) Path.FillType.WINDING else Path.FillType.EVEN_ODD
                0x0209 -> st.textColor = colorRef(le32(b, o))
                0x0201 -> st.bkColor = colorRef(le32(b, o))
                0x012E -> st.textAlign = le16(b, o)
                0x02FA -> add(Pen(le16(b, o), abs(p(o, 1)), colorRef(le32(b, o + 6))))
                0x02FC -> add(Brush(le16(b, o), colorRef(le32(b, o + 2)), le16(b, o + 6)))
                0x0142, 0x01F9 -> { // DIBCREATEPATTERNBRUSH
                    val bmp = if (fn == 0x0142 && n > 4) dib(b, o + 4, dibHeaderLen(b, o + 4, le16(b, o + 2)), o + 4 + dibHeaderLen(b, o + 4, le16(b, o + 2)), n - 4 - dibHeaderLen(b, o + 4, le16(b, o + 2))) else null
                    add(Brush(3, Color.GRAY, 0, bmp))
                }
                0x02FB -> {
                    val sb = StringBuilder()
                    for (i in 0 until 32) { if (18 + i >= n) break; val ch = b[o + 18 + i].toInt() and 0xFF; if (ch == 0) break; sb.append(ch.toChar()) }
                    add(Font(p(o, 0), p(o, 2), le16(b, o + 8), b[o + 10].toInt() != 0, b[o + 11].toInt() != 0, b[o + 12].toInt() != 0, sb.toString()))
                }
                0x00F7, 0x06FF -> add(Unit) // لوحة ألوان / منطقة: تشغل خانة فقط
                0x012D -> select(slots.getOrNull(le16(b, o)))
                0x01F0 -> { val i = le16(b, o); if (i in slots.indices) slots[i] = null }
                0x0324 -> { val c = le16(b, o); if (2 + c * 4 <= n) run { poly(pts(o + 2, c), true, true) } }
                0x0325 -> { val c = le16(b, o); if (2 + c * 4 <= n) run { poly(pts(o + 2, c), false, false) } }
                0x0538 -> {
                    val np = le16(b, o); var po = o + 2 + np * 2
                    val polys = ArrayList<FloatArray>()
                    for (i in 0 until np) { val c = le16(b, o + 2 + i * 2); if (po + c * 4 > o + n) break; polys.add(pts(po, c)); po += c * 4 }
                    run { polyPoly(polys, true) }
                }
                0x0214 -> run { moveTo(p(o, 1), p(o, 0)) }
                0x0213 -> run { lineTo(p(o, 1), p(o, 0)) }
                0x041B -> run { rect(p(o, 3), p(o, 2), p(o, 1), p(o, 0)) }
                0x0418 -> run { ellipse(p(o, 3), p(o, 2), p(o, 1), p(o, 0)) }
                0x061C -> run { roundRect(p(o, 5), p(o, 4), p(o, 3), p(o, 2), p(o, 1), p(o, 0)) }
                0x0817, 0x081A, 0x0830 -> run {
                    arc(p(o, 7), p(o, 6), p(o, 5), p(o, 4), p(o, 3), p(o, 2), p(o, 1), p(o, 0),
                        when (fn) { 0x0830 -> 1; 0x081A -> 2; else -> 0 })
                }
                0x0521 -> { // TEXTOUT
                    val c = le16(b, o); val sl = (c + 1) and 1.inv()
                    if (2 + sl + 4 > n) return
                    val s = String(b, o + 2, c, Charsets.ISO_8859_1)
                    run { text(p(o + 2 + sl, 1), p(o + 2 + sl, 0), s, null) }
                }
                0x0A32 -> { // EXTTEXTOUT
                    val y = p(o, 0); val x = p(o, 1); val c = le16(b, o + 4); val opts = le16(b, o + 6)
                    var so = o + 8 + (if (opts and 6 != 0) 8 else 0)
                    if (so + c > o + n) return
                    val s = String(b, so, c, Charsets.ISO_8859_1)
                    so += (c + 1) and 1.inv()
                    val dx = if (so + c * 2 <= o + n) FloatArray(c) { s16(b, so + it * 2).toFloat() } else null
                    run { if (st.textAlign and 1 != 0) text(st.cur.x, st.cur.y, s, dx) else text(x, y, s, dx) }
                }
                0x0F43 -> { // STRETCHDIB
                    val usage = le16(b, o + 4)
                    val d = o + 22; val hl = dibHeaderLen(b, d, usage)
                    val bmp = dib(b, d, hl, d + hl, n - 22 - hl)
                    val sh = p(o, 3).toInt(); val ys = p(o, 5).toInt()
                    run { image(bmp, p(o, 10), p(o, 9), p(o, 8), p(o, 7), p(o, 6).toInt(), bmp?.let { (it.height - ys - sh).coerceAtLeast(0) } ?: ys, p(o, 4).toInt(), sh) }
                }
                0x0B41 -> { // DIBSTRETCHBLT
                    val hasBmp = n > 20
                    if (!hasBmp) { run { rect(p(o, 9), p(o, 8), p(o, 9) + p(o, 7), p(o, 8) + p(o, 6)) }; return }
                    val d = o + 20; val hl = dibHeaderLen(b, d)
                    val bmp = dib(b, d, hl, d + hl, n - 20 - hl)
                    val sh = p(o, 2).toInt(); val ys = p(o, 4).toInt()
                    run { image(bmp, p(o, 9), p(o, 8), p(o, 7), p(o, 6), p(o, 5).toInt(), bmp?.let { (it.height - ys - sh).coerceAtLeast(0) } ?: ys, p(o, 3).toInt(), sh) }
                }
                0x0940 -> { // DIBBITBLT
                    if (n <= 18) { run { rect(p(o, 7), p(o, 6), p(o, 7) + p(o, 5), p(o, 6) + p(o, 4)) }; return }
                    val d = o + 16; val hl = dibHeaderLen(b, d)
                    val bmp = dib(b, d, hl, d + hl, n - 16 - hl)
                    run { image(bmp, p(o, 7), p(o, 6), p(o, 5), p(o, 4), p(o, 3).toInt(), p(o, 2).toInt(), p(o, 5).toInt(), p(o, 4).toInt()) }
                }
                0x061D -> run { rect(p(o, 5), p(o, 4), p(o, 5) + p(o, 3), p(o, 4) + p(o, 2)) } // PATBLT
                0x001E -> save()
                0x0127 -> restore(s16(b, o))
                0x0416 -> st.clip = RectF(p(o, 3), p(o, 2), p(o, 1), p(o, 0)).let { r -> st.clip?.let { cl -> RectF(cl).apply { if (!intersect(r)) set(0f, 0f, 0f, 0f) } } ?: r }
            }
        }

    }
}
