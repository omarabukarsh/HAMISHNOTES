import XCTest
@testable import Hamish

/// فترات المؤقت وتعديلها، وأرقام صفحة الإحصاءات، والمراحل التي انتهت والتطبيق مغلق.
final class StudyTimeTests: XCTestCase {
    private let cal = StudyDay.calendar(TimeZone(identifier: "Europe/Berlin")!)
    private func at(_ y: Int, _ m: Int, _ d: Int, _ h: Int, _ mi: Int, _ s: Int = 0) -> Int64 {
        Int64(cal.date(from: DateComponents(year: y, month: m, day: d, hour: h, minute: mi, second: s))!.timeIntervalSince1970 * 1000)
    }
    private let min: Int64 = 60_000

    func testCalendar() {
        XCTAssertEqual(StudyMonth(year: 2026, month: 12).firstWeekday, 3) // الثلاثاء
        XCTAssertEqual(StudyMonth(year: 2026, month: 12).lead(firstWeekday: 1), 2)
        XCTAssertEqual(StudyMonth(year: 2026, month: 12).lead(firstWeekday: 2), 1)
        XCTAssertEqual(StudyMonth(year: 2028, month: 2).days, 29)
        XCTAssertEqual(StudyMonth(year: 2026, month: 12).moved(1), StudyMonth(year: 2027, month: 1))
        XCTAssertEqual(StudyMonth(year: 2027, month: 1).moved(-1), StudyMonth(year: 2026, month: 12))
        XCTAssertEqual(StudyDay.before("2027-01-01"), "2026-12-31")
        XCTAssertEqual(StudyDay.before("2028-03-01"), "2028-02-29")
        XCTAssertEqual(StudyDay.last(3, to: "2027-01-01"), ["2026-12-30", "2026-12-31", "2027-01-01"])
        // الأربعاء 23: الأسبوع من الأحد 20
        XCTAssertEqual(StudyDay.week(to: "2026-12-23", firstWeekday: 1), ["2026-12-20", "2026-12-21", "2026-12-22", "2026-12-23"])
        XCTAssertEqual(StudyDay.week(to: "2026-12-20", firstWeekday: 1), ["2026-12-20"])
        for off in stride(from: 0, to: 4000, by: 37) {
            let d = Date(timeIntervalSince1970: 1_700_000_000 + Double(off) * 86_400)
            let p = StudyDay.parts(StudyDay.key(d, cal))!
            XCTAssertEqual(StudyDay.weekday(p.year, p.month, p.day), cal.component(.weekday, from: d))
        }
    }

    func testRecordingGrowsOneSpan() {
        var log = StudyLog(), st: [String: Int64] = [:]
        let a = at(2026, 12, 22, 9, 10)
        for k in 0..<100 { log.record(a + Int64(k) * 30_000, a + Int64(k + 1) * 30_000, "Bio", &st, cal: cal) }
        XCTAssertEqual(log.spans.count, 1)
        XCTAssertEqual(log.spans[0].fromMin, 9 * 60 + 10)
        XCTAssertEqual(log.spans[0].toMin, 10 * 60)
        XCTAssertEqual(st, ["2026-12-22": 50 * min, "focus|2026-12-22|Bio": 50 * min])
        // إيقاف مؤقت ثم متابعة: فترة جديدة
        log.record(at(2026, 12, 22, 10, 5), at(2026, 12, 22, 10, 15), "Bio", &st, cal: cal)
        XCTAssertEqual(log.list("2026-12-22", "Bio").map(\.ms), [50 * min, 10 * min])
        // موضوع آخر بلا توقف: فترة جديدة
        log.record(at(2026, 12, 22, 10, 15), at(2026, 12, 22, 10, 20), "Chem", &st, cal: cal)
        XCTAssertEqual(log.list("2026-12-22", "Chem").count, 1)
        XCTAssertEqual(st["2026-12-22"], 65 * min)
    }

    func testMidnight() {
        var log = StudyLog(), st: [String: Int64] = [:]
        log.record(at(2026, 12, 31, 23, 40), at(2027, 1, 1, 0, 15), "", &st, cal: cal)
        XCTAssertEqual(st["2026-12-31"], 20 * min)
        XCTAssertEqual(st["2027-01-01"], 15 * min)
        XCTAssertEqual(log.spans.map(\.fromMin), [1420, 0])
        XCTAssertEqual(log.spans.map(\.toMin), [1440, 15])
        // يوم تغيير الساعة (23 ساعة): المدة الحقيقية
        log.record(at(2026, 3, 29, 1, 30), at(2026, 3, 29, 3, 30), "", &st, cal: cal)
        XCTAssertEqual(st["2026-03-29"], 60 * min)
    }

    func testEditing() {
        var log = StudyLog(), st: [String: Int64] = ["2026-12-22": 25 * min, "2026-12-22|doc": 25 * min]
        log.record(at(2026, 12, 22, 9, 10, 20), at(2026, 12, 22, 10, 0, 40), "Bio", &st, cal: cal)
        let id = log.spans[0].id, was = log.spans[0].ms
        // الموضوع وحده: المدة بثوانيها
        log.edit(id, from: 550, to: 600, subject: "Chem", &st)
        XCTAssertEqual(st["focus|2026-12-22|Chem"], was)
        XCTAssertNil(st["focus|2026-12-22|Bio"])
        XCTAssertEqual(st["2026-12-22"], 25 * min + was)
        log.edit(id, from: 555, to: 600, subject: "Chem", &st)
        XCTAssertEqual(st["focus|2026-12-22|Chem"], 45 * min + 40_000)
        log.edit(id, from: 555, to: 585, subject: "Chem", &st)
        XCTAssertEqual(st["2026-12-22"], 55 * min)
        log.edit(id, from: 585, to: 585, subject: "Chem", &st)
        XCTAssertEqual(st["2026-12-22"], 55 * min, "مدة صفر لا تُحفظ")
        // المؤقت ما زال يعمل بعد التعديل: فترة جديدة، لا تُغيّر المعدّلة
        log.record(at(2026, 12, 22, 10, 0, 40), at(2026, 12, 22, 10, 5, 40), "Chem", &st, cal: cal)
        XCTAssertEqual(log.spans.count, 2)
        XCTAssertEqual(log.spans[0].toMin, 585)
        log.insert(day: "2026-12-22", from: 0, to: 20, subject: "", &st)
        XCTAssertEqual(st["2026-12-22"], 80 * min)
        for s in log.spans { log.remove(s.id, &st) }
        XCTAssertEqual(st, ["2026-12-22": 25 * min, "2026-12-22|doc": 25 * min])
    }

    func testOldDaysKeepOnlyTheirTotal() {
        var log = StudyLog(), st: [String: Int64] = ["2026-11-02": 70 * min, "focus|2026-11-02|Bio": 50 * min]
        log.insert(day: "2026-11-02", from: 600, to: 610, subject: "Bio", &st)
        XCTAssertEqual(log.rest("2026-11-02", "Bio", st), 50 * min)
        log.setRest("2026-11-02", "Bio", to: 30 * min, subject: "Bio", &st)
        XCTAssertEqual(st["2026-11-02"], 60 * min)
        XCTAssertEqual(st["focus|2026-11-02|Bio"], 40 * min)
        log.setRest("2026-11-02", "Bio", to: 30 * min, subject: "Chem", &st)
        XCTAssertEqual(st["focus|2026-11-02|Chem"], 30 * min)
        XCTAssertEqual(st["focus|2026-11-02|Bio"], 10 * min)
        log.setRest("2026-11-02", "Chem", to: 0, subject: "Chem", &st)
        XCTAssertNil(st["focus|2026-11-02|Chem"])
        XCTAssertEqual(st["2026-11-02"], 30 * min)
    }

    func testRename() {
        var log = StudyLog(), st: [String: Int64] = ["focus|2026-11-02|Bio": 5, "focus|2026-11-02|Bio 2": 7, "2026-11-02|Bio": 9]
        log.insert(day: "2026-11-03", from: 0, to: 1, subject: "Bio", &st)
        log.rename("Bio", "Bio 2", &st)
        XCTAssertEqual(st["focus|2026-11-02|Bio 2"], 12)
        XCTAssertNil(st["focus|2026-11-02|Bio"])
        XCTAssertEqual(st["2026-11-02|Bio"], 9)
        XCTAssertEqual(log.list("2026-11-03", "Bio 2").count, 1)
    }

    func testIndex() {
        let st: [String: Int64] = ["2026-12-22": 120 * min, "2026-12-22|a": 30 * min, "2026-12-22|gone": 15 * min,
                                   "focus|2026-12-22|Bio": 50 * min, "focus|2026-12-22|": 25 * min, "pomo|2026-12-22": 3,
                                   "2026-12-23": 40 * min, "2026-12-23|a": 40 * min, "2026-12-24": 30_000]
        let x = StudyIndex(st) { $0 == "a" ? "Bio" : nil }
        let d = x["2026-12-22"]
        XCTAssertEqual(d.shares.map(\.subject), ["Bio", ""])
        XCTAssertEqual(d.shares.map(\.ms), [80 * min, 40 * min])
        XCTAssertEqual(d.shares[1].lost, 15 * min)
        XCTAssertEqual(d.shares.reduce(0) { $0 + $1.ms }, d.total)
        XCTAssertEqual(d.reading, 45 * min)
        XCTAssertEqual(d.files.count, 2)
        let r = x.report(month: StudyMonth(year: 2026, month: 12), goal: 60 * min)
        XCTAssertEqual(r.studied, 2)
        XCTAssertEqual(r.goalDays, 1)
        XCTAssertEqual(r.info.sessions, 3)
        XCTAssertEqual(r.info.files, ["a", "gone"])
        XCTAssertEqual(r.info.shares[0].docs["a"], 70 * min)
        XCTAssertEqual(r.average, (160 * min + 30_000) / 2)
        XCTAssertEqual(x.streak(to: "2026-12-23"), 2)
        XCTAssertEqual(x.streak(to: "2026-12-24"), 2, "اليوم لم يُدرس بعد")
        XCTAssertEqual(x.streak(to: "2026-12-26"), 0)
        XCTAssertEqual(StudyIndex(st, only: ["2026-12-23"]) { _ in "" }.days.count, 1)
        XCTAssertEqual(StudyIndex([:]) { _ in nil }.report(month: StudyMonth(year: 2026, month: 2), goal: 1), StudyReport())
    }

    func testShapes() {
        XCTAssertEqual(StudyShape.percents([930, 586, 430, 210]).reduce(0, +), 100)
        XCTAssertEqual(StudyShape.percents([1, 1, 1]), [34, 33, 33])
        XCTAssertEqual(StudyShape.percents([]), [])
        let ring = StudyShape.ring([930, 586, 430, 210, 1], cap: 0.02, gap: 0.01)
        XCTAssertEqual(ring.count, 5)
        for (a, b) in zip(ring, ring.dropFirst()) { XCTAssertGreaterThan(b.from - a.to, 0.049) }
        XCTAssertGreaterThan(ring[0].from, 0.02)
        XCTAssertLessThan(ring[4].to, 0.981)
        XCTAssertEqual(StudyShape.ring([5], cap: 0.02, gap: 0.01).count, 1)
        XCTAssertEqual(StudyShape.ring(Array(repeating: 1, count: 60), cap: 0.02, gap: 0.01).count, 60)
        // نصف الهدف يملأ نصف المساحة
        let h = StudyShape.stack([40, 20], full: 120, height: 100, gap: 4, least: 3)
        XCTAssertEqual(h.reduce(0, +) + 4, 50, accuracy: 0.001)
        XCTAssertGreaterThan(h[0], h[1])
        XCTAssertEqual(StudyShape.stack([200], full: 120, height: 100, gap: 4, least: 3), [100])
        for n in 1...12 {
            let s = StudyShape.stack(Array(repeating: 1, count: n), full: 10_000, height: 20, gap: 1, least: 2)
            XCTAssertLessThanOrEqual(s.reduce(0, +) + Double(n - 1), 20.0001)
        }
        XCTAssertTrue(StudyShape.contiguous([5, 6, 7]))
        XCTAssertFalse(StudyShape.contiguous([5, 7]))
    }

    func testReadingIsNotCountedTwiceWithTheTimer() {
        var cal = StudyDay.calendar(TimeZone(identifier: "UTC")!)
        cal.locale = Locale(identifier: "en_US_POSIX")
        let t = Int64(cal.date(from: DateComponents(year: 2027, month: 1, day: 2, hour: 9, minute: 30))!.timeIntervalSince1970 * 1000)
        var st: [String: Int64] = [:]
        // انتهت الجلسة قبل ثانيتين: لا يُحسب من الثواني الخمس إلا ما بعدها
        StudyLog.read(t - 5000, t, counted: t - 2000, doc: "a", &st, cal: cal)
        XCTAssertEqual(st, ["2027-01-02": 2000, "2027-01-02|a": 2000, "hour|2027-01-02|9|a": 2000])
        StudyLog.read(t - 5000, t, counted: t, doc: "a", &st, cal: cal)
        XCTAssertEqual(st["2027-01-02"], 2000)
        // بلا مؤقت، أو بعد إرجاع ساعة الجهاز: كل الوقت
        StudyLog.read(t - 5000, t, counted: 0, doc: "a", &st, cal: cal)
        StudyLog.read(t - 5000, t, counted: t + 90_000, doc: "a", &st, cal: cal)
        XCTAssertEqual(st["2027-01-02|a"], 12_000)
        // جلسة وقراءة بعدها: المجموع هو الوقت الذي مرّ فعلًا
        var log = StudyLog(), all: [String: Int64] = [:]
        log.record(t, t + 63_000, "S", &all, cal: cal)
        for k in 0..<13 { let n = t + 65_000 + Int64(k) * 5000; StudyLog.read(n - 5000, n, counted: t + 63_000, doc: "a", &all, cal: cal) }
        XCTAssertEqual(all["2027-01-02"], 125_000)
    }

    func testFileReadOnlyDuringTheTimerCountsAsOpened() {
        let cal = StudyDay.calendar(TimeZone(identifier: "UTC")!)
        var log = StudyLog(), st: [String: Int64] = [:]
        log.record(0, 25 * min, "S", &st, cal: cal)
        for k in 1...300 { StudyLog.read(Int64(k - 1) * 5000, Int64(k) * 5000, counted: Int64(k) * 5000, doc: "a", &st, cal: cal) }
        let d = StudyIndex(st) { _ in "S" }["1970-01-01"]
        XCTAssertEqual(d.files, ["a"])
        XCTAssertEqual(d.total, 25 * min, "فُتح بلا وقت زائد")
        XCTAssertEqual(d.reading, 0)
        XCTAssertEqual(d.shares.map { $0.ms }, [25 * min])
        XCTAssertTrue(d.shares[0].files.isEmpty)
        // ثم قُرئ بعد المؤقت: يبقى ملفًا واحدًا
        StudyLog.read(25 * min, 26 * min, counted: 25 * min, doc: "a", &st, cal: cal)
        let e = StudyIndex(st) { _ in "S" }["1970-01-01"]
        XCTAssertEqual(e.files.count, 1)
        XCTAssertEqual(e.total, 26 * min)
    }

    func testHoursJoinReadingAndTimer() {
        let d = "2027-01-02"
        let st: [String: Int64] = [d: 35 * min, "\(d)|a": 20 * min, "hour|\(d)|9|a": 12 * min, "hour|\(d)|9|gone": 3 * min, "hour|\(d)|x|a": min]
        let i = StudyIndex(st) { $0 == "a" ? "Math" : nil }
        XCTAssertEqual(Array(i.days.keys), [d], "مفاتيح الساعات ليست أيامًا")
        XCTAssertEqual(i[d].total, 35 * min, "ولا تزيد المجموع")
        let spans = [StudySpan(id: "1", day: d, from: 9 * 3600 + 1800, to: 11 * 3600 + 600, subject: "Bio", ms: 100 * min)]
        let h = i[d].byHour(spans)
        XCTAssertEqual(h.count, 24)
        XCTAssertEqual(h[9].shares.map { $0.subject }, ["Bio", "Math"])
        XCTAssertEqual(h[9].shares[1].docs, ["a": 12 * min])
        XCTAssertEqual([8, 9, 10, 11, 12].map { h[$0].ms / min }, [0, 42, 60, 10, 0])
        XCTAssertEqual(StudyShape.hours(h), 6...13)
        XCTAssertNil(StudyShape.hours(StudyInfo().byHour([])))
        func only(_ a: Int, _ b: Int) -> ClosedRange<Int>? {
            StudyShape.hours((0..<24).map { StudyHour(hour: $0, shares: $0 == a || $0 == b ? [StudyShare(subject: "", focus: min)] : []) })
        }
        XCTAssertEqual(only(0, 0), 0...7)
        XCTAssertEqual(only(23, 23), 16...23)
        XCTAssertEqual(only(5, 20), 5...20)
    }

    func testGoalLeftAndTopicRows() {
        // 37 دقيقة معروضة من ساعة: يبقى 23 ولو زادت ثوانٍ
        XCTAssertEqual(StudyShape.left(37 * min + 40_000, of: 60 * min), 23 * min)
        XCTAssertEqual(StudyShape.left(0, of: 60 * min), 60 * min)
        XCTAssertEqual(StudyShape.left(20_000, of: 60 * min), 59 * min, "أقل من دقيقة تُعرض دقيقة")
        XCTAssertEqual(StudyShape.left(61 * min, of: 60 * min), 0)
        XCTAssertEqual([1, 6, 7, 8].map { StudyShape.listed($0) }, [1, 6, 5, 5])
    }

    private let opt = PomoClock.Options(study: 25, rest: 5, long: false, auto: true)

    func testSessionsThatEndedWhileClosedAreCounted() {
        // أُغلق في الدقيقة 10 من جلسة 25، وفُتح بعد 70 دقيقة من بدايتها
        let t0: Int64 = 1_000_000_000
        var c = PomoClock(phase: 1, endsAt: t0 + 25 * min, session: 1, rest: 5, tick: t0 + 10 * min)
        let r = c.run(to: t0 + 70 * min, opt)
        XCTAssertEqual(r.done, [t0 + 25 * min, t0 + 55 * min])
        XCTAssertEqual(r.studied.map { $0.1 - $0.0 }, [15 * min, 25 * min])
        XCTAssertEqual(c.phase, 1)
        XCTAssertEqual(c.session, 3)
        XCTAssertEqual(c.tick, t0 + 60 * min, "الجلسة الجارية تُحسب من بدايتها")
        XCTAssertEqual(c.left, 15 * min)
    }

    func testWithoutAutoStartItWaits() {
        var o = opt
        o.auto = false
        var c = PomoClock(phase: 1, endsAt: 100 * min, session: 1, rest: 5, tick: 90 * min)
        let r = c.run(to: 500 * min, o)
        XCTAssertEqual(r.done.count, 1)
        XCTAssertEqual(r.studied.map { $0.1 - $0.0 }, [10 * min])
        XCTAssertTrue(c.paused)
        XCTAssertEqual(c.left, 5 * min)
        // في الخلفية: المرحلة التي انتهت تبقى لتنبّه
        var b = PomoClock(phase: 1, endsAt: 100 * min, session: 1, rest: 5, tick: 90 * min)
        XCTAssertTrue(b.run(to: 500 * min, o, keepLast: true).done.isEmpty)
        XCTAssertEqual(b.phase, 1)
    }

    func testBackgroundKeepsTheLastPhaseForItsAlert() {
        var c = PomoClock(phase: 1, endsAt: 25 * min, session: 1, rest: 5, tick: 25 * min)
        let r = c.run(to: 57 * min, opt, keepLast: true)
        XCTAssertEqual(r.done, [25 * min])
        XCTAssertEqual(c.phase, 1)
        XCTAssertEqual(c.endsAt, 55 * min)
        XCTAssertEqual(c.tick, 30 * min)
        XCTAssertTrue(r.studied.isEmpty)
    }

    func testLongBreak() {
        var o = opt
        o.long = true
        var c = PomoClock(phase: 1, endsAt: 0, session: 4, rest: 5, tick: 0)
        _ = c.run(to: 10 * min, o)
        XCTAssertEqual(c.rest, 15)
        XCTAssertEqual(c.left, 5 * min)
    }
}
