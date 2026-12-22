package com.hamishnotes.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** كتابة بالقلم على ثلاثة أسطر متقاربة وفوقها شخبطة: تُنزَّل الحزمة ثم تُقرأ الكلمات سطرًا سطرًا. */
@RunWith(AndroidJUnit4::class)
class HandwritingDeviceTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private fun p(vararg v: Double) = v.toList().chunked(2).map { it[0] to it[1] }
    private fun arc(cx: Double, cy: Double, rx: Double, ry: Double, from: Int, to: Int) =
        (0..16).map { val a = (from + (to - from) * it / 16.0) * PI / 180; cx + rx * cos(a) to cy + ry * sin(a) }

    /** حروف بخط واحد: 0 أعلى الحرف الطويل، 1 السطر، 1.4 أسفل الذيل. */
    private val letters = mapOf(
        'l' to listOf(p(.1, .0, .1, 1.0)),
        'i' to listOf(p(.1, .5, .1, 1.0), p(.1, .28, .11, .3)),
        't' to listOf(p(.15, .15, .15, .95, .25, 1.0), p(.0, .5, .32, .5)),
        'h' to listOf(p(.1, .0, .1, 1.0, .1, .66, .2, .52, .32, .52, .4, .65, .4, 1.0)),
        'n' to listOf(p(.1, .5, .1, 1.0, .1, .66, .2, .52, .32, .52, .4, .65, .4, 1.0)),
        'o' to listOf(arc(.23, .75, .2, .25, -90, -450)),
        'c' to listOf(arc(.25, .75, .2, .25, -45, -315)),
        'e' to listOf(p(.04, .75, .42, .72) + arc(.23, .75, .2, .25, -10, -315)),
        'd' to listOf(arc(.22, .75, .19, .25, -20, -340) + p(.42, .0, .42, 1.0)),
        'k' to listOf(p(.1, .0, .1, 1.0), p(.4, .5, .12, .76, .42, 1.0)),
        'y' to listOf(p(.05, .5, .22, .95), p(.42, .5, .22, .95, .08, 1.4)),
        's' to listOf(p(.36, .55, .22, .5, .08, .58, .12, .7, .3, .78, .36, .9, .22, 1.0, .05, .95))
    )

    private fun write(text: String, x0: Float, y0: Float, h: Float): List<Ink> {
        val out = ArrayList<Ink>()
        var x = x0
        for (c in text) {
            if (c == ' ') { x += 0.45f * h; continue }
            for (s in letters.getValue(c)) {
                // نقاط متقاربة كما يعطيها القلم
                val pts = s.zipWithNext().flatMap { (a, b) -> (0 until 6).map { k -> val t = k / 6.0; a.first + (b.first - a.first) * t to a.second + (b.second - a.second) * t } } + s.last()
                out.add(Ink(pts.map { Pt(x + it.first.toFloat() * h, y0 + it.second.toFloat() * h, 0.5f) }, Color.Black, 0.003f))
            }
            x += (if (c in "li") 0.24f else 0.54f) * h
        }
        return out
    }

    @Test
    fun closeLinesUnderAScribbleAreReadLineByLine() = runBlocking {
        val lines = listOf("the kidney is thick", "she needs detection", "the tests end")
        val ink = lines.flatMapIndexed { i, t -> write(t, 0.08f, 0.10f + i * 0.06f, 0.04f) }
        val scribble = (0..5).map { k -> Ink((0..20).map { Pt(0.86f + k * 0.012f + it * 0.001f, 0.07f + it * 0.011f, 0.5f) }, Color.Black, 0.004f) }
        val ready = HandwritingReader.awaitReady(HwLang.ENGLISH, 3)
        val words = if (ready) HandwritingReader.read(ink + scribble, HwLang.ENGLISH, 0) else null
        val got = words.orEmpty().filter { it.r < 0.85f }.groupBy { it.line }.values.map { l -> l.sortedBy { it.l }.joinToString(" ") { it.text } }
        File(DeviceFiles.reportDir(), "handwriting.txt").writeText("ready=$ready\n" + got.joinToString("\n"))
        assumeTrue("تعذّر تنزيل الحزمة", ready)
        assertTrue(got.toString(), got.size == 3)
        val want = lines.flatMap { it.split(' ') }
        val read = got.joinToString(" ").lowercase().split(' ')
        assertTrue(got.toString(), want.count { it in read } >= want.size * 0.7)
    }
}
