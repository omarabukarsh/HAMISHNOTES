import UIKit
import UIKit.UIGestureRecognizerSubclass

// طبقة الكتابة (بدل PKCanvasView): تعرض حبر الصفحة، وتستقبل القلم (والإصبع إن سُمح له)، وترسم الخط الحي
// بطبقة متجهة على المعالج الرسومي (لا إعادة رسم للصفحة أثناء الكتابة)، وتمسح بالممحاة.
// الحبر محفوظ بنقاط الصفحة؛ k = نسبة نقاط هذه الطبقة إلى نقاط الصفحة.

/// إعدادات الأداة الحالية للكتابة.
struct InkToolConfig {
    var tool: Tool = .fountain
    var color: UInt32 = 0xFF000000
    /// سماكة القلم بنقاط الصفحة.
    var width: CGFloat = 1.5
    var style: LineStyle = .solid
    var eraserMode: EraserMode = .stroke
    /// نصف قطر الممحاة بنقاط الصفحة.
    var eraserRadius: CGFloat = 5
    /// حساسية الضغط 0…1 (0.5 بلا تغيير)، وحدة الطرف، وتثبيت الخط.
    var pressure: Double = 0.5
    var sharpness: Double = 0.25
    var stabilize: Double = 0
    /// الهايلايتر بخط مستقيم.
    var straight = false
    var canErase: (InkStroke) -> Bool = { _ in true }
}

/// يلتقط حركة القلم مباشرة (بلا التأخير الذي يفرضه التمرير على اللمسات العادية).
final class InkInput: UIGestureRecognizer {
    weak var canvas: InkCanvas?
    private var touch: UITouch?

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
        guard let c = canvas else { return }
        if let cur = touch {
            // إصبع ثانٍ أثناء الكتابة بالإصبع: تمرير أو تكبير، لا كتابة
            if cur.type == .direct && touches.contains(where: { $0.type == .direct }) {
                c.cancelStroke()
                touch = nil
                state = .cancelled
                return
            }
            // كف اليد أو إصبع على الشاشة أثناء الكتابة بالقلم: يُتجاهل
            for t in touches where t !== cur { ignore(t, for: event) }
            return
        }
        // اللمسة التي لا تكتب (كف اليد، إصبع على ملاحظة أو صورة) تُتجاهل وحدها، ولا تُفشل الكتابة:
        // كان رفضها يُطفئ القلم حتى تُرفع كل الأصابع عن الشاشة
        let fingersDown = (event.allTouches ?? []).filter { $0.type == .direct && $0.phase != .ended && $0.phase != .cancelled }.count
        var picked: UITouch?
        for t in touches {
            if picked == nil, c.accepts(t), t.type == .pencil || fingersDown <= 1 { picked = t } else { ignore(t, for: event) }
        }
        guard let t = picked else { return }
        touch = t
        if t.type == .pencil { PalmGuard.pencil(down: true) }
        c.beginStroke(t, event)
        state = .began
    }

    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent) {
        guard let t = touch, touches.contains(t) else { return }
        canvas?.moveStroke(t, event)
        state = .changed
    }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) {
        guard let t = touch, touches.contains(t) else {
            // لمسات متجاهلة انتهت ولا كتابة جارية: الالتقاط يبقى جاهزًا للقلم
            if touch == nil && state == .possible && (event.allTouches ?? []).allSatisfy({ $0.phase == .ended || $0.phase == .cancelled }) { state = .failed }
            return
        }
        canvas?.endStroke(t, event)
        if t.type == .pencil { PalmGuard.pencil(down: false) }
        touch = nil
        state = .ended
    }

    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent) {
        guard let t = touch, touches.contains(t) else { return }
        canvas?.cancelStroke()
        if t.type == .pencil { PalmGuard.pencil(down: false) }
        touch = nil
        state = .cancelled
    }

    override func reset() {
        super.reset()
        touch = nil
    }

    override func canPrevent(_ preventedGestureRecognizer: UIGestureRecognizer) -> Bool { false }
    override func canBePrevented(by preventingGestureRecognizer: UIGestureRecognizer) -> Bool { false }
}

/// حبر الصفحة المثبّت: يُرسم مرة، ويُعاد رسم الجزء المتغير فقط.
final class InkStaticView: UIView {
    var strokes: [InkStroke] = [] { didSet { planned = nil } }
    private var planned: InkPlan??
    /// خط قلم الرصاص الجاري: يُرسم هنا مباشرة بحبيباته (الجزء المتغير فقط).
    var live: InkStroke?
    var k: CGFloat = 1
    /// نقطة الصفحة في أعلى يسار الطبقة (للنافذة المكبّرة التي تعرض جزءًا من الصفحة).
    var origin: CGPoint = .zero

    override init(frame: CGRect) {
        super.init(frame: frame)
        isOpaque = false
        backgroundColor = .clear
        isUserInteractionEnabled = false
        contentMode = .redraw
    }

    required init?(coder: NSCoder) { fatalError() }

    override func draw(_ rect: CGRect) {
        guard let c = UIGraphicsGetCurrentContext(), !strokes.isEmpty || live != nil, k > 0 else { return }
        // الحبر بألوانه كما اختيرت في كل المظاهر
        c.scaleBy(x: k, y: k)
        c.translateBy(x: -origin.x, y: -origin.y)
        let pr = CGRect(x: rect.minX / k + origin.x, y: rect.minY / k + origin.y, width: rect.width / k, height: rect.height / k)
        let plan: InkPlan?
        if let p = planned { plan = p } else { plan = InkPlan(strokes); planned = .some(plan) }
        // الخط الحي كأنه آخر خط في الصفحة: رصاصه يتراكم على ما تحته كما سيبقى بعد رفع القلم
        if let l = live {
            var p = plan
            if p == nil { p = InkPlan(strokes + [l]) } else { p?.add(l) }
            InkRender.drawStack(strokes + [l], in: c, plan: p, only: pr)
        } else {
            InkRender.drawStack(strokes, in: c, plan: plan, only: pr)
        }
    }
}

final class InkCanvas: UIView, UIGestureRecognizerDelegate {
    /// الإصبع يكتب أيضًا (وإلا القلم وحده، والإصبع يمرّر الصفحة).
    var fingerWrites = false
    /// تقبل الكتابة الآن (تُطفأ مع الليزر والأشكال والتحديد).
    var writingEnabled = true
    var config = InkToolConfig()
    /// إعدادات الأداة تُقرأ عند بدء كل خط (فأي تغيير في الإعدادات يسري فورًا على الخط التالي).
    var configProvider: (() -> InkToolConfig)?
    /// نقرة بالقلم (بلا حركة) تخص أداة أخرى الآن (وضع ملاحظة أو نص أو ملصق): لا تُرسم نقطة.
    var tapBelongsElsewhere: () -> Bool = { false }
    /// إصبع يكتب نزل على شيء يُنقر (علامة تسجيل): لا يبدأ خطًا.
    var fingerBelongsElsewhere: (CGPoint) -> Bool = { _ in false }
    /// نقاط آخر خط كما رسمها القلم (بلا تثبيت)، بنقاط الصفحة: للتعرف على الأشكال.
    private(set) var lastRaw: [CGPoint] = []
    /// عرض الصفحة بنقاطها (لحدة الطرف وسرعة الإصبع).
    var pageW: CGFloat = 600

    var k: CGFloat = 1 {
        didSet {
            guard abs(k - oldValue) > 0.0001 else { return }
            finishSettles()
            staticView.k = k
            staticView.setNeedsDisplay()
        }
    }

    /// نقطة الصفحة في أعلى يسار الطبقة (0 للصفحة كاملة).
    var origin: CGPoint = .zero {
        didSet {
            guard origin != oldValue else { return }
            finishSettles()
            staticView.origin = origin
            staticView.setNeedsDisplay()
        }
    }

    /// من نقاط الصفحة إلى نقاط الطبقة.
    private var toLayer: CGAffineTransform {
        CGAffineTransform(translationX: -origin.x, y: -origin.y).concatenating(CGAffineTransform(scaleX: k, y: k))
    }

    /// بدأت الكتابة أو المسح، وانتهت.
    var onBegin: (() -> Void)?
    var onEnd: (() -> Void)?
    /// خط جديد اكتمل (بنقاط الصفحة): المضيف يقرر ما يفعل به ثم يضيفه بـ append.
    var onStroke: ((InkStroke) -> Void)?
    /// «المسح بالخربشة»: ما يُفرك تحت خط يبدأ من هذه النقطة، وهل هو حبر الصفحة نفسه. nil = مطفأة.
    var rubSource: ((CGPoint) -> (inks: [InkStroke], page: Bool)?)?
    /// رُفع القلم بعد خربشة غطّت كتابة: الخط نفسه لا يُحفظ.
    var onRub: ((RubErase) -> Void)?
    private var rub: RubErase?
    private var rubPage = false
    /// تغطي الخربشة الجارية كتابة الآن: لا يصير الخط شكلًا.
    var rubbing: Bool { rub?.covered.isEmpty == false }
    /// ينتشر حبر خط يبدأ من هذه النقطة (InkSpread)؟ nil = لا (النافذة المكبّرة).
    var spreads: ((CGPoint) -> Bool)?
    /// انتهى مسح غيّر الحبر: الحبر الجديد كاملًا.
    var onErase: ((InkDrawing) -> Void)?
    /// الممحاة مرّت بهذه النقطة (بنقاط الصفحة) بهذا النصف قطر: لمسح كلمات التمييز الملتقط.
    var onEraseAt: ((CGPoint, CGFloat) -> Void)?
    /// انتهى المسح (true) أو أُلغي (false).
    var onEraseEnd: ((Bool) -> Void)?

    private(set) var drawing = InkDrawing()
    let input = InkInput()
    private let staticView = InkStaticView()
    /// الخط الحي: مسار بعرض ثابت، أو مسار مملوء لقلم الحبر والفرشاة.
    private let liveLine = CAShapeLayer()
    private let liveFill = CAShapeLayer()
    private let livePredict = CAShapeLayer()
    private var livePath = CGMutablePath()
    /// قلم الحبر والفرشاة: حدود الخط تُبنى تدريجيًا؛ ما اكتمل يُضاف إلى liveFill مرة واحدة، والذيل في livePredict.
    private var outline: InkOutline.Builder?
    /// أُضيف إلى الجزء المكتمل شيء منذ آخر عرض (لا يُعاد رسم الجزء المكتمل في كل حركة).
    private var liveCommittedChanged = false

    private var pts: [InkPt] = []
    /// وقت نزول كل نقطة من pts.
    private var ptTimes: [TimeInterval] = []
    /// التنبؤ المعروض ووقته، ومتى عُرض الخط الحي آخر مرة.
    private var shownPredicted: [InkPt] = []
    private var movedAt: TimeInterval = 0
    private var shownAt: CFTimeInterval = 0
    private var liveYoung = false
    /// خطوط رُفع عنها القلم وآخرها ما زال ينتشر: محفوظة في drawing، وتُعرض هنا حتى تكتمل ثم تُرسم في الطبقة الثابتة. هي دائمًا آخر خطوط الصفحة.
    private struct Settle {
        let builder: InkOutline.Builder
        let path = CGMutablePath()
        let fill = CAShapeLayer(), tail = CAShapeLayer()
        let bounds: CGRect
    }
    private var settles: [Settle] = []
    private var settling: (key: Int64, times: [TimeInterval])?
    private var link: CADisplayLink?
    private var tickAt: CFTimeInterval = 0
    private var rawPts: [CGPoint] = []
    private var downAt: TimeInterval = 0
    private var smooth: CGPoint = .zero
    private var speed = InkPen.SpeedWidth()
    private var erasing = false
    private var eraseChanged = false
    private var lastErase: CGPoint?
    private var active = false
    /// حدود الممحاة حول القلم أو الإصبع أثناء المسح، بحجم ما يُمسح فعلًا. تضعها الصفحة فوق الملاحظات والصور.
    let eraserRing = EraserRing()
    /// ما رُسم من ذيل خط قلم الرصاص (مع التنبؤ)، وعدد نقاطه: يُعاد رسمه في الحركة التالية.
    private var liveTail = CGRect.null
    private var liveShown = 0
    /// ظهر الشكل المرتب («ارسم وأبقِ»): الخط المرسوم باليد يختفي ولا يطول.
    var frozen = false {
        didSet {
            guard frozen != oldValue else { return }
            for l in [liveFill, liveLine, livePredict] { l.isHidden = frozen }
            if frozen { dropPencil(); dropRub() }
        }
    }

    override init(frame: CGRect) {
        super.init(frame: frame)
        isOpaque = false
        backgroundColor = .clear
        isMultipleTouchEnabled = true
        staticView.frame = bounds
        staticView.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        addSubview(staticView)
        for l in [liveFill, liveLine, livePredict] {
            l.fillColor = UIColor.clear.cgColor
            l.lineCap = .round
            l.lineJoin = .round
            l.actions = ["path": NSNull(), "opacity": NSNull(), "strokeColor": NSNull(), "fillColor": NSNull(), "lineWidth": NSNull()]
            layer.addSublayer(l)
        }
        layer.addSublayer(eraserRing)
        // الخروج من التطبيق والقلم على الشاشة قد لا يوصل «انتهت اللمسة»: نصفّر حالة الكتابة العالقة عند الرجوع
        // (لا عند ترك التطبيق: سحب مركز الإشعارات أثناء الكتابة لا يلغي الخط)
        NotificationCenter.default.addObserver(self, selector: #selector(resetInput), name: UIApplication.didBecomeActiveNotification, object: nil)
        input.canvas = self
        input.delegate = self
        input.cancelsTouchesInView = false
        input.delaysTouchesBegan = false
        input.delaysTouchesEnded = false
        addGestureRecognizer(input)
    }

    required init?(coder: NSCoder) { fatalError() }

    override func layoutSubviews() {
        super.layoutSubviews()
        staticView.frame = bounds
        // الحبر المثبّت بدقة الشاشة نفسها التي يُرسم بها الخط الحي، فلا يتغير شكله عند رفع القلم
        // (حجم الطبقة محدود أصلًا من الصفحة: PageOverlayView.clampScale)
        let screen = window?.screen.scale ?? UIScreen.main.scale
        if abs(staticView.contentScaleFactor - screen) > 0.01 {
            staticView.contentScaleFactor = screen
            staticView.setNeedsDisplay()
        }
        for l in [liveFill, liveLine, livePredict] { l.frame = bounds; l.contentsScale = screen }
    }

    func gestureRecognizer(_ g: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { true }

    /// يلغي خطًّا عالقًا ويعيد التقاط القلم (يُستدعى عند الرجوع إلى التطبيق).
    @objc func resetInput() {
        cancelStroke()
        input.isEnabled = false
        input.isEnabled = true
        PalmGuard.pencil(down: false)
    }

    // ---------------------------------------------------------------- الحبر

    /// يضع حبر الصفحة (بنقاطها) ويعيد رسمه.
    func setDrawing(_ d: InkDrawing) {
        finishSettles()
        drawing = d
        staticView.strokes = d.strokes
        staticView.isHidden = d.strokes.isEmpty
        staticView.setNeedsDisplay()
    }

    /// يخفي خطوطًا أثناء سحب طرفها (فارغة = يظهر كل شيء).
    func hideStrokes(_ ids: Set<Int>) {
        finishSettles()
        let s = ids.isEmpty ? drawing.strokes : drawing.strokes.enumerated().filter { !ids.contains($0.offset) }.map { $0.element }
        guard s.count != staticView.strokes.count else { return }
        staticView.strokes = s
        staticView.setNeedsDisplay()
    }

    /// يضيف خطًا (أو أكثر) في آخر الحبر ويرسمه وحده.
    func append(_ strokes: [InkStroke]) {
        guard !strokes.isEmpty else { return }
        if let s = settling, strokes.count == 1, strokes[0].t == s.key, !strokes[0].shape, strokes[0].pts.count == s.times.count {
            drawing.strokes.append(strokes[0])
            settle(strokes[0], s.times)
            return
        }
        finishSettles()
        drawing.strokes.append(contentsOf: strokes)
        staticView.strokes = drawing.strokes
        staticView.isHidden = false
        let r = strokes.reduce(CGRect.null) { $0.union($1.renderBounds) }
        redraw(r)
    }

    private func redraw(_ pageRect: CGRect) {
        guard !pageRect.isNull, pageRect.width.isFinite else { staticView.setNeedsDisplay(); return }
        staticView.setNeedsDisplay(pageRect.applying(toLayer).insetBy(dx: -2, dy: -2))
    }

    // ---------------------------------------------------------------- اللمس

    func accepts(_ t: UITouch) -> Bool {
        guard writingEnabled, isUserInteractionEnabled, !isHidden else { return false }
        return t.type == .pencil || (fingerWrites && t.type == .direct && !fingerBelongsElsewhere(t.location(in: self)))
    }

    private func pagePoint(_ t: UITouch) -> CGPoint {
        let p = t.preciseLocation(in: self)
        return CGPoint(x: p.x / max(0.0001, k) + origin.x, y: p.y / max(0.0001, k) + origin.y)
    }

    private func pressure(_ t: UITouch, at p: CGPoint) -> CGFloat {
        let raw: CGFloat
        if t.type == .pencil {
            raw = InkPen.pencilPressure(force: t.force, maxForce: t.maximumPossibleForce)
        } else if config.tool == .pencil {
            // قلم الرصاص بلا ضغط: غمق ثابت، لا يتبع السرعة
            raw = PencilInk.flat
        } else {
            raw = speed.next(p, time: t.timestamp, pageW: pageW)
        }
        return InkPen.applyPressure(raw, sensitivity: config.pressure)
    }

    func beginStroke(_ t: UITouch, _ event: UIEvent) {
        active = true
        if let p = configProvider { config = p() }
        onBegin?()
        let p = pagePoint(t)
        downAt = t.timestamp
        rawPts = [p]
        if config.tool == .eraser {
            beginErase(p)
            return
        }
        erasing = false
        speed = InkPen.SpeedWidth()
        smooth = p
        let first = InkPt(p, pressure(t, at: p))
        pts = [first]
        ptTimes = [t.timestamp]
        movedAt = t.timestamp
        livePath = CGMutablePath()
        let variable = (config.tool == .fountain || config.tool == .brush) && config.style == .solid
        outline = variable ? InkOutline.Builder(width: config.width, tool: config.tool, spread: InkSpread.allowed && spreads?(p) == true) : nil
        feedOutline(first, at: t.timestamp)
        startRub(p)
        updateLive(predicted: [])
    }

    func moveStroke(_ t: UITouch, _ event: UIEvent) {
        guard active else { return }
        let all = event.coalescedTouches(for: t) ?? [t]
        if erasing {
            // الدائرة تُعرض فورًا عند القلم، ولا تنتظر حساب المسح ورسمه
            if let c = all.last {
                showRing(at: pagePoint(c))
                CATransaction.flush()
            }
            for c in all { eraseTo(pagePoint(c)) }
            return
        }
        if frozen { return }
        let follow = CGFloat(1 - config.stabilize * 0.85)
        let minGap = 0.4 / max(0.0001, k)
        for c in all {
            let raw = pagePoint(c)
            rawPts.append(raw)
            if rub?.add(raw) == true { showRub() }
            if config.stabilize > 0.01 {
                smooth.x += (raw.x - smooth.x) * follow
                smooth.y += (raw.y - smooth.y) * follow
            } else {
                smooth = raw
            }
            guard let last = pts.last, hypot(smooth.x - last.x, smooth.y - last.y) >= minGap else { continue }
            let q = InkPt(smooth, pressure(c, at: smooth))
            pts.append(q)
            ptTimes.append(c.timestamp)
            feedOutline(q, at: c.timestamp)
        }
        movedAt = t.timestamp
        let predicted = (event.predictedTouches(for: t) ?? []).map { InkPt(pagePoint($0), pts.last?.p ?? 0.5) }
        updateLive(predicted: predicted)
    }

    func endStroke(_ t: UITouch, _ event: UIEvent) {
        guard active else { return }
        active = false
        if erasing {
            finishErase()
            return
        }
        // آخر نقطة في موضع القلم الحقيقي حتى لا يقصر الخط بعد التثبيت
        let end = pagePoint(t)
        rawPts.append(end)
        lastRaw = rawPts
        if finishRub(end) { return }
        if let last = pts.last, hypot(end.x - last.x, end.y - last.y) > 0.05 {
            pts.append(InkPt(end, last.p))
            ptTimes.append(t.timestamp)
        }
        // نقرة (بلا حركة) لأداة أخرى: لا نقطة حبر، والنقرة تصل إلى تلك الأداة
        let spread = rawPts.reduce(CGFloat(0)) { max($0, hypot($1.x - rawPts[0].x, $1.y - rawPts[0].y)) } * k
        if spread < 6 && t.timestamp - downAt < 0.35 && tapBelongsElsewhere() {
            pts = []
            clearLive()
            onEnd?()
            return
        }
        let stroke = finishedStroke()
        let spreading = outline?.spread == true && !frozen
        if let s = stroke {
            // الخط المكتمل يُرسم في الطبقة الثابتة الآن، قبل إزالة الخط الحي، في الإطار نفسه: لا وميض ولا تبدّل
            dropPencil()
            // آخر الخط ما زال ينتشر: يكمل في مكانه دون قفزة (append)
            settling = spreading ? (s.t, ptTimes) : nil
            onStroke?(s)
            settling = nil
            staticView.layer.displayIfNeeded()
        }
        clearLive()
        onEnd?()
    }

    /// صور المحاكي: يكتب خطًا كأن قلم Apple رسمه (نقاط بنقاط الصفحة وضغط القلم 0…1)،
    /// بالمسار نفسه: إعدادات الأداة، التثبيت، الضغط، ترقيق الطرفين، ثم onStroke (الحفظ والتراجع).
    /// lift: false يبقي الخط حيًا كأن القلم ما زال على الشاشة.
    func demoStroke(_ path: [(CGPoint, CGFloat)], lift: Bool = true) {
        guard let first = path.first, !active else { return }
        if let p = configProvider { config = p() }
        if config.tool == .eraser {
            active = true
            onBegin?()
            beginErase(first.0)
            for (q, _) in path.dropFirst() { eraseTo(q) }
            showRing()
            if lift { active = false; finishErase() }
            return
        }
        onBegin?()
        rawPts = path.map { $0.0 }
        smooth = first.0
        let p0 = InkPt(first.0, InkPen.applyPressure(first.1, sensitivity: config.pressure))
        pts = [p0]
        livePath = CGMutablePath()
        let variable = (config.tool == .fountain || config.tool == .brush) && config.style == .solid
        outline = variable ? InkOutline.Builder(width: config.width, tool: config.tool) : nil
        feedOutline(p0)
        startRub(first.0)
        let follow = CGFloat(1 - config.stabilize * 0.85)
        for (raw, f) in path.dropFirst() {
            if rub?.add(raw) == true { showRub() }
            if config.stabilize > 0.01 {
                smooth.x += (raw.x - smooth.x) * follow
                smooth.y += (raw.y - smooth.y) * follow
            } else {
                smooth = raw
            }
            guard let last = pts.last, hypot(smooth.x - last.x, smooth.y - last.y) >= 0.3 else { continue }
            let q = InkPt(smooth, InkPen.applyPressure(f, sensitivity: config.pressure))
            pts.append(q)
            feedOutline(q)
        }
        if let end = path.last?.0, let last = pts.last, hypot(end.x - last.x, end.y - last.y) > 0.05 { pts.append(InkPt(end, last.p)) }
        lastRaw = rawPts
        if !lift { updateLive(predicted: []); return }
        if finishRub(rawPts[rawPts.count - 1]) { return }
        if let st = finishedStroke() {
            onStroke?(st)
            staticView.layer.displayIfNeeded()
        }
        clearLive()
        onEnd?()
    }

    func cancelStroke() {
        guard active else { return }
        active = false
        if erasing {
            erasing = false
            eraserRing.hide()
            // المسح الملغى يُعاد كما كان
            if eraseChanged { setDrawing(InkDrawing(strokes: eraseStart)) }
            onEraseEnd?(false)
        }
        dropRub()
        pts = []
        clearLive()
        onEnd?()
    }

    // ---------------------------------------------------------------- المسح بالخربشة

    private func startRub(_ p: CGPoint) {
        rub = nil
        guard RubErase.works(with: config.tool), let s = rubSource?(p), !s.inks.isEmpty else { return }
        rubPage = s.page
        rub = RubErase(s.inks, penWidth: config.width, unit: 1 / max(0.0001, k), canErase: config.canErase)
        rub?.add(p)
    }

    /// ما غطّته الخربشة يبهت، والقلم معه، والقلم ما زال على الشاشة.
    private func showRub() {
        guard let r = rub, !r.covered.isEmpty else { return }
        finishSettles()
        for l in [liveFill, liveLine, livePredict] { l.opacity = 0.35 }
        guard rubPage else { return }
        var s = drawing.strokes
        var dirty = CGRect.null
        for i in r.covered where s.indices.contains(i) {
            dirty = dirty.union(s[i].renderBounds)
            s[i].color = (s[i].color & 0xFFFFFF) | 0x40000000
        }
        staticView.strokes = s
        redraw(dirty)
    }

    /// يعود كل شيء إلى لونه (انتهت أو أُلغيت، أو صار الخط شكلًا).
    private func dropRub() {
        guard let r = rub else { return }
        rub = nil
        guard !r.covered.isEmpty else { return }
        for l in [liveFill, liveLine, livePredict] { l.opacity = 1 }
        staticView.strokes = drawing.strokes
        staticView.setNeedsDisplay()
    }

    /// رُفع القلم. true = كان خربشة مسحت، فلا يُحفظ خطها.
    private func finishRub(_ end: CGPoint) -> Bool {
        guard let r = rub, !frozen else { dropRub(); return false }
        r.add(end)
        r.end()
        guard !r.covered.isEmpty else { rub = nil; return false }
        pts = []
        clearLive()
        dropRub()
        onRub?(r)
        staticView.layer.displayIfNeeded()
        onEnd?()
        return true
    }

    /// الحبر قبل بدء المسح (يعود إن أُلغي).
    private var eraseStart: [InkStroke] = []

    /// الخط المكتمل بعد معالجة القلم.
    private func finishedStroke() -> InkStroke? {
        guard !pts.isEmpty else { return nil }
        let tool = config.tool
        var p = pts
        if tool == .highlighter && config.straight { p = InkPen.straighten(p) }
        p = InkPen.taper(p, tool: tool, sharpness: CGFloat(config.sharpness), pageW: pageW)
        var s = InkStroke(pts: p, color: config.color, width: config.width, tool: tool, t: InkKey.unused(in: drawing.strokes))
        if tool.isPen { s.style = config.style }
        pts = []
        return s
    }

    // ---------------------------------------------------------------- الخط الحي

    private func clearLive() {
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        liveLine.path = nil
        liveFill.path = nil
        livePredict.path = nil
        CATransaction.commit()
        livePath = CGMutablePath()
        outline = nil
        liveYoung = false
        shownPredicted = []
        dropPencil()
    }

    /// يزيل خط قلم الرصاص الحي من الطبقة.
    private func dropPencil() {
        guard let l = staticView.live else { return }
        staticView.live = nil
        staticView.isHidden = drawing.strokes.isEmpty
        redraw(l.renderBounds.union(liveTail))
        liveTail = .null
        liveShown = 0
    }

    /// قلم الرصاص الحي: يُرسم في الطبقة الثابتة نفسها بحبيباته، ويُعاد رسم آخره فقط في كل حركة.
    private func updatePencil(_ predicted: [InkPt]) {
        guard !frozen else { return }
        var s = InkStroke(pts: pts + predicted, color: config.color, width: config.width, tool: .pencil)
        s.style = config.style
        var tail = InkStroke(pts: Array(s.pts[max(0, min(liveShown, pts.count) - 6)...]), width: config.width, tool: .pencil)
        tail.style = config.style
        let now = tail.renderBounds.insetBy(dx: -config.width * 0.3, dy: -config.width * 0.3)
        staticView.live = s
        staticView.isHidden = false
        redraw(now.union(liveTail))
        liveTail = now
        liveShown = pts.count
    }

    /// نقطة جديدة لقلم الحبر/الفرشاة: ما اكتمل من حدود الخط يُضاف إلى المسار الحي الثابت (لا يُعاد حسابه).
    private func feedOutline(_ q: InkPt, at t: TimeInterval = 0) {
        guard let b = outline else { return }
        let done = b.add(q.cg, pressure: q.p, at: t)
        if !done.isEmpty {
            InkOutline.append(done, to: livePath, transform: toLayer)
            liveCommittedChanged = true
        }
    }

    private func updateLive(predicted: [InkPt]) {
        guard !pts.isEmpty else { return }
        let tool = config.tool
        if tool == .pencil { updatePencil(predicted); return }
        let scale = toLayer
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        defer { CATransaction.commit() }
        let col = InkRender.cg(config.color)
        let variable = (tool == .fountain || tool == .brush) && config.style == .solid
        if variable, let b = outline {
            // قلم الحبر والفرشاة: حد واحد مملوء. الجزء المكتمل ثابت في liveFill، والذيل (مع التنبؤ) يُبنى في كل حركة
            let now = CACurrentMediaTime()
            if b.spread {
                let done = b.advance(now)
                if !done.isEmpty {
                    InkOutline.append(done, to: livePath, transform: scale)
                    liveCommittedChanged = true
                }
                shownPredicted = predicted
                shownAt = now
                liveYoung = b.young(now)
                if liveYoung { startLink() }
            }
            liveFill.fillColor = col
            liveFill.fillRule = .nonZero
            if liveCommittedChanged || liveFill.path == nil {
                liveFill.path = livePath.copy()
                liveCommittedChanged = false
            }
            liveLine.path = nil
            livePredict.strokeColor = nil
            livePredict.lineWidth = 0
            livePredict.opacity = rubbing ? 0.35 : 1
            livePredict.fillColor = col
            livePredict.fillRule = .nonZero
            livePredict.path = InkOutline.cgPath(b.tail(extra: predicted, now: now, born: movedAt), transform: scale)
            return
        }
        // أقلام بعرض ثابت: مسار ناعم واحد، والشفافية على الطبقة كلها (فلا تغمق التقاطعات)
        let showPts: [InkPt]
        if tool == .highlighter && config.straight, let f = pts.first {
            showPts = [f, predicted.last ?? pts[pts.count - 1]]
        } else {
            showPts = pts
        }
        let path = InkRender.smoothPath(showPts, extra: tool == .highlighter && config.straight ? [] : predicted)
        var tr = scale
        liveLine.path = path.copy(using: &tr)
        liveLine.strokeColor = col
        liveLine.lineWidth = config.width * k
        liveLine.opacity = rubbing ? 0.35 : Float(InkRender.alpha(tool))
        let d = InkRender.dash(config.style, width: config.width * k)
        liveLine.lineDashPattern = d.isEmpty || !tool.isPen ? nil : d.map { NSNumber(value: Double($0)) }
        liveFill.path = nil
        livePredict.path = nil
    }


    // ---------------------------------------------------------------- انتشار الحبر

    /// يعمل ما دام في خطٍّ جزء ينتشر فقط، ثم يتوقف.
    private func startLink() {
        guard link == nil else { return }
        let l = CADisplayLink(target: self, selector: #selector(tick))
        l.preferredFrameRateRange = CAFrameRateRange(minimum: 30, maximum: 60, preferred: 60)
        l.add(to: .main, forMode: .common)
        link = l
        tickAt = 0
    }

    @objc private func tick(_ l: CADisplayLink) {
        let now = CACurrentMediaTime()
        if window == nil { finishSettles() }
        // القلم يتحرك: الخط الحي عُرض للتو مع حركته
        if liveYoung, outline != nil, !frozen, now - shownAt > 0.012 { updateLive(predicted: shownPredicted) }
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        while let s = settles.first, !s.builder.young(now) { reveal(s) }
        for s in settles { show(s, now) }
        CATransaction.commit()
        if tickAt > 0 { InkSpread.frame(gap: l.timestamp - tickAt, expected: l.targetTimestamp - l.timestamp, work: CACurrentMediaTime() - now) }
        tickAt = l.timestamp
        if settles.isEmpty && (!liveYoung || outline == nil || frozen || pts.isEmpty) {
            l.invalidate()
            link = nil
        }
    }

    /// خط اكتمل وآخره ينتشر. الطبقة الثابتة لا تعرضه حتى يكتمل.
    private func settle(_ st: InkStroke, _ times: [TimeInterval]) {
        let s = Settle(builder: InkOutline.Builder(width: st.width, tool: st.tool, spread: true), bounds: st.renderBounds)
        for (p, t) in zip(st.pts, times) { InkOutline.append(s.builder.add(p.cg, pressure: p.p, at: t), to: s.path, transform: toLayer) }
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        for l in [s.fill, s.tail] {
            l.frame = bounds
            l.contentsScale = liveFill.contentsScale
            l.fillColor = InkRender.cg(st.color)
            l.fillRule = .nonZero
            layer.insertSublayer(l, below: liveFill)
        }
        s.fill.path = s.path.copy()
        show(s, CACurrentMediaTime())
        CATransaction.commit()
        settles.append(s)
        startLink()
    }

    private func show(_ s: Settle, _ now: CFTimeInterval) {
        let done = s.builder.advance(now)
        if !done.isEmpty {
            InkOutline.append(done, to: s.path, transform: toLayer)
            s.fill.path = s.path.copy()
        }
        s.tail.path = InkOutline.cgPath(s.builder.tail(now: now), transform: toLayer)
    }

    /// اكتمل أقدم خط: يُرسم في الطبقة الثابتة ويزول من فوقها في الإطار نفسه.
    private func reveal(_ s: Settle) {
        settles.removeFirst()
        staticView.strokes = settles.isEmpty ? drawing.strokes : Array(drawing.strokes.dropLast(settles.count))
        staticView.isHidden = false
        redraw(s.bounds)
        staticView.layer.displayIfNeeded()
        s.fill.removeFromSuperlayer()
        s.tail.removeFromSuperlayer()
    }

    /// يكمل ما ينتشر الآن (قبل أي تغيير آخر في حبر الصفحة).
    private func finishSettles() {
        guard !settles.isEmpty else { return }
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        while let s = settles.first { reveal(s) }
        CATransaction.commit()
    }

    // ---------------------------------------------------------------- الممحاة

    private func beginErase(_ p: CGPoint) {
        finishSettles()
        erasing = true
        eraseStart = drawing.strokes
        eraseChanged = false
        lastErase = nil
        // ما يكبّره العارض فوق دقة الرسم: تبقى حواف الدائرة بدقة الشاشة
        let screen = window?.screen.scale ?? UIScreen.main.scale
        let shown = window == nil ? 1 : convert(CGRect(x: 0, y: 0, width: 100, height: 100), to: nil).width / 100
        eraserRing.sharpen(zoom: shown, screen: screen)
        showRing(at: p)
        CATransaction.flush()
        eraseTo(p)
    }

    private func finishErase() {
        erasing = false
        lastErase = nil
        eraserRing.hide()
        CATransaction.flush()
        if eraseChanged { onErase?(drawing) }
        onEraseEnd?(true)
        staticView.layer.displayIfNeeded()
        onEnd?()
    }

    /// الدائرة عند آخر نقطة مُسحت، ونصف قطرها نصف قطر المسح نفسه.
    private func showRing() {
        guard erasing, let p = lastErase else { return }
        showRing(at: p)
    }

    private func showRing(at p: CGPoint) {
        eraserRing.show(at: p.applying(toLayer), radius: config.eraserRadius * k)
    }

    private func eraseTo(_ p: CGPoint) {
        let r = config.eraserRadius
        // نقاط بين الموضع السابق والحالي حتى لا تقفز الممحاة فوق خط رفيع
        var samples: [CGPoint] = [p]
        if let a = lastErase {
            let d = hypot(p.x - a.x, p.y - a.y)
            let n = min(60, Int(d / max(0.3, r * 0.5)))
            if n > 1 { samples = (1...n).map { i in CGPoint(x: a.x + (p.x - a.x) * CGFloat(i) / CGFloat(n), y: a.y + (p.y - a.y) * CGFloat(i) / CGFloat(n)) } }
        }
        lastErase = p
        for q in samples { onEraseAt?(q, r) }
        var cur = drawing.strokes
        var dirty = CGRect.null
        for q in samples {
            let touched = cur.filter { config.canErase($0) && InkErase.hits($0, at: q, radius: r) }
            guard !touched.isEmpty else { continue }
            let next = config.eraserMode == .area
                ? InkErase.area(cur, at: q, radius: r, canErase: config.canErase)
                : InkErase.whole(cur, at: q, radius: r, canErase: config.canErase)
            if let n = next {
                cur = n
                dirty = touched.reduce(dirty) { $0.union($1.renderBounds) }
            }
        }
        guard !dirty.isNull else { return }
        eraseChanged = true
        drawing.strokes = cur
        staticView.strokes = cur
        redraw(dirty)
    }
}

/// دائرة حدود الممحاة: خط داكن حوله هالة بيضاء، فتظهر على الورق الأبيض والداكن وفوق الحبر، في المظهرين.
final class EraserRing: CALayer {
    private let halo = CAShapeLayer()
    private let line = CAShapeLayer()
    private(set) var radius: CGFloat = 0

    override init() {
        super.init()
        zPosition = 50
        isHidden = true
        halo.fillColor = UIColor.white.withAlphaComponent(0.45).cgColor
        halo.strokeColor = UIColor.white.withAlphaComponent(0.9).cgColor
        line.fillColor = UIColor.clear.cgColor
        line.strokeColor = UIColor(argb: 0xFF4A5568).cgColor
        addSublayer(halo)
        addSublayer(line)
        sharpen(zoom: 1, screen: UIScreen.main.scale)
    }

    /// عرض الخط الداكن بنقاط الطبقة؛ حافته الخارجية هي حد المسح تمامًا.
    private var ink: CGFloat = 1.5

    /// حواف حادة بدقة الشاشة وعرض ثابت عليها. zoom = ما تُكبَّر به الطبقة حتى الشاشة.
    func sharpen(zoom: CGFloat, screen: CGFloat) {
        let z = zoom.isFinite && zoom > 0.05 ? min(zoom, 8) : 1
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        for l in [halo, line] { l.contentsScale = screen * max(1, z) }
        ink = 1.5 / z
        line.lineWidth = ink
        halo.lineWidth = 3.5 / z
        radius = 0
        CATransaction.commit()
    }

    /// نسخة العرض التي ينشئها النظام.
    override init(layer: Any) { super.init(layer: layer) }

    required init?(coder: NSCoder) { fatalError() }

    func show(at p: CGPoint, radius r: CGFloat) {
        guard p.x.isFinite, p.y.isFinite, r.isFinite, r > 0 else { return }
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        if abs(r - radius) > 0.01 {
            radius = r
            let e = max(r / 2, r - ink / 2)
            let c = CGPath(ellipseIn: CGRect(x: -e, y: -e, width: e * 2, height: e * 2), transform: nil)
            halo.path = c
            line.path = c
        }
        position = p
        isHidden = false
        CATransaction.commit()
    }

    func hide() {
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        isHidden = true
        CATransaction.commit()
    }
}

/// راحة اليد على الشاشة أثناء الكتابة بالقلم (PalmGuard في أندرويد): لا يفتح الضغط المطوّل نافذة دون قصد
/// ما دام القلم يكتب أو استُخدم في آخر ثانية ونصف، أو كانت اللمسة واسعة كراحة اليد.
enum PalmGuard {
    private(set) static var pencilDown = false
    private static var lastPencil: CFTimeInterval = 0

    static func pencil(down: Bool) {
        pencilDown = down
        lastPencil = CACurrentMediaTime()
    }

    static func notePencil() { lastPencil = CACurrentMediaTime() }

    static func pencilRecently(_ seconds: CFTimeInterval = 1.5) -> Bool {
        pencilDown || CACurrentMediaTime() - lastPencil < seconds
    }

    /// لمسة أعرض من 18 مم تقريبًا (نصف قطرها أكبر من 40 نقطة): راحة يد لا إصبع.
    static func palmLike(_ t: UITouch) -> Bool { t.majorRadius > 40 }
}
