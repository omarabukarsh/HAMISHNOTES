import XCTest
@testable import Hamish

/// اختبارات المرحلة 2 من نقل إضافات أندرويد: خيارات مؤقت الدراسة ووقت التركيز ونافذة المؤقت.
final class TimerPortTests: XCTestCase {

    // MARK: المدد

    func testPresetsMatchAndroid() {
        XCTAssertEqual(AppController.pomoPresets.map { [$0.study, $0.rest] }, [[25, 5], [45, 10], [50, 10], [90, 15]])
    }

    func testCustomDurationIsClamped() {
        XCTAssertEqual(AppController.clampPomo(study: 2, rest: 0), PomoPreset(study: 5, rest: 1))
        XCTAssertEqual(AppController.clampPomo(study: 500, rest: 99), PomoPreset(study: 180, rest: 60))
        XCTAssertEqual(AppController.clampPomo(study: 40, rest: 8), PomoPreset(study: 40, rest: 8))
    }

    func testLongBreakEveryFourthSession() {
        XCTAssertEqual(AppController.breakFor(session: 1, longBreak: true, breakMin: 5), 5)
        XCTAssertEqual(AppController.breakFor(session: 4, longBreak: true, breakMin: 5), 15)
        XCTAssertEqual(AppController.breakFor(session: 8, longBreak: true, breakMin: 5), 15)
        XCTAssertEqual(AppController.breakFor(session: 4, longBreak: false, breakMin: 5), 5)
    }

    // MARK: دورة المؤقت

    func testStartSkipPauseStop() {
        let app = AppController.shared
        let oldStudy = app.studyMin, oldBreak = app.breakMin, oldLong = app.pomoLongBreak
        defer {
            app.stopPomodoro()
            app.setPomodoro(study: oldStudy, rest: oldBreak)
            app.setPomoOption("pomo_long", oldLong)
        }
        app.setPomodoro(study: 25, rest: 5)
        app.setPomoOption("pomo_long", true)
        app.startPomodoro()
        XCTAssertEqual(app.pomoPhase, 1)
        XCTAssertTrue(app.focusRunning)
        XCTAssertEqual(app.pomoPhaseMin, 25)
        app.pausePomodoro()
        XCTAssertTrue(app.pomoPaused)
        XCTAssertFalse(app.focusRunning, "الإيقاف المؤقت يوقف حساب التركيز")
        app.resumePomodoro()
        XCTAssertFalse(app.pomoPaused)
        // تخطّي ثلاث جلسات دراسة وراحاتها: الرابعة تليها راحة طويلة
        for _ in 0..<3 { app.skipPomodoroPhase(); app.skipPomodoroPhase() }
        XCTAssertEqual(app.pomoPhase, 1)
        XCTAssertEqual(app.pomoSession, 4)
        app.skipPomodoroPhase()
        XCTAssertEqual(app.pomoPhase, 2)
        XCTAssertEqual(app.pomoBreakNow, 15)
        XCTAssertEqual(app.pomoPhaseMin, 15)
        app.stopPomodoro()
        XCTAssertEqual(app.pomoPhase, 0)
    }

    func testFocusBySubjectReadsOnlyFocusKeysOfGivenDays() {
        let app = AppController.shared
        let old = app.stats
        defer { app.stats = old }
        app.stats = ["focus|2026-01-02|Bio": 60_000, "focus|2026-01-03|Bio": 30_000,
                     "focus|2026-01-02|": 10_000, "focus|2025-12-31|Bio": 99_000,
                     "2026-01-02": 500_000, "pomo|2026-01-02": 3]
        let r = app.focusBySubject(days: ["2026-01-02", "2026-01-03"])
        XCTAssertEqual(r["Bio"], 90_000)
        XCTAssertEqual(r[""], 10_000)
        XCTAssertEqual(r.count, 2)
    }

    // MARK: نافذة المؤقت

    func testDropNearEdgeFolds() {
        let area = CGSize(width: 1000, height: 800)
        let size = CGSize(width: 290, height: 200)
        let left = TimerSnap.drop(finger: CGPoint(x: 20, y: 300), pos: CGPoint(x: 0, y: 250), size: size, area: area)
        XCTAssertTrue(left.fold)
        XCTAssertEqual(left.x, 0)
        XCTAssertEqual(left.y, 280)
        let right = TimerSnap.drop(finger: CGPoint(x: 990, y: 10), pos: CGPoint(x: 700, y: 0), size: size, area: area)
        XCTAssertTrue(right.fold)
        XCTAssertEqual(right.x, 1000, "تُضبط على عرض الشريحة بعد الطيّ")
        XCTAssertEqual(right.y, 0)
    }

    func testDropAwayFromEdgeSnapsToNearestSide() {
        let area = CGSize(width: 1000, height: 800)
        let size = CGSize(width: 290, height: 200)
        let l = TimerSnap.drop(finger: CGPoint(x: 300, y: 400), pos: CGPoint(x: 200, y: 700), size: size, area: area)
        XCTAssertFalse(l.fold)
        XCTAssertEqual(l.x, 16)
        XCTAssertEqual(l.y, 600, "تبقى كاملة داخل المساحة")
        let r = TimerSnap.drop(finger: CGPoint(x: 700, y: 400), pos: CGPoint(x: 600, y: 100), size: size, area: area)
        XCTAssertEqual(r.x, 1000 - 290 - 16)
        XCTAssertEqual(r.y, 100)
    }

    func testEdgeShrink() {
        XCTAssertEqual(TimerSnap.shrink(fingerX: 500, width: 1000), 1)
        XCTAssertEqual(TimerSnap.shrink(fingerX: 36, width: 1000), 0.8, accuracy: 0.0001)
        XCTAssertEqual(TimerSnap.shrink(fingerX: 990, width: 1000), 0.8, accuracy: 0.0001)
        let mid = TimerSnap.shrink(fingerX: 93, width: 1000)
        XCTAssertTrue(mid > 0.8 && mid < 1)
    }
}
