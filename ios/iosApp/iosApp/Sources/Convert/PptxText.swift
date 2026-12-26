import Foundation
import UIKit
import CoreGraphics

// النصوص والجداول في محوّل PPTX (نقل لـ buildParagraphs وdrawTable في أندرويد، بـ TextKit بدل StaticLayout).

extension PptxRenderer {
    /// فقرة جاهزة للرسم: النص المنسّق وعرض التخطيط وارتفاعه، والتباعد قبلها وبعدها.
    struct Para {
        let text: NSAttributedString
        let width: CGFloat
        let height: CGFloat
        let before: CGFloat
        let after: CGFloat
    }

    // ------------------------------------------------------------ الخطوط

    struct FaceInfo {
        /// يبني الخط بالحجم المطلوب.
        let make: (CGFloat) -> UIFont
        let scaleX: CGFloat
        let lineK: CGFloat
    }

    func typeface(_ ctx: Ctx, _ face0: String, _ bold: Bool, _ italic: Bool) -> FaceInfo {
        let fonts = ctx.fonts
        let face: String
        switch face0 {
        case "+mj-lt": face = fonts?.kid("majorFont")?.kid("latin")?.attr("typeface") ?? "sans-serif"
        case "+mn-lt": face = fonts?.kid("minorFont")?.kid("latin")?.attr("typeface") ?? "sans-serif"
        case "+mj-cs": face = fonts?.kid("majorFont")?.kid("cs")?.attr("typeface") ?? "sans-serif"
        case "+mn-cs": face = fonts?.kid("minorFont")?.kid("cs")?.attr("typeface") ?? "sans-serif"
        default: face = face0
        }
        return PptxFonts.faceFor(face, bold, italic)
    }

    // ------------------------------------------------------------ النص داخل الشكل

    func drawText(_ ctx: Ctx, _ tb: XEl, _ box: CGRect, _ sp: XEl, _ inh: [XEl], _ style: XEl?) {
        let bodyPrs = [tb.kid("bodyPr")].compactMap { $0 } + inh.compactMap { $0.kid("txBody")?.kid("bodyPr") }
        func bp(_ n: String) -> String? { bodyPrs.lazy.compactMap { $0.attr(n) }.first }
        func ins(_ n: String, _ d: CGFloat) -> CGFloat { (bp(n).flatMap { Double($0) }.map { CGFloat($0) } ?? d) / EMU }
        let insets = UIEdgeInsets(top: ins("tIns", 45720), left: ins("lIns", 91440), bottom: ins("bIns", 45720), right: ins("rIns", 91440))
        let anchor = bp("anchor") ?? "t"
        let wrap = bp("wrap") != "none"
        let auto = bodyPrs.lazy.compactMap { $0.kid("normAutofit") }.first
        let scale = (auto?.num("fontScale") ?? 100_000) / 100_000
        let red = (auto?.num("lnSpcReduction") ?? 0) / 100_000
        let ph = placeholder(sp)
        let kind: String
        switch ph?.type {
        case nil: kind = ph == nil ? "other" : "body"
        case "title", "ctrTitle": kind = "title"
        case "dt", "ftr", "sldNum": kind = "other"
        default: kind = "body"
        }
        let fontRef = style?.kid("fontRef")
        let fontRefColor = fontRef.flatMap { color(ctx, $0) }
        let fontRefFace = fontRef?.attr("idx")
        drawParagraphs(ctx, tb, box, insets, anchor, wrap: wrap, scale: scale, spcRed: red, levelSources: { lvl in
            let key = "lvl\(lvl + 1)pPr"
            let styleName = kind == "title" ? "titleStyle" : kind == "body" ? "bodyStyle" : "otherStyle"
            var out = [tb.kid("lstStyle")?.kid(key)].compactMap { $0 } + inh.compactMap { $0.kid("txBody")?.kid("lstStyle")?.kid(key) }
            // صناديق النص الحرة في الشريحة تأخذ أولًا إعدادات العرض العامة (defaultTextStyle) كما يفعل باوربوينت
            if kind == "other" && ctx.owner !== ctx.master {
                out += [self.deck.defaultText?.kid(key), ctx.master?.root.kid("txStyles")?.kid(styleName)?.kid(key)].compactMap { $0 }
            } else {
                out += [ctx.master?.root.kid("txStyles")?.kid(styleName)?.kid(key), self.deck.defaultText?.kid(key)].compactMap { $0 }
            }
            return out
        }, baseColor: fontRefColor, baseBold: false, fontRefFace: fontRefFace)
    }

    func drawParagraphs(_ ctx: Ctx, _ tb: XEl, _ box: CGRect, _ insets: UIEdgeInsets, _ anchor: String, wrap: Bool, scale: CGFloat, spcRed: CGFloat,
                        levelSources: (Int) -> [XEl], baseColor: ARGB?, baseBold: Bool, fontRefFace: String?) {
        let innerW = box.width - insets.left - insets.right
        let paras = buildParagraphs(ctx, tb, innerW, wrap, scale, spcRed, levelSources, baseColor, baseBold, fontRefFace)
        if paras.isEmpty { return }
        let total = paras.enumerated().reduce(CGFloat(0)) { s, e in s + (e.offset == 0 ? 0 : e.element.before) + e.element.height + e.element.after }
        let innerH = box.height - insets.top - insets.bottom
        var y = box.minY + insets.top + (anchor == "ctr" ? (innerH - total) / 2 : anchor == "b" ? innerH - total : 0)
        UIGraphicsPushContext(ctx.g)
        defer { UIGraphicsPopContext() }
        for (i, p) in paras.enumerated() {
            if i > 0 { y += p.before }
            let x = box.minX + insets.left + (wrap ? 0 : (innerW - p.width) / 2)
            p.text.draw(with: CGRect(x: x, y: y, width: p.width, height: p.height + 2), options: [.usesLineFragmentOrigin], context: nil)
            y += p.height + p.after
        }
    }

    private func lvlAttr(_ own: XEl?, _ srcs: [XEl], _ name: String) -> String? {
        own?.attr(name) ?? srcs.lazy.compactMap { $0.attr(name) }.first
    }

    private func lvlKid(_ own: XEl?, _ srcs: [XEl], _ name: String) -> XEl? {
        own?.kid(name) ?? srcs.lazy.compactMap { $0.kid(name) }.first
    }

    func buildParagraphs(_ ctx: Ctx, _ tb: XEl, _ innerW: CGFloat, _ wrap: Bool, _ scale: CGFloat, _ spcRed: CGFloat,
                         _ levelSources: (Int) -> [XEl], _ baseColor: ARGB?, _ baseBold: Bool, _ fontRefFace: String?) -> [Para] {
        var out: [Para] = []
        var autoNum: [Int: Int] = [:]
        for p in tb.kidsNamed("p") {
            let pPr = p.kid("pPr")
            let lvl = Int(pPr?.num("lvl") ?? 0)
            let srcs = levelSources(lvl)
            let defR = srcs.compactMap { $0.kid("defRPr") }
            let algn = lvlAttr(pPr, srcs, "algn") ?? "l"
            let rtlAttr = lvlAttr(pPr, srcs, "rtl") == "1"
            let marL = (lvlAttr(pPr, srcs, "marL").flatMap { Double($0) }.map { CGFloat($0) } ?? 0) / EMU
            let indent = (lvlAttr(pPr, srcs, "indent").flatMap { Double($0) }.map { CGFloat($0) } ?? 0) / EMU

            let sb = NSMutableAttributedString()
            var firstSize: CGFloat = 0
            var firstColor: ARGB? = nil
            var lineK: CGFloat = 0
            func runSize(_ rPr: XEl?) -> CGFloat {
                let sz = rPr?.num("sz") ?? defR.lazy.compactMap { $0.num("sz") }.first ?? 1800
                return sz / 100 * scale
            }
            func appendRun(_ text0: String, _ rPr: XEl?) {
                if text0.isEmpty { return }
                let size = max(1, runSize(rPr))
                if firstSize == 0 { firstSize = size }
                // الرابط: لون hlink من الثيم وخط تحته، كما يعرضه باوربوينت
                let link = !(rPr?.kid("hlinkClick")?.rid("id") ?? "").isEmpty
                var gradCol: ARGB? = nil
                if let gf = rPr?.kid("gradFill"), case .grad(let st, _, _)? = fillFrom(ctx, gf, nil) { gradCol = st.first?.1 }
                let col = rPr?.kid("solidFill").flatMap { color(ctx, $0) } ?? gradCol
                    ?? (link ? schemeColor(ctx, "hlink") : nil) ?? baseColor
                    ?? defR.lazy.compactMap { d in d.kid("solidFill").flatMap { self.color(ctx, $0) } }.first
                    ?? schemeColor(ctx, "tx1") ?? OColor.black
                if firstColor == nil { firstColor = col }
                let bold = (rPr?.attr("b") ?? defR.lazy.compactMap { $0.attr("b") }.first).map { $0 == "1" || $0 == "true" } ?? baseBold
                let italic = (rPr?.attr("i") ?? defR.lazy.compactMap { $0.attr("i") }.first).map { $0 == "1" || $0 == "true" } ?? false
                let face = rPr?.kid("latin")?.attr("typeface") ?? rPr?.kid("cs")?.attr("typeface")
                    ?? defR.lazy.compactMap { $0.kid("latin")?.attr("typeface") }.first
                    ?? (fontRefFace == "major" ? "+mj-lt" : "+mn-lt")
                let fi = typeface(ctx, face, bold, italic)
                if lineK == 0 { lineK = fi.lineK }
                var attrs: [NSAttributedString.Key: Any] = [.font: fi.make(size), .foregroundColor: UIColor(cgColor: OColor.cg(col))]
                if abs(fi.scaleX - 1) > 0.005 { attrs[.expansion] = NSNumber(value: Double(log(fi.scaleX))) }
                let u = rPr?.attr("u") ?? defR.lazy.compactMap { $0.attr("u") }.first
                if (u != nil && u != "none") || (link && u == nil) { attrs[.underlineStyle] = NSUnderlineStyle.single.rawValue }
                if let st = rPr?.attr("strike"), st != "noStrike" { attrs[.strikethroughStyle] = NSUnderlineStyle.single.rawValue }
                let cap = rPr?.attr("cap") ?? defR.lazy.compactMap { $0.attr("cap") }.first
                sb.append(NSAttributedString(string: cap == "all" ? text0.uppercased() : text0, attributes: attrs))
            }
            for r in p.kids {
                switch r.name {
                case "r": appendRun(r.kid("t")?.textContent ?? "", r.kid("rPr"))
                // رقم الشريحة يُحسب: بعض الملفات تحفظ مكانه «‹#›»
                case "fld": appendRun(r.attr("type") == "slidenum" ? String(ctx.number) : r.kid("t")?.textContent ?? "", r.kid("rPr"))
                case "br": appendRun("\u{2028}", r.kid("rPr"))
                default: break
                }
            }
            let endSize = max(1, runSize(p.kid("endParaRPr")))
            let empty = sb.length == 0
            if empty {
                sb.append(NSAttributedString(string: "\u{200B}", attributes: [.font: PptxFonts.faceFor("Arial", false, false).make(endSize)]))
                firstSize = endSize
            }
            // التعداد النقطي والرقمي
            var bulletW: CGFloat = 0
            if !empty && pPr?.kid("buNone") == nil {
                let buChar = lvlKid(pPr, srcs, "buChar")
                let buNum = lvlKid(pPr, srcs, "buAutoNum")
                let buNone = srcs.first { $0.kid("buNone") != nil || $0.kid("buChar") != nil || $0.kid("buAutoNum") != nil }?.kid("buNone")
                var isNum = false
                var bullet: String? = nil
                if let c = pPr?.kid("buChar") { bullet = c.attr("char") }
                else if let n = pPr?.kid("buAutoNum") { isNum = true; bullet = number(n, lvl, &autoNum) }
                else if buNone != nil { bullet = nil }
                else if let c = buChar { bullet = c.attr("char") }
                else if let n = buNum { isNum = true; bullet = number(n, lvl, &autoNum) }
                if buNum == nil && pPr?.kid("buAutoNum") == nil { autoNum.removeValue(forKey: lvl) }
                if let b = bullet {
                    // الأرقام لا تمر على خطوط الرموز (Wingdings…)
                    let ch = isNum ? b : PptxFonts.mapBulletChar(b, lvlKid(pPr, srcs, "buFont")?.attr("typeface"))
                    let pct = (lvlKid(pPr, srcs, "buSzPct")?.num("val") ?? 100_000) / 100_000
                    let bSize = max(1, firstSize * pct)
                    let col = lvlKid(pPr, srcs, "buClr").flatMap { color(ctx, $0) } ?? firstColor ?? OColor.black
                    let prefix = NSAttributedString(string: ch + " ", attributes: [.font: UIFont.systemFont(ofSize: bSize),
                                                                                   .foregroundColor: UIColor(cgColor: OColor.cg(col))])
                    sb.insert(prefix, at: 0)
                    bulletW = prefix.size().width
                }
            } else if !empty {
                // السطر الفارغ لا يقطع الترقيم (كما في باوربوينت)
                autoNum.removeValue(forKey: lvl)
            }
            // الهامش: السطر الأول يبدأ عند marL + indent، والبقية عند marL
            let first = max(0, marL + indent)
            let rest = max(0, marL)
            let firstPx = bulletW > 0 && indent < 0 ? max(0, rest - bulletW) : first

            let ps = NSMutableParagraphStyle()
            ps.firstLineHeadIndent = firstPx
            ps.headIndent = rest
            ps.lineBreakMode = .byWordWrapping
            // مواضع الـ Tab: المحددة في الفقرة ثم الافتراضية (كل defTabSz، بوصة عادةً)
            let defTab = max(6, (lvlAttr(pPr, srcs, "defTabSz").flatMap { Double($0) }.map { CGFloat($0) } ?? 914_400) / EMU)
            ps.defaultTabInterval = defTab
            ps.tabStops = (lvlKid(pPr, srcs, "tabLst")?.kidsNamed("tab") ?? []).compactMap { $0.num("pos").map { $0 / EMU } }.sorted()
                .map { NSTextTab(textAlignment: .left, location: $0) }
            let rtl = rtlAttr || (!empty && PptxFonts.startsRtl(sb.string))
            ps.baseWritingDirection = rtl ? .rightToLeft : .leftToRight
            switch algn {
            case "ctr": ps.alignment = .center
            case "r": ps.alignment = .right
            case "just", "dist": ps.alignment = .justified
            default: ps.alignment = .left
            }
            // تباعد الأسطر: نسبة من ارتفاع السطر الطبيعي للخط الأصلي، أو ارتفاع ثابت بالنقاط
            let ln = lvlKid(pPr, srcs, "lnSpc")
            if let pts = ln?.kid("spcPts")?.num("val") {
                ps.minimumLineHeight = pts / 100
                ps.maximumLineHeight = pts / 100
            } else {
                var mult: CGFloat = 1
                if let v = ln?.kid("spcPct")?.num("val") { mult = v / 100_000 }
                mult = max(0.5, mult - spcRed)
                let lk = (lineK > 0 ? lineK : 1) * mult
                if abs(lk - 1) > 0.001 { ps.lineHeightMultiple = lk }
            }
            sb.addAttribute(.paragraphStyle, value: ps, range: NSRange(location: 0, length: sb.length))

            let desired = ceil(sb.boundingRect(with: CGSize(width: CGFloat.greatestFiniteMagnitude, height: .greatestFiniteMagnitude),
                                               options: [.usesLineFragmentOrigin], context: nil).width)
            let width = wrap ? max(1, innerW) : max(innerW, desired + 2)
            let height = ceil(sb.boundingRect(with: CGSize(width: width, height: .greatestFiniteMagnitude),
                                              options: [.usesLineFragmentOrigin], context: nil).height)
            func spacing(_ name: String) -> CGFloat {
                guard let e = lvlKid(pPr, srcs, name) else { return 0 }
                if let v = e.kid("spcPts")?.num("val") { return v / 100 }
                if let v = e.kid("spcPct")?.num("val") { return firstSize * 1.2 * v / 100_000 }
                return 0
            }
            out.append(Para(text: sb, width: width, height: height, before: spacing("spcBef") * (1 - spcRed), after: spacing("spcAft") * (1 - spcRed)))
        }
        return out
    }

    private func number(_ e: XEl, _ lvl: Int, _ counters: inout [Int: Int]) -> String {
        let start = Int(e.num("startAt") ?? 1)
        let n = (counters[lvl] ?? (start - 1)) + 1
        counters[lvl] = n
        let type = e.attr("type") ?? "arabicPeriod"
        let core: String
        if type.hasPrefix("alphaLc") { core = String(UnicodeScalar(UInt8(97 + (n - 1) % 26))) }
        else if type.hasPrefix("alphaUc") { core = String(UnicodeScalar(UInt8(65 + (n - 1) % 26))) }
        else if type.hasPrefix("romanLc") { core = PptxFonts.roman(n).lowercased() }
        else if type.hasPrefix("romanUc") { core = PptxFonts.roman(n) }
        else if type.hasPrefix("arabicAbjad") || type.hasPrefix("hindiNum") {
            core = String(String(n).map { ch -> Character in
                guard let d = ch.wholeNumberValue, let s = UnicodeScalar(0x0660 + d) else { return ch }
                return Character(s)
            })
        } else { core = String(n) }
        if type.hasSuffix("ParenBoth") { return "(\(core))" }
        if type.hasSuffix("ParenR") { return "\(core))" }
        if type.hasSuffix("Plain") { return core }
        if type.hasSuffix("Minus") { return "\(core) -" }
        return "\(core)."
    }

    // ------------------------------------------------------------ الجداول

    final class CellStyle {
        var fill: Fill? = nil
        var bold = false
        var italic = false
        var color: ARGB? = nil
        /// left/right/top/bottom → ln (أو nil = بلا حد)
        var borders: [String: XEl?] = [:]
    }

    func tableCellInsets(_ tc: XEl) -> UIEdgeInsets {
        let p = tc.kid("tcPr")
        func v(_ n: String, _ d: CGFloat) -> CGFloat { (p?.num(n) ?? d) / EMU }
        return UIEdgeInsets(top: v("marT", 45720), left: v("marL", 91440), bottom: v("marB", 45720), right: v("marR", 91440))
    }

    func tableLevelSources(_ ctx: Ctx, _ tb: XEl, _ lvl: Int) -> [XEl] {
        [tb.kid("lstStyle")?.kid("lvl\(lvl + 1)pPr"),
         ctx.master?.root.kid("txStyles")?.kid("otherStyle")?.kid("lvl\(lvl + 1)pPr"),
         deck.defaultText?.kid("lvl\(lvl + 1)pPr")].compactMap { $0 }
    }

    func measureText(_ ctx: Ctx, _ tb: XEl, _ w: CGFloat, _ ins: UIEdgeInsets, bold: Bool, color: ARGB?) -> CGFloat {
        let paras = buildParagraphs(ctx, tb, w - ins.left - ins.right, true, 1, 0, { self.tableLevelSources(ctx, tb, $0) }, color, bold, nil)
        return paras.reduce(0) { $0 + $1.before + $1.height + $1.after } + ins.top + ins.bottom
    }

    func drawTable(_ ctx: Ctx, _ tbl: XEl, _ x0: CGFloat, _ y0: CGFloat, _ w0: CGFloat) {
        guard let cols = tbl.kid("tblGrid")?.kidsNamed("gridCol").map({ ($0.num("w") ?? 0) / EMU }) else { return }
        let tblPr = tbl.kid("tblPr")
        func flag(_ n: String) -> Bool { let v = tblPr?.attr(n); return v == "1" || v == "true" }
        let styleId = tblPr?.kid("tableStyleId")?.textContent.trimmingCharacters(in: .whitespacesAndNewlines)
        let tStyle = deck.tableStyles?.kidsNamed("tblStyle").first { $0.attr("styleId") == styleId }
        // بلا نمط محفوظ: نقرّب النمط الافتراضي (Medium Style 2 - Accent 1) إن طُلب
        let fallback = tStyle == nil && ((styleId == nil && (flag("firstRow") || flag("bandRow"))) || styleId == "{5C22544A-7EE6-4342-B048-85BDC9FD1C3A}")
        let accent = schemeColor(ctx, "accent1") ?? 0xFF4472C4
        let band = OColor.modHsl(accent) { $0[2] = $0[2] + (1 - $0[2]) * 0.8 }
        let band2 = OColor.modHsl(accent) { $0[2] = $0[2] + (1 - $0[2]) * 0.9 }
        let rows = tbl.kidsNamed("tr")
        let nCols = cols.count
        let white: XEl = {
            let ln = XEl("ln", [("w", false, "12700")])
            let sf = XEl("solidFill")
            sf.kids = [XEl("srgbClr", [("val", false, "FFFFFF")])]
            ln.kids = [sf]
            return ln
        }()

        func styleFor(_ ri: Int, _ ci: Int, _ span: Int) -> CellStyle {
            let cs = CellStyle()
            let firstRow = flag("firstRow") && ri == 0
            let lastRow = flag("lastRow") && ri == rows.count - 1
            let dataRow = ri - (flag("firstRow") ? 1 : 0)
            if fallback {
                cs.fill = .solid(firstRow ? accent : flag("bandRow") && dataRow % 2 == 1 ? band2 : band)
                for s in ["left", "right", "top", "bottom"] { cs.borders[s] = white }
                if firstRow { cs.bold = true; cs.color = OColor.white }
                return cs
            }
            guard let st = tStyle else { return cs }
            var parts: [XEl] = []
            if let e = st.kid("wholeTbl") { parts.append(e) }
            if flag("bandRow") && !firstRow && !lastRow, let e = st.kid(dataRow % 2 == 0 ? "band1H" : "band2H") { parts.append(e) }
            if flag("bandCol") {
                let dc = ci - (flag("firstCol") ? 1 : 0)
                if let e = st.kid(dc % 2 == 0 ? "band1V" : "band2V") { parts.append(e) }
            }
            if flag("firstCol") && ci == 0, let e = st.kid("firstCol") { parts.append(e) }
            if flag("lastCol") && ci + span >= nCols, let e = st.kid("lastCol") { parts.append(e) }
            if lastRow, let e = st.kid("lastRow") { parts.append(e) }
            if firstRow, let e = st.kid("firstRow") { parts.append(e) }
            let lnList = ctx.fmt?.kid("lnStyleLst")?.kids ?? []
            let fillList = ctx.fmt?.kid("fillStyleLst")?.kids ?? []
            for part in parts {
                let tc = part.kid("tcStyle")
                if let f = tc?.kid("fill")?.kids.first { cs.fill = f.name == "noFill" ? nil : fillFrom(ctx, f, nil) }
                if let ref = tc?.kid("fillRef") {
                    let idx = Int(ref.num("idx") ?? 0)
                    let th = idx > 0 && idx - 1 < fillList.count ? fillList[idx - 1] : nil
                    let col = color(ctx, ref)
                    if let th = th, th.name != "noFill" { cs.fill = col.map { .solid($0) } ?? fillFrom(ctx, th, nil) } else { cs.fill = nil }
                }
                if let bdr = tc?.kid("tcBdr") {
                    func ln(_ e: XEl?) -> XEl? {
                        if let l = e?.kid("ln") { return l }
                        guard let ref = e?.kid("lnRef") else { return nil }
                        let i = Int(ref.num("idx") ?? 0)
                        return i > 0 && i - 1 < lnList.count ? lnList[i - 1] : nil
                    }
                    func put(_ side: String, _ outer: Bool, _ innerName: String) {
                        if let e = outer ? bdr.kid(side) : bdr.kid(innerName) { cs.borders[side] = .some(ln(e)) }
                    }
                    put("left", ci == 0, "insideV")
                    put("right", ci + span >= nCols, "insideV")
                    put("top", ri == 0, "insideH")
                    put("bottom", ri == rows.count - 1, "insideH")
                }
                if let tx = part.kid("tcTxStyle") {
                    if let b = tx.attr("b") { cs.bold = b == "on" }
                    if let i = tx.attr("i") { cs.italic = i == "on" }
                    if let c = color(ctx, tx) ?? tx.kid("fontRef").flatMap({ color(ctx, $0) }) { cs.color = c }
                }
            }
            return cs
        }

        let g = ctx.g
        var y = y0
        for (ri, tr) in rows.enumerated() {
            let cells = tr.kidsNamed("tc")
            var rowH = (tr.num("h") ?? 0) / EMU
            var ci = 0
            var placed: [(XEl, CGFloat, CGFloat, Int, Int)] = []
            var x = x0
            for tc in cells {
                let span = Int(tc.attr("gridSpan") ?? "") ?? 1
                let w = (ci..<min(cols.count, ci + span)).reduce(CGFloat(0)) { $0 + cols[$1] }
                if tc.attr("hMerge") != "1" && tc.attr("vMerge") != "1" { placed.append((tc, x, w, ci, span)) }
                x += w
                ci += span
            }
            var styles: [CellStyle] = []
            for (tc, _, w, cIndex, span) in placed {
                let cs = styleFor(ri, cIndex, span)
                styles.append(cs)
                if let tb = tc.kid("txBody"), (Int(tc.attr("rowSpan") ?? "") ?? 1) <= 1 {
                    rowH = max(rowH, measureText(ctx, tb, w, tableCellInsets(tc), bold: cs.bold, color: cs.color))
                }
            }
            for (k, item) in placed.enumerated() {
                let (tc, cx, w, _, _) = item
                let cs = styles[k]
                let rowSpan = Int(tc.attr("rowSpan") ?? "") ?? 1
                let h = rowSpan > 1 ? rowH + (1..<rowSpan).reduce(CGFloat(0)) { s, j in s + (ri + j < rows.count ? (rows[ri + j].num("h") ?? 0) / EMU : 0) } : rowH
                let rect = CGRect(x: cx, y: y, width: w, height: h)
                let tcPr = tc.kid("tcPr")
                let own = tcPr?.kids.first { ["solidFill", "gradFill", "noFill", "blipFill"].contains($0.name) }
                let fill: Fill? = own != nil ? (own!.name == "noFill" ? nil : fillFrom(ctx, own!, nil)) : cs.fill
                if let f = fill { paintFill(ctx, f, CGPath(rect: rect, transform: nil), rect) }
                // الحدود: الخلية أولًا ثم النمط
                for (side, own2) in [("left", "lnL"), ("right", "lnR"), ("top", "lnT"), ("bottom", "lnB")] {
                    let ln: XEl? = tcPr?.kid(own2) ?? (cs.borders[side] ?? nil)
                    guard let l = ln, l.kid("noFill") == nil, let col = l.kid("solidFill").flatMap({ color(ctx, $0) }) else { continue }
                    g.saveGState()
                    g.setStrokeColor(OColor.cg(col))
                    g.setLineWidth(max((l.num("w") ?? 12700) / EMU, 0.25))
                    switch side {
                    case "left": g.move(to: CGPoint(x: rect.minX, y: rect.minY)); g.addLine(to: CGPoint(x: rect.minX, y: rect.maxY))
                    case "right": g.move(to: CGPoint(x: rect.maxX, y: rect.minY)); g.addLine(to: CGPoint(x: rect.maxX, y: rect.maxY))
                    case "top": g.move(to: CGPoint(x: rect.minX, y: rect.minY)); g.addLine(to: CGPoint(x: rect.maxX, y: rect.minY))
                    default: g.move(to: CGPoint(x: rect.minX, y: rect.maxY)); g.addLine(to: CGPoint(x: rect.maxX, y: rect.maxY))
                    }
                    g.strokePath()
                    g.restoreGState()
                }
                if let tb = tc.kid("txBody") {
                    drawParagraphs(ctx, tb, rect, tableCellInsets(tc), tcPr?.attr("anchor") ?? "t", wrap: true, scale: 1, spcRed: 0,
                                   levelSources: { self.tableLevelSources(ctx, tb, $0) }, baseColor: cs.color, baseBold: cs.bold, fontRefFace: nil)
                }
            }
            y += rowH
        }
    }
}

// ---------------------------------------------------------------- الخطوط البديلة

enum PptxFonts {
    private static var cache: [String: PptxRenderer.FaceInfo] = [:]
    private static let lock = NSLock()
    private static let families: Set<String> = Set(UIFont.familyNames.map { $0.lowercased() })

    /// أقرب خط لاسم خط أصلي، مع تصحيح العرض وارتفاع السطر.
    static func faceFor(_ face: String, _ bold: Bool, _ italic: Bool) -> PptxRenderer.FaceInfo {
        let f = face.lowercased()
        let key = "\(f)/\(bold)/\(italic)"
        lock.lock()
        if let c = cache[key] { lock.unlock(); return c }
        lock.unlock()
        let info = make(f, face, bold, italic)
        lock.lock()
        cache[key] = info
        lock.unlock()
        return info
    }

    private static func make(_ f: String, _ face: String, _ bold: Bool, _ italic: Bool) -> PptxRenderer.FaceInfo {
        var traits: UIFontDescriptor.SymbolicTraits = []
        if bold { traits.insert(.traitBold) }
        if italic { traits.insert(.traitItalic) }
        func byFamily(_ fam: String, weight: UIFont.Weight? = nil) -> (CGFloat) -> UIFont {
            var d = UIFontDescriptor(fontAttributes: [.family: fam])
            if let w = weight, !bold { d = d.addingAttributes([.traits: [UIFontDescriptor.TraitKey.weight: w]]) }
            let withTraits = d.withSymbolicTraits(traits) ?? d
            return { size in UIFont(descriptor: withTraits, size: size) }
        }
        func natural(_ make: (CGFloat) -> UIFont) -> CGFloat {
            let ft = make(100)
            let v = (ft.ascender - ft.descender) / 100
            return v > 0.5 ? v : 1.17
        }
        // خطوط مضمّنة بنفس مقاسات خطوط Office، حتى لا يتغير التفاف الأسطر
        let office: String?
        if f.contains("times") || (f.contains("serif") && !f.contains("sans")) { office = "LiberationSerif" }
        else if f.contains("arial") || f.contains("helvetica") { office = "LiberationSans" }
        else if f.contains("calibri") { office = "Carlito" }
        else if f.contains("cambria") { office = "Caladea" }
        else { office = nil }
        if let o = office {
            let sfx = bold && italic ? "-BoldItalic" : bold ? "-Bold" : italic ? "-Italic" : ""
            let names = sfx.isEmpty ? [o, o + "-Regular"] : [o + sfx]
            if let name = names.first(where: { UIFont(name: $0, size: 12) != nil }) {
                return .init(make: { UIFont(name: name, size: $0) ?? UIFont.systemFont(ofSize: $0) }, scaleX: 1, lineK: 1)
            }
        }
        // الخط نفسه موجود في iOS (Arial وGeorgia وVerdana وTrebuchet وغيرها)
        if families.contains(f), let fam = UIFont.familyNames.first(where: { $0.lowercased() == f }) {
            return .init(make: byFamily(fam), scaleX: 1, lineK: 1)
        }
        // البديل: العائلة، عرض الخط الأصلي نسبةً للبديل (عادي، عريض)، وارتفاع سطره الطبيعي نسبةً لحجمه
        let m: (String, CGFloat, CGFloat, CGFloat, UIFont.Weight?)
        if f.contains("cambria") { m = ("Times New Roman", 0.85, 0.86, 1.17, nil) }
        else if f.contains("garamond") { m = ("Times New Roman", 0.80, 0.82, 1.12, nil) }
        else if f.contains("book antiqua") || f.contains("palatino") { m = ("Palatino", 1, 1, 1.17, nil) }
        else if f.contains("baskerville") { m = ("Baskerville", 1, 1, 1.17, nil) }
        else if f.contains("constantia") || f.contains("serif") && !f.contains("sans") { m = ("Times New Roman", 0.88, 0.89, 1.17, nil) }
        else if f.contains("traditional arabic") { m = ("Geeza Pro", 1, 1, 1.36, nil) }
        else if f.contains("courier") || f.contains("consolas") || f.contains("mono") || f.contains("lucida console") { m = ("Courier New", 1, 1, 1.13, nil) }
        else if f.contains("narrow") || f.contains("condensed") { m = ("Arial", 0.82, 0.85, 1.15, nil) }
        else if f.contains("light") { m = ("Helvetica Neue", 0.95, 0.95, 1.2, .light) }
        else if f.contains("calibri") || f.contains("candara") { m = ("Arial", 0.9, 0.9, 1.22, nil) }
        else if f.contains("tahoma") { m = ("Verdana", 0.87, 0.87, 1.21, nil) }
        else if f.contains("century gothic") { m = ("Avenir Next", 1.05, 1.05, 1.23, nil) }
        else if f.contains("segoe") || f.contains("franklin") { m = ("Helvetica Neue", 0.95, 0.97, 1.2, nil) }
        else if f.contains("aptos") { m = ("Helvetica Neue", 0.98, 1.0, 1.2, nil) }
        else { m = ("Arial", 1, 1, 1.17, nil) }
        let mk = byFamily(m.0, weight: m.4)
        return .init(make: mk, scaleX: bold ? m.2 : m.1, lineK: m.3 / natural(mk))
    }

    static func startsRtl(_ s: String) -> Bool {
        for u in s.unicodeScalars {
            let v = u.value
            // العربية والعبرية وما يتبعهما
            if (0x0590...0x08FF).contains(v) || (0xFB1D...0xFDFF).contains(v) || (0xFE70...0xFEFF).contains(v) { return true }
            if u.properties.isAlphabetic { return false }
        }
        return false
    }

    static func roman(_ n0: Int) -> String {
        var n = n0
        let v = [1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1]
        let s = ["M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I"]
        var out = ""
        for i in v.indices { while n >= v[i] { out += s[i]; n -= v[i] } }
        return out
    }

    /// رموز Wingdings/Symbol الشائعة إلى مقابلها في يونيكود.
    static func mapBulletChar(_ ch: String?, _ font: String?) -> String {
        var c = ch ?? "•"
        // خطوط الرموز تُخزَّن أحيانًا في منطقة الاستخدام الخاص (U+F020..U+F0FF)
        if c.unicodeScalars.count == 1, let u = c.unicodeScalars.first, (0xF020...0xF0FF).contains(u.value), let s = UnicodeScalar(u.value - 0xF000) {
            c = String(Character(s))
        }
        let f = font?.lowercased() ?? ""
        if f.contains("wingdings") {
            let m: [String: String] = ["§": "▪", "Ø": "➢", "ü": "✔", "û": "✘", "q": "❑", "v": "❖", "n": "■", "l": "●", "Ú": "➤", "o": "□",
                                       "à": "→", "è": "➔", "ð": "⇨", "u": "◆", "w": "⬥", "Ÿ": "•", "¨": "◻", "¡": "○", "J": "☺",
                                       "F": "☞", "«": "★", "²": "✦", "Þ": "➢", "ß": "⇦", "ä": "⮚", "Ü": "➤"]
            return m[c] ?? "•"
        }
        if f.contains("sorts") || f.contains("dingbats") {
            let m: [String: String] = ["u": "◆", "l": "●", "n": "■", "H": "★", "4": "✔", "o": "❏", "q": "❑", "v": "❖", "Ø": "➘"]
            return m[c] ?? "•"
        }
        if f.contains("symbol") {
            let m: [String: String] = ["·": "•", "Ø": "⇒", "®": "→", "¨": "♦"]
            return m[c] ?? c
        }
        return c
    }
}
