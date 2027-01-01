import XCTest
@testable import Hamish

/// «المسح بالخربشة»: ما يُعدّ فركًا وما يُمسح به (RubEraseTest.kt في أندرويد).
final class RubEraseTests: XCTestCase {
    private func p(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: x, y: y) }
    private func line(_ v: [CGPoint]) -> [CGPoint] {
        var out = [v[0]]
        for (a, b) in zip(v, v.dropFirst()) {
            for k in 1...8 { let t = CGFloat(k) / 8; out.append(p(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)) }
        }
        return out
    }
    private func ink(_ v: [CGPoint], _ tool: Tool = .fountain, shape: Bool = false) -> InkStroke {
        InkStroke(pts: line(v).map { InkPt($0) }, width: 2, tool: tool, shape: shape)
    }
    /// خربشة أفقية تنزل من y0 إلى y1 في n تمريرات.
    private func zigzag(_ x0: CGFloat, _ x1: CGFloat, _ y0: CGFloat, _ y1: CGFloat, _ n: Int) -> [CGPoint] {
        line((0...n).map { p($0 % 2 == 0 ? x0 : x1, y0 + (y1 - y0) * CGFloat($0) / CGFloat(n)) })
    }
    private func rub(_ path: [CGPoint], _ inks: [InkStroke], canErase: @escaping (InkStroke) -> Bool = { _ in true }) -> RubErase {
        let r = RubErase(inks, penWidth: 2, unit: 1, canErase: canErase)
        path.forEach { r.add($0) }
        r.end()
        return r
    }
    private var word: InkStroke { ink([p(110, 100), p(120, 80), p(130, 100), p(140, 80), p(150, 100)]) }

    func testFourPassesErase() {
        for n in 1...3 { XCTAssertFalse(rub(zigzag(100, 160, 82, 98, n), [word]).rubbing, "\(n)") }
        for n in 4...8 { XCTAssertEqual(rub(zigzag(100, 160, 82, 98, n), [word]).covered, [0], "\(n)") }
        // في أي اتجاه
        XCTAssertEqual(rub(line((0..<8).map { p(108 + CGFloat($0) * 6, $0 % 2 == 0 ? 105 : 72) }), [word]).covered, [0])
    }

    func testOtherMovementsStayDrawing() {
        let loops = (0...200).map { i -> CGPoint in let a = CGFloat(i) / 200 * 12 * .pi; return p(130 + 25 * cos(a), 90 + 12 * sin(a)) }
        XCTAssertFalse(rub(loops, [word]).rubbing)
        // كتابة: wwww بأسنان واسعة، وأسنان السين المتصلة، و m
        XCTAssertFalse(rub(line((0..<9).map { p(110 + CGFloat($0) * 12, $0 % 2 == 0 ? 80 : 100) }), [word]).rubbing)
        // W ضيقة وطويلة: أربع حركات متباعدة، ليست فركًا؛ والخامسة تكفي
        for (n, on) in [(4, false), (5, true)] {
            XCTAssertEqual(rub(line((0...n).map { p(112 + CGFloat($0) * 6, $0 % 2 == 0 ? 72 : 105) }), [word]).rubbing, on)
        }
        let teeth = (0...120).map { i -> CGPoint in let t = CGFloat(i) / 120; return p(170 - 70 * t, 90 + 7 * sin(t * 8 * .pi)) }
        XCTAssertFalse(rub(teeth, [word]).rubbing)
        let m = (0...120).map { i -> CGPoint in let t = CGFloat(i) / 120; return p(110 + 45 * t, 100 - 20 * abs(sin(t * 3 * .pi))) }
        XCTAssertFalse(rub(m, [word]).rubbing)
        // تظليل سريع في مكان فارغ، أو داخل شكل: رسم
        XCTAssertTrue(rub(zigzag(300, 360, 82, 140, 14), [word]).covered.isEmpty)
        let box = InkStroke(points: [p(300, 80), p(360, 80), p(360, 140), p(300, 140), p(300, 80)], color: 0xFF000000, width: 2)
        XCTAssertTrue(rub(zigzag(296, 364, 82, 138, 14), [box]).covered.isEmpty)
    }

    func testOnlyWhatWasRubbedGoes() {
        // جار لمسه طرف الخربشة فقط، وآخر بعيد، ونقطة صغيرة تحتها
        let near = ink([p(161, 75), p(161, 105)]), far = ink([p(200, 80), p(220, 100)]), dot = ink([p(130, 88), p(130.5, 88)])
        XCTAssertEqual(rub(zigzag(100, 160, 82, 98, 7), [near, word, far, dot]).covered, [1, 3])
    }

    /// نقطة بين تمريرتين متباعدتين قليلًا تُمسح، وما هو خارج الفرك أو بين تمريرتين بعيدتين يبقى.
    func testDotBetweenPasses() {
        func dot(_ y: CGFloat) -> InkStroke { ink([p(130, y), p(131.5, y)]) }
        for y in stride(from: CGFloat(78), through: 116, by: 1) {
            XCTAssertEqual(rub(zigzag(100, 160, 70, 124, 7), [dot(y)]).covered, [0], "\(y)")
        }
        XCTAssertTrue(rub(zigzag(100, 160, 70, 124, 7), [dot(134), dot(60)]).covered.isEmpty)
        XCTAssertTrue(rub(zigzag(100, 160, 60, 200, 5), [dot(130)]).covered.isEmpty)
    }

    func testNeverShapesHighlighterOrFilteredInk() {
        let z = zigzag(100, 160, 82, 98, 7)
        var pencil = word
        pencil.tool = .pencil
        var high = word
        high.tool = .highlighter
        var shape = word
        shape.shape = true
        XCTAssertEqual(rub(z, [pencil, high, shape]).covered, [0])
        XCTAssertTrue(rub(z, [pencil], canErase: { $0.tool != .pencil }).covered.isEmpty)
        XCTAssertFalse(RubErase.works(with: .pencil))
        XCTAssertFalse(RubErase.works(with: .highlighter))
        XCTAssertTrue(RubErase.works(with: .ballpoint))
    }

    func testPartModeKeepsTheRest() {
        let long = ink([p(50, 90), p(400, 90)]), r = rub(zigzag(100, 160, 82, 98, 7), [word, long])
        XCTAssertEqual(r.covered, [0, 1])
        XCTAssertTrue(r.result(area: false).isEmpty)
        let rest = r.result(area: true).filter { $0.pointBounds.width > 40 }
        XCTAssertEqual(rest.count, 2)
        XCTAssertLessThan(rest.first?.pointBounds.maxX ?? 999, 105)
        XCTAssertGreaterThan(rest.last?.pointBounds.minX ?? 0, 155)
    }

    /// كلمة موصولة بخط واحد، أحرفها حلقات طويلة بين x0 و x1.
    private func cursive(_ x0: CGFloat, _ x1: CGFloat, _ loops: Int) -> InkStroke {
        InkStroke(pts: (0...loops * 24).map { i in
            let a = CGFloat(i) / 24 * 2 * .pi
            return InkPt(x0 + (x1 - x0) * CGFloat(i) / CGFloat(loops * 24) + 9 * sin(a), 140 - 38 * cos(a + 0.6))
        }, width: 2, tool: .fountain)
    }
    /// خربشة رأسية طويلة من اليمين إلى اليسار، step بين كل نزول والذي بعده.
    private func scrub(_ x1: CGFloat, _ x0: CGFloat, _ step: CGFloat) -> [CGPoint] {
        line((0...Int((x1 - x0) / step * 2)).map { p(x1 - CGFloat($0) * step / 2, $0 % 2 == 0 ? 85 : 195) })
    }

    func testPartModeLeavesNoCrumbs() {
        // معظم الكلمة مفروك: لا يبقى منها شيء
        for step in [CGFloat(12), 20, 28, 36] {
            let r = rub(scrub(250, 95, step), [cursive(100, 220, 5)])
            XCTAssertEqual(r.covered, [0], "\(step)")
            XCTAssertTrue(r.result(area: true).isEmpty, "\(step)")
        }
        // آخر خط طويل: يبقى أوله قطعة واحدة
        for step in [CGFloat(12), 20, 28] {
            let w = cursive(100, 500, 16), rest = rub(scrub(530, 400, step), [w]).result(area: true)
            XCTAssertEqual(rest.count, 1, "\(step)")
            XCTAssertEqual(rest.first?.pts.first, w.pts.first)
            let end = rest.first?.pointBounds.maxX ?? 0
            XCTAssertTrue(end > 370 && end < 420, "\(step) \(end)")
        }
        // نقطة حرف بين تمريرتين تزول في هذا النمط أيضًا
        for y in stride(from: CGFloat(78), through: 116, by: 2) {
            XCTAssertTrue(rub(zigzag(100, 160, 70, 124, 7), [ink([p(130, y), p(131.5, y)])]).result(area: true).isEmpty, "\(y)")
        }
    }

    /// الحرف المملوء: يزول إن فُرك معظمه، ويبقى باقيه إن فُرك طرفه.
    func testPartModeOnFilledLetters() {
        func bar(_ x1: CGFloat) -> InkStroke {
            var s = InkStroke(pts: [p(100, 130), p(x1, 130), p(x1, 150), p(100, 150)].map { InkPt($0) }, width: 0.5, tool: .fountain)
            s.fill = true
            return s
        }
        XCTAssertTrue(rub(scrub(170, 95, 20), [bar(160)]).result(area: true).isEmpty)
        let rest = rub(scrub(530, 430, 20), [bar(500)]).result(area: true)
        XCTAssertEqual(rest.count, 1)
        XCTAssertLessThan(rest.first?.pointBounds.maxX ?? 999, 440)
    }

    /// من القلم إلى الحبر: الخربشة لا تُحفظ خطًا، وفي مكان فارغ تبقى رسمًا، ومطفأةً تبقى رسمًا.
    @MainActor func testCanvasErasesInsteadOfDrawing() {
        func canvas(on: Bool) -> (InkCanvas, () -> (drawn: Int, left: Int?)) {
            let c = InkCanvas(frame: CGRect(x: 0, y: 0, width: 600, height: 800))
            c.config.tool = .fountain
            c.setDrawing(InkDrawing(strokes: [word]))
            var drawn = 0, left: Int?
            c.onStroke = { _ in drawn += 1 }
            c.onRub = { left = $0.result(area: false).count }
            if on { c.rubSource = { [unowned c] _ in (c.drawing.strokes, true) } }
            return (c, { (drawn, left) })
        }
        let over = zigzag(100, 160, 82, 98, 6).map { ($0, CGFloat(0.5)) }, away = zigzag(300, 360, 82, 98, 6).map { ($0, CGFloat(0.5)) }
        for (on, path, drawn, left) in [(true, over, 0, 0), (true, away, 1, nil), (false, over, 1, nil)] as [(Bool, [(CGPoint, CGFloat)], Int, Int?)] {
            let (c, got) = canvas(on: on)
            c.demoStroke(path)
            XCTAssertEqual(got().drawn, drawn)
            XCTAssertEqual(got().left, left)
        }
        // والقلم ما زال على الشاشة: لا يُمسح شيء بعد، ولا يصير شكلًا
        let (c, got) = canvas(on: true)
        c.demoStroke(over, lift: false)
        XCTAssertTrue(c.rubbing)
        XCTAssertNil(got().left)
        XCTAssertEqual(c.drawing.strokes.first?.color, word.color)
    }

    /// صفحة مليئة: كل نقطة من القلم تُحسب دون أن تتأخر الكتابة.
    func testFastOnFullPage() {
        let page = (0..<3000).map { i in ink((0..<6).map { p(CGFloat(i % 50) * 12 + CGFloat($0) * 2, CGFloat(i / 50) * 13 + CGFloat($0 % 2) * 8) }) }
        let r = RubErase(page, penWidth: 2, unit: 1)
        var worst = 0.0
        for q in zigzag(100, 300, 200, 260, 20) {
            let t = Date()
            r.add(q)
            worst = max(worst, Date().timeIntervalSince(t))
        }
        XCTAssertGreaterThan(r.covered.count, 20)
        print("RUB-WORST-MS", worst * 1000)
        XCTAssertLessThan(worst, 0.05)
    }
}
