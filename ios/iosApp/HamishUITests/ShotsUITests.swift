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

    /// الدخول بحساب Google حتى صفحة Google نفسها (بلا حساب ولا كلمة مرور): الزر يظهر، والصفحة تفتح بلا خطأ،
    /// والإلغاء يعيد إلى التطبيق، و«ليس الآن» يفتح المكتبة.
    func testGoogleSignIn() {
        let a = XCUIApplication()
        a.launchArguments = ["-login_seen", "NO", "-hamishLight"]
        a.launch()
        let google = a.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Google")).firstMatch
        XCTAssertTrue(google.waitForExistence(timeout: 20), "زر Google لا يظهر")
        XCTAssertEqual(a.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Apple")).count, 0, "زر Apple ظاهر في نسخة التجربة")
        save("160-signin")
        google.tap()
        // نافذة النظام: «التطبيق يريد استخدام google.com لتسجيل الدخول»
        let sb = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        let go = sb.alerts.buttons.matching(NSPredicate(format: "label IN %@", ["Continue", "متابعة"])).firstMatch
        XCTAssertTrue(go.waitForExistence(timeout: 15), "نافذة النظام لم تظهر")
        save("161-signin-system-alert")
        XCTAssertTrue(sb.alerts.firstMatch.label.contains("Special notebook"), "اسم التطبيق في نافذة النظام: " + sb.alerts.firstMatch.label)
        go.tap()
        let web = a.webViews.firstMatch
        XCTAssertTrue(web.waitForExistence(timeout: 40), "صفحة Google لم تفتح")
        let field = web.textFields.firstMatch
        let ok = field.waitForExistence(timeout: 40)
        sleep(2)
        save("162-google-page")
        if !ok { print("HIERARCHY", a.debugDescription) }
        XCTAssertTrue(ok, "خانة البريد غير موجودة في صفحة Google")
        for bad in ["Error 400", "Access blocked", "invalid_request", "redirect_uri_mismatch", "invalid_client"] {
            XCTAssertFalse(web.staticTexts.matching(NSPredicate(format: "label CONTAINS[c] %@", bad)).firstMatch.exists, bad)
        }
        let cancel = a.buttons.matching(NSPredicate(format: "label IN %@", ["Cancel", "إلغاء"])).firstMatch
        XCTAssertTrue(cancel.waitForExistence(timeout: 10), "زر الإلغاء غير موجود")
        cancel.tap()
        XCTAssertTrue(google.waitForExistence(timeout: 15), "لم يعد إلى شاشة الدخول")
        sleep(2)
        XCTAssertTrue(google.isEnabled, "زر Google بقي معطلًا بعد الإلغاء")
        save("163-after-cancel")
        a.buttons.matching(NSPredicate(format: "label IN %@", ["ليس الآن", "Not now"])).firstMatch.tap()
        XCTAssertTrue(a.buttons.matching(NSPredicate(format: "label BEGINSWITH %@ OR label BEGINSWITH %@", "جديد", "New")).firstMatch.waitForExistence(timeout: 15), "المكتبة لم تفتح")
        sleep(1)
        save("164-library-after-skip")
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
