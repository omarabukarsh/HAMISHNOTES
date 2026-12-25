import UIKit

/// قلم الرصاص (PencilInk.kt في أندرويد): خط بحبيبات ورق ناعمة، والضغط يغيّر الغمق والعرض معًا.
///
/// يُرسم الخط أولًا «شدةً» (رمادي على أسود، والأقوى يغلب فلا تتراكم المقاطع المتداخلة)، ثم تُضرب الشدة في
/// حبيبات الورق، ثم تصير شفافيةً بلون القلم: الخفيف يترك فراغات كثيرة والقوي يملأ معظمها. الحبيبات مثبّتة على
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
    /// درجات الضغط: مقاطع الدرجة نفسها مسار واحد.
    private static let levels: CGFloat = 10
    private static let tile = 512
    /// حافة ناعمة في الثلث الخارجي: نسبة العرض ونسبة الشدة لكل طبقة.
    private static let soft: [(CGFloat, CGFloat)] = [(1, 0.3), (0.84, 0.65), (0.68, 1)]
    private static let thin: [(CGFloat, CGFloat)] = [(1, 0.5), (0.7, 1)]

    static func widthOf(_ p: CGFloat) -> CGFloat { 0.62 + 0.5 * p }
    static func strengthOf(_ p: CGFloat) -> CGFloat { min(1, max(0, 0.23 + 0.75 * p)) }

    /// مقطع بدرجة ضغط واحدة.
    private struct Run { var path: CGMutablePath; var level: CGFloat; var dash: LineStyle = .solid }

    /// يرسم خطًا بقلم الرصاص. وحدة السياق نقطة الصفحة. forced: دقة الرسم حين لا دقة للسياق نفسه (PDF).
    static func draw(_ s: InkStroke, in c: CGContext, extra: [InkPt] = [], forced: CGFloat? = nil) {
        let pts = extra.isEmpty ? s.pts : s.pts + extra
        guard !pts.isEmpty, s.width > 0 else { return }
        let m = c.ctm
        let scale = forced ?? min(12, sqrt(abs(m.a * m.d - m.b * m.c)))
        guard scale.isFinite, scale > 0.02 else { return }
        let sharp = s.shape
        let flatRun: Run? = sharp || s.style != .solid
            ? Run(path: (sharp ? InkRender.polyPath(pts, closed: s.isClosed && extra.isEmpty) : InkRender.smoothPath(pts)).mutableCopy() ?? CGMutablePath(), level: flat, dash: s.style)
            : nil
        let pad = s.width * (sharp ? 3 : 0.6) + 2 / scale
        var probe = InkStroke(pts: pts)
        probe.width = 0
        let full = probe.pointBounds.insetBy(dx: -pad, dy: -pad)
        let box = full.intersection(c.boundingBoxOfClipPath)
        guard !box.isNull, box.width > 0, box.height > 0 else { return }
        // شبكة البكسلات منطبقة على بكسلات السياق، فلا تظهر حدود بين المربعات
        let upright = forced == nil && m.b == 0 && m.c == 0
        let fx = upright ? (m.tx - m.tx.rounded(.down)) * (m.a < 0 ? -1 : 1) : 0
        let fy = upright ? (m.ty - m.ty.rounded(.down)) * (m.d < 0 ? -1 : 1) : 0
        let x0 = Int((box.minX * scale + fx).rounded(.down)), x1 = Int((box.maxX * scale + fx).rounded(.up))
        let y0 = Int((box.minY * scale + fy).rounded(.down)), y1 = Int((box.maxY * scale + fy).rounded(.up))
        guard x1 > x0, y1 > y0, x1 - x0 < 60000, y1 - y0 < 60000 else { return }
        // PDF: صورة واحدة لكل خط
        let step = forced != nil && (x1 - x0) * (y1 - y0) < 16_000_000 ? max(x1 - x0, y1 - y0) : tile
        var ty = y0
        while ty < y1 {
            let h = min(step, y1 - ty)
            var tx = x0
            while tx < x1 {
                let w = min(step, x1 - tx)
                let page = CGRect(x: (CGFloat(tx) - fx) / scale, y: (CGFloat(ty) - fy) / scale, width: CGFloat(w) / scale, height: CGFloat(h) / scale)
                let runs = flatRun.map { [$0] } ?? self.runs(pts, near: page.insetBy(dx: -pad, dy: -pad))
                if !runs.isEmpty, let mask = mask(runs, page: page, w: w, h: h, scale: scale, width: s.width, sharp: sharp) {
                    c.saveGState()
                    c.clip(to: page, mask: mask)
                    c.setFillColor(InkRender.cg(s.color))
                    c.fill(page)
                    c.restoreGState()
                }
                tx += w
            }
            ty += h
        }
    }

    /// مقاطع الخط القريبة من المستطيل (المنحنيات نفسها في InkRender.smoothPath).
    private static func runs(_ pts: [InkPt], near r: CGRect) -> [Run] {
        let n = pts.count
        func level(_ p: CGFloat) -> CGFloat { (min(1, max(0, p)) * levels).rounded() / levels }
        if n == 1 {
            let p = CGMutablePath()
            p.move(to: pts[0].cg)
            p.addLine(to: CGPoint(x: pts[0].x + 0.01, y: pts[0].y))
            return [Run(path: p, level: level(pts[0].p))]
        }
        var out: [Run] = []
        var last = -1
        for k in 1..<n {
            let a = pts[k - 1], q = pts[k], b = pts[min(k + 1, n - 1)]
            let l = min(a.x, q.x, b.x), t = min(a.y, q.y, b.y)
            let seg = CGRect(x: l, y: t, width: max(a.x, q.x, b.x) - l, height: max(a.y, q.y, b.y) - t)
            if seg.maxX < r.minX || seg.minX > r.maxX || seg.maxY < r.minY || seg.minY > r.maxY { continue }
            let lv = level(q.p)
            if out.isEmpty || last != k - 1 || out[out.count - 1].level != lv {
                let p = CGMutablePath()
                p.move(to: k == 1 ? a.cg : CGPoint(x: (a.x + q.x) / 2, y: (a.y + q.y) / 2))
                out.append(Run(path: p, level: lv))
            }
            let p = out[out.count - 1].path
            if k < n - 1 { p.addQuadCurve(to: CGPoint(x: (q.x + b.x) / 2, y: (q.y + b.y) / 2), control: q.cg) } else { p.addLine(to: q.cg) }
            last = k
        }
        return out
    }

    private static let gray = CGColorSpaceCreateDeviceGray()

    /// قناع الشفافية لمستطيل من الصفحة: الشدة × الحبيبات.
    private static func mask(_ runs: [Run], page: CGRect, w: Int, h: Int, scale: CGFloat, width: CGFloat, sharp: Bool) -> CGImage? {
        guard let g = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: 0, space: gray,
                                bitmapInfo: CGImageAlphaInfo.none.rawValue), let data = g.data else { return nil }
        memset(data, 0, g.bytesPerRow * h)
        g.setBlendMode(.lighten)
        g.scaleBy(x: scale, y: scale)
        g.translateBy(x: -page.minX, y: -page.minY)
        g.setLineCap(.round)
        g.setLineJoin(sharp ? .miter : .round)
        g.setMiterLimit(10)
        for r in runs {
            let px = max(width * scale * widthOf(r.level), 1)
            for (we, st) in px < 8 ? thin : soft {
                let v = strengthOf(r.level) * st
                guard let col = CGColor(colorSpace: gray, components: [v, 1]) else { continue }
                g.setStrokeColor(col)
                g.setLineWidth(px * we / scale)
                g.setLineDash(phase: 0, lengths: InkRender.dash(r.dash, width: px / scale))
                g.addPath(r.path)
                g.strokePath()
            }
        }
        apply(data.assumingMemoryBound(to: UInt8.self), row: g.bytesPerRow, w: w, h: h, page: page, scale: scale)
        return g.makeImage()
    }

    /// يضرب الشدة في الحبيبات ويحوّلها إلى شفافية. صفوف الذاكرة من أعلى السياق، وy الصفحة من أسفله.
    private static func apply(_ f: UnsafeMutablePointer<UInt8>, row: Int, w: Int, h: Int, page: CGRect, scale: CGFloat) {
        let k = scale * texel
        let lv = k >= 1 ? 0 : min(maps.count - 1, max(0, Int(log2(1 / k))))
        let n = grain >> lv
        // بكسل ← حبة في هذا الحجم من النسيج
        let toTexel = 1 / (k * CGFloat(1 << lv))
        func axis(_ start: CGFloat, _ count: Int) -> ([Int32], [Int32], [Int32]) {
            var i0 = [Int32](repeating: 0, count: count), i1 = i0, fr = i0
            for i in 0..<count {
                let t = (start * scale + CGFloat(i) + 0.5) * toTexel - 0.5
                let fl = t.rounded(.down)
                let a = ((Int(fl) % n) + n) % n
                i0[i] = Int32(a); i1[i] = Int32((a + 1) % n); fr[i] = Int32((t - fl) * 256)
            }
            return (i0, i1, fr)
        }
        let (xa, xb, xf) = axis(page.minX, w), (ya, yb, yf) = axis(page.minY, h)
        maps[lv].withUnsafeBufferPointer { m in lut.withUnsafeBufferPointer { lut in
            xa.withUnsafeBufferPointer { xa in xb.withUnsafeBufferPointer { xb in xf.withUnsafeBufferPointer { xf in
                for y in 0..<h {
                    let line = f + (h - 1 - y) * row
                    let r0 = Int(ya[y]) * n, r1 = Int(yb[y]) * n, fy = Int(yf[y])
                    for x in 0..<w {
                        let v = Int(line[x])
                        if v == 0 { continue }
                        let a = Int(xa[x]), b = Int(xb[x]), fx = Int(xf[x])
                        let top = Int(m[r0 + a]) * (256 - fx) + Int(m[r0 + b]) * fx
                        let bot = Int(m[r1 + a]) * (256 - fx) + Int(m[r1 + b]) * fx
                        let g = (top * (256 - fy) + bot * fy) >> 16
                        line[x] = lut[v * g / 255]
                    }
                }
            } } }
        } }
    }

    private static let lut: [UInt8] = (0...255).map { UInt8(min(255, max(0, (gain * Float($0) / 255 - cut) * 255)).rounded()) }

    // ---------- حبيبات الورق ----------

    /// النسيج بأحجام متناصفة: المصغّر متوسط الأكبر، فلا يتلألأ في الصور المصغّرة.
    private static let maps: [[UInt8]] = {
        var n = grain
        var g = grainValues(n)
        var out: [[UInt8]] = []
        while n >= 32 {
            out.append(g.map { UInt8(min(255, max(0, (1 - depth * $0) * 255)).rounded()) })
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
