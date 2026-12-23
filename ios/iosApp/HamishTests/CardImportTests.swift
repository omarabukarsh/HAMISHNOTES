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

    func testWrappedLinesAreJoined() {
        let t = "Question | Answer\nWhat do penicillins inhibit? | They inhibit cell wall synthesis by binding the\ntranspeptidase enzyme. Which subunit do aminoglycosides bind? | The 30S\nribosomal subunit. What is the main side effect of vancomycin? | Red man\nsyndrome when infused quickly."
        let p = CardImport.parse(t)
        XCTAssertTrue(p.joined)
        XCTAssertEqual(p.cards.count, 3)
        XCTAssertEqual(p.cards[1].0, "Which subunit do aminoglycosides bind?")
        XCTAssertEqual(p.cards[1].1, "The 30S ribosomal subunit.")
        let old = [Card(id: "1", front: "What do penicillins inhibit?", back: "They inhibit cell wall synthesis by binding the"),
                   Card(id: "2", front: "Other", back: "Unrelated card text here")]
        XCTAssertEqual(CardImport.brokenFrom(t, cards: p.cards, existing: old).map(\.id), ["1"])
        XCTAssertFalse(CardImport.parse("a | b.\nc | d.").joined)
    }

    func testPromptWithCount() {
        XCTAssertTrue(CardImport.prompt(count: 30).contains("30"))
        XCTAssertEqual(CardImport.prompt(count: 0), CardImport.prompt())
    }

    func testPromptAsksForPipeFormat() {
        XCTAssertTrue(CardImport.prompt().contains("|"))
    }

    /// مواضع لا تعدّ نهايات الأسطر (PDFKit في الجهاز) ومواضع تعدّها: كلاهما يُعرف من الصفحة نفسها.
    func testCharacterBoxesThatSkipLineBreaks() {
        let text = "one two\nthree four\nfive six\nseven"
        func boxes(counting: Bool) -> [CGRect] {
            var out: [CGRect] = [], x: CGFloat = 0, y: CGFloat = 700
            for ch in text {
                if ch == "\n" { if counting { out.append(.zero) }; x = 0; y -= 20 } else { out.append(CGRect(x: x, y: y, width: 6, height: 12)); x += 6 }
            }
            return out
        }
        XCTAssertTrue(TextLayout.skipsBreaks(Array(text.utf16), boxes(counting: false)))
        XCTAssertFalse(TextLayout.skipsBreaks(Array(text.utf16), boxes(counting: true)))
    }

    func testSelectionLinesJoinSmallGaps() {
        let words = [
            OcrWord(text: "a", l: 0.1, t: 0.10, r: 0.2, b: 0.12, line: 0),
            OcrWord(text: "b", l: 0.22, t: 0.10, r: 0.3, b: 0.12, line: 0),
            OcrWord(text: "c", l: 0.1, t: 0.13, r: 0.25, b: 0.15, line: 1),
        ]
        let lines = TextSelect.lines(words, [0, 1, 2])
        XCTAssertEqual(lines.count, 2)
        XCTAssertEqual(lines[0].r, 0.3, accuracy: 1e-6)
        XCTAssertEqual(lines[0].b, lines[1].t, accuracy: 1e-6)
    }
}
