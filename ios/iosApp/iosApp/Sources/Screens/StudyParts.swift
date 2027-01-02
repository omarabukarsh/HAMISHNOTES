import SwiftUI

// قطع صفحة إحصاءات الدراسة: ألوان المواضيع وأسماؤها، الحلقة، خانة اليوم، بطاقة القائمة الجانبية، ومحرر الفترات.

/// الإحصاءات مرتبة، تُحسب مرة عند تغيّر الوقت أو المكتبة.
enum StudyCache {
    private static var stats: [String: Int64] = [:]
    private static var library: [DocEntry] = []
    private static var index = StudyIndex()

    static func get(_ app: AppController) -> StudyIndex {
        if app.stats == stats && app.library == library { return index }
        stats = app.stats
        library = app.library
        let topic = Dictionary(library.map { ($0.id, subjectOf($0.folder)) }, uniquingKeysWith: { a, _ in a })
        index = StudyIndex(stats) { topic[$0] }
        return index
    }
}

/// اسم الموضوع ولونه كما هو في المكتبة؛ وبلا موضوع (أو موضوع حُذف) رمادي.
enum StudyTopic {
    static func name(_ s: String) -> String { s.isEmpty ? L("بدون موضوع", "No topic") : s }
    static func known(_ app: AppController, _ s: String) -> Bool { !s.isEmpty && app.folders.contains(s) }
    static func color(_ app: AppController, _ s: String) -> Color { known(app, s) ? app.folderColor(s).face : FolderColor.grayFace }
}

/// لون الموضوع وحده: لا يظهر شكل المجلد في الإحصاءات.
struct StudyDot: View {
    @EnvironmentObject var app: AppController
    let subject: String
    var size: CGFloat = 12
    var body: some View { Circle().fill(StudyTopic.color(app, subject)).frame(width: size, height: size) }
}

enum StudyText {
    /// «2h 10m».
    static func short(_ ms: Int64) -> String {
        if ms <= 0 { return "" }
        let m = max(1, ms / 60_000)
        let h = m / 60, mm = m % 60
        if h == 0 { return L("\(mm)د", "\(mm)m") }
        if mm == 0 { return L("\(h)س", "\(h)h") }
        return L("\(h)س \(mm)د", "\(h)h \(mm)m")
    }

    /// مجموع الشهر في بطاقته: بالساعات، وأقل من ساعة بالدقائق.
    static func hours(_ ms: Int64) -> String { ms >= 3_600_000 ? short(ms / 3_600_000 * 3_600_000) : short(ms) }

    static func date(_ key: String, _ format: String) -> String {
        guard let p = StudyDay.parts(key), let d = StudyDay.calendar().date(from: DateComponents(year: p.year, month: p.month, day: p.day, hour: 12)) else { return "" }
        let f = DateFormatter()
        f.locale = I18n.locale
        f.calendar = Calendar(identifier: .gregorian)
        f.dateFormat = format
        return WidgetBridge.latinDigits(f.string(from: d))
    }

    static func month(_ m: StudyMonth, _ format: String) -> String { date(m.key(1), format) }

    /// الساعة بصيغة الجهاز: «9:10» أو «9:10 AM».
    static func clock(_ minute: Int) -> String {
        if ExamClock.hour12 { return ExamClock.timeText(minute % 1440, hour12: true) }
        let m = minute % 60
        return "\(minute / 60):" + (m < 10 ? "0\(m)" : "\(m)")
    }

    /// الساعة وحدها تحت الأعمدة: «9 AM» أو «9:00».
    static func hour(_ h: Int) -> String {
        guard ExamClock.hour12 else { return "\(h):00" }
        let f = DateFormatter()
        f.locale = I18n.locale
        return "\((h + 11) % 12 + 1) " + (h < 12 ? f.amSymbol : f.pmSymbol)
    }

    static func days(_ n: Int) -> String { L(n == 0 ? "0 يوم" : ExamClock.arDays(n), "\(n) {1|day|days}") }

    /// أسماء أيام الأسبوع من أوله.
    static func weekdays(narrow: Bool) -> [String] {
        var c = Calendar(identifier: .gregorian)
        c.locale = I18n.locale
        let all = narrow ? c.veryShortStandaloneWeekdaySymbols : c.shortStandaloneWeekdaySymbols
        let f = Calendar.current.firstWeekday - 1
        return (0..<7).map { all[(f + $0) % 7] }
    }
}

// ---------------------------------------------------------------- الحلقة

/// حلقة بأطراف مستديرة وبينها فراغ، والمجموع في وسطها.
struct StudyRing: View {
    @Environment(\.colorScheme) private var themeTick // يعيد الرسم عند تغيير الثيم
    let values: [Int64]
    let colors: [Color]
    let total: Int64
    let size: CGFloat

    var body: some View {
        let line: CGFloat = size * 0.115
        let around: Double = Double.pi * Double(size - line)
        let parts = StudyShape.ring(values, cap: Double(line) / 2 / around, gap: Double(size) * 0.045 / around)
        ZStack {
            if parts.isEmpty { Circle().stroke(Lib.line, lineWidth: line).padding(line / 2) }
            ForEach(Array(parts.indices), id: \.self) { i in
                Circle().trim(from: CGFloat(parts[i].from), to: CGFloat(parts[i].to))
                    .stroke(colors[i], style: StrokeStyle(lineWidth: line, lineCap: parts.count == 1 ? .butt : .round))
                    .padding(line / 2)
                    .rotationEffect(.degrees(-90))
            }
            center.frame(width: size * 0.7)
        }
        .frame(width: size, height: size)
    }

    private var center: some View {
        let m = total / 60_000, h = m / 60, mm = m % 60
        return VStack(spacing: 2) {
            Text(h > 0 ? L("\(h) س", "\(h) h") : formatReading(total)).font(Fonts.display(size * 0.15)).foregroundColor(Lib.text)
            if h > 0 && mm > 0 { Text(L("\(mm) د", "\(mm) min")).font(Fonts.sans(max(11, size * 0.082), .bold)).foregroundColor(Lib.muted) }
        }
        .lineLimit(1).minimumScaleFactor(0.6)
    }
}

// ---------------------------------------------------------------- القطع والخانات

/// قطع منفصلة مستديرة بألوان المواضيع، الأكبر أسفل. shares من الأكبر.
struct StudyStack: View {
    let shares: [StudyShare]
    let colors: [Color]
    /// الوقت الذي يملأ المساحة كلها.
    let full: Int64
    let width: CGFloat
    let height: CGFloat
    var gap: CGFloat = 3
    var radius: CGFloat = 5
    var least: CGFloat = 3

    static func heights(_ shares: [StudyShare], full: Int64, height: CGFloat, gap: CGFloat, least: CGFloat) -> [CGFloat] {
        StudyShape.stack(shares.map { $0.ms }, full: full, height: Double(height), gap: Double(gap), least: Double(least)).map { CGFloat($0) }
    }

    var body: some View {
        let h = Self.heights(shares, full: full, height: height, gap: gap, least: least)
        VStack(spacing: gap) {
            ForEach(Array(h.indices.reversed()), id: \.self) { i in
                RoundedRectangle(cornerRadius: min(radius, h[i] / 2), style: .continuous).fill(colors[i]).frame(height: h[i])
            }
        }
        .frame(width: width, height: height, alignment: .bottom)
    }
}

// ---------------------------------------------------------------- أعمدة الساعات

/// خط أفقي متقطع.
private struct DashLine: Shape {
    func path(in r: CGRect) -> Path {
        var p = Path()
        p.move(to: CGPoint(x: 0, y: r.midY))
        p.addLine(to: CGPoint(x: r.maxX, y: r.midY))
        return p
    }
}

/// عمود لكل ساعة بألوان مواضيعها، وارتفاعه الكامل 60 دقيقة. الضغط على عمود يختار ساعته.
struct StudyHours: View {
    @EnvironmentObject var app: AppController
    @Environment(\.colorScheme) private var themeTick // يعيد الرسم عند تغيير الثيم
    let hours: [StudyHour]
    let range: ClosedRange<Int>
    let picked: Int?
    let width: CGFloat
    let pick: (Int) -> Void

    private static let top: CGFloat = 18, full: CGFloat = 92
    private var scaleText: CGFloat { max(1, Fonts.scale) }

    var body: some View {
        // مكان مقياس الدقائق بعد آخر عمود
        let cell: CGFloat = max(8, (width - 32 * scaleText) / CGFloat(range.count))
        let step: Int = min(12, max(1, Int((46 * scaleText / cell).rounded(.up))))
        VStack(alignment: .leading, spacing: 4) {
            Text(L("الدراسة بالساعات", "Study by hour")).font(Fonts.sans(14, .bold)).foregroundColor(Lib.text).lineLimit(1)
            ZStack(alignment: .topLeading) {
                scale
                HStack(alignment: .top, spacing: 0) {
                    ForEach(Array(range), id: \.self) { h in column(hours[h], cell: cell, named: named(h, step)) }
                }
            }
            .frame(width: width, alignment: .topLeading)
        }
    }

    /// أسماء الساعات متباعدة حسب المكان، واسم الساعة المختارة يظهر دائمًا.
    private func named(_ h: Int, _ step: Int) -> Bool {
        if h == picked { return true }
        guard (h - range.lowerBound) % step == 0 else { return false }
        guard let p = picked else { return true }
        return abs(h - p) >= step
    }

    private var scale: some View {
        ZStack(alignment: .topLeading) {
            mark(60)
            mark(30)
            Rectangle().fill(Lib.rule).frame(width: width, height: 1).offset(y: Self.top + Self.full - 1)
        }
        .frame(width: width, height: Self.top + Self.full, alignment: .topLeading)
        .accessibilityHidden(true)
    }

    private func mark(_ m: Int) -> some View {
        let y: CGFloat = Self.top + Self.full * (1 - CGFloat(m) / 60)
        let h: CGFloat = 14 * scaleText
        return ZStack(alignment: .topLeading) {
            DashLine().stroke(Lib.rule, style: StrokeStyle(lineWidth: 1, dash: [2, 5])).frame(width: width, height: 1).offset(y: y)
            Text(L("\(m)د", "\(m)m")).font(Fonts.sans(11)).foregroundColor(Lib.muted).lineLimit(1)
                .frame(width: width, height: h, alignment: .trailing).offset(y: y - h)
        }
    }

    @ViewBuilder private func column(_ x: StudyHour, cell: CGFloat, named: Bool) -> some View {
        if x.ms >= 60_000 {
            Button { pick(x.hour) } label: { bar(x, cell: cell, named: named).contentShape(Rectangle()) }
                .buttonStyle(.plain)
                .accessibilityLabel(StudyText.hour(x.hour) + ", " + formatReading(x.ms))
                .accessibilityAddTraits(picked == x.hour ? .isSelected : [])
        } else {
            bar(x, cell: cell, named: named).accessibilityHidden(true)
        }
    }

    private func bar(_ x: StudyHour, cell: CGFloat, named: Bool) -> some View {
        let on = x.ms >= 60_000, sel = picked == x.hour
        let wide: CGFloat = max(4, min(40, cell - (cell < 30 ? 4 : 8)))
        let high: CGFloat = Self.full * min(1, CGFloat(x.ms) / 3_600_000)
        return VStack(spacing: 0) {
            ZStack(alignment: .bottom) {
                Color.clear
                if on {
                    StudyStack(shares: x.shares, colors: x.shares.map { StudyTopic.color(app, $0.subject) }, full: 3_600_000, width: wide, height: Self.full, gap: 2, radius: 6)
                        .opacity(picked == nil || sel ? 1 : 0.35)
                }
                if on && sel {
                    Text(StudyText.short(x.ms)).font(Fonts.sans(12, .bold)).foregroundColor(Lib.text).lineLimit(1).fixedSize().frame(width: cell)
                        .padding(.bottom, high + 2)
                }
            }
            .frame(width: cell, height: Self.top + Self.full, alignment: .bottom)
            ZStack {
                if named {
                    Text(StudyText.hour(x.hour)).font(Fonts.sans(12, sel ? .bold : .regular)).foregroundColor(sel ? Lib.text : Lib.muted).lineLimit(1).fixedSize()
                }
            }
            .frame(width: cell, height: 24 * scaleText)
        }
    }
}

/// علامة المختار.
struct StudyCheck: View {
    @Environment(\.colorScheme) private var themeTick // يعيد الرسم عند تغيير الثيم
    var size: CGFloat = 18
    var body: some View {
        Circle().fill(Lib.accent).frame(width: size, height: size).overlay { PhIcon("ph_check", .white, size * 0.62) }
    }
}

/// خانة يوم أو شهر: اسمها ووقتها في شريط أعلاها، وتحته القطع.
struct StudyCell: View {
    @Environment(\.colorScheme) private var themeTick // يعيد الرسم عند تغيير الثيم
    let title: String
    let time: String
    let shares: [StudyShare]
    let colors: [Color]
    let full: Int64
    let size: CGSize
    /// الوقت لا يتسع: الاسم وحده في الوسط.
    var tight = false
    var reached = false
    var today = false
    var future = false
    var selected = false
    var faded = false
    /// القطع ارتفعت (حركة الفتح)، وتأخر هذه الخانة فيها.
    var risen = true
    var delay: Double? = nil

    static func head(_ tight: Bool) -> CGFloat { (tight ? 25 : 29) * max(1, Fonts.scale) }
    static func pad(_ tight: Bool) -> CGFloat { tight ? 4 : 6 }
    static let titleSize: CGFloat = 14, timeSize: CGFloat = 11

    var body: some View {
        let pad = Self.pad(tight), head = Self.head(tight)
        let shape = RoundedRectangle(cornerRadius: 11, style: .continuous)
        ZStack(alignment: .top) {
            StudyStack(shares: shares, colors: colors, full: full, width: size.width - pad * 2, height: max(0, size.height - head - pad))
                .scaleEffect(x: 1, y: risen ? 1 : 0.001, anchor: .bottom)
                .animation(delay.map { .easeOut(duration: 0.35).delay($0) }, value: risen)
                .padding(.top, head)
            header.frame(width: size.width - (tight ? 8 : 14), height: head)
        }
        .frame(width: size.width, height: size.height, alignment: .top)
        .overlay(shape.strokeBorder(reached ? Lib.accent : Lib.line, lineWidth: 1))
        .overlay {
            if today || selected { RoundedRectangle(cornerRadius: 13, style: .continuous).inset(by: -2).strokeBorder(Lib.text, lineWidth: 2.5) }
        }
        .opacity(faded ? 0.38 : 1)
        .contentShape(shape)
    }

    private var header: some View {
        HStack(spacing: 2) {
            if tight && !selected { Spacer(minLength: 0) }
            Text(title).font(Fonts.sans(Self.titleSize, .bold)).foregroundColor(future ? Lib.muted.opacity(0.75) : Lib.text).lineLimit(1).fixedSize()
            Spacer(minLength: 0)
            if !tight && !time.isEmpty {
                Text(time).font(Fonts.sans(Self.timeSize, reached ? .bold : .regular)).foregroundColor(reached ? Lib.accentDeep : Lib.muted)
                    .lineLimit(1).minimumScaleFactor(0.7)
            }
            if selected { StudyCheck(size: tight ? 15 : 17) }
        }
    }
}

// ---------------------------------------------------------------- بطاقة القائمة الجانبية

/// وقت اليوم وآخر سبعة أيام بألوان مواضيعها، وتفتح صفحة الإحصاءات.
struct StudyCard: View {
    @EnvironmentObject var app: AppController
    @Environment(\.colorScheme) private var themeTick // يعيد الرسم عند تغيير الثيم

    var body: some View {
        let index = StudyCache.get(app)
        let today = StudyDay.key(Date())
        Button { app.statsOpen = true } label: {
            VStack(alignment: .leading, spacing: 10) {
                HStack {
                    Text(L("إحصاءات الدراسة", "Study stats")).font(Fonts.sans(15, .bold)).foregroundColor(Lib.text).lineLimit(1)
                    Spacer(minLength: 4)
                    PhIcon("ph_caret_down", Lib.muted, 14).rotationEffect(.degrees(-90))
                }
                HStack(alignment: .bottom, spacing: 8) {
                    VStack(alignment: .leading, spacing: 3) {
                        Text(formatReading(index[today].total)).font(Fonts.display(18)).foregroundColor(Lib.text).lineLimit(1).minimumScaleFactor(0.6)
                        Text(L("اليوم", "Today")).font(Fonts.sans(12)).foregroundColor(Lib.muted).lineLimit(1)
                    }
                    Spacer(minLength: 0)
                    week(index, today).layoutPriority(1)
                }
            }
            .padding(.horizontal, 13).padding(.vertical, 13)
            .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(Lib.card))
            .roundedBorder(Lib.line, radius: 18)
            .contentShape(Rectangle())
        }
        .buttonStyle(PressScale(scale: 0.97))
        .accessibilityElement(children: .ignore)
        .accessibilityAddTraits(.isButton)
        .accessibilityLabel(L("إحصاءات الدراسة", "Study stats") + ", " + L("اليوم \(formatReading(index[today].total))", "Today \(formatReading(index[today].total))"))
        .accessibilityIdentifier("study-card")
    }

    private func week(_ index: StudyIndex, _ today: String) -> some View {
        let goal = Int64(app.goalMinutes) * 60_000
        let names = StudyText.weekdays(narrow: true)
        let first = Calendar.current.firstWeekday
        return HStack(alignment: .bottom, spacing: 3) {
            ForEach(StudyDay.last(7, to: today), id: \.self) { d in
                let shares = index[d].shares
                let p = StudyDay.parts(d) ?? (1970, 1, 1)
                let w = (StudyDay.weekday(p.0, p.1, p.2) - first + 7) % 7
                VStack(spacing: 3) {
                    StudyStack(shares: shares, colors: shares.map { StudyTopic.color(app, $0.subject) }, full: goal, width: 9, height: 38, gap: 2, radius: 3)
                        .background(alignment: .bottom) { if shares.isEmpty { Capsule().fill(Lib.line).frame(width: 9, height: 3) } }
                    Text(names[w]).font(Fonts.sans(10, d == today ? .bold : .regular)).foregroundColor(d == today ? Lib.text : Lib.muted)
                        .lineLimit(1).fixedSize().frame(width: 11)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- محرر الفترات

/// ما يُعدَّل الآن: فترة، أو مجموع موضوع في يوم قديم بلا فترات، أو وقت جديد.
enum StudyEdit: Equatable {
    case span(StudySpan), rest(String, Int64), new
}

/// من وإلى بخطوات خمس دقائق، والموضوع، وحذف، وحفظ يكتب المدة. يُفتح تحت الفترة نفسها.
struct StudyEditor: View {
    @EnvironmentObject var app: AppController
    @Environment(\.colorScheme) private var themeTick // يعيد الرسم عند تغيير الثيم
    let day: String
    let edit: StudyEdit
    /// آخر دقيقة في اليوم (الآن، إن كان اليوم).
    let limit: Int
    /// الحقول الثلاثة في سطر.
    let wide: Bool
    let close: () -> Void
    @State private var from: Int
    @State private var to: Int
    @State private var minutes: Int
    @State private var subject: String

    init(day: String, edit: StudyEdit, limit: Int, wide: Bool, close: @escaping () -> Void) {
        self.day = day
        self.edit = edit
        self.limit = limit
        self.wide = wide
        self.close = close
        var f = 12 * 60, t = 12 * 60 + 30, m = 0, s = ""
        switch edit {
        case .span(let x): f = x.fromMin; t = x.toMin; s = x.subject
        case .rest(let x, let ms): s = x; m = Int(ms / 60_000)
        case .new:
            if limit < 1440 { t = limit / 5 * 5; f = max(0, t - 30) }
        }
        _from = State(initialValue: f)
        _to = State(initialValue: t)
        _minutes = State(initialValue: m)
        _subject = State(initialValue: s)
    }

    private var isRest: Bool { if case .rest = edit { return true }; return false }

    /// المدة التي ستُحفظ (ما لم يتغير وقته يبقى بثوانيه).
    private var ms: Int64 {
        switch edit {
        case .span(let x) where x.fromMin == from && x.toMin == to: return x.ms
        case .rest(_, let old) where Int(old / 60_000) == minutes: return old
        case .rest: return Int64(minutes) * 60_000
        default: return Int64(max(0, to - from)) * 60_000
        }
    }

    private func save() {
        let f = from, t = to, s = subject, value = ms
        app.editStudy { log, st in
            switch edit {
            case .span(let x): log.edit(x.id, from: f, to: t, subject: s, &st)
            case .rest(let old, _): log.setRest(day, old, to: value, subject: s, &st)
            case .new: log.insert(day: day, from: f, to: t, subject: s, &st)
            }
        }
        close()
    }

    private func delete() {
        app.editStudy { log, st in
            switch edit {
            case .span(let x): log.remove(x.id, &st)
            case .rest(let old, _): log.setRest(day, old, to: 0, subject: old, &st)
            case .new: break
            }
        }
        close()
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            if wide {
                HStack(alignment: .bottom, spacing: 12) { times; topic }
            } else {
                HStack(alignment: .bottom, spacing: 12) { times }
                topic
            }
            HStack {
                if edit == .new {
                    link("ph_close", L("إلغاء", "Cancel"), Lib.muted, close)
                } else {
                    link("ph_trash", L("حذف", "Delete"), Dlg.danger, delete)
                }
                Spacer()
                Button(action: save) {
                    Text(L("حفظ \(formatReading(ms))", "Save \(formatReading(ms))")).font(Fonts.sans(14, .bold)).foregroundColor(.white).lineLimit(1)
                        .padding(.horizontal, 20).frame(height: 40).background(Capsule().fill(Lib.accent))
                }
                .buttonStyle(PressScale())
                .disabled(ms <= 0)
                .opacity(ms <= 0 ? 0.4 : 1)
                .accessibilityIdentifier("study-save")
            }
        }
        .padding(16)
        .roundedBorder(Lib.line, radius: 16)
    }

    @ViewBuilder private var times: some View {
        if isRest {
            field(L("المدة", "Duration"), formatReading(ms), down: minutes > 5 ? { minutes = Self.below(minutes) } : nil,
                  up: minutes < 1435 ? { minutes = Self.above(minutes) } : nil)
        } else {
            field(L("من", "From"), StudyText.clock(from), down: from > 0 ? { from = Self.below(from) } : nil,
                  up: Self.above(from) < to ? { from = Self.above(from) } : nil)
            field(L("إلى", "To"), StudyText.clock(to), down: Self.below(to) > from ? { to = Self.below(to) } : nil,
                  up: Self.above(to) <= limit ? { to = Self.above(to) } : nil)
        }
    }

    /// أقرب مضاعف لخمس دقائق قبل v وبعده.
    private static func below(_ v: Int) -> Int { max(0, (v - 1) / 5 * 5) }
    private static func above(_ v: Int) -> Int { (v / 5 + 1) * 5 }

    private func field(_ label: String, _ value: String, down: (() -> Void)?, up: (() -> Void)?) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(label).font(Fonts.sans(12)).foregroundColor(Lib.muted)
            HStack(spacing: 0) {
                step("−", L("أقل", "Less"), label, down)
                Text(value).font(Fonts.sans(16, .bold)).foregroundColor(Lib.text).lineLimit(1).minimumScaleFactor(0.7).frame(maxWidth: .infinity)
                step("+", L("أكثر", "More"), label, up)
            }
            .frame(height: 46)
            .roundedBorder(Lib.line, radius: 12)
        }
        .frame(maxWidth: .infinity)
    }

    private func step(_ sign: String, _ name: String, _ field: String, _ action: (() -> Void)?) -> some View {
        Button { action?() } label: {
            Text(sign).font(.system(size: 22, weight: .regular)).foregroundColor(Lib.text).frame(width: 42, height: 46).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .buttonRepeatBehavior(.enabled)
        .disabled(action == nil)
        .opacity(action == nil ? 0.3 : 1)
        .accessibilityLabel(field + ", " + name)
    }

    private var topic: some View {
        Menu {
            Button(StudyTopic.name("")) { subject = "" }
            ForEach(app.folders, id: \.self) { f in Button(f) { subject = f } }
        } label: {
            HStack(spacing: 10) {
                StudyDot(subject: subject)
                Text(StudyTopic.name(subject)).font(Fonts.sans(15, .bold)).foregroundColor(Lib.text).lineLimit(1)
                Spacer(minLength: 4)
                PhIcon("ph_caret_down", Lib.muted, 14)
            }
            .padding(.horizontal, 14).frame(height: 46).frame(maxWidth: .infinity)
            .roundedBorder(Lib.line, radius: 12)
            .contentShape(Rectangle())
        }
        .accessibilityLabel(L("الموضوع", "Topic") + ", " + StudyTopic.name(subject))
    }

    private func link(_ icon: String, _ label: String, _ color: Color, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 8) {
                PhIcon(icon, color, 17)
                Text(label).font(Fonts.sans(14, .bold)).foregroundColor(color)
            }
            .padding(.vertical, 10).contentShape(Rectangle())
        }
        .buttonStyle(PressScale())
    }
}
