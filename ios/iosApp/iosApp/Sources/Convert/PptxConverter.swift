import Foundation
import UIKit
import CoreGraphics
import ImageIO

/// محوّل باوربوينت (PPTX) إلى PDF مكتوب بالكامل داخل التطبيق، بلا مكتبة خارجية (نقل لمحوّل أندرويد):
/// يقرأ الملف (ZIP + XML)، ويرسم كل شريحة (الخلفية، الأشكال، النصوص، الصور، الجداول، المجموعات،
/// SmartArt، المخططات البيانية) ثم يكتب الصفحات PDF.
///
/// الوحدات: كل الإحداثيات بالنقطة (1/72 بوصة)، وملف PPTX يستعمل EMU (12700 لكل نقطة).
/// غير مدعوم: صور EMF/WMF، الصوت والفيديو، والحركات.
enum PptxConverter {
    static let EMU: CGFloat = 12700

    static func isConvertible(_ url: URL) -> Bool {
        ["pptx", "ppsx", "pptm", "potx"].contains(url.pathExtension.lowercased())
    }

    enum Failure: Error { case notPresentation, noSlides }

    /// يحوّل الملف كاملًا إلى PDF. يعيد عدد الصفحات المكتوبة.
    @discardableResult
    static func convert(_ input: URL, to output: URL, progress: ((Int, Int) -> Void)? = nil) throws -> Int {
        OfficeFonts.register()
        let deck = try PptxDeck(input)
        let r = PptxRenderer(deck)
        let bounds = CGRect(x: 0, y: 0, width: max(1, deck.width.rounded()), height: max(1, deck.height.rounded()))
        let fmt = UIGraphicsPDFRendererFormat()
        fmt.documentInfo = [kCGPDFContextCreator as String: "Special notebook"]
        var n = 0
        try UIGraphicsPDFRenderer(bounds: bounds, format: fmt).writePDF(to: output) { pdf in
            for i in 0..<deck.slides.count {
                progress?(i, deck.slides.count)
                if r.isHidden(i) { continue }
                pdf.beginPage()
                autoreleasepool { r.renderSlide(i, pdf.cgContext) }
                n += 1
                // الصور الكبيرة تُحرّر بين الشرائح
                deck.imgCache.removeAll()
            }
        }
        if n == 0 { try? FileManager.default.removeItem(at: output); throw Failure.noSlides }
        return n
    }

    /// صورة لشريحة واحدة (للمعاينة والاختبار). scale = بكسل لكل نقطة.
    static func renderImage(_ input: URL, index: Int, scale: CGFloat) throws -> UIImage {
        OfficeFonts.register()
        let deck = try PptxDeck(input)
        let r = PptxRenderer(deck)
        let fmt = UIGraphicsImageRendererFormat()
        fmt.scale = scale
        return UIGraphicsImageRenderer(size: CGSize(width: deck.width, height: deck.height), format: fmt).image { c in
            r.renderSlide(index, c.cgContext)
        }
    }
}

/// الخطوط المضمّنة بنفس مقاسات خطوط Office (Carlito وCaladea وLiberation).
enum OfficeFonts {
    private static var done = false
    private static let lock = NSLock()

    static func register() {
        lock.lock()
        defer { lock.unlock() }
        guard !done else { return }
        done = true
        guard let dir = Bundle.main.url(forResource: "office", withExtension: nil),
              let files = try? FileManager.default.contentsOfDirectory(at: dir, includingPropertiesForKeys: nil) else { return }
        for f in files where f.pathExtension.lowercased() == "ttf" {
            CTFontManagerRegisterFontsForURL(f as CFURL, .process, nil)
        }
    }
}

// ---------------------------------------------------------------- العرض المفتوح

final class PptxDeck {
    struct Rel { let type: String; let target: String }

    let zip: Zip.Reader
    private var index: [String: Zip.Entry] = [:]
    let width: CGFloat
    let height: CGFloat
    let slides: [String]
    /// رقم أول شريحة كما في إعدادات العرض.
    let firstNumber: Int
    let defaultText: XEl?
    let tableStyles: XEl?
    var xmlCache: [String: XEl?] = [:]
    var relCache: [String: [String: Rel]] = [:]
    var imgCache: [String: CGImage?] = [:]

    init(_ url: URL) throws {
        let z = try Zip.Reader.open(url, tolerant: true)
        var idx: [String: Zip.Entry] = [:]
        for e in z.entries { idx[e.name] = e }
        guard let pres = PptxDeck.readXml(z, idx, "ppt/presentation.xml") else { throw PptxConverter.Failure.notPresentation }
        let sz = pres.kid("sldSz")
        let rels = PptxDeck.readRels(z, idx, "ppt/presentation.xml")
        let list: [String] = (pres.kid("sldIdLst")?.kids ?? []).compactMap { $0.rid("id").flatMap { rels[$0]?.target } }.filter { idx[$0] != nil }
        let tsPath = rels.values.first { $0.type.hasSuffix("/tableStyles") }?.target
        zip = z
        index = idx
        width = (sz?.num("cx") ?? 9_144_000) / PptxConverter.EMU
        height = (sz?.num("cy") ?? 6_858_000) / PptxConverter.EMU
        slides = list
        tableStyles = tsPath.flatMap { PptxDeck.readXml(z, idx, $0) }
        defaultText = pres.kid("defaultTextStyle")
        firstNumber = Int(pres.num("firstSlideNum") ?? 1)
    }

    func bytes(_ path: String) -> Data? {
        guard let e = index[path] else { return nil }
        return zip.data(e)
    }

    func xml(_ path: String) -> XEl? {
        if let c = xmlCache[path] { return c }
        let x = PptxDeck.readXml(zip, index, path)
        xmlCache[path] = x
        return x
    }

    func rels(_ path: String) -> [String: Rel] {
        if let c = relCache[path] { return c }
        let r = PptxDeck.readRels(zip, index, path)
        relCache[path] = r
        return r
    }

    static func readXml(_ zip: Zip.Reader, _ index: [String: Zip.Entry], _ path: String) -> XEl? {
        guard let e = index[path], let d = zip.data(e) else { return nil }
        return XParser.parse(d)
    }

    static func readRels(_ zip: Zip.Reader, _ index: [String: Zip.Entry], _ path: String) -> [String: Rel] {
        let dir = path.contains("/") ? String(path[..<path.lastIndex(of: "/")!]) : ""
        let name = path.split(separator: "/").last.map(String.init) ?? path
        let relPath = (dir.isEmpty ? "" : dir + "/") + "_rels/" + name + ".rels"
        guard let root = readXml(zip, index, relPath) else { return [:] }
        var out: [String: Rel] = [:]
        for r in root.kids {
            if r.attr("TargetMode") == "External" { continue }
            guard let id = r.attr("Id"), let t = r.attr("Target") else { continue }
            out[id] = Rel(type: r.attr("Type") ?? "", target: resolve(dir, t))
        }
        return out
    }

    static func resolve(_ dir: String, _ target: String) -> String {
        if target.hasPrefix("/") { return String(target.dropFirst()) }
        var parts: [String] = dir.isEmpty ? [] : dir.split(separator: "/").map(String.init)
        for s in target.split(separator: "/", omittingEmptySubsequences: false).map(String.init) {
            switch s {
            case "..": if !parts.isEmpty { parts.removeLast() }
            case ".", "": break
            default: parts.append(s)
            }
        }
        return parts.joined(separator: "/")
    }
}

// ---------------------------------------------------------------- الرسم

final class PptxRenderer {
    let deck: PptxDeck
    let EMU = PptxConverter.EMU

    init(_ deck: PptxDeck) { self.deck = deck }

    final class Part {
        let path: String
        let root: XEl
        let rels: [String: PptxDeck.Rel]
        init(_ path: String, _ root: XEl, _ rels: [String: PptxDeck.Rel]) { self.path = path; self.root = root; self.rels = rels }
        func relOfType(_ suffix: String) -> String? { rels.values.first { $0.type.hasSuffix("/" + suffix) }?.target }
        func spTree() -> XEl? { root.kid("cSld")?.kid("spTree") }
    }

    func part(_ path: String) -> Part? {
        guard let root = deck.xml(path) else { return nil }
        return Part(path, root, deck.rels(path))
    }

    struct Ctx {
        let slide: Part
        let layout: Part?
        let master: Part?
        let theme: XEl?
        let clrMap: [String: String]
        let g: CGContext
        /// الجزء الذي تُقرأ منه العلاقات (الصور) للشكل الحالي.
        var owner: Part
        /// رقم الشريحة الظاهر (حقل slidenum).
        var number = 1

        func on(_ p: Part) -> Ctx { var c = self; c.owner = p; return c }
        var scheme: XEl? { theme?.kid("themeElements")?.kid("clrScheme") }
        var fmt: XEl? { theme?.kid("themeElements")?.kid("fmtScheme") }
        var fonts: XEl? { theme?.kid("themeElements")?.kid("fontScheme") }
    }

    func isHidden(_ i: Int) -> Bool { part(deck.slides[i])?.root.attr("show") == "0" }

    /// يرسم الشريحة على سياق وحدته النقطة (y للأسفل).
    func renderSlide(_ i: Int, _ g: CGContext) {
        guard i < deck.slides.count, let slide = part(deck.slides[i]) else { return }
        let layout = slide.relOfType("slideLayout").flatMap { part($0) }
        let master = layout?.relOfType("slideMaster").flatMap { part($0) }
        let theme = master?.relOfType("theme").flatMap { part($0) }?.root
        var clrMap: [String: String] = [:]
        master?.root.kid("clrMap")?.attrMap.forEach { clrMap[$0.key] = $0.value }
        slide.root.kid("clrMapOvr")?.kid("overrideClrMapping")?.attrMap.forEach { clrMap[$0.key] = $0.value }
        let ctx = Ctx(slide: slide, layout: layout, master: master, theme: theme, clrMap: clrMap, g: g, owner: slide, number: deck.firstNumber + i)

        g.saveGState()
        let full = CGRect(x: 0, y: 0, width: deck.width, height: deck.height)
        g.clip(to: full)
        g.setFillColor(OColor.cg(OColor.white))
        g.fill(full)
        drawBackground(ctx)
        // أشكال القالب الرئيسي ثم التخطيط ثم الشريحة (الحاويات النائبة في القوالب لا تُرسم)
        let showMaster = slide.root.attr("showMasterSp") != "0" && layout?.root.attr("showMasterSp") != "0"
        if let m = master, showMaster { drawTree(ctx.on(m), m.spTree(), templateLayer: true) }
        if let l = layout, slide.root.attr("showMasterSp") != "0" { drawTree(ctx.on(l), l.spTree(), templateLayer: true) }
        drawTree(ctx, slide.spTree(), templateLayer: false)
        g.restoreGState()
    }

    // ------------------------------------------------------------ الألوان

    private let colorTags: Set<String> = ["srgbClr", "schemeClr", "sysClr", "prstClr", "scrgbClr", "hslClr"]

    /// اللون من عنصر حاوٍ (solidFill…) أو من عنصر اللون نفسه.
    func color(_ ctx: Ctx, _ el: XEl?, _ ph: ARGB? = nil) -> ARGB? {
        guard let el = el else { return nil }
        guard let c = colorTags.contains(el.name) ? el : el.kids.first(where: { colorTags.contains($0.name) }) else { return nil }
        var argb: ARGB
        switch c.name {
        case "srgbClr":
            guard let v = OColor.parseHex(c.attr("val")) else { return nil }
            argb = v
        case "sysClr": argb = OColor.parseHex(c.attr("lastClr")) ?? (c.attr("val") == "window" ? OColor.white : OColor.black)
        case "schemeClr":
            guard let v = c.attr("val") else { return nil }
            if v == "phClr" { argb = ph ?? OColor.black } else {
                guard let s = schemeColor(ctx, v) else { return nil }
                argb = s
            }
        case "prstClr": argb = OColor.preset(c.attr("val"))
        case "scrgbClr":
            func p(_ n: String) -> Int { Int(((c.num(n) ?? 0) / 100_000 * 255).rounded()) }
            argb = OColor.rgb(p("r"), p("g"), p("b"))
        case "hslClr":
            argb = OColor.hslToRgb([(c.num("hue") ?? 0) / 60000, (c.num("sat") ?? 0) / 100_000, (c.num("lum") ?? 0) / 100_000])
        default: return nil
        }
        // التعديلات: الشفافية، الإضاءة، التفتيح والتغميق
        for m in c.kids {
            let v = (m.num("val") ?? 0) / 100_000
            switch m.name {
            case "alpha": argb = OColor.withAlpha(argb, Int((v * 255).rounded()))
            case "lumMod": argb = OColor.modHsl(argb) { $0[2] = max(0, min(1, $0[2] * v)) }
            case "lumOff": argb = OColor.modHsl(argb) { $0[2] = max(0, min(1, $0[2] + v)) }
            case "satMod": argb = OColor.modHsl(argb) { $0[1] = max(0, min(1, $0[1] * v)) }
            // tint وshade يُحسبان في الفضاء الخطي كما يفعل باوربوينت
            case "tint": argb = OColor.mapRgb(argb) { OColor.toSrgb(1 - (1 - OColor.toLinear($0)) * v) }
            case "shade": argb = OColor.mapRgb(argb) { OColor.toSrgb(OColor.toLinear($0) * v) }
            default: break
            }
        }
        return argb
    }

    func schemeColor(_ ctx: Ctx, _ v0: String) -> ARGB? {
        let defaults = ["bg1": "lt1", "tx1": "dk1", "bg2": "lt2", "tx2": "dk2"]
        let v = defaults[v0] != nil ? (ctx.clrMap[v0] ?? defaults[v0]!) : v0
        guard let node = ctx.scheme?.kid(v) else {
            return v == "dk1" ? OColor.black : v == "lt1" ? OColor.white : nil
        }
        guard let c = node.kids.first else { return nil }
        switch c.name {
        case "srgbClr": return OColor.parseHex(c.attr("val"))
        case "sysClr": return OColor.parseHex(c.attr("lastClr")) ?? (c.attr("val") == "window" ? OColor.white : OColor.black)
        default: return nil
        }
    }

    // ------------------------------------------------------------ التعبئة والخط

    enum Fill {
        case solid(ARGB)
        case grad([(CGFloat, ARGB)], CGFloat, Bool)
        case image(CGImage, CGRect?, XEl?)
    }

    func fillFrom(_ ctx: Ctx, _ el: XEl, _ ph: ARGB?) -> Fill? {
        switch el.name {
        case "solidFill": return color(ctx, el, ph).map { .solid($0) }
        case "gradFill":
            let stops = (el.kid("gsLst")?.kids ?? []).compactMap { gs -> (CGFloat, ARGB)? in
                guard let c = color(ctx, gs, ph) else { return nil }
                return ((gs.num("pos") ?? 0) / 100_000, c)
            }.sorted { $0.0 < $1.0 }
            if stops.isEmpty { return nil }
            if stops.count == 1 { return .solid(stops[0].1) }
            return .grad(stops, (el.kid("lin")?.num("ang") ?? 5_400_000) / 60000, el.kid("path") != nil)
        case "pattFill": return color(ctx, el.kid("fgClr"), ph).map { .solid($0) }
        case "blipFill": return blipImage(ctx, el).map { .image($0, srcRect(el), el.kid("tile")) }
        default: return nil
        }
    }

    private let fillTags: Set<String> = ["noFill", "solidFill", "gradFill", "blipFill", "pattFill", "grpFill"]

    /// nil = لا تعبئة.
    func shapeFill(_ ctx: Ctx, _ spPr: XEl?, _ style: XEl?, _ inherited: XEl?) -> Fill? {
        let own = [spPr, inherited].compactMap { $0 }.lazy.compactMap { pr in pr.kids.first { self.fillTags.contains($0.name) } }.first
        if let own = own { return own.name == "noFill" || own.name == "grpFill" ? nil : fillFrom(ctx, own, nil) }
        guard let ref = style?.kid("fillRef") else { return nil }
        let idx = Int(ref.num("idx") ?? 0)
        let ph = color(ctx, ref)
        if idx <= 0 { return nil }
        let list = idx >= 1000 ? ctx.fmt?.kid("bgFillStyleLst") : ctx.fmt?.kid("fillStyleLst")
        let k = (idx >= 1000 ? idx - 1000 : idx) - 1
        if let items = list?.kids, k >= 0, k < items.count, let f = fillFrom(ctx, items[k], ph) { return f }
        return ph.map { .solid($0) }
    }

    struct Stroke {
        let color: ARGB
        let width: CGFloat
        let dash: [CGFloat]?
        let headEnd: String?
        let tailEnd: String?
        var grad: Fill? = nil
    }

    func shapeLine(_ ctx: Ctx, _ spPr: XEl?, _ style: XEl?, _ inherited: XEl?) -> Stroke? {
        let ln = spPr?.kid("ln") ?? inherited?.kid("ln")
        let ref = style?.kid("lnRef")
        let refIdx = Int(ref?.num("idx") ?? 0)
        let refColor = ref.flatMap { color(ctx, $0) }
        let themeList = ctx.fmt?.kid("lnStyleLst")?.kids ?? []
        let themeLn = refIdx > 0 && refIdx - 1 < themeList.count ? themeList[refIdx - 1] : nil
        if ln?.kid("noFill") != nil { return nil }
        var gradFirst: ARGB? = nil
        if let gf = ln?.kid("gradFill"), case .grad(let st, _, _)? = fillFrom(ctx, gf, nil) { gradFirst = st.first?.1 }
        guard let col = ln?.kid("solidFill").flatMap({ color(ctx, $0) }) ?? gradFirst
            ?? themeLn?.kid("solidFill").flatMap({ color(ctx, $0, refColor) }) ?? refColor else { return nil }
        let w = (ln?.num("w") ?? themeLn?.num("w") ?? 9525) / EMU
        let dash: [CGFloat]?
        switch ln?.kid("prstDash")?.attr("val") {
        case "dash", "lgDash", "sysDash": dash = [w * 4, w * 3]
        case "dot", "sysDot": dash = [w, w * 2]
        case "dashDot", "lgDashDot": dash = [w * 4, w * 2, w, w * 2]
        default: dash = nil
        }
        var grad: Fill? = nil
        if let gf = ln?.kid("gradFill"), let f = fillFrom(ctx, gf, nil), case .grad = f { grad = f }
        return Stroke(color: col, width: max(w, 0.25), dash: dash, headEnd: ln?.kid("headEnd")?.attr("type"),
                      tailEnd: ln?.kid("tailEnd")?.attr("type"), grad: grad)
    }

    func outerShadow(_ ctx: Ctx, _ spPr: XEl?, _ style: XEl?) -> XEl? {
        if let e = spPr?.kid("effectLst") { return e.kid("outerShdw") }
        guard let idx = style?.kid("effectRef")?.num("idx").map({ Int($0) }), idx > 0 else { return nil }
        let list = ctx.fmt?.kid("effectStyleLst")?.kids ?? []
        return idx - 1 < list.count ? list[idx - 1].kid("effectLst")?.kid("outerShdw") : nil
    }

    func drawShadow(_ ctx: Ctx, _ sh: XEl, _ path: CGPath, evenOdd: Bool) {
        guard let col = color(ctx, sh) else { return }
        let blur = (sh.num("blurRad") ?? 0) / EMU
        let dist = (sh.num("dist") ?? 0) / EMU
        let dir = (sh.num("dir") ?? 0) / 60000 * .pi / 180
        let g = ctx.g
        g.saveGState()
        g.translateBy(x: cos(dir) * dist, y: sin(dir) * dist)
        // الظل نفسه بلون الظل، وحوله هالة ضبابية بنفس اللون (إزاحة الظل في CG تختلف بين السياقات)
        if blur > 0.5 { g.setShadow(offset: .zero, blur: blur, color: OColor.cg(col)) }
        g.addPath(path)
        g.setFillColor(OColor.cg(col))
        g.fillPath(using: evenOdd ? .evenOdd : .winding)
        g.restoreGState()
    }

    func gradient(_ stops: [(CGFloat, ARGB)]) -> CGGradient? {
        CGGradient(colorsSpace: CGColorSpace(name: CGColorSpace.sRGB), colors: stops.map { OColor.cg($0.1) } as CFArray,
                   locations: stops.map { $0.0 })
    }

    func drawGradient(_ g: CGContext, _ f: Fill, _ b: CGRect) {
        guard case .grad(let stops, let angle, let radial) = f, let gr = gradient(stops) else { return }
        if radial {
            let c = CGPoint(x: b.midX, y: b.midY)
            g.drawRadialGradient(gr, startCenter: c, startRadius: 0, endCenter: c, endRadius: max(1, max(b.width, b.height) / 1.6),
                                 options: [.drawsBeforeStartLocation, .drawsAfterEndLocation])
            return
        }
        let a = angle * .pi / 180
        let half = max(0.5, (abs(b.width * cos(a)) + abs(b.height * sin(a))) / 2)
        g.drawLinearGradient(gr, start: CGPoint(x: b.midX - cos(a) * half, y: b.midY - sin(a) * half),
                             end: CGPoint(x: b.midX + cos(a) * half, y: b.midY + sin(a) * half),
                             options: [.drawsBeforeStartLocation, .drawsAfterEndLocation])
    }

    func paintFill(_ ctx: Ctx, _ f: Fill, _ path: CGPath, _ bounds: CGRect, evenOdd: Bool = false) {
        let g = ctx.g
        switch f {
        case .solid(let c):
            g.addPath(path)
            g.setFillColor(OColor.cg(c))
            g.fillPath(using: evenOdd ? .evenOdd : .winding)
        case .grad:
            g.saveGState()
            g.addPath(path)
            g.clip(using: evenOdd ? .evenOdd : .winding)
            drawGradient(g, f, bounds)
            g.restoreGState()
        case .image(let img, let crop, let tile):
            g.saveGState()
            g.addPath(path)
            g.clip(using: evenOdd ? .evenOdd : .winding)
            if let t = tile {
                // تبليط: حجم الصورة الطبيعي (96 نقطة في البوصة) × sx/sy مع إزاحة tx/ty
                let sx = (t.num("sx") ?? 100_000) / 100_000 * 0.75
                let sy = (t.num("sy") ?? 100_000) / 100_000 * 0.75
                let tw = max(2, CGFloat(img.width) * sx), th = max(2, CGFloat(img.height) * sy)
                let ox = bounds.minX + (t.num("tx") ?? 0) / EMU, oy = bounds.minY + (t.num("ty") ?? 0) / EMU
                let pb = path.boundingBoxOfPath
                var y = oy - ceil(max(0, oy - pb.minY) / th) * th
                var count = 0
                while y < pb.maxY && count < 4000 {
                    var x = ox - ceil(max(0, ox - pb.minX) / tw) * tw
                    while x < pb.maxX && count < 4000 {
                        drawImage(g, img, nil, CGRect(x: x, y: y, width: tw, height: th))
                        x += tw
                        count += 1
                    }
                    y += th
                }
            } else {
                drawImage(g, img, crop, bounds)
            }
            g.restoreGState()
        }
    }

    func strokePath(_ ctx: Ctx, _ s: Stroke, _ path: CGPath) {
        let g = ctx.g
        g.saveGState()
        g.setLineWidth(s.width)
        g.setLineJoin(.round)
        if let d = s.dash { g.setLineDash(phase: 0, lengths: d) }
        if let gr = s.grad {
            g.addPath(path)
            g.replacePathWithStrokedPath()
            g.clip()
            drawGradient(g, gr, path.boundingBoxOfPath.insetBy(dx: -s.width, dy: -s.width))
        } else {
            g.addPath(path)
            g.setStrokeColor(OColor.cg(s.color))
            g.strokePath()
        }
        g.restoreGState()
    }

    // ------------------------------------------------------------ الصور

    func srcRect(_ blipFill: XEl) -> CGRect? {
        guard let r = blipFill.kid("srcRect") else { return nil }
        func v(_ n: String) -> CGFloat { (r.num(n) ?? 0) / 100_000 }
        // نستعمل الحقول كما هي: l وt وr وb (r وb من الحافة البعيدة)
        return CGRect(x: v("l"), y: v("t"), width: v("r"), height: v("b"))
    }

    func blipImage(_ ctx: Ctx, _ blipFill: XEl) -> CGImage? {
        guard let blip = blipFill.kid("blip"), let id = blip.rid("embed"), let path = ctx.owner.rels[id]?.target,
              let src = image(path) else { return nil }
        // clrChange: لون معيّن (غالبًا الأبيض) يصير شفافًا
        guard let cc = blip.kid("clrChange"), let from = color(ctx, cc.kid("clrFrom")), let to = color(ctx, cc.kid("clrTo")) else { return src }
        let key = path + "#clr" + String(from, radix: 16) + ">" + String(to, radix: 16)
        if let c = deck.imgCache[key] { return c }
        let out = replaceColor(src, from, to) ?? src
        deck.imgCache[key] = out
        return out
    }

    /// يستبدل اللون (بتسامح بسيط لضغط JPEG) بلون آخر قد يكون شفافًا.
    private func replaceColor(_ src: CGImage, _ from: ARGB, _ to: ARGB) -> CGImage? {
        let w = src.width, h = src.height
        guard w > 0, h > 0, w * h <= 16_000_000,
              let c = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4,
                                space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue),
              let data = c.data else { return nil }
        c.draw(src, in: CGRect(x: 0, y: 0, width: w, height: h))
        let px = data.bindMemory(to: UInt8.self, capacity: w * h * 4)
        let fr = OColor.r(from), fg = OColor.g(from), fb = OColor.b(from)
        let ta = UInt8(OColor.a(to))
        let k = CGFloat(ta) / 255
        let tr = UInt8(CGFloat(OColor.r(to)) * k), tg = UInt8(CGFloat(OColor.g(to)) * k), tb = UInt8(CGFloat(OColor.b(to)) * k)
        let tol = 18
        for i in 0..<(w * h) {
            let o = i * 4
            let a = Int(px[o + 3])
            if a == 0 { continue }
            // القيم مضروبة في الشفافية: نعيدها قبل المقارنة
            let r = Int(px[o]) * 255 / a, g = Int(px[o + 1]) * 255 / a, b = Int(px[o + 2]) * 255 / a
            if abs(r - fr) <= tol && abs(g - fg) <= tol && abs(b - fb) <= tol {
                px[o] = tr; px[o + 1] = tg; px[o + 2] = tb; px[o + 3] = ta
            }
        }
        return c.makeImage()
    }

    func image(_ path: String) -> CGImage? {
        if let c = deck.imgCache[path] { return c }
        var out: CGImage? = nil
        if let d = deck.bytes(path), let src = CGImageSourceCreateWithData(d as CFData, nil) {
            // حد أقصى معقول لحجم الصورة داخل الـ PDF
            let opts: [CFString: Any] = [kCGImageSourceCreateThumbnailFromImageAlways: true,
                                         kCGImageSourceThumbnailMaxPixelSize: 2400,
                                         kCGImageSourceCreateThumbnailWithTransform: true]
            if let props = CGImageSourceCopyPropertiesAtIndex(src, 0, nil) as? [CFString: Any],
               let pw = props[kCGImagePropertyPixelWidth] as? Int, let ph = props[kCGImagePropertyPixelHeight] as? Int, max(pw, ph) <= 2400 {
                out = CGImageSourceCreateImageAtIndex(src, 0, nil)
            } else {
                out = CGImageSourceCreateThumbnailAtIndex(src, 0, opts as CFDictionary)
            }
        }
        deck.imgCache[path] = out
        return out
    }

    /// يرسم الصورة في dst (y للأسفل). crop: كسور القص (l، t، r، b) وقد تكون سالبة (حشو).
    func drawImage(_ g: CGContext, _ img: CGImage, _ crop: CGRect?, _ dst: CGRect) {
        var full = dst
        if let c = crop {
            let l = c.minX, t = c.minY, r = c.width, b = c.height
            let fw = 1 - l - r, fh = 1 - t - b
            guard fw > 0.0001, fh > 0.0001 else { return }
            full = CGRect(x: dst.minX - l / fw * dst.width, y: dst.minY - t / fh * dst.height, width: dst.width / fw, height: dst.height / fh)
        }
        g.saveGState()
        g.clip(to: dst)
        g.interpolationQuality = .high
        // CG يرسم الصورة بالمقلوب في السياق ذي y للأسفل
        g.translateBy(x: full.minX, y: full.maxY)
        g.scaleBy(x: 1, y: -1)
        g.draw(img, in: CGRect(x: 0, y: 0, width: full.width, height: full.height))
        g.restoreGState()
    }

    // ------------------------------------------------------------ الخلفية

    func drawBackground(_ ctx: Ctx) {
        let full = CGRect(x: 0, y: 0, width: deck.width, height: deck.height)
        for p in [ctx.slide, ctx.layout, ctx.master].compactMap({ $0 }) {
            guard let bg = p.root.kid("cSld")?.kid("bg") else { continue }
            let pc = ctx.on(p)
            var fill: Fill? = nil
            if let pr = bg.kid("bgPr") {
                if let k = pr.kids.first(where: { $0.name != "effectLst" && $0.name != "extLst" }), k.name != "noFill" { fill = fillFrom(pc, k, nil) }
            } else if let ref = bg.kid("bgRef") {
                let idx = Int(ref.num("idx") ?? 0)
                let ph = color(pc, ref)
                var item: XEl? = nil
                if idx >= 1001 { let l = pc.fmt?.kid("bgFillStyleLst")?.kids ?? []; if idx - 1001 < l.count { item = l[idx - 1001] } }
                else if idx > 0 { let l = pc.fmt?.kid("fillStyleLst")?.kids ?? []; if idx - 1 < l.count { item = l[idx - 1] } }
                fill = item.flatMap { fillFrom(pc, $0, ph) } ?? ph.map { .solid($0) }
            }
            if let f = fill {
                paintFill(pc, f, CGPath(rect: full, transform: nil), full)
                return
            }
        }
    }

    // ------------------------------------------------------------ الأشجار والأشكال

    func drawTree(_ ctx: Ctx, _ tree: XEl?, templateLayer: Bool) {
        guard let tree = tree else { return }
        for el in expand(tree) {
            switch el.name {
            case "sp":
                if templateLayer && placeholder(el) != nil { continue }
                drawSp(ctx, el)
            case "cxnSp": drawSp(ctx, el)
            case "pic":
                if templateLayer && placeholder(el) != nil { continue }
                drawPic(ctx, el)
            case "grpSp": drawGroup(ctx, el, templateLayer)
            case "graphicFrame": drawGraphicFrame(ctx, el)
            default: break
            }
        }
    }

    /// يفك AlternateContent: نأخذ البديل الاحتياطي إن وُجد.
    func expand(_ tree: XEl) -> [XEl] {
        tree.kids.flatMap { k -> [XEl] in
            if k.name == "AlternateContent" { return (k.kid("Fallback") ?? k.kid("Choice"))?.kids ?? [] }
            return [k]
        }
    }

    struct Ph { let type: String?; let idx: String? }

    func placeholder(_ el: XEl) -> Ph? {
        guard let nv = el.kids.first(where: { $0.name.hasPrefix("nv") }), let ph = nv.kid("nvPr")?.kid("ph") else { return nil }
        return Ph(type: ph.attr("type"), idx: ph.attr("idx"))
    }

    func findPh(_ part: Part?, _ ph: Ph, byTypeOnly: Bool) -> XEl? {
        guard let tree = part?.spTree() else { return nil }
        let all = expand(tree).filter { $0.name == "sp" || $0.name == "pic" }
        func typeOf(_ e: XEl) -> String { placeholder(e)?.type ?? "body" }
        let want = ph.type ?? "body"
        if !byTypeOnly, let idx = ph.idx, let e = all.first(where: { placeholder($0)?.idx == idx }) { return e }
        func norm(_ t: String) -> String {
            switch t {
            case "ctrTitle": return "title"
            case "subTitle", "obj": return "body"
            default: return t
            }
        }
        return all.first { placeholder($0) != nil && typeOf($0) == want } ?? all.first { placeholder($0) != nil && norm(typeOf($0)) == norm(want) }
    }

    /// الحاويات الموروثة للشكل: [تخطيط، قالب رئيسي].
    func inheritedFor(_ ctx: Ctx, _ el: XEl) -> [XEl] {
        guard let ph = placeholder(el) else { return [] }
        if ctx.owner === ctx.slide { return [findPh(ctx.layout, ph, byTypeOnly: false), findPh(ctx.master, ph, byTypeOnly: true)].compactMap { $0 } }
        if let l = ctx.layout, ctx.owner === l { return [findPh(ctx.master, ph, byTypeOnly: true)].compactMap { $0 } }
        return []
    }

    struct Xf { let x: CGFloat; let y: CGFloat; let w: CGFloat; let h: CGFloat; let rot: CGFloat; let flipH: Bool; let flipV: Bool
        var rect: CGRect { CGRect(x: x, y: y, width: w, height: h) }
    }

    func xfrmOf(_ pr: XEl?) -> Xf? { pr?.kid("xfrm").flatMap { xf($0) } }

    /// تحويل إحداثيات أبناء المجموعة إلى إحداثيات الشريحة: x' = sx·x + tx.
    /// لا نكبّر السياق نفسه، فيبقى سُمك الخطوط وحجم النص كما هو في باوربوينت.
    struct GMap { let sx: CGFloat; let sy: CGFloat; let tx: CGFloat; let ty: CGFloat; var mirrored = false }
    var gmap: GMap? = nil

    func xf(_ x: XEl) -> Xf? {
        guard let off = x.kid("off"), let ext = x.kid("ext") else { return nil }
        var px = (off.num("x") ?? 0) / EMU, py = (off.num("y") ?? 0) / EMU
        var pw = (ext.num("cx") ?? 0) / EMU, phh = (ext.num("cy") ?? 0) / EMU
        if let g = gmap { px = g.sx * px + g.tx; py = g.sy * py + g.ty; pw *= g.sx; phh *= g.sy }
        return Xf(x: px, y: py, w: pw, h: phh, rot: (x.num("rot") ?? 0) / 60000, flipH: x.attr("flipH") == "1", flipV: x.attr("flipV") == "1")
    }

    func rotate(_ g: CGContext, _ xf: Xf) {
        guard xf.rot != 0 else { return }
        g.translateBy(x: xf.x + xf.w / 2, y: xf.y + xf.h / 2)
        g.rotate(by: xf.rot * .pi / 180)
        g.translateBy(x: -(xf.x + xf.w / 2), y: -(xf.y + xf.h / 2))
    }

    func drawSp(_ ctx: Ctx, _ sp: XEl) {
        let spPr = sp.kid("spPr")
        let inh = inheritedFor(ctx, sp)
        guard let xf = xfrmOf(spPr) ?? inh.lazy.compactMap({ self.xfrmOf($0.kid("spPr")) }).first else { return }
        let style = sp.kid("style")
        let g = ctx.g
        g.saveGState()
        rotate(g, xf)
        let geomPr = (spPr?.kid("prstGeom") != nil || spPr?.kid("custGeom") != nil) ? spPr
            : (inh.first { $0.kid("spPr")?.kid("prstGeom") != nil }?.kid("spPr") ?? spPr)
        let bounds = xf.rect
        if let geo = geometry(geomPr, xf.w, xf.h) {
            var m = CGAffineTransform.identity
            if xf.flipH || xf.flipV {
                m = CGAffineTransform(translationX: xf.w / 2, y: xf.h / 2).scaledBy(x: xf.flipH ? -1 : 1, y: xf.flipV ? -1 : 1).translatedBy(x: -xf.w / 2, y: -xf.h / 2)
            }
            m = m.concatenating(CGAffineTransform(translationX: xf.x, y: xf.y))
            let path = geo.path.copy(using: &m) ?? geo.path
            let fill = shapeFill(ctx, spPr, style, inh.first?.kid("spPr"))
            if let f = fill, !isLineOnly(geomPr) {
                if let sh = outerShadow(ctx, spPr, style) { drawShadow(ctx, sh, path, evenOdd: geo.evenOdd) }
                paintFill(ctx, f, path, bounds, evenOdd: geo.evenOdd)
            }
            if let s = shapeLine(ctx, spPr, style, inh.first?.kid("spPr")) {
                strokePath(ctx, s, path)
                arrowHeads(ctx, s, geomPr, xf)
            }
        }
        if let tb = sp.kid("txBody") {
            let box: CGRect
            if let t = sp.kid("txXfrm").flatMap({ self.xf($0) }) { box = t.rect }
            else { box = textRect(geomPr, xf.w, xf.h).offsetBy(dx: xf.x, dy: xf.y) }
            // المجموعة المعكوسة تعكس أشكالها لا كلامها
            let back = gmap?.mirrored ?? false
            if back {
                g.saveGState()
                g.translateBy(x: box.midX, y: 0)
                g.scaleBy(x: -1, y: 1)
                g.translateBy(x: -box.midX, y: 0)
            }
            drawText(ctx, tb, box, sp, inh, style)
            if back { g.restoreGState() }
        }
        g.restoreGState()
    }

    func isLineOnly(_ pr: XEl?) -> Bool {
        guard let p = pr?.kid("prstGeom")?.attr("prst") else { return false }
        return p == "line" || p.contains("Connector") || PptxShapes.isOpenPreset(p)
    }

    func arrowHeads(_ ctx: Ctx, _ s: Stroke, _ pr: XEl?, _ xf: Xf) {
        guard isLineOnly(pr) else { return }
        let sx = xf.flipH ? xf.x + xf.w : xf.x
        let sy = xf.flipV ? xf.y + xf.h : xf.y
        let ex = xf.flipH ? xf.x : xf.x + xf.w
        let ey = xf.flipV ? xf.y : xf.y + xf.h
        func head(_ tx: CGFloat, _ ty: CGFloat, _ fx: CGFloat, _ fy: CGFloat) {
            let a = atan2(ty - fy, tx - fx)
            let l = max(s.width * 4, 5)
            let p = CGMutablePath()
            p.move(to: CGPoint(x: tx, y: ty))
            p.addLine(to: CGPoint(x: tx - l * cos(a - 0.45), y: ty - l * sin(a - 0.45)))
            p.addLine(to: CGPoint(x: tx - l * cos(a + 0.45), y: ty - l * sin(a + 0.45)))
            p.closeSubpath()
            ctx.g.addPath(p)
            ctx.g.setFillColor(OColor.cg(s.color))
            ctx.g.fillPath()
        }
        if let t = s.tailEnd, t != "none" { head(ex, ey, sx, sy) }
        if let h = s.headEnd, h != "none" { head(sx, sy, ex, ey) }
    }

    func drawPic(_ ctx: Ctx, _ pic: XEl) {
        let spPr = pic.kid("spPr")
        let inh = inheritedFor(ctx, pic)
        guard let xf = xfrmOf(spPr) ?? inh.lazy.compactMap({ self.xfrmOf($0.kid("spPr")) }).first, let bf = pic.kid("blipFill") else { return }
        let img = blipImage(ctx, bf)
        let g = ctx.g
        g.saveGState()
        rotate(g, xf)
        let bounds = xf.rect
        var path: CGPath? = nil
        if let geo = geometry(spPr, xf.w, xf.h) {
            var m = CGAffineTransform(translationX: xf.x, y: xf.y)
            path = geo.path.copy(using: &m)
        }
        if let img = img {
            g.saveGState()
            if let p = path { g.addPath(p); g.clip() }
            if xf.flipH || xf.flipV {
                g.translateBy(x: bounds.midX, y: bounds.midY)
                g.scaleBy(x: xf.flipH ? -1 : 1, y: xf.flipV ? -1 : 1)
                g.translateBy(x: -bounds.midX, y: -bounds.midY)
            }
            drawImage(g, img, srcRect(bf), bounds)
            g.restoreGState()
        }
        if let p = path, let s = shapeLine(ctx, spPr, pic.kid("style"), nil) { strokePath(ctx, s, p) }
        g.restoreGState()
    }

    func drawGroup(_ ctx: Ctx, _ grp: XEl, _ templateLayer: Bool) {
        let x = grp.kid("grpSpPr")?.kid("xfrm")
        let g = ctx.g
        let parent = gmap
        g.saveGState()
        if let x = x, let gx = xf(x) {
            let chOff = x.kid("chOff"), chExt = x.kid("chExt")
            let cx = (chOff?.num("x") ?? 0) / EMU, cy = (chOff?.num("y") ?? 0) / EMU
            let cw = (chExt?.num("cx") ?? 0) / EMU, chh = (chExt?.num("cy") ?? 0) / EMU
            let c = CGPoint(x: gx.x + gx.w / 2, y: gx.y + gx.h / 2)
            if gx.rot != 0 || gx.flipH || gx.flipV {
                g.translateBy(x: c.x, y: c.y)
                if gx.rot != 0 { g.rotate(by: gx.rot * .pi / 180) }
                if gx.flipH || gx.flipV { g.scaleBy(x: gx.flipH ? -1 : 1, y: gx.flipV ? -1 : 1) }
                g.translateBy(x: -c.x, y: -c.y)
            }
            let sx = cw > 0 ? gx.w / cw : 1
            let sy = chh > 0 ? gx.h / chh : 1
            gmap = GMap(sx: sx, sy: sy, tx: gx.x - cx * sx, ty: gx.y - cy * sy,
                        mirrored: (gx.flipH != gx.flipV) != (parent?.mirrored ?? false))
        }
        drawTree(ctx, grp, templateLayer: templateLayer)
        gmap = parent
        g.restoreGState()
    }

    // ------------------------------------------------------------ الإطارات: جداول وSmartArt ومخططات

    func drawGraphicFrame(_ ctx: Ctx, _ gf: XEl) {
        guard let x = gf.kid("xfrm").flatMap({ xf($0) }), let data = gf.kid("graphic")?.kid("graphicData") else { return }
        if let tbl = data.kid("tbl") { drawTable(ctx, tbl, x.x, x.y, x.w); return }
        // SmartArt: رسمة جاهزة يحفظها باوربوينت بجانب البيانات
        if let ids = data.kid("relIds") {
            guard let dm = ids.rid("dm").flatMap({ ctx.owner.rels[$0]?.target }), let dmRoot = part(dm)?.root else { return }
            let ext2 = (dmRoot.kid("extLst")?.kids ?? []).flatMap { $0.kids }.first { $0.name == "dataModelExt" }
            guard let drawingPath = ext2?.attr("relId").flatMap({ ctx.owner.rels[$0]?.target })
                    ?? ctx.owner.rels.values.first(where: { $0.type.hasSuffix("/diagramDrawing") })?.target,
                  let drawing = part(drawingPath), let tree = drawing.root.kid("spTree") else { return }
            let parent = gmap
            gmap = GMap(sx: parent?.sx ?? 1, sy: parent?.sy ?? 1, tx: x.x, ty: x.y, mirrored: parent?.mirrored ?? false)
            drawTree(ctx.on(drawing), tree, templateLayer: false)
            gmap = parent
            return
        }
        // كائن OLE مضمّن: نرسم صورة المعاينة المحفوظة معه
        if let ole = data.descendants("oleObj").last {
            if let img = ole.kid("pic")?.kid("blipFill").flatMap({ blipImage(ctx, $0) }) ?? oleVmlPreview(ctx, ole) {
                drawImage(ctx.g, img, nil, x.rect)
            }
            return
        }
        // المخططات البيانية: نرسمها من القيم المخزّنة داخل الملف
        if data.attr("uri")?.contains("chart") == true {
            let path = data.kid("chart")?.rid("id").flatMap { ctx.owner.rels[$0]?.target }
            var ok = false
            if let p = path, let chart = part(p) { ok = drawChart(ctx.on(chart), chart.root, x.rect) }
            if !ok {
                ctx.g.setStrokeColor(OColor.cg(0x33000000))
                ctx.g.setLineWidth(0.75)
                ctx.g.stroke(x.rect)
            }
        }
    }

    /// الصيغة القديمة: معاينة الكائن في ملف VML حسب spid.
    func oleVmlPreview(_ ctx: Ctx, _ ole: XEl) -> CGImage? {
        guard let spid = ole.attr("spid"), let vml = ctx.owner.rels.values.first(where: { $0.type.hasSuffix("/vmlDrawing") })?.target,
              let d = deck.bytes(vml), let text = String(data: d, encoding: .utf8) ?? String(data: d, encoding: .isoLatin1),
              let start = text.range(of: "id=\"\(spid)\"") else { return nil }
        let end = text.range(of: "</v:shape>", range: start.upperBound..<text.endIndex)?.lowerBound ?? text.endIndex
        let chunk = String(text[start.lowerBound..<end])
        guard let r = chunk.range(of: "o:relid=\""), let q = chunk[r.upperBound...].firstIndex(of: "\"") else { return nil }
        let relId = String(chunk[r.upperBound..<q])
        guard let target = deck.rels(vml)[relId]?.target else { return nil }
        return image(target)
    }

    // ------------------------------------------------------------ الهندسة

    /// مستطيل النص داخل الشكل الجاهز.
    func textRect(_ pr: XEl?, _ w: CGFloat, _ h: CGFloat) -> CGRect {
        guard let pg = pr?.kid("prstGeom") else { return CGRect(x: 0, y: 0, width: w, height: h) }
        return PptxShapes.presetTextRect(pg.attr("prst") ?? "rect", adjustments(pg), w, h)
    }

    func adjustments(_ pg: XEl?) -> [String: CGFloat] {
        var adj: [String: CGFloat] = [:]
        for gd in pg?.kid("avLst")?.kidsNamed("gd") ?? [] {
            guard let f = gd.attr("fmla"), f.hasPrefix("val ") else { continue }
            if let v = Double(f.dropFirst(4).trimmingCharacters(in: .whitespaces)) { adj[gd.attr("name") ?? ""] = CGFloat(v) }
        }
        return adj
    }

    func geometry(_ pr: XEl?, _ w: CGFloat, _ h: CGFloat) -> PptxShapes.Geo? {
        if let cust = pr?.kid("custGeom") { return PptxShapes.customPath(cust, w, h).map { PptxShapes.Geo(path: $0, evenOdd: false) } }
        let pg = pr?.kid("prstGeom")
        return PptxShapes.presetPath(pg?.attr("prst") ?? "rect", adjustments(pg), w, h)
    }
}

