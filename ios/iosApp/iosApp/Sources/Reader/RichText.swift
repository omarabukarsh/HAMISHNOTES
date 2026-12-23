import Foundation

/// يبني نص الملخص من القراءة المحسّنة للجزء المحدد، بنفس صيغة TextLayout.buildText (فقرات، "# " عنوان، " | " خلايا).
enum RichText {
    /// علامة غير مرئية في بداية فقرة: تدخل الملخص كما هي (بند قائمة، معادلة، سهم) دون دمج أو تعديل حروف.
    static let VERBATIM: Character = "\u{2063}"
    /// علامة غير مرئية قبل كلمة تُرك قبلها كلام غير مظلل من الفقرة نفسها.
    static let HOLE: Character = "\u{2064}"
    /// علامة غير مرئية قبل رقم لم تتفق عليه القراءات.
    static let DOUBT: Character = "\u{2062}"

    static let verbatim = String(VERBATIM), hole = String(HOLE), doubt = String(DOUBT)

    /// النص بلا علاماتنا الخفية، كما يُنسخ أو يُبحث فيه.
    static func bare(_ s: String) -> String {
        var out = String.UnicodeScalarView()
        for u in s.unicodeScalars where !(0x2062...0x2064).contains(u.value) { out.append(u) }
        return String(out)
    }

    private static let units: Set<String> = [
        "mg", "g", "kg", "mcg", "ml", "l", "dl", "mm", "cm", "m", "km", "mmol", "mol", "iu", "hz", "khz", "mhz",
        "kpa", "mpa", "pa", "kn", "n", "v", "mv", "a", "ma", "w", "kw", "s", "ms", "h", "min", "°c", "bpm", "mg/dl", "mg/kg", "mmhg"
    ]

    static func isArabic(_ u: Unicode.Scalar) -> Bool {
        let v = u.value
        return (0x0600...0x06FF).contains(v) || (0x0750...0x077F).contains(v) || (0xFB50...0xFDFF).contains(v) || (0xFE70...0xFEFC).contains(v)
    }
    static func hasArabic(_ s: String) -> Bool { s.unicodeScalars.contains(where: isArabic) }
    static func isLetter(_ u: Unicode.Scalar) -> Bool {
        switch u.properties.generalCategory {
        case .uppercaseLetter, .lowercaseLetter, .titlecaseLetter, .modifierLetter, .otherLetter: return true
        default: return false
        }
    }
    static func isDigit(_ u: Unicode.Scalar) -> Bool { u.properties.generalCategory == .decimalNumber }
    static func hasLetter(_ s: String) -> Bool { s.unicodeScalars.contains(where: isLetter) }

    private static func arabicLetters(_ s: String) -> Int { s.unicodeScalars.reduce(0) { $0 + (isArabic($1) && isLetter($1) ? 1 : 0) } }
    private static func latinLetters(_ s: String) -> Int { s.unicodeScalars.reduce(0) { $0 + (isLetter($1) && !isArabic($1) ? 1 : 0) } }

    /// اتجاه مجموعة كلمات: عربية إن غلبت الحروف العربية. المعادلات لا تُحسب.
    static func isRtl(_ words: [RichWord]) -> Bool {
        var ar = 0, la = 0
        for w in words where !w.formula { ar += arabicLetters(w.text); la += latinLetters(w.text) }
        return ar > 0 && ar * 2 >= la
    }

    /// كلمات سطر واحد بترتيبها المنطقي (المقاطع الإنجليزية داخل السطر العربي تبقى من اليسار لليمين).
    static func lineOrder(_ words: [RichWord], _ rtl: Bool) -> [RichWord] { lineOrderIds(words, rtl).map { words[$0] } }

    /// الترتيب نفسه بمواضع الكلمات في القائمة.
    static func lineOrderIds(_ words: [RichWord], _ rtl: Bool) -> [Int] {
        if !rtl { return words.indices.sorted { (words[$0].l, $0) < (words[$1].l, $1) } }
        let vis = words.indices.sorted { words[$0].r == words[$1].r ? $0 < $1 : words[$0].r > words[$1].r }
        func ltr(_ i: Int) -> Bool {
            let w = words[i]
            if w.formula { return true }
            return arabicLetters(w.text) == 0 && w.text.unicodeScalars.contains { isLetter($0) || isDigit($0) || $0 == "-" || $0 == "–" }
        }
        var out: [Int] = []
        var i = 0
        while i < vis.count {
            if !ltr(vis[i]) {
                out.append(vis[i])
                i += 1
                continue
            }
            var j = i
            while j < vis.count && ltr(vis[j]) { j += 1 }
            // من اليسار لليمين كما تظهر
            let run = Array(vis[i..<j].reversed())
            // «5 mg» داخل نص عربي تُرسم والرقم إلى يمين الوحدة؛ والأرقام وحدها تتبع اتجاه السطر
            let latin = run.contains { !words[$0].formula && latinLetters(words[$0].text) > 0 }
            if !latin {
                out += run.reversed()
            } else if run.count == 2, units.contains(words[run[0]].text.lowercased().trimEnd(".,،")),
                      let d = words[run[1]].text.unicodeScalars.first, isDigit(d) {
                out += run.reversed()
            } else {
                out += run
            }
            i = j
        }
        return out
    }

    static func lineText(_ words: [RichWord], _ rtl: Bool) -> String {
        polish(lineOrder(words, rtl).map { $0.text == "|" ? BAR : $0.text }.joined(separator: " "), rtl)
    }

    /// علامات السطر العربي التي حفظها الملف في غير مكانها.
    private static func polish(_ s: String, _ rtl: Bool) -> String {
        if !rtl { return s }
        var t = s
        if t.contains("(") || t.contains(")") {
            t = t.replacing(after, "$2$1").replacing(shut, "($1)")
            t = t.replacing(lone, "($1)")
            t = t.replacing(twin, "($1)")
            let u = t as NSString
            t = t.replacing(turned) { g, at in
                let glued = at > 0 && Unicode.Scalar(u.character(at: at - 1)).map(isLetter) == true
                return (glued ? " (" : "(") + g[1] + ")"
            }
        }
        return t.replacing(late, "$1$3$2")
    }

    /// «(الوهيبي، 2021 (»: قوس الإغلاق في كلمة وحده لم ينعكس.
    private static let shut = rx("\\(([^()\\n]*[0-9]) \\((?=[\\s.،,؛:]|$)")
    /// «الجدول 5) (»: القوسان بعد الرقم وهما حوله.
    private static let lone = rx("(?<![(\\p{Nd}.])(\\p{Nd}{1,4})\\) \\((?=[\\s.،,؛:]|$)")
    /// «المدمج Embedded Insurance) )»: قوس الفتح جاء بعد الإنجليزي مغلقًا.
    private static let twin = rx("(?<![(][^()\\n]{0,90})(?<!\\S)([A-Za-z][^()\\n\\u0600-\\u06FF]{1,80})\\) ?\\)(?=[\\s.،,؛:]|$)")
    /// «)164 معلمًا ومعلمة)»: لا قوس مفتوحًا قبله، فالأول هو الفاتح.
    private static let turned = rx("(?<![(][^()\\n]{0,90})(?:(?<=\\p{L}{2})|(?<!\\S))\\)(?=[\\p{L}\\p{Nd}])([^()\\n]{1,90})(?<!\\s[\\p{L}\\p{Nd}])\\)")
    /// «أولا:ً»: تشكيل الحرف جاء بعد علامة الترقيم.
    private static let late = rx("([\\u0621-\\u064A])([:.،؛])([\\u064B-\\u0652])")
    /// «:(Digital Transformation)»: العلامة المرسومة عن يسار القوس الإنجليزي هي بعده في السطر العربي.
    private static let after = rx("(?<![^\\s])([.،,:؛]+)(\\([^()\\n\\u0600-\\u06FF]*[A-Za-z][^()\\n\\u0600-\\u06FF]*\\))(?![^\\s])")

    /// «|» في كلام الصفحة ليس فاصل خانات: يُكتب بخط رأسي مماثل.
    private static let BAR = "│"

    private struct Box {
        var l: CGFloat, t: CGFloat, r: CGFloat, b: CGFloat
        init(_ ws: [RichWord]) { l = ws.low { $0.l }; t = ws.low { $0.t }; r = ws.high { $0.r }; b = ws.high { $0.b } }
        func holds(_ w: OcrWord) -> Bool {
            let cx = (w.l + w.r) / 2, cy = (w.t + w.b) / 2
            return cx >= l && cx <= r && cy >= t && cy <= b
        }
    }

    /// الكلمات المحسّنة الواقعة في الجزء المحدد.
    /// base كل كلمات القراءة العادية، و idx المحدد منها (التحديد نفسه يتم عليها).
    static func select(_ page: RichPage, _ base: [OcrWord], _ idx: [Int]) -> Set<Int> {
        let rects = TextLayout.rectsFor(base, idx)
        if rects.isEmpty { return [] }
        let picked = Set(idx)
        var out = Set<Int>(), touched = Set<Int>()
        for (line, ids) in page.words.indices.grouped({ page.words[$0].line }) {
            let q = Box(ids.map { page.words[$0] })
            let rows = rects.filter { s in
                let over = min(s.b, q.b) - max(s.t, q.t)
                return over > 0.4 * min(s.b - s.t, q.b - q.t) && min(s.r, q.r) > max(s.l, q.l)
            }
            if rows.isEmpty { continue }
            // تغطية السطر كاملًا تقريبًا = كل كلماته (حدود القراءتين لا تتطابق تمامًا)
            let inLine = base.indices.filter { q.holds(base[$0]) }
            let whole = !inLine.isEmpty && inLine.allSatisfy { picked.contains($0) }
            var any = false
            for i in ids {
                let w = page.words[i]
                var hit = whole || rows.contains { w.cx >= $0.l && w.cx <= $0.r }
                if !hit && w.formula { hit = rows.contains { min($0.r, w.r) - max($0.l, w.l) > 0.3 * (w.r - w.l) } }
                if hit { out.insert(i); any = true }
            }
            if any { touched.insert(line) }
        }
        // سطر لم تره القراءة العادية أصلًا (عربي داخل صورة) بين سطرين محددين من الجزء نفسه: يدخل معهما
        for (_, ids) in page.words.indices.grouped({ page.words[$0].block }) {
            let lines = ids.grouped { page.words[$0].line }
            let sel = lines.filter { touched.contains($0.key) }
            if sel.count < 2 { continue }
            let all = Box(sel.flatMap { $0.items }.map { page.words[$0] })
            for (ln, li) in lines where !touched.contains(ln) {
                let ws = li.map { page.words[$0] }
                let q = Box(ws)
                if q.t < all.t || q.b > all.b { continue }
                let seen = base.contains { w in ws.contains { Box([$0]).holds(w) } }
                if !seen { out.formUnion(li) }
            }
        }
        return out
    }

    /// ترتيب كلمات القراءة العادية عمودًا بعد عمود (فهارس base بالترتيب)، ليبقى التحديد داخل العمود.
    /// nil = لا أعمدة متجاورة في الصفحة، فيبقى الترتيب كما هو.
    static func columnOrder(_ page: RichPage, _ base: [OcrWord]) -> [Int]? {
        struct Line { var block: Int; var row: Int; var q: Box }
        let lines: [Line] = page.words.grouped { $0.line }.map { _, ws in
            let table = page.blocks[ws[0].block] == .T
            return Line(block: ws[0].block, row: table ? ws[0].row : -1, q: Box(ws))
        }
        if lines.isEmpty || base.isEmpty { return nil }
        let blocks = page.words.filter { page.blocks[$0.block] != .T }.grouped { $0.block }.map { Box($0.items) }
        var columns = false
        for i in blocks.indices where !columns {
            for k in blocks.indices.dropFirst(i + 1) {
                let a = blocks[i], c = blocks[k]
                if (a.r <= c.l || c.r <= a.l) && min(a.b, c.b) - max(a.t, c.t) > 0.3 * min(a.b - a.t, c.b - c.t) { columns = true; break }
            }
        }
        if !columns { return nil }
        let at: [Line] = base.map { w in
            let cx = (w.l + w.r) / 2, cy = (w.t + w.b) / 2
            var best = lines[0]
            var bestD = CGFloat.greatestFiniteMagnitude
            for q in lines {
                let dx = max(0, q.q.l - cx, cx - q.q.r), dy = max(0, q.q.t - cy, cy - q.q.b)
                // داخل سطرين متداخلين: الأقصر
                let d = dx * dx + dy * dy + (dx == 0 && dy == 0 ? (q.q.b - q.q.t) * 1e-6 : 0)
                if d < bestD { bestD = d; best = q }
            }
            return best
        }
        return base.indices.sorted { i, k in
            let a = at[i], b = at[k]
            if a.block != b.block { return a.block < b.block }
            if a.row != b.row { return a.row < b.row }
            if a.row < 0 {
                let x = a.q.t + a.q.b, y = b.q.t + b.q.b
                if x != y { return x < y }
            }
            return i < k
        }
    }

    /// كلمة عادية ككلمة محسّنة؛ line يحمل فهرسها.
    static func plain(_ w: OcrWord, _ k: Int) -> RichWord { RichWord(text: w.text, l: w.l, t: w.t, r: w.r, b: w.b, line: k, block: 0) }

    /// يعيد ترتيب كلمات كل سطر عربي في السلسلة من يمينه.
    static func byLines(_ seq: [Int], _ base: [OcrWord]) -> [Int] {
        var out: [Int] = []
        var i = 0
        while i < seq.count {
            var j = i
            while j < seq.count && base[seq[j]].line == base[seq[i]].line { j += 1 }
            let run = Array(seq[i..<j])
            let ws = run.map { plain(base[$0], $0) }
            out += isRtl(ws) ? lineOrder(ws, true).map { $0.line } : run
            i = j
        }
        return out
    }

    /// ترتيب القراءة كلمة كلمة: عمودًا بعد عمود، والسطر العربي من يمينه. به يُعرف هل تمييزان متلاصقان في الكلام.
    static func readingOrder(_ page: RichPage, _ base: [OcrWord]) -> [Int] {
        byLines(columnOrder(page, base) ?? TextLayout.visualRows(base, Array(base.indices)).flatMap { $0 }, base)
    }

    typealias Piece = (text: String, part: MarkPart)

    static func build(_ page: RichPage, _ base: [OcrWord], _ idx: [Int]) -> String { join(pieces(page, select(page, base, idx))) }

    /// النص ومعه موضع كل فقرة منه في الصفحة.
    static func buildWithSource(_ page: RichPage, _ base: [OcrWord], _ idx: [Int]) -> (String, MarkSource) {
        let ps = pieces(page, select(page, base, idx))
        return (join(ps), MarkSource(page: page.print, parts: ps.map { $0.part }))
    }

    static func buildAll(_ page: RichPage) -> String { join(pieces(page, Set(page.words.indices))) }

    private static func join(_ ps: [Piece]) -> String { ps.map { $0.text }.joined(separator: "\n\n").trimmed() }

    /// الكلمة في النص؛ الرقم المشكوك فيه تسبقه علامته.
    private static func word(_ w: RichWord) -> String { w.doubt ? doubt + w.text : w.text }

    private static func pieces(_ page: RichPage, _ sel: Set<Int>) -> [Piece] {
        if sel.isEmpty { return [] }
        let W = page.words
        let ordered = sel.sorted()
        let byLine = Dictionary(grouping: ordered) { W[$0].line }

        // الأسهم التي طرفاها داخل التحديد
        let links = page.links.filter { k in k.from.contains { byLine[$0] != nil } && k.to.contains { byLine[$0] != nil } }
        let nodeLines = Set(links.flatMap { $0.from + $0.to })
        func nodeText(_ lines: [Int]) -> String {
            let ws = lines.compactMap { byLine[$0]?.map { W[$0] } }.sorted { $0.low { $0.t } < $1.low { $0.t } }
            let s = ws.map { lineText($0, isRtl($0)) }.joined(separator: " ").trimmed()
            return s.hasPrefix("• ") ? String(s.dropFirst(2)) : s
        }
        // أرقام بلا حروف («70 - 100») تتبع اتجاه الصفحة
        let pageRtl = isRtl(W)
        let rowOf = Dictionary(grouping: W) { $0.line }.mapValues { l in (t: l.low { $0.t }, b: l.high { $0.b }) }
        // سلسلة في صف واحد تبقى في مكانها من الكلام، وأسهم المخطط (بين الصفوف) تُكتب معًا
        func flat(_ f: Flow) -> Bool {
            let r = f.nodes.compactMap { n in n.compactMap { rowOf[$0] }.min { $0.t < $1.t } }
            return r.count == f.nodes.count && r.map { $0.t }.max()! < r.map { $0.b }.min()!
        }
        var waiting = flows(links)
        let level = levels(page)
        let all = Dictionary(grouping: W.indices) { W[$0].block }
        var big: [Int: CGFloat] = [:]
        for (b, ids) in all where page.blocks[b] == .H { big[b] = size(ids.map { W[$0] }) }
        let title = big.values.max() ?? 0
        let under = numberedUnder(page, Array(big.keys))
        let edge = edges(page)

        var out: [Piece] = []
        for (bi, ids) in ordered.grouped({ W[$0].block }).sorted(by: { $0.key < $1.key }) {
            let kind = page.blocks[bi]
            let blockIds = all[bi]!
            let block = blockIds.map { W[$0] }
            // أرقام بلا حروف تتبع اتجاه الصفحة؛ واتجاه الجزء كله لا المظلل منه وحده
            let rtl = block.contains { hasLetter($0.text) } ? isRtl(block) : pageRtl
            func put(_ text: String, _ from: Int, _ to: Int, _ size: Int, _ k: String? = nil) {
                if text.isBlank { return }
                out.append((text, MarkPart(block: bi, from: from, to: to, size: size, kind: k ?? kind.rawValue, edge: edge.contains(bi))))
            }
            if kind != .T && ids.allSatisfy({ nodeLines.contains(W[$0].line) }) {
                let here = Set(ids.map { W[$0].line })
                let now = waiting.filter { f in f.nodes.contains { n in n.contains { here.contains($0) } } }
                if !now.isEmpty {
                    let some = now.allSatisfy(flat) ? now : waiting.filter { f in !flat(f) || now.contains { $0 === f } }
                    waiting.removeAll { f in some.contains { $0 === f } }
                    for f in some { put(verbatim + flowText(f, flat(f), nodeText, { byLine[$0].map { lineText($0.map { W[$0] }, rtl) } }), 0, 0, 1, "A") }
                }
                continue
            }
            let ws = ids.map { W[$0] }
            switch kind {
            case .T:
                let rows = block.map { $0.row }.unique().sorted(), mine = ws.map { $0.row }.unique().sorted()
                func at(_ r: Int) -> Int { rows.firstIndex(of: r) ?? 0 }
                if Set(ws.map { $0.col }).count > 1 { put(tableText(ws, pageRtl), at(mine.first!), at(mine.last!), rows.count) } else {
                    for r in mine { put(verbatim + tableText(ws.filter { $0.row == r }, pageRtl), at(r), at(r), rows.count) }
                }
            case .F:
                put(verbatim + ws.sorted { $0.l < $1.l }.map { $0.text }.joined(separator: " "), 0, 0, 1)
            default:
                let order: [[Int]] = topDown(blockIds, W).map { l -> [Int] in lineOrderIds(l.map { W[$0] }, rtl).map { l[$0] } }
                var pos: [Int: Int] = [:]
                for i in order.joined() { pos[i] = pos.count }
                let mine = Set(ids)
                let rows = order.map { $0.filter { mine.contains($0) } }.filter { !$0.isEmpty }
                var last = -1
                var lines: [String] = []
                for l in rows {
                    var parts: [String] = []
                    for i in l {
                        let p = pos[i]!
                        let gap = last >= 0 && p > last + 1
                        last = p
                        // رقم البند نفسه ليس معلومة تُراجع
                        let t = p == 0 && kind == .L ? W[i].text : word(W[i])
                        parts.append(gap ? hole + t : t)
                    }
                    lines.append(polish(parts.joined(separator: " "), rtl))
                }
                let from = pos[rows[0][0]]!
                if kind == .H {
                    put((big[bi]! < 0.87 * title || under.contains(bi) ? "## " : "# ") + lines.joined(separator: " "), from, last, block.count)
                } else if kind == .L {
                    put(verbatim + String(repeating: "  ", count: level[bi] ?? 0) + joinLines(lines), from, last, block.count)
                } else {
                    // فقرة فيها معادلة داخل السطر: لا تُغيَّر رموزها
                    put(ws.contains { $0.formula } ? verbatim + joinLines(lines) : withBreaks(rows.map { $0.map { W[$0] } }, lines, block), from, last, block.count)
                }
            }
        }
        return out
    }

    /// أسطر كلمات (بفهارسها) من الأعلى إلى الأسفل حسب متوسط ارتفاع كلماتها.
    private static func topDown(_ ids: [Int], _ W: [RichWord]) -> [[Int]] {
        var rows: [(y: CGFloat, ids: [Int])] = []
        for (_, items) in ids.grouped({ W[$0].line }) {
            let sum: CGFloat = items.map { W[$0].cy }.reduce(0, +)
            rows.append((sum / CGFloat(items.count), items))
        }
        return rows.sorted { $0.y < $1.y }.map { $0.ids }
    }

    private static func flowText(_ f: Flow, _ flat: Bool, _ nodeText: ([Int]) -> String, _ line: (Int) -> String?) -> String {
        let texts = f.nodes.map(nodeText)
        let rtl = texts.allSatisfy(hasArabic)
        // في النص العربي السهم «←» هو الذي يشير بصريًا إلى الكلمة التالية
        let arrow = f.both ? " ↔ " : rtl ? " ← " : " → "
        // بند في قائمة فيه سهم («• 5% → …»): يبقى بندًا بين إخوته
        let dot = flat && f.nodes[0].contains { line($0)?.hasPrefix("• ") == true }
        return (dot ? "• " : "") + texts.joined(separator: arrow)
    }

    /// الأجزاء التي في رأس الصفحة أو تذييلها: سطر واحد في طرفها لا يجاوره نص.
    private static func edges(_ page: RichPage) -> Set<Int> {
        if page.blocks.count < 3 { return [] }
        struct B { var i: Int; var t: CGFloat; var b: CGFloat; var small: Bool }
        let bs: [B] = page.words.grouped { $0.block }.map { i, l in
            B(i: i, t: l.low { $0.t }, b: l.high { $0.b }, small: Set(l.map { $0.line }).count == 1 && l.count <= 16 && page.blocks[i] != .T)
        }
        if bs.isEmpty { return [] }
        let h = size(page.words)
        let y0 = bs.low { $0.t }, y1 = bs.high { $0.b }
        let top = bs.filter { $0.t < y0 + h }
        let foot = bs.filter { $0.b > y1 - 2.2 * h && $0.t > y0 + 0.5 * (y1 - y0) && $0.small }
        return Set(((top.allSatisfy { $0.small } ? top : []) + foot).map { $0.i })
    }

    private static let number = rx("^\\(?(\\p{Nd}{1,2}|[A-Za-z])[.)-]")

    /// عنوان مرقّم تحت عنوان آخر في الصفحة: مستوى ثانٍ، إلا إن كان ترقيمه يكمل ترقيم الأول.
    private static func numberedUnder(_ page: RichPage, _ heads: [Int]) -> Set<Int> {
        var out = Set<Int>()
        var main: String? = nil
        for b in heads.sorted() {
            let ws = page.words.filter { $0.block == b }
            let top = ws.low { $0.t }
            guard let first = lineOrder(ws.filter { $0.t < top + 0.6 * ($0.b - $0.t) }, isRtl(ws)).first?.text else { continue }
            let n = first.groups(number)?[1]
            guard let m = main else { main = n ?? ""; continue }
            guard let n = n else { continue }
            var next: String? = nil
            if let v = Int(m) { next = String(v + 1) } else if m.unicodeScalars.count == 1, let u = m.unicodeScalars.first, let v = Unicode.Scalar(u.value + 1) { next = String(Character(v)) }
            if n == next { main = n } else { out.insert(b) }
        }
        return out
    }

    private static func size(_ ws: [RichWord]) -> CGFloat { let h = ws.map { $0.b - $0.t }.sorted(); return h.isEmpty ? 0 : h[h.count / 2] }

    /// مستوى كل بند قائمة في الصفحة من إزاحة بدايته (0 = رئيسي).
    private static func levels(_ page: RichPage) -> [Int: Int] {
        var out: [Int: Int] = [:]
        var stack: [CGFloat] = []
        // شكل الترقيم ← آخر رقم ومستواه وموضعه
        var counted: [String: (v: Int, level: Int, x: CGFloat)] = [:]
        var lastTop: CGFloat = -1
        for (bi, ws) in page.words.grouped({ $0.block }).sorted(by: { $0.key < $1.key }) {
            let kind = page.blocks[bi]
            if kind != .L {
                // سطر يكمل البند الذي قبله لا يقطع القائمة
                if kind != .P { stack = []; counted = [:] }
                continue
            }
            let rtl = isRtl(ws)
            let first = ws.grouped { $0.line }.map { $0.items }.min { $0.low { $0.t } < $1.low { $0.t } }!
            let x = rtl ? -first.high { $0.r } : first.low { $0.l }
            let top = first.low { $0.t }, h = size(first)
            let tol = 0.55 * h
            // عمود جديد: قائمة جديدة
            if top < lastTop { stack = []; counted = [:] }
            lastTop = top
            while let s = stack.last, x < s - tol { stack.removeLast() }
            if stack.isEmpty || x > stack.last! + tol { stack.append(x) }
            // «2.» في مستوى «1.» وإن انزاحت قليلًا
            if let mark = lineOrder(first, rtl).first?.text.groups(number)?[1], let u = mark.unicodeScalars.first {
                let v = Int(mark) ?? Int(u.value)
                let style = isDigit(u) ? "1" : u.properties.isUppercase ? "A" : "a"
                if let c = counted[style], c.v == v - 1, abs(c.x - x) < 3 * h, c.level < stack.count {
                    while stack.count > c.level + 1 { stack.removeLast() }
                    stack[stack.count - 1] = x
                }
                counted[style] = (v, stack.count - 1, x)
            }
            out[bi] = min(stack.count - 1, 3)
        }
        return out
    }

    /// أسطر الفقرة؛ السطر الذي كان يتسع لأول كلمة بعده انتهى عمدًا (عنوان مربع فوق شرحه)، فيبدأ التالي بالعلامة الخفية.
    private static func withBreaks(_ rows: [[RichWord]], _ lines: [String], _ block: [RichWord]) -> String {
        let q = Box(block)
        let width = block.grouped { $0.line }.high { l in l.items.high { $0.r } - l.items.low { $0.l } }
        let rtl = isRtl(block)
        var s = lines[0]
        for i in rows.indices.dropFirst() {
            let a = block.filter { $0.line == rows[i - 1][0].line }
            let p = Box(a), next = rows[i][0]
            let need: CGFloat = p.r - p.l + 0.3 * size(a) + (next.r - next.l)
            s += "\n"
            // سطر أول منزاح عن أول الفقرة لكنه بلغ آخرها: لم ينته عمدًا
            let left = rtl ? p.l - q.l : q.r - p.r
            if need < 0.98 * width && left > 0.02 * width && lines[i].first != HOLE { s += verbatim }
            s += lines[i]
        }
        return s
    }

    private static let split = rx("(\\p{Ll})[-‐]\\n(\\p{Ll})")

    /// يجمع الأسطر مع إصلاح الكلمة المقسومة بشرطة.
    private static func joinLines(_ lines: [String]) -> String {
        lines.joined(separator: "\n").replacing(split, "$1$2").replacingOccurrences(of: "\n", with: " ")
    }

    private static func tableText(_ ws: [RichWord], _ pageRtl: Bool) -> String {
        let rows = ws.map { $0.row }.unique().sorted()
        let cols = Array(ws.map { $0.col }.min()!...ws.map { $0.col }.max()!)
        // خلية أرقام بلا حروف تتبع اتجاه الجدول
        let rtl = ws.contains { hasLetter($0.text) } ? isRtl(ws) : pageRtl
        func cell(_ r: Int, _ c: Int) -> String {
            let ids = ws.indices.filter { ws[$0].row == r && ws[$0].col == c }
            var lines: [String] = []
            for ln in topDown(ids, ws) {
                let l = ln.map { ws[$0] }
                let d = l.contains { hasLetter($0.text) } ? isRtl(l) : rtl
                lines.append(lineOrder(l, d).map(word).joined(separator: " "))
            }
            return lines.joined(separator: " ").replacingOccurrences(of: "|", with: "/")
        }
        if cols.count == 1 { return rows.map { cell($0, cols[0]) }.joined(separator: " ") }
        return rows.map { r in cols.map { cell(r, $0) }.joined(separator: " | ") }.joined(separator: "\n")
    }

    private final class Flow {
        let nodes: [[Int]]
        let both: Bool
        init(_ nodes: [[Int]], _ both: Bool) { self.nodes = nodes; self.both = both }
    }

    /// يصل الأسهم المتتابعة: A → B ثم B → C تصبح A → B → C، ويبقى التفرع في أسطر منفصلة.
    private static func flows(_ links: [RichLink]) -> [Flow] {
        var out = links.filter { $0.both }.map { Flow([$0.from, $0.to], true) }
        var left = links.filter { !$0.both }
        while !left.isEmpty {
            let s = left.firstIndex { k in !left.contains { $0.to == k.from } } ?? 0
            let start = left.remove(at: s)
            var chain = [start.from, start.to]
            while true {
                let next = left.indices.filter { left[$0].from == chain.last! }
                // نقطة تفرع أو التقاء: تتوقف السلسلة عندها
                if next.count != 1 || left.contains(where: { $0.to == chain.last! }) { break }
                let n = left.remove(at: next[0])
                chain.append(n.to)
                if n.to == chain[0] { break }
            }
            out.append(Flow(chain, false))
        }
        return out
    }
}
