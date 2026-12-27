import SwiftUI
import PDFKit
import Combine

/// عارض PDF من النظام (تمرير وتكبير وحدّة بأي تكبير)، وفوق كل صفحة طبقة الكتابة الخاصة بها.
struct PDFReaderView: UIViewRepresentable {
    @ObservedObject var session: DocSession
    @EnvironmentObject var app: AppController
    /// ما يغطيه شريط الأدوات العائم من أعلى العارض (بلا تبويبات): الصفحة تمر تحته ولا تبدأ خلفه.
    var topInset: CGFloat = 0

    func makeCoordinator() -> PDFCoordinator { PDFCoordinator(session) }

    func makeUIView(context: Context) -> ReaderHostView {
        let host = ReaderHostView()
        host.topInset = topInset
        host.docId = session.id
        let v = host.pdfView
        v.displayMode = .singlePageContinuous
        v.displayDirection = .vertical
        v.autoScales = true
        v.pageShadowsEnabled = true
        v.pageBreakMargins = UIEdgeInsets(top: 10, left: 10, bottom: 14, right: 10)
        v.backgroundColor = UIColor(Palette.readerDesk)
        v.pageOverlayViewProvider = context.coordinator
        v.isInMarkupMode = true
        let c = context.coordinator, s = session
        host.build = { [weak host] in
            guard let host else { return }
            host.pdfView.document = s.pdf
            c.attach(host)
        }
        if let p = PagePictures.shared.get(s) {
            // صورة ما كان ظاهرًا تظهر فورًا؛ والعارض الحي يُبنى بعد أن يتوقف النقر بين التبويبات
            host.showCover(p)
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.2) { [weak host] in host?.buildNow() }
        } else {
            host.buildNow()
        }
        return host
    }

    func updateUIView(_ host: ReaderHostView, context: Context) {
        host.pdfView.backgroundColor = Self.desk(UIColor(Palette.readerDesk), night: app.nightPages)
        host.night.isHidden = !app.nightPages
        host.topInset = topInset
        context.coordinator.setNight(app.nightPages)
        context.coordinator.refreshTools()
    }
}

extension PDFReaderView {
    /// لون ما حول الصفحة. طبقة القراءة الليلية تعكس كل ما تحتها، فاللون الداكن يُعكس مسبقًا كي يبقى داكنًا (كان يظهر أبيض).
    static func desk(_ c: UIColor, night: Bool) -> UIColor {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        guard night, c.getRed(&r, green: &g, blue: &b, alpha: &a), r + g + b < 1.5 else { return c }
        return UIColor(red: 1 - r, green: 1 - g, blue: 1 - b, alpha: 1)
    }
}

/// المضيف: عارض PDF وطبقة القراءة الليلية فوقه.
final class ReaderHostView: UIView {
    let pdfView = PDFView()
    let night = UIView()

    override init(frame: CGRect) {
        super.init(frame: frame)
        addSubview(pdfView)
        night.isUserInteractionEnabled = false
        night.backgroundColor = .white
        night.layer.compositingFilter = "differenceBlendMode"
        night.isHidden = true
        addSubview(night)
        // النقر المزدوج على Apple Pencil
        let pencil = UIPencilInteraction()
        pencil.delegate = PencilDelegate.shared
        addInteraction(pencil)
    }

    required init?(coder: NSCoder) { fatalError() }

    /// هامش أعلى المحتوى. صفر: لا نلمس هوامش العارض.
    var docId: String?
    var topInset: CGFloat = 0 { didSet { if topInset != oldValue { applyInset() } } }
    private var ownInset: CGFloat = 0

    /// يضع الهامش، ويعيده إن غيّره PDFKit. وما كان على أول المستند يبقى على أوله.
    func applyInset() {
        guard topInset > 0 || ownInset > 0, let sv = PDFCoordinator.scrollView(in: pdfView) else { return }
        let now = sv.contentInset.top
        let want = now == ownInset ? topInset : max(now, topInset)
        ownInset = want
        guard now != want else { return }
        let atTop = sv.contentOffset.y <= 1 - sv.adjustedContentInset.top
        sv.contentInset.top = want
        sv.verticalScrollIndicatorInsets.top = want
        if atTop { sv.contentOffset.y = -sv.adjustedContentInset.top }
    }

    /// بناء العارض الحي (مرة واحدة).
    var build: (() -> Void)?
    /// صورة آخر ما ظهر، فوق العارض حتى يُرسم.
    private(set) var cover: UIImageView?
    private var coverSize = CGSize.zero

    func showCover(_ p: PagePicture) {
        let v = UIImageView(image: p.image)
        v.accessibilityIdentifier = "page-cover"
        addSubview(v)
        cover = v
        coverSize = p.place.size
    }

    func buildNow() {
        guard let b = build else { return }
        build = nil
        b()
        guard cover != nil else { return }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) { [weak self] in self?.dropCover(animated: true) }
    }

    func dropCover(animated: Bool = false) {
        guard let v = cover else { return }
        cover = nil
        guard animated else { v.removeFromSuperview(); return }
        UIView.animate(withDuration: 0.12, animations: { v.alpha = 0 }) { _ in v.removeFromSuperview() }
    }

    /// أول لمسة: الصفحة الحية هي التي تستجيب.
    override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? {
        if event?.type == .touches, cover != nil {
            buildNow()
            dropCover()
        }
        return super.hitTest(point, with: event)
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        widthWillChange()
        pdfView.frame = bounds
        applyInset()
        night.frame = bounds
        if let v = cover, bounds.width > 0 {
            // تغيّر حجم العارض (دوران، درج): الصورة لم تعد تطابقه
            if abs(coverSize.width - bounds.width) < 1 && abs(coverSize.height - bounds.height) < 1 { v.frame = bounds } else {
                buildNow()
                dropCover()
            }
        }
        // سقف للتكبير (5× عرض الصفحة) حتى لا تتجاوز طبقة الحبر الذاكرة المعقولة
        let fit = pdfView.scaleFactorForSizeToFit
        if fit > 0, abs(pdfView.maxScaleFactor - fit * 5) > 0.001 {
            pdfView.maxScaleFactor = fit * 5
            pdfView.minScaleFactor = fit * 0.5
        }
        if fit > 0 { fitScale = fit }
    }

    // ---------- تغيّر العرض (فاصل الشاشة المقسومة) ----------

    private var fitScale: CGFloat = 0
    private var refit: DispatchWorkItem?

    /// صفحة كانت تملأ العرض تعود فتملؤه بعد أن يستقر العرض الجديد؛ والتكبير الذي اختاره المستخدم يبقى.
    private func widthWillChange() {
        let old = pdfView.frame.width
        guard old > 1, bounds.width > 1, abs(old - bounds.width) > 0.5 else { return }
        let filled = refit != nil || pdfView.autoScales || (fitScale > 0 && abs(pdfView.scaleFactor / fitScale - 1) < 0.01)
        guard filled else { return }
        refit?.cancel()
        let w = DispatchWorkItem { [weak self] in
            self?.refit = nil
            self?.fillWidth()
        }
        refit = w
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.12, execute: w)
    }

    private func fillWidth() {
        let fit = pdfView.scaleFactorForSizeToFit
        guard fit > 0, abs(pdfView.scaleFactor / fit - 1) > 0.005, let sv = PDFCoordinator.scrollView(in: pdfView) else { return }
        let top = sv.adjustedContentInset.top
        let at = (sv.contentOffset.y + top) / max(1, sv.contentSize.height)
        pdfView.scaleFactor = fit
        pdfView.autoScales = true
        pdfView.layoutIfNeeded()
        let end = max(-top, sv.contentSize.height - sv.bounds.height + sv.adjustedContentInset.bottom)
        sv.setContentOffset(CGPoint(x: 0, y: min(max(-top, at * sv.contentSize.height - top), end)), animated: false)
    }
}

final class PencilDelegate: NSObject, UIPencilInteractionDelegate {
    static let shared = PencilDelegate()
    func pencilInteractionDidTap(_ interaction: UIPencilInteraction) {
        AppController.shared.penDoubleTap()
    }
}

final class PDFCoordinator: NSObject, PDFPageOverlayViewProvider {
    let session: DocSession
    weak var host: ReaderHostView?
    private var overlays: [String: PageOverlayView] = [:]
    private var bag: Set<AnyCancellable> = []
    private var lastToolKey = ""
    private var fitWidth = true

    init(_ s: DocSession) { session = s }

    var pdfView: PDFView? { host?.pdfView }

    func attach(_ h: ReaderHostView) {
        host = h
        shownNav = session.hitNav
        let v = h.pdfView
        NotificationCenter.default.publisher(for: .PDFViewPageChanged, object: v)
            .sink { [weak self] _ in self?.pageChanged() }.store(in: &bag)
        NotificationCenter.default.publisher(for: .PDFViewScaleChanged, object: v)
            .sink { [weak self] _ in self?.scaleChanged() }.store(in: &bag)
        NotificationCenter.default.publisher(for: .PDFViewVisiblePagesChanged, object: v)
            .sink { [weak self] _ in self?.scheduleSharpen(0.1) }.store(in: &bag)
        session.goToHook = { [weak self] i in self?.go(i) }
        session.zoomHook = { [weak self] f in self?.zoom(f) }
        session.demoInkHook = { [weak self] idx, strokes in
            guard let self = self, let pid = self.session.pageId(idx), let o = self.overlays[pid] else { return }
            strokes.forEach { o.canvas.demoStroke($0) }
        }
        session.demoLaserHook = { [weak self] idx, pts in
            guard let self = self, let pid = self.session.pageId(idx), let o = self.overlays[pid] else { return }
            o.demoLaser(pts)
        }
        session.fitHook = { [weak self] in self?.fit() }
        session.captureHook = { [weak self] in self?.capture() }
        session.reloadHook = { [weak self] in self?.reload() }
        session.applyInkHook = { [weak self] pid, d in self?.overlays[pid]?.setDrawing(d) }
        session.visibleCenterHook = { [weak self] i in self?.visibleCenter(i) }
        session.anchorHook = { [weak self] a in self?.windowRect(a) }
        session.viewportHook = { [weak self] in
            guard let v = self?.pdfView else { return nil }
            return v.convert(self?.clear ?? v.bounds, to: nil)
        }
        // الأشرطة فوق العناصر تتبعها مع التمرير والتكبير
        DispatchQueue.main.async { [weak self] in
            guard let self, let v = self.pdfView, let sv = PDFCoordinator.scrollView(in: v) else { return }
            sv.publisher(for: \.contentOffset).sink { [weak self] _ in self?.session.geo.tick &+= 1; self?.noteScroll() }.store(in: &self.bag)
            self.host?.applyInset()
            sv.publisher(for: \.contentInset).sink { [weak self] _ in self?.host?.applyInset() }.store(in: &self.bag)
        }
        session.scrubHook = { [weak self] f in self?.scrub(f) }
        session.trayDropHook = { [weak self] wp, done in
            guard let self, let v = self.pdfView else { return nil }
            var hit: (Int, CGPoint)? = nil
            if let wp {
                let p = v.convert(wp, from: nil)
                if self.clear.contains(p) { hit = self.pagePoint(p) }
            }
            self.highlightDrop(done ? nil : hit.flatMap { self.session.pageId($0.0) })
            return hit
        }
        session.$wordSel.receive(on: RunLoop.main)
            .sink { [weak self] _ in self?.overlays.values.forEach { $0.showWordSel() } }.store(in: &bag)
        // سحب ملصق أو صورة من الدرج وإفلاتها على الصفحة في مكانها
        h.addInteraction(UIDropInteraction(delegate: self))
        // أي تغيير في البيانات (تراجع، حذف تمييز من الدرج...) يعيد رسم عناصر الصفحات الظاهرة
        session.$data.dropFirst().receive(on: RunLoop.main)
            .sink { [weak self] _ in self?.overlays.values.forEach { $0.reloadItems() } }.store(in: &bag)
        AutoFont.shared.$insertTarget.receive(on: RunLoop.main)
            .sink { [weak self] _ in self?.overlays.values.forEach { $0.showInsert() } }.store(in: &bag)
        session.$lassoSel.receive(on: RunLoop.main)
            .sink { [weak self] _ in self?.overlays.values.forEach { $0.refreshLasso() } }.store(in: &bag)
        session.$lassoArea.receive(on: RunLoop.main)
            .sink { [weak self] _ in self?.overlays.values.forEach { $0.refreshLasso() } }.store(in: &bag)
        session.$selectedImage.dropFirst().receive(on: RunLoop.main)
            .sink { [weak self] _ in self?.overlays.values.forEach { $0.reloadItems() } }.store(in: &bag)
        // تحديد نص الكتاب يظهر في العارض
        session.$textSel.receive(on: RunLoop.main)
            .sink { [weak self] sel in
                guard let v = self?.pdfView else { return }
                // التظليل تتولاه طبقات الصفحات (showTextSel): لا تظليل مزدوج من PDFKit
                v.clearSelection()
                self?.overlays.values.forEach { $0.showTextSel() }
            }.store(in: &bag)
        // الكتابة في مربع نص وتحديده
        session.$inlineEditId.combineLatest(session.$selectedBox, session.$selectedNote).dropFirst().receive(on: RunLoop.main)
            .sink { [weak self] _ in self?.overlays.values.forEach { $0.reloadItems() } }.store(in: &bag)
        // نتائج البحث مظللة في الصفحة، والنتيجة الحالية محددة
        session.$searchHits.combineLatest(session.$searchIndex, session.$hitNav).receive(on: RunLoop.main)
            .sink { [weak self] hits, idx, nav in
                guard let self = self, let v = self.pdfView else { return }
                self.highlightNear(force: true)
                // خط اليد والصفحات المقروءة: مستطيلات في طبقة الصفحة
                self.overlays.values.forEach { $0.showSearch(hits, current: idx) }
                if hits.indices.contains(idx), let sel = hits[idx].sel {
                    sel.color = UIColor(argb: 0xFFFFAB40)
                    // نتائج أُضيفت أثناء البحث لا تعيد الصفحة إلى النتيجة الحالية
                    let move = nav != self.shownNav
                    self.shownNav = nav
                    v.setCurrentSelection(sel, animate: move)
                    if move {
                        v.go(to: sel)
                        if self.inset > 0, let pg = sel.pages.first {
                            let top = v.convert(sel.bounds(for: pg), from: pg).minY, room = self.inset + 70
                            if top < room { self.scroll(by: top - room) }
                        }
                    }
                } else {
                    v.clearSelection()
                }
            }.store(in: &bag)
        DispatchQueue.main.async { [weak self] in
            guard let self = self else { return }
            self.place(20)
            self.scaleChanged()
            self.applyScrolling()
        }
    }

    // ---------- الطبقات ----------

    func pdfView(_ view: PDFView, overlayViewFor page: PDFPage) -> UIView? {
        guard let doc = view.document else { return nil }
        let i = doc.index(for: page)
        guard let pid = session.pageId(i) else { return nil }
        if let o = overlays[pid], o.page === page { return o }
        let o = PageOverlayView(pageId: pid, session: session, pdfView: view, page: page, size: session.pageSize(i))
        overlays[pid] = o
        if !session.searchHits.isEmpty { o.showSearch(session.searchHits, current: session.searchIndex) }
        return o
    }

    func pdfView(_ pdfView: PDFView, willDisplayOverlayView overlayView: UIView, for page: PDFPage) {
        if !PageOverlayView.scrollBusy { (overlayView as? PageOverlayView)?.loadInkIfPending() }
        (overlayView as? PageOverlayView)?.showTextSel()
        (overlayView as? PageOverlayView)?.applyTool()
        // الصفحة ظهرت: تُرسم بدقة الشاشة الحالية فورًا، ثم تُراجع بعد استقرارها في مكانها
        (overlayView as? PageOverlayView)?.updateRenderScale()
        scheduleSharpen(0.05)
    }

    func pdfView(_ pdfView: PDFView, willEndDisplayingOverlayView overlayView: UIView, for page: PDFPage) {
        guard let o = overlayView as? PageOverlayView else { return }
        // الكانفاس يحفظ حبره في الجلسة عند كل تغيير، فيمكن إسقاطه
        if overlays[o.pageId] === o { overlays.removeValue(forKey: o.pageId); o.gone() }
    }

    /// يعيد تطبيق الأداة على الصفحات الظاهرة إن تغيّرت.
    func refreshTools() {
        let c = AppController.shared
        // كل ما يغيّر أداة الرسم: ومنه إعدادات الشكل (رؤوس الأسهم، النمط، السماكة، اللون، الزوايا)
        let key = "\(c.tool)|\(c.colorFor(c.tool))|\(c.sizeFor(c.tool))|\(c.lassoActive)|\(c.shapeActive)|\(c.shapeKind)|\(c.textActive)|\(c.stickyActive)|\(c.fingerWrites)|\(c.eraserMode)|\(c.laserMode)"
            + "|\(c.arrowStart)|\(c.arrowEnd)|\(c.shapeStyle)|\(c.shapeSize)|\(c.shapeColor)|\(c.shapeRounded)|\(c.shapeAngles)|\(c.lassoRect)"
            + "|\(c.trayShown || session.trayMode != nil)|\(session.pendingPlace != nil)"
            + "|\(c.shapeFill)|\(c.shapeFillAlpha)|\(c.penStyle)|\(c.penPressure)|\(c.penSharpness)|\(c.penStabilize)|\(c.hlStabilize)|\(c.hlStraight)|\(c.tapeActive)|\(c.readOnly)"
        guard key != lastToolKey else { return }
        lastToolKey = key
        overlays.values.forEach { $0.applyTool() }
        applyScrolling()
    }

    /// التمرير مع أدوات الكتابة (كما في أندرويد): القلم يكتب ولا يحرّك الصفحة،
    /// والإصبع يحرّكها؛ وإن كان الإصبع يكتب فالتحريك بإصبعين.
    func applyScrolling() {
        guard let v = pdfView, let sv = PDFCoordinator.scrollView(in: v) else { return }
        let c = AppController.shared
        // القلم لا يحرّك الصفحة أبدًا (يكتب، أو يرسم الليزر، أو يحدد)؛ الإصبع يحرّكها،
        // وإن كان الإصبع يكتب فالتحريك بإصبعين
        let pan = sv.panGestureRecognizer
        if c.readOnly {
            // وضع القراءة فقط: القلم يمرّر الصفحة كالإصبع، والإصبع يمرّرها بإصبع واحدة
            pan.allowedTouchTypes = [NSNumber(value: UITouch.TouchType.direct.rawValue), NSNumber(value: UITouch.TouchType.pencil.rawValue)]
            pan.minimumNumberOfTouches = 1
            return
        }
        pan.allowedTouchTypes = [NSNumber(value: UITouch.TouchType.direct.rawValue)]
        // الإصبع يكتب مع كل الأدوات (ومنها الملاحظة والنص)، فالتمرير بإصبعين
        pan.minimumNumberOfTouches = c.fingerWrites ? 2 : 1
    }

    /// مكان عنصر في النافذة: مستطيل بنقاط الصفحة (الأصل أعلى اليسار)، أو نص محدد.
    func windowRect(_ a: BarAnchor) -> CGRect? {
        guard let v = pdfView else { return nil }
        switch a {
        case .page(let i, let r):
            guard let page = v.document?.page(at: i) else { return nil }
            let pr = v.convert(page.bounds(for: v.displayBox), from: page)
            let k = pr.width / max(1, session.pageSize(i).width)
            return v.convert(CGRect(x: pr.minX + r.minX * k, y: pr.minY + r.minY * k, width: r.width * k, height: r.height * k), to: nil)
        case .selection(let sel):
            guard let page = sel.pages.first else { return nil }
            return v.convert(v.convert(sel.bounds(for: page), from: page), to: nil)
        }
    }

    /// وسط الجزء الظاهر من الصفحة بنقاط الصفحة.
    func visibleCenter(_ i: Int) -> CGPoint? {
        guard let v = pdfView, let page = v.document?.page(at: i) else { return nil }
        let r = v.convert(page.bounds(for: v.displayBox), from: page)
        let vis = r.intersection(clear)
        guard !vis.isNull, r.height > 1 else { return nil }
        let size = session.pageSize(i)
        return CGPoint(x: size.width / 2, y: (vis.midY - r.minY) / r.height * size.height)
    }

    /// الصفحة تحت نقطة في العارض، والنقطة بنقاط الصفحة (الأصل أعلى اليسار).
    func pagePoint(_ pt: CGPoint) -> (Int, CGPoint)? {
        guard let v = pdfView, let doc = v.document, let page = v.page(for: pt, nearest: true) else { return nil }
        let i = doc.index(for: page)
        let r = v.convert(page.bounds(for: v.displayBox), from: page)
        guard r.width > 1, r.height > 1 else { return nil }
        let size = session.pageSize(i)
        return (i, CGPoint(x: (pt.x - r.minX) / r.width * size.width, y: (pt.y - r.minY) / r.height * size.height))
    }

    static func scrollView(in v: UIView) -> UIScrollView? {
        for s in v.subviews {
            if let sv = s as? UIScrollView { return sv }
            if let sv = scrollView(in: s) { return sv }
        }
        return nil
    }

    // ---------- التنقل والتكبير ----------

    /// ظهر العارض على صفحته الأولى المطلوبة. قبل ذلك يبلّغ PDFKit عن الصفحة الأولى دائمًا فتضيع آخر صفحة.
    private var placed = false
    private var shownNav = 0

    private func place(_ tries: Int) {
        guard let v = pdfView else { return }
        if tries > 0 && (v.bounds.width < 1 || v.document == nil) {
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.05) { [weak self] in self?.place(tries - 1) }
            return
        }
        go(session.currentPage, animated: false)
        restore(v)
        placed = true
    }

    /// المكان الذي كان ظاهرًا قبل مغادرة التبويب.
    private func restore(_ v: PDFView) {
        guard let p = session.place, p.page == session.currentPage, let sv = PDFCoordinator.scrollView(in: v),
              abs(p.size.width - v.bounds.width) < 1, abs(p.size.height - v.bounds.height) < 1 else { return }
        if let k = p.scale {
            v.autoScales = false
            v.scaleFactor = k
        }
        v.layoutIfNeeded()
        let back = { if sv.contentSize.height > 1 { sv.setContentOffset(p.offset, animated: false) } }
        back()
        DispatchQueue.main.async { [weak self] in if self?.session.place == p { back() } }
    }

    /// صورة العارض الآن ومكانه. nil: لم يُرسم بعد، فصورته السابقة ما زالت صحيحة.
    private func capture() -> (UIImage, ReaderPlace)? {
        guard placed, let h = host, h.window != nil, h.cover == nil, h.bounds.width > 1, let sv = PDFCoordinator.scrollView(in: h.pdfView) else { return nil }
        let v = h.pdfView
        let f = UIGraphicsImageRendererFormat()
        f.scale = min(2, h.traitCollection.displayScale)
        f.opaque = true
        var ok = false
        let img = UIGraphicsImageRenderer(size: h.bounds.size, format: f).image { _ in ok = h.drawHierarchy(in: h.bounds, afterScreenUpdates: false) }
        guard ok else { return nil }
        return (img, ReaderPlace(page: session.currentPage, size: h.bounds.size, scale: v.autoScales ? nil : v.scaleFactor, offset: sv.contentOffset))
    }

    private func pageChanged() {
        session.geo.tick &+= 1
        guard placed else { return }
        guard let v = pdfView, let p = v.currentPage, let doc = v.document else { return }
        session.setCurrent(doc.index(for: p))
        highlightNear()
    }

    private var litPage = -1

    /// نتائج الصفحة الحالية وجارتيها وحدها تُظلَّل: آلاف النتائج في ملف كبير لا تُسلَّم كلها للعارض.
    private func highlightNear(force: Bool = false) {
        guard let v = pdfView else { return }
        let p = session.currentPage
        if session.searchHits.isEmpty {
            litPage = -1
            if v.highlightedSelections != nil { v.highlightedSelections = nil }
            return
        }
        guard force || p != litPage else { return }
        litPage = p
        let near = session.searchHits.lazy.filter { abs($0.page - p) <= 1 }.compactMap { $0.sel }.prefix(2000)
        let cur = session.searchHits.indices.contains(session.searchIndex) ? session.searchHits[session.searchIndex].sel : nil
        for s in near { s.color = s === cur ? UIColor(argb: 0xFFFFAB40) : UIColor(argb: 0xFFFFEB3B).withAlphaComponent(0.6) }
        v.highlightedSelections = near.isEmpty ? nil : Array(near)
    }

    private func scaleChanged() {
        session.geo.tick &+= 1
        guard let v = pdfView else { return }
        let base = v.scaleFactorForSizeToFit
        session.scalePercent = Int((v.scaleFactor / max(0.01, base) * 100).rounded())
        scheduleSharpen()
    }

    private var sharpenWork: DispatchWorkItem?
    private var idleWork: DispatchWorkItem?

    /// التمرير جارٍ: الصفحات الظاهرة حديثًا لا ترسم حبرها الآن، بل بعد أن يهدأ التمرير (0.15 ث).
    private func noteScroll() {
        PageOverlayView.scrollBusy = true
        RichState.busy(0.8)
        PageReader.noteScroll()
        idleWork?.cancel()
        let w = DispatchWorkItem { [weak self] in
            PageOverlayView.scrollBusy = false
            self?.overlays.values.forEach { $0.loadInkIfPending() }
        }
        idleWork = w
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.15, execute: w)
    }

    /// بعد أن يهدأ التكبير أو التصغير: يُعاد رسم ما فوق الصفحات الظاهرة بدقة الشاشة الجديدة
    /// (أثناء الحركة يُكبَّر المرسوم مؤقتًا، كما في أندرويد).
    func scheduleSharpen(_ delay: Double = 0.18) {
        sharpenWork?.cancel()
        let w = DispatchWorkItem { [weak self] in self?.overlays.values.forEach { $0.updateRenderScale() } }
        sharpenWork = w
        DispatchQueue.main.asyncAfter(deadline: .now() + delay, execute: w)
    }

    private var night = false

    /// تغيّر وضع القراءة الليلية: الصور تُعاد بألوانها.
    func setNight(_ on: Bool) {
        guard on != night else { return }
        night = on
        overlays.values.forEach { $0.reloadItems() }
    }

    /// تمرير مستمر إلى نسبة من طول المستند (شريط الصفحات).
    private func scrub(_ f: CGFloat) {
        guard let v = pdfView, let sv = PDFCoordinator.scrollView(in: v) else { return }
        let minY = -sv.adjustedContentInset.top
        let maxY = max(minY, sv.contentSize.height - sv.bounds.height + sv.adjustedContentInset.bottom)
        sv.setContentOffset(CGPoint(x: sv.contentOffset.x, y: minY + (maxY - minY) * min(max(0, f), 1)), animated: false)
    }

    private var dropPid: String?

    fileprivate func highlightDrop(_ pid: String?) {
        guard pid != dropPid else { return }
        if let old = dropPid { overlays[old]?.setDropHighlight(false) }
        dropPid = pid
        if let n = pid { overlays[n]?.setDropHighlight(true) }
    }

    private func go(_ i: Int, animated: Bool = true) {
        guard let v = pdfView, let p = v.document?.page(at: i) else { return }
        v.go(to: p)
        // PDFKit يضع أعلى الصفحة على أعلى العارض: تنزل تحت الشريط العائم
        guard inset > 0 else { return }
        v.layoutIfNeeded()
        scroll(by: v.convert(p.bounds(for: v.displayBox), from: p).minY - inset - 10)
    }

    /// ما يغطيه الشريط العائم من أعلى العارض، والباقي الظاهر منه.
    private var inset: CGFloat { host?.topInset ?? 0 }
    private var clear: CGRect {
        guard let b = pdfView?.bounds else { return .zero }
        return CGRect(x: b.minX, y: b.minY + inset, width: b.width, height: max(0, b.height - inset))
    }

    private func scroll(by dy: CGFloat) {
        guard let v = pdfView, let sv = PDFCoordinator.scrollView(in: v) else { return }
        let minY = -sv.adjustedContentInset.top
        let maxY = max(minY, sv.contentSize.height - sv.bounds.height + sv.adjustedContentInset.bottom)
        sv.setContentOffset(CGPoint(x: sv.contentOffset.x, y: min(max(sv.contentOffset.y + dy, minY), maxY)), animated: false)
    }

    private func zoom(_ f: CGFloat) {
        guard let v = pdfView else { return }
        v.autoScales = false
        let base = v.scaleFactorForSizeToFit
        v.scaleFactor = max(base * 0.5, min(base * 4, v.scaleFactor * f))
        scaleChanged()
    }

    /// ملاءمة الصفحة كاملة، ونقرة ثانية تعيد ملء العرض.
    private func fit() {
        guard let v = pdfView, let p = v.currentPage else { return }
        fitWidth.toggle()
        if fitWidth {
            v.autoScales = true
        } else {
            v.autoScales = false
            let b = p.bounds(for: v.displayBox)
            let k = min(v.bounds.width / b.width, (clear.height - 20) / b.height)
            v.scaleFactor = k
            if let i = v.document?.index(for: p) { go(i) }
        }
        scaleChanged()
    }

    private func reload() {
        guard let v = pdfView else { return }
        let cur = session.currentPage
        overlays.removeAll()
        if v.document !== session.pdf {
            v.document = session.pdf
        } else {
            // إعادة ضبط المستند تجبر العارض على إعادة بناء الصفحات والطبقات
            let d = v.document
            v.document = nil
            v.document = d
        }
        go(cur, animated: false)
    }
}

// ---------- الإفلات على الصفحة ----------

/// بادئة ملصقات الدرج المسحوبة.
let StickerDragPrefix = "hamish-sticker:"

extension PDFCoordinator: UIDropInteractionDelegate {
    func dropInteraction(_ interaction: UIDropInteraction, canHandle session: UIDropSession) -> Bool {
        session.canLoadObjects(ofClass: NSString.self) || session.canLoadObjects(ofClass: UIImage.self)
    }

    func dropInteraction(_ interaction: UIDropInteraction, sessionDidUpdate session: UIDropSession) -> UIDropProposal {
        // إطار أخضر على الصفحة التي سيقع عليها العنصر
        if let v = pdfView, let hit = pagePoint(session.location(in: v)) { highlightDrop(self.session.pageId(hit.0)) } else { highlightDrop(nil) }
        return UIDropProposal(operation: .copy)
    }

    func dropInteraction(_ interaction: UIDropInteraction, sessionDidExit session: UIDropSession) { highlightDrop(nil) }
    func dropInteraction(_ interaction: UIDropInteraction, sessionDidEnd session: UIDropSession) { highlightDrop(nil) }

    func dropInteraction(_ interaction: UIDropInteraction, performDrop drop: UIDropSession) {
        highlightDrop(nil)
        guard let v = pdfView, let hit = pagePoint(drop.location(in: v)) else { return }
        let (page, at) = hit
        let s = session
        if drop.canLoadObjects(ofClass: NSString.self) {
            _ = drop.loadObjects(ofClass: NSString.self) { items in
                guard let ns = items.first as? NSString else { return }
                let str = ns as String
                guard str.hasPrefix(StickerDragPrefix) else { return }
                DispatchQueue.main.async { s.insertSticker(String(str.dropFirst(StickerDragPrefix.count)), page: page, at: at) }
            }
        } else {
            _ = drop.loadObjects(ofClass: UIImage.self) { items in
                let imgs = items.compactMap { $0 as? UIImage }
                DispatchQueue.main.async {
                    for (i, img) in imgs.enumerated() { s.insertImage(img, page: page, at: at, index: i, select: i == imgs.count - 1) }
                }
            }
        }
    }
}
