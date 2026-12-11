import Foundation

/// حساب الألوان كأرقام 0xAARRGGBB (بلا UIKit، فيُختبر خارج iOS أيضًا).
/// منه تُشتق ألوان الواجهة كلها من لون واحد ثابت.
enum ColorMath {
    static func channels(_ c: UInt32) -> (r: Double, g: Double, b: Double) {
        (Double((c >> 16) & 0xFF) / 255, Double((c >> 8) & 0xFF) / 255, Double(c & 0xFF) / 255)
    }

    static func pack(_ r: Double, _ g: Double, _ b: Double) -> UInt32 {
        func q(_ v: Double) -> UInt32 { UInt32(max(0, min(255, (v * 255).rounded()))) }
        return 0xFF00_0000 | (q(r) << 16) | (q(g) << 8) | q(b)
    }

    /// مزج خطي بين لونين (t = 0 يعطي a، و1 يعطي b).
    static func lerp(_ a: UInt32, _ b: UInt32, _ t: Double) -> UInt32 {
        let x = channels(a), y = channels(b)
        return pack(x.r + (y.r - x.r) * t, x.g + (y.g - x.g) * t, x.b + (y.b - x.b) * t)
    }

    /// الإضاءة النسبية بتعريف WCAG (بعد إزالة جاما sRGB).
    static func luminance(_ c: UInt32) -> Double {
        func lin(_ v: Double) -> Double { v <= 0.04045 ? v / 12.92 : pow((v + 0.055) / 1.055, 2.4) }
        let x = channels(c)
        return 0.2126 * lin(x.r) + 0.7152 * lin(x.g) + 0.0722 * lin(x.b)
    }

    /// تباين WCAG بين لونين (1...21).
    static func contrast(_ a: UInt32, _ b: UInt32) -> Double {
        let la = luminance(a), lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    /// أسود أو أبيض، أيهما أوضح فوق هذا اللون.
    static func bestOn(_ bg: UInt32) -> UInt32 {
        contrast(0xFF00_0000, bg) >= contrast(0xFFFF_FFFF, bg) ? 0xFF00_0000 : 0xFFFF_FFFF
    }

    /// يعتّم اللون أو يفتّحه تدريجيًا حتى يبلغ التباين المطلوب مع الخلفية.
    static func fixContrast(_ c: UInt32, on bg: UInt32, min: Double) -> UInt32 {
        if contrast(c, bg) >= min { return c }
        let target: UInt32 = luminance(bg) > 0.5 ? 0xFF00_0000 : 0xFFFF_FFFF
        for i in 1...20 {
            let r = lerp(c, target, Double(i) * 0.05)
            if contrast(r, bg) >= min { return r }
        }
        return target
    }
}

/// ألوان الواجهة المشتقة من لون الأشرطة. كلها أرقام ARGB.
struct SchemeHex {
    /// شريط التبويبات وبطاقة الأدوات، ونسخة أغمق منه لخلفية شريط التبويبات.
    let deep, rail: UInt32
    /// لون للنص والأيقونات على الأسطح الفاتحة (تباين 4.5:1).
    let strong: UInt32
    let soft, raised, line, drawer, desk: UInt32
    let textPri, textSec: UInt32
    /// الأيقونات والنص فوق اللون الأساسي.
    let onDeep, onDeepMuted: UInt32
    /// خلفية الأداة المختارة (شريحة بيضاء)، وخلفية أفتح للعناصر المضغوطة، وخط الفواصل على الشريط.
    let chip, sel, chromeLine: UInt32

    /// هوية هامش: أزرق #1265DB، أيقونات بيضاء، نص #111111.
    static let hamish: SchemeHex = {
        let bar: UInt32 = 0xFF12_65DB, white: UInt32 = 0xFFFF_FFFF, black: UInt32 = 0xFF00_0000
        let text: UInt32 = 0xFF11_1111
        func mix(_ t: Double, _ to: UInt32 = white) -> UInt32 { ColorMath.lerp(bar, to, t) }
        let soft = mix(0.88)
        return SchemeHex(
            deep: bar, rail: mix(0.4, black),
            strong: ColorMath.fixContrast(bar, on: soft, min: 4.5),
            soft: soft, raised: mix(0.93), line: mix(0.75), drawer: mix(0.84), desk: mix(0.9),
            textPri: text,
            textSec: ColorMath.fixContrast(ColorMath.lerp(text, white, 0.35), on: 0xFFF5_F7F8, min: 4.5),
            onDeep: white, onDeepMuted: ColorMath.lerp(white, bar, 0.25),
            chip: white, sel: mix(0.16), chromeLine: mix(0.25, black)
        )
    }()
}
