package com.hamishnotes.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MatrixTextTest {
    @Test
    fun writesAndReadsBack() {
        val a = listOf(listOf("1", "2", "10"), listOf("4", "5", "16"))
        assertEquals("[1 2 | 10; 4 5 | 16]", MatrixText.write(a, 2))
        val m = MatrixText.read("[1 2 | 10; 4 5 | 16]")!!
        assertEquals(a, m.rows)
        assertEquals(2, m.split)
        val b = listOf(listOf("3 − λ", "−4"), listOf("", "x + 1"))
        assertEquals(b, MatrixText.read(MatrixText.write(b, null))!!.rows)
    }

    @Test
    fun splitsAnEquation() {
        val p = MatrixText.pieces("A = [1 2; 3 4] → [1 0; 0 1] .")!!
        assertEquals(listOf("A =", "→", "."), p.filterIsInstance<String>())
        assertEquals(2, p.count { it is MatrixText.Matrix })
    }

    @Test
    fun summaryKeepsTheMatrixWhole() {
        val v = RichText.VERBATIM
        val m = TextMark("a", 0, listOf(MarkRect(0f, 0f, 1f, 1f)), androidx.compose.ui.graphics.Color.Yellow, "The matrix is\n\n$v[1 2 | 3; 4 5 | 6] → [1, 0 | x + 1; 0, 1 | 2]", 1L)
        for (tidy in listOf(true, false)) assertTrue(Summary.build(listOf(m), tidy).any { it is SPara && MatrixText.pieces(it.text)?.size == 3 })
    }

    @Test
    fun ordinaryBracketsStay() {
        for (s in listOf("see [1]; and [2]", "[1, 2, 3]", "(a; b)", "[a b; c]", "[see above; below]")) assertNull(s, MatrixText.pieces(s))
    }

    private fun w(t: String, l: Float, r: Float, line: Int = 0) = OcrWord(t, l, 0.1f, r, 0.12f, line)

    @Test
    fun arabicCutWordsJoinAndMirroredPhrasesReturn() {
        // من اليمين: «الم» ملاصقة لـ«رجع» ثم فراغ حقيقي بين البقية
        val ws = listOf(w("كتاب", 0.10f, 0.15f), w("هذا", 0.16f, 0.20f), w("في", 0.21f, 0.24f), w("مهم", 0.25f, 0.29f), w("رجع", 0.30f, 0.34f), w("الم", 0.34f, 0.37f))
        assertEquals(listOf("كتاب", "هذا", "في", "مهم", "المرجع"), ArabicLayer.repair(ws).map { it.text })
        assertEquals("بسم الله", ArabicLayer.fix("بسم هللا"))
        assertEquals("محمد صلى الله عليه وسلم", ArabicLayer.fix("محمد ملسو هيلع هللا ىلص"))
    }

    @Test
    fun healthyPageIsNotSuspicious() {
        val good = "ذهب الطالب إلى المدرسة في الصباح ثم عاد من المدرسة إلى البيت وكان معه كتاب عن تاريخ العلوم الذي كتبه أستاذ في الجامعة قبل عام".split(' ')
        val bad = "ذﻫب اﻟطﺎﻟب إؼؽ اؼدرﺳﺔ ؾؼ اؼﺻﺑﺎح ﺛؾ ﻋﺎد ؿؾ اؼؿدرﺳﺔ إؼؽ اؼﺑﻴت وؽﺎن ؿﻌﻪ ؽﺗﺎب".split(' ')
        fun ws(l: List<String>) = l.mapIndexed { i, t -> w(t, 0.9f - i * 0.03f, 0.92f - i * 0.03f) }
        assertFalse(ArabicLayer.suspicious(ws(good)))
        assertTrue(ArabicLayer.damaged(ws(bad)))
    }

    @Test
    fun rehUnderAlefKeepsItsOrder() {
        // من اليسار: ة س ثم الراء تبدأ قبل الألف التي فوق ذيلها
        val g = listOf(Triple(0f, 4f, "ة"), Triple(4f, 7f, "س"), Triple(11f, 5f, "ر"), Triple(11.4f, 2f, "ا"))
        assertEquals("راسة", PdfTextLayer.fixWord("ارسة", g))
        // «دار»: ألف ثم راء حقيقية بلا تداخل
        assertEquals("ار", PdfTextLayer.fixWord("ار", listOf(Triple(0f, 5f, "ر"), Triple(5f, 2f, "ا"))))
    }

    @Test
    fun bracketsFollowTheirDrawnSide() {
        fun g(s: String) = s.map { it.toString() }
        assertEquals("(2001)", PdfTextLayer.brackets(")2001(", g(")2001(")))
        assertEquals("(face", PdfTextLayer.brackets("face(", g(")face")))
        // من اليسار: قوس ثم حروف «نص» معكوسة الموضع
        assertEquals("نص)", PdfTextLayer.brackets("نص(", g("(صن")))
        assertEquals("(نص", PdfTextLayer.brackets(")نص", g("صن)")))
        assertEquals("(2001)،", PdfTextLayer.brackets(")2001(،", g("،)2001(")))
        assertEquals("جدول(1)", PdfTextLayer.brackets("جدول(1)", g("(1)لودج")))
        assertEquals("2014)،", PdfTextLayer.brackets("(2014،", g("،(2014")))
        assertEquals(".(Deep", PdfTextLayer.brackets(".(Deep", g(".(Deep")))
    }

    @Test
    fun mixedLineWordsKeepTheirPlaces() {
        // من اليسار: «35 (Embedded Payments) المدمجة 4.2» والنص المنطقي معكوس بالكامل
        val shapes = listOf("35", "(Embedded", "Payments)", "ةجمدملا", "4.2")
        val words = listOf("المدمجة", "4.2", "Payments(", ")Embedded", "35")
        assertEquals(listOf(4, 3, 2, 0, 1), PdfTextLayer.match(words, shapes))
        assertEquals(listOf(0, 1), PdfTextLayer.match(listOf("نص", "أول"), listOf("صن", "لوأ")))
        assertEquals("المدمج", PdfTextLayer.fixLigatures("املدمج", listOf("ج", "م", "د", "مل", "ا")))
        assertEquals("حامل", PdfTextLayer.fixLigatures("حامل", listOf("مل", "ا", "ح")))
        fun g(vararg s: String) = s.mapIndexed { i, q -> Triple(i * 5f, 5f, q) }
        assertEquals("انطلاقًا", PdfTextLayer.rebuild(g("ا", "\u064B", "ق", "ال", "ط", "ن", "ا")))
        assertEquals("و1.5", PdfTextLayer.rebuild(g("1", ".", "5", "و")))
    }

    @Test
    fun damagedArabicWordsAreMended() {
        assertEquals("الإنجليزية", ArabicLayer.fix("اإلنجليزية"))
        assertEquals("مثالاً", ArabicLayer.fix("مثاالً"))
        for ((bad, good) in listOf("كثيًرا" to "كثيرًا", "عالًيا،" to "عاليًا،", "شكًل" to "شكلًا", "وقٍت" to "وقتٍ", "ُيقرأ" to "يُقرأ")) assertEquals(good, ArabicLayer.fix(bad))
        for (s in listOf("أيضًا", "أيضاً", "متوسطًا،", "جزءًا", "بناءً", "يُعدّ", "ليلًا")) assertEquals(s, ArabicLayer.fix(s))
        assertEquals("خلال", ArabicLayer.fix("خلال"))
        assertEquals("و330.4مم", ArabicLayer.unit("و330.4م", "ومم"))
        assertEquals("هذه", ArabicLayer.whole("هذ."))
        assertEquals("هذا", ArabicLayer.whole("هذا"))
    }

    @Test
    fun markAfterEnglishBracketInArabicLine() {
        fun w(t: String, l: Float) = RichWord(t, l, 0f, l + 0.1f, 0.02f, 0, 0)
        val line = listOf(w(":(Digital", 0.3f), w("Transformation)", 0.42f), w("الرقمي", 0.6f), w("التحول", 0.75f))
        assertEquals("التحول الرقمي (Digital Transformation):", RichText.lineText(line, true))
    }

    @Test
    fun arabicLineMarksReturnToTheirPlace() {
        fun line(s: String): String {
            val ws = s.split(' ')
            return RichText.lineText(ws.mapIndexed { i, t -> RichWord(t, 1000f - 50 * i - 40, 0f, 1000f - 50 * i, 20f, 0, 0) }, true)
        }
        assertEquals("(الوهيبي، 2021)", line("(الوهيبي، 2021 ("))
        assertEquals("أولاً: معالجة البحث", line("أولا:ً معالجة البحث"))
        assertEquals("في الجدول (5)", line("في الجدول 5) ("))
        assertEquals("معلمي الرياضيات (164 معلمًا ومعلمة) بمدارس", line("معلمي الرياضيات )164 معلمًا ومعلمة) بمدارس"))
        assertEquals("والتجهيزات (الوسائل والمرافق) في", line("والتجهيزات)الوسائل والمرافق) في"))
        assertEquals("أ)البند الأول ب)البند الثاني", line("أ)البند الأول ب)البند الثاني"))
        assertEquals("التأمين المدمج (Embedded Insurance)", line("التأمين المدمج Insurance) Embedded )"))
        assertEquals("كما ورد (ص 5) في الكتاب (ط 2)", line("كما ورد (ص 5) في الكتاب (ط 2)"))
        assertEquals("أ) البند الأول ب) البند الثاني", line("أ) البند الأول ب) البند الثاني"))
    }

    @Test
    fun digitsInsideStretchedArabicWordsAreDropped() {
        fun ws(l: List<String>) = l.mapIndexed { i, t -> w(t, 0.9f - i * 0.05f, 0.93f - i * 0.05f) }
        val bad = ws(listOf("الثقافي77ة", "العق7ول", "المتفتح7ة", "معرفيا;", "عام", "2012م", "600"))
        assertEquals(listOf("الثقافية", "العقول", "المتفتحة", "معرفيا", "عام", "2012م", "600"), ArabicLayer.repair(bad).map { it.text }.let { if (it.first() == "600") it.reversed() else it })
        // صفحة سليمة فيها رمز واحد كهذا: لا تُمس
        val good = listOf("المادة", "أ1ب", "في", "2012م", "صفحة;")
        assertEquals(good.toSet(), ArabicLayer.repair(ws(good)).map { it.text }.toSet())
    }
}
