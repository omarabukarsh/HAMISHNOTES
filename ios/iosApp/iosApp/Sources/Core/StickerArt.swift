import SwiftUI

/// الملصقات المرسومة (نفس رسومات أندرويد ومفاتيحها): ملف لكل ملصق في Resources/stickers،
/// وكل سطر قطعة: «ملء خط سُمك مسار»، في مربع 100×100 والأوامر M L C Q Z مطلقة.
/// تُرسم بالمقاس المطلوب نفسه، فتبقى حادة عند التكبير وفي التصدير.
enum StickerArt {
    struct Group: Identifiable {
        let id: String
        let title: String
        let keys: [String]
    }

    static let medical = [
        "pill", "ribbon", "brain", "heart", "lungs", "dna", "germ", "tooth", "bone", "syringe",
        "microscope", "flask", "book", "pencil", "star", "leaf", "bolt", "target", "trophy", "globe"
    ]
    static let study = ["books", "bulb", "clock", "backpack", "paperplane", "pencilcup"]

    /// المجموعات بترتيب ظهورها في الغلاف وفي درج الصفحة.
    static var groups: [Group] {
        [
            Group(id: "medical", title: L("طب", "Medical"), keys: medical),
            Group(id: "study", title: L("الدراسة", "Study"), keys: study),
            Group(id: "work", title: L("العمل", "Work"), keys: ["laptop", "hardhat", "gear", "briefcase", "calendar", "blueprint"]),
            Group(id: "nature", title: L("الطبيعة", "Nature"), keys: ["cactus", "sunflower", "monstera", "tulip", "mushroom", "autumn"]),
            Group(id: "flowers", title: L("الأزهار", "Flowers"), keys: [
                "rose", "daisy", "hibiscus", "lavender", "lotus", "poppy",
                "blossom", "jasmine", "daffodil", "pansy", "calla", "lilyvalley"
            ]),
            Group(id: "landscapes", title: L("المناظر", "Landscapes"), keys: [
                "peaks", "plains", "desert", "oasis", "beach", "forest",
                "lake", "waterfall", "volcano", "winter", "canyon", "lighthouse"
            ]),
            Group(id: "sky", title: L("السماء", "Sky"), keys: ["sun", "moon", "raincloud", "rainbow", "planet", "rocket"]),
            Group(id: "food", title: L("أكل وشرب", "Food & drink"), keys: ["coffee", "minttea", "cake", "orange", "watermelon", "icecream"]),
            Group(id: "travel", title: L("السفر", "Travel"), keys: ["suitcase", "airplane", "camera", "compass", "balloon", "mountains"]),
            Group(id: "hobbies", title: L("الهوايات", "Hobbies"), keys: ["headphones", "guitar", "palette", "football", "gamepad", "clapper"]),
            Group(id: "animals", title: L("الحيوانات", "Animals"), keys: ["cat", "fox", "bird", "butterfly", "fish", "turtle"]),
            Group(id: "decor", title: L("للتزيين", "Decor"), keys: ["stickynote", "tape", "banner", "bubble", "geostar", "lantern"]),
            Group(id: "mascot", title: L("شخصية البرنامج", "Mascot"), keys: ["me_hello", "me_done", "me_idea", "me_sleep", "me_coffee", "me_write"])
        ]
    }

    static let keys: Set<String> = Set(groups.flatMap { $0.keys })
    static func group(of key: String) -> String? { groups.first { $0.keys.contains(key) }?.id }
    static func has(_ key: String) -> Bool { keys.contains(key) }

    // ---------------------------------------------------------------- الرسم

    struct Piece {
        let path: CGPath
        let fill: CGColor?
        let stroke: CGColor?
        let width: CGFloat
    }

    private final class Box { let pieces: [Piece]; init(_ p: [Piece]) { pieces = p } }
    private static let parsed: NSCache<NSString, Box> = { let c = NSCache<NSString, Box>(); c.countLimit = 60; return c }()
    private static let images: NSCache<NSString, UIImage> = {
        let c = NSCache<NSString, UIImage>()
        c.totalCostLimit = 48 << 20
        return c
    }()

    static func pieces(_ key: String) -> [Piece] {
        if let b = parsed.object(forKey: key as NSString) { return b.pieces }
        guard has(key), let url = Bundle.main.url(forResource: key, withExtension: "txt", subdirectory: "stickers"),
              let text = try? String(contentsOf: url, encoding: .utf8) else { return [] }
        let list = text.split(separator: "\n").compactMap { piece($0) }
        parsed.setObject(Box(list), forKey: key as NSString)
        return list
    }

    private static func piece(_ line: Substring) -> Piece? {
        let p = line.split(separator: " ", maxSplits: 3)
        guard p.count == 4, let w = Double(p[2]), let shape = outline(p[3]) else { return nil }
        return Piece(path: shape, fill: color(p[0]), stroke: color(p[1]), width: CGFloat(w))
    }

    /// RRGGBB أو RRGGBBAA، و«-» بلا لون.
    static func color(_ s: Substring) -> CGColor? {
        guard s.count == 6 || s.count == 8, let v = UInt32(s, radix: 16) else { return nil }
        let rgb = s.count == 8 ? v >> 8 : v
        let a = s.count == 8 ? CGFloat(v & 0xFF) / 255 : 1
        return CGColor(srgbRed: CGFloat(rgb >> 16 & 0xFF) / 255, green: CGFloat(rgb >> 8 & 0xFF) / 255, blue: CGFloat(rgb & 0xFF) / 255, alpha: a)
    }

    /// مسار بأوامر مطلقة. يعيد nil إن كان فيه ما لا يُفهم (فلا يُرسم نصف قطعة).
    static func outline(_ s: Substring) -> CGPath? {
        let out = CGMutablePath()
        var ok = true
        var cmd: UInt8 = 0
        var n: [CGFloat] = []
        func flush() {
            func pt(_ i: Int) -> CGPoint { CGPoint(x: n[i], y: n[i + 1]) }
            let size: Int
            switch cmd {
            case 0: return
            case UInt8(ascii: "Z"): if n.isEmpty { out.closeSubpath() } else { ok = false }; return
            case UInt8(ascii: "M"), UInt8(ascii: "L"): size = 2
            case UInt8(ascii: "Q"): size = 4
            case UInt8(ascii: "C"): size = 6
            default: ok = false; return
            }
            guard !n.isEmpty, n.count % size == 0, cmd == UInt8(ascii: "M") || !out.isEmpty else { ok = false; return }
            for i in stride(from: 0, to: n.count, by: size) {
                switch cmd {
                case UInt8(ascii: "M"): if i == 0 { out.move(to: pt(0)) } else { out.addLine(to: pt(i)) }
                case UInt8(ascii: "L"): out.addLine(to: pt(i))
                case UInt8(ascii: "Q"): out.addQuadCurve(to: pt(i + 2), control: pt(i))
                default: out.addCurve(to: pt(i + 4), control1: pt(i), control2: pt(i + 2))
                }
            }
        }
        // أرقام عشرية بسيطة («-12.34»): تُقرأ بايتًا بايتًا، فالملف الكبير لا يأخذ إلا جزءًا من الألف من الثانية
        var value: CGFloat = 0, scale: CGFloat = 0, neg = false, inside = false
        func number() {
            if inside { n.append((neg ? -value : value) / (scale == 0 ? 1 : scale)) }
            value = 0; scale = 0; neg = false; inside = false
        }
        for b in s.utf8 {
            switch b {
            case UInt8(ascii: "0")...UInt8(ascii: "9"):
                value = value * 10 + CGFloat(b - 48)
                if scale > 0 { scale *= 10 }
                inside = true
            case UInt8(ascii: "."): if scale > 0 { return nil }; scale = 1
            case UInt8(ascii: "-"): number(); neg = true
            case UInt8(ascii: " "), UInt8(ascii: ","): number()
            default:
                number(); flush(); n.removeAll(keepingCapacity: true); cmd = b
            }
            if !ok { return nil }
        }
        number(); flush()
        return ok && !out.isEmpty ? out : nil
    }

    /// يرسم الملصق خطوطًا (لا صورة) داخل المربع، بإحداثيات تنزل للأسفل.
    @discardableResult
    static func draw(_ key: String, in c: CGContext, rect: CGRect) -> Bool {
        let list = pieces(key)
        guard !list.isEmpty else { return false }
        let k = min(rect.width, rect.height) / 100
        c.saveGState()
        c.translateBy(x: rect.midX - 50 * k, y: rect.midY - 50 * k)
        c.scaleBy(x: k, y: k)
        c.setLineCap(.round)
        c.setLineJoin(.round)
        for p in list {
            if let f = p.fill { c.setFillColor(f); c.addPath(p.path); c.fillPath() }
            if let s = p.stroke, p.width > 0 { c.setStrokeColor(s); c.setLineWidth(p.width); c.addPath(p.path); c.strokePath() }
        }
        c.restoreGState()
        return true
    }

    /// دقة الصورة: أقرب مقاس أعلى، فلا تُحفظ صورة لكل مقاس.
    static func bucket(_ px: CGFloat) -> Int {
        for b in [96, 192, 384, 768] where px <= CGFloat(b) { return b }
        return 1024
    }

    static func cached(_ key: String, _ px: Int) -> UIImage? { images.object(forKey: "\(key)@\(px)" as NSString) }

    static func image(_ key: String, _ px: Int = 1024) -> UIImage? {
        guard has(key) else { return nil }
        if let i = cached(key, px) { return i }
        let f = UIGraphicsImageRendererFormat()
        f.scale = 1
        f.opaque = false
        f.preferredRange = .standard
        let r = CGRect(x: 0, y: 0, width: px, height: px)
        var drawn = false
        let img = UIGraphicsImageRenderer(size: r.size, format: f).image { drawn = draw(key, in: $0.cgContext, rect: r) }
        guard drawn else { return nil }
        images.setObject(img, forKey: "\(key)@\(px)" as NSString, cost: px * px * 4)
        return img
    }
}

/// ملصق مرسوم في الواجهة: يُرسم خارج الخيط الرئيسي أول مرة، ثم من الذاكرة.
struct StickerArtView: View {
    let key: String
    let size: CGFloat
    @Environment(\.displayScale) private var displayScale
    @State private var drawn: (key: String, image: UIImage)? = nil

    var body: some View {
        let px = StickerArt.bucket(size * displayScale)
        let img = StickerArt.cached(key, px) ?? (drawn?.key == key ? drawn?.image : nil)
        ZStack {
            if let img { Image(uiImage: img).resizable().interpolation(.high).scaledToFit() }
        }
        .frame(width: size, height: size)
        .task(id: "\(key)@\(px)") {
            if let c = StickerArt.cached(key, px) { drawn = (key, c); return }
            let k = key
            let i = await Task.detached(priority: .userInitiated) { StickerArt.image(k, px) }.value
            if let i, !Task.isCancelled { drawn = (k, i) }
        }
    }
}

/// تبويبات مجموعات الملصقات: صف يمرر جانبًا، والمختار يظهر دائمًا.
struct StickerTabs: View {
    let tabs: [StickerArt.Group]
    @Binding var selection: String

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6) {
                    ForEach(tabs) { t in
                        let on = t.id == selection
                        Button { selection = t.id } label: {
                            Text(t.title).font(Fonts.sans(13, on ? .bold : .medium)).foregroundColor(on ? .white : Palette.textPrimary)
                                .lineLimit(1).fixedSize()
                                .padding(.horizontal, 12).frame(minHeight: 34)
                                .background(Capsule().fill(on ? Palette.gold : Palette.navySoft))
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .id(t.id)
                        .accessibilityIdentifier("sticker-tab-" + t.id)
                        .accessibilityAddTraits(on ? .isSelected : [])
                    }
                }
                .padding(.vertical, 2)
            }
            .onAppear { proxy.scrollTo(selection, anchor: .center) }
            .onChange(of: selection) { _, s in withAnimation(Motion.enter) { proxy.scrollTo(s, anchor: .center) } }
        }
    }
}
