import SwiftUI

// مؤقت الدراسة في المحرر: زر في شريط الأدوات، ونافذة عائمة تُسحب إلى أي مكان فوق الصفحة
// وتُطوى إلى شريحة صغيرة فيها الوقت فقط. بيضاء في الفاتح وفحمية في الداكن كبقية الأشرطة العائمة.

private var timerGreen: Color { ThemeState.light ? Color(hex: 0xFF22C55E) : Color(hex: 0xFF4ADE80) }
private let timerPausedGray = Color(hex: 0xFF9AA3B2)
/// خلفية الأزرار الثانوية داخل النافذة.
private var timerSoftFill: Color { ThemeState.light ? Color(hex: 0xFFEEF0F4) : Color(hex: 0xFF2A2D35) }

private func timerText(_ ms: Int64) -> String {
    let s = max(0, ms) / 1000
    return String(format: "%02d:%02d", s / 60, s % 60)
}

/// لون الحالة: أزرق للدراسة، أخضر للراحة، رمادي عند الإيقاف المؤقت.
private func timerAccent(_ app: AppController) -> Color {
    if app.pomoPaused { return timerPausedGray }
    if app.pomoPhase == 2 { return timerGreen }
    return ThemeState.light ? Color(hex: 0xFF1265DB) : Color(hex: 0xFF7FB0FF)
}

/// زر المؤقت في شريط الأدوات: يبدأ المؤقت ويُظهر النافذة العائمة، ونقطة خضراء عليه ما دام يعمل.
struct TimerToolbarButton: View {
    @EnvironmentObject var app: AppController
    var body: some View {
        let running = app.pomoPhase != 0
        TBtn(action: {
            if running { withAnimation(Motion.soft) { app.pomoCollapsed = false } } else { app.startPomodoro() }
        }) {
            PhIcon("ph_timer", Palette.chromeFg, 22, running ? L("فتح مؤقت الدراسة", "Open study timer") : L("تشغيل مؤقت الدراسة", "Start study timer"))
                .overlay(alignment: .topTrailing) {
                    if running {
                        Circle().fill(app.pomoPaused ? timerPausedGray : timerGreen).frame(width: 9, height: 9)
                            .overlay(Circle().stroke(Palette.chromeBg, lineWidth: 1.5))
                            .offset(x: 3, y: -2)
                    }
                }
        }
    }
}

/// حساب مكان نافذة المؤقت عند إفلاتها (منفصل عن الواجهة كي يُختبر).
enum TimerSnap {
    static let margin: CGFloat = 16
    /// الإصبع على هذا البعد من الحافة أو أقل: تنطوي النافذة إلى شريحة عند تلك الحافة.
    static let foldNear: CGFloat = 36
    static let chipHeight: CGFloat = 40

    struct Drop: Equatable { var x: CGFloat; var y: CGFloat; var fold: Bool }

    /// finger: مكان الإصبع في المساحة، pos: مكان النافذة (أعلى يسار)، size: حجمها، area: حجم المساحة.
    static func drop(finger: CGPoint, pos: CGPoint, size: CGSize, area: CGSize) -> Drop {
        let maxX = max(0, area.width - size.width)
        if finger.x <= foldNear || finger.x >= area.width - foldNear {
            // الإصبع لمس الحافة: تنطوي عند ارتفاعه، ملتصقة بتلك الحافة
            let right = finger.x >= area.width - foldNear
            let y = min(max(0, finger.y - chipHeight / 2), max(0, area.height - chipHeight))
            // اليمنى: x كبير، ويضبطه حدّ المساحة على عرض الشريحة نفسها بعد الطيّ
            return Drop(x: right ? area.width : 0, y: y, fold: true)
        }
        // بعيدًا عن الحافة: تلتصق بأقرب حافة جانبية وهي كاملة داخل المساحة
        let y = min(max(0, pos.y), max(0, area.height - size.height))
        let x = finger.x > area.width / 2 ? max(0, area.width - size.width - margin) : min(margin, maxX)
        return Drop(x: x, y: y, fold: false)
    }

    /// تصغير النافذة كلما اقترب الإصبع من الحافة: يبدأ على بعد 150 ويبلغ 80% عند 36.
    static func shrink(fingerX: CGFloat, width: CGFloat) -> CGFloat {
        let dist = min(fingerX, width - fingerX)
        let t = min(1, max(0, (150 - dist) / (150 - foldNear)))
        return 1 - 0.2 * t
    }
}

/// نافذة عائمة داخل التطبيق (المؤقت والتسجيل): تُسحب فوق الصفحة وتلتصق بأقرب حافة عند الإفلات،
/// وتنطوي إلى شريحة إن أُفلتت عند الحافة.
struct FloatingWindow<Chip: View, Panel: View>: View {
    @Binding var place: CGPoint?
    @Binding var collapsed: Bool
    /// لون إطار الشريحة المطويّة.
    let accent: Color
    /// الطيّ التلقائي بعد ثوانٍ بلا لمس (0 = لا يُطوى).
    var foldAfter: Int = 0
    /// المكان الأول من حجم المساحة وحجم النافذة.
    let first: (_ area: CGSize, _ size: CGSize) -> CGPoint
    var onPlaced: (CGRect) -> Void = { _ in }
    @ViewBuilder let chip: () -> Chip
    @ViewBuilder let panel: () -> Panel

    @State private var size: CGSize = .zero
    /// مكان النافذة عند بداية السحب (يُجمع إليه مقدار السحب، فلا ترتجف النافذة وهي تتحرك تحت الإصبع).
    @State private var dragFrom: CGPoint? = nil
    @State private var scale: CGFloat = 1
    /// عدد اللمسات داخل النافذة (يعيد عدّاد الطيّ التلقائي من الصفر).
    @State private var touches = 0

    private var content: some View {
        let shape = RoundedRectangle(cornerRadius: collapsed ? 20 : 22, style: .continuous)
        return Group {
            if collapsed { chip() } else { panel() }
        }
        .environment(\.layoutDirection, I18n.english ? .leftToRight : .rightToLeft)
        .background(shape.fill(Palette.barBg))
        // الشريحة المطويّة بإطار بلون الحالة (دراسة / راحة / متوقف / تسجيل)
        .overlay(shape.stroke(collapsed ? accent : Palette.barLine, lineWidth: collapsed ? 2 : 1))
        .clipShape(shape)
        .shadow(color: .black.opacity(0.18), radius: 10, y: 3)
        .fixedSize()
    }

    var body: some View {
        GeometryReader { g in
            let area: CGSize = g.size
            let pos: CGPoint = clamp(place ?? first(area, size), in: area)
            content
                .onGeometryChange(for: CGSize.self) { $0.size } action: { n in resized(n, area) }
                .simultaneousGesture(TapGesture().onEnded { touches += 1 })
                .scaleEffect(scale)
                .offset(x: pos.x, y: pos.y)
                .gesture(drag(pos, area))
                .onChange(of: CGRect(origin: pos, size: size), initial: true) { _, r in onPlaced(r) }
                .task(id: "\(collapsed)-\(touches)-\(foldAfter)") {
                    guard !collapsed, foldAfter > 0 else { return }
                    try? await Task.sleep(nanoseconds: UInt64(foldAfter) * 1_000_000_000)
                    guard !Task.isCancelled, dragFrom == nil else { return }
                    withAnimation(Motion.soft) { collapsed = true }
                }
        }
        .coordinateSpace(name: "floatArea")
        // المكان محسوب من اليسار في اللغتين
        .environment(\.layoutDirection, .leftToRight)
        .animation(Motion.soft, value: collapsed)
    }

    /// الطيّ والفتح: النافذة في النصف الأيمن تحتفظ بحافتها اليمنى.
    private func resized(_ n: CGSize, _ area: CGSize) {
        if size != .zero, n.width != size.width, let p = place, p.x + size.width / 2 > area.width / 2 {
            place = CGPoint(x: min(p.x, area.width - size.width) + size.width - n.width, y: p.y)
        }
        size = n
    }

    /// السحب بالمسافة الكلية من بدايته، والنقر يبقى للأزرار.
    private func drag(_ pos: CGPoint, _ area: CGSize) -> some Gesture {
        DragGesture(minimumDistance: 4, coordinateSpace: .named("floatArea"))
            .onChanged { v in
                let start = dragFrom ?? pos
                if dragFrom == nil { dragFrom = pos }
                place = clamp(CGPoint(x: start.x + v.translation.width, y: start.y + v.translation.height), in: area)
                withAnimation(.spring(response: 0.25)) { scale = TimerSnap.shrink(fingerX: v.location.x, width: area.width) }
            }
            .onEnded { v in
                dragFrom = nil
                touches += 1
                let d = TimerSnap.drop(finger: v.location, pos: place ?? pos, size: size, area: area)
                withAnimation(Motion.soft) {
                    scale = 1
                    place = CGPoint(x: d.x, y: d.y)
                    if d.fold { collapsed = true }
                }
            }
    }

    private func clamp(_ p: CGPoint, in area: CGSize) -> CGPoint {
        CGPoint(x: min(max(0, p.x), max(0, area.width - size.width)),
                y: min(max(0, p.y), max(0, area.height - size.height)))
    }
}

/// نافذة المؤقت العائمة: تظهر ما دام المؤقت يعمل. atBottom: مكانها الأول أسفل المساحة (في المكتبة).
struct FloatingTimerWindow: View {
    @EnvironmentObject var app: AppController
    var atBottom = false
    /// مكان النافذة الآن (كي لا تظهر نافذة التسجيل فوقها).
    static var placed: CGRect = .zero

    var body: some View {
        ZStack {
            if app.pomoPhase != 0 {
                let top: CGFloat = 62 * app.toolbarScale + 12
                let bottom = atBottom
                FloatingWindow(
                    place: $app.pomoWindowPos, collapsed: $app.pomoCollapsed, accent: timerAccent(app), foldAfter: app.pomoFoldSec,
                    first: { area, size in
                        // في المحرر: أعلى اليمين تحت الأشرطة العائمة (شريط بارتفاع 52 وهامش 10، بمقياس الشريط)،
                        // فلا يغطي أزرار شريط الأقلام أو الإدراج؛ وفي المكتبة أسفل اليمين كي لا يغطي أزرار الرأس
                        if bottom { return CGPoint(x: area.width - size.width - TimerSnap.margin, y: area.height - size.height - TimerSnap.margin) }
                        return CGPoint(x: area.width - size.width - 56, y: top)
                    },
                    onPlaced: { FloatingTimerWindow.placed = $0 },
                    chip: { TimerChip() }, panel: { TimerPanel() }
                )
                .transition(.opacity)
            }
        }
        .animation(Motion.enter, value: app.pomoPhase != 0)
    }
}

/// الشكل المصغّر: نقطة الحالة والوقت وزر لفتح النافذة.
/// ضغطة تفتح النافذة؛ ضغطتان (إن فُعّل في الإعدادات) توقفان المؤقت أو تستأنفانه.
private struct TimerChip: View {
    @EnvironmentObject var app: AppController
    var body: some View {
        if app.pomoDoubleTap {
            content
                .onTapGesture(count: 2) {
                    UIImpactFeedbackGenerator(style: .medium).impactOccurred()
                    app.togglePomodoroPause()
                }
                .onTapGesture { withAnimation(Motion.soft) { app.pomoCollapsed = false } }
                .accessibilityAddTraits(.isButton)
                .accessibilityHint(L("اضغط مرتين للإيقاف المؤقت أو الاستئناف", "Double-tap to pause or resume"))
        } else {
            Button { app.pomoCollapsed = false } label: { content }.buttonStyle(PressScale())
        }
    }

    private var content: some View {
            HStack(spacing: 8) {
                if app.pomoPaused { PhIcon("ph_pause", timerAccent(app), 12) }
                else { Circle().fill(timerAccent(app)).frame(width: 8, height: 8) }
                Text(timerText(app.pomoLeftMs)).font(Fonts.sans(15, .bold)).foregroundColor(Palette.barFg).monospacedDigit()
                PhIcon("ph_caret_down", Palette.barFg, 14, L("فتح المؤقت", "Open timer"))
                    .frame(width: 28, height: 28)
                    .background(RoundedRectangle(cornerRadius: 9, style: .continuous).fill(timerSoftFill))
            }
            .padding(.leading, 12).padding(.trailing, 6).padding(.vertical, 6)
            .contentShape(Rectangle())
    }
}

/// النافذة الكاملة: الحالة والوقت ورقم الجلسة، وحلقة التقدّم، وأزرار الإيقاف والإنهاء والطيّ.
private struct TimerPanel: View {
    @EnvironmentObject var app: AppController
    var body: some View {
        let accent = timerAccent(app)
        let total = Int64(app.pomoPhaseMin) * 60_000
        let progress = total > 0 ? min(1, max(0, 1 - Double(app.pomoLeftMs) / Double(total))) : 0
        let light = ThemeState.light
        VStack(alignment: .leading, spacing: 0) {
            // مقبض السحب
            Capsule().fill(Palette.barFg.opacity(0.22)).frame(width: 36, height: 4).frame(maxWidth: .infinity)
            Spacer().frame(height: 10)
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 2) {
                    HStack(spacing: 6) {
                        Circle().fill(accent).frame(width: 8, height: 8)
                        Text(app.pomoPaused ? L("متوقف مؤقتًا", "Paused") : app.pomoPhase == 2 ? L("استراحة", "Break") : L("جلسة دراسة", "Study session"))
                            .font(Fonts.sans(13, .bold)).foregroundColor(accent)
                    }
                    Text(timerText(app.pomoLeftMs))
                        .font(Fonts.display(32)).foregroundColor(Palette.barFg).monospacedDigit()
                        .environment(\.layoutDirection, .leftToRight)
                    Text(app.pomoPhase == 2 ? L("ثم الجلسة \(app.pomoSession + 1)", "Then session \(app.pomoSession + 1)")
                                            : L("الجلسة \(app.pomoSession)", "Session \(app.pomoSession)"))
                        .font(Fonts.sans(12)).foregroundColor(Palette.barMuted)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                TimerRing(progress: progress, accent: accent)
            }
            Spacer().frame(height: 10)
            TimerSubjectPicker()
            Spacer().frame(height: 10)
            HStack(spacing: 8) {
                // إيقاف مؤقت / متابعة
                Button { if app.pomoPaused { app.resumePomodoro() } else { app.pausePomodoro() } } label: {
                    let fg = light ? Color.white : Color(hex: 0xFF111111)
                    HStack(spacing: 6) {
                        PhIcon(app.pomoPaused ? "ph_play" : "ph_pause", fg, 16)
                        Text(app.pomoPaused ? L("متابعة", "Resume") : L("إيقاف", "Pause")).font(Fonts.sans(13, .bold)).foregroundColor(fg).lineLimit(1)
                    }
                    .frame(maxWidth: .infinity).frame(height: 42)
                    .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(light ? Color(hex: 0xFF1265DB) : Color(hex: 0xFFF2F2F2)))
                    .contentShape(Rectangle())
                }
                .buttonStyle(PressScale())
                // إنهاء
                Button { app.stopPomodoro() } label: {
                    let red = light ? Color(hex: 0xFFB0413E) : Color(hex: 0xFFFF8A80)
                    HStack(spacing: 6) {
                        PhIcon("ph_stop", red, 16)
                        Text(L("إنهاء", "End")).font(Fonts.sans(13, .bold)).foregroundColor(red).lineLimit(1)
                    }
                    .frame(maxWidth: .infinity).frame(height: 42)
                    .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(timerSoftFill))
                    .contentShape(Rectangle())
                }
                .buttonStyle(PressScale())
                // طيّ النافذة
                Button { app.pomoCollapsed = true } label: {
                    PhIcon("ph_caret_up", Palette.barFg, 16, L("طيّ المؤقت", "Collapse timer"))
                        .frame(width: 42, height: 42)
                        .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(timerSoftFill))
                        .contentShape(Rectangle())
                }
                .buttonStyle(PressScale())
            }
        }
        .padding(.horizontal, 14).padding(.top, 10).padding(.bottom, 14)
        .frame(width: 290)
    }
}

/// المادة التي يُحسب لها وقت التركيز: سطر يفتح قائمة المواد داخل النافذة نفسها.
private struct TimerSubjectPicker: View {
    @EnvironmentObject var app: AppController
    @State private var open = false
    var body: some View {
        let none = L("بدون مادة", "No subject")
        let shape = RoundedRectangle(cornerRadius: 10, style: .continuous)
        VStack(spacing: 4) {
            Button { withAnimation(Motion.soft) { open.toggle() } } label: {
                HStack(spacing: 6) {
                    PhIcon("ph_books", Palette.barMuted, 14)
                    Text(L("المادة: ", "Subject: ")).font(Fonts.sans(12)).foregroundColor(Palette.barMuted)
                    Text(app.pomoSubject.isEmpty ? none : app.pomoSubject).font(Fonts.sans(13, .bold)).foregroundColor(Palette.barFg)
                        .lineLimit(1).truncationMode(.tail).frame(maxWidth: .infinity, alignment: .leading)
                    PhIcon(open ? "ph_caret_up" : "ph_caret_down", Palette.barMuted, 12)
                }
                .padding(.horizontal, 10).padding(.vertical, 8)
                .background(shape.fill(timerSoftFill))
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(L("المادة: ", "Subject: ") + (app.pomoSubject.isEmpty ? none : app.pomoSubject))
            if open {
                ScrollView {
                    VStack(spacing: 0) {
                        ForEach(app.folders + [""], id: \.self) { f in
                            let sel = f == app.pomoSubject
                            Button { app.choosePomoSubject(f); withAnimation(Motion.soft) { open = false } } label: {
                                HStack {
                                    Text(f.isEmpty ? none : f).font(Fonts.sans(13)).foregroundColor(f.isEmpty ? Palette.barMuted : Palette.barFg)
                                        .lineLimit(1).frame(maxWidth: .infinity, alignment: .leading)
                                    if sel { PhIcon("ph_check", timerAccent(app), 14) }
                                }
                                .padding(.horizontal, 10).padding(.vertical, 8)
                                .background(RoundedRectangle(cornerRadius: 8, style: .continuous).fill(sel ? timerAccent(app).opacity(0.18) : .clear))
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(4)
                }
                .frame(maxHeight: 168)
                .fixedSize(horizontal: false, vertical: true)
                .overlay(shape.stroke(Palette.barLine, lineWidth: 1))
            }
        }
    }
}

/// حلقة التقدّم مع النسبة في وسطها.
private struct TimerRing: View {
    let progress: Double
    let accent: Color
    var body: some View {
        let track = ThemeState.light ? Color(hex: 0xFFE3EDFC) : Color(hex: 0xFF12264A)
        ZStack {
            Circle().stroke(track, lineWidth: 7)
            Circle().trim(from: 0, to: progress)
                .stroke(accent, style: StrokeStyle(lineWidth: 7, lineCap: .round))
                .rotationEffect(.degrees(-90))
                .animation(.linear(duration: 0.3), value: progress)
            Text("\(Int((progress * 100).rounded()))%").font(Fonts.sans(12, .bold)).foregroundColor(Palette.barFg)
        }
        .padding(3.5)
        .frame(width: 72, height: 72)
    }
}
