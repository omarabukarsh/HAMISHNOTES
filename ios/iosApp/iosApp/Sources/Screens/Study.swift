import SwiftUI
import AuthenticationServices

/// أزرار مؤقت الدراسة: تشغيل، ثم إيقاف مؤقت / متابعة، وإنهاء.
struct PomodoroControl: View {
    @EnvironmentObject var app: AppController
    var showStartLabel = true

    var body: some View {
        HStack(spacing: 0) {
            if app.pomoPhase == 0 {
                Button { app.startPomodoro() } label: {
                    HStack(spacing: 6) {
                        PhIcon("ph_timer", Palette.navy, 20, L("تشغيل مؤقت الدراسة", "Start study timer"))
                        if showStartLabel { Text(L("مؤقت \(app.studyMin) د", "Timer \(app.studyMin) min")).font(Fonts.sans(13)).foregroundColor(Palette.navy) }
                    }
                    .padding(10)
                }
            } else {
                let left = app.pomoLeftMs / 1000
                let study = app.pomoPhase == 1
                Text((study ? L("دراسة ", "Study ") : L("راحة ", "Break ")) + String(format: "%02d:%02d", left / 60, left % 60))
                    .font(Fonts.sans(14, .bold))
                    .foregroundColor(app.pomoPaused ? Palette.textSecondary : study ? Palette.navy : Palette.goldDeep)
                    .monospacedDigit()
                    .padding(.horizontal, 6)
                Button { if app.pomoPaused { app.resumePomodoro() } else { app.pausePomodoro() } } label: {
                    PhIcon(app.pomoPaused ? "ph_play" : "ph_pause", Palette.navy, 18, app.pomoPaused ? L("متابعة المؤقت", "Resume timer") : L("إيقاف مؤقت", "Pause")).padding(8)
                }
                Button { app.stopPomodoro() } label: { PhIcon("ph_stop", Palette.textSecondary, 18, L("إنهاء المؤقت", "Stop timer")).padding(8) }
            }
        }
    }
}

// ---------------------------------------------------------------- الإحصاءات

/// اللهب الصغير (نفس رسم أندرويد).
struct FlameShape: Shape {
    func path(in r: CGRect) -> Path {
        let k = r.width / 24
        var p = Path()
        p.move(to: CGPoint(x: 12 * k, y: 2 * k))
        p.addCurve(to: CGPoint(x: 18 * k, y: 13.5 * k), control1: CGPoint(x: 12 * k, y: 2 * k), control2: CGPoint(x: 18 * k, y: 7 * k))
        p.addArc(center: CGPoint(x: 12 * k, y: 13.5 * k), radius: 6 * k, startAngle: .degrees(0), endAngle: .degrees(180), clockwise: false)
        p.addCurve(to: CGPoint(x: 8.4 * k, y: 8.2 * k), control1: CGPoint(x: 6 * k, y: 11 * k), control2: CGPoint(x: 7.2 * k, y: 9.4 * k))
        p.addCurve(to: CGPoint(x: 10.4 * k, y: 10.8 * k), control1: CGPoint(x: 8.6 * k, y: 9.8 * k), control2: CGPoint(x: 9.4 * k, y: 10.8 * k))
        p.addCurve(to: CGPoint(x: 12 * k, y: 2 * k), control1: CGPoint(x: 10.4 * k, y: 7.4 * k), control2: CGPoint(x: 11.6 * k, y: 5 * k))
        p.closeSubpath()
        return p
    }
}

/// الهدف اليومي بأي عدد من الساعات والدقائق (نفس GoalDialog في أندرويد).
struct GoalSheet: View {
    @EnvironmentObject var app: AppController
    @State private var hours = ""
    @State private var minutes = ""
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        let total = (Int(hours) ?? 0) * 60 + (Int(minutes) ?? 0)
        let ok = (5...1440).contains(total)
        AlertDialogCard(title: L("الهدف اليومي", "Daily goal"), width: 380) {
            VStack(alignment: .leading, spacing: 8) {
                HStack(spacing: 10) {
                    OutlinedField(label: L("ساعات", "Hours"), text: Binding(get: { hours }, set: { hours = String($0.filter { $0.isNumber }.prefix(2)) }))
                        .keyboardType(.numberPad)
                    OutlinedField(label: L("دقائق", "Minutes"), text: Binding(get: { minutes }, set: { minutes = String($0.filter { $0.isNumber }.prefix(2)) }), autoFocus: false)
                        .keyboardType(.numberPad)
                }
                Text(ok ? L("الهدف: \(formatReading(Int64(total) * 60_000)) يوميًا", "Goal: \(formatReading(Int64(total) * 60_000)) a day")
                        : L("اختر بين 5 دقائق و24 ساعة", "Choose between 5 minutes and 24 hours"))
                    .font(Fonts.sans(13)).foregroundColor(Palette.textSecondary)
            }
        } buttons: {
            DialogButton(label: L("إلغاء", "Cancel"), color: Palette.textSecondary) { dismiss() }
            DialogButton(label: L("حفظ", "Save"), color: Palette.goldDeep, bold: true, enabled: ok) { app.setGoal(total); dismiss() }
        }
        .onAppear { hours = "\(app.goalMinutes / 60)"; minutes = "\(app.goalMinutes % 60)" }
    }
}

// ---------------------------------------------------------------- تسجيل الدخول

/// أول فتح للتطبيق: تسجيل الدخول (يمكن تخطيه)، بنفس تصميم SignInScreen في أندرويد.
/// «المتابعة باستخدام Google» كما في أندرويد، و«المتابعة باستخدام Apple» (شرط App Store مع Google).
struct SignInScreen: View {
    @EnvironmentObject var app: AppController
    @State private var busy = false
    @State private var error: String? = nil
    @State private var appleNonce: String? = nil

    /// Apple يرسل البريد مرة واحدة فقط (أول دخول)؛ بعدها نقرؤه من رمز الهوية نفسه.
    static func appleEmail(_ token: Data?) -> String? {
        guard let t = token.flatMap({ String(data: $0, encoding: .utf8) }) else { return nil }
        let parts = t.split(separator: ".")
        guard parts.count >= 2 else { return nil }
        var p = String(parts[1]).replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
        while p.count % 4 != 0 { p += "=" }
        guard let d = Data(base64Encoded: p), let c = try? JSONSerialization.jsonObject(with: d) as? [String: Any] else { return nil }
        return c["email"] as? String
    }

    var body: some View {
        ZStack(alignment: .bottom) {
            Lib.bg.ignoresSafeArea()
            VStack(spacing: 0) {
                ZStack {
                    RoundedRectangle(cornerRadius: 28, style: .continuous).fill(Color(hex: 0xFFFFFDF7))
                        .overlay(RoundedRectangle(cornerRadius: 28, style: .continuous).stroke(Lib.line, lineWidth: 1))
                        .shadow(color: Lib.text.opacity(0.25), radius: 14, y: 4)
                    AppLogo(size: 96, corner: 22)
                }
                .frame(width: 112, height: 112)
                Spacer().frame(height: 22)
                UnderlinedTitle(text: L("Special notebook", "Special notebook"), size: 34)
                Spacer().frame(height: 16)
                Text(L("ملاحظاتك وملفات PDF وأدوات المذاكرة في مكان واحد.\nسجّل الدخول لربط حسابك، أو تخطَّ وابدأ مباشرة.",
                       "Your notes, PDFs and study tools in one place.\nSign in to link your account, or skip and start right away."))
                    .font(Fonts.sans(15)).foregroundColor(Lib.muted).multilineTextAlignment(.center).lineSpacing(7)
                Spacer().frame(height: 36)
                // زر Google مخفي حتى يُضاف معرّف عميل iOS (سر GOOGLE_IOS_CLIENT_ID)
                if GoogleAuth.shared.configured {
                Button {
                    busy = true
                    error = nil
                    Task { @MainActor in
                        switch await GoogleAuth.shared.signIn() {
                        case .success(let r): await app.signInCloud(provider: "google", idToken: r.2, nonce: nil, email: r.0, name: r.1)
                        case .failure(let f): if f != .cancelled { error = GoogleAuth.message(f) }
                        }
                        busy = false
                    }
                } label: {
                    HStack(spacing: 12) {
                        Image("ic_google").resizable().frame(width: 20, height: 20)
                        Text(busy ? L("جارٍ الدخول…", "Signing in…") : L("المتابعة باستخدام Google", "Continue with Google"))
                            .font(Fonts.sans(16, .bold)).foregroundColor(Color(hex: 0xFF1E2A44))
                    }
                    .frame(maxWidth: .infinity).padding(.vertical, 15)
                    .background(Capsule().fill(Color.white))
                    .overlay(Capsule().stroke(Color(hex: 0xFFDADCE0), lineWidth: 1))
                    .shadow(color: .black.opacity(0.12), radius: 2, y: 1)
                }
                .disabled(busy)
                if let e = error {
                    Text(e).font(Fonts.sans(13)).foregroundColor(Lib.exam).multilineTextAlignment(.center).padding(.top, 12)
                }
                Spacer().frame(height: 12)
                }
                if Cloud.appleOn {
                SignInWithAppleButton(.continue) { req in
                    req.requestedScopes = [.fullName, .email]
                    // رمز عشوائي يربط رمز الهوية بهذا الطلب؛ Supabase يتحقق منه
                    let n = Cloud.makeNonce()
                    appleNonce = n.raw
                    req.nonce = n.hashed
                } onCompletion: { r in
                    if case .success(let auth) = r, let cred = auth.credential as? ASAuthorizationAppleIDCredential {
                        let name = [cred.fullName?.givenName, cred.fullName?.familyName].compactMap { $0 }.joined(separator: " ")
                        let email = cred.email ?? Self.appleEmail(cred.identityToken) ?? UserDefaults.standard.string(forKey: "account_email")
                        let token = cred.identityToken.flatMap { String(data: $0, encoding: .utf8) }
                        let nonce = appleNonce
                        busy = true
                        Task { @MainActor in
                            if let t = token {
                                await app.signInCloud(provider: "apple", idToken: t, nonce: nonce, email: email, name: name.isEmpty ? nil : name)
                            } else {
                                app.setAccount(email: email ?? L("حساب Apple", "Apple account"), name: name.isEmpty ? nil : name)
                            }
                            busy = false
                        }
                    } else if case .failure = r {
                        app.say(.error, L("تعذر تسجيل الدخول", "Sign-in failed"))
                    }
                }
                .signInWithAppleButtonStyle(.whiteOutline)
                .frame(height: 52)
                .clipShape(Capsule())
                .shadow(color: .black.opacity(0.12), radius: 2, y: 1)
                Spacer().frame(height: 18)
                }
                Button { app.skipLogin() } label: {
                    Text(L("ليس الآن", "Not now")).font(Fonts.sans(15, .bold)).foregroundColor(Lib.muted)
                        .padding(.horizontal, 24).padding(.vertical, 10)
                }
            }
            .frame(maxWidth: 420)
            .padding(.horizontal, 28)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            Text(L("ملاحظاتك تبقى على جهازك. نستخدم اسمك وبريدك فقط.", "Your notes stay on your device. We only use your name and email."))
                .font(Fonts.sans(12)).foregroundColor(Lib.muted).multilineTextAlignment(.center)
                .padding(.horizontal, 28).padding(.vertical, 20)
        }
    }
}
