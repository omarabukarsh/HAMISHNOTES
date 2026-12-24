import SwiftUI

/// يشغّل المحرك لنافذة الترجمة: ينتظر توقف الكتابة قليلًا، ويلغي ما فات أوانه.
@MainActor final class TranslateModel: ObservableObject {
    enum Status: Equatable { case idle, downloading, working, failed(String) }

    @Published private(set) var state: TranslateState
    @Published private(set) var status: Status = .idle
    /// لغة النص، أو nil إن لم تُعرف بعد.
    @Published private(set) var from: String?
    @Published private(set) var to: String
    /// اختار المستخدم لغة النص بنفسه.
    private var fromPicked = false
    private var job: Task<Void, Never>?

    init(_ text: String) {
        let t = TranslateText.paragraphs(text)
        state = TranslateState(t)
        let f = TranslateLang.detect(t)
        from = f
        to = TranslateLang.target(chosen: AppController.shared.translateTo, source: f)
        run(after: 0)
    }

    func editSource(_ s: String) {
        guard s != state.source else { return }
        state.editSource(s)
        sourceChanged()
    }

    func restore() {
        state.restore()
        sourceChanged()
    }

    private func sourceChanged() {
        if !fromPicked { from = TranslateLang.detect(state.source) ?? from }
        if state.wantsAuto { run(after: 0.7) }
    }

    func editResult(_ s: String) {
        guard s != state.result else { return }
        state.editResult(s)
        job?.cancel()
        status = .idle
    }

    func again() { state.again(); run(after: 0) }
    func setTo(_ l: String) { to = l; again() }
    func setFrom(_ l: String) { from = l; fromPicked = true; again() }

    private func run(after: Double) {
        job?.cancel()
        let text = state.source
        guard !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            status = .idle
            state.arrived("", for: text)
            return
        }
        guard let from else {
            status = .failed(L("لم تُعرف لغة النص. اخترها من الأعلى.", "Couldn't tell the text's language. Choose it above."))
            return
        }
        let to = to
        job = Task { [weak self] in
            if after > 0 { try? await Task.sleep(nanoseconds: UInt64(after * 1e9)) }
            guard !Task.isCancelled, let self else { return }
            self.status = TranslateEngine.ready(from, to) ? .working : .downloading
            do {
                let r = try await TranslateEngine.translate(text, from: from, to: to)
                guard !Task.isCancelled else { return }
                self.state.arrived(r, for: text)
                self.status = .idle
            } catch {
                guard !Task.isCancelled else { return }
                switch error as? TranslateError {
                case .download?: self.status = .failed(L("تعذر تنزيل حزمة اللغة. تحقق من الإنترنت ثم أعد المحاولة.", "Couldn't download the language pack. Check your connection and try again."))
                case .unavailable?: self.status = .failed(L("الترجمة غير متاحة في هذه النسخة", "Translation isn't available in this build"))
                default: self.status = .failed(L("تعذرت الترجمة. أعد المحاولة.", "Couldn't translate. Try again."))
                }
            }
        }
    }

    deinit { job?.cancel() }
}

/// نافذة الترجمة بشكل نوافذ التطبيق وحركتها: الأصل والترجمة قابلان للتعديل، والمستند لا يتغير.
struct TranslateWindow: View {
    let close: () -> Void
    @StateObject private var m: TranslateModel
    @EnvironmentObject private var app: AppController

    init(text: String, close: @escaping () -> Void) {
        self.close = close
        _m = StateObject(wrappedValue: TranslateModel(text))
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text(L("الترجمة", "Translation")).font(Fonts.sans(19, .bold)).foregroundColor(Dlg.text)
                Spacer()
                CloseButton(action: close)
            }
            HStack(spacing: 8) {
                LangPicker(code: m.from, hint: L("لغة النص", "Text language")) { m.setFrom($0) }
                Spacer(minLength: 0)
                if m.state.changed {
                    small("ph_undo", L("استعادة النص", "Restore text")) { m.restore() }.transition(.opacity)
                }
            }
            field(Binding(get: { m.state.source }, set: { m.editSource($0) }), m.from, "translate-source")
            HStack(spacing: 8) {
                LangPicker(code: m.to, hint: L("لغة الترجمة", "Translation language")) { l in
                    app.translateTo = l
                    m.setTo(l)
                }
                Spacer(minLength: 0)
                if m.state.offersAgain {
                    small("ph_translate", L("ترجم من جديد", "Translate again")) { m.again() }.transition(.opacity)
                }
            }
            field(Binding(get: { m.state.result }, set: { m.editResult($0) }), m.to, "translate-result")
                .overlay { statusView }
            HStack(spacing: 10) {
                DlgButton(label: L("إغلاق", "Close"), primary: false, action: close)
                DlgButton(label: L("نسخ الترجمة", "Copy translation"), enabled: !m.state.result.isEmpty) {
                    UIPasteboard.general.string = m.state.result
                    app.say(.done, L("تم نسخ الترجمة", "Translation copied"))
                    close()
                }
            }
        }
        .animation(Motion.std(0.2), value: m.state.changed)
        .animation(Motion.std(0.2), value: m.state.offersAgain)
        .padding(20)
        .frame(maxWidth: 560)
        .background(RoundedRectangle(cornerRadius: 24, style: .continuous).fill(Dlg.card))
        .overlay(RoundedRectangle(cornerRadius: 24, style: .continuous).stroke(Dlg.border, lineWidth: 1))
        .shadow(color: .black.opacity(0.18), radius: 24, y: 10)
        .environment(\.layoutDirection, I18n.english ? .leftToRight : .rightToLeft)
        .environment(\.colorScheme, ThemeState.light ? .light : .dark)
    }

    private func field(_ text: Binding<String>, _ lang: String?, _ id: String) -> some View {
        let rtl = lang.map { TranslateLang.rtl.contains($0) } ?? !I18n.english
        return TextEditor(text: text)
            .font(Fonts.sans(16)).foregroundColor(Dlg.text)
            .scrollContentBackground(.hidden)
            .multilineTextAlignment(.leading)
            .environment(\.layoutDirection, rtl ? .rightToLeft : .leftToRight)
            .padding(.horizontal, 10).padding(.vertical, 6)
            .frame(minHeight: 90, idealHeight: 170, maxHeight: 220)
            .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Dlg.field))
            .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).stroke(Dlg.border, lineWidth: 1))
            .accessibilityIdentifier(id)
    }

    @ViewBuilder private var statusView: some View {
        switch m.status {
        case .idle: EmptyView()
        case .failed(let why):
            VStack(spacing: 10) {
                Text(why).font(Fonts.sans(14)).foregroundColor(Dlg.sub).multilineTextAlignment(.center)
                small("ph_translate", L("إعادة المحاولة", "Try again")) { m.again() }
            }
            .padding(14).frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Dlg.field))
        case .downloading, .working:
            HStack(spacing: 8) {
                ProgressView().controlSize(.small)
                Text(m.status == .downloading ? L("تُنزَّل حزمة اللغة (مرة واحدة)…", "Downloading the language pack (once)…") : L("يترجم…", "Translating…"))
                    .font(Fonts.sans(13)).foregroundColor(Dlg.sub)
            }
            .padding(.horizontal, 12).padding(.vertical, 7)
            .background(Capsule().fill(Dlg.card)).overlay(Capsule().stroke(Dlg.border, lineWidth: 1))
            .allowsHitTesting(false)
        }
    }

    private func small(_ icon: String, _ label: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 6) {
                PhIcon(icon, Dlg.secondaryText, 15)
                Text(label).font(Fonts.sans(13, .bold)).foregroundColor(Dlg.secondaryText).lineLimit(1)
            }
            .padding(.horizontal, 12).padding(.vertical, 8)
            .background(Capsule().fill(Dlg.secondary))
        }
        .buttonStyle(PressScale())
    }
}

/// زر اللغة: يفتح قائمة لغات الترجمة بشكل قوائم التطبيق.
struct LangPicker: View {
    let code: String?
    var hint = ""
    let onPick: (String) -> Void

    var body: some View {
        ListPicker(title: code.map(TranslateLang.name) ?? hint, hint: hint, options: { TranslateLang.sorted().map { ($0, TranslateLang.name($0)) } },
                   selected: code, onPick: onPick)
    }
}

/// زر بالقيمة المختارة وسهم، وتحته قائمة الخيارات (تُمرَّر إن طالت).
struct ListPicker: View {
    let title: String
    var hint = ""
    let options: () -> [(String, String)]
    let selected: String?
    let onPick: (String) -> Void
    @State private var open = false
    @State private var query = ""

    /// القائمة الطويلة: المختار أولًا، ثم ما يطابق البحث.
    static func filter(_ all: [(String, String)], _ query: String, selected: String?) -> [(String, String)] {
        let q = query.trimmingCharacters(in: .whitespaces)
        if !q.isEmpty { return all.filter { $0.1.range(of: q, options: [.caseInsensitive, .diacriticInsensitive]) != nil } }
        return all.filter { $0.0 == selected } + all.filter { $0.0 != selected }
    }

    var body: some View {
        let all = options(), long = all.count > 12
        Button {
            if !open {
                query = ""
                // لوحة المفاتيح تأخذ مكان القائمة
                UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
            }
            open.toggle()
        } label: {
            HStack(spacing: 6) {
                Text(title).font(Fonts.sans(14, .bold)).foregroundColor(Dlg.text).lineLimit(1)
                PhIcon("ph_caret_down", Dlg.sub, 13)
            }
            .padding(.horizontal, 12).padding(.vertical, 8)
            .background(RoundedRectangle(cornerRadius: 11, style: .continuous).fill(Dlg.secondary))
            .contentShape(Rectangle())
        }
        .buttonStyle(PressScale())
        .accessibilityLabel(hint.isEmpty ? title : hint + ": " + title)
        .dropdown(isPresented: $open, width: 250) {
            VStack(spacing: 0) {
                if long {
                    HStack(spacing: 8) {
                        PhIcon("ph_search", Dlg.sub, 16)
                        TextField(L("ابحث عن لغة", "Search languages"), text: $query)
                            .font(Fonts.sans(14.5)).foregroundColor(Dlg.text).autocorrectionDisabled()
                    }
                    .padding(.horizontal, 12).padding(.vertical, 9)
                    .background(RoundedRectangle(cornerRadius: 11, style: .continuous).fill(Dlg.secondary))
                    .padding(.horizontal, 10).padding(.vertical, 6)
                }
                ForEach(long ? Self.filter(all, query, selected: selected) : all, id: \.0) { o in
                    Button { open = false; if o.0 != selected { onPick(o.0) } } label: {
                        HStack {
                            Text(o.1).font(Fonts.sans(14.5, o.0 == selected ? .bold : .regular)).foregroundColor(Dlg.text).lineLimit(1)
                            Spacer(minLength: 0)
                            if o.0 == selected { PhIcon("ph_check", Dlg.primary, 16) }
                        }
                        .padding(.horizontal, 14).padding(.vertical, 10)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.vertical, 6)
            .environment(\.layoutDirection, I18n.english ? .leftToRight : .rightToLeft)
        }
    }
}
