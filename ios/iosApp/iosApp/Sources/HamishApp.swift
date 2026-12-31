import SwiftUI
import UIKit

/// نسخة iPad من «هامش»: مكتوبة كلها بـ Swift (SwiftUI + PDFKit، ومحرك حبر خاص)،
/// بنفس تصميم تطبيق أندرويد وميزاته.
@main
struct HamishApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) var delegate
    @StateObject private var app = AppController.shared
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            RootView()
                // يسجّل مكان آخر لمسة، فتخرج النوافذ والقوائم من الزر الذي فُتحت منه
                .background(TouchOriginInstaller())
                .environmentObject(app)
                .environment(\.layoutDirection, .leftToRight)
                .environment(\.locale, I18n.locale)
                .onOpenURL { url in
                    if url.scheme == "hamish" {
                        WidgetBridge.handle(url)
                        return
                    }
                    let scoped = url.startAccessingSecurityScopedResource()
                    defer { if scoped { url.stopAccessingSecurityScopedResource() } }
                    // نسخة مؤقتة: الملف المفتوح من تطبيق آخر قد لا يبقى متاحًا
                    let tmp = FileManager.default.temporaryDirectory.appendingPathComponent(url.lastPathComponent)
                    try? FileManager.default.removeItem(at: tmp)
                    if (try? FileManager.default.copyItem(at: url, to: tmp)) != nil { app.openExternal(tmp) } else { app.openExternal(url) }
                }
        }
        .onChange(of: phase) { _, p in
            // الحفظ الكامل عند الذهاب للخلفية، مع طلب وقت من النظام كي لا يُقتل أثناءه
            if p == .background {
                var bg = UIBackgroundTaskIdentifier.invalid
                bg = UIApplication.shared.beginBackgroundTask {
                    UIApplication.shared.endBackgroundTask(bg); bg = .invalid
                }
                app.setVisible(false, save: true)
                app.relockAll()
                // المهمة تنتهي بعد أن يفرغ طابور الكتابة (قد تكون فيه كتابة سابقة غير منتظَرة)
                Repository.io.async {
                    DispatchQueue.main.async { if bg != .invalid { UIApplication.shared.endBackgroundTask(bg); bg = .invalid } }
                }
            } else {
                app.setVisible(p == .active)
                if p == .active { WidgetBridge.applyPending() }
                app.refreshReminder()
                // «غير نشط» (مبدّل التطبيقات قد يُغلق التطبيق من هنا دون المرور بالخلفية): حفظ خفيف
                if p == .inactive { app.quickSave() }
            }
            if p != .active { WidgetBridge.update(force: true) }
        }
    }
}

final class AppDelegate: NSObject, UIApplicationDelegate {
    func application(_ application: UIApplication, didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        // الممحاة «الجزء الملموس» تقص الحروف المملوءة بعمليات المسارات
        InkCut.install()
        PencilInk.warm()
        AppController.shared.initialize()
        _ = Premium.shared
        #if TEST_PREMIUM
        TranslateEngine.selfTest()
        #endif
        // تشغيل تجريبي (لقطات المحاكي): -hamishDemo /path/file.pdf -hamishScreen <name>
        Demo.run(args: ProcessInfo.processInfo.arguments)
        return true
    }
}

struct RootView: View {
    /// التنقل بين التبويبات: القديم يختفي بسرعة ثم يظهر الجديد، فلا يتداخل نصّا المستندين.
    /// الشاشة السابقة تبقى كاملة حتى تغطيها الجديدة، فلا يظهر ما خلفهما. ready: للجديدة صورة جاهزة فتظهر فورًا.
    static func tabSwitch(ready: Bool) -> AnyTransition {
        .asymmetric(
            insertion: .opacity.animation(ready ? .easeOut(duration: 0.08) : .easeOut(duration: 0.14).delay(0.1)),
            removal: .opacity.animation(.linear(duration: 0.01).delay(ready ? 0.1 : 0.26))
        )
    }
    @EnvironmentObject var app: AppController
    /// مظهر الجهاز (حين يكون المظهر «تلقائي» لا نفرض لونًا، فيصل هنا مظهر الجهاز نفسه).
    @Environment(\.colorScheme) private var deviceScheme

    var body: some View {
        Group {
            if Cloud.loginOn && !app.loginSeen {
                SignInScreen()
            } else {
                main
            }
        }
        .background(StatusBarInk(light: barVisible && !(Cloud.loginOn && !app.loginSeen)))
        .preferredColorScheme(app.themeFollowsSystem ? nil : (app.theme == .light ? .light : .dark))
        // «تلقائي»: يتبع مظهر الجهاز ويتغير وحده معه
        .onAppear { if app.themeFollowsSystem { app.applySystemTheme(dark: deviceScheme == .dark) } }
        .onChange(of: deviceScheme) { _, s in if app.themeFollowsSystem { app.applySystemTheme(dark: s == .dark) } }
        .onChange(of: app.themeFollowsSystem) { _, on in if on { app.applySystemTheme(dark: deviceScheme == .dark) } }
    }

    /// شريط التبويبات ظاهر الآن (يختفي في وضع التركيز داخل المستند).
    private var barVisible: Bool { app.tabBarShown && !(app.focusMode && app.activeId != nil) }

    private var main: some View {
        ZStack(alignment: .bottom) {
            ImportProgressOverlay()
                .zIndex(10)
            // الشريط فوق الشاشتين، ولكل شاشة مكانها الثابت تحته: ارتفاعه يتغير بينهما بنعومة ولا تتحرك صفحة المستند
            let bar = barVisible
            ZStack(alignment: .top) {
                ZStack {
                    if let id = app.activeId, let active = app.tabs.first(where: { $0.id == id }) {
                        if let sid = app.splitId, sid != id, let second = app.tabs.first(where: { $0.id == sid }), !app.focusMode {
                            SplitReaders(first: active, second: second)
                                .padding(.top, bar ? HomeTab.total(library: false) * app.toolbarScale : 0)
                        } else {
                            // وضع القراءة فقط من الشاشة المقسومة: المستند الذي لُمس آخرًا
                            let active = app.session(app.focusId) ?? active
                            ReaderScreen(session: active)
                                .padding(.top, bar ? HomeTab.total(library: false) * app.toolbarScale : 0)
                                .id(active.id).transition(Self.tabSwitch(ready: PagePictures.shared.get(active) != nil))
                        }
                    } else {
                        LibraryScreen()
                            // مؤقت الدراسة يبقى ظاهرًا في المكتبة (مكانه الأول أسفلها كي لا يغطي أزرار الرأس)
                            .overlay { FloatingTimerWindow(atBottom: true) }
                            // والتسجيل كذلك: يُنهى من أي مكان
                            .overlay { FloatingRecordingWindow(atBottom: true) }
                            .padding(.top, bar ? HomeTab.total(library: true) * app.toolbarScale : 0)
                            .transition(Self.tabSwitch(ready: false))
                    }
                }
                .animation(.easeOut(duration: 0.16), value: app.activeId)
                if bar { TabBar(activeId: app.activeId).barScaled(app.toolbarScale) }
            }
            .background {
                // شريط التبويبات أزرق داكن في المظهرين، ويمتد خلف الساعة والبطارية (بيضاوان فوقه، انظر StatusBarInk)
                // بلا تبويبات: لا أزرق في الأعلى، بل لون ما تحته (المكتبة، أو ما حول الصفحة، أو رأس الخريطة)
                let bar = app.tabBarShown
                let open = app.tabs.first { $0.id == app.activeId }
                let plain = open == nil ? Lib.bg : (open?.isMap == true ? Palette.surface : Palette.readerDesk)
                let base = bar ? Palette.tabRail : plain
                GeometryReader { g in
                    VStack(spacing: 0) {
                        (ThemeState.light && bar && !barVisible ? Scheme.drawer : base).frame(height: g.safeAreaInsets.top)
                        base
                    }
                    .ignoresSafeArea()
                }
            }
            .simultaneousGesture(TapGesture().onEnded { app.noteInteraction() })
            if let t = app.toast { ToastView(text: t, kind: app.toastKind, action: app.toastAction).id(t) }
            UndoBarHost()
            PremiumHost()
        }
        .bigSheet(isPresented: $app.settingsOpen) {
            SettingsView().environmentObject(app).environment(\.layoutDirection, .leftToRight)
        }
        .bigSheet(isPresented: $app.statsOpen, width: 0.92, height: 0.92, maxHeight: 800, maxWidth: 900) {
            StatsView().environmentObject(app).environment(\.layoutDirection, .leftToRight)
        }
        .fullScreenCover(isPresented: Binding(get: { app.openDeck != nil }, set: { if !$0 { app.openDeck = nil } })) {
            CardsScreen(initial: CardPlace(deck: app.openDeck)).environmentObject(app).environment(\.layoutDirection, .leftToRight)
        }
        .dialogSheet(item: Binding(get: { app.setPinFor.map { IdString(id: $0) } }, set: { app.setPinFor = $0?.id })) { t in
            SetPinDialog(docId: t.id).environmentObject(app)
        }
        .dialogSheet(item: $app.pinPrompt) { p in
            UnlockDialog(prompt: p).environmentObject(app)
        }
        .overlay {
            if let g = app.demoGallery { WidgetGallery(page: abs(g), dark: g < 0).environmentObject(app) }
            if let img = app.demoSlide {
                ZStack {
                    Color(white: 0.16).ignoresSafeArea()
                    Image(uiImage: img).resizable().scaledToFit().shadow(radius: 12).padding(40)
                }
            }
        }
        .onChange(of: app.unlockRequest) { _, id in
            if let id = id { app.requestUnlock(id) }
        }
        .environment(\.toolIconScale, app.iconScale)
        // جولة المستخدم الجديد
        .overlay { AppTourLayer() }
        .modifier(AppTourHost())
    }
}

/// يبدأ الجولة حين تُفتح شاشتها، ويحمل نافذة «تعرّف على الأدوات» التي تفتحها آخر خطوة.
private struct AppTourHost: ViewModifier {
    @EnvironmentObject var app: AppController
    @ObservedObject private var tour = AppTour.shared

    func body(content: Content) -> some View {
        content
            .onAppear { tour.check() }
            .onChange(of: app.activeId) { _, _ in tour.screenChanged() }
            .onChange(of: app.settingsOpen) { _, open in if !open { tour.check() } }
            .bigSheet(isPresented: $tour.toolsOpen, width: 0.92, height: 0.9) {
                ToolbarCustomizeSheet().environmentObject(app).environment(\.layoutDirection, .leftToRight)
            }
    }
}

// ---------------------------------------------------------------- شريط التبويبات

/// مقاسات التبويبات.
enum HomeTab {
    static let leading: CGFloat = 34
    static let height: CGFloat = Chrome.bar
    static let radius: CGFloat = 18
    /// الشريط ينتهي حيث تبدأ زاوية شريط الأدوات (هامشه 12 وزاويته 18)، فانحناء آخر تبويب لا يتجاوزها.
    static let trailing: CGFloat = 12 + Chrome.toolbarRadius
    /// داخل المكتبة أقصر: 5 فوق الأسماء و4 تحتها.
    static func barHeight(library: Bool) -> CGFloat { library ? height - 8 : height }
    static func top(library: Bool) -> CGFloat { library ? 7 : 8 }
    static func total(library: Bool) -> CGFloat { barHeight(library: library) + top(library: library) }
}

private struct TabBar: View {
    @EnvironmentObject var app: AppController
    /// يأتي من الشاشة نفسها: مستند يُفتح لحظة التشغيل قد يسبق متابعة الشريط لـapp، فيبقى تبويب المكتبة مظللًا.
    let activeId: String?
    @State private var avail: CGFloat = 800
    /// عرض الشريط كله، وعرض تبويب «المكتبة» (يُقاس ولو كان مخفيًا، فلا يتغير عرض التبويبات حين يظهر).
    @State private var total: CGFloat = 900
    @State private var homeW: CGFloat = 110

    var body: some View {
        let libraryActive = activeId == nil
        let tabH = HomeTab.barHeight(library: libraryActive)
        // في المستند: التبويب النشط بلون بطاقة الأدوات (أبيض) ويتصل بها، والشريط بلون مكتب القراءة
        let activeBg = libraryActive ? Palette.spine : Palette.chromeBg
        let railBg = libraryActive ? Palette.tabRail : Palette.chromeRail
        // «المكتبة» ثابتة في البداية؛ تبويبات المستندات بعدها تتقاسم العرض (حتى 240)،
        // وتصغر حتى 170 ثم يثبت عرضها ويُسحب الباقي لإظهاره
        let list = app.strip
        let n = list.count
        let tabW = n == 0 ? 0 : min(240, max(170, (total - HomeTab.leading - HomeTab.trailing - homeW - 36 - CGFloat(n)) / CGFloat(n)))
        HStack(alignment: .bottom, spacing: 0) {
            // تبويب المكتبة للعودة إليها من المستند؛ داخلها لا حاجة إليه
            if !libraryActive {
                TabItem(title: L("المكتبة", "Library"), active: false, home: true, activeBg: activeBg, height: tabH, onClose: nil) { app.activate(nil) }
                    .transition(.move(edge: .leading).combined(with: .opacity))
            }
            ScrollViewReader { proxy in
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(alignment: .bottom, spacing: 0) {
                        ForEach(Array(list.enumerated()), id: \.element.id) { i, s in
                            let prevActive = i == 0 ? libraryActive : activeId == list[i - 1].id
                            if !prevActive && activeId != s.id { TabSeparator() }
                            TabItem(title: s.title, active: activeId == s.id, home: false, activeBg: activeBg, fixedWidth: tabW, height: tabH, stripWidth: avail, onClose: { app.closeTab(s.id, wait: false) }) { app.activate(s.id) }
                                .id(s.id)
                                // التبويب ومعه زاويتاه المقعّرتان: ما يُمرَّر إليه ليظهر كاملًا
                                .background { Color.clear.padding(.horizontal, -HomeTab.radius).id("edge-" + s.id) }
                                .contextMenu {
                                    if i > 0 { Button(L("تحريك يمينًا", "Move left")) { app.moveTab(from: i, to: i - 1) } }
                                    if i < n - 1 { Button(L("تحريك يسارًا", "Move right")) { app.moveTab(from: i, to: i + 1) } }
                                    if app.splitId == nil, activeId != s.id, activeId != nil {
                                        Button(L("عرضه بجانب المستند الحالي", "Show beside the current document")) {
                                            if Premium.shared.require(.split) { app.openSplit(s.id) }
                                        }
                                    }
                                    Button(role: .destructive) { app.closeTab(s.id, wait: false) } label: { Text(L("إغلاق التبويب", "Close tab")) }
                                }
                                .transition(.opacity)
                        }
                    }
                    // هامش بقدر نصف قطر الزاوية كي لا تقصّ حاوية التمرير الزاويتين المقعّرتين خارج حدود التبويب
                    .padding(.horizontal, HomeTab.radius)
                    .frame(height: tabH, alignment: .bottom)
                }
                .scrollBounceBehavior(.basedOnSize)
                .scrollClipDisabled()
                .coordinateSpace(name: TabItem.strip)
                // التبويب النشط يظهر كاملًا (عند فتحه أو التنقل إليه، أو فتح غيره، أو تدوير الجهاز)
                .onChange(of: activeId) { _, _ in reveal(proxy) }
                .onChange(of: n) { old, new in if new > old { reveal(proxy) } }
                .onChange(of: total) { _, _ in reveal(proxy) }
                // يُقص عند طرفي الشريط، إلا أسفله: التبويب النشط ينزل فوق الشريط الذي تحته
                .mask { Rectangle().padding(.bottom, -TabShape.overlap) }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { avail = $0 }
        }
        // الارتفاع ثابت ولو لم يُفتح مستند: لا يتحرك ما تحت الشريط
        .frame(height: tabH)
        .background(alignment: .leading) {
            TabItem(title: L("المكتبة", "Library"), active: false, home: true, activeBg: activeBg, onClose: nil) {}
                .fixedSize().hidden().accessibilityHidden(true).allowsHitTesting(false)
                .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { homeW = $0 }
        }
        .padding(.leading, HomeTab.leading).padding(.trailing, HomeTab.trailing).padding(.top, HomeTab.top(library: libraryActive))
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { total = $0 }
        // دخول المكتبة والخروج منها، وإغلاق تبويب أو تحريكه: تنزلق التبويبات إلى أماكنها
        .animation(Motion.slide, value: libraryActive)
        .animation(Motion.slide, value: list.map(\.id))
        .background(railBg, ignoresSafeAreaEdges: [])
    }

    private func reveal(_ proxy: ScrollViewProxy) {
        guard let id = activeId else { return }
        // بعد قياس الشريط بعدد تبويباته الجديد
        DispatchQueue.main.async { withAnimation(.easeOut(duration: 0.25)) { proxy.scrollTo("edge-" + id) } }
    }
}

/// فاصل رفيع بين تبويبين غير نشطين.
private struct TabSeparator: View {
    var body: some View {
        Rectangle().fill(Palette.textSecondary.opacity(0.25)).frame(width: 1, height: 16).padding(.bottom, 12)
    }
}

/// شكل التبويب النشط كله بخط واحد: زاويتان علويتان مستديرتان، وسفليتان مقعّرتان ينساب بهما في البطاقة تحته.
/// قطعة واحدة عمدًا: القطع المتلاصقة تظهر بينها شعرات حين لا يكون حجم الأشرطة 100%.
struct TabShape: Shape {
    let r: CGFloat
    /// ما يظهر من التبويب داخل الشريط (بإحداثياته): إن وصل طرفه أثناء السحب ينتهي عنده بانحنائه نفسه، ثم ينخفض حتى يختفي.
    var from: CGFloat = -.infinity
    var to: CGFloat = .infinity
    /// ينزل بهذا القدر فوق البطاقة التي تحته، فلا يظهر خط بينهما.
    static let overlap: CGFloat = 1.5
    /// طول الزاوية المتصلة (كزوايا النظام) نسبةً إلى نصف قطرها.
    private static let reach: CGFloat = 1.52866

    func path(in rect: CGRect) -> Path {
        let l = max(rect.minX, from), w = min(rect.maxX, to), h = rect.maxY
        let room = min(1, (w - l) / (2 * self.r))
        guard room > 0 else { return Path() }
        let t = h - rect.height * room
        let r = min(self.r, (h - t) / 2)
        let k = max(0, min(self.r, (h - t - r) / Self.reach, (w - l) / 2 / Self.reach))
        var p = Path()
        p.move(to: CGPoint(x: l - r, y: h + Self.overlap))
        p.addLine(to: CGPoint(x: l - r, y: h))
        p.addArc(center: CGPoint(x: l - r, y: h - r), radius: r, startAngle: .degrees(90), endAngle: .degrees(0), clockwise: true)
        // أعلى اليسار: من الضلع إلى السطح
        func a(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: l + x * k, y: t + y * k) }
        p.addLine(to: a(0, Self.reach))
        p.addCurve(to: a(0.07491, 0.63149), control1: a(0, 1.08849), control2: a(0, 0.86841))
        p.addCurve(to: a(0.63149, 0.07491), control1: a(0.16906, 0.37282), control2: a(0.37282, 0.16906))
        p.addCurve(to: a(Self.reach, 0), control1: a(0.86841, 0), control2: a(1.08849, 0))
        // أعلى اليمين: من السطح إلى الضلع
        func b(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: w - x * k, y: t + y * k) }
        p.addLine(to: b(Self.reach, 0))
        p.addCurve(to: b(0.63149, 0.07491), control1: b(1.08849, 0), control2: b(0.86841, 0))
        p.addCurve(to: b(0.07491, 0.63149), control1: b(0.37282, 0.16906), control2: b(0.16906, 0.37282))
        p.addCurve(to: b(0, Self.reach), control1: b(0, 0.86841), control2: b(0, 1.08849))
        p.addLine(to: CGPoint(x: w, y: h - r))
        p.addArc(center: CGPoint(x: w + r, y: h - r), radius: r, startAngle: .degrees(180), endAngle: .degrees(90), clockwise: true)
        p.addLine(to: CGPoint(x: w + r, y: h + Self.overlap))
        p.closeSubpath()
        return p
    }
}

/// تبويب كتبويبات المستندات: غير النشط نص فقط بلا خلفية، والنشط بلون ما تحته بزوايا علوية مستديرة.
private struct TabItem: View {
    @Environment(\.colorScheme) private var themeTick // يعيد الرسم عند تغيير الثيم
    let title: String
    let active: Bool
    let home: Bool
    let activeBg: Color
    var fixedWidth: CGFloat? = nil
    var height = HomeTab.height
    /// عرض الشريط الذي يُسحب فيه التبويب.
    var stripWidth: CGFloat? = nil
    let onClose: (() -> Void)?
    let onTap: () -> Void
    static let strip = "tabStrip"
    /// سُحب حتى خرج اسمه من بداية الشريط: زر إغلاقه وحده يبدو تابعًا لما قبله، فيختفي معه.
    @State private var nameGone = false
    @State private var nameW: CGFloat = 100

    /// اسم التبويب غير النشط يتلاشى عند طرفي الشريط، ولا يمس التلاشي ما هو ظاهر كاملًا.
    @ViewBuilder private var edges: some View {
        if let stripWidth {
            GeometryReader { g in
                EdgeFade(width: HomeTab.radius).frame(width: stripWidth).offset(x: -g.frame(in: .named(Self.strip)).minX)
            }
        } else { Rectangle() }
    }

    /// شكل التبويب النشط بقدر ما يظهر منه.
    private func shape(_ fill: Color) -> some View {
        GeometryReader { g in
            let x = stripWidth == nil ? 0 : g.frame(in: .named(Self.strip)).minX
            TabShape(r: HomeTab.radius, from: stripWidth == nil ? -.infinity : HomeTab.radius - x,
                     to: stripWidth.map { $0 - HomeTab.radius - x } ?? .infinity).fill(fill)
        }
    }

    var body: some View {
        let under = active ? activeBg : (activeBg == Palette.spine ? Palette.tabRail : Palette.chromeRail)
        let dark = under.luminance < 0.4
        let fg = dark ? Color.white : Palette.navyText
        let muted = dark ? Palette.chromeMuted : Palette.textSecondary
        // علامة التبويب النشط: زرقاء على الفاتح، وبيضاء على الأزرق
        let mark = dark ? Color.white : Palette.gold
        Button(action: onTap) {
            HStack(spacing: 0) {
                if home {
                    PhIcon(active ? "ph_books_fill" : "ph_books", active ? mark : muted, 18)
                    Spacer().frame(width: 7)
                } else if active {
                    Circle().fill(mark).frame(width: 6, height: 6)
                    Spacer().frame(width: 8)
                }
                if fixedWidth != nil {
                    Text(title).font(Fonts.sans(14, active ? .bold : .regular)).foregroundColor(active ? fg : muted).lineLimit(1)
                        .truncationMode(.tail)
                        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { nameW = $0 }
                        .frame(maxWidth: .infinity, alignment: .leading)
                } else {
                    Text(title).font(Fonts.sans(14, active ? .bold : .regular)).foregroundColor(active ? fg : muted).lineLimit(1)
                        .frame(maxWidth: 200, alignment: .leading).fixedSize(horizontal: true, vertical: false)
                }
                // مكان زر الإغلاق (يوضع فوقه خارج زر التبويب)
                if onClose != nil { Spacer().frame(width: 32) }
            }
            .padding(.leading, 14).padding(.trailing, onClose == nil ? 16 : 4)
            .frame(width: fixedWidth, height: height)
            .contentShape(Rectangle())
        }
        // أثر النقر: إضاءة ناعمة داخل شكل التبويب تتلاشى (بدل حدود حادة)
        .buttonStyle(TabPressStyle(tint: fg))
        .overlay(alignment: .trailing) {
            if let close = onClose {
                Button(action: close) { PhIcon("ph_close", muted, 15, L("إغلاق التبويب", "Close tab")).frame(width: 30, height: 30) }
                    .padding(.trailing, 4)
                    .opacity(nameGone ? 0 : 1).allowsHitTesting(!nameGone)
            }
        }
        // الاسم لا يتجاوز شكل التبويب حين يُسحب إلى طرف الشريط
        .mask { if active { shape(.black) } else { edges } }
        .background { if active { shape(activeBg) } }
        .animation(Motion.enter, value: active)
        .onGeometryChange(for: Bool.self) { g in
            fixedWidth != nil && g.frame(in: .named(Self.strip)).minX + (active ? 28 : 14) + nameW < HomeTab.radius + 10
        } action: { gone in withAnimation(.easeOut(duration: 0.15)) { nameGone = gone } }
    }
}

/// ضغط التبويب: إضاءة خفيفة بزوايا مستديرة داخله، تظهر بسرعة وتتلاشى بهدوء.
private struct TabPressStyle: ButtonStyle {
    let tint: Color
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .background(
                RoundedRectangle(cornerRadius: 10, style: .continuous)
                    .fill(tint.opacity(configuration.isPressed ? 0.10 : 0))
                    .padding(3)
                    .animation(.easeOut(duration: configuration.isPressed ? 0.09 : 0.22), value: configuration.isPressed)
            )
    }
}

// ---------------------------------------------------------------- مستندان جنبًا إلى جنب

// ---------------------------------------------------------------- رمز القفل

/// نافذة إضافة ملف: الاسم والنسبة والمرحلة وزر الإلغاء؛ التطبيق يبقى يستجيب أثناءها.
private struct ImportProgressOverlay: View {
    @EnvironmentObject var app: AppController
    var body: some View {
        if let p = app.importProgress {
            ZStack {
                Color.black.opacity(0.25).ignoresSafeArea()
                VStack(spacing: 0) {
                    ProgressView().controlSize(.large).tint(Palette.navy)
                    Text(p.title ?? (p.count > 1 ? L("جارٍ إضافة الملفات (\(p.index + 1) من \(p.count))…", "Adding files (\(p.index + 1) of \(p.count))…")
                                     : L("جارٍ إضافة الملف…", "Adding the file…")))
                        .font(Fonts.sans(17, .bold)).foregroundColor(Palette.textPrimary).padding(.top, 12)
                    Text(p.name).font(Fonts.sans(13)).foregroundColor(Palette.textSecondary).lineLimit(1).padding(.top, 4)
                    ProgressView(value: p.fraction).tint(Palette.navy).padding(.top, 14)
                        .animation(.easeOut(duration: 0.2), value: p.fraction)
                    HStack {
                        Text("\(Int(p.fraction * 100))%")
                        Spacer()
                        Text(p.phase)
                    }
                    .font(Fonts.sans(12.5)).foregroundColor(Palette.textSecondary).padding(.top, 8)
                    Button { app.importCancel = true } label: {
                        Text(L("إلغاء", "Cancel")).font(Fonts.sans(14)).foregroundColor(Palette.danger).padding(.vertical, 8).padding(.horizontal, 16)
                    }
                    .padding(.top, 8)
                }
                .padding(22)
                .frame(width: 360)
                .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(Palette.surface))
                .shadow(color: .black.opacity(0.25), radius: 20, y: 8)
            }
            .transition(.opacity)
        }
    }
}
