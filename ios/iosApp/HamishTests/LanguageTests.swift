import XCTest
@testable import Hamish

/// لغات الواجهة وحالة نافذة الترجمة.
final class LanguageTests: XCTestCase {
    override func tearDown() { I18n.lang = .ar }

    // MARK: الواجهة

    func testValuesGoIntoTheTranslatedSentence() {
        let n = 3, name = "Bio"
        let k: LText = "\(n) documents moved to “\(name)”"
        XCTAssertEqual(k.key, "{1} documents moved to “{2}”")
        XCTAssertEqual(k.plain, "3 documents moved to “Bio”")
        XCTAssertEqual(I18n.fill("„{2}“: {1} {x} {9}", k.args), "„Bio“: 3 {x} {9}")
    }

    func testPluralWords() {
        func t(_ n: Int) -> String { L("-", "\(n) {1|document|documents} removed from their subject") }
        I18n.lang = .en
        XCTAssertEqual([t(1), t(2)], ["1 document removed from their subject", "2 documents removed from their subject"])
        I18n.lang = .de
        XCTAssertEqual([t(1), t(2)], ["1 Dokument aus dem Fach entfernt", "2 Dokumente aus dem Fach entfernt"])
        XCTAssertEqual(I18n.fill("{1|jour|jours}", ["0"], zeroIsOne: true), "jour")
        // كلمة إنجليزية واحدة بمعنيين
        XCTAssertEqual(L("قانوني", "Legal"), "Rechtliches")
        XCTAssertEqual(L("بهامش", "Legal"), "Mit Rand")
    }

    func testLanguageSearch() {
        let all = [("ar", "Arabic"), ("fr", "French"), ("de", "German")]
        XCTAssertEqual(ListPicker.filter(all, "", selected: "de").map(\.0), ["de", "ar", "fr"])
        XCTAssertEqual(ListPicker.filter(all, " FREN ", selected: "de").map(\.0), ["fr"])
        XCTAssertTrue(ListPicker.filter(all, "x", selected: nil).isEmpty)
    }

    func testMissingTextIsEnglishAndTranslatedTextIsUsed() {
        I18n.lang = .de
        XCTAssertEqual(L("نص بلا ترجمة", "No such text \(5)"), "No such text 5")
        XCTAssertEqual(L("ترجم من جديد", "Translate again"), "Erneut übersetzen")
        XCTAssertEqual(L("\(4) كلمة", "\(4) words"), "4 Wörter")
        I18n.lang = .ar
        XCTAssertEqual(L("ترجم من جديد", "Translate again"), "ترجم من جديد")
        I18n.lang = .en
        XCTAssertEqual(L("ترجم من جديد", "Translate again"), "Translate again")
    }

    func testEveryTranslationKeepsItsValues() {
        func marks(_ s: String) -> [String] {
            let r = try! NSRegularExpression(pattern: "\\{\\d\\}")
            return r.matches(in: s, range: NSRange(s.startIndex..., in: s)).map { String(s[Range($0.range, in: s)!]) }.sorted()
        }
        for l in AppLang.allCases where l != .ar && l != .en {
            let t = I18n.load(l)
            XCTAssertGreaterThan(t.count, 1400, l.rawValue)
            for (k, v) in t {
                XCTAssertEqual(marks(k), marks(v), "\(l.rawValue): \(k)")
                XCTAssertFalse(v.trimmingCharacters(in: .whitespaces).isEmpty, "\(l.rawValue): \(k)")
            }
        }
    }

    func testDeviceLanguage() {
        XCTAssertEqual(AppLang.device(["de-AT", "en-US"]), .de)
        XCTAssertEqual(AppLang.device(["pt-PT"]), .pt)
        XCTAssertEqual(AppLang.device(["in-ID"]), .id)
        XCTAssertEqual(AppLang.device(["ja-JP", "fr-CA"]), .fr)
        XCTAssertEqual(AppLang.device(["ja-JP"]), .en)
        XCTAssertEqual(AppLang.device(["ar-SA"]), .ar)
    }

    func testFirstLanguageKeepsExistingUsers() {
        let name = "lang-test-\(UUID().uuidString)", p = UserDefaults(suiteName: name)!
        defer { p.removePersistentDomain(forName: name) }
        XCTAssertEqual(AppController.firstLang(p, existing: false, device: ["tr-TR"]), .tr)
        XCTAssertEqual(AppController.firstLang(p, existing: true, device: ["tr-TR"]), .ar, "مستخدم حالي لم يغيّر اللغة: عربي كما كان")
        p.set(true, forKey: "english")
        XCTAssertEqual(AppController.firstLang(p, existing: true, device: ["tr-TR"]), .en)
        p.set("pt-BR", forKey: "app_lang")
        XCTAssertEqual(AppController.firstLang(p, existing: true, device: ["tr-TR"]), .pt)
    }

    // MARK: الترجمة

    func testEditingTheSourceAsksForANewTranslation() {
        var s = TranslateState("one")
        XCTAssertTrue(s.wantsAuto)
        s.arrived("واحد", for: "one")
        XCTAssertFalse(s.wantsAuto)
        s.editSource("one two")
        XCTAssertTrue(s.changed && s.wantsAuto)
        s.arrived("قديم", for: "one")
        XCTAssertEqual(s.result, "واحد", "ترجمة نص قديم تُهمل")
        s.arrived("واحد اثنان", for: "one two")
        s.restore()
        XCTAssertFalse(s.changed)
        XCTAssertTrue(s.wantsAuto)
    }

    func testManualTranslationIsNeverReplacedByItself() {
        var s = TranslateState("one")
        s.arrived("واحد", for: "one")
        s.editResult("واحد فقط")
        XCTAssertTrue(s.offersAgain)
        s.editSource("one two")
        XCTAssertFalse(s.wantsAuto)
        s.arrived("آلية", for: "one two")
        XCTAssertEqual(s.result, "واحد فقط")
        s.again()
        XCTAssertTrue(s.wantsAuto)
        s.arrived("واحد اثنان", for: "one two")
        XCTAssertEqual(s.result, "واحد اثنان")
        XCTAssertFalse(s.offersAgain)
    }

    func testBrokenLinesAreJoinedAndListsStay() {
        XCTAssertEqual(TranslateText.paragraphs("The kidney filters\nthe blood.\nIt also\nregulates pressure"), "The kidney filters the blood.\nIt also regulates pressure")
        XCTAssertEqual(TranslateText.paragraphs("Types:\n• alpha\n• beta\n1. one\n\n\nEnd"), "Types:\n• alpha\n• beta\n1. one\n\nEnd")
    }

    func testLanguages() {
        XCTAssertEqual(TranslateLang.all.count, 59)
        XCTAssertEqual(Set(TranslateLang.all).count, 59)
        XCTAssertEqual(TranslateLang.code("zh-Hans"), "zh")
        XCTAssertEqual(TranslateLang.code("nb"), "no")
        XCTAssertNil(TranslateLang.code("xx"))
        XCTAssertEqual(TranslateLang.detect("The kidney filters the blood and regulates pressure."), "en")
        XCTAssertEqual(TranslateLang.detect("الكلية تنقي الدم وتنظم الضغط في الجسم."), "ar")
        XCTAssertEqual(TranslateLang.target(chosen: "ar", source: "ar"), "en")
        XCTAssertEqual(TranslateLang.target(chosen: "en", source: "en"), "ar")
        XCTAssertEqual(TranslateLang.target(chosen: "de", source: "en"), "de")
    }

    func testNightDeskStaysDark() {
        func v(_ c: UIColor) -> CGFloat { var w: CGFloat = 0; c.getWhite(&w, alpha: nil); return w }
        XCTAssertGreaterThan(v(PDFReaderView.desk(UIColor(white: 0.07, alpha: 1), night: true)), 0.9)
        XCTAssertLessThan(v(PDFReaderView.desk(UIColor(white: 0.07, alpha: 1), night: false)), 0.1)
        XCTAssertGreaterThan(v(PDFReaderView.desk(UIColor(white: 0.9, alpha: 1), night: true)), 0.85)
    }
}
