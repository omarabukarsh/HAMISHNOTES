import UIKit
import UIKit.UIGestureRecognizerSubclass
import PDFKit
import SwiftUI

/// طبقة شفافة تحمل عناصر (نصوص، ملاحظات، إطار صورة): لا تأخذ اللمسة لنفسها أبدًا،
/// فتصل لمسة القلم أو الإصبع إلى طبقة الكتابة تحتها إلا إذا وقعت على عنصر.
final class PassThroughView: UIView {
    /// القلم يكتب فوق النصوص والملاحظات والصور (كما في أندرويد)؛ تُلمس هذه العناصر بالإصبع.
    var pencilPasses: () -> Bool = { true }

    override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? {
        if pencilPasses(), let ts = event?.allTouches, !ts.isEmpty, ts.allSatisfy({ $0.type == .pencil }) { return nil }
        let v = super.hitTest(point, with: event)
        return v === self ? nil : v
    }
}

/// يتابع حركة القلم دون أن يعترضها: هل بقي القلم ثابتًا لحظة قبل رفعه؟ («ارسم وأبقِ»)
/// ويبلّغ بموضعه (لدائرة الممحاة) وبثباته والقلم ما زال على الشاشة (لمعاينة الشكل المرتب مباشرة).
final class HoldTracker: UIGestureRecognizer {
    private(set) var held = false
    private var lastMove: CFTimeInterval = 0
    private var lastPt: CGPoint = .zero
    var fingerWrites = false
    /// القلم ثبت وهو على الشاشة: نقاط الخط حتى الآن. قائمة فارغة = تحرك من جديد.
    var onHold: (([CGPoint]) -> Void)?
    /// موضع القلم الآن؛ nil عند رفعه.
    var onTrack: ((CGPoint?) -> Void)?
    private var pts: [CGPoint] = []
    private var timer: Timer?
    private var tracking = false
    private var fired = false
    /// ظهر الشكل المرتب: الحركة بعده تغيّر حجمه ولا تلغيه.
    var locked = false

    private func arm() {
        timer?.invalidate()
        let t = Timer(timeInterval: 0.45, repeats: false) { [weak self] _ in
            guard let self = self, self.tracking else { return }
            self.fired = true
            self.onHold?(self.pts)
        }
        RunLoop.main.add(t, forMode: .common)
        timer = t
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
        held = false
        lastMove = CACurrentMediaTime()
        lastPt = touches.first?.location(in: view) ?? .zero
        guard let t = touches.first, t.type == .pencil || fingerWrites, (event.allTouches?.count ?? 1) == 1 else { tracking = false; return }
        tracking = true
        fired = false
        locked = false
        pts = [lastPt]
        onTrack?(lastPt)
        arm()
    }
    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent) {
        guard let p = touches.first?.location(in: view) else { return }
        if tracking { pts.append(p); onTrack?(p) }
        if locked { return }
        if hypot(p.x - lastPt.x, p.y - lastPt.y) > 6 {
            lastMove = CACurrentMediaTime(); lastPt = p
            if tracking {
                if fired { fired = false; onHold?([]) }
                arm()
            }
        }
    }
    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) {
        held = CACurrentMediaTime() - lastMove >= 0.45
        stop()
        state = .failed
    }
    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent) { held = false; stop(); onHold?([]); state = .failed }
    private func stop() {
        timer?.invalidate(); timer = nil
        if tracking { onTrack?(nil) }
        tracking = false
    }
    override func reset() { }
    /// يصلح سواء وصل رفع القلم إلى هنا قبل حفظ الخط أو بعده.
    var heldNow: Bool { held || (lastMove > 0 && CACurrentMediaTime() - lastMove >= 0.45) }
    func consume() { held = false; lastMove = 0 }
}

/// طبقة فوق كل صفحة: التمييز، الصور، الكتابة بالقلم، النصوص، الملاحظات اللاصقة، الليزر، والأشكال.
/// كل الإحداثيات المحفوظة بنقاط الصفحة (الأصل أعلى اليسار)؛ k = نسبة عرض الطبقة إلى عرض الصفحة.
final class PageOverlayView: UIView, UIGestureRecognizerDelegate {
    let pageId: String
    weak var session: DocSession?
    weak var pdfView: PDFView?
    weak var page: PDFPage?
    let pageSize: CGSize

    let canvas = InkCanvas()
    private let hold = HoldTracker()
    private let marksView = MarksView()
    private let imagesLayer = UIView()
    /// علامات التسجيل بجانب ما كُتب أثناءه (تحت الكتابة).
    private let audioMarks: AudioMarksView
    private let topLayer = PassThroughView()
    /// لقطات العرض: أثر ليزر بنقاط الصفحة.
    func demoLaser(_ pts: [CGPoint]) {
        laser.isHidden = false
        laser.demoTrail(pts.map { CGPoint(x: $0.x * k, y: $0.y * k) })
    }
    /// لقطات العرض: رسم باليد (بنقاط الصفحة) والقلم ثابت في آخره.
    static let demoHold = Notification.Name("hamish.demoHold")
    @objc private func onDemoHold(_ n: Notification) {
        guard n.object as? String == pageId, let pts = n.userInfo?["pts"] as? [CGPoint] else { return }
        if let lift = n.userInfo?["rub"] as? Bool { canvas.demoStroke(pts.map { ($0, 0.5) }, lift: lift); return }
        showHoldPreview(pts)
    }
    private let laser = LaserView()
    private let shapes = ShapeCaptureView()
    private let lasso = LassoView()
    /// الأشرطة اللاصقة فوق الكتابة والملاحظات (Tape.swift).
    private let tapeView = TapeView()
    private let searchLayer = CAShapeLayer()
    private let searchCurrent = CAShapeLayer()
    private let insertLayer = CAShapeLayer()
    private var selectionFrame: ImageSelectionView?
    private var inlineView: InlineTextView?
    private let heldAngles = JointOverlay()
    private let holdPreview = CAShapeLayer()
    private let holdFill = CAShapeLayer()
    private let eraserCursor = CAShapeLayer()
    private let dropLayer = CAShapeLayer()
    private let wordSelLayer = CAShapeLayer()
    /// تظليل تحديد نص الكتاب (نرسمه بأنفسنا فلا نعتمد على رسم PDFKit له).
    private let textSelLayer = CAShapeLayer()
    private let ribbon = UIImageView()
    private let pageNo = UILabel()
    private var miniBar: InlineMiniBar?
    private var noteEditor: NoteTextEditor?
    /// مضلع ملء الشكل المرتب الأخير (ارسم وأبقِ مع الملء)، بإحداثيات الكانفاس.
    private var pendingFill: [CGPoint]?
    /// «ارسم وأبقِ» والقلم ما زال على الشاشة: الشكل كما تُعرّف عليه وموضع القلم حينها، والشكل بحجمه الآن.
    private var held: (shape: [[CGPoint]], from: CGPoint, moved: Bool)?
    private var heldShape: [[CGPoint]]?
    private var lastTouchType: UITouch.TouchType = .direct
    private var k: CGFloat = 1
    /// كل ما فوق الصفحة داخل هذه الحاوية: حجمها بنقاط الشاشة الفعلية (حجم الصفحة × نسبة العرض)،
    /// وتُصغَّر بعكس تكبير عارض PDF، فيُرسم الحبر والنص والتمييز بدقة الشاشة (كما في أندرويد)
    /// بدل رسمها بحجم الصفحة الصغير ثم تكبيرها.
    private let content = UIView()
    /// نسبة نقاط الشاشة إلى نقاط الطبقة التي رُسم بها المحتوى الآن.
    private var renderS: CGFloat = 1

    init(pageId: String, session: DocSession, pdfView: PDFView, page: PDFPage, size: CGSize) {
        self.pageId = pageId
        self.session = session
        self.pdfView = pdfView
        self.page = page
        self.pageSize = size
        audioMarks = AudioMarksView(pageId: pageId, session: session, page: page, size: size)
        super.init(frame: CGRect(origin: .zero, size: size))
        backgroundColor = .clear
        isOpaque = false
        clipsToBounds = true
        content.backgroundColor = .clear
        addSubview(content)
        renderS = PageOverlayView.clampScale(pdfView.scaleFactor, size: size, screen: UIScreen.main.scale)

        marksView.isUserInteractionEnabled = false
        marksView.backgroundColor = .clear
        content.addSubview(marksView)
        imagesLayer.isUserInteractionEnabled = false
        content.addSubview(imagesLayer)
        content.addSubview(audioMarks)

        canvas.pageW = size.width
        canvas.onBegin = { [weak self] in self?.inkBegan() }
        canvas.onEnd = { [weak self] in self?.inkEnded() }
        canvas.onStroke = { [weak self] st in self?.newStroke(st) }
        canvas.rubSource = { [weak self] p in self?.rubSource(p) }
        canvas.onRub = { [weak self] r in self?.rubbed(r) }
        canvas.onErase = { [weak self] d in self?.erased(d) }
        canvas.onEraseAt = { [weak self] p, r in self?.eraseMarks(at: p, radius: r) }
        canvas.onEraseEnd = { [weak self] ok in self?.finishMarkErase(commit: ok) }
        // إعدادات القلم تُقرأ عند كل خط: أي تغيير في لوحة القلم يسري فورًا
        canvas.configProvider = { [weak self] in PageOverlayView.inkConfig(k: self?.k ?? 1) }
        // نقرة القلم تضع ملاحظة أو نصًا أو ملصقًا ولا تُرسم نقطة
        canvas.tapBelongsElsewhere = { [weak session] in
            let c = AppController.shared
            guard let s = session else { return false }
            return c.textActive || c.stickyActive || s.pendingPlace != nil || s.pastingNote || s.zoomBox != nil
        }
        // إصبع يكتب ونزل على علامة تسجيل: يشغّلها ولا يرسم نقطة فوقها
        canvas.fingerBelongsElsewhere = { [weak self] p in self?.audioMark(at: p) != nil }
        // إفلات ملصق أو صورة من الدرج على الصفحة نفسها (فلا يعترضه عارض PDF)
        addInteraction(UIDropInteraction(delegate: self))
        hold.cancelsTouchesInView = false
        hold.delaysTouchesBegan = false
        hold.delaysTouchesEnded = false
        hold.delegate = self
        canvas.addGestureRecognizer(hold)
        content.addSubview(canvas)

        topLayer.backgroundColor = .clear
        // القلم يكتب فوق النصوص والملاحظات والصور مع أدوات الكتابة؛ مع التحديد وأدوات الإدراج يلمس العناصر
        topLayer.pencilPasses = { [weak self] in !AppController.shared.lassoActive && !(self?.insertOn ?? false) }
        hold.onHold = { [weak self] pts in self?.showHoldPreview(pts) }
        hold.onTrack = { [weak self] p in self?.showEraserCursor(p); self?.resizeHeld(p); self?.trackTapeErase(p) }
        content.addSubview(topLayer)
        tapeView.pageW = size.width
        tapeView.onTape = { [weak self] pts, w in
            guard let self = self, let s = self.session else { return }
            s.addTape(Tape(page: self.pageId, pts: pts, width: w, color: AppController.shared.tapeColor, style: AppController.shared.tapeStyle))
        }
        content.addSubview(tapeView)

        laser.isHidden = true
        content.addSubview(laser)
        searchLayer.fillColor = UIColor(argb: 0xFFFFEB3B).withAlphaComponent(0.45).cgColor
        searchCurrent.fillColor = UIColor(argb: 0xFFFFAB40).withAlphaComponent(0.55).cgColor
        marksView.layer.addSublayer(searchLayer)
        marksView.layer.addSublayer(searchCurrent)
        insertLayer.fillColor = UIColor(Palette.gold).withAlphaComponent(0.08).cgColor
        insertLayer.strokeColor = UIColor(Palette.goldDeep).cgColor
        insertLayer.lineWidth = 1.5
        insertLayer.lineDashPattern = [6, 5]
        marksView.layer.addSublayer(insertLayer)
        lasso.isHidden = true
        lasso.session = session
        lasso.pageId = pageId
        content.addSubview(lasso)
        shapes.isHidden = true
        shapes.onShape = { [weak self] strokes in self?.commitShape(strokes) }
        // إعدادات الشكل (اللون، السماكة، الملء وشفافيته، الرؤوس، النمط) تُقرأ عند بدء كل شكل: تسري فورًا
        shapes.onBegin = { [weak self] in self?.configureShapes() }
        shapes.strokes = { [weak self] in self?.canvas.drawing.strokes ?? [] }
        shapes.darkPaper = { [weak self] in
            guard let self, let src = self.session?.data.pages.first(where: { $0.id == self.pageId })?.src, src.hasPrefix("blank:") else { return false }
            return ColorMath.luminance(Templates.parse(src).1) < 0.3
        }
        shapes.onDrag = { [weak self] ids in self?.canvas.hideStrokes(ids) }
        shapes.onMove = { [weak self] id, a, b in self?.moveJoint(id, a, b) }
        NotificationCenter.default.addObserver(self, selector: #selector(onDemoHold(_:)), name: PageOverlayView.demoHold, object: nil)
        shapes.onArrow = { [weak self] old, strokes in self?.replaceArrow(old, strokes) }
        content.addSubview(shapes)
        // زوايا الشكل المرتّب من رسم القلم، والقلم ما زال على الشاشة
        heldAngles.frame = content.bounds
        heldAngles.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        heldAngles.layer.zPosition = 51
        content.addSubview(heldAngles)


        // ضغط مطوّل بالإصبع على نص الكتاب: تحديده (ثم السحب يمدّه)
        let press = UILongPressGestureRecognizer(target: self, action: #selector(onPress(_:)))
        press.minimumPressDuration = 0.45
        press.allowedTouchTypes = [NSNumber(value: UITouch.TouchType.direct.rawValue)]
        press.delegate = self
        addGestureRecognizer(press)
        pressRecognizer = press

        // مقبضا تحديد النص: سحب أحدهما يوسّع التحديد أو يقلّصه من طرفه (لا يتحرك شيء آخر)
        let knob = KnobPan(target: self, action: #selector(onKnob(_:)))
        knob.hit = { [weak self] p in self?.knobHit(p) }
        addGestureRecognizer(knob)
        press.require(toFail: knob)
        knobRecognizer = knob

        let tap = UITapGestureRecognizer(target: self, action: #selector(onTap(_:)))
        tap.delegate = self
        tap.cancelsTouchesInView = false
        addGestureRecognizer(tap)
        if let kn = knobRecognizer { tap.require(toFail: kn) }

        // نقرة بإصبعين للتراجع، وبثلاثة للإعادة
        let two = UITapGestureRecognizer(target: self, action: #selector(onUndoTap))
        two.numberOfTouchesRequired = 2
        two.delegate = self
        addGestureRecognizer(two)
        let three = UITapGestureRecognizer(target: self, action: #selector(onRedoTap))
        three.numberOfTouchesRequired = 3
        three.delegate = self
        addGestureRecognizer(three)

        // شريط العلامة الذهبي ورقم الصفحة (كما في أندرويد)، تحت الكتابة
        ribbon.image = UIImage(named: "ph_bookmark_fill")?.withRenderingMode(.alwaysTemplate)
        ribbon.tintColor = UIColor(Palette.gold)
        ribbon.contentMode = .scaleAspectFit
        ribbon.isHidden = true
        marksView.addSubview(ribbon)
        pageNo.font = Fonts.ui(11)
        pageNo.textColor = UIColor(Palette.textSecondary).withAlphaComponent(0.7)
        marksView.addSubview(pageNo)
        wordSelLayer.fillColor = UIColor(Palette.navy).withAlphaComponent(0.25).cgColor
        marksView.layer.addSublayer(wordSelLayer)
        textSelLayer.fillColor = UIColor(Palette.navy).withAlphaComponent(0.28).cgColor
        marksView.layer.addSublayer(textSelLayer)
        knobLayer.fillColor = UIColor(Dlg.primary).cgColor
        knobLayer.strokeColor = UIColor(Dlg.primary).cgColor
        marksView.layer.addSublayer(knobLayer)
        // معاينة الشكل المرتب والقلم ما زال على الشاشة، ودائرة الممحاة، وإطار الإفلات
        for l in [holdFill, holdPreview, eraserCursor, dropLayer] {
            l.zPosition = 50
            content.layer.addSublayer(l)
        }
        holdPreview.fillColor = UIColor.clear.cgColor
        holdPreview.lineCap = .round
        holdPreview.lineJoin = .round
        eraserCursor.fillColor = UIColor.white.withAlphaComponent(0.35).cgColor
        eraserCursor.strokeColor = UIColor(Palette.textSecondary).cgColor
        eraserCursor.lineWidth = 1.2
        dropLayer.fillColor = UIColor.clear.cgColor
        dropLayer.strokeColor = UIColor(argb: 0xFF2E7D32).cgColor
        dropLayer.lineWidth = 4

        layoutContent()
        // أثناء التمرير لا نقرأ الحبر ولا نرسمه: يُرسم بعد أن يتوقف التمرير (loadInkIfPending)
        if PageOverlayView.scrollBusy { inkPending = true } else { setDrawing(session.drawing(for: pageId)) }
        applyTool()
        reloadItems()
    }

    required init?(coder: NSCoder) { fatalError() }

    /// إطار أخضر على الصفحة التي سيُفلت فوقها عنصر من الدرج.
    func setDropHighlight(_ on: Bool) {
        dropLayer.path = on ? UIBezierPath(rect: content.bounds.insetBy(dx: 2, dy: 2)).cgPath : nil
    }

    /// القلم ثبت وهو على الشاشة: يظهر الشكل المرتب فورًا (ويُملأ إن كان الملء مفعّلًا)، ويُثبَّت عند رفع القلم.
    private func showHoldPreview(_ pts: [CGPoint]) {
        let c = AppController.shared
        guard pts.count > 3, c.drawAndHold, !canvas.rubbing, c.tool.isPen, !c.shapeActive, !c.lassoActive, !canvas.isHidden, canvas.isUserInteractionEnabled,
              let r = ShapeRecognizer.recognize(pts, pageW: pageSize.width * k), let at = pts.last else {
            dropHeld()
            return
        }
        // الشكل ظهر والقلم ما زال على الشاشة: تحريكه الآن يغيّر الحجم، والخط المرسوم باليد يختفي
        held = (r, at, false)
        heldShape = r
        hold.locked = true
        canvas.frozen = true
        drawHeld(r)
    }

    /// تحريك القلم بعد ظهور الشكل: المغلق يكبر أو يصغر حول مركزه، والخط يتبع القلم.
    private func resizeHeld(_ p: CGPoint?) {
        guard let p = p, var h = held else { return }
        if !h.moved {
            guard hypot(p.x - h.from.x, p.y - h.from.y) > 8 else { return }
            h.moved = true
            held = h
        }
        let r = HoldResize.apply(h.shape, from: h.from, to: p, W: pageSize.width * k)
        heldShape = r
        drawHeld(r)
    }

    private func dropHeld() {
        held = nil
        heldShape = nil
        hold.locked = false
        canvas.frozen = false
        holdPreview.path = nil
        holdFill.path = nil
        heldAngles.show([], angles: .none)
    }

    private func drawHeld(_ r: [[CGPoint]]) {
        let c = AppController.shared
        let p = UIBezierPath()
        for path in r {
            guard let f = path.first else { continue }
            p.move(to: f)
            for q in path.dropFirst() { p.addLine(to: q) }
        }
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        holdPreview.strokeColor = UIColor(argb: c.colorFor(c.tool)).cgColor
        holdPreview.lineWidth = max(1, Sizes.width(c.tool, c.sizeFor(c.tool)) * k)
        holdPreview.path = p.cgPath
        heldAngles.darkPaper = shapes.darkPaper()
        heldAngles.show([], r.count == 1 ? r.compactMap { $0.first == $0.last ? Poly.of($0) : nil } : [], angles: .all)
        if c.shapeFill, let poly = PageOverlayView.closedPolygon(r) {
            let fp = UIBezierPath()
            fp.move(to: poly[0])
            for q in poly.dropFirst() { fp.addLine(to: q) }
            fp.close()
            holdFill.fillColor = UIColor(argb: c.colorFor(c.tool)).withAlphaComponent(CGFloat(c.shapeFillAlpha)).cgColor
            holdFill.path = fp.cgPath
        } else {
            holdFill.path = nil
        }
        CATransaction.commit()
    }

    /// الشكل مغلق (بدايته عند نهايته)؟ يعيد مضلعه.
    static func closedPolygon(_ paths: [[CGPoint]]) -> [CGPoint]? {
        guard paths.count == 1, let p = paths.first, p.count > 3, let a = p.first, let b = p.last else { return nil }
        let xs = p.map { $0.x }, ys = p.map { $0.y }
        let diag = hypot((xs.max() ?? 0) - (xs.min() ?? 0), (ys.max() ?? 0) - (ys.min() ?? 0))
        return hypot(a.x - b.x, a.y - b.y) <= max(2, diag * 0.05) ? p : nil
    }

    /// دائرة الممحاة أُلغيت (لا مؤشر يتبع القلم): تبقى الدالة فارغة كي لا يتغير غيرها.
    private func showEraserCursor(_ p: CGPoint?) {
        eraserCursor.path = nil
    }

    /// الممحاة على الأشرطة اللاصقة: الشريط الذي تلمسه يختفي، ويُزال عند رفع القلم (خطوة تراجع واحدة).
    private func trackTapeErase(_ p: CGPoint?) {
        let c = AppController.shared
        guard let p = p else {
            if !tapeView.erasing.isEmpty {
                let ids = tapeView.erasing
                tapeView.erasing = []
                session?.removeTapes(ids)
                tapeView.setNeedsDisplay()
            }
            return
        }
        guard c.tool == .eraser, !c.lassoActive, !c.tapeActive, canvas.isUserInteractionEnabled, !tapeView.tapes.isEmpty else { return }
        let pp = CGPoint(x: p.x / max(0.01, k), y: p.y / max(0.01, k))
        let r = c.eraserMode == .stroke ? 9 / max(0.01, k) : max(1, Sizes.width(.eraser, c.sizeFor(.eraser)) / 2)
        var changed = false
        for t in tapeView.tapes where !tapeView.erasing.contains(t.id) && t.hits(pp, slack: r) {
            tapeView.erasing.insert(t.id)
            changed = true
        }
        if changed { tapeView.setNeedsDisplay() }
    }

    /// حد أعلى لنسبة الرسم حتى لا تكبر مساحة الحبر عن الذاكرة المعقولة (نحو 20 مليون بكسل للصفحة).
    static func clampScale(_ eff: CGFloat, size: CGSize, screen: CGFloat) -> CGFloat {
        let cap = sqrt(20_000_000 / max(1, size.width * size.height * screen * screen))
        guard eff.isFinite, eff > 0 else { return 1 }
        return max(0.25, min(eff, cap))
    }

    /// يضبط الحاوية: حجمها بنقاط الشاشة، ومصغّرة بعكس تكبير العارض. يعيد true إن تغيّرت نسبة الرسم.
    @discardableResult
    private func layoutContent() -> Bool {
        let s = renderS
        let size = CGSize(width: bounds.width * s, height: bounds.height * s)
        content.transform = .identity
        content.bounds = CGRect(origin: .zero, size: size)
        content.center = CGPoint(x: bounds.midX, y: bounds.midY)
        content.transform = CGAffineTransform(scaleX: 1 / s, y: 1 / s)
        for v in [marksView, imagesLayer, audioMarks, canvas, topLayer, tapeView, laser, shapes, lasso] as [UIView] { v.frame = content.bounds }
        // الليزر أثر عابر: دقة محدودة تكفيه
        laser.contentScaleFactor = min(UIScreen.main.scale, 2400 / max(1, max(size.width, size.height)))
        audioMarks.setPageWidth(size.width)
        let nk = size.width / max(1, pageSize.width)
        guard abs(nk - k) > 0.0001 else { return false }
        k = nk
        return true
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        if layoutContent() {
            // الحبر محفوظ بنقاط الصفحة (متجهات): يُعاد رسمه بالنسبة الجديدة من الأصل، لا بتكبير المرسوم
            if let s = session, !inkPending { setDrawing(s.drawing(for: pageId)) }
            applyTool()
            reloadItems()
            showTextSel()
        }
        marksView.k = k * pageSize.width
        marksView.pk = k
        marksView.rebuild()
        lasso.k = k
        lasso.refresh()
        searchLayer.frame = marksView.bounds
        searchCurrent.frame = marksView.bounds
        if !lastHits.isEmpty { showSearch(lastHits, current: lastHitIndex) }
        showInsert()
        showWordSel()
        layoutBadges()
    }

    private var lastHits: [SearchHit] = []
    private var lastHitIndex = 0

    /// نتائج البحث في خط اليد والصفحات المقروءة لهذه الصفحة.
    func showSearch(_ hits: [SearchHit], current: Int) {
        lastHits = hits
        lastHitIndex = current
        guard let idx = session?.index(of: pageId) else { return }
        let all = UIBezierPath(), cur = UIBezierPath()
        for (i, h) in hits.enumerated() where h.page == idx {
            guard let r = h.rect else { continue }
            let rr = CGRect(x: r.minX * k, y: r.minY * k, width: r.width * k, height: r.height * k)
            (i == current ? cur : all).append(UIBezierPath(roundedRect: rr, cornerRadius: rr.height * 0.25))
        }
        searchLayer.path = all.cgPath
        searchCurrent.path = cur.cgPath
    }

    /// مربع الإضافة المنقط (بعد ∧).
    func showInsert() {
        insertLayer.frame = marksView.bounds
        if let it = AutoFont.shared.insertTarget, it.pageId == pageId, it.docId == session?.id {
            let r = it.area
            insertLayer.path = UIBezierPath(roundedRect: CGRect(x: r.minX * k, y: r.minY * k, width: r.width * k, height: r.height * k), cornerRadius: 10).cgPath
        } else {
            insertLayer.path = nil
        }
    }

    func refreshLasso() {
        lasso.k = k
        lasso.refresh()
    }

    func gestureRecognizer(_ g: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { true }

    func gestureRecognizer(_ g: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
        if touch.view is UIControl { return false }
        // الضغط المطوّل على الصفحة: لا يبدأ من راحة اليد أثناء الكتابة بالقلم
        if g === pressRecognizer && (PalmGuard.pencilRecently() || PalmGuard.palmLike(touch)) { return false }
        if let t = g as? UITapGestureRecognizer, t.numberOfTouchesRequired == 1 { lastTouchType = touch.type }
        if g.numberOfTouches > 1 || (g as? UITapGestureRecognizer)?.numberOfTouchesRequired ?? 1 > 1 {
            return AppController.shared.fingerUndo && touch.type == .direct
        }
        return true
    }

    // ======================================================== الأداة

    /// أداة إدراج من القسم الأوسط نشطة (درج الصور أو الملصقات، النص، الملاحظة).
    var insertOn: Bool {
        let c = AppController.shared
        return c.textActive || c.stickyActive || session?.trayMode != nil || c.trayShown || session?.pendingPlace != nil
    }

    /// يطبّق الأداة المختارة على الكانفاس.
    func applyTool() {
        let c = AppController.shared
        let finger = c.fingerWrites
        canvas.fingerWrites = finger
        hold.fingerWrites = finger
        if c.tool != .eraser { eraserCursor.path = nil }
        laser.fingerWrites = finger
        shapes.fingerWrites = finger
        // وضع القراءة فقط: لا أداة تلتقط القلم، فيمرّر الصفحة كالإصبع
        let laserOn = c.tool == .laser && !c.lassoActive && !c.readOnly
        let shapeOn = c.shapeActive && !c.lassoActive && c.tool.isWriting && !c.readOnly
        let tapeOn = c.tapeActive && !c.lassoActive && !c.readOnly
        tapeView.capturing = tapeOn
        tapeView.fingerWrites = finger
        laser.isHidden = !laserOn
        laser.color = UIColor(argb: c.colorFor(.laser))
        laser.width = Sizes.width(.laser, c.sizeFor(.laser)) * k
        laser.mode = c.laserMode
        shapes.isHidden = !shapeOn
        shapes.pageK = k
        if shapeOn { shapes.kind = c.shapeKind; shapes.showAngles = c.shapeAngles; shapes.showJoints() }
        canvas.isUserInteractionEnabled = !laserOn && !shapeOn && !tapeOn && !c.readOnly
        // أداة من القسم الأوسط (الدرج، النص، الملاحظة) نشطة: القلم لا يكتب، ونقرته تذهب لها
        canvas.writingEnabled = canvas.isUserInteractionEnabled && !c.lassoActive && !insertOn

        lasso.isHidden = !c.lassoActive
        lasso.fingerWrites = finger
        lasso.rect = c.lassoRect
        lasso.k = k
        if c.lassoActive {
            canvas.isUserInteractionEnabled = false
            lasso.refresh()
            return
        }
        canvas.config = PageOverlayView.inkConfig(k: k)
        if shapeOn { configureShapes() }
    }

    /// إعدادات الكتابة للأداة المختارة. k = نسبة نقاط الطبقة إلى نقاط الصفحة (لحجم الممحاة على الشاشة).
    static func inkConfig(k: CGFloat) -> InkToolConfig {
        let c = AppController.shared
        var cfg = InkToolConfig()
        cfg.tool = c.tool
        cfg.color = c.colorFor(c.tool) | 0xFF000000
        cfg.width = Sizes.width(c.tool, c.sizeFor(c.tool))
        cfg.style = c.tool.isPen ? c.penStyle : .solid
        cfg.eraserMode = c.eraserMode
        // «الخط كاملًا»: دائرة صغيرة ثابتة على الشاشة؛ «الجزء الملموس»: بحجم الممحاة المختار
        cfg.eraserRadius = c.eraserMode == .stroke ? 9 / max(0.01, k) : max(1, Sizes.width(.eraser, c.sizeFor(.eraser)) / 2)
        cfg.pressure = c.penPressure
        cfg.sharpness = c.penSharpness
        cfg.stabilize = c.tool == .highlighter ? c.hlStabilize : c.penStabilize
        cfg.straight = c.hlStraight
        cfg.canErase = { c.canErase($0) }
        return cfg
    }

    private func configureShapes() {
        let c = AppController.shared
        shapes.ink = shapeInk()
        shapes.kind = c.shapeKind
        shapes.style = c.shapeStyle
        shapes.rounded = c.shapeRounded
        shapes.arrowStart = c.arrowStart
        shapes.arrowEnd = c.arrowEnd
        shapes.track = c.arrowTrack
        shapes.fill = c.shapeFill
        shapes.fillAlpha = CGFloat(c.shapeFillAlpha)
    }

    private func shapeInk() -> (UInt32, CGFloat) {
        let c = AppController.shared
        return (c.shapeColor | 0xFF000000, Sizes.width(.ballpoint, c.shapeSize) * k)
    }

    // ======================================================== الحبر

    func setDrawing(_ d: InkDrawing) {
        inkPending = false
        canvas.k = k
        canvas.setDrawing(d)
        if !shapes.isHidden { shapes.showJoints() }
        audioMarks.schedule()
    }

    /// التمرير جارٍ الآن في أي قارئ: الصفحات الجديدة تؤجّل رسم حبرها.
    static var scrollBusy = false
    private var inkPending = false

    func loadInkIfPending() {
        guard inkPending, let s = session else { return }
        setDrawing(s.drawing(for: pageId))
    }

    /// أول لمسة على صفحة لم يُرسم حبرها بعد: يُحمَّل قبل أن تبدأ الكتابة (حتى لا يُحفظ حبر ناقص).
    override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? {
        loadInkIfPending()
        return super.hitTest(point, with: event)
    }

    private func inkBegan() {
        AppController.shared.noteInteraction()
        PageReader.noteTouch()
        AutoFont.shared.penDown()
        // لمس الصفحة للكتابة يغلق لوحة خيارات الصفحة
        if session?.pageMenuOpen == true { session?.pageMenuOpen = false }
    }

    private func inkEnded() {
        AutoFont.shared.penUp()
        dropHeld()
        eraserCursor.path = nil
        // الرجوع إلى القلم تلقائيًا بعد المسح
        let c = AppController.shared
        if c.tool == .eraser && c.autoDeselect {
            DispatchQueue.main.async { c.selectTool(c.lastWriting == .eraser ? c.lastPen : c.lastWriting) }
        }
    }

    /// انتهى مسح: الحبر الجديد خطوة تراجع واحدة، ونص الحروف الممسوحة كلها يُحذف.
    private func erased(_ d: InkDrawing) {
        guard let s = session else { return }
        s.inkChanged(pageId, d)
        audioMarks.schedule()
        if s.pruneFills(pageId) { reloadMarks() }
    }

    /// الملاحظة اللاصقة التي تُفرك كتابتها الآن.
    private var rubNote: String?

    /// ما تمسحه الخربشة: حبر الصفحة، أو كتابة الملاحظة اللاصقة التي بدأ القلم فوقها.
    private func rubSource(_ p: CGPoint) -> (inks: [InkStroke], page: Bool)? {
        let c = AppController.shared
        rubNote = nil
        guard c.rubErase, !c.shapeActive, let s = session else { return nil }
        if let n = s.data.notes.last(where: { $0.page == pageId && !$0.collapsed && CGRect(x: $0.x, y: $0.y, width: $0.w, height: $0.h).contains(p) }),
           let ink = n.ink.flatMap({ InkDrawing.load($0) }), !ink.strokes.isEmpty {
            rubNote = n.id
            return (ink.strokes.map { $0.transformed(CGAffineTransform(translationX: n.x, y: n.y)) }, false)
        }
        return (canvas.drawing.strokes, true)
    }

    /// خربشة غطّت كتابة: تُمسح خطوةً واحدة في التراجع، ولا يبقى خط الخربشة.
    private func rubbed(_ r: RubErase) {
        hold.consume()
        dropHeld()
        guard let s = session else { return }
        let left = r.result(area: AppController.shared.eraserMode == .area)
        if let id = rubNote {
            guard var n = s.data.notes.first(where: { $0.id == id }) else { return }
            n.ink = left.isEmpty ? nil : InkDrawing(strokes: left.map { $0.transformed(CGAffineTransform(translationX: -n.x, y: -n.y)) }).dataRepresentation()
            s.upsertNote(n)
            return
        }
        let d = InkDrawing(strokes: left)
        canvas.setDrawing(d)
        erased(d)
    }

    /// خط جديد اكتمل (بنقاط الصفحة).
    private func newStroke(_ st: InkStroke) {
        guard let s = session else { return }
        let app = AppController.shared
        // هايلايتر بالتقاط النص: يصير تمييزًا على الكلمات تحته
        if st.tool == .highlighter, !app.shapeActive, handleHighlight(st) { return }
        var add = [st]
        var shape = false
        if st.tool.isPen, !app.shapeActive, let made = restyle(st) {
            add = made
            shape = true
        }
        hold.consume()
        dropHeld()
        if !shape && st.tool.isPen {
            // ∧ على نص متحوّل = مكان إضافة: الخط لا يُحفظ
            if AutoFont.shared.gesture(s, pageId: pageId, stroke: st) { return }
            // الكتابة بالقلم على ملاحظة لاصقة تصير جزءًا منها (تتحرك معها)
            let b = st.renderBounds
            if let n = s.data.notes.last(where: { $0.page == pageId && !$0.collapsed && CGRect(x: $0.x, y: $0.y, width: $0.w, height: $0.h).insetBy(dx: -2, dy: -2).contains(b) }) {
                var ink = n.ink.flatMap { InkDrawing.load($0) } ?? InkDrawing()
                ink.strokes.append(st.transformed(CGAffineTransform(translationX: -n.x, y: -n.y)))
                var m = n
                m.ink = ink.dataRepresentation()
                s.upsertNote(m)
                return
            }
        }
        canvas.append(add)
        s.inkChanged(pageId, canvas.drawing)
        audioMarks.schedule()
        if !shape && st.tool.isPen { AutoFont.shared.onStroke(s, pageId: pageId, stroke: st) }
    }

    /// «ارسم وأبقِ»: القلم ثبت لحظة قبل رفعه والخط يشبه شكلًا، فيصير شكلًا مرتبًا (ويُملأ إن كان الملء مفعّلًا).
    private func restyle(_ st: InkStroke) -> [InkStroke]? {
        let c = AppController.shared
        let r: [[CGPoint]]
        if c.drawAndHold, let h = heldShape {
            r = h.map { $0.map { CGPoint(x: $0.x / k, y: $0.y / k) } }
        } else {
            let raw = canvas.lastRaw.count > 3 ? canvas.lastRaw : st.pts.map { $0.cg }
            guard c.drawAndHold, hold.heldNow, raw.count > 3,
                  let made = ShapeRecognizer.recognize(raw, pageW: pageSize.width) else { return nil }
            r = made
        }
        let fillPoly = c.shapeFill ? PageOverlayView.closedPolygon(r) : nil
        return r.map { path in
            var s = InkStroke(points: path, color: st.color, width: st.width, tool: st.tool, t: st.t, style: st.style, shape: true)
            // الشكل المغلق: آخر نقطة هي الأولى تمامًا (زاوية حادة، وملء إن كان مفعّلًا)
            if fillPoly != nil, s.pts.count > 3, let a = s.pts.first {
                s.pts[s.pts.count - 1] = a
                s.shapeFill = true
                s.fillAlpha = CGFloat(c.shapeFillAlpha)
            }
            return s
        }
    }

    private func commitShape(_ strokes: [InkStroke]) {
        guard let s = session, !strokes.isEmpty else { return }
        let page = strokes.map { $0.transformed(CGAffineTransform(scaleX: 1 / k, y: 1 / k)) }
        canvas.append(page)
        s.inkChanged(pageId, canvas.drawing)
    }

    /// سُحب طرف خط متصل: يتحرك مكانه في الحبر نفسه، خطوةً واحدة في التراجع.
    private func moveJoint(_ id: Int, _ a: CGPoint, _ b: CGPoint) {
        guard let s = session, canvas.drawing.strokes.indices.contains(id) else { return }
        var d = canvas.drawing
        d.strokes[id].pts = [InkPt(a.x / k, a.y / k, 0.5), InkPt(b.x / k, b.y / k, 0.5)]
        canvas.setDrawing(d)
        s.inkChanged(pageId, d)
    }

    /// سُحب طرف سهم: يُعاد رسمه مكانه في الحبر، خطوةً واحدة في التراجع.
    private func replaceArrow(_ old: ArrowInk, _ strokes: [InkStroke]) {
        guard let s = session, !strokes.isEmpty, canvas.drawing.strokes.indices.contains(old.ids.max() ?? -1) else { return }
        var d = canvas.drawing
        let at = old.body - old.ids.filter { $0 < old.body }.count
        d.strokes = d.strokes.enumerated().filter { !old.ids.contains($0.offset) }.map { $0.element }
        d.strokes.insert(contentsOf: strokes.map { $0.transformed(CGAffineTransform(scaleX: 1 / k, y: 1 / k)) }, at: at)
        canvas.setDrawing(d)
        s.inkChanged(pageId, d)
    }

    // ======================================================== التمييز والتقاط النص

    /// نقطة من الطبقة إلى إحداثيات PDF.
    private func toPdf(_ p: CGPoint) -> CGPoint? {
        guard let v = pdfView, let page = page else { return nil }
        return v.convert(content.convert(p, to: v), to: page)
    }

    /// مستطيل PDF إلى إحداثيات الصفحة المحفوظة.
    private func fromPdf(_ r: CGRect) -> CGRect? {
        guard let v = pdfView, let page = page else { return nil }
        let vr = content.convert(v.convert(r, from: page), from: v)
        return CGRect(x: vr.minX / k, y: vr.minY / k, width: vr.width / k, height: vr.height / k)
    }

    /// خط هايلايتر جديد: مع «التقاط النص» يُستبدل بتمييز على الكلمات تحته ويُضاف نصه إلى الملخص
    /// (نفس snapHighlight في أندرويد). دونه يبقى رسمًا حرًا ولا يدخل الملخص.
    private func handleHighlight(_ stroke: InkStroke) -> Bool {
        guard let s = session, let index = s.index(of: pageId) else { return false }
        let c = AppController.shared
        guard c.highlightSnap && Premium.shared.active else { return false }
        let W = max(1, pageSize.width)
        let pts = InkErase.samples(stroke, step: 3).map { RelPt(x: $0.x / W, y: $0.y / W) }
        let band = Sizes.width(.highlighter, c.sizeFor(.highlighter)) / 600
        if s.snapHighlight(index, pts: pts, color: c.colorFor(.highlighter), band: band) {
            reloadMarks()
            return true
        }
        // لم تُقرأ الصفحة بعد: الخط يظهر الآن كما رُسم، ويُلتقط على كلماته حين تُقرأ
        if s.needsReading(index), page.map(TextLayout.hasText) != true {
            s.snapLater(index, stroke: stroke, pts: pts, color: c.colorFor(.highlighter), band: band)
            return false
        }
        c.say(.error, L("لا يوجد نص مقروء تحت التمييز، فحُفظ كتمييز حر", "No readable text under the highlight, so it was kept as a free highlight"))
        return false
    }

    /// الممحاة تمسح كلمات التمييز الملتقط (لا الحبر): تظهر فورًا وتُحفظ مرة واحدة عند رفع القلم.
    private var pendingMarks: [TextMark]?

    private func eraseMarks(at p: CGPoint, radius r: CGFloat) {
        // الممحاة مضبوطة على ألا تمسح الهايلايتر: التمييز الملتقط يبقى كذلك
        guard AppController.shared.eraseHighlighter else { return }
        guard let s = session, let idx = s.index(of: pageId) else { return }
        let W = max(1, pageSize.width)
        let base = pendingMarks ?? s.marks(onPage: pageId)
        guard !base.isEmpty,
              let next = MarkErase.apply(marks: base, words: s.words(idx), at: RelPt(x: p.x / W, y: p.y / W), radius: r / W) else { return }
        pendingMarks = next
        marksView.marks = next.filter { !$0.free }
        marksView.rebuild()
    }

    private func finishMarkErase(commit: Bool) {
        guard let pending = pendingMarks else { return }
        pendingMarks = nil
        guard let s = session else { return }
        if commit {
            let pid = pageId
            s.edit { d in d.marks = d.marks.filter { $0.page != pid } + pending }
        } else {
            reloadMarks()
        }
    }

    func reloadMarks() {
        marksView.marks = session?.marks(onPage: pageId).filter { !$0.free } ?? []
        marksView.fills = session?.data.fills.filter { $0.page == pageId } ?? []
        marksView.pk = k
        marksView.k = k * pageSize.width
        marksView.rebuild()
    }

    // ======================================================== الصور والنصوص والملاحظات

    func reloadItems() {
        guard let s = session else { return }
        reloadMarks()
        audioMarks.schedule()
        tapeView.k = k
        tapeView.tapes = s.data.tapes.filter { $0.page == pageId }
        tapeView.erasing = tapeView.erasing.filter { id in tapeView.tapes.contains { $0.id == id } }
        tapeView.setNeedsDisplay()
        imagesLayer.subviews.forEach { $0.removeFromSuperview() }
        let idxNow = s.index(of: pageId)
        ribbon.isHidden = !(idxNow.map { s.isBookmarked($0) } ?? false)
        pageNo.text = idxNow.map { "\($0 + 1)" } ?? ""
        layoutBadges()
        let night = AppController.shared.nightPages
        weak var picked: UIImageView?
        for im in s.data.images where im.page == pageId {
            // القراءة الليلية تعكس الورقة والحبر فقط: الصور تبقى بألوانها
            let v = UIImageView(image: night ? NightImages.inverted(im.file, s.image(for: im)) : s.image(for: im))
            v.contentMode = .scaleAspectFit
            v.frame = im.rect.applying(CGAffineTransform(scaleX: k, y: k))
            v.transform = CGAffineTransform(rotationAngle: im.angle)
            imagesLayer.addSubview(v)
            if im.id == s.selectedImage { picked = v }
        }
        // المربع الذي يُكتب فيه يبقى كما هو (لا يُعاد إنشاؤه فلا تختفي لوحة المفاتيح)
        let keepInline = inlineView.flatMap { v in s.inlineEditId == v.boxId && s.data.boxes.contains { $0.id == v.boxId && $0.page == pageId } ? v : nil }
        noteEditor?.commit()
        noteEditor = nil
        topLayer.subviews.forEach { if $0 !== keepInline { $0.removeFromSuperview() } }
        miniBar = nil
        if keepInline == nil { inlineView = nil }
        for n in s.data.notes where n.page == pageId {
            let v = StickyNoteView(note: n, k: k, selected: s.selectedNote == n.id)
            v.onTap = { [weak self] in
                guard let s = self?.session else { return }
                // نقرة تحدد الملاحظة (وشريطها أسفل الشاشة)، والمطوية تُفتح
                if n.collapsed { var m = n; m.collapsed = false; s.upsertNote(m); return }
                // نقرة ثانية على الملاحظة المحددة: الكتابة فيها بلوحة المفاتيح مباشرة
                if s.selectedNote == n.id { self?.editNoteInline(n) } else { s.selectedNote = n.id }
            }
            v.onResize = { [weak self] size in
                guard let self = self else { return }
                var m = n
                let minSide = self.pageSize.width * 0.08
                m.w = max(minSide, size.width / self.k)
                m.h = max(minSide, size.height / self.k)
                self.session?.upsertNote(m)
                self.reloadItems()
            }
            v.onMove = { [weak self] delta in
                var m = n
                m.x += delta.x / (self?.k ?? 1)
                m.y += delta.y / (self?.k ?? 1)
                self?.session?.upsertNote(m)
                self?.reloadItems()
            }
            topLayer.addSubview(v)
        }
        for b in s.data.boxes where b.page == pageId {
            if b.id == s.inlineEditId {
                if let v = keepInline { v.apply(b, k: k) } else {
                    let v = InlineTextView(box: b, k: k)
                    v.text = s.inlineText
                    v.onChange = { [weak s] t in s?.inlineText = t }
                    topLayer.addSubview(v)
                    inlineView = v
                    DispatchQueue.main.async { v.becomeFirstResponder() }
                }
                if let v = inlineView { addMiniBar(over: v, box: b) }
                continue
            }
            let v = TextBoxView(box: b, k: k, selected: s.selectedBox == b.id)
            v.onTap = { [weak self] in
                guard let self = self, let s = self.session else { return }
                // بأداة النص: نقرة تكتب فيه؛ والرابط بنقرة ثانية يُفتح؛ وغير ذلك نقرة تحدده (وشريطه أسفل الشاشة)
                if AppController.shared.textActive { s.beginInlineEdit(b.id); return }
                if let d = b.linkDoc, s.selectedBox == b.id { AppController.shared.followLink(from: s, docId: d, page: b.linkPage, pageId: b.linkPageId); return }
                if s.selectedBox == b.id { s.beginInlineEdit(b.id) } else { s.finishInlineEdit(); s.selectedBox = b.id }
            }
            v.onMove = { [weak self] delta in
                var m = b
                m.x += delta.x / (self?.k ?? 1)
                m.y += delta.y / (self?.k ?? 1)
                self?.session?.upsertBox(m)
                self?.reloadItems()
            }
            v.onResize = { [weak self] w in
                guard let self = self else { return }
                var m = b
                m.w = min(max(self.pageSize.width * 0.06, w / self.k), self.pageSize.width)
                self.session?.upsertBox(m)
                self.reloadItems()
            }
            topLayer.addSubview(v)
        }
        if let sel = s.selectedImage, let im = s.data.images.first(where: { $0.id == sel && $0.page == pageId }) {
            let f = ImageSelectionView(frame: im.rect.applying(CGAffineTransform(scaleX: k, y: k)), angle: im.angle, area: topLayer.bounds)
            // الصورة تتبع الإطار أثناء الحركة
            f.onLive = { [weak picked] c, size, angle in
                picked?.transform = .identity
                picked?.bounds.size = size
                picked?.center = c
                picked?.transform = CGAffineTransform(rotationAngle: angle)
            }
            // فوق المستند الآخر في الشاشة المقسومة: تُنسخ إليه
            f.onCarry = { [weak s] g, size, angle in
                guard let s else { return false }
                return ImageCarry.shared.step(g, from: s, item: im, size: size, angle: angle)
            }
            f.onChange = { [weak self] c, size, angle in
                guard let self = self else { return }
                var m = im
                m.w = size.width / self.k
                m.x = c.x / self.k - m.w / 2
                m.y = c.y / self.k - m.w / max(0.01, m.aspect) / 2
                m.rot = ImageItem.snapped(angle * 180 / .pi)
                self.session?.upsertImage(m)
                self.reloadItems()
            }
            topLayer.addSubview(f)
            selectionFrame = f
        } else {
            selectionFrame = nil
        }
    }

    private func layoutBadges() {
        let b = marksView.bounds
        ribbon.frame = CGRect(x: b.width - 18 - 30, y: -3, width: 30, height: 30)
        pageNo.sizeToFit()
        pageNo.frame.origin = CGPoint(x: b.width - 10 - pageNo.frame.width, y: b.height - 10 - pageNo.frame.height)
    }

    /// الشريط الصغير فوق مربع الكتابة: الخط، تصغير، تكبير، حذف، تم.
    private func addMiniBar(over v: InlineTextView, box b: TextBox) {
        let bar = InlineMiniBar()
        bar.onAction = { [weak self] i in
            guard let s = self?.session else { return }
            switch i {
            case 0: s.fontPickRequest = true
            case 1: s.scaleInlineText(1 / 1.15)
            case 2: s.scaleInlineText(1.15)
            case 3: s.inlineText = ""; s.finishInlineEdit()
            default: s.finishInlineEdit()
            }
        }
        let size = bar.fitting()
        var y = v.frame.minY - size.height - 6
        if y < 2 { y = v.frame.maxY + 6 }
        let x = min(max(2, v.frame.minX), max(2, content.bounds.width - size.width - 2))
        bar.frame = CGRect(origin: CGPoint(x: x, y: y), size: size)
        topLayer.addSubview(bar)
        miniBar = bar
    }

    /// الكتابة بلوحة المفاتيح داخل الملاحظة اللاصقة مباشرة.
    private func editNoteInline(_ n: StickyNote) {
        noteEditor?.commit()
        let w = n.w * k
        let e = NoteTextEditor(frame: CGRect(x: n.x * k, y: n.y * k, width: w, height: n.h * k).insetBy(dx: w * 0.07, dy: w * 0.07))
        e.font = Fonts.ui(max(9, w * 0.075))
        e.text = n.text
        e.onEnd = { [weak self] t in
            guard let s = self?.session, t != n.text, var m = s.data.notes.first(where: { $0.id == n.id }) else { return }
            m.text = t
            s.upsertNote(m)
        }
        topLayer.addSubview(e)
        noteEditor = e
        e.becomeFirstResponder()
    }

    /// تظليل تحديد نص الكتاب على هذه الصفحة: أسطر متصلة بحواف مستديرة، ومقبضان عند الطرفين.
    func showTextSel() {
        guard let s = session, let sel = s.textSel, let pg = page else { textSelLayer.path = nil; updateKnobs(); return }
        textSelLayer.frame = marksView.bounds
        textSelLayer.path = selPath(pdfLines(sel, pg))
        updateKnobs()
    }

    /// تحديد الكلمات المقروءة (صفحات ممسوحة ضوئيًا وخط اليد) يظهر مظللًا بالطريقة نفسها.
    func showWordSel() {
        guard let s = session, let sel = s.wordSel, s.index(of: pageId) == sel.page else { wordSelLayer.path = nil; updateKnobs(); return }
        wordSelLayer.frame = marksView.bounds
        wordSelLayer.path = selPath(sel.lines)
        updateKnobs()
    }

    // ======================================================== مقبضا تحديد النص

    private let knobLayer = CAShapeLayer()
    /// نصف قطر المقبض على الشاشة.
    static let knobR: CGFloat = 7
    private var knobWhich = -1
    private weak var knobRecognizer: KnobPan?
    private var knobAnchorPdf: CGPoint?
    private var knobAnchorWord: Int?

    /// كم نقطة شاشة لكل نقطة من طبقة الصفحة (يتغيّر مع التكبير).
    private var screenMag: CGFloat {
        let m = content.convert(CGRect(x: 0, y: 0, width: 100, height: 1), to: nil).width / 100
        return m.isFinite && m > 0.05 ? m : 1
    }

    /// أسطر تحديد PDF (نص لم يُقرأ كلمات) متلاصقة.
    private func pdfLines(_ sel: PDFSelection, _ pg: PDFPage) -> [TextSelect.Line] {
        guard let s = session else { return [] }
        let rtl = RichText.hasArabic(sel.string ?? "")
        var out = s.selectionRects(sel, page: pg).map { TextSelect.Line(l: $0.l, t: $0.t, r: $0.r, b: $0.b, rtl: rtl) }
        TextSelect.join(&out)
        return out
    }

    private func selPath(_ lines: [TextSelect.Line]) -> CGPath? {
        let W = pageSize.width * k
        let m = screenMag
        let pad = 1.5 / m
        let p = UIBezierPath()
        for r in lines {
            let rr = CGRect(x: r.l * W - pad, y: r.t * W, width: (r.r - r.l) * W + 2 * pad, height: (r.b - r.t) * W)
            p.append(UIBezierPath(roundedRect: rr, cornerRadius: 3 / m))
        }
        return p.isEmpty ? nil : p.cgPath
    }

    /// أسطر التحديد الظاهر على هذه الصفحة (نص الكتاب أو الكلمات المقروءة).
    private func currentSelLines() -> [TextSelect.Line] {
        guard let s = session else { return [] }
        if let sel = s.textSel, let pg = page, sel.pages.first == pg { return pdfLines(sel, pg) }
        if let ws = s.wordSel, s.index(of: pageId) == ws.page { return ws.lines }
        return []
    }

    /// موضع مقبض: الخط على طرف التحديد، والدائرة تحته خارج النص.
    private func knobSpot(_ q: TextSelect.Knob) -> (x: CGFloat, center: CGPoint) {
        let W = pageSize.width * k, m = screenMag
        let hr = PageOverlayView.knobR / m, pad = 1.5 / m
        let x = q.x * W + (q.left ? -pad : pad)
        return (x, CGPoint(x: x + (q.left ? -hr : hr), y: q.b * W + hr))
    }

    /// مركزا المقبضين بإحداثيات الصفحة: البداية يمين السطر العربي ويسار الإنجليزي، والنهاية بعكسها.
    private func knobCenters() -> (CGPoint, CGPoint)? {
        TextSelect.knobs(currentSelLines()).map { (knobSpot($0.0).center, knobSpot($0.1).center) }
    }

    private func updateKnobs() {
        knobLayer.frame = marksView.bounds
        guard let ks = TextSelect.knobs(currentSelLines()) else { knobLayer.path = nil; return }
        let W = pageSize.width * k, m = screenMag
        let hr = PageOverlayView.knobR / m
        let p = UIBezierPath()
        // خط رفيع على طرف التحديد، وتحته قطرة: دائرة بزاوية حادة نحو الخط
        for q in [ks.0, ks.1] {
            let (x, c) = knobSpot(q)
            p.append(UIBezierPath(rect: CGRect(x: x - 1 / m, y: q.t * W, width: 2 / m, height: (q.b - q.t) * W)))
            p.append(UIBezierPath(arcCenter: c, radius: hr, startAngle: 0, endAngle: .pi * 2, clockwise: true))
            p.append(UIBezierPath(rect: CGRect(x: q.left ? c.x : c.x - hr, y: c.y - hr, width: hr, height: hr)))
        }
        knobLayer.lineWidth = 0
        knobLayer.path = p.cgPath
    }

    /// لمسة قرب مقبض: 0 للبداية، 1 للنهاية، وإلا nil (فتمرّ اللمسة لما تحتها).
    private func knobHit(_ p: CGPoint) -> Int? {
        guard let c = knobCenters() else { return nil }
        let sc = c.0, ec = c.1
        let q = content.convert(p, from: self)
        let reach = 26 / screenMag
        let ds = hypot(q.x - sc.x, q.y - sc.y), de = hypot(q.x - ec.x, q.y - ec.y)
        if ds < reach && ds <= de { return 0 }
        if de < reach { return 1 }
        return nil
    }

    @objc private func onKnob(_ g: KnobPan) {
        guard let s = session, let pg = page else { return }
        let W = max(1, pageSize.width * k)
        let lp = content.convert(g.location(in: self), from: self)
        // الإصبع تحت السطر (على المقبض): نقيس على السطر فوقه
        let fp = CGPoint(x: lp.x, y: lp.y - 2 * PageOverlayView.knobR / screenMag)
        switch g.state {
        case .began:
            let lines = currentSelLines()
            guard let f = lines.first, let l = lines.last, let ks = TextSelect.knobs(lines) else { return }
            knobWhich = g.which
            knobAnchorPdf = nil; knobAnchorWord = nil
            if s.textSel != nil {
                // الطرف الثابت: بداية السطر الأول أو نهاية الأخير
                let a = g.which == 0 ? CGPoint(x: ks.1.x * W + (ks.1.left ? 1 : -1), y: (l.t + l.b) / 2 * W)
                    : CGPoint(x: ks.0.x * W + (ks.0.left ? 1 : -1), y: (f.t + f.b) / 2 * W)
                knobAnchorPdf = toPdf(a)
            } else if let ws = s.wordSel, let idx = s.index(of: pageId) {
                if ws.all == s.words(idx) { knobAnchorWord = g.which == 0 ? ws.idx.last : ws.idx.first }
            }
            s.selecting = true
            UIImpactFeedbackGenerator(style: .light).impactOccurred()
        case .changed:
            if let a = knobAnchorPdf, let pt = toPdf(fp), let sel = pg.selection(from: a, to: pt),
               !(sel.string ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                s.textSel = sel
            } else if let a = knobAnchorWord, let idx = s.index(of: pageId) {
                let ws = s.words(idx)
                if let j = PageOverlayView.nearestWord(ws, RelPt(x: fp.x / W, y: fp.y / W)), a < ws.count {
                    s.wordSel = s.wordSelection(idx, a, j)
                }
            }
        default:
            s.selecting = false
            knobWhich = -1
            knobAnchorPdf = nil; knobAnchorWord = nil
        }
    }

    // ======================================================== حدّة الرسم (بدقة الشاشة دائمًا)

    /// يقيس نسبة ظهور الطبقة على الشاشة الآن، وإن تغيّرت يعيد رسم كل شيء بها.
    /// يُستدعى عند ظهور الصفحة وبعد انتهاء التكبير أو التصغير (لا أثناءه).
    func updateRenderScale() {
        guard let v = pdfView, bounds.width > 0 else { return }
        var eff = v.scaleFactor * pageSize.width / bounds.width
        if window != nil, isDescendant(of: v) {
            let m = convert(bounds, to: v).width / bounds.width
            if m.isFinite, m > 0.05 { eff = m }
        }
        let s = PageOverlayView.clampScale(eff, size: bounds.size, screen: window?.screen.scale ?? UIScreen.main.scale)
        guard abs(s - renderS) > renderS * 0.01 else { return }
        renderS = s
        showTextSel(); showWordSel()
        setNeedsLayout()
        layoutIfNeeded()
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        updateRenderScale()
        linkMultiTouchTaps()
    }

    private var linkedScroll: UIScrollView?

    /// نقرة الإصبعين (تراجع) والثلاثة (إعادة) تنتظر فشل التكبير والتحريك:
    /// فلا يُحسب التكبير بإصبعين تراجعًا.
    private func linkMultiTouchTaps() {
        var v: UIView? = superview
        while let x = v, !(x is UIScrollView) { v = x.superview }
        guard let sv = v as? UIScrollView, sv !== linkedScroll else { return }
        linkedScroll = sv
        for g in gestureRecognizers ?? [] {
            guard let t = g as? UITapGestureRecognizer, t.numberOfTouchesRequired > 1 else { continue }
            if let pinch = sv.pinchGestureRecognizer { t.require(toFail: pinch) }
            t.require(toFail: sv.panGestureRecognizer)
        }
    }

    /// علامة التسجيل تحت إصبع: مساحة لمس مريحة حولها، والإصبع الذي يكتب الدائرة نفسها فقط.
    private func audioMark(at p: CGPoint) -> AudioPara? {
        guard let s = session, !s.drawerOpen, !s.summaryOpen, !s.pageMenuOpen, !PalmGuard.pencilRecently() else { return nil }
        let c = AppController.shared
        return audioMarks.para(at: p, reach: c.fingerWrites && c.tool.isWriting && !c.readOnly ? 14 : 24)
    }

    /// الصفحة غابت عن الشاشة.
    func gone() { audioMarks.gone() }

    @objc private func onTap(_ g: UITapGestureRecognizer) {
        guard let s = session else { return }
        // نقرة في أي مكان تغلق فقاعة «لصق»
        if s.pasteAt != nil { s.pasteAt = nil; return }
        let c = AppController.shared
        let p = g.location(in: content)
        let pp = CGPoint(x: p.x / k, y: p.y / k)
        if let idx = s.index(of: pageId) { s.setCurrent(idx) }
        // نقرة إصبع على علامة تسجيل تشغّله أو توقفه (وفي وضع القراءة أيضًا)
        if lastTouchType == .direct, let m = audioMark(at: p) { s.tapAudioMark(m); return }
        // والملخص مفتوح: نقرة إصبع على تظليل تنقل الملخص إلى نصه ولا تغلقه
        if lastTouchType == .direct, s.summaryOpen, c.summariesOn, let m = s.markAt(pageId, pp, width: pageSize.width) {
            s.summaryFocus = m.id
            return
        }
        // وضع القراءة فقط: النقرة تغلق القوائم وتلغي التحديد فقط، ولا تضع شيئًا على الصفحة
        if c.readOnly {
            if s.pageMenuOpen { s.pageMenuOpen = false }
            if !pressSelActive { s.textSel = nil; s.wordSel = nil }
            return
        }
        // نافذة الكتابة المكبّرة مفتوحة: النقر ينقل منطقتها إلى هنا
        if let zb = s.zoomBox, let idx = s.index(of: pageId) {
            var b = zb
            b.page = idx
            b.x = min(max(0, pp.x - b.w / 2), max(0, pageSize.width - b.w))
            b.y = min(max(0, pp.y - b.h / 2), max(0, pageSize.height - b.h))
            s.zoomBox = b
            return
        }
        // الشاشة المقسومة: نقرة على المستند الآخر تغلق لوحة الشريط المفتوحة كذلك
        if lastTouchType == .direct, let o = c.visibleSessions.first(where: { $0 !== s && ($0.drawerOpen || $0.summaryOpen || $0.pageMenuOpen) }) {
            withAnimation(Motion.exit) { o.drawerOpen = false; o.summaryOpen = false; o.pageMenuOpen = false }
            return
        }
        // نقرة بالإصبع خارج الأدراج تغلقها
        if lastTouchType == .direct, s.drawerOpen || s.summaryOpen || s.pageMenuOpen {
            withAnimation(Motion.exit) { s.drawerOpen = false; s.summaryOpen = false; s.pageMenuOpen = false }
            return
        }
        if s.pageMenuOpen { s.pageMenuOpen = false }
        // نقرة تلغي تحديد نص الكتاب
        if pressSelActive { return }
        if s.textSel != nil || s.wordSel != nil { s.textSel = nil; s.wordSel = nil; return }
        // نقرة على شريط لاصق تكشف ما تحته أو تخفيه: بالإصبع مع أي أداة، وبالقلم مع أداة الشريط
        if lastTouchType == .direct || c.tapeActive, s.toggleTape(at: pp, page: pageId) { return }
        // عنصر من الدرج: يوضع حيث نقرت
        if let pend = s.pendingPlace, let idx = s.index(of: pageId) {
            s.pendingPlace = nil
            c.setPending(nil)
            switch pend {
            case .sticker(let key): s.insertSticker(key, page: idx, at: pp)
            case .images(let imgs): for (i, im) in imgs.enumerated() { s.insertImage(im, page: idx, at: pp, index: i, select: i == imgs.count - 1) }
            }
            return
        }
        if c.textActive && !c.lassoActive {
            // نقرة أثناء الكتابة تنهيها؛ ونقرة على مربع موجود تكتب فيه؛ وإلا تضع مربعًا جديدًا
            if s.inlineEditId != nil { s.finishInlineEdit(); return }
            if let b = s.data.boxes.last(where: { $0.page == pageId && CGRect(x: $0.x, y: $0.y, width: $0.w, height: s.boxHeight($0)).contains(pp) }) {
                s.beginInlineEdit(b.id)
                c.textActive = false
                return
            }
            s.placeTextBox(pageId: pageId, at: pp)
            // كما في أندرويد: الأداة تنطفئ بعد وضع مربع واحد (تبقى الكتابة فيه)
            c.textActive = false
            return
        }
        if s.inlineEditId != nil { s.finishInlineEdit() }
        if s.selectedBox != nil { s.selectedBox = nil }
        // لصق ملاحظة منسوخة أو مقصوصة حيث نقرت
        if s.pastingNote, var n = c.noteClipboard {
            s.pastingNote = false
            n.id = UUID().uuidString
            n.page = pageId
            n.x = max(0, pp.x - n.w / 2)
            n.y = max(0, pp.y - n.h / 2)
            s.upsertNote(n)
            reloadItems()
            return
        }
        if c.stickyActive && !c.lassoActive {
            // نقرة على ملاحظة موجودة تحددها؛ وإلا تضع ملاحظة جديدة
            if let n = s.data.notes.last(where: { $0.page == pageId && CGRect(x: $0.x, y: $0.y, width: $0.w, height: $0.h).contains(pp) }) {
                s.selectedNote = n.id
                return
            }
            let w = pageSize.width * 0.26
            let n = StickyNote(id: UUID().uuidString, page: pageId, x: pp.x - w / 2, y: pp.y - w / 2, w: w, h: w, color: c.stickyColor,
                               style: c.stickyStyle, author: c.noteAuthor)
            s.upsertNote(n)
            s.selectedNote = n.id
            reloadItems()
            c.say(.tip, L("أُضيفت الملاحظة. انقر لفتحها، واسحبها لتحريكها", "Sticky note added. Tap to open it, drag to move it"))
            return
        }
        if s.selectedNote != nil { s.selectedNote = nil }
        // نقرة بالإصبع على كلمة محوّلة: قراءات أخرى لتصحيحها
        if s.altPopup != nil { s.altPopup = nil }
        if lastTouchType == .direct, c.wordAlts, !(c.fingerWrites && c.tool.isWriting),
           let ap = s.altWord(pageId: pageId, at: RelPt(x: pp.x / max(1, pageSize.width), y: pp.y / max(1, pageSize.width))) {
            s.altPopup = ap
            return
        }
        // نقرة على صورة تحددها، ونقرة خارجها تلغي التحديد
        let hit = s.data.images.last { im in
            im.page == pageId && im.contains(pp)
        }
        let onFrame = selectionFrame.map { $0.point(inside: $0.convert(p, from: content), with: nil) } ?? false
        if let h = hit, !onFrame {
            s.selectedImage = h.id
            reloadItems()
        } else if hit == nil && s.selectedImage != nil && !onFrame {
            s.selectedImage = nil
            reloadItems()
        }
    }

    private var selAnchor: CGPoint?

    /// الضغط المطوّل على الصفحة (تحديد النص أو فقاعة اللصق).
    private weak var pressRecognizer: UILongPressGestureRecognizer?

    /// تحديد أنشأه الضغط المطوّل الحالي: النقرة التي ترافق رفع الإصبع لا تمسحه.
    private var pressSelActive = false

    @objc private func onPress(_ g: UILongPressGestureRecognizer) {
        if g.state == .ended || g.state == .cancelled || g.state == .failed {
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { [weak self] in self?.pressSelActive = false }
        }
        defer {
            if g.state == .began {
                pressSelActive = (session?.textSel != nil || session?.wordSel != nil)
                if pressSelActive { UIImpactFeedbackGenerator(style: .light).impactOccurred() }
            }
        }
        // القلم بدأ يكتب أثناء انتظار الضغط المطوّل (راحة اليد على الشاشة): يُلغى دون أي نافذة
        if g.state == .began && PalmGuard.pencilRecently() {
            g.isEnabled = false
            g.isEnabled = true
            return
        }
        guard let s = session, let page = page, let pt = toPdf(g.location(in: content)) else { return }
        // الإصبع يكتب: الضغط المطوّل للكتابة لا للتحديد
        if AppController.shared.fingerWrites && AppController.shared.tool.isWriting { return }
        let lp = g.location(in: content)
        let W = max(1, pageSize.width * k)
        let rel = RelPt(x: lp.x / W, y: lp.y / W)
        if g.state == .began { s.selecting = true } else if g.state != .changed { s.selecting = false }
        switch g.state {
        case .began:
            selAnchor = pt
            wordAnchor = nil
            // مكان فارغ (لا نص تحت الإصبع): فقاعة «لصق» / إضافة سريعة فوق الإصبع
            if let idx = s.index(of: pageId) {
                let onPdfWord = pdfWord(page, pt).map { !($0.string ?? "").trimmingCharacters(in: .whitespaces).isEmpty } ?? false
                let onReadWord = PageOverlayView.wordAt(s.words(idx), rel) != nil
                let known = s.ocr[pageId] != nil || TextLayout.hasText(page)
                if !onPdfWord && !onReadWord && (PageClipboard.shared.clip != nil || known) {
                    selAnchor = nil
                    s.textSel = nil; s.wordSel = nil
                    s.selectedBox = nil; s.selectedImage = nil
                    s.pasteAt = PastePoint(page: idx, at: CGPoint(x: lp.x / k, y: lp.y / k))
                    return
                }
            }
            // الكلمات المقروءة أولًا: التحديد عليها يتبع الأعمدة واتجاه السطر، وتحديد PDF لما لم يُقرأ
            if let idx = s.index(of: pageId), PageOverlayView.wordAt(s.words(idx), rel) != nil {
                selAnchor = nil
                beginWordSel(rel)
            } else if let sel = pdfWord(page, pt), !(sel.string ?? "").trimmingCharacters(in: .whitespaces).isEmpty {
                s.wordSel = nil
                s.textSel = sel
            } else {
                selAnchor = nil
                beginWordSel(rel)
            }
        case .changed:
            if let a = wordAnchor, let idx = s.index(of: pageId) {
                let ws = s.words(idx)
                if let j = PageOverlayView.nearestWord(ws, rel), a < ws.count {
                    s.wordSel = s.wordSelection(idx, a, j)
                }
                return
            }
            guard let a = selAnchor, let sel = page.selection(from: a, to: pt) else { return }
            s.textSel = sel
        default:
            selAnchor = nil
            wordAnchor = nil
        }
    }

    private var wordAnchor: Int?

    /// كلمة من نص الملف نفسه (لا مما يقرؤه النظام من صورة صفحة ممسوحة).
    private func pdfWord(_ page: PDFPage, _ pt: CGPoint) -> PDFSelection? {
        TextLayout.hasFonts(page) ? page.selectionForWord(at: pt) : nil
    }

    /// صفحة بلا نص رقمي: التحديد على الكلمات المقروءة ضوئيًا (تُقرأ الصفحة عند الحاجة) وخط اليد.
    private func beginWordSel(_ rel: RelPt) {
        guard let s = session, let idx = s.index(of: pageId) else { return }
        let ws = s.words(idx)
        if let i = PageOverlayView.wordAt(ws, rel) {
            wordAnchor = i
            s.textSel = nil
            s.wordSel = s.wordSelection(idx, i, i)
            return
        }
        guard s.ocr[pageId] == nil, page.map(TextLayout.hasText) != true else { return }
        AppController.shared.message(L("جارٍ قراءة الصفحة…", "Reading page…"))
        s.ocrPage(idx) { [weak self] in
            guard let self = self, let s = self.session else { return }
            let ws = s.words(idx)
            if let i = PageOverlayView.wordAt(ws, rel) { s.wordSel = s.wordSelection(idx, i, i) }
        }
    }

    static func wordAt(_ ws: [OcrWord], _ p: RelPt) -> Int? {
        ws.firstIndex { p.x >= $0.l - 0.004 && p.x <= $0.r + 0.004 && p.y >= $0.t - 0.004 && p.y <= $0.b + 0.004 }
    }

    static func nearestWord(_ ws: [OcrWord], _ p: RelPt) -> Int? {
        if let i = wordAt(ws, p) { return i }
        var best: Int? = nil
        var bd = CGFloat.greatestFiniteMagnitude
        for (i, w) in ws.enumerated() {
            let dx = max(w.l - p.x, 0, p.x - w.r), dy = max(w.t - p.y, 0, p.y - w.b)
            let d = dy * 3 + dx
            if d < bd { bd = d; best = i }
        }
        return best
    }

    @objc private func onUndoTap() { if AppController.shared.fingerUndo { session?.undo() } }
    @objc private func onRedoTap() { if AppController.shared.fingerUndo { session?.redo() } }
}

// ======================================================== رسم التمييز

/// التمييز وملء الأشكال: طبقات متجهة (لا صورة بحجم الصفحة)، فتبقى حادة بأي تكبير ولا تأخذ ذاكرة.
final class MarksView: UIView {
    var marks: [TextMark] = []
    /// عرض الصفحة بالنقاط على الشاشة (مستطيلات التمييز نسبية لعرض الصفحة).
    var k: CGFloat = 1
    /// ملء الأشكال (بنقاط الصفحة) ونسبة الطبقة إلى الصفحة.
    var fills: [ShapeFill] = []
    var pk: CGFloat = 1
    private let host = CALayer()

    override init(frame: CGRect) {
        super.init(frame: frame)
        isOpaque = false
        // التمييز يُمزج مع الصفحة بـ«الضرب» (كما في أندرويد): يلوّن الورق ويبقى النص تحته أسود واضحًا
        host.compositingFilter = "multiplyBlendMode"
        layer.insertSublayer(host, at: 0)
    }

    required init?(coder: NSCoder) { fatalError() }

    func rebuild() {
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        host.frame = bounds
        host.sublayers?.forEach { $0.removeFromSuperlayer() }
        // ملء الأشكال تحت الكتابة
        for f in fills where f.pts.count > 2 {
            let l = CAShapeLayer()
            let p = UIBezierPath()
            p.move(to: CGPoint(x: f.pts[0].x * pk, y: f.pts[0].y * pk))
            for q in f.pts.dropFirst() { p.addLine(to: CGPoint(x: q.x * pk, y: q.y * pk)) }
            p.close()
            l.path = p.cgPath
            l.fillColor = UIColor(argb: f.color).withAlphaComponent(f.alpha).cgColor
            host.addSublayer(l)
        }
        func add(_ r: MarkRect, _ color: UIColor) {
            let rr = r.scaled(k)
            let l = CALayer()
            l.frame = rr
            l.cornerRadius = rr.height * 0.32
            l.backgroundColor = color.cgColor
            host.addSublayer(l)
        }
        // لون شفاف فوق الصفحة: حتى إن لم يُطبَّق المزج يبقى النص ظاهرًا (والنتيجة على الورق الأبيض هي لون أندرويد نفسه)
        func tint(_ argb: UInt32, strong: Bool) -> UIColor { UIColor(argb: argb | 0xFF000000).withAlphaComponent(strong ? 0.9 : 0.55) }
        for m in marks {
            let c = tint(m.color, strong: m.level >= 2)
            for r in m.rects { add(r, c) }
            if m.level < 2 {
                let sc = tint(m.color, strong: true)
                for r in m.strongRects { add(r, sc) }
            }
            // خط ذهبي تحت المهم (المظلَّل مرتين)
            for r in (m.level >= 2 ? m.rects : m.strongRects) {
                let rr = r.scaled(k)
                let l = CALayer()
                l.frame = CGRect(x: rr.minX, y: rr.maxY - 2, width: rr.width, height: 2)
                l.backgroundColor = UIColor(Palette.goldDeep).cgColor
                host.addSublayer(l)
            }
        }
        CATransaction.commit()
    }
}

// ======================================================== الليزر

final class LaserView: UIView {
    var color: UIColor = .red { didSet { if color != oldValue { styleLayers() } } }
    var width: CGFloat = 6 { didSet { if width != oldValue { styleLayers() } } }
    var mode: LaserMode = .dot
    var fingerWrites = false
    /// مسارات الأثر: كل لمسة مسار مستقل (فلا يُوصل خط بين رفعتين). تبقى ما دام القلم على الشاشة
    /// وتختفي بعد رفعه بـ hold ثانية على مدى fadeTime.
    private var segs: [[CGPoint]] = []
    private var needNewSeg = true
    private var releasedAt: CFTimeInterval?
    private let hold: CFTimeInterval = 1.5
    private let fadeTime: CFTimeInterval = 0.4
    private let maxPoints = 3000
    private var dot: CGPoint?
    private var link: CADisplayLink?
    /// الأثر: توهج عريض خافت، ثم خط بلون الليزر، ثم قلب أبيض رفيع (كشعاع ضوء). كلها على المعالج الرسومي.
    private let glow = CAShapeLayer()
    private let beam = CAShapeLayer()
    private let core = CAShapeLayer()
    private let head = CAShapeLayer()
    private let headCore = CAShapeLayer()

    override init(frame: CGRect) {
        super.init(frame: frame)
        backgroundColor = .clear
        isOpaque = false
        for l in [glow, beam, core, head, headCore] {
            l.fillColor = UIColor.clear.cgColor
            l.lineCap = .round
            l.lineJoin = .round
            l.actions = ["path": NSNull(), "opacity": NSNull(), "position": NSNull(), "bounds": NSNull()]
            layer.addSublayer(l)
        }
        styleLayers()
    }

    required init?(coder: NSCoder) { fatalError() }

    override func layoutSubviews() {
        super.layoutSubviews()
        let sc = window?.screen.scale ?? UIScreen.main.scale
        for l in [glow, beam, core, head, headCore] { l.frame = bounds; l.contentsScale = sc }
    }

    /// لون الليزر مشبعًا ساطعًا (يُرى على الورق الأبيض والصفحات الداكنة والصور).
    private var vivid: UIColor {
        var h: CGFloat = 0, sat: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        guard color.getHue(&h, saturation: &sat, brightness: &b, alpha: &a), sat > 0.05 else { return color }
        return UIColor(hue: h, saturation: max(sat, 0.9), brightness: max(b, 1), alpha: 1)
    }

    private func styleLayers() {
        // شعاع رفيع دقيق: خط بلون مشبع، وقلب أبيض ساطع في وسطه، وتوهج قريب خفيف (لا هالة عريضة)
        let v = vivid
        let w = max(1.2, width * 0.45)
        glow.strokeColor = v.withAlphaComponent(0.35).cgColor
        glow.lineWidth = w * 2.2
        glow.shadowColor = v.cgColor
        glow.shadowOpacity = 0.8
        glow.shadowRadius = w * 0.9
        glow.shadowOffset = .zero
        beam.strokeColor = v.cgColor
        beam.lineWidth = w
        core.strokeColor = UIColor.white.withAlphaComponent(0.95).cgColor
        core.lineWidth = max(0.6, w * 0.38)
        head.fillColor = v.cgColor
        head.shadowColor = v.cgColor
        head.shadowOpacity = 1
        head.shadowRadius = w * 1.4
        head.shadowOffset = .zero
        headCore.fillColor = UIColor.white.cgColor
    }

    private func accept(_ t: UITouch) -> Bool { fingerWrites || t.type == .pencil }

    override func point(inside point: CGPoint, with event: UIEvent?) -> Bool {
        if let t = event?.allTouches?.first, !accept(t) { return false }
        return super.point(inside: point, with: event)
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {
        guard let t = touches.first, accept(t) else { return }
        needNewSeg = true
        releasedAt = nil
        add(t.preciseLocation(in: self))
        startLink()
    }

    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) {
        guard let t = touches.first, accept(t) else { return }
        for c in event?.coalescedTouches(for: t) ?? [t] { add(c.preciseLocation(in: self), render: false) }
        render()
    }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) { lifted() }
    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) { lifted() }

    /// لقطات العرض فقط: أثر ليزر ظاهر كأن القلم ما زال على الشاشة.
    func demoTrail(_ pts: [CGPoint]) {
        mode = .line
        segs = [pts]
        dot = pts.last
        releasedAt = nil
        needNewSeg = false
        render()
    }

    private func lifted() {
        dot = nil
        if mode == .dot { segs.removeAll() } else if !segs.isEmpty { releasedAt = CACurrentMediaTime(); startLink() }
        render()
    }

    private func add(_ p: CGPoint, render now: Bool = true) {
        dot = p
        // نمط «نقطة»: نقطة واحدة تحت القلم بلا أثر خلفها
        if mode == .dot { segs.removeAll(); if now { render() }; return }
        if needNewSeg || segs.isEmpty {
            segs.append([p]); needNewSeg = false
        } else if let last = segs[segs.count - 1].last, hypot(p.x - last.x, p.y - last.y) < 0.8 {
            // نقاط متقاربة جدًا لا تضيف شيئًا (وتثقل المسار)
        } else {
            segs[segs.count - 1].append(p)
        }
        var total = segs.reduce(0) { $0 + $1.count }
        while total > maxPoints, !segs.isEmpty {
            segs[0].removeFirst(); total -= 1
            if segs[0].isEmpty { segs.removeFirst() }
        }
        if now { render() }
    }

    private func startLink() {
        guard link == nil else { return }
        let l = CADisplayLink(target: self, selector: #selector(tick))
        l.add(to: .main, forMode: .common)
        link = l
    }

    @objc private func tick() {
        if let r = releasedAt, CACurrentMediaTime() - r > hold + fadeTime { segs.removeAll(); releasedAt = nil }
        render()
        if (segs.isEmpty && dot == nil) || mode == .dot { link?.invalidate(); link = nil }
    }

    /// مسار ناعم عبر نقاط الأثر.
    private func smooth(_ pts: [CGPoint]) -> CGPath? {
        guard let f = pts.first, pts.count > 1 else { return nil }
        let p = CGMutablePath()
        p.move(to: f)
        if pts.count > 2 {
            for i in 1..<(pts.count - 1) {
                p.addQuadCurve(to: CGPoint(x: (pts[i].x + pts[i + 1].x) / 2, y: (pts[i].y + pts[i + 1].y) / 2), control: pts[i])
            }
        }
        p.addLine(to: pts[pts.count - 1])
        return p
    }

    private func render() {
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        defer { CATransaction.commit() }
        let all = CGMutablePath()
        for s in segs { if let sp = smooth(s) { all.addPath(sp) } }
        let path: CGPath? = all.isEmpty ? nil : all
        // الأثر كامل الوضوح والقلم على الشاشة، ثم يخفت بعد الرفع
        var fade: Float = 1
        if let r = releasedAt {
            let age = CACurrentMediaTime() - r
            fade = age <= hold ? 1 : Float(max(0, 1 - (age - hold) / fadeTime))
        }
        for l in [glow, beam, core] {
            l.path = path
            l.opacity = fade
        }
        if let d = dot {
            let r = max(2, width * 0.5)
            head.path = CGPath(ellipseIn: CGRect(x: d.x - r, y: d.y - r, width: r * 2, height: r * 2), transform: nil)
            let rc = max(1, width * 0.22)
            headCore.path = CGPath(ellipseIn: CGRect(x: d.x - rc, y: d.y - rc, width: rc * 2, height: rc * 2), transform: nil)
        } else {
            head.path = nil
            headCore.path = nil
        }
    }
}

// ======================================================== أداة الأشكال

final class ShapeCaptureView: UIView {
    var kind: ShapeKind = .line
    /// لون الشكل وسماكته (بنقاط هذه الطبقة).
    var ink: (UInt32, CGFloat) = (0xFF000000, 2)
    var fingerWrites = false
    var style: LineStyle = .solid
    var rounded = true
    var arrowStart: ArrowHead = .none
    var arrowEnd: ArrowHead = .none
    var fill = false
    var fillAlpha: CGFloat = 0.2
    /// خطوط الشكل (بنقاط هذه الطبقة): الجسم (مملوء إن كان مغلقًا والملء مفعّلًا) ورؤوس الأسهم.
    var onShape: (([InkStroke]) -> Void)?
    /// قبل كل شكل: تُقرأ إعداداته الحالية.
    var onBegin: (() -> Void)?
    private let fillPreview = CAShapeLayer()
    private let headPreview = CAShapeLayer()
    private var start: CGPoint?
    private var end: CGPoint?
    private let preview = CAShapeLayer()
    /// حبر الصفحة (بنقاطها)، ونسبة نقاط هذه الطبقة إليها: لالتصاق الخطوط واتجاه السهم.
    var strokes: () -> [InkStroke] = { [] }
    var pageK: CGFloat = 1
    /// نُقل خط متصل (مكانه في الحبر) إلى طرفين جديدين بنقاط هذه الطبقة.
    var onMove: ((Int, CGPoint, CGPoint) -> Void)?
    /// تغيّر طول سهم مرسوم: السهم القديم وخطوطه الجديدة بنقاط هذه الطبقة.
    var onArrow: ((ArrowInk, [InkStroke]) -> Void)?
    /// يُسحب طرف هذه الخطوط الآن (فارغة = انتهى): تختفي من الحبر المثبّت.
    var onDrag: ((Set<Int>) -> Void)?
    /// «الأسهم تتبع الأشكال».
    var track = true
    private let joints = JointOverlay()
    /// «إظهار الزوايا»: كلها ظاهرة ما دام شريط الأشكال مفتوحًا، وإلا فزوايا ما يُرسم أو يُسحب فقط.
    var showAngles = false
    var darkPaper: () -> Bool = { false }
    private let target = CAShapeLayer()
    /// الخطوط المتصلة عند بدء الرسم، والطرف المسحوب وبُعد القلم عنه، وهل تحرك.
    private var lines: [Joints.Line] = []
    private var polys: [Poly] = []
    /// السهم الذي يُسحب طرفه الآن.
    private var held: ArrowInk?
    private var drag: (end: Joints.End, off: CGPoint)?
    private var moved = false
    private var inkNow: [InkStroke] = []

    override init(frame: CGRect) {
        super.init(frame: frame)
        backgroundColor = .clear
        preview.fillColor = UIColor.clear.cgColor
        preview.lineCap = .round
        preview.lineJoin = .miter
        headPreview.lineJoin = .miter
        layer.addSublayer(target)
        layer.addSublayer(fillPreview)
        layer.addSublayer(preview)
        layer.addSublayer(headPreview)
        joints.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        joints.frame = bounds
        addSubview(joints)
    }

    required init?(coder: NSCoder) { fatalError() }

    private func accept(_ t: UITouch) -> Bool { fingerWrites || t.type == .pencil }

    override func point(inside point: CGPoint, with event: UIEvent?) -> Bool {
        if let t = event?.allTouches?.first, !accept(t) { return false }
        return super.point(inside: point, with: event)
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {
        guard let t = touches.first, accept(t) else { return }
        onBegin?()
        let p = t.location(in: self)
        start = p
        end = p
        moved = false
        drag = nil
        inkNow = strokes()
        if kind == .joint || showAngles {
            lines = Joints.lines(inkNow, k: pageK)
            polys = Poly.all(inkNow, k: pageK)
        }
        if kind == .line {
            let all = ArrowInk.all(inkNow, k: pageK, W: bounds.width)
            if let e = Joints.grab(ShapeCaptureView.arrowEnds(all), p, gap: JointOverlay.gap, reach: ShapeCaptureView.reach, margin: JointOverlay.margin, page: bounds.size),
               let old = all.first(where: { $0.body == e.line.id }) {
                drag = (e, CGPoint(x: p.x - e.pt.x, y: p.y - e.pt.y))
                held = old
                // بلونه ورأسيه هو، لا بإعدادات الشريط
                let s = inkNow[old.body]
                ink = (s.color, s.width * pageK)
                style = s.style
                arrowStart = old.start
                arrowEnd = old.end
                start = e.other
                end = e.pt
                return
            }
        }
        if kind == .joint {
            if let e = Joints.grab(Joints.freeEnds(lines, W: bounds.width), p, gap: JointOverlay.gap, reach: ShapeCaptureView.reach, margin: JointOverlay.margin, page: bounds.size) {
                drag = (e, CGPoint(x: p.x - e.pt.x, y: p.y - e.pt.y))
                lines.removeAll { $0.id == e.line.id }
                start = e.other
                end = e.pt
                // حتى يتحرك القلم: كما كان
                return
            }
            start = Joints.anchor(lines, polys, p, reach: ShapeCaptureView.reach) ?? p
        }
        update()
    }

    /// شكل قرب نهاية السهم المرسوم الآن، وقرب بدايته.
    var aim: ArrowSnap.Hit?
    var aimStart: ArrowSnap.Hit?

    /// طرفا كل سهم: لكل منهما دائرة تغيّر طوله.
    private static func arrowEnds(_ all: [ArrowInk]) -> [Joints.End] { Joints.ends(all.map { Joints.Line(id: $0.body, a: $0.a, b: $0.b) }) }

    /// البداية ثم النهاية كما رُسم السهم، أيًا كان الطرف المسحوب.
    private var tips: (CGPoint, CGPoint)? {
        guard let a = start, let b = end else { return nil }
        return drag?.end.first == true ? (b, a) : (a, b)
    }

    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) {
        guard let t = touches.first, let a = start else { return }
        var p = t.location(in: self)
        if let d = drag {
            p = CGPoint(x: p.x - d.off.x, y: p.y - d.off.y)
            if !moved, hypot(p.x - d.end.pt.x, p.y - d.end.pt.y) < 6 { return }
        }
        if kind == .joint {
            p = Joints.place(lines, polys, from: a, to: p, reach: ShapeCaptureView.reach, W: bounds.width)
        }
        if !moved, let d = drag { onDrag?(held?.ids ?? [d.end.line.id]) }
        moved = true
        end = p
        if let (x, y) = tips { aimArrow(x, y) }
        update()
    }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) {
        defer { clear() }
        guard let a = start, let b = end, hypot(b.x - a.x, b.y - a.y) > 6 else { return }
        if let old = held {
            if moved, let (x, y) = tips {
                let was = inkNow[old.body]
                onArrow?(old, shapeStrokes(x, y).map { s in
                    var s = s
                    s.t = was.t
                    s.tool = was.tool
                    return s
                })
            }
            return
        }
        if let d = drag {
            if moved { onMove?(d.end.line.id, d.end.first ? b : a, d.end.first ? a : b) }
            return
        }
        onShape?(shapeStrokes(a, b))
    }

    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) { clear() }

    private func clear() {
        start = nil; end = nil; aim = nil; aimStart = nil
        preview.path = nil; fillPreview.path = nil; headPreview.path = nil; target.path = nil
        if drag != nil { onDrag?([]) }
        drag = nil; held = nil; lines = []; polys = []; inkNow = []
        showJoints()
    }

    /// مدى الالتصاق ومسك الدائرة.
    static let reach: CGFloat = 14

    /// الزوايا والدوائر كما هي في الحبر الآن.
    func showJoints() {
        joints.darkPaper = darkPaper()
        let ink = strokes()
        let all = kind == .joint || showAngles ? Joints.lines(ink, k: pageK) : []
        let knobs = kind == .joint ? Joints.freeEnds(all, W: bounds.width) : kind == .line ? ShapeCaptureView.arrowEnds(ArrowInk.all(ink, k: pageK, W: bounds.width)) : []
        joints.show(all, showAngles ? Poly.all(ink, k: pageK) : [], knobs: knobs, angles: showAngles ? .all : .none)
    }

    /// سهم من a إلى b قرب شكل مغلق: ينحني طرفه نحوه وهو حيث القلم، ويُلوَّن الشكل خفيفًا أثناء الرسم.
    /// السهم المرسوم من قبل: ينحني طرفه المسحوب، والآخر إن كان منحنيًا أصلًا.
    private func aimArrow(_ a: CGPoint, _ b: CGPoint) {
        target.path = nil
        aim = nil
        aimStart = nil
        guard track, kind.headed else { return }
        let atEnd: Bool, atStart: Bool
        if let h = held, let d = drag {
            atEnd = h.headed && (!d.end.first || h.bentB)
            atStart = h.headed && (d.end.first || h.bentA)
        } else {
            atEnd = kind == .curve || arrowEnd != .none
            atStart = kind == .line && arrowStart != .none
        }
        if atEnd { aim = ArrowSnap.find(inkNow, from: a, to: b, W: bounds.width, k: pageK) }
        if atStart { aimStart = ArrowSnap.find(inkNow, from: b, to: a, W: bounds.width, k: pageK) }
        let hits = Set([aim, aimStart].compactMap { $0?.target })
        guard !hits.isEmpty else { return }
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        var t = CGAffineTransform(scaleX: pageK, y: pageK)
        let shapes = CGMutablePath()
        for i in hits { shapes.addPath(InkRender.polyPath(inkNow[i].pts, closed: true)) }
        target.path = shapes.copy(using: &t)
        target.fillColor = UIColor(Palette.navy).withAlphaComponent(0.14).cgColor
        target.strokeColor = UIColor(Palette.navy).withAlphaComponent(0.55).cgColor
        target.lineWidth = 2
        CATransaction.commit()
    }

    /// مضلع الملء للأشكال المغلقة.
    func fillPolygon(_ a: CGPoint, _ b: CGPoint) -> [CGPoint]? {
        guard fill, kind.closed else { return nil }
        return Shapes.paths(kind, a, b, rounded: rounded).first
    }

    /// الشكل خطوطًا: الجسم بنمطه، ورؤوس الأسهم (المغلق مثلث مملوء بلون الخط). كلها بوقت واحد.
    func shapeStrokes(_ a: CGPoint, _ b: CGPoint) -> [InkStroke] {
        let parts = styledParts(a, b)
        let t = InkKey.now()
        var out: [InkStroke] = []
        if var body = parts.body.first, body.count > 1 {
            let closed = kind.closed
            if closed, let f = body.first { body[body.count - 1] = f }
            var s = InkStroke(points: body, color: ink.0, width: ink.1, tool: .ballpoint, t: t, style: style, shape: true)
            s.joint = kind == .joint
            s.arrow = kind == .line
            if closed && fill {
                s.shapeFill = true
                s.fillAlpha = fillAlpha
            }
            out.append(s)
        }
        for h in parts.heads where h.count > 1 {
            var s = InkStroke(points: h, color: ink.0, width: ink.1, tool: .ballpoint, t: t, shape: true)
            if h.count > 3, h.first == h.last {
                s.shapeFill = true
                s.fillAlpha = 1
            }
            out.append(s)
        }
        return out
    }

    private func update() {
        guard let (a, b) = tips else { return }
        if kind == .joint {
            joints.show(lines + [Joints.Line(id: -1, a: a, b: b)], polys, angles: showAngles ? .all : .of(-1))
        } else {
            let drawn = kind.closed ? Shapes.paths(kind, a, b, rounded: rounded).first.flatMap { Poly.of($0) } : nil
            joints.show(lines, polys + [drawn].compactMap { $0 }, angles: showAngles || drawn != nil ? .all : .none)
        }
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        defer { CATransaction.commit() }
        let parts = styledParts(a, b)
        let col = InkRender.cg(ink.0)
        preview.strokeColor = col
        preview.lineWidth = ink.1
        let d = InkRender.dash(style, width: ink.1)
        preview.lineDashPattern = d.isEmpty ? nil : d.map { NSNumber(value: Double($0)) }
        let p = UIBezierPath()
        for pts in parts.body {
            guard let f = pts.first else { continue }
            p.move(to: f)
            for q in pts.dropFirst() { p.addLine(to: q) }
        }
        preview.path = p.cgPath
        let hp = UIBezierPath()
        for h in parts.heads {
            guard let f = h.first else { continue }
            hp.move(to: f)
            for q in h.dropFirst() { hp.addLine(to: q) }
        }
        headPreview.strokeColor = col
        headPreview.fillColor = arrowEnd == .closed || arrowStart == .closed ? col : UIColor.clear.cgColor
        headPreview.lineWidth = ink.1
        headPreview.path = hp.cgPath
        if let poly = fillPolygon(a, b), let f = poly.first {
            let fp = UIBezierPath()
            fp.move(to: f)
            for q in poly.dropFirst() { fp.addLine(to: q) }
            fp.close()
            fillPreview.fillColor = InkRender.cg(ink.0, alpha: fillAlpha)
            fillPreview.path = fp.cgPath
        } else {
            fillPreview.path = nil
        }
    }
}

extension ShapeCaptureView {
    /// الشكل بنمطه: الزوايا المستديرة، ورؤوس الأسهم للخطوط (النمط المتقطع يُرسم من خصائص الخط).
    func styledParts(_ a: CGPoint, _ b: CGPoint) -> (body: [[CGPoint]], heads: [[CGPoint]]) {
        var paths = Shapes.paths(kind, a, b, rounded: rounded, aim: aim, start: aimStart, head: StrokeKit.headLen(ink.1))
        var heads: [[CGPoint]] = []
        if kind.headed, var main = paths.first, main.count > 1 {
            let len = StrokeKit.headLen(ink.1)
            // السهم المنحني سهمٌ كما في أيقونته: رأس في نهايته حتى لو لم يُختر رأس
            let endHead: ArrowHead = kind == .curve && arrowEnd == .none ? .open : arrowEnd
            let rev = Array(main.reversed())
            // الخط يتوقف عند قاعدة الرأس المغلق فيبقى طرفه حادًا
            if let last = main.last, let h = StrokeKit.arrow(endHead, tip: last, from: StrokeKit.pointBack(main, len), width: ink.1) { heads.append(h) }
            if let first = main.first, let h = StrokeKit.arrow(arrowStart, tip: first, from: StrokeKit.pointBack(rev, len), width: ink.1) { heads.append(h) }
            let cut = len * cos(StrokeKit.spread)
            if endHead == .closed { main = StrokeKit.trimEnd(main, cut) }
            if arrowStart == .closed { main = Array(StrokeKit.trimEnd(main.reversed(), cut).reversed()) }
            paths[0] = main
        }
        return (paths, heads)
    }

    /// كل خطوط الشكل كنقاط (الجسم ثم الرؤوس).
    func styledPaths(_ a: CGPoint, _ b: CGPoint) -> [[CGPoint]] {
        let p = styledParts(a, b)
        return p.body + p.heads
    }
}

/// نقاط الأشكال (كل شكل قائمة خطوط، وكل خط نقاط متقاربة).
enum Shapes {
    /// نقطة على منحنى بيزييه تكعيبي.
    static func cubic(_ p0: CGPoint, _ p1: CGPoint, _ p2: CGPoint, _ p3: CGPoint, _ t: CGFloat) -> CGPoint {
        let u = 1 - t
        let a = u * u * u, b = 3 * u * u * t, c = 3 * u * t * t, d = t * t * t
        let x = a * p0.x + b * p1.x + c * p2.x + d * p3.x
        let y = a * p0.y + b * p1.y + c * p2.y + d * p3.y
        return CGPoint(x: x, y: y)
    }

    static func dense(_ pts: [CGPoint], closed: Bool) -> [CGPoint] {
        var all = pts
        if closed, let f = pts.first { all.append(f) }
        var out: [CGPoint] = []
        for i in 0..<max(0, all.count - 1) {
            let a = all[i], b = all[i + 1]
            let n = max(2, Int(hypot(b.x - a.x, b.y - a.y) / 3))
            for j in 0..<n {
                let t = CGFloat(j) / CGFloat(n)
                out.append(CGPoint(x: a.x + (b.x - a.x) * t, y: a.y + (b.y - a.y) * t))
            }
        }
        if let l = all.last { out.append(l) }
        return out
    }

    static func paths(_ kind: ShapeKind, _ a: CGPoint, _ b: CGPoint, rounded: Bool = false, aim: ArrowSnap.Hit? = nil, start: ArrowSnap.Hit? = nil, head: CGFloat = 10) -> [[CGPoint]] {
        let r = CGRect(x: min(a.x, b.x), y: min(a.y, b.y), width: abs(b.x - a.x), height: abs(b.y - a.y))
        switch kind {
        case .line:
            return [ArrowSnap.line(a, b, start: start, end: aim, head: head)]
        case .joint:
            return [[a, b]]
        case .elbow:
            return [dense(aim.flatMap { ArrowSnap.elbow(a, b, $0, head: head) } ?? [a, CGPoint(x: b.x, y: a.y), b], closed: false)]
        case .curve:
            // مثل أيقونتها: منحنى يبدأ أفقيًا ويصعد، ثم جزء مستقيم حتى النهاية (ورأس سهم)
            let (c1, c2, m) = ArrowSnap.curve(a, b, aim)
            var pts: [CGPoint] = []
            for i in 0...40 {
                let t = CGFloat(i) / 40
                pts.append(Shapes.cubic(a, c1, c2, m, t))
            }
            let tail: [CGPoint] = dense([m, b], closed: false)
            pts.append(contentsOf: tail.dropFirst())
            return [pts]
        case .rect, .triangle, .diamond:
            let c: [CGPoint]
            switch kind {
            case .rect: c = [CGPoint(x: r.minX, y: r.minY), CGPoint(x: r.maxX, y: r.minY), CGPoint(x: r.maxX, y: r.maxY), CGPoint(x: r.minX, y: r.maxY)]
            case .triangle: c = [CGPoint(x: r.midX, y: r.minY), CGPoint(x: r.maxX, y: r.maxY), CGPoint(x: r.minX, y: r.maxY)]
            default: c = [CGPoint(x: r.midX, y: r.minY), CGPoint(x: r.maxX, y: r.midY), CGPoint(x: r.midX, y: r.maxY), CGPoint(x: r.minX, y: r.midY)]
            }
            return [rounded ? StrokeKit.rounded(c) : dense(c, closed: true)]
        case .circle, .ellipse:
            var rr = r
            if kind == .circle {
                let s = max(r.width, r.height)
                rr = CGRect(x: a.x - s / 2 + (b.x - a.x) / 2, y: a.y - s / 2 + (b.y - a.y) / 2, width: s, height: s)
            }
            let pts = (0...72).map { i -> CGPoint in
                let t = CGFloat(i) / 72 * 2 * .pi
                return CGPoint(x: rr.midX + cos(t) * rr.width / 2, y: rr.midY + sin(t) * rr.height / 2)
            }
            return [pts]
        }
    }
}

// ======================================================== عناصر فوق الصفحة

/// نقطة الزاوية لتغيير الحجم (مربع النص المحدد والملاحظة المحددة).
final class CornerDot: UIView {
    init() {
        super.init(frame: CGRect(x: 0, y: 0, width: 44, height: 44))
        backgroundColor = .clear
        let dot = UIView(frame: CGRect(x: 13, y: 13, width: 18, height: 18))
        dot.backgroundColor = UIColor(Palette.navy)
        dot.layer.cornerRadius = 9
        dot.layer.borderColor = UIColor.white.cgColor
        dot.layer.borderWidth = 2
        dot.isUserInteractionEnabled = false
        addSubview(dot)
    }
    required init?(coder: NSCoder) { fatalError() }
}

/// مربع نص: نقرة تفتحه للتعديل (أو تتبع الرابط)، وسحب بالإصبع ينقله، ونقطة الزاوية تغيّر عرضه.
final class TextBoxView: UILabel {
    var onTap: (() -> Void)?
    var onMove: ((CGPoint) -> Void)?
    var onResize: ((CGFloat) -> Void)?
    private var dragStart: CGPoint = .zero
    private var pad: UIEdgeInsets = .zero
    private var startW: CGFloat = 0
    private var corner: CornerDot?

    init(box: TextBox, k: CGFloat, selected: Bool = false) {
        super.init(frame: .zero)
        numberOfLines = 0
        let size = box.size * k
        font = textBoxFont(box, size: size)
        var width = box.w * k
        if box.linkDoc != nil {
            // الرابط شارة بيضاوية بأيقونة رابط (كما في أندرويد)
            let navy = UIColor(Palette.navy)
            let a = NSMutableAttributedString()
            if let icon = UIImage(named: "ph_link")?.withTintColor(navy, renderingMode: .alwaysOriginal) {
                let att = NSTextAttachment()
                att.image = icon
                att.bounds = CGRect(x: 0, y: -size * 0.18, width: size, height: size)
                a.append(NSAttributedString(attachment: att))
                a.append(NSAttributedString(string: " "))
            }
            a.append(NSAttributedString(string: box.text, attributes: [.font: font as Any, .foregroundColor: navy]))
            attributedText = a
            pad = UIEdgeInsets(top: size * 0.25, left: size * 0.6, bottom: size * 0.25, right: size * 0.6)
            layer.backgroundColor = UIColor(Palette.navySoft).cgColor
            layer.borderColor = navy.withAlphaComponent(0.35).cgColor
            layer.borderWidth = 1
            let natural = a.boundingRect(with: CGSize(width: width, height: .greatestFiniteMagnitude), options: [.usesLineFragmentOrigin], context: nil)
            width = min(width, ceil(natural.width) + pad.left + pad.right + 2)
        } else {
            attributedText = textBoxAttributed(box, k: k)
        }
        let fit = sizeThatFits(CGSize(width: width - pad.left - pad.right, height: .greatestFiniteMagnitude))
        frame = CGRect(x: box.x * k, y: box.y * k, width: width, height: max(fit.height, size * 1.4) + pad.top + pad.bottom)
        if box.linkDoc != nil { layer.cornerRadius = min(frame.height / 2, size * 1.1) }
        if selected {
            layer.borderColor = UIColor(Palette.navy).cgColor
            layer.borderWidth = 1.5
            if box.linkDoc == nil { layer.cornerRadius = 4 }
            let c = CornerDot()
            c.center = CGPoint(x: bounds.maxX, y: bounds.maxY)
            c.autoresizingMask = [.flexibleLeftMargin, .flexibleTopMargin]
            let rp = UIPanGestureRecognizer(target: self, action: #selector(resize(_:)))
            rp.delegate = ItemDragPriority.shared
            c.addGestureRecognizer(rp)
            addSubview(c)
            corner = c
        }
        isUserInteractionEnabled = true
        addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(tap)))
        addGestureRecognizer(ItemHold.make())
        let pan = UIPanGestureRecognizer(target: self, action: #selector(pan(_:)))
        pan.allowedTouchTypes = [NSNumber(value: UITouch.TouchType.direct.rawValue)]
        pan.delegate = ItemDragPriority.shared
        addGestureRecognizer(pan)
    }

    required init?(coder: NSCoder) { fatalError() }

    override func drawText(in rect: CGRect) { super.drawText(in: rect.inset(by: pad)) }

    override func point(inside point: CGPoint, with event: UIEvent?) -> Bool {
        if let c = corner, c.frame.contains(point) { return true }
        return super.point(inside: point, with: event)
    }

    override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? {
        if let c = corner, c.frame.contains(point) { return c }
        return super.hitTest(point, with: event)
    }

    @objc private func tap() { onTap?() }

    @objc private func resize(_ g: UIPanGestureRecognizer) {
        if g.state == .began { startW = frame.width }
        let w = max(30, startW + g.translation(in: superview).x)
        switch g.state {
        case .changed: frame.size.width = w
        case .ended: onResize?(w)
        default: frame.size.width = startW
        }
    }

    @objc private func pan(_ g: UIPanGestureRecognizer) {
        let t = g.translation(in: superview)
        if g.state == .began { NotificationCenter.default.post(name: .itemDragBegan, object: nil) }
        switch g.state {
        case .changed: transform = CGAffineTransform(translationX: t.x, y: t.y)
        case .ended:
            transform = .identity
            onMove?(t)
        default: transform = .identity
        }
    }
}

/// الشريط الصغير فوق مربع الكتابة (نفس InlineChip في أندرويد): Aa، A−، A+، حذف، ✓ تم.
final class InlineMiniBar: UIView {
    var onAction: ((Int) -> Void)?
    private let stack = UIStackView()

    init() {
        super.init(frame: .zero)
        backgroundColor = .white
        layer.cornerRadius = 12
        layer.shadowColor = UIColor.black.cgColor
        layer.shadowOpacity = 0.18
        layer.shadowRadius = 6
        layer.shadowOffset = CGSize(width: 0, height: 2)
        stack.axis = .horizontal
        stack.spacing = 4
        stack.semanticContentAttribute = .forceLeftToRight
        let titles = ["Aa", "A−", "A+", L("حذف", "Delete"), "✓ " + L("تم", "Done")]
        for (i, t) in titles.enumerated() {
            let b = UIButton(type: .system)
            b.tag = i
            b.setTitle(t, for: .normal)
            b.titleLabel?.font = Fonts.ui(14, bold: i == 4)
            b.contentEdgeInsets = UIEdgeInsets(top: 6, left: 10, bottom: 6, right: 10)
            b.layer.cornerRadius = 9
            if i == 4 {
                b.backgroundColor = UIColor(Palette.navy)
                b.setTitleColor(.white, for: .normal)
            } else {
                b.backgroundColor = UIColor(argb: 0xFFEEF0F3)
                b.setTitleColor(i == 3 ? UIColor(Palette.danger) : UIColor(Palette.navy), for: .normal)
            }
            b.addTarget(self, action: #selector(hit(_:)), for: .touchUpInside)
            stack.addArrangedSubview(b)
        }
        addSubview(stack)
    }

    required init?(coder: NSCoder) { fatalError() }

    func fitting() -> CGSize {
        let s = stack.systemLayoutSizeFitting(UIView.layoutFittingCompressedSize)
        return CGSize(width: s.width + 10, height: s.height + 10)
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        stack.frame = bounds.insetBy(dx: 5, dy: 5)
    }

    @objc private func hit(_ b: UIButton) { onAction?(b.tag) }
}

/// الكتابة بلوحة المفاتيح داخل ملاحظة لاصقة.
final class NoteTextEditor: UITextView, UITextViewDelegate {
    var onEnd: ((String) -> Void)?
    private var done = false

    init(frame: CGRect) {
        super.init(frame: frame, textContainer: nil)
        backgroundColor = UIColor.white.withAlphaComponent(0.5)
        textColor = UIColor(argb: 0xFF1F2933)
        textContainerInset = .zero
        textContainer.lineFragmentPadding = 0
        layer.cornerRadius = 3
        delegate = self
    }

    required init?(coder: NSCoder) { fatalError() }

    func commit() {
        guard !done else { return }
        done = true
        onEnd?(text ?? "")
    }

    func textViewDidEndEditing(_ textView: UITextView) { commit() }
}

/// الصور معكوسة الألوان للقراءة الليلية (الطبقة الليلية تعكسها ثانيةً فتظهر بألوانها).
enum NightImages {
    private static let cache = NSCache<NSString, UIImage>()

    static func inverted(_ key: String, _ img: UIImage?) -> UIImage? {
        guard let img = img else { return nil }
        if let c = cache.object(forKey: key as NSString) { return c }
        let maxSide: CGFloat = 1600
        let sc = min(1, maxSide / max(1, max(img.size.width, img.size.height) * img.scale))
        let size = CGSize(width: img.size.width * sc, height: img.size.height * sc)
        let fmt = UIGraphicsImageRendererFormat()
        fmt.scale = img.scale
        fmt.opaque = false
        let rect = CGRect(origin: .zero, size: size)
        let out = UIGraphicsImageRenderer(size: size, format: fmt).image { ctx in
            img.draw(in: rect)
            ctx.cgContext.setBlendMode(.difference)
            UIColor.white.setFill()
            ctx.cgContext.fill(rect)
            // يبقى شفافًا ما كان شفافًا
            img.draw(in: rect, blendMode: .destinationIn, alpha: 1)
        }
        cache.setObject(out, forKey: key as NSString)
        return out
    }
}

/// ملاحظة لاصقة.
final class StickyNoteView: UIView {
    var onTap: (() -> Void)?
    var onMove: ((CGPoint) -> Void)?
    var onResize: ((CGSize) -> Void)?
    private var corner: CornerDot?
    private var startSize: CGSize = .zero

    override func point(inside point: CGPoint, with event: UIEvent?) -> Bool {
        if let c = corner, c.frame.contains(point) { return true }
        return super.point(inside: point, with: event)
    }

    override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? {
        if let c = corner, c.frame.contains(point) { return c }
        return super.hitTest(point, with: event)
    }

    @objc private func resize(_ g: UIPanGestureRecognizer) {
        if g.state == .began { startSize = frame.size }
        let t = g.translation(in: superview)
        let size = CGSize(width: max(40, startSize.width + t.x), height: max(40, startSize.height + t.y))
        switch g.state {
        case .changed: frame.size = size
        case .ended: onResize?(size)
        default: frame.size = startSize
        }
    }

    /// الملاحظة بنمطها (سادة، شريط، أسطر، مربعات)، وكتابة القلم عليها، ونصها، والاسم عليها.
    init(note: StickyNote, k: CGFloat, selected: Bool = false) {
        let collapsed = note.collapsed
        let side: CGFloat = 34 * k
        super.init(frame: collapsed
                   ? CGRect(x: note.x * k, y: note.y * k, width: side, height: side)
                   : CGRect(x: note.x * k, y: note.y * k, width: note.w * k, height: note.h * k))
        backgroundColor = UIColor(argb: note.color)
        layer.cornerRadius = collapsed ? 8 : 4
        layer.shadowColor = UIColor.black.cgColor
        layer.shadowOpacity = 0.18
        layer.shadowRadius = 4
        layer.shadowOffset = CGSize(width: 0, height: 2)
        if selected {
            layer.borderColor = UIColor(Palette.navy).cgColor
            layer.borderWidth = 1.5
        }
        if collapsed {
            let iv = UIImageView(image: UIImage(named: "ph_sticky_note")?.withRenderingMode(.alwaysTemplate))
            iv.tintColor = UIColor(argb: 0xFF6B4E00)
            iv.frame = bounds.insetBy(dx: 7, dy: 7)
            iv.contentMode = .scaleAspectFit
            addSubview(iv)
        } else {
            let w = bounds.width, h = bounds.height
            let paper = UIView(frame: bounds)
            paper.isUserInteractionEnabled = false
            let lines = CAShapeLayer()
            let path = UIBezierPath()
            let step = max(8, w * 0.1)
            switch note.style {
            case 1:
                let bar = UIView(frame: CGRect(x: 0, y: 0, width: max(5, w * 0.05), height: h))
                bar.backgroundColor = UIColor.black.withAlphaComponent(0.12)
                paper.addSubview(bar)
            case 2:
                var y = step * 1.6
                while y < h - 4 { path.move(to: CGPoint(x: w * 0.06, y: y)); path.addLine(to: CGPoint(x: w * 0.94, y: y)); y += step }
            case 3:
                var y = step
                while y < h { path.move(to: CGPoint(x: 0, y: y)); path.addLine(to: CGPoint(x: w, y: y)); y += step }
                var x = step
                while x < w { path.move(to: CGPoint(x: x, y: 0)); path.addLine(to: CGPoint(x: x, y: h)); x += step }
            default: break
            }
            lines.path = path.cgPath
            lines.strokeColor = UIColor.black.withAlphaComponent(0.14).cgColor
            lines.lineWidth = 0.8
            paper.layer.addSublayer(lines)
            addSubview(paper)
            if !note.text.isEmpty || note.ink == nil {
                let l = UILabel(frame: bounds.insetBy(dx: w * 0.07, dy: w * 0.07))
                l.numberOfLines = 0
                l.font = Fonts.ui(max(9, note.w * k * 0.075))
                l.textColor = UIColor(argb: 0xFF1F2933)
                l.text = note.text.isEmpty ? L("اكتب بالقلم هنا", "Write here with your pen") : note.text
                l.alpha = note.text.isEmpty ? 0.45 : 1
                l.sizeToFit()
                l.frame.size.width = w * 0.86
                addSubview(l)
            }
            // كتابة القلم على الملاحظة (بنقاط الملاحظة)
            if let raw = note.ink, let d = InkDrawing.load(raw), !d.strokes.isEmpty {
                let iv = UIImageView(frame: bounds)
                let scaled = d.transformed(using: CGAffineTransform(scaleX: k, y: k))
                iv.image = scaled.lightImage(from: bounds, scale: UIScreen.main.scale * 2)
                iv.isUserInteractionEnabled = false
                addSubview(iv)
            }
            if !note.author.isEmpty {
                let a = UILabel()
                a.font = Fonts.ui(max(7, note.w * k * 0.055))
                a.textColor = UIColor.black.withAlphaComponent(0.5)
                a.text = "— " + note.author
                a.sizeToFit()
                a.frame.origin = CGPoint(x: w - a.frame.width - w * 0.05, y: h - a.frame.height - w * 0.03)
                addSubview(a)
            }
        }
        // الملاحظة المحددة: نقطة الزاوية تغيّر حجمها
        if selected && !collapsed {
            let c = CornerDot()
            c.center = CGPoint(x: bounds.maxX, y: bounds.maxY)
            c.autoresizingMask = [.flexibleLeftMargin, .flexibleTopMargin]
            let rp = UIPanGestureRecognizer(target: self, action: #selector(resize(_:)))
            rp.delegate = ItemDragPriority.shared
            c.addGestureRecognizer(rp)
            addSubview(c)
            corner = c
        }
        addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(tap)))
        if gestureRecognizers?.contains(where: { $0 is UILongPressGestureRecognizer }) != true { addGestureRecognizer(ItemHold.make()) }
        let pan = UIPanGestureRecognizer(target: self, action: #selector(pan(_:)))
        pan.allowedTouchTypes = [NSNumber(value: UITouch.TouchType.direct.rawValue)]
        pan.delegate = ItemDragPriority.shared
        addGestureRecognizer(pan)
    }

    required init?(coder: NSCoder) { fatalError() }

    @objc private func tap() { onTap?() }

    @objc private func pan(_ g: UIPanGestureRecognizer) {
        let t = g.translation(in: superview)
        if g.state == .began { NotificationCenter.default.post(name: .itemDragBegan, object: nil) }
        switch g.state {
        case .changed: transform = CGAffineTransform(translationX: t.x, y: t.y)
        case .ended:
            transform = .identity
            onMove?(t)
        default: transform = .identity
        }
    }
}

/// إطار تحديد الصورة: سحب ينقلها، والمقبض يغيّر حجمها، وزر الحذف.
final class ImageSelectionView: UIView {
    /// ما يشغله مقبض التدوير خارج الإطار.
    static let reach: CGFloat = 50
    private static let stem: CGFloat = 30
    private static let minSide: CGFloat = 24

    /// أثناء الحركة، ثم عند رفع الإصبع: الوسط والحجم والزاوية (راديان).
    var onLive: ((CGPoint, CGSize, CGFloat) -> Void)?
    var onChange: ((CGPoint, CGSize, CGFloat) -> Void)?
    /// السحب فوق المستند الآخر: true فتبقى الصورة هنا في مكانها.
    var onCarry: ((UIPanGestureRecognizer, CGSize, CGFloat) -> Bool)?
    private(set) var angle: CGFloat
    /// حدود الصفحة: ما خرج عنها لا يُلمس، فينتقل مقبض التدوير إلى الجهة الأخرى.
    private let area: CGRect
    private var start: (center: CGPoint, size: CGSize, angle: CGFloat, touch: CGPoint) = (.zero, .zero, 0, .zero)
    private var corners: [UIView] = []
    private let line = UIView()
    private let turn = UIView(frame: CGRect(x: 0, y: 0, width: 44, height: 44))
    private var turnOnTop = false

    init(frame: CGRect, angle: CGFloat, area: CGRect) {
        self.angle = angle
        self.area = area
        super.init(frame: frame)
        let blue = UIColor(Color(hex: 0xFF1265DB))
        layer.borderColor = blue.cgColor
        layer.borderWidth = 1.5
        backgroundColor = .clear
        clipsToBounds = false
        accessibilityIdentifier = "image-frame"
        let move = UIPanGestureRecognizer(target: self, action: #selector(dragMove(_:)))
        move.delegate = ItemDragPriority.shared
        addGestureRecognizer(move)
        addGestureRecognizer(ItemHold.make())
        let pinch = UIPinchGestureRecognizer(target: self, action: #selector(pinch(_:)))
        pinch.delegate = ItemDragPriority.shared
        addGestureRecognizer(pinch)
        line.backgroundColor = blue
        line.isUserInteractionEnabled = false
        addSubview(line)
        for _ in 0..<4 {
            let h = Self.handle(dot: 14, fill: .white, ring: blue)
            let g = UIPanGestureRecognizer(target: self, action: #selector(resize(_:)))
            g.delegate = ItemDragPriority.shared
            h.addGestureRecognizer(g)
            addSubview(h)
            corners.append(h)
        }
        Self.fill(turn, dot: 20, fill: blue, ring: .white)
        let g = UIPanGestureRecognizer(target: self, action: #selector(rotate(_:)))
        g.delegate = ItemDragPriority.shared
        turn.addGestureRecognizer(g)
        addSubview(turn)
        transform = CGAffineTransform(rotationAngle: angle)
        pickSide()
    }

    required init?(coder: NSCoder) { fatalError() }

    private static func handle(dot: CGFloat, fill: UIColor, ring: UIColor) -> UIView {
        let v = UIView(frame: CGRect(x: 0, y: 0, width: 44, height: 44))
        Self.fill(v, dot: dot, fill: fill, ring: ring)
        return v
    }

    private static func fill(_ v: UIView, dot: CGFloat, fill: UIColor, ring: UIColor) {
        let d = UIView(frame: CGRect(x: 22 - dot / 2, y: 22 - dot / 2, width: dot, height: dot))
        d.backgroundColor = fill
        d.layer.cornerRadius = dot / 2
        d.layer.borderWidth = 2.5
        d.layer.borderColor = ring.cgColor
        d.isUserInteractionEnabled = false
        v.addSubview(d)
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        let w = bounds.width, h = bounds.height
        for (i, c) in corners.enumerated() { c.center = CGPoint(x: i % 2 == 0 ? 0 : w, y: i < 2 ? 0 : h) }
        turn.center = CGPoint(x: w / 2, y: turnOnTop ? -Self.stem : h + Self.stem)
        line.frame = CGRect(x: w / 2 - 0.75, y: turnOnTop ? -Self.stem : h, width: 1.5, height: Self.stem)
    }

    /// المقبض تحت الصورة، أو فوقها إن خرج مكانه عن الصفحة.
    private func pickSide() {
        func spot(_ top: Bool) -> CGPoint {
            let d = bounds.height / 2 + Self.stem
            let v = CGPoint(x: 0, y: top ? -d : d).applying(CGAffineTransform(rotationAngle: angle))
            return CGPoint(x: center.x + v.x, y: center.y + v.y)
        }
        let safe = area.insetBy(dx: 12, dy: 12)
        turnOnTop = !safe.contains(spot(false)) && safe.contains(spot(true))
        setNeedsLayout()
    }

    /// المقابض تبرز خارج الإطار: تُلمس هناك أيضًا. وفي الصورة الصغيرة يبقى وسطها للسحب.
    override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? {
        let near = ([turn] + corners).map { ($0, hypot($0.center.x - point.x, $0.center.y - point.y)) }.min { $0.1 < $1.1 }
        if let (v, d) = near, d <= 24 {
            let c = CGPoint(x: bounds.midX, y: bounds.midY)
            if v === turn || d < hypot(c.x - point.x, c.y - point.y) { return v }
        }
        return bounds.contains(point) ? self : nil
    }

    override func point(inside point: CGPoint, with event: UIEvent?) -> Bool {
        bounds.contains(point) || ([turn] + corners).contains { hypot($0.center.x - point.x, $0.center.y - point.y) <= 24 }
    }

    private func begin(_ g: UIGestureRecognizer) {
        start = (center, bounds.size, angle, g.location(in: superview))
    }

    private func set(_ c: CGPoint, _ size: CGSize, _ a: CGFloat) {
        center = c
        bounds.size = size
        angle = a
        transform = CGAffineTransform(rotationAngle: a)
        layoutIfNeeded()
        onLive?(c, size, a)
    }

    /// رُفع الإصبع: يُحفظ. قُطعت الحركة: ترجع كما كانت.
    private func finish(_ g: UIGestureRecognizer) {
        switch g.state {
        case .ended: onChange?(center, bounds.size, angle)
        case .cancelled, .failed: set(start.center, start.size, start.angle)
        default: break
        }
    }

    private func scaled(_ f: CGFloat) -> CGSize {
        let least = Self.minSide / max(1, min(start.size.width, start.size.height))
        let most = max(1, area.width * 1.5 / max(1, start.size.width))
        let k = min(max(f, min(1, least)), most)
        return CGSize(width: start.size.width * k, height: start.size.height * k)
    }

    @objc private func dragMove(_ g: UIPanGestureRecognizer) {
        if g.state == .began { begin(g); NotificationCenter.default.post(name: .itemDragBegan, object: nil) }
        if onCarry?(g, start.size, start.angle) == true { return set(start.center, start.size, start.angle) }
        let t = g.translation(in: superview)
        set(CGPoint(x: start.center.x + t.x, y: start.center.y + t.y), start.size, start.angle)
        finish(g)
    }

    @objc private func pinch(_ g: UIPinchGestureRecognizer) {
        if g.state == .began { begin(g) }
        set(start.center, scaled(g.scale), start.angle)
        finish(g)
    }

    /// سحب أي زاوية: الزاوية المقابلة تبقى مكانها، والنسبة ثابتة.
    @objc private func resize(_ g: UIPanGestureRecognizer) {
        guard let i = corners.firstIndex(where: { $0 === g.view }) else { return }
        if g.state == .began { begin(g) }
        let turnBy = CGAffineTransform(rotationAngle: start.angle)
        let sx: CGFloat = i % 2 == 0 ? -1 : 1, sy: CGFloat = i < 2 ? -1 : 1
        let diag = CGPoint(x: sx * start.size.width, y: sy * start.size.height).applying(turnBy)
        let t = g.translation(in: superview)
        let f = 1 + (t.x * diag.x + t.y * diag.y) / max(1, diag.x * diag.x + diag.y * diag.y)
        let size = scaled(f)
        let grow = CGPoint(x: sx * (size.width - start.size.width) / 2, y: sy * (size.height - start.size.height) / 2).applying(turnBy)
        set(CGPoint(x: start.center.x + grow.x, y: start.center.y + grow.y), size, start.angle)
        finish(g)
    }

    @objc private func rotate(_ g: UIPanGestureRecognizer) {
        if g.state == .began { begin(g) }
        let p = g.location(in: superview), c = start.center
        let by = atan2(p.y - c.y, p.x - c.x) - atan2(start.touch.y - c.y, start.touch.x - c.x)
        let deg = ImageItem.snapped((start.angle + by) * 180 / .pi)
        let old = ImageItem.snapped(angle * 180 / .pi)
        if deg != old, deg.truncatingRemainder(dividingBy: 90) == 0 { UISelectionFeedbackGenerator().selectionChanged() }
        set(c, start.size, deg * .pi / 180)
        finish(g)
    }
}

/// سحب عنصر على الصفحة (صورة، ملصق، نص، ملاحظة) يسبق تمرير الصفحة وتكبيرها: كان التمرير يأخذ السحب
/// فيتحرك المستند بدل العنصر.
final class ItemDragPriority: NSObject, UIGestureRecognizerDelegate {
    static let shared = ItemDragPriority()

    func gestureRecognizer(_ g: UIGestureRecognizer, shouldBeRequiredToFailBy other: UIGestureRecognizer) -> Bool {
        other.view is UIScrollView
    }
}

// ======================================================== الإفلات من الدرج

extension PageOverlayView: UIDropInteractionDelegate {
    func dropInteraction(_ interaction: UIDropInteraction, canHandle session: UIDropSession) -> Bool {
        session.canLoadObjects(ofClass: NSString.self) || session.canLoadObjects(ofClass: UIImage.self)
    }

    func dropInteraction(_ interaction: UIDropInteraction, sessionDidEnter session: UIDropSession) { setDropHighlight(true) }
    func dropInteraction(_ interaction: UIDropInteraction, sessionDidExit session: UIDropSession) { setDropHighlight(false) }
    func dropInteraction(_ interaction: UIDropInteraction, sessionDidEnd session: UIDropSession) { setDropHighlight(false) }

    func dropInteraction(_ interaction: UIDropInteraction, sessionDidUpdate session: UIDropSession) -> UIDropProposal {
        UIDropProposal(operation: .copy)
    }

    func dropInteraction(_ interaction: UIDropInteraction, performDrop drop: UIDropSession) {
        setDropHighlight(false)
        guard let s = session, let idx = s.index(of: pageId) else { return }
        let p = drop.location(in: content)
        let at = CGPoint(x: p.x / max(0.0001, k), y: p.y / max(0.0001, k))
        if drop.canLoadObjects(ofClass: NSString.self) {
            _ = drop.loadObjects(ofClass: NSString.self) { items in
                guard let str = (items.first as? NSString) as String?, str.hasPrefix(StickerDragPrefix) else { return }
                DispatchQueue.main.async { s.insertSticker(String(str.dropFirst(StickerDragPrefix.count)), page: idx, at: at) }
            }
        } else {
            _ = drop.loadObjects(ofClass: UIImage.self) { items in
                let imgs = items.compactMap { $0 as? UIImage }
                DispatchQueue.main.async {
                    for (i, img) in imgs.enumerated() { s.insertImage(img, page: idx, at: at, index: i, select: i == imgs.count - 1) }
                }
            }
        }
    }
}


extension Notification.Name {
    /// بدأ سحب عنصر (مربع نص، ملاحظة، صورة): يختفي شريطه.
    static let itemDragBegan = Notification.Name("itemDragBegan")
    /// ضغطة مطوّلة على العنصر المحدد: يظهر شريطه مرة أخرى.
    static let itemHold = Notification.Name("itemHold")
}

/// ضغطة مطوّلة على عنصر محدد تُظهر شريطه (تعمل مع السحب والنقر دون أن تمنعهما).
final class ItemHold: NSObject, UIGestureRecognizerDelegate {
    static let shared = ItemHold()
    static func make() -> UILongPressGestureRecognizer {
        let g = UILongPressGestureRecognizer(target: shared, action: #selector(hold(_:)))
        g.minimumPressDuration = 0.45
        g.cancelsTouchesInView = false
        g.delegate = shared
        return g
    }
    @objc private func hold(_ g: UILongPressGestureRecognizer) {
        if g.state == .began { NotificationCenter.default.post(name: .itemHold, object: nil) }
    }
    func gestureRecognizer(_ g: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith o: UIGestureRecognizer) -> Bool { true }
}


/// سحب مقبض تحديد النص: يفشل فورًا إن لم تبدأ اللمسة على مقبض، فلا يؤخّر التمرير،
/// وإن بدأت عليه فالتمرير ينتظره (لا تتحرك الصفحة أثناء سحب المقبض).
final class KnobPan: UIPanGestureRecognizer, UIGestureRecognizerDelegate {
    var hit: ((CGPoint) -> Int?)?
    private(set) var which = -1

    override init(target: Any?, action: Selector?) {
        super.init(target: target, action: action)
        maximumNumberOfTouches = 1
        delegate = self
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
        guard touches.count == 1, let t = touches.first, let v = view, let w = hit?(t.location(in: v)) else {
            state = .failed
            return
        }
        which = w
        super.touchesBegan(touches, with: event)
    }

    func gestureRecognizer(_ g: UIGestureRecognizer, shouldBeRequiredToFailBy other: UIGestureRecognizer) -> Bool {
        // تمرير العارض وتكبيره ينتظران المقبض
        other.view is UIScrollView
    }
}
