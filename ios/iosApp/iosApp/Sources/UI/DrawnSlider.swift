import SwiftUI

/// شريط منزلق مرسوم بـ SwiftUI بدل Slider النظام (UISlider).
/// Slider النظام مبني على UIKit فلا يُرسم داخل حركة نوافذ الشريط (EdgeFold): يظهر مكانه مربع أصفر عليه 🚫.
/// هذا الشريط يُرسم داخل الحركة كما يُرسم DrawnSwitch، وبنفس شكل وسلوك الشريط الأصلي (سحب ونقر وخطوة).
/// السحب من المقبض وحده (فيبقى تمرير الصفحة ممكنًا من فوق المسار)، والنقر على المسار ينقل القيمة.
struct DrawnSlider: View {
    @Binding var value: Double
    var range: ClosedRange<Double> = 0...1
    var step: Double? = nil
    var tint: Color = Palette.navy
    /// قيمة تُقرأ في VoiceOver بدل النسبة من المدى.
    var spoken: String? = nil

    private let thumb: CGFloat = 28
    /// مساحة لمس المقبض أوسع من رسمه.
    private let grip: CGFloat = 44
    private let trackH: CGFloat = 4

    /// مكان المقبض عند بدء السحب (لا يقفز إلى مكان الإصبع).
    @State private var dragStart: CGFloat? = nil

    private func snapped(_ v: Double) -> Double {
        var x = min(max(v, range.lowerBound), range.upperBound)
        if let s = step, s > 0 {
            x = range.lowerBound + ((x - range.lowerBound) / s).rounded() * s
            x = min(max(x, range.lowerBound), range.upperBound)
        }
        return x
    }

    private func set(_ v: Double) {
        let v = snapped(v)
        if v != value { value = v }
    }

    /// خطوة VoiceOver: خطوة الشريط إن كانت له، وإلا عُشر المدى.
    private var a11yStep: Double {
        if let s = step, s > 0 { return s }
        return (range.upperBound - range.lowerBound) / 10
    }

    private var a11yValue: String {
        let total = range.upperBound - range.lowerBound
        if let s = step, s >= 1 { return String(Int(value.rounded())) }
        let f = total > 0 ? (value - range.lowerBound) / total : 0
        return "\(Int((f * 100).rounded()))%"
    }

    var body: some View {
        GeometryReader { g in
            let span = max(1, g.size.width - thumb)
            let total = range.upperBound - range.lowerBound
            let frac = total > 0 ? CGFloat((min(max(value, range.lowerBound), range.upperBound) - range.lowerBound) / total) : 0
            let x = frac * span
            ZStack(alignment: .leading) {
                // المسار: نقرة تنقل القيمة إلى مكانها (النقر لا يمنع تمرير الصفحة)
                ZStack(alignment: .leading) {
                    Capsule().fill(Palette.divider).frame(height: trackH)
                        .padding(.horizontal, thumb / 2)
                    Capsule().fill(tint).frame(width: x + thumb / 2, height: trackH)
                }
                .frame(width: g.size.width, height: g.size.height)
                .contentShape(Rectangle())
                .gesture(SpatialTapGesture().onEnded { t in
                    guard total > 0 else { return }
                    let f = min(max(Double((t.location.x - thumb / 2) / span), 0), 1)
                    set(range.lowerBound + f * total)
                })
                // المقبض: السحب منه فقط
                Circle().fill(Color.white)
                    .frame(width: thumb, height: thumb)
                    .shadow(color: .black.opacity(0.22), radius: 2, y: 1)
                    .overlay(Circle().stroke(Color.black.opacity(0.06), lineWidth: 0.5))
                    .frame(width: grip, height: max(grip, g.size.height))
                    .contentShape(Rectangle())
                    .offset(x: x - (grip - thumb) / 2)
                    .gesture(
                        DragGesture(minimumDistance: 0)
                            .onChanged { d in
                                guard total > 0 else { return }
                                let start = dragStart ?? x
                                if dragStart == nil { dragStart = x }
                                let f = min(max(Double((start + d.translation.width) / span), 0), 1)
                                set(range.lowerBound + f * total)
                            }
                            .onEnded { _ in dragStart = nil }
                    )
            }
            .frame(width: g.size.width, height: g.size.height)
        }
        .frame(height: 32)
        .environment(\.layoutDirection, .leftToRight)
        .accessibilityElement()
        .accessibilityValue(spoken ?? a11yValue)
        .accessibilityAdjustableAction { dir in
            switch dir {
            case .increment: set(value + a11yStep)
            case .decrement: set(value - a11yStep)
            @unknown default: break
            }
        }
    }
}
