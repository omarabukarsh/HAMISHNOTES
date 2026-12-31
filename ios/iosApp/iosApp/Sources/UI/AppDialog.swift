import SwiftUI

// نافذة حوار بنفس شكل AlertDialog في نسخة أندرويد: بطاقة عاجية بحواف دائرية (24)،
// عنوان بخط العرض، نص رمادي، وأزرار نصية في الأسفل على اليمين. تظهر في وسط الشاشة فوق خلفية معتمة.

struct AlertDialogCard<Content: View, Buttons: View>: View {
    let title: String
    var width: CGFloat = 520
    var titleColor: Color = Palette.textPrimary
    /// رسم قبل العنوان.
    var icon: AnyView? = nil
    @ViewBuilder let content: () -> Content
    @ViewBuilder let buttons: () -> Buttons

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            HStack(spacing: 12) {
                if let icon { icon }
                Text(title).font(Fonts.display(22)).foregroundColor(titleColor)
            }
                .frame(maxWidth: .infinity, alignment: .leading)
            content()
                .font(Fonts.sans(14)).foregroundColor(Palette.textSecondary)
            HStack(spacing: 8) {
                Spacer(minLength: 0)
                buttons()
            }
        }
        .padding(24)
        .frame(width: width)
        .background(RoundedRectangle(cornerRadius: 24, style: .continuous).fill(Palette.ivory))
        .shadow(color: .black.opacity(0.22), radius: 24, y: 10)
    }
}

/// زر نصي في نافذة الحوار (مثل TextButton في أندرويد).
struct DialogButton: View {
    let label: String
    var color: Color = Palette.navy
    var bold = false
    var enabled = true
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Text(label).font(Fonts.sans(14, bold ? .bold : .medium)).foregroundColor(color.opacity(enabled ? 1 : 0.38))
                .padding(.horizontal, 12).padding(.vertical, 10)
                .contentShape(Rectangle())
        }
        .buttonStyle(PressScale())
        .disabled(!enabled)
    }
}

private struct DialogHost<C: View>: View {
    /// طلب إغلاق من الخارج (حين تصير isPresented خاطئة): تختفي بحركتها أولًا
    let leaving: Bool
    let onClosed: () -> Void
    let content: (@escaping () -> Void) -> C
    /// الظهور: من 86% بنابض grow والشفافية ×2.5 (AlertDialog + popIn في أندرويد)
    @State private var p: CGFloat = 0
    /// الإغلاق: تلاشٍ سريع 150ms
    @State private var k: CGFloat = 1
    @State private var done = false

    var body: some View {
        ZStack {
            Color.black.opacity(0.32).ignoresSafeArea()
                .modifier(PopReveal(p: p, k: k, scales: false))
                .onTapGesture { close() }
            content(close)
                .modifier(PopReveal(p: p, k: k, from: 0.86))
                .padding(24)
        }
        .dropdownHost()
        .environment(\.layoutDirection, .leftToRight)
        // النوافذ عاجية دائمًا: عناصر النظام (الحقول) بألوان الوضع الفاتح
        .environment(\.colorScheme, .light)
        .onAppear { withAnimation(Motion.grow) { p = 1 } }
        .onChange(of: leaving) { _, v in if v { close() } }
    }

    private func close() {
        guard !done else { return }
        done = true
        withAnimation(Motion.std(0.15)) { k = 0 }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.15) { onClosed() }
    }
}

private struct AppDialogModifier<C: View>: ViewModifier {
    @Binding var isPresented: Bool
    let content: (@escaping () -> Void) -> C
    @State private var cover = false
    @State private var leaving = false

    func body(content base: Content) -> some View {
        base
            .fullScreenCover(isPresented: $cover) {
                DialogHost(leaving: leaving, onClosed: finish, content: content)
                    .environmentObject(AppController.shared)
                    .background(StatusBarInk(light: nil))
                    .presentationBackground(.clear)
            }
            .onChange(of: isPresented) { _, v in
                if v { show(true) } else if cover { leaving = true }
            }
            // أُغلقت من داخلها (dismiss): تُصفَّر الحالة الخارجية أيضًا
            .onChange(of: cover) { _, v in if !v && isPresented { isPresented = false } }
            .onAppear { if isPresented { show(true) } }
    }

    /// النافذة تظهر وتختفي بحركتها الخاصة (انبثاق وتلاشٍ)، لا بانزلاق النوافذ الكاملة.
    private func show(_ v: Bool) {
        if v { leaving = false }
        var t = Transaction()
        t.disablesAnimations = true
        withTransaction(t) { cover = v }
    }

    /// انتهت حركة الإغلاق: تُزال النافذة وتُصفَّر الحالة.
    private func finish() {
        show(false)
        leaving = false
        if isPresented { isPresented = false }
    }
}

extension View {
    /// نافذة حوار في وسط الشاشة لمحتوى يُغلق نفسه بـ dismiss (مثل NameSheet).
    func dialogSheet<C: View>(isPresented: Binding<Bool>, @ViewBuilder content: @escaping () -> C) -> some View {
        appDialog(isPresented: isPresented) { _ in content() }
    }

    /// نافذة حوار لعنصر محدد.
    func dialogSheet<T: Identifiable, C: View>(item: Binding<T?>, @ViewBuilder content: @escaping (T) -> C) -> some View {
        appDialog(isPresented: Binding(get: { item.wrappedValue != nil }, set: { if !$0 { item.wrappedValue = nil } })) { _ in
            if let t = item.wrappedValue { content(t) }
        }
    }

    /// نافذة حوار بشكل نسخة أندرويد. المحتوى يأخذ دالة الإغلاق.
    func appDialog<C: View>(isPresented: Binding<Bool>, @ViewBuilder content: @escaping (_ dismiss: @escaping () -> Void) -> C) -> some View {
        modifier(AppDialogModifier(isPresented: isPresented, content: content))
    }
}

/// حقل نص بإطار وعنوان يطفو فوقه عند الكتابة (مثل OutlinedTextField في أندرويد).
struct OutlinedField: View {
    let label: String
    @Binding var text: String
    var multiline = false
    var minHeight: CGFloat = 56
    var autoFocus = true
    @FocusState private var focused: Bool

    var body: some View {
        let up = focused || !text.isEmpty
        ZStack(alignment: .topLeading) {
            Group {
                if multiline {
                    TextField("", text: $text, axis: .vertical).lineLimit(1...10)
                } else {
                    TextField("", text: $text)
                }
            }
            .font(Fonts.sans(16)).foregroundColor(Palette.textPrimary)
            .focused($focused)
            .padding(.horizontal, 16).padding(.vertical, 16)
            .frame(minHeight: minHeight, alignment: .topLeading)
            .overlay(RoundedRectangle(cornerRadius: 4, style: .continuous)
                .stroke(focused ? Palette.navy : Palette.textSecondary.opacity(0.6), lineWidth: focused ? 2 : 1))
            .padding(.top, 8)
            Text(label)
                .font(Fonts.sans(up ? 12 : 16))
                .foregroundColor(focused ? Palette.navy : Palette.textSecondary)
                .padding(.horizontal, up ? 4 : 0)
                .background(up ? Palette.ivory : Color.clear)
                .offset(x: up ? 12 : 16, y: up ? 0 : 24)
                .allowsHitTesting(false)
                .animation(.easeOut(duration: 0.15), value: up)
        }
        .onAppear { if autoFocus { DispatchQueue.main.asyncAfter(deadline: .now() + 0.25) { focused = true } } }
    }
}

/// حقل نص متعدد الأسطر بإطار (مثل OutlinedTextField متعدد الأسطر في أندرويد).
struct OutlinedEditor: View {
    @Binding var text: String
    var minHeight: CGFloat = 70
    var autoFocus = true
    @FocusState private var focused: Bool

    var body: some View {
        TextField("", text: $text, axis: .vertical)
            .lineLimit(3...8)
            .font(Fonts.sans(16)).foregroundColor(Palette.textPrimary)
            .focused($focused)
            .padding(.horizontal, 16).padding(.vertical, 14)
            .frame(minHeight: minHeight, alignment: .topLeading)
            .overlay(RoundedRectangle(cornerRadius: 4, style: .continuous)
                .stroke(focused ? Palette.navy : Palette.textSecondary.opacity(0.6), lineWidth: focused ? 2 : 1))
            .onAppear { if autoFocus { DispatchQueue.main.asyncAfter(deadline: .now() + 0.25) { focused = true } } }
    }
}

/// ألوان النوافذ الحديثة (DlgColors في أندرويد): بطاقة بيضاء/داكنة بحد رفيع.
enum Dlg {
    private static var L: Bool { ThemeState.light }
    static var card: Color { L ? Color(hex: 0xFFFFFFFF) : Color(hex: 0xFF1A1D23) }
    static var border: Color { L ? Color(hex: 0xFFD8DDE6) : Color(hex: 0xFF2C313B) }
    static var text: Color { L ? Color(hex: 0xFF141821) : Color(hex: 0xFFEEF1F6) }
    static var sub: Color { L ? Color(hex: 0xFF5B6472) : Color(hex: 0xFFA4ADBB) }
    static var field: Color { L ? Color(hex: 0xFFF6F8FB) : Color(hex: 0xFF1F2229) }
    static var secondary: Color { L ? Color(hex: 0xFFEEF1F6) : Color(hex: 0xFF2A2F39) }
    static var secondaryText: Color { L ? Color(hex: 0xFF2B3340) : Color(hex: 0xFFE3E7EE) }
    static var fieldBorder: Color { L ? Color(hex: 0xFFD8DDE6) : Color(hex: 0xFF363C48) }
    static var focus: Color { L ? Color(hex: 0xFF1265DB) : Color(hex: 0xFF4D8EF0) }
    static let primary = Color(hex: 0xFF1265DB)
    static let danger = Color(hex: 0xFFD14343)
}

/// زر النوافذ الحديثة: ممتلئ بارتفاع 46 وحواف 14 (أزرق للرئيسي، رمادي فاتح للثانوي).
struct DlgButton: View {
    let label: String
    var primary = true
    var enabled = true
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Text(label).font(Fonts.sans(15, .bold)).lineLimit(1)
                .foregroundColor(primary ? .white.opacity(enabled ? 1 : 0.8) : Dlg.secondaryText)
                .frame(maxWidth: .infinity).frame(height: 46)
                .background(RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .fill((primary ? Dlg.primary : Dlg.secondary).opacity(enabled ? 1 : 0.45)))
                .contentShape(Rectangle())
        }
        .buttonStyle(PressScale())
        .disabled(!enabled)
    }
}
