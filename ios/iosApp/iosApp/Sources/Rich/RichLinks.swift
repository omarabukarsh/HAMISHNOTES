import Foundation

// ربط الأسهم بالنصوص التي تصل بينها.

extension RichAnalyzer {
    private static func arrow(_ a: ArrowSeg, right: Bool, _ box: Bx) -> RichWord {
        RichWord(right ? "→" : "←", Bx(min(a.x1, a.x2), box.t, max(a.x1, a.x2), box.b))
    }

    /// أسطر متلاصقة فوق بعضها بحجم واحد: نص واحد.
    private func group(_ seed: RLine, _ lines: [RLine], _ h: CGFloat) -> [Int] {
        var out = [seed]
        while out.count < 5 {
            let u = Bx.of(out.map { $0.box })
            func fits(_ l: RLine) -> Bool {
                if out.contains(where: { $0 === l }) { return false }
                let gap = max(l.box.t - u.b, u.t - l.box.b)
                return gap < 0.35 * h && l.box.overX(u) > 0.5 * min(l.box.w, u.w) && abs(l.box.h - seed.box.h) < 0.3 * seed.box.h
            }
            guard let l = lines.first(where: fits) else { break }
            out.append(l)
        }
        return out.sorted { $0.box.cy < $1.box.cy }.map { $0.id }
    }

    /// ما يشير إليه طرف السهم (x, y)، وطرفه الآخر (ox, oy).
    private func node(_ x: CGFloat, _ y: CGFloat, _ ox: CGFloat, _ oy: CGFloat, _ lines: [RLine], _ inner: [Bx], _ h: CGFloat) -> (ids: [Int], line: RLine)? {
        if let bx = inner.min(by: { $0.dist(x, y) < $1.dist(x, y) }), bx.dist(x, y) < 1.2 * h {
            let ids = lines.filter { bx.has($0.box.cx, $0.box.cy) }.sorted { $0.box.cy < $1.box.cy }
            if let f = ids.first { return (ids.map { $0.id }, f) }
        }
        // أقرب نص في اتجاه السهم
        func cost(_ l: RLine) -> CGFloat {
            let b = l.box
            let px = min(max(x, b.l), b.r) - x, py = min(max(y, b.t), b.b) - y
            var c = b.dist(x, y)
            if px * (x - ox) + py * (y - oy) < 0 { c += 1.5 * h }
            // السهم الأفقي يشير إلى ما في صفه، لا إلى سطر أقرب تحته
            if abs(y - oy) < 0.15 * abs(x - ox) && (y < b.t - 0.2 * h || y > b.b + 0.2 * h) { c += 1.2 * h }
            return c
        }
        let near = lines.filter { $0.words.contains { $0.text.alnum > 0 } }.map { (line: $0, cost: cost($0)) }
        guard let ln = near.min(by: { $0.cost < $1.cost })?.line else { return nil }
        let ahead = (ln.box.cx - x) * (x - ox) + (ln.box.cy - y) * (y - oy) > 0
        return ln.box.dist(x, y) > (ahead ? 2.6 : 1.5) * h ? nil : (group(ln, lines, h), ln)
    }

    func link(_ arrows: [ArrowSeg], _ lines: inout [RLine], _ boxes: [Bx], _ h: CGFloat, _ w: CGFloat) -> [RichLink] {
        let inner = innermost(boxes)
        var out: [RichLink] = []
        var inline: [(a: RLine, b: RLine, arrow: ArrowSeg?)] = []
        for a in arrows {
            if max(a.x1, a.x2) < 0.012 * w || min(a.x1, a.x2) > 0.988 * w { continue } // حافة الصفحة
            if let ln = upDown(a, lines, inner, h) {
                // العلامة في وسط سطر قُسم عندها: يعود سطرًا واحدًا
                func before(_ o: RLine) -> Bool {
                    let gap = ln.box.l - o.box.r
                    return o !== ln && abs(o.box.cy - ln.box.cy) < 0.4 * h && gap >= 0 && gap <= 2.2 * h
                }
                let first = ln.words.min { $0.l < $1.l }?.text
                if !ln.rtl, first == "↑" || first == "↓", let p = lines.filter(before).max(by: { $0.box.r < $1.box.r }) { inline.append((p, ln, nil)) }
                continue
            }
            if alongText(a, lines, h) { continue }
            let dx = abs(a.x1 - a.x2), dy = abs(a.y1 - a.y2)
            let boxed = inner.contains { $0.dist(a.x1, a.y1) < 1.2 * h || $0.dist(a.x2, a.y2) < 1.2 * h }
            if !boxed && hypot(dx, dy) < 1.1 * h { continue }
            let forward = a.head2 == (a.x2 > a.x1)
            if !boxed && a.head1 != a.head2 && dy < 0.25 * dx {
                // سهم أفقي بين جزأي سطر واحد: يبقى داخل الجملة
                let x1 = min(a.x1, a.x2), x2 = max(a.x1, a.x2), y = (a.y1 + a.y2) / 2
                func inRow(_ l: RLine) -> Bool {
                    if !forward && inline.contains(where: { $0.arrow == nil && $0.b === l }) { return false }
                    return y > l.box.t + 0.15 * l.box.h && y < l.box.b - 0.15 * l.box.h
                }
                let row = lines.filter(inRow)
                let left = row.filter { $0.box.r < x1 + 0.6 * h && x1 - $0.box.r < 1.5 * h }.max { $0.box.r < $1.box.r }
                let right = row.filter { $0.box.l > x2 - 0.6 * h && $0.box.l - x2 < 1.5 * h }.min { $0.box.l < $1.box.l }
                let from = forward ? left : right
                func sentence(_ f: RLine) -> Bool {
                    if f.words.count >= 3 || f.bullet || inline.contains(where: { $0.b === f }) { return true }
                    return firstWord(f).map { ListMark.isMark($0.text) } == true || continued(f, lines, h)
                }
                if let f = from, sentence(f) {
                    if let l = left, let r = right { inline.append((l, r, a)); continue }
                    // في آخر السطر ولا شيء أمامه: الكلام يكمل في السطر التالي. شكل مائل في زخرفة الصفحة ليس سهمًا يكمل الجملة
                    if dy < 0.1 * dx { f.words.append(RichAnalyzer.arrow(a, right: f === left, f.box)) }
                    continue
                }
            }
            guard let p = node(a.x1, a.y1, a.x2, a.y2, lines, inner, h), let q = node(a.x2, a.y2, a.x1, a.y1, lines, inner, h) else { continue }
            if p.ids == q.ids {
                // سهم بين كلمتين في السطر نفسه: يعود إلى مكانه في السطر
                let ln = p.line
                if p.ids.count == 1 && ln.box.has((a.x1 + a.x2) / 2, (a.y1 + a.y2) / 2) && dy < 0.4 * h && a.head1 != a.head2 {
                    ln.words.append(RichAnalyzer.arrow(a, right: a.head2 ? a.x2 > a.x1 : a.x1 > a.x2, ln.box))
                }
                continue
            }
            if p.ids.contains(where: { q.ids.contains($0) }) { continue }
            let ends = [p.ids, q.ids].map { ids in lines.filter { ids.contains($0.id) }.map { $0.box } }
            if ends.contains(where: { edgeOf(a, Bx.of($0), h) }) { continue }
            // سهم رأسي بلا مربعات يجب أن يقع فوق النص أو تحته، لا بعد نهايته
            if !boxed && dx < 0.2 * dy {
                let x = (a.x1 + a.x2) / 2
                if ends.contains(where: { e in !e.contains { x > $0.l - 0.3 * h && x < $0.r + 0.3 * h } }) { continue }
            }
            let k = a.head2 ? RichLink(from: p.ids, to: q.ids, both: a.head1) : RichLink(from: q.ids, to: p.ids)
            if !out.contains(where: { $0.from == k.from && $0.to == k.to }) { out.append(k) }
        }
        var moved: [ObjectIdentifier: RLine] = [:]
        func now(_ l: RLine) -> RLine {
            var q = l
            while let n = moved[ObjectIdentifier(q)] { q = n }
            return q
        }
        var kept: [RLine] = []
        for (l0, r0, a) in inline {
            let l = now(l0), q = now(r0)
            if l === q { continue }
            let sign = a.map { [RichAnalyzer.arrow($0, right: ($0.x2 > $0.x1) == $0.head2, l.box)] } ?? []
            let one = RLine(l.words + sign + q.words, l.arabic, Bx.of([l.box, q.box]), l.inkBox)
            one.id = l.id
            one.bullet = l.bullet
            if let k = lines.firstIndex(where: { $0 === l }) { lines[k] = one }
            lines.removeAll { $0 === q }
            // تبقى الأسطر القديمة حيّة كي لا يتكرر عنوانها في الذاكرة
            kept += [l, q]
            moved[ObjectIdentifier(l)] = one
            moved[ObjectIdentifier(q)] = one
            func fixed(_ ids: [Int]) -> [Int] { ids.map { $0 == q.id ? l.id : $0 }.unique() }
            for (i, k) in out.enumerated() where k.from.contains(q.id) || k.to.contains(q.id) {
                out[i] = RichLink(from: fixed(k.from), to: fixed(k.to), both: k.both)
            }
        }
        return out
    }

    /// يحذف روابط ليست أسهمًا فعلًا.
    func realLinks(_ links: [RichLink], _ lines: [RLine], _ h: CGFloat) -> [RichLink] {
        func line(_ id: Int) -> RLine? { lines.first { $0.id == id } }
        func prose(_ ids: [Int]) -> RLine? { ids.compactMap(line).first { $0.words.count >= 5 } }
        func down(_ a: Bx, _ b: Bx) -> CGFloat { max(a.t, b.t) - min(a.b, b.b) }
        // سطر وسط فقرة مشدودة
        func inside(_ a: RLine) -> Bool {
            if a.words.count < 4 { return false }
            return lines.contains { o in
                o !== a && o.words.count >= 4 && abs(o.box.r - a.box.r) < 0.4 * h && abs(o.box.l - a.box.l) < 0.4 * h && down(o.box, a.box) < 0.6 * h
            }
        }
        return links.filter { k in
            // سطران طويلان متتاليان في فقرة واحدة: بقايا حبر بينهما لا سهم
            if let a = prose(k.from)?.box, let b = prose(k.to)?.box, a.overX(b) > 0.7 * min(a.w, b.w), down(a, b) < 2.5 * h { return false }
            let ends = (k.from + k.to).compactMap(line)
            // ختم أو رمز مربع بين عمودين: طرفاه سطران وسط فقرتين مشدودتين
            if k.from.count == 1 && k.to.count == 1 && ends.filter(inside).count >= (k.both ? 1 : 2) { return false }
            return !ends.contains { $0.entry }
        }
    }

    func innermost(_ boxes: [Bx]) -> [Bx] { boxes.filter { b in !boxes.contains { $0.area < b.area && b.has($0.cx, $0.cy) } } }

    /// «سهم» طويل يبدأ قبل النص وينتهي بعده: حافة لوحة ملوّنة، والسهم الحقيقي يقف عند النص.
    private func edgeOf(_ a: ArrowSeg, _ text: Bx, _ h: CGFloat) -> Bool {
        let flat = abs(a.x1 - a.x2) >= abs(a.y1 - a.y2)
        let from = flat ? min(a.x1, a.x2) : min(a.y1, a.y2), to = flat ? max(a.x1, a.x2) : max(a.y1, a.y2)
        return to - from > 8 * h && (flat ? text.l : text.t) > from && (flat ? text.r : text.b) < to
    }

    /// سطر يكمل جملة السطر الذي فوقه.
    private func continued(_ ln: RLine, _ lines: [RLine], _ h: CGFloat) -> Bool {
        if firstWord(ln)?.text.head.isLow != true { return false }
        return lines.contains { p in
            let gap = ln.box.t - p.box.b
            return p !== ln && p.words.count >= 3 && abs(gap) <= 0.6 * h && p.box.cy < ln.box.cy - 0.5 * h &&
                abs(p.box.l - ln.box.l) < 2 * h && !p.text.lastMark.isIn(".:؛;؟?!")
        }
    }

    /// خط تحت الكلام أو زخرفة بمحاذاته: السهم الحقيقي يقع بين النصين لا بجانبهما.
    private func alongText(_ a: ArrowSeg, _ lines: [RLine], _ h: CGFloat) -> Bool {
        let l = min(a.x1, a.x2), r = max(a.x1, a.x2), t = min(a.y1, a.y2), b = max(a.y1, a.y2)
        let dx = r - l, dy = b - t
        if dy < 0.2 * dx {
            let y = (t + b) / 2
            return lines.contains { ln in
                if y <= ln.box.t || y >= ln.box.b + 0.5 * h { return false }
                return ln.words.reduce(CGFloat(0)) { $0 + max(0, min(r, $1.r) - max(l, $1.l)) } > 0.5 * dx
            }
        }
        if dx < 0.2 * dy {
            let x = (l + r) / 2
            let beside = lines.filter { x > $0.box.l - 1.2 * h && x < $0.box.r + 1.2 * h }
            return beside.reduce(CGFloat(0)) { $0 + max(0, min(b, $1.box.b) - max(t, $1.box.t)) } > 0.5 * dy
        }
        return false
    }

    /// سهم رأسي قصير بجانب كلمة (↑CO2 أو HCL ↓): زيادة أو نقصان، وليس ربطًا بين سطرين.
    private func upDown(_ a: ArrowSeg, _ lines: [RLine], _ boxes: [Bx], _ h: CGFloat) -> RLine? {
        let dy = abs(a.y1 - a.y2)
        if a.head1 == a.head2 || abs(a.x1 - a.x2) > 0.35 * dy || dy > 2.9 * h { return nil }
        let x = (a.x1 + a.x2) / 2, t = min(a.y1, a.y2), b = max(a.y1, a.y2)
        func oneEnd(_ q: Bx) -> Bool {
            let p = q.dist(x, t), s = q.dist(x, b)
            return p < 0.5 * h && s > 0.5 * h || s < 0.5 * h && p > 0.5 * h
        }
        if boxes.contains(where: oneEnd) { return nil }
        // سهم أطول بين نصين فوقه وتحته: ربط، والكلمة بجانبه تسمية له
        if dy > 2.4 * h && lines.contains(where: { $0.box.b <= t + 0.3 * h && $0.box.dist(x, t) < h }) &&
            lines.contains(where: { $0.box.t >= b - 0.3 * h && $0.box.dist(x, b) < h }) { return nil }
        let tail = a.head2 ? a.y1 : a.y2
        var best: (line: RLine, word: RichWord, cost: CGFloat)?
        for l in lines { for q in l.words where q.text.alnum > 0 {
            let gap = max(0, max(q.l - x, x - q.r)), cover = (min(b, q.b) - max(t, q.t)) / q.h
            if gap >= 1.3 * h || cover <= (tail >= q.t && tail <= q.b ? 0.3 : 0.55) { continue }
            let off = tail < q.t - 0.3 * h || tail > q.b + 0.6 * h
            let cost = gap - cover * h + (off ? 0.5 * h : 0)
            if cost < best?.cost ?? .infinity { best = (l, q, cost) }
        } }
        guard let n = best, !n.line.entry else { return nil }
        let up = a.head2 ? a.y2 < a.y1 : a.y1 < a.y2
        let q = n.word
        // قبل الكلمة إن كان عند بدايتها، وبعدها إن كان عند نهايتها
        let at = x < q.cx ? min(x, q.l) - 1 : max(x, q.r) + 1
        n.line.words.append(RichWord(up ? "↑" : "↓", Bx(at - 1, q.t, at, q.b)))
        return n.line
    }
}
