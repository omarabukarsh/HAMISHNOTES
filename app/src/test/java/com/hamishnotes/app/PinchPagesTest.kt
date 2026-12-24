package com.hamishnotes.app

import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.Collections
import kotlin.math.abs
import kotlin.math.roundToInt

/** التصغير دون إفلات: الصفحات المجاورة تظهر في أماكنها من صورها المحفوظة، ولا يُرسم شيء قبل رفع الأصابع. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h1000dp")
class PinchPagesTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val vw = 1600f
    private val vh = 2300
    private val pad = 24
    private val gap = 28
    private val ratios = floatArrayOf(0.7f, 1.4f, 0.7f, 0.6f, 0.75f, 1.33f, 0.7f, 0.7f, 0.7f, 0.7f, 0.7f, 0.7f)
    private fun ratio(i: Int) = ratios[i % ratios.size]

    private fun shown(k: Float, ty: Float, first: Int, off: Int, sc: Float, n: Int = 40) =
        pagesUnderPinch(n, ::ratio, first, off, 0, (vw * sc).roundToInt(), vh, pad, gap, k, ty)

    // ---------- المواضع ----------

    @Test fun nothingToAddWhileZoomingIn() {
        assertTrue(shown(1.5f, -400f, 3, 100, 1f).isEmpty())
        assertTrue(shown(1f, 0f, 3, 100, 1f).isEmpty())
    }

    /** كل نقطة ظاهرة خارج القائمة مغطاة بصفحة، إلا الفواصل بين الصفحات. */
    @Test fun noHolesWhenZoomingOut() {
        for (sc in listOf(4f, 2.3f, 1f, 0.6f)) for (total in listOf(0.25f, 0.5f, 1f)) {
            val k = total / sc
            if (k >= 1f) continue
            val ty = (vh / 2f) * (1 - k)
            val first = 15
            val off = 300
            val list = shown(k, ty, first, off, sc)
            var hole = 0f
            var worst = 0f
            var y = -ty / k
            while (y < (vh - ty) / k) {
                if (y < 0f || y > vh) {
                    if (list.none { y >= it.top && y <= it.top + it.height }) { hole += 1f; worst = maxOf(worst, hole) } else hole = 0f
                } else hole = 0f
                y += 1f
            }
            assertTrue("sc=$sc k=$k hole=$worst", worst <= gap + 1)
        }
    }

    @Test fun pagesFollowEachOtherWithTheirOwnHeights() {
        val l = shown(0.2f, vh * 0.4f, 15, 300, 1f).sortedBy { it.index }
        assertTrue(l.size > 5)
        assertEquals(l.map { it.index }, l.map { it.index }.distinct())
        for (p in l) assertEquals((p.width / ratio(p.index)).roundToInt(), p.height)
        for ((a, b) in l.zipWithNext()) if (b.index == a.index + 1) assertEquals(a.top + a.height + gap, b.top)
        // أول صفحة ظاهرة في مكانها من القائمة
        l.firstOrNull { it.index == 15 }?.let { assertEquals(pad - 300, it.top) }
    }

    @Test fun edgesOfTheDocumentAddNothingBeyondIt() {
        assertTrue(shown(0.25f, 900f, 0, 0, 1f, n = 3).all { it.index in 0..2 })
        assertTrue(shown(0.25f, 900f, 0, 0, 1f, n = 0).isEmpty())
        assertTrue(shown(0.25f, 900f, 7, 0, 1f, n = 3).isEmpty())
    }

    /** بعد رفع الأصابع تبقى الصفحات حيث كانت: لا قفزة (يختلف فقط الهامش الذي لا يُصغَّر). */
    @Test fun pagesStayWhereTheyWereAfterLifting() {
        for (k in listOf(0.8f, 0.5f, 0.3f)) {
            val first = 15
            val off = 700
            val c = Offset(vw / 2f, vh / 2f)
            val ty = c.y * (1 - k) + 60f
            val src = Offset(c.x, (c.y - ty) / k)
            val z = zoomSpot(40, ::ratio, 1f, 0f, first, off, vw, pad.toFloat(), gap.toFloat(), k, src, c, 0.25f, 4f)
            val before = shown(k, ty, first, off, 1f)
            assertTrue(before.isNotEmpty())
            // مواضع الصفحات بعد التطبيق
            val pw = vw * z.scale - 2 * pad
            fun topAfter(i: Int): Float {
                var y = (pad - z.offset).toFloat()
                if (i >= z.page) for (j in z.page until i) y += pw / ratio(j) + gap
                else for (j in i until z.page) y -= pw / ratio(j) + gap
                return y
            }
            for (p in before) {
                val a = p.top * k + ty
                val b = topAfter(p.index)
                assertTrue("k=$k page=${p.index} $a -> $b", abs(a - b) < vh * 0.06f)
            }
        }
    }

    // ---------- الصور المحفوظة ----------

    /** عرض كل صفحة طُلب رسمها. */
    private val drawn = Collections.synchronizedList(ArrayList<Int>())

    private inner class Fake(override val pageCount: Int) : PageSource {
        override fun ratio(index: Int) = 0.7f
        override fun render(index: Int, target: (Int, Int) -> Pair<Bitmap, Matrix?>): Bitmap =
            target(700, 1000).first.also { drawn.add(it.width) }
        override fun close() {}
    }

    private lateinit var repo: LibraryRepository
    private var session: DocSession? = null

    @Before fun setUp() {
        repo = LibraryRepository(rule.activity.applicationContext)
        fun put(name: String, v: Any) = AppController::class.java.getDeclaredField(name).run { isAccessible = true; set(AppController, v) }
        put("appContext", rule.activity.applicationContext)
        put("repo", repo)
    }

    @After fun tearDown() { session?.dispose() }

    private fun until(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!cond()) {
            assertTrue("timeout: $what", System.currentTimeMillis() < end)
            shadowOf(Looper.getMainLooper()).idle()
            rule.mainClock.advanceTimeByFrame()
            Thread.sleep(2)
        }
    }

    private fun open(id: String): Pair<DocSession, PdfDoc> {
        val f = repo.mainFile("$id.pdf").also { it.writeText("x") }
        val s = DocSession(DocEntry(id, id, DocType.PDF, "$id.pdf", 0, 20, 0L, 0L, false, 8))
        session = s
        AppController.scope.launch { s.load(f, repo) { Fake(20) } }
        until("open") { s.pdf != null }
        return s to s.pdf!!
    }

    @Test fun bestCachedNeverDrawsAndPrefersTheNearestEnough() {
        val (_, pdf) = open("best")
        val ref = pdf.pages[3]
        drawn.clear()
        assertNull(pdf.bestCached(ref, 1600))
        val small = pdf.render(ref, PREVIEW_W)
        assertSame(small, pdf.bestCached(ref, 1600))
        val mid = pdf.render(ref, 1000)
        val big = pdf.render(ref, 2000)
        val n = drawn.size
        assertSame(big, pdf.bestCached(ref, 1600))
        assertSame(mid, pdf.bestCached(ref, 800))
        assertSame(small, pdf.bestCached(ref, 200))
        assertSame(big, pdf.bestCached(ref, 2400))
        assertNull(pdf.bestCached(null, 1600))
        assertEquals(n, drawn.size)
    }

    private fun line(y: Float, tool: Tool = Tool.BALLPOINT) = Ink(listOf(Pt(0.1f, y, 1f), Pt(0.4f, y + 0.1f, 1f)), Color.Black, 0.004f, tool)

    @Test fun savedLayersShowOnlyWhatIsOnThePageNow() {
        val (s, pdf) = open("layers")
        s.annotations = mapOf(4 to listOf(line(0.1f), line(0.3f)))
        fun get(page: Int = 4, night: Boolean = false) = PinchLayers.get(s.id, page, s.layersKey(pdf, page), night, whole = true)
        PinchLayers.put(s.id, 4, PinchLayers.render(s.id, s.layersKey(pdf, 4), 0.7f, false, whole = true))
        assertNotNull(get())
        assertNull(get(night = true))
        // مسح جزئي ثم مسح الكل
        s.annotations = mapOf(4 to s.annotations[4]!!.drop(1))
        assertNull(get())
        s.annotations = emptyMap()
        assertNull(get())
        assertTrue(!PinchLayers.has(s.layersKey(pdf, 4), whole = true))
    }

    /** ما في الفيديو: كتابة ثم تكبير ثم مسح ثم تصغير دون إفلات. */
    @Test fun erasedInkNeverComesBackAndInkIsNotRedrawnWhilePinching() {
        val (s, pdf) = open("erase")
        s.annotations = mapOf(8 to listOf(line(0.1f), line(0.9f), line(0.5f, Tool.HIGHLIGHTER)))
        rule.setContent { Box(Modifier.fillMaxSize().testTag("area")) { PageArea(s, pdf) {} } }
        fun bmp() = s.readyInk(8, false)?.let { it.first.bitmap to it.second.bitmap }
        until("ink") { bmp()?.let { it.first != null && it.second != null } == true }
        settle()
        val old = bmp()!!
        // خطوط الصفحة المفتوحة لا تُجهَّز مرة ثانية للقرصة
        assertEquals(0, PinchLayers.renders.get() - layersBefore)
        rule.runOnUiThread { s.zoomHook?.invoke(3f) }
        settle()
        // مسح جزئي: صورة جديدة هي نفسها ما تعرضه الصفحة
        rule.runOnUiThread { s.annotations = mapOf(8 to s.annotations[8]!!.filterIndexed { i, _ -> i != 1 }) }
        until("partial") { bmp()?.second?.let { it !== old.second } == true }
        settle()
        // مسح الكل
        rule.runOnUiThread { s.annotations = emptyMap() }
        settle()
        val n = inkRenders.get()
        val m = PinchLayers.renders.get()
        rule.mainClock.autoAdvance = false
        pinchOut()
        assertEquals("لا رسم للخطوط أثناء القرصة", n, inkRenders.get())
        assertEquals(m, PinchLayers.renders.get())
        assertEquals(null to null, bmp())
        assertNull(PinchLayers.get(s.id, 8, s.layersKey(pdf, 8), false, whole = true))
        assertNull(PinchLayers.get(s.id, 8, s.layersKey(pdf, 8), false, whole = false))
        rule.onNodeWithTag("area").performTouchInput { up(0); up(1) }
        rule.mainClock.autoAdvance = true
    }

    /** صفحة مكتوبة: القرصة تعرض صورة خطوطها نفسها كل مرة، بلا رسم. */
    @Test fun writtenPagePinchesWithItsOwnInkImage() {
        val (s, pdf) = open("written")
        s.annotations = mapOf(8 to List(300) { line(it / 400f) }, 9 to listOf(line(0.2f)))
        rule.setContent { Box(Modifier.fillMaxSize().testTag("area")) { PageArea(s, pdf) {} } }
        until("ink") { s.readyInk(8, false)?.second?.bitmap != null }
        settle()
        val b = s.readyInk(8, false)!!.second.bitmap
        val n = inkRenders.get()
        val m = PinchLayers.renders.get()
        rule.mainClock.autoAdvance = false
        repeat(3) {
            pinchOut()
            picture()
            assertSame(b, s.readyInk(8, false)!!.second.bitmap)
            assertEquals(n, inkRenders.get())
            assertEquals(m, PinchLayers.renders.get())
            rule.onNodeWithTag("area").performTouchInput {
                for (i in 19 downTo 0) {
                    updatePointerTo(0, Offset(400f, 200f + i * 11f))
                    updatePointerTo(1, Offset(400f, 800f - i * 11f))
                    move(16)
                }
                up(0); up(1)
            }
        }
        rule.mainClock.autoAdvance = true
    }

    private val layersBefore = PinchLayers.renders.get()

    /** وقت كافٍ لكل ما يعمل في الخلفية بعد السكون. */
    private fun settle() {
        repeat(80) {
            shadowOf(Looper.getMainLooper()).idle()
            rule.mainClock.advanceTimeBy(32)
            Thread.sleep(8)
        }
    }

    private fun pinchOut() {
        rule.onNodeWithTag("area").performTouchInput {
            down(0, Offset(400f, 200f))
            down(1, Offset(400f, 800f))
            for (i in 1..20) {
                updatePointerTo(0, Offset(400f, 200f + i * 11f))
                updatePointerTo(1, Offset(400f, 800f - i * 11f))
                move(16)
            }
        }
        rule.mainClock.advanceTimeBy(600)
        Thread.sleep(300)
        rule.mainClock.advanceTimeBy(600)
    }

    /** أوامر الرسم على الشاشة الآن. */
    private fun picture(): String {
        val b = Bitmap.createBitmap(800, 1000, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { rule.activity.window.decorView.draw(android.graphics.Canvas(b)) }
        return shadowOf(b).description
    }

    /** قرصة كاملة على مساحة الصفحات: لا رسم ولا تغيير في القائمة قبل الرفع، ثم الصفحات الجديدة بصورها فورًا. */
    @Test fun wholePinchDrawsNothingUntilLifted() {
        val (s, pdf) = open("whole")
        rule.setContent { Box(Modifier.fillMaxSize().testTag("area")) { PageArea(s, pdf) {} } }
        // ما حول الصفحة جُهّز وقت السكون
        until("previews") { (2..14).all { pdf.cached(pdf.pages[it], PREVIEW_W) != null } }
        rule.mainClock.advanceTimeBy(2_000)
        Thread.sleep(500)
        rule.waitForIdle()
        val scale0 = s.scale
        val n = drawn.size
        rule.mainClock.autoAdvance = false
        pinchOut()
        // المجاورات مرسومة في أماكنها متتابعة بلا فراغ غير الفاصل (صفحات القائمة نفسها تُرسم من الصفر)
        val at = Regex("""at \(12,(-?\d+)\) with height=(\d+)""").findAll(picture()).map { it.groupValues[1].toInt() to it.groupValues[2].toInt() }.sortedBy { it.first }.toList()
        assertTrue("$at", at.size >= 4 && at.first().first < 0 && at.last().first > 1000)
        for ((a, b) in at.zipWithNext()) assertEquals("$at", a.first + a.second + 14, b.first)
        assertEquals("المقياس لا يتغير قبل الرفع", scale0, s.scale, 0f)
        assertEquals("لا رسم قبل الرفع", n, drawn.size)
        rule.onNodeWithTag("area").performTouchInput { up(0); up(1) }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertTrue("${s.scale}", s.scale < scale0 * 0.5f)
        val vis = s.listState.layoutInfo.visibleItemsInfo
        assertTrue("${vis.size}", vis.size >= 3)
        // كل صفحة ظهرت لها صورة من أول لحظة
        for (v in vis) assertNotNull(pdf.bestCached(pdf.pages[v.index], 400))
    }
}
