import Foundation

// عمليات الصورة التي تحتاجها القراءة المحسّنة، بسويفت وحده (نفس نتائج OpenCV المستعمل في نسخة أندرويد).

/// مستطيل ببكسلات صحيحة.
struct PxRect: Equatable {
    var x: Int, y: Int, w: Int, h: Int
    var area: Int { w * h }
}

/// صورة ثمانية بت: قناة واحدة (رمادي أو حبر 0/255) أو ثلاث (أزرق، أخضر، أحمر).
final class Pix {
    let w: Int, h: Int, c: Int
    let p: UnsafeMutablePointer<UInt8>

    init(_ w: Int, _ h: Int, _ c: Int = 1, fill: UInt8 = 0) {
        self.w = w
        self.h = h
        self.c = c
        p = UnsafeMutablePointer<UInt8>.allocate(capacity: max(1, w * h * c))
        p.initialize(repeating: fill, count: max(1, w * h * c))
    }

    deinit { p.deallocate() }

    var bounds: PxRect { PxRect(x: 0, y: 0, w: w, h: h) }

    func copy() -> Pix {
        let o = Pix(w, h, c)
        o.p.update(from: p, count: w * h * c)
        return o
    }

    @inline(__always) func on(_ x: Int, _ y: Int) -> Bool { x >= 0 && y >= 0 && x < w && y < h && p[y * w + x] != 0 }

    func gray() -> Pix {
        if c == 1 { return copy() }
        let o = Pix(w, h)
        for i in 0..<(w * h) {
            let b = Int(p[i * 3]), g = Int(p[i * 3 + 1]), r = Int(p[i * 3 + 2])
            o.p[i] = UInt8((b * 3735 + g * 19235 + r * 9798 + 16384) >> 15)
        }
        return o
    }

    // ---------- الملء والقناع ----------

    /// يملأ مستطيلًا، وطرفاه داخلان فيه.
    func fill(_ b: Bx, _ v: UInt8) {
        let x0 = max(0, Int(b.l)), y0 = max(0, Int(b.t))
        let x1 = min(w - 1, Int(b.r)), y1 = min(h - 1, Int(b.b))
        guard x1 >= x0, y1 >= y0, b.r >= 0, b.b >= 0 else { return }
        for y in y0...y1 { (p + (y * w + x0) * c).update(repeating: v, count: (x1 - x0 + 1) * c) }
    }

    /// يضع القيمة حيث القناع ليس صفرًا.
    func set(_ v: UInt8, where m: Pix) {
        for i in 0..<(w * h) where m.p[i] != 0 { for k in 0..<c { p[i * c + k] = v } }
    }

    func or(_ m: Pix) { for i in 0..<(w * h) { p[i] |= m.p[i] } }

    func count(_ r: PxRect) -> Int {
        var n = 0
        for y in r.y..<(r.y + r.h) {
            let row = p + y * w
            for x in r.x..<(r.x + r.w) where row[x] != 0 { n += 1 }
        }
        return n
    }

    /// مجموع كل صف في المستطيل.
    func rowSums(_ r: PxRect) -> [Int] {
        (r.y..<(r.y + r.h)).map { y in
            var s = 0
            let row = p + y * w
            for x in r.x..<(r.x + r.w) { s += Int(row[x]) }
            return s
        }
    }

    /// مجموع كل عمود في المستطيل.
    func colSums(_ r: PxRect) -> [Int] {
        var out = [Int](repeating: 0, count: r.w)
        out.withUnsafeMutableBufferPointer { o in
            for y in r.y..<(r.y + r.h) {
                let row = p + y * w + r.x
                for x in 0..<r.w { o[x] += Int(row[x]) }
            }
        }
        return out
    }

    // ---------- التنعيم والعتبة ----------

    /// متوسط مربع حول كل نقطة. mirror: ما خارج الحافة انعكاس لما داخلها، وإلا تكرار للحافة.
    func boxMean(_ k: Int, mirror: Bool) -> Pix {
        let a = k / 2
        let o = Pix(w, h)
        func at(_ i: Int, _ n: Int) -> Int {
            if i >= 0 && i < n { return i }
            if !mirror || n == 1 { return i < 0 ? 0 : n - 1 }
            var j = i
            while j < 0 || j >= n { j = j < 0 ? -j : 2 * (n - 1) - j }
            return j
        }
        var sum = [Int32](repeating: 0, count: w)
        let xs = (-a - 1...w + a).map { at($0, w) }
        let area = k * k
        sum.withUnsafeMutableBufferPointer { s in
            for i in -a...a {
                let row = p + at(i, h) * w
                for x in 0..<w { s[x] += Int32(row[x]) }
            }
            xs.withUnsafeBufferPointer { xi in
                for y in 0..<h {
                    if y > 0 {
                        let add = p + at(y + a, h) * w, sub = p + at(y - a - 1, h) * w
                        for x in 0..<w { s[x] += Int32(add[x]) - Int32(sub[x]) }
                    }
                    var t = 0
                    for i in 0..<k { t += Int(s[xi[i + 1]]) }
                    let out = o.p + y * w
                    out[0] = UInt8((t + area / 2) / area)
                    var x = 1
                    while x < w {
                        t += Int(s[xi[x + 2 * a + 1]]) - Int(s[xi[x]])
                        out[x] = UInt8((t + area / 2) / area)
                        x += 1
                    }
                }
            }
        }
        return o
    }

    /// حبر الصفحة أبيض على أسود: ما هو أغمق مما حوله.
    func ink(_ contrast: Int = 18) -> Pix {
        let m = boxMean(51, mirror: false)
        for i in 0..<(w * h) { m.p[i] = Int(p[i]) - Int(m.p[i]) <= -contrast ? 255 : 0 }
        return m
    }

    // ---------- التوسيع والتآكل (أبيض وأسود) ----------

    /// نافذة أفقية: كلها حبر (grow = false) أو فيها حبر (grow = true).
    private func slideRow(_ k: Int, grow: Bool) -> Pix {
        if k <= 1 { return copy() }
        let a = k / 2
        let o = Pix(w, h)
        for y in 0..<h {
            let row = p + y * w, out = o.p + y * w
            var n = 0
            func hit(_ x: Int) -> Int { (row[x] != 0) == grow ? 1 : 0 }
            for x in 0..<min(w, max(0, k - 1 - a)) { n += hit(x) }
            for x in 0..<w {
                let i = x - a + k - 1, j = x - a - 1
                if i < w && i >= 0 { n += hit(i) }
                if j >= 0 { n -= hit(j) }
                out[x] = (n > 0) == grow ? 255 : 0
            }
        }
        return o
    }

    private func slideCol(_ k: Int, grow: Bool) -> Pix {
        if k <= 1 { return copy() }
        let a = k / 2
        let o = Pix(w, h)
        var cnt = [Int32](repeating: 0, count: w)
        cnt.withUnsafeMutableBufferPointer { n in
            func add(_ y: Int, _ v: Int32) {
                let row = p + y * w
                if grow { for x in 0..<w where row[x] != 0 { n[x] += v } } else { for x in 0..<w where row[x] == 0 { n[x] += v } }
            }
            for y in 0..<min(h, max(0, k - 1 - a)) { add(y, 1) }
            for y in 0..<h {
                let i = y - a + k - 1, j = y - a - 1
                if i < h && i >= 0 { add(i, 1) }
                if j >= 0 { add(j, -1) }
                let out = o.p + y * w
                for x in 0..<w { out[x] = (n[x] > 0) == grow ? 255 : 0 }
            }
        }
        return o
    }

    func dilate(_ kw: Int, _ kh: Int) -> Pix { slideRow(kw, grow: true).slideCol(kh, grow: true) }
    func erode(_ kw: Int, _ kh: Int) -> Pix { slideRow(kw, grow: false).slideCol(kh, grow: false) }

    /// يُبقي ما يتسع لخط بهذا الطول وحده.
    func open(_ kw: Int, _ kh: Int) -> Pix { erode(kw, kh).dilate(kw, kh) }

    // ---------- الأشكال المتصلة ----------

    func parts(_ r0: PxRect? = nil) -> Labels {
        let r = r0 ?? bounds
        let out = Labels(r.w, r.h)
        // مقاطع كل صف، وتُجمع بما يلامسها في الصف السابق (ثماني جهات)
        var from: [Int32] = [], to: [Int32] = [], row: [Int32] = [], root: [Int32] = []
        func find(_ i: Int32) -> Int32 {
            var a = i
            while root[Int(a)] != a { root[Int(a)] = root[Int(root[Int(a)])]; a = root[Int(a)] }
            return a
        }
        var prev = 0..<0
        for y in 0..<r.h {
            let line = p + (r.y + y) * w + r.x
            let first = from.count
            var x = 0
            var q = prev.lowerBound
            while x < r.w {
                if line[x] == 0 { x += 1; continue }
                let s = x
                while x < r.w && line[x] != 0 { x += 1 }
                let id = Int32(from.count)
                from.append(Int32(s))
                to.append(Int32(x - 1))
                row.append(Int32(y))
                root.append(id)
                while q < prev.upperBound && Int(to[q]) < s - 1 { q += 1 }
                var k = q
                while k < prev.upperBound && Int(from[k]) <= x {
                    let a = find(id), b = find(Int32(k))
                    if a != b { root[Int(max(a, b))] = min(a, b) }
                    k += 1
                }
            }
            prev = first..<from.count
        }
        var name = [Int32](repeating: 0, count: from.count)
        for i in from.indices {
            let a = Int(find(Int32(i)))
            if name[a] == 0 {
                name[a] = Int32(out.all.count)
                out.all.append(Part(x: Int(from[i]), y: Int(row[i]), r: Int(to[i]), b: Int(row[i])))
            }
            let id = name[a]
            let s = Int(from[i]), e = Int(to[i]), y = Int(row[i])
            out.all[Int(id)].add(s, e, y)
            (out.p + y * r.w + s).update(repeating: id, count: e - s + 1)
        }
        return out
    }

    // ---------- تغيير الحجم والتدوير ----------

    enum Fit { case linear, area, cubic }

    /// أوزان كل نقطة ناتجة من نقاط المصدر على محور واحد.
    private static func taps(_ n: Int, _ m: Int, _ f: Fit) -> (k: Int, at: [Int], w: [Float]) {
        let scale = Double(n) / Double(m)
        var mode = f
        if mode == .area && scale < 1 { mode = .linear }
        let k = mode == .cubic ? 4 : mode == .linear ? 2 : Int(scale.rounded(.up)) + 1
        var at = [Int](repeating: 0, count: k * m)
        var ws = [Float](repeating: 0, count: k * m)
        for d in 0..<m {
            if mode == .area {
                let a = Double(d) * scale, b = min(Double(n), a + scale)
                var i = 0
                var s = Int(a)
                while s < n && Double(s) < b - 1e-9 && i < k {
                    at[d * k + i] = s
                    ws[d * k + i] = Float((min(b, Double(s + 1)) - max(a, Double(s))) / (b - a))
                    i += 1
                    s += 1
                }
                continue
            }
            let x = (Double(d) + 0.5) * scale - 0.5
            let s = Int(x.rounded(.down))
            let t = Float(x - Double(s))
            let list: [Float]
            if mode == .linear { list = [1 - t, t] } else {
                let c: Float = -0.75
                let u = t + 1, v = 1 - t
                let w0: Float = ((c * u - 5 * c) * u + 8 * c) * u - 4 * c
                let w1: Float = ((c + 2) * t - (c + 3)) * t * t + 1
                let w2: Float = ((c + 2) * v - (c + 3)) * v * v + 1
                list = [w0, w1, w2, 1 - w0 - w1 - w2]
            }
            let first = mode == .linear ? s : s - 1
            for i in 0..<k {
                at[d * k + i] = min(n - 1, max(0, first + i))
                ws[d * k + i] = list[i]
            }
        }
        return (k, at, ws)
    }

    func resized(_ dw: Int, _ dh: Int, _ f: Fit = .linear, from r0: PxRect? = nil) -> Pix {
        let r = r0 ?? bounds
        let o = Pix(dw, dh, c)
        let tx = Pix.taps(r.w, dw, f), ty = Pix.taps(r.h, dh, f)
        let line = dw * c
        // الصفوف بعد التحجيم الأفقي، تُحسب عند الحاجة وتُحفظ بضعة منها
        let keep = ty.k + 1
        var cache = [Float](repeating: 0, count: keep * line)
        var held = [Int](repeating: -1, count: keep)
        cache.withUnsafeMutableBufferPointer { cb in
            tx.at.withUnsafeBufferPointer { xa in tx.w.withUnsafeBufferPointer { xw in
                func row(_ s: Int) -> UnsafeMutablePointer<Float> {
                    let slot = s % keep
                    let q = cb.baseAddress! + slot * line
                    if held[slot] == s { return q }
                    held[slot] = s
                    let src = p + ((r.y + s) * w + r.x) * c
                    for d in 0..<dw {
                        for ch in 0..<c {
                            var v: Float = 0
                            for i in 0..<tx.k { v += Float(src[xa[d * tx.k + i] * c + ch]) * xw[d * tx.k + i] }
                            q[d * c + ch] = v
                        }
                    }
                    return q
                }
                var acc = [Float](repeating: 0, count: line)
                acc.withUnsafeMutableBufferPointer { ac in
                    for d in 0..<dh {
                        for x in 0..<line { ac[x] = 0 }
                        for i in 0..<ty.k {
                            let wt = ty.w[d * ty.k + i]
                            if wt == 0 { continue }
                            let q = row(ty.at[d * ty.k + i])
                            for x in 0..<line { ac[x] += q[x] * wt }
                        }
                        let out = o.p + d * line
                        for x in 0..<line { out[x] = UInt8(max(0, min(255, ac[x] + 0.5))) }
                    }
                }
            } }
        }
        return o
    }

    /// يدير الصفحة حول مركزها؛ الموجب عكس عقارب الساعة، وما يظهر من خارجها أبيض.
    func rotated(_ deg: CGFloat) -> Pix {
        let o = Pix(w, h, c, fill: 255)
        let a = Double(deg) * .pi / 180
        let co = cos(a), si = sin(a)
        let cx = Double(w) / 2, cy = Double(h) / 2
        for y in 0..<h {
            let dy = Double(y) - cy
            for x in 0..<w {
                let dx = Double(x) - cx
                let sx = co * dx - si * dy + cx, sy = si * dx + co * dy + cy
                let x0 = Int(sx.rounded(.down)), y0 = Int(sy.rounded(.down))
                if x0 < -1 || y0 < -1 || x0 >= w || y0 >= h { continue }
                let fx = Float(sx - Double(x0)), fy = Float(sy - Double(y0))
                for k in 0..<c {
                    func v(_ xx: Int, _ yy: Int) -> Float { xx < 0 || yy < 0 || xx >= w || yy >= h ? 255 : Float(p[(yy * w + xx) * c + k]) }
                    let top = v(x0, y0) * (1 - fx) + v(x0 + 1, y0) * fx
                    let low = v(x0, y0 + 1) * (1 - fx) + v(x0 + 1, y0 + 1) * fx
                    o.p[(y * w + x) * c + k] = UInt8(max(0, min(255, top * (1 - fy) + low * fy + 0.5)))
                }
            }
        }
        return o
    }

    /// أكبر قيمة في قرص حول كل نقطة (لصورة صغيرة).
    func brightest(_ k: Int) -> Pix {
        let a = k / 2
        let o = Pix(w, h)
        var span: [Int] = []
        for i in 0..<k {
            let dy = i - a
            let q = Double(a * a - dy * dy).squareRoot() * Double(a) / Double(max(1, a))
            span.append(Int(q.rounded()))
        }
        for y in 0..<h { for x in 0..<w {
            var m: UInt8 = 0
            for i in 0..<k {
                let yy = y + i - a
                if yy < 0 || yy >= h { continue }
                let row = p + yy * w
                var xx = max(0, x - span[i])
                let end = min(w - 1, x + span[i])
                while xx <= end { m = max(m, row[xx]); xx += 1 }
            }
            o.p[y * w + x] = m
        } }
        return o
    }

    /// تنعيم غاوسي.
    func smooth(_ k: Int) -> Pix {
        let s = 0.3 * (Double(k - 1) * 0.5 - 1) + 0.8
        let a = k / 2
        var g = (0..<k).map { i in exp(-Double((i - a) * (i - a)) / (2 * s * s)) }
        let sum = g.reduce(0, +)
        g = g.map { $0 / sum }
        func at(_ i: Int, _ n: Int) -> Int {
            var j = i
            while n > 1 && (j < 0 || j >= n) { j = j < 0 ? -j : 2 * (n - 1) - j }
            return n > 1 ? j : 0
        }
        var t = [Double](repeating: 0, count: w * h)
        for y in 0..<h { for x in 0..<w {
            var v = 0.0
            for i in 0..<k { v += g[i] * Double(p[y * w + at(x + i - a, w)]) }
            t[y * w + x] = v
        } }
        let o = Pix(w, h)
        for y in 0..<h { for x in 0..<w {
            var v = 0.0
            for i in 0..<k { v += g[i] * t[at(y + i - a, h) * w + x] }
            o.p[y * w + x] = UInt8(max(0, min(255, v + 0.5)))
        } }
        return o
    }

    // ---------- حدود الأشكال ----------

    /// يتتبع حد شكل من نقطة عليه: الخارجي يبدأ وعلى يساره فراغ، وحد الثقب يبدأ وعلى يمينه فراغ.
    func trace(_ x0: Int, _ y0: Int, hole: Bool) -> [(x: Int, y: Int)] {
        // ثماني جهات باتجاه عقارب الساعة (والصف للأسفل)
        let dx = [1, 1, 0, -1, -1, -1, 0, 1], dy = [0, 1, 1, 1, 0, -1, -1, -1]
        var d = hole ? 0 : 4
        var first = -1
        for i in 1...8 {
            let k = (d + i) & 7
            if on(x0 + dx[k], y0 + dy[k]) { first = k; break }
        }
        if first < 0 { return [(x0, y0)] }
        let x1 = x0 + dx[first], y1 = y0 + dy[first]
        var out: [(x: Int, y: Int)] = []
        var x = x0, y = y0
        d = first
        while out.count < 4 * (w + h) * 8 {
            out.append((x, y))
            var k = d
            for i in 1...8 {
                k = (d - i + 16) & 7
                if on(x + dx[k], y + dy[k]) { break }
            }
            let nx = x + dx[k], ny = y + dy[k]
            if nx == x0 && ny == y0 && x == x1 && y == y1 { break }
            d = (k + 4) & 7
            x = nx
            y = ny
        }
        return out
    }

    /// يمحو خطًا بهذه السماكة على طول حد.
    func erase(_ line: [(x: Int, y: Int)], thick: Int) {
        let r = Double(thick) / 2
        let n = Int(r)
        let span = (-n...n).map { Int((r * r - Double($0 * $0)).squareRoot()) }
        for q in line {
            for i in -n...n {
                let y = q.y + i
                if y < 0 || y >= h { continue }
                let a = max(0, q.x - span[i + n]), b = min(w - 1, q.x + span[i + n])
                if b >= a { (p + y * w + a).update(repeating: 0, count: b - a + 1) }
            }
        }
    }
}

/// شكل متصل: حدوده ومساحته.
struct Part {
    var x: Int, y: Int, r: Int, b: Int
    var area = 0
    var sumY = 0
    var w: Int { r - x + 1 }
    var h: Int { b - y + 1 }
    var cy: CGFloat { CGFloat(sumY) / CGFloat(max(1, area)) }
    var rect: PxRect { PxRect(x: x, y: y, w: w, h: h) }

    mutating func add(_ s: Int, _ e: Int, _ row: Int) {
        x = min(x, s)
        r = max(r, e)
        y = min(y, row)
        b = max(b, row)
        area += e - s + 1
        sumY += row * (e - s + 1)
    }
}

/// رقم الشكل لكل نقطة. الشكل 0 هو الخلفية.
final class Labels {
    let w: Int, h: Int
    let p: UnsafeMutablePointer<Int32>
    var all: [Part] = [Part(x: 0, y: 0, r: 0, b: 0)]

    init(_ w: Int, _ h: Int) {
        self.w = w
        self.h = h
        p = UnsafeMutablePointer<Int32>.allocate(capacity: max(1, w * h))
        p.initialize(repeating: 0, count: max(1, w * h))
    }

    deinit { p.deallocate() }

    var ids: Range<Int> { 1..<max(1, all.count) }
}

enum Geo {
    static func area(_ q: [(x: Int, y: Int)]) -> Double {
        var s = 0
        for i in q.indices {
            let a = q[i], b = q[(i + 1) % q.count]
            s += a.x * b.y - b.x * a.y
        }
        return abs(Double(s)) / 2
    }

    static func hull(_ pts: [(x: Int, y: Int)]) -> [(x: Int, y: Int)] {
        let s = pts.sorted { $0.x != $1.x ? $0.x < $1.x : $0.y < $1.y }
        if s.count < 3 { return s }
        func half(_ l: [(x: Int, y: Int)]) -> [(x: Int, y: Int)] {
            var o: [(x: Int, y: Int)] = []
            for q in l {
                while o.count >= 2 {
                    let a = o[o.count - 2], b = o[o.count - 1]
                    let cross = (b.x - a.x) * (q.y - a.y) - (b.y - a.y) * (q.x - a.x)
                    if cross > 0 { break }
                    o.removeLast()
                }
                o.append(q)
            }
            o.removeLast()
            return o
        }
        return half(s) + half(s.reversed())
    }

    /// أصغر مستطيل مائل حول النقاط: طولاه وميله بالدرجات بين -45 و45.
    static func tilted(_ pts: [(x: Int, y: Int)]) -> (a: Double, b: Double, deg: Double) {
        let h = hull(pts)
        if h.count < 3 {
            guard let a = h.first, let b = h.last else { return (0, 0, 0) }
            let deg = atan2(Double(b.y - a.y), Double(b.x - a.x)) * 180 / .pi
            return (hypot(Double(b.x - a.x), Double(b.y - a.y)), 0, turn(deg))
        }
        var best = (a: 0.0, b: 0.0, deg: 0.0)
        var least = Double.infinity
        for i in h.indices {
            let q = h[i], n = h[(i + 1) % h.count]
            let len = hypot(Double(n.x - q.x), Double(n.y - q.y))
            if len == 0 { continue }
            let ux = Double(n.x - q.x) / len, uy = Double(n.y - q.y) / len
            var l0 = Double.infinity, l1 = -Double.infinity, c0 = Double.infinity, c1 = -Double.infinity
            for v in h {
                let s = Double(v.x) * ux + Double(v.y) * uy, t = Double(v.y) * ux - Double(v.x) * uy
                l0 = min(l0, s); l1 = max(l1, s); c0 = min(c0, t); c1 = max(c1, t)
            }
            let area = (l1 - l0) * (c1 - c0)
            if area < least {
                least = area
                best = (l1 - l0, c1 - c0, turn(atan2(uy, ux) * 180 / .pi))
            }
        }
        return best
    }

    private static func turn(_ d: Double) -> Double {
        var a = d
        while a <= -45 { a += 90 }
        while a > 45 { a -= 90 }
        return a
    }
}
