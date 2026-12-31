import SwiftUI

/// صفحة البحث الكاملة في المكتبة (مثل LibrarySearchPage في أندرويد): النتائج تتغير مع الكتابة
/// (المواد والمجلدات والملاحظات بالاسم)، و«داخل الملاحظات» يضيف نتائج النصوص مجمّعة حسب الملف.
struct LibrarySearchPage: View {
    @EnvironmentObject var app: AppController
    @Environment(\.dismiss) private var dismiss
    @State private var q = ""
    @State private var inside = false
    @State private var hits: [AppController.LibraryHit]? = nil
    @State private var busy = false
    @FocusState private var focused: Bool
    var initial = ""

    init(initial: String = "") {
        self.initial = initial
        _q = State(initialValue: initial)
    }

    private var query: String { q.trimmingCharacters(in: .whitespaces) }

    var body: some View {
        let folders = query.isEmpty ? [] : app.folderTree().filter { leafOf($0).localizedCaseInsensitiveContains(query) }
        let notes = query.isEmpty ? [] : app.library.filter { $0.name.localizedCaseInsensitiveContains(query) }
            .sorted { $0.activityAt > $1.activityAt }
        VStack(spacing: 0) {
            searchBar
            Divider().overlay(Lib.line)
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 0) {
                    if query.isEmpty {
                        hint(L("اكتب اسم موضوع أو مجلد أو ملاحظة", "Type the name of a topic, folder or note"))
                    } else if folders.isEmpty && notes.isEmpty && !inside {
                        hint(L("لا يوجد موضوع أو ملاحظة بهذا الاسم. جرّب «داخل الملاحظات».", "No topic or note with this name. Try “Inside notes”."))
                    }
                    if !folders.isEmpty {
                        sectionTitle(L("المواضيع والمجلدات", "Topics and folders"), folders.count)
                        ForEach(folders, id: \.self) { f in folderRow(f) }
                    }
                    if !notes.isEmpty {
                        sectionTitle(L("الملاحظات", "Notes"), notes.count)
                        ForEach(notes) { e in noteRow(e) }
                    }
                    if inside && !query.isEmpty { insideResults }
                }
                .padding(.horizontal, 24).padding(.bottom, 40)
                .frame(maxWidth: 820)
                .frame(maxWidth: .infinity)
            }
        }
        .background(Lib.bg.ignoresSafeArea())
        .environment(\.colorScheme, ThemeState.light ? .light : .dark)
        .onAppear { focused = true }
        // النصوص تُبحث بعد توقف الكتابة قليلًا
        .task(id: "\(inside)|\(query)") {
            guard inside, !query.isEmpty else { hits = nil; busy = false; return }
            busy = true
            try? await Task.sleep(nanoseconds: 400_000_000)
            guard !Task.isCancelled else { return }
            let asked = query
            app.searchLibrary(asked) { r in
                guard asked == query else { return }
                hits = r
                busy = false
            }
        }
        .onKeyPress(.escape) { dismiss(); return .handled }
    }

    private var searchBar: some View {
        HStack(spacing: 12) {
            Button { dismiss() } label: {
                Image(systemName: I18n.english ? "chevron.left" : "chevron.right")
                    .font(.system(size: 18, weight: .semibold)).foregroundColor(Lib.text)
                    .frame(width: 44, height: 44).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(L("رجوع", "Back"))
            HStack(spacing: 10) {
                PhIcon("ph_search", Lib.muted, 19)
                TextField("", text: $q, prompt: Text(L("ابحث في المكتبة", "Search the library")).foregroundColor(Lib.muted))
                    .font(Fonts.sans(16)).foregroundColor(Lib.text)
                    .focused($focused)
                    .submitLabel(.search)
                if !q.isEmpty {
                    Button { q = "" } label: { PhIcon("ph_close", Lib.muted, 16, L("مسح البحث", "Clear search")) }.buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 16).frame(height: 48)
            .background(Capsule().fill(Lib.card))
            .overlay(Capsule().stroke(focused ? Lib.accent : Lib.line, lineWidth: focused ? 1.5 : 1))
            Button { inside.toggle() } label: {
                HStack(spacing: 6) {
                    PhIcon("ph_search_all", inside ? .white : Lib.text, 18)
                    Text(L("داخل الملاحظات", "Inside notes")).font(Fonts.sans(14, inside ? .bold : .regular))
                        .foregroundColor(inside ? .white : Lib.text).lineLimit(1)
                }
                .padding(.horizontal, 14).frame(height: 48)
                .background(Capsule().fill(inside ? Lib.accentDeep : Lib.card))
                .overlay(Capsule().stroke(inside ? Color.clear : Lib.line, lineWidth: 1))
            }
            .buttonStyle(PressScale(scale: 0.96))
            .accessibilityAddTraits(inside ? .isSelected : [])
        }
        .padding(.horizontal, 20).padding(.vertical, 14)
    }

    private func hint(_ t: String) -> some View {
        Text(t).font(Fonts.sans(15)).foregroundColor(Lib.muted).multilineTextAlignment(.center)
            .frame(maxWidth: .infinity).padding(.top, 60)
    }

    private func sectionTitle(_ t: String, _ n: Int) -> some View {
        HStack(spacing: 8) {
            Text(t).font(Fonts.display(17)).foregroundColor(Lib.text)
            Text("\(n)").font(Fonts.sans(13)).foregroundColor(Lib.muted)
        }
        .padding(.top, 22).padding(.bottom, 8)
    }

    private func folderRow(_ f: String) -> some View {
        Button {
            app.libraryFolder = f
            app.libraryFilter = .all
            dismiss()
        } label: {
            HStack(spacing: 12) {
                SmallFolderIcon(section: f.contains("/"), color: app.folderColor(f), size: 26)
                VStack(alignment: .leading, spacing: 2) {
                    Text(highlighted(leafOf(f), query)).font(Fonts.sans(15, .bold)).foregroundColor(Lib.text).lineLimit(1)
                    if f.contains("/") { Text(folderLabel(parentOf(f))).font(Fonts.sans(12)).foregroundColor(Lib.muted).lineLimit(1) }
                }
                Spacer()
                Text("\(app.countIn(f))").font(Fonts.sans(13)).foregroundColor(Lib.muted)
            }
            .padding(.vertical, 10).padding(.horizontal, 12)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private func noteRow(_ e: DocEntry) -> some View {
        Button {
            dismiss()
            app.openDocument(e.id)
        } label: {
            HStack(spacing: 12) {
                NotebookCover(entry: e, compact: true).frame(width: 34, height: 44)
                VStack(alignment: .leading, spacing: 2) {
                    Text(highlighted(e.name, query)).font(Fonts.sans(15, .bold)).foregroundColor(Lib.text).lineLimit(1)
                    Text(e.folder.isEmpty ? L("بدون موضوع", "No topic") : folderLabel(e.folder))
                        .font(Fonts.sans(12)).foregroundColor(Lib.muted).lineLimit(1)
                }
                Spacer()
            }
            .padding(.vertical, 8).padding(.horizontal, 12)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    @ViewBuilder
    private var insideResults: some View {
        let groups = Self.group(hits ?? [])
        HStack(spacing: 8) {
            Text(L("داخل الملاحظات", "Inside notes")).font(Fonts.display(17)).foregroundColor(Lib.text)
            if busy { ProgressView().controlSize(.small) }
            else if let h = hits { Text("\(h.count)").font(Fonts.sans(13)).foregroundColor(Lib.muted) }
        }
        .padding(.top, 22).padding(.bottom, 8)
        if !busy, hits?.isEmpty == true {
            Text(L("لا توجد نتائج داخل النصوص", "No results inside the text")).font(Fonts.sans(14)).foregroundColor(Lib.muted).padding(.vertical, 8)
        }
        ForEach(groups, id: \.docId) { g in
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 12) {
                    if let e = app.entry(g.docId) { NotebookCover(entry: e, compact: true).frame(width: 34, height: 44) }
                    VStack(alignment: .leading, spacing: 2) {
                        Text(g.name).font(Fonts.sans(15, .bold)).foregroundColor(Lib.text).lineLimit(1)
                        let folder = app.entry(g.docId)?.folder ?? ""
                        Text(folder.isEmpty ? L("بدون موضوع", "No topic") : folderLabel(folder)).font(Fonts.sans(12)).foregroundColor(Lib.muted).lineLimit(1)
                    }
                    Spacer()
                    Text(L("\(g.hits.count) نتيجة", "\(g.hits.count) matches")).font(Fonts.sans(12, .bold)).foregroundColor(Lib.accentDeep)
                        .padding(.horizontal, 8).padding(.vertical, 4)
                        .background(Capsule().fill(Lib.accent.opacity(0.14)))
                }
                .padding(12)
                ForEach(g.hits) { h in
                    Button {
                        dismiss()
                        app.openAt(h.docId, h.page, query: query)
                    } label: {
                        HStack(alignment: .top, spacing: 10) {
                            Text(L("ص \(h.page + 1)", "p. \(h.page + 1)")).font(Fonts.sans(11, .bold)).foregroundColor(Lib.text)
                                .padding(.horizontal, 7).padding(.vertical, 3)
                                .background(RoundedRectangle(cornerRadius: 6).fill(Lib.line))
                            Text(highlighted(h.snippet, query)).font(Fonts.sans(14)).foregroundColor(Lib.text).lineLimit(2)
                                .frame(maxWidth: .infinity, alignment: .leading)
                        }
                        .padding(.horizontal, 12).padding(.vertical, 8)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.bottom, 6)
            .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(Lib.card))
            .roundedBorder(Lib.line, radius: 16)
            .padding(.bottom, 10)
        }
    }

    struct HitGroup { let docId: String; let name: String; let hits: [AppController.LibraryHit] }

    /// نتائج النصوص مجمّعة حسب الملف (بترتيب أول ظهور)، وصفحات كل ملف بالترتيب.
    static func group(_ hits: [AppController.LibraryHit]) -> [HitGroup] {
        var order: [String] = []
        var by: [String: [AppController.LibraryHit]] = [:]
        for h in hits {
            if by[h.docId] == nil { order.append(h.docId) }
            by[h.docId, default: []].append(h)
        }
        return order.map { id in
            let list = by[id]!.sorted { $0.page < $1.page }
            return HitGroup(docId: id, name: list[0].docName, hits: list)
        }
    }

    /// مواضع الكلمة في النص (بلا اعتبار لحالة الأحرف أو التشكيل).
    static func matchRanges(_ text: String, _ q: String) -> [Range<String.Index>] {
        guard !q.isEmpty else { return [] }
        var out: [Range<String.Index>] = []
        var from = text.startIndex
        while from < text.endIndex,
              let r = text.range(of: q, options: [.caseInsensitive, .diacriticInsensitive], range: from..<text.endIndex) {
            out.append(r)
            from = r.upperBound
        }
        return out
    }

    private func highlighted(_ text: String, _ q: String) -> AttributedString {
        var a = AttributedString(text)
        for r in Self.matchRanges(text, q) {
            guard let lo = AttributedString.Index(r.lowerBound, within: a), let hi = AttributedString.Index(r.upperBound, within: a) else { continue }
            a[lo..<hi].backgroundColor = Color(hex: 0xFFF59E0B).opacity(0.35)
            a[lo..<hi].font = Fonts.sans(14, .bold)
        }
        return a
    }
}
