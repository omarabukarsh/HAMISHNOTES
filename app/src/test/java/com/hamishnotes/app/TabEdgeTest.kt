package com.hamishnotes.app

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.activity.ComponentActivity
import androidx.compose.runtime.MutableState
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** التبويب المفتوح عند طرف الشريط: كامل، وينتهي بمنحناه قبل زاوية شريط الأدوات. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1000dp-h800dp-mdpi")
class TabEdgeTest {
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

    private lateinit var spare: DocSession

    private fun start(count: Int, lang: String = "en") {
        val app = rule.activity.applicationContext
        c.initialize(app)
        UiPrefs.init(app)
        I18n.use(app, lang)
        if (!c.openAsTabs) c.toggleOpenAsTabs()
        c.skipLogin(); AppTour.skip()
        val end = System.currentTimeMillis() + 10_000
        fun until(done: () -> Boolean) {
            while (!done()) {
                assertTrue("timeout", System.currentTimeMillis() < end)
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(2)
            }
        }
        until { c.libraryLoaded }
        repeat(count + 1) { i ->
            val e = DocEntry("d$i", "Document $i", DocType.PDF, "d$i.pdf", 0, 2, 1L, 1L, false, 0)
            c.library.add(e)
            val s = DocSession(e)
            val f = c.repo.mainFile("d$i.pdf").also { it.writeText("x") }
            c.scope.launch { s.load(f, c.repo) { Blank() } }
            until { s.status !is SessionStatus.Loading }
            if (i < count) c.tabs.add(s) else spare = s
        }
        rule.mainClock.autoAdvance = false
        state("activeId", "d0")
        rule.setContent { MyNotesApp() }
        settle()
    }

    private fun settle() = repeat(10) { rule.mainClock.advanceTimeBy(100); rule.waitForIdle() }

    @After fun down() {
        state("activeId", null)
        c.tabs.clear(); c.library.clear()
        UiPrefs.resetScales()
        I18n.use(rule.activity, "ar")
    }

    /** المسافة بين التبويب رقم [i] وطرفي شريط الأدوات (البداية، النهاية) بوحدة dp. */
    private fun gaps(i: Int): Pair<Float, Float> {
        val tab = rule.onAllNodesWithTag("docTab", useUnmergedTree = true)[i].getUnclippedBoundsInRoot()
        val bar = rule.onAllNodesWithTag("toolbar", useUnmergedTree = true)[0].getUnclippedBoundsInRoot()
        return (tab.left - bar.left).value to (bar.right - tab.right).value
    }

    private fun lastFits(count: Int) {
        for (k in listOf(1f, 0.8f, 1.3f)) {
            rule.runOnUiThread { UiPrefs.changeToolbarScale(k); state("activeId", "d0") }
            settle()
            rule.runOnUiThread { state("activeId", "d${count - 1}") }
            settle()
            val (start, end) = gaps(count - 1)
            // نصف قطر زاوية الشريط ثم نصف قطر المنحنى (بوحدة الشريط نفسه، مكبّرًا أو مصغّرًا)
            assertTrue("last tab at $k: $start $end", end >= 34.9f)
            rule.runOnUiThread { state("activeId", "d0") }
            settle()
            assertTrue("first tab at $k", gaps(0).first >= 34.9f)
        }
    }

    @Test fun tablet() { start(6); lastFits(6) }
    @Test fun tabletArabic() { start(6, "ar"); lastFits(6) }
    @Test @Config(sdk = [34], qualifiers = "w378dp-h800dp-xhdpi") fun phone() { start(3); lastFits(3) }
    @Test @Config(sdk = [34], qualifiers = "w378dp-h800dp-xhdpi") fun phoneTwoTabs() { start(2); lastFits(2) }

    @Test @Config(sdk = [34], qualifiers = "w378dp-h800dp-xhdpi") fun aNewTabIsShownWhole() {
        start(2)
        rule.runOnUiThread { c.tabs.add(spare); state("activeId", spare.id) }
        settle()
        assertTrue("${gaps(2)}", gaps(2).second >= 34.9f)
    }

    @Test fun theShapeEndsWhereTheStripEnds() {
        fun body(from: Float, to: Float) = tabBody(200f, 48f, 18f, from, to)?.let { listOf(it.left, it.top, it.right, it.k) }
        assertEquals(listOf(0f, 0f, 200f, 18f), body(-50f, 400f))
        assertEquals(listOf(0f, 0f, 120f, 18f), body(-50f, 120f))
        assertEquals(listOf(70f, 0f, 200f, 18f), body(70f, 400f))
        // لا يبقى إلا القليل: ينخفض ثم يختفي
        assertEquals(listOf(0f, 24f, 18f, 9f), body(-50f, 18f))
        assertEquals(null, body(-50f, -5f))
    }
}
