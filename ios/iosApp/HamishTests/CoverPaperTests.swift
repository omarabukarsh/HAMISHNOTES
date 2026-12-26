import XCTest
@testable import Hamish

/// نافذة «الغلاف والورق»: صيغة الورق (نفس أندرويد)، ومسودة الغلاف، وأزرار طرفي الشريط.
final class CoverPaperTests: XCTestCase {

    func testPaperEncodingMatchesAndroid() {
        let c = PaperChoice(kind: "grid", color: 0xFFFFF8E1, size: "a5", landscape: true)
        XCTAssertEqual(Templates.encode(c), "grid|FFFFF8E1|a5|1")
        XCTAssertEqual(Templates.decode("grid|FFFFF8E1|a5|1"), c)
        XCTAssertEqual(Templates.decode("lined|FFFFFFFF|a4|0")?.landscape, false)
        XCTAssertNil(Templates.decode(""))
        XCTAssertNil(Templates.decode("lined|zz|a4|0"))
    }

    func testEntryPaperRoundTrip() throws {
        var e = AppController.shared.repo.createMap(name: "paper-test", folder: "")
        defer { try? FileManager.default.removeItem(at: AppController.shared.repo.dir(e.id)) }
        e.paper = "dotted|FFFFFFFF|letter|0"
        let back = try JSONDecoder().decode(DocEntry.self, from: try JSONEncoder().encode(e))
        XCTAssertEqual(back.paper, e.paper)
        // نسخة قديمة بلا الحقل
        let old = try JSONDecoder().decode(DocEntry.self, from: Data(#"{"id":"x","name":"n"}"#.utf8))
        XCTAssertEqual(old.paper, "")
    }

    func testDraftKeepsEachSource() {
        var d = CoverDraft(CoverSpec(style: 3, color: 0xFF2F5D50, sticker: "star"))
        XCTAssertEqual(d.spec, CoverSpec(style: 3, color: 0xFF2F5D50, sticker: "star"))
        // صورة بلا ملف بعد: يبقى التصميم
        d.kind = Covers.kindImage
        XCTAssertEqual(d.spec.kind, Covers.kindDesign)
        d.image = "img-a.jpg"
        XCTAssertEqual(d.spec.kind, Covers.kindImage)
        XCTAssertEqual(d.spec.image, "img-a.jpg")
        XCTAssertTrue(Covers.imageStyles.contains(d.spec.style))
        // العودة إلى التصميم لا تضيّع التصميم المختار ولا الصورة
        d.kind = Covers.kindDesign
        XCTAssertEqual(d.spec.style, 3)
        d.kind = Covers.kindImage
        XCTAssertEqual(d.spec.image, "img-a.jpg")
        // غلاف الصفحة بلا ملصق
        d.kind = Covers.kindPage
        d.pageImage = "page-x-0.jpg"
        XCTAssertEqual(d.spec.sticker, "")
        XCTAssertEqual(d.label, L("الصفحة 1", "Page 1"))
    }

    func testEdgeToolsVisibleByDefault() {
        for t in AppController.edgeTools { XCTAssertFalse(AppController.defaultHiddenTools.contains(t), t) }
    }
}
