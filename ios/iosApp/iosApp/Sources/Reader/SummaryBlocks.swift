import SwiftUI
import ImageIO

// أجزاء الملخص كما تظهر في الدرج: عنوان، فقرة أو بند بمستواه، شارة، جدول، مصفوفة، صورة.

/// سطر بين كلماته مصفوفات أو علامات: ينتقل ما لا يسعه إلى السطر التالي، وكل سطر في وسط ارتفاعه.
struct MatrixFlow: Layout {
    var gap: CGFloat = 9
    var rowGap: CGFloat = 8

    private struct Row { var items: [(Int, CGSize)] = []; var w: CGFloat = 0; var h: CGFloat = 0 }

    private func rows(_ width: CGFloat, _ subviews: Subviews) -> [Row] {
        var out: [Row] = []
        var cur = Row()
        for i in subviews.indices {
            let s = subviews[i].sizeThatFits(ProposedViewSize(width: width, height: nil))
            let need = cur.items.isEmpty ? s.width : cur.w + gap + s.width
            if !cur.items.isEmpty && need > width { out.append(cur); cur = Row() }
            cur.w = cur.items.isEmpty ? s.width : cur.w + gap + s.width
            cur.h = max(cur.h, s.height)
            cur.items.append((i, s))
        }
        if !cur.items.isEmpty { out.append(cur) }
        return out
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let w = proposal.width ?? 10_000
        let rs = rows(w, subviews)
        var h: CGFloat = 0
        var wide: CGFloat = 0
        for r in rs { h += r.h; wide = max(wide, r.w) }
        h += rowGap * CGFloat(max(0, rs.count - 1))
        return CGSize(width: min(w, wide), height: h)
    }

    func placeSubviews(in b: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var y = b.minY
        for r in rows(b.width, subviews) {
            var x = b.minX
            for (i, s) in r.items {
                subviews[i].place(at: CGPoint(x: x, y: y + (r.h - s.height) / 2), proposal: ProposedViewSize(width: s.width, height: s.height))
                x += s.width + gap
            }
            y += r.h + rowGap
        }
    }
}

/// الاتجاه من النص نفسه، لا من لغة الواجهة.
struct ByText<Content: View>: View {
    let text: String
    @ViewBuilder let content: () -> Content
    var body: some View {
        content()
            .frame(maxWidth: .infinity, alignment: .leading)
            .multilineTextAlignment(.leading)
            .environment(\.layoutDirection, Summary.rtl(text) ? .rightToLeft : .leftToRight)
    }
}

/// نص تحت أرقامه المشكوك فيها خط منقّط؛ ضغطة على الرقم تزيله. shift = بداية هذا النص من النص الذي حُسبت فيه المواضع.
struct DoubtText: View {
    let text: String
    var emphasis: [String] = []
    var doubts: [Doubt] = []
    var onDoubt: ((Doubt) -> Void)? = nil
    var shift = 0
    var font: Font
    var heavy: Font? = nil
    var color: Color = Palette.textPrimary

    var body: some View {
        Text(attributed)
            .font(font).foregroundColor(color)
            // الرقم رابط داخلي: لونه لون النص، والضغطة عليه وحده لا تفتح قائمة الجزء
            .tint(color)
            .environment(\.openURL, OpenURLAction { url in
                guard url.scheme == "doubt", let i = Int(url.host ?? ""), doubts.indices.contains(i) else { return .systemAction }
                onDoubt?(doubts[i])
                return .handled
            })
    }

    private var attributed: AttributedString {
        var a = AttributedString(text)
        for r in Summary.emphasisRanges(text, emphasis) {
            guard let lo = AttributedString.Index(r.lowerBound, within: a), let hi = AttributedString.Index(r.upperBound, within: a) else { continue }
            if let h = heavy { a[lo..<hi].font = h }
            a[lo..<hi].backgroundColor = Palette.goldSoft
        }
        for (i, d) in doubts.enumerated() {
            guard let r = Range(NSRange(location: d.at - shift, length: d.len), in: text),
                  let lo = AttributedString.Index(r.lowerBound, within: a), let hi = AttributedString.Index(r.upperBound, within: a) else { continue }
            a[lo..<hi].underlineStyle = Text.LineStyle(pattern: .dot, color: Palette.doubt)
            if onDoubt != nil { a[lo..<hi].link = URL(string: "doubt://\(i)") }
        }
        return a
    }
}

/// شارة مثل «HY».
struct SummaryBadge: View {
    let text: String
    var body: some View {
        Text(text).font(Fonts.sans(12, .bold)).foregroundColor(Palette.gold)
            .padding(.horizontal, 8).padding(.vertical, 1)
            .overlay(RoundedRectangle(cornerRadius: 9).stroke(Palette.gold, lineWidth: 1))
    }
}

/// فقرة أو بند بعلامته ومستواه أو عنوان صغير أو شارة.
struct ParaView: View {
    let b: SPara
    var onDoubt: ((Doubt) -> Void)? = nil

    /// العلامة كما تظهر: الشرطة للمستوى الداخلي، والسهم باتجاه النص.
    static func sign(_ b: SPara) -> String {
        if b.level > 0 && b.marker == "•" { return "–" }
        return b.marker == "→" && Summary.rtl(b.text) ? "←" : b.marker
    }

    var body: some View {
        let grids: [MatrixText.Piece]? = b.doubts.isEmpty && b.style != .tag ? MatrixText.pieces(b.text) : nil
        ByText(text: b.text) {
            switch b.style {
            case .tag: SummaryBadge(text: b.text)
            case .item:
                HStack(alignment: grids == nil ? .firstTextBaseline : .center, spacing: 8) {
                    Text(ParaView.sign(b)).font(Fonts.sans(15, .bold)).foregroundColor(Palette.gold).frame(minWidth: 14, alignment: .leading)
                    if let g = grids { MatrixView(pieces: g, emphasis: b.emphasis) } else { plain }
                }
                .padding(.leading, 22 * CGFloat(b.level))
            default:
                if let g = grids { MatrixView(pieces: g, emphasis: b.emphasis).padding(.leading, 22 * CGFloat(b.level)) } else { plain }
            }
        }
    }

    private var plain: some View {
        DoubtText(text: b.text, emphasis: b.emphasis, doubts: b.doubts, onDoubt: onDoubt,
                  font: Fonts.sans(15, b.style == .label ? .bold : .regular), heavy: Fonts.sans(15, .heavy))
            .lineSpacing(b.style == .text ? 10 : 7)
            .fixedSize(horizontal: false, vertical: true)
    }
}

/// معادلة فيها مصفوفات: كل مصفوفة شبكة بين قوسين مربعين، وما بينها في وسط ارتفاعها.
struct MatrixView: View {
    let pieces: [MatrixText.Piece]
    let emphasis: [String]
    var body: some View {
        MatrixFlow {
            ForEach(Array(pieces.enumerated()), id: \.offset) { _, p in
                switch p {
                case .matrix(let m): MatrixGrid(m: m)
                case .text(let t):
                    DoubtText(text: t, emphasis: emphasis, font: Fonts.sans(15), heavy: Fonts.sans(15, .heavy),
                              color: MatrixView.arrows(t) ? Palette.gold : Palette.textPrimary)
                }
            }
        }
    }
    static func arrows(_ t: String) -> Bool { t.allSatisfy { "→←↔⇒⇔⟶ ".contains($0) } }
}

struct MatrixGrid: View {
    let m: MatrixText.Matrix

    /// القوسان المربعان على الجانبين.
    private struct Brackets: Shape {
        func path(in r: CGRect) -> Path {
            var p = Path()
            let tick: CGFloat = 6
            for (x, d) in [(r.minX + 0.7, tick), (r.maxX - 0.7, -tick)] {
                p.move(to: CGPoint(x: x + d, y: r.minY + 0.7))
                p.addLine(to: CGPoint(x: x, y: r.minY + 0.7))
                p.addLine(to: CGPoint(x: x, y: r.maxY - 0.7))
                p.addLine(to: CGPoint(x: x + d, y: r.maxY - 0.7))
            }
            return p
        }
    }

    var body: some View {
        // المصفوفة الأعرض من الدرج تُسحب أفقيًا
        ViewThatFits(in: .horizontal) {
            grid
            ScrollView(.horizontal, showsIndicators: false) { grid }
        }
        .environment(\.layoutDirection, .leftToRight)
    }

    private var grid: some View {
        HStack(spacing: 14) {
            ForEach(0..<(m.rows.first?.count ?? 0), id: \.self) { c in
                if m.split > 0 && c == m.split { Rectangle().fill(Palette.textSecondary).frame(width: 1).padding(.vertical, 2) }
                VStack(spacing: 5) {
                    ForEach(0..<m.rows.count, id: \.self) { r in
                        Text(c < m.rows[r].count ? m.rows[r][c] : "").font(Fonts.sans(15)).foregroundColor(Palette.textPrimary).lineLimit(1).fixedSize()
                    }
                }
            }
        }
        .fixedSize()
        .padding(.horizontal, 9).padding(.vertical, 4)
        .overlay(Brackets().stroke(Palette.textPrimary, lineWidth: 1.4))
    }
}

/// صور الملخص مصغّرة، تُقرأ من الملف عند ظهورها فقط.
enum SummaryImages {
    private static let cache: NSCache<NSString, UIImage> = {
        let c = NSCache<NSString, UIImage>()
        c.totalCostLimit = 40 * 1024 * 1024
        return c
    }()

    static func url(_ doc: String, _ file: String) -> URL? {
        guard Repository.safeName(file) else { return nil }
        return Repository.shared.mediaDir(doc).appendingPathComponent(file)
    }

    static func load(_ doc: String, _ file: String, _ side: CGFloat) -> UIImage? {
        guard let u = url(doc, file) else { return nil }
        let key = "\(u.path)#\(Int(side))" as NSString
        if let i = cache.object(forKey: key) { return i }
        let opts: [CFString: Any] = [kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceCreateThumbnailWithTransform: true,
                                     kCGImageSourceThumbnailMaxPixelSize: side]
        guard let s = CGImageSourceCreateWithURL(u as CFURL, nil), let c = CGImageSourceCreateThumbnailAtIndex(s, 0, opts as CFDictionary) else { return nil }
        let i = UIImage(cgImage: c)
        cache.setObject(i, forKey: key, cost: c.bytesPerRow * c.height)
        return i
    }
}

/// صورة من الصفحة: المستطيلة بإطار رفيع، والحرة بشكلها.
struct SummaryImageView: View {
    let doc: String
    let b: SImage
    let rtl: Bool
    @State private var image: UIImage? = nil

    /// نسبة عرض الصورة في الملخص: بمقدار ما أخذته من عرض الصفحة.
    static func share(_ b: SImage) -> CGFloat { min(1, max(0.35, b.width * 1.2)) }

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: b.free ? 0 : 8)
        // الصورة الطويلة لا تتجاوز ارتفاع الدرج
        let part = min(SummaryImageView.share(b), 1.3 * b.aspect)
        ShareWidth(part: part, aspect: b.aspect) {
            ZStack {
                if let i = image { Image(uiImage: i).resizable().accessibilityLabel(L("صورة من الصفحة", "Image from the page")) } else { Color.clear }
            }
            .clipShape(shape)
            .overlay(shape.stroke(Palette.divider, lineWidth: b.free ? 0 : 1))
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .environment(\.layoutDirection, rtl ? .rightToLeft : .leftToRight)
        .padding(.vertical, 5)
        .task(id: b.file) {
            let d = doc, f = b.file
            image = await Task.detached(priority: .userInitiated) { SummaryImages.load(d, f, 1000) }.value
        }
    }
}

/// عنصر واحد بعرض نسبة من العرض المتاح وبنسبة أبعاد ثابتة.
private struct ShareWidth: Layout {
    let part: CGFloat
    let aspect: CGFloat
    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let w = (proposal.width ?? 300) * part
        return CGSize(width: w, height: w / max(0.05, aspect))
    }
    func placeSubviews(in b: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for s in subviews { s.place(at: b.origin, proposal: ProposedViewSize(width: b.width, height: b.height)) }
    }
}

/// جدول في الملخص. tidy: نقاط الخلية كل واحدة في سطر، والعمود الأول عريض.
struct TableView: View {
    let t: STable
    var onDoubt: ((Doubt) -> Void)? = nil

    var body: some View {
        let cols = t.rows.map { $0.count }.max() ?? 1
        VStack(spacing: 0) {
            ForEach(0..<t.rows.count, id: \.self) { ri in
                HStack(spacing: 0) {
                    ForEach(0..<cols, id: \.self) { ci in
                        cell(ri, ci)
                            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
                            .padding(.horizontal, 6).padding(.vertical, 5)
                            .border(Palette.divider, width: 0.5)
                    }
                }
                .fixedSize(horizontal: false, vertical: true)
                .background(t.header && ri == 0 ? Palette.navySoft : Color.clear)
            }
        }
        .clipShape(RoundedRectangle(cornerRadius: 6))
        .overlay(RoundedRectangle(cornerRadius: 6).stroke(Palette.divider, lineWidth: 1))
        .padding(.vertical, 4)
    }

    private struct Line: Identifiable { let id: Int; let q: CellLine; let at: Int; let doubts: [Doubt] }

    /// أسطر الخلية مقاطع متتابعة من نصها، ومعها ما يخصها من الأرقام المشكوك فيها.
    private func lines(_ cell: String, _ mine: [Doubt]) -> [Line] {
        guard t.tidy else { return [] }
        let ls = Summary.cellLines(cell)
        guard ls.count > 1 || ls.contains(where: { $0.tag || !$0.marker.isEmpty }) else { return [] }
        let ns = cell as NSString
        var from = 0
        return ls.enumerated().map { k, q in
            let r = ns.range(of: q.text, range: NSRange(location: from, length: ns.length - from))
            if r.location == NSNotFound { return Line(id: k, q: q, at: 0, doubts: []) }
            from = r.location + r.length
            return Line(id: k, q: q, at: r.location, doubts: mine.filter { NSLocationInRange($0.at, r) })
        }
    }

    @ViewBuilder
    private func cell(_ ri: Int, _ ci: Int) -> some View {
        let text = ci < t.rows[ri].count ? t.rows[ri][ci] : ""
        let bold = t.header && (ri == 0 || (t.tidy && ci == 0))
        let mine = t.doubts.filter { $0.row == ri && $0.col == ci }
        let ls = lines(text, mine)
        let font = Fonts.sans(12, bold ? .bold : .regular)
        ByText(text: text) {
            if ls.isEmpty {
                DoubtText(text: text, doubts: mine, onDoubt: onDoubt, font: font).lineSpacing(5)
            } else {
                VStack(alignment: .leading, spacing: 2) {
                    ForEach(ls) { l in
                        if l.q.tag { SummaryBadge(text: l.q.text) } else {
                            HStack(alignment: .firstTextBaseline, spacing: 5) {
                                if !l.q.marker.isEmpty { Text(l.q.marker).font(Fonts.sans(12, .bold)).foregroundColor(Palette.gold) }
                                DoubtText(text: l.q.text, doubts: l.doubts, onDoubt: onDoubt, shift: l.at, font: font).lineSpacing(4)
                            }
                        }
                    }
                }
            }
        }
    }
}
