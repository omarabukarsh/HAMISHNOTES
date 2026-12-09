package com.hamishnotes.app

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** شكل خط قلم الحبر: الرسم الحي التراكمي يطابق الكامل، والشكل متصل بلا ثقوب، والسماكة بلا قفزات، والأجزاء قليلة. */
class PenOutlineTest {

    /** كل مقطع: عيّناته (x, y, r, tx, ty). */
    private class Rec : OutlineSink {
        val runs = ArrayList<FloatArray>()
        override fun run(buf: FloatArray, from: Int, count: Int) {
            runs += buf.copyOfRange(from * PenOutline.STRIDE, (from + count) * PenOutline.STRIDE)
        }
    }

    private fun inQuad(v: FloatArray, x: Float, y: Float): Boolean {
        var pos = false; var neg = false
        for (i in 0 until 4) {
            val ax = v[i * 2]; val ay = v[i * 2 + 1]
            val bx = v[(i + 1) % 4 * 2]; val by = v[(i + 1) % 4 * 2 + 1]
            val c = (bx - ax) * (y - ay) - (by - ay) * (x - ax)
            if (c > 1e-4f) pos = true
            if (c < -1e-4f) neg = true
        }
        return !(pos && neg)
    }

    /** داخل الشكل: داخل طرف دائري لعيّنة، أو بين حافتي عيّنتين متتاليتين في نفس المقطع. */
    private fun contains(runs: List<FloatArray>, x: Float, y: Float): Boolean = runs.any { s ->
        val c = s.size / 5
        (0 until c).any { i -> hypot(x - s[i * 5], y - s[i * 5 + 1]) <= s[i * 5 + 2] } ||
            (1 until c).any { i ->
                fun l(k: Int) = floatArrayOf(s[k * 5] - s[k * 5 + 4] * s[k * 5 + 2], s[k * 5 + 1] + s[k * 5 + 3] * s[k * 5 + 2])
                fun r(k: Int) = floatArrayOf(s[k * 5] + s[k * 5 + 4] * s[k * 5 + 2], s[k * 5 + 1] - s[k * 5 + 3] * s[k * 5 + 2])
                val a = l(i - 1); val b = l(i); val cc = r(i); val d = r(i - 1)
                inQuad(floatArrayOf(a[0], a[1], b[0], b[1], cc[0], cc[1], d[0], d[1]), x, y)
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

    /** عيّنات المقاطع متسلسلة (العيّنة المشتركة بين مقطعين متتاليين مرة واحدة). */
    private fun chain(runs: List<FloatArray>): FloatArray {
        val out = ArrayList<Float>()
        for ((k, s) in runs.withIndex()) {
            val skip = if (k > 0) 5 else 0
            for (i in skip until s.size) out += s[i]
        }
        return out.toFloatArray()
    }

    @Test
    fun liveIncremental_matchesFullOutline() {
        val pts = handwriting()
        val fullO = PenOutline(1000f, 0.006f, Tool.FOUNTAIN).apply { pts.forEach { add(it) } }
        val expected = fullO.allSamples()

        val live = Rec()
        val o = PenOutline(1000f, 0.006f, Tool.FOUNTAIN)
        for (p in pts) {
            o.add(p)
            o.flush(live)
            o.tail(Rec()) // الذيل لا يغيّر الحالة
        }
        o.tail(live)
        assertArrayEquals(expected, chain(live.runs), 0f)
    }

    @Test
    fun outline_coversCenterline_andStaysWithinWidth() {
        val pts = handwriting()
        val scale = 1000f
        val rec = Rec()
        val o = PenOutline(scale, 0.006f, Tool.FOUNTAIN)
        pts.forEach { o.add(it) }
        o.all(rec)
        for (i in 1 until pts.size) {
            val a = pts[i - 1]; val b = pts[i]
            for (k in 0..4) {
                val f = k / 4f
                val x = (a.x + (b.x - a.x) * f) * scale
                val y = (a.y + (b.y - a.y) * f) * scale
                assertTrue("hole at $i/$k", contains(rec.runs, x, y))
            }
        }
        assertFalse(contains(rec.runs, pts[80].x * scale, pts[80].y * scale - 60f))
        val maxR = o.radiusOf(1f) + 1e-3f
        for (s in rec.runs) for (i in 0 until s.size / 5) assertTrue(s[i * 5 + 2] <= maxR)
    }

    @Test
    fun smoothCurve_isFewPieces() {
        // قوس ناعم طويل: مقطع واحد تقريبًا، لا مئات الأجزاء المتراكبة
        val rec = Rec()
        val o = PenOutline(1000f, 0.006f, Tool.FOUNTAIN)
        for (i in 0..200) {
            val a = i / 200f * PI.toFloat()
            o.add(Pt(0.5f + 0.3f * cos(a), 0.5f + 0.3f * sin(a), 0.5f))
        }
        o.all(rec)
        assertTrue("runs=${rec.runs.size}", rec.runs.size <= 2)
    }

    @Test
    fun width_changesGradually_despiteNoisyPressure() {
        val o = PenOutline(1000f, 0.008f, Tool.FOUNTAIN)
        for (i in 0 until 60) o.add(Pt(0.1f + i * 0.002f, 0.5f, if (i % 2 == 0) 0.05f else 1f))
        val s = o.allSamples()
        for (i in 1 until s.size / 5) {
            val d = hypot(s[i * 5] - s[i * 5 - 5], s[i * 5 + 1] - s[i * 5 - 4])
            assertTrue("jump at $i", abs(s[i * 5 + 2] - s[i * 5 - 3]) <= PenOutline.MAX_SLOPE * d * 1.5f + 1e-3f)
        }
    }

    @Test
    fun singlePoint_isDot() {
        val rec = Rec()
        PenOutline(1000f, 0.006f, Tool.FOUNTAIN).apply { add(Pt(0.5f, 0.5f, 0.6f)) }.all(rec)
        assertEquals(1, rec.runs.size)
        assertEquals(1000f * 0.006f * (0.4f + 0.6f) / 2f, rec.runs[0][2], 1e-4f)
    }
}
