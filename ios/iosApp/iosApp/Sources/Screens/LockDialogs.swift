import SwiftUI
import LocalAuthentication

/// ألوان نوافذ القفل (LockColors في أندرويد).
enum LockColors {
    private static var L: Bool { ThemeState.light }
    static var accent: Color { L ? Color(hex: 0xFF1265DB) : Color(hex: 0xFF4D8EF5) }
    static var soft: Color { L ? Color(hex: 0xFFE3ECFB) : Color(hex: 0xFF12264A) }
    static var deep: Color { L ? Color(hex: 0xFF0E52B4) : Color(hex: 0xFF7FB0FF) }
    static var ok: Color { L ? Color(hex: 0xFF1E8E5A) : Color(hex: 0xFF4CC38A) }
}

/// اهتزاز أفقي: t يزيد 1 مع كل خطأ.
struct ShakeEffect: GeometryEffect {
    var t: CGFloat
    var amount: CGFloat = 10
    var animatableData: CGFloat {
        get { t }
        set { t = newValue }
    }
    func effectValue(size: CGSize) -> ProjectionTransform {
        let f = t - t.rounded(.down)
        return ProjectionTransform(CGAffineTransform(translationX: amount * (1 - f) * sin(f * .pi * 6), y: 0))
    }
}

/// إطار نوافذ القفل: مربع القفل والعنوان، ثم المحتوى، ثم الزران.
private struct LockShell<Content: View>: View {
    let title: String
    let subtitle: String
    let confirm: String
    let confirmEnabled: Bool
    let onConfirm: () -> Void
    let onCancel: () -> Void
    @ViewBuilder let content: () -> Content

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .top, spacing: 14) {
                PhIcon("ph_lock", LockColors.deep, 22)
                    .frame(width: 44, height: 44)
                    .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(LockColors.soft))
                VStack(alignment: .leading, spacing: 3) {
                    Text(title).font(Fonts.sans(19, .heavy)).foregroundColor(Dlg.text).lineLimit(2)
                    Text(subtitle).font(Fonts.sans(12.5)).foregroundColor(Dlg.sub).lineSpacing(3)
                        .fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 0)
            }
            content()
            HStack(spacing: 10) {
                DlgButton(label: confirm, enabled: confirmEnabled, action: onConfirm)
                DlgButton(label: L("إلغاء", "Cancel"), primary: false, action: onCancel)
            }
            .padding(.top, 20)
        }
        .padding(22)
        .frame(maxWidth: 440)
        .background(RoundedRectangle(cornerRadius: 24, style: .continuous).fill(Dlg.card))
        .overlay(RoundedRectangle(cornerRadius: 24, style: .continuous).stroke(Dlg.border, lineWidth: 1))
        .shadow(color: .black.opacity(0.18), radius: 18, y: 6)
    }
}

private struct FieldLabel: View {
    let text: String
    var body: some View {
        Text(text).font(Fonts.sans(12, .bold)).foregroundColor(Dlg.sub)
            .padding(.leading, 2).padding(.top, 16).padding(.bottom, 6)
    }
}

/// حقل الرمز: نقاط بدل الأرقام، وزر العين لإظهارها.
private struct PinDots: View {
    @Binding var value: String
    var error = false
    var shakes: CGFloat = 0
    var focus: FocusState<Int?>.Binding
    let tag: Int
    var onDone: () -> Void = {}
    @State private var show = false

    var body: some View {
        let focused = focus.wrappedValue == tag
        let border = error ? Dlg.danger : focused ? Dlg.primary : Dlg.border
        HStack(spacing: 0) {
            ZStack(alignment: .leading) {
                // الحقل الحقيقي مخفي: يأخذ اللمس ولوحة الأرقام
                TextField("", text: $value)
                    .keyboardType(.numberPad)
                    .textContentType(.oneTimeCode)
                    .foregroundColor(.clear).tint(.clear)
                    .focused(focus, equals: tag)
                    .onSubmit(onDone)
                    .onChange(of: value) { _, v in
                        let d = String(v.filter { $0.isASCII && $0.isNumber }.prefix(8))
                        if d != v { value = d }
                    }
                Group {
                    if show {
                        Text(value).font(Fonts.sans(18, .bold)).foregroundColor(Dlg.text).kerning(4)
                    } else {
                        HStack(spacing: 10) {
                            ForEach(0..<8, id: \.self) { k in
                                let filled = k < value.count
                                Circle().fill(filled ? Dlg.text : Color.clear)
                                    .overlay(Circle().stroke(filled ? Dlg.text : Dlg.border, lineWidth: 1.5))
                                    .frame(width: 12, height: 12)
                                    .scaleEffect(filled ? 1 : 0.86)
                                    .animation(Motion.std(0.12), value: filled)
                            }
                        }
                    }
                }
                .allowsHitTesting(false)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(Rectangle())
            .onTapGesture { focus.wrappedValue = tag }
            Button { show.toggle() } label: {
                PhIcon("ph_eye", show ? Dlg.primary : Dlg.sub, 20, L("إظهار الرمز", "Show PIN"))
                    .frame(width: 38, height: 38).contentShape(Circle())
            }
            .buttonStyle(PressScale())
        }
        .padding(.leading, 14).padding(.trailing, 6)
        .frame(height: 50)
        .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Dlg.field))
        .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).stroke(border, lineWidth: 1.5))
        .modifier(ShakeEffect(t: shakes))
    }
}

// ---------------------------------------------------------------- تعيين الرمز

/// تعيين رمز القفل (أو تغييره بعد التحقق). docId غير فارغ: يُقفل المستند بعد الحفظ.
struct SetPinDialog: View {
    @EnvironmentObject var app: AppController
    let docId: String
    @State private var p1 = ""
    @State private var p2 = ""
    @FocusState private var focus: Int?
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let ok = (4...8).contains(p1.count) && p1 == p2
        let mismatch = !p2.isEmpty && p2.count >= p1.count && p1 != p2
        LockShell(
            title: app.hasPin() && docId.isEmpty ? L("رمز قفل جديد", "New lock PIN") : L("تعيين رمز القفل", "Set a lock PIN"),
            subtitle: L("من 4 إلى 8 أرقام. رمز واحد لكل المستندات المقفلة، ويمكن استعمال Face ID أو Touch ID أيضًا.",
                        "4–8 digits. One PIN for all locked documents; Face ID or Touch ID work too."),
            confirm: docId.isEmpty ? L("حفظ", "Save") : L("حفظ وقفل", "Save and lock"),
            confirmEnabled: ok,
            onConfirm: save,
            onCancel: { dismiss() }
        ) {
            FieldLabel(text: L("الرمز", "PIN"))
            PinDots(value: $p1, focus: $focus, tag: 1) { focus = 2 }
            FieldLabel(text: L("أعد كتابة الرمز", "Repeat PIN"))
            PinDots(value: $p2, error: mismatch, focus: $focus, tag: 2, onDone: save)
            HStack {
                Text(p1.isEmpty ? L("4 إلى 8 أرقام", "4–8 digits") : L("\(p1.count) أرقام", "\(p1.count) digits"))
                    .font(Fonts.sans(12)).foregroundColor(Dlg.sub)
                Spacer()
                if ok {
                    Text(L("✓ الرمزان متطابقان", "✓ PINs match")).font(Fonts.sans(12, .bold)).foregroundColor(LockColors.ok)
                } else if mismatch {
                    Text(L("الرمزان غير متطابقين", "PINs don’t match")).font(Fonts.sans(12, .bold)).foregroundColor(Dlg.danger)
                }
            }
            .padding(.top, 8).padding(.horizontal, 2)
        }
        .onAppear {
            if let d = SetPinDialog.demo { SetPinDialog.demo = nil; p1 = d.0; p2 = d.1; return }
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.3) { focus = 1 }
        }
    }

    /// للقطات: الرمزان مكتوبان مسبقًا.
    static var demo: (String, String)? = nil

    private func save() {
        guard (4...8).contains(p1.count), p1 == p2 else { return }
        let changing = app.hasPin() && docId.isEmpty
        app.setPin(p1)
        dismiss()
        if !docId.isEmpty {
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.3) { app.toggleLock(docId) }
        } else {
            app.say(.done, changing ? L("تم تغيير الرمز", "PIN changed") : L("حُفظ الرمز", "PIN saved"))
        }
    }
}

// ---------------------------------------------------------------- الفتح

enum BioState { case ready, scanning, success, error }

/// فتح مستند مقفل (أو إلغاء قفله، أو التحقق قبل تغيير الرمز): البصمة أو الوجه، أو الرمز.
struct UnlockDialog: View {
    @EnvironmentObject var app: AppController
    let prompt: AppController.PinPrompt
    @State private var pin = ""
    @State private var wrong = false
    @State private var shakes: CGFloat = 0
    @State private var state: BioState = .ready
    @State private var note: String? = nil
    @State private var errorTick = 0
    @State private var answered = false
    @FocusState private var focus: Int?
    @Environment(\.dismiss) private var dismiss

    /// للقطات: يظهر حساس الوجه في المحاكي (لا Face ID فيه) بالحالة المعطاة.
    static var demoBio: BioState? = nil

    private let ctx = LAContext()
    private var canBio: Bool {
        if UnlockDialog.demoBio != nil || demoBioShown { return true }
        var e: NSError?
        return ctx.canEvaluatePolicy(.deviceOwnerAuthenticationWithBiometrics, error: &e)
    }
    private var face: Bool {
        if UnlockDialog.demoBio != nil || demoBioShown { return true }
        var e: NSError?
        _ = ctx.canEvaluatePolicy(.deviceOwnerAuthenticationWithBiometrics, error: &e)
        return ctx.biometryType != .touchID
    }

    var body: some View {
        let name = prompt.docId.flatMap { app.entry($0)?.name } ?? ""
        let title: String = {
            switch prompt.purpose {
            case .change: return L("الرمز الحالي", "Current PIN")
            case .remove: return L("إلغاء قفل «\(name)»", "Remove the lock from “\(name)”")
            case .open: return L("«\(name)» مقفل", "“\(name)” is locked")
            case .other: return prompt.reason
            }
        }()
        let subtitle: String = {
            if prompt.purpose == .change { return L("تحقق من نفسك قبل تعيين رمز جديد", "Confirm it’s you before setting a new PIN") }
            if !canBio { return L("اكتب رمز القفل للمتابعة", "Enter your PIN to continue") }
            return face ? L("استعمل Face ID أو اكتب رمز القفل", "Use Face ID or enter your PIN")
                        : L("استعمل بصمتك أو اكتب رمز القفل", "Use your fingerprint or enter your PIN")
        }()
        LockShell(title: title, subtitle: subtitle,
                  confirm: prompt.purpose == .open ? L("فتح", "Open") : L("متابعة", "Continue"),
                  confirmEnabled: pin.count >= 4, onConfirm: tryPin, onCancel: cancel) {
            if canBio {
                BioSensor(state: state, face: face, errorTick: errorTick) {
                    if state == .ready || state == .error { bio() }
                }
                .frame(maxWidth: .infinity)
                .padding(.top, 26).padding(.bottom, 20)
                let lines = texts
                Text(lines.0).font(Fonts.sans(13.5, .bold)).foregroundColor(Dlg.text)
                    .frame(maxWidth: .infinity).multilineTextAlignment(.center)
                Text(lines.1).font(Fonts.sans(12)).foregroundColor(Dlg.sub)
                    .frame(maxWidth: .infinity).multilineTextAlignment(.center).padding(.top, 3)
                HStack(spacing: 10) {
                    Rectangle().fill(Dlg.border).frame(height: 1)
                    Text(L("أو اكتب الرمز", "or enter your PIN")).font(Fonts.sans(12)).foregroundColor(Dlg.sub).fixedSize()
                    Rectangle().fill(Dlg.border).frame(height: 1)
                }
                .padding(.top, 16).padding(.bottom, 8)
            } else {
                FieldLabel(text: L("الرمز", "PIN"))
            }
            PinDots(value: $pin, error: wrong, shakes: shakes, focus: $focus, tag: 1, onDone: tryPin)
                .onChange(of: pin) { _, _ in wrong = false }
            if wrong {
                Text(L("الرمز غير صحيح", "Wrong PIN")).font(Fonts.sans(12.5, .bold)).foregroundColor(Dlg.danger)
                    .padding(.top, 8).padding(.leading, 2)
            }
        }
        .onAppear {
            if let d = UnlockDialog.demoBio { demoBioShown = true; state = d; UnlockDialog.demoBio = nil; return }
            if canBio { DispatchQueue.main.asyncAfter(deadline: .now() + 0.25) { bio() } }
            else { DispatchQueue.main.asyncAfter(deadline: .now() + 0.3) { focus = 1 } }
        }
        // إغلاق النافذة من خارجها = إلغاء، فلا يبقى الطلب معلّقًا
        .onDisappear { finish(false) }
    }

    @State private var demoBioShown = false

    private var texts: (String, String) {
        switch state {
        case .success: return (L("تم التحقق", "Verified"), L("جارٍ الفتح…", "Opening…"))
        case .error: return (L("حاول مرة أخرى", "Try again"),
                             face ? L("لم يُتعرف على الوجه", "Face not recognized") : L("لم يُتعرف على البصمة", "Fingerprint not recognized"))
        case .scanning: return (face ? L("انظر إلى الشاشة", "Look at the screen") : L("ضع إصبعك على حساس البصمة", "Touch the fingerprint sensor"),
                                face ? L("أمسك الجهاز أمام وجهك", "Hold your device in front of your face") : L("الحساس في زر الجهاز العلوي", "The sensor is in the top button"))
        case .ready: return (face ? L("اضغط الدائرة لاستعمال Face ID", "Tap the circle to use Face ID") : L("اضغط الدائرة لاستعمال البصمة", "Tap the circle to use your fingerprint"),
                             note ?? L("أو اكتب الرمز في الأسفل", "Or enter your PIN below"))
        }
    }

    private func bio() {
        guard !answered, !demoBioShown else { return }
        note = nil
        withAnimation(Motion.enter) { state = .scanning }
        let c = LAContext()
        c.localizedFallbackTitle = L("استعمال الرمز", "Use PIN")
        let reason = prompt.purpose == .change ? L("تغيير رمز القفل", "Change the lock PIN") : prompt.reason
        c.evaluatePolicy(.deviceOwnerAuthenticationWithBiometrics, localizedReason: reason) { ok, err in
            DispatchQueue.main.async {
                if ok {
                    withAnimation(Motion.enter) { state = .success }
                    DispatchQueue.main.asyncAfter(deadline: .now() + 0.55) { grant() }
                    return
                }
                let code = (err as? LAError)?.code
                switch code {
                case .userFallback:
                    withAnimation(Motion.enter) { state = .ready }
                    focus = 1
                case .userCancel, .systemCancel, .appCancel, .none:
                    withAnimation(Motion.enter) { state = .ready }
                case .authenticationFailed:
                    withAnimation(Motion.enter) { state = .error }
                    errorTick += 1
                    DispatchQueue.main.asyncAfter(deadline: .now() + 1.2) { if state == .error { withAnimation(Motion.enter) { state = .ready } } }
                default:
                    withAnimation(Motion.enter) { state = .ready }
                    note = err?.localizedDescription
                }
            }
        }
    }

    private func tryPin() {
        guard pin.count >= 4 else { return }
        if app.checkPin(pin) {
            focus = nil
            withAnimation(Motion.enter) { state = .success }
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { grant() }
        } else {
            wrong = true
            withAnimation(.linear(duration: 0.32)) { shakes += 1 }
        }
    }

    private func grant() {
        guard !answered else { return }
        answered = true
        dismiss()
        prompt.done(true)
    }

    private func cancel() {
        finish(false)
        dismiss()
    }

    private func finish(_ ok: Bool) {
        guard !answered else { return }
        answered = true
        prompt.done(ok)
    }
}

/// دائرة البصمة أو الوجه المتحركة: نبض الحلقات، وخط المسح، و✓ عند النجاح، واهتزاز عند الخطأ.
private struct BioSensor: View {
    let state: BioState
    let face: Bool
    let errorTick: Int
    let onTap: () -> Void
    @State private var start = Date()

    var body: some View {
        let tint: Color = state == .success ? LockColors.ok : state == .error ? Dlg.danger : LockColors.accent
        let fill: Color = state == .success ? LockColors.ok.opacity(0.16) : state == .error ? Dlg.danger.opacity(0.14) : LockColors.soft
        let active = state == .scanning || state == .ready
        TimelineView(.animation(paused: !active)) { tl in
            let t = tl.date.timeIntervalSince(start)
            let pulse = CGFloat(t.truncatingRemainder(dividingBy: 1.6) / 1.6)
            let raw = CGFloat(t.truncatingRemainder(dividingBy: 2.6) / 1.3)
            let scan = raw <= 1 ? raw : 2 - raw
            ZStack {
                Circle().stroke(tint.opacity(0.35), lineWidth: 2).frame(width: 140, height: 140)
                Circle().stroke(tint.opacity(0.15), lineWidth: 2).frame(width: 164, height: 164)
                if active {
                    Circle().stroke(tint.opacity(0.45 * (1 - pulse)), lineWidth: 3)
                        .frame(width: 120 + pulse * 44, height: 120 + pulse * 44)
                }
                Button(action: onTap) {
                    ZStack {
                        Circle().fill(fill)
                        if state == .success {
                            Image(systemName: "checkmark").font(.system(size: 46, weight: .bold)).foregroundColor(tint)
                                .transition(.scale.combined(with: .opacity))
                        } else {
                            Image(systemName: face ? "faceid" : "touchid").font(.system(size: 56, weight: .regular)).foregroundColor(tint)
                                .accessibilityLabel(face ? "Face ID" : L("البصمة", "Fingerprint"))
                        }
                        if state == .scanning {
                            RoundedRectangle(cornerRadius: 2).fill(tint).frame(height: 3)
                                .background(RoundedRectangle(cornerRadius: 4).fill(tint.opacity(0.25)).frame(height: 9))
                                .padding(.horizontal, 20)
                                .offset(y: (scan - 0.5) * 70)
                        }
                    }
                    .frame(width: 120, height: 120)
                    .clipShape(Circle())
                }
                .buttonStyle(PressScale())
            }
            .frame(width: 170, height: 170)
        }
        .modifier(ShakeEffect(t: CGFloat(errorTick)))
        .animation(.linear(duration: 0.3), value: errorTick)
        .animation(Motion.enter, value: state)
    }
}
