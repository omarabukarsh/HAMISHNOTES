import SwiftUI
import AVFoundation

// نافذة التسجيل العائمة: تظهر ما دام التسجيل يعمل في أي مستند وفي المكتبة، وتُسحب وتُطوى مثل نافذة المؤقت.
// ومعها التنبيه قبل أول تسجيل، وشريط الاستماع أسفل الصفحة.

/// أحمر التسجيل: يُقرأ على خلفية النافذة في الوضعين.
private var recRed: Color { ThemeState.light ? Color(hex: 0xFFB0413E) : Color(hex: 0xFFFF8A80) }
private var recSoft: Color { ThemeState.light ? Color(hex: 0xFFEEF0F4) : Color(hex: 0xFF2A2D35) }

/// مستوى الصوت في آخر اللحظات (0..1)، الأحدث أخيرًا.
final class SoundMeter: ObservableObject {
    static let count = 26
    @Published private(set) var levels: [CGFloat] = Array(repeating: 0, count: SoundMeter.count)

    func reset() { levels = Array(repeating: 0, count: SoundMeter.count) }
    func push(_ v: CGFloat) { levels = Array(levels.dropFirst()) + [v] }

    /// ذروة الميكروفون بالديسيبل (-160..0) إلى ارتفاع مرئي: الهمس يظهر والصراخ لا يتجاوز الحد.
    static func level(db: Float) -> CGFloat {
        guard db.isFinite else { return 0 }
        return CGFloat(min(1, max(0, (db + 50) / 50)))
    }
}

extension AVAudioRecorder {
    /// يفعّل قياس الصوت (للمؤشر الحي) ويعيد true دائمًا.
    func prepareForMetering() -> Bool {
        isMeteringEnabled = true
        return true
    }
}

struct FloatingRecordingWindow: View {
    @EnvironmentObject var app: AppController
    @ObservedObject var audio = AudioNotes.shared
    var atBottom = false

    var body: some View {
        ZStack {
            if let id = audio.recordingDoc {
                let top: CGFloat = 62 * app.toolbarScale + 12
                let bottom = atBottom
                let timer: CGRect = app.pomoPhase != 0 ? FloatingTimerWindow.placed : .zero
                FloatingWindow(
                    place: $audio.windowPos, collapsed: $audio.windowCollapsed, accent: recRed,
                    first: { area, size in RecordingPlace.first(area: area, size: size, top: top, atBottom: bottom, rtl: !I18n.english, avoid: timer) },
                    chip: { RecordingChip() }, panel: { RecordingPanel(name: app.entry(id)?.name ?? "") }
                )
                .transition(.opacity)
            }
        }
        .animation(Motion.enter, value: audio.recordingDoc != nil)
    }
}

/// المكان الأول لنافذة التسجيل (منفصل عن الواجهة كي يُختبر).
enum RecordingPlace {
    /// أعلى اليسار في العربية واليمين في الإنجليزية (وأسفل في المكتبة)، ولا تغطي نافذة المؤقت إن كانت في طريقها.
    static func first(area: CGSize, size: CGSize, top: CGFloat, atBottom: Bool, rtl: Bool, avoid: CGRect) -> CGPoint {
        let margin: CGFloat = 16, gap: CGFloat = 12
        let x: CGFloat = rtl ? margin : area.width - size.width - margin
        var y: CGFloat = atBottom ? area.height - size.height - margin : top
        let here = CGRect(x: x, y: y, width: size.width, height: size.height)
        if !avoid.isEmpty && avoid.intersects(here) { y = atBottom ? avoid.minY - gap - size.height : avoid.maxY + gap }
        return CGPoint(x: x, y: y)
    }
}

/// الشكل المصغّر: نقطة حمراء والوقت وزر لفتح النافذة.
private struct RecordingChip: View {
    @ObservedObject var audio = AudioNotes.shared
    var body: some View {
        Button { audio.windowCollapsed = false } label: {
            HStack(spacing: 8) {
                Circle().fill(recRed).frame(width: 8, height: 8)
                Text(mmss(audio.elapsed)).font(Fonts.sans(15, .bold)).foregroundColor(Palette.barFg).monospacedDigit()
                PhIcon("ph_caret_down", Palette.barFg, 14, L("فتح نافذة التسجيل", "Open recording window"))
                    .frame(width: 28, height: 28)
                    .background(RoundedRectangle(cornerRadius: 9, style: .continuous).fill(recSoft))
            }
            .padding(.leading, 12).padding(.trailing, 6).padding(.vertical, 6)
            .contentShape(Rectangle())
        }
        .buttonStyle(PressScale())
    }
}

private struct RecordingPanel: View {
    let name: String
    @ObservedObject var audio = AudioNotes.shared

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            // مقبض السحب
            Capsule().fill(Palette.barFg.opacity(0.22)).frame(width: 36, height: 4).frame(maxWidth: .infinity)
            header.padding(.top, 10)
            HStack(spacing: 14) {
                Text(mmss(audio.elapsed)).font(Fonts.display(32)).foregroundColor(Palette.barFg).monospacedDigit().fixedSize()
                    .environment(\.layoutDirection, .leftToRight)
                SoundLevels(meter: audio.meter).frame(maxWidth: .infinity).frame(height: 34)
            }
            .padding(.top, 4)
            buttons.padding(.top, 12)
        }
        .padding(.horizontal, 14).padding(.top, 10).padding(.bottom, 14)
        .frame(width: 290)
    }

    private var header: some View {
        HStack(spacing: 7) {
            Circle().fill(recRed).frame(width: 8, height: 8)
            Text(L("يسجّل الآن", "Recording")).font(Fonts.sans(13, .bold)).foregroundColor(recRed).lineLimit(1).fixedSize()
            Text(name).font(Fonts.sans(12)).foregroundColor(Palette.barMuted).lineLimit(1)
                .frame(maxWidth: .infinity, alignment: .trailing)
        }
    }

    private var buttons: some View {
        HStack(spacing: 8) {
            Button { audio.stop() } label: {
                HStack(spacing: 6) {
                    PhIcon("ph_stop", .white, 16)
                    Text(L("إنهاء وحفظ", "Stop & save")).font(Fonts.sans(13, .bold)).foregroundColor(.white).lineLimit(1)
                }
                .frame(maxWidth: .infinity).frame(height: 42)
                .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Palette.danger))
                .contentShape(Rectangle())
            }
            .buttonStyle(PressScale())
            Button { audio.windowCollapsed = true } label: {
                PhIcon("ph_caret_up", Palette.barFg, 16, L("طيّ نافذة التسجيل", "Collapse recording window"))
                    .frame(width: 42, height: 42)
                    .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(recSoft))
                    .contentShape(Rectangle())
            }
            .buttonStyle(PressScale())
        }
    }
}

/// مؤشر حي لمستوى الصوت: الأحدث في اليمين والأقدم يبهت نحو اليسار.
private struct SoundLevels: View {
    @ObservedObject var meter: SoundMeter
    var body: some View {
        let levels = meter.levels
        let color = recRed
        Canvas { ctx, size in
            let w: CGFloat = 3, step: CGFloat = 6
            let n = min(levels.count, Int(size.width / step))
            for k in 0..<max(0, n) {
                let h: CGFloat = w + (size.height - w) * levels[levels.count - 1 - k]
                let x: CGFloat = size.width - w - CGFloat(k) * step
                let bar = Path(roundedRect: CGRect(x: x, y: (size.height - h) / 2, width: w, height: h), cornerRadius: w / 2)
                let fade: Double = 1 - 0.65 * Double(k) / Double(SoundMeter.count)
                ctx.fill(bar, with: .color(color.opacity(fade)))
            }
        }
        .environment(\.layoutDirection, .leftToRight)
        .accessibilityHidden(true)
    }
}

// ---------------------------------------------------------------- التنبيه قبل أول تسجيل

/// نافذة حديثة (بطاقة بحواف 26): أيقونة في مربع وعنوان ومحتوى وزرّان. الزر الثاني أحمر عند danger.
struct NoticeCard: View {
    let icon: String
    let title: String
    let text: String
    let sub: String
    let confirm: String
    let onConfirm: () -> Void
    let onCancel: () -> Void

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: 26, style: .continuous)
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 14) {
                PhIcon(icon, Palette.goldDeep, 26).frame(width: 52, height: 52)
                    .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(Palette.goldSoft))
                Text(title).font(Fonts.display(20)).foregroundColor(Dlg.text)
            }
            Text(text).font(Fonts.sans(15)).foregroundColor(Dlg.text).lineSpacing(7)
                .fixedSize(horizontal: false, vertical: true).padding(.top, 16)
            if !sub.isEmpty {
                Text(sub).font(Fonts.sans(13)).foregroundColor(Dlg.sub).lineSpacing(5)
                    .fixedSize(horizontal: false, vertical: true).padding(.top, 8)
            }
            HStack(spacing: 10) {
                DlgButton(label: L("إلغاء", "Cancel"), primary: false, action: onCancel).frame(width: 130)
                Button(action: onConfirm) {
                    Text(confirm).font(Fonts.sans(15, .bold)).foregroundColor(.white).lineLimit(1)
                        .frame(maxWidth: .infinity).frame(height: 46)
                        .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Palette.danger))
                        .contentShape(Rectangle())
                }
                .buttonStyle(PressScale())
            }
            .padding(.top, 20)
        }
        .padding(24)
        .frame(width: 420)
        .background(shape.fill(Dlg.card))
        .overlay(shape.stroke(Dlg.border, lineWidth: 1))
        .shadow(color: .black.opacity(0.2), radius: 18, y: 8)
        .environment(\.layoutDirection, I18n.english ? .leftToRight : .rightToLeft)
    }
}

// ---------------------------------------------------------------- شريط الاستماع

/// شريط الاستماع أسفل الصفحة. ترتيبه من اليسار إلى اليمين في اللغتين (الرجوع يسارًا والتقديم يمينًا).
struct AudioPlayerBar: View {
    let docId: String
    let rec: AudioRec
    @ObservedObject var audio = AudioNotes.shared

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: 20, style: .continuous)
        HStack(spacing: 6) {
            key({ audio.seekBy(-10) }) { seekLabel("−10") }
            key({ audio.togglePause() }) {
                PhIcon(audio.isPaused ? "ph_play" : "ph_pause", Palette.goldDeep, 18, audio.isPaused ? L("متابعة", "Resume") : L("إيقاف مؤقت", "Pause"))
            }
            key({ audio.seekBy(10) }) { seekLabel("+10") }
            HStack(spacing: 0) {
                Text(mmss(Int64(audio.position * 1000))).font(Fonts.sans(14, .bold)).foregroundColor(Palette.barFg).monospacedDigit()
                Text(" / " + mmss(rec.durationMs)).font(Fonts.sans(14)).foregroundColor(Palette.barMuted).monospacedDigit()
            }
            .padding(.horizontal, 6)
            key({ audio.stopPlayback() }) { PhIcon("ph_close", Palette.barFg, 18, L("إيقاف الاستماع", "Stop listening")) }
        }
        .padding(.horizontal, 4).frame(height: Chrome.bar)
        .background(shape.fill(Palette.barBg))
        .overlay(shape.stroke(Palette.barLine, lineWidth: 1))
        .shadow(color: .black.opacity(0.16), radius: 8, y: 3)
        .environment(\.layoutDirection, .leftToRight)
    }

    private func seekLabel(_ t: String) -> some View {
        Text(t).font(Fonts.sans(13, .bold)).foregroundColor(Palette.barFg).lineLimit(1)
    }

    private func key<C: View>(_ action: @escaping () -> Void, @ViewBuilder _ content: () -> C) -> some View {
        Button(action: action) {
            content().frame(width: Chrome.chip, height: Chrome.chip)
                .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(recSoft))
                .contentShape(Rectangle())
        }
        .buttonStyle(PressScale())
    }
}
