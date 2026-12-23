package com.hamishnotes.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExplainTest {
    private val q = "Analytical Epidemiology"

    @Test fun linksAndRightsAreNotPoints() {
        for (x in listOf("https://ososedu.com/privacy_policy", "جميع الحقوق محفوظة لأسس", "u.com/privacy_policy", "2 / 49", "© 2024 Osos", "Learn how metformin treats type 2 diabetes", "Reviewed drug info.")) assertTrue(x, !isContent(x))
        for (x in listOf("Epidemiologists help with study design.", "يضخ القلب الدم إلى الجسم", "Dose is 2.5 mg/kg", "Reading more about a topic helps memory", "Watch for signs of bleeding")) assertTrue(x, isContent(x))
    }

    @Test fun aSourceAboutSomethingElseIsDropped() {
        assertTrue(TrustedSources.onTopic("Epidemiology — Wikipedia Epidemiology is the study and analysis of health conditions in populations", q))
        assertTrue(!TrustedSources.onTopic("دوخة — Wikipedia دوخة (دوار) هو منتج تبغ يتكون من رقائق تبغ مجففة", q))
        assertTrue(TrustedSources.sameTopic("Epidemiology", q) && !TrustedSources.sameTopic("Pharmacoepidemiology", q))
    }

    @Test fun pointsAreNotRepeatedAndNeverEmptyWithASource() {
        val s = explainSources(WebSearch.Evidence("[1] Epidemiology (en.wikipedia.org)\nEpidemiology is the study of health in populations. It informs policy decisions. It is a corner", listOf("Epidemiology — Wikipedia" to "https://en.wikipedia.org/?curid=1")))
        assertEquals("Epidemiology is the study of health in populations. It informs policy decisions.", s.single().text)
        val p = "Epidemiology is the study of health in populations"
        assertEquals(listOf(p, "It informs policy decisions."), explainPoints("Epidemiology", listOf(p, "$p.", "https://ososedu.com/privacy_policy"), s))
        assertEquals(2, explainPoints("Epidemiology", emptyList(), s).size)
    }

    @Test fun definitionComesFirstAndQuestionsAreDropped() {
        val s = listOf(ExplainSource("Thermal physics — Wikipedia", "u", "What is thermal physics? Thermal physics is the combined study of heat topics. The concept of entropy is studied via quantum theory."))
        assertEquals(listOf("Thermal physics is the combined study of heat topics.", "The concept of entropy is studied via quantum theory"),
            explainPoints("Thermal physics", listOf("What is thermal physics?", "The concept of entropy is studied via quantum theory"), s))
    }

    @Test fun aGeneralWordIsNotTheTopic() {
        assertTrue(!TrustedSources.onTopic("Gastroenteritis. Studies suggest that some probiotics may help shorten a case of diarrhea.", "Case-control study"))
        assertTrue(TrustedSources.onTopic("A case-control study compares people with a disease to people without it.", "Case-control study"))
    }

    private fun page(n: Int, t: String) = FilePage(n, t.replace('\n', ' ')) { t }

    @Test fun theFileExplainsTheTermFromAnyPage() {
        val file = listOf(
            page(0, "Course contents\nEpidemiology\nPharmacology"),
            page(4, "Study designs\nEpidemiology helps to compare study designs."),
            page(7, "# Epidemiology\n• Epidemiology is the study of the distribution of disease in populations.\n• It guides health policy.\nwww.osos.com"),
            page(9, "The heart pumps blood to the body.")
        )
        val r = fileSources("Epidemiology", file, 4)
        assertEquals(listOf(7, 4, 0), r.map { it.page })
        assertTrue(r[0].text, r[0].text.startsWith("Epidemiology is the study") && "health policy" in r[0].text && "osos" !in r[0].text)
        assertTrue(fileSources("Photosynthesis", file, 4).isEmpty())
        assertEquals("Epidemiology is the study of the distribution of disease in populations.", explainPoints("Epidemiology", emptyList(), r).first())
    }

    @Test fun pointsUnderAHeadingBelongToIt() {
        val r = fileSources("أسباب الربو", listOf(page(2, "أسباب الربو\nالغبار وحبوب اللقاح\nالدخان والهواء البارد\nالتهابات الجهاز التنفسي")), 2)
        assertTrue(r.single().text, "الدخان" in r.single().text && "التهابات" in r.single().text)
    }

    @Test fun theSelectedSentenceDoesNotExplainItself() {
        val t = "Beta blockers reduce the heart rate."
        assertTrue(fileSources(t, listOf(page(1, "$t")), 1).isEmpty())
        assertEquals(listOf("They also lower blood pressure in most patients."), explainPoints(t, listOf(t), fileSources(t, listOf(page(1, "$t They also lower blood pressure in most patients.")), 1)))
    }
}
