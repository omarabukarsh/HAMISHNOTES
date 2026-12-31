import SwiftUI

/// موعد امتحان الموضوع: الشهر كاملًا، وتحته زر الساعة (اختيارية) وما يعرضه زر الامتحان داخل المواضيع.
struct ExamDateSheet: View {
    @EnvironmentObject var app: AppController
    @Environment(\.dismiss) private var dismiss
    let folder: String
    /// لقطات المحاكي: تفتح عجلة الساعة مباشرة.
    static var demoWheel = false

    @State private var day = Date()
    @State private var minute: Int? = nil
    @State private var month = Date()
    @State private var showDate = false
    @State private var wheel = false

    private var cal: Calendar { ExamMonth.calendar }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 10) {
                PhIcon("ph_timer", Lib.text, 24)
                Text(L("امتحان \(folder)", "\(folder) exam")).font(Fonts.display(19)).foregroundColor(Lib.text).lineLimit(1)
                Spacer(minLength: 8)
                CloseButton { dismiss() }
            }
            .padding(.bottom, 10)
            VStack(spacing: 0) {
                monthBar
                weekdays
                days
            }
            // العجلة مفتوحة: لمس التقويم يغلقها أولًا
            .overlay { if wheel { Color.clear.contentShape(Rectangle()).onTapGesture { setWheel(false) } } }
            Rectangle().fill(Lib.line).frame(height: 1).padding(.top, 6).padding(.bottom, 12)
            HStack(spacing: 10) {
                timeButton.zIndex(1)
                modeSwitch
            }
            .zIndex(1)
            HStack(spacing: 10) {
                if app.examDates[folder] != nil {
                    Button { app.setExamDate(folder, nil); dismiss() } label: {
                        PhIcon("ph_trash", Dlg.danger, 20, L("حذف الموعد", "Remove date")).frame(width: 50, height: 48)
                            .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(ThemeState.light ? Color(hex: 0xFFEEF1F5) : TrackBg))
                    }
                    .buttonStyle(PressScale())
                }
                Button {
                    app.setExamDate(folder, day, minute: minute)
                    app.examShowDate = showDate
                    dismiss()
                } label: {
                    Text(L("حفظ", "Save")).font(Fonts.sans(16, .bold)).foregroundColor(.white)
                        .frame(maxWidth: .infinity).frame(height: 48)
                        .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Color(hex: 0xFF1265DB)))
                }
                .buttonStyle(PressScale(scale: 0.98))
                .accessibilityIdentifier("exam-save")
            }
            .padding(.top, 14)
        }
        .padding(20)
        .frame(width: 400)
        .background(RoundedRectangle(cornerRadius: 24, style: .continuous).fill(Palette.ivory))
        .overlay(RoundedRectangle(cornerRadius: 24, style: .continuous).stroke(Lib.line, lineWidth: ThemeState.light ? 0 : 1))
        .shadow(color: .black.opacity(0.22), radius: 24, y: 10)
        .onAppear {
            day = app.examDate(folder) ?? cal.date(byAdding: .day, value: 14, to: cal.startOfDay(for: Date())) ?? Date()
            minute = app.examTimes[folder]
            month = day
            showDate = app.examShowDate
            if Self.demoWheel {
                Self.demoWheel = false
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) { openWheel() }
            }
        }
    }

    private func setWheel(_ on: Bool) { withAnimation(Motion.enter) { wheel = on } }

    private func openWheel() {
        if minute == nil { minute = 9 * 60 }
        setWheel(true)
    }

    // ---------------------------------------------------------------- الشهر

    private var monthBar: some View {
        HStack(spacing: 4) {
            Text(ExamMonth.title(month)).font(Fonts.sans(16, .bold)).foregroundColor(Lib.text)
            Spacer()
            arrow("chevron.left", L("الشهر السابق", "Previous month"), -1).disabled(!canGoBack).opacity(canGoBack ? 1 : 0.3)
            arrow("chevron.right", L("الشهر التالي", "Next month"), 1)
        }
    }

    private var canGoBack: Bool { cal.compare(month, to: Date(), toGranularity: .month) == .orderedDescending }

    private func arrow(_ icon: String, _ label: String, _ by: Int) -> some View {
        Button { month = cal.date(byAdding: .month, value: by, to: ExamMonth.first(month)) ?? month } label: {
            Image(systemName: icon).font(.system(size: 16, weight: .bold)).foregroundColor(Lib.text)
                .frame(width: 40, height: 40).contentShape(Rectangle())
        }
        .buttonStyle(PressScale())
        .accessibilityLabel(label)
    }

    private var weekdays: some View {
        HStack(spacing: 0) {
            ForEach(Array(ExamMonth.weekdays().enumerated()), id: \.offset) { _, w in
                Text(w).font(Fonts.sans(12.5, .bold)).foregroundColor(Lib.muted).frame(maxWidth: .infinity)
            }
        }
        .padding(.vertical, 6)
        .accessibilityHidden(true)
    }

    private var days: some View {
        let cells = ExamMonth.cells(month)
        let today = cal.startOfDay(for: Date())
        return VStack(spacing: 0) {
            // ستة أسطر دائمًا: لا يتغير ارتفاع النافذة بين شهر وآخر
            ForEach(0..<6, id: \.self) { row in
                HStack(spacing: 0) {
                    ForEach(0..<7, id: \.self) { col in
                        let i = row * 7 + col
                        if i < cells.count, let d = cells[i] {
                            dayCell(d, past: d < today)
                        } else {
                            Color.clear.frame(maxWidth: .infinity).frame(height: 36)
                        }
                    }
                }
            }
        }
    }

    private func dayCell(_ d: Date, past: Bool) -> some View {
        let on = cal.isDate(d, inSameDayAs: day)
        return Button { day = d } label: {
            Text("\(cal.component(.day, from: d))").font(Fonts.sans(16, on ? .bold : .regular))
                .foregroundColor(on ? .white : Lib.text.opacity(past ? 0.3 : 1))
                .frame(width: 35, height: 35)
                .background { if on { Circle().fill(Color(hex: 0xFF1265DB)) } }
                .frame(maxWidth: .infinity).frame(height: 36).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(past)
        .accessibilityLabel(ExamMonth.spoken(d))
        .accessibilityAddTraits(on ? .isSelected : [])
    }

    // ---------------------------------------------------------------- الساعة

    private var timeButton: some View {
        Button { if wheel { setWheel(false) } else { openWheel() } } label: {
            HStack(spacing: 8) {
                PhIcon("ph_clock", wheel ? Lib.accent : Lib.text, 21)
                if let m = minute {
                    Text(ExamClock.timeText(m)).font(Fonts.display(ExamClock.hour12 ? 17 : 21)).foregroundColor(Lib.text)
                } else {
                    Text(L("إضافة ساعة", "Add time")).font(Fonts.sans(14, .bold)).foregroundColor(Lib.text)
                }
            }
            .lineLimit(1).minimumScaleFactor(0.7)
            .padding(.horizontal, 10)
            .frame(width: 138, height: 50)
            .background(RoundedRectangle(cornerRadius: 15, style: .continuous).fill(wheel ? Lib.accentSoft : field))
            .overlay(RoundedRectangle(cornerRadius: 15, style: .continuous).stroke(wheel ? Lib.accent : Lib.line, lineWidth: wheel ? 2 : 1))
            .contentShape(Rectangle())
        }
        .buttonStyle(PressScale(scale: 0.97))
        .accessibilityIdentifier("exam-time")
        // فوق الزر تمامًا: يبقى الزر والوقت المختار ظاهرين
        .overlay(alignment: .bottomLeading) {
            if wheel { wheelCard.offset(y: -58).transition(.opacity.combined(with: .scale(scale: 0.95, anchor: .bottomLeading))) }
        }
    }

    private var field: Color { ThemeState.light ? Color(hex: 0xFFF5F7FB) : Color(hex: 0xFF1B1E24) }

    private var wheelCard: some View {
        VStack(spacing: 0) {
            TimeWheel(minute: Binding(get: { minute ?? 9 * 60 }, set: { minute = $0 }), dark: !ThemeState.light)
                .frame(width: 190, height: 132).clipped()
            Rectangle().fill(Lib.line).frame(height: 1).padding(.horizontal, 12)
            Button { minute = nil; setWheel(false) } label: {
                Text(L("بلا ساعة", "No time")).font(Fonts.sans(14, .bold)).foregroundColor(Lib.accentDeep)
                    .frame(maxWidth: .infinity).frame(height: 44).contentShape(Rectangle())
            }
            .buttonStyle(PressScale())
            .accessibilityIdentifier("exam-no-time")
        }
        .frame(width: 206)
        .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(ThemeState.light ? Color.white : Color(hex: 0xFF23262D)))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).stroke(Lib.line, lineWidth: 1))
        .shadow(color: .black.opacity(0.25), radius: 14, y: 5)
    }

    /// ما في زر الامتحان داخل كل موضوع: ما بقي أو التاريخ.
    private var modeSwitch: some View {
        HStack(spacing: 0) {
            mode(L("المتبقي", "Time left"), false)
            mode(L("موعد الامتحان", "Exam date"), true)
        }
        .padding(4)
        .frame(maxWidth: .infinity).frame(height: 50)
        .background(RoundedRectangle(cornerRadius: 15, style: .continuous).fill(field))
        .overlay(RoundedRectangle(cornerRadius: 15, style: .continuous).stroke(Lib.line, lineWidth: 1))
    }

    private func mode(_ label: String, _ date: Bool) -> some View {
        let on = showDate == date
        return Button { withAnimation(Motion.enter) { showDate = date } } label: {
            Text(label).font(Fonts.sans(13.5, on ? .bold : .regular)).foregroundColor(on ? .white : Lib.text)
                .lineLimit(1).minimumScaleFactor(0.7).padding(.horizontal, 4)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background { if on { RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color(hex: 0xFF1265DB)) } }
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}

/// أيام الشهر في التقويم الميلادي، ويبدأ الأسبوع كما في إعداد الجهاز.
enum ExamMonth {
    static var calendar: Calendar {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = .current
        c.firstWeekday = Calendar.current.firstWeekday
        c.locale = I18n.locale
        return c
    }

    static func first(_ d: Date, _ cal: Calendar = calendar) -> Date { cal.date(from: cal.dateComponents([.year, .month], from: d)) ?? d }

    /// خانات الشهر من أول الأسبوع: nil قبل اليوم الأول.
    static func cells(_ month: Date, _ cal: Calendar = calendar) -> [Date?] {
        let start = first(month, cal)
        let lead = (cal.component(.weekday, from: start) - cal.firstWeekday + 7) % 7
        let n = cal.range(of: .day, in: .month, for: start)?.count ?? 30
        return Array(repeating: nil, count: lead) + (0..<n).map { cal.date(byAdding: .day, value: $0, to: start) }
    }

    static func weekdays(_ cal: Calendar = calendar) -> [String] {
        let s = cal.veryShortStandaloneWeekdaySymbols
        return (0..<7).map { s[($0 + cal.firstWeekday - 1) % 7] }
    }

    private static func text(_ d: Date, _ template: String) -> String {
        let f = DateFormatter()
        f.calendar = calendar
        f.locale = I18n.locale
        f.setLocalizedDateFormatFromTemplate(template)
        return WidgetBridge.latinDigits(f.string(from: d))
    }

    static func title(_ d: Date) -> String { text(d, "MMMMyyyy") }
    static func spoken(_ d: Date) -> String { text(d, "EEEEdMMMM") }
}

/// عجلة الساعة: كل خمس دقائق، وبصيغة الجهاز (12 أو 24).
private struct TimeWheel: UIViewRepresentable {
    @Binding var minute: Int
    let dark: Bool

    final class Target: NSObject {
        var set: (Int) -> Void = { _ in }
        @objc func changed(_ p: UIDatePicker) {
            let c = Calendar.current.dateComponents([.hour, .minute], from: p.date)
            set((c.hour ?? 0) * 60 + (c.minute ?? 0))
        }
    }

    func makeCoordinator() -> Target { Target() }

    func makeUIView(context: Context) -> UIDatePicker {
        let p = UIDatePicker()
        p.datePickerMode = .time
        p.preferredDatePickerStyle = .wheels
        p.minuteInterval = 5
        p.addTarget(context.coordinator, action: #selector(Target.changed), for: .valueChanged)
        p.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
        p.setContentCompressionResistancePriority(.defaultLow, for: .vertical)
        return p
    }

    func updateUIView(_ p: UIDatePicker, context: Context) {
        context.coordinator.set = { minute = $0 }
        p.overrideUserInterfaceStyle = dark ? .dark : .light
        let c = Calendar.current.dateComponents([.hour, .minute], from: p.date)
        guard (c.hour ?? 0) * 60 + (c.minute ?? 0) != minute else { return }
        p.date = Calendar.current.date(bySettingHour: minute / 60, minute: minute % 60, second: 0, of: Date()) ?? Date()
    }

    func sizeThatFits(_ proposal: ProposedViewSize, uiView: UIDatePicker, context: Context) -> CGSize? {
        CGSize(width: proposal.width ?? 190, height: proposal.height ?? 132)
    }
}
