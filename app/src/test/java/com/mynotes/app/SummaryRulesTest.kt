package com.mynotes.app

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

/** حالات اصطناعية قصيرة لقواعد لا يحتويها ملف antibiotics.pdf، بنتائج معروفة مسبقًا. */
class SummaryRulesTest {

    private fun mark(id: String, text: String, page: Int = 0, top: Float = 0.1f) =
        TextMark(id, page, listOf(MarkRect(0.1f, top, 0.9f, top + 0.02f)), Color(0xFFFFEB3B), text, 1L)

    @Test
    fun thousandsSeparatorsAndChemicalNamesStayIntact() {
        assertEquals("Give 1,000 mg then 2,500 IU of 3,4-diaminopyridine.", TextTidy.clean("Give 1,000 mg then 2,500 IU of 3,4-diaminopyridine."))
    }

    @Test
    fun spaceIsStillAddedAfterCommaBetweenWords() {
        assertEquals("fever, cough", TextTidy.clean("fever,cough"))
    }

    @Test
    fun mixedCaseTermsAreNotCapitalized() {
        assertEquals(listOf("pH is acidic in the stomach."), TextTidy.sentences("pH is acidic in the stomach."))
        assertEquals(listOf("mRNA is read by the 30S subunit."), TextTidy.sentences("mRNA is read by the 30S subunit."))
    }

    @Test
    fun plainLowercaseStartIsStillCapitalized() {
        assertEquals(listOf("Which causes lysis of the cell."), TextTidy.sentences("which causes lysis of the cell."))
    }

    @Test
    fun paragraphKeyStaysStableWhenMarkTextIsEdited() {
        val before = Summary.build(listOf(mark("a", "Penicillin binds PBPs.")), tidy = true)
        val after = Summary.build(listOf(mark("a", "Penicillin binds PBPs and inhibits transpeptidase.")), tidy = true)
        assertEquals(before.single().key, after.single().key)
    }

    @Test
    fun userEditsSurviveTextEdit() {
        val key = Summary.build(listOf(mark("a", "Penicillin binds PBPs.")), tidy = true).single().key
        val edits = SummaryEdits(kinds = mapOf(key to "h"))
        val view = Summary.view(listOf(mark("a", "Penicillin binds PBPs firmly.")), true, edits)
        assertEquals(SHeading::class, view.single()::class)
    }

    @Test
    fun separateParagraphsOfOneMarkAreNotMergedByTidy() {
        val blocks = Summary.build(listOf(mark("a", "Symptoms\n\nFever and cough are common.")), tidy = true)
        assertEquals(listOf("Symptoms", "Fever and cough are common."), blocks.map { (it as SPara).text })
    }

    @Test
    fun sentenceSplitAcrossMarksIsStillJoined() {
        val blocks = Summary.build(
            listOf(mark("a", "Penicillins inhibit the enzyme", top = 0.1f), mark("b", "transpeptidase in the cell wall.", top = 0.2f)),
            tidy = true
        )
        assertEquals(listOf("Penicillins inhibit the enzyme transpeptidase in the cell wall."), blocks.map { (it as SPara).text })
    }

    @Test
    fun literalPipeInParagraphIsNotATable() {
        val blocks = Summary.build(listOf(mark("a", "Where each group acts \\| مكان عمل كل مجموعة")), tidy = false)
        assertEquals(listOf("Where each group acts | مكان عمل كل مجموعة"), blocks.map { (it as SPara).text })
    }

    @Test
    fun slideTitleAndBulletsAreNotGluedByTidy() {
        val blocks = Summary.build(
            listOf(
                mark(
                    "a",
                    "Classification of Anti-inflammatory drugs\n\n• Steroidal anti-inflammatory drugs (SAIDs)\n" +
                        "are synthetic drugs similar to cortisone, a\nnaturally occurring hormone. eg.\n" +
                        "Corticosteroids.... (Endocrine topic)\n\n• Non-steroidal anti-inflammatory drugs\n(NSAIDs)"
                )
            ),
            tidy = true
        )
        assertEquals(
            listOf(
                "Classification of Anti-inflammatory drugs",
                "• Steroidal anti-inflammatory drugs (SAIDs) are synthetic drugs similar to cortisone, a naturally " +
                    "occurring hormone. eg. Corticosteroids... (Endocrine topic)",
                "• Non-steroidal anti-inflammatory drugs (NSAIDs)"
            ),
            blocks.map { (it as SPara).full }
        )
    }

    @Test
    fun continuationNeedsEvidenceNotJustMissingPeriod() {
        assertEquals(false, TextTidy.continues("(typically achieved at higher doses", "NSAIDs are widely available"))
        assertEquals(true, TextTidy.continues("Penicillins are used in combination with", "Probenecid"))
        assertEquals(true, TextTidy.continues("similar to cortisone, a", "naturally occurring hormone."))
        assertEquals(false, TextTidy.continues("Drugs that have", "• Analgesic effect"))
        assertEquals(true, TextTidy.continues("يرتبط البنسلين", "بإنزيم الجدار"))
    }

    @Test
    fun bulletIsKeptOnlyAtTheStart() {
        assertEquals("• Fever and cough", TextTidy.clean("•   Fever and cough"))
        assertEquals("-5 degrees", TextTidy.clean("-5 degrees"))
        assertEquals(false, TextTidy.startsWithBullet("–ve bacteria"))
    }

    private val v = RichText.VERBATIM
    private fun paras(b: List<SBlock>) = b.filterIsInstance<SPara>()

    @Test
    fun tidyKeepsItemLevelsAndHeadings() {
        val b = Summary.build(listOf(mark("a", "# Discharge\n\n## Definition\n\n${v}• Includes:\n\n${v}  • Deaths")), tidy = true)
        assertEquals(listOf(1, 2), b.filterIsInstance<SHeading>().map { it.level })
        assertEquals(listOf(0, 1), paras(b).map { it.level })
        assertEquals(listOf("• Includes:", "• Deaths"), paras(b).map { it.full.trim() })
    }

    @Test
    fun tidyNeverDropsRepeatedWordsOrAddsAny() {
        val b = Summary.build(listOf(mark("a", "Compare\n${v}Compare health status between cities\n${v}Evaluate\n${v}Measure 1,000 cases")), tidy = true)
        assertEquals("Compare Compare health status between cities Evaluate Measure 1,000 cases", paras(b).joinToString(" ") { it.full })
    }

    @Test
    fun wrappedLetterIsNotAListMarker() {
        val b = Summary.build(listOf(mark("a", "Some are poorly absorbed because of acid lability, such as Pen\nG. Food delays the absorption of some.")), tidy = true)
        assertEquals("Some are poorly absorbed because of acid lability, such as Pen G. Food delays the absorption of some.", paras(b).single().full)
    }

    @Test
    fun linkRepeatedInThreePagesIsHiddenButRepeatedFactIsNot() {
        val marks = (0 until 40).map { p ->
            val end = when { p in 5..7 -> "COX1 & COX2"; p in 10..12 -> "https://example.com/library"; p in 20..22 -> "جميع الحقوق محفوظة"; else -> "Last line $p" }
            mark("m$p", "Text of page $p.\n\n$end", page = p)
        }
        val all = paras(Summary.build(marks, tidy = true)).map { it.full }
        assertEquals(3, all.count { "COX1 & COX2" in it })
        assertEquals(0, all.count { "example.com" in it || "الحقوق" in it })
        assertEquals(37 - 3 - 3 + 0, all.count { "Last line" in it } )
        assertEquals(3, paras(Summary.build(marks, tidy = false)).count { "example.com" in it.text })
    }

    @Test
    fun lamAlefGlyphKeepsItsLetterOrder() {
        // الأشكال من اليسار إلى اليمين كما تظهر، و«لا» شكل واحد بحرفين
        assertEquals("العلاج", PdfTextLayer.fixLigatures("العالج", listOf("ج", "لا", "ع", "ل", "ا")))
        assertEquals("لا", PdfTextLayer.fixLigatures("ال", listOf("لا")))
        assertEquals("الأدوية", PdfTextLayer.fixLigatures("األدوية", listOf("ة", "ي", "و", "د", "لأ", "ا")))
        // بلا شكل مدمج: لا تغيير
        assertEquals("العالم", PdfTextLayer.fixLigatures("العالم", listOf("م", "ل", "ا", "ع", "ل", "ا")))
    }

    @Test
    fun imageKeepsItsPlaceAndNeverJoinsText() {
        val img = TextMark("i", 0, emptyList(), Color(0xFFFFEB3B), "", 2L, image = MarkImage("sum-1.webp", MarkRect(0.1f, 0.2f, 0.6f, 0.4f), 2f, true))
        val list = MarkMerge.readingOrder(listOf(listOf(mark("b", "goes on after the image.", top = 0.5f), img, mark("a", "The first part of a sentence that", top = 0.1f))))
        for (tidy in listOf(true, false)) {
            val b = Summary.build(list, tidy)
            assertEquals(listOf("a", "i", "b"), b.map { it.marks.single().id })
            assertEquals(0.5f, (b[1] as SImage).width, 1e-4f)
            assertEquals(true, L("[صورة]", "[Image]") in Summary.plainText("", b))
        }
        assertEquals(2, MindMap.items(list).size)
    }

    @Test
    fun choicesSitUnderTheirQuestion() {
        val b = paras(Summary.build(listOf(mark("a", "${v}1. Which organ pumps blood?\n\n${v}A) Liver B) Heart C) Lung D) Skin\n\n${v}2. Pick one\n\n${v}□ Yes\n\n${v}□ No")), tidy = true))
        assertEquals(listOf("1. Which organ pumps blood?", "A) Liver", "B) Heart", "C) Lung", "D) Skin", "2. Pick one", "□ Yes", "□ No"), b.map { it.full.trim() })
        assertEquals(listOf(0, 1, 1, 1, 1, 0, 1, 1), b.map { it.level })
    }

    @Test
    fun lettersInsideASentenceAreNotChoices() {
        val t = "Vitamin A. and vitamin B. are stored in the liver"
        assertEquals(t, paras(Summary.build(listOf(mark("a", t)), tidy = true)).joinToString(" ") { it.full })
    }
}
