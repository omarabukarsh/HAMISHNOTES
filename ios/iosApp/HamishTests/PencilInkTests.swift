import XCTest
@testable import Hamish

/// قلم الرصاص: حبيبات ثابتة على الصفحة، والضغط يغيّر الغمق والعرض، في الصور وPDF.
final class PencilInkTests: XCTestCase {
    private func stroke(_ pressure: CGFloat, width: CGFloat = 6, y: CGFloat = 50) -> InkStroke {
        InkStroke(pts: stride(from: CGFloat(10), through: 190, by: 5).map { InkPt($0, y, pressure) }, color: 0xFF000000, width: width, tool: .pencil, t: 1)
    }

    /// شفافية كل بكسل.
    private func alpha(_ img: UIImage) throws -> (a: [UInt8], w: Int, h: Int) {
        let cg = try XCTUnwrap(img.cgImage)
        var d = [UInt8](repeating: 0, count: cg.width * cg.height * 4)
        d.withUnsafeMutableBytes { b in
            let c = CGContext(data: b.baseAddress, width: cg.width, height: cg.height, bitsPerComponent: 8, bytesPerRow: cg.width * 4,
                              space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
            c?.draw(cg, in: CGRect(x: 0, y: 0, width: cg.width, height: cg.height))
        }
        return (stride(from: 3, to: d.count, by: 4).map { d[$0] }, cg.width, cg.height)
    }

    func testGrainIsEvenAndFixed() {
        let g = PencilInk.grainValues(64)
        XCTAssertEqual(g.min(), 0)
        XCTAssertEqual(g.max(), 1)
        XCTAssertEqual(g.reduce(0, +) / Float(g.count), 0.5, accuracy: 0.001)
        XCTAssertEqual(g, PencilInk.grainValues(64))
    }

    func testPressureDarkensAndWidens() throws {
        let r = CGRect(x: 0, y: 30, width: 200, height: 40)
        func measure(_ p: CGFloat) throws -> (sum: Int, rows: Int, holes: Int) {
            let m = try alpha(InkDrawing(strokes: [stroke(p)]).lightImage(from: r, scale: 4))
            var rows = 0
            for y in 0..<m.h where (0..<m.w).contains(where: { m.a[y * m.w + $0] > 20 }) { rows += 1 }
            let mid = (m.h / 2) * m.w
            return (m.a.reduce(0) { $0 + Int($1) }, rows, (m.w / 4..<m.w * 3 / 4).filter { m.a[mid + $0] < 90 }.count)
        }
        let light = try measure(0.2), hard = try measure(0.9)
        XCTAssertGreaterThan(hard.sum, light.sum * 2)
        XCTAssertGreaterThan(hard.rows, light.rows)
        XCTAssertGreaterThan(light.holes, 20, "الخفيف يترك فراغات من حبيبات الورق")
        XCTAssertLessThan(hard.holes, light.holes)
    }

    /// الجزء نفسه من الصفحة هو نفسه مهما كان المستطيل المرسوم (الرسم الجزئي، والمربعات).
    func testGrainStaysOnPage() throws {
        let d = InkDrawing(strokes: [stroke(0.5, width: 12)])
        let whole = try alpha(d.lightImage(from: CGRect(x: 0, y: 30, width: 200, height: 40), scale: 4))
        let part = try alpha(d.lightImage(from: CGRect(x: 50, y: 40, width: 60, height: 20), scale: 4))
        var worst = 0
        for y in 0..<part.h { for x in 0..<part.w {
            worst = max(worst, abs(Int(part.a[y * part.w + x]) - Int(whole.a[(y + 40) * whole.w + x + 200])))
        } }
        XCTAssertLessThanOrEqual(worst, 3)
    }

    /// في PDF: الرصاص صورة شفافة، لا مربع أسود.
    func testPdfKeepsPencil() throws {
        let data = UIGraphicsPDFRenderer(bounds: CGRect(x: 0, y: 0, width: 200, height: 100)).pdfData { c in
            c.beginPage()
            InkDrawing(strokes: [self.stroke(0.6)]).draw(in: c.cgContext)
        }
        let page = try XCTUnwrap(CGPDFDocument(CGDataProvider(data: data as CFData)!)?.page(at: 1))
        let f = UIGraphicsImageRendererFormat(); f.scale = 4; f.opaque = false
        let img = UIGraphicsImageRenderer(size: CGSize(width: 200, height: 100), format: f).image { c in
            c.cgContext.translateBy(x: 0, y: 100); c.cgContext.scaleBy(x: 1, y: -1)
            c.cgContext.drawPDFPage(page)
        }
        let m = try alpha(img)
        let dark = m.a.filter { $0 > 100 }.count
        XCTAssertGreaterThan(dark, 2000)
        XCTAssertLessThan(dark, 200 * 8 * 16)
        XCTAssertEqual(m.a[10 * m.w + 400], 0)
        // الخط في مكانه (y = 50) لا مقلوبًا
        XCTAssertGreaterThan((300..<500).map { Int(m.a[200 * m.w + $0]) }.reduce(0, +), 3000)
    }

    func testDrawingSpeed() {
        let many = InkDrawing(strokes: (0..<300).map { i in
            InkStroke(pts: (0..<30).map { InkPt(CGFloat(i % 20) * 28 + CGFloat($0) * 0.7, CGFloat(i / 20) * 40 + 20 + 8 * sin(CGFloat($0)), 0.5) }, width: 1.5, tool: .pencil)
        })
        let t = CACurrentMediaTime()
        _ = many.lightImage(from: CGRect(x: 0, y: 0, width: 600, height: 800), scale: 3)
        print("PENCIL-300 \(Int((CACurrentMediaTime() - t) * 1000)) ms")
    }
}
