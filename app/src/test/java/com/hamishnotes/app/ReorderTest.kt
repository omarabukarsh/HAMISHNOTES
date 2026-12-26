package com.hamishnotes.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.SemanticsNodeInteraction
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

/** ترتيب المواد والمجلدات بالضغط المطوّل ثم السحب: القائمة الجانبية والصفحة، لكل منهما ترتيبه المحفوظ. */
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

    @Suppress("UNCHECKED_CAST")
    private fun clear() {
        (c::class.java.getDeclaredField("pageOrder").run { isAccessible = true; get(c) } as MutableList<String>).clear()
        c.folders.clear(); c.sections.clear(); c.expandedSubjects.clear(); c.library.clear(); c.libraryFolder = null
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

    @Test fun sidebarDragLeavesThePageAlone() {
        setUp()
        drag(side("Aaa"), at(side("Ccc")) - at(side("Aaa")))
        assertEquals(listOf("Bbb", "Ccc", "Aaa", "Ddd"), c.folders.toList())
        assertEquals(listOf("Aaa", "Bbb", "Ccc", "Ddd"), c.pageFolders())
        assertTrue(at(side("Aaa")).y > at(side("Ccc")).y)
        assertTrue(at(page("Aaa")).x < at(page("Bbb")).x)
        assertEquals("[\"Bbb\",\"Ccc\",\"Aaa\",\"Ddd\"]", prefs.getString("folders", ""))
        assertEquals("[\"Aaa\",\"Bbb\",\"Ccc\",\"Ddd\"]", prefs.getString("page_order", ""))
    }

    @Test fun pageDragLeavesTheSidebarAlone() {
        setUp()
        drag(page("Ddd"), at(page("Aaa")) - at(page("Ddd")))
        assertEquals(listOf("Ddd", "Aaa", "Bbb", "Ccc"), c.pageFolders())
        assertEquals(listOf("Aaa", "Bbb", "Ccc", "Ddd"), c.folders.toList())
        assertEquals(null, c.libraryFolder)
        // مادة جديدة تأتي آخرًا في المكانين، والتسمية تحفظ المكان
        c.addFolder("New"); c.renameFolder("Aaa", "Zzz")
        assertEquals(listOf("Ddd", "Zzz", "Bbb", "Ccc", "New"), c.pageFolders())
        assertEquals(listOf("Zzz", "Bbb", "Ccc", "Ddd", "New"), c.folders.toList())
    }

    @Test fun rightToLeftPage() {
        setUp(rtl = true)
        assertTrue(at(page("Aaa")).x > at(page("Bbb")).x)
        drag(page("Aaa"), at(page("Bbb")) - at(page("Aaa")))
        assertEquals(listOf("Bbb", "Aaa", "Ccc", "Ddd"), c.pageFolders())
    }

    @Test fun tilesWrapOntoLines() {
        val names = (10..29).map { "S$it" }
        setUp(names)
        val to = names.first { at(page(it)).y > at(page("S10")).y + 20 }
        drag(page("S10"), at(page(to)) - at(page("S10")))
        assertEquals(names.indexOf(to), c.pageFolders().indexOf("S10"))
    }

    @Test fun foldersInsideASubject() {
        setUp(subs = listOf("Aaa/One", "Bbb/Else", "Aaa/Two", "Aaa/Three"), open = "Aaa")
        c.toggleSubjectExpanded("Aaa"); rule.waitForIdle()
        drag(side("One"), at(side("Two")) - at(side("One")))
        assertEquals(listOf("Aaa/Two", "Aaa/One", "Aaa/Three"), c.childrenOf("Aaa"))
        assertEquals(listOf("Aaa/One", "Aaa/Two", "Aaa/Three"), c.pageChildren("Aaa"))
        assertEquals(listOf("Aaa", "Bbb", "Ccc", "Ddd"), c.folders.toList())
        drag(page("Three"), at(page("One")) - at(page("Three")))
        assertEquals(listOf("Aaa/Three", "Aaa/One", "Aaa/Two"), c.pageChildren("Aaa"))
        assertEquals(listOf("Aaa/Two", "Aaa/One", "Aaa/Three"), c.childrenOf("Aaa"))
        // مادة مفتوحة (أطول) تنتقل بمجلداتها
        drag(side("Bbb"), at(side("Aaa")) - at(side("Bbb")) - Offset(0f, 20f))
        assertEquals(listOf("Bbb", "Aaa", "Ccc", "Ddd"), c.folders.toList())
    }

    @Test fun holdWithoutMovingOpensTheMenuOnRelease() {
        setUp()
        side("Bbb").performTouchInput { down(center); advanceEventTime(700); move() }
        rule.waitForIdle()
        val rename = hasText(L("تسمية", "Rename"))
        assertEquals(0, rule.onAllNodes(rename).fetchSemanticsNodes().size)
        side("Bbb").performTouchInput { up() }
        rule.waitForIdle()
        assertEquals(1, rule.onAllNodes(rename).fetchSemanticsNodes().size)
        assertEquals(null, c.libraryFolder)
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
