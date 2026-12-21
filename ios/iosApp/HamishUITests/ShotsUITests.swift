import XCTest

/// لقطة لا يفتحها وضع العرض وحده: قائمة «جديد» (قائمة النظام تحتاج نقرة حقيقية).
/// تعمل في سير المعاينة فقط (ios-preview.yml).
final class ShotsUITests: XCTestCase {
    private let env = ProcessInfo.processInfo.environment
    private var dir: URL { URL(fileURLWithPath: env["SHOT_DIR"] ?? NSTemporaryDirectory()) }

    override func setUp() { continueAfterFailure = true }

    private func save(_ name: String) {
        try? XCUIScreen.main.screenshot().pngRepresentation.write(to: dir.appendingPathComponent(name + ".png"))
    }

    private func launch(_ screen: String, _ extra: [String]) -> XCUIApplication {
        let a = XCUIApplication()
        a.launchArguments = ["-hamishDemo", env["DEMO_PDF"] ?? "", "-hamishScreen", screen] + extra
        a.launch()
        return a
    }

    func testNewMenu() {
        for (name, theme) in [("130-new-menu", "-hamishLight"), ("131-new-menu-dark", "-hamishDark")] {
            let a = launch("library", [theme])
            sleep(6)
            var b = a.buttons.matching(NSPredicate(format: "label == %@", "جديد")).firstMatch
            if !b.waitForExistence(timeout: 8) { b = a.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "جديد")).firstMatch }
            if b.exists { b.tap(); sleep(2) }
            save(name)
            a.terminate()
        }
    }
}
