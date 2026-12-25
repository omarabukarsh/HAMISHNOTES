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

    func testOnlyAnglesOfTheMovingLine() {
        let t = [ln(0, p(0, 0), p(100, 0)), ln(1, p(100, 0), p(0, 100)), ln(2, p(0, 100), p(0, 0)), ln(3, p(300, 300), p(400, 300))]
        XCTAssertEqual(Joints.angles(t, W: W, of: 1).map { $0.degrees }, [45, 45])
        XCTAssertTrue(Joints.angles(t, W: W, of: 3).isEmpty)
    }

    /// الرقم في فتحة القوس، والقائمة مربع، والضيقة قوسها كامل والرقم بعده.
    func testAngleDrawing() {
        func a(_ deg: CGFloat, from: CGFloat = 0) -> Joints.Angle { Joints.Angle(at: p(100, 100), from: from, sweep: deg * .pi / 180, room: 200) }
        func far(_ q: CGPoint) -> CGFloat { hypot(q.x - 100, q.y - 100) }
        let size = CGSize(width: 28, height: 16)
        let wide = JointOverlay.draw(a(120), text: size)
        XCTAssertEqual(far(wide.label), 34, accuracy: 0.01)
        let box = CGRect(x: wide.label.x - 14, y: wide.label.y - 8, width: 28, height: 16)
        let line = wide.path.copy(strokingWithWidth: 1.8, lineCap: .round, lineJoin: .round, miterLimit: 10)
        for x in stride(from: box.minX, through: box.maxX, by: 1) { for y in stride(from: box.minY, through: box.maxY, by: 1) { XCTAssertFalse(line.contains(CGPoint(x: x, y: y))) } }
        XCTAssertGreaterThan(far(JointOverlay.draw(a(30), text: size).label), 34 + 10)
        // 13 درجة: الرقم بين الخطين لا فوقهما
        let thin = JointOverlay.draw(a(13, from: -13 * .pi / 180), text: size).label
        XCTAssertLessThan(thin.y + 8, 100)
        XCTAssertGreaterThan(thin.y - 8, 100 - tan(13 * .pi / 180) * (thin.x - 14 - 100))
        let sq = JointOverlay.draw(a(-90), text: size)
        XCTAssertEqual(sq.path.boundingBoxOfPath, CGRect(x: 100, y: 85, width: 15, height: 15))
        XCTAssertGreaterThan(sq.label.x, 115)
        XCTAssertLessThan(sq.label.y, 85)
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

    func testArrowTurnsToTheNearestEdgePoint() throws {
        let b = box(CGRect(x: 0.6 * W, y: 0.4 * W, width: 0.2 * W, height: 0.2 * W)), a = p(0.2 * W, 0.3 * W)
        let h = try XCTUnwrap(ArrowSnap.find([b], from: a, to: p(0.58 * W, 0.5 * W), W: W))
        XCTAssertEqual(h.target, 0)
        XCTAssertEqual(h.angle, 0, accuracy: 0.001)
        XCTAssertEqual(h.pull, 1, accuracy: 0.001)
        // يميل بالتدريج كلما اقترب، ولا يتأثر بعيدًا
        let pulls = (0...50).map { ArrowSnap.find([b], from: a, to: p((0.54 + CGFloat($0) * 0.001) * W, 0.5 * W), W: W)?.pull ?? 0 }
        XCTAssertEqual(pulls[0], 0)
        for (x, y) in zip(pulls, pulls.dropFirst()) { XCTAssertTrue(y >= x && y - x < 0.1) }
        // عبور الحافة لا يقلب الاتجاه
        for x in [0.599, 0.6, 0.601, 0.62] as [CGFloat] {
            XCTAssertEqual(try XCTUnwrap(ArrowSnap.find([b], from: a, to: p(x * W, 0.5 * W), W: W)).angle, 0, accuracy: 0.01)
        }
        // يبدأ من داخله
        XCTAssertNil(ArrowSnap.find([b], from: p(0.7 * W, 0.5 * W), to: p(0.81 * W, 0.5 * W), W: W))
        // نقاط الطبقة ضعف نقاط الصفحة
        let z = try XCTUnwrap(ArrowSnap.find([b], from: p(0.4 * W, 0.6 * W), to: p(1.16 * W, W), W: W * 2, k: 2))
        XCTAssertEqual(z.pull, h.pull, accuracy: 0.001)
        XCTAssertEqual(ArrowSnap.turned(3, ArrowSnap.Hit(target: 0, angle: -3, pull: 0.5)), .pi, accuracy: 0.001)
    }

    /// الشكل فوق الطرف: المنكسر والمنحني يدخلانه من أسفل، والطرف حيث القلم.
    func testElbowAndCurveEnterTheShape() throws {
        let r = box(CGRect(x: 0.5 * W, y: 0.2 * W, width: 0.3 * W, height: 0.2 * W))
        let a = p(0.2 * W, 0.3 * W), b = p(0.6 * W, 0.42 * W)
        let hit = try XCTUnwrap(ArrowSnap.find([r], from: a, to: b, W: W))
        let e = try XCTUnwrap(ArrowSnap.elbow(a, b, hit, head: 10))
        XCTAssertEqual(e.count, 4)
        XCTAssertEqual(e.first, a)
        XCTAssertEqual(e.last, b)
        for (x, y) in zip(e, e.dropFirst()) { XCTAssertTrue(x.x == y.x || x.y == y.y) }
        XCTAssertLessThan(b.y, e[2].y)
        XCTAssertEqual(b.x, e[2].x)
        // من الجانب: زاوية واحدة
        let s = p(0.48 * W, 0.35 * W)
        XCTAssertEqual(ArrowSnap.elbow(a, s, try XCTUnwrap(ArrowSnap.find([r], from: a, to: s, W: W)), head: 10)?.count, 3)
        let c = ArrowSnap.curve(a, b, hit)
        XCTAssertEqual(atan2(b.y - c.m.y, b.x - c.m.x), -.pi / 2, accuracy: 0.05)
        // بلا شكل: كما كان
        let n = ArrowSnap.curve(a, b, nil)
        XCTAssertEqual(n.m.x, a.x + (b.x - a.x) * 0.62, accuracy: 0.001)
        XCTAssertEqual(n.m.y, b.y, accuracy: 0.001)
        XCTAssertEqual(n.c2.x, a.x + (n.m.x - a.x) * 0.4, accuracy: 0.001)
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
