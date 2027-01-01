package com.hamishnotes.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** ما تمسحه الممحاة هو ما تلمسه الدائرة الظاهرة، لا أقل ولا أكثر (EraserSweep.kt). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EraserSweepTest {
    private fun line(x0: Float, y0: Float, x1: Float, y1: Float, n: Int = 2, w: Float = .004f, tool: Tool = Tool.BALLPOINT) =
        Ink(List(n) { Pt(x0 + (x1 - x0) * it / (n - 1), y0 + (y1 - y0) * it / (n - 1), .5f) }, Color.Black, w, tool)

    @Test fun theCutEndsExactlyAtTheRing() {
        val s = line(.1f, .5f, .9f, .5f, 9)
        val (a, b) = eraseStrokesArea(listOf(s), Offset(.5f, .5f), .05f)
        // الطرف الدائري للحبر يلامس الدائرة من خارجها
        assertEquals(.5f - .05f - .002f, a.pts.last().x, 1e-5f)
        assertEquals(.5f + .05f + .002f, b.pts.first().x, 1e-5f)
        assertEquals(.1f, a.pts.first().x, 0f)
        assertEquals(.9f, b.pts.last().x, 0f)
    }

    @Test fun wideInkIsErasedWhereItsEdgeIsTouched() {
        val s = line(.1f, .5f, .9f, .5f, 9, w = .04f, tool = Tool.HIGHLIGHTER)
        assertEquals(2, eraseStrokesArea(listOf(s), Offset(.5f, .525f), .006f).size)
        assertSame(s, eraseStrokesArea(listOf(s), Offset(.5f, .527f), .006f).single())
        assertTrue(eraseStrokes(listOf(s), Offset(.5f, .525f), .006f).isEmpty())
        assertSame(s, eraseStrokes(listOf(s), Offset(.5f, .527f), .006f).single())
    }

    @Test fun theWholeStrokeGoesEvenBetweenItsPoints() {
        val s = line(.1f, .5f, .9f, .5f)
        assertTrue(eraseStrokes(listOf(s), Offset(.5f, .5f), .01f).isEmpty())
        assertSame(s, eraseStrokes(listOf(s), Offset(.5f, .52f), .01f).single())
    }

    @Test fun aFastMoveLeavesNothingBehind() {
        val path = EraserPath(listOf(Offset(.1f, .5f), Offset(.9f, .5f)), .01f)
        val inks = (1..7).map { line(.1f * it + .05f, .4f, .1f * it + .05f, .6f) }
        val left = eraseStrokesArea(inks, path, true) { true }
        assertEquals(14, left.size)
        for (s in left) for (p in s.pts) assertTrue(kotlin.math.abs(p.y - .5f) >= .012f - 1e-5f)
        assertTrue(eraseStrokes(inks, path) { true }.isEmpty())
    }

    @Test fun nothingInsideTheRingRemainsAndNothingOutsideGoes() {
        val rnd = java.util.Random(3)
        repeat(300) {
            val s = Ink(List(12) { Pt(rnd.nextFloat(), rnd.nextFloat(), rnd.nextFloat()) }, Color.Black, .003f, Tool.FOUNTAIN)
            val at = List(1 + rnd.nextInt(4)) { Offset(rnd.nextFloat(), rnd.nextFloat()) }
            val r = .02f + rnd.nextFloat() * .03f
            val path = EraserPath(at, r)
            val left = eraseStrokesArea(listOf(s), path, true) { true }
            fun d(x: Float, y: Float) = (0 until path.count).minOf { segmentDist(x, y, Pt(path.from(it).x, path.from(it).y, 0f), Pt(path.to(it).x, path.to(it).y, 0f)) }
            fun walk(p: List<Pt>, f: (Float, Float) -> Unit) { for (k in 1 until p.size) for (j in 0..40) f(p[k - 1].x + (p[k].x - p[k - 1].x) * j / 40f, p[k - 1].y + (p[k].y - p[k - 1].y) * j / 40f) }
            for (l in left) walk(l.pts) { x, y -> assertTrue(d(x, y) >= r - 1e-4f) }
            // ما هو أبعد من الدائرة وأعرض حبر يبقى كله
            walk(s.pts) { x, y -> if (d(x, y) > r + .003f) assertTrue(left.any { l -> (1 until l.pts.size).any { segmentDist(x, y, l.pts[it - 1], l.pts[it]) < 1e-3f } }) }
        }
    }

    @Test fun highlightCornersOutsideTheRingStay() {
        val m = MarkRect(.5f, .5f, .7f, .52f)
        assertTrue(EraserPath(listOf(Offset(.49f, .51f)), .02f).touches(m))
        // داخل المربع حول الدائرة، وخارج الدائرة
        assertFalse(EraserPath(listOf(Offset(.485f, .485f)), .02f).touches(m))
        assertTrue(EraserPath(listOf(Offset(.6f, .1f), Offset(.6f, .9f)), .01f).touches(m))
    }

    @Test fun aDotGoesWhenTouched() {
        val dot = Ink(listOf(Pt(.5f, .5f, .5f)), Color.Black, .01f, Tool.BALLPOINT)
        assertTrue(eraseStrokesArea(listOf(dot), Offset(.514f, .5f), .01f).isEmpty())
        assertSame(dot, eraseStrokesArea(listOf(dot), Offset(.516f, .5f), .01f).single())
    }

    /** «فلتر الممحاة»: إطفاء الهايلايتر يحمي تمييز النص كما يحمي خطوطه، ولا يمنع مسح القلم. */
    @Test fun theFilterProtectsTextHighlightsToo() {
        PenPrefs.init(org.robolectric.RuntimeEnvironment.getApplication())
        fun session() = DocSession(DocEntry("filter", "Doc", DocType.PDF, "filter.pdf", 0, 3, 1L, 1L, false, 0)).apply {
            marks = mapOf(0 to listOf(TextMark("m", 0, listOf(MarkRect(.2f, .49f, .8f, .51f)), Color.Yellow, "text", 1L)))
            annotations = mapOf(0 to listOf(line(.2f, .5f, .8f, .5f), line(.2f, .5f, .8f, .5f, tool = Tool.HIGHLIGHTER)))
        }
        val path = listOf(Offset(.4f, .5f), Offset(.6f, .5f))
        val mode = AppController.eraserMode
        try {
            for (m in EraserMode.entries) {
                AppController::class.java.getDeclaredField("eraserMode\$delegate").apply { isAccessible = true }.get(AppController)
                    .let { @Suppress("UNCHECKED_CAST") (it as androidx.compose.runtime.MutableState<EraserMode>).value = m }
                PenPrefs.changeEraseHighlighter(false)
                val kept = session(); val before = kept.marks
                kept.eraseAlong(0, path, .01f)
                assertSame(before, kept.marks)
                assertEquals(1, kept.annotations[0]!!.count { it.tool == Tool.HIGHLIGHTER })
                assertTrue(kept.annotations[0]!!.none { it.tool == Tool.BALLPOINT && it.pts.first().x < .5f && it.pts.last().x > .5f })
                PenPrefs.changeEraseHighlighter(true)
                val gone = session()
                gone.eraseAlong(0, path, .01f)
                assertTrue(gone.marks[0]!!.isEmpty())
            }
        } finally {
            PenPrefs.changeEraseHighlighter(true)
            @Suppress("UNCHECKED_CAST")
            (AppController::class.java.getDeclaredField("eraserMode\$delegate").apply { isAccessible = true }.get(AppController) as androidx.compose.runtime.MutableState<EraserMode>).value = mode
        }
    }
}
