import Foundation

// حساب وقت الدراسة كله هنا بلا واجهة، كي يُختبر وحده: فترات المؤقت وتعديلها، وما يُعرض في صفحة الإحصاءات،
// ومراحل المؤقت التي انتهت والتطبيق مغلق أو في الخلفية.

/// يوم أو شهر في التقويم الميلادي.
struct StudyMonth: Hashable, Comparable {
    var year: Int
    var month: Int

    /// رقم متسلسل: شهران متتاليان بينهما 1.
    var index: Int { year * 12 + month - 1 }
    init(year: Int, month: Int) { self.year = year; self.month = month }
    init(index: Int) { year = index / 12; month = index % 12 + 1 }
    static func < (a: StudyMonth, b: StudyMonth) -> Bool { a.index < b.index }

    func moved(_ n: Int) -> StudyMonth { StudyMonth(index: index + n) }
    func key(_ day: Int) -> String { StudyDay.key(year, month, day) }

    var days: Int {
        switch month {
        case 2: return year % 4 == 0 && (year % 100 != 0 || year % 400 == 0) ? 29 : 28
        case 4, 6, 9, 11: return 30
        default: return 31
        }
    }

    /// يوم الأسبوع لأول الشهر: 1 الأحد … 7 السبت.
    var firstWeekday: Int { StudyDay.weekday(year, month, 1) }
    /// مكان أول الشهر في صف الأسبوع (0…6).
    func lead(firstWeekday f: Int) -> Int { (firstWeekday - f + 7) % 7 }
}

enum StudyDay {
    static func calendar(_ zone: TimeZone = .current) -> Calendar {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = zone
        return c
    }

    /// «2026-12-05»، كمفاتيح الإحصاءات.
    static func key(_ y: Int, _ m: Int, _ d: Int) -> String {
        "\(y)-" + (m < 10 ? "0\(m)" : "\(m)") + "-" + (d < 10 ? "0\(d)" : "\(d)")
    }

    static func key(_ date: Date, _ cal: Calendar = calendar()) -> String {
        let c = cal.dateComponents([.year, .month, .day], from: date)
        return key(c.year ?? 1970, c.month ?? 1, c.day ?? 1)
    }

    static func parts(_ key: String) -> (year: Int, month: Int, day: Int)? {
        let p = key.split(separator: "-")
        guard p.count == 3, let y = Int(p[0]), let m = Int(p[1]), let d = Int(p[2]), (1...12).contains(m), (1...31).contains(d) else { return nil }
        return (y, m, d)
    }

    static func month(_ key: String) -> StudyMonth? { parts(key).map { StudyMonth(year: $0.year, month: $0.month) } }

    static func weekday(_ y: Int, _ m: Int, _ d: Int) -> Int {
        let t = [0, 3, 2, 5, 0, 3, 5, 1, 4, 6, 2, 4]
        let yy = m < 3 ? y - 1 : y
        return (yy + yy / 4 - yy / 100 + yy / 400 + t[m - 1] + d) % 7 + 1
    }

    static func before(_ key: String) -> String {
        guard let p = parts(key) else { return key }
        if p.day > 1 { return self.key(p.year, p.month, p.day - 1) }
        let m = StudyMonth(year: p.year, month: p.month).moved(-1)
        return m.key(m.days)
    }

    /// آخر n أيام تنتهي بهذا اليوم، من الأقدم.
    static func last(_ n: Int, to key: String) -> [String] {
        var out = [key]
        while out.count < n { out.append(before(out[out.count - 1])) }
        return out.reversed()
    }

    /// أيام أسبوع هذا اليوم حتى اليوم نفسه.
    static func week(to key: String, firstWeekday f: Int) -> [String] {
        guard let p = parts(key) else { return [] }
        return last((weekday(p.year, p.month, p.day) - f + 7) % 7 + 1, to: key)
    }
}

// ---------------------------------------------------------------- فترات المؤقت

/// فترة متصلة عمل فيها المؤقت. from وto بالثواني من بداية اليوم كما تعرضها الساعة.
struct StudySpan: Codable, Equatable, Identifiable {
    var id: String
    var day: String
    var from: Int
    var to: Int
    var subject: String
    /// المدة التي حُسبت في الإحصاءات.
    var ms: Int64
    /// اللحظة التي تنتهي عندها ما دام المؤقت يزيدها؛ nil بعد تعديلها.
    var edge: Int64? = nil

    var fromMin: Int { from / 60 }
    var toMin: Int { to / 60 }

    /// ما يقع من الفترة في هذه الساعة.
    func within(_ hour: Int) -> Int64 {
        let a = max(from, hour * 3600), b = min(to, (hour + 1) * 3600)
        return Int64(max(0, b - a)) * 1000
    }
}

/// سجل الفترات. كل تغيير فيه يغيّر الإحصاءات معه (مجموع اليوم ومجموع الموضوع) بالمقدار نفسه.
struct StudyLog: Equatable {
    private(set) var spans: [StudySpan]
    init(_ spans: [StudySpan] = []) { self.spans = spans }

    static let day = 86_400
    /// أقصر فترة تُعرض وحدها.
    static let shown: Int64 = 60_000

    static func focusKey(_ day: String, _ subject: String) -> String { "focus|\(day)|\(subject)" }

    /// وقت القراءة في ساعة من اليوم، لأعمدة صفحة اليوم.
    static func hourKey(_ day: String, _ hour: Int, _ doc: String) -> String { "hour|\(day)|\(hour)|\(doc)" }

    /// يضيف قراءة مستند من a إلى b إلى out بمفاتيح الإحصاءات: اليوم، والمستند، وساعته.
    /// counted: آخر لحظة سجّلها المؤقت. ما قبلها محسوب للتركيز فلا يُحسب مرة ثانية،
    /// ويُسجَّل أن الملف فُتح في هذا اليوم بلا وقت.
    static func read(_ a: Int64, _ b: Int64, counted: Int64, doc: String, _ out: inout [String: Int64], cal: Calendar = StudyDay.calendar()) {
        // counted بعد b: أُرجعت ساعة الجهاز
        let from = counted > b ? a : max(a, counted)
        let end = Date(timeIntervalSince1970: Double(b) / 1000)
        let day = StudyDay.key(end, cal)
        guard from < b else {
            out["\(day)|\(doc)", default: 0] += 0
            return
        }
        for k in [day, "\(day)|\(doc)", hourKey(day, cal.component(.hour, from: end), doc)] { out[k, default: 0] += b - from }
    }

    /// يقسم المدة عند منتصف الليل.
    static func pieces(_ a: Int64, _ b: Int64, _ cal: Calendar = StudyDay.calendar()) -> [(day: String, from: Int, to: Int, start: Int64, end: Int64)] {
        var out: [(day: String, from: Int, to: Int, start: Int64, end: Int64)] = []
        var t = a
        while t < b && out.count < 1000 {
            let d = Date(timeIntervalSince1970: Double(t) / 1000)
            let c = cal.dateComponents([.hour, .minute, .second], from: d)
            let from = (c.hour ?? 0) * 3600 + (c.minute ?? 0) * 60 + (c.second ?? 0)
            let next = cal.date(byAdding: .day, value: 1, to: cal.startOfDay(for: d)).map { Int64($0.timeIntervalSince1970 * 1000) } ?? b
            let end = next > t ? min(b, next) : b
            var to = day
            if end < next {
                let e = cal.dateComponents([.hour, .minute, .second], from: Date(timeIntervalSince1970: Double(end) / 1000))
                to = (e.hour ?? 0) * 3600 + (e.minute ?? 0) * 60 + (e.second ?? 0)
            }
            out.append((StudyDay.key(d, cal), from, to, t, end))
            t = end
        }
        return out
    }

    private static func add(_ ms: Int64, _ day: String, _ subject: String, _ stats: inout [String: Int64]) {
        guard ms != 0 else { return }
        for k in [day, focusKey(day, subject)] {
            let v = (stats[k] ?? 0) + ms
            stats[k] = v > 0 ? v : nil
        }
    }

    /// وقت تركيز من a إلى b: يزيد الفترة التي تنتهي عند a، أو يبدأ فترة جديدة.
    mutating func record(_ a: Int64, _ b: Int64, _ subject: String, _ stats: inout [String: Int64], cal: Calendar = StudyDay.calendar()) {
        for p in Self.pieces(a, b, cal) {
            let ms = p.end - p.start
            Self.add(ms, p.day, subject, &stats)
            if let i = spans.lastIndex(where: { $0.edge != nil && $0.day == p.day && $0.subject == subject && abs($0.edge! - p.start) <= 1500 }) {
                spans[i].to = p.to
                spans[i].ms += ms
                spans[i].edge = p.end
            } else {
                spans.append(StudySpan(id: UUID().uuidString, day: p.day, from: p.from, to: p.to, subject: subject, ms: ms, edge: p.end))
            }
        }
    }

    /// يغيّر فترة (بالدقائق من بداية اليوم). الطرف الذي لم تتغير دقيقته يبقى بثوانيه.
    mutating func edit(_ id: String, from: Int, to: Int, subject: String, _ stats: inout [String: Int64]) {
        guard let i = spans.firstIndex(where: { $0.id == id }), from >= 0, to <= 1440 else { return }
        var s = spans[i]
        let moved = from != s.fromMin || to != s.toMin
        if from != s.fromMin { s.from = from * 60 }
        if to != s.toMin { s.to = to * 60 }
        guard s.to > s.from else { return }
        if moved { s.ms = Int64(s.to - s.from) * 1000 }
        s.subject = subject
        s.edge = nil
        Self.add(-spans[i].ms, s.day, spans[i].subject, &stats)
        Self.add(s.ms, s.day, subject, &stats)
        spans[i] = s
    }

    mutating func insert(day: String, from: Int, to: Int, subject: String, _ stats: inout [String: Int64]) {
        guard from >= 0, to <= 1440, to > from else { return }
        let ms = Int64(to - from) * 60_000
        spans.append(StudySpan(id: UUID().uuidString, day: day, from: from * 60, to: to * 60, subject: subject, ms: ms))
        Self.add(ms, day, subject, &stats)
    }

    mutating func remove(_ id: String, _ stats: inout [String: Int64]) {
        guard let i = spans.firstIndex(where: { $0.id == id }) else { return }
        Self.add(-spans[i].ms, spans[i].day, spans[i].subject, &stats)
        spans.remove(at: i)
    }

    /// فترات اليوم كلها، بترتيب وقتها.
    func list(_ day: String) -> [StudySpan] {
        spans.filter { $0.day == day }.sorted { ($0.from, $0.to) < ($1.from, $1.to) }
    }

    /// فترات موضوع في يوم، بترتيب وقتها (ما هو أقصر من دقيقة يبقى في rest).
    func list(_ day: String, _ subject: String) -> [StudySpan] {
        spans.filter { $0.day == day && $0.subject == subject && $0.ms >= Self.shown }.sorted { ($0.from, $0.to) < ($1.from, $1.to) }
    }

    /// وقت المؤقت المسجّل بلا بداية ونهاية (الأيام القديمة).
    func rest(_ day: String, _ subject: String, _ stats: [String: Int64]) -> Int64 {
        max(0, (stats[Self.focusKey(day, subject)] ?? 0) - list(day, subject).reduce(0) { $0 + $1.ms })
    }

    /// يغيّر ذلك المجموع أو ينقله إلى موضوع آخر (0 = يُحذف).
    mutating func setRest(_ day: String, _ subject: String, to ms: Int64, subject new: String, _ stats: inout [String: Int64]) {
        let old = rest(day, subject, stats)
        spans.removeAll { $0.day == day && $0.subject == subject && $0.ms < Self.shown }
        Self.add(-old, day, subject, &stats)
        Self.add(max(0, ms), day, new, &stats)
    }

    /// إعادة تسمية موضوع (أو دمجه في آخر): فتراته ومجموعه في كل الأيام.
    mutating func rename(_ old: String, _ new: String, _ stats: inout [String: Int64]) {
        guard old != new else { return }
        for i in spans.indices where spans[i].subject == old { spans[i].subject = new }
        for (k, v) in stats where k.hasPrefix("focus|") {
            let p = k.split(separator: "|", maxSplits: 2, omittingEmptySubsequences: false)
            guard p.count == 3, p[2] == old else { continue }
            stats[k] = nil
            stats[Self.focusKey(String(p[1]), new), default: 0] += v
        }
    }

    /// الفترات الأقدم من هذا اليوم تُحذف (يبقى مجموعها).
    mutating func prune(before day: String) { spans.removeAll { $0.day < day } }
}

// ---------------------------------------------------------------- ما يُعرض

/// وقت موضوع في يوم أو أيام. subject "" = بلا موضوع.
struct StudyShare: Equatable, Identifiable {
    var subject: String
    /// وقت القراءة لكل مستند.
    var docs: [String: Int64] = [:]
    /// وقت المؤقت.
    var focus: Int64 = 0
    /// وقت في مجموع اليوم لا يُعرف لأي ملف (ملفات حُذفت).
    var lost: Int64 = 0

    var id: String { subject }
    var ms: Int64 { focus + lost + docs.values.reduce(0, +) }
    /// الملفات من الأكثر وقتًا.
    var files: [(id: String, ms: Int64)] {
        let list: [(id: String, ms: Int64)] = docs.compactMap { (k: String, v: Int64) in v > 0 ? (id: k, ms: v) : nil }
        return list.sorted { a, b in a.ms == b.ms ? a.id < b.id : a.ms > b.ms }
    }
}

struct StudyInfo: Equatable {
    var total: Int64 = 0
    var focus: Int64 = 0
    var sessions = 0
    var files: Set<String> = []
    /// من الأكثر وقتًا.
    var shares: [StudyShare] = []
    /// القراءة في كل ساعة حسب الموضوع (من يوم بدأ حفظها).
    var hours: [Int: [String: StudyShare]] = [:]
    var reading: Int64 { max(0, total - focus) }

    /// ساعات اليوم الأربع والعشرون: القراءة مع فترات المؤقت، وفي كل ساعة المواضيع من الأكثر وقتًا.
    func byHour(_ spans: [StudySpan]) -> [StudyHour] {
        (0..<24).map { h in
            var parts: [String: StudyShare] = hours[h] ?? [:]
            for s in spans {
                let ms = s.within(h)
                if ms > 0 { parts[s.subject, default: StudyShare(subject: s.subject)].focus += ms }
            }
            return StudyHour(hour: h, shares: StudyIndex.sorted(parts.values))
        }
    }
}

/// ما دُرس في ساعة واحدة من اليوم.
struct StudyHour: Equatable, Identifiable {
    var hour: Int
    var shares: [StudyShare]
    var id: Int { hour }
    var ms: Int64 { shares.reduce(0) { $0 + $1.ms } }
}

/// تقرير أيام: اليوم المدروس ما فيه دقيقة أو أكثر.
struct StudyReport: Equatable {
    var info = StudyInfo()
    var studied = 0
    var goalDays = 0
    var average: Int64 { studied > 0 ? info.total / Int64(studied) : 0 }
}

/// الإحصاءات مرتبة حسب اليوم (تُبنى مرة عند تغيّرها، لا في كل رسم).
struct StudyIndex {
    private(set) var days: [String: StudyInfo] = [:]

    init() {}

    /// topic: موضوع المستند، nil = لم يعد في المكتبة. only: هذه الأيام فقط.
    init(_ stats: [String: Int64], only: Set<String>? = nil, topic: (String) -> String?) {
        var parts: [String: [String: StudyShare]] = [:]
        // وقت الملف 0: فُتح أثناء المؤقت فقط
        for (k, v) in stats where v >= 0 {
            guard let bar = k.firstIndex(of: "|") else {
                if only?.contains(k) ?? true { days[k, default: StudyInfo()].total = v }
                continue
            }
            let head = k[..<bar], tail = k[k.index(after: bar)...]
            if head == "pomo" {
                let d = String(tail)
                if only?.contains(d) ?? true { days[d, default: StudyInfo()].sessions = Int(v) }
            } else if head == "focus" {
                guard let b = tail.firstIndex(of: "|") else { continue }
                let d = String(tail[..<b]), s = String(tail[tail.index(after: b)...])
                guard only?.contains(d) ?? true else { continue }
                days[d, default: StudyInfo()].focus += v
                parts[d, default: [:]][s, default: StudyShare(subject: s)].focus += v
            } else if head == "hour" {
                let p = tail.split(separator: "|", maxSplits: 2, omittingEmptySubsequences: false)
                guard p.count == 3, let h = Int(p[1]), (0..<24).contains(h) else { continue }
                let d = String(p[0]), id = String(p[2])
                guard only?.contains(d) ?? true, let s = topic(id) else { continue }
                days[d, default: StudyInfo()].hours[h, default: [:]][s, default: StudyShare(subject: s)].docs[id, default: 0] += v
            } else {
                let d = String(head), id = String(tail)
                guard only?.contains(d) ?? true else { continue }
                days[d, default: StudyInfo()].files.insert(id)
                guard let s = topic(id) else { continue }
                parts[d, default: [:]][s, default: StudyShare(subject: s)].docs[id, default: 0] += v
            }
        }
        for (d, info) in days {
            var p = parts[d] ?? [:]
            let known = p.values.reduce(0) { $0 + $1.ms }
            // ما بقي من مجموع اليوم: ملفات حُذفت أو قديمة بلا تفاصيل
            if info.total - known >= 1000 { p["", default: StudyShare(subject: "")].lost += info.total - known }
            days[d]!.total = max(info.total, known)
            days[d]!.shares = Self.sorted(p.values)
        }
    }

    static func sorted<S: Sequence>(_ s: S) -> [StudyShare] where S.Element == StudyShare {
        let list: [StudyShare] = s.filter { $0.ms > 0 }
        return list.sorted { (a: StudyShare, b: StudyShare) -> Bool in
            let x = a.ms, y = b.ms
            return x == y ? a.subject < b.subject : x > y
        }
    }

    subscript(_ day: String) -> StudyInfo { days[day] ?? StudyInfo() }

    /// أيام متتالية فيها دقيقة أو أكثر، حتى اليوم (أو أمس إن لم يُدرس اليوم بعد).
    func streak(to today: String) -> Int {
        var d = self[today].total >= 60_000 ? today : StudyDay.before(today)
        var n = 0
        while self[d].total >= 60_000 {
            n += 1
            d = StudyDay.before(d)
        }
        return n
    }

    func report<S: Sequence>(_ keys: S, goal: Int64) -> StudyReport where S.Element == String {
        var r = StudyReport(), all: [String: StudyShare] = [:]
        for k in keys {
            guard let d = days[k] else { continue }
            r.info.total += d.total
            r.info.focus += d.focus
            r.info.sessions += d.sessions
            r.info.files.formUnion(d.files)
            if d.total >= 60_000 { r.studied += 1 }
            if d.total >= goal { r.goalDays += 1 }
            for s in d.shares {
                var t = all[s.subject] ?? StudyShare(subject: s.subject)
                t.focus += s.focus
                t.lost += s.lost
                t.docs.merge(s.docs, uniquingKeysWith: +)
                all[s.subject] = t
            }
        }
        r.info.shares = Self.sorted(all.values)
        return r
    }

    func report(month m: StudyMonth, goal: Int64) -> StudyReport { report((1...m.days).map { m.key($0) }, goal: goal) }
}

enum StudyShape {
    /// نسب مئوية مجموعها 100.
    static func percents(_ v: [Int64]) -> [Int] {
        let t = v.reduce(0, +)
        guard t > 0 else { return v.map { _ in 0 } }
        var p = v.map { Int($0 * 100 / t) }
        let rest: [Int64] = v.map { $0 * 100 % t }
        let order = v.indices.sorted { (a: Int, b: Int) -> Bool in rest[a] == rest[b] ? a < b : rest[a] > rest[b] }
        for i in order.prefix(100 - p.reduce(0, +)) { p[i] += 1 }
        return p
    }

    /// أجزاء الحلقة (بداية ونهاية من 0 إلى 1) للأقواس قبل أطرافها المستديرة.
    /// cap: نصف سمك الحلقة، وgap: الفراغ بين طرفين، كلاهما نسبة من محيطها.
    static func ring(_ v: [Int64], cap: Double, gap: Double) -> [(from: Double, to: Double)] {
        let t = Double(v.reduce(0, +))
        guard t > 0 else { return [] }
        if v.count == 1 { return [(0, 1)] }
        // أصغر جزء دائرة بسمك الحلقة؛ وما يزيده يؤخذ من الأجزاء الكبيرة بنسبتها
        let least = min(2 * cap + gap, 1 / Double(v.count))
        var w = v.map { Double($0) / t }
        for _ in v.indices {
            let small = w.indices.filter { w[$0] <= least }, big = w.indices.filter { w[$0] > least }
            let left = 1 - Double(small.count) * least, sum = big.reduce(0) { $0 + w[$1] }
            for i in small { w[i] = least }
            guard !big.isEmpty, sum > 0, abs(sum - left) > 1e-9 else { break }
            for i in big { w[i] *= left / sum }
        }
        var at = 0.0
        return w.map { x in
            let pad = min(cap + gap / 2, x / 2)
            defer { at += x }
            return (at + pad, max(at + pad + 0.0005, at + x - pad))
        }
    }

    /// ارتفاع قطع اليوم داخل مساحة بارتفاع height: المجموع نسبةً إلى الهدف، وبين القطع فراغ.
    static func stack(_ v: [Int64], full: Int64, height: Double, gap: Double, least: Double) -> [Double] {
        let t = v.reduce(0, +)
        guard t > 0, height > 0 else { return [] }
        let n = Double(v.count)
        let all = max(height * min(1, Double(t) / Double(max(1, full))), min(height, least * n + gap * (n - 1)))
        let room = all - gap * (n - 1)
        guard room > least * n else { return v.map { _ in max(0.5, room / n) } }
        // لكل قطعة أقل ارتفاع، والباقي بنسبة الوقت
        let free = room - least * n
        return v.map { least + free * Double($0) / Double(t) }
    }

    /// الساعات التي تُرسم: ما دُرس فيه دقيقة أو أكثر وما بينها، وثمانٍ على الأقل.
    static func hours(_ v: [StudyHour]) -> ClosedRange<Int>? {
        let used = v.filter { $0.ms >= 60_000 }.map { $0.hour }
        guard var a = used.min(), var b = used.max() else { return nil }
        while b - a < 7 {
            if a > 0 { a -= 1 }
            if b - a < 7 && b < 23 { b += 1 }
        }
        return a...b
    }

    /// المواضيع بجانب الحلقة: حتى ستة كلها، وأكثر من ذلك أكبر خمسة والباقي في سطر واحد.
    static func listed(_ n: Int) -> Int { n > 6 ? 5 : n }

    /// الباقي من الهدف بالدقائق كي يكمل الوقت المكتوب فوقه.
    static func left(_ ms: Int64, of goal: Int64) -> Int64 { max(0, goal - (ms > 0 ? max(1, ms / 60_000) : 0) * 60_000) }

    /// شهور متتالية.
    static func contiguous(_ s: [Int]) -> Bool { zip(s, s.dropFirst()).allSatisfy { $0 + 1 == $1 } }
}

// ---------------------------------------------------------------- مراحل المؤقت

/// المراحل التي انتهت ولم يكن التطبيق يعمل: وقت كل جلسة دراسة وعددها يُحسبان كما لو كان مفتوحًا.
struct PomoClock: Equatable {
    /// 1 دراسة، 2 راحة.
    var phase: Int
    var endsAt: Int64
    var session: Int
    var rest: Int
    /// حُسب وقت التركيز حتى هذه اللحظة.
    var tick: Int64
    var paused = false
    var left: Int64 = 0

    struct Options { var study: Int; var rest: Int; var long: Bool; var auto: Bool }

    static func breakFor(session: Int, long: Bool, rest: Int) -> Int { long && session > 0 && session % 4 == 0 ? 15 : rest }

    private func next(_ o: Options) -> Int64 {
        Int64(phase == 1 ? Self.breakFor(session: session, long: o.long, rest: o.rest) : o.study) * 60_000
    }

    /// يتقدم حتى now. keepLast: آخر مرحلة انتهت تبقى لمن ينبّه عنها.
    /// studied: أوقات الدراسة، done: نهايات الجلسات الكاملة.
    mutating func run(to now: Int64, _ o: Options, keepLast: Bool = false) -> (studied: [(Int64, Int64)], done: [Int64]) {
        var studied: [(Int64, Int64)] = [], done: [Int64] = []
        var n = 0
        while !paused, endsAt <= now, n < 500 {
            if keepLast && (!o.auto || endsAt + next(o) > now) { break }
            n += 1
            let end = endsAt
            if phase == 1 {
                if end > tick { studied.append((tick, end)) }
                done.append(end)
                rest = Self.breakFor(session: session, long: o.long, rest: o.rest)
                phase = 2
                endsAt = end + Int64(rest) * 60_000
            } else {
                phase = 1
                session += 1
                endsAt = end + Int64(o.study) * 60_000
            }
            tick = end
            if !o.auto {
                paused = true
                left = endsAt - end
            }
        }
        if !paused { left = max(0, endsAt - now) }
        return (studied, done)
    }
}
