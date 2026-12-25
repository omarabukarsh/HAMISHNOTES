package com.hamishnotes.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * مرور القلم على خطه نفسه دون رفعه: يقسم الخط إلى «مرورات».
 *
 * القطعة k (بين النقطتين k-1 وk) تبدأ مرورًا جديدًا حين تعود فوق جزء من المرور الحالي بعد أن ابتعد
 * القلم عنه. النقاط المتجاورة والمنعطفات العادية لا تبتعد، فليست مرورًا ثانيًا. القرار من النقاط
 * السابقة وحدها، فالرسم الحي والمحفوظ يتقسمان بالشكل نفسه.
 */
internal class PassSplitter(width: Float) {
    private val wd = max(width * 0.9f, 1e-5f)
    private var xs = FloatArray(128)
    private var ys = FloatArray(128)
    /** نقاط متقاربة على طول الخط: القطع الطويلة (الخط السريع) تُقسم، فلا تُحسب قطعتان متجاورتان مرورين. */
    private var n = 0
    /** عدد النقاط التي أُدخلت. */
    var count = 0
        private set
    private var start = 1
    private var lastDist = Float.MAX_VALUE
    /** قطع المرور الحالي حسب المربعات التي تمر بها. */
    private val cells = HashMap<Long, IntArray>()

    private fun cell(v: Float) = floor(v / wd).toInt()
    private fun key(x: Int, y: Int) = (y.toLong() shl 32) or (x.toLong() and 0xFFFFFFFFL)

    private fun push(x: Float, y: Float): Int {
        if (n == xs.size) { xs = xs.copyOf(n * 2); ys = ys.copyOf(n * 2) }
        xs[n] = x
        ys[n] = y
        return n++
    }

    /** true: القطعة المنتهية بهذه النقطة أول مرور جديد. */
    fun add(x: Float, y: Float): Boolean {
        if (count++ == 0) { push(x, y); return false }
        val x0 = xs[n - 1]
        val y0 = ys[n - 1]
        val first = n
        val parts = ceil(hypot(x - x0, y - y0) / (wd * 0.25f)).toInt().coerceIn(1, 4000)
        var fresh = false
        for (i in 1..parts) {
            val k = push(x0 + (x - x0) * i / parts, y0 + (y - y0) * i / parts)
            if (!fresh && returns(k)) fresh = true
            if (!fresh) insert(k)
        }
        if (fresh) {
            start = first
            cells.clear()
            lastDist = Float.MAX_VALUE
            for (k in first until n) insert(k)
        }
        return fresh
    }

    /** هل عادت القطعة k فوق المرور الحالي؟ */
    private fun returns(k: Int): Boolean {
        // آخر نقطة ابتعد عنها القلم بعرض خط كامل: ما قبلها وحده يُحسب مرورًا سابقًا
        var far = k - 1
        while (far >= start && sq(xs[far] - xs[k], ys[far] - ys[k]) < wd * wd) far--
        val d = if (far >= start) nearest(k, far) else Float.MAX_VALUE
        // عند أقرب نقطة من الخط السابق، لا عند حافته
        val yes = d < wd * 0.2f || (d < wd * 0.6f && d >= lastDist)
        lastDist = if (d < wd * 0.6f) d else Float.MAX_VALUE
        return yes
    }

    private fun insert(k: Int) = along(k) { cx, cy ->
        val id = key(cx, cy)
        val a = cells[id]
        if (a == null) cells[id] = intArrayOf(1, k, 0, 0)
        else if (a[a[0]] != k) {
            val b = if (a[0] + 1 == a.size) a.copyOf(a.size * 2).also { cells[id] = it } else a
            b[0]++
            b[b[0]] = k
        }
    }

    private fun sq(dx: Float, dy: Float) = dx * dx + dy * dy

    private inline fun along(k: Int, f: (Int, Int) -> Unit) {
        val dx = xs[k] - xs[k - 1]
        val dy = ys[k] - ys[k - 1]
        val m = ceil(max(abs(dx), abs(dy)) / (wd * 0.5f)).toInt().coerceIn(1, 4000)
        for (i in 0..m) f(cell(xs[k - 1] + dx * i / m), cell(ys[k - 1] + dy * i / m))
    }

    /** أقرب مسافة بين القطعة k وقطع المرور الحالي حتى [last]. */
    private fun nearest(k: Int, last: Int): Float {
        var best = Float.MAX_VALUE
        var px = Int.MIN_VALUE
        var py = Int.MIN_VALUE
        along(k) { cx, cy ->
            if (cx != px || cy != py) {
                px = cx
                py = cy
                for (gy in cy - 1..cy + 1) for (gx in cx - 1..cx + 1) {
                    val a = cells[key(gx, gy)] ?: continue
                    for (i in 1..a[0]) if (a[i] <= last) best = min(best, segments(k, a[i]))
                }
            }
        }
        return best
    }

    private fun segments(a: Int, b: Int): Float {
        val ax = xs[a - 1]; val ay = ys[a - 1]; val bx = xs[a]; val by = ys[a]
        val cx = xs[b - 1]; val cy = ys[b - 1]; val dx = xs[b]; val dy = ys[b]
        fun side(px: Float, py: Float, qx: Float, qy: Float, rx: Float, ry: Float) = (qx - px) * (ry - py) - (qy - py) * (rx - px)
        val s1 = side(ax, ay, bx, by, cx, cy); val s2 = side(ax, ay, bx, by, dx, dy)
        val s3 = side(cx, cy, dx, dy, ax, ay); val s4 = side(cx, cy, dx, dy, bx, by)
        if (((s1 > 0f && s2 < 0f) || (s1 < 0f && s2 > 0f)) && ((s3 > 0f && s4 < 0f) || (s3 < 0f && s4 > 0f))) return 0f
        return sqrt(min(min(toSeg(ax, ay, cx, cy, dx, dy), toSeg(bx, by, cx, cy, dx, dy)), min(toSeg(cx, cy, ax, ay, bx, by), toSeg(dx, dy, ax, ay, bx, by))))
    }

    private fun toSeg(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax
        val dy = by - ay
        val l = dx * dx + dy * dy
        val t = if (l > 0f) (((px - ax) * dx + (py - ay) * dy) / l).coerceIn(0f, 1f) else 0f
        return sq(px - ax - t * dx, py - ay - t * dy)
    }

    companion object {
        /** أول قطعة في كل مرور. */
        fun starts(pts: List<Pt>, width: Float): List<Int> {
            val out = arrayListOf(1)
            if (pts.size < 3) return out
            val s = PassSplitter(width)
            for (i in pts.indices) if (s.add(pts[i].x, pts[i].y)) out.add(i)
            return out
        }
    }
}

/**
 * كم رصاصًا تراكم على الورق في كل مكان (0..1): كل مرور يملأ جزءًا من الباقي، فتمتلئ فراغات الورق
 * للمرور الذي بعده. صورة شفافية صغيرة (بكسل واحد للنقطة، بعرض صفحة 1200 على الأكثر).
 * [left] و[top] و[w] ببكسلاتها: w عرض الصفحة كلها.
 */
internal class PencilDensity private constructor(private val left: Int, private val top: Int, val w: Float, val bitmap: Bitmap, private val used: BooleanArray) {
    private val canvas = Canvas(bitmap).apply { translate(-left.toFloat(), -top.toFloat()) }
    private val cols = (bitmap.width + CELL - 1) / CELL
    val bytes: Int get() = bitmap.byteCount

    fun copy() = PencilDensity(left, top, w, bitmap.copy(Bitmap.Config.ALPHA_8, true), used.copyOf())

    private inline fun cells(b: RectF, f: (Int) -> Boolean): Boolean {
        val x0 = floor((b.left - left) / CELL).toInt().coerceAtLeast(0)
        val x1 = floor((b.right - left) / CELL).toInt().coerceAtMost(cols - 1)
        val y0 = floor((b.top - top) / CELL).toInt().coerceAtLeast(0)
        val y1 = floor((b.bottom - top) / CELL).toInt().coerceAtMost(used.size / cols - 1)
        for (y in y0..y1) for (x in x0..x1) if (f(y * cols + x)) return true
        return false
    }

    /** هل في [box] (بعرض صفحة [pageW]) رصاص سابق؟ */
    fun touches(box: RectF, pageW: Float): Boolean {
        val k = w / pageW
        return cells(RectF(box.left * k, box.top * k, box.right * k, box.bottom * k)) { used[it] }
    }

    /** يملأ حبيبات الورق حيث تراكم الرصاص: أبيض فوق الحبيبات بقدر التراكم. */
    fun fill(c: Canvas, pageW: Float) {
        val k = pageW / w
        val dst = RectF(left * k, top * k, (left + bitmap.width) * k, (top + bitmap.height) * k)
        c.drawBitmap(bitmap, null, dst, Paint(Paint.FILTER_BITMAP_FLAG).apply { color = 0xFFFFFFFF.toInt() })
    }

    /** يضيف مرورًا واحدًا: [field] يرسم شدته بعرض صفحة [w]. */
    fun deposit(boxes: List<RectF>, field: (Canvas) -> Unit) {
        for (b in boxes) {
            val r = RectF(floor(b.left), floor(b.top), ceil(b.right), ceil(b.bottom))
            if (!r.intersect(left.toFloat(), top.toFloat(), (left + bitmap.width).toFloat(), (top + bitmap.height).toFloat())) continue
            cells(r) { used[it] = true; false }
            val clip = canvas.save()
            canvas.clipRect(r)
            canvas.saveLayer(r.left, r.top, r.right, r.bottom, toAlpha)
            canvas.drawRect(r, black)
            field(canvas)
            canvas.restoreToCount(clip)
        }
        bitmap.markChanged()
    }

    companion object {
        const val MAX_W = 1200f
        private const val CELL = 32
        /** كم يملأ المرور الواحد من الباقي عند الشدة الكاملة. */
        const val FILL = 0.3f
        private val black = Paint().apply { color = 0xFF000000.toInt() }
        private val toAlpha = Paint().apply {
            colorFilter = ColorMatrixColorFilter(
                floatArrayOf(0f, 0f, 0f, 0f, 255f, 0f, 0f, 0f, 0f, 255f, 0f, 0f, 0f, 0f, 255f, FILL, 0f, 0f, 0f, 0f)
            )
        }

        /** لمساحة [box] من صفحة عرضها [pageW] بكسل؛ [grainW] عرض الصفحة الحقيقي إن اختلف (الملاحظة اللاصقة). */
        fun of(box: RectF, pageW: Float, grainW: Float = pageW): PencilDensity? {
            val w = pageW * min(1f, MAX_W / max(grainW, 1f))
            val k = w / pageW
            val l = floor(box.left * k).toInt()
            val t = floor(box.top * k).toInt()
            val bw = ceil(box.right * k).toInt() - l
            val bh = ceil(box.bottom * k).toInt() - t
            if (bw <= 0 || bh <= 0) return null
            val n = ((bw + CELL - 1) / CELL) * ((bh + CELL - 1) / CELL)
            return PencilDensity(l, t, w, Bitmap.createBitmap(bw, bh, Bitmap.Config.ALPHA_8), BooleanArray(n))
        }

        /** لمجموعة خطوط تُرسم معًا على [c]؛ null إن كان الرصاص فيها أقل من خطين (الخط الواحد يتولى أمره). */
        fun forStrokes(c: Canvas, strokes: List<Ink>, pageW: Float, grainW: Float = pageW): PencilDensity? {
            var box: RectF? = null
            var n = 0
            for (s in strokes) if (s.isPencil()) {
                val b = PencilInk.boxOf(s.pts, pageW, PencilInk.padOf(s.width * pageW, s.shape))
                box?.union(b) ?: run { box = b }
                n++
            }
            val b = box ?: return null
            if (n < 2) return null
            val clip = c.clipBounds
            if (!clip.isEmpty && !b.intersect(RectF(clip))) return null
            return of(b, pageW, grainW)
        }
    }
}

/**
 * الرسم في صورة عبر saveLayer لا يغيّر رقم نسختها (generationId)، فيبقى كرت الشاشة يعرض نسختها القديمة
 * إن كانت قد عُرضت من قبل. كتابة بكسل بقيمته نفسها تُعلم النظام أنها تغيّرت.
 */
internal fun Bitmap.markChanged() = setPixel(0, 0, getPixel(0, 0))

/** خط يُرسم بقلم الرصاص (لا حرف مملوء). */
internal fun Ink.isPencil(): Boolean = tool == Tool.PENCIL && !fill && pts.isNotEmpty()
