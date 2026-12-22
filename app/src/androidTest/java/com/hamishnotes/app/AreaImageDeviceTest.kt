package com.hamishnotes.app

import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import android.provider.MediaStore
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.cos
import kotlin.math.sin

/** التحديد كصورة: إلى الملخص، ونسخ، وحفظ، بالأزرار نفسها على جهاز فعلي. */
@RunWith(AndroidJUnit4::class)
class AreaImageDeviceTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val c = AppController
    private val dir get() = File(DeviceFiles.reportDir(), "area").apply { mkdirs() }

    private fun shot(name: String) {
        rule.waitForIdle()
        SystemClock.sleep(1200)
        InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()?.let { b ->
            File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun both(name: String) {
        for (t in listOf(AppTheme.LIGHT, AppTheme.NAVY)) {
            rule.runOnUiThread { ThemeState.theme = t }
            shot("$name-${if (t == AppTheme.LIGHT) "light" else "dark"}")
        }
        rule.runOnUiThread { ThemeState.theme = AppTheme.LIGHT }
    }

    private var opened: String? = null

    /** لا يبقى المستند: تكفي الخطة المجانية لثلاثة، وقراءته في الخلفية تُبطئ قياس الاختبارات التالية. */
    @After
    fun remove() {
        rule.runOnUiThread {
            I18n.english = english
            ThemeState.theme = theme
            c.library.firstOrNull { it.id == opened }?.let { c.delete(it) }
        }
    }

    private val english = I18n.english
    private val theme = ThemeState.theme

    private fun open(n: String): DocSession {
        rule.runOnUiThread { c.skipLogin() }
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        assumeTrue(n in assets.list("reading").orEmpty())
        rule.waitUntil(20_000) { c.libraryLoaded }
        val f = File(DeviceFiles.target.cacheDir, n).also { f -> assets.open("reading/$n").use { i -> f.outputStream().use { i.copyTo(it) } } }
        val before = rule.runOnUiThread { c.library.map { it.id }.toSet() }
        rule.runOnUiThread { I18n.english = false; c.importDocuments(listOf(Uri.fromFile(f))) }
        rule.waitUntil(30_000) { c.library.any { it.id !in before } }
        val id = rule.runOnUiThread { c.library.first { it.id !in before }.id }
        opened = id
        rule.runOnUiThread { c.openDocument(id) }
        rule.waitUntil(30_000) { c.tabs.firstOrNull { it.id == id }?.status is SessionStatus.Ready }
        return rule.runOnUiThread { c.tabs.first { it.id == id } }.also { s -> rule.waitUntil(90_000) { s.ocr[0] != null } }
    }

    private val free = List(60) { i -> val a = i * Math.PI / 30; Pt((0.45 + 0.35 * cos(a)).toFloat(), (0.33 + 0.2 * sin(a) + 0.03 * sin(3 * a)).toFloat(), 0.5f) }
    private val box = listOf(Pt(0.08f, 0.12f, 0.5f), Pt(0.92f, 0.12f, 0.5f), Pt(0.92f, 0.55f, 0.5f), Pt(0.08f, 0.55f, 0.5f))

    private fun click(text: String) {
        rule.waitUntil(10_000) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        SystemClock.sleep(500)
        rule.onNodeWithText(text).performClick()
    }

    /** الصفحة مكبّرة: سحب سريع للأعلى، ثم سحب لليسار قبل أن تقف. */
    @Test
    fun leftDragWorksRightAfterAFastFlick() {
        val s = open("h_eng_en.pdf")
        rule.runOnUiThread { s.zoomHook!!.invoke(3f) }
        rule.waitForIdle()
        rule.runOnUiThread { s.panX = 0f }
        // اللمسات تُرسل بعد انتهاء كل كتلة، فالانزلاق يُقرأ بينهما والساعة متوقفة
        rule.mainClock.autoAdvance = false
        rule.onRoot().performTouchInput {
            down(Offset(width * 0.6f, height * 0.75f))
            repeat(5) { moveBy(Offset(0f, -height * 0.05f), 10) }
            up()
        }
        rule.mainClock.advanceTimeBy(48)
        val gliding = rule.runOnUiThread { s.listState.isScrollInProgress }
        rule.onRoot().performTouchInput {
            down(Offset(width * 0.7f, height * 0.5f))
            repeat(10) { moveBy(Offset(-width * 0.04f, 0f), 16) }
            up()
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        File(dir, "pan.txt").writeText("gliding=$gliding panX=${s.panX}")
        assertTrue("gliding", gliding)
        assertTrue("panX=${s.panX}", s.panX > 100f)
    }

    @Test
    fun printedSelectionGoesEverywhereAsImage() {
        val s = open("h_arrows_flow.pdf")
        val repo = c.repo
        // الشكل الحر إلى الملخص
        rule.runOnUiThread { s.lassoSelect(0, free, free = true) }
        assertNotNull(s.lassoArea)
        both("bar-free")
        val t0 = SystemClock.elapsedRealtime()
        click("كصورة إلى الملخصات")
        rule.waitUntil(20_000) { s.allMarks().any { it.image != null } }
        val ms = SystemClock.elapsedRealtime() - t0 - 500
        val m = s.allMarks().single()
        val f = repo.imageFile(s.id, m.image!!.file)
        val b = BitmapFactory.decodeFile(f.path)
        assertEquals("الزاوية خارج الشكل شفافة", 0, b.getPixel(1, 1) ushr 24)
        assertEquals("وسط الشكل ظاهر", 255, b.getPixel(b.width / 2, b.height / 2) ushr 24)

        // المستطيل
        rule.runOnUiThread { s.lassoSelect(0, box, free = false) }
        both("bar-rect")
        click("كصورة إلى الملخصات")
        rule.waitUntil(20_000) { s.allMarks().size == 2 }
        val f2 = repo.imageFile(s.id, s.allMarks().first { !it.image!!.free }.image!!.file)
        File(dir, "log.txt").writeText("add=${ms}ms free=${f.length() / 1024}KB rect=${f2.length() / 1024}KB ${b.width}x${b.height}\n")
        f.copyTo(File(dir, "free.webp"), true); f2.copyTo(File(dir, "rect.webp"), true)

        // نسخ: داخل البرنامج وخارجه
        rule.runOnUiThread { s.lassoSelect(0, free, free = true) }
        click("نسخ")
        rule.waitUntil(20_000) { PageClipboard.clip?.docId == s.id }
        val cm = DeviceFiles.target.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = rule.runOnUiThread { cm.primaryClip!! }
        assertEquals("image/png", clip.description.getMimeType(0))
        val out = DeviceFiles.target.contentResolver.openInputStream(clip.getItemAt(0).uri)!!.use { BitmapFactory.decodeStream(it) }
        assertEquals("خارج البرنامج الخلفية بيضاء", android.graphics.Color.WHITE, out.getPixel(1, 1))
        rule.runOnUiThread { s.pasteClip(0) }
        assertEquals(1, s.images[0]!!.size)
        shot("pasted")
        rule.runOnUiThread { s.undo() }

        // حفظ في الصور
        rule.runOnUiThread { s.lassoSelect(0, box, free = false) }
        click("حفظ")
        rule.waitUntil(20_000) { s.lassoArea == null }
        DeviceFiles.target.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Images.Media.SIZE), "${MediaStore.Images.Media.DISPLAY_NAME} LIKE 'MyNotes-%'", null, null)!!.use {
            assertTrue(it.moveToFirst()); assertTrue(it.getLong(0) > 1000)
        }

        // نص مع الصور في الدرج، وكما يُحفظ على القرص
        rule.runOnUiThread { s.selection = TextSelection(0, 0, s.ocr[0]!!.words.lastIndex); s.markSelection(Color(0xFFFFEB3B)); s.summaryOpen = true }
        both("drawer")
        val saved = rule.runOnUiThread { s.flushPersist(); repo.loadDocData(s.id).marks.values.flatten().filter { it.image != null } }
        assertEquals(s.allMarks().filter { it.image != null }.map { it.id to it.image }.toSet(), saved.map { it.id to it.image }.toSet())

        // حذف الصفحة: الصورة تبقى
        rule.runOnUiThread { s.summaryOpen = false; s.rearrangePages(listOf(0, 0)) }
        val images = rule.runOnUiThread { s.allMarks().count { it.image != null } }
        assertEquals(4, images)
        rule.runOnUiThread { s.rearrangePages(listOf(0)) }
        assertEquals(4, rule.runOnUiThread { s.allMarks().count { it.image != null } })
        assertEquals(2, rule.runOnUiThread { s.allMarks().count { it.image?.gone == true } })
    }

    @Test
    fun inkIsInsideTheImage() {
        val s = open("h_med_dense.pdf")
        rule.runOnUiThread {
            s.beginEdit()
            s.addInk(0, Ink(List(40) { Pt(0.2f + it * 0.012f, 0.3f + 0.02f * sin(it / 3f), 0.5f) }, Color(0xFFD50000), 0.006f, Tool.BALLPOINT))
            s.endEdit()
            s.lassoSelect(0, box, free = false)
        }
        assertEquals(1, s.lassoSel!!.strokes.size)
        both("bar-ink")
        click("كصورة ▾")
        rule.onNodeWithText("نسخ كصورة").assertExists()
        shot("menu-light")
        rule.runOnUiThread { ThemeState.theme = AppTheme.NAVY }
        shot("menu-dark")
        rule.runOnUiThread { ThemeState.theme = AppTheme.LIGHT }
        click("إلى الملخصات")
        rule.waitUntil(20_000) { s.allMarks().any { it.image != null } }
        assertEquals("ينتهي التحديد بعد الإضافة", null, s.lassoSel)
        val b = BitmapFactory.decodeFile(c.repo.imageFile(s.id, s.allMarks().first().image!!.file).path)
        val px = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        assertTrue("خط اليد داخل الصورة", px.count { android.graphics.Color.red(it) > 170 && android.graphics.Color.green(it) < 70 } > 300)
        rule.runOnUiThread { s.summaryOpen = true }
        both("drawer-ink")

        // ملخص فيه 60 صورة: يُفتح ويُحفظ PDF دون امتلاء الذاكرة
        rule.runOnUiThread {
            val m = s.allMarks().first()
            for (i in 1..60) {
                val name = AreaImage.SUMMARY + "t$i.webp"
                c.repo.imageFile(s.id, m.image!!.file).copyTo(c.repo.imageFile(s.id, name))
                s.addImageMark(m.copy(id = "t$i", image = m.image.copy(file = name)))
            }
        }
        rule.waitForIdle()
        val rt = Runtime.getRuntime()
        System.gc()
        val base = android.os.Debug.getNativeHeapAllocatedSize() + rt.totalMemory() - rt.freeMemory()
        val pdf = File(dir, "summary-60.pdf")
        val t0 = SystemClock.elapsedRealtime()
        val blocks = rule.runOnUiThread { Summary.view(s.allMarks(), true, s.summaryEdits) }
        val pages = Exporter.exportSummary(DeviceFiles.target, "ملخص", s.id, blocks, Uri.fromFile(pdf))
        val took = SystemClock.elapsedRealtime() - t0
        val after = android.os.Debug.getNativeHeapAllocatedSize() + rt.totalMemory() - rt.freeMemory()
        File(dir, "log-60.txt").writeText("pages=$pages ms=$took pdf=${pdf.length() / 1024}KB before=${base shr 20}MB after=${after shr 20}MB\n")
        assertEquals(61, blocks.count { it is SImage })
        assertTrue(pages > 10)
    }

    /** شكل «مرتّب» و«كما التُقط» في الدرج وفي PDF: عناوين ونقاط بمستويات وجدول وشارة. */
    @Test
    fun tidyLooksOrganised() {
        val s = open("h_med_dense.pdf")
        val v = RichText.VERBATIM
        val en = "# Heart Failure\n\n## Classification\n\nHeart failure is a clinical syndrome in which the heart\ncannot pump enough blood to meet the needs of the body.\n\n" +
            "Divided into two types:\n\n${v}1) Reduced ejection fraction\n\n$v  • Dilated ventricle\n\n$v  • Weak contraction\n\n${v}2) Preserved ejection fraction\n\n$v  • Stiff ventricle\n\n" +
            "Drug | Use\nDiuretics | • Relieve congestion • Daily weight\nBeta blockers | • Reduce mortality\n\nHY"
        val ar = "# فشل القلب\n\nالأعراض:\n\n$v• ضيق التنفس عند الجهد\n\n$v• تورم الكاحلين\n\n$v• التعب العام"
        rule.runOnUiThread {
            s.beginEdit()
            for ((k, t) in listOf(en, ar).withIndex())
                s.addImageMark(TextMark("tidy$k", 0, listOf(MarkRect(0.1f, 0.2f + k * 0.5f, 0.9f, 0.6f + k * 0.5f)), Color(0xFFFFEB3B), t, 1L + k))
            s.endEdit()
            if (!c.summaryTidy) c.toggleSummaryTidy()
            s.summaryOpen = true
        }
        SystemClock.sleep(5000) // تختفي رسالة الاستيراد
        both("tidy")
        rule.runOnUiThread { c.toggleSummaryTidy() }
        both("raw")
        rule.runOnUiThread { c.toggleSummaryTidy() }
        val blocks = rule.runOnUiThread { Summary.view(s.allMarks(), true, s.summaryEdits) }
        assertEquals(listOf("Heart Failure", "Classification", "فشل القلب"), blocks.filterIsInstance<SHeading>().map { it.text })
        assertTrue(Exporter.exportSummary(DeviceFiles.target, "ملخص", s.id, blocks, Uri.fromFile(File(dir, "tidy.pdf"))) > 0)
    }

    /** المصفوفات شبكة بين قوسين في الدرج وفي PDF، والعريضة لا تخرج عنهما. */
    @Test
    fun matricesShowAsGrids() {
        val s = open("h_med_dense.pdf")
        val v = RichText.VERBATIM
        val text = "# Matrices\n\nThe rotation matrix is\n\n${v}R = [cos θ, −sin θ; sin θ, cos θ]\n\nThe augmented matrix becomes\n\n" +
            "$v[1 2 3 | 10; 4 5 6 | 16; 7 8 9 | α] → [1, 2, 3 | 10; 0, −3, −6 | −24; 0, −6, −12 | α − 70]\n\n" +
            "$v[1 0 2 4 5 6 7 8 9 10 11 12 13 14; 0 1 3 4 5 6 7 8 9 10 11 12 13 14]\n\n${v}المصفوفة A = [1 0; 0 1]"
        rule.runOnUiThread {
            s.beginEdit()
            s.addImageMark(TextMark("m0", 0, listOf(MarkRect(0.1f, 0.2f, 0.9f, 0.6f)), Color(0xFFFFEB3B), text, 1L))
            s.endEdit()
            if (!c.summaryTidy) c.toggleSummaryTidy()
            s.summaryOpen = true
        }
        SystemClock.sleep(5000)
        rule.onNodeWithText("−sin θ", useUnmergedTree = true).assertExists()
        both("matrix")
        val blocks = rule.runOnUiThread { Summary.view(s.allMarks(), true, s.summaryEdits) }
        assertTrue("[1 2 3 | 10; 4 5 6 | 16; 7 8 9 | α]" in Summary.plainText("", blocks))
        assertTrue(Exporter.exportSummary(DeviceFiles.target, "ملخص", s.id, blocks, Uri.fromFile(File(dir, "matrix.pdf"))) > 0)
    }

    /** الخط المنقّط تحت الرقم المشكوك فيه: ضغطة تزيله، والتراجع يعيده، ويبقى زواله بعد الحفظ. */
    @Test
    fun oneTapClearsTheDoubtLine() {
        val s = open("h_med_dense.pdf")
        val d = RichText.DOUBT
        rule.runOnUiThread {
            s.beginEdit()
            s.addImageMark(TextMark("d0", 0, listOf(MarkRect(0.1f, 0.2f, 0.9f, 0.5f)), Color(0xFFFFEB3B), "# القيم الطبيعية\n\nالتحليل | المدى الطبيعي | القراءة\nالبوتاسيوم | 3.5 - 5.1 | ${d}4.1\nالصوديوم | 135 - 145 | 139", 1L))
            s.addImageMark(TextMark("d1", 0, listOf(MarkRect(0.1f, 0.6f, 0.9f, 0.7f)), Color(0xFFFFEB3B), "الجرعة ${d}81 ملغ يوميًا", 2L))
            s.endEdit()
            if (!c.summaryTidy) c.toggleSummaryTidy()
            s.summaryOpen = true
        }
        SystemClock.sleep(5000)
        both("doubt")
        fun left() = rule.runOnUiThread { s.allMarks().sumOf { m -> m.text.count { it == d } } }
        assertEquals(2, left())
        // الضغط على بقية الفقرة (بعيدًا عن الرقم) يفتح قائمتها ولا يزيل الخط
        rule.onNodeWithText("الجرعة 81 ملغ يوميًا", useUnmergedTree = true).performTouchInput { click(Offset(6f, centerY)) }
        rule.waitForIdle()
        assertEquals(2, left())
        rule.onNodeWithText("تعديل النص").assertExists()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        rule.waitForIdle()
        rule.onNodeWithText("4.1", useUnmergedTree = true).performTouchInput { click(center) }
        rule.waitForIdle()
        assertEquals(1, left())
        both("doubt-cleared")
        rule.runOnUiThread { s.undo() }
        assertEquals(2, left())
        rule.onNodeWithText("4.1", useUnmergedTree = true).performTouchInput { click(center) }
        rule.waitForIdle()
        SystemClock.sleep(2500)
        assertEquals(1, c.repo.loadDocData(s.id).marks.values.flatten().sumOf { m -> m.text.count { it == d } })
        val blocks = rule.runOnUiThread { Summary.view(s.allMarks(), true, s.summaryEdits) }
        assertTrue(d !in Summary.plainText("", blocks))
        assertTrue(Exporter.exportSummary(DeviceFiles.target, "ملخص", s.id, blocks, Uri.fromFile(File(dir, "doubt.pdf"))) > 0)
    }

    /** هايلايتر على أول الخيار ثم على آخره: سطر واحد في «مرتّب» وبينهما «…»، ولا شيء مما لم يُظلل. */
    @Test
    fun twoPartsOfOneLineGather() {
        val s = open("h_mcq.pdf")
        rule.waitUntil(120_000) { !s.richRunning && s.selected(TextSelection(0, 0, 1)).isNotEmpty() }
        val words = s.ocr[0]!!.words
        val at = words.indexOfFirst { it.text == "comparison" }
        val row = words.filter { it.line == words[at].line && kotlin.math.abs(it.l - words[at].l) < 0.35f }.sortedBy { it.l }
        val first = row.first { it.text == "Presence" }
        val last = row.first { it.text.startsWith("group") }
        fun mark(w: OcrWord) {
            val y = (w.t + w.b) / 2f
            rule.runOnUiThread { s.snapHighlight(0, listOf(Pt(w.l + 0.002f, y, 1f), Pt(w.r - 0.002f, y, 1f)), Color(0xFFFFEB3B), 0.02f) }
            rule.waitForIdle()
        }
        mark(last)
        mark(first)
        fun text(tidy: Boolean) = rule.runOnUiThread { Summary.view(s.allMarks(), tidy, s.summaryEdits).joinToString("\n") { b -> when (b) { is SPara -> b.text; is SHeading -> b.text; else -> "?" } } }
        rule.waitUntil(60_000) { rule.runOnUiThread { s.allMarks().size == 2 && s.allMarks().all { it.source != null } } }
        assertEquals("Presence … group", text(true).trimEnd('.'))
        assertTrue("…" !in text(false))
        rule.runOnUiThread {
            if (!c.summaryTidy) c.toggleSummaryTidy()
            s.summaryOpen = true
        }
        SystemClock.sleep(3000)
        both("partial")
    }
}
