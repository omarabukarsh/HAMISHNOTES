import SwiftUI

/// أيقونة Phosphor من مكتبة الأصول (نفس أيقونات تطبيق أندرويد، محوّلة إلى SVG).
/// تكبير أيقونات وأزرار شريط الأدوات الأساسي (B6) دون غيره.
private struct ChromeScaleKey: EnvironmentKey { static let defaultValue: CGFloat = 1 }
extension EnvironmentValues {
    var chromeScale: CGFloat {
        get { self[ChromeScaleKey.self] }
        set { self[ChromeScaleKey.self] = newValue }
    }
    /// حجم أيقونات الأدوات الذي اختاره المستخدم (يُضبط عند جذر التطبيق ويقرؤه زر الشريط وحده).
    var toolIconScale: CGFloat {
        get { self[ToolIconScaleKey.self] }
        set { self[ToolIconScaleKey.self] = newValue }
    }
}
private struct ToolIconScaleKey: EnvironmentKey { static let defaultValue: CGFloat = 1 }

/// محتوى زر في الأشرطة: أيقوناته بالحجم المختار، ولا يتغير ارتفاع الشريط.
struct ToolIconSize: ViewModifier {
    @Environment(\.chromeScale) private var chromeScale
    @Environment(\.toolIconScale) private var icons
    func body(content: Content) -> some View { content.environment(\.chromeScale, chromeScale * icons) }
}

struct PhIcon: View {
    @Environment(\.chromeScale) private var chromeScale
    let name: String
    var tint: Color = Palette.textSecondary
    var size: CGFloat = 22
    var label: String? = nil

    init(_ name: String, _ tint: Color = Palette.textSecondary, _ size: CGFloat = 22, _ label: String? = nil) {
        self.name = name
        self.tint = tint
        self.size = size
        self.label = label
    }

    var body: some View {
        Image(name)
            .renderingMode(.template)
            .resizable()
            .scaledToFit()
            .frame(width: size * chromeScale, height: size * chromeScale)
            .foregroundColor(tint)
            .accessibilityLabel(label ?? "")
            .accessibilityHidden(label == nil)
    }
}

/// رسم ملون (شعار، مجلد، دفتر) بألوانه الأصلية.
struct Art: View {
    let name: String
    var size: CGFloat
    var body: some View {
        Image(name).resizable().scaledToFit().frame(width: size, height: size)
    }
}

/// اسم الأيقونة المملوءة إن وُجدت.
func filledIcon(_ name: String) -> String {
    let f = name + "_fill"
    return UIImage(named: f) != nil ? f : name
}

/// شعار التطبيق (PNG من موارد أندرويد).
struct AppLogo: View {
    var size: CGFloat
    var corner: CGFloat = 14
    /// يُقرأ من القرص مرة واحدة (كان يُقرأ ويُفك في كل رسم، فيبطئ فتح النوافذ).
    private static let image: UIImage? = Bundle.main.path(forResource: "logo_app", ofType: "png", inDirectory: "drawable-nodpi")
        .flatMap { UIImage(contentsOfFile: $0)?.preparingForDisplay() }
    var body: some View {
        Group {
            if let img = Self.image {
                Image(uiImage: img).resizable().scaledToFit()
            } else {
                Image("ic_logo").resizable().scaledToFit()
            }
        }
        .frame(width: size, height: size)
        .clipShape(RoundedRectangle(cornerRadius: corner, style: .continuous))
    }
}

/// ملصق غلاف الدفتر (رسومات أندرويد نفسها)، أو إيموجي قديم كنص.
struct StickerIcon: View {
    let key: String
    var size: CGFloat
    var body: some View {
        if key.hasPrefix(CoverFiles.stickerImg) {
            if let img = Covers.image(String(key.dropFirst(CoverFiles.stickerImg.count))) {
                Image(uiImage: img).resizable().scaledToFit().frame(width: size, height: size)
                    .clipShape(RoundedRectangle(cornerRadius: size * 0.15, style: .continuous))
            } else {
                Color.clear.frame(width: size, height: size)
            }
        } else if StickerArt.has(key) {
            StickerArtView(key: key, size: size)
        } else if let img = badgeImage(key) {
            Image(uiImage: img).resizable().scaledToFit().frame(width: size * 1.25, height: size)
        } else {
            Text(key).font(.system(size: size * 0.85))
        }
    }
}

let CoverColors: [UInt32] = [
    0xFF2F4B7C, 0xFF1F6F6B, 0xFF7A3E48, 0xFF5B4B8A, 0xFF8A5A2B,
    0xFF2E2E2E, 0xFF3F6E3A, 0xFFB5651D, 0xFF9C2F2F, 0xFF486581
]

/// شارة نصية ملصقًا (مفتاحها "t:نص|لون").
func badgeKey(_ text: String, _ color: UInt32) -> String { "t:" + text + "|" + String(color, radix: 16) }

func badgeParts(_ key: String) -> (String, UInt32)? {
    guard key.hasPrefix("t:"), let bar = key.lastIndex(of: "|") else { return nil }
    let text = String(key[key.index(key.startIndex, offsetBy: 2)..<bar])
    let col = UInt32(key[key.index(after: bar)...], radix: 16) ?? 0xFF1B365D
    return (text, col)
}

/// صورة الشارة النصية (بيضاء على لونها، بحواف مستديرة).
func badgeImage(_ key: String) -> UIImage? {
    guard let (text, col) = badgeParts(key) else { return nil }
    let font = UIFont.systemFont(ofSize: 120, weight: .bold)
    let tw = (text as NSString).size(withAttributes: [.font: font]).width
    let size = CGSize(width: max(200, tw + 120), height: 200)
    return UIGraphicsImageRenderer(size: size).image { _ in
        UIColor(argb: col).setFill()
        UIBezierPath(roundedRect: CGRect(x: 6, y: 6, width: size.width - 12, height: size.height - 12), cornerRadius: 60).fill()
        let a: [NSAttributedString.Key: Any] = [.font: font, .foregroundColor: UIColor.white]
        let ts = (text as NSString).size(withAttributes: a)
        (text as NSString).draw(at: CGPoint(x: (size.width - ts.width) / 2, y: (size.height - ts.height) / 2), withAttributes: a)
    }
}

/// أقسام درج ملصقات الصفحة: المجموعات المرسومة (والدراسة تتبعها رموزها)، ثم التنبيهات والرموز.
var StickerCategories: [StickerArt.Group] {
    func emoji(_ s: String) -> [String] { s.split(separator: " ").map(String.init) }
    let drawn = StickerArt.groups.map { g in
        g.id == "study" ? StickerArt.Group(id: g.id, title: g.title, keys: g.keys + emoji("📚 ✏️ 📝 📌 📎 🗂️ ⏰ 💡 ❓ ✅ ❌ ⚠️ 🎯 🔖 🧠 📊 📅 🏆 ⭐ 🔥")) : g
    }
    return drawn + [
        StickerArt.Group(id: "labels", title: L("تنبيهات", "Labels"), keys: [
            badgeKey(L("مهم", "Important"), 0xFFD9467A), badgeKey(L("امتحان", "Exam"), 0xFF2F6FDB),
            badgeKey(L("راجع", "Review"), 0xFFE08A1E), badgeKey(L("سؤال", "Question"), 0xFF6D4AC2),
            badgeKey(L("تعريف", "Definition"), 0xFF0F766E), badgeKey(L("قاعدة", "Rule"), 0xFF1B365D),
            badgeKey(L("مثال", "Example"), 0xFF2E9D6B), badgeKey(L("ملاحظة", "Note"), 0xFF8C6A1F),
            badgeKey(L("احفظ", "Memorize"), 0xFFB4232A), badgeKey("✓ " + L("تم", "Done"), 0xFF1F7A4D),
            badgeKey("!!", 0xFFB4232A), badgeKey("?", 0xFF6D4AC2)
        ]),
        StickerArt.Group(id: "science", title: L("علوم", "Science"), keys: emoji("🧪 🧬 🦠 🔬 🫀 🫁 🦷 🦴 💊 💉 🩺 ⚗️ 🌡️ 🧫 🩸 👁️ ⚛️ 🧲 🌍")),
        StickerArt.Group(id: "faces", title: L("وجوه", "Faces"), keys: emoji("😀 😅 😴 🤯 🥳 😎 🤔 😭 😍 🙃 👍 👏 🙏 💪 ❤️ 💯"))
    ]
}
