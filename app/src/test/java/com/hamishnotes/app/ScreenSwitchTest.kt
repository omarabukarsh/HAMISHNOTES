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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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

    // ---------- مستندات حقيقية ----------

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
