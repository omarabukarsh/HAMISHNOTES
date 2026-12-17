import XCTest
@testable import Hamish

/// اختبارات المرحلة 3 من نقل إضافات أندرويد: المجلدات المتداخلة، والنقل برسالة واحدة، ونافذة اختيار المجلد.
final class LibraryPortTests: XCTestCase {
    private var saved: ([String], [String], [String])!

    override func setUp() {
        let app = AppController.shared
        saved = (app.folders, app.sections, app.expandedSubjects)
    }

    override func tearDown() {
        let app = AppController.shared
        app.folders = saved.0
        app.sections = saved.1
        app.expandedSubjects = saved.2
    }

    // MARK: المسارات

    func testPathHelpers() {
        XCTAssertEqual(subjectOf("PH343/Practical/Week 1"), "PH343")
        XCTAssertEqual(parentOf("PH343/Practical/Week 1"), "PH343/Practical")
        XCTAssertEqual(parentOf("PH343"), "")
        XCTAssertEqual(leafOf("PH343/Practical/Week 1"), "Week 1")
        XCTAssertEqual(leafOf("PH343"), "PH343")
        XCTAssertEqual(sectionOf("PH343"), "")
        XCTAssertEqual(depthOf("A/B/C"), 2)
        XCTAssertTrue(inFolder("A/B/C", "A/B"))
        XCTAssertTrue(inFolder("A/B", "A/B"))
        XCTAssertFalse(inFolder("A/BC", "A/B"), "البادئة وحدها لا تكفي")
        XCTAssertEqual(folderLabel("A/B/C"), "A › B › C")
    }

    // MARK: الشجرة

    func testNestedFoldersTreeRenameMoveDelete() {
        let app = AppController.shared
        let root = "ZZTest-\(UUID().uuidString.prefix(6))"
        app.addFolder(root)
        let a = app.addSection(root, "A")!
        let b = app.addSection(a, "B")!
        XCTAssertEqual(b, root + "/A/B")
        XCTAssertEqual(app.childrenOf(root), [a])
        XCTAssertEqual(app.childrenOf(a), [b])
        let tree = app.folderTree()
        XCTAssertLessThan(tree.firstIndex(of: root)!, tree.firstIndex(of: a)!)
        XCTAssertLessThan(tree.firstIndex(of: a)!, tree.firstIndex(of: b)!)

        // إعادة التسمية تنقل ما تحته
        app.renameFolder(a, "A2")
        XCTAssertTrue(app.sections.contains(root + "/A2/B"))
        XCTAssertFalse(app.sections.contains(b))

        // لا يُنقل المجلد إلى داخله أو إلى مكانه نفسه
        XCTAssertFalse(app.canMoveFolder(root + "/A2", root + "/A2/B"))
        XCTAssertFalse(app.canMoveFolder(root + "/A2", root))
        XCTAssertTrue(app.canMoveFolder(root + "/A2/B", root))

        // نقل مجلد ليصبح مادة مستقلة، ثم إعادته
        let leaf = "ZZB-\(UUID().uuidString.prefix(6))"
        app.renameFolder(root + "/A2/B", leaf)
        app.moveFolder(root + "/A2/" + leaf, "")
        XCTAssertTrue(app.folders.contains(leaf))
        app.moveFolder(leaf, root)
        XCTAssertFalse(app.folders.contains(leaf))
        XCTAssertTrue(app.sections.contains(root + "/" + leaf))

        // حذف مجلد داخلي: ما تحته يصعد إلى الأب
        app.addSection(root + "/A2", "C")
        app.deleteFolder(root + "/A2")
        XCTAssertTrue(app.sections.contains(root + "/C"))
        XCTAssertFalse(app.sections.contains { $0.hasPrefix(root + "/A2") })

        app.deleteFolder(root)
        XCTAssertFalse(app.folders.contains(root))
        XCTAssertFalse(app.sections.contains { subjectOf($0) == root })
        app.deleteFolder(leaf)
    }

    func testEnsurePathCreatesAncestors() {
        let app = AppController.shared
        let root = "ZZPath-\(UUID().uuidString.prefix(6))"
        app.ensurePath(root + "/X/Y")
        XCTAssertTrue(app.folders.contains(root))
        XCTAssertTrue(app.sections.contains(root + "/X"))
        XCTAssertTrue(app.sections.contains(root + "/X/Y"))
        app.deleteFolder(root)
    }

    // MARK: رسالة النقل

    func testMoveMessage() {
        I18n.english = false
        XCTAssertEqual(AppController.moveMessage(total: 1, moved: 1, folder: "Bio"), "نُقل المستند إلى «Bio»")
        XCTAssertEqual(AppController.moveMessage(total: 3, moved: 3, folder: "Bio/Lab"), "نُقل 3 مستندات إلى «Bio › Lab»")
        XCTAssertEqual(AppController.moveMessage(total: 3, moved: 2, folder: "Bio"), "نُقل مستندان إلى «Bio» · 1 كانت فيه من قبل")
        XCTAssertEqual(AppController.moveMessage(total: 2, moved: 0, folder: "Bio"), "المستندات في «Bio» من قبل")
        XCTAssertEqual(AppController.moveMessage(total: 12, moved: 12, folder: ""), "أُزيل 12 مستندًا من المادة")
        I18n.english = true
        XCTAssertEqual(AppController.moveMessage(total: 3, moved: 2, folder: "Bio"), "2 documents moved to “Bio” · 1 was already there")
        I18n.english = false
    }

    // MARK: نافذة اختيار المجلد

    func testFolderPickerFilterKeepsAncestors() {
        let tree = ["Bio", "Bio/Lab", "Bio/Lab/Week 1", "Chem", "Chem/Organic"]
        XCTAssertEqual(FolderPickerList.filter(tree, ""), tree)
        XCTAssertEqual(FolderPickerList.filter(tree, "week"), ["Bio", "Bio/Lab", "Bio/Lab/Week 1"])
        XCTAssertEqual(FolderPickerList.filter(tree, "organic"), ["Chem", "Chem/Organic"])
        XCTAssertEqual(FolderPickerList.filter(tree, "zzz"), [])
    }
}

/// صفحة البحث والتحديد بالسحب.
final class LibrarySearchPortTests: XCTestCase {
    private func hit(_ id: String, _ page: Int) -> AppController.LibraryHit {
        AppController.LibraryHit(docId: id, docName: "Doc " + id, page: page, snippet: "s")
    }

    func testHitsGroupedByFileInFirstSeenOrder() {
        let g = LibrarySearchPage.group([hit("b", 5), hit("a", 2), hit("b", 1), hit("a", 0)])
        XCTAssertEqual(g.map { $0.docId }, ["b", "a"])
        XCTAssertEqual(g[0].hits.map { $0.page }, [1, 5])
        XCTAssertEqual(g[1].name, "Doc a")
    }

    func testMatchRangesIgnoreCaseAndDiacritics() {
        let t = "Penicillin and PENICILLIN; café"
        XCTAssertEqual(LibrarySearchPage.matchRanges(t, "penicillin").count, 2)
        XCTAssertEqual(LibrarySearchPage.matchRanges(t, "cafe").count, 1)
        XCTAssertEqual(LibrarySearchPage.matchRanges(t, "").count, 0)
        XCTAssertEqual(LibrarySearchPage.matchRanges("مُحاضرة محاضرة", "محاضرة").count, 2)
    }

    func testRangeSelection() {
        let ids = ["a", "b", "c", "d", "e"]
        XCTAssertEqual(LibraryScreen.rangeIds(ids, 1, 3), ["b", "c", "d"])
        XCTAssertEqual(LibraryScreen.rangeIds(ids, 3, 1), ["b", "c", "d"])
        XCTAssertEqual(LibraryScreen.rangeIds(ids, 2, 2), ["c"])
        XCTAssertEqual(LibraryScreen.rangeIds(ids, 0, 99), ids)
        XCTAssertEqual(LibraryScreen.rangeIds([], 0, 1), [])
    }
}
