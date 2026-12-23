import OnnxRuntimeBindings
import PDFKit
import UIKit

/// يشغّل النماذج المرفقة بالتطبيق (Resources/rich) على المعالج، دون إنترنت. يُفتح كل نموذج عند أول حاجة إليه.
final class OrtRunner: RichRunner {
    private let env: ORTEnv
    private var open: [String: (session: ORTSession, outputs: [String])] = [:]

    init() throws { env = try ORTEnv(loggingLevel: .error) }

    private func file(_ name: String, _ ext: String) throws -> URL {
        guard let u = Bundle.main.url(forResource: name, withExtension: ext, subdirectory: "rich") else { throw CocoaError(.fileNoSuchFile) }
        return u
    }

    func text(_ f: String) throws -> String {
        try String(contentsOf: file((f as NSString).deletingPathExtension, (f as NSString).pathExtension), encoding: .utf8)
    }

    private func session(_ name: String) throws -> (session: ORTSession, outputs: [String]) {
        if let s = open[name] { return s }
        let o = try ORTSessionOptions()
        try o.setIntraOpNumThreads(Int32(min(4, max(1, ProcessInfo.processInfo.activeProcessorCount / 2))))
        // دون هذا تبقى الخيوط تدور في الانتظار وتستهلك البطارية
        try o.addConfigEntry(withKey: "session.intra_op.allow_spinning", value: "0")
        let s = try ORTSession(env: env, modelPath: file(name, "onnx").path, sessionOptions: o)
        let r = (session: s, outputs: try s.outputNames())
        open[name] = r
        return r
    }

    private func value<T>(_ a: [T], _ type: ORTTensorElementDataType, _ shape: [Int]) throws -> ORTValue {
        let d = a.withUnsafeBytes { NSMutableData(bytes: $0.baseAddress, length: $0.count) }
        return try ORTValue(tensorData: d, elementType: type, shape: shape.map { NSNumber(value: $0) })
    }

    func run(_ model: String, _ floats: [String: Tensor], ids: (name: String, values: [Int64])?) throws -> [Tensor] {
        let s = try session(model)
        var x: [String: ORTValue] = [:]
        for (k, t) in floats { x[k] = try value(t.data, .float, t.shape) }
        if let i = ids { x[i.name] = try value(i.values, .int64, [1, i.values.count]) }
        let out = try s.session.run(withInputs: x, outputNames: Set(s.outputs), runOptions: nil)
        return try s.outputs.map { name in
            guard let v = out[name] else { throw CocoaError(.coderInvalidValue) }
            let info = try v.tensorTypeAndShapeInfo()
            let d = try v.tensorData() as Data
            let n = d.count / 4
            let data = [Float](unsafeUninitializedCapacity: n) { p, count in
                d.withUnsafeBytes { raw in
                    if info.elementType == .int32 {
                        for k in 0..<n { p[k] = Float(raw.loadUnaligned(fromByteOffset: k * 4, as: Int32.self)) }
                    } else {
                        UnsafeMutableRawBufferPointer(p).copyMemory(from: UnsafeRawBufferPointer(rebasing: raw[0..<(n * 4)]))
                    }
                }
                count = n
            }
            return Tensor(data: data, shape: info.shape.map { $0.intValue })
        }
    }
}

/// القراءة المحسّنة على الجهاز: صفحة واحدة في كل مرة، وتُغلق النماذج بعد التوقف عن القراءة حتى لا تبقى في الذاكرة.
actor RichReader {
    static let shared = RichReader()
    static let width = 1800

    /// ما يُقرأ من صفحة. page = nil لصفحة فارغة (قالب): لا يُقرأ منها إلا كتابة المستخدم. ink: كتابته وحدها على أبيض.
    struct Job {
        var page: PDFPage?
        var size: CGSize
        var printed: [OcrWord]
        var typed: Bool
        var hand: [OcrWord]
        var ink: InkDrawing?
    }

    private var analyzer: RichAnalyzer?
    private var closing: Task<Void, Never>?

    /// nil عند الفشل.
    func read(_ job: Job) throws -> RichPage? {
        closing?.cancel()
        defer { closeLater() }
        do {
            let a = try analyzer ?? RichAnalyzer(RichNets(OrtRunner()))
            analyzer = a
            let ratio = min(5, max(0.2, job.size.height / max(1, job.size.width)))
            let h = max(1, Int(CGFloat(RichReader.width) * ratio))
            let k = CGFloat(RichReader.width) / max(1, job.size.width)
            guard let img = RichReader.draw(h, k, { c in job.page?.draw(with: .cropBox, to: c) }) else { return nil }
            var pen: Pix?
            if let d = job.ink {
                pen = RichReader.draw(h, k) { c in
                    c.translateBy(x: 0, y: job.size.height)
                    c.scaleBy(x: 1, y: -1)
                    UIGraphicsPushContext(c)
                    Exporter.drawOverlay(c, size: job.size, pid: "", data: DocData(), docId: "", ink: d)
                    UIGraphicsPopContext()
                }
            }
            return try a.read(img, job.printed, typed: job.typed || job.page == nil, extra: job.hand, inkOnly: pen)
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            return nil
        }
    }

    private func closeLater() {
        closing = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 30_000_000_000)
            if !Task.isCancelled { await self?.close() }
        }
    }

    private func close() { analyzer = nil }

    /// رسم بعرض القراءة على أبيض.
    private static func draw(_ h: Int, _ k: CGFloat, _ f: (CGContext) -> Void) -> Pix? {
        autoreleasepool {
            guard let space = CGColorSpace(name: CGColorSpace.sRGB),
                  let c = CGContext(data: nil, width: width, height: h, bitsPerComponent: 8, bytesPerRow: width * 4, space: space,
                                    bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue) else { return nil }
            c.setFillColor(UIColor.white.cgColor)
            c.fill(CGRect(x: 0, y: 0, width: width, height: h))
            c.interpolationQuality = .high
            c.scaleBy(x: k, y: k)
            f(c)
            guard let d = c.data else { return nil }
            let p = d.assumingMemoryBound(to: UInt8.self)
            let out = Pix(width, h, 3)
            for i in 0..<(width * h) {
                out.p[i * 3] = p[i * 4 + 2]
                out.p[i * 3 + 1] = p[i * 4 + 1]
                out.p[i * 3 + 2] = p[i * 4]
            }
            return out
        }
    }

    /// بطارية منخفضة دون شحن، أو حرارة عالية، أو وضع توفير الطاقة: تنتظر القراءة في الخلفية.
    @MainActor static var deviceBusy: Bool {
        let d = UIDevice.current
        if !d.isBatteryMonitoringEnabled { d.isBatteryMonitoringEnabled = true }
        let low = d.batteryState == .unplugged && d.batteryLevel >= 0 && d.batteryLevel <= 0.15
        let i = ProcessInfo.processInfo
        return low || i.isLowPowerModeEnabled || i.thermalState == .serious || i.thermalState == .critical
    }
}
