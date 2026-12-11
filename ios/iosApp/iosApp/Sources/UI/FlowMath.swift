import Foundation

/// ترتيب عناصر تلتف على أسطر (لـ FlowRow)، بلا SwiftUI فيُختبر وحده.
enum FlowMath {
    /// مواضع العناصر بالترتيب، والمقاس الكلي. العنصر الأعرض من السطر يأخذ سطرًا وحده.
    static func arrange(_ sizes: [CGSize], maxWidth: CGFloat, spacing: CGFloat, lineSpacing: CGFloat) -> (frames: [CGRect], size: CGSize) {
        var frames: [CGRect] = []
        frames.reserveCapacity(sizes.count)
        var x: CGFloat = 0, y: CGFloat = 0, lineH: CGFloat = 0, widest: CGFloat = 0
        for s in sizes {
            if x > 0 && x + s.width > maxWidth {
                y += lineH + lineSpacing
                x = 0
                lineH = 0
            }
            frames.append(CGRect(x: x, y: y, width: s.width, height: s.height))
            widest = max(widest, x + s.width)
            x += s.width + spacing
            lineH = max(lineH, s.height)
        }
        return (frames, CGSize(width: widest, height: sizes.isEmpty ? 0 : y + lineH))
    }
}
