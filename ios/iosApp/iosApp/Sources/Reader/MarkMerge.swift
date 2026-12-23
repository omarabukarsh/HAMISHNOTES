import Foundation

/// إضافة تمييز ملتقط ودمجه مع تمييزات الصفحة، وترتيب التمييزات للملخص.
enum MarkMerge {
    struct Result { let marks: [TextMark]; let message: String? }

    /// قراءة الصفحة التي يُبنى منها نص الملخص: المحسّنة إن كانت جاهزة، وإلا العادية.
    struct Reading {
        let words: [OcrWord]
        let rich: RichPage?
        /// موضع كل كلمة في ترتيب القراءة.
        let pos: [Int]

        init(_ words: [OcrWord], _ rich: RichPage? = nil) {
            self.words = words
            self.rich = rich
            let order = rich.map { RichText.readingOrder($0, words) } ?? TextLayout.visualRows(words, Array(words.indices)).flatMap { $0 }
            var pos = Array(repeating: 0, count: words.count)
            for (k, i) in order.enumerated() { pos[i] = k }
            self.pos = pos
        }

        func build(_ idx: [Int]) -> (text: String, source: MarkSource?) {
            if let r = rich {
                let (t, s) = RichText.buildWithSource(r, words, idx)
                if !t.isBlank { return (t, s) }
            }
            return (TextLayout.buildText(words, idx).trimmed(), nil)
        }
    }

    private static let heads = rx("^#{1,2} ", .anchorsMatchLines)

    /// نص بلا علامات العناوين والجداول، ليُبرز كجزء مهم داخل نص أكبر.
    static func flat(_ text: String) -> String {
        if text.hasPrefix(RichText.verbatim) && !text.contains("\n") { return RichText.bare(text) }
        let s = text.replacingOccurrences(of: "\n" + RichText.hole, with: " ").replacing(heads, "").replacingOccurrences(of: " | ", with: " ")
        return TextTidy.clean(RichText.bare(s))
    }

    private static func dedup<T: Equatable>(_ a: [T]) -> [T] {
        var out: [T] = []
        for x in a where !out.contains(x) { out.append(x) }
        return out
    }

    static func add(existing: [TextMark], page: String, words: [OcrWord], idx: [Int], color: UInt32, now: Int64, inSummary: Bool, rich: RichPage? = nil) -> Result? {
        // التمييز «بدون ملخص» والصور لا تُدمج مع تمييزات النص (ولا العكس)
        func apart(_ m: TextMark) -> Bool { m.inSummary != inSummary || m.free || m.image != nil }
        let same = existing.filter { !apart($0) }
        guard let res = addSame(same, page, Reading(words, rich), idx, color, now, inSummary) else { return nil }
        return Result(marks: existing.filter(apart) + res.marks, message: res.message)
    }

    private static func addSame(_ existing: [TextMark], _ page: String, _ read: Reading, _ idx: [Int], _ color: UInt32, _ now: Int64, _ inSummary: Bool) -> Result? {
        let words = read.words
        let (text, source) = read.build(idx)
        if text.isEmpty { return nil }
        let rects = TextLayout.rectsFor(words, idx)
        let newArea = max(1e-9, TextLayout.area(rects))
        func wordsIn(_ m: TextMark) -> [Int] { TextLayout.wordsInside(words, m.rects) }
        func strong(_ list: [MarkRect]) -> [MarkRect] { TextLayout.overlap(rects, list) / newArea >= 0.6 ? list : list + rects }
        // كلمات جديدة خرجت عن التمييز القديم تُضم إليه كي لا تضيع (ما لم يعدّل المستخدم نصه)
        func grown(_ old: TextMark) -> TextMark {
            let had = Set(wordsIn(old))
            if had.isEmpty || had.isSuperset(of: idx) || old.text != read.build(had.sorted()).text { return old }
            let all = had.union(idx).sorted()
            var x = old
            x.rects = TextLayout.rectsFor(words, all)
            (x.text, x.source) = read.build(all)
            return x
        }
        func swap(_ id: String, _ f: (TextMark) -> TextMark) -> [TextMark] { existing.map { $0.id == id ? f($0) : $0 } }

        // 1) نفس المساحة أو جزء داخل تمييز قديم
        for old in existing {
            let ov = TextLayout.overlap(rects, old.rects)
            if ov <= 0 || ov / newArea < 0.6 { continue }
            if ov / max(1e-9, TextLayout.area(old.rects)) >= 0.6 {
                let next = swap(old.id) { m in var x = grown(m); x.level = 2; x.strongRects = x.rects; return x }
                return Result(marks: next, message: L("ظُلّل النص مرة ثانية، فصار مهمًا في الملخص", "Highlighted twice, so it is now important in the summary"))
            }
            let next = swap(old.id) { m in
                var x = grown(m)
                x.emphasis = dedup(m.emphasis + [flat(text)])
                x.strongRects = m.level >= 2 ? m.strongRects : strong(m.strongRects)
                return x
            }
            return Result(marks: next, message: L("أُبرز هذا الجزء كمهم في الملخص", "This part is now marked important in the summary"))
        }
        func merged(_ olds: [TextMark], _ all: Set<Int>, _ color: UInt32) -> [TextMark] {
            let u = all.sorted()
            let b = read.build(u)
            let one = TextMark(id: UUID().uuidString, page: page, rects: TextLayout.rectsFor(words, u), color: color, text: b.text,
                               createdAt: olds.map { $0.createdAt }.min()!, inSummary: inSummary,
                               // ما كان مهمًا قبل الدمج يبقى مهمًا كجزء بارز داخل التمييز الجديد
                               emphasis: dedup(olds.flatMap { $0.level >= 2 ? [flat($0.text)] : $0.emphasis }),
                               strongRects: dedup(olds.flatMap { $0.level >= 2 ? $0.rects : $0.strongRects }), source: b.source)
            let ids = Set(olds.map { $0.id })
            return existing.filter { !ids.contains($0.id) } + [one]
        }
        // 2) تمييز أكبر يحتوي تمييزات قديمة: يحلّ محلّها كلها؛ وطرف منها خرج عنه يبقى معه، فلا تضيع كلمة ظُلّلت
        let contained = existing.filter { TextLayout.overlap(rects, $0.rects) / max(1e-9, TextLayout.area($0.rects)) >= 0.6 }
        if !contained.isEmpty { return Result(marks: merged(contained, Set(idx + contained.flatMap(wordsIn)), color), message: nil) }
        // 3) تمييز ملاصق لتمييز سابق: يُدمجان في تمييز واحد بترتيب القراءة الصحيح
        let newMin = idx.map { read.pos[$0] }.min()!, newMax = idx.map { read.pos[$0] }.max()!
        let adjacent = existing.filter { old in
            if old.color != color { return false }
            let o = wordsIn(old).map { read.pos[$0] }
            guard let lo = o.min(), let hi = o.max() else { return false }
            return hi + 1 >= newMin && newMax + 1 >= lo
        }
        if let first = adjacent.min(by: { $0.createdAt < $1.createdAt }) {
            return Result(marks: merged(adjacent, Set(idx + adjacent.flatMap(wordsIn)), first.color), message: nil)
        }
        return Result(marks: existing + [TextMark(id: UUID().uuidString, page: page, rects: rects, color: color, text: text, createdAt: now, inSummary: inSummary, source: source)], message: nil)
    }

    /// تمييزات صفحة واحدة مرتبة حسب موضعها فيها. ما عُرف موضعه في القراءة المحسّنة يتبع ترتيبها
    /// (عمودًا بعد عمود، والسطر العربي من يمينه)، والباقي حسب أعلى الصفحة ثم يسارها.
    static func readingOrder(_ marks: [TextMark]) -> [TextMark] {
        var list = marks.sorted { abs($0.top - $1.top) > 0.0001 ? $0.top < $1.top : $0.left < $1.left }
        let known = list.indices.filter { list[$0].source?.parts.isEmpty == false }
        for (_, at) in known.grouped({ list[$0].source!.page }) {
            let s = at.map { list[$0] }.sorted { a, b in
                let x = a.source!.parts[0], y = b.source!.parts[0]
                return x.block == y.block ? x.from < y.from : x.block < y.block
            }
            for (k, i) in at.enumerated() { list[i] = s[k] }
        }
        return list
    }

    /// تمييزات الملخص لكل المستند: صفحة بعد صفحة، وداخل الصفحة بترتيب القراءة.
    static func inOrder(_ marks: [TextMark], _ pages: [String]) -> [TextMark] {
        let by = Dictionary(grouping: marks.filter { $0.inSummary && !$0.free }) { $0.page }
        return pages.flatMap { readingOrder(by[$0] ?? []) }
    }
}
