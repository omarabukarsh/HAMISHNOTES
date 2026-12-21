import Foundation
import WidgetKit

/// يكتب ما تعرضه أداة الشاشة الرئيسية في مجموعة التطبيق المشتركة، ويطلب تحديثها.
enum WidgetBridge {
    static let group = "group.com.specialnotebooks.app"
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
        // أداة «امتحان قريب»
        if let best = c.examDates.compactMap({ k, v -> (String, Int)? in v - now >= 0 ? (k, v - now) : nil }).min(by: { $0.1 < $1.1 }) {
            let day = Calendar.current.date(byAdding: .day, value: best.1, to: Date()) ?? Date()
            d.set(best.0, forKey: "w_exam_subject")
            d.set(best.1, forKey: "w_exam_days")
            d.set(dateText(day, long: true), forKey: "w_exam_long")
            d.set(dateText(day, long: false), forKey: "w_exam_short")
        } else {
            d.set(-1, forKey: "w_exam_days")
        }
        writeStudyBoard(d, c)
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

    private static func dateText(_ d: Date, long: Bool) -> String {
        let f = DateFormatter()
        f.locale = Locale(identifier: AppController.shared.english ? "en_US" : "ar")
        f.calendar = Calendar(identifier: .gregorian)
        f.setLocalizedDateFormatFromTemplate(long ? "EEEEdMMMM" : "dMMM")
        // أرقام غربية كباقي التطبيق
        return latinDigits(f.string(from: d))
    }

    private static func latinDigits(_ s: String) -> String {
        String(s.map { ch -> Character in
            if let v = ch.wholeNumberValue, !ch.isASCII { return Character(String(v)) }
            return ch
        })
    }

    /// المراجعة السريعة وخريطة الدراسة والمواد هذا الشهر.
    private static func writeStudyBoard(_ d: UserDefaults, _ c: AppController) {
        // البطاقات بترتيب ثابت (الأقدم موعدًا ثم الأقدم إنشاءً)، دون بطاقات المستندات المقفلة
        let locked = Set(c.library.filter { $0.locked }.map { $0.id })
        let cards = c.cards.filter { card in card.docId.map { !locked.contains($0) } ?? true }
            .sorted { ($0.srs.due, $0.createdAt) < ($1.srs.due, $1.createdAt) }
            .prefix(40)
        let rows = cards.map { card -> [String] in
            let folder = card.docId.flatMap { c.entry($0)?.folder } ?? card.folder
            return [card.id, card.front, card.back, subjectOf(folder)]
        }
        let sig = rows.map { $0[0] }.joined(separator: ",")
        if d.string(forKey: "w_rev_sig") != sig {
            d.set(sig, forKey: "w_rev_sig")
            d.set(0, forKey: "w_rev_idx")
            d.set(false, forKey: "w_rev_show")
        }
        d.set(rows, forKey: "w_rev_cards")
        // دقائق كل يوم في آخر 26 أسبوعًا
        let cal = Calendar.current
        var days: [String: Int] = [:]
        for k in 0..<(26 * 7) {
            guard let day = cal.date(byAdding: .day, value: -k, to: Date()) else { continue }
            let key = AppController.dayKey(day)
            if let v = c.stats[key], v >= 60_000 { days[key] = Int(v / 60_000) }
        }
        d.set(days, forKey: "w_days")
        // المواد هذا الشهر: وقت القراءة لكل مستند («اليوم|المستند») ووقت التركيز («focus|اليوم|المادة»)
        let month = String(AppController.dayKey(Date()).prefix(7))
        var bySubject: [String: Int64] = [:]
        for (k, v) in c.stats where !k.hasPrefix("pomo|") {
            if k.hasPrefix("focus|") {
                let parts = k.split(separator: "|", maxSplits: 2, omittingEmptySubsequences: false)
                guard parts.count == 3, parts[1].hasPrefix(month) else { continue }
                bySubject[String(parts[2]), default: 0] += v
            } else if let bar = k.firstIndex(of: "|"), k[..<bar].hasPrefix(month), let e = c.entry(String(k[k.index(after: bar)...])) {
                bySubject[subjectOf(e.folder), default: 0] += v
            }
        }
        let subjects = bySubject.filter { $0.value >= 60_000 }.sorted { $0.value > $1.value }
            .map { [$0.key.isEmpty ? L("بدون مادة", "No subject") : $0.key, String($0.value)] }
        d.set(subjects, forKey: "w_subjects")
        let mf = DateFormatter()
        mf.locale = Locale(identifier: c.english ? "en_US" : "ar")
        mf.calendar = Calendar(identifier: .gregorian)
        mf.setLocalizedDateFormatFromTemplate("MMMM")
        d.set(latinDigits(mf.string(from: Date())), forKey: "w_month")
    }

    /// ما عُلّم «صعبة» من أداة المراجعة يُطبَّق على البطاقات عند فتح التطبيق.
    static func applyPending() {
        guard let d = UserDefaults(suiteName: group), let ids = d.array(forKey: "w_rev_hard") as? [String], !ids.isEmpty else { return }
        d.removeObject(forKey: "w_rev_hard")
        let c = AppController.shared
        let set = Set(ids)
        guard c.cards.contains(where: { set.contains($0.id) && !$0.starred }) else { return }
        c.cards = c.cards.map { var x = $0; if set.contains(x.id) { x.starred = true }; return x }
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
