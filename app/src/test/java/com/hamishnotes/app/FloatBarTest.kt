package com.hamishnotes.app

import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import kotlin.math.abs

/** «فتح المستندات في تبويبات» مطفأ: لا شريط تبويبات، والأدوات عائمة فوق الصفحات. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1200dp-h800dp-land-mdpi")
class FloatBarTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val c = AppController
    private lateinit var repo: LibraryRepository

    private fun put(name: String, v: Any?) = AppController::class.java.getDeclaredField(name).run { isAccessible = true; set(AppController, v) }
    private fun state(setter: String, v: Boolean) =
        AppController::class.java.getDeclaredMethod(setter, Boolean::class.java).run { isAccessible = true; invoke(AppController, v) }

    private var lang = "ar"
    private fun language(v: String) = I18n::class.java.getDeclaredMethod("setLang", String::class.java).run { isAccessible = true; invoke(I18n, v) }

    @Before fun setUp() {
        val ctx = rule.activity.applicationContext
        repo = LibraryRepository(ctx)
        put("appContext", ctx)
        put("repo", repo)
        put("prefs", ctx.getSharedPreferences("float_test", 0))
        state("setLoginSeen", true)
        state("setLibraryLoaded", true)
        state("setOpenAsTabs", false)
        lang = I18n.lang
        language("en")
        c.activate(null)
        c.tabs.clear()
        c.library.clear()
    }

    @After fun tearDown() {
        c.tabs.map { it.id }.forEach { c.closeTab(it) }
        c.activate(null)
        c.library.clear()
        state("setOpenAsTabs", true)
        language(lang)
    }

    private class Fake : PageSource {
        override val pageCount = 20
        override fun ratio(index: Int) = 0.7f
        override fun render(index: Int, target: (Int, Int) -> Pair<Bitmap, Matrix?>) = target(700, 1000).first
        override fun close() {}
    }

    private fun add(id: String): DocSession {
        val e = DocEntry(id, "Lecture $id", DocType.PDF, "$id.pdf", 0, 20, 0L, 0L, false, 0)
        c.library.add(e)
        val f = repo.mainFile("$id.pdf").also { it.writeText("x") }
        val s = DocSession(e)
        c.tabs.add(s)
        c.scope.launch { s.load(f, repo) { Fake() } }
        until("open") { s.pdf != null }
        return s
    }

    private fun until(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!cond()) {
            assertTrue("timeout: $what", System.currentTimeMillis() < end)
            settle(1)
        }
    }

    private fun settle(n: Int = 30) = repeat(n) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        rule.mainClock.advanceTimeByFrame()
        Thread.sleep(1)
    }

    private fun show() {
        rule.setContent { CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { MyNotesTheme { MyNotesApp() } } }
        settle(60)
    }

    @Test fun firstPageStartsUnderTheBarAndScrolledPagesPassBehindIt() {
        val s = add("a")
        c.activate("a")
        show()
        assertTrue(!c.tabStrip)
        val bar = s.topInset
        assertTrue("$bar", bar in 40..90)
        assertEquals(bar + 12f, s.pageWindowRects[0]!!.top, 1.5f)
        assertEquals(bar.toFloat(), s.pagesViewport.top, 1f)
        // القائمة نفسها تصل إلى أعلى الشاشة
        assertEquals(800, s.listState.layoutInfo.viewportSize.height)
        c.scope.launch { s.listState.scrollToItem(3, 0) }
        settle()
        assertEquals(bar + 12f, s.pageWindowRects[3]!!.top, 1.5f)
        assertTrue(s.listState.layoutInfo.visibleItemsInfo.any { it.index == 2 && it.offset + it.size > -bar })
        assertEquals(3, s.currentPage())
    }

    @Test fun zoomKeepsTheMiddleOfWhatIsVisible() {
        val s = add("a")
        c.activate("a")
        show()
        c.scope.launch { s.listState.scrollToItem(4, 300) }
        settle()
        val mid = (800 + s.topInset) / 2f
        fun frac() = s.pageWindowRects[4]!!.let { (mid - it.top) / it.height }
        val before = frac()
        for (f in listOf(1.5f, 0.5f, 1.3f)) {
            rule.runOnUiThread { s.zoomHook!!(f) }
            settle()
            assertTrue("$f $before ${frac()}", abs(before - frac()) < 0.012f)
        }
    }

    @Test fun fitShowsTheWholePageUnderTheBar() {
        val s = add("a")
        c.activate("a")
        show()
        rule.runOnUiThread { s.fitHook!!() }
        settle()
        val r = s.pageWindowRects[0]!!
        assertTrue("$r", r.top >= s.topInset && r.bottom <= 800f)
    }

    /** النسخة السريعة من المكتبة تضع الصفحات حيث ستظهر، ومعها ما خلف الشريط. */
    @Test fun quickCopyMatchesTheLivePages() {
        val s = add("a")
        c.activate("a")
        show()
        for ((page, off) in listOf(0 to 0, 3 to 0, 5 to 200, 7 to 1500)) {
            c.scope.launch { s.listState.scrollToItem(page, off) }
            settle()
            val v = s.pagesViewport
            val spots = pageSpots(20, { 0.7f }, page, off, 1f, 0f, v.width, v.height, 12f, 14f, 12f, v.top)
            val live = s.listState.layoutInfo.visibleItemsInfo.map { it.index }.filter { s.pageWindowRects[it]!!.run { bottom > 0f && top < 800f } }
            assertEquals("$page/$off", live, spots.map { it.index })
            for (sp in spots) assertEquals("$page/$off ${sp.index}", s.pageWindowRects[sp.index]!!.top, sp.rect.top + v.top, 3f)
        }
    }

    @Test fun theLibraryButtonIsInTheBarAndGoesBack() {
        add("a")
        c.activate("a")
        show()
        assertEquals(1, rule.onAllNodesWithText("Library").fetchSemanticsNodes().size)
        rule.onNodeWithText("Library").performClick()
        settle(60)
        assertNull(c.activeId)
        // المستند باقٍ في الذاكرة، ولا شريط فوق المكتبة
        assertEquals(1, c.tabs.size)
        assertTrue(!c.tabStrip)
    }

    @Test fun turningTabsOffKeepsOnlyWhatIsShown() {
        state("setOpenAsTabs", true)
        listOf("a", "b", "c").forEach { add(it) }
        c.activate("b")
        assertEquals(3, c.tabs.size)
        c.toggleOpenAsTabs()
        assertEquals(listOf("b"), c.tabs.map { it.id })
        assertEquals("b", c.activeId)
        // العودة إلى المكتبة لا تغلقه
        c.activate(null)
        assertEquals(listOf("b"), c.tabs.map { it.id })
        c.toggleOpenAsTabs()
        assertTrue(c.tabStrip)
    }

    @Test fun closingTheSplitLeavesNoHiddenDocument() {
        add("a"); add("b")
        AppController::class.java.getDeclaredMethod("setSplitId", String::class.java).run { isAccessible = true; invoke(c, "b") }
        c.activate("a")
        assertEquals(2, c.tabs.size)
        c.closeSplit()
        assertEquals(listOf("a"), c.tabs.map { it.id })
    }
}
