import UIKit
import PDFKit

/// وضع العرض التجريبي (لقطات المحاكي في CI فقط):
///   -hamishDemo /path/file.pdf   يستورد الملف ويملؤه بأمثلة (كتابة، تظليل، ملاحظة، نص، ملصق، مواد، بطاقات، خريطة)
///   -hamishScreen <name>         يفتح شاشة معيّنة لالتقاط صورتها
///   -hamishDark / -hamishLight    الثيم الداكن أو الفاتح
///   شاشات anim-*: تفتح نافذة وتغلقها مرتين بعد 6 ثوانٍ (لتسجيل فيديو الحركة)
enum Demo {
    private static var path = ""
    /// لقطة نافذة الأجزاء: تفتح مباشرة فوق نافذة المشاركة.
    static var sharePartsOpen = false

    static func run(args: [String]) {
        guard let i = args.firstIndex(of: "-hamishDemo"), i + 1 < args.count else { return }
        let path = args[i + 1]
        Demo.path = path
        let screen = args.firstIndex(of: "-hamishScreen").flatMap { $0 + 1 < args.count ? args[$0 + 1] : nil } ?? "reader"
        let c = AppController.shared
        c.skipLogin()
        // اللغة لكل تشغيل: الإنجليزية بالوسيط، وإلا العربية (لا تبقى لغة تشغيل سابق)
        let lang = args.firstIndex(of: "-hamishLang").flatMap { $0 + 1 < args.count ? AppLang(rawValue: args[$0 + 1]) : nil }
        c.setLanguage(lang ?? (args.contains("-hamishEnglish") ? .en : .ar))
        if args.contains("-hamishLight") { c.setTheme(.light) }
        if args.contains("-hamishDark") { c.setTheme(.navy) }
        c.nightPages = args.contains("-hamishNight")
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

    /// ملف مادة حقيقي يُكتب ثم يُتلف بايت داخل مستنده الثاني ويُقطع آخره (بلا فهرس)، ثم يُستورد:
    /// تظهر رسالة الاستيراد المتسامح بأسماء ما تلف.
    private static func demoDamagedImport(_ subject: String) {
        let c = AppController.shared
        let docs = c.library.filter { inFolder($0.folder, subject) && !$0.isMap }
        guard docs.count >= 2 else { return }
        let u = FileManager.default.temporaryDirectory.appendingPathComponent("demo-damaged.hamish")
        try? FileManager.default.removeItem(at: u)
        guard (try? SubjectPackage.write(to: u, subject: subject, docs: docs, sections: [], exam: nil, cards: [], parts: .init())) != nil,
              let z = try? Zip.Reader(url: u), let bad = z.entry("d/1/main"), var d = try? Data(contentsOf: u) else { return }
        let at = Int(bad.offset) + 30 + "d/1/main".utf8.count + Int(bad.csize / 2)
        d[at] ^= 0xFF
        // قطع الفهرس: يُقرأ الملف بالترتيب
        if let cd = d.range(of: Data([0x50, 0x4b, 0x01, 0x02])) { d = d.prefix(cd.lowerBound) }
        try? d.write(to: u)
        guard let m = SubjectPackage.readManifest(u) else { return }
        SubjectPackage.runImport(u, m, target: SubjectPackage.freeName(subject, taken: c.folders), merge: false, addCards: false)
    }

    /// مستندات في مواضيع مختلفة وأيام مختلفة لنافذة «فتح جنبًا إلى جنب».
    private static func splitDocs(besides e: DocEntry) {
        let c = AppController.shared, en = I18n.english
        let list: [(String, String, UInt32)] = [
            (en ? "Lecture 7" : "المحاضرة 7", en ? "Anatomy" : "التشريح", 0xFF1F6F6B), (en ? "Lecture 6" : "المحاضرة 6", en ? "Anatomy" : "التشريح", 0xFF1F6F6B),
            (en ? "Chapter 3 summary" : "ملخص الفصل 3", en ? "Physiology" : "علم وظائف الأعضاء", 0xFF7A3E48), (en ? "Study plan" : "خطة الدراسة", "", 0xFFC9962B),
            (en ? "Lab report" : "تقرير المختبر", en ? "Physiology" : "علم وظائف الأعضاء", 0xFF7A3E48), (en ? "Old exam" : "امتحان سابق", en ? "Anatomy" : "التشريح", 0xFF3B4F7A)]
        for (i, d) in list.enumerated() where !c.library.contains(where: { $0.name == d.0 }) {
            guard var n = c.repo.createNote(name: d.0, choice: PaperChoice(kind: "lined", color: 0xFFFFFFFF, size: "a4", landscape: false), folder: d.1) else { continue }
            n.coverColor = d.2
            n.addedAt = nowMs() - Int64(i) * 86_400_000
            n.lastOpened = n.addedAt
            c.library.append(n)
        }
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
        c.setExamDate(I18n.english ? "Anatomy" : "التشريح", Calendar.current.date(byAdding: .day, value: 3, to: Date()))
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
                MapNodeData(text: I18n.english ? "DNA" : "الحمض النووي", children: [MapNodeData(text: "Fluoroquinolones"),
                    MapNodeData(text: I18n.english ? "Inhibit DNA gyrase and topoisomerase IV, so the bacterium cannot copy its DNA and dies during division." : "تثبط إنزيم الجيراز والتوبوإيزوميراز 4 فلا تستطيع البكتيريا نسخ حمضها النووي وتموت أثناء الانقسام.", children: [
                        MapNodeData(text: I18n.english ? "Avoid in children and pregnancy because of cartilage damage; tendon rupture is a known side effect." : "تُتجنب عند الأطفال والحوامل لأنها تؤذي الغضاريف، ومن آثارها الجانبية المعروفة تمزق الأوتار.")
                    ])])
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

    /// خطوط بالقلم حول نصوص الصفحة الظاهرة: دائرة وسهم وكتابة متصلة بقلم الحبر، تظليل، خط متموج، وعلامة صح.
    private static func demoWrite(_ s: DocSession) {
        let c = AppController.shared
        let idx = s.currentPage
        guard let pg = s.pdf?.page(at: idx) else { return }
        let W = s.pageSize(idx).width, H = s.pageSize(idx).height
        func rect(_ q: String) -> CGRect? {
            guard let sel = s.pdf?.findString(q, withOptions: .caseInsensitive).first(where: { $0.pages.first == pg }) else { return nil }
            let rs = s.selectionRects(sel, page: pg)
            guard let f = rs.first else { return nil }
            return rs.dropFirst().reduce(f.scaled(W)) { $0.union($1.scaled(W)) }
        }
        // ضغط القلم: خفيف في البداية والنهاية، أقوى في الوسط
        func pressed(_ pts: [CGPoint]) -> [(CGPoint, CGFloat)] {
            let n: CGFloat = CGFloat(max(1, pts.count - 1))
            return pts.enumerated().map { (i: Int, p: CGPoint) -> (CGPoint, CGFloat) in
                let f: CGFloat = 0.35 + 0.55 * sin(CGFloat.pi * CGFloat(i) / n)
                return (p, f)
            }
        }
        func write(_ t: Tool, _ color: UInt32, _ strokes: [[CGPoint]]) {
            c.selectTool(t)
            c.setColor(color)
            s.demoInkHook?(idx, strokes.map(pressed))
        }
        func seg(_ a: CGPoint, _ b: CGPoint, _ n: Int = 24, bow: CGFloat = 0) -> [CGPoint] {
            (0...n).map { k in
                let t: CGFloat = CGFloat(k) / CGFloat(n)
                let dy: CGFloat = sin(t * CGFloat.pi) * bow
                return CGPoint(x: a.x + (b.x - a.x) * t, y: a.y + (b.y - a.y) * t + dy)
            }
        }
        let title = rect("Ribosome map") ?? CGRect(x: W * 0.08, y: H * 0.2, width: W * 0.35, height: W * 0.03)
        // دائرة حول العنوان (تتجاوز بدايتها قليلًا كما باليد)
        let cx = title.midX, cy = title.midY, rx = title.width / 2 + W * 0.03, ry = title.height / 2 + W * 0.02
        let ell = (0...110).map { k -> CGPoint in
            let a: CGFloat = -CGFloat.pi * 0.95 + CGFloat(k) / 110 * CGFloat.pi * 2.15
            let wob: CGFloat = 1 + 0.035 * sin(a * 3)
            let x: CGFloat = cx + rx * cos(a) * wob
            let y: CGFloat = cy + ry * sin(a) * wob
            return CGPoint(x: x, y: y)
        }
        write(.fountain, 0xFF1565C0, [ell])
        // سهم إليها، ثم كتابة متصلة بعده
        let tip = CGPoint(x: title.maxX + W * 0.045, y: cy - W * 0.004)
        let tail = CGPoint(x: tip.x + W * 0.15, y: cy - W * 0.045)
        let ang = atan2(tip.y - tail.y, tip.x - tail.x)
        let hl = W * 0.024
        let h1 = CGPoint(x: tip.x - hl * cos(ang - 0.5), y: tip.y - hl * sin(ang - 0.5))
        let h2 = CGPoint(x: tip.x - hl * cos(ang + 0.5), y: tip.y - hl * sin(ang + 0.5))
        let head: [CGPoint] = [h1, tip, h2]
        write(.fountain, 0xFF1565C0, [seg(tail, tip, 30, bow: W * 0.012), head])
        let base = CGPoint(x: tail.x + W * 0.015, y: tail.y + W * 0.006)
        let loops = (0...220).map { k -> CGPoint in
            let t: CGFloat = CGFloat(k) / 220 * 9 * CGFloat.pi
            let x: CGFloat = base.x + t * W * 0.0042 - W * 0.009 * sin(t)
            let rise: CGFloat = W * 0.008 * (1 - cos(t))
            let drift: CGFloat = sin(t / 9) * W * 0.004
            return CGPoint(x: x, y: base.y - rise - drift)
        }
        write(.fountain, 0xFF1A1A1A, [loops])
        // تظليل سطر
        if let m = rect("Mnemonic") {
            write(.highlighter, 0xFFFFEB3B, [seg(CGPoint(x: m.minX - W * 0.02, y: m.midY), CGPoint(x: m.maxX + W * 0.22, y: m.midY), 40)])
        }
        // خط متموج أحمر تحت سطر
        if let f = rect("Figure 0.1") {
            let y = f.maxY + W * 0.01, x0 = f.minX, len = W * 0.42
            let wave = (0...140).map { k -> CGPoint in
                let t: CGFloat = CGFloat(k) / 140
                let dy: CGFloat = sin(t * 26 * CGFloat.pi) * W * 0.004
                return CGPoint(x: x0 + len * t, y: y + dy)
            }
            write(.ballpoint, 0xFFD32F2F, [wave])
        }
        // علامة صح بقلم الرصاص
        if let r = rect("30S inhibitors") {
            let o = CGPoint(x: r.maxX + W * 0.025, y: r.midY)
            let mid = CGPoint(x: o.x + W * 0.012, y: o.y + W * 0.014)
            let end = CGPoint(x: o.x + W * 0.04, y: o.y - W * 0.022)
            let check: [CGPoint] = seg(o, mid, 10) + seg(mid, end, 16)
            write(.pencil, 0xFF2E7D32, [check])
        }
        c.selectTool(.fountain)
    }

    /// صفحة «كل الأدوات»: نص، أشكال، صورة، ملصقات، شريط لاصق، ملاحظة لاصقة (الكتابة والتظليل والليزر بعد الفتح).
    private static func seedAllTools(_ n: DocEntry) {
        let c = AppController.shared
        let s = DocSession(entry: n)
        guard let pid = s.pageId(0) else { return }
        let W = s.pageSize(0).width, H = s.pageSize(0).height
        // صورة مرسومة (رسم بياني ملوّن) تُحفظ في مجلد المستند
        let pic = UIGraphicsImageRenderer(size: CGSize(width: 800, height: 600)).image { ctx in
            let g = ctx.cgContext
            let colors = [UIColor(red: 0.11, green: 0.21, blue: 0.36, alpha: 1).cgColor, UIColor(red: 0.18, green: 0.44, blue: 0.86, alpha: 1).cgColor] as CFArray
            if let grad = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: colors, locations: [0, 1]) {
                g.drawLinearGradient(grad, start: .zero, end: CGPoint(x: 800, y: 600), options: [])
            }
            let bars: [(CGFloat, UIColor)] = [(0.45, .systemYellow), (0.7, .systemGreen), (0.35, .systemPink), (0.85, .systemTeal), (0.6, .systemOrange)]
            for (i, b) in bars.enumerated() {
                b.1.setFill()
                UIBezierPath(roundedRect: CGRect(x: 90 + CGFloat(i) * 130, y: 540 - 440 * b.0, width: 90, height: 440 * b.0), cornerRadius: 14).fill()
            }
            UIColor.white.withAlphaComponent(0.85).setStroke()
            let axis = UIBezierPath(); axis.move(to: CGPoint(x: 60, y: 60)); axis.addLine(to: CGPoint(x: 60, y: 545)); axis.addLine(to: CGPoint(x: 760, y: 545))
            axis.lineWidth = 6; axis.stroke()
        }
        let file = "demo-chart.png"
        try? FileManager.default.createDirectory(at: c.repo.mediaDir(n.id), withIntermediateDirectories: true)
        try? pic.pngData()?.write(to: c.repo.mediaDir(n.id).appendingPathComponent(file))
        // أشكال: مستطيل، دائرة مملوءة، مثلث، سهم
        var shapes: [InkStroke] = []
        func rect(_ r: CGRect) -> [CGPoint] { [CGPoint(x: r.minX, y: r.minY), CGPoint(x: r.maxX, y: r.minY), CGPoint(x: r.maxX, y: r.maxY), CGPoint(x: r.minX, y: r.maxY), CGPoint(x: r.minX, y: r.minY)] }
        let row = H * 0.36
        shapes.append(InkStroke(points: rect(CGRect(x: W * 0.07, y: row, width: W * 0.2, height: H * 0.09)), color: 0xFF1565C0, width: 2.6))
        let cc = CGPoint(x: W * 0.4, y: row + H * 0.045), rr = H * 0.048
        let ring: [CGPoint] = (0...72).map { k -> CGPoint in
            let a: CGFloat = CGFloat(k) / 72 * 2 * CGFloat.pi
            return CGPoint(x: cc.x + cos(a) * rr, y: cc.y + sin(a) * rr)
        }
        var circle = InkStroke(points: ring, color: 0xFF2E7D32, width: 2.6)
        circle.shapeFill = true
        shapes.append(circle)
        let t0 = CGPoint(x: W * 0.58, y: row + H * 0.09), t1 = CGPoint(x: W * 0.66, y: row), t2 = CGPoint(x: W * 0.74, y: row + H * 0.09)
        shapes.append(InkStroke(points: [t0, t1, t2, t0], color: 0xFFC62828, width: 2.6))
        let a0 = CGPoint(x: W * 0.79, y: row + H * 0.08), a1 = CGPoint(x: W * 0.93, y: row + H * 0.01)
        let ang = atan2(a1.y - a0.y, a1.x - a0.x), hl = W * 0.03
        shapes.append(InkStroke(points: [a0, a1], color: 0xFF6A1B9A, width: 2.6))
        shapes.append(InkStroke(points: [CGPoint(x: a1.x - hl * cos(ang - 0.45), y: a1.y - hl * sin(ang - 0.45)), a1,
                                         CGPoint(x: a1.x - hl * cos(ang + 0.45), y: a1.y - hl * sin(ang + 0.45))], color: 0xFF6A1B9A, width: 2.6))
        for (i, _) in shapes.enumerated() { shapes[i].t = InkKey.now() + Int64(i) }
        s.setInk(pid, InkDrawing(strokes: shapes), record: false)
        s.edit { d in
            d.boxes.append(TextBox(id: UUID().uuidString, page: pid, x: W * 0.07, y: H * 0.045, w: W * 0.86,
                                   text: L("تجربة كل الأدوات في صفحة واحدة", "Every tool on one page"), color: 0xFF1B365D, size: 24, bold: true))
            d.images.append(ImageItem(id: UUID().uuidString, file: file, page: pid, x: W * 0.07, y: H * 0.52, w: W * 0.46, aspect: 4.0 / 3.0))
            d.tapes.append(Tape(page: pid, pts: [W * 0.04, H * 0.535, W * 0.15, H * 0.505], width: 20, color: 0xFFF2A65A, style: TapeStyle.washi))
            for (i, k) in ["brain", "heart", "dna", "microscope"].enumerated() {
                let sx: CGFloat = W * (0.6 + 0.17 * CGFloat(i % 2))
                let sy: CGFloat = H * (0.53 + 0.085 * CGFloat(i / 2))
                d.images.append(ImageItem(id: UUID().uuidString, file: "sticker:" + k, page: pid, x: sx, y: sy, w: W * 0.12, aspect: 1))
            }
            d.images.append(ImageItem(id: UUID().uuidString, file: "sticker:" + badgeKey(L("مهم", "Important"), 0xFFD9467A), page: pid, x: W * 0.6, y: H * 0.71, w: W * 0.2, aspect: 2.4))
            d.notes.append(StickyNote(id: UUID().uuidString, page: pid, x: W * 0.6, y: H * 0.79, w: W * 0.32, h: W * 0.22,
                                      color: 0xFFFFF59D, text: L("ملاحظة لاصقة: راجع الرسم البياني", "Sticky note: review the chart")))
            d.boxes.append(TextBox(id: UUID().uuidString, page: pid, x: W * 0.07, y: H * 0.88, w: W * 0.48,
                                   text: L("نص مكتوب بأداة النص", "Typed with the text tool"), color: 0xFFC62828, size: 15))
        }
        s.flush()
    }

    /// بعد الفتح: كتابة بأقلام مختلفة، تظليل فوقها، وأثر ليزر ظاهر.
    private static func writeAllTools(_ s: DocSession) {
        let c = AppController.shared
        let W = s.pageSize(0).width, H = s.pageSize(0).height
        func pressed(_ pts: [CGPoint]) -> [(CGPoint, CGFloat)] {
            let n = CGFloat(max(1, pts.count - 1))
            return pts.enumerated().map { (i: Int, p: CGPoint) -> (CGPoint, CGFloat) in
                let f: CGFloat = 0.35 + 0.55 * sin(CGFloat.pi * CGFloat(i) / n)
                return (p, f)
            }
        }
        func write(_ t: Tool, _ color: UInt32, _ strokes: [[CGPoint]]) {
            c.selectTool(t); c.setColor(color)
            s.demoInkHook?(0, strokes.map(pressed))
        }
        // كتابة متصلة (حلقات) بثلاثة أقلام على أسطر الورقة
        func cursive(_ x0: CGFloat, _ y: CGFloat, _ len: CGFloat, _ loopsN: CGFloat) -> [CGPoint] {
            (0...260).map { k -> CGPoint in
                let full: CGFloat = loopsN * 2 * CGFloat.pi
                let t: CGFloat = CGFloat(k) / 260 * full
                let px: CGFloat = x0 + t / full * len - W * 0.008 * sin(t)
                let py: CGFloat = y - W * 0.011 * (1 - cos(t)) - sin(t / 5) * W * 0.003
                return CGPoint(x: px, y: py)
            }
        }
        write(.fountain, 0xFF1A1A1A, [cursive(W * 0.08, H * 0.165, W * 0.55, 11)])
        write(.ballpoint, 0xFF1565C0, [cursive(W * 0.08, H * 0.225, W * 0.7, 14)])
        write(.pencil, 0xFF5D4037, [cursive(W * 0.08, H * 0.285, W * 0.4, 8)])
        // تظليل فوق السطر الأول
        write(.highlighter, 0xFFFFEB3B, [(0...40).map { k in CGPoint(x: W * 0.07 + W * 0.58 * CGFloat(k) / 40, y: H * 0.157) }])
        // الليزر (أثر مستمر) يمر حول الأشكال
        c.laserMode = .line
        c.selectTool(.laser)
        let trail: [CGPoint] = (0...160).map { k -> CGPoint in
            let t: CGFloat = CGFloat(k) / 160
            let ty: CGFloat = 0.49 + 0.025 * sin(t * 3 * CGFloat.pi)
            return CGPoint(x: W * (0.1 + 0.8 * t), y: H * ty)
        }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { s.demoLaserHook?(0, trail) }
    }

    private static func show(_ screen: String, _ e: DocEntry) {
        let c = AppController.shared
        c.nightPages = screen == "night" || ProcessInfo.processInfo.arguments.contains("-hamishNight")
        c.toolbarStyle = screen == "highlighter" ? .classic : .penBar
        // ما تتركه لقطة سابقة: الأحجام والقائمة المغلقة والمواعيد والألوان
        c.toolbarScale = screen.hasPrefix("bars80") ? 0.8 : (["bars130": 1.3, "bars95": 0.95, "bars105": 1.05][screen] ?? 1)
        c.iconScale = screen == "bars80-icons" ? 1.3 : 1
        c.coverScale = screen == "libsmall" ? 0.8 : (screen == "libbig" ? 1.3 : 1)
        c.sidebarHidden = screen == "libwide"
        c.examShowDate = screen == "examdate"
        for f in c.folders + c.sections { c.setFolderColor(f, .blue) }
        for f in c.folders { c.setExamDate(f, nil) }
        c.penBarOpen = false
        c.shapeActive = false
        c.selectTool(.fountain)
        if ["library", "subject", "cards", "stats", "settings", "paywall", "signin", "compose", "timerlib", "settings-study",
            "nested", "libsearch", "movedoc", "toast", "coversheet", "newnote", "sharesubject", "importcards", "importcards-preview",
            "shareparts", "sharefolder", "subjectimport", "subjectdamaged", "undodoc", "undosubject", "deletesubject", "importcards-wrapped", "newcard",
            "foldermenu", "sectionmenu", "cardschoice", "looseonly", "lockset", "lockopen", "lockopen-ok", "lockchange",
            "libcolors", "libcolorsub", "libsmall", "libbig", "libwide", "newtopic", "exam", "examwheel", "examdate", "sizes", "liball", "openmany", "libfav", "librecent", "libnotabs", "anim-settings", "anim-stats", "anim-compose", "docmenu", "toolbarcustom", "widgets-home", "widgets-home-dark"].contains(screen) || screen.hasPrefix("cards-") { c.activate(nil) }
        // شكل المكتبة مع شريط التبويبات الأزرق
        if ProcessInfo.processInfo.arguments.contains("-hamishTab") { c.openDocument(e.id); c.activate(nil) }
        if screen == "library" { return }
        // خطوات الجولة: 1–3 في المكتبة، والباقي في المستند
        if screen.hasPrefix("tour-"), let n = Int(screen.dropFirst(5)), let st = AppTour.Step(rawValue: n - 1) {
            if st.inLibrary { c.libraryFolder = nil; c.libraryFilter = .recent; c.activate(nil) } else { c.openDocument(e.id) }
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.5) { AppTour.shared.show(st) }
            return
        }
        if screen.hasPrefix("toolbarcustom-"), let i = ToolCatalog.all.firstIndex(where: { $0.id == screen.dropFirst(14) }) {
            ToolbarCustomizeSheet.startTool = i
            c.activate(nil)
            SettingsView.demoToolbar = true
            c.settingsOpen = true
            return
        }
        if screen == "settings-about" { c.activate(nil); SettingsView.startPage = .about; c.settingsOpen = true; return }
        if screen == "libnotabs" { c.tabs.map { $0.id }.forEach { c.closeTab($0, wait: false) }; return }
        // ملاحظات كثيرة، ومجلد فيه أكثر من عشرة: «فتح» في شريط التحديد (testOpenMany)
        if screen == "openmany" {
            // ما تركته لقطة سابقة
            for x in c.strip where x.id != e.id { c.closeTab(x.id, wait: false) }
            c.library.removeAll { $0.folder == "Slides" }
            if !c.folders.contains("Slides") { c.addFolder("Slides") }
            for i in 1...12 {
                guard let n = c.repo.createNote(name: "Slides \(i)", choice: PaperChoice(kind: "lined", color: 0xFFFFFFFF, size: "a4", landscape: false), folder: "Slides") else { return }
                c.library.append(n)
            }
            c.saveLibrary()
            c.libraryFolder = nil; c.libraryFilter = .all
            return
        }
        if screen == "liball" { c.libraryFolder = nil; c.libraryFilter = .all; return }
        if screen == "libfav" || screen == "librecent" { c.libraryFolder = nil; c.libraryFilter = screen == "libfav" ? .favorites : .recent; return }
        if screen == "compose" { c.openCompose(demoCompose()); return }
        // كأن إصبعًا نقر الزر: تخرج النافذة منه وتعود إليه (أماكن الأزرار في iPad Pro 13 بالعرض)
        if screen == "anim-settings" { loop(open: { TouchOrigin.record(CGPoint(x: 89, y: 418)); c.settingsOpen = true }, close: { c.settingsOpen = false }); return }
        if screen == "anim-stats" { loop(open: { TouchOrigin.record(CGPoint(x: 131, y: 953)); c.statsOpen = true }, close: { c.statsOpen = false }); return }
        if screen == "anim-compose" { loop(open: { TouchOrigin.record(CGPoint(x: 1292, y: 120)); c.openCompose(demoCompose()) }, close: { c.composeOpen = false }); return }
        if screen == "signin" { c.loginSeen = false; return }
        if screen == "settings" { c.settingsOpen = true; return }
        if screen == "toolbarcustom" { SettingsView.demoToolbar = true; c.settingsOpen = true; return }
        if screen == "docmenu" { c.libraryFolder = c.entry(e.id)?.folder; c.libraryFilter = .all; DocCard.demoMenuFor = e.id
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) { c.demoMenuTick += 1 }; return }
        if screen.hasPrefix("widgets-home") { c.demoGallery = screen.hasSuffix("dark") ? -3 : 3; return }
        // محرر فارغ (ملاحظة جديدة بلا كتابة)، وصفحة فيها كل الأدوات معًا
        if showNew(screen, e, folder: URL(fileURLWithPath: path).deletingLastPathComponent()) { return }
        if screen == "blanknote" || screen == "allinone" {
            let name = screen == "blanknote" ? L("ملاحظة جديدة", "New note") : L("كل الأدوات", "All tools")
            guard let n = c.repo.createNote(name: name, choice: PaperChoice(kind: "lined", color: 0xFFFFFFFF, size: "a4", landscape: false), folder: "") else { return }
            c.library.append(n)
            c.saveLibrary()
            if screen == "allinone" { seedAllTools(n) }
            c.openDocument(n.id)
            if screen == "allinone", let s = c.tabs.first(where: { $0.id == n.id }) {
                // تصغير حتى تظهر الصفحة كلها (العرض الافتراضي يملأ عرض الشاشة)
                DispatchQueue.main.asyncAfter(deadline: .now() + 1.2) { s.fitHook?() }
                DispatchQueue.main.asyncAfter(deadline: .now() + 2.2) { writeAllTools(s) }
            }
            return
        }
        if ["libcolors", "libcolorsub", "exam", "examwheel", "examdate"].contains(screen) {
            // ألوان، ومواعيد: بعد أيام، وبعد ساعات، وانتهى اليوم
            let now = Date(), cal = Calendar.current, colors: [FolderColor] = [.green, .orange, .purple]
            func min(_ d: Date) -> Int { cal.component(.hour, from: d) * 60 + cal.component(.minute, from: d) }
            for (i, f) in c.folders.enumerated() where i < 3 { c.setFolderColor(f, colors[i]) }
            for (i, f) in c.sections.enumerated() where i % 2 == 0 { c.setFolderColor(f, [.red, .teal, .pink][i / 2 % 3]) }
            let top = subjectOf(c.entry(e.id)?.folder ?? e.folder)
            for (i, f) in c.folders.filter({ $0 != top }).enumerated() {
                let at = i == 0 ? now.addingTimeInterval(4.5 * 3600) : cal.startOfDay(for: now)
                c.setExamDate(f, at, minute: i == 0 ? min(at) : 0)
            }
            c.setExamDate(top, cal.date(byAdding: .day, value: 5, to: now), minute: 14 * 60)
            c.libraryFolder = screen == "libcolors" ? nil : top
            c.libraryFilter = .all
            if screen == "examwheel" { ExamDateSheet.demoWheel = true }
            if screen.hasPrefix("examw") || screen == "exam" { DispatchQueue.main.asyncAfter(deadline: .now() + 1) { c.librarySheetRequest = "exam:" + top } }
            return
        }
        if ["libsmall", "libbig", "libwide"].contains(screen) { c.libraryFolder = nil; c.libraryFilter = .all; return }
        if screen == "newtopic" { c.librarySheetRequest = "newtopic"; return }
        if screen == "sizes" { SettingsView.startPage = .appearance; c.settingsOpen = true; return }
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
        if screen == "shareparts" { sharePartsOpen = true; c.librarySheetRequest = "share:" + subjectOf(e.folder); return }
        if screen == "sharefolder", let f = c.sections.first(where: { depthOf($0) == 1 && subjectOf($0) == subjectOf(e.folder) }) {
            c.libraryFolder = f; c.libraryFilter = .all
            c.librarySheetRequest = "share:" + f; return
        }
        if screen == "subjectimport" {
            let subject = subjectOf(e.folder)
            var p = SubjectPackage.Pending(url: URL(fileURLWithPath: path), subject: subject,
                                           count: c.library.filter { inFolder($0.folder, subject) }.count)
            p.cards = max(1, c.cards.filter { inFolder($0.folder, subject) }.count)
            p.folders = c.sections.filter { $0.hasPrefix(subject + "/") }.count
            c.subjectImportPending = p
            return
        }
        if screen == "subjectdamaged" { demoDamagedImport(subjectOf(e.folder)); return }
        // الحذف مع التراجع: نسخة مؤقتة تُحذف (لا يضيع شيء من بيانات اللقطات الأخرى)
        if screen == "undodoc" || screen == "undosubject" || screen == "deletesubject" {
            let subject = I18n.english ? "Old notes" : "ملاحظات قديمة"
            let name = I18n.english ? "Lecture 1 (old)" : "المحاضرة الأولى (قديمة)"
            c.library.removeAll { $0.name == name }
            if !c.folders.contains(subject) { _ = c.addFolder(subject) }
            guard let copy = c.repo.importPDF(from: URL(fileURLWithPath: path), name: name, folder: screen == "undodoc" ? "" : subject) else { return }
            c.library.insert(copy, at: 0)
            c.addCard(front: I18n.english ? "Old question" : "سؤال قديم", back: "…", folder: subject)
            c.saveLibrary()
            DispatchQueue.main.asyncAfter(deadline: .now() + 2.5) {
                switch screen {
                case "undodoc": c.deleteDocs([copy])
                case "undosubject": c.deleteSubjectEverything(subject)
                default: c.deletingSubject = subject
                }
            }
            return
        }
        if screen == "importcards" { c.librarySheetRequest = "importcards"; return }
        if screen == "importcards-preview" {
            CardImportSheet.demoText = I18n.english
                ? "Question | Answer\nWhat do penicillins inhibit? | Cell wall synthesis (transpeptidase)\nWhich subunit do aminoglycosides bind? | The 30S ribosomal subunit\nMain side effect of aminoglycosides? | Nephrotoxicity and ototoxicity\nDrug of choice for syphilis? | Benzathine penicillin G\nWhat does vancomycin bind? | D-Ala-D-Ala terminus\nMacrolides act on? | The 50S subunit\nnot a card line"
                : "السؤال | الجواب\nعلى ماذا يؤثر البنسلين؟ | يمنع بناء الجدار الخلوي (الترانسببتيداز)\nبأي وحدة يرتبط الأمينوغليكوزيد؟ | الوحدة الريبوسومية 30S\nأهم أعراض الأمينوغليكوزيد الجانبية؟ | سمية كلوية وسمعية\nالدواء المفضل لعلاج الزهري؟ | بنزاثين بنسلين G\nبماذا يرتبط الفانكومايسين؟ | طرف D-Ala-D-Ala\nأين تعمل الماكروليدات؟ | الوحدة 50S\nسطر ليس بطاقة"
            c.librarySheetRequest = "importcards"; return
        }
        if screen == "stats" { c.statsOpen = true; return }
        if screen == "cards" { c.openDeck = "*"; return }
        if screen.hasPrefix("cards-") {
            let what = String(screen.dropFirst(6))
            CardsScreen.demoOpen = what
            c.openDeck = what == "flip" ? subjectOf(e.folder) : "*"
            return
        }
        if screen == "importcards-wrapped" {
            CardImportSheet.demoText = I18n.english
                ? "Question | Answer\nWhat do penicillins inhibit? | They inhibit cell wall synthesis by binding the\ntranspeptidase enzyme. Which subunit do aminoglycosides bind? | The 30S\nribosomal subunit. What is the main side effect of vancomycin? | Red man\nsyndrome when infused quickly."
                : "السؤال | الجواب\nعلى ماذا يؤثر البنسلين؟ | يمنع بناء الجدار الخلوي بالارتباط\nبإنزيم الترانسببتيداز. بأي وحدة يرتبط الأمينوغليكوزيد؟ | الوحدة\nالريبوسومية 30S. ما أهم عرض جانبي للفانكومايسين؟ | متلازمة الرجل الأحمر\nعند الحقن السريع."
            c.librarySheetRequest = "importcards"; return
        }
        if screen == "newcard" { c.librarySheetRequest = "newcard"; return }
        if screen == "foldermenu" { c.libraryFilter = .all; LibraryScreen.demoFolderMenu = "*"; DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { c.demoMenuTick += 1 }; return }
        if screen == "sectionmenu" { c.libraryFolder = subjectOf(e.folder); c.libraryFilter = .all; LibraryScreen.demoFolderMenu = "sub"; DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { c.demoMenuTick += 1 }; return }
        if screen == "cardschoice" { c.librarySheetRequest = "cardschoice"; return }
        // محوّل العروض: يُحوَّل الملف إلى PDF ثم تُعرض الصفحة المطلوبة من الـ PDF الناتج
        if screen.hasPrefix("slides-") {
            let parts = screen.split(separator: "-")
            let ext = parts.count > 1 ? String(parts[1]) : "pptx"
            let page = parts.count > 2 ? Int(parts[2]) ?? 0 : 0
            let src = URL(fileURLWithPath: path).deletingLastPathComponent().appendingPathComponent("sample." + ext)
            let out = FileManager.default.temporaryDirectory.appendingPathComponent("slides-\(ext).pdf")
            DispatchQueue.global(qos: .userInitiated).async {
                do {
                    try? FileManager.default.removeItem(at: out)
                    if ext == "ppt" { try PptConverter.convert(src, to: out) } else { try PptxConverter.convert(src, to: out) }
                    guard let pdf = PDFDocument(url: out), let pg = pdf.page(at: min(page, pdf.pageCount - 1)) else { return }
                    let b = pg.bounds(for: .mediaBox)
                    let img = pg.thumbnail(of: CGSize(width: 1800, height: 1800 * b.height / max(1, b.width)), for: .mediaBox)
                    DispatchQueue.main.async { c.demoSlide = img }
                } catch {
                    NSLog("slides demo failed: \(error)")
                }
            }
            return
        }
        if screen.hasPrefix("widgets") {
            let n = screen.hasSuffix("2") ? 2 : 1
            c.demoGallery = screen.contains("dark") ? -n : n
            return
        }
        if screen == "lockset" { SetPinDialog.demo = ("1234", "1234"); c.setPinFor = e.id; return }
        if screen.hasPrefix("lockopen") || screen == "lockchange" {
            if !c.hasPin() { c.setPin("1234") }
            if screen == "lockchange" { c.authenticate(reason: "", purpose: .change) { _ in }; return }
            UnlockDialog.demoBio = screen == "lockopen-ok" ? .success : .scanning
            c.authenticate(reason: "", purpose: .open, docId: e.id) { _ in }
            return
        }
        if screen == "looseonly" { c.libraryFilter = .all; c.allLooseOnly = true; return }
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
            case "penbar", "bars80", "bars130", "bars95", "bars105", "bars80-icons": c.selectTool(.fountain); c.penBarOpen = true
            case "highlighter": c.toolbarStyle = .classic; c.selectTool(.highlighter)
            case "stickers": s.openTray("stickers")
            case "map": s.mapOpen = true
            case "mapmulti": MindMapView.demoMultiSelect = true; s.mapOpen = true
            case "summaryjump":
                s.summaryOpen = true
                DispatchQueue.main.asyncAfter(deadline: .now() + 1) { s.summaryFocus = s.allMarks().last?.id }
            case "split":
                if let n = c.library.first(where: { $0.isNote }) { c.openSplit(n.id) }
                c.selectTool(.fountain); c.penBarOpen = false
            case "splitpen", "splitpages", "splittray":
                if let n = c.library.first(where: { $0.isNote }) { c.openSplit(n.id) }
                c.penBarOpen = false
                DispatchQueue.main.asyncAfter(deadline: .now() + 1) {
                    if screen == "splitpen" { c.selectTool(.fountain); c.penBarOpen = true }
                    if screen == "splitpages" { s.drawerOpen = true }
                    if screen == "splittray" { s.openTray("stickers") }
                }
            case "splitpick", "splitsearch":
                splitDocs(besides: e)
                if screen == "splitsearch" { SplitPickerSheet.demoQuery = I18n.english ? "anat" : "التشر" }
                s.insertBarOpen = true
                ReaderScreen.demoSplitPick = true
                c.objectWillChange.send()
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
            // كتابة بالقلم كأنها بقلم Apple (المحاكي لا يلمس بالقلم): بنفس مسار القلم الحقيقي
            case "penwrite": c.stopPomodoro(); DispatchQueue.main.asyncAfter(deadline: .now() + 1) { demoWrite(s) }
            // تحديد نص بمقبضيه على الصفحة الظاهرة
            case "textsel":
                if let pg = s.pdf?.page(at: s.currentPage), let n = pg.string?.count, n > 60 {
                    s.textSel = pg.selection(for: NSRange(location: min(30, n / 4), length: min(220, n / 2)))
                }
            case "night": c.nightPages = true
            case "photos": s.openTray("photos")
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
            case "anim-stickers": loop(open: { s.openTray("stickers") }, close: { s.trayMode = nil })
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
