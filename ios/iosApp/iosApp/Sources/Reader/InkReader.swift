import Foundation
import CoreGraphics
#if canImport(MLKitDigitalInkRecognition)
import MLKitDigitalInkRecognition
import MLKitCommon
#endif

// قراءة خط اليد من حركة القلم نفسها بمحرك Google ML Kit Digital Ink (نفس محرك نسخة أندرويد):
// أدق من قراءة صورة الكتابة، خاصة في الخط العربي المتصل. حزمة كل لغة تُنزَّل مرة واحدة (نحو 20 ميغابايت)
// ثم تعمل دون إنترنت. حتى تجهز الحزمة (أو في بناء المحاكي بلا ML Kit) تُستعمل قراءة Vision.

enum InkReader {
    /// المحرك مضمَّن في هذا البناء.
    static var available: Bool {
        #if canImport(MLKitDigitalInkRecognition)
        return true
        #else
        return false
        #endif
    }

    /// lang: 0 عربي، 1 إنجليزي، 2 كلاهما (تُختار اللغة لكل سطر من اتجاه الكتابة).
    static func tags(_ lang: Int) -> [String] { lang == 0 ? ["ar"] : (lang == 1 ? ["en-US"] : ["ar", "en-US"]) }

    private static var warned = false

    /// كل حزم اللغة جاهزة الآن (بلا بدء تنزيل).
    static func isReady(_ lang: Int) -> Bool {
        #if canImport(MLKitDigitalInkRecognition)
        lock.lock(); defer { lock.unlock() }
        return tags(lang).allSatisfy { recognizers[$0] != nil }
        #else
        return false
        #endif
    }

    /// يبدأ تنزيل حزم اللغات إن لم تكن موجودة.
    static func prefetch(_ lang: Int) {
        #if canImport(MLKitDigitalInkRecognition)
        for t in tags(lang) { _ = ensure(t) }
        #endif
    }

    /// الخطوط المقروءة بإحداثيات نسبية لعرض الصفحة، ومعها أصولها (رقم الخط = ترتيب كتابته).
    static func inks(_ strokes: [InkStroke], pageW: CGFloat) -> (src: [InkStroke], ink: [HwInk]) {
        let ok = strokes.filter(HandwritingWords.eligible)
        // الوقت معروف لكل الخطوط: هو الترتيب الحقيقي للكتابة (بعد نقل أو لصق)
        let src = ok.allSatisfy { $0.t > 0 } ? ok.enumerated().sorted { ($0.element.t, $0.offset) < ($1.element.t, $1.offset) }.map { $0.element } : ok
        let w = max(1, pageW)
        let ink = src.enumerated().map { i, s in HwInk(id: i, pts: s.pts.map { CGPoint(x: $0.x / w, y: $0.y / w) }) }
        return (src, ink)
    }

    // ---------------------------------------------------------------- القراءة

    /// أسطر النص، أو nil إن لم يكن المحرك جاهزًا (فيُستعمل Vision).
    static func readLines(_ strokes: [InkStroke], lang: Int, pageW: CGFloat = 600) async -> [String]? {
        guard let ws = await words(strokes, pageW: pageW, lang: lang) else { return nil }
        let texts = text(ws)
        // قراءات السطر الأخرى: من قراءات كلماته
        for l in texts where !l.isEmpty { noteLine(l) }
        return texts
    }

    /// الكلمات المقروءة نصًا: سطرًا سطرًا، بلا نقطة التعداد المرسومة.
    static func text(_ words: [OcrWord]) -> [String] {
        var out: [String] = []
        var line = Int.min
        for w in words where w.text != "•" {
            if w.line == line { out[out.count - 1] += " " + w.text } else { out.append(w.text); line = w.line }
        }
        return out
    }

    private static func noteLine(_ line: String) {
        let ws = line.split(separator: " ").map(String.init)
        let alts = ws.map { ReadAlts.of($0) }
        let n = alts.map { $0.count }.max() ?? 0
        guard n > 0, ws.count > 1 else { return }
        ReadAlts.note(line, (0..<min(6, n)).map { k in
            zip(ws, alts).map { w, a in k < a.count ? a[k] : w }.joined(separator: " ")
        })
    }

    /// كلمات خط اليد بإحداثيات نسبية لعرض الصفحة، أو nil إن لم يكن المحرك جاهزًا.
    static func words(_ strokes: [InkStroke], pageW: CGFloat, lang: Int) async -> [OcrWord]? {
        let (src, ink) = inks(strokes, pageW: pageW)
        let lines = HandwritingLayout.lines(ink, lang: lang, defaultRtl: !I18n.english)
        guard !lines.isEmpty else { return [] }
        var out: [OcrWord] = []
        // ما سبق من الكلام باللغة نفسها يعين القارئ على الكلمة التالية
        var said: [String: String] = [:]
        for (li, line) in lines.enumerated() {
            let all = line.runs.flatMap { $0.words }
            guard !all.isEmpty else { continue }
            let height = all.map { $0.b }.max()! - all.map { $0.t }.min()!
            if let b = line.bullet { out.append(HandwritingLayout.toWord(b, "•", li)) }
            func read(_ ws: [HandwritingLayout.Word], _ tag: String, _ pre: String) async -> [String]? {
                let ids = ws.flatMap { $0.strokes.map { $0.id } }
                let wide = ws.map { $0.r }.max()! - ws.map { $0.l }.min()!
                return await candidates(ids.map { src[$0] }, tag: tag, area: CGSize(width: wide * pageW, height: height * pageW), pre: pre)
            }
            for r in line.runs {
                var run = r
                var tag = run.rtl ? "ar" : "en-US"
                guard var cands = await read(run.words, tag, said[tag] ?? "") else { return nil }
                // كلمة إنجليزية قُرئت بقارئ العربية: حروفها لاتينية فقط، فتُقرأ من جديد من اليسار لليمين
                if run.rtl && HandwritingLayout.latinOnly(cands.first) {
                    var ltr = HandwritingLayout.Run(words: run.words.sorted { $0.l < $1.l }, rtl: false)
                    for i in ltr.words.indices { ltr.words[i].rtl = false }
                    if let again = await read(ltr.words, "en-US", said["en-US"] ?? ""), !again.isEmpty {
                        run = ltr
                        tag = "en-US"
                        cands = again
                    }
                }
                let best = cands.first ?? ""
                if !best.isEmpty { said[tag] = String(best.suffix(20)) + " " }
                if let pairs = HandwritingLayout.assign(run, best) {
                    for (j, p) in pairs.enumerated() {
                        out.append(HandwritingLayout.toWord(p.0, p.1, li))
                        // بديل الكلمة j: كلمتها في كل قراءة أخرى لها نفس عدد الكلمات
                        var alts: [String] = []
                        for c in cands.dropFirst() {
                            let tk = c.split(whereSeparator: { $0.isWhitespace }).map(String.init)
                            if tk.count == pairs.count && tk[j] != p.1 && !alts.contains(tk[j]) { alts.append(tk[j]) }
                        }
                        ReadAlts.note(p.1, Array(alts.prefix(4)))
                    }
                } else {
                    // عدد الكلمات لم يطابق: تُقرأ كل كلمة وحدها في مكانها
                    for w in run.words {
                        guard let cs = await read([w], tag, "") else { return nil }
                        guard let s = cs.first, !s.isEmpty else { continue }
                        out.append(HandwritingLayout.toWord(w, s, li))
                        ReadAlts.note(s, Array(cs.dropFirst().filter { !$0.contains(" ") }.prefix(4)))
                    }
                }
            }
        }
        return out
    }

    /// ينتظر حتى تجهز حزم اللغة (تنزيل بدأ أو سيبدأ حين يعود الاتصال).
    static func awaitReady(_ lang: Int, tries: Int) async -> Bool {
        #if canImport(MLKitDigitalInkRecognition)
        for _ in 0..<tries {
            if tags(lang).map({ ensure($0) }).allSatisfy({ $0 }) { return true }
            try? await Task.sleep(nanoseconds: 5_000_000_000)
            if Task.isCancelled { return false }
        }
        return tags(lang).map { ensure($0) }.allSatisfy { $0 }
        #else
        return false
        #endif
    }

    #if canImport(MLKitDigitalInkRecognition)
    private static var models: [String: DigitalInkRecognitionModel] = [:]
    private static var recognizers: [String: DigitalInkRecognizer] = [:]
    /// وقت بدء تنزيل كل حزمة: إن لم تجهز بعد دقيقتين (انقطع الاتصال مثلًا) يُعاد طلبها.
    private static var downloading: [String: Date] = [:]
    private static let lock = NSLock()

    /// النموذج جاهز للاستعمال؛ وإلا يبدأ تنزيله ويعيد false.
    private static func ensure(_ tag: String) -> Bool {
        lock.lock(); defer { lock.unlock() }
        if models[tag] == nil {
            guard let id = DigitalInkRecognitionModelIdentifier(forLanguageTag: tag) else { return false }
            models[tag] = DigitalInkRecognitionModel(modelIdentifier: id)
        }
        guard let m = models[tag] else { return false }
        let mm = ModelManager.modelManager()
        if mm.isModelDownloaded(m) {
            if recognizers[tag] == nil { recognizers[tag] = DigitalInkRecognizer.digitalInkRecognizer(options: DigitalInkRecognizerOptions(model: m)) }
            return true
        }
        if downloading[tag].map({ Date().timeIntervalSince($0) > 120 }) ?? true {
            downloading[tag] = Date()
            _ = mm.download(m, conditions: ModelDownloadConditions(allowsCellularAccess: true, allowsBackgroundDownloading: true))
            DispatchQueue.main.async {
                if !warned {
                    warned = true
                    AppController.shared.say(.done, L("تُنزَّل حزمة قراءة خط اليد (مرة واحدة)، وحتى تجهز تُستعمل القراءة العادية", "Downloading the handwriting pack (once); until it's ready, standard reading is used"))
                }
            }
        }
        return false
    }

    private static func recognizer(_ tag: String) -> DigitalInkRecognizer? {
        lock.lock(); defer { lock.unlock() }
        return recognizers[tag]
    }

    /// قراءات القارئ مرتبة من الأرجح، أو nil إن لم تجهز حزمة اللغة.
    private static func candidates(_ src: [InkStroke], tag: String, area: CGSize, pre: String) async -> [String]? {
        guard ensure(tag), let r = recognizer(tag) else { return nil }
        // ترتيب الخطوط ووقت كل نقطة كما كُتبت (المحرك يستفيد من ترتيب الكتابة)
        let strokes: [Stroke] = src.enumerated().map { si, s in
            let base = s.t > 0 ? Int(s.t) : si * 1000
            let pts = InkErase.samples(s, step: 2).enumerated().map { i, q in
                StrokePoint(x: Float(q.x), y: Float(q.y), t: base + i * 8)
            }
            return Stroke(points: pts)
        }.filter { !$0.points.isEmpty }
        guard !strokes.isEmpty else { return [] }
        let ink = Ink(strokes: strokes)
        // مقاس منطقة الكتابة يساعد القارئ على تمييز الحروف الكبيرة من الصغيرة
        let ctx = DigitalInkRecognitionContext(preContext: pre, writingArea: WritingArea(width: Float(max(1, area.width)), height: Float(max(1, area.height))))
        return await withCheckedContinuation { cont in
            r.recognize(ink: ink, context: ctx) { result, _ in
                var out: [String] = []
                for c in result?.candidates ?? [] {
                    let s = c.text.trimmingCharacters(in: .whitespacesAndNewlines)
                    if !s.isEmpty && !out.contains(s) { out.append(s) }
                }
                cont.resume(returning: out)
            }
        }
    }
    #else
    private static func candidates(_ src: [InkStroke], tag: String, area: CGSize, pre: String) async -> [String]? { nil }
    #endif
}

/// القراءات الأخرى التي اقترحها قارئ خط اليد لكل سطر (لتصحيح كلمة بنقرة بعد التحويل).
enum ReadAlts {
    private static var map: [String: [String]] = [:]
    private static var order: [String] = []
    private static let lock = NSLock()

    static func note(_ text: String, _ others: [String]) {
        let key = text.trimmingCharacters(in: .whitespacesAndNewlines)
        let list = others.map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty && $0 != key }
        guard !key.isEmpty, !list.isEmpty else { return }
        lock.lock(); defer { lock.unlock() }
        if map[key] == nil { order.append(key) }
        map[key] = list
        if order.count > 300 { map.removeValue(forKey: order.removeFirst()) }
    }

    static func of(_ text: String) -> [String] {
        lock.lock(); defer { lock.unlock() }
        return map[text.trimmingCharacters(in: .whitespacesAndNewlines)] ?? []
    }

    /// قراءات أخرى لكل كلمة في السطر (من القراءات التي لها عدد الكلمات نفسه).
    static func wordAlts(_ line: String) -> [[String]] {
        let ws = line.split(whereSeparator: { $0.isWhitespace }).map(String.init)
        var out = Array(repeating: [String](), count: ws.count)
        for alt in of(line) {
            let a = alt.split(whereSeparator: { $0.isWhitespace }).map(String.init)
            guard a.count == ws.count else { continue }
            for i in ws.indices where a[i] != ws[i] && !out[i].contains(a[i]) { out[i].append(a[i]) }
        }
        return out
    }
}
