import Foundation
import SwiftUI
import WidgetKit
import AppIntents

// أربع أدوات (مثل ويدجيز أندرويد): امتحان قريب، مراجعة سريعة، خريطة الدراسة، المواد هذا الشهر.
// الملف مشترك بين الأداة والتطبيق: التطبيق يكتب البيانات (WidgetBridge) ويعرض الأدوات في معرض اللقطات.

enum StudyBoardKeys {
    static let group = "group.com.specialnotebooks.app"
    static var defaults: UserDefaults? { UserDefaults(suiteName: group) }
}

/// بطاقة للمراجعة في الأداة.
struct WReviewCard: Equatable {
    var id: String
    var front: String
    var back: String
    var subject: String
}

struct StudyBoardEntry: TimelineEntry {
    var date = Date()
    var en = false
    // الامتحان
    var exams: [WExam] = []
    /// أقرب امتحان في وقت هذا العرض، وما بقي عليه.
    var exam: (WExam, ExamLeft)? { WExam.nearest(exams, now: date) }
    // المراجعة
    var cards: [WReviewCard] = []
    var index = 0
    var shown = false
    var done = 0
    // الدراسة
    var days: [String: Int] = [:]
    var goalMin = 60
    var streak = 0
    var weekMin = 0
    var subjects: [(String, Int)] = []
    var monthName = ""

    var card: WReviewCard? { index < cards.count ? cards[index] : nil }
    var total: Int { done + max(0, cards.count - index) }

    static func load() -> StudyBoardEntry {
        let d = StudyBoardKeys.defaults
        var e = StudyBoardEntry()
        I18n.readWidget(d)
        e.en = d?.bool(forKey: "w_en") ?? false
        e.exams = WExam.load(d)
        e.cards = ((d?.array(forKey: "w_rev_cards") as? [[String]]) ?? []).compactMap { a in
            a.count >= 4 ? WReviewCard(id: a[0], front: a[1], back: a[2], subject: a[3]) : nil
        }
        let today = StudyBoard.dayKey(Date())
        let sameDay = d?.string(forKey: "w_rev_day") == today
        e.index = d?.integer(forKey: "w_rev_idx") ?? 0
        e.shown = d?.bool(forKey: "w_rev_show") ?? false
        e.done = sameDay ? (d?.integer(forKey: "w_rev_done") ?? 0) : 0
        e.days = (d?.dictionary(forKey: "w_days") as? [String: Int]) ?? [:]
        e.goalMin = max(1, (d?.integer(forKey: "w_goal") ?? 3_600_000) / 60_000)
        e.streak = d?.integer(forKey: "w_streak") ?? 0
        e.weekMin = ((d?.array(forKey: "w_week") as? [Int]) ?? []).reduce(0, +)
        e.subjects = ((d?.array(forKey: "w_subjects") as? [[String]]) ?? []).compactMap { a in
            a.count >= 2 ? (a[0], Int(a[1]) ?? 0) : nil
        }
        e.monthName = d?.string(forKey: "w_month") ?? ""
        return e
    }

    /// بيانات المعاينة (قائمة الأدوات، ومعرض اللقطات).
    static func sample(_ en: Bool = false) -> StudyBoardEntry {
        var e = StudyBoardEntry()
        e.en = en
        let today = Int((Date().timeIntervalSince1970 + Double(TimeZone.current.secondsFromGMT())) / 86400)
        e.exams = [WExam(subject: en ? "Pharmacology" : "علم الأدوية", day: today + 12, minute: nil,
                         long: en ? "Sunday, 3 January" : "الأحد 3 يناير", short: en ? "3 Jan" : "3 يناير")]
        e.cards = [
            WReviewCard(id: "1", front: en ? "Which antibiotics inhibit cell wall synthesis?" : "ما المضادات الحيوية التي تثبط بناء الجدار الخلوي؟",
                        back: en ? "β-lactams (penicillins, cephalosporins) and vancomycin" : "البيتا لاكتام (البنسلينات والسيفالوسبورينات) والفانكومايسين",
                        subject: en ? "Pharmacology" : "علم الأدوية"),
            WReviewCard(id: "2", front: "?", back: "", subject: "")
        ]
        e.done = 3
        e.cards += Array(repeating: WReviewCard(id: "x", front: "?", back: "", subject: ""), count: 9)
        let cal = Calendar.current
        for k in 0..<182 {
            guard let day = cal.date(byAdding: .day, value: -k, to: Date()) else { continue }
            // نمط ثابت: أيام الدراسة أكثر في الأسابيع الأخيرة
            let seed = (k * 37 + 11) % 100
            e.days[StudyBoard.dayKey(day)] = seed < (k < 40 ? 80 : 55) ? [15, 30, 45, 70, 95][(seed / 7) % 5] : 0
        }
        e.goalMin = 60
        e.streak = 6
        e.weekMin = 412
        e.subjects = en ? [("Pharmacology", 9 * 3_600_000 + 20 * 60_000), ("Anatomy", 6 * 3_600_000 + 5 * 60_000),
                           ("Physiology", 3 * 3_600_000 + 40 * 60_000), ("Biochemistry", 95 * 60_000)]
                        : [("علم الأدوية", 9 * 3_600_000 + 20 * 60_000), ("التشريح", 6 * 3_600_000 + 5 * 60_000),
                           ("علم وظائف الأعضاء", 3 * 3_600_000 + 40 * 60_000), ("الكيمياء الحيوية", 95 * 60_000)]
        e.monthName = en ? "December" : "ديسمبر"
        return e
    }
}

enum StudyBoard {
    static func dayKey(_ d: Date) -> String {
        let f = DateFormatter()
        f.calendar = Calendar(identifier: .gregorian)
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "yyyy-MM-dd"
        return f.string(from: d)
    }

    static func daysWord(_ n: Int, _ en: Bool) -> String {
        if en { return I18n.text(LText("{1|day|days}", "\(n)")) }
        switch n {
        case 1: return "يوم"
        case 2: return "يومان"
        case 3...10: return "أيام"
        default: return "يومًا"
        }
    }

    static func short(_ ms: Int, _ en: Bool) -> String {
        let m = ms / 60_000
        if m < 60 { return T("\(m) د", "\(m) min", en) }
        let h = m / 60, r = m % 60
        if r == 0 { return T("\(h) س", "\(h) h", en) }
        return T("\(h) س \(r) د", "\(h) h \(r) m", en)
    }
}

struct StudyBoardProvider: TimelineProvider {
    func placeholder(in context: Context) -> StudyBoardEntry { .sample() }
    func getSnapshot(in context: Context, completion: @escaping (StudyBoardEntry) -> Void) {
        completion(context.isPreview ? .sample() : .load())
    }
    func getTimeline(in context: Context, completion: @escaping (Timeline<StudyBoardEntry>) -> Void) {
        // بعد منتصف الليل يتغير عدّاد الامتحان والخريطة
        let cal = Calendar.current
        let midnight = cal.startOfDay(for: cal.date(byAdding: .day, value: 1, to: Date()) ?? Date()).addingTimeInterval(60)
        let now = StudyBoardEntry.load()
        // العدّاد يتغير في وقته تمامًا (ساعة الامتحان، ثم كل ساعة في آخر يوم) ولو تأخر تحديث النظام
        let later = WExam.changes(now.exams, now: now.date).prefix(40).map { t in var e = now; e.date = t; return e }
        completion(Timeline(entries: [now] + later, policy: .after(min(midnight, Date().addingTimeInterval(30 * 60)))))
    }
}

// ---------------------------------------------------------------- الأفعال داخل الأداة

/// إظهار جواب البطاقة.
struct RevealCardIntent: AppIntent {
    static var title: LocalizedStringResource = "Show answer"
    static var isDiscoverable = false
    func perform() async throws -> some IntentResult {
        StudyBoardKeys.defaults?.set(true, forKey: "w_rev_show")
        return .result()
    }
}

/// البطاقة التالية (hard: تُعلَّم «صعبة» في التطبيق عند فتحه).
struct NextCardIntent: AppIntent {
    static var title: LocalizedStringResource = "Next card"
    static var isDiscoverable = false
    @Parameter(title: "Hard") var hard: Bool

    init() { hard = false }
    init(hard: Bool) { self.hard = hard }

    func perform() async throws -> some IntentResult {
        guard let d = StudyBoardKeys.defaults else { return .result() }
        let cards = (d.array(forKey: "w_rev_cards") as? [[String]]) ?? []
        let i = d.integer(forKey: "w_rev_idx")
        if hard, i < cards.count, let id = cards[i].first {
            var list = (d.array(forKey: "w_rev_hard") as? [String]) ?? []
            if !list.contains(id) { list.append(id) }
            d.set(list, forKey: "w_rev_hard")
        }
        let today = StudyBoard.dayKey(Date())
        let done = d.string(forKey: "w_rev_day") == today ? d.integer(forKey: "w_rev_done") : 0
        d.set(today, forKey: "w_rev_day")
        d.set(done + 1, forKey: "w_rev_done")
        d.set(i + 1, forKey: "w_rev_idx")
        d.set(false, forKey: "w_rev_show")
        return .result()
    }
}

// ---------------------------------------------------------------- الشكل

enum WX {
    static let gold = Color(red: 0.85, green: 0.65, blue: 0.23)
    static let navy = Color(red: 0.12, green: 0.18, blue: 0.32)
    static func bg(_ s: ColorScheme) -> Color { s == .dark ? Color(red: 0.11, green: 0.12, blue: 0.14) : Color(red: 0.99, green: 0.97, blue: 0.93) }
    static func fg(_ s: ColorScheme) -> Color { s == .dark ? .white : navy }
    static func muted(_ s: ColorScheme) -> Color { s == .dark ? Color.white.opacity(0.6) : Color(red: 0.42, green: 0.42, blue: 0.45) }
    static func soft(_ s: ColorScheme) -> Color { s == .dark ? Color.white.opacity(0.07) : Color(red: 0.95, green: 0.92, blue: 0.85) }
    static func red(_ s: ColorScheme) -> Color { s == .dark ? Color(red: 0.91, green: 0.42, blue: 0.37) : Color(red: 0.78, green: 0.16, blue: 0.16) }
    static func redBg(_ s: ColorScheme) -> Color { s == .dark ? Color(red: 0.23, green: 0.12, blue: 0.12) : Color(red: 0.98, green: 0.89, blue: 0.89) }
    static func purple(_ s: ColorScheme) -> Color { s == .dark ? Color(red: 0.61, green: 0.48, blue: 0.95) : Color(red: 0.43, green: 0.25, blue: 0.84) }
    static func purpleBg(_ s: ColorScheme) -> Color { s == .dark ? Color(red: 0.14, green: 0.12, blue: 0.23) : Color(red: 0.93, green: 0.90, blue: 0.98) }
    static let fire = Color(red: 0.91, green: 0.45, blue: 0.05)
    static func fireBg(_ s: ColorScheme) -> Color { s == .dark ? Color(red: 0.18, green: 0.13, blue: 0.09) : Color(red: 0.99, green: 0.92, blue: 0.85) }
    static let subjects = [Color(red: 0.30, green: 0.56, blue: 0.94), Color(red: 0.25, green: 0.73, blue: 0.48),
                           Color(red: 0.61, green: 0.48, blue: 0.95), Color(red: 0.91, green: 0.42, blue: 0.37)]
}

private func T(_ ar: String, _ en: LText, _ english: Bool) -> String { english ? I18n.text(en) : ar }

/// شارة: أيقونة في مربع ملوّن.
private struct WBadge: View {
    let icon: String
    let tint: Color
    let bg: Color
    var size: CGFloat = 34
    var body: some View {
        Image(systemName: icon).font(.system(size: size * 0.48, weight: .bold)).foregroundColor(tint)
            .frame(width: size, height: size)
            .background(RoundedRectangle(cornerRadius: size * 0.3, style: .continuous).fill(bg))
    }
}

/// الخلفية واتجاه اللغة ورابط الفتح.
private struct WFrame: ViewModifier {
    let en: Bool
    let url: String
    @Environment(\.colorScheme) var scheme
    func body(content: Content) -> some View {
        content
            .environment(\.layoutDirection, en ? .leftToRight : .rightToLeft)
            .containerBackground(for: .widget) { WX.bg(scheme) }
            .widgetURL(URL(string: url))
    }
}

private struct WBar: View {
    let frac: Double
    let color: Color
    var height: CGFloat = 6
    @Environment(\.colorScheme) var scheme
    var body: some View {
        GeometryReader { g in
            ZStack(alignment: .leading) {
                Capsule().fill(WX.muted(scheme).opacity(0.18))
                Capsule().fill(color).frame(width: max(height, g.size.width * min(1, max(0, frac))))
            }
        }
        .frame(height: height)
    }
}

/// يقرأ مقاس الأداة من البيئة ويمرّره (معرض اللقطات يمرّره بنفسه).
struct FamilyReader<C: View>: View {
    @Environment(\.widgetFamily) var family
    let content: (WidgetFamily) -> C
    var body: some View { content(family) }
}

// ---------------------------------------------------------------- 1. امتحان قريب

struct ExamSoonView: View {
    let e: StudyBoardEntry
    let family: WidgetFamily
    @Environment(\.colorScheme) var s

    var body: some View {
        let en = e.en
        VStack(alignment: .leading, spacing: 0) {
            if let (x, left) = e.exam {
                exam(x, left, en)
            } else {
                Spacer(minLength: 0)
                WBadge(icon: "bookmark.fill", tint: WX.red(s), bg: WX.redBg(s), size: 40)
                Text(T("لا امتحانات قريبة", "No upcoming exams", en)).font(.system(size: family == .systemSmall ? 14 : 17, weight: .bold))
                    .foregroundColor(WX.fg(s)).lineLimit(2).padding(.top, 10)
                Text(T("أضف موعدًا من المكتبة", "Add a date in the library", en)).font(.system(size: 12)).foregroundColor(WX.muted(s)).lineLimit(2)
                Spacer(minLength: 0)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .modifier(WFrame(en: en, url: "hamish://open"))
    }

    @ViewBuilder private func exam(_ x: WExam, _ left: ExamLeft, _ en: Bool) -> some View {
                HStack(spacing: 8) {
                    WBadge(icon: "bookmark.fill", tint: WX.red(s), bg: WX.redBg(s), size: 30)
                    if family != .systemSmall {
                        Text(T("امتحان قريب", "Upcoming exam", en)).font(.system(size: 13, weight: .heavy)).foregroundColor(WX.muted(s))
                    }
                    Spacer(minLength: 0)
                    if family != .systemSmall {
                        Text(x.long).font(.system(size: 12, weight: .semibold)).foregroundColor(WX.muted(s)).lineLimit(1)
                    }
                }
                Spacer(minLength: 0)
                Text(x.subject).font(.system(size: family == .systemSmall ? 15 : 18, weight: .bold)).foregroundColor(WX.fg(s)).lineLimit(1)
                switch left {
                case .today: word(T("اليوم!", "Today!", en), WX.red(s))
                case .done: word(T("انتهى", "Done", en), WX.muted(s))
                case .days(let n, _): count(n, StudyBoard.daysWord(n, en))
                case .tomorrow: count(1, T("غدًا", "tomorrow", en))
                case .hours(let n, _): count(n, T("ساعة", "h", en))
                case .minutes(let n): count(n, T("دقيقة", "min", en))
                }
                Spacer(minLength: 0)
                if family == .systemSmall {
                    Text(x.short).font(.system(size: 12)).foregroundColor(WX.muted(s)).lineLimit(1)
                } else {
                    WBar(frac: 1 - Double(min(days(left), 30)) / 30, color: WX.red(s), height: 5)
                }
    }

    private func days(_ l: ExamLeft) -> Int {
        switch l {
        case .days(let n, _): return n
        case .tomorrow: return 1
        default: return 0
        }
    }

    private func word(_ t: String, _ c: Color) -> some View {
        Text(t).font(.system(size: family == .systemSmall ? 30 : 38, weight: .heavy, design: .rounded)).foregroundColor(c)
    }

    private func count(_ n: Int, _ unit: String) -> some View {
        HStack(alignment: .lastTextBaseline, spacing: 6) {
            Text("\(n)").font(.system(size: family == .systemSmall ? 44 : 52, weight: .heavy, design: .rounded)).foregroundColor(WX.red(s))
            Text(unit).font(.system(size: 15, weight: .semibold)).foregroundColor(WX.muted(s))
        }
    }
}

struct ExamSoonWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "HamishExam", provider: StudyBoardProvider()) { e in
            FamilyReader { ExamSoonView(e: e, family: $0) }
        }
        .configurationDisplayName("امتحان قريب")
        .description("كم يومًا بقي على أقرب امتحان.")
        .supportedFamilies([.systemSmall, .systemMedium])
    }
}

// ---------------------------------------------------------------- 2. مراجعة سريعة

struct QuickReviewView: View {
    let e: StudyBoardEntry
    let family: WidgetFamily
    @Environment(\.colorScheme) var s

    var body: some View {
        let en = e.en
        let small = family == .systemSmall
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 8) {
                if !small { WBadge(icon: "rectangle.stack.fill", tint: WX.purple(s), bg: WX.purpleBg(s), size: 28) }
                let subj = e.card?.subject ?? ""
                Text(small ? T("مراجعة", "Review", en) : T("مراجعة سريعة", "Quick review", en) + (subj.isEmpty ? "" : " · " + subj))
                    .font(.system(size: 13, weight: .heavy)).foregroundColor(WX.fg(s)).lineLimit(1)
                Spacer(minLength: 0)
                Text("\(e.done) / \(e.total)").font(.system(size: 12, weight: .semibold)).foregroundColor(WX.muted(s))
                    .environment(\.layoutDirection, .leftToRight)
            }
            WBar(frac: e.total == 0 ? 0 : Double(e.done) / Double(e.total), color: WX.gold, height: 5).padding(.top, 8)
            if let c = e.card {
                cardFace(c, en, small)
                    .padding(.top, 10)
                if family == .systemLarge || family == .systemMedium {
                    HStack(spacing: 8) {
                        if !e.shown {
                            Button(intent: RevealCardIntent()) { pill(T("إظهار الجواب", "Show answer", en), WX.navy, WX.gold) }
                                .buttonStyle(.plain)
                        } else {
                            Button(intent: NextCardIntent(hard: true)) { pill(T("صعبة", "Hard", en), WX.red(s), WX.redBg(s)) }
                                .buttonStyle(.plain)
                            Button(intent: NextCardIntent(hard: false)) { pill(T("أعرفها", "Got it", en), WX.navy, WX.gold) }
                                .buttonStyle(.plain)
                        }
                    }
                    .padding(.top, 10)
                }
            } else {
                VStack(spacing: 4) {
                    Text(T("أنهيت مراجعة اليوم 🎉", "All done for today 🎉", en)).font(.system(size: 15, weight: .bold)).foregroundColor(WX.fg(s))
                        .multilineTextAlignment(.center)
                    Text(T("أضف بطاقات من الملفات أو من «جديد»", "Add cards from your files or “New”", en)).font(.system(size: 12)).foregroundColor(WX.muted(s))
                        .multilineTextAlignment(.center)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(WX.soft(s)))
                .padding(.top, 10)
            }
        }
        .modifier(WFrame(en: en, url: "hamish://cards"))
    }

    @ViewBuilder private func cardFace(_ c: WReviewCard, _ en: Bool, _ small: Bool) -> some View {
        let face = VStack(spacing: 4) {
            if e.shown {
                if family == .systemLarge {
                    Text(c.front).font(.system(size: 14, weight: .semibold)).foregroundColor(WX.muted(s)).lineLimit(2)
                    Rectangle().fill(WX.muted(s).opacity(0.25)).frame(width: 140, height: 1).padding(.vertical, 4)
                }
                Text(T("الجواب", "Answer", en)).font(.system(size: 11, weight: .semibold)).foregroundColor(WX.muted(s))
                Text(c.back).font(.system(size: small ? 13 : 16, weight: .bold)).foregroundColor(WX.gold)
                    .lineLimit(family == .systemLarge ? 5 : 3)
            } else {
                if !small { Text(T("السؤال", "Question", en)).font(.system(size: 11, weight: .semibold)).foregroundColor(WX.muted(s)) }
                Text(c.front).font(.system(size: small ? 13 : (family == .systemLarge ? 19 : 16), weight: .bold)).foregroundColor(WX.fg(s))
                    .lineLimit(family == .systemLarge ? 5 : small ? 4 : 2)
                if small {
                    Text(T("اضغط للجواب", "Tap to reveal", en)).font(.system(size: 11, weight: .bold)).foregroundColor(WX.gold).padding(.top, 2)
                }
            }
        }
        .multilineTextAlignment(.center)
        .padding(10)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(WX.soft(s)))
        if small && !e.shown {
            Button(intent: RevealCardIntent()) { face }.buttonStyle(.plain)
        } else {
            face
        }
    }

    private func pill(_ t: String, _ fg: Color, _ bg: Color) -> some View {
        Text(t).font(.system(size: 13, weight: .bold)).foregroundColor(fg)
            .frame(maxWidth: .infinity).frame(height: 34)
            .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(bg))
    }
}

struct QuickReviewWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "HamishReview", provider: StudyBoardProvider()) { e in
            FamilyReader { QuickReviewView(e: e, family: $0) }
        }
        .configurationDisplayName("مراجعة سريعة")
        .description("راجع بطاقاتك من الشاشة الرئيسية: السؤال ثم الجواب.")
        .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
    }
}

// ---------------------------------------------------------------- 3. خريطة الدراسة

struct StudyMapView: View {
    let e: StudyBoardEntry
    let family: WidgetFamily
    @Environment(\.colorScheme) var s

    var body: some View {
        let en = e.en
        let streak = family == .systemSmall ? "\(e.streak) \(StudyBoard.daysWord(e.streak, en))"
            : T("\(e.streak) \(StudyBoard.daysWord(e.streak, en)) متتالية", "\(e.streak)-day streak", en)
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 8) {
                WBadge(icon: "flame.fill", tint: WX.fire, bg: WX.fireBg(s), size: 28)
                Text(streak).font(.system(size: 14, weight: .heavy)).foregroundColor(WX.fg(s)).lineLimit(1)
                Spacer(minLength: 0)
                if family != .systemSmall {
                    Text(StudyBoard.short(e.weekMin * 60_000, en) + T(" هذا الأسبوع", " this week", en))
                        .font(.system(size: 12, weight: .bold)).foregroundColor(WX.gold).lineLimit(1)
                }
            }
            GeometryReader { g in
                let gap: CGFloat = family == .systemSmall ? 3 : 4
                let cell = min((g.size.height - 6 * gap) / 7, 18)
                let weeks = max(4, min(26, Int((g.size.width + gap) / (cell + gap))))
                grid(weeks: weeks, cell: cell, gap: gap)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
            .padding(.top, 10)
            if family == .systemLarge {
                HStack(spacing: 5) {
                    Text(T("أقل", "Less", en)).font(.system(size: 11)).foregroundColor(WX.muted(s))
                    ForEach(0..<5, id: \.self) { lv in
                        RoundedRectangle(cornerRadius: 3).fill(color(lv)).frame(width: 11, height: 11)
                    }
                    Text(T("أكثر", "More", en)).font(.system(size: 11)).foregroundColor(WX.muted(s))
                    Spacer(minLength: 0)
                    Text(T("الهدف \(StudyBoard.short(e.goalMin * 60_000, en)) يوميًا", "Goal \(StudyBoard.short(e.goalMin * 60_000, en)) a day", en))
                        .font(.system(size: 11)).foregroundColor(WX.muted(s))
                }
                .padding(.top, 10)
            }
        }
        .modifier(WFrame(en: en, url: "hamish://open"))
    }

    private func color(_ lv: Int) -> Color {
        lv == 0 ? WX.muted(s).opacity(0.16) : WX.gold.opacity([0, 0.36, 0.6, 0.82, 1][lv])
    }

    /// الأعمدة أسابيع (الأقدم أولًا) والصفوف أيام الأسبوع.
    private func grid(weeks: Int, cell: CGFloat, gap: CGFloat) -> some View {
        let cal = Calendar.current
        let today = cal.startOfDay(for: Date())
        let wd = (cal.component(.weekday, from: today) - cal.firstWeekday + 7) % 7
        let start = cal.date(byAdding: .day, value: -wd - (weeks - 1) * 7, to: today) ?? today
        let goal = max(1, e.goalMin)
        return HStack(spacing: gap) {
            ForEach(0..<weeks, id: \.self) { col in
                VStack(spacing: gap) {
                    ForEach(0..<7, id: \.self) { row in
                        let day = cal.date(byAdding: .day, value: col * 7 + row, to: start) ?? today
                        let m = e.days[StudyBoard.dayKey(day)] ?? 0
                        let lv = m < 1 ? 0 : m < goal / 4 ? 1 : m < goal / 2 ? 2 : m < goal ? 3 : 4
                        RoundedRectangle(cornerRadius: cell * 0.25, style: .continuous)
                            .fill(day > today ? Color.clear : color(lv))
                            .overlay(day == today ? RoundedRectangle(cornerRadius: cell * 0.25).stroke(WX.fg(s).opacity(0.6), lineWidth: 1.2) : nil)
                            .frame(width: cell, height: cell)
                    }
                }
            }
        }
        // الأقدم يسارًا في الحالتين، كما في التقويم
        .environment(\.layoutDirection, .leftToRight)
    }
}

struct StudyMapWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "HamishHeat", provider: StudyBoardProvider()) { e in
            FamilyReader { StudyMapView(e: e, family: $0) }
        }
        .configurationDisplayName("خريطة الدراسة")
        .description("أيام دراستك في الأشهر الأخيرة، وسلسلتك ووقت الأسبوع.")
        .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
    }
}

// ---------------------------------------------------------------- 4. المواد هذا الشهر

struct SubjectsMonthView: View {
    let e: StudyBoardEntry
    let family: WidgetFamily
    @Environment(\.colorScheme) var s

    var body: some View {
        let en = e.en
        let small = family == .systemSmall
        let n = family == .systemLarge ? 6 : small ? 3 : 4
        let list = Array(e.subjects.prefix(n))
        let top = max(1, list.map { $0.1 }.max() ?? 1)
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 8) {
                WBadge(icon: "books.vertical.fill", tint: WX.gold, bg: WX.soft(s), size: 28)
                Text(small ? T("المواضيع", "Topics", en) : T("المواضيع هذا الشهر", "Topics this month", en))
                    .font(.system(size: 14, weight: .heavy)).foregroundColor(WX.fg(s)).lineLimit(1)
                Spacer(minLength: 0)
                if !small { Text(e.monthName).font(.system(size: 12, weight: .semibold)).foregroundColor(WX.muted(s)) }
            }
            if list.isEmpty {
                Spacer(minLength: 0)
                Text(T("لا وقت دراسة مسجل هذا الشهر", "No study time this month", en)).font(.system(size: 12)).foregroundColor(WX.muted(s))
                    .frame(maxWidth: .infinity).multilineTextAlignment(.center)
                Spacer(minLength: 0)
            } else {
                VStack(spacing: 0) {
                    ForEach(Array(list.enumerated()), id: \.offset) { i, sub in
                        let c = WX.subjects[i % WX.subjects.count]
                        Group {
                            if small {
                                VStack(alignment: .leading, spacing: 3) {
                                    HStack {
                                        Text(sub.0).font(.system(size: 12, weight: .semibold)).foregroundColor(WX.fg(s)).lineLimit(1)
                                        Spacer(minLength: 4)
                                        Text(StudyBoard.short(sub.1, en)).font(.system(size: 11, weight: .bold)).foregroundColor(WX.gold).fixedSize()
                                    }
                                    WBar(frac: Double(sub.1) / Double(top), color: c, height: 5)
                                }
                            } else {
                                HStack(spacing: 10) {
                                    RoundedRectangle(cornerRadius: 3).fill(c).frame(width: 11, height: 11)
                                    Text(sub.0).font(.system(size: 13, weight: .semibold)).foregroundColor(WX.fg(s)).lineLimit(1)
                                        .frame(width: family == .systemLarge ? 120 : 100, alignment: .leading)
                                    WBar(frac: Double(sub.1) / Double(top), color: c, height: 6)
                                    Text(StudyBoard.short(sub.1, en)).font(.system(size: 12, weight: .bold)).foregroundColor(WX.gold)
                                        .frame(width: 66, alignment: .trailing)
                                }
                            }
                        }
                        .frame(maxHeight: .infinity)
                    }
                }
                .padding(.top, 6)
            }
        }
        .modifier(WFrame(en: en, url: "hamish://open"))
    }
}

struct SubjectsMonthWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "HamishSubjects", provider: StudyBoardProvider()) { e in
            FamilyReader { SubjectsMonthView(e: e, family: $0) }
        }
        .configurationDisplayName("المواضيع هذا الشهر")
        .description("وقت دراستك في كل موضوع خلال هذا الشهر.")
        .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
    }
}
