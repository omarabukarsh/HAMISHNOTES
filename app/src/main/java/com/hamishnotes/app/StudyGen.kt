package com.hamishnotes.app

/** نموذج لغوي صغير على الجهاز: سؤال واحد وجواب واحد. */
interface StudyLm {
    fun ask(prompt: String, maxChars: Int): String
}

data class StudyCard(val front: String, val back: String)

/** فرع في الخريطة: فكرة رئيسية وأفكارها الفرعية (وهي نفسها نقاط المراجعة). */
data class StudyTopic(
    val title: String, val points: List<String>, val cards: List<StudyCard>,
    /** كل ما في الجزء كما ظُلّل («كل النقاط» في الخريطة). */
    val all: List<String> = points
)

/**
 * يحوّل النص المظلل وحده إلى نقاط وبطاقات وأفكار. النموذج يقترح، والكود يتحقق:
 * كل رقم وكل كلمة مهمة في الناتج يجب أن تكون في النص، وإلا أُخذت الجملة الأصلية كما هي (أو تُركت البطاقة).
 * لا يعتمد على واجهات أندرويد، فيُختبر كما هو على الحاسوب.
 */
class StudyGen(private val lm: StudyLm) {
    /** قسم: عنوانه من المستند إن وُجد، وجمله أو بنوده. */
    class Section(val heading: String?, val units: List<String>)

    fun run(sections: List<Section>, stop: () -> Boolean = { false }, onStep: (List<StudyTopic>, Float) -> Unit): List<StudyTopic> {
        val jobs = sections.flatMap { s -> chunks(s.units).map { s.heading to it } }
        val out = ArrayList<StudyTopic>()
        for ((i, j) in jobs.withIndex()) {
            if (stop()) break
            // أجزاء القسم الواحد فرع واحد
            val merge = j.first != null && i > 0 && jobs[i - 1].first == j.first
            val t = topic(j.first, j.second, stop)
            if (merge && out.isNotEmpty()) {
                val p = out.removeAt(out.lastIndex)
                out.add(StudyTopic(p.title, (p.points + t.points).distinctBy { norm(it) }, (p.cards + t.cards).distinctBy { norm(it.front) }, p.all + t.all))
            } else out.add(t)
            onStep(out.toList(), (i + 1f) / jobs.size)
        }
        return out
    }

    private fun topic(heading: String?, units: List<String>, stop: () -> Boolean): StudyTopic {
        val text = units.joinToString(" ")
        val points = points(units, text)
        val title = heading ?: title(text) ?: MindMap.quote(points.firstOrNull() ?: text)
        val cards = ArrayList<StudyCard>()
        // قائمة قصيرة تحت عنوانها: بطاقة واحدة تجمعها
        if (heading != null && units.size in 2..7 && units.all { words(it) <= SHORT }) {
            cards.add(StudyCard(heading, units.joinToString("\n") { "• $it" }))
        } else for (p in points) {
            if (stop()) break
            val at = units.indices.maxByOrNull { overlap(p, units[it]) } ?: continue
            card(units, at)?.let { c -> if (cards.none { norm(it.front) == norm(c.front) }) cards.add(c) }
        }
        return StudyTopic(title, points, cards, units.map { tidy(it) })
    }

    private fun title(text: String): String? =
        lm.ask(prompt("title", text), 120).lineSequence().first().trim().trimEnd('.', ':', '،')
            .takeIf { it.length >= 3 && words(it) <= 9 && ground(it, text) >= 0.6 && numbersFrom(it, text) }

    private fun points(units: List<String>, text: String): List<String> {
        // بنود قصيرة: هي نقاط أصلًا
        if (units.size == 1 && words(units[0]) <= 30 || units.all { words(it) <= SHORT }) return units.map { tidy(it) }
        val out = ArrayList<String>()
        for (ln in lm.ask(prompt("points", text), 900).lineSequence()) {
            val p = tidy(ln.trim().removePrefix("- "))
            if (words(p) < 3) continue
            val src = units.maxBy { overlap(p, it) }
            val good = if (ground(p, text) >= 0.8 && numbersFrom(p, text) && negation(p) == negation(src)) p else tidy(src)
            if (out.none { norm(it) == norm(good) || overlap(good, it) > 0.85 }) out.add(good)
            if (out.size == 5) break
        }
        return out.ifEmpty { listOf(tidy(units.maxBy { u -> words(u).coerceAtMost(30) })) }
    }

    private fun card(units: List<String>, at: Int): StudyCard? {
        val ctx = units.subList((at - 2).coerceAtLeast(0), (at + 2).coerceAtMost(units.size)).joinToString(" ")
        val r = lm.ask(prompt("card", ctx) + "\n>> " + units[at], 420).lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (r.size < 2) return null
        val q = r[0]
        val a = tidy(r[1])
        val na = norm(a)
        val ok = q.last() in "?؟" && words(q) >= 3 && na.isNotEmpty() && na in norm(units[at]) && na !in norm(q) &&
            ground(q, ctx) >= 0.7 && numbersFrom(q, ctx)
        return if (ok) StudyCard(q, a) else null
    }

    companion object {
        private const val SHORT = 12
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

        /** الكلمات المهمة بترتيبها. */
        fun terms(s: String): List<String> = content(s)

        private fun content(s: String): List<String> = norm(s).split(' ').filter { it.length > 1 && it !in common }.map { w ->
            prefixes.firstOrNull { w.startsWith(it) && w.length - it.length >= 3 }?.let { w.substring(it.length) } ?: w
        }

        /** نسبة الكلمات المهمة في الناتج الموجودة في النص (بصيغتها أو بجذع قريب). */
        fun ground(out: String, src: String): Double {
            val a = content(out)
            if (a.isEmpty()) return 0.0
            val b = content(src).toSet()
            val stems = b.filter { it.length >= 4 }.map { it.take(4) }.toSet()
            return a.count { it in b || it.length >= 5 && it.take(4) in stems }.toDouble() / a.size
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

        /** أقسام الملخص كما ظلّلها المستخدم: عناوينه تبقى عناوين، ونصوصه وحدها تُرسل إلى النموذج. */
        fun sections(blocks: List<SBlock>): List<Section> {
            val out = ArrayList<Section>()
            var head: String? = null
            var units = ArrayList<String>()
            fun flush() { if (units.isNotEmpty()) out.add(Section(head, units)); units = ArrayList() }
            for (b in blocks) when (b) {
                is SHeading -> { flush(); head = b.text.trim().trimEnd(':', '：') }
                is SPara -> when (b.style) {
                    SStyle.LABEL -> { flush(); head = b.text.trim().trimEnd(':', '：') }
                    SStyle.TAG -> {}
                    else -> units.addAll(sentences(b.text.replace('\n', ' ')).filter { it.any { c -> c.isLetter() } })
                }
                is STable -> {
                    val h = if (b.header && b.rows.size > 1) b.rows[0] else null
                    b.rows.drop(if (h != null) 1 else 0).forEach { r ->
                        val name = r.firstOrNull().orEmpty().replace('\n', ' ').trim()
                        val rest = r.drop(1).mapIndexedNotNull { i, c ->
                            val v = c.replace('\n', ' ').trim()
                            if (v.isEmpty()) null else h?.getOrNull(i + 1)?.takeIf { it.isNotBlank() }?.let { "${it.trim()}: $v" } ?: v
                        }.joinToString("، ".takeIf { Summary.rtl(name) } ?: ", ")
                        val row = if (name.isEmpty()) rest else if (rest.isEmpty()) name else "$name: $rest"
                        if (row.isNotEmpty()) units.add(row)
                    }
                }
                is SImage -> {}
            }
            flush()
            return out
        }
    }
}
