import Foundation

// الجداول: بخطوط مرسومة، أو بنموذج SLANet، أو بمواضع الكلمات وحدها.

/// شبكة مرسومة: حدود الأعمدة والصفوف، ولكل خانة رقم الخانة التي دُمجت فيها.
private struct Grid {
    var box: Bx
    var xs: [CGFloat], ys: [CGFloat]
    var cell: [[Int]]
}

private struct Spot: Hashable { var row: Int; var col: Int }

private extension RichWord {
    var spot: Spot { Spot(row: row, col: col) }
    func at(_ r: Int, _ c: Int) -> RichWord { var o = self; o.row = r; o.col = c; return o }
    func on(_ i: Int) -> RichWord { var o = self; o.line = i; return o }
}

private func cells(_ ws: [RichWord]) -> Int { Set(ws.map { $0.spot }).count }
private func lastRow(_ ws: [RichWord]) -> Int { ws.map { $0.row }.max() ?? 0 }
private func lastCol(_ ws: [RichWord]) -> Int { ws.map { $0.col }.max() ?? 0 }

extension RichAnalyzer {
    func findTables(_ clean: Pix, _ ink: Pix, _ lines: [RLine], _ regions: [Region], _ h: CGFloat, _ w: CGFloat) throws -> [Grid2] {
        var tables: [Grid2] = []
        func common(_ b: Bx) -> [Int] { tables.indices.filter { tables[$0].box.inter(b) > 0.3 * min(b.area, tables[$0].box.area) } }
        func swap(_ old: [Int], _ new: Grid2) {
            tables = tables.indices.filter { !old.contains($0) }.map { tables[$0] } + [new]
        }
        // بالخطوط الداكنة وحدها ثم مع الحدود الفاتحة؛ يُعتمد ما يفصل خلايا أكثر
        for g in ruled(ink, nil, h) + ruled(ink, clean, h) {
            guard let a = assign(g, lines) else { continue }
            let t = sound(a, g.box, lines, h)
            let same = common(g.box)
            if !same.isEmpty && same.reduce(0, { $0 + cells(tables[$1].words) }) >= cells(t) { continue }
            swap(same, (g.box, t))
        }
        // المرسوم مربع داخلي من جدول أكبر (جدول 2×2 في الإحصاء الطبي): يُعتمد الأكبر إن وُجدت فيه خلايا أكثر
        if !tables.isEmpty {
            for b in lineWork(ink, h) {
                let has = tables.indices.filter { tables[$0].box.inter(b) > 0.9 * tables[$0].box.area }
                let sum = has.reduce(CGFloat(0)) { $0 + tables[$1].box.area }
                // لا إطار الصفحة نفسها
                if has.isEmpty || sum > 0.6 * b.area || sum < 0.12 * b.area || b.area > 0.45 * w * CGFloat(ink.h) { continue }
                guard let t = try plainTable(clean, b, lines, h) else { continue }
                let old = has.reduce(0) { $0 + cells(tables[$1].words) }
                if Double(cells(t)) < 1.8 * Double(old) { continue }
                swap(has, (b, t))
            }
        }
        for r in regions where r.label == "table" && r.score >= 0.45 {
            if !common(r.box).isEmpty || lines.contains(where: { $0.words.contains { $0.formula && r.box.has($0) } }) { continue }
            if let t = try plainTable(clean, r.box, lines, h) { tables.append((r.box, t)) }
        }
        return tables + numericTables(lines, tables.map { $0.box }, h)
    }

    /// نسبة المغطى من طول (أو ارتفاع) جزء من قناع الخطوط لا تقل عن part.
    private func filled(_ m: Pix, _ r: PxRect, _ x1: CGFloat, _ y1: CGFloat, _ x2: CGFloat, _ y2: CGFloat, _ horizontal: Bool, _ part: Double) -> Bool {
        let a = max(0, min(Int(x1), r.w - 1)), b = max(0, min(Int(y1), r.h - 1))
        let c = max(a + 1, min(r.w, Int(x2))), d = max(b + 1, min(r.h, Int(y2)))
        var n = 0
        if horizontal {
            for x in a..<c where (b..<d).contains(where: { m.p[(r.y + $0) * m.w + r.x + x] != 0 }) { n += 1 }
            return Double(n) >= part * Double(c - a)
        }
        for y in b..<d where (a..<c).contains(where: { m.p[(r.y + y) * m.w + r.x + $0] != 0 }) { n += 1 }
        return Double(n) >= part * Double(d - b)
    }

    /// جداول بخطوط مرسومة: الصفوف والأعمدة من الخطوط نفسها، مع الخلايا المدموجة.
    private func ruled(_ ink: Pix, _ color: Pix?, _ h: CGFloat) -> [Grid] {
        var hz = ink.open(Int(max(25, h * 1.6)), 1), vt = ink.open(1, Int(max(25, h * 1.2)))
        // حدود فاتحة أو مجرد تغيّر في لون الخلفية بين الخلايا
        if let c = color {
            faintLines(c, hz, true, Int(max(40, h * 2.5)))
            faintLines(c, vt, false, Int(max(30, h * 1.4)))
        }
        hz = hz.dilate(5, 5)
        vt = vt.dilate(5, 5)
        let all = hz.copy()
        all.or(vt)
        let lab = all.parts()
        var out: [Grid] = []
        for i in lab.ids {
            let r = lab.all[i].rect
            if CGFloat(r.w) < 5 * h || CGFloat(r.h) < 2 * h { continue }
            let ys = peaks(hz.rowSums(r), r.w, h), xs = peaks(vt.colSums(r), r.h, h)
            if ys.count < 3 || xs.count < 3 { continue }
            let rows = ys.count - 1, cols = xs.count - 1
            // خلايا مدموجة: لا خط بينها
            var id = Array(0..<(rows * cols))
            func root(_ a: Int) -> Int {
                var q = a
                while id[q] != q { q = id[q] }
                return q
            }
            for a in 0..<rows { for b in 0..<cols {
                if b + 1 < cols && !filled(vt, r, xs[b + 1] - 6, ys[a] + 5, xs[b + 1] + 7, ys[a + 1] - 5, false, 0.5) {
                    let v = root(a * cols + b)
                    id[root(a * cols + b + 1)] = v
                }
                if a + 1 < rows && !filled(hz, r, xs[b] + 5, ys[a + 1] - 6, xs[b + 1] - 5, ys[a + 1] + 7, true, 0.5) {
                    let v = root(a * cols + b)
                    id[root((a + 1) * cols + b)] = v
                }
            } }
            // مخطط من مربعات وأسهم ليس جدولًا: أغلب خلاياه يجب أن تبقى منفصلة وحدوده كاملة
            let roots = Set((0..<(rows * cols)).map(root)).count
            if Double(roots) < 0.5 * Double(rows * cols) || roots < 3 { continue }
            // عمودان لكل منهما فواصله الخاصة: صفحة بعمودين لا جدول
            if cols == 2 {
                func same(_ k: Int, _ c: Int) -> Bool { root(k * 2 + c) == root(k * 2 + 2 + c) }
                let left = (0..<(rows - 1)).filter { !same($0, 0) && same($0, 1) }.count
                let right = (0..<(rows - 1)).filter { same($0, 0) && !same($0, 1) }.count
                if left > 0 && right > 0 && Double(left + right) > 0.5 * Double(rows - 1) { continue }
            }
            let W = CGFloat(r.w), H = CGFloat(r.h)
            let flat = [ys[0], ys[rows]].filter { filled(hz, r, 0, $0 - 6, W, $0 + 7, true, 0.8) }.count
            let tall = [xs[0], xs[cols]].filter { filled(vt, r, $0 - 6, 0, $0 + 7, H, false, 0.8) }.count
            if flat + tall < 2 { continue }
            let x = CGFloat(r.x), y = CGFloat(r.y)
            let box = Bx(x + xs[0], y + ys[0], x + xs[cols], y + ys[rows])
            let cell = (0..<rows).map { a in (0..<cols).map { root(a * cols + $0) } }
            out.append(Grid(box: box, xs: xs.map { $0 + x }, ys: ys.map { $0 + y }, cell: cell))
        }
        return out
    }

    private func faintLines(_ c: Pix, _ into: Pix, _ horizontal: Bool, _ len: Int) {
        let d = 2, w = c.w, h = c.h
        // الفرق بين كل نقطة والتي بعدها بنقطتين، موضوعًا على التي بينهما
        let step = horizontal ? d * w : d, mid = horizontal ? w : 1
        let m = Pix(w, h, 1)
        for y in 0..<(horizontal ? h - d : h) { for x in 0..<(horizontal ? w : w - d) {
            let i = y * w + x
            var v = 0
            for k in 0..<c.c { v = max(v, abs(Int(c.p[i * c.c + k]) - Int(c.p[(i + step) * c.c + k]))) }
            if v > 7 { m.p[i + mid] = 255 }
        } }
        into.or(horizontal ? m.open(len, 1) : m.open(1, len))
    }

    /// مواضع الخطوط: صفوف (أو أعمدة) فيها حبر على ثلث الطول على الأقل.
    private func peaks(_ v: [Int], _ full: Int, _ h: CGFloat) -> [CGFloat] {
        var out: [CGFloat] = []
        var s = -1
        // المجاميع بقيمة 255 لكل نقطة
        for i in 0...v.count {
            let on = i < v.count && Double(v[i] / 255) >= 0.33 * Double(full)
            if on && s < 0 { s = i }
            if !on && s >= 0 {
                let p = CGFloat(s + i - 1) / 2
                if out.isEmpty || p - out[out.count - 1] > 0.6 * h { out.append(p) }
                s = -1
            }
        }
        return out
    }

    private func assign(_ g: Grid, _ lines: [RLine]) -> [RichWord]? {
        let cols = g.xs.count - 1, last = g.ys.count - 2
        var raw: [RichWord] = []
        let wide = g.box.grow(2)
        for (li, ln) in lines.enumerated() { for q in ln.words where wide.has(q) {
            let c = (0..<cols).first { q.cx < g.xs[$0 + 1] } ?? (cols - 1)
            let r = (0...last).first { q.cy < g.ys[$0 + 1] } ?? last
            raw.append(q.on(li).at(r, c))
        } }
        /// خط العمود c يشق الكلمة، وليس بين جزأي خانة واحدة.
        func cut(_ q: RichWord, _ c: Int) -> Bool {
            let m = 0.2 * q.w
            return g.xs[c] > q.l + m && g.xs[c] < q.r - m && g.cell[q.row][c - 1] != g.cell[q.row][c]
        }
        // «حدود» تشق الكلمات نفسها: سيقان حروف في مربع ملوّن لا جدول
        let words = raw.indices.filter { raw[$0].text.alnum >= 3 }
        let split = words.filter { i in (1..<cols).contains { cut(raw[i], $0) } }.count
        if split >= 2 && Double(split) > 0.3 * Double(words.count) { return nil }
        // «السنة» فوق «1 | 2» والخط بينهما لا يفصلها: رأس يمتد فوق عمودين، وما تحته صف وحده
        var under = Set<Int>()
        var over: [Int: Int] = [:]
        for i in words { for c in 1..<cols where cut(raw[i], c) {
            let q = raw[i]
            let near = raw.indices.filter { raw[$0].row == q.row && (raw[$0].col == c || raw[$0].col == c - 1) }
            let pair = near.filter { raw[$0].t > q.cy }
            if Set(pair.map { raw[$0].col }).count != 2 { continue }
            if near.contains(where: { $0 != i && !pair.contains($0) && abs(raw[$0].cy - q.cy) > 0.5 * q.h }) { continue }
            under.formUnion(pair)
            over[i] = c - 1
        } }
        // خلايا بدت مدموجة لأن حدودها بلون خلفيتها، وفي كل منها رقم وحده: ليست مدموجة
        var loose = Set<Int>()
        for (top, ws) in raw.grouped({ g.cell[$0.row][$0.col] }) {
            let base = g.cell.reduce(0) { n, r in n + r.filter { $0 == top }.count }
            if base >= 3 && ws.allSatisfy({ ListMark.isNumber($0.text) }) && ws.count == cells(ws) && Double(ws.count) >= 0.8 * Double(base) { loose.insert(top) }
        }
        // شريط رفيع بلا كلام عند حافة الصف (حد سميك) ليس صفًا تبدأ منه خلية دون جارتها
        let used = Set(raw.map { $0.row }).sorted()
        return finishTable(raw.indices.map { i in
            let q = raw[i]
            let t = g.cell[q.row][q.col]
            let row = used.first { $0 >= t / cols } ?? t / cols
            if under.contains(i) { return q.at(2 * q.row + 1, q.col) }
            if let c = over[i] { return q.at(2 * row, c) }
            return loose.contains(t) ? q.at(2 * q.row, q.col) : q.at(2 * row, t % cols)
        })
    }

    /// حدود كل مجموعة خطوط متصلة (أفقية ورأسية).
    private func lineWork(_ ink: Pix, _ h: CGFloat) -> [Bx] {
        let a = ink.open(Int(4 * h), 1)
        a.or(ink.open(1, Int(1.6 * h)))
        let lab = a.dilate(5, 5).parts()
        return lab.ids.map { Bx(lab.all[$0]) }.filter { $0.w > 12 * h && $0.h > 4 * h }
    }

    private static func whole(_ s: String) -> Int? {
        var n = 0
        if s.isEmpty || s.len > 9 { return nil }
        for u in s.unicodeScalars {
            guard RichText.isDigit(u), let v = u.properties.numericValue else { return nil }
            n = n * 10 + Int(v)
        }
        return n
    }

    /// جدول بلا خطوط ولم يُكشف: أسماء مصطفة، وأمام كل اسم رقم أو أكثر في أعمدة مصطفة.
    private func numericTables(_ lines: [RLine], _ taken: [Bx], _ h: CGFloat) -> [Grid2] {
        typealias Row = (name: RLine, num: RLine)
        let free = lines.filter { l in !taken.contains { $0.has(l.box.cx, l.box.cy) } }
        let nums = free.filter { l in l.words.count <= 2 && l.words.allSatisfy { ListMark.isNumber($0.text) } }.sorted { $0.box.cy < $1.box.cy }
        var left = nums.filter { $0.words.contains { $0.text.hasDigit } }
        var cols: [[Row]] = []
        func named(_ n: RLine) -> Row? {
            func fits(_ l: RLine) -> Bool {
                if abs(l.box.cy - n.box.cy) >= 0.5 * h || !l.words.contains(where: { $0.text.letters >= 2 }) { return false }
                return l.rtl ? l.box.l > n.box.r : l.box.r < n.box.l
            }
            func gap(_ l: RLine) -> CGFloat { max(n.box.l - l.box.r, l.box.l - n.box.r) }
            return free.filter(fits).min { gap($0) < gap($1) }.map { ($0, n) }
        }
        while !left.isEmpty {
            var c = [left.removeFirst()]
            for n in nums {
                let p = c[c.count - 1]
                if n === p { continue }
                let down = n.box.cy - p.box.cy
                if (abs(n.box.r - p.box.r) < 0.4 * h || abs(n.box.cx - p.box.cx) < 0.3 * h) && down >= 0.8 * h && down <= 5 * h { c.append(n) }
            }
            left.removeAll { l in c.contains { $0 === l } }
            if c.count < 4 { continue }
            let rows = c.compactMap(named)
            if Double(rows.count) < 0.8 * Double(c.count) || rows.count < 4 || rows.contains(where: { $0.name.words.count > 9 }) { continue }
            let edges = rows.map { $0.name.rtl ? -$0.name.box.r : $0.name.box.l }
            let aligned = edges.map { e in edges.filter { abs($0 - e) < 0.6 * h }.count }.max() ?? 0
            if Double(aligned) < 0.6 * Double(rows.count) { continue }
            // فهرس المحتويات: أرقام صفحات تتزايد
            let v = rows.compactMap { RichAnalyzer.whole($0.num.words[0].text) }
            if v.count == rows.count && v.pairs.allSatisfy({ $0.1 >= $0.0 }) { continue }
            cols.append(rows)
        }
        var out: [Grid2] = []
        while !cols.isEmpty {
            let names = Set(cols[0].map { ObjectIdentifier($0.name) })
            func shares(_ c: [Row]) -> Bool { Double(c.filter { names.contains(ObjectIdentifier($0.name)) }.count) >= 0.5 * Double(c.count) }
            let same = cols.filter(shares)
            cols.removeAll(where: shares)
            var box = Bx.of(same.flatMap { c in c.flatMap { [$0.name.box, $0.num.box] } })
            // عناوين الأعمدة فوقه
            let most = same.max { $0.count < $1.count } ?? []
            let pitch = most.map { $0.num.box.cy }.sorted().pairs.map { $0.1 - $0.0 }.middle
            for _ in 0..<2 {
                let b = box
                let head = free.filter { l in
                    let q = l.box
                    return q.b <= b.t + 0.3 * h && b.t - q.b < max(1.8 * h, pitch) && q.l > b.l - 0.6 * h && q.r < b.r + 0.8 * h && l.words.count <= 6
                }
                func above(_ l: RLine) -> Bool {
                    same.contains { c in
                        let q = c[0].num.box
                        return abs(q.r - l.box.r) < 0.6 * h || abs(q.cx - l.box.cx) < 0.6 * h
                    }
                }
                let aligned = head.filter(above)
                if aligned.isEmpty { break }
                box = Bx(min(b.l, head.low { $0.box.l }), aligned.low { $0.box.t }, max(b.r, aligned.high { $0.box.r }), b.b)
            }
            if taken.contains(where: { $0.inter(box) > 0 }) || out.contains(where: { $0.box.inter(box) > 0 }) { continue }
            let wide = box.grow(1)
            let inside = free.indices.filter { wide.has(free[$0].box.cx, free[$0].box.cy) }
            // سطر يخرج عن حدوده: فقرة لا جدول
            if inside.contains(where: { free[$0].words.count > 12 || free[$0].box.l < box.l - h || free[$0].box.r > box.r + h }) { continue }
            if free.contains(where: { !box.has($0.box.cx, $0.box.cy) && $0.box.inter(box) > 0.3 * $0.box.area }) { continue }
            let ws = inside.flatMap { i in free[i].words.map { $0.on(i) } }
            if ws.contains(where: { $0.formula }) { continue }
            guard let t = byPosition(ws, h) else { continue }
            let nr = lastRow(t) + 1, nc = lastCol(t) + 1
            if nc > same.count + 3 || Double(cells(t)) < 0.6 * Double(nr * nc) { continue }
            out.append((box, t))
        }
        return out
    }

    /// يرتب الأعمدة باتجاه القراءة، ويحذف الصفوف والأعمدة الفارغة. nil = ليس جدولًا فعلًا.
    private func finishTable(_ ws: [RichWord]) -> [RichWord]? {
        if ws.isEmpty { return nil }
        let rtl = RichText.isRtl(ws)
        let rows = Set(ws.map { $0.row }).sorted()
        var cols = Set(ws.map { $0.col }).sorted()
        if rtl { cols.reverse() }
        if rows.count < 2 || cols.count < 2 { return nil }
        if rows.count == 2 && Double(cells(ws)) < 1.3 * Double(cols.count) { return nil }
        // خيارات أسئلة متتالية داخل خلية: صفحة أسئلة لا جدول
        let options = ws.grouped { $0.spot }.filter { c in
            c.items.grouped { $0.line }.filter { l in l.items.min { $0.l < $1.l }?.text.has(ListMark.option) == true }.count >= 3
        }.count
        if options >= 2 { return nil }
        // نقاط تعداد في خانة ونصها في التي بجانبها: قائمة لا جدول
        let apart = ws.grouped { $0.line }.filter { l in
            let s = RichText.lineOrder(l.items, RichText.isRtl(l.items))
            return s.count >= 2 && ListMark.isDot(s[0].text) && !s[0].text.head.isIn("-–") && s[0].col != s[1].col
        }.count
        if apart >= 3 { return nil }
        // أسطر الخلية كما تُرى: النقطة أو العلامة التي في السطر نفسه تسبق نصه
        var n = 0
        var out: [RichWord] = []
        func onLine(_ l: [RichWord], _ q: RichWord) -> Bool {
            let b = Bx.of(l), qb = Bx(q)
            if b.overY(qb) <= 0.5 * min(b.h, q.h) { return false }
            return !l.contains { min($0.r, q.r) - max($0.l, q.l) > 0.3 * min($0.w, q.w) }
        }
        for c in ws.grouped({ $0.spot }) {
            var seen: [[RichWord]] = []
            for q in c.items.sorted(by: { $0.cy < $1.cy }) {
                if let l = seen.last, onLine(l, q) { seen[seen.count - 1].append(q) } else { seen.append([q]) }
            }
            let r = rows.firstIndex(of: c.key.row) ?? 0, k = cols.firstIndex(of: c.key.col) ?? 0
            for l in seen {
                out += l.map { $0.on(n).at(r, k) }
                n += 1
            }
        }
        return out
    }

    private func inside(_ box: Bx, _ lines: [RLine]) -> [RichWord] {
        lines.indices.flatMap { i in lines[i].words.filter { box.has($0) }.map { $0.on(i) } }
    }

    /// جدول بلا خطوط: نموذج SLANet، ويُراجع بمواضع الكلمات؛ إن اختلفا في عدد الأعمدة تُعتمد المواضع.
    private func plainTable(_ bgr: Pix, _ box: Bx, _ lines: [RLine], _ h: CGFloat) throws -> [RichWord]? {
        let g = box.grow(h * 0.2)
        let ws = inside(g, lines)
        if ws.count < 4 { return nil }
        let geo = byPosition(ws, h)
        let net = byCells(ws, try nets.table(bgr, g))
        var pick = geo ?? net
        if let n = net, lastCol(n) == geo.map(lastCol) ?? 0 {
            // اتفقا في الشكل وضمّ النموذج خانتين في واحدة: المواضع أدق
            let finer = geo.map { lastRow($0) == lastRow(n) && cells($0) > cells(n) } ?? false
            if !finer { pick = n }
        }
        guard let picked = pick else { return nil }
        let out = RichAnalyzer.joined(picked, h)
        // سطران متفرقا الكلمات ليسا جدولًا
        if prose(out) || twoColumns(out) { return nil }
        let rows = lastRow(out) + 1
        return rows <= 3 && Double(cells(out)) < 0.67 * Double(rows * (lastCol(out) + 1)) ? nil : out
    }

    /// «Dose    Half life» وقد وقع حد العمود بين Half و life: الكلمة الملتصقة بخانة وتبعد عن بقية خانتها تنضم إلى جارتها.
    static func joined(_ t: [RichWord], _ h: CGFloat) -> [RichWord] {
        var out = t
        for g in t.indices.grouped({ t[$0].row }) {
            let row = g.items.sorted { t[$0].l < t[$1].l }
            // side = 1: الملتصقة بما بعدها وتبعد عما قبلها، و-1 بالعكس
            for side in [1, -1] {
                let o = side == 1 ? row : row.reversed()
                func level(_ a: Int, _ b: Int) -> Bool { abs(t[a].cy - t[b].cy) < 0.4 * h }
                func gap(_ a: Int, _ b: Int) -> CGFloat { side == 1 ? t[b].l - t[a].r : t[a].l - t[b].r }
                for k in o.indices.dropFirst() where level(o[k - 1], o[k]) && gap(o[k - 1], o[k]) < 0.5 * h && out[o[k - 1]].spot != out[o[k]].spot {
                    let spot = out[o[k - 1]].spot
                    var from = k - 1
                    while from > 0 && out[o[from - 1]].spot == spot && level(o[from - 1], o[from]) && gap(o[from - 1], o[from]) < 0.5 * h { from -= 1 }
                    guard from > 0, out[o[from - 1]].spot == spot, level(o[from - 1], o[from]), gap(o[from - 1], o[from]) > 1.5 * h else { continue }
                    for i in o[from..<k] { out[i] = out[i].at(out[o[k]].row, out[o[k]].col).on(out[o[k]].line) }
                }
            }
        }
        return out
    }

    /// حدود مرسومة ناقصة (صفوف ملوّنة بلا خطوط): الرقم البعيد دخل خلية الاسم، أو صفان في صف. تُصحح بمواضع الكلمات.
    private func sound(_ t: [RichWord], _ box: Bx, _ lines: [RLine], _ h: CGFloat) -> [RichWord] {
        func far(_ l: [RichWord]) -> Bool { l.sorted { $0.l < $1.l }.pairs.contains { p, q in q.l - p.r > 2.5 * h && q.text.hasDigit } }
        func torn(_ ws: [RichWord]) -> Int {
            ws.grouped { $0.spot }.filter { c in c.items.grouped { $0.line }.contains { far($0.items) } }.count
        }
        if torn(t) >= 2, let geo = byPosition(inside(box, lines), h), torn(geo) == 0, lastRow(geo) >= 2 { return geo }
        // صفان كاملان في صف واحد، وبقية الجدول سطر في كل صف
        let rows = t.grouped { $0.row }
        let cols = lastCol(t) + 1
        func levels(_ ws: [RichWord]) -> [CGFloat] {
            var out: [CGFloat] = []
            for y in ws.map({ $0.cy }).sorted() where out.isEmpty || y - out[out.count - 1] > 0.6 * h { out.append(y) }
            return out
        }
        if cols < 3 || rows.count < 3 { return t }
        func double(_ ws: [RichWord]) -> Bool {
            let y = levels(ws)
            if y.count != 2 { return false }
            return (0..<cols).allSatisfy { c in
                let v = levels(ws.filter { $0.col == c })
                return v.count == 2 && abs(v[0] - y[0]) < 0.4 * h && abs(v[1] - y[1]) < 0.4 * h
            }
        }
        let twice = rows.filter { double($0.items) }
        guard twice.count == 1, let two = twice.first, !rows.contains(where: { $0.key != two.key && levels($0.items).count > 1 }) else { return t }
        let y = levels(two.items)
        let mid = (y[0] + y[1]) / 2
        return t.map { $0.row > two.key || $0.row == two.key && $0.cy > mid ? $0.at($0.row + 1, $0.col) : $0 }
    }

    /// فقرة شُدّت كلماتها إلى الحافتين: في كل خانة كلمة من جملة، وخانات كثيرة فارغة.
    private func prose(_ t: [RichWord]) -> Bool {
        let rows = lastRow(t) + 1, cols = lastCol(t) + 1
        let cs = t.grouped { $0.spot }
        let few = cols < 5
        if rows < 3 || cols < 3 || Double(cs.count) > (few ? 0.5 : 0.65) * Double(rows * cols) { return false }
        let low = t.filter { $0.text.head.isLow }.count, nums = t.filter { $0.text.hasDigit }.count
        let small = cs.filter { $0.items.count <= (few ? 2 : 1) }.count
        let n = Double(t.count)
        return Double(small) > 0.8 * Double(cs.count) && Double(low) > 0.3 * n && Double(nums) < 0.15 * n
    }

    /// عمودا نص متجاوران (كود أو أسئلة): أسطر كل عمود تملؤه، وأسطر العمودين لا تتقابل.
    private func twoColumns(_ t: [RichWord]) -> Bool {
        let rows = t.grouped { $0.row }
        if lastCol(t) != 1 || rows.count < 15 { return false }
        let both = rows.filter { Set($0.items.map { $0.col }).count == 2 }.count
        if Double(both) > 0.85 * Double(rows.count) { return false }
        let l = t.low { $0.l }, r = t.high { $0.r }
        let cols = t.grouped { $0.col }.map { $0.items }
        let right = cols.map { c in c.low { $0.l } }.max() ?? l
        let at = (right - l) / (r - l)
        if at < 0.4 || at > 0.6 { return false }
        return cols.allSatisfy { c in
            let long = c.grouped { $0.row }.filter { g in g.items.high { $0.r } - g.items.low { $0.l } > 0.3 * (r - l) }.count
            return Double(long) >= 0.25 * Double(rows.count)
        }
    }

    private func byCells(_ ws: [RichWord], _ cs: [RichNets.TCell]) -> [RichWord]? {
        if cs.count < 4 { return nil }
        var lost = 0
        let out = ws.map { q -> RichWord in
            let b = Bx(q)
            var best = cs.max { $0.box.inter(b) < $1.box.inter(b) } ?? cs[0]
            if best.box.inter(b) <= 0.2 * b.area {
                lost += 1
                best = cs.min { $0.box.dist(q.cx, q.cy) < $1.box.dist(q.cx, q.cy) } ?? best
            }
            return q.at(best.row, best.col)
        }
        if Double(lost) > 0.2 * Double(ws.count) { return nil }
        // سطر قراءة واحد لا يتوزع على صفين
        return finishTable(out.grouped { $0.line }.flatMap { g -> [RichWord] in
            let r = g.items.grouped { $0.row }.max { $0.items.count < $1.items.count }?.key ?? 0
            return g.items.map { $0.at(r, $0.col) }
        })
    }

    private func byPosition(_ ws: [RichWord], _ h: CGFloat) -> [RichWord]? {
        if ws.isEmpty { return nil }
        // أعمدة: فراغات رأسية لا تقطعها كلمة في أغلب الصفوف
        var rows: [[RichWord]] = []
        for q in ws.sorted(by: { $0.cy < $1.cy }) {
            if let r = rows.last, abs(q.cy - r.reduce(CGFloat(0)) { $0 + $1.cy } / CGFloat(r.count)) < 0.5 * h { rows[rows.count - 1].append(q) }
            else { rows.append([q]) }
        }
        let l = Int(ws.low { $0.l }), r = Int(ws.high { $0.r })
        var hit = [Int](repeating: 0, count: r - l + 1)
        for row in rows {
            var seen = [Bool](repeating: false, count: hit.count)
            for q in row where Int(q.r) >= Int(q.l) { for x in Int(q.l)...Int(q.r) { seen[min(max(x - l, 0), hit.count - 1)] = true } }
            for x in hit.indices where seen[x] { hit[x] += 1 }
        }
        let limit = CGFloat(rows.count) * 0.15
        var cuts: [CGFloat] = []
        var s = -1
        for x in hit.indices {
            let free = CGFloat(hit[x]) <= limit
            if free && s < 0 { s = x }
            if !free && s >= 0 {
                if CGFloat(x - s) > 0.7 * h { cuts.append(CGFloat(l) + CGFloat(s + x) / 2) }
                s = -1
            }
        }
        if cuts.isEmpty || rows.count < 2 { return nil }
        var out: [RichWord] = []
        var ri = -1
        var bottom: CGFloat = 0
        let lead = RichText.isRtl(ws) ? cuts.count : 0
        let usual = rows.pairs.map { a, b in b.low { $0.t } - a.high { $0.b } }.middle
        var wide = false
        for row in rows {
            let cols = row.map { q in cuts.filter { q.cx > $0 }.count }
            let gap = row.low { $0.t } - bottom
            // «Icebreaker Oden» سطر ثانٍ لاسم الصف نفسه: أقرب إلى ما فوقه من بعد الصفوف المعتاد
            let more = wide && cols.allSatisfy { $0 == lead } && gap < 0.65 * usual
            wide = Set(cols).count > 1
            // صف بلا خلية أولى وقريب مما قبله: تكملة لخلية متعددة الأسطر
            if !more && (ri < 0 || cols.contains(lead) || gap > 0.6 * h) { ri += 1 }
            for (i, q) in row.enumerated() { out.append(q.at(ri, cols[i])) }
            bottom = row.high { $0.b }
        }
        return finishTable(out)
    }
}
