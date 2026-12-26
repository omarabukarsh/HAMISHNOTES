import SwiftUI

/// أشكال أغلفة الدفاتر (نفس Covers في أندرويد، وبالأرقام نفسها كي تتطابق الأغلفة بين النسختين):
/// الكعب والزخرفة حول الاسم، ومصدر الغلاف (تصميم أو صورة أو صفحة من الـ PDF).
enum Covers {
    enum Spine { case full, none, groove, soft, cloth, corners, flat }
    enum Deco { case double, short, diamond, frame, two, stitch, none, label, band, ribbon }
    struct Style: Identifiable { let id: Int; let spine: Spine; let deco: Deco; let label: () -> String }

    static let styles: [Style] = [
        Style(id: 0, spine: .full, deco: .double) { L("كلاسيكي", "Classic") },
        Style(id: 1, spine: .full, deco: .short) { L("عصري", "Modern") },
        Style(id: 2, spine: .full, deco: .diamond) { L("معيّن", "Diamond") },
        Style(id: 3, spine: .full, deco: .frame) { L("إطار", "Frame") },
        Style(id: 4, spine: .full, deco: .two) { L("بين خطين", "Ruled") },
        Style(id: 5, spine: .full, deco: .stitch) { L("مخيط", "Stitched") },
        Style(id: 6, spine: .none, deco: .two) { L("ناعم", "Plain") },
        Style(id: 7, spine: .groove, deco: .two) { L("أخدود", "Groove") },
        Style(id: 8, spine: .soft, deco: .two) { L("ظل", "Shadow") },
        Style(id: 9, spine: .cloth, deco: .two) { L("قماشي", "Cloth") },
        Style(id: 10, spine: .corners, deco: .two) { L("قماشي بزوايا", "Cloth & corners") },
        Style(id: 11, spine: .flat, deco: .none) { L("مسطّح", "Flat") },
        Style(id: 12, spine: .flat, deco: .label) { L("بملصق", "Label") },
        Style(id: 13, spine: .flat, deco: .band) { L("بشريط مطاطي", "Elastic band") },
        Style(id: 14, spine: .flat, deco: .ribbon) { L("بفاصل", "Bookmark") }
    ]

    /// التصميم الافتراضي للمستندات التي لم يُختر لها غلاف.
    static let defaultStyle = 11

    static let colors: [UInt32] = [
        0xFF1265DB, 0xFF24406E, 0xFF33373F, 0xFF2F5D50, 0xFF5E7D63, 0xFF2F7A7A,
        0xFF7A2E3B, 0xFF6B4A7A, 0xFFC8664A, 0xFFE8806C, 0xFFD9A53A, 0xFFC9B48E,
        0xFFFBBF2E, 0xFFE8523A, 0xFF2D5B8C, 0xFF353535
    ]

    /// كل الأغلفة بالمقاس نفسه: وجه 164×214 وحدة، وهامش M يمينه وأسفله للظل.
    static let m: CGFloat = 16
    static let boxW: CGFloat = 164 + m
    static let boxH: CGFloat = 214 + m
    static let aspect: CGFloat = boxW / boxH

    static let kindDesign = 0
    static let kindImage = 1
    static let kindPage = 2

    static let fTitle = 1
    static let fSpine = 2
    static let fDarken = 4
    static let fWhole = 8
    static let defaultFlags = fTitle | fSpine | fDarken

    /// التصاميم المتاحة فوق الصورة: سادة، شريط مطاطي، فاصل.
    static let imageStyles = [11, 13, 14]

    static func style(_ id: Int) -> Style {
        let i = id < 0 ? defaultStyle : id
        return styles.indices.contains(i) ? styles[i] : styles[defaultStyle]
    }

    /// بداية الاسم من اليسار (بعد الكعب) بوحدات الغلاف.
    static func titleLeft(_ st: Style) -> CGFloat {
        switch st.spine {
        case .none, .soft: return 22
        case .cloth, .corners: return 52
        case .flat: return 34
        default: return 38
        }
    }

    /// صور الأغلفة المحفوظة (مجلد covers)، مع ذاكرة صغيرة.
    static let cache = NSCache<NSString, UIImage>()
    static func image(_ name: String) -> UIImage? {
        guard !name.isEmpty else { return nil }
        if let i = cache.object(forKey: name as NSString) { return i }
        guard let i = UIImage(contentsOfFile: AppController.shared.repo.coversDir.appendingPathComponent(name).path) else { return nil }
        cache.setObject(i, forKey: name as NSString)
        return i
    }
}

/// غلاف المستند كاملًا: التصميم واللون، أو صورة، أو صفحة من الـ PDF.
struct CoverSpec: Equatable {
    var style = -1
    var color: UInt32 = 0
    var kind = Covers.kindDesign
    var image = ""
    var flags = Covers.defaultFlags
    var page = 0
    var sticker = ""
    var stickers: [CoverSticker] = []
}

extension DocEntry {
    var coverSpec: CoverSpec {
        CoverSpec(style: coverStyle, color: coverColor, kind: coverKind, image: coverImage, flags: coverFlags, page: coverPage, sticker: sticker, stickers: stickers)
    }

    mutating func apply(_ c: CoverSpec) {
        coverStyle = c.style; coverColor = c.color; coverKind = c.kind; coverImage = c.image
        coverFlags = c.flags; coverPage = c.page
        sticker = c.kind == Covers.kindPage ? "" : c.sticker
        stickers = c.kind == Covers.kindPage ? [] : c.stickers
    }
}

private extension Color {
    func darker(_ f: CGFloat = 0.86) -> Color {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        UIColor(self).getRed(&r, green: &g, blue: &b, alpha: &a)
        return Color(red: r * f, green: g * f, blue: b * f, opacity: a)
    }
}

/// غلاف دفتر مرسوم بنسبة Covers.aspect. title = nil للمعاينات الصغيرة. fallback: صورة تُعرض ما دامت صورة الغلاف غير موجودة.
struct CoverArt: View {
    let spec: CoverSpec
    let title: String?
    var fallback: UIImage? = nil
    /// ملصقات تُرسم فوق الغلاف ومقصوصة من مكان الاسم: يظهر هناك الغلاف نفسه بلونه ورسمه، والاسم فوقه
    var stickers: [CoverSticker] = []

    var body: some View {
        let st = Covers.style(spec.style)
        let img = spec.kind != Covers.kindDesign ? (Covers.image(spec.image) ?? fallback) : nil
        let kind = img == nil ? Covers.kindDesign : spec.kind
        let fill = Color(hex: spec.color != 0 ? spec.color : Covers.colors[1])
        let lum = ColorMath.luminance(spec.color != 0 ? spec.color : Covers.colors[1])
        GeometryReader { g in
            let u = g.size.width / Covers.boxW
            ZStack(alignment: .topLeading) {
                Canvas { ctx, size in
                    let s = size.width / Covers.boxW
                    let flat = kind != Covers.kindDesign || spec.kind != Covers.kindDesign || st.spine == .flat
                    CoverDraw.softShadow(ctx, s, flat ? 11 : 18)
                    if let i = img, kind != Covers.kindDesign {
                        CoverDraw.imageCover(ctx, st, i, s, spec.flags, page: kind == Covers.kindPage)
                    } else {
                        CoverDraw.cover(ctx, spec.kind != Covers.kindDesign ? Covers.style(Covers.defaultStyle) : st, fill, s)
                    }
                }
                let shown = title.flatMap { t in
                    !t.trimmingCharacters(in: .whitespaces).isEmpty
                        && (kind == Covers.kindDesign || (kind == Covers.kindImage && spec.flags & Covers.fTitle != 0)) ? t : nil
                }
                if !stickers.isEmpty {
                    ZStack(alignment: .topLeading) {
                        CoverStickersLayer(list: stickers, w: g.size.width)
                        Group {
                            if spec.labelled {
                                RoundedRectangle(cornerRadius: 5 * u)
                                    .frame(width: CoverSticker.label.width * u, height: CoverSticker.label.height * u)
                                    .offset(x: CoverSticker.label.minX * u, y: CoverSticker.label.minY * u)
                            } else if let t = shown {
                                titleView(t, st: st, kind: kind, lum: lum, u: u, hole: true)
                            }
                        }
                        .blendMode(.destinationOut)
                        .accessibilityHidden(true)
                    }
                    .compositingGroup()
                    .allowsHitTesting(false)
                }
                if let t = shown { titleView(t, st: st, kind: kind, lum: lum, u: u) }
            }
        }
        .aspectRatio(Covers.aspect, contentMode: .fit)
        .environment(\.layoutDirection, .leftToRight)
    }

    /// hole: مكان الاسم (عرضه الظاهر وهامش صغير حوله) بدل الاسم نفسه.
    private func titleView(_ title: String, st: Covers.Style, kind: Int, lum: Double, u: CGFloat, hole: Bool = false) -> some View {
        let onImage = kind == Covers.kindImage
        let left: CGFloat = onImage ? (spec.flags & Covers.fSpine != 0 ? 34 : 18) : Covers.titleLeft(st)
        let inset: CGFloat = [.frame, .stitch, .band].contains(st.deco) ? 30 : 18
        let deco: Covers.Deco = onImage && st.deco == .label ? .none : st.deco
        let centerY: CGFloat
        switch deco {
        case .two: centerY = 206 - 48
        case .double, .diamond: centerY = 206 - 35
        case .short: centerY = 206 - 45
        case .frame, .stitch: centerY = 206 - 37
        case .label: centerY = 58
        case .none, .band, .ribbon: centerY = 214 - 36
        }
        let fs = (title.count < 15 ? 14 : 11) * u
        let onLabel = deco == .label
        let dark = !onImage && (onLabel || lum > 0.55)
        let w = u * (164 - left - inset - (onLabel ? 12 : 0))
        return Text(title)
            .font(.system(size: max(1, fs), weight: .bold))
            .foregroundColor(hole ? .clear : dark ? Color(hex: 0xFF1E2A44) : .white)
            .lineLimit(1).truncationMode(.tail)
            .multilineTextAlignment(deco == .diamond || onLabel ? .center : .trailing)
            // الاتجاه للنص وحده: لو شمل الإزاحة لانعكست في العربية وخرج العنوان من الغلاف
            .environment(\.layoutDirection, I18n.english ? .leftToRight : .rightToLeft)
            .background {
                if hole { RoundedRectangle(cornerRadius: 5 * u, style: .continuous).fill(.black).padding(.horizontal, -5 * u).padding(.vertical, -2 * u) }
            }
            .frame(width: max(1, w), alignment: deco == .diamond || onLabel ? .center : .trailing)
            .shadow(color: onImage && !hole ? .black.opacity(0.6) : .clear, radius: 3, y: 1)
            .offset(x: u * (onLabel ? left + 6 : left), y: u * centerY - fs * 0.62)
    }
}

/// رسم الأغلفة (منقول من أندرويد بالأرقام نفسها).
enum CoverDraw {
    static func face(_ s: CGFloat) -> Path {
        Path(roundedRect: CGRect(x: 0, y: 0, width: 164 * s, height: 214 * s),
             cornerRadii: RectangleCornerRadii(topLeading: 3 * s, bottomLeading: 3 * s, bottomTrailing: 11 * s, topTrailing: 11 * s))
    }

    static func softShadow(_ ctx: GraphicsContext, _ s: CGFloat, _ radius: CGFloat) {
        ctx.drawLayer { l in
            l.addFilter(.blur(radius: 7 * s / 2))
            l.fill(Path(roundedRect: CGRect(x: 2 * s, y: 4 * s, width: 164 * s, height: 214 * s), cornerRadius: radius * s),
                   with: .color(ThemeState.light ? Color(red: 0.06, green: 0.1, blue: 0.18, opacity: 0.18) : .black.opacity(0.33)))
        }
    }

    private static func line(_ ctx: GraphicsContext, _ a: CGPoint, _ b: CGPoint, _ c: Color, _ w: CGFloat, round: Bool = false) {
        var p = Path(); p.move(to: a); p.addLine(to: b)
        ctx.stroke(p, with: .color(c), style: StrokeStyle(lineWidth: w, lineCap: round ? .round : .butt))
    }

    private static func hGrad(_ x0: CGFloat, _ x1: CGFloat, _ stops: [Gradient.Stop]) -> GraphicsContext.Shading {
        .linearGradient(Gradient(stops: stops), startPoint: CGPoint(x: x0, y: 0), endPoint: CGPoint(x: x1, y: 0))
    }

    static func cover(_ ctx: GraphicsContext, _ st: Covers.Style, _ fill: Color, _ s: CGFloat) {
        if st.spine == .flat { flatCover(ctx, st, fill, s); return }
        let w = 164 * s, h = 206 * s
        let rL = 7 * s, rR = 22 * s
        func shape(_ x: CGFloat, _ y: CGFloat, _ ww: CGFloat, _ hh: CGFloat) -> Path {
            Path(roundedRect: CGRect(x: x, y: y, width: ww, height: hh),
                 cornerRadii: RectangleCornerRadii(topLeading: rL, bottomLeading: rL, bottomTrailing: rR, topTrailing: rR))
        }
        let sp = fill.darker()
        // الغلاف الخلفي ثم حافة الأوراق
        ctx.fill(shape(0, 8 * s, w, h), with: .color(sp.darker(0.82)))
        ctx.fill(shape(0, 5 * s, w - 2 * s, h), with: .color(Color(hex: 0xFFF4EFE3)))
        for k in [1.6, 3.2] as [CGFloat] {
            line(ctx, CGPoint(x: 24 * s, y: h + k * s), CGPoint(x: w - rR, y: h + k * s), Color.black.opacity(0.1), 0.7 * s)
        }
        // الغلاف الأمامي
        let cover = shape(0, 0, w, h)
        ctx.fill(cover, with: .color(fill))
        ctx.fill(cover, with: .linearGradient(Gradient(stops: [
            .init(color: .white.opacity(0.22), location: 0), .init(color: .clear, location: 0.45), .init(color: .black.opacity(0.16), location: 1)
        ]), startPoint: .zero, endPoint: CGPoint(x: w, y: h)))
        let spineStops: [Gradient.Stop] = [.init(color: .black.opacity(0.1), location: 0), .init(color: .white.opacity(0.1), location: 0.7),
                                           .init(color: .black.opacity(0.28), location: 1)]
        var c = ctx
        c.clip(to: cover)
        switch st.spine {
        case .full:
            let r = Path(CGRect(x: 0, y: 0, width: 24 * s, height: h))
            c.fill(r, with: .color(sp))
            c.fill(r, with: hGrad(0, 24 * s, spineStops))
            c.fill(Path(CGRect(x: 24 * s, y: 0, width: 10 * s, height: h)),
                   with: hGrad(24 * s, 34 * s, [.init(color: .black.opacity(0.22), location: 0), .init(color: .clear, location: 1)]))
            line(c, CGPoint(x: 24.5 * s, y: 0), CGPoint(x: 24.5 * s, y: h), .white.opacity(0.25), s)
        case .groove:
            c.fill(Path(CGRect(x: 0, y: 0, width: 14 * s, height: h)), with: .color(.black.opacity(0.1)))
            line(c, CGPoint(x: 14 * s, y: 0), CGPoint(x: 14 * s, y: h), .black.opacity(0.18), s)
            line(c, CGPoint(x: 15 * s, y: 0), CGPoint(x: 15 * s, y: h), .white.opacity(0.22), s)
        case .soft:
            c.fill(Path(CGRect(x: 0, y: 0, width: 18 * s, height: h)), with: hGrad(0, 18 * s, spineStops))
        case .cloth, .corners:
            let cloth = Color(hex: 0x8C1F2340)
            let r = Path(CGRect(x: 0, y: 0, width: 40 * s, height: h))
            c.fill(r, with: .color(cloth))
            c.fill(r, with: hGrad(0, 40 * s, spineStops))
            line(c, CGPoint(x: 40 * s, y: 0), CGPoint(x: 40 * s, y: h), .white.opacity(0.3), s)
            if st.spine == .corners {
                var t = Path(); t.move(to: CGPoint(x: w, y: 0)); t.addLine(to: CGPoint(x: w, y: 34 * s)); t.addLine(to: CGPoint(x: w - 34 * s, y: 0)); t.closeSubpath()
                var b = Path(); b.move(to: CGPoint(x: w, y: h)); b.addLine(to: CGPoint(x: w, y: h - 34 * s)); b.addLine(to: CGPoint(x: w - 34 * s, y: h)); b.closeSubpath()
                c.fill(t, with: .color(cloth)); c.fill(b, with: .color(cloth))
            }
        case .none, .flat: break
        }
        ctx.stroke(cover, with: .color(.black.opacity(0.12)), lineWidth: s)
        // الزخرفة حول الاسم
        let left = Covers.titleLeft(st) * s
        let right = w - 18 * s
        func deco(_ y: CGFloat, _ a: Double, _ x0: CGFloat? = nil, _ x1: CGFloat? = nil, _ width: CGFloat? = nil) {
            line(ctx, CGPoint(x: x0 ?? left, y: y), CGPoint(x: x1 ?? right, y: y), .white.opacity(a), width ?? s, round: true)
        }
        switch st.deco {
        case .two: deco(h - 66 * s, 0.55); deco(h - 30 * s, 0.55)
        case .double: deco(h - 58 * s, 0.7); deco(h - 54 * s, 0.4)
        case .short: deco(h - 62 * s, 1, right - 26 * s, right, 2.5 * s)
        case .diamond:
            let mid = (left + right) / 2, y = h - 56 * s
            deco(y, 0.6, left, mid - 7 * s); deco(y, 0.6, mid + 7 * s, right)
            var d = Path()
            d.move(to: CGPoint(x: mid, y: y - 4.2 * s)); d.addLine(to: CGPoint(x: mid + 4.2 * s, y: y))
            d.addLine(to: CGPoint(x: mid, y: y + 4.2 * s)); d.addLine(to: CGPoint(x: mid - 4.2 * s, y: y)); d.closeSubpath()
            ctx.fill(d, with: .color(.white))
        case .frame:
            ctx.stroke(Path(roundedRect: CGRect(x: 34 * s, y: 10 * s, width: w - 44 * s, height: h - 20 * s), cornerRadius: 14 * s),
                       with: .color(.white.opacity(0.45)), lineWidth: s)
            deco(h - 56 * s, 0.45, 44 * s, right - 8 * s)
        case .stitch:
            var p = Path()
            p.move(to: CGPoint(x: 36 * s, y: 9 * s)); p.addLine(to: CGPoint(x: w - 24 * s, y: 9 * s))
            p.addQuadCurve(to: CGPoint(x: w - 10 * s, y: 23 * s), control: CGPoint(x: w - 10 * s, y: 9 * s))
            p.addLine(to: CGPoint(x: w - 10 * s, y: h - 23 * s))
            p.addQuadCurve(to: CGPoint(x: w - 24 * s, y: h - 9 * s), control: CGPoint(x: w - 10 * s, y: h - 9 * s))
            p.addLine(to: CGPoint(x: 36 * s, y: h - 9 * s))
            ctx.stroke(p, with: .color(.white.opacity(0.6)), style: StrokeStyle(lineWidth: 1.3 * s, dash: [5 * s, 4 * s]))
            deco(h - 56 * s, 0.5, 44 * s, right - 8 * s)
        default: break
        }
    }

    /// غلاف مسطّح: لون واحد، وكعب أغمق على اليسار.
    static func flatCover(_ ctx: GraphicsContext, _ st: Covers.Style, _ fill: Color, _ s: CGFloat) {
        let w = 164 * s, h = 214 * s
        let cover = face(s)
        ctx.fill(cover, with: .color(fill))
        let dark = fill.darker(0.84)
        let sw = 16 * s
        var c = ctx
        c.clip(to: cover)
        c.fill(Path(CGRect(x: 0, y: 0, width: sw, height: h)), with: .color(dark))
        line(c, CGPoint(x: sw + 0.8 * s, y: 0), CGPoint(x: sw + 0.8 * s, y: h), .white.opacity(0.18), 1.2 * s)
        c.fill(Path(CGRect(x: 0, y: 0, width: w, height: h)), with: .linearGradient(
            Gradient(stops: [.init(color: .clear, location: 0), .init(color: .black.opacity(0.08), location: 1)]),
            startPoint: CGPoint(x: w * 0.3, y: h * 0.3), endPoint: CGPoint(x: w, y: h)))
        flatDeco(c, st, fill, dark, w, h, s)
    }

    /// غلاف من صورة (مقصوصة مسبقًا بمقاس الوجه) أو من صفحة PDF.
    static func imageCover(_ ctx: GraphicsContext, _ st: Covers.Style, _ img: UIImage, _ s: CGFloat, _ flags: Int, page: Bool) {
        let w = 164 * s, h = 214 * s
        let f = face(s)
        var c = ctx
        c.clip(to: f)
        let iw = max(1, img.size.width), ih = max(1, img.size.height)
        if page {
            c.fill(Path(CGRect(x: 0, y: 0, width: w, height: h)), with: .color(.white))
            if flags & Covers.fWhole != 0 {
                let k = min(w / iw, h / ih)
                c.draw(Image(uiImage: img), in: CGRect(x: (w - iw * k) / 2, y: (h - ih * k) / 2, width: iw * k, height: ih * k))
            } else {
                // تملأ الغلاف: يبقى أعلى الصفحة ويسارها (حيث العنوان غالبًا)
                let k = max(w / iw, h / ih)
                c.draw(Image(uiImage: img), in: CGRect(x: 0, y: 0, width: iw * k, height: ih * k))
            }
        } else {
            c.draw(Image(uiImage: img), in: CGRect(x: 0, y: 0, width: w, height: h))
            if flags & Covers.fDarken != 0 && flags & Covers.fTitle != 0 {
                c.fill(Path(CGRect(x: 0, y: 0, width: w, height: h)), with: .linearGradient(
                    Gradient(stops: [.init(color: .clear, location: 0.55), .init(color: .black.opacity(0.6), location: 1)]),
                    startPoint: .zero, endPoint: CGPoint(x: 0, y: h)))
            }
        }
        if flags & Covers.fSpine != 0 {
            let sw = 16 * s
            c.fill(Path(CGRect(x: 0, y: 0, width: sw, height: h)), with: .color(.black.opacity(0.24)))
            line(c, CGPoint(x: sw + 0.8 * s, y: 0), CGPoint(x: sw + 0.8 * s, y: h), .white.opacity(0.3), 1.2 * s)
        }
        if !page && st.deco != .label { flatDeco(c, st, Color(hex: 0xFF2D5B8C), Color(hex: 0xFF1E2430), w, h, s) }
        ctx.stroke(f, with: .color(.black.opacity(0.12)), lineWidth: s)
    }

    private static func flatDeco(_ ctx: GraphicsContext, _ st: Covers.Style, _ fill: Color, _ dark: Color, _ w: CGFloat, _ h: CGFloat, _ s: CGFloat) {
        switch st.deco {
        case .label:
            ctx.fill(Path(roundedRect: CGRect(x: 34 * s, y: 34 * s, width: 112 * s, height: 48 * s), cornerRadius: 5 * s),
                     with: .color(Color(hex: 0xFFF7F3EA)))
            ctx.stroke(Path(roundedRect: CGRect(x: 38 * s, y: 38 * s, width: 104 * s, height: 40 * s), cornerRadius: 3 * s),
                       with: .color(.black.opacity(0.13)), lineWidth: 0.8 * s)
        case .band:
            let x = w - 22 * s
            ctx.fill(Path(CGRect(x: x, y: 0, width: 7 * s, height: h)), with: .color(dark.darker(0.8)))
            ctx.fill(Path(CGRect(x: x, y: 0, width: 1.4 * s, height: h)), with: .color(.white.opacity(0.12)))
        case .ribbon:
            let x = w - 46 * s
            var rib = Path()
            rib.move(to: CGPoint(x: x, y: 0)); rib.addLine(to: CGPoint(x: x + 14 * s, y: 0)); rib.addLine(to: CGPoint(x: x + 14 * s, y: 52 * s))
            rib.addLine(to: CGPoint(x: x + 7 * s, y: 45 * s)); rib.addLine(to: CGPoint(x: x, y: 52 * s)); rib.closeSubpath()
            var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
            UIColor(fill).getRed(&r, green: &g, blue: &b, alpha: &a)
            ctx.fill(rib, with: .color(r < 0.8 || g > 0.6 ? Color(hex: 0xFFE8523A) : Color(hex: 0xFF2D5B8C)))
            ctx.stroke(rib, with: .color(.black.opacity(0.12)), lineWidth: 0.8 * s)
        default: break
        }
    }
}
