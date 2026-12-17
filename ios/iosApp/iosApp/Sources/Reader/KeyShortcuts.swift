import SwiftUI

/// اختصارات لوحة المفاتيح في القارئ (لوحة مفاتيح الآيباد): تظهر في قائمة ⌘ عند الضغط عليه.
/// أزرار مخفية بـ keyboardShortcut: لا تُرى ولا تأخذ مكانًا، والحقول النصية تبقى تأخذ الحروف أولًا.
struct ReaderKeyCommands: View {
    @ObservedObject var session: DocSession
    @EnvironmentObject var app: AppController

    /// لا تعمل أحرف الأدوات والأسهم أثناء كتابة نص.
    private var typing: Bool { session.editingBox != nil || session.editingNote != nil || session.searchOpen }

    var body: some View {
        let s = session
        ZStack {
            key(L("تراجع", "Undo"), "z") { s.undo() }
            key(L("إعادة", "Redo"), "z", [.command, .shift]) { s.redo() }
            key(L("نسخ التحديد", "Copy selection"), "c") { if s.lassoSel != nil { s.lassoCopy(); app.message(L("نُسخ", "Copied")) } }
            key(L("قص التحديد", "Cut selection"), "x") { if s.lassoSel != nil { s.lassoCopy(); s.lassoDelete() } }
            key(L("لصق", "Paste"), "v") { s.pasteClip() }
            key(L("تكرار التحديد", "Duplicate selection"), "d") { if s.lassoSel != nil { s.lassoDuplicate() } }
            key(L("حذف التحديد", "Delete selection"), .delete, []) { if !typing && s.lassoSel != nil { s.lassoDelete() } }
            key(L("بحث في المستند", "Find in document"), "f") { s.openSearch() }
            key(L("حفظ", "Save"), "s") { app.flush(); app.message(L("حُفظ", "Saved")) }
            key(L("إغلاق التبويب", "Close tab"), "w") { app.closeTab(s.id) }
            key(L("التبويب التالي", "Next tab"), .tab, [.control]) { switchTab(1) }
            key(L("التبويب السابق", "Previous tab"), .tab, [.control, .shift]) { switchTab(-1) }
            key(L("إغلاق / إلغاء", "Close / cancel"), .escape, []) { escape() }
            // الأدوات بحرف واحد
            key(L("قلم", "Pen"), "p", []) { if !typing { app.selectTool(.fountain) } }
            key(L("هايلايتر", "Highlighter"), "h", []) { if !typing { app.selectTool(.highlighter) } }
            key(L("ممحاة", "Eraser"), "e", []) { if !typing { app.selectTool(.eraser) } }
            key(L("ليزر", "Laser"), "l", []) { if !typing { app.selectTool(.laser) } }
            // الصفحات، والأسهم تحرك التحديد إن وُجد
            key(L("الصفحة التالية", "Next page"), .pageDown, []) { s.goTo(page: s.currentPage + 1) }
            key(L("الصفحة السابقة", "Previous page"), .pageUp, []) { s.goTo(page: s.currentPage - 1) }
            key(L("أول صفحة", "First page"), .home, []) { s.goTo(page: 0) }
            key(L("آخر صفحة", "Last page"), .end, []) { s.goTo(page: s.pageCount - 1) }
            key(L("يمين", "Right"), .rightArrow, []) { arrow(1, 0) }
            key(L("يسار", "Left"), .leftArrow, []) { arrow(-1, 0) }
            key(L("أسفل", "Down"), .downArrow, []) { arrow(0, 1) }
            key(L("أعلى", "Up"), .upArrow, []) { arrow(0, -1) }
            key(L("تحريك كبير يمينًا", "Nudge right ×10"), .rightArrow, [.shift]) { arrow(10, 0) }
            key(L("تحريك كبير يسارًا", "Nudge left ×10"), .leftArrow, [.shift]) { arrow(-10, 0) }
            key(L("تحريك كبير لأسفل", "Nudge down ×10"), .downArrow, [.shift]) { arrow(0, 10) }
            key(L("تحريك كبير لأعلى", "Nudge up ×10"), .upArrow, [.shift]) { arrow(0, -10) }
        }
        .frame(width: 0, height: 0)
        .opacity(0)
        .accessibilityHidden(true)
        .allowsHitTesting(false)
    }

    private func key(_ title: String, _ k: KeyEquivalent, _ mods: EventModifiers = .command, _ action: @escaping () -> Void) -> some View {
        Button(title, action: action).keyboardShortcut(k, modifiers: mods)
    }

    private func key(_ title: String, _ c: Character, _ mods: EventModifiers = .command, _ action: @escaping () -> Void) -> some View {
        key(title, KeyEquivalent(c), mods, action)
    }

    /// سهم: يحرك التحديد بالنقاط، وبلا تحديد يقلب الصفحات.
    private func arrow(_ dx: CGFloat, _ dy: CGFloat) {
        guard !typing else { return }
        if session.lassoSel != nil {
            session.lassoTransform(dx: dx, dy: dy)
        } else if dy != 0 || dx != 0 {
            let step = (dx + dy) > 0 ? 1 : -1
            session.goTo(page: session.currentPage + step)
        }
    }

    private func escape() {
        let s = session
        if s.searchOpen { s.closeSearch() }
        else if s.lassoSel != nil { s.lassoSel = nil }
        else if s.textSel != nil || s.wordSel != nil { s.textSel = nil; s.wordSel = nil }
        else if s.drawerOpen || s.summaryOpen || s.pageMenuOpen { s.drawerOpen = false; s.summaryOpen = false; s.pageMenuOpen = false }
    }

    private func switchTab(_ d: Int) {
        let ids = app.tabs.map(\.id)
        guard let i = ids.firstIndex(of: session.id), ids.count > 1 else { return }
        app.activate(ids[(i + d + ids.count) % ids.count])
    }
}

/// اختصارات المكتبة: ⌘F البحث، ⌘N ملاحظة جديدة.
struct LibraryKeyCommands: View {
    @EnvironmentObject var app: AppController
    var body: some View {
        ZStack {
            Button(L("بحث في المكتبة", "Search library")) { app.librarySearchRequest = "" }.keyboardShortcut("f", modifiers: .command)
            Button(L("ملاحظة جديدة", "New note")) { app.librarySheetRequest = "newnote" }.keyboardShortcut("n", modifiers: .command)
            Button(L("آخر مستند", "Last document")) { if let id = app.tabs.last?.id { app.activate(id) } }.keyboardShortcut("]", modifiers: .command)
        }
        .frame(width: 0, height: 0).opacity(0).accessibilityHidden(true).allowsHitTesting(false)
    }
}
