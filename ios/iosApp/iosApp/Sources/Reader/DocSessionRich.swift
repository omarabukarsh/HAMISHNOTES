import PDFKit

/// حالة القراءة المحسّنة لمستند مفتوح.
final class RichState {
    lazy var store = RichStore(dir)
    private let dir: URL
    var job: Task<Void, Never>?
    var now: Task<Void, Never>?
    var running = false
    /// صفحات تعذّرت قراءتها بمحتواها الحالي.
    var failed: Set<UInt64> = []
    /// تمييزات أُضيفت قبل أن تُقرأ صفحتها قراءة محسّنة: المعرّف ← النص الذي وُضع مؤقتًا.
    var waiting: [String: String] = [:]
    /// بصمة كل صفحة، محسوبة مرة لكل كلمات وكتابة.
    fileprivate var keys: [String: (words: [OcrWord], ink: UInt64, key: UInt64)] = [:]
    /// آخر كتابة أو تمرير في أي مستند: تنتظر القراءة حتى يهدأ.
    static var quietAt = Date.distantPast

    init(_ dir: URL) { self.dir = dir }

    static func busy(_ seconds: Double) { quietAt = max(quietAt, Date().addingTimeInterval(seconds)) }
}

extension DocSession {
    private func penStrokes(_ pid: String) -> [InkStroke] { drawing(for: pid).strokes.filter { $0.tool != .highlighter } }

    /// بصمة محتوى الصفحة الآن.
    private func richKey(_ i: Int) -> UInt64? {
        guard let pid = pageId(i) else { return nil }
        let ws = words(i)
        var ink = StableHash()
        for s in penStrokes(pid) {
            ink.add(s.pts.count)
            if let a = s.pts.first, let b = s.pts.last { ink.add(a.x); ink.add(a.y); ink.add(b.x); ink.add(b.y) }
        }
        if let k = rich.keys[pid], k.ink == ink.value, k.words == ws { return k.key }
        var h = ink
        h.add(RichPage.reader)
        h.add(pid)
        h.add(data.pages[i].src)
        let size = pageSize(i)
        h.add(size.width.rounded())
        h.add(size.height.rounded())
        for w in ws { h.add(w.text); h.add(w.l); h.add(w.t); h.add(w.r); h.add(w.b) }
        rich.keys[pid] = (ws, ink.value, h.value)
        return h.value
    }

    /// القراءة المحسّنة للصفحة إن كانت جاهزة وحديثة.
    func richPage(_ pid: String) -> RichPage? {
        guard let i = index(of: pid), let k = richKey(i) else { return nil }
        return rich.store.get(k)
    }

    /// كلمات الصفحة لالتقاط التمييز: كلمات القراءة العادية بترتيبها نفسه، ثم ما لم تره هي وقرأته المحسّنة
    /// (العربية داخل الصور). التحديد والنسخ والبحث لا تستعملها.
    func markable(_ i: Int) -> [OcrWord] {
        let base = words(i)
        guard let pid = pageId(i), let r = richPage(pid) else { return base }
        let missed = r.words.filter { w in !base.contains { $0.l < w.r && $0.r > w.l && $0.t < w.cy && $0.b > w.cy } }
        if missed.isEmpty { return base }
        let off = (base.map { $0.line }.max() ?? -1) + 1
        return base + missed.map { OcrWord(text: $0.text, l: $0.l, t: $0.t, r: $0.r, b: $0.b, line: off + $0.line) }
    }

    /// نص التحديد للنسخ. نص الملف نفسه تالف وقُرئت الصفحة من صورتها: يُنسخ ما قُرئ.
    func copyText(_ sel: WordSel) -> String {
        if ArabicLayer.suspicious(sel.idx.map { sel.all[$0] }), let pid = pageId(sel.page), let r = richPage(pid) {
            let t = RichText.bare(RichText.build(r, sel.all, sel.idx))
            if !t.isBlank { return t }
        }
        return sel.text
    }

    // ---------- النص المؤقت للتمييز ----------

    /// الصفحة لم تُقرأ قراءة محسّنة بعد: يظهر التمييز فورًا، ثم يُستبدل نصه حين تنتهي قراءتها.
    func noteWaiting(_ pid: String, old: [TextMark], new: [TextMark]) {
        guard AppController.shared.summariesOn, richPage(pid) == nil else { return }
        let before = Set(old.map { $0.id }), after = Set(new.map { $0.id })
        let merged = !before.isSubset(of: after)
        for m in new where !before.contains(m.id) || merged && rich.waiting[m.id] != nil { rich.waiting[m.id] = m.text }
        let last = rich.now
        rich.now = Task { @MainActor [weak self] in
            await last?.value
            await self?.readRich(pid)
        }
    }

    /// يستبدل النص المؤقت بعد قراءة الصفحة، ما لم يعدّله المستخدم. لا يُحسب عملية في التراجع.
    private func upgradeMarks(_ pid: String) {
        let old = marks(onPage: pid).filter { rich.waiting[$0.id] != nil }
        guard !old.isEmpty, let i = index(of: pid), let page = richPage(pid) else { return }
        let ws = markable(i)
        let read = MarkMerge.Reading(ws, page)
        var new: [String: TextMark] = [:]
        for m in old {
            let was = rich.waiting.removeValue(forKey: m.id)
            if m.text != was { continue }
            var x = m
            (x.text, x.source) = read.build(TextLayout.wordsInside(ws, m.rects))
            if x.text.isEmpty || x.text == was && x.source == nil { continue }
            if m.level < 2 && !m.emphasis.isEmpty {
                x.emphasis = m.strongRects.map { MarkMerge.flat(read.build(TextLayout.wordsInside(ws, [$0])).text) }.filter { !$0.isEmpty }.unique()
            }
            new[m.id] = x
        }
        if new.isEmpty { return }
        replaceMarks { m in
            guard let x = new[m.id], x.rects == m.rects else { return m }
            var o = m
            o.text = x.text
            o.source = x.source
            if !o.emphasis.isEmpty { o.emphasis = x.emphasis }
            return o
        }
    }

    // ---------- القراءة ----------

    /// صفحة ممسوحة لم تُقرأ قراءة ضوئية بعد.
    private func unread(_ i: Int) -> Bool {
        guard let pid = pageId(i) else { return false }
        return !isBlank(i) && ocr[pid] == nil && words(i).count - handCount(pid) < 3
    }

    private func todo(_ i: Int) -> Bool {
        guard let pid = pageId(i), !handPending(pid) else { return false }
        if unread(i) { return Premium.shared.active }
        guard let k = richKey(i), !rich.store.has(k), !rich.failed.contains(k) else { return false }
        return !isBlank(i) || !words(i).isEmpty || !penStrokes(pid).isEmpty
    }

    /// يقرأ صفحة قراءة محسّنة ويحفظها (إن لم تكن محفوظة).
    @MainActor private func readRich(_ pid: String) async {
        guard let i0 = index(of: pid), let page = pdf?.page(at: i0) else { return }
        if unread(i0) && Premium.shared.active {
            await withCheckedContinuation { c in quietOcr(pid, page) { c.resume() } }
        }
        guard let i = index(of: pid), let key = richKey(i), !rich.store.has(key), !rich.failed.contains(key) else { return }
        let all = words(i)
        let blank = isBlank(i)
        let layer = blank ? [] : TextLayout.pdfWords(page)
        let typed = layer.count >= 3 && TextLayout.hasFonts(page)
        let printed = layer.count >= 3 ? layer : blank ? [] : ocr[pid] ?? layer
        // آخر الكلمات خط اليد وما جُمّل منه
        let hand = Array(all.suffix(handCount(pid)))
        let pen = penStrokes(pid)
        let ink = pen.isEmpty ? nil : InkDrawing(strokes: pen)
        let job = RichReader.Job(page: blank ? nil : page, size: pageSize(i), printed: printed, typed: typed, hand: hand, ink: ink)
        let got = try? await RichReader.shared.read(job)
        if Task.isCancelled { return }
        if let p = got { rich.store.put(key, p) } else { rich.failed.insert(key) }
        if let j = index(of: pid), richKey(j) == key { upgradeMarks(pid) }
    }

    /// القراءة المحسّنة حين يُحتاج إليها: الملخص مفتوح، فتُقرأ الصفحة المفتوحة وجارتاها ثم الصفحات التي فيها تمييز
    /// (والتمييز الجديد يقرأ صفحته وحدها: noteWaiting). تتوقف بإغلاق الملخص وتكمل من حيث توقفت،
    /// وتنتظر أثناء الكتابة والتمرير، وعند انخفاض البطارية أو ارتفاع الحرارة.
    func startRich() {
        guard summaryOpen, !isMap, pdf != nil, rich.job == nil, AppController.shared.summariesOn else { return }
        rich.job = Task(priority: .utility) { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: 300_000_000)
            var seen: Set<String> = []
            while !Task.isCancelled, let s = self, s.richOpen {
                if s.richMustWait {
                    try? await Task.sleep(nanoseconds: 300_000_000)
                    continue
                }
                let n = s.data.pages.count, cur = s.currentPage
                var next: Int?
                for i in [cur, cur + 1, cur - 1] + Set(s.data.marks.filter { $0.inSummary }.compactMap { s.index(of: $0.page) }).sorted() where i >= 0 && i < n {
                    let pid = s.data.pages[i].id
                    // أول نظرة إلى صفحة تستخرج كلماتها: تُوزَّع كي لا تتأخر الواجهة
                    if seen.insert(pid).inserted { await Task.yield(); try? await Task.sleep(nanoseconds: 4_000_000) }
                    if s.todo(i) { next = i; break }
                    if s.richMustWait || s.data.pages.count != n { next = -1; break }
                }
                guard let i = next else { break }
                if i < 0 { continue }
                s.rich.running = true
                guard let pid = s.pageId(i) else { continue }
                await s.readRich(pid)
                s.rich.running = false
            }
            guard let s = self else { return }
            s.rich.running = false
            if !Task.isCancelled { s.rich.job = nil }
            // لا تُستخرج كلمات صفحات لم يحتجها أحد لمجرد التنظيف
            if s.richOpen && !Task.isCancelled && s.data.pages.allSatisfy({ s.rich.keys[$0.id] != nil }) && !s.data.pages.contains(where: { s.handPending($0.id) }) {
                let used = s.data.pages.indices.compactMap { s.richKey($0) }
                if used.count == s.data.pages.count { s.rich.store.keepOnly(Set(used)) }
            }
        }
    }

    private var richOpen: Bool { summaryOpen && AppController.shared.tabs.contains { $0 === self } && AppController.shared.summariesOn }

    @MainActor private var richMustWait: Bool {
        if Date() < RichState.quietAt || -PageReader.touched.timeIntervalSinceNow < 1.2 || RichReader.deviceBusy { return true }
        let app = AppController.shared
        guard let open = app.tabs.first(where: { $0.id == app.activeId }), open !== self else { return false }
        return open.rich.running
    }

    func stopRich() {
        rich.job?.cancel()
        rich.now?.cancel()
        rich.job = nil
    }
}
