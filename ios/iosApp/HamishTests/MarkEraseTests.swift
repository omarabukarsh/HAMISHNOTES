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
}
