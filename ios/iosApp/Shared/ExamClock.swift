import Foundation

private func T(_ ar: String, _ en: LText, _ english: Bool) -> String { english ? I18n.text(en) : ar }

/// ما بقي على الامتحان كما يُعرض: أيام، ثم ساعات في آخر يوم، ثم دقائق في آخر ساعة، ثم «انتهى» حتى نهاية اليوم.
enum ExamLeft: Equatable {
    case days(Int)
    /// غدًا، لموعد بلا ساعة (بالساعة قد يكون «يوم واحد» بعد غد).
    case tomorrow
    case hours(Int)
    case minutes(Int)
    /// اليوم، لموعد بلا ساعة.
    case today
    case done

    /// أسبوع أو أقل ولم ينتهِ: الشارة حمراء.
    var soon: Bool {
        switch self {
        case .days(let n): return n <= 7
        case .done: return false
        default: return true
        }
    }
}

/// حساب ما بقي على الامتحان. اليوم رقمه منذ 1970 في تقويم المستخدم، والساعة دقائق من بداية اليوم (nil = بلا ساعة).
enum ExamClock {
    private static func calendar(_ zone: TimeZone) -> Calendar {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = zone
        return c
    }

    /// لحظة الامتحان: الساعة من بداية اليوم (بلا ساعة: بداية اليوم).
    static func moment(day: Int, minute: Int?, zone: TimeZone = .current) -> Date {
        let utc = calendar(TimeZone(secondsFromGMT: 0) ?? .current), cal = calendar(zone)
        let c = utc.dateComponents([.year, .month, .day], from: Date(timeIntervalSince1970: Double(day) * 86400))
        let m = minute ?? 0
        return cal.date(from: DateComponents(year: c.year, month: c.month, day: c.day, hour: m / 60, minute: m % 60))
            ?? Date(timeIntervalSince1970: Double(day) * 86400 + Double(m) * 60)
    }

    /// nil = مضى يومه.
    static func left(day: Int, minute: Int?, now: Date = Date(), zone: TimeZone = .current) -> ExamLeft? {
        let cal = calendar(zone)
        let start = moment(day: day, minute: nil, zone: zone)
        let n = cal.dateComponents([.day], from: cal.startOfDay(for: now), to: cal.startOfDay(for: start)).day ?? 0
        if n < 0 { return nil }
        guard let minute else { return n == 0 ? .today : (n == 1 ? .tomorrow : .days(n)) }
        let at = moment(day: day, minute: minute, zone: zone)
        if now >= at { return .done }
        // آخر 24 ساعة بالساعات، وآخر ساعة بالدقائق
        let secs = at.timeIntervalSince(now)
        if secs < 3600 { return .minutes(max(1, Int(secs / 60))) }
        if secs < 86400 { return .hours(Int(secs / 3600)) }
        return .days(max(1, cal.dateComponents([.day], from: now, to: at).day ?? 1))
    }

    /// متى يتغير المعروض بعد now (لتحديث الأداة): نهاية اليوم، وساعة الامتحان في كل يوم، وكل ساعة في آخر يوم، وكل دقيقة في آخر ساعة.
    static func changes(day: Int, minute: Int?, now: Date, zone: TimeZone = .current) -> [Date] {
        let cal = calendar(zone)
        var out = (1...2).compactMap { cal.date(byAdding: .day, value: $0, to: cal.startOfDay(for: now)) }
        if let minute {
            let at = moment(day: day, minute: minute, zone: zone)
            out.append(at)
            for k in 1...24 { out.append(at.addingTimeInterval(Double(-k) * 3600)) }
            // آخر ساعة: كل خمس دقائق تكفي الأداة (الدقائق نفسها يعدّها النظام)
            for k in 1..<12 { out.append(at.addingTimeInterval(Double(-k) * 300)) }
            if let today = cal.date(bySettingHour: minute / 60, minute: minute % 60, second: 0, of: now) { out.append(today) }
        }
        let end = now.addingTimeInterval(48 * 3600)
        return Array(Set(out.filter { $0 > now && $0 <= end })).sorted()
    }

    /// الجهاز يعرض الساعة بصيغة 12.
    static var hour12: Bool { (DateFormatter.dateFormat(fromTemplate: "j", options: 0, locale: .current) ?? "").contains("a") }

    /// الساعة بصيغة الجهاز (12 أو 24) وبلغة التطبيق.
    static func timeText(_ minute: Int, hour12: Bool = ExamClock.hour12) -> String {
        let h = minute / 60, m = minute % 60
        let mm = m < 10 ? "0\(m)" : "\(m)"
        guard hour12 else { return (h < 10 ? "0\(h)" : "\(h)") + ":" + mm }
        let f = DateFormatter()
        f.locale = I18n.locale
        return "\((h + 11) % 12 + 1):" + mm + " " + (h < 12 ? f.amSymbol : f.pmSymbol)
    }

    /// الشارة: «5d» ثم «4h» ثم «25m» ثم «Done».
    static func badge(_ l: ExamLeft, _ en: Bool) -> String {
        switch l {
        case .days(let n): return T("\(n) ي", "\(n)d", en)
        case .tomorrow: return T("1 ي", "\(1)d", en)
        case .hours(let n): return T("\(n) س", "\(n)h", en)
        case .minutes(let n): return T("\(n) د", "\(n)m", en)
        case .today: return T("اليوم", "Today", en)
        case .done: return T("انتهى", "Done", en)
        }
    }

    /// جملة كاملة: «الامتحان بعد 5 أيام».
    static func sentence(_ l: ExamLeft, _ en: Bool) -> String {
        switch l {
        case .days(1): return T("الامتحان بعد يوم", "Exam in 1 day", en)
        case .days(let n): return T("الامتحان بعد \(n) يومًا", "Exam in \(n) days", en)
        case .tomorrow: return T("الامتحان غدًا", "Exam tomorrow", en)
        case .hours(let n): return T("الامتحان بعد \(n) ساعة", "Exam in \(n) h", en)
        case .minutes(let n): return T("الامتحان بعد \(n) دقيقة", "Exam in \(n) min", en)
        case .today: return T("الامتحان اليوم", "Exam today", en)
        case .done: return T("انتهى الامتحان", "Exam done", en)
        }
    }
}

extension ExamClock {
    /// الجملة باسم الموضوع: «امتحان علم الأدوية بعد 5 يومًا».
    static func named(_ s: String, _ l: ExamLeft, _ en: Bool) -> String {
        switch l {
        case .days(1): return T("امتحان \(s) بعد يوم", "\(s) exam in 1 day", en)
        case .days(let n): return T("امتحان \(s) بعد \(n) يومًا", "\(s) exam in \(n) days", en)
        case .tomorrow: return T("امتحان \(s) غدًا", "\(s) exam tomorrow", en)
        case .hours(let n): return T("امتحان \(s) بعد \(n) ساعة", "\(s) exam in \(n) h", en)
        case .minutes(let n): return T("امتحان \(s) بعد \(n) دقيقة", "\(s) exam in \(n) min", en)
        case .today: return T("امتحان \(s) اليوم", "\(s) exam today", en)
        case .done: return T("انتهى امتحان \(s)", "\(s) exam done", en)
        }
    }
}

/// امتحان قادم كما يكتبه التطبيق للأدوات.
struct WExam: Equatable {
    var subject: String
    var day: Int
    var minute: Int?
    var long: String
    var short: String

    static func load(_ d: UserDefaults?) -> [WExam] { ((d?.array(forKey: "w_exams") as? [[String]]) ?? []).compactMap { WExam($0) } }

    /// أوقات تغيّر العدّاد في الساعات القادمة، لأقرب ثلاثة امتحانات.
    static func changes(_ l: [WExam], now: Date) -> [Date] {
        Array(Set(l.filter { ExamClock.left(day: $0.day, minute: $0.minute, now: now) != nil }.prefix(3)
            .flatMap { ExamClock.changes(day: $0.day, minute: $0.minute, now: now) })).sorted()
    }

    var raw: [String] { [subject, "\(day)", minute.map { "\($0)" } ?? "", long, short] }

    init(subject: String, day: Int, minute: Int?, long: String, short: String) {
        self.subject = subject; self.day = day; self.minute = minute; self.long = long; self.short = short
    }

    init?(_ a: [String]) {
        guard a.count >= 5, let d = Int(a[1]) else { return nil }
        self.init(subject: a[0], day: d, minute: Int(a[2]), long: a[3], short: a[4])
    }

    /// أقرب امتحان لم ينتهِ؛ فإن انتهت كلها فآخر ما انتهى اليوم.
    static func nearest(_ l: [WExam], now: Date) -> (WExam, ExamLeft)? {
        let live = l.compactMap { e in ExamClock.left(day: e.day, minute: e.minute, now: now).map { (e, $0) } }
            // بلا ساعة: يبقى أول يومه
            .sorted { ($0.0.day, $0.0.minute ?? -1) < ($1.0.day, $1.0.minute ?? -1) }
        return live.first { $0.1 != .done } ?? live.last
    }
}
