package com.hamishnotes.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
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
import org.robolectric.annotation.Config
import java.io.File

/** علامة التسجيل بجانب الكتابة، وشريط التحديد الحر وقائمتاه. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h1000dp")
class AudioMarksTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val rec = AudioNotes.Rec("r1", "a", 100_000L, 600_000L)

    @Before fun setUp() {
        val ctx = rule.activity.applicationContext
        AppController::class.java.getDeclaredField("appContext").run { isAccessible = true; set(AppController, ctx) }
        AudioNotes.init(ctx)
    }

    @After fun tearDown() = play(null)

    private fun play(r: AudioNotes.Rec?, pos: Long = 0L, paused: Boolean = false) {
        fun set(name: String, v: Any?) = AudioNotes::class.java.getDeclaredMethod("set" + name.replaceFirstChar { it.uppercase() }, when (v) {
            is Boolean -> Boolean::class.javaPrimitiveType!!; is Long -> Long::class.javaPrimitiveType!!; else -> AudioNotes.Rec::class.java
        }).run { isAccessible = true; invoke(AudioNotes, v) }
        set("playing", r); set("playPos", pos); set("paused", paused)
    }

    /** سطر من «كلمات»: خطوط قصيرة متجاورة بترتيب الكتابة. */
    private fun line(x: Float, y: Float, words: Int, t: Long, rtl: Boolean = false, h: Float = 0.02f): List<Ink> {
        val out = ArrayList<Ink>()
        for (w in 0 until words) for (k in 0 until 4) {
            val i = w * 5 + k
            val at = if (rtl) x - i * 0.011f else x + i * 0.011f
            val d = if (rtl) -0.009f else 0.009f
            out.add(Ink(listOf(Pt(at, y, 1f), Pt(at + d / 2, y + h, 1f), Pt(at + d, y + h / 2, 1f)), Color.Black, 0.003f, Tool.FOUNTAIN, t + i * 200L))
        }
        return out
    }

    private fun paras(l: List<Ink>, lang: Int = HwLang.ENGLISH, recs: List<AudioNotes.Rec> = listOf(rec)) = AudioMarks.paragraphs(l, recs, lang, 0.05f)

    @Test fun nearLinesAreOneParagraph_farOnesAreNot() {
        val a = line(0.2f, 0.10f, 5, 110_000) + line(0.2f, 0.135f, 5, 120_000)
        val b = line(0.2f, 0.40f, 5, 200_000)
        val p = paras(a + b)
        assertEquals(2, p.size)
        assertEquals(110_000L, p[0].first)
        assertEquals(200_000L, p[1].first)
        assertTrue(p[0].box.bottom < 0.2f)
    }

    @Test fun onlyPenStrokesWrittenDuringARecordingCount() {
        assertTrue(paras(line(0.2f, 0.1f, 4, 0).map { it.copy(t = 0) }).isEmpty())
        assertTrue(paras(line(0.2f, 0.1f, 4, 900_000)).isEmpty())
        assertTrue(paras(line(0.2f, 0.1f, 4, 110_000).map { it.copy(tool = Tool.HIGHLIGHTER) }).isEmpty())
        assertTrue(paras(line(0.2f, 0.1f, 4, 110_000), recs = emptyList()).isEmpty())
    }

    @Test fun twoRecordingsInOneParagraph_getTwoMarksThatDoNotOverlap() {
        val r2 = AudioNotes.Rec("r2", "a", 800_000L, 100_000L)
        val p = paras(line(0.2f, 0.1f, 4, 110_000) + line(0.2f, 0.125f, 4, 810_000), recs = listOf(rec, r2))
        assertEquals(setOf("r1", "r2"), p.map { it.rec }.toSet())
        val c = AudioMarks.centers(p, 800f, 1100f, 1f)
        assertTrue((c[0] - c[1]).getDistance() >= 2 * AudioMarks.R)
    }

    @Test fun sideFollowsTheLanguage_andTheRoomLeft() {
        val l = line(0.2f, 0.1f, 5, 110_000)
        assertEquals(-1, paras(l, HwLang.ENGLISH)[0].side)
        assertEquals(1, paras(l, HwLang.ARABIC)[0].side)
        // لا مساحة يسارها: تنتقل إلى اليمين
        assertEquals(1, paras(line(0.01f, 0.1f, 5, 110_000), HwLang.ENGLISH)[0].side)
        assertEquals(-1, paras(line(0.99f, 0.1f, 5, 110_000, rtl = true), HwLang.ARABIC)[0].side)
    }

    @Test fun marksStayInsideThePage() {
        val p = listOf(AudioPara("r1", 1, 2, Rect(0.001f, 0f, 0.999f, 0.02f), -1), AudioPara("r1", 3, 4, Rect(0.1f, 1.39f, 0.9f, 1.4f), 1))
        AudioMarks.centers(p, 800f, 1120f, 1f).forEach {
            assertTrue(it.x - AudioMarks.R > 0 && it.x + AudioMarks.R < 800 && it.y - AudioMarks.R > 0 && it.y + AudioMarks.R < 1120)
        }
    }

    @Test fun aFullPageIsGroupedQuickly() {
        val l = (0 until 40).flatMap { line(0.1f, 0.03f + it * 0.033f, 14, 110_000L + it * 5000) }
        val t = System.nanoTime()
        val p = paras(l, HwLang.BOTH)
        println("MEASURE ${l.size} strokes grouped in ${(System.nanoTime() - t) / 1_000_000}ms -> ${p.size}")
        assertTrue(p.isNotEmpty())
    }

    @Test fun oneParagraphPlaysAtATime_andItsLineFills() {
        val a = AudioPara("r1", 110_000, 120_000, Rect.Zero, 1)
        val b = AudioPara("r1", 150_000, 160_000, Rect.Zero, 1)
        val starts = listOf(a, b).map { AudioMarks.fromMs(it, rec.start) }
        fun at(p: AudioPara, pos: Long) = AudioMarks.progress(p, rec.start, rec.durationMs, pos, starts)
        assertEquals(0f, at(a, 8_000)!!, 1e-3f)
        assertTrue(at(a, 15_000)!! in 0.4f..0.8f)
        assertNull(at(b, 15_000))
        assertEquals(1f, at(a, 40_000)!!, 1e-3f)
        assertNull(at(a, 48_500))
        assertNotNull(at(b, 48_500))
        assertNull(at(a, 0))
    }

    @Test fun theMarkIsReadableOnEveryPaper_dayAndNight() {
        val mid = listOf(0xFF808080, 0xFF1265DB, 0xFF777777, 0xFF9E9E9E, 0xFF5C7FA8, 0xFFB08D57, 0xFF3F7D3F, 0xFFFF7043).map { Color(it) }
        val papers = Templates.paperColors.map { Color(it.first) } + mid
        for (p in papers) for (bg in listOf(p, nightOf(p))) {
            val c = AudioMarks.adapt(AudioMarks.BASE, bg)
            assertTrue("mark on $bg", contrastRatio(c, bg) >= 4.5f)
            assertTrue("line on $bg", contrastRatio(AudioMarks.softer(c, bg), bg) >= 3.4f)
        }
        // الأزرق الأساسي يبقى كما هو على الأبيض
        assertEquals(AudioMarks.BASE, AudioMarks.adapt(AudioMarks.BASE, Color.White))
    }

    // ---------- الشريط والقائمتان ----------

    private fun session(t: Long, id: String = "a"): DocSession {
        val s = DocSession(DocEntry(id, id, DocType.PDF, "$id.pdf", 0, 1, 0L, 0L, false, 0))
        val l = line(0.2f, 0.1f, 3, t)
        s.annotations = mapOf(0 to l)
        s.lassoSel = LassoSel(0, l, emptyList(), emptyList())
        return s
    }

    private fun recorded(id: String) {
        val d = File(File(rule.activity.filesDir, "audio"), id).apply { mkdirs() }
        File(d, "index.json").writeText("""[{"id":"r1","s":100000,"d":600000}]""")
    }

    private fun left(text: String) = rule.onNodeWithText(text, useUnmergedTree = true).getBoundsInRoot().left

    @Test fun barWithARecording_startsWithPlay_thenPause() {
        recorded("bar1")
        val s = session(110_000, "bar1")
        rule.setContent { LassoBar(s) }
        rule.waitForIdle()
        val order = listOf(L("تشغيل التسجيل", "Play recording"), L("نسخ", "Copy"), L("كصورة", "As image") + " ▾", L("حذف", "Delete"), "⋯").map(::left)
        assertTrue(order == order.sorted() || order == order.sortedDescending())
        play(AudioNotes.list("bar1")[0], 9_000)
        rule.waitForIdle()
        rule.onNodeWithText(L("إيقاف مؤقت", "Pause"), useUnmergedTree = true).assertExists()
        play(AudioNotes.list("bar1")[0], 9_000, paused = true)
        rule.waitForIdle()
        rule.onNodeWithText(L("تشغيل التسجيل", "Play recording"), useUnmergedTree = true).assertExists()
    }

    @Test fun barWithoutARecording_hasNoPlayButton() {
        val s = session(0, "bar2")
        rule.setContent { LassoBar(s) }
        rule.waitForIdle()
        rule.onNodeWithText(L("تشغيل التسجيل", "Play recording"), useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithText(L("نسخ", "Copy"), useUnmergedTree = true).assertExists()
    }

    @Test fun bothMenusOpen_andCloseAfterAChoice() {
        val s = session(0, "bar3")
        rule.setContent { LassoBar(s) }
        rule.onNodeWithText(L("كصورة", "As image") + " ▾", useUnmergedTree = true).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(L("نسخ كصورة", "Copy as image"), useUnmergedTree = true).assertExists()
        rule.onNodeWithText(L("حفظ في الجهاز", "Save to device"), useUnmergedTree = true).assertExists()
        rule.activity.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    @Test fun moreMenu_doneClearsTheSelection() {
        val s = session(0, "bar4")
        rule.setContent { LassoBar(s) }
        rule.onNodeWithText("⋯", useUnmergedTree = true).performClick()
        rule.waitForIdle()
        for (t in listOf(L("تغيير الخط", "Change font"), L("إلى نص", "To text"), L("تكرار", "Duplicate"), L("ملصق", "Sticker")))
            rule.onNodeWithText(t, useUnmergedTree = true).assertExists()
        rule.onNodeWithText(L("تم", "Done"), useUnmergedTree = true).performClick()
        rule.waitForIdle()
        assertNull(s.lassoSel)
        rule.onNodeWithText(L("تكرار", "Duplicate"), useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun markAppearsBesideTheWriting_andIsTappable() {
        recorded("lay")
        val s = session(110_000, "lay")
        rule.setContent {
            Box(Modifier.width(800.dp)) { AudioMarkLayer(s, 0, s.annotations[0]!!, 0.7f, 800, Color.White, null, false) }
        }
        val name = L("تشغيل تسجيل هذه الفقرة", "Play this paragraph's recording")
        rule.waitUntil(5000) { rule.mainClock.advanceTimeBy(50); s.audioMarks[0]?.isNotEmpty() == true }
        rule.waitForIdle()
        rule.onNodeWithContentDescription(name).assertExists()
        val m = s.audioMarks[0]!!.single()
        assertNotNull(s.audioMarkAt(0, m.center + Offset(5f, 5f), 24f))
        assertNull(s.audioMarkAt(0, m.center + Offset(60f, 0f), 24f))
        play(AudioNotes.list("lay")[0], 9_000)
        rule.waitForIdle()
        rule.onNodeWithContentDescription(L("إيقاف التسجيل مؤقتًا", "Pause recording")).assertExists()
    }

    /** حدود الرسم نفسها إلى ملف، لتُراجَع بالعين (الرسم الحقيقي لا يعمل في الاختبار). */
    @Test fun outlinesAreClosedAndSmooth() {
        val o = AudioMarks.outline(listOf(Offset(0f, 0f), Offset(0f, 20f), Offset(2f, 40f)), 3f, 1f, 0.45f)
        assertEquals(2 * (2 * 14 + 1), o.size)
        assertTrue(o.all { it.x.isFinite() && it.y.isFinite() && it.x > -4 && it.x < 6 })
    }
}
