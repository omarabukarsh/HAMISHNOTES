import Foundation
import UIKit
import CoreGraphics

// المخططات البيانية في محوّل PPTX: تُرسم من القيم المخزّنة داخل الملف (نقل لـ drawChart في أندرويد).

extension PptxRenderer {
    struct Series {
        let name: String
        let cats: [String]
        let vals: [Double?]
        let xs: [Double?]
        let color: ARGB
        let ser: XEl
    }

    private func cache(_ e: XEl?) -> [String?] {
        guard let e = e, let c = e.kid("strRef")?.kid("strCache") ?? e.kid("numRef")?.kid("numCache") ?? e.kid("strLit") ?? e.kid("numLit")
                ?? e.kid("multiLvlStrRef")?.kid("multiLvlStrCache")?.kidsNamed("lvl").first else { return [] }
        let n = Int(c.kid("ptCount")?.num("val") ?? 0)
        let pts = c.kidsNamed("pt")
        let size = max(n, (pts.map { Int($0.num("idx") ?? 0) }.max() ?? -1) + 1)
        guard size > 0, size < 100_000 else { return [] }
        var out = [String?](repeating: nil, count: size)
        for p in pts {
            let i = Int(p.num("idx") ?? -1)
            if i >= 0 && i < size { out[i] = p.kid("v")?.textContent }
        }
        return out
    }

    private func chartText(_ e: XEl?) -> String? {
        guard let rich = e?.kid("tx")?.kid("rich") else { return nil }
        return rich.kidsNamed("p").map { p in p.kidsNamed("r").map { $0.kid("t")?.textContent ?? "" }.joined() }.joined(separator: "\n")
    }

    private func spColor(_ ctx: Ctx, _ spPr: XEl?) -> ARGB? {
        guard let f = spPr?.kids.first(where: { ["solidFill", "gradFill", "noFill", "pattFill"].contains($0.name) }) else { return nil }
        switch f.name {
        case "solidFill": return color(ctx, f)
        case "gradFill": if case .grad(let st, _, _)? = fillFrom(ctx, f, nil) { return st.first?.1 }; return nil
        case "pattFill": return color(ctx, f.kid("fgClr"))
        default: return OColor.transparent
        }
    }

    private func accentFor(_ ctx: Ctx, _ i: Int) -> ARGB {
        let base = schemeColor(ctx, "accent\(i % 6 + 1)") ?? 0xFF4472C4
        let round = i / 6
        return round == 0 ? base : OColor.modHsl(base) { $0[2] = max(0, min(1, $0[2] * (1 - 0.25 * CGFloat(round)))) }
    }

    private func fmtNum(_ v: Double, _ pct: Bool = false) -> String {
        if pct { return "\(Int((v * 100).rounded()))%" }
        let a = abs(v)
        func trim(_ s: String) -> String {
            var t = s
            while t.contains(".") && (t.hasSuffix("0") || t.hasSuffix(".")) { t.removeLast() }
            return t
        }
        if a >= 1e6 && a.truncatingRemainder(dividingBy: 1e5) == 0 {
            let m = v / 1e6
            return (m.truncatingRemainder(dividingBy: 1) == 0 ? String(Int64(m)) : String(format: "%.1f", m)) + "M"
        }
        if v.truncatingRemainder(dividingBy: 1) == 0 && a < 1e15 { return String(Int64(v)) }
        return trim(String(format: a >= 10 ? "%.1f" : "%.2f", v))
    }

    /// خطوة محاور "جميلة" (1، 2، 5 × 10^n).
    private func niceStep(_ range: Double, _ target: Int = 6) -> Double {
        if range <= 0 { return 1 }
        let raw = range / Double(target)
        let p = pow(10, floor(log10(raw)))
        let m = raw / p
        return p * (m <= 1 ? 1 : m <= 2 ? 2 : m <= 2.5 ? 2.5 : m <= 5 ? 5 : 10)
    }

    /// نص بخط المخطط عند خط أساس معيّن. align: 0 يسار، 1 وسط، 2 يمين.
    private func label(_ g: CGContext, _ s: String, _ x: CGFloat, _ baseline: CGFloat, _ font: UIFont, _ col: ARGB, _ align: Int) {
        let a = NSAttributedString(string: s, attributes: [.font: font, .foregroundColor: UIColor(cgColor: OColor.cg(col))])
        let w = a.size().width
        let left = align == 1 ? x - w / 2 : align == 2 ? x - w : x
        UIGraphicsPushContext(g)
        a.draw(at: CGPoint(x: left, y: baseline - font.ascender))
        UIGraphicsPopContext()
    }

    private func textWidth(_ s: String, _ font: UIFont) -> CGFloat {
        NSAttributedString(string: s, attributes: [.font: font]).size().width
    }

    private func fillRect(_ g: CGContext, _ r: CGRect, _ c: ARGB) {
        g.setFillColor(OColor.cg(c))
        g.fill(r)
    }

    func drawChart(_ ctx: Ctx, _ root: XEl, _ box: CGRect) -> Bool {
        guard let chart = root.kid("chart"), let plot = chart.kid("plotArea") else { return false }
        let kinds: Set<String> = ["barChart", "bar3DChart", "lineChart", "line3DChart", "areaChart", "area3DChart", "pieChart", "pie3DChart",
                                  "doughnutChart", "scatterChart", "radarChart", "ofPieChart"]
        let groups = plot.kids.filter { kinds.contains($0.name) }
        if groups.isEmpty { return false }
        let g = ctx.g
        let baseSz = max(4, (root.kid("txPr")?.kidsNamed("p").first?.kid("pPr")?.kid("defRPr")?.num("sz") ?? 1000) / 100)
        let textCol = schemeColor(ctx, "tx1").map { OColor.withAlpha($0, 200) } ?? 0xFF595959
        let tf = typeface(ctx, "+mn-lt", false, false)
        let tfBold = typeface(ctx, "+mn-lt", true, false)
        func font(_ sz: CGFloat, bold: Bool = false) -> UIFont { (bold ? tfBold : tf).make(sz) }
        // خلفية المخطط
        if let c = spColor(ctx, root.kid("spPr")), OColor.a(c) > 0 { fillRect(g, box, c) }

        // السلاسل
        var sIdx = 0
        var all: [(XEl, [Series])] = []
        for gr in groups {
            let list = gr.kidsNamed("ser").map { ser -> Series in
                let i = Int(ser.kid("idx")?.num("val") ?? CGFloat(sIdx))
                sIdx += 1
                let name = cache(ser.kid("tx")).first.flatMap { $0 } ?? ser.kid("tx")?.kid("v")?.textContent ?? "Series \(i + 1)"
                let catsRaw = cache(ser.kid("cat") ?? ser.kid("xVal"))
                let vals = cache(ser.kid("val") ?? ser.kid("yVal")).map { $0.flatMap { Double($0) } }
                let xs = cache(ser.kid("xVal")).map { $0.flatMap { Double($0) } }
                let lineLike = gr.name.hasPrefix("line") || gr.name == "scatterChart"
                let col = spColor(ctx, ser.kid("spPr")) ?? (lineLike ? (ser.kid("spPr")?.kid("ln")?.kid("solidFill").flatMap { color(ctx, $0) } ?? accentFor(ctx, i)) : accentFor(ctx, i))
                return Series(name: name, cats: catsRaw.enumerated().map { $0.element ?? "\($0.offset + 1)" }, vals: vals, xs: xs, color: col, ser: ser)
            }
            all.append((gr, list))
        }
        let series = all.flatMap { $0.1 }
        if series.isEmpty { return false }

        // العنوان
        var top = box.minY + box.height * 0.03
        let titleEl = chart.kid("title")
        let deleted = chart.kid("autoTitleDeleted")?.attr("val") == "1"
        let firstKind = groups[0].name
        let pieLike = firstKind.hasPrefix("pie") || firstKind.hasPrefix("doughnut")
        // عنوان تلقائي باسم السلسلة: عند وجود عنصر العنوان، أو للدوائر ذات السلسلة الواحدة
        let title = chartText(titleEl) ?? (series.count == 1 && !deleted && (titleEl != nil || pieLike) ? series[0].name : nil)
        if let t = title {
            let tsz = (titleEl?.kid("tx")?.kid("rich")?.kidsNamed("p").first?.kid("pPr")?.kid("defRPr")?.num("sz")).map { $0 / 100 } ?? baseSz * 1.4
            for line in t.split(separator: "\n", omittingEmptySubsequences: false) {
                top += tsz
                label(g, String(line), box.midX, top, font(tsz, bold: true), textCol, 1)
            }
            top += tsz * 0.5
        }
        let isPie = pieLike || firstKind == "ofPieChart"

        // وسيلة الإيضاح
        let legend = chart.kid("legend")
        let legendPos = legend?.kid("legendPos")?.attr("val") ?? "r"
        var plotRect = CGRect(x: box.minX + box.width * 0.03, y: top, width: box.width * 0.94, height: box.maxY - box.height * 0.03 - top)
        let lf = font(baseSz)
        let entries: [(String, ARGB)] = isPie ? series[0].cats.indices.map { (series[0].cats[$0], pointColor(ctx, series[0], $0, true)) }
            : series.map { ($0.name, $0.color) }
        if legend != nil && !entries.isEmpty {
            let sw = baseSz * 0.8
            if legendPos == "r" || legendPos == "l" {
                let lw = min(entries.map { textWidth($0.0, lf) }.max()! + sw * 2.2, box.width * 0.4)
                let lh = CGFloat(entries.count) * baseSz * 1.5
                var ly = plotRect.midY - lh / 2
                let lx = legendPos == "r" ? plotRect.maxX - lw : plotRect.minX
                for (n, col) in entries {
                    fillRect(g, CGRect(x: lx, y: ly + baseSz * 0.35, width: sw, height: sw), col)
                    label(g, n, lx + sw * 1.6, ly + baseSz * 1.1, lf, textCol, 0)
                    ly += baseSz * 1.5
                }
                plotRect = legendPos == "r" ? CGRect(x: plotRect.minX, y: plotRect.minY, width: plotRect.width - lw - sw, height: plotRect.height)
                    : CGRect(x: plotRect.minX + lw + sw, y: plotRect.minY, width: plotRect.width - lw - sw, height: plotRect.height)
            } else {
                let widths = entries.map { textWidth($0.0, lf) + sw * 2.6 }
                var lx = plotRect.midX - min(widths.reduce(0, +), plotRect.width) / 2
                let ly = legendPos == "t" ? plotRect.minY : plotRect.maxY - baseSz * 1.4
                for (k, e) in entries.enumerated() {
                    fillRect(g, CGRect(x: lx, y: ly + baseSz * 0.35, width: sw, height: sw), e.1)
                    label(g, e.0, lx + sw * 1.6, ly + baseSz * 1.1, lf, textCol, 0)
                    lx += widths[k]
                }
                plotRect = legendPos == "t" ? CGRect(x: plotRect.minX, y: plotRect.minY + baseSz * 1.8, width: plotRect.width, height: plotRect.height - baseSz * 1.8)
                    : CGRect(x: plotRect.minX, y: plotRect.minY, width: plotRect.width, height: plotRect.height - baseSz * 1.8)
            }
        }

        if isPie { drawPie(ctx, groups[0], series[0], plotRect, baseSz); return true }

        // المحاور
        let valAx = plot.kidsNamed("valAx").first
        let horizontal = groups.contains { $0.name.hasPrefix("bar") && $0.kid("barDir")?.attr("val") == "bar" }
        let grouping = groups[0].kid("grouping")?.attr("val") ?? "clustered"
        let stacked = grouping == "stacked" || grouping == "percentStacked"
        let percent = grouping == "percentStacked"
        let scatter = firstKind == "scatterChart"
        let nCat = max(1, series.map { max($0.vals.count, $0.cats.count) }.max() ?? 1)
        let cats = series.max { $0.cats.count < $1.cats.count }?.cats ?? []

        var vMin: Double, vMax: Double
        if stacked {
            let pos = (0..<nCat).map { k in series.reduce(0.0) { $0 + max(0, k < $1.vals.count ? ($1.vals[k] ?? 0) : 0) } }
            let neg = (0..<nCat).map { k in series.reduce(0.0) { $0 + min(0, k < $1.vals.count ? ($1.vals[k] ?? 0) : 0) } }
            vMax = percent ? 1 : pos.max() ?? 1
            vMin = percent ? (neg.contains { $0 < 0 } ? -1 : 0) : neg.min() ?? 0
        } else {
            let v = series.flatMap { $0.vals.compactMap { $0 } }
            vMax = v.max() ?? 1
            vMin = v.min() ?? 0
            if vMin > 0 { vMin = 0 }
            if vMax < 0 { vMax = 0 }
        }
        if let m = valAx?.kid("scaling")?.kid("max")?.num("val") { vMax = Double(m) }
        if let m = valAx?.kid("scaling")?.kid("min")?.num("val") { vMin = Double(m) }
        if vMax == vMin { vMax = vMin + 1 }
        let step = valAx?.kid("majorUnit")?.num("val").map { Double($0) }.flatMap { $0 > 0 ? $0 : nil } ?? niceStep(vMax - vMin)
        let lo = floor(vMin / step) * step
        let hi = max(lo + step, ceil(vMax / step - 1e-9) * step)
        var ticks: [Double] = []
        var t = lo
        while t <= hi + step * 1e-6 && ticks.count < 200 { ticks.append(t); t += step }
        let tickLabels = ticks.map { fmtNum($0, percent) }
        let axisF = font(baseSz)
        let showVal = valAx?.kid("delete")?.attr("val") != "1"
        let catAx = plot.kidsNamed("catAx").first ?? (plot.kidsNamed("valAx").count > 1 ? plot.kidsNamed("valAx")[1] : nil)
        let showCat = catAx?.kid("delete")?.attr("val") != "1"

        // مساحة التسميات
        let labelW: CGFloat = horizontal ? (showCat ? cats.map { textWidth($0, axisF) }.max() ?? 0 : 0)
            : (showVal ? tickLabels.map { textWidth($0, axisF) }.max() ?? 0 : 0)
        let pr = CGRect(x: plotRect.minX + labelW + baseSz * 0.6, y: plotRect.minY + baseSz * 0.5,
                        width: plotRect.width - labelW - baseSz * 1.1, height: plotRect.height - baseSz * 2.1)
        if pr.width <= 4 || pr.height <= 4 { return false }
        if let c = spColor(ctx, plot.kid("spPr")), OColor.a(c) > 0 { fillRect(g, pr, c) }
        let grid = valAx?.kid("majorGridlines") != nil
        func vPos(_ v: Double) -> CGFloat {
            horizontal ? pr.minX + CGFloat((v - lo) / (hi - lo)) * pr.width : pr.maxY - CGFloat((v - lo) / (hi - lo)) * pr.height
        }
        func line(_ a: CGPoint, _ b: CGPoint, _ c: ARGB, _ w: CGFloat) {
            g.setStrokeColor(OColor.cg(c))
            g.setLineWidth(w)
            g.move(to: a)
            g.addLine(to: b)
            g.strokePath()
        }
        for (k, tv) in ticks.enumerated() {
            let p = vPos(tv)
            if horizontal {
                if grid { line(CGPoint(x: p, y: pr.minY), CGPoint(x: p, y: pr.maxY), 0xFFD9D9D9, 0.75) }
                if showVal { label(g, tickLabels[k], p, pr.maxY + baseSz * 1.3, axisF, textCol, 1) }
            } else {
                if grid { line(CGPoint(x: pr.minX, y: p), CGPoint(x: pr.maxX, y: p), 0xFFD9D9D9, 0.75) }
                if showVal { label(g, tickLabels[k], pr.minX - baseSz * 0.4, p + baseSz * 0.35, axisF, textCol, 2) }
            }
        }
        // محور الفئات
        let zero = vPos(min(max(0, lo), hi))
        if horizontal { line(CGPoint(x: zero, y: pr.minY), CGPoint(x: zero, y: pr.maxY), 0xFFBFBFBF, 0.75) }
        else { line(CGPoint(x: pr.minX, y: zero), CGPoint(x: pr.maxX, y: zero), 0xFFBFBFBF, 0.75) }

        let catW = (horizontal ? pr.height : pr.width) / CGFloat(nCat)
        func catPos(_ k: Int) -> CGFloat { horizontal ? pr.maxY - catW * (CGFloat(k) + 0.5) : pr.minX + catW * (CGFloat(k) + 0.5) }
        if scatter {
            let xsAll = series.flatMap { $0.xs.compactMap { $0 } }
            let xLo = xsAll.min() ?? 0
            var xHi = xsAll.max() ?? 1
            if xHi == xLo { xHi = xLo + 1 }
            let xStep = niceStep(xHi - min(0, xLo))
            let x0 = floor(min(0, xLo) / xStep) * xStep, x1 = max(x0 + xStep, ceil(xHi / xStep) * xStep)
            func xPos(_ x: Double) -> CGFloat { pr.minX + CGFloat((x - x0) / (x1 - x0)) * pr.width }
            var tx = x0
            var guardN = 0
            while tx <= x1 + xStep * 1e-6 && guardN < 200 { label(g, fmtNum(tx), xPos(tx), pr.maxY + baseSz * 1.3, axisF, textCol, 1); tx += xStep; guardN += 1 }
            let scStyle = groups[0].kid("scatterStyle")?.attr("val") ?? "marker"
            for s in series {
                let pts: [CGPoint] = s.vals.indices.compactMap { k in
                    guard let y = s.vals[k] else { return nil }
                    let x = k < s.xs.count ? (s.xs[k] ?? Double(k + 1)) : Double(k + 1)
                    return CGPoint(x: xPos(x), y: vPos(y))
                }
                let noLine = s.ser.kid("spPr")?.kid("ln")?.kid("noFill") != nil || scStyle == "marker"
                if !noLine && pts.count > 1 {
                    g.setStrokeColor(OColor.cg(s.color)); g.setLineWidth(2)
                    g.addLines(between: pts); g.strokePath()
                }
                g.setFillColor(OColor.cg(s.color))
                for p in pts { g.fillEllipse(in: CGRect(x: p.x - 2.5, y: p.y - 2.5, width: 5, height: 5)) }
            }
            return true
        }
        if showCat {
            let maxW = catW * 0.95
            for (k, lab) in cats.prefix(nCat).enumerated() {
                let w = textWidth(lab, axisF)
                let f = !horizontal && w > maxW ? font(baseSz * max(0.55, maxW / w)) : axisF
                if horizontal { label(g, lab, pr.minX - baseSz * 0.4, catPos(k) + baseSz * 0.35, f, textCol, 2) }
                else { label(g, lab, catPos(k), pr.maxY + baseSz * 1.3, f, textCol, 1) }
            }
        }
        for (gr, list) in all {
            let kind = gr.name
            if kind.hasPrefix("bar") {
                let gap = (gr.kid("gapWidth")?.num("val") ?? 150) / 100
                let overlap = (gr.kid("overlap")?.num("val") ?? (stacked ? 100 : 0)) / 100
                let n = CGFloat(list.count)
                let denom = gap + (stacked ? 1 : n - (n - 1) * overlap)
                let barW = catW / max(0.01, denom)
                var posAcc = [Double](repeating: 0, count: nCat), negAcc = [Double](repeating: 0, count: nCat)
                for (si, s) in list.enumerated() {
                    for k in 0..<nCat {
                        guard k < s.vals.count, var v = s.vals[k] else { continue }
                        if percent {
                            let tot = list.reduce(0.0) { $0 + abs(k < $1.vals.count ? ($1.vals[k] ?? 0) : 0) }
                            v = tot == 0 ? 0 : v / tot
                        }
                        var base = 0.0
                        if stacked { if v >= 0 { base = posAcc[k]; posAcc[k] += v } else { base = negAcc[k]; negAcc[k] += v } }
                        let off = catW * (gap / max(0.01, denom)) / 2 + (stacked ? 0 : CGFloat(si) * barW * (1 - overlap))
                        let a = vPos(base), b = vPos(base + v)
                        let r: CGRect
                        if horizontal {
                            let yBottom = catPos(k) + catW / 2 - off
                            r = CGRect(x: min(a, b), y: yBottom - barW, width: abs(b - a), height: barW)
                        } else {
                            let x = catPos(k) - catW / 2 + off
                            r = CGRect(x: x, y: min(a, b), width: barW, height: abs(b - a))
                        }
                        fillRect(g, r, pointColor(ctx, s, k, gr.kid("varyColors")?.attr("val") == "1" && list.count == 1))
                        dataLabel(ctx, gr, s, v, percent, r, horizontal, baseSz)
                    }
                }
            } else if kind.hasPrefix("line") || kind.hasPrefix("area") {
                var acc = [Double](repeating: 0, count: nCat)
                let area = kind.hasPrefix("area")
                for s in list {
                    var pts: [CGPoint] = [], basePts: [CGPoint] = []
                    for k in 0..<nCat {
                        guard k < s.vals.count, var v = s.vals[k] else { continue }
                        if percent {
                            let tot = list.reduce(0.0) { $0 + abs(k < $1.vals.count ? ($1.vals[k] ?? 0) : 0) }
                            v = tot == 0 ? 0 : v / tot
                        }
                        let b = stacked ? acc[k] : 0
                        if stacked { acc[k] += v }
                        pts.append(CGPoint(x: catPos(k), y: vPos(b + v)))
                        basePts.append(CGPoint(x: catPos(k), y: vPos(b)))
                    }
                    if pts.isEmpty { continue }
                    let path = CGMutablePath()
                    path.addLines(between: pts)
                    if area {
                        for p in basePts.reversed() { path.addLine(to: p) }
                        path.closeSubpath()
                        g.addPath(path)
                        g.setFillColor(OColor.cg(s.color))
                        g.fillPath()
                    } else {
                        let w = (s.ser.kid("spPr")?.kid("ln")?.num("w") ?? 28575) / EMU
                        g.saveGState()
                        g.addPath(path)
                        g.setStrokeColor(OColor.cg(s.color)); g.setLineWidth(w); g.setLineJoin(.round)
                        g.strokePath()
                        g.restoreGState()
                        let marker = s.ser.kid("marker")?.kid("symbol")?.attr("val") ?? (gr.kid("marker")?.attr("val") == "0" ? "none" : "circle")
                        if marker != "none" {
                            g.setFillColor(OColor.cg(s.color))
                            let r = w * 1.4
                            for p in pts { g.fillEllipse(in: CGRect(x: p.x - r, y: p.y - r, width: 2 * r, height: 2 * r)) }
                        }
                    }
                }
            }
        }
        return true
    }

    private func pointColor(_ ctx: Ctx, _ s: Series, _ k: Int, _ vary: Bool) -> ARGB {
        if let dpt = s.ser.kidsNamed("dPt").first(where: { Int($0.kid("idx")?.num("val") ?? -1) == k }), let c = spColor(ctx, dpt.kid("spPr")) { return c }
        return vary ? accentFor(ctx, k) : s.color
    }

    private func dataLabel(_ ctx: Ctx, _ gr: XEl, _ s: Series, _ v: Double, _ pct: Bool, _ r: CGRect, _ horizontal: Bool, _ sz: CGFloat) {
        guard let dl = s.ser.kid("dLbls") ?? gr.kid("dLbls"), dl.kid("showVal")?.attr("val") == "1" else { return }
        let f = UIFont.systemFont(ofSize: sz)
        let t = fmtNum(v, pct)
        if horizontal { label(ctx.g, t, r.maxX + sz * 0.3, r.midY + sz * 0.35, f, 0xFF404040, 0) }
        else { label(ctx.g, t, r.midX, r.minY - sz * 0.3, f, 0xFF404040, 1) }
    }

    private func drawPie(_ ctx: Ctx, _ gr: XEl, _ s: Series, _ area: CGRect, _ sz: CGFloat) {
        let g = ctx.g
        let vals = s.vals.map { abs($0 ?? 0) }
        let total = vals.reduce(0, +)
        guard total > 0 else { return }
        let d = min(area.width, area.height) * 0.9
        let oval = CGRect(x: area.midX - d / 2, y: area.midY - d / 2, width: d, height: d)
        var ang = -90 + (gr.kid("firstSliceAng")?.num("val") ?? 0)
        let hole: CGFloat = gr.name == "doughnutChart" ? (gr.kid("holeSize")?.num("val") ?? 50) / 100 : 0
        let dl = s.ser.kid("dLbls") ?? gr.kid("dLbls")
        let showPct = dl?.kid("showPercent")?.attr("val") == "1"
        let showVal = dl?.kid("showVal")?.attr("val") == "1"
        let c = CGPoint(x: oval.midX, y: oval.midY)
        for (k, v) in vals.enumerated() {
            let sweep = CGFloat(v / total * 360)
            let col = pointColor(ctx, s, k, true)
            let p = CGMutablePath()
            if hole > 0 {
                let ring = d / 2 * (1 - hole)
                let rr = d / 2 - ring / 2
                PptxShapes.addArc(p, CGRect(x: c.x - rr, y: c.y - rr, width: 2 * rr, height: 2 * rr), ang, sweep, moveFirst: true)
                g.saveGState()
                g.addPath(p)
                g.setStrokeColor(OColor.cg(col)); g.setLineWidth(ring)
                g.strokePath()
                g.restoreGState()
            } else {
                p.move(to: c)
                PptxShapes.addArc(p, oval, ang, sweep)
                p.closeSubpath()
                g.addPath(p)
                g.setFillColor(OColor.cg(col))
                g.fillPath()
                g.addPath(p)
                g.setStrokeColor(OColor.cg(OColor.white)); g.setLineWidth(1)
                g.strokePath()
            }
            if (showPct || showVal) && sweep > 8 {
                let mid = (ang + sweep / 2) * .pi / 180
                let rr = d / 2 * (hole > 0 ? (1 + hole) / 2 : 0.65)
                let txt = showPct ? "\(Int((v / total * 100).rounded()))%" : fmtNum(v)
                label(g, txt, c.x + cos(mid) * rr, c.y + sin(mid) * rr + sz * 0.35, UIFont.boldSystemFont(ofSize: sz), OColor.white, 1)
            }
            ang += sweep
        }
    }
}
