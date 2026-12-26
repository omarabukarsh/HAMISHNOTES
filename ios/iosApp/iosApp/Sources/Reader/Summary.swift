import Foundation

/// بناء الملخص من التمييزات: عناوين وفقرات وبنود وجداول، بكلمات الصفحة نفسها.
enum Summary {
    // أثناء البناء فقط: موضع كلام غير مظلل، ورقم مشكوك فيه (الحرف نفسه يحمل ترتيبه في التمييز)
    private static let GAP: Character = "\u{E100}"
    private static let gapText = "\u{E100}"
    private static let doubt0: UInt32 = 0xE200
    private static let doubtsMax = 0x0C00
    private static func doubtOf(_ u: Unicode.Scalar) -> Int? {
        let d = Int(u.value) - Int(doubt0)
        return d >= 0 && d < doubtsMax ? d : nil
    }

    private enum Kind {
        case heading(String, Int)
        case table([[String]])
        /// verbatim: معادلة أو أسهم أو بند قائمة؛ يظهر كما هو دون دمج ولا تنظيف. level = مستوى البند.
        case para(String, verbatim: Bool, level: Int)
    }

    private struct Piece {
        var kind: Kind
        /// موضعها في الصفحة، إن عُرف.
        var part: MarkPart? = nil
    }

    private typealias Parsed = (mark: TextMark, pieces: [Piece])

    private static let paraSplit = rx("\\n\\s*\\n")
    private static let nonWord = rx("[^\\p{L}\\p{N}]+")

    private static func bareV(_ s: String) -> String { s.replacingOccurrences(of: RichText.verbatim, with: "") }

    /// يقرأ صيغة نص التمييز: فقرات بسطر فارغ، "# " عنوان، " | " بين خلايا الجدول.
    private static func parse(_ mark: TextMark) -> [Piece] {
        var n = 0
        var v = String.UnicodeScalarView()
        for u in mark.text.unicodeScalars {
            switch u.value {
            case 0x0D: break
            case 0x2064: v.append(Unicode.Scalar(0xE100)!)
            case 0x2062: if n < doubtsMax { v.append(Unicode.Scalar(doubt0 + UInt32(n))!); n += 1 }
            default: v.append(u)
            }
        }
        let paragraphs = String(v).replacing(paraSplit, "\u{0}").components(separatedBy: "\u{0}")
            .map { $0.components(separatedBy: "\n").map { $0.trimmed() }.filter { !$0.isEmpty } }.filter { !$0.isEmpty }
        // المستخدم قد يعدّل النص: المواضع صالحة ما دامت الفقرات بعددها
        let source = mark.source.flatMap { $0.parts.count == paragraphs.count ? $0.parts : nil }
        var out: [Piece] = []
        for (i, lines) in paragraphs.enumerated() {
            let part = source?[i]
            let first = lines[0]
            if first.first == RichText.VERBATIM {
                let pad = first.dropFirst().prefix { $0 == " " }.count
                out.append(Piece(kind: .para(bareV(lines.joined(separator: "\n")).trimmed(), verbatim: true, level: pad / 2), part: part))
            } else if first.hasPrefix("# ") || first.hasPrefix("## ") {
                let sub = first.hasPrefix("## ")
                out.append(Piece(kind: .heading(String(first.dropFirst(sub ? 3 : 2)).trimmed(), sub ? 2 : 1), part: lines.count == 1 ? part : nil))
                if lines.count > 1 { out.append(Piece(kind: .para(lines.dropFirst().joined(separator: "\n"), verbatim: false, level: 0))) }
            } else if lines.allSatisfy({ $0.contains("|") }) {
                out.append(Piece(kind: .table(lines.map { l in l.components(separatedBy: "|").map { bareV($0).trimmed() } }), part: part))
            } else {
                out.append(Piece(kind: .para(lines.joined(separator: "\n"), verbatim: false, level: 0), part: part))
            }
        }
        return out
    }

    private static func norm(_ s: String) -> String { s.lowercased().replacing(nonWord, " ").trimmed() }

    /// مواضع الأرقام المشكوك فيها، ونص بلا علامات البناء.
    private static func reveal(_ raw: String, _ mark: String, row: Int = -1, col: Int = -1) -> (String, [Doubt]) {
        var s = Array(raw.unicodeScalars)
        let gap = Unicode.Scalar(0xE100)!
        if let k = s.firstIndex(where: { $0 != " " }), s[k] == gap { s = Array(s.drop { $0 == " " || $0 == gap }) }
        if !s.contains(where: { $0 == gap || doubtOf($0) != nil }) { return (String(String.UnicodeScalarView(s)), []) }
        var out = ""
        var ds: [Doubt] = []
        var i = 0
        while i < s.count {
            let c = s[i]
            i += 1
            if c == gap { out += "… "; continue }
            guard let n = doubtOf(c) else { out.unicodeScalars.append(c); continue }
            var end = i
            while end < s.count && s[end] != " " && s[end] != "\n" { end += 1 }
            while end > i && ".,;:)،؛؟?!".unicodeScalars.contains(s[end - 1]) { end -= 1 }
            let len = String(String.UnicodeScalarView(s[i..<end])).utf16.count
            if len > 0 { ds.append(Doubt(at: out.utf16.count, len: len, mark: mark, n: n, row: row, col: col)) }
        }
        return (out, ds)
    }

    private static func finish(_ b: SBlock) -> SBlock {
        guard let m = b.marks.first?.id else { return b }
        switch b {
        case .heading(var h):
            (h.text, h.doubts) = reveal(h.text, m)
            return .heading(h)
        case .para(var p):
            let (t, d) = reveal(p.text, m)
            p.text = t
            p.doubts += d
            p.emphasis = p.emphasis.map { reveal($0, m).0 }
            return .para(p)
        case .table(var t):
            for r in t.rows.indices {
                for c in t.rows[r].indices {
                    let (x, d) = reveal(t.rows[r][c], m, row: r, col: c)
                    t.rows[r][c] = x
                    t.doubts += d
                }
            }
            return .table(t)
        case .image: return b
        }
    }

    private static func words(_ s: String) -> Int {
        s.split(separator: " ").reduce(0) { $0 + ($1.unicodeScalars.contains { RichText.isLetter($0) || RichText.isDigit($0) } ? 1 : 0) }
    }
    private static func isWordChar(_ c: Character?) -> Bool { c.map { $0.isLetter || $0.isNumber } ?? false }

    private static let DOTS = "•●▪◦■○‣➢➤❖✧◆♦►▶▸∙✓✔✗✘✕□☐❑❏❒▢☑"
    private static let BOXES = "✓✔✗✘✕❖➢➤□☐❑❏❒▢☑"
    private static let marked = rx("^([" + DOTS + "·*\\-–—→➔]|\\(?\\p{Nd}{1,3}[.)]|\\p{Nd}{1,2}-(?=\\s+\\p{L})|\\(?\\p{L}[.)])(?:\\s+(?=\\S)|(?<=\\d[.)])(?=\\p{L}{2})|(?<=[" + BOXES + "])(?=\\p{L}))")
    private static let dotted = rx("^(?:[" + DOTS + "]\\s|[" + BOXES + "]\\p{L})")
    /// «including: - Platelets»: أول بند جاء في سطر مقدمته.
    private static let dash = rx("(?<=[:：])\\s+[-–]\\s+(?=\\p{L})")
    private static let inline = rx("\\s+(?=[" + DOTS + "]\\s|[" + BOXES + "]\\p{L})")
    private static let tag = rx("^(?:OSOS |Very )?HY$", .caseInsensitive)
    private static let tailTag = rx("\\s+((?:OSOS |Very )?HY)$")
    private static let rights = rx("(?i)حقوق.{0,12}(محفوظ|النشر)|©|copyright|all rights reserved")
    private static let link = rx("(?i)(https?://|www\\.|\\b[\\w-]+\\.(com|net|org|edu|ly)\\b)")
    private static let steps = rx("\\s+→\\s+")

    private static func split(_ s: String, _ re: NSRegularExpression) -> [String] { s.replacing(re, "\u{0}").components(separatedBy: "\u{0}") }

    /// علامة أول النص، وما بعدها.
    private static func marker(_ s: String) -> (mark: String, body: String)? {
        guard let m = marked.firstMatch(in: s, range: s.whole) else { return nil }
        return (m.texts(s)[1], (s as NSString).substring(from: m.range.location + m.range.length))
    }

    /// كلمة لا تنتهي بها جملة: ما بعدها يكملها.
    private static let open: Set<String> = [
        "a", "an", "the", "of", "to", "in", "for", "with", "and", "or", "by", "from", "at", "on", "as", "is", "are", "that", "which", "than", "into",
        "من", "إلى", "على", "في", "عن", "أو", "التي", "الذي", "أن", "مع", "بين", "هو", "هي", "ثم"
    ]

    /// يبدأ بحرف صغير من كلمة عادية (لا pH ولا mRNA).
    private static func lowerStart(_ s: String) -> Bool {
        let w = s.drop { "(\"“".contains($0) }.prefix { $0 != " " }
        guard let f = w.first, f.isLowerLetter else { return false }
        return !w.dropFirst().contains { $0.isUppercase || $0.isNumber } && !s.has(marked)
    }

    /// هل النص التالي بقية جملة السابق؟ الشك = لا، فيبقى كل منهما في سطره.
    private static func continues(_ prev: String, _ next: String) -> Bool {
        let p = prev.trimEnd(" \n")
        guard let end = p.last else { return false }
        if TERMINAL.contains(end) || end == ":" || end == "：" || next.has(marked) { return false }
        if lowerStart(next) || end == "," || end == "،" { return true }
        return open.contains(p.components(separatedBy: " ").last!.lowercased())
    }

    private static func emphasisOf(_ m: TextMark, _ text: String) -> [String] {
        m.level >= 2 ? [text] : m.emphasis.map { $0.trimmed().replacing(marked, "") }
    }

    /// اتجاه النص: عربي إن غلبت حروفه.
    static func rtl(_ text: String) -> Bool { RichText.isRtl([RichWord(text: text, l: 0, t: 0, r: 0, b: 0, line: 0, block: 0)]) }

    private struct Part {
        var text: String
        var style: SStyle
        var level = 0
        var marker = ""
        var flow = false
    }

    private static let option = rx("(?:^|(?<=\\s))\\(?([A-Ha-h])[.)]\\s+(?=\\S)")

    /// «A) … B) … C) …» في سطر واحد: كل خيار وحده. ثلاثة متتابعة على الأقل، وإلا فهي حروف في جملة.
    private static func options(_ s: String) -> [String] {
        var cuts: [Int] = []
        var upper = false
        for m in option.matches(in: s, range: s.whole) {
            let c = m.texts(s)[1]
            let want = String(UnicodeScalar(UInt8(97 + cuts.count)))
            if c.lowercased() != want || (!cuts.isEmpty && (c != c.lowercased()) != upper) { continue }
            upper = c != c.lowercased()
            cuts.append(m.range.location)
        }
        if cuts.count < 3 { return [s] }
        let ns = s as NSString
        let at = ([0] + cuts + [ns.length]).unique()
        return zip(at, at.dropFirst()).map { ns.substring(with: NSRange(location: $0, length: $1 - $0)).trimmed() }.filter { !$0.isEmpty }
    }

    private static let lettered = rx("^(?:\\(?[A-Ha-hأ-د][.)]|[□☐❑❏❒▢☑])$")

    /// خيارات السؤال المرقّم تحته بمستوى، وإن بدأت من الحافة نفسها.
    private static func nest(_ list: [SBlock]) -> [SBlock] {
        var q = -1
        return list.map { b in
            switch b {
            case .heading, .table: q = -1
            case .para(var p) where p.style == .item:
                if p.marker.contains(where: { $0.isNumber }) { q = p.level } else if p.level == q && p.marker.has(lettered) {
                    p.level = q + 1
                    return .para(p)
                }
            default: break
            }
            return b
        }
    }

    /// بند قائمة: علامته، ونقاطه أو أسهمه الداخلية تحته.
    private static func item(_ text: String, _ level: Int) -> [Part] {
        let opts = options(text)
        if opts.count > 1 {
            let under = option.firstMatch(in: opts[0], range: opts[0].whole)?.range.location == 0 ? level : level + 1
            return opts.enumerated().flatMap { i, o in item(o, i == 0 ? level : under) }
        }
        let own = marker(text)
        let body = own?.body ?? text
        let sub = own == nil ? level : level + 1
        var out: [Part] = []
        for (i, d) in split(body.replacing(dash, " • "), inline).enumerated() {
            let m = i == 0 ? nil : marker(d)
            let t = m?.body ?? d
            let st = split(t, steps)
            // «مثل: → أ → ب»: الأسهم هنا نقاط تحت الجملة، لا تتابع
            let list = st.count > 1 && st[0].hasSuffix(":")
            let mk = i == 0 ? own?.mark ?? "" : m?.mark ?? "•"
            let lv = i == 0 ? level : sub
            out.append(Part(text: list ? st[0] : t, style: mk.isEmpty ? .text : .item, level: lv, marker: mk, flow: mk.isEmpty && st.count > 1))
            if list { out += st.dropFirst().map { Part(text: $0, style: .item, level: lv + 1, marker: "→") } }
        }
        return out
    }

    /// فقرة عادية إلى أجزائها: عناوين صغيرة وشرحها وبنودها. الأسطر المقطوعة تعود إلى جملتها.
    private static func parts(_ text: String, cut: Bool = false) -> [Part] {
        var segs: [String] = []
        let raw = text.components(separatedBy: "\n")
        let rows = raw.map { bareV($0).trimmed() }
        // كل سطر قصير ويبدأ بحرف كبير: أسطر مستقلة لا جملة ملتفة
        let list = rows.count >= 3 && rows.allSatisfy { $0.first?.isUppercase == true && words($0) <= 8 }
        for (ln, t) in zip(raw, rows) where !t.isEmpty {
            let hard = ln.hasPrefix(RichText.verbatim)
            guard let prev = segs.last else { segs.append(t); continue }
            var fresh = false
            if t.first == GAP { fresh = false } else if t.has(dotted) || t.has(tag) || prev.has(tag) { fresh = true } else if prev.hasSuffix(":") && words(prev) <= 6 && !prev.contains("\n") { fresh = true } else {
                let label = t.hasSuffix(":") && words(t) <= 4 && t.first!.isUppercase
                fresh = (hard || list || label) && !continues(prev, t)
            }
            if fresh { segs.append(t) } else { segs[segs.count - 1] = prev + "\n" + t }
        }
        var out: [Part] = []
        for (i, s) in segs.enumerated() {
            let t = TextTidy.clean(s, keepWords: true)
            if t.isEmpty { continue }
            let n = words(t)
            let heads = !cut && i == 0 && segs.count > 1 && (1...5).contains(n) && isWordChar(t.last) && !lowerStart(t) && !t.contains("→")
            if t.has(tag) { out.append(Part(text: t, style: .tag)) } else if t.has(marked) { out += item(t, 0) } else if (t.hasSuffix(":") && n <= 6 && !lowerStart(t)) || heads {
                out.append(Part(text: t, style: .label))
            } else { out += item(t, 0) }
        }
        return out
    }

    /// أسطر خلية الجدول: كل نقطة في سطر، والشارة وحدها.
    static func cellLines(_ cell: String) -> [CellLine] {
        let t = tailTag.firstMatch(in: cell, range: cell.whole)
        let body = t.map { (cell as NSString).substring(to: $0.range.location) } ?? cell
        var out = split(body.trimmed(), inline).filter { !$0.isBlank }.map { s -> CellLine in
            if s.has(dotted), let m = marker(s) { return CellLine(marker: "•", text: m.body.trimmed(), tag: false) }
            return CellLine(marker: "", text: s.trimmed(), tag: s.trimmed().has(tag))
        }
        if let t = t { out.append(CellLine(marker: "", text: t.texts(cell)[1], tag: true)) }
        return out
    }

    private static let count = rx("(?<![\\p{L}\\p{Nd}.])\\d{1,4}(?![\\p{L}\\p{Nd}])")

    /// تذييل الصفحات: رابط أو نص صغير في آخر التمييز يتكرر في ثلاث صفحات فأكثر، أو رقم الصفحة نفسه.
    private struct Footers {
        /// ترتيب صفحة التمييز.
        let pageNo: (String) -> Int
        var pages: [String: Set<Int>] = [:]
        var shift: [Int: Set<Int>] = [:]
        // رأس من عدة أسطر (اسم المجلة وعددها): يتكرر بحروفه في نصف الصفحات، فيبقى مرة واحدة
        var heads: [String: Set<Int>] = [:]
        // سطر أخير عادي يتكرر في صفحات قليلة قد يكون معلومة (تسمية في مخطط): لا يُخفى إلا إن كان في ربع الصفحات على الأقل
        var many = 3
        var half = 4

        static func key(_ p: Piece, _ most: Int = 8) -> String? {
            guard case let .para(text, verbatim, _) = p.kind, !verbatim, words(text) <= (p.part?.edge == true ? 16 : most) else { return nil }
            var v = String.UnicodeScalarView()
            for u in text.unicodeScalars where doubtOf(u) == nil { v.append(u) }
            let s = String(v).trimmed()
            return s.has(tag) ? nil : s
        }

        /// «صفحة 5 من 11»: الرقم الذي يزيد مع الصفحات يُستبدل بفرقه عنها.
        static func counted(_ k: String, _ page: Int) -> [String] {
            let ns = k as NSString
            return Summary.count.matches(in: k, range: k.whole).compactMap { m in
                Int(ns.substring(with: m.range)).map { ns.replacingCharacters(in: m.range, with: "#\($0 - page)") }
            }
        }

        static func head(_ n: Int, _ i: Int) -> Bool { i < 6 || i >= n - 5 }
        static func known(_ k: String) -> Bool { k.has(link) || k.has(rights) }

        init(_ all: [Parsed], _ pageNo: @escaping (String) -> Int) {
            self.pageNo = pageNo
            let n = Set(all.map { $0.mark.page }).count
            many = max(3, (n + 3) / 4)
            half = max(4, (n + 1) / 2)
            for (m, ps) in all {
                let page = pageNo(m.page)
                for (i, p) in ps.enumerated() {
                    if Self.head(ps.count, i), let h = Self.key(p, 16) { heads[h, default: []].insert(page) }
                    guard let k = Self.key(p) else { continue }
                    let edge = p.part?.edge == true
                    if edge { for c in Self.counted(k, page) { pages[c, default: []].insert(page) } }
                    if i == ps.count - 1 || edge || Self.known(k) { pages[k, default: []].insert(page) }
                    if k.count <= 4, let v = Int(k) { shift[v - page, default: []].insert(page) }
                }
            }
        }

        func hides(_ m: TextMark, _ i: Int, of n: Int, _ p: Piece) -> Bool {
            let page = pageNo(m.page)
            let edge = p.part?.edge == true
            if let h = Self.key(p, 16), Self.head(n, i), let at = heads[h], at.count >= half, at.min() != page { return true }
            guard let k = Self.key(p) else { return false }
            if edge && Int(k) == page + 1 { return true }
            let need = Self.known(k) ? 3 : edge || i == n - 1 ? many : Int.max
            if (pages[k]?.count ?? 0) >= need { return true }
            if k.count <= 4, let v = Int(k), (shift[v - page]?.count ?? 0) >= 3 { return true }
            return edge && Self.counted(k, page).contains { (pages[$0]?.count ?? 0) >= 3 }
        }
    }

    /// tidy = مرتّب: عناوين وبنود بمستوياتها وجداول واضحة، والأسطر المقطوعة تعود إلى جملها، بكلمات الصفحة نفسها
    /// (لا يُحذف إلا تذييل يتكرر في الصفحات، والمكرر بين تمييزين في الصفحة نفسها يُجمع كنص مهم).
    /// غيره = كما التُقط: كل تمييز كما هو (مع العناوين والجداول).
    /// pages = ترتيب صفحات المستند (لأرقام التذييل)؛ بدونها ترتيب ظهورها.
    static func build(_ marksInOrder: [TextMark], tidy: Bool, pages: [String] = []) -> [SBlock] {
        let parsed: [Parsed] = marksInOrder.map { ($0, parse($0)) }
        if !tidy { return raw(parsed).map(finish) }
        var no: [String: Int] = [:]
        for p in pages.isEmpty ? marksInOrder.map({ $0.page }) : pages where no[p] == nil { no[p] = no.count }
        var b = Builder(footer: Footers(parsed) { no[$0] ?? 0 })
        for (m, ps) in parsed { b.add(m, ps) }
        return nest(b.out).map(finish)
    }

    // مفتاح ثابت: الوضع + التمييز + رقم الجزء داخل نصه (لا يتغير بدمج أجزاء أخرى)
    private static func imageOf(_ m: TextMark, _ mode: String) -> SBlock? {
        m.image.map { .image(SImage(file: $0.file, aspect: $0.aspect, width: $0.box.r - $0.box.l, free: $0.free, marks: [m], key: "i:\(mode):\(m.id)")) }
    }

    private static func raw(_ parsed: [Parsed]) -> [SBlock] {
        // «كما التُقط» لا يُظهر علامة الكلام غير المظلل
        func plain(_ s: String) -> String { s.replacingOccurrences(of: gapText, with: "") }
        return parsed.flatMap { m, pieces -> [SBlock] in
            if let i = imageOf(m, "r") { return [i] }
            return pieces.enumerated().map { pi, p in
                let key = "r:\(m.id)#\(pi)"
                switch p.kind {
                case let .heading(t, _): return .heading(SHeading(text: plain(t), marks: [m], key: key))
                case let .table(rows): return .table(STable(rows: rows.map { $0.map(plain) }, marks: [m], key: key))
                case let .para(s, _, _):
                    let t = bareV(plain(s)).replacingOccurrences(of: "\n", with: " ").trimmed()
                    return .para(SPara(text: t, emphasis: m.level >= 2 ? [t] : m.emphasis, marks: [m], key: key))
                }
            }
        }
    }

    /// يبني «مرتّب» تمييزًا بعد تمييز.
    private struct Builder {
        let footer: Footers
        var out: [SBlock] = []
        /// نص مطبَّع ← موضع الفقرة في out.
        var seen: [String: Int] = [:]
        /// «أ → ب»: لا يُلصق بها ما بعدها.
        var flows = Set<String>()
        /// موضع آخر جزء كُتب، وتمييزه.
        var prev: MarkPart? = nil
        var prevOf: TextMark? = nil

        init(footer: Footers) { self.footer = footer }

        mutating func add(_ m: TextMark, _ pieces: [Piece]) {
            if let i = imageOf(m, "t") {
                out.append(i)
                prev = nil
                prevOf = nil
                return
            }
            var fresh = true // أول جزء من هذا التمييز
            for (pi, p) in pieces.enumerated() {
                let key = "t:\(m.id)#\(pi)"
                let part = p.part
                let before = prevOf?.page == m.page && prevOf?.source?.page == m.source?.page ? prev : nil
                if footer.hides(m, pi, of: pieces.count, p) {
                    // التذييل المخفي بين نصفي جملة لا يفصلهما
                    if var q = part, let b = before, b.ended, q.block == b.block + 1 { q.from = 0; q.to = q.size - 1; prev = q }
                    continue
                }
                let whole = part.map { !$0.cut && $0.ended } ?? true
                // جزآن من تمييزين يُوصلان فقط إن لم يُترك بينهما كلام غير مظلل
                var follows = true
                if let q = part, let b = before { follows = b.ended && !q.cut && (prevOf?.id == m.id || q.block == b.block + 1) }
                prev = part
                prevOf = m
                if let q = part, let b = before, q.block == b.block, q.kind != "T", q.kind != "A", let last = out.last?.para {
                    if case .table = p.kind {} else {
                        gather(last, m, p, b, q, key)
                        if q.to < b.to { prev = b }
                        fresh = false
                        continue
                    }
                }
                switch p.kind {
                case let .heading(text, level):
                    let t = TextTidy.clean(text, keepWords: true)
                    if let h = out.last?.heading, norm(h.text) == norm(t) { continue }
                    // كلمة أو كلمتان من عنوان ليستا عنوانًا
                    let few = part.map { !whole && ($0.to - $0.from + 1) * 5 < $0.size * 3 } ?? false
                    out.append(few ? .para(SPara(text: t, emphasis: emphasisOf(m, t), marks: [m], key: key)) : .heading(SHeading(text: t, marks: [m], key: key, level: level)))
                case let .table(rows):
                    table(m, rows, part, key)
                case let .para(text, verbatim, level):
                    let ps = split(text, verbatim, level, part)
                    let next = pi + 1 < pieces.count ? pieces[pi + 1] : nil
                    for (k, q) in ps.enumerated() {
                        put(m, q, k, ps.count, verbatim, k == 0 ? key : "\(key).\(k)", fresh: fresh, whole: whole, follows: follows, noPart: part == nil, next: next)
                    }
                }
                fresh = false
            }
        }

        private mutating func put(_ m: TextMark, _ q: Part, _ k: Int, _ n: Int, _ verbatim: Bool, _ id: String, fresh: Bool, whole: Bool, follows: Bool, noPart: Bool, next: Piece?) {
            let above = out.last
            let named = RichText.hasLetter(q.text) && !lowerStart(q.text)
            let nw = words(q.text)
            // سطر قصير تحت عنوان الصفحة مباشرة: عنوان فرعي
            if !fresh, whole, k == 0, n == 1, q.style == .text, !verbatim, next != nil, let h = above?.heading, h.level == 1,
               (1...6).contains(nw), isWordChar(q.text.last) || q.text.last == ")", named {
                out.append(.heading(SHeading(text: q.text, marks: [m], key: id, level: 2)))
                return
            }
            // نفس النص ظُلّل مرتين في الصفحة: لا نكرره، بل نجعله مهمًا (وفي صفحة أخرى له سياقه فيبقى)
            let twin = q.marker + (verbatim ? q.text : norm(q.text))
            if noPart, nw >= 4 || verbatim, let d = seen[twin], var o = out[d].para, o.marks.allSatisfy({ $0.page == m.page && $0.id != m.id }) {
                o.emphasis = (o.emphasis + [q.text]).unique()
                o.marks.append(m)
                out[d] = .para(o)
                return
            }
            // المعادلة في سطرها دائمًا
            let joins = (!verbatim && q.style == .text) || (q.style == .label && !q.text.hasSuffix(":"))
            if k == 0, follows, joins, !q.flow, let a = above?.para {
                let free = !flows.contains(a.key) || (lowerStart(q.text) && nw >= 3 && a.text.last?.isLetter == true)
                if free, a.style == .item || (a.style == .text && words(a.text) >= 3), continues(a.text, q.text) {
                    append(a, m, " ", q.text)
                    return
                }
            }
            // سطر قصير قبل قائمة نقاطه: عنوانها
            var leads = false
            if whole, n == 1, !verbatim, q.style == .text, (1...5).contains(nw), isWordChar(q.text.last), named,
               case let .para(t, true, _)? = next?.kind { leads = t.has(marked) }
            out.append(.para(SPara(text: q.text, emphasis: emphasisOf(m, q.text), marks: [m], key: id, style: leads ? .label : q.style, level: q.level, marker: q.marker)))
            if q.flow || (verbatim && q.marker.isEmpty) { flows.insert(id) }
            seen[twin] = out.count - 1
        }

        /// أجزاء فقرة؛ بند قُصّ أوله يبقى بندًا في مستواه.
        private func split(_ text: String, _ verbatim: Bool, _ level: Int, _ part: MarkPart?) -> [Part] {
            var ps = verbatim ? item(text, level) : parts(text, cut: part?.cut == true)
            if let q = ps.first, let p = part, p.kind == "L", p.cut, q.marker.isEmpty { ps[0] = Part(text: q.text, style: .item, level: level, marker: "•") }
            return ps
        }

        private mutating func append(_ last: SPara, _ m: TextMark, _ gap: String, _ text: String) {
            if text.isEmpty { return }
            // أرقام مشكوك فيها من تمييز آخر: تُحسب مواضعها الآن لأن الجزء يحمل اسم تمييزه الأول
            let (head, hd) = reveal(last.text, last.marks[0].id)
            let lead = gap.replacingOccurrences(of: gapText, with: "… ")
            let (tail, td) = reveal(text, m.id)
            let shift = (head + lead).utf16.count
            var p = last
            p.text = head + lead + tail
            p.emphasis = (last.emphasis + emphasisOf(m, tail)).unique()
            if !p.marks.contains(where: { $0.id == m.id }) { p.marks.append(m) }
            p.doubts = last.doubts + hd + td.map { d in var x = d; x.at += shift; return x }
            out[out.count - 1] = .para(p)
            seen = seen.filter { $0.value != out.count - 1 }
        }

        /// مقطع آخر من الجزء نفسه: يُضم إليه، ومكان ما لم يُظلل بينهما «…».
        private mutating func gather(_ last: SPara, _ m: TextMark, _ p: Piece, _ a: MarkPart, _ b: MarkPart, _ key: String) {
            let ps: [Part]
            switch p.kind {
            case let .heading(t, _): ps = [Part(text: TextTidy.clean(t, keepWords: true), style: .text)]
            case let .para(t, verbatim, level): ps = verbatim ? item(t, level) : parts(t, cut: true)
            case .table: return
            }
            guard let first = ps.first else { return }
            var text = (first.marker.isEmpty ? "" : first.marker + " ") + first.text
            if b.from <= a.to {
                // تداخل بلونين: ما كُتب لا يتكرر
                let had = last.text.components(separatedBy: " "), new = text.components(separatedBy: " ")
                let runs = " " + had.joined(separator: " ") + " "
                var n = min(had.count, new.count)
                while n > 0 && !runs.contains(" " + new.prefix(n).joined(separator: " ") + " ") { n -= 1 }
                text = new.dropFirst(n).joined(separator: " ")
            }
            var base = last
            let cut = last.text.dropLast()
            if b.from == a.to + 1, last.text.hasSuffix("-"), cut.last?.isLetter == true, text.first?.isLowercase == true {
                base.text = String(cut)
                append(base, m, "", text)
            } else { append(base, m, b.from > a.to + 1 ? " " + gapText : " ", text) }
            for (k, q) in ps.dropFirst().enumerated() {
                out.append(.para(SPara(text: q.text, emphasis: emphasisOf(m, q.text), marks: [m], key: "\(key).\(k + 1)", style: q.style, level: q.level, marker: q.marker)))
            }
        }

        /// جدول «مرتّب»: بلا صفوف ولا أعمدة فارغة، وخلية وحدها تظهر نصًا.
        private mutating func table(_ m: TextMark, _ all: [[String]], _ part: MarkPart?, _ key: String) {
            let used = Set(all.flatMap { r in r.indices.filter { !r[$0].isBlank } })
            var rows = all.filter { r in r.contains { !$0.isBlank } }.map { r in r.indices.filter { used.contains($0) }.map { r[$0] } }
            if rows.isEmpty { return }
            if used.count == 1 {
                for (k, r) in rows.enumerated() {
                    for (n, q) in item(r.first { !$0.isBlank }!, 0).enumerated() {
                        out.append(.para(SPara(text: q.text, emphasis: emphasisOf(m, q.text), marks: [m], key: k + n == 0 ? key : "\(key).\(k).\(n)", style: q.style, level: q.level, marker: q.marker)))
                    }
                }
                return
            }
            func full(_ r: [String]) -> Int { r.filter { !$0.isBlank }.count }
            // صف أول بخلية واحدة هو عنوان الجدول
            if rows.count > 2 && full(rows[0]) == 1 && full(rows[1]) > 1 {
                out.append(.para(SPara(text: rows[0].first { !$0.isBlank }!, emphasis: [], marks: [m], key: key + ".c", style: .label)))
                rows.removeFirst()
            }
            out.append(.table(STable(rows: rows, marks: [m], key: key, header: rows.count > 1 && (part == nil || part!.from == 0), tidy: true)))
        }
    }
}
