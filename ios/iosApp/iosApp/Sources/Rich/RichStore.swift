import Foundation

/// بصمة ثابتة بين تشغيل وآخر (Hasher يتغيّر في كل مرة).
struct StableHash {
    private(set) var value: UInt64 = 0xcbf2_9ce4_8422_2325
    mutating func add(_ v: UInt64) { value = (value ^ v) &* 0x100_0000_01b3; value ^= value >> 32 }
    mutating func add(_ v: Int) { add(UInt64(bitPattern: Int64(v))) }
    mutating func add(_ v: CGFloat) { add(Double(v).bitPattern) }
    mutating func add(_ s: String) { for b in s.utf8 { add(UInt64(b)) }; add(s.utf8.count) }
}

/// القراءة المحسّنة المحفوظة لمستند. اسم كل ملف بصمة محتوى الصفحة (كلماتها وكتابتها)، فلا يتأثر
/// بترتيب الصفحات أو إدراجها، وتغيّر الصفحة يعطي بصمة جديدة فتُقرأ هي وحدها من جديد.
final class RichStore {
    private let dir: URL
    private var keys: Set<UInt64>
    /// آخر الصفحات المستعملة، الأحدث في النهاية.
    private var recent: [(key: UInt64, page: RichPage)] = []

    init(_ dir: URL) {
        self.dir = dir
        let names = (try? FileManager.default.contentsOfDirectory(atPath: dir.path)) ?? []
        keys = Set(names.filter { $0.hasSuffix(".json") }.compactMap { UInt64($0.dropLast(5), radix: 16) })
    }

    private func file(_ k: UInt64) -> URL { dir.appendingPathComponent(String(k, radix: 16) + ".json") }

    func has(_ k: UInt64) -> Bool { keys.contains(k) }

    func get(_ k: UInt64) -> RichPage? {
        guard keys.contains(k) else { return nil }
        if let i = recent.firstIndex(where: { $0.key == k }) {
            let hit = recent.remove(at: i)
            recent.append(hit)
            return hit.page
        }
        guard let d = try? Data(contentsOf: file(k)), let p = try? JSONDecoder().decode(RichPage.self, from: d) else {
            keys.remove(k)
            return nil
        }
        remember(k, p)
        return p
    }

    private func remember(_ k: UInt64, _ p: RichPage) {
        recent.removeAll { $0.key == k }
        recent.append((k, p))
        if recent.count > 12 { recent.removeFirst() }
    }

    func put(_ k: UInt64, _ p: RichPage) {
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        guard let d = try? JSONEncoder().encode(p), (try? d.write(to: file(k), options: .atomic)) != nil else { return }
        remember(k, p)
        keys.insert(k)
    }

    /// يحذف قراءات صفحات تغيّرت أو حُذفت.
    func keepOnly(_ used: Set<UInt64>) {
        for k in keys.subtracting(used) {
            keys.remove(k)
            recent.removeAll { $0.key == k }
            try? FileManager.default.removeItem(at: file(k))
        }
    }
}
