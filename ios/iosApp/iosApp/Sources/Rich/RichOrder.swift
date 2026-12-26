import Foundation

// ترتيب القراءة وبنية الصفحة: أعمدة وعناوين وفقرات وقوائم ومخططات.

private final class Item {
    let box: Bx
    let line: RLine?
    let table: Int
    let formula: RichWord?

    init(_ box: Bx, line: RLine? = nil, table: Int = -1, formula: RichWord? = nil) {
        self.box = box
        self.line = line
        self.table = table
        self.formula = formula
    }

    var key: ObjectIdentifier { ObjectIdentifier(self) }
}

private struct Triple: Hashable { var a: Int, b: Int, c: Int }

/// الكلمة أول بند مرقّم.
private func startsNumbered(_ w: RichWord?) -> Bool { w.map { ListMark.isNumbered($0.text) } ?? false }

extension RichAnalyzer {
    /// الخطوط الأفقية الطويلة المرسومة في الصفحة خارج الجداول.
    func longRules(_ ink: Pix, _ w: CGFloat, _ h: CGFloat, _ tables: [Bx]) -> [Bx] {
        let lab = ink.open(Int(0.45 * w), 1).parts()
        return lab.ids.map { Bx(lab.all[$0]) }.filter { q in q.h < 0.6 * h && !tables.contains { $0.grow(0.5 * h).has(q.cx, q.cy) } }
    }

    func assemble(_ lines: [RLine], _ tables: [Grid2], _ alone: [RichWord], _ regions: [Region], _ links: [RichLink], _ drawn: [[Bx]], _ frames: [Bx],
                  _ h: CGFloat, _ w: CGFloat, _ tall: CGFloat) -> RichPage {
        var items = lines.map { Item($0.box, line: $0) }
        for (i, t) in tables.enumerated() { items.append(Item(t.box, table: i)) }
        for f in alone { items.append(Item(Bx(f), formula: f)) }
        let rtl = RichText.isRtl(lines.flatMap { $0.words } + tables.flatMap { $0.words })
        let (top, body, foot) = margins(items, h, tall)
        func row(_ l: [Item]) -> [Item] {
            l.sorted { a, b in
                let p = Int(a.box.cy / h), q = Int(b.box.cy / h)
                if p != q { return p < q }
                return rtl ? a.box.r > b.box.r : a.box.l < b.box.l
            }
        }
        var frameOf: [Int: Bx] = [:]
        var charts: [[Item]] = []
        for d in drawn { if let c = chart(d, body, rtl, w, &frameOf) { charts.append(c) } }
        charts += axes(body, h, &frameOf)
        let taken = Set(charts.flatMap { $0 }.map { $0.key })
        charts += cards(frames, body.filter { !taken.contains($0.key) }, rtl, h, w)
        // محور أفقي: سطر واحد
        var axisLine: [Int: Int] = [:]
        for c in charts where c.count >= 4 && c.allSatisfy({ $0.line?.text.matches(ListMark.numeric) == true }) {
            let ids = c.compactMap { $0.line?.id }
            if c.high({ $0.box.cy }) - c.low({ $0.box.cy }) < 0.6 * h { for i in ids { axisLine[i] = ids[0] } }
        }
        // المخطط يدخل في ترتيب الصفحة كأنه عنصر واحد، ثم تُكتب كلماته بترتيبها داخله
        let inside = Set(charts.flatMap { $0 }.map { $0.key })
        let wholes = charts.map { c in Item(Bx.of(c.map { $0.box })) }
        var parts: [ObjectIdentifier: [Item]] = [:]
        for (i, q) in wholes.enumerated() { parts[q.key] = charts[i] }
        let middle = order(body.filter { !inside.contains($0.key) } + wholes, rtl, h, w, 0).flatMap { parts[$0.key] ?? [$0] }
        let ordered = row(top) + middle + row(foot)
        let below = Set(foot.map { $0.key })

        var nodeOf: [Int: Int] = [:]
        for (i, n) in links.flatMap({ [$0.from, $0.to] }).enumerated() { for k in n where nodeOf[k] == nil { nodeOf[k] = i } }
        let gaps: [CGFloat] = ordered.pairs.compactMap { a, b in
            if a.line == nil || b.line == nil { return nil }
            let g = b.box.t - a.box.b
            return g > -0.6 * h && g < 1.2 * h ? g : nil
        }.sorted()
        // التباعد المعتاد بين سطري الفقرة الواحدة: الربع الأصغر من الفراغات
        // (تباعد واسع يُقبل فقط إن تكرر في الصفحة، وإلا فهو فراغ بين فقرات قصيرة)
        let usual = gaps.isEmpty ? 0.3 * h : gaps[gaps.count / 4]
        let steady = gaps.count >= 6 && Double(gaps.filter { abs($0 - usual) < 0.12 * h }.count) >= 0.4 * Double(gaps.count)
        let leading = min(usual, steady ? 0.95 * h : 0.45 * h)

        let open = doubled(ordered.compactMap { $0.line }, leading, h, w)
        let titled = Set(ordered.indices.filter { isTitle(ordered, $0, h) }.compactMap { ordered[$0].line?.id })

        var words: [RichWord] = []
        var kinds: [RichKind] = []
        var nextLine = lines.count
        var prev: Item?
        var firstOfBlock: RLine?
        for (at, it) in ordered.enumerated() {
            defer { prev = it }
            if it.table >= 0 {
                kinds.append(.T)
                var ids: [Triple: Int] = [:]
                for var q in tables[it.table].words {
                    let k = Triple(a: q.line, b: q.row, c: q.col)
                    if ids[k] == nil { ids[k] = nextLine; nextLine += 1 }
                    q.block = kinds.count - 1
                    q.line = ids[k] ?? 0
                    words.append(q)
                }
                continue
            }
            if var f = it.formula {
                kinds.append(.F)
                f.block = kinds.count - 1
                f.line = nextLine
                nextLine += 1
                words.append(f)
                continue
            }
            guard let ln = it.line else { continue }
            let p = prev?.line, last = kinds.last, frame = frameOf[ln.id]
            var rest = false
            func options() -> Int { ordered[(at + 1)..<max(at + 1, min(ordered.count, at + 9))].filter { $0.line.flatMap { firstWord($0) }?.text.has(ListMark.option) == true }.count }
            func bigStart() -> Bool {
                let q = ln.box
                if q.h < 1.25 * h || frame != nil || ln.words.count > 12 || ln.text.lastMark.isIn(".:؛;") { return false }
                guard at + 1 < ordered.count, let n = ordered[at + 1].line else { return false }
                let gap = n.box.t - q.b
                return abs(n.box.h - q.h) < 0.06 * q.h && gap >= -0.4 * q.h && gap <= 0.6 * q.h && n.box.overX(q) > 0 && kindOf(n, regions, h, w) == .H
            }
            var kind = kindOf(ln, regions, h, w)
            switch kind {
            case .H:
                if frame != nil || below.contains(it.key) { kind = .P }
                else if let b = p, last != .H, last != .T, continues(b, ln, leading, h, w) { kind = .P }
                else if let b = p, last == .P || last == .L, rests(b, ln) { kind = .P; rest = true }
            case .L:
                if titled.contains(ln.id) && frame == nil && options() < 3 { kind = .H }
            case .P:
                // عنوان التفّ على سطرين، أو سطر العنوان الأول العريض أو المنتهي بفاصلة وتحته بقيته بحجمه نفسه
                if let b = p, last == .H, wraps(b, ln, h) { kind = .H } else if bigStart() { kind = .H }
            default: break
            }
            var join = false
            if let p = p, let fo = firstOfBlock, nodeOf[p.id] == nodeOf[ln.id] {
                let gap = ln.box.t - p.box.b
                if frame != nil || frameOf[p.id] != nil {
                    // مربع في مخطط: كلامه كله جزء واحد، إلا بنود قائمة فيه
                    join = frame == frameOf[p.id] && kind == .P && (last == .P || last == .L)
                } else if last == .H {
                    join = kind == .H && !startsNumbered(firstWord(ln)) && abs(p.box.h - ln.box.h) < 0.2 * p.box.h &&
                        (gap < 0.8 * h || self.rest(p, ln)) && gap > -0.6 * p.box.h
                } else if last == .P || last == .L, kind == .P {
                    join = !newParagraph(p, fo, ln, last ?? .P, leading, h) || last == .P && open.contains(ln.id) || rest
                }
            }
            if !join {
                kinds.append(kind)
                firstOfBlock = ln
            }
            for var q in !join && kind == .L ? bulleted(ln) : ln.words {
                q.block = kinds.count - 1
                q.line = axisLine[ln.id] ?? ln.id
                words.append(q)
            }
        }
        return RichPage(words: words, blocks: kinds, links: links)
    }

    /// «1.» غامق و«2.» عادي في القائمة نفسها: بنود لا عناوين. وكذلك سطر تكمل جملته في سطر عادي.
    private func isTitle(_ ordered: [Item], _ k: Int, _ h: CGFloat) -> Bool {
        guard let ln = ordered[k].line, caption(ln) else { return false }
        if k + 1 < ordered.count, let u = ordered[k + 1].line, !u.strong, ln.text.lastMark != ":", u.box.t - ln.box.b < 0.6 * h {
            if unclosed(ln.text) || firstWord(u)?.text.head.isLow == true { return false }
        }
        guard let n = number(ln) else { return true }
        for q in ordered[(k + 1)...] {
            if let l = q.line, number(l) == n + 1, abs(q.box.l - ln.box.l) < 2 * h { return caption(l) }
        }
        return true
    }

    private func unclosed(_ s: String) -> Bool { s.uCount { $0 == "(" } > s.uCount { $0 == ")" } }

    /// أرقام محور في رسم بياني: متساوية التباعد ومتساوية الزيادة، تُكتب معًا في جزء واحد بعيدًا عن النص.
    private func axes(_ body: [Item], _ h: CGFloat, _ frameOf: inout [Int: Bx]) -> [[Item]] {
        struct Num { var item: Item; var v: Double? }
        let nums: [Num] = body.compactMap { i in
            guard let l = i.line, l.words.count == 1, frameOf[l.id] == nil, l.text.matches(ListMark.numeric) else { return nil }
            let t = l.text.replacingOccurrences(of: "−", with: "-").uKeep { RichText.isDigit($0) || $0 == "." || $0 == "-" }
            return Num(item: i, v: Double(t))
        }
        if nums.count < 4 { return [] }
        var used = Set<ObjectIdentifier>()
        var out: [[Item]] = []
        for flat in [true, false] {
            func at(_ n: Num) -> CGFloat { flat ? n.item.box.cx : n.item.box.cy }
            func steady(_ l: [Num]) -> Bool {
                guard let a = l[0].v, let b = l[1].v else { return false }
                let gap = at(l[1]) - at(l[0]), step = b - a
                if step == 0 || gap <= 0.8 * h { return false }
                return l.pairs.allSatisfy { p, q in
                    guard let x = p.v, let y = q.v else { return false }
                    return abs(at(q) - at(p) - gap) < 0.12 * gap + 0.3 * h && abs(y - x - step) < 0.02 * abs(step) + 1e-4
                }
            }
            let sorted = nums.sorted { at($0) < at($1) }
            for seed in sorted where !used.contains(seed.item.key) {
                let s = seed.item.box
                func sameLine(_ n: Num) -> Bool {
                    let b = n.item.box
                    if used.contains(n.item.key) { return false }
                    return flat ? abs(b.cy - s.cy) < 0.3 * h : abs(b.r - s.r) < 0.3 * h || abs(b.cx - s.cx) < 0.3 * h
                }
                var run: [Num] = []
                func close() {
                    if run.count < 4 { return }
                    let box = Bx.of(run.map { $0.item.box })
                    out.append(run.map { $0.item })
                    for q in run {
                        used.insert(q.item.key)
                        if let id = q.item.line?.id { frameOf[id] = box }
                    }
                }
                for i in sorted.filter(sameLine) {
                    if run.isEmpty || steady(run + [i]) { run.append(i); continue }
                    close()
                    let two = [run[run.count - 1], i]
                    run = !used.contains(two[0].item.key) && steady(two) ? two : [i]
                }
                close()
            }
        }
        return out
    }

    /// مربعات متجاورة في كل منها سطران فأكثر: يُقرأ كل مربع كاملًا قبل الذي يليه.
    private func cards(_ frames: [Bx], _ body: [Item], _ rtl: Bool, _ h: CGFloat, _ w: CGFloat) -> [[Item]] {
        typealias Card = (box: Bx, items: [Item])
        let full: [Card] = frames.filter { $0.w < 0.48 * w }.compactMap { b in
            let l = body.filter { b.has($0.box.cx, $0.box.cy) && $0.box.l > b.l - 0.3 * h && $0.box.r < b.r + 0.3 * h }
            if l.count < 2 || l.contains(where: { $0.line == nil }) || l.reduce(CGFloat(0), { $0 + $1.box.h }) <= 0.25 * b.h { return nil }
            return (b, l)
        }
        let inner = full.filter { c in !full.contains { $0.box.area < c.box.area && c.box.has($0.box.cx, $0.box.cy) } }
        func hasNeighbour(_ c: Card) -> Bool {
            let b = c.box
            return inner.contains { o in o.box != b && b.overY(o.box) > 0.5 * min(b.h, o.box.h) && (o.box.l > b.r - 0.5 * h || o.box.r < b.l + 0.5 * h) }
        }
        return inner.filter(hasNeighbour).map { order($0.items, rtl, h, w, 0) }
    }

    /// كلمات مخطط من مربعات موصولة: صفًا بعد صف، وأسطر المربع الواحد معًا. nil = مربعات فيها فقرات لا مخطط.
    /// frameOf يُملأ بمربع كل سطر، ليُجمع نصه.
    private func chart(_ boxes: [Bx], _ body: [Item], _ rtl: Bool, _ w: CGFloat, _ frameOf: inout [Int: Bx]) -> [Item]? {
        typealias Cell = (box: Bx, items: [Item])
        let nodes: [Cell] = innermost(boxes).map { b in
            (b, body.filter { $0.line != nil && b.has($0.box.cx, $0.box.cy) }.sorted { $0.box.cy < $1.box.cy })
        }.filter { !$0.items.isEmpty }
        let short = nodes.filter { n in n.items.count <= 4 && n.items.reduce(0) { $0 + ($1.line?.words.count ?? 0) } <= 12 }.count
        if nodes.count < 3 || Double(short) < 0.8 * Double(nodes.count) { return nil }
        let area = Bx.of(nodes.map { $0.box })
        let used = Set(nodes.flatMap { $0.items }.map { $0.key })
        // تسميات بين المربعات بلا إطار
        let loose = body.filter { !used.contains($0.key) && $0.table < 0 && area.has($0.box.cx, $0.box.cy) }
        if loose.contains(where: { $0.box.w > 0.5 * w }) { return nil }
        let cells: [Cell] = nodes + loose.map { ($0.box, [$0]) }
        var rows: [[Cell]] = []
        for c in cells.sorted(by: { $0.box.cy < $1.box.cy }) {
            if let r = rows.last, r.contains(where: { $0.box.overY(c.box) > 0.5 * min($0.box.h, c.box.h) }) { rows[rows.count - 1].append(c) } else { rows.append([c]) }
        }
        for n in nodes { for i in n.items { if let id = i.line?.id { frameOf[id] = n.box } } }
        return rows.flatMap { r in r.sorted { rtl ? $0.box.cx > $1.box.cx : $0.box.cx < $1.box.cx }.flatMap { $0.items } }
    }

    // ---------- نوع السطر ----------

    /// بند القائمة يبدأ بـ «• »؛ البند المرقّم يحتفظ برقمه.
    private func bulleted(_ ln: RLine) -> [RichWord] {
        guard let f = firstWord(ln), let k = ln.words.firstIndex(of: f) else { return ln.words }
        var out = ln.words
        let t = f.text
        if ln.rtl && ListMark.isMirror(t) {
            out[k].text = t.uKeep(RichText.isDigit) + (t.contains("-") ? "-" : t.contains(".") ? "." : ")")
            return out
        }
        if ListMark.isKept(t) { return out }
        if ListMark.isDot(t) { out[k].text = "•"; return out }
        if ListMark.stuck(t) {
            // النقطة ملتصقة بأول كلمة: تصيران كلمتين
            let cut = f.w / CGFloat(t.len)
            var dot = f, rest = f
            dot.text = t.head.isIn(ListMark.kept) ? String(t.head) : "•"
            rest.text = String(String.UnicodeScalarView(t.unicodeScalars.dropFirst()))
            if ln.rtl { dot.l = f.r - cut; rest.r = f.r - cut } else { dot.r = f.l + cut; rest.l = f.l + cut }
            out.replaceSubrange(k...k, with: [dot, rest])
            return out
        }
        if !ln.bullet { return out }
        return out + [RichWord("•", ln.rtl ? Bx(f.r + 1, f.t, f.r + 2, f.b) : Bx(f.l - 2, f.t, f.l - 1, f.b))]
    }

    /// عنوان مرقّم: «5. Effect on GIT» بخط غامق بين أسطر عادية، وليس سؤالًا ولا جملة.
    private func caption(_ ln: RLine) -> Bool {
        guard ln.strong, !ln.bullet, ln.words.count >= 2, ln.words.count <= 13, let f = firstWord(ln), ListMark.isNumbered(f.text) else { return false }
        let t = ln.text
        return !f.text.has(ListMark.optionLow) && !t.lastMark.isIn(".,،؛;?؟") && t.letters >= 3
    }

    /// رقم البند: «2.» ← 2.
    private func number(_ ln: RLine) -> Int? {
        guard let t = firstWord(ln)?.text, ListMark.isNumbered(t) else { return nil }
        var n: Int?
        for u in t.strip("(", end: false).unicodeScalars {
            guard RichText.isDigit(u), let v = u.properties.numericValue else { break }
            n = (n ?? 0) * 10 + Int(v)
        }
        return n
    }

    /// سطر أخير من فقرة، أقصر من الذي فوقه وجملته لم تنته: ليس عنوانًا وإن بدا حرفه أكبر قليلًا.
    private func continues(_ p: RLine, _ n: RLine, _ leading: CGFloat, _ h: CGFloat, _ w: CGFloat) -> Bool {
        if n.strong && !p.strong || p.rtl != n.rtl || p.box.w < 0.35 * w || p.box.w < 0.95 * n.box.w { return false }
        let edge = n.rtl ? abs(p.box.r - n.box.r) : abs(p.box.l - n.box.l), gap = n.box.t - p.box.b
        if edge >= 0.8 * h || gap < -0.6 * h || gap > leading + 0.28 * h || n.box.h >= 1.4 * p.box.h { return false }
        return !p.text.lastMark.isIn(".:؟?!") && (n.rtl || n.text.firstMark.isLow)
    }

    /// سطر بحجم ما فوقه وثقله ومن حافته وملاصق له: بقيته («2. Nominate URL … &» ثم «Data Archive»)، لا عنوان جديد.
    private func rests(_ p: RLine, _ n: RLine) -> Bool {
        let q = p.box.h
        if p.strong != n.strong || p.rtl != n.rtl || abs(n.box.h - q) > 0.06 * q || p.text.lastMark.isIn(".:؟?!") { return false }
        let edge = n.rtl ? p.box.r - n.box.r : n.box.l - p.box.l, gap = n.box.t - p.box.b
        if gap < -0.4 * q || gap > 0.75 * q || edge < -0.5 * q || edge > 2.5 * q || n.box.w >= 1.1 * p.box.w { return false }
        return firstWord(n) != nil && !startsNumbered(firstWord(n))
    }

    private func wraps(_ p: RLine, _ n: RLine, _ h: CGFloat) -> Bool {
        let gap = n.box.t - p.box.b
        if !n.strong || !p.strong || abs(n.box.h - p.box.h) >= 0.2 * p.box.h || gap < -0.5 * h || gap > 0.8 * h || n.words.count > 12 { return false }
        let c = n.text.firstMark
        return (unclosed(p.text) || p.text.lastMark == "-" || c == "(" || c.isLow) && p.box.overX(n.box) > 0
    }

    /// بقية عنوان كبير التفّ على سطرين متباعدين قليلًا.
    private func rest(_ p: RLine, _ n: RLine) -> Bool {
        if abs(p.box.h - n.box.h) >= 0.06 * p.box.h || p.text.lastMark.isIn(".:?!؟") || p.words.count < 3 { return false }
        return n.box.t - p.box.b < (firstWord(n)?.text.head.isLow == true ? 0.9 : 0.75) * p.box.h
    }

    /// «messAge fRom»: حروف كبيرة صغيرة الحجم يحفظها الملف مختلطة، وهي عنوان.
    private static let caps = rx("[a-z][A-Z]")
    private static let section = rx("\\d{1,2}(\\.\\d{1,2}){1,3}\\.?")
    private static let word3 = rx("\\p{L}{3}")

    private func kindOf(_ ln: RLine, _ regions: [Region], _ h: CGFloat, _ w: CGFloat) -> RichKind {
        if ln.bullet { return .L }
        if ln.words.contains(where: { $0.formula && $0.text.contains(";") }) { return .P }
        let n = ln.words.count
        guard let f = firstWord(ln)?.text else { return .P }
        if n > 1 && (ListMark.isDot(f) || ListMark.isKept(f) || ListMark.stuck(f) || ln.rtl && ListMark.isMirror(f)) { return .L }
        if f.has(ListMark.glued) || n > 1 && f.has(ListMark.numbered) { return .L }
        let txt = ln.text
        if n > 12 || txt.tail.isIn(".،,؛;:") || txt.letters == 0 { return .P }
        // قطعة من معادلة لم تُقرأ كاملة
        if txt.uAny({ $0.isIn("(){}=,+≡←→↔⇒⇔≤≥") }) && !txt.has(RichAnalyzer.word3) { return .P }
        let q = ln.inkBox
        let hinted = regions.contains { r in
            (r.label == "paragraph_title" || r.label == "doc_title") && r.score >= 0.4 && r.box.inter(q) > 0.5 * q.area && r.box.h < 2.2 * ln.box.h
        }
        // حجم الخط من الحبر نفسه ومن المستطيل معًا: الأصغر منهما، كي لا يصير سطر فيه حرف طويل عنوانًا
        let ratio = ln.box.h / h, inked = q.h / inkH
        if ln.strong && ratio >= 1.1 && inked >= 1 { return .H }
        // جدول كبير بخط أصغر يخدع القياس: ما تكرّر بحجمه خمسة أسطر طويلة فأكثر كلام عادي
        // إلا العنوان المرقّم («4.3.2 تمويل رأس المال»)
        let section = n > 2 && f.matches(RichAnalyzer.section)
        if !hinted && !ln.strong {
            if !section && long.filter({ abs($0 - ln.box.h) < 0.05 * ln.box.h }).count >= 5 { return .P }
            // «has no solution, and the»: بقية جملة قطعتها معادلة عالية، في صفحة كلامها أسطر طويلة
            let c = txt.head
            if long.count >= 5 && (n >= 4 && c.isLatin && c.isLow && !txt.has(RichAnalyzer.caps) || txt.letters < 2) { return .P }
        }
        let lo = min(ratio, inked), hi = max(ratio, inked)
        if hinted && hi >= 0.92 { return .H }
        return ln.box.w < 0.62 * w && (lo >= 1.25 || hi >= 1.35 && lo >= 1.15) ? .H : .P
    }

    /// صفحة بتباعد مزدوج: فراغ واسع ثابت بين أسطر الفقرة نفسها. يعيد الأسطر التي تكمل ما فوقها.
    /// الفقرة الجديدة هنا تُعرف ببداية سطرها المزاحة أو بقِصر السطر الذي قبلها، لا بالفراغ.
    private func doubled(_ ls: [RLine], _ leading: CGFloat, _ h: CGFloat, _ w: CGFloat) -> Set<Int> {
        // موجب: b مزاح إلى الداخل
        func start(_ a: RLine, _ b: RLine) -> CGFloat { a.rtl ? a.box.r - b.box.r : b.box.l - a.box.l }
        func next(_ a: RLine, _ b: RLine) -> Bool {
            if a.rtl != b.rtl || a.words.count < 5 || a.strong != b.strong || a.entry || b.entry { return false }
            let gap = b.box.t - a.box.b, q = a.box.h
            if a.box.w <= 0.3 * w || abs(q - b.box.h) >= 0.2 * q || gap < leading + 0.28 * h || gap > 2.6 * q { return false }
            return a.box.overX(b.box) > 0.6 * min(a.box.w, b.box.w)
        }
        let pairs = ls.pairs.filter(next)
        if pairs.count < 5 { return [] }
        let gap = pairs.map { $0.1.box.t - $0.0.box.b }.middle
        let same = pairs.filter { abs($0.1.box.t - $0.0.box.b - gap) < 0.25 * h }
        if same.count < 5 || Double(same.count) < 0.7 * Double(pairs.count) { return [] }
        // جمل تكمل في السطر التالي، لا بنود كل منها سطر
        let runs = same.filter { a, b in !a.text.lastMark.isIn(".:؟?!؛") && (b.rtl || !b.text.firstMark.isUp) }.count
        if Double(runs) < 0.45 * Double(same.count) { return [] }
        let far = ls.filter { $0.rtl }.count > ls.count / 2 ? same.low { $0.0.box.l } : same.high { $0.0.box.r }
        return Set(same.filter { a, b in start(a, b) < 0.8 * h && abs((a.rtl ? a.box.l : a.box.r) - far) < 0.12 * w }.map { $0.1.id })
    }

    private func newParagraph(_ p: RLine, _ first: RLine, _ n: RLine, _ kind: RichKind, _ leading: CGFloat, _ h: CGFloat) -> Bool {
        if n.entry || p.entry { return true }
        let gap = n.box.t - p.box.b
        if gap < -h || gap > leading + 0.28 * h { return true } // عمود آخر أو فراغ
        if p.box.overX(n.box) < 0.1 * min(p.box.w, n.box.w) || abs(n.box.h - p.box.h) > 0.35 * h { return true }
        // بند قائمة: تكملته تبدأ من نفس حافة نصه
        if kind == .L { return n.rtl ? n.box.r > first.box.r + 0.8 * h : n.box.l < first.box.l - 0.8 * h }
        return false
    }

    // ---------- ترتيب القراءة ----------

    /// رأس الصفحة وتذييلها: سطر قصير في طرفها يفصله فراغ عن كل ما بعده، فلا يقطع كلام الأعمدة.
    private func margins(_ items: [Item], _ h: CGFloat, _ tall: CGFloat) -> ([Item], [Item], [Item]) {
        if items.count < 6 { return ([], items, []) }
        let y0 = items.low { $0.box.t }, y1 = items.high { $0.box.b }
        func edge(_ l: [Item], _ gap: CGFloat) -> Bool {
            !l.isEmpty && l.count <= 4 && gap > 1.5 * h && l.allSatisfy { $0.table < 0 && $0.box.h < 2.2 * h && ($0.line?.words.count ?? 99) <= 16 }
        }
        func isTop(_ i: Item) -> Bool { i.box.cy < y0 + 1.3 * h && i.box.cy < 0.1 * tall }
        func isFoot(_ i: Item) -> Bool { i.box.cy > y1 - 1.3 * h && i.box.cy > 0.9 * tall }
        let a = items.filter(isTop), z = items.filter(isFoot)
        let mid = items.filter { !isTop($0) && !isFoot($0) }
        if mid.count < 4 { return ([], items, []) }
        let top = a.allSatisfy { $0.box.h < 1.35 * h } && edge(a, mid.low { $0.box.t } - a.high { $0.box.b })
        let foot = edge(z, z.low { $0.box.t } - mid.high { $0.box.b })
        return (top ? a : [], items.filter { !(top && isTop($0)) && !(foot && isFoot($0)) }, foot ? z : [])
    }

    /// سطر قصير وحيد بجانب عمود متصل (تعليق صورة): يُقرأ بعد العمود، لا في وسط جملته.
    private func aside(_ items: [Item], _ rtl: Bool, _ h: CGFloat) -> Item? {
        if items.count < 6 { return nil }
        func lone(_ x: Item) -> Bool {
            guard let ln = x.line, !ln.words.isEmpty, ln.words.count <= 6, x.box.h < 1.6 * h, ln.text.letters > 0 else { return false }
            let b = x.box
            func beside(_ o: Item) -> Bool { o !== x && (rtl ? o.box.l > b.r + 2 * h : o.box.r < b.l - 2 * h) }
            // لا شيء تحته ولا فوقه قريبًا في جهته، والعمود بجانبه أسطر متلاحقة
            if items.contains(where: { $0 !== x && !beside($0) && abs($0.box.cy - b.cy) < 5 * h }) { return false }
            let near = items.filter { beside($0) && $0.line != nil && abs($0.box.cy - b.cy) < 3.2 * h }.sorted { $0.box.t < $1.box.t }
            if near.count < 3 { return false }
            let e = near.map { rtl ? $0.box.r : $0.box.l }
            if (e.max() ?? 0) - (e.min() ?? 0) >= 6 * h { return false }
            // «Answer: D» في سطر وحده مكانه بين السطرين
            if !near.contains(where: { $0.box.overY(b) > 0.3 * b.h }) { return false }
            if near[0].box.cy >= b.cy - 0.5 * h || near[near.count - 1].box.cy <= b.cy + 0.5 * h { return false }
            func close(_ p: Item, _ q: Item) -> Bool { let g = q.box.t - p.box.b; return g >= -0.5 * h && g <= 1.1 * h }
            return near.pairs.allSatisfy(close) && near.filter { ($0.line?.words.count ?? 0) >= 2 }.count >= 3
        }
        let alone = items.filter(lone)
        return alone.count == 1 ? alone[0] : nil
    }

    /// يفصل الأعمدة أينما وُجد فراغ رأسي بين مجموعتين، والعنوان العريض فوقها يبقى قبلها.
    private func order(_ items: [Item], _ rtl: Bool, _ h: CGFloat, _ w: CGFloat, _ depth: Int) -> [Item] {
        if items.count < 2 || depth > 8 { return items }
        if let a = aside(items, rtl, h) { return order(items.filter { $0 !== a }, rtl, h, w, depth + 1) + [a] }
        // شرائح أفقية لا يقطع حدودها أي عنصر
        var strips: [[Item]] = []
        var bottom: CGFloat = -1
        for i in items.sorted(by: { $0.box.t < $1.box.t }) {
            if strips.isEmpty || i.box.t >= bottom - 0.25 * h { strips.append([i]) } else { strips[strips.count - 1].append(i) }
            bottom = max(bottom, i.box.b)
        }
        // خط مرسوم بعرض العمودين يفصل ما فوقه عما تحته
        func ruled(_ a: [Item], _ b: [Item]) -> Bool {
            let u = Bx.of((a + b).map { $0.box })
            let x = a.high { $0.box.r } - 2 * h, y = b.low { $0.box.l } + 2 * h
            return rules.contains { $0.cy > u.t + 0.5 * h && $0.cy < u.b - 0.5 * h && $0.l < x && $0.r > y }
        }
        var out: [Item] = []
        var i = 0
        next: while i < strips.count {
            for j in stride(from: strips.count - 1, through: i, by: -1) {
                guard let (a, b) = split(strips[i...j].flatMap { $0 }, h, w), !ruled(a, b) else { continue }
                out += order(rtl ? b : a, rtl, h, w, depth + 1)
                out += order(rtl ? a : b, rtl, h, w, depth + 1)
                i = j + 1
                continue next
            }
            // «الاسم = كسر» أو كلام بجانب جدول: جهة فيها عنصر واحد، فتُقرأ كل جهة من أعلاها
            let s = strips[i].sorted { $0.box.l < $1.box.l }
            i += 1
            var cut = 0
            var gap = 0.5 * h
            if s.count >= 3 {
                var right = s[0].box.r
                for k in 1..<s.count {
                    if s[k].box.l - right > gap { gap = s[k].box.l - right; cut = k }
                    right = max(right, s[k].box.r)
                }
            }
            if cut == 0 { out += rows(s, rtl); continue }
            let a = Array(s[..<cut]), b = Array(s[cut...])
            for g in rtl ? [b, a] : [a, b] { out += order(g, rtl, h, w, depth + 1) }
        }
        return out
    }

    /// أسطر متقاربة تتداخل مربعاتها قليلًا تبقى من أعلى إلى أسفل، وما في السطر الواحد باتجاه القراءة.
    private func rows(_ items: [Item], _ rtl: Bool) -> [Item] {
        var out: [[Item]] = []
        for i in items.sorted(by: { $0.box.cy < $1.box.cy }) {
            if let a = out.last?.first?.box, a.overY(i.box) > 0.5 * min(a.h, i.box.h) { out[out.count - 1].append(i) } else { out.append([i]) }
        }
        return out.flatMap { l in l.sorted { rtl ? $0.box.r > $1.box.r : $0.box.l < $1.box.l } }
    }

    /// أوسع فراغ رأسي يقسم العناصر إلى عمودين حقيقيين (سطران فأكثر في كل جهة، متقابلان رأسيًا).
    private func split(_ items: [Item], _ h: CGFloat, _ w: CGFloat) -> ([Item], [Item])? {
        if items.count < 4 { return nil }
        let s = items.sorted { $0.box.l < $1.box.l }
        var right = s[0].box.r
        var best = -1
        var most = 0.7 * h
        for i in 1..<s.count {
            let gap = s[i].box.l - right
            if gap > most && i >= 2 && s.count - i >= 2 { most = gap; best = i }
            right = max(right, s[i].box.r)
        }
        if best < 0 { return nil }
        let a = Array(s[..<best]), b = Array(s[best...])
        let ba = Bx.of(a.map { $0.box }), bb = Bx.of(b.map { $0.box })
        return ba.overY(bb) < 0.4 * min(ba.h, bb.h) || min(ba.w, bb.w) < 0.12 * w ? nil : (a, b)
    }
}
