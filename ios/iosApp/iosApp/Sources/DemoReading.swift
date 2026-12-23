import CoreText
import PDFKit
import UIKit

/// شاشات العرض للتسجيل والمفضلة والصور والقراءة المحسّنة (لقطات المحاكي في CI فقط).
extension Demo {
    /// true = الشاشة من هذه المجموعة.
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
        case "chardump": dump(folder)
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

    /// تشخيص: ما يعطيه PDFKit لكل حرف ولكل كلمة، ومدة قراءة الصفحة الممسوحة.
    private static func dump(_ folder: URL) {
        guard let d = PDFDocument(url: folder.appendingPathComponent("reading.pdf")) else { return }
        func f(_ r: CGRect) -> String { r.isNull || r.isInfinite ? "-" : "\(Int(r.minX.rounded())),\(Int(r.minY.rounded())),\(Int(r.width.rounded())),\(Int(r.height.rounded()))" }
        DispatchQueue.global().async {
            for p in 0..<3 {
                guard let page = d.page(at: p), let str = page.string else { continue }
                let u = Array(str.utf16)
                NSLog("DUMP page \(p) n=\(page.numberOfCharacters) len=\(u.count)")
                var row: [String] = []
                for i in 0..<max(page.numberOfCharacters, u.count) {
                    let ch = i < u.count ? String(format: "%04x", u[i]) : "none"
                    row.append(ch + "@" + f(page.characterBounds(at: i)))
                    if row.count == 12 { NSLog("DUMPC \(p) \(row.joined(separator: " "))"); row = [] }
                }
                NSLog("DUMPC \(p) \(row.joined(separator: " "))")
                let t = Date()
                var i = 0
                var out: [String] = []
                while i < u.count {
                    var j = i
                    while j < u.count, u[j] > 32, u[j] != 0xA0 { j += 1 }
                    if j > i {
                        let w = String(utf16CodeUnits: Array(u[i..<j]), count: j - i)
                        let sel = page.selection(for: NSRange(location: i, length: j - i))
                        out.append("[\(i)]\(w)=\(sel?.string ?? "nil")@\(sel.map { f($0.bounds(for: page)) } ?? "nil")")
                    }
                    i = j + 1
                }
                NSLog("DUMP words \(out.count) in \(Int(Date().timeIntervalSince(t) * 1000)) ms")
                for k in stride(from: 0, to: out.count, by: 8) { NSLog("DUMPW \(p) \(out[k..<min(k + 8, out.count)].joined(separator: " "))") }
            }
            for p in [4, 3, 5] {
                guard let page = d.page(at: p) else { continue }
                let t = Date()
                let ws = TextLayout.ocrWords(page)
                NSLog("DUMP ocr page \(p): \(ws.count) words in \(Int(Date().timeIntervalSince(t) * 1000)) ms, kit text \((page.string ?? "").count): \(ws.prefix(12).map { $0.text })")
            }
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
