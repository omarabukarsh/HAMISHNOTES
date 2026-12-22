package com.hamishnotes.app

/**
 * ما يأخذه الذكاء من القراءة المحسّنة (RichPage): أسطر التظليل نظيفة من العلامات الخفية وبمستويات النقاط،
 * وعناوين الصفحة، ورأس الجدول، والأرقام التي لم تتفق عليها القراءات.
 */
object AiRich {
    private val GLYPH = Regex("^[•●▪◦■○‣∙·]\\s+")
    private val ITEM = Regex("^(?:[-•▪◦·*–]|\\d{1,2}[.)]|[\\u0660-\\u0669]{1,2}[.)]|[a-h]\\))\\s")

    /**
     * نص تظليل من القراءة المحسّنة كأسطر مستقلة: كل فقرة وكل بند وكل صف جدول سطر.
     * البند الفرعي يبدأ بفراغين لكل مستوى، والخلية الفارغة «—» حتى لا تنزاح الأعمدة.
     */
    fun lines(text: String): List<String> {
        val out = ArrayList<String>()
        var openPara = false
        val src = text.replace("\r", "").replace(RichText.DOUBT.toString(), "").replace(RichText.HOLE.toString(), "… ")
        for (block in src.split(Regex("\n\\s*\n"))) {
            val raw = block.split('\n').filter { it.isNotBlank() }
            val first = raw.firstOrNull() ?: continue
            when {
                first[0] == RichText.VERBATIM -> {
                    val level = first.drop(1).takeWhile { it == ' ' }.length / 2
                    val t = fix(raw.joinToString(" ") { bare(it) })
                    if (t.isNotEmpty()) out.add("  ".repeat(level) + item(t))
                    openPara = false
                }
                first.startsWith("# ") || first.startsWith("## ") -> {
                    out.add(fix(first.trimStart('#')))
                    if (raw.size > 1) out.add(fix(raw.drop(1).joinToString(" ") { bare(it) }))
                    openPara = false
                }
                raw.all { it.contains('|') } -> {
                    raw.forEach { r -> out.add(r.split('|').joinToString(" | ") { c -> fix(bare(c)).ifEmpty { "—" } }) }
                    openPara = false
                }
                else -> {
                    // سطر يبدأ بالعلامة الخفية بداية مقصودة، وغيره التفاف للسطر نفسه
                    val ls = ArrayList<String>()
                    for (r in raw) {
                        if (ls.isEmpty() || r[0] == RichText.VERBATIM) ls.add(bare(r)) else ls[ls.lastIndex] = ls.last() + " " + bare(r)
                    }
                    val fixed = ls.map { fix(it) }.filter { it.isNotEmpty() }
                    // جملة قُسمت بين عمودين أو صفحتين
                    if (openPara && fixed.isNotEmpty() && fixed[0][0].isLowerCase()) {
                        out[out.lastIndex] = out.last() + " " + fixed[0]
                        out.addAll(fixed.drop(1))
                    } else out.addAll(fixed)
                    openPara = out.lastOrNull()?.lastOrNull()?.let { it !in ".!?؟:" } ?: false
                }
            }
        }
        return out.filter { it.isNotBlank() }
    }

    /** يقسم نص تظليل عند عناوينه: (العنوان أو null لما قبل أول عنوان، النص تحته بعلاماته). */
    fun segments(text: String): List<Pair<String?, String>> {
        val out = ArrayList<Pair<String?, ArrayList<String>>>()
        for (block in text.replace("\r", "").split(Regex("\n\\s*\n"))) {
            val first = block.trimStart('\n').lineSequence().first()
            if (first.startsWith("# ") || first.startsWith("## ")) {
                out.add(fix(bare(first.trimStart('#'))).trimEnd(':').trim() to ArrayList())
                val rest = block.trimStart('\n').lines().drop(1).joinToString("\n")
                if (rest.isNotBlank()) out.last().second.add(rest)
            } else {
                if (out.isEmpty()) out.add(null to ArrayList())
                out.last().second.add(block)
            }
        }
        return out.map { it.first to it.second.joinToString("\n\n") }
    }

    private fun bare(s: String) = RichText.bare(s).trim()
    private fun fix(s: String) = ArabicFix.text(s.replace(Regex("\\s+"), " ").trim())
    private fun item(t: String) = if (ITEM.containsMatchIn(t)) t else "• " + t.replace(GLYPH, "")

    /** نص الصفحة كلها بلا علامات (سياق للنموذج). */
    fun pageText(page: RichPage): String = lines(RichText.buildAll(page)).joinToString("\n")

    /** block موضعه في ترتيب القراءة. */
    class Head(val text: String, val top: Float, val level: Int, val block: Int)

    /** عناوين الصفحة كما فهمتها القراءة المحسّنة. المستوى 1 إن كان خطه أكبر بوضوح من نص الصفحة، أو كان أكبر عناوينها وأول ما فيها. */
    fun heads(page: RichPage): List<Head> {
        fun size(ws: List<RichWord>) = ws.map { it.b - it.t }.sorted().let { it[it.size / 2] }
        val body = page.words.filter { page.blocks[it.block] != RichKind.H }
        val normal = if (body.isEmpty()) 0f else size(body)
        val all = page.words.filter { page.blocks[it.block] == RichKind.H }.groupBy { it.block }.values
        val big = all.maxOfOrNull { size(it) } ?: return emptyList()
        val first = page.words.minOf { it.t }
        return all.mapNotNull { ws ->
            val rtl = RichText.isRtl(ws)
            val t = fix(ws.groupBy { it.line }.values.sortedBy { l -> l.minOf { it.t } }.joinToString(" ") { RichText.lineText(it, rtl) }).trimEnd(':').trim()
            if (t.length !in 3..90 || t.none { it.isLetter() }) null
            else Head(t, ws.minOf { it.t }, if (size(ws) >= normal * 1.25f || size(ws) >= big && ws.minOf { it.t } <= first + big) 1 else 2, ws[0].block)
        }.sortedBy { it.block }
    }

    /** الجزء الذي يقع فيه سطر من القراءة العادية؛ MIXED = السطر يخلط عمودين، وnull = غير معروف. */
    fun blockAt(page: RichPage, l: Float, t: Float, r: Float, b: Float): Int? {
        val ws = page.words.filter { it.cx in l..r && it.cy in t..b }
        val top = ws.groupingBy { it.block }.eachCount().maxByOrNull { it.value } ?: return null
        return if (top.value * 10 >= ws.size * 8) top.key else MIXED
    }

    const val MIXED = -2

    /** أول جزء (في ترتيب القراءة) يقع فيه تظليل، أو null. */
    fun blockOf(page: RichPage, rects: List<MarkRect>): Int? =
        page.words.filter { w -> rects.any { w.cx in it.l..it.r && w.cy in it.t..it.b } }.minOfOrNull { it.block }

    /**
     * رأس الجدول فوق صفوف مظللة: الصف الأول من الجدول نفسه، بالأعمدة المظللة.
     * null = ليس في جدول. قائمة فارغة = الصف الأول نفسه ضمن التظليل (فهو الرأس).
     */
    fun header(page: RichPage, rects: List<MarkRect>): List<String>? {
        val sel = page.words.filter { w -> page.blocks[w.block] == RichKind.T && rects.any { w.cx in it.l..it.r && w.cy in it.t..it.b } }
        val block = sel.groupingBy { it.block }.eachCount().maxByOrNull { it.value }?.key ?: return null
        val mine = sel.filter { it.block == block }
        val table = page.words.filter { it.block == block }
        val top = table.minOf { it.row }
        if (mine.any { it.row == top }) return emptyList()
        return (mine.minOf { it.col }..mine.maxOf { it.col }).map { c ->
            val ws = table.filter { it.row == top && it.col == c }
            if (ws.isEmpty()) "—" else {
                val rtl = RichText.isRtl(ws)
                fix(ws.groupBy { it.line }.values.sortedBy { l -> l.minOf { it.t } }.joinToString(" ") { RichText.lineText(it, rtl) }.replace("|", "/"))
            }
        }
    }

    /** رقم لم تتفق عليه القراءات، وكلمات سطره (ليُعرف في الملخص المرتّب). */
    class Unsure(val token: String, val near: Set<String>)

    fun unsure(marks: List<TextMark>): List<Unsure> = marks.filter { RichText.DOUBT in it.text }.flatMap { m ->
        m.text.split('\n').flatMap { ln ->
            val near = AiStructure.content(RichText.bare(ln)).filter { w -> w.none { it.isDigit() } }.toSet()
            ln.split(RichText.DOUBT).drop(1).mapNotNull { p ->
                val tok = RichText.bare(p).trim().substringBefore(' ').trim('.', ',', ';', ':', '(', ')', '،', '؛', '؟', '?', '!')
                if (tok.isEmpty()) null else Unsure(tok, near)
            }
        }
    }

    /** مواضع الأرقام المشكوك فيها في سطر من الملخص: الرقم نفسه مع كلمتين من سطره الأصلي (أو كل كلماته إن قلّت). */
    fun unsureIn(line: String, context: String, list: List<Unsure>): List<IntRange> {
        if (list.isEmpty()) return emptyList()
        val have by lazy { AiStructure.content(context).toSet() }
        val out = ArrayList<IntRange>()
        for (u in list) {
            var i = line.indexOf(u.token)
            while (i >= 0) {
                val e = i + u.token.length
                val alone = (i == 0 || !line[i - 1].isLetterOrDigit() && line[i - 1] != '.') &&
                    (e == line.length || !line[e].isLetterOrDigit() && !(line[e] == '.' && line.getOrNull(e + 1)?.isDigit() == true))
                if (alone && u.near.count { it in have } >= minOf(2, u.near.size)) out.add(i until e)
                i = line.indexOf(u.token, e)
            }
        }
        return out.distinct()
    }
}
