import Foundation
import CoreGraphics

/// الأشكال الجاهزة في DrawingML (يستعملها أيضًا محوّل ppt): المسار ومستطيل النص.
enum PptxShapes {
    struct Geo {
        let path: CGPath
        /// الأشكال ذات الثقب (الحلقة والإطار) تُملأ بقاعدة الزوجي-الفردي.
        let evenOdd: Bool
    }

    private static func pt(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: x, y: y) }

    /// قوس من بيضاوي داخل rect (y للأسفل): الزوايا بالدرجات، والموجبة باتجاه عقارب الساعة على الشاشة.
    static func addArc(_ p: CGMutablePath, _ r: CGRect, _ startDeg: CGFloat, _ sweepDeg: CGFloat, moveFirst: Bool = false) {
        let rx = r.width / 2, ry = r.height / 2
        guard rx > 0, ry > 0 else { return }
        let t = CGAffineTransform(a: rx, b: 0, c: 0, d: ry, tx: r.midX, ty: r.midY)
        let s = startDeg * .pi / 180, e = (startDeg + sweepDeg) * .pi / 180
        if moveFirst || p.isEmpty { p.move(to: pt(r.midX + rx * cos(s), r.midY + ry * sin(s))) }
        p.addArc(center: .zero, radius: 1, startAngle: s, endAngle: e, clockwise: sweepDeg < 0, transform: t)
    }

    static func roundRect(_ p: CGMutablePath, _ r: CGRect, _ rx: CGFloat, _ ry: CGFloat) {
        let cw = max(0, min(rx, r.width / 2)), ch = max(0, min(ry, r.height / 2))
        if cw <= 0 || ch <= 0 { p.addRect(r) } else { p.addRoundedRect(in: r, cornerWidth: cw, cornerHeight: ch) }
    }

    /// مستطيل بزوايا مختلفة: [أعلى يسار، أعلى يمين، أسفل يمين، أسفل يسار].
    static func roundRectCorners(_ p: CGMutablePath, _ r: CGRect, _ c: [CGFloat]) {
        let m = min(r.width, r.height) / 2
        let tl = min(c[0], m), tr = min(c[1], m), br = min(c[2], m), bl = min(c[3], m)
        p.move(to: pt(r.minX + tl, r.minY))
        p.addLine(to: pt(r.maxX - tr, r.minY))
        if tr > 0 { addArc(p, CGRect(x: r.maxX - 2 * tr, y: r.minY, width: 2 * tr, height: 2 * tr), 270, 90) }
        p.addLine(to: pt(r.maxX, r.maxY - br))
        if br > 0 { addArc(p, CGRect(x: r.maxX - 2 * br, y: r.maxY - 2 * br, width: 2 * br, height: 2 * br), 0, 90) }
        p.addLine(to: pt(r.minX + bl, r.maxY))
        if bl > 0 { addArc(p, CGRect(x: r.minX, y: r.maxY - 2 * bl, width: 2 * bl, height: 2 * bl), 90, 90) }
        p.addLine(to: pt(r.minX, r.minY + tl))
        if tl > 0 { addArc(p, CGRect(x: r.minX, y: r.minY, width: 2 * tl, height: 2 * tl), 180, 90) }
        p.closeSubpath()
    }

    static func presetTextRect(_ prst: String, _ adj: [String: CGFloat], _ w: CGFloat, _ h: CGFloat) -> CGRect {
        func a(_ n: String, _ d: CGFloat) -> CGFloat { (adj[n] ?? d) / 100_000 }
        func R(_ l: CGFloat, _ t: CGFloat, _ r: CGFloat, _ b: CGFloat) -> CGRect { CGRect(x: l, y: t, width: r - l, height: b - t) }
        let ss = min(w, h)
        switch prst {
        case "ellipse", "flowChartConnector": let k: CGFloat = 0.14645; return R(w * k, h * k, w * (1 - k), h * (1 - k))
        case "roundRect", "flowChartAlternateProcess": let d = ss * a("adj", 16667) * 0.29289; return R(d, d, w - d, h - d)
        case "diamond", "flowChartDecision": return R(w / 4, h / 4, w * 3 / 4, h * 3 / 4)
        case "triangle", "flowChartExtract": let t = w * a("adj", 50000); return R(t / 2, h / 2, (t + w) / 2, h)
        case "rtTriangle": return R(w / 12, h * 7 / 12, w * 7 / 12, h * 11 / 12)
        case "parallelogram", "flowChartInputOutput", "trapezoid": let o = ss * a("adj", 25000) * 0.66; return R(o, h * 0.1, w - o, h * 0.9)
        case "hexagon": let o = ss * a("adj", 25000) * 0.66; return R(o, h * 0.15, w - o, h * 0.85)
        case "octagon": let o = ss * a("adj", 29289) / 2; return R(o, o, w - o, h - o)
        case "chevron":
            let o = ss * a("adj", 50000)
            let l = min(o, w - o), r = max(o, w - o)
            return r - l < 1 ? R(w / 2 - 0.5, 0, w / 2 + 0.5, h) : R(l, 0, r, h)
        case "pentagon", "homePlate": let o = ss * a("adj", 50000); return R(0, 0, w - o / 2, h)
        case "star4": return R(w * 0.33, h * 0.33, w * 0.67, h * 0.67)
        case "star5": return R(w * 0.31, h * 0.40, w * 0.69, h * 0.73)
        case "star6", "star7", "star8": return R(w * 0.25, h * 0.25, w * 0.75, h * 0.75)
        case "rightArrow", "leftArrow": let t = h * (1 - a("adj1", 50000)) / 2; return R(0, t, w, h - t)
        case "upArrow", "downArrow": let t = w * (1 - a("adj1", 50000)) / 2; return R(t, 0, w - t, h)
        case "plus", "mathPlus": let o = ss * a("adj", 25000); return R(0, o, w, h - o)
        case "flowChartTerminator": return R(w * 0.07, h * 0.15, w * 0.93, h * 0.85)
        case "cloud", "cloudCallout": return R(w * 0.15, h * 0.15, w * 0.85, h * 0.85)
        case "heart": return R(w * 0.2, h * 0.2, w * 0.8, h * 0.75)
        case "can": let d = ss * a("adj", 25000); return R(0, d, w, h - d / 2)
        default: return CGRect(x: 0, y: 0, width: w, height: h)
        }
    }

    /// الأشكال المفتوحة (أقواس) تُرسم خطًا فقط بلا تعبئة.
    static func isOpenPreset(_ prst: String) -> Bool {
        prst == "arc" || prst.hasSuffix("Bracket") || prst.hasSuffix("Brace") || prst == "bracketPair" || prst == "bracePair"
    }

    static func presetPath(_ prst: String, _ adj: [String: CGFloat], _ w: CGFloat, _ h: CGFloat) -> Geo {
        func a(_ n: String, _ d: CGFloat) -> CGFloat { (adj[n] ?? d) / 100_000 }
        let ss = min(w, h)
        let p = CGMutablePath()
        var evenOdd = false
        func poly(_ pts: [(CGFloat, CGFloat)]) {
            guard let f = pts.first else { return }
            p.move(to: pt(f.0, f.1))
            for q in pts.dropFirst() { p.addLine(to: pt(q.0, q.1)) }
            p.closeSubpath()
        }
        let full = CGRect(x: 0, y: 0, width: w, height: h)
        switch prst {
        case "rect", "flowChartProcess", "textBox": p.addRect(full)
        case "roundRect", "flowChartAlternateProcess": let r = ss * a("adj", 16667); roundRect(p, full, r, r)
        case "ellipse", "flowChartConnector": p.addEllipse(in: full)
        case "line", "straightConnector1": p.move(to: .zero); p.addLine(to: pt(w, h))
        case "bentConnector2": p.move(to: .zero); p.addLine(to: pt(w, 0)); p.addLine(to: pt(w, h))
        case "bentConnector3":
            let m = w * a("adj1", 50000)
            p.move(to: .zero); p.addLine(to: pt(m, 0)); p.addLine(to: pt(m, h)); p.addLine(to: pt(w, h))
        case "curvedConnector3": p.move(to: .zero); p.addCurve(to: pt(w, h), control1: pt(w / 2, 0), control2: pt(w / 2, h))
        case "triangle", "flowChartExtract": let t = w * a("adj", 50000); poly([(t, 0), (w, h), (0, h)])
        case "rtTriangle": poly([(0, 0), (w, h), (0, h)])
        case "diamond", "flowChartDecision": poly([(w / 2, 0), (w, h / 2), (w / 2, h), (0, h / 2)])
        case "parallelogram", "flowChartInputOutput": let o = ss * a("adj", 25000); poly([(o, 0), (w, 0), (w - o, h), (0, h)])
        case "trapezoid": let o = ss * a("adj", 25000); poly([(o, 0), (w - o, 0), (w, h), (0, h)])
        case "pentagon", "homePlate": let o = ss * a("adj", 50000); poly([(0, 0), (w - o, 0), (w, h / 2), (w - o, h), (0, h)])
        case "chevron": let o = ss * a("adj", 50000); poly([(0, 0), (w - o, 0), (w, h / 2), (w - o, h), (0, h), (o, h / 2)])
        case "hexagon": let o = ss * a("adj", 25000); poly([(o, 0), (w - o, 0), (w, h / 2), (w - o, h), (o, h), (0, h / 2)])
        case "octagon": let o = ss * a("adj", 29289); poly([(o, 0), (w - o, 0), (w, o), (w, h - o), (w - o, h), (o, h), (0, h - o), (0, o)])
        case "regularPentagon": polygon(p, 5, w, h)
        case "star5": star(p, 5, w, h, 0.38)
        case "star4": star(p, 4, w, h, 0.25)
        case "star6": star(p, 6, w, h, 0.5)
        case "rightArrow":
            let sh = h * a("adj1", 50000), hd = ss * a("adj2", 50000)
            poly([(0, (h - sh) / 2), (w - hd, (h - sh) / 2), (w - hd, 0), (w, h / 2), (w - hd, h), (w - hd, (h + sh) / 2), (0, (h + sh) / 2)])
        case "leftArrow":
            let sh = h * a("adj1", 50000), hd = ss * a("adj2", 50000)
            poly([(w, (h - sh) / 2), (hd, (h - sh) / 2), (hd, 0), (0, h / 2), (hd, h), (hd, (h + sh) / 2), (w, (h + sh) / 2)])
        case "upArrow":
            let sh = w * a("adj1", 50000), hd = ss * a("adj2", 50000)
            poly([((w - sh) / 2, h), ((w - sh) / 2, hd), (0, hd), (w / 2, 0), (w, hd), ((w + sh) / 2, hd), ((w + sh) / 2, h)])
        case "downArrow":
            let sh = w * a("adj1", 50000), hd = ss * a("adj2", 50000)
            poly([((w - sh) / 2, 0), ((w - sh) / 2, h - hd), (0, h - hd), (w / 2, h), (w, h - hd), ((w + sh) / 2, h - hd), ((w + sh) / 2, 0)])
        case "plus":
            let o = ss * a("adj", 25000)
            poly([(o, 0), (w - o, 0), (w - o, o), (w, o), (w, h - o), (w - o, h - o), (w - o, h), (o, h), (o, h - o), (0, h - o), (0, o), (o, o)])
        case "flowChartPredefinedProcess": p.addRect(full)
        case "snip1Rect": let o = ss * a("adj", 16667); poly([(0, 0), (w - o, 0), (w, o), (w, h), (0, h)])
        case "round1Rect": let r = ss * a("adj", 16667); roundRectCorners(p, full, [0, r, 0, 0])
        case "round2SameRect": let r = ss * a("adj1", 16667); roundRectCorners(p, full, [r, r, 0, 0])
        case "donut":
            p.addEllipse(in: full)
            let d = ss * a("adj", 25000)
            p.addEllipse(in: CGRect(x: d, y: d, width: max(0, w - 2 * d), height: max(0, h - 2 * d)))
            evenOdd = true
        case "can", "flowChartMagneticDisk": roundRect(p, full, w / 2, h * 0.12)
        case "cloud", "cloudCallout": p.addEllipse(in: full)
        case "wedgeRectCallout", "wedgeRoundRectCallout":
            let r = prst == "wedgeRoundRectCallout" ? ss * 0.16 : 0
            roundRect(p, full, r, r)
            // ذيل الفقاعة: رأسه عند (المركز + adj1·w ، المركز + adj2·h)
            let tx = w / 2 + w * a("adj1", -20833), ty = h / 2 + h * a("adj2", 62500)
            if tx < 0 || tx > w || ty < 0 || ty > h {
                let dx = (tx - w / 2) / max(w, 0.001), dy = (ty - h / 2) / max(h, 0.001)
                let tail = CGMutablePath()
                if abs(dx) > abs(dy) {
                    let ex: CGFloat = dx < 0 ? 0 : w
                    let (y1, y2) = dy < 0 ? (h * 2 / 12, h * 5 / 12) : (h * 7 / 12, h * 10 / 12)
                    tail.move(to: pt(ex, y1)); tail.addLine(to: pt(tx, ty)); tail.addLine(to: pt(ex, y2))
                } else {
                    let ey: CGFloat = dy < 0 ? 0 : h
                    let (x1, x2) = dx < 0 ? (w * 2 / 12, w * 5 / 12) : (w * 7 / 12, w * 10 / 12)
                    tail.move(to: pt(x1, ey)); tail.addLine(to: pt(tx, ty)); tail.addLine(to: pt(x2, ey))
                }
                tail.closeSubpath()
                return Geo(path: p.union(tail), evenOdd: false)
            }
        case "wedgeEllipseCallout":
            p.addEllipse(in: full)
            let tx = w / 2 + w * a("adj1", -20833), ty = h / 2 + h * a("adj2", 62500)
            let nx = (tx - w / 2) / max(w / 2, 0.001), ny = (ty - h / 2) / max(h / 2, 0.001)
            if nx * nx + ny * ny > 1 {
                let ang = atan2(ny, nx)
                let tail = CGMutablePath()
                tail.move(to: pt(w / 2 + w / 2 * cos(ang - 0.25), h / 2 + h / 2 * sin(ang - 0.25)))
                tail.addLine(to: pt(tx, ty))
                tail.addLine(to: pt(w / 2 + w / 2 * cos(ang + 0.25), h / 2 + h / 2 * sin(ang + 0.25)))
                tail.closeSubpath()
                return Geo(path: p.union(tail), evenOdd: false)
            }
        case "arc", "blockArc", "pie", "chord": addArc(p, full, 270, 90, moveFirst: true)
        case "frame":
            let d = ss * a("adj1", 12500)
            p.addRect(full)
            p.addRect(CGRect(x: d, y: d, width: max(0, w - 2 * d), height: max(0, h - 2 * d)))
            evenOdd = true
        case "rightBracket", "leftBracket":
            let y1 = min(ss * a("adj", 8333), h / 2)
            p.move(to: .zero); p.addQuadCurve(to: pt(w, y1), control: pt(w, 0)); p.addLine(to: pt(w, h - y1)); p.addQuadCurve(to: pt(0, h), control: pt(w, h))
            if prst == "leftBracket" { return Geo(path: mirrorX(p, w), evenOdd: false) }
        case "rightBrace", "leftBrace":
            let y1 = min(ss * a("adj1", 8333), h / 4), ym = h * a("adj2", 50000)
            let m = w / 2
            p.move(to: .zero); p.addQuadCurve(to: pt(m, y1), control: pt(m, 0)); p.addLine(to: pt(m, ym - y1)); p.addQuadCurve(to: pt(w, ym), control: pt(m, ym))
            p.addQuadCurve(to: pt(m, ym + y1), control: pt(m, ym)); p.addLine(to: pt(m, h - y1)); p.addQuadCurve(to: pt(0, h), control: pt(m, h))
            if prst == "leftBrace" { return Geo(path: mirrorX(p, w), evenOdd: false) }
        case "bracketPair":
            let r = ss * a("adj", 16667)
            p.move(to: pt(r, 0)); p.addQuadCurve(to: pt(0, r), control: .zero); p.addLine(to: pt(0, h - r)); p.addQuadCurve(to: pt(r, h), control: pt(0, h))
            p.move(to: pt(w - r, 0)); p.addQuadCurve(to: pt(w, r), control: pt(w, 0)); p.addLine(to: pt(w, h - r)); p.addQuadCurve(to: pt(w - r, h), control: pt(w, h))
        case "bracePair":
            let r = ss * a("adj", 8333), ym = h / 2
            p.move(to: pt(2 * r, 0)); p.addQuadCurve(to: pt(r, r), control: pt(r, 0)); p.addLine(to: pt(r, ym - r)); p.addQuadCurve(to: pt(0, ym), control: pt(r, ym))
            p.addQuadCurve(to: pt(r, ym + r), control: pt(r, ym)); p.addLine(to: pt(r, h - r)); p.addQuadCurve(to: pt(2 * r, h), control: pt(r, h))
            p.move(to: pt(w - 2 * r, 0)); p.addQuadCurve(to: pt(w - r, r), control: pt(w - r, 0)); p.addLine(to: pt(w - r, ym - r)); p.addQuadCurve(to: pt(w, ym), control: pt(w - r, ym))
            p.addQuadCurve(to: pt(w - r, ym + r), control: pt(w - r, ym)); p.addLine(to: pt(w - r, h - r)); p.addQuadCurve(to: pt(w - 2 * r, h), control: pt(w - r, h))
        default: p.addRect(full)
        }
        return Geo(path: p, evenOdd: evenOdd)
    }

    private static func mirrorX(_ p: CGPath, _ w: CGFloat) -> CGPath {
        var t = CGAffineTransform(a: -1, b: 0, c: 0, d: 1, tx: w, ty: 0)
        return p.copy(using: &t) ?? p
    }

    private static func polygon(_ p: CGMutablePath, _ n: Int, _ w: CGFloat, _ h: CGFloat) {
        for i in 0..<n {
            let a = -CGFloat.pi / 2 + CGFloat(i) * 2 * .pi / CGFloat(n)
            let q = pt(w / 2 + w / 2 * cos(a), h / 2 + h / 2 * sin(a))
            if i == 0 { p.move(to: q) } else { p.addLine(to: q) }
        }
        p.closeSubpath()
    }

    private static func star(_ p: CGMutablePath, _ n: Int, _ w: CGFloat, _ h: CGFloat, _ inner: CGFloat) {
        for i in 0..<(n * 2) {
            let r: CGFloat = i % 2 == 0 ? 1 : inner
            let a = -CGFloat.pi / 2 + CGFloat(i) * .pi / CGFloat(n)
            let q = pt(w / 2 + w / 2 * r * cos(a), h / 2 + h / 2 * r * sin(a))
            if i == 0 { p.move(to: q) } else { p.addLine(to: q) }
        }
        p.closeSubpath()
    }

    static func customPath(_ cust: XEl, _ w: CGFloat, _ h: CGFloat) -> CGPath? {
        guard let paths = cust.kid("pathLst")?.kidsNamed("path") else { return nil }
        let out = CGMutablePath()
        for pe in paths {
            let pw = pe.num("w") ?? 0, phh = pe.num("h") ?? 0
            let sx = pw > 0 ? w / pw : 1 / PptxConverter.EMU
            let sy = phh > 0 ? h / phh : 1 / PptxConverter.EMU
            var cx: CGFloat = 0, cy: CGFloat = 0
            func ptOf(_ e: XEl) -> CGPoint { pt((e.num("x") ?? 0) * sx, (e.num("y") ?? 0) * sy) }
            for cmd in pe.kids {
                let pts = cmd.kidsNamed("pt").map { ptOf($0) }
                switch cmd.name {
                case "moveTo": if let q = pts.first { out.move(to: q); cx = q.x; cy = q.y }
                case "lnTo":
                    if let q = pts.first {
                        if out.isEmpty { out.move(to: pt(cx, cy)) }
                        out.addLine(to: q); cx = q.x; cy = q.y
                    }
                case "cubicBezTo":
                    if pts.count == 3 {
                        if out.isEmpty { out.move(to: pt(cx, cy)) }
                        out.addCurve(to: pts[2], control1: pts[0], control2: pts[1]); cx = pts[2].x; cy = pts[2].y
                    }
                case "quadBezTo":
                    if pts.count == 2 {
                        if out.isEmpty { out.move(to: pt(cx, cy)) }
                        out.addQuadCurve(to: pts[1], control: pts[0]); cx = pts[1].x; cy = pts[1].y
                    }
                case "arcTo":
                    let wr = (cmd.num("wR") ?? 0) * sx, hr = (cmd.num("hR") ?? 0) * sy
                    let st = (cmd.num("stAng") ?? 0) / 60000, sw = (cmd.num("swAng") ?? 0) / 60000
                    let rad = st * .pi / 180
                    let ocx = cx - wr * cos(rad), ocy = cy - hr * sin(rad)
                    if out.isEmpty { out.move(to: pt(cx, cy)) }
                    addArc(out, CGRect(x: ocx - wr, y: ocy - hr, width: 2 * wr, height: 2 * hr), st, sw)
                    let er = (st + sw) * .pi / 180
                    cx = ocx + wr * cos(er); cy = ocy + hr * sin(er)
                case "close": if !out.isEmpty { out.closeSubpath() }
                default: break
                }
            }
        }
        return out
    }
}
