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
        a.launchArguments = ["-hamishDemo", env["DEMO_PDF"] ?? "", "-hamishScreen", screen, "-test_premium", "YES"] + extra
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
        for (tag, theme) in [("", ["-hamishLight"]), ("-night", ["-hamishDark", "-hamishNight"])] {
            let a = launch("marks", theme)
            // طبقات صفحة PDFKit لا تظهر في شجرة العناصر: النقر بالموضع، والحكم من الصور
            sleep(10)
            let mark = a.windows.firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.855, dy: 0.422))
            save("170-audio-marks" + tag)
            mark.tap()
            sleep(2)
            save("171-audio-mark-playing" + tag)
            mark.tap()
            sleep(2)
            save("176-audio-mark-stopped" + tag)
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
            if !res.waitForExistence(timeout: 10) {
                save("189-translate-missing" + tag)
                XCTFail("لا ترجمة: " + a.staticTexts.allElementsBoundByIndex.map(\.label).joined(separator: " | "))
                return
            }
            result("جدار الخلية", "لا ترجمة")
            XCTAssertTrue(a.staticTexts["مترجم بواسطة Google"].waitForExistence(timeout: 5))
            save("190-translate" + tag)
            src.tap()
            src.typeText(" and vancomycin")
            result("الفانكومايسين", "الترجمة لم تتحدّث بعد الكتابة")
            sleep(1)
            save("191-translate-edited" + tag)
            a.buttons["استعادة النص"].firstMatch.tap()
            result("تثبط البنسلينات بناء", "الاستعادة")
            sleep(1)
            res.tap()
            res.typeText(" ملاحظتي")
            src.tap()
            src.typeText(" vancomycin")
            let again = a.buttons["ترجم من جديد"].firstMatch
            XCTAssertTrue(again.waitForExistence(timeout: 5))
            sleep(2)
            XCTAssertTrue((res.value as? String ?? "").contains("ملاحظتي"), "تعديل المستخدم استُبدل")
            save("192-translate-kept" + tag)
            again.tap()
            result("الفانكومايسين", "ترجم من جديد")
            let undo = a.buttons["تراجع"].firstMatch
            XCTAssertTrue(undo.waitForExistence(timeout: 5))
            save("194-translate-undo" + tag)
            undo.tap()
            result("ملاحظتي", "التراجع لم يُعد تعديل المستخدم")
            // لغة لم تُنزَّل: قائمة اللغات ثم سطر التنزيل
            a.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "إلى: ")).firstMatch.tap()
            let search = a.textFields["language-search"]
            XCTAssertTrue(search.waitForExistence(timeout: 6))
            sleep(1)
            save("193-translate-languages" + tag)
            a.buttons["المنزّلة"].firstMatch.tap()
            sleep(1)
            save("195-translate-downloaded" + tag)
            a.buttons["الكل"].firstMatch.tap()
            search.tap()
            search.typeText("Deutsch")
            let row = a.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Deutsch")).firstMatch
            XCTAssertTrue(row.waitForExistence(timeout: 5))
            row.tap()
            sleep(2)
            save("196-translate-downloading" + tag)
            result("Penicilline", "لا ترجمة بعد التنزيل")
            // تعديل العربية بقي محفوظًا لها
            a.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "إلى: ")).firstMatch.tap()
            XCTAssertTrue(a.buttons["المنزّلة"].firstMatch.waitForExistence(timeout: 6))
            sleep(1)
            a.buttons["المنزّلة"].firstMatch.tap()
            let ar = a.buttons.matching(NSPredicate(format: "label CONTAINS %@", "العربية")).firstMatch
            XCTAssertTrue(ar.waitForExistence(timeout: 6))
            sleep(1)
            ar.tap()
            result("ملاحظتي", "تعديل المستخدم ضاع عند تغيير اللغة")
            a.terminate()
        }
    }

    /// تكبير ثم تصغير بطيء بإصبعين (الإصبعان على الشاشة طوال الحركة): يُصوَّر فيديو ويُبحث فيه عن السواد.
    func testZoomOut() {
        for (tag, theme) in [("", ["-hamishLight"]), ("-night", ["-hamishDark", "-hamishNight"])] {
            let a = launch("reader", theme + ["-hamishPinch"])
            let page = a.descendants(matching: .any)["pinch-area"].firstMatch
            XCTAssertTrue(page.waitForExistence(timeout: 25), "المستند لم يُفتح")
            sleep(4)
            save("180-zoom-start" + tag)
            page.pinch(withScale: 4, velocity: 2)
            sleep(3)
            save("181-zoomed-in" + tag)
            // بطيء: السواد إن وُجد يظهر أثناء الحركة
            page.pinch(withScale: 0.12, velocity: -0.35)
            save("182-zoomed-out" + tag)
            sleep(3)
            page.pinch(withScale: 4, velocity: 2)
            page.pinch(withScale: 4, velocity: 2)
            sleep(2)
            page.pinch(withScale: 0.12, velocity: -2)
            page.pinch(withScale: 0.12, velocity: -2)
            save("183-zoomed-out-fast" + tag)
            sleep(3)
            a.terminate()
        }
    }

    /// الانتقال بين تبويبات كثيرة: ببطء ثم بسرعة، ثم إغلاقها واحدًا بعد واحد (تُفحص إطارات الفيديو من الوميض).
    func testTabs() {
        let a = launch("tabs", ["-hamishLight", "-open_as_tabs", "YES"])
        func tab(_ n: String) -> XCUIElement { a.buttons.matching(NSPredicate(format: "label == %@", n)).firstMatch }
        XCTAssertTrue(tab("Note 1").waitForExistence(timeout: 25), "التبويبات لم تُفتح")
        sleep(4)
        let at = (1...4).map { i in tab("Note \(i)").coordinate(withNormalizedOffset: CGVector(dx: 0.3, dy: 0.5)) }
        for c in at { c.tap(); sleep(2) }
        save("250-tab-first")
        for c in at { c.tap(); sleep(2) }
        at[0].tap()
        save("251-tab-back")
        sleep(2)
        for _ in 0..<4 { for c in at { c.tap() } }
        save("252-tabs-fast")
        sleep(2)
        save("253-tabs-settled")
        // الكتابة بعد الرجوع مباشرة تصل إلى الصفحة الحية
        at[1].tap()
        a.swipeUp()
        sleep(1)
        save("254-tab-scrolled")
        at[2].tap(); sleep(2)
        at[1].tap(); sleep(2)
        save("255-tab-same-place")
        for i in (1...4).reversed() {
            a.buttons.matching(NSPredicate(format: "label == %@ OR label == %@", "إغلاق التبويب", "Close tab")).element(boundBy: i).tap()
            usleep(700_000)
        }
        save("256-tabs-closed")
        a.terminate()
    }

    /// أداة الأشكال وقلم الرصاص بإصبع حقيقي على الصفحة: خطوط متصلة، سهم قرب شكل، مسح الملء، أركان التحديد وتدويره.
    func testShapes() {
        func open(_ screen: String, _ theme: [String] = ["-hamishLight"]) -> (XCUIApplication, (CGFloat, CGFloat) -> XCUICoordinate, CGFloat) {
            let a = launch(screen, theme + ["-hamishPage"])
            let page = a.descendants(matching: .any)["page-area"].firstMatch
            XCTAssertTrue(page.waitForExistence(timeout: 25), "الصفحة لم تُفتح")
            sleep(5)
            let f = page.frame
            // المواضع نسبية لعرض الصفحة
            return (a, { x, y in a.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: f.minX + x * f.width, dy: f.minY + y * f.width)) }, f.width)
        }
        func drag(_ a: XCUICoordinate, _ b: XCUICoordinate) {
            a.press(forDuration: 0.05, thenDragTo: b, withVelocity: 500, thenHoldForDuration: 0.1)
            usleep(500_000)
        }
        /// لقطة والإصبع ما زال على الشاشة في نهاية السحب.
        func dragShot(_ a: XCUICoordinate, _ b: XCUICoordinate, _ name: String) {
            let done = expectation(description: name)
            DispatchQueue.global().asyncAfter(deadline: .now() + 2.2) { self.save(name); done.fulfill() }
            a.press(forDuration: 0.05, thenDragTo: b, withVelocity: 500, thenHoldForDuration: 4)
            wait(for: [done], timeout: 10)
            usleep(700_000)
        }
        for (tag, screen, theme) in [("", "shapejoint", ["-hamishLight"]), ("-dark", "shapejoint", ["-hamishDark"]), ("-darkpaper", "shapejointdark", ["-hamishDark"])] {
            let (a, p, w) = open(screen, theme)
            drag(p(0.2, 0.7), p(0.7, 0.7))
            dragShot(p(0.2, 0.7), p(0.45, 0.35), "230-joint-drawing" + tag)
            save("231-joint-lifted" + tag)
            // الطرف يقف قريبًا من الطرف الآخر فيلتصق به
            dragShot(p(0.45, 0.35), p(0.7 + 8 / w, 0.7 - 6 / w), "232-joint-close" + tag)
            drag(p(0.15, 0.95), p(0.75, 0.55))
            // سحب الدائرة ينقل الطرف
            let d = hypot(0.6, 0.4)
            dragShot(p(0.75 + 0.6 / d * 20 / w, 0.55 - 0.4 / d * 20 / w), p(0.8, 0.9), "243-joint-moving" + tag)
            a.terminate()
        }
        for (tag, theme) in [("", ["-hamishLight"]), ("-dark", ["-hamishDark"])] {
            let (a, _, _) = open("shapejointall", theme)
            save("244-angles-always" + tag)
            a.buttons.matching(NSPredicate(format: "label == %@ OR label == %@", "إعدادات الشكل", "Shape settings")).firstMatch.tap()
            sleep(2)
            save("245-shape-settings" + tag)
            a.terminate()
        }
        do {
            let (a, p, w) = open("shapearrow")
            drag(p(0.1, 0.15), p(0.54, 0.36))
            drag(p(0.1, 0.75), p(0.6, 0.45))
            drag(p(0.1, 0.9), p(0.4, 0.9))
            save("233-arrow-to-shape")
            // الدائرتان تغيّران الطول من الجهتين، والطرف المسحوب ينحني نحو الشكل
            dragShot(p(0.4 + 20 / w, 0.9), p(0.66, 0.52), "246-arrow-end-dragged")
            let d = hypot(0.44, 0.21)
            drag(p(0.1 - 0.44 / d * 20 / w, 0.15 - 0.21 / d * 20 / w), p(0.25, 0.1))
            save("247-arrow-start-dragged")
            a.terminate()
        }
        // زوايا الأشكال: أثناء الرسم ثم بعد الرفع، وكلها، وخط يلتصق بشكل، وشكل مرتّب من رسم القلم
        for (kind, to) in [("shaperect", (0.75, 0.55)), ("shapetriangle", (0.8, 0.6)), ("shapediamond", (0.8, 0.5))] as [(String, (CGFloat, CGFloat))] {
            let (a, p, _) = open(kind)
            dragShot(p(0.2, 0.2), p(to.0, to.1), "248-\(kind)-drawing")
            save("249-\(kind)-lifted")
            a.terminate()
        }
        for (tag, screen, theme) in [("", "shapeonshape", ["-hamishLight"]), ("-dark", "shapeonshapedark", ["-hamishDark"])] {
            let (a, p, w) = open(screen, theme)
            dragShot(p(0.1 + 5 / w, 0.2 + 4 / w), p(0.6 - 6 / w, 0.5 - 5 / w), "260-line-corners" + tag)
            dragShot(p(0.3, 0.2 + 5 / w), p(0.45, 0.5 - 6 / w), "261-line-sides" + tag)
            dragShot(p(0.5, 0.65 + 8 / w), p(0.5 + 3 / w, 1.05 - 5 / w), "262-line-square" + tag)
            save("263-line-lifted" + tag)
            a.terminate()
        }
        for (n, kind, theme) in [("264-shapes-all", "shapeangles", "-hamishLight"), ("265-pen-hold", "shapehold", "-hamishLight"),
                                 ("266-rub-before", "rubbefore", "-hamishLight"), ("267-rub-pen-down", "rubwait", "-hamishLight"), ("268-rub-done", "rubdone", "-hamishLight"),
                                 ("269-rub-undo", "rubundo", "-hamishLight"), ("270-rub-empty", "rubempty", "-hamishLight")] {
            let (a, _, _) = open(kind, [theme])
            save(n)
            a.terminate()
        }
        // المنكسر والمنحني يدخل خطهما نفسه نحو الشكل: من اليسار، ومن أسفل، ومن أعلى، وسهم بعيد لا يتأثر
        for (n, kind) in [("241-elbow-to-shape", "shapeelbow"), ("242-curve-to-shape", "shapecurve")] {
            let (a, p, _) = open(kind)
            drag(p(0.1, 0.15), p(0.54, 0.36))
            drag(p(0.1, 0.45), p(0.62, 0.51))
            drag(p(0.3, 0.1), p(0.7, 0.29))
            drag(p(0.1, 0.8), p(0.5, 0.95))
            save(n)
            a.terminate()
        }
        do {
            let (a, p, _) = open("shapeerase")
            save("234-erase-before")
            drag(p(0.64, 0.4), p(0.7, 0.41))
            save("235-erase-fill-only")
            a.terminate()
        }
        do {
            let (a, p, w) = open("shapelasso")
            save("236-lasso-frame")
            // الإطار أبعد من الشكل بخمس نقاط تقريبًا
            drag(p(0.55 - 6 / w, 0.3 - 6 / w), p(0.4, 0.2))
            save("237-lasso-corner")
            let rot = a.images["تدوير"].firstMatch
            if rot.exists { drag(rot.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)), p(0.95, 0.2)) } else { drag(p(0.6, 0.2 - 42 / w), p(0.95, 0.2)) }
            save("238-lasso-rotated")
            a.terminate()
        }
        do {
            let (a, p, _) = open("pencil")
            save("239-pencil-pressure")
            drag(p(0.1, 1.0), p(0.9, 1.05))
            drag(p(0.1, 1.05), p(0.9, 1.0))
            save("240-pencil-finger")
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

    /// ترتيب المواد والمجلدات بإصبع حقيقي: ضغط مطوّل ثم سحب، وكل مكان بترتيبه، ويبقى بعد إعادة الفتح.
    func testReorder() {
        func item(_ a: XCUIApplication, _ place: String, _ path: String) -> XCUIElement {
            a.descendants(matching: .any)[place == "side" ? "order-side-\(path)" : "folder-\(path)"].firstMatch
        }
        func order(_ a: XCUIApplication, _ place: String, _ paths: [String], _ y: Bool) -> [String] {
            paths.map { ($0, item(a, place, $0).frame) }.sorted { y ? $0.1.midY < $1.1.midY : $0.1.midX < $1.1.midX }.map { $0.0 }
        }
        /// يسحب من منتصف عنصر إلى ما بعد منتصف آخر، ويلتقط صورة والإصبع على الشاشة.
        func move(_ a: XCUIApplication, _ from: XCUIElement, _ to: XCUIElement, _ off: CGVector, _ name: String?) {
            let p = from.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
            let q = to.coordinate(withNormalizedOffset: off)
            var done: XCTestExpectation?
            if let name {
                let e = expectation(description: name)
                // وقت بدء اللمس يتغير من مرة لأخرى: عدة لقطات أثناء السحب
                DispatchQueue.global().async {
                    for i in 1...4 { usleep(1_500_000); self.save("\(name)-\(i)") }
                    e.fulfill()
                }
                done = e
            }
            p.press(forDuration: 0.8, thenDragTo: q, withVelocity: 250, thenHoldForDuration: name == nil ? 0.4 : 5)
            if let done { wait(for: [done], timeout: 20) }
            sleep(1)
        }
        let s = ["Pharmacology", "Anatomy", "Physiology"]
        let light = ["-hamishEnglish", "-hamishLight", "-hamishTab"]
        var a = launch("liball", light)
        XCTAssertTrue(item(a, "side", s[0]).waitForExistence(timeout: 25))
        sleep(4)
        save("290-order-before")
        // الصفحة: من ⋮ ثم «ترتيب المجلدات»، الأولى إلى الآخر
        func arrange(_ first: String, _ last: String, _ shot: String) {
            a.descendants(matching: .any)["folder-menu-" + first].firstMatch.tap()
            XCTAssertTrue(a.buttons["Arrange folders…"].firstMatch.waitForExistence(timeout: 5), "لا أمر ترتيب")
            a.buttons["Arrange folders…"].firstMatch.tap()
            let f = a.descendants(matching: .any)["arrange-" + first].firstMatch, l = a.descendants(matching: .any)["arrange-" + last].firstMatch
            XCTAssertTrue(f.waitForExistence(timeout: 5))
            sleep(1)
            save(shot)
            func grip(_ e: XCUIElement, _ y: CGFloat) -> XCUICoordinate {
                let c = a.cells.containing(.any, identifier: e.identifier).firstMatch
                return (c.exists ? c : e).coordinate(withNormalizedOffset: CGVector(dx: c.exists ? 0.96 : 1.03, dy: y))
            }
            grip(f, 0.5).press(forDuration: 0.6, thenDragTo: grip(l, 0.9), withVelocity: 200, thenHoldForDuration: 0.4)
            sleep(1)
            save(shot + "-done")
            a.buttons["Close"].firstMatch.tap()
            sleep(1)
        }
        arrange(s[0], s[2], "291-order-page")
        XCTAssertEqual(order(a, "tiles", s, false), [s[1], s[2], s[0]], "ترتيب الصفحة")
        XCTAssertEqual(order(a, "side", s, true), s, "القائمة تغيّرت مع الصفحة")
        save("292-order-page-done")
        // القائمة: الأخيرة إلى الأول
        move(a, item(a, "side", s[2]), item(a, "side", s[0]), CGVector(dx: 0.5, dy: 0.3), "293-order-side-drag")
        XCTAssertEqual(order(a, "side", s, true), [s[2], s[0], s[1]], "ترتيب القائمة")
        XCTAssertEqual(order(a, "tiles", s, false), [s[1], s[2], s[0]], "الصفحة تغيّرت مع القائمة")
        save("294-order-side-done")
        // ضغط مطوّل بلا سحب: قائمة المادة، ولا تُفتح المادة
        item(a, "side", s[1]).press(forDuration: 0.9)
        XCTAssertTrue(a.buttons["Rename"].firstMatch.waitForExistence(timeout: 4), "قائمة المادة لم تُفتح")
        XCTAssertTrue(item(a, "tiles", s[1]).exists, "الضغط المطوّل فتح المادة")
        save("295-order-menu")
        a.terminate()

        // المجلدات داخل المادة: Week 1 و Week 2
        a = launch("nested", light)
        let w = ["Pharmacology/Practical/Week 1", "Pharmacology/Practical/Week 2"]
        XCTAssertTrue(item(a, "inside", w[0]).waitForExistence(timeout: 25))
        sleep(4)
        XCTAssertEqual(order(a, "side", s, true), [s[2], s[0], s[1]], "ترتيب القائمة لم يُحفظ")
        arrange(w[0], w[1], "296-order-inside")
        XCTAssertEqual(order(a, "inside", w, false), [w[1], w[0]], "ترتيب المجلدات في الصفحة")
        XCTAssertEqual(order(a, "side", w, true), w, "القائمة تغيّرت مع الصفحة")
        move(a, item(a, "side", w[1]), item(a, "side", w[0]), CGVector(dx: 0.5, dy: 0.3), nil)
        XCTAssertEqual(order(a, "side", w, true), [w[1], w[0]], "ترتيب المجلدات في القائمة")
        a.descendants(matching: .any)["folder-menu-" + w[0]].firstMatch.tap()
        XCTAssertTrue(a.buttons["Rename"].firstMatch.waitForExistence(timeout: 4), "قائمة المجلد لم تُفتح")
        save("297-order-inside-menu")
        a.terminate()

        // نقرة عادية تفتح المادة كما كانت، والسحب السريع يمرّر ولا يرتّب
        a = launch("liball", ["-hamishEnglish", "-hamishDark", "-hamishTab"])
        XCTAssertTrue(item(a, "tiles", s[0]).waitForExistence(timeout: 25))
        sleep(4)
        XCTAssertEqual(order(a, "tiles", s, false), [s[1], s[2], s[0]], "ترتيب الصفحة لم يُحفظ")
        save("298-order-kept-dark")
        item(a, "side", s[0]).swipeUp()
        XCTAssertEqual(order(a, "side", s, true), [s[2], s[0], s[1]], "التمرير غيّر الترتيب")
        item(a, "tiles", s[0]).tap()
        XCTAssertTrue(item(a, "inside", "Pharmacology/Practical").waitForExistence(timeout: 5), "النقرة لم تفتح المادة")
        a.terminate()
    }

    /// المكتبة (شارة الامتحان والتحديد) وملصقات الغلاف بإصبع حقيقي: إضافة وسحب وتكبير وتدوير وحذف وحفظ.
    func testCovers() {
        func el(_ a: XCUIApplication, _ id: String) -> XCUIElement { a.descendants(matching: .any)[id].firstMatch }
        func at(_ a: XCUIApplication, _ p: CGPoint) -> XCUICoordinate {
            a.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: p.x, dy: p.y))
        }
        func drag(_ a: XCUIApplication, _ e: XCUIElement, _ dx: CGFloat, _ dy: CGFloat) {
            let c = CGPoint(x: e.frame.midX, y: e.frame.midY)
            at(a, c).press(forDuration: 0.1, thenDragTo: at(a, CGPoint(x: c.x + dx, y: c.y + dy)), withVelocity: 200, thenHoldForDuration: 0.2)
            sleep(1)
        }
        for (tag, args) in [("", ["-hamishEnglish", "-hamishLight"]), ("-dark", ["-hamishEnglish", "-hamishDark"]), ("-ar", ["-hamishLight"])] {
            let a = launch("liball", args + ["-hamishTab"])
            let ar = tag == "-ar"
            let select = a.buttons[ar ? "تحديد" : "Select"].firstMatch
            XCTAssertTrue(select.waitForExistence(timeout: 25))
            sleep(4)
            save("300-library" + tag)
            select.tap()
            sleep(1)
            for n in ["Lecture notes", "Antibiotics"] {
                a.staticTexts.matching(NSPredicate(format: "label == %@", n)).firstMatch.tap()
            }
            sleep(1)
            save("301-select" + tag)
            a.terminate()
        }
        var a = launch("coversheet", ["-hamishEnglish", "-hamishLight"])
        XCTAssertTrue(el(a, "cover-sticker-0").waitForExistence(timeout: 25), "الملصق القديم لا يظهر على المعاينة")
        sleep(3)
        save("302-cover-one")
        // القائمة أسفل النافذة
        let scroll = a.scrollViews.containing(NSPredicate(format: "identifier BEGINSWITH 'sticker-tile-'")).firstMatch
        scroll.swipeUp()
        sleep(1)
        el(a, "sticker-tile-heart").tap()
        el(a, "sticker-tile-star").tap()
        el(a, "sticker-tile-star").tap()
        sleep(1)
        XCTAssertTrue(el(a, "cover-sticker-3").exists, "لم تُضف الملصقات")
        save("303-cover-four")
        // سحب إلى أعلى ثم إلى أسفل: يتحرك الملصق ولا تُغلق النافذة
        let first = el(a, "cover-sticker-0")
        let f0 = first.frame
        drag(a, first, 10, -36)
        XCTAssertEqual(first.frame.midY, f0.midY - 36, accuracy: 6)
        drag(a, first, -14, 50)
        XCTAssertEqual(first.frame.midY, f0.midY + 14, accuracy: 9)
        // المقبض: تكبير وتدوير
        let w0 = first.frame.width
        drag(a, el(a, "cover-sticker-turn"), -24, 26)
        XCTAssertGreaterThan(first.frame.width, w0 + 6, "لم يكبر الملصق أو يدُر")
        save("304-cover-turned")
        // حذف نجمة
        el(a, "cover-sticker-3").tap()
        sleep(1)
        save("305-cover-selected")
        el(a, "cover-sticker-delete").tap()
        sleep(1)
        XCTAssertFalse(el(a, "cover-sticker-3").exists, "لم يُحذف الملصق")
        // غلاف «بملصق»: لا شيء فوق بطاقة الاسم
        scroll.swipeDown()
        a.buttons["Label"].firstMatch.tap()
        sleep(1)
        save("306-cover-label")
        // حتى 12
        scroll.swipeUp()
        sleep(1)
        for k in ["brain", "leaf", "bolt", "globe", "pencil", "book", "flask", "bone", "tooth"] { el(a, "sticker-tile-" + k).tap() }
        sleep(1)
        XCTAssertTrue(el(a, "cover-sticker-11").exists)
        XCTAssertFalse(el(a, "sticker-tile-dna").isEnabled, "القائمة لا تتوقف عند الحد")
        save("307-cover-limit")
        a.buttons["Save"].firstMatch.tap()
        sleep(2)
        save("308-library-stickers")
        a.terminate()
        a = launch("coversheet", ["-hamishEnglish", "-hamishDark"])
        XCTAssertTrue(el(a, "cover-sticker-11").waitForExistence(timeout: 25), "لم تُحفظ الملصقات")
        sleep(3)
        el(a, "cover-sticker-2").tap()
        a.scrollViews.containing(NSPredicate(format: "identifier BEGINSWITH 'sticker-tile-'")).firstMatch.swipeUp()
        sleep(1)
        save("309-cover-dark")
        a.buttons["Remove all"].firstMatch.tap()
        sleep(1)
        XCTAssertFalse(el(a, "cover-sticker-0").exists)
        a.terminate()
        a = launch("newnote", ["-hamishLight"])
        sleep(6)
        a.scrollViews.containing(NSPredicate(format: "identifier BEGINSWITH 'sticker-tile-'")).firstMatch.swipeUp()
        el(a, "sticker-tile-star").tap()
        sleep(1)
        save("310-newnote-ar")
        a.terminate()
    }

    /// الملصقات المرسومة: تبويبات الغلاف وإضافة من مجموعتين وحفظها، ثم درج الصفحة ووضع ملصق منه.
    func testStickers() {
        func el(_ a: XCUIApplication, _ id: String) -> XCUIElement { a.descendants(matching: .any).matching(identifier: id).firstMatch }
        /// يختار التبويب، ويمرر صف التبويبات إن لم يكن ظاهرًا
        func open(_ a: XCUIApplication, _ id: String) {
            let t = el(a, "sticker-tab-" + id)
            let row = a.scrollViews.containing(NSPredicate(format: "identifier BEGINSWITH 'sticker-tab-'")).allElementsBoundByIndex.last ?? a
            XCTAssertTrue(t.waitForExistence(timeout: 5), "لا تبويب \(id)")
            for _ in 0..<8 where !t.isHittable { row.coordinate(withNormalizedOffset: CGVector(dx: 0.8, dy: 0.5)).press(forDuration: 0.05, thenDragTo: row.coordinate(withNormalizedOffset: CGVector(dx: 0.35, dy: 0.5))) }
            t.tap()
            sleep(1)
        }
        /// يلتقط صورًا والإصبع على الشاشة (وقت بدء اللمس يتغير من مرة لأخرى)
        func held(_ name: String, _ drag: () -> Void) {
            let e = expectation(description: name)
            DispatchQueue.global().async {
                for i in 1...4 { usleep(1_500_000); self.save("\(name)-\(i)") }
                e.fulfill()
            }
            drag()
            wait(for: [e], timeout: 20)
        }
        for (mode, tag) in [("-hamishLight", ""), ("-hamishDark", "-dark")] {
            var a = launch("coversheet", ["-hamishEnglish", mode])
            XCTAssertTrue(el(a, "cover-sticker-0").waitForExistence(timeout: 25))
            sleep(3)
            a.buttons["Label"].firstMatch.swipeUp()
            sleep(1)
            if tag.isEmpty {
                // الغلاف قد يحمل 12 من تجربة سابقة: يبدأ فارغًا
                a.buttons["Remove all"].firstMatch.tap()
                sleep(1)
                el(a, "sticker-tile-star").tap()
                sleep(1)
            }
            save("320-cover-medical" + tag)
            open(a, "flowers")
            if tag.isEmpty { el(a, "sticker-tile-rose").tap(); el(a, "sticker-tile-daisy").tap() }
            if !tag.isEmpty {
                // آخر ما استُخدم أولًا، ثم حذف وتراجع وحذف
                let d = el(a, "sticker-tile-daisy").frame, r = el(a, "sticker-tile-rose").frame
                XCTAssertTrue(d.minY == r.minY && d.minX < r.minX, "الترتيب لا يتبع آخر استخدام")
                func remove(_ shot: String?) {
                    el(a, "sticker-tile-lotus").press(forDuration: 1)
                    XCTAssertTrue(a.buttons["Delete"].firstMatch.waitForExistence(timeout: 4), "لا أمر حذف")
                    sleep(1)
                    if let shot { save(shot) }
                    a.buttons["Delete"].firstMatch.tap()
                    sleep(1)
                    XCTAssertFalse(el(a, "sticker-tile-lotus").exists, "لم يُحذف")
                }
                remove("331-sticker-delete")
                save("332-sticker-undo")
                a.buttons["Undo"].firstMatch.tap()
                sleep(1)
                XCTAssertTrue(el(a, "sticker-tile-lotus").exists, "التراجع لا يعيده")
                remove(nil)
            }
            save("321-cover-flowers" + tag)
            open(a, "landscapes")
            if tag.isEmpty { el(a, "sticker-tile-oasis").tap() }
            save("322-cover-landscapes" + tag)
            open(a, "mascot")
            if tag.isEmpty { el(a, "sticker-tile-me_hello").tap() }
            sleep(1)
            save("323-cover-mascot" + tag)
            XCTAssertTrue(el(a, "cover-sticker-4").exists, "لم تُضف أو لم تُحفظ")
            // أثناء السحب على الغلاف: الملصق وحده بلا إطار ولا مقابض، وتعود بعده
            let c = el(a, "cover-sticker-4").coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
            held("335-cover-dragging" + tag) {
                c.press(forDuration: 0.05, thenDragTo: c.withOffset(CGVector(dx: tag.isEmpty ? 18 : -18, dy: 22)), withVelocity: 100, thenHoldForDuration: 5)
            }
            XCTAssertTrue(el(a, "cover-sticker-turn").waitForExistence(timeout: 3), "المقابض لا تعود بعد السحب")
            a.buttons["Save"].firstMatch.tap()
            sleep(3)
            save("324-library" + tag)
            a.terminate()

            a = launch("stickers", ["-hamishEnglish", mode])
            XCTAssertTrue(el(a, "sticker-tab-medical").waitForExistence(timeout: 25))
            sleep(3)
            if tag.isEmpty {
                save("325-page-medical")
                XCTAssertTrue(a.buttons["demo"].firstMatch.exists)
                open(a, "study")
                save("326-page-study")
                open(a, "animals")
                save("327-page-animals")
                open(a, "landscapes")
            }
            XCTAssertTrue(el(a, "tray-sticker-lighthouse").waitForExistence(timeout: 5), "الدرج لا يعود إلى آخر مجموعة")
            save("328-page-landscapes" + tag)
            if !tag.isEmpty {
                // المحذوف في الغلاف محذوف هنا، والاستعادة تعيده
                open(a, "flowers")
                XCTAssertFalse(el(a, "tray-sticker-lotus").exists, "الحذف غير مشترك")
                save("333-page-restore")
                el(a, "sticker-restore").tap()
                sleep(1)
                XCTAssertTrue(el(a, "tray-sticker-lotus").exists, "الاستعادة لا تعيده")
                open(a, "landscapes")
            }
            // سحب بالإصبع من الدرج إلى الصفحة
            let placed = a.staticTexts.matching(NSPredicate(format: "label CONTAINS 'Sticker added'")).firstMatch
            let from = el(a, "tray-sticker-" + (tag.isEmpty ? "volcano" : "winter")).coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
            held("334-page-dragging" + tag) {
                from.press(forDuration: 0.05, thenDragTo: a.coordinate(withNormalizedOffset: CGVector(dx: 0.78, dy: tag.isEmpty ? 0.6 : 0.75)), withVelocity: 300, thenHoldForDuration: 5)
            }
            // الرسالة قد تختفي قبل الفحص: زر التراجع يصير متاحًا بعد وضعه
            XCTAssertTrue(placed.exists || a.buttons["Undo"].firstMatch.isEnabled, "السحب من الدرج لم يضع الملصق \(tag)")
            save("329-page-placed" + tag)
            // اتجاهات وسرعات أخرى: كل سحب جانبي يضع ملصقًا، والسحب العمودي يمرر الدرج فقط
            for (k, dx, dy, v) in [("oasis", 0.72, 0.45, 150), ("peaks", 0.85, 0.35, 600), ("lighthouse", 0.8, 0.7, 1000)] as [(String, CGFloat, CGFloat, CGFloat)] {
                sleep(4)
                XCTAssertFalse(placed.exists)
                el(a, "tray-sticker-" + k).coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
                    .press(forDuration: 0.05, thenDragTo: a.coordinate(withNormalizedOffset: CGVector(dx: dx, dy: dy)), withVelocity: XCUIGestureVelocity(v), thenHoldForDuration: 0.3)
                XCTAssertTrue(placed.waitForExistence(timeout: 3), "سحب \(k) لم يضع الملصق \(tag)")
            }
            sleep(4)
            let up = el(a, "tray-sticker-peaks").coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
            up.press(forDuration: 0.05, thenDragTo: up.withOffset(CGVector(dx: 6, dy: 140)), withVelocity: 300, thenHoldForDuration: 0.2)
            XCTAssertFalse(placed.waitForExistence(timeout: 1.5), "السحب العمودي وضع ملصقًا")
            a.terminate()
        }
        // الملصق خلف الاسم: يُسحب إلى مكانه في غلاف بلا لوحة، ثم في غلاف «بملصق»
        var b = launch("coversheet", ["-hamishEnglish", "-hamishLight"])
        XCTAssertTrue(el(b, "cover-sticker-0").waitForExistence(timeout: 25))
        sleep(3)
        b.buttons["Remove all"].firstMatch.tap()
        b.buttons["Elastic band"].firstMatch.tap()
        b.buttons["Label"].firstMatch.swipeUp()
        el(b, "sticker-tab-medical").tap()
        el(b, "sticker-tile-heart").tap()
        sleep(1)
        let h = el(b, "cover-sticker-0").coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        h.press(forDuration: 0.05, thenDragTo: h.withOffset(CGVector(dx: 22, dy: 76)), withVelocity: 100, thenHoldForDuration: 0.3)
        sleep(1)
        b.buttons["Save"].firstMatch.tap()
        sleep(3)
        save("336-behind-title")
        b.terminate()
        b = launch("coversheet", ["-hamishEnglish", "-hamishDark"])
        sleep(6)
        save("337-behind-title-preview")
        b.terminate()
        let a = launch("newnote", ["-hamishLight"])
        XCTAssertTrue(el(a, "sticker-tab-medical").waitForExistence(timeout: 25))
        a.scrollViews.containing(NSPredicate(format: "identifier BEGINSWITH 'sticker-tile-'")).firstMatch.swipeUp()
        open(a, "decor")
        save("330-newnote-ar")
        a.terminate()
    }

    /// الشاشة المقسومة: شريط واحد، ونافذة الاختيار، والسحب من الدرج إلى المستند الثاني، ومن مستند إلى آخر.
    func testSplit() {
        func el(_ a: XCUIApplication, _ id: String) -> XCUIElement { a.descendants(matching: .any).matching(identifier: id).firstMatch }
        for (mode, tag) in [("-hamishLight", ""), ("-hamishDark", "-dark")] {
            var a = launch("splitpick", ["-hamishEnglish", mode, "-hamishPage"])
            let field = el(a, "split-search")
            XCTAssertTrue(field.waitForExistence(timeout: 25), "نافذة الاختيار لم تُفتح")
            sleep(2)
            XCTAssertEqual(a.keyboards.count, 0, "لوحة المفاتيح ظهرت وحدها")
            save("380-split-picker" + tag)
            field.tap()
            field.typeText("anat")
            sleep(1)
            save("381-split-search" + tag)
            XCTAssertFalse(el(a, "split-doc-Study plan").exists)
            field.typeText("zz")
            sleep(1)
            save("382-split-none" + tag)
            a.buttons["Clear search"].firstMatch.tap()
            el(a, "split-doc-Lecture 7").tap()
            XCTAssertTrue(el(a, "split-close").waitForExistence(timeout: 8), "لم تُقسم الشاشة")
            sleep(2)
            XCTAssertEqual(a.buttons.matching(NSPredicate(format: "label == 'Insert tools'")).count, 1, "أكثر من شريط")
            save("383-split" + tag)
            // الإغلاق وشريط الإدراج مفتوح، وسحب الفاصل
            let x = el(a, "split-close"), line = el(a, "split-divider")
            let mid = a.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: x.frame.midX, dy: a.frame.height * 0.7))
            mid.press(forDuration: 0.1, thenDragTo: mid.withOffset(CGVector(dx: 150, dy: 0)), withVelocity: 300, thenHoldForDuration: 0.3)
            sleep(1)
            let moved = x.frame.midX
            save("389-split-resized" + tag)
            XCTAssertTrue(a.buttons["Insert tools"].firstMatch.isHittable, "الشريط محجوب عن VoiceOver")
            let pages = a.descendants(matching: .any).matching(identifier: "page-area").allElementsBoundByIndex.map { $0.frame }.sorted { $0.minX < $1.minX }
            XCTAssertEqual(pages.count, 2)
            if pages.count == 2 {
                XCTAssertGreaterThan(pages[0].width, moved - 60, "الأولى لا تملأ عرضها الجديد")
                XCTAssertLessThanOrEqual(pages[1].maxX, a.frame.maxX + 2, "الثانية مقصوصة")
                XCTAssertGreaterThan(pages[1].width, a.frame.maxX - moved - 60, "الثانية لا تملأ عرضها الجديد")
            }
            XCTAssertLessThan(x.frame.height, 60, "إطار زر الإغلاق هو إطار الفاصل")
            x.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
            sleep(2)
            XCTAssertGreaterThan(moved, a.frame.midX + 100, "سحب الفاصل لا يغيّر العرض")
            XCTAssertFalse(x.exists, "زر إغلاق الشاشة المقسومة لا يعمل")
            a.terminate()

            a = launch("splittray", ["-hamishEnglish", mode, "-hamishPage", "-open_as_tabs", tag.isEmpty ? "YES" : "NO"])
            XCTAssertTrue(el(a, "sticker-tab-medical").waitForExistence(timeout: 25))
            sleep(3)
            save("384-split-tray" + tag)
            func second() -> String { (a.descendants(matching: .any).matching(identifier: "page-area").allElementsBoundByIndex.max { $0.frame.minX < $1.frame.minX }?.label) ?? "" }
            let before = second()
            let tile = a.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'tray-sticker-'")).firstMatch
            tile.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).press(forDuration: 0.05,
                thenDragTo: a.coordinate(withNormalizedOffset: CGVector(dx: 0.88, dy: 0.5)), withVelocity: 300, thenHoldForDuration: 0.3)
            sleep(2)
            XCTAssertNotEqual(second(), before, "الملصق لم يصل إلى المستند الثاني \(tag)")
            save("385-split-dropped" + tag)
            // الفاصل تحته يجعل isHittable خطأ: لمسة حقيقية في مكانه
            el(a, "tray-close").coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
            sleep(1)
            XCTAssertFalse(el(a, "tray-close").exists, "زر إغلاق الدرج لا يعمل فوق الفاصل")
            // الملصق المحدد في الثاني يُسحب إلى الأول: الأصل يبقى
            let kept = second()
            let from = a.coordinate(withNormalizedOffset: CGVector(dx: 0.88, dy: 0.5))
            let e = expectation(description: "carry")
            DispatchQueue.global().async { for i in 1...3 { usleep(1_300_000); self.save("386-split-carry\(tag)-\(i)") }; e.fulfill() }
            from.press(forDuration: 0.05, thenDragTo: a.coordinate(withNormalizedOffset: CGVector(dx: 0.3, dy: 0.6)), withVelocity: 300, thenHoldForDuration: 3)
            wait(for: [e], timeout: 20)
            sleep(1)
            save("387-split-copied" + tag)
            XCTAssertEqual(second(), kept, "الأصلية تغيّرت")
            el(a, "split-close").coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
            sleep(2)
            XCTAssertFalse(el(a, "split-close").exists)
            save("388-split-closed" + tag)
            a.terminate()
        }
    }

    /// الجولة: المكتبة خطوتان ثم المستند أربع، والأزرار تعمل، وآخر خطوة تفتح قائمة الأدوات.
    func testTour() {
        func el(_ a: XCUIApplication, _ id: String) -> XCUIElement { a.buttons.matching(identifier: id).firstMatch }
        for (mode, tag, lang) in [("-hamishLight", "", "-hamishEnglish"), ("-hamishDark", "-dark", "-hamishEnglish"), ("-hamishLight", "-ar", "-hamishTab")] {
            var a = launch("tour-1", [lang, mode])
            XCTAssertTrue(el(a, "tour-next").waitForExistence(timeout: 25), "الترحيب لم يظهر")
            sleep(2)
            save("390-tour-welcome" + tag)
            el(a, "tour-next").tap()
            sleep(1)
            save("391-tour-new" + tag)
            el(a, "tour-next").tap()
            sleep(1)
            save("392-tour-topics" + tag)
            XCTAssertFalse(el(a, "tour-skip").exists, "«تخطي» في آخر خطوة")
            el(a, "tour-back").tap()
            sleep(1)
            el(a, "tour-next").tap()
            sleep(1)
            el(a, "tour-next").tap()
            sleep(1)
            XCTAssertFalse(el(a, "tour-next").exists, "الجولة لم تنته")
            a.terminate()

            a = launch("tour-4", [lang, mode, "-open_as_tabs", tag == "-dark" ? "NO" : "YES"])
            XCTAssertTrue(el(a, "tour-next").waitForExistence(timeout: 25), "جولة المستند لم تظهر")
            sleep(4)
            for n in ["393-tour-pen", "394-tour-undo", "395-tour-more", "396-tour-toolbar"] {
                save(n + tag)
                if n.hasPrefix("396") { break }
                el(a, "tour-next").tap()
                sleep(2)
            }
            el(a, "tour-tools").tap()
            sleep(3)
            save("397-tour-tools" + tag)
            XCTAssertTrue(a.descendants(matching: .any).matching(identifier: "tool-pen").firstMatch.exists, "قائمة الأدوات لم تُفتح")
            a.terminate()
        }
    }

    /// بلا تبويبات: شريط الأدوات عائم وفيه زر المكتبة، ونافذتا الملصقات والصور تحت زرهما.
    func testNoTabs() {
        /// زر إغلاق مرئي (اختصار لوحة المفاتيح بالاسم نفسه مخفي)
        func tabs(_ a: XCUIApplication) -> Bool {
            a.buttons.matching(NSPredicate(format: "label == 'Close tab'")).allElementsBoundByIndex.contains { $0.frame.width > 20 && $0.isHittable }
        }
        func el(_ a: XCUIApplication, _ id: String) -> XCUIElement { a.descendants(matching: .any).matching(identifier: id).firstMatch }
        for (mode, tag) in [("-hamishLight", ""), ("-hamishDark", "-dark")] {
            let a = launch("penbar", ["-hamishEnglish", mode, "-open_as_tabs", "NO"])
            let home = el(a, "reader-library")
            XCTAssertTrue(home.waitForExistence(timeout: 25), "زر المكتبة غير موجود")
            sleep(5)
            XCTAssertFalse(tabs(a), "شريط التبويبات ظاهر")
            save("360-notabs" + tag)
            // صفحة أخرى: أعلاها تحت الشريط لا خلفه
            a.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.7)).press(forDuration: 0.05, thenDragTo: a.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.45)), withVelocity: 400, thenHoldForDuration: 0.3)
            sleep(2)
            save("361-notabs-scrolled" + tag)
            a.buttons["Insert tools"].firstMatch.tap()
            sleep(1)
            for (b, id, n) in [("Stickers", "sticker-tab-medical", "362-stickers"), ("Image", "", "363-photos")] {
                let button = a.buttons[b].firstMatch
                XCTAssertTrue(button.waitForExistence(timeout: 4), "لا زر \(b)")
                button.tap()
                sleep(2)
                save(n + tag)
                let close = el(a, "tray-close")
                XCTAssertTrue(close.exists, "النافذة لم تُفتح \(b)")
                let mid = close.frame.maxX + 12 - 145
                XCTAssertEqual(mid, button.frame.midX, accuracy: 40, "النافذة ليست تحت زرها \(b)")
                XCTAssertGreaterThan(close.frame.minY, button.frame.maxY, "النافذة فوق زرها \(b)")
                if !id.isEmpty { XCTAssertTrue(el(a, id).exists) }
                close.tap()
                sleep(1)
            }
            home.tap()
            XCTAssertTrue(el(a, "order-side-Pharmacology").waitForExistence(timeout: 8), "المكتبة لم تُفتح")
            sleep(2)
            XCTAssertFalse(tabs(a), "شريط التبويبات ظاهر في المكتبة")
            save("364-library" + tag)
            a.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH 'demo'")).firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.3)).tap()
            XCTAssertTrue(home.waitForExistence(timeout: 8), "المستند لم يُفتح من المكتبة")
            sleep(2)
            save("365-back" + tag)
            a.terminate()
        }
    }

    /// البنود 5–8: تكبير الملصق وتدويره على الصفحة، و⋮ للمجلدات، وتحديدها بالضغط المطوّل والتمرير، ومشاركة كل موضوع في ملف.
    func testFolders() {
        func el(_ a: XCUIApplication, _ id: String) -> XCUIElement { a.descendants(matching: .any).matching(identifier: id).firstMatch }
        func at(_ a: XCUIApplication, _ x: CGFloat, _ y: CGFloat) -> XCUICoordinate { a.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: x, dy: y)) }
        /// صور والإصبع على الشاشة.
        func held(_ name: String, _ act: () -> Void) {
            let e = expectation(description: name)
            DispatchQueue.global().async {
                for i in 1...4 { usleep(1_300_000); self.save("\(name)-\(i)") }
                e.fulfill()
            }
            act()
            wait(for: [e], timeout: 20)
        }
        /// زر النافذة، لا الزر الذي باسمه في الشريط السفلي.
        func inSheet(_ a: XCUIApplication, _ label: String) -> XCUIElement? {
            a.buttons.matching(NSPredicate(format: "label == %@", label)).allElementsBoundByIndex.last { $0.frame.maxY < a.frame.height - 130 }
        }
        let s = ["Pharmacology", "Anatomy", "Physiology"]
        for tag in ["", "-dark"] {
            let args = ["-hamishEnglish", tag.isEmpty ? "-hamishLight" : "-hamishDark", "-hamishTab"]
            var a = launch("liball", args)
            XCTAssertTrue(el(a, "folder-" + s[0]).waitForExistence(timeout: 25))
            sleep(4)
            let shown = s.sorted { el(a, "folder-" + $0).frame.midX < el(a, "folder-" + $1).frame.midX }
            // ⋮ في الصفحة
            el(a, "folder-menu-" + shown[0]).tap()
            XCTAssertTrue(a.buttons["Delete topic…"].firstMatch.waitForExistence(timeout: 5), "قائمة ⋮ لم تُفتح")
            sleep(1)
            save("340-folder-menu" + tag)
            at(a, a.frame.width - 30, a.frame.height - 30).tap()
            sleep(1)
            // القائمة الجانبية: الخيارات تظهر والإصبع على الشاشة
            held("341-side-hold" + tag) { el(a, "order-side-" + s[1]).press(forDuration: 5) }
            XCTAssertTrue(a.buttons["Rename"].firstMatch.exists, "الضغط المطوّل في القائمة")
            XCTAssertTrue(el(a, "folder-" + s[0]).exists, "الضغط المطوّل فتح المادة")
            at(a, a.frame.width - 30, a.frame.height - 30).tap()
            sleep(1)
            // ضغط مطوّل ثم تمرير
            let p = el(a, "folder-" + shown[0]).coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.4))
            let q = el(a, "folder-" + shown[2]).coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.4))
            held("342-sweep" + tag) { p.press(forDuration: 0.7, thenDragTo: q, withVelocity: 250, thenHoldForDuration: 4) }
            XCTAssertTrue(a.staticTexts["3 selected"].firstMatch.waitForExistence(timeout: 3), "التمرير لم يحدد الثلاثة")
            XCTAssertFalse(a.buttons["Duplicate"].firstMatch.isEnabled, "التكرار متاح مع مجلد")
            save("343-selected" + tag)
            a.buttons["Share"].firstMatch.tap()
            XCTAssertTrue(a.staticTexts["Share 3 topics"].firstMatch.waitForExistence(timeout: 5), "نافذة المشاركة")
            sleep(1)
            save("344-share-topics" + tag)
            if tag.isEmpty {
                inSheet(a, "Share")?.tap()
                XCTAssertTrue(a.otherElements["ActivityListView"].firstMatch.waitForExistence(timeout: 60), "نافذة النظام لم تظهر")
                sleep(2)
                save("345-share-system")
                a.terminate()
                a = launch("liball", args)
                XCTAssertTrue(el(a, "folder-" + s[0]).waitForExistence(timeout: 25))
                sleep(4)
                el(a, "folder-" + s[1]).press(forDuration: 0.8)
                XCTAssertTrue(a.staticTexts["1 selected"].firstMatch.waitForExistence(timeout: 3))
                // الانتقال إلى مجلد آخر: التحديد يبقى، ويُضاف إليه
                el(a, "order-side-" + s[0]).tap()
                XCTAssertTrue(el(a, "folder-Pharmacology/Practical").waitForExistence(timeout: 5))
                XCTAssertTrue(a.staticTexts["1 selected"].firstMatch.exists, "التحديد ضاع عند الانتقال")
                el(a, "folder-Pharmacology/Practical").tap()
                XCTAssertTrue(a.staticTexts["2 selected"].firstMatch.waitForExistence(timeout: 3))
                sleep(1)
                save("346-kept")
                a.buttons["Move"].firstMatch.tap()
                XCTAssertTrue(a.staticTexts["Move 2 items to…"].firstMatch.waitForExistence(timeout: 5))
                sleep(1)
                save("347-move")
                a.buttons["Close"].firstMatch.tap()
                sleep(1)
                a.buttons["Delete"].firstMatch.tap()
                XCTAssertTrue(a.staticTexts["Delete 2 items?"].firstMatch.waitForExistence(timeout: 5))
                sleep(1)
                save("348-delete")
                inSheet(a, "Delete")?.tap()
                XCTAssertTrue(a.buttons["Undo"].firstMatch.waitForExistence(timeout: 4))
                XCTAssertFalse(el(a, "folder-Pharmacology/Practical").exists, "المجلد لم يُحذف")
                a.buttons["Undo"].firstMatch.tap()
                XCTAssertTrue(el(a, "folder-Pharmacology/Practical").waitForExistence(timeout: 4), "التراجع لم يعده")
            } else {
                a.buttons["Cancel"].firstMatch.tap()
                sleep(1)
                a.buttons["End selection"].firstMatch.tap()
                sleep(1)
                XCTAssertFalse(a.staticTexts["3 selected"].exists)
            }
            a.terminate()

            // الملصق على الصفحة: يوضع بنقرة، ثم يُكبَّر من الزاوية ويُدوَّر من المقبض
            a = launch("stickers", args + ["-hamishPage"])
            let page = el(a, "page-area")
            XCTAssertTrue(el(a, "sticker-tab-flowers").waitForExistence(timeout: 25))
            sleep(4)
            el(a, "sticker-tab-medical").tap()
            sleep(1)
            el(a, "tray-sticker-heart").coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
            sleep(1)
            let W = page.frame.width
            let c = CGPoint(x: max(page.frame.minX, 0) + min(W, a.frame.width) * 0.75, y: a.frame.height * 0.5)
            at(a, c.x, c.y).tap()
            sleep(2)
            save("350-frame" + tag)
            func now() -> [Int] { (page.value as? String ?? "").split(separator: " ").compactMap { Int($0) } }
            XCTAssertEqual(now(), [160, 0], "الملصق لم يوضع")
            let h = W * 0.08
            at(a, c.x + h, c.y + h).press(forDuration: 0.1, thenDragTo: at(a, c.x + h + 60, c.y + h + 60), withVelocity: 200, thenHoldForDuration: 0.3)
            sleep(1)
            save("351-bigger" + tag)
            XCTAssertEqual(CGFloat(now().first ?? 0) / 1000, 0.16 + 60 / W, accuracy: 0.03, "التكبير من الزاوية")
            let m = CGPoint(x: c.x + 30, y: c.y + 30), reach = h + 60 / 2 + 30
            held("352-rotating" + tag) {
                at(a, m.x, m.y + reach).press(forDuration: 0.1, thenDragTo: at(a, m.x - reach * 0.6, m.y + reach * 0.8), withVelocity: 200, thenHoldForDuration: 4)
            }
            save("353-rotated" + tag)
            XCTAssertEqual(CGFloat(now().last ?? 0), 37, accuracy: 6, "التدوير من المقبض")
            at(a, c.x, 200).tap()
            sleep(1)
            save("354-done" + tag)
            a.terminate()
        }
    }

    /// «فتح» في شريط التحديد: مستندان بلا سؤال، ومجلد فيه 12 بنافذة، وتشغيل التبويبات. ثم طرف شريط التبويبات أثناء السحب.
    func testOpenMany() {
        func el(_ a: XCUIApplication, _ id: String) -> XCUIElement { a.descendants(matching: .any).matching(identifier: id).firstMatch }
        func button(_ a: XCUIApplication, _ label: String) -> XCUIElement { a.buttons.matching(NSPredicate(format: "label == %@", label)).firstMatch }
        func text(_ a: XCUIApplication, _ label: String) -> XCUIElement { a.staticTexts.matching(NSPredicate(format: "label == %@", label)).firstMatch }
        for tag in ["", "-dark"] {
            let a = launch("openmany", ["-hamishEnglish", tag.isEmpty ? "-hamishLight" : "-hamishDark", "-hamishTab", "-open_as_tabs", "YES"])
            XCTAssertTrue(button(a, "Select").waitForExistence(timeout: 25))
            sleep(4)
            save("460-library" + tag)
            button(a, "Select").tap()
            sleep(1)
            let open = el(a, "select-ph_folder_open")
            XCTAssertTrue(open.waitForExistence(timeout: 4), "لا زر فتح")
            XCTAssertFalse(open.isEnabled, "الزر غير باهت بلا تحديد")
            for n in ["Lecture notes", "Antibiotics"] { text(a, n).tap() }
            sleep(1)
            save("461-select-two" + tag)
            XCTAssertTrue(open.isEnabled)
            open.tap()
            XCTAssertTrue(button(a, "Library").waitForExistence(timeout: 8), "لم يُفتح المستند")
            sleep(3)
            XCTAssertTrue(button(a, "Antibiotics").exists && button(a, "Lecture notes").exists, "لكل مستند تبويب")
            save("462-two-open" + tag)
            button(a, "Library").tap()
            sleep(2)
            // مجلد فيه 12
            button(a, "Select").tap()
            sleep(1)
            el(a, "folder-Slides").tap()
            sleep(1)
            save("463-select-folder" + tag)
            open.tap()
            let go = el(a, "open-confirm")
            XCTAssertTrue(go.waitForExistence(timeout: 5), "لا نافذة تأكيد")
            sleep(1)
            save("464-confirm" + tag)
            go.tap()
            XCTAssertTrue(button(a, "Library").waitForExistence(timeout: 8))
            sleep(4)
            save("465-many-open" + tag)
            // طرف الشريط أثناء السحب
            let y = button(a, "Library").frame.midY, w = a.frame.width
            func at(_ x: CGFloat) -> XCUICoordinate { a.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: x, dy: y)) }
            at(w * 0.5).press(forDuration: 0.05, thenDragTo: at(w * 0.5 + 90), withVelocity: 200, thenHoldForDuration: 0.3)
            sleep(1)
            save("466-edge-right" + tag)
            at(w * 0.5).press(forDuration: 0.05, thenDragTo: at(w * 0.5 - 330), withVelocity: 200, thenHoldForDuration: 0.3)
            sleep(1)
            save("467-edge-left" + tag)
            for _ in 0..<5 { at(w * 0.85).press(forDuration: 0.05, thenDragTo: at(w * 0.3), withVelocity: 1500, thenHoldForDuration: 0) }
            sleep(1)
            let last = a.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Slides '")).allElementsBoundByIndex.filter { $0.isHittable }.max { $0.frame.maxX < $1.frame.maxX }
            last?.tap()
            sleep(4)
            save("468-last-tab" + tag)
            // التبويب المفتوح نفسه عند الطرفين: يبقى منحنيًا
            at(w * 0.5).press(forDuration: 0.05, thenDragTo: at(w * 0.5 + 110), withVelocity: 200, thenHoldForDuration: 0.4)
            sleep(1)
            save("471-open-right" + tag)
            let one = button(a, "Slides 6")
            if one.isHittable { one.tap(); sleep(3) }
            let left = one.frame.minX - button(a, "Library").frame.maxX
            at(w * 0.9).press(forDuration: 0.05, thenDragTo: at(w * 0.9 - left - 70), withVelocity: 200, thenHoldForDuration: 0.4)
            sleep(1)
            save("472-open-left" + tag)
            button(a, "Library").tap()
            sleep(2)
            save("469-library-many" + tag)
            a.terminate()
        }
        // التبويبات مطفأة
        let a = launch("openmany", ["-hamishEnglish", "-hamishLight", "-open_as_tabs", "NO"])
        XCTAssertTrue(button(a, "Select").waitForExistence(timeout: 25))
        sleep(4)
        button(a, "Select").tap()
        sleep(1)
        for n in ["Lecture notes", "Antibiotics"] { text(a, n).tap() }
        el(a, "select-ph_folder_open").tap()
        let go = el(a, "open-confirm")
        XCTAssertTrue(go.waitForExistence(timeout: 5), "لا عرض لتشغيل التبويبات")
        sleep(1)
        save("470-turn-on")
        go.tap()
        XCTAssertTrue(button(a, "Library").waitForExistence(timeout: 8), "التبويبات لم تُشغَّل")
        a.terminate()
    }

    /// القائمة الجانبية تُغلق وتعود، ولون المجلد، ونافذة الامتحان بالساعة، وحجم الأشرطة.
    func testTenEdits() {
        func el(_ a: XCUIApplication, _ id: String) -> XCUIElement { a.descendants(matching: .any).matching(identifier: id).firstMatch }
        func button(_ a: XCUIApplication, _ label: String) -> XCUIElement { a.buttons.matching(NSPredicate(format: "label == %@", label)).firstMatch }
        for tag in ["", "-dark"] {
            let a = launch("liball", ["-hamishEnglish", tag.isEmpty ? "-hamishLight" : "-hamishDark", "-hamishTab", "-open_as_tabs", "YES"])
            let side = el(a, "order-side-Pharmacology")
            XCTAssertTrue(side.waitForExistence(timeout: 25))
            sleep(4)
            XCTAssertFalse(button(a, "Library").exists && button(a, "Library").isHittable, "تبويب المكتبة ظاهر داخلها")
            XCTAssertTrue(button(a, "Settings").isHittable, "لا زر إعدادات في أعلى الصفحة")
            XCTAssertTrue(button(a, "All cards").isHittable, "لا زر كل البطاقات")
            // إغلاق القائمة وإعادتها
            el(a, "sidebar-toggle").tap()
            sleep(1)
            save("420-side-closed" + tag)
            XCTAssertFalse(side.exists && side.isHittable, "القائمة لم تُغلق")
            el(a, "sidebar-toggle").tap()
            XCTAssertTrue(side.waitForExistence(timeout: 3), "القائمة لم تعد")
            sleep(1)
            // لون المجلد من قائمته
            el(a, "folder-menu-Pharmacology").tap()
            XCTAssertTrue(el(a, "folder-color-GREEN").waitForExistence(timeout: 4), "لا ألوان في القائمة")
            el(a, "folder-color-GREEN").tap()
            sleep(1)
            save("421-color-menu" + tag)
            XCTAssertTrue(el(a, "folder-color-GREEN").isSelected, "اللون لم يُختر")
            a.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: a.frame.width - 30, dy: a.frame.height - 30)).tap()
            sleep(1)
            save("422-colored" + tag)
            // موعد الامتحان
            side.tap()
            let exam = el(a, "exam-button")
            XCTAssertTrue(exam.waitForExistence(timeout: 5))
            exam.tap()
            let time = el(a, "exam-time")
            XCTAssertTrue(time.waitForExistence(timeout: 5), "نافذة الامتحان لم تُفتح")
            sleep(1)
            XCTAssertEqual(time.label, "Add time")
            save("423-exam-new" + tag)
            time.tap()
            sleep(1)
            save("424-exam-wheel" + tag)
            XCTAssertNotEqual(time.label, "Add time")
            let wheels = a.pickerWheels
            XCTAssertGreaterThanOrEqual(wheels.count, 2, "العجلة لم تظهر")
            if wheels.count > 0 { wheels.element(boundBy: 0).swipeUp() }
            sleep(1)
            time.tap()
            sleep(1)
            save("425-exam-time" + tag)
            button(a, "Next month").tap()
            sleep(1)
            save("426-exam-next" + tag)
            el(a, "exam-save").tap()
            sleep(1)
            XCTAssertTrue(exam.label.contains("Exam in"), "زر الموضوع: \(exam.label)")
            save("427-exam-saved" + tag)
            exam.tap()
            XCTAssertTrue(time.waitForExistence(timeout: 5))
            sleep(1)
            button(a, "Exam date").tap()
            time.tap()
            sleep(1)
            el(a, "exam-no-time").tap()
            sleep(1)
            XCTAssertEqual(time.label, "Add time", "الساعة لم تُحذف")
            el(a, "exam-save").tap()
            sleep(1)
            XCTAssertFalse(exam.label.contains("Exam in"), "الزر لا يعرض التاريخ: \(exam.label)")
            save("428-exam-date" + tag)
            // المستند ثم المكتبة: التبويبات تنزلق
            button(a, "demo").tap()
            XCTAssertTrue(button(a, "Library").waitForExistence(timeout: 8), "لا تبويب مكتبة في المستند")
            sleep(3)
            save("429-doc" + tag)
            button(a, "Library").tap()
            sleep(2)
            save("430-back" + tag)
            a.terminate()
        }
    }
}
