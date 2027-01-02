import SwiftUI

/// صفحة إحصاءات الدراسة: تقويم الشهر بألوان المواضيع، واليوم والشهر بالأرقام، والأشهر، واختيار الأيام.
/// الضغط على يوم يكبّر خانته من مكانها حتى تملأ مساحة التقويم، وبجانبها (أو تحتها) تفاصيله.
struct StudyStatsPage: View {
    @EnvironmentObject var app: AppController
    @ObservedObject private var pm = Premium.shared
    @Environment(\.dismiss) private var dismiss
    @Environment(\.accessibilityReduceMotion) private var still
    @Environment(\.colorScheme) private var themeTick // يعيد الرسم عند تغيير الثيم

    @State private var month: StudyMonth
    @State private var monthsOn = false
    @State private var year: Int
    @State private var pickedMonths: Set<Int>
    @State private var picking = false
    @State private var pickedDays: Set<String> = []
    /// اليوم المفتوح، وهل وصلت خانته إلى حجمها الكبير.
    @State private var open: String? = nil
    @State private var grown = false
    @State private var editing: StudyEdit? = nil
    @State private var expanded: Set<String> = []
    /// كل المواضيع بجانب الحلقة، لا أكبر خمسة فقط.
    @State private var allTopics = false
    /// الساعة المختارة في أعمدة اليوم، والمواضيع التي فُتحت فتراتها.
    @State private var hour: Int? = nil
    @State private var listed: Set<String> = []
    /// المحرر فُتح من فترات الساعة لا من فترات الموضوع.
    @State private var editInHour = false
    @State private var risen = false
    @State private var goalOpen = false
    @State private var grid = GridPlace()

    /// مكان التقويم في الصفحة. يتغير مع التمرير، فلا يُنشر كي لا يعيد الرسم.
    private final class GridPlace { var origin: CGPoint = .zero }

    init() {
        let m = StudyDay.month(StudyDay.key(Date())) ?? StudyMonth(year: 2026, month: 1)
        _month = State(initialValue: m)
        _year = State(initialValue: m.year)
        _pickedMonths = State(initialValue: [m.index])
    }

    // ---------------------------------------------------------------- المقاسات

    private struct Metrics {
        let width: CGFloat, height: CGFloat
        var columns: Bool { width >= LibraryScreen.pinWidth }
        var narrow: Bool { width < LibraryScreen.frameWidth }
        var margin: CGFloat { narrow ? 18 : 28 }
        /// الفاصل بين العمودين: قبل فتح اليوم وبعده.
        var split: CGFloat { (width * 0.56).rounded() }
        var splitOpen: CGFloat { (width * 0.355).rounded() }
        static let gutter: CGFloat = 26
        static let gap: CGFloat = 7

        var calendarWidth: CGFloat { columns ? split - margin - Metrics.gutter : width - margin * 2 }
        var sideWidth: CGFloat { columns ? width - split - Metrics.gutter - margin : width - margin * 2 }
        var detailWidth: CGFloat { columns ? width - splitOpen - Metrics.gutter - margin : width - margin * 2 }

        func cell(columns n: Int, rows: Int, above: CGFloat, tall: CGFloat) -> CGSize {
            let w = max(20, (calendarWidth - Metrics.gap * CGFloat(n - 1)) / CGFloat(n))
            guard columns else { return CGSize(width: w, height: (w * (n == 7 ? 1.12 : 1.0)).rounded()) }
            let room = (height - above - Metrics.gap * CGFloat(rows - 1)) / CGFloat(rows)
            return CGSize(width: w, height: max(46, min(w * tall, room)).rounded(.down))
        }
    }

    private var goal: Int64 { Int64(app.goalMinutes) * 60_000 }
    private var today: String { StudyDay.key(Date()) }
    private var thisMonth: StudyMonth { StudyDay.month(today) ?? month }
    private func colors(_ shares: [StudyShare]) -> [Color] { shares.map { StudyTopic.color(app, $0.subject) } }

    // ---------------------------------------------------------------- الصفحة

    var body: some View {
        let index = StudyCache.get(app)
        ZStack {
            GeometryReader { g in
                VStack(spacing: 0) {
                    header(g.size.width)
                    GeometryReader { b in
                        let m = Metrics(width: b.size.width, height: b.size.height)
                        content(m, index)
                            .frame(width: b.size.width, height: b.size.height, alignment: .topLeading)
                            .clipped()
                            .coordinateSpace(name: "study")
                    }
                }
            }
            .padding(.top, app.tabBarShown ? LibraryFrame.drop : 0)
            PremiumHost()
        }
        .background {
            ZStack {
                (app.tabBarShown ? Palette.tabRail : Lib.bg).ignoresSafeArea()
                if app.tabBarShown { LibraryFrame(side: 300, bar: true, open: false).ignoresSafeArea(edges: [.bottom, .horizontal]) }
            }
        }
        .background(StatusBarInk(light: app.tabBarShown))
        .environment(\.colorScheme, ThemeState.light ? .light : .dark)
        .dialogSheet(isPresented: $goalOpen) { GoalSheet().environmentObject(app) }
        .onAppear { risen = true }
    }

    @ViewBuilder private func content(_ m: Metrics, _ index: StudyIndex) -> some View {
        if !pm.active {
            freePage(m, index)
        } else if monthsOn {
            if m.columns {
                twoColumns(m, left: { yearView(m, index) }, right: { monthsReport(m, index) })
            } else {
                single(m) {
                    yearView(m, index)
                    monthsReport(m, index)
                }
            }
        } else {
            monthPage(m, index)
        }
    }

    private func single<C: View>(_ m: Metrics, @ViewBuilder _ c: () -> C) -> some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 22) { c() }
                .frame(width: m.width - m.margin * 2, alignment: .leading)
                .padding(.horizontal, m.margin).padding(.top, 18).padding(.bottom, 32)
        }
    }

    private func twoColumns<A: View, B: View>(_ m: Metrics, @ViewBuilder left: () -> A, @ViewBuilder right: () -> B) -> some View {
        ZStack(alignment: .topLeading) {
            left().frame(width: m.calendarWidth, alignment: .topLeading).padding(.leading, m.margin).padding(.top, 14)
            divider.offset(x: m.split)
            side(m, x: m.split + Metrics.gutter, width: m.sideWidth, right)
        }
    }

    private var divider: some View { Rectangle().fill(Lib.rule).frame(width: 1).frame(maxHeight: .infinity).padding(.bottom, 16) }

    /// العمود الأيمن، يتمرر وحده.
    private func side<C: View>(_ m: Metrics, x: CGFloat, width: CGFloat, @ViewBuilder _ c: () -> C) -> some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) { c() }
                .frame(width: width, alignment: .leading)
                .padding(.top, 20).padding(.bottom, 32)
        }
        .frame(width: width)
        .offset(x: x)
    }

    // ---------------------------------------------------------------- الترويسة

    private func header(_ width: CGFloat) -> some View {
        let narrow = width < LibraryScreen.frameWidth
        let margin: CGFloat = narrow ? 18 : 28
        // أضيق عرض: الشهر في سطر تحت العنوان
        let split = width < 420 && !monthsOn
        let size: CGFloat = width >= LibraryScreen.pinWidth ? 40 : width >= 660 ? 34 : width >= LibraryScreen.frameWidth ? 30 : 24
        return VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: narrow ? 6 : 12) {
                Button { dismiss() } label: {
                    Image(systemName: "arrow.left").font(.system(size: narrow ? 18 : 21, weight: .medium)).foregroundColor(Lib.text)
                        .frame(width: 40, height: 44, alignment: .leading).contentShape(Rectangle())
                }
                .buttonStyle(PressScale())
                .accessibilityLabel(L("رجوع", "Back"))
                .accessibilityIdentifier("study-back")
                UnderlinedTitle(text: L("إحصاءات الدراسة", "Study stats"), size: size)
                Spacer(minLength: 6)
                if !monthsOn && !split { monthSwitch(short: narrow) }
                if pm.active { monthsButton(iconOnly: narrow) }
            }
            if split { monthSwitch(short: false).frame(maxWidth: .infinity, alignment: .center) }
            Rectangle().fill(Lib.rule).frame(height: 1).padding(.top, narrow ? 10 : 16)
        }
        .padding(.horizontal, margin)
        .padding(.top, narrow ? 12 : 20)
    }

    private func monthSwitch(short: Bool) -> some View {
        HStack(spacing: 0) {
            arrow(90, L("الشهر السابق", "Previous month"), on: true) { go(month.moved(-1)) }
            Text(StudyText.month(month, short ? "LLL yyyy" : "LLLL yyyy")).font(Fonts.sans(short ? 13 : 16, .bold)).foregroundColor(Lib.text).lineLimit(1).fixedSize()
            arrow(-90, L("الشهر التالي", "Next month"), on: month < thisMonth) { go(month.moved(1)) }
        }
    }

    private func arrow(_ turn: Double, _ label: String, on: Bool, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            PhIcon("ph_caret_down", on ? Lib.text : Lib.line, 15, label).rotationEffect(.degrees(turn))
                .frame(width: 36, height: 44).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(!on)
    }

    private func go(_ m: StudyMonth) {
        open = nil
        grown = false
        editing = nil
        allTopics = false
        month = m
    }

    private func monthsButton(iconOnly: Bool) -> some View {
        Button {
            go(month)
            picking = false
            withAnimation(Motion.std(0.2)) {
                monthsOn.toggle()
                if monthsOn {
                    year = month.year
                    pickedMonths = [month.index]
                }
            }
        } label: {
            HStack(spacing: 8) {
                Image(systemName: "calendar").font(.system(size: 17, weight: .regular)).foregroundColor(Lib.accentDeep)
                if !iconOnly { Text(L("الأشهر", "Months")).font(Fonts.sans(15, .bold)).foregroundColor(Lib.accentDeep).lineLimit(1).fixedSize() }
            }
            .padding(.horizontal, iconOnly ? 0 : 16)
            .frame(width: iconOnly ? 42 : nil, height: 42)
            .background(Capsule().fill(monthsOn ? Lib.accentSoft : Color.clear))
            .overlay(Capsule().strokeBorder(monthsOn ? Lib.accent : Lib.rule, lineWidth: 1))
            .contentShape(Capsule())
        }
        .buttonStyle(PressScale())
        .accessibilityLabel(L("الأشهر", "Months"))
        .accessibilityAddTraits(monthsOn ? .isSelected : [])
        .accessibilityIdentifier("study-months")
    }

    private func link(_ text: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(text).font(Fonts.sans(14, .bold)).foregroundColor(Lib.accentDeep).lineLimit(1)
                .frame(minHeight: 36).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    // ---------------------------------------------------------------- الشهر

    private func monthPage(_ m: Metrics, _ index: StudyIndex) -> some View {
        let report = index.report(month: month, goal: goal)
        let opened = open != nil
        return ZStack(alignment: .topLeading) {
            Group {
                if m.columns {
                    calendar(m, index)
                        .frame(width: m.calendarWidth, alignment: .topLeading)
                        .padding(.leading, m.margin).padding(.top, 14)
                } else {
                    single(m) {
                        if !picking {
                            topics(report.info, width: m.sideWidth, narrow: m.narrow)
                            rule
                            todayBlock(index)
                        }
                        calendar(m, index)
                        if picking { daysReport(m, index) } else { monthNumbers(report, total: false) }
                    }
                }
            }
            // الأيام الأخرى تختفي بسرعة والمختار يكبر فوقها
            .opacity(grown ? 0 : 1)
            .animation(still ? nil : grown ? .easeOut(duration: 0.2) : .easeOut(duration: 0.25).delay(0.3), value: grown)
            .allowsHitTesting(!opened)
            .accessibilityHidden(opened)
            if m.columns {
                divider.offset(x: grown ? m.splitOpen : m.split)
                side(m, x: m.split + Metrics.gutter, width: m.sideWidth) {
                    if picking {
                        daysReport(m, index)
                    } else {
                        topics(report.info, width: m.sideWidth, narrow: false)
                        rule
                        todayBlock(index)
                        rule
                        numbers(report, total: false, studied: true)
                    }
                }
                .opacity(grown ? 0 : 1)
                .animation(still ? nil : grown ? .easeOut(duration: 0.15) : .easeOut(duration: 0.25).delay(0.3), value: grown)
                .allowsHitTesting(!opened)
                .accessibilityHidden(opened)
            }
            if let day = open { dayLayer(m, index, day) }
        }
    }

    private static let pickHead: CGFloat = 40
    private static func weekHead() -> CGFloat { 26 * max(1, Fonts.scale) }
    private static let calendarFoot: CGFloat = 44

    private func rows() -> Int { (month.lead(firstWeekday: Calendar.current.firstWeekday) + month.days + 6) / 7 }

    private func cellSize(_ m: Metrics) -> CGSize {
        m.cell(columns: 7, rows: rows(), above: 14 + (picking ? Self.pickHead : 0) + Self.weekHead() + Self.calendarFoot + 20, tall: 1.42)
    }

    private func isTight(_ s: CGSize) -> Bool { s.width < 76 * max(1, Fonts.scale) }

    private func cellOffset(_ day: Int, _ s: CGSize) -> CGPoint {
        let i = month.lead(firstWeekday: Calendar.current.firstWeekday) + day - 1
        return CGPoint(x: CGFloat(i % 7) * (s.width + Metrics.gap), y: CGFloat(i / 7) * (s.height + Metrics.gap))
    }

    private func gridHeight(_ s: CGSize, rows: Int) -> CGFloat { CGFloat(rows) * (s.height + Metrics.gap) - Metrics.gap }

    private func calendar(_ m: Metrics, _ index: StudyIndex) -> some View {
        let s = cellSize(m)
        let now = today
        return VStack(alignment: .leading, spacing: 0) {
            if picking {
                HStack(spacing: 18) {
                    Text(L("اختيار الأيام", "Select days")).font(Fonts.sans(17, .bold)).foregroundColor(Lib.text).lineLimit(1)
                    Spacer(minLength: 0)
                    link(L("هذا الأسبوع", "This week")) {
                        if month != thisMonth { month = thisMonth }
                        pickedDays = Set(StudyDay.week(to: now, firstWeekday: Calendar.current.firstWeekday))
                    }
                    link(L("مسح", "Clear")) { pickedDays = [] }
                }
                .frame(height: Self.pickHead)
            }
            HStack(spacing: Metrics.gap) {
                ForEach(Array(StudyText.weekdays(narrow: s.width < 48).enumerated()), id: \.offset) { _, n in
                    Text(n).font(Fonts.sans(12)).foregroundColor(Lib.muted).lineLimit(1).minimumScaleFactor(0.7).frame(width: s.width)
                }
            }
            .frame(height: Self.weekHead(), alignment: .top)
            .accessibilityHidden(true)
            ZStack(alignment: .topLeading) {
                Color.clear
                ForEach(1...month.days, id: \.self) { d in
                    let at = cellOffset(d, s)
                    dayCell(d, index, s, now: now).offset(x: at.x, y: at.y)
                }
            }
            .frame(width: m.calendarWidth, height: gridHeight(s, rows: rows()))
            .onGeometryChange(for: CGPoint.self) { $0.frame(in: .named("study")).origin } action: { [grid] in grid.origin = $0 }
            link(picking ? L("تم", "Done") : L("اختيار الأيام", "Select days")) {
                withAnimation(Motion.std(0.2)) {
                    picking.toggle()
                    pickedDays = []
                }
            }
            .frame(height: Self.calendarFoot)
            .accessibilityIdentifier("study-select")
        }
    }

    private func dayCell(_ d: Int, _ index: StudyIndex, _ s: CGSize, now: String) -> some View {
        let key = month.key(d)
        let info = index[key]
        let future = key > now
        let picked = picking && pickedDays.contains(key)
        return Button {
            if picking {
                if pickedDays.contains(key) { pickedDays.remove(key) } else { pickedDays.insert(key) }
            } else {
                openDay(key)
            }
        } label: {
            StudyCell(title: "\(d)", time: picked ? "" : StudyText.short(info.total), shares: info.shares, colors: colors(info.shares), full: goal, size: s,
                      tight: isTight(s), reached: info.total >= goal, today: key == now && !picking, future: future, selected: picked,
                      faded: picking && !picked, risen: risen || still, delay: still ? nil : 0.2 + Double(d - 1) * 0.025)
        }
        .buttonStyle(.plain)
        .disabled(future)
        // مكانها فارغ ما دامت نسختها الكبيرة ظاهرة
        .opacity(open == key ? 0 : 1)
        .accessibilityLabel(StudyText.date(key, "EEEE d MMMM") + ", " + formatReading(info.total))
        .accessibilityAddTraits(picked ? .isSelected : [])
    }

    // ---------------------------------------------------------------- اليوم المفتوح

    private var growth: Animation? { still ? nil : .timingCurve(0.3, 0, 0.1, 1, duration: 0.55) }

    private func openDay(_ key: String) {
        guard open == nil else { return }
        editing = nil
        hour = nil
        listed = []
        open = key
        // تُرسم أولًا في مكان الخانة ثم تكبر منه
        DispatchQueue.main.async { withAnimation(growth) { grown = true } }
    }

    private func closeDay() {
        editing = nil
        guard growth != nil else {
            grown = false
            open = nil
            return
        }
        withAnimation(growth) { grown = false } completion: { if !grown { open = nil } }
    }

    private func dayLayer(_ m: Metrics, _ index: StudyIndex, _ day: String) -> some View {
        let s = cellSize(m)
        let d = StudyDay.parts(day)?.day ?? 1
        let at = cellOffset(d, s)
        let from = CGRect(x: grid.origin.x + at.x, y: grid.origin.y + at.y, width: s.width, height: s.height)
        let to: CGRect = m.columns
            ? CGRect(x: m.margin, y: 14 + Self.weekHead(), width: m.splitOpen - Metrics.gutter - m.margin, height: gridHeight(s, rows: rows()))
            : CGRect(x: m.margin, y: 18, width: m.width - m.margin * 2, height: m.narrow ? 170 : 210)
        let r = grown ? to : from
        let info = index[day]
        let below = to.maxY + 6
        return ZStack(alignment: .topLeading) {
            Group {
                if m.columns {
                    side(m, x: m.splitOpen + Metrics.gutter, width: m.detailWidth) { details(day, info, m) }
                } else {
                    ScrollView {
                        VStack(alignment: .leading, spacing: 20) { details(day, info, m) }
                            .frame(width: m.detailWidth, alignment: .leading)
                            .padding(.horizontal, m.margin).padding(.top, 14).padding(.bottom, 32)
                    }
                    .frame(width: m.width, height: max(0, m.height - below))
                    .offset(y: below)
                }
            }
            .allowsHitTesting(grown)
            StudyDayCard(day: "\(d)", info: info, colors: colors(info.shares), names: info.shares.map { StudyTopic.name($0.subject) }, goal: goal,
                         cell: s, big: to.size, tight: isTight(s), tall: m.columns, today: day == today, grown: grown)
                .offset(x: r.minX, y: r.minY)
                .accessibilityHidden(true)
        }
    }

    /// سطر من التفاصيل يظهر بعد الذي قبله.
    private func line<V: View>(_ i: Int, _ v: V) -> some View {
        v.opacity(grown ? 1 : 0)
            .offset(y: grown || still ? 0 : 10)
            .animation(still ? nil : grown ? .easeOut(duration: 0.3).delay(0.14 + Double(min(i, 8)) * 0.055) : .easeOut(duration: 0.15), value: grown)
    }

    @ViewBuilder private func details(_ day: String, _ info: StudyInfo, _ m: Metrics) -> some View {
        line(0, VStack(alignment: .leading, spacing: 3) {
            HStack(alignment: .top) {
                Text(StudyText.date(day, "EEEE d")).font(Fonts.display(22)).foregroundColor(Lib.text).lineLimit(1)
                Spacer()
                Button(action: closeDay) { PhIcon("ph_close", Lib.text, 20, L("إغلاق", "Close")).frame(width: 44, height: 44, alignment: .trailing).contentShape(Rectangle()) }
                    .buttonStyle(.plain)
                    .padding(.vertical, -9)
                    .accessibilityIdentifier("study-day-close")
            }
            Text(info.total >= goal ? L("\(formatReading(info.total))، تحقق الهدف", "\(formatReading(info.total)), goal reached") : formatReading(info.total))
                .font(Fonts.sans(13)).foregroundColor(Lib.muted)
        })
        let hours = info.byHour(app.studyLog.list(day))
        line(1, dayNumbers(info, hours, m))
        if let h = hour, hours[h].ms >= 60_000 { line(2, hourDetails(day, hours[h], m)) }
        VStack(alignment: .leading, spacing: 14) {
            line(2, rule)
            ForEach(Array(info.shares.enumerated()), id: \.element.subject) { i, s in
                line(3 + i, VStack(alignment: .leading, spacing: 14) {
                    topicDetails(day, s, m)
                    rule
                })
            }
            line(4 + info.shares.count, VStack(alignment: .leading, spacing: 10) {
                Button { edit(.new) } label: {
                    HStack(spacing: 10) {
                        PhIcon("ph_plus", Lib.accentDeep, 16)
                        Text(L("إضافة وقت دراسة", "Add study time")).font(Fonts.sans(15, .bold)).foregroundColor(Lib.accentDeep)
                    }
                    .frame(minHeight: 40).contentShape(Rectangle())
                }
                .buttonStyle(PressScale())
                .accessibilityIdentifier("study-add")
                if editing == .new { editor(day, .new, m) }
            })
        }
    }

    /// أرقام اليوم الأربعة مع الحلقة وأعمدة الساعات. في الضيق الأرقام بجانب الحلقة والأعمدة تحتهما.
    @ViewBuilder private func dayNumbers(_ info: StudyInfo, _ hours: [StudyHour], _ m: Metrics) -> some View {
        let range = StudyShape.hours(hours)
        if let range, m.detailWidth >= 440 {
            let size: CGFloat = 144, space: CGFloat = 28
            VStack(alignment: .leading, spacing: 14) {
                HStack(alignment: .top, spacing: 8) {
                    readingFigure(info)
                    Spacer(minLength: 0)
                    focusFigure(info)
                    Spacer(minLength: 0)
                    sessionsFigure(info)
                    Spacer(minLength: 0)
                    filesFigure(info)
                }
                HStack(alignment: .center, spacing: space) {
                    dayRing(info, size)
                    chart(hours, range, m.detailWidth - size - space)
                }
            }
        } else {
            let size: CGFloat = m.detailWidth >= 440 ? 168 : 122
            VStack(alignment: .leading, spacing: 18) {
                HStack(spacing: 20) {
                    dayRing(info, size)
                    Grid(alignment: .topLeading, horizontalSpacing: 12, verticalSpacing: 14) {
                        GridRow {
                            readingFigure(info).frame(maxWidth: .infinity, alignment: .leading)
                            focusFigure(info).frame(maxWidth: .infinity, alignment: .leading)
                        }
                        GridRow {
                            sessionsFigure(info).frame(maxWidth: .infinity, alignment: .leading)
                            filesFigure(info).frame(maxWidth: .infinity, alignment: .leading)
                        }
                    }
                }
                if let range { chart(hours, range, m.detailWidth) }
            }
        }
    }

    private func dayRing(_ info: StudyInfo, _ size: CGFloat) -> some View {
        StudyRing(values: info.shares.map { $0.ms }, colors: colors(info.shares), total: info.total, size: size)
    }

    private func chart(_ hours: [StudyHour], _ range: ClosedRange<Int>, _ width: CGFloat) -> some View {
        // بعد تعديل أو حذف قد لا يبقى شيء في الساعة المختارة
        StudyHours(hours: hours, range: range, picked: hour.flatMap { hours[$0].ms >= 60_000 ? $0 : nil }, width: width) { h in
            withAnimation(Motion.std(0.2)) {
                if editInHour { editing = nil }
                hour = hour == h ? nil : h
            }
        }
    }

    private func readingFigure(_ i: StudyInfo) -> some View { figure(formatReading(i.reading), L("القراءة", "Reading")) }
    private func focusFigure(_ i: StudyInfo) -> some View { figure(formatReading(i.focus), L("التركيز", "Focus")) }
    private func sessionsFigure(_ i: StudyInfo) -> some View { figure("\(i.sessions)", L("جلسات كاملة", "Full sessions")) }
    private func filesFigure(_ i: StudyInfo) -> some View { figure("\(i.files.count)", L("ملفات مفتوحة", "Files opened")) }

    /// فترات الساعة المختارة وملفاتها، تحت الأعمدة.
    private func hourDetails(_ day: String, _ h: StudyHour, _ m: Metrics) -> some View {
        let spans = app.studyLog.list(day).filter { $0.ms >= StudyLog.shown && $0.within(h.hour) > 0 }
        let docs: [String: Int64] = h.shares.reduce(into: [:]) { $0.merge($1.docs, uniquingKeysWith: +) }
        return VStack(alignment: .leading, spacing: 7) {
            ForEach(spans) { x in span(x, day, m, inHour: true) }
            ForEach(StudyShare(subject: "", docs: docs).files, id: \.id) { f in small(app.entry(f.id)?.name ?? "", f.ms) }
        }
        .padding(.horizontal, 14).padding(.vertical, 12)
        .roundedBorder(Lib.line, radius: 16)
    }

    private var rule: some View { Rectangle().fill(Lib.rule).frame(height: 1) }

    private func figure(_ value: String, _ label: String, lines: Int = 1) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(value).font(Fonts.display(17)).foregroundColor(Lib.text).lineLimit(1)
            Text(label).font(Fonts.sans(12)).foregroundColor(Lib.muted).lineLimit(lines)
        }
        .minimumScaleFactor(0.65)
        .accessibilityElement(children: .combine)
    }

    private func isEditing(_ e: StudyEdit, _ inHour: Bool) -> Bool { editing == e && editInHour == inHour }

    private func edit(_ e: StudyEdit, inHour: Bool = false) {
        withAnimation(Motion.std(0.2)) {
            editing = isEditing(e, inHour) ? nil : e
            editInHour = inHour
        }
    }

    private func editor(_ day: String, _ e: StudyEdit, _ m: Metrics) -> some View {
        let now = Calendar.current.dateComponents([.hour, .minute], from: Date())
        let limit = day == today ? (now.hour ?? 0) * 60 + (now.minute ?? 0) : 1440
        return StudyEditor(day: day, edit: e, limit: limit, wide: m.detailWidth >= 520) { withAnimation(Motion.std(0.2)) { editing = nil } }
    }

    private func topicDetails(_ day: String, _ s: StudyShare, _ m: Metrics) -> some View {
        let spans = app.studyLog.list(day, s.subject)
        let rest = app.studyLog.rest(day, s.subject, app.stats)
        return HStack(alignment: .top, spacing: 14) {
            StudyDot(subject: s.subject, size: 14).padding(.top, 3)
            VStack(alignment: .leading, spacing: 9) {
                HStack {
                    Text(StudyTopic.name(s.subject)).font(Fonts.sans(16, .bold)).foregroundColor(Lib.text).lineLimit(1)
                    Spacer(minLength: 8)
                    Text(formatReading(s.ms)).font(Fonts.sans(16, .bold)).foregroundColor(Lib.text).lineLimit(1).fixedSize()
                }
                ForEach(s.files, id: \.id) { f in small(app.entry(f.id)?.name ?? "", f.ms) }
                if s.lost >= 60_000 { small(L("ملفات محذوفة", "Deleted files"), s.lost) }
                if spans.count > 2 { spansRow(s.subject, spans) }
                if spans.count <= 2 || listed.contains(s.subject) { ForEach(spans) { x in span(x, day, m) } }
                // أيام قديمة: مجموع المؤقت بلا بداية ونهاية
                if rest >= 60_000 { timer(L("وقت التركيز (المؤقت)", "Focus time (timer)"), rest, .rest(s.subject, rest), day, m) }
            }
        }
    }

    private func span(_ x: StudySpan, _ day: String, _ m: Metrics, inHour: Bool = false) -> some View {
        let a = StudyText.clock(x.fromMin), b = StudyText.clock(x.toMin)
        return timer(L("\(a) إلى \(b)", "\(a) to \(b)"), x.ms, .span(x), day, m, inHour: inHour)
    }

    /// أكثر من فترتين: سطر واحد يُفتح بالضغط.
    private func spansRow(_ subject: String, _ spans: [StudySpan]) -> some View {
        let on = listed.contains(subject), n = spans.count
        return Button {
            withAnimation(Motion.std(0.2)) { if on { listed.remove(subject) } else { listed.insert(subject) } }
        } label: {
            HStack(spacing: 10) {
                PhIcon("ph_timer", Lib.accentDeep, 18)
                Text(L(n <= 10 ? "\(n) فترات تركيز" : "\(n) فترة تركيز", "\(n) focus times")).lineLimit(1)
                Spacer(minLength: 8)
                Text(formatReading(spans.reduce(0) { $0 + $1.ms })).lineLimit(1).fixedSize()
                PhIcon("ph_caret_down", Lib.muted, 14).rotationEffect(.degrees(on ? 180 : 0)).frame(width: 17)
            }
            .font(Fonts.sans(14)).foregroundColor(Lib.text)
            .frame(minHeight: 34).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private func small(_ name: String, _ ms: Int64) -> some View {
        HStack {
            Text(name).lineLimit(1)
            Spacer(minLength: 8)
            Text(formatReading(ms)).lineLimit(1).fixedSize()
        }
        .font(Fonts.sans(14)).foregroundColor(Lib.muted)
        .accessibilityElement(children: .combine)
    }

    @ViewBuilder private func timer(_ text: String, _ ms: Int64, _ e: StudyEdit, _ day: String, _ m: Metrics, inHour: Bool = false) -> some View {
        Button { edit(e, inHour: inHour) } label: {
            HStack(spacing: 10) {
                PhIcon("ph_timer", Lib.accentDeep, 18)
                Text(text).lineLimit(1)
                Spacer(minLength: 8)
                Text(formatReading(ms)).lineLimit(1).fixedSize()
                PhIcon("ph_pencil", Lib.accentDeep, 17, L("تعديل", "Edit"))
            }
            .font(Fonts.sans(14)).foregroundColor(Lib.text)
            .frame(minHeight: 34).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        if isEditing(e, inHour) { editor(day, e, m) }
    }

    // ---------------------------------------------------------------- الحلقة والمواضيع

    @ViewBuilder private func topics(_ info: StudyInfo, width: CGFloat, narrow: Bool) -> some View {
        let size: CGFloat = narrow || width < 430 ? 122 : width >= 480 ? 172 : 168
        let list = width - size - 24
        let ring = StudyRing(values: info.shares.map { $0.ms }, colors: colors(info.shares), total: info.total, size: size)
        if info.shares.isEmpty {
            HStack(spacing: 24) {
                ring
                Text(L("لا توجد دراسة مسجلة.", "No study recorded.")).font(Fonts.sans(14)).foregroundColor(Lib.muted)
            }
        } else if list < 170 {
            VStack(spacing: 14) {
                ring.frame(maxWidth: .infinity)
                topicList(info, percent: true, time: true)
            }
        } else {
            HStack(alignment: .top, spacing: 24) {
                ring
                topicList(info, percent: list >= 230, time: list >= 190).frame(minHeight: size, alignment: .center)
            }
        }
    }

    private func topicList(_ info: StudyInfo, percent: Bool, time: Bool) -> some View {
        let pct = StudyShape.percents(info.shares.map { $0.ms })
        let few = StudyShape.listed(info.shares.count), many = few < info.shares.count
        let high: CGFloat = info.shares.count > 4 ? 34 : 39
        return VStack(spacing: 0) {
            ForEach(Array(info.shares.prefix(allTopics ? info.shares.count : few).enumerated()), id: \.element.subject) { i, s in
                let on = expanded.contains(s.subject)
                if i > 0 { Rectangle().fill(Lib.line).frame(height: 1) }
                Button {
                    withAnimation(Motion.std(0.2)) { if on { expanded.remove(s.subject) } else { expanded.insert(s.subject) } }
                } label: {
                    HStack(spacing: 10) {
                        StudyDot(subject: s.subject)
                        Text(StudyTopic.name(s.subject)).font(Fonts.sans(15, .bold)).foregroundColor(Lib.text).lineLimit(1)
                        Spacer(minLength: 4)
                        if percent { Text("\(pct[i])%").font(Fonts.sans(13)).foregroundColor(Lib.muted).fixedSize() }
                        Text(formatReading(s.ms)).font(Fonts.sans(14, .bold)).foregroundColor(Lib.text).lineLimit(1).fixedSize()
                            .frame(minWidth: percent ? 78 : 0, alignment: .trailing)
                        PhIcon("ph_caret_down", Lib.muted, 13).rotationEffect(.degrees(on ? 180 : 0))
                    }
                    .frame(minHeight: high).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityHint(on ? L("إخفاء الملفات", "Hide files") : L("عرض الملفات", "Show files"))
                if on {
                    VStack(spacing: 7) {
                        ForEach(s.files, id: \.id) { f in small(app.entry(f.id)?.name ?? "", f.ms) }
                        if s.lost >= 60_000 { small(L("ملفات محذوفة", "Deleted files"), s.lost) }
                        if s.focus > 0 { small(L("وقت التركيز (المؤقت)", "Focus time (timer)"), s.focus) }
                    }
                    .padding(.leading, 22).padding(.trailing, 23).padding(.bottom, 12)
                    .transition(.opacity)
                }
            }
            if many {
                Rectangle().fill(Lib.line).frame(height: 1)
                moreRow(Array(info.shares.dropFirst(few)), pct.dropFirst(few).reduce(0, +), percent: percent, time: time, high: high)
            }
        }
    }

    /// باقي المواضيع في سطر واحد بألوانها ومجموعها، أو «عرض أقل» بعد فتحها.
    private func moreRow(_ rest: [StudyShare], _ pct: Int, percent: Bool, time: Bool, high: CGFloat) -> some View {
        let n = rest.count
        return Button { withAnimation(Motion.std(0.2)) { allTopics.toggle() } } label: {
            HStack(spacing: 10) {
                if allTopics {
                    Text(L("عرض أقل", "Show less")).font(Fonts.sans(15, .bold)).lineLimit(1)
                    Spacer(minLength: 4)
                } else {
                    HStack(spacing: -4) {
                        ForEach(rest.prefix(3)) { s in StudyDot(subject: s.subject).padding(1).background(Circle().fill(Lib.bg)) }
                    }
                    Text(L(n == 2 ? "موضوعان آخران" : n <= 10 ? "\(n) مواضيع أخرى" : "\(n) موضوعًا آخر", "\(n) more topics")).font(Fonts.sans(15, .bold)).lineLimit(1)
                    Spacer(minLength: 4)
                    if percent { Text("\(pct)%").font(Fonts.sans(13)).foregroundColor(Lib.muted).fixedSize() }
                    // عمود ضيق: الاسم أهم من الوقت
                    if time {
                        Text(formatReading(rest.reduce(0) { $0 + $1.ms })).font(Fonts.sans(14, .bold)).lineLimit(1).fixedSize()
                            .frame(minWidth: percent ? 78 : 0, alignment: .trailing)
                    }
                }
                PhIcon("ph_caret_down", Lib.accentDeep, 13).rotationEffect(.degrees(allTopics ? 180 : 0))
            }
            .foregroundColor(Lib.accentDeep)
            .frame(minHeight: high).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("study-more")
    }

    // ---------------------------------------------------------------- اليوم والأرقام

    private func todayBlock(_ index: StudyIndex) -> some View {
        let now = today
        let ms = index[now].total
        let streak = index.streak(to: now)
        let date = StudyText.date(now, "EEEE d")
        let left = formatReading(StudyShape.left(ms, of: goal))
        let done = min(1, CGFloat(ms) / CGFloat(max(1, goal)))
        return VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 8) {
                Text(L("اليوم، \(date)", "Today, \(date)")).font(Fonts.sans(15, .bold)).foregroundColor(Lib.text).lineLimit(1)
                Spacer(minLength: 4)
                if streak > 0 {
                    FlameShape().fill(Color(hex: 0xFFF08A4B)).frame(width: 18, height: 18)
                    Text(L("\(StudyText.days(streak)) على التوالي", "\(streak) {1|day|days} in a row")).font(Fonts.sans(14, .bold)).foregroundColor(Lib.text).lineLimit(1)
                }
            }
            Text(formatReading(ms)).font(Fonts.display(36)).foregroundColor(Lib.text).lineLimit(1).minimumScaleFactor(0.6).padding(.top, 4)
            GeometryReader { g in
                ZStack(alignment: .leading) {
                    Capsule().fill(Lib.line)
                    if done > 0 { Capsule().fill(Lib.accent).frame(width: max(8, g.size.width * done)) }
                }
            }
            .frame(height: 8).padding(.top, 14)
            .accessibilityHidden(true)
            HStack {
                Text(ms >= goal ? L("تحقق هدف اليوم", "Today’s goal reached")
                                : L("بقي \(left) من \(formatReading(goal))", "\(left) left of \(formatReading(goal))"))
                    .font(Fonts.sans(13)).foregroundColor(Lib.muted).lineLimit(1).minimumScaleFactor(0.7)
                Spacer(minLength: 8)
                link(L("تغيير الهدف", "Change goal")) { goalOpen = true }.accessibilityIdentifier("study-goal")
            }
            .padding(.top, 2)
        }
    }

    private func monthNumbers(_ r: StudyReport, total: Bool) -> some View {
        let now = month == thisMonth
        return VStack(alignment: .leading, spacing: 12) {
            Text(now ? L("هذا الشهر", "This month") : StudyText.month(month, "LLLL yyyy")).font(Fonts.display(19)).foregroundColor(Lib.text)
            numbers(r, total: total, studied: true)
        }
    }

    /// أرقام التقرير، ثلاثة في كل صف. total: حين لا توجد حلقة تكتب المجموع.
    private func numbers(_ r: StudyReport, total: Bool, studied: Bool) -> some View {
        var l: [(name: String, value: String)] = []
        if total { l.append((L("المجموع", "Total"), formatReading(r.info.total))) }
        if studied { l.append((L("أيام الدراسة", "Study days"), "\(r.studied)")) }
        l.append((L("متوسط يوم الدراسة", "Average study day"), formatReading(r.average)))
        l.append((L("حققت الهدف", "Goal reached"), StudyText.days(r.goalDays)))
        l.append((L("التركيز", "Focus"), formatReading(r.info.focus)))
        l.append((L("جلسات كاملة", "Full sessions"), "\(r.info.sessions)"))
        l.append((L("ملفات مفتوحة", "Files opened"), "\(r.info.files.count)"))
        let columns = Array(repeating: GridItem(.flexible(), spacing: 12, alignment: .topLeading), count: 3)
        return LazyVGrid(columns: columns, alignment: .leading, spacing: 18) {
            ForEach(l.indices, id: \.self) { i in figure(l[i].value, l[i].name, lines: 2) }
        }
    }

    // ---------------------------------------------------------------- تقرير الأيام والأشهر

    @ViewBuilder private func report(_ title: String, _ sub: String, _ r: StudyReport, _ m: Metrics, studied: Bool) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(title).font(Fonts.display(22)).foregroundColor(Lib.text).lineLimit(2)
            Text(sub).font(Fonts.sans(13)).foregroundColor(Lib.muted).lineLimit(3)
        }
        topics(r.info, width: m.sideWidth, narrow: m.narrow)
        rule
        numbers(r, total: false, studied: studied)
    }

    @ViewBuilder private func daysReport(_ m: Metrics, _ index: StudyIndex) -> some View {
        if pickedDays.isEmpty {
            Text(L("اختر يومًا أو أكثر لترى مجموعها.", "Choose one or more days to see their total.")).font(Fonts.sans(15)).foregroundColor(Lib.muted)
        } else {
            report(StudyText.days(pickedDays.count), daysText, index.report(pickedDays, goal: goal), m, studied: false)
        }
    }

    /// «December 18, 19, 21, 22».
    private var daysText: String {
        var out: [String] = []
        var last: StudyMonth? = nil
        for k in pickedDays.sorted() {
            guard let p = StudyDay.parts(k) else { continue }
            let mo = StudyMonth(year: p.year, month: p.month)
            out.append(mo == last ? "\(p.day)" : StudyText.month(mo, "LLLL") + " \(p.day)")
            last = mo
        }
        return out.joined(separator: L("، ", ", "))
    }

    private func yearView(_ m: Metrics, _ index: StudyIndex) -> some View {
        let now = thisMonth
        let s = m.cell(columns: 4, rows: 3, above: 14 + 46 + 24, tall: 1.2)
        let reports = (1...12).map { index.report(month: StudyMonth(year: year, month: $0), goal: goal) }
        let full = max(1, reports.map { $0.info.total }.max() ?? 1)
        let can = (1...12).map { StudyMonth(year: year, month: $0) }.filter { $0 <= now }.map { $0.index }
        let tight = s.width < 92 * max(1, Fonts.scale)
        return VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 2) {
                arrow(90, L("السنة السابقة", "Previous year"), on: year > 2000) { year -= 1 }.padding(.leading, -10)
                Text(verbatim: "\(year)").font(Fonts.sans(17, .bold)).foregroundColor(Lib.text)
                arrow(-90, L("السنة التالية", "Next year"), on: year < now.year) { year += 1 }
                Spacer()
                link(L("كل السنة", "All year")) {
                    if Set(can).isSubset(of: pickedMonths) { pickedMonths.subtract(can) } else { pickedMonths.formUnion(can) }
                }
            }
            .frame(height: 38)
            ZStack(alignment: .topLeading) {
                Color.clear
                ForEach(0..<12, id: \.self) { i in
                    let mo = StudyMonth(year: year, month: i + 1)
                    let info = reports[i].info
                    let on = pickedMonths.contains(mo.index)
                    Button {
                        if on { pickedMonths.remove(mo.index) } else { pickedMonths.insert(mo.index) }
                    } label: {
                        StudyCell(title: StudyText.month(mo, "LLL"), time: on && tight ? "" : StudyText.hours(info.total), shares: info.shares, colors: colors(info.shares),
                                  full: full, size: s, future: mo > now || info.total == 0, selected: on)
                    }
                    .buttonStyle(.plain)
                    .disabled(mo > now)
                    .offset(x: CGFloat(i % 4) * (s.width + Metrics.gap), y: CGFloat(i / 4) * (s.height + Metrics.gap))
                    .accessibilityLabel(StudyText.month(mo, "LLLL yyyy") + ", " + formatReading(info.total))
                    .accessibilityAddTraits(on ? .isSelected : [])
                }
            }
            .frame(width: m.calendarWidth, height: gridHeight(s, rows: 3))
        }
    }

    @ViewBuilder private func monthsReport(_ m: Metrics, _ index: StudyIndex) -> some View {
        let l = pickedMonths.sorted().map { StudyMonth(index: $0) }
        if l.isEmpty {
            Text(L("اختر شهرًا أو أكثر لترى مجموعها.", "Choose one or more months to see their total.")).font(Fonts.sans(15)).foregroundColor(Lib.muted)
        } else {
            let keys = l.flatMap { mo in (1...mo.days).map { mo.key($0) } }
            report(monthsText(l), L("عدد الأشهر المختارة: \(l.count)", "\(l.count) {1|month|months} selected"), index.report(keys, goal: goal), m, studied: true)
        }
    }

    /// «October to December»، ومع السنة إن اختلفت.
    private func monthsText(_ l: [StudyMonth]) -> String {
        let one = Set(l.map { $0.year }).count == 1
        if l.count == 1 { return StudyText.month(l[0], "LLLL yyyy") }
        let f = one ? "LLLL" : "LLLL yyyy"
        if l.count > 2, StudyShape.contiguous(l.map { $0.index }), let a = l.first, let b = l.last {
            return L("\(StudyText.month(a, f)) إلى \(StudyText.month(b, f))", "\(StudyText.month(a, f)) to \(StudyText.month(b, f))")
        }
        return l.map { StudyText.month($0, l.count > 3 ? f.replacingOccurrences(of: "LLLL", with: "LLL") : f) }.joined(separator: L("، ", ", "))
    }

    // ---------------------------------------------------------------- بلا اشتراك

    /// اليوم وآخر سبعة أيام وأرقام الشهر، وبطاقة الاشتراك.
    @ViewBuilder private func freePage(_ m: Metrics, _ index: StudyIndex) -> some View {
        let report = index.report(month: month, goal: goal)
        if m.columns {
            twoColumns(m, left: {
                ScrollView {
                    VStack(alignment: .leading, spacing: 24) {
                        todayBlock(index)
                        lastWeek(m, index)
                        teaser
                    }
                    .padding(.top, 6).padding(.bottom, 32)
                }
            }, right: { monthNumbers(report, total: true) })
        } else {
            single(m) {
                todayBlock(index)
                lastWeek(m, index)
                monthNumbers(report, total: true)
                teaser
            }
        }
    }

    private var teaser: some View {
        PremiumTeaser(title: L("افتح الإحصاءات الكاملة", "Unlock full study stats"), desc: L("مخطط الشهر وتقرير وقتك في كل موضوع.", "The monthly chart and a report of your time in each topic."))
    }

    private func lastWeek(_ m: Metrics, _ index: StudyIndex) -> some View {
        let w = (m.calendarWidth - Metrics.gap * 6) / 7
        let s = CGSize(width: w, height: (w * (m.columns ? 1.42 : 1.12)).rounded())
        let now = today
        return HStack(spacing: Metrics.gap) {
            ForEach(Array(StudyDay.last(7, to: now).enumerated()), id: \.element) { i, k in
                let info = index[k]
                StudyCell(title: "\(StudyDay.parts(k)?.day ?? 0)", time: StudyText.short(info.total), shares: info.shares, colors: colors(info.shares), full: goal, size: s,
                          tight: isTight(s), reached: info.total >= goal, today: k == now, risen: risen || still, delay: still ? nil : 0.2 + Double(i) * 0.025)
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel(StudyText.date(k, "EEEE d MMMM") + ", " + formatReading(info.total))
            }
        }
    }
}

// ---------------------------------------------------------------- خانة اليوم وهي تكبر

/// خانة اليوم المختار: من شكلها في التقويم إلى ملء مساحته، وعلى كل قطعة اسم موضوعها ووقته.
private struct StudyDayCard: View {
    @Environment(\.colorScheme) private var themeTick // يعيد الرسم عند تغيير الثيم
    let day: String
    let info: StudyInfo
    let colors: [Color]
    let names: [String]
    let goal: Int64
    let cell: CGSize
    let big: CGSize
    let tight: Bool
    /// بارتفاع التقويم (عمودان)، أو بطاقة قصيرة فوق التفاصيل.
    let tall: Bool
    let today: Bool
    let grown: Bool

    var body: some View {
        let size = grown ? big : cell
        let pad: CGFloat = grown ? 12 : StudyCell.pad(tight)
        let headBig: CGFloat = (tall ? 82 : 52) * max(1, Fonts.scale)
        let head = grown ? headBig : StudyCell.head(tight)
        let gap: CGFloat = grown ? 6 : 3
        let room = max(0, size.height - head - pad)
        let h = StudyStack.heights(info.shares, full: goal, height: room, gap: gap, least: grown ? 30 : 3)
        let reached = info.total >= goal
        let title: CGFloat = tall ? 40 : 26, time: CGFloat = tall ? 17 : 15
        // مكان الرقم والوقت ومقاسهما وهي خانة صغيرة
        let small: CGFloat = StudyCell.head(tight)
        let titleK: CGFloat = StudyCell.titleSize / title, timeK: CGFloat = StudyCell.timeSize / time
        let titleY: CGFloat = (small - headBig * titleK) / 2, timeY: CGFloat = (small - headBig * timeK) / 2
        let shape = RoundedRectangle(cornerRadius: grown ? 18 : 11, style: .continuous)
        ZStack(alignment: .bottom) {
            shape.fill(Lib.bg)
            VStack(spacing: gap) {
                ForEach(Array(h.indices.reversed()), id: \.self) { i in
                    RoundedRectangle(cornerRadius: min(grown ? 10 : 5, h[i] / 2), style: .continuous).fill(colors[i])
                        .frame(height: h[i])
                        .overlay(alignment: .topLeading) { if h[i] >= 24 && names.indices.contains(i) { label(i, h[i]) } }
                }
            }
            .padding(.horizontal, pad).padding(.bottom, pad)
        }
        .frame(width: size.width, height: size.height)
        // الرقم والوقت بحجمهما الكبير، ويصغران إلى مكانهما في الخانة
        .overlay(alignment: .topLeading) {
            Text(day).font(Fonts.display(title)).foregroundColor(Lib.text).lineLimit(1).fixedSize()
                .frame(height: headBig)
                .scaleEffect(grown ? 1 : titleK, anchor: .topLeading)
                .offset(x: grown ? 22 : 7, y: grown ? 0 : titleY)
        }
        .overlay(alignment: .topTrailing) {
            Text(StudyText.short(info.total)).font(Fonts.sans(time, .bold)).foregroundColor(reached ? Lib.accentDeep : Lib.muted).lineLimit(1).fixedSize()
                .frame(height: headBig)
                .scaleEffect(grown ? 1 : timeK, anchor: .topTrailing)
                .offset(x: grown ? -22 : -7, y: grown ? 0 : timeY)
                .opacity(tight && !grown ? 0 : 1)
        }
        .overlay(shape.strokeBorder(reached ? Lib.accent : today && grown ? Lib.text : Lib.rule, lineWidth: 1))
    }

    private func label(_ i: Int, _ h: CGFloat) -> some View {
        HStack {
            Text(names[i]).font(Fonts.sans(tall ? 18 : 15, .bold))
            Spacer(minLength: 6)
            Text(formatReading(info.shares[i].ms)).font(Fonts.sans(13))
        }
        .foregroundColor(.white).lineLimit(1)
        .padding(.horizontal, 14)
        .frame(height: min(h, 46))
        .opacity(grown ? 1 : 0)
    }
}
