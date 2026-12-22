package com.hamishnotes.app

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * المصفوفات في الصفحة: قوسان كبيران متقابلان بينهما صفوف وأعمدة. تصير المصفوفة كلمة واحدة في سطرها بصيغة
 * «[1 2 | 3; 4 5 | 6]»، ويعرضها [MatrixText] شبكة.
 */
internal object RichMatrix {

    class Found(val box: Bx, val text: String, val inside: Set<Int>)

    private class Bracket(val box: Bx, val left: Boolean)

    /** أشكال طويلة ضيقة: أقواس مربعة ومستديرة، وخطوط رأسية (عمود الطرف الأيمن في المصفوفة الموسعة). */
    private fun shapes(ink: Mat, h: Float): Pair<List<Bracket>, List<Bx>> {
        val lab = Mat()
        val st = Mat()
        val ce = Mat()
        val n = Imgproc.connectedComponentsWithStats(ink, lab, st, ce, 8, CvType.CV_32S)
        val out = ArrayList<Bracket>()
        val bars = ArrayList<Bx>()
        for (i in 1 until n) {
            val w = st.get(i, Imgproc.CC_STAT_WIDTH)[0].toInt()
            val hh = st.get(i, Imgproc.CC_STAT_HEIGHT)[0].toInt()
            if (hh < 1.6f * h || hh > 16f * h || w > 1.1f * h || hh < 2.1f * w) continue
            val x = st.get(i, Imgproc.CC_STAT_LEFT)[0].toInt()
            val y = st.get(i, Imgproc.CC_STAT_TOP)[0].toInt()
            val box = Bx(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + hh).toFloat())
            if (w <= 0.14f * h + 2) {
                bars.add(box)
                continue
            }
            val px = IntArray(w * hh)
            lab.submat(y, y + hh, x, x + w).clone().get(0, 0, px)
            // وسط الحبر في كل صف
            val mid = FloatArray(hh) { r ->
                var a = -1
                var b = -1
                for (c in 0 until w) if (px[r * w + c] == i) {
                    if (a < 0) a = c
                    b = c
                }
                if (a < 0) -1f else (a + b) / 2f
            }
            fun mean(from: Float, to: Float): Float = mid.slice((from * (hh - 1)).toInt()..(to * (hh - 1)).toInt()).filter { it >= 0 }.let { if (it.isEmpty()) w / 2f else it.average().toFloat() }
            val body = mean(0.35f, 0.65f)
            val top = mean(0f, 0.03f) - body
            val end = mean(0.97f, 1f) - body
            // قوس الحاضنة { له سنّ في وسطه
            if (abs(mean(0.48f, 0.52f) - mean(0.25f, 0.35f)) > 0.3f * w && abs(mean(0.48f, 0.52f) - mean(0.65f, 0.75f)) > 0.3f * w) continue
            val d = 0.13f * w
            if (top > d && end > d) out.add(Bracket(box, true)) else if (top < -d && end < -d) out.add(Bracket(box, false))
        }
        // قوس مربع لامسته خانة: خط رأسي في طرفيه سنّان قصيران إلى جهة واحدة
        val long = Mat()
        Imgproc.morphologyEx(ink, long, Imgproc.MORPH_OPEN, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(1.0, (1.6f * h).toDouble())))
        val m = Imgproc.connectedComponentsWithStats(long, lab, st, ce, 8, CvType.CV_32S)
        for (i in 1 until m) {
            val x = st.get(i, Imgproc.CC_STAT_LEFT)[0].toInt()
            val y = st.get(i, Imgproc.CC_STAT_TOP)[0].toInt()
            val w = st.get(i, Imgproc.CC_STAT_WIDTH)[0].toInt()
            val hh = st.get(i, Imgproc.CC_STAT_HEIGHT)[0].toInt()
            if (w > 0.22f * h + 2 || hh > 16f * h) continue
            val box = Bx(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + hh).toFloat())
            if (out.any { it.box.inter(box) > 0.5f * box.area }) continue
            val reach = (0.7f * h).toInt()
            // طول الحبر المتصل بالخط عند طرفه
            fun tick(rows: IntRange, dir: Int): Int = rows.filter { it in 0 until ink.rows() }.maxOfOrNull { row ->
                var c = if (dir > 0) x + w else x - 1
                var k = 0
                while (c in 0 until ink.cols() && k <= reach && ink.get(row, c)[0] > 0) { k++; c += dir }
                k
            } ?: 0
            val t = max(2, (0.08f * h).toInt())
            val up = y - 1..y + t
            val down = y + hh - 1 - t..y + hh
            fun side(dir: Int) = listOf(tick(up, dir), tick(down, dir)).all { it >= 0.12f * h && it < reach }
            val right = side(1)
            val left = side(-1)
            if (right != left) {
                out.add(Bracket(box, right))
                bars.removeAll { it.inter(box) > 0.5f * it.area }
            } else if (!right && bars.none { it.inter(box) > 0f }) bars.add(box)
        }
        listOf(lab, st, ce, long).forEach { it.release() }
        return out to bars
    }

    private fun find(ink: Mat, words: List<RichWord>, brackets: List<Bracket>, bars: List<Bx>, h: Float): List<Found> {
        val out = ArrayList<Found>()
        for (a in brackets.filter { it.left }.sortedBy { it.box.l }) {
            fun level(b: Bx) = abs(b.t - a.box.t) < 0.2f * a.box.h && abs(b.b - a.box.b) < 0.2f * a.box.h
            val z = brackets.filter { !it.left && it.box.l > a.box.r && level(it.box) }.minByOrNull { it.box.l } ?: continue
            if (brackets.any { it.left && it !== a && level(it.box) && it.box.l > a.box.l && it.box.l < z.box.l }) continue
            val box = Bx(a.box.l, min(a.box.t, z.box.t), z.box.r, max(a.box.b, z.box.b))
            grid(ink, words, box, a.box.r, z.box.l, bars, h)?.let { (t, ids) -> out.add(Found(box, t, ids)) }
        }
        return out
    }

    /** ما يعلو بعضه بعضًا في خانة واحدة: كسر، ونقاط رأسية، وجذر رمزه أعلى من عدده. */
    private fun stacked(ink: Mat, words: List<RichWord>, h: Float): List<RichWord> {
        val out = words.sortedBy { it.cy }.toMutableList()
        fun join(a: RichWord, b: RichWord, t: String) {
            out.remove(a)
            out.remove(b)
            out.add(RichWord(t, min(a.l, b.l), min(a.t, b.t), max(a.r, b.r), max(a.b, b.b), b.line, b.block))
        }
        for (a in out.filter { it.text == "√" }) {
            // الجذر المرسوم بجانب العدد لا المسجّل فوقه
            fun drawn(b: RichWord) = Bx(a.l, b.t + 0.3f * (b.b - b.t), min(a.r, b.l + 0.1f * h), b.b - 0.25f * (b.b - b.t)).let { q -> filled(ink, q) }
            val b = out.filter { it !== a && it.l - a.r in -0.4f * h..0.35f * h && it.cx > a.cx && it.cy - a.cy > -0.5f * h && it.cy - a.cy < 1.7f * h && drawn(it) > 0.1f * h }.maxByOrNull(::drawn) ?: continue
            out.remove(a)
            out[out.indexOf(b)] = b.copy(text = "√" + b.text, l = a.l)
        }
        fun dots(w: RichWord) = w.text.all { it == '.' || it == '⋮' }
        var again = true
        while (again) {
            again = false
            out.sortBy { it.cy }
            loop@ for (a in out.toList()) for (b in out.toList()) {
                if (a === b || b.cy <= a.cy) continue
                val over = min(a.r, b.r) - max(a.l, b.l)
                if (over < 0.5f * min(a.r - a.l, b.r - b.l)) continue
                if (dots(a) && dots(b) && b.t - a.b < 0.45f * h) {
                    join(a, b, "⋮")
                } else if (b.cy - a.cy < 1.7f * h && !dots(a) && !dots(b) && '/' !in a.text && '/' !in b.text && a.text.any { it.isLetterOrDigit() } && b.text.any { it.isLetterOrDigit() } && ruled(ink, a, b)) {
                    fun part(s: String) = if (s.length > 1 && s.any { !it.isLetterOrDigit() }) "($s)" else s
                    join(a, b, part(a.text) + "/" + part(b.text))
                } else continue
                again = true
                break@loop
            }
        }
        return out
    }

    /** خط كسر بين كلمتين: حبر متصل أفقيًا يغطي أعرضهما. */
    private fun ruled(ink: Mat, a: RichWord, b: RichWord): Boolean {
        val l = max(0, min(a.l, b.l).toInt())
        val r = min(ink.cols(), max(a.r, b.r).toInt())
        val top = max(0, a.cy.toInt())
        val end = min(ink.rows(), b.cy.toInt())
        if (r - l < 4 || end - top < 4) return false
        val buf = ByteArray(r - l)
        var from = -1
        for (y in top until end) {
            ink.get(y, l, buf)
            val full = buf.count { it.toInt() != 0 } >= 0.92f * buf.size
            if (full && from < 0) from = y
            if (!full && from >= 0) {
                // قاعدة «2» خط أيضًا، لكنها فوق سطر الكتابة لا تحته
                return y - from <= max(5f, 0.2f * (b.cy - a.cy)) && from >= a.b - 0.21f * (a.b - a.t)
            }
        }
        return false
    }

    private fun filled(ink: Mat, q: Bx): Int {
        val x = max(0, q.l.toInt())
        val y = max(0, q.t.toInt())
        val x2 = min(ink.cols(), q.r.toInt())
        val y2 = min(ink.rows(), q.b.toInt())
        return if (x2 <= x || y2 <= y) 0 else Core.countNonZero(ink.submat(y, y2, x, x2))
    }

    private fun grid(ink: Mat, words: List<RichWord>, box: Bx, l: Float, r: Float, bars: List<Bx>, h: Float): Pair<String, Set<Int>>? {
        val ids = words.indices.filter { box.grow(0.1f * h).has(words[it].cx, words[it].cy) }
        val inner = ArrayList<RichWord>()
        for (k in ids) {
            var t = words[k].text
            // القوس نفسه قُرئ مع ما بجانبه: «[3» و«0]»
            if (words[k].l < l + 0.1f * h) t = t.trimStart('[', '(', '|', '⎡', ' ')
            if (words[k].r > r - 0.1f * h) t = t.trimEnd('.', ',', ' ').trimEnd(']', ')', '|', ' ')
            if (t.isEmpty() || t == "|") continue
            inner.add(words[k].copy(text = t))
        }
        val rows = ArrayList<MutableList<RichWord>>()
        for (w in stacked(ink, inner, h).sortedBy { it.cy }) {
            val row = rows.lastOrNull()?.takeIf { q -> abs(q.map { it.cy }.average() - w.cy) < 0.45f * h }
            if (row != null) row.add(w) else rows.add(mutableListOf(w))
        }
        if (rows.size < 2 || rows.size > 14) return null
        val all = rows.flatten()
        // كلام بين قوسين مرسومين (في مخطط مثلًا) ليس مصفوفة
        if (all.any { MatrixText.wordy(it.text) }) return null
        // أعمدة: فراغ رأسي لا تقطعه كلمة في أي صف
        val spans = all.map { it.l to it.r }.sortedBy { it.first }
        val cuts = ArrayList<Float>()
        var right = spans[0].second
        for ((x, y) in spans) {
            if (x - right > 0.42f * h) cuts.add((right + x) / 2)
            right = max(right, y)
        }
        val cols = cuts.size + 1
        if (cols > 14) return null
        val bar = bars.firstOrNull { b -> b.l > l && b.r < r && b.h > 0.7f * box.h && b.inter(box) > 0.8f * b.area }?.cx
        // قبل أي عمود يقع الخط الفاصل
        val split = bar?.let { b -> cuts.indices.minByOrNull { abs(cuts[it] - b) }?.takeIf { abs(cuts[it] - b) < h } }?.plus(1)
        val cells = rows.map { q ->
            (0 until cols).map { c ->
                val ws = q.filter { w -> cuts.count { w.cx > it } == c }.sortedBy { it.l }
                val sb = StringBuilder()
                for ((k, w) in ws.withIndex()) {
                    if (k > 0 && w.l - ws[k - 1].r > 0.12f * h) sb.append(' ')
                    sb.append(w.text)
                }
                sb.toString().replace(";", ",").trim()
            }
        }
        val filled = cells.sumOf { c -> c.count { it.isNotEmpty() } }
        if (filled < 0.75f * rows.size * cols || cells.any { c -> c.any { it.length > 26 } }) return null
        return MatrixText.write(cells, split) to ids.toSet()
    }

    /**
     * كلمات الصفحة بعد أن تصير كل مصفوفة كلمة واحدة. المصفوفات المتجاورة وما بينها (= و+ و→) في سطر واحد.
     */
    fun fold(ink: Mat, input: List<RichWord>, h: Float): List<RichWord> {
        val (brackets, bars) = shapes(ink, h)
        if (brackets.isEmpty()) return input
        // حرف القوس الكبير مسجّل أعلى من مكانه المرسوم، فيقع وسط كلام السطر الذي فوقه ويقطع كلماته
        val stray = input.filter { w ->
            w.text.length == 1 && w.text[0] in "[]()|" && brackets.any { b ->
                abs(b.box.cx - w.cx) < 0.45f * h && b.box.h > 1.6f * h && w.cy > b.box.t - 1.7f * h && w.cy < b.box.b && min(w.b, b.box.b) - max(w.t, b.box.t) < 0.8f * b.box.h
            }
        }
        val words = if (stray.isEmpty()) input else input.minus(stray.toSet()).groupBy { it.line }.values.flatMap { l ->
            val out = ArrayList<RichWord>()
            for (w in l.sortedBy { it.l }) {
                val p = out.lastOrNull()
                if (p != null && w.l - p.r < 0.05f * h && w.l - p.r > -0.2f * h && p.text.last().isLetter() && w.text.first().isLetter() && abs(p.cy - w.cy) < 0.2f * h &&
                    stray.any { it.line == w.line && it.l < w.r && it.r > p.l }
                ) out[out.lastIndex] = p.copy(text = p.text + w.text, r = max(p.r, w.r)) else out.add(w)
            }
            out
        }
        val found = find(ink, words, brackets, bars, h)
        if (found.isEmpty()) return words
        val gone = found.flatMap { it.inside }.toSet()
        val rest = words.indices.filter { it !in gone }.map { words[it] }.toMutableList()
        var id = words.maxOf { it.line } + 1
        val out = ArrayList<RichWord>()
        val left = found.sortedBy { it.box.t }.toMutableList()
        while (left.isNotEmpty()) {
            // صف واحد من المصفوفات
            val row = arrayListOf(left.removeAt(0))
            var grew = true
            fun near(b: Bx) = row.any { m -> max(b.l - m.box.r, m.box.l - b.r) < 5f * h && abs(b.cy - m.box.cy) < 0.6f * h }
            while (grew) {
                grew = false
                left.firstOrNull { near(it.box) }?.let { row.add(it); left.remove(it); grew = true }
            }
            val line = id++
            // ما حول المصفوفة في وسط ارتفاعها: من سطرها
            var u = Bx.of(row.map { it.box })
            var more = true
            while (more) {
                more = false
                for ((k, w) in rest.withIndex()) if (w.line != line && abs(w.cy - u.cy) < 0.5f * h && max(w.l - u.r, u.l - w.r) < 1.1f * h) {
                    rest[k] = w.copy(line = line)
                    u = Bx(min(u.l, w.l), u.t, max(u.r, w.r), u.b)
                    more = true
                }
            }
            for (m in row) out.add(RichWord(m.text, m.box.l, m.box.t, m.box.r, m.box.b, line, 0, formula = true))
        }
        return rest + out
    }
}

/** صيغة المصفوفة في نص الملخص: «[1 2; 3 4]»، والفاصلة بين الخانات إن كان في خانة فراغ. */
internal object MatrixText {
    class Matrix(val rows: List<List<String>>, /** عدد الأعمدة قبل الخط الفاصل، أو 0. */ val split: Int)

    fun write(cells: List<List<String>>, split: Int?): String {
        val sep = if (cells.all { r -> r.all { it.isNotEmpty() && ' ' !in it && ',' !in it } }) " " else ", "
        return cells.joinToString("; ", "[", "]") { r ->
            if (split == null || split !in 1 until r.size) r.joinToString(sep) else r.take(split).joinToString(sep) + " | " + r.drop(split).joinToString(sep)
        }
    }

    private val word = Regex("(?!(?:sinh|cosh|tanh|sqrt)\\b)\\b\\p{L}{4,}|[\\u0600-\\u06FF]{2,}")

    /** كلام لا خانة مصفوفة. */
    fun wordy(s: String): Boolean = word.containsMatchIn(s)

    private val block = Regex("\\[[^\\[\\];]*(?:;[^\\[\\];]*)+]")

    fun read(s: String): Matrix? {
        if (!block.matches(s) || wordy(s)) return null
        var split = -1
        val sep = if (", " in s || Regex(",\\s*[;|\\]]").containsMatchIn(s)) "," else " "
        val rows = s.substring(1, s.length - 1).split(';').map { r ->
            val halves = r.split('|')
            if (halves.size > 2) return null
            val parts = halves.map { p -> p.trim().split(sep).map { it.trim() }.filter { sep == "," || it.isNotEmpty() } }
            val at = if (halves.size == 2) parts[0].size else 0
            if (split >= 0 && split != at) return null
            split = at
            parts.flatten()
        }
        val n = rows[0].size
        if (rows.size < 2 || n == 0 || rows.any { it.size != n } || rows.all { r -> r.all { it.isEmpty() } } || n == 1 && rows.all { r -> r[0].length > 1 && r[0].all { it.isLetter() } }) return null
        return Matrix(rows, split)
    }

    /** نص فيه مصفوفات إلى قطع: نص عادي أو مصفوفة. null = لا مصفوفة فيه. */
    fun pieces(s: String): List<Any>? {
        if (';' !in s || '[' !in s) return null
        val out = ArrayList<Any>()
        var at = 0
        var found = false
        for (m in block.findAll(s)) {
            val x = read(m.value) ?: continue
            s.substring(at, m.range.first).trim().let { if (it.isNotEmpty()) out.add(it) }
            out.add(x)
            at = m.range.last + 1
            found = true
        }
        if (!found) return null
        s.substring(at).trim().let { if (it.isNotEmpty()) out.add(it) }
        return out
    }
}
