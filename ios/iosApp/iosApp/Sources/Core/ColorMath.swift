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

    /// مزج بين لونين (t = 0 يعطي a، و1 يعطي b) في فضاء Oklab، كما تفعل lerp في Compose (أندرويد)،
    /// فتخرج الألوان المشتقة (الكحلي الأغمق، الأزرق الفاتح، المكتب...) مطابقة لنسخة أندرويد.
    static func lerp(_ a: UInt32, _ b: UInt32, _ t: Double) -> UInt32 {
        let x = oklab(a), y = oklab(b)
        return fromOklab(x.0 + (y.0 - x.0) * t, x.1 + (y.1 - x.1) * t, x.2 + (y.2 - x.2) * t)
    }

    private static func toLinear(_ v: Double) -> Double { v <= 0.04045 ? v / 12.92 : pow((v + 0.055) / 1.055, 2.4) }
    private static func toSRGB(_ v: Double) -> Double { v <= 0.0031308 ? 12.92 * v : 1.055 * pow(v, 1 / 2.4) - 0.055 }

    static func oklab(_ c: UInt32) -> (Double, Double, Double) {
        let ch = channels(c)
        let r = toLinear(ch.r), g = toLinear(ch.g), b = toLinear(ch.b)
        let l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        let m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        let s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        return (0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
                1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
                0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s)
    }

    static func fromOklab(_ L: Double, _ A: Double, _ B: Double) -> UInt32 {
        let l1 = L + 0.3963377774 * A + 0.2158037573 * B
        let m1 = L - 0.1055613458 * A - 0.0638541728 * B
        let s1 = L - 0.0894841775 * A - 1.2914855480 * B
        let l = l1 * l1 * l1, m = m1 * m1 * m1, s = s1 * s1 * s1
        let r = 4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s
        let g = -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s
        let b = -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s
        return pack(toSRGB(max(0, r)), toSRGB(max(0, g)), toSRGB(max(0, b)))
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
