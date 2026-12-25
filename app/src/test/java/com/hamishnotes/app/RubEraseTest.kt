package com.hamishnotes.app

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** «المسح بالخربشة»: ما يُعدّ فركًا وما يُمسح به. الأرقام بوحدة dp على صفحة عرضها 800. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RubEraseTest {
    private val dp = 1f / 800f
    private fun ink(vararg p: Pair<Float, Float>, tool: Tool = Tool.FOUNTAIN, shape: Boolean = false) =
        Ink(line(*p), Color.Black, 2f * dp, tool, shape = shape)

    private fun line(vararg p: Pair<Float, Float>): List<Pt> {
        val out = arrayListOf(Pt(p[0].first * dp, p[0].second * dp, .5f))
        for (i in 1 until p.size) for (k in 1..8) out.add(
            Pt((p[i - 1].first + (p[i].first - p[i - 1].first) * k / 8f) * dp, (p[i - 1].second + (p[i].second - p[i - 1].second) * k / 8f) * dp, .5f)
        )
        return out
    }

    /** خربشة أفقية من x0 إلى x1 تنزل من y0 إلى y1 في n تمريرات. */
    private fun zigzag(x0: Float, x1: Float, y0: Float, y1: Float, n: Int) =
        line(*Array(n + 1) { (if (it % 2 == 0) x0 else x1) to y0 + (y1 - y0) * it / n })

    private fun rub(path: List<Pt>, vararg inks: Ink) = RubErase(inks.toList(), 2f * dp, dp).also { r -> path.forEach { r.add(it) }; r.end() }

    private val word = ink(110f to 100f, 120f to 80f, 130f to 100f, 140f to 80f, 150f to 100f)

    @Test fun rubbingOverWritingErasesIt() {
        assertEquals(listOf(word), rub(zigzag(100f, 160f, 82f, 98f, 6), word).covered)
        // في أي اتجاه
        val up = line(*Array(8) { 108f + it * 6f to (if (it % 2 == 0) 105f else 72f) })
        assertEquals(listOf(word), rub(up, word).covered)
    }

    @Test fun fourTightPassesAreEnoughAndWideOnesNeedAFifth() {
        assertEquals(listOf(word), rub(zigzag(100f, 160f, 82f, 98f, 4), word).covered)
        // أسنان متباعدة، كحرف W ضيق: كتابة عند أربع
        fun teeth(n: Int) = line(*Array(n + 1) { 110f + it * 6f to (if (it % 2 == 0) 70f else 105f) })
        assertFalse(rub(teeth(4), word).rubbing)
        assertTrue(rub(teeth(5), word).rubbing)
    }

    @Test fun otherMovementsStayDrawing() {
        // خط شطب واحد، وذهاب وإياب، وثلاث تمريرات
        for (n in 1..3) assertFalse("$n", rub(zigzag(100f, 160f, 82f, 98f, n), word).rubbing)
        // حلقات ودوائر فوق الكلمة
        val loops = (0..200).map { val a = it / 200.0 * 12 * PI; Pt((130f + 25f * cos(a).toFloat()) * dp, (90f + 12f * sin(a).toFloat()) * dp, .5f) }
        assertFalse(rub(loops, word).rubbing)
        // كتابة: wwww بأسنان واسعة
        assertFalse(rub(line(*Array(9) { 110f + it * 12f to (if (it % 2 == 0) 80f else 100f) }), word).rubbing)
        // فرك في مكان فارغ: رسم، فلا شيء تحته
        assertTrue(rub(zigzag(300f, 360f, 82f, 98f, 6), word).covered.isEmpty())
    }

    @Test fun decidedByTheMovementAlone() {
        // القرار نفسه مهما كان ما تحت الخربشة، وحتى بلا شيء
        val z = zigzag(100f, 160f, 82f, 98f, 6)
        val wide = ink(0f to 90f, 700f to 90f)
        assertEquals(listOf(true, true, true), listOf(rub(z), rub(z, word), rub(z, wide)).map { it.rubbing })
    }

    @Test fun onlyWhatWasRubbedGoes() {
        // جار لمسه طرف الخربشة فقط، وآخر بعيد، ونقطة صغيرة تحتها
        val near = ink(161f to 75f, 161f to 105f)
        val far = ink(200f to 80f, 220f to 100f)
        val dot = ink(130f to 88f, 130.5f to 88f)
        val got = rub(zigzag(100f, 160f, 82f, 98f, 7), near, word, far, dot).covered
        assertEquals(listOf(word, dot), got)
    }

    @Test fun neverPrintedShapesOrHighlighter() {
        assertTrue(RubErase.erases(word))
        assertTrue(RubErase.erases(word.copy(tool = Tool.PENCIL)))
        assertFalse(RubErase.erases(word.copy(shape = true)))
        assertFalse(RubErase.erases(word.copy(tool = Tool.HIGHLIGHTER)))
        assertFalse(RubErase.worksWith(Tool.PENCIL))
        assertFalse(RubErase.worksWith(Tool.HIGHLIGHTER))
        assertTrue(RubErase.worksWith(Tool.BALLPOINT))
    }

    @Test fun partModeKeepsTheRest() {
        val long = ink(50f to 90f, 400f to 90f)
        val r = rub(zigzag(100f, 160f, 82f, 98f, 7), long)
        assertEquals(listOf(long), r.covered)
        assertTrue(r.remains(long, area = false).isEmpty())
        val rest = r.remains(long, area = true)
        assertEquals(2, rest.size)
        assertTrue(rest[0].pts.maxOf { it.x } < 105f * dp)
        assertTrue(rest[1].pts.minOf { it.x } > 155f * dp)
    }
}
