import SwiftUI

/// ترتيب المواد والمجلدات بالسحب: ضغط مطوّل ثم سحب إلى المكان الجديد بين إخوتها.
/// للقائمة الجانبية ترتيب، ولصفحة المكتبة ترتيب آخر مستقل عنه. تتحرك البقية أثناء السحب، ويُحفظ عند رفع الإصبع.
@MainActor final class SubjectDrag: ObservableObject {
    /// موضع الإصبع: وحده في كائن مستقل كي لا تُرسم المكتبة كلها مع كل حركة.
    final class Finger: ObservableObject { @Published var at: CGPoint = .zero }

    /// القائمة الجانبية، وصف المواد في الصفحة، ومواد «الأحدث» الثلاث، والمجلدات داخل المادة المفتوحة.
    enum Place: String {
        case side, tiles, recent, inside
        var onPage: Bool { self != .side }
    }

    /// المادة المضغوطة (بدأ الضغط المطوّل)، وأين.
    @Published private(set) var held: String?
    @Published private(set) var place: Place = .side
    /// بدأ السحب فعلًا (لا مجرد ضغط مطوّل).
    @Published private(set) var moving = false
    let finger = Finger()
    /// أماكن المواد الظاهرة في كل مكان.
    var frames: [Place: [String: CGRect]] = [:]
    /// طول القائمة الظاهر (ارتفاع الجانبية، وعرض صف المجلدات): السحب عند طرفيها يمرّرها.
    var span: [Place: CGFloat] = [:]
    var scrollTo: [Place: (String) -> Void] = [:]
    /// رفع الإصبع بعد الضغط المطوّل لا يفتح المادة أيضًا.
    private(set) var swallowTap = false
    private var changed = false
    private var edge: Timer?

    func isMoving(_ s: String, _ p: Place) -> Bool { moving && held == s && place == p }

    func hold(_ s: String, _ p: Place) {
        guard held == nil else { return }
        held = s
        place = p
        changed = false
        swallowTap = true
        UIImpactFeedbackGenerator(style: .medium).impactOccurred()
    }

    func move(_ s: String, to at: CGPoint, by d: CGSize) {
        guard held == s else { return }
        if !moving {
            guard hypot(d.width, d.height) > 8 else { return }
            finger.at = at
            withAnimation(Motion.enter) { moving = true }
            if place == .side || place == .inside {
                edge = Timer.scheduledTimer(withTimeInterval: 0.3, repeats: true) { [weak self] _ in
                    MainActor.assumeIsolated { self?.scrollAtEdge() }
                }
            }
            return
        }
        finger.at = at
        let list = AppController.shared.siblings(s, page: place.onPage)
        if let j = Self.target(s, in: list, frames: frames[place] ?? [:], at: at, rows: place == .side) { put(s, j) }
    }

    /// يعيد true إن كان ضغطًا مطوّلًا بلا سحب (تُفتح القائمة).
    @discardableResult
    func finish(_ s: String) -> Bool {
        guard held == s else { return false }
        let still = !moving
        edge?.invalidate()
        edge = nil
        if changed { AppController.shared.saveFolders() }
        withAnimation(Motion.enter) { held = nil; moving = false }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { [weak self] in if self?.held == nil { self?.swallowTap = false } }
        return still
    }

    private func put(_ s: String, _ j: Int) {
        withAnimation(Motion.enter) { changed = AppController.shared.placeFolder(s, at: j, page: place.onPage) || changed }
    }

    /// الإصبع عند طرف القائمة: تنتقل المادة خطوة وتتبعها القائمة.
    private func scrollAtEdge() {
        guard moving, let s = held, let size = span[place], size > 120 else { return }
        let list = AppController.shared.siblings(s, page: place.onPage)
        let p = place == .side ? finger.at.y : finger.at.x
        let step = p > size - 30 ? 1 : p < 30 ? -1 : 0
        guard step != 0, let i = list.firstIndex(of: s), list.indices.contains(i + step) else { return }
        put(s, i + step)
        scrollTo[place]?(s)
    }

    /// المكان الجديد للمادة حين يكون الإصبع عند at، أو nil إن بقيت مكانها.
    /// لا تنتقل حتى يتجاوز الإصبع منتصف المادة الأخرى، فلا تتبادلان المكان ذهابًا وإيابًا.
    nonisolated static func target(_ s: String, in list: [String], frames: [String: CGRect], at: CGPoint, rows: Bool) -> Int? {
        guard let i = list.firstIndex(of: s) else { return nil }
        for (j, f) in list.enumerated() where f != s {
            guard let r = frames[f], rows ? at.y >= r.minY && at.y < r.maxY : r.contains(at) else { continue }
            let past: Bool
            if rows {
                past = j > i ? at.y > r.midY : at.y < r.midY
            } else if let own = frames[s], abs(own.midY - r.midY) > r.height / 2 {
                past = true
            } else {
                past = j > i ? at.x > r.midX : at.x < r.midX
            }
            return past ? j : nil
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

/// يجعل المادة أو المجلد قابلًا للسحب. onHold: ضغط مطوّل دون سحب.
struct SubjectReorder: ViewModifier {
    @EnvironmentObject private var drag: SubjectDrag
    let subject: String
    let place: SubjectDrag.Place
    var onHold: (() -> Void)? = nil
    @GestureState private var down = false

    func body(content: Content) -> some View {
        content
            .opacity(drag.isMoving(subject, place) ? 0.25 : 1)
            .scaleEffect(drag.held == subject && drag.place == place && !drag.moving ? 1.04 : 1)
            .animation(Motion.enter, value: drag.held)
            .onGeometryChange(for: CGRect.self) { $0.frame(in: .named(place)) } action: { drag.frames[place, default: [:]][subject] = $0 }
            .accessibilityIdentifier("order-\(place.rawValue)-\(subject)")
            .onDisappear { drag.frames[place]?[subject] = nil }
            .simultaneousGesture(
                LongPressGesture(minimumDuration: 0.4)
                    .sequenced(before: DragGesture(minimumDistance: 0, coordinateSpace: .named(place)))
                    .updating($down) { v, on, _ in if case .second(true, _) = v { on = true } }
                    .onChanged { v in
                        guard case .second(true, let d) = v else { return }
                        drag.hold(subject, place)
                        if let d { drag.move(subject, to: d.location, by: d.translation) }
                    }
            )
            // رُفع الإصبع أو قُطعت الحركة
            .onChange(of: down) { _, on in if !on, drag.finish(subject) { onHold?() } }
    }
}

/// المادة المسحوبة تحت الإصبع.
struct DraggedSubject<V: View>: View {
    @EnvironmentObject private var drag: SubjectDrag
    let place: SubjectDrag.Place
    @ViewBuilder let view: (String) -> V

    var body: some View {
        ZStack {
            if drag.moving, drag.place == place, let s = drag.held {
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
