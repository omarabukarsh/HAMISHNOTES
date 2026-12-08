package com.hamishnotes.app

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * لقطات حقيقية للمحرر على محاكي لوحي (للمراجعة التصميمية). لا تعمل إلا بالوسيط designShots=true،
 * فلا تدخل في اختبارات CI المعتادة.
 */
@RunWith(AndroidJUnit4::class)
class DesignScreenshotsTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun captureEditor() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("designShots") == "true")
        val c = AppController
        rule.waitUntil(30_000) { c.libraryLoaded }
        ui {
            c.skipLogin()
            Premium.activateTest()
            UiPrefs.changeTips(false)
            UiPrefs.changeDone(false)
            c.setTheme(AppTheme.LIGHT)
            c.setEnglish(false)
        }

        val files = listOf(
            lecture("Biochemistry - Glycolysis", "Glycolysis and its regulation"),
            lecture("Anatomy - Brachial plexus", "The brachial plexus"),
            lecture("Pharmacology - Beta-lactams", "Beta-lactam antibiotics")
        )
        ui { c.importDocuments(files.map { Uri.fromFile(it) }) }
        rule.waitUntil(60_000) { c.library.size >= 3 && c.importProgress == null }
        // ملف file:// يُستورد باسم عام، فنسمّيه؛ آخر مستورد في أول المكتبة
        val ids = ui {
            val got = c.library.take(3).reversed().map { it.id }
            got.zip(files).forEach { (id, f) -> c.rename(id, f.nameWithoutExtension) }
            got
        }
        ids.forEach { id ->
            ui { c.openDocument(id) }
            rule.waitUntil(60_000) { c.tabs.firstOrNull { it.id == id }?.status is SessionStatus.Ready }
        }
        val s = ui { c.activate(ids.last()); c.tabs.first { it.id == ids.last() } }
        ui {
            annotate(s)
            c.selectTool(Tool.BALLPOINT); c.setColor(Color(0xFF1565C0)); c.addPreset()
            c.selectTool(Tool.FOUNTAIN); c.setColor(Color(0xFF000000))
            c.penBarOpen = false
        }
        settle(5000)
        shot("01-editor")

        ui { c.penBarOpen = true }
        shot("02-pen-bar")

        rule.onNodeWithTag("penbar-FOUNTAIN").performTouchInput { click() }
        shot("03-pen-settings")
        back()

        ui { c.selectTool(Tool.HIGHLIGHTER) }
        rule.onNodeWithTag("penbar-HIGHLIGHTER").performTouchInput { click() }
        shot("04-highlighter-settings")
        back()

        ui { c.selectTool(Tool.FOUNTAIN); c.penBarOpen = false; s.pageMenuOpen = true }
        shot("05-page-panel")

        ui { s.pageMenuOpen = false; s.drawerOpen = true }
        settle(2500)
        shot("06-pages-drawer")

        ui { s.drawerOpen = false; s.searchOpen = true }
        shot("07-search")

        ui { s.closeSearch(); c.penBarOpen = true; c.setTheme(AppTheme.NAVY) }
        shot("08-dark-pen-bar")

        ui { c.setTheme(AppTheme.LIGHT); c.setEnglish(true) }
        shot("09-english-pen-bar")
        ui { c.setEnglish(false) }
    }

    private fun <T> ui(block: () -> T): T = rule.runOnUiThread(block)

    private fun settle(ms: Long = 1500) {
        rule.waitForIdle()
        Thread.sleep(ms)
        rule.waitForIdle()
    }

    private fun back() {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        settle(600)
    }

    private fun shot(name: String) {
        settle()
        val bmp = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
        val dir = File(DeviceFiles.reportDir(), "design").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** محاضرة من صفحتين بنص حقيقي (A4). */
    private fun lecture(name: String, title: String): File {
        val doc = PdfDocument()
        val head = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 24f; typeface = Typeface.DEFAULT_BOLD; color = 0xFF14213D.toInt() }
        val sub = Paint(head).apply { textSize = 14f }
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12f; color = 0xFF222222.toInt() }
        val line = Paint().apply { color = 0xFFBBBBBB.toInt(); strokeWidth = 0.8f }
        for (p in 1..2) {
            val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, p).create())
            val cv = page.canvas
            var y = 62f
            cv.drawText(title, 48f, y, head); y += 14f
            cv.drawLine(48f, y, 547f, y, line); y += 28f
            fun section(h: String, rows: List<String>) {
                cv.drawText(h, 48f, y, sub); y += 21f
                rows.forEach { cv.drawText("•  $it", 58f, y, body); y += 18f }
                y += 12f
            }
            section("Mechanism of action", listOf(
                "Bind penicillin-binding proteins (PBPs) in the bacterial cell wall.",
                "Block transpeptidation, the final cross-linking of peptidoglycan.",
                "Bactericidal; activity depends on time above the MIC."
            ))
            section("Classes", listOf(
                "Penicillins: penicillin G, amoxicillin, piperacillin.",
                "Cephalosporins: five generations with widening Gram-negative cover.",
                "Carbapenems: meropenem, imipenem (given with cilastatin).",
                "Monobactams: aztreonam, safe in most penicillin allergy."
            ))
            section("Resistance", listOf(
                "Beta-lactamase production, countered by clavulanate or tazobactam.",
                "Altered PBPs, for example PBP2a in MRSA.",
                "Reduced porin entry and active efflux."
            ))
            section("Adverse effects", listOf(
                "Hypersensitivity, from rash to anaphylaxis.",
                "Antibiotic-associated diarrhoea and C. difficile infection."
            ))
            cv.drawText("$p", 292f, 815f, body)
            doc.finishPage(page)
        }
        val f = File(DeviceFiles.target.cacheDir, "$name.pdf")
        f.outputStream().use { doc.writeTo(it) }
        doc.close()
        return f
    }

    /** تعليقات دراسية على الصفحة الأولى: تظليل، خط تحت سطر، دائرة حول مصطلح، سهم في الهامش. */
    private fun annotate(s: DocSession) {
        fun x(v: Float) = v / 595f
        fun stroke(pts: List<Pair<Float, Float>>, color: Long, width: Float, tool: Tool) =
            s.addInk(0, Ink(pts.map { Pt(x(it.first), x(it.second), 0.6f) }, Color(color), width, tool))
        fun seg(x0: Float, x1: Float, y: Float) = (0..30).map { i -> (x0 + (x1 - x0) * i / 30f) to (y + 0.6f * sin(i / 4f)) }
        stroke(seg(70f, 330f, 121f), 0xFFFFEB3B, 0.022f, Tool.HIGHLIGHTER)
        stroke(seg(70f, 250f, 214f), 0xFF69F0AE, 0.022f, Tool.HIGHLIGHTER)
        stroke(seg(70f, 372f, 142f), 0xFFC62828, 0.0025f, Tool.BALLPOINT)
        stroke((0..60).map { i ->
            val a = 2 * PI.toFloat() * i / 56f
            (112f + 44f * cos(a)) to (230f + 11f * sin(a))
        }, 0xFF1565C0, 0.0025f, Tool.FOUNTAIN)
        stroke(listOf(468f to 150f, 450f to 138f, 424f to 134f, 400f to 138f), 0xFF1565C0, 0.003f, Tool.FOUNTAIN)
        stroke(listOf(408f to 131f, 399f to 138f, 408f to 143f), 0xFF1565C0, 0.003f, Tool.FOUNTAIN)
    }
}
