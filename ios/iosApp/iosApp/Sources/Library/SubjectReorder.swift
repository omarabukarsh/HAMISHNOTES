import SwiftUI

/// ترتيب المواد والمجلدات في القائمة الجانبية بالسحب: ضغط مطوّل ثم سحب إلى المكان الجديد بين إخوتها.
/// تتحرك البقية أثناء السحب، ويُحفظ عند رفع الإصبع. لصفحة المكتبة ترتيب آخر مستقل (OrderFoldersSheet).
@MainActor final class SubjectDrag: ObservableObject {
    /// موضع الإصبع: وحده في كائن مستقل كي لا تُرسم المكتبة كلها مع كل حركة.
    final class Finger: ObservableObject { @Published var at: CGPoint = .zero }

    static let space = "side"

    /// المادة المضغوطة (بدأ الضغط المطوّل).
    @Published private(set) var held: String?
    /// بدأ السحب فعلًا (لا مجرد ضغط مطوّل).
    @Published private(set) var moving = false
    let finger = Finger()
    /// أماكن المواد الظاهرة.
    var frames: [String: CGRect] = [:]
    /// ارتفاع القائمة الظاهر: السحب عند طرفيها يمرّرها.
    var span: CGFloat = 0
    var scrollTo: ((String) -> Void)?
    /// رفع الإصبع بعد الضغط المطوّل لا يفتح المادة أيضًا.
    private(set) var swallowTap = false
    private var changed = false
    private var edge: Timer?

    func isMoving(_ s: String) -> Bool { moving && held == s }

    /// true: بدأ الضغط المطوّل الآن.
    func hold(_ s: String) -> Bool {
        guard held == nil else { return false }
        held = s
        changed = false
        swallowTap = true
        UIImpactFeedbackGenerator(style: .medium).impactOccurred()
        return true
    }

    /// true: بدأ السحب الآن.
    func move(_ s: String, to at: CGPoint, by d: CGSize) -> Bool {
        guard held == s else { return false }
        if !moving {
            // قائمة الخيارات مفتوحة: رجفة الإصبع لا تغلقها
            guard hypot(d.width, d.height) > 14 else { return false }
            finger.at = at
            withAnimation(Motion.enter) { moving = true }
            edge = Timer.scheduledTimer(withTimeInterval: 0.3, repeats: true) { [weak self] _ in
                MainActor.assumeIsolated { self?.scrollAtEdge() }
            }
            return true
        }
        finger.at = at
        if let j = Self.target(s, in: AppController.shared.siblings(s, page: false), frames: frames, at: at) { put(s, j) }
        return false
    }

    func finish(_ s: String) {
        guard held == s else { return }
        edge?.invalidate()
        edge = nil
        if changed { AppController.shared.saveFolders() }
        withAnimation(Motion.enter) { held = nil; moving = false }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { [weak self] in if self?.held == nil { self?.swallowTap = false } }
    }

    private func put(_ s: String, _ j: Int) {
        withAnimation(Motion.enter) { changed = AppController.shared.placeFolder(s, at: j, page: false) || changed }
    }

    /// الإصبع عند طرف القائمة: تنتقل المادة خطوة وتتبعها القائمة.
    private func scrollAtEdge() {
        guard moving, let s = held, span > 120 else { return }
        let list = AppController.shared.siblings(s, page: false)
        let step = finger.at.y > span - 30 ? 1 : finger.at.y < 30 ? -1 : 0
        guard step != 0, let i = list.firstIndex(of: s), list.indices.contains(i + step) else { return }
        put(s, i + step)
        scrollTo?(s)
    }

    /// المكان الجديد للمادة حين يكون الإصبع عند at، أو nil إن بقيت مكانها.
    /// لا تنتقل حتى يتجاوز الإصبع منتصف المادة الأخرى، فلا تتبادلان المكان ذهابًا وإيابًا.
    nonisolated static func target(_ s: String, in list: [String], frames: [String: CGRect], at: CGPoint) -> Int? {
        guard let i = list.firstIndex(of: s) else { return nil }
        for (j, f) in list.enumerated() where f != s {
            guard let r = frames[f], at.y >= r.minY && at.y < r.maxY else { continue }
            return (j > i ? at.y > r.midY : at.y < r.midY) ? j : nil
        }
        return nil
    }
}

extension AppController {
    /// المادة مع كل المواد، أو المجلد مع المجلدات التي بجانبه، بترتيب القائمة الجانبية أو الصفحة.
    func siblings(_ path: String, page: Bool) -> [String] {
        let up = parentOf(path), l = up.isEmpty ? folders : childrenOf(up)
        return page ? pageSorted(l) : l
    }

    /// بترتيب الصفحة. ما لم يُرتَّب بعد (الجديد) في الآخر بترتيبه.
    func pageSorted(_ l: [String]) -> [String] {
        let at = Dictionary(pageOrder.enumerated().map { ($1, $0) }, uniquingKeysWith: { a, _ in a })
        return l.filter { at[$0] != nil }.sorted { at[$0]! < at[$1]! } + l.filter { at[$0] == nil }
    }

    /// ينقل المادة أو المجلد إلى المكان j بين إخوته في أحد الترتيبين (دون حفظ). true = تغيّر الترتيب.
    @discardableResult
    func placeFolder(_ path: String, at j: Int, page: Bool) -> Bool {
        var l = siblings(path, page: page)
        guard let i = l.firstIndex(of: path), i != j, l.indices.contains(j) else { return false }
        // ترتيب الصفحة يُثبَّت قبل أول تغيير، فلا تتبع الصفحة القائمة الجانبية
        if !page { setPageOrder(siblings(path, page: true)) }
        l.remove(at: i)
        l.insert(path, at: j)
        if page {
            setPageOrder(l)
        } else if parentOf(path).isEmpty {
            folders = l
        } else {
            // الإخوة يتبادلون أماكنهم، وبقية المجلدات في مكانها
            let set = Set(l)
            var next = l.makeIterator()
            sections = sections.map { set.contains($0) ? next.next()! : $0 }
        }
        return true
    }

    private func setPageOrder(_ l: [String]) {
        let set = Set(l), new = pageOrder.filter { !set.contains($0) } + l
        if new != pageOrder { pageOrder = new }
    }
}

/// يجعل المادة أو المجلد قابلًا للسحب. onHold: فور الضغط المطوّل، والإصبع على الشاشة. onDrag: ثم بدأ السحب.
struct SubjectReorder: ViewModifier {
    @EnvironmentObject private var drag: SubjectDrag
    let subject: String
    let onHold: () -> Void
    let onDrag: () -> Void
    @GestureState private var down = false

    func body(content: Content) -> some View {
        content
            .opacity(drag.isMoving(subject) ? 0.25 : 1)
            .scaleEffect(drag.held == subject && !drag.moving ? 1.04 : 1)
            .animation(Motion.enter, value: drag.held)
            .onGeometryChange(for: CGRect.self) { $0.frame(in: .named(SubjectDrag.space)) } action: { drag.frames[subject] = $0 }
            .accessibilityIdentifier("order-side-\(subject)")
            .onDisappear { drag.frames[subject] = nil }
            .simultaneousGesture(
                LongPressGesture(minimumDuration: 0.4)
                    .sequenced(before: DragGesture(minimumDistance: 0, coordinateSpace: .named(SubjectDrag.space)))
                    .updating($down) { v, on, _ in if case .second(true, _) = v { on = true } }
                    .onChanged { v in
                        guard case .second(true, let d) = v else { return }
                        if drag.hold(subject) { onHold() }
                        if let d, drag.move(subject, to: d.location, by: d.translation) { onDrag() }
                    }
            )
            // رُفع الإصبع أو قُطعت الحركة
            .onChange(of: down) { _, on in if !on { drag.finish(subject) } }
    }
}

/// المادة المسحوبة تحت الإصبع.
struct DraggedSubject<V: View>: View {
    @EnvironmentObject private var drag: SubjectDrag
    @ViewBuilder let view: (String) -> V

    var body: some View {
        ZStack {
            if drag.moving, let s = drag.held {
                Follow(finger: drag.finger, view: view(s))
            }
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }

    private struct Follow: View {
        @ObservedObject var finger: SubjectDrag.Finger
        let view: V
        var body: some View {
            GeometryReader { _ in
                view.shadow(color: .black.opacity(0.28), radius: 10, y: 5).position(finger.at)
            }
        }
    }
}
