import UIKit

/// انتشار الحبر: كل نقطة من خط قلم الحبر والفرشاة تنزل أنحف قليلًا ثم تأخذ عرضها الكامل في لحظة.
/// العرض وحده يتغير: اللون ورأس الخط والخط المحفوظ كما هي.
enum InkSpread {
    static let time: TimeInterval = 0.11
    static let from: CGFloat = 0.7

    /// نسبة العرض بعد هذا الوقت من نزول النقطة.
    static func factor(_ age: TimeInterval) -> CGFloat {
        if age >= time { return 1 }
        let u = 1 - CGFloat(max(0, age) / time)
        return from + (1 - from) * (1 - u * u * u)
    }

    private static var offUntil: CFTimeInterval = 0
    private static var late = 0

    /// تتوقف مع توفير الطاقة وتقليل الحركة، ودقيقةً إن تأخرت الإطارات.
    static var allowed: Bool {
        !ProcessInfo.processInfo.isLowPowerModeEnabled && !UIAccessibility.isReduceMotionEnabled && CACurrentMediaTime() >= offUntil
    }

    /// إطار من الحركة: ما مضى منذ الذي قبله، وما كان يجب أن يمضي، وما أخذه حسابه.
    static func frame(gap: CFTimeInterval, expected: CFTimeInterval, work: CFTimeInterval) {
        late = gap > expected * 1.7 || work > 0.004 ? late + 1 : 0
        if late >= 4 {
            late = 0
            offUntil = CACurrentMediaTime() + 60
        }
    }
}
