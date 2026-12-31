import Foundation
import UniformTypeIdentifiers

/// مشاركة مادة كاملة كملف واحد (CM341.hamish، وهو zip في داخله) بنفس صيغة أندرويد:
/// manifest.json ثم لكل مستند d/<رقم>/main (الأصل كما هو). مع «ما كتبته» تُضاف الكتابة بصيغة أندرويد
/// (ann.json وimages/) ومعها بيانات الآيباد وحبره (ios/) ليعود الملف هنا بلا فقد، وصور الأغلفة (c/).
/// لا يدخل فيه وقت القراءة ولا آخر صفحة ولا المفضلة.
enum SubjectPackage {
    static let ext = "hamish"
    static let format = "special-notebook-subject"
    static let manifestName = "manifest.json"
    static let type = UTType(exportedAs: "com.specialnotebooks.app.subject", conformingTo: .zip)

    /// ما يُشارك مع الملفات من عمل المستخدم.
    struct Parts: Equatable {
        var writing = true, highlights = true, summaries = true, maps = true, cards = true, exam = true, covers = true
        static let none = Parts(writing: false, highlights: false, summaries: false, maps: false, cards: false, exam: false, covers: false)
        static let total = 7
        var count: Int { [writing, highlights, summaries, maps, cards, exam, covers].filter { $0 }.count }
        var any: Bool { count > 0 }
        /// هل تُكتب بيانات المستند (الكتابة والتظليل والملخصات)؟
        var ann: Bool { writing || highlights || summaries }
        var fullAnn: Bool { writing && highlights && summaries }
    }

    struct Stats: Equatable {
        var filesOnly = 0, filesAll = 0, folders = 0, locked = 0
        var bytesFiles: Int64 = 0, bytesAll: Int64 = 0
        var cards = 0
        var hasExam = false
    }

    /// ملف مادة فُتح: ننتظر تأكيد المستخدم (وإن وُجدت مادة بالاسم نفسه: مادة جديدة أم دمج، وهل تُضاف بطاقاتها).
    struct Pending: Identifiable, Equatable {
        let id = UUID()
        let url: URL
        let subject: String
        let count: Int
        var cards = 0
        var folders = 0
        var conflict: Bool { AppController.shared.folders.contains(subject) }
        static func == (a: Pending, b: Pending) -> Bool { a.id == b.id }
    }

    private static var app: AppController { AppController.shared }
    private static var repo: Repository { Repository.shared }

    // ---------------------------------------------------------------- التصدير

    static func docs(_ list: [DocEntry], _ scope: String, maps: Bool, unlocked: Set<String>) -> [DocEntry] {
        list.filter { inFolder($0.folder, scope) && (!$0.locked || unlocked.contains($0.id)) && (maps || !$0.isMap) }
    }

    private static func dirSize(_ u: URL) -> Int64 {
        guard let en = FileManager.default.enumerator(at: u, includingPropertiesForKeys: [.fileSizeKey]) else { return 0 }
        var n: Int64 = 0
        for case let f as URL in en { n += Int64((try? f.resourceValues(forKeys: [.fileSizeKey]))?.fileSize ?? 0) }
        return n
    }

    /// المجلدات الداخلية في النطاق (والمجلد نفسه إن كان مجلدًا داخل مادة).
    static func sectionsIn(_ scope: String) -> [String] {
        app.sections.filter { $0.hasPrefix(scope + "/") || ($0 == scope && scope.contains("/")) }
    }

    static func stats(_ scope: String) -> Stats {
        let list = app.library
        var s = Stats()
        let files = docs(list, scope, maps: false, unlocked: app.unlocked)
        let all = docs(list, scope, maps: true, unlocked: app.unlocked)
        s.filesOnly = files.count
        s.filesAll = all.count
        s.folders = app.sections.filter { $0.hasPrefix(scope + "/") }.count
        s.locked = list.filter { inFolder($0.folder, scope) && $0.locked && !app.unlocked.contains($0.id) }.count
        s.bytesFiles = files.reduce(0) { $0 + repo.fileSize($1.id) }
        s.bytesAll = all.reduce(0) { $0 + dirSize(repo.dir($1.id)) }
        s.cards = app.cards.filter { inFolder($0.folder, scope) }.count
        s.hasExam = app.examDates[subjectOf(scope)] != nil
        return s
    }

    /// موعد الامتحان في الملف: رقم اليوم منذ 1970 كما في أندرويد. النسخ السابقة من تطبيق الآيباد كتبته بالمللي ثانية.
    static func examDay(_ n: NSNumber) -> Date {
        let v = n.doubleValue
        return v < 10_000_000 ? AppController.date(civilDay: Int(v)) : Date(timeIntervalSince1970: v / 1000)
    }

    static func safeName(_ name: String) -> String {
        let bad = CharacterSet(charactersIn: "\\/:*?\"<>|")
        let s = String(name.unicodeScalars.map { bad.contains($0) ? "-" : Character($0) }).trimmingCharacters(in: .whitespaces)
        return s.isEmpty ? "subject" : String(s.prefix(80))
    }

    /// «CM341.hamish» أو «CM341 - الفصل الأول.hamish».
    static func fileName(_ scope: String) -> String { safeName(scope.replacingOccurrences(of: "/", with: " - ")) + "." + ext }

    /// المسار داخل المادة («» = المادة نفسها).
    static func rel(_ subject: String, _ folder: String) -> String {
        folder == subject ? "" : (folder.hasPrefix(subject + "/") ? String(folder.dropFirst(subject.count + 1)) : "")
    }

    /// يحذف من بيانات المستند ما لم يُختر.
    static func filter(_ d: inout DocData, _ parts: Parts) {
        if !parts.writing {
            d.boxes = []; d.images = []; d.notes = []; d.tapes = []; d.bookmarks = []; d.fills = []; d.converted = []
        }
        if !parts.highlights { d.marks = []; d.summaryEdits = nil }
        if !parts.summaries {
            d.summaryEdits = nil
            // صور الملخص لا معنى لها دونه
            d.marks.removeAll { $0.image != nil }
            for i in d.marks.indices { d.marks[i].inSummary = false }
        }
        d.recordings = []
    }

    /// مرفقات المستند في الحزمة حسب الأجزاء المختارة.
    static func writingFiles(_ id: String, _ parts: Parts) -> [(name: String, data: Data)] {
        guard parts.ann else { return [] }
        if parts.fullAnn { return Exporter.writingFiles(id) ?? [] }
        return Exporter.writingFiles(id, filter: { filter(&$0, parts) }, ink: parts.writing) ?? []
    }

    /// يبني الحزمة في الخلفية ثم يتحقق منها؛ completion برابط الملف المؤقت، أو nil إن أُلغي أو تعذّر.
    /// scope: المادة أو مجلد داخلها. progress(النسبة، اسم المستند الحالي) على الخيط الرئيسي.
    /// fresh: يمسح ما بقي من مشاركة سابقة (عدة ملفات في مشاركة واحدة: الأول فقط).
    static func export(_ scope: String, parts: Parts, fresh: Bool = true, progress: @escaping (Double, String) -> Void,
                       cancelled: @escaping () -> Bool, completion: @escaping (URL?) -> Void) {
        app.flush()
        let subject = subjectOf(scope)
        let list = docs(app.library, scope, maps: parts.maps, unlocked: app.unlocked)
        guard !list.isEmpty else {
            app.say(.error, L("لا توجد ملفات هنا", "There are no files here"))
            completion(nil)
            return
        }
        let sections = sectionsIn(scope).map { rel(subject, $0) }.filter { !$0.isEmpty }
        let exam = parts.exam ? app.examDates[subject].map { Int64($0) } : nil
        let examTime = parts.exam ? app.examTimes[subject] : nil
        let cards = parts.cards ? app.cards.filter { inFolder($0.folder, scope) } : []
        let folder = scope == subject ? "" : rel(subject, scope)
        DispatchQueue.global(qos: .userInitiated).async {
            let dir = FileManager.default.temporaryDirectory.appendingPathComponent("share-subject", isDirectory: true)
            if fresh { try? FileManager.default.removeItem(at: dir) }
            try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
            let url = freeURL(dir, fileName(scope))
            var failure: String? = nil
            var wasCancelled = false
            do {
                let n = try write(to: url, subject: subject, folder: folder, docs: list, sections: sections, exam: exam, examTime: examTime, cards: cards, parts: parts,
                                  progress: { i, f in
                                      let name = list[min(i, list.count - 1)].name
                                      DispatchQueue.main.async { progress(f * 0.85, name) }
                                  }, cancelled: cancelled)
                DispatchQueue.main.async { progress(0.85, L("التحقق من الملف…", "Checking the file…")) }
                // التحقق: كل ملف داخل الحزمة يُقرأ من جديد ويُطابق CRC
                failure = verify(url, expected: n, cancelled: cancelled) { f in
                    DispatchQueue.main.async { progress(0.85 + f * 0.15, L("التحقق من الملف…", "Checking the file…")) }
                }
            } catch is Zip.Cancelled {
                wasCancelled = true
            } catch {
                failure = reason(error)
            }
            if wasCancelled || failure != nil { try? FileManager.default.removeItem(at: url) }
            DispatchQueue.main.async {
                if wasCancelled { app.say(.tip, L("أُلغيت المشاركة", "Sharing was cancelled")) }
                else if let f = failure { app.say(.error, L("تعذر تجهيز ملف الموضوع", "Could not prepare the topic file") + f) }
                completion(wasCancelled || failure != nil ? nil : url)
            }
        }
    }

    /// اسم غير مستعمل في المجلد: «CM341 (2).hamish».
    static func freeURL(_ dir: URL, _ name: String) -> URL {
        var u = dir.appendingPathComponent(name)
        let stem = u.deletingPathExtension().lastPathComponent, x = u.pathExtension
        var n = 2
        while FileManager.default.fileExists(atPath: u.path) {
            u = dir.appendingPathComponent("\(stem) (\(n)).\(x)")
            n += 1
        }
        return u
    }

    /// ملف لكل مجلد واحدًا بعد واحد، ثم المستندات المحددة وحدها (PDF قابل للتعديل). nil = أُلغي أو تعذّر.
    static func exportAll(_ scopes: [String], docs: [DocEntry], progress: @escaping (Double, String) -> Void,
                          cancelled: @escaping () -> Bool, completion: @escaping ([URL]?) -> Void) {
        let total = Double(max(1, scopes.count + docs.count))
        var urls: [URL] = []
        func step(_ i: Int) {
            if i < scopes.count {
                let name = leafOf(scopes[i])
                export(scopes[i], parts: Parts(), fresh: i == 0, progress: { f, _ in progress((Double(i) + f) / total, name) }, cancelled: cancelled) { u in
                    guard let u else { return completion(nil) }
                    urls.append(u)
                    step(i + 1)
                }
                return
            }
            guard !docs.isEmpty else { return completion(urls) }
            DispatchQueue.global(qos: .userInitiated).async {
                var failed = 0
                let done = urls
                var more: [URL] = []
                for (k, d) in docs.enumerated() where !cancelled() {
                    DispatchQueue.main.async { progress(Double(scopes.count + k) / total, d.name) }
                    if let u = Exporter.editablePDF(d.id, name: d.name) ?? Exporter.annotatedPDF(d.id, name: d.name) {
                        // مستندان بالاسم نفسه: لكل ملف اسمه
                        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("share-subject", isDirectory: true)
                        let to = freeURL(dir, u.lastPathComponent)
                        more.append((try? FileManager.default.moveItem(at: u, to: to)) != nil ? to : u)
                    } else { failed += 1 }
                }
                let out = done + more, bad = failed
                DispatchQueue.main.async {
                    if cancelled() {
                        app.say(.tip, L("أُلغيت المشاركة", "Sharing was cancelled"))
                        return completion(nil)
                    }
                    if bad > 0 { app.say(.error, L("تعذر تجهيز \(bad) من الملفات", "Could not prepare \(bad) of the files")) }
                    completion(out)
                }
            }
        }
        step(0)
    }

    /// سبب مختصر يظهر في رسالة الخطأ.
    static func reason(_ e: Error) -> String {
        let ns = e as NSError
        if ns.domain == NSCocoaErrorDomain && [NSFileWriteOutOfSpaceError, 640].contains(ns.code) {
            return L(" (لا توجد مساحة كافية)", " (not enough storage)")
        }
        if e is Zip.Broken { return L(" (الملف ناقص أو تالف)", " (the file is incomplete or damaged)") }
        if ns.domain == NSCocoaErrorDomain && ns.code == NSFileReadNoPermissionError { return L(" (لا توجد صلاحية لقراءة الملف)", " (no permission to read the file)") }
        if ns.domain == NSCocoaErrorDomain && [NSFileNoSuchFileError, NSFileReadNoSuchFileError].contains(ns.code) { return L(" (الملف غير موجود)", " (file not found)") }
        return " (" + String(ns.localizedDescription.prefix(80)) + ")"
    }

    /// يقرأ الحزمة كاملة بعد كتابتها؛ nil = سليمة، وإلا سبب الخطأ.
    static func verify(_ url: URL, expected: Int, cancelled: (() -> Bool)? = nil, progress: ((Double) -> Void)? = nil) -> String? {
        guard let z = try? Zip.Reader(url: url) else { return L(" (فهرس الملف لم يُكتب)", " (the file index wasn’t written)") }
        guard z.entries.count == expected else {
            return L(" (كُتب \(z.entries.count) من \(expected) ملفًا)", " (\(z.entries.count) of \(expected) entries written)")
        }
        for (i, e) in z.entries.enumerated() {
            if cancelled?() == true { return L(" (أُلغي)", " (cancelled)") }
            do { try z.read(e) { _ in } } catch {
                return L(" (ملف تالف بعد الحفظ: \(e.name))", " (damaged after saving: \(e.name))")
            }
            progress?(Double(i + 1) / Double(z.entries.count))
        }
        return nil
    }

    /// ملف اختاره المستخدم: نسخة مؤقتة (الرابط قد لا يبقى متاحًا) ثم الفتح.
    static func openPicked(_ url: URL) {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        let tmp = FileManager.default.temporaryDirectory.appendingPathComponent("open-" + url.lastPathComponent)
        try? FileManager.default.removeItem(at: tmp)
        if (try? FileManager.default.copyItem(at: url, to: tmp)) != nil { open(tmp) } else { open(url) }
    }

    /// يكتب الحزمة ويعيد عدد الملفات داخلها. progress(رقم المستند، النسبة الكلية).
    @discardableResult
    static func write(to url: URL, subject: String, folder: String = "", docs list: [DocEntry], sections: [String], exam: Int64?, examTime: Int? = nil, cards: [Card],
                      parts: Parts, progress: ((Int, Double) -> Void)? = nil, cancelled: (() -> Bool)? = nil) throws -> Int {
        let z = try Zip.Writer(url: url)
        var count = 0
        do {
            var m: [String: Any] = [
                "format": format, "version": 1, "mode": parts.any ? "full" : "files",
                "subject": subject, "sections": sections, "docCards": parts.cards,
                "cards": cards.map { ["f": $0.front, "b": $0.back, "folder": rel(subject, $0.folder)] }
            ]
            if !folder.isEmpty { m["folder"] = folder }
            if let e = exam {
                m["exam"] = e
                if let t = examTime { m["examTime"] = t }
            }
            var docsJson: [[String: Any]] = []
            var writing: [[(name: String, data: Data)]] = []
            for e in list {
                let w = writingFiles(e.id, parts)
                writing.append(w)
                var o: [String: Any] = [
                    "name": e.name, "ext": "pdf", "folder": rel(subject, e.folder),
                    "size": repo.fileSize(e.id), "bytes": repo.fileSize(e.id) + w.reduce(0) { $0 + Int64($1.data.count) },
                    "pages": e.pageCount, "note": e.isNote, "map": e.isMap, "paper": e.paper
                ]
                if parts.covers {
                    // اللون بصيغة Int الموقَّعة كما يكتبه أندرويد
                    var cover: [String: Any] = ["color": Int64(Int32(bitPattern: e.coverColor)), "sticker": e.sticker, "style": e.coverStyle,
                                                "kind": e.coverKind, "image": e.coverImage, "flags": e.coverFlags, "page": e.coverPage]
                    // الملصقات بأماكنها (نسخة أقدم تقرأ «sticker» وحده: أولها)
                    if !e.stickers.isEmpty { cover["stickers"] = e.coverSpec.allStickers.map { $0.json } }
                    o["cover"] = cover
                }
                docsJson.append(o)
            }
            m["docs"] = docsJson
            try z.add(manifestName, data: try JSONSerialization.data(withJSONObject: m), compress: true)
            count += 1
            let total = Double(max(1, list.reduce(Int64(0)) { $0 + repo.fileSize($1.id) }))
            var done: Int64 = 0
            var covers = Set<String>()
            for (i, e) in list.enumerated() {
                if cancelled?() == true { throw Zip.Cancelled() }
                let p = "d/\(i)/"
                let base = done
                try z.add(p + "main", file: repo.pdfURL(e.id), progress: { n in
                    progress?(i, min(1, Double(base + n) / total))
                }, cancelled: cancelled)
                count += 1
                done += repo.fileSize(e.id)
                for f in writing[i] {
                    try z.add(p + packName(f.name), data: f.data, compress: f.name.hasSuffix(".json"))
                    count += 1
                }
                if parts.covers {
                    let names = [e.coverImage] + e.coverSpec.stickerFiles
                    for n in names where !n.isEmpty && covers.insert(n).inserted {
                        let cu = repo.coversDir.appendingPathComponent(n)
                        if FileManager.default.fileExists(atPath: cu.path) { try z.add("c/" + n, file: cu); count += 1 }
                    }
                }
                progress?(i, min(1, Double(done) / total))
            }
            try z.finish()
        } catch {
            z.abandon()
            throw error
        }
        return count
    }

    /// أسماء المرفقات الموحدة ← أسماء الحزمة (ann.json وimages/ لأندرويد، والباقي في ios/).
    static func packName(_ attachment: String) -> String {
        if attachment == EditablePDF.dataName { return "ann.json" }
        if attachment.hasPrefix(EditablePDF.imgPrefix) { return "images/" + attachment.dropFirst(EditablePDF.imgPrefix.count) }
        return "ios/" + attachment
    }

    static func attachmentName(_ packed: String) -> String? {
        if packed == "ann.json" { return EditablePDF.dataName }
        if packed.hasPrefix("images/") { return EditablePDF.imgPrefix + packed.dropFirst(7) }
        if packed.hasPrefix("ios/") { return String(packed.dropFirst(4)) }
        return nil
    }

    // ---------------------------------------------------------------- الاستيراد

    static func readManifest(_ url: URL) -> [String: Any]? {
        guard let z = try? Zip.Reader.open(url, tolerant: true), let e = z.entry(manifestName), let d = z.data(e, max: 8 * 1024 * 1024),
              let m = (try? JSONSerialization.jsonObject(with: d)) as? [String: Any],
              m["format"] as? String == format, m["docs"] is [Any] else { return nil }
        return m
    }

    static func isPackage(_ url: URL) -> Bool {
        url.pathExtension.lowercased() == ext || readManifest(url) != nil
    }

    static func subjectName(_ m: [String: Any]) -> String {
        let s = (m["subject"] as? String ?? "").trimmingCharacters(in: .whitespaces).replacingOccurrences(of: "/", with: "-")
        return s.isEmpty ? L("موضوع", "Topic") : s
    }

    /// «CM341 (2)» أول اسم غير مستعمل.
    static func freeName(_ subject: String, taken: [String]) -> String {
        var n = 2
        while taken.contains("\(subject) (\(n))") { n += 1 }
        return "\(subject) (\(n))"
    }

    /// ملفات مواد وصلت معًا: تُفتح واحدًا بعد واحد، فلا تحل نافذة أحدها محل الآخر.
    private static var waiting: [URL] = []
    private static var running = false

    static func nextWaiting() {
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) {
            guard !running, app.subjectImportPending == nil, !waiting.isEmpty else { return }
            open(waiting.removeFirst())
        }
    }

    /// يفتح ملف مادة (من «استيراد» أو «فتح بـ»): نافذة تأكيد إن وُجدت مادة بالاسم نفسه أو بطاقات معها.
    static func open(_ url: URL) {
        if running || app.subjectImportPending != nil {
            waiting.append(url)
            return
        }
        guard let m = readManifest(url) else {
            app.say(.error, L("هذا الملف ليس موضوعًا من Special notebook، أو تلف أوله", "This file isn’t a Special notebook topic, or its start is damaged"))
            nextWaiting()
            return
        }
        let subject = subjectName(m)
        var p = Pending(url: url, subject: subject, count: (m["docs"] as? [Any])?.count ?? 0)
        p.cards = (m["cards"] as? [Any])?.count ?? 0
        p.folders = (m["sections"] as? [Any])?.count ?? 0
        if p.conflict || p.cards > 0 {
            app.subjectImportPending = p
        } else {
            runImport(url, m, target: subject, merge: false, addCards: false)
        }
    }

    static func resolve(_ p: Pending, merge: Bool, addCards: Bool) {
        guard let m = readManifest(p.url) else { app.subjectImportPending = nil; return }
        running = true
        app.subjectImportPending = nil
        let target = !p.conflict ? p.subject : (merge ? p.subject : freeName(p.subject, taken: app.folders))
        runImport(p.url, m, target: target, merge: merge && p.conflict, addCards: addCards)
    }

    static func safePath(_ s: String) -> Bool {
        !s.isEmpty && !s.hasPrefix("/") && !s.contains("\\") && !s.split(separator: "/", omittingEmptySubsequences: false).contains { $0 == ".." || $0.isEmpty }
    }

    static func mapFolder(_ rel: String, target: String) -> String {
        let r = rel.split(separator: "/").map { $0.trimmingCharacters(in: .whitespaces).replacingOccurrences(of: "\\", with: "-") }
            .filter { !$0.isEmpty && $0 != ".." }.joined(separator: "/")
        return r.isEmpty ? target : target + "/" + r
    }

    private static func int(_ v: Any?, _ d: Int = 0) -> Int { (v as? NSNumber)?.intValue ?? d }
    private static func int64(_ v: Any?, _ d: Int64 = 0) -> Int64 { (v as? NSNumber)?.int64Value ?? d }

    static func runImport(_ url: URL, _ m: [String: Any], target: String, merge: Bool, addCards: Bool) {
        let metas = (m["docs"] as? [[String: Any]]) ?? []
        var sections = (m["sections"] as? [String]) ?? []
        if let f = m["folder"] as? String, !f.isEmpty { sections.append(f) }
        // الدمج: الملف الموجود في المجلد نفسه بالاسم والحجم نفسيهما لا يُضاف مرتين
        var skip = Set<Int>()
        if merge {
            for (i, d) in metas.enumerated() {
                let f = mapFolder(d["folder"] as? String ?? "", target: target)
                let name = d["name"] as? String ?? ""
                let size = int64(d["size"], -1)
                if app.library.contains(where: { $0.name == name && $0.folder == f && $0.sizeBytes == size }) { skip.insert(i) }
            }
        }
        let dupes = skip.count
        var wanted = metas.indices.filter { !skip.contains($0) }
        if !Premium.shared.active {
            let free = max(0, Premium.freeDocs - app.library.count)
            if free < wanted.count {
                Premium.shared.limitOpen = true
                wanted = Array(wanted.prefix(free))
            }
        }
        func addFolders() {
            app.ensurePath(target)
            for s in sections { app.ensurePath(mapFolder(s, target: target)) }
            app.saveFolders()
        }
        if wanted.isEmpty {
            if dupes > 0 {
                addFolders()
                app.say(.done, L("كل الملفات موجودة عندك بالفعل", "All of these files are already in your library"))
            }
            running = false
            nextWaiting()
            return
        }
        let title = L("استيراد \(target)", "Importing \(target)")
        running = true
        app.importCancel = false
        app.importing = true
        app.importProgress = .init(name: metas[wanted[0]]["name"] as? String ?? "", fraction: 0, phase: L("بدء…", "Starting…"),
                                   index: 0, count: wanted.count, title: title)
        DispatchQueue.global(qos: .userInitiated).async {
            let r = importDocs(url, metas: metas, wanted: wanted, target: target, progress: { k, f in
                DispatchQueue.main.async {
                    app.importProgress = .init(name: metas[wanted[min(k, wanted.count - 1)]]["name"] as? String ?? "", fraction: f,
                                               phase: L("\(k + 1) من \(wanted.count)", "\(k + 1) of \(wanted.count)"),
                                               index: k, count: wanted.count, title: title)
                }
            }, cancelled: { app.importCancel })
            DispatchQueue.main.async {
                app.importing = false
                app.importProgress = nil
                running = false
                nextWaiting()
                if app.importCancel {
                    r.added.forEach { repo.delete($0.id) }
                    app.say(.tip, L("أُلغي الاستيراد", "Import was cancelled"))
                    return
                }
                guard !r.added.isEmpty else {
                    let why = r.open ? (r.truncated || !r.damaged.isEmpty ? L(" (الملف ناقص أو تالف)", " (the file is incomplete or damaged)") : "")
                                     : L(" (تعذر فتح الملف)", " (couldn’t open the file)")
                    app.say(.error, L("تعذر استيراد الموضوع", "Could not import the topic") + why)
                    return
                }
                addFolders()
                app.library.append(contentsOf: r.added)
                app.saveLibrary()
                // موعد الامتحان: لا نغيّر موعدًا حدده المستخدم لمادته
                if let ms = m["exam"] as? NSNumber, !merge || app.examDates[target] == nil {
                    app.setExamDate(target, examDay(ms), minute: (m["examTime"] as? NSNumber).map { min(1439, max(0, $0.intValue)) })
                }
                if addCards {
                    for o in (m["cards"] as? [[String: Any]]) ?? [] {
                        let f = o["f"] as? String ?? "", b = o["b"] as? String ?? ""
                        let folder = mapFolder(o["folder"] as? String ?? "", target: target)
                        if !f.isEmpty && !app.cards.contains(where: { $0.front == f && $0.back == b && $0.folder == folder }) {
                            app.addCard(front: f, back: b, folder: folder)
                        }
                    }
                }
                app.say(r.damaged.isEmpty && !(r.truncated && r.lost > 0) ? .done : .error,
                        message(r, target: target, dupes: dupes))
            }
        }
    }

    /// «أ»، «ب»… (أربعة أسماء على الأكثر).
    static func names(_ list: [String]) -> String {
        list.prefix(4).map { "«" + String($0.prefix(40)) + "»" }.joined(separator: L("، ", ", ")) + (list.count > 4 ? "…" : "")
    }

    static func message(_ r: ImportResult, target: String, dupes: Int) -> String {
        let n = r.added.count
        var msg: String
        if !r.damaged.isEmpty {
            msg = L("أُضيفت \(n) ملفات إلى «\(target)». \(r.damaged.count) تالفة في الملف ولم تُضف: ",
                    "Added \(n) files to “\(target)”. \(r.damaged.count) are damaged in the file and weren’t added: ") + names(r.damaged)
            if !r.partly.isEmpty { msg += L(". وبعض الصور مفقودة في ", ". Some pictures are missing in ") + names(r.partly) }
        } else if r.truncated && r.lost > 0 {
            msg = L("ملف الموضوع ناقص (انقطع حفظه): أُضيفت \(n) ملفات إلى «\(target)»، وتعذر \(r.lost)",
                    "The topic file is incomplete: added \(n) files to “\(target)”; \(r.lost) couldn’t be recovered")
        } else if !r.partly.isEmpty {
            msg = L("أُضيفت «\(target)» (\(n) ملفات)، وبعض الصور مفقودة في ", "Added “\(target)” (\(n) files); some pictures are missing in ") + names(r.partly)
        } else if dupes > 0 {
            msg = L("أُضيفت \(n) ملفات إلى «\(target)»، وتُخطي \(dupes) موجود", "Added \(n) files to “\(target)”; skipped \(dupes) already there")
        } else {
            msg = L("أُضيفت «\(target)» (\(n) ملفات)", "Added “\(target)” (\(n) files)")
        }
        if r.unsupported > 0 { msg += L("، وتُخطي \(r.unsupported) بصيغة غير مدعومة", "; skipped \(r.unsupported) in an unsupported format") }
        return msg
    }

    struct ImportResult {
        var added: [DocEntry] = []
        var unsupported = 0
        /// أسماء مستندات تلف ملفها الأساسي فلم تُضف، ومستندات أُضيفت ونقصت بعض صورها.
        var damaged: [String] = []
        var partly: [String] = []
        /// مستندات لم تصل لأن الملف انقطع قبلها.
        var lost = 0
        var truncated = false
        var open = true
    }

    /// يقرأ المستندات المطلوبة من الحزمة إلى المكتبة (بلا تعديل حالة التطبيق).
    /// ملف تالف داخل الحزمة يُسقط مستنده وحده (أو صورته إن كان صورة)، والملف المقطوع يُقرأ حتى موضع الانقطاع.
    static func importDocs(_ url: URL, metas: [[String: Any]], wanted: [Int], target: String,
                           progress: ((Int, Double) -> Void)? = nil, cancelled: (() -> Bool)? = nil) -> ImportResult {
        var r = ImportResult()
        guard let z = try? Zip.Reader.open(url, tolerant: true) else { r.open = false; return r }
        r.truncated = z.truncated
        let fm = FileManager.default
        let tmpDir = fm.temporaryDirectory.appendingPathComponent("subject-import-\(UUID().uuidString)", isDirectory: true)
        try? fm.createDirectory(at: tmpDir, withIntermediateDirectories: true)
        defer { try? fm.removeItem(at: tmpDir) }
        var coverMap: [String: String] = [:]
        let now = nowMs()
        for (k, i) in wanted.enumerated() {
            if cancelled?() == true { break }
            let d = metas[i]
            let ext = (d["ext"] as? String ?? "pdf").lowercased()
            let p = "d/\(i)/"
            let name = (d["name"] as? String).flatMap { $0.isEmpty ? nil : $0 } ?? L("مستند", "Document")
            guard ext == "pdf" else { r.unsupported += 1; continue }
            guard let mainE = z.entry(p + "main") else {
                if z.truncated { r.lost += 1 } else { r.damaged.append(name) }
                continue
            }
            let tmp = tmpDir.appendingPathComponent("\(i).pdf")
            let total = Double(max(1, mainE.usize))
            do {
                try z.extract(mainE, to: tmp, cancelled: cancelled) { n in progress?(k, min(0.8, Double(n) / total * 0.8)) }
            } catch is Zip.Cancelled {
                break
            } catch {
                r.damaged.append(name)
                continue
            }
            let folder = mapFolder(d["folder"] as? String ?? "", target: target)
            guard var e = repo.importPDF(from: tmp, name: name, folder: folder) else { r.damaged.append(name); continue }
            // الكتابة: نفس مسار الملف القابل للتعديل. الصور التالفة تُسقط وحدها؛ تلف البيانات يُسقط المستند
            var files: [String: Data] = [:]
            var broken = false, missingImages = false
            for en in z.entries where en.name.hasPrefix(p) && safePath(en.name) {
                let sub = String(en.name.dropFirst(p.count))
                guard let an = attachmentName(sub) else { continue }
                if let data = z.data(en) { files[an] = data }
                else if sub.hasPrefix("images/") { missingImages = true }
                else { broken = true }
            }
            if broken {
                repo.delete(e.id)
                r.damaged.append(name)
                continue
            }
            if missingImages { r.partly.append(name) }
            if files[EditablePDF.dataName] != nil, let orig = try? Data(contentsOf: repo.pdfURL(e.id)) {
                files[EditablePDF.origName] = orig
                if EditablePDF.restoreUnified(files, pdf: repo.pdfURL(e.id), into: repo.dir(e.id)) {
                    var data = repo.loadData(e.id)
                    data.recordings = []
                    repo.saveData(e.id, data)
                    repo.invalidateThumb(e.id)
                }
            }
            e.addedAt = now - Int64(k)
            e.isNote = d["note"] as? Bool ?? false
            e.isMap = d["map"] as? Bool ?? false
            if e.isMap { e.pageCount = 0 }
            e.paper = Templates.decode(d["paper"] as? String ?? "") != nil ? (d["paper"] as? String ?? "") : ""
            if let cv = d["cover"] as? [String: Any] {
                func remap(_ src: String, prefix: String) -> String {
                    guard !src.isEmpty else { return "" }
                    if let done = coverMap[src] { return done }
                    let ext = (src as NSString).pathExtension.filter { $0.isLetter || $0.isNumber }
                    let n = "\(prefix)-\(UUID().uuidString).\(ext.isEmpty ? "jpg" : ext)"
                    var out = ""
                    let dest = repo.coversDir.appendingPathComponent(n)
                    if let ce = z.entry("c/" + src), !src.contains("/") {
                        if (try? z.extract(ce, to: dest)) != nil { out = n } else { try? fm.removeItem(at: dest) }
                    }
                    coverMap[src] = out
                    return out
                }
                let img = remap(cv["image"] as? String ?? "", prefix: "img")
                let kind = int(cv["kind"])
                func stickerKey(_ k: String) -> String {
                    if k.hasPrefix(CoverFiles.stickerImg) {
                        let s = remap(String(k.dropFirst(CoverFiles.stickerImg.count)), prefix: "s")
                        return s.isEmpty ? "" : CoverFiles.stickerImg + s
                    }
                    return k.contains(":") ? "" : k
                }
                let stickers = CoverSticker.list(cv["stickers"]).compactMap { s -> CoverSticker? in
                    var c = s
                    c.key = stickerKey(s.key)
                    return c.key.isEmpty ? nil : c
                }
                let sticker = stickers.first?.key ?? stickerKey(cv["sticker"] as? String ?? "")
                e.apply(CoverSpec(style: int(cv["style"], -1),
                                  color: UInt32(truncatingIfNeeded: int64(cv["color"])),
                                  kind: img.isEmpty && kind != Covers.kindDesign ? Covers.kindDesign : kind,
                                  image: img, flags: int(cv["flags"], Covers.defaultFlags), page: int(cv["page"]),
                                  sticker: sticker, stickers: stickers))
            }
            r.added.append(e)
            progress?(k, 1)
        }
        return r
    }
}
