package com.hamishnotes.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** قواعد «مراجعة ذكية» بنموذج مصطنع: ما لا يوجد في النص لا يصل إلى المستخدم. */
class StudyGenTest {
    private class Fake(val answers: Map<String, String>) : StudyLm {
        val asked = ArrayList<String>()
        override fun ask(prompt: String, maxChars: Int): String {
            asked.add(prompt)
            return answers[prompt.substringBefore('\n')].orEmpty()
        }
    }

    private val a = "تأسست مدينة بغداد عام 762 على يد الخليفة أبو جعفر المنصور على ضفاف نهر دجلة."
    private val b = "صارت المدينة مركزًا للعلم والتجارة في العالم الإسلامي خلال القرون التالية، وقصدها العلماء من كل البلاد البعيدة."

    private fun run(vararg answers: Pair<String, String>, heading: String? = null, units: List<String> = listOf(a, b)): Pair<StudyTopic, Fake> {
        val f = Fake(mapOf(*answers))
        return StudyGen(f).run(listOf(StudyGen.Section(heading, units))) { _, _ -> }.single() to f
    }

    @Test
    fun goodAnswersPass() {
        val (t, _) = run(
            "title" to "مدينة بغداد", "points" to "- تأسست بغداد عام 762 على يد أبو جعفر المنصور",
            "card" to "متى تأسست مدينة بغداد؟\nعام 762"
        )
        assertEquals("مدينة بغداد", t.title)
        assertEquals(listOf("تأسست بغداد عام 762 على يد أبو جعفر المنصور"), t.points)
        assertEquals(listOf(StudyCard("متى تأسست مدينة بغداد؟", "عام 762")), t.cards)
    }

    @Test
    fun inventedNumberFallsBackToTheSentence() {
        val (t, _) = run("title" to "بغداد", "points" to "- تأسست بغداد عام 862 على يد أبو جعفر المنصور")
        assertEquals(listOf(a.trimEnd('.')), t.points)
    }

    @Test
    fun invertedMeaningFallsBackToTheSentence() {
        val (t, _) = run("title" to "بغداد", "points" to "- لم تتأسس بغداد على يد الخليفة أبو جعفر المنصور")
        assertEquals(listOf(a.trimEnd('.')), t.points)
    }

    @Test
    fun inventedTitleAndCardAreDropped() {
        val (t, _) = run(
            "title" to "الثورة الفرنسية", "points" to "- $a", "card" to "من بنى باريس؟\nنابليون"
        )
        assertFalse(t.title.contains("الفرنسية"))
        assertTrue(t.cards.isEmpty())
    }

    @Test
    fun answerInsideQuestionIsNotACard() {
        val (t, _) = run("title" to "بغداد", "points" to "- $a", "card" to "هل تأسست مدينة بغداد عام 762؟\nعام 762")
        assertTrue(t.cards.isEmpty())
    }

    @Test
    fun shortListKeepsItsItemsAndNeedsNoModel() {
        val (t, f) = run(heading = "أنواع الخلايا", units = listOf("خلايا بدائية النواة", "خلايا حقيقية النواة"))
        assertEquals("أنواع الخلايا", t.title)
        assertEquals(2, t.points.size)
        assertEquals("أنواع الخلايا", t.cards.single().front)
        assertTrue(f.asked.isEmpty())
    }

    @Test
    fun sentencesKeepDecimalsAndAbbreviations() {
        assertEquals(listOf("The dose is 2.5 mg, e.g. twice daily.", "Stop after 7 days."), StudyGen.sentences("The dose is 2.5 mg, e.g. twice daily. Stop after 7 days."))
        assertEquals(2, StudyGen.sentences("انتهت الحرب عام 1945. ثم بدأت مرحلة جديدة.").size)
    }

    @Test
    fun longTextIsSplitAndNothingIsLost() {
        val long = List(300) { "كلمة$it" }.joinToString(" ")
        val ch = StudyGen.chunks(listOf(long, a))
        assertTrue(ch.size >= 3)
        assertEquals(StudyGen.words(long) + StudyGen.words(a), ch.sumOf { c -> c.sumOf { StudyGen.words(it) } })
    }

    @Test
    fun mapTopicsAreAddedOnce() {
        val topics = listOf(StudyTopic("بغداد", listOf("تأسست عام 762", "على نهر دجلة"), emptyList()))
        var n = 0
        val once = MindMap.addTopics(MapEdits(), emptyList(), topics) { "k${n++}" }
        val twice = MindMap.addTopics(once, emptyList(), topics) { "k${n++}" }
        val m = MindMap.build("T", emptyList(), twice)
        assertEquals(listOf("بغداد"), m.branches.map { it.text })
        assertEquals(listOf("تأسست عام 762", "على نهر دجلة"), m.branches[0].children.map { it.text })
    }
}
