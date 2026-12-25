package com.hamishnotes.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private fun dist(ax: Float, ay: Float, bx: Float, by: Float) = hypot(ax - bx, ay - by)

/** بُعد النقطة عن القطعة المستقيمة a-b. */
internal fun segmentDist(x: Float, y: Float, a: Pt, b: Pt): Float {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val l2 = dx * dx + dy * dy
    val f = if (l2 <= 0f) 0f else (((x - a.x) * dx + (y - a.y) * dy) / l2).coerceIn(0f, 1f)
    return dist(x, y, a.x + dx * f, a.y + dy * f)
}

/** بُعد النقطة عن خط الشكل كله (لا عن رؤوسه فقط). */
internal fun outlineDist(pts: List<Pt>, x: Float, y: Float): Float {
    if (pts.size == 1) return dist(x, y, pts[0].x, pts[0].y)
    var d = Float.MAX_VALUE
    for (i in 1 until pts.size) d = minOf(d, segmentDist(x, y, pts[i - 1], pts[i]))
    return d
}

/** رأس سهم مغلق: مثلث صغير مملوء، ملؤه جزء منه وليس «ملء شكل». */
internal fun Ink.isArrowHead(): Boolean =
    shapeFill && fillAlpha == 1f && pts.size == 4 && isClosedShape(pts) && headLike(pts)

/** ذراعان متساويان بزاوية رأس السهم. */
private fun headLike(pts: List<Pt>): Boolean {
    val (l, t, r) = pts
    val a = dist(l.x, l.y, t.x, t.y)
    val b = dist(r.x, r.y, t.x, t.y)
    if (a <= 0f || abs(a - b) > a * 0.02f) return false
    val turn = abs(Joints.angleOf(atan2(l.y - t.y, l.x - t.x), atan2(r.y - t.y, r.x - t.x)))
    return abs(turn - 0.9f) < 0.02f
}

// ---------------------------------------------------------------- أضلاع الأشكال

/**
 * أركان المثلث والمربع والمعيّن وأضلاعها، من نقاط الشكل كما هي محفوظة: من شريط الأشكال (بأركان
 * حادة أو مستديرة) أو من رسم القلم بعد ترتيبه. ما عداها (دائرة، سهم، خط) بلا أركان.
 * [corners]: تلاقي الأضلاع نفسها، و[tips]: موضع الركن على الخط المرسوم (منتصف القوس في المستدير).
 */
internal class ShapeSides private constructor(val ink: Ink, val corners: List<Pt>, val tips: List<Pt>, private val from: List<Pt>, private val to: List<Pt>) {
    val size get() = corners.size

    /** درجات الأركان، ومجموعها 180 للمثلث و360 لغيره. */
    val degrees: List<Int> = Joints.share(if (size == 3) 180 else 360, corners.indices.map { Math.toDegrees(abs(sweep(it)).toDouble()) })

    /** اتجاه الضلع الخارج من الركن [i] نحو الركن التالي، أو السابق. */
    fun dir(i: Int, next: Boolean): Float {
        val c = corners[i]
        val o = corners[(i + if (next) 1 else size - 1) % size]
        return atan2(o.y - c.y, o.x - c.x)
    }

    fun sweep(i: Int): Float = Joints.angleOf(dir(i, true), dir(i, false))

    fun length(i: Int): Float = corners[(i + 1) % size].let { dist(it.x, it.y, corners[i].x, corners[i].y) }

    /** أقرب نقطة إلى (x, y) على الجزء المستقيم من الضلع [i]. */
    fun nearest(i: Int, x: Float, y: Float): Pt {
        val a = from[i]
        val b = to[i]
        val dx = b.x - a.x
        val dy = b.y - a.y
        val f = (((x - a.x) * dx + (y - a.y) * dy) / (dx * dx + dy * dy).coerceAtLeast(1e-12f)).coerceIn(0f, 1f)
        return Pt(a.x + dx * f, a.y + dy * f, 0.5f)
    }

    /** بُعد النقطة عن امتداد الضلع [i]. */
    fun offLine(i: Int, p: Pt): Float {
        val a = from[i]
        val b = to[i]
        return abs((b.x - a.x) * (p.y - a.y) - (b.y - a.y) * (p.x - a.x)) / dist(a.x, a.y, b.x, b.y).coerceAtLeast(1e-6f)
    }

    /** داخل الأضلاع (الشكل محدّب دائمًا). */
    fun contains(x: Float, y: Float): Boolean {
        var plus = false
        var minus = false
        for (i in corners.indices) {
            val a = corners[i]
            val b = corners[(i + 1) % size]
            val s = (b.x - a.x) * (y - a.y) - (b.y - a.y) * (x - a.x)
            if (s > 0f) plus = true
            if (s < 0f) minus = true
        }
        return !(plus && minus)
    }

    companion object {
        private const val SMALL = 0.006f

        fun of(ink: Ink): ShapeSides? {
            if (!ink.shape || ink.fill || ink.joint || ink.isArrowHead()) return null
            val p = ink.pts
            if (p.size < 4 || !isClosedShape(p)) return null
            val n = p.size
            val c: List<Pt>
            var tips: List<Pt>? = null
            var from: List<Pt>? = null
            var to: List<Pt>? = null
            if (n == 4 || n == 5) c = p.dropLast(1)
            else if (n == 22 || n == 29) {
                // أركان مستديرة: سبع نقاط لكل قوس، والضلع بين قوسين
                val k = (n - 1) / 7
                val m = n - 1
                c = (0 until k).map { i -> meet(p[(7 * i - 1 + m) % m], p[7 * i], p[7 * i + 6], p[(7 * i + 7) % m]) ?: return null }
                tips = (0 until k).map { p[7 * it + 3] }
                from = (0 until k).map { p[7 * it + 6] }
                to = (0 until k).map { p[(7 * it + 7) % m] }
            } else {
                // رسم القلم بعد ترتيبه: الأركان وحدها نقاط مكررة
                c = (0 until n - 2).filter { p[it].x == p[it + 1].x && p[it].y == p[it + 1].y }.map { p[it] }
                if (c.size !in 3..4) return null
            }
            val out = ShapeSides(ink, c, tips ?: c, from ?: c, to ?: c.indices.map { c[(it + 1) % c.size] })
            return out.takeIf { s -> c.indices.all { s.length(it) > SMALL && abs(s.sweep(it)) in 0.05f..3.09f } }
        }

        /** تلاقي المستقيمين a-b وc-d. */
        private fun meet(a: Pt, b: Pt, c: Pt, d: Pt): Pt? {
            val rx = b.x - a.x; val ry = b.y - a.y
            val sx = d.x - c.x; val sy = d.y - c.y
            val k = rx * sy - ry * sx
            if (abs(k) < 1e-9f) return null
            val t = ((c.x - a.x) * sy - (c.y - a.y) * sx) / k
            return Pt(a.x + rx * t, a.y + ry * t, 0.5f)
        }
    }
}

// ---------------------------------------------------------------- خطوط متصلة

/**
 * أداة «خطوط متصلة»: خطوط مستقيمة تلتصق أطرافها، وتظهر الزاوية عند كل التقاء أو تقاطع.
 * وتلتصق كذلك بأركان الأشكال وأضلاعها (ShapeSides) دون أن ترتبط بها.
 * كل خط Ink عادي (joint = true) من أوله إلى آخره؛ الزوايا والدوائر تُعرض والأداة مفتوحة فقط ولا تُحفظ.
 */
internal object Joints {
    /** نقطتان على هذا البعد أو أقل (من عرض الصفحة) = طرف واحد. */
    const val SAME = 0.0015f
    /** توقف خفيف عند هذه الزوايا. */
    private val STOPS = floatArrayOf(45f, 60f, 90f)
    private const val STOP_REACH = 2.5f

    class End(
        val ink: Ink, val first: Boolean,
        val pt: Pt = if (first) ink.pts.first() else ink.pts.last(),
        val other: Pt = if (first) ink.pts.last() else ink.pts.first(),
        /** الخط يصل إلى الطرف من جهة هذه النقطة (السهم المنحني)؛ الدائرة على امتداده. */
        val back: Pt = other
    )

    /** زاوية عند (x, y): من الاتجاه from بمقدار sweep (راديان). */
    class Angle(
        val x: Float, val y: Float, val from: Float, val sweep: Float, val room: Float, val lines: List<Ink>,
        val degrees: Int = Math.toDegrees(abs(sweep).toDouble()).roundToInt(),
        /** بلا رقم: مربع القائمة وحده (الرقم مرة واحدة في المربع). */
        val label: Boolean = true,
        /** ركن شكل: الرقم يظهر إن اتسع له داخل الشكل. */
        val inside: ShapeSides? = null
    )

    /** يقرّب [parts] إلى أعداد صحيحة مجموعها [total]. */
    fun share(total: Int, parts: List<Double>): List<Int> {
        val out = parts.map { kotlin.math.floor(it).toInt() }.toIntArray()
        val order = parts.indices.sortedByDescending { parts[it] - out[it] }
        for (i in 0 until (total - out.sum()).coerceIn(0, parts.size)) out[order[i]]++
        return out.toList()
    }

    fun lines(list: List<Ink>): List<Ink> = list.filter { it.joint && it.pts.size >= 2 }

    fun ends(lines: List<Ink>): List<End> = lines.flatMap { listOf(End(it, true), End(it, false)) }

    /** الفرق بين اتجاهين في (-π، π]. */
    fun angleOf(a: Float, b: Float): Float {
        var d = (b - a) % (2 * PI.toFloat())
        if (d > PI) d -= 2 * PI.toFloat()
        if (d <= -PI) d += 2 * PI.toFloat()
        return d
    }

    /** أقرب طرف إلى النقطة ضمن reach. */
    fun nearestEnd(lines: List<Ink>, x: Float, y: Float, reach: Float): Pt? =
        ends(lines).map { it.pt }.minByOrNull { dist(it.x, it.y, x, y) }?.takeIf { dist(it.x, it.y, x, y) <= reach }

    /** الأطراف التي لا يلتقي بها خط آخر. */
    fun freeEnds(lines: List<Ink>, shapes: List<ShapeSides> = emptyList()): List<End> {
        val all = ends(lines)
        return all.filter { e ->
            all.none { o -> o.ink !== e.ink && dist(o.pt.x, o.pt.y, e.pt.x, e.pt.y) <= SAME } && shapes.none { corner(it, e.pt) >= 0 || side(it, e.pt) >= 0 }
        }
    }

    /** ركن الشكل الذي عنده النقطة، أو -1. */
    private fun corner(s: ShapeSides, p: Pt): Int = s.tips.indexOfFirst { dist(it.x, it.y, p.x, p.y) <= SAME }

    /** ضلع الشكل الذي عليه النقطة، أو -1. */
    private fun side(s: ShapeSides, p: Pt): Int = (0 until s.size).firstOrNull { i -> s.nearest(i, p.x, p.y).let { dist(it.x, it.y, p.x, p.y) } <= SAME } ?: -1

    /** أين يلتصق طرف قرب (x, y): بطرف خط أو ركن شكل، وإلا فبأقرب ضلع. */
    fun stick(lines: List<Ink>, shapes: List<ShapeSides>, x: Float, y: Float, reach: Float): Pt? =
        nearestCorner(lines, shapes, x, y, reach) ?: nearestSide(shapes, x, y, reach) { _, _ -> true }?.let { (s, i) -> s.nearest(i, x, y) }

    private fun nearestCorner(lines: List<Ink>, shapes: List<ShapeSides>, x: Float, y: Float, reach: Float): Pt? =
        (listOfNotNull(nearestEnd(lines, x, y, reach)) + shapes.flatMap { it.tips }).minByOrNull { dist(it.x, it.y, x, y) }?.takeIf { dist(it.x, it.y, x, y) <= reach }

    private fun nearestSide(shapes: List<ShapeSides>, x: Float, y: Float, reach: Float, ok: (ShapeSides, Int) -> Boolean): Pair<ShapeSides, Int>? {
        var best: Pair<ShapeSides, Int>? = null
        var bestD = reach
        for (s in shapes) for (i in 0 until s.size) {
            val d = s.nearest(i, x, y).let { dist(it.x, it.y, x, y) }
            if (d <= bestD && ok(s, i)) { best = s to i; bestD = d }
        }
        return best
    }

    /** شعاع يخرج من نقطة التقاء: خط متصل أو ضلع شكل. */
    private class Ray(val dir: Float, val length: Float, val ink: Ink)

    /** ضلعا الشكل عند النقطة: الخارجان من ركنه، أو جهتا الضلع الذي هي عليه. */
    private fun shapeRays(s: ShapeSides, p: Pt): List<Ray> {
        val c = corner(s, p)
        if (c >= 0) return listOf(Ray(s.dir(c, true), s.length(c), s.ink), Ray(s.dir(c, false), s.length((c + s.size - 1) % s.size), s.ink))
        val i = side(s, p)
        if (i < 0) return emptyList()
        val a = s.corners[i]
        val b = s.corners[(i + 1) % s.size]
        val d = s.dir(i, true)
        return listOf(Ray(d, dist(p.x, p.y, b.x, b.y), s.ink), Ray(if (d > 0f) d - PI.toFloat() else d + PI.toFloat(), dist(p.x, p.y, a.x, a.y), s.ink))
    }

    /**
     * موضع نهاية خط يبدأ من [a] والقلم عند [b]: تلتصق بطرف أو ركن قريب، أو بضلع (وتقف قليلًا حيث
     * يكون الخط عموديًا عليه)، أو تتوقف قليلًا عند زاوية معروفة مع ما تبدأ منه، وإلا تبقى حيث القلم.
     */
    fun place(lines: List<Ink>, a: Pt, b: Pt, reach: Float, shapes: List<ShapeSides> = emptyList()): Pt {
        nearestCorner(lines, shapes, b.x, b.y, reach)?.takeIf { dist(it.x, it.y, a.x, a.y) > reach }?.let { return Pt(it.x, it.y, 0.5f) }
        // الضلع الذي يبدأ منه الخط لا يجذب نهايته
        nearestSide(shapes, b.x, b.y, reach) { s, i -> s.offLine(i, a) > reach / 2f }?.let { (s, i) ->
            val q = s.nearest(i, b.x, b.y)
            val foot = s.nearest(i, a.x, a.y)
            val off = angleOf(atan2(foot.y - a.y, foot.x - a.x), atan2(q.y - a.y, q.x - a.x))
            val square = abs(dist(foot.x, foot.y, a.x, a.y) - s.offLine(i, a)) < 1e-4f
            return if (square && abs(Math.toDegrees(off.toDouble())) < STOP_REACH) foot else q
        }
        val len = dist(a.x, a.y, b.x, b.y)
        if (len <= 0f) return b
        val dir = atan2(b.y - a.y, b.x - a.x)
        var turn = 0f
        var best = STOP_REACH
        val from = ends(lines).filter { dist(it.pt.x, it.pt.y, a.x, a.y) <= SAME }.map { atan2(it.other.y - it.pt.y, it.other.x - it.pt.x) } +
            shapes.flatMap { s -> shapeRays(s, a).map { it.dir } }
        for (r in from) {
            val d = angleOf(r, dir)
            val deg = Math.toDegrees(abs(d).toDouble()).toFloat()
            for (s in STOPS) if (abs(deg - s) < best) {
                best = abs(deg - s)
                turn = Math.toRadians((s - deg).toDouble()).toFloat() * (if (d < 0f) -1f else 1f)
            }
        }
        if (turn == 0f) return b
        return Pt(a.x + len * cos(dir + turn), a.y + len * sin(dir + turn), 0.5f)
    }

    /** زوايا الشكل نفسه عند أركانه، إلا [skip]؛ المربع والمستطيل: علامة عند كل ركن والرقم مرة واحدة. */
    fun corners(s: ShapeSides, skip: Set<Int> = emptySet()): List<Angle> {
        val square = s.size == 4 && s.degrees.all { it == 90 }
        val shown = (0 until s.size).filter { it !in skip }
        return shown.map { i ->
            val c = s.corners[i]
            Angle(
                c.x, c.y, s.dir(i, true), s.sweep(i), minOf(s.length(i), s.length((i + s.size - 1) % s.size)), listOf(s.ink),
                s.degrees[i], label = !square || i == shown.first(), inside = s
            )
        }
    }

    /**
     * كل الزوايا: بين الخطوط الملتقية عند طرف، وعند التقاطع، وبينها وبين أضلاع الأشكال التي تلتصق بها،
     * وأركان الأشكال. [only]: زوايا هذا الخط وحده.
     */
    fun angles(lines: List<Ink>, shapes: List<ShapeSides> = emptyList(), only: Ink? = null): List<Angle> {
        val out = ArrayList<Angle>()
        val split = shapes.map { HashSet<Int>() }
        // الالتقاء: الخطوط الخارجة من نقطة واحدة مرتبة حولها، وزاوية بين كل اثنين متجاورين
        val left = ends(lines).toMutableList()
        while (left.isNotEmpty()) {
            val e = left.removeAt(0)
            val met = arrayListOf(e)
            left.removeAll { o -> (o.ink !== e.ink && dist(o.pt.x, o.pt.y, e.pt.x, e.pt.y) <= SAME).also { if (it) met.add(o) } }
            if (only != null && met.none { it.ink === only }) continue
            val rays = met.mapTo(ArrayList()) { r -> Ray(atan2(r.other.y - r.pt.y, r.other.x - r.pt.x), dist(r.pt.x, r.pt.y, r.other.x, r.other.y), r.ink) }
            /** قطاعات معلومة المجموع: ركن شكل، أو جهة من ضلعه (180). */
            val whole = ArrayList<Triple<Float, Float, Int>>()
            var at = e.pt
            shapes.forEachIndexed { k, s ->
                val sr = shapeRays(s, e.pt)
                if (sr.isEmpty()) return@forEachIndexed
                rays.addAll(sr)
                val c = corner(s, e.pt)
                if (c >= 0) {
                    split[k].add(c)
                    at = s.corners[c]
                    whole.add(Triple(sr[0].dir, s.sweep(c), s.degrees[c]))
                } else for (side in floatArrayOf(PI.toFloat(), -PI.toFloat())) whole.add(Triple(sr[0].dir, side, 180))
            }
            if (rays.size < 2) continue
            rays.sortBy { it.dir }
            if (rays.size == 2) {
                add(out, at.x, at.y, rays[0].dir, angleOf(rays[0].dir, rays[1].dir), minOf(rays[0].length, rays[1].length), rays.map { it.ink })
                continue
            }
            val here = ArrayList<Angle>()
            for (i in rays.indices) {
                val n = rays[(i + 1) % rays.size]
                var sw = n.dir - rays[i].dir
                if (sw < 0f) sw += 2 * PI.toFloat()
                if (sw < PI - 0.01) add(here, at.x, at.y, rays[i].dir, sw, minOf(rays[i].length, n.length), listOf(rays[i].ink, n.ink))
            }
            // أجزاء الركن أو الضلع: مجموع أرقامها رقمه
            for ((from, sweep, total) in whole) {
                val parts = here.indices.filter { i ->
                    var d = (here[i].from + here[i].sweep / 2f - from) * (if (sweep < 0f) -1f else 1f) % (2 * PI.toFloat())
                    if (d < 0f) d += 2 * PI.toFloat()
                    d < abs(sweep)
                }
                val raw = parts.map { Math.toDegrees(here[it].sweep.toDouble()) }
                if (parts.size < 2 || abs(raw.sum() - total) > 1.0) continue
                share(total, raw).forEachIndexed { i, deg -> here[parts[i]] = here[parts[i]].let { Angle(it.x, it.y, it.from, it.sweep, it.room, it.lines, deg) } }
            }
            out.addAll(here)
        }
        if (only == null) shapes.forEachIndexed { k, s -> out.addAll(corners(s, split[k])) }
        // التقاطع: الزاوية الحادة بين الخطين
        for (i in lines.indices) for (j in i + 1 until lines.size) {
            if (only != null && lines[i] !== only && lines[j] !== only) continue
            val a = lines[i].pts.first(); val b = lines[i].pts.last()
            val c = lines[j].pts.first(); val d = lines[j].pts.last()
            val p = crossing(a, b, c, d) ?: continue
            if (listOf(a, b, c, d).any { dist(it.x, it.y, p.x, p.y) <= SAME }) continue
            val u = atan2(b.y - a.y, b.x - a.x)
            var sw = angleOf(u, atan2(d.y - c.y, d.x - c.x))
            if (abs(sw) > PI / 2) sw = angleOf(u, atan2(c.y - d.y, c.x - d.x))
            val end = if (abs(angleOf(u + sw, atan2(d.y - c.y, d.x - c.x))) < 0.1f) d else c
            add(out, p.x, p.y, u, sw, minOf(dist(p.x, p.y, b.x, b.y), dist(p.x, p.y, end.x, end.y)), listOf(lines[i], lines[j]))
        }
        return if (only == null) out else out.filter { x -> x.lines.any { it === only } }
    }

    private fun add(out: ArrayList<Angle>, x: Float, y: Float, from: Float, sweep: Float, room: Float, lines: List<Ink>) {
        if (abs(sweep) >= Math.toRadians(1.0)) out.add(Angle(x, y, from, sweep, room, lines))
    }

    fun crossing(a: Pt, b: Pt, c: Pt, d: Pt): Pt? {
        val rx = b.x - a.x; val ry = b.y - a.y
        val sx = d.x - c.x; val sy = d.y - c.y
        val k = rx * sy - ry * sx
        if (abs(k) < 1e-9f) return null
        val t = ((c.x - a.x) * sy - (c.y - a.y) * sx) / k
        val u = ((c.x - a.x) * ry - (c.y - a.y) * rx) / k
        return if (t in 0f..1f && u in 0f..1f) Pt(a.x + rx * t, a.y + ry * t, 0.5f) else null
    }

    /** دائرة السحب لطرف حر: بعده بمسافة [gap] على امتداد الخط، فيبقى الطرف نفسه لبدء خط ملتصق. */
    fun knob(e: End, gap: Float, margin: Float, bottom: Float): Offset {
        val l = dist(e.pt.x, e.pt.y, e.back.x, e.back.y).coerceAtLeast(1e-6f)
        return Offset(
            (e.pt.x + (e.pt.x - e.back.x) / l * gap).coerceIn(margin, 1f - margin),
            (e.pt.y + (e.pt.y - e.back.y) / l * gap).coerceIn(margin, maxOf(margin, bottom - margin))
        )
    }

    /** الطرف الحر الذي نزل القلم على دائرته؛ الأقرب إلى الطرف نفسه يبدأ خطًا جديدًا. */
    fun grab(ends: List<End>, x: Float, y: Float, gap: Float, reach: Float, margin: Float, bottom: Float): End? =
        ends.minByOrNull { val k = knob(it, gap, margin, bottom); dist(k.x, k.y, x, y) }?.takeIf {
            val k = knob(it, gap, margin, bottom)
            val d = dist(k.x, k.y, x, y)
            d <= reach && d < dist(it.pt.x, it.pt.y, x, y)
        }
}

// ---------------------------------------------------------------- السهم قرب شكل

/**
 * طرف السهم قرب شكل مغلق: طرفه يبقى حيث القلم، واتجاهه يميل نحو أقرب نقطة على الحافة،
 * أكثر كلما اقترب. داخل الشكل يبقى الاتجاه إلى الداخل، فلا ينقلب عند عبور الحافة.
 */
internal object ArrowSnap {
    /** يبدأ الميل من هذا البعد، ويكتمل عند [FULL]. */
    private const val REACH = 0.05f
    private const val FULL = 0.025f

    /** [angle]: الاتجاه نحو الحافة، و[pull]: مقدار الميل إليه (0..1). */
    class Hit(val target: Ink, val angle: Float, val pull: Float)

    /** سهم مستقيم محفوظ: خطه ورأساه، وطرفاه عند سن الرأس. */
    class Arrow(val shaft: Ink, val heads: List<Ink>, val a: Pt, val b: Pt, val start: ArrowHead, val end: ArrowHead) {
        val inks get() = listOf(shaft) + heads
        val ends get() = listOf(Joints.End(shaft, true, a, b, shaft.pts[1]), Joints.End(shaft, false, b, a, shaft.pts[shaft.pts.size - 2]))
    }

    /** الأسهم المستقيمة في الصفحة (الخط ورأسه خطوط منفصلة رُسمت معًا). */
    fun arrows(list: List<Ink>): List<Arrow> {
        val heads = list.filter { it.shape && !it.joint && !it.fill && (it.isArrowHead() || it.pts.size == 3 && headLike(it.pts)) }
        if (heads.isEmpty()) return emptyList()
        val byTime = heads.groupBy { it.t }
        return list.mapNotNull { s ->
            if (!s.shape || s.joint || s.fill || s.shapeFill || s.pts.size !in ShapeBuilder.LINE_SIZES || s.pts[0] == s.pts[1]) return@mapNotNull null
            val near = byTime[s.t]?.filter { it.color == s.color && it.width == s.width } ?: return@mapNotNull null
            fun at(p: Pt, far: Pt) = near.firstOrNull { h ->
                val tip = h.pts[1]
                val d = dist(tip.x, tip.y, p.x, p.y)
                d <= (if (h.pts.size == 3) 1e-4f else dist(tip.x, tip.y, h.pts[0].x, h.pts[0].y)) && d < dist(tip.x, tip.y, far.x, far.y)
            }
            val p = s.pts.first()
            val q = s.pts.last()
            val end = at(q, p)
            val start = at(p, q)
            if (end == null && start == null) return@mapNotNull null
            fun kind(h: Ink?) = if (h == null) ArrowHead.NONE else if (h.pts.size == 3) ArrowHead.OPEN else ArrowHead.CLOSED
            Arrow(s, listOfNotNull(end, start), start?.pts?.get(1) ?: p, end?.pts?.get(1) ?: q, kind(start), kind(end))
        }
    }

    private fun closed(p: List<Pt>) = p.size > 3 && dist(p.first().x, p.first().y, p.last().x, p.last().y) < 1e-4f

    fun find(list: List<Ink>, a: Pt, b: Pt): Hit? {
        var best: Ink? = null
        var bestD = REACH
        for (s in list) {
            if (!s.shape || s.fill || !closed(s.pts) || s.isArrowHead()) continue
            val d = outlineDist(s.pts, b.x, b.y)
            if (d >= bestD) continue
            // السهم يبدأ من داخل الشكل نفسه: خارجٌ منه لا إليه
            if (InkFill.winding(a.x, a.y, listOf(s.pts)) != 0) continue
            best = s
            bestD = d
        }
        val s = best ?: return null
        val k = (1 until s.pts.size).minByOrNull { segmentDist(b.x, b.y, s.pts[it - 1], s.pts[it]) } ?: return null
        val p = s.pts[k - 1]
        val q = s.pts[k]
        val dx = q.x - p.x
        val dy = q.y - p.y
        val l2 = dx * dx + dy * dy
        val f = if (l2 <= 0f) 0f else (((b.x - p.x) * dx + (b.y - p.y) * dy) / l2).coerceIn(0f, 1f)
        val inside = InkFill.winding(b.x, b.y, listOf(s.pts)) != 0
        val angle = if (bestD > 1e-4f) {
            val side = if (inside) -1f else 1f
            atan2((p.y + dy * f - b.y) * side, (p.x + dx * f - b.x) * side)
        } else {
            // على الحافة نفسها: عموديًا عليها نحو الداخل
            val l = kotlin.math.sqrt(l2).coerceAtLeast(1e-9f)
            val nx = -dy / l
            val ny = dx / l
            val inward = InkFill.winding(b.x + nx * 0.002f, b.y + ny * 0.002f, listOf(s.pts)) != 0
            if (inward) atan2(ny, nx) else atan2(-ny, -nx)
        }
        val t = ((REACH - bestD) / (REACH - FULL)).coerceIn(0f, 1f)
        return Hit(s, angle, t * t * (3f - 2f * t))
    }
}

/** ما يعرضه شريط الأشكال فوق الصفحة؛ يُحسب مرة لكل تغيير في خطوطها، لا في كل إطار. */
internal class ShapeView {
    private var list: List<Ink>? = null
    private var hidden: List<Ink> = emptyList()
    var lines: List<Ink> = emptyList()
        private set
    var shapes: List<ShapeSides> = emptyList()
        private set
    private var all: List<Joints.Angle>? = null
    private var free: List<Joints.End>? = null
    private var arrows: List<Joints.End>? = null

    val angles get() = all ?: Joints.angles(lines, shapes).also { all = it }
    val freeEnds get() = free ?: Joints.freeEnds(lines, shapes).also { free = it }
    val arrowEnds get() = arrows ?: ArrowSnap.arrows(list ?: emptyList()).flatMap { it.ends }.also { arrows = it }

    /** [without]: خطوط يُسحب طرفها الآن. */
    fun update(strokes: List<Ink>, without: List<Ink>) {
        if (strokes === list && without === hidden) return
        list = strokes
        hidden = without
        val on = if (without.isEmpty()) strokes else strokes.filter { s -> without.none { it === s } }
        lines = Joints.lines(on)
        shapes = on.mapNotNull { ShapeSides.of(it) }
        all = null
        free = null
        arrows = null
    }
}

// ---------------------------------------------------------------- «ارسم وأبقِ»: تغيير الحجم قبل رفع القلم

internal object HoldResize {
    /**
     * الشكل بعد تحريك القلم من [from] إلى [to] وهو مضغوط: المغلق يكبر أو يصغر حول مركزه،
     * والخط أو السهم يتبع طرفه القلم وتبقى بدايته.
     */
    fun apply(shape: List<Pt>, from: Offset, to: Offset): List<Pt> {
        val closed = shape.size > 3 && dist(shape.first().x, shape.first().y, shape.last().x, shape.last().y) < 1e-3f
        if (closed) {
            val cx = (shape.minOf { it.x } + shape.maxOf { it.x }) / 2f
            val cy = (shape.minOf { it.y } + shape.maxOf { it.y }) / 2f
            val d0 = dist(from.x, from.y, cx, cy)
            if (d0 < 0.004f) return shape
            val big = maxOf(shape.maxOf { it.x } - shape.minOf { it.x }, shape.maxOf { it.y } - shape.minOf { it.y }).coerceAtLeast(1e-4f)
            val k = (dist(to.x, to.y, cx, cy) / d0).coerceIn(0.02f / big, 1f / big + 1f)
            return shape.map { Pt(cx + (it.x - cx) * k, cy + (it.y - cy) * k, it.p) }
        }
        val o = shape.first()
        val ux = from.x - o.x; val uy = from.y - o.y
        val vx = to.x - o.x; val vy = to.y - o.y
        val l2 = ux * ux + uy * uy
        if (l2 < 1e-5f || vx * vx + vy * vy < 1e-4f) return shape
        // دوران وتكبير معًا ينقلان u إلى v
        val c = (vx * ux + vy * uy) / l2
        val s = (vy * ux - vx * uy) / l2
        return shape.map { val x = it.x - o.x; val y = it.y - o.y; Pt(o.x + x * c - y * s, o.y + x * s + y * c, it.p) }
    }
}

// ---------------------------------------------------------------- الرسم

private val KNOB_GAP = 20.dp
private val KNOB_REACH = 14.dp
private val KNOB_MARGIN = 10.dp
internal val JOIN_REACH = 14.dp

internal fun androidx.compose.ui.unit.Density.grabEnd(ends: List<Joints.End>, x: Float, y: Float, w: Float, h: Float): Joints.End? =
    Joints.grab(ends, x, y, KNOB_GAP.toPx() / w, KNOB_REACH.toPx() / w, KNOB_MARGIN.toPx() / w, h / w)

/**
 * درجات الزوايا: قوس رفيع هادئ والرقم في فتحته بلا خلفية، ومربع صغير للقائمة. إن لم يتسع القوس
 * للرقم رُسم كاملًا والرقم بعده. [dark]: الصفحة نفسها داكنة (ورق داكن أو قراءة ليلية).
 */
internal fun DrawScope.drawAngles(angles: List<Joints.Angle>, dark: Boolean, alpha: Float = 1f) {
    if (angles.isEmpty() || alpha <= 0f) return
    val w = size.width
    val line = (if (dark) Color(0xFF9AA3B2) else Color(0xFF6B7280)).let { it.copy(alpha = alpha) }
    val text = if (dark) Color(0xFFE8EAF0) else Color(0xFF1F2933)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = text.copy(alpha = alpha).toArgb()
        textSize = 12.sp.toPx()
        textAlign = android.graphics.Paint.Align.CENTER
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    val stroke = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
    val hh = paint.textSize * 0.36f
    val placed = ArrayList<androidx.compose.ui.geometry.Rect>()
    for (a in angles) {
        val c = Offset(a.x * w, a.y * w)
        val mid = a.from + a.sweep / 2f
        val ux = cos(mid)
        val uy = sin(mid)
        val label = "${a.degrees}°"
        val hw = paint.measureText(label) / 2f
        // نصف امتداد الرقم على طول منصّف الزاوية، وعلى طول القوس
        val out = abs(ux) * hw + abs(uy) * hh
        val side = abs(uy) * hw + abs(ux) * hh
        val right = a.degrees == 90
        val r = if (right) minOf(13.dp.toPx(), a.room * w * 0.5f).coerceAtLeast(4.dp.toPx()) else minOf(32.dp.toPx(), a.room * w * 0.6f).coerceAtLeast(6.dp.toPx())
        val half = abs(a.sweep) / 2f
        val gap = (side + 5.dp.toPx()) / r
        val within = !right && (half - gap) * r >= 6.dp.toPx()
        var at = if (within) r else (if (right) r * 1.414f else r) + out + 5.dp.toPx()
        // الزاوية الضيقة: الرقم أبعد قليلًا حيث يتسع له ما بين الخطين
        if (a.degrees < 30) at = maxOf(at, minOf((side + 3.dp.toPx()) / kotlin.math.tan(half), a.room * w * 0.6f))
        val lx = c.x + ux * at
        val ly = c.y + uy * at
        // رقم ركن الشكل الذي لا يتسع داخله أو يغطي رقمًا آخر لا يظهر
        val box = androidx.compose.ui.geometry.Rect(lx - hw, ly - hh, lx + hw, ly + hh)
        val number = a.label && (a.inside == null ||
            listOf(box.topLeft, box.topRight, box.bottomLeft, box.bottomRight).all { a.inside.contains(it.x / w, it.y / w) } && placed.none { it.overlaps(box) })
        if (number) placed.add(box) else if (!right) continue
        if (right) {
            val p = Offset(cos(a.from) * r, sin(a.from) * r)
            val q = Offset(cos(a.from + a.sweep) * r, sin(a.from + a.sweep) * r)
            drawPath(Path().apply { moveTo(c.x + p.x, c.y + p.y); lineTo(c.x + p.x + q.x, c.y + p.y + q.y); lineTo(c.x + q.x, c.y + q.y) }, line, style = stroke)
        } else {
            fun arc(from: Float, sweep: Float) = drawArc(
                line, Math.toDegrees(from.toDouble()).toFloat(), Math.toDegrees(sweep.toDouble()).toFloat(), false,
                Offset(c.x - r, c.y - r), Size(2 * r, 2 * r), style = stroke
            )
            if (within) {
                val part = (half - gap) * (if (a.sweep < 0f) -1f else 1f)
                arc(a.from, part)
                arc(a.from + a.sweep, -part)
            } else arc(a.from, a.sweep)
        }
        if (number) drawIntoCanvas { it.nativeCanvas.drawText(label, lx, ly - (paint.ascent() + paint.descent()) / 2f, paint) }
    }
}

/** دوائر الأطراف الحرة (والأداة مفتوحة فقط، والقلم لا يرسم). */
internal fun DrawScope.drawKnobs(ends: List<Joints.End>, night: Boolean) {
    val w = size.width
    val accent = ThemeState.scheme.strong
    val card = if (night) Color(0xFF262C36) else Color.White
    for (e in ends) {
        val k = Joints.knob(e, KNOB_GAP.toPx() / w, KNOB_MARGIN.toPx() / w, size.height / w)
        val at = Offset(k.x * w, k.y * w)
        drawCircle(card, 6.dp.toPx(), at)
        drawCircle(accent, 6.dp.toPx(), at, style = Stroke(2.dp.toPx()))
    }
}

/** تظليل خفيف للشكل الذي سيشير إليه السهم. */
internal fun DrawScope.drawArrowTarget(s: Ink) {
    val w = size.width
    val path = Path()
    s.pts.forEachIndexed { i, p -> if (i == 0) path.moveTo(p.x * w, p.y * w) else path.lineTo(p.x * w, p.y * w) }
    path.close()
    val col = ThemeState.scheme.strong
    drawPath(path, col.copy(alpha = 0.14f))
    drawPath(path, col.copy(alpha = 0.55f), style = Stroke(s.width * w + 4.dp.toPx(), join = androidx.compose.ui.graphics.StrokeJoin.Round))
}

// ---------------------------------------------------------------- إطار التحديد

/** أركان إطار التحديد: 0 أعلى يسار، 1 أعلى يمين، 2 أسفل يمين، 3 أسفل يسار. */
internal fun frameCorner(bb: FloatArray, i: Int): Offset =
    Offset(if (i == 1 || i == 2) bb[2] else bb[0], if (i >= 2) bb[3] else bb[1])

/** الركن الذي نزل عليه القلم أو -1. داخل إطار صغير تضيق مساحة الأركان ليبقى مكان للتحريك. */
internal fun frameCornerAt(bb: FloatArray, x: Float, y: Float): Int {
    val inside = x >= bb[0] && x <= bb[2] && y >= bb[1] && y <= bb[3]
    val reach = if (inside) minOf(0.035f, 0.3f * minOf(bb[2] - bb[0], bb[3] - bb[1])) else 0.035f
    val i = (0..3).minByOrNull { val c = frameCorner(bb, it); dist(c.x, c.y, x, y) } ?: return -1
    val c = frameCorner(bb, i)
    return if (dist(c.x, c.y, x, y) < reach) i else -1
}

internal val ROTATE_GAP = 34.dp

/** مقبض التدوير: فوق الإطار، أو تحته إن لم يتسع أعلى الصفحة، أو داخله إن لم يتسع الاثنان. */
internal fun rotateKnob(bb: FloatArray, gap: Float, margin: Float, bottom: Float): Offset {
    val y = when {
        bb[1] - gap >= margin -> bb[1] - gap
        bb[3] + gap <= bottom - margin -> bb[3] + gap
        else -> bb[1] + gap
    }
    return Offset((bb[0] + bb[2]) / 2f, y)
}
