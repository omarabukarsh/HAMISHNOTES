import UIKit
import PDFKit

/// وضع العرض التجريبي (لقطات المحاكي في CI فقط):
///   -hamishDemo /path/file.pdf   يستورد الملف ويملؤه بأمثلة (كتابة، تظليل، ملاحظة، نص، ملصق، مواد، بطاقات، خريطة)
///   -hamishScreen <name>         يفتح شاشة معيّنة لالتقاط صورتها
///   -hamishDark / -hamishLight    الثيم الداكن أو الفاتح
///   شاشات anim-*: تفتح نافذة وتغلقها مرتين بعد 6 ثوانٍ (لتسجيل فيديو الحركة)
enum Demo {
    private static var path = ""

    static func run(args: [String]) {
        guard let i = args.firstIndex(of: "-hamishDemo"), i + 1 < args.count else { return }
        let path = args[i + 1]
        Demo.path = path
        let screen = args.firstIndex(of: "-hamishScreen").flatMap { $0 + 1 < args.count ? args[$0 + 1] : nil } ?? "reader"
        let c = AppController.shared
        c.skipLogin()
        // اللغة لكل تشغيل: الإنجليزية بالوسيط، وإلا العربية (لا تبقى لغة تشغيل سابق)
        c.setEnglish(args.contains("-hamishEnglish"))
        if args.contains("-hamishLight") { c.setTheme(.light) }
        if args.contains("-hamishDark") { c.setTheme(.navy) }
        UserDefaults.standard.set(true, forKey: "test_premium")
        Task { await Premium.shared.refresh() }

        let name = URL(fileURLWithPath: path).deletingPathExtension().lastPathComponent
        var entry = c.library.first { $0.name == name }
        if entry == nil, let e = c.repo.importPDF(from: URL(fileURLWithPath: path), name: name, folder: "") {
            c.library.append(e)
            entry = e
            seed(e)
        }
        guard let e = entry else { return }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) { show(screen, e) }
    }

    /// أمثلة على المستند والمكتبة.
    private static func seed(_ e: DocEntry) {
        let c = AppController.shared
        let subject = I18n.english ? "Pharmacology" : "علم الأدوية"
        c.addFolder(subject)
        c.addFolder(I18n.english ? "Anatomy" : "التشريح")
        c.addFolder(I18n.english ? "Physiology" : "علم وظائف الأعضاء")
        // مجلدات متداخلة (المرحلة 3)
        if let lab = c.addSection(subject, I18n.english ? "Practical" : "العملي") {
            c.addSection(lab, I18n.english ? "Week 1" : "الأسبوع 1")
            c.addSection(lab, I18n.english ? "Week 2" : "الأسبوع 2")
            if !c.expandedSubjects.contains(lab) { c.expandedSubjects.append(lab) }
        }
        c.addSection(subject, I18n.english ? "Lectures" : "المحاضرات")
        c.update(e.id) { d in
            d.folder = subject
            d.coverColor = 0xFF1F6F6B
            d.coverStyle = 13
            d.sticker = "pill"
            d.favorite = true
            d.lastOpened = nowMs()
            d.lastPage = 2
            d.readMs = 47 * 60_000
        }
        c.setExamDate(subject, Calendar.current.date(byAdding: .day, value: 12, to: Date()))
        if let n = c.repo.createNote(name: I18n.english ? "Lecture notes" : "ملاحظات المحاضرة",
                                    choice: PaperChoice(kind: "cornell", color: 0xFFFFF8E1, size: "a4", landscape: false), folder: subject) {
            var n2 = n
            n2.coverColor = 0xFF7A3E48
            n2.coverStyle = 5
            n2.sticker = "heart"
            c.library.append(n2)
        }
        let m = c.repo.createMap(name: I18n.english ? "Antibiotics" : "المضادات الحيوية", folder: subject)
        c.library.append(m)
        c.saveLibrary()
        c.stats[c.todayKey()] = 38 * 60_000
        for k in 1...9 {
            if let d = Calendar.current.date(byAdding: .day, value: -k, to: Date()) {
                c.stats[AppController.dayKey(d)] = Int64([75, 40, 62, 0, 90, 55, 68, 30, 80][k - 1]) * 60_000
                c.stats["\(AppController.dayKey(d))|\(e.id)"] = Int64([50, 30, 40, 0, 60, 35, 40, 20, 55][k - 1]) * 60_000
            }
        }
        c.addCard(front: I18n.english ? "How does penicillin work?" : "كيف يعمل البنسلين؟",
                  back: I18n.english ? "It blocks bacterial cell-wall synthesis." : "يمنع بناء الجدار الخلوي للبكتيريا.", folder: subject, docId: e.id)
        c.addCard(front: I18n.english ? "Name a macrolide" : "اذكر دواءً من الماكروليدات", back: "Azithromycin", folder: subject, docId: e.id)
        c.addCard(front: I18n.english ? "Aminoglycoside side effect" : "أثر جانبي للأمينوغليكوزيدات", back: I18n.english ? "Ototoxicity, nephrotoxicity" : "سمية الأذن والكلى", folder: subject)

        // المستند نفسه: تظليل من نص الصفحة، كتابة، ملاحظة لاصقة، نص، ملصق، علامة
        let s = DocSession(entry: e)
        guard let pdf = s.pdf, let page = pdf.page(at: 0), let pid = s.pageId(0) else { return }
        let size = s.pageSize(0)
        // تظليل حقيقي بالتقاط النص (نفس مسار الهايلايتر): صفوف من أول ثلاث صفحات
        c.highlightSnap = true
        let palette: [UInt32] = [0xFFFFEB3B, 0xFF69F0AE, 0xFFFF80AB, 0xFF40C4FF]
        for p in 0..<min(3, pdf.pageCount) {
            let ws = s.words(p)
            let rows = TextLayout.visualRows(ws, Array(ws.indices))
            for (k, row) in rows.prefix(14).enumerated() where k % 3 == 1 {
                let l = row.map { ws[$0].l }.min()!, r = row.map { ws[$0].r }.max()!
                let y = row.map { (ws[$0].t + ws[$0].b) / 2 }.reduce(0, +) / CGFloat(row.count)
                let pts = stride(from: l, through: r, by: 0.01).map { RelPt(x: $0, y: y) }
                s.snapHighlight(p, pts: pts, color: palette[(k / 3 + p) % palette.count], band: 0.024)
                if k == 4 { s.snapHighlight(p, pts: pts, color: palette[(k / 3 + p) % palette.count], band: 0.024) }
            }
        }
        s.edit { d in
            d.bookmarks = [pid]
            d.notes.append(StickyNote(id: UUID().uuidString, page: pid, x: size.width * 0.62, y: size.height * 0.62, w: size.width * 0.3, h: size.width * 0.24,
                                      color: 0xFFFFF59D, text: I18n.english ? "Review before the exam!" : "راجع هذا قبل الامتحان!"))
            d.boxes.append(TextBox(id: UUID().uuidString, page: pid, x: size.width * 0.08, y: size.height * 0.9, w: size.width * 0.5,
                                   text: I18n.english ? "Important: dose depends on kidney function" : "مهم: الجرعة حسب وظائف الكلى", color: 0xFFC62828, size: 13))
            d.images.append(ImageItem(id: UUID().uuidString, file: "sticker:star", page: pid, x: size.width * 0.82, y: size.height * 0.04, w: size.width * 0.12, aspect: 1))
            d.map = MindMapData(title: e.name, branches: [
                MapNodeData(text: I18n.english ? "Cell wall" : "الجدار الخلوي", children: [MapNodeData(text: "Penicillins"), MapNodeData(text: "Cephalosporins")]),
                MapNodeData(text: I18n.english ? "Protein synthesis" : "بناء البروتين", children: [MapNodeData(text: "Macrolides"), MapNodeData(text: "Aminoglycosides"), MapNodeData(text: "Tetracyclines")]),
                MapNodeData(text: I18n.english ? "DNA" : "الحمض النووي", children: [MapNodeData(text: "Fluoroquinolones")])
            ])
        }
        // كتابة بالقلم: دائرة حول عنوان وسهم وتوقيع
        var strokes: [InkStroke] = []
        func stroke(_ pts: [CGPoint], _ w: CGFloat = 2.4, _ color: UInt32 = 0xFF1565C0) -> InkStroke {
            InkStroke(pts: pts.map { InkPt($0, 0.6) }, color: color, width: w, tool: .fountain, t: InkKey.now() + Int64(strokes.count))
        }
        let cx = size.width * 0.5, cy = size.height * 0.08
        strokes.append(stroke((0...60).map { k in
            let t = Double(k) / 60 * 2 * .pi
            return CGPoint(x: cx + cos(t) * size.width * 0.36, y: cy + sin(t) * size.height * 0.035)
        }))
        strokes.append(stroke([CGPoint(x: size.width * 0.86, y: size.height * 0.2), CGPoint(x: size.width * 0.93, y: size.height * 0.3), CGPoint(x: size.width * 0.9, y: size.height * 0.45)], 2.4,
                              0xFFC62828))
        var x = size.width * 0.1
        var pts: [CGPoint] = []
        while x < size.width * 0.5 {
            pts.append(CGPoint(x: x, y: size.height * 0.84 + sin(x / 7) * 6))
            x += 2
        }
        strokes.append(stroke(pts, 2.2, 0xFF2E7D32))
        let dr = InkDrawing(strokes: strokes)
        s.setInk(pid, dr, record: false)
        s.flush()
        c.flush()
    }

    private static func show(_ screen: String, _ e: DocEntry) {
        let c = AppController.shared
        c.nightPages = screen == "night"
        c.toolbarStyle = screen == "highlighter" ? .classic : .penBar
        c.penBarOpen = false
        c.shapeActive = false
        c.selectTool(.fountain)
        if ["library", "subject", "cards", "stats", "settings", "paywall", "signin", "compose", "timerlib", "settings-study",
            "nested", "libsearch", "movedoc", "toast", "coversheet", "newnote", "sharesubject", "importcards", "importcards-preview",
            "anim-settings", "anim-stats", "anim-compose"].contains(screen) { c.activate(nil) }
        if screen == "library" { return }
        if screen == "compose" { c.openCompose(demoCompose()); return }
        // كأن إصبعًا نقر الزر: تخرج النافذة منه وتعود إليه (أماكن الأزرار في iPad Pro 13 بالعرض)
        if screen == "anim-settings" { loop(open: { TouchOrigin.record(CGPoint(x: 89, y: 418)); c.settingsOpen = true }, close: { c.settingsOpen = false }); return }
        if screen == "anim-stats" { loop(open: { TouchOrigin.record(CGPoint(x: 131, y: 953)); c.statsOpen = true }, close: { c.statsOpen = false }); return }
        if screen == "anim-compose" { loop(open: { TouchOrigin.record(CGPoint(x: 1292, y: 120)); c.openCompose(demoCompose()) }, close: { c.composeOpen = false }); return }
        if screen == "signin" { c.loginSeen = false; return }
        if screen == "settings" { c.settingsOpen = true; return }
        if screen == "settings-study" { SettingsView.startPage = .study; c.settingsOpen = true; return }
        if screen == "timerlib" { c.startPomodoro(); return }
        if screen == "nested", let lab = c.sections.first(where: { depthOf($0) == 1 && !c.childrenOf($0).isEmpty }) {
            c.libraryFolder = lab; c.libraryFilter = .all; return
        }
        if screen == "libsearch" { c.librarySearchRequest = I18n.english ? "pharm" : "الأدوية"; return }
        if screen == "toast" { c.moveDocs([e.id], c.sections.first(where: { depthOf($0) == 2 }) ?? ""); return }
        if screen == "movedoc" { c.libraryMoveRequest = [e.id]; return }
        if screen == "coversheet" { c.librarySheetRequest = "cover:" + e.id; return }
        if screen == "newnote" { c.librarySheetRequest = "newnote"; return }
        if screen == "sharesubject" { c.librarySheetRequest = "share:" + subjectOf(e.folder); return }
        if screen == "importcards" { c.librarySheetRequest = "importcards"; return }
        if screen == "importcards-preview" {
            CardImportSheet.demoText = I18n.english
                ? "Question | Answer\nWhat do penicillins inhibit? | Cell wall synthesis (transpeptidase)\nWhich subunit do aminoglycosides bind? | The 30S ribosomal subunit\nMain side effect of aminoglycosides? | Nephrotoxicity and ototoxicity\nDrug of choice for syphilis? | Benzathine penicillin G\nWhat does vancomycin bind? | D-Ala-D-Ala terminus\nMacrolides act on? | The 50S subunit\nnot a card line"
                : "السؤال | الجواب\nعلى ماذا يؤثر البنسلين؟ | يمنع بناء الجدار الخلوي (الترانسببتيداز)\nبأي وحدة يرتبط الأمينوغليكوزيد؟ | الوحدة الريبوسومية 30S\nأهم أعراض الأمينوغليكوزيد الجانبية؟ | سمية كلوية وسمعية\nالدواء المفضل لعلاج الزهري؟ | بنزاثين بنسلين G\nبماذا يرتبط الفانكومايسين؟ | طرف D-Ala-D-Ala\nأين تعمل الماكروليدات؟ | الوحدة 50S\nسطر ليس بطاقة"
            c.librarySheetRequest = "importcards"; return
        }
        if screen == "stats" { c.statsOpen = true; return }
        if screen == "cards" { c.openDeck = "*"; return }
        if screen == "paywall" {
            Premium.shared.endTest()
            Premium.shared.paywallOpen = true
            return
        }
        if screen == "subject" { c.libraryFolder = c.entry(e.id)?.folder; c.libraryFilter = .all; return }
        if screen == "mapdoc", let m = c.library.first(where: { $0.isMap }) {
            let s = DocSession(entry: m)
            s.edit { d in d.map = MindMapData(title: m.name, branches: [
                MapNodeData(text: "β-lactams", children: [MapNodeData(text: "Penicillin"), MapNodeData(text: "Amoxicillin")]),
                MapNodeData(text: "Macrolides", children: [MapNodeData(text: "Azithromycin")])
            ]) }
            s.flush()
            c.openDocument(m.id)
            return
        }
        c.openDocument(e.id)
        guard let s = c.tabs.first(where: { $0.id == e.id }) else { return }
        DispatchQueue.main.asyncAfter(deadline: .now() + 1.2) {
            switch screen {
            case "pages": s.drawerOpen = true
            case "summary": s.summaryOpen = true
            case "menu": s.pageMenuOpen = true
            case "penbar": c.selectTool(.fountain); c.penBarOpen = true
            case "highlighter": c.toolbarStyle = .classic; c.selectTool(.highlighter)
            case "stickers": s.trayMode = "stickers"
            case "map": s.mapOpen = true
            case "mapmulti": MindMapView.demoMultiSelect = true; s.mapOpen = true
            case "summaryjump":
                s.summaryOpen = true
                DispatchQueue.main.asyncAfter(deadline: .now() + 1) { s.summaryFocus = s.allMarks().last?.id }
            case "split":
                if let n = c.library.first(where: { $0.isNote }) { c.openSplit(n.id) }
            case "search": s.openSearch(); s.searchQuery = "penicillin"; s.runSearch()
            // شريط الإدراج مفتوحًا، ونافذة المؤقت، وكبسولة التكبير (تظهر أثناء التكبير فقط)
            case "insert": s.insertBarOpen = true
            case "timer": c.startPomodoro(); c.choosePomoSubject(c.folders.first ?? "")
            case "timerchip": c.startPomodoro(); c.pomoCollapsed = true
            case "zoompill":
                // تكبير وتصغير متتاليان: الكبسولة تبقى ظاهرة لحظة الالتقاط
                var zoomIn = true
                Timer.scheduledTimer(withTimeInterval: 1.2, repeats: true) { _ in
                    s.zoomHook?(zoomIn ? 1.25 : 0.8)
                    zoomIn.toggle()
                }
            case "shapes": c.selectTool(.ballpoint); c.shapeActive = true
            case "focus": c.focusMode = true
            // تحديد نص بمقبضيه على الصفحة الظاهرة
            case "textsel":
                if let pg = s.pdf?.page(at: s.currentPage), let n = pg.string?.count, n > 60 {
                    s.textSel = pg.selection(for: NSRange(location: min(30, n / 4), length: min(220, n / 2)))
                }
            case "night": c.nightPages = true
            case "photos": s.trayMode = "photos"
            case "tapemenu":
                c.tapeActive = true
                DispatchQueue.main.asyncAfter(deadline: .now() + 1) { c.tapeMenuOpen = true }
            // الشريط الذي يظهر بضغطة مطوّلة على مكان فارغ في الصفحة (لصق / صورة / …)
            // على الصفحة الظاهرة (المستند يُفتح على آخر صفحة قُرئت، لا على الأولى)، في مكان فارغ أعلاها
            case "paste":
                let pg = s.currentPage
                let sz = s.pageSize(pg)
                s.pasteAt = PastePoint(page: pg, at: CGPoint(x: sz.width * 0.5, y: sz.height * 0.06))
            case "anim-paste":
                let pg = s.currentPage
                let sz = s.pageSize(pg)
                loop(open: { s.pasteAt = PastePoint(page: pg, at: CGPoint(x: sz.width * 0.5, y: sz.height * 0.06)) }, close: { s.pasteAt = nil })
            case "anim-stickers": loop(open: { s.trayMode = "stickers" }, close: { s.trayMode = nil })
            case "anim-tape":
                c.tapeActive = true
                loop(open: { c.tapeMenuOpen = true }, close: { c.tapeMenuOpen = false })
            case "anim-sizepopup":
                c.selectTool(.fountain); c.penBarOpen = true
                loop(open: { NotificationCenter.default.post(name: .demoSizePopup, object: 1) },
                     close: { NotificationCenter.default.post(name: .demoSizePopup, object: nil) })
            case "anim-penbar": loop(open: { c.penBarOpen = true }, close: { c.penBarOpen = false })
            default: break
            }
        }
    }

    /// يفتح النافذة ويغلقها مرتين: أول فتح بعد start ثانية، وتبقى مفتوحة hold ثانية.
    private static func loop(start: Double = 6, times: Int = 2, hold: Double = 2.6, gap: Double = 1.6,
                             open: @escaping () -> Void, close: @escaping () -> Void) {
        for k in 0..<times {
            let t = start + Double(k) * (hold + gap)
            DispatchQueue.main.asyncAfter(deadline: .now() + t) { open() }
            DispatchQueue.main.asyncAfter(deadline: .now() + t + hold) { close() }
        }
    }

    /// نافذة استيراد عدة ملفات PDF بثلاث نسخ من ملف العرض بأسماء مختلفة.
    private static func demoCompose() -> ComposeRequest {
        let fm = FileManager.default
        let dir = fm.temporaryDirectory.appendingPathComponent("demo-compose", isDirectory: true)
        try? fm.createDirectory(at: dir, withIntermediateDirectories: true)
        let names = I18n.english ? ["Lecture 1", "Lecture 2", "Lecture 3"] : ["المحاضرة ١", "المحاضرة ٢", "المحاضرة ٣"]
        let urls: [URL] = names.map { n in
            let u = dir.appendingPathComponent(n + ".pdf")
            if !fm.fileExists(atPath: u.path) { try? fm.copyItem(at: URL(fileURLWithPath: path), to: u) }
            return u
        }
        return ComposeRequest(pdf: true, items: urls.map { ComposeItem(url: $0) })
    }
}

extension Notification.Name { static let demoSizePopup = Notification.Name("demoSizePopup") }
