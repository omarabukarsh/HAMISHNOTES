import SwiftUI

/// معاينة الأشرطة في الإعدادات: تبويبان، والشريط الأزرق، والتراجع، وشريط القلم، بالحجم المختار.
struct BarsPreview: View {
    @EnvironmentObject var app: AppController
    @Environment(\.colorScheme) private var themeTick // يعيد الرسم عند تغيير الثيم
    /// المعاينة أصغر من الشاشة بهذا القدر.
    private let shrink: CGFloat = 0.8

    var body: some View {
        ZStack(alignment: .topLeading) {
            Palette.readerDesk
            VStack(spacing: 0) {
                tabs.zIndex(1)
                toolbar.padding(.horizontal, 10).padding(.bottom, 8).background(Palette.chromeRail)
                HStack(spacing: 10) {
                    row(["ph_undo", "ph_redo"], bar: true).modifier(BarCapsule())
                    Spacer(minLength: 0)
                    pens.modifier(BarCapsule())
                    Spacer(minLength: 0)
                }
                .padding(10)
            }
            .barScaled(shrink * app.toolbarScale)
        }
        // ارتفاع ثابت يسع أكبر حجم: خط السحب لا يتحرك تحت الإصبع
        .frame(height: 180 * shrink * AppController.sizeRange.upperBound)
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        .environment(\.toolIconScale, app.iconScale)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }

    private var tabs: some View {
        HStack(spacing: 0) {
            HStack(spacing: 8) {
                Circle().fill(Palette.chromeFg).frame(width: 6, height: 6)
                Text(L("محاضرة 1", "Lecture 1")).font(Fonts.sans(14, .bold)).foregroundColor(Palette.chromeFg)
            }
            .padding(.horizontal, 18).frame(height: Chrome.bar)
            // كالتبويب الحقيقي: زاويتاه السفليتان مقعّرتان فينساب في الشريط تحته
            .background {
                TabFillets(r: HomeTab.radius).fill(Palette.chromeBg)
                UnevenRoundedRectangle(topLeadingRadius: HomeTab.radius, topTrailingRadius: HomeTab.radius, style: .continuous).fill(Palette.chromeBg)
            }
            Text(L("محاضرة 2", "Lecture 2")).font(Fonts.sans(14)).foregroundColor(Palette.chromeRail.luminance < 0.4 ? Palette.chromeMuted : Palette.textSecondary)
                .padding(.horizontal, 18)
            Spacer(minLength: 0)
        }
        .lineLimit(1)
        // بعد زاوية الشريط (10 + 18) وزاوية التبويب (18)
        .padding(.leading, 46).padding(.top, 8)
        .background(Palette.chromeRail)
    }

    private var toolbar: some View {
        HStack(spacing: 0) {
            row(["ph_pages", "ph_bookmark"], bar: false)
            Spacer(minLength: 0)
            TBtn(selected: true, action: {}) { PhIcon("ph_pen_fill", chromeTint(true), 22) }
            row(["ph_eraser", "ph_lasso", "ph_shapes"], bar: false)
            Spacer(minLength: 0)
            row(["ph_fit", "ph_more"], bar: false)
        }
        .environment(\.chromeScale, 1.14)
        .padding(.horizontal, 2).frame(height: Chrome.bar)
        .background(RoundedRectangle(cornerRadius: Chrome.toolbarRadius, style: .continuous).fill(Palette.chromeBg))
    }

    private var pens: some View {
        HStack(spacing: 0) {
            TBtn(selected: true, action: {}) { PhIcon("ph_pen_fill", barTint(true), 22) }
            TBtn(action: {}) { PhIcon("ph_highlighter", barTint(false), 22) }
            ToolbarSep()
            ForEach([0xFF1265DB, 0xFFD93B3B] as [UInt32], id: \.self) { c in Circle().fill(Color(hex: c)).frame(width: 24, height: 24).barItem() }
        }
        .padding(.horizontal, 2).frame(height: Chrome.bar)
    }

    private func row(_ icons: [String], bar: Bool) -> some View {
        HStack(spacing: 0) {
            ForEach(icons, id: \.self) { i in TBtn(action: {}) { PhIcon(i, bar ? Palette.barFg : Palette.chromeFg, 22) } }
        }
        .padding(.horizontal, bar ? 2 : 0).frame(height: Chrome.bar)
    }
}

/// معاينة المجلدات والأغلفة في الإعدادات بالحجم المختار.
struct CoversPreview: View {
    @EnvironmentObject var app: AppController
    @Environment(\.colorScheme) private var themeTick // يعيد الرسم عند تغيير الثيم

    var body: some View {
        let s = app.coverScale
        VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .top, spacing: 12) {
                ForEach([FolderColor.blue, .green, .orange, .purple, .teal, .pink, .red, .yellow], id: \.self) { c in
                    FolderArt(color: c).frame(width: 74 * s, height: 57 * s)
                }
            }
            .frame(height: 57 * AppController.sizeRange.upperBound, alignment: .center)
            HStack(alignment: .top, spacing: 12) {
                ForEach([0xFF7C4DDB, 0xFF1265DB, 0xFF2E9E4F, 0xFFEA6A1F, 0xFFD6458F, 0xFF0E8F86, 0xFFD93B3B, 0xFFE0A100] as [UInt32], id: \.self) { c in
                    RoundedRectangle(cornerRadius: 7, style: .continuous).fill(Color(hex: c).opacity(0.85))
                        .overlay(alignment: .topLeading) {
                            VStack(alignment: .leading, spacing: 5) {
                                RoundedRectangle(cornerRadius: 2).fill(.white.opacity(0.9)).frame(width: 40 * s, height: 5)
                                RoundedRectangle(cornerRadius: 2).fill(.white.opacity(0.6)).frame(width: 26 * s, height: 4)
                            }
                            .padding(9 * s)
                        }
                        .frame(width: 74 * s, height: 92 * s)
                }
            }
            .frame(height: 92 * AppController.sizeRange.upperBound, alignment: .center)
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Lib.bg)
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}
