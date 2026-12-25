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

    @Test fun arrowsStartWithAnOpenHead() {
        assertEquals(ArrowHead.OPEN, PenPrefs.savedArrowEnd(null, null))
        // «بدون» القديم كان الافتراض، والجديد اختيار
        assertEquals(ArrowHead.OPEN, PenPrefs.savedArrowEnd(null, "NONE"))
        assertEquals(ArrowHead.CLOSED, PenPrefs.savedArrowEnd(null, "CLOSED"))
        assertEquals(ArrowHead.NONE, PenPrefs.savedArrowEnd("NONE", "CLOSED"))
    }

    @Test fun anglesKnowTheirLines() {
        val a = line(p(.2f, .5f), p(.5f, .5f))
        val b = line(p(.5f, .5f), p(.5f, .2f))
        val moving = line(p(.5f, .5f), p(.7f, .3f))
        // أثناء الرسم تظهر زوايا الخط المتحرك وحده
        val shown = Joints.angles(listOf(a, b, moving)).filter { x -> x.lines.any { it === moving } }
        assertEquals(listOf(45), shown.map { it.degrees })
        val cross = line(p(.3f, .4f), p(.5f, .6f))
        assertEquals(2, Joints.angles(listOf(a, cross)).single().lines.size)
    }

    @Test fun lightStopsOnlyNearKnownAngles() {
        val a = listOf(line(p(.2f, .5f), p(.5f, .5f)))
        fun deg(b: Pt) = Joints.angles(a + line(p(.5f, .5f), Joints.place(a, p(.5f, .5f), b, 0.01f))).single().degrees
        assertEquals(90, deg(p(.507f, .2f)))
        assertEquals(84, deg(p(.5f - .3f * Math.cos(Math.toRadians(84.0)).toFloat(), .5f - .3f * Math.sin(Math.toRadians(84.0)).toFloat())))
        // خط لا يلتصق بشيء يبقى حيث القلم
        assertEquals(.707f, Joints.place(a, p(.7f, .5f), p(.707f, .2f), 0.01f).x, 1e-6f)
    }

    @Test fun arrowTurnsToTheNearestEdgePoint() {
        val r = shape(ShapeKind.RECT, p(.6f, .4f), p(.8f, .6f))
        val a = p(.2f, .3f)
        val hit = ArrowSnap.find(listOf(r), a, p(.58f, .5f))!!
        assertSame(r, hit.target)
        assertEquals(0f, hit.angle, 1e-3f)
        assertEquals(1f, hit.pull, 1e-3f)
        // يميل بالتدريج كلما اقترب، ولا يتأثر بعيدًا
        val pulls = (0..50).map { ArrowSnap.find(listOf(r), a, p(.54f + it * .001f, .5f))?.pull ?: 0f }
        assertEquals(0f, pulls.first(), 0f)
        assertTrue(pulls.zipWithNext().all { (x, y) -> y >= x && y - x < 0.1f })
        // عبور الحافة لا يقلب الاتجاه
        for (x in listOf(.599f, .6f, .601f, .62f)) assertEquals("$x", 0f, ArrowSnap.find(listOf(r), a, p(x, .5f))!!.angle, 1e-2f)
        // يبدأ من داخل الشكل: لا يتأثر به
        assertNull(ArrowSnap.find(listOf(r), p(.7f, .5f), p(.81f, .5f)))
    }

    private val open = ArrowHead.values().first { it != ArrowHead.NONE && it != ArrowHead.CLOSED }
    private fun arrow(k: ShapeKind, a: Pt, b: Pt, hit: ArrowSnap.Hit?, head: ArrowHead = open) =
        ShapeBuilder.build(k, a, b, false, ArrowHead.NONE, head, 0.003f, hit)
    private fun headAngle(parts: List<List<Pt>>): Float {
        val (l, t, r) = parts.last()
        return Math.toDegrees(kotlin.math.atan2(t.y - (l.y + r.y) / 2f, t.x - (l.x + r.x) / 2f).toDouble()).toFloat()
    }

    private fun deg(a: Pt, b: Pt) = Math.toDegrees(kotlin.math.atan2(b.y - a.y, b.x - a.x).toDouble()).toFloat()

    @Test fun aStraightArrowBendsOnlyNearTheShapeAndItsHeadFollows() {
        val r = shape(ShapeKind.RECT, p(.6f, .4f), p(.8f, .6f))
        val a = p(.2f, .1f)
        val b = p(.58f, .5f)
        for (head in listOf(open, ArrowHead.CLOSED)) {
            val parts = arrow(ShapeKind.LINE, a, b, ArrowSnap.find(listOf(r), a, b), head)
            val body = parts.first()
            assertEquals(15, body.size)
            assertEquals(a.x to a.y, body.first().x to body.first().y)
            assertEquals(b.x, parts.last()[1].x, 0f)
            // الرأس على امتداد آخر الخط، عموديًا على الضلع
            assertEquals(0f, headAngle(parts), 0.5f)
            assertEquals(0f, deg(body[13], body[14]), 0.5f)
            // مستقيم أكثر من ثلثي طوله، ولا انكسار بعده
            assertTrue(kotlin.math.hypot(body[1].x - a.x, body[1].y - a.y) > .55f * kotlin.math.hypot(b.x - a.x, b.y - a.y))
            body.zipWithNext { x, y -> deg(x, y) }.zipWithNext().forEach { (x, y) -> assertTrue("$x $y", kotlin.math.abs(x - y) < 9f) }
        }
        assertTrue(Ink(arrow(ShapeKind.LINE, a, b, ArrowSnap.find(listOf(r), a, b), ArrowHead.CLOSED).last(), Color.Black, 0.003f, Tool.BALLPOINT, 1L, shape = true, shapeFill = true, fillAlpha = 1f).isArrowHead())
        // بلا شكل: مستقيم كله
        val plain = arrow(ShapeKind.LINE, a, b, null)
        assertEquals(2, plain.first().size)
        assertEquals(deg(a, b), headAngle(plain), 0.5f)
        // قصير: يبقى مستقيمًا
        assertEquals(2, arrow(ShapeKind.LINE, p(.56f, .49f), b, ArrowSnap.find(listOf(r), p(.56f, .49f), b)).first().size)
    }

    @Test fun theArrowBendsSmoothlyAsThePenMoves() {
        val r = shape(ShapeKind.RECT, p(.6f, .4f), p(.8f, .6f))
        val a = p(.3f, .2f)
        // طرف القلم يعبر المكان كله حول الشكل: لا قفزة في اتجاه الرأس بعيدًا عن الأركان ووسط الشكل
        val angles = (0..200).map { val b = p(.5f + it * .0005f, .5f); headAngle(arrow(ShapeKind.LINE, a, b, ArrowSnap.find(listOf(r), a, b))) }
        assertTrue(angles.zipWithNext().all { (x, y) -> kotlin.math.abs(x - y) < 4f })
    }

    @Test fun bothEndsBendAndTheArrowIsFoundAgain() {
        val l = shape(ShapeKind.RECT, p(.1f, .2f), p(.3f, .4f))
        val r = shape(ShapeKind.RECT, p(.6f, .5f), p(.8f, .7f))
        val a = p(.31f, .3f)
        val b = p(.59f, .6f)
        val all = listOf(l, r)
        for (start in ArrowHead.values()) for (end in listOf(open, ArrowHead.CLOSED)) {
            val parts = ShapeBuilder.build(ShapeKind.LINE, a, b, false, start, end, .003f, ArrowSnap.find(all, a, b), ArrowSnap.find(all, b, a))
            assertEquals(28, parts.first().size)
            assertEquals(0f, deg(parts.first()[0], parts.first()[1]), 0.5f)
            val inks = parts.mapIndexed { i, x ->
                val shut = i > 0 && isClosedShape(x)
                Ink(x, Color.Black, .003f, Tool.BALLPOINT, 7L, shape = true, shapeFill = shut, fillAlpha = if (shut) 1f else .3f)
            }
            val found = ArrowSnap.arrows(all + inks + shape(ShapeKind.ELBOW, a, b)).single()
            assertEquals(inks.size, found.inks.size)
            assertEquals(start, found.start)
            assertEquals(end, found.end)
            assertEquals(0f, kotlin.math.hypot(found.a.x - a.x, found.a.y - a.y), 1e-5f)
            assertEquals(0f, kotlin.math.hypot(found.b.x - b.x, found.b.y - b.y), 1e-5f)
        }
    }

    private fun sides(k: ShapeKind, a: Pt, b: Pt, rounded: Boolean) =
        ShapeSides.of(Ink(ShapeBuilder.build(k, a, b, rounded, ArrowHead.NONE, ArrowHead.NONE, .003f).first(), Color.Black, .003f, Tool.BALLPOINT, 1L, shape = true))

    @Test fun cornersComeFromTheSidesEvenWhenRounded() {
        for (rounded in listOf(false, true)) {
            val r = sides(ShapeKind.RECT, p(.2f, .2f), p(.5f, .4f), rounded)!!
            assertEquals(listOf(90, 90, 90, 90), r.degrees)
            assertEquals(.2f, r.corners[0].x, 1e-4f)
            assertEquals(.2f, r.corners[0].y, 1e-4f)
            assertEquals(1, Joints.corners(r).count { it.label })
            val t = sides(ShapeKind.TRIANGLE, p(.2f, .2f), p(.53f, .41f), rounded)!!
            assertEquals(3, t.size)
            assertEquals(180, t.degrees.sum())
            assertEquals(t.degrees[1], t.degrees[2])
            assertEquals(3, Joints.corners(t).count { it.label })
            assertEquals(360, sides(ShapeKind.DIAMOND, p(.2f, .2f), p(.53f, .41f), rounded)!!.degrees.sum())
            for (k in listOf(ShapeKind.CIRCLE, ShapeKind.ELLIPSE, ShapeKind.LINE, ShapeKind.ELBOW, ShapeKind.CURVE)) assertNull("$k", sides(k, p(.2f, .2f), p(.53f, .41f), rounded))
        }
        val head = arrow(ShapeKind.LINE, p(.1f, .1f), p(.4f, .4f), null, ArrowHead.CLOSED).last()
        assertNull(ShapeSides.of(Ink(head, Color.Black, .003f, Tool.BALLPOINT, 1L, shape = true, shapeFill = true, fillAlpha = 1f)))
    }

    @Test fun aTidiedPenShapeHasCornersAndAPlainStrokeHasNone() {
        val c = listOf(p(.2f, .5f), p(.35f, .2f), p(.5f, .5f), p(.2f, .5f))
        val drawn = c.zipWithNext().flatMap { (a, b) -> (0 until 20).map { p(a.x + (b.x - a.x) * it / 20f, a.y + (b.y - a.y) * it / 20f) } } + c.last()
        val tidy = Ink(ShapeRecognizer.recognize(drawn)!!, Color.Black, .003f, Tool.FOUNTAIN, 1L, shape = true)
        val s = ShapeSides.of(tidy)!!
        assertEquals(3, s.size)
        assertEquals(180, s.degrees.sum())
        // بعد تكبيره وتدويره كذلك
        val turned = tidy.copy(pts = tidy.pts.map { Pt(.3f + it.x * 1.3f * .8f - it.y * 1.3f * .6f, .1f + it.x * 1.3f * .6f + it.y * 1.3f * .8f, it.p) })
        assertEquals(s.degrees, ShapeSides.of(turned)!!.degrees)
        assertNull(ShapeSides.of(tidy.copy(pts = drawn, shape = false)))
    }

    @Test fun aLineSplitsTheCornerAndTheSide() {
        for (rounded in listOf(false, true)) {
            val t = sides(ShapeKind.TRIANGLE, p(.2f, .2f), p(.53f, .41f), rounded)!!
            // من الركن الأعلى إلى القاعدة: ركن ينقسم وضلع مجموعه 180
            val from = Joints.stick(emptyList(), listOf(t), .37f, .205f, .012f)!!
            assertEquals(t.tips[0].x, from.x, 0f)
            val to = Joints.place(emptyList(), from, p(.43f, .405f), .012f, listOf(t))
            assertEquals(.41f, to.y, 1e-4f)
            val l = line(from, to)
            val shown = Joints.angles(listOf(l), listOf(t), only = l)
            assertEquals(4, shown.size)
            assertEquals(t.degrees[0], shown.filter { it.y < .3f }.sumOf { it.degrees })
            assertEquals(180, shown.filter { it.y > .3f }.sumOf { it.degrees })
            // الكل: زاويتا الركنين الآخرين أيضًا، والركن المقسوم لا يتكرر
            assertEquals(6, Joints.angles(listOf(l), listOf(t)).size)
            assertTrue(Joints.freeEnds(listOf(l), listOf(t)).isEmpty())
            assertEquals(2, Joints.freeEnds(listOf(l)).size)
            // قرب العمودي على الضلع يقف عند 90
            val square = Joints.place(emptyList(), from, p(from.x + .004f, .405f), .012f, listOf(t))
            assertEquals(from.x, square.x, 1e-4f)
            assertEquals(listOf(90, 90), Joints.angles(listOf(line(from, square)), listOf(t)).filter { it.y > .4f && kotlin.math.abs(it.x - from.x) < .01f }.map { it.degrees })
        }
        // يبدأ من ضلع: يقف عند 90 معه، والضلع نفسه لا يجذب نهايته
        val r = sides(ShapeKind.RECT, p(.2f, .2f), p(.5f, .4f), false)!!
        val a = Joints.stick(emptyList(), listOf(r), .35f, .195f, .012f)!!
        assertEquals(.2f, a.y, 1e-6f)
        assertEquals(.35f, Joints.place(emptyList(), a, p(.353f, .1f), .012f, listOf(r)).x, 1e-4f)
        assertEquals(.205f, Joints.place(emptyList(), a, p(.39f, .205f), .012f, listOf(r)).y, 0f)
    }

    @Test fun elbowAndCurveEnterTheShape() {
        // الشكل فوق طرف السهم: يدخله من أسفل، والطرف حيث القلم
        val r = shape(ShapeKind.RECT, p(.5f, .2f), p(.8f, .4f))
        val a = p(.2f, .3f)
        val b = p(.6f, .42f)
        val hit = ArrowSnap.find(listOf(r), a, b)!!
        for (k in listOf(ShapeKind.ELBOW, ShapeKind.CURVE)) {
            val parts = arrow(k, a, b, hit)
            val body = parts.first()
            assertEquals(a.x to a.y, body.first().x to body.first().y)
            assertEquals(b.x, body.last().x, 1e-6f)
            assertEquals(b.y, body.last().y, 1e-6f)
            assertEquals("$k", -90f, headAngle(parts), 8f)
        }
        val elbow = arrow(ShapeKind.ELBOW, a, b, hit).first()
        assertTrue(elbow.zipWithNext().all { (x, y) -> x.x == y.x || x.y == y.y })
        assertEquals(4, elbow.size)
        // الدخول من الجانب ممكن بزاوية واحدة
        val side = ArrowSnap.find(listOf(r), a, p(.48f, .35f))!!
        assertEquals(3, arrow(ShapeKind.ELBOW, a, p(.48f, .35f), side).first().size)
        assertEquals(0f, headAngle(arrow(ShapeKind.ELBOW, a, p(.48f, .35f), side)), 1f)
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
