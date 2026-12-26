package com.hamishnotes.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** شريط التحديد: في الهاتف الإجراءات في شريط سفلي كلها ظاهرة، وفي التابلت يبقى كل شيء في الأعلى. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h760dp-port-xhdpi")
class SelectionDockTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val c = AppController

    @Before
    fun setUp() {
        val ctx = rule.activity.applicationContext
        fun put(name: String, v: Any) = c::class.java.getDeclaredField(name).run { isAccessible = true; set(c, v) }
        put("appContext", ctx); put("repo", LibraryRepository(ctx)); put("prefs", ctx.getSharedPreferences("t", 0))
        c.library.clear(); c.folders.clear(); c.tabs.clear(); c.examDates.clear()
        c.folders.addAll(listOf("A1", "B2"))
        repeat(30) { c.library.add(DocEntry("d$it", "Doc $it", DocType.PDF, "d$it.pdf", 0, 1, 0L, 1000L * (100 - it), false, 0)) }
        c::class.java.getDeclaredMethod("setLibraryLoaded", Boolean::class.java).run { isAccessible = true; invoke(c, true) }
        c.libraryFolder = null; c.libraryFilter = LibraryFilter.ALL; c.librarySort = SortMode.values().first(); c.allLooseOnly = false
        lang("en")
        SelectionDockState.space = 0.dp
    }

    @After
    fun tearDown() {
        lang("ar"); c.library.clear(); c.folders.clear()
    }

    private fun lang(l: String) = I18n::class.java.getDeclaredMethod("setLang", String::class.java).run { isAccessible = true; invoke(I18n, l) }

    private fun show() {
        rule.setContent { MyNotesTheme { Box(Modifier.fillMaxSize()) { LibraryScreen() } } }
        rule.waitForIdle()
    }

    private fun select(name: String) {
        rule.onAllNodesWithText(name).onLast().performTouchInput { longClick() }
        rule.waitForIdle()
    }

    private val actions get() = listOf(
        L("مشاركة", "Share"), L("مفضلة", "Favorite"), L("نقل", "Move"), L("نسخة", "Duplicate"), L("حذف", "Delete")
    )

    private fun allActionsVisible() {
        val root = rule.onRoot().getUnclippedBoundsInRoot()
        val boxes = actions.map { rule.onNodeWithText(it).assertIsDisplayed().getUnclippedBoundsInRoot() }
        boxes.forEach { assertTrue("$it", it.left >= root.left && it.right <= root.right && it.top > root.bottom - 120.dp) }
        boxes.zipWithNext { a, b -> assertTrue("$a $b", a.right <= b.left) }
    }

    @Test fun phoneShowsCountAndEveryAction() {
        show(); select("Doc 0")
        rule.onNodeWithText("1 selected").assertIsDisplayed()
        rule.onNodeWithText("Select all").assertIsDisplayed()
        allActionsVisible()
        assertTrue(SelectionDockState.space > 60.dp)
    }

    @Test fun longLanguagesFitInTheDock() {
        lang("pt"); show(); select("Doc 0"); allActionsVisible()
    }

    @Test fun germanFitsInTheDock() {
        lang("de"); show(); select("Doc 0"); allActionsVisible()
    }

    @Test fun titleKeepsOneLineAboveItsButtons() {
        show()
        val t = rule.onAllNodesWithText("Documents").onLast().getUnclippedBoundsInRoot()
        val b = rule.onNodeWithText("Not in a topic").getUnclippedBoundsInRoot()
        assertTrue("$t", t.bottom - t.top < 32.dp)
        assertTrue("$t $b", b.top >= t.bottom)
    }

    @Test fun dockActionsWorkAndLeave() {
        show(); select("Doc 1")
        rule.onNodeWithText("Favorite").performClick(); rule.waitForIdle()
        assertTrue(c.library.first { it.id == "d1" }.favorite)
        rule.onNodeWithContentDescription("Done selecting").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Duplicate").assertDoesNotExist()
        assertEquals(0.dp, SelectionDockState.space)
    }

    @Test fun touchBetweenActionsDoesNotReachDocuments() {
        show(); select("Doc 0")
        val d = rule.onNodeWithText("Delete").getUnclippedBoundsInRoot()
        rule.onRoot().performTouchInput { click(Offset(272.dp.toPx(), d.top.toPx())) }
        rule.waitForIdle()
        rule.onNodeWithText("1 selected").assertIsDisplayed()
        assertEquals(30, c.library.size)
    }

    @Test fun lastRowScrollsAboveTheDock() {
        show(); select("Doc 0")
        repeat(12) { rule.onRoot().performTouchInput { swipeUp(startY = height * 0.7f, endY = height * 0.3f, durationMillis = 60) }; rule.waitForIdle() }
        val last = rule.onAllNodesWithText("Doc 29").onLast().getUnclippedBoundsInRoot()
        val dock = rule.onNodeWithText("Share").getUnclippedBoundsInRoot()
        assertTrue("$last $dock", last.bottom < dock.top - 24.dp)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w900dp-h700dp-land-xhdpi")
    fun tabletKeepsActionsOnTop() {
        show(); select("Doc 0")
        val r = rule.onRoot().getUnclippedBoundsInRoot()
        rule.onNodeWithText("Delete").assertIsDisplayed()
        assertTrue(rule.onNodeWithText("Delete").getUnclippedBoundsInRoot().bottom < r.bottom / 2)
        assertEquals(0.dp, SelectionDockState.space)
    }
}
