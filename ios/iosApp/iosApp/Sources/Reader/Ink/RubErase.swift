import Foundation
#if canImport(CoreGraphics)
import CoreGraphics
#endif

/// «المسح بالخربشة»: فرك القلم ذهابًا وإيابًا فوق كتابة، دون رفعه، يحوّله إلى ممحاة لما احتكّ به (RubErase.kt في أندرويد).
///
/// القرار هندسي بحت، وهذا قيد مقصود لا يُغيَّر:
///  - حركة واحدة فقط: فرك مستقيم متعاكس. لا خط شطب، ولا دوائر، ولا ×، ولا إكمال بخط ثانٍ.
///  - تُعرف من شكل الحركة وحدها، دون النظر إلى الكتابة تحتها.
///  - لا حدود كلمات أو حروف، ولا سطر قاعدة، ولا قراءة خط: يُمسح الخط الذي مرّ عليه رأس القلم نفسه أكثر من مرة.
///
/// كل القياسات بنقاط الصفحة. unit: كم تساوي نقطة الشاشة بها.
final class RubErase {
    /// أربع تمريرات متعاكسة متتالية متراصّة؛ والمتباعدة (كأسنان W) تحتاج خامسة، فلا تُحسب الكتابة فركًا.
    static let passes = 4
    /// جيب تمام الزاوية بين تمريرتين متراصّتين: 14 درجة على الأكثر.
    private static let tightCos: CGFloat = -0.97
    /// أبعد ما تكون التمريرتان عن نقطة صغيرة بينهما لتُعدّ مفروكة.
    private static let gap: CGFloat = 9
    private static let minLeg: CGFloat = 12, turn: CGFloat = 4, tip: CGFloat = 3

    /// تمريرة واحدة: من نقطة رجوع إلى التي بعدها.
    private struct Leg { var from: Int; var to: Int }

    let inks: [InkStroke]
    private let allowed: [Bool]
    private let penWidth: CGFloat
    private let unit: CGFloat
    private var bounds: [CGRect?]
    private var hits: [Int]
    private var path: [CGPoint] = []
    private var legs: [Leg] = []
    private var start = 0, far = 0
    /// كم تمريرة متعاكسة متتالية حتى الآن.
    private var run = 0
    /// وكم منها متراصّة (تكاد تعود على خطها).
    private var tight = 0
    /// للنقاط الصغيرة: أين وقعت من التمريرة السابقة، ورقمها.
    private var beside: [Int: (leg: Int, away: CGPoint)] = [:]
    private var checked = 0

    /// الحركة فرك واضح (من شكلها وحده). تبقى كذلك حتى رفع القلم.
    private(set) var rubbing = false
    /// ما مرّ عليه القلم مرتين على الأقل (أماكنه في inks).
    private(set) var covered: Set<Int> = []

    init(_ inks: [InkStroke], penWidth: CGFloat, unit: CGFloat, canErase: (InkStroke) -> Bool = { _ in true }) {
        self.inks = inks
        self.penWidth = penWidth
        self.unit = unit
        allowed = inks.map { RubErase.erases($0) && canErase($0) }
        bounds = Array(repeating: nil, count: inks.count)
        hits = Array(repeating: 0, count: inks.count)
    }

    /// ما يجوز للخربشة مسحه: الكتابة بالأقلام فقط.
    static func erases(_ s: InkStroke) -> Bool { !s.shape && s.tool.isPen }
    static func works(with t: Tool) -> Bool { t.isPen && t != .pencil }

    private func dist(_ a: CGPoint, _ b: CGPoint) -> CGFloat { hypot(b.x - a.x, b.y - a.y) }

    /// نقطة جديدة من القلم. true = تغيّر covered.
    @discardableResult
    func add(_ p: CGPoint) -> Bool {
        path.append(p)
        let i = path.count - 1
        if i == 0 { return false }
        let s = path[start], f = path[far], len = dist(s, f)
        if len == 0 || dist(s, p) >= len { far = i; return rubNow(false) }
        let back = len - ((p.x - s.x) * (f.x - s.x) + (p.y - s.y) * (f.y - s.y)) / len
        if back < RubErase.turn * unit { return false }
        // رجع القلم: اكتملت تمريرة
        let leg = Leg(from: start, to: far)
        run = !straight(leg) ? 0 : run > 0 && opposite(legs[legs.count - 1], leg) ? run + 1 : 1
        tight = run == 0 ? 0 : run > 1 && opposite(legs[legs.count - 1], leg, RubErase.tightCos) ? tight + 1 : 1
        legs.append(leg)
        // الاحتكاك يُحسب تمريرة تمريرة، فلا يتجمع عمله لحظة اكتمال الفرك؛ ولا أثر له في القرار
        if run >= 2 { touchDone() }
        start = far
        far = i
        return rubNow(false)
    }

    /// رفع القلم: التمريرة الأخيرة تُحسب أيضًا.
    @discardableResult
    func end() -> Bool { path.count > 1 && rubNow(true) }

    private func touchDone() {
        while checked < legs.count { touch(legs[checked], checked); checked += 1 }
    }

    private func rubNow(_ last: Bool) -> Bool {
        let open = Leg(from: start, to: far)
        if !rubbing {
            // التمريرة الجارية تُحسب حين تطول
            guard run >= RubErase.passes - 1, straight(open) else { return false }
            let four = tight >= RubErase.passes - 1 && opposite(legs[legs.count - 1], open, RubErase.tightCos)
            guard four || (run >= RubErase.passes && opposite(legs[legs.count - 1], open)) else { return false }
            rubbing = true
        }
        touchDone()
        if last && far > start { touch(open, legs.count) }
        let now = Set(hits.indices.filter { hits[$0] >= 2 })
        if now.count == covered.count { return false }
        covered = now
        return true
    }

    private func side(_ a: CGPoint, _ b: CGPoint, _ p: CGPoint) -> CGFloat { (b.x - a.x) * (p.y - a.y) - (b.y - a.y) * (p.x - a.x) }

    private func straight(_ l: Leg) -> Bool {
        guard l.to > l.from else { return false }
        let a = path[l.from], b = path[l.to], d = dist(a, b)
        if d < RubErase.minLeg * unit { return false }
        var len: CGFloat = 0
        for i in (l.from + 1)...l.to {
            len += dist(path[i - 1], path[i])
            // الحلقات تنتفخ عن الخط بين طرفيها؛ قوس المعصم الطبيعي يبقى دون هذا الحد
            if abs(side(a, b, path[i])) / d > d * 0.17 { return false }
        }
        return len < d * 1.25
    }

    private func opposite(_ a: Leg, _ b: Leg, _ limit: CGFloat = -0.87) -> Bool {
        let ax = path[a.to].x - path[a.from].x, ay = path[a.to].y - path[a.from].y
        let bx = path[b.to].x - path[b.from].x, by = path[b.to].y - path[b.from].y
        let la = hypot(ax, ay), lb = hypot(bx, by)
        guard la > 0, lb > 0 else { return false }
        return (ax * bx + ay * by) / (la * lb) < limit && min(la, lb) > max(la, lb) * 0.35
    }

    /// يعدّ التمريرة لكل خط احتكّت به؛ دون طرفيها، فما لمسه طرف الخربشة وحده يبقى.
    private func touch(_ l: Leg, _ no: Int) {
        let a = path[l.from], b = path[l.to], trim = RubErase.tip * unit
        let body = path[l.from...l.to].filter { dist($0, a) > trim && dist($0, b) > trim }
        guard let f = body.first else { return }
        let box = body.reduce(CGRect(origin: f, size: .zero)) { $0.union(CGRect(origin: $1, size: .zero)) }
        for i in inks.indices where allowed[i] && hits[i] < 2 {
            let s = inks[i]
            let sb: CGRect
            if let c = bounds[i] { sb = c } else { sb = s.pointBounds; bounds[i] = sb }
            if sb.isNull { continue }
            // النقطة الصغيرة تقع بين تمريرتين بسهولة: هامش أوسع لها
            let tiny = max(sb.width, sb.height) < 3 * unit
            let r = (penWidth + s.width) / 2 + (tiny ? 3 : 1) * unit
            if tiny, between(body, CGPoint(x: sb.midX, y: sb.midY), i, no) { hits[i] = 2; continue }
            if sb.minX > box.maxX + r || sb.maxX < box.minX - r || sb.minY > box.maxY + r || sb.maxY < box.minY - r { continue }
            if touches(body, s, r) { hits[i] += 1 }
        }
    }

    /// نقطة صغيرة وقعت بين تمريرتين متتاليتين متقاربتين: مفروكة وإن لم يلمسها رأس القلم مرتين.
    private func between(_ body: [CGPoint], _ c: CGPoint, _ i: Int, _ no: Int) -> Bool {
        var best = RubErase.gap * unit, away: CGPoint?
        for k in body.indices {
            let a = body[max(0, k - 1)], b = body[k]
            let dx = b.x - a.x, dy = b.y - a.y, l2 = dx * dx + dy * dy
            let t = l2 == 0 ? 0 : min(1, max(0, ((c.x - a.x) * dx + (c.y - a.y) * dy) / l2))
            let v = CGPoint(x: c.x - a.x - dx * t, y: c.y - a.y - dy * t), d = hypot(v.x, v.y)
            if d < best { best = d; away = v }
        }
        guard let v = away else { return false }
        let old = beside[i]
        beside[i] = (no, v)
        guard let o = old, o.leg == no - 1 else { return false }
        // على جانبين متقابلين من النقطة
        return v.x * o.away.x + v.y * o.away.y < -0.7 * hypot(v.x, v.y) * hypot(o.away.x, o.away.y)
    }

    private func touches(_ body: [CGPoint], _ s: InkStroke, _ r: CGFloat) -> Bool {
        if s.fill {
            for i in body.indices {
                for q in between(body, i, r) where InkFill.hit(s.pts, q, radius: r - s.width / 2, outline: s.width) { return true }
            }
            return false
        }
        for i in body.indices {
            // بين نقطتين متباعدتين (حركة سريعة) تبقى القطعة بينهما كاملة
            let a = body[max(0, i - 1)], b = body[i]
            if s.pts.count == 1 {
                if InkFill.segDist(s.pts[0].cg, a, b) < r { return true }
                continue
            }
            for k in 1..<s.pts.count where segments(a, b, s.pts[k - 1].cg, s.pts[k].cg, r) { return true }
        }
        return false
    }

    private func segments(_ a: CGPoint, _ b: CGPoint, _ c: CGPoint, _ d: CGPoint, _ r: CGFloat) -> Bool {
        if max(a.x, b.x) + r < min(c.x, d.x) || max(c.x, d.x) + r < min(a.x, b.x) { return false }
        if max(a.y, b.y) + r < min(c.y, d.y) || max(c.y, d.y) + r < min(a.y, b.y) { return false }
        if side(a, b, c) * side(a, b, d) < 0 && side(c, d, a) * side(c, d, b) < 0 { return true }
        return InkFill.segDist(a, c, d) < r || InkFill.segDist(b, c, d) < r || InkFill.segDist(c, a, b) < r || InkFill.segDist(d, a, b) < r
    }

    /// نقاط من التي قبل i إليها، لا يبعد بعضها عن بعض أكثر من step.
    private func between(_ l: [CGPoint], _ i: Int, _ step: CGFloat) -> [CGPoint] {
        let b = l[i]
        guard i > 0 else { return [b] }
        let a = l[i - 1], n = min(200, Int(dist(a, b) / max(0.01, step))) + 1
        return (1...n).map { k in
            let t = CGFloat(k) / CGFloat(n)
            return CGPoint(x: a.x + (b.x - a.x) * t, y: a.y + (b.y - a.y) * t)
        }
    }

    /// خربشة غطّت هذا القدر من الخط تمسحه كله.
    private static let most: CGFloat = 0.5

    /// الحبر بعد المسح: الخطوط المغطاة تُحذف كاملة، أو ما خربش عليه القلم منها (نمط الممحاة «الجزء الملموس»).
    func result(area: Bool) -> [InkStroke] {
        if !area { return inks.enumerated().filter { !covered.contains($0.offset) }.map { $0.element } }
        // المسافة المعتادة بين تمريرتين في الاتجاه نفسه؛ ونصفها تقريبًا نصف قطر المسح
        let gaps = legs.count > 2 ? (2..<legs.count).map { dist(path[legs[$0].from], path[legs[$0 - 2].from]) }.sorted() : []
        let gap = gaps.isEmpty ? 0 : gaps[gaps.count / 2]
        let r = min(9 * unit, max(3 * unit, max(penWidth, gap * 0.6)))
        let way = path.indices.flatMap { between(path, $0, r) }
        // أطول قطعة يتركها الحبر وهو يعبر بين تمريرتين متجاورتين
        let crumb = min(48 * unit, max(4 * r, gap * 1.5))
        return inks.enumerated().flatMap { i, s in covered.contains(i) ? remains(s, way, r, crumb) : [s] }
    }

    /// ما يبقى من خط مغطى: لا شيء إن غطّت الخربشة معظمه، وإلا ما هو خارجها. وما بين تمريراتها منها، فلا تبقى منه قطع متناثرة.
    private func remains(_ s: InkStroke, _ way: [CGPoint], _ r: CGFloat, _ crumb: CGFloat) -> [InkStroke] {
        var out = [s], cut = false
        for q in way where !out.isEmpty {
            if let n = InkErase.area(out, at: q, radius: r) { out = n; cut = true }
        }
        // نقطة حرف بين تمريرتين لم يلمسها رأس القلم: تُمسح. وغيرها مما لم يُقطع منه شيء يبقى
        if !cut { return max(s.pointBounds.width, s.pointBounds.height) < 3 * unit ? [] : out }
        let kept = out.filter { p in
            if p.fill { return max(p.pointBounds.width, p.pointBounds.height) > crumb }
            // طرف الخط لم تصله الخربشة إلا من جهة واحدة
            let end = p.pts.first?.cg == s.pts.first?.cg || p.pts.last?.cg == s.pts.last?.cg
            return amount(p) > (end ? crumb / 2 : crumb)
        }
        return kept.reduce(0) { $0 + amount($1) } > amount(s) * (1 - RubErase.most) ? kept : []
    }

    /// مقدار الحبر: طول الخط، أو مساحة الحرف المملوء.
    private func amount(_ s: InkStroke) -> CGFloat {
        if s.fill { return abs(InkFill.contours(s.pts).reduce(0) { $0 + InkFill.area($1) }) }
        return zip(s.pts, s.pts.dropFirst()).reduce(0) { $0 + dist($1.0.cg, $1.1.cg) }
    }
}
