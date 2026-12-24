import Foundation

// علامة الكتابة المربوطة بالتسجيل (AudioMarks.kt في أندرويد): دائرة تشغيل وخط مرسومان كأنهما بالقلم
// بجانب كل فقرة كُتبت أثناء تسجيل. هنا الحساب والألوان والمسارات؛ والعرض في AudioMarksView.swift.

/// فقرة كُتبت أثناء تسجيل. الحدود نسبية لعرض الصفحة. side: -1 العلامة يسارها، 1 يمينها.
struct AudioPara: Equatable {
    let rec: String
    let first: Int64
    let last: Int64
    let box: CGRect
    let side: Int
    var id: String { "\(rec):\(first)" }
}

enum AudioMarks {
    /// خط قلم ووقت كتابته.
    struct Item { let ink: HwInk; let t: Int64 }
    /// تسجيل: من بدايته ومدته (ملّي ثانية).
    struct Span { let id: String; let start: Int64; let ms: Int64 }

    /// يبدأ التشغيل قبل أول خط بثانيتين، كما في شريط التحديد.
    static let lead: Int64 = 2000
    /// المساحة التي تحتاجها العلامة بجانب الفقرة (بوحدات العلامة).
    static let room: CGFloat = 40

    static func fromMs(_ p: AudioPara, recStart: Int64) -> Int64 { max(0, p.first - recStart - lead) }

    // ---------------------------------------------------------------- الفقرات

    /// يجمع خطوط القلم المكتوبة أثناء تسجيل في فقرات: المتقارب معًا، والتسجيلان المختلفان لا يجتمعان.
    /// room: عرض العلامة نسبةً إلى عرض الصفحة. lang: 0 عربي، 1 إنجليزي، 2 الاثنان.
    static func paragraphs(_ items: [Item], _ recs: [Span], lang: Int, room: CGFloat) -> [AudioPara] {
        guard !recs.isEmpty else { return [] }
        var order: [String] = []
        var byRec: [String: [Item]] = [:]
        for it in items where it.t > 0 {
            guard let r = recs.first(where: { it.t >= $0.start && it.t <= $0.start + $0.ms }) else { continue }
            if byRec[r.id] == nil { order.append(r.id) }
            byRec[r.id, default: []].append(it)
        }
        var out: [AudioPara] = []
        for rec in order {
            let list = byRec[rec] ?? []
            let h = min(max(InkLines.writingHeight(list.map { $0.ink }), 0.008), 0.06)
            for g in groups(list, 1.8 * h, 0.9 * h) {
                let l = g.map { $0.ink.l }.min()!, t = g.map { $0.ink.t }.min()!
                let r = g.map { $0.ink.r }.max()!, b = g.map { $0.ink.b }.max()!
                // نقطة أو شرطة شاردة ليست فقرة
                if max(r - l, b - t) < 0.4 * h { continue }
                let box = CGRect(x: l, y: t, width: r - l, height: b - t)
                out.append(AudioPara(rec: rec, first: g.map { $0.t }.min()!, last: g.map { $0.t }.max()!, box: box,
                                     side: side(g.map { $0.ink }, box, lang, room)))
            }
        }
        return out.sorted { $0.box.minY < $1.box.minY }
    }

    /// مجموعات متصلة: خطان متجاوران إن كان الفراغ بين مستطيليهما أقل من (gx, gy). بترتيب الرسم داخل كل مجموعة.
    private static func groups(_ n: [Item], _ gx: CGFloat, _ gy: CGFloat) -> [[Item]] {
        var up = Array(n.indices)
        func root(_ i: Int) -> Int {
            var k = i
            while up[k] != k { up[k] = up[up[k]]; k = up[k] }
            return k
        }
        let order = n.indices.sorted { n[$0].ink.t < n[$1].ink.t }
        let tall = n.map { $0.ink.h }.max() ?? 0
        for a in order.indices {
            let i = order[a], p = n[i].ink
            var c = a - 1
            while c >= 0 {
                let j = order[c], q = n[j].ink
                c -= 1
                if q.t + tall + gy < p.t { break }
                if p.l - gx <= q.r && q.l - gx <= p.r && p.t - gy <= q.b && q.t - gy <= p.b { up[root(i)] = root(j) }
            }
        }
        var ids: [Int] = []
        var m: [Int: [Item]] = [:]
        for i in n.indices {
            let r = root(i)
            if m[r] == nil { ids.append(r) }
            m[r, default: []].append(n[i])
        }
        return ids.map { m[$0]! }
    }

    /// يمين العربية ويسار غيرها؛ وإن جُهل الاتجاه أو لم تتسع جهته فالجهة الأوسع.
    private static func side(_ ink: [HwInk], _ b: CGRect, _ lang: Int, _ room: CGFloat) -> Int {
        let wide = 1 - b.maxX > b.minX ? 1 : -1
        let want = rtl(ink, lang).map { $0 ? 1 : -1 } ?? wide
        let free = want == 1 ? 1 - b.maxX : b.minX
        return free >= room ? want : wide
    }

    /// اتجاه أغلب الكلمات، أو nil إن لم يكشفه الخط (يتبع الافتراضي في الحالتين).
    private static func rtl(_ ink: [HwInk], _ lang: Int) -> Bool? {
        if lang == 0 { return true }
        if lang == 1 { return false }
        func vote(_ d: Bool) -> Bool? {
            let w = HandwritingLayout.lines(ink, lang: lang, defaultRtl: d).flatMap { $0.runs.flatMap { $0.words } }
            return w.isEmpty ? nil : w.filter { $0.rtl }.count * 2 > w.count
        }
        guard let a = vote(true), a == vote(false) else { return nil }
        return a
    }

    /// الفقرة التي يُسمع ما كُتب فيها الآن: آخر فقرة بدأ وقتها. starts: بدايات فقرات هذا التسجيل في الصفحات المعروضة.
    /// تعيد التقدم داخلها (0..1)، أو nil إن لم تكن هي.
    static func progress(_ p: AudioPara, recStart: Int64, durationMs: Int64, pos: Int64, starts: [Int64]) -> CGFloat? {
        let from = fromMs(p, recStart: recStart)
        let next = starts.filter { $0 > from }.min() ?? Int64.max
        if pos < from - 300 || pos >= next { return nil }
        let to = max(from + 1000, min(p.last - recStart + lead, next, durationMs))
        return min(1, max(0, CGFloat(pos - from) / CGFloat(to - from)))
    }

    // ---------------------------------------------------------------- الألوان

    static let base: UInt32 = 0xFF1265DB

    /// مزج مباشر في sRGB.
    static func mix(_ a: UInt32, _ b: UInt32, _ t: Double) -> UInt32 {
        let x = ColorMath.channels(a), y = ColorMath.channels(b)
        return ColorMath.pack(x.r + (y.r - x.r) * t, x.g + (y.g - x.g) * t, x.b + (y.b - x.b) * t)
    }

    static func inverted(_ c: UInt32) -> UInt32 { c ^ 0x00FF_FFFF }

    /// يقرّب اللون من الأسود أو الأبيض (أيهما أوضح على الورقة) حتى يبلغ التباين المطلوب.
    static func adapt(_ c: UInt32, on bg: UInt32, min: Double = 5) -> UInt32 {
        if ColorMath.contrast(c, bg) >= min { return c }
        let to = ColorMath.bestOn(bg)
        for i in 1...24 {
            let m = mix(c, to, Double(i) * 0.04)
            if ColorMath.contrast(m, bg) >= min { return m }
        }
        return to
    }

    /// أخف ما يبقى مقروءًا من اللون على الورقة.
    static func softer(_ c: UInt32, on bg: UInt32, min: Double = 3.5) -> UInt32 {
        for i in 0..<24 {
            let m = mix(bg, c, 0.3 + Double(i) * 0.03)
            if ColorMath.contrast(m, bg) >= min { return m }
        }
        return c
    }

    // ---------------------------------------------------------------- الرسم بأسلوب القلم

    /// خط قلم: يمر بالنقاط (Catmull-Rom) وتتغير سماكته كضغط اليد، ويرق طرفاه بقدر taper. يعيد حدوده المغلقة.
    static func outline(_ pts: [CGPoint], w: CGFloat, seed: CGFloat, taper: CGFloat) -> [CGPoint] {
        guard pts.count > 1 else { return [] }
        var c: [CGPoint] = []
        c.reserveCapacity(pts.count * 14 + 1)
        for i in 0..<(pts.count - 1) {
            let p0 = pts[max(0, i - 1)], p1 = pts[i], p2 = pts[i + 1], p3 = pts[min(pts.count - 1, i + 2)]
            for k in 0..<14 {
                let t = CGFloat(k) / 14
                c.append(CGPoint(x: spline(p0.x, p1.x, p2.x, p3.x, t), y: spline(p0.y, p1.y, p2.y, p3.y, t)))
            }
        }
        c.append(pts[pts.count - 1])
        let n = c.count
        var left: [CGPoint] = [], right: [CGPoint] = []
        for i in 0..<n {
            let u = CGFloat(i) / CGFloat(n - 1)
            let ends: CGFloat = min(1, min(u, 1 - u) / 0.12)
            let hand: CGFloat = 1 + 0.17 * sin(u * 9 + seed * 2.1) + 0.08 * sin(u * 23 + seed)
            let hw: CGFloat = w / 2 * (taper + (1 - taper) * ends) * hand
            let a = c[max(0, i - 1)], b = c[min(n - 1, i + 1)]
            let dx = b.x - a.x, dy = b.y - a.y
            let len = max(1e-4, (dx * dx + dy * dy).squareRoot())
            let nx = -dy / len * hw, ny = dx / len * hw
            left.append(CGPoint(x: c[i].x + nx, y: c[i].y + ny))
            right.append(CGPoint(x: c[i].x - nx, y: c[i].y - ny))
        }
        return left + right.reversed()
    }

    private static func spline(_ a: CGFloat, _ b: CGFloat, _ d: CGFloat, _ e: CGFloat, _ t: CGFloat) -> CGFloat {
        let t2 = t * t, t3 = t2 * t
        let c1: CGFloat = (d - a) * t
        let c2: CGFloat = (2 * a - 5 * b + 4 * d - e) * t2
        let c3: CGFloat = (3 * b - a - 3 * d + e) * t3
        return 0.5 * (2 * b + c1 + c2 + c3)
    }

    /// نصف قطر الدائرة، وبداية الخط تحت مركزها.
    static let R: CGFloat = 13
    static let lineTop: CGFloat = 19

    static func ring(_ sd: CGFloat) -> [[CGPoint]] {
        let st: CGFloat = -2.2 + sin(sd) * 0.25
        let pts = (0...18).map { i -> CGPoint in
            let u = CGFloat(i) / 18, a = st + u * 7
            let k: CGFloat = 1.15 - 0.27 * u + 0.035 * sin(a * 2 + sd) + 0.02 * sin(a * 3 + sd * 1.7)
            return CGPoint(x: cos(a) * R * k * 1.04, y: sin(a) * R * k * 0.97)
        }
        return [outline(pts, w: 2.2, seed: sd, taper: 0.35)]
    }

    static func triangle(_ sd: CGFloat) -> [[CGPoint]] {
        let r = R * 0.82, cx: CGFloat = 0.4, s = sin(sd) * 0.05
        let a = CGPoint(x: cx - r * 0.36, y: -r * 0.56), b = CGPoint(x: cx + r * (0.62 + s), y: r * 0.02), c = CGPoint(x: cx - r * 0.4, y: r * 0.56)
        let top = [CGPoint(x: a.x + 0.3, y: a.y - 0.6), CGPoint(x: (a.x + b.x) / 2 + 0.3, y: (a.y + b.y) / 2 - 0.5), b]
        let low = [b, CGPoint(x: (c.x + b.x) / 2 - 0.2, y: (c.y + b.y) / 2 + 0.6), c]
        let back = [CGPoint(x: c.x + 0.2, y: c.y + 0.7), CGPoint(x: cx - r * 0.45, y: 0), CGPoint(x: a.x - 0.3, y: a.y - 0.8)]
        return [outline(top, w: 2.3, seed: sd, taper: 0.8), outline(low, w: 2.3, seed: sd + 1, taper: 0.8), outline(back, w: 2.3, seed: sd + 2, taper: 0.8)]
    }

    static func bars(_ sd: CGFloat) -> [[CGPoint]] {
        [CGFloat(-1), 1].map { k in
            let pts = [CGPoint(x: k * R * 0.28 + 0.4, y: -R * 0.5), CGPoint(x: k * R * 0.27 - 0.5 * k, y: 0), CGPoint(x: k * R * 0.3 - 0.3, y: R * 0.52)]
            return outline(pts, w: 2.8, seed: sd + k, taper: 0.8)
        }
    }

    static func hatch(_ sd: CGFloat) -> [[CGPoint]] {
        (0..<5).map { i in
            let o = -8 + CGFloat(i) * 4.2
            let h = max(0, (R - 1.5) * (R - 1.5) - o * o).squareRoot()
            let pts = [CGPoint(x: o - h * 0.62, y: h * 0.75), CGPoint(x: o + 0.3, y: 0.4), CGPoint(x: o + h * 0.62, y: -h * 0.75)]
            return outline(pts, w: 2.2, seed: sd + CGFloat(i), taper: 0.7)
        }
    }

    /// الخط الجانبي من تحت الدائرة بطول len، متموج قليلًا.
    static func line(_ len: CGFloat, w: CGFloat, _ sd: CGFloat) -> [[CGPoint]] {
        let n = max(3, Int((len / 16).rounded()))
        let pts = (0...n).map { CGPoint(x: sin(CGFloat($0) * 1.9 + sd) * 1.3, y: len * CGFloat($0) / CGFloat(n)) }
        return [outline(pts, w: w, seed: sd, taper: 0.45)]
    }

    /// حجم العلامة: ثابت تقريبًا على الشاشة، ويتبع عرض الصفحة عند التصغير والتكبير بحدود.
    static func unit(_ pageW: CGFloat) -> CGFloat { min(1.5, max(0.72, pageW / 800)) }

    /// مواضع مراكز الدوائر: داخل الصفحة، ولا تتراكب دائرتان.
    static func centers(_ list: [AudioPara], w: CGFloat, h: CGFloat, u: CGFloat) -> [CGPoint] {
        let edge = (R * 1.2 + 2) * u
        var out: [CGPoint] = []
        for p in list {
            let want = p.side < 0 ? p.box.minX * w - 24 * u : p.box.maxX * w + 24 * u
            let x = min(max(want, edge), max(edge, w - edge))
            var y = p.box.minY * w + 14 * u
            for o in out.filter({ abs($0.x - x) < 2 * edge }).sorted(by: { $0.y < $1.y }) where abs(o.y - y) < 2 * edge { y = o.y + 2 * edge }
            out.append(CGPoint(x: x, y: min(max(y, edge), max(edge, h - edge))))
        }
        return out
    }
}
