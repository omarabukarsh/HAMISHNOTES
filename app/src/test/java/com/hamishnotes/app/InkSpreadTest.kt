package com.hamishnotes.app

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.math.sin

/** انتشار الحبر أثناء الكتابة (InkSpread.kt). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class InkSpreadTest {
    private var now = 1000L
    private val clock = InkSpread.clock
    private val pts = List(120) { Pt(.1f + it * .006f, .5f + sin(it * .15f) * .1f, .5f) }

    @Before fun start() { InkSpread.reset(); InkSpread.clock = { now } }
    @After fun end() { InkSpread.reset(); InkSpread.clock = clock }

    private fun paint(block: DrawScope.() -> Unit): Bitmap {
        val b = Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(b.asImageBitmap()), Size(600f, 600f), block)
        return b
    }
    private fun LiveInkRaster.frame(p: List<Pt>, gen: Int = 1, spreads: Boolean = true, color: Color = Color.Black) =
        paint { draw(this, p, color, .02f, Tool.FOUNTAIN, Rect(0f, 0f, 600f, 600f), gen, spreads = spreads) }

    @Test fun widthGrowsFromSeventyToFull() {
        assertEquals(.7f, InkSpread.growth(0f, 0f), 1e-6f)
        assertEquals(.9625f, InkSpread.growth(0f, InkSpread.MS / 2), 1e-4f)
        assertEquals(1f, InkSpread.growth(0f, InkSpread.MS), 0f)
        assertEquals(1f, InkSpread.growth(InkSpread.OLD, 0f), 0f)
    }

    private class Rec : OutlineSink {
        val r = ArrayList<Float>()
        override fun run(buf: FloatArray, from: Int, count: Int) { for (k in from until from + count) r.add(buf[k * PenOutline.STRIDE + 2]) }
    }

    @Test fun theLineGrowsAndEndsExactlyAsBefore() {
        val plain = PenOutline(600f, .02f, Tool.FOUNTAIN).apply { pts.forEach { add(it) } }
        val o = PenOutline(600f, .02f, Tool.FOUNTAIN).apply { spread = true }
        val rec = Rec()
        for ((i, p) in pts.withIndex()) { o.add(p, i * 4f); o.flush(rec, i * 4f) }
        val end = pts.size * 4f
        assertTrue(o.growing(end))
        val young = Rec().also { o.tail(it, end) }.r
        val old = Rec().also { o.tail(it, end + 200f) }.r
        assertEquals(old.size, young.size)
        assertTrue(young.indices.all { young[it] <= old[it] && young[it] >= old[it] * .69f })
        assertTrue(young.last() < old.last() * .75f)
        assertFalse(o.growing(end + 200f))
        // بعد الانتهاء: العيّنات نفسها تمامًا
        assertTrue(plain.allSamples().contentEquals(o.allSamples()))
        assertEquals(plain.allSamples().last(), o.allSamples().last(), 0f)
    }

    @Test fun aLiftedLineGoesOnWhileTheNextIsWritten() {
        val r = LiveInkRaster()
        val s = Ink(pts, Color.Black, .02f, Tool.FOUNTAIN)
        r.frame(pts)
        val tail = r.lift(s)!!
        r.frame(pts.take(3), gen = 2)
        now += 105
        assertTrue(tail.growing())
        assertEquals(0, InkSpread.ready(listOf(s)).size)
        now += 12
        assertFalse(tail.growing())
        assertEquals(1, InkSpread.ready(listOf(s)).size)
    }

    @Test fun theFinishedLineLeavesNothingToRun() {
        val r = LiveInkRaster()
        r.frame(pts)
        now += 400
        r.frame(pts)
        assertFalse(r.growing())
        assertNull(r.lift(Ink(pts, Color.Black, .02f, Tool.FOUNTAIN)))
        r.frame(pts, gen = 2, spreads = false)
        assertFalse(r.growing())
        assertNull(r.lift(Ink(pts, Color.Black, .02f, Tool.FOUNTAIN)))
    }

    @Test fun writingAfterAPauseHasNoStep() {
        val o = PenOutline(1000f, .01f, Tool.FOUNTAIN).apply { spread = true }
        for (i in 0..20) o.add(Pt(.1f + i * .004f, .5f, .5f), i * 8f)
        for (i in 21..40) o.add(Pt(.1f + i * .004f, .5f, .5f), 2000f + (i - 20) * 8f)
        val now = 2000f + 20 * 8f
        val rec = Rec()
        o.tail(rec, now)
        for (k in 1 until rec.r.size) assertTrue(abs(rec.r[k] - rec.r[k - 1]) < rec.r.max() * .1f)
        assertTrue(rec.r.last() < rec.r.first() * .8f)
    }

    @Test fun thePageImageWaitsForTheSpreadingLineOnly() {
        val a = Ink(pts, Color.Black, .02f); val b = a.copy(); val c = a.copy()
        val all = listOf(a, b, c)
        assertSame(all, InkSpread.ready(all))
        InkSpread.hold(b, now + 100)
        assertEquals(1, InkSpread.ready(all).size)
        assertEquals(100L, InkSpread.wait())
        now += 101
        assertSame(all, InkSpread.ready(all))
    }

    @Test fun itStopsInBatterySaverWhenOffAndWhenFramesAreLate() {
        val app = RuntimeEnvironment.getApplication()
        assertTrue(InkSpread.allowed(app))
        repeat(200) { InkSpread.frame(16.7f, 16.7f) }
        assertTrue(InkSpread.allowed(app))
        repeat(4) { InkSpread.frame(60f, 16.7f) }
        assertFalse(InkSpread.allowed(app))
        now += 60_001
        assertTrue(InkSpread.allowed(app))
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.os.PowerManager::class.java)).setIsPowerSaveMode(true)
        now += 4000
        assertFalse(InkSpread.allowed(app))
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.os.PowerManager::class.java)).setIsPowerSaveMode(false)
        now += 4000
        PenPrefs.changeInkSpread(false)
        assertFalse(InkSpread.allowed(app))
        PenPrefs.changeInkSpread(true)
    }
}
