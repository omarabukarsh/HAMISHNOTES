import SwiftUI
import PhotosUI
import UniformTypeIdentifiers
import VisionKit

/// النوافذ التي تفتح من المكتبة.
enum LibrarySheet: Identifiable {
    case rename(DocEntry), move([DocEntry]), cover(DocEntry), share([String])
    case newNote, newMap, newCard, importCards, addFolder, renameFolder(String), exam(String), textSearch, scan
    case newSection(String), moveFolder(String), shareSubject(String), cardsChoice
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
    @State private var selecting = false
    @State private var selected: Set<String> = []
    @State private var deleteTarget: [DocEntry] = []
    @State private var confirmDelete = false
    /// ملاحظة من الصور: منتقي الصور (بترتيب الاختيار) ثم نافذة المراجعة
    @State private var photoPicking = false
    @State private var photoPicks: [PhotosPickerItem] = []
    @State private var searchOpen = false
    @State private var searchSeed = ""
    /// التحديد بالسحب: أماكن البطاقات، والبطاقة التي بدأ منها السحب، والمحدد قبله.
    @State private var cardFrames: [String: CGRect] = [:]
    @State private var dragAnchor: Int? = nil
    @State private var dragBase: Set<String> = []
    @State private var dragDecided = false

    private func cardIndex(at p: CGPoint) -> Int? {
        let list = docs
        return list.firstIndex { cardFrames[$0.id]?.contains(p) == true }
    }

    private var rangeDrag: some Gesture {
        DragGesture(minimumDistance: 12, coordinateSpace: .named("libGrid"))
            .onChanged { v in
                if !dragDecided {
                    dragDecided = true
                    // يبدأ التحديد بالسحب فقط إن كانت الحركة جانبية (العمودية تبقى للتمرير)
                    guard abs(v.translation.width) > abs(v.translation.height), let i = cardIndex(at: v.startLocation) else { return }
                    dragAnchor = i
                    dragBase = selected
                    UISelectionFeedbackGenerator().selectionChanged()
                }
                guard let a = dragAnchor, let j = cardIndex(at: v.location) else { return }
                let ids = Self.rangeIds(docs.map { $0.id }, a, j)
                let next = dragBase.union(ids)
                if next != selected { selected = next; UISelectionFeedbackGenerator().selectionChanged() }
            }
            .onEnded { _ in dragAnchor = nil; dragDecided = false }
    }

    /// معرّفات المستندات بين موضعين (بأي ترتيب).
    static func rangeIds(_ ids: [String], _ a: Int, _ b: Int) -> [String] {
        guard !ids.isEmpty else { return [] }
        let lo = max(0, min(a, b)), hi = min(ids.count - 1, max(a, b))
        return lo <= hi ? Array(ids[lo...hi]) : []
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

    var body: some View {
        GeometryReader { g in
            let wide = g.size.width >= 840
            HStack(spacing: 0) {
                // اختصارات لوحة المفاتيح (حجمها صفر)
                if app.activeId == nil { LibraryKeyCommands() }
                if wide { Spine(sheet: $sheet) }
                VStack(spacing: 0) {
                    Group {
                        if selecting {
                            SelectionBar(count: selected.count, allSelected: !docs.isEmpty && docs.allSatisfy { selected.contains($0.id) },
                                         onSelectAll: {
                                             if docs.allSatisfy({ selected.contains($0.id) }) { selected.removeAll() }
                                             else { docs.forEach { selected.insert($0.id) } }
                                         },
                                         onShare: { sheet = .share(Array(selected)) },
                                         onFavorite: {
                                             let list = app.library.filter { selected.contains($0.id) }
                                             let allFav = list.allSatisfy { $0.favorite }
                                             list.filter { $0.favorite == allFav }.forEach { app.toggleFavorite($0.id) }
                                         },
                                         onMove: { sheet = .move(app.library.filter { selected.contains($0.id) }) },
                                         onDuplicate: {
                                             app.library.filter { selected.contains($0.id) }.forEach { app.duplicate($0) }
                                             endSelect()
                                         },
                                         onDelete: {
                                             app.deleteDocs(app.library.filter { selected.contains($0.id) })
                                             endSelect()
                                         },
                                         onDone: endSelect)
                            .transition(.headerSwap)
                        } else {
                            header(wide)
                                .transition(.headerSwap)
                        }
                    }
                    .animation(Motion.enter, value: selecting)
                    if !wide { FilterRow() }
                    if let f = app.libraryFolder {
                        // المجلد يتبع بطاقات مادته وموعد امتحانها (زر صغير بجانب «بطاقات المادة» بدل البطاقة الكبيرة)
                        HStack {
                            Button { app.openDeck = subjectOf(f) } label: {
                                HStack(spacing: 6) {
                                    PhIcon("ph_cards", .white, 17)
                                    Text(L("بطاقات الموضوع", "Topic cards")).font(Fonts.sans(14, .bold)).foregroundColor(.white)
                                }
                                .padding(.horizontal, 16).padding(.vertical, 9)
                                .background(Capsule().fill(CardTeal))
                            }
                            .buttonStyle(PressScale())
                            ExamDateButton(subject: subjectOf(f)) { sheet = .exam(subjectOf(f)) }
                            Spacer()
                        }
                        .padding(.horizontal, 28).padding(.vertical, 4)
                    }
                    // ثابت عند التمرير: تحت صف «بطاقات المادة»، أو تحت العنوان
                    if wide { SideRule(margin: 28).padding(.top, app.libraryFolder == nil ? 0 : 6).padding(.bottom, app.libraryFolder == nil ? 12 : 8) }
                    if app.importing { ProgressView().progressViewStyle(.linear).tint(Lib.accent).frame(height: 2) }
                    content(wide)
                }
                .padding(.top, wide && !app.tabs.isEmpty ? LibraryFrame.drop : 0)
            }
            .background {
                Group {
                    if wide { LibraryFrame(side: Spine.width, bar: !app.tabs.isEmpty) } else { Lib.bg }
                }
                .ignoresSafeArea()
            }
        }
        .background(Lib.bg.ignoresSafeArea())
        .environmentObject(drag)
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
            else if r == "cardschoice" { sheet = .cardsChoice }
            else if r == "import" { importingSubject = false; importing = true }
            else if r.hasPrefix("cover:"), let e = app.entry(String(r.dropFirst(6))) { sheet = .cover(e) }
            else if r.hasPrefix("share:") { sheet = .shareSubject(String(r.dropFirst(6))) }
        }
    }

    private func endSelect() {
        selected.removeAll()
        withAnimation(Motion.enter) { selecting = false }
    }

    // ---------------------------------------------------------------- الترويسة

    private func header(_ wide: Bool) -> some View {
        let title = app.libraryFolder.map { leafOf($0) } ?? filterTitle(app.libraryFilter)
        return VStack(spacing: 14) {
            HStack(spacing: 10) {
                VStack(alignment: .leading, spacing: 4) {
                    HStack(alignment: .lastTextBaseline, spacing: 12) {
                        UnderlinedTitle(text: title, size: wide ? 40 : 30)
                    }
                    if let f = app.libraryFolder { FolderBreadcrumb(folder: f) }
                }
                Spacer(minLength: 8)
                if !wide { IconCircleButton(icon: "ph_sliders", label: L("الإعدادات", "Settings")) { app.settingsOpen = true } }
                // البحث يفتح صفحة كاملة: المواد والملاحظات بالاسم، و«داخل الملاحظات» للنصوص
                IconCircleButton(icon: "ph_search", label: L("بحث", "Search")) { searchOpen = true }
                IconCircleButton(icon: "ph_check", label: L("تحديد", "Select")) { withAnimation(Motion.enter) { selecting = true } }
                NewMenuButton(onNewNote: { sheet = .newNote }, onImport: { importingSubject = false; importing = true },
                              onScan: { sheet = .scan }, onNewMap: { sheet = .newMap }, onCards: { sheet = .cardsChoice },
                              onPhotoNote: { photoPicking = true })
            }
        }
        .padding(.horizontal, wide ? 28 : 20)
        .padding(.top, wide ? 24 : 16)
        .padding(.bottom, 12)
    }

    // ---------------------------------------------------------------- المحتوى

    @ViewBuilder
    private func content(_ wide: Bool) -> some View {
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
            let resume: DocEntry? = (app.libraryFilter == .recent && query.isEmpty) ? docs.first(where: { $0.lastOpened > 0 }) : nil
            ScrollView {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: (wide ? 176 : 152) * Fonts.base), spacing: 12)], alignment: .leading, spacing: 12) {
                    if resume != nil || (wide && app.libraryFolder == nil && !app.folders.isEmpty && query.isEmpty) {
                        Section {
                            EmptyView()
                        } header: {
                            ResumeRow(resume: resume, wide: wide)
                        }
                    }
                    // داخل المجلد: مجلداته الفرعية، ثم «مجلد جديد»
                    if let f = app.libraryFolder, query.isEmpty {
                        Section {
                            EmptyView()
                        } header: {
                            SectionFolders(subject: f, sections: openSections, wide: wide,
                                           onAdd: { sheet = .newSection(f) }, onRename: { sheet = .renameFolder($0) },
                                           onMove: { sheet = .moveFolder($0) })
                        }
                    }
                    Section {
                        ForEach(docs) { e in
                            DocCard(entry: e, selecting: selecting, selected: selected.contains(e.id),
                                    onToggleSelect: {
                                        if !selecting { withAnimation(Motion.enter) { selecting = true } }
                                        if selected.contains(e.id) { selected.remove(e.id) } else { selected.insert(e.id) }
                                    },
                                    onOpen: { app.openDocument(e.id) },
                                    onRename: { sheet = .rename(e) },
                                    onMove: { sheet = .move([e]) },
                                    onCover: { sheet = .cover(e) },
                                    onShare: {
                                        if e.locked { app.say(.error, L("افتح قفل المستند أولًا", "Unlock the document first")) }
                                        else { sheet = .share([e.id]) }
                                    },
                                    onDelete: { app.deleteDocs([e]) })
                            // أماكن البطاقات أثناء التحديد (للتحديد بالسحب)
                            .background {
                                if selecting {
                                    GeometryReader { g in Color.clear.preference(key: CardFramesKey.self, value: [e.id: g.frame(in: .named("libGrid"))]) }
                                }
                            }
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
                .onPreferenceChange(CardFramesKey.self) { cardFrames = $0 }
                // أثناء التحديد: السحب جانبًا من بطاقة يحدد كل ما بينها وبين البطاقة تحت الإصبع
                .simultaneousGesture(rangeDrag, including: selecting ? .all : .subviews)
                .animation(Motion.enter, value: docs.map { $0.id })
            }
            .scrollDisabled(drag.held != nil)
        }
    }

    // ---------------------------------------------------------------- النوافذ

    static func isCoverPaper(_ s: LibrarySheet?) -> Bool {
        switch s {
        case .newNote?, .cover?: return true
        default: return false
        }
    }

    static func isNameDialog(_ s: LibrarySheet) -> Bool {
        switch s {
        case .rename, .addFolder, .renameFolder, .newCard, .importCards, .newSection, .shareSubject, .cardsChoice: return true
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
                MoveToFolderSheet(entries: list) { endSelect() }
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
                NameSheet(title: L("موضوع جديد", "New topic"), initial: "") { app.addFolder($0) }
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

private struct Spine: View {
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
            SideRule(margin: 8).padding(.top, 14).padding(.bottom, 10)
            Group {
            SpineItem(label: L("الأحدث", "Recent"), icon: "ph_recent", count: nil, selected: noFolder && app.libraryFilter == .recent) {
                app.libraryFolder = nil; app.libraryFilter = .recent
            }
            SpineItem(label: L("كل المستندات", "All documents"), icon: "ph_books_fill", count: app.library.count,
                      selected: noFolder && app.libraryFilter == .all, tint: Lib.iconBlue) {
                app.libraryFolder = nil; app.libraryFilter = .all
            }
            SpineItem(label: L("المفضلة", "Favorites"), icon: "ph_star_fill", count: favCount,
                      selected: noFolder && app.libraryFilter == .favorites, tint: Lib.iconBlue) {
                app.libraryFolder = nil; app.libraryFilter = .favorites
            }
            SpineItem(label: L("كل البطاقات", "All cards"), icon: "ph_cards", count: nil, selected: false, tint: CardTeal) { app.openDeck = "*" }
            SpineItem(label: L("الإعدادات", "Settings"), icon: "ph_sliders", count: nil, selected: false) { app.settingsOpen = true }
            }
            SideRule(margin: 8).padding(.top, 10)

            // قائمة المواد تتمرر وحدها؛ حين يبقى تحتها مواد يتلاشى أسفلها تدريجيًا ليعرف المستخدم أن هناك المزيد
            ScrollViewReader { proxy in
                ScrollView(showsIndicators: false) {
                    FolderSection(sheet: $sheet)
                        .padding(.bottom, 12)
                        .onGeometryChange(for: CGFloat.self) { $0.frame(in: .named(SubjectDrag.Place.side)).maxY } action: { subjectsBottom = $0 }
                }
                .scrollDisabled(drag.held != nil)
                .onAppear { drag.scrollTo[.side] = { s in withAnimation(Motion.enter) { proxy.scrollTo(s) } } }
            }
            .coordinateSpace(.named(SubjectDrag.Place.side))
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { subjectsHeight = $0; drag.span[.side] = $0 }
            .overlay {
                DraggedSubject(place: .side) { s in
                    SpineItem(label: leafOf(s), icon: "ph_folder", count: app.countIn(s), selected: true, folderIcon: parentOf(s).isEmpty) {}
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
private struct LibraryFrame: View {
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
        func path(in r: CGRect) -> Path {
            let R = LibraryFrame.radius
            var p = Path()
            p.move(to: CGPoint(x: r.minX, y: r.minY))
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
                Page().fill(Lib.bg).padding(.top, LibraryFrame.drop).padding(.leading, side - R)
            } else {
                Lib.bg
            }
            ZStack {
                Side(bar: bar).fill(Lib.side)
                Line(top: false).stroke(Lib.rule, lineWidth: 1)
                Line(top: true).stroke(LinearGradient(colors: [Lib.rule.opacity(0), Lib.rule], startPoint: UnitPoint(x: 1 - R / side, y: 0),
                                                      endPoint: UnitPoint(x: 1 - meetX / side, y: 0)), lineWidth: 1)
            }
            .frame(width: side)
        }
    }
}

/// الأيام الباقية للامتحان: حمراء إن بقي أسبوع أو أقل، ورمادية قبل ذلك.
struct ExamBadge: View {
    let days: Int
    static func soon(_ days: Int) -> Bool { days <= 7 }

    var body: some View {
        let soon = Self.soon(days)
        Text(days == 0 ? L("اليوم", "Today") : L("\(days) ي", "\(days)d"))
            .font(Fonts.sans(12, .bold)).foregroundColor(soon ? Lib.examSoonText : Lib.examFarText).lineLimit(1).fixedSize()
            .padding(.horizontal, 6).padding(.vertical, 4)
            .background(RoundedRectangle(cornerRadius: 8, style: .continuous).fill(soon ? Lib.examSoon : Lib.examFar))
            .accessibilityLabel(examLabel(days))
    }
}

struct SpineItem: View {
    @Environment(\.colorScheme) private var themeTick // يعيد الرسم عند تغيير الثيم
    let label: String
    let icon: String
    let count: Int?
    let selected: Bool
    /// الأيام الباقية للامتحان: شارة قبل العدد.
    var examDays: Int? = nil
    var tint: Color = Lib.text
    var folderIcon = false
    var sectionIcon = false
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 12) {
                if folderIcon { SmallFolderIcon(section: sectionIcon) } else { PhIcon(icon, tint, 20) }
                Text(label).font(Fonts.sans(15, selected ? .bold : .regular)).foregroundColor(Lib.text).lineLimit(1)
                    .minimumScaleFactor(examDays == nil ? 1 : 0.85)
                    .frame(maxWidth: .infinity, alignment: .leading)
                HStack(spacing: 7) {
                    if let d = examDays { ExamBadge(days: d) }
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
    @EnvironmentObject var app: AppController
    @EnvironmentObject var drag: SubjectDrag
    @Binding var sheet: LibrarySheet?
    @State private var exportFolder: String? = nil
    @State private var exportURL: URL? = nil
    /// مادة لها بطاقات تنتظر اختيار المستخدم: حذف البطاقات معها أو إبقاؤها.
    @State private var folderToDelete: String? = nil

    /// المجلدات الظاهرة في الشجرة: كل مادة، وما بداخل المفتوح منها.
    private var visibleTree: [String] {
        // أثناء السحب يُطوى ما بداخل المسحوب وإخوته
        let up = drag.moving && drag.place == .side ? drag.held.map { parentOf($0) } : nil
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
    @State private var deleteCardsOf: String? = nil

    private func saveSummary(_ path: String) {
        app.message(L("جارٍ حفظ ملخص الموضوع…", "Saving topic summary…"))
        DispatchQueue.main.async {
            if let u = Exporter.folderSummary(path) { exportURL = u }
            else { app.say(.error, L("لا توجد ملخصات في مستندات هذا الموضوع", "No summaries in this topic’s documents")) }
        }
    }

    @ViewBuilder
    private func folderMenu(_ path: String) -> some View {
        let close = { menuPath = nil }
        if !path.contains("/") {
            FolderActionMenu(title: path, info: docsCount(app.countIn(path)), infoAlert: app.daysToExam(path).map(examLabel),
                             quick: [
                                MenuQuick(icon: "ph_cards", label: L("البطاقات", "Cards")) { app.openDeck = path },
                                MenuQuick(icon: "ph_export", label: L("مشاركة", "Share")) { sheet = .shareSubject(path) },
                                MenuQuick(icon: "ph_timer", label: L("الامتحان", "Exam")) { sheet = .exam(path) },
                                MenuQuick(icon: "ph_pencil", label: L("تسمية", "Rename")) { sheet = .renameFolder(path) },
                             ], dismiss: close) {
                FolderMenuRow(icon: "ph_plus", label: L("مجلد جديد بداخلها…", "New folder inside…")) { close(); sheet = .newSection(path) }
                FolderMenuRow(icon: "ph_summary", label: L("حفظ ملخص الموضوع كاملًا (PDF)", "Save the whole summary (PDF)")) { close(); saveSummary(path) }
                FolderMenuRow(icon: "ph_folder", label: L("نقل الموضوع إلى مجلد…", "Move into a folder…")) { close(); sheet = .moveFolder(path) }
                MenuDivider()
                FolderMenuRow(icon: "ph_cards", label: L("حذف بطاقات الموضوع…", "Delete topic cards…"), danger: true) { close(); deleteCardsOf = path }
                FolderMenuRow(icon: "ph_trash", label: L("حذف الموضوع…", "Delete topic…"), danger: true) { close(); app.deletingSubject = path }
            }
        } else {
            FolderActionMenu(title: leafOf(path), info: docsCount(app.countIn(path)) + L(" · في \(folderLabel(parentOf(path)))", " · in \(folderLabel(parentOf(path)))"),
                             quick: [
                                MenuQuick(icon: "ph_export", label: L("مشاركة", "Share")) { sheet = .shareSubject(path) },
                                MenuQuick(icon: "ph_pencil", label: L("تسمية", "Rename")) { sheet = .renameFolder(path) },
                                MenuQuick(icon: "ph_folder", label: L("نقل", "Move")) { sheet = .moveFolder(path) },
                             ], dismiss: close) {
                FolderMenuRow(icon: "ph_plus", label: L("مجلد جديد بداخله…", "New folder inside…")) { close(); sheet = .newSection(path) }
                MenuDivider()
                FolderMenuRow(icon: "ph_trash", label: L("حذف المجلد", "Delete folder"), danger: true, hint: L("تبقى المستندات", "documents stay")) {
                    close(); app.deleteFolderWithUndo(path)
                }
            }
        }
    }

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
                              selected: app.libraryFolder == path, examDays: depth == 0 ? app.daysToExam(path) : nil,
                              folderIcon: depth == 0) {
                        guard !drag.swallowTap else { return }
                        app.libraryFolder = path
                        app.libraryFilter = .all
                    }
                    .modifier(SubjectReorder(subject: path, place: .side) { menuPath = path })
                    .popover(isPresented: Binding(get: { menuPath == path }, set: { if !$0 { menuPath = nil } }), arrowEdge: .leading) {
                        folderMenu(path).environmentObject(app).presentationCompactAdaptation(.popover)
                    }
                }
                .padding(.leading, CGFloat(min(depth, 6)) * 20)
                .transition(.opacity)
            }
        }
        .sheet(item: Binding(get: { exportURL.map { IdURL(url: $0) } }, set: { exportURL = $0?.url })) { u in
            ShareSheet(items: [u.url])
        }
        .dialogSheet(item: Binding(get: { deleteCardsOf.map { IdString(id: $0) } }, set: { deleteCardsOf = $0?.id })) { f in
            DeleteCardsSheet(current: .folder(f.id)).environmentObject(app)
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

/// بطاقة الدراسة: هدف اليوم والسلسلة، وتفتح الإحصاءات.
private struct StudyCard: View {
    @EnvironmentObject var app: AppController
    var body: some View {
        let today = app.stats[app.todayKey()] ?? 0
        let streak = app.studyStreak()
        let goal = formatReading(Int64(app.goalMinutes) * 60_000)
        Button { app.statsOpen = true } label: {
            HStack(spacing: 10) {
                GoalRing(size: 40, line: 4, track: Lib.line)
                VStack(alignment: .leading, spacing: 2) {
                    Text(L("اليوم \(formatReading(today))", "Today \(formatReading(today))")).font(Fonts.sans(16, .bold)).foregroundColor(Lib.text)
                    Text(streak > 0
                         ? L("سلسلة \(streak) \(streak == 1 ? "يوم" : "أيام")، الهدف \(goal)", "Streak \(streak) {1|day|days}, goal \(goal)")
                         : L("الهدف \(goal)", "Goal \(goal)"))
                        .font(Fonts.sans(11)).foregroundColor(Lib.muted)
                }
                Spacer(minLength: 0)
            }
            .padding(12)
            .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(Lib.study))
            .roundedBorder(Lib.line, radius: 18)
        }
        .buttonStyle(PressScale(scale: 0.97))
    }
}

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

private struct FilterRow: View {
    @EnvironmentObject var app: AppController
    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(LibraryFilter.allCases, id: \.self) { f in
                    ChoiceChip(label: filterTitle(f), selected: app.libraryFolder == nil && app.libraryFilter == f) {
                        app.libraryFolder = nil; app.libraryFilter = f
                    }
                }
                ForEach(app.folders, id: \.self) { f in
                    ChoiceChip(label: f, selected: app.libraryFolder == f) { app.libraryFolder = f; app.libraryFilter = .all }
                }
                ChoiceChip(label: "▤ " + L("كل البطاقات", "All cards"), selected: false) { app.openDeck = "*" }
            }
            .padding(.horizontal, 20).padding(.vertical, 6)
        }
    }
}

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
                PhIcon("ph_plus", .white, 18)
                Text(L("جديد", "New")).font(Fonts.sans(15, .bold)).foregroundColor(.white)
                PhIcon("ph_caret_down", .white, 14)
            }
            .padding(.horizontal, 18).frame(height: 46)
            .background(Capsule().fill(Lib.accent))
        }
    }
}

/// شريط وضع التحديد.
private struct SelectionBar: View {
    let count: Int
    let allSelected: Bool
    let onSelectAll: () -> Void
    let onShare: () -> Void
    let onFavorite: () -> Void
    let onMove: () -> Void
    let onDuplicate: () -> Void
    let onDelete: () -> Void
    let onDone: () -> Void

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 6) {
                Text(count == 0 ? L("اختر المستندات", "Choose documents") : L("\(count) محدد", "\(count) selected"))
                    .font(Fonts.sans(16, .bold)).foregroundColor(.white).padding(.trailing, 10)
                action(allSelected ? L("إلغاء تحديد الكل", "Deselect all") : L("تحديد الكل", "Select all"), true, onSelectAll)
                action(L("مشاركة أو حفظ", "Share or save"), count > 0, onShare)
                action(L("المفضلة", "Favorite"), count > 0, onFavorite)
                action(L("نقل إلى موضوع", "Move to topic"), count > 0, onMove)
                action(L("نسخ", "Duplicate"), count > 0, onDuplicate)
                action(L("حذف", "Delete"), count > 0, onDelete, danger: true)
                action(L("تم", "Done"), true, onDone, gold: true)
            }
            .padding(.horizontal, 14).padding(.vertical, 8)
        }
        .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(Palette.navy))
        .padding(.horizontal, 20).padding(.vertical, 14)
    }

    private func action(_ label: String, _ enabled: Bool, _ a: @escaping () -> Void, danger: Bool = false, gold: Bool = false) -> some View {
        Button(action: a) {
            Text(label).font(Fonts.sans(14, .medium))
                .foregroundColor(gold ? Color(hex: 0xFF1265DB) : !enabled ? .white.opacity(0.4) : danger ? Color(hex: 0xFFFF8A80) : .white)
                .padding(.horizontal, 14).padding(.vertical, 8)
                .background(RoundedRectangle(cornerRadius: 14).fill(gold ? Color.white : Color.white.opacity(enabled ? 0.12 : 0.05)))
        }
        .disabled(!enabled)
    }
}

// ---------------------------------------------------------------- متابعة القراءة

private struct ResumeRow: View {
    @EnvironmentObject var app: AppController
    @EnvironmentObject var drag: SubjectDrag
    let resume: DocEntry?
    let wide: Bool
    var body: some View {
        if resume == nil {
            // بدون «تابع من حيث توقفت» (كل المستندات): كل المواد بحجم صغير، وتلتف على أسطر
            FlowRow(spacing: 12, lineSpacing: 10) {
                ForEach(app.pageSorted(app.folders), id: \.self) { f in
                    tile(f)
                        .frame(width: (wide ? 150 : 120) * Fonts.base)
                        .modifier(SubjectReorder(subject: f, place: .tiles))
                }
            }
            .coordinateSpace(.named(SubjectDrag.Place.tiles))
            .overlay { DraggedSubject(place: .tiles) { tile($0).frame(width: (wide ? 150 : 120) * Fonts.base) } }
            .padding(.bottom, 4)
        } else {
            withResume
        }
    }

    private func tile(_ f: String) -> some View {
        FolderTile(name: f, count: app.countIn(f), selected: app.libraryFolder == f, sections: app.sectionsOf(f).count) {
            guard !drag.swallowTap else { return }
            app.libraryFolder = f
            app.libraryFilter = .all
        }
    }

    private var withResume: some View {
        WeightedRow(spacing: 18, weights: resume != nil && wide && !app.folders.isEmpty ? [1.25, 1] : [1]) {
            if let r = resume {
                ResumeCard(entry: r, wide: wide) { app.openDocument(r.id) }
            }
            if wide && !app.folders.isEmpty {
                WeightedRow(spacing: 8, weights: [1, 1, 1]) {
                    ForEach(Array(app.pageSorted(app.folders).prefix(3)), id: \.self) { f in
                        tile(f).modifier(SubjectReorder(subject: f, place: .recent))
                    }
                    ForEach(0..<max(0, 3 - app.folders.count), id: \.self) { _ in Color.clear.frame(height: 1) }
                }
                .coordinateSpace(.named(SubjectDrag.Place.recent))
                .overlay { DraggedSubject(place: .recent) { tile($0).frame(width: 130 * Fonts.base) } }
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
    /// عدد أقسام المادة (يُذكر تحتها).
    var sections = 0
    var pagesLeft: Int? = nil
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            VStack(spacing: 6) {
                FolderArt(section: section).aspectRatio(1.3, contentMode: .fit)
                Text(name).font(Fonts.sans(15, .bold)).foregroundColor(Lib.text).lineLimit(1)
                Text(subtitle).font(Fonts.sans(12)).foregroundColor(Lib.muted).lineLimit(1)
            }
            .padding(8)
            .background(RoundedRectangle(cornerRadius: 14).fill(selected ? Lib.accentSoft : Color.clear))
        }
        .buttonStyle(PressScale())
        .frame(maxWidth: .infinity)
    }

    private var subtitle: String {
        let docs = count == 0 ? (section ? L("فارغ", "empty") : L("فارغة، أضف ملفًا", "empty, add a PDF")) : docsCount(count)
        let extra: String
        switch sections {
        case 1: extra = L(" · قسم واحد", " · 1 section")
        case 2: extra = L(" · قسمان", " · 2 sections")
        case 3...: extra = L(" · \(sections) أقسام", " · \(sections) sections")
        default:
            if let p = pagesLeft, p > 0 { extra = L(" · \(p) صفحة متبقية", " · \(p) pages left") } else { extra = "" }
        }
        return docs + extra
    }
}

/// مجلد مسطّح بلونين: ظهر أغمق مع لسان، ووجه أزرق، وخط أبيض صغير. القسم: ظهر فاتح ووجه فاتح بإطار أزرق.
struct FolderArt: View {
    @Environment(\.colorScheme) private var scheme
    var section = false
    var body: some View {
        Canvas { ctx, size in
            let sx = size.width / 130, sy = size.height / 100
            func pt(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: x * sx, y: y * sy) }
            var back = Path()
            back.move(to: pt(8, 14))
            back.addQuadCurve(to: pt(14, 8), control: pt(8, 8))
            back.addLine(to: pt(44, 8))
            back.addQuadCurve(to: pt(50, 11), control: pt(48, 8))
            back.addLine(to: pt(55, 18))
            back.addLine(to: pt(116, 18))
            back.addQuadCurve(to: pt(122, 24), control: pt(122, 18))
            back.addLine(to: pt(122, 86))
            back.addQuadCurve(to: pt(116, 92), control: pt(122, 92))
            back.addLine(to: pt(14, 92))
            back.addQuadCurve(to: pt(8, 86), control: pt(8, 92))
            back.closeSubpath()
            let faceRect = CGRect(x: 8 * sx, y: 24 * sy, width: 114 * sx, height: 68 * sy)
            let face = Path(roundedRect: faceRect, cornerRadius: 6 * sx)
            let bar = Path(roundedRect: CGRect(x: 20 * sx, y: 72 * sy, width: 34 * sx, height: 6 * sy), cornerRadius: 3 * sy)
            let blue = Color(hex: 0xFF1265DB)
            if section {
                ctx.fill(back, with: .color(Color(hex: 0xFF5B8FE0)))
                ctx.fill(face, with: .color(scheme == .dark ? Color(hex: 0xFF12264A) : Color(hex: 0xFFE3EDFC)))
                ctx.stroke(Path(roundedRect: faceRect.insetBy(dx: 1, dy: 1), cornerRadius: 6 * sx), with: .color(blue), lineWidth: 2)
                ctx.fill(bar, with: .color(blue))
            } else {
                ctx.fill(back, with: .color(Color(hex: 0xFF0E52B4)))
                ctx.fill(face, with: .color(blue))
                ctx.fill(bar, with: .color(Color.white.opacity(0.85)))
            }
        }
    }
}

/// أيقونة مجلد صغيرة للشريط الجانبي (مثل رسم المجلد الكبير).
struct SmallFolderIcon: View {
    var section = false
    var size: CGFloat = 22
    var body: some View {
        FolderArt(section: section).frame(width: size, height: size * 0.8).frame(width: size, height: size)
    }
}

/// موعد الامتحان في زر صغير: «موعد الامتحان» قبل تحديده، و«الامتحان بعد … يومًا» بعده.
private struct ExamDateButton: View {
    @EnvironmentObject var app: AppController
    let subject: String
    let action: () -> Void
    var body: some View {
        let days = app.daysToExam(subject)
        Button(action: action) {
            HStack(spacing: 6) {
                PhIcon("ph_timer", days == nil ? Lib.text : Color(hex: 0xFFD9534F), 16)
                Text(days.map(examLabel) ?? L("موعد الامتحان", "Exam date"))
                    .font(Fonts.sans(14, days == nil ? .regular : .bold)).foregroundColor(Lib.text).lineLimit(1)
            }
            .padding(.horizontal, 14).padding(.vertical, 9)
            .overlay(Capsule().stroke(Lib.line, lineWidth: 1))
            .contentShape(Capsule())
        }
        .buttonStyle(PressScale())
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
                if selecting {
                    ZStack {
                        Circle().fill(selected ? Lib.strong : Color.white.opacity(0.9))
                        Circle().stroke(selected ? Lib.accent : Lib.line, lineWidth: 2)
                        if selected { PhIcon("ph_check", Lib.onStrong, 15).transition(.selectionMark) }
                    }
                    .frame(width: 26, height: 26).padding(8)
                    .transition(.selectionMark)
                }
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

private struct CardFramesKey: PreferenceKey {
    static var defaultValue: [String: CGRect] = [:]
    static func reduce(value: inout [String: CGRect], nextValue: () -> [String: CGRect]) { value.merge(nextValue()) { $1 } }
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
                CoverArt(spec: entry.coverSpec, title: compact ? nil : entry.name, fallback: fallback)
                if !entry.isMap && !locked && !entry.sticker.isEmpty { CoverStickersLayer(list: entry.coverSpec.allStickers, w: w) }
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
    @EnvironmentObject var drag: SubjectDrag
    let subject: String
    let sections: [String]
    let wide: Bool
    let onAdd: () -> Void
    let onRename: (String) -> Void
    let onMove: (String) -> Void
    @State private var deleting: String? = nil
    /// المجلد الذي قائمته مفتوحة (ضغط مطوّل دون سحب).
    @State private var menuPath: String? = nil

    private func tile(_ path: String) -> some View {
        FolderTile(name: leafOf(path), count: app.countIn(path), selected: app.libraryFolder == path,
                   section: true, pagesLeft: app.pagesLeft(path)) {
            guard !drag.swallowTap else { return }
            app.libraryFolder = path
            app.libraryFilter = .all
        }
    }

    private func menu(_ path: String) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            FolderMenuRow(icon: "ph_pencil", label: L("إعادة تسمية", "Rename")) { menuPath = nil; onRename(path) }
            FolderMenuRow(icon: "ph_folder", label: L("نقل المجلد إلى…", "Move folder to…")) { menuPath = nil; onMove(path) }
            MenuDivider()
            FolderMenuRow(icon: "ph_trash", label: L("حذف المجلد (تبقى المستندات)", "Delete folder (documents stay)"), danger: true) { menuPath = nil; deleting = path }
        }
        .padding(.vertical, 6)
        .frame(width: 300)
        .background(Lib.card)
    }

    var body: some View {
        let tileW: CGFloat = (wide ? 150 : 120) * Fonts.base
        VStack(alignment: .leading, spacing: 10) {
            Text(L("المجلدات", "Folders")).font(Fonts.display(22)).foregroundColor(Lib.text)
            ScrollViewReader { proxy in
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(alignment: .top, spacing: 10) {
                    ForEach(sections, id: \.self) { path in
                        tile(path)
                            .frame(width: tileW)
                            .modifier(SubjectReorder(subject: path, place: .inside) { menuPath = path })
                            .popover(isPresented: Binding(get: { menuPath == path }, set: { if !$0 { menuPath = nil } })) {
                                menu(path).presentationCompactAdaptation(.popover)
                            }
                    }
                    // «مجلد جديد» بإطار متقطع
                    Button(action: onAdd) {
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
            .scrollDisabled(drag.held != nil)
            .onAppear { drag.scrollTo[.inside] = { s in withAnimation(Motion.enter) { proxy.scrollTo(s) } } }
            }
            .coordinateSpace(.named(SubjectDrag.Place.inside))
            .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { drag.span[.inside] = $0 }
            .overlay { DraggedSubject(place: .inside) { tile($0).frame(width: tileW) } }
        }
        .padding(.bottom, 4)
        .alert(L("حذف مجلد «\(leafOf(deleting ?? ""))»؟", "Delete folder “\(leafOf(deleting ?? ""))”?"),
               isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } })) {
            Button(L("حذف المجلد", "Delete folder"), role: .destructive) {
                if let d = deleting { app.deleteFolderWithUndo(d) }
                deleting = nil
            }
            Button(L("إلغاء", "Cancel"), role: .cancel) { deleting = nil }
        } message: {
            let n = app.countIn(deleting ?? "")
            Text(n == 0 ? L("المجلد فارغ.", "The folder is empty.")
                 : L("لن تُحذف المستندات (\(n))، سترجع إلى «\(leafOf(subject))».", "Its \(n) documents won’t be deleted; they return to “\(leafOf(subject))”."))
        }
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
