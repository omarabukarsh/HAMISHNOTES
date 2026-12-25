import XCTest
import PDFKit
@testable import Hamish

/// السرعة: التنقل بين الملاحظات وإغلاقها، وفتح المستندات الكبيرة، والقراءة في الخلفية.
@MainActor final class SpeedPortTests: XCTestCase {
    private let repo = Repository.shared
    private let app = AppController.shared
    private var ids: [String] = []

    override func tearDown() async throws {
        for id in ids {
            app.closeTab(id)
            app.library.removeAll { $0.id == id }
            repo.delete(id)
        }
        ids = []
    }

    /// مستند صفحاته نص رقمي، إلا ما في scanned (صورة بلا نص).
    private func document(_ n: Int, scanned: Set<Int> = []) throws -> DocEntry {
        let r = UIGraphicsPDFRenderer(bounds: CGRect(x: 0, y: 0, width: 400, height: 560))
        let data = r.pdfData { c in
            for i in 0..<n {
                c.beginPage()
                if scanned.contains(i) {
                    UIImage(systemName: "star.fill")?.withTintColor(.blue).draw(in: CGRect(x: 100, y: 100, width: 200, height: 200))
                } else {
                    ("Page number \(i) penicillin resistance and therapy" as NSString).draw(at: CGPoint(x: 20, y: 60), withAttributes: [.font: UIFont.systemFont(ofSize: 14)])
                }
            }
        }
        let u = FileManager.default.temporaryDirectory.appendingPathComponent("speed-\(UUID().uuidString).pdf")
        try data.write(to: u)
        let e = try XCTUnwrap(repo.importPDF(from: u, name: "speed", folder: ""))
        ids.append(e.id)
        app.library.append(e)
        return e
    }

    private func wait(_ s: Double = 8, _ ok: () -> Bool) async {
        let end = Date().addingTimeInterval(s)
        while !ok() && Date() < end { try? await Task.sleep(nanoseconds: 50_000_000) }
    }

    func testClosingWithoutWaitingLosesNothingAndFreesMemory() async throws {
        let e = try document(3)
        app.openDocument(e.id)
        weak var old: DocSession?
        do {
            let s = try XCTUnwrap(app.tabs.first { $0.id == e.id })
            old = s
            let pid = try XCTUnwrap(s.pageId(1))
            s.inkChanged(pid, InkDrawing(strokes: [InkStroke(pts: [InkPt(10, 10), InkPt(50, 50)], width: 3)]))
            s.edit { $0.bookmarks.append(pid) }
        }
        app.closeTab(e.id, wait: false)
        // فتحه في اللحظة نفسها يرى ما كُتب
        let again = DocSession(entry: e)
        XCTAssertEqual(again.drawing(for: try XCTUnwrap(again.pageId(1))).strokes.count, 1)
        XCTAssertEqual(again.data.bookmarks.count, 1)
        await wait { old == nil }
        XCTAssertNil(old, "ذاكرة الملاحظة المغلقة لم تُحرَّر")
    }

    func testOpeningLargeDocumentIsFast() async throws {
        let e = try document(1500)
        let t = CACurrentMediaTime()
        let s = DocSession(entry: e)
        let ms = (CACurrentMediaTime() - t) * 1000
        print("OPEN-1500 \(Int(ms)) ms")
        XCTAssertEqual(s.pageCount, 1500)
        XCTAssertLessThan(ms, 600)
        let u = CACurrentMediaTime()
        s.openSearch()
        s.searchQuery = "penicillin"
        s.runSearch()
        print("SEARCH-START \(Int((CACurrentMediaTime() - u) * 1000)) ms")
        await wait(20) { !s.searchBusy }
        XCTAssertEqual(s.searchHits.count, 1500)
        XCTAssertEqual(s.searchIndex, 0)
        s.closeSearch()
    }

    /// حرف واحد في ملف كبير: آلاف النتائج والواجهة لا تتوقف.
    func testOneLetterSearchDoesNotFreeze() async throws {
        XCTAssertEqual(DocSession.searchDelay("e"), 5)
        XCTAssertLessThan(DocSession.searchDelay("en"), 0.3)
        let r = UIGraphicsPDFRenderer(bounds: CGRect(x: 0, y: 0, width: 400, height: 560))
        let line = String(repeating: "the therapy of severe disease ", count: 60) as NSString
        let u = FileManager.default.temporaryDirectory.appendingPathComponent("dense-\(UUID().uuidString).pdf")
        try r.pdfData { c in for _ in 0..<300 { c.beginPage(); line.draw(in: CGRect(x: 20, y: 20, width: 360, height: 520), withAttributes: [.font: UIFont.systemFont(ofSize: 11)]) } }.write(to: u)
        let e = try XCTUnwrap(repo.importPDF(from: u, name: "dense", folder: ""))
        ids.append(e.id)
        app.library.append(e)
        let s = DocSession(entry: e)
        s.openSearch()
        s.searchQuery = "e"
        var last = CACurrentMediaTime(), worst = 0.0
        let beat = Timer(timeInterval: 0.01, repeats: true) { _ in let n = CACurrentMediaTime(); worst = max(worst, n - last); last = n }
        RunLoop.main.add(beat, forMode: .common)
        s.runSearch()
        await wait(40) { !s.searchBusy }
        beat.invalidate()
        print("ONE-LETTER hits \(s.searchHits.count) worst pause \(Int(worst * 1000)) ms")
        XCTAssertGreaterThan(s.searchHits.count, 5000)
        XCTAssertLessThanOrEqual(s.searchHits.count, DocSession.maxHits)
        XCTAssertLessThan(worst, 0.5)
        s.dropStaleSearch()
        XCTAssertTrue(s.searchHits.isEmpty)
    }

    /// الترتيب: المفتوحة وجارتاها، ثم الباقي منها إلى الأمام؛ والرقمية تُعرف دون قراءة ضوئية.
    func testReadingOrder() async throws {
        let e = try document(12, scanned: [7])
        let s = DocSession(entry: e)
        s.currentPage = 5
        XCTAssertEqual(s.nearUnread(), 5)
        await s.readInBackground(5)
        XCTAssertFalse(s.needsReading(5))
        await s.readInBackground(4)
        while let p = s.nearUnread() { await s.readInBackground(p) }
        while let p = s.nextUnread() { await s.readInBackground(p) }
        let pid = try XCTUnwrap(s.pageId(7))
        XCTAssertEqual(Set(s.ocr.keys), [pid], "الصفحة الممسوحة وحدها تُقرأ ضوئيًا")
        s.closed()
        // لا تُقرأ مرة أخرى بعد فتحه
        XCTAssertNil(DocSession(entry: e).nextUnread())
    }

    func testReadingWaitsForUser() {
        PageOverlayView.scrollBusy = false
        XCTAssertFalse(PageReader.mayRead(.near, quiet: 0.5, charging: true, busy: false))
        XCTAssertTrue(PageReader.mayRead(.near, quiet: 2, charging: false, busy: false))
        XCTAssertFalse(PageReader.mayRead(.rest, quiet: 5, charging: false, busy: false))
        XCTAssertTrue(PageReader.mayRead(.rest, quiet: 5, charging: true, busy: false))
        XCTAssertTrue(PageReader.mayRead(.rest, quiet: 20, charging: false, busy: false))
        XCTAssertFalse(PageReader.mayRead(.rest, quiet: 20, charging: true, busy: true))
        PageReader.urgent += 1
        XCTAssertFalse(PageReader.mayRead(.search, quiet: 20, charging: true, busy: false))
        PageReader.urgent -= 1
    }

    private func picture(_ s: DocSession, _ side: CGFloat = 100, scale: CGFloat = 1) -> PagePicture {
        let f = UIGraphicsImageRendererFormat()
        f.scale = scale
        f.opaque = true
        let img = UIGraphicsImageRenderer(size: CGSize(width: side, height: side), format: f).image { c in UIColor.white.setFill(); c.fill(CGRect(x: 0, y: 0, width: side, height: side)) }
        return PagePicture(image: img, place: ReaderPlace(page: s.currentPage, size: CGSize(width: side, height: side), scale: nil, offset: CGPoint(x: 0, y: 12)), key: s.pictureKey)
    }

    func testPictureUsedOnlyWhenNothingChanged() async throws {
        let e = try document(2)
        app.openDocument(e.id)
        let s = try XCTUnwrap(app.tabs.first { $0.id == e.id })
        XCTAssertNil(PagePictures.shared.get(s))
        func fresh() { let p = picture(s); s.place = p.place; PagePictures.shared.put(s.id, p) }
        fresh()
        XCTAssertNotNil(PagePictures.shared.get(s))
        s.edit { $0.bookmarks.append("x") }
        XCTAssertNil(PagePictures.shared.get(s))
        fresh()
        s.goTo(page: 1)
        XCTAssertNil(PagePictures.shared.get(s))
        // على القرص: تعود بعد الإغلاق، ولا تعود إن تغيّر المستند أو قُفل
        s.flush()
        fresh()
        s.keepPicture()
        Repository.io.sync {}
        XCTAssertEqual(LastPage.load(e.id, look: DocSession.pictureLook)?.1, s.place)
        XCTAssertNil(LastPage.load(e.id, look: "other"))
        app.update(e.id) { $0.locked = true }
        XCTAssertNil(LastPage.load(e.id, look: DocSession.pictureLook))
        app.update(e.id) { $0.locked = false }
        s.edit { $0.bookmarks.append("yy") }
        s.flush()
        XCTAssertNil(LastPage.load(e.id, look: DocSession.pictureLook))
        app.closeTab(e.id)
        XCTAssertFalse(PagePictures.shared.list.contains { $0.id == e.id })
    }

    func testPicturesStayWithinLimit() async throws {
        let box = PagePictures()
        let s = DocSession(entry: DocEntry(id: "test-\(UUID().uuidString)", name: "t", addedAt: 0))
        for i in 0..<12 { box.put("p\(i)", picture(s, 1000, scale: 2)) }
        XCTAssertLessThanOrEqual(box.list.reduce(0) { $0 + PagePictures.cost($1.pic.image) }, PagePictures.limit)
        await wait { box.list.dropFirst(2).allSatisfy { $0.pic.image.scale == 1 } }
        XCTAssertTrue(box.list.dropFirst(2).allSatisfy { $0.pic.image.scale == 1 })
        XCTAssertEqual(box.list.first?.pic.image.scale, 2)
    }
}
