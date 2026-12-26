import XCTest
@testable import Hamish

/// اختبارات المرحلة 5: ملف zip وحزمة المادة (.hamish).
final class SubjectPackageTests: XCTestCase {
    /// zip مضغوط (deflate) فيه data descriptor كما يكتبه ZipOutputStream في أندرويد.
    private let androidLike = "UEsDBBQACAAIAAAAIQAAAAAAAAAAAAAAAAANAAAAbWFuaWZlc3QuanNvbqtWSssvyk0sUbJSKi5ITc5MzNHNyy9JTcrPz9YtLk3KSk0uUdJRgrGslJx9jU0MgSIp+cnFSlbRsbUAUEsHCAS8NJk7AAAAQQAAAFBLAwQUAAgACAAAACEAAAAAAAAAAAAAAAAADAAAAGQvMC9hbm4uanNvbrux/MaKG+tvLL4xSo/So/QoPUqP0iTQAFBLBwjENL8RGAAAAEAGAABQSwECFAMUAAgACAAAACEABLw0mTsAAABBAAAADQAAAAAAAAAAAAAAgAEAAAAAbWFuaWZlc3QuanNvblBLAQIUAxQACAAIAAAAIQDENL8RGAAAAEAGAAAMAAAAAAAAAAAAAACAAXYAAABkLzAvYW5uLmpzb25QSwUGAAAAAAIAAgB1AAAAyAAAAAAA"

    private func tmp(_ name: String) -> URL {
        FileManager.default.temporaryDirectory.appendingPathComponent("spt-\(UUID().uuidString)-\(name)")
    }

    func testCrc32() {
        XCTAssertEqual(Zip.crc32(Data("123456789".utf8)), 0xCBF4_3926)
        let a = Data("hello ".utf8), b = Data("world".utf8)
        XCTAssertEqual(Zip.crc32(b, Zip.crc32(a)), Zip.crc32(a + b))
    }

    func testReadsAndroidDeflatedZip() throws {
        let u = tmp("a.zip")
        defer { try? FileManager.default.removeItem(at: u) }
        try Data(base64Encoded: androidLike)!.write(to: u)
        let z = try Zip.Reader(url: u)
        XCTAssertEqual(z.entries.map(\.name), ["manifest.json", "d/0/ann.json"])
        let ann = try XCTUnwrap(z.data(z.entry("d/0/ann.json")!))
        XCTAssertEqual(String(decoding: ann, as: UTF8.self), String(repeating: "ابدأ", count: 200))
        let m = try XCTUnwrap(SubjectPackage.readManifest(u))
        XCTAssertEqual(SubjectPackage.subjectName(m), "CM341")
    }

    func testWriterRoundTripWithDeflateAndFile() throws {
        let src = tmp("big.bin"), u = tmp("w.zip")
        defer { [src, u].forEach { try? FileManager.default.removeItem(at: $0) } }
        var big = Data(count: 600_000)
        for i in 0..<big.count { big[i] = UInt8((i * 7) & 0xFF) }
        try big.write(to: src)
        let text = Data(String(repeating: "{\"k\":\"قيمة\"}", count: 500).utf8)
        let w = try Zip.Writer(url: u)
        try w.add("a.json", data: text, compress: true)
        try w.add("d/0/main", file: src)
        try w.finish()
        let z = try Zip.Reader(url: u)
        XCTAssertEqual(z.entry("a.json")?.method, 8)
        XCTAssertEqual(z.data(z.entry("a.json")!), text)
        XCTAssertEqual(z.data(z.entry("d/0/main")!), big)
    }

    /// ملف مقطوع (بلا فهرس): تُقرأ الملفات الكاملة بالترتيب، ومنها المضغوط بـ data descriptor (أندرويد).
    func testTruncatedFileIsReadUpToTheCut() throws {
        let u = tmp("t.zip")
        defer { try? FileManager.default.removeItem(at: u) }
        let full = Data(base64Encoded: androidLike)!
        // قطع الفهرس كله
        let cdStart = Int(full.range(of: Data([0x50, 0x4b, 0x01, 0x02]))!.lowerBound)
        try full.prefix(cdStart).write(to: u)
        XCTAssertThrowsError(try Zip.Reader(url: u))
        let z = try Zip.Reader.open(u, tolerant: true)
        XCTAssertTrue(z.truncated)
        XCTAssertEqual(z.entries.map(\.name), ["manifest.json", "d/0/ann.json"])
        XCTAssertEqual(String(decoding: try XCTUnwrap(z.data(z.entry("d/0/ann.json")!)), as: UTF8.self), String(repeating: "ابدأ", count: 200))
        XCTAssertNotNil(SubjectPackage.readManifest(u))
        // قطع داخل الملف الثاني: يبقى الأول
        try full.prefix(cdStart - 20).write(to: u)
        let z2 = try Zip.Reader.open(u, tolerant: true)
        XCTAssertEqual(z2.entries.map(\.name), ["manifest.json"])
    }

    func testVerifyCatchesMissingEntries() throws {
        let u = tmp("v.zip")
        defer { try? FileManager.default.removeItem(at: u) }
        let w = try Zip.Writer(url: u)
        try w.add("a.txt", data: Data("a".utf8))
        try w.add("b.txt", data: Data("b".utf8))
        try w.finish()
        XCTAssertNil(SubjectPackage.verify(u, expected: 2))
        XCTAssertNotNil(SubjectPackage.verify(u, expected: 3))
    }

    func testCorruptEntryIsRejected() throws {
        let u = tmp("c.zip")
        defer { try? FileManager.default.removeItem(at: u) }
        let w = try Zip.Writer(url: u)
        try w.add("x.txt", data: Data("hello world".utf8))
        try w.finish()
        var d = try Data(contentsOf: u)
        d[30 + 5 + 2] ^= 0xFF // بايت داخل المحتوى
        try d.write(to: u)
        let z = try Zip.Reader(url: u)
        XCTAssertNil(z.data(z.entry("x.txt")!))
    }

    func testPathsAndNames() {
        XCTAssertTrue(SubjectPackage.safePath("d/0/main"))
        XCTAssertFalse(SubjectPackage.safePath("../x"))
        XCTAssertFalse(SubjectPackage.safePath("/etc/x"))
        XCTAssertFalse(SubjectPackage.safePath("d//x"))
        XCTAssertEqual(SubjectPackage.mapFolder("", target: "CM"), "CM")
        XCTAssertEqual(SubjectPackage.mapFolder("A/../B", target: "CM"), "CM/A/B")
        XCTAssertEqual(SubjectPackage.rel("CM", "CM/A/B"), "A/B")
        XCTAssertEqual(SubjectPackage.rel("CM", "CM"), "")
        XCTAssertEqual(SubjectPackage.freeName("CM", taken: ["CM", "CM (2)"]), "CM (3)")
        XCTAssertEqual(SubjectPackage.fileName("a/b:c"), "a - b-c.hamish")
        for n in [EditablePDF.dataName, EditablePDF.imgPrefix + "p.png", EditablePDF.iosData, EditablePDF.iosInk + "pg1"] {
            XCTAssertEqual(SubjectPackage.attachmentName(SubjectPackage.packName(n)), n)
        }
        XCTAssertEqual(SubjectPackage.packName(EditablePDF.dataName), "ann.json")
    }

    func testExportImportRoundTrip() throws {
        let repo = Repository.shared
        let choice = PaperChoice(kind: "plain", color: 0xFFFFFFFF, size: "a4", landscape: false)
        var a = try XCTUnwrap(repo.createNote(name: "Note A", choice: choice, folder: "Pkg"))
        a.coverStyle = 13
        a.coverColor = 0xFF7A2E3B
        // ملصقات بأماكنها، منها صورة (ينتقل ملفها مع المادة)
        let pic = UIGraphicsImageRenderer(size: CGSize(width: 40, height: 40)).image { $0.fill(CGRect(x: 0, y: 0, width: 40, height: 40)) }
        let img = try XCTUnwrap(CoverFiles.saveSticker(pic))
        a.sticker = "star"
        a.stickers = [CoverSticker(key: "star", x: 0.25, y: 0.75, size: 0.2, angle: 30), CoverSticker(key: img, x: 0.5, y: 0.5, size: 0.4)]
        let b = try XCTUnwrap(repo.createNote(name: "Note B", choice: choice, folder: "Pkg/Week 1"))
        var added: [DocEntry] = []
        let u = tmp("Pkg.hamish")
        defer {
            ([a, b] + added).forEach { repo.delete($0.id) }
            try? FileManager.default.removeItem(at: u)
        }
        try SubjectPackage.write(to: u, subject: "Pkg", docs: [a, b], sections: ["Week 1"], exam: nil,
                                 cards: [Card(id: "c", front: "Q", back: "A", folder: "Pkg/Week 1")], parts: .init())
        let m = try XCTUnwrap(SubjectPackage.readManifest(u))
        XCTAssertEqual(m["sections"] as? [String], ["Week 1"])
        let metas = try XCTUnwrap(m["docs"] as? [[String: Any]])
        XCTAssertEqual(metas.count, 2)
        let r = SubjectPackage.importDocs(u, metas: metas, wanted: [0, 1], target: "Pkg (2)")
        added = r.added
        XCTAssertEqual(r.added.map(\.name), ["Note A", "Note B"])
        XCTAssertEqual(r.added.map(\.folder), ["Pkg (2)", "Pkg (2)/Week 1"])
        XCTAssertEqual(r.added[0].coverStyle, 13)
        XCTAssertEqual(r.added[0].coverColor, 0xFF7A2E3B)
        let st = r.added[0].coverSpec.allStickers
        XCTAssertEqual(st.count, 2)
        XCTAssertEqual(st.first, a.stickers[0])
        let file = try XCTUnwrap(st.last?.file)
        XCTAssertNotEqual("img:" + file, img)
        XCTAssertTrue(FileManager.default.fileExists(atPath: repo.coversDir.appendingPathComponent(file).path))
        XCTAssertEqual(r.added[1].coverSpec.allStickers, [])
        XCTAssertEqual(r.added[0].pageCount, a.pageCount)
        XCTAssertEqual(repo.loadData(r.added[1].id).pages.count, repo.loadData(b.id).pages.count)
    }
}
