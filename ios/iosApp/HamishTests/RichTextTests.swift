import XCTest
@testable import Hamish

private let V = RichText.verbatim, D = RichText.doubt

private func mark(_ id: String, _ text: String, page: Int = 0, top: CGFloat = 0.1) -> TextMark {
    TextMark(id: id, page: "p\(page)", rects: [MarkRect(l: 0.1, t: top, r: 0.9, b: top + 0.02)], color: 0xFFFFEB3B, text: text, createdAt: 1)
}

private func show(_ b: [SBlock]) -> [String] {
    b.map { b in
        switch b {
        case .heading(let h): return "# " + h.text
        case .para(let p): return p.full
        case .table(let t): return t.rows.map { $0.joined(separator: " | ") }.joined(separator: " || ")
        case .image: return "image"
        }
    }
}

private func sub(_ s: String, _ d: Doubt) -> String { (s as NSString).substring(with: d.range) }

/// نص الملخص من القراءة المحسّنة (RichTextTest في أندرويد).
final class RichTextTests: XCTestCase {
    private var x: CGFloat = 0
    private func w(_ t: String, _ line: Int, _ block: Int, _ row: Int = -1, _ col: Int = -1, l: CGFloat = 0, formula: Bool = false) -> RichWord {
        let y = 0.05 * CGFloat(line)
        return RichWord(text: t, l: l, t: y, r: l + 0.02 * CGFloat(t.count), b: y + 0.03, line: line, block: block, row: row, col: col, formula: formula)
    }

    func testChainIsBuiltFromLinks() {
        let p = RichPage(words: [w("Liver", 0, 0), w("Heart", 1, 1), w("Lungs", 2, 2)], blocks: [.P, .P, .P], links: [RichLink(from: [1], to: [2]), RichLink(from: [0], to: [1])])
        XCTAssertEqual(RichText.buildAll(p), V + "Liver → Heart → Lungs")
    }

    func testArabicArrowPointsToTheNextWord() {
        let p = RichPage(words: [w("تشخيص", 0, 0), w("علاج", 1, 1)], blocks: [.P, .P], links: [RichLink(from: [0], to: [1])])
        XCTAssertEqual(RichText.buildAll(p), V + "تشخيص ← علاج")
    }

    func testTableAndHeadingFormat() {
        let p = RichPage(words: [w("Doses", 0, 0), w("Drug", 1, 1, 0, 0), w("Dose", 2, 1, 0, 1, l: 0.5), w("A", 3, 1, 1, 0), w("5mg", 4, 1, 1, 1, l: 0.5)], blocks: [.H, .T])
        XCTAssertEqual(RichText.buildAll(p), "# Doses\n\nDrug | Dose\nA | 5mg")
    }

    func testSelectionStaysInsideItsColumn() {
        func o(_ t: String, _ x: CGFloat, _ y: CGFloat, _ line: Int) -> OcrWord { OcrWord(text: t, l: x, t: y, r: x + 0.1, b: y + 0.02, line: line) }
        let base = [o("Q6", 0.52, 0.29, 0), o("Q2", 0.05, 0.30, 1), o("a6", 0.52, 0.32, 2), o("a2", 0.05, 0.33, 3), o("b6", 0.52, 0.35, 4), o("b2", 0.05, 0.36, 5)]
        let rich = RichPage(words: base.enumerated().map { i, w in RichWord(text: w.text, l: w.l, t: w.t, r: w.r, b: w.b, line: i, block: w.l < 0.5 ? 0 : 1) }, blocks: [.P, .P])
        XCTAssertEqual(RichText.columnOrder(rich, base)?.map { base[$0].text }, ["Q2", "a2", "b2", "Q6", "a6", "b6"])
        XCTAssertEqual(TextSelect.order(rich, base).map { base[$0].text }, ["Q2", "a2", "b2", "Q6", "a6", "b6"])
        // الجدول يبقى بترتيبه
        let cells = [o("A", 0, 0, 0), o("B", 0.5, 0, 0), o("C", 0, 0.1, 0), o("D", 0.5, 0.1, 0)]
        let table = RichPage(words: cells.enumerated().map { i, w in RichWord(text: w.text, l: w.l, t: w.t, r: w.r, b: w.b, line: i, block: 0, row: i / 2, col: i % 2) }, blocks: [.T])
        XCTAssertNil(RichText.columnOrder(table, cells))
    }

    func testPageSurvivesSaving() throws {
        var f = w("E = mc²", 0, 0, formula: true)
        f.doubt = true
        let p = RichPage(words: [f, w("نص", 1, 1, 2, 3)], blocks: [.F, .T], links: [RichLink(from: [0], to: [1], both: true)])
        XCTAssertEqual(try JSONDecoder().decode(RichPage.self, from: JSONEncoder().encode(p)), p)
        // تمييز قديم بلا الحقول الجديدة يُقرأ، والجديد يعود كما حُفظ
        var m = mark("a", "level 41")
        m.source = MarkSource(page: 77, parts: [MarkPart(block: 3, from: 1, to: 4, size: 9, kind: "L")])
        m.image = MarkImage(file: "a.png", box: MarkRect(l: 0, t: 0, r: 1, b: 1), aspect: 2, free: true)
        XCTAssertEqual(try JSONDecoder().decode(TextMark.self, from: JSONEncoder().encode(m)), m)
    }

    func testSummaryKeepsExactPartsUntouched() {
        let m = mark("a", "The energy is given by\n\n\(V)e = mc²\n\n\(V)• first item\n\n\(V)• second item\n\nPlain text follows here.")
        let b = show(Summary.build([m], tidy: true))
        XCTAssertEqual(b.count, 5)
        XCTAssertEqual(Array(b[1..<4]), ["e = mc²", "• first item", "• second item"])
        XCTAssertFalse((b + show(Summary.build([m], tidy: false))).contains { $0.contains(V) })
    }

    func testFormulas() {
        XCTAssertEqual(Summary.build([mark("a", V + "a + b"), mark("b", V + "a − b")], tidy: true).count, 2)
        XCTAssertEqual(Summary.build([mark("a", V + "a + b"), mark("b", V + "a + b")], tidy: true).count, 1)
        XCTAssertNotNil(Summary.build([mark("a", V + "|x| = 3")], tidy: true).first?.para)
        XCTAssertEqual(LatexText.convert("x = \\frac { - b \\pm \\sqrt { b ^ { 2 } - 4 a c } } { 2 a }"), "x = (−b ± √(b² − 4ac))/(2a)")
        XCTAssertEqual(LatexText.convert("A = \\begin{bmatrix} 1 & 2 \\\\ 3 & 4 \\end{bmatrix}"), "A = [1 2; 3 4]")
        XCTAssertNil(LatexText.convert("\\frac { a } {"))
    }
}

/// تظليل جزء من البند أو العنوان أو الجدول، والرقم المشكوك فيه (PartialMarkTest في أندرويد).
final class PartialMarkTests: XCTestCase {
    private var words: [OcrWord] = []
    private var rich: [RichWord] = []

    override func setUp() { words = []; rich = [] }

    /// سطر من الصفحة؛ يعيد فهارس كلماته بترتيب القراءة.
    @discardableResult
    private func line(_ block: Int, _ y: Int, _ text: String, x: CGFloat = 0.1, row: Int = -1, doubt: String = "") -> [Int] {
        var l = x
        let rtl = Summary.rtl(text)
        let n = words.count, ln = (words.last?.line ?? -1) + 1
        let t = 0.05 * CGFloat(y)
        let ts = text.components(separatedBy: " ")
        for (c, s) in (rtl ? ts.reversed() : ts).enumerated() {
            let r = l + 0.012 * CGFloat(s.count)
            words.append(OcrWord(text: s, l: l, t: t, r: r, b: t + 0.02, line: ln))
            rich.append(RichWord(text: s, l: l, t: t, r: r, b: t + 0.02, line: ln, block: block, row: row, col: row >= 0 ? c : -1, doubt: s == doubt))
            l = r + (row >= 0 ? 0.1 : 0.008)
        }
        let at = Array(n..<words.count)
        return rtl ? at.reversed() : at
    }

    private func marks(_ k: [RichKind], _ picks: [[Int]]) -> [TextMark] {
        let p = RichPage(words: rich, blocks: k)
        var ms: [TextMark] = []
        for (n, i) in picks.enumerated() {
            ms = MarkMerge.add(existing: ms, page: "p", words: words, idx: i, color: 1, now: Int64(n), inSummary: true, rich: p)!.marks
        }
        return MarkMerge.readingOrder(ms)
    }

    private func tidy(_ k: [RichKind], _ picks: [Int]...) -> [SBlock] { Summary.build(marks(k, picks), tidy: true) }

    func testCutBulletStaysABulletAtItsLevel() {
        line(0, 1, "• Main causes of anemia")
        let s = line(1, 2, "• Low iron intake in children", x: 0.2)
        XCTAssertEqual(show(tidy([.L, .L], Array(s[2..<4]))), ["    • iron intake"])
    }

    func testPartsOfOneBulletGatherWithADotsMark() {
        let a = line(0, 1, "• Aspirin blocks the enzyme for the whole life of platelets")
        let picks = [Array(a[8..<11]), Array(a[0..<3])]
        let b = Summary.build(marks([.L], picks), tidy: true)
        XCTAssertEqual(show(b), ["• Aspirin blocks … life of platelets"])
        XCTAssertEqual(b[0].marks.count, 2)
        // «كما التُقط» بلا العلامة
        XCTAssertFalse(show(Summary.build(marks([.L], picks), tidy: false)).contains { $0.contains("…") })
    }

    func testTouchingPartsJoinWithoutDots() {
        let a = line(0, 1, "• Aspirin blocks the enzyme for life")
        XCTAssertEqual(show(tidy([.L], Array(a[0..<3]), Array(a[3..<5]))), ["• Aspirin blocks the enzyme"])
    }

    func testEndOfOneBulletAndStartOfNextStaySeparate() {
        let a = line(0, 1, "• Heparin works in minutes"), b = line(1, 2, "• warfarin needs some days")
        XCTAssertEqual(show(tidy([.L, .L], Array(a.suffix(2) + b.prefix(3)))), ["• in minutes", "• warfarin needs"])
    }

    func testSeparateParagraphPiecesDoNotFuse() {
        let a = line(0, 1, "The heart pumps blood to the body and"), b = line(1, 3, "patients with failure need rest and care")
        XCTAssertEqual(show(tidy([.P, .P], Array(a[2..<5]), Array(b[1..<3]))), ["pumps blood to", "with failure"])
    }

    func testAWordOfAHeadingIsNotAHeading() {
        let h = line(0, 1, "Treatment of chronic heart failure")
        line(1, 3, "Start with a low dose")
        XCTAssertEqual(show(tidy([.H, .P], [h[2]])), ["chronic"])
        XCTAssertEqual(show(tidy([.H, .P], h)), ["# Treatment of chronic heart failure"])
    }

    func testOneCellIsPlainText() {
        line(0, 1, "Drug Dose", row: 0)
        let r = line(0, 2, "Aspirin 81mg", row: 1)
        XCTAssertEqual(show(tidy([.T], [r[1]])), ["81mg"])
        XCTAssertEqual(tidy([.T], r).first?.table?.header, false)
    }

    func testArabicPartsKeepReadingOrder() {
        let a = line(0, 1, "• يمنع الأسبرين تجمع الصفائح طوال عمرها في الدم")
        XCTAssertEqual(show(tidy([.L], Array(a[6..<9]), Array(a[1..<3]))), ["• يمنع الأسبرين … عمرها في الدم"])
    }

    func testABiggerHighlightKeepsTheTailOfTheOldOne() {
        let a = line(0, 1, "one two three four five six seven eight nine ten")
        XCTAssertEqual(show(tidy([.P], Array(a[4..<10]), Array(a[0..<8]))), ["one two three four five six seven eight nine ten"])
    }

    func testDoubtfulNumberIsMarkedAndHiddenElsewhere() throws {
        let a = line(0, 1, "Normal level is 41 then 41 again", doubt: "41")
        let m = marks([.P], [a])
        for mode in [true, false] {
            let b = try XCTUnwrap(Summary.build(m, tidy: mode).first?.para)
            XCTAssertEqual(b.text, "Normal level is 41 then 41 again")
            XCTAssertEqual(b.doubts.map { sub(b.text, $0) }, ["41", "41"])
            XCTAssertEqual(b.doubts.map { $0.n }, [0, 1])
        }
    }

    func testDoubtInsideATableCell() throws {
        line(0, 1, "Test Value", row: 0)
        line(0, 2, "Potassium 41", row: 1, doubt: "41")
        let t = try XCTUnwrap(tidy([.T], Array(words.indices)).first?.table)
        XCTAssertEqual(t.rows, [["Test", "Value"], ["Potassium", "41"]])
        XCTAssertEqual(t.doubts.map { [$0.row, $0.col] }, [[1, 1]])
    }

    func testRunningFooterWithItsPageNumberIsHidden() {
        let ms = (0..<5).map { n -> TextMark in
            var m = mark("m\(n)", "Fact number of page.\n\nIssue 3 – Page \(n + 7) of 20\n\nMore about topic \(["a", "b", "c", "d", "e"][n]).", page: n)
            m.source = MarkSource(page: 1, parts: [MarkPart(block: 0, from: 0, to: 3, size: 4, kind: "P"), MarkPart(block: 1, from: 0, to: 6, size: 7, kind: "P", edge: true), MarkPart(block: 2, from: 0, to: 3, size: 4, kind: "P")])
            return m
        }
        XCTAssertFalse(show(Summary.build(ms, tidy: true)).contains { $0.contains("Issue") })
        XCTAssertEqual(show(Summary.build(ms, tidy: false)).filter { $0.contains("Issue") }.count, 5)
    }
}

/// قواعد الملخص المرتّب (SummaryRulesTest في أندرويد).
final class SummaryRulesTests: XCTestCase {
    private func paras(_ m: [TextMark], _ tidy: Bool = true) -> [SPara] { Summary.build(m, tidy: tidy).compactMap { $0.para } }

    func testCleaningAndSentences() {
        XCTAssertEqual(TextTidy.clean("fever,cough"), "fever, cough")
        XCTAssertEqual(TextTidy.clean("1,000 cases"), "1,000 cases")
        XCTAssertEqual(TextTidy.sentences("which causes lysis of the cell."), ["Which causes lysis of the cell."])
        XCTAssertEqual(TextTidy.pieces("one two. three four", 12), ["one two.", "three four"])
    }

    func testSentenceSplitAcrossMarksIsStillJoined() {
        XCTAssertEqual(paras([mark("a", "Penicillins inhibit the enzyme"), mark("b", "transpeptidase in the cell wall.", top: 0.2)]).map { $0.text },
                       ["Penicillins inhibit the enzyme transpeptidase in the cell wall."])
    }

    func testTidyKeepsItemLevelsAndHeadings() {
        let m = [mark("a", "# Discharge\n\n## Definition\n\n\(V)• Includes:\n\n\(V)  • Deaths")]
        XCTAssertEqual(Summary.build(m, tidy: true).compactMap { $0.heading?.level }, [1, 2])
        XCTAssertEqual(paras(m).map { $0.level }, [0, 1])
        XCTAssertEqual(paras(m).map { $0.full.trimmed() }, ["• Includes:", "• Deaths"])
    }

    func testTidyNeverDropsRepeatedWordsOrAddsAny() {
        let m = [mark("a", "Compare\n\(V)Compare health status between cities\n\(V)Evaluate\n\(V)Measure 1,000 cases")]
        XCTAssertEqual(paras(m).map { $0.full }.joined(separator: " "), "Compare Compare health status between cities Evaluate Measure 1,000 cases")
    }

    func testWrappedLetterIsNotAListMarker() {
        let m = [mark("a", "Some are poorly absorbed because of acid lability, such as Pen\nG. Food delays the absorption of some.")]
        XCTAssertEqual(paras(m).map { $0.full }, ["Some are poorly absorbed because of acid lability, such as Pen G. Food delays the absorption of some."])
    }

    func testLinkRepeatedInThreePagesIsHiddenButRepeatedFactIsNot() {
        let marks = (0..<40).map { p -> TextMark in
            let end = (5...7).contains(p) ? "COX1 & COX2" : (10...12).contains(p) ? "https://example.com/library" : (20...22).contains(p) ? "جميع الحقوق محفوظة" : "Last line \(p)"
            return mark("m\(p)", "Text of page \(p).\n\n\(end)", page: p)
        }
        let all = paras(marks).map { $0.full }
        XCTAssertEqual(all.filter { $0.contains("COX1 & COX2") }.count, 3)
        XCTAssertFalse(all.contains { $0.contains("example.com") || $0.contains("الحقوق") })
        XCTAssertEqual(all.filter { $0.contains("Last line") }.count, 31)
        XCTAssertEqual(paras(marks, false).filter { $0.text.contains("example.com") }.count, 3)
    }

    func testImageKeepsItsPlaceAndNeverJoinsText() {
        var img = TextMark(id: "i", page: "p0", rects: [], color: 0xFFFFEB3B, text: "", createdAt: 2)
        img.image = MarkImage(file: "a.png", box: MarkRect(l: 0.1, t: 0.2, r: 0.6, b: 0.4), aspect: 2, free: true)
        let list = MarkMerge.readingOrder([mark("b", "goes on after the image.", top: 0.5), img, mark("a", "The first part of a sentence that")])
        for tidy in [true, false] {
            let b = Summary.build(list, tidy: tidy)
            XCTAssertEqual(b.map { $0.marks[0].id }, ["a", "i", "b"])
            XCTAssertEqual(b[1].image?.width ?? 0, 0.5, accuracy: 1e-4)
            XCTAssertTrue(Summary.plainText("", b).contains(L("[صورة]", "[Image]")))
        }
    }

    func testChoicesSitUnderTheirQuestion() {
        let b = paras([mark("a", "\(V)1. Which organ pumps blood?\n\n\(V)A) Liver B) Heart C) Lung D) Skin\n\n\(V)2. Pick one\n\n\(V)□ Yes\n\n\(V)□ No")])
        XCTAssertEqual(b.map { $0.full.trimmed() }, ["1. Which organ pumps blood?", "A) Liver", "B) Heart", "C) Lung", "D) Skin", "2. Pick one", "□ Yes", "□ No"])
        XCTAssertEqual(b.map { $0.level }, [0, 1, 1, 1, 1, 0, 1, 1])
        let t = "Vitamin A. and vitamin B. are stored in the liver"
        XCTAssertEqual(paras([mark("a", t)]).map { $0.full }.joined(separator: " "), t)
    }

    func testCellLinesAndTag() {
        XCTAssertEqual(Summary.cellLines("• one • two HY"), [CellLine(marker: "•", text: "one", tag: false), CellLine(marker: "•", text: "two", tag: false), CellLine(marker: "", text: "HY", tag: true)])
    }
}

/// المصفوفات، والنص العربي التالف (MatrixTextTest في أندرويد)، والتحديد (TextSelectTest).
final class MatrixAndArabicTests: XCTestCase {
    func testMatrixWritesAndReadsBack() {
        let a = [["1", "2", "10"], ["4", "5", "16"]]
        XCTAssertEqual(MatrixText.write(a, split: 2), "[1 2 | 10; 4 5 | 16]")
        XCTAssertEqual(MatrixText.read("[1 2 | 10; 4 5 | 16]"), MatrixText.Matrix(rows: a, split: 2))
        let b = [["3 − λ", "−4"], ["", "x + 1"]]
        XCTAssertEqual(MatrixText.read(MatrixText.write(b, split: nil))?.rows, b)
        XCTAssertEqual(MatrixText.pieces("A = [1 2; 3 4] → [1 0; 0 1] .")?.count, 5)
        for s in ["see [1]; and [2]", "[1, 2, 3]", "(a; b)", "[a b; c]", "[see above; below]"] { XCTAssertNil(MatrixText.pieces(s), s) }
        let m = mark("a", "The matrix is\n\n\(V)[1 2 | 3; 4 5 | 6] → [1, 0 | x + 1; 0, 1 | 2]")
        for tidy in [true, false] { XCTAssertTrue(Summary.build([m], tidy: tidy).contains { MatrixText.pieces($0.para?.text ?? "")?.count == 3 }) }
    }

    private func w(_ t: String, _ l: CGFloat, _ r: CGFloat, _ line: Int = 0) -> OcrWord { OcrWord(text: t, l: l, t: 0.1, r: r, b: 0.12, line: line) }

    func testArabicCutWordsJoinAndMirroredPhrasesReturn() {
        let ws = [w("كتاب", 0.10, 0.15), w("هذا", 0.16, 0.20), w("في", 0.21, 0.24), w("مهم", 0.25, 0.29), w("رجع", 0.30, 0.34), w("الم", 0.34, 0.37)]
        XCTAssertEqual(ArabicLayer.repair(ws).map { $0.text }, ["كتاب", "هذا", "في", "مهم", "المرجع"])
        XCTAssertEqual(ArabicLayer.fix("بسم هللا"), "بسم الله")
        XCTAssertEqual(ArabicLayer.fix("محمد ملسو هيلع هللا ىلص"), "محمد صلى الله عليه وسلم")
    }

    func testHealthyPageIsNotSuspicious() {
        let good = "ذهب الطالب إلى المدرسة في الصباح ثم عاد من المدرسة إلى البيت وكان معه كتاب عن تاريخ العلوم الذي كتبه أستاذ في الجامعة قبل عام"
        let bad = "ذﻫب اﻟطﺎﻟب إؼؽ اؼدرﺳﺔ ؾؼ اؼﺻﺑﺎح ﺛؾ ﻋﺎد ؿؾ اؼؿدرﺳﺔ إؼؽ اؼﺑﻴت وؽﺎن ؿﻌﻪ ؽﺗﺎب"
        func ws(_ s: String) -> [OcrWord] { s.components(separatedBy: " ").enumerated().map { i, t in w(t, 0.9 - CGFloat(i) * 0.03, 0.92 - CGFloat(i) * 0.03) } }
        XCTAssertFalse(ArabicLayer.suspicious(ws(good)))
        XCTAssertTrue(ArabicLayer.damaged(ws(bad)))
    }

    func testDamagedArabicWordsAreMended() {
        let fixes = ["اإلنجليزية": "الإنجليزية", "مثاالً": "مثالاً", "كثيًرا": "كثيرًا", "عالًيا،": "عاليًا،", "شكًل": "شكلًا", "وقٍت": "وقتٍ", "ُيقرأ": "يُقرأ", "خلال": "خلال"]
        for (bad, good) in fixes { XCTAssertEqual(ArabicLayer.fix(bad), good) }
        for s in ["أيضًا", "أيضاً", "متوسطًا،", "جزءًا", "بناءً", "يُعدّ", "ليلًا"] { XCTAssertEqual(ArabicLayer.fix(s), s) }
        XCTAssertEqual(ArabicLayer.unit("و330.4م", "ومم"), "و330.4مم")
        XCTAssertEqual(ArabicLayer.whole("هذ."), "هذه")
        XCTAssertEqual(ArabicLayer.whole("هذا"), "هذا")
    }

    func testArabicLineMarksReturnToTheirPlace() {
        func line(_ s: String) -> String {
            RichText.lineText(s.components(separatedBy: " ").enumerated().map { i, t in
                let r = 1000 - 50 * CGFloat(i)
                return RichWord(text: t, l: r - 40, t: 0, r: r, b: 20, line: 0, block: 0)
            }, true)
        }
        let cases = [
            ("(الوهيبي، 2021 (", "(الوهيبي، 2021)"), ("أولا:ً معالجة البحث", "أولاً: معالجة البحث"), ("في الجدول 5) (", "في الجدول (5)"),
            ("معلمي الرياضيات )164 معلمًا ومعلمة) بمدارس", "معلمي الرياضيات (164 معلمًا ومعلمة) بمدارس"),
            ("والتجهيزات)الوسائل والمرافق) في", "والتجهيزات (الوسائل والمرافق) في"), ("أ)البند الأول ب)البند الثاني", "أ)البند الأول ب)البند الثاني"),
            ("التأمين المدمج Insurance) Embedded )", "التأمين المدمج (Embedded Insurance)"), ("كما ورد (ص 5) في الكتاب (ط 2)", "كما ورد (ص 5) في الكتاب (ط 2)"),
            ("أ) البند الأول ب) البند الثاني", "أ) البند الأول ب) البند الثاني")
        ]
        for (raw, want) in cases { XCTAssertEqual(line(raw), want) }
    }

    func testDigitsInsideStretchedArabicWordsAreDropped() {
        func ws(_ l: [String]) -> [OcrWord] { l.enumerated().map { i, t in w(t, 0.9 - CGFloat(i) * 0.05, 0.93 - CGFloat(i) * 0.05) } }
        let bad = ws(["الثقافي77ة", "العق7ول", "المتفتح7ة", "معرفيا;", "عام", "2012م", "600"])
        XCTAssertEqual(Set(ArabicLayer.repair(bad).map { $0.text }), ["الثقافية", "العقول", "المتفتحة", "معرفيا", "عام", "2012م", "600"])
        let good = ["المادة", "أ1ب", "في", "2012م", "صفحة;"]
        XCTAssertEqual(Set(ArabicLayer.repair(ws(good)).map { $0.text }), Set(good))
    }

    // ---------- التحديد ----------

    private func row(_ line: Int, _ ws: String...) -> [OcrWord] {
        ws.enumerated().map { i, s in
            let x = 0.1 + CGFloat(i) * 0.1, y = 0.1 + CGFloat(line) * 0.03
            return OcrWord(text: s, l: x, t: y, r: x + 0.09, b: y + 0.02, line: line)
        }
    }

    private func pick(_ ws: [OcrWord], _ a: String, _ b: String) -> String {
        let at = TextSelect.between(TextSelect.order(nil, ws), ws.firstIndex { $0.text == a }!, ws.firstIndex { $0.text == b }!)
        return at.map { ws[$0].text }.joined(separator: " ")
    }

    func testSelectionFollowsLineDirection() throws {
        let ar = row(0, "الصفائح", "على", "الأسبرين", "يؤثر") + row(1, "الوعاء", "داخل", "التجلط", "ويمنع")
        XCTAssertEqual(pick(ar, "الأسبرين", "التجلط"), "الأسبرين على الصفائح ويمنع التجلط")
        XCTAssertEqual(pick(ar, "التجلط", "الأسبرين"), "الأسبرين على الصفائح ويمنع التجلط")
        XCTAssertEqual(TextSelect.order(nil, ar).sorted(), Array(ar.indices))
        let mixed = row(0, "الشديدة", "والالتهابات", "Salicylic", "Acid", "دواء", "يخفف")
        XCTAssertEqual(pick(mixed, "يخفف", "الشديدة"), "يخفف دواء Salicylic Acid والالتهابات الشديدة")
        let ls = TextSelect.lines(ar, TextSelect.between(TextSelect.order(nil, ar), 2, 6))
        XCTAssertEqual(ls.count, 2)
        let k = try XCTUnwrap(TextSelect.knobs(ls))
        XCTAssertTrue(k.0.x == ar[2].r && !k.0.left && k.1.x == ar[6].l && k.1.left)
        XCTAssertEqual(TextSelect.text(ar, [2, 1, 0, 7]), "الأسبرين على الصفائح\nويمنع")
        let en = row(0, "Aspirin", "inhibits", "platelets") + row(1, "and", "prevents", "clotting")
        XCTAssertEqual(TextSelect.order(nil, en), Array(en.indices))
        let e = try XCTUnwrap(TextSelect.knobs(TextSelect.lines(en, [1, 2, 3])))
        XCTAssertTrue(e.0.left && e.0.x == en[1].l && !e.1.left && e.1.x == en[3].r)
    }
}
