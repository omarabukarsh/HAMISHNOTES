package com.hamishnotes.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.activity.ComponentActivity
import androidx.compose.runtime.MutableState
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** ارتفاع واحد لكل الأشرطة في كل حجم، وحفظ الأحجام، وإغلاق القائمة اليسرى في المكتبة. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-mdpi")
class BarSizesTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val c = AppController

    private class Blank : PageSource {
        override val pageCount = 2
        override fun ratio(index: Int) = 0.7f
        override fun render(index: Int, target: (Int, Int) -> Pair<Bitmap, Matrix?>): Bitmap = target(70, 100).first
        override fun close() {}
    }

    @Suppress("UNCHECKED_CAST")
    private fun state(name: String, v: Any?) {
        (AppController::class.java.getDeclaredField("$name\$delegate").apply { isAccessible = true }.get(c) as MutableState<Any?>).value = v
    }

    private fun start(doc: Boolean) {
        val app = rule.activity.applicationContext
        c.initialize(app)
        UiPrefs.init(app)
        I18n.use(app, "en")
        if (!c.openAsTabs) c.toggleOpenAsTabs()
        c.skipLogin(); AppTour.skip()
        // قراءة المكتبة من القرص تنتهي أولًا، وإلا مسحت ما يضيفه الاختبار
        val end = System.currentTimeMillis() + 10_000
        fun until(done: () -> Boolean) {
            while (!done()) {
                assertTrue("timeout", System.currentTimeMillis() < end)
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(2)
            }
        }
        until { c.libraryLoaded }
        c.folders.addAll(listOf("CS313", "PH342"))
        val e = DocEntry("a", "Atlas", DocType.PDF, "a.pdf", 0, 2, 1L, 1L, false, 0)
        c.library.add(e)
        val s = DocSession(e)
        val f = c.repo.mainFile("a.pdf").also { it.writeText("x") }
        c.scope.launch { s.load(f, c.repo) { Blank() } }
        until { s.status !is SessionStatus.Loading }
        c.tabs.add(s)
        rule.mainClock.autoAdvance = false
        c.libraryFilter = LibraryFilter.ALL
        if (doc) { c.penBarOpen = true; state("activeId", "a") }
        rule.setContent { MyNotesApp() }
        settle()
    }

    private fun settle() = repeat(10) { rule.mainClock.advanceTimeBy(100); rule.waitForIdle() }

    @After fun down() {
        state("activeId", null)
        c.tabs.clear(); c.library.clear(); c.folders.clear()
        UiPrefs.resetScales(); UiPrefs.changeSideOpen(true)
        I18n.use(rule.activity, "ar")
    }

    private fun height(tag: String): Float =
        rule.onAllNodesWithTag(tag, useUnmergedTree = true)[0].fetchSemanticsNode().size.height / rule.density.density

    private fun sameAt(vararg tags: String) {
        for (k in listOf(1f, 0.8f, 1.3f)) {
            rule.runOnUiThread { UiPrefs.changeToolbarScale(k); UiPrefs.changeIconScale(1f) }
            settle()
            tags.forEach { assertEquals("$it at $k", 48f * k, height(it), 1.1f) }
        }
        // الأيقونات وحدها لا تغيّر الارتفاع
        rule.runOnUiThread { UiPrefs.changeToolbarScale(1f); UiPrefs.changeIconScale(1.3f) }
        settle()
        tags.forEach { assertEquals("$it, big icons", 48f, height(it), 1.1f) }
    }

    @Test fun tabletBarsShareOneHeight() {
        start(doc = true)
        sameAt("docTab", "libraryTab", "toolbar", "penBar", "undoBar")
    }

    @Test @Config(sdk = [34], qualifiers = "w390dp-h800dp-xhdpi")
    fun phoneBarsShareOneHeight() {
        start(doc = true)
        sameAt("docTab", "toolbar", "phoneDock", "undoBar")
    }

    @Test fun sizesAreKept_andTheOldToolbarSizeStays() {
        val app = rule.activity.applicationContext
        val sp = app.getSharedPreferences("mynotes_ui", Context.MODE_PRIVATE)
        sp.edit().clear().putFloat("toolbar_scale", 0.85f).commit()
        UiPrefs.init(app)
        assertEquals(0.85f, UiPrefs.toolbarScale, 0f)
        UiPrefs.changeToolbarScale(1.3f); UiPrefs.changeIconScale(1.2f); UiPrefs.changeLibraryScale(0.8f); UiPrefs.changeSideOpen(false)
        UiPrefs.init(app)
        assertEquals(listOf(1.3f, 1.2f, 0.8f), listOf(UiPrefs.toolbarScale, UiPrefs.iconScale, UiPrefs.libraryScale))
        assertFalse(UiPrefs.sideOpen)
        UiPrefs.resetScales()
        assertEquals(listOf(1f, 1f, 1f), listOf(UiPrefs.toolbarScale, UiPrefs.iconScale, UiPrefs.libraryScale))
    }

    @Test fun theLeftListClosesAndComesBack() {
        start(doc = false)
        fun title() = rule.onAllNodesWithText("Documents")[0].getUnclippedBoundsInRoot().left.value
        assertEquals(1, rule.onAllNodesWithText("+ Add").fetchSemanticsNodes().size)
        val open = title()
        rule.onNodeWithContentDescription("Close the list").performClick(); settle()
        assertFalse(UiPrefs.sideOpen)
        assertEquals(0, rule.onAllNodesWithText("+ Add").fetchSemanticsNodes().size)
        assertEquals(open - 248f, title(), 1.1f)
        rule.onNodeWithContentDescription("Show the list").performClick(); settle()
        assertEquals(open, title(), 1.1f)
        assertEquals(0, rule.onAllNodesWithContentDescription("Show the list").fetchSemanticsNodes().size)
    }
}
