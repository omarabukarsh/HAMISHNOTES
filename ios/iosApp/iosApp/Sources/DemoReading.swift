import CoreText
import PDFKit
import UIKit

/// شاشات العرض للتسجيل والمفضلة والصور والقراءة المحسّنة (لقطات المحاكي في CI فقط).
extension Demo {
    /// true = الشاشة من هذه المجموعة.
    private static func shapeTools(_ kind: String, _ s: DocSession) {
        let c = AppController.shared
        guard let pid = s.pageId(0) else { return }
        let W = s.pageSize(0).width
        func box(_ r: CGRect, _ col: UInt32) -> InkStroke {
            var b = InkStroke(points: [CGPoint(x: r.minX, y: r.minY), CGPoint(x: r.maxX, y: r.minY), CGPoint(x: r.maxX, y: r.maxY), CGPoint(x: r.minX, y: r.maxY), CGPoint(x: r.minX, y: r.minY)], color: col, width: 3, t: InkKey.now())
            b.shapeFill = true
            b.fillAlpha = 0.3
            return b
        }
        c.fingerWrites = true
        c.shapeColor = 0xFF1565C0
        c.selectTool(.ballpoint)
        s.fitHook?()
        let square = box(CGRect(x: W * 0.55, y: W * 0.3, width: W * 0.25, height: W * 0.2), 0xFF2E7D32)
        switch kind {
        case "shapejoint", "shapejointdark": c.shapeAngles = false; c.shapeKind = .joint; c.shapeActive = true
        case "shapejointall":
            // قائمة، وضيقة، ومنفرجة، وتقاطع: «إظهار الزوايا» مفعّل
            func j(_ a: (CGFloat, CGFloat), _ b: (CGFloat, CGFloat)) -> InkStroke {
                var l = InkStroke(points: [CGPoint(x: a.0 * W, y: a.1 * W), CGPoint(x: b.0 * W, y: b.1 * W)], color: 0xFF1565C0, width: 2.5, t: InkKey.now())
                l.joint = true
                return l
            }
            s.setInk(pid, InkDrawing(strokes: [j((0.1, 0.45), (0.1, 0.2)), j((0.1, 0.45), (0.4, 0.45)), j((0.55, 0.45), (0.9, 0.45)), j((0.55, 0.45), (0.9, 0.37)),
                                               j((0.3, 0.85), (0.1, 0.7)), j((0.3, 0.85), (0.5, 0.85)), j((0.6, 0.7), (0.9, 0.95)), j((0.6, 0.95), (0.9, 0.7))]), record: false)
            c.shapeAngles = true; c.shapeKind = .joint; c.shapeActive = true
        case "shaperect", "shapetriangle", "shapediamond":
            c.shapeAngles = false; c.shapeKind = kind == "shaperect" ? .rect : kind == "shapetriangle" ? .triangle : .diamond; c.shapeActive = true
        case "shapeangles", "shapeonshape", "shapeonshapedark":
            // أشكال مستديرة الأركان وحادة، وصغيرة، وما التصق بها
            func shape(_ k: ShapeKind, _ a: (CGFloat, CGFloat), _ b: (CGFloat, CGFloat), rounded: Bool = true) -> InkStroke {
                var l = InkStroke(points: Shapes.paths(k, CGPoint(x: a.0 * W, y: a.1 * W), CGPoint(x: b.0 * W, y: b.1 * W), rounded: rounded)[0], color: 0xFF2E7D32, width: 2.5, t: InkKey.now())
                l.pts[l.pts.count - 1] = l.pts[0]
                return l
            }
            if kind == "shapeangles" {
                s.setInk(pid, InkDrawing(strokes: [shape(.rect, (0.08, 0.1), (0.45, 0.32)), shape(.triangle, (0.55, 0.1), (0.9, 0.35)), shape(.diamond, (0.08, 0.42), (0.45, 0.68)),
                                                   shape(.triangle, (0.55, 0.42), (0.7, 0.75), rounded: false), shape(.ellipse, (0.75, 0.45), (0.95, 0.6)), shape(.rect, (0.8, 0.68), (0.86, 0.71)),
                                                   shape(.triangle, (0.9, 0.66), (0.95, 0.7)), shape(.rect, (0.08, 0.8), (0.6, 1.15), rounded: false)]), record: false)
                c.shapeAngles = true; c.shapeKind = .rect; c.shapeActive = true
            } else {
                s.setInk(pid, InkDrawing(strokes: [shape(.rect, (0.1, 0.2), (0.6, 0.5), rounded: false), shape(.triangle, (0.2, 0.65), (0.8, 1.05))]), record: false)
                c.shapeAngles = false; c.shapeKind = .joint; c.shapeActive = true
            }
        case "rubbefore", "rubwait", "rubdone", "rubundo", "rubempty", "erasestroke", "erasearea":
            // «المسح بالخربشة»: كلمتان وشكل وهايلايتر، والخربشة فوق الأولى
            func pen(_ v: [(CGFloat, CGFloat)], _ tool: Tool = .fountain, _ col: UInt32 = 0xFF1A1A1A, _ w: CGFloat = 2.5) -> InkStroke {
                var pts: [InkPt] = []
                for (a, b) in zip(v, v.dropFirst()) { for i in 0..<10 {
                    let t = CGFloat(i) / 10
                    let x: CGFloat = (a.0 + (b.0 - a.0) * t) * W, y: CGFloat = (a.1 + (b.1 - a.1) * t) * W
                    pts.append(InkPt(x, y, 0.5))
                } }
                return InkStroke(pts: pts, color: col, width: w, tool: tool, t: InkKey.now())
            }
            func word(_ x: CGFloat, _ y: CGFloat) -> [InkStroke] {
                var teeth: [(CGFloat, CGFloat)] = []
                for i in 0..<9 { teeth.append((x + CGFloat(i) * 0.025, i % 2 == 0 ? y + 0.05 : y)) }
                let tall: [(CGFloat, CGFloat)] = [(x + 0.22, y - 0.03), (x + 0.22, y + 0.05)]
                let dot: [(CGFloat, CGFloat)] = [(x + 0.1, y + 0.055), (x + 0.104, y + 0.055)]
                return [pen(teeth), pen(tall), pen(dot)]
            }
            var box = InkStroke(points: [CGPoint(x: W * 0.12, y: W * 0.24), CGPoint(x: W * 0.45, y: W * 0.24), CGPoint(x: W * 0.45, y: W * 0.42), CGPoint(x: W * 0.12, y: W * 0.42), CGPoint(x: W * 0.12, y: W * 0.24)], color: 0xFF1565C0, width: 2, t: InkKey.now())
            box.pts[4] = box.pts[0]
            var all: [InkStroke] = [pen([(0.15, 0.33), (0.42, 0.33)], .highlighter, 0xFFFFEB3B, 22), box]
            all += word(0.17, 0.3)
            all += word(0.55, 0.3)
            s.setInk(pid, InkDrawing(strokes: all), record: false)
            c.eraserMode = .stroke
            c.selectTool(.fountain)
            guard kind != "rubbefore" else { return }
            if kind.hasPrefix("erase") {
                // الممحاة والقلم ما زال على الشاشة: دائرتها ظاهرة بحجم ما تمسحه
                c.selectTool(.eraser)
                c.eraserMode = kind == "erasearea" ? .area : .stroke
                if kind == "erasearea" { c.setSize(Sizes.count - 1) }
                let path = (0...30).map { CGPoint(x: (0.5 + 0.007 * CGFloat($0)) * W, y: 0.32 * W) }
                after(1) { NotificationCenter.default.post(name: PageOverlayView.demoHold, object: pid, userInfo: ["pts": path, "rub": false]) }
                return
            }
            let (x, y): (CGFloat, CGFloat) = kind == "rubempty" ? (0.17, 0.6) : (0.155, 0.27)
            var pts: [CGPoint] = []
            for i in 0..<9 { for j in 0..<12 {
                let t = CGFloat(j) / 12, u = i % 2 == 0 ? t : 1 - t
                let down: CGFloat = 0.115 * (CGFloat(i) + t) / 9
                pts.append(CGPoint(x: (x + 0.255 * u) * W, y: (y + down) * W))
            } }
            after(1) {
                NotificationCenter.default.post(name: PageOverlayView.demoHold, object: pid, userInfo: ["pts": pts, "rub": kind != "rubwait"])
                if kind == "rubundo" { after(0.5) { s.undo() } }
            }
        case "shapehold":
            // مثلث مرسوم باليد والقلم ثابت في آخره
            var pts: [CGPoint] = []
            let v = [(0.3, 0.3), (0.72, 0.62), (0.2, 0.66), (0.3, 0.3)] as [(CGFloat, CGFloat)]
            for (a, b) in zip(v, v.dropFirst()) {
                for i in 0..<40 {
                    let t = CGFloat(i) / 40
                    let x: CGFloat = (a.0 + (b.0 - a.0) * t) * W, y: CGFloat = (a.1 + (b.1 - a.1) * t) * W
                    let dx: CGFloat = sin(t * 20) * 2, dy: CGFloat = cos(t * 17) * 2
                    pts.append(CGPoint(x: x + dx, y: y + dy))
                }
            }
            NotificationCenter.default.post(name: PageOverlayView.demoHold, object: pid, userInfo: ["pts": pts])
        case "shapearrow", "shapeelbow", "shapecurve":
            s.setInk(pid, InkDrawing(strokes: [square]), record: false)
            c.shapeKind = kind == "shapeelbow" ? .elbow : kind == "shapecurve" ? .curve : .line; c.arrowEnd = .closed; c.shapeActive = true
        case "shapeerase":
            s.setInk(pid, InkDrawing(strokes: [square]), record: false)
            c.eraserMode = .stroke
            c.selectTool(.eraser)
        case "shapelasso":
            s.setInk(pid, InkDrawing(strokes: [square]), record: false)
            c.lassoActive = true
            after(0.5) { s.lassoSel = LassoSel(pageId: pid, strokes: [0]) }
        default:
            // خطوط بضغط يزيد من الخفيف إلى القوي، وتظليل، بأحجام مختلفة
            var out: [InkStroke] = []
            for row in 0..<4 {
                let pts = (0...120).map { i -> InkPt in
                    let t = CGFloat(i) / 120
                    return InkPt(W * (0.1 + 0.8 * t), W * (0.15 + 0.1 * CGFloat(row)) + sin(t * 40) * W * 0.012, 0.15 + 0.8 * t)
                }
                out.append(InkStroke(pts: pts, color: [0xFF1A1A1A, 0xFF1565C0, 0xFFC62828, 0xFF1A1A1A][row], width: [2, 4, 6, 10][row], tool: .pencil, t: Int64(row + 1)))
            }
            for i in 0..<26 {
                let x = W * (0.12 + 0.012 * CGFloat(i))
                let p: CGFloat = 0.2 + 0.7 * CGFloat(i) / 26
                out.append(InkStroke(pts: [InkPt(x, W * 0.6, p), InkPt(x + W * 0.05, W * 0.7, p), InkPt(x + W * 0.1, W * 0.8, p)], color: 0xFF333333, width: 6, tool: .pencil, t: Int64(100 + i)))
            }
            // المرور مرة ومرتين و4 و6 و10: بخطوط منفصلة، ثم ذهابًا وإيابًا دون رفع القلم
            for (c, n) in [1, 2, 4, 6, 10].enumerated() {
                let x = W * (0.1 + 0.17 * CGFloat(c)), w = W * 0.12
                for k in 0..<n { out.append(InkStroke(pts: [InkPt(x, W * 1.15, 0.2), InkPt(x + w / 2, W * 1.15, 0.2), InkPt(x + w, W * 1.15, 0.2)], color: 0xFF1A1A1A, width: 14, tool: .pencil, t: Int64(300 + c * 20 + k))) }
                var one: [InkPt] = []
                for k in 0..<n { for i in 0...12 {
                    let t = CGFloat(i) / 12
                    one.append(InkPt(x + w * (k % 2 == 0 ? t : 1 - t), W * 1.24, 0.2))
                } }
                out.append(InkStroke(pts: one, color: 0xFF1A1A1A, width: 14, tool: .pencil, t: Int64(500 + c)))
            }
            var ring = InkStroke(points: (0...72).map { i in CGPoint(x: W * 0.72 + W * 0.12 * cos(CGFloat(i) / 36 * .pi), y: W * 0.7 + W * 0.12 * sin(CGFloat(i) / 36 * .pi)) }, color: 0xFF6A1B9A, width: 5, tool: .pencil, t: 200)
            ring.pts[72] = ring.pts[0]
            out.append(ring)
            s.setInk(pid, InkDrawing(strokes: out), record: false)
            c.selectTool(.pencil)
        }
    }

    static func showNew(_ screen: String, _ e: DocEntry, folder: URL) -> Bool {
        let c = AppController.shared
        let parts = screen.split(separator: "-").map(String.init)
        switch parts[0] {
        case "rec", "recnotice", "recplay", "recdelete", "favpens", "area", "areafree", "areasum":
            c.openDocument(e.id)
            guard let s = c.tabs.first(where: { $0.id == e.id }) else { return true }
            s.goTo(page: 2)
            after(1.5) { tools(parts[0], s) }
        case "hwline":
            guard let n = c.repo.createNote(name: L("خط اليد", "Handwriting"), choice: PaperChoice(kind: "lined", color: 0xFFFFFFFF, size: "a4", landscape: false), folder: "") else { return true }
            c.library.append(n)
            c.openDocument(n.id)
            if let s = c.tabs.first(where: { $0.id == n.id }) { after(1.5) { handLine(s) } }
        case "marks", "markslasso":
            guard let n = c.repo.createNote(name: L("محاضرة مسجلة", "Recorded lecture"), choice: PaperChoice(kind: "lined", color: 0xFFFFF8E1, size: "a4", landscape: false), folder: "") else { return true }
            c.library.append(n)
            c.openDocument(n.id)
            if let s = c.tabs.first(where: { $0.id == n.id }) { after(1.5) { marks(s, lasso: parts[0] == "markslasso") } }
        // خطوط متصلة، سهم قرب شكل، مسح الملء، مقابض التحديد، وقلم الرصاص: صفحة فارغة والإصبع يكتب
        case "shapejoint", "shapejointdark", "shapejointall", "shapearrow", "shapeelbow", "shapecurve", "shapeerase", "shapelasso", "pencil",
             "shaperect", "shapetriangle", "shapediamond", "shapeangles", "shapeonshape", "shapeonshapedark", "shapehold",
             "rubbefore", "rubwait", "rubdone", "rubundo", "rubempty", "erasestroke", "erasearea":
            guard let n = c.repo.createNote(name: L("الأشكال", "Shapes"), choice: PaperChoice(kind: "plain", color: parts[0].hasPrefix("shape") && parts[0].hasSuffix("dark") ? 0xFF1E232B : 0xFFFFFFFF, size: "a4", landscape: false), folder: "") else { return true }
            c.library.append(n)
            c.openDocument(n.id)
            if let s = c.tabs.first(where: { $0.id == n.id }) { after(1.5) { shapeTools(parts[0], s) } }
        // تبويبات كثيرة منها ملف كبير: الانتقال بينها (testTabs)
        case "tabs":
            for i in 1...4 {
                guard let n = c.repo.createNote(name: "Note \(i)", choice: PaperChoice(kind: "lined", color: 0xFFFFFFFF, size: "a4", landscape: false), folder: "") else { return true }
                c.library.append(n)
                c.openDocument(n.id, activate: false)
                if let s = c.tabs.first(where: { $0.id == n.id }), let pid = s.pageId(0) {
                    s.setInk(pid, InkDrawing(strokes: (0..<14).map { r in
                        InkStroke(points: (0...60).map { CGPoint(x: 60 + CGFloat($0) * 8, y: 90 + CGFloat(r * 45) + 10 * sin(CGFloat($0 * i) / 3)) }, color: [0xFF1255C4, 0xFFC62828, 0xFF2E7D32, 0xFF111111][i - 1], width: 3, tool: .ballpoint)
                    }), record: false)
                }
            }
            c.openDocument(e.id)
        case "translate":
            TranslateEngine.current = DemoTranslator()
            c.translateTo = "ar"
            c.openDocument(e.id)
            if let s = c.tabs.first(where: { $0.id == e.id }) { after(1.5) { s.demoTranslate = "Penicillins inhibit the synthesis of the bacterial cell wall." } }
        case "colsel", "read", "readpdf":
            guard let r = c.repo.importPDF(from: folder.appendingPathComponent("reading.pdf"), name: L("المحاضرة", "Lecture"), folder: "") else { return true }
            c.library.append(r)
            c.openDocument(r.id)
            guard let s = c.tabs.first(where: { $0.id == r.id }) else { return true }
            let p = parts.count > 1 ? Int(parts[1]) ?? 0 : 0
            s.goTo(page: p)
            if parts[0] == "colsel" { after(2) { columnSelection(s, p) } } else { read(s, p, pdf: parts[0] == "readpdf") }
        default: return false
        }
        return true
    }

    private static func after(_ t: Double, _ f: @escaping () -> Void) { DispatchQueue.main.asyncAfter(deadline: .now() + t, execute: f) }

    /// ثلاث فقرات كُتبت أثناء تسجيل (صوته صمت قصير)، ورابعة قبله فلا علامة لها.
    private static func marks(_ s: DocSession, lasso: Bool) {
        guard let pid = s.pageId(0) else { return }
        let W = s.pageSize(0).width, start = nowMs() - 3_600_000
        let file = "demo-marks.wav", rate = 8000, secs = 180
        var wav = Data("RIFF".utf8)
        func num<T: FixedWidthInteger>(_ v: T) { withUnsafeBytes(of: v.littleEndian) { wav.append(contentsOf: $0) } }
        let bytes = rate * secs * 2
        num(UInt32(36 + bytes)); wav.append(Data("WAVEfmt ".utf8)); num(UInt32(16)); num(UInt16(1)); num(UInt16(1))
        num(UInt32(rate)); num(UInt32(rate * 2)); num(UInt16(2)); num(UInt16(16)); wav.append(Data("data".utf8)); num(UInt32(bytes))
        wav.append(Data(count: bytes))
        try? wav.write(to: Repository.shared.mediaDir(s.id).appendingPathComponent(file))
        s.edit { $0.recordings = [AudioRec(id: "marks", start: start, durationMs: Int64(secs) * 1000, file: file)] }

        // كلمة متصلة: عقد صغيرة تتقدم في اتجاه الكتابة
        func word(_ x: CGFloat, _ y: CGFloat, _ w: CGFloat, rtl: Bool, _ seed: CGFloat, _ t: Int64) -> InkStroke {
            let pts = (0...46).map { k -> InkPt in
                let u = CGFloat(k) / 46
                let a = u * (5 + seed.truncatingRemainder(dividingBy: 3)) * 2 * CGFloat.pi
                let dx = u * w + 0.004 * sin(a)
                let dy = 0.0065 * cos(a) * (1 + 0.5 * sin(seed + u * 5))
                return InkPt((x + (rtl ? -dx : dx)) * W, (y + dy) * W, 0.35 + 0.3 * abs(sin(a / 2)))
            }
            return InkStroke(pts: pts, color: 0xFF1A2A4A, width: 1.5, tool: .fountain, t: t)
        }
        func para(_ x: CGFloat, _ y: CGFloat, _ lines: Int, rtl: Bool, _ t: Int64) -> [InkStroke] {
            var out: [InkStroke] = [], at = t
            for l in 0..<lines {
                var p: CGFloat = 0
                for k in 0..<(l == lines - 1 ? 4 : 6) {
                    let w = 0.05 + 0.02 * CGFloat((k * 7 + l * 3) % 3)
                    out.append(word(rtl ? x - p : x + p, y + CGFloat(l) * 0.034, w, rtl: rtl, CGFloat(k + l * 5), at))
                    p += w + 0.018
                    at += 900
                }
            }
            return out
        }
        s.addStrokes(pid, para(0.84, 0.22, 3, rtl: true, start + 10_000) + para(0.16, 0.42, 2, rtl: false, start + 45_000)
            + para(0.84, 0.60, 4, rtl: true, start + 80_000) + para(0.16, 0.85, 1, rtl: false, start - 500_000))
        if lasso {
            after(1.5) { s.lassoSel = LassoSel(pageId: pid, strokes: Array(16..<26)) }
        }
    }

    private static func tools(_ screen: String, _ s: DocSession) {
        let c = AppController.shared, audio = AudioNotes.shared
        let W = s.pageSize(2).width
        let day: Int64 = 86_400_000
        if screen.hasPrefix("rec") && s.data.recordings.isEmpty {
            s.edit { d in
                d.recordings = [AudioRec(id: "demo1", start: nowMs() - day, durationMs: 2_754_000, file: "demo1.m4a"),
                                AudioRec(id: "demo2", start: nowMs() - 3 * day, durationMs: 1_325_000, file: "demo2.m4a")]
            }
        }
        switch screen {
        case "rec": audio.demoRecording(s.id)
        case "recnotice": audio.noticeFor = s
        case "recplay": if let r = s.data.recordings.first { audio.demoPlayback(s.id, r) }
        case "recdelete": PagesDrawer.demoDelete = true; s.drawerOpen = true
        case "favpens":
            c.presets = [PenPreset(tool: .fountain, color: 0xFF1565C0, size: 3), PenPreset(tool: .ballpoint, color: 0xFFD32F2F, size: 2),
                         PenPreset(tool: .highlighter, color: 0xFFFFEB3B, size: 5), PenPreset(tool: .pencil, color: 0xFF2E7D32, size: 4),
                         PenPreset(tool: .highlighter, color: 0xFFFF80AB, size: 6)]
            c.favPensOpen = true
            c.penBarOpen = true
        default:
            // المخطط أعلى الصفحة الثالثة
            guard let pid = s.pageId(2) else { return }
            var poly = [CGPoint(x: W * 0.17, y: W * 0.21), CGPoint(x: W * 0.83, y: W * 0.21), CGPoint(x: W * 0.83, y: W * 0.46), CGPoint(x: W * 0.17, y: W * 0.46)]
            if screen == "areafree" {
                poly = (0..<60).map { k -> CGPoint in
                    let a = CGFloat(k) / 60 * 2 * CGFloat.pi
                    return CGPoint(x: W * (0.5 + 0.35 * cos(a)), y: W * (0.33 + 0.14 * sin(a)))
                }
            }
            c.lassoActive = true
            s.lassoArea = LassoArea(pageId: pid, poly: poly, free: screen == "areafree")
            if screen == "areasum" {
                after(1) {
                    s.areaToSummary()
                    s.summaryOpen = true
                    after(1.5) { s.summaryFocus = s.data.marks.last?.id }
                }
            }
        }
    }

    /// كتابة على سطرين مائلين، ثم هايلايتر على الأول: يلتقط سطره وحده بارتفاع عادي ويتبع ميله.
    private static func handLine(_ s: DocSession) {
        guard let pid = s.pageId(0) else { return }
        let W = s.pageSize(0).width
        var strokes: [InkStroke] = []
        let font = CTFontCreateWithName("ChalkboardSE-Light" as CFString, W * 0.05, nil)
        for (k, text) in ["The kidney filters blood", "and controls the pressure"].enumerated() {
            var x: CGFloat = W * 0.1
            for ch in text.utf16 {
                var u = ch, g: CGGlyph = 0
                CTFontGetGlyphsForCharacters(font, &u, &g, 1)
                var adv = CGSize.zero
                CTFontGetAdvancesForGlyphs(font, .horizontal, &g, &adv, 1)
                if let path = CTFontCreatePathForGlyph(font, g, nil) {
                    let y0: CGFloat = W * (0.24 + 0.13 * CGFloat(k)) - (x - W * 0.1) * 0.05
                    for line in outlines(path) where line.count > 1 {
                        strokes.append(InkStroke(points: line.map { CGPoint(x: x + $0.x, y: y0 - $0.y) }, color: 0xFF1A237E, width: 1.6, tool: .ballpoint, t: InkKey.now(), shape: false))
                    }
                }
                x += adv.width
            }
        }
        s.setInk(pid, InkDrawing(strokes: strokes), record: false)
        s.scheduleHandRead(pid, delay: 0.1)
        waitFor({ !(s.handWords[pid] ?? []).isEmpty }, 25) {
            NSLog("DEMO hand words: \((s.handWords[pid] ?? []).map { "\($0.line):\($0.text)" })")
            let pts = stride(from: CGFloat(0.09), through: 0.75, by: 0.01).map { RelPt(x: $0, y: 0.225 - ($0 - 0.1) * 0.05) }
            let ok = s.snapHighlight(0, pts: pts, color: 0xFFFFEB3B, band: 0.024)
            NSLog("DEMO highlight \(ok): \(s.data.marks.map { $0.text })")
        }
    }

    private static func outlines(_ p: CGPath) -> [[CGPoint]] {
        var out: [[CGPoint]] = [], cur: [CGPoint] = []
        p.applyWithBlock { e in
            let q = e.pointee.points
            switch e.pointee.type {
            case .moveToPoint:
                if !cur.isEmpty { out.append(cur) }
                cur = [q[0]]
            case .addLineToPoint: cur.append(q[0])
            case .addQuadCurveToPoint: cur.append(q[0]); cur.append(q[1])
            case .addCurveToPoint: cur.append(q[2])
            case .closeSubpath: if let f = cur.first { cur.append(f) }
            @unknown default: break
            }
        }
        if !cur.isEmpty { out.append(cur) }
        return out
    }

    private static func waitFor(_ ok: @escaping () -> Bool, _ seconds: Double, _ then: @escaping () -> Void) {
        if ok() || seconds <= 0 { then() } else { after(0.5) { waitFor(ok, seconds - 0.5, then) } }
    }

    /// تحديد من أول عمود إلى كلمة بعده بأسطر: لا يعبر إلى العمود المجاور.
    private static func columnSelection(_ s: DocSession, _ p: Int) {
        guard let pid = s.pageId(p) else { return }
        waitFor({ s.richPage(pid) != nil }, 80) {
            let ws = s.words(p)
            guard let a = ws.firstIndex(where: { $0.text == "swelling" }), let b = ws.firstIndex(where: { $0.text == "membrane" }) else { return }
            s.wordSel = s.wordSelection(p, a, b)
            NSLog("DEMO column (rich \(s.richPage(pid) != nil)): \(s.wordSel?.text ?? "")")
        }
    }

    /// يُظلَّل كل ما في الصفحة قبل قراءتها، ثم يُنتظر استبدال النص المؤقت كما يحدث للمستخدم، ويُفتح الملخص.
    private static func read(_ s: DocSession, _ p: Int, pdf: Bool) {
        guard let pid = s.pageId(p) else { return }
        let t0 = Date()
        for k in 1...8 {
            Task { @MainActor in
                try? await Task.sleep(nanoseconds: UInt64(k) * 12_000_000_000)
                let c = AppController.shared
                NSLog("DEMO at \(k * 12)s: words \(s.words(p).count), kit \((s.pdf?.page(at: p)?.string ?? "").count), ocr \(s.ocr.mapValues { $0.count }), reading \(c.tabs.filter { $0.rich.running }.count) of \(c.tabs.count), job \(s.rich.job != nil), premium \(Premium.shared.active), quiet \(Int(RichState.quietAt.timeIntervalSinceNow)), busy \(RichReader.deviceBusy)")
            }
        }
        waitFor({ !s.words(p).isEmpty || s.richPage(pid) != nil }, 120) {
            let ws = s.markable(p)
            NSLog("DEMO fonts \(s.pdf?.page(at: p).map { TextLayout.hasFonts($0) } ?? false), words: \(ws.prefix(40).map { $0.text })")
            s.markWords(p, Array(ws.indices), color: 0xFFFFEB3B, inSummary: true)
            NSLog("DEMO page \(p): \(ws.count) words, waiting \(s.rich.waiting.count), first text: \(s.data.marks.first?.text ?? "")")
            waitFor({ s.richPage(pid) != nil && s.rich.waiting.isEmpty }, 100) {
                let took = Int(Date().timeIntervalSince(t0))
                NSLog("DEMO read after \(took)s, rich \(s.richPage(pid) != nil), failed \(s.rich.failed.count), waiting \(s.rich.waiting.count)")
                NSLog("DEMO typed page, all of it:")
                for line in (s.data.marks.first?.text ?? "").split(separator: "\n") { NSLog("DEMO | \(line)") }
                s.summaryOpen = true
                guard pdf else { return }
                s.flush()
                guard let u = Exporter.summaryPDF(docId: s.id, name: s.title), let d = PDFDocument(url: u), let pg = d.page(at: 0) else { return }
                let b = pg.bounds(for: .mediaBox)
                AppController.shared.demoSlide = pg.thumbnail(of: CGSize(width: 1600, height: 1600 * b.height / max(1, b.width)), for: .mediaBox)
            }
        }
    }
}

/// المحاكي بلا مكتبة الترجمة: ترجمة مكتوبة سلفًا بنفس مسار النافذة.
private final class DemoTranslator: Translating {
    private var have: Set<String> = ["en", "ar", "fr"]
    func downloaded() -> Set<String> { have }
    func download(_ lang: String) async throws {
        try await Task.sleep(nanoseconds: 4_000_000_000)
        have.insert(lang)
    }
    func translate(_ text: String, from: String, to: String) async throws -> String {
        try await Task.sleep(nanoseconds: 500_000_000)
        if to == "de" { return "Penicilline hemmen die Synthese der bakteriellen Zellwand." }
        return text.contains("vancomycin") ? "تثبط البنسلينات والفانكومايسين بناء جدار الخلية البكتيرية." : "تثبط البنسلينات بناء جدار الخلية البكتيرية."
    }
}
