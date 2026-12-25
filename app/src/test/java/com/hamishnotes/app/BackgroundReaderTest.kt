package com.hamishnotes.app

import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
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
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** القراءة في الخلفية لا تزاحم المستخدم، ولا يضيع معها نص أو نتيجة بحث. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h1000dp")
class BackgroundReaderTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var repo: LibraryRepository
    private val sessions = ArrayList<DocSession>()
    private val drawn = java.util.Collections.synchronizedList(ArrayList<Pair<Int, Int>>())
    private var now = 1_000_000L

    private inner class Fake(override val pageCount: Int, val onRender: () -> Unit = {}) : PageSource {
        override fun ratio(index: Int) = 0.7f
        override fun render(index: Int, target: (Int, Int) -> Pair<Bitmap, Matrix?>): Bitmap {
            onRender()
            return target(700, 1000).first.also { drawn.add(index to it.width) }
        }
        override fun close() {}
    }

    @Before fun setUp() {
        PDFBoxResourceLoader.init(rule.activity.applicationContext)
        // حزم خط اليد لا تعمل في الاختبار: تُعد جاهزة، ولا كتابة هنا لتُقرأ
        HandwritingReader::class.java.getDeclaredField("ready").run { isAccessible = true; set(HandwritingReader, setOf(HandwritingReader.AR, HandwritingReader.EN)) }
        repo = LibraryRepository(rule.activity.applicationContext)
        fun put(name: String, v: Any) = AppController::class.java.getDeclaredField(name).run { isAccessible = true; set(AppController, v) }
        put("appContext", rule.activity.applicationContext)
        put("repo", repo)
        put("prefs", rule.activity.getSharedPreferences("reader_test", 0))
        BackgroundReader.clock = { now }
        BackgroundReader.charging = { false }
        AppController.lastInteractionAt = now
        AppController.lastInkAt = 0
    }

    @After fun tearDown() {
        HandwritingReader::class.java.getDeclaredField("ready").run { isAccessible = true; set(HandwritingReader, emptySet<String>()) }
        BackgroundReader.visible = false
        BackgroundReader.clock = System::currentTimeMillis
        AppController.activate(null); AppController.flushSwitch()
        AppController.lastInteractionAt = 0
        AppController.tabs.removeAll(sessions)
        AppController.library.removeAll { e -> sessions.any { it.id == e.id } }
        sessions.forEach { it.dispose() }
        pump(3)
    }

    /** يمر الوقت في المهلات وفي الساعة معًا. */
    private fun pump(steps: Int, ms: Long = 500) = repeat(steps) {
        now += ms
        shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)
        Thread.sleep(8)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun until(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 30_000
        while (!cond()) {
            assertTrue("timeout: $what", System.currentTimeMillis() < end)
            shadowOf(Looper.getMainLooper()).idleFor(20, TimeUnit.MILLISECONDS)
            Thread.sleep(2)
        }
    }

    private fun file(id: String): File = repo.mainFile("$id.pdf").also { if (!it.exists()) it.writeText("x") }

    /** ملف حقيقي النص (وصوره مصطنعة): في الصفحات [only] كلمة إضافية. */
    private fun book(id: String, pages: Int, only: Set<Int> = emptySet(), outline: Boolean = false) {
        PDDocument().use { d ->
            val ps = (0 until pages).map { p ->
                PDPage().also { page ->
                    d.addPage(page)
                    PDPageContentStream(d, page).use { c ->
                        c.beginText(); c.setFont(PDType1Font.HELVETICA, 12f); c.newLineAtOffset(50f, 700f)
                        c.showText("page$p alpha beta gamma" + if (p in only) " needle" else ""); c.endText()
                    }
                }
            }
            if (outline) {
                val o = PDDocumentOutline()
                d.documentCatalog.documentOutline = o
                o.addLast(PDOutlineItem().apply { title = "Chapter"; destination = PDPageFitDestination().apply { page = ps[2] } })
            }
            d.save(repo.mainFile("$id.pdf"))
        }
    }

    private fun open(id: String, pages: Int, last: Int = 0, onRender: () -> Unit = {}): DocSession {
        val e = DocEntry(id, id, DocType.PDF, "$id.pdf", 0, pages, 0L, 0L, false, last)
        val s = DocSession(e)
        sessions.add(s)
        val f = file(id)
        AppController.scope.launch { s.load(f, repo) { Fake(pages, onRender) } }
        until("ready $id") { s.status is SessionStatus.Ready }
        AppController.library.add(e)
        AppController.tabs.add(s)
        return s
    }

    private fun show(s: DocSession) {
        AppController.activate(s.id)
        rule.setContent { PageArea(s, s.shownPdf!!) {} }
        rule.waitForIdle()
        until("sharp") { rule.waitForIdle(); s.screenReady() }
        now += 100
        AppController.lastInteractionAt = now
    }

    private val fresh get() = (OcrEngine.versionOf(emptyList()) * 31 + 7) * 4 + PenPrefs.hwLang
    private fun save(id: String, pages: Iterable<Int>, word: (Int) -> String = { "p$it" }) =
        pages.forEach { repo.saveOcrPage(id, it, OcrPage(listOf(OcrWord(word(it), 0.1f, 0.1f, 0.2f, 0.12f, 0)), fresh)) }

    @Test fun onlyTheOpenPageAndItsNeighboursUntilTheAppIsLeftAlone() {
        book("near", 40)
        val s = open("near", 40, last = 10)
        show(s)
        BackgroundReader.visible = true
        pump(2)
        assertTrue("reads while the user is busy", s.ocr.isEmpty())
        // القارئ يلمس كل خمس ثوان
        repeat(8) { pump(10); AppController.lastInteractionAt = now }
        assertEquals(setOf(9, 10, 11), s.ocr.keys.toSet())
        pump(400)
        assertEquals(40, s.ocr.size)
        assertEquals(40, repo.ocrPages("near").size)
    }

    @Test fun chargingReadsTheRestSooner() {
        book("chg", 12)
        val s = open("chg", 12)
        show(s)
        BackgroundReader.charging = { true }
        BackgroundReader.visible = true
        repeat(12) { pump(9); AppController.lastInteractionAt = now }
        assertEquals(12, s.ocr.size)
    }

    @Test fun oneDocumentAtATime_theOpenOneFirst() {
        val all = (0..6).map { book("tab$it", 8); open("tab$it", 8) }
        show(all[3])
        BackgroundReader.visible = true
        val seen = ArrayList<String>()
        repeat(900) {
            pump(1)
            for (s in all) if (s.ocr.isNotEmpty() && s.id !in seen) {
                assertTrue("two at once", all.filter { it.id in seen }.all { it.ocr.size == 8 })
                seen.add(s.id)
            }
        }
        assertEquals("tab3", seen[0])
        assertEquals(7, seen.size)
        assertTrue(all.all { it.ocr.size == 8 })
    }

    @Test fun hiddenAppReadsNothing() {
        book("hid", 5)
        val s = open("hid", 5)
        show(s)
        BackgroundReader.visible = true
        BackgroundReader.visible = false
        pump(200)
        assertTrue(s.ocr.isEmpty())
    }

    @Test fun savedTextLoadsOnlyWhereItIsNeeded_andSearchLoadsTheRest() {
        save("lazy", 0 until 200)
        val s = open("lazy", 200, last = 100)
        show(s)
        BackgroundReader.visible = true
        pump(100)
        assertTrue("${s.ocr.size} pages in memory", s.ocr.size in 3..6)
        assertEquals("nothing is read again", 0, drawn.count { it.second >= 1800 })
        s.searchOpen = true
        s.runSearch("p150")
        until("hit") { s.hits.size == 1 }
        until("done") { !s.searching }
        assertEquals(150, s.hits[0].page)
        assertEquals(200, s.ocr.size)
    }

    /** النتائج المحفوظة فورًا، ثم نتائج ما لم يُقرأ، والنتيجة الحالية لا تتغير من تحته. */
    @Test fun searchAddsPagesAsTheyAreRead() {
        book("find", 30, only = setOf(5, 25))
        save("find", listOf(20)) { "needle" }
        val s = open("find", 30, last = 10)
        show(s)
        BackgroundReader.visible = true
        s.searchOpen = true
        s.runSearch("needle")
        until("first") { s.hits.isNotEmpty() }
        assertEquals(listOf(20), s.hits.map { it.page })
        assertTrue(s.searching)
        pump(200)
        until("all") { !s.searching }
        assertEquals(listOf(5, 20, 25), s.hits.map { it.page })
        assertEquals(20, s.hits[s.hitIndex].page)
        s.closeSearch()
        assertTrue(!s.searching && s.hits.isEmpty())
    }

    /** الحرف الأول وحده ينتظر 5 ثوانٍ، والثاني أو زر البحث يبدأ مباشرة. */
    @Test fun theFirstLetterWaits() {
        for (p in 0 until 30) repo.saveOcrPage("wait", p, OcrPage(listOf("needle", "nest").mapIndexed { i, x -> OcrWord(x, 0.1f + i * 0.2f, 0.1f, 0.2f + i * 0.2f, 0.12f, 0) }, fresh))
        val s = open("wait", 30)
        show(s)
        s.searchOpen = true
        fun later(ms: Long) = pump(10, ms / 10)
        s.typeSearch("n")
        later(4_000)
        assertTrue(s.searchWaiting && !s.searching && s.hits.isEmpty())
        later(1_500)
        until("after 5 s") { s.hits.size == 60 && !s.searching }
        // حرف ثانٍ: مباشرة، والانتظار يُلغى
        s.typeSearch("")
        assertTrue(s.hits.isEmpty() && !s.searchWaiting)
        s.typeSearch("n")
        s.typeSearch("nes")
        assertTrue(!s.searchWaiting)
        until("two") { s.hits.size == 30 && !s.searching }
        later(6_000)
        assertEquals("nes", s.searchQuery)
        assertEquals(30, s.hits.size)
        assertEquals(30, s.hitsByPage.size)
        // زر البحث: الآن
        s.typeSearch("n")
        assertTrue(s.searchWaiting && s.hits.isEmpty())
        s.stepHit(1)
        until("key") { s.hits.size == 60 && s.hitIndex == 0 }
        // إغلاق أثناء الانتظار أو البحث: لا نتيجة متأخرة
        s.typeSearch("ne")
        s.closeSearch()
        later(6_000)
        assertTrue(s.hits.isEmpty() && s.hitsByPage.isEmpty() && !s.searching && !s.searchWaiting)
    }

    @Test fun changingAPageBeforeTheTextIsLoadedLosesNone() {
        save("tpl", 0 until 50)
        val s = open("tpl", 50)
        s.insertPages(4, listOf(PageRef(Templates.src("lined", -1), 0, 0.7f)))
        until("disk") { repo.ocrPages("tpl").size == 50 && repo.loadOcrPage("tpl", 50) != null }
        assertEquals("p49", repo.loadOcrPage("tpl", 50)!!.words[0].text)
        s.setPageSrc(5, Templates.src("grid", -1))
        pump(5)
        until("disk again") { repo.ocrPages("tpl").size == 50 }
        assertEquals("p4", repo.loadOcrPage("tpl", 4)!!.words[0].text)
    }

    @Test fun outlineIsReadWhenAsked_andANewHeadingJoinsIt() {
        book("out", 6, outline = true)
        val s = open("out", 6)
        pump(20)
        assertTrue(s.outline.isEmpty())
        s.addOutlineEntry(4, "Mine")
        until("both") { s.outlineEntries().size == 2 }
        assertEquals(listOf("Chapter" to 2, "Mine" to 4), s.outlineEntries().map { it.title to it.page })
        assertNull(s.loadOutline())
    }

    /** ما يعمله المعالج في أول 10 ثوانٍ بعد فتح ملف كبير والمستخدم يقرأ: صفحات قُرئت، وأخرى رُسمت لتُقرأ. */
    private fun firstSeconds(tabs: Int, scanned: Boolean) {
        val all = (0 until tabs).map { val id = "m$tabs$scanned$it"; if (!scanned) book(id, 300); open(id, 300) }
        show(all[0])
        drawn.clear()
        BackgroundReader.visible = true
        repeat(4) { repeat(5) { pump(1); Thread.sleep(40) }; AppController.lastInteractionAt = now }
        val read = all.sumOf { it.ocr.size }
        val big = drawn.filter { it.second >= 1800 }.map { it.first }.distinct().size
        println("MEASURE tabs=$tabs scanned=$scanned read=$read rendered=$big")
        assertTrue(read <= 3 && big <= 3)
    }

    @Test fun measureOneTab() = firstSeconds(1, false)
    @Test fun measureSevenTabs() = firstSeconds(7, false)
    @Test fun measureOneScannedTab() = firstSeconds(1, true)
    @Test fun measureSevenScannedTabs() = firstSeconds(7, true)

    /** صفحة تظهر على الشاشة أثناء قراءة أخرى تنتظر جزءًا واحدًا لا الصورة كلها. */
    @Test fun visiblePageGoesBetweenTheBands() {
        val inside = CountDownLatch(1)
        val go = CountDownLatch(1)
        var first = true
        val doc = PdfDoc.open("band", file("band"), repo.partsDir("band"), null, 0, emptyMap()) {
            Fake(5) { if (first) { first = false; inside.countDown(); go.await(5, TimeUnit.SECONDS) } }
        }
        var got: Bitmap? = null
        val reader = thread { got = doc.renderForReading(doc.pages[1], 1800) { true } }
        inside.await(5, TimeUnit.SECONDS)
        val screen = thread { doc.render(doc.pages[2], 800) }
        Thread.sleep(150)
        go.countDown()
        screen.join(5000); reader.join(5000)
        assertEquals(listOf(1, 2, 1, 1), drawn.map { it.first })
        assertEquals(1800 to 2571, got!!.width to got!!.height)
        assertNull(doc.renderForReading(doc.pages[1], 1800) { false })
        doc.close()
    }

    @Test fun highlightOnAnUnreadPageShowsAtOnce_andSurvivesClosing() {
        book("hl", 5)
        val s = open("hl", 5)
        // خارج النص: يبقى هايلايتر حرًا
        s.snapHighlight(3, listOf(Pt(0.1f, 1.2f, 1f), Pt(0.5f, 1.2f, 1f)), Color.Yellow, 0.02f)
        assertEquals(1, s.waitingMarks[3]?.size)
        s.dispose()
        assertEquals(1, s.annotations[3]?.size)
        until("saved") { repo.loadDocData("hl").ink[3]?.size == 1 }
    }

    @Test fun lastPagePicture_onlyWhenUpToDate_andNeverForALockedNote() {
        val s = open("pic", 5, last = 2)
        show(s)
        val f = file("pic")
        assertNull(LastPage.load("pic", f, 2))
        LastPage.save(s)
        until("saved") { LastPage.load("pic", f, 2) != null }
        assertNull(LastPage.load("pic", f, 1))
        assertNotNull(LastPage.load("pic", f, 2))
        // تغيّرت الكتابة بعدها
        repo.annFile("pic").writeText("{}")
        assertNull(LastPage.load("pic", f, 2))
        LastPage.save(s)
        until("again") { LastPage.load("pic", f, 2) != null }
        val i = AppController.library.indexOfFirst { it.id == "pic" }
        LastPage.drop("pic")
        AppController.library[i] = AppController.library[i].copy(locked = true)
        LastPage.save(s)
        pump(30)
        assertNull(LastPage.load("pic", f, 2))
        s.openingPicture = PagePicture(2, Bitmap.createBitmap(4, 6, Bitmap.Config.ARGB_8888).asImageBitmap(), true)
        assertNull(s.openingPictureNow())
    }

    @Test fun openingPictureGivesWayToTheLivePage() {
        val s = open("swap", 5, last = 1)
        AppController.activate(s.id)
        s.openingPicture = PagePicture(1, Bitmap.createBitmap(40, 60, Bitmap.Config.ARGB_8888).asImageBitmap(), true)
        rule.setContent { PageArea(s, s.shownPdf!!) {}; OpeningCover(s) }
        until("live") { rule.waitForIdle(); s.openingPicture == null }
        assertTrue(s.screenReady())
    }
}
