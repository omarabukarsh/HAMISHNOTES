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
internal fun Ink.isArrowHead(): Boolean {
    if (!shapeFill || fillAlpha != 1f || pts.size != 4 || !isClosedShape(pts)) return false
    val (l, t, r) = pts
    val a = dist(l.x, l.y, t.x, t.y)
    val b = dist(r.x, r.y, t.x, t.y)
    if (a <= 0f || abs(a - b) > a * 0.02f) return false
    val turn = abs(Joints.angleOf(atan2(l.y - t.y, l.x - t.x), atan2(r.y - t.y, r.x - t.x)))
    return abs(turn - 0.9f) < 0.02f
}

// ---------------------------------------------------------------- خطوط متصلة

/**
 * أداة «خطوط متصلة»: خطوط مستقيمة تلتصق أطرافها، وتظهر الزاوية عند كل التقاء أو تقاطع.
 * كل خط Ink عادي (joint = true) من أوله إلى آخره؛ الزوايا والدوائر تُعرض والأداة مفتوحة فقط ولا تُحفظ.
 */
internal object Joints {
    /** نقطتان على هذا البعد أو أقل (من عرض الصفحة) = طرف واحد. */
    const val SAME = 0.0015f
    /** توقف خفيف عند هذه الزوايا. */
    private val STOPS = floatArrayOf(45f, 60f, 90f)
    private const val STOP_REACH = 2.5f

    class End(val ink: Ink, val first: Boolean) {
        val pt: Pt get() = if (first) ink.pts.first() else ink.pts.last()
        val other: Pt get() = if (first) ink.pts.last() else ink.pts.first()
    }

    /** زاوية عند (x, y): من الاتجاه from بمقدار sweep (راديان). */
    class Angle(val x: Float, val y: Float, val from: Float, val sweep: Float, val room: Float, val lines: List<Ink>) {
        val degrees: Int get() = Math.toDegrees(abs(sweep).toDouble()).roundToInt()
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
    fun freeEnds(lines: List<Ink>): List<End> {
        val all = ends(lines)
        return all.filter { e -> all.none { o -> o.ink !== e.ink && dist(o.pt.x, o.pt.y, e.pt.x, e.pt.y) <= SAME } }
    }

    /**
     * موضع نهاية خط يبدأ من [a] والقلم عند [b]: تلتصق بطرف قريب، أو تتوقف قليلًا عند زاوية معروفة
     * مع الخط الملتصق ببدايته، وإلا تبقى حيث القلم.
     */
    fun place(lines: List<Ink>, a: Pt, b: Pt, reach: Float): Pt {
        nearestEnd(lines, b.x, b.y, reach)?.takeIf { dist(it.x, it.y, a.x, a.y) > reach }?.let { return Pt(it.x, it.y, 0.5f) }
        val len = dist(a.x, a.y, b.x, b.y)
        if (len <= 0f) return b
        val dir = atan2(b.y - a.y, b.x - a.x)
        var turn = 0f
        var best = STOP_REACH
        for (e in ends(lines)) {
            if (dist(e.pt.x, e.pt.y, a.x, a.y) > SAME) continue
            val d = angleOf(atan2(e.other.y - e.pt.y, e.other.x - e.pt.x), dir)
            val deg = Math.toDegrees(abs(d).toDouble()).toFloat()
            for (s in STOPS) if (abs(deg - s) < best) {
                best = abs(deg - s)
                turn = Math.toRadians((s - deg).toDouble()).toFloat() * (if (d < 0f) -1f else 1f)
            }
        }
        if (turn == 0f) return b
        return Pt(a.x + len * cos(dir + turn), a.y + len * sin(dir + turn), 0.5f)
    }

    /** كل الزوايا: بين الخطوط الملتقية عند طرف، وعند التقاطع. */
    fun angles(lines: List<Ink>): List<Angle> {
        val out = ArrayList<Angle>()
        // الالتقاء: الخطوط الخارجة من نقطة واحدة مرتبة حولها، وزاوية بين كل اثنين متجاورين
        val left = ends(lines).toMutableList()
        while (left.isNotEmpty()) {
            val e = left.removeAt(0)
            val rays = arrayListOf(e)
            left.removeAll { o -> (o.ink !== e.ink && dist(o.pt.x, o.pt.y, e.pt.x, e.pt.y) <= SAME).also { if (it) rays.add(o) } }
            if (rays.size < 2) continue
            val dirs = rays.map { r -> Triple(atan2(r.other.y - r.pt.y, r.other.x - r.pt.x), dist(r.pt.x, r.pt.y, r.other.x, r.other.y), r.ink) }.sortedBy { it.first }
            if (dirs.size == 2) {
                add(out, e.pt.x, e.pt.y, dirs[0].first, angleOf(dirs[0].first, dirs[1].first), minOf(dirs[0].second, dirs[1].second), dirs.map { it.third })
            } else for (i in dirs.indices) {
                val n = dirs[(i + 1) % dirs.size]
                var sw = n.first - dirs[i].first
                if (sw < 0f) sw += 2 * PI.toFloat()
                if (sw < PI) add(out, e.pt.x, e.pt.y, dirs[i].first, sw, minOf(dirs[i].second, n.second), listOf(dirs[i].third, n.third))
            }
        }
        // التقاطع: الزاوية الحادة بين الخطين
        for (i in lines.indices) for (j in i + 1 until lines.size) {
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
        return out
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
        val l = dist(e.pt.x, e.pt.y, e.other.x, e.other.y).coerceAtLeast(1e-6f)
        return Offset(
            (e.pt.x + (e.pt.x - e.other.x) / l * gap).coerceIn(margin, 1f - margin),
            (e.pt.y + (e.pt.y - e.other.y) / l * gap).coerceIn(margin, maxOf(margin, bottom - margin))
        )
    }

    /** الطرف الحر الذي نزل القلم على دائرته؛ الأقرب إلى الطرف نفسه يبدأ خطًا جديدًا. */
    fun grab(lines: List<Ink>, x: Float, y: Float, gap: Float, reach: Float, margin: Float, bottom: Float): End? =
        freeEnds(lines).minByOrNull { val k = knob(it, gap, margin, bottom); dist(k.x, k.y, x, y) }?.takeIf {
            val k = knob(it, gap, margin, bottom)
            val d = dist(k.x, k.y, x, y)
            d <= reach && d < dist(it.pt.x, it.pt.y, x, y)
        }
}

// ---------------------------------------------------------------- السهم قرب شكل

/**
 * نهاية السهم قرب شكل مغلق: طرفه يبقى حيث القلم، واتجاهه يميل نحو أقرب نقطة على الحافة،
 * أكثر كلما اقترب. داخل الشكل يبقى الاتجاه إلى الداخل، فلا ينقلب عند عبور الحافة.
 */
internal object ArrowSnap {
    /** يبدأ الميل من هذا البعد، ويكتمل عند [FULL]. */
    private const val REACH = 0.05f
    private const val FULL = 0.025f

    /** [angle]: الاتجاه نحو الحافة، و[pull]: مقدار الميل إليه (0..1). */
    class Hit(val target: Ink, val angle: Float, val pull: Float)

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

internal fun androidx.compose.ui.unit.Density.grabJoint(lines: List<Ink>, x: Float, y: Float, w: Float, h: Float): Joints.End? =
    Joints.grab(lines, x, y, KNOB_GAP.toPx() / w, KNOB_REACH.toPx() / w, KNOB_MARGIN.toPx() / w, h / w)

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
        val at: Float
        if (a.degrees == 90) {
            val s = minOf(13.dp.toPx(), a.room * w * 0.5f).coerceAtLeast(4.dp.toPx())
            val p = Offset(cos(a.from) * s, sin(a.from) * s)
            val q = Offset(cos(a.from + a.sweep) * s, sin(a.from + a.sweep) * s)
            drawPath(Path().apply { moveTo(c.x + p.x, c.y + p.y); lineTo(c.x + p.x + q.x, c.y + p.y + q.y); lineTo(c.x + q.x, c.y + q.y) }, line, style = stroke)
            at = s * 1.414f + out + 5.dp.toPx()
        } else {
            val r = minOf(32.dp.toPx(), a.room * w * 0.6f).coerceAtLeast(6.dp.toPx())
            val half = abs(a.sweep) / 2f
            val gap = (side + 5.dp.toPx()) / r
            fun arc(from: Float, sweep: Float) = drawArc(
                line, Math.toDegrees(from.toDouble()).toFloat(), Math.toDegrees(sweep.toDouble()).toFloat(), false,
                Offset(c.x - r, c.y - r), Size(2 * r, 2 * r), style = stroke
            )
            if ((half - gap) * r >= 6.dp.toPx()) {
                val part = (half - gap) * (if (a.sweep < 0f) -1f else 1f)
                arc(a.from, part)
                arc(a.from + a.sweep, -part)
                at = r
            } else {
                arc(a.from, a.sweep)
                at = r + out + 5.dp.toPx()
            }
        }
        drawIntoCanvas { it.nativeCanvas.drawText(label, c.x + ux * at, c.y + uy * at - (paint.ascent() + paint.descent()) / 2f, paint) }
    }
}

/** دوائر الأطراف الحرة (والأداة مفتوحة فقط، والقلم لا يرسم). */
internal fun DrawScope.drawKnobs(lines: List<Ink>, night: Boolean) {
    val w = size.width
    val accent = ThemeState.scheme.strong
    val card = if (night) Color(0xFF262C36) else Color.White
    for (e in Joints.freeEnds(lines)) {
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
