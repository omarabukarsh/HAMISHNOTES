import SwiftUI
import XCTest
@testable import Hamish

/// ساعة الامتحان وألوان المجلدات والأحجام.
@MainActor final class TenEditsTests: XCTestCase {
    private let app = AppController.shared
    private var saved: ([String], [String], [String: Int], [String: Int], AppLang)!

    override func setUp() async throws { saved = (app.folders, app.sections, app.examDates, app.examTimes, I18n.lang) }

    override func tearDown() async throws {
        app.folders = saved.0
        app.sections = saved.1
        app.examDates = saved.2
        app.examTimes = saved.3
        I18n.lang = saved.4
        app.saveFolders()
    }

    // MARK: ساعة الامتحان

    private let zone = TimeZone(identifier: "Asia/Riyadh")!
    private func at(_ s: String) -> Date {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = zone
        f.dateFormat = "yyyy-MM-dd HH:mm"
        return f.date(from: s)!
    }
    /// 5 يناير 2027
    private let day = 20823

    func testCountdown() {
        func left(_ now: String, _ m: Int? = 14 * 60) -> ExamLeft? { ExamClock.left(day: day, minute: m, now: at(now), zone: zone) }
        XCTAssertEqual(ExamClock.moment(day: day, minute: 14 * 60, zone: zone), at("2027-01-05 14:00"))
        // تنقص الأيام عند ساعة الامتحان
        XCTAssertEqual(left("2026-12-31 14:00"), .days(5))
        XCTAssertEqual(left("2026-12-31 14:01"), .days(4, 23))
        XCTAssertEqual(left("2027-01-04 14:00"), .days(1))
        XCTAssertEqual(left("2027-01-04 14:01"), .hours(23, 59))
        XCTAssertEqual(left("2027-01-05 09:30"), .hours(4, 30))
        XCTAssertEqual(left("2027-01-05 13:00"), .hours(1))
        XCTAssertEqual(left("2027-01-05 13:35"), .minutes(25))
        XCTAssertEqual(left("2027-01-05 14:00"), .done)
        XCTAssertEqual(left("2027-01-05 23:59"), .done)
        XCTAssertNil(left("2027-01-06 00:00"))
        // بلا ساعة: عند منتصف الليل كما كانت
        XCTAssertEqual(left("2026-12-31 23:59", nil), .days(5))
        XCTAssertEqual(left("2027-01-01 00:00", nil), .days(4))
        XCTAssertEqual(left("2027-01-04 08:00", nil), .tomorrow)
        XCTAssertEqual(left("2027-01-05 23:59", nil), .today)
        XCTAssertNil(left("2027-01-06 00:00", nil))
    }

    func testBadgeAndTime() {
        I18n.lang = .en
        XCTAssertEqual([ExamLeft.days(5), .tomorrow, .hours(4), .minutes(25), .today, .done].map { ExamClock.badge($0, true) }, ["5d", "1d", "4h", "25m", "Today", "Done"])
        XCTAssertEqual(ExamClock.sentence(.days(5), true), "Exam in 5 days")
        XCTAssertEqual(ExamClock.sentence(.days(1), true), "Exam in 1 day")
        XCTAssertEqual(ExamClock.named("CS313", .hours(4), true), "CS313 exam in 4 h")
        // في زر الموضوع: أيام وساعات معًا، وفي آخر يوم ساعات ودقائق. الشارة تبقى قصيرة
        XCTAssertEqual(ExamClock.sentence(.days(4, 8), true), "Exam in 4 days 8 h")
        XCTAssertEqual(ExamClock.sentence(.days(1, 3), true), "Exam in 1 day 3 h")
        XCTAssertEqual(ExamClock.sentence(.hours(5, 20), true), "Exam in 5 h 20 min")
        XCTAssertEqual(ExamClock.badge(.days(4, 8), true), "4d")
        XCTAssertEqual(ExamClock.badge(.hours(5, 20), true), "5h")
        I18n.lang = .ar
        XCTAssertEqual(ExamClock.sentence(.days(4, 8), false), "الامتحان بعد 4 أيام و8 س")
        XCTAssertEqual(ExamClock.sentence(.days(2), false), "الامتحان بعد يومين")
        XCTAssertEqual(ExamClock.sentence(.hours(5, 20), false), "الامتحان بعد 5 س و20 د")
        I18n.lang = .en
        XCTAssertEqual(ExamClock.timeText(14 * 60, hour12: false), "14:00")
        XCTAssertEqual(ExamClock.timeText(9 * 60 + 5, hour12: false), "09:05")
        XCTAssertEqual(ExamClock.timeText(14 * 60 + 5, hour12: true), "2:05 PM")
        XCTAssertEqual(ExamClock.timeText(0, hour12: true), "12:00 AM")
    }

    func testWidgetExams() {
        let a = WExam(subject: "A", day: day, minute: 9 * 60, long: "L", short: "S")
        let b = WExam(subject: "B", day: day, minute: 14 * 60, long: "L", short: "S")
        let c = WExam(subject: "C", day: day + 2, minute: nil, long: "L", short: "S")
        XCTAssertEqual(WExam(a.raw), a)
        XCTAssertEqual(WExam(c.raw), c)
        XCTAssertNil(WExam(["x"]))
        func now(_ s: String) -> Date { at(s).addingTimeInterval(TimeInterval(zone.secondsFromGMT() - TimeZone.current.secondsFromGMT())) }
        XCTAssertEqual(WExam.nearest([c, b, a], now: now("2027-01-05 08:00"))?.0.subject, "A")
        XCTAssertEqual(WExam.nearest([a, b, c], now: now("2027-01-05 10:00"))?.0.subject, "B")
        XCTAssertEqual(WExam.nearest([a, b, c], now: now("2027-01-05 15:00"))?.0.subject, "C")
        XCTAssertEqual(WExam.nearest([a], now: now("2027-01-05 15:00"))?.1, .done)
        XCTAssertNil(WExam.nearest([a], now: now("2027-01-06 01:00")))
        // الأداة تتحدث عند ساعة الامتحان نفسها
        XCTAssertTrue(ExamClock.changes(day: day, minute: 14 * 60, now: at("2027-01-05 09:30"), zone: zone).contains(at("2027-01-05 14:00")))
    }

    func testMonthGrid() {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = zone
        cal.firstWeekday = 1
        let cells = ExamMonth.cells(at("2027-01-20 10:00"), cal)
        // 1 يناير 2027 جمعة
        XCTAssertEqual(cells.prefix(5).compactMap { $0 }.count, 0)
        XCTAssertEqual(cells.count, 36)
        XCTAssertEqual(cells[5], at("2027-01-01 00:00"))
    }

    func testExamFollowsFolder() {
        let n = "ZZE-\(UUID().uuidString.prefix(6))"
        app.addFolder(n)
        let d = Date().addingTimeInterval(5 * 86400)
        app.setExamDate(n, d, minute: 840)
        app.renameFolder(n, n + "x")
        XCTAssertEqual(app.examTimes[n + "x"], 840)
        XCTAssertNil(app.examTimes[n])
        app.setExamDate(n + "x", d)
        XCTAssertNil(app.examTimes[n + "x"])
        app.setExamDate(n + "x", d, minute: 60)
        app.deleteFolder(n + "x")
        XCTAssertNil(app.examTimes[n + "x"])
        XCTAssertNil(app.examDates[n + "x"])
    }

    /// موعد الامتحان في ملف المشاركة: رقم اليوم كما في أندرويد، والملفات القديمة بالمللي ثانية.
    func testExamInPackage() {
        XCTAssertEqual(AppController.civilDay(SubjectPackage.examDay(NSNumber(value: day))), day)
        let ms = AppController.date(civilDay: day).timeIntervalSince1970 * 1000
        XCTAssertEqual(AppController.civilDay(SubjectPackage.examDay(NSNumber(value: Int64(ms)))), day)
    }

    // MARK: ألوان المجلدات

    func testFolderColors() {
        let r = "ZZC-\(UUID().uuidString.prefix(6))"
        app.addFolder(r, color: .green)
        app.addSection(r, "A")
        app.addSection(r + "/A", "B")
        app.setFolderColor(r + "/A/B", .red)
        XCTAssertEqual(app.folderColor(r), .green)
        XCTAssertEqual(app.folderColor(r + "/A"), .blue)
        // التسمية والنقل: اللون مع مجلده وما تحته
        app.renameFolder(r, r + "x")
        XCTAssertEqual(app.folderColor(r + "x"), .green)
        XCTAssertEqual(app.folderColor(r + "x/A/B"), .red)
        XCTAssertNil(app.folderColors[r])
        app.moveFolder(r + "x/A/B", r + "x")
        XCTAssertEqual(app.folderColor(r + "x/B"), .red)
        XCTAssertNil(app.folderColors[r + "x/A/B"])
        // حذف مجلد داخلي: لونه لا ينتقل إلى أبيه
        app.setFolderColor(r + "x/A", .pink)
        app.deleteFolder(r + "x/A")
        XCTAssertEqual(app.folderColor(r + "x"), .green)
        // الأزرق هو الأصل ولا يُحفظ
        app.setFolderColor(r + "x", .blue)
        XCTAssertNil(app.folderColors[r + "x"])
        app.setFolderColor(r + "x", .teal)
        XCTAssertEqual((UserDefaults.standard.dictionary(forKey: "folder_colors") as? [String: String])?[r + "x"], "TEAL")
        app.deleteFolder(r + "x")
        XCTAssertFalse(app.folderColors.keys.contains { $0.hasPrefix(r) })
    }

    // MARK: الأحجام

    func testLibraryColumns() {
        let a = LibrarySizes.grid(width: 1000, minimum: 176, scale: 1)
        XCTAssertEqual(a.columns, 5)
        XCTAssertEqual(a.item * 5 + 48, 1000, accuracy: 0.5)
        XCTAssertGreaterThan(LibrarySizes.grid(width: 1000, minimum: 176, scale: 0.8).columns, 5)
        XCTAssertLessThan(LibrarySizes.grid(width: 1000, minimum: 176, scale: 1.3).columns, 5)
        for s in stride(from: CGFloat(0.8), through: 1.3, by: 0.05) {
            let g = LibrarySizes.grid(width: 900, minimum: 176, scale: s)
            XCTAssertLessThanOrEqual(g.item * CGFloat(g.columns) + 12 * CGFloat(g.columns - 1), 901, "\(s)")
        }
        XCTAssertEqual(LibrarySizes.grid(width: 100, minimum: 176, scale: 1.3).columns, 1)
    }

    /// الشريط المكبَّر يملأ العرض نفسه وارتفاعه بالمقياس.
    func testScaledBar() {
        for s in [CGFloat(0.8), 1, 1.3] {
            let h = UIHostingController(rootView: Color.red.frame(maxWidth: .infinity).frame(height: 48).barScaled(s))
            let size = h.sizeThatFits(in: CGSize(width: 1000, height: 600))
            XCTAssertEqual(size.width, 1000, accuracy: 0.5)
            XCTAssertEqual(size.height, 48 * s, accuracy: 0.5)
        }
    }

    /// كل الأشرطة العائمة بارتفاع واحد.
    func testBarHeights() {
        let bar = HStack(spacing: 0) { TBtn(selected: true, action: {}) { PhIcon("ph_pen_fill", .black, 22) }; ToolbarSep() }
        XCTAssertEqual(UIHostingController(rootView: bar).sizeThatFits(in: CGSize(width: 500, height: 500)).height, 48, accuracy: 0.5)
        XCTAssertEqual(HomeTab.height, 48)
        // تكبير الأيقونات لا يغيّر الارتفاع
        XCTAssertEqual(UIHostingController(rootView: bar.environment(\.toolIconScale, 1.3).environment(\.chromeScale, 1.14)).sizeThatFits(in: CGSize(width: 500, height: 500)).height, 48, accuracy: 0.5)
    }
}
