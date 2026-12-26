import COrt
import Foundation

struct OrtError: Error { let text: String }

/// يشغّل النماذج المرفقة بالتطبيق (Resources/rich) على المعالج، دون إنترنت. يُفتح كل نموذج عند أول حاجة إليه.
final class OrtRunner: RichRunner {
    private let dir: URL
    private var open: [String: UnsafeMutableRawPointer] = [:]

    init(_ dir: URL) { self.dir = dir }
    deinit { for s in open.values { ort_close(s) } }

    func text(_ f: String) throws -> String { try String(contentsOf: dir.appendingPathComponent(f), encoding: .utf8) }

    private func session(_ name: String, _ err: inout [CChar]) throws -> UnsafeMutableRawPointer {
        if let s = open[name] { return s }
        let threads = min(4, max(1, ProcessInfo.processInfo.activeProcessorCount / 2))
        guard let s = ort_open(dir.appendingPathComponent(name + ".onnx").path, Int32(threads), &err, err.count) else {
            throw OrtError(text: name + ": " + String(cString: err))
        }
        open[name] = s
        return s
    }

    func run(_ model: String, _ floats: [String: Tensor], ids: (name: String, values: [Int64])?) throws -> [Tensor] {
        var err = [CChar](repeating: 0, count: 400)
        let s = try session(model, &err)
        var ins: [OrtIn] = []
        var frees: [() -> Void] = []
        defer { frees.forEach { $0() } }
        func add(_ name: String, _ shape: [Int], _ set: (inout OrtIn) -> Void) {
            var i = OrtIn()
            let n = strdup(name)
            i.name = UnsafePointer(n)
            frees.append { free(n) }
            i.rank = Int32(shape.count)
            withUnsafeMutableBytes(of: &i.shape) { p in
                let q = p.bindMemory(to: Int64.self)
                for (k, v) in shape.enumerated() { q[k] = Int64(v) }
            }
            set(&i)
            ins.append(i)
        }
        for (k, t) in floats {
            let b = UnsafeMutablePointer<Float>.allocate(capacity: max(1, t.data.count))
            b.initialize(from: t.data, count: t.data.count)
            frees.append { b.deallocate() }
            add(k, t.shape) { $0.f = UnsafePointer(b) }
        }
        if let d = ids {
            let b = UnsafeMutablePointer<Int64>.allocate(capacity: max(1, d.values.count))
            b.initialize(from: d.values, count: d.values.count)
            frees.append { b.deallocate() }
            add(d.name, [1, d.values.count]) { $0.i = UnsafePointer(b) }
        }
        var out = [OrtOut](repeating: OrtOut(), count: 8)
        let n = Int(ort_run(s, ins, Int32(ins.count), &out, 8, &err, err.count))
        if n < 0 { throw OrtError(text: model + ": " + String(cString: err)) }
        return (0..<n).map { k in
            let rank = Int(out[k].rank)
            let shape: [Int] = withUnsafeBytes(of: &out[k].shape) { p in
                let q = p.bindMemory(to: Int64.self)
                return (0..<rank).map { Int(q[$0]) }
            }
            let d = Array(UnsafeBufferPointer(start: out[k].f, count: out[k].n))
            ort_free(out[k].f)
            return Tensor(data: d, shape: shape)
        }
    }
}
