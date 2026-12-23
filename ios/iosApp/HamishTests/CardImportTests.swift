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

    /// كلمات ملف حقيقي: كل كلمة كاملة في مكانها، والعربية بترتيب القراءة.
    func testPdfWordsAreWholeAndInPlace() throws {
        let lines = ["Reversible injury is marked by swelling", "of the cell and fatty change. When", "يقوم المستثمر بدراسة السوق قبل", "القرار، ثم يحدد حجم المال", "Repair starts early 37.5% with growth"]
        let font = UIFont.systemFont(ofSize: 16)
        let data = UIGraphicsPDFRenderer(bounds: CGRect(x: 0, y: 0, width: 600, height: 400)).pdfData { c in
            c.beginPage()
            for (i, l) in lines.enumerated() { (l as NSString).draw(at: CGPoint(x: 40, y: 40 + 40 * i), withAttributes: [.font: font]) }
        }
        let page = try XCTUnwrap(PDFDocument(data: data)?.page(at: 0))
        let ws = TextLayout.pdfWords(page)
        for (i, l) in lines.enumerated() {
            let top = CGFloat(35 + 40 * i), rtl = i == 2 || i == 3
            var own: [OcrWord] = []
            for w in ws {
                let mid: CGFloat = (w.t + w.b) / 2 * 600
                if mid > top && mid < top + 32 { own.append(w) }
            }
            own.sort { (a: OcrWord, b: OcrWord) -> Bool in rtl ? a.r > b.r : a.l < b.l }
            XCTAssertEqual(own.map { $0.text }, l.components(separatedBy: " "))
            XCTAssertEqual(Set(own.map { $0.line }).count, 1)
            // بلا تداخل أفقي، وبعرض الكلمة نفسها
            for w in own {
                let width: CGFloat = (w.text as NSString).size(withAttributes: [.font: font]).width
                XCTAssertEqual((w.r - w.l) * 600, width, accuracy: 6, w.text)
            }
        }
    }

    func testDumpWords() throws {
        let b = Bundle(for: CardImportTests.self)
        var docs: [(String, PDFDocument, [Int])] = []
        for n in ["arabic-office", "reading"] {
            let d = try XCTUnwrap(b.url(forResource: n, withExtension: "pdf").flatMap { PDFDocument(url: $0) })
            docs.append((n, d, n == "reading" ? [2] : [0]))
        }
        for name in ["system", "ArialMT", "GeezaPro", "TimesNewRomanPSMT"] {
            let font = name == "system" ? UIFont.systemFont(ofSize: 16) : try XCTUnwrap(UIFont(name: name, size: 16))
            let data = UIGraphicsPDFRenderer(bounds: CGRect(x: 0, y: 0, width: 600, height: 400)).pdfData { c in
                c.beginPage()
                for (i, l) in ["Reversible office injury", "يقوم الأول بدراسة السوق", "القرار، ثم لا يحدد", "Repair 37.5% with growth"].enumerated() { (l as NSString).draw(at: CGPoint(x: 40, y: 40 + 40 * i), withAttributes: [.font: font]) }
            }
            docs.append((name, try XCTUnwrap(PDFDocument(data: data)), [0]))
        }
        func f(_ r: CGRect) -> String { r.isNull || r.isInfinite ? "-" : "\(Int(r.minX.rounded())),\(Int(r.minY.rounded())),\(Int(r.width.rounded())),\(Int(r.height.rounded()))" }
        for (n, d, pages) in docs {
            for p in pages {
                let page = try XCTUnwrap(d.page(at: p))
                let u = Array((page.string ?? "").utf16)
                print("DUMP \(n) \(p) len \(u.count) n \(page.numberOfCharacters) att \(page.attributedString?.length ?? -1)")
                for (r, row) in TextLayout.wordRanges(u) {
                    let sel = page.selection(for: r)
                    let w = String(utf16CodeUnits: Array(u[r.location..<r.location + r.length]), count: r.length)
                    let font = page.attributedString?.attribute(.font, at: r.location, effectiveRange: nil) as? UIFont
                    print("DUMPW \(n) \(r.location) row \(row) [\(w)] sel [\(sel?.string ?? "nil")] @ \(sel.map { f($0.bounds(for: page)) } ?? "nil") font \(font?.pointSize ?? 0)")
                }
                if n == "system" || n == "arabic-office" { print("DUMPC \(n) " + u.indices.map { String(format: "%04x", u[$0]) + "@" + f(page.characterBounds(at: $0)) }.joined(separator: " ")) }
            }
        }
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
