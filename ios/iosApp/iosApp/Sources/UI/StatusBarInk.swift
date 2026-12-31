import SwiftUI
import ObjectiveC

/// لون الساعة والبطارية: أبيض فوق الشريط الأزرق، وإلا فحسب المظهر.
/// SwiftUI لا يعطي هذا الخيار إلا بتغيير مظهر الشاشة كلها، فيُعدَّل جواب المتحكم الذي يعرض الشاشة.
struct StatusBarInk: UIViewRepresentable {
    /// nil = كلون ما تحت النافذة (النوافذ الشفافة يظهر الشريط الأزرق خلفها).
    var light: Bool?

    func makeUIView(context: Context) -> Probe {
        let v = Probe()
        v.isUserInteractionEnabled = false
        v.light = light
        return v
    }

    func updateUIView(_ v: Probe, context: Context) {
        v.light = light
        v.apply()
    }

    final class Probe: UIView {
        var light: Bool?

        override func didMoveToWindow() {
            super.didMoveToWindow()
            apply()
        }

        func apply() {
            guard window != nil else { return }
            var r: UIResponder? = next
            while r != nil, !(r is UIViewController) { r = r?.next }
            guard var c = r as? UIViewController else { return }
            while let p = c.parent { c = p }
            let on = light ?? (c.presentingViewController?.preferredStatusBarStyle == .lightContent)
            StatusBarInk.set(c, on ? .lightContent : .default)
        }
    }

    private static var key: UInt8 = 0

    static func set(_ c: UIViewController, _ style: UIStatusBarStyle) {
        guard let cls = object_getClass(c) else { return }
        let name = String(cString: class_getName(cls)), mine = "HamishBar_"
        if !name.hasPrefix(mine) {
            let sub: AnyClass
            if let old = objc_lookUpClass(mine + name) {
                sub = old
            } else {
                guard let new = objc_allocateClassPair(cls, mine + name, 0) else { return }
                let style: @convention(block) (UIViewController) -> Int = { vc in
                    (objc_getAssociatedObject(vc, &StatusBarInk.key) as? Int) ?? UIStatusBarStyle.default.rawValue
                }
                let child: @convention(block) (UIViewController) -> UIViewController? = { _ in nil }
                class_addMethod(new, #selector(getter: UIViewController.preferredStatusBarStyle), imp_implementationWithBlock(style), "q@:")
                class_addMethod(new, #selector(getter: UIViewController.childForStatusBarStyle), imp_implementationWithBlock(child), "@@:")
                objc_registerClassPair(new)
                sub = new
            }
            object_setClass(c, sub)
        } else if objc_getAssociatedObject(c, &key) as? Int == style.rawValue {
            return
        }
        objc_setAssociatedObject(c, &key, style.rawValue, .OBJC_ASSOCIATION_RETAIN_NONATOMIC)
        c.setNeedsStatusBarAppearanceUpdate()
    }
}
