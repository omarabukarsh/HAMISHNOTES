import XCTest
@testable import Hamish

/// علامة التسجيل بجانب الكتابة (AudioMarksTest.kt في أندرويد).
final class AudioMarksTests: XCTestCase {
    private let rec = AudioMarks.Span(id: "r1", start: 100_000, ms: 600_000)

    /// سطر من «كلمات»: خطوط قصيرة متجاورة بترتيب الكتابة.
    private func line(_ x: CGFloat, _ y: CGFloat, _ words: Int, _ t: Int64, rtl: Bool = false, h: CGFloat = 0.02) -> [AudioMarks.Item] {
        (0..<words).flatMap { w in
            (0..<4).map { k in
                let i = w * 5 + k
                let at = rtl ? x - CGFloat(i) * 0.011 : x + CGFloat(i) * 0.011
                let d: CGFloat = rtl ? -0.009 : 0.009
                return AudioMarks.Item(ink: HwInk(id: i, pts: [CGPoint(x: at, y: y), CGPoint(x: at + d / 2, y: y + h), CGPoint(x: at + d, y: y + h / 2)]), t: t + Int64(i) * 200)
            }
        }
    }

    private func paras(_ l: [AudioMarks.Item], _ lang: Int = 1, _ recs: [AudioMarks.Span]? = nil) -> [AudioPara] {
        let l = l.enumerated().map { AudioMarks.Item(ink: HwInk(id: $0.offset, pts: $0.element.ink.pts), t: $0.element.t) }
        return AudioMarks.paragraphs(l, recs ?? [rec], lang: lang, room: 0.05)
    }

    func testNearLinesAreOneParagraphFarOnesAreNot() {
        let p = paras(line(0.2, 0.10, 5, 110_000) + line(0.2, 0.135, 5, 120_000) + line(0.2, 0.40, 5, 200_000))
        XCTAssertEqual(p.count, 2)
        XCTAssertEqual(p.first?.first, 110_000)
        XCTAssertEqual(p.last?.first, 200_000)
        XCTAssertLessThan(p[0].box.maxY, 0.2)
    }

    func testOnlyStrokesWrittenDuringARecordingCount() {
        XCTAssertTrue(paras(line(0.2, 0.1, 4, 0).map { AudioMarks.Item(ink: $0.ink, t: 0) }).isEmpty)
        XCTAssertTrue(paras(line(0.2, 0.1, 4, 900_000)).isEmpty)
        XCTAssertTrue(paras(line(0.2, 0.1, 4, 110_000), 1, []).isEmpty)
    }

    func testTwoRecordingsInOneParagraphGetTwoMarksThatDoNotOverlap() {
        let r2 = AudioMarks.Span(id: "r2", start: 800_000, ms: 100_000)
        let p = paras(line(0.2, 0.1, 4, 110_000) + line(0.2, 0.125, 4, 810_000), 1, [rec, r2])
        XCTAssertEqual(Set(p.map { $0.rec }), ["r1", "r2"])
        let c = AudioMarks.centers(p, w: 800, h: 1100, u: 1)
        XCTAssertGreaterThanOrEqual(hypot(c[0].x - c[1].x, c[0].y - c[1].y), 2 * AudioMarks.R)
    }

    func testSideFollowsTheLanguageAndTheRoomLeft() {
        let l = line(0.2, 0.1, 5, 110_000)
        XCTAssertEqual(paras(l, 1)[0].side, -1)
        XCTAssertEqual(paras(l, 0)[0].side, 1)
        XCTAssertEqual(paras(line(0.01, 0.1, 5, 110_000), 1)[0].side, 1)
        XCTAssertEqual(paras(line(0.99, 0.1, 5, 110_000, rtl: true), 0)[0].side, -1)
    }

    func testMarksStayInsideThePage() {
        let p = [AudioPara(rec: "r1", first: 1, last: 2, box: CGRect(x: 0.001, y: 0, width: 0.998, height: 0.02), side: -1),
                 AudioPara(rec: "r1", first: 3, last: 4, box: CGRect(x: 0.1, y: 1.39, width: 0.8, height: 0.01), side: 1)]
        for c in AudioMarks.centers(p, w: 800, h: 1120, u: 1) {
            XCTAssertTrue(c.x - AudioMarks.R > 0 && c.x + AudioMarks.R < 800 && c.y - AudioMarks.R > 0 && c.y + AudioMarks.R < 1120)
        }
    }

    func testOneParagraphPlaysAtATimeAndItsLineFills() {
        let a = AudioPara(rec: "r1", first: 110_000, last: 120_000, box: .zero, side: 1)
        let b = AudioPara(rec: "r1", first: 150_000, last: 160_000, box: .zero, side: 1)
        let starts = [a, b].map { AudioMarks.fromMs($0, recStart: rec.start) }
        func at(_ p: AudioPara, _ pos: Int64) -> CGFloat? { AudioMarks.progress(p, recStart: rec.start, durationMs: rec.ms, pos: pos, starts: starts) }
        XCTAssertEqual(at(a, 8_000) ?? -1, 0, accuracy: 1e-3)
        XCTAssertTrue((0.4...0.8).contains(at(a, 15_000) ?? -1))
        XCTAssertNil(at(b, 15_000))
        XCTAssertEqual(at(a, 40_000) ?? -1, 1, accuracy: 1e-3)
        XCTAssertNil(at(a, 48_500))
        XCTAssertNotNil(at(b, 48_500))
        XCTAssertNil(at(a, 0))
    }

    func testTheMarkIsReadableOnEveryPaperDayAndNight() {
        let papers: [UInt32] = [0xFFFFFFFF, 0xFFFFF8E1, 0xFFFFF59D, 0xFFE3F2FD, 0xFFE8F5E9, 0xFFFCE4EC, 0xFFECEFF1, 0xFF1E232B,
                                0xFF808080, 0xFF1265DB, 0xFF777777, 0xFF9E9E9E, 0xFF5C7FA8, 0xFFB08D57, 0xFF3F7D3F, 0xFFFF7043]
        for p in papers {
            for bg in [p, AudioMarks.inverted(p)] {
                let c = AudioMarks.adapt(AudioMarks.base, on: bg)
                XCTAssertGreaterThanOrEqual(ColorMath.contrast(c, bg), 4.5, String(bg, radix: 16))
                XCTAssertGreaterThanOrEqual(ColorMath.contrast(AudioMarks.softer(c, on: bg), bg), 3.4, String(bg, radix: 16))
            }
        }
        XCTAssertEqual(AudioMarks.adapt(AudioMarks.base, on: 0xFFFFFFFF), AudioMarks.base)
    }

    func testAFullPageIsGroupedQuickly() {
        let l = (0..<40).flatMap { line(0.1, 0.03 + CGFloat($0) * 0.033, 14, 110_000 + Int64($0) * 5000) }
        let t = Date()
        XCTAssertFalse(paras(l, 2).isEmpty)
        print("MEASURE marks", l.count, Date().timeIntervalSince(t))
        XCTAssertLessThan(Date().timeIntervalSince(t), 2)
    }

    func testOutlinesAreClosedAndSmooth() {
        let o = AudioMarks.outline([CGPoint(x: 0, y: 0), CGPoint(x: 0, y: 20), CGPoint(x: 2, y: 40)], w: 3, seed: 1, taper: 0.45)
        XCTAssertEqual(o.count, 2 * (2 * 14 + 1))
        XCTAssertTrue(o.allSatisfy { $0.x.isFinite && $0.y.isFinite && $0.x > -4 && $0.x < 6 })
    }
}
