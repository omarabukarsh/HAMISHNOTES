import SwiftUI
import UIKit
import UIKit.UIGestureRecognizerSubclass

// الشاشة المقسومة: صفحتان جنبًا إلى جنب، وفوقهما شريط أدوات واحد. الأداة تعمل على الصفحتين مباشرة،
// وأزرار الشريط (التراجع، الصفحات، البحث، الملخصات…) تعمل على آخر مستند لُمس.

/// ما يرسمه ReaderScreen: الشاشة كاملة، أو الصفحة وحدها (في الشاشة المقسومة)، أو الشريط وما يتبعه وحده.
enum ReaderPart { case whole, page, chrome }

extension AppController {
    func session(_ id: String?) -> DocSession? { id.flatMap { i in tabs.first { $0.id == i } } }

    /// المستند الذي تعمل عليه أزرار الشريط: آخر ما لُمس في الشاشة المقسومة، وإلا المفتوح.
    var focusId: String? {
        if let f = splitFocusId, splitId != nil, f == activeId || f == splitId { return f }
        return activeId
    }

    /// المستندات الظاهرة الآن.
    var visibleSessions: [DocSession] {
        guard let a = session(activeId) else { return [] }
        guard !focusMode, let sid = splitId, sid != activeId, let b = session(sid) else { return [session(focusId) ?? a] }
        return [a, b]
    }

    /// درج الصور أو الملصقات مفتوح (واحد للمستندين).
    var trayShown: Bool { visibleSessions.contains { $0.trayMode != nil } }

    /// ينقل عمل الشريط إلى المستند الذي لُمس، ومعه ما كان مفتوحًا من لوحات الشريط. التبويب النشط لا يتغير.
    func focusSplit(_ id: String) {
        guard let sid = splitId, id == activeId || id == sid, let old = session(focusId), let new = session(id), old !== new else { return }
        old.handChrome(to: new)
        splitFocusId = id
    }

    /// عنصر من الدرج ينتظر نقرة: على أي من المستندين الظاهرين.
    func setPending(_ p: DocSession.PendingPlace?) { visibleSessions.forEach { $0.pendingPlace = p } }
}

extension DocSession {
    /// لوحات الشريط المفتوحة تنتقل إلى المستند الآخر كما هي.
    func handChrome(to o: DocSession) {
        if inlineEditId != nil { finishInlineEdit() }
        var t = Transaction()
        t.disablesAnimations = true
        withTransaction(t) {
            o.drawerOpen = drawerOpen
            o.summaryOpen = summaryOpen
            o.pageMenuOpen = pageMenuOpen
            o.trayMode = trayMode
            // بحث مفتوح في الآخر يبقى مكان شريط الإدراج
            o.insertBarOpen = insertBarOpen && !o.searchOpen
            drawerOpen = false
            summaryOpen = false
            pageMenuOpen = false
            trayMode = nil
            insertBarOpen = false
        }
    }

    /// نسخة من صورة أو ملصق في مستند آخر: بنفس حجمها قياسًا إلى عرض الصفحة، ووسطها عند النقطة. الأصل يبقى كما هو.
    @discardableResult
    func copyImage(_ im: ImageItem, to o: DocSession, page: Int, at p: CGPoint) -> String? {
        guard let pid = o.pageId(page) else { return nil }
        if o.id != id && !im.file.hasPrefix("sticker:") {
            guard Repository.safeName(im.file) else { return nil }
            let src = repo.mediaDir(id).appendingPathComponent(im.file)
            let dst = o.repo.mediaDir(o.id).appendingPathComponent(im.file)
            if !FileManager.default.fileExists(atPath: dst.path) {
                do { try FileManager.default.copyItem(at: src, to: dst) } catch {
                    AppController.shared.say(.error, L("تعذر إضافة الصورة", "Could not add the image"))
                    return nil
                }
            }
        }
        let from = index(of: im.page).map { pageSize($0).width } ?? 0
        let size = o.pageSize(page)
        var c = im
        c.id = UUID().uuidString
        c.page = pid
        if from > 0 { c.w = im.w * size.width / from }
        let h = c.w / max(0.01, c.aspect)
        c.x = min(max(0, p.x - c.w / 2), max(0, size.width - c.w))
        c.y = min(max(0, p.y - h / 2), max(0, size.height - h))
        o.upsertImage(c)
        return c.id
    }
}

// ---------------------------------------------------------------- آخر مستند لُمس

/// المستند الذي لُمست صفحته. لا يتغير الشريط إلا بعد رفع الإصبع أو القلم: تبديل الأدوات أثناء اللمس يقطع الكتابة.
enum SplitTouch {
    private static var candidate: String?

    /// بدأت لمسة على صفحة هذا المستند.
    static func began(_ id: String) {
        guard AppController.shared.splitId != nil else { return }
        candidate = id
    }

    /// رُفعت كل الأصابع.
    static func ended() {
        guard let id = candidate else { return }
        candidate = nil
        DispatchQueue.main.async { AppController.shared.focusSplit(id) }
    }
}

/// يراقب نهاية اللمس في النافذة: لا يتعرّف على شيء أبدًا، فلا يؤخر أي إيماءة ولا يلغيها.
final class TouchEndRecognizer: UIGestureRecognizer {
    init() {
        super.init(target: nil, action: nil)
        cancelsTouchesInView = false
        delaysTouchesBegan = false
        delaysTouchesEnded = false
    }

    private func check(_ event: UIEvent) {
        let down = (event.allTouches ?? []).contains { $0.phase != .ended && $0.phase != .cancelled }
        guard !down else { return }
        SplitTouch.ended()
        state = .failed
    }

    /// اللمسة التي وصلت إلى الصفحة نفسها وحدها: لمس الشريط أو لوحاته فوق صفحة لا ينقل الشريط إليها.
    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
        var v = touches.first?.view
        while let x = v {
            if let h = x as? ReaderHostView {
                if let d = h.docId { SplitTouch.began(d) }
                return
            }
            v = x.superview
        }
    }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) { check(event) }
    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent) { check(event) }
    override func canPrevent(_ g: UIGestureRecognizer) -> Bool { false }
    override func canBePrevented(by g: UIGestureRecognizer) -> Bool { false }
}

// ---------------------------------------------------------------- الصورة من مستند إلى آخر

/// صورة تُسحب من صفحتها إلى المستند الآخر: تتبع الإصبع فوق الشاشة كلها، والأصلية تبقى مكانها.
final class ImageCarry {
    static let shared = ImageCarry()
    private var preview: UIImageView?

    /// true ما دام الإصبع فوق المستند الآخر (فتبقى الصورة الأصلية في مكانها).
    func step(_ g: UIPanGestureRecognizer, from s: DocSession, item: ImageItem, size: CGSize, angle: CGFloat) -> Bool {
        guard let w = g.view?.window else { return false }
        let p = g.location(in: nil)
        guard let o = AppController.shared.visibleSessions.first(where: { $0 !== s }),
              o.viewportHook?()?.contains(p) == true else {
            drop(of: s)
            return false
        }
        switch g.state {
        case .began, .changed:
            if preview == nil, let img = s.image(for: item) {
                let v = UIImageView(image: img)
                v.bounds.size = size
                v.isUserInteractionEnabled = false
                v.alpha = 0.92
                v.layer.shadowColor = UIColor.black.cgColor
                v.layer.shadowOpacity = 0.25
                v.layer.shadowRadius = 10
                v.layer.shadowOffset = CGSize(width: 0, height: 5)
                v.transform = CGAffineTransform(rotationAngle: angle)
                w.addSubview(v)
                preview = v
                UISelectionFeedbackGenerator().selectionChanged()
            }
            preview?.center = p
            _ = o.trayDropHook?(p, false)
        case .ended:
            let hit = o.trayDropHook?(p, true)
            clear()
            guard let (page, at) = hit else { return true }
            // بعد انتهاء الإيماءة: تحديد النسخة يعيد رسم إطار الصورة الأصلية
            DispatchQueue.main.async {
                guard let new = s.copyImage(item, to: o, page: page, at: at) else { return }
                s.selectedImage = nil
                o.selectedImage = new
                AppController.shared.focusSplit(o.id)
                AppController.shared.say(.done, L("نُسخت الصورة إلى المستند الآخر", "Copied to the other document"))
            }
        default:
            _ = o.trayDropHook?(nil, true)
            clear()
        }
        return true
    }

    private func drop(of s: DocSession) {
        guard preview != nil else { return }
        for o in AppController.shared.visibleSessions where o !== s { _ = o.trayDropHook?(nil, true) }
        clear()
    }

    private func clear() {
        preview?.removeFromSuperview()
        preview = nil
    }
}

// ---------------------------------------------------------------- الشاشة

/// عرض مستندين جنبًا إلى جنب وبينهما فاصل يُسحب لتغيير النسبة.
struct SplitReaders: View {
    @EnvironmentObject var app: AppController
    let first: DocSession
    let second: DocSession
    @State private var frac: CGFloat = 0.5
    @GestureState private var drag: CGFloat = 0
    /// ارتفاع الشريط المشترك: الصفحتان تبدآن تحته.
    @State private var barH = ReaderScreen.lastBar

    /// خريطة ذهنية بجانب مستند: لها شريطها، فيبقى لكل جهة شريطها.
    private var joined: Bool { !first.isMap && !second.isMap && first.failed == nil && second.failed == nil }

    var body: some View {
        ZStack(alignment: .top) {
            GeometryReader { g in
                let w = g.size.width
                let f = max(0.25, min(0.75, frac + drag / max(1, w)))
                HStack(spacing: 0) {
                    pane(first).frame(width: max(0, w * f - 5))
                    divider(w)
                    pane(second)
                }
            }
            .accessibilityElement(children: .contain)
            if joined, let s = app.session(app.focusId) {
                ReaderScreen(session: s, part: .chrome, onBar: { barH = $0 })
                    .accessibilityElement(children: .contain).zIndex(2)
            }
        }
    }

    private func pane(_ s: DocSession) -> some View {
        ReaderScreen(session: s, part: joined ? .page : .whole, barTop: barH).id(s.id)
    }

    private func divider(_ w: CGFloat) -> some View {
        let light = ThemeState.light
        return ZStack {
            light ? Color(hex: 0xFFC5D3E8) : Color(hex: 0xFF26282E)
            Capsule().fill(light ? Color(hex: 0xFF8495B5) : Color(hex: 0xFF8A8F99)).frame(width: 4, height: 44)
        }
        .frame(width: 10)
        // مساحة لمس أوسع من الخط المرسوم
        .contentShape(Rectangle().inset(by: -8))
        .gesture(DragGesture(coordinateSpace: .global)
            .updating($drag) { v, st, _ in st = v.translation.width }
            .onEnded { v in frac = max(0.25, min(0.75, frac + v.translation.width / max(1, w))) })
        .accessibilityElement()
        .accessibilityIdentifier("split-divider")
        // زر الإغلاق فوق الفاصل لا داخله: لو كان داخله لأخذ إطار الفاصل كله (VoiceOver يضغط وسط الإطار)
        .overlay(alignment: .top) {
            Button { app.closeSplit() } label: {
                PhIcon("ph_close", .white, 12, L("إغلاق عرض مستندين", "Close split view"))
                    .frame(width: 24, height: 24).background(Circle().fill(Palette.navy))
                    .frame(width: 40, height: 40).contentShape(Rectangle())
            }
            .accessibilityIdentifier("split-close")
            .fixedSize()
            // تحت شريط القلم وأدوات الإدراج الطافية فلا تغطيه
            .padding(.top, joined ? barH + 62 * app.toolbarScale : 0)
        }
        .zIndex(1)
    }
}
