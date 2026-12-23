import Foundation

/// تحديد النص بالضغط المطوّل: ترتيب الكلمات، وشكل التحديد ومقبضاه. السطر العربي يبدأ من يمينه.
enum TextSelect {
    /// فهارس كلمات الصفحة بترتيب القراءة: عمودًا بعد عمود إن عُرفت الأعمدة، والسطر العربي من اليمين.
    static func order(_ page: RichPage?, _ words: [OcrWord]) -> [Int] {
        RichText.byLines(page.flatMap { RichText.columnOrder($0, words) } ?? Array(words.indices), words)
    }

    /// الكلمات من a إلى b بالترتيب، أيهما جاء أولًا.
    static func between(_ order: [Int], _ a: Int, _ b: Int) -> [Int] {
        guard let x = order.firstIndex(of: a), let y = order.firstIndex(of: b) else { return [] }
        return Array(order[min(x, y)...max(x, y)])
    }

    /// نص الكلمات المختارة كما يُنسخ: كل سطر في سطره، والكلمة العربية المقطوعة موصولة.
    static func text(_ words: [OcrWord], _ picked: [Int]) -> String {
        let join = ArabicLayer.spaced(words)
        var s = ""
        var last: OcrWord? = nil
        for i in picked where words.indices.contains(i) {
            let w = words[i]
            if let p = last, !(join && ArabicLayer.glued(p, w)) { s += w.line == p.line ? " " : "\n" }
            s += ArabicLayer.fix(w.text)
            last = w
        }
        return s
    }

    /// سطر من التحديد: حدوده، وهل بدايته من اليمين.
    struct Line: Equatable { var l: CGFloat, t: CGFloat, r: CGFloat, b: CGFloat; var rtl: Bool }

    static func lines(_ words: [OcrWord], _ picked: [Int]) -> [Line] {
        var rtl: [Int: Bool] = [:]
        func dir(_ line: Int) -> Bool {
            if let d = rtl[line] { return d }
            let d = RichText.isRtl(words.filter { $0.line == line }.map { RichText.plain($0, 0) })
            rtl[line] = d
            return d
        }
        var out: [Line] = []
        var cur = Int.min
        for i in picked where words.indices.contains(i) {
            let w = words[i]
            let h = w.b - w.t
            if let p = out.last, w.line == cur, p.rtl ? w.r <= p.r + h : w.l >= p.l - h {
                out[out.count - 1] = Line(l: min(p.l, w.l), t: min(p.t, w.t), r: max(p.r, w.r), b: max(p.b, w.b), rtl: p.rtl)
            } else {
                out.append(Line(l: w.l, t: w.t, r: w.r, b: w.b, rtl: dir(w.line)))
                cur = w.line
            }
        }
        join(&out)
        return out
    }

    /// لا فراغ بين سطرين متتاليين.
    static func join(_ out: inout [Line]) {
        for i in out.indices.dropFirst() {
            let c = out[i - 1]
            let gap = out[i].t - c.b
            if gap > 0 && gap < (c.b - c.t) * 0.9 {
                let mid = (c.b + out[i].t) / 2
                out[i - 1].b = mid
                out[i].t = mid
            }
        }
    }

    /// المقبض: خط رأسي عند x، والدائرة خارج النص (يسارها حين يكون النص على يمين الخط).
    struct Knob: Equatable { var x: CGFloat, t: CGFloat, b: CGFloat; var left: Bool }

    /// مقبضا البداية والنهاية: البداية يمين السطر العربي ويسار الإنجليزي، والنهاية بعكسها.
    static func knobs(_ lines: [Line]) -> (Knob, Knob)? {
        guard let f = lines.first, let e = lines.last else { return nil }
        return (Knob(x: f.rtl ? f.r : f.l, t: f.t, b: f.b, left: !f.rtl), Knob(x: e.rtl ? e.l : e.r, t: e.t, b: e.b, left: e.rtl))
    }
}
