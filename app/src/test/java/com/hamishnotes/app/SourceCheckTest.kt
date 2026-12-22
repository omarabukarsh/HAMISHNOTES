package com.hamishnotes.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SourceCheckTest {
    private fun lm(answer: String) = object : StudyLm {
        val asked = ArrayList<String>()
        override fun ask(prompt: String, maxChars: Int): String { asked.add(prompt); return answer }
    }

    private val medline = """<nlmSearchResult><list><document rank="0" url="https://medlineplus.gov/asthma.html">
        <content name="title">&lt;span class="qt0"&gt;Asthma&lt;/span&gt;</content>
        <content name="FullSummary">&lt;p&gt;Asthma is a chronic lung disease.&lt;/p&gt;&lt;p&gt;The normal adult dose of drugex is 400 mg every 6 hours &amp;amp; with food.&lt;/p&gt;</content></document></list></nlmSearchResult>"""

    private fun web(u: String) = if ("wsearch.nlm" in u) medline else null

    @Test fun wrongNumberGetsSmallFix() {
        val m = lm("no")
        val c = SourceCheck(::web).check(m, "Drugex", "The normal adult dose of drugex is 800 mg every 6 hours")
        assertEquals(Verdict.WRONG, c.verdict)
        assertEquals("800" to "400", c.old to c.new)
        assertEquals("https://medlineplus.gov/asthma.html", c.url)
        assertEquals("Asthma — MedlinePlus (NIH)", c.title)
        assertTrue(c.quote, "6 hours & with food" in c.quote)
        assertTrue(m.asked[0].startsWith("check\n"))
    }

    @Test fun yesWithANumberTheSourceLacksIsNotConfirmed() =
        assertEquals(Verdict.UNKNOWN, SourceCheck(::web).check(lm("yes"), "Drugex", "The normal adult dose of drugex is 800 mg every 6 hours").verdict)

    @Test fun otherSubjectIsNeverJudged() {
        val m = lm("no")
        assertEquals(Verdict.UNKNOWN, SourceCheck(::web).check(m, "Kidney", "The nephron filters plasma through the glomerulus").verdict)
        assertTrue(m.asked.isEmpty())
    }

    @Test fun offline() {
        val s = SourceCheck { null }
        assertEquals(Verdict.UNKNOWN, s.check(lm("no"), "Drugex", "The adult dose of drugex is 800 mg").verdict)
        assertTrue(!s.reached)
    }

    @Test fun arabicUsesArabicWikipedia() {
        val seen = ArrayList<String>()
        val s = SourceCheck { u ->
            seen.add(u)
            if ("list=search" in u) """{"query":{"search":[{"pageid":7,"title":"بغداد"}]}}"""
            else """{"query":{"pages":{"7":{"extract":"بغداد عاصمة العراق. أسس الخليفة المنصور مدينة بغداد عام 762 على نهر دجلة."}}}}"""
        }
        val c = s.check(lm("no"), "بغداد", "أسس المنصور مدينة بغداد عام 862")
        assertEquals("862" to "762", c.old to c.new)
        assertTrue(seen.all { it.startsWith("https://ar.wikipedia.org/") })
    }

    @Test fun replaceKeepsLongerNumbers() {
        assertEquals("take 20 mg, 1000 mg, 2.10", SourceCheck.replace("take 10 mg, 1000 mg, 2.10", "10", "20"))
        assertEquals("" to "", SourceCheck.suggest("5 of 7", "6 of 8"))
    }

    @Test fun savedRoundTripKeepsEditsAndChecks() {
        val t = StudyTopic("عنوان", listOf("أ ب", "ج د"), listOf(StudyCard("س؟", "ج")), listOf("أ ب", "ج د", "هـ"))
        val r = StudySaved(5, listOf(t), mapOf("p" to "a"), mapOf("أ ب" to "جديد", "ج د" to ""), setOf("س؟"), mapOf("جديد" to StudyCheck("جديد", Verdict.WRONG, "q", "t", "u", "1", "2")))
        val b = StudySaved.parse(r.json())
        assertEquals(r, b)
        assertEquals(listOf("جديد"), b.shown.single().points)
    }

    @Test fun continuingAsksOnlyNewQuestions() {
        val m = lm("x")
        val lm = MemoLm(mapOf("a" to "1")) { m }
        assertEquals("1", lm.ask("a", 9)); lm.ask("b", 9); lm.ask("b", 9)
        assertEquals(listOf("b"), m.asked)
        assertEquals(setOf("a", "b"), lm.used.keys)
    }
}
