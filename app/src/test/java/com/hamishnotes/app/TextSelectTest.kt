package com.hamishnotes.app

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextSelectTest {
    /** كلمات سطر من اليسار إلى اليمين كما تظهر. */
    private fun row(line: Int, vararg ws: String, x: Float = 0.1f) =
        ws.mapIndexed { i, s -> OcrWord(s, x + i * 0.1f, 0.1f + line * 0.03f, x + 0.09f + i * 0.1f, 0.12f + line * 0.03f, line) }

    private fun text(ws: List<OcrWord>, a: String, b: String): String {
        val o = TextSelect.order(null, ws)
        return TextSelect.between(o, ws.indexOfFirst { it.text == a }, ws.indexOfFirst { it.text == b }).joinToString(" ") { ws[it].text }
    }

    // «يؤثر الأسبرين على الصفائح» ثم «ويمنع التجلط داخل الوعاء»
    private val ar = row(0, "الصفائح", "على", "الأسبرين", "يؤثر") + row(1, "الوعاء", "داخل", "التجلط", "ويمنع")

    @Test
    fun arabicLinesRunFromTheRight() {
        assertEquals("الأسبرين على الصفائح ويمنع التجلط", text(ar, "الأسبرين", "التجلط"))
        // السحب من الأسفل إلى الأعلى يعطي الكلمات نفسها
        assertEquals("الأسبرين على الصفائح ويمنع التجلط", text(ar, "التجلط", "الأسبرين"))
        assertEquals("يؤثر الأسبرين", text(ar, "يؤثر", "الأسبرين"))
    }

    @Test
    fun englishPageKeepsItsOrder() {
        val en = row(0, "Aspirin", "inhibits", "platelets") + row(1, "and", "prevents", "clotting")
        assertArrayEquals(intArrayOf(0, 1, 2, 3, 4, 5), TextSelect.order(null, en))
        val k = TextSelect.knobs(TextSelect.lines(en, listOf(1, 2, 3)))!!
        assertTrue(k.first.left && k.first.x == en[1].l)
        assertTrue(!k.second.left && k.second.x == en[3].r)
    }

    @Test
    fun englishNameInsideArabicLineStaysWhole() {
        val ws = row(0, "الشديدة", "والالتهابات", "Salicylic", "Acid", "دواء", "يخفف")
        assertEquals("يخفف دواء Salicylic Acid والالتهابات الشديدة", text(ws, "يخفف", "الشديدة"))
    }

    @Test
    fun arabicKnobsSitAtTheReadingEnds() {
        val o = TextSelect.order(null, ar)
        val picked = TextSelect.between(o, 2, 6)
        val ls = TextSelect.lines(ar, picked)
        assertEquals(2, ls.size)
        val (from, to) = TextSelect.knobs(ls)!!
        assertEquals(ar[2].r, from.x, 0f)
        assertFalse(from.left)
        assertEquals(ar[6].l, to.x, 0f)
        assertTrue(to.left)
    }

    @Test
    fun everyWordIsReachable() {
        assertEquals(ar.indices.toList(), TextSelect.order(null, ar).sorted())
    }
}
