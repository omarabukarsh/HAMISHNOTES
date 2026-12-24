import Foundation

// لغات الواجهة. العربية والإنجليزية مكتوبتان عند كل نص: L("عربي", "English")، وبقية اللغات في ملفات
// Resources/lang/<لغة>.json (وللأدوات Resources/langw) مفتاحها النص الإنجليزي، والقيم المتغيرة فيه {1} و{2}…
// نص بلا ترجمة يظهر بالإنجليزية.

enum AppLang: String, CaseIterable {
    /// الرمز بحرفين (pt لا pt-BR).
    var code2: String { self == .pt ? "pt" : rawValue }

    case ar, en, id, de, es, fr, pt = "pt-BR", tr

    /// اسم اللغة بلغتها (في قائمة الإعدادات).
    var title: String {
        switch self {
        case .ar: return "العربية"
        case .en: return "English"
        case .id: return "Bahasa Indonesia"
        case .de: return "Deutsch"
        case .es: return "Español"
        case .fr: return "Français"
        case .pt: return "Português (Brasil)"
        case .tr: return "Türkçe"
        }
    }

    /// أول لغة من لغات الجهاز بترتيبها موجودة عندنا، وإلا الإنجليزية.
    static func device(_ preferred: [String] = Locale.preferredLanguages) -> AppLang {
        for p in preferred {
            let code = p.lowercased().split(whereSeparator: { $0 == "-" || $0 == "_" }).first.map(String.init) ?? ""
            // «in» رمز الإندونيسية القديم
            if let l = AppLang.allCases.first(where: { $0.rawValue.split(separator: "-")[0] == (code == "in" ? "id" : code) }) { return l }
        }
        return .en
    }
}

/// لغة الواجهة الآن. تُختار من الإعدادات.
enum I18n {
    static var lang: AppLang = .ar { didSet { if lang != oldValue { table = load(lang) } } }

    /// كل اللغات غير العربية تُكتب من اليسار إلى اليمين (اتجاه الواجهة يتبع هذا).
    static var english: Bool { lang != .ar }

    static var locale: Locale { Locale(identifier: lang == .pt ? "pt_BR" : lang.rawValue) }

    /// ترجمات اللغة الحالية (تُقرأ من الملف مرة واحدة عند اختيارها).
    private static var table: [String: String] = [:]

    /// اللغة في الأدوات كما كتبها التطبيق (النسخ السابقة كتبت عربي/إنجليزي فقط).
    static func readWidget(_ d: UserDefaults?) {
        lang = d?.string(forKey: "w_lang").flatMap(AppLang.init) ?? (d?.bool(forKey: "w_en") == true ? .en : .ar)
    }

    static func load(_ l: AppLang) -> [String: String] {
        guard l != .ar, l != .en,
              let u = Bundle.main.url(forResource: l.rawValue, withExtension: "json", subdirectory: "lang")
                ?? Bundle.main.url(forResource: l.rawValue, withExtension: "json", subdirectory: "langw"),
              let d = try? Data(contentsOf: u) else { return [:] }
        return (try? JSONDecoder().decode([String: String].self, from: d)) ?? [:]
    }

    /// النص بلغة الواجهة (غير العربية).
    /// [ar]: يميّز معنيين لهما نص إنجليزي واحد (المفتاح في الملف «الإنجليزي¦العربي»).
    static func text(_ k: LText, _ ar: String = "") -> String {
        if lang == .en || lang == .ar { return k.plain }
        guard let t = (k.args.isEmpty && !ar.isEmpty ? table[k.key + "¦" + ar] : nil) ?? table[k.key] else { return k.plain }
        return fill(t, k.args, zeroIsOne: lang == .fr || lang == .pt)
    }

    /// يضع القيم مكان {1} و{2}…، و{1|day|days} المفرد أو الجمع حسب القيمة الأولى.
    static func fill(_ t: String, _ args: [String], zeroIsOne: Bool = false) -> String {
        if args.isEmpty { return t }
        var out = "", rest = Substring(t)
        while let i = rest.firstIndex(of: "{") {
            out += rest[..<i]
            let after = rest[rest.index(after: i)...]
            if let j = after.firstIndex(of: "}"), let n = Int(after[..<j]), args.indices.contains(n - 1) {
                out += args[n - 1]
                rest = after[after.index(after: j)...]
            } else if let j = after.firstIndex(of: "}"), case let p = after[..<j].split(separator: "|", omittingEmptySubsequences: false),
                      p.count == 3, let n = Int(p[0]), args.indices.contains(n - 1) {
                let v = args[n - 1]
                out += v == "1" || (zeroIsOne && v == "0") ? p[1] : p[2]
                rest = after[after.index(after: j)...]
            } else {
                out += "{"
                rest = after
            }
        }
        return out + rest
    }
}

/// نص إنجليزي يُستعمل مفتاحًا للترجمة: القيم المتغيرة فيه تُحفظ منفصلة عن الكلام.
struct LText: ExpressibleByStringInterpolation {
    let key: String
    let args: [String]
    let plain: String

    init(stringLiteral value: String) { key = value; args = []; plain = value }
    init(stringInterpolation s: StringInterpolation) { key = s.key; args = s.args; plain = s.key.contains("|") ? I18n.fill(s.key, s.args) : s.plain }
    /// قالب جاهز بقيمه: LText("{1|day|days}", "3").
    init(_ key: String, _ args: String...) { self.key = key; self.args = args; plain = I18n.fill(key, args) }

    struct StringInterpolation: StringInterpolationProtocol {
        var key = "", args: [String] = [], plain = ""
        init(literalCapacity: Int, interpolationCount: Int) {
            key.reserveCapacity(literalCapacity + 3 * interpolationCount)
            plain.reserveCapacity(literalCapacity + 8 * interpolationCount)
        }
        mutating func appendLiteral(_ s: String) { key += s; plain += s }
        mutating func appendInterpolation<T>(_ v: T) {
            let s = String(describing: v)
            args.append(s)
            key += "{\(args.count)}"
            plain += s
        }
    }
}
