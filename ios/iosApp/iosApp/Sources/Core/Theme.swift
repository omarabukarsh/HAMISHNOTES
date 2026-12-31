import SwiftUI
import UIKit

/// الثيم المختار. navy = داكن فاخر (افتراضي)، light = فاتح كلاسيكي.
/// الأيقونات والخطوط والذهبي نفسها في الثيمين؛ تتغير ألوان الأشرطة والخلفيات فقط.
enum AppTheme: String, Codable { case navy, light }

enum ThemeState {
    static var theme: AppTheme = .navy
    static var light: Bool { theme == .light }
}

extension Color {
    /// لون من 0xAARRGGBB أو 0xRRGGBB.
    init(hex: UInt32) {
        let a: Double = hex > 0xFFFFFF ? Double((hex >> 24) & 0xFF) / 255 : 1
        self.init(.sRGB,
                  red: Double((hex >> 16) & 0xFF) / 255,
                  green: Double((hex >> 8) & 0xFF) / 255,
                  blue: Double(hex & 0xFF) / 255,
                  opacity: a)
    }

    /// ARGB كرقم (للحفظ).
    var argb: UInt32 {
        let c = UIColor(self)
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        c.getRed(&r, green: &g, blue: &b, alpha: &a)
        func q(_ v: CGFloat) -> UInt32 { UInt32(max(0, min(255, (v * 255).rounded()))) }
        return (q(a) << 24) | (q(r) << 16) | (q(g) << 8) | q(b)
    }

    var luminance: Double {
        let c = UIColor(self)
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        c.getRed(&r, green: &g, blue: &b, alpha: &a)
        return 0.2126 * Double(r) + 0.7152 * Double(g) + 0.0722 * Double(b)
    }
}

extension UIColor {
    convenience init(argb: UInt32) {
        let a: CGFloat = argb > 0xFFFFFF ? CGFloat((argb >> 24) & 0xFF) / 255 : 1
        self.init(red: CGFloat((argb >> 16) & 0xFF) / 255,
                  green: CGFloat((argb >> 8) & 0xFF) / 255,
                  blue: CGFloat(argb & 0xFF) / 255,
                  alpha: a)
    }

    var argb: UInt32 { Color(self).argb }
}

/// لون التمييز على الصفحة (Exporter.markColor في أندرويد): مزج مع الأبيض، ويُرسم بمزج «ضرب».
func markColor(_ argb: UInt32, strong: Bool = false) -> UIColor {
    let k: CGFloat = strong ? 0.9 : 0.55
    let c = UIColor(argb: argb)
    var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
    c.getRed(&r, green: &g, blue: &b, alpha: &a)
    return UIColor(red: 1 - k + k * r, green: 1 - k + k * g, blue: 1 - k + k * b, alpha: 1)
}

/// ألوان الواجهة المشتقة (SchemeHex) كألوان SwiftUI.
enum Scheme {
    static let hex = SchemeHex.hamish
    static let deep = Color(hex: hex.deep), rail = Color(hex: hex.rail), strong = Color(hex: hex.strong)
    static let soft = Color(hex: hex.soft), raised = Color(hex: hex.raised), line = Color(hex: hex.line)
    static let drawer = Color(hex: hex.drawer), desk = Color(hex: hex.desk)
    static let textPri = Color(hex: hex.textPri), textSec = Color(hex: hex.textSec)
    static let onDeep = Color(hex: hex.onDeep), onDeepMuted = Color(hex: hex.onDeepMuted)
    static let chip = Color(hex: hex.chip), onChip = Color(hex: ColorMath.bestOn(hex.chip))
    static let sel = Color(hex: hex.sel), chromeLine = Color(hex: hex.chromeLine)
}

/// هوية هامش: أزرق #1265DB للأشرطة والتبويبات بأيقونات بيضاء، ونص #111111.
/// الأشرطة العائمة فوق الصفحة بيضاء في الفاتح وفحمية في الداكن.
enum Palette {
    private static var dk: Bool { !ThemeState.light }
    /// تعبئة عليها نص أبيض (أزرار، شارات).
    static var navy: Color { dk ? Scheme.sel : Scheme.deep }
    /// نص وأيقونات بلون الهوية على الأسطح (يبقى مقروءًا في الداكن).
    static var navyText: Color { dk ? Scheme.chip : Scheme.strong }
    static var ink: Color { ThemeState.light ? Scheme.deep : Color(hex: 0xFF000000) }
    static var spine: Color { ThemeState.light ? Scheme.soft : Color(hex: 0xFF0A0A0A) }
    static var inkRaised: Color { ThemeState.light ? Scheme.raised : Color(hex: 0xFF1C1C1C) }
    static var inkLine: Color { ThemeState.light ? Scheme.line : Color(hex: 0xFF262626) }
    static var navySoft: Color { dk ? Color(hex: ColorMath.lerp(Scheme.hex.rail, 0xFFFF_FFFF, 0.14)) : Scheme.soft }

    /// لون التمييز (كان ذهبيًا): أزرق الهوية.
    static var gold: Color { dk ? Color(hex: 0xFF4D8EF5) : Color(hex: 0xFF1265DB) }
    static var goldDeep: Color { dk ? Color(hex: 0xFF7FB0FF) : Color(hex: 0xFF0E52B4) }
    static var goldSoft: Color { dk ? Color(hex: 0xFF12264A) : Color(hex: 0xFFE3EDFC) }

    static var background: Color { ThemeState.light ? Color(hex: 0xFFF5F7F8) : Color(hex: 0xFF15171C) }
    /// سطح النوافذ والبطاقات (الإعدادات، الأدراج، القوائم): أبيض مائل للرمادي في الفاتح، فحمي في الداكن.
    static var surface: Color { dk ? Color(hex: 0xFF1E2128) : Color(hex: 0xFFFAFBFC) }
    static var ivory: Color { dk ? Color(hex: 0xFF1A1D23) : Color(hex: 0xFFFCFBF4) }
    static var drawerBg: Color { dk ? Color(hex: 0xFF17191E) : Scheme.drawer }
    static var divider: Color { dk ? Color(hex: 0xFF30343D) : Scheme.line }

    /// مكتب القراءة: يُظهر بياض الصفحات.
    static var desk: Color { ThemeState.light ? Scheme.desk : Color(hex: 0xFFDCE1E8) }
    static var tabRail: Color { Scheme.rail }
    static var tabIdle: Color { ThemeState.light ? Color(hex: 0xFFB9C4D3) : Color(hex: 0xFF1F1F1F) }

    static var textPrimary: Color { dk ? Color(hex: 0xFFE8EAEF) : Scheme.textPri }
    static var textSecondary: Color { dk ? Color(hex: 0xFF9AA3B2) : Scheme.textSec }
    static var onInk: Color { ThemeState.light ? Scheme.onDeep : Color(hex: 0xFFF2F2F2) }
    static var onInkMuted: Color { ThemeState.light ? Scheme.onDeepMuted : Color(hex: 0xFF9A9A9A) }

    static let danger = Color(hex: 0xFFB3261E)
    /// الخط المنقّط تحت رقم مشكوك في قراءته.
    static var doubt: Color { ThemeState.light ? Color(hex: 0xFFB45309) : Color(hex: 0xFFF5B041) }
    /// الحذف على الأشرطة العائمة: الأحمر الداكن لا يُقرأ على الفحمي، فيُفتَّح في الداكن.
    static var ctxDanger: Color { ThemeState.light ? danger : Color(hex: 0xFFFF8A80) }

    // واجهة المحرر (التبويبات وبطاقة الأدوات): أزرق الهوية في المظهرين، بأيقونات بيضاء
    static var chromeBg: Color { Scheme.deep }
    static var chromeFg: Color { Scheme.onDeep }
    static var chromeMuted: Color { Scheme.onDeepMuted }
    /// تمييز على الشريط الأزرق (نص «اقرأ الكل»، أيقونة مفعّلة): أبيض.
    static var chromeAccent: Color { Scheme.chip }
    /// الأداة المختارة: شريحة بيضاء بأيقونة داكنة.
    static var chromeChip: Color { Scheme.chip }
    static var chromeOnChip: Color { Scheme.onChip }
    /// خلفية حقل أو عنصر مضغوط على الشريط (أفتح قليلًا من الأزرق).
    static var chromeSel: Color { Scheme.sel }
    static var chromeLine: Color { Scheme.chromeLine }
    /// شريط التبويبات خلف التبويب النشط.
    static var chromeRail: Color { Scheme.rail }
    static var readerDesk: Color { ThemeState.light ? desk : Color(hex: 0xFF121212) }

    // الأشرطة العائمة فوق الصفحة (القلم، الأشكال، الملاحظات، الشريط اللاصق، الإدراج، التراجع):
    // بيضاء بأيقونات سوداء في الفاتح، وفحمية بأيقونات بيضاء في الداكن
    static var barBg: Color { ThemeState.light ? .white : Color(hex: 0xFF1C1C1C) }
    static var barFg: Color { ThemeState.light ? Color(hex: 0xFF111111) : Color(hex: 0xFFF2F2F2) }
    static var barMuted: Color { ThemeState.light ? Color(hex: 0xFF3A3A3A) : Color(hex: 0xFFC8C8C8) }
    static var barLine: Color { ThemeState.light ? Color(hex: 0xFFD5D8DD) : Color(hex: 0xFF333333) }
    /// الأداة المختارة في الأشرطة العائمة: سوداء بأيقونة بيضاء في الفاتح (الشريحة البيضاء لا تظهر على الأبيض)، وبيضاء في الداكن.
    static var barChip: Color { ThemeState.light ? Color(hex: 0xFF111111) : Scheme.chip }
    static var barOnChip: Color { ThemeState.light ? .white : Scheme.onChip }
    /// القلم المفضل النشط: رمادي هادئ كي يبقى لون القلم نفسه ظاهرًا.
    static var barPresetChip: Color { ThemeState.light ? Color(hex: 0xFFE6E8EC) : Color(hex: 0xFF3A3A3A) }
}

/// ألوان المكتبة: فاتح بأزرق الهوية، أو داكن أسود تمامًا (يوفّر البطارية في شاشات OLED).
enum Lib {
    private static var L: Bool { ThemeState.light }
    static var bg: Color { L ? Color(hex: 0xFFF5F7F8) : Color(hex: 0xFF000000) }
    static var side: Color { L ? Scheme.soft : Color(hex: 0xFF0A0A0A) }
    static var card: Color { L ? Color(hex: 0xFFFAFBFC) : Color(hex: 0xFF141414) }
    static var text: Color { L ? Scheme.textPri : Color(hex: 0xFFF2F2F2) }
    static var muted: Color { L ? Scheme.textSec : Color(hex: 0xFF9A9A9A) }
    static var line: Color { L ? Scheme.line : Color(hex: 0xFF262626) }
    /// خطوط الفصل في المكتبة: أفتح من line ليلًا حتى تظهر على الأسود.
    static var rule: Color { L ? Scheme.line : Color(hex: 0xFF404046) }
    /// العنصر المختار في القائمة الجانبية: أغمق قليلًا من لون القائمة نفسها.
    static var sideSelected: Color { L ? Color(hex: ColorMath.lerp(Scheme.hex.soft, 0xFF1265DB, 0.125)) : accentSoft }
    static var accent: Color { L ? Color(hex: 0xFF1265DB) : Color(hex: 0xFF4D8EF5) }
    static var accentDeep: Color { L ? Scheme.strong : Color(hex: 0xFF7FB0FF) }
    static var accentSoft: Color { L ? Scheme.soft : Color(hex: 0xFF12264A) }
    static var resume: Color { L ? Scheme.raised : Color(hex: 0xFF0C1626) }
    /// الزر الرئيسي الداكن (في الوضع الداكن يصبح فاتحًا).
    static var strong: Color { L ? Scheme.strong : Color(hex: 0xFFF2F2F2) }
    static var onStrong: Color { L ? .white : Color(hex: 0xFF000000) }
    static let exam = Color(hex: 0xFFB0413E)
    /// شارة الامتحان: قريب (أسبوع أو أقل) وبعيد.
    static var examSoon: Color { L ? Color(hex: 0xFFFBDCDC) : Color(hex: 0xFF4A2023) }
    static var examSoonText: Color { L ? Color(hex: 0xFFA32626) : Color(hex: 0xFFF2A6A6) }
    static var examFar: Color { L ? .white.opacity(0.75) : Color(hex: 0xFF212327) }
    static var examFarText: Color { L ? Color(hex: 0xFF4A5160) : Color(hex: 0xFFB9BCC2) }
    /// اسم الموضوع على بطاقة محددة.
    static var chipSelected: Color { L ? sideSelected : Color(hex: 0xFF24406E) }
    static var iconBlue: Color { L ? Scheme.sel : Color(hex: 0xFF8FA8D6) }
    static var study: Color { L ? Scheme.raised : Color(hex: 0xFF10141C) }
    static let cover = Color(hex: 0xFF2F4B7C)
}

/// ألوان شاشات Premium.
enum Pw {
    static let gold = Color(hex: 0xFF4D8EF5)
    static let goldDeep = Color(hex: 0xFF0E52B4)
    static let ink = Color(hex: 0xFF1E2A44)
    static let muted = Color(hex: 0xFF6B7280)
    static let line = Color(hex: 0xFFDCE6F5)
    static let goldButton = LinearGradient(colors: [Color(hex: 0xFF3B86F5), Color(hex: 0xFF1265DB)], startPoint: .leading, endPoint: .trailing)
}

let CardTeal = Color(hex: 0xFF0F766E)

/// الخط: Almarai لكل التطبيق (عربي ولاتيني بتصميم واحد)، وCaveat للعبارات اليدوية.
enum Fonts {
    /// حجم النص الذي يختاره المستخدم.
    static var scale: CGFloat = 1
    /// شاشة iPad (1376×1032 نقطة) أوسع من الجهاز اللوحي في أندرويد (1280×800):
    /// نكبّر النص بنفس النسبة فتبدو الواجهة بنفس تناسبها.
    static let base: CGFloat = 1.08

    static func sans(_ size: CGFloat, _ weight: Font.Weight = .regular) -> Font {
        .custom(name(for: weight), size: size * scale * base)
    }

    /// العناوين وأسماء المستندات.
    static func display(_ size: CGFloat, bold: Bool = true) -> Font {
        .custom(bold ? "Almarai-ExtraBold" : "Almarai-Bold", size: size * scale * base)
    }

    static func script(_ size: CGFloat) -> Font { .custom("Caveat-Medium", size: size * scale * base) }

    static func name(for weight: Font.Weight) -> String {
        switch weight {
        case .light, .thin, .ultraLight: return "Almarai-Light"
        case .medium, .semibold, .bold: return "Almarai-Bold"
        case .heavy, .black: return "Almarai-ExtraBold"
        default: return "Almarai-Regular"
        }
    }

    static func ui(_ size: CGFloat, bold: Bool = false) -> UIFont {
        UIFont(name: bold ? "Almarai-Bold" : "Almarai-Regular", size: size) ?? .systemFont(ofSize: size, weight: bold ? .bold : .regular)
    }
}

extension View {
    /// نص بخط Almarai.
    func sans(_ size: CGFloat, _ weight: Font.Weight = .regular, _ color: Color? = nil) -> some View {
        self.font(Fonts.sans(size, weight)).foregroundColor(color)
    }
}

/// انضغاط خفيف عند اللمس لكل الأزرار.
struct PressScale: ButtonStyle {
    var scale: CGFloat = 0.95
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? scale : 1)
            .animation(Motion.press, value: configuration.isPressed)
    }
}

/// حركات التطبيق كلها من هنا، بنفس قيم Motion.kt في أندرويد:
/// الدخول 300ms بمنحنى FastOutSlowIn، والخروج أسرع (200ms)، والنوابض بنفس الصلابة والتخميد.
/// (نابض أندرويد stiffness/damping يقابله response = 2π/√stiffness و dampingFraction = damping)
enum Motion {
    /// FastOutSlowInEasing
    static func std(_ d: Double) -> Animation { .timingCurve(0.4, 0, 0.2, 1, duration: d) }
    /// FastOutLinearInEasing (للإغلاق)
    static func acc(_ d: Double) -> Animation { .timingCurve(0.4, 0, 1, 1, duration: d) }

    static let enter = std(0.30)
    static let exit = acc(0.20)
    /// انزلاق التبويبات والقائمة الجانبية.
    static let slide = std(0.25)
    /// نابض النمو: damping 0.82، stiffness 420
    static let grow = Animation.spring(response: 0.307, dampingFraction: 0.82)
    /// النافذة الخارجة من اللمسة: damping 0.78، stiffness 320
    static let origin = Animation.spring(response: 0.351, dampingFraction: 0.78)
    /// ضغط الزر: damping 0.55، stiffness 700
    static let press = Animation.spring(response: 0.237, dampingFraction: 0.55)
    /// spring() الافتراضي في أندرويد (stiffness 1500، بلا ارتداد)
    static let segment = Animation.spring(response: 0.162, dampingFraction: 1)
    /// AnimatedVisibility الافتراضي (StiffnessMediumLow، بلا ارتداد)
    static let soft = Animation.spring(response: 0.314, dampingFraction: 1)
    /// إزاحة المستند والأشرطة بجانب الأدراج
    static let shift = std(0.24)
}
