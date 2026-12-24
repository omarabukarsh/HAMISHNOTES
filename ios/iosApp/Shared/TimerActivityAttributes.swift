import Foundation
#if canImport(ActivityKit)
import ActivityKit

/// النشاط المباشر لمؤقت الدراسة (على شاشة القفل)، بديل نافذة المؤقت فوق التطبيقات في أندرويد.
/// مشترك بين التطبيق (يبدؤه ويحدّثه) والأداة (ترسمه).
struct HamishTimerAttributes: ActivityAttributes {
    struct ContentState: Codable, Hashable {
        /// true = دراسة، false = راحة.
        var study: Bool
        var paused: Bool
        /// وقت انتهاء المرحلة (للعدّ التنازلي الحي).
        var endsAt: Date
        /// الثواني المتبقية (تُعرض ثابتة عند الإيقاف المؤقت).
        var leftSec: Int
        /// مدة المرحلة بالثواني (لشريط التقدّم).
        var totalSec: Int
        var session: Int
        var subject: String
    }
    var english: Bool
    var lang: String? = nil
}
#endif
