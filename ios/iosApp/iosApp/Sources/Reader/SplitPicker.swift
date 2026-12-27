import SwiftUI

/// «فتح جنبًا إلى جنب»: قائمة المستندات مع خانة بحث بالاسم أو الموضوع؛ لمسة واحدة تفتح المستند بجانب الحالي.
struct SplitPickerSheet: View {
    @EnvironmentObject var app: AppController
    /// المستند المفتوح: لا يظهر في القائمة.
    let current: String
    let onPick: (String) -> Void
    @State private var query = SplitPickerSheet.demoQuery
    @FocusState private var focused: Bool
    @Environment(\.dismiss) private var dismiss
    /// لقطات العرض: كلمة مكتوبة في خانة البحث.
    static var demoQuery = ""

    /// المستندات المعروضة: الأحدث أولًا، بلا الخرائط ولا المقفلة ولا المفتوح الآن، وما يطابق اسمه أو موضوعه.
    static func matches(_ library: [DocEntry], current: String, unlocked: Set<String>, query: String) -> [DocEntry] {
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines)
        return library
            .filter { $0.id != current && !$0.isMap && (!$0.locked || unlocked.contains($0.id)) }
            .filter { q.isEmpty || has($0.name, q) || has(folderLabel($0.folder), q) }
            .sorted { $0.activityAt > $1.activityAt }
    }

    private static func has(_ t: String, _ q: String) -> Bool {
        t.range(of: q, options: [.caseInsensitive, .diacriticInsensitive]) != nil
    }

    var body: some View {
        let docs = Self.matches(app.library, current: current, unlocked: Set(app.unlocked), query: query)
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 14) {
                PhIcon("ph_split", Palette.textPrimary, 30).frame(width: 36)
                VStack(alignment: .leading, spacing: 2) {
                    Text(L("فتح جنبًا إلى جنب", "Open side by side")).font(Fonts.display(21)).foregroundColor(Palette.textPrimary)
                    Text(L("اختر المستند الثاني", "Choose the second document")).font(Fonts.sans(13)).foregroundColor(Palette.textSecondary)
                }
                Spacer(minLength: 8)
                CloseButton { dismiss() }.accessibilityIdentifier("split-picker-close")
            }
            .padding(.top, 24)
            searchField.padding(.top, 16)
            if docs.isEmpty {
                VStack(spacing: 6) {
                    Text(L("لا توجد مستندات", "No documents found")).font(Fonts.sans(16, .bold)).foregroundColor(Palette.textPrimary)
                    Text(L("جرّب اسمًا أو موضوعًا آخر.", "Try another name or topic.")).font(Fonts.sans(14)).foregroundColor(Palette.textSecondary)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 0) {
                        ForEach(docs) { row($0) }
                    }
                    .padding(.top, 10).padding(.bottom, 40)
                }
                .scrollDismissesKeyboard(.immediately)
                // القائمة تتلاشى عند أسفل النافذة: بقيتها بالتمرير
                .mask(VStack(spacing: 0) {
                    Color.black
                    LinearGradient(colors: [.black, .clear], startPoint: .top, endPoint: .bottom).frame(height: 44)
                })
            }
        }
        .padding(.horizontal, 28)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .background(Palette.surface)
        .onAppear { Self.demoQuery = "" }
    }

    private var fieldFill: Color { ThemeState.light ? Color(hex: 0xFFF4F8FF) : Color(hex: 0xFF1C1F26) }
    private var fieldLine: Color { focused ? Palette.gold : (ThemeState.light ? Color(hex: 0xFFBFD3F2) : Color(hex: 0xFF343A46)) }

    private var searchField: some View {
        HStack(spacing: 12) {
            PhIcon("ph_search", query.isEmpty ? Palette.textSecondary : Palette.textPrimary, 20)
            TextField("", text: $query, prompt: Text(L("ابحث بالاسم أو الموضوع", "Search by name or topic")).foregroundColor(Palette.textSecondary))
                .font(Fonts.sans(16)).foregroundColor(Palette.textPrimary).tint(Palette.gold)
                .autocorrectionDisabled()
                .focused($focused)
                .submitLabel(.search)
                .accessibilityIdentifier("split-search")
            if !query.isEmpty {
                Button { query = "" } label: {
                    PhIcon("ph_close", Palette.textPrimary, 15, L("مسح البحث", "Clear search")).frame(width: 36, height: 44).contentShape(Rectangle())
                }
            }
        }
        .padding(.leading, 16).padding(.trailing, 8).frame(height: 50)
        .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(fieldFill))
        .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).stroke(fieldLine, lineWidth: 1))
        .contentShape(Rectangle())
        .onTapGesture { focused = true }
    }

    private func row(_ e: DocEntry) -> some View {
        let when = formatRelative(e.activityAt)
        return Button {
            focused = false
            dismiss()
            onPick(e.id)
        } label: {
            HStack(spacing: 16) {
                NotebookCover(entry: e, compact: true).frame(width: 48, height: 62)
                VStack(alignment: .leading, spacing: 3) {
                    Text(marked(e.name)).font(Fonts.sans(16, .bold)).foregroundColor(Palette.textPrimary).lineLimit(1)
                    HStack(spacing: 0) {
                        if !e.folder.isEmpty { Text(marked(folderLabel(e.folder))).lineLimit(1); Text(" · ") }
                        Text(when).lineLimit(1).layoutPriority(1)
                    }
                    .font(Fonts.sans(13)).foregroundColor(Palette.textSecondary)
                }
                Spacer(minLength: 0)
            }
            .padding(.vertical, 8)
            .contentShape(Rectangle())
        }
        .buttonStyle(PressScale(scale: 0.98))
        .accessibilityIdentifier("split-doc-" + e.name)
    }

    /// ما يطابق البحث بخلفية زرقاء.
    private func marked(_ t: String) -> AttributedString {
        var a = AttributedString(t)
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines)
        for r in LibrarySearchPage.matchRanges(t, q) {
            guard let lo = AttributedString.Index(r.lowerBound, within: a), let hi = AttributedString.Index(r.upperBound, within: a) else { continue }
            a[lo..<hi].backgroundColor = ThemeState.light ? Color(hex: 0xFFC9DCF9) : Color(hex: 0xFF27477C)
        }
        return a
    }
}
