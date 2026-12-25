import SwiftUI

// التحديد الحر (نفس التحديد في أندرويد): حر أو مستطيل، يختار الكتابة والهايلايتر والأشكال
// والصور والنصوص والملاحظات حسب الإعدادات. يُسحب المحدد لنقله، ومقبض الزاوية يكبّره ويصغّره،
// وشريط أسفل الشاشة: تغيير الخط، إلى نص، ملصق، نسخ، الألوان، الصوت، حذف.
// نقرة بالقلم على خط أو شكل (والتحديد مفعّل) تحدده وحده.

struct LassoSel: Equatable {
    var pageId: String
    var strokes: [Int]
    var images: [String] = []
    var boxes: [String] = []
    var notes: [String] = []
    var isEmpty: Bool { strokes.isEmpty && images.isEmpty && boxes.isEmpty && notes.isEmpty }
}

/// ما نُسخ بأداة التحديد: يُلصق في أي صفحة أو أي مستند آخر (المواضع بنقاط صفحة المصدر).
struct PageClip {
    var docId: String
    var pageWidth: CGFloat
    var strokes: [InkStroke]
    var images: [ImageItem]
    var boxes: [TextBox]
    var notes: [StickyNote]
}

final class PageClipboard: ObservableObject {
    static let shared = PageClipboard()
    @Published var clip: PageClip? = nil
}

extension DocSession {
    /// هل يدخل هذا الخط في التحديد حسب الإعدادات.
    func lassoable(_ st: InkStroke) -> Bool {
        let app = AppController.shared
        if st.shape || st.shapeFill { return app.lassoShapes }
        if st.tool == .highlighter { return app.lassoHighlight }
        return app.lassoInk
    }

    /// خطوط السطر المحوّل أو الشكل الواحد تُحدَّد معًا (كلها بالوقت نفسه).
    private func withSiblings(_ picked: [Int], _ d: InkDrawing) -> [Int] {
        let keys = Set(picked.compactMap { i -> Int64? in
            let s = d.strokes[i]
            return (s.fill || s.shape || s.shapeFill) && s.t != 0 ? s.t : nil
        })
        guard !keys.isEmpty else { return picked }
        var set = Set(picked)
        for (i, s) in d.strokes.enumerated() where (s.fill || s.shape || s.shapeFill) && keys.contains(s.t) && lassoable(s) { set.insert(i) }
        return set.sorted()
    }

    /// يختار ما داخل المضلع (بنقاط الصفحة).
    func lassoSelect(pageId: String, poly: [CGPoint], free: Bool = true) {
        barHidden = false
        guard poly.count >= 3 else { lassoSel = nil; return }
        func inside(_ p: CGPoint) -> Bool { InkErase.inside(p, polygon: poly) }
        let app = AppController.shared
        let d = drawing(for: pageId)
        var picked: [Int] = []
        for (i, st) in d.strokes.enumerated() where lassoable(st) && InkErase.lassoed(st, polygon: poly) { picked.append(i) }
        picked = withSiblings(picked, d)
        let imgs = !app.lassoImages ? [] : data.images.filter { $0.page == pageId && inside(CGPoint(x: $0.x + $0.w / 2, y: $0.y + $0.w / max(0.01, $0.aspect) / 2)) }.map { $0.id }
        let boxes = !app.lassoTexts ? [] : data.boxes.filter { $0.page == pageId && inside(CGPoint(x: $0.x + $0.w / 2, y: $0.y + boxHeight($0) / 2)) }.map { $0.id }
        let notes = !app.lassoStickies ? [] : data.notes.filter { $0.page == pageId && inside(CGPoint(x: $0.x + $0.w / 2, y: $0.y + $0.h / 2)) }.map { $0.id }
        let sel = LassoSel(pageId: pageId, strokes: picked, images: imgs, boxes: boxes, notes: notes)
        lassoSel = sel.isEmpty ? nil : sel
        let area = LassoArea(pageId: pageId, poly: poly, free: free)
        if area.usable(pageSize(index(of: pageId) ?? 0).width) { lassoArea = area }
        else if sel.isEmpty { AppController.shared.say(.error, L("لم يُحدَّد شيء", "Nothing selected")) }
    }

    /// نقرة على خط أو شكل (بنقاط الصفحة): يُحدَّد وحده. false = لا شيء تحت النقرة.
    @discardableResult
    func lassoTap(pageId: String, at p: CGPoint, tolerance: CGFloat) -> Bool {
        let d = drawing(for: pageId)
        guard let i = InkErase.topmost(d.strokes, at: p, tolerance: tolerance, where: lassoable) else { return false }
        lassoSel = LassoSel(pageId: pageId, strokes: withSiblings([i], d))
        return true
    }

    func boxHeight(_ b: TextBox) -> CGFloat {
        max(b.size * 1.45, b.size * 1.45 * CGFloat(max(1, b.text.components(separatedBy: "\n").count)))
    }

    /// حدود التحديد بنقاط الصفحة.
    func lassoBounds() -> CGRect? {
        guard let sel = lassoSel else { return nil }
        var r = CGRect.null
        let d = drawing(for: sel.pageId)
        for i in sel.strokes where d.strokes.indices.contains(i) { r = r.union(d.strokes[i].renderBounds) }
        for im in data.images where sel.images.contains(im.id) { r = r.union(CGRect(x: im.x, y: im.y, width: im.w, height: im.w / max(0.01, im.aspect))) }
        for b in data.boxes where sel.boxes.contains(b.id) { r = r.union(CGRect(x: b.x, y: b.y, width: b.w, height: boxHeight(b))) }
        for n in data.notes where sel.notes.contains(n.id) { r = r.union(CGRect(x: n.x, y: n.y, width: n.w, height: n.h)) }
        return r.isNull ? nil : r.insetBy(dx: -5, dy: -5)
    }

    /// يطبّق تغييرًا على الخطوط المحددة وعلى العناصر، خطوةً واحدة في التراجع.
    private func lassoChange(strokes f: (InkStroke) -> InkStroke?, items g: ((inout DocData, LassoSel) -> Void)? = nil, newSel: ((LassoSel, [Int]) -> LassoSel?)? = nil) {
        guard let sel = lassoSel else { return }
        let old = drawing(for: sel.pageId)
        var next: [InkStroke] = []
        var kept: [Int] = []
        let chosen = Set(sel.strokes)
        for (i, st) in old.strokes.enumerated() {
            if chosen.contains(i) {
                if let t = f(st) { kept.append(next.count); next.append(t) }
            } else {
                next.append(st)
            }
        }
        let nd = InkDrawing(strokes: next)
        var step: EditStep = .ink(page: sel.pageId, before: old, after: nd)
        drawings[sel.pageId] = nd
        dirtyInk.insert(sel.pageId)
        applyInkHook?(sel.pageId, nd)
        inkVersion += 1
        if let g = g {
            let before = data
            g(&data, sel)
            dataDirty = true
            step = .both(step, .data(before: before, after: data))
        }
        push(step)
        scheduleSave()
        var ns = sel
        ns.strokes = kept
        lassoSel = newSel?(ns, kept) ?? (ns.isEmpty ? nil : ns)
    }

    /// أوقات الخطوط المحددة (للنص المحوَّل المرتبط بها).
    func lassoKeys() -> Set<Int64> {
        guard let sel = lassoSel else { return [] }
        let d = drawing(for: sel.pageId)
        return Set(sel.strokes.filter { d.strokes.indices.contains($0) }.map { d.strokes[$0].t })
    }

    /// تحريك بمقدار (dx, dy) وتكبير بنسبة k حول نقطة.
    func lassoTransform(dx: CGFloat, dy: CGFloat, k: CGFloat = 1, pivot: CGPoint = .zero) {
        let keys = lassoKeys()
        let t = CGAffineTransform(translationX: -pivot.x, y: -pivot.y)
            .concatenating(CGAffineTransform(scaleX: k, y: k))
            .concatenating(CGAffineTransform(translationX: pivot.x + dx, y: pivot.y + dy))
        let pw = max(1, pageSize(index(of: lassoSel?.pageId ?? "") ?? 0).width)
        lassoChange(strokes: { $0.transformed(t) }, items: { d, sel in
            for i in d.images.indices where sel.images.contains(d.images[i].id) {
                let p = CGPoint(x: d.images[i].x, y: d.images[i].y).applying(t)
                d.images[i].x = p.x; d.images[i].y = p.y; d.images[i].w *= k
            }
            for i in d.boxes.indices where sel.boxes.contains(d.boxes[i].id) {
                let p = CGPoint(x: d.boxes[i].x, y: d.boxes[i].y).applying(t)
                d.boxes[i].x = p.x; d.boxes[i].y = p.y; d.boxes[i].w *= k; d.boxes[i].size *= k
            }
            for i in d.notes.indices where sel.notes.contains(d.notes[i].id) {
                let p = CGPoint(x: d.notes[i].x, y: d.notes[i].y).applying(t)
                d.notes[i].x = p.x; d.notes[i].y = p.y
                // التكبير يشمل الملاحظة وما كُتب عليها بالقلم (كالصور والنصوص)
                if k != 1 {
                    d.notes[i].w *= k; d.notes[i].h *= k
                    if let raw = d.notes[i].ink, let dr = InkDrawing.load(raw) {
                        d.notes[i].ink = dr.transformed(using: CGAffineTransform(scaleX: k, y: k)).dataRepresentation()
                    }
                }
            }
            // كلمات الكتابة المجمَّلة تتحرك مع حروفها (فتبقى تُلتقط وتُبحث في مكانها)
            for i in d.converted.indices where d.converted[i].page == sel.pageId && keys.contains(InkKey.ms(d.converted[i].key)) {
                var c = d.converted[i]
                c.words = c.words.map { w in
                    var x = w
                    let a = CGPoint(x: w.l * pw, y: w.t * pw).applying(t), b = CGPoint(x: w.r * pw, y: w.b * pw).applying(t)
                    x.l = a.x / pw; x.t = a.y / pw; x.r = b.x / pw; x.b = b.y / pw
                    return x
                }
                c.baseline = CGPoint(x: 0, y: c.baseline).applying(t).y
                c.size *= k
                c.minX = CGPoint(x: c.minX, y: 0).applying(t).x
                c.maxX = CGPoint(x: c.maxX, y: 0).applying(t).x
                d.converted[i] = c
            }
        })
        wordCache.removeValue(forKey: lassoSel?.pageId ?? "")
    }

    /// تدوير حول نقطة (راديان): الخطوط تدور، والصور والنصوص والملاحظات تدور أماكنها وتبقى قائمة.
    func lassoRotate(_ angle: CGFloat, around c: CGPoint) {
        guard abs(angle) > 0.001 else { return }
        let keys = lassoKeys()
        let t = CGAffineTransform(translationX: -c.x, y: -c.y)
            .concatenating(CGAffineTransform(rotationAngle: angle))
            .concatenating(CGAffineTransform(translationX: c.x, y: c.y))
        let pw = max(1, pageSize(index(of: lassoSel?.pageId ?? "") ?? 0).width)
        func moved(_ r: CGRect) -> CGPoint {
            let m = CGPoint(x: r.midX, y: r.midY).applying(t)
            return CGPoint(x: m.x - r.width / 2, y: m.y - r.height / 2)
        }
        lassoChange(strokes: { st in
            var s = st.transformed(t)
            // الحرف المائل: خط سطره لم يعد نسبةً من ارتفاعه
            if s.fill { s.lineF = -1; s.emF = 0 }
            return s
        }, items: { d, sel in
            for i in d.images.indices where sel.images.contains(d.images[i].id) {
                let im = d.images[i]
                let p = moved(CGRect(x: im.x, y: im.y, width: im.w, height: im.w / max(0.01, im.aspect)))
                d.images[i].x = p.x; d.images[i].y = p.y
            }
            for i in d.boxes.indices where sel.boxes.contains(d.boxes[i].id) {
                let b = d.boxes[i]
                let p = moved(CGRect(x: b.x, y: b.y, width: b.w, height: self.boxHeight(b)))
                d.boxes[i].x = p.x; d.boxes[i].y = p.y
            }
            for i in d.notes.indices where sel.notes.contains(d.notes[i].id) {
                let n = d.notes[i]
                let p = moved(CGRect(x: n.x, y: n.y, width: n.w, height: n.h))
                d.notes[i].x = p.x; d.notes[i].y = p.y
            }
            for i in d.converted.indices where d.converted[i].page == sel.pageId && keys.contains(InkKey.ms(d.converted[i].key)) {
                d.converted[i].words = d.converted[i].words.map { w in
                    var x = w
                    let r = CGRect(x: w.l * pw, y: w.t * pw, width: (w.r - w.l) * pw, height: (w.b - w.t) * pw).applying(t)
                    x.l = r.minX / pw; x.t = r.minY / pw; x.r = r.maxX / pw; x.b = r.maxY / pw
                    return x
                }
            }
        })
        wordCache.removeValue(forKey: lassoSel?.pageId ?? "")
    }

    func lassoRecolor(_ argb: UInt32) {
        // اللون لا يغيّر الشكل المحدد
        let area = lassoArea
        defer { lassoArea = area }
        lassoChange(strokes: { st in
            var s = st
            s.color = argb | 0xFF000000
            return s
        }, items: { d, sel in
            for i in d.boxes.indices where sel.boxes.contains(d.boxes[i].id) { d.boxes[i].color = argb }
        })
    }

    func lassoDelete() {
        let keys = lassoKeys()
        lassoChange(strokes: { _ in nil }, items: { d, sel in
            d.converted.removeAll { $0.page == sel.pageId && keys.contains(InkKey.ms($0.key)) }
            d.images.removeAll { sel.images.contains($0.id) }
            d.boxes.removeAll { sel.boxes.contains($0.id) }
            d.notes.removeAll { sel.notes.contains($0.id) }
        }, newSel: { _, _ in nil })
        wordCache.removeValue(forKey: lassoSel?.pageId ?? "")
        lassoSel = nil
    }

    /// ينسخ عنصرًا واحدًا (مربع نص، صورة، ملاحظة) ليلصق بضغطة مطوّلة في أي ورقة.
    func copyItem(image: ImageItem? = nil, box: TextBox? = nil, note: StickyNote? = nil) {
        let pid = image?.page ?? box?.page ?? note?.page ?? ""
        PageClipboard.shared.clip = PageClip(
            docId: id, pageWidth: pageSize(index(of: pid) ?? 0).width, strokes: [],
            images: image.map { [$0] } ?? [], boxes: box.map { [$0] } ?? [], notes: note.map { [$0] } ?? []
        )
        AppController.shared.say(.done, L("تم النسخ — اضغط مطوّلًا في أي مكان للّصق", "Copied — long-press anywhere to paste"))
    }

    /// ينسخ التحديد إلى الحافظة ليلصق في صفحة أخرى.
    func lassoCopy() {
        guard let sel = lassoSel else { return }
        let d = drawing(for: sel.pageId)
        PageClipboard.shared.clip = PageClip(
            docId: id,
            pageWidth: pageSize(index(of: sel.pageId) ?? 0).width,
            strokes: sel.strokes.filter { d.strokes.indices.contains($0) }.map { d.strokes[$0] },
            images: data.images.filter { sel.images.contains($0.id) },
            boxes: data.boxes.filter { sel.boxes.contains($0.id) },
            notes: data.notes.filter { sel.notes.contains($0.id) }
        )
        AppController.shared.say(.done, L("تم النسخ — افتح أي صفحة واضغط «لصق»", "Copied — open any page and tap Paste"))
    }

    /// يلصق محتوى الحافظة في وسط الجزء الظاهر من الصفحة، ويصبح هو المحدد لتحريكه.
    func pasteClip(_ page: Int? = nil, at point: CGPoint? = nil) {
        guard let clip = PageClipboard.shared.clip else { return }
        let p = page ?? currentPage
        guard let pid = pageId(p) else { return }
        let size = pageSize(p)
        let k = size.width / max(1, clip.pageWidth)
        var box = clip.strokes.reduce(CGRect.null) { $0.union($1.renderBounds) }
        for im in clip.images { box = box.union(CGRect(x: im.x, y: im.y, width: im.w, height: im.w / max(0.01, im.aspect))) }
        for b in clip.boxes { box = box.union(CGRect(x: b.x, y: b.y, width: b.w, height: b.size * 1.4)) }
        for n in clip.notes { box = box.union(CGRect(x: n.x, y: n.y, width: n.w, height: n.h)) }
        guard !box.isNull else { return }
        let c = point ?? visibleCenter(p)
        let tx = c.x - box.midX * k, ty = c.y - box.midY * k
        let t = CGAffineTransform(a: k, b: 0, c: 0, d: k, tx: tx, ty: ty)
        let old = drawing(for: pid)
        var nd = old
        var copies: [Int] = []
        // أوقات جديدة: فلا يشارك المنسوخ الأصل سطره المجمَّل
        var newT: [Int64: Int64] = [:]
        var taken = Set(old.strokes.map { $0.t })
        func fresh(_ t: Int64) -> Int64 {
            if let n = newT[t] { return n }
            var x = max(t, InkKey.now())
            while taken.contains(x) { x += 1 }
            taken.insert(x)
            newT[t] = x
            return x
        }
        for st in clip.strokes {
            var s = st.transformed(t)
            s.t = fresh(s.t)
            if s.wid != 0 { s.wid = s.t &* 1024 &+ (s.wid & 1023) }
            copies.append(nd.strokes.count)
            nd.strokes.append(s)
        }
        let before = data
        var newImgs: [String] = [], newBoxes: [String] = [], newNotes: [String] = []
        for im in clip.images {
            if clip.docId != id && !im.file.hasPrefix("sticker:") && Repository.safeName(im.file) {
                let src = repo.mediaDir(clip.docId).appendingPathComponent(im.file)
                let dst = repo.mediaDir(id).appendingPathComponent(im.file)
                if !FileManager.default.fileExists(atPath: dst.path) { try? FileManager.default.copyItem(at: src, to: dst) }
            }
            var c = im; c.id = UUID().uuidString; c.page = pid
            c.x = im.x * k + tx; c.y = im.y * k + ty; c.w = im.w * k
            data.images.append(c); newImgs.append(c.id)
        }
        for b in clip.boxes {
            var c = b; c.id = UUID().uuidString; c.page = pid
            c.x = b.x * k + tx; c.y = b.y * k + ty; c.w = b.w * k; c.size = b.size * k
            data.boxes.append(c); newBoxes.append(c.id)
        }
        for n in clip.notes {
            var c = n; c.id = UUID().uuidString; c.page = pid
            c.x = n.x * k + tx; c.y = n.y * k + ty; c.w = n.w * k; c.h = n.h * k
            data.notes.append(c); newNotes.append(c.id)
        }
        drawings[pid] = nd
        dirtyInk.insert(pid)
        dataDirty = true
        applyInkHook?(pid, nd)
        inkVersion += 1
        wordCache.removeValue(forKey: pid)
        push(.both(.ink(page: pid, before: old, after: nd), .data(before: before, after: data)))
        scheduleSave()
        lassoSel = LassoSel(pageId: pid, strokes: copies, images: newImgs, boxes: newBoxes, notes: newNotes)
    }

    /// نسخة مزاحة قليلًا من التحديد، وتصبح هي المحددة.
    func lassoDuplicate() {
        guard let sel = lassoSel else { return }
        let off = pageSize(index(of: sel.pageId) ?? 0).width * 0.03
        let shift = CGAffineTransform(translationX: off, y: off)
        let old = drawing(for: sel.pageId)
        var nd = old
        var copies: [Int] = []
        // كل مجموعة (سطر محوَّل، شكل) تأخذ وقتًا خاصًا بها: فلا تشارك النسخة الأصل نصه المجمَّل
        var newT: [Int64: Int64] = [:]
        var taken = Set(old.strokes.map { $0.t })
        func fresh(_ t: Int64) -> Int64 {
            if let n = newT[t] { return n }
            var x = max(t, InkKey.now())
            while taken.contains(x) { x += 1 }
            taken.insert(x)
            newT[t] = x
            return x
        }
        for i in sel.strokes where old.strokes.indices.contains(i) {
            var s = old.strokes[i].transformed(shift)
            s.t = fresh(s.t)
            if s.wid != 0 { s.wid = s.t &* 1024 &+ (s.wid & 1023) }
            copies.append(nd.strokes.count)
            nd.strokes.append(s)
        }
        let before = data
        let pw = max(1, pageSize(index(of: sel.pageId) ?? 0).width)
        for line in data.converted where line.page == sel.pageId {
            guard let nt = newT[InkKey.ms(line.key)] else { continue }
            var c = line
            c.id = UUID().uuidString
            c.key = InkKey.key(nt)
            c.words = line.words.map { w in var x = w; x.l += off / pw; x.r += off / pw; x.t += off / pw; x.b += off / pw; return x }
            c.baseline += off; c.minX += off; c.maxX += off
            data.converted.append(c)
        }
        wordCache.removeValue(forKey: sel.pageId)
        var newImgs: [String] = [], newBoxes: [String] = [], newNotes: [String] = []
        for im in data.images where sel.images.contains(im.id) {
            var c = im; c.id = UUID().uuidString; c.x += off; c.y += off
            data.images.append(c); newImgs.append(c.id)
        }
        for b in data.boxes where sel.boxes.contains(b.id) {
            var c = b; c.id = UUID().uuidString; c.x += off; c.y += off
            data.boxes.append(c); newBoxes.append(c.id)
        }
        for n in data.notes where sel.notes.contains(n.id) {
            var c = n; c.id = UUID().uuidString; c.x += off; c.y += off
            data.notes.append(c); newNotes.append(c.id)
        }
        drawings[sel.pageId] = nd
        dirtyInk.insert(sel.pageId)
        dataDirty = true
        applyInkHook?(sel.pageId, nd)
        inkVersion += 1
        push(.both(.ink(page: sel.pageId, before: old, after: nd), .data(before: before, after: data)))
        scheduleSave()
        lassoSel = LassoSel(pageId: sel.pageId, strokes: copies, images: newImgs, boxes: newBoxes, notes: newNotes)
    }

    /// الخطوط المحددة كرسم مستقل.
    func lassoDrawing() -> InkDrawing? {
        guard let sel = lassoSel else { return nil }
        let d = drawing(for: sel.pageId)
        let strokes = sel.strokes.filter { d.strokes.indices.contains($0) }.map { d.strokes[$0] }
        return strokes.isEmpty ? nil : InkDrawing(strokes: strokes)
    }

    /// صورة المحدد (للملصقات).
    func lassoImage() -> UIImage? {
        guard let d = lassoDrawing() else { return nil }
        let r = d.bounds.insetBy(dx: -6, dy: -6)
        return d.lightImage(from: r, scale: 3)
    }

    /// وقت كتابة أول خط محدد.
    func lassoFirstTime() -> Int64? {
        guard let d = lassoDrawing() else { return nil }
        return d.strokes.map { $0.t }.filter { $0 > 0 }.min()
    }
}

/// طبقة التحديد الحر فوق الصفحة: ترسم مسار التحديد، وإطار المحدد (أركانه الأربعة تكبّره، والمقبض فوقه يدوّره)، وتنقله بالسحب.
final class LassoView: UIView {
    weak var session: DocSession?
    var pageId = ""
    var k: CGFloat = 1
    var fingerWrites = false
    var rect = false
    private var path: [CGPoint] = []
    private var mode = 0           // 0 تحديد، 1 نقل، 2 تكبير، 3 تدوير
    private var cornerNo = 0
    private var turned: CGFloat = 0
    private var startPt: CGPoint = .zero
    private var livePt: CGPoint = .zero
    private let pathLayer = CAShapeLayer()
    private let boxLayer = CAShapeLayer()
    private let dots = CAShapeLayer()
    private let cores = CAShapeLayer()
    private let knob = UIImageView()
    /// المحدد وهو يتحرك أو يكبر أو يدور (نسخة شفافة حتى الإفلات).
    private let ghost = CALayer()

    override init(frame: CGRect) {
        super.init(frame: frame)
        backgroundColor = .clear
        isOpaque = false
        pathLayer.fillColor = UIColor(Palette.navy).withAlphaComponent(0.06).cgColor
        pathLayer.strokeColor = UIColor(Palette.navy).cgColor
        pathLayer.lineWidth = 1.5
        pathLayer.lineDashPattern = [6, 5]
        layer.addSublayer(pathLayer)
        boxLayer.fillColor = UIColor(Palette.navy).withAlphaComponent(0.05).cgColor
        boxLayer.strokeColor = UIColor(Palette.navy).cgColor
        boxLayer.lineWidth = 1.5
        boxLayer.lineDashPattern = [6, 5]
        layer.addSublayer(boxLayer)
        ghost.opacity = 0.65
        ghost.isHidden = true
        layer.insertSublayer(ghost, at: 0)
        dots.fillColor = UIColor(Palette.navy).cgColor
        cores.fillColor = UIColor.white.cgColor
        layer.addSublayer(dots)
        layer.addSublayer(cores)
        knob.image = UIImage(systemName: "arrow.clockwise", withConfiguration: UIImage.SymbolConfiguration(pointSize: 11, weight: .bold))
        knob.tintColor = .white
        knob.contentMode = .center
        knob.backgroundColor = UIColor(Palette.navy)
        knob.layer.cornerRadius = 11
        knob.isHidden = true
        knob.isAccessibilityElement = true
        knob.accessibilityLabel = L("تدوير", "Rotate")
        addSubview(knob)
    }

    required init?(coder: NSCoder) { fatalError() }

    private func accept(_ t: UITouch) -> Bool { fingerWrites || t.type == .pencil }

    override func point(inside point: CGPoint, with event: UIEvent?) -> Bool {
        // لمسات الإصبع تمر للتمرير ما لم يكن الإصبع يكتب، إلا داخل المحدد
        if let t = event?.allTouches?.first, t.type == .direct, !fingerWrites {
            if let b = selBounds() { return b.insetBy(dx: -16, dy: -16).contains(point) || LassoFrame.cornerAt(b, point) != nil || onKnob(b, point) }
            return false
        }
        return super.point(inside: point, with: event)
    }

    /// حدود المحدد على الشاشة.
    private func selBounds() -> CGRect? {
        guard let s = session, let sel = s.lassoSel, sel.pageId == pageId, let r = s.lassoBounds() else { return nil }
        return CGRect(x: r.minX * k, y: r.minY * k, width: r.width * k, height: r.height * k)
    }

    private func areaPath() -> CGPath? {
        guard let a = session?.lassoArea, a.pageId == pageId, mode != 0 || path.isEmpty, let f = a.poly.first else { return nil }
        let p = CGMutablePath()
        p.move(to: CGPoint(x: f.x * k, y: f.y * k))
        for q in a.poly.dropFirst() { p.addLine(to: CGPoint(x: q.x * k, y: q.y * k)) }
        p.closeSubpath()
        return p
    }

    func refresh() {
        guard let b = selBounds() else {
            // مساحة ليس فيها إلا المطبوع: يبقى شكلها ظاهرًا
            boxLayer.path = areaPath()
            dots.path = nil
            cores.path = nil
            knob.isHidden = true
            return
        }
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        defer { CATransaction.commit() }
        var t = live(b)
        boxLayer.path = UIBezierPath(roundedRect: b, cornerRadius: mode == 3 ? 0 : 6).cgPath.copy(using: &t)
        let dp = CGMutablePath(), cp = CGMutablePath()
        for i in 0..<4 {
            let c = LassoFrame.corner(b, i).applying(t)
            dp.addEllipse(in: CGRect(x: c.x - 9, y: c.y - 9, width: 18, height: 18))
            cp.addEllipse(in: CGRect(x: c.x - 3.6, y: c.y - 3.6, width: 7.2, height: 7.2))
        }
        dots.path = dp
        cores.path = cp
        knob.isHidden = session?.lassoSel?.strokes.isEmpty != false
        let kp = mode == 3 ? LassoFrame.knob(b, height: bounds.height).applying(t) : LassoFrame.knob(b.applying(t), height: bounds.height)
        knob.frame = CGRect(x: kp.x - 11, y: kp.y - 11, width: 22, height: 22)
        if !ghost.isHidden {
            ghost.setAffineTransform(.identity)
            ghost.frame = b
            // التحويل حول مركز الطبقة
            let m = CGPoint(x: b.midX, y: b.midY)
            ghost.setAffineTransform(CGAffineTransform(translationX: m.x, y: m.y).concatenating(t).concatenating(CGAffineTransform(translationX: -m.x, y: -m.y)))
        }
    }

    /// حركة السحب الجارية على الإطار.
    private func live(_ b: CGRect) -> CGAffineTransform {
        func about(_ p: CGPoint, _ t: CGAffineTransform) -> CGAffineTransform {
            CGAffineTransform(translationX: -p.x, y: -p.y).concatenating(t).concatenating(CGAffineTransform(translationX: p.x, y: p.y))
        }
        switch mode {
        case 1: return CGAffineTransform(translationX: livePt.x - startPt.x, y: livePt.y - startPt.y)
        case 2: let s = scaleFactor(b); return about(LassoFrame.corner(b, (cornerNo + 2) % 4), CGAffineTransform(scaleX: s, y: s))
        case 3: return about(CGPoint(x: b.midX, y: b.midY), CGAffineTransform(rotationAngle: turned))
        default: return .identity
        }
    }

    private func onKnob(_ b: CGRect, _ p: CGPoint) -> Bool {
        guard session?.lassoSel?.strokes.isEmpty == false else { return false }
        let c = LassoFrame.knob(b, height: bounds.height)
        return hypot(p.x - c.x, p.y - c.y) < 22
    }

    /// التكبير حول الركن المقابل، ولا يصغر المحدد عن 3% من عرض الصفحة.
    private func scaleFactor(_ b: CGRect) -> CGFloat {
        let o = LassoFrame.corner(b, (cornerNo + 2) % 4)
        // بُعد القلم عن الركن الممسوك يبقى كما كان عند النزول
        let c = LassoFrame.corner(b, cornerNo)
        let p = CGPoint(x: livePt.x + c.x - startPt.x, y: livePt.y + c.y - startPt.y)
        let big = max(1, max(b.width, b.height))
        return max(min(1, 0.03 * bounds.width / big), min(8, hypot(p.x - o.x, p.y - o.y) / max(1, hypot(b.width, b.height))))
    }

    /// صورة المحدد تتبع السحب.
    private func showGhost() {
        guard ghost.isHidden, let s = session, let d = s.lassoDrawing(), let r = s.lassoBounds(), r.width > 0, r.height > 0 else { return }
        let px = min(3 * k, 2400 / max(r.width, r.height))
        ghost.contents = d.lightImage(from: r, scale: max(0.5, px)).cgImage
        ghost.isHidden = false
    }

    private func dropGhost() {
        ghost.isHidden = true
        ghost.setAffineTransform(.identity)
        ghost.contents = nil
    }

    private var downTime: TimeInterval = 0

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {
        guard let t = touches.first else { return }
        let p = t.location(in: self)
        downTime = t.timestamp
        startPt = p
        livePt = p
        if let b = selBounds() {
            // مقبض التدوير أولًا (خارج الإطار عادةً)، ثم الأركان الأربعة، ثم التحريك
            if onKnob(b, p) { mode = 3; turned = 0; return }
            if let c = LassoFrame.cornerAt(b, p) { mode = 2; cornerNo = c; return }
            if b.contains(p) { mode = 1; return }
        }
        guard accept(t) else { mode = -1; return }
        mode = 0
        session?.lassoSel = nil
        session?.lassoArea = nil
        path = [p]
        refresh()
    }

    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) {
        guard let t = touches.first, mode >= 0 else { return }
        let p = t.location(in: self)
        if mode == 3, let b = selBounds() {
            func dir(_ q: CGPoint) -> CGFloat { atan2(q.y - b.midY, q.x - b.midX) }
            turned += Joints.turn(dir(livePt), dir(p))
        }
        livePt = p
        if mode >= 1, hypot(p.x - startPt.x, p.y - startPt.y) > 6 { showGhost() }
        // أثناء سحب التحديد يختفي شريطه، ويبقى مخفيًا بعد الإفلات
        if mode >= 1, hypot(p.x - startPt.x, p.y - startPt.y) > 6, session?.barHidden == false { session?.barHidden = true }
        if mode == 0 {
            path.append(p)
            let bp = UIBezierPath()
            if rect {
                bp.append(UIBezierPath(rect: CGRect(x: min(startPt.x, p.x), y: min(startPt.y, p.y), width: abs(p.x - startPt.x), height: abs(p.y - startPt.y))))
            } else if let f = path.first {
                bp.move(to: f)
                for q in path.dropFirst() { bp.addLine(to: q) }
                bp.close()
            }
            pathLayer.path = bp.cgPath
        } else {
            refresh()
        }
    }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) {
        defer { mode = 0; path = []; pathLayer.path = nil; dropGhost(); refresh() }
        guard let s = session else { return }
        switch mode {
        case 0:
            var poly: [CGPoint]
            if rect {
                let a = startPt, b = livePt
                poly = [a, CGPoint(x: b.x, y: a.y), b, CGPoint(x: a.x, y: b.y)]
            } else {
                poly = path
            }
            poly = poly.map { CGPoint(x: $0.x / k, y: $0.y / k) }
            // نقرة (لا إحاطة): تحدد الخط أو الشكل تحتها وحده
            if hypot(livePt.x - startPt.x, livePt.y - startPt.y) < 8 {
                if !s.lassoTap(pageId: pageId, at: CGPoint(x: startPt.x / k, y: startPt.y / k), tolerance: 8 / max(0.01, k)) { s.lassoSel = nil; s.lassoArea = nil }
                return
            }
            s.lassoSelect(pageId: pageId, poly: poly, free: !rect)
        case 1:
            let dx = (livePt.x - startPt.x) / k, dy = (livePt.y - startPt.y) / k
            if abs(dx) + abs(dy) > 0.5 { s.lassoTransform(dx: dx, dy: dy) }
            // ضغطة مطوّلة على التحديد بلا تحريك: يظهر شريطه مرة أخرى
            else if let t = touches.first, t.timestamp - downTime >= 0.45 { s.barHidden = false }
        case 2:
            if let b = selBounds() {
                let sc = scaleFactor(b)
                let o = LassoFrame.corner(b, (cornerNo + 2) % 4)
                if abs(sc - 1) > 0.005 { s.lassoTransform(dx: 0, dy: 0, k: sc, pivot: CGPoint(x: o.x / k, y: o.y / k)) }
            }
        case 3:
            if let b = selBounds() { s.lassoRotate(turned, around: CGPoint(x: b.midX / k, y: b.midY / k)) }
        default: break
        }
    }

    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) {
        mode = 0; path = []; pathLayer.path = nil; dropGhost(); refresh()
    }
}

// ---------------------------------------------------------------- الشريط والقائمة

/// شريط التحديد أسفل القارئ.
struct LassoBar: View {
    @ObservedObject var session: DocSession
    @EnvironmentObject var app: AppController
    @ObservedObject var pm = Premium.shared
    @Binding var sheet: ReaderSheet?

    var body: some View {
        CtxBar {
            // تشغيل التسجيل الصوتي من لحظة كتابة أول خط محدد (يختفي بلا تسجيل)
            if let t = session.lassoFirstTime(),
               let rec = session.data.recordings.first(where: { t >= $0.start && t <= $0.start + $0.durationMs }) {
                RecordingBtn(session: session, rec: rec, first: t)
            }
            CtxBtn(label: L("نسخ", "Copy")) { session.lassoCopy() }
            AsImageBtn(session: session)
            CtxBtn(label: L("حذف", "Delete"), color: Palette.ctxDanger) { session.lassoDelete() }
            CtxMenu(label: "⋯", description: L("المزيد", "More")) { close in
                CtxMenuRow(icon: "ph_text", label: L("تغيير الخط", "Change font")) { close(); if pm.require(.toText) { sheet = .changeFont } }
                CtxMenuRow(icon: "ph_text_scan", label: L("إلى نص", "To text")) { close(); if pm.require(.toText) { sheet = .lassoToText } }
                CtxMenuRow(icon: "ph_copy", label: L("تكرار", "Duplicate")) { close(); session.lassoDuplicate() }
                CtxMenuRow(icon: "ph_sticker", label: L("ملصق", "Sticker")) {
                    close()
                    if let img = session.lassoImage() { StickerStore.shared.add(img) }
                }
                CtxMenuDivider()
                HStack(spacing: 0) {
                    PhIcon("ph_palette", Dlg.sub, 19).padding(.trailing, 8)
                    ForEach(Array(app.penPalette.prefix(6)), id: \.self) { col in
                        Button { session.lassoRecolor(col); close() } label: {
                            Circle().fill(Color(hex: col)).frame(width: 22, height: 22)
                                .overlay(Circle().stroke(Dlg.border, lineWidth: 1))
                                .frame(width: 36, height: 36)
                                .contentShape(Circle())
                        }
                        .buttonStyle(PressScale())
                    }
                }
                .padding(.horizontal, 12).padding(.vertical, 5)
                CtxMenuDivider()
                CtxMenuRow(icon: "ph_check", label: L("تم", "Done")) { close(); session.lassoSel = nil }
            }
        }
    }
}

/// يشغّل التسجيل من لحظة كتابة أول خط محدد، ويصير «إيقاف مؤقت» ما دام هذا التسجيل يعمل.
private struct RecordingBtn: View {
    let session: DocSession
    let rec: AudioRec
    let first: Int64
    @ObservedObject private var audio = AudioNotes.shared
    /// الكتابة التي بدأ التشغيل منها: بعد الإيقاف المؤقت يكمل من حيث توقف، وكتابة أخرى تبدأ من وقتها.
    @State private var from: Int64 = 0

    var body: some View {
        let mine = audio.playing?.0 == session.id && audio.playing?.1.id == rec.id
        let running = mine && !audio.isPaused
        ZStack {
            if running {
                CtxBtn(label: L("إيقاف مؤقت", "Pause"), primary: true, icon: "ph_pause") { audio.togglePause() }.transition(.opacity)
            } else {
                CtxBtn(label: L("تشغيل التسجيل", "Play recording"), primary: true, icon: "ph_play") {
                    if mine && from == first { audio.togglePause(); return }
                    from = first
                    audio.play(session, rec, at: TimeInterval(first - rec.start - AudioMarks.lead) / 1000)
                }
                .transition(.opacity)
            }
        }
        .animation(.easeInOut(duration: 0.2), value: running)
    }
}


/// قائمة إعدادات التحديد: النوع وما يدخل فيه.
struct LassoMenuContent: View {
    @EnvironmentObject var app: AppController
    @ObservedObject var pm = Premium.shared
    var session: DocSession? = nil
    var sheet: Binding<ReaderSheet?>? = nil
    var onClose: () -> Void = {}
    var onOff: () -> Void

    var body: some View {
        let has = session?.lassoSel.map { !$0.isEmpty } ?? false
        VStack(alignment: .leading, spacing: 8) {
            Text(L("التحديد", "Lasso selection")).font(Fonts.sans(14, .bold)).foregroundColor(Palette.textPrimary)
            Text(L("نوع التحديد", "Lasso type")).font(Fonts.sans(12, .bold)).foregroundColor(Palette.textSecondary)
            HStack(spacing: 8) {
                option(L("حر", "Freehand"), "ph_lasso", !app.lassoRect) { app.lassoRect = false }
                option(L("مستطيل", "Rectangular"), "ph_select_rect", app.lassoRect) { app.lassoRect = true }
            }
            Text(L("يدخل في التحديد", "Included in selection")).font(Fonts.sans(12, .bold)).foregroundColor(Palette.textSecondary).padding(.top, 6)
            PanelSwitch(label: L("الكتابة اليدوية", "Handwriting"), isOn: $app.lassoInk)
            PanelSwitch(label: L("الهايلايتر", "Highlighter"), isOn: $app.lassoHighlight)
            PanelSwitch(label: L("الأشكال والأسهم", "Shapes and arrows"), isOn: $app.lassoShapes)
            PanelSwitch(label: L("الصور", "Images"), isOn: $app.lassoImages)
            PanelSwitch(label: L("مربعات النص", "Text boxes"), isOn: $app.lassoTexts)
            PanelSwitch(label: L("الملاحظات اللاصقة", "Sticky notes"), isOn: $app.lassoStickies)
            // أوامر ما بعد التحديد (نفس أوامر الشريط فوق التحديد)
            Text(L("بعد التحديد", "After selecting")).font(Fonts.sans(12, .bold)).foregroundColor(Palette.textSecondary).padding(.top, 6)
            if !has {
                Text(L("أحِط بالقلم حول شيء أولاً لتعمل هذه الأوامر.", "Draw around something first to use these."))
                    .font(Fonts.sans(12)).foregroundColor(Palette.textSecondary).fixedSize(horizontal: false, vertical: true)
            }
            VStack(spacing: 6) {
                HStack(spacing: 6) {
                    action("Aa " + L("تغيير الخط", "Change font"), has) { if pm.require(.toText) { onClose(); sheet?.wrappedValue = .changeFont } }
                    action(L("إلى نص", "To text"), has) { if pm.require(.toText) { onClose(); sheet?.wrappedValue = .lassoToText } }
                }
                HStack(spacing: 6) {
                    action("☺ " + L("ملصق", "Sticker"), has) {
                        if let img = session?.lassoImage() {
                            StickerStore.shared.add(img)
                            app.say(.done, L("حُفظ في «ملصقاتي» — تجده في أداة الملصقات", "Saved to “My stickers” — find it in the stickers tool"))
                        }
                    }
                    action(L("نسخ", "Copy"), has) { session?.lassoCopy() }
                    action(L("تكرار", "Duplicate"), has) { session?.lassoDuplicate() }
                }
                HStack(spacing: 6) {
                    action(L("حذف", "Delete"), has, color: Color(hex: 0xFFC62828)) { session?.lassoDelete() }
                }
                HStack(spacing: 0) {
                    Text(L("تلوين", "Recolor")).font(Fonts.sans(13)).foregroundColor(Palette.textPrimary).padding(.trailing, 4)
                    ForEach(Array(app.penPalette.prefix(6)), id: \.self) { col in
                        Button { session?.lassoRecolor(col) } label: {
                            Circle().fill(Color(hex: col)).frame(width: 22, height: 22)
                                .overlay(Circle().stroke(Palette.divider, lineWidth: 1)).frame(width: 32, height: 32)
                        }
                        .disabled(!has)
                    }
                }
            }
            .opacity(has ? 1 : 0.45)
            Button(action: onOff) {
                Text(L("إيقاف التحديد", "Turn off lasso")).font(Fonts.sans(14, .bold)).foregroundColor(Palette.navy)
            }
            .padding(.top, 4)
        }
        .font(Fonts.sans(14))
        .tint(Palette.navy)
        .padding(16)
        .frame(width: 290)
    }

    private func action(_ label: String, _ enabled: Bool, color: Color = Palette.textPrimary, _ act: @escaping () -> Void) -> some View {
        Button(action: act) {
            Text(label).font(Fonts.sans(12.5)).foregroundColor(color).lineLimit(1)
                .frame(maxWidth: .infinity).padding(.vertical, 9)
                .background(RoundedRectangle(cornerRadius: 10).fill(Palette.background))
        }
        .buttonStyle(PressScale())
        .disabled(!enabled)
    }

    private func option(_ label: String, _ icon: String, _ on: Bool, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(spacing: 4) {
                PhIcon(icon, on ? .white : Palette.textPrimary, 20)
                Text(label).font(Fonts.sans(12, .bold)).foregroundColor(on ? .white : Palette.textPrimary)
            }
            .frame(maxWidth: .infinity).padding(.vertical, 10)
            .background(RoundedRectangle(cornerRadius: 12).fill(on ? Palette.navy : Palette.navySoft))
        }
    }
}
