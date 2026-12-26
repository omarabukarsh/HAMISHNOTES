import SwiftUI

/// ترتيب الملصقات بحسب آخر استخدام، وما حذفه المستخدم من القوائم. مشترك بين الأغلفة والصفحات، ويبقى بعد الإغلاق.
/// الحذف إخفاء من القوائم فقط: الملصق الموضوع على غلاف أو صفحة يبقى كما هو، وملف «ملصقاتي» لا يُمحى لأن الصفحات تقرأ منه.
final class StickerPrefs: ObservableObject {
    static let shared = StickerPrefs(.standard)
    static let limit = 200

    private let store: UserDefaults
    /// الأحدث أولًا. لا يُنشر تغيّره: الترتيب يتبدل عند فتح النافذة التالية، فلا تتحرك الملصقات تحت الإصبع.
    private(set) var recent: [String]
    @Published private(set) var hidden: Set<String>

    init(_ store: UserDefaults) {
        self.store = store
        recent = store.stringArray(forKey: "sticker_recent") ?? []
        hidden = Set(store.stringArray(forKey: "sticker_hidden") ?? [])
    }

    func use(_ key: String) {
        guard !key.isEmpty, !key.hasPrefix(CoverFiles.stickerImg) else { return }
        recent.removeAll { $0 == key }
        recent.insert(key, at: 0)
        if recent.count > Self.limit { recent.removeLast(recent.count - Self.limit) }
        store.set(recent, forKey: "sticker_recent")
    }

    func hide(_ key: String) { setHidden(hidden.union([key])) }
    func show(_ key: String) { setHidden(hidden.subtracting([key])) }
    func restoreAll() { setHidden([]) }

    private func setHidden(_ h: Set<String>) {
        withAnimation(Motion.enter) { hidden = h }
        store.set(h.sorted(), forKey: "sticker_hidden")
    }

    /// يحذف من القوائم مع لوحة «تراجع».
    func deleteWithUndo(_ key: String) {
        hide(key)
        UndoBar.shared.show(L("حُذف الملصق", "Sticker deleted"),
                            L("يبقى على الأغلفة والصفحات التي وُضع عليها", "It stays on the covers and pages where you placed it"),
                            onUndo: { [weak self] in self?.show(key) })
    }

    /// المجموعات كما تظهر: بلا المحذوف، والمستخدم أخيرًا أولًا، والمجموعة الفارغة لا تظهر. order: الترتيب لحظة فتح النافذة.
    func visible(_ groups: [StickerArt.Group], order: [String]) -> [StickerArt.Group] {
        let rank = Dictionary(order.enumerated().map { ($0.element, $0.offset) }, uniquingKeysWith: min)
        return groups.compactMap { g in
            let left = g.keys.filter { !hidden.contains($0) }
            if left.isEmpty { return nil }
            let used = left.filter { rank[$0] != nil }.sorted { rank[$0]! < rank[$1]! }
            return StickerArt.Group(id: g.id, title: g.title, keys: used + left.filter { rank[$0] == nil })
        }
    }
}

/// «استعادة الملصقات المحذوفة»: يظهر فقط إن حُذف شيء.
struct RestoreStickersButton: View {
    @ObservedObject var prefs = StickerPrefs.shared
    var body: some View {
        if !prefs.hidden.isEmpty {
            Button { prefs.restoreAll() } label: {
                HStack(spacing: 6) {
                    PhIcon("ph_undo", Palette.goldDeep, 14)
                    Text(L("استعادة الملصقات المحذوفة", "Restore deleted stickers")).font(Fonts.sans(12, .bold)).foregroundColor(Palette.goldDeep)
                }
                .padding(.vertical, 8).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("sticker-restore")
        }
    }
}
