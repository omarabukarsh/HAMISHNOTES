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

    // MARK: ملصقات الغلاف

    func testOldSingleStickerKeepsItsPlace() throws {
        // مستند قديم: مفتاح بلا أماكن
        let old = try JSONDecoder().decode(DocEntry.self, from: Data(#"{"id":"x","name":"n","sticker":"pill","coverStyle":3}"#.utf8))
        XCTAssertEqual(old.coverSpec.allStickers, [.auto("pill", labelled: false)])
        // حفظ الغلاف دون لمس الملصق لا يغيّر الملف
        XCTAssertEqual(CoverDraft(old.coverSpec).spec.stickers, [])
        XCTAssertEqual(CoverDraft(old.coverSpec).spec.sticker, "pill")
        // غلاف «بملصق»: تحت بطاقة الاسم
        var l = old
        l.coverStyle = 12
        let s = l.coverSpec.allStickers[0]
        XCTAssertFalse(s.frame.intersects(CoverSticker.label))
        XCTAssertLessThan(s.frame.maxY, CoverSticker.faceH)
        // غُيّر الملصق من نسخة قديمة: الأماكن القديمة لا تخصه
        l.stickers = [CoverSticker(key: "star", x: 0.2, y: 0.2, size: 0.2)]
        XCTAssertEqual(l.coverSpec.allStickers.map { $0.key }, ["pill"])
    }

    func testAddUpToLimitAndSave() throws {
        var d = CoverDraft(CoverSpec(style: 12))
        for i in 0..<CoverSticker.limit {
            XCTAssertNotNil(d.addSticker(StickerArt.medical[i % 5]))
            XCTAssertFalse(d.stickers[i].frame.intersects(CoverSticker.label), "\(i)")
        }
        XCTAssertNil(d.addSticker("star"))
        // لا ملصقان في مكان واحد
        XCTAssertEqual(Set(d.stickers.map { "\($0.x),\($0.y)" }).count, CoverSticker.limit)
        d.stickers[1].angle = 33
        var e = DocEntry(id: "x", name: "n", addedAt: 0)
        e.apply(d.spec)
        XCTAssertEqual(e.sticker, d.stickers[0].key)
        let back = try JSONDecoder().decode(DocEntry.self, from: try JSONEncoder().encode(e))
        XCTAssertEqual(back.coverSpec.allStickers.count, CoverSticker.limit)
        XCTAssertEqual(back.coverSpec.allStickers[1].angle, 33, accuracy: 0.001)
        // غلاف الصفحة بلا ملصقات
        d.kind = Covers.kindPage
        d.pageImage = "p.jpg"
        XCTAssertEqual(d.spec.allStickers, [])
    }

    func testStickersLeaveLabelAndReturn() {
        var d = CoverDraft(CoverSpec(style: 11))
        _ = d.addSticker("brain")
        _ = d.addSticker("star")
        d.stickers[1].x = 0.5
        d.stickers[1].y = 0.27
        let before = d.stickers
        d.style = 12
        d.settle()
        for s in d.stickers { XCTAssertFalse(s.frame.intersects(CoverSticker.label)) }
        d.style = 11
        d.settle()
        XCTAssertEqual(d.stickers, before)
        // ما حُرّك بعد نزوله يبقى حيث وُضع
        d.style = 12
        d.settle()
        d.stickers[1].x = 0.7
        let moved = d.stickers[1]
        d.style = 11
        d.settle()
        XCTAssertEqual(d.stickers[1], moved)
        // ملصق كبير يصغر ليسعه ما تحت البطاقة
        let big = CoverSticker(key: "x", x: 0.5, y: 0.5, size: 1.1).belowLabel
        XCTAssertGreaterThan(big.frame.minY, CoverSticker.label.maxY)
        XCTAssertLessThan(big.frame.maxY, CoverSticker.faceH)
        // فتح غلاف محفوظ لا يحرّك ما وُضع على البطاقة عمدًا
        var saved = CoverSpec(style: 12)
        saved.setStickers([CoverSticker(key: "star", x: 0.5, y: 0.25, size: 0.2)])
        var o = CoverDraft(saved)
        o.settle()
        XCTAssertEqual(o.stickers, saved.stickers)
    }

    func testTurnHandle() {
        // المقبض في الركن الأسفل الأيمن: 45 درجة = بلا دوران
        let a = CoverStickerEditor.turned(CGPoint(x: 44, y: 44), pad: 4, unit: 160)
        XCTAssertEqual(a.angle, 0, accuracy: 0.001)
        XCTAssertEqual(a.size, 0.5, accuracy: 0.001)
        XCTAssertEqual(CoverStickerEditor.turned(CGPoint(x: -44, y: 44), pad: 4, unit: 160).angle, 90, accuracy: 0.001)
        XCTAssertEqual(CoverStickerEditor.turned(CGPoint(x: 0, y: 60), pad: 4, unit: 160).angle, 45, accuracy: 0.001)
        XCTAssertEqual(CoverStickerEditor.turned(.zero, pad: 4, unit: 160).size, CoverSticker.sizes.lowerBound)
    }

    func testStickerListFromFile() {
        let items: [[String: Any]] = [["k": "star", "x": 5, "y": -1, "s": 9, "r": 725], ["x": 1], ["k": ""]]
        let l = CoverSticker.list(items)
        XCTAssertEqual(l, [CoverSticker(key: "star", x: 1, y: 0, size: 1.1, angle: 5)])
        XCTAssertEqual(CoverSticker.list(Array(repeating: ["k": "star"] as [String: Any], count: 30)).count, CoverSticker.limit)
        XCTAssertEqual(CoverSticker.list([l[0].json]), l)
        XCTAssertEqual(CoverSticker.list("x"), [])
    }

    func testExamBadge() {
        XCTAssertTrue(ExamLeft.today.soon)
        XCTAssertTrue(ExamLeft.days(7).soon)
        XCTAssertFalse(ExamLeft.days(8).soon)
        XCTAssertFalse(ExamLeft.done.soon)
    }
}
