import SwiftUI
import PDFKit
import PhotosUI
import UniformTypeIdentifiers

enum ReaderSheet: Identifiable {
    case jump, addPage, link, audio, split, export, colorPicker, toText, lassoToText, changeFont, autoFont
    var id: String { "\(self)" }
}

struct ReaderScreen: View {
    @ObservedObject var session: DocSession
    @EnvironmentObject var app: AppController
    var part: ReaderPart = .whole
    /// ارتفاع الشريط المشترك فوق هذه الصفحة (part == .page).
    var barTop: CGFloat = 0
    /// ارتفاع الشريط حين يُقاس (part == .chrome).
    var onBar: ((CGFloat) -> Void)? = nil
    /// آخر ارتفاع لشريط الأدوات: فلا يتغير مقاس العارض بعد أول رسم.
    static var lastBar: CGFloat = 66
    /// لقطات العرض: تفتح نافذة اختيار المستند الثاني.
    static var demoSplitPick = false

    var body: some View {
        if let f = session.failed {
            VStack(spacing: 8) {
                Text(L("تعذر فتح «\(session.title)»", "Could not open “\(session.title)”")).font(Fonts.sans(18, .bold)).foregroundColor(Palette.textPrimary)
                Text(f).font(Fonts.sans(14)).foregroundColor(Palette.textSecondary)
                HStack(spacing: 10) {
                    NavyButton(label: L("إغلاق التبويب", "Close tab")) { app.closeTab(session.id) }
                    NavyButton(label: L("المكتبة", "Library"), filled: false) { app.activate(nil) }
                }
                .padding(.top, 8)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(Palette.desk)
        } else if session.isMap {
            MindMapView(session: session, standalone: true)
        } else {
            ReaderContent(session: session, part: part, barTop: barTop, onBar: onBar)
        }
    }
}

private struct ReaderContent: View {
    @ObservedObject var session: DocSession
    let part: ReaderPart
    let barTop: CGFloat
    let onBar: ((CGFloat) -> Void)?
    @EnvironmentObject var app: AppController
    @ObservedObject var audio = AudioNotes.shared
    @ObservedObject var af = AutoFont.shared
    @State private var sheet: ReaderSheet? = nil
    @State private var pdfPicker = false
    @State private var pdfAfter = 0
    @State private var trayOrigins = OriginMemo()
    /// آخر نافذة صور/ملصقات فُتحت: تبقى في مكانها أثناء انثنائها بعد الإغلاق
    @State private var lastTray = "stickers"
    /// إزاحة المستند بجانب درج الصفحات: أثناء الحركة بتحويل (offset، بلا إعادة تخطيط في كل إطار)،
    /// وبعد انتهائها هامش (padding، إعادة تخطيط مرة واحدة) فتظهر الصفحة كاملة دون أن يُقصّ جانبها.
    @State private var drawerShift: CGFloat = 0
    @State private var drawerPad: CGFloat = 0
    @State private var drawerToken = 0
    /// ارتفاع شريط الأدوات وهو عائم فوق الصفحة (آخر قياس: فلا يتغير مقاس العارض بعد أول رسم).
    @State private var barH = ReaderScreen.lastBar

    /// بلا تبويبات: الشريط عائم والصفحة تمر تحته.
    private var floating: Bool { !app.openAsTabs }
    private var under: CGFloat { floating && !app.focusMode ? (part == .page ? barTop : barH) : 0 }
    /// الصفحة نفسها وما يتبعها هنا، والشريط ولوحاته هنا (في الشاشة المقسومة كلٌّ وحده).
    private var hasPage: Bool { part != .chrome }
    private var hasChrome: Bool { part != .page }

    /// نافذة تسجيل المحاضرة (زرها في شريط الإدراج، وعدّادها في شريط الأدوات).

    /// شريط الأقلام الثاني مطلوب الآن (يظهر ما لم يكن شريط الإدراج مفتوحًا).
    private var penBarWanted: Bool {
        app.toolbarStyle == .penBar && app.penBarOpen && !app.lassoActive && !app.shapeActive && !app.tapeActive && app.tool.isWriting
    }
    /// شريط عائم واحد في كل مرة: شريط الإدراج المفتوح يُخفي أشرطة الأقلام والأشكال والملاحظات والشريط اللاصق
    /// دون أن يُطفئ أدواتها، فتعود أشرطتها حين يُغلق. وتفعيل أي منها يُغلق شريط الإدراج.
    private var insertShown: Bool { session.insertBarOpen }
    private func closeInsert(_ on: Bool) { if on && session.insertBarOpen { session.insertBarOpen = false } }

    private var drawerSpace: CGFloat {
        UIScreen.main.bounds.width >= 1000 ? PagesDrawer.width + 24 : 0
    }

    private func drawerMoved(_ open: Bool) {
        drawerToken += 1
        let token = drawerToken
        var still = Transaction()
        still.disablesAnimations = true
        if open {
            let w = drawerSpace
            guard w > 0 else { return }
            withAnimation(Motion.shift) { drawerShift = w - drawerPad }
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.26) {
                guard token == drawerToken else { return }
                withTransaction(still) { drawerShift = 0; drawerPad = w }
            }
        } else {
            // الهامش يعود إزاحة في المكان نفسه، ثم تنزلق الإزاحة إلى الصفر
            withTransaction(still) { drawerShift += drawerPad; drawerPad = 0 }
            DispatchQueue.main.async {
                guard token == drawerToken else { return }
                withAnimation(Motion.shift) { drawerShift = 0 }
            }
        }
    }

    var body: some View {
        let s = session
        ZStack {
            // اختصارات لوحة المفاتيح للتبويب الظاهر فقط
            if hasChrome && app.focusId == s.id { ReaderKeyCommands(session: s) }
            VStack(spacing: 0) {
                // الشاشة المقسومة: مكان الشريط المشترك فوق الصفحة
                if !hasChrome { Color.clear.frame(height: barTop).allowsHitTesting(false) }
                if !app.focusMode && hasChrome {
                    ReaderTopBar(session: s, sheet: $sheet)
                        .barScaled(app.toolbarScale)
                        // خلف بطاقة الأدوات وحولها: نفس كحلي شريط الحالة والتبويبات (مثل أندرويد)
                        .frame(maxWidth: .infinity)
                        .background(alignment: .top) {
                            if floating {
                                // الصفحة تتلاشى تحت الساعة والبطارية
                                LinearGradient(colors: [Palette.readerDesk, Palette.readerDesk.opacity(0)], startPoint: .top, endPoint: .bottom)
                                    .frame(height: 14).allowsHitTesting(false)
                            } else {
                                Palette.chromeRail.ignoresSafeArea(edges: .horizontal)
                            }
                        }
                        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { h in
                            guard h > 1, h != barH else { return }
                            barH = h
                            ReaderScreen.lastBar = h
                            onBar?(h)
                        }
                        .onAppear { onBar?(barH) }
                        .zIndex(2)
                    if s.ocrRunning {
                        VStack(spacing: 0) {
                            Text(L("جارٍ قراءة النص… \(s.ocrProgress) / \(s.pageCount)", "Reading text… \(s.ocrProgress) / \(s.pageCount)"))
                                .font(Fonts.sans(12)).foregroundColor(Palette.navy).padding(.horizontal, 14).padding(.vertical, 6)
                                .frame(maxWidth: .infinity, alignment: .leading)
                            ProgressView(value: Double(s.ocrProgress), total: Double(max(1, s.pageCount))).tint(Palette.goldDeep)
                        }
                        .background(Palette.goldSoft)
                        .zIndex(1)
                    }
                }
                ZStack {
                    // على الشاشة العريضة: المستند ينزاح بجانب درج الصفحات بدل أن يُغطّى (انظر drawerMoved)
                    if hasPage {
                    PDFReaderView(session: s, topInset: under)
                        .padding(.leading, drawerPad)
                        .offset(x: drawerShift)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .clipped()
                        .padding(.top, -under)
                        .onChange(of: s.drawerOpen) { _, open in if part == .whole { drawerMoved(open) } }
                        .onAppear { if s.drawerOpen && part == .whole { drawerPad = drawerSpace } }
                    }
                    #if DEBUG
                    // اختبار التصغير: مساحة داخل الصفحة يقع فيها الإصبعان معًا
                    if ProcessInfo.processInfo.arguments.contains("-hamishPinch") && hasPage {
                        Color.clear.frame(width: 640, height: 640).allowsHitTesting(false)
                            .accessibilityElement().accessibilityIdentifier("pinch-area")
                    }
                    // اختبار الأشكال: مكان الصفحة على الشاشة
                    if ProcessInfo.processInfo.arguments.contains("-hamishPage") && hasPage { PageProbe(session: s) }
                    #endif
                    if hasPage && (part == .page || (!s.summaryOpen && !s.pageMenuOpen)) {
                        PageScrubber(session: s).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topTrailing)
                    }
                    if hasPage && !s.drawerOpen && app.toolVisible("readtimer") {
                        ReaderTimerBadge(docId: s.id).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomLeading)
                    }
                    if hasChrome { chromeLayers }
                    // نافذة مؤقت الدراسة العائمة (تُسحب إلى أي مكان فوق الصفحة).
                    // المؤقت واحد للتطبيق: في عرض مستندين تظهر نافذته في المستند النشط وحده
                    if hasChrome && !app.focusMode && s.id == app.focusId { FloatingTimerWindow() }
                    if hasChrome && !app.focusMode && (part == .chrome ? audio.recordingDoc != nil
                        : AudioNotes.showsWindow(s.id, recording: audio.recordingDoc, active: app.focusId, split: app.focusMode ? nil : app.splitId)) { FloatingRecordingWindow() }
                    // علامات نتائج البحث على حافة الصفحة (بجانب شريط التمرير)
                    if hasPage {
                    SearchHitRail(session: s)
                        .padding(.trailing, sidePad)
                    // رقم الصفحة في كبسولة عائمة تُسحب وتبهت حين لا تمرير
                    if !app.focusMode { PagePill(session: s, sheet: $sheet) }
                    // نسبة التكبير: تظهر أثناء التكبير فقط وتختفي بعد ثانيتين
                    ZoomPill(session: s)
                        .padding(.trailing, sidePad)
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                if hasPage && s.zoomBox != nil && !app.focusMode { ZoomPanel(session: s) }
            }
            if app.focusMode {
                HStack(spacing: 4) {
                    PomodoroControl()
                    Button { withAnimation(Motion.enter) { app.exitFocus() } } label: {
                        PhIcon("ph_focus_exit", Palette.textPrimary, 20,
                               app.readOnly ? L("الخروج من وضع القراءة فقط", "Exit read-only mode") : L("الخروج من وضع التركيز", "Exit focus mode"))
                            .frame(width: 40, height: 40)
                    }
                }
                .padding(.horizontal, 8).padding(.vertical, 4)
                .background(Capsule().fill(Palette.surface))
                .overlay(Capsule().stroke(Palette.divider, lineWidth: 1))
                .shadow(color: .black.opacity(0.15), radius: 6, y: 3)
                .padding(14)
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topTrailing)
            }
            if hasPage { pageBars }
            if hasChrome, let back = app.linkBack {
                HStack(spacing: 2) {
                    Button {
                        app.linkBack = nil
                        app.openPage(back.0, back.1)
                    } label: {
                        Text(L("↩ رجوع إلى \(app.entry(back.0)?.name ?? "") ص \(back.1 + 1)", "↩ Back to \(app.entry(back.0)?.name ?? "") p. \(back.1 + 1)"))
                            .font(Fonts.sans(14)).foregroundColor(Palette.navy).lineLimit(1).padding(.horizontal, 12).padding(.vertical, 10)
                    }
                    Button { app.linkBack = nil } label: { PhIcon("ph_close", Palette.textSecondary, 16).frame(width: 36, height: 36) }
                }
                .background(Capsule().fill(Palette.surface))
                .shadow(color: .black.opacity(0.15), radius: 6, y: 3)
                .padding(16)
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomTrailing)
            }
        }
        // قبل أول تسجيل فقط: تنبيه الإذن بالتسجيل
        .appDialog(isPresented: Binding(get: { hasPage && s.demoTranslate != nil }, set: { if !$0 { s.demoTranslate = nil } })) { close in
            TranslateWindow(text: s.demoTranslate ?? "", close: close).environmentObject(app)
        }
        .appDialog(isPresented: Binding(get: { hasPage && audio.noticeFor === s }, set: { if !$0 && audio.noticeFor === s { audio.noticeFor = nil } })) { close in
            NoticeCard(icon: "ph_mic", title: L("قبل أن تسجّل", "Before you record"),
                       text: L("تأكد أن لديك إذنًا بالتسجيل من المحاضر أو وفق أنظمة جامعتك.", "Make sure you have permission to record from the lecturer or under your university's rules."),
                       sub: L("كل ما تكتبه أثناء التسجيل يُربط بلحظته.", "Everything you write while recording is linked to its moment."),
                       confirm: L("بدء التسجيل", "Start recording"), onConfirm: { audio.acceptNotice() }, onCancel: close)
        }
        // القوائم المنسدلة تحت أزرار الأدوات (إعدادات الأداة، الأحجام، التحديد، الأشكال)
        .dropdownHost()
        .background { if hasPage { Palette.readerDesk } }
        .onChange(of: app.lassoActive) { _, on in if !on { s.lassoSel = nil; s.lassoArea = nil } }
        // إضافة صفحة: نافذة كبيرة مثل أندرويد
        .bigSheet(isPresented: Binding(get: { sheet?.id == "addPage" }, set: { if !$0 { sheet = nil } }), width: 0.92, height: 0.9, maxHeight: 900, maxWidth: 1040) {
            TemplatePickerSheet(mode: .addPage, initial: Templates.choiceFor(s.id), onPdf: { atEnd in
                pdfAfter = atEnd ? s.pageCount - 1 : s.currentPage
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { pdfPicker = true }
            }) { choice, _, atEnd in
                s.addBlankPage(after: atEnd ? s.pageCount - 1 : s.currentPage, kind: choice.kind, color: choice.color, size: choice.points)
            }
            .environmentObject(app)
        }
        .onReceive(app.objectWillChange) { _ in
            guard ReaderScreen.demoSplitPick, hasChrome else { return }
            ReaderScreen.demoSplitPick = false
            sheet = .split
        }
        // المستند الثاني للشاشة المقسومة
        .bigSheet(isPresented: Binding(get: { sheet?.id == "split" }, set: { if !$0 { sheet = nil } }), width: 0.9, height: 0.9, maxHeight: 690, maxWidth: 560) {
            SplitPickerSheet(current: s.id) { app.openSplit($0) }.environmentObject(app)
        }
        // تجميل خط اليد: نافذة في وسط الشاشة بتصميم البطاقات (مثل أندرويد)
        .bigSheet(isPresented: Binding(get: { sheet?.id == "autoFont" }, set: { if !$0 { sheet = nil } }), width: 0.94, height: 0.9, maxHeight: 900, maxWidth: 560) {
            AutoFontSheet().environmentObject(app)
        }
        .sheet(item: Binding(get: { ["addPage", "audio", "autoFont", "split"].contains(sheet?.id ?? "") ? nil : sheet }, set: { sheet = $0 })) { sh in
            Group {
                switch sh {
                case .jump: PageJumpSheet(session: s)
                case .addPage: EmptyView()
                case .link: LinkSheet(session: s)
                case .audio: EmptyView()
                case .split: EmptyView()
                case .export: ShareExportSheet(docIds: [s.id])
                case .colorPicker: ColorPickerSheet()
                case .toText: HandwritingSheet(session: s)
                case .lassoToText: HandwritingSheet(session: s, lassoOnly: true)
                case .changeFont: ChangeFontSheet(session: s)
                case .autoFont: AutoFontSheet()
                }
            }
            .environmentObject(app)
            .environment(\.layoutDirection, .leftToRight)
        }
        .sheet(item: Binding(get: { hasPage ? s.editingBox : nil }, set: { s.editingBox = $0 })) { b in
            TextBoxSheet(session: s, box: b).environment(\.layoutDirection, .leftToRight)
        }
        .sheet(isPresented: Binding(get: { hasPage && s.fontPickRequest }, set: { s.fontPickRequest = $0 })) {
            FontLibrarySheet(sample: L("الميتوكوندريا", "Mitochondria"), current: TextPrefs.shared.font) { f in
                guard !f.isEmpty else { return }
                TextPrefs.shared.font = f
                if let t = s.inlineEditId ?? s.selectedBox { s.applyTextPrefs(to: t) }
            }
            .environmentObject(app)
        }
        .sheet(item: Binding(get: { hasPage ? s.editingNote : nil }, set: { s.editingNote = $0 })) { n in
            NoteSheet(session: s, note: n).environment(\.layoutDirection, .leftToRight)
        }
        .fullScreenCover(isPresented: Binding(get: { hasPage && s.mapOpen }, set: { s.mapOpen = $0; if !$0 { s.mapPlacing = nil } })) {
            MindMapView(session: s, standalone: false, placing: s.mapPlacing, onClose: { s.mapOpen = false; s.mapPlacing = nil })
                .environmentObject(app)
                .environment(\.layoutDirection, .leftToRight)
        }
        .fileImporter(isPresented: $pdfPicker, allowedContentTypes: [.pdf]) { r in
            if case .success(let u) = r { s.addPdfPages(from: u, after: pdfAfter) }
        }
    }

    /// ما تغطيه لوحة الملخصات أو خيارات الصفحة من يمين هذه الصفحة.
    private var sidePad: CGFloat {
        guard part == .whole else { return 0 }
        return session.summaryOpen ? 420 * Fonts.base + 12 : (session.pageMenuOpen ? 380 * Fonts.base + 12 : 0)
    }

    /// لوحات الشريط وأشرطته العائمة: الأدراج، نافذة الصور، شريط الأقلام والإدراج، التراجع.
    @ViewBuilder private var chromeLayers: some View {
        let s = session
        // الأدراج
        HStack(spacing: 0) {
            // تنزلق من حافتها مع تلاشٍ، والإغلاق أسرع (نفس Motion.drawerEnter/drawerExit في أندرويد)
            if s.drawerOpen { PagesDrawer(session: s).transition(.drawer(.leading)) }
            Spacer(minLength: 0)
            if s.summaryOpen { SummaryDrawer(session: s).transition(.drawer(.trailing)) }
            if s.pageMenuOpen { PageMenuDrawer(session: s, sheet: $sheet).transition(.drawer(.trailing)) }
        }
        .animation(Motion.enter, value: s.drawerOpen)
        .animation(Motion.enter, value: s.summaryOpen)
        .animation(Motion.enter, value: s.pageMenuOpen)
        // نافذة الصور والملصقات تخرج من فتحة عند زرها وتنثني عائدة إليها (مثل نوافذ الشريط)
        // تخرج من زرها (أسفل وسطه)، وإن لم يُعرف مكانه فمن مكان اللمسة
        let photosFrom = TrayAnchors.shared.rect("photos").map { CGPoint(x: $0.midX, y: $0.maxY) } ?? trayOrigins.point("photos", shown: s.trayMode == "photos")
        let stickersFrom = TrayAnchors.shared.rect("stickers").map { CGPoint(x: $0.midX, y: $0.maxY) } ?? trayOrigins.point("stickers", shown: s.trayMode == "stickers")
        // النافذة وحدها هي التي تنثني (لا الشاشة كلها)، ومكانها تحت زرها (trayPlacement في أندرويد)
        ZStack {
            if let mode = s.trayMode {
                SideTray(session: s, mode: mode).id(mode)
                    .transition(.edgeTray(mode == "photos" ? photosFrom : stickersFrom))
            }
        }
        .modifier(TrayPlacement(mode: s.trayMode ?? lastTray))
        .animation(Motion.enter, value: s.trayMode)
        .onChange(of: s.trayMode) { _, m in if let m { lastTray = m } }
        let undoShown = !app.focusMode && app.toolVisible("undo") && !s.drawerOpen
        // الأشرطة العائمة فوق الصفحة: لا تدفعها للأسفل، ولا تحجب منها إلا حدودها
        // البحث يظهر حتى في وضع القراءة فقط والتركيز
        if !app.focusMode || s.searchOpen {
            VStack(spacing: 0) {
                // شريط البحث العائم: في مكان شريط الإدراج وبنفس حركته
                if s.searchOpen {
                    ReaderSearchBar(session: s).padding(.top, 10).transition(.barExpand)
                }
                if app.focusMode {
                    EmptyView()
                } else if insertShown {
                    InsertBar(session: s, sheet: $sheet, undoShown: undoShown).padding(.top, 10).transition(.barExpand)
                } else {
                    if penBarWanted {
                        PenBar(sheet: $sheet, undoShown: undoShown).padding(.top, 10).transition(.barExpand)
                    }
                    // كل شريط يتمدد من الأعلى ويدفع ما تحته بنعومة (Motion.barEnter/barExit في أندرويد)
                    if app.shapeActive && !app.lassoActive { FloatingBarSlot(undo: undoShown) { ShapeBar() }.padding(.top, 10).transition(.barExpand) }
                    if app.stickyActive { FloatingBarSlot(undo: undoShown) { StickyBar(session: s) }.padding(.top, 10).transition(.barExpand) }
                    if app.tapeActive { FloatingBarSlot(undo: undoShown) { TapeBar(session: s) }.padding(.top, 10).transition(.barExpand) }
                }
            }
            // عرض ثابت بعرض الشاشة: كان عرض الحاوية يتغير من صفر (في الوسط) إلى العرض الكامل مع الحركة،
            // فيدخل الشريط منزلقًا من الجانب ويخرج إليه. الآن يظهر في مكانه وينزل من أعلاه فقط
            // هامش 10 فوق كل شريط جزء منه (كما في أندرويد: padding(top = 10.dp) داخل الشريط)،
            // فيُكشف مع الشريط ويظهر الشريط بعده بلحظة، وبين شريطين متتاليين 10 أيضًا
            .frame(maxWidth: .infinity, alignment: .top)
            .barScaled(app.toolbarScale)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
            // تتوسط المساحة المتبقية للصفحة فقط: لا تظهر فوق لوحة الصفحات أو الملخصات أو خيارات الصفحة
            .padding(.leading, s.drawerOpen ? PagesDrawer.width + 12 : 0)
            .padding(.trailing, s.summaryOpen ? 420 * Fonts.base + 12 : (s.pageMenuOpen ? 380 * Fonts.base + 12 : 0))
            .animation(Motion.shift, value: s.drawerOpen)
            .animation(Motion.shift, value: s.summaryOpen)
            .animation(Motion.shift, value: s.pageMenuOpen)
            .animation(Motion.enter, value: app.penBarOpen)
            .animation(Motion.enter, value: s.insertBarOpen)
            .animation(Motion.enter, value: s.searchOpen)
            .animation(Motion.enter, value: app.shapeActive)
            .animation(Motion.enter, value: app.stickyActive)
            .animation(Motion.enter, value: app.tapeActive)
            .animation(Motion.enter, value: app.tool)
            .animation(Motion.enter, value: app.lassoActive)
            // تفعيل أداة لها شريط (أو اختيار قلم وشريطه مطلوب) يُغلق شريط الإدراج فيظهر شريطها
            .onChange(of: penBarWanted) { _, on in closeInsert(on) }
            .onChange(of: app.shapeActive) { _, on in closeInsert(on) }
            .onChange(of: app.stickyActive) { _, on in closeInsert(on) }
            .onChange(of: app.tapeActive) { _, on in closeInsert(on) }
            .onChange(of: app.leftToolPick) { _, _ in closeInsert(penBarWanted) }
        }
        // التراجع والإعادة: نافذة عائمة في أقصى يسار الصفحة دائمًا، تختفي مع درج الصفحات
        ZStack {
            if undoShown {
                UndoRedoWindow(session: s)
                    .environment(\.layoutDirection, .leftToRight)
                    .padding(.leading, 12).padding(.top, 10)
                    .barScaled(app.toolbarScale)
                    .transition(.opacity)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .environment(\.layoutDirection, .leftToRight)
        .animation(Motion.enter, value: s.drawerOpen)
    }

    /// أشرطة العناصر المحددة في الصفحة، ومشغّل التسجيل.
    @ViewBuilder private var pageBars: some View {
        let s = session
        // أشرطة العنصر المحدد: فوق العنصر مباشرة (وتحته إن لم يتسع فوقه)، وتتبعه مع التمرير والتكبير
        ZStack {
            if let sel = s.lassoSel, let idx = s.index(of: sel.pageId), let r = s.lassoBounds() {
                AnchoredBar(session: s, anchor: .page(idx, r), visible: !s.barHidden, room: sel.strokes.isEmpty ? 0 : LassoFrame.gap + 8) { LassoBar(session: s, sheet: $sheet) }
            } else if let a = s.lassoArea, let idx = s.index(of: a.pageId) {
                AnchoredBar(session: s, anchor: .page(idx, a.box)) { AreaBar(session: s) }
            }
            if let ts = s.textSel {
                AnchoredBar(session: s, anchor: .selection(ts), visible: !s.selecting) { TextSelectionBar(session: s) }
            } else if let ws = s.wordSel, let r = s.wordSelRect(ws) {
                AnchoredBar(session: s, anchor: .page(ws.page, r), visible: !s.selecting) { TextSelectionBar(session: s) }
            }
            if let ap = s.altPopup, let ar = s.altRect(ap) {
                AnchoredBar(session: s, anchor: .page(ar.0, ar.1)) { AltWordBar(session: s, popup: ap) }
            }
            if let pp = s.pasteAt, s.lassoSel == nil {
                AnchoredBar(session: s, anchor: .page(pp.page, CGRect(x: pp.at.x, y: pp.at.y - 8, width: 0, height: 8))) { PasteBar(session: s, point: pp) }
            }
            if let id = s.selectedImage, let im = s.data.images.first(where: { $0.id == id }), let idx = s.index(of: im.page) {
                AnchoredBar(session: s, anchor: .page(idx, im.bounds), visible: !s.barHidden, room: ImageSelectionView.reach) { ImageBar(session: s) }
            }
            if s.inlineEditId == nil, let id = s.selectedBox, let b = s.data.boxes.first(where: { $0.id == id }), let idx = s.index(of: b.page) {
                AnchoredBar(session: s, anchor: .page(idx, CGRect(x: b.x, y: b.y, width: b.w, height: s.boxHeight(b))), visible: !s.barHidden) { TextBoxBar(session: s) }
            }
            if let id = s.selectedNote, let n = s.data.notes.first(where: { $0.id == id }), let idx = s.index(of: n.page) {
                AnchoredBar(session: s, anchor: .page(idx, CGRect(x: n.x, y: n.y, width: n.w, height: n.h)), visible: !s.barHidden) { NoteBar(session: s) }
            }
            // «تم التحويل»: تحت السطر الذي حُوّل؛ وبقية حالات التحويل صغيرة أسفل الشاشة
            if AutoFont.shared.preview == nil, let lb = AutoFont.shared.lastBox, lb.0 == s.id,
               let b = s.data.boxes.first(where: { $0.id == lb.1 }), let idx = s.index(of: b.page) {
                AnchoredBar(session: s, anchor: .page(idx, CGRect(x: b.x, y: b.y, width: b.w, height: s.boxHeight(b))), preferBelow: true) { AutoFontChip(session: s) }
            } else {
                AutoFontChip(session: s)
                    .frame(maxHeight: .infinity, alignment: .bottom).padding(12)
                    .padding(.bottom, s.zoomBox != nil ? 230 : 0)
            }
        }
        // سحب عنصر يخفي شريطه، وضغطة مطوّلة عليه تُظهره مرة أخرى
        .onReceive(NotificationCenter.default.publisher(for: .itemDragBegan)) { _ in if !s.barHidden { s.barHidden = true } }
        .onReceive(NotificationCenter.default.publisher(for: .itemHold)) { _ in if s.barHidden { s.barHidden = false } }
        // أداة أخرى: شريط العنصر المحدد (نص، ملاحظة، صورة) يُغلق، فلا تتراكم الأشرطة فوق بعضها
        .onChange(of: "\(app.tool)|\(app.lassoActive)|\(app.shapeActive)|\(app.stickyActive)|\(app.tapeActive)") { _, _ in
            if s.selectedBox != nil { s.selectedBox = nil }
            if s.selectedNote != nil { s.selectedNote = nil }
            if s.selectedImage != nil { s.selectedImage = nil }
            if !app.lassoActive && s.lassoSel != nil { s.lassoSel = nil }
            if !app.lassoActive && s.lassoArea != nil { s.lassoArea = nil }
        }
        if let rec = audio.playing, rec.0 == s.id {
            AudioPlayerBar(docId: s.id, rec: rec.1).frame(maxHeight: .infinity, alignment: .bottom).padding(16)
        }
    }
}

// ---------------------------------------------------------------- شريط الأدوات العلوي

private struct ReaderTopBar: View {
    @ObservedObject var session: DocSession
    @EnvironmentObject var app: AppController
    @ObservedObject var pm = Premium.shared
    @ObservedObject var af = AutoFont.shared
    @Binding var sheet: ReaderSheet?
    @State private var settingsFor: String? = nil
    @State private var lassoMenu = false
    @State private var autoFont = false
    /// عرض البطاقة: على الضيقة زر المكتبة أيقونة بلا اسم
    @State private var cardWidth = UIScreen.main.bounds.width

    var body: some View {
        // بطاقة الأدوات (B6) على الجهاز اللوحي (مثل أندرويد):
        // الطرف الأول: الصفحات، العلامة، المؤقت، القراءة فقط؛ الطرف الآخر: الملاءمة، «⋮»، الملخصات.
        // أدوات الكتابة في منتصف الشريط تمامًا، و«⌄» الإدراج آخرها دائمًا.
        let fitAll = app.toolbarScale < 0.9
        CenteredBar {
            startGroup.environment(\.chromeScale, 1.14)
            Group {
                if fitAll {
                    // الحجم الصغير (الإعدادات ← المظهر): كل الأدوات في سطر واحد بلا تمرير، تصغر لتتسع
                    FitToWidth { HStack(spacing: 0) { coreGroup; insertArrow } }
                } else {
                    // إن اتسعت الأدوات كلها فهي في المنتصف تمامًا، وإلا تتمرر وحدها بتلاشٍ عند الطرفين
                    ViewThatFits(in: .horizontal) {
                        HStack(spacing: 0) { coreGroup; insertArrow }.fixedSize()
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 0) { coreGroup; insertArrow }
                        }
                        .fixedSize(horizontal: false, vertical: true)
                        .mask(HStack(spacing: 0) {
                            LinearGradient(colors: [.clear, .black], startPoint: .leading, endPoint: .trailing).frame(width: 18)
                            Color.black
                            LinearGradient(colors: [.black, .clear], startPoint: .leading, endPoint: .trailing).frame(width: 18)
                        })
                    }
                }
            }
            .environment(\.chromeScale, 1.14)
            endGroup
        }
        .padding(.horizontal, 2).frame(height: Chrome.bar)
        .background(RoundedRectangle(cornerRadius: Chrome.toolbarRadius, style: .continuous).fill(Palette.chromeBg)
            .shadow(color: .black.opacity(app.openAsTabs ? 0 : 0.24), radius: 7, y: 3))
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { cardWidth = $0 }
        .tourAnchor("toolbar")
        .padding(.horizontal, 12).padding(.top, app.openAsTabs ? 0 : 4).padding(.bottom, app.openAsTabs ? 8 : 4)
        // أداة من اليسار: الدرج ومربع النص المفتوح يُغلقان (النص والملاحظة أطفأهما AppController)
        .onChange(of: app.leftToolPick) { _, _ in
            if s.trayMode != nil { s.trayMode = nil }
            if s.inlineEditId != nil { s.finishInlineEdit() }
        }
    }

    /// الطرف الأول: درج الصفحات، ثم العلامة والمؤقت والقراءة فقط.
    private var startGroup: some View {
        HStack(spacing: 0) {
            // بلا تبويبات: العودة إلى المكتبة من هنا
            if !app.openAsTabs && s.id == app.focusId {
                Button { app.activate(nil) } label: {
                    HStack(spacing: 7) {
                        PhIcon("ph_books_fill", Palette.chromeFg, 20).modifier(ToolIconSize())
                        if cardWidth >= 1000 { Text(L("المكتبة", "Library")).font(Fonts.sans(14, .bold)).foregroundColor(Palette.chromeFg).lineLimit(1).fixedSize() }
                    }
                    .padding(.horizontal, 12).frame(minWidth: 48).frame(height: Chrome.bar).contentShape(Rectangle())
                }
                .buttonStyle(PressScale())
                .accessibilityLabel(L("المكتبة", "Library"))
                .accessibilityIdentifier("reader-library")
                ToolbarSep()
            }
            chromeButton(on: s.drawerOpen, bg: Palette.chromeChip) { s.drawerOpen.toggle() } content: {
                PhIcon(s.drawerOpen ? "ph_pages_fill" : "ph_pages", chromeTint(s.drawerOpen), 24)
            }
            if v("bookmark") || v("timer") || v("focus") { ToolbarSep() }
            if v("bookmark") {
                let marked = s.isBookmarked(cur)
                TBtn(selected: marked, action: { s.toggleBookmark(cur) }) {
                    PhIcon(marked ? "ph_bookmark_fill" : "ph_bookmark", chromeTint(marked), 22, L("علامة مرجعية", "Bookmark"))
                }
            }
            // مؤقت الدراسة: زر يبدأه ويُظهر نافذته العائمة فوق الصفحة
            if v("timer") { TimerToolbarButton() }
            if v("focus") {
                // زر العين: وضع القراءة فقط (وضع التركيز في قائمة الصفحة)
                TBtn(selected: app.readOnly, action: {
                    s.drawerOpen = false; s.summaryOpen = false
                    withAnimation(Motion.enter) { app.toggleReadOnly() }
                }) { PhIcon("ph_eye", chromeTint(app.readOnly), 22, L("وضع القراءة فقط", "Read-only mode")) }
            }
        }
    }

    /// الطرف الآخر: ملاءمة الصفحة، «⋮» خيارات الصفحة، وزر الملخصات مع عدد التمييزات.
    private var endGroup: some View {
        HStack(spacing: 0) {
            if v("fit") {
                TBtn(action: { s.fitHook?() }) { PhIcon("ph_fit", Palette.chromeFg, 22, L("ملاءمة الصفحة", "Fit page")) }
                    .environment(\.chromeScale, 1.14)
            }
            ToolbarSep()
            moreButton
            if app.summariesOn {
                ToolbarSep()
                ZStack(alignment: .topTrailing) {
                    chromeButton(on: s.summaryOpen, bg: Palette.chromeChip) {
                        if s.summaryOpen || pm.require(.summaries) {
                            s.summaryOpen.toggle()
                            if s.summaryOpen { s.pageMenuOpen = false; s.trayMode = nil }
                        }
                    } content: {
                        ZStack(alignment: .topTrailing) {
                            PhIcon(s.summaryOpen ? "ph_summary_fill" : "ph_summary", chromeTint(s.summaryOpen), 24)
                            if !pm.active { PremiumBadge(size: 13).offset(x: 8, y: -8) }
                        }
                    }
                    let n = s.data.marks.count
                    if n > 0 {
                        Text(n > 99 ? "99" : "\(n)").font(Fonts.sans(9, .bold)).foregroundColor(Palette.chromeOnChip)
                            .frame(width: 18, height: 18).background(Circle().fill(Palette.chromeChip))
                            .overlay(Circle().stroke(Palette.chromeBg, lineWidth: 2))
                            .offset(x: -1, y: 3)
                    }
                }
            }
        }
    }

    private var s: DocSession { session }
    /// أداة من القسم الأوسط نشطة (الدرج، النص، الملاحظة): أدوات اليسار لا تظهر مختارة معها.
    private var insertOn: Bool { app.textActive || app.stickyActive || s.trayMode != nil || s.inlineEditId != nil }

    private var cur: Int { session.currentPage }
    private func v(_ id: String) -> Bool { app.toolVisible(id) }
    private var dim: Color { Palette.chromeMuted.opacity(0.35) }
    @ViewBuilder private var coreGroup: some View {
                    // الأدوات الأساسية
                    if app.toolbarStyle == .penBar {
                        let writing = app.tool.isWriting && !app.lassoActive && !app.shapeActive && !app.tapeActive && !insertOn
                        let shown = app.tool.isWriting ? app.tool : app.lastWriting
                        TBtn(selected: writing, action: {
                            if !writing { app.pickLeft(); app.shapeActive = false; app.selectTool(shown); app.penBarOpen = true } else { app.penBarOpen.toggle() }
                        }) { ToolGlyph(tool: shown, selected: writing) }
                        .tourAnchor("pen")
                    } else {
                        let penSel = app.tool.isPen && !app.lassoActive && !app.shapeActive && !app.tapeActive && !insertOn
                        let shownPen = app.tool.isPen ? app.tool : app.lastPen
                        toolSlot(shownPen, id: "pen", selected: penSel).tourAnchor("pen")
                        toolSlot(.highlighter, id: "hl", selected: app.tool == .highlighter && !app.lassoActive && !insertOn)
                    }
                    toolSlot(.eraser, id: "er", selected: app.tool == .eraser && !app.lassoActive && !insertOn)
                    toolSlot(.laser, id: "ls", selected: app.tool == .laser && !app.lassoActive && !insertOn)
                    if v("lasso") {
                        TBtn(selected: app.lassoActive, action: {
                            // نقرة تفعّل التحديد، ونقرة ثانية تفتح إعداداته
                            if app.lassoActive { lassoMenu = true } else {
                                app.pickLeft()
                                app.lassoActive = true
                                app.shapeActive = false
                                app.tapeActive = false
                                app.say(.tip, L("أحِط بالقلم حول ما تريد تحديده، ونقرة ثانية على الزر لإعداداته", "Draw around what you want to select; tap the button again for options"))
                            }
                        }) { PhIcon(app.lassoRect ? "ph_select_rect" : "ph_lasso", chromeTint(app.lassoActive)) }
                        .dropdown(isPresented: $lassoMenu, fromEdge: true) {
                            LassoMenuContent(session: s, sheet: $sheet, onClose: { lassoMenu = false }, onOff: { lassoMenu = false; app.lassoActive = false; s.lassoSel = nil }).environmentObject(app)
                        }
                    }
                    if v("shapetool") {
                        TBtn(selected: app.shapeActive && !app.lassoActive, action: {
                            if app.shapeActive && !app.lassoActive { app.shapeActive = false } else {
                                app.pickLeft()
                                app.lassoActive = false
                                if !app.tool.isWriting { app.selectTool(app.lastPen) }
                                app.tapeActive = false
                                app.shapeActive = true
                            }
                        }) { PhIcon("ph_shapes", chromeTint(app.shapeActive && !app.lassoActive)) }
                    }
                    if v("tape") {
                        // الشريط اللاصق: سحب القلم يضع شريطًا يخفي ما تحته، ونقرة عليه تكشفه أو تخفيه
                        TBtn(selected: app.tapeActive, action: {
                            // نقرة ثانية: تطفئ الأداة (نافذة الإعدادات تُفتح من أيقونتها في شريط الشريط اللاصق فقط)
                            if app.tapeActive { app.tapeActive = false; app.tapeMenuOpen = false } else {
                                app.pickLeft()
                                s.trayMode = nil
                                if s.inlineEditId != nil { s.finishInlineEdit() }
                                app.lassoActive = false
                                s.lassoSel = nil
                                app.shapeActive = false
                                app.penBarOpen = false
                                if !app.tool.isWriting { app.selectTool(app.lastPen) }
                                app.tapeActive = true
                                app.say(.tip, L("اسحب بالقلم فوق الكلمات لتغطيتها، وانقر على الشريط لتكشف ما تحته", "Drag the pen over words to cover them; tap the tape to reveal what is under it"))
                            }
                        }) { PhIcon("ph_tape", chromeTint(app.tapeActive)) }
                    }
                    // في نمط «شريط الأقلام» ينتقل إلى شريط القلم
                    if v("autofont") && app.toolbarStyle != .penBar {
                        TBtn(selected: af.on, toggle: true, locked: !pm.active, action: { if pm.require(.toText) { sheet = .autoFont } }) {
                            PhIcon("ph_beautify", af.on ? Palette.chromeFg : Palette.chromeMuted, 22, L("تجميل الخط", "Beautify handwriting"))
                        }
                    }
                    // الإصبع يكتب: يظهر فقط ما لم يُستخدم قلم Apple على الجهاز (ويبقى ما دام مفعّلًا كي يمكن إطفاؤه)،
                    // وهو في الإعدادات دائمًا
                    if !app.pencilSeen || app.fingerWrites {
                        TBtn(selected: app.fingerWrites, toggle: true, action: {
                            app.fingerWrites.toggle()
                            app.message(app.fingerWrites ? L("صار الإصبع يكتب · اسحب بإصبعين للتمرير", "Your finger now writes · drag with two fingers to scroll")
                                        : L("القلم يكتب، والإصبع للتمرير", "The pen writes; your finger scrolls"))
                        }) {
                            PhIcon(app.fingerWrites ? "ph_hand_pointing_fill" : "ph_hand_pointing", app.fingerWrites ? Palette.chromeFg : Palette.chromeMuted,
                                   22, L("الكتابة بالإصبع", "Write with finger"))
                        }
                    }
    }
    /// أدوات الإدراج (الصورة … المشاركة) في شريط عائم ثانٍ يفتحه هذا السهم.
    @ViewBuilder private var insertArrow: some View {
        if InsertBar.keys.contains(where: v) {
            ToolbarSep()
            TBtn(selected: s.insertBarOpen, toggle: true, action: {
                withAnimation(Motion.enter) { s.toggleInsert() }
            }) { PhIcon(s.insertBarOpen ? "ph_caret_up" : "ph_caret_down", Palette.chromeFg, 20, L("أدوات الإدراج", "Insert tools")) }
            .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { TrayAnchors.shared.set("arrow", $0) }
            .tourAnchor("insert")
        }
    }
    /// «⋮» خيارات الصفحة والإعدادات: ثابت دائمًا في آخر الشريط.
    private var moreButton: some View {
        TBtn(selected: s.pageMenuOpen, action: {
            s.pageMenuOpen.toggle()
            if s.pageMenuOpen { s.summaryOpen = false }
        }) { PhIcon("ph_more", chromeTint(s.pageMenuOpen)) }
    }

    /// زر على طرف بطاقة الأدوات: مربع بحواف ناعمة بدل الدائرة العائمة.
    private func chromeButton<C: View>(on: Bool, bg: Color, action: @escaping () -> Void, @ViewBuilder content: () -> C) -> some View {
        Button(action: action) {
            content().modifier(ToolIconSize())
                .frame(width: Chrome.chip, height: Chrome.chip)
                .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(on ? bg : Color.clear))
                .frame(width: 44, height: Chrome.bar)
                .contentShape(Rectangle())
                .padding(.horizontal, 2)
                .animation(Motion.enter, value: on)
        }
        .buttonStyle(PressScale(scale: 0.92))
    }

    /// زر أداة: نقرة تختارها، ونقرة ثانية على الأداة المختارة تفتح إعداداتها.
    private func toolSlot(_ t: Tool, id: String, selected: Bool) -> some View {
        TBtn(selected: selected, action: {
            if selected { settingsFor = id } else { app.selectToolWithHint(t) }
        }) { ToolGlyph(tool: t, selected: selected) }
        .dropdown(isPresented: Binding(get: { settingsFor == id && selected }, set: { if !$0 { settingsFor = nil } }), fromEdge: true) {
            ToolSettingsPanel(onCustomColor: { settingsFor = nil; sheet = .colorPicker })
                .environmentObject(app)
        }
    }
}

/// أيقونة الأداة: مملوءة عند الاختيار، مع نقطة بلونها.
struct ToolGlyph: View {
    @EnvironmentObject var app: AppController
    @Environment(\.onFloatingBar) private var onBar
    let tool: Tool
    let selected: Bool
    var body: some View {
        ZStack(alignment: .bottomTrailing) {
            PhIcon(selected ? filledIcon(tool.icon) : tool.icon, onBar ? barTint(selected) : chromeTint(selected), 22)
            if tool != .eraser {
                // الحبر الأبيض بحلقة رمادية، وإلا ضاع على خلفية الأداة المختارة
                let ink = app.colorFor(tool)
                Circle().fill(Color(hex: ink)).frame(width: 8, height: 8)
                    .overlay(Circle().stroke(InkOnBar.luminance(ink) > 0.85 ? Color(hex: 0xFF9AA3B2) : Color.white, lineWidth: 1.5)).offset(x: 3, y: 2)
            }
        }
    }
}

// ---------------------------------------------------------------- شريط الأقلام


private struct PenBar: View {
    @EnvironmentObject var app: AppController
    @ObservedObject var pm = Premium.shared
    @ObservedObject var af = AutoFont.shared
    @Binding var sheet: ReaderSheet?
    /// نافذة التراجع ظاهرة: الشريط يبدأ بعدها.
    let undoShown: Bool
    @State private var more = false
    @State private var barWidth: CGFloat = 0

    var body: some View {
        FloatingBarSlot(undo: undoShown) {
            VStack(spacing: 8) {
                // كبسولة عائمة في المنتصف بقدر أدواتها (كما في أندرويد)، وتتمرر فقط إن لم تتسع الشاشة
                ViewThatFits(in: .horizontal) {
                    row.fixedSize().modifier(BarCapsule())
                    ScrollView(.horizontal, showsIndicators: false) { row }.modifier(BarCapsule())
                }
                .fixedSize(horizontal: false, vertical: true)
                .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { barWidth = $0 }
                .tourAnchor("penBar")
                // شريط الأقلام المفضلة يأخذ عرض هذا الشريط نفسه
                if app.favPensOpen && barWidth > 0 { FavPensBar().frame(width: barWidth).transition(.barExpand) }
            }
            .animation(Motion.enter, value: app.favPensOpen)
        }
    }

    private var row: some View {
        let t = app.tool
        let inkPen = InkPens.contains(t) ? t : (InkPens.contains(app.lastPen) ? app.lastPen : .fountain)
        return HStack(spacing: 0) {
            // نقرة ثانية على الأداة المختارة تفتح إعداداتها تحتها مباشرة
            ForEach([inkPen, .pencil, .highlighter], id: \.self) { pt in
                let sel = pt == t
                TBtn(selected: sel, action: { if sel { more = true } else { app.pickLeft(); app.shapeActive = false; app.selectTool(pt) } }) { ToolGlyph(tool: pt, selected: sel) }
                    .dropdown(isPresented: Binding(get: { more && sel }, set: { if !$0 { more = false } }), fromEdge: true) {
                        ToolSettingsPanel(onCustomColor: { more = false; sheet = .colorPicker })
                            .environmentObject(app)
                    }
            }
            ToolbarSep()
            // النجمة تفتح شريط الأقلام المفضلة تحت هذا الشريط وتغلقه
            TBtn(action: { app.favPensOpen.toggle() }) {
                PhIcon(app.favPensOpen ? "ph_star_fill" : "ph_star", Palette.goldDeep, 20, L("أقلامي المفضلة", "Favorite pens"))
            }
            // تجميل الخط: خاصية للكتابة بالقلم (تعمل أو تتوقف)، والنقر يفتح إعداداتها
            if app.toolVisible("autofont") {
                TBtn(selected: af.on, toggle: true, locked: !pm.active, action: { if pm.require(.toText) { sheet = .autoFont } }) {
                    PhIcon("ph_beautify", af.on ? Palette.navyText : Palette.barMuted, 20, L("تجميل الخط", "Beautify handwriting"))
                }
            }
            ToolbarSep()
            ColorDots(onCustom: { sheet = .colorPicker })
            ToolbarSep()
            SizeSlots(tool: t)
            ToolbarSep()
            TBtn(action: { app.penBarOpen = false }) { PhIcon("ph_caret_up", Palette.barMuted, 20, L("إخفاء شريط الأقلام", "Hide pen bar")) }
        }
        .padding(.horizontal, 2).frame(height: Chrome.bar)
    }
}

// ---------------------------------------------------------------- شريط الإدراج

/// شريط الإدراج العائم: الصورة والملصقات والنص والملاحظات … والمشاركة، يفتحه السهم في شريط الأدوات.
/// بنفس شكل شريط الأقلام وحركته، وشريط عائم واحد فقط يظهر في كل مرة.
private struct InsertBar: View {
    /// الأدوات التي تنتقل إلى هذا الشريط (إن أُخفيت كلها من «تخصيص الشريط» يختفي السهم).
    static let keys = ToolCatalog.insertKeys

    @ObservedObject var session: DocSession
    @EnvironmentObject var app: AppController
    @ObservedObject var pm = Premium.shared
    @ObservedObject var audio = AudioNotes.shared
    @Binding var sheet: ReaderSheet?
    let undoShown: Bool
    @State private var textMenu = false

    private var s: DocSession { session }
    private func v(_ id: String) -> Bool { app.toolVisible(id) }

    var body: some View {
        FloatingBarSlot(undo: undoShown) {
            ViewThatFits(in: .horizontal) {
                row.fixedSize().modifier(BarCapsule())
                ScrollView(.horizontal, showsIndicators: false) { row }.modifier(BarCapsule())
            }
            .fixedSize(horizontal: false, vertical: true)
            .tourAnchor("insertBar")
        }
        // أداة من اليسار: نافذة النص المفتوحة تُغلق
        .onChange(of: app.leftToolPick) { _, _ in textMenu = false }
    }

    /// أداة إدراج نشطة: التحديد والأشكال والشريط اللاصق تتوقف، فيبقى زرها وحده مختارًا.
    private func enterInsert() {
        app.lassoActive = false
        s.lassoSel = nil
        app.shapeActive = false
        app.tapeActive = false
        app.penBarOpen = false
    }

    /// الصور أو الملصقات: يفتح الدرج (ويطفئ النص والملاحظة)، ونقرة ثانية تغلقه.
    private func openTray(_ mode: String) {
        s.summaryOpen = false
        if s.trayMode == mode { s.trayMode = nil; return }
        enterInsert()
        app.textActive = false
        app.stickyActive = false
        textMenu = false
        if s.inlineEditId != nil { s.finishInlineEdit() }
        s.trayMode = mode
    }

    private var row: some View {
        HStack(spacing: 0) {
            if v("image") {
                TBtn(selected: s.trayMode == "photos", action: { openTray("photos") }) {
                    PhIcon("ph_image", barTint(s.trayMode == "photos"), 22, L("صورة", "Image"))
                }
                .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { TrayAnchors.shared.set("photos", $0) }
            }
            if v("stickers") {
                TBtn(selected: s.trayMode == "stickers", action: { openTray("stickers") }) {
                    PhIcon("ph_sticker", barTint(s.trayMode == "stickers"), 22, L("ملصقات", "Stickers"))
                }
                .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { TrayAnchors.shared.set("stickers", $0) }
            }
            if v("text") {
                // نقرة تفعّل أداة النص، ونقرة ثانية (أو أثناء الكتابة في مربع) تفتح نافذة مربع النص
                let on = app.textActive || s.inlineEditId != nil
                TBtn(selected: on, action: {
                    if on { textMenu = true } else {
                        s.finishInlineEdit()
                        enterInsert()
                        s.trayMode = nil
                        app.stickyActive = false
                        app.textActive = true
                        app.say(.tip, L("انقر على الصفحة حيث تريد الكتابة، ونقرة ثانية على الزر لإعدادات النص", "Tap the page where you want to type; tap the button again for text options"))
                    }
                }) { PhIcon("ph_text", barTint(on), 22, L("نص", "Text")) }
                .dropdown(isPresented: $textMenu, fromEdge: true) {
                    TextToolWindow(session: s, onTurnOff: { textMenu = false; app.textActive = false; s.finishInlineEdit() })
                        .environmentObject(app)
                }
            }
            if v("sticky") {
                // يفتح شريط الملاحظات مكان هذا الشريط (شريط عائم واحد في كل مرة)
                TBtn(selected: app.stickyActive, action: {
                    if app.stickyActive { app.stickyActive = false } else {
                        enterInsert()
                        s.trayMode = nil
                        app.textActive = false
                        textMenu = false
                        if s.inlineEditId != nil { s.finishInlineEdit() }
                        app.stickyActive = true
                        app.say(.tip, L("اختر لونًا ثم انقر على الصفحة", "Pick a color and tap the page"))
                    }
                }) { PhIcon("ph_sticky_note", barTint(app.stickyActive), 22, L("ملاحظة لاصقة", "Sticky note")) }
            }
            if v("link") { TBtn(action: { sheet = .link }) { PhIcon("ph_link", Palette.barMuted, 22, L("رابط", "Link")) } }
            if v("split") {
                let on = app.splitId != nil
                TBtn(selected: on, locked: !pm.active, action: { if on { app.closeSplit() } else if pm.require(.split) { sheet = .split } }) {
                    PhIcon("ph_split", barTint(on), 22, L("عرض مستندين", "Split view"))
                }
            }
            if v("record") {
                let recHere = audio.recordingDoc == s.id
                TBtn(selected: recHere, locked: !pm.active && !recHere, action: { if recHere || pm.require(.record) { audio.toggleFromButton(s) } }) {
                    if recHere { Text(mmss(audio.elapsed)).font(Fonts.sans(12, .bold)).foregroundColor(Palette.ctxDanger) }
                    else { PhIcon("ph_mic", Palette.barMuted, 22, L("تسجيل", "Record")) }
                }
            }
            if v("zoomwin") {
                TBtn(selected: s.zoomBox != nil, action: {
                    if s.zoomBox != nil { s.zoomBox = nil } else {
                        let size = s.pageSize(s.currentPage)
                        let w = size.width * 0.4
                        s.zoomBox = ZoomBox(page: s.currentPage, x: size.width * (I18n.english ? 0.04 : 0.56), y: size.width * 0.12, w: w, h: w * 0.3)
                    }
                }) { PhIcon("ph_zoom_write", barTint(s.zoomBox != nil), 22, L("نافذة الكتابة المكبّرة", "Zoom window")) }
            }
            if v("addpage") { TBtn(action: { sheet = .addPage }) { PhIcon("ph_add_page", Palette.barMuted, 22, L("إضافة صفحة", "Add page")) } }
            // البحث: شريطه العائم يأخذ مكان هذا الشريط (والصفحات غير المقروءة تُقرأ تلقائيًا)
            if v("search") {
                TBtn(action: { withAnimation(Motion.enter) { s.openSearch() } }) { PhIcon("ph_search", Palette.barMuted, 22, L("بحث", "Search")) }
            }
            // القراءة الليلية انتقلت من شريط الأدوات إلى هنا
            if v("night") {
                TBtn(selected: app.nightPages, action: { app.nightPages.toggle() }) { PhIcon("ph_moon", barTint(app.nightPages), 22, L("القراءة الليلية", "Night reading")) }
            }
            if v("export") { TBtn(action: { s.flush(); sheet = .export }) { PhIcon("ph_export", Palette.barMuted, 22, L("مشاركة", "Share")) } }
        }
        .padding(.horizontal, 2).frame(height: Chrome.bar)
    }
}

/// نافذة عائمة صغيرة للتراجع والإعادة في أقصى يسار الصفحة (في العربية والإنجليزية)، تختفي مع درج الصفحات.
private struct UndoRedoWindow: View {
    @ObservedObject var session: DocSession
    var body: some View {
        let canUndo = !session.undoStack.isEmpty
        let canRedo = !session.redoStack.isEmpty
        let dim = Palette.barMuted.opacity(0.35)
        HStack(spacing: 0) {
            TBtn(enabled: canUndo, action: { session.undo() }) { PhIcon("ph_undo", canUndo ? Palette.barFg : dim, 22, L("تراجع", "Undo")) }
            TBtn(enabled: canRedo, action: { session.redo() }) { PhIcon("ph_redo", canRedo ? Palette.barFg : dim, 22, L("إعادة", "Redo")) }
        }
        .padding(.horizontal, 2).frame(height: Chrome.bar)
        .modifier(BarCapsule())
    }
}

/// يصغّر المحتوى إن كان أعرض من المساحة المتاحة (بدل قصّه أو تمريره)، واللمس يتبع الرسم.
struct FitToWidth<Content: View>: View {
    let content: Content
    @State private var natural: CGSize = .zero
    @State private var avail: CGFloat = 0

    init(@ViewBuilder content: () -> Content) { self.content = content() }

    var body: some View {
        let f = natural.width > 0 && avail > 0 ? min(1, avail / natural.width) : 1
        Color.clear
            .frame(maxWidth: .infinity)
            .frame(height: max(1, natural.height * f))
            .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { avail = $0 }
            .overlay {
                content
                    .fixedSize()
                    .onGeometryChange(for: CGSize.self) { $0.size } action: { natural = $0 }
                    .scaleEffect(f)
            }
    }
}

/// صف بثلاثة أجزاء (CenteredBar في أندرويد): الأول عند البداية، والأخير عند النهاية،
/// والأوسط في منتصف العرض تمامًا مهما اختلف عرض الطرفين (يأخذ ما يبقى بين أعرضهما).
struct CenteredBar: Layout {
    var gap: CGFloat = 4

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let sizes = subviews.map { $0.sizeThatFits(.unspecified) }
        let w = proposal.width ?? sizes.reduce(0) { $0 + $1.width } + gap * 2
        let side = CenteredBarMath.side(sizes.first?.width ?? 0, subviews.count > 2 ? sizes[2].width : 0)
        let cw = CenteredBarMath.centerWidth(total: w, side: side, gap: gap)
        let ch = subviews.count > 1 ? subviews[1].sizeThatFits(ProposedViewSize(width: cw, height: proposal.height)).height : 0
        return CGSize(width: w, height: max(sizes.map { $0.height }.max() ?? 0, ch))
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        guard subviews.count == 3 else {
            var x = bounds.minX
            for v in subviews { let s = v.sizeThatFits(.unspecified); v.place(at: CGPoint(x: x, y: bounds.midY - s.height / 2), proposal: .unspecified); x += s.width }
            return
        }
        let s0 = subviews[0].sizeThatFits(.unspecified)
        let s2 = subviews[2].sizeThatFits(.unspecified)
        let side = CenteredBarMath.side(s0.width, s2.width)
        let cw = CenteredBarMath.centerWidth(total: bounds.width, side: side, gap: gap)
        let s1 = subviews[1].sizeThatFits(ProposedViewSize(width: cw, height: bounds.height))
        subviews[0].place(at: CGPoint(x: bounds.minX, y: bounds.midY - s0.height / 2), proposal: ProposedViewSize(s0))
        subviews[2].place(at: CGPoint(x: bounds.maxX - s2.width, y: bounds.midY - s2.height / 2), proposal: ProposedViewSize(s2))
        let w1 = min(cw, s1.width)
        subviews[1].place(at: CGPoint(x: bounds.midX - w1 / 2, y: bounds.midY - s1.height / 2), proposal: ProposedViewSize(width: w1, height: s1.height))
    }
}

/// مقاسات بطاقات الواجهة (B6).
enum Chrome {
    /// حواف بطاقة الأدوات واللوحتين الجانبيتين.
    static let radius: CGFloat = 22
    /// ارتفاع كل الأشرطة: التبويبات، شريط الأدوات، شريط القلم، التراجع والإعادة، وبقية الأشرطة العائمة.
    static let bar: CGFloat = 48
    /// المربع خلف الأداة المختارة.
    static let chip: CGFloat = 40
    /// حواف الأشرطة العائمة فوق الصفحة: زاوية الزر (12) + الفراغ 4.
    static let barRadius: CGFloat = 16
    /// حواف شريط الأدوات: زاوية زر الطرف (14) + الفراغ 4، فتتوازى الخلفية المختارة مع حافة الشريط.
    static let toolbarRadius: CGFloat = 18
}

/// اللوحة الجانبية بطاقة بيضاء بحواف ناعمة، تبعد 12 عن الحافة وتبدأ تحت شريط الأدوات (B6).
struct ChromeCard: ViewModifier {
    let leading: Bool
    func body(content: Content) -> some View {
        let shape = RoundedRectangle(cornerRadius: Chrome.radius, style: .continuous)
        content
            .clipShape(shape)
            .background(shape.fill(Palette.surface).shadow(color: .black.opacity(0.10), radius: 6, y: 2))
            .padding(leading ? .leading : .trailing, 12)
            .padding(.top, 4).padding(.bottom, 12)
    }
}

/// شكل الأشرطة العائمة فوق الصفحة (القلم، الأشكال، الملاحظات، الشريط اللاصق): مستطيل بحواف ناعمة وظل خفيف،
/// أبيض في الفاتح وفحمي في الداكن، وأزرارها تعرف أنها عليه (onFloatingBar) فتختار ألوان الاختيار المناسبة.
struct BarCapsule: ViewModifier {
    func body(content: Content) -> some View {
        let shape = RoundedRectangle(cornerRadius: Chrome.barRadius, style: .continuous)
        content
            .environment(\.onFloatingBar, true)
            .background(shape.fill(Palette.barBg))
            .overlay(shape.stroke(Palette.barLine, lineWidth: 1))
            .clipShape(shape)
            .shadow(color: .black.opacity(0.15), radius: 6, y: 2)
            .contentShape(shape)
    }
}

/// ألوان الأداة الحالية ولون مخصص. في شريط القلم: الألوان في منطقة بعرض ثابت تُسحب أفقيًا لإظهار البقية،
/// وزر اللون المخصص ثابت بجانبها، فلا يتغير طول الشريط مع الأداة أو عدد الألوان.
struct ColorDots: View {
    @EnvironmentObject var app: AppController
    let onCustom: () -> Void
    @State private var allOpen = false

    var body: some View {
        // ثلاثة ألوان ظاهرة والبقية بالتمرير داخل قسمها، و«+» يعرضها كلها ومعها اللون المخصص
        let current = app.colorFor(app.tool)
        let palette = app.paletteFor(app.tool)
        let all = palette + app.customColors.filter { !palette.contains($0) }
        HStack(spacing: 0) {
            ColorStrip(colors: all, current: current) { app.setColor($0) }.id(app.tool)
            Button { allOpen = true } label: { PhIcon("ph_plus", Palette.barMuted, 18, L("كل الألوان", "All colors")).frame(width: 42, height: Chrome.bar).contentShape(Rectangle()) }
                .padding(.horizontal, 2)
                .dropdown(isPresented: $allOpen, fromEdge: true) {
                    VStack(alignment: .leading, spacing: 12) {
                        LazyVGrid(columns: Array(repeating: GridItem(.fixed(32), spacing: 14), count: 6), spacing: 12) {
                            ForEach(all, id: \.self) { col in
                                ColorSwatch(color: col, selected: col == current) { app.setColor(col); allOpen = false }
                            }
                        }
                        Button { allOpen = false; onCustom() } label: {
                            HStack(spacing: 6) {
                                PhIcon("ph_plus", Palette.textSecondary, 16)
                                Text(L("لون مخصص", "Custom color")).font(Fonts.sans(13)).foregroundColor(Palette.textPrimary)
                            }
                            .padding(6)
                        }
                    }
                    .padding(16)
                }
        }
    }
}

/// قسم الألوان في شريط القلم: ثلاثة ألوان وطرف الرابع، والبقية بالتمرير داخله وحده.
/// الطرف الذي وراءه ألوان مظلّل: خانة رمادية بظل خفيف في الفاتح، وتلاشٍ في لون الشريط في الداكن.
struct ColorStrip: View {
    let colors: [UInt32]
    let current: UInt32
    let onPick: (UInt32) -> Void
    @State private var content: CGRect = .zero
    @Environment(\.layoutDirection) private var direction
    static let width: CGFloat = 161

    var body: some View {
        let light = ThemeState.light
        ScrollViewReader { proxy in
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 0) {
                    ForEach(colors, id: \.self) { col in
                        ColorSwatch(color: col, selected: col == current) { onPick(col) }.frame(width: 42, height: Chrome.chip).padding(.horizontal, 2).id(col)
                    }
                }
                .onGeometryChange(for: CGRect.self) { $0.frame(in: .named("colorStrip")) } action: { content = $0 }
            }
            .coordinateSpace(name: "colorStrip")
            .frame(width: ColorStrip.width, height: Chrome.chip)
            .background(light ? Color(hex: 0xFFEEF1F5) : Color.clear)
            .overlay(alignment: .leading) { edge(true) }
            .overlay(alignment: .trailing) { edge(false) }
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
            // اللون المختار يبقى ظاهرًا: عند فتح الشريط، وعند تغيّره من قلم مفضل أو من «+»
            .onAppear { proxy.scrollTo(current, anchor: .center) }
            .onChange(of: current) { _, c in if !visible(c) { withAnimation(Motion.soft) { proxy.scrollTo(c, anchor: .center) } } }
        }
        .padding(.horizontal, 2)
    }

    private func visible(_ c: UInt32) -> Bool {
        guard let i = colors.firstIndex(of: c), content.width > 0 else { return false }
        let item: CGFloat = 46
        let off = CGFloat(i) * item
        let x: CGFloat = direction == .leftToRight ? content.minX + off : content.maxX - off - item
        return x >= -1 && x + item <= ColorStrip.width + 1
    }

    /// طرف وراءه ألوان أخرى.
    @ViewBuilder private func edge(_ leading: Bool) -> some View {
        let light = ThemeState.light
        let onLeft = leading == (direction == .leftToRight)
        let more = onLeft ? content.minX < -1 : content.maxX > ColorStrip.width + 1
        if more {
            let c = light ? Color.black.opacity(0.18) : Palette.barBg
            LinearGradient(colors: [c, c.opacity(0)], startPoint: onLeft ? .leading : .trailing, endPoint: onLeft ? .trailing : .leading)
                .environment(\.layoutDirection, .leftToRight)
                .frame(width: light ? 12 : 27)
                .allowsHitTesting(false)
        }
    }
}

/// لون القلم كما يُرى على الشريط: الحبر الأسود والرمادي يُفتَّحان في الداكن، والأبيض يُغمَّق في الفاتح. لا يغيّر لون الكتابة.
enum InkOnBar {
    private static func parts(_ c: UInt32) -> (Double, Double, Double) {
        (Double((c >> 16) & 0xFF) / 255, Double((c >> 8) & 0xFF) / 255, Double(c & 0xFF) / 255)
    }
    static func luminance(_ c: UInt32) -> Double {
        func lin(_ v: Double) -> Double { v <= 0.04045 ? v / 12.92 : pow((v + 0.055) / 1.055, 2.4) }
        let (r, g, b) = parts(c)
        return 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b)
    }
    static func shown(_ c: UInt32, light: Bool) -> UInt32 {
        let (r, g, b) = parts(c)
        let gray = max(r, g, b) - min(r, g, b) < 0.2
        let lum = luminance(c)
        if light && lum > 0.85 { return 0xFF9AA3B2 }
        if !light && gray && lum < 0.03 { return 0xFFF2F2F2 }
        if !light && gray && lum < 0.15 {
            func mix(_ v: Double) -> UInt32 { UInt32(((v + (1 - v) * 0.4) * 255).rounded()) }
            return 0xFF00_0000 | mix(r) << 16 | mix(g) << 8 | mix(b)
        }
        return c
    }
}

/// شريط الأقلام المفضلة: تحت شريط القلم وبعرضه وارتفاعه. نقرة تختار القلم بلونه وحجمه،
/// وضغط مطوّل يحذفه، و«+» يحفظ القلم الحالي.
private struct FavPensBar: View {
    @EnvironmentObject var app: AppController

    var body: some View {
        HStack(spacing: 0) {
            if app.presets.isEmpty {
                Text(L("اضغط + لحفظ القلم الحالي هنا", "Tap + to save the current pen here"))
                    .font(Fonts.sans(14)).foregroundColor(Palette.barMuted).lineLimit(1)
                    .padding(.horizontal, 14).frame(maxWidth: .infinity, alignment: .leading)
            } else {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 0) { ForEach(app.presets) { p in pen(p) } }
                }
                .frame(maxWidth: .infinity)
            }
            ToolbarSep()
            Button { withAnimation(Motion.soft) { app.addPreset() } } label: {
                PhIcon("ph_plus", .white, 17, L("حفظ القلم الحالي", "Save current pen"))
                    .frame(width: 32, height: 32).background(Circle().fill(Dlg.primary)).barItem().contentShape(Rectangle())
            }
            .buttonStyle(PressScale())
        }
        .padding(.horizontal, 2).frame(height: Chrome.bar)
        .modifier(BarCapsule())
    }

    private func pen(_ p: PenPreset) -> some View {
        let active = app.tool == p.tool && app.colorFor(p.tool) == p.color && app.sizeFor(p.tool) == p.size
        let shown = Color(hex: InkOnBar.shown(p.color, light: ThemeState.light))
        return Button { app.applyPreset(p) } label: {
            VStack(spacing: 2) {
                PhIcon(filledIcon(p.tool.icon), shown, 20, p.tool.title)
                PenWave().stroke(shown, style: StrokeStyle(lineWidth: PenWave.width(p), lineCap: .round)).frame(width: 32, height: 12)
            }
            .frame(width: Chrome.chip, height: Chrome.chip)
            .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(active ? Palette.barPresetChip : Color.clear))
            .frame(width: 42, height: Chrome.bar)
            .padding(.horizontal, 2)
            .contentShape(Rectangle())
        }
        .buttonStyle(PressScale())
        .contextMenu { Button(role: .destructive) { app.presets.removeAll { $0.id == p.id } } label: { Text(L("حذف من المفضلة", "Remove from favorites")) } }
    }
}

/// خط متموّج بلون القلم وسماكته.
private struct PenWave: Shape {
    static func width(_ p: PenPreset) -> CGFloat {
        let s = CGFloat(p.size)
        return p.tool == .highlighter ? 3.4 + s * 0.2 : 1.3 + s * 0.28
    }
    func path(in r: CGRect) -> Path {
        var p = Path()
        p.move(to: CGPoint(x: 4, y: 7.5))
        p.addCurve(to: CGPoint(x: 16, y: 6), control1: CGPoint(x: 9, y: 1.5), control2: CGPoint(x: 13, y: 2.5))
        p.addCurve(to: CGPoint(x: 28, y: 4.5), control1: CGPoint(x: 19, y: 9.5), control2: CGPoint(x: 23, y: 10.5))
        return p
    }
}

/// مكان الشريط العائم: في وسط العرض، فإن وصل إلى نافذة التراجع بدأ بعدها. وإن لم يتسع يُمرَّر من داخله.
struct FloatingBarSlot: Layout {
    /// نافذة التراجع ظاهرة في أعلى اليسار.
    var undo: Bool
    /// تصغير الأشرطة أو تكبيرها (النافذة تكبر من يسارها والأشرطة من وسطها).
    var scale: CGFloat = 1
    var side: CGFloat = 64

    /// أول مكان مسموح من اليسار، وأقل مسافة من اليمين.
    func insets(_ width: CGFloat) -> (left: CGFloat, right: CGFloat) {
        let s = max(0.1, scale)
        let taken: CGFloat = undo ? 116 + width / 2 * (1 - 1 / s) : 0
        let left = max(side, taken)
        // ما أخذته نافذة التراجع يُعوَّض من الطرف الآخر، ويبقى منه 12
        return (left, min(side, max(min(side, 12), side - (left - side))))
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        guard let v = subviews.first else { return .zero }
        let w = proposal.width ?? v.sizeThatFits(.unspecified).width
        guard w.isFinite else { return v.sizeThatFits(.unspecified) }
        let i = insets(w)
        return CGSize(width: w, height: v.sizeThatFits(ProposedViewSize(width: max(0, w - i.left - i.right), height: nil)).height)
    }

    func placeSubviews(in b: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        guard let v = subviews.first else { return }
        let i = insets(b.width)
        let p = ProposedViewSize(width: max(0, b.width - i.left - i.right), height: nil)
        let size = v.sizeThatFits(p)
        // الحساب من اليسار الفعلي: SwiftUI يعكس المكان في العربية، فيُحسب من الطرف الآخر
        let x = max((b.width - size.width) / 2, i.left)
        let rtl = subviews.layoutDirection == .rightToLeft
        v.place(at: CGPoint(x: b.minX + (rtl ? b.width - x - size.width : x), y: b.minY), anchor: .topLeading, proposal: p)
    }
}

/// دائرة لون في شريط القلم: قطر 24، والمختار بحلقة رفيعة كحلية تفصلها عنه مسافة بيضاء.
struct ColorSwatch: View {
    let color: UInt32
    let selected: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Circle().fill(Color(hex: color)).frame(width: 24, height: 24)
                .overlay(Circle().stroke(Color.black.opacity(0.12), lineWidth: 1))
                .padding(4)
                .overlay(Circle().stroke(selected ? Palette.navy : Color.clear, lineWidth: 2))
                .frame(width: 32, height: 32)
                .contentShape(Circle())
        }
        .buttonStyle(PressScale(scale: 0.9))
    }
}

/// ثلاثة أحجام قابلة للتعديل لكل أداة (نفس SizeSlots في أندرويد): خط بسماكة الحجم،
/// ونقرة على الحجم المختار تفتح شريطًا لتغييره.
struct SizeSlots: View {
    @EnvironmentObject var app: AppController
    let tool: Tool
    @State private var editing: Int? = SizeSlots.ciPopup

    /// وسيط -hamishSizePopup لقطات المحاكي في CI فقط (نسخة Debug): يفتح نافذة الحجم رقم 2 عند التشغيل.
    private static var ciPopup: Int? {
        #if DEBUG
        return CommandLine.arguments.contains("-hamishSizePopup") ? 1 : nil
        #else
        return nil
        #endif
    }

    static func slots(_ t: Tool) -> [Int] {
        if let s = UserDefaults.standard.array(forKey: "slots_" + t.rawValue) as? [Int], s.count == 3 { return s }
        return t == .highlighter ? [2, 4, 7] : [1, 3, 6]
    }

    static func setSlot(_ t: Tool, _ i: Int, _ v: Int) {
        var l = slots(t)
        l[i] = max(0, min(Sizes.count - 1, v))
        UserDefaults.standard.set(l, forKey: "slots_" + t.rawValue)
    }

    var body: some View {
        let slots = Self.slots(tool)
        let cur = app.sizeFor(tool)
        HStack(spacing: 0) {
            ForEach(0..<3, id: \.self) { i in
                let sz = slots[i]
                let sel = sz == cur
                Button { if sel { editing = i } else { app.setSize(sz) } } label: {
                    Capsule().fill(sel ? Palette.navy : Palette.textSecondary)
                        .frame(width: 26, height: 2 + CGFloat(sz) * 1.3)
                        .frame(width: Chrome.chip, height: Chrome.chip)
                        .background(RoundedRectangle(cornerRadius: 12).fill(sel ? Palette.navySoft : Color.clear))
                        .frame(width: 42, height: Chrome.bar)
                        .contentShape(Rectangle())
                        .padding(.horizontal, 2)
                }
                .dropdown(isPresented: Binding(get: { editing == i }, set: { if !$0 { editing = nil } }), fromEdge: true) {
                    VStack(alignment: .leading, spacing: 8) {
                        HStack {
                            Text(L("الحجم \(i + 1)", "Size \(i + 1)")).font(Fonts.sans(15, .bold)).foregroundColor(Palette.textPrimary)
                            Spacer()
                            Text(String(format: "%.2f mm", Double(Sizes.width(tool, Self.slots(tool)[i]) / 600 * 210))).font(Fonts.sans(12)).foregroundColor(Palette.textSecondary)
                        }
                        DrawnSlider(value: Binding(get: { Double(Self.slots(tool)[i]) }, set: { v in
                            Self.setSlot(tool, i, Int(v.rounded()))
                            app.setSize(Int(v.rounded()))
                        }), range: 0...Double(Sizes.count - 1), step: 1)
                    }
                    .padding(.horizontal, 16).padding(.vertical, 12)
                    .frame(width: 260)
                    .environment(\.layoutDirection, .leftToRight)
                }
            }
        }
        #if DEBUG
        // لقطات المحاكي في CI فقط: يفتح نافذة الحجم ويغلقها بإشعار من Demo
        .onReceive(NotificationCenter.default.publisher(for: .demoSizePopup)) { n in editing = n.object as? Int }
        #endif
    }
}

/// اختيار لون مخصص.
struct ColorPickerSheet: View {
    @EnvironmentObject var app: AppController
    @State private var color: Color = .black
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        SheetScaffold(title: L("لون مخصص", "Custom color")) {
            VStack(spacing: 18) {
                ColorPicker(L("اللون", "Color"), selection: $color, supportsOpacity: false).font(Fonts.sans(15))
                Circle().fill(color).frame(width: 80, height: 80).overlay(Circle().stroke(Palette.divider))
                HStack {
                    Spacer()
                    NavyButton(label: L("إلغاء", "Cancel"), filled: false) { dismiss() }
                    NavyButton(label: L("اختيار", "Choose")) {
                        let c = color.argb | 0xFF000000
                        app.addCustomColor(c)
                        app.setColor(c)
                        dismiss()
                    }
                }
            }
            .padding(.horizontal, 22)
        }
        .onAppear { color = Color(hex: app.colorFor(app.tool)) }
        .presentationDetents([.height(320)])
    }
}

// ---------------------------------------------------------------- شريط الأشكال والملاحظات

private struct ShapeBar: View {
    @EnvironmentObject var app: AppController
    @State private var settings = false
    @State private var picker = false
    var body: some View {
        let kinds: [(ShapeKind, String)] = [(.line, "ph_shape_line"), (.joint, "ph_shape_joint"), (.elbow, "ph_shape_elbow"), (.curve, "ph_shape_curve"), (.rect, "ph_shape_rect"),
                                            (.circle, "ph_shape_circle"), (.triangle, "ph_shape_triangle"), (.diamond, "ph_shape_diamond"), (.ellipse, "ph_shape_ellipse")]
        HStack(spacing: 0) {
            ForEach(kinds, id: \.0) { item in
                TBtn(selected: app.shapeKind == item.0, action: { app.shapeKind = item.0 }) { PhIcon(item.1, barTint(app.shapeKind == item.0), 22, item.0 == .joint ? L("خطوط متصلة", "Connected lines") : nil) }
            }
            ToolbarSep()
            // زر واحد (كبسولة): نمط الخط ولونه، ويفتح نافذة إعدادات الشكل كلها
            Button { settings = true } label: {
                HStack(spacing: 6) {
                    LineStyleSample(style: app.shapeStyle, color: Color(hex: app.shapeColor), width: min(6, 1.5 + CGFloat(app.shapeSize) * 0.6))
                    Circle().fill(Color(hex: app.shapeColor)).frame(width: 18, height: 18).overlay(Circle().stroke(Palette.divider, lineWidth: 1))
                    PhIcon("ph_caret_down", Palette.navy, 12)
                }
                .padding(.leading, 10).padding(.trailing, 8).frame(height: Chrome.chip)
                .background(RoundedRectangle(cornerRadius: 12).fill(Palette.navySoft.opacity(0.5)))
                .overlay(RoundedRectangle(cornerRadius: 12).stroke(Palette.navy, lineWidth: 1.5))
                .padding(.horizontal, 2)
            }
            .buttonStyle(PressScale())
            .accessibilityLabel(L("إعدادات الشكل", "Shape settings"))
            .dropdown(isPresented: $settings, fromEdge: true) {
                ShapeSettingsWindow(onClose: { settings = false }, onCustom: { settings = false; picker = true }).environmentObject(app)
            }
            ToolbarSep()
            TBtn(action: { app.shapeActive = false }) { PhIcon("ph_close", Palette.barMuted, 18, L("إغلاق الأشكال", "Close shapes")) }
        }
        .padding(.horizontal, 2).frame(height: Chrome.bar)
        .modifier(BarCapsule())
        .sheet(isPresented: $picker) { ShapeColorPickerSheet().environmentObject(app) }
    }
}

/// لون مخصص للأشكال.
private struct ShapeColorPickerSheet: View {
    @EnvironmentObject var app: AppController
    @State private var color: Color = .black
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        SheetScaffold(title: L("لون آخر", "Other color")) {
            VStack(spacing: 18) {
                ColorPicker(L("اللون", "Color"), selection: $color, supportsOpacity: false).font(Fonts.sans(15))
                HStack {
                    Spacer()
                    NavyButton(label: L("إلغاء", "Cancel"), filled: false) { dismiss() }
                    NavyButton(label: L("اختيار", "Choose")) {
                        let c = color.argb | 0xFF000000
                        app.addCustomColor(c)
                        app.shapeColor = c
                        dismiss()
                    }
                }
            }
            .padding(.horizontal, 22)
        }
        .onAppear { color = Color(hex: app.shapeColor) }
        .presentationDetents([.height(240)])
    }
}

/// نافذة «إعدادات الشكل» الموحّدة (نفس ShapeSettingsWindow في أندرويد 1.0.271): معاينة، اللون، نمط الخط،
/// السماكة، الملء وشفافيته، الزوايا المستديرة ورؤوس الأسهم.
struct ShapeSettingsWindow: View {
    @EnvironmentObject var app: AppController
    let onClose: () -> Void
    let onCustom: () -> Void
    private let sizes = [1, 3, 5, 8]

    var body: some View {
        let col = Color(hex: app.shapeColor)
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                Text(L("إعدادات الشكل", "Shape settings")).font(Fonts.sans(16, .bold)).foregroundColor(Palette.textPrimary)
                Spacer()
                Button(action: onClose) { PhIcon("ph_close", Palette.textSecondary, 18, L("إغلاق", "Close")).frame(width: 34, height: 34) }
            }
            preview(col)
            label(L("اللون", "Color"))
            HStack(spacing: 8) {
                ForEach(Array(NSOrderedSet(array: app.penPalette + app.customColors).array.compactMap { $0 as? UInt32 }.prefix(7)), id: \.self) { c in
                    let sel = c == app.shapeColor
                    Button { app.shapeColor = c } label: {
                        Circle().fill(Color(hex: c)).frame(width: 32, height: 32)
                            .overlay(Circle().stroke(sel ? Palette.navy : Palette.divider, lineWidth: sel ? 2.5 : 1))
                    }
                }
                Button(action: onCustom) {
                    PhIcon("ph_plus", Palette.textSecondary, 18, L("لون آخر", "Other color")).frame(width: 32, height: 32)
                        .overlay(Circle().stroke(Palette.divider, lineWidth: 1))
                }
            }
            label(L("نمط الخط", "Line style"))
            HStack(spacing: 8) {
                ForEach([LineStyle.solid, .dashed, .dotted], id: \.self) { st in
                    choice(app.shapeStyle == st, height: 42, { app.shapeStyle = st }) { LineStyleSample(style: st, color: Palette.textPrimary) }
                }
            }
            label(L("السماكة", "Thickness"))
            let nearest = sizes.min(by: { abs($0 - app.shapeSize) < abs($1 - app.shapeSize) })
            HStack(spacing: 8) {
                ForEach(sizes, id: \.self) { sz in
                    choice(nearest == sz, height: 38, { app.shapeSize = sz }) {
                        Capsule().fill(Palette.textPrimary).frame(width: 30, height: 1.5 + CGFloat(sz) * 0.8)
                    }
                }
            }
            PanelDivider().padding(.top, 6)
            PanelSwitch(label: L("ملء بلون الشكل", "Fill with color"), isOn: $app.shapeFill)
            if app.shapeFill {
                PercentSlider(label: L("الشفافية", "Opacity"), value: Binding(get: { app.shapeFillAlpha }, set: { app.shapeFillAlpha = max(0.1, ($0 * 10).rounded() / 10) }), steps: 8)
            }
            PanelDivider()
            PanelSwitch(label: L("زوايا مستديرة", "Rounded corners"), isOn: $app.shapeRounded)
            PanelSwitch(label: L("إظهار الزوايا", "Show angles"), isOn: $app.shapeAngles)
            PanelSwitch(label: L("الأسهم تتبع الأشكال", "Arrows follow shapes"), isOn: $app.arrowTrack)
            label(L("رؤوس الأسهم (للخطوط): النهاية ثم البداية", "Arrowheads (lines): end, then start"))
            HStack(spacing: 8) {
                ForEach(ArrowHead.allCases, id: \.self) { h in arrowOption(h, start: false, selected: app.arrowEnd == h) { app.arrowEnd = h } }
            }
            HStack(spacing: 8) {
                ForEach(ArrowHead.allCases, id: \.self) { h in arrowOption(h, start: true, selected: app.arrowStart == h) { app.arrowStart = h } }
            }
            .padding(.top, 6).padding(.bottom, 8)
        }
        .padding(.horizontal, 16).padding(.vertical, 6)
        .frame(width: 340)
    }

    private func label(_ t: String) -> some View {
        Text(t).font(Fonts.sans(12, .semibold)).foregroundColor(Palette.textSecondary).padding(.top, 10).padding(.bottom, 6)
    }

    private func choice<C: View>(_ sel: Bool, height: CGFloat, _ action: @escaping () -> Void, @ViewBuilder _ content: () -> C) -> some View {
        Button(action: action) {
            content().frame(maxWidth: .infinity).frame(height: height)
                .background(RoundedRectangle(cornerRadius: 12).fill(sel ? Palette.navySoft : Palette.background))
                .overlay(RoundedRectangle(cornerRadius: 12).stroke(sel ? Palette.navy : Color.clear, lineWidth: 2))
        }
        .buttonStyle(PressScale())
    }

    /// معاينة الشكل بإعداداته.
    private func preview(_ col: Color) -> some View {
        let kind = app.shapeKind, fill = app.shapeFill, alpha = app.shapeFillAlpha, rounded = app.shapeRounded
        let sw = 1.5 + CGFloat(app.shapeSize) * 0.7
        let dash: [CGFloat] = app.shapeStyle == .dashed ? [sw * 3, sw * 2] : (app.shapeStyle == .dotted ? [0.1, sw * 2] : [])
        return Canvas { ctx, size in
            let l = size.width * 0.28, r = size.width * 0.72, t = size.height * 0.2, b = size.height * 0.8
            let cx = (l + r) / 2, cy = (t + b) / 2
            var p = Path()
            switch kind {
            case .line: p.move(to: CGPoint(x: l, y: b)); p.addLine(to: CGPoint(x: r, y: t))
            case .joint: p.move(to: CGPoint(x: cx, y: t)); p.addLine(to: CGPoint(x: l, y: b)); p.addLine(to: CGPoint(x: r, y: b))
            case .elbow: p.move(to: CGPoint(x: l, y: t)); p.addLine(to: CGPoint(x: l, y: b)); p.addLine(to: CGPoint(x: r, y: b))
            case .curve: p.move(to: CGPoint(x: l, y: b)); p.addCurve(to: CGPoint(x: r, y: t), control1: CGPoint(x: cx, y: b), control2: CGPoint(x: cx, y: t))
            case .rect: p.addRoundedRect(in: CGRect(x: l, y: t, width: r - l, height: b - t), cornerSize: CGSize(width: rounded ? 6 : 0, height: rounded ? 6 : 0))
            case .circle: p.addEllipse(in: CGRect(x: cx - (b - t) / 2, y: t, width: b - t, height: b - t))
            case .ellipse: p.addEllipse(in: CGRect(x: l, y: t, width: r - l, height: b - t))
            case .triangle: p.move(to: CGPoint(x: cx, y: t)); p.addLine(to: CGPoint(x: r, y: b)); p.addLine(to: CGPoint(x: l, y: b)); p.closeSubpath()
            case .diamond: p.move(to: CGPoint(x: cx, y: t)); p.addLine(to: CGPoint(x: r, y: cy)); p.addLine(to: CGPoint(x: cx, y: b)); p.addLine(to: CGPoint(x: l, y: cy)); p.closeSubpath()
            }
            if fill && kind.closed { ctx.fill(p, with: .color(col.opacity(alpha))) }
            ctx.stroke(p, with: .color(col), style: StrokeStyle(lineWidth: sw, lineCap: .round, lineJoin: rounded ? .round : .miter, dash: dash))
        }
        .frame(height: 70)
        .background(RoundedRectangle(cornerRadius: 12).fill(Color(hex: 0xFFFCF6E4)))
    }

    private func arrowOption(_ h: ArrowHead, start: Bool, selected: Bool, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Group {
                if h == .none {
                    Text(L("بدون", "None")).font(Fonts.sans(13)).foregroundColor(Palette.textPrimary)
                } else {
                    Canvas { ctx, size in
                        let y = size.height / 2, x0: CGFloat = 6, x1 = size.width - 6
                        let tip = start ? x0 : x1, dir: CGFloat = start ? 1 : -1
                        let inset: CGFloat = h == .closed ? 9 : 0
                        let sx: CGFloat = start ? x0 + inset : x0
                        let ex: CGFloat = start ? x1 : x1 - inset
                        var l = Path()
                        l.move(to: CGPoint(x: sx, y: y))
                        l.addLine(to: CGPoint(x: ex, y: y))
                        ctx.stroke(l, with: .color(Palette.textPrimary), style: StrokeStyle(lineWidth: 2, lineCap: .round))
                        var p = Path()
                        p.move(to: CGPoint(x: tip + dir * 10, y: y - 6)); p.addLine(to: CGPoint(x: tip, y: y)); p.addLine(to: CGPoint(x: tip + dir * 10, y: y + 6))
                        if h == .closed { p.closeSubpath(); ctx.fill(p, with: .color(Palette.textPrimary)) }
                        else { ctx.stroke(p, with: .color(Palette.textPrimary), style: StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .miter)) }
                    }
                    .frame(width: 70, height: 20)
                }
            }
            .frame(maxWidth: .infinity, minHeight: 40)
            .background(RoundedRectangle(cornerRadius: 10).fill(selected ? Palette.navySoft : Palette.background))
            .overlay(RoundedRectangle(cornerRadius: 10).stroke(selected ? Palette.navy : Color.clear, lineWidth: 1.5))
        }
        .buttonStyle(PressScale())
    }
}

private struct StickyBar: View {
    @EnvironmentObject var app: AppController
    @ObservedObject var session: DocSession
    @State private var naming = false
    var body: some View {
        HStack(spacing: 6) {
            // أنماط الملاحظات (كما في أندرويد): سادة، شريط، أسطر، مربعات
            ForEach([(0, L("سادة", "Plain")), (1, L("شريط", "Strip")), (2, L("أسطر", "Lined")), (3, L("مربعات", "Grid"))], id: \.0) { st, name in
                let sel = app.stickyStyle == st
                Button { app.stickyStyle = st } label: {
                    VStack(spacing: 2) {
                        StickyStyleSample(style: st, color: app.stickyColor).frame(width: 26, height: 22)
                        Text(name).font(Fonts.sans(10)).foregroundColor(sel ? Palette.navy : Palette.barMuted)
                    }
                    .padding(.horizontal, 4).frame(height: Chrome.chip)
                    .background(RoundedRectangle(cornerRadius: 10).fill(sel ? Palette.navySoft : Color.clear))
                }
            }
            ToolbarSep()
            ForEach(app.stickyPalette, id: \.self) { c in
                Button { app.stickyColor = c } label: {
                    RoundedRectangle(cornerRadius: 6).fill(Color(hex: c)).frame(width: 26, height: 26)
                        .overlay(RoundedRectangle(cornerRadius: 6).stroke(app.stickyColor == c ? Palette.navy : Palette.divider, lineWidth: app.stickyColor == c ? 2.5 : 1))
                        .barItem().contentShape(Rectangle())
                }
            }
            ToolbarSep()
            if app.noteClipboard != nil {
                Button {
                    session.pastingNote = true
                    app.say(.tip, L("انقر مكان لصق الملاحظة", "Tap where to paste the note"))
                } label: { Text(L("لصق", "Paste")).font(Fonts.sans(14, .bold)).foregroundColor(Palette.navy).padding(.horizontal, 11).frame(height: Chrome.bar).padding(.horizontal, 2) }
            }
            Button { naming = true } label: {
                Text(L("الاسم على الملاحظات…", "Name on notes…")).font(Fonts.sans(13)).foregroundColor(Palette.navy).padding(.horizontal, 11).frame(height: Chrome.bar).padding(.horizontal, 2)
            }
            TBtn(action: { app.stickyActive = false }) { PhIcon("ph_close", Palette.barMuted, 18) }
        }
        .padding(.horizontal, 2).frame(height: Chrome.bar)
        .modifier(BarCapsule())
        .dialogSheet(isPresented: $naming) {
            NameSheet(title: L("الاسم على الملاحظات", "Name on notes"), initial: app.noteAuthor) { app.noteAuthor = $0.trimmingCharacters(in: .whitespaces) }
        }
    }
}

/// رسم صغير لنمط الملاحظة.
struct StickyStyleSample: View {
    let style: Int
    let color: UInt32
    var body: some View {
        Canvas { ctx, size in
            let r = CGRect(origin: .zero, size: size)
            ctx.fill(Path(roundedRect: r, cornerRadius: 3), with: .color(Color(hex: color)))
            let ink = GraphicsContext.Shading.color(.black.opacity(0.25))
            switch style {
            case 1: ctx.fill(Path(CGRect(x: 0, y: 0, width: 4, height: size.height)), with: ink)
            case 2:
                for i in 1...3 { var p = Path(); let y = size.height * CGFloat(i) / 4; p.move(to: CGPoint(x: 3, y: y)); p.addLine(to: CGPoint(x: size.width - 3, y: y)); ctx.stroke(p, with: ink, lineWidth: 0.8) }
            case 3:
                for i in 1...3 {
                    var p = Path()
                    let y = size.height * CGFloat(i) / 4, x = size.width * CGFloat(i) / 4
                    p.move(to: CGPoint(x: 0, y: y)); p.addLine(to: CGPoint(x: size.width, y: y))
                    p.move(to: CGPoint(x: x, y: 0)); p.addLine(to: CGPoint(x: x, y: size.height))
                    ctx.stroke(p, with: ink, lineWidth: 0.6)
                }
            default: break
            }
            ctx.stroke(Path(roundedRect: r, cornerRadius: 3), with: .color(.black.opacity(0.12)), lineWidth: 1)
        }
    }
}

/// شريط الملاحظة المحددة (كما في أندرويد): كتابة نص، طيّ/فتح، قص، نسخ، تكرار، مسح الكتابة، حذف، تم.
private struct NoteBar: View {
    @EnvironmentObject var app: AppController
    @ObservedObject var session: DocSession
    var body: some View {
        if let id = session.selectedNote, let n = session.data.notes.first(where: { $0.id == id }) {
            CtxBar {
                CtxBtn(label: L("كتابة نص", "Type text"), primary: true) { session.editingNote = n }
                CtxBtn(label: n.collapsed ? L("فتح", "Expand") : L("طيّ", "Collapse")) {
                    var m = n; m.collapsed.toggle(); session.upsertNote(m); session.selectedNote = nil
                }
                CtxBtn(label: L("نسخ", "Copy")) { app.noteClipboard = n; session.copyItem(note: n) }
                CtxBtn(label: L("حذف", "Delete"), color: Palette.ctxDanger) { session.deleteNote(id); session.selectedNote = nil }
                CtxMore { close in
                    CtxItem(label: L("قص", "Cut")) {
                        close()
                        app.noteClipboard = n
                        session.deleteNote(id); session.selectedNote = nil
                        app.say(.done, L("قُصّت الملاحظة؛ الصقها من أداة الملاحظات", "Note cut; paste it from the sticky note tool"))
                    }
                    CtxItem(label: L("تكرار", "Duplicate")) {
                        close()
                        var m = n; m.id = UUID().uuidString; m.x += 16; m.y += 16
                        session.upsertNote(m); session.selectedNote = m.id
                    }
                    if n.ink != nil {
                        CtxItem(label: L("مسح الكتابة داخلها", "Clear its writing")) { close(); var m = n; m.ink = nil; session.upsertNote(m) }
                    }
                    CtxItem(label: L("تم", "Done")) { close(); session.selectedNote = nil }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- البحث داخل المستند

// ---------------------------------------------------------------- نوافذ القارئ

private struct PageJumpSheet: View {
    @ObservedObject var session: DocSession
    @State private var text = ""
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        SheetScaffold(title: L("الانتقال إلى صفحة", "Go to page")) {
            VStack(alignment: .leading, spacing: 14) {
                FieldBox(placeholder: L("رقم الصفحة (1 - \(session.pageCount))", "Page number (1 - \(session.pageCount))"), text: $text)
                    .keyboardType(.numberPad)
                HStack {
                    Spacer()
                    NavyButton(label: L("إلغاء", "Cancel"), filled: false) { dismiss() }
                    NavyButton(label: L("انتقال", "Go")) {
                        if let n = Int(text.trimmingCharacters(in: .whitespaces)) { session.goTo(page: n - 1) }
                        dismiss()
                    }
                }
            }
            .padding(.horizontal, 22)
        }
        .presentationDetents([.height(220)])
    }
}

/// مربع نص: كتابة أو تعديل أو حذف.
struct TextBoxSheet: View {
    @ObservedObject var session: DocSession
    let box: TextBox
    @State private var text = ""
    @State private var size: CGFloat = 16
    @State private var color: UInt32 = 0xFF1A2230
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let isNew = !session.data.boxes.contains { $0.id == box.id }
        SheetScaffold(title: isNew ? L("إضافة نص", "Add text") : L("تعديل النص", "Edit text")) {
            VStack(alignment: .leading, spacing: 12) {
                FieldBox(placeholder: L("اكتب هنا…", "Write here…"), text: $text, multiline: true)
                HStack {
                    Text(L("الحجم", "Size")).font(Fonts.sans(13)).foregroundColor(Palette.textSecondary)
                    Slider(value: $size, in: 8...48).tint(Palette.navy)
                }
                HStack(spacing: 6) {
                    ForEach(AppController.shared.penPalette, id: \.self) { c in
                        Button { color = c } label: {
                            Circle().fill(Color(hex: c)).frame(width: 26, height: 26)
                                .overlay(Circle().stroke(color == c ? Palette.navy : Palette.divider, lineWidth: color == c ? 2.5 : 1))
                        }
                    }
                }
                HStack {
                    if !isNew { NavyButton(label: L("حذف", "Delete"), filled: false, danger: true) { session.deleteBox(box.id); dismiss() } }
                    Spacer()
                    NavyButton(label: L("إلغاء", "Cancel"), filled: false) { dismiss() }
                    NavyButton(label: isNew ? L("إضافة", "Add") : L("حفظ", "Save")) {
                        var b = box
                        b.text = text
                        b.size = size
                        b.color = color
                        if text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { if !isNew { session.deleteBox(b.id) } }
                        else { session.upsertBox(b) }
                        dismiss()
                    }
                }
            }
            .padding(.horizontal, 22)
        }
        .onAppear { text = box.text; size = box.size; color = box.color }
    }
}

/// ملاحظة لاصقة: النص واللون والطيّ.
struct NoteSheet: View {
    @ObservedObject var session: DocSession
    let note: StickyNote
    @State private var text = ""
    @State private var color: UInt32 = 0
    @State private var collapsed = false
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        SheetScaffold(title: L("ملاحظة لاصقة", "Sticky note")) {
            VStack(alignment: .leading, spacing: 12) {
                TextField(L("اكتب ملاحظتك…", "Write your note…"), text: $text, axis: .vertical)
                    .lineLimit(4...10).font(Fonts.sans(16))
                    .padding(14).background(RoundedRectangle(cornerRadius: 6).fill(Color(hex: color)))
                HStack(spacing: 6) {
                    ForEach(AppController.shared.stickyPalette, id: \.self) { c in
                        Button { color = c } label: {
                            RoundedRectangle(cornerRadius: 6).fill(Color(hex: c)).frame(width: 30, height: 30)
                                .overlay(RoundedRectangle(cornerRadius: 6).stroke(color == c ? Palette.navy : Palette.divider, lineWidth: color == c ? 2.5 : 1))
                        }
                    }
                }
                Toggle(isOn: $collapsed) { Text(L("مطوية (أيقونة صغيرة على الصفحة)", "Collapsed (a small icon on the page)")).font(Fonts.sans(13)) }.tint(Palette.navy)
                HStack {
                    NavyButton(label: L("حذف", "Delete"), filled: false, danger: true) { session.deleteNote(note.id); dismiss() }
                    Spacer()
                    NavyButton(label: L("حفظ", "Save")) {
                        var n = note
                        n.text = text
                        n.color = color
                        n.collapsed = collapsed
                        session.upsertNote(n)
                        dismiss()
                    }
                }
            }
            .padding(.horizontal, 22)
        }
        .onAppear { text = note.text; color = note.color; collapsed = note.collapsed }
    }
}

/// رابط إلى مستند آخر وصفحة فيه.
private struct LinkSheet: View {
    @EnvironmentObject var app: AppController
    @ObservedObject var session: DocSession
    @State private var target: String? = nil
    @State private var page = "1"
    @State private var label = ""
    @Environment(\.dismiss) private var dismiss

    /// المستند المختار (المستند نفسه أولًا، كما في أندرويد «رابط إلى صفحة»).
    private var targetId: String { target ?? session.id }
    private var targetPages: Int {
        targetId == session.id ? session.pageCount : max(1, app.entry(targetId)?.pageCount ?? 1)
    }

    var body: some View {
        SheetScaffold(title: L("رابط إلى صفحة", "Link to a page")) {
            VStack(alignment: .leading, spacing: 12) {
                ScrollView {
                    LazyVStack(spacing: 4) {
                        row(id: session.id, name: L("هذا المستند", "This document") + " — " + session.title)
                        ForEach(app.library.filter { !$0.isMap && $0.id != session.id }) { e in row(id: e.id, name: e.name) }
                    }
                }
                .frame(maxHeight: 260)
                FieldBox(placeholder: L("الصفحة (من \(targetPages))", "Page (of \(targetPages))"), text: $page).keyboardType(.numberPad)
                FieldBox(placeholder: L("عنوان الرابط (اختياري)", "Link title (optional)"), text: $label)
                HStack {
                    Spacer()
                    NavyButton(label: L("إلغاء", "Cancel"), filled: false) { dismiss() }
                    NavyButton(label: L("إضافة الرابط", "Add link")) {
                        guard let pid = session.pageId(session.currentPage) else { return }
                        let size = session.pageSize(session.currentPage)
                        let pg = min(max(1, Int(page) ?? 1), targetPages)
                        let name = targetId == session.id ? session.title : (app.entry(targetId)?.name ?? "")
                        let title = label.trimmingCharacters(in: .whitespaces).isEmpty ? name + L(" — ص \(pg)", " — p. \(pg)") : label
                        var box = TextBox(id: UUID().uuidString, page: pid, x: size.width * 0.1, y: size.height * 0.1, w: size.width * 0.5,
                                          text: title, size: max(12, size.width * 0.022), linkDoc: targetId, linkPage: pg - 1)
                        box.linkPageId = app.pageId(of: targetId, index: pg - 1)
                        session.upsertBox(box)
                        app.say(.tip, L("أُضيف الرابط: اسحبه إلى مكانه، وانقره مرتين لفتحه", "Link added: drag it into place; tap it twice to open"))
                        dismiss()
                    }
                }
            }
            .padding(.horizontal, 22).padding(.bottom, 16)
        }
    }

    private func row(id: String, name: String) -> some View {
        let sel = targetId == id
        return Button { target = id } label: {
            HStack {
                Text(name).font(Fonts.sans(14, sel ? .bold : .regular)).foregroundColor(Palette.textPrimary).lineLimit(1)
                Spacer()
                if sel { PhIcon("ph_check", Palette.navy, 16) }
            }
            .padding(10)
            .background(RoundedRectangle(cornerRadius: 10).fill(sel ? Palette.navySoft : CardBg))
        }
    }
}

/// شريط الصورة المحددة (كما في أندرويد): حذف، تصغير، تكبير، تم.
private struct ImageBar: View {
    @ObservedObject var session: DocSession
    var body: some View {
        CtxBar {
            CtxBtn(label: L("تصغير", "Smaller")) { scale(0.87) }
            CtxBtn(label: L("تكبير", "Larger")) { scale(1.15) }
            CtxBtn(label: L("نسخ", "Copy")) {
                if let id = session.selectedImage, let im = session.data.images.first(where: { $0.id == id }) { session.copyItem(image: im) }
            }
            CtxBtn(label: L("حذف", "Delete"), color: Palette.ctxDanger) {
                if let id = session.selectedImage { session.deleteImage(id); session.selectedImage = nil }
            }
            CtxBtn(label: L("تم", "Done")) { session.selectedImage = nil }
        }
    }

    /// يغيّر الحجم حول وسط الصورة، داخل حدود الصفحة.
    private func scale(_ f: CGFloat) {
        guard let id = session.selectedImage, var im = session.data.images.first(where: { $0.id == id }),
              let idx = session.index(of: im.page) else { return }
        let size = session.pageSize(idx)
        let h0 = im.w / max(0.01, im.aspect)
        let w = min(max(size.width * 0.05, im.w * f), size.width * 1.5)
        let h = w / max(0.01, im.aspect)
        im.x += (im.w - w) / 2
        im.y += (h0 - h) / 2
        im.w = w
        session.upsertImage(im)
    }
}

#if DEBUG
/// عنصر خفي فوق الصفحة الأولى بحجمها (لاختبارات الواجهة: عناصر PDFKit لا تظهر لها).
private struct PageProbe: View {
    @ObservedObject var session: DocSession
    @ObservedObject var geo: PageGeo
    init(session: DocSession) { self.session = session; geo = session.geo }
    var body: some View {
        GeometryReader { g in
            let o = g.frame(in: .global).origin
            let _ = geo.tick
            if let r = session.anchorHook?(.page(0, CGRect(origin: .zero, size: session.pageSize(0)))) {
                Color.clear.frame(width: r.width, height: r.height).accessibilityElement().accessibilityIdentifier("page-area")
                    .accessibilityLabel("\(session.data.images.count)")
                    .accessibilityValue(session.data.images.last.map { "\(Int($0.w / max(1, session.pageSize(0).width) * 1000)) \(Int($0.rot))" } ?? "")
                    .offset(x: r.minX - o.x, y: r.minY - o.y)
            }
        }
        .allowsHitTesting(false)
    }
}
#endif
