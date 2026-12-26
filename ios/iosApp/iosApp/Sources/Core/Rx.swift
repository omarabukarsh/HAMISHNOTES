import Foundation

// أدوات صغيرة مشتركة للنصوص والقوائم.

func rx(_ p: String, _ o: NSRegularExpression.Options = []) -> NSRegularExpression { try! NSRegularExpression(pattern: p, options: o) }

extension String {
    var whole: NSRange { NSRange(startIndex..., in: self) }

    func replacing(_ re: NSRegularExpression, _ tmpl: String) -> String {
        re.stringByReplacingMatches(in: self, range: whole, withTemplate: tmpl)
    }

    /// النص كله يطابق.
    func matches(_ re: NSRegularExpression) -> Bool {
        re.matches(in: self, range: whole).contains { $0.range.location == 0 && $0.range.length == (self as NSString).length }
    }

    func has(_ re: NSRegularExpression) -> Bool { re.firstMatch(in: self, range: whole) != nil }

    /// أول تطابق: المجموعات (0 = كله)، والغائبة نص فارغ.
    func groups(_ re: NSRegularExpression) -> [String]? {
        guard let m = re.firstMatch(in: self, range: whole) else { return nil }
        return m.texts(self)
    }

    func replacing(_ re: NSRegularExpression, _ f: ([String], Int) -> String) -> String {
        let ns = self as NSString
        var out = "", at = 0
        for m in re.matches(in: self, range: whole) {
            out += ns.substring(with: NSRange(location: at, length: m.range.location - at)) + f(m.texts(self), m.range.location)
            at = m.range.location + m.range.length
        }
        return out + ns.substring(from: at)
    }

    func trimmed() -> String { trimmingCharacters(in: .whitespacesAndNewlines) }
    var isBlank: Bool { allSatisfy { $0.isWhitespace } }

    func trimEnd(_ set: String) -> String {
        var s = self
        while let c = s.last, set.contains(c) { s.removeLast() }
        return s
    }
}

extension NSTextCheckingResult {
    func texts(_ s: String) -> [String] {
        let ns = s as NSString
        return (0..<numberOfRanges).map { range(at: $0).location == NSNotFound ? "" : ns.substring(with: range(at: $0)) }
    }
}

extension Sequence {
    /// تجميع يحفظ ترتيب أول ظهور لكل مفتاح.
    func grouped<K: Hashable>(_ key: (Element) -> K) -> [(key: K, items: [Element])] {
        var at: [K: Int] = [:]
        var out: [(key: K, items: [Element])] = []
        for e in self {
            let k = key(e)
            if let i = at[k] { out[i].items.append(e) } else { at[k] = out.count; out.append((k, [e])) }
        }
        return out
    }

    func low(_ f: (Element) -> CGFloat) -> CGFloat { map(f).min() ?? 0 }
    func high(_ f: (Element) -> CGFloat) -> CGFloat { map(f).max() ?? 0 }
}

extension Array where Element: Hashable {
    /// بلا تكرار، بترتيب أول ظهور.
    func unique() -> [Element] {
        var seen = Set<Element>()
        return filter { seen.insert($0).inserted }
    }
}
