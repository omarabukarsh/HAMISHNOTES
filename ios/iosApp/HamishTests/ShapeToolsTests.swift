import XCTest
@testable import Hamish

/// الخطوط المتصلة، والسهم قرب شكل، وتغيير الحجم قبل رفع القلم، ومقابض التحديد، ومسح الملء وحده.
final class ShapeToolsTests: XCTestCase {
    private let W: CGFloat = 600
    private func p(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: x, y: y) }
    private func ln(_ i: Int, _ a: CGPoint, _ b: CGPoint) -> Joints.Line { Joints.Line(id: i, a: a, b: b) }

    private func box(_ r: CGRect, filled: Bool = false) -> InkStroke {
        var s = InkStroke(points: [p(r.minX, r.minY), p(r.maxX, r.minY), p(r.maxX, r.maxY), p(r.minX, r.maxY), p(r.minX, r.minY)], color: 0xFF333333, width: 2, t: 3)
        s.shapeFill = filled
        return s
    }

    func testLineEndSnapsToAnotherEnd() {
        let l = [ln(0, p(100, 100), p(300, 100))]
        XCTAssertEqual(Joints.place(l, from: p(200, 300), to: p(306, 105), reach: 14, W: W), p(300, 100))
        XCTAssertEqual(Joints.place(l, from: p(200, 300), to: p(350, 160), reach: 14, W: W), p(350, 160))
        XCTAssertEqual(Joints.nearestEnd(l, p(104, 97), reach: 14), p(100, 100))
        XCTAssertNil(Joints.nearestEnd(l, p(130, 100), reach: 14))
    }

    func testStopsAtKnownAngles() {
        let l = [ln(0, p(100, 100), p(300, 100))]
        // 88° مع الخط الملتصق بالبداية تصير 90
        let a = 88 * CGFloat.pi / 180
        let e = Joints.place(l, from: p(100, 100), to: p(100 + 200 * cos(a), 100 + 200 * sin(a)), reach: 14, W: W)
        XCTAssertEqual(e.x, 100, accuracy: 0.01)
        XCTAssertEqual(e.y, 300, accuracy: 0.01)
        let far = p(100 + 200 * cos(1.2), 100 + 200 * sin(1.2))
        XCTAssertEqual(Joints.place(l, from: p(100, 100), to: far, reach: 14, W: W), far)
    }

    func testAnglesOfTriangleAndCrossing() {
        let t = [ln(0, p(0, 0), p(100, 0)), ln(1, p(100, 0), p(0, 100)), ln(2, p(0, 100), p(0, 0))]
        XCTAssertEqual(Joints.angles(t, W: W).map { $0.degrees }.sorted(), [45, 45, 90])
        XCTAssertTrue(Joints.freeEnds(t, W: W).isEmpty)
        let x = [ln(0, p(0, 0), p(200, 0)), ln(1, p(50, -100), p(150, 100))]
        let c = Joints.angles(x, W: W)
        XCTAssertEqual(c.count, 1)
        XCTAssertEqual(c.first?.degrees, 63)
        XCTAssertEqual(c.first?.at.x ?? 0, 100, accuracy: 0.01)
        // ثلاثة خطوط من نقطة واحدة: زاوية بين كل اثنين متجاورين
        let y = [ln(0, p(300, 300), p(400, 300)), ln(1, p(300, 300), p(300, 400)), ln(2, p(300, 300), p(200, 300))]
        XCTAssertEqual(Joints.angles(y, W: W).map { $0.degrees }, [90, 90])
    }

    func testKnobMovesOnlyWhenTouchedOnIt() {
        let l = [ln(0, p(100, 100), p(300, 100))], page = CGSize(width: 600, height: 800)
        XCTAssertEqual(Joints.grab(l, p(321, 101), gap: 20, reach: 14, margin: 10, page: page)?.first, false)
        XCTAssertNil(Joints.grab(l, p(302, 100), gap: 20, reach: 14, margin: 10, page: page))   // على الطرف نفسه: خط جديد
    }

    func testJointIsSaved() throws {
        var s = InkStroke(points: [p(1, 2), p(3, 4)], color: 0xFF000000, width: 2, t: 9)
        s.joint = true
        let back = try XCTUnwrap(InkDrawing.load(InkDrawing(strokes: [s]).dataRepresentation()))
        XCTAssertTrue(back.strokes[0].joint)
        let o = AStroke(s, width: 600).json
        XCTAssertEqual(o["jn"] as? Bool, true)
        XCTAssertEqual(AStroke(json: o)?.jn, true)
        XCTAssertEqual(Joints.lines([s, box(CGRect(x: 0, y: 0, width: 9, height: 9))]).count, 1)
    }

    func testArrowPointsAtShapeAndStopsBefore() throws {
        let b = box(CGRect(x: 300, y: 100, width: 100, height: 100))
        let h = try XCTUnwrap(ArrowSnap.find([b], from: p(100, 150), to: p(296, 140), width: 2, W: W))
        XCTAssertEqual(h.tip.y, 150, accuracy: 0.01)
        XCTAssertEqual(h.tip.x, 300 - 0.008 * W - 2, accuracy: 0.01)
        XCTAssertNil(ArrowSnap.find([b], from: p(100, 150), to: p(200, 150), width: 2, W: W))
        XCTAssertNil(ArrowSnap.find([b], from: p(350, 150), to: p(398, 150), width: 2, W: W))   // يبدأ من داخله
        // نقاط الطبقة ضعف نقاط الصفحة
        let z = try XCTUnwrap(ArrowSnap.find([b], from: p(200, 300), to: p(592, 280), width: 4, W: W * 2, k: 2))
        XCTAssertEqual(z.tip.x, h.tip.x * 2, accuracy: 0.01)
    }

    func testEraserRemovesFillOnly() {
        let b = box(CGRect(x: 0, y: 0, width: 100, height: 100), filled: true)
        for r in [InkErase.whole([b], at: p(50, 50), radius: 9), InkErase.area([b], at: p(50, 50), radius: 9)] {
            XCTAssertEqual(r?.count, 1)
            XCTAssertEqual(r?.first?.shapeFill, false)
            XCTAssertEqual(r?.first?.pts, b.pts)
        }
        XCTAssertEqual(InkErase.whole([b], at: p(0, 50), radius: 5)?.count, 0)
        // رأس السهم المغلق يُمسح كله
        var head = InkStroke(points: StrokeKit.arrow(.closed, tip: p(100, 50), from: p(0, 50), width: 6) ?? [], color: 0xFF000000, width: 0.1)
        head.shapeFill = true
        head.fillAlpha = 1
        XCTAssertTrue(head.isArrowHead)
        XCTAssertFalse(b.isArrowHead)
        XCTAssertEqual(InkErase.whole([head], at: p(85, 50), radius: 0.5)?.count, 0)
    }

    func testHoldThenDragResizes() {
        let sq = [box(CGRect(x: 100, y: 100, width: 100, height: 100)).pts.map { $0.cg }]
        let big = HoldResize.apply(sq, from: p(200, 150), to: p(250, 150), W: W)
        XCTAssertEqual(big[0][0], p(50, 50))
        let line = HoldResize.apply([[p(100, 100), p(200, 100)]], from: p(200, 100), to: p(100, 300), W: W)
        XCTAssertEqual(line[0][0], p(100, 100))
        XCTAssertEqual(line[0][1].x, 100, accuracy: 0.001)
        XCTAssertEqual(line[0][1].y, 300, accuracy: 0.001)
    }

    func testFrameHandles() {
        let b = CGRect(x: 100, y: 100, width: 200, height: 100)
        XCTAssertEqual(LassoFrame.cornerAt(b, p(98, 97)), 0)
        XCTAssertEqual(LassoFrame.cornerAt(b, p(303, 98)), 1)
        XCTAssertEqual(LassoFrame.cornerAt(b, p(305, 204)), 2)
        XCTAssertEqual(LassoFrame.cornerAt(b, p(95, 205)), 3)
        XCTAssertNil(LassoFrame.cornerAt(b, p(200, 150)))
        XCTAssertEqual(LassoFrame.knob(b, height: 800), p(200, 66))
        XCTAssertEqual(LassoFrame.knob(CGRect(x: 0, y: 10, width: 100, height: 100), height: 800).y, 144)
        XCTAssertEqual(LassoFrame.knob(CGRect(x: 0, y: 10, width: 100, height: 780), height: 800).y, 44)
    }
}
