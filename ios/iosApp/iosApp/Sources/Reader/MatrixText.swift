import Foundation

/// صيغة المصفوفة في نص الملخص: «[1 2; 3 4]»، والفاصلة بين الخانات إن كان في خانة فراغ.
enum MatrixText {
    /// split = عدد الأعمدة قبل الخط الفاصل، أو 0.
    struct Matrix: Equatable { var rows: [[String]]; var split: Int }

    static func write(_ cells: [[String]], split: Int?) -> String {
        let plain = cells.allSatisfy { r in r.allSatisfy { !$0.isEmpty && !$0.contains(" ") && !$0.contains(",") } }
        let sep = plain ? " " : ", "
        let rows = cells.map { r -> String in
            guard let s = split, s >= 1, s < r.count else { return r.joined(separator: sep) }
            return r.prefix(s).joined(separator: sep) + " | " + r.dropFirst(s).joined(separator: sep)
        }
        return "[" + rows.joined(separator: "; ") + "]"
    }

    private static let word = rx("(?!(?:sinh|cosh|tanh|sqrt)\\b)\\b\\p{L}{4,}|[\\u0600-\\u06FF]{2,}")

    /// كلام لا خانة مصفوفة.
    static func wordy(_ s: String) -> Bool { s.has(word) }

    private static let block = rx("\\[[^\\[\\];]*(?:;[^\\[\\];]*)+\\]")
    private static let comma = rx(",\\s*[;|\\]]")

    static func read(_ s: String) -> Matrix? {
        if !s.matches(block) || wordy(s) { return nil }
        var split = -1
        let sep = s.contains(", ") || s.has(comma) ? "," : " "
        var rows: [[String]] = []
        for r in s.dropFirst().dropLast().components(separatedBy: ";") {
            let halves = r.components(separatedBy: "|")
            if halves.count > 2 { return nil }
            let parts = halves.map { p in p.trimmed().components(separatedBy: sep).map { $0.trimmed() }.filter { sep == "," || !$0.isEmpty } }
            let at = halves.count == 2 ? parts[0].count : 0
            if split >= 0 && split != at { return nil }
            split = at
            rows.append(parts.flatMap { $0 })
        }
        let n = rows[0].count
        if rows.count < 2 || n == 0 || rows.contains(where: { $0.count != n }) || rows.allSatisfy({ $0.allSatisfy { $0.isEmpty } }) { return nil }
        if n == 1 && rows.allSatisfy({ $0[0].count > 1 && $0[0].allSatisfy { $0.isLetter } }) { return nil }
        return Matrix(rows: rows, split: split)
    }

    enum Piece: Equatable { case text(String), matrix(Matrix) }

    /// نص فيه مصفوفات إلى قطع: نص عادي أو مصفوفة. nil = لا مصفوفة فيه.
    static func pieces(_ s: String) -> [Piece]? {
        if !s.contains(";") || !s.contains("[") { return nil }
        let ns = s as NSString
        var out: [Piece] = []
        var at = 0
        var found = false
        func text(_ to: Int) {
            let t = ns.substring(with: NSRange(location: at, length: to - at)).trimmed()
            if !t.isEmpty { out.append(.text(t)) }
        }
        for m in block.matches(in: s, range: s.whole) {
            guard let x = read(ns.substring(with: m.range)) else { continue }
            text(m.range.location)
            out.append(.matrix(x))
            at = m.range.location + m.range.length
            found = true
        }
        if !found { return nil }
        text(ns.length)
        return out
    }
}
