import UIKit
import PDFKit

/// قراءة نص الصفحات في الخلفية: صفحة واحدة ومستند واحد في كل مرة.
///  - البحث و«قراءة الكل»: كل صفحات المستند، تباعًا
///  - القريب: الصفحة المفتوحة وجارتاها، بعد أن تظهر ويهدأ المستخدم
///  - الباقي: ببطء، والتطبيق مفتوح دون لمس، أو أثناء الشحن
/// أي لمسة أو كتابة أو تمرير توقفها عند نهاية الصفحة الجارية، وما يطلبه المستخدم بنفسه يسبقها.
enum PageReader {
    enum Need { case search, near, rest }

    /// التطبيق ظاهر على الشاشة.
    static var visible = true { didSet { if visible { wake() } } }
    /// آخر لمسة أو كتابة أو تمرير، في أي مكان.
    static var touched = Date.distantPast
    static var scrolled = Date.distantPast
    /// قراءات ينتظرها المستخدم الآن.
    static var urgent = 0
    private static var job: Task<Void, Never>?

    static func noteTouch() { touched = Date() }
    static func noteScroll() { touched = Date(); scrolled = touched }

    /// مستند فُتح، أو صفحة جديدة، أو بحث: يبدأ إن كان متوقفًا. من الخيط الرئيسي.
    static func wake() {
        guard visible, job == nil else { return }
        job = Task(priority: .utility) { @MainActor in
            while visible, let (s, page, need) = next(AppController.shared) {
                guard mayRead(need, quiet: Date().timeIntervalSince(touched), charging: charging, busy: RichReader.deviceBusy) else {
                    try? await Task.sleep(nanoseconds: need == .rest ? 1_000_000_000 : 300_000_000)
                    continue
                }
                let from = Date()
                await s.readInBackground(page)
                let took = Date().timeIntervalSince(from)
                // راحة بين صفحة وأخرى: المعالج لا يعمل أكثر من نصف الوقت
                let rest: Double = need == .search ? 0.01 : need == .near ? 0.1 : min(4, max(0.4, took))
                try? await Task.sleep(nanoseconds: UInt64(rest * 1_000_000_000))
            }
            job = nil
        }
    }

    /// الصفحة التالية ولماذا تُقرأ، أو nil إن قُرئ كل شيء.
    @MainActor static func next(_ c: AppController) -> (DocSession, Int, Need)? {
        let shown = [c.activeId, c.splitId].compactMap { id in c.tabs.first { $0.id == id } }
        for s in shown where s.wantsAll { if let p = s.nextUnread() { return (s, p, .search) } }
        // القراءة التلقائية من المزايا المدفوعة؛ البحث يقرأ ما يحتاجه دائمًا
        guard Premium.shared.active else { return nil }
        for s in shown { if let p = s.nearUnread() { return (s, p, .near) } }
        for s in shown + c.tabs.filter({ t in !shown.contains { $0 === t } }) { if let p = s.nextUnread() { return (s, p, .rest) } }
        return nil
    }

    /// يحق للقراءة أن تبدأ الآن. quiet: ثوانٍ منذ آخر لمسة أو تمرير.
    @MainActor static func mayRead(_ need: Need, quiet: Double, charging: Bool, busy: Bool) -> Bool {
        guard urgent == 0, !PageOverlayView.scrollBusy else { return false }
        switch need {
        case .search: return quiet > 0.6
        case .near: return quiet > 1.2
        case .rest: return (quiet > 15 || quiet > 3 && charging) && !busy
        }
    }

    @MainActor private static var charging: Bool {
        let s = UIDevice.current.batteryState
        return s == .charging || s == .full
    }
}
