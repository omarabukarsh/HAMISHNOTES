package com.hamishnotes.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.math.hypot

/** حسابات الأشكال: الزوايا، السهم، مسح الملء، الأركان، و«ارسم وأبقِ». */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShapeToolsTest {
    private fun p(x: Float, y: Float) = Pt(x, y, 0.5f)
    private fun line(a: Pt, b: Pt) = Ink(listOf(a, b), Color.Black, 0.003f, Tool.BALLPOINT, 1L, shape = true, joint = true)
    private fun shape(k: ShapeKind, a: Pt, b: Pt, fill: Boolean = false, alpha: Float = 0.3f) =
        Ink(ShapeBuilder.build(k, a, b, false, ArrowHead.NONE, ArrowHead.NONE, 0.003f).first(), Color.Black, 0.003f, Tool.BALLPOINT, 1L, shape = true, shapeFill = fill, fillAlpha = alpha)

    @Test fun anglesAtJoinsAndCrossings() {
        val a = line(p(.2f, .5f), p(.5f, .5f))
        val b = line(p(.5f, .5f), p(.5f, .2f))
        assertEquals(listOf(90), Joints.angles(listOf(a, b)).map { it.degrees })
        // خط ثالث من النقطة نفسها: لكل فتحة أقل من 180 زاويتها
        val c = line(p(.5f, .5f), p(.7f, .3f))
        assertEquals(listOf(45, 90), Joints.angles(listOf(a, b, c)).map { it.degrees }.sorted())
        // يتجاوز الخط الآخر: الزاوية عند التقاطع
        val x = Joints.angles(listOf(a, line(p(.3f, .4f), p(.5f, .6f)))).single()
        assertEquals(45, x.degrees)
        assertEquals(.4f, x.x, 1e-4f)
        assertTrue(Joints.angles(listOf(a, line(p(.6f, .1f), p(.7f, .3f)))).isEmpty())
        assertEquals(4, Joints.freeEnds(listOf(a, b, c)).size + 1)
    }

    @Test fun lightStopsOnlyNearKnownAngles() {
        val a = listOf(line(p(.2f, .5f), p(.5f, .5f)))
        fun deg(b: Pt) = Joints.angles(a + line(p(.5f, .5f), Joints.place(a, p(.5f, .5f), b, 0.01f))).single().degrees
        assertEquals(90, deg(p(.507f, .2f)))
        assertEquals(84, deg(p(.5f - .3f * Math.cos(Math.toRadians(84.0)).toFloat(), .5f - .3f * Math.sin(Math.toRadians(84.0)).toFloat())))
        // خط لا يلتصق بشيء يبقى حيث القلم
        assertEquals(.707f, Joints.place(a, p(.7f, .5f), p(.707f, .2f), 0.01f).x, 1e-6f)
    }

    @Test fun arrowAimsAtTheCentreWithAGap() {
        val c = shape(ShapeKind.CIRCLE, p(.6f, .4f), p(.8f, .6f))
        val hit = ArrowSnap.find(listOf(c), p(.2f, .5f), p(.61f, .55f), 0.003f)!!
        assertSame(c, hit.target)
        val d = .1f - hypot(hit.tip.x - .7f, hit.tip.y - .5f)
        assertTrue("$d", d < -0.009f && d > -0.014f)
        assertNull(ArrowSnap.find(listOf(c), p(.2f, .5f), p(.5f, .5f), 0.003f))
        // يبدأ من داخل الشكل: لا يلتصق به
        assertNull(ArrowSnap.find(listOf(c), p(.7f, .5f), p(.81f, .5f), 0.003f))
    }

    @Test fun eraserInsideTakesTheFillOnly() {
        val r = shape(ShapeKind.RECT, p(.2f, .2f), p(.6f, .6f), fill = true)
        val head = Ink(ShapeBuilder.build(ShapeKind.LINE, p(.2f, .5f), p(.6f, .5f), false, ArrowHead.NONE, ArrowHead.values().last(), 0.003f).last(), Color.Black, 0.003f, Tool.BALLPOINT, 1L, shape = true, shapeFill = true, fillAlpha = 1f)
        val one = eraseStrokes(listOf(r), Offset(.4f, .4f), .01f).single()
        assertFalse(one.shapeFill)
        assertEquals(r.pts, one.pts)
        // منتصف الضلع: الشكل كله كما كان
        assertTrue(eraseStrokes(listOf(r), Offset(.4f, .2f), .01f).isEmpty())
        // بلا ملء: داخله لا يُمسح شيء
        val list = listOf(one)
        assertSame(list, eraseStrokes(list, Offset(.4f, .4f), .01f))
        if (isClosedShape(head.pts)) {
            assertTrue(head.isArrowHead())
            assertFalse(r.isArrowHead())
        }
        val part = eraseStrokesArea(listOf(r), Offset(.4f, .4f), .01f).single()
        assertFalse(part.shapeFill)
        assertEquals(r.pts, part.pts)
    }

    @Test fun jointFlagIsSavedAndOldInkOpensWithoutIt() {
        val repo = LibraryRepository(RuntimeEnvironment.getApplication())
        val plain = line(p(.1f, .1f), p(.2f, .2f)).copy(joint = false)
        val txt = repo.docDataJson(DocData(mapOf(0 to listOf(line(p(.2f, .5f), p(.5f, .5f)), plain)), emptyMap()))
        repo.annFile("jn").writeText(txt)
        assertEquals(listOf(true, false), repo.loadDocData("jn").ink[0]!!.map { it.joint })
        assertEquals(1, Regex("\"jn\"").findAll(txt).count())
    }

    @Test fun cornersLeaveRoomToMoveSmallThings() {
        val bb = floatArrayOf(.5f, .5f, .54f, .54f)
        assertEquals(-1, frameCornerAt(bb, .52f, .52f))
        assertEquals(0, frameCornerAt(bb, .49f, .49f))
        assertEquals(2, frameCornerAt(bb, .55f, .55f))
        assertTrue(rotateKnob(floatArrayOf(.2f, .5f, .4f, .7f), .05f, .01f, 1.2f).y < .5f)
        assertTrue(rotateKnob(floatArrayOf(.2f, .01f, .4f, .7f), .05f, .01f, 1.2f).y > .7f)
        assertTrue(rotateKnob(floatArrayOf(.2f, .01f, .4f, 1.19f), .05f, .01f, 1.2f).y in .05f..1.1f)
    }

    @Test fun holdThenMoveResizes() {
        val r = shape(ShapeKind.RECT, p(.4f, .4f), p(.6f, .6f)).pts
        val big = HoldResize.apply(r, Offset(.6f, .6f), Offset(.7f, .7f))
        assertEquals(.3f, big.minOf { it.x }, 1e-4f)
        assertEquals(.7f, big.maxOf { it.x }, 1e-4f)
        val l = HoldResize.apply(listOf(p(.2f, .2f), p(.4f, .2f)), Offset(.4f, .2f), Offset(.2f, .5f))
        assertEquals(.2f, l[0].x, 1e-5f)
        assertEquals(.2f, l[1].x, 1e-4f)
        assertEquals(.5f, l[1].y, 1e-4f)
        assertNotNull(l)
    }
}
