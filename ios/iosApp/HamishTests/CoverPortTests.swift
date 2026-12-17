import XCTest
@testable import Hamish

/// اختبارات المرحلة 4: أغلفة الدفاتر (التصاميم، وحفظ الغلاف في المستند، وقراءة صيغة أندرويد).
final class CoverPortTests: XCTestCase {

    func testStyleFallback() {
        XCTAssertEqual(Covers.style(-1).id, Covers.defaultStyle)
        XCTAssertEqual(Covers.style(99).id, Covers.defaultStyle)
        XCTAssertEqual(Covers.style(5).id, 5)
        XCTAssertEqual(Covers.styles.map(\.id), Array(0..<15))
    }

    func testDefaultFlags() {
        XCTAssertEqual(Covers.defaultFlags, 7)
        XCTAssertEqual(Covers.defaultFlags & Covers.fWhole, 0)
    }

    func testApplySpecAndRoundTrip() throws {
        var e = AppController.shared.repo.createMap(name: "cover-test", folder: "")
        defer { try? FileManager.default.removeItem(at: AppController.shared.repo.dir(e.id)) }
        let spec = CoverSpec(style: 13, color: 0xFF2F5D50, kind: Covers.kindImage, image: "img-x.jpg", flags: 3, page: 0, sticker: "star")
        e.apply(spec)
        XCTAssertEqual(e.coverSpec, spec)
        let data = try JSONEncoder().encode(e)
        let back = try JSONDecoder().decode(DocEntry.self, from: data)
        XCTAssertEqual(back.coverSpec, spec)
    }

    func testPageCoverDropsSticker() {
        var e = AppController.shared.repo.createMap(name: "cover-test2", folder: "")
        defer { try? FileManager.default.removeItem(at: AppController.shared.repo.dir(e.id)) }
        e.apply(CoverSpec(style: 11, color: 0, kind: Covers.kindPage, image: "page.jpg", flags: 7, page: 2, sticker: "star"))
        XCTAssertEqual(e.sticker, "")
        XCTAssertEqual(e.coverPage, 2)
    }

    func testDecodesAndroidSignedColorAndMissingFields() throws {
        let e = AppController.shared.repo.createMap(name: "cover-test3", folder: "")
        defer { try? FileManager.default.removeItem(at: AppController.shared.repo.dir(e.id)) }
        var obj = try JSONSerialization.jsonObject(with: JSONEncoder().encode(e)) as! [String: Any]
        for k in ["coverStyle", "coverKind", "coverImage", "coverFlags", "coverPage"] { obj.removeValue(forKey: k) }
        obj["coverColor"] = Int64(Int32(bitPattern: 0xFF1265DB)) // صيغة Int الموقَّعة في أندرويد
        let back = try JSONDecoder().decode(DocEntry.self, from: JSONSerialization.data(withJSONObject: obj))
        XCTAssertEqual(back.coverColor, 0xFF1265DB)
        XCTAssertEqual(back.coverStyle, -1)
        XCTAssertEqual(back.coverFlags, Covers.defaultFlags)
        XCTAssertEqual(back.coverKind, Covers.kindDesign)
    }

    func testSaveImageCropsToCoverRatio() throws {
        let wide = UIGraphicsImageRenderer(size: CGSize(width: 400, height: 200)).image { c in
            UIColor.red.setFill(); c.fill(CGRect(x: 0, y: 0, width: 400, height: 200))
        }
        let name = try XCTUnwrap(CoverFiles.saveImage(wide))
        let url = AppController.shared.repo.coversDir.appendingPathComponent(name)
        defer { try? FileManager.default.removeItem(at: url) }
        let img = try XCTUnwrap(UIImage(contentsOfFile: url.path))
        XCTAssertEqual(img.size.width * img.scale, 656, accuracy: 1)
        XCTAssertEqual(img.size.height * img.scale, 856, accuracy: 1)
    }
}
