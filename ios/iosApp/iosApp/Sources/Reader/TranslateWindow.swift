import SwiftUI

// نافذة الترجمة وقائمتا اللغات (لغة التطبيق ولغات الترجمة)، كما في نسخة أندرويد.

/// نافذة الترجمة بشكل نوافذ التطبيق وحركتها: الأصل والترجمة قابلان للتعديل، والمستند لا يتغير.
struct TranslateWindow: View {
    let close: () -> Void
    @StateObject private var s: TranslateState
    @EnvironmentObject private var app: AppController
    @State private var pickFrom = false
    @State private var pickTo = false
    /// لوحة المفاتيح مفتوحة: مسافات أضيق ليبقى كل شيء ظاهرًا.
    @State private var tight = false

    init(text: String, close: @escaping () -> Void) {
        self.close = close
        let app = AppController.shared
        _s = StateObject(wrappedValue: TranslateState(TranslateText.paragraphs(text), engine: TranslateEngine.current, chosen: app.translateTo, app: app.lang.code2,
                                                      allowed: { Premium.shared.active }))
    }

    var body: some View {
        let gap: CGFloat = tight ? 8 : 14
        VStack(alignment: .leading, spacing: 0) {
            header
            EditBox(side: L("من", "From"), lang: s.from.map(TranslateLang.name) ?? L("اختر اللغة", "Choose language"), onLang: { pickFrom = true },
                    text: Binding(get: { s.source }, set: { s.editSource($0) }), id: "translate-source", tight: tight,
                    action: s.canRestore ? (L("استعادة النص", "Restore text"), { s.restore() }) : nil) { EmptyView() }
                .padding(.top, gap)
            EditBox(side: L("إلى", "To"), lang: TranslateLang.name(s.to), onLang: { pickTo = true },
                    text: s.out == nil ? nil : Binding(get: { s.out?.text ?? "" }, set: { s.editOut($0) }), id: "translate-result", tight: tight,
                    faded: s.busy && s.out?.edited != true, strong: true) { status.padding(.top, 4) }
                .padding(.top, tight ? 6 : 10)
            HStack(spacing: 10) {
                DlgButton(label: L("إغلاق", "Close"), primary: false, action: close)
                DlgButton(label: L("نسخ الترجمة", "Copy translation"), enabled: s.canCopy) {
                    UIPasteboard.general.string = s.out?.text
                    app.say(.done, L("تم النسخ", "Copied"))
                }
            }
            .padding(.top, tight ? 10 : 18)
        }
        .animation(Motion.std(0.2), value: s.look)
        .padding(tight ? 14 : 22)
        .frame(maxWidth: 520)
        .background(RoundedRectangle(cornerRadius: 24, style: .continuous).fill(Dlg.card))
        .overlay(RoundedRectangle(cornerRadius: 24, style: .continuous).stroke(Dlg.border, lineWidth: 1))
        .shadow(color: .black.opacity(0.18), radius: 24, y: 10)
        .environment(\.layoutDirection, I18n.english ? .leftToRight : .rightToLeft)
        .environment(\.colorScheme, ThemeState.light ? .light : .dark)
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillChangeFrameNotification)) { n in
            guard let f = n.userInfo?[UIResponder.keyboardFrameEndUserInfoKey] as? CGRect else { return }
            let h = UIScreen.main.bounds.height
            let v = f.minY < h && f.minY - 48 < 560
            if v != tight { withAnimation(Motion.std(0.2)) { tight = v } }
        }
        .appDialog(isPresented: $pickFrom) { done in
            TranslateLanguageSheet(title: L("لغة النص", "Text language"), picked: s.from, onPick: { s.pickFrom($0) }, close: done)
        }
        .appDialog(isPresented: $pickTo) { done in
            TranslateLanguageSheet(title: L("ترجمة إلى", "Translate to"), picked: s.to, except: s.from, onPick: { s.pickTo($0) }, close: done)
        }
    }

    private var header: some View {
        let tile: CGFloat = tight ? 32 : 44
        return HStack(spacing: 14) {
            PhIcon("ph_translate", Dlg.focus, tile / 2)
                .frame(width: tile, height: tile)
                .background(RoundedRectangle(cornerRadius: tile * 0.32, style: .continuous).fill(Lib.accentSoft))
            VStack(alignment: .leading, spacing: 2) {
                Text(L("ترجمة", "Translate")).font(Fonts.sans(18, .heavy)).foregroundColor(Dlg.text)
                if !tight {
                    Text(L("عدّل النص أو الترجمة، ولا يتغير مستندك", "Edit the text or the translation; your document doesn’t change"))
                        .font(Fonts.sans(12.5)).foregroundColor(Dlg.sub)
                }
            }
            Spacer(minLength: 0)
            CloseButton(action: close)
        }
    }

    /// سطر الحالة أسفل خانة الترجمة.
    @ViewBuilder private var status: some View {
        if let p = s.problem {
            VStack(alignment: .leading, spacing: 0) {
                Text(problemText(p)).font(Fonts.sans(13.5)).foregroundColor(Dlg.text).fixedSize(horizontal: false, vertical: true)
                if p == .language { LinkText(label: L("اختر اللغة", "Choose language")) { pickFrom = true } }
                else if p == .download || p == .failed { LinkText(label: L("إعادة المحاولة", "Try again")) { s.retry() } }
            }
        } else if let d = s.downloading {
            let name = TranslateLang.name(d)
            working(L("جارٍ تنزيل \(name)…", "Downloading \(name)…"), L("مرة واحدة فقط، ثم تعمل بلا إنترنت", "Only once, then it works offline"))
        } else if s.busy {
            working(s.out != nil ? L("تتحدث الترجمة", "Updating translation") : L("جارٍ الترجمة…", "Translating…"), nil)
        } else if s.outdated {
            VStack(alignment: .leading, spacing: 0) {
                sub(L("تغيّر النص، وبقيت الترجمة كما عدّلتها.", "The text changed; your edited translation was kept."))
                LinkText(label: L("ترجم من جديد", "Translate again")) { s.again() }
            }
        } else if s.replaced != nil {
            VStack(alignment: .leading, spacing: 0) {
                sub(L("استُبدلت ترجمتك المعدّلة.", "Your edited translation was replaced."))
                LinkText(label: L("تراجع", "Undo")) { s.undo() }
            }
        } else if let o = s.out {
            // نسبة الترجمة إلى Google (شرط استخدام ML Kit للترجمة)
            Text(o.edited ? L("مترجم بواسطة Google، وعدّلته أنت", "Translated by Google, edited by you") : L("مترجم بواسطة Google", "Translated by Google"))
                .font(Fonts.sans(11.5)).foregroundColor(Dlg.sub)
        }
    }

    private func sub(_ t: String) -> some View {
        Text(t).font(Fonts.sans(12.5)).foregroundColor(Dlg.sub).fixedSize(horizontal: false, vertical: true)
    }

    private func working(_ title: String, _ detail: String?) -> some View {
        HStack(spacing: 10) {
            ProgressView().controlSize(.small).tint(Dlg.focus)
            VStack(alignment: .leading, spacing: 1) {
                Text(title).font(Fonts.sans(13)).foregroundColor(Dlg.text)
                if let detail { Text(detail).font(Fonts.sans(12)).foregroundColor(Dlg.sub) }
            }
        }
    }

    private func problemText(_ p: TranslateState.Problem) -> String {
        switch p {
        case .download: return L("تعذر تنزيل حزمة اللغة. تحقق من الإنترنت ثم أعد المحاولة.", "Couldn't download the language pack. Check your connection and try again.")
        case .premium: return L("الترجمة من مزايا Premium", "Translation is a Premium feature")
        case .language: return L("لم نتعرّف على لغة النص. اخترها أنت.", "We couldn’t tell the text’s language. Choose it yourself.")
        case .unavailable: return L("الترجمة غير متاحة في هذه النسخة", "Translation isn't available in this build")
        case .failed: return L("تعذرت الترجمة", "Translation failed")
        }
    }
}

private struct LinkText: View {
    let label: String
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Text(label).font(Fonts.sans(13, .bold)).foregroundColor(Dlg.focus).lineLimit(1)
                .padding(.horizontal, 6).padding(.vertical, 6).contentShape(Rectangle())
        }
        .buttonStyle(PressScale())
    }
}

/// خانة نص قابل للتعديل: «من/إلى» واللغة فوقه، وسطر حالة تحته. النص الطويل يُمرَّر داخلها.
private struct EditBox<Footer: View>: View {
    let side: String
    let lang: String
    let onLang: () -> Void
    /// nil: لا نص بعد. تقرأ الحالة مباشرة: القيمة المنسوخة تتأخر عن الكتابة السريعة فتضيع حروف.
    let text: Binding<String>?
    let id: String
    let tight: Bool
    var faded = false
    var strong = false
    var action: (String, () -> Void)? = nil
    @ViewBuilder let footer: () -> Footer
    @FocusState private var focused: Bool
    @State private var textH: CGFloat = 0

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 4) {
                Text(side).font(Fonts.sans(12.5)).foregroundColor(Dlg.sub)
                Button(action: onLang) {
                    HStack(spacing: 4) {
                        Text(lang).font(Fonts.sans(13.5, .bold)).foregroundColor(Dlg.focus).lineLimit(1)
                        PhIcon("ph_caret_down", Dlg.focus, 13)
                    }
                    .padding(.horizontal, 6).padding(.vertical, 5).contentShape(Rectangle())
                }
                .buttonStyle(PressScale())
                .accessibilityLabel(side + ": " + lang)
                Spacer(minLength: 0)
                if let action { LinkText(label: action.0, action: action.1) }
            }
            .frame(minHeight: 32)
            if let text { editor(text) }
            footer()
        }
        .padding(.horizontal, 14).padding(.top, 6).padding(.bottom, tight ? 6 : 10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Dlg.field))
        .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).stroke(focused ? Dlg.focus : Dlg.fieldBorder, lineWidth: 1.5))
    }

    private func editor(_ text: Binding<String>) -> some View {
        let value = text.wrappedValue
        let font = Fonts.sans(strong ? 16 : 15, strong ? .medium : .regular)
        let h = min(max(textH, tight ? 34 : 56), 220)
        return TextEditor(text: text)
            .font(font).foregroundColor(Dlg.text).lineSpacing(4).tint(Dlg.focus)
            .scrollContentBackground(.hidden)
            .multilineTextAlignment(.leading)
            .focused($focused)
            .padding(.horizontal, -5)
            .frame(minHeight: tight ? 34 : 56, idealHeight: h, maxHeight: h)
            // ارتفاع الخانة من ارتفاع النص نفسه
            .background(alignment: .top) {
                Text(value.isEmpty || value.hasSuffix("\n") ? value + " " : value).font(font).lineSpacing(4)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.vertical, 9)
                    .background(GeometryReader { g in
                        Color.clear.onAppear { textH = g.size.height }.onChange(of: g.size.height) { _, v in textH = v }
                    })
                    .hidden()
            }
            .environment(\.layoutDirection, TranslateText.rtl(value) ? .rightToLeft : .leftToRight)
            .opacity(faded ? 0.45 : 1)
            .accessibilityLabel(side)
            .accessibilityIdentifier(id)
    }
}

// MARK: قوائم اللغات

/// إطار قائمة اللغات: رجوع، وعنوان في الوسط، والقائمة.
private struct LanguageFrame<C: View>: View {
    let title: String
    let close: () -> Void
    @ViewBuilder let content: () -> C

    var body: some View {
        VStack(spacing: 0) {
            ZStack {
                Text(title).font(Fonts.display(18)).foregroundColor(Palette.textPrimary).lineLimit(1).padding(.horizontal, 86)
                HStack {
                    Button(action: close) {
                        Text((I18n.english ? "‹ " : "› ") + L("رجوع", "Back")).font(Fonts.sans(16)).foregroundColor(Palette.navyText)
                            .padding(.horizontal, 10).padding(.vertical, 8).contentShape(Rectangle())
                    }
                    .buttonStyle(PressScale())
                    Spacer()
                }
            }
            .padding(.horizontal, 12).padding(.vertical, 10)
            content()
        }
        .frame(maxWidth: 560)
        .background(SheetBg)
        .clipShape(RoundedRectangle(cornerRadius: 26, style: .continuous))
        .shadow(color: .black.opacity(0.18), radius: 18, y: 8)
        .environment(\.layoutDirection, I18n.english ? .leftToRight : .rightToLeft)
        .environment(\.colorScheme, ThemeState.light ? .light : .dark)
    }
}

private struct RowLine: View {
    var body: some View { Rectangle().fill(Palette.divider.opacity(0.6)).frame(height: 0.5).padding(.leading, 18) }
}

private struct LanguageRow: View {
    let name: String
    let other: String
    let selected: Bool
    var missing = false
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(name).font(Fonts.sans(16, selected ? .bold : .medium)).foregroundColor(selected ? Palette.navyText : Palette.textPrimary).lineLimit(1)
                    if other != name { Text(other).font(Fonts.sans(12.5)).foregroundColor(Palette.textSecondary).lineLimit(1) }
                }
                Spacer(minLength: 0)
                if missing { PhIcon("ph_download", Muted, 18, L("تُنزَّل عند أول استعمال", "Downloads on first use")) }
                if selected { PhIcon("ph_check", Palette.navyText, 20) }
            }
            .padding(.horizontal, 18).frame(height: 62)
            .background(selected ? Palette.navySoft : Color.clear)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

/// لغة التطبيق: اسم كل لغة كما يكتبه أهلها، وتحته اسمها بلغة التطبيق.
struct AppLanguageSheet: View {
    let close: () -> Void
    @EnvironmentObject private var app: AppController

    var body: some View {
        LanguageFrame(title: L("لغة التطبيق", "App language"), close: close) {
            VStack(spacing: 0) {
                ForEach(AppLang.allCases, id: \.rawValue) { l in
                    if l != AppLang.allCases.first { RowLine() }
                    LanguageRow(name: l.title, other: TranslateLang.name(l.code2), selected: l == app.lang) {
                        app.setLanguage(l)
                        close()
                    }
                }
            }
            .background(CardBg)
            .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
            .padding(.horizontal, 16).padding(.bottom, 16)
        }
    }
}

/// كل لغات الترجمة مع بحث، و«المنزّلة» وحدها.
struct TranslateLanguageSheet: View {
    let title: String
    let picked: String?
    var except: String? = nil
    let onPick: (String) -> Void
    let close: () -> Void
    @State private var query = ""
    @State private var mine = false
    /// nil: لا نعرف بعد ما نُزّل، فلا تظهر علامة التنزيل.
    @State private var ready: Set<String>? = nil

    var body: some View {
        let list = TranslateLang.rows(TranslateLang.all.filter { $0 != except }, picked: picked, query: query, only: mine ? ready ?? [] : nil)
        LanguageFrame(title: title, close: close) {
            HStack(spacing: 8) {
                PhIcon("ph_search", Muted, 17)
                TextField("", text: $query, prompt: Text(L("ابحث عن لغة", "Search languages")).foregroundColor(Muted))
                    .font(Fonts.sans(15)).foregroundColor(Palette.textPrimary).autocorrectionDisabled()
                    .accessibilityIdentifier("language-search")
            }
            .padding(.horizontal, 12).padding(.vertical, 10)
            .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(ThemeState.light ? Color(hex: 0xFFE6E8EC) : Color(hex: 0xFF2A2E37)))
            .padding(.horizontal, 16)
            HStack(spacing: 8) {
                chip(L("الكل", "All"), false)
                chip(L("المنزّلة", "Downloaded"), true)
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 16).padding(.vertical, 10)
            Text(L("تُنزَّل كل لغة مرة واحدة، وبعدها تترجم بلا إنترنت.", "Each language downloads once, then translates offline."))
                .font(Fonts.sans(12.5)).foregroundColor(Palette.textSecondary)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, 18).padding(.bottom, 10)
            if list.isEmpty {
                Text(L("لا توجد نتائج", "No results")).font(Fonts.sans(14)).foregroundColor(Muted).frame(maxWidth: .infinity).frame(height: 160)
            } else {
                ScrollView {
                    LazyVStack(spacing: 0) {
                        ForEach(list, id: \.self) { code in
                            LanguageRow(name: TranslateLang.name(code), other: TranslateLang.native(code), selected: code == picked,
                                        missing: ready.map { !$0.contains(code) } ?? false) {
                                if code != picked { onPick(code) }
                                close()
                            }
                            RowLine()
                        }
                    }
                }
                .background(CardBg)
                .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                .frame(maxHeight: CGFloat(list.count) * 63)
                .padding(.horizontal, 16).padding(.bottom, 16)
            }
        }
        .frame(maxHeight: 760)
        .onAppear { ready = TranslateEngine.current.downloaded() }
    }

    private func chip(_ label: String, _ v: Bool) -> some View {
        Button { mine = v } label: {
            Text(label).font(Fonts.sans(14, mine == v ? .semibold : .regular)).foregroundColor(mine == v ? .white : Palette.textPrimary)
                .padding(.horizontal, 14).padding(.vertical, 7)
                .background(Capsule().fill(mine == v ? Palette.navy : CardBg))
        }
        .buttonStyle(PressScale())
    }
}
