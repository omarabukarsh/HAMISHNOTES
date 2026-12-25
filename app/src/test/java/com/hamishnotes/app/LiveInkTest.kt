package com.hamishnotes.app

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** خط الرصاص بعد رفع القلم يبقى الخط الحي نفسه، ولا يُعاد رسمه (فيغمق لحظة) لأن نقاطًا وصلت مع الرفع. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveInkTest {
    private val pts = List(40) { Pt(.1f + it * .01f, .2f + (it % 5) * .01f, .5f) }

    private fun draw(r: LiveInkRaster, p: List<Pt>) = CanvasDrawScope().draw(
        Density(1f), LayoutDirection.Ltr, Canvas(Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888).asImageBitmap()), Size(400f, 400f)
    ) { r.draw(this, p, Color.Black, .005f, Tool.PENCIL, Rect(0f, 0f, 400f, 400f), 1) }

    @Test
    fun theLiftedStrokeIsTheLiveOneEvenWithLatePoints() {
        val r = LiveInkRaster()
        assertFalse(r.holds(pts))
        draw(r, pts.take(33))
        assertTrue(r.holds(pts.take(33)))
        assertTrue(r.holds(pts))
        draw(r, pts)
        assertTrue(r.holds(pts))
    }

    @Test
    fun anotherStrokeIsNotIt() {
        val r = LiveInkRaster()
        draw(r, pts)
        assertFalse(r.holds(pts.take(30)))
        assertFalse(r.holds(pts.map { it.copy() }))
        r.release()
        assertFalse(r.holds(pts))
    }
}
