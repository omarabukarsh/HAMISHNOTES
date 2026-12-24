import Foundation
import NaturalLanguage
#if canImport(MLKitTranslate)
import MLKitTranslate
import MLKitCommon
#endif

// الترجمة على الجهاز بمحرك Google ML Kit (محرك نسخة أندرويد نفسه، 59 لغة، ويعمل على iPadOS 17.4):
// حزمة كل لغة (نحو 30 ميغابايت) تُنزَّل مرة واحدة ثم تعمل دون إنترنت، ولا يخرج النص من الجهاز.
// ترجمة Apple داخل نافذة خاصة تحتاج iPadOS 18 ولغاتها أقل، لذلك لا تُستعمل.

enum TranslateLang {
    static let all = ["af", "ar", "be", "bg", "bn", "ca", "cs", "cy", "da", "de", "el", "en", "eo", "es", "et", "fa", "fi", "fr", "ga", "gl",
                      "gu", "he", "hi", "hr", "ht", "hu", "id", "is", "it", "ja", "ka", "kn", "ko", "lt", "lv", "mk", "mr", "ms", "mt", "nl",
                      "no", "pl", "pt", "ro", "ru", "sk", "sl", "sq", "sv", "sw", "ta", "te", "th", "tl", "tr", "uk", "ur", "vi", "zh"]

    static let rtl: Set<String> = ["ar", "fa", "he", "ur"]

    /// اسم اللغة بلغة الواجهة.
    static func name(_ code: String) -> String {
        let l = I18n.locale
        return (l.localizedString(forLanguageCode: code == "tl" ? "fil" : code) ?? code).capitalized(with: l)
    }

    /// مرتبة بأسمائها في لغة الواجهة.
    static func sorted() -> [String] {
        let l = I18n.locale
        return all.map { ($0, name($0)) }.sorted { $0.1.compare($1.1, locale: l) == .orderedAscending }.map { $0.0 }
    }

    /// رمز Apple إلى رمز المحرك (الصينية والنرويجية والفلبينية مختلفة).
    static func code(_ apple: String) -> String? {
        let c = apple.lowercased().split(separator: "-").first.map(String.init) ?? ""
        let m = ["nb": "no", "nn": "no", "fil": "tl", "iw": "he", "in": "id"][c] ?? c
        return all.contains(m) ? m : nil
    }

    /// لغة النص، أو nil إن لم تتضح.
    static func detect(_ text: String) -> String? {
        let r = NLLanguageRecognizer()
        r.processString(String(text.prefix(2000)))
        guard let l = r.dominantLanguage, l != .undetermined else { return nil }
        return code(l.rawValue)
    }

    /// اللغة المختارة في الإعدادات (والافتراضية لغة الواجهة). نص بلغة الهدف نفسها يُترجم إلى الإنجليزية، والإنجليزي إلى العربية.
    static func target(chosen: String, source: String?) -> String {
        guard source == chosen else { return chosen }
        return chosen == "en" ? "ar" : "en"
    }
}

/// النص كما يحتاجه المترجم: أسطر الصفحة المقطوعة في منتصف الجملة تُوصل، والقوائم والفقرات تبقى أسطرًا.
enum TranslateText {
    static func paragraphs(_ text: String) -> String {
        var out: [String] = []
        var open = false
        for raw in text.replacingOccurrences(of: "\r", with: "\n").components(separatedBy: "\n") {
            let l = raw.trimmingCharacters(in: .whitespaces)
            if l.isEmpty {
                if let last = out.last, !last.isEmpty { out.append("") }
                open = false
                continue
            }
            if open, !bullet(l) { out[out.count - 1] += " " + l } else { out.append(l) }
            open = !(l.last.map { ".!?؟:؛。！？".contains($0) } ?? false)
        }
        while out.last == "" { out.removeLast() }
        return out.joined(separator: "\n")
    }

    private static func bullet(_ l: String) -> Bool {
        if let c = l.first, "•-–—*·▪◦●○□■".contains(c) { return true }
        return l.range(of: #"^[\(]?[0-9٠-٩a-zA-Z]{1,2}[\.\)\-:]\s"#, options: .regularExpression) != nil
    }
}

/// حالة نافذة الترجمة، بلا واجهة ولا محرك (لتُختبر وحدها).
/// تعديل الأصل يحدّث الترجمة بعد توقف قصير؛ وترجمة عدّلها المستخدم بيده لا تُستبدل إلا بطلبه.
struct TranslateState: Equatable {
    let original: String
    private(set) var source: String
    private(set) var result = ""
    /// المستخدم عدّل الترجمة بيده.
    private(set) var manual = false
    /// الأصل تغيّر بعد آخر ترجمة.
    private(set) var stale = true

    init(_ text: String) { original = text; source = text }

    var changed: Bool { source != original }
    /// هل تُطلب ترجمة تلقائية الآن؟
    var wantsAuto: Bool { stale && !manual }
    /// «ترجم من جديد»: حين تكون الترجمة معدّلة بيد المستخدم.
    var offersAgain: Bool { manual }

    mutating func editSource(_ s: String) {
        guard s != source else { return }
        source = s
        stale = true
    }

    mutating func editResult(_ s: String) {
        guard s != result else { return }
        result = s
        manual = true
    }

    mutating func restore() { editSource(original) }

    /// طلب صريح (ترجم من جديد، أو لغة أخرى): يستبدل تعديل المستخدم.
    mutating func again() { manual = false; stale = true }

    /// وصلت ترجمة النص text: تُهمل إن تغيّر الأصل بعدها أو عدّل المستخدم الترجمة أثناءها.
    mutating func arrived(_ s: String, for text: String) {
        guard text == source, !manual else { return }
        result = s
        stale = false
    }
}

enum TranslateError: Error { case unavailable, download, failed }

/// المحرك: يترجم فقرة فقرة (الأسطر الفارغة تبقى مكانها).
enum TranslateEngine {
    /// بديل للقطات والاختبارات في المحاكي (لا مكتبة ML Kit فيه).
    static var fake: ((String, String, String) async -> String)?

    /// تفصيل آخر خطأ تنزيل (لفحص المحرك).
    private(set) static var lastError = ""

    static func ready(_ from: String, _ to: String) -> Bool {
        #if canImport(MLKitTranslate)
        if fake != nil { return true }
        let have = Set(ModelManager.modelManager().downloadedTranslateModels.map { $0.language.rawValue })
        // الإنجليزية مضمّنة في المكتبة
        return [from, to].allSatisfy { $0 == "en" || have.contains($0) }
        #else
        return true
        #endif
    }

    static func translate(_ text: String, from: String, to: String) async throws -> String {
        if from == to { return text }
        if let f = fake { return await f(text, from, to) }
        #if canImport(MLKitTranslate)
        let t = Translator.translator(options: TranslatorOptions(sourceLanguage: TranslateLanguage(rawValue: from), targetLanguage: TranslateLanguage(rawValue: to)))
        try await withCheckedThrowingContinuation { (c: CheckedContinuation<Void, Error>) in
            t.downloadModelIfNeeded(with: ModelDownloadConditions(allowsCellularAccess: true, allowsBackgroundDownloading: false)) { e in
                if let e { lastError = "\(e as NSError)" }
                if e == nil { c.resume() } else { c.resume(throwing: TranslateError.download) }
            }
        }
        var out: [String] = []
        for line in text.components(separatedBy: "\n") {
            try Task.checkCancellation()
            if line.trimmingCharacters(in: .whitespaces).isEmpty { out.append(""); continue }
            let r: String = try await withCheckedThrowingContinuation { c in
                t.translate(line) { s, _ in
                    if let s { c.resume(returning: s) } else { c.resume(throwing: TranslateError.failed) }
                }
            }
            out.append(r)
        }
        return out.joined(separator: "\n")
        #else
        throw TranslateError.unavailable
        #endif
    }

    #if TEST_PREMIUM
    /// فحص المحرك الحقيقي داخل ملف IPA في المحاكي (.github/ios-launch.sh): يترجم جملتين ويكتب النتيجة في السجل.
    static func selfTest() {
        guard ProcessInfo.processInfo.arguments.contains("-translateCheck") else { return }
        Task {
            for (a, b, s) in [("en", "ar", "The kidney filters the blood."), ("ar", "de", "الكلية تنقي الدم.")] {
                do { print("TRANSLATE-CHECK \(a)>\(b) ok: \(try await translate(s, from: a, to: b))") } catch { print("TRANSLATE-CHECK \(a)>\(b) failed: \(error) \(lastError)") }
            }
            print("TRANSLATE-CHECK end")
            fflush(stdout)
        }
    }
    #endif
}
