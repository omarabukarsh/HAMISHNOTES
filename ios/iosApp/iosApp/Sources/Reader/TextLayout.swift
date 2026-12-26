import Foundation

// نقل مباشر لـ TextLayout.kt و MarkMerge.kt من تطبيق أندرويد: التقاط النص تحت الهايلايتر،
// فهم العناوين والجداول والفقرات، ودمج التمييز المكرر أو الملاصق. كل الإحداثيات نسبية لعرض الصفحة.

/// كلمة على الصفحة (من نص PDF أو من القراءة الضوئية).
struct OcrWord: Codable, Equatable {
    var text: String
    var l: CGFloat, t: CGFloat, r: CGFloat, b: CGFloat
    var line: Int
    /// من خط اليد: الفراغات بين كلماته أوسع من المطبوع.
    var hand = false

    init(text: String, l: CGFloat, t: CGFloat, r: CGFloat, b: CGFloat, line: Int, hand: Bool = false) {
        self.text = text; self.l = l; self.t = t; self.r = r; self.b = b; self.line = line; self.hand = hand
    }

    init(from d: Decoder) throws {
        let c = try d.container(keyedBy: CodingKeys.self)
        text = try c.decode(String.self, forKey: .text)
        l = try c.decode(CGFloat.self, forKey: .l)
        t = try c.decode(CGFloat.self, forKey: .t)
        r = try c.decode(CGFloat.self, forKey: .r)
        b = try c.decode(CGFloat.self, forKey: .b)
        line = try c.decode(Int.self, forKey: .line)
        hand = try c.decodeIfPresent(Bool.self, forKey: .hand) ?? false
    }
}

/// نقطة على الصفحة (نسبية لعرضها).
struct RelPt { var x: CGFloat; var y: CGFloat }

private func median(_ v: [CGFloat]) -> CGFloat { let s = v.sorted(); return s[s.count / 2] }

enum TextLayout {
    private static func h(_ w: OcrWord) -> CGFloat { w.b - w.t }

    /// فراغ أفقي أكبر من هذا (نسبةً للارتفاع) يفصل خليتين. كلمات خط اليد متباعدة أكثر من المطبوعة.
    fileprivate static func cellGap(_ a: OcrWord, _ b: OcrWord) -> CGFloat { a.hand && b.hand ? 2.6 : 1.4 }

    /// الارتفاع الوسيط لكلمات الصفحة = حجم النص العادي فيها.
    static func bodyHeight(_ words: [OcrWord]) -> CGFloat {
        if words.isEmpty { return 0.012 }
        let hs = words.map { h($0) }.sorted()
        return hs[hs.count / 2]
    }

    /// يجمع الكلمات في صفوف مرئية (من الأعلى للأسفل)، والأسطر المتقابلة أفقيًا في صف واحد.
    static func visualRows(_ words: [OcrWord], _ idx: [Int]) -> [[Int]] {
        let valid = idx.filter { words.indices.contains($0) }
        if valid.isEmpty { return [] }
        struct Ln { let ids: [Int]; let t: CGFloat; let b: CGFloat; let l: CGFloat }
        let groups = Dictionary(grouping: valid) { words[$0].line }
        var lines: [Ln] = []
        for g in groups.values {
            let ids: [Int] = g.sorted { words[$0].l < words[$1].l }
            let t: CGFloat = median(ids.map { words[$0].t })
            let b: CGFloat = median(ids.map { words[$0].b })
            lines.append(Ln(ids: ids, t: t, b: b, l: words[ids[0]].l))
        }
        lines.sort { (x: Ln, y: Ln) -> Bool in x.t + x.b < y.t + y.b }
        var rows: [[Ln]] = []
        for ln in lines {
            if let first = rows.last?.first {
                let ov = min(ln.b, first.b) - max(ln.t, first.t)
                let minH = max(1e-6, min(ln.b - ln.t, first.b - first.t))
                // سطر أطول بكثير (كتابة كبيرة أو شخبطة تعبر عدة أسطر) لا يجمعها في صف واحد
                if ov >= 0.5 * minH && max(ln.b - ln.t, first.b - first.t) <= 2.6 * minH {
                    rows[rows.count - 1].append(ln)
                    continue
                }
            }
            rows.append([ln])
        }
        return rows.map { r in r.sorted { $0.l < $1.l }.flatMap { $0.ids } }
    }

    /// الكلمات التي مرّ عليها خط الهايلايتر، ثم كل كلمات الصف الواقعة بين أول وآخر كلمة مغطاة.
    static func wordsUnder(_ words: [OcrWord], _ pts: [RelPt], band: CGFloat) -> [Int] {
        if words.isEmpty || pts.isEmpty { return [] }
        var samples: [RelPt] = [pts[0]]
        for i in 1..<pts.count {
            let a = pts[i - 1], c = pts[i]
            let d = hypot(c.x - a.x, c.y - a.y)
            let n = max(0, min(200, Int(d / 0.003)))
            if n > 0 {
                for k in 1...n {
                    let f = CGFloat(k) / CGFloat(n + 1)
                    samples.append(RelPt(x: a.x + (c.x - a.x) * f, y: a.y + (c.y - a.y) * f))
                }
            }
            samples.append(c)
        }
        let half = band / 2
        var hit = Set<Int>()
        for p in samples {
            var under: [Int] = []
            var best = -1
            var bestD = CGFloat.greatestFiniteMagnitude
            for (i, w) in words.enumerated() where p.x >= w.l && p.x <= w.r {
                let slack = min(half, h(w) * 0.6)
                if p.y < w.t - slack || p.y > w.b + slack { continue }
                under.append(i)
                let d = abs(p.y - (w.t + w.b) / 2) / max(1e-6, h(w))
                if d < bestD { bestD = d; best = i }
            }
            // بين سطرين متقاربين: السطر الذي مرّ القلم أقرب إلى وسطه فقط
            if best >= 0 { for i in under where words[i].line == words[best].line { hit.insert(i) } }
        }
        if hit.isEmpty { return [] }
        var out = Set<Int>()
        for row in visualRows(words, Array(words.indices)) {
            let hits = row.filter { hit.contains($0) }
            if hits.isEmpty { continue }
            let left = hits.map { words[$0].l }.min()!, right = hits.map { words[$0].r }.max()!
            row.filter { words[$0].l >= left - 1e-4 && words[$0].r <= right + 1e-4 }.forEach { out.insert($0) }
        }
        return Array(out)
    }

    /// مستطيل لكل مقطع متصل في كل صف مرئي (الفراغ الكبير بين خلايا جدول لا يُظلَّل).
    static func rectsFor(_ words: [OcrWord], _ idx: [Int]) -> [MarkRect] {
        apart(visualRows(words, idx).flatMap { row -> [MarkRect] in
            let ws = row.map { words[$0] }.sorted { $0.l < $1.l }
            let hh = median(ws.map { $0.b - $0.t })
            var segs: [[OcrWord]] = []
            // سطرا عمودين متجاورين غير متحاذيين: ليسا سطرًا واحدًا وإن تقاربا
            func step(_ a: OcrWord, _ b: OcrWord) -> Bool {
                !a.hand && !b.hand && a.line != b.line && b.l - a.r > 0.6 * hh && abs((a.t + a.b) - (b.t + b.b)) / 2 > 0.2 * hh
            }
            for w in ws {
                if let last = segs.last?.last, w.l - last.r <= cellGap(last, w) * hh, !step(last, w) { segs[segs.count - 1].append(w) } else { segs.append([w]) }
            }
            return segs.map { seg in
                let l = seg.map { $0.l }.min()!, r = seg.map { $0.r }.max()!
                var t = seg.map { $0.t }.min()!, b = seg.map { $0.b }.max()!
                if seg.allSatisfy({ $0.hand }) {
                    // خط اليد: بين الارتفاع المعتاد وأطول حرف، فلا يكبر التظليل بحرف واحد
                    t = (t + median(seg.map { $0.t })) / 2
                    b = (b + median(seg.map { $0.b })) / 2
                }
                let padY = (b - t) * 0.12, padX = (b - t) * 0.10
                return MarkRect(l: l - padX, t: t - padY, r: r + padX, b: b + padY)
            }
        })
    }

    /// سطران متتاليان تداخل مستطيلاهما قليلًا: يلتقيان في المنتصف، فلا يظهر بينهما شريط داكن.
    private static func apart(_ rects: [MarkRect]) -> [MarkRect] {
        var out = rects
        for i in out.indices { for j in out.indices where i != j {
            let a = out[i], b = out[j]
            let over = a.b - b.t
            if a.t >= b.t || a.b >= b.b || over <= 0 || min(a.r, b.r) <= max(a.l, b.l) || over > 0.45 * min(a.b - a.t, b.b - b.t) { continue }
            out[i].b = a.b - over / 2
            out[j].t = a.b - over / 2
        } }
        return out
    }

    /// الكلمات التي تقع مراكزها داخل مستطيلات تمييز.
    static func wordsInside(_ words: [OcrWord], _ rects: [MarkRect]) -> [Int] {
        words.indices.filter { i in
            let w = words[i]
            let cx = (w.l + w.r) / 2, cy = (w.t + w.b) / 2
            return rects.contains { cx >= $0.l && cx <= $0.r && cy >= $0.t && cy <= $0.b }
        }
    }

    fileprivate static func isArabic(_ c: Character) -> Bool {
        guard let u = c.unicodeScalars.first?.value else { return false }
        return (0x0600...0x06FF).contains(u) || (0x0750...0x077F).contains(u) || (0xFB50...0xFEFF).contains(u)
    }

    fileprivate struct Cell {
        let text: String
        let l: CGFloat, r: CGFloat
        let edge: CGFloat
    }

    fileprivate struct Row {
        let words: [OcrWord]
        let neutral: Bool
        let rtl: Bool
        let l: CGFloat, r: CGFloat, t: CGFloat, b: CGFloat, height: CGFloat
        let cells: [Cell]

        init(_ input: [OcrWord]) {
            var ar = 0, la = 0
            for w in input { for ch in w.text { if TextLayout.isArabic(ch) { ar += 1 } else if ch.isLetter { la += 1 } } }
            neutral = ar == 0 && la == 0
            rtl = ar > la
            let ws = rtl ? input.sorted { $0.r > $1.r } : input.sorted { $0.l < $1.l }
            words = ws
            l = ws.map { $0.l }.min()!
            r = ws.map { $0.r }.max()!
            t = median(ws.map { $0.t })
            b = median(ws.map { $0.b })
            let height = median(ws.map { $0.b - $0.t })
            self.height = height
            var out: [Cell] = []
            var group: [OcrWord] = []
            let isRtl = rtl
            func flush() {
                guard !group.isEmpty else { return }
                let gl = group.map { $0.l }.min()!, gr = group.map { $0.r }.max()!
                out.append(Cell(text: group.map { $0.text }.joined(separator: " "), l: gl, r: gr, edge: isRtl ? gr : gl))
                group = []
            }
            for (k, w) in ws.enumerated() {
                if k > 0 {
                    let prev = ws[k - 1]
                    let gap = rtl ? prev.l - w.r : w.l - prev.r
                    let lineChanged = w.line != prev.line
                    if gap > TextLayout.cellGap(prev, w) * height || (lineChanged && gap > 1.0 * height) { flush() }
                }
                group.append(w)
            }
            flush()
            cells = out
        }

        var text: String { cells.map { $0.text }.joined(separator: " ") }

        var numberedHeading: Bool {
            let s = text
            let ok = s.range(of: "^\\p{Nd}+([.٫]\\p{Nd}+)*[.٫]?\\s+\\S", options: .regularExpression) != nil
            return ok && s.split(separator: " ").count <= 10 && s.trimmingCharacters(in: .whitespaces).last != "."
        }
    }

    /// جدول من صفوف متتالية. يعيد عدد الصفوف المستهلكة.
    private static func readTable(_ rows: [Row], _ start: Int, _ out: inout [[String]]) -> Int {
        let first = rows[start]
        let anchors = first.cells.map { $0.edge }
        let tol = 2.2 * first.height
        out.append(first.cells.map { $0.text })
        var gaps: [CGFloat] = []
        var j = start + 1
        func colOf(_ c: Cell) -> Int {
            var best = -1
            var bestD = CGFloat.greatestFiniteMagnitude
            for (k, a) in anchors.enumerated() {
                let d = abs(c.edge - a)
                if d < bestD { bestD = d; best = k }
            }
            return bestD <= tol ? best : -1
        }
        while j < rows.count {
            let row = rows[j], prev = rows[j - 1]
            let lh = max(row.height, prev.height)
            let gap = row.t - prev.b
            if gap > 1.8 * lh { break }
            if gaps.count >= 2 && gap > 1.4 * median(gaps) && gap > 1.0 * lh && row.cells.count >= 2 { break }
            if !row.neutral && !first.neutral && row.rtl != first.rtl && row.cells.count >= 2 { break }
            let cols = row.cells.map { colOf($0) }
            if row.cells.count >= 2 {
                if cols.contains(where: { $0 < 0 }) { break }
                var cells = Array(repeating: "", count: anchors.count)
                for (k, c) in row.cells.enumerated() {
                    let col = cols[k]
                    cells[col] = cells[col].isEmpty ? c.text : cells[col] + " " + c.text
                }
                out.append(cells)
            } else {
                let col = cols[0]
                if col < 0 || gap > 0.9 * lh { break }
                if col == 0 && anchors.count > 1 && gap > 0.5 * lh { break }
                while out[out.count - 1].count < anchors.count { out[out.count - 1].append("") }
                let last = out[out.count - 1][col]
                out[out.count - 1][col] = last.isEmpty ? row.cells[0].text : last + " " + row.cells[0].text
            }
            gaps.append(gap)
            j += 1
        }
        return j - start
    }

    /// يبني نص التمييز من الكلمات المختارة مع فهم الشكل (عناوين "# "، جداول " | "، فقرات بسطر فارغ).
    static func buildText(_ pageWords: [OcrWord], _ idx: [Int]) -> String {
        let rowsIdx = visualRows(pageWords, idx)
        if rowsIdx.isEmpty { return "" }
        let rows = rowsIdx.map { r in Row(r.map { pageWords[$0] }) }
        let body = bodyHeight(pageWords)
        let n = rows.count
        let startsTable: [Bool] = (0..<n).map { i in
            let multi = rows[i].cells.count >= 2
            let nextMulti = i < n - 1 && rows[i + 1].cells.count >= 2
            let nextCont = i < n - 1 && rows[i + 1].cells.count == 1 && rows[i + 1].t - rows[i].b < 0.9 * rows[i].height
            return multi && (nextMulti || nextCont || rows[i].cells.count >= 3)
        }
        let isHeading: [Bool] = (0..<n).map { i in
            let ratio: CGFloat = rows[i].words.count >= 2 ? 1.25 : 1.6
            return !startsTable[i] && (rows[i].height >= ratio * body || (rows[i].numberedHeading && rows[i].height >= 1.08 * body))
        }
        let blockL = rows.map { $0.l }.min()!, blockR = rows.map { $0.r }.max()!
        var out = ""
        var i = 0
        while i < n {
            if !out.isEmpty { out += "\n\n" }
            if startsTable[i] {
                var table: [[String]] = []
                let used = readTable(rows, i, &table)
                let cols = table.map { $0.count }.max() ?? 1
                out += table.map { r in (0..<cols).map { k in k < r.count ? r[k].trimmingCharacters(in: .whitespaces) : "" }.joined(separator: " | ") }.joined(separator: "\n")
                i += used
            } else if isHeading[i] {
                var j = i
                var parts: [String] = []
                while j < n && isHeading[j] && (j == i || abs(rows[j].height - rows[i].height) < 0.2 * rows[i].height) {
                    parts.append(rows[j].text)
                    j += 1
                }
                out += "# " + parts.joined(separator: " ")
                i = j
            } else {
                var j = i
                var lines: [String] = []
                while j < n && !startsTable[j] && !isHeading[j] {
                    if j > i && startsNewParagraph(rows[j - 1], rows[j], blockL, blockR) { break }
                    lines.append(rows[j].text)
                    j += 1
                }
                out += lines.joined(separator: "\n")
                i = j
            }
        }
        return out.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static func startsNewParagraph(_ prev: Row, _ next: Row, _ blockL: CGFloat, _ blockR: CGFloat) -> Bool {
        let lh = max(prev.height, next.height)
        if next.t - prev.b > 0.9 * lh { return true }
        if abs(next.height - prev.height) > 0.25 * lh { return true }
        let ended = prev.text.trimmingCharacters(in: .whitespaces).last.map { TERMINAL.contains($0) } ?? false
        if prev.rtl {
            if ended && prev.l > blockL + 2.5 * lh { return true }
            if ended && next.r < blockR - 1.5 * lh { return true }
        } else {
            if ended && prev.r < blockR - 2.5 * lh { return true }
            if ended && next.l > blockL + 1.5 * lh { return true }
        }
        return false
    }

    static func area(_ rs: [MarkRect]) -> CGFloat { rs.reduce(0) { $0 + max(0, $1.r - $1.l) * max(0, $1.b - $1.t) } }

    /// مساحة التقاطع بين مجموعتي مستطيلات.
    static func overlap(_ a: [MarkRect], _ b: [MarkRect]) -> CGFloat {
        var s: CGFloat = 0
        for x in a {
            for y in b {
                let w = min(x.r, y.r) - max(x.l, y.l), hh = min(x.b, y.b) - max(x.t, y.t)
                if w > 0 && hh > 0 { s += w * hh }
            }
        }
        return s
    }

    /// مدى كل كلمة في نص الصفحة (بوحدات UTF-16)، ورقم سطرها.
    static func wordRanges(_ chars: [UInt16]) -> [(range: NSRange, row: Int)] {
        var out: [(range: NSRange, row: Int)] = []
        var start: Int?
        var row = 0
        for i in 0...chars.count {
            let u = i < chars.count ? chars[i] : 10
            let brk = u == 10 || u == 13 || u == 0x2028 || u == 0x2029
            guard brk || u <= 32 || u == 0xA0 || (0x2000...0x200A).contains(u) || u == 0x202F || u == 0x3000 else {
                if start == nil { start = i }
                continue
            }
            if let s = start { out.append((NSRange(location: s, length: i - s), row)); start = nil }
            if brk { row += 1 }
        }
        return out
    }

    /// سطر يجمع العربية والإنجليزية: قد يمتد مربع كلمة إلى مسافة بعيدة فيغطي جارتها. الأوسع لكل حرف هو المخطئ، فيُقص.
    static func untangled(_ words: [OcrWord]) -> [OcrWord] {
        var out = words
        func wide(_ w: OcrWord) -> CGFloat { (w.r - w.l) / CGFloat(max(1, w.text.unicodeScalars.count)) }
        let order = words.indices.sorted { words[$0].l < words[$1].l }
        for (k, i) in order.enumerated() {
            for j in order[(k + 1)...] {
                if words[j].l >= words[i].r { break }
                let a = out[i], b = out[j], h = min(a.b - a.t, b.b - b.t)
                guard abs((a.t + a.b) - (b.t + b.b)) < 0.6 * h, min(a.r, b.r) - max(a.l, b.l) > 0.15 * h else { continue }
                let (x, y) = wide(a) > wide(b) ? (i, j) : (j, i)
                let left = out[y].l - out[x].l, right = out[x].r - out[y].r
                if max(left, right) < 0.2 * h { continue }
                if left > right { out[x].r = out[y].l } else { out[x].l = out[y].r }
            }
        }
        return out
    }

    /// أشكال العرض العربية ووصلات اللاتينية («ﻹ» و«ﬁ») حروفًا عادية، ليعثر عليها البحث.
    static func plainForms(_ s: String) -> String {
        func form(_ v: UInt32) -> Bool { (0xFB00...0xFDFF).contains(v) || (0xFE70...0xFEFC).contains(v) }
        guard s.unicodeScalars.contains(where: { form($0.value) }) else { return s }
        // الياء أول الكلمة ووسطها بشكل الياء الفارسية (الشكل واحد)، وآخرها بلا نقطتين
        let yeh: [UInt32: String] = [0xFBFC: "ى", 0xFBFD: "ى", 0xFBFE: "ي", 0xFBFF: "ي"]
        return s.unicodeScalars.map { yeh[$0.value] != nil ? yeh[$0.value]! : form($0.value) ? String($0).precomposedStringWithCompatibilityMapping : String($0) }.joined()
    }
}
