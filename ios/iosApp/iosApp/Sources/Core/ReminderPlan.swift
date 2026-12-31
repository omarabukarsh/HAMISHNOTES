import Foundation

/// إشعارات التذكير اليومي. النظام يعرض النص المكتوب مسبقًا، فلكل يوم إشعاره بأقرب امتحان في ذلك اليوم وساعته،
/// وتُكتب من جديد كلما فُتح التطبيق أو تغيّر موعد. بلا امتحانات قادمة: إشعار واحد يتكرر كل يوم.
enum ReminderPlan {
    /// النظام يقبل 64 إشعارًا منتظرًا للتطبيق كله.
    static let days = 50
    static let repeating = "daily"
    static var ids: [String] { [repeating] + (0..<days).map { "daily-\($0)" } }

    struct Item: Equatable {
        let at: Date
        let text: String
    }

    /// فارغة = لا امتحان قادمًا.
    static func items(_ exams: [WExam], minute: Int, now: Date, en: Bool, zone: TimeZone = .current) -> [Item] {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = zone
        var out: [Item] = [], any = false
        for k in 0..<days {
            guard let day = cal.date(byAdding: .day, value: k, to: cal.startOfDay(for: now)),
                  let at = cal.date(bySettingHour: minute / 60, minute: minute % 60, second: 0, of: day), at > now else { continue }
            let next = exams.filter { e in ExamClock.left(day: e.day, minute: e.minute, now: at, zone: zone).map { $0 != .done } ?? false }
                .min { ($0.day, $0.minute ?? -1, $0.subject) < ($1.day, $1.minute ?? -1, $1.subject) }
            let line = next.map { ExamClock.reminder($0.subject, day: $0.day, minute: $0.minute, now: at, en, zone: zone) }
            if line != nil { any = true }
            out.append(Item(at: at, text: [line, body].compactMap { $0 }.joined(separator: " · ")))
        }
        return any ? out : []
    }

    static var body: String { L("افتح Special notebook وتابع من حيث توقفت", "Open Special notebook and continue where you left off") }
}
