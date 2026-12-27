import SwiftUI
import XCTest
@testable import Hamish

/// الشاشة المقسومة: شريط واحد يعمل على آخر مستند لُمس، والصورة تُنسخ بين المستندين؛ ونافذة اختيار المستند؛ والجولة للجديد فقط.
@MainActor final class SplitAndTourTests: XCTestCase {
    private let app = AppController.shared
    private var made: [String] = []
    private var was = true

    override func setUp() async throws {
        was = app.openAsTabs
        app.openAsTabs = true
    }

    override func tearDown() async throws {
        app.closeSplit()
        app.focusMode = false
        app.readOnly = false
        app.tabs.map { $0.id }.filter { made.contains($0) }.forEach { app.closeTab($0) }
        app.openAsTabs = was
        app.library.removeAll { made.contains($0.id) }
        made.forEach { app.repo.delete($0) }
        app.saveLibrary()
    }

    private func note(_ name: String) throws -> DocEntry {
        let e = try XCTUnwrap(app.repo.createNote(name: name, choice: PaperChoice(kind: "lined", color: 0xFFFFFFFF, size: "a4", landscape: false), folder: ""))
        app.library.append(e)
        made.append(e.id)
        return e
    }

    private func open() throws -> (DocSession, DocSession) {
        let a = try note("SP-a"), b = try note("SP-b")
        app.openDocument(a.id)
        app.openSplit(b.id)
        return (try XCTUnwrap(app.session(a.id)), try XCTUnwrap(app.session(b.id)))
    }

    func testToolbarFollowsTheTouchedDocumentWithoutChangingTheTab() throws {
        let (a, b) = try open()
        XCTAssertEqual(app.focusId, a.id)
        XCTAssertEqual(app.visibleSessions.map { $0.id }, [a.id, b.id])
        a.drawerOpen = true
        a.insertBarOpen = true
        a.trayMode = "stickers"
        app.focusSplit(b.id)
        XCTAssertEqual(app.focusId, b.id)
        XCTAssertEqual(app.activeId, a.id, "لمس الصفحة الثانية لا يبدّل التبويب")
        XCTAssertTrue(b.drawerOpen && b.insertBarOpen && b.trayMode == "stickers", "لوحات الشريط تنتقل كما هي")
        XCTAssertFalse(a.drawerOpen || a.insertBarOpen || a.trayMode != nil)
        XCTAssertTrue(app.trayShown)
        // مستند غير ظاهر لا يأخذ الشريط
        app.focusSplit("none")
        XCTAssertEqual(app.focusId, b.id)
        // الإغلاق يعيد الشريط للأول
        app.closeSplit()
        XCTAssertEqual(app.focusId, a.id)
        XCTAssertTrue(a.drawerOpen)
    }

    func testTouchMovesTheToolbarOnlyAfterLifting() async throws {
        let (a, b) = try open()
        SplitTouch.began(b.id)
        XCTAssertEqual(app.focusId, a.id, "أثناء اللمس لا يتغير شيء")
        SplitTouch.ended()
        try await Task.sleep(nanoseconds: 100_000_000)
        XCTAssertEqual(app.focusId, b.id)
    }

    func testReadOnlyShowsTheTouchedDocumentAndClosesTheTray() throws {
        let (_, b) = try open()
        app.focusSplit(b.id)
        b.trayMode = "photos"
        app.toggleReadOnly()
        XCTAssertNil(b.trayMode)
        XCTAssertEqual(app.visibleSessions.map { $0.id }, [b.id])
        app.toggleReadOnly()
        XCTAssertEqual(app.visibleSessions.count, 2)
    }

    func testImageIsCopiedToTheOtherDocument() throws {
        let (a, b) = try open()
        let img = UIGraphicsImageRenderer(size: CGSize(width: 40, height: 20)).image { $0.fill(CGRect(x: 0, y: 0, width: 40, height: 20)) }
        a.insertImage(img, page: 0, at: CGPoint(x: 200, y: 200))
        let im = try XCTUnwrap(a.data.images.last)
        let id = try XCTUnwrap(a.copyImage(im, to: b, page: 0, at: CGPoint(x: 250, y: 300)))
        let c = try XCTUnwrap(b.data.images.first { $0.id == id })
        XCTAssertEqual(a.data.images, [im], "الأصلية تبقى كما هي")
        XCTAssertNotNil(b.image(for: c), "ملف الصورة في المستند الثاني")
        XCTAssertEqual(c.w / b.pageSize(0).width, im.w / a.pageSize(0).width, accuracy: 0.001)
        XCTAssertEqual(c.x + c.w / 2, 250, accuracy: 0.5)
        XCTAssertEqual(c.page, b.pageId(0))
        // التراجع على المستند الثاني وحده
        b.undo()
        XCTAssertFalse(b.data.images.contains { $0.id == id })
        XCTAssertEqual(a.data.images.count, 1)
    }

    func testSplitPickerListAndSearch() {
        func doc(_ id: String, _ name: String, _ folder: String, _ t: Int64, map: Bool = false, locked: Bool = false) -> DocEntry {
            var e = DocEntry(id: id, name: name, addedAt: t)
            e.folder = folder
            e.isMap = map
            e.locked = locked
            return e
        }
        let all = [doc("1", "Lecture 6", "Chemistry", 10), doc("2", "Lecture 7", "Chemistry/Lab", 20), doc("3", "Plan", "", 30),
                   doc("4", "Map", "", 40, map: true), doc("5", "Secret", "", 50, locked: true), doc("6", "Open", "", 60)]
        func ids(_ q: String, unlocked: Set<String> = []) -> [String] { SplitPickerSheet.matches(all, current: "6", unlocked: unlocked, query: q).map { $0.id } }
        XCTAssertEqual(ids(""), ["3", "2", "1"])
        XCTAssertEqual(ids(" chem "), ["2", "1"])
        XCTAssertEqual(ids("lab"), ["2"])
        XCTAssertEqual(ids("PLAN"), ["3"])
        XCTAssertEqual(ids("zzz"), [])
        XCTAssertEqual(ids("secret", unlocked: ["5"]), ["5"])
    }

    func testTourIsForNewUsersOnly() throws {
        func left(_ set: (UserDefaults) -> Void, library: Bool = false) throws -> Int {
            let n = "tour-test-" + UUID().uuidString
            let p = try XCTUnwrap(UserDefaults(suiteName: n))
            defer { p.removePersistentDomain(forName: n) }
            set(p)
            AppTour.decide(p, hasLibrary: library)
            // القرار مرة واحدة: لا يتغير بعد أن يحفظ التطبيق إعداداته
            let first = p.integer(forKey: "tour_left")
            p.set("en", forKey: "app_lang")
            AppTour.decide(p, hasLibrary: true)
            XCTAssertEqual(p.integer(forKey: "tour_left"), first)
            return first
        }
        XCTAssertEqual(try left { _ in }, 3)
        XCTAssertEqual(try left({ _ in }, library: true), 0, "من عنده مكتبة")
        XCTAssertEqual(try left { $0.set("ar", forKey: "app_lang") }, 0)
        XCTAssertEqual(try left { $0.set(true, forKey: "login_seen") }, 0)
    }
}
