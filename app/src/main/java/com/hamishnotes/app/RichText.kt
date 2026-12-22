package com.hamishnotes.app

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** يبني نص الملخص من القراءة المحسّنة للجزء المحدد، بنفس صيغة TextLayout.buildText (فقرات، "# " عنوان، " | " خلايا). */
object RichText {
    /**
     * علامة غير مرئية في بداية فقرة: تدخل الملخص كما هي (بند قائمة، معادلة، سهم) دون دمج أو تعديل حروف.
     */
    const val VERBATIM = '\u2063'

    /** علامة غير مرئية قبل كلمة تُرك قبلها كلام غير مظلل من الفقرة نفسها. */
    const val HOLE = '\u2064'

    /** علامة غير مرئية قبل رقم لم تتفق عليه القراءات. */
    const val DOUBT = '\u2062'

    private val hidden = Regex("[$VERBATIM$HOLE$DOUBT]")

    /** النص بلا علاماتنا الخفية، كما يُنسخ أو يُبحث فيه. */
    fun bare(s: String): String = s.replace(hidden, "")

    private val units = setOf(
        "mg", "g", "kg", "mcg", "ml", "l", "dl", "mm", "cm", "m", "km", "mmol", "mol", "iu", "hz", "khz", "mhz",
        "kpa", "mpa", "pa", "kn", "n", "v", "mv", "a", "ma", "w", "kw", "s", "ms", "h", "min", "°c", "bpm", "mg/dl", "mg/kg", "mmhg"
    )

    fun isArabic(c: Char) = c in '\u0600'..'\u06FF' || c in '\u0750'..'\u077F' || c in '\uFB50'..'\uFDFF' || c in '\uFE70'..'\uFEFC'

    private fun arabicLetters(s: String) = s.count { isArabic(it) && it.isLetter() }
    private fun latinLetters(s: String) = s.count { it.isLetter() && !isArabic(it) }

    /** اتجاه مجموعة كلمات: عربية إن غلبت الحروف العربية. المعادلات لا تُحسب. */
    fun isRtl(words: List<RichWord>): Boolean {
        val plain = words.filter { !it.formula }
        val ar = plain.sumOf { arabicLetters(it.text) }
        return ar > 0 && ar * 2 >= plain.sumOf { latinLetters(it.text) }
    }

    /** كلمات سطر واحد بترتيبها المنطقي (المقاطع الإنجليزية داخل السطر العربي تبقى من اليسار لليمين). */
    fun lineOrder(words: List<RichWord>, rtl: Boolean): List<RichWord> {
        if (!rtl) return words.sortedBy { it.l }
        val vis = words.sortedByDescending { it.r }
        val out = ArrayList<RichWord>()
        var i = 0
        fun ltr(w: RichWord) = w.formula || arabicLetters(w.text) == 0 && w.text.any { it.isLetterOrDigit() || it == '-' || it == '–' }
        while (i < vis.size) {
            if (!ltr(vis[i])) {
                out.add(vis[i++])
                continue
            }
            var j = i
            while (j < vis.size && ltr(vis[j])) j++
            // من اليسار لليمين كما تظهر
            val run = vis.subList(i, j).reversed()
            // «5 mg» داخل نص عربي تُرسم والرقم إلى يمين الوحدة؛ والأرقام وحدها تتبع اتجاه السطر
            val latin = run.any { !it.formula && latinLetters(it.text) > 0 }
            when {
                !latin -> out.addAll(run.reversed())
                run.size == 2 && run[0].text.lowercase().trimEnd('.', ',', '،') in units && run[1].text.first().isDigit() -> out.addAll(run.reversed())
                else -> out.addAll(run)
            }
            i = j
        }
        return out
    }

    fun lineText(words: List<RichWord>, rtl: Boolean): String = lineOrder(words, rtl).joinToString(" ") { if (it.text == "|") BAR else it.text }
        .let { polish(it, rtl) }

    /** علامات السطر العربي التي حفظها الملف في غير مكانها. */
    private fun polish(s: String, rtl: Boolean): String {
        if (!rtl) return s
        var t = s
        if ('(' in t || ')' in t) {
            t = shut.replace(after.replace(t, "$2$1"), "($1)")
            t = lone.replace(t, "($1)")
            t = twin.replace(t, "($1)")
            val u = t
            t = turned.replace(u) { m -> (if (m.range.first > 0 && u[m.range.first - 1].isLetter()) " (" else "(") + m.groupValues[1] + ")" }
        }
        return late.replace(t, "$1$3$2")
    }

    /** «:(Digital Transformation)»: العلامة المرسومة عن يسار القوس الإنجليزي هي بعده في السطر العربي. */
    /** «(الوهيبي، 2021 (»: قوس الإغلاق في كلمة وحده لم ينعكس. */
    private val shut = Regex("\\(([^()\\n]*[0-9]) \\((?=[\\s.،,؛:]|$)")

    /** «الجدول 5) (»: القوسان بعد الرقم وهما حوله. */
    private val lone = Regex("(?<![(\\p{Nd}.])(\\p{Nd}{1,4})\\) \\((?=[\\s.،,؛:]|$)")

    /** «المدمج Embedded Insurance) )»: قوس الفتح جاء بعد الإنجليزي مغلقًا. */
    private val twin = Regex("(?<![(][^()\\n]{0,90})(?<!\\S)([A-Za-z][^()\\n\\u0600-\\u06FF]{1,80})\\) ?\\)(?=[\\s.،,؛:]|$)")

    /** «)164 معلمًا ومعلمة)»: لا قوس مفتوحًا قبله، فالأول هو الفاتح. */
    private val turned = Regex("(?<![(][^()\\n]{0,90})(?:(?<=\\p{L}{2})|(?<!\\S))\\)(?=[\\p{L}\\p{Nd}])([^()\\n]{1,90})(?<!\\s[\\p{L}\\p{Nd}])\\)")

    /** «أولا:ً»: تشكيل الحرف جاء بعد علامة الترقيم. */
    private val late = Regex("([\u0621-\u064A])([:.،؛])([\u064B-\u0652])")
    private val after = Regex("(?<![^\\s])([.،,:؛]+)(\\([^()\\n\\u0600-\\u06FF]*[A-Za-z][^()\\n\\u0600-\\u06FF]*\\))(?![^\\s])")

    /** «|» في كلام الصفحة ليس فاصل خانات: يُكتب بخط رأسي مماثل. */
    private const val BAR = "│"

    /**
     * الكلمات المحسّنة الواقعة في الجزء المحدد.
     * @param base كل كلمات القراءة العادية، و idx المحدد منها (التحديد نفسه يتم عليها).
     */
    fun select(page: RichPage, base: List<OcrWord>, idx: Collection<Int>): Set<Int> {
        val rects = TextLayout.rectsFor(base, idx)
        if (rects.isEmpty()) return emptySet()
        val picked = idx.toHashSet()
        val out = HashSet<Int>()
        val byLine = page.words.indices.groupBy { page.words[it].line }
        val lineTouched = HashSet<Int>()
        for ((line, ids) in byLine) {
            val ws = ids.map { page.words[it] }
            val t = ws.minOf { it.t }
            val b = ws.maxOf { it.b }
            val l = ws.minOf { it.l }
            val r = ws.maxOf { it.r }
            val rows = rects.filter { q -> min(q.b, b) - max(q.t, t) > 0.4f * min(q.b - q.t, b - t) && min(q.r, r) > max(q.l, l) }
            if (rows.isEmpty()) continue
            // تغطية السطر كاملًا تقريبًا = كل كلماته (حدود القراءتين لا تتطابق تمامًا)
            val inLine = base.indices.filter { i ->
                val w = base[i]
                val cx = (w.l + w.r) / 2f
                val cy = (w.t + w.b) / 2f
                cx in l..r && cy in t..b
            }
            val whole = inLine.isNotEmpty() && inLine.all { it in picked }
            for (i in ids) {
                val w = page.words[i]
                val hit = whole || rows.any { q -> w.cx >= q.l && w.cx <= q.r } ||
                    (w.formula && rows.any { q -> min(q.r, w.r) - max(q.l, w.l) > 0.3f * (w.r - w.l) })
                if (hit) out.add(i)
            }
            if (ids.any { it in out }) lineTouched.add(line)
        }
        // سطر لم تره القراءة العادية أصلًا (عربي داخل صورة) بين سطرين محددين من الجزء نفسه: يدخل معهما
        for ((_, ids) in page.words.indices.groupBy { page.words[it].block }) {
            val lines = ids.groupBy { page.words[it].line }
            val sel = lines.filterKeys { it in lineTouched }
            if (sel.size < 2) continue
            val top = sel.values.minOf { l -> l.minOf { page.words[it].t } }
            val bottom = sel.values.maxOf { l -> l.maxOf { page.words[it].b } }
            for ((ln, li) in lines) {
                if (ln in lineTouched) continue
                val ws = li.map { page.words[it] }
                if (ws.minOf { it.t } < top || ws.maxOf { it.b } > bottom) continue
                val seen = base.any { w ->
                    val cx = (w.l + w.r) / 2f
                    val cy = (w.t + w.b) / 2f
                    ws.any { cx in it.l..it.r && cy in it.t..it.b }
                }
                if (!seen) out.addAll(li)
            }
        }
        return out
    }

    /**
     * ترتيب كلمات القراءة العادية عمودًا بعد عمود (فهارس base بالترتيب)، ليبقى التحديد داخل العمود.
     * null = لا أعمدة متجاورة في الصفحة، فيبقى الترتيب كما هو.
     */
    fun columnOrder(page: RichPage, base: List<OcrWord>): IntArray? {
        class Line(val block: Int, val row: Int, val l: Float, val t: Float, val r: Float, val b: Float)
        val lines = page.words.groupBy { it.line }.values.map { ws ->
            val table = page.blocks[ws[0].block] == RichKind.T
            Line(ws[0].block, if (table) ws[0].row else -1, ws.minOf { it.l }, ws.minOf { it.t }, ws.maxOf { it.r }, ws.maxOf { it.b })
        }
        if (lines.isEmpty() || base.isEmpty()) return null
        val blocks = lines.groupBy { it.block }.filterKeys { page.blocks[it] != RichKind.T }.values.map { g ->
            floatArrayOf(g.minOf { it.l }, g.minOf { it.t }, g.maxOf { it.r }, g.maxOf { it.b })
        }
        val columns = blocks.indices.any { i ->
            (i + 1 until blocks.size).any { k ->
                val a = blocks[i]
                val c = blocks[k]
                (a[2] <= c[0] || c[2] <= a[0]) && min(a[3], c[3]) - max(a[1], c[1]) > 0.3f * min(a[3] - a[1], c[3] - c[1])
            }
        }
        if (!columns) return null
        val at = base.map { w ->
            val cx = (w.l + w.r) / 2f
            val cy = (w.t + w.b) / 2f
            lines.minByOrNull { q ->
                val dx = max(0f, max(q.l - cx, cx - q.r))
                val dy = max(0f, max(q.t - cy, cy - q.b))
                // السطر المجاور في العمود نفسه أقرب من سطر في العمود الآخر
                dx * dx + dy * dy + if (dx == 0f && dy == 0f) (q.b - q.t) * 1e-6f else 0f
            }!!
        }
        return base.indices.sortedWith(
            compareBy<Int>({ at[it].block }, { at[it].row }, { if (at[it].row >= 0) 0f else (at[it].t + at[it].b) / 2f }, { it })
        ).toIntArray()
    }

    /** ترتيب القراءة كلمة كلمة: عمودًا بعد عمود، والسطر العربي من يمينه. به يُعرف هل تمييزان متلاصقان في الكلام. */
    fun readingOrder(page: RichPage, base: List<OcrWord>): IntArray {
        val seq = columnOrder(page, base)?.toList() ?: TextLayout.visualRows(base, base.indices.toList()).flatten()
        val out = ArrayList<Int>(seq.size)
        var i = 0
        while (i < seq.size) {
            var j = i
            while (j < seq.size && base[seq[j]].line == base[seq[i]].line) j++
            val run = seq.subList(i, j)
            val ws = run.map { k -> base[k].let { RichWord(it.text, it.l, it.t, it.r, it.b, k, 0) } }
            if (isRtl(ws)) lineOrder(ws, true).forEach { out.add(it.line) } else out.addAll(run)
            i = j
        }
        return out.toIntArray()
    }

    fun build(page: RichPage, base: List<OcrWord>, idx: Collection<Int>): String = join(pieces(page, select(page, base, idx)))

    /** النص ومعه موضع كل فقرة منه في الصفحة. */
    fun buildWithSource(page: RichPage, base: List<OcrWord>, idx: Collection<Int>): Pair<String, MarkSource> {
        val ps = pieces(page, select(page, base, idx))
        return join(ps) to MarkSource(page.print, ps.map { it.second })
    }

    fun buildAll(page: RichPage): String = join(pieces(page, page.words.indices.toSet()))

    private fun join(ps: List<Pair<String, MarkPart>>): String = ps.joinToString("\n\n") { it.first }.trim()

    /** الكلمة في النص؛ الرقم المشكوك فيه تسبقه علامته. */
    private fun word(w: RichWord) = if (w.doubt) DOUBT + w.text else w.text

    private fun pieces(page: RichPage, sel: Set<Int>): List<Pair<String, MarkPart>> {
        if (sel.isEmpty()) return emptyList()
        val byBlock = sel.groupBy { page.words[it].block }.toSortedMap()
        val lineBlock = HashMap<Int, Int>()
        for (i in sel) lineBlock[page.words[i].line] = page.words[i].block
        val byLine = sel.groupBy { page.words[it].line }

        // الأسهم التي طرفاها داخل التحديد
        val links = page.links.filter { k -> k.from.any { it in lineBlock } && k.to.any { it in lineBlock } }
        val nodeLines = links.flatMap { it.from + it.to }.toHashSet()
        fun nodeText(lines: List<Int>): String {
            val ws = lines.filter { it in byLine }.map { ln -> byLine.getValue(ln).map { page.words[it] } }
            return ws.sortedBy { l -> l.minOf { it.t } }.joinToString(" ") { lineText(it, isRtl(it)) }.trim().removePrefix("• ")
        }
        // أرقام بلا حروف («70 - 100») تتبع اتجاه الصفحة
        val pageRtl = isRtl(page.words)
        val flows = flows(links)
        // سلسلة في صف واحد تبقى في مكانها من الكلام، وأسهم المخطط (بين الصفوف) تُكتب معًا
        val rowOf = page.words.groupBy { it.line }.mapValues { (_, l) -> l.minOf { it.t } to l.maxOf { it.b } }
        fun flat(f: Flow): Boolean {
            val r = f.nodes.mapNotNull { n -> n.mapNotNull { rowOf[it] }.minByOrNull { it.first } }
            return r.size == f.nodes.size && r.maxOf { it.first } < r.minOf { it.second }
        }
        val waiting = flows.toMutableList()
        val levels = levels(page)
        val big = page.words.indices.filter { page.blocks[page.words[it].block] == RichKind.H }.groupBy { page.words[it].block }
            .mapValues { (_, l) -> size(l.map { page.words[it] }) }
        val title = big.values.maxOrNull() ?: 0f
        val under = numberedUnder(page, big.keys)

        val all = page.words.indices.groupBy { page.words[it].block }
        val edges = edges(page)
        val out = ArrayList<Pair<String, MarkPart>>()
        for ((bi, ids) in byBlock) {
            val kind = page.blocks[bi]
            val block = all.getValue(bi).map { page.words[it] }
            // أرقام بلا حروف تتبع اتجاه الصفحة؛ واتجاه الجزء كله لا المظلل منه وحده
            val rtl = if (block.none { w -> w.text.any { it.isLetter() } }) pageRtl else isRtl(block)
            fun put(text: String, from: Int, to: Int, size: Int, k: Char = kind.name[0]) {
                if (text.isNotBlank()) out.add(text to MarkPart(bi, from, to, size, k, bi in edges))
            }
            if (kind != RichKind.T && ids.all { page.words[it].line in nodeLines }) {
                val here = ids.map { page.words[it].line }.toSet()
                val now = waiting.filter { f -> f.nodes.any { n -> n.any { it in here } } }
                if (now.isNotEmpty()) {
                    val put = if (now.all(::flat)) now else waiting.filter { it in now || !flat(it) }
                    waiting.removeAll(put)
                    for (f in put) {
                        val texts = f.nodes.map { nodeText(it) }
                        val rtl = texts.all { t -> t.any { isArabic(it) } }
                        // في النص العربي السهم «←» هو الذي يشير بصريًا إلى الكلمة التالية
                        val arrow = if (f.both) " ↔ " else if (rtl) " ← " else " → "
                        // بند في قائمة فيه سهم («• 5% → …»): يبقى بندًا بين إخوته
                        val dot = if (flat(f) && f.nodes[0].any { l -> l in byLine && lineText(byLine.getValue(l).map { page.words[it] }, rtl).startsWith("• ") }) "• " else ""
                        put(VERBATIM + dot + texts.joinToString(arrow), 0, 0, 1, 'A')
                    }
                }
                continue
            }
            val ws = ids.map { page.words[it] }
            when (kind) {
                RichKind.T -> {
                    val rows = block.map { it.row }.distinct().sorted()
                    val mine = ws.map { it.row }.distinct().sorted()
                    if (ws.map { it.col }.distinct().size > 1) put(tableText(ws, pageRtl), rows.indexOf(mine.first()), rows.indexOf(mine.last()), rows.size)
                    else for (r in mine) put(VERBATIM + tableText(ws.filter { it.row == r }, pageRtl), rows.indexOf(r), rows.indexOf(r), rows.size)
                }
                RichKind.F -> put(VERBATIM + ws.sortedBy { it.l }.joinToString(" ") { it.text }, 0, 0, 1)
                else -> {
                    val order = block.groupBy { it.line }.values.sortedBy { l -> l.map { it.cy }.average() }.map { lineOrder(it, rtl) }
                    val pos = java.util.IdentityHashMap<RichWord, Int>()
                    order.forEach { l -> l.forEach { pos[it] = pos.size } }
                    val picked = java.util.IdentityHashMap<RichWord, Boolean>().apply { ws.forEach { put(it, true) } }
                    val rows = order.map { l -> l.filter { it in picked } }.filter { it.isNotEmpty() }
                    var last = -1
                    val lines = rows.map { l ->
                        l.joinToString(" ") { w ->
                            val p = pos.getValue(w)
                            val hole = last >= 0 && p > last + 1
                            last = p
                            // رقم البند نفسه ليس معلومة تُراجع
                            val t = if (p == 0 && kind == RichKind.L) w.text else word(w)
                            if (hole) HOLE + t else t
                        }.let { polish(it, rtl) }
                    }
                    val from = pos.getValue(rows[0][0])
                    when (kind) {
                        RichKind.H -> put((if (big.getValue(bi) < 0.87f * title || bi in under) "## " else "# ") + lines.joinToString(" "), from, last, block.size)
                        RichKind.L -> put(VERBATIM + "  ".repeat(levels[bi] ?: 0) + joinLines(lines), from, last, block.size)
                        // فقرة فيها معادلة داخل السطر: لا تُغيَّر رموزها
                        else -> put(if (ws.any { it.formula }) VERBATIM + joinLines(lines) else withBreaks(rows, lines, block), from, last, block.size)
                    }
                }
            }
        }
        return out
    }

    /** الأجزاء التي في رأس الصفحة أو تذييلها: سطر واحد في طرفها لا يجاوره نص. */
    private fun edges(page: RichPage): Set<Int> {
        if (page.blocks.size < 3) return emptySet()
        class B(val i: Int, val t: Float, val b: Float, val lines: Int, val n: Int)
        val bs = page.words.groupBy { it.block }.map { (i, l) -> B(i, l.minOf { it.t }, l.maxOf { it.b }, l.distinctBy { it.line }.size, l.size) }
        val h = size(page.words)
        val y0 = bs.minOf { it.t }
        val y1 = bs.maxOf { it.b }
        fun small(b: B) = b.lines == 1 && b.n <= 16 && page.blocks[b.i] != RichKind.T
        val top = bs.filter { it.t < y0 + h }
        val foot = bs.filter { it.b > y1 - 2.2f * h && it.t > y0 + 0.5f * (y1 - y0) }
        return ((if (top.all(::small)) top else emptyList()) + foot.filter(::small)).map { it.i }.toSet()
    }

    private val number = Regex("^\\(?(\\p{Nd}{1,2}|[A-Za-z])[.)-]")

    /** عنوان مرقّم تحت عنوان آخر في الصفحة: مستوى ثانٍ، إلا إن كان ترقيمه يكمل ترقيم الأول. */
    private fun numberedUnder(page: RichPage, heads: Set<Int>): Set<Int> {
        val out = HashSet<Int>()
        var main: String? = null
        for (b in heads.sorted()) {
            val ws = page.words.filter { it.block == b }
            val top = ws.minOf { it.t }
            val first = lineOrder(ws.filter { it.t < top + 0.6f * (it.b - it.t) }, isRtl(ws)).firstOrNull()?.text ?: continue
            val n = number.find(first)?.groupValues?.get(1)
            if (main == null) {
                main = n ?: ""
                continue
            }
            if (n == null) continue
            val next = main.let { m -> m.toIntOrNull()?.let { it + 1 }?.toString() ?: m.singleOrNull()?.let { (it + 1).toString() } }
            if (n == next) main = n else out.add(b)
        }
        return out
    }

    private fun size(ws: List<RichWord>): Float = ws.map { it.b - it.t }.sorted().let { it[it.size / 2] }

    /** مستوى كل بند قائمة في الصفحة من إزاحة بدايته (0 = رئيسي). */
    private fun levels(page: RichPage): Map<Int, Int> {
        val out = HashMap<Int, Int>()
        val stack = ArrayList<Float>()
        val counted = HashMap<String, Triple<Int, Int, Float>>() // شكل الترقيم ← آخر رقم ومستواه وموضعه
        var lastTop = -1f
        for ((bi, ws) in page.words.groupBy { it.block }.toSortedMap()) {
            val kind = page.blocks[bi]
            if (kind != RichKind.L) {
                // سطر يكمل البند الذي قبله لا يقطع القائمة
                if (kind != RichKind.P) {
                    stack.clear()
                    counted.clear()
                }
                continue
            }
            val rtl = isRtl(ws)
            val first = ws.groupBy { it.line }.values.minByOrNull { l -> l.minOf { it.t } }!!
            val x = if (rtl) -first.maxOf { it.r } else first.minOf { it.l }
            val top = first.minOf { it.t }
            val tol = 0.55f * size(first)
            // عمود جديد: قائمة جديدة
            if (top < lastTop) {
                stack.clear()
                counted.clear()
            }
            lastTop = top
            while (stack.isNotEmpty() && x < stack.last() - tol) stack.removeAt(stack.lastIndex)
            if (stack.isEmpty() || x > stack.last() + tol) stack.add(x)
            // «2.» في مستوى «1.» وإن انزاحت قليلًا
            val mark = lineOrder(first, rtl).first().text.let { t -> number.find(t)?.groupValues?.get(1) }
            if (mark != null) {
                val v = mark.toIntOrNull() ?: mark[0].code
                val style = if (mark[0].isDigit()) "1" else if (mark[0].isUpperCase()) "A" else "a"
                counted[style]?.takeIf { it.first == v - 1 && abs(it.third - x) < 3f * size(first) && it.second < stack.size }?.let {
                    while (stack.size > it.second + 1) stack.removeAt(stack.lastIndex)
                    stack[stack.lastIndex] = x
                }
                counted[style] = Triple(v, stack.size - 1, x)
            }
            out[bi] = min(stack.size - 1, 3)
        }
        return out
    }

    /**
     * أسطر الفقرة؛ السطر الذي كان يتسع لأول كلمة بعده انتهى عمدًا (عنوان مربع فوق شرحه)، فيبدأ التالي بالعلامة الخفية.
     */
    private fun withBreaks(rows: List<List<RichWord>>, lines: List<String>, block: List<RichWord>): String {
        val width = block.groupBy { it.line }.values.maxOf { l -> l.maxOf { it.r } - l.minOf { it.l } }
        val sb = StringBuilder(lines[0])
        for (i in 1 until rows.size) {
            val line = rows[i - 1][0].line
            val a = block.filter { it.line == line }
            val next = rows[i].first()
            val need = a.maxOf { it.r } - a.minOf { it.l } + 0.3f * size(a) + (next.r - next.l)
            sb.append('\n')
            // سطر أول منزاح عن أول الفقرة لكنه بلغ آخرها: لم ينته عمدًا
            val left = if (isRtl(block)) a.minOf { it.l } - block.minOf { it.l } else block.maxOf { it.r } - a.maxOf { it.r }
            if (need < 0.98f * width && left > 0.02f * width && lines[i][0] != HOLE) sb.append(VERBATIM)
            sb.append(lines[i])
        }
        return sb.toString()
    }

    /** يجمع الأسطر مع إصلاح الكلمة المقسومة بشرطة. */
    private fun joinLines(lines: List<String>): String =
        lines.joinToString("\n").replace(Regex("(\\p{Ll})[-‐]\\n(\\p{Ll})"), "$1$2").replace('\n', ' ')

    private fun tableText(ws: List<RichWord>, pageRtl: Boolean): String {
        val rows = ws.map { it.row }.distinct().sorted()
        val cols = (ws.minOf { it.col }..ws.maxOf { it.col }).toList()
        // خلية أرقام بلا حروف تتبع اتجاه الجدول
        val rtl = if (ws.none { w -> w.text.any { it.isLetter() } }) pageRtl else isRtl(ws)
        fun dir(l: List<RichWord>) = if (l.none { w -> w.text.any { it.isLetter() } }) rtl else isRtl(l)
        fun cell(r: Int, c: Int): String {
            val w = ws.filter { it.row == r && it.col == c }
            if (w.isEmpty()) return ""
            return w.groupBy { it.line }.values.sortedBy { l -> l.map { it.cy }.average() }
                .joinToString(" ") { l -> lineOrder(l, dir(l)).joinToString(" ") { word(it) } }.replace("|", "/")
        }
        if (cols.size == 1) return rows.joinToString(" ") { cell(it, cols[0]) }
        return rows.joinToString("\n") { r -> cols.joinToString(" | ") { cell(r, it) } }
    }

    private class Flow(val nodes: List<List<Int>>, val both: Boolean)

    /** يصل الأسهم المتتابعة: A → B ثم B → C تصبح A → B → C، ويبقى التفرع في أسطر منفصلة. */
    private fun flows(links: List<RichLink>): List<Flow> {
        val out = ArrayList<Flow>()
        links.filter { it.both }.forEach { out.add(Flow(listOf(it.from, it.to), true)) }
        val left = links.filter { !it.both }.toMutableList()
        while (left.isNotEmpty()) {
            val start = left.firstOrNull { k -> left.none { it.to == k.from } } ?: left.first()
            left.remove(start)
            val chain = arrayListOf(start.from, start.to)
            while (true) {
                val next = left.filter { it.from == chain.last() }
                // نقطة تفرع أو التقاء: تتوقف السلسلة عندها
                if (next.size != 1 || left.any { it.to == chain.last() }) break
                left.remove(next[0])
                chain.add(next[0].to)
                if (next[0].to == chain.first()) break
            }
            out.add(Flow(chain, false))
        }
        return out
    }
}
