package com.hamishnotes.app

import kotlin.math.max
import kotlin.math.min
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
    val text: String, override val marks: List<TextMark>, override val key: String = "", val level: Int = 1,
    val doubts: List<Doubt> = emptyList()
) : SBlock

/** رقم مشكوك فيه: موضعه من نص الجزء (وفي الجدول من نص الخلية)، وترتيبه بين أرقام تمييزه المشكوك فيها. */
data class Doubt(val at: Int, val len: Int, val mark: String, val n: Int, val row: Int = -1, val col: Int = -1)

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
    val marker: String = "",
    val doubts: List<Doubt> = emptyList()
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
    val tidy: Boolean = false,
    val doubts: List<Doubt> = emptyList()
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

    // أثناء البناء فقط: موضع كلام غير مظلل، ورقم مشكوك فيه (الحرف نفسه يحمل ترتيبه في التمييز)
    private const val GAP = '\uE100'
    private const val DOUBT0 = '\uE200'
    private const val DOUBTS = 0x0C00
    private fun isDoubt(c: Char) = c.code - DOUBT0.code in 0 until DOUBTS

    private sealed class Piece {
        /** موضعها في الصفحة، إن عُرف. */
        var part: MarkPart? = null
    }
    private class PHeading(val text: String, val level: Int) : Piece()
    private class PTable(val rows: List<List<String>>) : Piece()
    /** verbatim: معادلة أو أسهم أو بند قائمة؛ يظهر كما هو دون دمج ولا تنظيف. level = مستوى البند. */
    private class PPara(val text: String, val verbatim: Boolean = false, val level: Int = 0) : Piece()

    /** يقرأ صيغة نص التمييز: فقرات بسطر فارغ، "# " عنوان، " | " بين خلايا الجدول. */
    private fun parse(mark: TextMark): List<Piece> {
        val out = ArrayList<Piece>()
        var n = 0
        val text = buildString {
            for (c in mark.text) when (c) {
                '\r' -> {}
                RichText.HOLE -> append(GAP)
                RichText.DOUBT -> if (n < DOUBTS) append(DOUBT0 + n++)
                else -> append(c)
            }
        }
        val paragraphs = text.split(Regex("\\n\\s*\\n")).map { raw -> raw.split('\n').map { it.trim() }.filter { it.isNotEmpty() } }.filter { it.isNotEmpty() }
        // المستخدم قد يعدّل النص: المواضع صالحة ما دامت الفقرات بعددها
        val source = mark.source?.parts?.takeIf { it.size == paragraphs.size }
        for ((i, lines) in paragraphs.withIndex()) {
            val before = out.size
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
            if (out.size == before + 1) out[before].part = source?.get(i)
        }
        return out
    }

    private fun norm(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    /** مواضع الأرقام المشكوك فيها، ونص بلا علامات البناء. */
    private fun reveal(raw: String, mark: String, row: Int = -1, col: Int = -1): Pair<String, List<Doubt>> {
        val s = if (raw.trimStart().startsWith(GAP)) raw.trimStart(' ', GAP) else raw
        if (s.none { it == GAP || isDoubt(it) }) return s to emptyList()
        val sb = StringBuilder()
        val ds = ArrayList<Doubt>()
        var i = 0
        while (i < s.length) {
            val c = s[i++]
            if (c == GAP) sb.append("… ") else if (!isDoubt(c)) sb.append(c) else {
                val end = s.indexOfAny(charArrayOf(' ', '\n'), i).let { if (it < 0) s.length else it }
                val len = s.substring(i, end).trimEnd('.', ',', ';', ':', ')', '،', '؛', '؟', '?', '!').length
                if (len > 0) ds.add(Doubt(sb.length, len, mark, c - DOUBT0, row, col))
            }
        }
        return sb.toString() to ds
    }

    private fun finish(b: SBlock): SBlock {
        val m = b.marks.firstOrNull()?.id ?: return b
        return when (b) {
            is SHeading -> reveal(b.text, m).let { (t, d) -> b.copy(text = t, doubts = d) }
            is SPara -> reveal(b.text, m).let { (t, d) -> b.copy(text = t, doubts = b.doubts + d, emphasis = b.emphasis.map { reveal(it, m).first }) }
            is STable -> {
                val ds = ArrayList<Doubt>()
                b.copy(rows = b.rows.mapIndexed { r, l -> l.mapIndexed { c, t -> reveal(t, m, r, c).let { (x, d) -> ds += d; x } } }, doubts = ds)
            }
            is SImage -> b
        }
    }

    private fun words(s: String) = s.split(' ').count { w -> w.any { it.isLetterOrDigit() } }

    private const val DOTS = "•●▪◦■○‣➢➤❖✧◆♦►▶▸∙✓✔✗✘✕□☐❑❏❒▢☑"
    private val marked = Regex("^([$DOTS·*\\-–—→➔]|\\(?\\p{Nd}{1,3}[.)]|\\p{Nd}{1,2}-(?=\\s+\\p{L})|\\(?\\p{L}[.)])(?:\\s+(?=\\S)|(?<=\\d[.)])(?=\\p{L}{2})|(?<=[✓✔✗✘✕❖➢➤□☐❑❏❒▢☑])(?=\\p{L}))")
    private val dotted = Regex("^(?:[$DOTS]\\s|[✓✔✗✘✕❖➢➤□☐❑❏❒▢☑]\\p{L})")
    /** «including: - Platelets»: أول بند جاء في سطر مقدمته. */
    private val dash = Regex("(?<=[:：])\\s+[-–]\\s+(?=\\p{L})")
    private val inline = Regex("\\s+(?=[$DOTS]\\s|[✓✔✗✘✕❖➢➤□☐❑❏❒▢☑]\\p{L})")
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

    private val option = Regex("(?:^|(?<=\\s))\\(?([A-Ha-h])[.)]\\s+(?=\\S)")

    /** «A) … B) … C) …» في سطر واحد: كل خيار وحده. ثلاثة متتابعة على الأقل، وإلا فهي حروف في جملة. */
    private fun options(s: String): List<String> {
        val cuts = ArrayList<Int>()
        var want = 'a'
        var case = ' '
        for (m in option.findAll(s)) {
            val c = m.groupValues[1][0]
            if (c.lowercaseChar() != want || want > 'a' && c.isUpperCase() != case.isUpperCase()) continue
            case = c
            cuts.add(m.range.first)
            want++
        }
        if (cuts.size < 3) return listOf(s)
        return (listOf(0) + cuts + s.length).distinct().zipWithNext { a, b -> s.substring(a, b).trim() }.filter { it.isNotEmpty() }
    }

    private val lettered = Regex("\\(?[A-Ha-hأ-د][.)]|[□☐❑❏❒▢☑]")

    /** خيارات السؤال المرقّم تحته بمستوى، وإن بدأت من الحافة نفسها. */
    private fun nest(list: List<SBlock>): List<SBlock> {
        var q = -1
        return list.map { b ->
            when {
                b is SHeading || b is STable -> b.also { q = -1 }
                b !is SPara || b.style != SStyle.ITEM -> b
                b.marker.any { it.isDigit() } -> b.also { q = b.level }
                b.level == q && lettered.matches(b.marker) -> b.copy(level = q + 1)
                else -> b
            }
        }
    }

    /** بند قائمة: علامته، ونقاطه أو أسهمه الداخلية تحته. */
    private fun item(text: String, level: Int): List<Part> {
        val opts = options(text)
        if (opts.size > 1) {
            val under = if (option.find(opts[0])?.range?.first == 0) level else level + 1
            return opts.flatMapIndexed { i, o -> item(o, if (i == 0) level else under) }
        }
        val mark = marked.find(text)
        val body = if (mark == null) text else text.substring(mark.range.last + 1)
        val own = mark?.groupValues?.get(1) ?: ""
        val sub = level + if (mark == null) 0 else 1
        val dots = body.replace(dash, " • ").split(inline)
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
    private fun parts(text: String, cut: Boolean = false): List<Part> {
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
                prev != null && t[0] == GAP -> segs[segs.lastIndex] = "$prev\n$t"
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
                !cut && i == 0 && segs.size > 1 && n in 1..5 && t.last().isLetterOrDigit() && !lowerStart(t) && '→' !in t -> out.add(Part(t, SStyle.LABEL))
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
        fun key(p: Piece, most: Int = 8): String? = (p as? PPara)?.takeIf { !it.verbatim && words(it.text) <= (if (it.part?.edge == true) 16 else most) }
            ?.text?.filterNot(::isDoubt)?.trim()?.takeIf { !tag.matches(it) }
        // «صفحة 5 من 11»: الرقم الذي يزيد مع الصفحات يُستبدل بفرقه عنها
        fun counted(k: String, page: Int): List<String> = Regex("(?<![\\p{L}\\p{Nd}.])\\d{1,4}(?![\\p{L}\\p{Nd}])").findAll(k)
            .map { k.replaceRange(it.range, "#" + (it.value.toInt() - page)) }.toList()
        val pages = HashMap<String, HashSet<Int>>()
        val shift = HashMap<Int, HashSet<Int>>()
        // سطر أخير عادي يتكرر في صفحات قليلة قد يكون معلومة (تسمية في مخطط): لا يُخفى إلا إن كان في ربع الصفحات على الأقل
        val many = max(3, (all.map { it.first.page }.distinct().size + 3) / 4)
        // رأس من عدة أسطر (اسم المجلة وعددها): يتكرر بحروفه في نصف الصفحات، فيبقى مرة واحدة
        val heads = HashMap<String, java.util.TreeSet<Int>>()
        fun head(ps: List<Piece>, i: Int) = i < 6 || i >= ps.size - 5
        val half = max(4, (all.map { it.first.page }.distinct().size + 1) / 2)
        fun known(k: String) = link.containsMatchIn(k) || rights.containsMatchIn(k)
        for ((m, ps) in all) for ((i, p) in ps.withIndex()) {
            if (head(ps, i)) key(p, 16)?.let { heads.getOrPut(it) { java.util.TreeSet() }.add(m.page) }
            val k = key(p) ?: continue
            val edge = p.part?.edge == true
            if (edge) counted(k, m.page).forEach { pages.getOrPut(it) { HashSet() }.add(m.page) }
            if (i == ps.lastIndex || edge || known(k)) pages.getOrPut(k) { HashSet() }.add(m.page)
            if (k.length <= 4) k.toIntOrNull()?.let { shift.getOrPut(it - m.page) { HashSet() }.add(m.page) }
        }
        return { m, i, p ->
            val k = key(p)
            val own = p.part?.edge == true && k?.toIntOrNull() == m.page + 1
            val edge = p.part?.edge == true
            val last = edge || i == all.first { it.first === m }.second.lastIndex
            own || key(p, 16)?.let(heads::get)?.let { it.size >= half && it.first() != m.page } == true && head(all.first { it.first === m }.second, i) || k != null && ((pages[k]?.size ?: 0) >= (if (known(k)) 3 else if (last) many else Int.MAX_VALUE) ||
                k.length <= 4 && k.toIntOrNull()?.let { (shift[it - m.page]?.size ?: 0) >= 3 } == true ||
                edge && counted(k, m.page).any { (pages[it]?.size ?: 0) >= 3 })
        }
    }

    /**
     * @param tidy true = مرتّب: عناوين وبنود بمستوياتها وجداول واضحة، والأسطر المقطوعة تعود إلى جملها، بكلمات الصفحة نفسها
     *             (لا يُحذف إلا تذييل يتكرر في الصفحات، والمكرر بين تمييزين في الصفحة نفسها يُجمع كنص مهم).
     *             false = كما التُقط: كل تمييز كما هو (مع العناوين والجداول).
     */
    fun build(marksInOrder: List<TextMark>, tidy: Boolean): List<SBlock> {
        val parsed = marksInOrder.map { it to parse(it) }
        return (if (tidy) nest(tidy(parsed)) else raw(parsed)).map(::finish)
    }

    // مفتاح ثابت: الوضع + التمييز + رقم الجزء داخل نصه (لا يتغير بدمج أجزاء أخرى)
    private fun imageOf(m: TextMark, mode: String): SImage? =
        m.image?.let { SImage(it.file, it.aspect, it.box.r - it.box.l, it.free, listOf(m), "i:$mode:${m.id}") }

    private fun raw(parsed: List<Pair<TextMark, List<Piece>>>): List<SBlock> = parsed.flatMap { (m, pieces) ->
        imageOf(m, "r")?.let { listOf(it) } ?: pieces.mapIndexed { pi, p ->
            val key = "r:${m.id}#$pi"
            // «كما التُقط» لا يُظهر علامة الكلام غير المظلل
            fun String.plain() = replace(GAP.toString(), "")
            when (p) {
                is PHeading -> SHeading(p.text.plain(), listOf(m), key)
                is PTable -> STable(p.rows.map { r -> r.map { it.plain() } }, listOf(m), key)
                is PPara -> p.text.plain().replace(RichText.VERBATIM.toString(), "").replace("\n", " ").trim().let { t ->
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
        var prev: MarkPart? = null // موضع آخر جزء كُتب
        var prevOf: TextMark? = null
        for ((m, pieces) in parsed) {
            val image = imageOf(m, "t")
            if (image != null) { out.add(image); prev = null; prevOf = null; continue }
            var fresh = true // أول جزء من هذا التمييز
            for ((pi, p) in pieces.withIndex()) {
                val key = "t:${m.id}#$pi"
                val part = p.part
                val before = prev?.takeIf { prevOf?.page == m.page && prevOf?.source?.page == m.source?.page }
                if (footer(m, pi, p)) {
                    // التذييل المخفي بين نصفي جملة لا يفصلهما
                    if (part != null && before != null && before.ended && part.block == before.block + 1) prev = part.copy(from = 0, to = part.size - 1)
                    continue
                }
                val whole = part == null || !part.cut && part.ended
                // جزآن من تمييزين يُوصلان فقط إن لم يُترك بينهما كلام غير مظلل
                val inMark = prevOf === m
                val follows = part == null || before == null || before.ended && !part.cut && (inMark || part.block == before.block + 1)
                val same = part != null && before != null && part.block == before.block && part.kind != 'T' && part.kind != 'A'
                prev = part
                prevOf = m
                val last = out.lastOrNull()
                if (same && last is SPara && p !is PTable) {
                    gather(out, seen, last, m, p, before!!, part!!, key)
                    if (part.to < before.to) prev = before
                    fresh = false
                    continue
                }
                when (p) {
                    is PHeading -> {
                        val t = TextTidy.clean(p.text, keepWords = true)
                        if (last is SHeading && norm(last.text) == norm(t)) continue
                        // كلمة أو كلمتان من عنوان ليستا عنوانًا
                        val piece = part != null && !whole && (part.to - part.from + 1) * 5 < part.size * 3
                        out.add(if (piece) SPara(t, emphasisOf(m, t), listOf(m), key) else SHeading(t, listOf(m), key, p.level))
                    }
                    is PTable -> table(out, m, p, part, key)
                    is PPara -> {
                        val ps = split(p, part)
                        val next = pieces.getOrNull(pi + 1)
                        for ((k, q) in ps.withIndex()) {
                            val id = if (k == 0) key else "$key.$k"
                            val above = out.lastOrNull()
                            // سطر قصير تحت عنوان الصفحة مباشرة: عنوان فرعي
                            if (!fresh && whole && k == 0 && ps.size == 1 && q.style == SStyle.TEXT && !p.verbatim && next != null && above is SHeading && above.level == 1 &&
                                words(q.text) in 1..6 && q.text.last().let { it.isLetterOrDigit() || it == ')' } && q.text.any { it.isLetter() } && !lowerStart(q.text)
                            ) {
                                out.add(SHeading(q.text, listOf(m), id, 2))
                                continue
                            }
                            // نفس النص ظُلّل مرتين في الصفحة: لا نكرره، بل نجعله مهمًا (وفي صفحة أخرى له سياقه فيبقى)
                            val twin = q.marker + if (p.verbatim) q.text else norm(q.text)
                            val dup = if (part != null) null else seen[twin]?.let { out[it] as SPara }
                            if (dup != null && (words(q.text) >= 4 || p.verbatim) && dup.marks.all { it.id != m.id && it.page == m.page }) {
                                out[seen.getValue(twin)] = dup.copy(emphasis = (dup.emphasis + q.text).distinct(), marks = dup.marks + m)
                                continue
                            }
                            // المعادلة في سطرها دائمًا
                            val joins = !p.verbatim && q.style == SStyle.TEXT || q.style == SStyle.LABEL && !q.text.endsWith(':')
                            if (k == 0 && follows && joins && above is SPara && (above.key !in flows || lowerStart(q.text) && words(q.text) >= 3 && above.text.last().isLetter()) && !q.flow &&
                                (above.style == SStyle.ITEM || above.style == SStyle.TEXT && words(above.text) >= 3) && continues(above.text, q.text)
                            ) {
                                append(out, seen, above, m, " ", q.text)
                                continue
                            }
                            // سطر قصير قبل قائمة نقاطه: عنوانها
                            val leads = whole && ps.size == 1 && !p.verbatim && q.style == SStyle.TEXT && words(q.text) in 1..5 && q.text.last().isLetterOrDigit() &&
                                q.text.any { it.isLetter() } && !lowerStart(q.text) && next is PPara && next.verbatim && marked.containsMatchIn(next.text)
                            out.add(SPara(q.text, emphasisOf(m, q.text), listOf(m), id, if (leads) SStyle.LABEL else q.style, q.level, q.marker))
                            if (q.flow || p.verbatim && q.marker.isEmpty()) flows.add(id)
                            seen[twin] = out.lastIndex
                        }
                    }
                }
                fresh = false
            }
        }
        return out
    }

    /** أجزاء فقرة؛ بند قُصّ أوله يبقى بندًا في مستواه. */
    private fun split(p: PPara, part: MarkPart?): List<Part> {
        val ps = if (p.verbatim) item(p.text, p.level) else parts(p.text, part?.cut == true)
        val q = ps.firstOrNull() ?: return ps
        if (part == null || part.kind != 'L' || !part.cut || q.marker.isNotEmpty()) return ps
        return listOf(Part(q.text, SStyle.ITEM, p.level, "•")) + ps.drop(1)
    }

    private fun append(out: MutableList<SBlock>, seen: HashMap<String, Int>, last: SPara, m: TextMark, gap: String, text: String) {
        if (text.isEmpty()) return
        // أرقام مشكوك فيها من تمييز آخر: تُحسب مواضعها الآن لأن الجزء يحمل اسم تمييزه الأول
        val (head, hd) = reveal(last.text, last.marks[0].id)
        val lead = gap.replace(GAP.toString(), "… ")
        val (tail, td) = reveal(text, m.id)
        out[out.lastIndex] = last.copy(
            text = head + lead + tail,
            emphasis = (last.emphasis + emphasisOf(m, tail)).distinct(),
            marks = (last.marks + m).distinctBy { it.id },
            doubts = last.doubts + hd + td.map { it.copy(at = it.at + head.length + lead.length) }
        )
        seen.values.remove(out.lastIndex)
    }

    /** مقطع آخر من الجزء نفسه: يُضم إليه، ومكان ما لم يُظلل بينهما «…». */
    private fun gather(out: MutableList<SBlock>, seen: HashMap<String, Int>, last: SPara, m: TextMark, p: Piece, a: MarkPart, b: MarkPart, key: String) {
        val ps = when (p) {
            is PHeading -> listOf(Part(TextTidy.clean(p.text, keepWords = true), SStyle.TEXT))
            is PPara -> if (p.verbatim) item(p.text, p.level) else parts(p.text, true)
            is PTable -> return
        }
        val first = ps.firstOrNull() ?: return
        var text = (if (first.marker.isEmpty()) "" else first.marker + " ") + first.text
        if (b.from <= a.to) {
            // تداخل بلونين: ما كُتب لا يتكرر
            val had = last.text.split(' ')
            val new = text.split(' ')
            val runs = had.joinToString(" ", " ", " ")
            val n = (min(had.size, new.size) downTo 1).firstOrNull { k -> new.take(k).joinToString(" ", " ", " ") in runs } ?: 0
            text = new.drop(n).joinToString(" ")
        }
        val hyphen = b.from == a.to + 1 && last.text.endsWith('-') && last.text.dropLast(1).lastOrNull()?.isLetter() == true && text.firstOrNull()?.isLowerCase() == true
        if (hyphen) append(out, seen, last.copy(text = last.text.dropLast(1)), m, "", text)
        else append(out, seen, last, m, if (b.from > a.to + 1) " $GAP" else " ", text)
        ps.drop(1).forEachIndexed { k, q -> out.add(SPara(q.text, emphasisOf(m, q.text), listOf(m), "$key.${k + 1}", q.style, q.level, q.marker)) }
    }

    /** جدول «مرتّب»: بلا صفوف ولا أعمدة فارغة، وخلية وحدها تظهر نصًا. */
    private fun table(out: MutableList<SBlock>, m: TextMark, p: PTable, part: MarkPart?, key: String) {
        val used = p.rows.flatMap { r -> r.indices.filter { r[it].isNotBlank() } }.toSet()
        var rows = p.rows.filter { r -> r.any { it.isNotBlank() } }.map { r -> r.filterIndexed { c, _ -> c in used } }
        if (rows.isEmpty()) return
        if (used.size == 1) {
            rows.forEachIndexed { k, r ->
                item(r.first { it.isNotBlank() }, 0).forEachIndexed { n, q ->
                    out.add(SPara(q.text, emphasisOf(m, q.text), listOf(m), if (k + n == 0) key else "$key.$k.$n", q.style, q.level, q.marker))
                }
            }
            return
        }
        // صف أول بخلية واحدة هو عنوان الجدول
        if (rows.size > 2 && rows[0].count { it.isNotBlank() } == 1 && rows[1].count { it.isNotBlank() } > 1) {
            out.add(SPara(rows[0].first { it.isNotBlank() }, emptyList(), listOf(m), "$key.c", SStyle.LABEL))
            rows = rows.drop(1)
        }
        out.add(STable(rows, listOf(m), key, header = rows.size > 1 && (part == null || part.from == 0), tidy = true))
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
                    is SPara -> SHeading(b.text, b.marks, b.key, doubts = b.doubts)
                    is STable -> SHeading(tableText(b), b.marks, b.key)
                    else -> b
                }
                "p" -> when (b) {
                    is SHeading -> SPara(b.text, emptyList(), b.marks, b.key, doubts = b.doubts)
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
