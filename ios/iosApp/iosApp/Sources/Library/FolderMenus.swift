import SwiftUI

/// زر سريع في أعلى قائمة المادة أو المجلد.
struct MenuQuick: Identifiable {
    let id = UUID()
    let icon: String
    let label: String
    let action: () -> Void
}

/// قائمة المادة أو المجلد (FolderMenus.kt): رأس فيه أيقونة المجلد والاسم وعدد المستندات،
/// ثم أزرار سريعة، ثم بقية الأوامر.
struct FolderActionMenu<Items: View>: View {
    @EnvironmentObject var app: AppController
    let path: String
    let title: String
    let info: String
    var infoAlert: String? = nil
    let quick: [MenuQuick]
    let dismiss: () -> Void
    @ViewBuilder let items: () -> Items

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 12) {
                SmallFolderIcon(section: path.contains("/"), color: app.folderColor(path), size: 36).frame(width: 40, height: 40)
                VStack(alignment: .leading, spacing: 1) {
                    Text(title).font(Fonts.sans(16, .bold)).foregroundColor(Lib.text).lineLimit(1)
                    (Text(info) + (infoAlert.map { Text(" · ") + Text($0).bold().foregroundColor(Dlg.danger) } ?? Text("")))
                        .font(Fonts.sans(12)).foregroundColor(Lib.muted).lineLimit(1)
                }
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 16).padding(.top, 14).padding(.bottom, 12)
            HStack(spacing: 6) {
                ForEach(quick) { q in
                    Button { dismiss(); q.action() } label: {
                        VStack(spacing: 4) {
                            PhIcon(q.icon, Lib.text, 20)
                            Text(q.label).font(Fonts.sans(11.5)).foregroundColor(Lib.text).lineLimit(1)
                        }
                        .frame(maxWidth: .infinity).padding(.vertical, 10).padding(.horizontal, 2)
                        .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Lib.accentSoft.opacity(0.6)))
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(PressScale())
                }
            }
            .padding(.horizontal, 10).padding(.bottom, 8)
            MenuDivider()
            FolderColorRow(selected: app.folderColor(path)) { app.setFolderColor(path, $0) }
                .padding(.horizontal, 14).padding(.vertical, 4)
            MenuDivider()
            items()
        }
        .padding(.bottom, 6)
        .frame(width: 330)
        .background(Lib.card)
    }
}

struct MenuDivider: View {
    var body: some View { Rectangle().fill(Lib.line).frame(height: 1).padding(.horizontal, 14).padding(.vertical, 5) }
}

/// سطر في قائمة المادة أو المجلد.
struct FolderMenuRow: View {
    let icon: String
    let label: String
    var danger = false
    var hint: String? = nil
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 14) {
                PhIcon(icon, danger ? Dlg.danger : Lib.muted, 20)
                Text(label).font(Fonts.sans(14.5)).foregroundColor(danger ? Dlg.danger : Lib.text).lineLimit(1)
                if let h = hint { Text(h).font(Fonts.sans(12)).foregroundColor(Lib.muted).lineLimit(1) }
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 12).padding(.vertical, 11)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .padding(.horizontal, 6)
    }
}
