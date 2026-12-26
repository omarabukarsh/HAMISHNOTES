import SwiftUI

// البطاقات (نفس Flashcards.kt في أندرويد): بطاقات تقلبها للمذاكرة، تصفية حسب المادة والصعبة،
// خلط، وتعديل وحذف ونجمة لكل بطاقة. البطاقة: عنوان (الوجه) ومحتوى (الظهر).

/// إضافة بطاقة أو تعديلها: العنوان (الوجه) والمحتوى (الظهر).
struct CardEditorSheet: View {
    @EnvironmentObject var app: AppController
    let card: Card?
    let folder: String
    var title = L("بطاقة جديدة", "New card")
    var confirm = L("إضافة", "Add")
    var cancelLabel = L("إلغاء", "Cancel")
    var onSaved: () -> Void = {}
    @State private var front = ""
    @State private var back = ""
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let ok = !front.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && !back.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        // نافذة حوار مثل AddCardDialog في أندرويد
        AlertDialogCard(title: title, width: 480) {
            ScrollView {
                VStack(alignment: .leading, spacing: 10) {
                    OutlinedField(label: L("عنوان البطاقة", "Card title"), text: $front, multiline: true)
                    OutlinedField(label: L("محتوى البطاقة", "Card content"), text: $back, multiline: true, minHeight: 180, autoFocus: false)
                }
            }
            .frame(maxHeight: 460).fixedSize(horizontal: false, vertical: true)
        } buttons: {
            DialogButton(label: cancelLabel) { dismiss() }
            DialogButton(label: confirm, enabled: ok) {
                guard Premium.shared.require(.cards) else { return }
                var c = card ?? Card(id: UUID().uuidString, front: "", back: "", folder: folder)
                c.front = front.trimmingCharacters(in: .whitespacesAndNewlines)
                c.back = back.trimmingCharacters(in: .whitespacesAndNewlines)
                if let k = app.cards.firstIndex(where: { $0.id == c.id }) { app.cards[k] = c } else { app.cards.append(c) }
                onSaved()
                dismiss()
            }
        }
        .onAppear { front = card?.front ?? ""; back = card?.back ?? "" }
    }
}

/// بطاقة جديدة بلا ملف: العنوان والمحتوى والمادة، و«حفظ وإضافة أخرى».
struct NewLooseCardSheet: View {
    @EnvironmentObject var app: AppController
    let initialFolder: String
    @State private var front = ""
    @State private var back = ""
    @State private var folder = ""
    @State private var added = 0
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let ok = !front.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && !back.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        // نافذة حوار مثل NewLooseCardDialog في أندرويد
        AlertDialogCard(title: L("بطاقة جديدة", "New card") + (added > 0 ? L(" · أُضيفت \(added)", " · \(added) added") : ""), width: 480) {
            ScrollView {
                VStack(alignment: .leading, spacing: 10) {
                    OutlinedField(label: L("العنوان (الوجه)", "Title (front)"), text: $front, multiline: true)
                    OutlinedField(label: L("المحتوى (الظهر)", "Content (back)"), text: $back, multiline: true, minHeight: 140, autoFocus: false)
                    Text(L("المادة", "Subject")).font(Fonts.sans(13)).foregroundColor(Palette.textSecondary)
                    SubjectChips(selected: folder) { folder = $0 }
                }
            }
            .frame(maxHeight: 460).fixedSize(horizontal: false, vertical: true)
        } buttons: {
            DialogButton(label: added > 0 ? L("تم", "Done") : L("إلغاء", "Cancel")) { dismiss() }
            DialogButton(label: L("حفظ وإضافة أخرى", "Save & add another"), color: CardTeal, enabled: ok) {
                if save() { added += 1; front = ""; back = "" }
            }
            DialogButton(label: L("حفظ", "Save"), bold: true, enabled: ok) {
                if save() { app.say(.done, L("أُضيفت البطاقة", "Card added")); dismiss() }
            }
        }
        .onAppear { folder = initialFolder }
    }

    private func save() -> Bool {
        guard Premium.shared.require(.cards) else { return false }
        app.addCard(front: front.trimmingCharacters(in: .whitespacesAndNewlines), back: back.trimmingCharacters(in: .whitespacesAndNewlines), folder: folder)
        return true
    }
}
