import SwiftUI
import UIKit

// الجولة الأولى: للمستخدم الجديد فقط. قسم في المكتبة بعد الدخول، وقسم في أول مستند يفتحه.
// تعاد من الإعدادات ← حول. أماكن الأزرار تُقاس من الشاشة نفسها (tourAnchor)، فتصح مع كل حجم واتجاه.

final class AppTour: ObservableObject {
    static let shared = AppTour()

    enum Step: Int, CaseIterable {
        case welcome, create, topics      // المكتبة
        case pen, undo, more, custom      // المستند

        var inLibrary: Bool { rawValue <= Step.topics.rawValue }
    }

    @Published private(set) var step: Step?
    @Published fileprivate var rects: [String: CGRect] = [:]
    /// نافذة «تعرّف على الأدوات» من آخر خطوة.
    @Published var toolsOpen = false

    static let libraryPart = 1, documentPart = 2
    private static let key = "tour_left"
    private var prefs: UserDefaults { .standard }
    /// ما بقي من الجولة (libraryPart وdocumentPart).
    private(set) var left: Int {
        get { prefs.integer(forKey: Self.key) }
        set { prefs.set(newValue, forKey: Self.key) }
    }
    private var penBarWas: Bool?
    private var waiting = false

    /// أول تشغيل بعد التثبيت أو التحديث: يُقرَّر مرة واحدة، قبل أن يحفظ التطبيق أي إعداد.
    /// من عنده مكتبة أو إعدادات سابقة ليس جديدًا فلا تظهر له.
    static func decide(_ p: UserDefaults, hasLibrary: Bool) {
        guard p.object(forKey: key) == nil else { return }
        let used = hasLibrary || p.object(forKey: "app_lang") != nil || p.object(forKey: "english") != nil || p.bool(forKey: "login_seen")
        p.set(used ? 0 : libraryPart | documentPart, forKey: key)
    }

    /// لقطات العرض لا تظهر فيها الجولة وحدها.
    private static let demo = ProcessInfo.processInfo.arguments.contains("-hamishDemo") || NSClassFromString("XCTestCase") != nil

    /// خطوات القسم: خطوة عنصرها غير ظاهر (المواضيع في نافذة ضيقة) تُترك.
    var steps: [Step] {
        guard let s = step else { return [] }
        return s.inLibrary ? (rects["topics"] == nil && rects["menu"] == nil ? [.create] : [.create, .topics]) : [.pen, .undo, .more, .custom]
    }

    var isLast: Bool { step == steps.last }

    /// يبدأ القسم المناسب للشاشة المفتوحة إن بقي، بعد أن تستقر الشاشة ولا نافذة فوقها.
    func check(after: Double = 0.8, tries: Int = 60) {
        guard !Self.demo, left != 0, step == nil, !waiting else { return }
        waiting = true
        DispatchQueue.main.asyncAfter(deadline: .now() + after) { [weak self] in
            guard let self else { return }
            self.waiting = false
            let app = AppController.shared
            guard self.step == nil, app.loginSeen || !Cloud.loginOn else { return }
            guard !Self.covered, app.importProgress == nil, !app.settingsOpen else {
                if tries > 0 { self.check(after: 0.5, tries: tries - 1) }
                return
            }
            if app.activeId == nil {
                if self.left & Self.libraryPart != 0 { self.show(.welcome) }
            } else if self.left & Self.documentPart != 0, let s = app.session(app.activeId), !s.isMap, s.failed == nil, !app.focusMode, app.splitId == nil {
                self.show(.pen)
            }
        }
    }

    /// نافذة أو قائمة مفتوحة فوق الشاشة.
    private static var covered: Bool {
        let w = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow }.first
        return w?.rootViewController?.presentedViewController != nil
    }

    func show(_ s: Step) {
        prepare(s)
        withAnimation(.easeInOut(duration: 0.25)) { step = s }
    }

    /// يفتح الشريط الذي تشرحه الخطوة ويغلق غيره.
    private func prepare(_ s: Step) {
        let app = AppController.shared
        guard !s.inLibrary, let doc = app.session(app.focusId) else { return }
        if penBarWas == nil { penBarWas = app.penBarOpen }
        if s == .pen {
            app.pickLeft()
            app.lassoActive = false
            app.shapeActive = false
            app.tapeActive = false
            doc.drawerOpen = false
            doc.summaryOpen = false
            doc.pageMenuOpen = false
            app.selectTool(app.lastPen)
        }
        withAnimation(Motion.enter) {
            app.penBarOpen = s == .pen
            doc.insertBarOpen = s == .more
        }
    }

    func next() {
        guard let s = step else { return }
        if s == .welcome { return show(.create) }
        let all = steps
        guard let i = all.firstIndex(of: s), i + 1 < all.count else { return finish() }
        show(all[i + 1])
    }

    func back() {
        guard let s = step, let i = steps.firstIndex(of: s), i > 0 else { return }
        show(steps[i - 1])
    }

    /// انتهى القسم الظاهر.
    func finish() {
        guard let s = step else { return }
        left &= s.inLibrary ? ~Self.libraryPart : ~Self.documentPart
        hide()
    }

    /// «تخطي»: لا يظهر شيء من الجولة بعدها إلا بطلب من الإعدادات.
    func skip() {
        left = 0
        hide()
    }

    /// خرج المستخدم من الشاشة قبل أن ينتهي القسم: يبقى للمرة القادمة.
    func screenChanged() {
        if let s = step, s.inLibrary != (AppController.shared.activeId == nil) { hide() }
        check()
    }

    private func hide() {
        let app = AppController.shared
        if step?.inLibrary == false {
            withAnimation(Motion.enter) {
                if let was = penBarWas { app.penBarOpen = was }
                app.tabs.forEach { $0.insertBarOpen = false }
            }
        }
        penBarWas = nil
        withAnimation(.easeOut(duration: 0.2)) { step = nil }
    }

    /// من الإعدادات: الجولة من أولها، في المكتبة ثم في أول مستند يُفتح.
    func restart() {
        let app = AppController.shared
        left = Self.libraryPart | Self.documentPart
        app.settingsOpen = false
        if app.activeId != nil { app.activate(nil) }
        check()
    }
}

// ---------------------------------------------------------------- أماكن العناصر

extension View {
    /// يسجّل مكان هذا العنصر لتشير إليه الجولة.
    func tourAnchor(_ key: String) -> some View {
        onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { r in
            if AppTour.shared.rects[key] != r { AppTour.shared.rects[key] = r }
        }
    }
}

extension AppTour {
    /// العنصر لم يعد على الشاشة (القائمة الجانبية في نافذة ضيقة).
    func forget(_ key: String) { rects[key] = nil }
}

// ---------------------------------------------------------------- الرسم

/// طبقة الجولة فوق التطبيق كله: خلفية معتمة، وإطار أبيض حول ما تشرحه الخطوة، وفقاعة بسهم إليه.
struct AppTourLayer: View {
    @ObservedObject private var tour = AppTour.shared
    @EnvironmentObject var app: AppController
    @State private var card: CGSize = CGSize(width: 440, height: 170)

    /// لا شيء حين لا جولة: طبقة شفافة بملء الشاشة تحجب كل الأزرار عن VoiceOver.
    var body: some View {
        if tour.step != nil { layer }
    }

    private var layer: some View {
        GeometryReader { g in
            let o = g.frame(in: .global).origin
            ZStack(alignment: .topLeading) {
                if let s = tour.step {
                    let holes = targets(s).map { $0.offsetBy(dx: -o.x, dy: -o.y).insetBy(dx: -5, dy: -5) }
                    TourDim(holes: holes)
                        .contentShape(Rectangle())
                        .onTapGesture {}
                    if s == .welcome {
                        welcome.frame(width: min(420, g.size.width - 40))
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                    } else {
                        bubble(s, holes.last, g.size)
                    }
                }
            }
            .frame(width: g.size.width, height: g.size.height, alignment: .topLeading)
        }
        .ignoresSafeArea()
        .environment(\.layoutDirection, .leftToRight)
        .accessibilityElement(children: .contain)
        .accessibilityAddTraits(.isModal)
    }

    private func targets(_ s: AppTour.Step) -> [CGRect] {
        let keys: [String]
        switch s {
        case .welcome, .undo: keys = []
        case .create: keys = ["new"]
        // نافذة ضيقة: القائمة خلف زرها
        case .topics: keys = tour.rects["topics"] == nil ? ["menu"] : ["topics"]
        case .pen: keys = app.toolbarStyle == .penBar ? ["pen", "penBar"] : ["pen"]
        case .more: keys = ["insert", "insertBar"]
        case .custom: keys = ["toolbar"]
        }
        return keys.compactMap { k in
            guard var r = tour.rects[k] else { return nil }
            // قائمة مواضيع طويلة: أولها فقط
            if k == "topics" { r.size.height = min(r.height, 182) }
            return r
        }
    }

    private func texts(_ s: AppTour.Step) -> (String, String) {
        switch s {
        case .welcome: return (L("أهلًا بك في Special notebook", "Welcome to Special notebook"),
                               L("جولة قصيرة تريك كيف تبدأ وتكتب وتجد كل أداة.", "A short tour shows you how to start, write and find every tool."))
        case .create: return (L("ابدأ من هنا", "Start here"),
                              L("استورد PDF أو PowerPoint أو صورًا، أو أنشئ ملاحظة فارغة.", "Import a PDF, PowerPoint or photos, or create a blank note."))
        case .topics: return (L("رتّب حسب الموضوع", "Organize by topic"),
                              tour.rects["topics"] == nil
                              ? L("افتح هذه القائمة لتضيف موضوعًا لكل مادة، ثم انقل المستندات إليه.", "Open this menu to add a topic for each subject, then move documents into it.")
                              : L("أضف موضوعًا لكل مادة، ثم انقل المستندات إليه.", "Add a topic for each subject, then move documents into it."))
        case .pen: return (L("اختر قلمك", "Choose your pen"),
                           L("انقر القلم ليفتح هذا الشريط: الأقلام والألوان والأحجام.", "Tap the pen to open this bar: pens, colors and sizes."))
        case .undo: return (L("تراجع بنقرة", "Undo with a tap"),
                            L("انقر الصفحة بإصبعين للتراجع، وبثلاثة للإعادة.", "Tap the page with two fingers to undo, with three to redo."))
        case .more: return (L("أدوات أخرى هنا", "More tools here"),
                            L("الصور والملصقات والنص والتسجيل وغيرها تُفتح من هذا السهم.", "Images, stickers, text, recording and more open from this arrow."))
        case .custom: return (L("اجعل الشريط كما تريد", "Make the toolbar yours"),
                              L("شاهد ما تفعله كل أداة، واختر ما يظهر منها. تجدها لاحقًا في الإعدادات، القلم والإيماءات.", "See what each tool does, and choose which ones to show. You can find it later in Settings, Pen & gestures."))
        }
    }

    private var softFill: Color { ThemeState.light ? Color(hex: 0xFFEDF1F7) : Color(hex: 0xFF2A2D34) }

    private func button(_ t: String, main: Bool, id: String, wide: Bool = false, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(t).font(Fonts.sans(15, .bold)).foregroundColor(main ? .white : Palette.textPrimary).lineLimit(1)
                .padding(.horizontal, 22).frame(height: 44).frame(maxWidth: wide ? .infinity : nil)
                .background(Capsule().fill(main ? Color(hex: 0xFF1265DB) : softFill))
        }
        .buttonStyle(PressScale())
        .accessibilityIdentifier(id)
    }

    private var welcome: some View {
        let t = texts(.welcome)
        return VStack(spacing: 0) {
            AppLogo(size: 76)
            Text(t.0).font(Fonts.display(23)).foregroundColor(Palette.textPrimary).multilineTextAlignment(.center).padding(.top, 16)
            Text(t.1).font(Fonts.sans(15)).foregroundColor(Palette.textSecondary).multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true).padding(.top, 8)
            VStack(spacing: 10) {
                button(L("ابدأ الجولة", "Start the tour"), main: true, id: "tour-next", wide: true) { tour.next() }
                button(L("تخطي", "Skip"), main: false, id: "tour-skip", wide: true) { tour.skip() }
            }
            .padding(.top, 24)
        }
        .padding(28)
        .background(RoundedRectangle(cornerRadius: 26, style: .continuous).fill(Palette.surface))
        .shadow(color: .black.opacity(0.3), radius: 24, y: 10)
        .transition(.opacity)
    }

    private func bubble(_ s: AppTour.Step, _ target: CGRect?, _ area: CGSize) -> some View {
        let w = min(440, area.width - 32), arrow: CGFloat = 13, gap: CGFloat = 20
        let side = s == .topics && target != nil && tour.rects["topics"] != nil
        let r = target ?? CGRect(x: area.width / 2, y: area.height * 0.46, width: 0, height: 0)
        let x = side ? min(r.maxX + gap, area.width - w - 16) : min(max(16, r.midX - w / 2), area.width - w - 16)
        let y = side ? min(max(24, r.midY - card.height / 2), max(24, area.height - card.height - 24)) : min(r.maxY + gap, max(24, area.height - card.height - 24))
        return ZStack(alignment: .topLeading) {
            if s == .undo { TwoFingerTap().position(x: r.midX, y: r.midY - 70) }
            if target != nil {
                TourArrow(left: side).fill(Palette.surface)
                    .frame(width: side ? arrow : arrow * 2, height: side ? arrow * 2 : arrow)
                    .offset(x: side ? x - arrow + 0.5 : min(max(x + 26, r.midX), x + w - 26) - arrow, y: side ? r.midY - arrow : y - arrow + 0.5)
            }
            content(s).frame(width: w)
                .onGeometryChange(for: CGSize.self) { $0.size } action: { card = $0 }
                .offset(x: x, y: y)
        }
        .id(s)
        .transition(.opacity)
    }

    private func content(_ s: AppTour.Step) -> some View {
        let t = texts(s), all = tour.steps, last = tour.isLast
        return VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .firstTextBaseline) {
                Text(t.0).font(Fonts.display(19)).foregroundColor(Palette.textPrimary)
                Spacer(minLength: 8)
                if !last {
                    Button { tour.skip() } label: {
                        Text(L("تخطي", "Skip")).font(Fonts.sans(14, .bold)).foregroundColor(Palette.textSecondary)
                            .padding(.horizontal, 10).padding(.vertical, 8).contentShape(Rectangle())
                    }
                    .padding(.trailing, -10)
                    .accessibilityIdentifier("tour-skip")
                }
            }
            Text(t.1).font(Fonts.sans(15)).foregroundColor(Palette.textSecondary).lineSpacing(3)
                .fixedSize(horizontal: false, vertical: true).padding(.top, 6)
            if s == .custom {
                button(L("عرض كل الأدوات", "See all tools"), main: false, id: "tour-tools", wide: true) {
                    tour.finish()
                    tour.toolsOpen = true
                }
                .padding(.top, 16)
            }
            HStack(spacing: 8) {
                HStack(spacing: 7) {
                    ForEach(all, id: \.rawValue) { d in
                        Capsule().fill(d == s ? Color(hex: 0xFF1265DB) : Palette.textSecondary.opacity(0.3)).frame(width: d == s ? 20 : 7, height: 7)
                    }
                }
                .accessibilityHidden(true)
                Spacer(minLength: 8)
                if s != all.first { button(L("رجوع", "Back"), main: false, id: "tour-back") { tour.back() } }
                button(last ? L("تم", "Done") : L("التالي", "Next"), main: true, id: "tour-next") { tour.next() }
            }
            .padding(.top, 18)
        }
        .padding(.horizontal, 26).padding(.vertical, 22)
        .background(RoundedRectangle(cornerRadius: 24, style: .continuous).fill(Palette.surface).shadow(color: .black.opacity(0.3), radius: 22, y: 10))
    }
}

/// التعتيم مع فتحات فوق ما تشرحه الخطوة، وحول كل فتحة إطار أبيض.
private struct TourDim: View {
    let holes: [CGRect]

    private func shape(_ r: CGRect) -> Path { Path(roundedRect: r, cornerRadius: min(22, r.height * 0.36), style: .continuous) }

    var body: some View {
        Canvas { c, size in
            var p = Path(CGRect(origin: .zero, size: size))
            for h in holes { p.addPath(shape(h)) }
            c.fill(p, with: .color(.black.opacity(0.55)), style: FillStyle(eoFill: true))
            for h in holes { c.stroke(shape(h), with: .color(.white), lineWidth: 4) }
        }
    }
}

private struct TourArrow: Shape {
    let left: Bool
    func path(in r: CGRect) -> Path {
        var p = Path()
        if left {
            p.move(to: CGPoint(x: r.maxX, y: r.minY))
            p.addLine(to: CGPoint(x: r.minX, y: r.midY))
            p.addLine(to: CGPoint(x: r.maxX, y: r.maxY))
        } else {
            p.move(to: CGPoint(x: r.minX, y: r.maxY))
            p.addLine(to: CGPoint(x: r.midX, y: r.minY))
            p.addLine(to: CGPoint(x: r.maxX, y: r.maxY))
        }
        p.closeSubpath()
        return p
    }
}

/// نقرة بإصبعين: دائرتان برتقاليتان تنبضان.
private struct TwoFingerTap: View {
    @Environment(\.accessibilityReduceMotion) private var still
    @State private var on = false
    var body: some View {
        HStack(spacing: 34) {
            ForEach(0..<2, id: \.self) { i in
                ZStack {
                    Circle().fill(Color(hex: 0xFFFFA726).opacity(0.35)).frame(width: 64, height: 64).scaleEffect(on || still ? 1 : 0.6)
                    Circle().fill(Color(hex: 0xFFFFA726)).frame(width: 30, height: 30).overlay(Circle().stroke(.white, lineWidth: 3))
                }
                .offset(y: i == 0 ? 8 : -8)
            }
        }
        .onAppear { if !still { withAnimation(.easeInOut(duration: 0.7).repeatForever(autoreverses: true)) { on = true } } }
        .accessibilityHidden(true)
    }
}
