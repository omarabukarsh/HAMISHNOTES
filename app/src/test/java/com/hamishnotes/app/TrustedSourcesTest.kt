package com.hamishnotes.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class TrustedSourcesTest {
    private val medline = """<nlmSearchResult><list><document rank="0" url="https://medlineplus.gov/asthma.html">
        <content name="title">&lt;span class="qt0"&gt;Asthma&lt;/span&gt;</content>
        <content name="FullSummary">&lt;p&gt;Asthma is a chronic lung disease.&lt;/p&gt;&lt;p&gt;The normal adult dose of drugex is 400 mg every 6 hours &amp;amp; with food.&lt;/p&gt;</content></document></list></nlmSearchResult>"""

    private fun web(u: String) = if ("wsearch.nlm" in u) medline else null

    @Test fun sentenceAboutTheClaim() {
        val p = TrustedSources(::web).passages("Drugex", "**The normal adult dose of drugex is 800 mg every 6 hours**").single()
        assertEquals("The normal adult dose of drugex is 400 mg every 6 hours & with food.", p.text)
        assertEquals("Asthma — MedlinePlus (NIH)", p.doc.title)
    }

    @Test fun otherSubjectGivesNothing() =
        assertTrue(TrustedSources(::web).passages("Kidney", "The nephron filters plasma through the glomerulus").isEmpty())

    @Test fun offlineIsRetried() {
        var on = false
        val s = TrustedSources { u -> if (on) web(u) else null }
        val claim = "The normal adult dose of drugex is 800 mg"
        assertTrue(s.passages("Drugex", claim).isEmpty())
        on = true
        assertEquals(1, s.passages("Drugex", claim).size)
    }

    @Test fun arabicUsesArabicWikipediaOnly() {
        val seen = java.util.Collections.synchronizedList(ArrayList<String>())
        val s = TrustedSources { u ->
            seen.add(u)
            if ("list=search" in u) """{"query":{"search":[{"pageid":7,"title":"بغداد"}]}}"""
            else """{"query":{"pages":{"7":{"extract":"بغداد عاصمة العراق. أسس الخليفة المنصور مدينة بغداد عام 762 على نهر دجلة."}}}}"""
        }
        assertTrue("762" in s.passages("بغداد", "أسس المنصور مدينة بغداد عام 862").single().text)
        assertTrue(seen.all { it.startsWith("https://ar.wikipedia.org/") })
    }

    @Test fun numberFixNeedsASentenceOnTheSameThing() {
        val body = "- The normal adult dose of drugex is 800 mg every 6 hours\n- Store at room temperature"
        val ev = "[1] Asthma (medlineplus.gov)\nAsthma is a chronic lung disease. The normal adult dose of drugex is 400 mg every 6 hours."
        assertTrue(WebFix.acceptable("800 mg", "400 mg", body, ev))
        // الرقم موجود في المصدر لكن عن شيء آخر
        assertFalse(WebFix.acceptable("800 mg", "350 mg", body, "$ev About 350 mg of calcium is found in a glass of milk."))
        // رقم جزء من رقم أطول ليس دليلًا
        assertFalse(WebFix.acceptable("800 mg", "40 mg", body, ev))
        // لا تُضاف كلمة لا تؤيدها المصادر
        assertFalse(WebFix.acceptable("drugex", "otherdrug", body, ev))
    }
}
