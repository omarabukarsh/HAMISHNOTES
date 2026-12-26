import UIKit

/// ملف PDF للملخص بنفس شكل الدرج: عناوين بمستوييها، بنود بعلاماتها، شارات، جداول، مصفوفات، وصور.
final class SummaryPdf {
    struct Section { var title: String; var docId: String; var blocks: [SBlock] }

    private static let page = CGRect(x: 0, y: 0, width: 595, height: 842)
    private static let margin: CGFloat = 50
    private let contentW = SummaryPdf.page.width - 2 * SummaryPdf.margin
    private var y: CGFloat = 0
    private var started = false
    private let ctx: UIGraphicsPDFRendererContext

    private init(_ c: UIGraphicsPDFRendererContext) { ctx = c }

    static func data(_ title: String, _ sections: [Section]) -> Data {
        var out = Data()
        // الملف بألوان الورق دائمًا (لا يتأثر بالمظهر الداكن)
        UITraitCollection(userInterfaceStyle: .light).performAsCurrent {
            out = UIGraphicsPDFRenderer(bounds: page).pdfData { c in SummaryPdf(c).write(title, sections) }
        }
        return out
    }

    // ---------- الألوان والخطوط ----------

    private static let ink = UIColor(argb: 0xFF1A2230)
    private static let navy = UIColor(argb: 0xFF1B365D)
    private static let gold = UIColor(argb: 0xFF1265DB)
    private static let goldDeep = UIColor(argb: 0xFF0E52B4)
    private static let goldSoft = UIColor(argb: 0xFFE3EDFC)
    private static let line = UIColor(argb: 0xFFE4DFD3)
    private static func font(_ size: CGFloat, _ bold: Bool = false) -> UIFont {
        UIFont(name: bold ? "Almarai-ExtraBold" : "Almarai-Regular", size: size) ?? Fonts.ui(size, bold: bold)
    }

    private struct Style { var size: CGFloat; var bold = false; var color = SummaryPdf.ink; var spacing: CGFloat = 1.25 }
    private let titleS = Style(size: 21, bold: true, color: navy, spacing: 1.2)
    private let sectionS = Style(size: 17, bold: true, color: goldDeep, spacing: 1.2)
    private let headS = Style(size: 15, bold: true, color: navy)
    private let subS = Style(size: 13, bold: true, color: navy)
    private let bodyS = Style(size: 11.5, spacing: 1.45)
    private let labelS = Style(size: 11.5, bold: true, spacing: 1.3)
    private let markS = Style(size: 11.5, bold: true, color: goldDeep, spacing: 1.45)
    private let cellS = Style(size: 10)
    private let cellHeadS = Style(size: 10, bold: true)

    private func text(_ s: String, _ st: Style, emphasis: [String] = [], rtl: Bool? = nil) -> NSAttributedString {
        let p = NSMutableParagraphStyle()
        let right = rtl ?? Summary.rtl(s)
        p.baseWritingDirection = right ? .rightToLeft : .leftToRight
        p.alignment = right ? .right : .left
        p.lineHeightMultiple = st.spacing
        let a = NSMutableAttributedString(string: s, attributes: [.font: SummaryPdf.font(st.size, st.bold), .foregroundColor: st.color, .paragraphStyle: p])
        for r in Summary.emphasisRanges(s, emphasis) {
            a.addAttributes([.font: SummaryPdf.font(st.size, true), .backgroundColor: SummaryPdf.goldSoft], range: NSRange(r, in: s))
        }
        return a
    }

    private func height(_ a: NSAttributedString, _ w: CGFloat) -> CGFloat {
        ceil(a.boundingRect(with: CGSize(width: w, height: 100_000), options: [.usesLineFragmentOrigin, .usesFontLeading], context: nil).height)
    }

    private func width(_ a: NSAttributedString) -> CGFloat { ceil(a.size().width) }

    private func draw(_ a: NSAttributedString, _ x: CGFloat, _ top: CGFloat, _ w: CGFloat, _ h: CGFloat) {
        a.draw(with: CGRect(x: x, y: top, width: w, height: h + 4), options: [.usesLineFragmentOrigin, .usesFontLeading], context: nil)
    }

    // ---------- الصفحات ----------

    private func newPage() {
        ctx.beginPage()
        started = true
        y = SummaryPdf.margin
    }

    private func ensure(_ h: CGFloat) {
        if !started || (y + h > SummaryPdf.page.height - SummaryPdf.margin && y > SummaryPdf.margin) { newPage() }
    }

    private func put(_ a: NSAttributedString, _ before: CGFloat, _ after: CGFloat) {
        let h = height(a, contentW)
        ensure(before + h)
        if y > SummaryPdf.margin { y += before }
        draw(a, SummaryPdf.margin, y, contentW, h)
        y += h + after
    }

    private func rule(_ w: CGFloat) {
        let p = UIBezierPath()
        p.move(to: CGPoint(x: SummaryPdf.margin, y: y))
        p.addLine(to: CGPoint(x: SummaryPdf.margin + w, y: y))
        p.lineWidth = 1.2
        SummaryPdf.gold.setStroke()
        p.stroke()
    }

    private func write(_ title: String, _ sections: [Section]) {
        newPage()
        put(text(title, titleS), 0, 6)
        rule(contentW)
        y += 14
        for s in sections {
            let first = s.blocks.first { $0.para != nil || $0.heading != nil }
            let docRtl = first.map { Summary.rtl($0.plain) } ?? false
            if !s.title.isEmpty {
                put(text(s.title, sectionS), 18, 4)
                rule(60)
                y += 10
            }
            for b in s.blocks { autoreleasepool { block(b, s.docId, docRtl) } }
        }
    }

    private func block(_ b: SBlock, _ doc: String, _ docRtl: Bool) {
        switch b {
        case .heading(let h):
            if h.level > 1 { put(text(h.text, subS), 6, 3) } else { put(text(h.text, headS), 10, 4) }
        case .para(let p): para(p)
        case .table(let t): table(t)
        case .image(let i): image(i, doc, docRtl)
        }
    }

    private func para(_ b: SPara) {
        if b.style != .tag, let g = MatrixText.pieces(b.text) { matrix(b, g); return }
        switch b.style {
        case .tag: put(text(b.text, markS), 4, 3)
        case .label: put(text(b.text, labelS), 4, 3)
        case .item: item(b)
        case .text:
            let parts = TextTidy.pieces(b.text, 900)
            for (k, t) in parts.enumerated() { put(text(t, bodyS, emphasis: b.emphasis, rtl: Summary.rtl(b.text)), 0, k == parts.count - 1 ? 7 : 0) }
        }
    }

    /// العلامة في الهامش والنص بجانبها، من جهة بداية النص.
    private func item(_ b: SPara) {
        let rtl = Summary.rtl(b.text)
        let m = text(ParaView.sign(b), markS, rtl: rtl)
        let mw = width(m)
        let lead = max(14, mw + 6)
        let pad = 16 * CGFloat(b.level)
        let w = contentW - pad - lead
        let left = SummaryPdf.margin
        let parts = TextTidy.pieces(b.text, 900)
        for (k, t) in parts.enumerated() {
            let a = text(t, bodyS, emphasis: b.emphasis, rtl: rtl)
            let h = height(a, w)
            ensure(h + 1)
            if k == 0 { draw(m, rtl ? left + contentW - pad - mw : left + pad, y, mw + 2, height(m, mw + 2)) }
            draw(a, rtl ? left : left + pad + lead, y, w, h)
            y += h + (k == parts.count - 1 ? 4 : 0)
        }
    }

    // ---------- المصفوفات ----------

    private struct Part { var w: CGFloat; var h: CGFloat; var draw: (CGFloat, CGFloat) -> Void }

    private func matrix(_ b: SPara, _ pieces: [MatrixText.Piece]) {
        let from = SummaryPdf.margin + 16 * CGFloat(b.level)
        let room = SummaryPdf.margin + contentW - from
        let gap: CGFloat = 7
        var parts: [Part] = []
        if !b.marker.isEmpty { parts.append(words(b.marker, markS, [], room)) }
        for p in pieces {
            switch p {
            case .matrix(let m): parts.append(grid(m, room))
            case .text(let t): parts.append(words(t, MatrixView.arrows(t) ? markS : bodyS, b.emphasis, room))
            }
        }
        // أسطر المعادلة: ما لا يسعه السطر ينتقل إلى الذي بعده
        var rows: [[Part]] = []
        var used: CGFloat = 0
        for p in parts {
            if !rows.isEmpty && used + gap + p.w <= room { rows[rows.count - 1].append(p); used += gap + p.w } else { rows.append([p]); used = p.w }
        }
        y += 2
        for r in rows {
            let high = r.map { $0.h }.max() ?? 0
            ensure(high + 6)
            var x = from
            for p in r { p.draw(x, y + (high - p.h) / 2); x += p.w + gap }
            y += high + 6
        }
        y += 2
    }

    private func words(_ s: String, _ st: Style, _ emphasis: [String], _ room: CGFloat) -> Part {
        let a = text(s, st, emphasis: emphasis)
        let w = min(width(a) + 4, room), h = height(a, w)
        return Part(w: w, h: h) { [unowned self] x, top in self.draw(a, x, top, w, h) }
    }

    private func grid(_ m: MatrixText.Matrix, _ room: CGFloat) -> Part {
        let cols = m.rows.first?.count ?? 0
        func widths(_ size: CGFloat) -> [CGFloat] {
            let f = SummaryPdf.font(size)
            return (0..<cols).map { c in m.rows.map { r in ceil((r[c] as NSString).size(withAttributes: [.font: f]).width) }.max() ?? 0 }
        }
        func total(_ ws: [CGFloat], _ k: CGFloat) -> CGFloat {
            var sum = ws.reduce(0, +)
            sum += k * (12 * CGFloat(ws.count - 1) + 14 + (m.split > 0 ? 4 : 0))
            return sum
        }
        // الأعرض من الصفحة يُصغّر ليسعها
        let k = min(1, room / max(1, total(widths(bodyS.size), 1)))
        let size = bodyS.size * k
        let ws = widths(size)
        let w = total(ws, k), rowH = 17 * k
        let h = CGFloat(m.rows.count) * rowH + 5
        let attrs: [NSAttributedString.Key: Any] = [.font: SummaryPdf.font(size), .foregroundColor: SummaryPdf.ink]
        return Part(w: w, h: h) { x, top in
            SummaryPdf.ink.setStroke()
            for (edge, d) in [(x, CGFloat(4)), (x + w, CGFloat(-4))] {
                let p = UIBezierPath()
                p.move(to: CGPoint(x: edge + d, y: top)); p.addLine(to: CGPoint(x: edge, y: top))
                p.addLine(to: CGPoint(x: edge, y: top + h)); p.addLine(to: CGPoint(x: edge + d, y: top + h))
                p.lineWidth = 1
                p.stroke()
            }
            var at = x + 7 * k
            for c in 0..<cols {
                if m.split > 0 && c == m.split {
                    let p = UIBezierPath()
                    p.move(to: CGPoint(x: at - 4 * k, y: top + 2)); p.addLine(to: CGPoint(x: at - 4 * k, y: top + h - 2))
                    p.lineWidth = 0.7
                    SummaryPdf.ink.withAlphaComponent(0.6).setStroke()
                    p.stroke()
                    at += 4 * k
                }
                for (r, row) in m.rows.enumerated() {
                    let s = row[c] as NSString
                    let z = s.size(withAttributes: attrs)
                    s.draw(at: CGPoint(x: at + (ws[c] - z.width) / 2, y: top + 2.5 + CGFloat(r) * rowH + (rowH - z.height) / 2), withAttributes: attrs)
                }
                at += ws[c] + 12 * k
            }
        }
    }

    // ---------- الجداول والصور ----------

    private func table(_ t: STable) {
        let cols = max(1, t.rows.map { $0.count }.max() ?? 1)
        let colW = contentW / CGFloat(cols)
        let left = SummaryPdf.margin
        y += 4
        for (ri, row) in t.rows.enumerated() {
            let cells: [NSAttributedString] = (0..<cols).map { ci in
                let bold = t.header && (ri == 0 || (t.tidy && ci == 0))
                let cell = ci < row.count ? row[ci] : ""
                let s = t.tidy ? Summary.cellLines(cell).map { ($0.marker.isEmpty ? "" : $0.marker + " ") + $0.text }.joined(separator: "\n") : cell
                return text(s, bold ? cellHeadS : cellS)
            }
            let hs = cells.map { height($0, max(10, colW - 10)) }
            let rowH = (hs.max() ?? 0) + 10
            ensure(rowH)
            if t.header && ri == 0 {
                UIColor(argb: 0xFFE8EDF5).setFill()
                UIRectFill(CGRect(x: left, y: y, width: contentW, height: rowH))
            }
            for (ci, a) in cells.enumerated() {
                let x = left + CGFloat(ci) * colW
                let p = UIBezierPath(rect: CGRect(x: x, y: y, width: colW, height: rowH))
                p.lineWidth = 0.8
                SummaryPdf.line.setStroke()
                p.stroke()
                draw(a, x + 5, y + 5, max(10, colW - 10), hs[ci])
            }
            y += rowH
        }
        y += 8
    }

    private func image(_ b: SImage, _ doc: String, _ rtl: Bool) {
        guard let img = SummaryImages.load(doc, b.file, 1500) else { return }
        var w = contentW * SummaryImageView.share(b)
        var h = w / max(0.01, b.aspect)
        let room = SummaryPdf.page.height - 2 * SummaryPdf.margin - 16
        if h > room { w *= room / h; h = room }
        ensure(h + 14)
        y += 4
        let r = CGRect(x: rtl ? SummaryPdf.margin + contentW - w : SummaryPdf.margin, y: y, width: w, height: h)
        img.draw(in: r)
        if !b.free {
            let p = UIBezierPath(rect: r)
            p.lineWidth = 0.8
            SummaryPdf.line.setStroke()
            p.stroke()
        }
        y += h + 10
    }
}
