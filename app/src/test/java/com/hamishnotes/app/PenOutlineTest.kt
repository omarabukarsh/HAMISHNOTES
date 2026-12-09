package com.hamishnotes.app

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** شكل خط قلم الحبر: الرسم الحي التراكمي يطابق الكامل، والشكل متصل بلا ثقوب، والسماكة بلا قفزات. */
class PenOutlineTest {

    private sealed class Part {
        data class C(val x: Float, val y: Float, val r: Float) : Part()
        data class Q(val v: List<Float>) : Part()
    }

    private class Rec : OutlineSink {
        val parts = ArrayList<Part>()
        override fun circle(x: Float, y: Float, r: Float) { parts += Part.C(x, y, r) }
        override fun quad(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float, x4: Float, y4: Float) {
            parts += Part.Q(listOf(x1, y1, x2, y2, x3, y3, x4, y4))
        }
    }

    /** الأجزاء كلها بنفس الاتجاه في PathSink، فالشكل المملوء = اتحادها: النقطة داخله إن كانت داخل أي جزء. */
    private fun contains(parts: List<Part>, x: Float, y: Float): Boolean = parts.any { part ->
        when (part) {
            is Part.C -> hypot(x - part.x, y - part.y) <= part.r
            is Part.Q -> {
                val v = part.v
                var pos = false; var neg = false
                for (i in 0 until 4) {
                    val ax = v[i * 2]; val ay = v[i * 2 + 1]
                    val bx = v[(i + 1) % 4 * 2]; val by = v[(i + 1) % 4 * 2 + 1]
                    val c = (bx - ax) * (y - ay) - (by - ay) * (x - ax)
                    if (c > 1e-4f) pos = true
                    if (c < -1e-4f) neg = true
                }
                !(pos && neg)
            }
        }
    }

    /** خط يشبه الكتابة: حلقة ثم قمم حادة، بضغط متذبذب. نقاط الصفحة (عرض الصفحة = 1). */
    private fun handwriting(): List<Pt> {
        val out = ArrayList<Pt>()
        var seed = 7
        fun noise(): Float { seed = seed * 1103515245 + 12345; return ((seed ushr 16) and 0x7fff) / 32767f - 0.5f }
        for (i in 0 until 160) {
            val t = i / 160f
            val loop = if (t < 0.3f) t / 0.3f * 2 * PI.toFloat() else 0f
            val x = 0.1f + 0.7f * t + (if (t < 0.3f) 0.05f * sin(loop) else 0f)
            val y = 0.3f + (if (t < 0.3f) 0.05f * cos(loop) else 0.08f * abs(sin(t * 18f)))
            out += Pt(x, y, (0.55f + 0.2f * sin(t * 9f) + 0.3f * noise()).coerceIn(0.05f, 1f))
        }
        return out
    }

    @Test
    fun liveIncremental_equalsFullOutline() {
        val pts = handwriting()
        val full = Rec().also { s -> PenOutline(1000f, 0.006f, Tool.FOUNTAIN).apply { pts.forEach { add(it) } }.all(s) }

        val live = Rec()
        val o = PenOutline(1000f, 0.006f, Tool.FOUNTAIN)
        for (p in pts) {
            o.add(p)
            o.flush(live)
            o.tail(Rec()) // الذيل لا يغيّر الحالة
        }
        o.tail(live)
        assertEquals(full.parts, live.parts)
    }

    @Test
    fun outline_coversCenterline_andStaysWithinWidth() {
        val pts = handwriting()
        val scale = 1000f
        val rec = Rec()
        val o = PenOutline(scale, 0.006f, Tool.FOUNTAIN)
        pts.forEach { o.add(it) }
        o.all(rec)
        // كل نقطة على مسار الخط داخل الشكل (لا ثقوب عند الحلقة ولا عند القمم)
        for (i in 1 until pts.size) {
            val a = pts[i - 1]; val b = pts[i]
            for (k in 0..4) {
                val f = k / 4f
                val x = (a.x + (b.x - a.x) * f) * scale
                val y = (a.y + (b.y - a.y) * f) * scale
                assertTrue("hole at $i/$k", contains(rec.parts, x, y))
            }
        }
        // ولا شيء أبعد من أقصى سماكة
        val maxR = o.radiusOf(1f) + 1e-3f
        assertFalse(contains(rec.parts, pts[80].x * scale, pts[80].y * scale - 60f))
        for (part in rec.parts) if (part is Part.C) assertTrue(part.r <= maxR)
    }

    @Test
    fun width_changesGradually_despiteNoisyPressure() {
        val o = PenOutline(1000f, 0.008f, Tool.FOUNTAIN)
        val rec = Rec()
        // ضغط يقفز بين الأدنى والأقصى في كل نقطة
        for (i in 0 until 60) o.add(Pt(0.1f + i * 0.002f, 0.5f, if (i % 2 == 0) 0.05f else 1f))
        o.all(rec)
        val cs = rec.parts.filterIsInstance<Part.C>()
        for (i in 1 until cs.size) {
            val d = hypot(cs[i].x - cs[i - 1].x, cs[i].y - cs[i - 1].y)
            assertTrue("jump at $i", abs(cs[i].r - cs[i - 1].r) <= PenOutline.MAX_SLOPE * d + 1e-3f)
        }
    }

    @Test
    fun singlePoint_isDot() {
        val rec = Rec()
        PenOutline(1000f, 0.006f, Tool.FOUNTAIN).apply { add(Pt(0.5f, 0.5f, 0.6f)) }.all(rec)
        assertEquals(1, rec.parts.size)
        val c = rec.parts[0] as Part.C
        assertEquals(1000f * 0.006f * (0.4f + 0.6f) / 2f, c.r, 1e-4f)
    }
}
