package com.hamishnotes.app

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.activity.ComponentActivity
import androidx.compose.runtime.MutableState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** مستندان جنبًا إلى جنب: شريط أدوات واحد، والكتابة بالأداة نفسها على الاثنين، والصورة تُنسخ من أحدهما إلى الآخر. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-mdpi")
class SplitBarTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val c = AppController
    private lateinit var a: DocSession
    private lateinit var b: DocSession

    private class Fake : PageSource {
        override val pageCount = 3
        override fun ratio(index: Int) = 0.707f
        override fun render(index: Int, target: (Int, Int) -> Pair<Bitmap, Matrix?>): Bitmap = target(707, 1000).first
        override fun close() {}
    }

    private fun state(name: String, v: Any?) {
        @Suppress("UNCHECKED_CAST")
        (AppController::class.java.getDeclaredField("$name\$delegate").apply { isAccessible = true }.get(AppController) as MutableState<Any?>).value = v
    }

    private fun until(ms: Long = 10_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!cond()) {
            assertTrue("timeout", System.currentTimeMillis() < end)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(2)
        }
    }

    private fun open(id: String): DocSession {
        val s = DocSession(DocEntry(id, id, DocType.PDF, "$id.pdf", 0, 3, 0L, 0L, false, 0))
        val f = c.repo.mainFile("$id.pdf").also { it.writeText("x") }
        c.scope.launch { s.load(f, c.repo) { Fake() } }
        until { s.status !is SessionStatus.Loading }
        return s
    }

    @Before fun setUp() {
        c.initialize(rule.activity.applicationContext)
        a = open("first"); b = open("second")
        c.tabs.clear(); c.tabs.addAll(listOf(a, b))
        state("activeId", a.id); state("splitId", b.id); state("splitFocus", null)
        c.selectTool(Tool.BALLPOINT)
        c.setToolVisible("focus", true)
        rule.setContent { SplitReaders(a, b) }
        rule.waitForIdle()
    }

    @After fun tearDown() {
        PenInput.chooseFingerWrites(false)
        TrayDrag.cancel(); TrayDrag.landing = null
        state("splitId", null); state("splitFocus", null); state("activeId", null)
        c.tabs.clear()
    }

    private fun at(s: DocSession, x: Float, y: Float): Offset = s.pageWindowRects[0]!!.let { Offset(it.left + x * it.width, it.top + y * it.width) }

    @Test fun oneToolbarAndOneUndoWindowOverBoth() {
        rule.onAllNodesWithContentDescription(L("وضع القراءة فقط", "Read-only mode")).assertCountEquals(1)
        assertTrue(a.pagesViewport.right < b.pagesViewport.left)
        assertEquals(a.pagesViewport.top, b.pagesViewport.top, 0.5f)
    }

    @Test fun sameToolWritesOnBothWithoutASwitchingTap_andTheTabStays() {
        PenInput.chooseFingerWrites(true)
        // ساعة الاختبار تبدأ من الصفر: لا قلم لمس الشاشة قريبًا
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(3))
        rule.waitForIdle()
        for (s in listOf(a, b)) {
            rule.onRoot().performTouchInput { down(at(s, 0.3f, 0.5f)); for (i in 1..12) moveBy(Offset(8f, if (i % 2 == 0) 6f else -3f)); up() }
            until { s.annotations[0]?.size == 1 }
            assertEquals(s.id, c.focusedId)
        }
        assertEquals(a.id, c.activeId)
        assertEquals(1, a.annotations[0]?.size)
    }

    private fun placeImage(): ImageItem {
        val f = c.repo.imageFile(a.id, "p.png").apply { parentFile!!.mkdirs(); writeText("png") }
        val im = ImageItem("im", f.name, 0, 0.3f, 0.3f, 0.4f, 1.5f, rot = 10f)
        rule.runOnIdle { a.addImage(im); a.undoStack.clear() }
        rule.waitForIdle()
        return im
    }

    @Test fun imageDraggedToTheOtherDocumentIsCopied_andTheOriginalStays() {
        val im = placeImage()
        rule.onRoot().performTouchInput {
            down(at(a, 0.5f, 0.43f)); val from = at(a, 0.5f, 0.43f); val to = at(b, 0.5f, 0.6f)
            for (i in 1..20) moveTo(from + (to - from) * (i / 20f)); up()
        }
        until { b.images[0]?.size == 1 }
        val copy = b.images[0]!![0]
        assertEquals(im.w, copy.w, 0f); assertEquals(im.rot, copy.rot, 0f)
        assertEquals(0.5f, copy.x + copy.w / 2f, 0.01f)
        assertEquals("png", c.repo.imageFile(b.id, copy.file).readText())
        assertEquals(listOf(im), a.images[0])
        assertTrue("no undo step in the source", a.undoStack.isEmpty())
        assertEquals(b.id, c.focusedId)
        assertNull(TrayDrag.payload)
    }

    @Test fun imageMovedInsideItsOwnDocumentStillMoves() {
        val im = placeImage()
        rule.onRoot().performTouchInput { down(at(a, 0.5f, 0.43f)); for (i in 1..10) moveBy(Offset(0f, 12f)); up() }
        rule.waitForIdle()
        assertTrue(a.images[0]!![0].y > im.y + 0.1f)
        assertEquals(1, a.undoStack.size)
        assertTrue(b.images[0].isNullOrEmpty())
    }

    @Test fun openTrayFollowsTheTouchedDocument() {
        rule.runOnIdle { a.trayMode = "photos"; c.focusSplit(b.id) }
        assertEquals("photos", b.trayMode); assertNull(a.trayMode)
        rule.runOnIdle { c.closeSplit() }
        assertEquals(a.id, c.focusedId)
        assertFalse(c.splitShown)
    }

    @Test fun barsKeepClearOfPanels() {
        val none = BarSides(0.dp, 0.dp)
        assertEquals(none, splitSides(none, none, 600.dp, 600.dp, 14.dp))
        // لوحة الملخصات في الأول وسط الشاشة: الأشرطة فوق الثاني
        assertEquals(BarSides(614.dp, 0.dp), splitSides(BarSides(0.dp, 432.dp), none, 600.dp, 600.dp, 14.dp))
        assertEquals(BarSides(0.dp, 614.dp), splitSides(none, BarSides(200.dp, 0.dp), 600.dp, 600.dp, 14.dp))
        // لا مكان: العرض كله
        assertEquals(none, splitSides(BarSides(0.dp, 432.dp), BarSides(200.dp, 0.dp), 600.dp, 600.dp, 14.dp))
    }
}
