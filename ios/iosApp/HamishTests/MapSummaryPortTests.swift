import XCTest
@testable import Hamish

/// اختبارات المرحلة 5: تحديد عدة نصوص في الخريطة.
final class MapSummaryPortTests: XCTestCase {
    private func n(_ k: String, _ kids: [MapNode] = []) -> MapNode {
        MapNode(key: k, text: k, original: k, mark: nil, collapsed: false, children: kids)
    }

    private var model: MindMapModel {
        MindMapModel(title: "T", branches: [n("A", [n("a1", [n("a1x")]), n("a2")]), n("B", [n("b1")])])
    }

    func testOrder() {
        XCTAssertEqual(MindMap.order(model), ["A", "a1", "a1x", "a2", "B", "b1"])
    }

    func testIsUnder() {
        XCTAssertTrue(MindMap.isUnder(model, "a1x", "A"))
        XCTAssertTrue(MindMap.isUnder(model, "a1x", "a1"))
        XCTAssertFalse(MindMap.isUnder(model, "b1", "A"))
        XCTAssertFalse(MindMap.isUnder(model, "A", "a1"))
    }

    func testRootsDropDescendantsAndKeepMapOrder() {
        XCTAssertEqual(MindMap.roots(model, ["a1x", "B", "A"]), ["A", "B"])
        XCTAssertEqual(MindMap.roots(model, ["a2", "a1"]), ["a1", "a2"])
    }
}
