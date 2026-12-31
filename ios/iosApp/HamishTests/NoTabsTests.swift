import SwiftUI
import XCTest
import PDFKit
@testable import Hamish

/// «فتح المستندات في تبويبات» متوقف: مستند واحد مفتوح، والصفحة تمر تحت الشريط العائم ولا تبدأ خلفه.
@MainActor final class NoTabsTests: XCTestCase {
    private let app = AppController.shared
    private var made: [String] = []
    private var was = true

    override func setUp() async throws { was = app.openAsTabs }

    override func tearDown() async throws {
        app.splitId = nil
        app.tabs.map { $0.id }.filter { made.contains($0) }.forEach { app.closeTab($0) }
        app.openAsTabs = was
        app.library.removeAll { made.contains($0.id) }
        made.forEach { app.repo.delete($0) }
        app.saveLibrary()
    }

    private func pdf(_ name: String, pages: Int = 1) throws -> DocEntry {
        let u = FileManager.default.temporaryDirectory.appendingPathComponent(name + ".pdf")
        try UIGraphicsPDFRenderer(bounds: CGRect(x: 0, y: 0, width: 300, height: 400)).writePDF(to: u) { c in
            for i in 0..<pages {
                c.beginPage()
                ("\(name) \(i)" as NSString).draw(at: CGPoint(x: 20, y: 20), withAttributes: nil)
            }
        }
        let e = try XCTUnwrap(app.repo.importPDF(from: u, name: name))
        app.library.append(e)
        made.append(e.id)
        return e
    }

    private var mine: [String] { app.tabs.map { $0.id }.filter { made.contains($0) } }

    func testOneDocument() throws {
        app.openAsTabs = true
        let a = try pdf("NT-a"), b = try pdf("NT-b"), c = try pdf("NT-c")
        for e in [a, b, c] { app.openDocument(e.id) }
        app.activate(b.id)
        XCTAssertEqual(mine.count, 3)
        XCTAssertTrue(app.tabBarShown)
        // داخل المكتبة يبقى الشريط، ولو أُغلقت كل المستندات
        app.activate(nil)
        XCTAssertTrue(app.tabBarShown)
        app.activate(b.id)
        // الإيقاف: يبقى المفتوح الآن
        app.openAsTabs = false
        XCTAssertEqual(mine, [b.id])
        XCTAssertEqual(app.activeId, b.id)
        XCTAssertFalse(app.tabBarShown)
        // الجديد يحل محله، ومن المكتبة أيضًا
        app.openDocument(a.id)
        XCTAssertEqual(mine, [a.id])
        app.activate(nil)
        XCTAssertEqual(mine, [a.id])
        app.openDocument(c.id)
        XCTAssertEqual(mine, [c.id])
        XCTAssertEqual(app.activeId, c.id)
        // مستندان جنبًا إلى جنب: كلاهما مفتوح، وإغلاق العرض يغلق الثاني
        app.openSplit(a.id)
        XCTAssertEqual(Set(mine), [a.id, c.id])
        XCTAssertEqual(app.activeId, c.id)
        app.closeSplit()
        XCTAssertEqual(mine, [c.id])
        // من المكتبة: يبقى آخر ما فُتح
        app.openAsTabs = true
        app.openDocument(a.id)
        app.activate(nil)
        app.openAsTabs = false
        XCTAssertEqual(mine, [a.id])
    }

    func testPageStartsUnderToolbar() async throws {
        let e = try pdf("NT-long", pages: 6)
        let s = DocSession(entry: e)
        let win = UIWindow(frame: CGRect(x: 0, y: 0, width: 800, height: 900))
        let host = ReaderHostView(frame: win.bounds)
        host.topInset = 70
        host.pdfView.displayMode = .singlePageContinuous
        host.pdfView.autoScales = true
        host.pdfView.document = s.pdf
        win.addSubview(host)
        win.isHidden = false
        host.layoutIfNeeded()
        let c = PDFCoordinator(s)
        c.attach(host)
        try await Task.sleep(nanoseconds: 700_000_000)
        let v = host.pdfView
        let sv = try XCTUnwrap(PDFCoordinator.scrollView(in: v))
        func top(_ i: Int) throws -> CGFloat {
            let p = try XCTUnwrap(s.pdf?.page(at: i))
            return v.convert(p.bounds(for: v.displayBox), from: p).minY
        }
        XCTAssertEqual(sv.contentInset.top, 70, accuracy: 0.5)
        for i in [0, 3, 1] {
            s.goToHook?(i)
            try await Task.sleep(nanoseconds: 150_000_000)
            XCTAssertEqual(try top(i), 80, accuracy: 12, "الصفحة \(i)")
        }
        // التكبير لا يضيّع الهامش
        s.zoomHook?(1.4)
        try await Task.sleep(nanoseconds: 150_000_000)
        XCTAssertGreaterThanOrEqual(sv.contentInset.top, 69.5)
        // التركيز: الشريط يختفي فيعود الهامش
        host.topInset = 0
        XCTAssertEqual(sv.contentInset.top, 0, accuracy: 0.5)
        win.isHidden = true
    }
}
