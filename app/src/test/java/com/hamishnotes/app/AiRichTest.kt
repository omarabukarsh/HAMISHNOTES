package com.hamishnotes.app

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** ما يصل إلى الذكاء من القراءة المحسّنة. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AiRichTest {
    private val v = RichText.VERBATIM
    private val d = RichText.DOUBT
    private fun w(t: String, line: Int, block: Int, l: Float, row: Int = -1, col: Int = -1, h: Float = 0.02f) =
        RichWord(t, l, 0.05f * line, l + 0.1f, 0.05f * line + h, line, block, row, col)

    @Test
    fun hiddenMarksNeverReachTheModel() {
        val all = AiRich.lines("# Doses\n\n${v}• Adults:\n\n${v}  • Oral ${d}500 mg\n\n${v}A → B\n\nfirst\nwrapped ${RichText.HOLE}line\n${v}Second line")
        assertEquals(listOf("Doses", "• Adults:", "  • Oral 500 mg", "• A → B", "first wrapped … line", "Second line"), all)
        assertTrue(all.none { s -> s.any { it in '\u2060'..'\u2064' } })
    }

    @Test
    fun emptyCellKeepsItsColumn() {
        assertEquals(listOf("— | Dose", "A | 5mg", "B | —"), AiRich.lines(" | Dose\nA | 5mg\nB | "))
    }

    @Test
    fun arabicNegationSurvives() {
        assertEquals(listOf("• لا يُعطى للحامل"), AiRich.lines("${v}• لا يُعطى للحامل"))
    }

    @Test
    fun subItemsStayUnderTheirItem() {
        assertEquals("- Adults: Oral 500 mg; IV 1 g", AiStructure.fallback("• Adults:\n  • Oral 500 mg\n  • IV 1 g"))
        assertEquals("- One\n- Two", AiStructure.fallback("• One\n• Two"))
    }

    @Test
    fun tableHeaderComesFromTheTableItself() {
        val p = RichPage(
            listOf(w("Drug", 1, 0, 0f, 0, 0), w("Dose", 2, 0, 0.5f, 0, 1), w("A", 3, 0, 0f, 1, 0), w("5mg", 4, 0, 0.5f, 1, 1)),
            listOf(RichKind.T), emptyList(), 1
        )
        assertEquals(listOf("Drug", "Dose"), AiRich.header(p, listOf(MarkRect(0f, 0.14f, 1f, 0.24f))))
        assertEquals(emptyList<String>(), AiRich.header(p, listOf(MarkRect(0f, 0f, 1f, 0.24f))))
        assertNull(AiRich.header(p, listOf(MarkRect(0f, 0.8f, 1f, 0.9f))))
    }

    @Test
    fun headLevels() {
        val p = RichPage(
            listOf(w("Penicillins", 0, 0, 0f, h = 0.04f), w("Uses", 2, 1, 0f), w("text", 3, 2, 0f), w("body", 3, 2, 0.2f)),
            listOf(RichKind.H, RichKind.H, RichKind.P), emptyList(), 1
        )
        assertEquals(listOf("Penicillins" to 1, "Uses" to 2), AiRich.heads(p).map { it.text to it.level })
    }

    @Test
    fun unsureNumberIsFoundInTheAiSummaryLineOnly() {
        val m = TextMark("a", 0, listOf(MarkRect(0f, 0f, 1f, 1f)), Color.Yellow, "${v}• Oral amoxicillin dose ${d}500 mg daily", createdAt = 0L)
        val u = AiRich.unsure(listOf(m))
        assertEquals("500", u.single().token)
        val good = "Amoxicillin oral dose: 500 mg"
        assertEquals(listOf(good.indexOf("500") until good.indexOf("500") + 3), AiRich.unsureIn(good, good, u))
        assertTrue(AiRich.unsureIn("Paris has 500 bridges", "Paris has 500 bridges", u).isEmpty())
        assertTrue(AiRich.unsureIn("Amoxicillin oral dose 1500 mg", "Amoxicillin oral dose 1500 mg", u).isEmpty())
    }

    @Test
    fun columnTextTakesTheHeadingOfItsOwnColumn() {
        // عمودان: «Treatment» في اليمين أعلى من نص «Diagnosis» في اليسار، لكنه بعده في ترتيب القراءة
        val treatment = AiStructure.Heading(0, 0.10f, "Treatment", 2, block = 3)
        val diagnosis = AiStructure.Heading(0, 0.30f, "Diagnosis", 2, block = 1)
        assertEquals(listOf(diagnosis), listOf(diagnosis, treatment).filter { AiStructure.isAbove(it, 2, 0.35f) })
        assertEquals(2, listOf(diagnosis, treatment).count { AiStructure.isAbove(it, null, 0.35f) })
    }

    @Test
    fun wholePageHighlightIsSplitAtItsHeadings() {
        val s = AiRich.segments("intro\n\n# Heart Failure\n\nA syndrome.\n\n## Treatment:\n\n${v}• Diuretics\n\n${v}  • Oral")
        assertEquals(listOf(null, "Heart Failure", "Treatment"), s.map { it.first })
        assertEquals("${v}• Diuretics\n\n${v}  • Oral", s[2].second)
        assertEquals(listOf("• Diuretics", "  • Oral"), AiRich.lines(s[2].second))
    }
}
