package com.hamishnotes.app

import kotlin.math.max
import androidx.compose.ui.graphics.toArgb

/**
 * بنية الملخص: عناوين وفقرات وجداول، دون أسماء الصفحات.
 * يستخدمها درج «ملخصات» وتصدير PDF معًا حتى يظهر الملخص بنفس الشكل في الاثنين.
 */
sealed interface SBlock {
    /** التمييزات التي جاء منها هذا الجزء (للانتقال إلى موضعها). */
    val marks: List<TextMark>
    /** مفتاح ثابت للجزء (أول تمييز + رقمه) تُربط به تعديلات المستخدم. */
    val key: String
}

/** level: 1 عنوان، 2 عنوان فرعي. */
data class SHeading(
    val text: String, override val marks: List<TextMark>, override val key: String = "", val level: Int = 1
) : SBlock

/** TEXT نص، ITEM بند قائمة، LABEL عنوان صغير يسبق شرحه، TAG شارة مثل «HY». */
enum class SStyle { TEXT, ITEM, LABEL, TAG }

/**
 * فقرة؛ emphasis = أجزاء تظهر بخط عريض وتظليل (نص ظُلّل مرتين).
 * marker = علامة البند (• أو 1. أو ←) ولا يحتويها text، و level مستواه.
 */
data class SPara(
    val text: String,
    val emphasis: List<String>,
    override val marks: List<TextMark>,
    override val key: String = "",
    val style: SStyle = SStyle.TEXT,
    val level: Int = 0,
    val marker: String = ""
) : SBlock {
    /** النص كما يُنسخ: بعلامته ومستواه. */
    val full: String get() = "    ".repeat(level) + (if (marker.isEmpty()) "" else "$marker ") + text
}

/** header = الصف الأول عناوين أعمدة. */
data class STable(
    val rows: List<List<String>>,
    override val marks: List<TextMark>,
    override val key: String = "",
    val header: Boolean = true,
    /** «مرتّب»: نقاط الخلية كل واحدة في سطر، والعمود الأول عريض. */
    val tidy: Boolean = false
) : SBlock

/** صورة قُصت من الصفحة. width = ما أخذته من عرض الصفحة (0..1). */
data class SImage(
    val file: String, val aspect: Float, val width: Float, val free: Boolean,
    override val marks: List<TextMark>, override val key: String = ""
) : SBlock

/** سطر داخل خلية جدول. */
class CellLine(val marker: String, val text: String, val tag: Boolean)

/**
 * جدول من صنع المستخدم أو جدول عدّله.
 *  keys    الأجزاء التي يضمها (تختفي من مكانها ويظهر الجدول مكان أولها)
 *  cols    عدد الأعمدة عند توزيع النصوص المختارة (0 = كل نص صف بخلاياه)
 *  oneRow  (قديم) كل النصوص في صف واحد
 *  rows    محتوى عدّله المستخدم يدويًا في محرر الجدول (إن وُجد يُعرض كما هو)
 */
data class TableGroup(
    val id: String,
    val keys: List<String>,
    val oneRow: Boolean = false,
    val cols: Int = 0,
    val rows: List<List<String>>? = null,
    val header: Boolean = true
)

/**
 * تعديلات المستخدم على الملخص، تُطبَّق فوق الترتيب التلقائي (الذي يبقى يعمل كما هو):
 *  order  ترتيب يدوي للأجزاء
 *  kinds  "h" عنوان، "p" نص عادي
 *  tables جداول من أجزاء مختارة
 */
data class SummaryEdits(
    val order: List<String> = emptyList(),
    val kinds: Map<String, String> = emptyMap(),
    val tables: List<TableGroup> = emptyList(),
    /** الخريطة الذهنية (لا تؤثر على عرض الملخص). */
    val map: MapEdits = MapEdits()
) {
    /** تعديلات على الملخص نفسه (الخريطة لا تُحسب). */
    fun isEmpty(): Boolean = order.isEmpty() && kinds.isEmpty() && tables.isEmpty()
}

object Summary {
    private const val TERMINAL = ".!?؟…"

    private sealed interface Piece
    private class PHeading(val text: String, val level: Int) : Piece
    private class PTable(val rows: List<List<String>>) : Piece
    /** verbatim: معادلة أو أسهم أو بند قائمة؛ يظهر كما هو دون دمج ولا تنظيف. level = مستوى البند. */
    private class PPara(val text: String, val verbatim: Boolean = false, val level: Int = 0) : Piece

    /** يقرأ صيغة نص التمييز: فقرات بسطر فارغ، "# " عنوان، " | " بين خلايا الجدول. */
    private fun parse(text: String): List<Piece> {
        val out = ArrayList<Piece>()
        for (raw in text.replace("\r", "").split(Regex("\\n\\s*\\n"))) {
            val lines = raw.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) continue
            when {
                lines[0][0] == RichText.VERBATIM -> {
                    val pad = lines[0].drop(1).takeWhile { it == ' ' }.length
                    out.add(PPara(lines.joinToString("\n").replace(RichText.VERBATIM.toString(), "").trim(), true, pad / 2))
                }
                lines[0].startsWith("# ") || lines[0].startsWith("## ") -> {
                    out.add(PHeading(lines[0].trimStart('#').trim(), if (lines[0][1] == '#') 2 else 1))
                    if (lines.size > 1) out.add(PPara(lines.drop(1).joinToString("\n")))
                }
                lines.all { it.contains('|') } ->
                    out.add(PTable(lines.map { l -> l.split('|').map { it.replace(RichText.VERBATIM.toString(), "").trim() } }))
                else -> out.add(PPara(lines.joinToString("\n")))
            }
        }
        return out
    }

    private fun norm(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    private fun words(s: String) = s.split(' ').count { w -> w.any { it.isLetterOrDigit() } }

    private const val DOTS = "•●▪◦■○‣➢✓✔"
    private val marked = Regex("^([$DOTS·*\\-–—→➔]|\\(?\\d{1,2}[.)]|\\(?\\p{L}[.)])(?:\\s+(?=\\S)|(?<=\\d[.)])(?=\\p{L}{2}))")
    private val dotted = Regex("^[$DOTS]\\s")
    private val inline = Regex("\\s+(?=[$DOTS]\\s)")
    private val tag = Regex("(?:OSOS |Very )?HY", RegexOption.IGNORE_CASE)
    private val tailTag = Regex("\\s+((?:OSOS |Very )?HY)$")
    private val rights = Regex("(?i)حقوق.{0,12}(محفوظ|النشر)|©|copyright|all rights reserved")
    private val link = Regex("(?i)(https?://|www\\.|\\b[\\w-]+\\.(com|net|org|edu|ly)\\b)")

    /** كلمة لا تنتهي بها جملة: ما بعدها يكملها. */
    private val open = setOf(
        "a", "an", "the", "of", "to", "in", "for", "with", "and", "or", "by", "from", "at", "on", "as", "is", "are", "that", "which", "than", "into",
        "من", "إلى", "على", "في", "عن", "أو", "التي", "الذي", "أن", "مع", "بين", "هو", "هي", "ثم"
    )

    /** يبدأ بحرف صغير من كلمة عادية (لا pH ولا mRNA). */
    private fun lowerStart(s: String): Boolean {
        val w = s.trimStart('(', '"', '“').substringBefore(' ')
        return w.isNotEmpty() && w[0].isLowerCase() && w.drop(1).none { it.isUpperCase() || it.isDigit() } && !marked.containsMatchIn(s)
    }

    /** هل النص التالي بقية جملة السابق؟ الشك = لا، فيبقى كل منهما في سطره. */
    private fun continues(prev: String, next: String): Boolean {
        val p = prev.trimEnd()
        val end = p.lastOrNull() ?: return false
        if (end in TERMINAL || end == ':' || end == '：' || marked.containsMatchIn(next)) return false
        return lowerStart(next) || end == ',' || end == '،' || p.substringAfterLast(' ').lowercase() in open
    }

    private fun emphasisOf(m: TextMark, text: String): List<String> =
        if (m.level >= 2) listOf(text) else m.emphasis.map { it.trim().replace(marked, "") }

    /** اتجاه النص: عربي إن غلبت حروفه. */
    fun rtl(text: String): Boolean {
        val ar = text.count { RichText.isArabic(it) && it.isLetter() }
        return ar > 0 && ar * 2 >= text.count { it.isLetter() && !RichText.isArabic(it) }
    }

    private class Part(val text: String, val style: SStyle, val level: Int = 0, val marker: String = "", val flow: Boolean = false)

    /** بند قائمة: علامته، ونقاطه أو أسهمه الداخلية تحته. */
    private fun item(text: String, level: Int): List<Part> {
        val mark = marked.find(text)
        val body = if (mark == null) text else text.substring(mark.range.last + 1)
        val own = mark?.groupValues?.get(1) ?: ""
        val sub = level + if (mark == null) 0 else 1
        val dots = body.split(inline)
        val out = ArrayList<Part>()
        for ((i, d) in dots.withIndex()) {
            val m = if (i == 0) null else marked.find(d)
            val t = if (m == null) d else d.substring(m.range.last + 1)
            val steps = t.split(Regex("\\s+→\\s+"))
            // «مثل: → أ → ب»: الأسهم هنا نقاط تحت الجملة، لا تتابع
            val list = steps.size > 1 && steps[0].endsWith(':')
            val marker = if (i == 0) own else m?.groupValues?.get(1) ?: "•"
            val lv = if (i == 0) level else sub
            out.add(Part(if (list) steps[0] else t, if (marker.isEmpty()) SStyle.TEXT else SStyle.ITEM, lv, marker, marker.isEmpty() && steps.size > 1))
            if (list) steps.drop(1).forEach { out.add(Part(it, SStyle.ITEM, lv + 1, "→")) }
        }
        return out
    }

    /** فقرة عادية إلى أجزائها: عناوين صغيرة وشرحها وبنودها. الأسطر المقطوعة تعود إلى جملتها. */
    private fun parts(text: String): List<Part> {
        val segs = ArrayList<String>()
        val rows = text.split('\n').map { it.trimStart(RichText.VERBATIM).trim() }
        // كل سطر قصير ويبدأ بحرف كبير: أسطر مستقلة لا جملة ملتفة
        val list = rows.size >= 3 && rows.all { it.firstOrNull()?.isUpperCase() == true && words(it) <= 8 }
        for (ln in text.split('\n')) {
            val hard = ln.startsWith(RichText.VERBATIM)
            val t = ln.replace(RichText.VERBATIM.toString(), "").trim()
            if (t.isEmpty()) continue
            val prev = segs.lastOrNull()
            when {
                prev == null || dotted.containsMatchIn(t) || tag.matches(t) || tag.matches(prev) -> segs.add(t)
                prev.endsWith(':') && words(prev) <= 6 && '\n' !in prev -> segs.add(t)
                (hard || list || t.endsWith(':') && words(t) <= 4 && t[0].isUpperCase()) && !continues(prev, t) -> segs.add(t)
                else -> segs[segs.lastIndex] = "$prev\n$t"
            }
        }
        val out = ArrayList<Part>()
        for ((i, raw) in segs.withIndex()) {
            val t = TextTidy.clean(raw, keepWords = true)
            if (t.isEmpty()) continue
            val n = words(t)
            when {
                tag.matches(t) -> out.add(Part(t, SStyle.TAG))
                marked.containsMatchIn(t) -> out += item(t, 0)
                t.endsWith(':') && n <= 6 && !lowerStart(t) -> out.add(Part(t, SStyle.LABEL))
                i == 0 && segs.size > 1 && n in 1..5 && t.last().isLetterOrDigit() && !lowerStart(t) && '→' !in t -> out.add(Part(t, SStyle.LABEL))
                else -> out += item(t, 0)
            }
        }
        return out
    }

    /** أسطر خلية الجدول: كل نقطة في سطر، والشارة وحدها. */
    fun cellLines(cell: String): List<CellLine> {
        val t = tailTag.find(cell)
        val body = if (t == null) cell else cell.substring(0, t.range.first)
        val out = body.trim().split(inline).filter { it.isNotBlank() }.mapTo(ArrayList()) { s ->
            val m = if (dotted.containsMatchIn(s)) marked.find(s) else null
            if (m == null) CellLine("", s.trim(), tag.matches(s.trim())) else CellLine("•", s.substring(m.range.last + 1).trim(), false)
        }
        if (t != null) out.add(CellLine("", t.groupValues[1], true))
        return out
    }

    /** تذييل الصفحات: رابط أو نص صغير في آخر التمييز يتكرر في ثلاث صفحات فأكثر، أو رقم الصفحة نفسه. */
    private fun footers(all: List<Pair<TextMark, List<Piece>>>): (TextMark, Int, Piece) -> Boolean {
        fun key(p: Piece): String? = (p as? PPara)?.takeIf { !it.verbatim && words(it.text) <= 8 }?.text?.trim()?.takeIf { !tag.matches(it) }
        val pages = HashMap<String, HashSet<Int>>()
        val shift = HashMap<Int, HashSet<Int>>()
        // سطر أخير عادي يتكرر في صفحات قليلة قد يكون معلومة (تسمية في مخطط): لا يُخفى إلا إن كان في ربع الصفحات على الأقل
        val many = max(3, (all.map { it.first.page }.distinct().size + 3) / 4)
        fun known(k: String) = link.containsMatchIn(k) || rights.containsMatchIn(k)
        for ((m, ps) in all) for ((i, p) in ps.withIndex()) {
            val k = key(p) ?: continue
            if (i == ps.lastIndex || known(k)) pages.getOrPut(k) { HashSet() }.add(m.page)
            if (k.length <= 4) k.toIntOrNull()?.let { shift.getOrPut(it - m.page) { HashSet() }.add(m.page) }
        }
        return { m, i, p ->
            val k = key(p)
            val last = i == all.first { it.first === m }.second.lastIndex
            k != null && ((pages[k]?.size ?: 0) >= (if (known(k)) 3 else if (last) many else Int.MAX_VALUE) ||
                k.length <= 4 && k.toIntOrNull()?.let { (shift[it - m.page]?.size ?: 0) >= 3 } == true)
        }
    }

    /**
     * @param tidy true = مرتّب: عناوين وبنود بمستوياتها وجداول واضحة، والأسطر المقطوعة تعود إلى جملها، بكلمات الصفحة نفسها
     *             (لا يُحذف إلا تذييل يتكرر في الصفحات، والمكرر بين تمييزين في الصفحة نفسها يُجمع كنص مهم).
     *             false = كما التُقط: كل تمييز كما هو (مع العناوين والجداول).
     */
    fun build(marksInOrder: List<TextMark>, tidy: Boolean): List<SBlock> {
        val parsed = marksInOrder.map { it to parse(it.text) }
        return if (tidy) tidy(parsed) else raw(parsed)
    }

    // مفتاح ثابت: الوضع + التمييز + رقم الجزء داخل نصه (لا يتغير بدمج أجزاء أخرى)
    private fun imageOf(m: TextMark, mode: String): SImage? =
        m.image?.let { SImage(it.file, it.aspect, it.box.r - it.box.l, it.free, listOf(m), "i:$mode:${m.id}") }

    private fun raw(parsed: List<Pair<TextMark, List<Piece>>>): List<SBlock> = parsed.flatMap { (m, pieces) ->
        imageOf(m, "r")?.let { listOf(it) } ?: pieces.mapIndexed { pi, p ->
            val key = "r:${m.id}#$pi"
            when (p) {
                is PHeading -> SHeading(p.text, listOf(m), key)
                is PTable -> STable(p.rows, listOf(m), key)
                is PPara -> p.text.replace(RichText.VERBATIM.toString(), "").replace("\n", " ").trim().let { t ->
                    SPara(t, if (m.level >= 2) listOf(t) else m.emphasis, listOf(m), key)
                }
            }
        }
    }

    private fun tidy(parsed: List<Pair<TextMark, List<Piece>>>): List<SBlock> {
        val out = ArrayList<SBlock>()
        val seen = HashMap<String, Int>() // نص مطبَّع ← موضع الفقرة في out
        val flows = HashSet<String>() // «أ → ب»: لا يُلصق بها ما بعدها
        val footer = footers(parsed)
        for ((m, pieces) in parsed) {
            imageOf(m, "t")?.let { out.add(it); continue }
            var fresh = true // أول جزء من هذا التمييز
            for ((pi, p) in pieces.withIndex()) {
                val key = "t:${m.id}#$pi"
                if (footer(m, pi, p)) continue
                when (p) {
                    is PHeading -> {
                        val t = TextTidy.clean(p.text, keepWords = true)
                        val last = out.lastOrNull()
                        if (last is SHeading && norm(last.text) == norm(t)) continue
                        out.add(SHeading(t, listOf(m), key, p.level))
                    }
                    is PTable -> {
                        // صف أول بخلية واحدة هو عنوان الجدول
                        var rows = p.rows
                        if (rows.size > 2 && rows[0].count { it.isNotBlank() } == 1 && rows[1].count { it.isNotBlank() } > 1) {
                            out.add(SPara(rows[0].first { it.isNotBlank() }, emptyList(), listOf(m), "$key.c", SStyle.LABEL))
                            rows = rows.drop(1)
                        }
                        out.add(STable(rows, listOf(m), key, tidy = true))
                    }
                    is PPara -> {
                        val ps = if (p.verbatim) item(p.text, p.level) else parts(p.text)
                        val next = pieces.getOrNull(pi + 1)
                        for ((k, q) in ps.withIndex()) {
                            val id = if (k == 0) key else "$key.$k"
                            val last = out.lastOrNull()
                            // سطر قصير تحت عنوان الصفحة مباشرة: عنوان فرعي
                            if (!fresh && k == 0 && ps.size == 1 && q.style == SStyle.TEXT && !p.verbatim && next != null && last is SHeading && last.level == 1 &&
                                words(q.text) in 1..6 && q.text.last().let { it.isLetterOrDigit() || it == ')' } && q.text.any { it.isLetter() } && !lowerStart(q.text)
                            ) {
                                out.add(SHeading(q.text, listOf(m), id, 2))
                                continue
                            }
                            // نفس النص ظُلّل مرتين في الصفحة: لا نكرره، بل نجعله مهمًا (وفي صفحة أخرى له سياقه فيبقى)
                            val same = q.marker + if (p.verbatim) q.text else norm(q.text)
                            val dup = seen[same]?.let { out[it] as SPara }
                            if (dup != null && (words(q.text) >= 4 || p.verbatim) && dup.marks.all { it.id != m.id && it.page == m.page }) {
                                out[seen.getValue(same)] = dup.copy(emphasis = (dup.emphasis + q.text).distinct(), marks = dup.marks + m)
                                continue
                            }
                            // المعادلة في سطرها دائمًا
                            val joins = !p.verbatim && q.style == SStyle.TEXT || q.style == SStyle.LABEL && !q.text.endsWith(':')
                            if (k == 0 && joins && last is SPara && last.key !in flows && !q.flow &&
                                (last.style == SStyle.ITEM || last.style == SStyle.TEXT && words(last.text) >= 3) && continues(last.text, q.text)
                            ) {
                                out[out.lastIndex] = last.copy(
                                    text = "${last.text} ${q.text}",
                                    emphasis = (last.emphasis + emphasisOf(m, q.text)).distinct(),
                                    marks = (last.marks + m).distinctBy { it.id }
                                )
                                seen.values.remove(out.lastIndex)
                                continue
                            }
                            // سطر قصير قبل قائمة نقاطه: عنوانها
                            val leads = ps.size == 1 && !p.verbatim && q.style == SStyle.TEXT && words(q.text) in 1..5 && q.text.last().isLetterOrDigit() &&
                                q.text.any { it.isLetter() } && !lowerStart(q.text) && next is PPara && next.verbatim && marked.containsMatchIn(next.text)
                            out.add(SPara(q.text, emphasisOf(m, q.text), listOf(m), id, if (leads) SStyle.LABEL else q.style, q.level, q.marker))
                            if (q.flow || p.verbatim && q.marker.isEmpty()) flows.add(id)
                            seen[same] = out.lastIndex
                        }
                    }
                }
                fresh = false
            }
        }
        return out
    }

    private fun withKey(b: SBlock, k: String): SBlock = when (b) {
        is SHeading -> b.copy(key = k)
        is SPara -> b.copy(key = k)
        is STable -> b.copy(key = k)
        is SImage -> b.copy(key = k)
    }

    private fun tableText(t: STable): String =
        t.rows.joinToString("; ") { r -> r.filter { it.isNotBlank() }.joinToString(" — ") }

    private fun cellsOf(text: String): List<String> =
        if (text.contains('|')) text.split('|').map { it.trim() } else listOf(text)

    /** الملخص كما يُعرض: البناء التلقائي ثم تعديلات المستخدم. */
    fun view(marksInOrder: List<TextMark>, tidy: Boolean, edits: SummaryEdits): List<SBlock> {
        // المفاتيح تُعطى في build وتتضمن الوضع («مرتّب» أو «كما التُقط»)، فتعديلات كل وضع مستقلة
        var list: List<SBlock> = build(marksInOrder, tidy)
        if (edits.isEmpty()) return list

        // 1) عنوان / نص عادي
        list = list.map { b ->
            when (edits.kinds[b.key]) {
                "h" -> when (b) {
                    is SPara -> SHeading(b.text, b.marks, b.key)
                    is STable -> SHeading(tableText(b), b.marks, b.key)
                    else -> b
                }
                "p" -> when (b) {
                    is SHeading -> SPara(b.text, emptyList(), b.marks, b.key)
                    is STable -> SPara(tableText(b), emptyList(), b.marks, b.key)
                    else -> b
                }
                else -> b
            }
        }

        // 2) جداول المستخدم
        for (g in edits.tables) {
            val keySet = g.keys.toSet()
            val members = g.keys.mapNotNull { k -> list.firstOrNull { it.key == k } }
            if (members.isEmpty()) continue
            val rows = ArrayList<List<String>>()
            if (g.rows != null) {
                rows.addAll(g.rows)
            } else {
                val texts = ArrayList<String>()
                for (m in members) {
                    when (m) {
                        is STable -> rows.addAll(m.rows)
                        is SHeading -> texts.add(m.text)
                        is SPara -> texts.add(m.text)
                        is SImage -> {}
                    }
                }
                when {
                    g.cols > 0 -> texts.chunked(g.cols).forEach { r -> rows.add(r + List(g.cols - r.size) { "" }) }
                    g.oneRow -> if (texts.isNotEmpty()) rows.add(texts)
                    else -> texts.forEach { rows.add(cellsOf(it)) }
                }
            }
            val table = STable(
                rows, members.flatMap { it.marks }.distinctBy { it.id }, "g:" + g.id, g.header
            )
            val out = ArrayList<SBlock>()
            var placed = false
            for (b in list) {
                if (b.key in keySet) {
                    if (!placed) {
                        out.add(table)
                        placed = true
                    }
                } else {
                    out.add(b)
                }
            }
            list = out
        }

        // 3) الترتيب اليدوي: الأجزاء المرتبة يدويًا بترتيبها، والجديدة تبقى بعد الجزء الذي سبقها تلقائيًا
        if (edits.order.isNotEmpty()) {
            val rank = HashMap<String, Int>()
            edits.order.forEachIndexed { i, k -> rank[k] = i }
            var last = -1.0
            var step = 0
            val weighted = list.map { b ->
                val r = rank[b.key]
                val v = if (r != null) {
                    last = r.toDouble()
                    step = 0
                    last
                } else {
                    step++
                    last + step * 1e-4
                }
                v to b
            }
            list = weighted.sortedBy { it.first }.map { it.second }
        }
        return list
    }

    /**
     * الملخص للعرض والحفظ: تصفية بلون واحد (filter) أو تجميع حسب اللون، كل لون قسم بعنوان تصنيفه.
     */
    fun display(
        marksInOrder: List<TextMark>,
        tidy: Boolean,
        edits: SummaryEdits,
        filter: Int?,
        byColor: Boolean,
        labelOf: (androidx.compose.ui.graphics.Color) -> String
    ): List<SBlock> {
        val marks = if (filter == null) marksInOrder
        else marksInOrder.filter { argbOf(it.color) == filter }
        if (!byColor) return view(marks, tidy, edits)
        val out = ArrayList<SBlock>()
        val colors = LinkedHashMap<Int, androidx.compose.ui.graphics.Color>()
        marks.forEach { colors.putIfAbsent(argbOf(it.color), it.color) }
        for ((argb, col) in colors) {
            val sub = marks.filter { argbOf(it.color) == argb }
            val blocks = view(sub, tidy, edits)
            if (blocks.isEmpty()) continue
            out.add(SHeading(labelOf(col), emptyList(), "lbl:$argb"))
            out.addAll(blocks)
        }
        return out
    }

    fun argbOf(c: androidx.compose.ui.graphics.Color): Int = c.toArgb()

    /** نطاقات الأجزاء المهمة داخل نص الفقرة (بدون حساسية لحالة الأحرف). */
    fun emphasisRanges(text: String, emphasis: List<String>): List<IntRange> {
        if (emphasis.isEmpty()) return emptyList()
        val out = ArrayList<IntRange>()
        for (e in emphasis) {
            val key = e.trim().trimEnd { it in TERMINAL }
            if (key.length < 2) continue
            var from = 0
            while (true) {
                val i = text.indexOf(key, from, ignoreCase = true)
                if (i < 0) break
                out.add(i until i + key.length)
                from = i + key.length
            }
        }
        return out.sortedBy { it.first }
    }

    /** نص الملخص كاملًا للنسخ والمشاركة. */
    fun plainText(title: String, blocks: List<SBlock>): String {
        val sb = StringBuilder()
        sb.append(title).append("\n")
        for (b in blocks) {
            sb.append('\n')
            when (b) {
                is SHeading -> sb.append(b.text).append('\n')
                is SPara -> sb.append(b.full).append('\n')
                is STable -> b.rows.forEach { sb.append(it.joinToString(" | ")).append('\n') }
                is SImage -> sb.append(L("[صورة]", "[Image]")).append('\n')
            }
        }
        return sb.toString().trimEnd()
    }
}
