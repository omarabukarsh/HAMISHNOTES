import SwiftUI

/// ملصق على الغلاف: المفتاح (رسم جاهز أو «img:ملف»)، والمركز نسبةً لوجه الغلاف (0–1)، والحجم نسبةً لعرض الوجه، والدوران بالدرجات.
/// الصيغة في الملفات: {"k","x","y","s","r"}، والقائمة في الحقل «stickers» (والحقل القديم «sticker» يبقى مفتاح أول ملصق).
struct CoverSticker: Codable, Equatable, Identifiable {
    var id = UUID()
    var key: String
    var x: CGFloat
    var y: CGFloat
    var size: CGFloat
    var angle: CGFloat = 0

    enum CodingKeys: String, CodingKey { case key = "k", x, y, size = "s", angle = "r" }

    static func == (a: CoverSticker, b: CoverSticker) -> Bool {
        a.key == b.key && a.x == b.x && a.y == b.y && a.size == b.size && a.angle == b.angle
    }

    static let limit = 12
    static let faceW: CGFloat = 164
    static let faceH: CGFloat = 214
    static let sizes: ClosedRange<CGFloat> = 0.14...1.1
    /// بطاقة الاسم في غلاف «بملصق».
    static let label = CGRect(x: 34, y: 34, width: 112, height: 48)

    /// مكان الملصق الواحد الذي لم يُحرَّك: وسط الغلاف، أو تحت بطاقة الاسم إن وُجدت.
    static func auto(_ key: String, labelled: Bool) -> CoverSticker {
        labelled ? CoverSticker(key: key, x: 90 / faceW, y: 150 / faceH, size: 0.46)
                 : CoverSticker(key: key, x: 97 / faceW, y: 100 / faceH, size: 0.46)
    }

    /// قيم مقروءة من ملف: داخل الحدود دائمًا.
    var clamped: CoverSticker {
        var c = self
        c.x = min(1, max(0, x.isFinite ? x : 0.5))
        c.y = min(1, max(0, y.isFinite ? y : 0.5))
        c.size = min(Self.sizes.upperBound, max(Self.sizes.lowerBound, size.isFinite ? size : 0.4))
        c.angle = angle.isFinite ? angle.truncatingRemainder(dividingBy: 360) : 0
        return c
    }

    /// نصف ضلع المربع المحيط بالملصق بعد دورانه (بوحدات الوجه).
    var half: CGFloat {
        let a = angle * .pi / 180
        return size * Self.faceW / 2 * (abs(cos(a)) + abs(sin(a)))
    }

    var frame: CGRect { CGRect(x: x * Self.faceW - half, y: y * Self.faceH - half, width: half * 2, height: half * 2) }

    /// المساحة الفارغة تحت بطاقة الاسم (ويصغر إن لم تكفه).
    var belowLabel: CoverSticker {
        var c = self
        let top = Self.label.maxY + 5, room = Self.faceH - top - 6
        if c.half * 2 > room { c.size *= room / (c.half * 2) }
        c.y = min(Self.faceH - 6 - c.half, max(top + c.half, c.y * Self.faceH)) / Self.faceH
        return c
    }

    /// ملصق جديد في أبعد مكان فارغ عن الموجود.
    static func free(_ key: String, among list: [CoverSticker], labelled: Bool) -> CoverSticker {
        if list.isEmpty { return auto(key, labelled: labelled) }
        var best = CGPoint(x: 90, y: 150), score = -CGFloat.infinity
        for row in 0..<9 {
            let y: CGFloat = (labelled ? 106 : 26) + CGFloat(row) * (labelled ? 10.5 : 15.5)
            for col in 0..<7 {
                let x: CGFloat = 40 + CGFloat(col) * 17
                var gap = CGFloat.infinity
                for s in list {
                    let d = hypot(s.x * faceW - x, s.y * faceH - y)
                    gap = min(gap, d - s.size * faceW / 2)
                }
                if gap > score + 0.01 { score = gap; best = CGPoint(x: x, y: y) }
            }
        }
        return CoverSticker(key: key, x: best.x / faceW, y: best.y / faceH, size: 0.2)
    }

    /// من ملف: عناصر صالحة فقط، حتى الحد.
    static func list(_ any: Any?) -> [CoverSticker] {
        func num(_ v: Any?, _ d: CGFloat) -> CGFloat { (v as? NSNumber).map { CGFloat(truncating: $0) } ?? d }
        let items = (any as? [[String: Any]] ?? []).compactMap { o -> CoverSticker? in
            guard let k = o["k"] as? String, !k.isEmpty else { return nil }
            return CoverSticker(key: k, x: num(o["x"], 0.5), y: num(o["y"], 0.5), size: num(o["s"], 0.4), angle: num(o["r"], 0)).clamped
        }
        return Array(items.prefix(limit))
    }

    var json: [String: Any] { ["k": key, "x": Double(x), "y": Double(y), "s": Double(size), "r": Double(angle)] }

    /// ملف صورة الملصق في مجلد covers، أو nil للرسم الجاهز.
    var file: String? { key.hasPrefix(CoverFiles.stickerImg) ? String(key.dropFirst(CoverFiles.stickerImg.count)) : nil }
}

extension CoverSpec {
    /// هل على الغلاف بطاقة اسم؟
    var labelled: Bool { kind == Covers.kindDesign && Covers.style(style).deco == .label }

    /// ملصقات الغلاف كلها. بلا أماكن محفوظة (أو غُيّر الملصق من نسخة قديمة): الملصق الواحد في مكانه التلقائي.
    var allStickers: [CoverSticker] {
        if kind == Covers.kindPage || sticker.isEmpty { return [] }
        if stickers.first?.key == sticker { return stickers }
        return [.auto(sticker, labelled: labelled)]
    }

    var stickerFiles: [String] { allStickers.compactMap { $0.file } }

    /// ملصق واحد في مكانه التلقائي يُحفظ مفتاحًا فقط كما كان، فيتبع شكل الغلاف.
    mutating func setStickers(_ l: [CoverSticker]) {
        sticker = l.first?.key ?? ""
        stickers = l.count == 1 && l[0] == .auto(l[0].key, labelled: labelled) ? [] : l
    }
}

/// ملصقات الغلاف مرسومة فوقه، مقصوصة على وجهه. w عرض الغلاف بهامشه.
struct CoverStickersLayer: View {
    let list: [CoverSticker]
    let w: CGFloat

    var body: some View {
        let u = w / Covers.boxW
        ZStack(alignment: .topLeading) {
            ForEach(list) { s in
                StickerIcon(key: s.key, size: s.size * CoverSticker.faceW * u)
                    .rotationEffect(.degrees(s.angle))
                    .position(x: s.x * CoverSticker.faceW * u, y: s.y * CoverSticker.faceH * u)
            }
        }
        .frame(width: CoverSticker.faceW * u, height: CoverSticker.faceH * u)
        .clipShape(CoverFace(u: u))
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .environment(\.layoutDirection, .leftToRight)
        .allowsHitTesting(false)
    }

    private struct CoverFace: Shape {
        let u: CGFloat
        func path(in rect: CGRect) -> Path { CoverDraw.face(u) }
    }
}

/// مقابض الملصقات فوق معاينة الغلاف: سحب، ومقبض أزرق للتكبير والتدوير، وعلامة × للحذف.
struct CoverStickerEditor: View {
    @Binding var list: [CoverSticker]
    @Binding var selected: UUID?
    @State private var start: CoverSticker? = nil
    @State private var grab: CGSize = .zero
    /// ملصق يُسحب الآن: يظهر وحده، والإطار والمقابض تعود عند رفع الإصبع (وتُصفَّر وحدها إن أُلغي السحب)
    @GestureState private var moving = false

    var body: some View {
        GeometryReader { g in
            let u = g.size.width / Covers.boxW
            ZStack(alignment: .topLeading) {
                Color.clear.contentShape(Rectangle()).onTapGesture { selected = nil }
                ForEach(Array(list.enumerated()), id: \.element.id) { i, s in
                    let hit = max(30, s.size * CoverSticker.faceW * u)
                    Color.clear.contentShape(Rectangle())
                        .frame(width: hit, height: hit)
                        .rotationEffect(.degrees(s.angle))
                        .position(center(s, u))
                        .highPriorityGesture(move(s.id, u))
                        .accessibilityElement()
                        .accessibilityLabel(L("ملصق", "Sticker") + " \(i + 1)")
                        .accessibilityIdentifier("cover-sticker-\(i)")
                }
                if !moving, let s = list.first(where: { $0.id == selected }) { handles(s, u) }
            }
            .coordinateSpace(.named("coverStickers"))
        }
        .environment(\.layoutDirection, .leftToRight)
    }

    private func center(_ s: CoverSticker, _ u: CGFloat) -> CGPoint {
        CGPoint(x: s.x * CoverSticker.faceW * u, y: s.y * CoverSticker.faceH * u)
    }

    /// نصف ضلع إطار التحديد: أكبر قليلًا من الملصق.
    private func box(_ s: CoverSticker, _ u: CGFloat) -> CGFloat { s.size * CoverSticker.faceW * u / 2 + 4 }

    private func corner(_ s: CoverSticker, _ u: CGFloat, _ dx: CGFloat, _ dy: CGFloat) -> CGPoint {
        let a = s.angle * .pi / 180, h = box(s, u), c = center(s, u)
        let x = dx * h, y = dy * h
        return CGPoint(x: c.x + x * cos(a) - y * sin(a), y: c.y + x * sin(a) + y * cos(a))
    }

    @ViewBuilder private func handles(_ s: CoverSticker, _ u: CGFloat) -> some View {
        let side = box(s, u) * 2
        Rectangle().stroke(Palette.gold, style: StrokeStyle(lineWidth: 1.5, dash: [5, 4]))
            .frame(width: side, height: side)
            .rotationEffect(.degrees(s.angle))
            .position(center(s, u))
            .allowsHitTesting(false)
        Button {
            withAnimation(Motion.enter) { list.removeAll { $0.id == s.id }; selected = nil }
        } label: {
            dot(Color(hex: 0xFFE5484D), "xmark")
        }
        .buttonStyle(.plain)
        .accessibilityLabel(L("حذف", "Delete"))
        .accessibilityIdentifier("cover-sticker-delete")
        .position(corner(s, u, 1, -1))
        dot(Palette.gold, "arrow.triangle.2.circlepath")
            .accessibilityElement()
            .accessibilityLabel(L("تكبير وتدوير", "Resize and rotate"))
            .accessibilityIdentifier("cover-sticker-turn")
            .position(corner(s, u, 1, 1))
            .highPriorityGesture(turn(s.id, u))
    }

    private func dot(_ c: Color, _ icon: String) -> some View {
        Image(systemName: icon).font(.system(size: 10, weight: .bold)).foregroundColor(.white)
            .frame(width: 20, height: 20)
            .background(Circle().fill(c))
            .overlay(Circle().stroke(.white.opacity(0.9), lineWidth: 1))
            .frame(width: 32, height: 32)
            .contentShape(Circle())
    }

    private func move(_ id: UUID, _ u: CGFloat) -> some Gesture {
        DragGesture(minimumDistance: 0, coordinateSpace: .named("coverStickers"))
            .updating($moving) { v, on, _ in if hypot(v.translation.width, v.translation.height) > 3 { on = true } }
            .onChanged { v in
                guard let i = list.firstIndex(where: { $0.id == id }) else { return }
                if start?.id != id { start = list[i]; selected = id }
                guard let s = start else { return }
                // نقرة بلا سحب تحدد الملصق ولا تحركه
                guard hypot(v.translation.width, v.translation.height) > 3 || list[i] != s else { return }
                list[i].x = min(1, max(0, s.x + v.translation.width / (CoverSticker.faceW * u)))
                list[i].y = min(1, max(0, s.y + v.translation.height / (CoverSticker.faceH * u)))
            }
            .onEnded { _ in start = nil }
    }

    private func turn(_ id: UUID, _ u: CGFloat) -> some Gesture {
        DragGesture(minimumDistance: 0, coordinateSpace: .named("coverStickers"))
            .onChanged { v in
                guard let i = list.firstIndex(where: { $0.id == id }) else { return }
                if start?.id != id {
                    let k = corner(list[i], u, 1, 1)
                    start = list[i]
                    grab = CGSize(width: k.x - v.startLocation.x, height: k.y - v.startLocation.y)
                }
                let c = center(list[i], u)
                let to = CGPoint(x: v.location.x + grab.width - c.x, y: v.location.y + grab.height - c.y)
                let r = Self.turned(to, pad: 4, unit: CoverSticker.faceW * u)
                list[i].size = r.size
                list[i].angle = r.angle
            }
            .onEnded { _ in start = nil }
    }

    /// الحجم والزاوية حين يكون المقبض (الركن الأسفل الأيمن) على بعد v من مركز الملصق. يثبت عند الزوايا القائمة.
    static func turned(_ v: CGPoint, pad: CGFloat, unit: CGFloat) -> (size: CGFloat, angle: CGFloat) {
        let half = hypot(v.x, v.y) / CGFloat(2).squareRoot() - pad
        let size = min(CoverSticker.sizes.upperBound, max(CoverSticker.sizes.lowerBound, half * 2 / unit))
        var a = atan2(v.y, v.x) * 180 / .pi - 45
        let near = (a / 90).rounded() * 90
        if abs(a - near) < 4 { a = near }
        if a <= -180 { a += 360 }
        return (size, a)
    }
}
