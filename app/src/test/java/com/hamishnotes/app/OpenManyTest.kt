package com.hamishnotes.app

import androidx.activity.ComponentActivity
import androidx.compose.runtime.MutableState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** زر «فتح» في التحديد، وارتفاع شريط التبويبات بين المكتبة والمستند. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-mdpi")
class OpenManyTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val c = AppController

    @Suppress("UNCHECKED_CAST")
    private fun state(name: String, v: Any?) {
        (AppController::class.java.getDeclaredField("$name\$delegate").apply { isAccessible = true }.get(c) as MutableState<Any?>).value = v
    }

    private fun idle(done: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!done()) {
            assertTrue("timeout", System.currentTimeMillis() < end)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(2)
        }
    }

    private fun settle() = repeat(10) { rule.mainClock.advanceTimeBy(100); rule.waitForIdle() }

    /** d00..: ستة في PH342 (اثنان منها في مجلد)، ثلاثة في PT343، والبقية خارجها. */
    private fun start(tabs: Boolean = true, locked: Set<Int> = emptySet()) {
        val app = rule.activity.applicationContext
        c.initialize(app); UiPrefs.init(app); I18n.use(app, "en")
        if (c.openAsTabs != tabs) c.toggleOpenAsTabs()
        c.skipLogin(); AppTour.skip()
        idle { c.libraryLoaded }
        c.tabs.clear(); c.library.clear(); c.folders.clear(); c.sections.clear()
        c.folders.addAll(listOf("PH342", "PT343", "CS313")); c.sections.add("PH342/Week 1")
        repeat(20) { i ->
            val f = when { i < 4 -> "PH342"; i < 6 -> "PH342/Week 1"; i < 9 -> "PT343"; else -> "" }
            c.library.add(DocEntry(id(i), "Doc ${id(i)}", DocType.PDF, "${id(i)}.pdf", 0, 2, 1L, 1000L - i, false, 0, folder = f, locked = i in locked))
        }
        c.libraryFolder = null; c.libraryFilter = LibraryFilter.ALL; c.librarySort = SortMode.NAME; c.allLooseOnly = false
        rule.mainClock.autoAdvance = false
        rule.setContent { MyNotesApp() }
        settle()
    }

    private fun id(i: Int) = "d%02d".format(i)
    private fun pick(docs: IntRange? = null, vararg folders: String) {
        rule.runOnUiThread { c.selection.on = true; docs?.forEach { c.selection.docs.add(id(it)) }; c.selection.folders.addAll(folders) }
        settle()
    }
    private fun button(t: String) = rule.onNode(hasText(t) and hasClickAction())
    private fun tap(t: String) { button(t).performClick(); settle() }
    private val open get() = c.tabs.map { it.id }

    @After fun down() {
        rule.runOnUiThread { c.selection.end(); c.settingsOpen = false; UiPrefs.resetScales() }
        state("activeId", null)
        if (!c.openAsTabs) c.toggleOpenAsTabs()
        c.tabs.clear(); c.library.clear(); c.folders.clear(); c.sections.clear()
        I18n.use(rule.activity, "ar")
    }

    @Test fun aFewOpenAtOnce_firstShown_othersLoadWhenTapped() {
        start()
        rule.runOnUiThread { c.openDocument(id(11)); c.activate(null) }
        settle()
        pick(9..12)
        val o = button("Open").getUnclippedBoundsInRoot(); val s = button("Share").getUnclippedBoundsInRoot()
        assertTrue("$o $s", o.right <= s.left && o.top == s.top)
        tap("Open")
        assertEquals(listOf(id(11), id(9), id(10), id(12)), open)
        assertEquals(id(9), c.activeId)
        assertFalse(c.selection.on)
        idle { !c.tabs[1].parked }
        assertEquals(listOf(false, false, true, true), c.tabs.map { it.parked })
        idle { c.tabs[1].status !is SessionStatus.Loading }
        assertTrue(c.tabs[3].status is SessionStatus.Loading)
        rule.runOnUiThread { c.activate(id(12)) }
        settle()
        idle { c.tabs[3].status !is SessionStatus.Loading }
        // يُغلق تبويب لم يُحمَّل بعد بلا أثر
        rule.runOnUiThread { c.closeTab(id(10)) }
        settle()
        assertEquals(listOf(id(11), id(9), id(12)), open)
    }

    @Test fun manyAskOnce() {
        start(); pick(7..19); tap("Open")
        rule.onNodeWithText("Open 13 documents?").assertIsDisplayed()
        assertEquals(emptyList<String>(), open)
        tap("Cancel")
        assertTrue(c.selection.on)
        tap("Open"); tap("Open 13")
        assertEquals((7..19).map(::id), open)
        assertEquals(id(7), c.activeId)
        assertEquals(12, c.tabs.count { it.parked })
    }

    @Test fun topicsOpenEverythingInside_withoutTheLocked() {
        start(locked = setOf(2)); pick(null, "PH342", "PT343"); tap("Open")
        rule.onNodeWithText("Everything inside PH342 and PT343").assertIsDisplayed()
        rule.onNodeWithText("PH342: 6 documents, with the folders in it").assertIsDisplayed()
        rule.onNodeWithText("PT343: 3 documents").assertIsDisplayed()
        rule.onNodeWithText("1 locked document is left out").assertIsDisplayed()
        tap("Open 8")
        assertEquals(setOf(0, 1, 3, 4, 5, 6, 7, 8).map(::id), open.sorted())
        assertEquals(id(0), c.activeId)
    }

    @Test fun anEmptyTopicOpensNothing() {
        start(); pick(null, "CS313")
        rule.onNode(hasText("Open") and hasClickAction()).assertIsNotEnabled()
    }

    @Test fun withoutTabsItOffersToTurnThemOn() {
        start(tabs = false); pick(9..12); tap("Open")
        rule.onNodeWithText("Turn on tabs?").assertIsDisplayed()
        tap("Cancel")
        assertFalse(c.openAsTabs)
        tap("Open"); tap("Turn on and open")
        assertTrue(c.openAsTabs)
        assertEquals((9..12).map(::id), open)
    }

    @Test fun withoutTabsOneDocumentJustOpens() {
        start(tabs = false); pick(9..9); tap("Open")
        assertFalse(c.openAsTabs)
        assertEquals(listOf(id(9)), open)
    }

    @Test fun lockedOnesStayClosed() {
        start(locked = setOf(9, 10)); pick(9..10); tap("Open")
        assertEquals(emptyList<String>(), open)
        pick(9..12); tap("Open")
        assertEquals(listOf(id(11), id(12)), open)
    }

    /** أعلى العنصر بوحدة الشاشة، لا بوحدة الشريط المكبّر. */
    private fun top(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true)[0].fetchSemanticsNode().positionInRoot.y / rule.density.density

    private fun heights() {
        start()
        for (k in listOf(1f, 0.8f, 1.3f)) {
            rule.runOnUiThread { UiPrefs.changeToolbarScale(k); c.openDocument(id(9)) }
            settle()
            assertEquals("tab in a document at $k", 8f * k, top("docTab"), 1.1f)
            assertEquals("the document stays where it was at $k", 56f * k, top("document"), 1.1f)
            rule.runOnUiThread { c.activate(null) }
            // ينزل بالتدريج لا دفعة واحدة، والمكتبة معه
            val seen = ArrayList<Pair<Float, Float>>()
            repeat(24) {
                rule.mainClock.advanceTimeByFrame(); rule.waitForIdle()
                if (rule.onAllNodesWithTag("library", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()) seen.add(top("docTab") to top("library"))
            }
            settle()
            seen.zipWithNext { a, b -> assertTrue("jump at $k: $seen", kotlin.math.abs(a.second - b.second) < 3f * k && kotlin.math.abs(a.first - b.first) < 2f * k) }
            assertEquals("tab in the library at $k", 3f * k, top("docTab"), 1.1f)
            assertEquals("library at $k", 47f * k, top("library"), 1.1f)
        }
    }

    @Test fun theStripIsShorterInTheLibrary() = heights()
    @Test @Config(sdk = [34], qualifiers = "w390dp-h800dp-xhdpi") fun theStripIsShorterOnThePhone() = heights()
}
