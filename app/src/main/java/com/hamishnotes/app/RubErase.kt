package com.hamishnotes.app

import androidx.compose.ui.geometry.Offset
import kotlin.math.abs
import kotlin.math.hypot

/**
 * «المسح بالخربشة»: فرك القلم ذهابًا وإيابًا فوق كتابة، دون رفعه، يحوّله إلى ممحاة لما احتكّ به.
 *
 * القرار هندسي بحت، وهذا قيد مقصود لا يُغيَّر:
 *  - حركة واحدة فقط: فرك مستقيم متعاكس. لا خط شطب، ولا دوائر، ولا ×، ولا إكمال بخط ثانٍ.
 *  - تُعرف من شكل الحركة وحدها، دون النظر إلى الكتابة تحتها.
 *  - لا حدود كلمات أو حروف، ولا مستطيل محيط بها، ولا سطر قاعدة، ولا قراءة خط: يُمسح الخط
 *    الذي مرّ عليه رأس القلم نفسه أكثر من مرة، كالممحاة.
 *
 * كل القياسات نسبية لعرض الصفحة. [dp]: كم يساوي 1dp بهذه الوحدة. [inks]: ما يجوز مسحه.
 */
internal class RubErase(private val inks: List<Ink>, private val penWidth: Float, private val dp: Float) {
    /** تمريرة واحدة: من نقطة رجوع إلى التي بعدها (أرقام نقاط في [path]). */
    private class Leg(val from: Int, val to: Int)

    private val path = ArrayList<Pt>()
    private val legs = ArrayList<Leg>()
    private var start = 0
    private var far = 0
    /** كم تمريرة متعاكسة متتالية حتى الآن، وكم منها متراصّة (تكاد تعود على خطها). */
    private var run = 0
    private var tight = 0
    private var checked = 0
    private val hits = IntArray(inks.size)

    /** الحركة فرك واضح (من شكلها وحده). تبقى كذلك حتى رفع القلم. */
    var rubbing = false
        private set

    /** ما مرّ عليه القلم مرتين على الأقل؛ قائمة جديدة عند كل تغيير. */
    var covered: List<Ink> = emptyList()
        private set

    private fun dist(a: Pt, b: Pt) = hypot(b.x - a.x, b.y - a.y)

    /** نقطة جديدة من القلم. true = تغيّر [covered]. */
    fun add(p: Pt): Boolean {
        path.add(p)
        val i = path.lastIndex
        if (i == 0) return false
        val s = path[start]
        val f = path[far]
        val len = dist(s, f)
        if (len == 0f || dist(s, p) >= len) { far = i; return rubNow(false) }
        val back = len - ((p.x - s.x) * (f.x - s.x) + (p.y - s.y) * (f.y - s.y)) / len
        if (back < TURN * dp) return false
        // رجع القلم: اكتملت تمريرة
        val leg = Leg(start, far)
        run = if (!straight(leg)) 0 else if (run > 0 && opposite(legs.last(), leg)) run + 1 else 1
        tight = if (run == 0) 0 else if (run > 1 && opposite(legs.last(), leg, TIGHT)) tight + 1 else 1
        legs.add(leg)
        // الاحتكاك يُحسب تمريرة تمريرة، فلا يتجمع عمله لحظة اكتمال الفرك؛ ولا أثر له في القرار
        if (run >= 2) while (checked < legs.size) touch(legs[checked++])
        start = far
        far = i
        return rubNow(false)
    }

    /** رفع القلم: التمريرة الأخيرة تُحسب أيضًا. */
    fun end(): Boolean = rubNow(true)

    private fun rubNow(last: Boolean): Boolean {
        val open = Leg(start, far)
        if (!rubbing) {
            // التمريرة الجارية تُحسب حين تطول
            if (run < PASSES - 1 || !straight(open)) return false
            val four = tight >= PASSES - 1 && opposite(legs.last(), open, TIGHT)
            if (!four && !(run >= PASSES && opposite(legs.last(), open))) return false
            rubbing = true
        }
        val before = covered.size
        while (checked < legs.size) touch(legs[checked++])
        if (last && far > start) touch(open)
        val now = inks.indices.count { hits[it] >= 2 }
        if (now == before) return false
        covered = inks.filterIndexed { i, _ -> hits[i] >= 2 }
        return true
    }

    private fun straight(l: Leg): Boolean {
        val d = dist(path[l.from], path[l.to])
        if (d < MIN_LEG * dp) return false
        var len = 0f
        for (i in l.from + 1..l.to) {
            len += dist(path[i - 1], path[i])
            // الحلقات تنتفخ عن الخط بين طرفيها؛ قوس المعصم الطبيعي يبقى دون هذا الحد
            if (abs(side(path[l.from], path[l.to], path[i])) / d > d * 0.17f) return false
        }
        return len < d * 1.25f
    }

    private fun opposite(a: Leg, b: Leg, limit: Float = -0.87f): Boolean {
        val ax = path[a.to].x - path[a.from].x; val ay = path[a.to].y - path[a.from].y
        val bx = path[b.to].x - path[b.from].x; val by = path[b.to].y - path[b.from].y
        val la = hypot(ax, ay); val lb = hypot(bx, by)
        return (ax * bx + ay * by) / (la * lb) < limit && minOf(la, lb) > maxOf(la, lb) * 0.35f
    }

    /** يعدّ التمريرة لكل خط احتكّت به؛ دون طرفيها، فما لمسه طرف الخربشة وحده يبقى. */
    private fun touch(l: Leg) {
        val a = path[l.from]
        val b = path[l.to]
        val trim = TIP * dp
        val body = (l.from..l.to).map { path[it] }.filter { dist(it, a) > trim && dist(it, b) > trim }
        if (body.isEmpty()) return
        // بين نقطتين متباعدتين (حركة سريعة) تبقى القطعة بينهما كاملة
        val minX = body.minOf { it.x }; val maxX = body.maxOf { it.x }
        val minY = body.minOf { it.y }; val maxY = body.maxOf { it.y }
        for ((i, s) in inks.withIndex()) {
            if (hits[i] >= 2 || s.pts.isEmpty()) continue
            // النقطة الصغيرة تقع بين تمريرتين بسهولة: هامش أوسع لها
            val tiny = s.pts.all { dist(it, s.pts[0]) < 3f * dp }
            val r = (penWidth + s.width) / 2f + (if (tiny) 3f else 1f) * dp
            if (s.pts.none { it.x > minX - r - REACH && it.x < maxX + r + REACH && it.y > minY - r - REACH && it.y < maxY + r + REACH }) continue
            if (touches(body, s, r)) hits[i]++
        }
    }

    private fun touches(body: List<Pt>, s: Ink, r: Float): Boolean {
        if (s.fill) {
            for (i in body.indices) for (q in between(body, i, r)) if (InkFill.hit(s.pts, q.x, q.y, r - s.width / 2f, s.width)) return true
            return false
        }
        for (i in body.indices) {
            val a = body[(i - 1).coerceAtLeast(0)]
            val b = body[i]
            if (s.pts.size == 1 && segDist(s.pts[0], a, b) < r) return true
            for (k in 1 until s.pts.size) if (segments(a, b, s.pts[k - 1], s.pts[k], r)) return true
        }
        return false
    }

    /**
     * ما يبقى من خط مغطى. [area] (نمط «مسح الجزء»): إن غطّت الخربشة معظمه فلا يبقى منه شيء، وإلا يبقى ما هو
     * خارجها. وما بين تمريراتها منها، فلا تبقى منه قطع متناثرة.
     */
    fun remains(ink: Ink, area: Boolean): List<Ink> {
        if (!area) return emptyList()
        // المسافة بين تمريرتين في الاتجاه نفسه؛ ونصفها تقريبًا نصف قطر المسح
        val gaps = (2 until legs.size).map { dist(path[legs[it].from], path[legs[it - 2].from]) }.sorted()
        val gap = gaps.getOrNull(gaps.size / 2) ?: 0f
        val r = maxOf(penWidth, gap * 0.6f).coerceIn(3f * dp, 9f * dp)
        var out = listOf(ink)
        for (i in path.indices) for (q in between(path, i, r)) out = eraseStrokesArea(out, Offset(q.x, q.y), r, ink = false)
        if (out.size == 1 && out[0] === ink) return out
        // أطول قطعة يتركها الحبر وهو يعبر بين تمريرتين متجاورتين
        val crumb = maxOf(4f * r, gap * 1.5f).coerceAtMost(48f * dp)
        val kept = out.filter { s ->
            when {
                s.fill -> InkFill.bounds(s.pts).let { maxOf(it[2] - it[0], it[3] - it[1]) } > crumb
                // طرف الخط لم تصله الخربشة إلا من جهة واحدة
                same(s.pts.first(), ink.pts.first()) || same(s.pts.last(), ink.pts.last()) -> length(s.pts) > crumb / 2f
                else -> length(s.pts) > crumb
            }
        }
        return if (kept.sumOf { size(it) } > size(ink) * (1 - MOST)) kept else emptyList()
    }

    private fun same(a: Pt, b: Pt) = a.x == b.x && a.y == b.y

    private fun length(l: List<Pt>): Float { var n = 0f; for (i in 1 until l.size) n += dist(l[i - 1], l[i]); return n }

    /** مقدار الحبر: طول الخط، أو مساحة الحرف المملوء. */
    private fun size(s: Ink): Double = if (!s.fill) length(s.pts).toDouble() else abs(
        InkFill.contours(s.pts).sumOf { c ->
            c.indices.sumOf { i -> val n = c[(i + 1) % c.size]; (c[i].x.toDouble() * n.y - n.x.toDouble() * c[i].y) / 2 }
        }
    )

    private fun between(l: List<Pt>, i: Int, step: Float): List<Pt> {
        val b = l[i]
        val a = if (i == 0) return listOf(b) else l[i - 1]
        val n = (dist(a, b) / step).toInt().coerceIn(0, 200) + 1
        return (1..n).map { k -> Pt(a.x + (b.x - a.x) * k / n, a.y + (b.y - a.y) * k / n, b.p) }
    }

    private fun segDist(p: Pt, a: Pt, b: Pt): Float {
        val dx = b.x - a.x; val dy = b.y - a.y
        val l2 = dx * dx + dy * dy
        val t = if (l2 == 0f) 0f else (((p.x - a.x) * dx + (p.y - a.y) * dy) / l2).coerceIn(0f, 1f)
        return hypot(p.x - a.x - dx * t, p.y - a.y - dy * t)
    }

    private fun side(a: Pt, b: Pt, p: Pt) = (b.x - a.x) * (p.y - a.y) - (b.y - a.y) * (p.x - a.x)

    private fun segments(a: Pt, b: Pt, c: Pt, d: Pt, r: Float): Boolean {
        if (maxOf(a.x, b.x) + r < minOf(c.x, d.x) || maxOf(c.x, d.x) + r < minOf(a.x, b.x) ||
            maxOf(a.y, b.y) + r < minOf(c.y, d.y) || maxOf(c.y, d.y) + r < minOf(a.y, b.y)) return false
        if (side(a, b, c) * side(a, b, d) < 0f && side(c, d, a) * side(c, d, b) < 0f) return true
        return segDist(a, c, d) < r || segDist(b, c, d) < r || segDist(c, a, b) < r || segDist(d, a, b) < r
    }

    companion object {
        /** أربع تمريرات متعاكسة متتالية متراصّة؛ والمتباعدة (كأسنان W) تحتاج خامسة، فلا تُحسب الكتابة فركًا. */
        const val PASSES = 4
        /** الزاوية بين تمريرتين متراصّتين 14 درجة على الأكثر. */
        private const val TIGHT = -0.97f
        private const val MIN_LEG = 12f
        private const val TURN = 4f
        private const val TIP = 3f
        /** خربشة غطّت هذا القدر من الخط تمسحه كله. */
        private const val MOST = 0.5
        /** قطع الخط الطويلة: طرفاها قد يكونان خارج التمريرة وهي تعبرها. */
        private const val REACH = 0.05f

        /** ما يجوز للخربشة مسحه: الكتابة بالأقلام فقط، حسب فلتر الممحاة. */
        fun erases(s: Ink): Boolean = !s.shape && s.tool.isPen() && PenPrefs.erasable(s)

        fun worksWith(t: Tool): Boolean = t.isPen() && t != Tool.PENCIL
    }
}
