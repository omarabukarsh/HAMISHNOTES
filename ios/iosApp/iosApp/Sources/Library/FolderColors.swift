import SwiftUI

/// ألوان المجلدات (وجه المجلد وظهره الأغمق). يُحفظ الاسم نفسه الذي يحفظه تطبيق أندرويد.
enum FolderColor: String, CaseIterable {
    case blue = "BLUE", teal = "TEAL", green = "GREEN", yellow = "YELLOW", orange = "ORANGE", red = "RED", pink = "PINK", purple = "PURPLE"

    var faceHex: UInt32 {
        switch self {
        case .blue: return 0xFF1265DB
        case .teal: return 0xFF0E8F86
        case .green: return 0xFF2E9E4F
        case .yellow: return 0xFFE0A100
        case .orange: return 0xFFEA6A1F
        case .red: return 0xFFD93B3B
        case .pink: return 0xFFD6458F
        case .purple: return 0xFF7C4DDB
        }
    }

    var backHex: UInt32 {
        switch self {
        case .blue: return 0xFF0E52B4
        case .teal: return 0xFF0A6B64
        case .green: return 0xFF20763A
        case .yellow: return 0xFFAD7B00
        case .orange: return 0xFFB54D12
        case .red: return 0xFFA62828
        case .pink: return 0xFFA3306B
        case .purple: return 0xFF5B34AB
        }
    }

    /// مجلد «بلا موضوع» في الإحصاءات (ليس لونًا يُختار).
    static let grayFace = Color(hex: 0xFF6E7B91), grayBack = Color(hex: 0xFF556074)

    var face: Color { Color(hex: faceHex) }
    var back: Color { Color(hex: backHex) }

    /// المجلد الداخلي فاتح بإطار من لونه: ظهره وخلفيته الخفيفة.
    var innerBack: Color { self == .blue ? Color(hex: 0xFF5B8FE0) : Color(hex: ColorMath.lerp(faceHex, 0xFFFFFFFF, 0.3)) }
    func innerFace(dark: Bool) -> Color {
        if self == .blue { return dark ? Color(hex: 0xFF12264A) : Color(hex: 0xFFE3EDFC) }
        return Color(hex: dark ? ColorMath.lerp(0xFF101216, faceHex, 0.3) : ColorMath.lerp(0xFFFFFFFF, faceHex, 0.12))
    }

    var label: String {
        switch self {
        case .blue: return L("أزرق", "Blue")
        case .teal: return L("فيروزي", "Teal")
        case .green: return L("أخضر", "Green")
        case .yellow: return L("أصفر", "Yellow")
        case .orange: return L("برتقالي", "Orange")
        case .red: return L("أحمر", "Red")
        case .pink: return L("وردي", "Pink")
        case .purple: return L("بنفسجي", "Purple")
        }
    }
}

/// «لون المجلد» وثمانية ألوان في صف؛ المختار بحلقة وعلامة.
struct FolderColorRow: View {
    let selected: FolderColor
    let onPick: (FolderColor) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(L("لون المجلد", "Folder color")).font(Fonts.sans(12)).foregroundColor(Lib.muted)
            HStack(spacing: 0) {
                ForEach(FolderColor.allCases, id: \.self) { c in
                    let on = c == selected
                    if c != .blue { Spacer(minLength: 0) }
                    Button { onPick(c) } label: {
                        Circle().fill(c.face).frame(width: 27, height: 27)
                            .overlay { if on { PhIcon("ph_check", .white, 15) } }
                            .frame(width: 35, height: 35)
                            .overlay { if on { Circle().strokeBorder(Lib.text, lineWidth: 2) } }
                            .contentShape(Circle())
                    }
                    .buttonStyle(PressScale(scale: 0.9))
                    .accessibilityLabel(c.label)
                    .accessibilityAddTraits(on ? .isSelected : [])
                    .accessibilityIdentifier("folder-color-" + c.rawValue)
                }
            }
        }
        .animation(Motion.enter, value: selected)
    }
}
