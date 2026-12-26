import Foundation
#if canImport(CoreGraphics)
import CoreGraphics
#endif

// أركان الأشكال المضلعة على الصفحة (مربع، مثلث، معيّن، وما رُتّب من رسم القلم)، والأسهم المستقيمة المرسومة.
// بلا رسم ولا UIKit، ولا يُحفظ شيء منها: تُقرأ من نقاط الحبر نفسه.

private func dist(_ a: CGPoint, _ b: CGPoint) -> CGFloat { hypot(a.x - b.x, a.y - b.y) }

/// أركان شكل مغلق وأضلاعه المستقيمة. الزاوية من الأضلاع لا من انحناء الركن المستدير.
struct Poly: Equatable {
    struct Corner: Equatable {
        /// التقاء الضلعين (خارج الخط المرسوم في الركن المستدير).
        var at: CGPoint
        /// أقرب نقطة مرسومة إليه: يلتصق بها الخط.
        var touch: CGPoint
        /// بُعد بداية الاستدارة عن at.
        var cut: CGFloat
    }
    var id: Int
    var corners: [Corner]
    /// الجزء المستقيم المرئي من كل ضلع: من الركن i إلى الذي بعده.
    var sides: [(CGPoint, CGPoint)]
    /// درجات الأركان مقرّبة ومجموعها صحيح (180 للمثلث).
    var degrees: [Int]

    static func == (a: Poly, b: Poly) -> Bool {
        a.id == b.id && a.corners == b.corners && a.degrees == b.degrees && zip(a.sides, b.sides).allSatisfy { $0 == $1 }
    }

    var points: [CGPoint] { corners.map { $0.at } }
    func next(_ i: Int) -> Int { (i + 1) % corners.count }
    func prev(_ i: Int) -> Int { (i + corners.count - 1) % corners.count }
    func length(_ i: Int) -> CGFloat { dist(corners[i].at, corners[next(i)].at) }
    var right: Bool { degrees.count == 4 && degrees.allSatisfy { $0 == 90 } }

    static func all(_ strokes: [InkStroke], k: CGFloat = 1) -> [Poly] {
        strokes.enumerated().compactMap { i, s in
            guard s.shape, !s.fill, !s.joint, s.isClosed, !s.isArrowHead else { return nil }
            return of(s.pts.map { CGPoint(x: $0.x * k, y: $0.y * k) }, id: i)
        }
    }

    /// nil: ليس مثلثًا ولا رباعيًا (دائرة، بيضاوي...).
    static func of(_ outline: [CGPoint], id: Int = -1) -> Poly? {
        var pts: [CGPoint] = []
        for p in outline where pts.last.map({ dist($0, p) > 1e-4 }) ?? true { pts.append(p) }
        guard pts.count >= 4 else { return nil }
        // أجزاء مستقيمة: قطع متتالية باتجاه واحد
        var runs: [[CGPoint]] = [], dir: CGFloat = 0
        for i in 1..<pts.count {
            let d = atan2(pts[i].y - pts[i - 1].y, pts[i].x - pts[i - 1].x)
            if !runs.isEmpty, abs(Joints.turn(dir, d)) < 1.2 * .pi / 180 { runs[runs.count - 1].append(pts[i]) } else { runs.append([pts[i - 1], pts[i]]); dir = d }
        }
        // بدأ الرسم من وسط ضلع
        if runs.count > 3, let f = runs.first, let l = runs.last, dist(l[l.count - 1], f[0]) < 1e-3,
           abs(Joints.turn(heading(l), heading(f))) < 1.2 * .pi / 180 {
            runs[0] = l + f.dropFirst()
            runs.removeLast()
        }
        let order = runs.indices.sorted { dist(runs[$0][0], runs[$0].last!) > dist(runs[$1][0], runs[$1].last!) }
        for n in [4, 3] where order.count >= n {
            if let p = build(order.prefix(n).sorted().map { runs[$0] }, pts, id) { return p }
        }
        return nil
    }

    /// اتجاه الجزء من وسطه، فلا يؤثر أول الاستدارة إن دخل فيه.
    private static func heading(_ r: [CGPoint]) -> CGFloat {
        let a = r.count > 4 ? r[r.count / 5] : r[0], b = r.count > 4 ? r[r.count - 1 - r.count / 5] : r[r.count - 1]
        return atan2(b.y - a.y, b.x - a.x)
    }

    private static func build(_ runs: [[CGPoint]], _ outline: [CGPoint], _ id: Int) -> Poly? {
        let n = runs.count, dirs = runs.map(heading)
        let turns = (0..<n).map { Joints.turn(dirs[($0 + n - 1) % n], dirs[$0]) }
        guard abs(abs(turns.reduce(0, +)) - 2 * .pi) < 0.05 else { return nil }
        var at: [CGPoint] = []
        for i in 0..<n {
            let p = runs[(i + n - 1) % n], q = runs[i], u = dirs[(i + n - 1) % n], v = dirs[i]
            let m = p[p.count / 2], o = q[q.count / 2], den = cos(u) * sin(v) - sin(u) * cos(v)
            if abs(den) < 0.05 { return nil }
            let t = ((o.x - m.x) * sin(v) - (o.y - m.y) * cos(v)) / den
            at.append(CGPoint(x: m.x + cos(u) * t, y: m.y + sin(u) * t))
        }
        var corners: [Corner] = []
        for i in 0..<n {
            let r = runs[i], next = at[(i + 1) % n]
            // الأضلاع كلها مرسومة: وإلا فهي أجزاء من منحنى
            guard dist(r[0], r[r.count - 1]) >= 0.6 * dist(at[i], next) else { return nil }
            let cut = max(dist(at[i], r[0]), dist(at[i], runs[(i + n - 1) % n].last!))
            var touch = at[i]
            if cut > 0.3 {
                var best = CGFloat.greatestFiniteMagnitude
                for j in 1..<outline.count {
                    let q = foot(at[i], outline[j - 1], outline[j]), d = dist(q, at[i])
                    if d < best { best = d; touch = q }
                }
            }
            corners.append(Corner(at: at[i], touch: touch, cut: cut > 0.3 ? cut : 0))
        }
        return Poly(id: id, corners: corners, sides: runs.map { ($0[0], $0[$0.count - 1]) }, degrees: rounded(turns.map { (.pi - abs($0)) * 180 / .pi }))
    }

    /// أقرب نقطة على القطعة a–b.
    static func foot(_ p: CGPoint, _ a: CGPoint, _ b: CGPoint) -> CGPoint {
        let dx = b.x - a.x, dy = b.y - a.y, l2 = dx * dx + dy * dy
        let t = l2 <= 0 ? 0 : min(1, max(0, ((p.x - a.x) * dx + (p.y - a.y) * dy) / l2))
        return CGPoint(x: a.x + dx * t, y: a.y + dy * t)
    }

    /// تقريب مجموعه 180 (أو 360). الزاوية التي لا مثيل لها تأخذ الفرق، فتبقى المتساويتان متساويتين.
    static func rounded(_ a: [CGFloat]) -> [Int] {
        var out = a.map { Int($0.rounded()) }
        var left = (a.count - 2) * 180 - out.reduce(0, +)
        // زاوية داخلة إلى الشكل: لا مجموع معروفًا
        if abs(left) > a.count { return out }
        while left != 0 {
            let s = left > 0 ? 1 : -1
            func alone(_ i: Int) -> Bool { !a.indices.contains { $0 != i && abs(a[$0] - a[i]) < 0.05 } }
            func gain(_ i: Int) -> CGFloat { (a[i] - CGFloat(out[i])) * CGFloat(s) }
            guard let i = a.indices.max(by: { (alone($0) ? 1 : 0, gain($0)) < (alone($1) ? 1 : 0, gain($1)) }) else { break }
            out[i] += s
            left -= s
        }
        return out
    }

    /// أقرب نقطة على ضلع: رقم الضلع والنقطة.
    func side(_ p: CGPoint) -> (i: Int, at: CGPoint, d: CGFloat) {
        var best = (0, sides[0].0, CGFloat.greatestFiniteMagnitude)
        for (i, s) in sides.enumerated() {
            let q = Poly.foot(p, s.0, s.1), d = dist(q, p)
            if d < best.2 { best = (i, q, d) }
        }
        return best
    }
}

/// سهم مستقيم مرسوم: جسمه ورأساه في حبر الصفحة، وطرفاه.
/// بُعد p عن الخط الممتد عبر a وb.
private func offLine(_ p: CGPoint, _ a: CGPoint, _ b: CGPoint) -> CGFloat {
    let dx = b.x - a.x, dy = b.y - a.y
    let cross: CGFloat = dx * (a.y - p.y) - (a.x - p.x) * dy
    return abs(cross) / max(1e-6, hypot(dx, dy))
}

struct ArrowInk: Equatable {
    var body: Int
    var ids: Set<Int>
    var a: CGPoint
    var b: CGPoint
    var start: ArrowHead = .none
    var end: ArrowHead = .none
    /// أي طرفيه منحنٍ نحو شكل.
    var bentA = false
    var bentB = false
    var headed: Bool { start != .none || end != .none }

    static func all(_ strokes: [InkStroke], k: CGFloat = 1, W: CGFloat) -> [ArrowInk] {
        func at(_ p: InkPt) -> CGPoint { CGPoint(x: p.x * k, y: p.y * k) }
        var twins: [Int64: [Int]] = [:]
        for (i, s) in strokes.enumerated() where s.shape && !s.joint && !s.fill { twins[s.t, default: []].append(i) }
        let near = Joints.same * W
        return strokes.enumerated().compactMap { (i: Int, s: InkStroke) -> ArrowInk? in
            guard s.shape, !s.joint, !s.fill, !s.isClosed, s.pts.count >= 2,
                  let f = s.pts.first, let l = s.pts.last else { return nil }
            var r = ArrowInk(body: i, ids: [i], a: at(f), b: at(l))
            let pts = s.pts.map(at), len = dist(r.a, r.b)
            guard len > 1 else { return nil }
            let off: CGFloat = pts.map { offLine($0, pts[0], pts[pts.count - 1]) }.max() ?? 0
            if !s.arrow && off > 0.002 * len + 0.02 { return nil }
            let a = r.a, b = r.b, room = StrokeKit.headLen(s.width * k) * 1.05 + near
            for j in twins[s.t] ?? [] where j != i {
                let h = strokes[j]
                let closed = h.isArrowHead
                if h.pts.count == 3 || closed, h.color == s.color {
                    // الرأس المغلق يقف الخط عند قاعدته
                    let tip = at(h.pts[1]), reach = closed ? room : near
                    if min(dist(tip, a), dist(tip, b)) <= reach {
                        if dist(tip, b) <= dist(tip, a) { r.b = tip; r.end = closed ? .closed : .open } else { r.a = tip; r.start = closed ? .closed : .open }
                        r.ids.insert(j)
                        continue
                    }
                }
                // سهم مرتّب من رسم القلم، أو جزء من شكل آخر: لا يُمدّ وحده
                if h.pts.contains(where: { dist(at($0), a) <= near || dist(at($0), b) <= near }) { return nil }
            }
            if s.arrow, off > 0.1 {
                // وسطه مستقيم دائمًا: الطرف المنحني لا يقع على امتداده
                let m = middle(pts)
                r.bentA = offLine(a, m.0, m.1) > 0.4
                r.bentB = offLine(b, m.0, m.1) > 0.4
            }
            return r
        }
    }

    /// نقطتان على عُشر الخط الأوسط.
    private static func middle(_ pts: [CGPoint]) -> (CGPoint, CGPoint) {
        let total = zip(pts, pts.dropFirst()).reduce(CGFloat(0)) { $0 + dist($1.0, $1.1) }
        let back = Array(pts.reversed())
        return (StrokeKit.pointBack(pts, total * 0.55), StrokeKit.pointBack(back, total * 0.55))
    }
}

extension ArrowSnap {
    /// أكبر ميل لطرف المستقيم: ينحني قليلًا ولا يلتف.
    static let maxTurn: CGFloat = 75 * .pi / 180

    /// اتجاه طرف خط اتجاهه from. الشكل خلف الطرف: لا ينحني.
    static func bend(_ from: CGFloat, _ hit: Hit) -> CGFloat {
        let t = Joints.turn(from, hit.angle)
        let fade = min(1, max(0, (150 - abs(t) * 180 / .pi) / 40))
        return max(-maxTurn, min(maxTurn, t)) * fade * hit.pull
    }

    /// السهم المستقيم: مستقيم من a، وينحني جزؤه الأخير وحده فيدخل b باتجاه الشكل. start: كذلك عند بدايته.
    static func line(_ a: CGPoint, _ b: CGPoint, start: Hit? = nil, end: Hit? = nil, head: CGFloat) -> [CGPoint] {
        let len = dist(a, b), dir = atan2(b.y - a.y, b.x - a.x)
        let turnA = start.map { bend(dir + .pi, $0) } ?? 0, turnB = end.map { bend(dir, $0) } ?? 0
        guard len > 1, max(abs(turnA), abs(turnB)) > 0.005 else { return Shapes.dense([a, b], closed: false) }
        // نصف طول المنحنى: من طرفه إلى حيث يلتقي امتداد المستقيم
        let grip = min(len * 0.2, head * 2.2)
        func knee(_ p: CGPoint, _ ang: CGFloat) -> CGPoint { CGPoint(x: p.x - cos(ang) * grip, y: p.y - sin(ang) * grip) }
        let bentA = abs(turnA) > 0.005, bentB = abs(turnB) > 0.005
        let p = bentA ? knee(a, dir + .pi + turnA) : a, q = bentB ? knee(b, dir + turnB) : b
        let run = max(1e-6, dist(p, q)), ux = (q.x - p.x) / run, uy = (q.y - p.y) / run
        let from = bentA ? CGPoint(x: p.x + ux * grip, y: p.y + uy * grip) : a
        let to = bentB ? CGPoint(x: q.x - ux * grip, y: q.y - uy * grip) : b
        func arc(_ s: CGPoint, _ c: CGPoint, _ e: CGPoint) -> [CGPoint] {
            (0...16).map { (i: Int) -> CGPoint in
                let t = CGFloat(i) / 16, u = 1 - t
                let f = u * u, g = 2 * u * t, h = t * t
                let x: CGFloat = f * s.x + g * c.x + h * e.x
                let y: CGFloat = f * s.y + g * c.y + h * e.y
                return CGPoint(x: x, y: y)
            }
        }
        var out = Shapes.dense([from, to], closed: false)
        if bentA { out = arc(a, p, from).dropLast() + out }
        if bentB { out += arc(to, q, b).dropFirst() }
        return out
    }
}
