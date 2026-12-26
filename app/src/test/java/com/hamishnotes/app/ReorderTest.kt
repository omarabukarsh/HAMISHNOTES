package com.hamishnotes.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** ترتيب المواد والمجلدات بالسحب في القائمة الجانبية (واحد في المكانين)، وتحديدها بالضغط المطوّل والسحب في الصفحة. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1200dp-h900dp-land")
class ReorderTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val c = AppController
    private val prefs by lazy { rule.activity.getSharedPreferences("reorder", 0) }

    private fun setUp(names: List<String> = listOf("Aaa", "Bbb", "Ccc", "Ddd"), rtl: Boolean = false, subs: List<String> = emptyList(), open: String? = null) {
        val ctx = rule.activity.applicationContext
        fun put(name: String, v: Any) = c::class.java.getDeclaredField(name).run { isAccessible = true; set(c, v) }
        put("appContext", ctx); put("repo", LibraryRepository(ctx)); put("prefs", prefs)
        clear()
        c.folders.addAll(names); c.sections.addAll(subs)
        c.library.add(DocEntry("d", "Lecture", DocType.PDF, "d.pdf", 0, 1, 0L, 1000L, false, 0))
        c::class.java.getDeclaredMethod("setLibraryLoaded", Boolean::class.java).run { isAccessible = true; invoke(c, true) }
        c.libraryFolder = open; c.libraryFilter = LibraryFilter.ALL
        rule.setContent {
            MyNotesTheme {
                CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) { Column { LibraryScreen() } }
            }
        }
        rule.waitForIdle()
    }

    private fun clear() {
        c.folders.clear(); c.sections.clear(); c.expandedSubjects.clear(); c.library.clear(); c.libraryFolder = null; c.selection.end()
    }

    @After fun done() = clear()

    /** أول ظهور للاسم في القائمة الجانبية، وآخره في الصفحة. */
    private fun side(n: String) = rule.onAllNodesWithText(n)[0]
    private fun page(n: String) = rule.onAllNodesWithText(n).let { it[it.fetchSemanticsNodes().size - 1] }
    private fun at(n: SemanticsNodeInteraction) = n.fetchSemanticsNode().boundsInRoot.center

    private fun drag(from: SemanticsNodeInteraction, by: Offset, lift: Boolean = true) {
        from.performTouchInput {
            down(center); advanceEventTime(700); move()
            repeat(10) { moveBy(by / 10f) }
            advanceEventTime(50)
            if (lift) up()
        }
        rule.waitForIdle()
    }

    @Test fun orderFillsOnlyItsOwnPlaces() {
        assertEquals(listOf("c", "x", "a", "b"), applyOrder(listOf("a", "x", "b", "c"), listOf("c", "a", "b", "gone")))
    }

    @Test fun sidebarDragOrdersThePageToo() {
        setUp()
        drag(side("Aaa"), at(side("Ccc")) - at(side("Aaa")))
        assertEquals(listOf("Bbb", "Ccc", "Aaa", "Ddd"), c.folders.toList())
        assertTrue(at(side("Aaa")).y > at(side("Ccc")).y)
        assertTrue(at(page("Aaa")).x > at(page("Ccc")).x && at(page("Aaa")).x < at(page("Ddd")).x)
        assertEquals("[\"Bbb\",\"Ccc\",\"Aaa\",\"Ddd\"]", prefs.getString("folders", ""))
        assertTrue(!prefs.contains("page_order"))
    }

    @Test fun pageDragSelectsWithoutReordering() {
        setUp()
        page("Bbb").performTouchInput { down(center); advanceEventTime(700); move() }
        rule.waitForIdle()
        // يُحدد والإصبع ما زال على الشاشة
        assertEquals(listOf("Bbb"), c.selection.topFolders())
        page("Bbb").performTouchInput { up() }
        rule.waitForIdle()
        drag(page("Ddd"), at(page("Ccc")) - at(page("Ddd")))
        assertEquals(setOf("Bbb", "Ccc", "Ddd"), c.selection.topFolders().toSet())
        assertEquals(listOf("Aaa", "Bbb", "Ccc", "Ddd"), c.folders.toList())
        assertEquals(null, c.libraryFolder)
    }

    @Test fun draggingBackUnselectsRightToLeft() {
        setUp(rtl = true)
        assertTrue(at(page("Aaa")).x > at(page("Bbb")).x)
        val step = at(page("Bbb")) - at(page("Aaa"))
        drag(page("Aaa"), step * 2f, lift = false)
        assertEquals(setOf("Aaa", "Bbb", "Ccc"), c.selection.topFolders().toSet())
        page("Aaa").performTouchInput { repeat(10) { moveBy(-step / 10f) }; up() }
        rule.waitForIdle()
        assertEquals(setOf("Aaa", "Bbb"), c.selection.topFolders().toSet())
    }

    @Test fun selectionFollowsTheLines() {
        val names = (10..29).map { "S$it" }
        setUp(names)
        val to = names.first { at(page(it)).y > at(page("S10")).y + 20 }
        drag(page("S10"), at(page(to)) - at(page("S10")))
        assertEquals(names.take(names.indexOf(to) + 1), c.selection.topFolders())
    }

    @Test fun tapOnTheCardOpensAndTheCircleSelects() {
        setUp()
        page("Ddd").performTouchInput { down(center); advanceEventTime(700); move(); up() }
        rule.waitForIdle()
        page("Aaa").performTouchInput { click() }
        rule.waitForIdle()
        assertEquals("Aaa", c.libraryFolder)
        assertEquals(listOf("Ddd"), c.selection.topFolders())
        assertTrue(c.selection.on)
    }

    @Test fun dotsOpenTheSameMenuOnThePage() {
        setUp()
        val dots = rule.onAllNodes(androidx.compose.ui.test.hasContentDescription(L("خيارات المجلد", "Folder options")), useUnmergedTree = true)
        assertEquals(4, dots.fetchSemanticsNodes().size)
        dots[1].performTouchInput { click() }
        rule.waitForIdle()
        assertEquals(1, rule.onAllNodes(hasText(L("حذف الموضوع…", "Delete topic…"))).fetchSemanticsNodes().size)
        assertEquals(null, c.libraryFolder)
        rule.onNode(hasText(L("تسمية", "Rename"))).performTouchInput { click() }
        rule.waitForIdle()
        assertEquals(1, rule.onAllNodes(hasText(L("إعادة تسمية الموضوع", "Rename topic"))).fetchSemanticsNodes().size)
    }

    @Test fun foldersInsideASubject() {
        setUp(subs = listOf("Aaa/One", "Bbb/Else", "Aaa/Two", "Aaa/Three"), open = "Aaa")
        c.toggleSubjectExpanded("Aaa"); rule.waitForIdle()
        drag(side("One"), at(side("Two")) - at(side("One")))
        assertEquals(listOf("Aaa/Two", "Aaa/One", "Aaa/Three"), c.childrenOf("Aaa"))
        assertTrue(at(page("Two")).x < at(page("One")).x)
        assertEquals(listOf("Aaa", "Bbb", "Ccc", "Ddd"), c.folders.toList())
        drag(page("Three"), at(page("One")) - at(page("Three")))
        assertEquals(setOf("Aaa/One", "Aaa/Three"), c.selection.topFolders().toSet())
        c.selection.end()
        // مادة مفتوحة (أطول) تنتقل بمجلداتها
        drag(side("Bbb"), at(side("Aaa")) - at(side("Bbb")) - Offset(0f, 20f))
        assertEquals(listOf("Bbb", "Aaa", "Ccc", "Ddd"), c.folders.toList())
    }

    @Test fun holdOpensTheMenuBeforeLiftingAndDraggingClosesIt() {
        setUp()
        val rename = hasText(L("تسمية", "Rename"))
        side("Bbb").performTouchInput { down(center); advanceEventTime(700); move() }
        rule.waitForIdle()
        assertEquals(1, rule.onAllNodes(rename).fetchSemanticsNodes().size)
        side("Bbb").performTouchInput { up() }
        rule.waitForIdle()
        assertEquals(1, rule.onAllNodes(rename).fetchSemanticsNodes().size)
        assertEquals(null, c.libraryFolder)
    }

    @Test fun draggingAfterTheMenuOpensClosesItAndReorders() {
        setUp()
        val by = at(side("Ccc")) - at(side("Aaa"))
        side("Aaa").performTouchInput { down(center); advanceEventTime(700); move() }
        rule.waitForIdle()
        side("Aaa").performTouchInput { repeat(10) { moveBy(by / 10f) }; advanceEventTime(50); up() }
        rule.waitForIdle()
        assertEquals(0, rule.onAllNodes(hasText(L("تسمية", "Rename"))).fetchSemanticsNodes().size)
        assertEquals(listOf("Bbb", "Ccc", "Aaa", "Ddd"), c.folders.toList())
    }

    @Test fun tapStillOpensAndQuickSwipeDoesNotReorder() {
        setUp()
        side("Aaa").performTouchInput { down(center); repeat(8) { moveBy(Offset(0f, 12f)) }; up() }
        rule.waitForIdle()
        assertEquals(listOf("Aaa", "Bbb", "Ccc", "Ddd"), c.folders.toList())
        side("Bbb").performTouchInput { down(center); advanceEventTime(40); up() }
        rule.waitForIdle()
        assertEquals("Bbb", c.libraryFolder)
    }

    @Test fun edgeScrollsToTheHiddenOnes() {
        val names = (10..49).map { "S$it" }
        setUp(names)
        side("S10").performTouchInput {
            down(center); advanceEventTime(700); move()
            repeat(20) { moveBy(Offset(0f, 45f)) }
        }
        rule.mainClock.advanceTimeBy(8000)
        side("S10").performTouchInput { up() }
        rule.waitForIdle()
        assertEquals("S10", c.folders.last())
    }

    @Test fun cancelledTouchPutsItBack() {
        setUp()
        drag(side("Aaa"), at(side("Ccc")) - at(side("Aaa")), lift = false)
        side("Aaa").performTouchInput { cancel() }
        rule.waitForIdle()
        assertEquals(listOf("Aaa", "Bbb", "Ccc", "Ddd"), c.folders.toList())
        assertTrue(at(side("Aaa")).y < at(side("Bbb")).y)
    }
}
