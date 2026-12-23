import Foundation

/// مستطيل بالبكسل.
struct Bx: Equatable {
    var l: CGFloat, t: CGFloat, r: CGFloat, b: CGFloat

    init(_ l: CGFloat, _ t: CGFloat, _ r: CGFloat, _ b: CGFloat) { self.l = l; self.t = t; self.r = r; self.b = b }
    init(_ q: RichWord) { self.init(q.l, q.t, q.r, q.b) }
    init(_ p: Part) { self.init(CGFloat(p.x), CGFloat(p.y), CGFloat(p.x + p.w), CGFloat(p.y + p.h)) }

    var w: CGFloat { r - l }
    var h: CGFloat { b - t }
    var cx: CGFloat { (l + r) / 2 }
    var cy: CGFloat { (t + b) / 2 }
    var area: CGFloat { max(0, w) * max(0, h) }
    func has(_ x: CGFloat, _ y: CGFloat) -> Bool { x >= l && x <= r && y >= t && y <= b }
    func has(_ q: RichWord) -> Bool { has(q.cx, q.cy) }
    /// التداخل على كل محور (سالب = فراغ).
    func overX(_ o: Bx) -> CGFloat { min(r, o.r) - max(l, o.l) }
    func overY(_ o: Bx) -> CGFloat { min(b, o.b) - max(t, o.t) }
    func inter(_ o: Bx) -> CGFloat { max(0, overX(o)) * max(0, overY(o)) }
    func grow(_ d: CGFloat) -> Bx { Bx(l - d, t - d, r + d, b + d) }
    func pad(_ dx: CGFloat, _ dy: CGFloat) -> Bx { Bx(l - dx, t - dy, r + dx, b + dy) }
    func dist(_ x: CGFloat, _ y: CGFloat) -> CGFloat {
        let dx = max(0, max(l - x, x - r)), dy = max(0, max(t - y, y - b))
        return (dx * dx + dy * dy).squareRoot()
    }

    static func of(_ a: [Bx]) -> Bx {
        var o = a[0]
        for q in a { o = Bx(min(o.l, q.l), min(o.t, q.t), max(o.r, q.r), max(o.b, q.b)) }
        return o
    }
    static func of(_ ws: [RichWord]) -> Bx { of(ws.map { Bx($0) }) }
}

/// ناتج نموذج: أبعاده وأرقامه.
struct Tensor {
    var shape: [Int]
    var data: [Float]
    init(_ data: [Float], _ shape: Int...) { self.data = data; self.shape = shape }
    init(data: [Float], shape: [Int]) { self.data = data; self.shape = shape }
}

/// ما يشغّل النماذج (ONNX). كلها داخل التطبيق وتعمل دون إنترنت:
///  det/ar   كشف الأسطر وقراءة العربية (PaddleOCR، Apache 2.0)
///  layout   تخطيط الصفحة (PP-DocLayout-S، Apache 2.0)
///  table    بنية الجدول (SLANet_plus من PP-Structure، Apache 2.0)
///  mfr      قراءة المعادلة (Pix2Text MFR 1.5، MIT)
protocol RichRunner: AnyObject {
    func run(_ model: String, _ floats: [String: Tensor], ids: (name: String, values: [Int64])?) throws -> [Tensor]
    func text(_ file: String) throws -> String
}

/// كلمة مقروءة وموضعها الأفقي.
struct ReadWord {
    var text: String
    var l: CGFloat, r: CGFloat
}

extension String {
    func uCount(_ f: (Unicode.Scalar) -> Bool) -> Int { unicodeScalars.reduce(0) { $0 + (f($1) ? 1 : 0) } }
    func uAny(_ f: (Unicode.Scalar) -> Bool) -> Bool { unicodeScalars.contains(where: f) }
    func uAll(_ f: (Unicode.Scalar) -> Bool) -> Bool { unicodeScalars.allSatisfy(f) }
    func uKeep(_ f: (Unicode.Scalar) -> Bool) -> String { String(String.UnicodeScalarView(unicodeScalars.filter(f))) }
    var len: Int { utf16.count }
    var letters: Int { uCount(RichText.isLetter) }
    var digits: Int { uCount(RichText.isDigit) }
    var alnum: Int { uCount { RichText.isLetter($0) || RichText.isDigit($0) } }
    var hasDigit: Bool { uAny(RichText.isDigit) }
    var hasLatin: Bool { uAny { $0.isLatin } }
    var head: Unicode.Scalar { unicodeScalars.first ?? " " }
    var tail: Unicode.Scalar { unicodeScalars.last ?? " " }
    /// آخر حرف بعد حذف الفراغ.
    var lastMark: Unicode.Scalar { unicodeScalars.last { !$0.properties.isWhitespace } ?? " " }
    var firstMark: Unicode.Scalar { unicodeScalars.first { !$0.properties.isWhitespace } ?? " " }

    /// بلا هذه العلامات في أوله وآخره.
    func strip(_ set: String, start: Bool = true, end: Bool = true) -> String {
        let bad = Set(set.unicodeScalars)
        var u = Substring(self).unicodeScalars
        while start, let c = u.first, bad.contains(c) { u.removeFirst() }
        while end, let c = u.last, bad.contains(c) { u.removeLast() }
        return String(u)
    }
}

extension Unicode.Scalar {
    var isLatin: Bool { (value >= 65 && value <= 90) || (value >= 97 && value <= 122) }
    var isLow: Bool { properties.isLowercase }
    var isUp: Bool { properties.isUppercase }
    var isPlainDigit: Bool { value >= 48 && value <= 57 }
    func isIn(_ s: String) -> Bool { s.unicodeScalars.contains(self) }
}

/// قراءة سطر: حروفه من اليسار لليمين كما تظهر، مع موضع كل كلمة.
struct LineRead {
    var words: [ReadWord]
    var conf: CGFloat

    var arabic: Int { words.reduce(0) { $0 + $1.text.uCount { RichText.isArabic($0) && RichText.isLetter($0) } } }
    var latin: Int { words.reduce(0) { $0 + $1.text.uCount { !RichText.isArabic($0) && RichText.isLetter($0) } } }
    var size: Int { words.reduce(0) { $0 + $1.text.len } }
    var joined: String { words.map { $0.text }.joined() }
    var spaced: String { words.map { $0.text }.joined(separator: " ") }

    /// الثقة موزونة بطول كل مقطع.
    static func join(_ l: [LineRead]) -> LineRead {
        var n = 0
        var sum: CGFloat = 0
        for q in l {
            let k = q.size
            n += k
            sum += q.conf * CGFloat(k)
        }
        return LineRead(words: l.flatMap { $0.words }, conf: n == 0 ? 0 : sum / CGFloat(n))
    }
}

struct Region {
    var label: String
    var score: CGFloat
    var box: Bx
}

final class RichNets {
    private let m: RichRunner
    /// حروف نموذج العربية: الفهرس 0 فراغ، والأخير مسافة.
    private let arChars: [String]
    private let tableWords: [String]
    private let formulaTokens: [String]
    var failed: Error?

    init(_ m: RichRunner) throws {
        self.m = m
        func lines(_ f: String) throws -> [String] {
            let s = try m.text(f)
            return (s.hasSuffix("\n") ? String(s.dropLast()) : s).components(separatedBy: "\n")
        }
        arChars = [""] + (try lines("ar_chars.txt")) + [" "]
        // نفس قاموس TableLabelDecode في PaddleOCR مع merge_no_span_structure
        var t = try lines("table_tokens.txt")
        if !t.contains("<td></td>") { t.append("<td></td>") }
        t.removeAll { $0 == "<td>" }
        tableWords = ["sos"] + t + ["eos"]
        formulaTokens = try lines("mfr_tokens.txt")
    }

    private func run(_ name: String, _ x: [String: Tensor], ids: (name: String, values: [Int64])? = nil) throws -> [Tensor] {
        try Task.checkCancellation()
        return try m.run(name, x, ids: ids)
    }

    private static let mean: [Float] = [0.485, 0.456, 0.406]
    private static let std: [Float] = [0.229, 0.224, 0.225]
    private static let half: [Float] = [0.5, 0.5, 0.5]

    private func chw(_ s: Pix, _ mean: [Float], _ std: [Float], rgb: Bool) -> [Float] {
        let n = s.w * s.h
        return [Float](unsafeUninitializedCapacity: n * 3) { out, count in
            for c in 0..<3 {
                let k = rgb ? 2 - c : c
                let a = 1 / (255 * std[c]), b = mean[c] / std[c]
                for i in 0..<n { out[c * n + i] = Float(s.p[i * 3 + k]) * a - b }
            }
            count = n * 3
        }
    }

    // ---------- الأسطر ----------

    /// أسطر النص في الصورة (DB)، وميل كل سطر.
    func detect(_ bgr: Pix, side: Int = 1600) throws -> [(box: Bx, deg: CGFloat)] {
        let k = min(1, Double(side) / Double(max(bgr.w, bgr.h)))
        func snap(_ v: Int) -> Int { max(32, Int((Double(v) * k / 32 + 0.5).rounded(.down)) * 32) }
        let w = snap(bgr.w), h = snap(bgr.h)
        let small = bgr.resized(w, h)
        let x = Tensor(chw(small, RichNets.mean, RichNets.std, rgb: false), 1, 3, h, w)
        let prob = try run("det", ["x": x])[0].data
        let bin = Pix(w, h)
        for i in 0..<(w * h) { bin.p[i] = prob[i] > 0.3 ? 255 : 0 }
        let lab = bin.parts()
        let outer = outside(bin)
        let sx = CGFloat(bgr.w) / CGFloat(w), sy = CGFloat(bgr.h) / CGFloat(h)
        var out: [(box: Bx, deg: CGFloat)] = []
        for id in lab.ids.reversed() {
            let r = lab.all[id]
            if r.w < 3 || r.h < 3 { continue }
            var x0 = r.x
            while lab.p[r.y * w + x0] != Int32(id) { x0 += 1 }
            // شكل داخل ثقب شكل آخر يُحسب معه
            if x0 > 0 && !outer[r.y * w + x0 - 1] { continue }
            let c = bin.trace(x0, r.y, hole: false)
            let score = inner(prob, w, lab, id, r)
            if score < 0.55 { continue }
            let q = Geo.tilted(c)
            let d = CGFloat(q.a * q.b * 1.6 / (2 * (q.a + q.b)))
            let l = max(0, (CGFloat(r.x) - d) * sx), t = max(0, (CGFloat(r.y) - d) * sy)
            let rr = min(CGFloat(bgr.w), (CGFloat(r.x + r.w) + d) * sx), b = min(CGFloat(bgr.h), (CGFloat(r.y + r.h) + d) * sy)
            out.append((Bx(l, t, rr, b), CGFloat(q.deg)))
        }
        return out
    }

    /// ما يصل إليه الفراغ من حافة الصورة.
    private func outside(_ m: Pix) -> [Bool] {
        let w = m.w, h = m.h
        var out = [Bool](repeating: false, count: w * h)
        var todo: [Int] = []
        func add(_ i: Int) { if !out[i] && m.p[i] == 0 { out[i] = true; todo.append(i) } }
        for x in 0..<w { add(x); add((h - 1) * w + x) }
        for y in 0..<h { add(y * w); add(y * w + w - 1) }
        while let i = todo.popLast() {
            let x = i % w
            if x > 0 { add(i - 1) }
            if x < w - 1 { add(i + 1) }
            if i >= w { add(i - w) }
            if i < w * (h - 1) { add(i + w) }
        }
        return out
    }

    /// متوسط الاحتمال داخل الشكل وثقوبه.
    private func inner(_ prob: [Float], _ w: Int, _ lab: Labels, _ id: Int, _ r: Part) -> Double {
        let shape = Pix(r.w, r.h)
        for y in 0..<r.h { for x in 0..<r.w where lab.p[(r.y + y) * w + r.x + x] == Int32(id) { shape.p[y * r.w + x] = 255 } }
        let out = outside(shape)
        var s = 0.0
        var n = 0
        for y in 0..<r.h { for x in 0..<r.w where !out[y * r.w + x] {
            s += Double(prob[(r.y + y) * w + r.x + x])
            n += 1
        } }
        return n == 0 ? 0 : s / Double(n)
    }

    private func clip(_ m: Pix, _ b: Bx) -> PxRect {
        let l = min(m.w - 2, max(0, Int(b.l))), t = min(m.h - 2, max(0, Int(b.t)))
        return PxRect(x: l, y: t, w: min(m.w - l, max(2, Int(b.r) - l)), h: min(m.h - t, max(2, Int(b.b) - t)))
    }

    /// المقاطع المتصلة غير الصفرية.
    private func bands(_ v: [Int]) -> [ClosedRange<Int>] {
        var out: [ClosedRange<Int>] = []
        var s = -1
        for i in 0...v.count {
            let on = i < v.count && v[i] > 0
            if on && s < 0 { s = i }
            if !on && s >= 0 { out.append(s...(i - 1)); s = -1 }
        }
        return out
    }

    /// حدود الحبر داخل مستطيل: القص الملاصق للحروف يرفع دقة نموذج العربية كثيرًا.
    func tight(_ ink: Pix, _ box: Bx) -> Bx? {
        let r = clip(ink, box)
        let bs = bands(ink.rowSums(r))
        guard let first = bs.first, let last = bs.last else { return nil }
        // أطراف سطر مجاور دخلت من أعلى المستطيل أو أسفله: شريط رفيع يفصله فراغ عن السطر نفسه
        var top = first.lowerBound, bottom = last.upperBound
        if bs.count > 1 {
            let h = Double(r.h)
            if first.lowerBound == 0 && Double(first.upperBound) < 0.15 * h { top = bs[1].lowerBound }
            if last.upperBound >= r.h - 1 && Double(last.lowerBound) > 0.85 * h { bottom = bs[bs.count - 2].upperBound }
        }
        let cols = ink.colSums(PxRect(x: r.x, y: r.y + top, w: r.w, h: max(1, bottom + 1 - top)))
        guard let a = cols.firstIndex(where: { $0 > 0 }), let z = cols.lastIndex(where: { $0 > 0 }) else { return nil }
        return Bx(CGFloat(r.x + a), CGFloat(r.y + top), CGFloat(r.x + z + 1), CGFloat(r.y + bottom + 1))
    }

    /// يقسم سطرًا عند الفراغات بين الكلمات إلى مقاطع لا يزيد عرضها على ratio من ارتفاعه.
    private func chunks(_ ink: Pix, _ line: Bx, _ ratio: CGFloat, _ gapK: CGFloat) -> [Bx] {
        let r = clip(ink, line)
        let cols = ink.colSums(r)
        let h = line.h
        var cuts: [Int] = []
        var s = -1
        for i in cols.indices {
            if cols[i] == 0 { if s < 0 { s = i } } else if s >= 0 {
                if CGFloat(i - s) > gapK * h && s > 0 { cuts.append((s + i) / 2) }
                s = -1
            }
        }
        var out: [Bx] = []
        var x = 0
        let most = ratio * h
        while CGFloat(r.w - x) > most {
            let from = CGFloat(x) + 0.3 * most, to = CGFloat(x) + most
            guard let c = cuts.last(where: { CGFloat($0) > from && CGFloat($0) <= to }) ?? cuts.first(where: { CGFloat($0) > to }) else { break }
            out.append(Bx(CGFloat(r.x + x), line.t, CGFloat(r.x + c), line.b))
            x = c
        }
        out.append(Bx(CGFloat(r.x + x), line.t, line.r, line.b))
        return out
    }

    /// يقرأ سطرًا بنموذج العربية: مقاطع قصيرة بقص ملاصق. المقطع المشكوك فيه أو المختلط (عربي وإنجليزي)
    /// يُقرأ مرة ثانية كلمة كلمة، وتبقى القراءة الأعلى ثقة.
    func readLine(_ bgr: Pix, _ ink: Pix, _ line: Bx) throws -> LineRead {
        // النموذج يُسقط النقطة والنقطتين غالبًا: تُعرفان من شكلهما، ويُقرأ ما بينهما
        var out: [LineRead] = []
        var from = line.l
        let least = 0.15 * line.h
        for q in stops(ink, line) {
            if q.l - from >= least { out.append(try readPart(bgr, ink, Bx(from, line.t, q.l, line.b))) }
            from = q.r
            out.append(LineRead(words: [q], conf: 1))
        }
        if line.r - from > least { out.append(try readPart(bgr, ink, Bx(from, line.t, line.r, line.b))) }
        let all = LineRead.join(out)
        if all.arabic == 0 { return out.count == 1 ? all : try readPart(bgr, ink, line) }
        // العلامة تلتصق بالكلمة التي قبلها منطقيًا: التي إلى يمينها في العربية
        var words: [ReadWord] = []
        var mark = ""
        for w in all.words {
            if w.text == "." || w.text == ":" { mark = w.text; continue }
            // «1.5» اتسع ما حول نقطته: عدد واحد، لا نهاية جملة
            if mark == ".", let p = words.last, p.text.uAll({ $0.isPlainDigit }), w.text.head.isPlainDigit, w.l - p.r < 0.75 * line.h {
                words[words.count - 1] = ReadWord(text: p.text + "." + w.text, l: p.l, r: w.r)
                mark = ""
                continue
            }
            let joins = !mark.isEmpty && !w.text.tail.isIn(".:،؛؟!")
            words.append(joins ? ReadWord(text: w.text + mark, l: w.l, r: w.r) : w)
            mark = ""
        }
        return LineRead(words: words, conf: all.conf)
    }

    /// نقطة نهاية الجملة أو النقطتان: شكل صغير لا حبر فوقه ولا تحته، وبعده فراغ (فلا تُحسب نقطة 13.5).
    private func stops(_ ink: Pix, _ line: Bx) -> [ReadWord] {
        let r = clip(ink, line)
        let h = line.h
        let segs = bands(ink.colSums(r))
        var out: [ReadWord] = []
        for (k, g) in segs.enumerated() {
            let w = CGFloat(g.count)
            if w > 0.22 * h || w < 0.05 * h { continue }
            // في السطر العربي ما بعد النقطة على يسارها
            let left = k == 0 ? h : CGFloat(g.lowerBound - segs[k - 1].upperBound)
            if left < 0.13 * h { continue }
            let rows = ink.rowSums(PxRect(x: r.x + g.lowerBound, y: r.y, w: g.count, h: r.h))
            let bs = bands(rows)
            // الدال والهمزة صغيرتان أيضًا لكنهما مجوّفتان، والنقطة ممتلئة
            func dot(_ b: ClosedRange<Int>) -> Bool {
                let n = CGFloat(b.count)
                let sum = CGFloat(rows[b].reduce(0, +)) / 255
                return n <= 1.45 * w && n >= 0.65 * w && sum > 0.54 * w * n
            }
            let mark: String
            if bs.count == 1 && dot(bs[0]) && CGFloat(bs[0].lowerBound + bs[0].upperBound) / 2 > 0.5 * CGFloat(r.h) { mark = "." }
            else if bs.count == 2 && bs.allSatisfy(dot) { mark = ":" }
            else { continue }
            out.append(ReadWord(text: mark, l: CGFloat(r.x + g.lowerBound), r: CGFloat(r.x + g.upperBound + 1)))
        }
        return out.count > 6 ? [] : out
    }

    private static let number = rx("[\\d.,]+%?")

    private func readPart(_ bgr: Pix, _ ink: Pix, _ line: Bx) throws -> LineRead {
        let cs = chunks(ink, line, 6, 0.2)
        var parts: [LineRead] = []
        for c in cs {
            let r = try readChunk(bgr, c.pad(line.h * 0.08, 0))
            let mixed = r.arabic > 0 && r.latin > 0
            if r.conf >= 0.93 && !mixed { parts.append(r); continue }
            var best = r
            if let t = tight(ink, c) {
                let q = try readChunk(bgr, t.pad(t.h * 0.1, t.h * 0.05))
                if q.conf > best.conf && CGFloat(q.size) >= CGFloat(best.size) * 0.7 { best = q }
            }
            if mixed || best.conf < 0.85 {
                let ws = chunks(ink, c, 0.1, 0.22)
                if ws.count > 1 {
                    var rs: [LineRead] = []
                    for w in ws {
                        guard let t = tight(ink, w) else { continue }
                        let q = try readChunk(bgr, Bx(t.l, line.t, t.r, line.b).pad(t.h * 0.1, 0))
                        if !q.words.isEmpty { rs.append(q) }
                    }
                    let j = LineRead.join(rs)
                    if mixed && j.conf > best.conf - 0.06 || j.conf > best.conf { best = j }
                }
            }
            parts.append(best)
        }
        // رقم انقسم بين مقطعين («51» «8»): الفراغ حول 1 أضيق من فراغ بين كلمتين
        for i in parts.indices.dropFirst() {
            guard let a = parts[i - 1].words.last, let b = parts[i].words.first,
                  a.text.matches(RichNets.number), b.text.matches(RichNets.number),
                  let x = tight(ink, cs[i])?.l, let y = tight(ink, cs[i - 1])?.r, x - y <= 0.4 * line.h else { continue }
            parts[i - 1].words.removeLast()
            parts[i].words[0] = ReadWord(text: a.text + b.text, l: a.l, r: b.r)
        }
        return LineRead.join(parts.filter { !$0.words.isEmpty })
    }

    /// قراءة مستقلة لرقم واحد بهامش أوسع، لحسم خلاف قراءتين.
    func readNumber(_ bgr: Pix, _ ink: Pix, _ box: Bx) throws -> String {
        let t = tight(ink, box) ?? box
        return try readChunk(bgr, t.pad(t.h * 0.35, t.h * 0.18)).joined
    }

    private func readChunk(_ bgr: Pix, _ box: Bx) throws -> LineRead {
        let q = clip(bgr, box)
        let w = min(3200, max(16, Int((Double(48 * q.w) / Double(q.h) + 0.5).rounded(.down))))
        let net = max(w, 160)
        let small = bgr.resized(w, 48, q.h > 48 ? .area : .cubic, from: q)
        let padded = Pix(net, 48, 3, fill: 128)
        for y in 0..<48 { (padded.p + y * net * 3).update(from: small.p + y * w * 3, count: w * 3) }
        let x = Tensor(chw(padded, RichNets.half, RichNets.half, rgb: false), 1, 3, 48, net)
        let r = try run("ar", ["x": x])[0]
        let steps = r.shape[1], n = r.shape[2]
        let px = CGFloat(net) / CGFloat(steps) * CGFloat(q.w) / CGFloat(w)
        struct Got { var c: String; var x: CGFloat; var p: Float }
        var got: [Got] = []
        var last = 0
        r.data.withUnsafeBufferPointer { d in
            for s in 0..<steps {
                let row = d.baseAddress! + s * n
                var best = 0
                for k in 1..<n where row[k] > row[best] { best = k }
                if best != 0 && best != last && best < arChars.count {
                    got.append(Got(c: arChars[best], x: CGFloat(q.x) + (CGFloat(s) + 0.5) * px, p: row[best]))
                }
                last = best
            }
        }
        var words: [ReadWord] = []
        let step = CGFloat(q.h) * 0.25
        var cur: [Got] = []
        func flush() {
            if let f = cur.first, let e = cur.last {
                let a = max(box.l, f.x - step)
                words.append(ReadWord(text: RichNets.logical(cur.map { $0.c }), l: a, r: max(a + 1, min(box.r, e.x + step))))
            }
            cur = []
        }
        func digit(_ s: String) -> Bool { RichText.isDigit(s.head) }
        for (i, g) in got.enumerated() {
            if g.c.isBlank { flush(); continue }
            // «12 - 16»: النموذج قد يُسقط المسافات حول الشرطة، وهي تغيّر ترتيب الأرقام في السطر العربي
            if g.c == "-", let p = cur.last, i + 1 < got.count, digit(p.c), digit(got[i + 1].c), got[i + 1].x - p.x > 0.75 * CGFloat(q.h) {
                flush(); cur = [g]; flush()
                continue
            }
            if g.c == "-", cur.isEmpty, let p = words.last, RichText.isDigit(p.text.tail) { cur = [g]; flush(); continue }
            cur.append(g)
        }
        flush()
        // ألف وحدها ليست كلمة عربية: هي الرقم 1 («1 غرام»)
        if words.count > 1 { for k in words.indices where words[k].text == "ا" { words[k].text = "1" } }
        let sum = got.reduce(Float(0)) { $0 + $1.p }
        return LineRead(words: words, conf: got.isEmpty ? 0 : CGFloat(sum) / CGFloat(got.count))
    }

    /// النموذج يعطي الحروف كما تظهر من اليسار؛ الكلمة العربية تُعكس، والأرقام والحروف اللاتينية داخلها لا تُعكس.
    static func logical(_ chars: [String]) -> String {
        let s = chars.joined()
        if !RichText.hasArabic(s) { return s }
        // «GI» قُرئت «Gا»: ألف بين حروف لاتينية وحدها هي I
        if s.hasLatin && s.uAll({ !RichText.isArabic($0) || $0 == "ا" }) { return s.replacingOccurrences(of: "ا", with: "I") }
        var parts: [String] = []
        var run = ""
        for c in chars {
            let u = c.head
            if c.unicodeScalars.count == 1 && (u.isLatin || RichText.isDigit(u) || u.isIn(":*./%+-")) { run += c } else {
                if !run.isEmpty { parts.append(run) }
                run = ""
                parts.append(c)
            }
        }
        if !run.isEmpty { parts.append(run) }
        return parts.reversed().joined()
    }

    // ---------- التخطيط والجداول والمعادلات ----------

    private static let labels = [
        "paragraph_title", "image", "text", "number", "abstract", "content", "figure_title", "formula", "table", "table_title",
        "reference", "doc_title", "footnote", "header", "algorithm", "footer", "seal", "chart_title", "chart", "formula_number",
        "header_image", "footer_image", "aside_text"
    ]

    func layout(_ bgr: Pix) throws -> [Region] {
        let small = bgr.resized(480, 480, .cubic)
        let x = Tensor(chw(small, RichNets.mean, RichNets.std, rgb: true), 1, 3, 480, 480)
        let s = Tensor([480 / Float(bgr.h), 480 / Float(bgr.w)], 1, 2)
        let d = try run("layout", ["image": x, "scale_factor": s])[0].data
        var out: [Region] = []
        for i in stride(from: 0, to: d.count - 5, by: 6) {
            let k = Int(d[i])
            guard d[i + 1] >= 0.35, RichNets.labels.indices.contains(k) else { continue }
            let q = Bx(CGFloat(d[i + 2]), CGFloat(d[i + 3]), CGFloat(d[i + 4]), CGFloat(d[i + 5]))
            out.append(Region(label: RichNets.labels[k], score: CGFloat(d[i + 1]), box: q))
        }
        return out
    }

    struct TCell { var row: Int; var col: Int; var box: Bx }

    func table(_ bgr: Pix, _ box: Bx) throws -> [TCell] {
        let b = clip(bgr, box)
        let k = 488 / CGFloat(max(b.w, b.h))
        let w = max(1, Int(CGFloat(b.w) * k)), h = max(1, Int(CGFloat(b.h) * k))
        let full = chw(bgr.resized(w, h, .linear, from: b), RichNets.mean, RichNets.std, rgb: false)
        var data = [Float](repeating: 0, count: 3 * 488 * 488)
        for c in 0..<3 { for y in 0..<h {
            let s = (c * h + y) * w, d = (c * 488 + y) * 488
            data.replaceSubrange(d..<(d + w), with: full[s..<(s + w)])
        } }
        let r = try run("table", ["x": Tensor(data, 1, 3, 488, 488)])
        let (loc, probs) = r[0].shape[2] == 8 ? (r[0], r[1]) : (r[1], r[0])
        let steps = probs.shape[1], n = probs.shape[2]
        var out: [TCell] = []
        var ri = -1, ci = 0
        var taken = Set<[Int]>()
        var pending: Bx?
        var cs = 1, rs = 1
        func place(_ q: Bx) {
            if ri < 0 { ri = 0 }
            while taken.contains([ri, ci]) { ci += 1 }
            for y in 0..<rs { for z in 0..<cs { taken.insert([ri + y, ci + z]) } }
            out.append(TCell(row: ri, col: ci, box: q))
            ci += cs
            cs = 1
            rs = 1
        }
        for s in 0..<steps {
            var best = 0
            for q in 1..<n where probs.data[s * n + q] > probs.data[s * n + best] { best = q }
            let tk = best < tableWords.count ? tableWords[best] : "eos"
            if tk == "eos" && s > 0 { break }
            func bx() -> Bx {
                let v = (0..<8).map { i in CGFloat(loc.data[s * 8 + i]) * 488 / k + CGFloat(i % 2 == 0 ? b.x : b.y) }
                let xs = [v[0], v[2], v[4], v[6]], ys = [v[1], v[3], v[5], v[7]]
                return Bx(xs.min()!, ys.min()!, xs.max()!, ys.max()!)
            }
            func span() -> Int { min(60, max(1, Int(tk.uKeep { $0.isPlainDigit }) ?? 1)) }
            if tk == "<tr>" { ri += 1; ci = 0 }
            else if tk == "<td></td>" { place(bx()) }
            else if tk == "<td" { pending = bx() }
            else if tk.hasPrefix(" colspan") { cs = span() }
            else if tk.hasPrefix(" rowspan") { rs = span() }
            else if tk == ">", let q = pending { place(q); pending = nil }
        }
        return out
    }

    /// يقرأ معادلة ويعيدها LaTeX.
    func formula(_ bgr: Pix, _ box: Bx) throws -> String {
        let small = bgr.resized(384, 384, .cubic, from: clip(bgr, box))
        let x = Tensor(chw(small, RichNets.half, RichNets.half, rgb: true), 1, 3, 384, 384)
        let hidden = try run("mfr_encoder", ["pixel_values": x])[0]
        var ids: [Int64] = [1]
        var bytes: [UInt8] = []
        while ids.count < 220 {
            let r = try run("mfr_decoder", ["encoder_hidden_states": hidden], ids: ("input_ids", ids))[0]
            let n = r.shape[2]
            let at = (ids.count - 1) * n
            var best = 0
            for q in 1..<n where r.data[at + q] > r.data[at + best] { best = q }
            if best == 2 { break }
            ids.append(Int64(best))
            if best > 3 && best < formulaTokens.count {
                for u in formulaTokens[best].unicodeScalars { if let b = RichNets.byteOf[u.value] { bytes.append(b) } }
            }
        }
        return String(decoding: bytes, as: UTF8.self)
    }

    /// ترميز GPT-2 للبايتات (ByteLevel BPE).
    private static let byteOf: [UInt32: UInt8] = {
        var m: [UInt32: UInt8] = [:]
        var n: UInt32 = 0
        for b in 0..<256 {
            let keep = (33...126).contains(b) || (161...172).contains(b) || (174...255).contains(b)
            if keep { m[UInt32(b)] = UInt8(b) } else { m[256 + n] = UInt8(b); n += 1 }
        }
        return m
    }()
}
