package com.hamishnotes.app

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** البطاقات والعناوين والنقاط: ما يُطلب من النموذج، وما يُرفض من جوابه. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AiCardsTest {
    @Before
    fun start() = AppController.initialize(RuntimeEnvironment.getApplication())

    private val text = "# Penicillins\n## Penicillin V\n- It is stable in gastric acid and is given orally.\n- It treats mild infections only.\n\n" +
        "Drug | Dose\nAmoxicillin | 500 mg\nAmpicillin | 250 mg\n# Notes\n- The course lasts ten days in most patients."

    /** جواب النموذج المصطنع: من نص الجملة المطلوبة بعد «>> »، وعند سؤاله عن سؤاله يعيد الجواب نفسه. */
    private fun fake(vararg answers: Pair<String, String>, asked: MutableList<String> = ArrayList()): suspend (String, Int) -> String = { p, _ ->
        if (p.startsWith("judge\n")) "yes" else if (p.startsWith("answer\n")) answers.firstOrNull()?.second?.substringAfter('\n') ?: "" else {
            asked.add(p)
            answers.firstOrNull { p.substringAfter(">> ").contains(it.first) }?.second ?: ""
        }
    }

    @Test
    fun tableRowsBecomeCardsAndEveryPointIsAskedWithItsOwnChapter() = runBlocking {
        val asked = ArrayList<String>()
        val cards = AiOrganizer.cardsFrom(text, ask = fake(asked = asked))
        // النموذج لا يجيب هنا: كل نقطة من الثلاث تُسأل مرتين لا أكثر
        assertEquals(List(3) { 2 }, asked.groupBy { it.substringAfter("\n>> ") }.map { it.value.size })
        assertTrue(asked[0].startsWith("card\n") && asked[0].contains("mild infections") && !asked[0].contains("ten days"))
        assertTrue(cards.any { it.first.startsWith("Amoxicillin") && it.second.contains("500 mg") })
    }

    @Test
    fun answerMustBeCopiedFromItsPoint() = runBlocking {
        val points = "- The course lasts ten days in most patients.\n- It treats mild infections only in young children."
        suspend fun made(a: String) = AiOrganizer.cardsFrom(points, ask = fake("ten days" to a))
        assertEquals(listOf("How long does the course last?" to "ten days"), made("How long does the course last?\nten days"))
        assertTrue(made("How long does the course last?\n14 days").isEmpty())
        assertTrue(made("How long does the course last?\nmild infections").isEmpty())
        assertTrue(made("Does the course last ten days?\nten days").isEmpty())
        assertTrue(made("Who discovered insulin in Canada?\nten days").isEmpty())
        assertTrue(made("ten days").isEmpty())
    }

    @Test
    fun samePointsAreNotAskedTwice() = runBlocking {
        val memo = HashMap<String, String>()
        val asked = ArrayList<String>()
        val ask = fake("ten days" to "How long does the course last?\nten days", asked = asked)
        val first = AiOrganizer.cardsFrom("- The course lasts ten days in most patients.", memo, ask = ask)
        assertEquals(first, AiOrganizer.cardsFrom("- The course lasts ten days in most patients.", memo, ask = ask))
        assertEquals(1, asked.size)
    }

    @Test
    fun titleAndKeyPointsComeFromTheText() = runBlocking {
        val lines = listOf("تأسست مدينة بغداد عام 762 على ضفاف نهر دجلة", "قصدها العلماء من كل البلاد", "كانت الأسواق مزدحمة في الصباح")
        val g = StudyGen { p, _ -> if (p.startsWith("title")) "مدينة بغداد" else "- قصدها العلماء من البلاد\n- الثورة الفرنسية في باريس" }
        assertEquals("مدينة بغداد", g.title(lines.joinToString(". ")))
        assertEquals(listOf(1), g.important(lines, 5))
        assertEquals(null, StudyGen { _, _ -> "الثورة الفرنسية" }.title(lines.joinToString(". ")))
        assertEquals(null, StudyGen { _, _ -> "بغداد عام 862" }.title(lines.joinToString(". ")))
    }

    private val twoKinds = "- The acute form grows quickly and needs treatment at once.\n- The chronic form progresses slowly over many years.\n" +
        "- In this form, abnormal cells build up for months."

    @Test
    fun factOfOneKindIsNotAskedAboutTheOther() {
        assertTrue(AiStructure.cardOk("How does the chronic form progress?", "slowly over many years", twoKinds))
        assertTrue(!AiStructure.cardOk("How does the acute form progress?", "slowly over many years", twoKinds))
        assertTrue(!AiStructure.cardOk("What builds up in the acute form?", "abnormal cells build up for months", twoKinds))
        assertTrue(AiStructure.cardOk("What builds up in the chronic form?", "abnormal cells for months", twoKinds))
    }

    @Test
    fun answerThatRepeatsTheQuestionIsRejected() {
        val src = "- النبات يحول ضوء الشمس إلى طاقة كيميائية مخزنة."
        assertTrue(!AiStructure.cardOk("ما الذي يحول ضوء الشمس إلى طاقة كيميائية؟", "يحول ضوء الشمس إلى طاقة كيميائية", src))
        assertTrue(AiStructure.cardOk("ما الذي يحول ضوء الشمس إلى طاقة كيميائية؟", "النبات", src))
    }

    @Test
    fun numberIsNotAskedUnderAnotherMeasure() {
        val src = "- The blue lamp emits light at a wavelength of 365 nm."
        assertTrue(!AiStructure.cardOk("What is the speed of the blue lamp light?", "365 nm", src))
        assertTrue(AiStructure.cardOk("What wavelength does the blue lamp emit?", "365 nm", src))
    }

    @Test
    fun droppedContrastIsNoticed() {
        val notes = "الدورة الكبرى تحمل الدم إلى الجسم، وهذا بعكس الدورة الصغرى."
        assertTrue(AiStructure.dropped("- الدورة الكبرى تحمل الدم إلى الجسم.\n- الدورة الصغرى.", notes))
        assertTrue(!AiStructure.dropped("- الدورة الكبرى تحمل الدم إلى الجسم.\n- هذا بعكس الدورة الصغرى.", notes))
    }
}
