package com.hamishnotes.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * ما مرّت عليه دائرة الممحاة بين حدثين: مواضعها [pts] (بإحداثيات الصفحة) ونصف قطرها [r].
 * كل موضعين متتاليين «كبسولة» كاملة، فلا يبقى حبر بينهما مهما أسرع القلم، وتُحسب الخطوط مرة واحدة
 * لكل حدث لا مرة لكل نقطة. الحد هو حد الدائرة الظاهرة: يُمسح الحبر الذي تلمسه بسماكته، لا وسطه فقط.
 */
internal class EraserPath(val pts: List<Offset>, val r: Float) {
    val minX = pts.minOf { it.x }
    val maxX = pts.maxOf { it.x }
    val minY = pts.minOf { it.y }
    val maxY = pts.maxOf { it.y }

    /** عدد الكبسولات (نقطة واحدة = دائرة). */
    val count get() = max(1, pts.size - 1)
    fun from(i: Int) = pts[i]
    fun to(i: Int) = pts[min(i + 1, pts.size - 1)]

    /** مواضع متقاربة للدائرة على المسار (لما يُقص بأشكال). أول المسار مُسح مع الحدث السابق. */
    val centers: List<Offset> by lazy {
        if (pts.size == 1) pts else buildList {
            for (i in 1 until pts.size) {
                val a = pts[i - 1]
                val b = pts[i]
                val n = ceil((b - a).getDistance() / (r * 0.5f).coerceAtLeast(1e-4f)).toInt().coerceIn(1, 400)
                for (k in 1..n) add(a + (b - a) * (k / n.toFloat()))
            }
        }
    }

    /** نفس المسار بإحداثيات داخل ملاحظة تبدأ عند (x, y) بمقياس w. */
    fun inside(x: Float, y: Float, w: Float) = EraserPath(pts.map { Offset((it.x - x) / w, (it.y - y) / w) }, r / w)

    fun near(l: Float, t: Float, rr: Float, b: Float, slack: Float): Boolean =
        maxX + r + slack >= l && minX - r - slack <= rr && maxY + r + slack >= t && minY - r - slack <= b

    fun near(ps: List<Pt>, slack: Float): Boolean {
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var rr = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (i in ps.indices) {
            val p = ps[i]
            if (p.x < l) l = p.x
            if (p.x > rr) rr = p.x
            if (p.y < t) t = p.y
            if (p.y > b) b = p.y
        }
        return near(l, t, rr, b, slack)
    }

    /** هل تلمس الدائرة هذا المستطيل (بشكلها الدائري، لا بمربع حولها)؟ */
    fun touches(m: MarkRect): Boolean {
        if (!near(m.l, m.t, m.r, m.b, 0f)) return false
        for (i in 0 until count) if (rectDist(from(i), to(i), m) <= r) return true
        return false
    }

    private fun rectDist(a: Offset, b: Offset, m: MarkRect): Float {
        fun out(p: Offset) = len(max(0f, max(m.l - p.x, p.x - m.r)), max(0f, max(m.t - p.y, p.y - m.b)))
        var d = min(out(a), out(b))
        if (d == 0f || a == b) return d
        val c = arrayOf(Offset(m.l, m.t), Offset(m.r, m.t), Offset(m.r, m.b), Offset(m.l, m.b))
        for (k in 0..3) d = min(d, segSeg(a.x, a.y, b.x, b.y, c[k].x, c[k].y, c[(k + 1) % 4].x, c[(k + 1) % 4].y))
        return d
    }

    /** هل تلمس الدائرة حبر هذا الخط؟ */
    fun touches(s: Ink, ink: Boolean): Boolean {
        for (i in 0 until count) {
            val a = from(i)
            val b = to(i)
            if (s.pts.size == 1) {
                val p = s.pts[0]
                if (pointSeg(p.x, p.y, a.x, a.y, b.x, b.y) < r + s.half(p.p, ink)) return true
            }
            for (k in 1 until s.pts.size) {
                val p = s.pts[k - 1]
                val q = s.pts[k]
                if (segSeg(a.x, a.y, b.x, b.y, p.x, p.y, q.x, q.y) < r + s.half(max(p.p, q.p), ink)) return true
            }
        }
        return false
    }

    /** ما يبقى من نقاط الخط بعد مرور الدائرة، مقصوصًا عند حدها تمامًا؛ null = لم تلمسه. */
    fun cut(s: Ink, ink: Boolean): List<List<Pt>>? {
        var parts: List<List<Pt>> = listOf(s.pts)
        var changed = false
        for (i in 0 until count) {
            val next = ArrayList<List<Pt>>(parts.size + 1)
            var hit = false
            for (p in parts) {
                val c = cutOne(s, p, from(i), to(i), ink)
                if (c == null) next.add(p) else { hit = true; next.addAll(c) }
            }
            if (hit) { parts = next; changed = true }
        }
        return if (changed) parts else null
    }

    private fun cutOne(s: Ink, ps: List<Pt>, a: Offset, b: Offset, ink: Boolean): List<List<Pt>>? {
        if (ps.size == 1) {
            val p = ps[0]
            return if (pointSeg(p.x, p.y, a.x, a.y, b.x, b.y) < r + s.half(p.p, ink)) emptyList() else null
        }
        val t = FloatArray(2)
        var out: ArrayList<List<Pt>>? = null
        var cur = ArrayList<Pt>()
        fun close() {
            var l = 0f
            for (k in 1 until cur.size) l += len(cur[k].x - cur[k - 1].x, cur[k].y - cur[k - 1].y)
            // فتات لا يُرى
            if (l > CRUMB) out!!.add(cur)
            cur = ArrayList()
        }
        for (k in 1 until ps.size) {
            val p = ps[k - 1]
            val q = ps[k]
            if (!span(p, q, a, b, r + s.half(max(p.p, q.p), ink), t)) {
                if (out != null) {
                    if (cur.isEmpty()) cur.add(p)
                    cur.add(q)
                }
                continue
            }
            if (out == null) {
                out = ArrayList(2)
                for (j in 0 until k) cur.add(ps[j])
            }
            if (t[0] > 0f) {
                if (cur.isEmpty()) cur.add(p)
                cur.add(mix(p, q, t[0]))
            }
            close()
            if (t[1] < 1f) {
                cur.add(mix(p, q, t[1]))
                cur.add(q)
            }
        }
        if (out == null) return null
        close()
        return out
    }

    /** الجزء [t0, t1] من القطعة p→q الواقع داخل الكبسولة a-b بنصف قطر [rad] (شكل محدب، فهو جزء واحد). */
    private fun span(p: Pt, q: Pt, a: Offset, b: Offset, rad: Float, t: FloatArray): Boolean {
        if (max(p.x, q.x) < min(a.x, b.x) - rad || min(p.x, q.x) > max(a.x, b.x) + rad ||
            max(p.y, q.y) < min(a.y, b.y) - rad || min(p.y, q.y) > max(a.y, b.y) + rad
        ) return false
        val dx = q.x - p.x
        val dy = q.y - p.y
        if (dx == 0f && dy == 0f) {
            t[0] = 0f; t[1] = 1f
            return pointSeg(p.x, p.y, a.x, a.y, b.x, b.y) < rad
        }
        t[0] = Float.MAX_VALUE; t[1] = -Float.MAX_VALUE
        fun add(l: Float, h: Float) {
            val lo = max(0f, l)
            val hi = min(1f, h)
            if (lo > hi) return
            t[0] = min(t[0], lo); t[1] = max(t[1], hi)
        }
        fun disc(c: Offset) {
            val fx = p.x - c.x
            val fy = p.y - c.y
            val qa = dx * dx + dy * dy
            val qb = fx * dx + fy * dy
            val qd = qb * qb - qa * (fx * fx + fy * fy - rad * rad)
            if (qd <= 0f) return
            val e = sqrt(qd)
            add((-qb - e) / qa, (-qb + e) / qa)
        }
        disc(a)
        val l = len(b.x - a.x, b.y - a.y)
        if (l > 1e-7f) {
            disc(b)
            val ux = (b.x - a.x) / l
            val uy = (b.y - a.y) / l
            var lo = 0f
            var hi = 1f
            fun slab(s0: Float, ds: Float, from: Float, to: Float) {
                if (kotlin.math.abs(ds) < 1e-9f) {
                    if (s0 < from || s0 > to) hi = -1f
                    return
                }
                val x = (from - s0) / ds
                val y = (to - s0) / ds
                lo = max(lo, min(x, y)); hi = min(hi, max(x, y))
            }
            val fx = p.x - a.x
            val fy = p.y - a.y
            slab(fx * ux + fy * uy, dx * ux + dy * uy, 0f, l)
            slab(fy * ux - fx * uy, dy * ux - dx * uy, -rad, rad)
            if (lo < hi) add(lo, hi)
        }
        return t[0] < t[1]
    }

    private fun mix(p: Pt, q: Pt, f: Float) = Pt(p.x + (q.x - p.x) * f, p.y + (q.y - p.y) * f, p.p + (q.p - p.p) * f)

    private companion object {
        /** أقصر من هذا (نسبة لعرض الصفحة) لا يُرى. */
        const val CRUMB = 0.0004f
    }
}

/** نصف سماكة الحبر المرسوم عند ضغط p (0 إن لم تُحسب السماكة). */
private fun Ink.half(p: Float, ink: Boolean): Float = if (!ink) 0f else when (tool) {
    Tool.FOUNTAIN, Tool.BRUSH -> if (shape || style != LineStyle.SOLID) width / 2f else PenOutline.halfOf(width, tool, p)
    else -> width / 2f
}

private fun len(x: Float, y: Float) = sqrt(x * x + y * y)

private fun pointSeg(x: Float, y: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
    val dx = bx - ax
    val dy = by - ay
    val l2 = dx * dx + dy * dy
    val f = if (l2 <= 0f) 0f else (((x - ax) * dx + (y - ay) * dy) / l2).coerceIn(0f, 1f)
    return hypot(x - ax - dx * f, y - ay - dy * f)
}

/** أقصر بُعد بين قطعتين (0 إن تقاطعتا). */
private fun segSeg(ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float, dx: Float, dy: Float): Float {
    fun side(px: Float, py: Float, qx: Float, qy: Float, x: Float, y: Float) = (qx - px) * (y - py) - (qy - py) * (x - px)
    val s1 = side(ax, ay, bx, by, cx, cy)
    val s2 = side(ax, ay, bx, by, dx, dy)
    val s3 = side(cx, cy, dx, dy, ax, ay)
    val s4 = side(cx, cy, dx, dy, bx, by)
    if (s1 * s2 < 0f && s3 * s4 < 0f) return 0f
    return min(
        min(pointSeg(ax, ay, cx, cy, dx, dy), pointSeg(bx, by, cx, cy, dx, dy)),
        min(pointSeg(cx, cy, ax, ay, bx, by), pointSeg(dx, dy, ax, ay, bx, by))
    )
}

/**
 * دائرة الممحاة في طبقة وحدها: تُرسم مرة واحدة، وتحريكها يغيّر موضع الطبقة فقط، فلا يُعاد رسم الصفحة
 * ولا الكتابة معها ولا تنتظر حساب المسح. حدها الخارجي هو حد المسح تمامًا.
 */
@Composable
internal fun EraserRing(at: State<Offset>, radiusPx: Float, darkPage: Boolean) {
    if (radiusPx <= 0f) return
    val ring = if (darkPage) Color(0xFFE6EAF2) else Color(0xFF1F2937)
    // بكسلان حول الدائرة حتى لا تُقص حافتها الناعمة
    val side = with(LocalDensity.current) { (radiusPx * 2f + 4f).toDp() }
    Canvas(
        Modifier.requiredSize(side).graphicsLayer {
            val p = at.value
            if (p.isSpecified) {
                translationX = p.x - size.width / 2f
                translationY = p.y - size.height / 2f
            } else alpha = 0f
        }
    ) {
        val s = 1.5.dp.toPx().coerceAtMost(radiusPx)
        drawCircle(ring.copy(alpha = 0.10f), radiusPx - s / 2f)
        drawCircle(ring, radiusPx - s / 2f, style = Stroke(s))
    }
}
