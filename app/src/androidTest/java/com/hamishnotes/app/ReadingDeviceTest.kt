package com.hamishnotes.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * القراءة العادية والمحسّنة على Android فعلي، على صفحات يولّدها .github/reading/gen.js وقت الاختبار
 * (لا تُحفظ في المستودع): الناتجان يُكتبان في التقارير ويقارنهما score.py بالنص الصحيح.
 */
@RunWith(AndroidJUnit4::class)
class ReadingDeviceTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val assets get() = InstrumentationRegistry.getInstrumentation().context.assets
    private fun names(ext: String) = assets.list("reading").orEmpty().filter { it.endsWith(ext) }.sorted()
    private fun tsv(ws: List<OcrWord>) = ws.joinToString("\n") { "${it.text}\t${it.l}\t${it.t}\t${it.r}\t${it.b}\t${it.line}" }

    private fun out(name: String, text: String) = File(File(DeviceFiles.reportDir(), "reading").apply { mkdirs() }, name).writeText(text)

    private fun compare(name: String, kind: String, img: Bitmap, typed: List<OcrWord>?): String = runBlocking {
        val t0 = System.nanoTime()
        val words = typed ?: OcrEngine.recognize(img)
        val t1 = System.nanoTime()
        val page = RichReader.read(DeviceFiles.target, img, img.height, words, typed != null, emptyList(), null)
        val t2 = System.nanoTime()
        out("$name.${if (typed != null) "typed" else "words"}.tsv", tsv(words))
        out("$name.$kind.old.txt", TextLayout.buildText(words, words.indices.toList()))
        out("$name.$kind.new.txt", page?.let { RichText.buildAll(it) } ?: "")
        "$name $kind old=${(t1 - t0) / 1_000_000} new=${(t2 - t1) / 1_000_000} ok=${page != null}"
    }

    @Test
    fun imagePages() {
        val list = names(".jpg")
        assumeTrue(list.isNotEmpty())
        val log = list.map { n ->
            val src = assets.open("reading/$n").use { BitmapFactory.decodeStream(it) }
            val img = Bitmap.createScaledBitmap(src, RichReader.WIDTH, src.height * RichReader.WIDTH / src.width, true)
            compare(n.removeSuffix(".jpg"), "image", img, null)
        }
        out("log-image.txt", log.joinToString("\n"))
        assertTrue(log.joinToString("\n"), log.all { it.endsWith("ok=true") })
    }

    @Test
    fun typedPages() {
        val list = names(".pdf")
        assumeTrue(list.isNotEmpty())
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(DeviceFiles.target)
        val log = list.map { n ->
            val f = pdf(n)
            val doc = PdfDoc.open("t-$n", f, File(DeviceFiles.target.cacheDir, "parts-$n"), null)
            val layer = PdfTextLayer { f }
            try {
                val ref = doc.pages[0]
                compare(n.removeSuffix(".pdf"), "typed", doc.renderFresh(ref, RichReader.WIDTH)!!, layer.words(ref))
            } finally {
                layer.close()
                doc.close()
            }
        }
        out("log-typed.txt", log.joinToString("\n"))
        assertTrue(log.joinToString("\n"), log.all { it.endsWith("ok=true") })
    }

    private fun pdf(n: String) = File(DeviceFiles.target.cacheDir, n).also { f -> assets.open("reading/$n").use { i -> f.outputStream().use { i.copyTo(it) } } }

    /** الملف يُقرأ كله عند إضافته دون فتحه، ثم يصل النص المحسّن إلى الملخص، وتُعاد قراءة ما تغيّر فقط. */
    @Test
    fun importedFileIsReadAndUsedInSummary() {
        assumeTrue("h_eng_en.pdf" in names(".pdf"))
        val c = AppController
        rule.waitUntil(20_000) { c.libraryLoaded }
        val before = rule.runOnUiThread { c.library.map { it.id }.toSet() }
        rule.runOnUiThread { c.importDocuments(listOf(Uri.fromFile(pdf("h_eng_en.pdf")))) }
        rule.waitUntil(30_000) { c.library.any { it.id !in before } }
        val entry = rule.runOnUiThread { c.library.first { it.id !in before } }
        val store = DeviceFiles.target.filesDir.walkTopDown().first { it.name == "ocr2" && it.isDirectory }
        fun saved() = File(store, entry.id).list().orEmpty().filter { it.endsWith(".json") }.toSet()
        rule.waitUntil(120_000) { saved().size == entry.pageCount }
        val first = saved()

        rule.runOnUiThread { c.openDocument(entry.id) }
        rule.waitUntil(30_000) { c.tabs.firstOrNull { it.id == entry.id }?.status is SessionStatus.Ready }
        val s = rule.runOnUiThread { c.tabs.first { it.id == entry.id } }
        rule.waitUntil(30_000) { s.ocr[0] != null }
        fun markAll() = rule.runOnUiThread {
            s.selection = TextSelection(0, 0, s.ocr[0]!!.words.lastIndex)
            s.markSelection(Color(0xFFFFEB3B))
        }
        fun summary() = rule.runOnUiThread { Summary.view(s.allMarks(), true, s.summaryEdits).joinToString("\n") { b -> when (b) { is SHeading -> "# " + b.text; is SPara -> b.text; is STable -> b.rows.joinToString("\n") { it.joinToString(" | ") }; is SImage -> "" } } }
        markAll()
        val ready = summary()
        out("e2e-ready.txt", ready)
        assertTrue(ready, "δ = (PL³)/(48EI)" in ready && "IPE 300 | 5380 | 42.2" in ready)
        assertEquals("الصفحة المحفوظة لا تُقرأ مرة أخرى", first, saved())

        // تمييز قبل أن تُقرأ الصفحة: يظهر فورًا ثم يُستبدل نصه
        rule.runOnUiThread { s.undo() }
        assertTrue(rule.runOnUiThread { s.allMarks().isEmpty() })
        rule.runOnUiThread { s.rereadAll() }
        rule.waitUntil(30_000) { s.ocr[0] != null }
        markAll()
        out("e2e-first.txt", summary())
        rule.waitUntil(60_000) { "δ = (PL³)/(48EI)" in summary() }
        rule.runOnUiThread { s.undo() }
        assertTrue(rule.runOnUiThread { s.allMarks().isEmpty() })

        // كتابة على الصفحة: بصمة جديدة فتُقرأ من جديد، والقديمة تُحذف
        rule.waitUntil(60_000) { saved().size == entry.pageCount && !s.richRunning }
        val old = saved()
        rule.runOnUiThread {
            s.beginEdit()
            s.addInk(0, Ink(List(20) { Pt(0.2f + it * 0.01f, 1.2f, 0.5f) }, Color.Black, 0.003f, Tool.BALLPOINT))
            s.endEdit()
        }
        rule.waitUntil(90_000) { saved().let { it.size == entry.pageCount && it != old } }
        rule.waitUntil(30_000) { !s.richRunning }
        out("e2e-inked.txt", rule.runOnUiThread { markAll(); summary() })
    }

    /** صفحة أسئلة بعمودين: التحديد في عمود لا يأخذ شيئًا من العمود المجاور، لا في النسخ ولا في الملخص. */
    @Test
    fun selectionFollowsTheColumn() {
        assumeTrue("h_mcq.pdf" in names(".pdf"))
        val c = AppController
        rule.waitUntil(20_000) { c.libraryLoaded }
        val before = rule.runOnUiThread { c.library.map { it.id }.toSet() }
        rule.runOnUiThread { c.importDocuments(listOf(Uri.fromFile(pdf("h_mcq.pdf")))) }
        rule.waitUntil(30_000) { c.library.any { it.id !in before } }
        val entry = rule.runOnUiThread { c.library.first { it.id !in before } }
        rule.runOnUiThread { c.openDocument(entry.id) }
        rule.waitUntil(30_000) { c.tabs.firstOrNull { it.id == entry.id }?.status is SessionStatus.Ready }
        val s = rule.runOnUiThread { c.tabs.first { it.id == entry.id } }
        rule.waitUntil(120_000) { s.ocr[0] != null && !s.richRunning && s.selected(TextSelection(0, 0, 1)).isNotEmpty() }
        val words = s.ocr[0]!!.words
        val from = words.indexOfFirst { it.text.startsWith("Q2") }
        val to = words.indexOfFirst { it.text.startsWith("hypothesis") && it.l < 0.5f }
        var copied = ""
        rule.waitUntil(60_000) {
            rule.runOnUiThread {
                s.selection = TextSelection(0, from, to)
                copied = s.selectionText()
            }
            "bias" !in copied
        }
        out("selection-copy.txt", copied)
        assertTrue(copied, listOf("Q2.", "Presence of a comparison group", "Formulate the hypothesis").all { it in copied } && "Q6" !in copied)
        rule.waitForIdle()
        android.os.SystemClock.sleep(1500)
        InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()?.let { b ->
            File(DeviceFiles.reportDir(), "reading/selection.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            // المظلَّل على الشاشة نفسها، لا النص وحده: في العمود الأيسر فقط
            val soft = b.copy(Bitmap.Config.ARGB_8888, false)
            fun tint(from: Float, to: Float) = (0 until soft.height step 2).sumOf { y ->
                ((soft.width * from).toInt() until (soft.width * to).toInt() step 2).count { x ->
                    val p = soft.getPixel(x, y)
                    android.graphics.Color.red(p) in 180..200 && android.graphics.Color.green(p) in 200..218 && android.graphics.Color.blue(p) >= 244
                }
            }
            val left = tint(0.1f, 0.45f)
            val right = tint(0.55f, 0.9f)
            assertTrue("مظلَّل يسارًا $left ويمينًا $right", left > 300 && right < left / 8)
        }
        rule.runOnUiThread {
            s.selection = TextSelection(0, from, to)
            s.markSelection(Color(0xFFFFEB3B))
        }
        val text = rule.runOnUiThread { Summary.view(s.allMarks(), true, s.summaryEdits).joinToString("\n") { b -> when (b) { is SHeading -> b.text; is SPara -> b.text; is STable -> "TABLE"; is SImage -> "" } } }
        out("selection-summary.txt", text)
        assertTrue(text, "Q2." in text && "Q6" !in text && "bias" !in text && "TABLE" !in text)
    }
}
