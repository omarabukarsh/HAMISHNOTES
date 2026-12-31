import SwiftUI

/// التحديد في صفحة المكتبة: مستندات ومجلدات معًا، ويبقى عند التنقل بين المجلدات.
/// الضغط المطوّل على مجلد يحدده، والتمرير بعده فوق غيره يحدد كل ما بينهما.
@MainActor final class LibrarySelection: ObservableObject {
    @Published private(set) var on = false
    @Published private(set) var docs: Set<String> = []
    @Published private(set) var folders: Set<String> = []
    /// التمرير جارٍ: الصفحة لا تتحرك تحت الإصبع.
    @Published private(set) var sweeping = false

    /// عنصر في الصفحة.
    enum Item: Hashable {
        case folder(String), doc(String)
        var isFolder: Bool { if case .folder = self { return true }; return false }
    }

    /// العناصر الظاهرة بترتيبها (المجلدات ثم المستندات)، وأماكنها في الصفحة.
    var order: [Item] = []
    /// (مكان المجلد لا يُمحى باختفائه: صف المجلدات قد يُعاد إنشاؤه فيختفي القديم بعد ظهور الجديد. وما ليس في order لا يُحسب.)
    var frames: [Item: CGRect] = [:]
    /// رفع الإصبع بعد الضغط المطوّل لا يُحسب نقرة على المجلد.
    private(set) var swallowTap = false
    private var anchor: Int?
    private var base: (docs: Set<String>, folders: Set<String>) = ([], [])

    var count: Int { docs.count + folders.count }

    func has(_ i: Item) -> Bool {
        switch i {
        case .folder(let p): return folders.contains(p)
        case .doc(let d): return docs.contains(d)
        }
    }

    func start() { if !on { withAnimation(Motion.enter) { on = true } } }

    func end() {
        docs = []
        folders = []
        withAnimation(Motion.enter) { on = false }
    }

    func toggle(_ i: Item) {
        start()
        switch i {
        case .folder(let p): folders.formSymmetricDifference([p])
        case .doc(let d): docs.formSymmetricDifference([d])
        }
    }

    var allSelected: Bool { !order.isEmpty && order.allSatisfy(has) }

    /// كل الظاهر؛ وما حُدد في مجلد آخر يبقى كما هو.
    func toggleAll() {
        let all = allSelected
        for i in order where has(i) == all {
            switch i {
            case .folder(let p): if all { folders.remove(p) } else { folders.insert(p) }
            case .doc(let d): if all { docs.remove(d) } else { docs.insert(d) }
            }
        }
    }

    /// ما حُذف أو تغيّر مساره لا يبقى محددًا.
    func prune(docs d: Set<String>, folders f: Set<String>) {
        if !docs.isSubset(of: d) { docs.formIntersection(d) }
        if !folders.isSubset(of: f) { folders.formIntersection(f) }
    }

    // ---------------------------------------------------------------- التمرير

    func item(at p: CGPoint) -> Int? { order.firstIndex { frames[$0]?.contains(p) == true } }

    func hold(_ path: String) {
        guard !sweeping, let i = order.firstIndex(of: .folder(path)) else { return }
        UIImpactFeedbackGenerator(style: .medium).impactOccurred()
        swallowTap = true
        sweeping = true
        start()
        begin(i)
        apply(i)
    }

    func begin(_ i: Int) {
        anchor = i
        base = (docs, folders)
    }

    func sweep(to p: CGPoint) {
        #if DEBUG
        NSLog("TRAY-DRAG sweep %@ item %d folders %d of %d", NSCoder.string(for: p), item(at: p) ?? -1, frames.keys.filter { $0.isFolder }.count, order.count)
        #endif
        guard anchor != nil, let i = item(at: p) else { return }
        apply(i)
    }

    private func apply(_ j: Int) {
        guard let a = anchor, order.indices.contains(a), order.indices.contains(j) else { return }
        var d = base.docs, f = base.folders
        for i in order[min(a, j)...max(a, j)] {
            switch i {
            case .folder(let p): f.insert(p)
            case .doc(let x): d.insert(x)
            }
        }
        guard d != docs || f != folders else { return }
        if j != a { UISelectionFeedbackGenerator().selectionChanged() }
        docs = d
        folders = f
    }

    func lift() {
        anchor = nil
        guard sweeping else { return }
        #if DEBUG
        NSLog("TRAY-DRAG lift")
        #endif
        sweeping = false
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { [weak self] in if self?.sweeping == false { self?.swallowTap = false } }
    }

    // ---------------------------------------------------------------- ما يُنفَّذ عليه الأمر

    /// المجلدات بلا ما هو داخل مجلد محدد آخر.
    nonisolated static func roots(_ folders: Set<String>, tree: [String]) -> [String] {
        tree.filter { p in folders.contains(p) && !folders.contains { p.hasPrefix($0 + "/") } }
    }

    /// المستندات بلا ما هو داخل المجلدات المحددة.
    nonisolated static func loose(_ docs: Set<String>, _ list: [DocEntry], roots: [String]) -> [DocEntry] {
        list.filter { e in docs.contains(e.id) && !roots.contains { inFolder(e.folder, $0) } }
    }
}

/// ضغط مطوّل على مجلد في الصفحة: يحدده، والتمرير بعده يحدد غيره.
struct FolderSweep: ViewModifier {
    @EnvironmentObject private var sel: LibrarySelection
    let path: String
    @GestureState private var down = false

    func body(content: Content) -> some View {
        content
            .onGeometryChange(for: CGRect.self) { $0.frame(in: .named("libGrid")) } action: { sel.frames[.folder(path)] = $0 }
            .simultaneousGesture(
                LongPressGesture(minimumDuration: 0.4)
                    .sequenced(before: DragGesture(minimumDistance: 0, coordinateSpace: .named("libGrid")))
                    .updating($down) { v, on, _ in if case .second(true, _) = v { on = true } }
                    .onChanged { v in
                        guard case .second(true, let d) = v else { return }
                        sel.hold(path)
                        if let d { sel.sweep(to: d.location) }
                    }
            )
            .onChange(of: down) { _, on in if !on { sel.lift() } }
    }
}

/// علامة التحديد على بطاقة مستند أو مجلد.
struct SelectMark: View {
    let selected: Bool
    var body: some View {
        ZStack {
            Circle().fill(selected ? Lib.strong : Color.white.opacity(0.9))
            Circle().stroke(selected ? Lib.accent : Lib.line, lineWidth: 2)
            if selected { PhIcon("ph_check", Lib.onStrong, 15).transition(.selectionMark) }
        }
        .frame(width: 26, height: 26)
        .transition(.selectionMark)
    }
}

/// أعلى الصفحة أثناء التحديد: إنهاء، والعدد، و«تحديد الكل».
struct SelectionTopBar: View {
    @Environment(\.colorScheme) private var themeTick // يعيد الرسم عند تغيير الثيم
    let count: Int
    let allSelected: Bool
    let onAll: () -> Void
    let onDone: () -> Void

    var body: some View {
        HStack(spacing: 14) {
            Button(action: onDone) {
                PhIcon("ph_close", Lib.text, 16, L("إنهاء التحديد", "End selection"))
                    .frame(width: 40, height: 40).background(Circle().fill(Lib.accentSoft)).contentShape(Circle())
            }
            .buttonStyle(PressScale())
            Text(count == 0 ? L("اختر مستندات أو مجلدات", "Choose documents or folders") : L("\(count) محدد", "\(count) selected"))
                .font(Fonts.sans(18, .bold)).foregroundColor(Lib.text).lineLimit(1)
                .contentTransition(.numericText())
            Spacer(minLength: 8)
            Button(action: onAll) {
                Text(allSelected ? L("إلغاء تحديد الكل", "Deselect all") : L("تحديد الكل", "Select all"))
                    .font(Fonts.sans(14, .bold)).foregroundColor(Lib.accentDeep).lineLimit(1)
                    .padding(.horizontal, 16).frame(height: 38)
                    .overlay(Capsule().stroke(Lib.line, lineWidth: 1)).contentShape(Capsule())
            }
            .buttonStyle(PressScale())
        }
        .padding(.horizontal, 12).padding(.vertical, 9)
        .background(RoundedRectangle(cornerRadius: 20, style: .continuous).fill(Lib.card))
        .roundedBorder(Lib.line, radius: 20)
        .padding(.horizontal, 20).padding(.vertical, 14)
        .animation(Motion.enter, value: count)
    }
}

/// أسفل الصفحة أثناء التحديد: فتح، مشاركة، مفضلة، نقل، تكرار، حذف. المفضلة والتكرار للمستندات وحدها.
struct SelectionActions: View {
    @Environment(\.colorScheme) private var themeTick // يعيد الرسم عند تغيير الثيم
    let docs: Int
    let folders: Int
    /// في المحدد مستند واحد على الأقل.
    let canOpen: Bool
    let onOpen: () -> Void
    let onShare: () -> Void
    let onFavorite: () -> Void
    let onMove: () -> Void
    let onDuplicate: () -> Void
    let onDelete: () -> Void

    var body: some View {
        let any = docs + folders > 0, only = docs > 0 && folders == 0
        HStack(spacing: 4) {
            item("ph_folder_open", L("فتح", "Open"), canOpen, onOpen)
            item("ph_export", L("مشاركة", "Share"), any, onShare)
            item("ph_star", L("المفضلة", "Favorite"), only, onFavorite)
            item("ph_folder", L("نقل", "Move"), any, onMove)
            item("ph_copy", L("تكرار", "Duplicate"), only, onDuplicate)
            item("ph_trash", L("حذف", "Delete"), any, onDelete, danger: true)
        }
        .padding(.horizontal, 10).padding(.vertical, 8)
        .frame(maxWidth: 660)
        .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(Lib.card))
        .roundedBorder(Lib.line, radius: 22)
        .shadow(color: .black.opacity(0.18), radius: 14, y: 5)
        .padding(.horizontal, 20).padding(.vertical, 12)
    }

    private func item(_ icon: String, _ label: String, _ enabled: Bool, _ action: @escaping () -> Void, danger: Bool = false) -> some View {
        let c = danger ? Dlg.danger : Lib.text
        return Button(action: action) {
            VStack(spacing: 5) {
                PhIcon(icon, c, 22)
                Text(label).font(Fonts.sans(12.5, .bold)).foregroundColor(c).lineLimit(1).minimumScaleFactor(0.8)
            }
            .frame(maxWidth: .infinity).padding(.vertical, 6).contentShape(Rectangle())
        }
        .buttonStyle(PressScale())
        .disabled(!enabled)
        .opacity(enabled ? 1 : 0.35)
        .accessibilityIdentifier("select-" + icon)
    }
}

/// ما يُفتح حين يُضغط «فتح» والمحدد مستندات ومجلدات.
struct OpenPlan: Equatable {
    /// بترتيب الصفحة: ما في المجلدات أولًا ثم المستندات.
    var ids: [String] = []
    var locked = 0
    var folders: [String] = []

    static let many = 10

    init(folders: [String], docs: [DocEntry], library: [DocEntry], unlocked: Set<String>, sort: ([DocEntry]) -> [DocEntry]) {
        self.folders = folders
        var seen = Set<String>()
        for e in folders.flatMap({ f in sort(library.filter { inFolder($0.folder, f) }) }) + docs where seen.insert(e.id).inserted {
            if e.locked && !unlocked.contains(e.id) { locked += 1 } else { ids.append(e.id) }
        }
    }

    /// نافذة تأكيد واحدة: للمجلدات، ولأكثر من عشرة، ولتشغيل التبويبات.
    func asks(tabs: Bool) -> Bool { !ids.isEmpty && (!folders.isEmpty && ids.count + locked > 1 || ids.count > Self.many || turnsOn(tabs: tabs)) }
    func turnsOn(tabs: Bool) -> Bool { !tabs && ids.count > 1 }
}

/// تأكيد فتح المجموعة.
struct OpenManySheet: View {
    @EnvironmentObject var app: AppController
    let plan: OpenPlan
    let onOpen: () -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let turnOn = plan.turnsOn(tabs: app.openAsTabs)
        VStack(alignment: .leading, spacing: 0) {
            Text(L("فتح \(AppController.docsWord(plan.ids.count))؟", "Open \(AppController.docsWord(plan.ids.count))?"))
                .font(Fonts.sans(19, .heavy)).foregroundColor(Dlg.text)
            if !plan.folders.isEmpty {
                Text(plan.folders.map { "«\(leafOf($0))»" }.joined(separator: L("، ", ", ")))
                    .font(Fonts.sans(12.5)).foregroundColor(Dlg.sub).lineLimit(2).padding(.top, 3)
            }
            VStack(alignment: .leading, spacing: 8) {
                if turnOn {
                    Text(L("«فتح المستندات في تبويبات» متوقف، وسيُشغَّل لفتحها كلها.", "“Open documents as tabs” is off. It will be turned on to open them all."))
                } else if plan.ids.count > 1 {
                    Text(L("يُفتح كل مستند في تبويب.", "Each document opens in its own tab."))
                }
                if plan.ids.count > OpenPlan.many {
                    Text(L("يُحمَّل الأول الآن، والبقية عند ضغط تبويبها.", "The first loads now, and the rest when you tap their tabs."))
                }
                if plan.locked > 0 {
                    Text(L("\(plan.locked) مقفل لن يُفتح معها", "\(plan.locked) locked, won’t be opened with them")).foregroundColor(Dlg.danger)
                }
            }
            .font(Fonts.sans(14)).foregroundColor(Dlg.sub).fixedSize(horizontal: false, vertical: true)
            .padding(.top, 14)
            HStack(spacing: 10) {
                DlgButton(label: turnOn ? L("تشغيلها وفتح الكل", "Turn on and open all") : L("فتح", "Open"), primary: true) { dismiss(); onOpen() }
                    .accessibilityIdentifier("open-confirm")
                DlgButton(label: L("إلغاء", "Cancel"), primary: false) { dismiss() }
            }
            .padding(.top, 18)
        }
        .selectionCard()
    }
}

// ---------------------------------------------------------------- مجلد في الصفحة

/// مجلد في صفحة المكتبة: نقرة تفتحه (أو تحدده أثناء التحديد)، وضغط مطوّل يحدده، و⋮ يفتح خياراته.
struct PageFolder: View {
    @EnvironmentObject var app: AppController
    @EnvironmentObject var sel: LibrarySelection
    let path: String
    /// مجلد داخل مادة.
    var section = false
    @Binding var sheet: LibrarySheet?
    @State private var menuOpen = false

    private func open() {
        app.libraryFolder = path
        app.libraryFilter = .all
    }

    var body: some View {
        FolderTile(name: leafOf(path), count: app.countIn(path), selected: app.libraryFolder == path,
                   section: section, color: app.folderColor(path), sections: section ? 0 : app.sectionsOf(path).count, pagesLeft: section ? app.pagesLeft(path) : nil,
                   checked: sel.on ? sel.has(.folder(path)) : nil, id: path) {
            guard !sel.swallowTap else { return }
            if sel.on { sel.toggle(.folder(path)) } else { open() }
        } onMenu: { menuOpen = true }
        .overlay(alignment: .bottomTrailing) {
            // مكان زر ⋮: منه تخرج النافذة
            Color.clear.frame(width: 30, height: 34).allowsHitTesting(false)
                .popover(isPresented: $menuOpen) {
                    FolderMenu(path: path, sheet: $sheet, close: { menuOpen = false },
                               onOpen: sel.on ? open : nil, onOrder: { sheet = .orderFolders(parentOf(path)) })
                        .environmentObject(app).presentationCompactAdaptation(.popover)
                }
        }
        .modifier(FolderSweep(path: path))
    }
}

/// خيارات مادة أو مجلد: من ⋮ في الصفحة، ومن الضغط المطوّل في القائمة الجانبية.
struct FolderMenu: View {
    @EnvironmentObject var app: AppController
    let path: String
    @Binding var sheet: LibrarySheet?
    let close: () -> Void
    /// أثناء التحديد النقرة تحدد، فالفتح من هنا.
    var onOpen: (() -> Void)? = nil
    var onOrder: (() -> Void)? = nil

    private func saveSummary() {
        app.message(L("جارٍ حفظ ملخص الموضوع…", "Saving topic summary…"))
        DispatchQueue.main.async {
            if let u = Exporter.folderSummary(path) { sheet = .exported(u) }
            else { app.say(.error, L("لا توجد ملخصات في مستندات هذا الموضوع", "No summaries in this topic’s documents")) }
        }
    }

    @ViewBuilder private var first: some View {
        if let open = onOpen { FolderMenuRow(icon: "ph_books", label: L("فتح", "Open")) { close(); open() } }
    }

    @ViewBuilder private var order: some View {
        if let order = onOrder { FolderMenuRow(icon: "ph_list", label: L("ترتيب المجلدات…", "Arrange folders…")) { close(); order() } }
    }

    var body: some View {
        if !path.contains("/") {
            FolderActionMenu(path: path, title: path, info: docsCount(app.countIn(path)), infoAlert: app.examLeft(path).map(examLabel),
                             quick: [
                                MenuQuick(icon: "ph_cards", label: L("البطاقات", "Cards")) { app.openDeck = path },
                                MenuQuick(icon: "ph_export", label: L("مشاركة", "Share")) { sheet = .shareSubject(path) },
                                MenuQuick(icon: "ph_timer", label: L("الامتحان", "Exam")) { sheet = .exam(path) },
                                MenuQuick(icon: "ph_pencil", label: L("تسمية", "Rename")) { sheet = .renameFolder(path) },
                             ], dismiss: close) {
                first
                FolderMenuRow(icon: "ph_plus", label: L("مجلد جديد بداخلها…", "New folder inside…")) { close(); sheet = .newSection(path) }
                FolderMenuRow(icon: "ph_summary", label: L("حفظ ملخص الموضوع كاملًا (PDF)", "Save the whole summary (PDF)")) { close(); saveSummary() }
                FolderMenuRow(icon: "ph_folder", label: L("نقل الموضوع إلى مجلد…", "Move into a folder…")) { close(); sheet = .moveFolder(path) }
                order
                MenuDivider()
                FolderMenuRow(icon: "ph_cards", label: L("حذف بطاقات الموضوع…", "Delete topic cards…"), danger: true) { close(); sheet = .deleteCards(path) }
                FolderMenuRow(icon: "ph_trash", label: L("حذف الموضوع…", "Delete topic…"), danger: true) { close(); app.deletingSubject = path }
            }
        } else {
            FolderActionMenu(path: path, title: leafOf(path), info: docsCount(app.countIn(path)) + L(" · في \(folderLabel(parentOf(path)))", " · in \(folderLabel(parentOf(path)))"),
                             quick: [
                                MenuQuick(icon: "ph_export", label: L("مشاركة", "Share")) { sheet = .shareSubject(path) },
                                MenuQuick(icon: "ph_pencil", label: L("تسمية", "Rename")) { sheet = .renameFolder(path) },
                                MenuQuick(icon: "ph_folder", label: L("نقل", "Move")) { sheet = .moveFolder(path) },
                             ], dismiss: close) {
                first
                FolderMenuRow(icon: "ph_plus", label: L("مجلد جديد بداخله…", "New folder inside…")) { close(); sheet = .newSection(path) }
                order
                MenuDivider()
                FolderMenuRow(icon: "ph_trash", label: L("حذف المجلد", "Delete folder"), danger: true, hint: L("تبقى المستندات", "documents stay")) {
                    close(); app.deleteFolderWithUndo(path)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- النوافذ

/// ترتيب المواد أو المجلدات داخل مجلد كما تظهر في الصفحة (القائمة الجانبية لها ترتيبها).
struct OrderFoldersSheet: View {
    @EnvironmentObject var app: AppController
    /// المجلد الذي تُرتَّب محتوياته («» = المواضيع).
    let parent: String

    private var list: [String] { app.pageSorted(parent.isEmpty ? app.folders : app.childrenOf(parent)) }

    var body: some View {
        SheetScaffold(title: L("ترتيب المجلدات", "Arrange folders")) {
            VStack(alignment: .leading, spacing: 8) {
                Text(L("اسحب من ☰ إلى المكان الجديد. القائمة الجانبية لها ترتيبها الخاص.", "Drag ☰ to the new place. The sidebar keeps its own order."))
                    .font(Fonts.sans(13)).foregroundColor(Lib.muted).padding(.horizontal, 22)
                List {
                    ForEach(list, id: \.self) { p in
                        HStack(spacing: 12) {
                            SmallFolderIcon(section: !parent.isEmpty, color: app.folderColor(p), size: 26)
                            Text(leafOf(p)).font(Fonts.sans(15, .bold)).foregroundColor(Lib.text).lineLimit(1)
                            Spacer(minLength: 8)
                            Text("\(app.countIn(p))").font(Fonts.sans(13)).foregroundColor(Lib.muted).monospacedDigit()
                        }
                        .padding(.vertical, 4)
                        .listRowBackground(Lib.card)
                        .accessibilityElement(children: .combine)
                        .accessibilityIdentifier("arrange-\(p)")
                    }
                    .onMove { from, to in
                        guard let i = from.first else { return }
                        app.placeFolder(list[i], at: to > i ? to - 1 : to, page: true)
                        app.saveFolders()
                    }
                }
                .environment(\.editMode, .constant(.active))
                .scrollContentBackground(.hidden)
            }
        }
        .presentationDetents([.medium, .large])
    }
}

/// نقل المحدد (مجلدات، ومعها مستندات) إلى مكان واحد.
struct MoveSelectionSheet: View {
    @EnvironmentObject var app: AppController
    let folders: [String]
    let docs: [DocEntry]
    let onDone: () -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let places = Set(folders.map { parentOf($0) } + docs.map { $0.folder })
        SheetScaffold(title: folders.count == 1 && docs.isEmpty ? L("نقل «\(leafOf(folders[0]))» إلى…", "Move “\(leafOf(folders[0]))” to…")
                      : L("نقل \(folders.count + docs.count) عناصر إلى…", "Move \(folders.count + docs.count) items to…")) {
            FolderPickerList(current: places.count == 1 ? places.first : nil,
                             noneLabel: docs.isEmpty ? L("مواضيع مستقلة", "Topics of their own") : L("خارج المواضيع", "Not in a topic"),
                             noneIcon: "ph_folder", hint: L("اختر المجلد الذي سيوضع بداخله", "Choose the folder to put it in"), allowCreate: false,
                             disabled: { to in places == [to] || folders.contains { to == $0 || to.hasPrefix($0 + "/") } }) { to in
                app.moveSelection(folders, docs.map { $0.id }, to)
                onDone()
                dismiss()
            }
        }
        .presentationDetents([.medium, .large])
    }
}

/// حذف محدد فيه مجلدات: المجلدات وحدها (تبقى مستنداتها)، أو كل ما بداخلها.
struct DeleteSelectionSheet: View {
    @EnvironmentObject var app: AppController
    let folders: [String]
    let docs: [DocEntry]
    let onDone: () -> Void
    @State private var everything = false
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let inside = app.library.filter { e in folders.contains { inFolder(e.folder, $0) } }.count
        VStack(alignment: .leading, spacing: 0) {
            Text(folders.count == 1 && docs.isEmpty ? L("حذف «\(leafOf(folders[0]))»؟", "Delete “\(leafOf(folders[0]))”?")
                 : L("حذف \(folders.count + docs.count) عناصر؟", "Delete \(folders.count + docs.count) items?"))
                .font(Fonts.sans(19, .heavy)).foregroundColor(Dlg.text)
            Text(folders.map { "«\(leafOf($0))»" }.joined(separator: L("، ", ", ")))
                .font(Fonts.sans(12.5)).foregroundColor(Dlg.sub).lineLimit(2).padding(.top, 3)
            VStack(spacing: 10) {
                PkgOption(title: L("حذف المجلدات فقط", "Delete the folders only"),
                          desc: L("مستنداتها تبقى في مكتبتك.", "Their documents stay in your library."), selected: !everything) { everything = false }
                PkgOption(title: L("حذف المجلدات وكل ما بداخلها", "Delete the folders and everything inside"),
                          desc: L("يُحذف معها \(AppController.docsWord(inside)) وبطاقاتها.", "Also deletes \(AppController.docsWord(inside)) and their cards."),
                          selected: everything) { everything = true }
            }
            .padding(.top, 16)
            if !docs.isEmpty {
                Text(L("ويُحذف \(AppController.docsWord(docs.count)) حددته خارجها", "And \(AppController.docsWord(docs.count)) you selected outside them"))
                    .font(Fonts.sans(12.5, .bold)).foregroundColor(Dlg.danger).padding(.top, 10)
            }
            HStack(spacing: 6) {
                PhIcon("ph_undo", Dlg.sub, 14)
                Text(L("يمكنك التراجع خلال 10 ثوانٍ", "You can undo it for 10 seconds")).font(Fonts.sans(12)).foregroundColor(Dlg.sub)
            }
            .padding(.top, 12)
            HStack(spacing: 10) {
                Button {
                    dismiss()
                    app.deleteSelection(folders, docs, everything: everything)
                    onDone()
                } label: {
                    Text(L("حذف", "Delete")).font(Fonts.sans(15, .bold)).foregroundColor(.white)
                        .frame(maxWidth: .infinity).frame(height: 46)
                        .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Dlg.danger)).contentShape(Rectangle())
                }
                .buttonStyle(PressScale())
                DlgButton(label: L("إلغاء", "Cancel"), primary: false) { dismiss() }
            }
            .padding(.top, 16)
        }
        .selectionCard()
    }
}

/// مشاركة عدة مواضيع أو مجلدات: ملف .hamish لكل واحد (ومعها المستندات المحددة وحدها)، تُشارك كلها مرة واحدة.
struct ShareTopicsSheet: View {
    @EnvironmentObject var app: AppController
    let folders: [String]
    let docs: [DocEntry]
    let onDone: () -> Void
    @State private var busy = false
    @State private var cancel = SubjectShareSheet.CancelFlag()
    @State private var progress: Double = 0
    @State private var status = ""
    @State private var shareItems: [URL]? = nil
    @Environment(\.dismiss) private var dismiss

    private func ready(_ f: String) -> Int { SubjectPackage.docs(app.library, f, maps: true, unlocked: app.unlocked).count }
    private var openDocs: [DocEntry] { docs.filter { !$0.locked || app.unlocked.contains($0.id) } }

    var body: some View {
        let any = !openDocs.isEmpty || folders.contains { ready($0) > 0 }
        let locked = app.library.filter { e in
            e.locked && !app.unlocked.contains(e.id) && (docs.contains { $0.id == e.id } || folders.contains { inFolder(e.folder, $0) })
        }.count
        VStack(alignment: .leading, spacing: 0) {
            Text(!docs.isEmpty ? L("مشاركة \(folders.count + docs.count) عناصر", "Share \(folders.count + docs.count) items")
                 : folders.contains { $0.contains("/") } ? L("مشاركة \(folders.count) مجلدات", "Share \(folders.count) folders")
                 : L("مشاركة \(folders.count) مواضيع", "Share \(folders.count) topics"))
                .font(Fonts.sans(19, .heavy)).foregroundColor(Dlg.text)
            Text(L("ملف لكل واحد، ومن يفتحه يُضاف عنده كاملًا مع ما كتبته", "One file for each; opening it adds all of it, with your work"))
                .font(Fonts.sans(12.5)).foregroundColor(Dlg.sub).padding(.top, 3)
            ScrollView {
                VStack(spacing: 8) {
                    ForEach(folders, id: \.self) { f in
                        let n = ready(f)
                        row("ph_folder", SubjectPackage.fileName(f), n == 0 ? L("فارغ، لن يُضاف", "Empty, won’t be included") : AppController.docsWord(n))
                            .opacity(n == 0 ? 0.5 : 1)
                    }
                    ForEach(openDocs) { d in row("ph_note", d.name + ".pdf", L("مستند", "Document")) }
                }
            }
            .scrollBounceBehavior(.basedOnSize)
            .frame(maxHeight: CGFloat(min(5, folders.count + openDocs.count)) * 66)
            .padding(.top, 16)
            if locked > 0 {
                Text(L("\(locked) مستند مقفل لن يُضاف", "\(locked) locked document(s) won’t be included"))
                    .font(Fonts.sans(12)).foregroundColor(Dlg.danger).padding(.top, 8)
            }
            if busy {
                VStack(alignment: .leading, spacing: 6) {
                    Text(status).font(Fonts.sans(12.5)).foregroundColor(Dlg.sub).lineLimit(1)
                    ProgressView(value: progress).tint(Dlg.primary)
                }
                .padding(.top, 12)
            }
            DlgButton(label: L("مشاركة", "Share"), primary: true, enabled: any && !busy, action: make).padding(.top, 16)
            Button { if busy { cancel.on = true } else { dismiss() } } label: {
                Text(L("إلغاء", "Cancel")).font(Fonts.sans(13.5)).foregroundColor(Dlg.sub)
                    .frame(maxWidth: .infinity).padding(.vertical, 6).contentShape(Rectangle())
            }
            .buttonStyle(.plain).padding(.top, 10)
        }
        .selectionCard()
        .sheet(item: Binding(get: { shareItems.map { IdURLs(urls: $0) } }, set: { shareItems = $0?.urls }), onDismiss: { dismiss(); onDone() }) { u in
            ShareSheet(items: u.urls)
        }
    }

    private func row(_ icon: String, _ name: String, _ sub: String) -> some View {
        HStack(spacing: 12) {
            PhIcon(icon, Lib.accentDeep, 20).frame(width: 38, height: 38)
                .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Lib.accentSoft))
            VStack(alignment: .leading, spacing: 2) {
                Text(name).font(Fonts.sans(14.5, .bold)).foregroundColor(Dlg.text).lineLimit(1).truncationMode(.middle)
                Text(sub).font(Fonts.sans(12)).foregroundColor(Dlg.sub).lineLimit(1)
            }
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 12).frame(height: 58)
        .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).strokeBorder(Dlg.border, lineWidth: 1))
    }

    private func make() {
        busy = true
        progress = 0
        status = L("تجهيز…", "Preparing…")
        let flag = SubjectShareSheet.CancelFlag()
        cancel = flag
        let files = openDocs
        let ids = Set(files.map { $0.id })
        app.tabs.filter { ids.contains($0.id) }.forEach { $0.flush() }
        SubjectPackage.exportAll(folders.filter { ready($0) > 0 }, docs: files, progress: { progress = $0; status = $1 }, cancelled: { flag.on }) { urls in
            busy = false
            if let urls, !urls.isEmpty { shareItems = urls }
        }
    }
}

private extension View {
    func selectionCard() -> some View {
        padding(22)
            .frame(maxWidth: 440)
            .background(RoundedRectangle(cornerRadius: 24, style: .continuous).fill(Dlg.card))
            .overlay(RoundedRectangle(cornerRadius: 24, style: .continuous).stroke(Dlg.border, lineWidth: 1))
            .shadow(color: .black.opacity(0.22), radius: 18, y: 8)
    }
}
