package com.hamishnotes.app

import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** إغلاق نوت أو الانتقال إلى أخرى: لا شاشة وسيطة، ولا انتظار على الخيط الرئيسي. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h1000dp")
class ScreenSwitchTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private var target by mutableStateOf("a")
    private val ready = mutableStateListOf("a")
    /** المعروض الآن بترتيب الرسم: الأخير هو الأعلى. */
    private val alive = ArrayList<String>()

    private fun host(limit: Long = 900L, fade: Int = 0) {
        rule.setContent {
            SwitchHost(target, { it }, { it in ready }, { _, _ -> limit }, { _, _ -> fade }) { s ->
                DisposableEffect(s) {
                    alive.add(s)
                    onDispose { alive.remove(s) }
                }
                Box(Modifier.fillMaxSize().testTag(s))
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
    }

    private fun change(f: () -> Unit) {
        rule.runOnUiThread { f(); Snapshot.sendApplyNotifications() }
        repeat(2) { shadowOf(Looper.getMainLooper()).idle(); rule.mainClock.advanceTimeByFrame() }
    }

    private fun go(to: String) {
        change { target = to }
    }

    @Test fun oldStaysUntilTheNewOneIsReady() {
        host()
        go("b")
        repeat(20) {
            rule.mainClock.advanceTimeByFrame()
            assertEquals(setOf("a", "b"), alive.toSet())
        }
        change { ready.add("b") }
        rule.mainClock.advanceTimeBy(100)
        assertEquals(listOf("b"), alive)
    }

    @Test fun aSlowScreenShowsAfterTheLimit() {
        host(limit = 300)
        go("b")
        rule.mainClock.advanceTimeBy(200)
        assertEquals(setOf("a", "b"), alive.toSet())
        rule.mainClock.advanceTimeBy(300)
        assertEquals(listOf("b"), alive)
    }

    @Test fun changingTheMindMidwaySkipsTheMiddleOne() {
        host()
        go("b")
        go("c")
        assertEquals(setOf("a", "c"), alive.toSet())
        go("a")
        rule.mainClock.advanceTimeBy(100)
        assertEquals(listOf("a"), alive)
        change { ready.add("c") }
        go("c")
        rule.mainClock.advanceTimeBy(100)
        assertEquals(listOf("c"), alive)
    }

    /** الرعشة في 708: بعد انتقال فيه تلاشٍ كانت القديمة تختفي في أول إطار من الانتقال التالي ثم تعود. */
    @Test fun leavingScreenIsFullyVisibleFromTheFirstFrameOfEverySwitch() {
        ready.add("b")
        val seen = ArrayList<Float>()
        rule.setContent {
            SwitchHost(target, { it }, { it in ready }, { _, _ -> 900L }, { _, _ -> 120 }, onLeavingAlpha = { seen.add(it) }) { Box(Modifier.fillMaxSize()) }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        for (to in listOf("b", "a", "b", "a")) {
            seen.clear()
            go(to)
            rule.mainClock.advanceTimeBy(600)
            assertTrue("$to $seen", seen.size > 2 && seen.first() == 1f && seen.last() < 0.2f)
            // يخف ولا يعود
            for ((x, y) in seen.zipWithNext()) assertTrue("$to $seen", y <= x)
        }
    }

    /** نوت لها صورة: تظهر من أول إطار، وتبقى حتى تجهز الحية تحتها. */
    @Test fun savedPictureShowsAtOnceAndStaysUntilTheLiveOneIsReady() {
        val pic = Still(Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).asImageBitmap(), 0f)
        rule.setContent {
            SwitchHost(target, { it }, { it in ready }, { _, _ -> 500L }, { _, _ -> 0 }, still = { if (it == "b") pic else null }) { s ->
                DisposableEffect(s) { alive.add(s); onDispose { alive.remove(s) } }
                Box(Modifier.fillMaxSize())
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        fun covered() = rule.onAllNodesWithTag("still").fetchSemanticsNodes().size == 1
        rule.runOnUiThread { target = "b"; Snapshot.sendApplyNotifications() }
        rule.mainClock.advanceTimeByFrame()
        assertTrue(covered())
        // البناء بعد ظهور الصورة لا قبله
        assertEquals(listOf("a"), alive)
        rule.mainClock.advanceTimeBy(700)
        assertEquals(listOf("b"), alive)
        assertTrue(covered())
        change { ready.add("b") }
        rule.mainClock.advanceTimeBy(100)
        assertTrue(!covered())
        // الرجوع إلى شاشة بلا صورة لا يُبقي صورة الأخرى
        go("a")
        rule.mainClock.advanceTimeBy(200)
        assertTrue(!covered())
        assertEquals(listOf("a"), alive)
    }

    // ---------- مستندات حقيقية ----------

    private fun entry(id: String, locked: Boolean = false) = DocEntry(id, id, DocType.PDF, "$id.pdf", 0, 20, 0L, 0L, false, 3, locked = locked)

    @Test fun pictureIsUsedOnlyWhenNothingChanged() {
        val s = open("pic")
        AppController.library.add(entry("pic"))
        fun save() = TabPictures.put(s, Still(Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).asImageBitmap(), 0f), TabPictures.sign(s))
        try {
            save()
            assertNotNull(TabPictures.get(s))
            fun stale(what: String, f: () -> Unit) {
                save()
                f()
                assertNull(what, TabPictures.get(s))
                assertEquals(0, TabPictures.size)
            }
            stale("ink") { s.annotations = mapOf(3 to listOf(Ink(listOf(Pt(0.1f, 0.1f, 1f)), Color.Black, 0.004f))) }
            stale("pages") { s.pdf!!.replacePages(s.pdf!!.pages.drop(1)) }
            stale("theme") { ThemeState.theme = if (ThemeState.light) AppTheme.NAVY else AppTheme.LIGHT }
            stale("zoom") { s.scale = 2f }
            stale("bookmark") { s.toggleBookmark(3) }
            stale("lock") { AppController.library.run { removeAll { it.id == "pic" }; add(entry("pic", locked = true)) } }
            stale("deleted") { AppController.library.removeAll { it.id == "pic" } }
        } finally {
            AppController.library.removeAll { it.id == "pic" }
            ThemeState.theme = AppTheme.NAVY
            TabPictures.clear()
        }
    }

    private fun pic(w: Int = 100, h: Int = 100) = Still(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).asImageBitmap(), 0f)

    private fun seven() = (1..7).map { open("s$it") }.also { l -> l.forEach { AppController.library.add(entry(it.id)); AppController.tabs.add(it) } }

    private fun cleanUp(all: List<DocSession>) {
        TabPictures.clear()
        AppController.library.removeAll { e -> all.any { it.id == e.id } }
        AppController.tabs.removeAll(all)
    }

    /** سبع نوتات: لكل منها صورة، والأحدث كاملة، والمجموع لا يتجاوز الحد في أي لحظة. */
    @Test fun sevenTabsKeepAPictureEachWithinTheLimit() {
        val max = TabPictures.maxBytes
        val all = seven()
        try {
            TabPictures.maxBytes = 4L * 100 * 100 * 4
            repeat(2) {
                all.forEach { s ->
                    TabPictures.put(s, pic(), TabPictures.sign(s))
                    assertTrue(TabPictures.bytes <= TabPictures.maxBytes)
                }
            }
            assertEquals(7, TabPictures.size)
            assertEquals(listOf(2, 2, 2, 2, 1, 1, 1), all.map { TabPictures.get(it)!!.shrink })
            // حد أضيق (جهاز بذاكرة صغيرة): أصغر، لا محذوفة
            TabPictures.maxBytes = 2L * 100 * 100 * 4
            all.forEach { TabPictures.put(it, pic(), TabPictures.sign(it)) }
            assertTrue(TabPictures.bytes <= TabPictures.maxBytes)
            assertEquals(7, TabPictures.size)
            assertEquals(1, TabPictures.get(all[6])!!.shrink)
            // صورة أكبر من الحد كله لا تبقى بحجمها
            TabPictures.maxBytes = 1000
            TabPictures.put(all[0], pic(), TabPictures.sign(all[0]))
            assertTrue(TabPictures.bytes <= 1000)
        } finally {
            TabPictures.maxBytes = max
            cleanUp(all)
        }
    }

    /** ضغطات سريعة على سبعة تبويبات: صورة كل منها تظهر، وتُبنى الأخيرة وحدها. */
    private fun rapid(pictures: Boolean) {
        val all = seven()
        try {
            var screen by mutableStateOf(Screen(all[0], null))
            val built = ArrayList<String>()
            var shown = ""
            rule.setContent {
                ScreenHost(screen, onShown = { shown = it.first!!.id }) { sc ->
                    val s = sc.first!!
                    DisposableEffect(s) { built.add(s.id); onDispose { } }
                    PageArea(s, s.shownPdf!!) {}
                }
            }
            until("first") { all[0].screenReady() && shown == "s1" }
            rule.mainClock.autoAdvance = false
            if (pictures) all.drop(1).forEach { TabPictures.put(it, pic(8, 8), TabPictures.sign(it)) }
            fun covered() = rule.onAllNodesWithTag("still").fetchSemanticsNodes().size == 1
            for (s in all.drop(1)) {
                rule.runOnUiThread { screen = Screen(s, null); Snapshot.sendApplyNotifications() }
                rule.mainClock.advanceTimeByFrame()
                if (pictures) assertTrue(covered())
                else until("quick ${s.id}") { covered() }
                repeat(8) { shadowOf(Looper.getMainLooper()).idle(); rule.mainClock.advanceTimeByFrame() }
                assertEquals(listOf("s1"), built)
                // كود رسم الغطاء نفسه
                rule.runOnUiThread { rule.activity.window.decorView.run { draw(android.graphics.Canvas(Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888))) } }
            }
            until("last") { shown == "s7" }
            assertEquals(listOf("s1", "s7"), built)
            until("uncovered") { !covered() }
        } finally {
            cleanUp(all)
        }
    }

    @Test fun rapidTapsBuildOnlyTheLastOne() = rapid(pictures = true)

    @Test fun withoutPicturesAQuickCopyShowsAndOnlyTheLastIsBuilt() = rapid(pictures = false)

    @Test fun lockedOrDeletedNotesHaveNoQuickCopy() {
        val s = open("quick")
        assertTrue(!QuickPages.allowed(s))
        AppController.library.add(entry("quick"))
        assertTrue(QuickPages.allowed(s))
        AppController.library.run { removeAll { it.id == "quick" }; add(entry("quick", locked = true)) }
        assertTrue(!QuickPages.allowed(s))
        AppController.library.removeAll { it.id == "quick" }
    }

    /** النسخة السريعة تضع الصفحات في أماكنها الحية نفسها: لا قفزة حين تتضح. */
    @Test fun quickPagesSitWhereTheLiveOnesWill() {
        val s = open("spots")
        rule.setContent { PageArea(s, s.pdf!!) {} }
        val d = rule.density.density
        for ((page, off, scale) in listOf(Triple(3, 0, 1f), Triple(5, 200, 1f), Triple(0, 0, 0.5f), Triple(19, 0, 1f), Triple(19, 0, 0.4f), Triple(7, 120, 2f))) {
            rule.runOnUiThread { s.scale = scale }
            rule.waitForIdle()
            AppController.scope.launch { s.listState.scrollToItem(page, off) }
            repeat(3) { shadowOf(Looper.getMainLooper()).idle(); rule.waitForIdle() }
            val v = s.pagesViewport
            // المطلوب قبل أن تعدّل القائمة موضعها في آخر المستند
            val spots = pageSpots(20, { 0.7f }, page, off, scale, s.panX, v.width, v.height, 12 * d, 14 * d, 12 * d)
            val live = s.listState.layoutInfo.visibleItemsInfo.map { it.index }.filter { s.pageWindowRects[it]!!.run { bottom > v.top && top < v.bottom } }
            assertTrue("$page $scale $live ${spots.map { it.index }}", spots.map { it.index } == live)
            for (sp in spots) if (sp.index in live) {
                val r = s.pageWindowRects[sp.index]!!.translate(-v.left, -v.top)
                assertEquals("$page/$scale left", r.left, sp.rect.left, 1.6f)
                assertEquals("$page/$scale top ${sp.index}", r.top, sp.rect.top, 3f)
                assertEquals(r.height, sp.rect.height, 1.6f)
            }
        }
    }

    @Test fun secondTapOnATabThatIsStillOpeningDoesNotOpenItsMenu() {
        val all = seven()
        try {
            val c = AppController
            c.activate("s2")
            val now = System.currentTimeMillis()
            assertTrue(!c.tabTapOpensMenu("s2", now + 5_000))
            c.shownTab = "s2"
            assertTrue(!c.tabTapOpensMenu("s2", now + 300))
            assertTrue(c.tabTapOpensMenu("s2", now + 1_500))
            assertTrue(!c.tabTapOpensMenu("s3", now + 1_500))
        } finally {
            AppController.shownTab = null
            cleanUp(all)
        }
    }

    /** الحفظ مرة واحدة بعد التوقف، وفورًا عند الخروج من التطبيق أو إغلاق تبويب. */
    @Test fun savingWaitsForTheLastTapButNotForLeaving() {
        val all = seven()
        val prefs = rule.activity.getSharedPreferences("switch_test", 0)
        AppController::class.java.getDeclaredField("prefs").run { isAccessible = true; set(AppController, prefs) }
        fun saved() = prefs.getString("active", null)
        try {
            prefs.edit().remove("active").apply()
            for (s in all) AppController.activate(s.id)
            assertNull(saved())
            AppController.flushSwitch()
            assertEquals("s7", saved())
            AppController.activate("s3")
            assertEquals("s7", saved())
            AppController.closeTab("s1")
            assertEquals("s3", saved())
            AppController.activate("s4")
            shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.SECONDS)
            assertEquals("s4", saved())
        } finally {
            cleanUp(all)
        }
    }

    private lateinit var repo: LibraryRepository
    private val sessions = ArrayList<DocSession>()

    @Before fun setUp() {
        repo = LibraryRepository(rule.activity.applicationContext)
        fun put(name: String, v: Any) = AppController::class.java.getDeclaredField(name).run { isAccessible = true; set(AppController, v) }
        put("appContext", rule.activity.applicationContext)
        put("repo", repo)
    }

    @After fun tearDown() { sessions.forEach { it.dispose() } }

    /** كل رسم ينتظر هذا إن وُجد. */
    @Volatile private var gate: CountDownLatch? = null
    private val closed = java.util.Collections.synchronizedSet(HashSet<String>())

    private inner class Fake(val name: String) : PageSource {
        override val pageCount = 20
        override fun ratio(index: Int) = 0.7f
        override fun render(index: Int, target: (Int, Int) -> Pair<Bitmap, Matrix?>): Bitmap {
            gate?.await(10, TimeUnit.SECONDS)
            return target(700, 1000).first
        }
        override fun close() { closed.add(name) }
    }

    private fun until(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!cond()) {
            assertTrue("timeout: $what", System.currentTimeMillis() < end)
            shadowOf(Looper.getMainLooper()).idle()
            rule.mainClock.advanceTimeByFrame()
            Thread.sleep(2)
        }
    }

    private fun open(id: String): DocSession {
        val f = repo.mainFile("$id.pdf").also { it.writeText("x") }
        val s = DocSession(DocEntry(id, id, DocType.PDF, "$id.pdf", 0, 20, 0L, 0L, false, 3))
        sessions.add(s)
        AppController.scope.launch { s.load(f, repo) { Fake(id) } }
        until("open $id") { s.pdf != null }
        return s
    }

    /** الإغلاق أثناء رسم صفحة بطيئة: يعود فورًا، ويُغلق الملف في الخلفية بعد انتهائها. */
    @Test fun closingDoesNotWaitForAPageBeingDrawn() {
        val s = open("slow")
        val pdf = s.pdf!!
        val g = CountDownLatch(1)
        gate = g
        var drawn: Bitmap? = null
        val t = thread { drawn = pdf.render(pdf.pages[15], 1111) }
        Thread.sleep(150)
        val a = System.nanoTime()
        s.dispose()
        val ms = (System.nanoTime() - a) / 1_000_000
        assertTrue("dispose took $ms ms", ms < 1_000)
        assertTrue("slow" !in closed)
        assertNull(s.pdf)
        assertNotNull(s.shownPdf)
        gate = null
        g.countDown()
        t.join(5_000)
        until("closed") { "slow" in closed }
        // ما رُسم بعد الإغلاق لا يبقى في الذاكرة
        assertNull(drawn)
        assertNull(pdf.cached(pdf.pages[15], 1111))
    }

    /** إغلاق المفتوحة: تبقى ظاهرة بصفحاتها حتى تجهز التالية، والمكتبة لا تظهر بينهما. */
    @Test fun closingANoteGoesStraightToTheNextOne() {
        val a = open("one")
        val b = open("two")
        var screen by mutableStateOf(Screen(a, null))
        val seen = ArrayList<String>()
        rule.setContent {
            ScreenHost(screen) { sc ->
                val s = sc.first
                DisposableEffect(s) {
                    seen.add("+" + (s?.id ?: "library"))
                    onDispose { seen.add("-" + (s?.id ?: "library")) }
                }
                if (s != null) PageArea(s, s.shownPdf!!) {}
            }
        }
        until("first sharp") { a.screenReady() }
        // القاعدة: موجودة في المكتبة وغير مقفلة
        AppController.library.add(DocEntry("one", "one", DocType.PDF, "one.pdf", 0, 20, 0L, 0L, false, 3))
        val g = CountDownLatch(1)
        gate = g
        rule.runOnUiThread {
            a.dispose()
            screen = Screen(b, null)
        }
        until("next composed") { "+two" in seen }
        repeat(10) { rule.mainClock.advanceTimeByFrame() }
        assertTrue("$seen", "-one" !in seen)
        gate = null
        g.countDown()
        until("switched") { "-one" in seen }
        assertTrue(b.screenReady())
        assertEquals(listOf("+one", "+two", "-one"), seen)
        AppController.library.removeAll { it.id == "one" }
    }
}
