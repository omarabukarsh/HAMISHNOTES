import Foundation

/// المصفوفات في الصفحة: قوسان كبيران متقابلان بينهما صفوف وأعمدة. تصير المصفوفة كلمة واحدة في سطرها بصيغة
/// «[1 2 | 3; 4 5 | 6]»، ويعرضها MatrixText شبكة.
enum RichMatrix {
    private struct Found { var box: Bx; var text: String; var inside: Set<Int> }
    private struct Bracket { var box: Bx; var left: Bool }

    /// أشكال طويلة ضيقة: أقواس مربعة ومستديرة، وخطوط رأسية (عمود الطرف الأيمن في المصفوفة الموسعة).
    private static func shapes(_ ink: Pix, _ h: CGFloat) -> ([Bracket], [Bx]) {
        var out: [Bracket] = []
        var bars: [Bx] = []
        let lab = ink.parts()
        for i in lab.ids {
            let q = lab.all[i]
            let w = CGFloat(q.w), hh = CGFloat(q.h)
            if hh < 1.6 * h || hh > 16 * h || w > 1.1 * h || hh < 2.1 * w { continue }
            let box = Bx(q)
            if w <= 0.14 * h + 2 { bars.append(box); continue }
            // وسط الحبر في كل صف
            let mid: [CGFloat] = (0..<q.h).map { r in
                let row = lab.p + (q.y + r) * lab.w + q.x
                var a = -1, b = -1
                for c in 0..<q.w where row[c] == Int32(i) { if a < 0 { a = c }; b = c }
                return a < 0 ? -1 : CGFloat(a + b) / 2
            }
            func mean(_ from: CGFloat, _ to: CGFloat) -> CGFloat {
                let v = mid[Int(from * (hh - 1))...Int(to * (hh - 1))].filter { $0 >= 0 }
                return v.isEmpty ? w / 2 : v.reduce(0, +) / CGFloat(v.count)
            }
            let body = mean(0.35, 0.65)
            let top = mean(0, 0.03) - body, end = mean(0.97, 1) - body
            // قوس الحاضنة { له سنّ في وسطه
            let tooth = mean(0.48, 0.52)
            if abs(tooth - mean(0.25, 0.35)) > 0.3 * w && abs(tooth - mean(0.65, 0.75)) > 0.3 * w { continue }
            let d = 0.13 * w
            if top > d && end > d { out.append(Bracket(box: box, left: true)) }
            else if top < -d && end < -d { out.append(Bracket(box: box, left: false)) }
        }
        // قوس مربع لامسته خانة: خط رأسي في طرفيه سنّان قصيران إلى جهة واحدة
        let long = ink.open(1, Int(1.6 * h)).parts()
        let reach = Int(0.7 * h)
        for i in long.ids {
            let q = long.all[i]
            if CGFloat(q.w) > 0.22 * h + 2 || CGFloat(q.h) > 16 * h { continue }
            let box = Bx(q)
            if out.contains(where: { $0.box.inter(box) > 0.5 * box.area }) { continue }
            // طول الحبر المتصل بالخط عند طرفه
            func tick(_ rows: ClosedRange<Int>, _ dir: Int) -> CGFloat {
                var best = 0
                for row in rows where row >= 0 && row < ink.h {
                    var c = dir > 0 ? q.x + q.w : q.x - 1
                    var k = 0
                    while k <= reach && ink.on(c, row) { k += 1; c += dir }
                    best = max(best, k)
                }
                return CGFloat(best)
            }
            let t = max(2, Int(0.08 * h))
            let up = (q.y - 1)...(q.y + t), down = (q.y + q.h - 1 - t)...(q.y + q.h)
            func side(_ dir: Int) -> Bool { [tick(up, dir), tick(down, dir)].allSatisfy { $0 >= 0.12 * h && $0 < CGFloat(reach) } }
            let right = side(1), left = side(-1)
            if right != left {
                out.append(Bracket(box: box, left: right))
                bars.removeAll { $0.inter(box) > 0.5 * $0.area }
            } else if !right && !bars.contains(where: { $0.inter(box) > 0 }) { bars.append(box) }
        }
        return (out, bars)
    }

    private static func find(_ ink: Pix, _ words: [RichWord], _ brackets: [Bracket], _ bars: [Bx], _ h: CGFloat) -> [Found] {
        var out: [Found] = []
        for a in brackets.filter({ $0.left }).sorted(by: { $0.box.l < $1.box.l }) {
            func level(_ b: Bx) -> Bool { abs(b.t - a.box.t) < 0.2 * a.box.h && abs(b.b - a.box.b) < 0.2 * a.box.h }
            guard let z = brackets.filter({ !$0.left && $0.box.l > a.box.r && level($0.box) }).min(by: { $0.box.l < $1.box.l }) else { continue }
            if brackets.contains(where: { $0.left && $0.box != a.box && level($0.box) && $0.box.l > a.box.l && $0.box.l < z.box.l }) { continue }
            let box = Bx(a.box.l, min(a.box.t, z.box.t), z.box.r, max(a.box.b, z.box.b))
            if let g = grid(ink, words, box, a.box.r, z.box.l, bars, h) { out.append(Found(box: box, text: g.0, inside: g.1)) }
        }
        return out
    }

    /// ما يعلو بعضه بعضًا في خانة واحدة: كسر، ونقاط رأسية، وجذر رمزه أعلى من عدده.
    private static func stacked(_ ink: Pix, _ words: [RichWord], _ h: CGFloat) -> [RichWord] {
        var out = words.sorted { $0.cy < $1.cy }
        for a in out where a.text == "√" {
            // الجذر المرسوم بجانب العدد لا المسجّل فوقه
            func drawn(_ b: RichWord) -> CGFloat {
                let hb = b.b - b.t
                return CGFloat(filled(ink, Bx(a.l, b.t + 0.3 * hb, min(a.r, b.l + 0.1 * h), b.b - 0.25 * hb)))
            }
            func fits(_ b: RichWord) -> Bool {
                let gap = b.l - a.r, down = b.cy - a.cy
                return b != a && gap >= -0.4 * h && gap <= 0.35 * h && b.cx > a.cx && down > -0.5 * h && down < 1.7 * h && drawn(b) > 0.1 * h
            }
            guard var b = out.filter(fits).max(by: { drawn($0) < drawn($1) }) else { continue }
            out.removeAll { $0 == a }
            guard let k = out.firstIndex(of: b) else { continue }
            b.text = "√" + b.text
            b.l = a.l
            out[k] = b
        }
        func dots(_ w: RichWord) -> Bool { w.text.uAll { $0 == "." || $0 == "⋮" } }
        func part(_ s: String) -> String { s.len > 1 && s.alnum < s.unicodeScalars.count ? "(\(s))" : s }
        func merged(_ a: RichWord, _ b: RichWord) -> String? {
            if b.cy <= a.cy || min(a.r, b.r) - max(a.l, b.l) < 0.5 * min(a.r - a.l, b.r - b.l) { return nil }
            if dots(a) && dots(b) && b.t - a.b < 0.45 * h { return "⋮" }
            if b.cy - a.cy >= 1.7 * h || dots(a) || dots(b) || a.text.contains("/") || b.text.contains("/") { return nil }
            return a.text.alnum > 0 && b.text.alnum > 0 && ruled(ink, a, b) ? part(a.text) + "/" + part(b.text) : nil
        }
        var again = true
        while again {
            again = false
            out.sort { $0.cy < $1.cy }
            search: for i in out.indices { for j in out.indices where i != j {
                let a = out[i], b = out[j]
                guard let t = merged(a, b) else { continue }
                out.remove(at: max(i, j))
                out.remove(at: min(i, j))
                out.append(RichWord(text: t, l: min(a.l, b.l), t: min(a.t, b.t), r: max(a.r, b.r), b: max(a.b, b.b), line: b.line, block: b.block))
                again = true
                break search
            } }
        }
        return out
    }

    /// خط كسر بين كلمتين: حبر متصل أفقيًا يغطي أعرضهما.
    private static func ruled(_ ink: Pix, _ a: RichWord, _ b: RichWord) -> Bool {
        let l = max(0, Int(min(a.l, b.l))), r = min(ink.w, Int(max(a.r, b.r)))
        let top = max(0, Int(a.cy)), end = min(ink.h, Int(b.cy))
        if r - l < 4 || end - top < 4 { return false }
        var from = -1
        for y in top..<end {
            let n = ink.count(PxRect(x: l, y: y, w: r - l, h: 1))
            let full = CGFloat(n) >= 0.92 * CGFloat(r - l)
            if full && from < 0 { from = y }
            if !full && from >= 0 {
                // قاعدة «2» خط أيضًا، لكنها فوق سطر الكتابة لا تحته
                return CGFloat(y - from) <= max(5, 0.2 * (b.cy - a.cy)) && CGFloat(from) >= a.b - 0.21 * (a.b - a.t)
            }
        }
        return false
    }

    private static func filled(_ ink: Pix, _ q: Bx) -> Int {
        let x = max(0, Int(q.l)), y = max(0, Int(q.t)), x2 = min(ink.w, Int(q.r)), y2 = min(ink.h, Int(q.b))
        return x2 <= x || y2 <= y ? 0 : ink.count(PxRect(x: x, y: y, w: x2 - x, h: y2 - y))
    }

    private static func grid(_ ink: Pix, _ words: [RichWord], _ box: Bx, _ l: CGFloat, _ r: CGFloat, _ bars: [Bx], _ h: CGFloat) -> (String, Set<Int>)? {
        let wide = box.grow(0.1 * h)
        let ids = words.indices.filter { wide.has(words[$0]) }
        var inner: [RichWord] = []
        for k in ids {
            var q = words[k]
            // القوس نفسه قُرئ مع ما بجانبه: «[3» و«0]»
            if q.l < l + 0.1 * h { q.text = q.text.strip("[(|⎡ ", end: false) }
            if q.r > r - 0.1 * h { q.text = q.text.strip("., ", start: false).strip("])| ", start: false) }
            if q.text.isEmpty || q.text == "|" { continue }
            inner.append(q)
        }
        var rows: [[RichWord]] = []
        for w in stacked(ink, inner, h).sorted(by: { $0.cy < $1.cy }) {
            if let q = rows.last, abs(q.map { $0.cy }.reduce(0, +) / CGFloat(q.count) - w.cy) < 0.45 * h { rows[rows.count - 1].append(w) }
            else { rows.append([w]) }
        }
        if rows.count < 2 || rows.count > 14 { return nil }
        let all = rows.flatMap { $0 }
        // كلام بين قوسين مرسومين (في مخطط مثلًا) ليس مصفوفة
        if all.contains(where: { MatrixText.wordy($0.text) }) { return nil }
        // أعمدة: فراغ رأسي لا تقطعه كلمة في أي صف
        var cuts: [CGFloat] = []
        var right = CGFloat.infinity
        for w in all.sorted(by: { $0.l < $1.l }) {
            if right == .infinity { right = w.r }
            if w.l - right > 0.42 * h { cuts.append((right + w.l) / 2) }
            right = max(right, w.r)
        }
        let cols = cuts.count + 1
        if cols > 14 { return nil }
        // قبل أي عمود يقع الخط الفاصل
        var split: Int?
        if let b = bars.first(where: { $0.l > l && $0.r < r && $0.h > 0.7 * box.h && $0.inter(box) > 0.8 * $0.area })?.cx,
           let k = cuts.indices.min(by: { abs(cuts[$0] - b) < abs(cuts[$1] - b) }), abs(cuts[k] - b) < h { split = k + 1 }
        func cell(_ row: [RichWord], _ c: Int) -> String {
            let ws = row.filter { w in cuts.filter { w.cx > $0 }.count == c }.sorted { $0.l < $1.l }
            var s = ""
            for (k, w) in ws.enumerated() {
                if k > 0 && w.l - ws[k - 1].r > 0.12 * h { s += " " }
                s += w.text
            }
            return s.replacingOccurrences(of: ";", with: ",").trimmed()
        }
        let cells = rows.map { q in (0..<cols).map { cell(q, $0) } }
        let full = cells.reduce(0) { $0 + $1.filter { !$0.isEmpty }.count }
        if CGFloat(full) < 0.75 * CGFloat(rows.count * cols) || cells.contains(where: { $0.contains { $0.len > 26 } }) { return nil }
        return (MatrixText.write(cells, split: split), Set(ids))
    }

    /// كلمات الصفحة بعد أن تصير كل مصفوفة كلمة واحدة. المصفوفات المتجاورة وما بينها (= و+ و→) في سطر واحد.
    static func fold(_ ink: Pix, _ input: [RichWord], _ h: CGFloat) -> [RichWord] {
        let (brackets, bars) = shapes(ink, h)
        if brackets.isEmpty { return input }
        // حرف القوس الكبير مسجّل أعلى من مكانه المرسوم، فيقع وسط كلام السطر الذي فوقه ويقطع كلماته
        func isStray(_ w: RichWord) -> Bool {
            guard w.text.len == 1, w.text.head.isIn("[]()|") else { return false }
            return brackets.contains { q in
                let b = q.box
                return abs(b.cx - w.cx) < 0.45 * h && b.h > 1.6 * h && w.cy > b.t - 1.7 * h && w.cy < b.b && min(w.b, b.b) - max(w.t, b.t) < 0.8 * b.h
            }
        }
        let stray = input.filter(isStray)
        var words = input
        if !stray.isEmpty {
            words = input.filter { !isStray($0) }.grouped { $0.line }.flatMap { g -> [RichWord] in
                var out: [RichWord] = []
                for w in g.items.sorted(by: { $0.l < $1.l }) {
                    if let p = out.last, w.l - p.r < 0.05 * h, w.l - p.r > -0.2 * h, RichText.isLetter(p.text.tail), RichText.isLetter(w.text.head),
                       abs(p.cy - w.cy) < 0.2 * h, stray.contains(where: { $0.line == w.line && $0.l < w.r && $0.r > p.l }) {
                        out[out.count - 1].text += w.text
                        out[out.count - 1].r = max(p.r, w.r)
                    } else { out.append(w) }
                }
                return out
            }
        }
        let found = find(ink, words, brackets, bars, h)
        if found.isEmpty { return words }
        let gone = found.reduce(into: Set<Int>()) { $0.formUnion($1.inside) }
        var rest = words.indices.filter { !gone.contains($0) }.map { words[$0] }
        var id = (words.map { $0.line }.max() ?? 0) + 1
        var out: [RichWord] = []
        var left = found.sorted { $0.box.t < $1.box.t }
        while !left.isEmpty {
            // صف واحد من المصفوفات
            var row = [left.removeFirst()]
            func near(_ b: Bx) -> Bool { row.contains { m in max(b.l - m.box.r, m.box.l - b.r) < 5 * h && abs(b.cy - m.box.cy) < 0.6 * h } }
            while let k = left.firstIndex(where: { near($0.box) }) { row.append(left.remove(at: k)) }
            let line = id
            id += 1
            // ما حول المصفوفة في وسط ارتفاعها: من سطرها
            var u = Bx.of(row.map { $0.box })
            var more = true
            while more {
                more = false
                for k in rest.indices where rest[k].line != line {
                    let w = rest[k]
                    if abs(w.cy - u.cy) < 0.5 * h && max(w.l - u.r, u.l - w.r) < 1.1 * h {
                        rest[k].line = line
                        u = Bx(min(u.l, w.l), u.t, max(u.r, w.r), u.b)
                        more = true
                    }
                }
            }
            for m in row { out.append(RichWord(text: m.text, l: m.box.l, t: m.box.t, r: m.box.r, b: m.box.b, line: line, block: 0, formula: true)) }
        }
        return rest + out
    }
}
