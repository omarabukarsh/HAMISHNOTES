import Foundation
import CoreGraphics

/// الممحاة تمسح التمييز الملتقط بالكلمة: الكلمات التي تلمسها تخرج من التمييز (ومن نص الملخص)،
/// وما بقي منها يبقى تمييزًا (مقاطع منفصلة إن انقطع)، وإن لم يبقَ شيء يُحذف التمييز.
enum MarkErase {
    /// marks: تمييزات الصفحة؛ words: كلمات الصفحة؛ p وradius نسبيان لعرض الصفحة. nil = لا تغيير.
    static func apply(marks: [TextMark], words: [OcrWord], at p: RelPt, radius: CGFloat) -> [TextMark]? {
        var changed = false
        var out: [TextMark] = []
        for m in marks {
            if m.free { out.append(m); continue }
            // تمييز بعيد عن الممحاة: لا حاجة لفحص كلماته
            if !m.rects.contains(where: { near($0, p, radius + 0.01) }) { out.append(m); continue }
            let inside = TextLayout.wordsInside(words, m.rects)
            let touched = inside.filter { hits(words[$0], p, radius) }
            if touched.isEmpty { out.append(m); continue }
            changed = true
            let touchedSet = Set(touched)
            let remaining = inside.filter { !touchedSet.contains($0) }.sorted()
            if remaining.isEmpty { continue }
            var runs: [[Int]] = []
            for i in remaining {
                if let last = runs.last?.last, i == last + 1 { runs[runs.count - 1].append(i) } else { runs.append([i]) }
            }
            let gone = touched.map { words[$0] }
            for (n, run) in runs.enumerated() {
                let text = TextLayout.buildText(words, run).trimmingCharacters(in: .whitespacesAndNewlines)
                let rects = TextLayout.rectsFor(words, run)
                if text.isEmpty || rects.isEmpty { continue }
                var x = m
                if n > 0 { x.id = UUID().uuidString }
                x.text = text
                x.rects = rects
                // التأكيد يبقى في الجزء الذي يحوي نصه كاملًا فقط (لا يتكرر، ويسقط إن مُسحت إحدى كلماته)
                let flatText = text.replacingOccurrences(of: "\n", with: " ")
                x.emphasis = m.emphasis.filter { e in !Summary.emphasisRanges(flatText, [e]).isEmpty }
                if m.level >= 2 {
                    x.strongRects = rects
                } else {
                    x.strongRects = m.strongRects.filter { r in
                        !gone.contains { w in
                            let cx = (w.l + w.r) / 2, cy = (w.t + w.b) / 2
                            return cx >= r.l && cx <= r.r && cy >= r.t && cy <= r.b
                        }
                    }
                }
                out.append(x)
            }
        }
        return changed ? out : nil
    }

    private static func near(_ r: MarkRect, _ p: RelPt, _ rad: CGFloat) -> Bool {
        p.x >= r.l - rad && p.x <= r.r + rad && p.y >= r.t - rad && p.y <= r.b + rad
    }

    private static func hits(_ w: OcrWord, _ p: RelPt, _ r: CGFloat) -> Bool {
        let dx = max(w.l - p.x, 0, p.x - w.r)
        let dy = max(w.t - p.y, 0, p.y - w.b)
        return hypot(dx, dy) <= r
    }
}
