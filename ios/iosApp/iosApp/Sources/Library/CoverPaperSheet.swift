import PhotosUI
import SwiftUI

/// مسودة الغلاف أثناء تعديله: لكل مصدر قيمه (التصميم، الصورة، الصفحة)، فالتنقل بين التبويبات
/// لا يضيّع ما اختير في غيرها (CoverDraft في أندرويد). spec يعطي الغلاف النهائي للمصدر المختار.
struct CoverDraft: Equatable {
    var kind: Int
    var style: Int
    var color: UInt32
    var image: String
    var imageStyle: Int
    var imageFlags: Int
    var pageImage: String
    var pageFlags: Int
    var page: Int
    var stickers: [CoverSticker]
    /// هل للغلاف بطاقة اسم رُتّبت الملصقات عليها، وما نزل تحتها (مكانه قبلها وبعدها) ليعود إن زالت.
    private var settledLabel: Bool
    private var parked: [UUID: (from: CoverSticker, to: CoverSticker)] = [:]

    static func == (a: CoverDraft, b: CoverDraft) -> Bool { a.kind == b.kind && a.page == b.page && a.spec == b.spec }

    init(_ s: CoverSpec) {
        kind = s.kind
        style = s.kind == Covers.kindDesign ? Covers.style(s.style).id : Covers.defaultStyle
        color = s.color != 0 ? s.color : Covers.colors[1]
        image = s.kind == Covers.kindImage ? s.image : ""
        imageStyle = s.kind == Covers.kindImage && Covers.imageStyles.contains(s.style) ? s.style : Covers.imageStyles[0]
        imageFlags = s.kind == Covers.kindImage ? s.flags : Covers.defaultFlags
        pageImage = s.kind == Covers.kindPage ? s.image : ""
        pageFlags = s.kind == Covers.kindPage ? s.flags : Covers.fSpine
        page = s.kind == Covers.kindPage ? s.page : 0
        stickers = s.allStickers
        settledLabel = s.labelled
    }

    /// بعد تغيير التصميم أو المصدر: الملصق الذي يغطي بطاقة الاسم ينزل تحتها، ويعود إن زالت البطاقة ولم يُحرَّك.
    mutating func settle() {
        let now = spec.labelled
        guard now != settledLabel else { return }
        settledLabel = now
        for i in stickers.indices {
            let s = stickers[i]
            var to = s
            if s == .auto(s.key, labelled: !now) {
                to = .auto(s.key, labelled: now)
                to.id = s.id
            } else if now {
                if s.frame.intersects(CoverSticker.label) { to = s.belowLabel }
            } else if let p = parked[s.id], p.to == s {
                to = p.from
            }
            if now && to != s { parked[s.id] = (s, to) }
            stickers[i] = to
        }
        if !now { parked = [:] }
    }

    /// يضيف ملصقًا في مكان فارغ؛ nil إن بلغ الحد.
    mutating func addSticker(_ key: String) -> UUID? {
        guard stickers.count < CoverSticker.limit else { return nil }
        let s = CoverSticker.free(key, among: stickers, labelled: spec.labelled)
        stickers.append(s)
        return s.id
    }

    var spec: CoverSpec {
        var s = base
        if s.kind != Covers.kindPage { s.setStickers(stickers) }
        return s
    }

    private var base: CoverSpec {
        if kind == Covers.kindImage && !image.isEmpty {
            return CoverSpec(style: imageStyle, color: color, kind: Covers.kindImage, image: image, flags: imageFlags, page: 0)
        }
        if kind == Covers.kindPage && !pageImage.isEmpty {
            return CoverSpec(style: style, color: color, kind: Covers.kindPage, image: pageImage, flags: pageFlags, page: page)
        }
        return CoverSpec(style: style, color: color)
    }

    /// وصف قصير للمصدر (في القائمة الجانبية).
    var label: String {
        switch spec.kind {
        case Covers.kindImage: return L("صورة", "Image")
        case Covers.kindPage: return L("الصفحة \(page + 1)", "Page \(page + 1)")
        default: return Covers.style(style).label()
        }
    }
}

/// «الغلاف والورق» لمستند موجود، و«ملاحظة جديدة»: نافذة واحدة بعمودين (NewNoteDialog في أندرويد).
/// الجانب: المعاينة، الاسم، صفّا الغلاف والورق، وزر الحفظ/الإنشاء. المحتوى: محرر الغلاف أو الورق.
struct CoverPaperSheet: View {
    @EnvironmentObject var app: AppController
    /// مستند موجود؛ nil = ملاحظة جديدة.
    var entry: DocEntry? = nil
    /// ملاحظة جديدة: الورق والاسم والغلاف.
    var onCreate: ((PaperChoice, String, CoverSpec) -> Void)? = nil

    @State private var draft = CoverDraft(CoverSpec(style: Covers.defaultStyle, color: Covers.colors[1]))
    @State private var choice = Templates.defaultChoice()
    @State private var name = ""
    @State private var page = 0 // 0 الغلاف، 1 الورق
    @State private var makeDefault = false
    @State private var custom: Color = .white
    @State private var ready = false
    @State private var confirmed = false
    /// صور صُنعت في هذه النافذة: ما لم يُستعمل منها يُحذف عند الإغلاق.
    @State private var created: Set<String> = []
    @State private var imagePick: PhotosPickerItem? = nil
    @State private var stickerPick: PhotosPickerItem? = nil
    /// مجموعة الملصقات المعروضة
    @State private var stickerTab = "medical"
    @ObservedObject private var stickerPrefs = StickerPrefs.shared
    /// ترتيب الاستخدام لحظة فتح النافذة
    @State private var stickerOrder = StickerPrefs.shared.recent
    @State private var busy = false
    /// الملصق المحدد على المعاينة.
    @State private var selected: UUID? = nil
    @Environment(\.dismiss) private var dismiss

    private var isNew: Bool { entry == nil }
    /// غلاف الصفحة بلا ملصقات، والخريطة عليها أيقونتها.
    private var canStick: Bool { draft.kind != Covers.kindPage && !(entry?.isMap ?? false) }
    private var showPage: Bool { entry.map { !$0.isMap && $0.pageCount > 0 } ?? false }
    private var ratio: CGFloat { let p = choice.points; return p.width / max(1, p.height) }

    var body: some View {
        HStack(spacing: 0) {
            sidebar
            Rectangle().fill(Palette.divider).frame(width: 1)
            content
        }
        .background(Palette.background)
        .environment(\.layoutDirection, .leftToRight)
        .onAppear(perform: start)
        .onDisappear(perform: cleanup)
        .overlay { UndoBarHost(inDialog: true) }
        .onChange(of: draft.spec.labelled) { _, _ in withAnimation(Motion.enter) { draft.settle() } }
        .onChange(of: imagePick) { _, item in load(item) { img in
            guard let n = CoverFiles.saveImage(img) else { return false }
            created.insert(n)
            draft.image = n
            draft.kind = Covers.kindImage
            return true
        } }
        .onChange(of: stickerPick) { _, item in load(item) { img in
            guard let key = CoverFiles.saveSticker(img) else { return false }
            created.insert(String(key.dropFirst(CoverFiles.stickerImg.count)))
            selected = draft.addSticker(key)
            return true
        } }
    }

    private func start() {
        guard !ready else { return }
        ready = true
        if let e = entry {
            draft = CoverDraft(e.coverSpec)
            choice = Templates.choiceFor(e.id)
            name = e.name
        } else {
            name = L("ملاحظة جديدة", "New note")
        }
        custom = Color(hex: choice.color)
        stickerTab = draft.stickers.compactMap { StickerArt.group(of: $0.key) }.first ?? "medical"
    }

    private func cleanup() {
        let keep = confirmed ? draft.spec : (entry?.coverSpec ?? CoverSpec())
        let used = keep.stickerFiles
        for n in created where n != keep.image && !used.contains(n) { CoverFiles.dropIfUnused(n) }
        created = []
    }

    private func confirm() {
        if makeDefault { Templates.saveDefault(choice) }
        confirmed = true
        let spec = draft.spec
        if let e = entry {
            app.setCover(e.id, spec)
            app.setPaper(e.id, choice)
            let n = name.trimmingCharacters(in: .whitespaces)
            if !n.isEmpty && n != e.name { app.rename(e.id, n) }
            dismiss()
        } else {
            dismiss()
            onCreate?(choice, name, spec)
        }
    }

    private func load(_ item: PhotosPickerItem?, _ use: @escaping (UIImage) -> Bool) {
        guard let item else { return }
        busy = true
        Task {
            let data = try? await item.loadTransferable(type: Data.self)
            await MainActor.run {
                busy = false
                imagePick = nil
                stickerPick = nil
                guard let d = data, let img = UIImage(data: d), use(img) else {
                    app.say(.error, L("تعذّر فتح الصورة", "Couldn’t open the image"))
                    return
                }
            }
        }
    }

    // ---------------------------------------------------------------- القائمة الجانبية

    private var previewEntry: DocEntry {
        var e = entry ?? DocEntry(id: "", name: name, addedAt: 0, isNote: true)
        e.apply(draft.spec)
        e.name = name
        e.locked = false
        return e
    }

    private var sidebar: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(isNew ? L("ملاحظة جديدة", "New note") : L("الغلاف والورق", "Cover & paper"))
                .font(Fonts.display(22)).foregroundColor(Palette.navyText)
                .padding(.leading, 8).padding(.bottom, 12)
            GeometryReader { g in
                NotebookCover(entry: previewEntry)
                    .overlay { if canStick { CoverStickerEditor(list: $draft.stickers, selected: $selected) } }
                    .frame(width: min(g.size.width * 0.97, g.size.height * 0.97 * Covers.aspect))
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
            .padding(10)
            .padding(.bottom, 18)
            .overlay(alignment: .bottom) {
                if canStick && !draft.stickers.isEmpty {
                    Text(L("اسحب الملصق لتحريكه", "Drag to move")).font(Fonts.sans(12)).foregroundColor(Palette.textSecondary)
                        .padding(.bottom, 10)
                }
            }
            .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(Palette.background))
            .roundedBorder(Palette.divider, radius: 16)
            OutlinedField(label: L("الاسم", "Name"), text: $name, autoFocus: false)
                .padding(.top, 12)
            VStack(spacing: 2) {
                navRow(0, L("الغلاف", "Cover"), draft.label) {
                    CoverArt(spec: draft.spec, title: nil).aspectRatio(Covers.aspect, contentMode: .fit).frame(width: 24)
                }
                navRow(1, L("الورق", "Paper"), Templates.labelOf(choice.kind) + " · " + Templates.sizeOf(choice.size).label) {
                    paper(choice.kind, width: ratio > 1 ? 30 : 21, selected: false)
                }
            }
            .padding(.top, 12)
            Button(action: confirm) {
                Text(isNew ? L("إنشاء", "Create") : L("حفظ", "Save"))
                    .font(Fonts.sans(15, .bold)).foregroundColor(.white)
                    .frame(maxWidth: .infinity).frame(height: 48)
                    .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Palette.navy))
            }
            .buttonStyle(PressScale())
            .padding(.top, 14)
        }
        .padding(.horizontal, 12).padding(.vertical, 16)
        .frame(width: 260)
        .frame(maxHeight: .infinity)
        .background(Palette.surface)
    }

    private func navRow<T: View>(_ p: Int, _ title: String, _ value: String, @ViewBuilder thumb: () -> T) -> some View {
        let on = page == p
        return Button { withAnimation(Motion.enter) { page = p } } label: {
            HStack(spacing: 10) {
                thumb().frame(width: 34, height: 34)
                VStack(alignment: .leading, spacing: 1) {
                    Text(title).font(Fonts.sans(14, .bold)).foregroundColor(on ? Palette.navyText : Palette.textPrimary)
                    Text(value).font(Fonts.sans(12)).foregroundColor(Palette.textSecondary).lineLimit(1)
                }
                Spacer(minLength: 0)
                if on { RoundedRectangle(cornerRadius: 2).fill(Palette.gold).frame(width: 3, height: 18) }
            }
            .padding(.horizontal, 10).padding(.vertical, 8)
            .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(on ? Palette.navySoft : .clear))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(title)
    }

    // ---------------------------------------------------------------- المحتوى

    private var content: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                Text(page == 0 ? L("الغلاف", "Cover") : L("الورق", "Paper"))
                    .font(Fonts.display(24)).foregroundColor(Palette.textPrimary)
                Spacer()
                CloseButton { dismiss() }
            }
            .padding(.leading, 24).padding(.trailing, 14).padding(.top, 14)
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    if page == 0 { coverEditor } else { paperEditor }
                }
                .padding(.horizontal, 24).padding(.bottom, 28)
                .frame(maxWidth: .infinity, alignment: .leading)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private func groupLabel(_ t: String) -> some View {
        Text(I18n.english ? t.uppercased() : t).font(Fonts.sans(12, .bold)).foregroundColor(Palette.goldDeep)
            .padding(.leading, 4).padding(.top, 16).padding(.bottom, 6)
    }

    private func group<C: View>(@ViewBuilder _ c: () -> C) -> some View {
        VStack(alignment: .leading, spacing: 0) { c() }
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(Palette.surface))
            .roundedBorder(Palette.divider, radius: 16)
    }

    private func chip(_ label: String, _ selected: Bool, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(label).font(Fonts.sans(14, .medium)).foregroundColor(selected ? .white : Palette.textPrimary)
                .lineLimit(1).fixedSize()
                .padding(.horizontal, 14).padding(.vertical, 8)
                .background(Capsule().fill(selected ? Palette.gold : Palette.navySoft))
        }
        .buttonStyle(PressScale())
    }

    // ---------- الغلاف

    @ViewBuilder private var coverEditor: some View {
        sourceTabs.padding(.top, 10).padding(.bottom, 4)
        switch draft.kind {
        case Covers.kindImage: imageSection
        case Covers.kindPage: pageSection
        default: designSection
        }
        if canStick { stickerSection }
    }

    private var sourceTabs: some View {
        var items: [(Int, String)] = [(Covers.kindDesign, L("تصميم", "Design")), (Covers.kindImage, L("صورة", "Image"))]
        if showPage { items.append((Covers.kindPage, L("الصفحة الأولى", "First page"))) }
        return HStack(spacing: 4) {
            ForEach(items, id: \.0) { item in
                let k = item.0, label = item.1
                let sel = draft.kind == k
                Button { selectKind(k) } label: {
                    Text(label).font(Fonts.sans(14, .semibold)).foregroundColor(sel ? .white : Palette.textSecondary)
                        .padding(.horizontal, 16).padding(.vertical, 8)
                        .background(RoundedRectangle(cornerRadius: 9, style: .continuous).fill(sel ? Palette.navy : .clear))
                }
                .buttonStyle(.plain)
            }
        }
        .padding(4)
        .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Palette.surface))
        .roundedBorder(Palette.divider, radius: 12)
    }

    private func selectKind(_ k: Int) {
        draft.kind = k
        if k == Covers.kindPage && draft.pageImage.isEmpty { renderPage(max(0, draft.page)) }
    }

    private var designSection: some View {
        VStack(alignment: .leading, spacing: 0) {
            groupLabel(L("اللون", "Colour"))
            group {
                VStack(spacing: 0) {
                    ForEach(0..<((Covers.colors.count + 7) / 8), id: \.self) { r in
                        HStack(spacing: 0) {
                            ForEach(Array(Covers.colors[(r * 8)..<min(Covers.colors.count, r * 8 + 8)]), id: \.self) { c in
                                colorDot(c).frame(maxWidth: .infinity)
                            }
                        }
                        .padding(.vertical, 6)
                    }
                }
                .padding(.horizontal, 16).padding(.vertical, 8)
            }
            groupLabel(L("التصميم", "Design"))
            group {
                LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: 6), spacing: 6) {
                    ForEach(Covers.styles) { st in designTile(st) }
                }
                .padding(12)
            }
        }
    }

    private func colorDot(_ c: UInt32) -> some View {
        let sel = c == draft.color
        return Button { draft.color = c } label: {
            Circle().fill(Color(hex: c))
                .padding(sel ? 4 : 0)
                .overlay(Circle().stroke(sel ? Palette.gold : .clear, lineWidth: 2))
                .frame(width: 34, height: 34)
        }
        .buttonStyle(.plain)
    }

    private func designTile(_ st: Covers.Style) -> some View {
        let sel = st.id == draft.style
        return Button { draft.style = st.id } label: {
            VStack(spacing: 8) {
                CoverArt(spec: CoverSpec(style: st.id, color: draft.color), title: nil)
                    .aspectRatio(Covers.aspect, contentMode: .fit)
                Text(st.label()).font(Fonts.sans(13, sel ? .bold : .regular))
                    .foregroundColor(sel ? Palette.goldDeep : Palette.textPrimary).lineLimit(1)
            }
            .padding(10)
            .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(sel ? Palette.goldSoft : .clear))
            .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).stroke(sel ? Palette.gold : .clear, lineWidth: 2))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(st.label())
    }

    @ViewBuilder private var imageSection: some View {
        groupLabel(L("الصورة", "Image"))
        if draft.image.isEmpty {
            group {
                PhotosPicker(selection: $imagePick, matching: .images) {
                    HStack(spacing: 18) {
                        ZStack {
                            RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Palette.navySoft)
                            if busy { ProgressView() } else {
                                Text("+").font(Fonts.sans(26, .bold)).foregroundColor(Palette.goldDeep)
                            }
                        }
                        .aspectRatio(Covers.aspect, contentMode: .fit).frame(width: 64)
                        VStack(alignment: .leading, spacing: 4) {
                            Text(L("اختر صورة", "Choose an image")).font(Fonts.sans(16, .bold)).foregroundColor(Palette.textPrimary)
                            Text(L("تملأ الصورة الغلاف، والكعب والعنوان فوقها", "The image fills the cover; the spine and title sit on top"))
                                .font(Fonts.sans(13)).foregroundColor(Palette.textSecondary)
                        }
                        Spacer(minLength: 0)
                    }
                    .padding(18)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
        } else {
            group {
                HStack(alignment: .center, spacing: 20) {
                    CoverArt(spec: draft.spec, title: nil).aspectRatio(Covers.aspect, contentMode: .fit).frame(width: 96)
                    VStack(alignment: .leading, spacing: 4) {
                        Text(L("صورة الغلاف", "Cover image")).font(Fonts.sans(16, .bold)).foregroundColor(Palette.textPrimary)
                        Text(L("تملأ الصورة الغلاف، والكعب والعنوان فوقها.", "The image fills the cover; the spine and title sit on top."))
                            .font(Fonts.sans(13)).foregroundColor(Palette.textSecondary)
                        HStack(spacing: 8) {
                            PhotosPicker(selection: $imagePick, matching: .images) {
                                Text(L("تغيير الصورة", "Change image")).font(Fonts.sans(14, .medium)).foregroundColor(.white)
                                    .padding(.horizontal, 14).padding(.vertical, 8)
                                    .background(Capsule().fill(Palette.gold))
                            }
                            chip(L("إزالة", "Remove"), false) { draft.image = "" }
                        }
                        .padding(.top, 8)
                    }
                    Spacer(minLength: 0)
                    VStack(spacing: 4) {
                        flagToggle(L("إظهار العنوان", "Show title"), Covers.fTitle, image: true)
                        flagToggle(L("تعتيم خلف العنوان", "Darken behind title"), Covers.fDarken, image: true)
                    }
                    .frame(width: 210)
                }
                .padding(18)
            }
            groupLabel(L("الزخرفة", "Style"))
            group {
                HStack(spacing: 10) {
                    let spine = draft.imageFlags & Covers.fSpine != 0
                    let plain = Covers.imageStyles[0]
                    chip(L("سادة", "Plain"), draft.imageStyle == plain && !spine) {
                        draft.imageStyle = plain; draft.imageFlags &= ~Covers.fSpine
                    }
                    chip(L("كعب", "Spine"), draft.imageStyle == plain && spine) {
                        draft.imageStyle = plain; draft.imageFlags |= Covers.fSpine
                    }
                    ForEach(Array(Covers.imageStyles.dropFirst()), id: \.self) { id in
                        chip(Covers.style(id).label(), draft.imageStyle == id) {
                            draft.imageStyle = id; draft.imageFlags &= ~Covers.fSpine
                        }
                    }
                    Spacer(minLength: 0)
                }
                .padding(.horizontal, 18).padding(.vertical, 14)
            }
        }
    }

    private func flagToggle(_ t: String, _ f: Int, image: Bool) -> some View {
        Toggle(isOn: Binding(get: { (image ? draft.imageFlags : draft.pageFlags) & f != 0 },
                             set: { on in
                                 if image { if on { draft.imageFlags |= f } else { draft.imageFlags &= ~f } }
                                 else { if on { draft.pageFlags |= f } else { draft.pageFlags &= ~f } }
                             })) {
            Text(t).font(Fonts.sans(14)).foregroundColor(Palette.textPrimary)
        }
        .tint(Palette.gold)
    }

    @ViewBuilder private var pageSection: some View {
        let pages = max(1, entry?.pageCount ?? 1)
        groupLabel(L("الصفحة", "Page"))
        group {
            HStack(spacing: 20) {
                ZStack {
                    if !draft.pageImage.isEmpty {
                        CoverArt(spec: draft.spec, title: nil).aspectRatio(Covers.aspect, contentMode: .fit)
                    }
                    if busy { ProgressView() }
                }
                .frame(width: 96)
                VStack(alignment: .leading, spacing: 4) {
                    Text(L("صفحة من المستند", "A page of the document")).font(Fonts.sans(16, .bold)).foregroundColor(Palette.textPrimary)
                    Text(L("تظهر الصفحة المختارة على غلاف الدفتر في المكتبة.", "The chosen page shows on the notebook cover in the library."))
                        .font(Fonts.sans(13)).foregroundColor(Palette.textSecondary)
                    HStack(spacing: 8) {
                        chip("−", false) { if draft.page > 0 && !busy { renderPage(draft.page - 1) } }
                        Text(L("\(draft.page + 1) من \(pages)", "\(draft.page + 1) of \(pages)"))
                            .font(Fonts.sans(15)).foregroundColor(Palette.textPrimary).frame(minWidth: 64)
                        chip("+", false) { if draft.page < pages - 1 && !busy { renderPage(draft.page + 1) } }
                        if draft.page != 0 { chip(L("الأولى", "First"), false) { if !busy { renderPage(0) } } }
                    }
                    .padding(.top, 8)
                }
                Spacer(minLength: 0)
            }
            .padding(18)
        }
        groupLabel(L("الملاءمة والكعب", "Fit & spine"))
        group {
            VStack(alignment: .leading, spacing: 10) {
                HStack(spacing: 10) {
                    Text(L("الملاءمة:", "Fit:")).font(Fonts.sans(14)).foregroundColor(Palette.textSecondary).frame(minWidth: 70, alignment: .leading)
                    chip(L("تملأ الغلاف", "Fill cover"), draft.pageFlags & Covers.fWhole == 0) { draft.pageFlags &= ~Covers.fWhole }
                    chip(L("الصفحة كاملة", "Whole page"), draft.pageFlags & Covers.fWhole != 0) { draft.pageFlags |= Covers.fWhole }
                }
                HStack(spacing: 10) {
                    Text(L("الكعب:", "Spine:")).font(Fonts.sans(14)).foregroundColor(Palette.textSecondary).frame(minWidth: 70, alignment: .leading)
                    chip(L("إظهار", "Show"), draft.pageFlags & Covers.fSpine != 0) { draft.pageFlags |= Covers.fSpine }
                    chip(L("إخفاء", "Hide"), draft.pageFlags & Covers.fSpine == 0) { draft.pageFlags &= ~Covers.fSpine }
                }
            }
            .padding(.horizontal, 18).padding(.vertical, 14)
        }
    }

    private func renderPage(_ index: Int) {
        guard let e = entry else { return }
        busy = true
        let id = e.id
        DispatchQueue.global(qos: .userInitiated).async {
            let n = CoverFiles.savePage(id, index)
            DispatchQueue.main.async {
                busy = false
                guard let n else { app.say(.error, L("تعذر قراءة الصفحة", "Could not read the page")); return }
                created.insert(n)
                draft.pageImage = n
                draft.page = index
            }
        }
    }

    private var stickerSection: some View {
        let n = draft.stickers.count, full = n >= CoverSticker.limit
        return VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .bottom) {
                groupLabel(L("الملصقات", "Stickers") + (full ? " · \(n)/\(n)" : n > 0 ? " · \(n)" : ""))
                Spacer()
                if n > 0 {
                    Button { withAnimation(Motion.enter) { draft.stickers = []; selected = nil } } label: {
                        Text(L("إزالة الكل", "Remove all")).font(Fonts.sans(12, .bold)).foregroundColor(Palette.goldDeep)
                            .padding(.leading, 12).padding(.trailing, 4).padding(.top, 16).padding(.bottom, 6)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            }
            let groups = stickerPrefs.visible(StickerArt.groups, order: stickerOrder)
            let shown = groups.first { $0.id == stickerTab } ?? groups.first
            StickerTabs(tabs: groups, selection: Binding(get: { shown?.id ?? "" }, set: { stickerTab = $0 })).padding(.bottom, 8)
            group {
                let count = Dictionary(draft.stickers.map { ($0.key, 1) }, uniquingKeysWith: +)
                let own = count.keys.filter { $0.hasPrefix(CoverFiles.stickerImg) }.sorted()
                LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 6), count: 8), spacing: 6) {
                    PhotosPicker(selection: $stickerPick, matching: .images) {
                        VStack(spacing: 0) {
                            Text("+").font(Fonts.sans(20, .bold)).foregroundColor(Palette.goldDeep)
                            Text(L("من صورة", "Image")).font(Fonts.sans(11)).foregroundColor(Palette.goldDeep).lineLimit(1)
                        }
                        .frame(maxWidth: .infinity).frame(height: 62)
                        .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Palette.navySoft))
                    }
                    .buttonStyle(.plain)
                    // بلغ الحد: تُحذف واحدة من الغلاف أولًا
                    .disabled(full)
                    ForEach(own + (shown?.keys ?? []), id: \.self) { stickerTile($0, count[$0] ?? 0, full) }
                }
                .padding(12)
                .opacity(full ? 0.5 : 1)
            }
            HStack(spacing: 12) {
                Text(L("اضغط مطوّلًا على ملصق لحذفه", "Long-press a sticker to delete it")).font(Fonts.sans(12)).foregroundColor(Palette.textSecondary)
                Spacer(minLength: 0)
                RestoreStickersButton()
            }
            .padding(.horizontal, 4).padding(.top, 6).frame(minHeight: 36)
        }
    }

    /// كل ضغطة تضيف نسخة إلى الغلاف، والرقم عدد نسخه.
    private func stickerTile(_ st: String, _ n: Int, _ full: Bool) -> some View {
        Button {
            withAnimation(Motion.enter) { selected = draft.addSticker(st) }
            StickerPrefs.shared.use(st)
        } label: {
            StickerIcon(key: st, size: 34)
                .frame(maxWidth: .infinity).frame(height: 62)
                .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(n > 0 ? Palette.goldSoft : .clear))
                .overlay(RoundedRectangle(cornerRadius: 10, style: .continuous).stroke(n > 0 ? Palette.gold : .clear, lineWidth: 2))
                .overlay(alignment: .topTrailing) {
                    if n > 0 {
                        Text("\(n)").font(Fonts.sans(11, .bold)).foregroundColor(.white)
                            .frame(minWidth: 18, minHeight: 18).background(Capsule().fill(Palette.gold)).padding(4)
                    }
                }
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(full)
        .accessibilityIdentifier("sticker-tile-" + st)
        .accessibilityValue("\(n)")
        .contextMenu {
            Button(role: .destructive) { deleteSticker(st) } label: { Label(L("حذف", "Delete"), systemImage: "trash") }
        }
    }

    /// الجاهز يُحذف من القوائم. وصورة المستخدم لا مكان لها إلا هذا الغلاف، فتُزال نسخها منه.
    private func deleteSticker(_ st: String) {
        guard st.hasPrefix(CoverFiles.stickerImg) else { StickerPrefs.shared.deleteWithUndo(st); return }
        let before = draft.stickers
        withAnimation(Motion.enter) { draft.stickers.removeAll { $0.key == st }; selected = nil }
        UndoBar.shared.show(L("حُذف الملصق", "Sticker deleted"), L("يمكنك التراجع خلال 10 ثوانٍ", "You can undo it for 10 seconds"),
                            onUndo: { draft.stickers = before })
    }

    // ---------- الورق

    @ViewBuilder private var paperEditor: some View {
        Text(isNew ? L("مقاس الصفحات ولونها وقالبها", "Page size, colour and template")
                   : L("القالب الافتراضي للصفحات الجديدة في هذا المستند", "Default template for new pages in this document"))
            .font(Fonts.sans(13)).foregroundColor(Palette.textSecondary).padding(.top, 2).padding(.bottom, 6)
        groupLabel(L("الصفحة", "Page"))
        group {
            HStack(spacing: 10) {
                sizeMenu
                HStack(spacing: 0) {
                    orientation(portrait: true)
                    orientation(portrait: false)
                }
                .background(RoundedRectangle(cornerRadius: 12).fill(CardBg))
                .clipShape(RoundedRectangle(cornerRadius: 12))
                .overlay(RoundedRectangle(cornerRadius: 12).stroke(Palette.divider, lineWidth: 1))
                paperColors
            }
            .padding(.horizontal, 14).padding(.vertical, 12)
            Rectangle().fill(Palette.divider).frame(height: 1)
            Button { makeDefault.toggle() } label: {
                HStack(spacing: 10) {
                    Image(systemName: makeDefault ? "checkmark.square.fill" : "square")
                        .font(.system(size: 20)).foregroundColor(makeDefault ? Palette.navy : Palette.textSecondary)
                    Text(L("اجعله القالب الافتراضي", "Make it the default")).font(Fonts.sans(14)).foregroundColor(Palette.textPrimary)
                    Spacer(minLength: 0)
                }
                .padding(.horizontal, 16).padding(.vertical, 12)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        }
        ForEach(Array(Templates.categories.enumerated()), id: \.offset) { _, cat in
            groupLabel(cat.title())
            group {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(alignment: .top, spacing: 8) {
                        ForEach(cat.kinds) { k in templateTile(k) }
                    }
                    .padding(12)
                }
            }
        }
    }

    private var sizeMenu: some View {
        Menu {
            ForEach(Templates.sizes) { sz in
                Button { choice.size = sz.id } label: {
                    if sz.id == choice.size { Label(sz.label, systemImage: "checkmark") } else { Text(sz.label) }
                }
            }
        } label: {
            Text(Templates.sizeOf(choice.size).label + "  ▾").font(Fonts.sans(14, .medium)).foregroundColor(Palette.textPrimary)
                .padding(.horizontal, 16).padding(.vertical, 9)
                .background(RoundedRectangle(cornerRadius: 18).fill(CardBg))
                .overlay(RoundedRectangle(cornerRadius: 18).stroke(Palette.divider, lineWidth: 1))
        }
    }

    private var paperColors: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 10) {
                ForEach(Templates.paperColors, id: \.0) { item in
                    let sel = item.0 == choice.color
                    Button { choice.color = item.0 } label: {
                        Circle().fill(Color(hex: item.0)).frame(width: 32, height: 32)
                            .overlay(Circle().stroke(sel ? Palette.gold : Palette.divider, lineWidth: sel ? 3 : 1))
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(item.1)
                }
                ColorPicker("", selection: $custom, supportsOpacity: false).labelsHidden().frame(width: 32, height: 32)
                    .onChange(of: custom) { _, c in
                        if ready && c.argb | 0xFF000000 != choice.color { choice.color = c.argb | 0xFF000000 }
                    }
            }
            .padding(.vertical, 4)
        }
    }

    private func templateTile(_ k: Templates.Kind) -> some View {
        let sel = k.id == choice.kind
        return Button { choice.kind = k.id } label: {
            VStack(spacing: 6) {
                paper(k.id, width: ratio > 1 ? 102 : min(102, 140 * ratio), selected: sel)
                    .frame(height: 146)
                Text(k.label()).font(Fonts.sans(13, sel ? .bold : .regular))
                    .foregroundColor(sel ? Palette.goldDeep : Palette.textPrimary).lineLimit(1)
            }
            .frame(width: 102)
            .padding(8)
            .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(sel ? Palette.goldSoft : .clear))
            .contentShape(Rectangle())
        }
        .buttonStyle(PressScale())
    }

    /// صورة الورقة بقالبها ولونها ونسبتها.
    private func paper(_ kind: String, width: CGFloat, selected: Bool) -> some View {
        let r = min(max(ratio, 0.4), 2.5)
        let h = width / r
        return Image(uiImage: Templates.preview(kind: kind, bg: choice.color, size: CGSize(width: 260, height: 260 / r)))
            .resizable()
            .frame(width: width, height: h)
            .background(Color(hex: choice.color))
            .clipShape(RoundedRectangle(cornerRadius: width < 40 ? 3 : 6))
            .overlay(RoundedRectangle(cornerRadius: width < 40 ? 3 : 6).stroke(selected ? Palette.gold : Palette.divider, lineWidth: selected ? 3 : 1))
            .shadow(color: .black.opacity(selected ? 0.16 : 0.08), radius: selected ? 6 : 2, y: 2)
    }

    private func orientation(portrait: Bool) -> some View {
        let sel = portrait != choice.landscape
        return Button { choice.landscape = !portrait } label: {
            RoundedRectangle(cornerRadius: 3).stroke(sel ? Palette.navy : Palette.textSecondary, lineWidth: 2)
                .frame(width: portrait ? 14 : 22, height: portrait ? 20 : 14)
                .frame(width: 46, height: 40)
                .background(sel ? Palette.navySoft : Color.clear)
        }
        .buttonStyle(.plain)
    }
}
