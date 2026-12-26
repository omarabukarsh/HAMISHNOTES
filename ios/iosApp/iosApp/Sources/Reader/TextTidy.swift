import Foundation

// تنظيف النص الملتقط دون إعادة صياغته.

let TERMINAL: Set<Character> = [".", "!", "?", "؟", "…"]

extension Character {
    var isLowerLetter: Bool { isLetter && isLowercase }
}

enum TextTidy {
    private static let junk = rx("^[|_~^`¦•·]+$")
    private static let abbreviations: Set<String> = ["e.g", "i.e", "etc", "vs", "dr", "mr", "mrs", "ms", "prof", "fig", "no", "vol", "approx", "al"]
    private static let rHyphen = rx("(\\p{L})[-‐‑]\\s*\\n\\s*(\\p{Ll})")
    private static let rSpaceBefore = rx("\\s+([,.;:!?،؛؟)\\]}…])(?!\\d)")
    private static let rSpaceAfterOpen = rx("([(\\[{])\\s+")
    private static let rSpaceAfterPunct = rx("(?<!\\d)([,;!?،؛؟])(?=[\\p{L}\\p{N}])|([,;!?،؛؟])(?=\\p{L})")
    private static let rGlued = rx("(?<=\\p{L}{2})([.:])(?=\\p{Lu}\\p{Ll})")
    private static let rRepeat = rx("([,،;؛])\\1+")
    private static let rDots = rx("\\.{4,}")
    private static let rDupWord = rx("(?i)\\b(\\p{L}{3,})\\s+\\1\\b")
    private static let rSpaces = rx(" {2,}")
    private static let rZW = rx("[\\u200B-\\u200D\\uFEFF\\u2062-\\u2064]")

    /// ينظّف نصًا واحدًا ويعيده فقرة واحدة.
    /// keepWords: للملخص؛ يصلح الأسطر والمسافات فقط ولا يحذف أي كلمة أو رمز.
    static func clean(_ raw: String, keepWords: Bool = false) -> String {
        var s = raw.replacingOccurrences(of: "\r", with: "\n").replacingOccurrences(of: "\t", with: " ")
            .replacingOccurrences(of: "\u{00A0}", with: " ").replacing(rZW, "")
        s = s.replacing(rHyphen, "$1$2")
        s = s.components(separatedBy: "\n").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }.joined(separator: " ")
        if !keepWords { s = s.components(separatedBy: " ").filter { !$0.matches(junk) }.joined(separator: " ") }
        s = s.replacing(rSpaceBefore, "$1")
        s = s.replacing(rSpaceAfterOpen, "$1")
        s = s.replacing(rSpaceAfterPunct, "$1$2 ")
        s = s.replacing(rGlued, "$1 ")
        s = s.replacing(rRepeat, "$1")
        s = s.replacing(rDots, "...")
        if !keepWords { s = s.replacing(rDupWord, "$1") }
        s = s.replacing(rSpaces, " ")
        return s.trimmingCharacters(in: .whitespaces)
    }

    /// يقسم فقرة نظيفة إلى جمل، مع تجنّب القطع بعد الاختصارات والحروف المفردة.
    static func sentences(_ text: String) -> [String] {
        var out: [String] = []
        var cur = ""
        let words = text.split(separator: " ").map(String.init)
        for (i, w) in words.enumerated() {
            if !cur.isEmpty { cur += " " }
            cur += w
            guard let last = w.last, TERMINAL.contains(last) else { continue }
            var bare = w
            while let l = bare.last, TERMINAL.contains(l) { bare.removeLast() }
            bare = bare.lowercased()
            let isAbbrev = abbreviations.contains(bare) || (bare.count == 1 && bare.first!.isLetter)
            let next = i + 1 < words.count ? words[i + 1] : nil
            let nextLower = next?.first?.isLowerLetter ?? false
            if !isAbbrev && !nextLower {
                out.append(cur)
                cur = ""
            }
        }
        if !cur.isEmpty { out.append(cur) }
        return out.map(finishSentence).filter { !$0.trimmingCharacters(in: .whitespaces).isEmpty }
    }

    private static func finishSentence(_ s: String) -> String {
        var t = s.trimmingCharacters(in: .whitespaces)
        guard let first = t.first else { return t }
        if first.isLowerLetter { t = first.uppercased() + t.dropFirst() }
        let wordCount = t.filter { $0 == " " }.count + 1
        if wordCount >= 5, let l = t.last, l.isLetter || l.isNumber { t += "." }
        return t
    }

    /// نص واحد مرتب كجمل، سطر لكل جملة.
    static func tidy(_ raw: String) -> String { sentences(clean(raw)).joined(separator: "\n") }

    /// زر «ترتيب النص» في نافذة التعديل: يرتب الفقرات ويترك العناوين والجداول.
    static func tidyEditable(_ text: String) -> String {
        text.components(separatedBy: rxSplit).map { para -> String in
            let t = para.trimmingCharacters(in: .whitespacesAndNewlines)
            if t.hasPrefix("#") || t.components(separatedBy: "\n").allSatisfy({ $0.contains("|") }) { return t }
            return sentences(clean(t)).joined(separator: " ")
        }.joined(separator: "\n\n")
    }

    /// يقسم نصًا طويلًا عند المسافات إلى قطع لا تزيد عن max حرفًا، دون تغيير كلماته.
    static func pieces(_ text: String, _ max: Int) -> [String] {
        var out: [String] = []
        var s = Array(text)
        while s.count > max {
            var dot = 0, space = 0
            for k in 1...max where s[k] == " " {
                space = k
                if s[k - 1] == "." { dot = k }
            }
            let cut = dot > max / 2 ? dot : space > 0 ? space : max
            out.append(String(s[..<cut]))
            s = Array(s[cut...].drop { $0 == " " })
        }
        out.append(String(s))
        return out
    }

    private static let rxSplit = "\n\n"
}
