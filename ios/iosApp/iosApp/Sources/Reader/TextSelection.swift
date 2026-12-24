import SwiftUI
import PDFKit

// تحديد نص الكتاب بضغط مطوّل بالإصبع (نفس SelectionBar في أندرويد): نسخ، إلى الملخصات،
// اجعله بطاقة، ترجمة، تحديد كل الصفحة.

extension DocSession {
    /// التحديد بمستطيلات نسبية لعرض الصفحة (الأصل أعلى اليسار).
    func selectionRects(_ sel: PDFSelection, page: PDFPage) -> [MarkRect] {
        let w = max(1, TextLayout.displaySize(page).width)
        return sel.selectionsByLine().compactMap { line -> MarkRect? in
            let raw = line.bounds(for: page)
            guard raw.width > 0.5, raw.height > 0.5 else { return nil }
            let r = TextLayout.displayRect(raw, page: page)
            return MarkRect(l: r.minX / w, t: r.minY / w, r: r.maxX / w, b: r.maxY / w)
        }
    }

    /// يضيف النص المحدد إلى الملخصات: بكلماته المقروءة إن وُجدت (فيُدمج ويُرتب كتظليل الهايلايتر)، وإلا بنصه.
    func markSelection(_ sel: PDFSelection) {
        guard let page = sel.pages.first, let doc = pdf else { return }
        let idx = doc.index(for: page)
        guard let pid = pageId(idx) else { return }
        let text = (sel.string ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let rects = selectionRects(sel, page: page)
        guard !text.isEmpty, !rects.isEmpty else { return }
        let c = AppController.shared
        if !markWords(idx, TextLayout.wordsInside(words(idx), rects), color: c.colorFor(.highlighter), inSummary: c.summariesOn) {
            addMark(TextMark(id: UUID().uuidString, page: pid, rects: rects, color: c.colorFor(.highlighter), text: text, createdAt: nowMs(),
                             inSummary: c.summariesOn))
        }
        sayMarked()
    }

    /// يضيف الكلمات المحددة إلى الملخصات.
    func markWords(_ sel: WordSel) {
        let c = AppController.shared
        guard sel.all == words(sel.page), markWords(sel.page, sel.idx, color: c.colorFor(.highlighter), inSummary: c.summariesOn) else { return }
        sayMarked()
    }

    private func sayMarked() {
        let c = AppController.shared
        c.say(.done, c.summariesOn ? L("أُضيف النص إلى الملخصات", "Text added to summaries")
                                   : L("ظُلّل النص دون إضافته إلى الملخصات", "Text highlighted without adding it to summaries"))
    }
}

/// شريط النص المحدد في الكتاب.
struct TextSelectionBar: View {
    @ObservedObject var session: DocSession
    @EnvironmentObject var app: AppController
    @State private var translating = false
    @State private var card: SummaryDrawer.CardDraft? = nil

    var body: some View {
        let text = (session.textSel?.string ?? session.wordSel.map(session.copyText) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        VStack(spacing: 6) {
        // ما الذي حُدّد: بداية النص وعدد كلماته
        if !text.isEmpty {
            let flat = text.replacingOccurrences(of: "\n", with: " ")
            let words = flat.split(whereSeparator: { $0 == " " }).count
            let head = flat.count > 70 ? String(flat.prefix(70)) + "…" : flat
            Text("\(head)  ·  " + L("\(words) كلمة", "\(words) words"))
                .font(Fonts.sans(12.5)).foregroundColor(Palette.barFg).lineLimit(2)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 12).padding(.vertical, 6)
                .frame(maxWidth: 360)
                .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Palette.barBg)
                    .shadow(color: .black.opacity(0.15), radius: 6, y: 2))
                .fixedSize(horizontal: false, vertical: true)
        }
        CtxBar {
            CtxBtn(label: L("إلى الملخصات", "To summaries"), primary: true) {
                if let sel = session.textSel { session.markSelection(sel) } else if let ws = session.wordSel { session.markWords(ws) }
                clear()
            }
            CtxBtn(label: L("نسخ", "Copy")) {
                UIPasteboard.general.string = text
                app.say(.done, L("تم نسخ النص", "Text copied"))
                clear()
            }
            CtxBtn(label: L("بطاقة", "Card")) {
                if Premium.shared.require(.cards) { card = SummaryDrawer.CardDraft(front: "", back: text) }
            }
            CtxBtn(label: L("ترجمة", "Translate")) { if Premium.shared.require(.translate) { translating = true } }
            CtxMore { close in
                CtxItem(label: L("تحديد كل الصفحة", "Select whole page")) {
                    close()
                    if let ws = session.wordSel {
                        session.wordSel = session.selectPageWords(ws.page)
                    } else if let p = session.textSel?.pages.first ?? session.pdf?.page(at: session.currentPage),
                              let all = p.selection(for: p.bounds(for: .cropBox)) {
                        session.textSel = all
                    }
                }
                CtxItem(label: L("إلغاء", "Cancel")) { close(); clear() }
            }
        }
        }
        .appDialog(isPresented: $translating) { close in
            TranslateWindow(text: text, close: close).environmentObject(app)
        }
        .dialogSheet(item: $card) { d in
            CardEditorSheet(card: Card(id: UUID().uuidString, front: d.front, back: d.back, folder: app.entry(session.id)?.folder ?? "",
                                       docId: session.id, source: session.title),
                            folder: app.entry(session.id)?.folder ?? "", onSaved: { clear() })
                .environmentObject(app)
        }
    }

    private func clear() { session.textSel = nil; session.wordSel = nil }
}
