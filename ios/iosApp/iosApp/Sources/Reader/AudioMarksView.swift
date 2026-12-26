import UIKit
import PDFKit
import Combine

/// علامة جاهزة للرسم: مكانها وألوانها (بعد عكسها للقراءة الليلية إن لزم) وطول خطها بوحدات العلامة.
struct AudioMarkArt: Equatable {
    let para: AudioPara
    let center: CGPoint
    let u: CGFloat
    let len: CGFloat
    let bg: UInt32
    let col: UInt32
    let soft: UInt32
    let shade: UInt32

    /// paper: لون الورقة تحت العلامة. night: طبقة القراءة الليلية تعكس ما تحتها، فتُحسب الألوان على ما يُرى ثم تُعكس.
    init(para: AudioPara, center: CGPoint, u: CGFloat, len: CGFloat, paper: UInt32, night: Bool) {
        self.para = para
        self.center = center
        self.u = u
        self.len = len > 8 ? len : 0
        let seen = night ? AudioMarks.inverted(paper) : paper
        let c = AudioMarks.adapt(AudioMarks.base, on: seen)
        let s = AudioMarks.softer(c, on: seen), h = AudioMarks.mix(seen, c, 0.27)
        bg = paper
        col = night ? AudioMarks.inverted(c) : c
        soft = night ? AudioMarks.inverted(s) : s
        shade = night ? AudioMarks.inverted(h) : h
    }
}

/// علامات التسجيل في صفحة واحدة: تحت الكتابة فلا تغطي حرفًا، ولا تُحفظ مع الخطوط ولا تدخل في التصدير.
/// تُحسب خارج الخيط الرئيسي بعد أن تهدأ الكتابة، فلا تؤخر الرسم ولا التمرير.
final class AudioMarksView: UIView {
    private weak var session: DocSession?
    private weak var page: PDFPage?
    private let pageId: String
    private let pageSize: CGSize
    private var marks: [String: MarkLayer] = [:]
    private(set) var art: [AudioMarkArt] = []
    /// عرض الصفحة الذي حُسبت به المواضع.
    private var artW: CGFloat = 0
    private var pageW: CGFloat = 0
    private var work: DispatchWorkItem?
    private var gen = 0
    private var bag: Set<AnyCancellable> = []
    private var paper: PaperSample?

    init(pageId: String, session: DocSession, page: PDFPage, size: CGSize) {
        self.pageId = pageId
        self.session = session
        self.page = page
        pageSize = size
        super.init(frame: .zero)
        isUserInteractionEnabled = false
        backgroundColor = .clear
        // المواضع من الزاوية العليا اليسرى: التكبير حولها لا حول الوسط
        layer.anchorPoint = .zero
        let a = AudioNotes.shared
        a.$position.map { _ in () }.merge(with: a.$isPaused.map { _ in () }, a.$playing.map { _ in () })
            .receive(on: DispatchQueue.main)
            .sink { [weak self] _ in self?.sync() }.store(in: &bag)
    }

    required init?(coder: NSCoder) { fatalError() }

    /// العرض الجديد للصفحة: المرسوم يتبعه فورًا، ثم تُعاد المواضع بعد أن يهدأ التكبير.
    func setPageWidth(_ w: CGFloat) {
        guard w > 0, abs(w - pageW) > 0.5 else { return }
        pageW = w
        fit()
        schedule()
    }

    private func fit() {
        let s = artW > 0 ? pageW / artW : 1
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        layer.sublayerTransform = CATransform3DMakeScale(s, s, 1)
        CATransaction.commit()
    }

    /// يعيد حساب العلامات بعد لحظة هدوء. مستند بلا تسجيل (الغالب): لا حساب ولا رسم.
    func schedule() {
        guard let s = session, !(s.data.recordings.isEmpty && marks.isEmpty) else { return }
        work?.cancel()
        let w = DispatchWorkItem { [weak self] in self?.compute() }
        work = w
        DispatchQueue.main.asyncAfter(deadline: .now() + (art.isEmpty ? 0.15 : 0.35), execute: w)
    }

    private func compute() {
        guard let s = session, pageW > 0 else { return }
        gen += 1
        let g = gen, w = pageW, size = pageSize, page = page, lang = AppController.shared.hwLang, night = AppController.shared.nightPages
        let strokes = s.drawing(for: pageId).strokes
        let recs = s.data.recordings.map { AudioMarks.Span(id: $0.id, start: $0.start, ms: $0.durationMs) }
        let known = paper
        DispatchQueue.global(qos: .userInitiated).async { [weak self] in
            let W = max(1, size.width)
            let items = strokes.enumerated().filter { $0.element.t > 0 && HandwritingWords.eligible($0.element) }.map { i, st in
                AudioMarks.Item(ink: HwInk(id: i, pts: st.pts.map { CGPoint(x: CGFloat($0.x) / W, y: CGFloat($0.y) / W) }), t: st.t)
            }
            let u = AudioMarks.unit(w)
            let list = AudioMarks.paragraphs(items, recs, lang: lang, room: AudioMarks.room * u / w)
            let h = w * size.height / W
            let at = AudioMarks.centers(list, w: w, h: h, u: u)
            let sample = known ?? (list.isEmpty ? nil : page.flatMap { PaperSample($0) })
            let r = AudioMarks.R * u
            let art = list.enumerated().map { i, p -> AudioMarkArt in
                let c = at[i]
                let under = sample?.color(CGRect(x: (c.x - r) / w, y: (c.y - r) / w, width: 2 * r / w, height: 2 * r / w)) ?? 0xFFFF_FFFF
                return AudioMarkArt(para: p, center: c, u: u, len: (min(p.box.maxY * w, h) - c.y) / u - AudioMarks.lineTop, paper: under, night: night)
            }
            DispatchQueue.main.async {
                guard let self, g == self.gen else { return }
                self.paper = sample
                self.show(art, width: w)
            }
        }
    }

    private func show(_ next: [AudioMarkArt], width: CGFloat) {
        guard let s = session else { return }
        artW = width
        fit()
        let starts = next.compactMap { m -> (String, Int64)? in
            s.data.recordings.first { $0.id == m.para.rec }.map { (m.para.rec, AudioMarks.fromMs(m.para, recStart: $0.start)) }
        }
        s.audioStarts[pageId] = starts.isEmpty ? nil : starts
        if next != art {
            art = next
            let ids = Set(next.map { $0.para.id })
            for (id, l) in marks where !ids.contains(id) {
                marks[id] = nil
                l.leave()
            }
            for m in next {
                if let l = marks[m.para.id] { l.set(m) } else {
                    let l = MarkLayer()
                    layer.addSublayer(l)
                    l.set(m)
                    l.enter()
                    marks[m.para.id] = l
                }
            }
        }
        sync()
    }

    /// الفقرة التي تُسمع الآن وتقدمها.
    private func sync() {
        guard let s = session, !marks.isEmpty else { return }
        let a = AudioNotes.shared
        for m in art {
            let p = s.audioProgress(m.para)
            marks[m.para.id]?.play(active: p != nil, sound: p != nil && !a.isPaused, progress: p ?? 0)
        }
    }

    /// العلامة عند نقطة من هذه الطبقة، ضمن مسافة reach من مركزها.
    func para(at p: CGPoint, reach: CGFloat) -> AudioPara? {
        let s = artW > 0 ? pageW / artW : 1
        let all = art.map { ($0.para, hypot($0.center.x * s - p.x, $0.center.y * s - p.y)) }
        return all.filter { $0.1 <= reach }.min { $0.1 < $1.1 }?.0
    }

    /// الصفحة غابت عن الشاشة: بدايات فقراتها لا تدخل في حساب الفقرة المسموعة.
    func gone() { session?.audioStarts[pageId] = nil }

    // ---------------------------------------------------------------- قارئ الشاشة

    override var isAccessibilityElement: Bool { get { false } set {} }

    override var accessibilityElements: [Any]? {
        get {
            guard !isHidden else { return nil }
            let s = artW > 0 ? pageW / artW : 1
            return art.map { m in
                let e = MarkElement(accessibilityContainer: self)
                let r = AudioMarks.R * 1.2 * m.u * s
                e.accessibilityFrameInContainerSpace = CGRect(x: m.center.x * s - r, y: m.center.y * s - r, width: 2 * r, height: 2 * r)
                let on = session?.audioProgress(m.para) != nil && !AudioNotes.shared.isPaused
                e.accessibilityLabel = on ? L("إيقاف التسجيل مؤقتًا", "Pause recording") : L("تشغيل تسجيل هذه الفقرة", "Play this paragraph's recording")
                e.accessibilityTraits = .button
                e.action = { [weak self] in self?.session?.tapAudioMark(m.para) }
                return e
            }
        }
        set {}
    }

    private final class MarkElement: UIAccessibilityElement {
        var action: (() -> Void)?
        override func accessibilityActivate() -> Bool { action?(); return true }
    }
}

/// صورة صغيرة من الصفحة المطبوعة لمعرفة لون الورقة تحت العلامة.
struct PaperSample {
    private let w: Int, h: Int
    private let px: [UInt8]

    init?(_ page: PDFPage) {
        let b = page.bounds(for: .cropBox)
        guard b.width > 1, b.height > 1 else { return nil }
        let turned = page.rotation % 180 != 0
        let ratio = turned ? b.width / b.height : b.height / b.width
        guard let cg = page.thumbnail(of: CGSize(width: 400, height: max(1, 400 * ratio)), for: .cropBox).cgImage else { return nil }
        self.init(cg)
    }

    init?(_ cg: CGImage) {
        w = cg.width; h = cg.height
        var buf = [UInt8](repeating: 255, count: w * h * 4)
        guard let c = CGContext(data: &buf, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4,
                                space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return nil }
        c.setFillColor(UIColor.white.cgColor)
        c.fill(CGRect(x: 0, y: 0, width: w, height: h))
        c.draw(cg, in: CGRect(x: 0, y: 0, width: w, height: h))
        px = buf
    }

    /// لون الورقة في مستطيل نسبي لعرض الصفحة (الوسيط: لا تغيّره حروف أو أسطر رفيعة).
    func color(_ r: CGRect) -> UInt32 {
        var ch: [[UInt8]] = [[], [], []]
        for i in 0..<12 {
            for j in 0..<12 {
                let x = min(w - 1, max(0, Int((r.minX + r.width * (CGFloat(i) + 0.5) / 12) * CGFloat(w))))
                let y = min(h - 1, max(0, Int((r.minY + r.height * (CGFloat(j) + 0.5) / 12) * CGFloat(w))))
                for k in 0..<3 { ch[k].append(px[(y * w + x) * 4 + k]) }
            }
        }
        let m = ch.map { UInt32($0.sorted()[72]) }
        return 0xFF00_0000 | m[0] << 16 | m[1] << 8 | m[2]
    }
}

/// رسم علامة واحدة بطبقات متجهة. active: هذه الفقرة تُسمع؛ sound: المثلث يصير إيقافًا (يتبدلان بتلاشٍ).
private final class MarkLayer: CALayer {
    private let disc = CAShapeLayer(), hatch = CAShapeLayer(), ring = CAShapeLayer(), tri = CAShapeLayer(), bars = CAShapeLayer()
    private let idle = CAShapeLayer(), thin = CAShapeLayer(), done = CAShapeLayer(), fill = CALayer()
    private var len: CGFloat = 0
    private var state: (Bool, Bool, CGFloat)?

    override init() {
        super.init()
        for l in [disc, hatch, ring, tri, bars, idle, thin, done] {
            l.contentsScale = UIScreen.main.scale * 1.5
            addSublayer(l)
        }
        for l in [idle, thin, done] { l.position = CGPoint(x: 0, y: AudioMarks.lineTop) }
        for l in [hatch, bars, thin, done] { l.opacity = 0 }
        fill.anchorPoint = .zero
        fill.position = CGPoint(x: -20, y: -4)
        fill.backgroundColor = UIColor.black.cgColor
        done.mask = fill
        let r = AudioMarks.R - 0.5
        disc.path = CGPath(ellipseIn: CGRect(x: -r, y: -r, width: 2 * r, height: 2 * r), transform: nil)
    }

    override init(layer: Any) { super.init(layer: layer) }
    required init?(coder: NSCoder) { fatalError() }

    private static func path(_ parts: [[CGPoint]]) -> CGPath {
        let p = CGMutablePath()
        for s in parts where s.count > 2 { p.addLines(between: s); p.closeSubpath() }
        return p
    }

    func set(_ m: AudioMarkArt) {
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        let sd = CGFloat(m.para.first % 997) / 100
        position = m.center
        transform = CATransform3DMakeScale(m.u, m.u, 1)
        len = m.len
        hatch.path = Self.path(AudioMarks.hatch(sd))
        ring.path = Self.path(AudioMarks.ring(sd))
        tri.path = Self.path(AudioMarks.triangle(sd))
        bars.path = Self.path(AudioMarks.bars(sd))
        idle.path = m.len > 0 ? Self.path(AudioMarks.line(m.len, w: 2.5, sd)) : nil
        thin.path = m.len > 0 ? Self.path(AudioMarks.line(m.len, w: 1.9, sd)) : nil
        done.path = m.len > 0 ? Self.path(AudioMarks.line(m.len, w: 3.4, sd)) : nil
        disc.fillColor = UIColor(argb: m.bg).cgColor
        hatch.fillColor = UIColor(argb: m.shade).cgColor
        for l in [ring, tri, bars, done] { l.fillColor = UIColor(argb: m.col).cgColor }
        for l in [idle, thin] { l.fillColor = UIColor(argb: m.soft).cgColor }
        fill.bounds = CGRect(x: 0, y: 0, width: 40, height: 4 + len * (state?.2 ?? 0))
        CATransaction.commit()
    }

    func play(active: Bool, sound: Bool, progress: CGFloat) {
        if let s = state, s == (active, sound, progress) { return }
        let old = state
        state = (active, sound, progress)
        if old == nil && !active { return }
        CATransaction.begin()
        CATransaction.setAnimationDuration(active ? 0.22 : 0.16)
        hatch.opacity = sound ? 1 : 0
        bars.opacity = sound ? 1 : 0
        tri.opacity = sound ? 0 : 1
        idle.opacity = active ? 0 : 1
        thin.opacity = active ? 1 : 0
        done.opacity = active ? 1 : 0
        CATransaction.commit()
        CATransaction.begin()
        // تقدم متصل بين تحديث وآخر؛ والرجوع إلى البداية فورًا
        if progress > (old?.2 ?? 0), old?.0 == true {
            CATransaction.setAnimationDuration(0.27)
            CATransaction.setAnimationTimingFunction(CAMediaTimingFunction(name: .linear))
        } else { CATransaction.setDisableActions(true) }
        fill.bounds = CGRect(x: 0, y: 0, width: 40, height: 4 + len * progress)
        CATransaction.commit()
    }

    /// تظهر كقوائم التطبيق (نابض Motion.grow) وتختفي في 160ms.
    func enter() {
        let f = CABasicAnimation(keyPath: "opacity")
        f.fromValue = 0
        f.duration = 0.22
        let g = CASpringAnimation(perceptualDuration: 0.307, bounce: 0.18)
        g.keyPath = "transform.scale"
        g.fromValue = 0.6 * (value(forKeyPath: "transform.scale") as? CGFloat ?? 1)
        g.duration = g.settlingDuration
        add(f, forKey: "fade")
        add(g, forKey: "grow")
    }

    func leave() {
        CATransaction.begin()
        CATransaction.setCompletionBlock { [weak self] in self?.removeFromSuperlayer() }
        CATransaction.setAnimationDuration(0.16)
        opacity = 0
        transform = CATransform3DScale(transform, 0.6, 0.6, 1)
        CATransaction.commit()
    }
}

extension DocSession {
    /// تقدم الفقرة إن كانت هي التي تُسمع الآن.
    func audioProgress(_ p: AudioPara) -> CGFloat? {
        guard let (doc, rec) = AudioNotes.shared.playing, doc == id, rec.id == p.rec else { return nil }
        let starts = audioStarts.values.flatMap { $0 }.filter { $0.0 == p.rec }.map { $0.1 }
        return AudioMarks.progress(p, recStart: rec.start, durationMs: rec.durationMs, pos: Int64(AudioNotes.shared.position * 1000), starts: starts)
    }

    /// نقرة على العلامة: تشغّل تسجيل الفقرة، أو توقفه مؤقتًا وتكمله.
    func tapAudioMark(_ p: AudioPara) {
        if audioProgress(p) != nil { AudioNotes.shared.togglePause(); return }
        guard let rec = data.recordings.first(where: { $0.id == p.rec }) else { return }
        AudioNotes.shared.play(self, rec, at: TimeInterval(AudioMarks.fromMs(p, recStart: rec.start)) / 1000)
    }
}
