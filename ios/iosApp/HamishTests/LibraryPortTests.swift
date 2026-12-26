import SwiftUI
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
        I18n.lang = .ar
        XCTAssertEqual(AppController.moveMessage(total: 1, moved: 1, folder: "Bio"), "نُقل المستند إلى «Bio»")
        XCTAssertEqual(AppController.moveMessage(total: 3, moved: 3, folder: "Bio/Lab"), "نُقل 3 مستندات إلى «Bio › Lab»")
        XCTAssertEqual(AppController.moveMessage(total: 3, moved: 2, folder: "Bio"), "نُقل مستندان إلى «Bio» · 1 كانت فيه من قبل")
        XCTAssertEqual(AppController.moveMessage(total: 2, moved: 0, folder: "Bio"), "المستندات في «Bio» من قبل")
        XCTAssertEqual(AppController.moveMessage(total: 12, moved: 12, folder: ""), "أُزيل 12 مستندًا من الموضوع")
        I18n.lang = .en
        XCTAssertEqual(AppController.moveMessage(total: 3, moved: 2, folder: "Bio"), "2 documents moved to “Bio” · 1 was already there")
        I18n.lang = .ar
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

    /// ترتيب القائمة الجانبية وترتيب الصفحة مستقلان، للمواد وللمجلدات داخلها، ويبقيان بعد التسمية والنقل والحذف.
    @MainActor func testReorderFolders() {
        let app = AppController.shared
        let r = "R" + UUID().uuidString.prefix(6)
        let s = ["1", "2", "3"].map { r + $0 }
        let old = app.pageOrder
        s.forEach { app.addFolder($0) }
        defer { s.forEach { app.deleteFolder($0) }; app.pageOrder = old; app.saveFolders() }
        func side() -> [String] { app.folders.filter { $0.hasPrefix(r) }.map { String($0.dropFirst(r.count)) } }
        func page() -> [String] { app.pageSorted(app.folders).filter { $0.hasPrefix(r) }.map { String($0.dropFirst(r.count)) } }
        func at(_ p: String, _ pg: Bool) -> Int { app.siblings(p, page: pg).firstIndex(of: p)! }

        // القائمة أولًا: الصفحة تبقى كما كانت
        XCTAssertTrue(app.placeFolder(s[0], at: at(s[2], false), page: false))
        XCTAssertEqual(side(), ["2", "3", "1"])
        XCTAssertEqual(page(), ["1", "2", "3"])
        // ثم الصفحة: القائمة تبقى
        XCTAssertTrue(app.placeFolder(s[2], at: at(s[0], true), page: true))
        XCTAssertEqual(page(), ["3", "1", "2"])
        XCTAssertEqual(side(), ["2", "3", "1"])
        XCTAssertFalse(app.placeFolder(s[2], at: at(s[2], true), page: true))
        app.saveFolders()
        XCTAssertEqual(UserDefaults.standard.stringArray(forKey: "page_order"), app.pageOrder)

        // المجلدات الداخلية
        let k = ["a", "b", "c"].compactMap { app.addSection(s[1], $0) }
        let other = app.addSection(s[0], "z")!
        XCTAssertTrue(app.placeFolder(k[2], at: 0, page: true))
        XCTAssertTrue(app.placeFolder(k[0], at: 1, page: false))
        XCTAssertEqual(app.pageSorted(app.childrenOf(s[1])), [k[2], k[0], k[1]])
        XCTAssertEqual(app.childrenOf(s[1]), [k[1], k[0], k[2]])
        XCTAssertEqual(app.childrenOf(s[0]), [other])
        // التسمية تُبقي المكان، والمنقول والجديد في الآخر
        app.renameFolder(k[2], "cc")
        app.renameFolder(s[1], r + "22")
        let q = r + "22"
        defer { app.deleteFolder(q) }
        XCTAssertEqual(app.pageSorted(app.childrenOf(q)), [q + "/cc", q + "/a", q + "/b"])
        XCTAssertEqual(page(), ["3", "1", "22"])
        app.moveFolder(other, q)
        app.addSection(q, "d")
        XCTAssertEqual(app.pageSorted(app.childrenOf(q)), [q + "/cc", q + "/a", q + "/b", q + "/z", q + "/d"])
        app.deleteFolder(q + "/cc")
        XCTAssertEqual(page(), ["3", "1", "22"])
        XCTAssertFalse(app.pageOrder.contains(q + "/cc"))
    }

    /// أين تذهب المادة المسحوبة: بعد منتصف جارتها فقط.
    func testReorderTarget() {
        let l = ["a", "b", "c", "d"]
        let rows = Dictionary(uniqueKeysWithValues: l.enumerated().map { ($1, CGRect(x: 0, y: CGFloat($0) * 50, width: 200, height: 50)) })
        func row(_ s: String, _ y: CGFloat) -> Int? { SubjectDrag.target(s, in: l, frames: rows, at: CGPoint(x: 900, y: y)) }
        XCTAssertNil(row("a", 60))
        XCTAssertEqual(row("a", 80), 1)
        XCTAssertEqual(row("a", 190), 3)
        XCTAssertNil(row("d", 140))
        XCTAssertEqual(row("d", 110), 2)
        XCTAssertNil(row("b", 70))
        XCTAssertNil(row("b", 500))
    }

    /// خط القائمة يلتف حول تبويب المكتبة خطًا واحدًا، بلا حد بين التبويب والقائمة.
    func testLibraryOutline() {
        let r = CGRect(x: 0, y: 0, width: 280, height: 900)
        let p = LibraryOutline(tab: 110).path(in: r)
        var starts = 0
        p.forEach { if case .move = $0 { starts += 1 } }
        XCTAssertEqual(starts, 1, "الخط مقطوع")
        let line = p.strokedPath(StrokeStyle(lineWidth: 2))
        // أعلى التبويب وجانباه، وأعلى القائمة، وجانبها، وأنصاف الأقواس
        for q in [CGPoint(x: 89, y: -39.7), CGPoint(x: 34.3, y: -20), CGPoint(x: 143.7, y: -20), CGPoint(x: 200, y: 0.3), CGPoint(x: 279.7, y: 400),
                  CGPoint(x: 258 + 21.7 * 0.7071, y: 22 - 21.7 * 0.7071), CGPoint(x: 0.3, y: 6.7)] {
            XCTAssertTrue(line.contains(q), "\(q)")
        }
        // قاعدة التبويب وحافة الشاشة بلا خط
        for x in stride(from: CGFloat(24), through: 154, by: 5) { XCTAssertFalse(line.contains(CGPoint(x: x, y: 3)), "\(x)") }
        for y in stride(from: CGFloat(40), through: 860, by: 60) { XCTAssertFalse(line.contains(CGPoint(x: 0.5, y: y)), "\(y)") }
        XCTAssertTrue(p.contains(CGPoint(x: 89, y: 0)))
    }
}
