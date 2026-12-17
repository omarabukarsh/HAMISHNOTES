import Foundation

/// حساب عرض الجزء الأوسط في CenteredBar (بلا SwiftUI فيُختبر وحده).
enum CenteredBarMath {
    /// الطرفان يحجزان عرض أعرضهما، فيبقى الأوسط في منتصف الشريط تمامًا.
    static func side(_ start: CGFloat, _ end: CGFloat) -> CGFloat { max(start, end) }

    /// ما يبقى للجزء الأوسط بعد الطرفين والفراغين بينهما (لا يقل عن صفر).
    static func centerWidth(total: CGFloat, side: CGFloat, gap: CGFloat) -> CGFloat {
        max(0, total - 2 * side - 2 * gap)
    }
}
