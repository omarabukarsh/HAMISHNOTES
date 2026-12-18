import XCTest
@testable import Hamish

/// استيراد البطاقات (نفس CardImport.kt في أندرويد) وأسطر تحديد النص المتصلة.
final class CardImportTests: XCTestCase {

    func testParsesAllFormats() {
        let txt = "\u{FEFF}| السؤال | الجواب |\n|---|---|\n| ما هو 70S؟ | **30S** + 50S |\n1. Q1 | A1<br>line2\n- Q2\tA2\n\"Q, 3\",\"A \"\"x\"\"\"\nQ4;A4\nnothing here\n```\n# head\nQ5 | \n"
        let p = CardImport.parse(txt)
        XCTAssertEqual(p.cards.map { $0.0 }, ["ما هو 70S؟", "Q1", "Q2", "Q, 3", "Q4"])
        XCTAssertEqual(p.cards.map { $0.1 }, ["30S + 50S", "A1\nline2", "A2", "A \"x\"", "A4"])
        XCTAssertEqual(p.skipped, 2)
    }

    func testEmptyTextHasNoCards() {
        XCTAssertTrue(CardImport.parse("").cards.isEmpty)
        XCTAssertTrue(CardImport.parse("just a sentence").cards.isEmpty)
    }

    func testPromptAsksForPipeFormat() {
        XCTAssertTrue(CardImport.prompt().contains("|"))
    }

    func testSelectionLinesJoinSmallGaps() {
        let words = [
            OcrWord(text: "a", l: 0.1, t: 0.10, r: 0.2, b: 0.12, line: 0),
            OcrWord(text: "b", l: 0.22, t: 0.10, r: 0.3, b: 0.12, line: 0),
            OcrWord(text: "c", l: 0.1, t: 0.13, r: 0.25, b: 0.15, line: 1),
        ]
        let lines = PageOverlayView.joinLines(PageOverlayView.wordLines(words))
        XCTAssertEqual(lines.count, 2)
        XCTAssertEqual(lines[0].r, 0.3, accuracy: 1e-6)
        XCTAssertEqual(lines[0].b, lines[1].t, accuracy: 1e-6)
    }
}
