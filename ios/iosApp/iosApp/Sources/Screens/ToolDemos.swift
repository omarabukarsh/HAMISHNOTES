import SwiftUI

// رسم متحرك خاص بكل أداة في «تعرّف على الأدوات»: يعرض ما تفعله الأداة على شاشة القارئ نفسها.
// بلا كلمات: الأسطر الرمادية نص الكتاب، والشخبطة خط اليد، والنقطة البرتقالية لمسة إصبع.

/// يتكرر ما دام ظاهرًا؛ ومع «تقليل الحركة» يعرض المشهد الأخير ثابتًا.
struct ToolDemo: View {
    let id: String
    @Environment(\.accessibilityReduceMotion) private var still

    var body: some View {
        TimelineView(.animation(minimumInterval: 1.0 / 45, paused: still)) { tl in
            let now = tl.date.timeIntervalSinceReferenceDate
            let s = still ? ToolScenes.rest : CGFloat(now.truncatingRemainder(dividingBy: Double(ToolScenes.length)))
            Canvas { ctx, size in
                let k = min(size.width / DemoStage.size.width, size.height / DemoStage.size.height)
                var g = ctx
                g.scaleBy(x: k, y: k)
                ToolScenes.draw(id, DemoStage(g: g, light: ThemeState.light), s)
            }
        }
        .aspectRatio(DemoStage.size.width / DemoStage.size.height, contentMode: .fit)
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        .accessibilityHidden(true)
    }
}

enum ToolScenes {
    /// طول المشهد بالثواني، ولحظة الثبات عند تقليل الحركة.
    static let length: CGFloat = 5.8
    static let rest: CGFloat = 5.2

    /// الأدوات التي لها رسم خاص (الاختبار يتأكد أنها كل القائمة).
    static let ids: Set<String> = [
        "pen", "highlighter", "eraser", "laser", "shapes", "bookmark", "timer", "image", "stickers", "lasso", "autofont",
        "shapetool", "sticky", "tape", "link", "record", "split", "zoomwin", "night", "text", "addpage", "search", "export",
        "undo", "fit", "focus", "summary", "presets", "outline", "pages", "translate", "exam", "cards"
    ]

    /// تقدّم ناعم بين الثانيتين a وb.
    private static func p(_ s: CGFloat, _ a: CGFloat, _ b: CGFloat) -> CGFloat {
        let v = min(max((s - a) / (b - a), 0), 1)
        return v * v * (3 - 2 * v)
    }

    /// تقدّم منتظم (للكتابة).
    private static func lin(_ s: CGFloat, _ a: CGFloat, _ b: CGFloat) -> CGFloat { min(max((s - a) / (b - a), 0), 1) }

    /// لمسة تظهر عند a وتختفي بعد لحظات.
    private static func tap(_ s: CGFloat, _ a: CGFloat, hold: CGFloat = 0.45) -> CGFloat {
        p(s, a - 0.2, a) * (1 - p(s, a + hold, a + hold + 0.2))
    }

    private static func mix(_ a: CGFloat, _ b: CGFloat, _ t: CGFloat) -> CGFloat { a + (b - a) * t }
    private static func at(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: x, y: y) }
    private static func rect(_ x: CGFloat, _ y: CGFloat, _ w: CGFloat, _ h: CGFloat) -> CGRect { CGRect(x: x, y: y, width: w, height: h) }

    static func draw(_ id: String, _ g: DemoStage, _ s: CGFloat) {
        switch id {
        case "pen": pens(g, s)
        case "highlighter": highlighter(g, s)
        case "eraser": eraser(g, s)
        case "laser": laser(g, s)
        case "shapes": shapes(g, s)
        case "bookmark": bookmark(g, s)
        case "timer": timer(g, s)
        case "image": image(g, s)
        case "stickers": stickers(g, s)
        case "lasso": lasso(g, s)
        case "autofont": autofont(g, s)
        case "shapetool": shapeTool(g, s)
        case "sticky": sticky(g, s)
        case "tape": tape(g, s)
        case "link": link(g, s)
        case "record": record(g, s)
        case "split": split(g, s)
        case "zoomwin": zoomWriting(g, s)
        case "night": night(g, s)
        case "text": textBox(g, s)
        case "addpage": addPage(g, s)
        case "search": search(g, s)
        case "export": export(g, s)
        case "undo": undo(g, s)
        case "fit": fit(g, s)
        case "focus": readOnly(g, s)
        case "summary": summary(g, s)
        case "presets": presets(g, s)
        case "outline": outline(g, s)
        case "pages": arrangePages(g, s)
        case "translate": translate(g, s)
        case "exam": exam(g, s)
        case "cards": cards(g, s)
        default: g.desk(); g.toolbar(""); g.lines(48, 76, 484, 10)
        }
    }

    private static let inks: [Color] = [DemoInk.black, DemoInk.blue, DemoInk.red]
    private static let marks: [Color] = [DemoInk.yellow, DemoInk.mint, DemoInk.pink]

    // ================================================ الأساسيات

    private static func pens(_ g: DemoStage, _ s: CGFloat) {
        g.desk()
        g.lines(48, 107, 484, 2)
        let a = lin(s, 0.3, 2.0), b = lin(s, 2.5, 3.6), c = lin(s, 4.0, 5.0)
        let tipA = g.scribble(52, 171, 400, DemoInk.blue, upto: a)
        // خط واحد تتغير سماكته مع الضغط
        var last = at(52, 222)
        if b > 0 {
            for i in 1...60 {
                let f = CGFloat(i) / 60
                if f > b { break }
                let q = at(52 + 356 * f, 222 - 4 * sin(f * 7))
                g.line(last, q, DemoInk.red, 1.4 + 5 * pow(sin(f * .pi), 3))
                last = q
            }
        }
        let tipC = g.scribble(52, 256, 230, DemoInk.black, amp: 10, 2.2, upto: c)
        g.toolbar("pen")
        g.penBar(tool: 0, colors: inks, color: s < 2.25 ? 1 : (s < 3.8 ? 2 : 0))
        if s > 0.3 && s < 2.1 { g.pen(tipA, DemoInk.blue) }
        if s > 2.5 && s < 3.7 { g.pen(last, DemoInk.red) }
        if s > 4.0 && s < 5.1 { g.pen(tipC, DemoInk.black) }
        g.touch(337, 68, tap(s, 2.25, hold: 0.1))
        g.touch(279, 68, tap(s, 3.8, hold: 0.1))
    }

    private static func highlighter(_ g: DemoStage, _ s: CGFloat) {
        g.desk()
        let rows: [(Int, CGFloat, CGFloat, CGFloat)] = [(2, 0.4, 1.7, 0), (3, 1.9, 2.7, 0), (5, 3.5, 4.6, 1)]
        let widths: [CGFloat] = [484, 450, 484, 290, 470, 426, 242, 225]
        var tip: (CGPoint, Color)? = nil
        for (i, a, b, c) in rows {
            let y = 107 + CGFloat(i) * 21.6, q = lin(s, a, b)
            let col = c == 0 ? DemoInk.yellow : DemoInk.mint
            if q > 0 { g.box(rect(44, y - 8, (widths[i] + 8) * q, 16), 4, col) }
            if q > 0 && q < 1 { tip = (at(44 + (widths[i] + 8) * q, y), col) }
        }
        for (i, w) in widths.enumerated() { g.bar(48, 107 + CGFloat(i) * 21.6, w, DemoInk.text) }
        g.toolbar("pen", highlighter: true)
        g.penBar(tool: 2, colors: marks, color: s < 3.1 ? 0 : 1)
        if let (t, c) = tip { g.pen(t, c) }
        g.touch(308, 68, tap(s, 3.1, hold: 0.1))
    }

    private static func eraser(_ g: DemoStage, _ s: CGFloat) {
        g.desk()
        g.lines(48, 71, 484, 2)
        g.scribble(52, 135, 396, DemoInk.blue)
        let q = p(s, 0.8, 3.4)
        let x = mix(46, 470, q)
        if q < 1 { g.scribble(52, 191, 396, DemoInk.red, from: min(1, max(0, (x - 40) / 396))) }
        g.scribble(52, 247, 300, DemoInk.green)
        if q > 0.02 { g.line(at(60, 191), at(min(x - 18, 446), 191), DemoInk.red.opacity(0.35), 1.2, dash: [4, 5]) }
        let c = at(x, 191)
        g.dot(c, 16, .white.opacity(0.75))
        g.ring(c, 16, DemoInk.dark, 1.8)
        g.toolbar("eraser")
    }

    private static func laser(_ g: DemoStage, _ s: CGFloat) {
        g.desk()
        g.lines(48, 76, 484, 9)
        let q = p(s, 0.3, 2.6), gone = 1 - p(s, 3.4, 4.8)
        var pts: [CGPoint] = []
        let n = Int(80 * q)
        if n > 0 {
            for i in 0...n {
                let f = CGFloat(i) / 80
                pts.append(at(84 + 400 * f, 176 - 50 * f - 42 * sin(f * 9.2 - 0.6)))
            }
        }
        if let e = pts.last, gone > 0.01 {
            let red = Color(hex: 0xFFE5484D)
            let h = g.faded(gone)
            h.poly(pts, red.opacity(0.22), 14)
            h.poly(pts, red, 4.5)
            h.dot(e, 16, red.opacity(0.28))
            h.dot(e, 7, red)
        }
        g.toolbar("laser")
    }

    /// رسم حر يصبح شكلًا مرتبًا بتثبيت القلم في نهايته.
    private static func shapes(_ g: DemoStage, _ s: CGFloat) {
        g.desk()
        g.lines(48, 107, 157, 8)
        g.outline(rect(257, 135, 73, 97), 2, DemoInk.red, 3.4)
        let q = lin(s, 0.3, 2.1), hold = lin(s, 2.2, 3.2), snap = p(s, 3.2, 3.45)
        let c = at(385, 183), r: CGFloat = 62
        var pts: [CGPoint] = []
        let n = max(1, Int(72 * q))
        for i in 0...n {
            let a = -CGFloat.pi / 2 + 2 * CGFloat.pi * CGFloat(i) / 72
            let wob = (1 - snap) * (5 * sin(a * 3 + 1) + 3 * cos(a * 5))
            pts.append(at(c.x + (r + wob) * cos(a), c.y + (r + wob) * sin(a)))
        }
        if q > 0 { g.poly(pts, DemoInk.blue, 3.6) }
        g.toolbar("pen")
        g.penBar(tool: 0, colors: inks, color: 1)
        if let e = pts.last, s > 0.3 && s < 3.7 {
            if hold > 0 && snap < 1 { g.arc(e, 24, upto: hold, DemoInk.touch, 3) }
            g.pen(e, DemoInk.blue)
        }
        g.tick(462, 122, p(s, 3.7, 4.0))
    }

    // ================================================ أدوات اختيارية

    private static func bookmark(_ g: DemoStage, _ s: CGFloat) {
        let on = p(s, 0.9, 1.3), open = p(s, 2.9, 3.3)
        g.desk(page: nil)
        let x = mix(17, 228, open)
        g.box(rect(x, 50, 564 - x, 250), 2, .white)
        let lx = mix(48, 250, open), w = mix(484, 290, open)
        g.lines(lx, 76, w, 11)
        g.ribbon(564 - 62, 50, 22, 66 * on)
        g.toolbar(s > 2.7 ? "pages" : (s > 0.9 ? "bookmark" : ""))
        if open > 0 {
            let h = g.moved(-230 * (1 - open), 0)
            h.drawer(rect(10, 51, 208, 260))
            h.drawerTabs(41, 61, 2)
            for (i, x) in ([24, 118] as [CGFloat]).enumerated() {
                h.thumb(rect(x, 105, 80, 106), on: i == 0)
                h.ribbon(x + 60, 105, 11, 26)
            }
        }
        g.touch(DemoStage.spot["bookmark"]! + 4, 30, tap(s, 0.9))
        g.touch(DemoStage.spot["pages"]! + 4, 30, tap(s, 2.7))
    }

    private static func timer(_ g: DemoStage, _ s: CGFloat) {
        g.desk()
        g.lines(48, 76, 484, 10)
        g.toolbar(s > 0.8 ? "timer" : "")
        let o = p(s, 0.9, 1.3), rest = s > 3.6
        if o > 0 {
            let h = g.popped(o, at(88, 40))
            let r = rect(284, 61, 272, 176)
            h.drawer(r)
            h.bar(402, 69, 32, h.muted, 3.4)
            let c = rest ? DemoInk.ok : h.accent
            h.dot(at(303, 91), 5, c)
            h.bar(315, 91, 75, c)
            h.box(rect(299, 106, 111, 24), 5, h.ink)
            h.bar(299, 144, 60, h.muted, 6)
            let m = at(498, 120)
            h.ring(m, 30, h.soft, 9)
            h.arc(m, 30, upto: rest ? lin(s, 3.7, 5.8) * 0.4 : mix(0.1, 1, lin(s, 1.3, 3.5)), c, 9)
            h.icon(rest ? "ph_books" : "ph_pen_nib", 498, 120, 19, h.ink)
            h.box(rect(298, 176, 94, 41), 9, h.accent)
            h.icon("ph_pause", 345, 196.5, 18, .white)
            h.box(rect(400, 176, 94, 41), 9, h.soft)
            h.icon("ph_stop", 447, 196.5, 18, DemoInk.red)
            h.box(rect(501, 176, 39, 41), 9, h.soft)
            h.icon("ph_caret_up", 520.5, 196.5, 15, h.ink)
        }
        g.touch(92, 34, tap(s, 0.8))
    }

    private static func image(_ g: DemoStage, _ s: CGFloat) {
        g.desk()
        let placed = p(s, 2.6, 3.0), grow = p(s, 3.5, 4.8)
        g.lines(48, 102, 484, 9)
        if placed > 0 {
            let r = rect(165, mix(140, 128, grow), mix(150, 230, grow), mix(86, 132, grow))
            let h = g.faded(placed)
            h.box(rect(140, 116, 400, 180), 0, .white)
            h.picture(r)
            h.outline(r, 0, h.accent, 1.8)
            for q in [at(r.minX, r.minY), at(r.maxX, r.minY), at(r.minX, r.maxY), at(r.maxX, r.maxY)] {
                h.dot(q, 5, .white)
                h.ring(q, 5, h.accent, 1.8)
            }
            let e = at(r.maxX, r.maxY)
            h.touch(e.x, e.y, p(s, 3.2, 3.5) * (1 - p(s, 5.0, 5.3)))
            if grow < 1 { h.arrow(at(e.x + 14, e.y + 9), at(e.x + 38, e.y + 24), p(s, 3.3, 3.6)) }
        }
        g.toolbar("insert", insertOpen: true)
        g.insertBar(0)
        let o = p(s, 0.3, 0.7) * (1 - placed)
        if o > 0 {
            let h = g.popped(o, at(117, 80))
            h.drawer(rect(133, 91, 281, 194))
            for i in 0..<6 { h.picture(rect(145 + CGFloat(i % 3) * 87, 103 + CGFloat(i / 3) * 89, 80, 80), i) }
            h.touch(272, 228, tap(s, 2.2))
        }
    }

    private static let stickerKeys = ["bulb", "brain", "books", "bolt", "balloon", "cactus", "bird", "book"]

    private static func sticker(_ g: DemoStage, _ key: String, _ r: CGRect) {
        guard let im = StickerArt.image(key, 256) else { return }
        g.g.draw(Image(uiImage: im), in: r)
    }

    private static func stickers(_ g: DemoStage, _ s: CGFloat) {
        g.desk()
        g.lines(48, 102, 484, 9)
        let placed = p(s, 2.3, 2.8), grow = p(s, 3.4, 4.6)
        if placed > 0 {
            let side = mix(74, 124, grow)
            let c = at(mix(226, 430, placed), mix(133, 196, placed))
            let r = rect(c.x - side / 2, c.y - side / 2, side, side)
            if placed >= 1 { g.box(r.insetBy(dx: -8, dy: -8), 0, .white) }
            sticker(g, "bulb", r)
            if placed >= 1 {
                g.outline(r.insetBy(dx: -4, dy: -4), 0, g.accent, 1.8, dash: [6, 5])
                g.touch(r.maxX + 4, r.maxY + 4, p(s, 3.1, 3.4) * (1 - p(s, 4.8, 5.1)))
            }
        }
        g.toolbar("insert", insertOpen: true)
        g.insertBar(1)
        let o = p(s, 0.3, 0.7) * (1 - p(s, 2.3, 2.6))
        if o > 0 {
            let h = g.popped(o, at(148, 80))
            h.drawer(rect(181, 91, 267, 194))
            for (i, k) in stickerKeys.enumerated() {
                sticker(h, k, rect(198 + CGFloat(i % 4) * 63, 111 + CGFloat(i / 4) * 67, 46, 46))
            }
            h.box(rect(196, 243, 237, 31), 7, h.accent)
            h.icon("ph_plus", 303, 258.5, 14, .white)
            h.icon("ph_image", 326, 258.5, 15, .white)
            h.touch(228, 140, tap(s, 1.9))
        }
    }

    private static func lasso(_ g: DemoStage, _ s: CGFloat) {
        g.desk()
        g.lines(48, 71, 484, 1)
        let q = lin(s, 0.3, 1.9), done = s > 2.1, move = p(s, 2.8, 4.0)
        let d = at(190 * move, 60 * move)
        g.scribble(76, 261, 270, DemoInk.black, amp: 10, 2.2)
        if done { g.outline(rect(80, 118, 200, 50), 4, DemoInk.touch.opacity(Double(move)), 1.6, dash: [4, 5]) }
        g.scribble(100 + d.x, 143 + d.y, 176, DemoInk.blue, upto: 1)
        var tip = at(0, 0)
        if !done && q > 0 {
            var pts: [CGPoint] = []
            for i in 0...max(1, Int(60 * q)) {
                let a = CGFloat.pi * 0.95 + 2 * CGFloat.pi * CGFloat(i) / 60
                let c = cos(a), y = sin(a)
                pts.append(at(190 + 118 * c * pow(abs(c), -0.25 * abs(y)), 143 + 41 * y))
            }
            g.poly(pts, g.accent, 2.2, dash: [7, 6])
            tip = pts.last ?? tip
        }
        g.toolbar("lasso")
        if done {
            let r = rect(84 + d.x, 118 + d.y, 206, 52)
            g.outline(r, 3, g.accent, 1.8, dash: [6, 5])
            g.dot(at(r.maxX, r.maxY), 6, g.accent)
            let y = r.minY - 32
            g.floating(rect(r.minX, y - 15, 212, 30), 9)
            for (i, n) in ["ph_play", "ph_copy", "ph_image", "ph_trash", "ph_more"].enumerated() {
                g.icon(n, r.minX + 25 + CGFloat(i) * 41, y, 15, i == 3 ? DemoInk.red : g.ink)
            }
            g.touch(r.midX, r.midY, p(s, 2.4, 2.7) * (1 - p(s, 4.1, 4.4)))
        } else if q > 0 { g.pen(tip, DemoInk.blue) }
    }

    private static func autofont(_ g: DemoStage, _ s: CGFloat) {
        g.desk()
        g.lines(48, 107, 484, 2)
        let a = lin(s, 1.0, 2.7), conv = p(s, 3.0, 3.5), b = lin(s, 3.8, 5.0)
        var tip = at(0, 0)
        if conv < 1 { tip = g.faded(1 - conv).scribble(52, 163, 420, DemoInk.blue, amp: 14, 3.2, upto: a) }
        if conv > 0 {
            var x: CGFloat = 53
            for w in [51, 77, 34, 92, 61, 44] as [CGFloat] {
                g.faded(conv).box(rect(x, 156, w, 13), 4, DemoInk.blue)
                x += w + 12
            }
        }
        if b > 0 { tip = g.scribble(52, 226, 175, DemoInk.blue, amp: 13, 3, upto: b) }
        g.toolbar("pen")
        g.penBar(tool: 0, colors: inks, color: 1, auto: s > 0.6)
        if (s > 1.0 && s < 2.8) || (s > 3.8 && s < 5.1) { g.pen(tip, DemoInk.blue) }
        g.touch(238, 71, tap(s, 0.6, hold: 0.2))
    }

    private static func shapeTool(_ g: DemoStage, _ s: CGFloat) {
        g.desk()
        g.lines(48, 257, 484, 2)
        let a = p(s, 0.5, 1.7), b = p(s, 2.4, 3.1), c = p(s, 3.8, 5.0)
        if a > 0 {
            let r = rect(85, 126, 145 * a, 101 * a)
            g.outline(r, 2, DemoInk.blue, 3.6)
            if a < 1 {
                g.line(at(85, 126), at(r.maxX - 12, r.maxY - 9), DemoInk.touch, 2, dash: [5, 5])
                g.dot(at(85, 126), 5, DemoInk.touch)
                g.pen(at(r.maxX, r.maxY), DemoInk.blue)
            }
        }
        if b > 0 {
            g.arrow(at(243, 176), at(318, 176), b, DemoInk.blue)
            if b < 1 { g.pen(at(243 + 75 * b, 176), DemoInk.blue) }
        }
        if c > 0 {
            let r = 58 * c
            g.ring(at(332 + r, 118 + r), r, DemoInk.blue, 3.6)
            if c < 1 { g.pen(at(332 + 2 * r, 118 + 2 * r), DemoInk.blue) }
        }
        g.toolbar("shapes")
        let sel = s < 2.1 ? 0 : (s < 3.5 ? 4 : 1)
        g.floating(rect(136, 50, 309, 32))
        for (i, n) in ["ph_shape_rect", "ph_shape_ellipse", "ph_shape_triangle", "ph_shape_diamond", "ph_shape_line", "ph_shape_curve", "ph_shape_elbow"].enumerated() {
            g.chip(n, 152 + CGFloat(i) * 30.3, 66, on: i == sel)
        }
        g.outline(rect(357, 53, 77, 26), 8, g.accent, 1.8)
        g.bar(367, 66, 29, DemoInk.blue, 3.4)
        g.dot(at(408, 66), 6, DemoInk.blue)
        g.icon("ph_caret_down", 424, 66, 9, g.ink)
        g.touch(273, 70, tap(s, 2.1, hold: 0.1))
        g.touch(182, 70, tap(s, 3.5, hold: 0.1))
    }

    private static func sticky(_ g: DemoStage, _ s: CGFloat) {
        g.desk()
        g.lines(48, 107, 484, 9)
        let o = p(s, 0.8, 1.2), grow = p(s, 1.5, 2.0), w = lin(s, 2.1, 3.9), fold = p(s, 4.5, 5.0)
        if o > 0 {
            let side = mix(mix(97, 160, grow), 32, fold)
            let x = mix(mix(283, 250, grow), 475, fold), y = mix(mix(145, 112, grow), 118, fold)
            let h = g.popped(o, at(331, 190))
            h.box(rect(x, y, side, side), 3, DemoInk.note, shadow: true)
            if fold > 0.8 { h.icon("ph_sticky_note", x + 16, y + 16, 17, Color(hex: 0xFF6B5B16)) }
            if fold < 0.05 {
                let navy = Color(hex: 0xFF27436B)
                var tip = at(0, 0)
                for i in 0..<3 {
                    let q = min(max(w * 3 - CGFloat(i), 0), 1)
                    if q > 0 { tip = h.scribble(266, 148 + CGFloat(i) * 36, [116, 100, 70][i], navy, amp: 11, 2.4, upto: q) }
                }
                if w > 0 && w < 1 { h.pen(tip, DemoInk.blue) }
            }
        }
        g.toolbar("insert")
        g.floating(rect(150, 50, 281, 32))
        let cols: [UInt32] = [0xFFF4A9AE, 0xFFF7CB9B, 0xFFF8E58C, 0xFFB9E39A, 0xFF9FE0D6, 0xFFC5DBFA, 0xFFDCCDF7]
        for (i, c) in cols.enumerated() {
            let x = 169 + CGFloat(i) * 30.3
            if i == 2 { g.box(rect(x - 13, 53, 26, 26), 6, g.soft) }
            g.box(rect(x - 8, 58, 16, 16), 4, Color(hex: c))
        }
        g.sep(376, 66)
        g.icon("ph_caret_down", 389, 66, 12, g.ink)
        g.icon("ph_close", 415, 66, 12, g.ink)
        g.touch(331, 193, tap(s, 0.8))
        g.touch(395, 126, tap(s, 4.4, hold: 0.15))
    }

    /// شريط لاصق بحافتين مسننتين.
    private static func tapeStrip(_ g: DemoStage, _ x: CGFloat, _ y: CGFloat, _ w: CGFloat, open: CGFloat = 0) {
        guard w > 8 else { return }
        var pts = [at(x, y - 11), at(x + w, y - 11)]
        for i in 1...4 { pts.append(at(x + w - (i % 2 == 1 ? 4 : 0), y - 11 + CGFloat(i) * 5.5)) }
        pts.append(at(x, y + 11))
        for i in 1...3 { pts.append(at(x + (i % 2 == 1 ? 4 : 0), y + 11 - CGFloat(i) * 5.5)) }
        g.shape(pts, DemoInk.tape.opacity(Double(1 - 0.85 * open)))
        if open > 0 { g.poly(pts, DemoInk.tape.opacity(Double(open)), 1.5, dash: [5, 4], closed: true) }
    }

    private static func tape(_ g: DemoStage, _ s: CGFloat) {
        g.desk()
        g.lines(48, 107, 484, 1)
        g.bar(48, 145, 145, DemoInk.text); g.bar(204, 145, 172, DemoInk.dark); g.bar(387, 145, 133, DemoInk.text)
        g.bar(48, 184, 266, DemoInk.text); g.bar(324, 184, 148, DemoInk.dark)
        g.lines(48, 223, 484, 3)
        let a = p(s, 0.4, 1.4), b = p(s, 1.8, 2.7)
        let open = p(s, 3.4, 3.65) * (1 - p(s, 4.8, 5.05))
        tapeStrip(g, 200, 145, 180 * a, open: open)
        tapeStrip(g, 321, 184, 156 * b)
        if a > 0 && a < 1 { g.pen(at(200 + 180 * a, 145), DemoInk.tape) }
        if b > 0 && b < 1 { g.pen(at(321 + 156 * b, 184), DemoInk.tape) }
        g.toolbar("tape")
        g.floating(rect(135, 50, 311, 32))
        g.chip("ph_tape", 153, 66, on: true)
        g.sep(174, 66)
        for (i, w) in ([17, 17, 17] as [CGFloat]).enumerated() {
            let x = 193 + CGFloat(i) * 30.5, h = [6, 10, 15][i] as CGFloat
            if i == 1 { g.box(rect(x - 14, 52.5, 28, 27), 7, g.ink) }
            g.box(rect(x - w / 2, 66 - h / 2, w, h), 2, i == 1 ? DemoInk.tape : g.strongLine)
        }
        g.sep(274, 66)
        for (i, c) in ([0xFFF2A65A, 0xFFEE8A8A, 0xFFF2D05A, 0xFF86C68B, 0xFF7FB2E6] as [UInt32]).enumerated() {
            let q = at(293 + CGFloat(i) * 26.6, 66)
            g.dot(q, 8, Color(hex: c))
            if i == 0 { g.ring(q, 10.5, g.accent, 2) }
        }
        g.icon("ph_close", 428, 66, 12, g.ink)
        g.touch(290, 147, tap(s, 3.4))
        g.touch(290, 147, tap(s, 4.8, hold: 0.3))
    }

    private static func link(_ g: DemoStage, _ s: CGFloat) {
        g.desk()
        let go = p(s, 1.8, 2.3) * (1 - p(s, 5.0, 5.4))
        let c = g.clipped(rect(17, 50, 547, 240))
        let a = c.moved(-560 * go, 0)
        a.lines(48, 107, 484, 3)
        a.box(rect(48, 167, 206, 29), 14.5, Color(hex: 0xFFDCE8FB), line: DemoInk.bar, width: 1.6)
        a.icon("ph_link", 67, 181.5, 14, DemoInk.bar)
        a.bar(82, 181.5, 140, Color(hex: 0xFF8DB3EE))
        a.lines(48, 216, 484, 4)
        let b = c.moved(560 * (1 - go), 0)
        b.bar(48, 107, 182, Color(hex: 0xFF8E99AF), 14)
        let t = rect(48, 134, 484, 114)
        b.outline(t, 4, DemoInk.text, 2)
        for i in 1...3 { b.line(at(48, 134 + CGFloat(i) * 28.5), at(532, 134 + CGFloat(i) * 28.5), DemoInk.text, 1.6) }
        for i in 1...2 { b.line(at(48 + CGFloat(i) * 161, 134), at(48 + CGFloat(i) * 161, 248), DemoInk.text, 1.6) }
        for r in 0..<4 { for q in 0..<2 { b.bar(67 + CGFloat(q) * 162, 148 + CGFloat(r) * 28.5, q == 0 ? 108 : 96, DemoInk.text, 6) } }
        g.toolbar("insert", insertOpen: true)
        g.insertBar(4)
        let back = p(s, 2.6, 2.9) * (1 - p(s, 5.0, 5.2))
        if back > 0 {
            let h = g.popped(back, at(480, 266))
            h.floating(rect(389, 250, 165, 33), 16)
            h.icon("ph_undo", 411, 266.5, 15, h.accent)
            h.bar(428, 266.5, 80, h.accent.opacity(0.55))
            h.icon("ph_close", 534, 266.5, 11, h.ink)
        }
        g.touch(229, 184, tap(s, 1.7))
        g.touch(420, 268, tap(s, 4.8, hold: 0.2))
    }

    private static func record(_ g: DemoStage, _ s: CGFloat) {
        g.desk()
        let play = s > 3.1
        g.toolbar("insert", insertOpen: true)
        if !play {
            let a = lin(s, 0.5, 1.6), b = lin(s, 1.7, 2.7)
            let ta = g.scribble(52, 134, 205, DemoInk.blue, upto: a)
            let tb = b > 0 ? g.scribble(52, 188, 115, DemoInk.blue, upto: b) : ta
            g.insertBar(-1, recording: true)
            g.drawer(rect(312, 98, 238, 136))
            g.bar(415, 107, 32, g.muted, 3.4)
            let red = Color(hex: 0xFFE5484D)
            g.faded(0.5 + 0.5 * abs(cos(s * 3))).dot(at(334, 127), 5, red)
            g.bar(346, 127, 68, red)
            g.box(rect(329, 142, 75, 22), 5, g.ink)
            g.waveform(424, 153, 110, red, s)
            g.box(rect(329, 179, 158, 41), 8, Color(hex: 0xFFB3261E))
            g.icon("ph_stop", 408, 199.5, 17, .white)
            g.box(rect(496, 179, 39, 41), 8, g.soft)
            g.icon("ph_caret_up", 515.5, 199.5, 15, g.ink)
            if s > 0.5 && s < 2.8 { g.pen(tb, DemoInk.blue) }
        } else {
            g.lines(48, 107, 484, 1)
            g.scribble(94, 172, 236, DemoInk.black.opacity(0.22))
            g.scribble(94, 172, 236, DemoInk.blue, upto: lin(s, 3.8, 5.4))
            g.outline(rect(80, 145, 264, 54), 3, g.accent, 1.8, dash: [6, 5])
            g.insertBar(6)
            g.floating(rect(126, 99, 172, 31), 9)
            g.box(rect(132, 103, 36, 23), 6, g.accent)
            g.icon("ph_play", 150, 114.5, 13, .white)
            for (i, n) in ["ph_copy", "ph_image", "ph_trash"].enumerated() { g.icon(n, 191 + CGFloat(i) * 41, 114.5, 15, i == 2 ? DemoInk.red : g.ink) }
            let o = p(s, 3.7, 4.0)
            if o > 0 {
                let h = g.popped(o, at(290, 258))
                h.drawer(rect(143, 236, 295, 44))
                h.box(rect(152, 243, 31, 31), 7, h.soft)
                h.icon("ph_pause", 167.5, 258.5, 15, h.accent)
                h.waveform(198, 258, 164, h.accent, s)
                h.bar(371, 258, 28, h.muted)
                h.icon("ph_close", 418, 258, 13, h.ink)
            }
            g.touch(152, 118, tap(s, 3.7))
        }
    }

    private static func split(_ g: DemoStage, _ s: CGFloat) {
        g.box(CGRect(origin: .zero, size: DemoStage.size), 0, DemoInk.desk)
        g.box(rect(0, 48, 580, 242), 0, Color(hex: 0xFFDBE1E9))
        let o = p(s, 0.8, 1.4), drag = p(s, 2.6, 3.8)
        let mid = mix(mix(580, 290, o), 358, drag)
        let left = g.clipped(rect(6, 50, mid - 14, 240))
        left.box(rect(6, 50, mid - 14, 250), 0, .white)
        let w = mid - 14 - 34
        left.lines(24, 102, w, 4)
        left.picture(rect(24, 177, w, mix(110, 73, o)))
        left.lines(24, mix(301, 264, o), w, 2, from: 2)
        if o > 0.01 {
            let x = mid + 8
            let right = g.clipped(rect(x, 50, 574 - x + 2, 240))
            right.box(rect(x, 50, 574 - x + 2, 250), 0, Color(hex: 0xFFFFFBF1))
            let rw = max(60, 574 - x - 34)
            right.scribble(x + 16, 111, rw, DemoInk.blue)
            right.scribble(x + 16, 145, rw * 0.7, DemoInk.blue)
            // يكتب بنفس القلم في المستند الثاني
            let tip = right.scribble(x + 16, 181, rw, DemoInk.red, upto: lin(s, 4.2, 5.4))
            g.line(at(mid, 146), at(mid, 186), DemoInk.dark, 6)
            if s > 4.2 && s < 5.5 { g.pen(tip, DemoInk.red) }
            g.touch(mid, 176, p(s, 2.2, 2.5) * (1 - p(s, 3.9, 4.1)))
            if drag > 0 && drag < 1 { g.arrow(at(mid - 58, 176), at(mid - 22, 176)) }
        }
        g.toolbar("insert", insertOpen: true)
        g.insertBar(o > 0 ? 5 : -1)
        g.touch(DemoStage.insertX(5) + 4, 72, tap(s, 0.7))
    }

    private static func zoomWriting(_ g: DemoStage, _ s: CGFloat) {
        g.desk()
        g.lines(48, 105, 363, 1)
        let q = lin(s, 0.6, 4.2)
        g.box(rect(45, 122, 200, 26), 2, Color(hex: 0xFFEAF1FD), line: DemoInk.bar, width: 1.8)
        g.scribble(56, 135, 172, DemoInk.blue, amp: 7, 1.5, upto: q)
        g.toolbar("insert", insertOpen: true)
        g.insertBar(7)
        g.box(rect(0, 167, 580, 123), 0, g.light ? Color(hex: 0xFFDCE8FB) : Color(hex: 0xFF14171B))
        g.box(rect(12, 176, 506, 104), 8, .white, line: DemoInk.bar, width: 2)
        g.line(at(20, 256), at(510, 256), Color(hex: 0xFFA9C6F2), 1.4)
        let tip = g.scribble(48, 228, 435, DemoInk.blue, amp: 30, 5.5, upto: q)
        for (i, n) in ["ph_caret_up", "ph_caret_down", "ph_undo", "ph_close"].enumerated() {
            let y = 188 + CGFloat(i) * 26.7
            g.box(rect(528, y - 12, 41, 24), 6, g.light ? .white : Color(hex: 0xFF2C3138))
            g.icon(n, 548.5, y, 12, g.accent)
        }
        if q > 0 && q < 1 { g.pen(tip, DemoInk.blue) }
    }

    private static func night(_ g: DemoStage, _ s: CGFloat) {
        let n = p(s, 1.6, 2.2) * (1 - p(s, 5.2, 5.7))
        func paper(_ h: DemoStage, dark: Bool) {
            h.box(rect(17, 50, 547, 250), 2, dark ? Color(hex: 0xFF1D222A) : .white)
            let t = dark ? Color(hex: 0xFFAEB6C2) : DemoInk.text
            h.box(rect(44, 141, 371, 16), 4, dark ? Color(hex: 0xFF8D8420) : DemoInk.yellow)
            h.lines(48, 107, 484, 2, step: 21, t)
            h.bar(48, 149, 363, dark ? .white : DemoInk.text)
            h.lines(48, 173, 484, 2, step: 21, t)
            h.scribble(52, 241, 300, dark ? Color(hex: 0xFF6EA8F5) : DemoInk.blue)
        }
        g.desk(page: nil)
        paper(g, dark: false)
        if n > 0 { paper(g.faded(n), dark: true) }
        g.toolbar("insert", insertOpen: true)
        g.insertBar(n > 0.5 ? 11 : -1)
        g.touch(DemoStage.insertX(11) + 3, 71, tap(s, 1.5))
        g.touch(DemoStage.insertX(11) + 3, 71, tap(s, 5.2, hold: 0.2))
    }

    private static func textBox(_ g: DemoStage, _ s: CGFloat) {
        g.desk()
        let o = p(s, 0.8, 1.1), kb = p(s, 1.3, 1.8), a = lin(s, 2.0, 3.6), b = lin(s, 3.7, 4.9)
        g.lines(48, 107, 484, 2)
        if o > 0 {
            let r = rect(48, 150, 363, mix(48, 66, kb))
            g.faded(o).box(r, 4, Color(hex: 0xFFF8FAFE), line: DemoInk.bar, width: 2)
            let navy = Color(hex: 0xFF1E2A3E)
            g.bar(63, 169, 312 * a, navy, 9)
            g.bar(63, 193, 182 * b, navy, 9)
            if Int(s * 2.4) % 2 == 0 || (a > 0 && b < 1) {
                let x = b > 0 ? 63 + 182 * b + 8 : 63 + 312 * a + 8, y: CGFloat = b > 0 ? 193 : 169
                g.line(at(x, y - 9), at(x, y + 9), DemoInk.bar, 2)
            }
        }
        g.toolbar("insert", insertOpen: true)
        g.insertBar(2)
        if kb > 0 {
            let h = g.moved(0, 100 * (1 - kb))
            h.box(rect(0, 224, 580, 70), 0, g.light ? Color(hex: 0xFFD3D7DE) : Color(hex: 0xFF23262B))
            for row in 0..<2 {
                let n = 10 - row
                for i in 0..<n {
                    let press = a > 0 && b < 1 && (Int(s * 7) * 5 + 3) % 19 == row * 10 + i
                    h.box(rect(29 + CGFloat(row) * 26 + CGFloat(i) * 52.4, 231 + CGFloat(row) * 28, 47, 23), 4,
                          press ? h.accent : (g.light ? .white : Color(hex: 0xFF454A52)))
                }
            }
        }
        g.touch(110, 176, tap(s, 0.8))
    }

    private static func addPage(_ g: DemoStage, _ s: CGFloat) {
        g.desk(page: nil)
        let o = p(s, 0.3, 0.7) * (1 - p(s, 2.6, 2.9)), add = p(s, 2.9, 3.7)
        func sheet(_ x: CGFloat, _ w: CGFloat) {
            g.box(rect(x, 97, w, 200), 2, .white)
            g.lines(x + 18, 125, w - 36, 6, step: 28, DemoInk.text, 8)
        }
        sheet(mix(130, 34, add), 155)
        sheet(mix(296, 392, add), 155)
        if add > 0 {
            let h = g.popped(add, at(290, 200))
            h.box(rect(212, 96, 156, 200), 3, .white, line: Color(hex: 0xFF76A4F0), width: 3)
            for i in 0..<7 { h.line(at(227, 125 + CGFloat(i) * 26.5), at(353, 125 + CGFloat(i) * 26.5), Color(hex: 0xFFB8CDEE), 1.6) }
        }
        g.toolbar("insert", insertOpen: true)
        g.insertBar(8)
        g.tick(367, 101, p(s, 3.8, 4.1))
        if o > 0 {
            let h = g.popped(o, at(369, 84))
            h.drawer(rect(145, 91, 290, 191))
            for i in 0..<3 {
                let r = rect(162 + CGFloat(i) * 87, 106, 78, 94)
                let on = i == 1 && s > 1.3
                h.box(r, 5, .white, line: on ? DemoInk.bar : Color(hex: 0xFFC9D0DA), width: on ? 3 : 1.4)
                if i > 0 { for k in 1...6 { h.line(at(r.minX + (i == 1 ? 8 : 0), r.minY + CGFloat(k) * 13.3), at(r.maxX - (i == 1 ? 8 : 0), r.minY + CGFloat(k) * 13.3), Color(hex: 0xFFB8CDEE), 1.2) } }
                if i == 2 { for k in 1...5 { h.line(at(r.minX + CGFloat(k) * 13, r.minY), at(r.minX + CGFloat(k) * 13, r.maxY), Color(hex: 0xFFB8CDEE), 1.2) } }
            }
            h.box(rect(162, 217, 118, 41), 9, h.soft)
            h.icon("ph_books", 203, 237.5, 16, h.ink)
            h.icon("ph_plus", 234, 237.5, 12, h.ink)
            h.box(rect(290, 217, 126, 41), 9, h.accent)
            h.icon("ph_plus", 353, 237.5, 16, .white)
            h.touch(291, 160, tap(s, 1.3, hold: 0.25))
            h.touch(362, 244, tap(s, 2.2, hold: 0.3))
        }
    }

    private static func search(_ g: DemoStage, _ s: CGFloat) {
        g.desk()
        let typed = lin(s, 0.5, 1.6), found = p(s, 1.9, 2.3)
        let hits: [(Int, CGFloat)] = [(0, 134), (2, 267), (5, 49), (7, 351)]
        let cur = s < 3.1 ? 0 : (s < 4.2 ? 1 : 2)
        for (k, h) in hits.enumerated() where found > 0 {
            let y = 116 + CGFloat(h.0) * 20.6
            g.faded(found).box(rect(43 + h.1, y - 9.5, 82, 19), 3, k == cur ? Color(hex: 0xFFFF9800) : Color(hex: 0xFFFFD699))
        }
        let ws: [CGFloat] = [484, 450, 344, 470, 426, 242, 484, 450, 290]
        for (i, w) in ws.enumerated() { g.bar(48, 116 + CGFloat(i) * 20.6, w, DemoInk.text) }
        if found > 0 {
            for (k, h) in hits.enumerated() {
                let y = 116 + CGFloat(h.0) * 20.6
                g.faded(found).bar(48 + h.1, y, 72, Color(hex: 0xFF4A5160))
                g.faded(found).bar(554, y, 8, k == cur ? Color(hex: 0xFFE07B00) : Color(hex: 0xFFFFC266), 4)
            }
        }
        g.toolbar("insert", insertOpen: true)
        g.floating(rect(84, 50, 412, 37), 11)
        g.icon("ph_search", 103, 68.5, 15, g.ink)
        g.bar(121, 68.5, 84 * typed, g.ink, 8)
        if Int(s * 2.4) % 2 == 0 || typed < 1 { g.line(at(127 + 84 * typed, 60), at(127 + 84 * typed, 77), g.accent, 2) }
        if found > 0 { g.faded(found).bar(348, 68.5, 34, g.strongLine) }
        for (i, n) in ["ph_caret_up", "ph_caret_down", "ph_close"].enumerated() {
            let x = 409 + CGFloat(i) * 31.5
            g.dot(at(x, 68.5), 12.5, g.soft)
            g.icon(n, x, 68.5, 12, g.ink)
        }
        g.touch(444, 73, tap(s, 3.1, hold: 0.2))
        g.touch(444, 73, tap(s, 4.2, hold: 0.2))
    }

    private static func export(_ g: DemoStage, _ s: CGFloat) {
        g.desk(page: nil)
        let slide = p(s, 1.9, 2.5), out = p(s, 2.7, 3.5)
        func content(_ h: DemoStage, _ x: CGFloat, _ y: CGFloat, _ k: CGFloat) {
            h.box(rect(x + 15 * k, y + 33 * k, 100 * k, 16 * k), 3, DemoInk.yellow)
            h.bar(x + 19 * k, y + 20 * k, 118 * k, DemoInk.text, 7 * k)
            h.bar(x + 19 * k, y + 41 * k, 92 * k, DemoInk.text, 7 * k)
            h.bar(x + 19 * k, y + 62 * k, 70 * k, DemoInk.text, 7 * k)
            h.scribble(x + 22 * k, y + 104 * k, 108 * k, DemoInk.blue, amp: 11 * k, 2.4 * k)
            h.scribble(x + 22 * k, y + 143 * k, 70 * k, DemoInk.red, amp: 11 * k, 2.4 * k)
        }
        let x = mix(212, 85, slide)
        g.box(rect(x, 92, 155, 190), 3, .white)
        content(g, x, 92, 1)
        if slide > 0 { g.arrow(at(258, 176), at(318, 176), p(s, 2.4, 2.9)) }
        if out > 0 {
            let h = g.popped(out, at(410, 186))
            let r = rect(339, 88, 142, 186)
            h.shape([at(r.minX, r.minY), at(r.maxX - 34, r.minY), at(r.maxX, r.minY + 34), at(r.maxX, r.maxY), at(r.minX, r.maxY)], .white)
            h.shape([at(r.maxX - 34, r.minY), at(r.maxX, r.minY + 34), at(r.maxX - 34, r.minY + 34)], Color(hex: 0xFFC9CED6))
            content(h, r.minX, r.minY + 26, 0.86)
            h.box(rect(324, 238, 90, 32), 6, Color(hex: 0xFFD93A34))
            h.icon("ph_download", 369, 254, 17, .white)
        }
        g.tick(481, 262, p(s, 3.7, 4.0))
        g.toolbar("insert", insertOpen: true)
        g.insertBar(10)
        g.touch(DemoStage.insertX(10) + 4, 73, tap(s, 1.2))
    }

    private static func undo(_ g: DemoStage, _ s: CGFloat) {
        g.desk()
        g.lines(133, 76, 399, 2)
        g.scribble(52, 143, 396, DemoInk.blue)
        let w = lin(s, 0.2, 1.5)
        let gone = p(s, 2.3, 2.5), back = p(s, 3.4, 3.6), gone2 = p(s, 4.6, 4.8)
        let v = 1 - gone + back - gone2
        let tip = v > 0.01 ? g.faded(v).scribble(52, 208, 360, DemoInk.red, upto: w) : at(0, 0)
        if v < 0.99 { g.faded(1 - v).line(at(60, 208), at(402, 208), DemoInk.red.opacity(0.4), 1.4, dash: [4, 6]) }
        g.toolbar("pen")
        g.floating(rect(25, 58, 90, 38), 10)
        g.icon("ph_undo", 48, 77, 18, g.ink)
        g.icon("ph_redo", 91, 77, 18, g.ink.opacity(v < 0.5 ? 1 : 0.25))
        if s > 0.2 && s < 1.6 { g.pen(tip, DemoInk.red) }
        g.touch(52, 82, tap(s, 2.2, hold: 0.25))
        g.touch(95, 82, tap(s, 3.3, hold: 0.25))
        let two = tap(s, 4.5, hold: 0.6)
        if two > 0 {
            let h = g.faded(two)
            h.ring(at(470, 230), 33, DemoInk.touch, 2, dash: [5, 5])
            h.dot(at(455, 237), 9, DemoInk.touch)
            h.dot(at(486, 222), 9, DemoInk.touch)
        }
    }

    private static func fit(_ g: DemoStage, _ s: CGFloat) {
        g.desk(page: nil)
        let q = p(s, 1.2, 1.9) * (1 - p(s, 4.2, 4.9))
        let w = mix(547, 164, q), x = 290 - w / 2, h = mix(560, 230, q)
        g.box(rect(x, 52, w, h), 2, .white)
        let k = w / 547
        g.lines(x + 31 * k + 10 * q, 79 + 9 * q, w - 62 * k - 20 * q, 7, step: mix(39, 34.6, q), DemoInk.text, mix(13, 9, q))
        g.toolbar("fit")
        g.touch(492, 33, tap(s, 1.1))
        g.touch(492, 33, tap(s, 4.1))
    }

    private static func readOnly(_ g: DemoStage, _ s: CGFloat) {
        g.desk()
        let on = s > 0.8, q = p(s, 1.9, 3.7)
        let c = g.clipped(rect(17, 48, 547, 242)).moved(0, -76 * q)
        c.lines(48, 120, 484, 12)
        c.picture(rect(48, 218, 230, 82))
        g.toolbar(on ? "eye" : "")
        let y = 232 - 100 * q
        if q > 0.02 { g.arrow(at(400, 240), at(400, 240 - 96 * q)) }
        g.pen(at(400, y), DemoInk.dark)
        let o = p(s, 1.6, 1.9)
        if o > 0 {
            let h = g.popped(o, at(462, 197))
            h.floating(rect(426, 181, 74, 32), 14)
            h.icon("ph_pencil", 449, 197, 15, h.ink)
            h.icon("ph_close", 479, 197, 13, DemoInk.red)
        }
        g.touch(120, 34, tap(s, 0.8))
    }

    // ================================================ المزيد في التطبيق

    private static func summary(_ g: DemoStage, _ s: CGFloat) {
        g.desk()
        let rows: [(Int, CGFloat, Color, CGFloat)] = [(1, 0.4, DemoInk.yellow, 264), (4, 2.0, DemoInk.mint, 264), (7, 3.6, DemoInk.yellow, 189)]
        for (i, t, c, w) in rows {
            let q = lin(s, t, t + 0.7)
            if q > 0 { g.box(rect(44, 66 + CGFloat(i) * 20.6, w * q, 16.5), 3, c) }
        }
        g.lines(48, 74, 257, 10)
        g.toolbar("summary")
        g.drawer(rect(363, 51, 208, 260))
        g.icon("ph_summary_fill", 384, 72, 15, g.accent)
        g.bar(401, 72, 68, g.ink, 8)
        g.icon("ph_close", 551, 72, 11, g.ink)
        g.line(at(364, 90), at(570, 90), g.accent, 1.4)
        for (k, row) in rows.enumerated() {
            let q = p(s, row.1 + 0.8, row.1 + 1.2)
            guard q > 0 else { continue }
            let y = 103 + CGFloat(k) * 51, from = 66 + CGFloat(row.0) * 20.6
            if q < 1 { g.arrow(at(316, from + 8), at(366, mix(from + 8, y + 20, 0.7)), q) }
            let h = g.faded(q).moved(-30 * (1 - q), 0)
            h.box(rect(375, y, 184, 41), 7, h.light ? .white : Color(hex: 0xFF23272D), line: h.panelLine, width: 1.3)
            h.bar(382, y + 20.5, 4, row.2, 25)
            h.bar(394, y + 14, 145 - CGFloat(k) * 18, h.muted, 6)
            h.bar(394, y + 27, 134 - CGFloat(k) * 16, h.muted, 6)
        }
    }

    private static func presets(_ g: DemoStage, _ s: CGFloat) {
        g.desk()
        let o = p(s, 0.6, 1.0), red = s > 2.8
        g.lines(48, 149, 484, 1)
        let a = lin(s, 1.2, 2.4), b = lin(s, 3.2, 4.7)
        let ta = g.scribble(52, 184, 356, DemoInk.blue, amp: 12, 2.8, upto: a)
        let tb = b > 0 ? g.scribble(52, 241, 280, DemoInk.red, amp: 14, 5, upto: b) : ta
        g.toolbar("pen")
        g.penBar(tool: 0, colors: inks, color: red ? 2 : 1, size: red ? 2 : 1, star: s > 0.6)
        if o > 0 {
            let h = g.popped(o, at(208, 80))
            h.floating(rect(87, 90, 406, 37))
            let pens: [(String, UInt32, CGFloat)] = [("ph_pen_nib_fill", 0xFF1565C0, 3), ("ph_highlighter_fill", 0xFFE0B400, 6), ("ph_pencil_fill", 0xFF4F6272, 3), ("ph_pen_nib_fill", 0xFFC62828, 5), ("ph_brush", 0xFF2E7D32, 5)]
            for (i, q) in pens.enumerated() {
                let x = 111 + CGFloat(i) * 41.3
                if i == (red ? 3 : 0) { h.box(rect(x - 17, 92.5, 34, 32), 7, h.soft) }
                h.icon(q.0, x, 102, 15, Color(hex: q.1))
                h.poly((0...12).map { at(x - 11 + CGFloat($0) * 1.85, 117 - 2.4 * sin(CGFloat($0) / 12 * 2 * .pi)) }, Color(hex: q.1), q.2)
            }
            h.sep(452, 108)
            h.dot(at(473, 108), 12, h.accent)
            h.icon("ph_plus", 473, 108, 13, .white)
        }
        if s > 1.2 && s < 2.5 { g.pen(ta, DemoInk.blue) }
        if s > 3.2 && s < 4.8 { g.pen(tb, DemoInk.red) }
        g.touch(212, 74, tap(s, 0.6, hold: 0.2))
        g.touch(240, 116, tap(s, 2.8, hold: 0.2))
    }

    private static func outline(_ g: DemoStage, _ s: CGFloat) {
        g.desk(page: rect(228, 50, 336, 250))
        let sel = s > 2.2, q = p(s, 2.3, 2.8)
        let c = g.clipped(rect(228, 50, 336, 240))
        if q < 1 { c.moved(0, -260 * q).lines(250, 76, 290, 11) }
        if q > 0 {
            let h = c.moved(0, 260 * (1 - q))
            h.bar(250, 77, 157, Color(hex: 0xFF8E99AF), 14)
            h.lines(250, 105, 290, 3)
            h.picture(rect(250, 169, 290, 97))
        }
        g.toolbar("pages")
        g.drawer(rect(10, 51, 208, 260))
        g.drawerTabs(41, 61, 1)
        let rows: [(CGFloat, CGFloat)] = [(0, 108), (17, 89), (17, 102), (0, 121), (17, 80), (17, 97)]
        for (i, r) in rows.enumerated() {
            let y = 115 + CGFloat(i) * 30.2, on = i == (sel ? 3 : 0), head = r.0 == 0
            if on { g.box(rect(18, y - 13, 191, 26), 7, g.accentSoft) }
            g.bar(29 + r.0, y, r.1, on ? g.accent : (head ? g.strongLine : g.muted))
            g.bar(184, y, 14, on ? g.accent : g.muted)
        }
        g.touch(130, 207, tap(s, 2.1))
        g.arrow(at(222, 206), at(246, 146), p(s, 2.6, 3.0) * (1 - p(s, 4.6, 4.8)))
    }

    /// على الآيباد: ضغط مطوّل على صفحة في الدرج يفتح قائمتها.
    private static func arrangePages(_ g: DemoStage, _ s: CGFloat) {
        g.desk(page: rect(228, 50, 336, 250))
        g.lines(250, 76, 290, 11)
        g.toolbar("pages")
        g.drawer(rect(10, 51, 208, 260))
        g.drawerTabs(41, 61, 0)
        let press = p(s, 0.5, 0.8), open = p(s, 1.5, 1.9) * (1 - p(s, 3.4, 3.6)), swap = p(s, 3.7, 4.4)
        let a = rect(25, 101, 83, 90), b = rect(121, 101, 83, 90)
        g.thumb(rect(25, 202, 83, 90)); g.thumb(rect(121, 202, 83, 90))
        // «نقل إلى الخلف»: الصفحة الثانية تصير الأولى
        g.thumb(rect(mix(a.minX, b.minX, swap), a.minY, 83, 90))
        g.thumb(rect(mix(b.minX, a.minX, swap), b.minY - 6 * sin(swap * .pi), 83, 90), on: press > 0)
        if press > 0 && open <= 0 && s < 2 {
            g.ring(at(162, 148), 24, DemoInk.touch, 2, dash: [5, 5])
        }
        g.touch(162, 148, press * (1 - p(s, 1.9, 2.1)))
        if open > 0 {
            let h = g.popped(open, at(200, 130))
            h.box(rect(212, 92, 178, 180), 12, h.light ? .white : Color(hex: 0xFF23272D), shadow: true)
            for (i, w) in ([92, 101, 108, 113, 90, 80] as [CGFloat]).enumerated() {
                let y = 108 + CGFloat(i) * 29.6
                if i == 1 && s > 2.7 { h.box(rect(218, y - 13, 166, 26), 6, h.accentSoft) }
                h.bar(226, y, w, i == 5 ? Color(hex: 0xFFD9534F) : (i == 1 ? h.accent : h.strongLine))
                if i < 5 { h.line(at(213, y + 14.8), at(389, y + 14.8), h.panelLine.opacity(0.7), 1) }
            }
            h.touch(300, 140, tap(s, 2.8, hold: 0.3))
        }
        g.tick(108, 101, p(s, 4.5, 4.8))
    }

    private static func translate(_ g: DemoStage, _ s: CGFloat) {
        g.desk()
        let q = p(s, 0.3, 1.2), menu = p(s, 1.3, 1.6), o = p(s, 2.6, 3.0)
        let x = mix(60, 471, q)
        if q > 0 { g.box(rect(45, 147, x - 45, 22), 0, Color(hex: 0xFFC3D6F6)) }
        g.lines(48, 76, 484, 10)
        if q > 0 {
            for e in [45, x] { g.line(at(e, 147), at(e, 174), DemoInk.bar, 2.4); g.dot(at(e, 176), 6.5, DemoInk.bar) }
        }
        if menu > 0 {
            let h = g.popped(menu, at(228, 135))
            h.floating(rect(121, 104, 213, 31), 9)
            h.box(rect(250, 108, 37, 23), 6, h.accent)
            for (i, n) in ["ph_summary", "ph_copy", "ph_cards", "ph_translate", "ph_more"].enumerated() {
                h.icon(n, 145 + CGFloat(i) * 41, 119.5, 15, i == 3 ? .white : h.ink)
            }
        }
        g.toolbar("pen")
        g.touch(278, 132, tap(s, 2.4, hold: 0.2))
        if o > 0 {
            g.faded(o).box(CGRect(origin: .zero, size: DemoStage.size), 0, .black.opacity(0.35))
            let h = g.popped(o, at(290, 170))
            h.box(rect(133, 65, 314, 213), 18, h.panel, line: h.light ? nil : h.panelLine, shadow: true)
            h.box(rect(149, 80, 34, 34), 9, h.accentSoft)
            h.icon("ph_translate", 166, 97, 17, h.accent)
            h.bar(196, 97, 85, h.ink, 10)
            h.icon("ph_close", 426, 97, 13, h.ink)
            h.box(rect(150, 126, 280, 53), 9, h.light ? .white : Color(hex: 0xFF23272D), line: h.panelLine, width: 1.4)
            h.bar(164, 144, 242, h.muted)
            h.bar(164, 161, 225, h.muted)
            h.icon("ph_caret_down", 290, 189, 12, h.ink)
            h.box(rect(150, 198, 280, 63), 9, h.accentSoft, line: h.accent, width: 1.4)
            h.bar(164, 219, 230 * lin(s, 3.2, 4.0), h.accent, 9)
            h.bar(164, 238, 145 * lin(s, 4.0, 4.6), h.accent, 9)
        }
    }

    /// على الآيباد: الموضوع في القائمة الجانبية، وقائمته بأربعة أزرار سريعة ثالثها «الامتحان».
    private static func exam(_ g: DemoStage, _ s: CGFloat) {
        g.box(CGRect(origin: .zero, size: DemoStage.size), 0, g.light ? Color(hex: 0xFFF5F7F8) : Color(hex: 0xFF101214))
        g.box(rect(0, 0, 172, 290), 0, g.light ? Color(hex: 0xFFE3EDFC) : Color(hex: 0xFF1A1E24))
        g.bar(17, 29, 91, g.ink, 11)
        let set = p(s, 4.6, 5.0)
        for i in 0..<4 {
            let y = 70 + CGFloat(i) * 47
            g.icon("ph_folder", 28, y, 21, g.accent)
            g.bar(51, y, 67, i == 1 ? g.accent : g.strongLine, 8)
        }
        if set > 0 {
            let h = g.popped(set, at(142, 117))
            h.box(rect(129, 108, 26, 18), 7, h.light ? Color(hex: 0xFFFBDCDC) : Color(hex: 0xFF4A2023))
            h.bar(134.5, 117, 15, h.light ? Color(hex: 0xFFA32626) : Color(hex: 0xFFF2A6A6), 5)
        }
        if s > 0.4 && s < 1.5 { g.faded(p(s, 0.4, 0.7)).ring(at(80, 117), 24, DemoInk.touch, 2, dash: [5, 5]) }
        let m = p(s, 1.4, 1.8), c = p(s, 2.8, 3.2)
        if m > 0 {
            let h = g.popped(m, at(110, 117))
            h.drawer(rect(186, 40, 172, 185))
            h.bar(201, 60, 81, h.ink, 10)
            for (i, n) in ["ph_cards", "ph_export", "ph_timer", "ph_pencil"].enumerated() {
                let on = i == 2 && s > 2.5
                h.box(rect(200 + CGFloat(i) * 37, 79, 33, 33), 8, on ? h.accent : h.soft)
                h.icon(n, 216.5 + CGFloat(i) * 37, 95.5, 15, on ? .white : h.ink)
            }
            for (i, w) in ([99, 118, 87] as [CGFloat]).enumerated() { h.bar(200, 141 + CGFloat(i) * 28, w, h.strongLine, 8) }
        }
        if c > 0 {
            let h = g.popped(c, at(290, 96))
            h.drawer(rect(373, 63, 195, 190))
            h.bar(389, 84, 91, h.ink, 10)
            for row in 0..<4 {
                for d in 0..<7 {
                    let x = 397 + CGFloat(d) * 24.5, y = 112 + CGFloat(row) * 22
                    if row == 2 && d == 3 && s > 3.8 { h.dot(at(x, y), 11.5, h.accent) } else {
                        let ahead = row > 1 || (row == 1 && d > 1)
                        h.bar(x - 7.5, y, 15, ahead ? h.accent : h.muted, 5)
                    }
                }
            }
            h.box(rect(389, 206, 162, 31), 15, h.accent)
            h.icon("ph_check", 470, 221.5, 16, .white)
        }
        g.touch(80, 117, p(s, 0.4, 0.7) * (1 - p(s, 1.4, 1.6)))
        g.touch(294, 99, tap(s, 2.4, hold: 0.25))
        g.touch(474, 160, tap(s, 3.7, hold: 0.2))
        g.touch(474, 224, tap(s, 4.5, hold: 0.2))
    }

    private static func cards(_ g: DemoStage, _ s: CGFloat) {
        g.box(CGRect(origin: .zero, size: DemoStage.size), 0, g.light ? Color(hex: 0xFFF5F7F8) : Color(hex: 0xFF101214))
        for x in [48, 532] as [CGFloat] {
            g.dot(at(x, 133), 20, g.soft)
            let h = g
            var turned = h
            turned.g.translateBy(x: x, y: 133)
            turned.g.rotate(by: .degrees(x < 290 ? 90 : -90))
            turned.icon("ph_caret_down", 0, 0, 14, g.ink)
        }
        for i in 0..<5 { g.bar(i == 0 ? 248 : (i == 1 ? 264 : 274 + CGFloat(i) * 15.5 - 17), 265, i == 1 ? 17 : 8, i == 1 ? g.accent : g.muted, 7) }
        // تنقلب حول محورها الرأسي مرتين: الوجه ثم الإجابة ثم الوجه
        let turn = p(s, 1.5, 2.2) + p(s, 4.6, 5.3)
        let k = cos(turn * .pi), back = turn > 0.5 && turn < 1.5
        let h = g.scaled(1, at(290, 133), kx: max(0.02, abs(k)))
        let r = rect(92, 27, 397, 212)
        if back {
            h.box(r, 20, Color(hex: 0xFFFFFBF1), line: h.accent, width: 2.6)
            h.bar(237, 60, 107, DemoInk.bar, 9)
            h.bar(269, 79, 43, DemoInk.bar, 3)
            for (i, w) in ([266, 247, 160, 258] as [CGFloat]).enumerated() { h.bar(157, 108 + CGFloat(i) * 24.2, w, DemoInk.text, 9) }
        } else {
            h.box(r, 20, .white, line: Color(hex: 0xFFC9D8F0), width: 2.6)
            h.bar(181, 122, 218, DemoInk.black, 17)
            h.bar(227, 154, 126, DemoInk.black, 17)
        }
        g.touch(398, 182, tap(s, 1.4))
        g.touch(398, 182, tap(s, 4.5))
    }
}
