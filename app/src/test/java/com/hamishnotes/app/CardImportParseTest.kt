package com.hamishnotes.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardImportParseTest {
    @Test
    fun oneCardPerLine() {
        val p = CardImport.parse("Question | Answer\nWhat is A? | The first letter.\n1. What is B? | The second letter\n")
        assertEquals(listOf("What is A?" to "The first letter.", "What is B?" to "The second letter"), p.cards)
        assertFalse(p.joined)
    }

    @Test
    fun wrappedLinesAreJoined() {
        // نص لُفّ في منتصف الجمل، وبعض الأسطر بلا فاصل
        val text = """
            What does correlation describe? | A relationship between two events or
            variables. Which coefficient is used for
            two numerical variables? | Pearson's correlation coefficient (r). What
            is the possible range of Pearson's r? | From −1 to +1. What does
            Pearson's r = +1 indicate? | A perfect positive linear correlation.
        """.trimIndent()
        val p = CardImport.parse(text)
        assertTrue(p.joined)
        assertEquals(
            listOf(
                "What does correlation describe?" to "A relationship between two events or variables.",
                "Which coefficient is used for two numerical variables?" to "Pearson's correlation coefficient (r).",
                "What is the possible range of Pearson's r?" to "From −1 to +1.",
                "What does Pearson's r = +1 indicate?" to "A perfect positive linear correlation."
            ),
            p.cards
        )
    }

    @Test
    fun answersWithoutPeriodsStayLineByLine() {
        val p = CardImport.parse("What is ANOVA (analysis of variance)? | A test\nWhat is r? | Pearson's coefficient\nWhat is p? | A probability\n")
        assertEquals(3, p.cards.size)
        assertEquals("What is ANOVA (analysis of variance)?" to "A test", p.cards[0])
        assertFalse(p.joined)
    }
}
