import Foundation

/// يحوّل معادلة LaTeX (ناتج نموذج المعادلات) إلى سطر رموز عادية يُقرأ في الملخص: \frac{a}{b} ← a/b و x^{2} ← x².
enum LatexText {
    private static func table(_ s: String) -> [String: String] {
        let w = s.components(separatedBy: " ")
        var out: [String: String] = [:]
        for i in stride(from: 0, to: w.count - 1, by: 2) { out[w[i]] = w[i + 1] }
        return out
    }

    fileprivate static let symbols = table("alpha α beta β gamma γ delta δ epsilon ε varepsilon ε zeta ζ eta η theta θ vartheta θ iota ι kappa κ lambda λ mu μ nu ν xi ξ pi π rho ρ sigma σ tau τ upsilon υ phi φ varphi φ chi χ psi ψ omega ω Gamma Γ Delta Δ Theta Θ Lambda Λ Xi Ξ Pi Π Sigma Σ Phi Φ Psi Ψ Omega Ω infty ∞ partial ∂ nabla ∇ hbar ℏ ell ℓ degree ° circ ° prime ′ forall ∀ exists ∃ emptyset ∅ varnothing ∅ angle ∠ ldots … cdots ⋯ dots … vdots ⋮ ddots ⋱ int ∫ iint ∬ iiint ∭ oint ∮ sum Σ prod ∏ perp ⊥ triangle △ bot ⊥ top ⊤ aleph ℵ Re ℜ Im ℑ")
    fileprivate static let operators = table("pm ± mp ∓ times × div ÷ cdot · ast * star ⋆ le ≤ leq ≤ leqslant ≤ ge ≥ geq ≥ geqslant ≥ ne ≠ neq ≠ approx ≈ equiv ≡ sim ~ simeq ≃ cong ≅ propto ∝ ll ≪ gg ≫ to → rightarrow → longrightarrow → leftarrow ← leftrightarrow ↔ Rightarrow ⇒ Longrightarrow ⇒ Leftarrow ⇐ Leftrightarrow ⇔ iff ⇔ implies ⇒ mapsto ↦ rightleftharpoons ⇌ uparrow ↑ downarrow ↓ in ∈ notin ∉ subset ⊂ subseteq ⊆ supset ⊃ cup ∪ cap ∩ land ∧ wedge ∧ lor ∨ vee ∨ oplus ⊕ otimes ⊗ mid | parallel ∥")
    fileprivate static let functions: Set<String> = [
        "sin", "cos", "tan", "cot", "sec", "csc", "arcsin", "arccos", "arctan", "sinh", "cosh", "tanh", "log", "ln", "lg", "exp",
        "lim", "max", "min", "sup", "inf", "det", "dim", "ker", "gcd", "arg", "deg", "Pr"
    ]
    fileprivate static let accents: [String: String] = [
        "bar": "\u{0304}", "overline": "\u{0304}", "hat": "\u{0302}", "widehat": "\u{0302}", "tilde": "\u{0303}", "widetilde": "\u{0303}",
        "dot": "\u{0307}", "ddot": "\u{0308}", "vec": "\u{20D7}", "overrightarrow": "\u{20D7}"
    ]
    fileprivate static let big: Set<String> = ["int", "iint", "iiint", "oint", "sum", "prod"]
    fileprivate static let texts: Set<String> = ["mathrm", "text", "textrm", "mathbf", "mathit", "textbf", "mathsf", "mbox", "boldsymbol", "mathcal", "mathbb", "bf", "rm"]
    fileprivate static let sizes: Set<String> = ["left", "right", "big", "Big", "bigl", "bigr", "Bigl", "Bigr", "bigg", "Bigg"]
    fileprivate static let spaces: Set<String> = [",", ";", ":", " ", "quad", "qquad", "enspace", "thinspace"]
    fileprivate static let delims: [String: String] = [".": "", "\\{": "{", "\\}": "}", "\\|": "‖", "\\langle": "⟨", "\\rangle": "⟩", "\\lfloor": "⌊", "\\rfloor": "⌋", "\\lceil": "⌈", "\\rceil": "⌉"]
    fileprivate static let plain: [String: String] = ["langle": "⟨", "rangle": "⟩", "lfloor": "⌊", "rfloor": "⌋", "{": "{", "}": "}", "%": "%", "|": "‖", "Vert": "‖", "vert": "|", "lvert": "|", "rvert": "|", "\\": "; "]

    private static func map(_ a: String, _ b: String) -> [Character: Character] { Dictionary(zip(a, b), uniquingKeysWith: { x, _ in x }) }
    private static let supTo = "⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻⁻⁼⁽⁾ᵃᵇᶜᵈᵉᶠᵍʰⁱʲᵏˡᵐⁿᵒᵖʳˢᵗᵘᵛʷˣʸᶻᵀᴬᴮᴰᴱᴳᴴᴵᴶᴷᴸᴹᴺᴼᴾᴿᵁᵂ′*°"
    private static let subTo = "₀₁₂₃₄₅₆₇₈₉₊₋₋₌₍₎ₐₑₕᵢⱼₖₗₘₙₒₚᵣₛₜᵤᵥₓᵦᵧᵨᵩᵪ"
    fileprivate static let sup = map("0123456789+-−=()abcdefghijklmnoprstuvwxyzTABDEGHIJKLMNOPRUW′*°", supTo)
    fileprivate static let sub = map("0123456789+-−=()aehijklmnoprstuvxβγρφχ", subTo)
    fileprivate static let subSet = Set(subTo)
    fileprivate static let scripts = Set(supTo + subTo)

    fileprivate static let atom = rx("√?[\\p{L}∞][\\u0300-\\u036F\\u20D7]*[" + supTo + subTo + "]*")
    private static let token = rx("\\\\[a-zA-Z]+\\*?|\\\\.|[{}^_&]|\\s+|[^\\\\{}^_&\\s]")
    private static let hollow = rx("\\[\\s*,|;\\s*,")

    /// إطار مرسوم حول المعادلة يُقرأ أحيانًا قوسًا كبيرًا يحيط بها كلها.
    private static func unframe(_ text: String) -> String {
        var s = text.trimmed()
        func n(_ c: Character) -> Int { s.filter { $0 == c }.count }
        if s.hasPrefix("{") && n("{") > n("}") { s = String(s.dropFirst()).trimmed() }
        if s.hasPrefix("[") && s.hasSuffix("]") && s.contains("=") {
            var d = 0
            for (k, c) in s.enumerated() {
                if c == "[" { d += 1 } else if c == "]" { d -= 1 }
                if d == 0 { if k == s.count - 1 { s = String(s.dropFirst().dropLast()).trimmed() }; break }
            }
        }
        return s
    }

    /// nil = الناتج لا يبدو معادلة سليمة (أقواس ناقصة أو تكرار بلا معنى)، فيبقى النص العادي.
    static func convert(_ latex: String) -> String? {
        let toks = token.matches(in: latex, range: latex.whole).map { $0.texts(latex)[0] }.filter { !$0.isBlank }
        if toks.isEmpty || toks.filter({ $0 == "{" }).count != toks.filter({ $0 == "}" }).count || looping(toks) { return nil }
        var p = LatexParser(toks)
        guard let s = try? p.all() else { return nil }
        // مصفوفة خاناتها فارغة: قراءة خاطئة لقوس أو إطار
        if s.has(hollow) { return nil }
        let t = tidy(unframe(s))
        return t.isBlank ? nil : t
    }

    /// النموذج يكرر المقطع نفسه حين لا تكون الصورة معادلة.
    private static func looping(_ t: [String]) -> Bool {
        for n in 1...12 where n < t.count {
            var run = 0
            for i in n..<t.count {
                if t[i] != t[i - n] { run = 0 } else if t[i] != "{" && t[i] != "}" { run += 1 }
                if run >= max(8, n * 3) { return true }
            }
        }
        return false
    }

    private static let rules: [(NSRegularExpression, String)] = [
        (rx("\\s+"), " "), (rx("\\( "), "("), (rx(" \\)"), ")"), (rx(" ([,;])"), "$1"), (rx("([,;])(?=\\S)"), "$1 "),
        (rx("\\[ ?(\\[[^\\[\\];]*;[^\\[\\]]*\\]) ?\\]"), "$1"), (rx("(^|[(\\[=<>≤≥≈,/→] ?)− "), "$1−"), (rx("(^|[(\\[=<>≤≥≈,/→] ?)± "), "$1±")
    ]
    private static func tidy(_ s: String) -> String { rules.reduce(s) { $0.replacing($1.0, $1.1) }.trimmed().trimEnd(",;").trimmed() }
}

private struct LatexParser {
    struct Broken: Error {}
    private let t: [String]
    private var i = 0
    private var afterMatrix = false

    init(_ t: [String]) { self.t = t }

    private func at(_ k: Int) -> String? { t.indices.contains(k) ? t[k] : nil }
    private mutating func next() throws -> String {
        guard i < t.count else { throw Broken() }
        i += 1
        return t[i - 1]
    }
    private func peek() throws -> String { guard i < t.count else { throw Broken() }; return t[i] }

    mutating func all() throws -> String {
        var s = ""
        while i < t.count { s += try item() }
        return s
    }

    private mutating func group() throws -> String {
        if try peek() != "{" { return try item() }
        i += 1
        var s = ""
        while try peek() != "}" { s += try item() }
        i += 1
        return s
    }

    /// نص حرفي بين قوسين دون معالجة: {l i m} ← lim.
    private mutating func raw() throws -> String {
        if at(i) != "{" { return "" }
        i += 1
        var depth = 1
        var s = ""
        while true {
            let x = try next()
            if x == "{" { depth += 1 } else if x == "}" {
                depth -= 1
                if depth == 0 { break }
            } else if x == "~" || x == "\\ " { s += " " } else if !x.hasPrefix("\\") { s += x } else { s += LatexText.symbols[String(x.dropFirst())] ?? "" }
        }
        return s
    }

    private func simple(_ s: String) -> Bool {
        let x = s.trimmed()
        // عنصر واحد: رقم، أو حرف مع علاماته، أو قوس كامل مع أسّه، أو جذر
        return x.allSatisfy { $0.isNumber || $0 == "." } || x.matches(LatexText.atom) || closed(x)
    }

    private func closed(_ x: String) -> Bool {
        let s = Array(x.hasPrefix("√") ? String(x.dropFirst()) : x)
        guard s.first == "(" || s.first == "[" else { return false }
        var d = 0
        for (k, c) in s.enumerated() {
            if c == "(" || c == "[" { d += 1 } else if c == ")" || c == "]" { d -= 1 }
            if d == 0 { return s[(k + 1)...].allSatisfy { LatexText.scripts.contains($0) } }
        }
        return false
    }

    /// بعد الكسر حرف أو قوس أو جذر: الكسر كله بين قوسين حتى لا يُفهم ما بعده من المقام.
    private func multiplied() -> Bool {
        var k = i
        while let x = at(k), ["\\,", "\\;", "\\:", "\\ ", "\\!", "\\quad"].contains(x) { k += 1 }
        guard let n = at(k) else { return false }
        if ["{", "(", "[", "\\left", "\\sqrt", "\\frac", "\\sum", "\\int", "\\operatorname", "\\operatorname*"].contains(n) { return true }
        if n.hasPrefix("\\") { let c = String(n.dropFirst()); return LatexText.symbols[c] != nil || LatexText.accents[c] != nil }
        return n.first!.isLetter || n.first!.isNumber
    }

    private func wrap(_ s: String) -> String { let x = s.trimmed(); return simple(x) ? x : "(\(x))" }

    private func mapAll(_ s: String, _ m: [Character: Character]) -> String? {
        let x = s.filter { $0 != " " }
        let y = x.compactMap { m[$0] }
        return x.isEmpty || y.count != x.count ? nil : String(y)
    }

    private func sup(_ s: String) -> String {
        if s.isBlank { return "" }
        let x = s.trimmed()
        return mapAll(s, LatexText.sup) ?? (simple(s) && x.count == 1 ? "^" + x : "^(\(x))")
    }

    private func sub(_ s: String) -> String {
        if s.isBlank { return "" }
        let x = s.trimmed()
        if x.allSatisfy({ LatexText.subSet.contains($0) }) { return x }
        return mapAll(s, LatexText.sub) ?? (simple(s) ? "_" + x : "_(\(x))")
    }

    /// حدود ∫ و Σ و lim: (من→إلى).
    private mutating func limits(_ op: String) throws -> String {
        var lo = "", hi = ""
        while let k = at(i), k == "_" || k == "^" || k == "\\limits" {
            i += 1
            if k == "_" { lo = try group().trimmed() } else if k == "^" { hi = try group().trimmed() }
        }
        let s: String
        if lo.isEmpty && hi.isEmpty { s = op + " " } else if hi.isEmpty { s = "\(op)(\(lo)) " } else if lo.isEmpty { s = "\(op)(→\(hi)) " } else { s = "\(op)(\(lo)→\(hi)) " }
        return " " + ["=", "→", "−", "+"].reduce(s) { $0.replacingOccurrences(of: " \($1) ", with: $1) }
    }

    private mutating func item() throws -> String {
        let x = try next()
        switch x {
        case "~", "&": return " "
        case "{": i -= 1; return try group()
        case "}": throw Broken()
        case "^": return sup(try group())
        case "_": return sub(try group())
        case "-", "−": return " − "
        case "=", "+", "<", ">": return " \(x) "
        case "'": return "′"
        case ",": return ", "
        default: return x.hasPrefix("\\") ? try command(String(x.dropFirst())) : x
        }
    }

    private mutating func command(_ c0: String) throws -> String {
        let c = c0.trimEnd("*")
        if let o = LatexText.operators[c] { return " \(o) " }
        if LatexText.big.contains(c) { return try limits(LatexText.symbols[c]!) }
        if let s = LatexText.symbols[c] { return s }
        if LatexText.functions.contains(c) { return c == "lim" || c == "max" || c == "min" ? try limits(c) : functionName(c) }
        if let mark = LatexText.accents[c] {
            let g = try group().trimmed()
            return g.unicodeScalars.count <= 2 ? g + mark : "(\(g))" + mark
        }
        if LatexText.texts.contains(c) {
            let r = try raw()
            if r == "lim" || r == "max" || r == "min" { return try limits(r) }
            return r.count > 1 && (c.hasPrefix("text") || c == "mbox") ? " \(r) " : r
        }
        if LatexText.sizes.contains(c) { return i < t.count ? delimiter(try next()) : "" }
        if LatexText.spaces.contains(c) { return " " }
        if let p = LatexText.plain[c] { return p }
        switch c {
        case "frac", "dfrac", "tfrac", "cfrac":
            let a = try group(), b = try group()
            let s = wrap(a) + "/" + wrap(b)
            return multiplied() ? "(\(s))" : s
        case "binom":
            let a = try group().trimmed(), b = try group().trimmed()
            return "C(\(a), \(b))"
        case "sqrt":
            var root = ""
            if at(i) == "[" {
                i += 1
                while try peek() != "]" { root += try next() }
                i += 1
            }
            let g = try group().trimmed()
            let pre = ["": "√", "2": "√", "3": "∛", "4": "∜"][root] ?? sup(root) + "√"
            return g.count == 1 ? pre + g : "\(pre)(\(g))"
        case "operatorname":
            let r = try raw()
            if r == "lim" || r == "max" || r == "min" { return try limits(r) }
            return LatexText.functions.contains(r) ? functionName(r) : " \(r) "
        case "begin":
            let name = try raw()
            if at(i) == "{" && name.hasPrefix("array") { _ = try raw() }
            return try environment(name)
        case "stackrel", "overset":
            let a = try group(), b = try group()
            return " \(b)\(sup(a)) "
        default: return ""
        }
    }

    private mutating func delimiter(_ d: String) -> String {
        if let p = LatexText.delims[d] { return p }
        if d == "[" || d == "(" { return matrixNext() ? "" : d }
        if (d == "]" || d == ")") && afterMatrix { afterMatrix = false; return "" }
        return d
    }

    /// sin x لكن det(A): لا فراغ قبل القوس.
    private func functionName(_ n: String) -> String {
        let x = at(i)
        let tight = x == "(" || (x == "\\left" && at(i + 1) == "(") || x == "^" || x == "_"
        return tight ? " " + n : " \(n) "
    }

    private func matrixNext() -> Bool {
        guard i + 3 < t.count, t[i] == "\\begin" else { return false }
        let s = t[(i + 1)..<min(t.count, i + 12)].joined()
        return s.contains("matrix") || s.contains("array")
    }

    private mutating func environment(_ name: String) throws -> String {
        let matrix = name.contains("matrix") || name.hasPrefix("array")
        var rows = [[""]]
        while try peek() != "\\end" {
            if t[i] == "\\\\" { i += 1; rows.append([""]) } else if t[i] == "&" && matrix { i += 1; rows[rows.count - 1].append("") } else {
                let s = try item()
                rows[rows.count - 1][rows[rows.count - 1].count - 1] += s
            }
        }
        i += 1
        _ = try raw()
        let txt = rows.map { $0.map { $0.trimmed() } }.filter { r in r.contains { !$0.isEmpty } }
        if !matrix {
            let body = txt.map { $0.joined(separator: " ") }.joined(separator: "; ")
            return name.hasPrefix("case") ? "{ \(body) }" : body
        }
        afterMatrix = true
        // عناصر المصفوفة قصيرة: فراغ يكفي بينها، وإلا فاصلة
        let short = txt.allSatisfy { r in r.allSatisfy { !$0.contains(" ") } }
        return "[" + txt.map { $0.joined(separator: short ? " " : ", ") }.joined(separator: "; ") + "]"
    }
}
