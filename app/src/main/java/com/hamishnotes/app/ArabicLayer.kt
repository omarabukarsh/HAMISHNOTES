package com.hamishnotes.app

import java.text.Normalizer
import kotlin.math.abs

/**
 * نص الملف العربي قد يكون تالفًا من أصله وإن بدت الصفحة سليمة: كلمة مقطوعة («الم ارجع»)، أو حروف حلّت محل غيرها
 * («الخبٌر» و«عمى» بدل «على»)، أو رموز بلا معنى. هنا يُكشف ذلك، وتُوصل الكلمات المقطوعة؛ والباقي يُقرأ من صورة الصفحة.
 */
internal object ArabicLayer {
    private fun letter(c: Char) = c in '\u0620'..'\u064A' && c != '\u0640'
    fun letters(s: String): Int = s.count(::letter)

    /** حروف نادرة أو في غير موضعها: علامة على جدول حروف خاطئ في خط الملف. */
    private val odd = Regex("[\uFFFD\uE000-\uF8FF\u063B-\u063F]|[\u064C\u064D](?=[\u0621-\u064A]{2})|[\u063A-\u064A]\u0640*[ؽؾؿ]|^يف$")

    /** حرف سقط من خط الملف: تطويل كُتب ياءً («المشيييكلات»)، أو «ال» و«هذ» وحدهما. */
    private val hole = Regex("([\u0621-\u064A])\\1\\1|^ال$|^هذ$")

    /** حروف لاتينية ورموز داخل الكلمة العربية («عA»، «اpqماية»)، أو «ى» في وسطها: خط بلا جدول حروف صحيح. */
    private val mixed = Regex("[\u0621-\u064A][A-Za-z@$&%+^#=]|[A-Za-z@$&%+^#=][\u0621-\u064A]|ى[\u0640\u064B-\u0652]*[\u0621-\u064A]")

    private val common = ("من في على إلى الى أن ان عن التي الذي هذا هذه ما لا كان كانت أو او مع بين هو هي ثم كما كل قد لم بعد قبل ذلك تلك حيث إن " +
        "غير منها منه فيه فيها عند خلال أي هناك أكثر و").split(' ').toSet()

    /** أردية بخط نستعليق: قراءة الصور العربية لا تعرفه، فيبقى نص الملف. */
    fun urdu(words: List<OcrWord>): Boolean {
        val ar = words.filter { letters(it.text) > 0 || it.text.any { c -> c in URDU } }
        return ar.size >= 12 && ar.count { w -> w.text.any { it in URDU } } > 0.05f * ar.size
    }

    private const val URDU = "ٹڈڑںےہۓۂ"

    /** جمل تُخزّن رمزًا واحدًا (ﷺ ﷲ) فيعكس مستخرج النص حروفها. */
    private val mirrored = listOf("ملسو هيلع هللا ىلص" to "صلى الله عليه وسلم", "هللا" to "الله", "هلل" to "لله")

    /** «لا» شكل واحد انقلب حرفاه: «اإلنجليزية» و«األول» و«مثاالً». لا كلمة عربية فيها ألفان ثم لام. */
    private val flipped = Regex("ا([اأإآ])ل(?!ل)")

    private val tanwinL = Regex("(?<=[\u0621-\u064A])\u064Bل(?![\u0621-\u0652])")
    private val tanwin = Regex("(?<=[\u0621-\u064A])([\u064B-\u064D])([\u0621-\u0626\u0628-\u064A])(?=ا?(?![\u0621-\u0652]))")
    private val leading = Regex("(?<![\u0621-\u0652])([\u064E-\u0652])([\u0621-\u064A])")

    /** علامة رُسمت قبل حرفها بحرف: «كثيًرا» و«شكًل» و«ُيقرأ». التنوين لا يأتي وسط الكلمة، والحركة لا تسبقها. */
    private fun marks(s: String): String =
        if (s.none { it in '\u064B'..'\u0652' }) s else leading.replace(tanwin.replace(tanwinL.replace(s, "لًا"), "$2$1"), "$2$1")

    fun fix(word: String): String {
        val s = marks(if ('ل' in word) flipped.replace(word, "ال$1") else word)
        if ("هلل" !in s) return s
        var t = s.replace(mirrored[0].first, mirrored[0].second)
        for ((a, b) in mirrored.drop(1)) t = t.split(' ').joinToString(" ") { if (it == a) b else if (it == "و$a") "و$b" else it }
        return t
    }

    private fun joins(c: Char) = letter(c) || c in '\u064B'..'\u0652' || c == '\u0640'

    /** جزآن من كلمة واحدة: لا فراغ مرئيًا بينهما في السطر نفسه. */
    fun glued(right: OcrWord, left: OcrWord): Boolean {
        val gap = right.l - left.r
        val h = minOf(right.b - right.t, left.b - left.t)
        // حرف وحده: يكفي أن يكون الفراغ أضيق بكثير من فراغ الكلمات
        val room = if (minOf(right.text.length, left.text.length) <= 2) 0.12f else 0.04f
        return right.line == left.line && gap < room * h && gap > -0.35f * h && right.text.isNotEmpty() && left.text.isNotEmpty() &&
            joins(right.text.last()) && joins(left.text.first())
    }

    /** خط تتلاصق فيه الكلمات كلها (نستعليق): الفراغ لا يدل على شيء. */
    fun spaced(words: List<OcrWord>): Boolean {
        if (urdu(words)) return false
        val gaps = words.filter { letters(it.text) > 0 }.groupBy { it.line }.values.flatMap { l ->
            l.sortedBy { it.l }.zipWithNext { p, q -> (q.l - p.r) / (q.b - q.t).coerceAtLeast(1e-6f) }
        }.sorted()
        return gaps.isNotEmpty() && gaps[gaps.size * 3 / 4] > 0.15f
    }

    private val inside = Regex("(?<=[\u0621-\u0652])([0-9])\\1*(?=[\u0621-\u0652])")
    private val stray = Regex("(?<=[\u0621-\u0652])[0-9A-Za-z;](?![0-9A-Za-z;])|(?<![0-9A-Za-z;])[A-Za-z;](?=[\u0621-\u0652])")
    private val before = Regex("^[0-9](?=[\u0621-\u0652])")

    /** تطويل وحركات كُتبت أرقامًا ورموزًا («الثقافي77ة» و«معرفيا;») في ملفات وورد المحوّلة: لا رقم وسط كلمة عربية. */
    private fun stretched(words: List<OcrWord>): List<OcrWord> {
        val fill = words.flatMap { w -> inside.findAll(w.text).map { it.groupValues[1] } }.groupingBy { it }.eachCount()
        if (fill.values.none { it >= 3 }) return words
        return words.map { w ->
            if (letters(w.text) == 0) return@map w
            var t = stray.replace(inside.replace(w.text, ""), "")
            // «تربوي|2ا»: قطعة ملاصقة لما قبلها، لا رقم مستقل
            if (before.containsMatchIn(t) && words.any { p -> p !== w && glued(p, w.copy(text = t.drop(1))) }) t = t.drop(1)
            if (t == w.text) w else w.copy(text = t)
        }
    }

    /** يصل الكلمات المقطوعة، ويعيد الجمل المعكوسة. الصفحة السليمة تعود كما هي. */
    fun repair(layer: List<OcrWord>): List<OcrWord> {
        if (layer.none { letters(it.text) > 0 }) return layer
        val words = stretched(layer)
        val join = spaced(words)
        return words.groupBy { it.line }.values.flatMap { l ->
            val fixed = l.map { w -> fix(w.text).let { if (it == w.text) w else w.copy(text = it) } }
            if (!join) return@flatMap fixed
            val out = ArrayList<OcrWord>()
            for (w in fixed.sortedByDescending { it.r }) {
                val p = out.lastOrNull()
                if (p != null && glued(p, w)) out[out.lastIndex] = p.copy(text = (p.text + w.text).replace("\u0640", ""), l = minOf(p.l, w.l), t = minOf(p.t, w.t), b = maxOf(p.b, w.b)) else out.add(w)
            }
            if (out.size == fixed.size) fixed else out.sortedBy { it.l }
        }.let { if (join) across(it) else it }
    }

    /** «با|لعلوم»: قطعتا كلمة وُزّعتا على سطرين لأن في العمود المجاور سطرًا أعلى قليلًا. */
    private fun across(words: List<OcrWord>): List<OcrWord> {
        val out = words.toMutableList()
        var i = 0
        while (i < out.size) {
            val p = out[i]
            val h = p.b - p.t
            val k = if (letters(p.text) == 0) -1 else out.indexOfFirst { q ->
                q.line != p.line && abs(q.t - p.t) < 0.08f * h && abs(q.b - p.b) < 0.08f * h && p.l - q.r < 0.03f * h && p.l - q.r > -0.1f * h && glued(p, q.copy(line = p.line))
            }
            if (k < 0) i++ else {
                val q = out[k]
                out[i] = p.copy(text = p.text + q.text, l = minOf(p.l, q.l))
                out.removeAt(k)
                if (k < i) i--
            }
        }
        return out
    }

    /** حروف مستحيلة في كلمات كثيرة: تالف بلا حاجة إلى مقارنة بالصورة. */
    fun damaged(words: List<OcrWord>): Boolean {
        val ar = words.filter { letters(it.text) > 0 }
        return ar.size >= 12 && ar.count { odd.containsMatchIn(it.text) } > 0.05f * ar.size ||
            ar.size >= 40 && (ar.count { mixed.containsMatchIn(it.text) } > 0.06f * ar.size || ar.count { hole.containsMatchIn(it.text) } > 0.025f * ar.size ||
            // «في» كلها «ف»: الياء الأخيرة ساقطة من خط الملف
            ar.count { it.text == "ف" } >= 2 && ar.none { it.text == "في" })
    }

    /** هل يستحق نص الصفحة العربي مقارنته بصورتها؟ (كلمات موصولة مسبقًا) */
    fun suspicious(words: List<OcrWord>): Boolean {
        val ar = words.filter { letters(it.text) > 0 }
        val n = ar.size
        if (n < 12) return false
        val strange = ar.count { odd.containsMatchIn(it.text) }
        val single = ar.count { w -> w.text.length == 1 && w.text != "و" }
        val known = ar.count { w -> w.text.filter(::letter) in common }
        return strange > 0.03f * n || single > 0.1f * n || n >= 40 && known < 0.07f * n
    }

    private val exactWord = Regex("[\\p{Punct}،؛]*(و?[0-9][0-9.,/%:-]*[\u0621-\u064A/]{0,6}|[A-Za-z][A-Za-z'.@-]*)[\\p{Punct}،؛]*")

    /** رقم أو كلمة إنجليزية في ملف حروفه العربية تالفة: نصها وموضعها في الملف صحيحان. */
    fun exact(s: String): Boolean = exactWord.matches(s)

    private val measured = Regex("^(\\D*[0-9][0-9.,/%:-]*?)([\u0621-\u064A][\u0621-\u064A/]*)(.*)$")

    /** «308.1م» ووحدتها في الصورة «مم»: الرقم من الملف والوحدة من الصورة. */
    fun unit(s: String, seen: String): String {
        val m = measured.find(s) ?: return s
        val (number, unit, tail) = m.destructured
        val got = seen.filter { it in '\u0621'..'\u064A' || it == '/' }.let { if (number.startsWith("و")) it.removePrefix("و") else it }
        return if (got.startsWith(unit) && got.length <= unit.length + 2) number + got + tail else s
    }

    private val thisWord = Regex("^([وفبلك]?)هذ[.،]?$")

    /** «هذه» تسقط هاؤها الأخيرة. */
    fun whole(s: String): String = thisWord.replace(s, "$1هذه")

    private fun plain(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFKC).mapNotNull { c ->
        when (c) {
            'أ', 'إ', 'آ', 'ٱ' -> 'ا'
            'ى', 'ی' -> 'ي'
            'ة' -> 'ه'
            'ک' -> 'ك'
            else -> c.takeIf(::letter)
        }
    }.joinToString("")

    /** تشابه حروف سطرين من 0 إلى 1، بلا مسافات ولا تشكيل. */
    fun similar(a: String, b: String): Float {
        val x = plain(a)
        val y = plain(b)
        if (x.isEmpty() || y.isEmpty()) return 0f
        var p = IntArray(y.length + 1) { it }
        for (i in 1..x.length) {
            val c = IntArray(y.length + 1)
            c[0] = i
            for (j in 1..y.length) c[j] = minOf(c[j - 1] + 1, p[j] + 1, p[j - 1] + if (x[i - 1] == y[j - 1]) 0 else 1)
            p = c
        }
        return 1f - p[y.length] / maxOf(x.length, y.length).toFloat()
    }
}
