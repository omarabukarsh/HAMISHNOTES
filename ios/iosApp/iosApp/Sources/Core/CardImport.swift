import Foundation

/// استيراد بطاقات من ملف نصي يصنعه الذكاء الاصطناعي (أو Anki أو Excel):
/// كل سطر بطاقة «السؤال | الجواب»، ويُقبل أيضًا Tab والفاصلة المنقوطة وCSV بعلامات تنصيص.
enum CardImport {
    struct Parsed: Equatable {
        var cards: [(String, String)]
        var skipped: Int
        /// جُمعت أسطر مكسورة (نص لُفّ في منتصف الجمل).
        var joined = false
        var raw = ""
        static func == (a: Parsed, b: Parsed) -> Bool {
            a.skipped == b.skipped && a.cards.map { $0.0 + "\u{0}" + $0.1 } == b.cards.map { $0.0 + "\u{0}" + $0.1 }
        }
    }

    /// الموجّه مع عدد البطاقات المطلوب (0 = يختار الذكاء الاصطناعي حسب الملف).
    static func prompt(count: Int) -> String {
        let p = prompt()
        guard count > 0 else { return p }
        return p.replacingOccurrences(of: "- غطِّ كل الأفكار المهمة في الملف، ولا تكرر نفس المعلومة.",
                                      with: "- اصنع \(count) بطاقة بالضبط، واختر أهم الأفكار في الملف، ولا تكرر نفس المعلومة.")
            .replacingOccurrences(of: "- Cover every important idea in the file, without repeating the same fact.",
                                  with: "- Make exactly \(count) cards. Pick the most important ideas in the file, without repeating the same fact.")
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

    /// سطر يُتجاهل: فارغ، أو سياج كود، أو عنوان، أو فاصل جدول Markdown.
    private static func ignorable(_ line: String) -> Bool {
        line.isEmpty || line.hasPrefix("```") || line.hasPrefix("#") || line.allSatisfy({ "|-: ".contains($0) })
    }

    private static let terminal = try! NSRegularExpression(pattern: "[.!?؟。…:)\\]\"'”»0-9%]$")
    private static let sentenceEnd = try! NSRegularExpression(pattern: "[.!?؟。…]\\s+(?=\\S)")

    private static func has(_ re: NSRegularExpression, _ s: String) -> Bool {
        re.firstMatch(in: s, range: NSRange(s.startIndex..., in: s)) != nil
    }

    private static func trimBars(_ s: String) -> String {
        var t = s.trimmingCharacters(in: .whitespaces)
        if t.hasPrefix("|") { t.removeFirst() }
        if t.hasSuffix("|") { t.removeLast() }
        return t.trimmingCharacters(in: .whitespaces)
    }

    /// ملف «مكسور الأسطر»: نص البطاقات لُفّ في منتصف الجمل (كل سطر يبدأ ببقية جملة السطر السابق).
    static func looksWrapped(_ lines: [String]) -> Bool {
        let withBar = lines.filter { trimBars($0).contains("|") }
        guard withBar.count >= 3 else { return false }
        let open = withBar.filter { l in
            var t = l.trimmingCharacters(in: .whitespaces)
            if t.hasSuffix("|") { t.removeLast() }
            let last = t.components(separatedBy: "|").last ?? ""
            return !has(terminal, clean(last))
        }.count
        let lower = withBar.filter { l in
            var t = sub(numbering, l, "").trimmingCharacters(in: .whitespaces)
            if t.hasPrefix("|") { t.removeFirst() }
            return clean(t).first?.isLowercase == true
        }.count
        let bare = lines.filter { !$0.contains("|") }.count
        return (bare > 0 && open > 0) || (open * 4 >= withBar.count && lower * 4 >= withBar.count)
    }

    /// الأسطر المكسورة: يُجمع النص ثم يُقسم عند |، وكل مقطع بين فاصلين فيه جواب بطاقة ثم سؤال التالية،
    /// يُفصلان عند آخر نهاية جملة (أو آخر سطر). nil إن لم يصلح هذا التقسيم.
    static func parseWrapped(_ lines: [String]) -> [(String, String)]? {
        let stream = lines.map { trimBars(sub(numbering, $0, "")) }.joined(separator: "\n")
        let segs = stream.components(separatedBy: "|").map { $0.trimmingCharacters(in: .whitespaces) }
        guard segs.count >= 3 else { return nil }
        var out: [(String, String)] = []
        var q = segs[0]
        for k in 1..<segs.count {
            let seg = segs[k]
            if k == segs.count - 1 { out.append((q, seg)); break }
            let ns = seg as NSString
            if let m = sentenceEnd.matches(in: seg, range: NSRange(location: 0, length: ns.length)).last {
                out.append((q, ns.substring(to: m.range.location + 1)))
                q = ns.substring(from: m.range.location + m.range.length)
            } else {
                let nl = ns.range(of: "\n", options: .backwards).location
                guard nl != NSNotFound, nl > 0 else { return nil }
                out.append((q, ns.substring(to: nl)))
                q = ns.substring(from: nl + 1)
            }
        }
        let cards = out.map { (clean($0.0.replacingOccurrences(of: "\n", with: " ")), clean($0.1.replacingOccurrences(of: "\n", with: " "))) }
        if cards.contains(where: { $0.0.isEmpty || $0.1.isEmpty }) { return nil }
        return cards
    }

    private static func isHeader(_ line: String) -> Bool {
        let w = line.components(separatedBy: "|").map { clean($0).lowercased() }.filter { !$0.isEmpty }
        return w.count == 2 && w.allSatisfy { headerWords.contains($0) }
    }

    static func parse(_ text: String) -> Parsed {
        var cards: [(String, String)] = []
        var skipped = 0
        var t = text
        if t.hasPrefix("\u{FEFF}") { t.removeFirst() }
        t = t.replacingOccurrences(of: "\r\n", with: "\n").replacingOccurrences(of: "\r", with: "\n")
        let lines = t.components(separatedBy: "\n").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !ignorable($0) }
        var wrapped: [(String, String)]? = nil
        if looksWrapped(lines) {
            let body = lines.enumerated().filter { !($0.offset == 0 && isHeader($0.element)) }.map { $0.element }
            wrapped = parseWrapped(body)
        }
        for line in lines {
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
        // ملف بصيغ مختلطة (Tab و; وCSV) قد يبدو مكسور الأسطر: تُقدَّم القراءة سطرًا سطرًا إن وجدت بطاقات أكثر
        if let w = wrapped, w.count >= cards.count { return Parsed(cards: w, skipped: 0, joined: true, raw: text) }
        return Parsed(cards: cards, skipped: skipped, raw: text)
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

    /// نص مطبَّع للمقارنة (مسافات موحّدة، أحرف صغيرة).
    static func norm(_ s: String) -> String {
        s.lowercased().split(whereSeparator: { $0.isWhitespace }).joined(separator: " ")
    }

    /// بطاقات من استيراد سابق مكسور (نصها جزء من هذا الملف وليست من بطاقاته الصحيحة): تُستبدل.
    static func brokenFrom(_ raw: String, cards new: [(String, String)], existing: [Card]) -> [Card] {
        let stream = norm(sub(brTag, raw.replacingOccurrences(of: "|", with: " "), " "))
        guard !stream.isEmpty else { return [] }
        let good = Set(new.map { key($0.0, $0.1) })
        return existing.filter { c in
            guard !good.contains(key(c.front, c.back)) else { return false }
            let n = norm(c.front + " " + c.back)
            return n.count >= 12 && stream.contains(n)
        }
    }

    static func key(_ f: String, _ b: String) -> String {
        f.trimmingCharacters(in: .whitespacesAndNewlines) + "\u{0}" + b.trimmingCharacters(in: .whitespacesAndNewlines)
    }
}
