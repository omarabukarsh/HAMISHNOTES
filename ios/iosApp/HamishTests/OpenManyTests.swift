import SwiftUI
import XCTest
@testable import Hamish

/// «فتح» لمجموعة مستندات، والتبويبات التي لم تُحمَّل بعد، والتذكير بأقرب امتحان، وشكل آخر تبويب.
@MainActor final class OpenManyTests: XCTestCase {
    private let app = AppController.shared
    private var made: [String] = []
    private var was = true
    private var lang = AppLang.en

    override func setUp() async throws {
        was = app.openAsTabs
        lang = I18n.lang
        app.openAsTabs = true
    }

    override func tearDown() async throws {
        app.activate(nil)
        made.forEach { app.closeTab($0) }
        app.library.removeAll { made.contains($0.id) }
        made.forEach { app.repo.delete($0) }
        app.openAsTabs = was
        app.saveLibrary()
        I18n.lang = lang
    }

    private func note(_ name: String, folder: String = "") throws -> DocEntry {
        let e = try XCTUnwrap(app.repo.createNote(name: name, choice: PaperChoice(kind: "lined", color: 0xFFFFFFFF, size: "a4", landscape: false), folder: folder))
        app.library.append(e)
        made.append(e.id)
        return e
    }
    private var shown: [String] { app.strip.map(\.id).filter { made.contains($0) } }
    private var loaded: Set<String> { Set(app.tabs.map(\.id)).intersection(made) }

    func testOnlyFirstLoads() throws {
        let d = try (0..<12).map { try note("OM-\($0)") }.map(\.id)
        app.openDocument(d[5], activate: false)
        app.openAll(d)
        XCTAssertEqual(app.activeId, d[0])
        // المفتوح من قبل يبقى في مكانه ولا يتكرر
        XCTAssertEqual(shown, [d[5]] + d.filter { $0 != d[5] })
        XCTAssertEqual(loaded, [d[0], d[5]])
        // يُحمَّل عند ضغط تبويبه، ومكانه لا يتغير
        app.activate(d[7])
        XCTAssertEqual(app.activeId, d[7])
        XCTAssertEqual(loaded, [d[0], d[5], d[7]])
        XCTAssertEqual(shown, [d[5]] + d.filter { $0 != d[5] })
        // إغلاق منتظر، وإغلاق المعروض يفتح جاره
        app.closeTab(d[8])
        XCTAssertFalse(shown.contains(d[8]))
        XCTAssertEqual(app.activeId, d[7])
        app.closeTab(d[7])
        XCTAssertEqual(app.activeId, d[6])
        XCTAssertTrue(loaded.contains(d[6]))
        // التحريك يشمل المنتظر
        let all = app.strip.map(\.id), i = try XCTUnwrap(all.firstIndex(of: d[11]))
        app.moveTab(from: i, to: i - 1)
        XCTAssertEqual(shown.suffix(2), [d[11], d[10]])
        // الاسم الجديد يظهر على تبويب لم يُحمَّل
        app.rename(d[10], "OM-new")
        XCTAssertEqual(app.strip.first { $0.id == d[10] }?.title, "OM-new")
        // المحفوظ: الترتيب كله وما لم يُحمَّل
        XCTAssertEqual((UserDefaults.standard.stringArray(forKey: "open_tabs") ?? []).filter { made.contains($0) }, shown)
        XCTAssertEqual(Set(UserDefaults.standard.stringArray(forKey: "waiting_tabs") ?? []), Set(app.waitingTabs))
    }

    func testTabsOffAndLocked() throws {
        let d = try (0..<3).map { try note("OL-\($0)") }.map(\.id)
        app.openAsTabs = false
        app.openAll([d[0]])
        XCTAssertFalse(app.openAsTabs, "مستند واحد لا يشغّل التبويبات")
        app.update(d[1]) { $0.locked = true }
        app.openAll(d)
        XCTAssertTrue(app.openAsTabs)
        XCTAssertEqual(shown, [d[0], d[2]])
        // الإيقاف يغلق المنتظر أيضًا
        app.openAsTabs = false
        XCTAssertEqual(shown, [d[0]])
    }

    func testPlan() throws {
        let f = "ZZO-\(UUID().uuidString.prefix(5))"
        let a = try note("PA", folder: f), b = try note("PB", folder: f + "/in"), c = try note("PC")
        func plan(_ folders: [String], _ docs: [DocEntry]) -> OpenPlan { OpenPlan(folders: folders, docs: docs, library: app.library, unlocked: [], sort: { $0 }) }
        XCTAssertEqual(plan([f], [c]).ids, [a.id, b.id, c.id])
        XCTAssertTrue(plan([f], []).asks(tabs: true))
        XCTAssertFalse(plan([], [a, c]).asks(tabs: true))
        XCTAssertTrue(plan([], [a, c]).asks(tabs: false))
        XCTAssertFalse(plan([], [c]).asks(tabs: false), "مستند واحد بلا سؤال")
        XCTAssertFalse(plan([f + "/in"], []).asks(tabs: false), "مجلد فيه مستند واحد بلا سؤال")
        XCTAssertTrue(plan(["ZZ-none"], []).ids.isEmpty)
        app.update(a.id) { $0.locked = true }
        let p = plan([f], [])
        XCTAssertEqual(p.ids, [b.id])
        XCTAssertEqual(p.locked, 1)
        XCTAssertTrue(p.asks(tabs: true), "عدد المقفلة يُذكر")
        let many = (0..<11).map { i -> DocEntry in var e = c; e.id = "m\(i)"; return e }
        XCTAssertTrue(plan([], many).asks(tabs: true))
        XCTAssertFalse(plan([], Array(many.prefix(10))).asks(tabs: true))
    }

    // MARK: التذكير

    func testReminder() {
        I18n.lang = .en
        let zone = TimeZone(identifier: "Asia/Riyadh")!
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX"); f.timeZone = zone; f.dateFormat = "yyyy-MM-dd HH:mm"
        func at(_ s: String) -> Date { f.date(from: s)! }
        // 5 يناير 2027
        let day = 20823
        let ph = WExam(subject: "Pharma", day: day, minute: 14 * 60, long: "", short: ""), an = WExam(subject: "Anatomy", day: day + 3, minute: nil, long: "", short: "")
        let x = ReminderPlan.items([an, ph], minute: 9 * 60, now: at("2027-01-02 10:00"), en: true, zone: zone)
        XCTAssertEqual(x.first?.at, at("2027-01-03 09:00"), "وقت اليوم مضى")
        XCTAssertEqual(x.count, ReminderPlan.days - 1)
        XCTAssertLessThan(ReminderPlan.ids.count, 64)
        let time = ExamClock.timeText(14 * 60)
        XCTAssertEqual(x.prefix(7).map { $0.text.components(separatedBy: " · ") }.map { $0.count == 2 ? $0[0] : "" },
                       ["Pharma exam in 2 days", "Pharma exam tomorrow at \(time)", "Pharma exam today at \(time)", "Anatomy exam in 2 days", "Anatomy exam tomorrow", "Anatomy exam today", ""])
        // التذكير بعد ساعة الامتحان: الامتحان الذي يليه
        let late = ReminderPlan.items([an, ph], minute: 20 * 60, now: at("2027-01-05 10:00"), en: true, zone: zone)
        XCTAssertTrue(late[0].text.hasPrefix("Anatomy exam in 3 days"), late[0].text)
        XCTAssertTrue(ReminderPlan.items([], minute: 540, now: at("2027-01-02 10:00"), en: true, zone: zone).isEmpty)
        XCTAssertTrue(ReminderPlan.items([ph], minute: 540, now: at("2027-02-02 10:00"), en: true, zone: zone).isEmpty)
    }

    // MARK: التبويبات

    func testTabEdge() {
        let r = CGRect(x: 0, y: 0, width: 200, height: 48)
        let whole = TabShape(r: 18).path(in: r).boundingRect
        XCTAssertEqual(whole.minX, -18, accuracy: 0.5)
        XCTAssertEqual(whole.maxX, 218, accuracy: 0.5)
        // سُحب نصفه خارج الشريط: ينتهي عند الطرف بانحنائه نفسه
        let half = TabShape(r: 18, from: -500, to: 100).path(in: r).boundingRect
        XCTAssertEqual(half.maxX, 118, accuracy: 0.5)
        XCTAssertEqual(half.minY, 0, accuracy: 0.5)
        // يكاد يختفي: ينخفض
        XCTAssertGreaterThan(TabShape(r: 18, from: -500, to: 9).path(in: r).boundingRect.minY, 30)
        XCTAssertTrue(TabShape(r: 18, from: -500, to: -1).path(in: r).isEmpty)
    }

    /// الساعة والبطارية بيضاوان فوق الشريط الأزرق.
    func testStatusBarInk() {
        let a = UIHostingController(rootView: Text("a")), b = UIHostingController(rootView: Text("b"))
        StatusBarInk.set(a, .lightContent)
        XCTAssertEqual(a.preferredStatusBarStyle, .lightContent)
        XCTAssertNil(a.childForStatusBarStyle)
        XCTAssertEqual(b.preferredStatusBarStyle, .default)
        StatusBarInk.set(b, .lightContent)
        StatusBarInk.set(a, .default)
        XCTAssertEqual(a.preferredStatusBarStyle, .default)
        XCTAssertEqual(b.preferredStatusBarStyle, .lightContent)
    }

    func testBarHeights() {
        XCTAssertEqual(HomeTab.total(library: false), 56)
        XCTAssertEqual(HomeTab.total(library: true), 47)
    }
}
