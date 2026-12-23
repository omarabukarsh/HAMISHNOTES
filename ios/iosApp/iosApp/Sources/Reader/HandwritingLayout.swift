import Foundation

// تقسيم خط اليد على الصفحة إلى أسطر وكلمات، وتحديد لغة كل كلمة من اتجاه كتابتها.
// منطق هندسي خالص (بلا محرك قراءة) ليُختبر وحده. الإحداثيات نسبية لعرض الصفحة.

/// خط قلم بنقاطه النسبية، ورقمه في قائمة الخطوط (الترتيب = ترتيب الكتابة).
struct HwInk: Equatable {
    let id: Int
    let pts: [CGPoint]
    let l: CGFloat, t: CGFloat, r: CGFloat, b: CGFloat
    /// متوسط ارتفاع النقاط: لا يسحبه ذيل حرف نازل مثل y بقدر ما يسحبه منتصف الحدود.
    let cy: CGFloat

    init(id: Int, pts: [CGPoint]) {
        self.id = id
        self.pts = pts
        var l = CGFloat.greatestFiniteMagnitude, t = l, r = -l, b = -l, sum: CGFloat = 0
        for p in pts { l = min(l, p.x); r = max(r, p.x); t = min(t, p.y); b = max(b, p.y); sum += p.y }
        self.l = l; self.t = t; self.r = r; self.b = b
        cy = sum / CGFloat(max(1, pts.count))
    }

    var h: CGFloat { b - t }
    /// الفراغ الأفقي بين حدود الخطين (صفر إن تداخلا).
    func gapX(_ o: HwInk) -> CGFloat { max(0, l - o.r, o.l - r) }
    func distance(_ o: HwInk) -> CGFloat { let x = gapX(o), y = max(0, t - o.b, o.t - b); return (x * x + y * y).squareRoot() }
}

private func middle(_ v: [CGFloat]) -> CGFloat { v.sorted()[v.count / 2] }
private func mean(_ v: [CGFloat]) -> CGFloat { v.reduce(0, +) / CGFloat(max(1, v.count)) }

/// تقسيم الخطوط إلى أسطر.
enum InkLines {
    private static func part(_ v: [CGFloat], _ p: CGFloat) -> CGFloat { v.sorted()[Int(CGFloat(v.count - 1) * p)] }

    /// ارتفاع الكتابة المعتاد في هذه الخطوط (الحروف لا النقاط).
    static func writingHeight(_ s: [HwInk]) -> CGFloat {
        let hs = s.map { $0.h }
        if hs.isEmpty { return 0.004 }
        let big = part(hs, 0.7)
        return max(0.002, part(hs.filter { $0 >= 0.3 * big }, 0.6))
    }

    /// شطب أو شخبطة: القلم يذهب ويعود مرات كثيرة في مكان واحد، وليس حروفًا.
    static func scratch(_ s: HwInk, _ height: CGFloat) -> Bool {
        if s.pts.count < 12 || s.h < 1.3 * height { return false }
        let need = 0.45 * s.h
        var turns = 0, dir: CGFloat = 0
        var from = s.pts[0].y
        for p in s.pts {
            let d = p.y - from
            if dir == 0 || d * dir > 0 {
                if abs(d) > need || dir != 0 {
                    if dir == 0 { dir = d > 0 ? 1 : -1 }
                    from = p.y
                }
            } else if abs(d) > need {
                turns += 1
                dir = -dir
                from = p.y
            }
        }
        return turns >= 6
    }

    /// الارتفاع المعتاد للحروف: وسيط الخطوط دون النقاط والتشكيل، فلا يضخّمه خط طويل أو شخبطة.
    private static func typicalHeight(_ heights: [CGFloat]) -> CGFloat {
        let hs = heights.sorted()
        let q = hs[hs.count * 3 / 4]
        let main = hs.filter { $0 >= q * 0.35 }
        return max(1e-4, main[main.count / 2])
    }

    /// يقسم الخطوط إلى أسطر (من الأعلى للأسفل، وخطوط كل سطر بترتيب كتابتها).
    /// كل سطر يُتتبَّع بمتوسط ارتفاع آخر حروفه لا بحدوده، فلا يكبر بسبب حرف نازل أو خط مائل حتى يبتلع
    /// السطر الذي تحته، ويبقى السطر المكتوب بميل سطرًا واحدًا.
    static func lines(_ strokes: [HwInk]) -> [[HwInk]] {
        group(strokes.filter { !$0.pts.isEmpty })
            .map { g in (mean(g.map { $0.cy }), g.sorted { $0.id < $1.id }) }
            .sorted { $0.0 < $1.0 }
            .map { $0.1 }
    }

    private static func group(_ marks: [HwInk]) -> [[HwInk]] {
        if marks.isEmpty { return [] }
        let typ = typicalHeight(marks.map { $0.h })
        let small = marks.filter { $0.h < typ * 0.35 }
        let big = marks.filter { $0.h > typ * 2.5 }
        let letters = marks.filter { $0.h >= typ * 0.35 && $0.h <= typ * 2.5 }
        // نقاط أو شرطات بلا أي حرف
        if letters.isEmpty { return track(marks, typ) }
        var lines = track(letters, typ)
        // خط أطول من الحروف (قوس، حرف كبير): من السطر الذي يتوسطه، وإلا فهو كتابة كبيرة أو شخبطة تُقسَّم وحدها
        var apart: [HwInk] = []
        for m in big {
            if m.h <= typ * 3.5, let k = nearestLine(m, lines, typ * 0.5, typ * 6) { lines[k].append(m) } else { apart.append(m) }
        }
        // النقاط والتشكيل والشرطات: إلى سطر أقرب حرف إليها، وإلا إلى السطر الذي تقع على امتداده
        var loose: [HwInk] = []
        let anchors = lines
        for m in small {
            var near = -1
            var best = CGFloat.greatestFiniteMagnitude
            for (k, line) in anchors.enumerated() {
                for a in line {
                    let d = m.distance(a)
                    if d < best { best = d; near = k }
                }
            }
            if near >= 0 && best <= typ * 1.5 { lines[near].append(m) }
            else if let k = nearestLine(m, lines, typ * 0.8, typ * 6) { lines[k].append(m) }
            else { loose.append(m) }
        }
        // كل نداء يستبعد خطوط الارتفاع المعتاد، فالعدد ينقص دائمًا
        return lines + group(apart) + group(loose)
    }

    private static func neighbours(_ line: [HwInk], _ m: HwInk) -> [HwInk] {
        Array(line.sorted { $0.gapX(m) < $1.gapX(m) }.prefix(3))
    }

    /// ارتفاع السطر عند موضع m: متوسط أقرب خطوطه أفقيًا.
    private static func levelAt(_ line: [HwInk], _ m: HwInk) -> CGFloat { mean(neighbours(line, m).map { $0.cy }) }

    /// كم يتقاطع الخط رأسيًا مع جاراته في السطر (نسبةً إلى الأقصر منهما).
    private static func shared(_ line: [HwInk], _ m: HwInk) -> CGFloat {
        let near = neighbours(line, m)
        let t = middle(near.map { $0.t }), b = middle(near.map { $0.b })
        let over = min(b, m.b) - max(t, m.t)
        return min(1, max(0, over / max(1e-6, min(b - t, m.h))))
    }

    private static func nearestLine(_ m: HwInk, _ lines: [[HwInk]], _ maxDy: CGFloat, _ maxDx: CGFloat) -> Int? {
        var best: Int? = nil
        var bestD = CGFloat.greatestFiniteMagnitude
        for (k, line) in lines.enumerated() where line.contains(where: { $0.gapX(m) <= maxDx }) {
            let d = abs(levelAt(line, m) - m.cy)
            if d <= maxDy && d < bestD { bestD = d; best = k }
        }
        return best
    }

    private static func track(_ letters: [HwInk], _ typ: CGFloat) -> [[HwInk]] {
        var lines: [[HwInk]] = []
        func level(_ line: [HwInk]) -> CGFloat { mean(line.suffix(4).map { $0.cy }) }
        for m in letters.sorted(by: { ($0.l, $0.id) < ($1.l, $1.id) }) {
            var best = -1
            var bestD = CGFloat.greatestFiniteMagnitude
            for (k, line) in lines.enumerated() {
                let d = abs(level(line) - m.cy)
                if d < bestD { bestD = d; best = k }
            }
            if best >= 0 && bestD <= typ * 0.8 { lines[best].append(m) } else { lines.append([m]) }
        }
        // سطر بدأ بحرف مرتفع أو منخفض فانقسم: جزآن على نفس الارتفاع عند موضع التقائهما سطر واحد
        while mergeOnce(&lines, typ) {}
        return lines
    }

    private static func mergeOnce(_ lines: inout [[HwInk]], _ typ: CGFloat) -> Bool {
        let order = lines.indices.sorted { (lines[$0].count, $0) < (lines[$1].count, $1) }
        for i in order {
            let a = lines[i]
            let mid = mean(a.map { $0.cy })
            for j in lines.indices where i != j && a.count <= lines[j].count {
                let b = lines[j]
                // سطر بعيد رأسيًا: لا حاجة لمقارنة حروفه
                let lo = b.map { $0.cy }.min()! - typ * 1.1, hi = b.map { $0.cy }.max()! + typ * 1.1
                if mid < lo || mid > hi { continue }
                let apart = mean(a.map { abs(levelAt(b, $0) - $0.cy) })
                // حروف نازلة أو مرتفعة (y، g) متوسطها أبعد، لكنها تتقاطع مع ارتفاع جاراتها
                if apart <= typ * 0.55 || (apart <= typ * 1.1 && mean(a.map { shared(b, $0) }) >= 0.5) {
                    lines[j] = (b + a).sorted { $0.l < $1.l }
                    lines.remove(at: i)
                    return true
                }
            }
        }
        return false
    }
}

enum HandwritingLayout {
    struct Word {
        var strokes: [HwInk]
        var l: CGFloat, t: CGFloat, r: CGFloat, b: CGFloat
        var rtl: Bool
    }

    /// كلمات متتالية من نفس اللغة تُقرأ معًا (rtl = عربي). الكلمات مرتبة بترتيب القراءة.
    struct Run { var words: [Word]; var rtl: Bool }

    /// bullet = نقطة تعداد مرسومة أول السطر: ليست حرفًا، فلا تُعطى للقارئ.
    struct Line { var runs: [Run]; var bullet: Word? = nil }

    /// lang: 0 عربي، 1 إنجليزي، 2 كلاهما. defaultRtl: اللغة عند تعذّر معرفة الاتجاه.
    static func lines(_ strokes: [HwInk], lang: Int, defaultRtl: Bool) -> [Line] {
        let pen = strokes.filter { !$0.pts.isEmpty }
        if pen.isEmpty { return [] }
        // الشطب والشخبطة لا تُقرأ كلامًا
        let high = InkLines.writingHeight(pen)
        let ok = pen.filter { !InkLines.scratch($0, high) }
        return InkLines.lines(ok).compactMap { line(of: words($0), lang, defaultRtl) }
    }

    private static func line(of words: [Word], _ lang: Int, _ defaultRtl: Bool) -> Line? {
        if words.isEmpty { return nil }
        var fixed = words
        if lang == 2 {
            // كلمة غامضة الاتجاه تأخذ اتجاه أغلب كلمات سطرها، وإلا الافتراضي
            let dirs = words.map { direction($0.strokes) }
            let known = dirs.compactMap { $0 }
            let lineRtl = known.isEmpty ? defaultRtl : known.filter { $0 }.count * 2 >= known.count
            // «the» رُجع فيها لشرطة t فبدت عربية: كلمة تخالف سطرها تحتاج دليلًا أوضح
            let sure = known.count >= 3 && known.filter { $0 != lineRtl }.count * 3 <= known.count
            for i in fixed.indices {
                var d = dirs[i] ?? lineRtl
                if d != lineRtl && sure && direction(words[i].strokes, least: 0.6) == nil { d = lineRtl }
                fixed[i].rtl = d
            }
        } else {
            for i in fixed.indices { fixed[i].rtl = lang == 0 }
        }
        if let k = bullet(fixed) {
            let dot = fixed.remove(at: k)
            return Line(runs: runs(fixed), bullet: dot)
        }
        return Line(runs: runs(fixed))
    }

    /// نقطة صغيرة وحدها قبل أول كلمة، في وسط ارتفاعها، وبينهما فراغ.
    private static func bullet(_ words: [Word]) -> Int? {
        if words.count < 2 { return nil }
        let rtl = words.filter { $0.rtl }.count * 2 > words.count
        let o = words.indices.sorted { rtl ? words[$0].r > words[$1].r : words[$0].l < words[$1].l }
        let d = words[o[0]], n = words[o[1]]
        let h = InkLines.writingHeight(words.indices.filter { $0 != o[0] }.flatMap { words[$0].strokes })
        let gap = rtl ? d.l - n.r : n.l - d.r
        let cy = (d.t + d.b) / 2
        let tiny = max(d.r - d.l, d.b - d.t) <= 0.5 * h
        let level = cy > n.t - 0.1 * h && cy < min(n.b, n.t + 1.6 * h)
        return tiny && gap >= 0.35 * h && level ? o[0] : nil
    }

    private static func word(_ s: [HwInk], rtl: Bool = false) -> Word {
        Word(strokes: s.sorted { $0.id < $1.id }, l: s.map { $0.l }.min()!, t: s.map { $0.t }.min()!,
             r: s.map { $0.r }.max()!, b: s.map { $0.b }.max()!, rtl: rtl)
    }

    /// يقسم خطوط سطر واحد إلى كلمات حسب الفراغ الأفقي بينها.
    static func words(_ line: [HwInk]) -> [Word] {
        let boxes = line.sorted { $0.l < $1.l }
        if boxes.isEmpty { return [] }
        // ارتفاع السطر، دون أن يضخّمه ميل الكتابة أو خط واحد طويل فتلتصق الكلمات
        let hs = boxes.map { $0.h }.sorted()
        let main = hs.filter { $0 >= hs[hs.count - 1] * 0.2 }
        let whole = boxes.map { $0.b }.max()! - boxes.map { $0.t }.min()!
        let lineH = max(0.004, min(whole, main[main.count / 2] * 3.5))
        // فراغ أكبر من نحو ثلث ارتفاع السطر يفصل كلمتين
        let gap = lineH * 0.3
        var groups: [[HwInk]] = []
        var right: CGFloat = -1
        for b in boxes {
            if groups.isEmpty || b.l - right > gap {
                groups.append([b])
                right = b.r
            } else {
                groups[groups.count - 1].append(b)
                right = max(right, b.r)
            }
        }
        return groups.map { word($0) }
    }

    /// اتجاه كتابة الكلمة من ترتيب رسم خطوطها: true = من اليمين لليسار (عربي)،
    /// false = من اليسار لليمين، nil = غير واضح. النقاط والتشكيل الصغيرة لا تُحسب.
    static func direction(_ strokes: [HwInk], least: CGFloat = 0.15) -> Bool? {
        if strokes.isEmpty { return nil }
        let boxes = strokes.sorted { $0.id < $1.id }
        let width = max(1e-4, boxes.map { $0.r }.max()! - boxes.map { $0.l }.min()!)
        let height = max(1e-4, boxes.map { $0.b }.max()! - boxes.map { $0.t }.min()!)
        let major = boxes.filter { max($0.r - $0.l, $0.h) >= height * 0.35 }
        if major.isEmpty { return nil }
        var score: CGFloat = 0
        // داخل الخط: أين انتهى القلم بالنسبة لبدايته؛ وبين الخطوط: إلى أين انتقل من خط إلى الخط التالي
        for m in major { score += m.pts[m.pts.count - 1].x - m.pts[0].x }
        for i in major.indices.dropFirst() { score += (major[i].l + major[i].r - major[i - 1].l - major[i - 1].r) / 2 }
        return abs(score) < width * least ? nil : score < 0
    }

    private static func readingOrder(_ ws: [Word], _ rtl: Bool) -> [Word] {
        rtl ? ws.sorted { $0.r > $1.r } : ws.sorted { $0.l < $1.l }
    }

    /// يرتب كلمات السطر بترتيب القراءة ويجمع المتتالية منها من نفس اللغة.
    static func runs(_ words: [Word]) -> [Run] {
        let lineRtl = words.filter { $0.rtl }.count * 2 > words.count
        var out: [Run] = []
        for w in readingOrder(words, lineRtl) {
            if let last = out.last, last.rtl == w.rtl { out[out.count - 1].words.append(w) } else { out.append(Run(words: [w], rtl: w.rtl)) }
        }
        return out.map { Run(words: readingOrder($0.words, $0.rtl), rtl: $0.rtl) }
    }

    /// يوزّع كلمات النص المقروء على كلمات المجموعة بالترتيب (الأولى من اليمين للعربي).
    /// nil إن لم يتطابق العدد، فتُقرأ كل كلمة وحدها.
    static func assign(_ run: Run, _ text: String) -> [(Word, String)]? {
        let tokens = text.split(whereSeparator: { $0.isWhitespace }).map(String.init)
        if tokens.isEmpty || tokens.count > run.words.count { return nil }
        // كلمات أقل من الأجزاء: جزء الكلمة الواحدة انفصل (حروف عربية لا تتصل بما بعدها)،
        // فتُضم الأجزاء الأقرب بعضها إلى بعض حتى يتطابق العدد
        var ws = run.words
        while ws.count > tokens.count {
            var best = 0
            var bestGap = CGFloat.greatestFiniteMagnitude
            for i in 0..<(ws.count - 1) {
                let g = run.rtl ? ws[i].l - ws[i + 1].r : ws[i + 1].l - ws[i].r
                if g < bestGap { bestGap = g; best = i }
            }
            ws[best] = word(ws[best].strokes + ws[best + 1].strokes, rtl: ws[best].rtl)
            ws.remove(at: best + 1)
        }
        return Array(zip(ws, tokens))
    }

    static func toWord(_ w: Word, _ text: String, _ line: Int) -> OcrWord {
        OcrWord(text: text, l: w.l, t: w.t, r: w.r, b: w.b, line: line, hand: true)
    }

    /// كلمات السطر الواحد بارتفاع متقارب مثل النص المطبوع: كل كلمة تغطي ارتفاع جاراتها المعتاد،
    /// ولا يزيد عليه حرف نازل أو مرتفع إلا قليلًا. فيظهر التظليل بارتفاع السطر لا بأطول حرف فيه.
    static func evenHeights(_ words: [OcrWord]) -> [OcrWord] {
        let byLine = Dictionary(grouping: words) { $0.line }
        return words.map { w in
            func away(_ o: OcrWord) -> CGFloat { max(0, o.l - w.r, w.l - o.r) }
            let near = byLine[w.line]!.sorted { away($0) < away($1) }.prefix(5)
            let t = middle(near.map { $0.t }), b = middle(near.map { $0.b })
            let extra = (b - t) * 0.35
            if extra <= 0 { return w }
            var x = w
            x.t = min(t, max(t - extra, w.t))
            x.b = max(b, min(b + extra, w.b))
            return x
        }
    }

    /// نص بحروف لاتينية فقط (لا عربية): قراءة لكتابة إنجليزية.
    static func latinOnly(_ text: String?) -> Bool {
        let letters = (text ?? "").filter { $0.isLetter }
        return !letters.isEmpty && letters.allSatisfy { $0.isASCII }
    }
}
