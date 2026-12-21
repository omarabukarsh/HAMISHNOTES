import SwiftUI

// نافذة البطاقات (CardsUi.kt في أندرويد): تملأ الشاشة، فيها التنقل بين المواضيع (المواد ← الفروع ← الملفات)،
// وشريط التقدّم، والبطاقة، وأزرار التعديل والصعبة والحذف. وفيها «حفظ في» لاختيار مكان البطاقة الجديدة.

/// مكان بطاقات: كل البطاقات، أو الصعبة، أو مادة/مجلد ("" = بلا مادة)، أو مستند.
enum CardPlace: Hashable {
    case all, hard
    case folder(String)
    case doc(String)

    var savable: Bool {
        switch self {
        case .folder, .doc: return true
        default: return false
        }
    }

    /// من قيمة openDeck: "*" للكل، "doc:<id>" لمستند، وإلا مسار مادة.
    init(deck: String?) {
        guard let d = deck, d != "*" else { self = .all; return }
        if d.hasPrefix("doc:") { self = .doc(String(d.dropFirst(4))) } else { self = .folder(d) }
    }
}

extension AppController {
    /// مجلد البطاقة: مجلد مستندها إن كانت من ملف، وإلا مجلدها.
    func cardPath(_ c: Card) -> String {
        if let d = c.docId, let e = entry(d) { return e.folder }
        return c.folder
    }

    func matches(_ p: CardPlace, _ c: Card) -> Bool {
        switch p {
        case .all: return true
        case .hard: return c.starred
        case .folder(let k): let path = cardPath(c); return k.isEmpty ? path.isEmpty : inFolder(path, k)
        case .doc(let id): return c.docId == id
        }
    }

    func placeLabel(_ p: CardPlace) -> String {
        switch p {
        case .all: return L("كل البطاقات", "All cards")
        case .hard: return L("البطاقات الصعبة في كل مكان", "Hard cards everywhere")
        case .folder(let k): return k.isEmpty ? L("بلا مادة", "No subject") : folderLabel(k)
        case .doc(let id):
            guard let d = entry(id) else { return L("ملف", "Document") }
            return d.folder.isEmpty ? d.name : folderLabel(d.folder) + " › " + d.name
        }
    }

    func placeShort(_ p: CardPlace) -> String {
        switch p {
        case .folder(let k): return k.isEmpty ? L("بلا مادة", "No subject") : leafOf(k)
        case .doc(let id): return entry(id)?.name ?? L("ملف", "Document")
        default: return placeLabel(p)
        }
    }

    /// يضيف بطاقة في المكان المختار: مادة/مجلد (بلا ملف) أو ملف (تصبح من بطاقات الملف).
    func addCard(front: String, back: String, to p: CardPlace) {
        switch p {
        case .doc(let id): addCard(front: front, back: back, folder: entry(id)?.folder ?? "", docId: id, source: entry(id)?.name ?? "")
        case .folder(let k): addCard(front: front, back: back, folder: k)
        default: addCard(front: front, back: back, folder: "")
        }
    }
}

private func placeIcon(_ p: CardPlace) -> String {
    switch p {
    case .doc: return "ph_note"
    case .folder: return "ph_folder"
    case .hard: return "ph_star"
    case .all: return "ph_cards"
    }
}

/// قائمة المواضيع: المواد، والسهم يفتح فروعها ثم ملفاتها. showAll يضيف «كل البطاقات» و«الصعبة».
struct CardPlaceList: View {
    @EnvironmentObject var app: AppController
    let selected: CardPlace?
    var showAll = false
    var counts: ((CardPlace) -> Int)? = nil
    var docFilter: (DocEntry) -> Bool = { _ in true }
    let onPick: (CardPlace) -> Void
    @State private var open: Set<String> = []

    var body: some View {
        let docsBy = Dictionary(grouping: app.library.filter { !$0.isMap && docFilter($0) }, by: { $0.folder })
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                if showAll {
                    row(.all, L("كل البطاقات", "All cards"), depth: 0, caret: nil)
                    row(.hard, L("البطاقات الصعبة في كل مكان", "Hard cards everywhere"), depth: 0, caret: nil)
                }
                row(.folder(""), L("بلا مادة", "No subject"), depth: 0, caret: nil)
                Rectangle().fill(Dlg.border).frame(height: 1).padding(.horizontal, 14).padding(.vertical, 5)
                Text(L("المواد", "SUBJECTS")).font(Fonts.sans(11, .heavy)).kerning(1).foregroundColor(Dlg.sub)
                    .padding(.leading, 16).padding(.top, 8).padding(.bottom, 4)
                ForEach(tree(docsBy), id: \.0) { item in
                    switch item.1 {
                    case .folder(let path):
                        let hasInside = !app.childrenOf(path).isEmpty || !(docsBy[path] ?? []).isEmpty
                        row(.folder(path), leafOf(path), depth: item.2, caret: hasInside ? open.contains(path) : nil) {
                            withAnimation(Motion.enter) { if open.contains(path) { open.remove(path) } else { open.insert(path) } }
                        }
                    case .doc(let id):
                        row(.doc(id), app.entry(id)?.name ?? "", depth: item.2, caret: nil)
                    default: EmptyView()
                    }
                }
            }
            .padding(.vertical, 6)
        }
        .frame(width: 360)
        .frame(maxHeight: 520)
        .fixedSize(horizontal: false, vertical: true)
        .background(Dlg.card)
        .onAppear { open = initialOpen() }
    }

    /// المكان المختار يظهر مفتوحًا مع كل ما فوقه.
    private func initialOpen() -> Set<String> {
        var s = Set<String>()
        var p = ""
        switch selected {
        case .folder(let k)?: p = parentOf(k)
        case .doc(let id)?: let f = app.entry(id)?.folder ?? ""; if !f.isEmpty { s.insert(f) }; p = parentOf(f)
        default: break
        }
        while !p.isEmpty { s.insert(p); p = parentOf(p) }
        return s
    }

    /// العناصر الظاهرة بالترتيب: (معرّف، المكان، العمق).
    private func tree(_ docsBy: [String: [DocEntry]]) -> [(String, CardPlace, Int)] {
        var out: [(String, CardPlace, Int)] = []
        func add(_ path: String, _ depth: Int) {
            out.append(("f:" + path, .folder(path), depth))
            guard open.contains(path) else { return }
            for k in app.childrenOf(path) { add(k, depth + 1) }
            for d in docsBy[path] ?? [] { out.append(("d:" + d.id, .doc(d.id), depth + 1)) }
        }
        for f in app.folders { add(f, 0) }
        return out
    }

    private func row(_ place: CardPlace, _ label: String, depth: Int, caret: Bool?, onCaret: @escaping () -> Void = {}) -> some View {
        let sel = place == selected
        let isFolder: Bool = { if case .folder = place { return true } else { return false } }()
        return HStack(spacing: 0) {
            if let c = caret {
                Button(action: onCaret) {
                    PhIcon("ph_caret_down", Dlg.sub, 14)
                        .rotationEffect(.degrees(c ? 0 : (I18n.english ? -90 : 90)))
                        .frame(width: 22, height: 22).contentShape(Circle())
                }
                .buttonStyle(.plain)
                .padding(.trailing, 4)
            } else if depth > 0 || isFolder {
                Spacer().frame(width: 26)
            }
            PhIcon(placeIcon(place), sel ? Lib.accentDeep : Dlg.sub, 16)
            Text(label).font(Fonts.sans(14, sel ? .heavy : .regular)).foregroundColor(sel ? Lib.accentDeep : Dlg.text)
                .lineLimit(1).padding(.leading, 9)
            Spacer(minLength: 8)
            if let n = counts?(place) {
                Text("\(n)").font(Fonts.sans(12, .semibold)).foregroundColor(Dlg.sub)
            }
            if sel { PhIcon("ph_check", Lib.accentDeep, 16).padding(.leading, 6) }
        }
        .padding(.leading, 10 + CGFloat(depth) * 22).padding(.trailing, 10).padding(.vertical, 9)
        .background(RoundedRectangle(cornerRadius: 9, style: .continuous).fill(sel ? Lib.accentSoft : .clear))
        .contentShape(Rectangle())
        .onTapGesture { onPick(place) }
        .padding(.horizontal, 6)
    }
}

/// زر يعرض مكان الحفظ كاملًا ويفتح قائمة المواضيع.
struct CardPlaceField: View {
    @EnvironmentObject var app: AppController
    let place: CardPlace
    let label: String
    var showAll = false
    let onPick: (CardPlace) -> Void
    @State private var open = false

    var body: some View {
        Button { open = true } label: {
            HStack(spacing: 10) {
                PhIcon(placeIcon(place), Lib.accentDeep, 18)
                VStack(alignment: .leading, spacing: 1) {
                    Text(label).font(Fonts.sans(11, .semibold)).foregroundColor(Dlg.sub)
                    Text(app.placeLabel(place)).font(Fonts.sans(14, .bold)).foregroundColor(Dlg.text).lineLimit(2)
                }
                Spacer(minLength: 0)
                PhIcon(open ? "ph_caret_up" : "ph_caret_down", Dlg.sub, 16)
            }
            .padding(.horizontal, 12).padding(.vertical, 10)
            .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Dlg.card))
            .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).stroke(open ? Dlg.primary : Dlg.border, lineWidth: 1.5))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .popover(isPresented: $open) {
            CardPlaceList(selected: place, showAll: showAll) { p in onPick(p); open = false }
                .environmentObject(app)
                .presentationCompactAdaptation(.popover)
        }
    }
}

/// بطاقة جديدة: السؤال والجواب، و«حفظ في» مادة أو فرع أو ملف.
struct NewCardSheet: View {
    @EnvironmentObject var app: AppController
    let initial: CardPlace
    @State private var front = ""
    @State private var back = ""
    @State private var place: CardPlace = .folder("")
    @State private var added = 0
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let ok = !front.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && !back.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 14) {
                PhIcon("ph_pencil", CardTeal, 22).frame(width: 44, height: 44)
                    .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Lib.accentSoft))
                VStack(alignment: .leading, spacing: 2) {
                    Text(L("بطاقة جديدة", "New card") + (added > 0 ? L(" · أُضيفت \(added)", " · \(added) added") : ""))
                        .font(Fonts.sans(18, .heavy)).foregroundColor(Dlg.text)
                    Text(L("اكتب السؤال والجواب", "Type the question and the answer")).font(Fonts.sans(12.5)).foregroundColor(Dlg.sub)
                }
            }
            OutlinedField(label: L("العنوان (الوجه)", "Title (front)"), text: $front, multiline: true).padding(.top, 14)
            OutlinedField(label: L("المحتوى (الظهر)", "Content (back)"), text: $back, multiline: true, minHeight: 110, autoFocus: false).padding(.top, 8)
            Text(L("حفظ في", "SAVE TO")).font(Fonts.sans(12, .bold)).foregroundColor(Dlg.sub).padding(.top, 16).padding(.bottom, 6).padding(.leading, 2)
            CardPlaceField(place: place, label: L("مادة أو فرع أو ملف", "Subject, folder or document")) { if $0.savable { place = $0 } }
            Text(L("اختر مادة أو فرعًا لتكون من بطاقاته، أو ملفًا لتصبح من بطاقات الملف",
                   "Pick a subject or a folder for its cards, or a document to make it that document’s card"))
                .font(Fonts.sans(12)).foregroundColor(Dlg.sub).padding(.top, 8).fixedSize(horizontal: false, vertical: true)
            HStack(spacing: 10) {
                DlgButton(label: L("إغلاق", "Close"), primary: false) { dismiss() }
                DlgButton(label: L("حفظ وإضافة أخرى", "Save and add another"), primary: true, enabled: ok) {
                    guard Premium.shared.require(.cards) else { return }
                    app.addCard(front: front.trimmingCharacters(in: .whitespacesAndNewlines),
                                back: back.trimmingCharacters(in: .whitespacesAndNewlines), to: place)
                    added += 1
                    front = ""
                    back = ""
                }
            }
            .padding(.top, 18)
        }
        .padding(22)
        .frame(maxWidth: 520)
        .background(RoundedRectangle(cornerRadius: 24, style: .continuous).fill(Dlg.card))
        .overlay(RoundedRectangle(cornerRadius: 24, style: .continuous).stroke(Dlg.border, lineWidth: 1))
        .shadow(color: .black.opacity(0.22), radius: 18, y: 8)
        .onAppear { place = initial.savable ? initial : .folder("") }
    }
}

/// نافذة البطاقات: تملأ الشاشة. كل تعديل يُحفظ في مكان البطاقة الأصلي.
struct CardsScreen: View {
    @EnvironmentObject var app: AppController
    let initial: CardPlace
    @State private var place: CardPlace = .all
    @State private var hardOnly = false
    @State private var shuffled: [String]? = nil
    @State private var flipped: Set<String> = []
    @State private var page = 0
    @State private var adding = false
    @State private var importing = false
    @State private var editing: Card? = nil
    @State private var deleting = false
    @State private var topics = false
    @Environment(\.dismiss) private var dismiss

    /// لقطات المحاكي: "topics" أو "delete" أو "add" أو "undo" أو "flip".
    static var demoOpen: String? = nil

    private var loaded: [Card] { app.cards.filter { app.matches(place, $0) } }

    private var deck: [Card] {
        let base = loaded.filter { !hardOnly || $0.starred }
        guard let order = shuffled else { return base }
        let head = order.compactMap { id in base.first { $0.id == id } }
        return head + base.filter { !order.contains($0.id) }
    }

    private func restart() { flipped = []; page = 0 }

    var body: some View {
        let cards = deck
        let cur = cards.indices.contains(page) ? cards[page] : nil
        GeometryReader { g in
            let narrow = g.size.width < 640
            VStack(alignment: .leading, spacing: 0) {
                header(cards, narrow: narrow)
                if narrow {
                    ScrollView(.horizontal, showsIndicators: false) { buttons(cards) }.padding(.top, 10)
                }
                progress(cards.count)
                if cards.isEmpty {
                    Text(hardOnly || place == .hard
                         ? L("لا توجد بطاقات مميزة بنجمة هنا. اضغط «صعبة» على أي بطاقة لتظهر هنا.", "No hard cards here. Tap “Mark hard” on any card to see it here.")
                         : L("لا توجد بطاقات هنا بعد. اضغط «بطاقة جديدة»، أو حدد نصًا في المستند أو الملخص واختر «اجعله بطاقة».",
                             "No cards here yet. Tap “New card”, or select text in a document or summary and choose “Make it a card”."))
                        .font(Fonts.sans(15)).foregroundColor(Lib.muted).multilineTextAlignment(.center).lineSpacing(6)
                        .frame(maxWidth: 460).frame(maxWidth: .infinity, maxHeight: .infinity)
                } else {
                    TabView(selection: $page) {
                        ForEach(Array(cards.enumerated()), id: \.element.id) { i, c in
                            BigFlipCard(card: c, source: source(c), showSource: !isDoc, flipped: flipped.contains(c.id)) {
                                if flipped.contains(c.id) { flipped.remove(c.id) } else { flipped.insert(c.id) }
                            }
                            .padding(.horizontal, 8)
                            .tag(i)
                        }
                    }
                    .tabViewStyle(.page(indexDisplayMode: .never))
                    .frame(maxHeight: .infinity)
                    if let c = cur {
                        HStack(spacing: 10) {
                            pill("ph_pencil", L("تعديل", "Edit"), Lib.text) { editing = c }
                            pill(c.starred ? "ph_star_fill" : "ph_star", c.starred ? L("صعبة", "Hard") : L("صعبة؟", "Mark hard"), Palette.goldDeep) {
                                if let k = app.cards.firstIndex(where: { $0.id == c.id }) { app.cards[k].starred.toggle() }
                            }
                            pill("ph_trash", L("حذف", "Delete"), Dlg.danger) {
                                app.deleteCardsWithUndo([c], title: L("حُذفت البطاقة", "Card deleted"))
                                page = max(0, min(page, cards.count - 2))
                            }
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.top, 14).padding(.bottom, 12)
                    }
                    HStack {
                        navCircle(next: false, enabled: page > 0) { withAnimation { page -= 1 } }
                        Text(L("انقر البطاقة لقلبها، واسحب للتنقل", "Tap a card to flip it, swipe to move"))
                            .font(Fonts.sans(15.5)).foregroundColor(Lib.muted).frame(maxWidth: .infinity)
                        navCircle(next: true, enabled: page < cards.count - 1) { withAnimation { page += 1 } }
                    }
                }
            }
            .padding(.horizontal, 22).padding(.top, 18).padding(.bottom, 16)
        }
        .background(Palette.background.ignoresSafeArea())
        .overlay { UndoBarHost(bottom: 14, inDialog: true) }
        .onAppear {
            place = initial
            // لقطات المحاكي: تفتح نافذة أو قائمة مباشرة
            if let d = Self.demoOpen {
                Self.demoOpen = nil
                DispatchQueue.main.asyncAfter(deadline: .now() + 1.2) {
                    switch d {
                    case "topics": topics = true
                    case "delete": deleting = true
                    case "add": adding = true
                    case "undo": if let c = deck.dropFirst().first { app.deleteCardsWithUndo([c], title: L("حُذفت البطاقة", "Card deleted")) }
                    case "flip": if let c = deck.first { flipped.insert(c.id) }
                    default: break
                    }
                }
            }
        }
        .onChange(of: place) { _, _ in hardOnly = false; shuffled = nil; restart() }
        .dialogSheet(isPresented: $adding) { NewCardSheet(initial: place).environmentObject(app) }
        .dialogSheet(isPresented: $importing) { CardImportSheet(initialPlace: place.savable ? place : .folder("")).environmentObject(app) }
        .dialogSheet(isPresented: $deleting) { DeleteCardsSheet(current: place).environmentObject(app) }
        .dialogSheet(item: $editing) { c in
            CardEditorSheet(card: c, folder: c.folder, title: L("تعديل البطاقة", "Edit card"), confirm: L("حفظ", "Save")).environmentObject(app)
        }
    }

    private var isDoc: Bool { if case .doc = place { return true } else { return false } }

    private func source(_ c: Card) -> String {
        let doc = c.docId.flatMap { app.entry($0)?.name } ?? L("بلا ملف", "No file")
        let path = app.cardPath(c)
        return doc + (path.isEmpty ? "" : " · " + folderLabel(path))
    }

    private func header(_ cards: [Card], narrow: Bool) -> some View {
        HStack(spacing: 12) {
            PhIcon("ph_cards", CardTeal, 26).frame(width: 52, height: 52)
                .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Lib.accentSoft))
            VStack(alignment: .leading, spacing: 3) {
                Text(L("بطاقات المراجعة", "Review cards")).font(Fonts.display(26)).foregroundColor(Lib.text).lineLimit(1)
                Button { topics = true } label: {
                    HStack(spacing: 6) {
                        PhIcon(placeIcon(place), Lib.accentDeep, 16)
                        Text(app.placeShort(place)).font(Fonts.sans(15, .bold)).foregroundColor(Lib.accentDeep).lineLimit(1)
                            .frame(maxWidth: 260, alignment: .leading).fixedSize(horizontal: true, vertical: false)
                        PhIcon(topics ? "ph_caret_up" : "ph_caret_down", Lib.accentDeep, 15, L("تغيير الموضوع", "Change topic"))
                    }
                    .padding(.horizontal, 10).padding(.vertical, 5)
                    .overlay(RoundedRectangle(cornerRadius: 11, style: .continuous).stroke(Lib.accent, lineWidth: 2))
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .popover(isPresented: $topics) {
                    CardPlaceList(selected: place, showAll: true, counts: { p in app.cards.filter { app.matches(p, $0) }.count },
                                  docFilter: { d in app.cards.contains { $0.docId == d.id } }) { p in place = p; topics = false }
                        .environmentObject(app)
                        .presentationCompactAdaptation(.popover)
                }
            }
            Spacer(minLength: 10)
            if !narrow { buttons(cards) }
            Button { dismiss() } label: { PhIcon("ph_close", Lib.muted, 24, L("إغلاق", "Close")).frame(width: 48, height: 48).contentShape(Circle()) }
                .buttonStyle(.plain)
        }
    }

    private func buttons(_ cards: [Card]) -> some View {
        HStack(spacing: 10) {
            chip("ph_plus", L("بطاقة جديدة", "New card")) { adding = true }
            chip("ph_cards_down", L("استيراد", "Import")) { importing = true }
            if place != .hard {
                let n = loaded.filter { $0.starred }.count
                chip("ph_star", L("الصعبة فقط · \(n)", "Hard only · \(n)"), selected: hardOnly) { hardOnly.toggle(); restart() }
            }
            if cards.count > 1 {
                chip(nil, L("خلط", "Shuffle"), system: "shuffle") { shuffled = cards.map { $0.id }.shuffled(); restart() }
            }
            chip("ph_trash", L("حذف…", "Delete…"), danger: true) { deleting = true }
        }
    }

    private func chip(_ icon: String?, _ label: String, system: String? = nil, selected: Bool = false, danger: Bool = false,
                      action: @escaping () -> Void) -> some View {
        let fg = danger ? Dlg.danger : (selected ? Palette.goldDeep : Lib.text)
        let border = danger ? Dlg.danger.opacity(0.45) : (selected ? Palette.gold : Lib.line)
        return Button(action: action) {
            HStack(spacing: 6) {
                if let i = icon { PhIcon(i, fg, 18) }
                if let s = system { Image(systemName: s).font(.system(size: 15, weight: .bold)).foregroundColor(fg) }
                Text(label).font(Fonts.sans(16, .bold)).foregroundColor(fg).lineLimit(1).fixedSize()
            }
            .padding(.horizontal, 15).padding(.vertical, 11)
            .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(selected ? Palette.gold.opacity(0.12) : .clear))
            .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).stroke(border, lineWidth: 1.5))
            .contentShape(Rectangle())
        }
        .buttonStyle(PressScale())
    }

    private func progress(_ count: Int) -> some View {
        let frac: CGFloat = count == 0 ? 0 : CGFloat(min(page, count - 1) + 1) / CGFloat(count)
        return HStack(spacing: 12) {
            Text(count == 0 ? "0 / 0" : "\(min(page, count - 1) + 1) / \(count)")
                .font(Fonts.sans(16, .heavy)).foregroundColor(Lib.muted).monospacedDigit()
            GeometryReader { g in
                ZStack(alignment: .leading) {
                    Capsule().fill(Lib.line)
                    Capsule().fill(Lib.accent).frame(width: g.size.width * frac)
                }
            }
            .frame(height: 8)
            .animation(.easeOut(duration: 0.25), value: frac)
        }
        .padding(.top, 14).padding(.bottom, 12)
    }

    private func pill(_ icon: String, _ label: String, _ color: Color, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 7) {
                PhIcon(icon, color, 20)
                Text(label).font(Fonts.sans(17, .bold)).foregroundColor(color).lineLimit(1)
            }
            .padding(.horizontal, 20).padding(.vertical, 15)
            .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(Dlg.secondary))
        }
        .buttonStyle(PressScale())
    }

    private func navCircle(next: Bool, enabled: Bool, action: @escaping () -> Void) -> some View {
        let forward = next == I18n.english
        return Button(action: action) {
            PhIcon("ph_caret_down", next ? .white : Lib.accentDeep, 24, next ? L("التالية", "Next") : L("السابقة", "Previous"))
                .rotationEffect(.degrees(forward ? -90 : 90))
                .frame(width: 64, height: 64)
                .background(Circle().fill(next ? Lib.accent : .clear))
                .overlay(Circle().stroke(next ? Lib.accent : Lib.line, lineWidth: 1.5))
        }
        .buttonStyle(PressScale())
        .disabled(!enabled)
        .opacity(enabled ? 1 : 0.35)
    }
}

/// البطاقة الكبيرة: تنقلب عند النقر، السؤال على الوجه والجواب على خلفية عاجية.
private struct BigFlipCard: View {
    let card: Card
    let source: String
    let showSource: Bool
    let flipped: Bool
    let onFlip: () -> Void
    @State private var angle: Double = 0

    var body: some View {
        let showBack = angle > 90
        ZStack {
            RoundedRectangle(cornerRadius: 26, style: .continuous).fill(ThemeState.light ? Color.white : Palette.surface)
            VStack(spacing: 0) {
                HStack {
                    Text(showBack ? L("الجواب", "ANSWER") : L("السؤال", "QUESTION")).font(Fonts.sans(14, .heavy)).kerning(1.5).foregroundColor(Lib.muted)
                    Spacer()
                    if showSource {
                        Text(source).font(Fonts.sans(14, .bold)).foregroundColor(card.docId == nil ? CardTeal : Lib.muted).lineLimit(1)
                            .frame(maxWidth: 460, alignment: .trailing).fixedSize(horizontal: true, vertical: false)
                            .padding(.horizontal, 12).padding(.vertical, 9)
                            .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Dlg.secondary))
                    }
                }
                .padding(.leading, 24).padding(.trailing, 18).padding(.top, 18)
                // النص في وسط البطاقة، وبأكبر خط يتسع لها؛ وإن طال جداً يُمرَّر بأصغر خط.
                GeometryReader { geo in
                    ViewThatFits(in: .vertical) {
                        ForEach(showBack ? [40, 34, 30, 26, 23, 20] : [58, 50, 44, 38, 33, 29, 25], id: \.self) { size in
                            face(showBack, CGFloat(size)).frame(width: geo.size.width)
                                .frame(minHeight: geo.size.height)
                        }
                        ScrollView {
                            face(showBack, showBack ? 20 : 25).frame(width: geo.size.width)
                                .frame(minHeight: geo.size.height)
                        }
                    }
                }
                HStack(spacing: 6) {
                    Image(systemName: "arrow.triangle.2.circlepath").font(.system(size: 15)).foregroundColor(Lib.muted)
                    Text(showBack ? L("انقر لإرجاعها", "Tap to flip back") : L("انقر لرؤية الجواب · اسحب للتنقل", "Tap to see the answer · swipe to move"))
                        .font(Fonts.sans(15.5)).foregroundColor(Lib.muted)
                }
                .padding(.bottom, 22)
            }
            .rotation3DEffect(.degrees(showBack ? 180 : 0), axis: (x: 0, y: 1, z: 0))
        }
        .clipShape(RoundedRectangle(cornerRadius: 26, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 26, style: .continuous).stroke(showBack ? Lib.accent : Lib.line, lineWidth: showBack ? 2.5 : 1.5))
        .rotation3DEffect(.degrees(angle), axis: (x: 0, y: 1, z: 0), perspective: 0.35)
        .contentShape(Rectangle())
        .onTapGesture(perform: onFlip)
        .onAppear { angle = flipped ? 180 : 0 }
        .onChange(of: flipped) { _, f in withAnimation(Motion.std(0.38)) { angle = f ? 180 : 0 } }
    }

    @ViewBuilder
    private func face(_ back: Bool, _ size: CGFloat) -> some View {
        VStack(spacing: 0) {
            if !back {
                Text(card.front).font(Fonts.display(size)).foregroundColor(Lib.text)
                    .multilineTextAlignment(.center).lineSpacing(size * 0.22)
            } else {
                Text(card.front.components(separatedBy: "\n").first ?? "").font(Fonts.sans(max(17, size * 0.6), .bold)).foregroundColor(Lib.accent)
                    .multilineTextAlignment(.center)
                Capsule().fill(Lib.accent).frame(width: 64, height: 3).padding(.vertical, max(14, size * 0.5))
                Text(card.back).font(Fonts.sans(size)).foregroundColor(Lib.text)
                    .multilineTextAlignment(.center).lineSpacing(size * 0.35)
            }
        }
        .fixedSize(horizontal: false, vertical: true)
        .frame(maxWidth: 900)
        .padding(.horizontal, 40).padding(.vertical, 24)
        .frame(maxWidth: .infinity)
    }
}

/// حذف بطاقات: هذا الموضوع، أو مادة/مجلد/ملف يُختار، أو كل بطاقات التطبيق. مع التراجع خلال 10 ثوانٍ.
struct DeleteCardsSheet: View {
    @EnvironmentObject var app: AppController
    let current: CardPlace
    @State private var mode = 0
    @State private var picked: CardPlace = .folder("")
    @State private var withDocs = false
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let hasTopic = current != .all
        let scopePlace: CardPlace = mode == 0 ? current : (mode == 1 ? picked : .all)
        let scoped = app.cards.filter { app.matches(scopePlace, $0) }
        let docOnly: Bool = { if case .doc = scopePlace { return true } else { return false } }()
        let docCount = scoped.filter { $0.docId != nil }.count
        let target = scoped.filter { docOnly || withDocs || $0.docId == nil }
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 12) {
                PhIcon("ph_trash", Dlg.danger, 22).frame(width: 44, height: 44).background(Circle().fill(Dlg.danger.opacity(0.12)))
                VStack(alignment: .leading, spacing: 3) {
                    Text(L("حذف البطاقات", "Delete cards")).font(Fonts.sans(19, .heavy)).foregroundColor(Dlg.text)
                    Text(L("يمكنك التراجع خلال 10 ثوانٍ من اللوحة التي تظهر في الأسفل", "You can undo this for 10 seconds from the panel at the bottom"))
                        .font(Fonts.sans(12.5)).foregroundColor(Dlg.sub).fixedSize(horizontal: false, vertical: true)
                }
            }
            .padding(.bottom, 14)
            if hasTopic {
                PkgOption(title: L("هذا الموضوع · \(app.cards.filter { app.matches(current, $0) }.count)", "This topic · \(app.cards.filter { app.matches(current, $0) }.count)"),
                          desc: app.placeLabel(current), selected: mode == 0) { mode = 0 }
                    .padding(.bottom, 8)
            }
            PkgOption(title: L("مادة أو مجلد", "A subject or folder"), desc: L("اختر من أين تحذف", "Pick where to delete from"), selected: mode == 1) { mode = 1 }
            if mode == 1 {
                CardPlaceField(place: picked, label: L("مادة أو مجلد أو ملف", "Subject, folder or document")) { if $0.savable { picked = $0 } }
                    .padding(.leading, 12).padding(.trailing, 4).padding(.top, 8)
                Text(L("\(app.cards.filter { app.matches(picked, $0) }.count) بطاقة هنا", "\(app.cards.filter { app.matches(picked, $0) }.count) cards here"))
                    .font(Fonts.sans(12)).foregroundColor(Dlg.sub).padding(.leading, 14).padding(.top, 4)
            }
            PkgOption(title: L("كل بطاقات التطبيق · \(app.cards.count)", "All cards in the app · \(app.cards.count)"),
                      desc: L("كل المواد، والبطاقات بلا مادة", "Every subject, and cards without a subject"), selected: mode == 2) { mode = 2 }
                .padding(.top, 8)
            if docCount > 0 && !docOnly {
                Button { withDocs.toggle() } label: {
                    HStack(spacing: 11) {
                        PkgCheck(on: withDocs)
                        VStack(alignment: .leading, spacing: 1) {
                            Text(L("مع بطاقات الملفات · \(docCount)", "Include document cards · \(docCount)")).font(Fonts.sans(14, .bold)).foregroundColor(Dlg.text)
                            Text(L("البطاقات التي صُنعت من ملفاتك", "Cards made from your documents")).font(Fonts.sans(12)).foregroundColor(Dlg.sub)
                        }
                        Spacer(minLength: 0)
                    }
                    .padding(.vertical, 8).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .padding(.top, 6)
            }
            HStack(spacing: 10) {
                Button {
                    let list = target
                    let whereName: String? = scopePlace == .all ? nil : app.placeShort(scopePlace)
                    dismiss()
                    app.deleteCardsWithUndo(list, title: whereName.map { L("حُذفت \(list.count) بطاقة من \($0)", "Deleted \(list.count) cards from \($0)") })
                } label: {
                    Text(L("حذف \(target.count) بطاقة", "Delete \(target.count) cards")).font(Fonts.sans(15, .bold)).foregroundColor(.white)
                        .frame(maxWidth: .infinity).frame(height: 46)
                        .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Dlg.danger.opacity(target.isEmpty ? 0.45 : 1)))
                }
                .buttonStyle(PressScale())
                .disabled(target.isEmpty)
                DlgButton(label: L("إلغاء", "Cancel"), primary: false) { dismiss() }
            }
            .padding(.top, 16)
        }
        .padding(22)
        .frame(maxWidth: 480)
        .background(RoundedRectangle(cornerRadius: 24, style: .continuous).fill(Dlg.card))
        .overlay(RoundedRectangle(cornerRadius: 24, style: .continuous).stroke(Dlg.border, lineWidth: 1))
        .shadow(color: .black.opacity(0.22), radius: 18, y: 8)
        .onAppear {
            mode = current == .all ? 2 : 0
            picked = current.savable ? current : .folder(app.folders.first ?? "")
        }
    }
}
