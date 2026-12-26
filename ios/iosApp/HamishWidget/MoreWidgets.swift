import WidgetKit
import SwiftUI

// أدوات إضافية (مثل ويدجيز أندرويد): البطاقات، السلسلة، وقت الأسبوع، آخر ما قرأت، اختصارات، المؤقت.
// كلها تقرأ ما يكتبه التطبيق في المجموعة المشتركة (WidgetBridge)، وألوانها فاتحة وداكنة حسب النظام.

struct HubEntry: TimelineEntry {
    let date: Date
    var en = false
    var due = 0
    var cards = 0
    var streak = 0
    var week: [Int] = Array(repeating: 0, count: 7)
    var goalMin = 60
    var recent: [[String]] = []
    var pomoPhase = 0
    var pomoPaused = false
    var pomoEnd: Date = .distantPast
    var pomoLeft = 0

    static var sample: HubEntry {
        HubEntry(date: Date(), due: 12, cards: 40, streak: 6, week: [40, 75, 0, 62, 90, 55, 38], goalMin: 60,
                 recent: [["a", "المضادات الحيوية", "40"], ["b", "ملاحظات المحاضرة", "70"], ["c", "علم الأدوية", "15"]],
                 pomoPhase: 1, pomoEnd: Date().addingTimeInterval(18 * 60))
    }
}

struct HubProvider: TimelineProvider {
    func load() -> HubEntry {
        let d = UserDefaults(suiteName: appGroup)
        var e = HubEntry(date: Date())
        loadWidgetLang(d)
        e.en = d?.bool(forKey: "w_en") ?? false
        e.due = d?.integer(forKey: "w_due") ?? 0
        e.cards = d?.integer(forKey: "w_cards") ?? 0
        e.streak = d?.integer(forKey: "w_streak") ?? 0
        if let w = d?.array(forKey: "w_week") as? [Int], w.count == 7 { e.week = w }
        e.goalMin = max(1, (d?.integer(forKey: "w_goal") ?? 3_600_000) / 60_000)
        e.recent = (d?.array(forKey: "w_recent") as? [[String]]) ?? []
        e.pomoPhase = d?.integer(forKey: "w_pomo_phase") ?? 0
        e.pomoPaused = d?.bool(forKey: "w_pomo_paused") ?? false
        e.pomoEnd = Date(timeIntervalSince1970: d?.double(forKey: "w_pomo_end") ?? 0)
        e.pomoLeft = d?.integer(forKey: "w_pomo_left") ?? 0
        return e
    }
    func placeholder(in context: Context) -> HubEntry { .sample }
    func getSnapshot(in context: Context, completion: @escaping (HubEntry) -> Void) { completion(context.isPreview ? .sample : load()) }
    func getTimeline(in context: Context, completion: @escaping (Timeline<HubEntry>) -> Void) {
        let e = load()
        // المؤقت: تحديث عند انتهاء المرحلة
        let next = e.pomoPhase != 0 && !e.pomoPaused && e.pomoEnd > Date() ? e.pomoEnd : Date().addingTimeInterval(30 * 60)
        completion(Timeline(entries: [e], policy: .after(next)))
    }
}

private func T(_ ar: String, _ en: LText, _ english: Bool) -> String { english ? I18n.text(en) : ar }

private enum WColor {
    static let gold = Color(red: 0.85, green: 0.65, blue: 0.23)
    static let navy = Color(red: 0.12, green: 0.18, blue: 0.32)
    static func bg(_ s: ColorScheme) -> Color { s == .dark ? Color(red: 0.11, green: 0.12, blue: 0.14) : Color(red: 0.99, green: 0.97, blue: 0.93) }
    static func fg(_ s: ColorScheme) -> Color { s == .dark ? .white : navy }
    static func muted(_ s: ColorScheme) -> Color { s == .dark ? Color.white.opacity(0.6) : Color(red: 0.42, green: 0.42, blue: 0.45) }
}

/// إطار موحّد: العنوان بأيقونة، والمحتوى، والخلفية حسب النظام.
private struct Card<Content: View>: View {
    let icon: String
    let title: String
    let en: Bool
    let url: String
    @ViewBuilder let content: () -> Content
    @Environment(\.colorScheme) var scheme

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 5) {
                Image(systemName: icon).font(.system(size: 12, weight: .bold)).foregroundColor(WColor.gold)
                Text(title).font(.system(size: 12, weight: .heavy)).foregroundColor(WColor.muted(scheme)).lineLimit(1)
                Spacer(minLength: 0)
            }
            content()
        }
        .environment(\.layoutDirection, en ? .leftToRight : .rightToLeft)
        .containerBackground(for: .widget) { WColor.bg(scheme) }
        .widgetURL(URL(string: url))
    }
}

// ---------------------------------------------------------------- البطاقات

struct DueCardsView: View {
    let e: HubEntry
    @Environment(\.colorScheme) var scheme
    var body: some View {
        Card(icon: "rectangle.stack.fill", title: T("البطاقات", "Cards", e.en), en: e.en, url: "hamish://cards") {
            Spacer(minLength: 0)
            Text("\(e.due)").font(.system(size: 40, weight: .bold, design: .rounded)).foregroundColor(WColor.fg(scheme))
            Text(e.due == 0 ? T("لا شيء للمراجعة الآن", "Nothing to review now", e.en) : T("للمراجعة من \(e.cards)", "to review of \(e.cards)", e.en))
                .font(.system(size: 12)).foregroundColor(WColor.muted(scheme)).lineLimit(2)
            Spacer(minLength: 0)
            Text(T("ابدأ المراجعة", "Start review", e.en)).font(.system(size: 12, weight: .bold)).foregroundColor(WColor.navy)
                .padding(.horizontal, 10).padding(.vertical, 5).background(Capsule().fill(WColor.gold))
        }
    }
}

struct DueCardsWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "HamishCards", provider: HubProvider()) { DueCardsView(e: $0) }
            .configurationDisplayName("البطاقات المستحقة")
            .description("عدد البطاقات التي تنتظر المراجعة، وزر يبدأها.")
            .supportedFamilies([.systemSmall])
    }
}

// ---------------------------------------------------------------- السلسلة

struct StreakView: View {
    let e: HubEntry
    @Environment(\.colorScheme) var scheme
    var body: some View {
        Card(icon: "flame.fill", title: T("السلسلة", "Streak", e.en), en: e.en, url: "hamish://open") {
            Spacer(minLength: 0)
            Text("\(e.streak)").font(.system(size: 44, weight: .bold, design: .rounded)).foregroundColor(Color(red: 0.91, green: 0.47, blue: 0.24))
            Text(e.streak == 0 ? T("ادرس اليوم لتبدأ سلسلة", "Study today to start a streak", e.en)
                 : T("يومًا متتاليًا من الدراسة", "days in a row", e.en))
                .font(.system(size: 12)).foregroundColor(WColor.muted(scheme)).lineLimit(2)
            Spacer(minLength: 0)
            HStack(spacing: 4) {
                ForEach(0..<7, id: \.self) { i in
                    Circle().fill(e.week[i] > 0 ? Color(red: 0.91, green: 0.47, blue: 0.24) : WColor.muted(scheme).opacity(0.25)).frame(width: 9, height: 9)
                }
            }
        }
    }
}

struct StreakWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "HamishStreak", provider: HubProvider()) { StreakView(e: $0) }
            .configurationDisplayName("السلسلة")
            .description("كم يومًا متتاليًا درست.")
            .supportedFamilies([.systemSmall])
    }
}

// ---------------------------------------------------------------- وقت الأسبوع

struct WeekView: View {
    let e: HubEntry
    @Environment(\.colorScheme) var scheme
    @Environment(\.widgetFamily) var family
    var body: some View {
        let total = e.week.reduce(0, +)
        let top = max(e.goalMin, e.week.max() ?? 1, 1)
        Card(icon: "chart.bar.fill", title: T("وقت الأسبوع", "This week", e.en), en: e.en, url: "hamish://open") {
            Text(total < 60 ? T("\(total) د", "\(total) min", e.en) : T("\(total / 60) س \(total % 60) د", "\(total / 60) h \(total % 60) min", e.en))
                .font(.system(size: 20, weight: .bold)).foregroundColor(WColor.fg(scheme))
            GeometryReader { g in
                HStack(alignment: .bottom, spacing: family == .systemSmall ? 5 : 10) {
                    ForEach(0..<7, id: \.self) { i in
                        let h = max(3, g.size.height * CGFloat(e.week[i]) / CGFloat(top))
                        RoundedRectangle(cornerRadius: 3)
                            .fill(i == 6 ? WColor.gold : (e.week[i] >= e.goalMin ? WColor.gold.opacity(0.7) : WColor.muted(scheme).opacity(0.35)))
                            .frame(height: h)
                    }
                }
                .frame(maxHeight: .infinity, alignment: .bottom)
                // الأيام من الأقدم يسارًا إلى اليوم يمينًا في الحالتين
                .environment(\.layoutDirection, .leftToRight)
            }
        }
    }
}

struct WeekWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "HamishWeek", provider: HubProvider()) { WeekView(e: $0) }
            .configurationDisplayName("وقت الأسبوع")
            .description("وقت دراستك في آخر سبعة أيام مقابل هدفك اليومي.")
            .supportedFamilies([.systemSmall, .systemMedium])
    }
}

// ---------------------------------------------------------------- آخر ما قرأت

struct RecentView: View {
    let e: HubEntry
    @Environment(\.colorScheme) var scheme
    @Environment(\.widgetFamily) var family
    var body: some View {
        let list = Array(e.recent.prefix(family == .systemSmall ? 1 : 3))
        Card(icon: "book.fill", title: T("آخر ما قرأت", "Recently read", e.en), en: e.en, url: "hamish://open-last") {
            if list.isEmpty {
                Spacer(minLength: 0)
                Text(T("افتح مستندًا ليظهر هنا", "Open a document to see it here", e.en)).font(.system(size: 13)).foregroundColor(WColor.muted(scheme))
                Spacer(minLength: 0)
            }
            ForEach(Array(list.enumerated()), id: \.offset) { _, r in
                if r.count >= 3 {
                    Link(destination: URL(string: "hamish://open/\(r[0])")!) {
                        VStack(alignment: .leading, spacing: 3) {
                            Text(r[1]).font(.system(size: 14, weight: .bold)).foregroundColor(WColor.fg(scheme)).lineLimit(1)
                            GeometryReader { g in
                                ZStack(alignment: .leading) {
                                    Capsule().fill(WColor.muted(scheme).opacity(0.2))
                                    Capsule().fill(WColor.gold).frame(width: g.size.width * CGFloat(Int(r[2]) ?? 0) / 100)
                                }
                            }
                            .frame(height: 4)
                        }
                    }
                }
            }
            Spacer(minLength: 0)
        }
    }
}

struct RecentWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "HamishRecent", provider: HubProvider()) { RecentView(e: $0) }
            .configurationDisplayName("آخر ما قرأت")
            .description("آخر المستندات التي فتحتها ومدى تقدمك فيها.")
            .supportedFamilies([.systemSmall, .systemMedium])
    }
}

// ---------------------------------------------------------------- اختصارات

struct ShortcutsView: View {
    let e: HubEntry
    @Environment(\.colorScheme) var scheme
    private var items: [(String, String, String)] {
        [("square.and.pencil", T("ملاحظة", "Note", e.en), "new-note"),
         ("point.3.connected.trianglepath.dotted", T("خريطة", "Map", e.en), "new-map"),
         ("square.and.arrow.down", T("استيراد", "Import", e.en), "import"),
         ("rectangle.stack", T("البطاقات", "Cards", e.en), "cards"),
         ("timer", T("المؤقت", "Timer", e.en), "timer")]
    }
    var body: some View {
        Card(icon: "bolt.fill", title: T("اختصارات", "Shortcuts", e.en), en: e.en, url: "hamish://open") {
            HStack(spacing: 6) {
                ForEach(items, id: \.2) { it in
                    Link(destination: URL(string: "hamish://\(it.2)")!) {
                        VStack(spacing: 5) {
                            Image(systemName: it.0).font(.system(size: 18, weight: .semibold)).foregroundColor(WColor.navy)
                                .frame(width: 44, height: 44).background(Circle().fill(WColor.gold.opacity(0.9)))
                            Text(it.1).font(.system(size: 11, weight: .semibold)).foregroundColor(WColor.fg(scheme)).lineLimit(1)
                        }
                        .frame(maxWidth: .infinity)
                    }
                }
            }
            .frame(maxHeight: .infinity)
        }
    }
}

struct ShortcutsWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "HamishShortcuts", provider: HubProvider()) { ShortcutsView(e: $0) }
            .configurationDisplayName("اختصارات")
            .description("ملاحظة جديدة، خريطة ذهنية، استيراد، البطاقات، والمؤقت.")
            .supportedFamilies([.systemMedium])
    }
}

// ---------------------------------------------------------------- المؤقت

struct TimerWidgetView: View {
    let e: HubEntry
    @Environment(\.colorScheme) var scheme
    var body: some View {
        let running = e.pomoPhase != 0
        let study = e.pomoPhase == 1
        Card(icon: "timer", title: T("مؤقت الدراسة", "Study timer", e.en), en: e.en, url: "hamish://timer") {
            Spacer(minLength: 0)
            if running && !e.pomoPaused && e.pomoEnd > Date() {
                Text(timerInterval: Date()...e.pomoEnd, countsDown: true)
                    .font(.system(size: 34, weight: .bold, design: .rounded)).monospacedDigit().foregroundColor(WColor.fg(scheme))
            } else if running {
                Text(String(format: "%d:%02d", e.pomoLeft / 60, e.pomoLeft % 60))
                    .font(.system(size: 34, weight: .bold, design: .rounded)).monospacedDigit().foregroundColor(WColor.muted(scheme))
            } else {
                Text("25:00").font(.system(size: 34, weight: .bold, design: .rounded)).foregroundColor(WColor.muted(scheme).opacity(0.6))
            }
            Text(!running ? T("متوقف", "Stopped", e.en) : e.pomoPaused ? T("متوقف مؤقتًا", "Paused", e.en) : study ? T("دراسة", "Study", e.en) : T("راحة", "Break", e.en))
                .font(.system(size: 12, weight: .bold)).foregroundColor(study ? WColor.gold : WColor.muted(scheme))
            Spacer(minLength: 0)
            Text(!running ? T("ابدأ", "Start", e.en) : e.pomoPaused ? T("متابعة", "Resume", e.en) : T("إيقاف مؤقت", "Pause", e.en))
                .font(.system(size: 12, weight: .bold)).foregroundColor(WColor.navy)
                .padding(.horizontal, 12).padding(.vertical, 5).background(Capsule().fill(WColor.gold))
        }
    }
}

struct TimerWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "HamishTimer", provider: HubProvider()) { TimerWidgetView(e: $0) }
            .configurationDisplayName("مؤقت الدراسة")
            .description("الوقت المتبقي من الجلسة، وزر يبدأ المؤقت أو يوقفه مؤقتًا.")
            .supportedFamilies([.systemSmall])
    }
}
