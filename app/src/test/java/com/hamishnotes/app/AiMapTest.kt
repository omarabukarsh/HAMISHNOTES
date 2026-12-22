package com.hamishnotes.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** خريطة الذكاء داخل الخريطة نفسها: تُضاف مرة، وتُحدَّث، ولا تمس ما كتبه المستخدم أو عدّله أو حذفه. */
class AiMapTest {
    private fun tree(vararg b: Pair<String, List<String>>) = AiMap.Node("Doc", 0).also { r ->
        b.forEach { (h, ps) -> r.children.add(AiMap.Node(h, 1).also { n -> ps.forEach { p -> n.children.add(AiMap.Node(p, 3)) } }) }
    }
    private fun show(e: MapEdits): List<String> {
        val out = ArrayList<String>()
        fun walk(n: MapNode, d: Int) { out.add("-".repeat(d) + n.text); n.children.forEach { walk(it, d + 1) } }
        MindMap.build("Doc", emptyList(), e).branches.forEach { walk(it, 0) }
        return out
    }
    private fun key(e: MapEdits, text: String) = e.free.entries.first { it.value == text }.key

    private val one = tree("Heart" to listOf("Four chambers", "Pumps blood"), "Lungs" to listOf("Gas exchange"))

    @Test
    fun drawnOnceInOrder() {
        val a = MindMap.putAi(MapEdits(), emptyList(), one, replace = true)
        assertEquals(listOf("Heart", "-Four chambers", "-Pumps blood", "Lungs", "-Gas exchange"), show(a))
        assertEquals(a, MindMap.putAi(a, emptyList(), one, replace = true))
    }

    @Test
    fun remakingDropsOldPointsAndKeepsTheUsersOwn() {
        var e = MindMap.putAi(MapEdits(), emptyList(), one, replace = true)
        e = MindMap.addFree(e, emptyList(), "My note", MapTarget(key(e, "Lungs"), null), "u1").first
        e = MindMap.setText(e, MindMap.allItems(emptyList(), e), key(e, "Pumps blood"), "Pumps 5 L a minute")
        val next = MindMap.putAi(e, emptyList(), tree("Heart" to listOf("Four chambers", "Has valves")), replace = true)
        val s = show(next)
        assertTrue("$s", s.containsAll(listOf("-Has valves", "-Pumps 5 L a minute", "Lungs", "-My note")))
        assertFalse("$s", s.contains("-Gas exchange"))
    }

    @Test
    fun deletedPointDoesNotComeBackWhenTheSummaryGrows() {
        var e = MindMap.putAi(MapEdits(), emptyList(), one, replace = true)
        val seen = MindMap.aiKeys(one).map { it.first }.toSet()
        e = MindMap.remove(e, MindMap.allItems(emptyList(), e), key(e, "Gas exchange")).first
        val more = tree("Heart" to listOf("Four chambers", "Pumps blood"), "Lungs" to listOf("Gas exchange", "Two lobes left"))
        val s = show(MindMap.putAi(e, emptyList(), more, replace = false, seen = seen))
        assertFalse("$s", s.contains("-Gas exchange"))
        assertTrue("$s", s.contains("-Two lobes left"))
    }

    @Test
    fun movedPointStaysWhereTheUserPutIt() {
        var e = MindMap.putAi(MapEdits(), emptyList(), one, replace = true)
        e = MindMap.place(e, MindMap.allItems(emptyList(), e), listOf(key(e, "Gas exchange")), MapTarget(key(e, "Heart"), null))
        val s = show(MindMap.putAi(e, emptyList(), one, replace = true))
        assertEquals(listOf("Heart", "-Four chambers", "-Pumps blood", "-Gas exchange", "Lungs"), s)
    }

    @Test
    fun pointsJoinTheUsersBranchOfTheSameName() {
        val mine = MindMap.addFree(MapEdits(), emptyList(), "heart", MapTarget(null, null), "u").first
        assertEquals(listOf("heart", "-Four chambers", "-Pumps blood", "Lungs", "-Gas exchange"), show(MindMap.putAi(mine, emptyList(), one, replace = true)))
    }

    @Test
    fun pageNotesAppearOnceUnderTheirHeading() {
        val n = listOf(MindNote("m1", 0, "Valves open one way", "Heart", null))
        val e = MindMap.withNotes(MindMap.putAi(MapEdits(), emptyList(), one, replace = true), emptyList(), n)
        assertEquals(listOf("Heart", "-Four chambers", "-Pumps blood", "-Valves open one way", "Lungs", "-Gas exchange"), show(e))
        assertEquals(e, MindMap.withNotes(e, emptyList(), n))
    }
}
