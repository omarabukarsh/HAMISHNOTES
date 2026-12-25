import Foundation
#if canImport(CoreGraphics)
import CoreGraphics
#endif

// حساب أداة الأشكال (ShapeTools.kt في أندرويد): الخطوط المتصلة وزواياها، والسهم قرب شكل، وتغيير الحجم قبل
// رفع القلم، ومقابض إطار التحديد. بلا رسم ولا UIKit. W = عرض الصفحة بوحدة النقاط نفسها.

private func dist(_ a: CGPoint, _ b: CGPoint) -> CGFloat { hypot(a.x - b.x, a.y - b.y) }

/// بُعد النقطة عن خط الشكل كله (لا عن رؤوسه فقط).
func outlineDist(_ pts: [CGPoint], _ p: CGPoint) -> CGFloat {
    guard let f = pts.first else { return .greatestFiniteMagnitude }
    if pts.count == 1 { return dist(f, p) }
    var d = CGFloat.greatestFiniteMagnitude
    for i in 1..<pts.count { d = min(d, InkFill.segDist(p, pts[i - 1], pts[i])) }
    return d
}

extension InkStroke {
    /// رأس سهم مغلق: مثلث صغير مملوء، ملؤه جزء منه وليس «ملء شكل».
    var isArrowHead: Bool {
        guard shape, shapeFill, fillAlpha == 1, pts.count == 4, isClosed else { return false }
        let l = pts[0].cg, t = pts[1].cg, r = pts[2].cg
        let a = dist(l, t), b = dist(r, t)
        if a <= 0 || abs(a - b) > a * 0.02 { return false }
        let turn = abs(Joints.turn(atan2(l.y - t.y, l.x - t.x), atan2(r.y - t.y, r.x - t.x)))
        // رأس الآيباد (0.32π) ورأس أندرويد (0.9)
        return abs(turn - 0.32 * .pi) < 0.03 || abs(turn - 0.9) < 0.03
    }

    /// داخل شكل مملوء.
    func fillContains(_ p: CGPoint) -> Bool { shapeFill && InkFill.winding(p, [pts.map { $0.cg }]) != 0 }
}

/// أداة «خطوط متصلة»: خطوط مستقيمة تلتصق أطرافها، وتظهر الزاوية عند كل التقاء أو تقاطع.
/// كل خط من أوله إلى آخره؛ الزوايا والدوائر تُعرض والأداة مفتوحة فقط ولا تُحفظ.
enum Joints {
    /// نقطتان على هذا البعد أو أقل (من عرض الصفحة) = طرف واحد.
    static let same: CGFloat = 0.0015
    /// توقف خفيف عند هذه الزوايا.
    private static let stops: [CGFloat] = [45, 60, 90]

    struct Line: Equatable {
        /// مكان الخط في حبر الصفحة.
        var id: Int
        var a: CGPoint
        var b: CGPoint
    }

    struct End: Equatable {
        var line: Line
        var first: Bool
        var pt: CGPoint { first ? line.a : line.b }
        var other: CGPoint { first ? line.b : line.a }
    }

    /// زاوية عند at: من الاتجاه from بمقدار sweep (راديان). room: طول أقصر الضلعين.
    struct Angle: Equatable {
        var at: CGPoint
        var from: CGFloat
        var sweep: CGFloat
        var room: CGFloat
        var degrees: Int { Int((abs(sweep) * 180 / .pi).rounded()) }
    }

    /// k: يضرب نقاط الصفحة (نسبة طبقة الرسم).
    static func lines(_ strokes: [InkStroke], k: CGFloat = 1) -> [Line] {
        strokes.enumerated().compactMap { i, s in
            guard s.joint, s.pts.count >= 2, let a = s.pts.first, let b = s.pts.last else { return nil }
            return Line(id: i, a: CGPoint(x: a.x * k, y: a.y * k), b: CGPoint(x: b.x * k, y: b.y * k))
        }
    }

    static func ends(_ lines: [Line]) -> [End] { lines.flatMap { [End(line: $0, first: true), End(line: $0, first: false)] } }

    /// الفرق بين اتجاهين في (-π، π].
    static func turn(_ a: CGFloat, _ b: CGFloat) -> CGFloat {
        var d = (b - a).truncatingRemainder(dividingBy: 2 * .pi)
        if d > .pi { d -= 2 * .pi }
        if d <= -.pi { d += 2 * .pi }
        return d
    }

    static func nearestEnd(_ lines: [Line], _ p: CGPoint, reach: CGFloat) -> CGPoint? {
        guard let e = ends(lines).map({ $0.pt }).min(by: { dist($0, p) < dist($1, p) }), dist(e, p) <= reach else { return nil }
        return e
    }

    /// الأطراف التي لا يلتقي بها خط آخر.
    static func freeEnds(_ lines: [Line], W: CGFloat) -> [End] {
        let all = ends(lines)
        return all.filter { e in !all.contains { $0.line.id != e.line.id && dist($0.pt, e.pt) <= same * W } }
    }

    /// موضع نهاية خط يبدأ من a والقلم عند b: تلتصق بطرف قريب، أو تتوقف قليلًا عند زاوية معروفة
    /// مع الخط الملتصق ببدايته، وإلا تبقى حيث القلم.
    static func place(_ lines: [Line], from a: CGPoint, to b: CGPoint, reach: CGFloat, W: CGFloat) -> CGPoint {
        if let e = nearestEnd(lines, b, reach: reach), dist(e, a) > reach { return e }
        let len = dist(a, b)
        if len <= 0 { return b }
        let dir = atan2(b.y - a.y, b.x - a.x)
        var add: CGFloat = 0, best: CGFloat = 2.5
        for e in ends(lines) where dist(e.pt, a) <= same * W {
            let d = turn(atan2(e.other.y - e.pt.y, e.other.x - e.pt.x), dir)
            let deg = abs(d) * 180 / .pi
            for s in stops where abs(deg - s) < best {
                best = abs(deg - s)
                add = (s - deg) * .pi / 180 * (d < 0 ? -1 : 1)
            }
        }
        if add == 0 { return b }
        return CGPoint(x: a.x + len * cos(dir + add), y: a.y + len * sin(dir + add))
    }

    /// كل الزوايا: بين الخطوط الملتقية عند طرف، وعند التقاطع. of: زوايا هذا الخط وحده.
    static func angles(_ lines: [Line], W: CGFloat, of id: Int? = nil) -> [Angle] {
        var out: [Angle] = []
        func add(_ at: CGPoint, _ from: CGFloat, _ sweep: CGFloat, _ room: CGFloat, _ i: Int, _ j: Int) {
            if let id = id, i != id, j != id { return }
            if abs(sweep) >= .pi / 180 { out.append(Angle(at: at, from: from, sweep: sweep, room: room)) }
        }
        // الالتقاء: الخطوط الخارجة من نقطة واحدة مرتبة حولها، وزاوية بين كل اثنين متجاورين
        var left = ends(lines)
        while !left.isEmpty {
            let e = left.removeFirst()
            var rays = [e]
            left.removeAll { o in
                let meets = o.line.id != e.line.id && dist(o.pt, e.pt) <= same * W
                if meets { rays.append(o) }
                return meets
            }
            if rays.count < 2 { continue }
            let dirs: [(CGFloat, CGFloat, Int)] = rays.map { (atan2($0.other.y - $0.pt.y, $0.other.x - $0.pt.x), dist($0.pt, $0.other), $0.line.id) }.sorted { $0.0 < $1.0 }
            if dirs.count == 2 {
                add(e.pt, dirs[0].0, turn(dirs[0].0, dirs[1].0), min(dirs[0].1, dirs[1].1), dirs[0].2, dirs[1].2)
            } else {
                for i in dirs.indices {
                    let n = dirs[(i + 1) % dirs.count]
                    var sw = n.0 - dirs[i].0
                    if sw < 0 { sw += 2 * .pi }
                    if sw < .pi { add(e.pt, dirs[i].0, sw, min(dirs[i].1, n.1), dirs[i].2, n.2) }
                }
            }
        }
        // التقاطع: الزاوية الحادة بين الخطين
        for i in lines.indices {
            for j in lines.indices where j > i {
                let a = lines[i].a, b = lines[i].b, c = lines[j].a, d = lines[j].b
                guard let p = crossing(a, b, c, d), ![a, b, c, d].contains(where: { dist($0, p) <= same * W }) else { continue }
                let u = atan2(b.y - a.y, b.x - a.x)
                var sw = turn(u, atan2(d.y - c.y, d.x - c.x)), end = d
                if abs(sw) > .pi / 2 { sw = turn(u, atan2(c.y - d.y, c.x - d.x)); end = c }
                add(p, u, sw, min(dist(p, b), dist(p, end)), lines[i].id, lines[j].id)
            }
        }
        return out
    }

    static func crossing(_ a: CGPoint, _ b: CGPoint, _ c: CGPoint, _ d: CGPoint) -> CGPoint? {
        let rx = b.x - a.x, ry = b.y - a.y, sx = d.x - c.x, sy = d.y - c.y
        let k = rx * sy - ry * sx
        if abs(k) < 1e-6 { return nil }
        let t = ((c.x - a.x) * sy - (c.y - a.y) * sx) / k
        let u = ((c.x - a.x) * ry - (c.y - a.y) * rx) / k
        guard (0...1).contains(t), (0...1).contains(u) else { return nil }
        return CGPoint(x: a.x + rx * t, y: a.y + ry * t)
    }

    /// دائرة السحب لطرف حر: بعده بمسافة gap على امتداد الخط، فيبقى الطرف نفسه لبدء خط ملتصق.
    static func knob(_ e: End, gap: CGFloat, margin: CGFloat, page: CGSize) -> CGPoint {
        let l = max(1e-6, dist(e.pt, e.other))
        let x = e.pt.x + (e.pt.x - e.other.x) / l * gap, y = e.pt.y + (e.pt.y - e.other.y) / l * gap
        return CGPoint(x: min(max(x, margin), max(margin, page.width - margin)), y: min(max(y, margin), max(margin, page.height - margin)))
    }

    /// الطرف الحر الذي نزل القلم على دائرته؛ الأقرب إلى الطرف نفسه يبدأ خطًا جديدًا.
    static func grab(_ lines: [Line], _ p: CGPoint, gap: CGFloat, reach: CGFloat, margin: CGFloat, page: CGSize) -> End? {
        let found = freeEnds(lines, W: page.width).map { ($0, dist(knob($0, gap: gap, margin: margin, page: page), p)) }.min { $0.1 < $1.1 }
        guard let (e, d) = found, d <= reach, d < dist(e.pt, p) else { return nil }
        return e
    }
}

/// نهاية السهم قرب شكل مغلق: طرفه يبقى حيث القلم، واتجاهه يميل نحو أقرب نقطة على الحافة، أكثر كلما اقترب.
/// داخل الشكل يبقى الاتجاه إلى الداخل، فلا ينقلب عند عبور الحافة. رأس المستقيم وحده يميل،
/// والمنكسر والمنحني يدخل خطهما نفسه نحو الشكل.
enum ArrowSnap {
    /// angle: الاتجاه نحو الحافة، وpull: مقدار الميل إليه (0…1).
    struct Hit: Equatable { var target: Int; var angle: CGFloat; var pull: CGFloat }
    /// يبدأ الميل من هذا البعد (من عرض الصفحة)، ويكتمل عند full.
    static let reach: CGFloat = 0.05
    static let full: CGFloat = 0.025

    /// k: نسبة نقاط الطبقة (a وb بها) إلى نقاط الصفحة (الخطوط بها).
    static func find(_ list: [InkStroke], from a: CGPoint, to b: CGPoint, W: CGFloat, k: CGFloat = 1) -> Hit? {
        var best: (i: Int, d: CGFloat, pts: [CGPoint])?
        for (i, s) in list.enumerated() where s.shape && !s.fill && s.isClosed && !s.isArrowHead {
            let box = s.pointBounds.applying(CGAffineTransform(scaleX: k, y: k))
            guard box.insetBy(dx: -reach * W, dy: -reach * W).contains(b) else { continue }
            let pts = s.pts.map { CGPoint(x: $0.x * k, y: $0.y * k) }
            let d = outlineDist(pts, b)
            guard d < best?.d ?? (reach * W) else { continue }
            // السهم يبدأ من داخل الشكل نفسه: خارجٌ منه لا إليه
            if InkFill.winding(a, [pts]) != 0 { continue }
            best = (i, d, pts)
        }
        guard let s = best else { return nil }
        // أقرب نقطة على الحافة، واتجاه الضلع الذي هي عليه
        var near = s.pts[0], side = CGPoint(x: 1, y: 0), min2 = CGFloat.greatestFiniteMagnitude
        for i in 1..<s.pts.count {
            let p = s.pts[i - 1], q = s.pts[i]
            let dx = q.x - p.x, dy = q.y - p.y, l2 = dx * dx + dy * dy
            let f: CGFloat = l2 <= 0 ? 0 : min(1, max(0, ((b.x - p.x) * dx + (b.y - p.y) * dy) / l2))
            let n = CGPoint(x: p.x + dx * f, y: p.y + dy * f)
            let d2 = (n.x - b.x) * (n.x - b.x) + (n.y - b.y) * (n.y - b.y)
            if d2 < min2 && l2 > 0 { min2 = d2; near = n; side = CGPoint(x: dx / sqrt(l2), y: dy / sqrt(l2)) }
        }
        let angle: CGFloat
        if s.d > 1e-4 * W {
            let out: CGFloat = InkFill.winding(b, [s.pts]) != 0 ? -1 : 1
            angle = atan2((near.y - b.y) * out, (near.x - b.x) * out)
        } else {
            // على الحافة نفسها: عموديًا عليها نحو الداخل
            let n = CGPoint(x: -side.y, y: side.x)
            let inward = InkFill.winding(CGPoint(x: b.x + n.x * 0.002 * W, y: b.y + n.y * 0.002 * W), [s.pts]) != 0
            angle = inward ? atan2(n.y, n.x) : atan2(-n.y, -n.x)
        }
        let t = min(1, max(0, (reach * W - s.d) / ((reach - full) * W)))
        return Hit(target: s.i, angle: angle, pull: t * t * (3 - 2 * t))
    }

    /// الاتجاه from بعد ميله نحو الشكل.
    static func turned(_ from: CGFloat, _ hit: Hit) -> CGFloat { from + Joints.turn(from, hit.angle) * hit.pull }

    /// زوايا سهم منكسر آخره عمودي نحو الشكل: بزاوية واحدة إن أمكن، وإلا بزاويتين. nil: لا مكان.
    static func elbow(_ a: CGPoint, _ b: CGPoint, _ hit: Hit, head: CGFloat) -> [CGPoint]? {
        let dx = b.x - a.x, dy = b.y - a.y
        let ux = cos(hit.angle), uy = sin(hit.angle)
        // آخر المنكسر المعتاد رأسي: يبقى كذلك عند التقارب فلا يتقلب
        let up = abs(uy) * 1.25 >= abs(ux)
        let sx: CGFloat = up ? 0 : ux >= 0 ? 1 : -1
        let sy: CGFloat = up ? (uy >= 0 ? 1 : -1) : 0
        if up && dy * sy >= head * 1.1 { return [a, CGPoint(x: b.x, y: a.y), b] }
        if !up && dx * sx >= head * 1.1 { return [a, CGPoint(x: a.x, y: b.y), b] }
        let room = head * 1.6
        if hypot(dx, dy) < room { return nil }
        let q = CGPoint(x: b.x - sx * room, y: b.y - sy * room)
        return up ? [a, CGPoint(x: a.x, y: q.y), q, b] : [a, CGPoint(x: q.x, y: a.y), q, b]
    }

    /// السهم المنحني: مقابض المنحنى من a إلى m، ثم جزء مستقيم حتى b. قرب شكل يدور آخره كله نحوه.
    static func curve(_ a: CGPoint, _ b: CGPoint, _ hit: Hit?) -> (c1: CGPoint, c2: CGPoint, m: CGPoint) {
        let span = abs(b.x - a.x), len = hypot(b.x - a.x, b.y - a.y)
        let flat: CGFloat = b.x >= a.x ? 0 : .pi
        let pull = hit?.pull ?? 0
        let ang = hit.map { turned(flat, $0) } ?? flat
        let tail = span * 0.38 * (1 - pull) + len * 0.12 * pull
        let grip = span * 0.62 * 0.6 * (1 - pull) + len * 0.4 * pull
        let m = CGPoint(x: b.x - cos(ang) * tail, y: b.y - sin(ang) * tail)
        return (CGPoint(x: a.x + (b.x - a.x) * 0.62 * 0.6, y: a.y), CGPoint(x: m.x - cos(ang) * grip, y: m.y - sin(ang) * grip), m)
    }
}

/// «ارسم وأبقِ»: الشكل بعد تحريك القلم من from إلى to وهو مضغوط: المغلق يكبر أو يصغر حول مركزه،
/// والخط أو السهم يتبع طرفه القلم وتبقى بدايته.
enum HoldResize {
    static func apply(_ shape: [[CGPoint]], from: CGPoint, to: CGPoint, W: CGFloat) -> [[CGPoint]] {
        guard let main = shape.first, let o = main.first, let e = main.last else { return shape }
        if shape.count == 1, main.count > 3, dist(o, e) < 1e-3 * W {
            let xs = main.map { $0.x }, ys = main.map { $0.y }
            let l = xs.min() ?? 0, r = xs.max() ?? 0, t = ys.min() ?? 0, b = ys.max() ?? 0
            let c = CGPoint(x: (l + r) / 2, y: (t + b) / 2), d0 = dist(from, c)
            if d0 < 0.004 * W { return shape }
            let big = max(r - l, b - t, 1e-4 * W)
            let k = min(max(dist(to, c) / d0, 0.02 * W / big), W / big + 1)
            return [main.map { CGPoint(x: c.x + ($0.x - c.x) * k, y: c.y + ($0.y - c.y) * k) }]
        }
        let ux = from.x - o.x, uy = from.y - o.y, vx = to.x - o.x, vy = to.y - o.y
        let l2 = ux * ux + uy * uy
        if l2 < 1e-5 * W * W || vx * vx + vy * vy < 1e-4 * W * W { return shape }
        // دوران وتكبير معًا ينقلان u إلى v
        let c = (vx * ux + vy * uy) / l2, s = (vy * ux - vx * uy) / l2
        return shape.map { $0.map { p in
            let x = p.x - o.x, y = p.y - o.y
            return CGPoint(x: o.x + x * c - y * s, y: o.y + x * s + y * c)
        } }
    }
}

/// مقابض إطار التحديد: أربعة أركان للتكبير حول الركن المقابل، ومقبض تدوير.
enum LassoFrame {
    static let gap: CGFloat = 34
    static let margin: CGFloat = 12

    /// 0 أعلى يسار، 1 أعلى يمين، 2 أسفل يمين، 3 أسفل يسار.
    static func corner(_ b: CGRect, _ i: Int) -> CGPoint {
        CGPoint(x: i == 1 || i == 2 ? b.maxX : b.minX, y: i >= 2 ? b.maxY : b.minY)
    }

    /// الركن تحت القلم أو nil. داخل إطار صغير تضيق مساحة الأركان ليبقى مكان للتحريك.
    static func cornerAt(_ b: CGRect, _ p: CGPoint) -> Int? {
        let reach = b.contains(p) ? min(28, 0.3 * min(b.width, b.height)) : 28
        guard let i = (0..<4).min(by: { dist(corner(b, $0), p) < dist(corner(b, $1), p) }) else { return nil }
        return dist(corner(b, i), p) < reach ? i : nil
    }

    /// مقبض التدوير: فوق الإطار، أو تحته إن لم يتسع أعلى الصفحة، أو داخله إن لم يتسع الاثنان.
    static func knob(_ b: CGRect, height: CGFloat, gap: CGFloat = gap, margin: CGFloat = margin) -> CGPoint {
        let y = b.minY - gap >= margin ? b.minY - gap : (b.maxY + gap <= height - margin ? b.maxY + gap : b.minY + gap)
        return CGPoint(x: b.midX, y: y)
    }
}
