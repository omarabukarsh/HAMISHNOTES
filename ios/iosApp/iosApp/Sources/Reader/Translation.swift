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

    /// اسم اللغة كما يكتبه أهلها.
    static func native(_ code: String) -> String {
        let l = Locale(identifier: code == "tl" ? "fil" : code)
        return (l.localizedString(forLanguageCode: code == "tl" ? "fil" : code) ?? code).capitalized(with: l)
    }

    /// ترتيب القائمة وبحثها: المختارة أولًا ثم أبجديًا بلغة التطبيق.
    static func rows(_ all: [String], picked: String?, query: String, only: Set<String>?) -> [String] {
        let l = I18n.locale, q = query.trimmingCharacters(in: .whitespaces)
        func has(_ s: String) -> Bool { s.range(of: q, options: [.caseInsensitive, .diacriticInsensitive]) != nil }
        return all.filter { only?.contains($0) ?? true }
            .filter { q.isEmpty || has(name($0)) || has(native($0)) }
            .map { ($0, name($0)) }
            .sorted { a, b in
                if (a.0 == picked) != (b.0 == picked) { return a.0 == picked }
                return a.1.compare(b.1, locale: l) == .orderedAscending
            }
            .map { $0.0 }
    }

    /// رمز Apple إلى رمز المحرك (الصينية والنرويجية والفلبينية مختلفة).
    static func code(_ apple: String) -> String? {
        let c = apple.lowercased().split(separator: "-").first.map(String.init) ?? ""
        let m = ["nb": "no", "nn": "no", "fil": "tl", "iw": "he", "in": "id"][c] ?? c
        return all.contains(m) ? m : nil
    }

    /// لغة النص، أو nil إن لم تُعرف فيختارها المستخدم.
    static func detect(_ text: String) -> String? {
        let r = NLLanguageRecognizer()
        r.processString(String(text.prefix(2000)))
        return pick(text, r.languageHypotheses(withMaximum: 4).map { ($0.key.rawValue, $0.value) })
    }

    /// الاختصارات والعبارات القصيرة تُضلّل المكتبة: ما لم تكن واثقة فالنص بحروف إنجليزية فقط إنجليزي، والعربي عربي.
    static func pick(_ text: String, _ guesses: [(String, Double)]) -> String? {
        let letters = text.filter(\.isLetter)
        guard !letters.isEmpty else { return nil }
        let top = guesses.compactMap { g in code(g.0).map { ($0, g.1) } }.max { $0.1 < $1.1 }
        let sure = letters.count >= 12 && (top?.1 ?? 0) >= 0.8
        if TranslateText.arabic(text) { return sure && (top?.0 == "fa" || top?.0 == "ur") ? top?.0 : "ar" }
        if sure { return top?.0 }
        if letters.allSatisfy(\.isASCII) { return "en" }
        return top.flatMap { $0.1 >= 0.5 ? $0.0 : nil }
    }

    /// لغة الترجمة لنص لغته source: المختارة؛ والنص الذي هو بها أصلًا يُترجم إلى الإنجليزية، والإنجليزي إلى لغة التطبيق.
    static func target(chosen: String, source: String?, app: String) -> String {
        if source != chosen { return chosen }
        if chosen != "en" { return "en" }
        return app != "en" ? app : "ar"
    }

    /// لغة الترجمة قبل أن يختارها المستخدم: لغة التطبيق، وللإنجليزية العربية.
    static func standard(_ app: String) -> String { app == "en" ? "ar" : app }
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

    static func arabic(_ t: String) -> Bool {
        t.unicodeScalars.filter { (0x600...0x6FF).contains($0.value) }.count * 2 >= t.filter(\.isLetter).count
    }

    /// اتجاه النص من أول حرف فيه.
    static func rtl(_ t: String) -> Bool {
        guard let c = t.unicodeScalars.first(where: { $0.properties.isAlphabetic }) else { return !I18n.english }
        return (0x590...0x8FF).contains(c.value) || (0xFB1D...0xFEFC).contains(c.value)
    }

    /// قواعد فك الاختصارات الشائعة في المحاضرات (i.e، e.g، vit، pt، dx…).
    private static let rules: [(String, String)] = [
        (#"\(?\bi\.\s?e\.?,?\)?(?=\s)"#, ". That is,"),
        (#"\be\.\s?g\.?,?(?=\s)"#, "for example,"),
        (#"\bvs\.?(?=\s)"#, "versus"),
        (#"\betc\.?(?=\s|$)"#, "and so on"),
        (#"\bapprox\.?(?=\s)"#, "approximately"),
        (#"\bvits?\.?(?=\s)"#, "vitamin"),
        (#"\bw/o\b"#, "without"),
        (#"\bw/(?=\s)"#, "with"),
        (#"\bwith out\b"#, "without"),
        (#"\ba prolong\b"#, "a prolonged"),
        (#"\bpts\b"#, "patients"),
        (#"\bpt\b"#, "patient"),
        (#"\bdx\b"#, "diagnosis"),
        (#"\btx\b"#, "treatment"),
        (#"\bhx\b"#, "history"),
        (#"\bsx\b"#, "symptoms"),
        (#"\bb/c\b"#, "because"),
        (#"\bdec\.?(?=\s)"#, "decreased"),
        (#"\binc\.?(?=\s)"#, "increased")
    ]

    /// تهيئة فقرة إنجليزية قبل الترجمة: فك الاختصارات ثم تقسيمها إلى جمل،
    /// لأن الترجمة على الجهاز تخطئ كثيرًا مع الاختصارات والجمل الطويلة.
    static func prepare(_ line: String) -> [String] {
        if arabic(line) { return [line] }
        func sub(_ s: String, _ re: String, _ rep: String) -> String {
            s.replacingOccurrences(of: re, with: rep, options: [.regularExpression, .caseInsensitive])
        }
        var t = sub(line, #"\s+"#, " ").trimmingCharacters(in: .whitespaces)
        for (re, rep) in rules { t = sub(t, re, rep) }
        t = sub(sub(sub(t, #"\s*\.\s*\.\s*"#, ". "), #"^\.\s*"#, ""), #"\s+\."#, ".")
        // «vitamin k» ← «vitamin K»
        while let r = t.range(of: #"\bvitamin [a-z]\b"#, options: .regularExpression) {
            t.replaceSubrange(r, with: t[r].dropLast() + t[r].suffix(1).uppercased())
        }
        return sub(t, #"(?<=[.!?;])\s+"#, "\n").components(separatedBy: "\n").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
    }

    private static func bullet(_ l: String) -> Bool {
        if let c = l.first, "•-–—*·▪◦●○□■".contains(c) { return true }
        return l.range(of: #"^[\(]?[0-9٠-٩a-zA-Z]{1,2}[\.\)\-:]\s"#, options: .regularExpression) != nil
    }
}

enum TranslateError: Error { case unavailable, download, failed }

/// محرك الترجمة. الأخطاء تُرمى.
protocol Translating {
    /// رموز اللغات الجاهزة على الجهاز (الإنجليزية مضمّنة).
    func downloaded() -> Set<String>
    func download(_ lang: String) async throws
    func translate(_ text: String, from: String, to: String) async throws -> String
}

/// حالة نافذة الترجمة: النص وترجمته، وكلاهما يُعدَّل. تعديل المستخدم للترجمة لا يُستبدل إلا بطلبه،
/// ولكل لغة ترجمتها وتعديلها ما دامت النافذة مفتوحة. المستند نفسه لا يتغير.
@MainActor final class TranslateState: ObservableObject {
    /// ترجمة إلى لغة: نصها، وهل عدّلها المستخدم، والنص واللغة اللذان تُرجم منهما.
    struct Out: Equatable {
        var text: String
        var edited: Bool
        let source: String
        let from: String
    }

    enum Problem { case download, failed, premium, language, unavailable }

    let original: String
    @Published private(set) var source: String
    @Published private(set) var from: String?
    @Published private(set) var to: String
    @Published private var outs: [String: Out] = [:]
    /// اللغة التي تُنزَّل الآن.
    @Published private(set) var downloading: String?
    @Published private(set) var busy = false
    @Published private(set) var problem: Problem?
    /// الترجمة المعدّلة التي استُبدلت بطلب المستخدم، للتراجع.
    @Published private(set) var replaced: Out?

    private let engine: Translating
    private let chosen: String
    private let app: String
    private let pause: Double
    /// يُسأل قبل كل ترجمة: هل ما زالت الميزة متاحة.
    private let allowed: @MainActor () -> Bool
    private var fromPicked = false
    private var toPicked = false
    private(set) var job: Task<Void, Never>?

    init(_ text: String, engine: Translating, chosen: String, app: String, pause: Double = 0.7, allowed: @escaping @MainActor () -> Bool = { true }) {
        original = text
        source = text
        to = chosen
        self.engine = engine
        self.chosen = chosen
        self.app = app
        self.pause = pause
        self.allowed = allowed
        run(0)
    }

    deinit { job?.cancel() }

    var out: Out? { outs[to] }
    /// تغيّر النص أو لغته بعد أن عدّل المستخدم الترجمة: تبقى كما هي حتى يطلب غيرها.
    var outdated: Bool { out.map { $0.edited && !fresh($0) } ?? false }
    var canRestore: Bool { source != original }
    /// لا يُنسخ ما لا يطابق النص المكتوب، إلا تعديل المستخدم.
    var canCopy: Bool {
        out.map { !$0.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && ($0.edited || (!busy && fresh($0))) } ?? false
    }
    /// ما يغيّر شكل النافذة (لحركتها).
    var look: [String] {
        [canRestore ? "r" : "", busy ? "b" : "", downloading ?? "", problem.map { "\($0)" } ?? "", outdated ? "o" : "", replaced == nil ? "" : "u", out == nil ? "" : to]
    }

    private func fresh(_ o: Out) -> Bool { o.source == source && o.from == from }

    func editSource(_ t: String) {
        guard t != source else { return }
        source = t
        replaced = nil
        refresh(pause)
    }

    func restore() {
        source = original
        replaced = nil
        refresh(0)
    }

    func editOut(_ t: String) {
        guard var o = out, t != o.text else { return }
        o.text = t
        o.edited = true
        outs[to] = o
        replaced = nil
        // ترجمة كانت تتحدث: ما كتبه المستخدم أولى
        job?.cancel()
        settle()
    }

    func pickFrom(_ lang: String) {
        fromPicked = true
        from = lang
        if to == lang { to = TranslateLang.target(chosen: chosen, source: lang, app: app) }
        replaced = nil
        refresh(0)
    }

    func pickTo(_ lang: String) {
        guard lang != to else { return }
        toPicked = true
        to = lang
        replaced = nil
        refresh(0)
    }

    /// «ترجم من جديد»: يستبدل تعديل المستخدم بترجمة النص الحالي، ويمكن التراجع.
    func again() { run(0, replacing: out.flatMap { $0.edited ? $0 : nil }) }

    func undo() {
        guard let o = replaced else { return }
        job?.cancel()
        settle()
        outs[to] = o
        replaced = nil
    }

    func retry() { run(0) }

    private func settle() {
        busy = false
        downloading = nil
        problem = nil
    }

    private func fail(_ p: Problem) {
        settle()
        problem = p
    }

    private func refresh(_ wait: Double) {
        if let o = out, o.edited || (fresh(o) && fromPicked) {
            job?.cancel()
            settle()
        } else {
            run(wait)
        }
    }

    private func run(_ wait: Double, replacing: Out? = nil) {
        job?.cancel()
        settle()
        guard !source.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            outs[to] = nil
            return
        }
        busy = true
        job = Task { [weak self] in
            if wait > 0 { try? await Task.sleep(nanoseconds: UInt64(wait * 1e9)) }
            guard !Task.isCancelled else { return }
            await self?.work(replacing)
        }
    }

    private func work(_ replacing: Out?) async {
        let text = source
        if !fromPicked {
            from = TranslateLang.detect(text)
            if !toPicked { to = TranslateLang.target(chosen: chosen, source: from, app: app) }
            else if to == from { to = TranslateLang.target(chosen: to, source: from, app: app) }
        }
        guard let f = from else { return fail(.language) }
        if let have = out, replacing == nil, have.edited || fresh(have) { return settle() }
        let t = to
        do {
            let ready = engine.downloaded()
            for l in [f, t] where l != "en" && !ready.contains(l) {
                downloading = l
                try await engine.download(l)
                if Task.isCancelled { return }
            }
            downloading = nil
            guard allowed() else { return fail(.premium) }
            let r = try await engine.translate(text, from: f, to: t)
            if Task.isCancelled { return }
            outs[t] = Out(text: r, edited: false, source: text, from: f)
            replaced = replacing
            settle()
        } catch {
            if Task.isCancelled { return }
            switch error as? TranslateError {
            case .download?: fail(.download)
            case .unavailable?: fail(.unavailable)
            default: fail(.failed)
            }
        }
    }
}

enum TranslateEngine {
    /// المستعمل الآن (اللقطات والاختبارات تضع بديلًا: المحاكي بلا مكتبة ML Kit).
    static var current: Translating = MLKitTranslator()
    /// تفصيل آخر خطأ تنزيل (لفحص المحرك).
    fileprivate(set) static var lastError = ""

    #if TEST_PREMIUM
    /// فحص المحرك الحقيقي داخل ملف IPA في المحاكي (.github/ios-launch.sh): يترجم جملتين ويكتب النتيجة في السجل.
    static func selfTest() {
        guard ProcessInfo.processInfo.arguments.contains("-translateCheck") else { return }
        Task {
            let e = current
            for (a, b, s) in [("en", "ar", "The kidney filters the blood."), ("ar", "de", "الكلية تنقي الدم.")] {
                do {
                    for l in [a, b] where l != "en" && !e.downloaded().contains(l) { try await e.download(l) }
                    print("TRANSLATE-CHECK \(a)>\(b) ok: \(try await e.translate(s, from: a, to: b)) ready: \(e.downloaded().sorted())")
                } catch { print("TRANSLATE-CHECK \(a)>\(b) failed: \(error) \(lastError)") }
            }
            print("TRANSLATE-CHECK end")
            fflush(stdout)
        }
    }
    #endif
}

/// ترجمة على الجهاز بـ ML Kit: حزمة كل لغة تُنزَّل مرة واحدة، والإنجليزية مضمّنة.
struct MLKitTranslator: Translating {
    #if canImport(MLKitTranslate)
    func downloaded() -> Set<String> {
        Set(ModelManager.modelManager().downloadedTranslateModels.map { $0.language.rawValue }).union(["en"])
    }

    /// مترجم من الإنجليزية (المضمّنة) إلى اللغة: ينزّل حزمتها وحدها.
    func download(_ lang: String) async throws {
        let t = Self.translator("en", lang)
        try await withCheckedThrowingContinuation { (c: CheckedContinuation<Void, Error>) in
            t.downloadModelIfNeeded(with: ModelDownloadConditions(allowsCellularAccess: true, allowsBackgroundDownloading: false)) { e in
                // المترجم يبقى حيًّا حتى ينتهي التنزيل
                withExtendedLifetime(t) {
                    if let e {
                        TranslateEngine.lastError = "\(e as NSError)"
                        c.resume(throwing: TranslateError.download)
                    } else { c.resume() }
                }
            }
        }
    }

    func translate(_ text: String, from: String, to: String) async throws -> String {
        let t = Self.translator(from, to)
        var out: [String] = []
        // فقرة فقرة، والأسطر الفارغة تبقى مكانها
        for line in text.components(separatedBy: "\n") {
            var parts: [String] = []
            for p in from == "en" ? TranslateText.prepare(line) : [line] where !p.trimmingCharacters(in: .whitespaces).isEmpty {
                try Task.checkCancellation()
                parts.append(try await withCheckedThrowingContinuation { c in
                    t.translate(p) { s, _ in
                        if let s { c.resume(returning: s) } else { c.resume(throwing: TranslateError.failed) }
                    }
                })
            }
            out.append(parts.joined(separator: " "))
        }
        return out.joined(separator: "\n")
    }

    private static func translator(_ from: String, _ to: String) -> Translator {
        Translator.translator(options: TranslatorOptions(sourceLanguage: TranslateLanguage(rawValue: from), targetLanguage: TranslateLanguage(rawValue: to)))
    }
    #else
    func downloaded() -> Set<String> { ["en"] }
    func download(_ lang: String) async throws { throw TranslateError.unavailable }
    func translate(_ text: String, from: String, to: String) async throws -> String { throw TranslateError.unavailable }
    #endif
}
