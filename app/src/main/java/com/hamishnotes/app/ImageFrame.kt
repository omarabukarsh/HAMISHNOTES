package com.hamishnotes.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** أبعاد الصورة على الصفحة مع دورانها، وإطارها المحدد: أربع زوايا للحجم ومقبض للتدوير. كل القيم بوحدة عرض الصفحة. */

val ImageItem.h: Float get() = w / aspect
val ImageItem.center: Offset get() = Offset(x + w / 2f, y + h / 2f)

internal fun turned(v: Offset, deg: Float): Offset {
    if (deg == 0f) return v
    val a = Math.toRadians(deg.toDouble())
    val c = cos(a).toFloat(); val s = sin(a).toFloat()
    return Offset(v.x * c - v.y * s, v.x * s + v.y * c)
}

fun ImageItem.holds(px: Float, py: Float, pad: Float = 0f): Boolean {
    val v = turned(Offset(px, py) - center, -rot)
    return abs(v.x) <= w / 2f + pad && abs(v.y) <= h / 2f + pad
}

/** المستطيل القائم المحيط بالصورة بعد دورانها. */
fun ImageItem.bounds(): Rect {
    if (rot == 0f) return Rect(x, y, x + w, y + h)
    val a = Math.toRadians(rot.toDouble())
    val c = abs(cos(a)).toFloat(); val s = abs(sin(a)).toFloat()
    val hw = (w * c + h * s) / 2f; val hh = (w * s + h * c) / 2f
    return Rect(center.x - hw, center.y - hh, center.x + hw, center.y + hh)
}

internal object ImageFrame {
    /** بُعد مقبض التدوير عن حافة الصورة. */
    val STEM = 28.dp
    private val signs = listOf(Offset(-1f, -1f), Offset(1f, -1f), Offset(1f, 1f), Offset(-1f, 1f))

    fun corner(im: ImageItem, i: Int): Offset = im.center + turned(Offset(signs[i].x * im.w / 2f, signs[i].y * im.h / 2f), im.rot)

    fun turnKnob(im: ImageItem, up: Boolean, stem: Float): Offset =
        im.center + turned(Offset(0f, (im.h / 2f + stem) * if (up) -1f else 1f), im.rot)

    /** المقبض تحت الصورة، وينتقل فوقها إن خرج من الصفحة. */
    fun turnUp(im: ImageItem, pageH: Float, stem: Float): Boolean {
        fun fits(p: Offset) = p.x in 0.02f..0.98f && p.y in 0.02f..(pageH - 0.02f)
        return !fits(turnKnob(im, false, stem)) && fits(turnKnob(im, true, stem))
    }

    /** ما تحت الإصبع: 0..3 زاوية، 4 مقبض التدوير، -1 لا شيء. داخل صورة صغيرة يبقى وسطها للتحريك. */
    fun hit(im: ImageItem, p: Offset, up: Boolean, stem: Float): Int {
        if ((turnKnob(im, up, stem) - p).getDistance() < minOf(0.04f, stem * 0.75f)) return 4
        val near = (0..3).minByOrNull { (corner(im, it) - p).getDistance() }!!
        val reach = if (im.holds(p.x, p.y)) minOf(0.04f, 0.3f * minOf(im.w, im.h)) else 0.04f
        return if ((corner(im, near) - p).getDistance() < reach) near else -1
    }

    /** تكبير من الزاوية [i] والزاوية المقابلة ثابتة، والنسبة محفوظة. */
    fun resize(from: ImageItem, i: Int, to: Offset): ImageItem {
        val o = corner(from, (i + 2) % 4)
        val v = turned(to - o, -from.rot)
        val d = Offset(signs[i].x * from.w, signs[i].y * from.h)
        val k = (v.x * d.x + v.y * d.y) / (d.x * d.x + d.y * d.y)
        val w = (from.w * k).coerceIn(0.05f, 1.5f)
        val h = w / from.aspect
        val c = o + turned(Offset(signs[i].x * w / 2f, signs[i].y * h / 2f), from.rot)
        return from.copy(x = c.x - w / 2f, y = c.y - h / 2f, w = w)
    }

    fun turn(from: ImageItem, start: Offset, to: Offset): ImageItem {
        val a = start - from.center; val b = to - from.center
        if (a.getDistance() < 0.001f || b.getDistance() < 0.001f) return from
        val deg = Math.toDegrees((kotlin.math.atan2(b.y, b.x) - kotlin.math.atan2(a.y, a.x)).toDouble()).toFloat()
        val r = snapStraight(from.rot + deg)
        return from.copy(rot = ((r % 360f) + 360f) % 360f)
    }

    fun DrawScope.drawImageFrame(im: ImageItem, w: Float, up: Boolean) {
        val col = Palette.Navy
        val c = im.center * w
        val hw = im.w * w / 2f; val hh = im.h * w / 2f
        rotate(im.rot, c) {
            val edge = c + Offset(0f, if (up) -hh else hh)
            val knob = edge + Offset(0f, STEM.toPx() * if (up) -1f else 1f)
            drawLine(col, edge, knob, 2.dp.toPx())
            drawRect(col, Offset(c.x - hw, c.y - hh), Size(2 * hw, 2 * hh), style = Stroke(2.dp.toPx()))
            for (s in signs) {
                val p = c + Offset(s.x * hw, s.y * hh)
                drawCircle(col, 7.dp.toPx(), p)
                drawCircle(Color.White, 3.5.dp.toPx(), p)
            }
            val r = 10.dp.toPx()
            drawCircle(Color.White, r + 1.2.dp.toPx(), knob)
            drawCircle(col, r, knob)
            // سهم دائري: تدوير
            val a = r * 0.46f
            val ink = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round)
            drawArc(Color.White, -50f, 280f, false, knob - Offset(a, a), Size(2 * a, 2 * a), style = ink)
            val e = knob + Offset(a * 0.643f, a * -0.766f)
            drawPath(Path().apply {
                moveTo(e.x - r * 0.34f, e.y - r * 0.02f); lineTo(e.x + r * 0.02f, e.y + r * 0.04f); lineTo(e.x + r * 0.06f, e.y - r * 0.34f)
            }, Color.White, style = ink)
        }
    }
}
