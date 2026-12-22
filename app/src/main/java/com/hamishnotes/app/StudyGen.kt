package com.hamishnotes.app

/**
 * ما يعمله نموذج الدراسة المدرَّب: عنوان لنص بلا عنوان، وأهم جمل النص، وسؤال جوابه في جملة معيّنة.
 * النموذج يقترح والكود يتحقق: كل رقم وكل كلمة مهمة يجب أن تكون في النص، وإلا تُرك الاقتراح.
 * لا يعتمد على واجهات أندرويد، فيُختبر كما هو على الحاسوب.
 */
class StudyGen(private val ask: suspend (prompt: String, maxChars: Int) -> String) {

    /** عنوان قصير كلماته من النص، أو null. */
    suspend fun title(text: String): String? =
        ask(prompt("title", chunks(sentences(text)).firstOrNull()?.joinToString(" ") ?: return null), 120).lineSequence().first().trim().trimEnd('.', ':', '،')
            .takeIf { it.length >= 3 && words(it) <= 9 && ground(it, text) >= 0.6 && numbersFrom(it, text) }

    /** أرقام أهم الأسطر بترتيبها: النموذج يكتب النقاط المهمة، وكل نقطة تُعاد إلى السطر الذي أُخذت منه. */
    suspend fun important(lines: List<String>, max: Int): List<Int> {
        val hit = LinkedHashSet<Int>()
        var from = 0
        for (ch in groups(lines)) {
            for (ln in ask(prompt("points", ch.joinToString(" ")), 900).lineSequence()) {
                val p = ln.trim().removePrefix("- ")
                if (words(p) < 2) continue
                val k = ch.indices.maxByOrNull { overlap(p, ch[it]) } ?: continue
                if (overlap(p, ch[k]) >= 0.6) hit.add(from + k)
            }
            from += ch.size
        }
        return hit.take(max).sorted()
    }

    /** بطاقة جوابها منسوخ من الجملة [at]، أو null إن لم تجتز الفحص. */
    suspend fun card(units: List<String>, at: Int): Pair<String, String>? {
        val ctx = units.subList((at - 2).coerceAtLeast(0), (at + 2).coerceAtMost(units.size)).joinToString(" ")
        val r = ask(prompt("card", ctx) + "\n>> " + units[at], 420).lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (r.size < 2) return null
        val q = r[0]
        val a = r[1].trim().trimStart('-', '•', '*', ' ').trimEnd('.', '؛', ' ')
        val na = norm(a)
        val ok = q.last() in "?؟" && words(q) >= 3 && na.isNotEmpty() && " $na " in " ${norm(units[at])} " && na !in norm(q) &&
            asks(q, ctx) && numbersFrom(q, ctx)
        return if (ok) q to a else null
    }

    /** يقسم نقطة طويلة إلى نقاط أقصر. لا تضيع كلمة مهمة ولا رقم ولا نفي، وإلا بقيت كما هي. */
    suspend fun split(line: String): List<String> {
        val src = line.trim().replace("**", "")
        if (words(src) !in 16..70) return listOf(line.trim())
        val parts = ask(prompt("split", src), src.length + 120).lines().map { tidy(it) }.filter { it.isNotEmpty() }
        val all = parts.joinToString(" ")
        val ok = parts.size in 2..5 && parts.all { words(it) >= 3 } && sameWords(all, src) && digits(all) == digits(src) &&
            negative.findAll(all).count() == negative.findAll(src).count()
        return if (ok) parts else listOf(line.trim())
    }

    /** نقاط قصيرة من نص المصدر أو الصفحة: كل نقطة كلماتها وأرقامها منه. */
    suspend fun points(text: String, max: Int): List<String> {
        val out = ArrayList<String>()
        for (ch in chunks(sentences(text))) {
            val src = ch.joinToString(" ")
            for (l in ask(prompt("points", src), 900).lines()) {
                val p = tidy(l)
                if (words(p) < 3 || !numbersFrom(p, src) || ground(p, src) < 0.9) continue
                // النفي كما في الجملة التي أُخذت منها النقطة
                val from = ch.maxByOrNull { overlap(p, it) } ?: continue
                if (negation(p) == negation(from) && out.none { overlap(p, it) > 0.8 }) out.add(p)
            }
            if (out.size >= max) break
        }
        return out.take(max)
    }

    /** هل يوافق المصدر النقطة؟ نعم، لا، أو null = لا يتحدث عنها. لا «نعم» إن كان في النقطة رقم لم يذكره المصدر. */
    suspend fun verdict(point: String, source: String): Boolean? =
        when (ask(prompt("check", source) + "\n>> " + point.replace("**", ""), 20).trim().lowercase()) {
            "yes" -> if (numbersFrom(point, source)) true else null
            "no" -> false
            else -> null
        }

    companion object {
        private const val CHUNK = 110

        /** الصيغة نفسها التي دُرّب عليها النموذج: لا تُغيَّر وحدها. */
        fun prompt(task: String, text: String) = "$task\n$text"

        fun words(s: String) = s.split(' ', '\n').count { it.isNotEmpty() }

        private val marks = Regex("[\\u064B-\\u0652\\u0670\\u0640]")
        private val nonWord = Regex("[^\\p{L}\\p{N}_]+")
        fun norm(s: String): String = marks.replace(s.lowercase(), "").map {
            when (it) { 'أ', 'إ', 'آ', 'ٱ' -> 'ا'; 'ى' -> 'ي'; 'ة' -> 'ه'; else -> it }
        }.joinToString("").replace(nonWord, " ").trim()

        private val common = norm(
            "في من على إلى عن مع أن إن هو هي هذا هذه التي الذي ما كان كانت و أو ثم لا لم قد كل بين بعد قبل عند " +
                "the a an of in on to and or for is are was were by with as at from that this it its be what who when where which how"
        ).split(' ').toSet()
        private val prefixes = listOf("وال", "بال", "كال", "فال", "ال", "لل")

        private fun content(s: String): List<String> = norm(s).split(' ').filter { it.length > 1 && it !in common }.map { w ->
            prefixes.firstOrNull { w.startsWith(it) && w.length - it.length >= 3 }?.let { w.substring(it.length) } ?: w
        }

        /** كلمات السؤال نفسه («كم مدة»، «how long does»): ليست معلومة، فلا يُطلب وجودها في النص. */
        private val asking = norm(
            "كم متى أين كيف لماذا ماذا ما من أي هل بم بماذا اسم عدد مدة نوع سبب معنى تعريف المقصود يسمى تسمى هما هم " +
                "how what when where why who whom whose which do does did done can could should would will has have had long many much often far old name kind type main called happen happens mean there"
        ).split(' ').toSet()

        /** السؤال عمّا في النص: كلماته المهمة منه (بصيغتها أو بجذع قريب). */
        fun asks(q: String, src: String): Boolean {
            val w = content(q).filter { it !in asking }
            if (w.isEmpty()) return false
            val b = content(src)
            return w.count { x -> b.any { it == x || x.length >= 4 && it.length >= 4 && it.take(4) == x.take(4) } } >= w.size * 0.7
        }

        /** نسبة الكلمات المهمة في الناتج الموجودة في النص (بصيغتها أو بجذع قريب). */
        fun ground(out: String, src: String): Double {
            val a = content(out)
            if (a.isEmpty()) return 0.0
            val b = content(src).toSet()
            val stems = b.filter { it.length >= 4 }.map { it.take(4) }.toSet()
            return a.count { it in b || it.length >= 5 && it.take(4) in stems }.toDouble() / a.size
        }

        /** الكلمات المهمة نفسها في النصين (تُقبل واو العطف التي تسقط عند التقسيم). */
        private fun sameWords(a: String, b: String): Boolean {
            fun all(s: String) = content(s).map { if (it.length > 3 && it[0] == 'و') it.substring(1).removePrefix("ال") else it }.toSet()
            val x = all(a)
            val y = all(b)
            return y.all { it in x } && x.count { it !in y } <= (x.size / 8).coerceAtLeast(1)
        }

        private fun overlap(a: String, b: String): Double {
            val x = content(a).toSet()
            return if (x.isEmpty()) 0.0 else x.intersect(content(b).toSet()).size.toDouble() / x.size
        }

        private val num = Regex("\\p{Nd}+")
        private fun digits(s: String) = num.findAll(s).map { m -> m.value.map { Character.digit(it, 10) }.joinToString("") }.toSet()
        fun numbersFrom(out: String, src: String) = digits(src).containsAll(digits(out))

        private val negative = Regex("(?i)\\b(not|no|never|without|cannot|\\w+n't)\\b|(?<!\\p{L})(لا|ليس|ليست|لم|لن|غير|بدون|دون)(?!\\p{L})")
        fun negation(s: String) = negative.containsMatchIn(s)

        private fun tidy(s: String) = s.trim().trimStart('-', '•', '*', ' ').trimEnd('.', '؛', ' ')

        private val end = Regex("[.!?؟…]+[\"”»)]*(?=\\s|$)|\\n+|(?<=[\\u0621-\\u064A\"»)])\\.(?=[\\u0621-\\u064A])")
        private val abbr = Regex("(?:\\b(?:e\\.g|i\\.e|Dr|Mr|Mrs|Ms|St|vs|etc|Fig|No|U\\.S|Inc|al|approx)|\\b[A-Za-z]|(?<!\\p{L})[\\u0621-\\u064A]|\\d)$")

        /** جمل النص، دون القطع عند الاختصارات والأرقام. */
        fun sentences(t: String): List<String> {
            val out = ArrayList<String>()
            var st = 0
            for (m in end.findAll(t)) {
                val stop = m.range.last + 1
                if (m.value[0] == '.' && stop < t.length && t[stop] != '\n' && abbr.containsMatchIn(t.substring(st, m.range.first))) {
                    val year = t[m.range.first - 1].isDigit() && t.substring(stop).trimStart().firstOrNull()?.isLetter() == true
                    if (!year) continue
                }
                t.substring(st, stop).trim().let { if (it.isNotEmpty()) out.add(it) }
                st = stop
            }
            if (st < t.length) t.substring(st).trim().let { if (it.isNotEmpty()) out.add(it) }
            return out
        }

        /** أجزاء بحجم مناسب للنموذج، والجملة الطويلة جدًا تُقطع عند فاصلة. */
        fun chunks(units: List<String>): List<List<String>> {
            val out = ArrayList<List<String>>()
            var cur = ArrayList<String>()
            var n = 0
            for (u in units.flatMap { split(it) }) {
                val w = words(u)
                if (cur.isNotEmpty() && n + w > CHUNK) { out.add(cur); cur = ArrayList(); n = 0 }
                cur.add(u)
                n += w
            }
            if (cur.isNotEmpty()) out.add(cur)
            return out
        }

        private fun split(u: String): List<String> {
            if (words(u) <= CHUNK) return listOf(u)
            val ws = u.split(' ', '\n').filter { it.isNotEmpty() }
            val out = ArrayList<String>()
            var i = 0
            while (i < ws.size) {
                var j = (i + CHUNK).coerceAtMost(ws.size)
                if (j < ws.size) (j - 1 downTo i + CHUNK / 2).firstOrNull { ws[it].last() in ",،;؛:" }?.let { j = it + 1 }
                out.add(ws.subList(i, j).joinToString(" "))
                i = j
            }
            return out
        }

        /** مجموعات أسطر كاملة بحجم الجزء (السطر لا يُقطع، فتبقى أرقامه). */
        private fun groups(lines: List<String>): List<List<String>> {
            val out = ArrayList<List<String>>()
            var cur = ArrayList<String>()
            var n = 0
            for (l in lines) {
                val w = words(l)
                if (cur.isNotEmpty() && n + w > CHUNK) { out.add(cur); cur = ArrayList(); n = 0 }
                cur.add(l)
                n += w
            }
            if (cur.isNotEmpty()) out.add(cur)
            return out
        }
    }
}
