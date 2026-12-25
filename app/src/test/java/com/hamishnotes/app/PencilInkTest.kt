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

    @Test fun fingerGetsAnEvenMiddleValue() {
        val sp = SpeedWidth()
        val v = (0..5).map { PenInput.pressureFor(PointerType.Touch, 1f, Tool.PENCIL, sp, it * 40f, 0f, it * 8L, 1000f) }
        assertEquals(setOf(PencilInk.FLAT), v.toSet())
    }
}
