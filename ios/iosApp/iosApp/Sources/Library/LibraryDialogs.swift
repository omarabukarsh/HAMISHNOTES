import PhotosUI
import SwiftUI
import VisionKit
import PDFKit

/// غلاف النوافذ: خلفية عاجية، عنوان، وزر إغلاق.
struct SheetScaffold<Content: View>: View {
    let title: String
    @ViewBuilder let content: () -> Content
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                Text(title).font(Fonts.display(20)).foregroundColor(Palette.navy)
                Spacer()
                CloseButton { dismiss() }
            }
            .padding(.horizontal, 22).padding(.top, 20).padding(.bottom, 12)
            content()
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .background(Palette.ivory.ignoresSafeArea())
    }
}

/// اسم واحد (إعادة تسمية، مادة جديدة): نافذة حوار مثل NameDialog في أندرويد.
struct NameSheet: View {
    let title: String
    let initial: String
    let onSave: (String) -> Void
    @State private var name = ""
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let ok = !name.trimmingCharacters(in: .whitespaces).isEmpty
        AlertDialogCard(title: title, width: 360) {
            OutlinedField(label: L("الاسم", "Name"), text: $name)
                .onSubmit { if ok { onSave(name); dismiss() } }
        } buttons: {
            DialogButton(label: L("إلغاء", "Cancel")) { dismiss() }
            DialogButton(label: L("حفظ", "Save"), enabled: ok) { onSave(name); dismiss() }
        }
        .onAppear { name = initial }
    }
}

/// نقل مستند أو أكثر إلى مادة أو مجلد (بحث وشجرة بالأعداد)، أو إزالتها من مادتها.
struct MoveToFolderSheet: View {
    @EnvironmentObject var app: AppController
    let entries: [DocEntry]
    let onDone: () -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let one = entries.count == 1 ? entries.first : nil
        let cur: String? = Set(entries.map { $0.folder }).count == 1 ? entries.first?.folder : nil
        SheetScaffold(title: one != nil ? L("نقل «\(one!.name)»", "Move “\(one!.name)”")
                      : L("نقل \(AppController.docsAr(entries.count))", "Move \(entries.count) documents")) {
            FolderPickerList(current: cur, noneLabel: L("بدون مادة", "No subject"), noneIcon: "ph_close",
                             hint: L("اختر مادة أو مجلدًا", "Choose a subject or a folder")) { f in
                app.moveDocs(entries.map { $0.id }, f)
                onDone()
                dismiss()
            }
        }
        .presentationDetents([.medium, .large])
    }
}

/// نقل مجلد بكل ما فيه إلى داخل مجلد آخر، أو جعله مادة مستقلة.
struct MoveFolderSheet: View {
    @EnvironmentObject var app: AppController
    let path: String
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        SheetScaffold(title: L("نقل «\(leafOf(path))» إلى…", "Move “\(leafOf(path))” to…")) {
            FolderPickerList(current: parentOf(path), noneLabel: L("مادة مستقلة", "Its own subject"), noneIcon: "ph_folder",
                             hint: L("اختر المجلد الذي سيوضع بداخله", "Choose the folder to put it in"),
                             allowCreate: false, disabled: { !app.canMoveFolder(path, $0) }) { f in
                app.moveFolder(path, f)
                dismiss()
            }
        }
        .presentationDetents([.medium, .large])
    }
}

/// قائمة اختيار مجلد: بحث، ثم «بدون مادة»، ثم شجرة المواد والمجلدات بأعدادها وعلامة على الحالي،
/// ومن البحث: إنشاء مادة جديدة بالاسم المكتوب.
struct FolderPickerList: View {
    @EnvironmentObject var app: AppController
    let current: String?
    let noneLabel: String
    var noneIcon = "ph_close"
    let hint: String
    var allowCreate = true
    var disabled: (String) -> Bool = { _ in false }
    let onPick: (String) -> Void
    @State private var query = ""

    /// المجلدات المطابقة للبحث مع ما فوقها (كي تبقى الشجرة مفهومة).
    static func filter(_ tree: [String], _ q: String) -> [String] {
        let t = q.trimmingCharacters(in: .whitespaces)
        guard !t.isEmpty else { return tree }
        let hits = tree.filter { leafOf($0).localizedCaseInsensitiveContains(t) }
        var keep = Set<String>()
        for h in hits {
            var p = h
            while !p.isEmpty { keep.insert(p); p = parentOf(p) }
        }
        return tree.filter { keep.contains($0) }
    }

    var body: some View {
        let tree = Self.filter(app.folderTree(), query)
        let typed = query.trimmingCharacters(in: .whitespaces).replacingOccurrences(of: "/", with: "-")
        VStack(alignment: .leading, spacing: 10) {
            Text(hint).font(Fonts.sans(13)).foregroundColor(Lib.muted).padding(.horizontal, 22)
            HStack(spacing: 8) {
                PhIcon("ph_search", Lib.muted, 18)
                TextField(L("ابحث أو اكتب اسم مادة جديدة", "Search or type a new subject"), text: $query)
                    .font(Fonts.sans(15)).foregroundColor(Lib.text)
                    .submitLabel(.done)
                    .onSubmit { if allowCreate, !typed.isEmpty, !app.folders.contains(typed) { onPick(typed) } }
                if !query.isEmpty {
                    Button { query = "" } label: { PhIcon("ph_close", Lib.muted, 14, L("مسح", "Clear")) }.buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 14).frame(height: 44)
            .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Lib.card))
            .roundedBorder(Lib.line, radius: 12)
            .padding(.horizontal, 22)
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 2) {
                    if allowCreate, !typed.isEmpty, !app.folders.contains(typed) {
                        row(icon: "ph_plus", label: L("مادة جديدة «\(typed)»", "New subject “\(typed)”"), depth: 0, count: nil,
                            selected: false, accent: true) { onPick(typed) }
                    }
                    if query.isEmpty {
                        row(icon: noneIcon, label: noneLabel, depth: 0, count: nil, selected: current == "") { onPick("") }
                            .disabled(disabled(""))
                            .opacity(disabled("") ? 0.4 : 1)
                    }
                    ForEach(tree, id: \.self) { path in
                        let off = disabled(path)
                        row(icon: "ph_folder", label: leafOf(path), depth: depthOf(path), count: app.countIn(path),
                            selected: current == path) { onPick(path) }
                            .disabled(off)
                            .opacity(off ? 0.4 : 1)
                    }
                    if tree.isEmpty && !query.isEmpty && !allowCreate {
                        Text(L("لا توجد مجلدات بهذا الاسم", "No folders with this name")).font(Fonts.sans(14)).foregroundColor(Lib.muted).padding(16)
                    }
                }
                .padding(.horizontal, 14).padding(.bottom, 20)
            }
        }
    }

    private func row(icon: String, label: String, depth: Int, count: Int?, selected: Bool, accent: Bool = false,
                     _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 10) {
                PhIcon(icon, accent ? Lib.accentDeep : (depth == 0 ? Lib.iconBlue : Lib.muted), 18)
                Text(label).font(Fonts.sans(15, depth == 0 || accent ? .bold : .regular))
                    .foregroundColor(accent ? Lib.accentDeep : Lib.text).lineLimit(1)
                Spacer(minLength: 8)
                if let c = count { Text("\(c)").font(Fonts.sans(13)).foregroundColor(Lib.muted).monospacedDigit() }
                if selected { PhIcon("ph_check", Lib.accentDeep, 16, L("الحالي", "Current")) }
            }
            .padding(.leading, 10 + CGFloat(min(depth, 6)) * 20).padding(.trailing, 10)
            .frame(height: 44)
            .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(selected ? Lib.accent.opacity(0.14) : .clear))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

/// غلاف الدفتر (مثل محرر الغلاف في أندرويد): المصدر تصميم أو صورة أو صفحة من الملف،
/// ثم التصميم واللون والملصق، أو خيارات الصورة والصفحة. المعاينة تتغير مباشرة.
struct CoverSheet: View {
    @EnvironmentObject var app: AppController
    let entry: DocEntry
    @State private var spec = CoverSpec()
    @State private var pick: PhotosPickerItem? = nil
    @State private var busy = false
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        SheetScaffold(title: L("الغلاف", "Cover")) {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    CoverArt(spec: spec, title: entry.name).frame(width: 150).frame(maxWidth: .infinity)
                        .overlay { if busy { ProgressView() } }
                    Segmented(options: [L("تصميم", "Design"), L("صورة", "Image"), L("صفحة من الملف", "Page from file")],
                              selected: spec.kind) { k in setKind(k) }
                        .frame(maxWidth: .infinity)
                    switch spec.kind {
                    case Covers.kindImage: imageOptions
                    case Covers.kindPage: pageOptions
                    default: designOptions
                    }
                    HStack {
                        Spacer()
                        NavyButton(label: L("إلغاء", "Cancel"), filled: false) { dismiss() }
                        NavyButton(label: L("حفظ", "Save")) { app.setCover(entry.id, spec); dismiss() }
                    }
                    .padding(.top, 8)
                }
                .padding(.horizontal, 22).padding(.bottom, 22)
            }
        }
        .onAppear {
            spec = entry.coverSpec
            if spec.color == 0 { spec.color = Covers.colors[1] }
        }
        .onChange(of: pick) { _, item in
            guard let item else { return }
            busy = true
            Task {
                let data = try? await item.loadTransferable(type: Data.self)
                await MainActor.run {
                    busy = false
                    pick = nil
                    if let d = data, let img = UIImage(data: d), let name = CoverFiles.saveImage(img) {
                        spec.kind = Covers.kindImage
                        spec.image = name
                        if !Covers.imageStyles.contains(spec.style) { spec.style = Covers.defaultStyle }
                    } else {
                        app.say(.error, L("تعذّر فتح الصورة", "Couldn’t open the image"))
                    }
                }
            }
        }
    }

    private func setKind(_ k: Int) {
        switch k {
        case Covers.kindPage:
            spec.kind = k
            spec.image = CoverFiles.savePage(entry.id, spec.page) ?? ""
            spec.flags |= Covers.fWhole
        case Covers.kindImage:
            spec.kind = k
            if !Covers.imageStyles.contains(spec.style) { spec.style = Covers.defaultStyle }
            // بلا صورة بعد: يفتح الاختيار عند الضغط على «اختيار صورة»
            if !spec.image.hasPrefix("img-") { spec.image = "" }
        default:
            spec.kind = Covers.kindDesign
        }
    }

    private func label(_ t: String) -> some View {
        Text(t).font(Fonts.sans(13)).foregroundColor(Palette.textSecondary).padding(.top, 4)
    }

    @ViewBuilder private var designOptions: some View {
        label(L("التصميم", "Design"))
        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 10), count: 5), spacing: 10) {
            ForEach(Covers.styles) { st in
                Button { spec.style = st.id } label: {
                    VStack(spacing: 4) {
                        CoverArt(spec: CoverSpec(style: st.id, color: spec.color), title: nil)
                        Text(st.label()).font(Fonts.sans(11)).foregroundColor(Lib.text).lineLimit(1)
                    }
                    .padding(6)
                    .background(RoundedRectangle(cornerRadius: 12).fill(Covers.style(spec.style).id == st.id ? Lib.accentSoft : .clear))
                }
                .buttonStyle(.plain)
                .accessibilityLabel(st.label())
            }
        }
        colorRow
        stickerGrid
    }

    private var colorRow: some View {
        VStack(alignment: .leading, spacing: 8) {
            label(L("اللون", "Color"))
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 6), count: 8), spacing: 6) {
                ForEach(Covers.colors, id: \.self) { c in
                    Button { spec.color = c } label: {
                        Circle().fill(Color(hex: c)).aspectRatio(1, contentMode: .fit)
                            .overlay(Circle().stroke(Lib.accent, lineWidth: c == spec.color ? 3 : 0).padding(-3))
                            .padding(3)
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }

    private var stickerGrid: some View {
        VStack(alignment: .leading, spacing: 8) {
            label(L("الملصق", "Sticker"))
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 4), count: 7), spacing: 4) {
                ForEach([""] + CoverStickers, id: \.self) { st in
                    Button { spec.sticker = st } label: {
                        ZStack {
                            RoundedRectangle(cornerRadius: 10).fill(st == spec.sticker ? Lib.accentSoft : Color.clear)
                            if st.isEmpty { Text(L("بدون", "None")).font(Fonts.sans(10)).foregroundColor(Palette.textSecondary) }
                            else { StickerIcon(key: st, size: 30) }
                        }
                        .aspectRatio(1, contentMode: .fit)
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }

    @ViewBuilder private var imageOptions: some View {
        PhotosPicker(selection: $pick, matching: .images) {
            HStack(spacing: 8) {
                PhIcon("ph_image", .white, 18)
                Text(spec.image.isEmpty ? L("اختيار صورة", "Choose an image") : L("تغيير الصورة", "Change image"))
                    .font(Fonts.sans(14, .bold)).foregroundColor(.white)
            }
            .padding(.horizontal, 16).padding(.vertical, 10)
            .background(Capsule().fill(Lib.accentDeep))
        }
        .frame(maxWidth: .infinity)
        label(L("الشكل فوق الصورة", "Style on the image"))
        HStack(spacing: 10) {
            ForEach(Covers.imageStyles, id: \.self) { id in
                Button { spec.style = id } label: {
                    Text(Covers.style(id).label()).font(Fonts.sans(13, spec.style == id ? .bold : .regular))
                        .foregroundColor(spec.style == id ? .white : Lib.text)
                        .padding(.horizontal, 12).padding(.vertical, 7)
                        .background(Capsule().fill(spec.style == id ? Lib.accentDeep : Lib.card))
                        .overlay(Capsule().stroke(Lib.line, lineWidth: spec.style == id ? 0 : 1))
                }
                .buttonStyle(.plain)
            }
        }
        flag(L("الاسم على الغلاف", "Name on the cover"), Covers.fTitle)
        flag(L("الكعب", "Spine"), Covers.fSpine)
        flag(L("تعتيم أسفل الصورة خلف الاسم", "Darken behind the name"), Covers.fDarken)
        stickerGrid
    }

    @ViewBuilder private var pageOptions: some View {
        let count = max(1, entry.pageCount)
        HStack {
            Text(L("الصفحة", "Page")).font(Fonts.sans(14, .bold)).foregroundColor(Lib.text)
            Spacer()
            Stepper(L("\(spec.page + 1) من \(count)", "\(spec.page + 1) of \(count)"),
                    value: Binding(get: { spec.page }, set: { p in
                        spec.page = max(0, min(count - 1, p))
                        spec.image = CoverFiles.savePage(entry.id, spec.page) ?? ""
                    }), in: 0...(count - 1))
                .font(Fonts.sans(14)).fixedSize()
        }
        flag(L("الصفحة كاملة", "Whole page"), Covers.fWhole)
        flag(L("الكعب", "Spine"), Covers.fSpine)
    }

    private func flag(_ t: String, _ f: Int) -> some View {
        Toggle(isOn: Binding(get: { spec.flags & f != 0 }, set: { on in if on { spec.flags |= f } else { spec.flags &= ~f } })) {
            Text(t).font(Fonts.sans(14)).foregroundColor(Lib.text)
        }
        .tint(Palette.navy)
    }
}

/// ملفات صور الأغلفة في مجلد covers.
enum CoverFiles {
    /// يقص الصورة في الوسط بنسبة وجه الغلاف (164×214) ويحفظها؛ يعيد اسم الملف.
    static func saveImage(_ img: UIImage) -> String? {
        let ratio: CGFloat = 164.0 / 214.0
        let size = img.size
        var crop = CGRect(origin: .zero, size: size)
        if size.width / max(1, size.height) > ratio {
            crop.size.width = size.height * ratio
            crop.origin.x = (size.width - crop.size.width) / 2
        } else {
            crop.size.height = size.width / ratio
            crop.origin.y = (size.height - crop.size.height) / 2
        }
        let out = CGSize(width: 656, height: 856)
        let fmt = UIGraphicsImageRendererFormat()
        fmt.scale = 1
        let r = UIGraphicsImageRenderer(size: out, format: fmt)
        let cropped = r.image { _ in
            let k = out.width / crop.width
            img.draw(in: CGRect(x: -crop.minX * k, y: -crop.minY * k, width: size.width * k, height: size.height * k))
        }
        let name = "img-\(UUID().uuidString).jpg"
        guard let d = cropped.jpegData(compressionQuality: 0.85) else { return nil }
        do { try d.write(to: AppController.shared.repo.coversDir.appendingPathComponent(name)) } catch { return nil }
        return name
    }

    /// صورة صفحة من ملف المستند؛ يعيد اسم الملف.
    static func savePage(_ docId: String, _ page: Int) -> String? {
        guard let pdf = PDFDocument(url: AppController.shared.repo.pdfURL(docId)), let p = pdf.page(at: max(0, min(pdf.pageCount - 1, page))) else { return nil }
        let img = p.thumbnail(of: CGSize(width: 700, height: 900), for: .cropBox)
        let name = "page-\(docId)-\(page).jpg"
        guard let d = img.jpegData(compressionQuality: 0.85) else { return nil }
        let url = AppController.shared.repo.coversDir.appendingPathComponent(name)
        do { try d.write(to: url) } catch { return nil }
        Covers.cache.removeObject(forKey: name as NSString)
        return name
    }
}

/// خريطة ذهنية جديدة بلا ملف: الاسم والمادة.
struct NewMapSheet: View {
    @EnvironmentObject var app: AppController
    let initialFolder: String
    @State private var name = ""
    @State private var folder = ""
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        SheetScaffold(title: L("خريطة ذهنية جديدة", "New mind map")) {
            VStack(alignment: .leading, spacing: 12) {
                FieldBox(placeholder: L("الاسم (المركز)", "Name (center)"), text: $name)
                Text(L("المادة", "Subject")).font(Fonts.sans(13)).foregroundColor(Palette.textSecondary)
                SubjectChips(selected: folder) { folder = $0 }
                HStack {
                    Spacer()
                    NavyButton(label: L("إلغاء", "Cancel"), filled: false) { dismiss() }
                    NavyButton(label: L("إنشاء", "Create")) {
                        let n = name.trimmingCharacters(in: .whitespaces)
                        guard !n.isEmpty else { return }
                        dismiss()
                        app.createMap(n, folder: folder)
                    }
                }
            }
            .padding(.horizontal, 22)
        }
        .onAppear { folder = initialFolder }
        .presentationDetents([.height(320)])
    }
}

/// اختيار موعد امتحان المادة (أو حذفه).
struct ExamDateSheet: View {
    @EnvironmentObject var app: AppController
    let folder: String
    @State private var date = Date()
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        SheetScaffold(title: L("موعد امتحان \(folder)", "\(folder) exam date")) {
            VStack(spacing: 12) {
                DatePicker("", selection: $date, in: Date()..., displayedComponents: .date)
                    .datePickerStyle(.graphical)
                    .tint(Palette.navy)
                    .environment(\.locale, Locale(identifier: app.english ? "en" : "ar"))
                HStack {
                    if app.examDates[folder] != nil {
                        NavyButton(label: L("حذف الموعد", "Remove date"), filled: false, danger: true) { app.setExamDate(folder, nil); dismiss() }
                    }
                    Spacer()
                    NavyButton(label: L("إلغاء", "Cancel"), filled: false) { dismiss() }
                    NavyButton(label: L("حفظ", "Save")) { app.setExamDate(folder, date); dismiss() }
                }
            }
            .padding(.horizontal, 22).padding(.bottom, 20)
        }
        .onAppear { date = app.examDate(folder) ?? Calendar.current.date(byAdding: .day, value: 14, to: Date())! }
    }
}

/// بحث داخل نصوص كل المكتبة.
struct LibrarySearchSheet: View {
    @EnvironmentObject var app: AppController
    @State private var q = ""
    @State private var results: [AppController.LibraryHit]? = nil
    @State private var busy = false
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        SheetScaffold(title: L("بحث داخل نصوص المكتبة", "Search inside library text")) {
            VStack(alignment: .leading, spacing: 10) {
                HStack(spacing: 8) {
                    FieldBox(placeholder: L("كلمة أو جملة، عربي أو إنجليزي", "A word or phrase, Arabic or English"), text: $q)
                        .onSubmit(run)
                    NavyButton(label: L("بحث", "Search"), action: run)
                }
                Text(L("يشمل نصوص ملفات PDF والصفحات التي قُرئ نصها.", "Covers PDF text and pages whose text has been read."))
                    .font(Fonts.sans(12)).foregroundColor(Palette.textSecondary)
                if busy { ProgressView().progressViewStyle(.linear).tint(Palette.gold) }
                if let r = results {
                    if r.isEmpty {
                        Text(L("لا نتائج", "No results")).font(Fonts.sans(14)).foregroundColor(Palette.textSecondary)
                    } else {
                        Text(L("\(r.count) نتيجة", "\(r.count) results")).font(Fonts.sans(13)).foregroundColor(Palette.textSecondary)
                        ScrollView {
                            LazyVStack(alignment: .leading, spacing: 4) {
                                ForEach(r) { h in
                                    Button {
                                        dismiss()
                                        app.openAt(h.docId, h.page, query: q)
                                    } label: {
                                        VStack(alignment: .leading, spacing: 2) {
                                            Text(L("\(h.docName) — صفحة \(h.page + 1)", "\(h.docName) — page \(h.page + 1)"))
                                                .font(Fonts.sans(13, .bold)).foregroundColor(Palette.navy).lineLimit(1)
                                            Text(h.snippet).font(Fonts.sans(14)).foregroundColor(Palette.textPrimary).lineLimit(3)
                                        }
                                        .frame(maxWidth: .infinity, alignment: .leading)
                                        .padding(.horizontal, 10).padding(.vertical, 8)
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 22).padding(.bottom, 16)
        }
    }

    private func run() {
        guard !q.trimmingCharacters(in: .whitespaces).isEmpty else { return }
        busy = true
        app.searchLibrary(q) { r in
            results = r
            busy = false
        }
    }
}

/// مسح مستند بالكاميرا (VisionKit).
struct ScannerView: UIViewControllerRepresentable {
    let onDone: ([UIImage]) -> Void
    @Environment(\.dismiss) private var dismiss

    func makeCoordinator() -> ScanCoordinator { ScanCoordinator(self) }

    func makeUIViewController(context: Context) -> VNDocumentCameraViewController {
        let v = VNDocumentCameraViewController()
        v.delegate = context.coordinator
        return v
    }

    func updateUIViewController(_ uiViewController: VNDocumentCameraViewController, context: Context) {}

    final class ScanCoordinator: NSObject, VNDocumentCameraViewControllerDelegate {
        let parent: ScannerView
        init(_ p: ScannerView) { parent = p }

        func documentCameraViewController(_ controller: VNDocumentCameraViewController, didFinishWith scan: VNDocumentCameraScan) {
            let imgs = (0..<scan.pageCount).map { scan.imageOfPage(at: $0) }
            parent.dismiss()
            parent.onDone(imgs)
        }

        func documentCameraViewControllerDidCancel(_ controller: VNDocumentCameraViewController) { parent.dismiss() }

        func documentCameraViewController(_ controller: VNDocumentCameraViewController, didFailWithError error: Error) { parent.dismiss() }
    }
}

/// نافذة المشاركة من النظام (AirDrop، الملفات، البريد...).
struct ShareSheet: UIViewControllerRepresentable {
    let items: [Any]
    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: items, applicationActivities: nil)
    }
    func updateUIViewController(_ uiViewController: UIActivityViewController, context: Context) {}
}

// ---------------------------------------------------------------- القوالب

enum PickerMode { case newNote, addPage, change, defaultTemplate }

/// منتقي الورق (نفس TemplatePickerDialog في أندرويد): نافذة كبيرة بعمودين — الورقة المختارة كبيرة
/// على الجانب، والمقاس والاتجاه واللون والأقسام في الجانب الآخر، وشريط ثابت في الأسفل فيه زر الإضافة.
struct TemplatePickerSheet: View {
    let mode: PickerMode
    var initial: PaperChoice? = nil
    var sizeLocked = false
    var onPdf: ((Bool) -> Void)? = nil
    let onConfirm: (PaperChoice, String, Bool) -> Void
    /// للملاحظة الجديدة: الغلاف المختار مع الورقة (إن وُجد يُستدعى بدل onConfirm).
    var onCreate: ((PaperChoice, String, CoverSpec) -> Void)? = nil
    @State private var cover = CoverSpec(style: Covers.defaultStyle, color: Covers.colors[0])
    @State private var choice = Templates.defaultChoice()
    @State private var name = L("ملاحظة جديدة", "New note")
    @State private var atEnd = false
    @State private var makeDefault = false
    @State private var collapsed: Set<Int> = []
    @State private var custom: Color = .white
    @State private var ready = false
    @Environment(\.dismiss) private var dismiss

    private var ratio: CGFloat { let p = choice.points; return p.width / max(1, p.height) }

    var body: some View {
        VStack(spacing: 0) {
            Text(title).font(Fonts.display(22)).foregroundColor(Palette.navy)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, 24).padding(.top, 18).padding(.bottom, 12)
            Rectangle().fill(Palette.gold.opacity(0.45)).frame(height: 1)
            HStack(spacing: 0) {
                side
                Rectangle().fill(Palette.divider).frame(width: 1)
                options
            }
            .frame(maxHeight: .infinity)
            Rectangle().fill(Palette.divider).frame(height: 1)
            HStack(spacing: 8) {
                if let pdf = onPdf {
                    DialogButton(label: L("إضافة ملف PDF…", "Add PDF file…")) { dismiss(); pdf(atEnd) }
                }
                Spacer()
                DialogButton(label: L("إلغاء", "Cancel"), color: Palette.textSecondary) { dismiss() }
                Button {
                    if makeDefault || mode == .defaultTemplate { Templates.saveDefault(choice) }
                    dismiss()
                    if mode == .newNote, let c = onCreate { c(choice, name, cover) } else { onConfirm(choice, name, atEnd) }
                } label: {
                    Text(confirmLabel).font(Fonts.sans(14, .medium)).foregroundColor(.white)
                        .padding(.horizontal, 24).padding(.vertical, 10)
                        .background(Capsule().fill(Palette.navy))
                }
                .buttonStyle(PressScale())
            }
            .padding(.horizontal, 18).padding(.vertical, 12)
        }
        .background(Palette.drawerBg)
        .environment(\.layoutDirection, .leftToRight)
        .onAppear {
            guard !ready else { return }
            ready = true
            if let i = initial { choice = i }
            custom = Color(hex: choice.color)
        }
    }

    private var title: String {
        switch mode {
        case .newNote: return L("ملاحظة جديدة", "New note")
        case .addPage: return L("إضافة صفحة", "Add page")
        case .change: return L("تغيير قالب الصفحة", "Change page template")
        case .defaultTemplate: return L("القالب الافتراضي للملاحظات", "Default notebook template")
        }
    }

    private var confirmLabel: String {
        switch mode {
        case .newNote: return L("إنشاء", "Create")
        case .addPage: return L("إضافة صفحة", "Add page")
        case .change: return L("تطبيق", "Apply")
        case .defaultTemplate: return L("حفظ", "Save")
        }
    }

    // ---------- العمود الجانبي: الورقة المختارة كبيرة

    private var side: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                if mode == .newNote { FieldBox(placeholder: L("الاسم", "Name"), text: $name) }
                if mode == .addPage {
                    Text(L("المكان", "Position")).font(Fonts.sans(13)).foregroundColor(Palette.textSecondary)
                    HStack(spacing: 6) {
                        ChoiceChip(label: L("بعد الحالية", "After current"), selected: !atEnd) { atEnd = false }
                        ChoiceChip(label: L("في النهاية", "At the end"), selected: atEnd) { atEnd = true }
                    }
                }
                Text(L("الورقة", "Paper")).font(Fonts.sans(13)).foregroundColor(Palette.textSecondary)
                paper(choice.kind, width: ratio > 1 ? 220 : max(130, 220 * ratio), selected: true)
                    .frame(maxWidth: .infinity)
                Text(Templates.labelOf(choice.kind) + " · " + Templates.sizeOf(choice.size).label + (choice.landscape ? L(" · أفقي", " · landscape") : ""))
                    .font(Fonts.sans(14, .bold)).foregroundColor(Palette.navy)
                    .multilineTextAlignment(.center).frame(maxWidth: .infinity)
                if mode == .newNote && onCreate != nil { NewNoteCoverPicker(cover: $cover, title: name) }
                if mode == .newNote || mode == .addPage {
                    Button { makeDefault.toggle() } label: {
                        HStack(spacing: 8) {
                            Image(systemName: makeDefault ? "checkmark.square.fill" : "square")
                                .font(.system(size: 20)).foregroundColor(makeDefault ? Palette.navy : Palette.textSecondary)
                            Text(L("اجعله القالب الافتراضي", "Make it the default")).font(Fonts.sans(13)).foregroundColor(Palette.textPrimary)
                        }
                        .padding(4)
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(20)
        }
        .frame(width: 280)
        .background(Palette.ivory)
    }

    // ---------- الخيارات والأقسام

    private var options: some View {
        VStack(spacing: 0) {
            HStack(spacing: 10) {
                if !sizeLocked {
                    Menu {
                        ForEach(Templates.sizes) { sz in
                            Button { choice.size = sz.id } label: {
                                if sz.id == choice.size { Label(sz.label, systemImage: "checkmark") } else { Text(sz.label) }
                            }
                        }
                    } label: {
                        Text(Templates.sizeOf(choice.size).label + "  ▾").font(Fonts.sans(14, .medium)).foregroundColor(Palette.textPrimary)
                            .padding(.horizontal, 16).padding(.vertical, 9)
                            .background(RoundedRectangle(cornerRadius: 18).fill(Color.white))
                            .overlay(RoundedRectangle(cornerRadius: 18).stroke(Palette.divider, lineWidth: 1))
                    }
                    HStack(spacing: 0) {
                        orientation(portrait: true)
                        orientation(portrait: false)
                    }
                    .background(RoundedRectangle(cornerRadius: 12).fill(Color.white))
                    .clipShape(RoundedRectangle(cornerRadius: 12))
                    .overlay(RoundedRectangle(cornerRadius: 12).stroke(Palette.divider, lineWidth: 1))
                }
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 10) {
                        ForEach(Templates.paperColors, id: \.0) { item in
                            let sel = item.0 == choice.color
                            Button { choice.color = item.0 } label: {
                                Circle().fill(Color(hex: item.0)).frame(width: 34, height: 34)
                                    .overlay(Circle().stroke(sel ? Palette.gold : Palette.divider, lineWidth: sel ? 3 : 1))
                            }
                            .accessibilityLabel(item.1)
                        }
                        ColorPicker("", selection: $custom, supportsOpacity: false).labelsHidden().frame(width: 34, height: 34)
                            .onChange(of: custom) { _, c in
                                if ready && c.argb | 0xFF000000 != choice.color { choice.color = c.argb | 0xFF000000 }
                            }
                    }
                    .padding(.vertical, 4)
                }
            }
            .padding(.horizontal, 18).padding(.vertical, 12)
            Rectangle().fill(Palette.divider).frame(height: 1)
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    ForEach(Array(Templates.categories.enumerated()), id: \.offset) { ci, cat in
                        let closed = collapsed.contains(ci)
                        Button {
                            if closed { collapsed.remove(ci) } else { collapsed.insert(ci) }
                        } label: {
                            HStack(spacing: 8) {
                                Text(closed ? "▸" : "▾").font(Fonts.sans(14)).foregroundColor(Palette.goldDeep)
                                Text(cat.title()).font(Fonts.sans(17, .bold)).foregroundColor(Palette.navy)
                                Spacer()
                            }
                            .padding(.horizontal, 18).padding(.vertical, 10)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        if !closed {
                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack(alignment: .top, spacing: 18) {
                                    ForEach(cat.kinds) { k in
                                        let sel = k.id == choice.kind
                                        Button { choice.kind = k.id } label: {
                                            VStack(spacing: 6) {
                                                paper(k.id, width: ratio > 1 ? 108 : min(108, 140 * ratio), selected: sel)
                                                    .frame(height: 150)
                                                Text(k.label()).font(Fonts.sans(13, sel ? .bold : .regular))
                                                    .foregroundColor(sel ? Palette.goldDeep : Palette.textPrimary)
                                                    .multilineTextAlignment(.center)
                                            }
                                            .frame(width: 118)
                                            .padding(4)
                                        }
                                        .buttonStyle(PressScale())
                                    }
                                }
                                .padding(.horizontal, 18).padding(.bottom, 14)
                            }
                        }
                    }
                }
                .padding(.vertical, 8)
            }
        }
        .frame(maxWidth: .infinity)
    }

    /// صورة الورقة بقالبها ولونها ونسبتها.
    private func paper(_ kind: String, width: CGFloat, selected: Bool) -> some View {
        let r = min(max(ratio, 0.4), 2.5)
        let h = width / r
        return Image(uiImage: Templates.preview(kind: kind, bg: choice.color, size: CGSize(width: 260, height: 260 / r)))
            .resizable()
            .frame(width: width, height: h)
            .background(Color(hex: choice.color))
            .clipShape(RoundedRectangle(cornerRadius: 6))
            .overlay(RoundedRectangle(cornerRadius: 6).stroke(selected ? Palette.gold : Palette.divider, lineWidth: selected ? 3 : 1))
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

struct ChoiceChipLabel: View {
    let text: String
    var body: some View {
        Text(text).font(Fonts.sans(14)).foregroundColor(Palette.textPrimary)
            .padding(.horizontal, 15).padding(.vertical, 7)
            .background(Capsule().fill(Color.white))
            .overlay(Capsule().stroke(Palette.divider, lineWidth: 1))
    }
}


/// اختيار غلاف الملاحظة الجديدة داخل نافذة الإنشاء: معاينة صغيرة، والتصاميم، والألوان.
struct NewNoteCoverPicker: View {
    @Binding var cover: CoverSpec
    let title: String

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(L("الغلاف", "Cover")).font(Fonts.sans(13)).foregroundColor(Palette.textSecondary)
            HStack(alignment: .top, spacing: 10) {
                CoverArt(spec: cover, title: title)
                    .aspectRatio(Covers.aspect, contentMode: .fit).frame(width: 74)
                Text(Covers.style(cover.style).label()).font(Fonts.sans(13, .bold)).foregroundColor(Palette.navy)
                    .padding(.top, 6)
            }
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(Covers.styles) { st in
                        let sel = st.id == cover.style
                        Button { cover.style = st.id } label: {
                            CoverArt(spec: CoverSpec(style: st.id, color: cover.color), title: nil)
                                .aspectRatio(Covers.aspect, contentMode: .fit).frame(width: 40)
                                .padding(3)
                                .background(RoundedRectangle(cornerRadius: 6).stroke(sel ? Palette.gold : .clear, lineWidth: 2))
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(st.label())
                    }
                }
            }
            LazyVGrid(columns: Array(repeating: GridItem(.fixed(26), spacing: 6), count: 8), spacing: 6) {
                ForEach(Covers.colors, id: \.self) { c in
                    let sel = c == cover.color
                    Button { cover.color = c } label: {
                        Circle().fill(Color(hex: c)).frame(width: 24, height: 24)
                            .overlay(Circle().stroke(sel ? Palette.gold : Palette.divider, lineWidth: sel ? 3 : 1))
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }
}

/// مشاركة مادة كاملة كملف واحد (.hamish): الملفات فقط أو مع ما كتبته، مشاركة أو حفظ على الجهاز.
struct SubjectShareSheet: View {
    @EnvironmentObject var app: AppController
    let subject: String
    @State private var withWriting = true
    @State private var stats = SubjectPackage.Stats()
    @State private var busy = false
    @State private var cancel = CancelFlag()
    @State private var progress: Double = 0
    @State private var status = ""
    @State private var shareItems: [URL]? = nil
    @State private var saveItems: [URL]? = nil
    @Environment(\.dismiss) private var dismiss

    final class CancelFlag { var on = false }

    private func size(_ n: Int64) -> String { ByteCountFormatter.string(fromByteCount: n, countStyle: .file) }

    var body: some View {
        SheetScaffold(title: L("مشاركة المادة «\(subject)»", "Share the subject “\(subject)”")) {
            ScrollView {
                VStack(alignment: .leading, spacing: 8) {
                    Text(L("ملف واحد يفتحه Special notes على الآيباد أو أندرويد فتظهر المادة بمجلداتها وكل ملف في مكانه.",
                           "One file that Special notes opens on iPad or Android, recreating the subject with its folders and every file in place."))
                        .font(Fonts.sans(13)).foregroundColor(Palette.textSecondary).fixedSize(horizontal: false, vertical: true)
                    option(L("الملفات فقط", "Files only"),
                           L("\(stats.filesOnly) ملفات · \(size(stats.bytesFiles)) — بلا الكتابة والخرائط", "\(stats.filesOnly) files · \(size(stats.bytesFiles)) — without writing or maps"),
                           !withWriting) { withWriting = false }
                    option(L("مع ما كتبته", "With my writing"),
                           L("\(stats.filesAll) ملفات · \(size(stats.bytesAll)) — الكتابة والتمييز والأغلفة والبطاقات وموعد الامتحان", "\(stats.filesAll) files · \(size(stats.bytesAll)) — writing, highlights, covers, cards and exam date"),
                           withWriting) { withWriting = true }
                    if stats.folders > 0 {
                        Text(L("ومعها \(stats.folders) مجلدات داخل المادة", "Includes \(stats.folders) folders inside the subject"))
                            .font(Fonts.sans(12)).foregroundColor(Palette.textSecondary)
                    }
                    if stats.locked > 0 {
                        Text(L("\(stats.locked) مستند مقفل سيُتخطى", "\(stats.locked) locked document(s) will be skipped"))
                            .font(Fonts.sans(12)).foregroundColor(Palette.danger)
                    }
                    HStack(spacing: 8) {
                        Button { make { shareItems = [$0] } } label: {
                            HStack(spacing: 6) {
                                PhIcon("ph_export", .white, 18)
                                Text(L("مشاركة", "Share")).font(Fonts.sans(15, .bold)).foregroundColor(.white)
                            }
                            .frame(maxWidth: .infinity).frame(height: 44)
                            .background(RoundedRectangle(cornerRadius: 22).fill(Palette.navy))
                        }
                        Button { make { saveItems = [$0] } } label: {
                            Text(L("حفظ على الجهاز", "Save to device"))
                                .font(Fonts.sans(15, .bold)).foregroundColor(Palette.navy)
                                .frame(maxWidth: .infinity).frame(height: 44)
                                .roundedBorder(Palette.navy, radius: 22)
                        }
                    }
                    .padding(.top, 8)
                    .disabled(busy)
                    if busy {
                        VStack(alignment: .leading, spacing: 6) {
                            HStack {
                                Text(status).font(Fonts.sans(12.5)).foregroundColor(Palette.navy).lineLimit(1)
                                Spacer()
                                DialogButton(label: L("إلغاء", "Cancel"), color: Palette.textSecondary) { cancel.on = true }
                            }
                            ProgressView(value: progress).tint(Palette.navy)
                        }
                        .padding(.top, 10)
                    }
                }
                .padding(.horizontal, 22).padding(.bottom, 20)
            }
        }
        .onAppear { stats = SubjectPackage.stats(subject) }
        .sheet(item: Binding(get: { shareItems.map { IdURLs(urls: $0) } }, set: { shareItems = $0?.urls })) { u in
            ShareSheet(items: u.urls)
        }
        .sheet(item: Binding(get: { saveItems.map { IdURLs(urls: $0) } }, set: { saveItems = $0?.urls })) { u in
            FileSaver(urls: u.urls) { ok in
                saveItems = nil
                guard ok else { return }
                app.say(.done, L("حُفظت المادة «\(subject)» في ملف واحد", "Saved “\(subject)” as one file"))
                dismiss()
            }
        }
    }

    private func make(_ then: @escaping (URL) -> Void) {
        busy = true
        let flag = CancelFlag()
        cancel = flag
        progress = 0
        status = L("تجهيز…", "Preparing…")
        SubjectPackage.export(subject, withWriting: withWriting, progress: { f, name in
            progress = f
            status = name
        }, cancelled: { flag.on }, completion: { url in
            busy = false
            if let u = url { then(u) }
        })
    }

    private func option(_ title: String, _ desc: String, _ selected: Bool, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(alignment: .top, spacing: 10) {
                ZStack {
                    Circle().stroke(selected ? Palette.navy : Palette.textSecondary, lineWidth: 2).frame(width: 20, height: 20)
                    if selected { Circle().fill(Palette.navy).frame(width: 10, height: 10) }
                }
                .padding(.top, 2)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(Fonts.sans(15, .bold)).foregroundColor(Palette.textPrimary)
                    Text(desc).font(Fonts.sans(12)).foregroundColor(Palette.textSecondary).fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 0)
            }
            .padding(12)
            .background(RoundedRectangle(cornerRadius: 12).fill(selected ? Palette.goldSoft : Color.clear))
            .overlay(RoundedRectangle(cornerRadius: 12).stroke(selected ? Palette.navy.opacity(0.5) : Palette.divider, lineWidth: 1))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}
