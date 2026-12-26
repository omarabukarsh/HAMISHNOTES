import Foundation
import ActivityKit

/// يبدأ النشاط المباشر للمؤقت ويحدّثه وينهيه حسب حالة المؤقت في AppController.
enum TimerActivity {
    static func state(_ a: AppController) -> HamishTimerAttributes.ContentState {
        HamishTimerAttributes.ContentState(
            study: a.pomoPhase == 1, paused: a.pomoPaused,
            endsAt: Date(timeIntervalSince1970: Double(a.pomoPaused ? nowMs() + a.pomoLeftMs : a.pomoEndsAtMs) / 1000),
            leftSec: Int(a.pomoLeftMs / 1000), totalSec: a.pomoPhaseMin * 60,
            session: a.pomoSession, subject: a.pomoSubject)
    }

    static func sync(_ a: AppController) {
        guard a.pomoPhase != 0 else { endAll(); return }
        guard ActivityAuthorizationInfo().areActivitiesEnabled else { return }
        let content = ActivityContent(state: state(a), staleDate: nil)
        if let act = Activity<HamishTimerAttributes>.activities.first {
            Task { await act.update(content) }
        } else {
            _ = try? Activity.request(attributes: HamishTimerAttributes(english: I18n.english, lang: I18n.lang.rawValue), content: content, pushType: nil)
        }
    }

    static func endAll() {
        for act in Activity<HamishTimerAttributes>.activities {
            Task { await act.end(nil, dismissalPolicy: .immediate) }
        }
    }
}
