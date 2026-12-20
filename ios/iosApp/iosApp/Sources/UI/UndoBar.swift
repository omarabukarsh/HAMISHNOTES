import SwiftUI

/// لوحة التراجع في أسفل الشاشة بعد الحذف: عدّاد 10 ثوانٍ، وزر «تراجع»، وزر إغلاق (مثل UndoBar.kt).
/// الحذف النهائي (onCommit) يحدث عند انتهاء العدّاد أو الإغلاق أو بدء حذف آخر.
final class UndoBar: ObservableObject {
    static let shared = UndoBar()
    static let duration: TimeInterval = 10

    final class Item: Identifiable {
        let id = UUID()
        let title: String
        let sub: String
        let onUndo: () -> Void
        let onCommit: () -> Void
        let startedAt = Date()
        init(title: String, sub: String, onUndo: @escaping () -> Void, onCommit: @escaping () -> Void) {
            self.title = title; self.sub = sub; self.onUndo = onUndo; self.onCommit = onCommit
        }
    }

    @Published private(set) var current: Item? = nil
    /// عدد اللوحات داخل النوافذ المفتوحة: اللوحة الرئيسية تختفي ما دامت إحداها ظاهرة.
    @Published var dialogHosts = 0

    func show(_ title: String, _ sub: String, onUndo: @escaping () -> Void, onCommit: @escaping () -> Void = {}) {
        commitNow()
        let item = Item(title: title, sub: sub, onUndo: onUndo, onCommit: onCommit)
        withAnimation(Motion.enter) { current = item }
        // العدّاد مستقل عن الواجهة: ينتهي حتى لو لم تكن اللوحة ظاهرة
        DispatchQueue.main.asyncAfter(deadline: .now() + Self.duration) { [weak self] in
            if self?.current === item { self?.commitNow() }
        }
    }

    /// ينهي الحذف المعلّق فورًا (لا تراجع بعده).
    func commitNow() {
        guard let it = current else { return }
        withAnimation(Motion.exit) { current = nil }
        it.onCommit()
    }

    func undo() {
        guard let it = current else { return }
        withAnimation(Motion.exit) { current = nil }
        it.onUndo()
    }
}

/// مكان لوحة التراجع: في الشاشة الرئيسية، وداخل النوافذ (inDialog) لأن النافذة تغطي ما تحتها.
struct UndoBarHost: View {
    @ObservedObject var bar = UndoBar.shared
    var bottom: CGFloat = 24
    var inDialog = false

    var body: some View {
        VStack {
            Spacer(minLength: 0)
            if let item = bar.current, inDialog || bar.dialogHosts == 0 {
                UndoPanel(item: item)
                    .padding(.horizontal, 16).padding(.bottom, bottom)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
                    .id(item.id)
            }
        }
        .frame(maxWidth: .infinity)
        .animation(Motion.enter, value: bar.current?.id)
        .onAppear { if inDialog { bar.dialogHosts += 1 } }
        .onDisappear { if inDialog { bar.dialogHosts = max(0, bar.dialogHosts - 1) } }
    }
}

private struct UndoPanel: View {
    let item: UndoBar.Item

    var body: some View {
        let light = ThemeState.light
        let accent = light ? Color(hex: 0xFF1265DB) : Color(hex: 0xFF4D8EF5)
        let soft = light ? Color(hex: 0xFFE3ECFB) : Color(hex: 0xFF12264A)
        let deep = light ? Color(hex: 0xFF0E52B4) : Color(hex: 0xFF7FB0FF)
        TimelineView(.animation(minimumInterval: 0.05)) { ctx in
            let left = max(0, UndoBar.duration - ctx.date.timeIntervalSince(item.startedAt))
            let frac = left / UndoBar.duration
            let secs = Int(ceil(left))
            HStack(spacing: 0) {
                ZStack {
                    Circle().stroke(Dlg.border, lineWidth: 3.5)
                    Circle().trim(from: 0, to: frac).stroke(accent, style: StrokeStyle(lineWidth: 3.5, lineCap: .round))
                        .rotationEffect(.degrees(-90))
                    Text("\(secs)").font(Fonts.sans(15, .heavy)).foregroundColor(Dlg.text).monospacedDigit()
                }
                .frame(width: 40, height: 40)
                .frame(width: 44, height: 44)
                VStack(alignment: .leading, spacing: 2) {
                    Text(item.title).font(Fonts.sans(14.5, .bold)).foregroundColor(Dlg.text).lineLimit(1)
                    if !item.sub.isEmpty {
                        Text(item.sub).font(Fonts.sans(12)).foregroundColor(Dlg.sub).lineLimit(1)
                    }
                }
                .padding(.leading, 14)
                Spacer(minLength: 8)
                Button { UndoBar.shared.undo() } label: {
                    HStack(spacing: 6) {
                        PhIcon("ph_undo", deep, 16)
                        Text(L("تراجع", "Undo")).font(Fonts.sans(14, .heavy)).foregroundColor(deep)
                    }
                    .padding(.horizontal, 14).padding(.vertical, 10)
                    .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(soft))
                }
                .buttonStyle(PressScale())
                Button { UndoBar.shared.commitNow() } label: {
                    PhIcon("ph_close", Dlg.sub, 18).frame(width: 38, height: 38).contentShape(Circle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(L("إغلاق", "Close"))
                .padding(.leading, 4)
            }
            .padding(.leading, 14).padding(.trailing, 8).padding(.vertical, 10)
            .frame(maxWidth: 580)
            .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(Dlg.card))
            .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).stroke(Dlg.border, lineWidth: 1))
            .shadow(color: .black.opacity(0.18), radius: 14, y: 6)
        }
    }
}
