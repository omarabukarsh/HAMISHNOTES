import SwiftUI
import XCTest
import PDFKit
@testable import Hamish

/// تحديد المجلدات والمستندات، وحذفها ونقلها ومشاركتها، ودوران الملصق على الصفحة.
@MainActor final class SelectionTests: XCTestCase {
    private let app = AppController.shared
    private let r = "S" + UUID().uuidString.prefix(6)

    private func pdf(_ name: String, _ folder: String) throws -> DocEntry {
        let u = FileManager.default.temporaryDirectory.appendingPathComponent(name + ".pdf")
        try UIGraphicsPDFRenderer(bounds: CGRect(x: 0, y: 0, width: 300, height: 400)).writePDF(to: u) { c in
            c.beginPage()
            (name as NSString).draw(at: CGPoint(x: 20, y: 20), withAttributes: nil)
        }
        let e = try XCTUnwrap(app.repo.importPDF(from: u, name: name, folder: folder))
        app.library.append(e)
        return e
    }

    private func clean(_ ids: [String]) {
        UndoBar.shared.commitNow()
        app.library.removeAll { ids.contains($0.id) }
        ids.forEach { app.repo.delete($0) }
        app.folders.filter { $0.hasPrefix(r) }.forEach { app.deleteFolder($0) }
        app.saveLibrary()
    }

    func testSweep() {
        let s = LibrarySelection()
        s.order = [.folder("A"), .folder("B"), .folder("C"), .doc("1"), .doc("2")]
        for (i, k) in s.order.enumerated() { s.frames[k] = CGRect(x: CGFloat(i) * 100, y: 0, width: 90, height: 90) }
        s.hold("A")
        XCTAssertTrue(s.on && s.sweeping && s.swallowTap)
        XCTAssertEqual(s.folders, ["A"])
        s.sweep(to: CGPoint(x: 340, y: 10))
        XCTAssertEqual(s.folders, ["A", "B", "C"])
        XCTAssertEqual(s.docs, ["1"])
        // بين عنصرين: يبقى ما حُدد، والرجوع يلغي ما بعده
        s.sweep(to: CGPoint(x: 295, y: 10))
        XCTAssertEqual(s.count, 4)
        s.sweep(to: CGPoint(x: 140, y: 10))
        XCTAssertEqual(s.folders, ["A", "B"])
        XCTAssertEqual(s.docs, [])
        s.lift()
        XCTAssertFalse(s.sweeping)
        // مجلد آخر مفتوح: ما حُدد يبقى
        s.order = [.folder("A/x"), .doc("9")]
        s.toggleAll()
        XCTAssertTrue(s.allSelected)
        XCTAssertEqual(s.folders, ["A", "B", "A/x"])
        s.toggleAll()
        XCTAssertEqual(s.folders, ["A", "B"])
        s.prune(docs: [], folders: ["B"])
        XCTAssertEqual(s.folders, ["B"])
        s.end()
        XCTAssertFalse(s.on)
        XCTAssertEqual(s.count, 0)
    }

    func testRoots() {
        XCTAssertEqual(LibrarySelection.roots(["A", "A/x", "AB", "B/y"], tree: ["A", "A/x", "AB", "B", "B/y"]), ["A", "AB", "B/y"])
    }

    func testDeleteAndMove() throws {
        let a = r + "a", b = r + "b"
        app.addFolder(a); app.addFolder(b)
        let x = try XCTUnwrap(app.addSection(a, "x")), y = try XCTUnwrap(app.addSection(x, "y"))
        let d1 = try pdf("one", y), d2 = try pdf("two", b), d3 = try pdf("three", "")
        let ids = [d1.id, d2.id, d3.id]
        defer { clean(ids) }
        func has(_ d: DocEntry) -> Bool { app.library.contains { $0.id == d.id } }
        func folder(_ d: DocEntry) -> String? { app.entry(d.id)?.folder }

        // المجلد الداخلي بكل ما فيه، ومادة، ومستند خارجهما: تراجع واحد يعيد الكل
        app.deleteSelection([x, b], [d3], everything: true)
        XCTAssertFalse(has(d1) || has(d2) || has(d3))
        XCTAssertFalse(app.sections.contains { $0.hasPrefix(a) })
        XCTAssertTrue(app.folders.contains(a))
        XCTAssertFalse(app.folders.contains(b))
        UndoBar.shared.undo()
        XCTAssertTrue(has(d1) && has(d2) && has(d3))
        XCTAssertEqual(folder(d1), y)
        XCTAssertEqual(folder(d2), b)
        XCTAssertTrue(app.folders.contains(b) && app.sections.contains(x) && app.sections.contains(y))

        // المجلدات وحدها: مستنداتها تبقى
        app.deleteSelection([x, b], [], everything: false)
        XCTAssertEqual(folder(d1), a + "/y")
        XCTAssertEqual(folder(d2), "")
        UndoBar.shared.undo()
        XCTAssertEqual(folder(d1), y)

        app.moveSelection([x], [d3.id], b)
        XCTAssertEqual(folder(d1), b + "/x/y")
        XCTAssertEqual(folder(d3), b)
        XCTAssertTrue(app.childrenOf(a).isEmpty)
        app.toastAction?.1()
        XCTAssertEqual(folder(d1), y)
        XCTAssertEqual(folder(d3), "")
    }

    /// ملف لكل موضوع، وكل ملف يُفتح ويُستورد كاملًا.
    func testShareEach() throws {
        let a = r + "a", b = r + "b"
        app.addFolder(a); app.addFolder(b)
        let x = try XCTUnwrap(app.addSection(a, "x"))
        let d1 = try pdf("one", x), d2 = try pdf("two", b), d3 = try pdf("two", "")
        defer { clean([d1.id, d2.id, d3.id]) }
        let done = expectation(description: "share")
        var out: [URL] = []
        SubjectPackage.exportAll([a, b], docs: [d3], progress: { _, _ in }, cancelled: { false }) { out = $0 ?? []; done.fulfill() }
        wait(for: [done], timeout: 60)
        XCTAssertEqual(out.map { $0.lastPathComponent }, [a + ".hamish", b + ".hamish", "two.pdf"])
        XCTAssertTrue(out.allSatisfy { FileManager.default.fileExists(atPath: $0.path) })
        let m = try XCTUnwrap(SubjectPackage.readManifest(out[0]))
        XCTAssertEqual(SubjectPackage.subjectName(m), a)
        XCTAssertEqual(m["sections"] as? [String], ["x"])
        let metas = try XCTUnwrap(m["docs"] as? [[String: Any]])
        let back = SubjectPackage.importDocs(out[0], metas: metas, wanted: [0], target: r + "c")
        XCTAssertEqual(back.added.map { $0.folder }, [r + "c/x"])
        back.added.forEach { app.repo.delete($0.id) }
    }

    // ---------------------------------------------------------------- دوران الملصق

    func testRotatedImage() throws {
        var im = ImageItem(id: "i", file: "sticker:rose", page: "p", x: 100, y: 100, w: 100, aspect: 2)
        // بلا دوران: يُكتب كما كان، والقديم يُقرأ
        let plain = try JSONEncoder().encode(im)
        XCTAssertFalse(String(decoding: plain, as: UTF8.self).contains("rot"))
        XCTAssertEqual(try JSONDecoder().decode(ImageItem.self, from: plain), im)
        XCTAssertTrue(im.contains(CGPoint(x: 105, y: 105)))
        im.rot = 90
        XCTAssertEqual(try JSONDecoder().decode(ImageItem.self, from: JSONEncoder().encode(im)), im)
        XCTAssertFalse(im.contains(CGPoint(x: 105, y: 125)))
        XCTAssertTrue(im.contains(CGPoint(x: 150, y: 80)))
        XCTAssertEqual(im.bounds.width, 50, accuracy: 0.01)
        XCTAssertEqual(im.bounds.height, 100, accuracy: 0.01)
        XCTAssertEqual(im.bounds.midX, im.rect.midX, accuracy: 0.01)
        XCTAssertEqual(ImageItem.snapped(87), 90)
        XCTAssertEqual(ImageItem.snapped(-178), 180)
        XCTAssertEqual(ImageItem.snapped(270), -90)
        XCTAssertEqual(ImageItem.snapped(45), 45)
        XCTAssertEqual(ImageItem.snapped(359), 0)
    }

    func testRotationInAndroidFormat() throws {
        var d = DocData()
        d.pages = [PageInfo(id: "p")]
        d.images = [ImageItem(id: "a", file: "x.png", page: "p", x: 30, y: 60, w: 90, aspect: 1, rot: 35),
                    ImageItem(id: "b", file: "x.png", page: "p", x: 0, y: 0, w: 30, aspect: 1)]
        let ex = AndroidSchema.export(d, widths: [300], ink: { _ in InkDrawing() }, raw: nil) { _ in Data([1]) }
        let l = try XCTUnwrap(AJSON.parse(ex.json)?["images"] as? [[String: Any]])
        XCTAssertEqual(AJSON.double(l[0]["r"] as Any), 35)
        XCTAssertNil(l[1]["r"])
    }

    /// الملصق المدوّر يُرسم مدوّرًا في التصدير: المستطيل العريض يصير طويلًا.
    func testRotatedDrawing() throws {
        let size = CGSize(width: 200, height: 200)
        func ink(_ rot: CGFloat) -> CGRect {
            var d = DocData()
            d.images = [ImageItem(id: "a", file: "sticker:syringe", page: "p", x: 50, y: 50, w: 100, aspect: 1, rot: rot)]
            let f = UIGraphicsImageRendererFormat(); f.scale = 1
            let img = UIGraphicsImageRenderer(size: size, format: f).image {
                Exporter.drawOverlay($0.cgContext, size: size, pid: "p", data: d, docId: "none", ink: InkDrawing(), inkScale: 1)
            }
            var px = [UInt8](repeating: 0, count: 200 * 200 * 4)
            let c = CGContext(data: &px, width: 200, height: 200, bitsPerComponent: 8, bytesPerRow: 800, space: CGColorSpaceCreateDeviceRGB(),
                              bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
            c.draw(img.cgImage!, in: CGRect(origin: .zero, size: size))
            var r = CGRect.null
            for y in 0..<200 { for x in 0..<200 where px[(y * 200 + x) * 4 + 3] > 40 { r = r.union(CGRect(x: x, y: y, width: 1, height: 1)) } }
            return r
        }
        let a = ink(0), b = ink(90), c = ink(45)
        XCTAssertFalse(a.isNull)
        XCTAssertEqual(a.width, b.height, accuracy: 3)
        XCTAssertEqual(a.height, b.width, accuracy: 3)
        XCTAssertNotEqual(c.width, a.width, accuracy: 3)
    }
}
