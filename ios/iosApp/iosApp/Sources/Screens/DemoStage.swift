import SwiftUI

// أدوات الرسم المشتركة بين الرسوم المتحركة في «تعرّف على الأدوات».
// المسرح مقاسه ثابت (580 × 290) ويُكبَّر ليملأ مكانه: شاشة قارئ مصغّرة بشريطها الأزرق وصفحتها البيضاء.

/// ألوان ثابتة في الرسوم (الصفحة والحبر لا يتغيران مع المظهر).
enum DemoInk {
    static let desk = Color(hex: 0xFF0B3D83)
    static let bar = Color(hex: 0xFF1265DB)
    static let blue = Color(hex: 0xFF1565C0)
    static let red = Color(hex: 0xFFC62828)
    static let green = Color(hex: 0xFF2E7D32)
    static let black = Color(hex: 0xFF111111)
    static let text = Color(hex: 0xFFCBD1DB)
    static let dark = Color(hex: 0xFF6B7280)
    static let yellow = Color(hex: 0xFFFFEB3B)
    static let mint = Color(hex: 0xFF69F0AE)
    static let pink = Color(hex: 0xFFFF80AB)
    static let touch = Color(hex: 0xFFFFA726)
    static let ok = Color(hex: 0xFF22C55E)
    static let tape = Color(hex: 0xFFF2A65A)
    static let note = Color(hex: 0xFFF8E58C)
}

struct DemoStage {
    static let size = CGSize(width: 580, height: 290)
    var g: GraphicsContext
    let light: Bool

    // ------------------------------------------------ ألوان تتبع المظهر
    var panel: Color { light ? Color(hex: 0xFFFCFCFD) : Color(hex: 0xFF1E2227) }
    var panelLine: Color { light ? Color(hex: 0xFFC9D8F0) : Color(hex: 0xFF3A3F47) }
    var ink: Color { light ? Color(hex: 0xFF111111) : Color(hex: 0xFFF2F2F2) }
    var onInk: Color { light ? .white : Color(hex: 0xFF111111) }
    var soft: Color { light ? Color(hex: 0xFFEEF0F4) : Color(hex: 0xFF2C3138) }
    var muted: Color { light ? Color(hex: 0xFFD2D7DF) : Color(hex: 0xFF4A505A) }
    var strongLine: Color { light ? Color(hex: 0xFF5B616B) : Color(hex: 0xFFB9BEC7) }
    var accent: Color { light ? Color(hex: 0xFF1265DB) : Color(hex: 0xFF4D8EF5) }
    var accentSoft: Color { light ? Color(hex: 0xFFE3EDFC) : Color(hex: 0xFF1D3050) }

    // ------------------------------------------------ الأساسيات

    func box(_ r: CGRect, _ radius: CGFloat, _ fill: Color, line: Color? = nil, width: CGFloat = 1, shadow: Bool = false) {
        let p = Path(roundedRect: r, cornerRadius: radius)
        if shadow {
            var h = g
            h.addFilter(.shadow(color: .black.opacity(0.28), radius: 5, x: 0, y: 2))
            h.fill(p, with: .color(fill))
        } else {
            g.fill(p, with: .color(fill))
        }
        if let line { g.stroke(p, with: .color(line), lineWidth: width) }
    }

    func outline(_ r: CGRect, _ radius: CGFloat, _ c: Color, _ w: CGFloat = 2, dash: [CGFloat] = []) {
        g.stroke(Path(roundedRect: r, cornerRadius: radius), with: .color(c), style: StrokeStyle(lineWidth: w, lineCap: .round, lineJoin: .round, dash: dash))
    }

    func dot(_ c: CGPoint, _ r: CGFloat, _ fill: Color) {
        g.fill(Path(ellipseIn: CGRect(x: c.x - r, y: c.y - r, width: r * 2, height: r * 2)), with: .color(fill))
    }

    func ring(_ c: CGPoint, _ r: CGFloat, _ color: Color, _ w: CGFloat = 2, dash: [CGFloat] = []) {
        g.stroke(Path(ellipseIn: CGRect(x: c.x - r, y: c.y - r, width: r * 2, height: r * 2)), with: .color(color), style: StrokeStyle(lineWidth: w, lineCap: .round, dash: dash))
    }

    /// قوس يبدأ من الأعلى مع عقارب الساعة.
    func arc(_ c: CGPoint, _ r: CGFloat, upto: CGFloat, _ color: Color, _ w: CGFloat) {
        guard upto > 0.002 else { return }
        var pts: [CGPoint] = []
        let n = max(2, Int(60 * upto))
        for i in 0...n {
            let a = -CGFloat.pi / 2 + 2 * CGFloat.pi * upto * CGFloat(i) / CGFloat(n)
            pts.append(CGPoint(x: c.x + r * cos(a), y: c.y + r * sin(a)))
        }
        poly(pts, color, w)
    }

    func poly(_ pts: [CGPoint], _ color: Color, _ w: CGFloat, dash: [CGFloat] = [], closed: Bool = false) {
        guard let f = pts.first, pts.count > 1 else { return }
        var p = Path()
        p.move(to: f)
        for q in pts.dropFirst() { p.addLine(to: q) }
        if closed { p.closeSubpath() }
        g.stroke(p, with: .color(color), style: StrokeStyle(lineWidth: w, lineCap: .round, lineJoin: .round, dash: dash))
    }

    func shape(_ pts: [CGPoint], _ color: Color) {
        guard let f = pts.first else { return }
        var p = Path()
        p.move(to: f)
        for q in pts.dropFirst() { p.addLine(to: q) }
        p.closeSubpath()
        g.fill(p, with: .color(color))
    }

    func line(_ a: CGPoint, _ b: CGPoint, _ color: Color, _ w: CGFloat = 2, dash: [CGFloat] = []) { poly([a, b], color, w, dash: dash) }

    /// سطر نص مكان الكلمات.
    func bar(_ x: CGFloat, _ y: CGFloat, _ w: CGFloat, _ color: Color, _ h: CGFloat = 7) {
        guard w > 0.5 else { return }
        g.fill(Path(roundedRect: CGRect(x: x, y: y - h / 2, width: w, height: h), cornerRadius: h / 2), with: .color(color))
    }

    func icon(_ name: String, _ x: CGFloat, _ y: CGFloat, _ size: CGFloat = 17, _ color: Color = .white) {
        // shading للصورة المحلولة يبقى على لون أول استعمال للأيقونة نفسها: اللون يُملأ فوق شكلها في طبقة
        let r = CGRect(x: x - size / 2, y: y - size / 2, width: size, height: size)
        g.drawLayer { l in
            l.draw(Image(name).renderingMode(.template), in: r)
            l.blendMode = .sourceIn
            l.fill(Path(r.insetBy(dx: -1, dy: -1)), with: .color(color))
        }
    }

    // ------------------------------------------------ نسخ من المسرح

    func faded(_ a: CGFloat) -> DemoStage {
        var s = self
        s.g.opacity *= Double(min(max(a, 0), 1))
        return s
    }

    func moved(_ dx: CGFloat, _ dy: CGFloat) -> DemoStage {
        var s = self
        s.g.translateBy(x: dx, y: dy)
        return s
    }

    /// تكبير حول نقطة.
    func scaled(_ k: CGFloat, _ c: CGPoint, kx: CGFloat? = nil) -> DemoStage {
        var s = self
        s.g.translateBy(x: c.x, y: c.y)
        s.g.scaleBy(x: max(0.001, kx ?? k), y: max(0.001, k))
        s.g.translateBy(x: -c.x, y: -c.y)
        return s
    }

    func clipped(_ r: CGRect, _ radius: CGFloat = 0) -> DemoStage {
        var s = self
        s.g.clip(to: Path(roundedRect: r, cornerRadius: radius))
        return s
    }

    /// يظهر من نقطة: يكبر ويزداد وضوحًا.
    func popped(_ p: CGFloat, _ from: CGPoint) -> DemoStage { faded(p * 1.6).scaled(0.6 + 0.4 * p, from) }

    // ------------------------------------------------ قطع جاهزة

    /// الخلفية الزرقاء والصفحة البيضاء.
    func desk(page: CGRect? = CGRect(x: 17, y: 50, width: 547, height: 250), fill: Color = .white) {
        box(CGRect(origin: .zero, size: DemoStage.size), 0, DemoInk.desk)
        if let page { box(page, 2, fill) }
    }

    static let widths: [CGFloat] = [1, 0.93, 0.6, 0.97, 0.88, 0.5]

    /// أسطر الصفحة.
    func lines(_ x: CGFloat, _ y: CGFloat, _ w: CGFloat, _ n: Int, step: CGFloat = 20.6, _ color: Color = DemoInk.text, _ h: CGFloat = 7, from: Int = 0) {
        for i in 0..<max(0, n) { bar(x, y + CGFloat(i) * step, w * DemoStage.widths[(i + from) % 6], color, h) }
    }

    /// شخبطة حلقات تشبه خط اليد: يُرسم منها الجزء upto، وتعيد مكان رأس القلم.
    @discardableResult
    func scribble(_ x: CGFloat, _ y: CGFloat, _ w: CGFloat, _ color: Color, amp: CGFloat = 13, _ lw: CGFloat = 3, upto: CGFloat = 1, from: CGFloat = 0) -> CGPoint {
        let adv = amp * 1.02
        let loops = max(1, (w / adv).rounded())
        let step = w / loops
        let n = Int(loops) * 16
        var pts: [CGPoint] = []
        var tip = CGPoint(x: x, y: y)
        let end = Int(CGFloat(n) * min(max(upto, 0), 1))
        let begin = Int(CGFloat(n) * min(max(from, 0), 1))
        guard end >= begin else { return tip }
        for i in begin...end {
            let th = CGFloat(i) / 16
            let env = 0.62 + 0.38 * sin(th * 0.9 + 0.6)
            let a = th * 2 * CGFloat.pi + 2.4
            let px = x + step * th + amp * 0.52 * env * cos(a) - amp * 0.28 * env * sin(a)
            let py = y + amp * env * sin(a)
            tip = CGPoint(x: px, y: py)
            pts.append(tip)
        }
        if upto > 0.004 { poly(pts, color, lw) }
        return tip
    }

    /// قلم داكن مائل، رأسه عند النقطة.
    func pen(_ tip: CGPoint, _ color: Color) {
        let dir = CGPoint(x: 0.6, y: -0.8), nor = CGPoint(x: 0.8, y: 0.6)
        func at(_ along: CGFloat, _ side: CGFloat) -> CGPoint {
            CGPoint(x: tip.x + dir.x * along + nor.x * side, y: tip.y + dir.y * along + nor.y * side)
        }
        shape([at(0, 0), at(14, -5), at(14, 5)], Color(hex: 0xFFF3D3A8))
        shape([at(0, 0), at(5, -1.8), at(5, 1.8)], color)
        shape([at(14, -5), at(60, -5), at(60, 5), at(14, 5)], Color(hex: 0xFF2B313B))
        shape([at(18, -5), at(24, -5), at(24, 5), at(18, 5)], color)
    }

    /// لمسة إصبع برتقالية: press من 0 إلى 1.
    func touch(_ x: CGFloat, _ y: CGFloat, _ press: CGFloat = 1) {
        guard press > 0.01 else { return }
        let s = faded(press)
        let c = CGPoint(x: x, y: y)
        s.dot(c, 11 + 7 * press, DemoInk.touch.opacity(0.32))
        s.dot(c, 9.5, .white)
        s.dot(c, 7.6, DemoInk.touch)
    }

    func arrow(_ a: CGPoint, _ b: CGPoint, _ p: CGFloat = 1, _ color: Color = Color(hex: 0xFFFF9800)) {
        guard p > 0.05 else { return }
        let e = CGPoint(x: a.x + (b.x - a.x) * p, y: a.y + (b.y - a.y) * p)
        line(a, e, color, 3)
        let t = atan2(b.y - a.y, b.x - a.x)
        for d in [2.55, -2.55] as [CGFloat] {
            line(e, CGPoint(x: e.x + 9 * cos(t + d), y: e.y + 9 * sin(t + d)), color, 3)
        }
    }

    func tick(_ x: CGFloat, _ y: CGFloat, _ p: CGFloat = 1) {
        guard p > 0.01 else { return }
        let s = popped(p, CGPoint(x: x, y: y))
        s.dot(CGPoint(x: x, y: y), 13, DemoInk.ok)
        s.icon("ph_check", x, y, 15, .white)
    }

    /// صورة جبال (0 أزرق، 1 برتقالي، 2 أخضر).
    func picture(_ r: CGRect, _ kind: Int = 0) {
        let sky: [UInt32] = [0xFFCFE6F8, 0xFFFBE1C6, 0xFFD8F0D9]
        let far: [UInt32] = [0xFF5D8DB8, 0xFFE39B5B, 0xFF6FAF7A]
        let near: [UInt32] = [0xFF426E9A, 0xFFB96A3A, 0xFF3F824C]
        func at(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: r.minX + r.width * x, y: r.minY + r.height * y) }
        let k = kind % 3
        g.fill(Path(CGRect(x: r.minX, y: r.minY, width: r.width, height: r.height)), with: .color(Color(hex: sky[k])))
        g.fill(Path(ellipseIn: CGRect(x: r.minX + r.width * 0.68, y: r.minY + r.height * 0.14, width: r.width * 0.16, height: r.height * 0.23)), with: .color(Color(hex: 0xFFF3C85C)))
        shape([at(0, 1), at(0.34, 0.37), at(0.68, 1)], Color(hex: far[k]))
        shape([at(0.36, 1), at(0.68, 0.54), at(1, 1)], Color(hex: near[k]))
    }

    /// شريط علامة ذهبي بذيل مشقوق.
    func ribbon(_ x: CGFloat, _ y: CGFloat, _ w: CGFloat, _ h: CGFloat) {
        guard h > 1 else { return }
        shape([CGPoint(x: x, y: y), CGPoint(x: x + w, y: y), CGPoint(x: x + w, y: y + h),
               CGPoint(x: x + w / 2, y: y + h - w * 0.4), CGPoint(x: x, y: y + h)], Color(hex: 0xFFC9A44C))
    }

    // ------------------------------------------------ أشرطة القارئ

    /// زر في الشريط الأزرق، والمختار على شريحة بيضاء.
    private func tool(_ name: String, _ x: CGFloat, on: Bool, y: CGFloat = 24) {
        if on {
            box(CGRect(x: x - 15, y: y - 15, width: 30, height: 30), 8, .white)
            icon(filled(name), x, y - 1, 18, DemoInk.black)
            bar(x - 5, y + 12, 10, DemoInk.bar, 2.4)
        } else {
            icon(name, x, y, 18, .white)
        }
    }

    private func filled(_ name: String) -> String {
        ["ph_pages", "ph_bookmark", "ph_timer", "ph_pen_nib", "ph_highlighter", "ph_eraser", "ph_laser", "ph_summary"].contains(name) ? name + "_fill" : name
    }

    /// مكان كل زر في الشريط (مثل شريط الآيباد).
    static let spot: [String: CGFloat] = [
        "pages": 26, "bookmark": 60, "timer": 88, "eye": 116, "pen": 204, "eraser": 232, "laser": 260, "lasso": 288,
        "shapes": 316, "tape": 344, "insert": 378, "fit": 488, "more": 521, "summary": 554
    ]

    /// الشريط الأزرق. sel الزر المختار؛ وhighlighter يضع الهايلايتر مكان القلم.
    func toolbar(_ sel: String, highlighter: Bool = false, insertOpen: Bool = false) {
        let r = CGRect(x: 8, y: 6, width: 564, height: 37)
        box(r, 9, DemoInk.bar)
        for x in [43, 361, 504.5, 537.5] as [CGFloat] { line(CGPoint(x: x, y: 15), CGPoint(x: x, y: 34), .white.opacity(0.22), 1) }
        let icons: [(String, String)] = [
            ("pages", "ph_pages"), ("bookmark", "ph_bookmark"), ("timer", "ph_timer"), ("eye", "ph_eye"),
            ("pen", highlighter ? "ph_highlighter" : "ph_pen_nib"), ("eraser", "ph_eraser"), ("laser", "ph_laser"), ("lasso", "ph_lasso"),
            ("shapes", "ph_shapes"), ("tape", "ph_tape"), ("insert", insertOpen ? "ph_caret_up" : "ph_caret_down"),
            ("fit", "ph_fit"), ("more", "ph_more"), ("summary", "ph_summary")
        ]
        for (id, name) in icons { tool(name, DemoStage.spot[id] ?? 0, on: id == sel) }
    }

    /// بطاقة شريط عائم.
    func floating(_ r: CGRect, _ radius: CGFloat = 10) {
        box(r, radius, light ? .white : Color(hex: 0xFF1C1C1C), line: light ? Color(hex: 0xFFD5D8DD) : Color(hex: 0xFF333333), shadow: true)
    }

    /// زر في شريط عائم، والمختار على شريحة بلون الحبر.
    func chip(_ name: String, _ x: CGFloat, _ y: CGFloat, on: Bool = false, tint: Color? = nil, _ size: CGFloat = 16) {
        if on { box(CGRect(x: x - 14, y: y - 13.5, width: 28, height: 27), 7, ink) }
        icon(name, x, y, size, on ? onInk : (tint ?? ink))
    }

    func sep(_ x: CGFloat, _ y: CGFloat, _ h: CGFloat = 18) { line(CGPoint(x: x, y: y - h / 2), CGPoint(x: x, y: y + h / 2), muted, 1) }

    /// شريط الأقلام. tool: 0 قلم، 1 رصاص، 2 هايلايتر.
    func penBar(tool t: Int, colors: [Color], color: Int, size: Int = 1, star: Bool = false, auto: Bool = false) {
        let y: CGFloat = 66
        floating(CGRect(x: 87, y: 50, width: 406, height: 32))
        chip(t == 0 ? "ph_pen_nib_fill" : "ph_pen_nib", 106, y, on: t == 0)
        chip("ph_pencil", 137, y, on: t == 1)
        chip(t == 2 ? "ph_highlighter_fill" : "ph_highlighter", 169, y, on: t == 2)
        sep(190, y)
        icon(star ? "ph_star_fill" : "ph_star", 208, y, 16, accent)
        icon("ph_beautify", 238, y, 16, auto ? accent : ink)
        if auto { dot(CGPoint(x: 248, y: 58), 3, accent) }
        sep(259, y)
        for (i, c) in colors.enumerated() {
            let p = CGPoint(x: 279 + CGFloat(i) * 29, y: y)
            dot(p, 8.5, c)
            if c == DemoInk.black && !light { ring(p, 8.5, muted, 1) }
            if i == color { ring(p, 11.5, ink, 2) }
        }
        icon("ph_plus", 363, y, 13, ink)
        sep(381, y)
        for (i, h) in ([2.4, 5, 8] as [CGFloat]).enumerated() {
            let x = 398 + CGFloat(i) * 27
            if i == size { box(CGRect(x: x - 12, y: y - 12, width: 24, height: 24), 6, soft) }
            bar(x - 8, y, 16, ink, h)
        }
    }

    static let insertIcons = ["ph_image", "ph_sticker", "ph_text", "ph_sticky_note", "ph_link", "ph_split", "ph_mic", "ph_zoom_write", "ph_add_page", "ph_search", "ph_export", "ph_moon"]
    static func insertX(_ i: Int) -> CGFloat { 117 + CGFloat(i) * 31.5 }

    /// شريط الإدراج والزر المختار فيه (-1 = بلا اختيار).
    func insertBar(_ sel: Int, recording: Bool = false) {
        floating(CGRect(x: 97, y: 50, width: 387, height: 32))
        for (i, n) in DemoStage.insertIcons.enumerated() {
            let x = DemoStage.insertX(i)
            chip(n, x, 66, on: i == sel)
            if recording && i == 6 {
                box(CGRect(x: x - 14, y: 52.5, width: 28, height: 27), 7, ink)
                dot(CGPoint(x: x, y: 66), 6, Color(hex: 0xFFE5484D))
            }
        }
    }

    /// درج جانبي (الصفحات يسارًا، الملخصات يمينًا).
    func drawer(_ r: CGRect) { box(r, 12, panel, line: panelLine, width: 1.4, shadow: true) }

    /// تبويبات درج الصفحات الأربعة.
    func drawerTabs(_ x: CGFloat, _ y: CGFloat, _ sel: Int) {
        box(CGRect(x: x, y: y, width: 146, height: 29), 8, soft)
        for (i, n) in ["ph_pages", "ph_list", "ph_bookmark", "ph_waveform"].enumerated() {
            let cx = x + 20 + CGFloat(i) * 35.3
            if i == sel { box(CGRect(x: cx - 17, y: y + 3, width: 34, height: 23), 6, light ? .white : Color(hex: 0xFF14171B)) }
            icon(n, cx, y + 14.5, 13, i == sel ? accent : strongLine)
        }
    }

    /// صفحة مصغرة في الدرج.
    func thumb(_ r: CGRect, on: Bool = false, line c: Color? = nil) {
        box(r, 3, .white, line: c ?? (on ? DemoInk.bar : Color(hex: 0xFFC9D0DA)), width: on || c != nil ? 2.6 : 1.2)
        lines(r.minX + 10, r.minY + 14, r.width - 20, 4, step: 13.5, DemoInk.text, 4)
    }

    /// تموّج الصوت: يتحرك مع الوقت.
    func waveform(_ x: CGFloat, _ y: CGFloat, _ w: CGFloat, _ color: Color, _ time: CGFloat, height: CGFloat = 13) {
        let n = Int(w / 5)
        for i in 0..<n {
            let f = CGFloat(i)
            let v = abs(sin(f * 1.7 + time * 3) * cos(f * 0.6 - time * 2))
            let h = 2 + height * v
            line(CGPoint(x: x + f * 5, y: y - h), CGPoint(x: x + f * 5, y: y + h), color, 2.4)
        }
    }
}
