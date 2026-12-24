import WidgetKit
import SwiftUI
import ActivityKit

/// النشاط المباشر لمؤقت الدراسة على شاشة القفل: المرحلة، والعدّ التنازلي، وشريط التقدّم.
struct TimerLiveActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: HamishTimerAttributes.self) { ctx in
            TimerActivityView(st: ctx.state, en: ctx.attributes.english, lang: ctx.attributes.lang)
                .padding(16)
                .activityBackgroundTint(Color(red: 0.07, green: 0.14, blue: 0.25))
                .activitySystemActionForegroundColor(.white)
                .widgetURL(URL(string: "hamish://open"))
        } dynamicIsland: { ctx in
            // iPad بلا جزيرة ديناميكية، لكن الواجهة مطلوبة
            DynamicIsland {
                DynamicIslandExpandedRegion(.center) {
                    TimerActivityView(st: ctx.state, en: ctx.attributes.english, lang: ctx.attributes.lang)
                }
            } compactLeading: {
                Image(systemName: ctx.state.study ? "book.fill" : "cup.and.saucer.fill")
            } compactTrailing: {
                TimerCountdown(st: ctx.state).frame(width: 48)
            } minimal: {
                Image(systemName: "timer")
            }
        }
    }
}

private func phaseColor(_ st: HamishTimerAttributes.ContentState) -> Color {
    st.paused ? Color(white: 0.7) : st.study ? Color(red: 0.98, green: 0.62, blue: 0.2) : Color(red: 0.3, green: 0.8, blue: 0.55)
}

struct TimerCountdown: View {
    let st: HamishTimerAttributes.ContentState
    var body: some View {
        if st.paused {
            Text(String(format: "%d:%02d", st.leftSec / 60, st.leftSec % 60))
        } else {
            Text(timerInterval: Date()...max(Date(), st.endsAt), countsDown: true)
        }
    }
}

struct TimerActivityView: View {
    let st: HamishTimerAttributes.ContentState
    let en: Bool
    var lang: String? = nil
    private func L(_ ar: String, _ en2: LText) -> String {
        guard en else { return ar }
        I18n.lang = lang.flatMap(AppLang.init) ?? .en
        return I18n.text(en2)
    }

    var body: some View {
        HStack(spacing: 14) {
            Image(systemName: st.study ? "book.fill" : "cup.and.saucer.fill")
                .font(.system(size: 22, weight: .bold))
                .foregroundStyle(phaseColor(st))
                .frame(width: 44, height: 44)
                .background(Circle().fill(phaseColor(st).opacity(0.18)))
            VStack(alignment: .leading, spacing: 6) {
                HStack {
                    Text(st.paused ? L("متوقف مؤقتًا", "Paused") : st.study ? L("جلسة دراسة \(st.session)", "Study session \(st.session)") : L("راحة", "Break"))
                        .font(.system(size: 15, weight: .bold))
                        .foregroundStyle(.white)
                    if !st.subject.isEmpty {
                        Text("· " + st.subject).font(.system(size: 13)).foregroundStyle(.white.opacity(0.7)).lineLimit(1)
                    }
                    Spacer(minLength: 8)
                    TimerCountdown(st: st)
                        .font(.system(size: 24, weight: .bold).monospacedDigit())
                        .foregroundStyle(.white)
                        .multilineTextAlignment(.trailing)
                        .frame(maxWidth: 110, alignment: .trailing)
                }
                if st.paused || st.totalSec <= 0 {
                    ProgressView(value: Double(max(0, st.totalSec - st.leftSec)), total: Double(max(1, st.totalSec)))
                        .tint(phaseColor(st))
                } else {
                    ProgressView(timerInterval: st.endsAt.addingTimeInterval(-Double(st.totalSec))...st.endsAt, countsDown: false) { EmptyView() } currentValueLabel: { EmptyView() }
                        .tint(phaseColor(st))
                }
            }
        }
        .environment(\.layoutDirection, en ? .leftToRight : .rightToLeft)
    }
}
