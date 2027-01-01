import SwiftUI
import PhotosUI
import UniformTypeIdentifiers
import VisionKit

/// النوافذ التي تفتح من المكتبة.
enum LibrarySheet: Identifiable {
    case rename(DocEntry), move([DocEntry]), cover(DocEntry), share([String])
    case newNote, newMap, newCard, importCards, addFolder, renameFolder(String), exam(String), textSearch, scan
    case newSection(String), moveFolder(String), shareSubject(String), cardsChoice
    case orderFolders(String), deleteCards(String), exported(URL)
    case moveMany([String], [DocEntry]), deleteMany([String], [DocEntry]), shareMany([String], [DocEntry]), openMany(OpenPlan)
    var id: String {
        switch self {
        case .rename(let e): return "rename" + e.id
        case .move(let l): return "move" + l.map { $0.id }.joined()
        case .cover(let e): return "cover" + e.id
        case .share(let l): return "share" + l.joined()
        case .newNote: return "newNote"
        case .newMap: return "newMap"
        case .newCard: return "newCard"
        case .importCards: return "importCards"
        case .addFolder: return "addFolder"
        case .renameFolder(let f): return "rf" + f
        case .exam(let f): return "exam" + f
        case .textSearch: return "textSearch"
        case .scan: return "scan"
        case .newSection(let f): return "ns" + f
        case .moveFolder(let f): return "mf" + f
        case .shareSubject(let f): return "ss" + f
        case .cardsChoice: return "cardsChoice"
        case .orderFolders(let f): return "order" + f
        case .deleteCards(let f): return "dc" + f
        case .exported(let u): return "ex" + u.path
        case .moveMany(let f, let d): return "mm" + (f + d.map { $0.id }).joined()
        case .deleteMany(let f, let d): return "dm" + (f + d.map { $0.id }).joined()
        case .shareMany(let f, let d): return "sm" + (f + d.map { $0.id }).joined()
        case .openMany(let p): return "om" + (p.folders + p.ids).joined()
        }
    }
}

struct LibraryScreen: View {
    /// لقطات المحاكي: تفتح قائمة أول مادة ("*") أو أول مجلد داخلي ("sub").
    static var demoFolderMenu: String? = nil
    @StateObject private var drag = SubjectDrag()
    @EnvironmentObject var app: AppController
    @ObservedObject var pm = Premium.shared
    @State private var sheet: LibrarySheet? = nil
    @State private var importing = false
    @State private var importingSubject = false
    @StateObject private var sel = LibrarySelection()
    @State private var deleteTarget: [DocEntry] = []
    @State private var confirmDelete = false
    /// ملاحظة من الصور: منتقي الصور (بترتيب الاختيار) ثم نافذة المراجعة
    @State private var photoPicking = false
    @State private var photoPicks: [PhotosPickerItem] = []
    @State private var searchOpen = false
    @State private var searchSeed = ""
    /// التحديد بالسحب الجانبي: قُرِّر اتجاهه، وبدأ فعلًا.
    @State private var dragDecided = false
    @State private var dragOn = false
    /// القائمة الجانبية مفتوحة فوق الصفحة (حين لا يتسع العرض لتثبيتها بجانبها).
    @State private var drawerOpen = false

    private var rangeDrag: some Gesture {
        DragGesture(minimumDistance: 12, coordinateSpace: .named("libGrid"))
            .onChanged { v in
                // الضغط المطوّل على مجلد له حركته
                guard !sel.sweeping else { return }
                if !dragDecided {
                    dragDecided = true
                    // يبدأ التحديد بالسحب من مستند، وفقط إن كانت الحركة جانبية (العمودية تبقى للتمرير)
                    guard abs(v.translation.width) > abs(v.translation.height), let i = sel.item(at: v.startLocation), !sel.order[i].isFolder else { return }
                    dragOn = true
                    sel.begin(i)
                    UISelectionFeedbackGenerator().selectionChanged()
                }
                if dragOn { sel.sweep(to: v.location) }
            }
            .onEnded { _ in
                if dragOn { sel.lift() }
                dragDecided = false
                dragOn = false
            }
    }

    private var query: String { app.libraryQuery.trimmingCharacters(in: .whitespaces) }

    private var docs: [DocEntry] {
        let folder = app.libraryFolder
        // داخل مجلد له مجلدات فرعية: «خارج المجلدات» فقط، أو كل ما تحته (أو عند البحث)
        let onlyLoose = folder.map { !app.subjectShowAll && query.isEmpty && !app.childrenOf($0).isEmpty } ?? false
        let looseOnly = folder == nil && allLoose
        let base = app.library.filter { e in
            guard query.isEmpty || e.name.localizedCaseInsensitiveContains(query) else { return false }
            guard let f = folder else { return !looseOnly || e.folder.isEmpty }
            return onlyLoose ? e.folder == f : inFolder(e.folder, f)
        }
        switch app.libraryFilter {
        case .recent: return Array(base.sorted { $0.activityAt > $1.activityAt }.prefix(24))
        case .all: return sortDocs(base)
        case .favorites: return sortDocs(base.filter { $0.favorite })
        }
    }

    /// «خارج المواد» مفعّل في «كل المستندات» (بلا بحث).
    private var allLoose: Bool { app.allLooseOnly && app.libraryFilter == .all && query.isEmpty && !app.folders.isEmpty }

    /// أقسام المادة المفتوحة (تظهر كمجلدات فوق المستندات).
    private var openSections: [String] {
        guard let f = app.libraryFolder, query.isEmpty else { return [] }
        return app.pageSorted(app.childrenOf(f))
    }

    private func sortDocs(_ l: [DocEntry]) -> [DocEntry] {
        switch app.librarySort {
        case .lastOpened: return l.sorted { $0.activityAt > $1.activityAt }
        case .name: return l.sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending }
        case .dateAdded: return l.sorted { $0.addedAt > $1.addedAt }
        }
    }

    /// من هذا العرض القائمة ثابتة بجانب الصفحة، وفي الأضيق تنزلق فوقها.
    static let pinWidth: CGFloat = 840
    /// من هذا العرض للمكتبة إطارها وهوامشها الكاملة.
    static let frameWidth: CGFloat = 600

    /// القائمة الجانبية والصفحة.
    private var screen: some View {
        GeometryReader { g in
            let wide = g.size.width >= Self.frameWidth
            let pinned = g.size.width >= Self.pinWidth
            let side = pinned && !app.sidebarHidden
            HStack(spacing: 0) {
                // اختصارات لوحة المفاتيح (حجمها صفر)
                if app.activeId == nil { LibraryKeyCommands() }
                if side { Spine(sheet: $sheet).transition(.move(edge: .leading)) }
                page(wide, pinned: pinned, width: g.size.width - (side ? Spine.width : 0))
                    .padding(.top, wide && app.tabBarShown ? LibraryFrame.drop : 0)
            }
            .background {
                Group {
                    if wide { LibraryFrame(side: Spine.width, bar: app.tabBarShown, open: side) } else { Lib.bg }
                }
                .ignoresSafeArea()
            }
            .overlay { if !pinned { drawer } }
            .onChange(of: pinned) { _, on in if on { drawerOpen = false } }
        }
        .background(Lib.bg.ignoresSafeArea())
        .environmentObject(drag)
        .environmentObject(sel)
        .onChange(of: placeKey) { _, _ in LibraryPlace.clear() }
        .onChange(of: app.folders) { _, _ in prune() }
        .onChange(of: app.sections) { _, _ in prune() }
        .onChange(of: app.library.count) { _, _ in prune() }
    }

    /// القائمة الجانبية نفسها فوق الصفحة، وما خلفها معتم. الشريط الأزرق فوقها يبقى ظاهرًا.
    private var drawer: some View {
        ZStack(alignment: .leading) {
            if drawerOpen {
                Color.black.opacity(0.5)
                    .ignoresSafeArea(edges: app.tabBarShown ? [.bottom, .horizontal] : .all)
                    .contentShape(Rectangle())
                    .onTapGesture { closeDrawer() }
                    .accessibilityLabel(L("إغلاق", "Close"))
                    .accessibilityAddTraits(.isButton)
                    .transition(.opacity)
                Spine(sheet: $sheet)
                    .background {
                        let shape = UnevenRoundedRectangle(bottomTrailingRadius: LibraryFrame.radius, topTrailingRadius: LibraryFrame.radius)
                        shape.fill(Lib.side).overlay(shape.strokeBorder(Lib.rule, lineWidth: 1))
                            .ignoresSafeArea(edges: app.tabBarShown ? .bottom : .vertical)
                    }
                    .environment(\.closeLibraryDrawer, closeDrawer)
                    .transition(.move(edge: .leading))
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
    }

    private func closeDrawer() { withAnimation(Motion.slide) { drawerOpen = false } }

    private func prune() { sel.prune(docs: Set(app.library.map { $0.id }), folders: Set(app.folders + app.sections)) }

    private func page(_ wide: Bool, pinned: Bool, width: CGFloat) -> some View {
        VStack(spacing: 0) {
            topBar(wide, pinned: pinned, width: width)
            if let f = app.libraryFolder {
                // المجلد يتبع بطاقات مادته وموعد امتحانها (زر صغير بجانب «بطاقات المادة» بدل البطاقة الكبيرة)
                HStack {
                    CardsButton(label: L("بطاقات الموضوع", "Topic cards")) { app.openDeck = subjectOf(f) }
                    ExamDateButton(subject: subjectOf(f)) { sheet = .exam(subjectOf(f)) }
                    Spacer()
                }
                .padding(.horizontal, wide ? 28 : 20).padding(.vertical, 4)
            } else if app.libraryFilter != .favorites {
                // كل البطاقات: زر تحت العنوان بشكل «بطاقات الموضوع» (في الأحدث وكل المستندات)
                HStack {
                    CardsButton(label: L("كل البطاقات", "All cards")) { app.openDeck = "*" }
                    Spacer()
                }
                .padding(.horizontal, wide ? 28 : 20).padding(.vertical, 4)
            }
            // ثابت عند التمرير: تحت صف «بطاقات المادة»، أو تحت العنوان
            if wide {
                let row = app.libraryFolder != nil || app.libraryFilter != .favorites
                SideRule(margin: 28).padding(.top, row ? 6 : 0).padding(.bottom, row ? 8 : 12)
            }
            if app.importing { ProgressView().progressViewStyle(.linear).tint(Lib.accent).frame(height: 2) }
            content(wide, pinned: pinned, width: width)
                .safeAreaInset(edge: .bottom, spacing: 0) {
                    if sel.on { selectionActions.transition(.move(edge: .bottom).combined(with: .opacity)) }
                }
        }
    }

    /// العنوان والأزرار، أو شريط التحديد مكانهما.
    private func topBar(_ wide: Bool, pinned: Bool, width: CGFloat) -> some View {
        Group {
            if sel.on {
                SelectionTopBar(count: sel.count, allSelected: sel.allSelected, onAll: { sel.toggleAll() }, onDone: { sel.end() })
                    .transition(.headerSwap)
            } else {
                header(wide, pinned: pinned, width: width)
                    .transition(.headerSwap)
            }
        }
        .animation(Motion.enter, value: sel.on)
    }

    var body: some View {
        screen
        .fullScreenCover(isPresented: $searchOpen, onDismiss: { searchSeed = "" }) { LibrarySearchPage(initial: searchSeed).environmentObject(app) }
        .onAppear(perform: takeRequests)
        .onChange(of: app.librarySearchRequest) { _, _ in takeRequests() }
        .onChange(of: app.libraryMoveRequest) { _, _ in takeRequests() }
        .onChange(of: app.librarySheetRequest) { _, _ in takeRequests() }
        .fileImporter(isPresented: $importing, allowedContentTypes: importingSubject ? [SubjectPackage.type, .zip]
                      : OfficeConverter.types + [SubjectPackage.type, .zip, .image],
                      allowsMultipleSelection: !importingSubject) { r in
            importingSubject = false
            guard case .success(var urls) = r else { return }
            // «استيراد» واحد يعرف النوع: ملف مادة (.hamish) يُفتح مادةً كاملة، والصور تصير ملاحظة
            func isPkg(_ u: URL) -> Bool { [SubjectPackage.ext, "zip"].contains(u.pathExtension.lowercased()) }
            func isImage(_ u: URL) -> Bool { UTType(filenameExtension: u.pathExtension)?.conforms(to: .image) == true }
            for u in urls where isPkg(u) { SubjectPackage.openPicked(u) }
            let images: [ComposeItem] = urls.filter(isImage).compactMap { u in
                let scoped = u.startAccessingSecurityScopedResource()
                defer { if scoped { u.stopAccessingSecurityScopedResource() } }
                return (try? Data(contentsOf: u)).map { ComposeItem(image: $0) }
            }
            if !images.isEmpty { app.openCompose(ComposeRequest(pdf: false, items: images)) }
            urls.removeAll { isPkg($0) || isImage($0) }
            guard !urls.isEmpty else { return }
            // عدة ملفات PDF: نافذة تسأل مستند واحد أم كل ملف وحده؛ ملف واحد يُستورد مباشرة كما كان
            let pdfs = urls.filter { $0.pathExtension.lowercased() == "pdf" }
            if pdfs.count > 1 && pdfs.count == urls.count {
                app.openCompose(ComposeRequest(pdf: true, items: pdfs.map { ComposeItem(url: $0) }))
            } else {
                app.importDocuments(urls)
            }
        }
        .dialogSheet(item: Binding(get: { app.subjectImportPending }, set: { app.subjectImportPending = $0 })) { p in
            SubjectImportSheet(p: p).environmentObject(app)
        }
        .photosPicker(isPresented: $photoPicking, selection: $photoPicks, maxSelectionCount: nil,
                      selectionBehavior: .ordered, matching: .images, preferredItemEncoding: .compatible)
        .onChange(of: photoPicks) { _, picks in
            guard !picks.isEmpty else { return }
            photoPicks = []
            loadPhotos(picks)
        }
        .bigSheet(isPresented: $app.composeOpen, width: 0.94, height: 0.9, maxHeight: 900, maxWidth: 640) {
            if let r = app.compose {
                ComposeReviewView(request: r, initialFolder: app.libraryFolder ?? "")
                    .environmentObject(app).id(r.id)
            }
        }
        // ملاحظة جديدة، و«الغلاف والورق» لمستند: نافذة كبيرة واحدة بعمودين؛ والأسماء في نافذة حوار مثل أندرويد
        .bigSheet(isPresented: Binding(get: { LibraryScreen.isCoverPaper(sheet) }, set: { if !$0 { sheet = nil } }),
                  width: 0.94, height: 0.92, maxHeight: 900, maxWidth: 1040) {
            if case .cover(let e)? = sheet {
                CoverPaperSheet(entry: e).id(e.id)
            } else {
                CoverPaperSheet(onCreate: { choice, name, cover in app.createNote(name, choice, cover: cover) })
            }
        }
        .dialogSheet(isPresented: Binding(get: { sheet.map(LibraryScreen.isNameDialog) ?? false }, set: { if !$0 { sheet = nil } })) {
            if let s = sheet { sheetView(s) }
        }
        .sheet(item: Binding(get: { sheet.flatMap { LibraryScreen.isNameDialog($0) || LibraryScreen.isCoverPaper($0) ? nil : $0 } }, set: { sheet = $0 })) { s in sheetView(s) }
        .dialogSheet(item: Binding(get: { app.deletingSubject.map { IdString(id: $0) } }, set: { app.deletingSubject = $0?.id })) { f in
            DeleteSubjectSheet(name: f.id).environmentObject(app)
        }
    }

    /// يقرأ الصور المختارة بترتيب اختيارها ثم يفتح نافذة المراجعة.
    private func loadPhotos(_ picks: [PhotosPickerItem]) {
        app.importing = true
        Task {
            var items: [ComposeItem] = []
            for p in picks {
                if let d = try? await p.loadTransferable(type: Data.self) { items.append(ComposeItem(image: d)) }
            }
            let loaded = items
            await MainActor.run {
                app.importing = false
                if loaded.isEmpty {
                    app.say(.error, L("تعذرت قراءة الصور", "Could not read the photos"))
                } else {
                    if loaded.count < picks.count {
                        app.say(.error, L("تعذرت قراءة \(picks.count - loaded.count) من الصور", "\(picks.count - loaded.count) photos could not be read"))
                    }
                    app.openCompose(ComposeRequest(pdf: false, items: loaded))
                }
            }
        }
    }

    /// طلبات من خارج المكتبة (اختصارات لوحة المفاتيح ولقطات المعاينة): فتح البحث أو نافذة النقل.
    private func takeRequests() {
        if let q = app.librarySearchRequest {
            app.librarySearchRequest = nil
            searchSeed = q
            searchOpen = true
        }
        let ids = app.libraryMoveRequest
        if !ids.isEmpty {
            app.libraryMoveRequest = []
            sheet = .move(app.library.filter { ids.contains($0.id) })
        }
        if let r = app.librarySheetRequest {
            app.librarySheetRequest = nil
            if r == "newnote" { sheet = .newNote }
            else if r == "newmap" { sheet = .newMap }
            else if r == "importcards" { sheet = .importCards }
            else if r == "newcard" { sheet = .newCard }
            else if r == "newtopic" { sheet = .addFolder }
            else if r.hasPrefix("exam:") { sheet = .exam(String(r.dropFirst(5))) }
            else if r == "cardschoice" { sheet = .cardsChoice }
            else if r == "import" { importingSubject = false; importing = true }
            else if r.hasPrefix("cover:"), let e = app.entry(String(r.dropFirst(6))) { sheet = .cover(e) }
            else if r.hasPrefix("share:") { sheet = .shareSubject(String(r.dropFirst(6))) }
        }
    }

    /// أوامر التحديد. ما هو داخل مجلد محدد يتبع مجلده ولا يُحسب وحده.
    private var selectionActions: some View {
        let list = { app.library.filter { sel.docs.contains($0.id) } }
        let parts = { () -> ([String], [DocEntry]) in
            let roots = LibrarySelection.roots(sel.folders, tree: app.folderTree())
            return (roots, LibrarySelection.loose(sel.docs, app.library, roots: roots))
        }
        let canOpen = app.library.contains { e in sel.docs.contains(e.id) || sel.folders.contains { inFolder(e.folder, $0) } }
        return SelectionActions(docs: sel.docs.count, folders: sel.folders.count, canOpen: canOpen, onOpen: openSelection, onShare: {
            let (f, d) = parts()
            if f.isEmpty { sheet = .share(d.map { $0.id }) }
            else if f.count == 1 && d.isEmpty { sheet = .shareSubject(f[0]) }
            else { sheet = .shareMany(f, d) }
        }, onFavorite: {
            let l = list()
            let allFav = l.allSatisfy { $0.favorite }
            l.filter { $0.favorite == allFav }.forEach { app.toggleFavorite($0.id) }
        }, onMove: {
            let (f, d) = parts()
            sheet = f.isEmpty ? .move(d) : .moveMany(f, d)
        }, onDuplicate: {
            list().forEach { app.duplicate($0) }
            sel.end()
        }, onDelete: {
            let (f, d) = parts()
            if f.isEmpty { app.deleteDocs(d); sel.end() } else { sheet = .deleteMany(f, d) }
        })
    }

    /// كل مستند محدد (وما في المجلدات المحددة) في تبويب، ويظهر الأول.
    private func openSelection() {
        let roots = LibrarySelection.roots(sel.folders, tree: app.folderTree())
        let loose = LibrarySelection.loose(sel.docs, app.library, roots: roots)
        // بترتيبها في الصفحة، وما حُدد في مجلد آخر بعدها
        let shown = Dictionary(sel.order.enumerated().map { ($0.element, $0.offset) }, uniquingKeysWith: { a, _ in a })
        let docs = sortDocs(loose).enumerated().sorted {
            (shown[.doc($0.element.id)] ?? shown.count + $0.offset) < (shown[.doc($1.element.id)] ?? shown.count + $1.offset)
        }.map(\.element)
        let plan = OpenPlan(folders: roots, docs: docs, library: app.library, unlocked: app.unlocked, sort: sortDocs)
        // مستند واحد مقفل: يُطلب رمزه كفتحه من بطاقته
        if plan.ids.isEmpty && plan.locked == 1, let e = app.library.first(where: { e in sel.docs.contains(e.id) || roots.contains { inFolder(e.folder, $0) } }) {
            sel.end()
            app.openDocument(e.id)
        } else if plan.ids.isEmpty {
            app.say(.error, L("كلها مقفلة. افتح كل واحد وحده", "They are all locked. Open them one at a time"))
        } else if plan.asks(tabs: app.openAsTabs) {
            sheet = .openMany(plan)
        } else {
            sel.end()
            app.openAll(plan.ids)
            if plan.locked > 0 { app.say(.tip, L("\(plan.locked) مقفل لن يُفتح معها", "\(plan.locked) locked, won’t be opened with them")) }
        }
    }

    /// عدد المجلدات مع «تابع من حيث توقفت»: بجانبها، أو في صف تحتها حين لا تتسع لهما الصفحة.
    private func resumeFolders(pinned: Bool, width: CGFloat) -> Int {
        pinned ? LibrarySizes.resumeFolders(app.coverScale) : LibrarySizes.row(width: width - 56, item: 150 * Fonts.base * app.coverScale)
    }

    /// المجلدات الظاهرة في الصفحة الآن.
    private func shownFolders(_ wide: Bool, pinned: Bool, width: CGFloat) -> [String] {
        guard query.isEmpty else { return [] }
        if app.libraryFolder != nil { return openSections }
        guard wide || app.libraryFilter == .all, !docs.isEmpty || allLoose else { return [] }
        let l = app.pageSorted(app.folders)
        return resumeDoc != nil ? Array(l.prefix(resumeFolders(pinned: pinned, width: width))) : l
    }

    // ---------------------------------------------------------------- الترويسة

    private func header(_ wide: Bool, pinned: Bool, width: CGFloat) -> some View {
        let title = app.libraryFolder.map { leafOf($0) } ?? filterTitle(app.libraryFilter)
        let size: CGFloat = !wide ? 26 : pinned ? 40 : width < 660 ? 30 : 34
        return VStack(alignment: .leading, spacing: wide ? 14 : 8) {
            HStack(spacing: width < 360 ? 4 : 10) {
                if wide {
                    VStack(alignment: .leading, spacing: 4) {
                        HStack(spacing: 22) {
                            // القائمة مغلقة: الزر نفسه يعيدها
                            if !pinned { drawerButton } else if app.sidebarHidden { SidebarButton().transition(.opacity) }
                            UnderlinedTitle(text: title, size: size)
                        }
                        if let f = app.libraryFolder { FolderBreadcrumb(folder: f) }
                    }
                } else {
                    drawerButton
                }
                Spacer(minLength: 8)
                // الإعدادات على يسار البحث في كل صفحات المكتبة
                IconCircleButton(icon: "ph_sliders", label: L("الإعدادات", "Settings")) { app.settingsOpen = true }
                // البحث يفتح صفحة كاملة: المواد والملاحظات بالاسم، و«داخل الملاحظات» للنصوص
                IconCircleButton(icon: "ph_search", label: L("بحث", "Search")) { searchOpen = true }
                IconCircleButton(icon: "ph_check", label: L("تحديد", "Select")) { sel.start() }
                NewMenuButton(onNewNote: { sheet = .newNote }, onImport: { importingSubject = false; importing = true },
                              onScan: { sheet = .scan }, onNewMap: { sheet = .newMap }, onCards: { sheet = .cardsChoice },
                              onPhotoNote: { photoPicking = true }, short: width < 400)
                    .tourAnchor("new")
            }
            // الأضيق: العنوان في سطر وحده تحت الأزرار
            if !wide {
                UnderlinedTitle(text: title, size: size)
                if let f = app.libraryFolder { FolderBreadcrumb(folder: f) }
            }
        }
        .padding(.horizontal, wide ? 28 : 20)
        .padding(.top, wide ? 24 : 16)
        .padding(.bottom, 12)
    }

    /// يفتح القائمة فوق الصفحة.
    private var drawerButton: some View {
        SidebarButton(shown: false) { withAnimation(Motion.slide) { drawerOpen = true } }
            .tourAnchor("menu")
            .onDisappear { AppTour.shared.forget("menu") }
    }

    // ---------------------------------------------------------------- المحتوى

    /// «تابع من حيث توقفت».
    private var resumeDoc: DocEntry? {
        app.libraryFilter == .recent && query.isEmpty ? docs.first(where: { $0.lastOpened > 0 }) : nil
    }

    @ViewBuilder
    private func content(_ wide: Bool, pinned: Bool, width: CGFloat) -> some View {
        // ما يظهر الآن بترتيبه: لـ«تحديد الكل» وللتمرير
        let _ = (sel.order = shownFolders(wide, pinned: pinned, width: width).map { .folder($0) } + docs.map { .doc($0.id) })
        if !app.libraryLoaded {
            ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
        } else if app.library.isEmpty {
            EmptyLibrary(onNewNote: { sheet = .newNote }, onImport: { importing = true }, onScan: { sheet = .scan },
                         onNewMap: { sheet = .newMap }, onCards: { sheet = .cardsChoice }, onPhotoNote: { photoPicking = true })
        } else if docs.isEmpty && (openSections.isEmpty || !query.isEmpty) && !(app.libraryFolder == nil && allLoose) {
            Text(app.libraryFolder != nil && query.isEmpty && app.libraryFilter != .favorites
                 ? L("لا توجد مستندات هنا بعد. انقلها من قائمة أي مستند «نقل إلى موضوع».", "No documents here yet. Move one here with “Move to topic” in any document’s menu.")
                 : app.libraryFilter == .favorites && query.isEmpty
                 ? L("لا توجد مستندات مفضلة بعد. اختر «إضافة إلى المفضلة» من قائمة أي مستند.", "No favorites yet. Choose “Add to favorites” from any document’s menu.")
                 : L("لا يوجد مستند باسم «\(query)»", "No document named “\(query)”"))
                .font(Fonts.sans(15)).foregroundColor(Palette.textSecondary).multilineTextAlignment(.center)
                .padding(24).frame(maxWidth: .infinity, maxHeight: .infinity)
        } else {
            let resume = resumeDoc
            let sizes = LibrarySizes.grid(width: width - 56, minimum: (wide ? 176 : 152) * Fonts.base, scale: app.coverScale)
            ScrollViewReader { proxy in
            ScrollView {
                VStack(spacing: 0) {
                // أعلى الصفحة: إليه تعود عند فتح موضوع أو قسم
                Color.clear.frame(height: 0).id(LibraryPlace.top)
                LazyVGrid(columns: Array(repeating: GridItem(.fixed(sizes.item), spacing: 12, alignment: .topLeading), count: sizes.columns - 1)
                          // الأخير يأخذ ما بقي من العرض، فتبقى البطاقات متجاورة والعناوين بعرض الصفحة
                          + [GridItem(.flexible(minimum: sizes.item), spacing: 12, alignment: .topLeading)], alignment: .leading, spacing: 12) {
                    if resume != nil || ((wide || app.libraryFilter == .all) && app.libraryFolder == nil && !app.folders.isEmpty && query.isEmpty) {
                        Section {
                            EmptyView()
                        } header: {
                            ResumeRow(resume: resume, wide: wide, beside: pinned, folders: resumeFolders(pinned: pinned, width: width), sheet: $sheet)
                        }
                    }
                    // داخل المجلد: مجلداته الفرعية، ثم «مجلد جديد»
                    if let f = app.libraryFolder, query.isEmpty {
                        Section {
                            EmptyView()
                        } header: {
                            SectionFolders(subject: f, sections: openSections, wide: wide, sheet: $sheet)
                        }
                    }
                    Section {
                        ForEach(docs) { e in
                            DocCard(entry: e, selecting: sel.on, selected: sel.docs.contains(e.id),
                                    onToggleSelect: { sel.toggle(.doc(e.id)) },
                                    onOpen: { app.openDocument(e.id) },
                                    onRename: { sheet = .rename(e) },
                                    onMove: { sheet = .move([e]) },
                                    onCover: { sheet = .cover(e) },
                                    onShare: {
                                        if e.locked { app.say(.error, L("افتح قفل المستند أولًا", "Unlock the document first")) }
                                        else { sheet = .share([e.id]) }
                                    },
                                    onDelete: { app.deleteDocs([e]) })
                            .frame(maxWidth: sizes.item)
                            // أماكن البطاقات أثناء التحديد (للتحديد بالسحب)
                            .onGeometryChange(for: CGRect.self) { $0.frame(in: .named("libGrid")) } action: { sel.frames[.doc(e.id)] = $0 }
                            .onDisappear { sel.frames[.doc(e.id)] = nil }
                        }
                    } header: {
                        VStack(alignment: .leading, spacing: 8) {
                            HStack {
                                Text(L("المستندات", "Documents")).font(Fonts.display(22)).foregroundColor(Lib.text)
                                Spacer()
                                if let f = app.libraryFolder, !openSections.isEmpty { SectionDocsToggle(subject: f) }
                                else if app.libraryFolder == nil && app.libraryFilter == .all && query.isEmpty && !app.folders.isEmpty {
                                    DocsToggle(left: L("خارج المواضيع", "Not in a topic"), leftSel: app.allLooseOnly, onLeft: { app.allLooseOnly = true },
                                               right: L("الكل \(app.library.count)", "All \(app.library.count)"), onRight: { app.allLooseOnly = false })
                                }
                                if app.libraryFilter != .recent { SortMenu() }
                            }
                            if docs.isEmpty {
                                Text(app.libraryFolder == nil && allLoose ? L("كل المستندات داخل المواضيع", "All documents are inside topics")
                                     : L("كل المستندات هنا داخل المجلدات", "All documents here are inside folders"))
                                    .font(Fonts.sans(14)).foregroundColor(Lib.muted)
                            }
                        }
                        .padding(.top, 6)
                    }
                }
                .padding(.horizontal, 28)
                .padding(.top, 8)
                .padding(.bottom, 32)
                .coordinateSpace(name: "libGrid")
                // أثناء التحديد: السحب جانبًا من بطاقة يحدد كل ما بينها وبين البطاقة تحت الإصبع
                // (لا يتبدل والإصبع على الشاشة: تبديله يقطع التمرير الذي بدأ بضغطة على مجلد)
                .simultaneousGesture(rangeDrag, including: sel.on && !sel.sweeping ? .all : .subviews)
                .animation(Motion.enter, value: docs.map { $0.id })
                // كم مُرّرت الصفحة (المكان يُحفظ للرجوع من مستند)
                .onGeometryChange(for: CGFloat.self) { $0.frame(in: .named("libScroll")).minY } action: { y in
                    LibraryPlace.note(key: placeKey, gridTop: y, frames: sel.frames)
                }
                }
            }
            .coordinateSpace(name: "libScroll")
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { LibraryPlace.height = $0 }
            .scrollDisabled(sel.sweeping)
            // موضوع أو قسم آخر يبدأ من أعلاه
            .onChange(of: placeKey) { _, _ in proxy.scrollTo(LibraryPlace.top, anchor: .top) }
            // الرجوع من مستند: الصفحة حيث كانت
            .onAppear {
                guard let (id, y) = LibraryPlace.appear(key: placeKey, ids: docs.map { $0.id }, opened: app.tabs.map { $0.id }) else { return }
                DispatchQueue.main.async { proxy.scrollTo(id, anchor: UnitPoint(x: 0, y: y)) }
            }
            .onDisappear { LibraryPlace.leave() }
            }
        }
    }

    /// ما يُعرض الآن: القسم أو المجلد.
    private var placeKey: String { app.libraryFolder.map { "/" + $0 } ?? "\(app.libraryFilter)" }

    // ---------------------------------------------------------------- النوافذ

    static func isCoverPaper(_ s: LibrarySheet?) -> Bool {
        switch s {
        case .newNote?, .cover?: return true
        default: return false
        }
    }

    static func isNameDialog(_ s: LibrarySheet) -> Bool {
        switch s {
        case .rename, .addFolder, .renameFolder, .newCard, .importCards, .newSection, .shareSubject, .cardsChoice, .deleteCards, .exam, .deleteMany, .shareMany, .openMany: return true
        default: return false
        }
    }

    @ViewBuilder
    private func sheetView(_ s: LibrarySheet) -> some View {
        Group {
            switch s {
            case .rename(let e):
                NameSheet(title: L("إعادة تسمية المستند", "Rename document"), initial: e.name) { app.rename(e.id, $0) }
            case .move(let list):
                MoveToFolderSheet(entries: list) { sel.end() }
            case .cover(let e):
                CoverPaperSheet(entry: e)
            case .share(let ids):
                ShareExportSheet(docIds: ids)
            case .newNote:
                CoverPaperSheet(onCreate: { choice, name, cover in app.createNote(name, choice, cover: cover) })
            case .newMap:
                NewMapSheet(initialFolder: app.libraryFolder ?? "")
            case .newCard:
                NewCardSheet(initial: .folder(app.libraryFolder ?? ""))
            case .importCards:
                CardImportSheet(initialFolder: app.libraryFolder ?? "")
            case .addFolder:
                NewTopicSheet()
            case .renameFolder(let f):
                if f.contains("/") {
                    NameSheet(title: L("إعادة تسمية المجلد", "Rename folder"), initial: leafOf(f)) { app.renameFolder(f, $0) }
                } else {
                    NameSheet(title: L("إعادة تسمية الموضوع", "Rename topic"), initial: f) { app.renameFolder(f, $0) }
                }
            case .newSection(let f):
                NameSheet(title: L("مجلد جديد في \(leafOf(f))", "New folder in \(leafOf(f))"), initial: "") { app.addSection(f, $0) }
            case .moveFolder(let f):
                MoveFolderSheet(path: f)
            case .shareSubject(let f):
                SubjectShareSheet(subject: f)
            case .cardsChoice:
                CardsChoiceSheet(onWrite: { sheet = nil; DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { sheet = .newCard } },
                                 onImport: { sheet = nil; DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { sheet = .importCards } })
            case .orderFolders(let f):
                OrderFoldersSheet(parent: f)
            case .deleteCards(let f):
                DeleteCardsSheet(current: .folder(f))
            case .exported(let u):
                ShareSheet(items: [u])
            case .moveMany(let f, let d):
                MoveSelectionSheet(folders: f, docs: d) { sel.end() }
            case .deleteMany(let f, let d):
                DeleteSelectionSheet(folders: f, docs: d) { sel.end() }
            case .shareMany(let f, let d):
                ShareTopicsSheet(folders: f, docs: d) { sel.end() }
            case .openMany(let p):
                // بعد أن تختفي النافذة: المستند يحل محل المكتبة
                OpenManySheet(plan: p) {
                    sel.end()
                    DispatchQueue.main.asyncAfter(deadline: .now() + 0.25) { app.openAll(p.ids) }
                }
            case .exam(let f):
                ExamDateSheet(folder: f)
            case .textSearch:
                LibrarySearchSheet()
            case .scan:
                ScannerView { imgs in app.importScan(imgs) }.ignoresSafeArea()
            }
        }
        .environmentObject(app)
        .environment(\.layoutDirection, .leftToRight)
    }
}

func filterTitle(_ f: LibraryFilter) -> String {
    switch f {
    case .recent: return L("الأحدث", "Recent")
    case .all: return L("كل المستندات", "All documents")
    case .favorites: return L("المفضلة", "Favorites")
    }
}

func sortLabel(_ m: SortMode) -> String {
    switch m {
    case .lastOpened: return L("آخر فتح", "Last opened")
    case .name: return L("الاسم", "Name")
    case .dateAdded: return L("تاريخ الإضافة", "Date added")
    }
}

// ---------------------------------------------------------------- الكعب (الشريط الجانبي)

private struct CloseDrawerKey: EnvironmentKey { static let defaultValue: (() -> Void)? = nil }

private extension EnvironmentValues {
    /// يغلق القائمة الجانبية حين تكون فوق الصفحة (nil وهي ثابتة بجانبها).
    var closeLibraryDrawer: (() -> Void)? {
        get { self[CloseDrawerKey.self] }
        set { self[CloseDrawerKey.self] = newValue }
    }
}

/// مكان الصفحة المعروضة، كي يرجع القارئ من المستند إلى حيث كان.
enum LibraryPlace {
    static let top = "lib-top"
    static var height: CGFloat = 0
    private static var key = ""
    /// صفحات ظاهرة الآن: ما يُقاس قبل ظهور الصفحة (وهي في أولها) لا يمحو المكان المحفوظ.
    private static var live = 0
    /// المستندات الظاهرة كاملة: أعلى كل واحد نسبةً إلى ما بقي من ارتفاع الصفحة.
    private static var seen: [(id: String, y: CGFloat)] = []

    static func note(key k: String, gridTop: CGFloat, frames: [LibrarySelection.Item: CGRect]) {
        guard live > 0 else { return }
        key = k
        seen = []
        // الصفحة في أولها: لا مكان يُحفظ
        guard gridTop < -4 else { return }
        for (i, f) in frames {
            guard case .doc(let id) = i else { continue }
            let y = f.minY + gridTop, room = height - f.height
            if y >= 0, room > 0, y <= room { seen.append((id: id, y: y / room)) }
        }
        seen.sort { $0.y < $1.y }
    }

    /// أول مستند كان ظاهرًا وما زال هنا. المفتوح يتقدم إلى أول «الأحدث»، فلا يُقاس عليه إلا إن لم يوجد غيره.
    static func appear(key k: String, ids: [String], opened: [String]) -> (String, CGFloat)? {
        live += 1
        guard k == key else { return nil }
        let here = Set(ids), open = Set(opened)
        let left = seen.filter { here.contains($0.id) }
        return (left.first { !open.contains($0.id) } ?? left.first).map { ($0.id, $0.y) }
    }

    static func leave() { live = max(0, live - 1) }

    /// فُتح موضوع أو قسم آخر.
    static func clear() { seen = [] }
}

private struct Spine: View {
    @Environment(\.closeLibraryDrawer) private var closeDrawer
    @EnvironmentObject var app: AppController
    @ObservedObject var pm = Premium.shared
    @EnvironmentObject var drag: SubjectDrag
    @Binding var sheet: LibrarySheet?
    static var width: CGFloat { 248 * Fonts.base }
    /// أسفل قائمة المواد وارتفاع المساحة الظاهرة منها (للتلاشي حين يبقى تحتها المزيد).
    @State private var subjectsBottom: CGFloat = 0
    @State private var subjectsHeight: CGFloat = 0

    var body: some View {
        let favCount = app.library.filter { $0.favorite }.count
        let noFolder = app.libraryFolder == nil
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 10) {
                Art(name: "ic_logo", size: 42)
                VStack(alignment: .leading, spacing: 0) {
                    Text(L("Special notebook", "Special notebook")).font(Fonts.display(26)).foregroundColor(Lib.text)
                    Text(L("مكتبة الدراسة", "Study library")).font(Fonts.sans(12)).foregroundColor(Lib.muted)
                }
            }
            .padding(.leading, 4)
            .frame(maxWidth: .infinity, alignment: .leading)
            // ثلاثة خطوط: تغلق القائمة فتأخذ المكتبة عرض الشاشة
            .overlay(alignment: .topTrailing) { SidebarButton(shown: true, action: closeDrawer).offset(x: 8, y: -6) }
            SideRule(margin: 8).padding(.top, 14).padding(.bottom, 10)
            Group {
            SpineItem(label: L("الأحدث", "Recent"), icon: "ph_recent", count: nil, selected: noFolder && app.libraryFilter == .recent, iconSize: 27) {
                app.libraryFolder = nil; app.libraryFilter = .recent
                closeDrawer?()
            }
            SpineItem(label: L("كل المستندات", "All documents"), icon: "ph_books_fill", count: app.library.count,
                      selected: noFolder && app.libraryFilter == .all, iconSize: 27) {
                app.libraryFolder = nil; app.libraryFilter = .all
                closeDrawer?()
            }
            SpineItem(label: L("المفضلة", "Favorites"), icon: "ph_star_fill", count: favCount,
                      selected: noFolder && app.libraryFilter == .favorites, iconSize: 27) {
                app.libraryFolder = nil; app.libraryFilter = .favorites
                closeDrawer?()
            }
            }
            SideRule(margin: 8).padding(.top, 10)

            // قائمة المواد تتمرر وحدها؛ حين يبقى تحتها مواد يتلاشى أسفلها تدريجيًا ليعرف المستخدم أن هناك المزيد
            ScrollViewReader { proxy in
                ScrollView(showsIndicators: false) {
                    FolderSection(sheet: $sheet)
                        .tourAnchor("topics")
                        .onDisappear { AppTour.shared.forget("topics") }
                        .padding(.bottom, 12)
                        .onGeometryChange(for: CGFloat.self) { $0.frame(in: .named(SubjectDrag.space)).maxY } action: { subjectsBottom = $0 }
                }
                .scrollDisabled(drag.held != nil)
                .onAppear { drag.scrollTo = { s in withAnimation(Motion.enter) { proxy.scrollTo(s) } } }
            }
            .coordinateSpace(.named(SubjectDrag.space))
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { subjectsHeight = $0; drag.span = $0 }
            .overlay {
                DraggedSubject { s in
                    SpineItem(label: leafOf(s), icon: "ph_folder", count: app.countIn(s), selected: true,
                              tint: folderTint(app, s), folderIcon: parentOf(s).isEmpty, folder: app.folderColor(s)) {}
                        .frame(width: Spine.width - 52)
                }
            }
            .overlay(alignment: .bottom) {
                if subjectsBottom > subjectsHeight + 4 {
                    LinearGradient(stops: [.init(color: Lib.side.opacity(0), location: 0),
                                           .init(color: Lib.side.opacity(0.6), location: 0.55),
                                           .init(color: Lib.side.opacity(0.95), location: 1)],
                                   startPoint: .top, endPoint: .bottom)
                        .frame(height: min(80, subjectsHeight * 0.6))
                        .allowsHitTesting(false)
                        .transition(.opacity)
                }
            }
            .animation(.easeOut(duration: 0.2), value: subjectsBottom > subjectsHeight + 4)

            if !pm.active {
                PremiumTeaser(title: L("Special notebook Premium", "Special notebook Premium"), desc: L("\(Premium.trialDays) أيام مجانًا", "\(Premium.trialDays) days free"))
                Spacer().frame(height: 10)
            }
            // إحصاءات الدراسة في أسفل الشريط الجانبي (المظهر انتقل إلى الإعدادات)
            StudyCard()
        }
        .padding(.horizontal, 16).padding(.vertical, 22)
        .frame(width: Spine.width)
        .frame(maxHeight: .infinity)
    }
}

/// خط فاصل أفقي في المكتبة.
private struct SideRule: View {
    @Environment(\.colorScheme) private var themeTick // يعيد الرسم عند تغيير الثيم
    var margin: CGFloat
    var body: some View { Rectangle().fill(Lib.rule).frame(height: 1).padding(.horizontal, margin) }
}

/// شكل المكتبة: القائمة الجانبية والصفحة تحت الشريط الأزرق بانحناء واحد في كل الزوايا.
/// ما يلامس حافة الشاشة يظهر منه نصف القوس فقط، كأن بقيته خارجها. اتجاه التطبيق ثابت (القائمة يسارًا) في كل اللغات.
struct LibraryFrame: View {
    @Environment(\.colorScheme) private var themeTick // يعيد الرسم عند تغيير الثيم
    static let radius: CGFloat = 22
    /// ما ينزله الشريط الأزرق فوق الصفحة.
    static let drop: CGFloat = 5
    /// طول نصف القوس (45°) على الحافة المستقيمة، وعمقه.
    static let half: CGFloat = 22 * 0.70710678
    static let depth: CGFloat = 22 - half

    let side: CGFloat
    /// شريط التبويبات الأزرق ظاهر فوق المكتبة.
    let bar: Bool
    /// القائمة مفتوحة؛ وهي مغلقة تأخذ الصفحة العرض كله وزاويتاها منحنيتان.
    var open = true

    private struct Side: Shape {
        let bar: Bool
        func path(in r: CGRect) -> Path {
            let R = LibraryFrame.radius, h = LibraryFrame.half
            var p = Path()
            if bar {
                p.move(to: CGPoint(x: r.minX, y: r.minY + LibraryFrame.depth))
                p.addArc(center: CGPoint(x: r.minX + h, y: r.minY + R), radius: R, startAngle: .degrees(225), endAngle: .degrees(270), clockwise: false)
            } else {
                p.move(to: CGPoint(x: r.minX, y: r.minY))
            }
            p.addArc(center: CGPoint(x: r.maxX - R, y: r.minY + R), radius: R, startAngle: .degrees(-90), endAngle: .degrees(0), clockwise: false)
            p.addArc(center: CGPoint(x: r.maxX - R, y: r.maxY - h), radius: R, startAngle: .degrees(0), endAngle: .degrees(45), clockwise: false)
            p.addLine(to: CGPoint(x: r.minX, y: r.maxY))
            p.closeSubpath()
            return p
        }
    }

    private struct Page: Shape {
        /// انحناء الزاوية اليسرى: 0 وهي تحت القائمة، و1 حين تُغلق القائمة.
        var left: CGFloat
        var animatableData: CGFloat {
            get { left }
            set { left = newValue }
        }
        func path(in r: CGRect) -> Path {
            let R = LibraryFrame.radius
            var p = Path()
            let l = R * left
            if l > 0.5 {
                p.move(to: CGPoint(x: r.minX, y: r.minY + LibraryFrame.depth * left))
                p.addArc(center: CGPoint(x: r.minX + LibraryFrame.half * left, y: r.minY + l), radius: l, startAngle: .degrees(225), endAngle: .degrees(270), clockwise: false)
            } else {
                p.move(to: CGPoint(x: r.minX, y: r.minY))
            }
            p.addArc(center: CGPoint(x: r.maxX - LibraryFrame.half, y: r.minY + R), radius: R, startAngle: .degrees(270), endAngle: .degrees(315), clockwise: false)
            p.addLine(to: CGPoint(x: r.maxX, y: r.maxY))
            p.addLine(to: CGPoint(x: r.minX, y: r.maxY))
            p.closeSubpath()
            return p
        }
    }

    /// الزاوية (من أعلى القوس بالدرجات) التي يلتقي عندها الخط بحد الشريط الأزرق.
    private static let meet: Double = acos(Double((radius - drop) / (radius - 0.5))) * 180 / .pi

    /// الخط بين القائمة والصفحة: من حد الشريط الأزرق إلى أسفل الشاشة، أو بقية القوس فوقه.
    private struct Line: Shape {
        let top: Bool
        func path(in r: CGRect) -> Path {
            let R = LibraryFrame.radius, k = R - 0.5
            var p = Path()
            let c = CGPoint(x: r.maxX - R, y: r.minY + R)
            if top {
                p.addArc(center: c, radius: k, startAngle: .degrees(-90), endAngle: .degrees(LibraryFrame.meet - 90), clockwise: false)
            } else {
                p.addArc(center: c, radius: k, startAngle: .degrees(LibraryFrame.meet - 90), endAngle: .degrees(0), clockwise: false)
                p.addArc(center: CGPoint(x: r.maxX - R, y: r.maxY - LibraryFrame.half), radius: k, startAngle: .degrees(0), endAngle: .degrees(46), clockwise: false)
            }
            return p
        }
    }

    var body: some View {
        let R = LibraryFrame.radius
        let meetX = R - (R - 0.5) * CGFloat(sin(LibraryFrame.meet * .pi / 180))
        ZStack(alignment: .topLeading) {
            if bar { Palette.tabRail }
            if bar {
                Page(left: open ? 0 : 1).fill(Lib.bg).padding(.top, LibraryFrame.drop).padding(.leading, open ? side - R : 0)
            } else {
                Lib.bg
            }
            ZStack {
                Side(bar: bar).fill(Lib.side)
                if bar {
                    // خط واحد فوق القائمة إلى زاويتها ونزولًا. نصفه الخارجي مقصوص فيبقى داخل الحافة
                    let edge = LibraryOutline()
                    edge.stroke(Lib.rule, lineWidth: 2).clipShape(edge)
                } else {
                    Line(top: false).stroke(Lib.rule, lineWidth: 1)
                    Line(top: true).stroke(LinearGradient(colors: [Lib.rule.opacity(0), Lib.rule], startPoint: UnitPoint(x: 1 - R / side, y: 0),
                                                          endPoint: UnitPoint(x: 1 - meetX / side, y: 0)), lineWidth: 1)
                }
            }
            .frame(width: side)
            .offset(x: open ? 0 : -side - 2)
        }
        .allowsHitTesting(false)
    }
}

/// حد القائمة الجانبية شكلًا واحدًا متصلًا. ما يلامس حافة الشاشة يكمل خارجها، فلا يظهر خط على الحافة نفسها.
struct LibraryOutline: Shape {
    func path(in r: CGRect) -> Path {
        let R = LibraryFrame.radius, h = LibraryFrame.half, out: CGFloat = 20
        var side = Path()
        side.move(to: CGPoint(x: r.minX - out, y: r.minY + LibraryFrame.depth + out))
        side.addArc(center: CGPoint(x: r.minX + h, y: r.minY + R), radius: R, startAngle: .degrees(225), endAngle: .degrees(270), clockwise: false)
        side.addArc(center: CGPoint(x: r.maxX - R, y: r.minY + R), radius: R, startAngle: .degrees(-90), endAngle: .degrees(0), clockwise: false)
        side.addArc(center: CGPoint(x: r.maxX - R, y: r.maxY - h), radius: R, startAngle: .degrees(0), endAngle: .degrees(45), clockwise: false)
        side.addLine(to: CGPoint(x: r.maxX - R + h - out, y: r.maxY + out))
        side.addLine(to: CGPoint(x: r.minX - out, y: r.maxY + out))
        side.closeSubpath()
        return side
    }
}

/// الزر الأخضر تحت العنوان: «كل البطاقات» أو «بطاقات الموضوع».
struct CardsButton: View {
    let label: String
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 6) {
                PhIcon("ph_cards", .white, 17)
                Text(label).font(Fonts.sans(14, .bold)).foregroundColor(.white)
            }
            .padding(.horizontal, 16).padding(.vertical, 9)
            .background(Capsule().fill(CardTeal))
        }
        .buttonStyle(PressScale())
    }
}

/// ثلاثة خطوط متساوية: تغلق القائمة الجانبية أو تعيدها.
struct SidebarButton: View {
    @EnvironmentObject var app: AppController
    @Environment(\.colorScheme) private var themeTick // يعيد الرسم عند تغيير الثيم
    /// القائمة ظاهرة الآن (nil: القائمة الثابتة).
    var shown: Bool? = nil
    /// بدل إغلاق القائمة الثابتة وفتحها.
    var action: (() -> Void)? = nil
    var body: some View {
        Button { if let action { action() } else { withAnimation(Motion.slide) { app.sidebarHidden.toggle() } } } label: {
            PhIcon("ph_menu", Lib.text, 28, shown ?? !app.sidebarHidden ? L("إخفاء القائمة", "Hide sidebar") : L("إظهار القائمة", "Show sidebar"))
                .frame(width: 44, height: 44).contentShape(Rectangle())
        }
        .buttonStyle(PressScale(scale: 0.92))
        .accessibilityIdentifier("sidebar-toggle")
    }
}

/// لون أيقونة المجلد الخطية (المجلدات الداخلية): لونه إن اختير له لون، وإلا لون النص.
func folderTint(_ app: AppController, _ path: String) -> Color { app.folderColors[path]?.face ?? Lib.text }

/// أحجام المجلدات والأغلفة في صفحة المكتبة (الإعدادات ← المظهر).
enum LibrarySizes {
    /// عدد الأعمدة وعرض البطاقة. عند 100% تملأ البطاقات العرض؛ ودونها أو فوقها يتغير عرضها بالنسبة نفسها.
    static func grid(width: CGFloat, minimum: CGFloat, scale: CGFloat, gap: CGFloat = 12) -> (columns: Int, item: CGFloat) {
        let w = max(1, width)
        let n = max(1, floor((w + gap) / (minimum + gap)))
        let item = min(w, (w - gap * (n - 1)) / n * scale)
        return (max(1, Int((w + gap + 0.5) / (item + gap))), item)
    }

    /// عدد المجلدات بجانب «تابع من حيث توقفت».
    static func resumeFolders(_ scale: CGFloat) -> Int { scale < 0.9 ? 4 : (scale > 1.1 ? 2 : 3) }

    /// عدد ما يتسع له صف واحد بعرض item.
    static func row(width: CGFloat, item: CGFloat, gap: CGFloat = 12) -> Int { max(1, Int((width + gap + 0.5) / (max(1, item) + gap))) }
}

/// ما بقي على الامتحان: حمراء إن بقي أسبوع أو أقل، ورمادية قبل ذلك وبعد انتهائه. تتحدث كل دقيقة.
struct ExamBadge: View {
    @EnvironmentObject var app: AppController
    let subject: String

    var body: some View {
        TimelineView(.everyMinute) { t in
            if let left = app.examLeft(subject, now: max(t.date, Date())) {
                Text(ExamClock.badge(left, I18n.english))
                    .font(Fonts.sans(12, .bold)).foregroundColor(left.soon ? Lib.examSoonText : Lib.examFarText).lineLimit(1).fixedSize()
                    .padding(.horizontal, 6).padding(.vertical, 4)
                    .background(RoundedRectangle(cornerRadius: 8, style: .continuous).fill(left.soon ? Lib.examSoon : Lib.examFar))
                    .accessibilityLabel(examLabel(left))
            }
        }
    }
}

struct SpineItem: View {
    @Environment(\.colorScheme) private var themeTick // يعيد الرسم عند تغيير الثيم
    let label: String
    let icon: String
    let count: Int?
    let selected: Bool
    /// موضوع له امتحان: شارة ما بقي عليه قبل العدد.
    var exam: String? = nil
    var tint: Color = Lib.text
    var iconSize: CGFloat = 20
    var folderIcon = false
    var folder = FolderColor.blue
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 12) {
                if folderIcon { SmallFolderIcon(color: folder) } else { PhIcon(icon, tint, iconSize) }
                Text(label).font(Fonts.sans(15, selected ? .bold : .regular)).foregroundColor(Lib.text).lineLimit(1)
                    .minimumScaleFactor(exam == nil ? 1 : 0.85)
                    .frame(maxWidth: .infinity, alignment: .leading)
                HStack(spacing: 7) {
                    if let e = exam { ExamBadge(subject: e) }
                    if let c = count { Text("\(c)").font(Fonts.sans(13)).foregroundColor(Lib.muted) }
                }
                .fixedSize()
                .padding(.leading, -6)
            }
            .padding(.horizontal, 12).padding(.vertical, 6)
            .frame(minHeight: 46)
            .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(selected ? Lib.sideSelected : Color.clear))
            .contentShape(Rectangle())
            .animation(Motion.enter, value: selected)
        }
        .buttonStyle(PressScale(scale: 0.97))
        .padding(.vertical, 2)
    }
}

/// قائمة المواد في الشريط الجانبي.
private struct FolderSection: View {
    @Environment(\.closeLibraryDrawer) private var closeDrawer
    @EnvironmentObject var app: AppController
    @EnvironmentObject var drag: SubjectDrag
    @Binding var sheet: LibrarySheet?

    /// المجلدات الظاهرة في الشجرة: كل مادة، وما بداخل المفتوح منها.
    private var visibleTree: [String] {
        // أثناء السحب يُطوى ما بداخل المسحوب وإخوته
        let up = drag.moving ? drag.held.map { parentOf($0) } : nil
        return app.folderTree().filter { p in
            if let up, parentOf(p) != up, up.isEmpty || p.hasPrefix(up + "/") { return false }
            var q = parentOf(p)
            while !q.isEmpty {
                if !app.expandedSubjects.contains(q) { return false }
                q = parentOf(q)
            }
            return true
        }
    }

    /// المجلد الذي قائمته مفتوحة الآن (ضغطة طويلة).
    @State private var menuPath: String? = nil

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Spacer().frame(height: 16)
            HStack {
                Text(L("المواضيع", "Topics")).font(Fonts.sans(15, .bold)).foregroundColor(Lib.text).padding(.leading, 8)
                Spacer()
                Button { sheet = .addFolder } label: {
                    Text(L("+ إضافة", "+ Add")).font(Fonts.sans(13, .bold)).foregroundColor(Lib.accentDeep)
                        .padding(.horizontal, 8).padding(.vertical, 4)
                }
            }
            if app.folders.isEmpty {
                Text(L("رتّب مستنداتك حسب الموضوع: أضف موضوعًا، ثم «نقل إلى موضوع» من قائمة أي مستند.", "Organize documents by topic: add a topic, then “Move to topic” from any document’s menu."))
                    .font(Fonts.sans(12)).foregroundColor(Lib.muted).lineSpacing(4).padding(.top, 4).padding(.leading, 4)
            }
            // شجرة المجلدات بأي عمق: يظهر المجلد إن كانت كل المجلدات فوقه مفتوحة
            ForEach(visibleTree, id: \.self) { path in
                let depth = depthOf(path)
                let hasKids = !app.childrenOf(path).isEmpty
                let open = app.expandedSubjects.contains(path)
                HStack(spacing: 0) {
                    // سهم فتح/طي المجلدات الداخلية (مكانه محجوز ليبقى الكل متحاذيًا)
                    Button { withAnimation(Motion.enter) { app.toggleSubjectExpanded(path) } } label: {
                        Image(systemName: "chevron.down").font(.system(size: 12, weight: .semibold)).foregroundColor(Lib.muted)
                            .rotationEffect(.degrees(open ? 0 : (I18n.english ? -90 : 90)))
                            .frame(width: 20, height: 46)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .opacity(hasKids ? 1 : 0)
                    .disabled(!hasKids)
                    .accessibilityLabel(L("المجلدات", "Folders"))
                    SpineItem(label: leafOf(path), icon: "ph_folder", count: app.countIn(path),
                              selected: app.libraryFolder == path, exam: depth == 0 && app.examLeft(path) != nil ? path : nil,
                              tint: folderTint(app, path), folderIcon: depth == 0, folder: app.folderColor(path)) {
                        guard !drag.swallowTap else { return }
                        app.libraryFolder = path
                        app.libraryFilter = .all
                        closeDrawer?()
                    }
                    .modifier(SubjectReorder(subject: path, onHold: { menuPath = path }, onDrag: { menuPath = nil }))
                    .popover(isPresented: Binding(get: { menuPath == path }, set: { if !$0 { menuPath = nil } }), arrowEdge: .leading) {
                        FolderMenu(path: path, sheet: $sheet, close: { menuPath = nil }).environmentObject(app).presentationCompactAdaptation(.popover)
                    }
                }
                .padding(.leading, CGFloat(min(depth, 6)) * 20)
                .transition(.opacity)
            }
        }
        .onAppear { openDemoMenu() }
        .onChange(of: app.demoMenuTick) { _, _ in openDemoMenu() }
    }

    /// للقطات: يفتح قائمة مادة (أو قسم داخل المادة المفتوحة).
    private func openDemoMenu() {
        guard let d = LibraryScreen.demoFolderMenu else { return }
        LibraryScreen.demoFolderMenu = nil
        DispatchQueue.main.asyncAfter(deadline: .now() + 1) {
            menuPath = d == "*" ? app.folders.first : app.sections.first { $0.hasPrefix((app.libraryFolder ?? "") + "/") }
        }
    }
}

struct IdString: Identifiable { let id: String }

private struct ThemeSwitch: View {
    @EnvironmentObject var app: AppController
    var body: some View {
        HStack(spacing: 4) {
            ForEach([(AppTheme.navy, L("داكن", "Dark")), (AppTheme.light, L("فاتح", "Light"))], id: \.0) { item in
                let t = item.0
                let label = item.1
                let sel = app.theme == t
                Button { app.setTheme(t) } label: {
                    HStack(spacing: 8) {
                        Circle().fill(t == .navy ? Color(hex: 0xFF111111) : Lib.accent).frame(width: 12, height: 12)
                            .overlay(Circle().stroke(Lib.line, lineWidth: 1))
                        Text(label).font(Fonts.sans(14, sel ? .bold : .regular)).foregroundColor(Lib.text)
                    }
                    .frame(maxWidth: .infinity).padding(.vertical, 9)
                    .background(RoundedRectangle(cornerRadius: 11).fill(sel ? Lib.card : Color.clear))
                }
            }
        }
        .padding(4)
        .background(RoundedRectangle(cornerRadius: 14).fill(Lib.line.opacity(0.6)))
    }
}

// ---------------------------------------------------------------- الترويسة والتصفية

private struct SortMenu: View {
    @EnvironmentObject var app: AppController
    var body: some View {
        Menu {
            ForEach(SortMode.allCases, id: \.self) { m in
                Button { app.librarySort = m } label: {
                    if m == app.librarySort { Label(sortLabel(m), systemImage: "checkmark") } else { Text(sortLabel(m)) }
                }
            }
        } label: {
            HStack(spacing: 4) {
                Text(L("الترتيب: ", "Sort: ") + sortLabel(app.librarySort)).font(Fonts.sans(13)).foregroundColor(Lib.text)
                PhIcon("ph_caret_down", Palette.textSecondary, 16)
            }
            .padding(.horizontal, 14).frame(height: 40)
            .roundedBorder(Lib.line, radius: 12)
        }
    }
}

/// زر «جديد» الأصفر.
struct NewMenuButton: View {
    @Environment(\.colorScheme) private var themeTick // يعيد الرسم عند تغيير الثيم
    let onNewNote: () -> Void
    let onImport: () -> Void
    var onScan: () -> Void = {}
    var onNewMap: () -> Void = {}
    var onCards: () -> Void = {}
    var onPhotoNote: () -> Void = {}
    /// بلا كلمة «جديد» (أضيق عرض).
    var short = false

    var body: some View {
        Menu {
            Button(action: onNewNote) { Label { Text(L("ملاحظة جديدة", "New note")) } icon: { Image("ph_note") } }
            Button(action: onPhotoNote) { Label { Text(L("ملاحظة من الصور", "Note from photos")) } icon: { Image("ph_image") } }
            Button(action: onScan) { Label { Text(L("مسح بالكاميرا", "Scan with camera")) } icon: { Image("ph_scan") } }
            Button(action: onImport) {
                Label { Text(L("استيراد", "Import")); Text(L("PDF، عروض، صور أو ملف موضوع", "PDF, slides, images or a topic file")) } icon: { Image("ph_export") }
            }
            Button(action: onNewMap) { Label { Text(L("خريطة ذهنية جديدة", "New mind map")) } icon: { Image("ph_mindmap") } }
            Button(action: onCards) {
                Label { Text(L("البطاقات", "Cards")); Text(L("اكتب بطاقة أو استوردها من ملف", "Write a card or import them from a file")) } icon: { Image("ph_cards") }
            }
        } label: {
            HStack(spacing: 6) {
                PhIcon("ph_plus", .white, 18, short ? L("جديد", "New") : nil)
                if !short { Text(L("جديد", "New")).font(Fonts.sans(15, .bold)).foregroundColor(.white) }
                PhIcon("ph_caret_down", .white, 14)
            }
            .padding(.horizontal, short ? 12 : 18).frame(height: 46)
            .background(Capsule().fill(Lib.accent))
        }
    }
}

// ---------------------------------------------------------------- متابعة القراءة

private struct ResumeRow: View {
    @EnvironmentObject var app: AppController
    let resume: DocEntry?
    let wide: Bool
    /// المجلدات بجانب «تابع من حيث توقفت»، أو تحتها.
    let beside: Bool
    /// عدد المجلدات معها.
    let folders: Int
    @Binding var sheet: LibrarySheet?
    var body: some View {
        if resume == nil {
            // بدون «تابع من حيث توقفت» (كل المستندات): كل المواد بحجم صغير، وتلتف على أسطر
            FlowRow(spacing: 12, lineSpacing: 10) {
                ForEach(app.pageSorted(app.folders), id: \.self) { f in
                    PageFolder(path: f, sheet: $sheet).frame(width: (wide ? 150 : 120) * Fonts.base * app.coverScale)
                }
            }
            .padding(.bottom, 4)
        } else if beside || !wide {
            withResume
        } else if let r = resume {
            VStack(alignment: .leading, spacing: 14) {
                ResumeCard(entry: r, wide: true) { app.openDocument(r.id) }
                if !app.folders.isEmpty {
                    Text(L("المواضيع", "Topics")).font(Fonts.display(20)).foregroundColor(Lib.text)
                    HStack(alignment: .top, spacing: 12) {
                        ForEach(Array(app.pageSorted(app.folders).prefix(folders)), id: \.self) { f in
                            PageFolder(path: f, sheet: $sheet).frame(width: 150 * Fonts.base * app.coverScale)
                        }
                    }
                }
            }
            .padding(.bottom, 4)
        }
    }

    private var withResume: some View {
        WeightedRow(spacing: 18, weights: resume != nil && wide && !app.folders.isEmpty ? [1.25, 1] : [1]) {
            if let r = resume {
                ResumeCard(entry: r, wide: wide) { app.openDocument(r.id) }
            }
            if wide && !app.folders.isEmpty {
                let n = folders
                WeightedRow(spacing: 8, weights: Array(repeating: 1, count: n)) {
                    ForEach(Array(app.pageSorted(app.folders).prefix(n)), id: \.self) { f in
                        PageFolder(path: f, sheet: $sheet).frame(maxWidth: 162 * app.coverScale)
                    }
                    ForEach(0..<max(0, n - app.folders.count), id: \.self) { _ in Color.clear.frame(height: 1) }
                }
            }
        }
        .padding(.bottom, 4)
    }
}

/// صف يلتف على أسطر (FlowRow في أندرويد): كل عنصر بمقاسه، وما لا يتسع ينتقل إلى السطر التالي.
struct FlowRow: Layout {
    var spacing: CGFloat = 12
    var lineSpacing: CGFloat = 10

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let sizes = subviews.map { $0.sizeThatFits(.unspecified) }
        let maxW = proposal.width ?? sizes.reduce(0) { $0 + $1.width + spacing }
        return FlowMath.arrange(sizes, maxWidth: maxW, spacing: spacing, lineSpacing: lineSpacing).size
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let sizes = subviews.map { $0.sizeThatFits(.unspecified) }
        let r = FlowMath.arrange(sizes, maxWidth: bounds.width, spacing: spacing, lineSpacing: lineSpacing)
        for (i, v) in subviews.enumerated() {
            let f = r.frames[i]
            v.place(at: CGPoint(x: bounds.minX + f.minX, y: bounds.minY + f.minY), proposal: ProposedViewSize(f.size))
        }
    }
}

/// صف بأوزان مثل Modifier.weight في أندرويد: يقسم العرض بين العناصر حسب أوزانها، ويتوسطها عموديًا.
struct WeightedRow: Layout {
    var spacing: CGFloat = 0
    var weights: [CGFloat]

    private func widths(_ total: CGFloat, _ n: Int) -> [CGFloat] {
        let ws = (0..<n).map { $0 < weights.count ? weights[$0] : 1 }
        let sum = max(0.0001, ws.reduce(0, +))
        let free = max(0, total - spacing * CGFloat(max(0, n - 1)))
        return ws.map { free * $0 / sum }
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let total = proposal.width ?? 800
        let ws = widths(total, subviews.count)
        var h: CGFloat = 0
        for (i, v) in subviews.enumerated() {
            h = max(h, v.sizeThatFits(ProposedViewSize(width: ws[i], height: proposal.height)).height)
        }
        return CGSize(width: total, height: h)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let ws = widths(bounds.width, subviews.count)
        var x = bounds.minX
        for (i, v) in subviews.enumerated() {
            let sz = v.sizeThatFits(ProposedViewSize(width: ws[i], height: bounds.height))
            v.place(at: CGPoint(x: x, y: bounds.midY - sz.height / 2), proposal: ProposedViewSize(width: ws[i], height: sz.height))
            x += ws[i] + spacing
        }
    }
}

private struct ResumeCard: View {
    @Environment(\.colorScheme) private var themeTick // يعيد الرسم عند تغيير الثيم
    let entry: DocEntry
    let wide: Bool
    let onOpen: () -> Void
    var body: some View {
        let total = max(1, entry.pageCount)
        let page = max(1, min(total, entry.lastPage + 1))
        let readMin = entry.readMs / 60_000
        Button(action: onOpen) {
            HStack(spacing: 22) {
                Art(name: "ic_resume_notebook", size: wide ? 124 : 84)
                VStack(alignment: .leading, spacing: 0) {
                    ScriptLabel(text: L("تابع من حيث توقفت", "continue where you left off"), color: Lib.accentDeep, size: 15)
                    Text(entry.name).font(Fonts.display(wide ? 30 : 22)).foregroundColor(Lib.text).lineLimit(1)
                    Spacer().frame(height: 10)
                    GeometryReader { g in
                        let frac = CGFloat(page) / CGFloat(total)
                        ZStack(alignment: .leading) {
                            Capsule().fill(Lib.accent.opacity(0.35)).frame(height: 6)
                            Capsule().fill(Lib.strong).frame(width: g.size.width * frac, height: 6)
                            Circle().fill(Lib.strong).frame(width: 14, height: 14)
                                .overlay(Circle().stroke(Lib.resume, lineWidth: 2))
                                .offset(x: max(0, g.size.width * frac - 14))
                        }
                    }
                    .frame(height: 14)
                    Spacer().frame(height: 10)
                    HStack {
                        Text(L("الصفحة \(page) من \(total)", "Page \(page) of \(total)") + (readMin >= 1 ? " · " + L("\(readMin) د قراءة", "\(readMin) min read") : ""))
                            .font(Fonts.sans(13)).foregroundColor(Lib.muted)
                        Spacer()
                        if wide {
                            Text(L("متابعة القراءة", "Continue reading")).font(Fonts.sans(15, .bold)).foregroundColor(Lib.onStrong)
                                .padding(.horizontal, 22).padding(.vertical, 12)
                                .background(Capsule().fill(Lib.strong))
                        }
                    }
                }
            }
            .padding(.horizontal, 22).padding(.vertical, 18)
            .background(RoundedRectangle(cornerRadius: 26, style: .continuous).fill(Lib.resume))
            .roundedBorder(Lib.accent.opacity(0.45), radius: 26)
        }
        .buttonStyle(PressScale(scale: 0.98))
    }
}

/// مجلد مادة: رسم مجلد أصفر، والاسم وعدد المستندات تحته.
struct FolderTile: View {
    @Environment(\.colorScheme) private var themeTick // يعيد الرسم عند تغيير الثيم
    let name: String
    let count: Int
    let selected: Bool
    /// مجلد قسم داخل المادة (أفتح بإطار أزرق).
    var section = false
    var color = FolderColor.blue
    /// عدد أقسام المادة (يُذكر تحتها).
    var sections = 0
    var pagesLeft: Int? = nil
    /// أثناء التحديد: محدد أم لا.
    var checked: Bool? = nil
    /// المسار (لاختبارات الواجهة).
    var id = ""
    let action: () -> Void
    let onMenu: () -> Void
    var body: some View {
        Button(action: action) {
            VStack(spacing: 6) {
                FolderArt(section: section, color: color).aspectRatio(1.3, contentMode: .fit)
                    .overlay(alignment: .topLeading) { if let c = checked { SelectMark(selected: c).padding(2) } }
                Text(name).font(Fonts.sans(15, .bold)).foregroundColor(Lib.text).lineLimit(1)
                // لا يتسع المكان: العدد وحده بلا الأقسام
                ViewThatFits(in: .horizontal) {
                    Text(docsText + extra).lineLimit(1)
                    Text(docsText).lineLimit(1)
                }
                .font(Fonts.sans(12)).foregroundColor(Lib.muted)
                .padding(.horizontal, 22)
            }
            .padding(8)
            .frame(maxWidth: .infinity)
            .background(RoundedRectangle(cornerRadius: 14).fill(selected || checked == true ? Lib.accentSoft : Color.clear))
        }
        .buttonStyle(PressScale())
        .accessibilityIdentifier("folder-" + id)
        .accessibilityAddTraits(checked == true ? .isSelected : [])
        .overlay(alignment: .bottomTrailing) {
            Button(action: onMenu) {
                PhIcon("ph_more", Lib.muted, 20, L("خيارات المجلد", "Folder options")).frame(width: 30, height: 34).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("folder-menu-" + id)
        }
        .animation(Motion.grow, value: checked)
    }

    private var docsText: String {
        count == 0 ? (section ? L("فارغ", "empty") : L("فارغة، أضف ملفًا", "empty, add a PDF")) : docsCount(count)
    }

    private var extra: String {
        switch sections {
        case 1: return L(" · قسم واحد", " · 1 section")
        case 2: return L(" · قسمان", " · 2 sections")
        case 3...: return L(" · \(sections) أقسام", " · \(sections) sections")
        default:
            if let p = pagesLeft, p > 0 { return L(" · \(p) صفحة متبقية", " · \(p) pages left") }
            return ""
        }
    }
}

/// مجلد مسطّح بلونين: ظهر أغمق مع لسان، ووجه بلون المجلد، وخط أبيض صغير. القسم: ظهر فاتح ووجه فاتح بإطار من اللون.
/// أشكال لا لوحة رسم: تكبر وتصغر بسلاسة مع القائمة الجانبية.
struct FolderArt: View {
    @Environment(\.colorScheme) private var scheme
    var section = false
    var color = FolderColor.blue
    /// رمادي: بلا موضوع.
    var gray = false
    var body: some View {
        ZStack {
            FolderPart(part: .back).fill(gray ? FolderColor.grayBack : section ? color.innerBack : color.back)
            FolderPart(part: .face).fill(gray ? FolderColor.grayFace : section ? color.innerFace(dark: scheme == .dark) : color.face)
            if section { FolderPart(part: .edge).stroke(color.face, lineWidth: 2) }
            FolderPart(part: .bar).fill(section ? color.face : Color.white.opacity(0.85))
        }
    }
}

private struct FolderPart: Shape {
    enum Part { case back, face, edge, bar }
    let part: Part

    func path(in r: CGRect) -> Path {
        let sx = r.width / 130, sy = r.height / 100
        func pt(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: r.minX + x * sx, y: r.minY + y * sy) }
        func box(_ x: CGFloat, _ y: CGFloat, _ w: CGFloat, _ h: CGFloat) -> CGRect { CGRect(origin: pt(x, y), size: CGSize(width: w * sx, height: h * sy)) }
        switch part {
        case .back:
            var p = Path()
            p.move(to: pt(8, 14))
            p.addQuadCurve(to: pt(14, 8), control: pt(8, 8))
            p.addLine(to: pt(44, 8))
            p.addQuadCurve(to: pt(50, 11), control: pt(48, 8))
            p.addLine(to: pt(55, 18))
            p.addLine(to: pt(116, 18))
            p.addQuadCurve(to: pt(122, 24), control: pt(122, 18))
            p.addLine(to: pt(122, 86))
            p.addQuadCurve(to: pt(116, 92), control: pt(122, 92))
            p.addLine(to: pt(14, 92))
            p.addQuadCurve(to: pt(8, 86), control: pt(8, 92))
            p.closeSubpath()
            return p
        case .face: return Path(roundedRect: box(8, 24, 114, 68), cornerRadius: 6 * sx)
        case .edge:
            let b = box(8, 24, 114, 68)
            return Path(roundedRect: b.insetBy(dx: min(1, b.width / 2), dy: min(1, b.height / 2)), cornerRadius: 6 * sx)
        case .bar: return Path(roundedRect: box(20, 72, 34, 6), cornerRadius: 3 * sy)
        }
    }
}

/// أيقونة مجلد صغيرة للشريط الجانبي (مثل رسم المجلد الكبير).
struct SmallFolderIcon: View {
    var section = false
    var color = FolderColor.blue
    var size: CGFloat = 22
    var gray = false
    var body: some View {
        FolderArt(section: section, color: color, gray: gray).frame(width: size, height: size * 0.8).frame(width: size, height: size)
    }
}

/// موعد الامتحان في زر صغير: «موعد الامتحان» قبل تحديده، وبعده ما بقي عليه أو تاريخه (الاختيار لكل المواضيع).
private struct ExamDateButton: View {
    @EnvironmentObject var app: AppController
    let subject: String
    let action: () -> Void
    var body: some View {
        TimelineView(.everyMinute) { t in
            let left = app.examLeft(subject, now: max(t.date, Date()))
            Button(action: action) {
                HStack(spacing: 6) {
                    PhIcon("ph_timer", left == nil ? Lib.text : (left == .done ? Lib.muted : Color(hex: 0xFFD9534F)), 16)
                    Text(left.flatMap { app.examShowDate ? app.examDateText(subject) : examLabel($0) } ?? L("موعد الامتحان", "Exam date"))
                        .font(Fonts.sans(14, left == nil ? .regular : .bold)).foregroundColor(Lib.text).lineLimit(1)
                }
                .padding(.horizontal, 14).padding(.vertical, 9)
                .overlay(Capsule().stroke(Lib.line, lineWidth: 1))
                .contentShape(Capsule())
            }
            .buttonStyle(PressScale())
            .accessibilityIdentifier("exam-button")
        }
    }
}

// ---------------------------------------------------------------- بطاقة المستند

struct DocCard: View {
    @EnvironmentObject var app: AppController
    let entry: DocEntry
    let selecting: Bool
    let selected: Bool
    let onToggleSelect: () -> Void
    let onOpen: () -> Void
    let onRename: () -> Void
    let onMove: () -> Void
    let onCover: () -> Void
    let onShare: () -> Void
    let onDelete: () -> Void
    @State private var menuOpen = false
    /// لقطات العرض: يفتح قائمة خيارات هذا المستند.
    static var demoMenuFor: String? = nil

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ZStack(alignment: .topLeading) {
                // وجه الغلاف بعرض النص تحته؛ هامش الظل خارجه
                Color.clear.aspectRatio(CoverSticker.faceW / CoverSticker.faceH, contentMode: .fit).overlay {
                    GeometryReader { g in
                        NotebookCover(entry: entry).frame(width: g.size.width * Covers.boxW / CoverSticker.faceW,
                                                          height: g.size.height * Covers.boxH / CoverSticker.faceH)
                    }
                }
                if selecting { SelectMark(selected: selected).padding(8) }
                if entry.favorite {
                    Button { app.toggleFavorite(entry.id) } label: {
                        PhIcon("ph_star_fill", Lib.accent, 15).frame(width: 26, height: 26).background(Circle().fill(Color.black.opacity(0.35)))
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomLeading)
                    .padding(.leading, 14).padding(.bottom, 8)
                }
            }
            .animation(Motion.grow, value: selecting)
            .animation(Motion.grow, value: selected)
            Spacer().frame(height: 12)
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(entry.name).font(Fonts.sans(15, .bold)).foregroundColor(Lib.text).lineLimit(1)
                    Text((entry.isMap ? L("خريطة ذهنية", "Mind map") + " · " : "") +
                         (entry.lastOpened > 0 ? L("فُتح ", "Opened ") + formatRelative(entry.lastOpened) : L("أُضيف ", "Added ") + formatRelative(entry.addedAt)))
                        .font(Fonts.sans(12)).foregroundColor(Lib.muted).lineLimit(1)
                }
                Spacer(minLength: 0)
                Button { menuOpen = true } label: {
                    PhIcon("ph_more", Lib.muted, 20, L("خيارات المستند", "Document options")).frame(width: 30, height: 30)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .popover(isPresented: $menuOpen) {
                    DocMenuCard(entry: entry, close: { menuOpen = false }, onRename: onRename, onMove: onMove,
                                onCover: onCover, onShare: onShare, onDelete: onDelete)
                        .presentationCompactAdaptation(.popover)
                }
            }
            // سطر واحد لمكان المستند ووقت قراءته، ومكانه محجوز دائمًا فتتساوى البطاقات
            HStack(spacing: 6) {
                // خارج المجلدات: مكان المستند «الموضوع › القسم»
                if app.libraryFolder == nil && !entry.folder.isEmpty {
                    Text(folderLabel(entry.folder)).font(Fonts.sans(11, .bold)).foregroundColor(Lib.accentDeep).lineLimit(1)
                        .padding(.horizontal, 7).padding(.vertical, 3)
                        .background(RoundedRectangle(cornerRadius: 6).fill(selected ? Lib.chipSelected : Lib.accentSoft))
                }
                Spacer(minLength: 0)
                if entry.readMs >= 60_000 { ReadingTimeBadge(ms: entry.readMs, tint: Lib.accentDeep, size: 12, showIcon: false).fixedSize() }
            }
            .frame(height: 22 * Fonts.base)
            .padding(.top, 4)
        }
        .padding(10)
        .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(selected ? Lib.accentSoft : Color.clear))
        .contentShape(Rectangle())
        .onTapGesture { if selecting { onToggleSelect() } else { onOpen() } }
        .contextMenu { menu }
        .onAppear { openDemoMenu() }
        .onChange(of: app.demoMenuTick) { openDemoMenu() }
    }

    private func openDemoMenu() {
        guard DocCard.demoMenuFor == entry.id else { return }
        DocCard.demoMenuFor = nil
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.8) { menuOpen = true }
    }

    @ViewBuilder private var menu: some View {
        Button { app.toggleFavorite(entry.id) } label: {
            Label { Text(entry.favorite ? L("إزالة من المفضلة", "Remove from favorites") : L("إضافة إلى المفضلة", "Add to favorites")) } icon: { Image(entry.favorite ? "ph_star_fill" : "ph_star") }
        }
        Button(action: onCover) { Text(L("الغلاف والورق…", "Cover & paper…")) }
        Button(action: onRename) { Text(L("إعادة تسمية", "Rename")) }
        Button { app.duplicate(entry) } label: { Text(L("إنشاء نسخة", "Duplicate")) }
        Button(action: onShare) { Label { Text(L("مشاركة أو تصدير…", "Share or export…")) } icon: { Image("ph_export") } }
        Button { app.toggleLock(entry.id) } label: { Text(entry.locked ? L("إلغاء القفل", "Unlock") : L("قفل المستند", "Lock document")) }
        Button(action: onMove) { Text(entry.folder.isEmpty ? L("نقل إلى موضوع…", "Move to topic…") : L("الموضوع: \(folderLabel(entry.folder))…", "Topic: \(folderLabel(entry.folder))…")) }
        Button(role: .destructive, action: onDelete) { Text(L("حذف", "Delete")) }
    }
}


/// قائمة خيارات المستند بنمط بطاقات المكتبة: رأس فيه الغلاف والاسم، وأزرار سريعة، ثم بقية الخيارات.
private struct DocMenuCard: View {
    @EnvironmentObject var app: AppController
    let entry: DocEntry
    let close: () -> Void
    let onRename: () -> Void
    let onMove: () -> Void
    let onCover: () -> Void
    let onShare: () -> Void
    let onDelete: () -> Void

    var body: some View {
        // الخيار يعمل بعد إغلاق القائمة كي لا تتعارض نافذتان
        func run(_ f: @escaping () -> Void) -> () -> Void { { close(); DispatchQueue.main.asyncAfter(deadline: .now() + 0.25, execute: f) } }
        let e = app.entry(entry.id) ?? entry
        return VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 12) {
                NotebookCover(entry: e, compact: true).frame(width: 34, height: 44)
                VStack(alignment: .leading, spacing: 2) {
                    Text(e.name).font(Fonts.sans(15, .bold)).foregroundColor(Lib.text).lineLimit(1)
                    Text(L("\(e.pageCount) صفحة", "\(e.pageCount) pages") + (e.folder.isEmpty ? "" : " · " + folderLabel(e.folder)))
                        .font(Fonts.sans(12)).foregroundColor(Lib.muted).lineLimit(1)
                }
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 12).padding(.vertical, 10)
            HStack(spacing: 6) {
                quick(L("مفضلة", "Favorite"), e.favorite ? "ph_star_fill" : "ph_star", Palette.goldDeep) { app.toggleFavorite(e.id) }
                quick(L("تسمية", "Rename"), "ph_pencil", action: run(onRename))
                quick(L("نسخة", "Duplicate"), "ph_copy", action: run { app.duplicate(e) })
                quick(L("مشاركة", "Share"), "ph_export", action: run(onShare))
            }
            .padding(.horizontal, 6).padding(.bottom, 6)
            divider
            item(L("الغلاف…", "Cover…"), "ph_palette", action: run(onCover))
            item(e.folder.isEmpty ? L("نقل إلى موضوع…", "Move to topic…") : L("الموضوع: \(folderLabel(e.folder))…", "Topic: \(folderLabel(e.folder))…"),
                 "ph_folder", action: run(onMove))
            item(e.locked ? L("إلغاء القفل", "Unlock") : L("قفل المستند", "Lock document"), "ph_lock", action: run { app.toggleLock(e.id) })
            divider
            item(L("حذف", "Delete"), "ph_trash", tint: Palette.danger, text: Palette.danger, action: run(onDelete))
        }
        .padding(.vertical, 6).padding(.horizontal, 6)
        .frame(width: 300)
        .background(Lib.card)
        .environment(\.layoutDirection, I18n.english ? .leftToRight : .rightToLeft)
    }

    private var divider: some View { Rectangle().fill(Lib.line).frame(height: 1).padding(.horizontal, 10).padding(.vertical, 4) }

    private func quick(_ label: String, _ icon: String, _ tint: Color = Lib.text, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(spacing: 5) {
                PhIcon(icon, tint, 20)
                Text(label).font(Fonts.sans(12)).foregroundColor(Lib.text).lineLimit(1)
            }
            .frame(maxWidth: .infinity).padding(.vertical, 10)
            .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Lib.accentSoft.opacity(ThemeState.light ? 0.6 : 0.5)))
            .contentShape(Rectangle())
        }
        .buttonStyle(PressScale())
        .accessibilityLabel(label)
    }

    private func item(_ label: String, _ icon: String, tint: Color = Lib.muted, text: Color = Lib.text, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 14) {
                PhIcon(icon, tint, 19)
                Text(label).font(Fonts.sans(15)).foregroundColor(text).lineLimit(1)
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 12).padding(.vertical, 11)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

/// غلاف المستند في المكتبة: تصميمه المحفوظ (أو صورته أو صفحته) والاسم عليه، وفوقه الملصق أو القفل أو أيقونة الخريطة.
struct NotebookCover: View {
    @EnvironmentObject var app: AppController
    let entry: DocEntry
    var compact = false
    var fallback: UIImage? = nil

    var body: some View {
        let locked = entry.locked && !app.unlocked.contains(entry.id)
        GeometryReader { g in
            let w = g.size.width
            // مركز وجه الغلاف: الهامش يمينه وأسفله للظل
            let dx = -w * (Covers.m / Covers.boxW) / 2
            ZStack {
                CoverArt(spec: entry.coverSpec, title: compact ? nil : entry.name, fallback: fallback,
                         stickers: entry.isMap || locked ? [] : entry.coverSpec.allStickers)
                Group {
                    if entry.isMap && !locked {
                        PhIcon("ph_mindmap", .white.opacity(0.92), compact ? 18 : 44)
                    } else if locked {
                        PhIcon("ph_lock", .white, compact ? 16 : 36)
                    }
                }
                .offset(x: dx + (compact ? 2 : 6), y: dx)
                if entry.isMap && !compact {
                    Text(L("خريطة", "Map")).font(Fonts.sans(10, .bold)).foregroundColor(Color(hex: 0xFF1E2A44))
                        .padding(.horizontal, 6).padding(.vertical, 1)
                        .background(RoundedRectangle(cornerRadius: 6).fill(Color.white))
                        .padding(.top, w * 0.06).padding(.trailing, w * (Covers.m / Covers.boxW) + w * 0.07)
                        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topTrailing)
                        .environment(\.layoutDirection, .leftToRight)
                }
            }
        }
        .aspectRatio(Covers.aspect, contentMode: .fit)
    }
}

// ---------------------------------------------------------------- الحالة الفارغة

private struct EmptyLibrary: View {
    @Environment(\.colorScheme) private var themeTick // يعيد الرسم عند تغيير الثيم
    let onNewNote: () -> Void
    let onImport: () -> Void
    let onScan: () -> Void
    let onNewMap: () -> Void
    let onCards: () -> Void
    var onPhotoNote: () -> Void = {}
    var body: some View {
        VStack(spacing: 0) {
            Art(name: "ic_resume_notebook", size: 150)
            Spacer().frame(height: 20)
            Text(L("ابدأ مكتبتك", "Start your library")).font(Fonts.display(26)).foregroundColor(Lib.text)
            Spacer().frame(height: 6)
            Text(L("استورد محاضرة أو كتابًا بصيغة PDF لتقرأه وتكتب عليه بالقلم،\nأو أنشئ ملاحظة فارغة.", "Import a lecture or book as PDF to read and write on it with your pen,\nor create a blank note."))
                .font(Fonts.sans(15)).lineSpacing(6).foregroundColor(Palette.textSecondary).multilineTextAlignment(.center)
            Spacer().frame(height: 20)
            NewMenuButton(onNewNote: onNewNote, onImport: onImport, onScan: onScan, onNewMap: onNewMap, onCards: onCards, onPhotoNote: onPhotoNote)
        }
        .padding(24)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}

// ---------------------------------------------------------------- أقسام المادة

/// المجلدات داخل المجلد المفتوح، ثم بطاقة «مجلد جديد».
private struct SectionFolders: View {
    @EnvironmentObject var app: AppController
    @EnvironmentObject var sel: LibrarySelection
    let subject: String
    let sections: [String]
    let wide: Bool
    @Binding var sheet: LibrarySheet?

    var body: some View {
        let tileW: CGFloat = (wide ? 150 : 120) * Fonts.base * app.coverScale
        VStack(alignment: .leading, spacing: 10) {
            Text(L("المجلدات", "Folders")).font(Fonts.display(22)).foregroundColor(Lib.text)
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(alignment: .top, spacing: 10) {
                    ForEach(sections, id: \.self) { path in
                        PageFolder(path: path, section: true, sheet: $sheet).frame(width: tileW)
                    }
                    // «مجلد جديد» بإطار متقطع
                    Button { sheet = .newSection(subject) } label: {
                        VStack(spacing: 6) {
                            RoundedRectangle(cornerRadius: 10)
                                .strokeBorder(Lib.muted, style: StrokeStyle(lineWidth: 2, dash: [8, 5]))
                                .aspectRatio(1.3, contentMode: .fit)
                                .overlay(Image(systemName: "plus").font(.system(size: 26, weight: .semibold)).foregroundColor(Lib.muted))
                            Text(L("مجلد جديد", "New folder")).font(Fonts.sans(15, .bold)).foregroundColor(Lib.text).lineLimit(1)
                            Text(L("داخل \(leafOf(subject))", "in \(leafOf(subject))")).font(Fonts.sans(12)).foregroundColor(Lib.muted).lineLimit(1)
                        }
                        .padding(8)
                        .frame(width: tileW)
                    }
                    .buttonStyle(PressScale())
                }
            }
            .scrollDisabled(sel.sweeping)
        }
        .padding(.bottom, 4)
    }
}

/// «بلا قسم» / «الكل N» داخل المادة.
private struct SectionDocsToggle: View {
    @EnvironmentObject var app: AppController
    let subject: String

    var body: some View {
        DocsToggle(left: L("خارج المجلدات", "Not in a folder"), leftSel: !app.subjectShowAll, onLeft: { app.subjectShowAll = false },
                   right: L("الكل \(app.countIn(subject))", "All \(app.countIn(subject))"), onRight: { app.subjectShowAll = true })
    }
}

/// زر من جزأين: الأول (leftSel) أو الثاني.
private struct DocsToggle: View {
    let left: String
    let leftSel: Bool
    let onLeft: () -> Void
    let right: String
    let onRight: () -> Void

    var body: some View {
        HStack(spacing: 0) {
            seg(left, leftSel, onLeft)
            seg(right, !leftSel, onRight)
        }
        .padding(3)
        .background(Capsule().fill(Lib.card))
        .overlay(Capsule().stroke(Lib.line, lineWidth: 1))
        .animation(Motion.enter, value: leftSel)
    }

    private func seg(_ label: String, _ sel: Bool, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(label).font(Fonts.sans(13, sel ? .bold : .regular)).foregroundColor(sel ? .white : Lib.text).lineLimit(1)
                .padding(.horizontal, 12).padding(.vertical, 6)
                .background(Capsule().fill(sel ? Lib.accentDeep : Color.clear))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(sel ? .isSelected : [])
    }
}

/// مسار المجلد: المكتبة › المادة › المجلد › … (كل جزء قبل الأخير قابل للضغط).
private struct FolderBreadcrumb: View {
    @EnvironmentObject var app: AppController
    let folder: String

    var body: some View {
        let parts = folder.split(separator: "/", omittingEmptySubsequences: false).map(String.init)
        // المسارات الطويلة: أول جزء ثم «…» ثم آخر جزأين
        let shown: [Int] = parts.count > 4 ? [0, -1, parts.count - 2, parts.count - 1] : Array(parts.indices)
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 0) {
                part(L("المكتبة", "Library"), last: false) { app.libraryFolder = nil }
                ForEach(shown, id: \.self) { i in
                    sep
                    if i < 0 {
                        Text("…").font(Fonts.sans(13)).foregroundColor(Lib.muted)
                    } else {
                        let path = parts[0...i].joined(separator: "/")
                        part(parts[i], last: i == parts.count - 1) { app.libraryFolder = path }
                    }
                }
            }
        }
    }

    private var sep: some View { Text(" › ").font(Fonts.sans(13)).foregroundColor(Lib.muted) }

    private func part(_ label: String, last: Bool, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(label).font(Fonts.sans(13, last ? .bold : .regular)).foregroundColor(last ? Lib.text : Lib.accentDeep).lineLimit(1)
                .padding(.horizontal, 2).padding(.vertical, 2)
        }
        .buttonStyle(.plain)
        .disabled(last)
    }
}
