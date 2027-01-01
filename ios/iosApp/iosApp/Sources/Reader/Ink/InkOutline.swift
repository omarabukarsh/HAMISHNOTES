import Foundation
import CoreGraphics

/// قلم الحبر والفرشاة: الخط شكل واحد مملوء بحدود ناعمة، بدل مقاطع قصيرة لكل منها سماكتها ونهايتها المستديرة
/// (كانت تترك نتوءات كالخرز على الحواف وقفزات في السماكة).
///
/// الطريقة:
/// - منحنى Catmull-Rom (المتمركز) يمر بنقاط القلم، يُؤخذ منه عينات بخطوة تتبع سماكة الخط وانعطافه.
/// - السماكة تُنعَّم بحسب المسافة المقطوعة ويُحدّ تغيّرها لكل وحدة مسافة: الضغط الذي يصل على دفعات لا يظهر قفزات.
/// - كل قطعة من الخط حدٌّ واحد: الحافة اليسرى ذهابًا، نهاية مستديرة، الحافة اليمنى إيابًا، بداية مستديرة.
///   تُقسم القطعة فقط حيث تنثني حافة على نفسها (انعطاف حاد أو حافة ترجع للخلف)، ويُسدّ ما بين القطعتين بغلاف دائرتين.
///   كل الحدود باتجاه دوران واحد، فالملء (nonZero) يجمعها دون ثقوب.
/// - النقاط المتقاربة جدًا (ارتعاش اليد آخر الخط) لا تُضاف؛ آخرها يُستعمل نهايةً للخط فقط.
/// - البناء تدريجي: ما اكتمل من الخط الحي لا يُعاد حسابه، فقط الذيل. الخط الحي والمحفوظ يُبنيان بالطريقة نفسها.
///
/// الوحدة: نقاط الصفحة (الصفحة نحو 600 نقطة عرضًا).
enum InkOutline {
    /// سماكة الخط من الضغط: الفرشاة أكثر تأثرًا بالضغط من قلم الحبر.
    static func params(_ tool: Tool) -> (base: CGFloat, gain: CGFloat) {
        tool == .brush ? (0.15, 1.5) : (0.4, 1)
    }

    /// عينة على الخط: موضعها ونصف السماكة عندها.
    struct Sample: Equatable {
        var p: CGPoint
        var r: CGFloat
        /// متى نزلت على الورق (لانتشار الحبر في الخط الحي فقط).
        var t: TimeInterval = 0
    }

    // ---------------------------------------------------------------- البناء التدريجي

    final class Builder {
        let width: CGFloat
        let base: CGFloat
        let gain: CGFloat

        /// نقاط القلم المقبولة وسماكاتها بعد التنعيم.
        private var pts: [CGPoint] = []
        private var ws: [CGFloat] = []
        private var ts: [TimeInterval] = []
        /// الحبر ينتشر: الجديد من الخط أنحف حتى يكتمل (InkSpread)، ولا تُثبَّت قطعة قبل أن يكتمل عرضها.
        let spread: Bool
        /// نقطة قريبة جدًا من السابقة (ارتعاش): لا تدخل الخط إلا نهايةً له.
        private var pending: (p: CGPoint, w: CGFloat, t: TimeInterval)?
        /// عدد المقاطع [i, i+1] التي أُخذت عيناتها نهائيًا.
        private var sampled = 0
        /// عينات القطعة التي لم تُثبَّت بعد.
        private var open: [Sample] = []
        /// الحدود المثبتة (لا تتغير بعد ذلك).
        private(set) var committed: [[CGPoint]] = []

        /// بعد هذا العدد من العينات تُثبَّت القطعة: تكلفة الخط الحي لكل إطار لا تكبر مع طوله.
        static let chunk = 48

        init(width: CGFloat, tool: Tool, spread: Bool = false) {
            self.spread = spread
            self.width = max(0.05, width)
            let k = InkOutline.params(tool)
            base = k.base
            gain = k.gain
        }

        private func rawWidth(_ pressure: CGFloat) -> CGFloat {
            max(0.05, width * (base + gain * max(0, pressure)))
        }

        /// السماكة تتبع الضغط على مسافة نحو سماكة الخط (1% من عرض الصفحة على الأقل)، وتغيّرها محدود لكل وحدة مسافة.
        private func smoothWidth(prev: CGFloat, raw: CGFloat, d: CGFloat) -> CGFloat {
            let span = max(width, 6)
            let a = 1 - exp(-d / span)
            let w = prev + (raw - prev) * a
            let cap = 0.2 * d
            return min(max(w, prev - cap), prev + cap)
        }

        /// يضيف نقطة من القلم. يعيد الحدود التي ثُبّتت الآن (إن وُجدت) لتُضاف إلى ما رُسم.
        @discardableResult
        func add(_ q: CGPoint, pressure: CGFloat, at t: TimeInterval = 0) -> [[CGPoint]] {
            let raw = rawWidth(pressure)
            guard let last = pts.last, let lastW = ws.last else {
                pts = [q]; ws = [raw]; ts = [t]
                return []
            }
            let d = hypot(q.x - last.x, q.y - last.y)
            // ارتعاش أصغر من الخط لا يُرى: لا يغيّر اتجاه الخط ولا يقسمه
            if d < max(0.05, lastW / 4) {
                pending = (q, raw, t)
                return []
            }
            pending = nil
            pts.append(q)
            ws.append(smoothWidth(prev: lastW, raw: raw, d: d))
            ts.append(t)
            // المقطع [i, i+1] نهائي حين تُعرف النقطة i+2
            while sampled + 2 < pts.count {
                InkOutline.sampleSegment(sampled, pts, ws, ts, into: &open)
                sampled += 1
            }
            return spread ? advance(t) : commit()
        }

        /// يُثبّت القطع التي اكتمل عرضها حتى هذا الوقت. يعيد حدودها.
        func advance(_ now: TimeInterval) -> [[CGPoint]] {
            var out: [[CGPoint]] = []
            while open.count > Self.chunk, now - open[Self.chunk - 1].t >= InkSpread.time { out += commit() }
            return out
        }

        /// في الخط جزء لم يكتمل عرضه بعد.
        func young(_ now: TimeInterval) -> Bool { spread && now - max(ts.last ?? 0, pending?.t ?? 0) < InkSpread.time }

        private func commit() -> [[CGPoint]] {
            guard open.count > Self.chunk else { return [] }
            let head = Array(open[0..<Self.chunk])
            // القطعتان تشتركان في عينة: نهايتاهما المستديرتان تتراكبان فلا يظهر بينهما فاصل
            open = Array(open[(Self.chunk - 1)...])
            let out = InkOutline.contours(head)
            committed += out
            return out
        }

        /// ما لم يُثبَّت بعد: آخر الخط حتى القلم (مع نقاط تنبؤية لا تُحفظ).
        /// now: وقت العرض، وborn: وقت النقاط التنبؤية (لانتشار الحبر).
        func tail(extra: [InkPt] = [], now: TimeInterval = 0, born: TimeInterval = 0) -> [[CGPoint]] {
            guard !pts.isEmpty else { return [] }
            // من آخر المثبَّت فقط: لا تكبر التكلفة مع طول الخط
            let cut = max(0, sampled - 1)
            var tp = Array(pts[cut...]), tw = Array(ws[cut...]), tt = Array(ts[cut...])
            func push(_ q: CGPoint, _ raw: CGFloat, _ t: TimeInterval) {
                let d = hypot(q.x - tp[tp.count - 1].x, q.y - tp[tp.count - 1].y)
                guard d > 0.01 else { return }
                tp.append(q)
                tw.append(smoothWidth(prev: tw[tw.count - 1], raw: raw, d: d))
                tt.append(t)
            }
            if let e = pending { push(e.p, e.w, e.t) }
            for e in extra { push(e.cg, rawWidth(e.p), born) }
            if tp.count == 1 {
                return InkOutline.contours(grown(open.isEmpty ? [Sample(p: tp[0], r: tw[0] / 2, t: tt[0])] : open, now))
            }
            var s = open
            for i in (sampled - cut)..<(tp.count - 1) { InkOutline.sampleSegment(i, tp, tw, tt, into: &s) }
            return InkOutline.contours(grown(s, now))
        }

        /// العينات بعرضها في هذا الوقت: الجديدة منها وحدها أنحف.
        private func grown(_ s: [Sample], _ now: TimeInterval) -> [Sample] {
            guard spread else { return s }
            var s = s
            for i in s.indices.reversed() {
                let age = now - s[i].t
                if age >= InkSpread.time { break }
                s[i].r *= InkSpread.factor(age)
            }
            return s
        }

        /// الخط كاملًا.
        func all(extra: [InkPt] = []) -> [[CGPoint]] { committed + tail(extra: extra) }
    }

    // ---------------------------------------------------------------- الخط المحفوظ

    /// حدود خط محفوظ كاملًا (بنقاط الصفحة).
    static func polygons(_ pts: [InkPt], width: CGFloat, tool: Tool) -> [[CGPoint]] {
        let b = Builder(width: width, tool: tool)
        for p in pts { b.add(p.cg, pressure: p.p) }
        return b.all()
    }

    // ---------------------------------------------------------------- الهندسة

    /// عينات المقطع [i, i+1] على منحنى Catmull-Rom؛ أول مقطع يضيف بدايته أيضًا.
    static func sampleSegment(_ i: Int, _ pts: [CGPoint], _ ws: [CGFloat], _ ts: [TimeInterval], into out: inout [Sample]) {
        let n = pts.count
        guard i >= 0, i + 1 < n else { return }
        let p0 = pts[max(i - 1, 0)], p1 = pts[i], p2 = pts[i + 1], p3 = pts[min(i + 2, n - 1)]
        let w1 = ws[i], w2 = ws[i + 1]
        if out.isEmpty { out.append(Sample(p: p1, r: w1 / 2, t: ts[i])) }
        let len = hypot(p2.x - p1.x, p2.y - p1.y)
        // الخطوة تتبع السماكة (لا التكبير)، والانعطاف لا يزيد على نحو 12° بين عينتين
        let step = min(max((w1 + w2) / 2 * 0.5, 0.25), 3)
        var count = Int((len / step).rounded(.up))
        let turn = angle(CGPoint(x: p2.x - p0.x, y: p2.y - p0.y), CGPoint(x: p3.x - p1.x, y: p3.y - p1.y))
        count = max(count, Int((turn / (12 * .pi / 180)).rounded(.up)))
        count = min(max(count, 1), 32)
        for k in 1...count {
            let u = CGFloat(k) / CGFloat(count)
            let p = k == count ? p2 : catmullRom(p0, p1, p2, p3, u)
            let r = (w1 + (w2 - w1) * u) / 2
            if let last = out.last, hypot(p.x - last.p.x, p.y - last.p.y) < 1e-4 {
                out[out.count - 1].r = max(last.r, r)
                continue
            }
            out.append(Sample(p: p, r: r, t: ts[i] + (ts[i + 1] - ts[i]) * Double(u)))
        }
    }

    /// Catmull-Rom المتمركز (alpha = 0.5): لا عُقد ولا تجاوز عند تقارب النقاط.
    static func catmullRom(_ p0: CGPoint, _ p1: CGPoint, _ p2: CGPoint, _ p3: CGPoint, _ u: CGFloat) -> CGPoint {
        func knot(_ t: CGFloat, _ a: CGPoint, _ b: CGPoint) -> CGFloat {
            t + max(sqrt(hypot(b.x - a.x, b.y - a.y)), 1e-4)
        }
        let t0: CGFloat = 0
        let t1 = knot(t0, p0, p1), t2 = knot(t1, p1, p2), t3 = knot(t2, p2, p3)
        let t = t1 + (t2 - t1) * u
        func lerp(_ a: CGPoint, _ b: CGPoint, _ ta: CGFloat, _ tb: CGFloat) -> CGPoint {
            let f = (t - ta) / (tb - ta)
            return CGPoint(x: a.x + (b.x - a.x) * f, y: a.y + (b.y - a.y) * f)
        }
        let a1 = lerp(p0, p1, t0, t1), a2 = lerp(p1, p2, t1, t2), a3 = lerp(p2, p3, t2, t3)
        let b1 = lerp(a1, a2, t0, t2), b2 = lerp(a2, a3, t1, t3)
        let c = lerp(b1, b2, t1, t2)
        // نقاط مكررة قد تعطي قيمًا غير منتهية: الرجوع إلى الخط المستقيم
        if !c.x.isFinite || !c.y.isFinite { return CGPoint(x: p1.x + (p2.x - p1.x) * u, y: p1.y + (p2.y - p1.y) * u) }
        return c
    }

    /// حدود عينات قطعة من الخط: تُقسم حيث تنثني حافة، وكل حد باتجاه دوران واحد.
    static func contours(_ s: [Sample]) -> [[CGPoint]] {
        guard let first = s.first else { return [] }
        if s.count == 1 { return [circle(first)] }
        // المماس عند كل عينة من جارتيها
        var t = [CGPoint](repeating: CGPoint(x: 1, y: 0), count: s.count)
        for i in s.indices {
            let a = s[max(i - 1, 0)].p, b = s[min(i + 1, s.count - 1)].p
            if let u = unit(CGPoint(x: b.x - a.x, y: b.y - a.y)) { t[i] = u } else if i > 0 { t[i] = t[i - 1] }
        }
        var out: [[CGPoint]] = []
        var start = 0
        let sharp = cos(60 * CGFloat.pi / 180)
        for i in 1..<s.count {
            let n0 = normal(t[i - 1]), n1 = normal(t[i])
            let l0 = shift(s[i - 1].p, n0, s[i - 1].r), l1 = shift(s[i].p, n1, s[i].r)
            let r0 = shift(s[i - 1].p, n0, -s[i - 1].r), r1 = shift(s[i].p, n1, -s[i].r)
            let fold = dot(t[i - 1], t[i]) < sharp
                || dot(CGPoint(x: l1.x - l0.x, y: l1.y - l0.y), t[i]) <= 0
                || dot(CGPoint(x: r1.x - r0.x, y: r1.y - r0.y), t[i]) <= 0
            if fold {
                out.append(piece(s, t, start, i - 1))
                out.append(hull(s[i - 1], s[i]))
                start = i
            }
        }
        out.append(piece(s, t, start, s.count - 1))
        return out
    }

    /// حد قطعة: الحافة اليسرى ذهابًا، نهاية مستديرة، الحافة اليمنى إيابًا، بداية مستديرة.
    private static func piece(_ s: [Sample], _ t: [CGPoint], _ a: Int, _ b: Int) -> [CGPoint] {
        if a == b { return circle(s[a]) }
        var poly: [CGPoint] = []
        poly.reserveCapacity((b - a + 1) * 2 + 16)
        for i in a...b { poly.append(shift(s[i].p, normal(t[i]), s[i].r)) }
        // النهاية: من اليسار إلى اليمين مرورًا بالأمام
        arc(&poly, s[b], from: atan2(t[b].y, t[b].x) + .pi / 2)
        for i in stride(from: b, through: a, by: -1) { poly.append(shift(s[i].p, normal(t[i]), -s[i].r)) }
        // البداية: من اليمين إلى اليسار مرورًا بالخلف
        arc(&poly, s[a], from: atan2(t[a].y, t[a].x) - .pi / 2)
        return oriented(poly)
    }

    /// نصف دائرة (النقاط الوسطى فقط) من الزاوية from بتناقص π.
    private static func arc(_ poly: inout [CGPoint], _ c: Sample, from: CGFloat) {
        let steps = 8
        for k in 1..<steps {
            let a = from - .pi * CGFloat(k) / CGFloat(steps)
            poly.append(CGPoint(x: c.p.x + cos(a) * c.r, y: c.p.y + sin(a) * c.r))
        }
    }

    static func circle(_ c: Sample, steps: Int = 16) -> [CGPoint] {
        let r = max(c.r, 0.025)
        return oriented((0..<steps).map { k in
            let a = 2 * CGFloat.pi * CGFloat(k) / CGFloat(steps)
            return CGPoint(x: c.p.x + cos(a) * r, y: c.p.y + sin(a) * r)
        })
    }

    /// الغلاف المحدّب لدائرتين متجاورتين (يسدّ ما بين قطعتين انقسم الخط بينهما).
    static func hull(_ a: Sample, _ b: Sample) -> [CGPoint] {
        convexHull(circle(a, steps: 12) + circle(b, steps: 12))
    }

    /// الغلاف المحدّب (monotone chain)، باتجاه الدوران الموحّد.
    static func convexHull(_ pts: [CGPoint]) -> [CGPoint] {
        let p = pts.sorted { $0.x == $1.x ? $0.y < $1.y : $0.x < $1.x }
        guard p.count >= 3 else { return p }
        func cross(_ o: CGPoint, _ a: CGPoint, _ b: CGPoint) -> CGFloat {
            (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)
        }
        var lower: [CGPoint] = []
        for q in p {
            while lower.count >= 2, cross(lower[lower.count - 2], lower[lower.count - 1], q) <= 0 { lower.removeLast() }
            lower.append(q)
        }
        var upper: [CGPoint] = []
        for q in p.reversed() {
            while upper.count >= 2, cross(upper[upper.count - 2], upper[upper.count - 1], q) <= 0 { upper.removeLast() }
            upper.append(q)
        }
        return oriented(Array(lower.dropLast()) + Array(upper.dropLast()))
    }

    /// المساحة الموقّعة (موجبة لاتجاه الدوران الموحّد).
    static func signedArea(_ poly: [CGPoint]) -> CGFloat {
        guard poly.count >= 3 else { return 0 }
        var a: CGFloat = 0
        for i in poly.indices {
            let p = poly[i], q = poly[(i + 1) % poly.count]
            a += p.x * q.y - q.x * p.y
        }
        return a / 2
    }

    /// كل الحدود باتجاه واحد: التراكب يُملأ ولا يصير ثقبًا.
    static func oriented(_ poly: [CGPoint]) -> [CGPoint] {
        signedArea(poly) < 0 ? Array(poly.reversed()) : poly
    }

    // ---------------------------------------------------------------- متجهات

    private static func unit(_ v: CGPoint) -> CGPoint? {
        let l = hypot(v.x, v.y)
        return l > 1e-9 ? CGPoint(x: v.x / l, y: v.y / l) : nil
    }

    private static func normal(_ t: CGPoint) -> CGPoint { CGPoint(x: -t.y, y: t.x) }

    private static func dot(_ a: CGPoint, _ b: CGPoint) -> CGFloat { a.x * b.x + a.y * b.y }

    private static func shift(_ p: CGPoint, _ n: CGPoint, _ k: CGFloat) -> CGPoint {
        CGPoint(x: p.x + n.x * k, y: p.y + n.y * k)
    }

    private static func angle(_ a: CGPoint, _ b: CGPoint) -> CGFloat {
        guard let u = unit(a), let v = unit(b) else { return 0 }
        return acos(min(1, max(-1, dot(u, v))))
    }
}

// MARK: - CoreGraphics (المسارات)

extension InkOutline {
    private static let cache: NSCache<NSString, CGPath> = {
        let c = NSCache<NSString, CGPath>()
        c.countLimit = 4000
        return c
    }()

    /// مسار الخط المحفوظ (محفوظ في ذاكرة مؤقتة: إعادة رسم الصفحة لا تعيد الحساب).
    static func path(for s: InkStroke) -> CGPath {
        guard let f = s.pts.first, let l = s.pts.last else { return CGMutablePath() }
        let m = s.pts[s.pts.count / 2]
        let key = "\(s.tool.rawValue)|\(s.width)|\(s.t)|\(s.pts.count)|\(f.x),\(f.y),\(f.p)|\(m.x),\(m.y),\(m.p)|\(l.x),\(l.y),\(l.p)" as NSString
        if let hit = cache.object(forKey: key) { return hit }
        let p = cgPath(polygons(s.pts, width: s.width, tool: s.tool))
        cache.setObject(p, forKey: key)
        return p
    }

    static func cgPath(_ polys: [[CGPoint]], transform: CGAffineTransform = .identity) -> CGPath {
        let path = CGMutablePath()
        append(polys, to: path, transform: transform)
        return path
    }

    static func append(_ polys: [[CGPoint]], to path: CGMutablePath, transform: CGAffineTransform = .identity) {
        for poly in polys where poly.count >= 3 {
            path.addLines(between: poly, transform: transform)
            path.closeSubpath()
        }
    }
}
