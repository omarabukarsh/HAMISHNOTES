import SwiftUI
import UIKit
import Photos

// السحب من درج الملصقات والصور: السحب جانبًا يحمل العنصر إلى الصفحة، والسحب عموديًا يمرّر الدرج.
// (كان السحب يحتاج ضغطة مطوّلة، والسحب العادي يمرّر الدرج فقط.)

enum TrayPayload {
    case sticker(String)
    case photo(PHAsset)
}

/// العناصر الظاهرة في الدرج، ليعرف السحب ما تحت الإصبع. المكان يُقرأ من الشاشة لحظة السحب:
/// قائمة أماكن محفوظة كانت تنقص بعد تبديل التبويب، فيتحرك الدرج بدل حمل العنصر.
final class TrayDrag {
    static let shared = TrayDrag()
    weak var session: DocSession?
    fileprivate let marks = NSHashTable<Mark>.weakObjects()

    /// علامة خلف كل عنصر، بحجمه.
    final class Mark: UIView {
        var payload: TrayPayload?
    }

    func item(at p: CGPoint) -> (frame: CGRect, payload: TrayPayload)? {
        for m in marks.allObjects {
            guard m.window != nil, let pl = m.payload else { continue }
            let f = m.convert(m.bounds, to: nil)
            if f.contains(p) { return (f, pl) }
        }
        return nil
    }

    /// ما يتبع الإصبع عند سحب ملصق: رسمه وحده، بلا خلفية الخانة ولا ظل.
    static func stickerView(_ key: String, cell: CGRect) -> UIImageView? {
        let item = ImageItem(id: "", file: "sticker:" + key, page: "", x: 0, y: 0, w: 1, aspect: 1)
        guard let img = DocSession.image(docId: "", item: item) else { return nil }
        let v = UIImageView(image: img)
        v.contentMode = .scaleAspectFit
        let side = min(cell.width, cell.height) * 0.8
        v.frame = CGRect(x: cell.midX - side / 2, y: cell.midY - side / 2, width: side, height: side)
        return v
    }
}

extension View {
    /// عنصر في الدرج يمكن سحبه جانبًا إلى الصفحة.
    func trayDraggable(_ payload: TrayPayload) -> some View { background(TrayMark(payload: payload)) }
}

private struct TrayMark: UIViewRepresentable {
    let payload: TrayPayload

    func makeUIView(context: Context) -> TrayDrag.Mark {
        let v = TrayDrag.Mark()
        v.isUserInteractionEnabled = false
        v.payload = payload
        TrayDrag.shared.marks.add(v)
        return v
    }

    func updateUIView(_ v: TrayDrag.Mark, context: Context) { v.payload = payload }
}

/// يُوضع داخل محتوى ScrollView الدرج: يضيف إلى ScrollView سحبًا جانبيًا، والتمرير ينتظر حتى يتبيّن الاتجاه.
struct TrayDragInstaller: UIViewRepresentable {
    func makeUIView(context: Context) -> Probe { Probe() }
    func updateUIView(_ v: Probe, context: Context) { v.install() }

    final class Probe: UIView {
        override init(frame: CGRect) {
            super.init(frame: frame)
            isUserInteractionEnabled = false
        }
        required init?(coder: NSCoder) { fatalError() }

        override func didMoveToWindow() {
            super.didMoveToWindow()
            guard window != nil else { return }
            install()
            // تبديل التبويب ينشئ ScrollView جديدًا، وقد لا يكتمل وضعه في هذه اللحظة: يُعاد بعدها
            for d in [0, 0.1, 0.4] { DispatchQueue.main.asyncAfter(deadline: .now() + d) { [weak self] in self?.install() } }
        }

        override func layoutSubviews() {
            super.layoutSubviews()
            install()
        }

        func install() {
            var s = superview
            while let v = s, !(v is UIScrollView) { s = v.superview }
            #if DEBUG
            if window != nil, !(s is UIScrollView) { NSLog("TRAY-DRAG no scroll view yet") }
            #endif
            guard let sv = s as? UIScrollView,
                  !(sv.gestureRecognizers ?? []).contains(where: { $0 is TraySidewaysPan }) else { return }
            let pan = TraySidewaysPan()
            sv.addGestureRecognizer(pan)
            sv.panGestureRecognizer.require(toFail: pan)
        }
    }
}

/// يبدأ فقط إذا كانت الحركة أفقية أكثر منها عمودية وبدأت على عنصر؛ وإلا يفشل فورًا فيمرّر الدرج.
final class TraySidewaysPan: UIPanGestureRecognizer, UIGestureRecognizerDelegate {
    private var preview: UIView?
    private var payload: TrayPayload?
    private var origin: CGRect = .zero

    init() {
        super.init(target: nil, action: nil)
        addTarget(self, action: #selector(step))
        delegate = self
        maximumNumberOfTouches = 1
    }

    private var startPoint: CGPoint {
        let p = location(in: nil), t = translation(in: nil)
        return CGPoint(x: p.x - t.x, y: p.y - t.y)
    }

    func gestureRecognizerShouldBegin(_ g: UIGestureRecognizer) -> Bool {
        guard let v = view else { return false }
        let t = translation(in: v)
        #if DEBUG
        NSLog("TRAY-DRAG begin? dx %.1f dy %.1f start %@ item %d marks %d", t.x, t.y, NSCoder.string(for: startPoint),
              TrayDrag.shared.item(at: startPoint) != nil ? 1 : 0, TrayDrag.shared.marks.allObjects.count)
        #endif
        guard abs(t.x) > abs(t.y) * 1.2 else { return false }
        let start = startPoint
        guard v.convert(v.bounds, to: nil).contains(start) else { return false }
        return TrayDrag.shared.item(at: start) != nil
    }

    private var isSticker: Bool { if case .sticker? = payload { return true }; return false }

    @objc private func step() {
        guard let w = view?.window else { return cleanup() }
        let p = location(in: nil)
        switch state {
        case .began:
            guard let it = TrayDrag.shared.item(at: startPoint) else { return }
            payload = it.payload
            let snap: UIView
            if case .sticker(let k) = it.payload, let v = TrayDrag.stickerView(k, cell: it.frame) {
                snap = v
            } else {
                snap = w.resizableSnapshotView(from: it.frame, afterScreenUpdates: false, withCapInsets: .zero) ?? UIView(frame: it.frame)
                snap.frame = it.frame
                snap.layer.shadowColor = UIColor.black.cgColor
                snap.layer.shadowOpacity = 0.25
                snap.layer.shadowRadius = 8
                snap.layer.shadowOffset = CGSize(width: 0, height: 4)
            }
            origin = snap.frame
            snap.isUserInteractionEnabled = false
            w.addSubview(snap)
            preview = snap
            UISelectionFeedbackGenerator().selectionChanged()
            let solid = isSticker
            UIView.animate(withDuration: 0.15) {
                snap.center = p
                snap.transform = CGAffineTransform(scaleX: 1.15, y: 1.15)
                snap.alpha = solid ? 1 : 0.92
            }
        case .changed:
            preview?.center = p
            // تمييز الصفحة تحت الإصبع للصور فقط: مع الملصق لا يظهر إلا هو
            if !isSticker { _ = dropTarget(at: p, done: false) }
        case .ended:
            finish(at: p)
        default:
            _ = dropTarget(at: p, done: true)
            returnPreview()
        }
    }

    /// الصفحة والنقطة تحت الإصبع (بنقاط الصفحة)، أو لا شيء فوق الدرج نفسه أو خارج الصفحات.
    private func dropTarget(at p: CGPoint, done: Bool) -> (Int, CGPoint)? {
        guard let s = TrayDrag.shared.session else { return nil }
        if let v = view, v.convert(v.bounds, to: nil).contains(p) { _ = s.trayDropHook?(nil, done); return nil }
        return s.trayDropHook?(p, done)
    }

    private func finish(at p: CGPoint) {
        guard let s = TrayDrag.shared.session, let pl = payload, let hit = dropTarget(at: p, done: true) else { return returnPreview() }
        let (page, at) = hit
        switch pl {
        case .sticker(let k):
            s.insertSticker(k, page: page, at: at)
        case .photo(let a):
            PhotoGallery.shared.full(a) { img in
                guard let img else { return }
                DispatchQueue.main.async { s.insertImage(img, page: page, at: at) }
            }
        }
        let v = preview
        UIView.animate(withDuration: 0.12, animations: { v?.alpha = 0 }, completion: { _ in v?.removeFromSuperview() })
        preview = nil
        payload = nil
    }

    /// إفلات خارج الصفحة: يرجع العنصر إلى مكانه في الدرج.
    private func returnPreview() {
        let v = preview, o = origin
        UIView.animate(withDuration: 0.2, animations: {
            v?.transform = .identity
            v?.frame = o
            v?.alpha = 0
        }, completion: { _ in v?.removeFromSuperview() })
        preview = nil
        payload = nil
    }

    private func cleanup() {
        preview?.removeFromSuperview()
        preview = nil
        payload = nil
    }
}
