package com.hamishnotes.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExplainTest {
    private val q = "Analytical Epidemiology"

    @Test fun linksAndRightsAreNotPoints() {
        for (x in listOf("https://ososedu.com/privacy_policy", "جميع الحقوق محفوظة لأسس", "u.com/privacy_policy", "2 / 49", "© 2024 Osos")) assertTrue(x, !isContent(x))
        for (x in listOf("Epidemiologists help with study design.", "يضخ القلب الدم إلى الجسم", "Dose is 2.5 mg/kg")) assertTrue(x, isContent(x))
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
        assertEquals(listOf(p), explainPoints(listOf(p, "$p.", "https://ososedu.com/privacy_policy"), s))
        assertEquals(2, explainPoints(emptyList(), s).size)
    }
}
