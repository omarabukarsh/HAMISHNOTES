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
    static let type = UTType(exportedAs: "com.omarabukarsh.hamish.subject", conformingTo: .zip)

    struct Stats: Equatable {
        var filesOnly = 0, filesAll = 0, folders = 0, locked = 0
        var bytesFiles: Int64 = 0, bytesAll: Int64 = 0
    }

    /// ملف مادة فُتح ويوجد مادة بالاسم نفسه: ننتظر اختيار المستخدم (مادة جديدة أو دمج).
    struct Pending: Identifiable, Equatable {
        let id = UUID()
        let url: URL
        let subject: String
        let count: Int
        static func == (a: Pending, b: Pending) -> Bool { a.id == b.id }
    }

    private static var app: AppController { AppController.shared }
    private static var repo: Repository { Repository.shared }

    // ---------------------------------------------------------------- التصدير

    static func docs(_ list: [DocEntry], _ subject: String, withWriting: Bool, unlocked: Set<String>) -> [DocEntry] {
        list.filter { inFolder($0.folder, subject) && (!$0.locked || unlocked.contains($0.id)) && (withWriting || !$0.isMap) }
    }

    private static func dirSize(_ u: URL) -> Int64 {
        guard let en = FileManager.default.enumerator(at: u, includingPropertiesForKeys: [.fileSizeKey]) else { return 0 }
        var n: Int64 = 0
        for case let f as URL in en { n += Int64((try? f.resourceValues(forKeys: [.fileSizeKey]))?.fileSize ?? 0) }
        return n
    }

    static func stats(_ subject: String) -> Stats {
        let list = app.library
        var s = Stats()
        let files = docs(list, subject, withWriting: false, unlocked: app.unlocked)
        let all = docs(list, subject, withWriting: true, unlocked: app.unlocked)
        s.filesOnly = files.count
        s.filesAll = all.count
        s.folders = app.sections.filter { $0.hasPrefix(subject + "/") }.count
        s.locked = list.filter { inFolder($0.folder, subject) && $0.locked && !app.unlocked.contains($0.id) }.count
        s.bytesFiles = files.reduce(0) { $0 + repo.fileSize($1.id) }
        s.bytesAll = all.reduce(0) { $0 + dirSize(repo.dir($1.id)) }
        return s
    }

    static func safeName(_ name: String) -> String {
        let bad = CharacterSet(charactersIn: "\\/:*?\"<>|")
        let s = String(name.unicodeScalars.map { bad.contains($0) ? "-" : Character($0) }).trimmingCharacters(in: .whitespaces)
        return s.isEmpty ? "subject" : String(s.prefix(80))
    }

    static func fileName(_ subject: String) -> String { safeName(subject) + "." + ext }

    /// المسار داخل المادة («» = المادة نفسها).
    static func rel(_ subject: String, _ folder: String) -> String {
        folder == subject ? "" : (folder.hasPrefix(subject + "/") ? String(folder.dropFirst(subject.count + 1)) : "")
    }

    /// يبني الحزمة في الخلفية؛ completion برابط الملف المؤقت، أو nil إن أُلغي أو تعذّر.
    /// progress(النسبة، اسم المستند الحالي) على الخيط الرئيسي.
    static func export(_ subject: String, withWriting: Bool, progress: @escaping (Double, String) -> Void,
                       cancelled: @escaping () -> Bool, completion: @escaping (URL?) -> Void) {
        app.flush()
        let list = docs(app.library, subject, withWriting: withWriting, unlocked: app.unlocked)
        guard !list.isEmpty else {
            app.say(.error, L("لا توجد ملفات في هذه المادة", "This subject has no files"))
            completion(nil)
            return
        }
        let sections = app.sections.filter { $0.hasPrefix(subject + "/") }.map { String($0.dropFirst(subject.count + 1)) }
        let exam = withWriting ? app.examDates[subject].map { Int64(AppController.date(civilDay: $0).timeIntervalSince1970 * 1000) } : nil
        let cards = withWriting ? app.cards.filter { inFolder($0.folder, subject) } : []
        DispatchQueue.global(qos: .userInitiated).async {
            let dir = FileManager.default.temporaryDirectory.appendingPathComponent("share-subject", isDirectory: true)
            try? FileManager.default.removeItem(at: dir)
            try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
            let url = dir.appendingPathComponent(fileName(subject))
            var ok = false
            var wasCancelled = false
            do {
                try write(to: url, subject: subject, docs: list, sections: sections, exam: exam, cards: cards, withWriting: withWriting,
                          progress: { i, f in
                              let n = list[min(i, list.count - 1)].name
                              DispatchQueue.main.async { progress(f, n) }
                          }, cancelled: cancelled)
                ok = true
            } catch is Zip.Cancelled {
                wasCancelled = true
            } catch {}
            if !ok { try? FileManager.default.removeItem(at: url) }
            DispatchQueue.main.async {
                if wasCancelled { app.say(.tip, L("أُلغيت مشاركة المادة", "Subject sharing was cancelled")) }
                else if !ok { app.say(.error, L("تعذر تجهيز ملف المادة", "Could not prepare the subject file")) }
                completion(ok ? url : nil)
            }
        }
    }

    /// ملف اختاره المستخدم: نسخة مؤقتة (الرابط قد لا يبقى متاحًا) ثم الفتح.
    static func openPicked(_ url: URL) {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        let tmp = FileManager.default.temporaryDirectory.appendingPathComponent("open-" + url.lastPathComponent)
        try? FileManager.default.removeItem(at: tmp)
        if (try? FileManager.default.copyItem(at: url, to: tmp)) != nil { open(tmp) } else { open(url) }
    }

    /// يكتب الحزمة. progress(رقم المستند، النسبة الكلية).
    static func write(to url: URL, subject: String, docs list: [DocEntry], sections: [String], exam: Int64?, cards: [Card],
                      withWriting: Bool, progress: ((Int, Double) -> Void)? = nil, cancelled: (() -> Bool)? = nil) throws {
        let z = try Zip.Writer(url: url)
        do {
            var m: [String: Any] = [
                "format": format, "version": 1, "mode": withWriting ? "full" : "files",
                "subject": subject, "sections": sections,
                "cards": cards.map { ["f": $0.front, "b": $0.back, "folder": rel(subject, $0.folder)] }
            ]
            if let e = exam { m["exam"] = e }
            var docsJson: [[String: Any]] = []
            var writing: [[(name: String, data: Data)]] = []
            for e in list {
                let w = withWriting ? (Exporter.writingFiles(e.id) ?? []) : []
                writing.append(w)
                var o: [String: Any] = [
                    "name": e.name, "ext": "pdf", "folder": rel(subject, e.folder),
                    "size": repo.fileSize(e.id), "bytes": repo.fileSize(e.id) + w.reduce(0) { $0 + Int64($1.data.count) },
                    "pages": e.pageCount, "note": e.isNote, "map": e.isMap, "paper": e.paper
                ]
                if withWriting {
                    // اللون بصيغة Int الموقَّعة كما يكتبه أندرويد
                    o["cover"] = ["color": Int64(Int32(bitPattern: e.coverColor)), "sticker": e.sticker, "style": e.coverStyle,
                                  "kind": e.coverKind, "image": e.coverImage, "flags": e.coverFlags, "page": e.coverPage]
                }
                docsJson.append(o)
            }
            m["docs"] = docsJson
            try z.add(manifestName, data: try JSONSerialization.data(withJSONObject: m), compress: true)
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
                done += repo.fileSize(e.id)
                for f in writing[i] {
                    try z.add(p + packName(f.name), data: f.data, compress: f.name.hasSuffix(".json"))
                }
                if withWriting {
                    var names = [e.coverImage]
                    if e.sticker.hasPrefix(CoverFiles.stickerImg) { names.append(String(e.sticker.dropFirst(CoverFiles.stickerImg.count))) }
                    for n in names where !n.isEmpty && covers.insert(n).inserted {
                        let cu = repo.coversDir.appendingPathComponent(n)
                        if FileManager.default.fileExists(atPath: cu.path) { try z.add("c/" + n, file: cu) }
                    }
                }
                progress?(i, min(1, Double(done) / total))
            }
            try z.finish()
        } catch {
            z.abandon()
            throw error
        }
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
        guard let z = try? Zip.Reader(url: url), let e = z.entry(manifestName), let d = z.data(e, max: 8 * 1024 * 1024),
              let m = (try? JSONSerialization.jsonObject(with: d)) as? [String: Any],
              m["format"] as? String == format, m["docs"] is [Any] else { return nil }
        return m
    }

    static func isPackage(_ url: URL) -> Bool {
        url.pathExtension.lowercased() == ext || readManifest(url) != nil
    }

    static func subjectName(_ m: [String: Any]) -> String {
        let s = (m["subject"] as? String ?? "").trimmingCharacters(in: .whitespaces).replacingOccurrences(of: "/", with: "-")
        return s.isEmpty ? L("مادة", "Subject") : s
    }

    /// «CM341 (2)» أول اسم غير مستعمل.
    static func freeName(_ subject: String, taken: [String]) -> String {
        var n = 2
        while taken.contains("\(subject) (\(n))") { n += 1 }
        return "\(subject) (\(n))"
    }

    /// يفتح ملف مادة (من «استيراد مادة» أو «فتح بـ»).
    static func open(_ url: URL) {
        guard let m = readManifest(url) else {
            app.say(.error, L("هذا الملف ليس مادة من Special notebook", "This file isn’t a Special notebook subject"))
            return
        }
        let subject = subjectName(m)
        if app.folders.contains(subject) {
            app.subjectImportPending = Pending(url: url, subject: subject, count: (m["docs"] as? [Any])?.count ?? 0)
        } else {
            runImport(url, m, target: subject, merge: false)
        }
    }

    static func resolve(_ p: Pending, merge: Bool) {
        app.subjectImportPending = nil
        guard let m = readManifest(p.url) else { return }
        runImport(p.url, m, target: merge ? p.subject : freeName(p.subject, taken: app.folders), merge: merge)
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

    static func runImport(_ url: URL, _ m: [String: Any], target: String, merge: Bool) {
        let metas = (m["docs"] as? [[String: Any]]) ?? []
        let sections = (m["sections"] as? [String]) ?? []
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
                app.say(.done, L("كل ملفات المادة موجودة عندك بالفعل", "All of the subject’s files are already in your library"))
            }
            return
        }
        let title = L("استيراد مادة \(target)", "Importing \(target)")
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
                if app.importCancel {
                    r.added.forEach { repo.delete($0.id) }
                    app.say(.tip, L("أُلغي استيراد المادة", "Subject import was cancelled"))
                    return
                }
                guard !r.added.isEmpty else {
                    app.say(.error, L("تعذر استيراد المادة. قد يكون الملف ناقصًا.", "Could not import the subject. The file may be incomplete."))
                    return
                }
                addFolders()
                app.library.append(contentsOf: r.added)
                app.saveLibrary()
                // موعد الامتحان: لا نغيّر موعدًا حدده المستخدم لمادته
                if let ms = m["exam"] as? NSNumber, !merge || app.examDates[target] == nil {
                    app.setExamDate(target, Date(timeIntervalSince1970: ms.doubleValue / 1000))
                }
                for o in (m["cards"] as? [[String: Any]]) ?? [] {
                    let f = o["f"] as? String ?? "", b = o["b"] as? String ?? ""
                    let folder = mapFolder(o["folder"] as? String ?? "", target: target)
                    if !f.isEmpty && !app.cards.contains(where: { $0.front == f && $0.back == b && $0.folder == folder }) {
                        app.addCard(front: f, back: b, folder: folder)
                    }
                }
                var msg = dupes > 0
                    ? L("أُضيفت \(r.added.count) ملفات إلى «\(target)»، وتُخطي \(dupes) موجود", "Added \(r.added.count) files to “\(target)”; skipped \(dupes) already there")
                    : L("أُضيفت المادة «\(target)» (\(r.added.count) ملفات)", "Added the subject “\(target)” (\(r.added.count) files)")
                if r.unsupported > 0 { msg += L("، وتُخطي \(r.unsupported) بصيغة غير مدعومة", "; skipped \(r.unsupported) in an unsupported format") }
                app.say(.done, msg)
            }
        }
    }

    struct ImportResult { var added: [DocEntry] = []; var unsupported = 0 }

    /// يقرأ المستندات المطلوبة من الحزمة إلى المكتبة (بلا تعديل حالة التطبيق).
    static func importDocs(_ url: URL, metas: [[String: Any]], wanted: [Int], target: String,
                           progress: ((Int, Double) -> Void)? = nil, cancelled: (() -> Bool)? = nil) -> ImportResult {
        var r = ImportResult()
        guard let z = try? Zip.Reader(url: url) else { return r }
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
            guard ext == "pdf", let mainE = z.entry(p + "main") else { r.unsupported += 1; continue }
            let tmp = tmpDir.appendingPathComponent("\(i).pdf")
            let total = Double(max(1, mainE.usize))
            do {
                try z.extract(mainE, to: tmp, cancelled: cancelled) { n in progress?(k, min(0.8, Double(n) / total * 0.8)) }
            } catch { continue }
            let name = (d["name"] as? String).flatMap { $0.isEmpty ? nil : $0 } ?? L("مستند", "Document")
            let folder = mapFolder(d["folder"] as? String ?? "", target: target)
            guard var e = repo.importPDF(from: tmp, name: name, folder: folder) else { continue }
            // الكتابة: نفس مسار الملف القابل للتعديل
            var files: [String: Data] = [:]
            for en in z.entries where en.name.hasPrefix(p) && safePath(en.name) {
                let sub = String(en.name.dropFirst(p.count))
                guard let an = attachmentName(sub), let data = z.data(en) else { continue }
                files[an] = data
            }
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
                    if let ce = z.entry("c/" + src), !src.contains("/"),
                       (try? z.extract(ce, to: repo.coversDir.appendingPathComponent(n))) != nil { out = n }
                    coverMap[src] = out
                    return out
                }
                let img = remap(cv["image"] as? String ?? "", prefix: "img")
                let kind = int(cv["kind"])
                var sticker = cv["sticker"] as? String ?? ""
                if sticker.hasPrefix(CoverFiles.stickerImg) {
                    let s = remap(String(sticker.dropFirst(CoverFiles.stickerImg.count)), prefix: "s")
                    sticker = s.isEmpty ? "" : CoverFiles.stickerImg + s
                } else if sticker.contains(":") {
                    sticker = ""
                }
                e.apply(CoverSpec(style: int(cv["style"], -1),
                                  color: UInt32(truncatingIfNeeded: int64(cv["color"])),
                                  kind: img.isEmpty && kind != Covers.kindDesign ? Covers.kindDesign : kind,
                                  image: img, flags: int(cv["flags"], Covers.defaultFlags), page: int(cv["page"]),
                                  sticker: sticker))
            }
            r.added.append(e)
            progress?(k, 1)
        }
        return r
    }
}
