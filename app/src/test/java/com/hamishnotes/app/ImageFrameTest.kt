package com.hamishnotes.app

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** إطار الصورة والملصق على الصفحة: التكبير من أي زاوية والمقابلة ثابتة، والتدوير. */
class ImageFrameTest {
    private val im = ImageItem("a", "a.png", 0, 0.3f, 0.4f, 0.2f, 2f)
    private fun near(a: Offset, b: Offset) = assertEquals("$a $b", 0f, (a - b).getDistance(), 0.0005f)

    @Test fun oppositeCornerStaysFixed() {
        for (rot in listOf(0f, 37f, 90f, 200f)) for (i in 0..3) {
            val a = im.copy(rot = rot)
            val out = ImageFrame.corner(a, i) + (ImageFrame.corner(a, i) - a.center) * 0.6f
            val b = ImageFrame.resize(a, i, out)
            near(ImageFrame.corner(a, (i + 2) % 4), ImageFrame.corner(b, (i + 2) % 4))
            near(out, ImageFrame.corner(b, i))
            assertTrue(b.w > a.w); assertEquals(a.aspect, b.aspect)
        }
        assertEquals(0.05f, ImageFrame.resize(im, 2, ImageFrame.corner(im, 0) - Offset(1f, 1f)).w, 0.0001f)
    }

    @Test fun turnKeepsTheCentreAndSnapsStraight() {
        val k = ImageFrame.turnKnob(im, false, 0.05f)
        fun to(deg: Float) = ImageFrame.turn(im, k, im.center + turned(k - im.center, deg))
        assertEquals(40f, to(40f).rot, 0.01f); near(im.center, to(40f).center)
        assertEquals(90f, to(88f).rot, 0.01f); assertEquals(0f, to(-3f).rot, 0.01f); assertEquals(330f, to(-30f).rot, 0.01f)
    }

    @Test fun touchFindsCornersKnobAndInside() {
        val a = im.copy(rot = 30f)
        for (i in 0..3) assertEquals(i, ImageFrame.hit(a, ImageFrame.corner(a, i), false, 0.06f))
        assertEquals(4, ImageFrame.hit(a, ImageFrame.turnKnob(a, false, 0.06f), false, 0.06f))
        assertEquals(-1, ImageFrame.hit(a, a.center, false, 0.06f)); assertTrue(a.holds(a.center.x, a.center.y))
        assertFalse(a.holds(a.x + 0.002f, a.y + 0.002f)); assertTrue(im.holds(im.x + 0.002f, im.y + 0.002f))
    }

    @Test fun boundsCoverTheTurnedPicture() {
        val b = im.copy(rot = 90f).bounds()
        assertEquals(0.1f, b.width, 0.001f); assertEquals(0.2f, b.height, 0.001f)
        assertTrue(ImageFrame.turnUp(im.copy(y = 1.25f), 1.4f, 0.06f)); assertFalse(ImageFrame.turnUp(im, 1.4f, 0.06f))
    }
}
