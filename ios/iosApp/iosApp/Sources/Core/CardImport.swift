import Foundation

/// استيراد بطاقات من ملف نصي يصنعه الذكاء الاصطناعي (أو Anki أو Excel):
/// كل سطر بطاقة «السؤال | الجواب»، ويُقبل أيضًا Tab والفاصلة المنقوطة وCSV بعلامات تنصيص.
enum CardImport {
    struct Parsed: Equatable {
        var cards: [(String, String)]
        var skipped: Int
        static func == (a: Parsed, b: Parsed) -> Bool {
            a.skipped == b.skipped && a.cards.map { $0.0 + "\u{0}" + $0.1 } == b.cards.map { $0.0 + "\u{0}" + $0.1 }
        }
    }

    /// النص الذي يُنسخ للذكاء الاصطناعي ليكتب الملف بالصيغة التي يفهمها البرنامج.
    static func prompt() -> String {
        L("""
        اصنع بطاقات مراجعة (Flashcards) من الملف المرفق.
        القواعد:
        - كل بطاقة في سطر واحد بالشكل: السؤال | الجواب
        - لا تكتب ترقيمًا ولا عناوين ولا أي نص قبل البطاقات أو بعدها.
        - لا تستخدم الرمز | داخل السؤال أو الجواب.
        - إذا احتاج الجواب أكثر من سطر فاكتب <br> بدل السطر الجديد.
        - سؤال قصير وواضح، وجواب مختصر (جملة أو جملتان).
        - غطِّ كل الأفكار المهمة في الملف، ولا تكرر نفس المعلومة.
        - اكتب البطاقات بنفس لغة الملف.
        - أعطني النتيجة كملف نصي باسم cards.txt، وإن لم تستطع فاكتبها في كتلة نص واحدة.
        """, """
        Make study flashcards from the attached file.
        Rules:
        - One card per line, in this form: Question | Answer
        - No numbering, no headings, and no text before or after the cards.
        - Don't use the | character inside a question or an answer.
        - If an answer needs more than one line, write <br> instead of a line break.
        - Keep questions short and clear, and answers brief (one or two sentences).
        - Cover every important idea in the file, without repeating the same fact.
        - Write the cards in the same language as the file.
        - Give me the result as a text file named cards.txt; if you can't, put it in a single text block.
        """)
    }

    private static let numbering = try! NSRegularExpression(pattern: "^\\s*(?:\\d{1,4}[.)\\-]|[-*•▪●])\\s+")
    private static let brTag = try! NSRegularExpression(pattern: "<br\\s*/?>", options: .caseInsensitive)
    private static let tags = try! NSRegularExpression(pattern: "<[^>]{1,40}>")
    private static let headerWords: Set<String> = [
        "question", "answer", "front", "back", "q", "a", "السؤال", "الجواب", "سؤال", "جواب", "الوجه", "الظهر",
    ]

    private static func sub(_ re: NSRegularExpression, _ s: String, _ with: String) -> String {
        re.stringByReplacingMatches(in: s, range: NSRange(s.startIndex..., in: s), withTemplate: with)
    }

    static func clean(_ s: String) -> String {
        var t = s.trimmingCharacters(in: .whitespaces)
        if t.count >= 2 && t.hasPrefix("\"") && t.hasSuffix("\"") {
            t = String(t.dropFirst().dropLast()).replacingOccurrences(of: "\"\"", with: "\"")
        }
        t = sub(brTag, t, "\n")
        t = sub(tags, t, "")
        t = t.replacingOccurrences(of: "&nbsp;", with: " ").replacingOccurrences(of: "&lt;", with: "<")
            .replacingOccurrences(of: "&gt;", with: ">").replacingOccurrences(of: "&quot;", with: "\"")
            .replacingOccurrences(of: "&amp;", with: "&")
            .replacingOccurrences(of: "**", with: "")   // **عريض** من الذكاء الاصطناعي
        return t.components(separatedBy: "\n").map { $0.trimmingCharacters(in: .whitespaces) }
            .joined(separator: "\n").trimmingCharacters(in: .whitespacesAndNewlines)
    }

    /// سطر CSV بعلامات تنصيص (فاصلة أو فاصلة منقوطة).
    static func csvSplit(_ line: String) -> [String] {
        let chars = Array(line)
        let sep: Character = chars.filter { $0 == ";" }.count > chars.filter { $0 == "," }.count ? ";" : ","
        var out: [String] = []
        var cur = ""
        var quoted = false
        var i = 0
        while i < chars.count {
            let ch = chars[i]
            if ch == "\"" && quoted && i + 1 < chars.count && chars[i + 1] == "\"" { cur.append("\""); i += 1 }
            else if ch == "\"" { quoted.toggle() }
            else if ch == sep && !quoted { out.append(cur); cur = "" }
            else { cur.append(ch) }
            i += 1
        }
        out.append(cur)
        return out
    }

    private static func splitFirst(_ s: String, _ c: Character) -> [String] {
        guard let i = s.firstIndex(of: c) else { return [s] }
        return [String(s[..<i]), String(s[s.index(after: i)...])]
    }

    static func parse(_ text: String) -> Parsed {
        var cards: [(String, String)] = []
        var skipped = 0
        var t = text
        if t.hasPrefix("\u{FEFF}") { t.removeFirst() }
        t = t.replacingOccurrences(of: "\r\n", with: "\n").replacingOccurrences(of: "\r", with: "\n")
        for raw in t.components(separatedBy: "\n") {
            let line = raw.trimmingCharacters(in: .whitespaces)
            if line.isEmpty || line.hasPrefix("```") || line.hasPrefix("#") { continue }
            // سطر فاصل في جداول Markdown (|---|---|)
            if line.allSatisfy({ "|-: ".contains($0) }) { continue }
            var l = sub(numbering, line, "")
            // جدول Markdown: | سؤال | جواب |
            if l.hasPrefix("|") && l.hasSuffix("|") && l.count > 2 { l = String(l.dropFirst().dropLast()) }
            var parts: [String]? = nil
            if l.contains("|") { parts = splitFirst(l, "|") }
            else if l.contains("\t") { let p = l.components(separatedBy: "\t"); if p.count >= 2 { parts = [p[0], p[1]] } }
            else if l.hasPrefix("\"") { let p = csvSplit(l); if p.count >= 2 { parts = [p[0], p[1]] } }
            else if l.contains(";") { parts = splitFirst(l, ";") }
            guard let ps = parts else { skipped += 1; continue }
            let f = clean(ps[0])
            var backRaw = ps[1]
            if backRaw.hasSuffix("|") { backRaw.removeLast() }
            let b = clean(backRaw)
            if f.isEmpty || b.isEmpty { skipped += 1; continue }
            // صف العناوين (السؤال | الجواب) لا يُعدّ بطاقة
            if cards.isEmpty && headerWords.contains(f.lowercased()) && headerWords.contains(b.lowercased()) { continue }
            cards.append((f, b))
        }
        return Parsed(cards: cards, skipped: skipped)
    }

    /// يقرأ ملفًا نصيًا (حتى 5MB) بترميز UTF-8 أو UTF-16.
    static func read(_ url: URL) -> String? {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        guard var data = try? Data(contentsOf: url) else { return nil }
        if data.count > 5 * 1024 * 1024 { data = data.prefix(5 * 1024 * 1024) }
        let b = [UInt8](data.prefix(2))
        if b.count == 2 && b[0] == 0xFF && b[1] == 0xFE { return String(data: data, encoding: .utf16LittleEndian) }
        if b.count == 2 && b[0] == 0xFE && b[1] == 0xFF { return String(data: data, encoding: .utf16BigEndian) }
        return String(data: data, encoding: .utf8) ?? String(decoding: data, as: UTF8.self)
    }

    static func key(_ f: String, _ b: String) -> String {
        f.trimmingCharacters(in: .whitespacesAndNewlines) + "\u{0}" + b.trimmingCharacters(in: .whitespacesAndNewlines)
    }
}
