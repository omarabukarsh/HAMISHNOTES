package com.hamishnotes.app

import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.math.hypot

/** القلم على الصفحة الحقيقية: الخطوط المتصلة، السهم، التكبير من الأركان، التدوير، والتراجع عن كل خطوة. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h1200dp")
class ShapeGestureTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private lateinit var s: DocSession

    private inner class Fake : PageSource {
        override val pageCount = 1
        override fun ratio(index: Int) = 0.8f
        override fun render(index: Int, target: (Int, Int) -> Pair<Bitmap, Matrix?>): Bitmap = target(700, 1000).first
        override fun close() {}
    }

    @Before fun setUp() {
        val repo = LibraryRepository(rule.activity.applicationContext)
        fun put(name: String, v: Any) = AppController::class.java.getDeclaredField(name).run { isAccessible = true; set(AppController, v) }
        put("appContext", rule.activity.applicationContext)
        put("repo", repo)
        val f = repo.mainFile("g.pdf").also { it.writeText("x") }
        s = DocSession(DocEntry("g", "g", DocType.PDF, "g.pdf", 0, 1, 0L, 0L, false, 0))
        AppController.scope.launch { s.load(f, repo) { Fake() } }
        val end = System.currentTimeMillis() + 20_000
        while (s.status !is SessionStatus.Ready) {
            assertTrue(System.currentTimeMillis() < end)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(2)
        }
        PenPrefs.shapeActive = true
        PenPrefs.changeArrowStart(ArrowHead.NONE)
        PenPrefs.changeArrowEnd(ArrowHead.NONE)
        rule.setContent { Box(Modifier.fillMaxSize()) { PageArea(s, s.pdf!!) {} } }
        settle()
    }

    @After fun tearDown() {
        PenPrefs.shapeActive = false
        PenPrefs.changeShapeKind(ShapeKind.LINE)
        PenPrefs.changeArrowEnd(ArrowHead.NONE)
        AppController.lassoActive = false
        s.dispose()
    }

    private fun settle() {
        repeat(4) {
            rule.waitForIdle()
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }

    /** يسحب القلم عبر نقاط بإحداثيات الصفحة. */
    private fun pen(vararg at: Pair<Float, Float>, holdAt: Int = -1, finger: Boolean = false, mid: () -> Unit = {}) {
        val r = s.pageWindowRects[0]!!
        val t0 = SystemClock.uptimeMillis()
        var n = 0
        fun send(action: Int, x: Float, y: Float) {
            val p = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = if (finger) MotionEvent.TOOL_TYPE_FINGER else MotionEvent.TOOL_TYPE_STYLUS })
            val c = arrayOf(MotionEvent.PointerCoords().apply { this.x = r.left + x * r.width; this.y = r.top + y * r.width; pressure = 0.5f; size = 1f })
            val e = MotionEvent.obtain(t0, t0 + 10L * n++, action, 1, p, c, 0, 0, 1f, 1f, 0, 0, if (finger) android.view.InputDevice.SOURCE_TOUCHSCREEN else android.view.InputDevice.SOURCE_STYLUS, 0)
            rule.runOnUiThread { rule.activity.window.decorView.dispatchTouchEvent(e) }
            rule.waitForIdle()
        }
        send(MotionEvent.ACTION_DOWN, at[0].first, at[0].second)
        for (i in 1 until at.size) {
            for (k in 1..5) {
                val a = at[i - 1]
                val b = at[i]
                send(MotionEvent.ACTION_MOVE, a.first + (b.first - a.first) * k / 5f, a.second + (b.second - a.second) * k / 5f)
            }
            if (i == holdAt) repeat(40) {
                Thread.sleep(40)
                rule.mainClock.advanceTimeBy(40)
                shadowOf(Looper.getMainLooper()).idle()
            }
        }
        draw()
        mid()
        send(MotionEvent.ACTION_UP, at.last().first, at.last().second)
        settle()
    }

    /** ينفّذ كود رسم الصفحة كله (زوايا، دوائر، إطار، قلم رصاص) على لوحة حقيقية. */
    private fun draw() = rule.runOnUiThread {
        val v = rule.activity.window.decorView
        v.draw(android.graphics.Canvas(Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)))
    }

    private val ink get() = s.annotations[0] ?: emptyList()
    private fun near(e: Float, a: Float, d: Float = 0.004f) = assertTrue("$e ~ $a", abs(e - a) < d)

    /** الملصق والصورة المحددان: التكبير من أي زاوية والمقابلة ثابتة، والتدوير من المقبض، وخطوة تراجع لكل سحبة. */
    @Test fun pictureResizesFromEveryCornerAndTurns() {
        PenPrefs.shapeActive = false
        val im = ImageItem("i", "x.png", 0, 0.35f, 0.45f, 0.3f, 1.5f)
        s.addImage(im); s.selectedImageId = "i"; settle()
        fun now() = s.images[0]!!.single { it.id == "i" }
        fun p(o: androidx.compose.ui.geometry.Offset) = o.x to o.y
        for (i in 0..3) {
            val from = ImageFrame.corner(im, i)
            pen(p(from), p(from + (from - im.center) * 0.4f), finger = true)
            assertTrue("$i ${now()}", now().w > im.w * 1.1f)
            near(0f, (ImageFrame.corner(im, (i + 2) % 4) - ImageFrame.corner(now(), (i + 2) % 4)).getDistance())
            s.undo(); assertEquals(im, now()); s.selectedImageId = "i"; settle()
        }
        val stem = with(rule.density) { ImageFrame.STEM.toPx() } / s.pageWindowRects[0]!!.width
        val k = ImageFrame.turnKnob(im, false, stem)
        pen(p(k), p(im.center + turned(k - im.center, 40f)), finger = true)
        near(40f, now().rot, 0.5f); near(0f, (now().center - im.center).getDistance())
        // المحفوظ يعود بدورانه، وغير المدوّر يُكتب كما كان
        val back = AppController.repo.parseDocData(AppController.repo.docDataJson(DocData(emptyMap(), s.images))).images.getValue(0).single()
        near(now().rot, back.rot, 0.01f)
        pen(p(im.center), p(im.center + androidx.compose.ui.geometry.Offset(0.1f, 0.05f)), finger = true)
        near(im.center.x + 0.1f, now().center.x, 0.02f); near(40f, now().rot, 0.5f)
    }

    @Test fun joinedLinesShareTheirEndAndAFreeEndMoves() {
        PenPrefs.changeShapeKind(ShapeKind.JOINT)
        pen(0.3f to 0.5f, 0.6f to 0.5f)
        assertEquals(1, ink.size)
        assertTrue(ink[0].joint && ink[0].shape)
        // يبدأ قرب نهاية الأول فيلتصق بها، وقرب 90 يقف عندها
        pen(0.602f to 0.503f, 0.605f to 0.3f)
        assertEquals(2, ink.size)
        assertEquals(ink[0].pts.last().x, ink[1].pts.first().x, 1e-5f)
        assertEquals(ink[0].pts.last().y, ink[1].pts.first().y, 1e-5f)
        assertEquals(listOf(90), Joints.angles(Joints.lines(ink)).map { it.degrees })
        // «إظهار الزوايا» مغلق في البداية، ويُحفظ، ويُرسم في الحالتين
        assertFalse(PenPrefs.showAngles)
        draw()
        PenPrefs.changeShowAngles(true)
        settle()
        draw()
        PenPrefs.changeShowAngles(false)
        // دائرة الطرف الحر للخط الأول
        val e = Joints.freeEnds(Joints.lines(ink)).first { it.ink === ink[0] }
        val r = s.pageWindowRects[0]!!
        val gap = 20 * rule.density.density / r.width
        pen(e.pt.x - gap to e.pt.y, e.pt.x - gap + 0.1f to e.pt.y - 0.2f)
        assertEquals(2, ink.size)
        near(0.4f, ink[0].pts.first().x)
        near(0.3f, ink[0].pts.first().y)
        assertTrue(Joints.angles(Joints.lines(ink)).single().degrees in 40..50)
        // كل خطوة تراجع واحدة
        s.undo()
        near(0.3f, ink[0].pts.first().x)
        s.undo(); assertEquals(1, ink.size)
        s.undo(); assertEquals(0, ink.size)
        s.redo(); s.redo(); s.redo()
        near(0.4f, ink[0].pts.first().x)
    }

    @Test fun plainLineNeverJoins() {
        PenPrefs.changeShapeKind(ShapeKind.JOINT)
        pen(0.3f to 0.5f, 0.6f to 0.5f)
        PenPrefs.changeShapeKind(ShapeKind.LINE)
        pen(0.605f to 0.505f, 0.6f to 0.7f)
        assertFalse(ink[1].joint)
        near(0.605f, ink[1].pts.first().x, 0.001f)
        assertTrue(Joints.angles(Joints.lines(ink)).isEmpty())
    }

    @Test fun rubbingErasesAndOneUndoBringsTheWritingBack() {
        PenPrefs.shapeActive = false
        AppController.selectTool(Tool.BALLPOINT)
        settle()
        pen(0.3f to 0.5f, 0.35f to 0.45f, 0.4f to 0.5f)
        pen(0.7f to 0.5f, 0.8f to 0.5f)
        assertEquals(2, ink.size)
        val before = ink
        val zig = Array(8) { (if (it % 2 == 0) 0.28f else 0.42f) to 0.455f + it * 0.006f }
        // قبل الرفع: الكتابة ما زالت محفوظة، وتُرسم باهتة دون خطأ
        pen(*zig, mid = { assertEquals(2, ink.size) })
        assertEquals(listOf(before[1]), ink)
        s.undo()
        assertEquals(before, ink)
        // مغلق: الخربشة رسم
        PenPrefs.changeRubErase(false)
        pen(*zig)
        assertEquals(3, ink.size)
        PenPrefs.changeRubErase(true)
        // قلم الرصاص لا يمسح
        AppController.selectTool(Tool.PENCIL)
        settle()
        pen(*zig)
        assertEquals(4, ink.size)
        AppController.selectTool(Tool.BALLPOINT)
        settle()
        // مكان فارغ: رسم
        pen(*Array(8) { (if (it % 2 == 0) 0.3f else 0.42f) to 0.8f + it * 0.006f })
        assertEquals(5, ink.size)
    }

    @Test fun arrowEndsAtThePenAndItsHeadTurns() {
        PenPrefs.changeShapeKind(ShapeKind.RECT)
        PenPrefs.changeShapeRounded(false)
        pen(0.6f to 0.4f, 0.8f to 0.6f)
        PenPrefs.changeShapeKind(ShapeKind.LINE)
        PenPrefs.changeArrowEnd(ArrowHead.values().first { it != ArrowHead.NONE })
        pen(0.2f to 0.5f, 0.59f to 0.55f)
        val tip = ink.last().pts[1]
        near(0.59f, tip.x)
        near(0.55f, tip.y)
        val (l, _, r) = ink.last().pts
        near(tip.y, (l.y + r.y) / 2f, 0.001f)
        // حتى داخل الشكل
        pen(0.2f to 0.5f, 0.65f to 0.5f)
        near(0.65f, ink.last().pts[1].x)
        // المنكسر والمنحني كذلك
        for (k in listOf(ShapeKind.ELBOW, ShapeKind.CURVE)) {
            PenPrefs.changeShapeKind(k)
            pen(0.2f to 0.5f, 0.7f to 0.62f)
            near(0.7f, ink.last().pts[1].x)
            near(0.62f, ink.last().pts[1].y)
            assertTrue("$k", ink.last().pts[0].y > 0.625f && ink.last().pts[2].y > 0.625f)
        }
        PenPrefs.changeShapeKind(ShapeKind.LINE)
        val n = ink.size
        // بعيدًا عن الشكل: كما رُسم
        pen(0.2f to 0.8f, 0.5f to 0.85f)
        near(0.5f, ink[n].pts.last().x)
        near(0.85f, ink[n].pts.last().y)
    }

    @Test fun anArrowEndMovesAndOneUndoRestoresIt() {
        PenPrefs.changeShapeKind(ShapeKind.RECT)
        pen(0.6f to 0.4f, 0.8f to 0.6f)
        PenPrefs.changeShapeKind(ShapeKind.LINE)
        PenPrefs.changeArrowEnd(ArrowHead.OPEN)
        pen(0.2f to 0.8f, 0.4f to 0.8f)
        assertEquals(3, ink.size)
        val before = ink
        val gap = 20 * rule.density.density / s.pageWindowRects[0]!!.width
        // نهاية السهم إلى الشكل: ينحني إليه، والبداية مكانها
        pen(0.4f + gap to 0.8f, 0.58f + gap to 0.5f)
        assertEquals(3, ink.size)
        val shaft = ink[1]
        assertEquals(15, shaft.pts.size)
        near(0.2f, shaft.pts.first().x)
        near(0.58f, ink[2].pts[1].x)
        near(ink[2].pts[1].y, (ink[2].pts[0].y + ink[2].pts[2].y) / 2f, 0.001f)
        s.undo()
        assertEquals(before, ink)
        settle()
        // البداية كذلك: بلا رأس، وتبقى النهاية
        pen(0.2f - gap to 0.8f, 0.3f - gap to 0.7f)
        assertEquals(3, ink.size)
        near(0.3f, ink[1].pts.first().x)
        near(0.7f, ink[1].pts.first().y)
        near(0.4f, ink[2].pts[1].x)
        // التتبع مغلق: مستقيم
        PenPrefs.changeArrowTrack(false)
        pen(0.3f to 0.3f, 0.58f to 0.5f)
        assertEquals(2, ink[3].pts.size)
        PenPrefs.changeArrowTrack(true)
    }

    @Test fun aLineJoinsAShapeAndStaysWhenItMoves() {
        PenPrefs.changeShapeKind(ShapeKind.RECT)
        pen(0.3f to 0.3f, 0.6f to 0.6f)
        PenPrefs.changeShapeKind(ShapeKind.JOINT)
        pen(0.304f to 0.303f, 0.5f to 0.596f)
        assertEquals(2, ink.size)
        val sides = ShapeSides.of(ink[0])!!
        assertEquals(sides.tips[0].x, ink[1].pts[0].x, 1e-5f)
        assertEquals(0.6f, ink[1].pts[1].y, 0.002f)
        assertEquals(4, Joints.angles(listOf(ink[1]), listOf(sides), only = ink[1]).size)
        PenPrefs.changeShowAngles(true)
        settle()
        draw()
        PenPrefs.changeShowAngles(false)
        // الخط مستقل: لا يُحذف مع الشكل
        val line = ink[1]
        s.replaceInks(0, listOf(ink[0]), emptyList())
        assertEquals(listOf(line), ink)
    }

    @Test fun everyCornerResizesAndTheKnobTurns() {
        PenPrefs.changeShapeKind(ShapeKind.RECT)
        PenPrefs.changeShapeRounded(false)
        pen(0.4f to 0.4f, 0.6f to 0.6f)
        PenPrefs.shapeActive = false
        AppController.lassoActive = true
        s.lassoSel = LassoSel(0, ink, emptyList(), emptyList())
        settle()
        for (i in 0..3) {
            val bb = s.lassoBounds()!!
            val c = frameCorner(bb, i)
            val o = frameCorner(bb, (i + 2) % 4)
            pen(c.x to c.y, c.x + (c.x - o.x) * 0.2f to c.y + (c.y - o.y) * 0.2f)
            val now = s.lassoBounds()!!
            val o2 = frameCorner(now, (i + 2) % 4)
            near(o.x, o2.x, 0.006f)
            near(o.y, o2.y, 0.006f)
            assertTrue("corner $i", now[2] - now[0] > (bb[2] - bb[0]) * 1.1f)
            s.undo()
            s.lassoSel = LassoSel(0, ink, emptyList(), emptyList())
            settle()
        }
        val bb = s.lassoBounds()!!
        val r = s.pageWindowRects[0]!!
        val k = rotateKnob(bb, ROTATE_GAP.value * rule.density.density / r.width, 0f, 1.2f)
        val reach = (bb[1] + bb[3]) / 2f - k.y
        val a = Math.toRadians(45.0)
        pen(k.x to k.y, k.x + reach * Math.sin(a).toFloat() to (bb[1] + bb[3]) / 2f - reach * Math.cos(a).toFloat())
        val top = ink[0].pts.minByOrNull { it.y }!!
        near(0.5f, top.x)
        near(0.5f - 0.1f * 1.4142f, top.y)
        val side = hypot(ink[0].pts[1].x - ink[0].pts[0].x, ink[0].pts[1].y - ink[0].pts[0].y)
        near(0.2f, side)
        s.undo()
        near(0.4f, ink[0].pts.minOf { it.y })
    }

    @Test fun holdMakesTheShapeThenMovingResizesIt() {
        PenPrefs.shapeActive = false
        PenPrefs.changeDrawAndHold(true)
        AppController.selectTool(Tool.BALLPOINT)
        settle()
        val loop = (0..24).map { val a = it / 24.0 * 2 * Math.PI; (0.5f + 0.1f * Math.cos(a).toFloat()) to (0.5f + 0.1f * Math.sin(a).toFloat()) }
        pen(*(loop + (0.7f to 0.5f)).toTypedArray(), holdAt = 24)
        assertEquals(1, ink.size)
        assertTrue(ink[0].shape)
        assertFalse(ink[0].joint)
        val w = ink[0].pts.maxOf { it.x } - ink[0].pts.minOf { it.x }
        // يبدأ التغيير من أول حركة واضحة (0.64) بلا قفزة: 0.2 × 0.2 / 0.14
        assertTrue("$w", w in 0.27f..0.42f)
        near(0.5f, (ink[0].pts.maxOf { it.x } + ink[0].pts.minOf { it.x }) / 2f, 0.01f)
        s.undo()
        assertEquals(0, ink.size)
    }

    @Test fun pencilDrawsLiveAndAfterLifting() {
        PenPrefs.shapeActive = false
        AppController.selectTool(Tool.PENCIL)
        settle()
        pen(0.2f to 0.2f, 0.5f to 0.4f, 0.8f to 0.2f)
        assertEquals(Tool.PENCIL, ink.single().tool)
        draw()
        // PDF: صورة شفافة في مكان الخط نفسه
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(rule.activity.applicationContext)
        com.tom_roush.pdfbox.pdmodel.PDDocument().use { doc ->
            val page = com.tom_roush.pdfbox.pdmodel.PDPage(com.tom_roush.pdfbox.pdmodel.common.PDRectangle(500f, 625f)).also { doc.addPage(it) }
            Exporter.drawOverlay(doc, page, Exporter.snapshotOf(s)!!, 0)
            val text = page.contents.use { it.readBytes().toString(Charsets.ISO_8859_1) }
            val m = text.lines().filter { it.trim().endsWith(" cm") }.map { l -> l.trim().split(" ").dropLast(1).map { it.toFloat() } }.first { it[0] > 10f }
            assertEquals(300f, m[0], 8f)
            assertEquals(100f, m[4], 5f)
            // أعلى الخط عند 0.2 من عرض الصفحة
            assertEquals(625f - 100f, m[5] + m[3], 5f)
        }
    }
}
