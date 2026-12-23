import Foundation

/// نص الملف العربي قد يكون تالفًا من أصله وإن بدت الصفحة سليمة: كلمة مقطوعة («الم ارجع»)، أو حروف حلّت محل غيرها
/// («الخبٌر» و«عمى» بدل «على»)، أو رموز بلا معنى. هنا يُكشف ذلك، وتُوصل الكلمات المقطوعة؛ والباقي يُقرأ من صورة الصفحة.
enum ArabicLayer {
    private static func letter(_ u: Unicode.Scalar) -> Bool { (0x0620...0x064A).contains(u.value) && u.value != 0x0640 }
    static func letters(_ s: String) -> Int { s.unicodeScalars.reduce(0) { $0 + (letter($1) ? 1 : 0) } }

    /// حروف نادرة أو في غير موضعها: علامة على جدول حروف خاطئ في خط الملف.
    private static let odd = rx("[\\uFFFD\\uE000-\\uF8FF\\u063B-\\u063F]|[\\u064C\\u064D](?=[\\u0621-\\u064A]{2})|[\\u063A-\\u064A]\\u0640*[ؽؾؿ]|^يف$")
    /// حرف سقط من خط الملف: تطويل كُتب ياءً («المشيييكلات»)، أو «ال» و«هذ» وحدهما.
    private static let missing = rx("([\\u0621-\\u064A])\\1\\1|^ال$|^هذ$")
    /// حروف لاتينية ورموز داخل الكلمة العربية («عA»، «اpqماية»)، أو «ى» في وسطها: خط بلا جدول حروف صحيح.
    private static let mixed = rx("[\\u0621-\\u064A][A-Za-z@$&%+^#=]|[A-Za-z@$&%+^#=][\\u0621-\\u064A]|ى[\\u0640\\u064B-\\u0652]*[\\u0621-\\u064A]")

    private static let common: Set<String> = Set(("من في على إلى الى أن ان عن التي الذي هذا هذه ما لا كان كانت أو او مع بين هو هي ثم كما كل قد لم بعد قبل ذلك تلك حيث إن " +
        "غير منها منه فيه فيها عند خلال أي هناك أكثر و").components(separatedBy: " "))

    private static let urduSet = Set("ٹڈڑںےہۓۂ".unicodeScalars)
    private static func urduIn(_ s: String) -> Bool { s.unicodeScalars.contains { urduSet.contains($0) } }

    /// أردية بخط نستعليق: قراءة الصور العربية لا تعرفه، فيبقى نص الملف.
    static func urdu(_ words: [OcrWord]) -> Bool {
        let ar = words.filter { letters($0.text) > 0 || urduIn($0.text) }
        return ar.count >= 12 && Double(ar.filter { urduIn($0.text) }.count) > 0.05 * Double(ar.count)
    }

    /// «لا» شكل واحد انقلب حرفاه: «اإلنجليزية» و«األول» و«مثاالً». لا كلمة عربية فيها ألفان ثم لام.
    private static let flipped = rx("ا([اأإآ])ل(?!ل)")
    private static let tanwinL = rx("(?<=[\\u0621-\\u064A])\\u064Bل(?![\\u0621-\\u0652])")
    private static let tanwin = rx("(?<=[\\u0621-\\u064A])([\\u064B-\\u064D])([\\u0621-\\u0626\\u0628-\\u064A])(?=ا?(?![\\u0621-\\u0652]))")
    private static let leading = rx("(?<![\\u0621-\\u0652])([\\u064E-\\u0652])([\\u0621-\\u064A])")

    /// علامة رُسمت قبل حرفها بحرف: «كثيًرا» و«شكًل» و«ُيقرأ». التنوين لا يأتي وسط الكلمة، والحركة لا تسبقها.
    private static func marks(_ s: String) -> String {
        if !s.unicodeScalars.contains(where: { (0x064B...0x0652).contains($0.value) }) { return s }
        return s.replacing(tanwinL, "لًا").replacing(tanwin, "$2$1").replacing(leading, "$2$1")
    }

    static func fix(_ word: String) -> String {
        let s = marks(word.replacing(flipped, "ال$1"))
        if !s.contains("هلل") { return s }
        // جمل تُخزّن رمزًا واحدًا (ﷺ ﷲ) فيعكس مستخرج النص حروفها
        let t = s.replacingOccurrences(of: "ملسو هيلع هللا ىلص", with: "صلى الله عليه وسلم")
        let map = ["هللا": "الله", "وهللا": "والله", "هلل": "لله", "وهلل": "ولله"]
        return t.components(separatedBy: " ").map { map[$0] ?? $0 }.joined(separator: " ")
    }

    private static func joins(_ u: Unicode.Scalar?) -> Bool {
        guard let u = u else { return false }
        return letter(u) || (0x064B...0x0652).contains(u.value) || u.value == 0x0640
    }

    /// جزآن من كلمة واحدة: لا فراغ مرئيًا بينهما في السطر نفسه.
    static func glued(_ right: OcrWord, _ left: OcrWord) -> Bool { right.line == left.line && touching(right, left) }

    private static func touching(_ right: OcrWord, _ left: OcrWord) -> Bool {
        let gap = right.l - left.r
        let h = min(right.b - right.t, left.b - left.t)
        if gap <= -0.35 * h || gap >= 0.12 * h { return false }
        let a = right.text.unicodeScalars, b = left.text.unicodeScalars
        // حرف وحده: يكفي أن يكون الفراغ أضيق بكثير من فراغ الكلمات
        let room: CGFloat = min(a.count, b.count) <= 2 ? 0.12 : 0.04
        return gap < room * h && joins(a.last) && joins(b.first)
    }

    /// خط تتلاصق فيه الكلمات كلها (نستعليق): الفراغ لا يدل على شيء.
    static func spaced(_ words: [OcrWord]) -> Bool {
        if urdu(words) { return false }
        var gaps: [CGFloat] = []
        for (_, l) in Dictionary(grouping: words.filter { letters($0.text) > 0 }, by: { $0.line }) {
            let s = l.sorted { $0.l < $1.l }
            for (p, q) in zip(s, s.dropFirst()) { gaps.append((q.l - p.r) / max(1e-6, q.b - q.t)) }
        }
        gaps.sort()
        return !gaps.isEmpty && gaps[gaps.count * 3 / 4] > 0.15
    }

    private static let inside = rx("(?<=[\\u0621-\\u0652])([0-9])\\1*(?=[\\u0621-\\u0652])")
    private static let stray = rx("(?<=[\\u0621-\\u0652])[0-9A-Za-z;](?![0-9A-Za-z;])|(?<![0-9A-Za-z;])[A-Za-z;](?=[\\u0621-\\u0652])")
    private static let before = rx("^[0-9](?=[\\u0621-\\u0652])")

    /// تطويل وحركات كُتبت أرقامًا ورموزًا («الثقافي77ة» و«معرفيا;») في ملفات وورد المحوّلة: لا رقم وسط كلمة عربية.
    private static func stretched(_ words: [OcrWord]) -> [OcrWord] {
        var fill: [String: Int] = [:]
        for w in words where letters(w.text) > 0 {
            for m in inside.matches(in: w.text, range: w.text.whole) { fill[m.texts(w.text)[1], default: 0] += 1 }
        }
        if !fill.values.contains(where: { $0 >= 3 }) { return words }
        return words.enumerated().map { i, w in
            if letters(w.text) == 0 { return w }
            var x = w
            x.text = w.text.replacing(inside, "").replacing(stray, "")
            // «تربوي|2ا»: قطعة ملاصقة لما قبلها، لا رقم مستقل
            if x.text.has(before) {
                var cut = x
                cut.text = String(x.text.dropFirst())
                if words.indices.contains(where: { $0 != i && glued(words[$0], cut) }) { x = cut }
            }
            return x
        }
    }

    /// يصل الكلمات المقطوعة، ويعيد الجمل المعكوسة. الصفحة السليمة تعود كما هي.
    static func repair(_ layer: [OcrWord]) -> [OcrWord] {
        if !layer.contains(where: { letters($0.text) > 0 }) { return layer }
        let words = stretched(layer)
        let join = spaced(words)
        var all: [OcrWord] = []
        for (_, l) in words.grouped({ $0.line }) {
            let fixed = l.map { w -> OcrWord in var x = w; x.text = fix(w.text); return x }
            if !join { all += fixed; continue }
            var out: [OcrWord] = []
            for w in fixed.sorted(by: { $0.r > $1.r }) {
                if var p = out.last, glued(p, w) {
                    p.text = (p.text + w.text).replacingOccurrences(of: "\u{0640}", with: "")
                    p.l = min(p.l, w.l); p.t = min(p.t, w.t); p.b = max(p.b, w.b)
                    out[out.count - 1] = p
                } else { out.append(w) }
            }
            all += out.count == fixed.count ? fixed : out.sorted { $0.l < $1.l }
        }
        return join ? across(all) : all
    }

    /// «با|لعلوم»: قطعتا كلمة وُزّعتا على سطرين لأن في العمود المجاور سطرًا أعلى قليلًا.
    private static func across(_ words: [OcrWord]) -> [OcrWord] {
        var out = words
        var i = 0
        while i < out.count {
            let p = out[i]
            let h = p.b - p.t
            let k = letters(p.text) == 0 ? nil : out.firstIndex { q in
                if q.line == p.line || abs(q.t - p.t) >= 0.08 * h || abs(q.b - p.b) >= 0.08 * h { return false }
                let gap = p.l - q.r
                return gap < 0.03 * h && gap > -0.1 * h && touching(p, q)
            }
            guard let k = k else { i += 1; continue }
            out[i].text = p.text + out[k].text
            out[i].l = min(p.l, out[k].l)
            out.remove(at: k)
            if k < i { i -= 1 }
        }
        return out
    }

    private static func share(_ ar: [OcrWord], _ re: NSRegularExpression) -> Double { Double(ar.filter { $0.text.has(re) }.count) / Double(max(1, ar.count)) }

    /// حروف مستحيلة في كلمات كثيرة: تالف بلا حاجة إلى مقارنة بالصورة.
    static func damaged(_ words: [OcrWord]) -> Bool {
        let ar = words.filter { letters($0.text) > 0 }
        if ar.count >= 12 && share(ar, odd) > 0.05 { return true }
        if ar.count < 40 { return false }
        // «في» كلها «ف»: الياء الأخيرة ساقطة من خط الملف
        return share(ar, mixed) > 0.06 || share(ar, missing) > 0.025 || (ar.filter { $0.text == "ف" }.count >= 2 && !ar.contains { $0.text == "في" })
    }

    /// هل يستحق نص الصفحة العربي مقارنته بصورتها؟ (كلمات موصولة مسبقًا)
    static func suspicious(_ words: [OcrWord]) -> Bool {
        let ar = words.filter { letters($0.text) > 0 }
        let n = Double(ar.count)
        if n < 12 { return false }
        let single = Double(ar.filter { $0.text.unicodeScalars.count == 1 && $0.text != "و" }.count)
        if share(ar, odd) > 0.03 || single > 0.1 * n { return true }
        let known = Double(ar.filter { common.contains(only($0.text)) }.count)
        return n >= 40 && known < 0.07 * n
    }

    private static func only(_ s: String) -> String {
        var v = String.UnicodeScalarView()
        for u in s.unicodeScalars where letter(u) { v.append(u) }
        return String(v)
    }

    private static let exactWord = rx("[\\p{Punct}،؛]*(و?[0-9][0-9.,/%:-]*[\\u0621-\\u064A/]{0,6}|[A-Za-z][A-Za-z'.@-]*)[\\p{Punct}،؛]*")

    /// رقم أو كلمة إنجليزية في ملف حروفه العربية تالفة: نصها وموضعها في الملف صحيحان.
    static func exact(_ s: String) -> Bool { s.matches(exactWord) }

    private static let measured = rx("^(\\D*[0-9][0-9.,/%:-]*?)([\\u0621-\\u064A][\\u0621-\\u064A/]*)(.*)$")

    /// «308.1م» ووحدتها في الصورة «مم»: الرقم من الملف والوحدة من الصورة.
    static func unit(_ s: String, _ seen: String) -> String {
        guard let g = s.groups(measured) else { return s }
        var v = String.UnicodeScalarView()
        for u in seen.unicodeScalars where (0x0621...0x064A).contains(u.value) || u == "/" { v.append(u) }
        var got = String(v)
        if g[1].hasPrefix("و") && got.hasPrefix("و") { got.removeFirst() }
        return got.hasPrefix(g[2]) && got.count <= g[2].count + 2 ? g[1] + got + g[3] : s
    }

    private static let thisWord = rx("^([وفبلك]?)هذ[.،]?$")

    /// «هذه» تسقط هاؤها الأخيرة.
    static func whole(_ s: String) -> String { s.replacing(thisWord, "$1هذه") }

    private static func plain(_ s: String) -> [UInt32] {
        s.precomposedStringWithCompatibilityMapping.unicodeScalars.compactMap { u in
            switch u {
            case "أ", "إ", "آ", "ٱ": return 0x0627
            case "ى", "ی": return 0x064A
            case "ة": return 0x0647
            case "ک": return 0x0643
            default: return letter(u) ? u.value : nil
            }
        }
    }

    /// تشابه حروف سطرين من 0 إلى 1، بلا مسافات ولا تشكيل.
    static func similar(_ a: String, _ b: String) -> CGFloat {
        let x = plain(a), y = plain(b)
        if x.isEmpty || y.isEmpty { return 0 }
        return 1 - CGFloat(editDistance(x, y)) / CGFloat(max(x.count, y.count))
    }
}

/// أقل عدد تعديلات يحوّل x إلى y.
func editDistance<T: Equatable>(_ x: [T], _ y: [T]) -> Int {
    if x.isEmpty || y.isEmpty { return max(x.count, y.count) }
    var p = Array(0...y.count)
    for i in 1...x.count {
        var c = [Int](repeating: 0, count: y.count + 1)
        c[0] = i
        for j in 1...y.count { c[j] = min(c[j - 1] + 1, p[j] + 1, p[j - 1] + (x[i - 1] == y[j - 1] ? 0 : 1)) }
        p = c
    }
    return p[y.count]
}
