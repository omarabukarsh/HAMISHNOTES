import UIKit

/// قلم الرصاص (PencilInk.kt في أندرويد): خط بحبيبات ورق ناعمة، والضغط يغيّر الغمق والعرض معًا.
///
/// لكل بكسل «امتلاء»: داخل المرور الواحد يغلب الأقوى (فلا تغمق النقاط المتجاورة والمنعطفات)، وكل مرور جديد
/// على المكان نفسه — ذهابًا وإيابًا دون رفع القلم أو بخط آخر — يزيده حتى لا تبقى فراغات. ثم تُطبَّق حبيبات الورق
/// مرة واحدة فتصير شفافيةً بلون القلم: الخفيف يترك فراغات كثيرة والقوي يملأ معظمها. الحبيبات مثبّتة على
/// نقاط الصفحة، فلا تتحرك مع التمرير أو التكبير، وكل الخطوط في المكان نفسه تشترك فيها.
/// الرسم الحي والمحفوظ والتصدير والملصقات كلها من هنا، ولا يُحفظ شيء لكل خط.
enum PencilInk {
    /// ضغط ثابت لما لا ضغط له (إصبع، شكل).
    static let flat: CGFloat = 0.55
    /// بكسلات لكل نقطة صفحة في ملفات PDF (صفحة عرضها 600 نقطة ← 2400).
    static let exportScale: CGFloat = 4

    private static let grain = 512
    /// حبة النسيج بنقاط الصفحة (1 على 2400 من صفحة عرضها 600).
    private static let texel: CGFloat = 0.25
    private static let depth: Float = 0.78
    /// الشدة بعد الحبيبات ← شفافية: a = gain·v − cut.
    private static let gain: Float = 2.5
    private static let cut: Float = 0.33
    /// تراكم الرصاص: ما يضيفه كل مرور جديد، وأقصى امتلاء.
    private static let build: Float = 0.76
    private static let full: Float = 1.14
    private static let tile = 256
    /// حافة ناعمة في الثلث الخارجي: نسبة العرض ونسبة الشدة لكل طبقة.
    private static let soft: [(CGFloat, CGFloat)] = [(1, 0.3), (0.84, 0.65), (0.68, 1)]
    private static let thin: [(CGFloat, CGFloat)] = [(1, 0.5), (0.7, 1)]

    static func widthOf(_ p: CGFloat) -> CGFloat { 0.62 + 0.5 * p }
    static func strengthOf(_ p: CGFloat) -> CGFloat { min(1, max(0, 0.23 + 0.75 * p)) }

    /// الامتلاء بعد مرور جديد شدته f فوق مكان امتلاؤه s.
    static func pass(_ s: Float, _ f: Float) -> Float { s <= 0 ? f : min(full, s + build * f * (full - s)) }

    /// قطعة قصيرة من الخط (بالبكسل): بدايتها ونهايتها، ونصف عرضها، وشدتها، وطول الخط حتى نهايتها.
    private struct Piece { var ax: Float, ay: Float, bx: Float, by: Float, r: Float, v: Float, from: Float, s: Float }
    /// خط جاهز للرسم: قطع (قلم حر)، أو صورة شدة (متقطع أو شكل). gap: بعد هذا الطول يكون اللمس مرورًا ثانيًا.
    private struct Prepared { var pieces: [Piece] = []; var flat: Flat?; var gap: Float; var s: Float; var box: CGRect }
    private final class Flat {
        let ctx: CGContext, x: Int, y: Int, w: Int, h: Int, data: UnsafeMutablePointer<UInt8>
        init?(_ x: Int, _ y: Int, _ w: Int, _ h: Int) {
            guard w > 0, h > 0, let c = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: 0, space: PencilInk.gray,
                                                  bitmapInfo: CGImageAlphaInfo.none.rawValue), let d = c.data else { return nil }
            memset(d, 0, c.bytesPerRow * h)
            ctx = c; self.x = x; self.y = y; self.w = w; self.h = h; data = d.assumingMemoryBound(to: UInt8.self)
        }
    }

    private static let gray = CGColorSpaceCreateDeviceGray()

    /// يرسم خطوطًا بلون واحد: كل مرور على المكان نفسه (في الخط نفسه أو في خط آخر) يغمّقه ويملأ فراغات الورق.
    /// وحدة السياق نقطة الصفحة. forced: دقة الرسم حين لا دقة للسياق نفسه (PDF).
    static func draw(_ list: [InkStroke], in c: CGContext, forced: CGFloat? = nil) {
        guard let color = list.first?.color else { return }
        let m = c.ctm
        var scale = forced ?? min(12, sqrt(abs(m.a * m.d - m.b * m.c)))
        guard scale.isFinite, scale > 0.02 else { return }
        let bounds = list.map { $0.renderBounds.insetBy(dx: -$0.width - 1, dy: -$0.width - 1) }
        let clip = c.boundingBoxOfClipPath
        let box = bounds.reduce(CGRect.null) { $0.union($1) }.intersection(clip)
        guard !box.isNull, box.width > 0, box.height > 0 else { return }
        // سقف للذاكرة
        let area = box.width * box.height * scale * scale
        if area > 40_000_000 { scale *= sqrt(40_000_000 / area) }
        // شبكة البكسلات منطبقة على بكسلات السياق
        let upright = forced == nil && m.b == 0 && m.c == 0
        let fx = upright ? (m.tx - m.tx.rounded(.down)) * (m.a < 0 ? -1 : 1) : 0
        let fy = upright ? (m.ty - m.ty.rounded(.down)) * (m.d < 0 ? -1 : 1) : 0
        let x0 = Int((box.minX * scale + fx).rounded(.down)), x1 = Int((box.maxX * scale + fx).rounded(.up))
        let y0 = Int((box.minY * scale + fy).rounded(.down)), y1 = Int((box.maxY * scale + fy).rounded(.up))
        let w = x1 - x0, h = y1 - y0
        guard w > 0, h > 0 else { return }
        // من نقاط الصفحة إلى بكسلات الصورة (y إلى أسفل الصفحة)
        let ox = fx - CGFloat(x0), oy = fy - CGFloat(y0)
        var base: Float = 0
        var ready: [Prepared] = []
        for (s, b) in zip(list, bounds) where !b.isNull && b.intersects(box) {
            if let r = prepare(s, scale: scale, ox: ox, oy: oy, w: w, h: h, base: &base) { ready.append(r) }
        }
        guard !ready.isEmpty else { return }
        let bytes = UnsafeMutablePointer<UInt8>.allocate(capacity: w * h)
        bytes.initialize(repeating: 0, count: w * h)
        let tx = (w + tile - 1) / tile, ty = (h + tile - 1) / tile
        let gx = -Double(ox), gy = -Double(oy)
        let work = { (i: Int) in
            let l = i % tx * tile, t = i / tx * tile
            fill(bytes, w: w, h: h, l: l, t: t, r: min(w, l + tile), b: min(h, t + tile), ready, gx: gx, gy: gy, scale: scale)
        }
        // صفحة مليئة بالرصاص: المربعات تُحسب معًا على كل الأنوية
        if tx * ty > 1 { DispatchQueue.concurrentPerform(iterations: tx * ty, execute: work) } else { work(0) }
        guard let provider = CGDataProvider(dataInfo: nil, data: bytes, size: w * h, releaseData: { _, d, _ in d.deallocate() }),
              let mask = CGImage(width: w, height: h, bitsPerComponent: 8, bitsPerPixel: 8, bytesPerRow: w, space: gray,
                                 bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.none.rawValue), provider: provider, decode: nil, shouldInterpolate: false, intent: .defaultIntent)
        else { return }
        let page = CGRect(x: -ox / scale, y: -oy / scale, width: CGFloat(w) / scale, height: CGFloat(h) / scale)
        c.saveGState()
        c.clip(to: page, mask: mask)
        c.setFillColor(InkRender.cg(color))
        c.fill(page)
        c.restoreGState()
    }

    private static func prepare(_ s: InkStroke, scale: CGFloat, ox: CGFloat, oy: CGFloat, w: Int, h: Int, base: inout Float) -> Prepared? {
        guard let f = s.pts.first, s.width > 0 else { return nil }
        let px = s.width * scale
        let gap = Float(px * 1.2 + 1)
        base += gap + 1
        let b = s.renderBounds.insetBy(dx: -s.width - 1, dy: -s.width - 1)
        let box = CGRect(x: b.minX * scale + ox, y: b.minY * scale + oy, width: b.width * scale, height: b.height * scale)
        if s.shape || s.style != .solid {
            let r = box.intersection(CGRect(x: 0, y: 0, width: w, height: h)).integral
            guard !r.isNull, let fl = Flat(Int(r.minX), Int(r.minY), Int(r.width), Int(r.height)) else { return nil }
            let g = fl.ctx
            let full = max(px * widthOf(flat), 1)
            g.setBlendMode(.lighten)
            // صف الذاكرة الأول هو أعلى السياق: نقلب فيصير أعلى الصفحة أولًا
            g.translateBy(x: 0, y: CGFloat(fl.h))
            g.scaleBy(x: 1, y: -1)
            g.translateBy(x: ox - CGFloat(fl.x), y: oy - CGFloat(fl.y))
            g.scaleBy(x: scale, y: scale)
            g.setLineCap(.round)
            g.setLineJoin(s.shape ? .miter : .round)
            g.setMiterLimit(10)
            let path = s.shape ? InkRender.polyPath(s.pts, closed: s.isClosed) : InkRender.smoothPath(s.pts)
            for (we, st) in full < 8 ? thin : soft {
                guard let col = CGColor(colorSpace: gray, components: [strengthOf(flat) * st, 1]) else { continue }
                g.setStrokeColor(col)
                g.setLineWidth(full * we / scale)
                g.setLineDash(phase: 0, lengths: InkRender.dash(s.style, width: full / scale))
                g.addPath(path)
                g.strokePath()
            }
            return Prepared(flat: fl, gap: gap, s: base, box: box)
        }
        // المنحنيات نفسها في InkRender.smoothPath، مقطّعة قطعًا قصيرة متقاربة الطول
        var out: [Piece] = []
        out.reserveCapacity(s.pts.count)
        func at(_ p: CGPoint) -> (Float, Float) { (Float(p.x * scale + ox), Float(p.y * scale + oy)) }
        let step = Float(max(1, px * 0.12))
        var from = at(f.cg)
        func add(_ q: CGPoint, _ p: CGFloat, force: Bool) {
            let e = at(q), d = hypotf(e.0 - from.0, e.1 - from.1)
            if d < step && !force { return }
            let start = base
            base += d
            out.append(Piece(ax: from.0, ay: from.1, bx: e.0, by: e.1, r: Float(max(px * widthOf(p), 1) / 2), v: Float(strengthOf(p)), from: start, s: base))
            from = e
        }
        let n = s.pts.count
        if n == 1 { add(f.cg, f.p, force: true) }
        var a = f.cg
        for k in stride(from: 1, to: n, by: 1) {
            let q = s.pts[k]
            if k == n - 1 { add(q.cg, q.p, force: true); break }
            let e = CGPoint(x: (q.x + s.pts[k + 1].x) / 2, y: (q.y + s.pts[k + 1].y) / 2)
            let len = Float((hypot(q.x - a.x, q.y - a.y) + hypot(e.x - q.x, e.y - q.y)) * scale)
            let cnt = min(24, max(1, Int(len / step)))
            for i in 1...cnt {
                let t = CGFloat(i) / CGFloat(cnt), u = 1 - t
                let ka: CGFloat = u * u, kq: CGFloat = 2 * u * t, ke: CGFloat = t * t
                let nx: CGFloat = ka * a.x + kq * q.x + ke * e.x
                let ny: CGFloat = ka * a.y + kq * q.y + ke * e.y
                add(CGPoint(x: nx, y: ny), q.p, force: false)
            }
            a = e
        }
        return Prepared(pieces: out, gap: gap, s: base, box: box)
    }

    /// يحسب مربعًا واحدًا من القناع: امتلاء كل بكسل بعد كل المرورات، ثم الحبيبات مرة واحدة.
    private static func fill(_ bytes: UnsafeMutablePointer<UInt8>, w: Int, h: Int, l: Int, t: Int, r: Int, b: Int,
                             _ list: [Prepared], gx: Double, gy: Double, scale: CGFloat) {
        let tw = r - l, th = b - t, n = tw * th
        let area = CGRect(x: l, y: t, width: tw, height: th)
        let mine = list.filter { $0.box.intersects(area) }
        if mine.isEmpty { return }
        // done: امتلاء المرورات السابقة، now: أقوى ما في المرور الحالي، seen: طول الخط عند آخر لمسة
        let buf = UnsafeMutablePointer<Float>.allocate(capacity: n * 3)
        defer { buf.deallocate() }
        let done = buf, now = buf + n, seen = buf + n * 2
        buf.initialize(repeating: 0, count: n * 2)
        seen.initialize(repeating: -1e9, count: n)
        var any = false
        @inline(__always) func touch(_ i: Int, _ f: Float, _ from: Float, _ s: Float, _ gap: Float) {
            // من بداية القطعة: قطعتان طويلتان متتاليتان (خط سريع) ليستا مرورين
            if from - seen[i] > gap {
                if now[i] > 0 { done[i] = done[i] <= 0 ? now[i] : min(full, done[i] + build * now[i] * (full - done[i])) }
                now[i] = f
            } else if f > now[i] {
                now[i] = f
            }
            seen[i] = s
        }
        let fl = Float(l), ft = Float(t), fr = Float(r), fb = Float(b)
        for q in mine {
            if let g = q.flat {
                let row = g.ctx.bytesPerRow
                for y in max(t, g.y)..<max(max(t, g.y), min(b, g.y + g.h)) {
                    for x in max(l, g.x)..<max(max(l, g.x), min(r, g.x + g.w)) {
                        let v = g.data[(y - g.y) * row + x - g.x]
                        if v > 0 { touch((y - t) * tw + x - l, Float(v) / 255, q.s, q.s, 0); any = true }
                    }
                }
                continue
            }
            for p in q.pieces {
                let reach = p.r + 0.5
                if max(p.ax, p.bx) + reach < fl || min(p.ax, p.bx) - reach > fr || max(p.ay, p.by) + reach < ft || min(p.ay, p.by) - reach > fb { continue }
                let xa = max(l, Int((min(p.ax, p.bx) - reach).rounded(.down))), xb = min(r, Int((max(p.ax, p.bx) + reach).rounded(.up)))
                let ya = max(t, Int((min(p.ay, p.by) - reach).rounded(.down))), yb = min(b, Int((max(p.ay, p.by) + reach).rounded(.up)))
                if xa >= xb || ya >= yb { continue }
                any = true
                let dx = p.bx - p.ax, dy = p.by - p.ay, l2 = dx * dx + dy * dy
                let inv: Float = l2 > 0 ? 1 / l2 : 0
                // طبقات الحافة الناعمة (أنصاف العرض)
                let fine = p.r * 2 < 8
                let r1 = p.r, r2 = p.r * (fine ? 0.7 : 0.84), r3 = p.r * (fine ? 0.7 : 0.68)
                let v1 = p.v * (fine ? 0.5 : 0.3), v2 = p.v * (fine ? 1 : 0.65)
                let core = max(0, r3 - 0.5), core2 = core * core, out2 = reach * reach
                for y in ya..<yb {
                    let py = Float(y) + 0.5 - p.ay
                    let line = (y - t) * tw - l
                    for x in xa..<xb {
                        let px = Float(x) + 0.5 - p.ax
                        let k = min(1, max(0, (px * dx + py * dy) * inv))
                        let ex = px - k * dx, ey = py - k * dy, d2 = ex * ex + ey * ey
                        if d2 >= out2 { continue }
                        var f = p.v
                        if d2 > core2 {
                            let d = d2.squareRoot() - 0.5
                            let e1: Float = v1 * min(1, r1 - d)
                            let e2: Float = v2 * min(1, max(0, r2 - d))
                            let e3: Float = p.v * min(1, max(0, r3 - d))
                            f = max(e1, max(e2, e3))
                        }
                        if f > 0 { touch(line + x, f, p.from, p.s, q.gap) }
                    }
                }
            }
        }
        if !any { return }
        // الحبيبات
        let k = scale * texel
        let lv = k >= 1 ? 0 : min(maps.count - 1, max(0, Int(log2(1 / k))))
        let size = grain >> lv
        let per = 1 / (Double(k) * Double(1 << lv))
        func axis(_ from: Double, _ count: Int) -> [(Int, Int, Int)] {
            (0..<count).map { i in
                let v = (from + Double(i) + 0.5) * per - 0.5, fl = v.rounded(.down)
                let a = ((Int(fl) % size) + size) % size
                return (a, (a + 1) % size, Int((v - fl) * 256))
            }
        }
        let xs = axis(gx + Double(l), tw), ys = axis(gy + Double(t), th)
        maps[lv].withUnsafeBufferPointer { m in lut.withUnsafeBufferPointer { lut in xs.withUnsafeBufferPointer { xs in
            for y in 0..<th {
                let line = bytes + (h - 1 - (y + t)) * w + l
                let (ya, yb, yf) = ys[y]
                for x in 0..<tw {
                    let i = y * tw + x
                    let cur = now[i]
                    if cur <= 0 { continue }
                    let v = done[i] <= 0 ? cur : min(full, done[i] + build * cur * (full - done[i]))
                    let (a, b, f) = xs[x]
                    let m0 = Int(m[ya * size + a]), m1 = Int(m[ya * size + b])
                    let m2 = Int(m[yb * size + a]), m3 = Int(m[yb * size + b])
                    let top: Int = m0 * (256 - f) + m1 * f
                    let bot: Int = m2 * (256 - f) + m3 * f
                    let g: Int = (top * (256 - yf) + bot * yf) >> 16
                    line[x] = lut[Int(v * 255) * 256 + g]
                }
            }
        } } }
    }

    /// (الامتلاء، الحبيبة) ← شفافية. المرور الواحد كما هو، وفوق أقصى مرور واحد تمتلئ الفراغات نفسها حتى لا يبقى منها شيء.
    private static let lut: [UInt8] = {
        var out = [UInt8](repeating: 0, count: 292 * 256)
        for s in 0..<292 {
            let v: Float = Float(s) / 255
            let over: Float = min(1, max(0, (v - 0.98) / (full - 0.98)))
            let d: Float = depth * (1 - 0.75 * over)
            for g in 0..<256 {
                let paper: Float = 1 - d * Float(g) / 255
                let a: Float = (gain * v * paper - cut) * 255
                out[s * 256 + g] = UInt8(min(255, max(0, a)).rounded())
            }
        }
        return out
    }()

    // ---------- حبيبات الورق ----------

    /// النسيج بأحجام متناصفة: المصغّر متوسط الأكبر، فلا يتلألأ في الصور المصغّرة.
    private static let maps: [[UInt8]] = {
        var n = grain
        var g = grainValues(n)
        var out: [[UInt8]] = []
        while n >= 32 {
            out.append(g.map { UInt8(min(255, max(0, $0 * 255)).rounded()) })
            let h = n / 2
            var next = [Float](repeating: 0, count: h * h)
            for y in 0..<h { for x in 0..<h {
                let i = y * 2 * n + x * 2
                next[y * h + x] = (g[i] + g[i + 1] + g[i + n] + g[i + n + 1]) / 4
            } }
            g = next
            n = h
        }
        return out
    }()

    /// يُحضَّر النسيج في الخلفية قبل أول خط.
    static func warm() { DispatchQueue.global(qos: .utility).async { _ = maps.count } }

    /// ضجيج ناعم (حبة وحبتان) يتكرر بلا حد ظاهر، موزّع بالتساوي بين 0 و1، وثابت دائمًا (الأرقام نفسها في أندرويد).
    static func grainValues(_ n: Int) -> [Float] {
        var seed: UInt64 = (20481 ^ 0x5DEECE66D) & 0xFFFFFFFFFFFF
        func rnd() -> Float {
            seed = (seed &* 0x5DEECE66D &+ 0xB) & 0xFFFFFFFFFFFF
            return Float(seed >> 24) / 16_777_216
        }
        var fine = [Float](repeating: 0, count: n * n), base = fine
        for i in 0..<(n * n) { fine[i] = rnd() }
        for i in 0..<(n * n) { base[i] = rnd() }
        // القيمة والمكان في عدد واحد: ترتيب سريع
        var order = [UInt64](repeating: 0, count: n * n)
        for y in 0..<n { for x in 0..<n {
            let i = y * n + x, r = (y + 1) % n * n, xn = (x + 1) % n
            let v = fine[i] * 0.4 + (base[i] + base[y * n + xn] + base[r + x] + base[r + xn]) / 4 * 1.2
            order[i] = UInt64(v.bitPattern) << 32 | UInt64(i)
        } }
        order.sort()
        var out = [Float](repeating: 0, count: n * n)
        for (rank, o) in order.enumerated() { out[Int(o & 0xFFFFFFFF)] = Float(rank) / Float(n * n - 1) }
        return out
    }
}
