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
        I18n.lang = .en
        let all = ["ar", "de", "fr"]
        XCTAssertEqual(TranslateLang.rows(all, picked: "fr", query: "", only: nil), ["fr", "ar", "de"])
        XCTAssertEqual(TranslateLang.rows(all, picked: "fr", query: " GERM ", only: nil), ["de"])
        XCTAssertEqual(TranslateLang.rows(all, picked: "fr", query: "deutsch", only: nil), ["de"])
        XCTAssertEqual(TranslateLang.rows(all, picked: nil, query: "", only: ["de"]), ["de"])
        XCTAssertTrue(TranslateLang.rows(all, picked: nil, query: "x1", only: nil).isEmpty)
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

    /// محرك وهمي: يكتب النص ولغته، ويحفظ ما طُلب.
    private final class FakeEngine: Translating {
        var have: Set<String> = ["en", "ar"]
        var fails = false
        var loads: [String] = []
        func downloaded() -> Set<String> { have }
        func download(_ lang: String) async throws {
            if fails { throw TranslateError.download }
            loads.append(lang)
            have.insert(lang)
        }
        func translate(_ text: String, from: String, to: String) async throws -> String { "\(to):\(text)" }
    }

    private let text = "The kidney filters the blood."

    @MainActor private func state(_ e: FakeEngine, _ allowed: Bool = true) async -> TranslateState {
        let s = TranslateState(text, engine: e, chosen: "ar", app: "ar", pause: 0, allowed: { allowed })
        await s.job?.value
        return s
    }

    @MainActor func testTranslationFollowsTheTextUntilEdited() async {
        let s = await state(FakeEngine())
        XCTAssertEqual(s.from, "en")
        XCTAssertEqual(s.out?.text, "ar:" + text)
        XCTAssertTrue(s.canCopy && !s.canRestore)
        s.editSource(text + " It works.")
        XCTAssertTrue(s.busy && s.canRestore && !s.canCopy)
        await s.job?.value
        XCTAssertEqual(s.out?.text, "ar:" + text + " It works.")
        // تعديل المستخدم يبقى حتى يطلب غيره
        s.editOut("mine")
        s.editSource(text + " Again.")
        await s.job?.value
        XCTAssertEqual(s.out?.text, "mine")
        XCTAssertTrue(s.outdated && s.canCopy)
        s.again()
        await s.job?.value
        XCTAssertEqual(s.out?.text, "ar:" + text + " Again.")
        XCTAssertEqual(s.replaced?.text, "mine")
        s.undo()
        XCTAssertEqual(s.out?.text, "mine")
        XCTAssertNil(s.replaced)
        s.restore()
        XCTAssertEqual(s.source, text)
        // التعديل كُتب لنص آخر: يبقى، ويُنبَّه المستخدم
        XCTAssertTrue(s.outdated)
        XCTAssertEqual(s.out?.text, "mine")
    }

    @MainActor func testEachLanguageKeepsItsOwnEdit() async {
        let e = FakeEngine(), s = await state(e)
        s.editOut("mine")
        s.pickTo("de")
        await s.job?.value
        XCTAssertEqual(e.loads, ["de"])
        XCTAssertEqual(s.out?.text, "de:" + text)
        s.pickTo("ar")
        await s.job?.value
        XCTAssertEqual(s.out?.text, "mine")
    }

    @MainActor func testProblems() async {
        let e = FakeEngine()
        let s = await state(e)
        e.fails = true
        s.pickTo("de")
        await s.job?.value
        XCTAssertEqual(s.problem, .download)
        e.fails = false
        s.retry()
        await s.job?.value
        XCTAssertNil(s.problem)
        XCTAssertEqual(s.out?.text, "de:" + text)
        s.editSource("123")
        await s.job?.value
        XCTAssertEqual(s.problem, .language)
        s.editSource("")
        XCTAssertNil(s.out)
        let locked = await state(FakeEngine(), false)
        XCTAssertEqual(locked.problem, .premium)
    }

    func testAbbreviationsAreExpanded() {
        XCTAssertEqual(TranslateText.prepare("pt with hx of DVT, dx and tx w/o delay"), ["patient with history of DVT, diagnosis and treatment without delay"])
        XCTAssertEqual(TranslateText.prepare("Give vit k. Dose is inc. in adults"), ["Give vitamin K.", "Dose is increased in adults"])
        XCTAssertEqual(TranslateText.prepare("Anticoagulants e.g. warfarin vs. heparin"), ["Anticoagulants for example, warfarin versus heparin"])
        XCTAssertEqual(TranslateText.prepare("الكلية تنقي الدم."), ["الكلية تنقي الدم."])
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
        // نص قصير: بحروف إنجليزية فقط إنجليزي مهما ظنّت المكتبة
        XCTAssertEqual(TranslateLang.pick("DVT", [("nl", 0.9)]), "en")
        XCTAssertEqual(TranslateLang.pick("القلب", [("fa", 0.6)]), "ar")
        XCTAssertNil(TranslateLang.pick("12 + 3", []))
        XCTAssertEqual(TranslateLang.target(chosen: "ar", source: "ar", app: "ar"), "en")
        XCTAssertEqual(TranslateLang.target(chosen: "en", source: "en", app: "en"), "ar")
        XCTAssertEqual(TranslateLang.target(chosen: "en", source: "en", app: "fr"), "fr")
        XCTAssertEqual(TranslateLang.target(chosen: "de", source: "en", app: "ar"), "de")
        XCTAssertEqual(TranslateLang.standard("en"), "ar")
        XCTAssertEqual(TranslateLang.standard("pt"), "pt")
    }

    func testNightDeskStaysDark() {
        func v(_ c: UIColor) -> CGFloat { var w: CGFloat = 0; c.getWhite(&w, alpha: nil); return w }
        XCTAssertGreaterThan(v(PDFReaderView.desk(UIColor(white: 0.07, alpha: 1), night: true)), 0.9)
        XCTAssertLessThan(v(PDFReaderView.desk(UIColor(white: 0.07, alpha: 1), night: false)), 0.1)
        XCTAssertGreaterThan(v(PDFReaderView.desk(UIColor(white: 0.9, alpha: 1), night: true)), 0.85)
    }
}
