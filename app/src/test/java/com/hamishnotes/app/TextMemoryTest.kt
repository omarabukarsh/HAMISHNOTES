package com.hamishnotes.app

import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Random

/** قراءة نص كتاب كبير لا تُبقي صفحاته وصوره في الذاكرة. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TextMemoryTest {
    @Before fun setUp() = PDFBoxResourceLoader.init(RuntimeEnvironment.getApplication())

    private fun book(pages: Int, imageBytes: Int): File {
        val f = File.createTempFile("book", ".pdf").also { it.deleteOnExit() }
        val rnd = Random(1)
        PDDocument().use { d ->
            repeat(pages) { p ->
                val page = PDPage().also { d.addPage(it) }
                val img = PDImageXObject(d, ByteArrayInputStream(ByteArray(imageBytes).also { rnd.nextBytes(it) }), COSName.DCT_DECODE, 100, 100, 8, PDDeviceRGB.INSTANCE)
                PDPageContentStream(d, page).use { c ->
                    c.drawImage(img, 50f, 50f, 100f, 100f)
                    c.beginText()
                    c.setFont(PDType1Font.HELVETICA, 9f)
                    c.newLineAtOffset(50f, 700f)
                    repeat(40) { l -> c.showText("page$p line$l alpha beta gamma delta epsilon zeta eta theta"); c.newLineAtOffset(0f, -11f) }
                    c.endText()
                }
            }
            d.save(f)
        }
        return f
    }

    private fun used(): Long {
        repeat(3) { System.gc(); Thread.sleep(40) }
        return Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }
    }

    /** نسخة PDFBox المعتادة تُبقي الملف كله في الذاكرة؛ هنا جزء صغير منه، ولا شيء بعد التفريغ. */
    @Test fun readingABigBookKeepsMemoryBounded() {
        val n = 200
        val f = book(n, 200_000)
        assertTrue(f.length() > 38_000_000)
        val layer = PdfTextLayer { f }
        val base = used()
        for (i in 0 until n) assertEquals("page$i", layer.words(PageRef("main", i, 0.7f)).first().text)
        val kept = used() - base
        assertTrue("kept=${kept / 1024}KB of ${f.length() / 1024}KB", kept < f.length() / 4)
        layer.release()
        val left = used() - base
        assertTrue("left=${left / 1024}KB", left < 3_000_000)
        // يُفتح من جديد عند الحاجة، ولا يُفتح بعد الإغلاق
        assertEquals("page7", layer.words(PageRef("main", 7, 0.7f)).first().text)
        layer.stop()
        assertTrue(layer.words(PageRef("main", 8, 0.7f)).isEmpty())
        layer.close()
    }
}
