package com.hamishnotes.app

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** نص الملخص من القراءة المحسّنة، وظهوره كما هو في الملخص. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class RichTextTest {
    private var x = 0f
    private fun w(t: String, line: Int, block: Int, row: Int = -1, col: Int = -1, l: Float = -1f, formula: Boolean = false): RichWord {
        if (l >= 0f) x = l
        val a = x
        x += 0.02f * t.length + 0.01f
        return RichWord(t, a, 0.05f * line, a + 0.02f * t.length, 0.05f * line + 0.03f, line, block, row, col, formula)
    }

    private fun mark(id: String, text: String) = TextMark(id = id, page = 0, rects = listOf(MarkRect(0f, 0f, 1f, 1f)), color = Color.Yellow, text = text, createdAt = 0L)

    @Test
    fun chainIsBuiltFromLinks() {
        val p = RichPage(listOf(w("Liver", 0, 0, l = 0f), w("Heart", 1, 1, l = 0f), w("Lungs", 2, 2, l = 0f)), listOf(RichKind.P, RichKind.P, RichKind.P), listOf(RichLink(listOf(1), listOf(2)), RichLink(listOf(0), listOf(1))), 1)
        assertEquals("${RichText.VERBATIM}Liver → Heart → Lungs", RichText.buildAll(p))
    }

    @Test
    fun arabicArrowPointsToTheNextWord() {
        val p = RichPage(listOf(w("تشخيص", 0, 0, l = 0f), w("علاج", 1, 1, l = 0f)), listOf(RichKind.P, RichKind.P), listOf(RichLink(listOf(0), listOf(1))), 1)
        assertEquals("${RichText.VERBATIM}تشخيص ← علاج", RichText.buildAll(p))
    }

    @Test
    fun tableAndHeadingFormat() {
        val p = RichPage(
            listOf(w("Doses", 0, 0, l = 0f), w("Drug", 1, 1, 0, 0, l = 0f), w("Dose", 2, 1, 0, 1, l = 0.5f), w("A", 3, 1, 1, 0, l = 0f), w("5mg", 4, 1, 1, 1, l = 0.5f)),
            listOf(RichKind.H, RichKind.T), emptyList(), 1
        )
        assertEquals("# Doses\n\nDrug | Dose\nA | 5mg", RichText.buildAll(p))
    }

    @Test
    fun selectionStaysInsideItsColumn() {
        // القراءة العادية تخلط العمودين سطرًا بسطر؛ Q2 في اليسار و Q6 في اليمين (أعلى قليلًا)
        fun o(t: String, x: Float, y: Float, line: Int) = OcrWord(t, x, y, x + 0.1f, y + 0.02f, line)
        val base = listOf(
            o("Q6", 0.52f, 0.29f, 0), o("Q2", 0.05f, 0.30f, 1), o("a6", 0.52f, 0.32f, 2), o("a2", 0.05f, 0.33f, 3),
            o("b6", 0.52f, 0.35f, 4), o("b2", 0.05f, 0.36f, 5)
        )
        val rich = RichPage(base.mapIndexed { i, w -> RichWord(w.text, w.l, w.t, w.r, w.b, i, if (w.l < 0.5f) 0 else 1) }, listOf(RichKind.P, RichKind.P), emptyList(), 1)
        val order = RichText.columnOrder(rich, base)!!
        assertEquals(listOf("Q2", "a2", "b2", "Q6", "a6", "b6"), order.map { base[it].text })
    }

    @Test
    fun singleColumnAndTablesKeepTheirOrder() {
        fun o(t: String, x: Float, y: Float) = OcrWord(t, x, y, x + 0.1f, y + 0.02f, 0)
        val base = listOf(o("A", 0f, 0f), o("B", 0.5f, 0f), o("C", 0f, 0.1f), o("D", 0.5f, 0.1f))
        val table = RichPage(base.mapIndexed { i, w -> RichWord(w.text, w.l, w.t, w.r, w.b, i, 0, i / 2, i % 2) }, listOf(RichKind.T), emptyList(), 1)
        assertNull(RichText.columnOrder(table, base))
    }

    @Test
    fun jsonRoundTrip() {
        val p = RichPage(listOf(w("E = mc²", 0, 0, l = 0.1f, formula = true), w("نص", 1, 1, 2, 3, l = 0f)), listOf(RichKind.F, RichKind.T), listOf(RichLink(listOf(0), listOf(1), true)), 1)
        assertEquals(p, RichPage.fromJson(p.toJson()))
    }

    @Test
    fun summaryKeepsExactPartsUntouched() {
        val v = RichText.VERBATIM
        val m = mark("a", "The energy is given by\n\n${v}e = mc²\n\n$v• first item\n\n$v• second item\n\nPlain text follows here.")
        val b = Summary.build(listOf(m), tidy = true).map { (it as SPara).full }
        assertEquals(listOf("e = mc²", "• first item", "• second item"), b.subList(1, 4))
        assertEquals(5, b.size)
        assertTrue(b.none { v in it })
        assertTrue(Summary.build(listOf(m), tidy = false).none { v in (it as SPara).text })
    }

    @Test
    fun differentFormulasAreNotDuplicates() {
        val v = RichText.VERBATIM
        assertEquals(2, Summary.build(listOf(mark("a", "${v}a + b"), mark("b", "${v}a − b")), tidy = true).size)
        assertEquals(1, Summary.build(listOf(mark("a", "${v}a + b"), mark("b", "${v}a + b")), tidy = true).size)
    }

    @Test
    fun absoluteValueIsNotATable() {
        assertTrue(Summary.build(listOf(mark("a", "${RichText.VERBATIM}|x| = 3")), tidy = true).single() is SPara)
    }

    @Test
    fun latexToPlainSymbols() {
        assertEquals("x = (−b ± √(b² − 4ac))/(2a)", LatexText.convert("x = \\frac { - b \\pm \\sqrt { b ^ { 2 } - 4 a c } } { 2 a }"))
        assertEquals("A = [1 2; 3 4]", LatexText.convert("A = \\begin{bmatrix} 1 & 2 \\\\ 3 & 4 \\end{bmatrix}"))
        assertNull(LatexText.convert("\\frac { a } {"))
    }

    @Test
    fun pageKeyFollowsContentNotPosition() {
        val o = OcrPage(listOf(OcrWord("a", 0f, 0f, 1f, 1f, 0)), 3)
        val k = RichStore.key(PageRef("main", 2, 0.7f), o)
        assertEquals(k, RichStore.key(PageRef("main", 2, 0.7f), OcrPage(o.words.toList(), 3)))
        assertTrue(k != RichStore.key(PageRef("main", 3, 0.7f), o))
        assertTrue(k != RichStore.key(PageRef("main", 2, 0.7f), OcrPage(o.words, 4)))
    }
}
