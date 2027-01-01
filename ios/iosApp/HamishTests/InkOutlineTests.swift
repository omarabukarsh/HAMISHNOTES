import XCTest
@testable import Hamish

/// قلم الحبر والفرشاة كحدّ واحد: لا ثقوب داخل الخط، لا زوائد خارجه، والخط الحي يطابق المحفوظ.
final class InkOutlineTests: XCTestCase {
    private func winding(_ polys: [[CGPoint]], _ q: CGPoint) -> Int {
        var w = 0
        for poly in polys {
            for i in poly.indices {
                let a = poly[i], b = poly[(i + 1) % poly.count]
                let side = (b.x - a.x) * (q.y - a.y) - (q.x - a.x) * (b.y - a.y)
                if a.y <= q.y { if b.y > q.y && side > 0 { w += 1 } } else if b.y <= q.y && side < 0 { w -= 1 }
            }
        }
        return w
    }

    private func distSeg(_ p: CGPoint, _ a: CGPoint, _ b: CGPoint) -> CGFloat {
        let dx = b.x - a.x, dy = b.y - a.y, l2 = dx * dx + dy * dy
        let t = l2 > 0 ? min(1, max(0, ((p.x - a.x) * dx + (p.y - a.y) * dy) / l2)) : 0
        return hypot(p.x - (a.x + t * dx), p.y - (a.y + t * dy))
    }

    private func check(_ pts: [InkPt], width: CGFloat, tool: Tool = .fountain, file: StaticString = #filePath, line: UInt = #line) {
        let polys = InkOutline.polygons(pts, width: width, tool: tool)
        let (base, gain) = InkOutline.params(tool)
        let ws = pts.map { width * (base + gain * $0.p) }
        let wMin = ws.min()!, wMax = ws.max()!
        // داخل الخط: نقاط قريبة من مساره كلها مملوءة
        for i in 1..<pts.count {
            for k in 0..<4 {
                let u = CGFloat(k) / 4
                let c = CGPoint(x: pts[i - 1].x + (pts[i].x - pts[i - 1].x) * u, y: pts[i - 1].y + (pts[i].y - pts[i - 1].y) * u)
                for a in stride(from: 0.0, to: 2 * Double.pi, by: Double.pi / 2) {
                    let q = CGPoint(x: c.x + CGFloat(cos(a)) * wMin * 0.25, y: c.y + CGFloat(sin(a)) * wMin * 0.25)
                    XCTAssertNotEqual(winding(polys, q), 0, "hole at \(q)", file: file, line: line)
                }
            }
        }
        // خارج الخط: لا شيء أبعد من نصف السماكة بهامش
        let lim = wMax / 2 * 1.35 + 0.4
        let xs = pts.map { $0.x }, ys = pts.map { $0.y }
        var y = ys.min()! - wMax * 2
        while y < ys.max()! + wMax * 2 {
            var x = xs.min()! - wMax * 2
            while x < xs.max()! + wMax * 2 {
                let q = CGPoint(x: x, y: y)
                var d = CGFloat.infinity
                for i in 1..<pts.count { d = min(d, distSeg(q, pts[i - 1].cg, pts[i].cg)) }
                if d > lim { XCTAssertEqual(winding(polys, q), 0, "excess at \(q)", file: file, line: line) }
                x += 0.5
            }
            y += 0.5
        }
        // الخط الحي (تدريجي) = المحفوظ
        let b = InkOutline.Builder(width: width, tool: tool)
        var live: [[CGPoint]] = []
        for p in pts { live += b.add(p.cg, pressure: p.p) }
        live += b.tail()
        XCTAssertEqual(live, polys, file: file, line: line)
    }

    /// انتشار الحبر: الجديد أنحف، وبعد اكتماله يطابق المحفوظ، ولا يُثبَّت شيء قبل اكتماله.
    func testSpread() {
        XCTAssertEqual(InkSpread.factor(0), 0.7, accuracy: 0.001)
        XCTAssertEqual(InkSpread.factor(InkSpread.time), 1)
        XCTAssertEqual(InkSpread.factor(InkSpread.time / 2), 0.9625, accuracy: 0.001)
        let pts = (0...300).map { i in InkPt(CGFloat(i) * 0.8, 20 + 8 * sin(CGFloat(i) * 0.06), 0.5) }
        let b = InkOutline.Builder(width: 2.5, tool: .fountain, spread: true)
        var t: TimeInterval = 100
        for p in pts { t += 1.0 / 240; b.add(p.cg, pressure: p.p, at: t) }
        XCTAssertTrue(b.young(t))
        func height(_ polys: [[CGPoint]], near x: CGFloat) -> CGFloat {
            let ys = polys.flatMap { $0 }.filter { abs($0.x - x) < 0.8 }.map(\.y)
            return (ys.max() ?? 0) - (ys.min() ?? 0)
        }
        let full = InkOutline.polygons(pts, width: 2.5, tool: .fountain), now = b.committed + b.tail(now: t)
        XCTAssertLessThan(height(now, near: 239), height(full, near: 239) * 0.9)
        XCTAssertEqual(height(now, near: 120), height(full, near: 120), accuracy: 0.01)
        t += InkSpread.time + 0.001
        XCTAssertFalse(b.young(t))
        _ = b.advance(t)
        XCTAssertEqual(b.committed + b.tail(now: t), full)
    }

    func testStraight() { check((0...60).map { InkPt(CGFloat($0) * 1.5, 10, 0.5) }, width: 2) }

    func testCurveWithPressure() {
        check((0...200).map { i in InkPt(CGFloat(i) * 0.5, 20 + 8 * sin(CGFloat(i) * 0.08), 0.3 + 0.4 * abs(sin(CGFloat(i) * 0.05))) }, width: 2.5)
    }

    func testLoopTighterThanWidth() {
        check((0...80).map { i in let a = CGFloat(i) * 0.15; return InkPt(30 + 1.2 * cos(a) + CGFloat(i) * 0.05, 30 + 1.2 * sin(a), 0.6) }, width: 3)
    }

    func testSharpCorners() {
        check((0...120).map { i in let k = i % 20; return InkPt(CGFloat(i) * 0.4, CGFloat(k < 10 ? k : 20 - k) * 1.2, 0.5) }, width: 2)
    }

    func testPressureInJumps() {
        check((0...150).map { i in InkPt(CGFloat(i) * 0.6, 15, CGFloat((i / 5) % 2 == 0 ? 0.2 : 0.9)) }, width: 3, tool: .brush)
    }

    func testJitterAtEnd() {
        var pts = (0...50).map { InkPt(CGFloat($0) * 0.8, 10, 0.5) }
        for k in 0..<20 { pts.append(InkPt(40 + CGFloat(k % 3) * 0.05, 10 + CGFloat(k % 2) * 0.05, 0.3)) }
        check(pts, width: 2.5)
    }

    func testSinglePointIsADot() {
        let polys = InkOutline.polygons([InkPt(1, 1, 0.5)], width: 2, tool: .fountain)
        XCTAssertEqual(polys.count, 1)
        XCTAssertNotEqual(winding(polys, CGPoint(x: 1, y: 1)), 0)
    }
}
