import SwiftUI
import UniformTypeIdentifiers

/// نافذة «استيراد بطاقات»: نسخ الموجّه، ثم اختيار ملف أو لصق نص، ثم معاينة واختيار المادة.
struct CardImportSheet: View {
    @EnvironmentObject var app: AppController
    let initialFolder: String

    private enum Stage { case start, paste, preview }
    @State private var stage = Stage.start
    @State private var copied = false
    @State private var pasted = ""
    @State private var parsed: CardImport.Parsed? = nil
    @State private var source = ""
    @State private var folder = ""
    @State private var picking = false
    @State private var loading = false
    @Environment(\.dismiss) private var dismiss

    /// لصور المعاينة: يفتح النافذة على المعاينة بهذا النص.
    static var demoText: String? = nil

    /// امتدادات النصوص التي يصنعها الذكاء الاصطناعي أو Anki أو Excel.
    static let types: [UTType] = [.plainText, .commaSeparatedText, .tabSeparatedText, .utf8PlainText, .text, .data]

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            switch stage {
            case .start: startView
            case .paste: pasteView
            case .preview: previewView
            }
        }
        .padding(22)
        .frame(maxWidth: 460)
        .background(RoundedRectangle(cornerRadius: 24, style: .continuous).fill(Dlg.card))
        .overlay(RoundedRectangle(cornerRadius: 24, style: .continuous).stroke(Dlg.border, lineWidth: 1))
        .shadow(color: .black.opacity(0.22), radius: 18, y: 8)
        .onAppear {
            folder = String(initialFolder.split(separator: "/").first ?? "")
            if let t = Self.demoText { Self.demoText = nil; show(CardImport.parse(t), from: "cards.txt") }
        }
        .fileImporter(isPresented: $picking, allowedContentTypes: Self.types) { r in
            guard case .success(let url) = r else { return }
            loading = true
            DispatchQueue.global(qos: .userInitiated).async {
                let p = CardImport.read(url).map { CardImport.parse($0) }
                DispatchQueue.main.async {
                    loading = false
                    if let p = p { show(p, from: url.lastPathComponent) }
                    else { app.say(.error, L("تعذرت قراءة الملف", "Could not read the file")) }
                }
            }
        }
    }

    private func show(_ p: CardImport.Parsed, from: String) {
        guard !p.cards.isEmpty else {
            app.say(.error, L("لم أجد بطاقات بالشكل «السؤال | الجواب» في هذا النص", "No cards in the form “Question | Answer” were found"))
            return
        }
        parsed = p
        source = from
        withAnimation(.easeOut(duration: 0.15)) { stage = .preview }
    }

    // MARK: البداية

    @ViewBuilder private var startView: some View {
        title(L("استيراد بطاقات", "Import cards"),
              L("من ملف يصنعه لك الذكاء الاصطناعي مثل ChatGPT أو Claude", "From a file an AI like ChatGPT or Claude makes for you"))
        step(1, L("انسخ الموجّه", "Copy the prompt"),
             L("افتح الذكاء الاصطناعي، أرفق ملف المحاضرة، والصق الموجّه. سيعطيك ملف cards.txt.",
               "Open the AI, attach your lecture file and paste the prompt. It will give you a cards.txt file.")) {
            DlgButton(label: L("نسخ الموجّه", "Copy the prompt"), primary: true) {
                UIPasteboard.general.string = CardImport.prompt()
                copied = true
            }
        }
        if copied {
            Text(L("✓ نُسخ الموجّه", "✓ Prompt copied"))
                .font(Fonts.sans(12, .bold)).foregroundColor(Color(hex: 0xFF2E9E5B))
                .padding(.bottom, 8).padding(.leading, 4)
        }
        step(2, L("أضف البطاقات", "Add the cards"),
             L("اختر الملف الذي أعطاك إياه، أو الصق النص إن كتبه في المحادثة.",
               "Choose the file it gave you, or paste the text if it wrote it in the chat.")) {
            HStack(spacing: 8) {
                DlgButton(label: loading ? L("جارٍ القراءة…", "Reading…") : L("اختيار ملف", "Choose file"),
                          primary: true, enabled: !loading) { picking = true }
                DlgButton(label: L("لصق النص", "Paste text"), primary: false) {
                    // ما في الحافظة يُوضع جاهزًا إن لم يكن الموجّه نفسه
                    let clip = UIPasteboard.general.string ?? ""
                    if pasted.isEmpty && clip != CardImport.prompt() { pasted = clip }
                    stage = .paste
                }
            }
        }
        Button { dismiss() } label: {
            Text(L("إلغاء", "Cancel")).font(Fonts.sans(13.5)).foregroundColor(Dlg.sub)
                .frame(maxWidth: .infinity).padding(.vertical, 6).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .padding(.top, 4)
    }

    // MARK: اللصق

    @ViewBuilder private var pasteView: some View {
        title(L("لصق البطاقات", "Paste cards"), L("كل سطر: السؤال | الجواب", "One per line: Question | Answer"))
        ZStack(alignment: .topLeading) {
            TextEditor(text: $pasted)
                .font(Fonts.sans(14)).foregroundColor(Dlg.text)
                .scrollContentBackground(.hidden)
                .frame(minHeight: 180, maxHeight: 320)
            if pasted.isEmpty {
                Text(L("الصق هنا ما كتبه الذكاء الاصطناعي", "Paste what the AI wrote here"))
                    .font(Fonts.sans(14)).foregroundColor(Dlg.sub.opacity(0.8))
                    .padding(.top, 8).padding(.leading, 5).allowsHitTesting(false)
            }
        }
        .padding(8)
        .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Dlg.field))
        .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).stroke(Dlg.border, lineWidth: 1))
        HStack(spacing: 10) {
            DlgButton(label: L("رجوع", "Back"), primary: false) { stage = .start }
            DlgButton(label: L("متابعة", "Continue"), primary: true,
                      enabled: !pasted.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty) {
                show(CardImport.parse(pasted), from: L("النص الملصق", "pasted text"))
            }
        }
        .padding(.top, 16)
    }

    // MARK: المعاينة

    @ViewBuilder private var previewView: some View {
        if let p = parsed {
            let existing = app.countExistingCards(p.cards, folder: folder)
            let dupInFile = p.cards.count - Set(p.cards.map { CardImport.key($0.0, $0.1) }).count
            let toAdd = max(0, p.cards.count - existing - dupInFile)
            title(L("\(p.cards.count) بطاقة جاهزة", "\(p.cards.count) cards ready"), L("من ", "From ") + source)
            Text(L("المادة", "Subject")).font(Fonts.sans(13)).foregroundColor(Dlg.sub)
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6) {
                    chip(L("بلا مادة", "No subject"), folder.isEmpty) { folder = "" }
                    ForEach(app.folders, id: \.self) { f in chip(f, folder == f) { folder = f } }
                }
            }
            .padding(.top, 6).padding(.bottom, 12)
            ScrollView {
                VStack(spacing: 7) {
                    ForEach(Array(p.cards.prefix(5).enumerated()), id: \.offset) { _, c in
                        VStack(alignment: .leading, spacing: 3) {
                            Text(c.0).font(Fonts.sans(13.5, .bold)).foregroundColor(Dlg.text).lineLimit(3)
                            Text(c.1).font(Fonts.sans(12.5)).foregroundColor(Dlg.sub).lineLimit(3)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.horizontal, 12).padding(.vertical, 9)
                        .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).stroke(Dlg.border, lineWidth: 1))
                    }
                }
            }
            .frame(maxHeight: 300).fixedSize(horizontal: false, vertical: true)
            if p.cards.count > 5 {
                Text(L("و\(p.cards.count - 5) غيرها", "and \(p.cards.count - 5) more"))
                    .font(Fonts.sans(13)).foregroundColor(Dlg.sub).padding(.top, 2).padding(.bottom, 6)
            }
            let notes: [String] = [
                p.skipped > 0 ? L("تُخطي \(p.skipped) سطر لم يُفهم", "Skipped \(p.skipped) line(s) that couldn’t be read") : nil,
                existing + dupInFile > 0 ? L("\(existing + dupInFile) مكررة لا تُضاف مرتين", "\(existing + dupInFile) duplicate(s) won’t be added twice") : nil,
            ].compactMap { $0 }
            if !notes.isEmpty {
                Text(notes.joined(separator: " · ")).font(Fonts.sans(12))
                    .foregroundColor(ThemeState.light ? Color(hex: 0xFFB26A00) : Color(hex: 0xFFE0A040))
                    .padding(.top, 2).padding(.bottom, 10)
            }
            HStack(spacing: 10) {
                DlgButton(label: L("رجوع", "Back"), primary: false) { stage = .start }
                DlgButton(label: L("إضافة \(toAdd) بطاقة", "Add \(toAdd) cards"), primary: true, enabled: toAdd > 0) {
                    guard Premium.shared.require(.cards) else { return }
                    let n = app.addCardsMany(p.cards, folder: folder)
                    app.say(.done, folder.isEmpty ? L("أُضيفت \(n) بطاقة", "Added \(n) cards")
                                                  : L("أُضيفت \(n) بطاقة إلى \(folder)", "Added \(n) cards to \(folder)"))
                    dismiss()
                }
            }
            .padding(.top, 6)
        }
    }

    // MARK: أجزاء

    @ViewBuilder private func title(_ t: String, _ s: String) -> some View {
        Text(t).font(Fonts.sans(19, .heavy)).foregroundColor(Dlg.text)
        Text(s).font(Fonts.sans(12.5)).foregroundColor(Dlg.sub).lineLimit(2).padding(.top, 3).padding(.bottom, 14)
    }

    private func step<C: View>(_ n: Int, _ t: String, _ desc: String, @ViewBuilder content: () -> C) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 8) {
                Text("\(n)").font(Fonts.sans(12, .bold)).foregroundColor(.white)
                    .frame(width: 22, height: 22).background(Circle().fill(Lib.accent))
                Text(t).font(Fonts.sans(14.5, .bold)).foregroundColor(Dlg.text)
            }
            Text(desc).font(Fonts.sans(12)).foregroundColor(Dlg.sub).lineSpacing(4)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.top, 6).padding(.bottom, 10)
            content()
        }
        .padding(.horizontal, 14).padding(.vertical, 12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).stroke(Dlg.border, lineWidth: 1.5))
        .padding(.bottom, 10)
    }

    private func chip(_ label: String, _ on: Bool, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(label).font(Fonts.sans(13, on ? .bold : .regular)).lineLimit(1).fixedSize()
                .foregroundColor(on ? .white : Dlg.text)
                .padding(.horizontal, 12).padding(.vertical, 6)
                .background(Capsule().fill(on ? Lib.accent : Color.clear))
                .overlay(Capsule().stroke(on ? Lib.accent : Dlg.border, lineWidth: 1))
        }
        .buttonStyle(.plain)
    }
}
