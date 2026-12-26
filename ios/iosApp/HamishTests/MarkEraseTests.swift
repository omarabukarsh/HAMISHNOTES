import XCTest
@testable import Hamish

/// الممحاة تمسح التمييز الملتقط بالكلمة لا كاملًا.
final class MarkEraseTests: XCTestCase {
    private func words() -> [OcrWord] {
        (0..<5).map { i in OcrWord(text: "w\(i)", l: 0.1 + CGFloat(i) * 0.12, t: 0.10, r: 0.19 + CGFloat(i) * 0.12, b: 0.13, line: 0) }
    }

    private func mark(_ ws: [OcrWord]) -> TextMark {
        let idx = Array(ws.indices)
        return TextMark(id: "m", page: "p", rects: TextLayout.rectsFor(ws, idx), color: 0xFFFFEB3B,
                        text: TextLayout.buildText(ws, idx), createdAt: 1)
    }

    func testErasingMiddleWordSplitsMark() {
        let ws = words()
        let m = mark(ws)
        let mid = RelPt(x: (ws[2].l + ws[2].r) / 2, y: 0.115)
        let out = MarkErase.apply(marks: [m], words: ws, at: mid, radius: 0.005)
        XCTAssertNotNil(out)
        XCTAssertEqual(out?.count, 2)
        XCTAssertFalse(out!.contains { $0.text.contains("w2") })
        XCTAssertTrue(out!.contains { $0.text.contains("w0") })
        XCTAssertTrue(out!.contains { $0.text.contains("w4") })
    }

    func testErasingOnlyWordRemovesMark() {
        let ws = [words()[0]]
        let m = mark(ws)
        let out = MarkErase.apply(marks: [m], words: ws, at: RelPt(x: 0.15, y: 0.115), radius: 0.005)
        XCTAssertEqual(out?.count, 0)
    }

    func testFarFromMarkChangesNothing() {
        let ws = words()
        XCTAssertNil(MarkErase.apply(marks: [mark(ws)], words: ws, at: RelPt(x: 0.5, y: 0.9), radius: 0.005))
    }

    func testErasingShortWordKeepsUnrelatedEmphasis() {
        // كلمة ممسوحة قصيرة ("w2") موجودة داخل نص تأكيد آخر ("w2x") لا تُسقطه بالمطابقة الجزئية
        var ws = words()
        ws[0] = OcrWord(text: "w2x", l: ws[0].l, t: ws[0].t, r: ws[0].r, b: ws[0].b, line: 0)
        var m = mark(ws)
        m.emphasis = ["w2x w1"]
        let mid = RelPt(x: (ws[2].l + ws[2].r) / 2, y: 0.115)
        let out = MarkErase.apply(marks: [m], words: ws, at: mid, radius: 0.005)!
        let first = out.first { $0.text.contains("w2x") }!
        XCTAssertEqual(first.emphasis, ["w2x w1"])
    }

    func testEmphasisGoesOnlyToThePieceThatHasIt() {
        let ws = words()
        var m = mark(ws)
        m.emphasis = ["w3 w4"]
        let mid = RelPt(x: (ws[1].l + ws[1].r) / 2, y: 0.115)
        let out = MarkErase.apply(marks: [m], words: ws, at: mid, radius: 0.005)!
        XCTAssertEqual(out.count, 2)
        XCTAssertEqual(out.first { $0.text.contains("w0") }?.emphasis, [])
        XCTAssertEqual(out.first { $0.text.contains("w4") }?.emphasis, ["w3 w4"])
    }

    func testEmphasisWithErasedWordIsDropped() {
        let ws = words()
        var m = mark(ws)
        m.emphasis = ["w1 w2 w3"]
        let mid = RelPt(x: (ws[2].l + ws[2].r) / 2, y: 0.115)
        let out = MarkErase.apply(marks: [m], words: ws, at: mid, radius: 0.005)!
        XCTAssertTrue(out.allSatisfy { $0.emphasis.isEmpty })
    }
}
