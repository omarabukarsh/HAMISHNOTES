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

/// نافذة المؤقت العائمة: تظهر ما دام المؤقت يعمل، وتُسحب إلى أي مكان داخل مساحة الصفحة (لا تخرج منها).
struct FloatingTimerWindow: View {
    @EnvironmentObject var app: AppController
    @State private var size: CGSize = .zero
    /// مكان النافذة عند بداية السحب (يُجمع إليه مقدار السحب، فلا ترتجف النافذة وهي تتحرك تحت الإصبع).
    @State private var dragFrom: CGPoint? = nil

    var body: some View {
        GeometryReader { g in
            if app.pomoPhase != 0 {
                let area = g.size
                // المكان الافتراضي أعلى اليمين تحت الأشرطة العائمة (شريط بارتفاع 52 وهامش 10، بمقياس الشريط)،
                // فلا يغطي أزرار شريط الأقلام أو الإدراج
                let pos = clamp(app.pomoWindowPos ?? CGPoint(x: area.width - size.width - 56, y: 62 * app.toolbarScale + 12), in: area)
                let shape = RoundedRectangle(cornerRadius: app.pomoCollapsed ? 20 : 22, style: .continuous)
                Group {
                    if app.pomoCollapsed { TimerChip() } else { TimerPanel() }
                }
                .environment(\.layoutDirection, I18n.english ? .leftToRight : .rightToLeft)
                .background(shape.fill(Palette.barBg))
                .overlay(shape.stroke(Palette.barLine, lineWidth: 1))
                .clipShape(shape)
                .shadow(color: .black.opacity(0.18), radius: 10, y: 3)
                .fixedSize()
                .onGeometryChange(for: CGSize.self) { $0.size } action: { size = $0 }
                .offset(x: pos.x, y: pos.y)
                // السحب بالمسافة الكلية من بدايته (في إحداثيات الشاشة الثابتة)، والنقر يبقى للأزرار
                .gesture(
                    DragGesture(minimumDistance: 4, coordinateSpace: .global)
                        .onChanged { v in
                            let start = dragFrom ?? pos
                            if dragFrom == nil { dragFrom = pos }
                            app.pomoWindowPos = clamp(CGPoint(x: start.x + v.translation.width, y: start.y + v.translation.height), in: area)
                        }
                        .onEnded { _ in dragFrom = nil }
                )
                .transition(.opacity.combined(with: .scale(scale: 0.94, anchor: .topTrailing)))
            }
        }
        // المكان محسوب من اليسار في اللغتين
        .environment(\.layoutDirection, .leftToRight)
        .animation(Motion.enter, value: app.pomoPhase != 0)
        .animation(Motion.soft, value: app.pomoCollapsed)
    }

    private func clamp(_ p: CGPoint, in area: CGSize) -> CGPoint {
        CGPoint(x: min(max(0, p.x), max(0, area.width - size.width)),
                y: min(max(0, p.y), max(0, area.height - size.height)))
    }
}

/// الشكل المصغّر: نقطة الحالة والوقت وزر لفتح النافذة.
private struct TimerChip: View {
    @EnvironmentObject var app: AppController
    var body: some View {
        Button { app.pomoCollapsed = false } label: {
            HStack(spacing: 8) {
                Circle().fill(timerAccent(app)).frame(width: 8, height: 8)
                Text(timerText(app.pomoLeftMs)).font(Fonts.sans(15, .bold)).foregroundColor(Palette.barFg).monospacedDigit()
                PhIcon("ph_caret_down", Palette.barFg, 14, L("فتح المؤقت", "Open timer"))
                    .frame(width: 28, height: 28)
                    .background(RoundedRectangle(cornerRadius: 9, style: .continuous).fill(timerSoftFill))
            }
            .padding(.leading, 12).padding(.trailing, 6).padding(.vertical, 6)
            .contentShape(Rectangle())
        }
        .buttonStyle(PressScale())
    }
}

/// النافذة الكاملة: الحالة والوقت ورقم الجلسة، وحلقة التقدّم، وأزرار الإيقاف والإنهاء والطيّ.
private struct TimerPanel: View {
    @EnvironmentObject var app: AppController
    var body: some View {
        let accent = timerAccent(app)
        let total = Int64(app.pomoPhase == 2 ? app.breakMin : app.studyMin) * 60_000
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
            Spacer().frame(height: 12)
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
