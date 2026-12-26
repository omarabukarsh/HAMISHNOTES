import Foundation
import CoreGraphics

/// عنصر XML خفيف (مثل org.w3c.dom.Element في أندرويد): الاسم المحلي والخصائص والأبناء والنص.
final class XEl {
    let name: String
    /// (الاسم المحلي، له بادئة نطاق؟، القيمة)
    var attrs: [(String, Bool, String)]
    var kids: [XEl] = []
    var text = ""

    init(_ name: String, _ attrs: [(String, Bool, String)] = []) {
        self.name = name
        self.attrs = attrs
    }

    func kid(_ n: String) -> XEl? { kids.first { $0.name == n } }
    func kidsNamed(_ n: String) -> [XEl] { kids.filter { $0.name == n } }

    func attr(_ n: String) -> String? {
        for a in attrs where a.0 == n { return a.2 }
        return nil
    }

    /// خاصية علاقة (r:id، r:embed…): لها بادئة نطاق، بخلاف id العادي.
    func rid(_ n: String) -> String? {
        for a in attrs where a.0 == n && a.1 { return a.2 }
        return nil
    }

    func num(_ n: String) -> CGFloat? { attr(n).flatMap { Double($0) }.map { CGFloat($0) } }

    var attrMap: [String: String] {
        var m: [String: String] = [:]
        for a in attrs { m[a.0] = a.2 }
        return m
    }

    /// النص كله (مع الأبناء)، مثل textContent.
    var textContent: String {
        if kids.isEmpty { return text }
        return text + kids.map { $0.textContent }.joined()
    }

    /// كل العناصر المتفرعة بهذا الاسم (بالترتيب).
    func descendants(_ n: String) -> [XEl] {
        var out: [XEl] = []
        for k in kids {
            if k.name == n { out.append(k) }
            out += k.descendants(n)
        }
        return out
    }
}

/// يقرأ XML إلى شجرة XEl. الأسماء محلية (بلا البادئة)، ولا تُحمَّل كيانات خارجية.
final class XParser: NSObject, XMLParserDelegate {
    private var stack: [XEl] = []
    private var root: XEl?

    static func parse(_ data: Data) -> XEl? {
        let p = XMLParser(data: data)
        p.shouldProcessNamespaces = false
        p.shouldResolveExternalEntities = false
        let d = XParser()
        p.delegate = d
        guard p.parse() || d.root != nil else { return nil }
        return d.root
    }

    private static func local(_ q: String) -> (String, Bool) {
        if let i = q.lastIndex(of: ":") { return (String(q[q.index(after: i)...]), true) }
        return (q, false)
    }

    func parser(_ parser: XMLParser, didStartElement elementName: String, namespaceURI: String?, qualifiedName qName: String?, attributes attributeDict: [String: String] = [:]) {
        var attrs: [(String, Bool, String)] = []
        for (k, v) in attributeDict where !k.hasPrefix("xmlns") {
            let (l, ns) = XParser.local(k)
            attrs.append((l, ns, v))
        }
        let e = XEl(XParser.local(elementName).0, attrs)
        if let top = stack.last { top.kids.append(e) } else { root = e }
        stack.append(e)
    }

    func parser(_ parser: XMLParser, didEndElement elementName: String, namespaceURI: String?, qualifiedName qName: String?) {
        _ = stack.popLast()
    }

    func parser(_ parser: XMLParser, foundCharacters string: String) {
        stack.last?.text += string
    }

    func parser(_ parser: XMLParser, foundCDATA CDATABlock: Data) {
        if let s = String(data: CDATABlock, encoding: .utf8) { stack.last?.text += s }
    }
}

// ---------------------------------------------------------------- الألوان (ARGB كما في أندرويد)

typealias ARGB = UInt32

enum OColor {
    static let black: ARGB = 0xFF000000
    static let white: ARGB = 0xFFFFFFFF
    static let transparent: ARGB = 0

    static func a(_ c: ARGB) -> Int { Int((c >> 24) & 0xFF) }
    static func r(_ c: ARGB) -> Int { Int((c >> 16) & 0xFF) }
    static func g(_ c: ARGB) -> Int { Int((c >> 8) & 0xFF) }
    static func b(_ c: ARGB) -> Int { Int(c & 0xFF) }

    static func argb(_ a: Int, _ r: Int, _ g: Int, _ b: Int) -> ARGB {
        func cl(_ v: Int) -> UInt32 { UInt32(max(0, min(255, v))) }
        return cl(a) << 24 | cl(r) << 16 | cl(g) << 8 | cl(b)
    }
    static func rgb(_ r: Int, _ g: Int, _ b: Int) -> ARGB { argb(255, r, g, b) }

    static func cg(_ c: ARGB) -> CGColor {
        CGColor(srgbRed: CGFloat(r(c)) / 255, green: CGFloat(g(c)) / 255, blue: CGFloat(b(c)) / 255, alpha: CGFloat(a(c)) / 255)
    }

    static func parseHex(_ s: String?) -> ARGB? {
        guard let s = s, s.count == 6, let v = UInt32(s, radix: 16) else { return nil }
        return 0xFF000000 | v
    }

    static func preset(_ name: String?) -> ARGB {
        switch name?.lowercased() {
        case "white": return white
        case "red": return rgb(255, 0, 0)
        case "green": return rgb(0, 128, 0)
        case "blue": return rgb(0, 0, 255)
        case "yellow": return rgb(255, 255, 0)
        case "gray", "grey": return rgb(136, 136, 136)
        case "orange": return rgb(255, 165, 0)
        case "purple": return rgb(128, 0, 128)
        default: return black
        }
    }

    static func mapRgb(_ c: ARGB, _ f: (Int) -> CGFloat) -> ARGB {
        argb(a(c), Int(f(r(c)).rounded()), Int(f(g(c)).rounded()), Int(f(b(c)).rounded()))
    }

    static func toLinear(_ ch: Int) -> CGFloat {
        let c = CGFloat(ch) / 255
        return c <= 0.04045 ? c / 12.92 : pow((c + 0.055) / 1.055, 2.4)
    }

    static func toSrgb(_ l0: CGFloat) -> CGFloat {
        let l = max(0, min(1, l0))
        let c = l <= 0.0031308 ? l * 12.92 : 1.055 * pow(l, 1 / 2.4) - 0.055
        return c * 255
    }

    /// h بوحدة السدس (0..6).
    static func rgbToHsl(_ c: ARGB) -> [CGFloat] {
        let r = CGFloat(OColor.r(c)) / 255, g = CGFloat(OColor.g(c)) / 255, b = CGFloat(OColor.b(c)) / 255
        let mx = max(r, g, b), mn = min(r, g, b)
        let l = (mx + mn) / 2
        if mx == mn { return [0, 0, l] }
        let d = mx - mn
        let s = l > 0.5 ? d / (2 - mx - mn) : d / (mx + mn)
        let h: CGFloat
        if mx == r { h = (g - b) / d + (g < b ? 6 : 0) } else if mx == g { h = (b - r) / d + 2 } else { h = (r - g) / d + 4 }
        return [h, s, l]
    }

    static func hslToRgb(_ hsl: [CGFloat]) -> ARGB {
        let h = hsl[0] / 6, s = hsl[1], l = hsl[2]
        if s == 0 { let v = Int((l * 255).rounded()); return rgb(v, v, v) }
        let q = l < 0.5 ? l * (1 + s) : l + s - l * s
        let p = 2 * l - q
        func hue(_ t0: CGFloat) -> CGFloat {
            var t = t0
            if t < 0 { t += 1 }
            if t > 1 { t -= 1 }
            if t < 1.0 / 6 { return p + (q - p) * 6 * t }
            if t < 0.5 { return q }
            if t < 2.0 / 3 { return p + (q - p) * (2.0 / 3 - t) * 6 }
            return p
        }
        return rgb(Int((hue(h + 1.0 / 3) * 255).rounded()), Int((hue(h) * 255).rounded()), Int((hue(h - 1.0 / 3) * 255).rounded()))
    }

    static func modHsl(_ c: ARGB, _ f: (inout [CGFloat]) -> Void) -> ARGB {
        var hsl = rgbToHsl(c)
        f(&hsl)
        return (hslToRgb(hsl) & 0x00FFFFFF) | (c & 0xFF000000)
    }

    static func withAlpha(_ c: ARGB, _ alpha: Int) -> ARGB { (c & 0x00FFFFFF) | (UInt32(max(0, min(255, alpha))) << 24) }
}
