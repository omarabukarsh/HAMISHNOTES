import XCTest
import UIKit
@testable import Hamish

/// دائرة حدود الممحاة: تظهر أثناء المسح بحجم ما يُمسح فعلًا، وتختفي عند رفع القلم أو إلغاء اللمسة.
@MainActor final class EraserRingTests: XCTestCase {
    private func canvas(_ mode: EraserMode, radius: CGFloat, k: CGFloat = 1, origin: CGPoint = .zero) -> InkCanvas {
        let c = InkCanvas(frame: CGRect(x: 0, y: 0, width: 600, height: 800))
        c.k = k
        c.origin = origin
        c.config.tool = .eraser
        c.config.eraserMode = mode
        c.config.eraserRadius = radius
        return c
    }

    private let path: [(CGPoint, CGFloat)] = [(CGPoint(x: 100, y: 120), 0.5), (CGPoint(x: 140, y: 160), 0.5)]

    func testRingFollowsEraserInBothModes() {
        for mode in [EraserMode.stroke, .area] {
            let c = canvas(mode, radius: 12)
            XCTAssertTrue(c.eraserRing.isHidden)
            c.demoStroke(path, lift: false)
            XCTAssertFalse(c.eraserRing.isHidden)
            XCTAssertEqual(c.eraserRing.position, CGPoint(x: 140, y: 160))
            XCTAssertEqual(c.eraserRing.radius, 12, accuracy: 0.01)
            c.cancelStroke()
            XCTAssertTrue(c.eraserRing.isHidden)
        }
    }

    func testRingHidesWhenLifted() {
        let c = canvas(.area, radius: 12)
        c.demoStroke(path)
        XCTAssertTrue(c.eraserRing.isHidden)
    }

    /// التكبير ونافذة الكتابة المكبّرة: الدائرة تكبر مع الصفحة وتبدأ من جزئها الظاهر.
    func testRingScalesWithPage() {
        let c = canvas(.area, radius: 10, k: 3, origin: CGPoint(x: 40, y: 60))
        c.demoStroke(path, lift: false)
        XCTAssertEqual(c.eraserRing.position, CGPoint(x: 300, y: 300))
        XCTAssertEqual(c.eraserRing.radius, 30, accuracy: 0.01)
    }

    func testPenShowsNoRing() {
        let c = canvas(.area, radius: 12)
        c.config.tool = .fountain
        c.demoStroke(path, lift: false)
        XCTAssertTrue(c.eraserRing.isHidden)
    }
}
