package com.hamishnotes.app

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** تظليل جزء من البند أو العنوان أو الجدول، والرقم المشكوك فيه. النصوص مصنوعة للاختبار. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class PartialMarkTest {
    private val yellow = Color(0xFFFFEB3B)
    private val words = ArrayList<OcrWord>()
    private val rich = ArrayList<RichWord>()

    /** سطر من الصفحة؛ يعيد فهارس كلماته. */
    private fun line(block: Int, y: Int, text: String, x: Float = 0.1f, row: Int = -1, doubt: String = ""): List<Int> {
        var l = x
        val rtl = Summary.rtl(text)
        val n = words.size
        val line = (words.lastOrNull()?.line ?: -1) + 1
        val ts = text.split(' ').let { if (rtl) it.reversed() else it }
        for ((c, t) in ts.withIndex()) {
            val r = l + 0.012f * t.length
            words.add(OcrWord(t, l, 0.05f * y, r, 0.05f * y + 0.02f, line))
            rich.add(RichWord(t, l, 0.05f * y, r, 0.05f * y + 0.02f, line, block, row, if (row >= 0) c else -1, doubt = t == doubt))
            l = r + if (row >= 0) 0.1f else 0.008f
        }
        val at = (n until words.size).toList()
        return if (rtl) at.reversed() else at
    }

    private fun page(vararg k: RichKind) = RichPage(rich, k.toList(), emptyList(), 1)

    private fun tidy(p: RichPage, vararg picks: List<Int>): List<SBlock> = Summary.build(marks(p, *picks), tidy = true)

    private fun marks(p: RichPage, vararg picks: List<Int>): List<TextMark> {
        var ms = emptyList<TextMark>()
        for ((k, i) in picks.withIndex()) ms = MarkMerge.add(
            ms, 0, words, i, yellow, k.toLong(), build = { RichText.build(p, words, it) },
            source = { RichText.buildWithSource(p, words, it).second }, reading = RichText.readingOrder(p, words)
        ) { "m$k" }!!.marks
        return MarkMerge.readingOrder(listOf(ms))
    }

    private fun List<SBlock>.show() = map { b -> when (b) { is SPara -> b.full; is SHeading -> "# " + b.text; is STable -> b.rows.toString(); else -> "?" } }

    @Test
    fun cutBulletStaysABulletAtItsLevel() {
        line(0, 1, "• Main causes of anemia")
        val sub = line(1, 2, "• Low iron intake in children", x = 0.2f)
        val p = page(RichKind.L, RichKind.L)
        assertEquals(listOf("    • iron intake"), tidy(p, sub.subList(2, 4)).show())
    }

    @Test
    fun partsOfOneBulletGatherWithADotsMark() {
        val a = line(0, 1, "• Aspirin blocks the enzyme for the whole life of platelets")
        val p = page(RichKind.L)
        val b = tidy(p, a.subList(8, 11), a.subList(0, 3))
        assertEquals(listOf("• Aspirin blocks … life of platelets"), b.show())
        assertEquals(2, b[0].marks.size)
        // «كما التُقط» بلا العلامة
        assertTrue(Summary.build(marks(p, a.subList(8, 11), a.subList(0, 3)), tidy = false).none { "…" in (it as SPara).text })
    }

    @Test
    fun touchingPartsJoinWithoutDots() {
        val a = line(0, 1, "• Aspirin blocks the enzyme for life")
        assertEquals(listOf("• Aspirin blocks the enzyme"), tidy(page(RichKind.L), a.subList(0, 3), a.subList(3, 5)).show())
    }

    @Test
    fun endOfOneBulletAndStartOfNextStaySeparate() {
        val a = line(0, 1, "• Heparin works in minutes")
        val b = line(1, 2, "• warfarin needs some days")
        assertEquals(listOf("• in minutes", "• warfarin needs"), tidy(page(RichKind.L, RichKind.L), a.takeLast(2) + b.take(3)).show())
    }

    @Test
    fun separateParagraphPiecesDoNotFuse() {
        val a = line(0, 1, "The heart pumps blood to the body and")
        val b = line(1, 3, "patients with failure need rest and care")
        assertEquals(listOf("pumps blood to", "with failure"), tidy(page(RichKind.P, RichKind.P), a.subList(2, 5), b.subList(1, 3)).show())
    }

    @Test
    fun aWordOfAHeadingIsNotAHeading() {
        val h = line(0, 1, "Treatment of chronic heart failure")
        line(1, 3, "Start with a low dose")
        val p = page(RichKind.H, RichKind.P)
        assertEquals(listOf("chronic"), tidy(p, h.subList(2, 3)).show())
        assertEquals(listOf("# Treatment of chronic heart failure"), tidy(p, h).show())
    }

    @Test
    fun oneCellIsPlainText() {
        line(0, 1, "Drug Dose", row = 0)
        val r = line(0, 2, "Aspirin 81mg", row = 1)
        val p = page(RichKind.T)
        assertEquals(listOf("81mg"), tidy(p, r.takeLast(1)).show())
        val t = tidy(p, r).single() as STable
        assertEquals(false, t.header)
    }

    @Test
    fun arabicPartsKeepReadingOrder() {
        val a = line(0, 1, "• يمنع الأسبرين تجمع الصفائح طوال عمرها في الدم")
        val b = tidy(page(RichKind.L), a.subList(6, 9), a.subList(1, 3))
        assertEquals(listOf("• يمنع الأسبرين … عمرها في الدم"), b.show())
    }

    @Test
    fun aBiggerHighlightKeepsTheTailOfTheOldOne() {
        val a = line(0, 1, "one two three four five six seven eight nine ten")
        val b = tidy(page(RichKind.P), a.subList(4, 10), a.subList(0, 8))
        assertEquals(listOf("one two three four five six seven eight nine ten"), b.show())
    }

    @Test
    fun doubtfulNumberIsMarkedOnceAndHiddenElsewhere() {
        val a = line(0, 1, "Normal level is 41 then 41 again", doubt = "41")
        val p = page(RichKind.P)
        val m = marks(p, a)
        for (mode in listOf(true, false)) {
            val b = Summary.build(m, mode).single() as SPara
            assertEquals("Normal level is 41 then 41 again", b.text)
            assertEquals(listOf("41", "41"), b.doubts.map { b.text.substring(it.at, it.at + it.len) })
            assertEquals(listOf(0, 1), b.doubts.map { it.n })
            assertEquals("Normal level is 41 then 41 again", Summary.plainText("", listOf(b)).trim())
        }
    }

    @Test
    fun doubtInsideATableCell() {
        line(0, 1, "Test Value", row = 0)
        line(0, 2, "Potassium 41", row = 1, doubt = "41")
        val t = tidy(page(RichKind.T), words.indices.toList()).single() as STable
        assertEquals(listOf(listOf("Test", "Value"), listOf("Potassium", "41")), t.rows)
        assertEquals(listOf(1 to 1), t.doubts.map { it.row to it.col })
    }

    @Test
    fun sourceAndDoubtSurviveSaving() {
        val s = MarkSource(77, listOf(MarkPart(3, 1, 4, 9, 'L', false), MarkPart(4, 0, 2, 3, 'P', true)))
        assertEquals(s, MarkSource.of(s.toInts()))
        line(0, 1, "level 41", doubt = "41")
        val p = page(RichKind.P)
        assertEquals(p, RichPage.fromJson(p.toJson()))
    }

    @Test
    fun runningFooterWithItsPageNumberIsHidden() {
        val ms = (0 until 5).map { n ->
            TextMark("m$n", n, listOf(MarkRect(0f, 0f, 1f, 1f)), yellow, "Fact number of page.\n\nIssue 3 – Page ${n + 7} of 20\n\nMore about topic ${"abcde"[n]}.", 1L,
                source = MarkSource(1, listOf(MarkPart(0, 0, 3, 4, 'P', false), MarkPart(1, 0, 6, 7, 'P', true), MarkPart(2, 0, 3, 4, 'P', false))))
        }
        assertTrue(Summary.build(ms, tidy = true).none { "Issue" in (it as SPara).text })
        assertEquals(5, Summary.build(ms, tidy = false).count { "Issue" in (it as SPara).text })
    }
}
