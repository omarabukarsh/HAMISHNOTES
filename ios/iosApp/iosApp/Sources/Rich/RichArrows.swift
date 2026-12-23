import Foundation

/// طرفا سهم بالبكسل، وهل عند كل طرف رأس.
struct ArrowSeg {
    var x1: CGFloat, y1: CGFloat, x2: CGFloat, y2: CGFloat
    var head1: Bool, head2: Bool
}

/// شكل مغلق مرسوم: حدّه ومستطيله.
struct Outline {
    var line: [(x: Int, y: Int)]
    var box: Bx
}

/// كشف الأسهم المرسومة (مستقيمة أو منحنية): تُمسح الكلمات والمربعات حولها، ثم يُتتبَّع كل خط باقٍ
/// من طرف إلى طرف، والطرف الأكثر سماكة هو الرأس. ما فيه شك يُترك دون ربط.
enum RichArrows {
    /// المربعات (وأي شكل مغلق محدّب) المحيطة بنص.
    static func boxes(_ ink: Pix, _ lines: [Bx], _ h: CGFloat) -> [Outline] {
        // الثقوب: فراغ محاط بحبر (الفراغ يتصل بأربع جهات)
        let w = ink.w, hh = ink.h
        var seen = [Bool](repeating: false, count: w * hh)
        var out: [Outline] = []
        var todo: [Int] = []
        for i in 0..<(w * hh) where !seen[i] && ink.p[i] == 0 {
            var x0 = i % w, x1 = x0, y0 = i / w, y1 = y0
            var open = false
            seen[i] = true
            todo.append(i)
            while let q = todo.popLast() {
                let x = q % w, y = q / w
                x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y)
                if x == 0 || y == 0 || x == w - 1 || y == hh - 1 { open = true }
                func add(_ j: Int) { if !seen[j] && ink.p[j] == 0 { seen[j] = true; todo.append(j) } }
                if x > 0 { add(q - 1) }
                if x < w - 1 { add(q + 1) }
                if y > 0 { add(q - w) }
                if y < hh - 1 { add(q + w) }
            }
            if open { continue }
            // حد الثقب يمر على الحبر حوله
            let bw = CGFloat(x1 - x0 + 3), bh = CGFloat(y1 - y0 + 3)
            if bh < 1.1 * h || bw < 1.5 * h || bw > CGFloat(w) * 0.9 || bh > CGFloat(hh) * 0.85 { continue }
            let box = Bx(CGFloat(x0 - 1), CGFloat(y0 - 1), CGFloat(x1 + 2), CGFloat(y1 + 2))
            if !lines.contains(where: { box.has($0.cx, $0.cy) }) { continue }
            let line = ink.trace(i % w - 1, i / w, hole: true)
            let area = Geo.area(Geo.hull(line))
            if area <= 0 || Geo.area(line) / area < 0.85 { continue }
            out.append(Outline(line: line, box: box))
        }
        return out.reversed()
    }

    private static func cleared(_ ink: Pix, _ words: [Bx], _ boxes: [Outline], _ h: CGFloat) -> Pix {
        let m = ink.copy()
        for w in words { m.fill(w, 0) }
        let thick = max(5, Int(h * 0.3))
        for b in boxes { m.erase(b.line, thick: thick) }
        return m
    }

    /// words: مستطيلات الكلمات (تُمسح)، skip: مناطق لا أسهم فيها (جداول ومعادلات).
    static func find(_ ink: Pix, _ words: [Bx], _ boxes: [Outline], _ skip: [Bx], _ h: CGFloat) -> [ArrowSeg] {
        let m = cleared(ink, words + skip, boxes, h)
        let lab = m.parts()
        var out: [ArrowSeg] = []
        for i in lab.ids {
            let q = lab.all[i]
            let w = CGFloat(q.w), hh = CGFloat(q.h), area = CGFloat(q.area)
            if max(w, hh) < 0.7 * h || area < 0.02 * h * h { continue }
            // صورة أو تظليل: مساحة ممتلئة كبيرة ليست خطًا
            if area > 0.5 * w * hh && min(w, hh) > 0.6 * h { continue }
            if w > CGFloat(ink.w) * 0.95 && hh < h * 0.3 { continue }
            let shape = Shape(lab, i)
            guard let l = shape.arrows(h) else { continue }
            let x = CGFloat(q.x), y = CGFloat(q.y)
            out += l.map { a in ArrowSeg(x1: a.x1 + x, y1: a.y1 + y, x2: a.x2 + x, y2: a.y2 + y, head1: a.head1, head2: a.head2) }
        }
        return out
    }

    /// مجموعات المربعات التي تصل بينها خطوط مرسومة (مخطط شجري بلا رؤوس أسهم مثلًا): فهارس boxes.
    static func joined(_ ink: Pix, _ words: [Bx], _ boxes: [Outline], _ h: CGFloat) -> [[Int]] {
        if boxes.count < 3 { return [] }
        let lab = cleared(ink, words, boxes, h).parts()
        var groups: [Set<Int>] = []
        for i in lab.ids {
            let q = lab.all[i]
            let b = Bx(q)
            let small = min(b.w, b.h)
            if max(b.w, b.h) < 0.4 * h || CGFloat(q.area) > 0.5 * b.w * b.h && small > 0.6 * h { continue }
            // الخط نفسه يلامس المربع، لا مستطيله المحيط وحده
            func touches(_ k: Int) -> Bool {
                let g = boxes[k].box.grow(0.45 * h)
                let x0 = Int(max(b.l, g.l)), y0 = Int(max(b.t, g.t)), x1 = Int(min(b.r, g.r)), y1 = Int(min(b.b, g.b))
                if x1 <= x0 || y1 <= y0 { return false }
                for y in y0..<y1 { for x in x0..<x1 where lab.p[y * lab.w + x] == Int32(i) { return true } }
                return false
            }
            var touch = Set(boxes.indices.filter(touches))
            if touch.count < 2 { continue }
            for g in groups where !g.isDisjoint(with: touch) { touch.formUnion(g) }
            groups.removeAll { !$0.isDisjoint(with: touch) }
            groups.append(touch)
        }
        return groups.map { $0.sorted() }
    }

    /// أسهم رأسية ملاصقة لكلمة أو مارة فوقها (↑PH)، فتُمسح مع السطر في find: خط أطول من أي حرف في السطر،
    /// وعند أحد طرفيه وحده ضلعان متماثلان. تُضاف إلى known ويُحذف منها ما كان جزءًا منها.
    static func upright(_ ink: Pix, _ known: [ArrowSeg], _ lines: [Bx], _ skip: [Bx], _ h: CGFloat) -> [ArrowSeg] {
        let lab = ink.open(1, Int(1.3 * h)).parts()
        var out = known
        for i in lab.ids {
            let q = lab.all[i]
            let l = q.x, t = q.y, w = q.w, hh = q.h
            let W = CGFloat(w), H = CGFloat(hh), T = CGFloat(t), L = CGFloat(l)
            let x = L + (W - 1) / 2
            if W > 0.45 * h || H > 3 * h || hh < 3 * w || skip.contains(where: { $0.has(x, T + H / 2) }) { continue }
            // حرف في عنوان كبير: الخط كله داخل سطره
            func inLine(_ b: Bx) -> Bool { x > b.l - 0.2 * h && x < b.r + 0.2 * h && T > b.t - 0.3 * b.h && T + H < b.b + 0.3 * b.h }
            if lines.contains(where: inLine) { continue }
            // فراغ بين حروف فاتحة على خلفية داكنة: حوله حبر من كل جهة
            func beside(_ q: CGFloat) -> Bool {
                var n = 0
                for y in t..<(t + hh) where ink.on(Int(q), y) { n += 1 }
                return CGFloat(n) > 0.5 * H
            }
            if [0.15, 0.25, 0.4].contains(where: { (k: CGFloat) in beside(L - k * h) || beside(L + W + k * h) }) { continue }
            let up = arms(ink, q, h, top: true), down = arms(ink, q, h, top: false)
            if max(up.v, down.v) < 0.9 || min(up.v, down.v) > 0.8 { continue }
            func same(_ a: ArrowSeg) -> Bool {
                let cx = (a.x1 + a.x2) / 2, cy = (a.y1 + a.y2) / 2
                return abs(cx - x) < 0.6 * h && cy > T - 0.3 * h && cy < T + H + 0.3 * h && abs(a.x1 - a.x2) < h
            }
            // ضلع رأس سهم مائل كبير، لا سهم وحده
            let bar = Bx(L, T, L + W, T + H)
            func arm(_ a: ArrowSeg) -> Bool {
                abs(a.y1 - a.y2) > 0.4 * abs(a.x1 - a.x2) && min(bar.dist(a.x1, a.y1), bar.dist(a.x2, a.y2)) < 0.6 * h
            }
            if out.contains(where: { !same($0) && arm($0) }) { continue }
            if out.contains(where: { same($0) && abs($0.y1 - $0.y2) > 0.8 * H }) { continue }
            out.removeAll(where: same)
            let y1 = T + CGFloat(up.v > down.v ? up.at : 0), y2 = T + H - 1 - CGFloat(down.v > up.v ? down.at : 0)
            out.append(ArrowSeg(x1: x, y1: y1, x2: x, y2: y2, head1: up.v > down.v, head2: down.v > up.v))
        }
        return out
    }

    /// أفضل تطابق مع ضلعين يخرجان من الطرف: نسبة ما عليهما حبر في الأضعف منهما.
    private static func arms(_ ink: Pix, _ q: Part, _ h: CGFloat, top: Bool) -> (v: CGFloat, at: Int) {
        let l = q.x, t = q.y, hh = q.h
        // محور الخط وسماكته من جهة الذيل: عند الرأس قد يلتصق به حرف
        let ys = top ? (t + hh * 3 / 4)..<(t + hh) : t..<(t + hh / 4)
        var mids: [CGFloat] = [], wides: [Int] = []
        for y in ys {
            let xs = (l..<(l + q.w)).filter { ink.on($0, y) }
            guard let a = xs.first, let b = xs.last else { continue }
            mids.append(CGFloat(a + b) / 2)
            wides.append(b - a + 1)
        }
        if mids.isEmpty { return (0, 0) }
        let x = mids.sorted()[mids.count / 2], w = CGFloat(wides.sorted()[wides.count / 2])
        var best: CGFloat = 0
        var at = 0
        // الطرف قد يمر فوق حرف في السطر المجاور فيبدو الخط أطول من السهم
        let far = CGFloat(hh) > 1.7 * h ? Int(0.4 * CGFloat(hh)) : 3
        let slopes: [CGFloat] = [0.4, 0.55, 0.7, 0.85, 1]
        for tip in -3...max(-3, far) { for slope in slopes {
            let y0 = top ? t + tip : t + hh - 1 - tip
            // الضلع يبرز عن الخط بخُمس ارتفاع السطر على الأقل
            let reach = (w / 2 + 0.18 * h) / slope
            if reach > 0.6 * CGFloat(hh) { continue }
            let m = Int(reach)
            if m < 1 { continue }
            var a = 0, b = 0
            for d in 1...m {
                let y = top ? y0 + d : y0 - d
                let s = slope * CGFloat(d)
                if ink.on(Int(x - s), y) { a += 1 }
                if ink.on(Int(x + s + 0.5), y) { b += 1 }
            }
            let v = CGFloat(min(a, b)) / CGFloat(m)
            if v <= best { continue }
            // خط أفقي يعبر الطرف (تفرّع مخطط أو حرف T) يمتد أبعد من الضلعين في الجهتين
            let out = slope * CGFloat(m) + 0.15 * h
            var e = 0, f = 0
            for d in 0...(m / 2) {
                let y = top ? y0 + d : y0 - d
                if !ink.on(Int(x - out), y) { e += 1 }
                if !ink.on(Int(x + out), y) { f += 1 }
            }
            if CGFloat(max(e, f)) < 0.6 * CGFloat(m / 2 + 1) { continue }
            best = v
            at = max(0, tip)
        } }
        return (best, at)
    }

    /// شكل واحد مقتطع من الصفحة.
    private struct Shape {
        let w: Int, h: Int, area: Int
        let px: [Bool]
        /// نقاطه وحدها.
        let ink: [Int]

        init(_ lab: Labels, _ id: Int) {
            let q = lab.all[id]
            w = q.w
            h = q.h
            area = q.area
            var a = [Bool](repeating: false, count: q.w * q.h)
            var list: [Int] = []
            for y in 0..<q.h {
                let row = lab.p + (q.y + y) * lab.w + q.x
                for x in 0..<q.w where row[x] == Int32(id) { a[y * q.w + x] = true; list.append(y * q.w + x) }
            }
            px = a
            ink = list
        }

        private func at(_ i: Int) -> CGPoint { CGPoint(x: i % w, y: i / w) }
        private func gap(_ p: Int, _ q: Int) -> CGFloat { hypot(CGFloat(p % w - q % w), CGFloat(p / w - q / w)) }

        /// مسافة 5 للجار المباشر و7 للقطري (تقريب للمسافة الحقيقية ×5).
        private func geodesic(_ start: Int) -> [Int] {
            var d = [Int](repeating: Int.max, count: px.count)
            var buckets = [[Int]](repeating: [], count: 8)
            d[start] = 0
            buckets[0].append(start)
            var cur = 0, empty = 0
            while empty < 8 {
                let k = cur & 7
                if buckets[k].isEmpty { empty += 1; cur += 1; continue }
                empty = 0
                let list = buckets[k]
                buckets[k] = []
                for p in list where d[p] == cur {
                    let x = p % w, y = p / w
                    for dy in -1...1 { for dx in -1...1 where dx != 0 || dy != 0 {
                        let nx = x + dx, ny = y + dy
                        if nx < 0 || ny < 0 || nx >= w || ny >= h { continue }
                        let q = ny * w + nx
                        if !px[q] { continue }
                        let nd = cur + (dx == 0 || dy == 0 ? 5 : 7)
                        if nd < d[q] { d[q] = nd; buckets[nd & 7].append(q) }
                    } }
                }
            }
            return d
        }

        /// ما يصل إليه الفراغ من حافة الشكل، وعدد نقاطه.
        private func outside() -> (out: [Bool], n: Int) {
            var out = [Bool](repeating: false, count: px.count)
            var todo: [Int] = []
            var n = 0
            func add(_ i: Int) { if !out[i] && !px[i] { out[i] = true; todo.append(i); n += 1 } }
            for x in 0..<w { add(x); add((h - 1) * w + x) }
            for y in 0..<h { add(y * w); add(y * w + w - 1) }
            while let i = todo.popLast() {
                let x = i % w
                if x > 0 { add(i - 1) }
                if x < w - 1 { add(i + 1) }
                if i >= w { add(i - w) }
                if i < w * (h - 1) { add(i + w) }
            }
            return (out, n)
        }

        /// سهم مستقيم برأس ممتلئ، أو مفرّغ بإطار (يُملأ داخله أولًا): عرض ثابت من الذيل، ثم رأس أعرض ينتهي بطرف مدبب.
        private func solid(_ th: Double) -> ArrowSeg? {
            let (out, empty) = outside()
            let full = Double(px.count - empty)
            // أكبر من أطول سهم بأعرض رأس (شبكة جدول مثلًا): لا داعي لفحصه نقطة نقطة
            if full > 1.6 * th * (hypot(Double(w), Double(h)) + 2) { return nil }
            let pts = px.indices.filter { !out[$0] }
            var mx = 0.0, my = 0.0
            for i in pts { mx += Double(i % w); my += Double(i / w) }
            mx /= full
            my /= full
            var xx = 0.0, yy = 0.0, xy = 0.0
            for i in pts {
                let dx = Double(i % w) - mx, dy = Double(i / w) - my
                xx += dx * dx; yy += dy * dy; xy += dx * dy
            }
            let ang = 0.5 * atan2(2 * xy, xx - yy)
            let ux = cos(ang), uy = sin(ang)
            let along: [Double] = pts.map { i in (Double(i % w) - mx) * ux + (Double(i / w) - my) * uy }
            let lo = along.min() ?? 0
            let n = Int((along.max() ?? 0) - lo) + 1
            if Double(n) < max(0.7 * th, 12) { return nil }
            var a = [Double](repeating: .infinity, count: n), b = [Double](repeating: -.infinity, count: n)
            for (k, i) in pts.enumerated() {
                let s = min(n - 1, max(0, Int(along[k] - lo)))
                let c = (Double(i / w) - my) * ux - (Double(i % w) - mx) * uy
                a[s] = min(a[s], c)
                b[s] = max(b[s], c)
            }
            let wide: [Double] = (0..<n).map { a[$0] > b[$0] ? 0 : b[$0] - a[$0] + 1 }
            if full < 0.85 * wide.reduce(0, +) { return nil }
            var top = 0
            for i in 1..<n where wide[i] > wide[top] { top = i }
            let wm = wide[top]
            let atEnd = top > n / 2
            func v(_ k: Int) -> Double { atEnd ? wide[k] : wide[n - 1 - k] }
            let last = Int(Double(n) * 0.45)
            if last - 2 < 3 { return nil }
            let shaft = (2..<last).map(v)
            let w0 = shaft.sorted()[shaft.count / 2]
            let head = Double(atEnd ? top : n - 1 - top)
            if w0 > 0.75 * th || wm < 1.7 * w0 || wm > 1.6 * th || Double(n) < 1.7 * wm { return nil }
            if shaft.contains(where: { $0 > 1.35 * w0 || $0 < 0.6 * w0 }) { return nil }
            if head < Double(n) * 0.55 || head > Double(n - 1) - 0.2 * wm || v(n - 2) > 0.6 * wm { return nil }
            if abs((a[top] + b[top]) / 2) > 0.2 * wm { return nil }
            func spot(_ s: Double) -> CGPoint { CGPoint(x: mx + s * ux, y: my + s * uy) }
            let p = spot(lo), q = spot(lo + Double(n) - 1)
            return ArrowSeg(x1: p.x, y1: p.y, x2: q.x, y2: q.y, head1: !atEnd, head2: atEnd)
        }

        /// دائرة أو إطار مغلق: ما يحيط به فراغ كبير ليس سهمًا، وكل نقطة فيه يمر بها الخط من جهتين فتبدو رأسًا.
        private func ring() -> Bool {
            let holes = px.count - ink.count - outside().n
            return CGFloat(holes) > 0.4 * CGFloat(w * h)
        }

        func arrows(_ th: CGFloat) -> [ArrowSeg]? {
            guard let first = ink.first else { return nil }
            if let s = solid(Double(th)) { return [s] }
            func far(_ d: [Int]) -> Int {
                var best = first
                for i in ink where d[i] != Int.max && d[i] > d[best] { best = i }
                return best
            }
            let a = far(geodesic(first))
            let da = geodesic(a)
            let b = far(da)
            let db = geodesic(b)
            let len = CGFloat(da[b]) / 5
            if len < 0.8 * th { return nil }
            // سماكة الخط = ضعف المساحة ÷ المحيط (تصلح للخط المستقيم والمنحني والمتقاطع)
            var edge = 0
            for i in ink {
                let x = i % w, y = i / w
                if x == 0 || y == 0 || x == w - 1 || y == h - 1 || !px[i - 1] || !px[i + 1] || !px[i - w] || !px[i + w] { edge += 1 }
            }
            let sw = max(2, 2 * CGFloat(area) / CGFloat(max(1, edge)))
            if sw > 0.45 * th || len < 6 * sw { return nil }

            // أطراف الشكل: أبعد نقاط محليًا عن a أو b
            let rad = min(max(4.5 * sw, 0.4 * th), 0.45 * len)
            var tips = [a, b]
            for d in [da, db] {
                let order = ink.sorted { d[$0] != d[$1] ? d[$0] > d[$1] : $0 < $1 }
                let rr = max(2, Int(rad * 0.6))
                for p in order {
                    if tips.contains(where: { gap(p, $0) < 1.6 * rad }) { continue }
                    if peak(p, d, rr) { tips.append(p) }
                    if tips.count > 6 { return nil }
                }
            }
            let line = rad * sw
            let ms = tips.map { CGFloat(near($0, rad).count) / line }
            // خط مرقّم أو متقطع يُهمل هنا
            func head(_ i: Int) -> Bool { ms[i] >= 1.45 }
            func seg(_ i: Int, _ j: Int, _ hi: Bool, _ hj: Bool) -> ArrowSeg {
                let p = at(tips[i]), q = at(tips[j])
                return ArrowSeg(x1: p.x, y1: p.y, x2: q.x, y2: q.y, head1: hi, head2: hj)
            }
            // أيهما الرأس حين يتقارب الطرفان: الأوضح فقط
            func decide(_ i: Int, _ j: Int) -> ArrowSeg? {
                let hi = head(i), hj = head(j)
                if !hi && !hj { return nil }
                if hi && hj && max(ms[i], ms[j]) > 1.6 * min(ms[i], ms[j]) { return seg(i, j, ms[i] > ms[j], ms[j] > ms[i]) }
                return seg(i, j, hi, hj)
            }
            if tips.count == 2 { return ring() ? nil : decide(0, 1).map { [$0] } }

            // أكثر من طرفين: خطوط متقاطعة. يُقبل كل زوج يصل بينهما خط مستقيم من الحبر
            func straight(_ i: Int, _ j: Int) -> Bool { isStraight(tips[i], tips[j], th, max(3, Int(sw * 1.6))) }
            var pairs: [(Int, Int)] = []
            var count = [Int](repeating: 0, count: tips.count)
            for i in tips.indices { for j in tips.indices where j > i && straight(i, j) {
                pairs.append((i, j))
                count[i] += 1
                count[j] += 1
            } }
            if tips.count % 2 == 0 && count.allSatisfy({ $0 == 1 }) { return pairs.compactMap { decide($0.0, $0.1) } }
            // ذيل واحد يتفرع إلى رأسين أو أكثر
            let tails = tips.indices.filter { !head($0) || blunt(tips[$0], Double(rad)) }
            if tails.count == 1 { return tips.indices.filter { $0 != tails[0] }.compactMap { decide(tails[0], $0) } }
            // خط يصب في وسط سهم: يبقى السهم المستقيم نفسه
            let heads = tips.indices.filter { !tails.contains($0) }
            if heads.count == 1 {
                let t = tails.filter { straight($0, heads[0]) }
                if t.count == 1 { return [seg(t[0], heads[0], false, true)] }
            }
            return nil
        }

        private func peak(_ p: Int, _ d: [Int], _ rr: Int) -> Bool {
            let x = p % w, y = p / w
            for yy in max(0, y - rr)...min(h - 1, y + rr) { for xx in max(0, x - rr)...min(w - 1, x + rr) {
                let q = yy * w + xx
                if px[q] && d[q] > d[p] { return false }
            } }
            return true
        }

        /// نقاط الحبر حول طرف، منسوبة إليه.
        private func near(_ p: Int, _ rad: CGFloat) -> [(x: Int, y: Int)] {
            let x = p % w, y = p / w, r = Int(rad)
            var out: [(x: Int, y: Int)] = []
            for yy in max(0, y - r)...min(h - 1, y + r) { for xx in max(0, x - r)...min(w - 1, x + r) where px[yy * w + xx] {
                if hypot(CGFloat(xx - x), CGFloat(yy - y)) <= rad { out.append((xx - x, yy - y)) }
            } }
            return out
        }

        private func isStraight(_ p: Int, _ q: Int, _ th: CGFloat, _ s: Int) -> Bool {
            let x1 = p % w, y1 = p / w, x2 = q % w, y2 = q / w
            let n = max(abs(x2 - x1), abs(y2 - y1))
            if CGFloat(n) < th { return false }
            var ok = 0
            for k in 0...n {
                let x = x1 + (x2 - x1) * k / n, y = y1 + (y2 - y1) * k / n
                var hit = false
                for yy in max(0, y - s)...min(h - 1, y + s) where !hit { for xx in max(0, x - s)...min(w - 1, x + s) where px[yy * w + xx] { hit = true; break } }
                if hit { ok += 1 }
            }
            return CGFloat(ok) >= 0.93 * CGFloat(n + 1)
        }

        /// طرف خط سميك له كتلة رأس لكنه مقطوع لا مدبب.
        private func blunt(_ p: Int, _ rad: Double) -> Bool {
            let pts = near(p, CGFloat(rad)).map { (x: Double($0.x), y: Double($0.y)) }
            let n = Double(pts.count)
            var mx = 0.0, my = 0.0
            for q in pts { mx += q.x / n; my += q.y / n }
            var xx = 0.0, yy = 0.0, xy = 0.0
            for q in pts {
                xx += (q.x - mx) * (q.x - mx)
                yy += (q.y - my) * (q.y - my)
                xy += (q.x - mx) * (q.y - my)
            }
            let ang = 0.5 * atan2(2 * xy, xx - yy)
            // المحور من الطرف إلى الداخل
            let sign: Double = mx * cos(ang) + my * sin(ang) < 0 ? -1 : 1
            let ux = sign * cos(ang), uy = sign * sin(ang)
            let ps = pts.map { (s: $0.x * ux + $0.y * uy, c: $0.y * ux - $0.x * uy) }
            let lo = ps.map { $0.s }.min() ?? 0
            func span(_ from: Double, _ to: Double) -> Double {
                let v = ps.filter { $0.s - lo >= from && $0.s - lo <= to }.map { $0.c }
                guard let a = v.min(), let b = v.max() else { return 0 }
                return b - a + 1
            }
            return span(0, 0.2 * rad) > 0.8 * span(0.2 * rad, rad)
        }
    }
}
