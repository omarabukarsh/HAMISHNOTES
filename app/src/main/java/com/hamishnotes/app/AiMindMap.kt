package com.hamishnotes.app

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max

/**
 * MyNotes Pro: خريطة ذهنية من الملخص المرتّب، تُبنى بالكود (دون نموذج، فلا اختلاق):
 * العنوان «# » فرع، والعنوان الفرعي «## » فرع داخله، والنقاط وصفوف الجداول أوراق.
 */
object AiMap {
    class Node(val label: String, val level: Int, val children: MutableList<Node> = ArrayList(), var branch: Int = 0) {
        val id: String get() = "$level:$label"
    }

    /** نص قصير مقروء للعقدة. */
    fun shortLabel(s: String, max: Int = 90): String {
        val t = s.replace("**", "").replace(Regex("^[-•]\\s*"), "").trim()
        return if (t.length <= max) t else t.take(max - 1).trimEnd() + "…"
    }

    /** أقسام الشرح والملاحظات لا تدخل الخريطة: الخريطة نقاط فقط. */
    val EXPLAIN = Regex("(?i)^(شرح|توضيح|ملاحظ|explanation|explain|lecture notes|notes?\\b|figure|شكل)")

    /**
     * النقطة كعبارة مفتاحية قصيرة بلا شرح: يُحذف ما بين الأقواس، ويُقطع عند التعليل («لأن»، because، —)،
     * وتُؤخذ أول جملة؛ والصيغة «مصطلح: قيمة» تبقى بالطرفين.
     */
    fun keyPhrase(s: String, max: Int = 55): String {
        var t = s.replace("**", "").replace(Regex("^[-•]\\s*"), "").trim()
        t = t.replace(Regex("\\s*\\([^)]{0,80}\\)"), "").replace(Regex("\\s*\\[[^\\]]{0,80}\\]"), "")
        val cutters = listOf(" because ", " since ", " which ", " meaning ", " i.e.", " e.g.", " — ", " – ", " لأن", " لان", " حيث ", " أي ", " مثل ", "; ", "؛ ")
        for (c in cutters) {
            val i = t.indexOf(c, ignoreCase = true)
            if (i in 12 until t.length) t = t.substring(0, i)
        }
        val dot = Regex("[.!؟?](\\s|$)").find(t)
        if (dot != null && dot.range.first >= 12) t = t.substring(0, dot.range.first)
        t = t.trim().trimEnd(',', '،', ':', '.')
        return cut(t, max)
    }

    private val TRAIL = setOf("a", "an", "the", "of", "to", "and", "or", "is", "are", "was", "be", "in", "on", "at", "for", "with", "by",
        "from", "as", "that", "which", "it", "its", "they", "their", "this", "these", "those", "but", "so", "when", "if", "than",
        "also", "very", "then", "such", "في", "من", "على", "إلى", "الى", "عن", "و", "أو", "ثم", "أن", "التي", "الذي", "هو", "هي", "مع",
        "لكن", "بل", "له", "لها", "فإن")

    /** نقطة تبدأ بأداة ربط («أو…»، «and…») = جزء من جملة، لا تصلح نقطة في الخريطة. */
    private val CONNECT = setOf("or", "and", "but", "so", "because", "which", "أو", "و", "ثم", "لكن", "بل", "لأن", "حيث")
    fun fragment(p: String): Boolean = p.trim().split(Regex("\\s+")).firstOrNull()?.lowercase()?.trim(',', '،')?.let { it in CONNECT } == true

    /** عبارة قصيرة: حتى maxWords كلمات، تنتهي بكلمة لها معنى (لا «of/the/في»)، والنفي لا يُحذف. */
    fun brief(t0: String, maxWords: Int = 7): String {
        val ws = t0.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        // الرموز (→ = %) لا تُعدّ كلمات
        fun real(w: String) = w.any { it.isLetterOrDigit() }
        if (ws.count { real(it) } <= maxWords) return t0.trim()
        var k = 0
        var n = 0
        while (k < ws.size && n < maxWords) { if (real(ws[k])) n++; k++ }
        while (k > 2 && (!real(ws[k - 1]) || ws[k - 1].lowercase().trim(',', '،', ':', ';', '—', '-', '(') in TRAIL)) k--
        return ws.take(k).joinToString(" ").trimEnd(',', '،', ':', ';', '—', '-', '(', '→', '=', ' ') + "…"
    }

    /** يقص عند حدود الكلمات (لا داخل كلمة). */
    fun cut(t: String, max: Int): String {
        if (t.length <= max) return t
        val head = t.take(max - 1)
        val sp = head.lastIndexOf(' ')
        var ws = (if (sp >= max / 2) head.substring(0, sp) else head).split(' ')
        while (ws.size > 2 && ws.last().lowercase() in TRAIL) ws = ws.dropLast(1)
        return ws.joinToString(" ").trimEnd(' ', ',', '،', ':', ';', '—', '-', '(') + "…"
    }

    /** أهمية النقطة: المظلل مرتين، الأرقام والجرعات، الأدوية المختارة، النفي والتحذير، والآثار الجانبية. */
    fun score(line: String): Int {
        var s = 0
        if (line.contains("**")) s += 6
        if (Regex("\\d").containsMatchIn(line)) s += 2
        // مؤشرات عامة لأي مادة: تعريف، سبب/نتيجة، قاعدة واستثناء، نفي وتحذير، الأهم والأول (ومؤشرات طبية شائعة)
        if (Regex("(?i)\\b(defined? as|refers? to|is called|means|cause[sd]?|result|lead[s]? to|rule|except|must|always|never|not|avoid|only|most|main|key|first|types?|steps?|DOC|drug of choice|first[- ]line|contraindicat|toxic|side effect|adverse|mechanism)\\b|لا |ليس|ممنوع|يجب|دائمًا|فقط|إلا|أهم|أول|أنواع|أسباب|نتيجة|يؤدي|تعريف|يُعرّف|آلية|الأفضل").containsMatchIn(line)) s += 2
        if (line.length < 70) s += 1
        return s
    }

    /**
     * important = true: النقاط المهمة فقط (حتى 4 لكل فرع، وصفوف الجداول بأسماءها وأهم خليتين)، دون أقسام الشرح،
     * وكل نقطة عبارة مفتاحية قصيرة. false: كل ما في الملخص.
     */
    fun parse(title: String, text: String, important: Boolean = true): Node {
        val root = Node(shortLabel(title, 60), 0)
        var h1: Node? = null
        var h2: Node? = null
        var header: List<String>? = null
        var skip1 = false
        var skip2 = false
        // نقاط كل فرع مع درجتها، لاختيار الأهم في النهاية
        val scored = HashMap<Node, MutableList<Pair<Node, Int>>>()
        fun parent(): Node = h2 ?: h1 ?: root
        fun skipping() = important && (skip2 || (skip1 && h2 == null))
        for (raw in text.lines()) {
            val l = raw.trim()
            if (l.isEmpty()) { header = null; continue }
            when {
                l.startsWith("## ") -> {
                    val name = l.removePrefix("## ").trim()
                    skip2 = EXPLAIN.containsMatchIn(name)
                    h2 = if (important && skip2) null else Node(shortLabel(name, 60), 2).also { (h1 ?: root).children.add(it) }
                    header = null
                }
                l.startsWith("# ") -> {
                    val name = l.removePrefix("# ").trim()
                    skip1 = EXPLAIN.containsMatchIn(name)
                    skip2 = false
                    h1 = if (important && skip1) null else Node(shortLabel(name, 60), 1).also { root.children.add(it) }
                    h2 = null
                    header = null
                }
                skipping() -> {}
                l.contains(" | ") -> {
                    val cells = l.replace("**", "").split(" | ").map { it.trim() }
                    if (header == null) header = cells
                    else {
                        // صف جدول: الخلية الأولى ثم البقية «العمود: القيمة»
                        val rest = cells.drop(1).mapIndexedNotNull { k, c ->
                            if (c.isBlank() || c == "—") null
                            else (header?.getOrNull(k + 1)?.let { "$it: " } ?: "") + (if (important) keyPhrase(c, 40) else c)
                        }
                        val node = Node(shortLabel(cells.first(), 60), 3)
                        (if (important) rest.take(2) else rest).forEach { node.children.add(Node(shortLabel(it), 4)) }
                        val par = parent()
                        if (important) scored.getOrPut(par) { ArrayList() }.add(node to (score(l) + 1))
                        else par.children.add(node)
                    }
                }
                else -> {
                    val par = parent()
                    if (important) {
                        val k = keyPhrase(l)
                        if (k.length >= 3) scored.getOrPut(par) { ArrayList() }.add(Node(k, 3) to score(l))
                    } else par.children.add(Node(shortLabel(l), 3))
                }
            }
        }
        if (important) {
            // الأهم أولًا (حتى 4 نقاط و6 صفوف جدول لكل فرع)، مع الحفاظ على ترتيبها في الملخص
            for ((par, items) in scored) {
                val rows = items.filter { it.first.children.isNotEmpty() }
                val points = items.filter { it.first.children.isEmpty() }
                val keepRows = rows.withIndex().sortedByDescending { it.value.second }.take(6).sortedBy { it.index }.map { it.value.first }
                val keepPts = points.withIndex().sortedByDescending { it.value.second }.take(4).sortedBy { it.index }.map { it.value.first }
                val seen = HashSet<String>()
                (keepPts + keepRows).forEach { n -> if (seen.add(n.label.lowercase())) par.children.add(n) }
            }
            // فروع فارغة (بلا نقاط) تُحذف
            fun prune(n: Node) {
                n.children.forEach { prune(it) }
                n.children.removeAll { it.level in 1..2 && it.children.isEmpty() }
            }
            prune(root)
        }
        root.children.forEachIndexed { i, n -> paint(n, i) }
        return root
    }

    fun paintBranch(n: Node, b: Int) = paint(n, b)

    private fun paint(n: Node, b: Int) {
        n.branch = b
        n.children.forEach { paint(it, b) }
    }
}

/**
 * النقاط المهمة للخريطة: لكل قسم حتى 5 عبارات قصيرة. صفوف الجداول والأقسام القصيرة بالكود،
 * والأقسام الأطول يختار النموذج أهم أسطرها، والعبارة تُؤخذ من السطر نفسه بالكود فلا يدخلها ما ليس فيه.
 * تُحفظ، فالقسم الذي لم يتغير لا يُعاد.
 */
object MindMapAi {
    class Sec(val h1: String?, val h2: String?, val body: String)

    var step by mutableStateOf("")
        private set

    /** أقسام الملخص (عنوان، عنوان فرعي، نصه)، دون أقسام الشرح. */
    fun sections(text: String): List<Sec> {
        val out = ArrayList<Sec>()
        var h1: String? = null
        var h2: String? = null
        val buf = StringBuilder()
        fun flush() {
            val skip = listOfNotNull(h1, h2).any { AiMap.EXPLAIN.containsMatchIn(it) }
            if (buf.isNotBlank() && !skip) out.add(Sec(h1, h2, buf.toString().trim()))
            buf.clear()
        }
        for (raw in text.lines()) {
            val l = raw.trim()
            when {
                l.startsWith("## ") -> { flush(); h2 = l.removePrefix("## ").trim() }
                l.startsWith("# ") -> { flush(); h1 = l.removePrefix("# ").trim(); h2 = null }
                l.isNotEmpty() -> buf.append(l).append('\n')
                // سطر فارغ يفصل جدولين متتاليين
                buf.isNotEmpty() -> buf.append('\n')
            }
        }
        flush()
        return out
    }

    private fun file(docId: String) = java.io.File(java.io.File(AppController.appContext.filesDir, "ai/mindmap").also { it.mkdirs() }, "$docId.json")

    private fun load(docId: String): MutableMap<String, String> = try {
        val f = file(docId)
        if (!f.exists()) HashMap() else org.json.JSONObject(f.readText()).let { o -> o.keys().asSequence().associateWith { o.getString(it) }.toMutableMap() }
    } catch (t: Throwable) {
        HashMap()
    }

    /** عقد وُضعت في خريطة المستند من قبل (ما حذفه المستخدم منها لا يعود وحده). */
    fun seen(docId: String): Set<String> = load(docId)[SEEN]?.split(' ')?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()

    fun remember(docId: String, keys: Set<String>) {
        try {
            val m = load(docId)
            m[SEEN] = keys.joinToString(" ")
            file(docId).writeText(org.json.JSONObject(m as Map<*, *>).toString())
        } catch (t: Throwable) {
        }
    }

    private const val SEEN = "#seen"

    private val NUM = Regex("\\d+(?:[.,]\\d+)?")
    private val NEG = Regex("(?i)\\b(not|no|never|without|except|cannot)\\b|(?<![\\p{L}])[وف]?(لا|ليس|ليست|غير|لن|لم|بدون|دون)(?![\\p{L}])")

    /** نقاط صفوف الجداول بالكود: «البند: أهم خلية» (حتى 5 صفوف، الأهم أولًا بترتيبها). */
    fun tablePoints(rows: List<String>): List<String> {
        val out = ArrayList<Pair<String, Int>>()
        var i = 0
        while (i < rows.size) {
            if (!rows[i].contains(" | ")) { i++; continue }
            var j = i
            val n = rows[i].split(" | ").size
            while (j < rows.size && rows[j].contains(" | ") && rows[j].split(" | ").size == n) j++
            // أول صف في كل جدول في الملخص هو رأسه
            for (r in (if (j - i >= 2) i + 1 else i) until j) {
                val c = rows[r].replace("**", "").split(" | ").map { it.trim() }
                val first = c.firstOrNull { it.isNotEmpty() && it != "—" } ?: continue
                val val1 = c.drop(1).firstOrNull { it.isNotEmpty() && it != "—" && it != "-" }
                // البند (حتى 4 كلمات) وأهم خليته باختصار، والعبارة كلها حتى 7 كلمات
                val head = AiMap.brief(AiMap.cut(first, 28), 4)
                val label = if (val1 == null) head else AiMap.brief(head + ": " + AiMap.keyPhrase(val1, 80), 7)
                out.add(label to AiMap.score(rows[r]))
            }
            i = maxOf(j, i + 1)
        }
        return out.withIndex().sortedByDescending { it.value.second }.take(5).sortedBy { it.index }.map { it.value.first }
    }

    /** عبارة بالكود من سطر نقطة. */
    private fun linePoint(l: String): String = AiMap.brief(AiMap.keyPhrase(l.removePrefix("- ").removePrefix("• "), 60), 7)

    /** نقاط بالكود (احتياط): الأعلى درجة، كعبارات مفتاحية. */
    private fun codePoints(lines: List<String>, n: Int = 4): List<String> = lines
        .withIndex().sortedByDescending { AiMap.score(it.value) }.take(n).sortedBy { it.index }
        .map { linePoint(it.value) }.filter { it.length >= 3 }

    /** يبني الخريطة بالنقاط المهمة. */
    suspend fun build(docId: String, title: String, summary: String): AiMap.Node {
        val secs = sections(summary)
        val cache = withContext(Dispatchers.IO) { load(docId) }
        val gen = StudyGen { p, n -> Ai.ask(p, n) }
        val points = ArrayList<List<String>>()
        var changed = false
        secs.forEachIndexed { i, sec ->
            // الأسطر الفارغة تفصل الجداول (أول صف في كل جدول رأسه)
            val all = sec.body.lines().map { it.trim() }
            val text = all.filter { it.isNotEmpty() && !it.contains(" | ") }
            val tablePts = tablePoints(all)
            val key = AiStructure.hash("mm3|${Ai.version}|${sec.h1}|${sec.h2}|${sec.body}")
            val hit = cache[key]
            val textPts: List<String> = when {
                text.isEmpty() -> emptyList()
                hit != null -> hit.lines().filter { it.isNotBlank() }
                // قسم قصير (3 نقاط أو أقل): بالكود دون نموذج
                text.size <= 3 -> text.map { linePoint(it) }.filter { it.length >= 3 }
                !Ai.ready -> codePoints(text)
                else -> {
                    step = L("اختيار النقاط المهمة ${i + 1} من ${secs.size}…", "Picking key points ${i + 1} of ${secs.size}…")
                    val lines = text.map { it.removePrefix("- ").removePrefix("• ").replace("**", "").trim() }
                    val got = gen.important(lines, 5).map { linePoint(lines[it]) }.filter { it.length >= 3 }
                    val fin = if (got.size >= 2) got else codePoints(text)
                    cache[key] = fin.joinToString("\n")
                    changed = true
                    fin
                }
            }
            points.add((textPts.filter { !AiMap.fragment(it) }.take(5) + tablePts).distinctBy { it.lowercase() })
        }
        if (changed) withContext(Dispatchers.IO) { try { file(docId).writeText(org.json.JSONObject(cache as Map<*, *>).toString()) } catch (t: Throwable) {} }
        step = ""
        // الشجرة: عنوان ← عنوان فرعي ← نقاط
        val root = AiMap.Node(AiMap.shortLabel(title, 60), 0)
        val h1Nodes = LinkedHashMap<String?, AiMap.Node>()
        secs.forEachIndexed { i, sec ->
            val pts = points[i]
            if (pts.isEmpty()) return@forEachIndexed
            val b1 = if (sec.h1 == null) root else h1Nodes.getOrPut(sec.h1) { AiMap.Node(AiMap.shortLabel(sec.h1, 60), 1).also { root.children.add(it) } }
            val par = if (sec.h2 == null) b1 else AiMap.Node(AiMap.shortLabel(sec.h2, 60), 2).also { b1.children.add(it) }
            pts.forEach { par.children.add(AiMap.Node(it, 3)) }
        }
        root.children.forEachIndexed { k, n -> AiMap.paintBranch(n, k) }
        return root
    }
}
