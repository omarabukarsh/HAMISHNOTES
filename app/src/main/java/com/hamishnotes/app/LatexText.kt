package com.hamishnotes.app

/** يحوّل معادلة LaTeX (ناتج نموذج المعادلات) إلى سطر رموز عادية يُقرأ في الملخص: \frac{a}{b} ← a/b و x^{2} ← x². */
object LatexText {
    private val symbols: Map<String, String> = buildMap {
        "alpha α beta β gamma γ delta δ epsilon ε varepsilon ε zeta ζ eta η theta θ vartheta θ iota ι kappa κ lambda λ mu μ nu ν xi ξ pi π rho ρ sigma σ tau τ upsilon υ phi φ varphi φ chi χ psi ψ omega ω Gamma Γ Delta Δ Theta Θ Lambda Λ Xi Ξ Pi Π Sigma Σ Phi Φ Psi Ψ Omega Ω infty ∞ partial ∂ nabla ∇ hbar ℏ ell ℓ degree ° circ ° prime ′ forall ∀ exists ∃ emptyset ∅ varnothing ∅ angle ∠ ldots … cdots ⋯ dots … vdots ⋮ ddots ⋱ int ∫ iint ∬ iiint ∭ oint ∮ sum Σ prod ∏ perp ⊥ triangle △ bot ⊥ top ⊤ aleph ℵ Re ℜ Im ℑ"
            .split(' ').chunked(2).forEach { put(it[0], it[1]) }
    }
    private val operators: Map<String, String> = buildMap {
        "pm ± mp ∓ times × div ÷ cdot · ast * star ⋆ le ≤ leq ≤ leqslant ≤ ge ≥ geq ≥ geqslant ≥ ne ≠ neq ≠ approx ≈ equiv ≡ sim ~ simeq ≃ cong ≅ propto ∝ ll ≪ gg ≫ to → rightarrow → longrightarrow → leftarrow ← leftrightarrow ↔ Rightarrow ⇒ Longrightarrow ⇒ Leftarrow ⇐ Leftrightarrow ⇔ iff ⇔ implies ⇒ mapsto ↦ rightleftharpoons ⇌ uparrow ↑ downarrow ↓ in ∈ notin ∉ subset ⊂ subseteq ⊆ supset ⊃ cup ∪ cap ∩ land ∧ wedge ∧ lor ∨ vee ∨ oplus ⊕ otimes ⊗ mid | parallel ∥"
            .split(' ').chunked(2).forEach { put(it[0], it[1]) }
    }
    private val functions = setOf(
        "sin", "cos", "tan", "cot", "sec", "csc", "arcsin", "arccos", "arctan", "sinh", "cosh", "tanh", "log", "ln", "lg", "exp",
        "lim", "max", "min", "sup", "inf", "det", "dim", "ker", "gcd", "arg", "deg", "Pr"
    )
    private val accents = mapOf(
        "bar" to '\u0304', "overline" to '\u0304', "hat" to '\u0302', "widehat" to '\u0302', "tilde" to '\u0303', "widetilde" to '\u0303',
        "dot" to '\u0307', "ddot" to '\u0308', "vec" to '\u20D7', "overrightarrow" to '\u20D7'
    )
    private const val SUP_FROM = "0123456789+-−=()abcdefghijklmnoprstuvwxyzTABDEGHIJKLMNOPRUW′*°"
    private const val SUP_TO = "⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻⁻⁼⁽⁾ᵃᵇᶜᵈᵉᶠᵍʰⁱʲᵏˡᵐⁿᵒᵖʳˢᵗᵘᵛʷˣʸᶻᵀᴬᴮᴰᴱᴳᴴᴵᴶᴷᴸᴹᴺᴼᴾᴿᵁᵂ′*°"
    private const val SUB_FROM = "0123456789+-−=()aehijklmnoprstuvxβγρφχ"
    private const val SUB_TO = "₀₁₂₃₄₅₆₇₈₉₊₋₋₌₍₎ₐₑₕᵢⱼₖₗₘₙₒₚᵣₛₜᵤᵥₓᵦᵧᵨᵩᵪ"

    private val atom = Regex("√?[\\p{L}∞][\u0300-\u036F\u20D7]*[$SUP_TO$SUB_TO]*")
    private val tokenRe = Regex("\\\\[a-zA-Z]+\\*?|\\\\.|[{}^_&]|\\s+|[^\\\\{}^_&\\s]")

    /** إطار مرسوم حول المعادلة يُقرأ أحيانًا قوسًا كبيرًا يحيط بها كلها. */
    private fun unframe(text: String): String {
        var s = text.trim()
        if (s.startsWith("{") && s.count { it == '{' } > s.count { it == '}' }) s = s.drop(1).trim()
        if (s.startsWith("[") && s.endsWith("]") && '=' in s) {
            var d = 0
            val end = s.indices.first { k -> if (s[k] == '[') d++ else if (s[k] == ']') d--; d == 0 || k == s.lastIndex }
            if (end == s.lastIndex) s = s.substring(1, end).trim()
        }
        return s
    }

    /** null = الناتج لا يبدو معادلة سليمة (أقواس ناقصة أو تكرار بلا معنى)، فيبقى النص العادي. */
    fun convert(latex: String): String? {
        val toks = tokenRe.findAll(latex).map { it.value }.filter { it.isNotBlank() }.toList()
        if (toks.isEmpty() || toks.count { it == "{" } != toks.count { it == "}" }) return null
        if (looping(toks)) return null
        val s = try {
            Parser(toks).all()
        } catch (e: IndexOutOfBoundsException) {
            return null
        }
        // مصفوفة خاناتها فارغة: قراءة خاطئة لقوس أو إطار
        if (Regex("\\[\\s*,|;\\s*,").containsMatchIn(s)) return null
        return tidy(unframe(s)).takeIf { it.isNotBlank() }
    }

    /** النموذج يكرر المقطع نفسه حين لا تكون الصورة معادلة. */
    private fun looping(t: List<String>): Boolean {
        for (n in 1..12) {
            var run = 0
            for (i in n until t.size) {
                if (t[i] == t[i - n] && t[i] !in "{}") run++ else if (t[i] != t[i - n]) run = 0
                if (run >= max(8, n * 3)) return true
            }
        }
        return false
    }

    private fun max(a: Int, b: Int) = if (a > b) a else b

    private fun tidy(s: String): String = s
        .replace(Regex("\\s+"), " ")
        .replace(Regex("\\( "), "(").replace(Regex(" \\)"), ")")
        .replace(Regex(" ([,;])"), "$1").replace(Regex("([,;])(?=\\S)"), "$1 ")
        .replace(Regex("(^|[(\\[=<>≤≥≈,/→] ?)− "), "$1−")
        .replace(Regex("(^|[(\\[=<>≤≥≈,/→] ?)± "), "$1±")
        .trim().trimEnd(',', ';').trim()

    private class Parser(private val t: List<String>) {
        private var i = 0

        fun all(): String {
            val sb = StringBuilder()
            while (i < t.size) sb.append(item())
            return sb.toString()
        }

        private fun group(): String {
            if (t[i] != "{") return item()
            i++
            val sb = StringBuilder()
            while (t[i] != "}") sb.append(item())
            i++
            return sb.toString()
        }

        /** نص حرفي بين قوسين دون معالجة: {l i m} ← lim. */
        private fun raw(): String {
            if (i >= t.size || t[i] != "{") return ""
            i++
            var depth = 1
            val sb = StringBuilder()
            while (true) {
                val x = t[i++]
                if (x == "{") depth++ else if (x == "}") {
                    if (--depth == 0) break
                } else if (x == "~" || x == "\\ ") sb.append(' ') else if (!x.startsWith("\\")) sb.append(x)
                else symbols[x.drop(1)]?.let { sb.append(it) }
            }
            return sb.toString()
        }

        private fun simple(s: String): Boolean {
            val x = s.trim()
            if (x.all { it.isDigit() || it == '.' }) return true
            // عنصر واحد: حرف مع علاماته، أو قوس كامل مع أسّه، أو جذر
            return atom.matches(x) || closed(x)
        }

        private fun closed(x: String): Boolean {
            val s = x.removePrefix("√")
            if (!s.startsWith("(") && !s.startsWith("[")) return false
            var d = 0
            for ((k, c) in s.withIndex()) {
                if (c == '(' || c == '[') d++ else if (c == ')' || c == ']') d--
                if (d == 0) return s.substring(k + 1).all { it in SUP_TO || it in SUB_TO }
            }
            return false
        }

        /** بعد الكسر حرف أو قوس أو جذر: الكسر كله بين قوسين حتى لا يُفهم ما بعده من المقام. */
        private fun multiplied(): Boolean {
            var k = i
            while (k < t.size && t[k] in setOf("\\,", "\\;", "\\:", "\\ ", "\\!", "\\quad")) k++
            val n = t.getOrNull(k) ?: return false
            return when {
                n == "{" || n == "(" || n == "[" -> true
                n == "\\left" || n == "\\sqrt" || n == "\\frac" || n == "\\sum" || n == "\\int" || n == "\\operatorname" || n == "\\operatorname*" -> true
                n.startsWith("\\") -> symbols.containsKey(n.drop(1)) || accents.containsKey(n.drop(1))
                else -> n[0].isLetterOrDigit()
            }
        }

        private fun wrap(s: String): String {
            val x = s.trim()
            return if (simple(x)) x else "($x)"
        }

        private fun mapAll(s: String, from: String, to: String): String? {
            val x = s.replace(" ", "")
            if (x.isEmpty() || x.any { it !in from }) return null
            return x.map { to[from.indexOf(it)] }.joinToString("")
        }

        private fun sup(s: String): String = if (s.isBlank()) "" else mapAll(s, SUP_FROM, SUP_TO) ?: if (simple(s) && s.trim().length == 1) "^" + s.trim() else "^(${s.trim()})"
        private fun sub(s: String): String = if (s.isBlank()) "" else if (s.isNotBlank() && s.trim().all { it in SUB_TO }) s.trim() else mapAll(s, SUB_FROM, SUB_TO) ?: if (simple(s)) "_" + s.trim() else "_(${s.trim()})"

        /** حدود ∫ و Σ و lim: (من→إلى). */
        private fun limits(op: String): String {
            var lo = ""
            var hi = ""
            while (i < t.size && (t[i] == "_" || t[i] == "^" || t[i] == "\\limits")) {
                val k = t[i++]
                if (k == "_") lo = group().trim() else if (k == "^") hi = group().trim()
            }
            return when {
                lo.isEmpty() && hi.isEmpty() -> "$op "
                hi.isEmpty() -> "$op($lo) "
                lo.isEmpty() -> "$op(→$hi) "
                else -> "$op($lo→$hi) "
            }.let { " " + it.replace(" = ", "=").replace(" → ", "→").replace(" − ", "−").replace(" + ", "+") }
        }

        private fun item(): String {
            val x = t[i++]
            if (x == "~") return " "
            return when {
                x == "{" -> {
                    i--
                    group()
                }
                x == "}" -> throw IndexOutOfBoundsException()
                x == "^" -> sup(group())
                x == "_" -> sub(group())
                x == "&" -> " "
                x.startsWith("\\") -> command(x.drop(1))
                x == "-" || x == "−" -> " − "
                x in setOf("=", "+", "<", ">") -> " $x "
                x == "'" -> "′"
                x == "," -> ", "
                else -> x
            }
        }

        private fun command(c0: String): String {
            val c = c0.trimEnd('*')
            operators[c]?.let { return " $it " }
            if (c in setOf("int", "iint", "iiint", "oint", "sum", "prod")) return limits(symbols.getValue(c))
            symbols[c]?.let { return it }
            if (c in functions) return if (c == "lim" || c == "max" || c == "min") limits(c) else functionName(c)
            accents[c]?.let { mark ->
                val g = group().trim()
                return if (g.length <= 2) g + mark else "($g)$mark"
            }
            return when (c) {
                "frac", "dfrac", "tfrac", "cfrac" -> {
                    val a = group()
                    val b = group()
                    "${wrap(a)}/${wrap(b)}".let { if (multiplied()) "($it)" else it }
                }
                "binom" -> "C(${group().trim()}, ${group().trim()})"
                "sqrt" -> {
                    var root = ""
                    if (i < t.size && t[i] == "[") {
                        i++
                        while (t[i] != "]") root += t[i++]
                        i++
                    }
                    val g = group().trim()
                    val pre = when (root) { "", "2" -> "√"; "3" -> "∛"; "4" -> "∜"; else -> sup(root) + "√" }
                    if (g.length == 1) pre + g else "$pre($g)"
                }
                "operatorname" -> {
                    val r = raw()
                    if (r == "lim" || r == "max" || r == "min") limits(r) else if (r in functions) functionName(r) else " $r "
                }
                "mathrm", "text", "textrm", "mathbf", "mathit", "textbf", "mathsf", "mbox", "boldsymbol", "mathcal", "mathbb", "bf", "rm" -> {
                    val r = raw()
                    if (r == "lim" || r == "max" || r == "min") limits(r)
                    else if (r.length > 1 && (c.startsWith("text") || c == "mbox")) " $r " else r
                }
                "begin" -> {
                    val name = raw()
                    if (i < t.size && t[i] == "{" && name.startsWith("array")) raw()
                    environment(name)
                }
                "left", "right", "big", "Big", "bigl", "bigr", "Bigl", "Bigr", "bigg", "Bigg" -> if (i < t.size) {
                    val d = t[i++]
                    when (d) { "." -> ""; "\\{" -> "{"; "\\}" -> "}"; "\\|" -> "‖"; "\\langle" -> "⟨"; "\\rangle" -> "⟩"; "\\lfloor" -> "⌊"; "\\rfloor" -> "⌋"; "\\lceil" -> "⌈"; "\\rceil" -> "⌉"; "[" -> if (matrixNext()) "" else d; "]", ")" -> if (afterMatrix) { afterMatrix = false; "" } else d; "(" -> if (matrixNext()) "" else d; else -> d }
                } else ""
                "langle" -> "⟨"
                "rangle" -> "⟩"
                "lfloor" -> "⌊"
                "rfloor" -> "⌋"
                "{" -> "{"
                "}" -> "}"
                "%" -> "%"
                "|", "Vert" -> "‖"
                "vert", "lvert", "rvert" -> "|"
                ",", ";", ":", " ", "quad", "qquad", "enspace", "thinspace" -> " "
                "\\" -> "; "
                "underline", "underbrace", "overbrace", "displaystyle", "textstyle", "scriptstyle", "limits", "!", "hline", "nonumber" -> ""
                "stackrel", "overset" -> { val a = group(); val b = group(); " $b${sup(a)} " }
                else -> ""
            }
        }

        /** sin x لكن det(A): لا فراغ قبل القوس. */
        private fun functionName(n: String): String =
            if (t.getOrNull(i) == "(" || t.getOrNull(i) == "\\left" && t.getOrNull(i + 1) == "(" || t.getOrNull(i) == "^" || t.getOrNull(i) == "_") " $n" else " $n "

        private var afterMatrix = false
        private fun matrixNext(): Boolean = i + 3 < t.size && t[i] == "\\begin" && t.subList(i + 1, minOf(t.size, i + 12)).joinToString("").contains(Regex("matrix|array"))

        private fun environment(name: String): String {
            val matrix = name.contains("matrix") || name.startsWith("array")
            val rows = ArrayList<MutableList<StringBuilder>>()
            rows.add(mutableListOf(StringBuilder()))
            while (t[i] != "\\end") {
                when {
                    t[i] == "\\\\" -> { i++; rows.add(mutableListOf(StringBuilder())) }
                    t[i] == "&" && matrix -> { i++; rows.last().add(StringBuilder()) }
                    else -> rows.last().last().append(item())
                }
            }
            i++
            raw()
            val txt = rows.map { r -> r.map { it.toString().trim() } }.filter { r -> r.any { it.isNotEmpty() } }
            if (!matrix) return (if (name.startsWith("case")) "{ " else "") + txt.joinToString("; ") { it.joinToString(" ") } + if (name.startsWith("case")) " }" else ""
            afterMatrix = true
            return "[" + txt.joinToString("; ") { it.joinToString(if (r2(txt)) " " else ", ") } + "]"
        }

        /** عناصر المصفوفة قصيرة: فراغ يكفي بينها، وإلا فاصلة. */
        private fun r2(rows: List<List<String>>) = rows.all { r -> r.all { ' ' !in it } }
    }
}
