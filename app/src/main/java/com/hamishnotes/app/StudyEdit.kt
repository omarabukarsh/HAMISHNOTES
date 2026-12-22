package com.hamishnotes.app

import org.json.JSONArray
import org.json.JSONObject

/**
 * تعديل الملخص بتعليمات مكتوبة. التعليمات تُفهم بالكود (حذف، استبدال، اختصار، تقسيم، جدول، عناوين، ترجمة، تمييز)،
 * والنموذج يختار الأهم ويقسم الجمل ويكتب العناوين، وكل ناتج منه يُفحص مقابل الملخص. لا تُضاف معلومة.
 */
object StudyEdit {
    enum class Op { DELETE, REPLACE, SHORTEN, SPLIT, TABLE, TITLES, TRANSLATE, BOLD }

    /** [a] الكلمات المقصودة (أو القديمة)، [b] البديل. */
    data class Order(val op: Op, val a: String = "", val b: String = "")

    private const val Q = "[\"«“”»']"
    private fun bare(s: String) = s.trim().trim('"', '«', '»', '“', '”', '\'', '.', '،', ' ').trim()

    private val replace = listOf(
        Regex("^(?:استبدل|بدّل|بدل|غيّر|غير|صحّح|صحح)\\s+(?:كلمة\\s+|عبارة\\s+)?$Q(.+?)$Q\\s+(?:إلى|الى|بكلمة|بعبارة|بـ|ب)\\s*$Q?(.+?)$Q?$"),
        Regex("^(?:استبدل|بدّل|بدل|غيّر|غير|صحّح|صحح)\\s+(?:كلمة\\s+|عبارة\\s+)?(.+?)\\s+(?:إلى|الى|بكلمة|بعبارة|بـ)\\s*(.+)$"),
        Regex("(?i)^(?:replace|change)\\s+$Q?(.+?)$Q?\\s+(?:with|to|by)\\s+$Q?(.+?)$Q?$")
    )
    private val delete = Regex("(?i)^(?:احذف|امسح|أزل|ازل|شيل|delete|remove)\\s+(?:(?:كل|جميع|all|every|the)\\s+)*(?:(?:النقاط|نقاط|النقطة|نقطة|الجمل|الجملة|الأسطر|السطر|قسم|القسم|كلمة|points?|lines?|sections?)\\s+)?(?:(?:التي|الذي)\\s+)?(?:(?:فيها|فيه|تحتوي على|عن|about|containing|with|on)\\s+)?(.+)$")
    private val bold = Regex("(?i)^(?:ميّز|ميز|غمّق|غمق|أبرز|ابرز|bold|highlight)\\s+(?:كلمة\\s+|عبارة\\s+)?(.+)$")
    private val words = listOf(
        Op.TRANSLATE to Regex("(?i)ترجم|translate"),
        Op.TABLE to Regex("(?i)جدول|table"),
        Op.TITLES to Regex("(?i)عنوان|عناوين|\\b(title|heading)s?\\b"),
        Op.SHORTEN to Regex("(?i)اختصر|اختصار|لخّص|لخص|قصّر|قصر|الأهم|\\b(short|shorten|shorter|summari[sz]e|brief)\\b"),
        Op.SPLIT to Regex("(?i)قسّم|قسم الجمل|قسم النقاط|بسّط|بسط|نقاط قصيرة|إلى نقاط|\\b(split|simplif\\w*|bullets?)\\b")
    )

    /** ما طلبه المستخدم، أو قائمة فارغة إن لم يُفهم. عدة أوامر تُفصل بسطر أو «ثم». */
    fun parse(text: String): List<Order> = text.split(Regex("\\n|\\s+ثم\\s+|(?i)\\s+then\\s+")).map { it.trim() }.filter { it.isNotEmpty() }.flatMap { t ->
        for (r in replace) r.find(t)?.let { m -> return@flatMap listOf(Order(Op.REPLACE, bare(m.groupValues[1]), bare(m.groupValues[2]))) }
        delete.find(t)?.let { m -> return@flatMap listOf(Order(Op.DELETE, bare(m.groupValues[1]))) }
        bold.find(t)?.let { m -> return@flatMap listOf(Order(Op.BOLD, bare(m.groupValues[1]))) }
        words.filter { it.second.containsMatchIn(t) }.map { Order(it.first, t) }
    }

    /** قسم من الملخص: عنوانه كما كُتب («# » أو «## ») وأسطره. */
    private class Sec(val head: String?, val lines: List<String>)

    private fun sections(text: String): List<Sec> {
        val out = ArrayList<Sec>()
        var h: String? = null
        var cur = ArrayList<String>()
        for (l in text.lines()) {
            if (l.trim().startsWith("# ") || l.trim().startsWith("## ")) {
                if (h != null || cur.any { it.isNotBlank() }) out.add(Sec(h, cur))
                h = l.trim(); cur = ArrayList()
            } else if (l.isNotBlank()) cur.add(l.trimEnd())
        }
        out.add(Sec(h, cur))
        return out
    }

    private fun name(h: String?) = StudyGen.norm(h?.trimStart('#', ' ') ?: "")
    private fun join(s: List<Sec>) = s.joinToString("\n\n") { (listOfNotNull(it.head) + it.lines).joinToString("\n") }.trim()
    private fun row(l: String) = l.contains(" | ")
    private fun has(l: String, what: String) = " ${StudyGen.norm(what)} " in " ${StudyGen.norm(l)} "

    /**
     * ينفذ أمرًا واحدًا. يعيد الملخص نفسه إن لم يتغير شيء.
     * إن ذُكر في الأمر اسم قسم، فالعمل عليه وحده. [translate] تترجم سطرًا.
     */
    suspend fun apply(text: String, o: Order, gen: StudyGen, onStep: (Float) -> Unit = {}, translate: suspend (String) -> String = { it }): String {
        val all = sections(text)
        if (o.op == Op.REPLACE) return if (o.a.isEmpty()) text else word(o.a).replace(text, Regex.escapeReplacement(o.b))
        if (o.op == Op.BOLD) return if (o.a.isEmpty()) text else text.lines().joinToString("\n") { l ->
            if (l.startsWith("#") || row(l) || "**" in l) l else word(o.a).replace(l) { "**${it.value}**" }
        }
        if (o.op == Op.DELETE) {
            val n = StudyGen.norm(o.a)
            if (n.length < 2) return text
            val byName = all.filter { name(it.head) == n }
            if (byName.isNotEmpty()) return join(all - byName.toSet())
            // رأس الجدول لا يُحذف وحده
            val left = all.map { s -> Sec(s.head, s.lines.filterIndexed { i, l -> !has(l, o.a) || row(l) && (i == 0 || !row(s.lines[i - 1])) }) }
            return join(left.filterIndexed { i, s -> s.lines.isNotEmpty() || all[i].lines.isEmpty() })
        }
        val named = all.filter { s -> name(s.head).let { it.length > 2 && has(o.a, it) } }
        val target = named.ifEmpty { all }.toSet()
        val out = ArrayList<Sec>()
        all.forEachIndexed { k, s ->
            onStep(k / all.size.toFloat())
            out.add(if (s !in target) s else when (o.op) {
                Op.SHORTEN -> Sec(s.head, shorten(s.lines, gen))
                Op.SPLIT -> Sec(s.head, s.lines.flatMap { l -> if (row(l)) listOf(l) else gen.split(l.trim().removePrefix("- ")).map { "- $it" } })
                Op.TABLE -> Sec(s.head, table(s.lines))
                Op.TITLES -> {
                    val body = s.lines.filter { !row(it) }.joinToString("\n") { it.trim().removePrefix("- ").replace("**", "") }
                    // العنوان الذي من المستند يبقى إلا إن سُمّي القسم في الأمر
                    if (body.isBlank() || s.head != null && named.isEmpty()) s else Sec(gen.title(body)?.let { (if (s.head?.startsWith("## ") == true) "## " else "# ") + it } ?: s.head, s.lines)
                }
                else -> Sec(s.head?.let { h -> h.takeWhile { it == '#' } + " " + translate(h.trimStart('#', ' ')) }, s.lines.map { l ->
                    if (row(l)) l.split(" | ").map { translate(it) }.joinToString(" | ") else (if (l.trim().startsWith("- ")) "- " else "") + translate(l.trim().removePrefix("- ").replace("**", ""))
                })
            })
        }
        return join(out)
    }

    /** الكلمة كاملة، لا جزءًا من كلمة أو رقم أطول. */
    private fun word(s: String) = Regex("(?<![\\p{L}\\p{N}]|\\p{N}[.,])" + Regex.escape(s) + "(?![\\p{L}\\p{N}]|[.,]\\p{N})", RegexOption.IGNORE_CASE)

    /** أهم نصف النقاط بكلماتها وترتيبها، والجداول تبقى. */
    private suspend fun shorten(lines: List<String>, gen: StudyGen): List<String> {
        val pts = lines.filter { !row(it) }
        if (pts.size < 3) return lines
        val keep = gen.important(pts.map { it.trim().removePrefix("- ").replace("**", "") }, (pts.size + 1) / 2).map { pts[it] }.toSet()
        return if (keep.isEmpty()) lines else lines.filter { row(it) || it in keep }
    }

    private fun table(lines: List<String>): List<String> {
        val runs = AiStructure.keyedRuns(lines)
        val out = ArrayList<String>()
        var i = 0
        while (i < lines.size) {
            val r = runs.firstOrNull { it.first == i }
            if (r == null) out.add(lines[i++]) else { out.addAll(AiStructure.keyedTable(lines.subList(r.first, r.last + 1)).lines()); i = r.last + 1 }
        }
        return out
    }
}

/** ملاحظة على نقطة من الملخص خالفها مصدر: نص المصدر ورابطه، والتصحيح المقترح إن كان واضحًا. */
data class StudyFix(val point: String, val old: String, val new: String, val quote: String, val title: String, val url: String)

/** مقارنة نقاط الملخص بالمصادر المعتمدة. الحكم للنموذج، ولا يُغيَّر شيء إلا بضغط المستخدم. */
class StudyCheck(private val sources: TrustedSources, private val gen: StudyGen) {
    var agreed = 0
        private set
    var found = 0
        private set

    suspend fun check(topic: String, point: String, passages: (String, String) -> List<Passage> = { t, p -> sources.passages(t, p, 0.6) }): StudyFix? {
        val ps = passages(topic, point).take(3)
        if (ps.isEmpty()) return null
        found++
        var bad: Passage? = null
        for (p in ps) when (gen.verdict(point, p.text)) {
            // لا «خطأ» إن وافق النقطة مصدر آخر
            true -> { agreed++; return null }
            false -> if (bad == null) bad = p
            null -> {}
        }
        val w = bad ?: return null
        val (old, new) = suggest(point, w.text)
        return StudyFix(point, old, new, w.text, w.doc.title, w.doc.url)
    }

    companion object {
        private val num = Regex("(?<![\\p{L}\\p{N}.,])\\p{Nd}+(?:[.,٫]\\p{Nd}+)?")
        private fun value(s: String) = s.map { if (it.isDigit()) Character.digit(it, 10).digitToChar() else if (it == '٫') '.' else it }.joinToString("")

        /** تصحيح واضح: رقم واحد خالف الرقم الوحيد الآخر في المصدر. وإلا فلا اقتراح، ويقرأ المستخدم نص المصدر. */
        fun suggest(point: String, source: String): Pair<String, String> {
            val a = num.findAll(point).map { it.value }.distinctBy { value(it) }.toList()
            val b = num.findAll(source).map { it.value }.distinctBy { value(it) }.toList()
            val bad = a.filter { x -> b.none { value(it) == value(x) } }
            val good = b.filter { x -> a.none { value(it) == value(x) } }
            return if (bad.size == 1 && good.size == 1) bad[0] to good[0] else "" to ""
        }

        /** يضع التصحيح في سطر النقطة وحده، والرقم كاملًا لا جزءًا من رقم أطول. */
        fun apply(text: String, f: StudyFix): String {
            if (f.old.isEmpty()) return text
            val r = Regex("(?<![\\p{Nd}.,])" + Regex.escape(f.old) + "(?![\\p{Nd}]|[.,٫]\\p{Nd})")
            var done = false
            return text.lines().joinToString("\n") { l ->
                if (!done && l.trim().removePrefix("- ") == f.point) { done = true; r.replace(l, Regex.escapeReplacement(f.new)) } else l
            }
        }

        fun toJson(l: List<StudyFix>): String = JSONArray().also { a ->
            l.forEach { a.put(JSONObject().put("p", it.point).put("o", it.old).put("n", it.new).put("q", it.quote).put("t", it.title).put("u", it.url)) }
        }.toString()

        fun fromJson(s: String): List<StudyFix> = JSONArray(s).let { a ->
            List(a.length()) { a.getJSONObject(it) }.map { StudyFix(it.getString("p"), it.getString("o"), it.getString("n"), it.getString("q"), it.getString("t"), it.getString("u")) }
        }
    }
}
