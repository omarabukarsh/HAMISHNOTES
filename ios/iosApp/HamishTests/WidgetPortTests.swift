import XCTest
@testable import Hamish

/// اختبارات المرحلة 6: بيانات الأدوات الجديدة.
final class WidgetPortTests: XCTestCase {
    private var saved: [String: Int64] = [:]
    override func setUp() { saved = AppController.shared.stats }
    override func tearDown() { AppController.shared.stats = saved }

    private func day(_ k: Int) -> String {
        AppController.dayKey(Calendar.current.date(byAdding: .day, value: -k, to: Date())!)
    }

    func testStreakCountsConsecutiveDays() {
        let c = AppController.shared
        c.stats = [day(0): 60_000, day(1): 60_000, day(2): 60_000, day(4): 60_000]
        XCTAssertEqual(WidgetBridge.streak(c), 3)
    }

    func testStreakStartsYesterdayWhenNotStudiedToday() {
        let c = AppController.shared
        c.stats = [day(1): 60_000, day(2): 60_000]
        XCTAssertEqual(WidgetBridge.streak(c), 2)
        c.stats = [:]
        XCTAssertEqual(WidgetBridge.streak(c), 0)
    }
}
