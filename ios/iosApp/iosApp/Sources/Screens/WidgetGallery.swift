import SwiftUI
import WidgetKit

/// معرض الأدوات للقطات المحاكي (الشاشة الرئيسية لا تُصوَّر آليًا): الأدوات الأربع بمقاساتها على iPad.
struct WidgetGallery: View {
    let page: Int
    let dark: Bool
    @EnvironmentObject var app: AppController

    private let small = CGSize(width: 170, height: 170)
    private let medium = CGSize(width: 379, height: 170)
    private let large = CGSize(width: 379, height: 379)

    var body: some View {
        let e = StudyBoardEntry.sample(app.english)
        var shown = e
        shown.shown = true
        return Group {
            if page == 3 { home(e, shown) } else { gallery(e, shown) }
        }
    }

    private func gallery(_ e: StudyBoardEntry, _ shown: StudyBoardEntry) -> some View {
        ZStack {
            LinearGradient(colors: dark ? [Color(hex: 0xFF1B2433), Color(hex: 0xFF0B0F17)] : [Color(hex: 0xFFB9D3EE), Color(hex: 0xFFE9D8C4)],
                           startPoint: .topLeading, endPoint: .bottomTrailing)
                .ignoresSafeArea()
            HStack(alignment: .top, spacing: 40) {
                if page == 1 {
                    column(L("امتحان قريب", "Upcoming exam")) {
                        tile(small) { ExamSoonView(e: e, family: .systemSmall) }
                        tile(medium) { ExamSoonView(e: e, family: .systemMedium) }
                        tile(small) { ExamSoonView(e: noExam(e), family: .systemSmall) }
                    }
                    column(L("مراجعة سريعة", "Quick review")) {
                        HStack(spacing: 20) {
                            tile(small) { QuickReviewView(e: e, family: .systemSmall) }
                            tile(small) { QuickReviewView(e: shown, family: .systemSmall) }
                        }
                        tile(medium) { QuickReviewView(e: e, family: .systemMedium) }
                        tile(large) { QuickReviewView(e: shown, family: .systemLarge) }
                    }
                } else {
                    column(L("خريطة الدراسة", "Study map")) {
                        tile(small) { StudyMapView(e: e, family: .systemSmall) }
                        tile(medium) { StudyMapView(e: e, family: .systemMedium) }
                        tile(large) { StudyMapView(e: e, family: .systemLarge) }
                    }
                    column(L("المواد هذا الشهر", "Subjects this month")) {
                        tile(small) { SubjectsMonthView(e: e, family: .systemSmall) }
                        tile(medium) { SubjectsMonthView(e: e, family: .systemMedium) }
                        tile(large) { SubjectsMonthView(e: e, family: .systemLarge) }
                    }
                }
            }
            .padding(30)
        }
        .environment(\.colorScheme, dark ? .dark : .light)
    }

    /// الأدوات على صورة حقيقية للشاشة الرئيسية في المحاكي (تُلتقط قبلها وتُمرَّر بـ -hamishHomeBg)، بمقاساتها على iPad.
    private func home(_ e: StudyBoardEntry, _ shown: StudyBoardEntry) -> some View {
        let args = ProcessInfo.processInfo.arguments
        let bg = args.firstIndex(of: "-hamishHomeBg").flatMap { $0 + 1 < args.count ? UIImage(contentsOfFile: args[$0 + 1]) : nil }
        return GeometryReader { g in
            let bgW: CGFloat = bg?.size.width ?? g.size.width
            let bgH: CGFloat = bg?.size.height ?? g.size.height
            let imgH: CGFloat = bgH * g.size.width / max(1, bgW)
            let rowW: CGFloat = 379 * 2 + 170 * 2 + 30 * 3
            let left: CGFloat = max(0, (g.size.width - rowW) / 2)
            let top: CGFloat = g.size.height * 0.52
            ZStack(alignment: .topLeading) {
                if let bg { Image(uiImage: bg).resizable().frame(width: g.size.width, height: imgH) } else { Color.black }
                VStack(alignment: .leading, spacing: 30) {
                    HStack(alignment: .top, spacing: 30) {
                        tile(medium) { ExamSoonView(e: e, family: .systemMedium) }
                        tile(small) { QuickReviewView(e: e, family: .systemSmall) }
                        tile(small) { StudyMapView(e: e, family: .systemSmall) }
                        tile(medium) { SubjectsMonthView(e: e, family: .systemMedium) }
                    }
                }
                .padding(.leading, left)
                .padding(.top, top)
            }
            .environment(\.layoutDirection, .leftToRight)
        }
        .ignoresSafeArea()
        .statusBarHidden(true)
        .environment(\.colorScheme, dark ? .dark : .light)
    }

    private func noExam(_ e: StudyBoardEntry) -> StudyBoardEntry {
        var x = e
        x.examDays = -1
        return x
    }

    private func column<C: View>(_ title: String, @ViewBuilder _ content: () -> C) -> some View {
        VStack(alignment: .leading, spacing: 20) {
            Text(title).font(Fonts.sans(15, .bold)).foregroundColor(dark ? .white.opacity(0.85) : Color(hex: 0xFF1E2D52))
            content()
        }
    }

    private func tile<C: View>(_ size: CGSize, @ViewBuilder _ content: () -> C) -> some View {
        let v = content()
        return TileBG(dark: dark) {
            v.padding(16)
        }
        .frame(width: size.width, height: size.height)
    }
}

private struct TileBG<C: View>: View {
    let dark: Bool
    @ViewBuilder let content: () -> C
    var body: some View {
        content()
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(WX.bg(dark ? .dark : .light))
            .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
            .shadow(color: .black.opacity(0.18), radius: 10, y: 4)
    }
}
