import SwiftUI
import XCTest
@testable import Hamish

final class StickerArtTests: XCTestCase {
    func testEverySticker() throws {
        let all = StickerArt.groups.flatMap { $0.keys }
        XCTAssertEqual(all.count, 104)
        XCTAssertEqual(Set(all).count, 104, "مفتاح مكرر")
        XCTAssertEqual(StickerArt.groups.count, 13)
        let files = try FileManager.default.contentsOfDirectory(atPath: Bundle.main.bundlePath + "/stickers").filter { $0.hasSuffix(".txt") }
        XCTAssertEqual(Set(files.map { String($0.dropLast(4)) }), Set(all), "الملفات والمفاتيح مختلفة")
        for k in all {
            // كل سطر في الملف قطعة مقروءة: لا يسقط شيء من الرسم
            let text = try String(contentsOf: XCTUnwrap(Bundle.main.url(forResource: k, withExtension: "txt", subdirectory: "stickers")), encoding: .utf8)
            let p = StickerArt.pieces(k)
            XCTAssertEqual(p.count, text.split(separator: "\n").count, k)
            XCTAssertTrue(p.allSatisfy { $0.fill != nil || $0.stroke != nil }, k)
            let box = p.reduce(CGRect.null) { $0.union($1.path.boundingBoxOfPath) }
            XCTAssertTrue(CGRect(x: -2, y: -2, width: 104, height: 104).contains(box), "\(k) \(box)")
            let img = try XCTUnwrap(StickerArt.image(k, 96), k)
            XCTAssertGreaterThan(filled(img), 0.12, "\(k) فارغ")
        }
    }

    /// نسبة ما رُسم فعلًا من الصورة.
    private func filled(_ img: UIImage) -> Double {
        guard let g = img.cgImage else { return 0 }
        let n = 48
        var px = [UInt8](repeating: 0, count: n * n * 4)
        let c = CGContext(data: &px, width: n, height: n, bitsPerComponent: 8, bytesPerRow: n * 4, space: CGColorSpaceCreateDeviceRGB(),
                          bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
        c?.draw(g, in: CGRect(x: 0, y: 0, width: n, height: n))
        return Double(stride(from: 3, to: px.count, by: 4).filter { px[$0] > 128 }.count) / Double(n * n)
    }

    func testPathAndColors() throws {
        let p = try XCTUnwrap(StickerArt.outline("M10,20.5 L-3.25,40 Q1,2 3,4 C1,1 2,2 5,6.75 Z"))
        XCTAssertEqual(p.boundingBoxOfPath.minX, -3.25, accuracy: 0.001)
        XCTAssertEqual(p.boundingBoxOfPath.maxY, 40, accuracy: 0.001)
        XCTAssertNil(StickerArt.outline("M1,2 L3"))
        XCTAssertNil(StickerArt.outline("M1,2 A3,4 5 6"))
        XCTAssertNil(StickerArt.outline("L1,2"))
        XCTAssertNil(StickerArt.color("-"))
        XCTAssertEqual(try XCTUnwrap(StickerArt.color("1E2A4424")).alpha, 36 / 255, accuracy: 0.001)
        XCTAssertEqual(try XCTUnwrap(StickerArt.color("FF0000")).components?.first, 1)
    }

    /// دفتر محفوظ بمفتاح من العشرين القديمة: يظهر رسمه الجديد على الغلاف وعلى الصفحة.
    func testOldKeysStillShow() throws {
        let old = ["pill", "ribbon", "brain", "heart", "lungs", "dna", "germ", "tooth", "bone", "syringe",
                   "microscope", "flask", "book", "pencil", "star", "leaf", "bolt", "target", "trophy", "globe"]
        XCTAssertEqual(StickerArt.medical, old)
        for k in old {
            var spec = CoverSpec()
            spec.sticker = k
            XCTAssertEqual(spec.allStickers.map { $0.key }, [k])
            let item = ImageItem(id: "i", file: "sticker:" + k, page: "p", x: 0, y: 0, w: 100, aspect: 1)
            XCTAssertEqual(DocSession.image(docId: "none", item: item)?.size.width, 1024, k)
        }
    }

    func testCategories() {
        let cats = StickerCategories
        XCTAssertEqual(cats.prefix(13).map { $0.id }, StickerArt.groups.map { $0.id })
        XCTAssertEqual(Set(cats.map { $0.id }).count, cats.count)
        XCTAssertEqual(Set(cats.map { $0.title }).count, cats.count, "تبويبان بالاسم نفسه")
        let study = cats.first { $0.id == "study" }?.keys ?? []
        XCTAssertEqual(Array(study.prefix(6)), StickerArt.study)
        XCTAssertTrue(study.contains("📚"))
        for c in cats { XCTAssertEqual(Set(c.keys).count, c.keys.count, c.id) }
    }

    /// رسم أكبر مجموعة أول مرة لا يوقف الواجهة طويلًا (وهو خارج الخيط الرئيسي أصلًا).
    func testSpeed() {
        let t = CFAbsoluteTimeGetCurrent()
        for k in StickerArt.groups.flatMap({ $0.keys }) { _ = StickerArt.image(k, 192) }
        let ms = (CFAbsoluteTimeGetCurrent() - t) * 1000
        print("STICKERS 104 @192: \(Int(ms)) ms")
        XCTAssertLessThan(ms, 5000)
    }

    private func freshPrefs() -> (UserDefaults, StickerPrefs) {
        let name = "sticker-tests"
        let d = UserDefaults(suiteName: name)!
        d.removePersistentDomain(forName: name)
        return (d, StickerPrefs(d))
    }

    /// الأحدث استخدامًا أولًا في مجموعته، والباقي بترتيبه، والتبويبات في أماكنها، ويبقى بعد الإغلاق.
    func testOrderByLastUse() {
        let (d, p) = freshPrefs()
        let opened = p.recent
        p.use("daisy"); p.use("cat"); p.use("poppy"); p.use("daisy"); p.use("img:x.png")
        XCTAssertEqual(p.recent, ["daisy", "poppy", "cat"])
        func keys(_ q: StickerPrefs, _ id: String, _ order: [String]) -> [String] { q.visible(StickerArt.groups, order: order).first { $0.id == id }?.keys ?? [] }
        // النافذة المفتوحة لا يتبدل ترتيبها
        XCTAssertEqual(keys(p, "flowers", opened).first, "rose")
        let again = StickerPrefs(d)
        XCTAssertEqual(keys(again, "flowers", again.recent).prefix(4), ["daisy", "poppy", "rose", "hibiscus"])
        XCTAssertEqual(keys(again, "flowers", again.recent).count, 12)
        XCTAssertEqual(again.visible(StickerArt.groups, order: again.recent).map { $0.id }, StickerArt.groups.map { $0.id })
        for i in 0..<300 { p.use("k\(i)") }
        XCTAssertEqual(p.recent.count, StickerPrefs.limit)
    }

    /// الحذف من القوائم فقط: ما وُضع يبقى يظهر، والمجموعة الفارغة تختفي، والاستعادة تعيد الكل.
    func testDeleteAndRestore() {
        let (d, p) = freshPrefs()
        p.hide("rose")
        XCTAssertFalse(p.visible(StickerArt.groups, order: []).flatMap { $0.keys }.contains("rose"))
        let item = ImageItem(id: "i", file: "sticker:rose", page: "p", x: 0, y: 0, w: 100, aspect: 1)
        XCTAssertNotNil(DocSession.image(docId: "none", item: item))
        for k in StickerArt.study { p.hide(k) }
        let again = StickerPrefs(d)
        XCTAssertFalse(again.visible(StickerArt.groups, order: []).contains { $0.id == "study" })
        again.show("rose")
        XCTAssertTrue(again.visible(StickerArt.groups, order: []).flatMap { $0.keys }.contains("rose"))
        again.restoreAll()
        XCTAssertEqual(StickerPrefs(d).visible(StickerArt.groups, order: []).flatMap { $0.keys }.count, 104)
    }

    /// ما يتبع الإصبع عند السحب من الدرج: الرسم وحده في وسط الخانة، بلا خلفية ولا ظل.
    func testDraggedStickerAlone() throws {
        for k in ["rose", "📚", badgeKey("Exam", 0xFF2F6FDB)] {
            let v = try XCTUnwrap(TrayDrag.stickerView(k, cell: CGRect(x: 100, y: 50, width: 56, height: 56)), k)
            XCTAssertNil(v.backgroundColor)
            XCTAssertEqual(v.layer.shadowOpacity, 0)
            XCTAssertEqual(v.center, CGPoint(x: 128, y: 78))
            let img = try XCTUnwrap(v.image?.cgImage)
            var px = [UInt8](repeating: 9, count: 4)
            let c = CGContext(data: &px, width: 1, height: 1, bitsPerComponent: 8, bytesPerRow: 4, space: CGColorSpaceCreateDeviceRGB(),
                              bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
            c?.clear(CGRect(x: 0, y: 0, width: 1, height: 1))
            c?.draw(img, in: CGRect(x: 0, y: 1 - img.height, width: img.width, height: img.height))
            XCTAssertEqual(px[3], 0, "\(k): ركن الصورة ليس شفافًا")
        }
    }

    /// الملصق خلف الاسم: لوحة غلاف «بملصق» فوقه، والاسم يظهر فوقه في الأغلفة الأخرى.
    @MainActor func testStickerBehindTitle() throws {
        for b in [96, 192, 384, 768, 1024] { _ = StickerArt.image("sun", b) }
        let label = try XCTUnwrap(Covers.styles.first { $0.deco == .label }).id
        func render(_ style: Int, _ title: String?, _ s: CoverSticker?) throws -> [UInt8] {
            let spec = CoverSpec(style: style, color: 0xFF1F6F6B)
            let r = ImageRenderer(content: CoverArt(spec: spec, title: title, stickers: s.map { [$0] } ?? []).frame(width: 340, height: 340 / Covers.aspect))
            r.scale = 1
            let img = try XCTUnwrap(r.cgImage)
            var px = [UInt8](repeating: 0, count: img.width * img.height * 4)
            let c = CGContext(data: &px, width: img.width, height: img.height, bitsPerComponent: 8, bytesPerRow: img.width * 4,
                              space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
            c?.draw(img, in: CGRect(x: 0, y: 0, width: img.width, height: img.height))
            return px
        }
        let u = 340 / Covers.boxW
        func at(_ px: [UInt8], _ x: CGFloat, _ y: CGFloat) -> [Int] { let i = (Int(y * u) * 340 + Int(x * u)) * 4; return px[i..<i + 3].map { Int($0) } }
        // ملصق كبير مركزه وسط لوحة الاسم
        let big = CoverSticker(key: "sun", x: 90 / CoverSticker.faceW, y: 58 / CoverSticker.faceH, size: 0.9)
        let plain = try render(label, nil, nil), under = try render(label, nil, big)
        XCTAssertEqual(at(under, 60, 50), at(plain, 60, 50), "الملصق فوق لوحة الاسم")
        XCTAssertNotEqual(at(under, 90, 100), at(plain, 90, 100), "الملصق لا يظهر خارج اللوحة")
        // غلاف بلا لوحة: مكان الاسم مقصوص من الملصق، فهو مطابق للغلاف بلا ملصق، والملصق يظهر حوله
        let low = CoverSticker(key: "sun", x: 100 / CoverSticker.faceW, y: 178 / CoverSticker.faceH, size: 0.9)
        let flat = try XCTUnwrap(Covers.styles.first { $0.deco == .none && $0.spine == .flat }).id
        let clean = try render(flat, "Pharmacology", nil), cut = try render(flat, "Pharmacology", low)
        for y in stride(from: 173, through: 183, by: 1) {
            for x in stride(from: 112, through: 147, by: 1) {
                let p = at(clean, CGFloat(x), CGFloat(y)), q = at(cut, CGFloat(x), CGFloat(y))
                XCTAssertTrue(zip(p, q).allSatisfy { abs($0 - $1) <= 3 }, "\(x),\(y): \(p) \(q)")
            }
        }
        XCTAssertNotEqual(at(cut, 100, 155), at(clean, 100, 155), "الملصق لا يظهر فوق الاسم")
        // بلا اسم ظاهر: لا قص
        XCTAssertNotEqual(at(try render(flat, nil, low), 130, 178), at(try render(flat, nil, nil), 130, 178))
    }

    /// بعد كل تبديل تبويب يبقى سحب الملصق مركبًا على الدرج، ويُعرف الملصق تحت الإصبع.
    @MainActor func testTrayDragAfterSwitchingTabs() throws {
        final class Tab: ObservableObject { @Published var id = "study" }
        struct Tray: View {
            @ObservedObject var tab: Tab
            var body: some View {
                ScrollView {
                    LazyVGrid(columns: Array(repeating: GridItem(.flexible()), count: 4)) {
                        ForEach(StickerArt.groups.first { $0.id == tab.id }?.keys ?? [], id: \.self) { k in
                            Button {} label: { Color.red.frame(width: 56, height: 56) }.trayDraggable(.sticker(k))
                        }
                    }
                    .background(TrayDragInstaller())
                }
                .id(tab.id)
            }
        }
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let w = UIWindow(windowScene: scene)
        w.frame = CGRect(x: 0, y: 0, width: 290, height: 400)
        let tab = Tab()
        w.rootViewController = UIHostingController(rootView: Tray(tab: tab))
        w.isHidden = false
        defer { w.isHidden = true }
        func scrolls(_ v: UIView) -> [UIScrollView] { (v as? UIScrollView).map { [$0] } ?? v.subviews.flatMap(scrolls) }
        for id in ["study", "animals", "landscapes", "flowers", "landscapes"] {
            tab.id = id
            RunLoop.main.run(until: Date() + 0.7)
            let l = scrolls(w)
            XCTAssertEqual(l.count, 1, id)
            XCTAssertTrue(l.allSatisfy { ($0.gestureRecognizers ?? []).contains { $0 is TraySidewaysPan } }, "\(id) بلا سحب")
            let sv = try XCTUnwrap(l.first)
            let p = sv.convert(CGPoint(x: 36, y: 28), to: nil)
            guard case .sticker(let k)? = TrayDrag.shared.item(at: p)?.payload else { XCTFail("\(id) لا ملصق تحت الإصبع"); continue }
            XCTAssertEqual(k, StickerArt.groups.first { $0.id == id }?.keys.first)
        }
    }
}
