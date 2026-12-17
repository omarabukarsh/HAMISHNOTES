import Foundation
import WidgetKit

/// يكتب ما تعرضه أداة الشاشة الرئيسية في مجموعة التطبيق المشتركة، ويطلب تحديثها.
enum WidgetBridge {
    static let group = "group.com.omarabukarsh.hamish"
    private static var lastReload: Date = .distantPast

    static func update(force: Bool = false) {
        guard let d = UserDefaults(suiteName: group) else { return }
        let c = AppController.shared
        let today = c.stats[c.todayKey()] ?? 0
        d.set(Int(today), forKey: "w_today")
        d.set(c.goalMinutes * 60_000, forKey: "w_goal")
        d.set(c.english, forKey: "w_en")
        // أقرب امتحان
        let now = AppController.civilDay()
        var exam = ""
        if let best = c.examDates.compactMap({ k, v -> (String, Int)? in v - now >= 0 ? (k, v - now) : nil }).min(by: { $0.1 < $1.1 }) {
            switch best.1 {
            case 0: exam = L("امتحان \(best.0) اليوم", "\(best.0) exam today")
            case 1: exam = L("امتحان \(best.0) غدًا", "\(best.0) exam tomorrow")
            default: exam = L("امتحان \(best.0) بعد \(best.1) يومًا", "\(best.0) exam in \(best.1) days")
            }
        }
        d.set(exam, forKey: "w_exam")
        let last = c.library.filter { !$0.locked && $0.lastOpened > 0 }.max { $0.lastOpened < $1.lastOpened }
        d.set(last?.name ?? "", forKey: "w_last")
        // آخر ما قرأت (ثلاثة)
        let recent = c.library.filter { !$0.locked && $0.lastOpened > 0 }.sorted { $0.lastOpened > $1.lastOpened }.prefix(3)
        d.set(recent.map { [$0.id, $0.name, String(max(0, $0.pageCount) == 0 ? 0 : Int(Double($0.lastPage + 1) / Double(max(1, $0.pageCount)) * 100))] }, forKey: "w_recent")
        // البطاقات للمراجعة
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        d.set(c.cards.filter { $0.srs.due <= nowMs }.count, forKey: "w_due")
        d.set(c.cards.count, forKey: "w_cards")
        // وقت كل يوم في الأسبوع (من الأقدم)، والسلسلة
        let cal = Calendar.current
        let week: [Int] = (0..<7).reversed().map { k in
            let day = cal.date(byAdding: .day, value: -k, to: Date()) ?? Date()
            return Int((c.stats[AppController.dayKey(day)] ?? 0) / 60_000)
        }
        d.set(week, forKey: "w_week")
        d.set(streak(c, cal), forKey: "w_streak")
        // المؤقت
        d.set(c.pomoPhase, forKey: "w_pomo_phase")
        d.set(c.pomoPaused, forKey: "w_pomo_paused")
        d.set(Double(c.pomoEndsAtMs) / 1000, forKey: "w_pomo_end")
        d.set(Int(c.pomoLeftMs / 1000), forKey: "w_pomo_left")
        // التحديث المتكرر (وقت القراءة) مرة كل دقيقتين على الأكثر
        if force || Date().timeIntervalSince(lastReload) > 120 {
            lastReload = Date()
            WidgetCenter.shared.reloadAllTimelines()
        }
    }

    /// أيام متتالية فيها دراسة، تنتهي اليوم (أو أمس إن لم يُدرس اليوم بعد).
    static func streak(_ c: AppController, _ cal: Calendar = .current) -> Int {
        var n = 0
        var k = (c.stats[c.todayKey()] ?? 0) > 0 ? 0 : 1
        while k < 3650, let day = cal.date(byAdding: .day, value: -k, to: Date()), (c.stats[AppController.dayKey(day)] ?? 0) > 0 {
            n += 1
            k += 1
        }
        return n
    }

    /// روابط أزرار الأدوات: hamish://<الأمر>[/المعرّف].
    static func handle(_ url: URL) {
        let c = AppController.shared
        switch url.host ?? "" {
        case "open-last": openLast()
        case "open":
            let id = url.lastPathComponent
            if c.entry(id) != nil { c.openDocument(id) }
        case "cards": c.activate(nil); c.openDeck = "*"
        case "new-note": c.activate(nil); c.librarySheetRequest = "newnote"
        case "new-map": c.activate(nil); c.librarySheetRequest = "newmap"
        case "import": c.activate(nil); c.librarySheetRequest = "import"
        case "timer": if c.pomoPhase == 0 { c.startPomodoro() } else { c.togglePomodoroPause() }
        default: break
        }
    }

    /// زر «متابعة» في الأداة: يفتح آخر مستند.
    static func openLast() {
        let c = AppController.shared
        if let last = c.library.filter({ !$0.locked && $0.lastOpened > 0 }).max(by: { $0.lastOpened < $1.lastOpened }) {
            c.openDocument(last.id)
        }
    }
}
