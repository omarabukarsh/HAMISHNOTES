import UIKit

/// زوايا الأشكال و«خطوط متصلة»، ودوائر الأطراف التي تُسحب: تُعرض والأداة مفتوحة فقط، ولا تُحفظ مع الصفحة ولا تُصدَّر.
/// الزاوية قوس رفيع هادئ والرقم في فتحة منتصفه، والقائمة مربع صغير والرقم بجانبه.
final class JointOverlay: UIView {
    static let gap: CGFloat = 20
    static let margin: CGFloat = 10

    /// أي الزوايا تظهر: لا شيء (تتلاشى الظاهرة)، أو زوايا الخط المتحرك، أو كلها.
    enum Shown { case none, of(Int), all }

    /// ورق داكن: الألوان فاتحة عليه. لون الورق لا يتبع مظهر التطبيق.
    var darkPaper = false

    private let marks = UIView()
    private let arcs = CAShapeLayer()
    private let knobs = CAShapeLayer()
    private var labels: [UILabel] = []

    override init(frame: CGRect) {
        super.init(frame: frame)
        backgroundColor = .clear
        isUserInteractionEnabled = false
        marks.frame = bounds
        marks.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        marks.alpha = 0
        addSubview(marks)
        arcs.fillColor = UIColor.clear.cgColor
        arcs.lineWidth = 1.8
        arcs.lineCap = .round
        arcs.lineJoin = .round
        knobs.lineWidth = 2
        marks.layer.addSublayer(arcs)
        layer.addSublayer(knobs)
    }

    required init?(coder: NSCoder) { fatalError() }

    /// رسم زاوية واحدة: خطوطها، ومركز رقمها. text: حجم الرقم.
    static func draw(_ a: Joints.Angle, text: CGSize) -> (path: CGPath, label: CGPoint) {
        let p = CGMutablePath()
        let mid = a.from + a.sweep / 2, end = a.from + a.sweep
        func at(_ ang: CGFloat, _ r: CGFloat) -> CGPoint { CGPoint(x: a.at.x + cos(ang) * r, y: a.at.y + sin(ang) * r) }
        /// نصف امتداد الرقم على اتجاه منتصف الزاوية، وعلى عموده.
        let along = (text.width * abs(cos(mid)) + text.height * abs(sin(mid))) / 2
        let across = (text.width * abs(sin(mid)) + text.height * abs(cos(mid))) / 2
        if a.degrees == 90 {
            let q = max(6, min(15, a.room * 0.4), a.cut)
            p.move(to: at(a.from, q))
            p.addLine(to: CGPoint(x: a.at.x + (cos(a.from) + cos(end)) * q, y: a.at.y + (sin(a.from) + sin(end)) * q))
            p.addLine(to: at(end, q))
            return (p, at(mid, q * 1.42 + along + 4))
        }
        let r = max(8, min(34, a.room * 0.6), a.cut + 4), dir: CGFloat = a.sweep < 0 ? -1 : 1
        func arc(_ from: CGFloat, _ to: CGFloat) {
            p.move(to: at(from, r))
            p.addArc(center: a.at, radius: r, startAngle: from, endAngle: to, clockwise: a.sweep < 0)
        }
        // نصف الفتحة؛ ولا بد أن يبقى من القوس جزء ظاهر على كل جانب
        let open = (across + 4) / r
        if a.label && abs(a.sweep) / 2 >= open + 7 / r {
            arc(a.from, mid - dir * open)
            arc(mid + dir * open, end)
            return (p, at(mid, r))
        }
        arc(a.from, end)
        // الضيقة جدًا: يبتعد الرقم حتى يتسع له ما بين الخطين، أو بعد طرف الأقصر منهما
        let clear = along + (across + 3) / max(0.01, tan(abs(a.sweep) / 2))
        return (p, at(mid, max(r + along + 5, abs(a.sweep) < .pi / 2 ? min(clear, a.room + along + 6) : 0)))
    }

    /// هل يتسع الشكل للرقم كله؟
    static func fits(_ box: CGRect, in poly: [CGPoint]) -> Bool {
        [CGPoint(x: box.minX, y: box.minY), CGPoint(x: box.maxX, y: box.minY), CGPoint(x: box.maxX, y: box.maxY), CGPoint(x: box.minX, y: box.maxY)]
            .allSatisfy { InkFill.winding($0, [poly]) != 0 }
    }

    func show(_ lines: [Joints.Line], _ polys: [Poly] = [], knobs from: [Joints.End] = [], angles shown: Shown) {
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        defer { CATransaction.commit() }
        switch shown {
        case .none: fade()
        case .of(let id): draw(Joints.angles(lines, polys, W: bounds.width, of: id))
        case .all: draw(Joints.angles(lines, polys, W: bounds.width))
        }
        // دوائر الأطراف: ألوان ثابتة واضحة على كل ورق
        let k = CGMutablePath()
        for e in from {
            let c = Joints.knob(e, gap: JointOverlay.gap, margin: JointOverlay.margin, page: bounds.size)
            k.addEllipse(in: CGRect(x: c.x - 6, y: c.y - 6, width: 12, height: 12))
        }
        knobs.fillColor = UIColor.white.cgColor
        knobs.strokeColor = UIColor(argb: 0xFF1255C4).cgColor
        knobs.path = k
    }

    /// رُفع القلم: تتلاشى الزوايا في مكانها.
    private func fade() {
        guard marks.alpha > 0 else { return }
        UIView.animate(withDuration: 0.25, delay: 0, options: [.curveEaseOut]) { self.marks.alpha = 0 }
    }

    private func draw(_ angles: [Joints.Angle]) {
        marks.layer.removeAllAnimations()
        marks.alpha = 1
        let ink = UIColor(argb: darkPaper ? 0xFFF1F3F7 : 0xFF1F2937)
        let all = CGMutablePath()
        var taken: [CGRect] = []
        for (i, a) in angles.enumerated() {
            if i == labels.count {
                let l = UILabel()
                l.font = Fonts.ui(13, bold: true)
                l.textAlignment = .center
                marks.addSubview(l)
                labels.append(l)
            }
            let l = labels[i]
            l.text = "\(a.degrees)°"
            l.textColor = ink
            let s = l.intrinsicContentSize
            var d = JointOverlay.draw(a, text: s)
            let box = CGRect(x: d.label.x - s.width / 2, y: d.label.y - s.height / 2, width: s.width, height: s.height)
            // شكل صغير: لا رقم فوق خطوطه ولا فوق رقم آخر
            if a.label, !a.fit.isEmpty, !JointOverlay.fits(box, in: a.fit) || taken.contains(where: { $0.intersects(box) }) {
                var bare = a
                bare.label = false
                d = JointOverlay.draw(bare, text: s)
                l.isHidden = true
            } else {
                l.isHidden = !a.label
                if a.label { taken.append(box) }
            }
            all.addPath(d.path)
            l.bounds = CGRect(origin: .zero, size: s)
            l.center = CGPoint(x: min(max(d.label.x, s.width / 2 + 2), max(s.width / 2 + 2, bounds.width - s.width / 2 - 2)),
                               y: min(max(d.label.y, s.height / 2 + 2), max(s.height / 2 + 2, bounds.height - s.height / 2 - 2)))
        }
        for l in labels.dropFirst(angles.count) { l.isHidden = true }
        arcs.strokeColor = UIColor(argb: darkPaper ? 0xFFA9B2C1 : 0xFF667085).cgColor
        arcs.path = all
        // قوس زاوية قريبة لا يمر تحت رقم زاوية أخرى
        let shown = labels.prefix(angles.count).filter { !$0.isHidden }
        guard !shown.isEmpty else { arcs.mask = nil; return }
        let open = CGMutablePath()
        open.addRect(bounds.insetBy(dx: -50, dy: -50))
        var boxes: CGPath = CGMutablePath()
        for l in shown { boxes = boxes.union(CGPath(rect: l.frame.insetBy(dx: -1, dy: 1), transform: nil)) }
        open.addPath(boxes)
        let mask = (arcs.mask as? CAShapeLayer) ?? CAShapeLayer()
        mask.fillRule = .evenOdd
        mask.path = open
        arcs.mask = mask
    }
}
