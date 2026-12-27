import XCTest
@testable import Hamish

/// اختبارات المرحلة 1 من نقل إضافات أندرويد: البحث العائم وشريط الإدراج وتوسيط الشريط وعلامات النتائج.
final class EditorPortTests: XCTestCase {
    private func session() -> DocSession {
        DocSession(entry: DocEntry(id: "test-\(UUID().uuidString)", name: "test", addedAt: 0))
    }

    // MARK: البحث وشريط الإدراج

    func testSearchTakesInsertBarPlaceAndGivesItBack() {
        let s = session()
        s.insertBarOpen = true
        s.openSearch()
        XCTAssertTrue(s.searchOpen)
        XCTAssertFalse(s.insertBarOpen, "البحث يأخذ مكان شريط الإدراج")
        s.closeSearch()
        XCTAssertFalse(s.searchOpen)
        XCTAssertTrue(s.insertBarOpen, "إغلاق البحث يعيد شريط الإدراج المفتوح قبله")
    }

    func testClosingSearchDoesNotOpenInsertBarThatWasClosed() {
        let s = session()
        s.openSearch()
        s.closeSearch()
        XCTAssertFalse(s.insertBarOpen)
    }

    func testOpeningInsertDuringSearchClosesSearch() {
        let s = session()
        s.insertBarOpen = true
        s.openSearch()
        s.toggleInsert()
        XCTAssertFalse(s.searchOpen, "فتح الإدراج أثناء البحث يغلق البحث")
        XCTAssertTrue(s.insertBarOpen)
        s.toggleInsert()
        XCTAssertFalse(s.insertBarOpen, "السهم يغلقه مرة ثانية (لا يُعاد فتحه مرتين)")
    }

    func testCloseSearchClearsResults() {
        let s = session()
        s.openSearch()
        s.searchQuery = "penicillin"
        s.searchHits = [SearchHit(page: 0, sel: nil, rect: CGRect(x: 0, y: 10, width: 5, height: 5))]
        s.searchIndex = 0
        s.closeSearch()
        XCTAssertTrue(s.searchHits.isEmpty)
        XCTAssertEqual(s.searchQuery, "")
        XCTAssertEqual(s.lastSearched, "")
    }

    func testStepHitWrapsAround() {
        let s = session()
        s.searchHits = (0..<3).map { SearchHit(page: $0, sel: nil, rect: CGRect(x: 0, y: 0, width: 1, height: 1)) }
        s.searchIndex = 2
        s.stepHit(1)
        XCTAssertEqual(s.searchIndex, 0, "بعد آخر نتيجة تعود الأولى")
        s.stepHit(-1)
        XCTAssertEqual(s.searchIndex, 2, "قبل الأولى تأتي الأخيرة")
        s.showHit(7)
        XCTAssertEqual(s.searchIndex, 2, "رقم نتيجة غير موجود لا يغيّر شيئًا")
    }

    func testEmptyQueryIsNotBusy() {
        let s = session()
        s.searchQuery = "   "
        s.runSearch()
        XCTAssertFalse(s.searchBusy)
        XCTAssertTrue(s.searchHits.isEmpty)
    }

    // MARK: علامات النتائج على حافة الصفحة

    func testRailPositionCoversWholeDocument() {
        XCTAssertEqual(DocSession.railPosition(page: 0, fraction: 0, pageCount: 4), 0)
        XCTAssertEqual(DocSession.railPosition(page: 2, fraction: 0.5, pageCount: 4), 0.625, accuracy: 1e-6)
        XCTAssertEqual(DocSession.railPosition(page: 3, fraction: 1, pageCount: 4), 1)
        XCTAssertEqual(DocSession.railPosition(page: 3, fraction: 7, pageCount: 4), 1, "لا تخرج العلامة من الحافة")
        XCTAssertEqual(DocSession.railPosition(page: 1, fraction: 0.5, pageCount: 0), 0, "مستند بلا صفحات")
    }

    // MARK: شريط الأدوات: الأدوات في المنتصف تمامًا

    func testCenteredBarKeepsCenterInTheMiddle() {
        let side = CenteredBarMath.side(180, 120)
        XCTAssertEqual(side, 180, "الطرفان يحجزان عرض الأعرض")
        let cw = CenteredBarMath.centerWidth(total: 1000, side: side, gap: 4)
        XCTAssertEqual(cw, 632)
        // الأوسط يبدأ بعد الطرف الأعرض وينتهي قبل مثله من الجهة الأخرى: منتصفه منتصف الشريط
        XCTAssertEqual(side + 4 + cw / 2, 500)
        XCTAssertEqual(CenteredBarMath.centerWidth(total: 200, side: 180, gap: 4), 0, "لا عرض سالب")
    }

    // MARK: الأدوات

    func testInsertBarHoldsSearchAndNightButNotReadText() {
        XCTAssertTrue(ToolCatalog.insertKeys.contains("search"))
        XCTAssertTrue(ToolCatalog.insertKeys.contains("night"))
        XCTAssertFalse(ToolCatalog.insertKeys.contains("ocr"), "قراءة النص تعمل تلقائيًا عند البحث")
    }

    func testPageNumberZoomAndReadTextAreNoLongerToggles() {
        let optional = Set(ToolCatalog.optional.map { $0.id })
        XCTAssertFalse(optional.contains("nav"), "رقم الصفحة ظاهر دائمًا")
        XCTAssertFalse(optional.contains("zoom"), "كبسولة التكبير تظهر أثناء التكبير")
        XCTAssertFalse(optional.contains("ocr"))
        // ميزاتها باقية، لكنها ليست أدوات في القائمة
        for id in ["nav", "ocr", "readtimer", "zoom", "snap"] { XCTAssertFalse(ToolCatalog.all.contains { $0.id == id }, id) }
    }

    func testToolListOrderAndEveryToolHasItsDrawing() {
        XCTAssertEqual(ToolCatalog.essentials.map { $0.id }, ["pen", "highlighter", "eraser", "laser", "shapes"])
        XCTAssertEqual(ToolCatalog.optional.map { $0.id }, ["bookmark", "timer", "image", "stickers", "lasso", "autofont", "shapetool", "sticky", "tape", "link",
            "record", "split", "zoomwin", "night", "text", "addpage", "search", "export", "undo", "fit", "focus"])
        XCTAssertEqual(ToolCatalog.all.suffix(7).map { $0.id }, ["summary", "presets", "outline", "pages", "translate", "exam", "cards"])
        XCTAssertEqual(ToolCatalog.all.count, 33)
        XCTAssertEqual(ToolScenes.ids, Set(ToolCatalog.all.map { $0.id }))
    }

    @MainActor func testResetKeepsTheReadingTimeChoice() {
        let c = AppController.shared
        let was = (c.hiddenTools, c.toolbarStyle)
        defer { c.hiddenTools = was.0; c.toolbarStyle = was.1 }
        c.setToolVisible("readtimer", true)
        c.resetToolbar()
        XCTAssertTrue(c.toolVisible("readtimer"))
        c.setToolVisible("readtimer", false)
        c.resetToolbar()
        XCTAssertFalse(c.toolVisible("readtimer"))
    }

    func testNearWhiteIsTooLightForPaper() {
        XCTAssertGreaterThan(ColorMath.luminance(0xFFF5F5F5), 0.85)
        XCTAssertLessThan(ColorMath.luminance(0xFF1A2230), 0.85)
    }
}
