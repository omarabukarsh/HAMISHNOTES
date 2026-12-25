import UIKit

/// زوايا «خطوط متصلة» ودوائر أطرافها الحرة: تُعرض والأداة مفتوحة فقط، ولا تُحفظ مع الصفحة.
final class JointOverlay: UIView {
    static let gap: CGFloat = 20
    static let margin: CGFloat = 10

    private let arcs = CAShapeLayer()
    private let knobs = CAShapeLayer()
    private var labels: [UILabel] = []

    override init(frame: CGRect) {
        super.init(frame: frame)
        backgroundColor = .clear
        isUserInteractionEnabled = false
        arcs.fillColor = UIColor.clear.cgColor
        arcs.lineWidth = 2
        arcs.lineCap = .round
        knobs.lineWidth = 2
        layer.addSublayer(arcs)
        layer.addSublayer(knobs)
    }

    required init?(coder: NSCoder) { fatalError() }

    func show(_ lines: [Joints.Line], ends: Bool) {
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        defer { CATransaction.commit() }
        // الصفحة بيضاء في المظهرين: ألوان ثابتة واضحة عليها
        let accent = UIColor(argb: 0xFF1255C4)
        let angles = lines.count < 2 ? [] : Joints.angles(lines, W: bounds.width)
        let arc = CGMutablePath()
        for (i, a) in angles.enumerated() {
            let r = max(6, min(28, a.room * 0.6))
            let p = CGMutablePath()
            p.addArc(center: a.at, radius: r, startAngle: a.from, endAngle: a.from + a.sweep, clockwise: a.sweep < 0)
            arc.addPath(p)
            if i == labels.count {
                let l = UILabel()
                l.font = Fonts.ui(13, bold: true)
                l.textAlignment = .center
                l.layer.masksToBounds = true
                l.layer.borderWidth = 1
                l.backgroundColor = .white
                addSubview(l)
                labels.append(l)
            }
            let l = labels[i], mid = a.from + a.sweep / 2
            l.isHidden = false
            l.text = "\(a.degrees)°"
            l.textColor = accent
            l.layer.borderColor = accent.withAlphaComponent(0.35).cgColor
            let s = l.intrinsicContentSize
            l.bounds = CGRect(x: 0, y: 0, width: s.width + 12, height: s.height + 4)
            l.layer.cornerRadius = l.bounds.height / 2
            l.center = CGPoint(x: min(max(a.at.x + cos(mid) * (r + 20), 20), max(20, bounds.width - 20)),
                               y: min(max(a.at.y + sin(mid) * (r + 20), 12), max(12, bounds.height - 12)))
        }
        for l in labels.dropFirst(angles.count) { l.isHidden = true }
        arcs.strokeColor = accent.cgColor
        arcs.path = arc
        let k = CGMutablePath()
        if ends {
            for e in Joints.freeEnds(lines, W: bounds.width) {
                let c = Joints.knob(e, gap: JointOverlay.gap, margin: JointOverlay.margin, page: bounds.size)
                k.addEllipse(in: CGRect(x: c.x - 6, y: c.y - 6, width: 12, height: 12))
            }
        }
        knobs.fillColor = UIColor.white.cgColor
        knobs.strokeColor = accent.cgColor
        knobs.path = k
    }
}
