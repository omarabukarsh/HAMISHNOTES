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

/** زر «✦ فلاش كارد»: ما يُطلب من النموذج، وما يُرفض من جوابه. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AiCardsTest {
    @Before
    fun start() = AppController.initialize(RuntimeEnvironment.getApplication())

    private val text = "# Penicillins\n## Penicillin V\n- It is stable in gastric acid and is given orally.\n- It treats mild infections only.\n\n" +
        "Drug | Dose\nAmoxicillin | 500 mg\nAmpicillin | 250 mg\n# Notes\n- The course lasts ten days in most patients."

    @Test
    fun tableRowsBecomeCardsAndEachChapterIsAskedAlone() = runBlocking {
        val asked = ArrayList<String>()
        val cards = AiOrganizer.cardsFrom(text, 2400) { asked.add(it); "" }
        assertEquals(2, asked.size)
        assertTrue(asked[0].contains("gastric acid") && !asked[0].contains("ten days"))
        assertTrue(cards.any { it.first.startsWith("Amoxicillin") && it.second.contains("500 mg") })
    }

    @Test
    fun inventedNumbersAndYesNoCardsAreRejected() = runBlocking {
        val cards = AiOrganizer.cardsFrom("- The course lasts ten days in most patients.\n- It treats mild infections only.", 2400) {
            "Q: How long is the course in most patients?\nA: 14 days\n\nQ: Is it given for mild infections?\nA: mild infections only\n\n" +
                "Q: How long does the course last?\nA: ten days"
        }
        assertEquals(listOf("How long does the course last?" to "ten days"), cards)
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

    @Test
    fun modelFileIsPinnedToTheOneTheEngineOpens() {
        for (m in Ai.models) {
            assertTrue(m.rev.length == 40 && m.sha.length == 64 && m.bytes > 0)
            assertTrue(m.url!!.contains("/resolve/${m.rev}/"))
        }
        val f = java.io.File.createTempFile("model", ".part").also { it.writeText("abc") }
        assertTrue(!Ai.intact(f, Ai.models[0]))
    }
}
