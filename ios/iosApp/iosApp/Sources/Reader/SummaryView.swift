import Foundation

// الملخص كما يُعرض: البناء التلقائي (Summary.build) ثم تعديلات المستخدم.
extension Summary {
    private static func tableText(_ rows: [[String]]) -> String {
        rows.map { r in r.filter { !$0.trimmingCharacters(in: .whitespaces).isEmpty }.joined(separator: " — ") }.joined(separator: "; ")
    }

    private static func cellsOf(_ text: String) -> [String] {
        text.contains("|") ? text.components(separatedBy: "|").map { $0.trimmingCharacters(in: .whitespaces) } : [text]
    }

    /// الملخص كما يُعرض: البناء التلقائي ثم تعديلات المستخدم.
    static func view(_ marksInOrder: [TextMark], tidy: Bool, edits: SummaryEdits, pages: [String] = []) -> [SBlock] {
        var list = build(marksInOrder, tidy: tidy, pages: pages)
        if edits.isEmpty { return list }
        // 1) عنوان / نص عادي
        list = list.map { b in
            switch (edits.kinds[b.key], b) {
            case ("h", .para(let p)): return .heading(SHeading(text: p.text, marks: p.marks, key: p.key, doubts: p.doubts))
            case ("h", .table(let t)): return .heading(SHeading(text: tableText(t.rows), marks: t.marks, key: t.key))
            case ("p", .heading(let h)): return .para(SPara(text: h.text, emphasis: [], marks: h.marks, key: h.key, doubts: h.doubts))
            case ("p", .table(let t)): return .para(SPara(text: tableText(t.rows), emphasis: [], marks: t.marks, key: t.key))
            default: return b
            }
        }
        // 2) جداول المستخدم
        for g in edits.tables {
            let keySet = Set(g.keys)
            let members = g.keys.compactMap { k in list.first { $0.key == k } }
            if members.isEmpty { continue }
            var rows: [[String]] = []
            if let r = g.rows {
                rows = r
            } else {
                var texts: [String] = []
                for m in members {
                    switch m {
                    case .table(let t): rows += t.rows
                    case .heading(let h): texts.append(h.text)
                    case .para(let p): texts.append(p.text)
                    case .image: break
                    }
                }
                if g.cols > 0 {
                    var i = 0
                    while i < texts.count {
                        let r = Array(texts[i..<min(texts.count, i + g.cols)])
                        rows.append(r + Array(repeating: "", count: g.cols - r.count))
                        i += g.cols
                    }
                } else if g.oneRow {
                    if !texts.isEmpty { rows.append(texts) }
                } else {
                    texts.forEach { rows.append(cellsOf($0)) }
                }
            }
            var seenIds = Set<String>()
            let ms = members.flatMap { $0.marks }.filter { seenIds.insert($0.id).inserted }
            let table = SBlock.table(STable(rows: rows, marks: ms, key: "g:" + g.id, header: g.header))
            var out: [SBlock] = []
            var placed = false
            for b in list {
                if keySet.contains(b.key) {
                    if !placed { out.append(table); placed = true }
                } else { out.append(b) }
            }
            list = out
        }
        // 3) الترتيب اليدوي
        if !edits.order.isEmpty {
            var rank: [String: Int] = [:]
            for (i, k) in edits.order.enumerated() { rank[k] = i }
            var last = -1.0
            var step = 0
            let weighted = list.map { b -> (Double, SBlock) in
                if let r = rank[b.key] {
                    last = Double(r)
                    step = 0
                    return (last, b)
                }
                step += 1
                return (last + Double(step) * 1e-4, b)
            }
            list = weighted.enumerated().sorted { a, b in a.element.0 == b.element.0 ? a.offset < b.offset : a.element.0 < b.element.0 }.map { $0.element.1 }
        }
        return list
    }

    /// للعرض والحفظ: تصفية بلون واحد، أو تجميع حسب اللون (كل لون قسم بعنوان تصنيفه).
    static func display(_ marksInOrder: [TextMark], tidy: Bool, edits: SummaryEdits, filter: UInt32?, byColor: Bool, pages: [String] = [], labelOf: (UInt32) -> String) -> [SBlock] {
        let marks = filter == nil ? marksInOrder : marksInOrder.filter { $0.color == filter }
        if !byColor { return view(marks, tidy: tidy, edits: edits, pages: pages) }
        var out: [SBlock] = []
        var colors: [UInt32] = []
        for m in marks where !colors.contains(m.color) { colors.append(m.color) }
        for col in colors {
            let blocks = view(marks.filter { $0.color == col }, tidy: tidy, edits: edits, pages: pages)
            if blocks.isEmpty { continue }
            out.append(.heading(SHeading(text: labelOf(col), marks: [], key: "lbl:\(col)")))
            out += blocks
        }
        return out
    }

    /// نطاقات الأجزاء المهمة داخل نص الفقرة.
    static func emphasisRanges(_ text: String, _ emphasis: [String]) -> [Range<String.Index>] {
        var out: [Range<String.Index>] = []
        for e in emphasis {
            var key = e.trimmingCharacters(in: .whitespaces)
            while let l = key.last, TERMINAL.contains(l) { key.removeLast() }
            if key.count < 2 { continue }
            var from = text.startIndex
            while let r = text.range(of: key, options: .caseInsensitive, range: from..<text.endIndex) {
                out.append(r)
                from = r.upperBound
            }
        }
        return out.sorted { $0.lowerBound < $1.lowerBound }
    }

    /// نص الملخص كاملًا للنسخ والمشاركة.
    static func plainText(_ title: String, _ blocks: [SBlock]) -> String {
        var s = title + "\n"
        for b in blocks {
            s += "\n"
            s += b.plain + "\n"
        }
        return s.trimmingCharacters(in: .whitespacesAndNewlines)
    }
}
