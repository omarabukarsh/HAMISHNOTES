package com.hamishnotes.app

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.MutableState
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** صفحة المكتبة: زر كل البطاقات، والإعدادات في الأعلى، وتبويب المكتبة المخفي، ولون الموضوع الجديد. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-mdpi")
class LibraryPageTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val c = AppController

    @Suppress("UNCHECKED_CAST")
    private fun state(name: String, v: Any?) {
        (AppController::class.java.getDeclaredField("$name\$delegate").apply { isAccessible = true }.get(AppController) as MutableState<Any?>).value = v
    }

    @Before fun setUp() {
        c.initialize(rule.activity.applicationContext); I18n.use(rule.activity.applicationContext, "en")
        c.skipLogin(); AppTour.skip()
        if (!c.openAsTabs) c.toggleOpenAsTabs()
        clear()
        c.folders.add("Bio")
        for (id in listOf("first", "second")) {
            val e = DocEntry(id, "Doc $id", DocType.PDF, "$id.pdf", 0, 3, 1L, 1L, false, 0)
            c.library.add(e); c.tabs.add(DocSession(e))
        }
        state("libraryLoaded", true)
        c.libraryFilter = LibraryFilter.RECENT
        rule.setContent { MyNotesApp() }
        rule.waitForIdle()
    }

    private fun clear() {
        state("activeId", null); c.tabs.clear(); c.library.clear(); c.folders.clear(); c.sections.clear(); c.folderColors.clear(); c.libraryFolder = null
    }

    @After fun tearDown() { clear(); c.settingsOpen = false; I18n.use(rule.activity, "ar") }

    private fun cards(n: Int) = rule.onAllNodesWithText("All cards").assertCountEquals(n)

    @Test fun allCardsButtonIsOnRecentAndAllDocumentsOnly() {
        cards(1)
        rule.runOnIdle { c.libraryFilter = LibraryFilter.ALL }; cards(1)
        rule.runOnIdle { c.libraryFilter = LibraryFilter.FAVORITES }; cards(0)
        rule.runOnIdle { c.libraryFilter = LibraryFilter.ALL; c.libraryFolder = "Bio" }; cards(0)
        rule.onAllNodesWithText("Topic cards").assertCountEquals(1)
    }

    @Test @Config(sdk = [34], qualifiers = "w390dp-h800dp-xhdpi") fun phoneHasTheSameButtonAndSettings() {
        cards(1)
        val s = rule.onNodeWithContentDescription("Settings").fetchSemanticsNode().boundsInRoot
        assertTrue(s.right <= rule.onNodeWithContentDescription("Search").fetchSemanticsNode().boundsInRoot.left)
    }

    /** إغلاق القائمة الجانبية وفتحها: العنوان ينزلق والمجلد يكبر ويأخذ مكانه، بلا قفزة ولا رجوع. */
    @Test fun titleAndFoldersGlideWithTheSideMenu() {
        rule.runOnIdle {
            c.library[0] = c.library[0].copy(lastOpened = System.currentTimeMillis(), lastPage = 1)
            UiPrefs.changeSideOpen(true)
        }
        rule.waitForIdle()
        fun title() = rule.onAllNodesWithText("Recent").fetchSemanticsNodes().maxOf { it.positionInRoot.x }
        fun folder() = rule.onAllNodesWithText("Bio").fetchSemanticsNodes().maxOf { it.boundsInRoot.center.x }
        rule.onAllNodesWithText("Continue reading").assertCountEquals(1)
        for (open in listOf(false, true)) {
            val t = arrayListOf(title()); val f = arrayListOf(folder())
            rule.mainClock.autoAdvance = false
            rule.runOnUiThread { UiPrefs.changeSideOpen(open) }
            repeat(24) { rule.mainClock.advanceTimeByFrame(); t.add(title()); f.add(folder()) }
            rule.mainClock.autoAdvance = true
            rule.waitForIdle()
            assertEquals(title(), t.last(), 0.5f); assertEquals(folder(), f.last(), 0.5f)
            for (l in listOf(t, f)) {
                val all = kotlin.math.abs(l.last() - l.first())
                assertTrue("$open $l", all > 20f)
                // كل خطوة جزء صغير من الطريق، وفي اتجاه واحد
                for (i in 1 until l.size) {
                    val d = (l[i] - l[i - 1]) * (if (l.last() > l.first()) 1 else -1)
                    assertTrue("$open $i $l", d > -1.5f && d < all * 0.25f + 1f)
                }
            }
        }
    }

    /** نصف الشاشة: الشكل الموحد نفسه، بلا صف الأقسام وأزرار المواضيع، والقائمة الجانبية تنزلق بزر. */
    @Test @Config(sdk = [34], qualifiers = "w680dp-h1000dp-mdpi") fun halfScreenOpensTheSameListOverThePage() {
        rule.onAllNodesWithText("Favorites").assertCountEquals(0)
        rule.onAllNodesWithText("Topic").assertCountEquals(0)
        rule.onNodeWithContentDescription("Show the list").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Close the list").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("Favorites").assertCountEquals(0)
        rule.onNodeWithContentDescription("Show the list").performClick()
        rule.onNodeWithText("Favorites").performClick()
        rule.waitForIdle()
        // الاختيار يغلقها، وحالة القائمة الثابتة في الشاشة الكاملة لا تتغير
        assertEquals(LibraryFilter.FAVORITES, c.libraryFilter)
        rule.onAllNodesWithContentDescription("Close the list").assertCountEquals(0)
        assertTrue(UiPrefs.sideOpen)
    }

    /** تغيير عرض النافذة يعيد بناء النشاط: المجلد المفتوح والتحديد باقيان. */
    @Test fun resizingTheWindowKeepsTheFolderAndTheSelection() {
        fun rebuild() {
            rule.activityRule.scenario.recreate()
            rule.activityRule.scenario.onActivity { it.setContent { MyNotesApp() } }
            rule.waitForIdle()
        }
        rebuild()
        rule.runOnIdle { c.libraryFolder = "Bio"; c.library[0] = c.library[0].copy(folder = "Bio"); c.selection.on = true; c.selection.toggleDoc(c.library[0]) }
        rule.waitForIdle()
        rebuild()
        assertEquals("Bio", c.libraryFolder)
        assertTrue(c.selection.on && c.selection.hasDoc(c.library[0]))
        rule.runOnIdle { c.selection.end() }
    }

    @Test fun settingsIsLeftOfSearchAndNotInTheSideMenu() {
        rule.onAllNodesWithText("Settings").assertCountEquals(0)
        val s = rule.onNodeWithContentDescription("Settings")
        assertTrue(s.fetchSemanticsNode().boundsInRoot.right <= rule.onNodeWithContentDescription("Search").fetchSemanticsNode().boundsInRoot.left)
        s.performClick()
        rule.runOnIdle { assertTrue(c.settingsOpen) }
    }

    @Test fun newTopicIsSavedWithThePickedColor() {
        rule.onNodeWithText("+ Add").performClick()
        rule.onNodeWithContentDescription("Purple").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("Pharma")
        rule.onNodeWithText("Save").performClick()
        rule.runOnIdle { assertTrue("Pharma" in c.folders); assertEquals(FolderColor.PURPLE, c.folderColor("Pharma")) }
    }

    /** أول التبويبات: موضعه الأفقي على الشاشة كما يُرسم. */
    private fun x(name: String = "Doc first") = rule.onAllNodesWithText(name).fetchSemanticsNodes().minByOrNull { it.boundsInRoot.top }!!.positionInWindow.x

    @Test fun tabsSlideWhenTheLibraryTabHides() {
        rule.runOnIdle { state("activeId", "second") }
        rule.waitForIdle()
        val inDoc = x()
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { state("activeId", null) }
        val seen = ArrayList<Float>()
        repeat(40) { rule.mainClock.advanceTimeByFrame(); rule.waitForIdle(); seen += x() }
        // يبدأ من مكانه بلا قفزة، وينزلق في اتجاه واحد حتى مكانه الجديد
        assertEquals(inDoc, seen.first(), 6f)
        assertTrue("$seen", seen.zipWithNext().all { (a, b) -> b <= a + 0.5f })
        assertTrue("$seen", seen.zipWithNext().all { (a, b) -> a - b < 40f })
        assertTrue("$seen", inDoc - seen.last() > 60f)
        assertTrue("${seen.distinct().size}", seen.distinct().size > 6)
    }

    @Test fun theOthersSlideWhenATabCloses() {
        val from = x("Doc second"); val to = x("Doc first")
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { c.closeTab("first") }
        val seen = ArrayList<Float>()
        repeat(40) { rule.mainClock.advanceTimeByFrame(); rule.waitForIdle(); seen += x("Doc second") }
        assertEquals(from, seen.first(), 6f); assertEquals(to, seen.last(), 1f)
        assertTrue("$seen", seen.zipWithNext().all { (a, b) -> b <= a + 0.5f && a - b < 60f })
    }

    /** التبويب نفسه، لا بطاقة المستند في المكتبة. */
    private fun tab(name: String) = rule.onNode(hasText(name) and hasAnyAncestor(hasTestTag("docTab")), useUnmergedTree = true)

    @Test fun aDraggedTabSwapsAndSettlesInItsPlace() {
        val first = x("Doc first"); val second = x("Doc second")
        tab("Doc first").performTouchInput {
            down(center); advanceEventTime(700); for (i in 1..20) moveBy(androidx.compose.ui.geometry.Offset(8f, 0f), 16)
        }
        rule.waitForIdle()
        assertEquals(listOf("second", "first"), c.tabs.map { it.id })
        assertEquals(first, x("Doc second"), 1f)
        tab("Doc first").performTouchInput { up() }
        rule.waitForIdle()
        assertEquals(second, x("Doc first"), 1f)
    }
}
