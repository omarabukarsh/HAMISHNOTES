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

    /// علامة التسجيل وشريط التحديد بنقرات حقيقية: التشغيل والإيقاف والقائمتان.
    func testAudioMarks() {
        let play = "تشغيل تسجيل هذه الفقرة", pause = "إيقاف التسجيل مؤقتًا"
        for (tag, theme) in [("", ["-hamishLight"]), ("-night", ["-hamishDark", "-hamishNight"])] {
            let a = launch("marks", theme)
            let marks = a.descendants(matching: .any).matching(NSPredicate(format: "label == %@", play))
            XCTAssertTrue(marks.firstMatch.waitForExistence(timeout: 25), "لا علامة بجانب الكتابة")
            sleep(1)
            XCTAssertEqual(marks.count, 3, "عدد العلامات")
            save("170-audio-marks" + tag)
            marks.firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
            let on = a.descendants(matching: .any).matching(NSPredicate(format: "label == %@", pause)).firstMatch
            XCTAssertTrue(on.waitForExistence(timeout: 6), "النقرة لم تشغّل التسجيل")
            sleep(2)
            save("171-audio-mark-playing" + tag)
            on.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
            sleep(1)
            XCTAssertFalse(on.exists, "النقرة الثانية لم توقف التسجيل")
            a.terminate()
        }
        for (tag, theme) in [("", ["-hamishLight"]), ("-dark", ["-hamishDark"])] {
            let a = launch("markslasso", theme)
            let btn = a.buttons["تشغيل التسجيل"].firstMatch
            XCTAssertTrue(btn.waitForExistence(timeout: 25), "زر التشغيل ليس في الشريط")
            sleep(1)
            save("172-lasso-bar" + tag)
            a.buttons["المزيد"].firstMatch.tap()
            for t in ["تغيير الخط", "إلى نص", "تكرار", "ملصق", "تم"] { XCTAssertTrue(a.buttons[t].firstMatch.waitForExistence(timeout: 4), t) }
            sleep(1)
            save("173-lasso-more" + tag)
            a.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.93)).tap()
            sleep(1)
            XCTAssertFalse(a.buttons["تكرار"].exists, "القائمة لم تُغلق بالنقر خارجها")
            a.buttons["كصورة ▾"].firstMatch.tap()
            XCTAssertTrue(a.buttons["نسخ كصورة"].firstMatch.waitForExistence(timeout: 4))
            sleep(1)
            save("174-lasso-image" + tag)
            a.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.93)).tap()
            sleep(1)
            btn.tap()
            XCTAssertTrue(a.buttons["إيقاف مؤقت"].firstMatch.waitForExistence(timeout: 5))
            sleep(1)
            save("175-lasso-playing" + tag)
            a.terminate()
        }
    }

    /// نافذة الترجمة: تعديل الأصل يحدّث الترجمة، والاستعادة، وتعديل الترجمة لا يُستبدل، وقائمة اللغات.
    func testTranslate() {
        for (tag, theme) in [("", "-hamishLight"), ("-dark", "-hamishDark")] {
            let a = launch("translate", [theme])
            let src = a.textViews["translate-source"], res = a.textViews["translate-result"]
            XCTAssertTrue(src.waitForExistence(timeout: 25), "النافذة لم تفتح")
            func result(_ part: String, _ why: String) {
                let ok = expectation(for: NSPredicate(format: "value CONTAINS %@", part), evaluatedWith: res)
                XCTAssertEqual(XCTWaiter().wait(for: [ok], timeout: 10), .completed, why + ": " + String(describing: res.value))
            }
            result("جدار الخلية", "لا ترجمة")
            save("190-translate" + tag)
            src.tap()
            src.typeText(" and vancomycin")
            result("الفانكومايسين", "الترجمة لم تتحدّث بعد الكتابة")
            save("191-translate-edited" + tag)
            a.buttons["استعادة النص"].firstMatch.tap()
            result("تثبط البنسلينات بناء", "الاستعادة")
            res.tap()
            res.typeText(" ملاحظتي")
            let again = a.buttons["ترجم من جديد"].firstMatch
            XCTAssertTrue(again.waitForExistence(timeout: 5))
            src.tap()
            src.typeText(" vancomycin")
            sleep(3)
            XCTAssertTrue((res.value as? String ?? "").contains("ملاحظتي"), "تعديل المستخدم استُبدل")
            save("192-translate-manual" + tag)
            again.tap()
            result("الفانكومايسين", "ترجم من جديد")
            a.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "لغة الترجمة")).firstMatch.tap()
            sleep(2)
            save("193-translate-languages" + tag)
            a.terminate()
        }
    }

    /// تكبير ثم تصغير بطيء بإصبعين (الإصبعان على الشاشة طوال الحركة): يُصوَّر فيديو ويُبحث فيه عن السواد.
    func testZoomOut() {
        for theme in [["-hamishLight"], ["-hamishDark", "-hamishNight"]] {
            let a = launch("reader", theme)
            sleep(8)
            XCTAssertFalse(a.staticTexts["ابدأ مكتبتك"].exists, "المستند لم يُفتح")
            save("180-zoom-start" + (theme.count > 1 ? "-night" : ""))
            let page = a.scrollViews.firstMatch.exists ? a.scrollViews.firstMatch : a.windows.firstMatch
            page.pinch(withScale: 4, velocity: 2)
            sleep(3)
            a.windows.firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.7)).press(forDuration: 0.05, thenDragTo: a.windows.firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.4)))
            sleep(2)
            page.pinch(withScale: 0.1, velocity: -0.4)
            sleep(3)
            page.pinch(withScale: 4, velocity: 2)
            sleep(2)
            page.pinch(withScale: 0.1, velocity: -1.5)
            sleep(3)
            a.terminate()
        }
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
