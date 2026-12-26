import SwiftUI
import PDFKit
import Photos

/// ما رسمه المستخدم بأداة التحديد (بنقاط الصفحة): شكل حر أو مستطيل.
struct LassoArea: Equatable {
    var pageId: String
    var poly: [CGPoint]
    var free: Bool

    var box: CGRect {
        var r = CGRect.null
        for p in poly { r = r.union(CGRect(origin: p, size: .zero)) }
        return r
    }

    /// لمسة أو خط صغير ليس تحديدًا.
    func usable(_ pageW: CGFloat) -> Bool { !box.isNull && box.width >= 0.03 * pageW && box.height >= 0.015 * pageW }
}

/// التحديد كصورة: يُقص من الصفحة ما حُدد فقط مرة واحدة عند الطلب، بما عليها من خط اليد، ويُحفظ صورة صغيرة
/// مع المستند. لا يُعاد رسمه بعد ذلك.
enum AreaImage {
    /// أطول ضلع للصورة بالبكسل.
    private static let longSide: CGFloat = 1500
    private static let maxPageW: CGFloat = 2600
    static let summary = "sum-"
    static let clip = "clip-"

    struct Cut { let image: UIImage; let box: CGRect; var aspect: CGFloat { image.size.width / max(1, image.size.height) } }

    /// يقص المساحة؛ ما خارج الشكل الحر شفاف. page = الصفحة، data و ink = ما عليها الآن.
    static func cut(_ page: PDFPage, _ area: LassoArea, docId: String, data: DocData, ink: InkDrawing) -> Cut? {
        let size = TextLayout.displaySize(page)
        let box = area.box.intersection(CGRect(origin: .zero, size: size))
        guard !box.isNull, box.width >= 0.01 * size.width, box.height >= 0.005 * size.width else { return nil }
        let k = min(maxPageW / size.width, longSide / max(box.width, box.height))
        let out = CGSize(width: max(1, (box.width * k).rounded()), height: max(1, (box.height * k).rounded()))
        let f = UIGraphicsImageRendererFormat()
        f.scale = 1
        f.opaque = !area.free
        let img = UIGraphicsImageRenderer(size: out, format: f).image { ctx in
            let c = ctx.cgContext
            c.scaleBy(x: k, y: k)
            c.translateBy(x: -box.minX, y: -box.minY)
            if area.free {
                c.addLines(between: area.poly)
                c.closePath()
                c.clip()
            }
            c.setFillColor(UIColor.white.cgColor)
            c.fill(CGRect(origin: .zero, size: size))
            c.saveGState()
            c.translateBy(x: 0, y: size.height)
            c.scaleBy(x: 1, y: -1)
            page.draw(with: .cropBox, to: c)
            c.restoreGState()
            Exporter.drawOverlay(c, size: size, pid: area.pageId, data: data, docId: docId, ink: ink)
        }
        return Cut(image: img, box: box)
    }

    /// خارج البرنامج: ما خارج الشكل أبيض، لأن كثيرًا من البرامج تُظهر الشفاف أسود.
    static func flat(_ i: UIImage) -> UIImage {
        let f = UIGraphicsImageRendererFormat()
        f.scale = 1
        f.opaque = true
        return UIGraphicsImageRenderer(size: i.size, format: f).image { c in
            UIColor.white.setFill()
            c.fill(CGRect(origin: .zero, size: i.size))
            i.draw(at: .zero)
        }
    }

    /// يحفظ الصورة مع المستند ويعيد اسمها. الحرة PNG لتبقى شفافيتها.
    static func write(_ i: UIImage, _ docId: String, prefix: String, free: Bool) -> String? {
        let name = prefix + UUID().uuidString + (free ? ".png" : ".jpg")
        guard let d = free ? i.pngData() : i.jpegData(compressionQuality: 0.9) else { return nil }
        do { try d.write(to: Repository.shared.mediaDir(docId).appendingPathComponent(name), options: .atomic) } catch { return nil }
        return name
    }
}

extension DocSession {
    /// المساحة التي ستُقص: ما رسمه المستخدم، أو إطار العناصر المحددة بعد تحريكها.
    func areaToCut() -> LassoArea? {
        if let a = lassoArea { return a }
        guard let sel = lassoSel, let b = lassoBounds() else { return nil }
        let poly = [CGPoint(x: b.minX, y: b.minY), CGPoint(x: b.maxX, y: b.minY), CGPoint(x: b.maxX, y: b.maxY), CGPoint(x: b.minX, y: b.maxY)]
        return LassoArea(pageId: sel.pageId, poly: poly, free: false)
    }

    private func cutArea() -> (LassoArea, AreaImage.Cut)? {
        guard let a = areaToCut(), let i = index(of: a.pageId), let page = pdf?.page(at: i),
              let c = AreaImage.cut(page, a, docId: id, data: data, ink: drawing(for: a.pageId)) else {
            AppController.shared.say(.error, L("تعذر قص الصورة", "Could not crop the image"))
            return nil
        }
        return (a, c)
    }

    private func clearArea() { lassoSel = nil }

    /// يضيف المحدد صورةً إلى الملخص في موضعه من ترتيب الصفحة.
    func areaToSummary() {
        guard let (a, c) = cutArea() else { return }
        guard let name = AreaImage.write(c.image, id, prefix: AreaImage.summary, free: a.free) else {
            AppController.shared.say(.error, L("تعذر حفظ الصورة", "Could not save the image"))
            return
        }
        let w = max(1, pageSize(index(of: a.pageId) ?? 0).width)
        let b = c.box
        let rect = MarkRect(l: b.minX / w, t: b.minY / w, r: b.maxX / w, b: b.maxY / w)
        addMark(TextMark(id: UUID().uuidString, page: a.pageId, rects: [], color: AppController.shared.colorFor(.highlighter), text: "",
                         createdAt: nowMs(), image: MarkImage(file: name, box: rect, aspect: c.aspect, free: a.free)))
        clearArea()
        AppController.shared.say(.done, L("أُضيفت الصورة إلى الملخصات", "Image added to summaries"))
    }

    /// ينسخ المحدد صورةً: تُلصق في أي صفحة هنا، أو في أي برنامج آخر.
    func areaCopy() {
        guard let (a, c) = cutArea(), let name = AreaImage.write(c.image, id, prefix: AreaImage.clip, free: a.free) else { return }
        UIPasteboard.general.image = AreaImage.flat(c.image)
        clip(ImageItem(id: UUID().uuidString, file: name, page: a.pageId, x: c.box.minX, y: c.box.minY, w: c.box.width, aspect: c.aspect))
        clearArea()
    }

    /// ينسخ صورة من الملخص.
    func copySummaryImage(_ im: SImage) {
        guard let m = im.marks.first, let g = m.image, let u = SummaryImages.url(id, im.file), let i = UIImage(contentsOfFile: u.path) else {
            AppController.shared.say(.error, L("تعذر نسخ الصورة", "Could not copy the image"))
            return
        }
        UIPasteboard.general.image = AreaImage.flat(i)
        let w = pageSize(index(of: m.page) ?? 0).width
        clip(ImageItem(id: UUID().uuidString, file: im.file, page: m.page, x: g.box.l * w, y: 0, w: (g.box.r - g.box.l) * w, aspect: im.aspect))
    }

    private func clip(_ item: ImageItem) {
        PageClipboard.shared.clip = PageClip(docId: id, pageWidth: pageSize(index(of: item.page) ?? 0).width, strokes: [], images: [item], boxes: [], notes: [])
        AppController.shared.say(.done, L("نُسخت الصورة — الصقها هنا أو في أي برنامج", "Image copied — paste it here or in any app"))
    }

    /// «حفظ»: في تطبيق الصور (إذن الإضافة فقط).
    func areaSave() {
        guard let (_, c) = cutArea() else { return }
        let img = AreaImage.flat(c.image)
        clearArea()
        PHPhotoLibrary.requestAuthorization(for: .addOnly) { st in
            guard st == .authorized || st == .limited else {
                DispatchQueue.main.async { AppController.shared.say(.error, L("اسمح بإضافة الصور من إعدادات الآيباد", "Allow adding photos in iPad Settings")) }
                return
            }
            PHPhotoLibrary.shared().performChanges({ PHAssetChangeRequest.creationRequestForAsset(from: img) }) { ok, _ in
                DispatchQueue.main.async {
                    if ok { AppController.shared.say(.done, L("حُفظت الصورة في الجهاز", "Image saved to the device")) }
                    else { AppController.shared.say(.error, L("تعذر حفظ الصورة", "Could not save the image")) }
                }
            }
        }
    }

    /// ملفات صور الملخص والمنسوخة التي لم يعد يستعملها شيء (بعد إغلاق المستند وانتهاء التراجع).
    func sweepImages() {
        var used = Set(data.images.map { $0.file })
        for m in data.marks { if let g = m.image { used.insert(g.file) } }
        if let c = PageClipboard.shared.clip, c.docId == id { c.images.forEach { used.insert($0.file) } }
        let dir = repo.mediaDir(id)
        for f in (try? FileManager.default.contentsOfDirectory(atPath: dir.path)) ?? [] {
            guard f.hasPrefix(AreaImage.summary) || f.hasPrefix(AreaImage.clip), !used.contains(f) else { continue }
            try? FileManager.default.removeItem(at: dir.appendingPathComponent(f))
        }
    }
}

/// تحديد ليس فيه إلا محتوى الصفحة المطبوع.
struct AreaBar: View {
    @ObservedObject var session: DocSession
    @EnvironmentObject var app: AppController
    var body: some View {
        CtxBar {
            if app.summariesOn { CtxBtn(label: L("كصورة إلى الملخصات", "Image to summaries"), primary: true) { session.areaToSummary() } }
            CtxBtn(label: L("نسخ", "Copy")) { session.areaCopy() }
            CtxBtn(label: L("حفظ", "Save")) { session.areaSave() }
            CtxBtn(label: L("إلغاء", "Cancel")) { session.lassoArea = nil }
        }
    }
}

/// «كصورة ▾» في شريط التحديد الذي فيه خط يد أو عناصر.
struct AsImageBtn: View {
    @ObservedObject var session: DocSession
    @EnvironmentObject var app: AppController
    var body: some View {
        CtxMenu(label: L("كصورة", "As image") + " ▾") { close in
            if app.summariesOn { CtxMenuRow(icon: "ph_summary", label: L("إلى الملخصات", "To summaries")) { close(); session.areaToSummary() } }
            CtxMenuRow(icon: "ph_copy", label: L("نسخ كصورة", "Copy as image")) { close(); session.areaCopy() }
            CtxMenuRow(icon: "ph_export", label: L("حفظ في الجهاز", "Save to device")) { close(); session.areaSave() }
        }
    }
}
