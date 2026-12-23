import PDFKit
import UIKit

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
            guard let dir = Bundle.main.resourceURL?.appendingPathComponent("rich", isDirectory: true) else { return nil }
            let a = try analyzer ?? RichAnalyzer(RichNets(OrtRunner(dir)))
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
            NSLog("rich read failed: \(error)")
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
