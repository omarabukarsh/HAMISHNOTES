package com.hamishnotes.app

import androidx.compose.ui.input.pointer.PointerType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

/** قلم الرصاص: الرسم الحي بالتدريج = الخط الكامل، والحبيبات ثابتة وموزّعة بالتساوي. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PencilInkTest {
    private val pts = (0..40).map { Pt(it / 50f, 0.5f, it / 40f) }

    @Test fun liveSegmentsCoverTheWholeStrokeOnce() {
        fun levels(from: Int, to: Int) = PencilInk.runs(pts, 1000f, from, to).map { it.level }
        val whole = levels(1, 40)
        val live = levels(1, 7) + levels(8, 8) + levels(9, 38) + levels(39, 40)
        // المقاطع نفسها، وتتكرر الدرجة فقط حيث انقسم الرسم
        assertEquals(whole, live.fold(emptyList<Int>()) { a, l -> if (a.lastOrNull() == l) a else a + l })
        assertEquals(1, PencilInk.runs(pts.take(1), 1000f).size)
        assertTrue(PencilInk.runs(emptyList(), 1000f).isEmpty())
    }

    @Test fun pressureMakesItDarkerAndWider() {
        for (i in 1..10) {
            assertTrue(PencilInk.strengthOf(i / 10f) > PencilInk.strengthOf((i - 1) / 10f))
            assertTrue(PencilInk.widthOf(i / 10f) > PencilInk.widthOf((i - 1) / 10f))
        }
        assertTrue(PencilInk.strengthOf(1f) <= 1f)
    }

    @Test fun grainIsTheSameEveryTimeAndEven() {
        val a = PencilInk.grainValues(64)
        assertTrue(a.contentEquals(PencilInk.grainValues(64)))
        assertTrue(abs(a.average() - 0.5) < 0.01)
        assertEquals(0f, a.min(), 0f)
        assertEquals(1f, a.max(), 0f)
    }

    /** الحبيبات تتغير بالتحجيم: صورة صفحة فيها رصاص بعرضها على الشاشة تمامًا. */
    @Test fun aPencilPageIsRenderedAtItsOwnWidth() {
        for ((w, h) in listOf(776 to 970, 1551 to 1939, 2399 to 2999)) {
            val s = inkBitmapSize(w, h, exact = true)
            assertEquals(w to h, s.width to s.height)
            assertTrue(inkBitmapSize(w, h).width >= w)
        }
        assertEquals(2400, inkBitmapSize(3104, 3880, exact = true).width)
    }

    @Test fun fingerGetsAnEvenMiddleValue() {
        val sp = SpeedWidth()
        val v = (0..5).map { PenInput.pressureFor(PointerType.Touch, 1f, Tool.PENCIL, sp, it * 40f, 0f, it * 8L, 1000f) }
        assertEquals(setOf(PencilInk.FLAT), v.toSet())
    }

    private val wd = 0.0093f
    private fun at(x: Float, y: Float) = Pt(x, y, 0.4f)
    private fun starts(p: List<Pt>, width: Float = wd) = PassSplitter.starts(p, width)
    private fun line(from: Float, to: Float, n: Int) = (0..n).map { Pt(from + (to - from) * it / n, 0.5f, 0.4f) }

    @Test fun goingBackOverTheLineIsANewPass() {
        // ذهاب وإياب عشر مرات دون رفع القلم
        val p = (0 until 10).flatMap { k -> line(0.1f, 0.4f, 60).let { if (k % 2 == 1) it.reversed() else it } }
        assertEquals(10, starts(p).size)
        // خط يقطع نفسه مرة
        fun seg(x0: Float, y0: Float, x1: Float, y1: Float) = (0 until 40).map { at(x0 + (x1 - x0) * it / 40f, y0 + (y1 - y0) * it / 40f) }
        val loop = seg(0.1f, 0.5f, 0.4f, 0.5f) + seg(0.4f, 0.5f, 0.4f, 0.3f) + seg(0.4f, 0.3f, 0.25f, 0.3f) + seg(0.25f, 0.3f, 0.25f, 0.6f)
        assertEquals(2, starts(loop).size)
    }

    @Test fun ordinaryStrokesAreOnePass() {
        assertEquals(listOf(1), starts(pts, wd))
        // خط سريع: قطع أطول بكثير من عرضه، ومنعطف
        val fast = (0..12).map { at(0.05f + 0.06f * it, 0.5f + 0.02f * kotlin.math.sin(it.toFloat())) }
        assertEquals(listOf(1), starts(fast, 0.0012f))
        assertEquals(listOf(1), starts(listOf(at(0.1f, 0.5f), at(0.2f, 0.4f), at(0.3f, 0.5f), at(0.4f, 0.4f))))
        // القلم واقف في مكانه ويهتز قليلًا
        val r = java.util.Random(1)
        assertEquals(listOf(1), starts(line(0.1f, 0.2f, 40) + List(300) { at(0.2f + r.nextFloat() * 0.0006f, 0.5f + r.nextFloat() * 0.0006f) } + line(0.2f, 0.3f, 40)))
        assertEquals(listOf(1), starts(pts.take(1)))
    }

    @Test fun livePassesAreTheSavedOnes() {
        val p = (0..300).map { Pt(0.03f + 0.2f * it / 300f, 0.2f + 0.03f * kotlin.math.sin(it * 0.5f), 0.4f) }
        val s = PassSplitter(wd)
        val live = listOf(1) + p.indices.filter { s.add(p[it].x, p[it].y) }
        assertTrue(live.size > 10)
        assertEquals(starts(p), live)
        // وما مضى لا يتغير مع النقاط الجديدة
        assertEquals(live.filter { it < 150 }, starts(p.take(150)))
    }
}
