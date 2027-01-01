import SwiftUI

enum SettingsPage: String, CaseIterable, Identifiable {
    case account, general, pen, highlights, study, appearance, privacy, about
    var id: String { rawValue }

    var title: String {
        switch self {
        case .account: return L("الحساب", "Account")
        case .general: return L("عام", "General")
        case .pen: return L("القلم والإيماءات", "Pen & gestures")
        case .highlights: return L("التمييز والملخص", "Highlights & summary")
        case .study: return L("المذاكرة", "Study")
        case .appearance: return L("المظهر", "Appearance")
        case .privacy: return L("الخصوصية والأمان", "Privacy & security")
        case .about: return L("حول", "About")
        }
    }

    var lead: String {
        switch self {
        case .account: return L("حسابك المرتبط بـ Special notebook واشتراكك.", "Your account linked to Special notebook and your subscription.")
        case .general: return L("اللغة والمستندات وطريقة فتح التطبيق.", "Language, documents and how the app opens.")
        case .pen: return L("Apple Pencil، والكتابة بالقلم أو الإصبع، وشريط الأدوات.", "Apple Pencil, pen or finger writing, and the toolbar.")
        case .highlights: return L("كيف يعمل الهايلايتر والملخصات.", "How the highlighter and summaries work.")
        case .study: return L("مؤقت الدراسة ووقت القراءة والتذكير اليومي.", "Study timer, reading time and your daily reminder.")
        case .appearance: return L("اجعل Special notebook يبدو كما تحب.", "Make Special notebook look and feel the way you like.")
        case .privacy: return L("قفل المستندات وما يحفظه التطبيق.", "Document lock and what the app stores.")
        case .about: return L("الإصدار والتراخيص والشروط.", "Version, licenses and terms.")
        }
    }

    var icon: String {
        switch self {
        case .account: return "ph_user"
        case .general: return "ph_sliders"
        case .pen: return "ph_pen"
        case .highlights: return "ph_highlighter"
        case .study: return "ph_timer"
        case .appearance: return "ph_palette"
        case .privacy: return "ph_lock"
        case .about: return "ph_info"
        }
    }

    var color: Color {
        switch self {
        case .account: return Palette.navy
        case .general: return Color(hex: 0xFF6B7A90)
        case .pen: return Color(hex: 0xFF2F6FDB)
        case .highlights: return Color(hex: 0xFFD9A21B)
        case .study: return Color(hex: 0xFF2E9D6B)
        case .appearance: return Color(hex: 0xFF8B5CF6)
        case .privacy: return Color(hex: 0xFFB0413E)
        case .about: return Color(hex: 0xFF667085)
        }
    }
}

private let TileGray = Color(hex: 0xFF6B7A90)
private let TileBlue = Color(hex: 0xFF2F6FDB)
private let TileGold = Color(hex: 0xFFD9A21B)
private let TileGreen = Color(hex: 0xFF2E9D6B)
private let TilePurple = Color(hex: 0xFF8B5CF6)
private let TileRed = Color(hex: 0xFFB0413E)
private let TileSlate = Color(hex: 0xFF667085)

struct SettingsView: View {
    @EnvironmentObject var app: AppController
    @State private var page: SettingsPage? = SettingsView.startPage
    /// الصفحة الأولى عند الفتح (لقطات المعاينة تفتح صفحة بعينها).
    static var startPage: SettingsPage = .general
    /// لقطات العرض: تفتح نافذة تخصيص الشريط مباشرة.
    static var demoToolbar = false
    @State private var doc: LegalDoc? = nil
    @State private var toolbarOpen = false
    @State private var templateOpen = false
    @State private var pickAppLang = false
    @State private var pickTranslateLang = false
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        GeometryReader { g in
            let wide = g.size.width >= 600
            Group {
                if wide {
                    HStack(spacing: 0) {
                        sidebar(selected: page ?? .general).frame(width: 250)
                        Rectangle().fill(Palette.divider).frame(width: 1)
                        pane(page ?? .general, back: nil)
                    }
                } else if let p = page {
                    pane(p, back: { page = nil })
                } else {
                    sidebar(selected: nil)
                }
            }
        }
        .dropdownHost()
        .background(Palette.background.ignoresSafeArea())
        .onAppear {
            guard SettingsView.demoToolbar else { return }
            SettingsView.demoToolbar = false
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.8) { toolbarOpen = true }
        }
        .sheet(item: $doc) { LegalSheet(doc: $0) }
        .bigSheet(isPresented: $toolbarOpen, width: 0.92, height: 0.9) { ToolbarCustomizeSheet().environmentObject(app).environment(\.layoutDirection, .leftToRight) }
        .bigSheet(isPresented: $templateOpen, width: 0.92, height: 0.9, maxHeight: 900, maxWidth: 1040) {
            TemplatePickerSheet(mode: .defaultTemplate) { _, _, _ in app.objectWillChange.send() }
        }
    }

    private func sidebar(selected: SettingsPage?) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                Text(L("الإعدادات", "Settings")).font(Fonts.display(22)).foregroundColor(Palette.navy)
                Spacer()
                if selected == nil { CloseButton { dismiss() } }
            }
            .padding(.leading, 8).padding(.bottom, 12)
            if Cloud.loginOn || app.accountEmail != nil {
            Button { page = .account } label: {
                HStack(spacing: 10) {
                    if let email = app.accountEmail {
                        Avatar(name: app.accountName ?? email, size: 38)
                        VStack(alignment: .leading, spacing: 1) {
                            Text(app.accountName ?? email).font(Fonts.sans(14, .bold)).foregroundColor(Color(hex: 0xFF1E2A44)).lineLimit(1)
                            Text(email).font(Fonts.sans(11)).foregroundColor(Color(hex: 0xFF6B7280)).lineLimit(1)
                        }
                    } else {
                        IconTile(icon: "ph_user", color: Palette.navy, size: 38)
                        VStack(alignment: .leading, spacing: 1) {
                            // البطاقة فاتحة في الثيمين، فالنص داكن دائمًا (كان أبيض على أصفر في الداكن فلا يُقرأ)
                            Text(L("تسجيل الدخول", "Sign in")).font(Fonts.sans(14, .bold)).foregroundColor(Color(hex: 0xFF1E2A44))
                            Text(Cloud.linkText).font(Fonts.sans(11)).foregroundColor(Color(hex: 0xFF6B7280))
                        }
                    }
                    Spacer(minLength: 0)
                }
                .padding(10)
                .background(RoundedRectangle(cornerRadius: 14).fill(LinearGradient(colors: [Color(hex: 0xFFFAFBFC), Color(hex: 0xFFE3EDFC)], startPoint: .topLeading, endPoint: .bottomTrailing)))
            }
            }
            Spacer().frame(height: 12)
            ScrollView {
                VStack(spacing: 2) {
                    ForEach(SettingsPage.allCases) { p in
                        let on = p == selected
                        Button { page = p } label: {
                            HStack(spacing: 10) {
                                IconTile(icon: p.icon, color: p.color, size: 28)
                                Text(p.title).font(Fonts.sans(14, .bold)).foregroundColor(on ? Palette.navy : Palette.textPrimary)
                                Spacer()
                                if selected == nil { Text(app.english ? "›" : "‹").foregroundColor(Palette.textSecondary) }
                                if on { RoundedRectangle(cornerRadius: 2).fill(Palette.gold).frame(width: 3, height: 18) }
                            }
                            .padding(.horizontal, 10).padding(.vertical, 7)
                            .background(RoundedRectangle(cornerRadius: 12).fill(on ? Palette.navySoft : Color.clear))
                        }
                    }
                }
            }
            Text(L("Special notebook", "Special notebook") + " " + appVersion).font(Fonts.sans(11)).foregroundColor(Palette.textSecondary).padding(.leading, 10).padding(.top, 8)
        }
        .padding(.horizontal, 12).padding(.vertical, 16)
        .frame(maxHeight: .infinity)
        .background(Palette.surface)
    }

    private func pane(_ p: SettingsPage, back: (() -> Void)?) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                if let b = back { Button(action: b) { Text(app.english ? "‹" : "›").font(.system(size: 28)).foregroundColor(Palette.navy) }.padding(.trailing, 6) }
                Text(p.title).font(Fonts.display(24)).foregroundColor(Palette.textPrimary)
                Spacer()
                CloseButton { dismiss() }
            }
            .padding(.leading, back != nil ? 12 : 24).padding(.trailing, 14).padding(.top, 14)
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    Text(p.lead).font(Fonts.sans(13)).foregroundColor(Palette.textSecondary).padding(.top, 2).padding(.bottom, 6)
                    content(p)
                }
                .padding(.horizontal, 24).padding(.bottom, 28)
            }
        }
    }

    @ViewBuilder private func content(_ p: SettingsPage) -> some View {
        switch p {
        case .account: AccountPane()
        case .general:
            GroupLabel(L("اللغة", "Language"))
            SettingsGroup {
                GroupRow(icon: "ph_translate", color: TileBlue, title: L("لغة التطبيق", "App language"), action: { pickAppLang = true }) {
                    ValueChevron(value: app.lang.title)
                }
                .appDialog(isPresented: $pickAppLang) { close in AppLanguageSheet(close: close) }
                GroupDivider()
                GroupRow(icon: "ph_translate", color: TileGreen, title: L("لغة الترجمة", "Translation language"),
                         desc: L("اللغة التي يُترجم إليها النص المحدد في الكتاب", "The language selected text is translated into"), action: { pickTranslateLang = true }) {
                    ValueChevron(value: TranslateLang.name(app.translateTo))
                }
                .appDialog(isPresented: $pickTranslateLang) { close in
                    TranslateLanguageSheet(title: L("ترجمة إلى", "Translate to"), picked: app.translateTo, onPick: { app.translateTo = $0 }, close: close)
                }
            }
            GroupLabel(L("المستندات", "Documents"))
            SettingsGroup {
                SwitchRow(icon: "ph_recent", color: TileGreen, title: L("المتابعة من حيث توقفت", "Continue where you left off"),
                          desc: L("تُفتح المستندات التي كانت مفتوحة عند تشغيل التطبيق", "Reopen your last documents when the app starts"), isOn: $app.resumeLast)
                GroupDivider()
                SwitchRow(icon: "ph_pages", color: TileGray, title: L("فتح المستندات في تبويبات", "Open documents as tabs"),
                          desc: L("كل مستند في تبويب جديد. أوقفه ليحل الجديد محل المفتوح", "Each document opens in a new tab. Turn off to replace the open one"), isOn: $app.openAsTabs)
                GroupDivider()
                GroupRow(icon: "ph_export", color: TileBlue, title: L("تصدير مستندات بالاسم نفسه", "Exporting documents with the same name"),
                         desc: L("انقر لتغيير الاختيار", "Tap to change"), action: { app.exportSameName = (app.exportSameName + 1) % 3 }) {
                    ValueChevron(value: app.exportSameNameLabel)
                }
                GroupDivider()
                let d = Templates.defaultChoice()
                GroupRow(icon: "ph_note", color: TileGold, title: L("القالب الافتراضي للملاحظات", "Default notebook template"), action: { templateOpen = true }) {
                    ValueChevron(value: Templates.labelOf(d.kind) + " · " + Templates.sizeOf(d.size).label + (d.landscape ? L(" · أفقي", " · landscape") : ""))
                }
            }
            // الرسائل المنبثقة حسب النوع (كما في أندرويد 1.0.271)
            GroupLabel(L("الرسائل المنبثقة", "Pop-up messages"))
            SettingsGroup {
                SwitchRow(icon: "ph_info", color: TileBlue, title: L("الإرشادات", "Tips"),
                          desc: L("تشرح كيف تُستعمل الأداة، مثل «انقر الأداة مرة ثانية لإعداداتها»", "Explain how to use a tool, like “Tap the tool again to open its settings”"), isOn: $app.tipsOn)
                GroupDivider()
                SwitchRow(icon: "ph_check", color: TileGreen, title: L("التأكيدات", "Confirmations"),
                          desc: L("تخبرك أن شيئًا تم، مثل «تم النسخ» و«أُضيفت البطاقة»", "Tell you something was done, like “Copied” and “Card added”"), isOn: $app.doneOn)
                GroupDivider()
                SwitchRow(icon: "ph_info", color: TileGold, title: L("الأخطاء والتنبيهات", "Errors & warnings"),
                          desc: L("شيء لم ينجح أو يحتاج منك فعلًا، مثل «تعذر تنزيل الخط»", "Something failed or needs you, like “Could not download the font”"), isOn: $app.errorsOn)
            }
        case .pen:
            GroupLabel("Apple Pencil")
            SettingsGroup {
                SwitchRow(icon: "ph_pen_nib", color: TileBlue, title: L("النقر المزدوج على القلم", "Pencil double-tap"),
                          desc: L("يبدّل بين الممحاة وآخر قلم استخدمته", "Switches between the eraser and your last pen"), isOn: $app.penDoubleTapEnabled)
                GroupDivider()
                SwitchRow(icon: "ph_hand_pointing", color: TileGold, title: L("الكتابة بالإصبع", "Write with your finger"),
                          desc: L("أوقفه ليكتب القلم فقط ويبقى الإصبع للتمرير والتكبير", "Turn off so only the pencil writes and your finger scrolls and zooms"), isOn: $app.fingerWrites)
                GroupDivider()
                SwitchRow(icon: "ph_shape_detect", color: TilePurple, title: L("ارسم وأبقِ: تحويل الرسم إلى شكل", "Draw and hold: make a shape"),
                          desc: L("ارسم ثم أبقِ القلم ثابتًا لحظة فيصبح الرسم شكلًا مرتبًا", "Draw, then hold the pen still for a moment to turn it into a neat shape"), isOn: $app.drawAndHold)
                GroupDivider()
                SwitchRow(icon: "ph_pen_nib", color: TileGreen, title: L("انتشار الحبر", "Ink spread"),
                          desc: L("خط قلم الحبر والفرشاة يبدأ أنحف قليلًا ثم يأخذ عرضه الكامل في لحظة", "Fountain pen and brush lines land slightly thinner, then fill out in an instant"), isOn: $app.inkSpread)
                GroupDivider()
                SwitchRow(icon: "ph_eraser", color: TileBlue, title: L("المسح بالخربشة", "Scribble to erase"),
                          desc: L("افرك القلم ذهابًا وإيابًا فوق كتابتك دون رفعه فتُمسح", "Rub the pen back and forth over your writing without lifting it to erase it"), isOn: $app.rubErase)
                GroupDivider()
                GroupRow(icon: "ph_translate", color: TileBlue, title: L("لغة خط يدك", "Handwriting language"),
                         desc: L("تُقرأ كتابتك بها لتلتقطها بالهايلايتر وتبحث فيها", "Your writing is read in it, so you can highlight and search it")) {
                    Segmented(options: [L("الاثنان", "Both"), "عربي", "English"], selected: [2, 0, 1].firstIndex(of: app.hwLang) ?? 0) { app.hwLang = [2, 0, 1][$0] }
                }
            }
            GroupLabel(L("الأصابع", "Fingers"))
            SettingsGroup {
                SwitchRow(icon: "ph_undo", color: TileGreen, title: L("نقرة بإصبعين للتراجع، وبثلاثة للإعادة", "Two-finger tap to undo, three to redo"),
                          desc: L("انقر الصفحة بإصبعين للتراجع، وبثلاثة لإعادة ما تراجعت عنه", "Tap the page with two fingers to undo, with three to redo"), isOn: $app.fingerUndo)
            }
            GroupLabel(L("شريط الأدوات", "Toolbar"))
            SettingsGroup {
                GroupRow(icon: "ph_sliders", color: TileGray, title: L("تخصيص شريط الأدوات", "Toolbar customization"),
                         desc: L("الشكل، والأدوات الظاهرة، واستعادة الافتراضي", "Style, which tools it shows, and restoring the default"), action: { toolbarOpen = true }) { Chevron() }
            }
        case .highlights:
            GroupLabel(L("الملخصات", "Summaries"))
            SettingsGroup {
                SwitchRow(icon: "ph_summary", color: TileGold, title: L("تفعيل الملخصات", "Enable summaries"),
                          desc: L("أوقفه لإخفاء زر الملخصات وعدم إضافة التمييز إليها", "Turn off to hide the summaries button and stop adding highlights"), isOn: $app.summariesOn)
                GroupDivider()
                SwitchRow(icon: "ph_text", color: TileGray, title: L("ترتيب نص الملخص", "Tidy summary text"),
                          desc: L("تنظيف المسافات وإكمال الجمل المقطوعة بين الأسطر", "Clean spacing and join sentences broken across lines"), isOn: $app.summaryTidy)
            }
            GroupLabel(L("الهايلايتر", "Highlighter"))
            SettingsGroup {
                SwitchRow(icon: "ph_snap", color: TileBlue, title: L("التقاط النص", "Text snap"),
                          desc: L("يلتصق الهايلايتر بالكلمات ويُضاف نصها إلى الملخص", "The highlighter snaps to words and adds their text to the summary"),
                          isOn: Binding(get: { app.highlightSnap }, set: { v in if !v || Premium.shared.require(.snap) { app.highlightSnap = v } }))
                GroupDivider()
                SwitchRow(icon: "ph_highlighter", color: TileGold, title: L("إضافة التمييز إلى الملخص", "Add highlights to summary"),
                          desc: L("أوقفه لتظلّل على الصفحة فقط دون إضافة النص", "Turn off to highlight on the page only, without adding text"), isOn: $app.highlightToSummary)
            }
            GroupLabel(L("ألوان التمييز كتصنيفات", "Highlight colors as labels"))
            SettingsGroup {
                ForEach(app.highlightPalette, id: \.self) { c in
                    HStack(spacing: 12) {
                        Circle().fill(Color(hex: c)).frame(width: 22, height: 22)
                        TextField("", text: Binding(get: { app.labelOf(c) }, set: { app.setLabel(c, $0) })).font(Fonts.sans(14))
                    }
                    .padding(.horizontal, 14).padding(.vertical, 10)
                    if c != app.highlightPalette.last { GroupDivider() }
                }
            }
        case .study:
            GroupLabel(L("مؤقت الدراسة", "Study timer"))
            SettingsGroup { PomodoroDurationRow() }
            SettingsGroup {
                SwitchRow(icon: "ph_recent", color: TileBlue, title: L("راحة طويلة", "Long break"),
                          desc: L("15 دقيقة بعد كل 4 جلسات", "15 minutes after every 4 sessions"),
                          isOn: Binding(get: { app.pomoLongBreak }, set: { app.setPomoOption("pomo_long", $0) }))
                GroupDivider()
                SwitchRow(icon: "ph_play", color: TileGreen, title: L("ابدأ المرحلة التالية تلقائيًا", "Start the next phase automatically"),
                          desc: L("إن أُطفئ: ينتظر ضغطة «متابعة» بعد كل مرحلة", "When off, it waits for you to tap Resume after each phase"),
                          isOn: Binding(get: { app.pomoAutoNext }, set: { app.setPomoOption("pomo_auto", $0) }))
            }
            .padding(.top, 10)
            GroupLabel(L("التنبيه عند انتهاء المرحلة", "When a phase ends"))
            SettingsGroup {
                SwitchRow(icon: "ph_waveform", color: TileGold, title: L("صوت", "Sound"),
                          desc: L("صوت التنبيه داخل التطبيق وفي الإشعار", "Alert sound in the app and in the notification"),
                          isOn: Binding(get: { app.pomoSound }, set: { app.setPomoOption("pomo_sound", $0) }))
                GroupDivider()
                SwitchRow(icon: "ph_sliders", color: TilePurple, title: L("اهتزاز", "Vibration"),
                          desc: L("اهتزاز خفيف عند انتهاء الجلسة أو الراحة", "A light vibration when a session or break ends"),
                          isOn: Binding(get: { app.pomoVibrate }, set: { app.setPomoOption("pomo_vib", $0) }))
            }
            GroupLabel(L("نافذة المؤقت", "Timer window"))
            SettingsGroup {
                GroupRow(icon: "ph_caret_up", color: TileGray, title: L("الطيّ التلقائي للنافذة", "Auto-collapse the window"),
                         desc: L("تنطوي إلى شريحة صغيرة بعد ثوانٍ بلا لمس", "Folds into a small chip after a few seconds without a touch")) {
                    let folds = [0, 5, 10, 30]
                    Segmented(options: [L("أبدًا", "Never"), L("5ث", "5s"), L("10ث", "10s"), L("30ث", "30s")],
                              selected: folds.firstIndex(of: app.pomoFoldSec) ?? 2) { app.setPomoFold(folds[$0]) }
                }
                GroupDivider()
                SwitchRow(icon: "ph_hand_pointing", color: TileGreen, title: L("الضغط مرتين على الشريحة", "Double-tap the chip"),
                          desc: L("إيقاف مؤقت أو استئناف من الشريحة الصغيرة", "Pause or resume from the small chip"),
                          isOn: Binding(get: { app.pomoDoubleTap }, set: { app.setPomoOption("pomo_dbl", $0) }))
            }
            GroupLabel(L("وقت القراءة", "Reading time"))
            SettingsGroup {
                SwitchRow(icon: "ph_timer", color: TileGreen, title: L("عداد وقت القراءة", "Reading time counter"),
                          desc: L("يظهر في الزاوية كم قضيت في قراءة هذا المستند.", "Shows in the corner how long you have spent reading this document."),
                          isOn: Binding(get: { app.toolVisible("readtimer") }, set: { app.setToolVisible("readtimer", $0) }))
            }
            GroupLabel(L("التذكير اليومي", "Daily reminder"))
            SettingsGroup {
                SwitchRow(icon: "ph_recent", color: TileBlue, title: L("ذكّرني بالمذاكرة كل يوم", "Remind me to study every day"),
                          desc: L("إشعار في الوقت الذي تختاره", "A notification at the time you choose"),
                          isOn: Binding(get: { app.reminderOn }, set: { app.setReminder($0) }))
                if app.reminderOn {
                    GroupDivider()
                    GroupRow(icon: "ph_timer", color: TileSlate, title: L("الوقت", "Time")) {
                        DatePicker("", selection: Binding(get: {
                            Calendar.current.date(bySettingHour: app.reminderMinute / 60, minute: app.reminderMinute % 60, second: 0, of: Date()) ?? Date()
                        }, set: { d in
                            let c = Calendar.current.dateComponents([.hour, .minute], from: d)
                            app.setReminder(true, minute: (c.hour ?? 20) * 60 + (c.minute ?? 0))
                        }), displayedComponents: .hourAndMinute).labelsHidden()
                    }
                }
            }
            GroupLabel(L("الهدف اليومي", "Daily goal"))
            SettingsGroup {
                GroupRow(icon: "ph_star", color: TileGold, title: L("هدفك اليومي", "Your daily goal")) {
                    Stepper(formatReading(Int64(app.goalMinutes) * 60_000), value: Binding(get: { app.goalMinutes }, set: { app.setGoal($0) }), in: 10...600, step: 10)
                        .font(Fonts.sans(14)).fixedSize()
                }
            }
        case .appearance:
            GroupLabel(L("السمة", "Theme"))
            SettingsGroup {
                HStack(spacing: 14) {
                    ThemeCard(label: L("داكن", "Dark"), theme: .navy)
                    ThemeCard(label: L("فاتح", "Light"), theme: .light)
                    // تلقائي: يتبع مظهر الجهاز ويتغير وحده معه
                    ThemeCard(label: L("تلقائي", "System"), theme: nil)
                }
                .padding(14)
            }
            HStack(alignment: .lastTextBaseline) {
                GroupLabel(L("الأشرطة", "Toolbars"))
                Spacer()
                let changed = app.toolbarScale != 1 || app.iconScale != 1 || app.coverScale != 1
                Button {
                    withAnimation(Motion.soft) { app.toolbarScale = 1; app.iconScale = 1; app.coverScale = 1 }
                } label: {
                    Text(L("إعادة الأحجام", "Reset sizes")).font(Fonts.sans(13, .bold)).foregroundColor(Palette.navy)
                        .padding(.horizontal, 6).padding(.vertical, 6).contentShape(Rectangle())
                }
                .buttonStyle(PressScale())
                .disabled(!changed).opacity(changed ? 1 : 0.35)
            }
            SettingsGroup {
                BarsPreview().padding(12)
                SizeSlider(icon: "ph_sliders", color: TileGray, title: L("حجم الأشرطة", "Bars size"),
                           desc: L("التبويبات وشريط الأدوات وشريط القلم والتراجع معًا", "Tabs, toolbar, pen bar and undo together"), value: $app.toolbarScale)
                GroupDivider()
                SizeSlider(icon: "ph_pen", color: TileBlue, title: L("أيقونات الأدوات", "Tool icons"),
                           desc: L("بلا تغيير ارتفاع الأشرطة", "Without changing the height of the bars"), value: $app.iconScale)
            }
            GroupLabel(L("المكتبة", "Library"))
            SettingsGroup {
                CoversPreview().padding(12)
                SizeSlider(icon: "ph_grid", color: TileGreen, title: L("المجلدات والأغلفة", "Folders and covers"),
                           desc: L("الأصغر يعرض أكثر في كل سطر", "Smaller shows more in each row"), value: $app.coverScale)
            }
            GroupLabel(L("النص", "Text"))
            SettingsGroup {
                let texts: [CGFloat] = [0.9, 1, 1.15, 1.3]
                GroupRow(icon: "ph_text", color: TilePurple, title: L("حجم الكتابة", "Text size")) {
                    Segmented(options: [L("أ", "Aa"), L("أ", "Aa"), L("أ", "Aa"), L("أ", "Aa")],
                              selected: texts.firstIndex { abs($0 - app.textScale) < 0.01 } ?? 1, sizes: [11, 13, 15, 17]) { app.textScale = texts[$0] }
                }
                GroupDivider()
                SwitchRow(icon: "ph_moon", color: TileSlate, title: L("القراءة الليلية", "Night reading"),
                          desc: L("صفحات داكنة لراحة العين", "Dark pages to rest your eyes"), isOn: $app.nightPages)
            }
        case .privacy:
            GroupLabel(L("قفل المستندات", "Document lock"))
            SettingsGroup {
                GroupRow(icon: "ph_lock", color: TileRed, title: L("قفل بالرمز أو Face ID", "Lock with PIN or Face ID"),
                         desc: L("اقفل مستندًا من قائمته في المكتبة", "Lock a document from its menu in the library"),
                         action: app.hasPin() ? { app.requestPinChange() } : nil) {
                    if app.hasPin() { ValueChevron(value: L("تغيير الرمز", "Change PIN")) }
                }
            }
            GroupLabel(L("الخصوصية", "Privacy"))
            SettingsGroup {
                GroupRow(icon: "ph_eye", color: TileSlate, title: L("سياسة الخصوصية", "Privacy policy"),
                         desc: L("ما يحفظه التطبيق وأين", "What the app stores and where"), action: { doc = .privacy }) { Chevron() }
            }
        case .about:
            SettingsGroup {
                HStack(spacing: 14) {
                    AppLogo(size: 56)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(L("Special notebook", "Special notebook")).font(Fonts.display(20)).foregroundColor(Palette.textPrimary)
                        Text(L("الإصدار", "Version") + " " + appVersion).font(Fonts.sans(13)).foregroundColor(Palette.textSecondary)
                    }
                    Spacer()
                }
                .padding(18)
            }
            GroupLabel(L("المساعدة", "Help"))
            SettingsGroup {
                GroupRow(icon: "ph_hand_pointing", color: TileBlue, title: L("جولة في التطبيق", "App tour"),
                         desc: L("اعرض الخطوات الأولى مرة أخرى", "Show the first steps again"), action: { AppTour.shared.restart() }) { Chevron() }
            }
            GroupLabel(L("قانوني", "Legal"))
            SettingsGroup {
                GroupRow(icon: "ph_list", color: TileSlate, title: L("تراخيص المكتبات المفتوحة", "Open-source licenses"),
                         desc: L("المكوّنات المستخدمة وتراخيصها", "Components used and their licenses"), action: { doc = .licenses }) { Chevron() }
                GroupDivider()
                GroupRow(icon: "ph_note", color: TileGray, title: L("شروط الاستخدام", "Terms of use"),
                         desc: L("حدود المسؤولية واستخدام الملفات", "Liability and use of your files"), action: { doc = .terms }) { Chevron() }
            }
        }
    }
}

private struct AccountPane: View {
    @EnvironmentObject var app: AppController
    @ObservedObject var pm = Premium.shared
    @State private var confirmOut = false
    @State private var deleting = false

    var body: some View {
        if Cloud.loginOn || app.accountEmail != nil {
        GroupLabel(L("حسابك", "Your account"))
        SettingsGroup {
            if let email = app.accountEmail {
                HStack(spacing: 12) {
                    Avatar(name: app.accountName ?? email, size: 46)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(app.accountName ?? email).font(Fonts.sans(15, .bold)).foregroundColor(Palette.textPrimary)
                        Text(email).font(Fonts.sans(12)).foregroundColor(Palette.textSecondary)
                    }
                    Spacer()
                    Button(L("تسجيل الخروج", "Sign out")) { confirmOut = true }.font(Fonts.sans(13, .bold)).foregroundColor(Palette.danger)
                }
                .padding(14)
                GroupDivider()
                Button { deleting = true } label: {
                    HStack(spacing: 14) {
                        PhIcon("ph_trash", Lib.exam, 18).frame(width: 34, height: 34)
                            .background(RoundedRectangle(cornerRadius: 10).fill(Color(hex: 0xFFF8E7E6)))
                        VStack(alignment: .leading, spacing: 2) {
                            Text(L("حذف حسابي", "Delete my account")).font(Fonts.sans(15, .bold)).foregroundColor(Lib.exam)
                            Text(L("يحذف حسابك وبيانات اشتراكك من Special notebook", "Deletes your account and subscription data from Special notebook"))
                                .font(Fonts.sans(12)).foregroundColor(Palette.textSecondary)
                        }
                        Spacer()
                        Chevron()
                    }
                    .padding(.horizontal, 14).padding(.vertical, 12)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            } else {
                GroupRow(icon: "ph_user", color: Palette.navy, title: L("تسجيل الدخول", "Sign in"), desc: Cloud.linkText,
                         action: { app.loginSeen = false }) { Chevron() }
            }
        }
        .alert(L("تسجيل الخروج؟", "Sign out?"), isPresented: $confirmOut) {
            Button(L("تسجيل الخروج", "Sign out"), role: .destructive) { app.signOutAccount() }
            Button(L("إلغاء", "Cancel"), role: .cancel) {}
        } message: { Text(L("تبقى ملفاتك وملاحظاتك على هذا الجهاز.", "Your files and notes stay on this device.")) }
        .sheet(isPresented: $deleting) { DeleteAccountSheet().environmentObject(app) }
        }
        GroupLabel(L("الاشتراك", "Subscription"))
        SettingsGroup {
            if pm.active && pm.testMode && !pm.hasStoreProduct {
                GroupRow(icon: "ph_star_fill", color: TileGold, title: L("Special notebook Premium", "Special notebook Premium"), desc: L("وضع تجريبي · كل المزايا مفتوحة", "Test mode · every feature unlocked")) {
                    Button(L("إنهاء التجربة", "End test")) { pm.endTest() }.font(Fonts.sans(13, .bold)).foregroundColor(Palette.goldDeep)
                }
            } else if pm.active {
                let end = pm.expires.map { $0.formatted(date: .abbreviated, time: .omitted) }
                GroupRow(icon: "ph_star_fill", color: TileGold, title: L("Special notebook Premium", "Special notebook Premium"),
                         desc: end == nil ? L("كل المزايا مفتوحة", "Every feature unlocked") : pm.trial ? L("فترة تجربة · تنتهي \(end!)", "Free trial · ends \(end!)") : L("يتجدد في \(end!)", "Renews on \(end!)")) {
                    Button(L("إدارة", "Manage")) {
                        if let u = URL(string: "https://apps.apple.com/account/subscriptions") { UIApplication.shared.open(u) }
                    }.font(Fonts.sans(13, .bold)).foregroundColor(Palette.goldDeep)
                }
            } else {
                GroupRow(icon: "ph_star", color: TileGold, title: L("الخطة المجانية", "Free plan"),
                         desc: L("\(app.library.count) من \(Premium.freeDocs) مستندات", "\(app.library.count) of \(Premium.freeDocs) documents"), action: { pm.paywallOpen = true }) {
                    Text(L("اشترك", "Upgrade")).font(Fonts.sans(13, .bold)).foregroundColor(.white)
                        .padding(.horizontal, 14).padding(.vertical, 7).background(Capsule().fill(Lib.accent))
                }
            }
        }
        GroupLabel(L("البيانات", "Data"))
        SettingsGroup {
            GroupRow(icon: "ph_folder", color: TileGreen, title: L("أين تُحفظ ملاحظاتك", "Where your notes are stored"), desc: L("على هذا الجهاز فقط", "On this device only")) { EmptyView() }
        }
    }
}

// ---------------------------------------------------------------- مكوّنات الإعدادات

struct IconTile: View {
    let icon: String
    let color: Color
    var size: CGFloat = 32
    var body: some View {
        PhIcon(icon, .white, size * 0.55).frame(width: size, height: size)
            .background(RoundedRectangle(cornerRadius: size * 0.28, style: .continuous).fill(color))
    }
}

private struct Avatar: View {
    let name: String
    let size: CGFloat
    var body: some View {
        Text(String(name.prefix(1)).uppercased()).font(Fonts.sans(size * 0.42, .bold)).foregroundColor(.white)
            .frame(width: size, height: size).background(Circle().fill(Palette.navy))
    }
}

/// مدة الدراسة والراحة: قائمة بالمدد الجاهزة وآخر مدة مخصّصة، و«مخصّص…» يفتح نافذة لكتابتها.
private struct PomodoroDurationRow: View {
    @EnvironmentObject var app: AppController
    @State private var custom = false
    @State private var studyText = ""
    @State private var breakText = ""
    @State private var askSave: PomoPreset? = nil

    var body: some View {
        let presets = AppController.pomoPresets
        let saved: PomoPreset? = app.customPomo.flatMap { p -> PomoPreset? in presets.contains(p) ? nil : p }
        let current = PomoPreset(study: app.studyMin, rest: app.breakMin)
        GroupRow(icon: "ph_timer", color: TileGreen, title: L("الدراسة والراحة", "Study and break"),
                 desc: L("دراسة \(app.studyMin) دقيقة، ثم راحة \(app.breakMin) دقائق", "Study \(app.studyMin) min, then a \(app.breakMin)-min break")) {
            Menu {
                item(presets[0], L("بومودورو", "Pomodoro"), current)
                item(presets[1], nil, current)
                item(presets[2], nil, current)
                item(presets[3], L("جلسة طويلة", "Long session"), current)
                if let p = saved { item(p, L("مخصّص", "Custom"), current) }
                Divider()
                Button(L("مخصّص…", "Custom…")) {
                    let base = app.customPomo ?? current
                    studyText = "\(base.study)"; breakText = "\(base.rest)"
                    custom = true
                }
            } label: {
                HStack(spacing: 8) {
                    Text("\(app.studyMin) / \(app.breakMin)").font(Fonts.sans(14, .bold)).foregroundColor(Palette.textPrimary)
                        .environment(\.layoutDirection, .leftToRight)
                    PhIcon("ph_caret_down", Palette.textSecondary, 14)
                }
                .padding(.horizontal, 12).padding(.vertical, 8)
                .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Palette.background))
                .roundedBorder(Color(hex: 0xFFE4E0D6), radius: 12)
            }
            .accessibilityLabel(L("المدة: دراسة \(app.studyMin) وراحة \(app.breakMin)", "Duration: study \(app.studyMin), break \(app.breakMin)"))
        }
        .alert(L("مدة مخصّصة", "Custom duration"), isPresented: $custom) {
            TextField(L("الدراسة (5–180 دقيقة)", "Study (5–180 min)"), text: $studyText).keyboardType(.numberPad)
            TextField(L("الراحة (1–60 دقيقة)", "Break (1–60 min)"), text: $breakText).keyboardType(.numberPad)
            Button(L("تم", "Done")) {
                let p = AppController.clampPomo(study: Int(studyText) ?? 25, rest: Int(breakText) ?? 5)
                app.setPomodoro(study: p.study, rest: p.rest)
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { askSave = p }
            }
            Button(L("إلغاء", "Cancel"), role: .cancel) {}
        } message: {
            Text(L("مدة الدراسة والراحة بالدقائق", "Study and break length in minutes"))
        }
        .alert(L("حفظ هذه المدة دائمًا؟", "Always keep this duration?"), isPresented: Binding(get: { askSave != nil }, set: { if !$0 { askSave = nil } })) {
            Button(L("حفظ دائمًا", "Always keep")) {
                if let p = askSave { app.saveCustomPomodoro(study: p.study, rest: p.rest) }
                askSave = nil
            }
            Button(L("هذه المرة فقط", "Just this time"), role: .cancel) { askSave = nil }
        } message: {
            Text(L("إذا حفظتها ستظهر في قائمة المدد في كل مرة بدل «مخصّص» السابقة.", "If you keep it, it appears in the durations list every time, replacing the previous “Custom”."))
        }
    }

    @ViewBuilder
    private func item(_ p: PomoPreset, _ note: String?, _ current: PomoPreset) -> some View {
        Button { app.setPomodoro(study: p.study, rest: p.rest) } label: {
            let title = "\(p.study) / \(p.rest)" + (note.map { "  ·  " + $0 } ?? "")
            if p == current { Label(title, systemImage: "checkmark") } else { Text(title) }
        }
    }
}

private struct GroupLabel: View {
    let text: String
    init(_ t: String) { text = t }
    var body: some View {
        Text(text).font(Fonts.sans(12, .bold)).foregroundColor(Palette.textSecondary).padding(.top, 18).padding(.bottom, 6).padding(.leading, 4)
    }
}

private struct SettingsGroup<C: View>: View {
    @ViewBuilder let content: () -> C
    var body: some View {
        VStack(spacing: 0) { content() }
            .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(Palette.surface))
            .roundedBorder(Color(hex: 0xFFF1EEE7), radius: 16)
    }
}

/// سطر حجم: اسمه وشرحه ونسبته، وتحته خط السحب بعلامة عند 100%.
private struct SizeSlider: View {
    let icon: String
    let color: Color
    let title: String
    let desc: String
    @Binding var value: CGFloat

    var body: some View {
        let r = AppController.sizeRange
        let pct = "\(Int((value * 100).rounded()))%"
        VStack(spacing: 4) {
            HStack(spacing: 12) {
                IconTile(icon: icon, color: color, size: 32)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(Fonts.sans(14, .bold)).foregroundColor(Palette.textPrimary)
                    Text(desc).font(Fonts.sans(12)).foregroundColor(Palette.textSecondary).fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 8)
                Text(pct).font(Fonts.sans(15, .bold)).foregroundColor(Palette.navy).monospacedDigit()
            }
            DrawnSlider(value: Binding(get: { Double(value) }, set: { value = CGFloat(($0 * 100).rounded() / 100) }),
                        range: Double(r.lowerBound)...Double(r.upperBound), step: 0.05, spoken: pct)
                .accessibilityLabel(title)
                .background {
                    // علامة الحجم الأصلي
                    GeometryReader { g in
                        let f = (1 - r.lowerBound) / (r.upperBound - r.lowerBound)
                        RoundedRectangle(cornerRadius: 1).fill(Palette.textSecondary.opacity(0.6)).frame(width: 2, height: 14)
                            .position(x: 14 + f * (g.size.width - 28), y: g.size.height / 2)
                    }
                }
                .padding(.leading, 44)
        }
        .padding(.horizontal, 14).padding(.vertical, 11)
    }
}

private struct GroupDivider: View {
    var body: some View { Rectangle().fill(Color(hex: 0xFFF1EEE7)).frame(height: 1).padding(.leading, 56) }
}

private struct GroupRow<Trailing: View>: View {
    let icon: String
    let color: Color
    let title: String
    var desc: String? = nil
    var action: (() -> Void)? = nil
    @ViewBuilder let trailing: () -> Trailing

    var body: some View {
        let row = HStack(spacing: 12) {
            IconTile(icon: icon, color: color, size: 32)
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(Fonts.sans(14, .bold)).foregroundColor(Palette.textPrimary)
                if let d = desc { Text(d).font(Fonts.sans(12)).foregroundColor(Palette.textSecondary).fixedSize(horizontal: false, vertical: true) }
            }
            Spacer(minLength: 8)
            trailing()
        }
        .padding(.horizontal, 14).padding(.vertical, 11)
        .contentShape(Rectangle())
        if let a = action { Button(action: a) { row } } else { row }
    }
}

private struct SwitchRow: View {
    let icon: String
    let color: Color
    let title: String
    let desc: String
    @Binding var isOn: Bool
    var body: some View {
        GroupRow(icon: icon, color: color, title: title, desc: desc) {
            Toggle("", isOn: $isOn).labelsHidden().tint(Palette.navy)
        }
    }
}

private struct Chevron: View {
    @EnvironmentObject var app: AppController
    var body: some View { Text(app.english ? "›" : "‹").font(.system(size: 20)).foregroundColor(Palette.textSecondary) }
}

private struct ValueChevron: View {
    let value: String
    var body: some View {
        HStack(spacing: 6) {
            Text(value).font(Fonts.sans(13)).foregroundColor(Palette.textSecondary).lineLimit(1)
            Chevron()
        }
    }
}

struct Segmented: View {
    @Environment(\.colorScheme) private var themeTick // يعيد الرسم عند تغيير الثيم
    let options: [String]
    let selected: Int
    var sizes: [CGFloat]? = nil
    let onSelect: (Int) -> Void
    var body: some View {
        HStack(spacing: 2) {
            ForEach(Array(options.enumerated()), id: \.offset) { i, o in
                Button { onSelect(i) } label: {
                    Text(o).font(Fonts.sans(sizes?[i] ?? 13, i == selected ? .bold : .regular))
                        .foregroundColor(i == selected ? .white : Palette.textPrimary)
                        .padding(.horizontal, 12).padding(.vertical, 6)
                        .background(RoundedRectangle(cornerRadius: 9).fill(i == selected ? Palette.navy : Color.clear))
                }
            }
        }
        .padding(3)
        .background(RoundedRectangle(cornerRadius: 11).fill(Palette.background))
    }
}

private struct ThemeCard: View {
    @EnvironmentObject var app: AppController
    let label: String
    /// nil = «تلقائي» (يتبع الجهاز).
    let theme: AppTheme?
    var body: some View {
        let sel = theme == nil ? app.themeFollowsSystem : (!app.themeFollowsSystem && app.theme == theme)
        Button { if let t = theme { app.setTheme(t) } else { app.setThemeSystem() } } label: {
            VStack(spacing: 8) {
                HStack(spacing: 0) {
                    if let t = theme {
                        preview(t)
                    } else {
                        preview(.light)
                        preview(.navy)
                    }
                }
                .frame(height: 90)
                .clipShape(RoundedRectangle(cornerRadius: 12))
                .roundedBorder(sel ? Palette.gold : Palette.divider, radius: 12, width: sel ? 3 : 1)
                Text(label).font(Fonts.sans(14, sel ? .bold : .regular)).foregroundColor(Palette.textPrimary)
            }
        }
        .frame(maxWidth: .infinity)
    }

    private func preview(_ t: AppTheme) -> some View {
        HStack(spacing: 0) {
            Rectangle().fill(t == .navy ? Color(hex: 0xFF0A0A0A) : Color.white).frame(width: 38)
            Rectangle().fill(t == .navy ? Color.black : Color(hex: 0xFFF5F7F8))
                .overlay(RoundedRectangle(cornerRadius: 4).fill(Lib.accent).frame(width: 30, height: 38).padding(10), alignment: .topLeading)
        }
    }
}


/// حذف الحساب نهائيًا (نفس DeleteAccountDialog في أندرويد).
private struct DeleteAccountSheet: View {
    @EnvironmentObject var app: AppController
    @ObservedObject var pm = Premium.shared
    @Environment(\.dismiss) private var dismiss
    @State private var sure = false
    @State private var deleting = false

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            PhIcon("ph_trash", Lib.exam, 26).frame(width: 52, height: 52).background(Circle().fill(Color(hex: 0xFFF8E7E6)))
            Text(L("حذف حسابك نهائيًا؟", "Delete your account for good?")).font(Fonts.display(20)).foregroundColor(Palette.textPrimary)
            (Text(L("سيُحذف حساب ", "The account ")) + Text(app.accountEmail ?? "").bold() + Text(L(" من Special notebook.\nلا يمكن التراجع عن الحذف.", " will be deleted from Special notebook.\nThis can’t be undone.")))
                .font(Fonts.sans(14)).foregroundColor(Palette.textSecondary)
            VStack(alignment: .leading, spacing: 8) {
                line(false, L("حسابك في Special notebook (البريد والاسم)", "Your Special notebook account (email and name)"))
                line(false, L("ربط تسجيل الدخول بـ Apple في هذا التطبيق", "The Sign in with Apple link in this app"))
                line(true, L("مستنداتك وملاحظاتك تبقى على هذا الجهاز", "Your documents and notes stay on this device"))
            }
            .padding(12).background(RoundedRectangle(cornerRadius: 14).fill(Palette.background))
            if pm.active && !pm.free && !pm.testMode {
                (Text(L("لديك اشتراك Premium فعّال. ", "You have an active Premium subscription. ")).bold()
                 + Text(L("حذف الحساب لا يلغي الاشتراك؛ ألغه من إعدادات App Store.", "Deleting your account doesn’t cancel it; cancel it in App Store settings.")))
                    .font(Fonts.sans(13)).foregroundColor(Palette.textPrimary)
            }
            Toggle(isOn: $sure) {
                Text(L("أفهم أن حذف الحساب نهائي", "I understand deleting my account is permanent")).font(Fonts.sans(13, .bold)).foregroundColor(Palette.textPrimary)
            }
            .tint(Lib.exam)
            HStack(spacing: 10) {
                Button { dismiss() } label: {
                    Text(L("إلغاء", "Cancel")).font(Fonts.sans(15, .bold)).foregroundColor(Palette.textPrimary)
                        .frame(maxWidth: .infinity).padding(.vertical, 13)
                        .background(RoundedRectangle(cornerRadius: 14).stroke(Palette.divider, lineWidth: 1))
                }
                Button {
                    deleting = true
                    Task { @MainActor in
                        if await app.deleteAccount() {
                            app.say(.done, L("حُذف حسابك من Special notebook. ملاحظاتك باقية على هذا الجهاز", "Your Special notebook account was deleted. Your notes stay on this device"))
                            dismiss()
                        }
                        deleting = false
                    }
                } label: {
                    Text(L("حذف الحساب", "Delete account")).font(Fonts.sans(15, .bold)).foregroundColor(.white)
                        .frame(maxWidth: .infinity).padding(.vertical, 13)
                        .background(RoundedRectangle(cornerRadius: 14).fill(Lib.exam.opacity(sure && !deleting ? 1 : 0.4)))
                }
                .disabled(!sure || deleting)
            }
        }
        .padding(24)
        .frame(maxWidth: 420)
        .background(Palette.surface)
        .presentationDetents([.medium, .large])
        .environment(\.layoutDirection, .leftToRight)
    }

    private func line(_ kept: Bool, _ t: String) -> some View {
        HStack(spacing: 8) {
            Text(kept ? "✓" : "✕").font(Fonts.sans(13, .bold)).foregroundColor(kept ? Color(hex: 0xFF1F7A4D) : Lib.exam)
            Text(t).font(Fonts.sans(13)).foregroundColor(Palette.textPrimary)
        }
    }
}
