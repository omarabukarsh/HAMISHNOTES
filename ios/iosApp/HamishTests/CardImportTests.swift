import XCTest
import UIKit
import PDFKit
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

    /// كلمات ملفات حقيقية: كل كلمة كاملة في مكانها، والعربية بترتيب القراءة.
    func testPdfWordsAreWholeAndInPlace() throws {
        let lines = ["Reversible office injury is marked by", "يقوم المستثمر الأول بدراسة السوق قبل", "القرار، ثم لا يحدد حجم المال", "Repair starts early 37.5% with growth"]
        for name in ["ArialMT", "GeezaPro", "TimesNewRomanPSMT"] {
            let font = try XCTUnwrap(UIFont(name: name, size: 16))
            let data = UIGraphicsPDFRenderer(bounds: CGRect(x: 0, y: 0, width: 600, height: 400)).pdfData { c in
                c.beginPage()
                for (i, l) in lines.enumerated() { (l as NSString).draw(at: CGPoint(x: 40, y: 40 + 40 * i), withAttributes: [.font: font]) }
            }
            // المستند يبقى: صفحة بلا مستندها يعطي PDFKit نصها بترتيب آخر
            let doc = try XCTUnwrap(PDFDocument(data: data))
            let page = try XCTUnwrap(doc.page(at: 0))
            let ws = TextLayout.pdfWords(page)
            for (i, l) in lines.enumerated() {
                let top = CGFloat(35 + 40 * i), rtl = i == 1 || i == 2
                var own: [OcrWord] = []
                for w in ws {
                    let mid: CGFloat = (w.t + w.b) / 2 * 600
                    if mid > top && mid < top + 32 { own.append(w) }
                }
                own.sort { (a: OcrWord, b: OcrWord) -> Bool in rtl ? a.r > b.r : a.l < b.l }
                XCTAssertEqual(own.map { $0.text }, l.components(separatedBy: " "), name)
                XCTAssertEqual(Set(own.map { $0.line }).count, 1, name)
                for w in own {
                    let width: CGFloat = (w.text as NSString).size(withAttributes: [.font: font]).width
                    XCTAssertEqual((w.r - w.l) * 600, width, accuracy: 6, name + " " + w.text)
                }
            }
        }
    }

    /// ملف من برنامج مكتبي فيه «لا» شكلًا واحدًا وسطر يخلط اللغتين: لا كلمة تغطي جارتها.
    func testOfficePdfWords() throws {
        let url = try XCTUnwrap(Bundle(for: CardImportTests.self).url(forResource: "arabic-office", withExtension: "pdf"))
        let doc = try XCTUnwrap(PDFDocument(url: url))
        let ws = TextLayout.pdfWords(try XCTUnwrap(doc.page(at: 0))), W: CGFloat = 595.3
        func at(_ text: String) -> OcrWord? { ws.first { $0.text == text } }
        for t in ["الالتهابات", "والأمراض", "العلاج", "الأثر", "الأولى", "efficient", "office", "Amoxicillin"] { XCTAssertNotNil(at(t), t) }
        // المواضع كما يعطيها قارئ مستقل (pdftotext)
        for (t, l, r) in [("لمدة", 203.6, 226.7), ("من", 299.6, 315.1), ("ساعة", 318.9, 346.2), ("37.5", 410.8, 437.4)] as [(String, CGFloat, CGFloat)] {
            let w = try XCTUnwrap(at(t))
            XCTAssertEqual(w.l * W, l, accuracy: 5, t)
            XCTAssertEqual(w.r * W, r, accuracy: 5, t)
        }
    }

    /// صفحة ممسوحة: لا يُؤخذ منها نص يضيفه النظام.
    func testScannedPageHasNoLayer() throws {
        let url = try XCTUnwrap(Bundle(for: CardImportTests.self).url(forResource: "reading", withExtension: "pdf"))
        let d = try XCTUnwrap(PDFDocument(url: url))
        XCTAssertTrue(TextLayout.hasFonts(try XCTUnwrap(d.page(at: 0))))
        let scan = try XCTUnwrap(d.page(at: 3))
        XCTAssertFalse(TextLayout.hasFonts(scan))
        XCTAssertTrue(TextLayout.pdfWords(scan).isEmpty)
    }

    func testWordBoxesAreUntangled() {
        func w(_ t: String, _ l: CGFloat, _ r: CGFloat) -> OcrWord { OcrWord(text: t, l: l, t: 100, r: r, b: 114, line: 0) }
        let out = TextLayout.untangled([w("لمدة", 189, 251), w("Amoxicillin", 230, 295), w("7", 192, 200), w("ساعة", 319, 346), w("من", 296, 334)])
        XCTAssertEqual(out[0].l, 200)
        XCTAssertEqual(out[0].r, 230)
        XCTAssertEqual(out[1].l, 230)
        XCTAssertEqual(out[4].r, 319)
        XCTAssertEqual(out[3].l, 319)
    }

    /// حد العمود وقع داخل «Half life»: الكلمة تعود إلى جارتها، وما كان صحيحًا لا يتغير.
    func testStuckHeaderWordJoinsItsNeighbour() {
        func w(_ t: String, _ l: CGFloat, _ r: CGFloat, _ row: Int, _ col: Int) -> RichWord {
            var o = RichWord(text: t, l: l, t: CGFloat(row) * 40, r: r, b: CGFloat(row) * 40 + 20, line: row * 10 + col, block: 0)
            o.row = row
            o.col = col
            return o
        }
        let bad = [w("Group", 0, 60, 0, 0), w("Dose", 300, 350, 0, 1), w("Half", 440, 480, 0, 1), w("life", 486, 516, 0, 2), w("500", 300, 340, 1, 1), w("1.3", 440, 470, 1, 2)]
        let out = RichAnalyzer.joined(bad, 20)
        XCTAssertEqual(out.map { $0.col }, [0, 1, 2, 2, 1, 2])
        XCTAssertEqual(out[2].line, out[3].line)
        XCTAssertEqual(RichAnalyzer.joined(out, 20), out)
    }

    /// صفحة ممسوحة بعمودين غير متحاذيين: لا يعبر التظليل الفراغ بينهما، ولا تتداخل سطوره.
    func testHighlightStaysInItsColumn() {
        var ws: [OcrWord] = []
        for k in 0..<4 {
            let t = 0.1 + CGFloat(k) * 0.031
            ws.append(OcrWord(text: "left", l: 0.1, t: t, r: 0.25, b: t + 0.028, line: k))
            ws.append(OcrWord(text: "words", l: 0.26, t: t, r: 0.45, b: t + 0.028, line: k))
            ws.append(OcrWord(text: "right", l: 0.5, t: t + 0.01, r: 0.7, b: t + 0.038, line: 10 + k))
        }
        let rects = TextLayout.rectsFor(ws, Array(ws.indices))
        XCTAssertEqual(rects.count, 8)
        XCTAssertFalse(rects.contains { $0.l < 0.45 && $0.r > 0.5 })
        for a in rects { for b in rects where a != b {
            XCTAssertFalse(min(a.r, b.r) > max(a.l, b.l) && min(a.b, b.b) - max(a.t, b.t) > 1e-6)
        } }
        XCTAssertEqual(TextLayout.wordsInside(ws, rects).count, ws.count)
    }

    func testPlainForms() {
        XCTAssertEqual(TextLayout.plainForms("ا\u{FEF7}رباح"), "الأرباح")
        XCTAssertEqual(TextLayout.plainForms("\u{FB01}ltered"), "filtered")
        XCTAssertEqual(TextLayout.plainForms("x² ½"), "x² ½")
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
