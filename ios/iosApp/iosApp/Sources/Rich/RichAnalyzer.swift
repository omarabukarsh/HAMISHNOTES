import Foundation

/// سطر نص أثناء التحليل.
final class RLine {
    var words: [RichWord] { didSet { cached = nil } }
    let box: Bx
    let arabic: Bool
    /// حدود الحبر نفسه (بلا هامش): ارتفاعه أصدق لحجم الخط.
    let inkBox: Bx
    var bullet = false
    var weight: CGFloat = 0
    /// بخط غامق بين أسطر عادية.
    var strong = false
    /// بند في فهرس: عنوان ورقم صفحته.
    var entry = false
    var id = -1
    lazy var rtl: Bool = RichText.isRtl(words)
    private var cached: String?

    init(_ words: [RichWord], _ arabic: Bool, _ box: Bx? = nil, _ tight: Bx? = nil) {
        self.words = words
        let b = box ?? Bx.of(words)
        self.box = b
        self.arabic = arabic
        inkBox = tight ?? b
    }

    var text: String {
        if let c = cached { return c }
        let t = RichText.lineText(words, rtl)
        cached = t
        return t
    }
}

typealias Grid2 = (box: Bx, words: [RichWord])

extension RichWord {
    init(_ text: String, _ b: Bx, formula: Bool = false, doubt: Bool = false) {
        self.init(text: text, l: b.l, t: b.t, r: b.r, b: b.b, line: 0, block: 0, formula: formula, doubt: doubt)
    }
    init(_ q: ReadWord, _ t: CGFloat, _ b: CGFloat) { self.init(q.text, Bx(q.l, t, q.r, b)) }

    var h: CGFloat { b - t }
    var w: CGFloat { r - l }
}

extension Array {
    /// كل عنصر مع الذي يليه.
    var pairs: [(Element, Element)] { count < 2 ? [] : (1..<count).map { (self[$0 - 1], self[$0]) } }
}

extension Array where Element == CGFloat {
    /// العنصر الأوسط بعد الترتيب.
    var middle: CGFloat { isEmpty ? 0 : sorted()[count / 2] }
}

/// يحلل صورة صفحة واحدة: قراءة الأسطر (العربية بـ PaddleOCR والإنجليزية بما قرأته القراءة العادية)، ثم الجداول والمعادلات
/// والأسهم والأعمدة والعناوين والقوائم. لا يعتمد على واجهات أبل، فيُختبر كما هو على الحاسوب.
final class RichAnalyzer {
    let nets: RichNets
    /// ارتفاع الحبر المعتاد في السطر.
    var inkH: CGFloat = 1
    /// ارتفاعات الأسطر الطويلة.
    var long: [CGFloat] = []
    /// الخطوط الأفقية الطويلة المرسومة في الصفحة خارج الجداول.
    var rules: [Bx] = []

    init(_ nets: RichNets) { self.nets = nets }

    /// input: صورة الصفحة. layer: كلمات القراءة العادية (نص الملف أو القراءة الضوئية).
    /// typed: الكلمات من نص الملف نفسه فلا تُقرأ من الصورة. extra: كلمات خط اليد تبقى كما هي في أسطرها.
    /// inkOnly: كتابة المستخدم وحدها على أبيض (لأسهم القلم).
    func read(_ input: Pix, _ layer: [OcrWord], typed: Bool, extra: [OcrWord] = [], inkOnly: Pix? = nil) throws -> RichPage {
        // «❏ » بفراغ ملتصق بها: الرمز وحده هو الكلمة
        let printed: [OcrWord] = layer.compactMap { q in
            let t = q.text.trimmed()
            if t.isEmpty { return nil }
            if t.len == q.text.len || ArabicLayer.letters(t) > 0 { return q }
            var o = q
            o.text = t
            return o
        }
        // صفحة ممسوحة ضوئيًا تحتها نص قراءة آلية قديمة لا تطابق مواضعه الحبر: تُقرأ كأي صورة، ونصها قراءة مساعدة
        if !typed || misplaced(input, printed) { return try readPage(input, printed, typed: false, extra, inkOnly) }
        let fixed = try numbers(input, ArabicLayer.repair(printed))
        // نص عربي تالف في الملف: تُقرأ الصفحة من صورتها، ويبقى من نص الملف إنجليزيه وأرقامه
        let seen = try nets.layout(input)
        func sure(_ w: OcrWord) -> Bool { !w.text.hasPrefix(RichText.doubt) }
        // ما في الملف صحيح لكنه ناقص: يبقى كله، ويُقرأ الباقي من الصورة
        if try missing(input, fixed, seen) { return try readPage(input, fixed.filter(sure), typed: false, extra, inkOnly, exact: true) }
        var broken = false
        if !ArabicLayer.urdu(fixed) {
            broken = ArabicLayer.damaged(fixed)
            if !broken && ArabicLayer.suspicious(fixed) { broken = try !agrees(input, fixed) }
        }
        if broken { return try readPage(input, fixed.filter { ArabicLayer.exact($0.text) && sure($0) }, typed: false, extra, inkOnly, exact: true) }
        let whole = fixed.map { w -> OcrWord in var o = w; o.text = ArabicLayer.whole(w.text); return o }
        return try readPage(input, whole, typed: true, extra, inkOnly, seen: seen)
    }

    private func place(_ q: OcrWord, _ w: CGFloat) -> Bx { Bx(q.l * w, q.t * w, q.r * w, q.b * w) }

    /// أغلب كلام الصفحة المطبوع غائب عن نص الملف (خطه بلا جدول حروف): لا يكفي ما في الملف.
    private func missing(_ input: Pix, _ words: [OcrWord], _ seen: [Region]) throws -> Bool {
        let w = CGFloat(input.w)
        let boxes = words.map { place($0, w) }
        // نظرة سريعة: أشرطة حبر بشكل أسطر، لا نص فوقها
        let full = input.gray().ink()
        let ink = full.copy()
        for b in boxes { ink.fill(b.grow(0.15 * b.h), 0) }
        let lab = ink.dilate(Int(max(3, 0.014 * w)), 1).parts()
        var bands = 0
        for i in lab.ids {
            let q = lab.all[i]
            let bw = CGFloat(q.w), bh = CGFloat(q.h)
            if bh >= 0.008 * w && bh <= 0.05 * w && bw > 5 * bh && CGFloat(q.area) > 0.3 * bw * bh { bands += 1 }
        }
        if bands < 4 { return false }
        // ثم يُتأكد بأسطر مكتوبة فعلًا خارج الصور، وهي أكثر من نص الملف
        let art: Set<String> = ["image", "chart", "seal", "header_image", "footer_image"]
        let pictures = seen.filter { $0.score >= 0.5 && art.contains($0.label) }.map { $0.box }
        let rows = try nets.detect(input).map { $0.box }.filter { b in b.w > 5 * b.h && !pictures.contains { $0.inter(b) > 0.6 * b.area } }
        let bare = rows.filter { b in !boxes.contains { $0.inter(b) > 0.2 * $0.area } }
        let bareW = bare.reduce(CGFloat(0)) { $0 + $1.w }, allW = rows.reduce(CGFloat(0)) { $0 + $1.w }
        if bare.count < 4 || bareW <= 0.5 * allW { return false }
        // صورة كود أو شاشة مُلصقة ليست نصًا ناقصًا: المقصود كلام عربي بخط لا يُنسخ
        let down = bare.sorted { $0.t < $1.t }
        var arabic = 0
        for k in [1, 3, 5] {
            let b = down[k * down.count / 6]
            let r = try nets.readLine(input, full, nets.tight(full, b) ?? b)
            if r.arabic >= 6 && r.arabic > r.latin { arabic += 1 }
        }
        return arabic >= 2
    }

    /// ما حول النقطة داكن بلون واحد، ولا حبر أغمق منه فيه.
    private func plainDark(_ gray: Pix, _ x: CGFloat, _ y: CGFloat, _ h: CGFloat) -> Bool {
        let r = max(4, Int(h))
        let x0 = max(0, Int(x) - r), y0 = max(0, Int(y) - r), x1 = min(gray.w, Int(x) + r), y1 = min(gray.h, Int(y) + r)
        if x1 - x0 < 4 || y1 - y0 < 4 { return false }
        var v: [UInt8] = []
        for yy in y0..<y1 { for xx in x0..<x1 { v.append(gray.p[yy * gray.w + xx]) } }
        v.sort()
        let mid = Int(v[v.count / 2])
        return mid < 110 && mid - Int(v[v.count / 20]) < 20
    }

    /// حواف كلمات كثيرة تقطع الحبر: مواضع النص تقديرية، وليست مواضع الحروف المرسومة.
    private func misplaced(_ input: Pix, _ words: [OcrWord]) -> Bool {
        let w = CGFloat(input.w)
        // العربية حروفها متصلة فتقطع الحافة الحبر وهي سليمة
        func plain(_ q: OcrWord) -> Bool { q.text.len >= 2 && q.text.uAll { $0.value < 0x590 } }
        func inPage(_ b: Bx) -> Bool { b.h >= 8 && b.l >= 3 && b.r < w - 3 && b.t >= 0 && b.b < CGFloat(input.h) }
        let boxes = words.filter(plain).map { place($0, w) }.filter(inPage)
        if boxes.count < 12 { return false }
        let g = input.gray()
        let m = g.boxMean(41, mirror: true)
        let cols = g.w
        func dark(_ i: Int) -> Bool { Int(g.p[i]) < Int(m.p[i]) - 25 }
        // الحبر متصل من داخل المربع إلى خارجه بمسافة واضحة؛ ذيل حرف مائل لا يبلغها
        func cut(_ x: CGFloat, _ b: Bx, _ side: Int) -> Bool {
            let from = Int(b.t + b.h / 4), to = Int(b.b - b.h / 4), out = max(2, Int(b.h * 0.22))
            let last = Int(x) + side * out
            if last < 0 || last >= cols { return false }
            for d in -1...out {
                let xx = Int(x) + side * d
                if !(from..<max(from, to)).contains(where: { dark($0 * cols + xx) }) { return false }
            }
            return true
        }
        // كتابة فاتحة على خلفية داكنة: المحسوب حبرًا خلفيتها
        func onLight(_ b: Bx) -> Bool {
            var n = 0, all = 0
            var seen = [Int](repeating: 0, count: 256)
            let ys: StrideTo<Int> = stride(from: Int(b.t), to: Int(b.b), by: 2)
            let xs: StrideTo<Int> = stride(from: Int(b.l), to: Int(b.r), by: 2)
            for y in ys { for x in xs {
                all += 1
                let i = y * cols + x
                if dark(i) { n += 1 }
                seen[Int(g.p[i])] += 1
            } }
            // ورق ممسوح رمادي وحبره أغمق منه: ليس كتابة فاتحة
            func at(_ part: Double) -> Int {
                var c = 0
                for i in 0..<256 { c += seen[i]; if Double(c) > part * Double(all) { return i } }
                return 0
            }
            let mid = at(0.5)
            return Double(n) < 0.5 * Double(all) && !(mid < 110 && at(0.95) - mid > mid - at(0.05))
        }
        let good = boxes.filter(onLight)
        if good.count < 12 { return false }
        let bad = good.filter { cut($0.l, $0, -1) || cut($0.r, $0, 1) }.count
        return Double(bad) > 0.33 * Double(good.count)
    }

    private static let digits = rx("[0-9]+|[\\u0660-\\u0669]+")

    private func runs(_ s: String) -> [String] {
        RichAnalyzer.digits.matches(in: s, range: s.whole).map { m in
            let t = (s as NSString).substring(with: m.range)
            var o = ""
            for u in t.unicodeScalars { o += String(u.value >= 0x660 ? u.value - 0x660 : u.value - 48) }
            return o
        }
    }

    /// بعض الملفات العربية تخزّن أرقامًا غير المطبوعة («4880» والمطبوع «1997»). تُقارن عيّنة من أرقام الصفحة بصورتها،
    /// فإن اختلفت قُرئت أرقامها كلها من الصورة. ما تعذّرت قراءته يحمل علامة الشك.
    private func numbers(_ input: Pix, _ words: [OcrWord]) throws -> [OcrWord] {
        if words.filter({ ArabicLayer.letters($0.text) > 0 }).count < 12 { return words }
        let all = words.indices.filter { !runs(words[$0].text).isEmpty && words[$0].text.len <= 24 }
        // أرقام الأسطر العربية بخطها هي؛ أرقام الجداول والإنجليزية بخط آخر سليم غالبًا
        var prose = Set<Int>()
        for g in words.indices.grouped({ words[$0].line }) {
            var part: [Int] = []
            func close() {
                if part.filter({ ArabicLayer.letters(words[$0].text) > 1 }).count >= 3 { prose.formUnion(part) }
                part = []
            }
            for i in g.items.sorted(by: { words[$0].l < words[$1].l }) {
                if let k = part.last, words[i].l - words[k].r > 1.3 * (words[k].b - words[k].t) { close() }
                part.append(i)
            }
            close()
        }
        let longOnes = all.filter { i in runs(words[i].text).reduce(0) { $0 + $1.count } >= 3 }
        if longOnes.count < 2 { return words }
        let w = CGFloat(input.w)
        let ink = input.gray().ink()
        var got: [Int: [String]?] = [:]
        func seen(_ i: Int) throws -> [String]? {
            if let g = got[i] { return g }
            let box = place(words[i], w)
            var r: [String]?
            if let t = nets.tight(ink, box.pad(box.h * 0.12, box.h * 0.1)) {
                let s = try nets.readLine(input, ink, t)
                if s.conf >= 0.75 { r = runs(s.spaced) }
            }
            got[i] = .some(r)
            return r
        }
        // رقم واحد مختلف قد يكون خطأ قراءة؛ رقمان فأكثر في العدد نفسه: الملف يكذب
        func lies(_ i: Int) throws -> Bool? {
            let a = runs(words[i].text)
            guard let b = try seen(i), a.map({ $0.count }) == b.map({ $0.count }) else { return nil }
            var n = 0
            for (p, q) in zip(a, b) { n += zip(p, q).filter { $0 != $1 }.count }
            return n >= 2
        }
        let inProse = longOnes.filter { prose.contains($0) }
        let pool = inProse.isEmpty ? longOnes : inProse
        let n = min(8, pool.count)
        let first = try (0..<n).compactMap { try lies(pool[$0 * pool.count / n]) }
        if !first.contains(true) { return words }
        let every = try pool.compactMap { try lies($0) }
        let bad = every.filter { $0 }.count
        let whole = bad >= 2 && Double(bad) > 0.4 * Double(every.count)
        var out = words
        for i in all {
            var wrong = whole && prose.contains(i)
            if !wrong && longOnes.contains(i) { wrong = try lies(i) == true }
            if !wrong { continue }
            let a = runs(words[i].text)
            if let b = try seen(i), a.map({ $0.count }) == b.map({ $0.count }) {
                var k = 0
                out[i].text = words[i].text.replacing(RichAnalyzer.digits) { _, _ in k += 1; return b[k - 1] }
            } else { out[i].text = RichText.doubt + words[i].text }
        }
        return out
    }

    /// يقرأ من الصورة بضعة أسطر عربية ويقارنها بنص الملف.
    private func agrees(_ input: Pix, _ words: [OcrWord]) throws -> Bool {
        let w = CGFloat(input.w)
        let lines = words.grouped { $0.line }.map { $0.items }.filter { l in
            l.reduce(0) { $0 + ArabicLayer.letters($1.text) } >= 12 && !l.contains { $0.text.uAny { RichText.isLetter($0) && $0.value < 0x590 } }
        }
        if lines.isEmpty { return true }
        let ink = input.gray().ink()
        // من أماكن متفرقة في الصفحة
        let n = min(5, lines.count)
        var got: [CGFloat] = []
        for k in 0..<n {
            let l = lines[k * lines.count / n]
            let box = Bx.of(l.map { place($0, w) })
            guard let t = nets.tight(ink, box.pad(box.h * 0.2, box.h * 0.12)) else { continue }
            let seen = try nets.readLine(input, ink, t)
            if seen.conf < 0.6 { continue }
            let a = RichText.lineText(l.map { RichWord($0.text, Bx($0.l, $0.t, $0.r, $0.b)) }, true)
            let b = RichText.lineText(seen.words.map { RichWord($0, 0, 1) }, true)
            got.append(ArabicLayer.similar(a, b))
        }
        got.sort()
        // سطران بعيدان جدًا: خط واحد من خطوط الصفحة تالف
        return got.isEmpty || got[got.count / 2] > 0.86 && (got.count < 4 || got[1] > 0.6)
    }

    // ---------- الصفحة كلها ----------

    private func readPage(_ input: Pix, _ printed: [OcrWord], typed: Bool, _ extra: [OcrWord], _ inkOnly: Pix?, exact: Bool = false, seen: [Region]? = nil) throws -> RichPage {
        let w = CGFloat(input.w)
        var bgr = input
        var base: [RichWord] = printed.map { q in
            let doubt = q.text.hasPrefix(RichText.doubt)
            var o = RichWord(doubt ? String(q.text.dropFirst()) : q.text, place(q, w), doubt: doubt)
            o.line = q.line
            return o
        }
        var skew: CGFloat = 0
        var found: [Bx] = []
        if !typed {
            let first = try nets.detect(bgr)
            let tilts = first.filter { $0.box.w > 5 * $0.box.h }.map { $0.deg }
            if tilts.count >= 2 { skew = lineAngle(input, tilts.middle) }
            found = first.map { $0.box }
            if abs(skew) >= 0.35 && abs(skew) <= 12 {
                bgr = input.rotated(skew)
                base = base.map { turn($0, input, skew) }
                found = try nets.detect(bgr).map { $0.box }
            } else { skew = 0 }
        }
        let clean = typed ? bgr : flatten(bgr)
        let gray = clean.gray()
        let ink = gray.ink()

        if typed {
            for i in base.indices {
                let q = base[i]
                if q.text.uAny(RichAnalyzer.unknown) { base[i].text = try joined(bgr, ink, q) }
                // مثلث التعداد في عروض LaTeX يُخزَّن حرف I، وعرضه ثلاثة أمثال الحرف
                else if q.text == "I" && q.w > 0.6 * q.h { base[i].text = "▶" }
            }
            base = spelled(try ligatures(bgr, ink, base))
            if !base.isEmpty { base = RichMatrix.fold(ink, base, base.map { $0.h }.middle) }
        }
        var lines: [RLine] = typed ? typedLines(base) : try imageLines(clean, ink, found, base, exact)
        // كلام دقيق كثير داخل الصور لا يحدد حجم خط الصفحة: السطر يُوزن بحروفه حين يختلف الحسابان كثيرًا
        func usual(_ size: (RLine) -> CGFloat) -> CGFloat? {
            let l = lines.sorted { size($0) < size($1) }
            if l.isEmpty { return nil }
            let mid = size(l[l.count / 2])
            if typed { return mid }
            var left = l.reduce(0) { $0 + $1.text.len } / 2
            for q in l {
                left -= q.text.len
                if left <= 0 { return size(q) > 1.35 * mid ? size(q) : mid }
            }
            return mid
        }
        let h = usual { $0.box.h } ?? (w * 0.02)
        inkH = usual { $0.inkBox.h } ?? h
        long = lines.filter { $0.words.count >= 6 }.map { $0.box.h }
        let regions = try seen ?? nets.layout(clean)

        let tables = try findTables(clean, ink, lines, regions, h, w)
        rules = longRules(ink, w, h, tables.map { $0.box })
        for t in tables {
            let g = t.box.grow(2)
            lines.removeAll { g.has($0.box.cx, $0.box.cy) }
        }
        contents(&lines, h)

        let frames = RichArrows.boxes(ink, lines.map { $0.box }, h).map { $0.box }
        unstick(&lines, frames, h)
        let formulas = try readFormulas(clean, regions, lines, tables, frames, typed, h)
        let alone = put(formulas, into: &lines, h)
        if typed { try unsaid(bgr, ink, &lines, tables.map { $0.box } + formulas.map { Bx($0) }, h) }

        // ---------- الأسهم ----------
        let boxes = RichArrows.boxes(ink, lines.map { $0.box }, h)
        // العلامة المائية الباهتة ليست سهمًا
        let bold = gray.ink(32)
        // يُمسح السطر كاملًا إلا فراغًا واسعًا بين كلمتين (قد يكون فيه سهم)
        let wide = (typed ? 0.6 : 1.1) * h
        var wordBoxes: [Bx] = []
        for l in lines {
            var from = l.inkBox.l
            for (p, q) in l.words.sorted(by: { $0.l < $1.l }).pairs where q.l - p.r > wide {
                wordBoxes.append(Bx(from, l.box.t, p.r, l.box.b))
                from = q.l
            }
            wordBoxes.append(Bx(from, l.box.t, l.inkBox.r, l.box.b))
        }
        let skip = tables.map { $0.box } + formulas.map { Bx($0).grow(h * 0.3) }
        var arrows = RichArrows.upright(bold, RichArrows.find(bold, wordBoxes, boxes, skip, h), lines.map { $0.box }, skip, h)
        if let pen = inkOnly {
            let g = (skew != 0 ? pen.rotated(skew) : pen).gray()
            arrows += RichArrows.find(g.ink(), [], [], [], h)
        }
        arrows.removeAll { a in
            // شريط الخلفية الداكنة بين سطرين أبيضين: لا يميّزه عما حوله شيء
            let ts: [CGFloat] = [0.25, 0.5, 0.75]
            if ts.filter({ plainDark(gray, a.x1 + (a.x2 - a.x1) * $0, a.y1 + (a.y2 - a.y1) * $0, h) }).count >= 2 { return true }
            // خط تحت رابط ليس سهمًا
            if !typed || abs(a.y1 - a.y2) >= 0.2 * h { return false }
            let y = (a.y1 + a.y2) / 2, x0 = min(a.x1, a.x2), x1 = max(a.x1, a.x2)
            return lines.contains { l in
                if y <= l.box.cy || y >= l.box.b + 0.3 * h { return false }
                return l.words.reduce(CGFloat(0)) { $0 + max(0, min($1.r, x1) - max($1.l, x0)) } > 0.6 * (x1 - x0)
            }
        }
        if !typed {
            // نقاط رسم بياني قُرئت حروفًا متفرقة
            let dots: Set<String> = ["x", "X", "×", "+", "*", "•"]
            func mark(_ l: RLine) -> Bool { l.words.count == 1 && dots.contains(l.text) }
            if lines.filter(mark).count >= 6 { lines.removeAll(where: mark) }
            // زخرفة «‹‹‹‹‹» قُرئت رقمًا واحدًا مكررًا
            lines.removeAll { l in
                let u = l.text.unicodeScalars.filter { !$0.properties.isWhitespace }
                return u.count >= 5 && Set(u).count == 1 && (RichText.isLetter(u.first!) || RichText.isDigit(u.first!))
            }
        }
        weigh(gray, lines)
        let drawn = RichArrows.joined(ink, lines.map { $0.box }, boxes, h).map { g in g.map { boxes[$0].box } }
        for ln in lines { ln.bullet = typed ? false : bulletBefore(ink, ln, h) }
        // نقطة تعداد مزخرفة قُرئت حرفًا وحده بجانب بداية السطر
        if !typed {
            let blobs: Set<String> = ["C", "c", "O", "o", "0", "e", "Q", "©", "®", "•", "●"]
            for m in lines where m.words.count == 1 && blobs.contains(m.words[0].text) {
                func beside(_ o: RLine) -> Bool {
                    if o === m || o.words.count < 2 || o.box.overY(m.box) <= 0.5 * m.box.h { return false }
                    let gap = o.rtl ? m.box.l - o.box.r : o.box.l - m.box.r
                    return gap >= -0.3 * h && gap <= 1.6 * h
                }
                guard let ln = lines.first(where: beside) else { continue }
                ln.bullet = true
                lines.removeAll { $0 === m }
            }
        }
        // خط اليد: أسطر مستقلة في مكانها
        for g in extra.grouped({ $0.line }) {
            let ws = g.items.map { q -> RichWord in
                let r = RichWord(q.text, place(q, w))
                return skew != 0 ? turn(r, input, skew) : r
            }
            lines.append(RLine(ws, false))
        }
        for (i, l) in lines.enumerated() { l.id = i }
        let links = realLinks(link(arrows, &lines, boxes.map { $0.box }, h, w), lines, h)
        var page = assemble(lines, tables, alone, regions, links, drawn, boxes.map { $0.box }, h, w, CGFloat(input.h))
        page.words = page.words.map { q in
            var z = skew != 0 ? turn(q, input, -skew) : q
            z.l /= w
            z.t /= w
            z.r /= w
            z.b /= w
            return z
        }
        return page
    }

    /// كلمة ملاصقة لمربع من خارجه ليست من سطره.
    private func unstick(_ lines: inout [RLine], _ frames: [Bx], _ h: CGFloat) {
        for f in frames where f.h < 6 * h { for ln in lines {
            if ln.words.count < 2 || ln.box.overY(f) < 0.7 * ln.box.h { continue }
            let a = ln.words.filter { f.has($0) }, b = ln.words.filter { !f.has($0) }
            // الحافة تمر بين كلمتين، لا فوق كلمة (تظليل أو خط داخل السطر)
            func crossed(_ q: RichWord, _ x: CGFloat) -> Bool { q.l < x - 0.1 * h && q.r > x + 0.1 * h }
            if a.isEmpty || b.isEmpty || ln.words.contains(where: { crossed($0, f.l) || crossed($0, f.r) }) { continue }
            guard let k = lines.firstIndex(where: { $0 === ln }) else { continue }
            lines.replaceSubrange(k...k, with: [RLine(a, ln.arabic), RLine(b, ln.arabic)])
        } }
    }

    // ---------- المعادلات ----------

    private func readFormulas(_ clean: Pix, _ regions: [Region], _ lines: [RLine], _ tables: [Grid2], _ frames: [Bx], _ typed: Bool, _ h: CGFloat) throws -> [RichWord] {
        var out: [RichWord] = []
        var kept: [(box: Bx, unsure: Bool)] = []
        for c in regions.filter({ $0.label == "formula" && $0.score >= 0.36 }).sorted(by: { $0.score > $1.score }) {
            let b = c.box
            if kept.contains(where: { $0.box.inter(b) > 0.3 * min($0.box.area, b.area) }) { continue }
            if tables.contains(where: { $0.box.inter(b) > 0.3 * b.area }) || !looksFormula(b, lines) { continue }
            // مصفوفة قُرئت من خاناتها: لا تُقرأ مرة أخرى
            if lines.contains(where: { $0.words.contains { $0.formula && b.inter(Bx($0)) > 0 } }) { continue }
            if typed && plainRow(b, lines) { continue }
            kept.append((b, c.score < 0.45))
        }
        for (k, unsure) in kept {
            var box = k.grow(h * 0.12)
            // إطار مرسوم حول المعادلة: تُقرأ من داخله
            if let f = frames.filter({ $0.area > 0.6 * k.area && $0.inter(k) > 0.6 * $0.area }).min(by: { $0.area < $1.area }) {
                let m = h * 0.3
                box = Bx(max(box.l, f.l + m), max(box.t, f.t + m), min(box.r, f.r - m), min(box.b, f.b - m))
            }
            guard let text = LatexText.convert(try nets.formula(clean, box)), text.len <= 220, text.alnum > 0 else { continue }
            // كشف غير مؤكد: يُقبل فقط إن كان الناتج معادلة فعلًا
            if unsure && !text.uAny({ $0.isIn("=√Σ∫≤≥≈∞") }) { continue }
            out.append(RichWord(text, k, formula: true))
        }
        return out
    }

    /// يضع كل معادلة في السطر الذي تقع داخله، ويعيد ما هو في سطر وحده.
    private func put(_ formulas: [RichWord], into lines: inout [RLine], _ h: CGFloat) -> [RichWord] {
        var alone: [RichWord] = []
        for f in formulas {
            let fb = Bx(f)
            var host: RLine?
            lines = lines.compactMap { ln in
                let rest = ln.words.filter { q in
                    let b = Bx(q)
                    return !(fb.has(q) || fb.inter(b) > 0.4 * b.area)
                }
                let sameRow = ln.box.overY(fb) > 0.5 * min(ln.box.h, fb.h)
                if rest.count == ln.words.count && !(sameRow && ln.box.inter(fb) > 0.5 * fb.area) { return ln }
                if !rest.contains(where: { $0.text.alnum > 0 }) { return nil }
                let o = RLine(rest, ln.arabic, ln.box, ln.inkBox)
                if sameRow && host == nil { host = o }
                return o
            }
            guard let hl = host else { alone.append(f); continue }
            // حرف مفرد قُرئ من المعادلة نفسها ووقع بجوارها
            hl.words = hl.words.filter { q in !(q.text == f.text && f.text.len <= 2 && min(abs(f.l - q.r), abs(q.l - f.r)) < 0.6 * h) } + [f]
        }
        return alone
    }

    /// نص الملف نفسه في سطر واحد مستوٍ بلا أس ولا كسر: لا يحتاج إلى قراءة من الصورة.
    private func plainRow(_ box: Bx, _ lines: [RLine]) -> Bool {
        let q = lines.flatMap { l in l.words.filter { box.has($0) } }
        guard let first = q.first else { return false }
        let hh = q.high { $0.h }
        if box.h >= 1.9 * hh { return false }
        return q.allSatisfy { abs($0.b - first.b) < 0.12 * hh && $0.h > 0.8 * hh && !$0.text.uAny { $0.isIn("√∑∫∏") } }
    }

    private static let functions: Set<String> = ["sin", "cos", "tan", "log", "lim", "max", "min", "exp", "det", "var"]

    private func looksFormula(_ box: Bx, _ lines: [RLine]) -> Bool {
        let inside = lines.flatMap { l in l.words.filter { box.has($0) } }
        if inside.contains(where: { $0.text.uCount { RichText.isArabic($0) && RichText.isLetter($0) } >= 2 }) { return false }
        return inside.filter { $0.text.len >= 4 && $0.text.uAll { $0.isLatin } && !RichAnalyzer.functions.contains($0.text.lowercased()) }.count < 2
    }

    /// عنوان عربي خطه بلا جدول حروف: مرسوم على الصفحة وغائب عن نصها («مشكلة الدراسة»). سطر حبر بلا نص بين سطرين من العمود نفسه
    /// يُقرأ من الصورة. ما في الصور والأشكال لا يُقرأ.
    private func unsaid(_ bgr: Pix, _ ink: Pix, _ lines: inout [RLine], _ skip: [Bx], _ h: CGFloat) throws {
        if lines.reduce(0, { $0 + $1.words.filter { ArabicLayer.letters($0.text) > 0 }.count }) < 40 { return }
        let m = ink.copy()
        for b in lines.flatMap({ l in l.words.map { Bx($0) } + [l.box] }) + skip { m.fill(b.grow(0.2 * h), 0) }
        let lab = m.dilate(Int(max(3, 0.9 * h)), 3).parts()
        let found: [Bx] = lab.ids.map { i in
            let b = Bx(lab.all[i])
            return Bx(b.l + 0.45 * h, b.t, b.r - 0.45 * h, b.b)
        }.filter { $0.w > 2.5 * h && $0.h >= 0.7 * h && $0.h <= 2.4 * h }
        if found.count > 14 { return }
        func near(_ d: CGFloat) -> Bool { d >= -0.3 * h && d <= 3.5 * h }
        for b in found {
            // فوقه وتحته كلام من عموده (أو عنوان آخر مثله)
            func column(_ l: RLine) -> Bool { l.words.count >= 3 && l.box.overX(b) > 0.8 * b.w && l.box.w > b.w }
            func beside(_ o: Bx) -> Bool { o != b && o.overX(b) > 0.4 * min(o.w, b.w) }
            let below = lines.contains { column($0) && near($0.box.t - b.b) }
            let above = lines.contains { column($0) && near(b.t - $0.box.b) }
            if !below && !above { continue }
            if !below && !found.contains(where: { beside($0) && near($0.t - b.b) }) { continue }
            if !above && !found.contains(where: { beside($0) && near(b.t - $0.b) }) { continue }
            guard let t = nets.tight(ink, b.pad(0.3 * h, 0.1 * h)) else { continue }
            let s = try nets.readLine(bgr, ink, t)
            let text = s.spaced
            let n = ArabicLayer.letters(text)
            if s.conf < 0.85 || n < 5 || Double(n) < 0.7 * Double(text.uCount { !$0.properties.isWhitespace }) { continue }
            lines.append(RLine(s.words.map { RichWord($0, t.t, t.b) }, true, t))
        }
    }

    // ---------- الصورة ----------

    /// ميل الأسطر بدقة: الزاوية التي يصير عندها توزيع الحبر على الأسطر أوضح ما يكون، قريبًا من التقدير الأول أو من الصفر.
    private func lineAngle(_ m: Pix, _ guess: CGFloat) -> CGFloat {
        let w = 900, h = Int(Double(m.h) * 900 / Double(m.w))
        let ink = m.resized(w, h, .area).gray().ink()
        var at: [Int] = []
        for i in 0..<(w * h) where ink.p[i] != 0 { at.append(i) }
        if at.count > 60000 {
            let k = at.count / 60000 + 1
            at = at.enumerated().filter { $0.offset % k == 0 }.map { $0.element }
        }
        if at.count < 200 { return 0 }
        func sharp(_ deg: Double) -> Double {
            let t = tan(deg * .pi / 180)
            let pad = Int(Double(w) * abs(t)) + 2
            var c = [Int](repeating: 0, count: h + 2 * pad)
            for p in at { c[Int(Double(p / w) - Double(p % w) * t) + pad] += 1 }
            var sum = 0.0
            for i in 1..<c.count { let d = Double(c[i] - c[i - 1]); sum += d * d }
            return sum
        }
        var best = 0.0
        var top = sharp(0) * 1.03
        let g = Double(guess)
        var a = min(0, g) - 1
        while a <= max(0, g) + 1 {
            let v = sharp(a)
            if v > top { top = v; best = a }
            a += 0.1
        }
        return CGFloat(best)
    }

    /// ينقل مستطيل كلمة مع تدوير الصفحة (المركز يدور والحجم يبقى).
    private func turn(_ q: RichWord, _ m: Pix, _ deg: CGFloat) -> RichWord {
        let a = deg * .pi / 180
        let cx = CGFloat(m.w) / 2, cy = CGFloat(m.h) / 2
        let x = q.cx - cx, y = q.cy - cy
        let dx = cos(a) * x + sin(a) * y + cx - q.cx, dy = cos(a) * y - sin(a) * x + cy - q.cy
        var o = q
        o.l += dx
        o.r += dx
        o.t += dy
        o.b += dy
        return o
    }

    /// إضاءة غير متساوية (صورة بالهاتف): تُقسم الصورة على خلفيتها. الصفحات النظيفة لا تُمس.
    private func flatten(_ bgr: Pix) -> Pix {
        let g = bgr.gray()
        let s = g.resized(max(1, Int((Double(g.w) / 8).rounded())), max(1, Int((Double(g.h) / 8).rounded())), .area).brightest(15).smooth(15)
        var lo = 255, hi = 0
        for i in 0..<(s.w * s.h) { lo = min(lo, Int(s.p[i])); hi = max(hi, Int(s.p[i])) }
        if lo > 235 || hi - lo < 12 || lo < 40 { return bgr }
        let bg = s.resized(bgr.w, bgr.h)
        let out = Pix(bgr.w, bgr.h, 3)
        for i in 0..<(bgr.w * bgr.h) {
            let d = Float(bg.p[i])
            if d == 0 { continue }
            for k in 0..<3 { out.p[i * 3 + k] = UInt8(min(255, Float(bgr.p[i * 3 + k]) * 250 / d + 0.5)) }
        }
        return out
    }

    static func unknown(_ c: Unicode.Scalar) -> Bool { c.value < 32 || c.value == 0xFFFD }
}
