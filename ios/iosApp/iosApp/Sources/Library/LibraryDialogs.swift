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


/// ملفات صور الأغلفة في مجلد covers.
enum CoverFiles {
    /// ملصق الغلاف من صورة: «img:اسم الملف» في مجلد covers (نفس صيغة أندرويد).
    static let stickerImg = "img:"

    /// يحذف صورة غلاف أو ملصق لم تعد مستعملة في أي مستند.
    static func dropIfUnused(_ name: String) {
        guard !name.isEmpty, !name.contains("/") else { return }
        let used = AppController.shared.library.contains { $0.coverImage == name || $0.sticker == stickerImg + name }
        guard !used else { return }
        try? FileManager.default.removeItem(at: AppController.shared.repo.coversDir.appendingPathComponent(name))
        Covers.cache.removeObject(forKey: name as NSString)
    }

    /// ملصق مربع بحواف دائرية من صورة؛ يعيد مفتاح الملصق («img:…»).
    static func saveSticker(_ src: UIImage) -> String? {
        let side = min(src.size.width, src.size.height)
        guard side > 0 else { return nil }
        let fmt = UIGraphicsImageRendererFormat()
        fmt.scale = 1
        let out = UIGraphicsImageRenderer(size: CGSize(width: 384, height: 384), format: fmt).image { _ in
            UIBezierPath(roundedRect: CGRect(x: 0, y: 0, width: 384, height: 384), cornerRadius: 56).addClip()
            let k = 384 / side
            src.draw(in: CGRect(x: -(src.size.width - side) / 2 * k, y: -(src.size.height - side) / 2 * k,
                                width: src.size.width * k, height: src.size.height * k))
        }
        let name = "s-\(UUID().uuidString.prefix(12)).png"
        guard let d = out.pngData() else { return nil }
        do { try d.write(to: AppController.shared.repo.coversDir.appendingPathComponent(name)) } catch { return nil }
        return stickerImg + name
    }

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
                    onConfirm(choice, name, atEnd)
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



/// مشاركة مادة أو مجلد داخلها كملف واحد (.hamish): الملفات فقط أو مع ما تختاره من عملك، مشاركة أو حفظ على الجهاز.
struct SubjectShareSheet: View {
    @EnvironmentObject var app: AppController
    /// المادة أو مجلد داخلها.
    let subject: String
    @State private var withWriting = true
    @State private var parts = SubjectPackage.Parts()
    @State private var choosing = false
    @State private var stats: SubjectPackage.Stats? = nil
    @State private var busy = false
    @State private var cancel = CancelFlag()
    @State private var progress: Double = 0
    @State private var status = ""
    @State private var shareItems: [URL]? = nil
    @State private var saveItems: [URL]? = nil
    @Environment(\.dismiss) private var dismiss

    final class CancelFlag { var on = false }

    private var isFolder: Bool { subject.contains("/") }
    private var effective: SubjectPackage.Parts { withWriting ? parts : .none }

    /// حجم تقريبي: «نحو 38 MB».
    static func approx(_ b: Int64) -> String {
        let mb = Double(b) / (1024 * 1024)
        let s: String
        if b <= 0 { s = "0 KB" }
        else if mb < 1 { s = "\(max(1, b / 1024)) KB" }
        else if mb < 10 { s = String(format: "%.1f MB", mb) }
        else { s = "\(Int64(mb)) MB" }
        return L("نحو \(s)", "About \(s)")
    }

    static func filesWord(_ n: Int) -> String {
        switch n {
        case 1: return L("ملف واحد", "1 file")
        case 2: return L("ملفان", "2 files")
        case 3...10: return L("\(n) ملفات", "\(n) files")
        default: return L("\(n) ملفًا", "\(n) files")
        }
    }

    static func foldersWord(_ n: Int) -> String {
        switch n {
        case 1: return L("مجلد واحد", "1 folder")
        case 2: return L("مجلدين", "2 folders")
        case 3...10: return L("\(n) مجلدات", "\(n) folders")
        default: return L("\(n) مجلدًا", "\(n) folders")
        }
    }

    private var count: Int? { stats.map { withWriting && parts.maps ? $0.filesAll : $0.filesOnly } }

    private var subtitle: String {
        var s = ""
        if isFolder { s += L("من ", "From ") + subjectOf(subject) + " · " }
        if let st = stats, let n = count {
            s += Self.filesWord(n)
            if st.folders > 0 { s += L(" في ", " in ") + Self.foldersWord(st.folders) }
            s += " · "
        }
        return s + L("تُفتح في Special notebook كمادة واحدة", "Opens in Special notebook as one subject")
    }

    var body: some View {
        let ready = (count ?? 0) > 0 && !busy
        VStack(alignment: .leading, spacing: 0) {
            Text(L("مشاركة \(leafOf(subject))", "Share \(leafOf(subject))"))
                .font(Fonts.sans(19, .heavy)).foregroundColor(Dlg.text).lineLimit(2)
            Text(subtitle).font(Fonts.sans(12.5)).foregroundColor(Dlg.sub).padding(.top, 3)
            VStack(spacing: 10) {
                PkgOption(title: L("الملفات فقط", "Files only"),
                          desc: L("الملفات الأصلية في مجلداتها، بلا كتابتك.", "The original files in their folders, without your writing."),
                          size: stats.map { Self.approx($0.bytesFiles) }, selected: !withWriting) { withWriting = false }
                PkgOption(title: L("الملفات مع ما كتبته", "Files with your work"),
                          desc: L("مع الكتابة والتظليل والملخصات والخريطة الذهنية والبطاقات وموعد الامتحان والأغلفة.",
                                  "With your writing, highlights, summaries, mind maps, cards, exam date and covers."),
                          size: stats.map { Self.approx($0.bytesAll) }, selected: withWriting,
                          footer: AnyView(partsLine)) { withWriting = true }
            }
            .padding(.top, 16)
            if let st = stats, st.locked > 0 {
                Text(L("\(st.locked) مستند مقفل لن يُضاف", "\(st.locked) locked document(s) won’t be included"))
                    .font(Fonts.sans(12)).foregroundColor(Dlg.danger).padding(.top, 8)
            }
            HStack(spacing: 10) {
                DlgButton(label: L("مشاركة", "Share"), primary: true, enabled: ready) { make { shareItems = [$0] } }
                DlgButton(label: L("حفظ على الجهاز", "Save to device"), primary: false, enabled: ready) { make { saveItems = [$0] } }
            }
            .padding(.top, 16)
            if count == 0 {
                Text(L("لا توجد ملفات هنا", "There are no files here"))
                    .font(Fonts.sans(12)).foregroundColor(Dlg.sub).padding(.top, 8)
            }
            if busy {
                VStack(alignment: .leading, spacing: 6) {
                    Text(status).font(Fonts.sans(12.5)).foregroundColor(Dlg.sub).lineLimit(1)
                    ProgressView(value: progress).tint(Dlg.primary)
                }
                .padding(.top, 12)
            }
            Button {
                if busy { cancel.on = true } else { dismiss() }
            } label: {
                Text(L("إلغاء", "Cancel")).font(Fonts.sans(13.5)).foregroundColor(Dlg.sub)
                    .frame(maxWidth: .infinity).padding(.vertical, 6).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .padding(.top, 10)
        }
        .padding(22)
        .frame(maxWidth: 440)
        .background(RoundedRectangle(cornerRadius: 24, style: .continuous).fill(Dlg.card))
        .overlay(RoundedRectangle(cornerRadius: 24, style: .continuous).stroke(Dlg.border, lineWidth: 1))
        .shadow(color: .black.opacity(0.22), radius: 18, y: 8)
        .opacity(choosing ? 0 : 1)
        .overlay {
            if choosing {
                SharePartsView(parts: parts, stats: stats) { p in
                    parts = p
                    if !p.any { withWriting = false }
                    choosing = false
                }
                .transition(.opacity.combined(with: .scale(scale: 0.96)))
            }
        }
        .animation(Motion.enter, value: choosing)
        .onAppear {
            if stats == nil { stats = SubjectPackage.stats(subject) }
            if Demo.sharePartsOpen { choosing = true }
        }
        .sheet(item: Binding(get: { shareItems.map { IdURLs(urls: $0) } }, set: { shareItems = $0?.urls })) { u in
            ShareSheet(items: u.urls)
        }
        .sheet(item: Binding(get: { saveItems.map { IdURLs(urls: $0) } }, set: { saveItems = $0?.urls })) { u in
            FileSaver(urls: u.urls) { ok in
                saveItems = nil
                guard ok else { return }
                app.say(.done, L("حُفظت «\(leafOf(subject))» في ملف واحد", "Saved “\(leafOf(subject))” as one file"))
                dismiss()
            }
        }
    }

    /// سطر «اختيار» الأجزاء تحت الخيار الثاني: يفتح نافذة الأجزاء.
    private var partsLine: some View {
        VStack(spacing: 0) {
            Rectangle().fill(Dlg.border).frame(height: 1).padding(.top, 9)
            Button {
                withWriting = true
                choosing = true
            } label: {
                HStack {
                    Text(L("\(parts.count) من \(SubjectPackage.Parts.total) أجزاء", "\(parts.count) of \(SubjectPackage.Parts.total) parts"))
                        .font(Fonts.sans(13)).foregroundColor(Dlg.text)
                    Spacer()
                    Text(L("اختيار ›", "Choose ›")).font(Fonts.sans(13, .bold)).foregroundColor(Lib.accentDeep)
                }
                .padding(.top, 8).padding(.bottom, 2).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        }
    }

    private func make(_ then: @escaping (URL) -> Void) {
        busy = true
        let flag = CancelFlag()
        cancel = flag
        progress = 0
        status = L("تجهيز…", "Preparing…")
        SubjectPackage.export(subject, parts: effective, progress: { f, name in
            progress = f
            status = name
        }, cancelled: { flag.on }, completion: { url in
            busy = false
            if let u = url { then(u) }
        })
    }
}

/// نافذة «ما يُشارك من عملك»: مفتاح لكل جزء في مجموعتين.
struct SharePartsView: View {
    @State var parts: SubjectPackage.Parts
    let stats: SubjectPackage.Stats?
    let done: (SubjectPackage.Parts) -> Void

    struct Row: Identifiable {
        let id: String
        let icon: String
        let title: String
        let desc: String
        let on: Bool
        let set: (Bool) -> Void
    }

    private var inside: [Row] {
        [
            Row(id: "w", icon: "ph_pen", title: L("الكتابة والرسم", "Writing & drawings"), desc: L("القلم والنصوص والصور والملاحظات", "Pen, text, images and notes"),
                on: parts.writing) { parts.writing = $0 },
            Row(id: "h", icon: "ph_highlighter", title: L("التظليل", "Highlights"), desc: L("النص المظلل في ملفاتك", "Marked text in your files"),
                on: parts.highlights) { v in parts.highlights = v; parts.summaries = parts.summaries && v },
            Row(id: "s", icon: "ph_summary", title: L("الملخصات", "Summaries"), desc: L("التظليل الذي أضفته إلى الملخصات", "Highlights you added to summaries"),
                on: parts.summaries) { v in parts.summaries = v; parts.highlights = parts.highlights || v },
            Row(id: "m", icon: "ph_mindmap", title: L("الخرائط الذهنية", "Mind maps"), desc: L("خرائط صُنعت من ملفاتك", "Maps made from your files"),
                on: parts.maps) { parts.maps = $0 }
        ]
    }

    private var withSubject: [Row] {
        let cards = stats.map { L("\($0.cards) بطاقة", $0.cards == 1 ? "1 card" : "\($0.cards) cards") } ?? L("بطاقات المادة", "Subject cards")
        return [
            Row(id: "c", icon: "ph_cards", title: L("البطاقات", "Flashcards"), desc: cards, on: parts.cards) { parts.cards = $0 },
            Row(id: "e", icon: "ph_timer", title: L("موعد الامتحان", "Exam date"),
                desc: stats?.hasExam == false ? L("غير محدد", "Not set") : L("يصل مع المادة", "Comes with the subject"),
                on: parts.exam) { parts.exam = $0 },
            Row(id: "v", icon: "ph_palette", title: L("الأغلفة", "Covers"), desc: L("الألوان والملصقات والصور", "Colours, stickers and images"),
                on: parts.covers) { parts.covers = $0 }
        ]
    }

    var body: some View {
        let all = parts.count == SubjectPackage.Parts.total
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                HStack(alignment: .top) {
                    VStack(alignment: .leading, spacing: 3) {
                        Text(L("ما يُشارك من عملك", "Your work to include")).font(Fonts.sans(19, .heavy)).foregroundColor(Dlg.text)
                        Text(L("اختر ما يذهب مع الملفات", "Choose what goes with the files")).font(Fonts.sans(12.5)).foregroundColor(Dlg.sub)
                    }
                    Spacer()
                    Button {
                        parts = all ? .none : SubjectPackage.Parts()
                    } label: {
                        Text(all ? L("إلغاء الكل", "Clear all") : L("تحديد الكل", "Select all"))
                            .font(Fonts.sans(13, .bold)).foregroundColor(Lib.accentDeep)
                            .padding(.horizontal, 6).padding(.vertical, 4)
                    }
                    .buttonStyle(.plain)
                }
                group(L("داخل المستندات", "INSIDE THE DOCUMENTS"), inside)
                group(L("مع المادة", "WITH THE SUBJECT"), withSubject)
                HStack {
                    Text(L("\(parts.count) من \(SubjectPackage.Parts.total) أجزاء", "\(parts.count) of \(SubjectPackage.Parts.total) parts"))
                        .font(Fonts.sans(12.5)).foregroundColor(Dlg.sub)
                    Spacer()
                    DlgButton(label: L("تم", "Done"), primary: true) { done(parts) }.frame(width: 120)
                }
                .padding(.top, 16)
            }
            .padding(20)
        }
        .frame(maxWidth: 470, maxHeight: 640)
        .fixedSize(horizontal: false, vertical: true)
        .background(RoundedRectangle(cornerRadius: 24, style: .continuous).fill(Dlg.card))
        .overlay(RoundedRectangle(cornerRadius: 24, style: .continuous).stroke(Dlg.border, lineWidth: 1))
        .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
        .shadow(color: .black.opacity(0.22), radius: 18, y: 8)
    }

    @ViewBuilder
    private func group(_ label: String, _ rows: [Row]) -> some View {
        Text(label).font(Fonts.sans(11, .bold)).kerning(1.2).foregroundColor(Dlg.sub)
            .padding(.leading, 2).padding(.top, 16).padding(.bottom, 6)
        VStack(spacing: 0) {
            ForEach(Array(rows.enumerated()), id: \.element.id) { i, r in
                if i > 0 { Rectangle().fill(Dlg.border).frame(height: 1) }
                Button { withAnimation(Motion.segment) { r.set(!r.on) } } label: {
                    HStack(spacing: 12) {
                        Image(r.icon).renderingMode(.template).resizable().scaledToFit().frame(width: 18, height: 18)
                            .foregroundColor(Dlg.text)
                            .frame(width: 34, height: 34)
                            .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Dlg.secondary))
                        VStack(alignment: .leading, spacing: 1) {
                            Text(r.title).font(Fonts.sans(14, .bold)).foregroundColor(Dlg.text)
                            Text(r.desc).font(Fonts.sans(11.5)).foregroundColor(Dlg.sub).lineLimit(1)
                        }
                        Spacer(minLength: 8)
                        PartSwitch(on: r.on)
                    }
                    .padding(.horizontal, 12).padding(.vertical, 10)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
        }
        .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).stroke(Dlg.border, lineWidth: 1))
    }
}

/// مفتاح تشغيل صغير بألوان البرنامج.
struct PartSwitch: View {
    let on: Bool
    var body: some View {
        ZStack(alignment: .leading) {
            Capsule().fill(on ? Lib.accent : (ThemeState.light ? Color(hex: 0xFFC9CFD9) : Color(hex: 0xFF3A404C)))
            Circle().fill(Color.white).frame(width: 18, height: 18).padding(.leading, on ? 19 : 3)
        }
        .frame(width: 40, height: 24)
        .environment(\.layoutDirection, .leftToRight)
    }
}

/// مربع اختيار بألوان البرنامج.
struct PkgCheck: View {
    let on: Bool
    var body: some View {
        ZStack {
            RoundedRectangle(cornerRadius: 6, style: .continuous).fill(on ? Lib.accent : .clear)
            RoundedRectangle(cornerRadius: 6, style: .continuous).strokeBorder(on ? Lib.accent : Dlg.sub, lineWidth: 2)
            if on { Text("✓").font(.system(size: 13, weight: .black)).foregroundColor(.white) }
        }
        .frame(width: 20, height: 20)
    }
}

/// ملف مادة مستلَم: مادة جديدة أم دمج (إن وُجدت بالاسم نفسه)، وهل تُضاف بطاقاتها.
struct SubjectImportSheet: View {
    @EnvironmentObject var app: AppController
    let p: SubjectPackage.Pending
    @State private var merge = false
    @State private var addCards = true

    var body: some View {
        let sub = L("الملف المستلَم: ", "Received file: ") + SubjectShareSheet.filesWord(p.count) +
            (p.folders > 0 ? L(" في ", " in ") + SubjectShareSheet.foldersWord(p.folders) : "")
        let free = SubjectPackage.freeName(p.subject, taken: app.folders)
        VStack(alignment: .leading, spacing: 0) {
            Text(p.conflict ? L("عندك مادة باسم \(p.subject)", "You already have \(p.subject)") : L("استيراد \(p.subject)", "Import \(p.subject)"))
                .font(Fonts.sans(19, .heavy)).foregroundColor(Dlg.text).lineLimit(2)
            Text(sub).font(Fonts.sans(12.5)).foregroundColor(Dlg.sub).padding(.top, 3)
            if p.conflict {
                VStack(spacing: 10) {
                    PkgOption(title: L("مادة جديدة", "New subject"),
                              desc: L("تُضاف باسم «\(free)»، ولا يتغير شيء في مادتك.", "Added as “\(free)”; nothing changes in your subject."),
                              selected: !merge) { merge = false }
                    PkgOption(title: L("دمج مع مادتي", "Merge with mine"),
                              desc: L("كل ملف في مجلده داخل مادتك. الملف الموجود عندك لا يُضاف مرتين.",
                                      "Each file goes into its folder in your subject. Files you already have aren’t added twice."),
                              selected: merge) { merge = true }
                }
                .padding(.top, 16)
            }
            if p.cards > 0 {
                Button { addCards.toggle() } label: {
                    HStack(spacing: 11) {
                        PkgCheck(on: addCards)
                        VStack(alignment: .leading, spacing: 1) {
                            Text(L("إضافة بطاقاتها", "Add its flashcards")).font(Fonts.sans(14, .bold)).foregroundColor(Dlg.text)
                            Text(L("\(p.cards) بطاقة مع هذه المادة", "\(p.cards) cards come with this subject"))
                                .font(Fonts.sans(12)).foregroundColor(Dlg.sub)
                        }
                        Spacer(minLength: 0)
                    }
                    .padding(.vertical, 8).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .padding(.top, p.conflict ? 8 : 14)
            }
            HStack(spacing: 10) {
                DlgButton(label: L("إضافة", "Add"), primary: true) { SubjectPackage.resolve(p, merge: merge, addCards: addCards) }
                DlgButton(label: L("إلغاء", "Cancel"), primary: false) { app.subjectImportPending = nil }
            }
            .padding(.top, 12)
        }
        .padding(22)
        .frame(maxWidth: 440)
        .background(RoundedRectangle(cornerRadius: 24, style: .continuous).fill(Dlg.card))
        .overlay(RoundedRectangle(cornerRadius: 24, style: .continuous).stroke(Dlg.border, lineWidth: 1))
        .shadow(color: .black.opacity(0.22), radius: 18, y: 8)
    }
}

/// خيار في نوافذ المادة: زر دائري، عنوان، وصف، وسطر الحجم الملوّن؛ المختار بحد أزرق وخلفية زرقاء فاتحة.
struct PkgOption: View {
    let title: String
    let desc: String
    var size: String? = nil
    let selected: Bool
    var footer: AnyView? = nil
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(alignment: .top, spacing: 10) {
                Circle().strokeBorder(selected ? Lib.accent : Dlg.sub, lineWidth: selected ? 5 : 2)
                    .frame(width: 18, height: 18).padding(.top, 2)
                VStack(alignment: .leading, spacing: 0) {
                    Text(title).font(Fonts.sans(14.5, .bold)).foregroundColor(Dlg.text)
                    Text(desc).font(Fonts.sans(12)).foregroundColor(Dlg.sub).lineSpacing(3)
                        .fixedSize(horizontal: false, vertical: true).padding(.top, 3)
                    if let s = size {
                        Text(s).font(Fonts.sans(12, .bold)).foregroundColor(Lib.accentDeep).padding(.top, 4)
                    }
                    if let f = footer { f }
                }
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 14).padding(.vertical, 12)
            .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(selected ? Lib.accentSoft : .clear))
            .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).stroke(selected ? Lib.accent : Dlg.border, lineWidth: 1.5))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

/// حذف مادة: المادة فقط (تبقى المستندات والبطاقات بلا مادة) أو كل ما بداخلها، مع التراجع خلال 10 ثوانٍ.
struct DeleteSubjectSheet: View {
    @EnvironmentObject var app: AppController
    let name: String
    @State private var everything = true
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let docs = app.library.filter { inFolder($0.folder, name) }
        let maps = docs.filter { $0.isMap }.count
        let files = docs.count - maps
        let ids = Set(docs.map { $0.id })
        let cards = app.cards.filter { ($0.docId.map(ids.contains) ?? false) || ($0.docId == nil && inFolder($0.folder, name)) }.count
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 12) {
                PhIcon("ph_trash", Dlg.danger, 22)
                    .frame(width: 44, height: 44)
                    .background(Circle().fill(Dlg.danger.opacity(0.12)))
                VStack(alignment: .leading, spacing: 3) {
                    Text(L("حذف المادة «\(name)»؟", "Delete subject “\(name)”?")).font(Fonts.sans(19, .heavy)).foregroundColor(Dlg.text).lineLimit(2)
                    Text(L("اختر ماذا يحدث لما بداخلها", "Choose what happens to what’s inside it")).font(Fonts.sans(12.5)).foregroundColor(Dlg.sub)
                }
            }
            VStack(spacing: 10) {
                option(L("حذف المادة فقط", "Delete the subject only"),
                       L("المستندات تنتقل إلى «كل المستندات»، والبطاقات والخرائط الذهنية تبقى في «بلا مادة»",
                         "Documents move to All documents, cards and mind maps stay in “No subject”"),
                       selected: !everything, danger: false) { everything = false }
                option(L("حذف كل ما بداخلها", "Delete everything inside it"), L("يُحذف مع المادة:", "These are deleted with the subject:"),
                       selected: everything, danger: true, pills: [
                        ("ph_note", L("\(files) مستند", "\(files) documents")),
                        ("ph_cards", L("\(cards) بطاقة", "\(cards) cards")),
                        ("ph_mindmap", L("\(maps) خريطة ذهنية", "\(maps) mind maps"))
                       ]) { everything = true }
            }
            .padding(.top, 16)
            HStack(spacing: 6) {
                PhIcon("ph_undo", Dlg.sub, 14)
                Text(L("يمكنك التراجع خلال 10 ثوانٍ", "You can undo it for 10 seconds")).font(Fonts.sans(12)).foregroundColor(Dlg.sub)
            }
            .padding(.top, 12)
            HStack(spacing: 10) {
                Button {
                    dismiss()
                    app.deletingSubject = nil
                    if everything { app.deleteSubjectEverything(name) } else { app.deleteFolderWithUndo(name) }
                } label: {
                    Text(everything ? L("حذف كل شيء", "Delete everything") : L("حذف", "Delete"))
                        .font(Fonts.sans(15, .bold)).foregroundColor(.white)
                        .frame(maxWidth: .infinity).frame(height: 46)
                        .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Dlg.danger))
                        .contentShape(Rectangle())
                }
                .buttonStyle(PressScale())
                DlgButton(label: L("إلغاء", "Cancel"), primary: false) { app.deletingSubject = nil; dismiss() }
            }
            .padding(.top, 16)
        }
        .padding(22)
        .frame(maxWidth: 460)
        .background(RoundedRectangle(cornerRadius: 24, style: .continuous).fill(Dlg.card))
        .overlay(RoundedRectangle(cornerRadius: 24, style: .continuous).stroke(Dlg.border, lineWidth: 1))
        .shadow(color: .black.opacity(0.22), radius: 18, y: 8)
    }

    private func option(_ title: String, _ desc: String, selected: Bool, danger: Bool, pills: [(String, String)] = [],
                        action: @escaping () -> Void) -> some View {
        let accent = danger ? Dlg.danger : Dlg.primary
        return Button(action: action) {
            HStack(alignment: .top, spacing: 10) {
                Circle().strokeBorder(selected ? accent : Dlg.sub, lineWidth: selected ? 5 : 2)
                    .frame(width: 20, height: 20).padding(.top, 1)
                VStack(alignment: .leading, spacing: 3) {
                    Text(title).font(Fonts.sans(14.5, .bold)).foregroundColor(danger && selected ? Dlg.danger : Dlg.text)
                    Text(desc).font(Fonts.sans(12)).foregroundColor(Dlg.sub).lineSpacing(3).fixedSize(horizontal: false, vertical: true)
                    if !pills.isEmpty {
                        HStack(spacing: 8) {
                            ForEach(pills, id: \.1) { p in
                                HStack(spacing: 5) {
                                    PhIcon(p.0, Dlg.text, 14)
                                    Text(p.1).font(Fonts.sans(12, .bold)).foregroundColor(Dlg.text).lineLimit(1)
                                }
                                .padding(.horizontal, 10).padding(.vertical, 6)
                                .background(Capsule().fill(Dlg.secondary))
                            }
                        }
                        .padding(.top, 6)
                    }
                }
                Spacer(minLength: 0)
            }
            .padding(12)
            .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(selected ? accent.opacity(0.08) : .clear))
            .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).stroke(selected ? accent : Dlg.border, lineWidth: 1.5))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

/// «البطاقات» من قائمة «جديد»: كتابة بطاقة أو استيرادها من ملف.
struct CardsChoiceSheet: View {
    let onWrite: () -> Void
    let onImport: () -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(L("البطاقات", "Cards")).font(Fonts.sans(19, .heavy)).foregroundColor(Dlg.text)
            Text(L("كيف تريد إضافة البطاقات؟", "How do you want to add cards?")).font(Fonts.sans(12.5)).foregroundColor(Dlg.sub).padding(.top, 3)
            VStack(spacing: 10) {
                option("ph_pencil", L("اكتب بطاقة", "Write a card"),
                       L("السؤال والجواب بنفسك، واحفظها في مادة أو فرع أو ملف", "Type the question and the answer, and save it to a subject, folder or document"), onWrite)
                option("ph_cards_down", L("استيراد من ملف", "Import from a file"),
                       L("ملف يصنعه لك الذكاء الاصطناعي مثل ChatGPT أو Claude", "A file an AI like ChatGPT or Claude makes for you"), onImport)
            }
            .padding(.top, 16)
            Button { dismiss() } label: {
                Text(L("إلغاء", "Cancel")).font(Fonts.sans(13.5)).foregroundColor(Dlg.sub)
                    .frame(maxWidth: .infinity).padding(.vertical, 6).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .padding(.top, 10)
        }
        .padding(22)
        .frame(maxWidth: 440)
        .background(RoundedRectangle(cornerRadius: 24, style: .continuous).fill(Dlg.card))
        .overlay(RoundedRectangle(cornerRadius: 24, style: .continuous).stroke(Dlg.border, lineWidth: 1))
        .shadow(color: .black.opacity(0.22), radius: 18, y: 8)
    }

    private func option(_ icon: String, _ title: String, _ desc: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 14) {
                PhIcon(icon, CardTeal, 22).frame(width: 46, height: 46)
                    .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Lib.accentSoft))
                VStack(alignment: .leading, spacing: 3) {
                    Text(title).font(Fonts.sans(15, .bold)).foregroundColor(Dlg.text)
                    Text(desc).font(Fonts.sans(12)).foregroundColor(Dlg.sub).lineSpacing(3).fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 0)
                PhIcon("ph_caret_down", Dlg.sub, 16).rotationEffect(.degrees(I18n.english ? -90 : 90))
            }
            .padding(14)
            .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).stroke(Dlg.border, lineWidth: 1.5))
            .contentShape(Rectangle())
        }
        .buttonStyle(PressScale())
    }
}
