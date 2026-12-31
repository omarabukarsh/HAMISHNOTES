import SwiftUI

// عناصر عائمة فوق الصفحة (مثل أندرويد): شريط البحث في مكان شريط الإدراج، وعلامات نتائجه على حافة الصفحة،
// وكبسولة رقم الصفحة، وكبسولة التكبير التي تظهر أثناء التكبير فقط.

// ---------------------------------------------------------------- البحث

/// شريط البحث العائم تحت شريط الأدوات بألوان الأشرطة العائمة: الكلمة، «1 من 3»، السابق والتالي، والإغلاق.
/// يبحث أثناء الكتابة، و Enter للتالي، و Esc للإغلاق.
struct ReaderSearchBar: View {
    @ObservedObject var session: DocSession
    @FocusState private var focused: Bool

    var body: some View {
        let s = session
        let shape = RoundedRectangle(cornerRadius: 24, style: .continuous)
        HStack(spacing: 6) {
            PhIcon("ph_search", Palette.barMuted, 18)
            TextField("", text: $session.searchQuery,
                      prompt: Text(L("ابحث في نص المستند", "Search the document text")).foregroundColor(Palette.barMuted))
                .font(Fonts.sans(15)).foregroundColor(Palette.barFg).tint(Palette.gold)
                .focused($focused)
                .submitLabel(.search)
                .autocorrectionDisabled()
                .onSubmit {
                    if s.searchHits.isEmpty || s.searchQuery.trimmingCharacters(in: .whitespaces) != s.lastSearched { s.runSearch() } else { s.stepHit(1) }
                    focused = true
                }
                .onKeyPress(.escape) { s.closeSearch(); return .handled }
            Text(status).font(Fonts.sans(13)).foregroundColor(Palette.barMuted).lineLimit(1).fixedSize().monospacedDigit()
            if s.ocrRunning || s.searchReading {
                // الصفحات الممسوحة تُقرأ الآن، ونتائجها تظهر تباعًا
                ProgressView().controlSize(.small).tint(Palette.barMuted)
                    .accessibilityLabel(L("جارٍ قراءة الصفحات", "Reading pages"))
            } else if !s.searchQuery.isEmpty && !s.searchBusy && s.nextUnread() != nil {
                Button { if Premium.shared.require(.ocr) { s.startOcr() } } label: {
                    Text(L("قراءة الكل", "Read all")).font(Fonts.sans(13, .bold)).foregroundColor(Palette.gold).lineLimit(1).fixedSize()
                }
            }
            round(L("السابق", "Previous"), "ph_caret_up") { s.stepHit(-1) }
            round(L("التالي", "Next"), "ph_caret_down") { s.stepHit(1) }
            round(L("إغلاق البحث", "Close search"), "ph_close") { withAnimation(Motion.exit) { s.closeSearch() } }
        }
        .padding(.leading, 16).padding(.trailing, 6)
        .frame(height: 48)
        .frame(maxWidth: 600)
        .background(shape.fill(Palette.barBg).shadow(color: .black.opacity(0.15), radius: 6, y: 2))
        .overlay(shape.stroke(Palette.barLine, lineWidth: 1))
        .contentShape(shape)
        .padding(.horizontal, 16)
        .frame(maxWidth: .infinity)
        .environment(\.onFloatingBar, true)
        // بحث أثناء الكتابة (بعد توقف قصير)، ولا يُعاد البحث عن الكلمة نفسها
        .task(id: s.searchQuery) {
            let q = s.searchQuery.trimmingCharacters(in: .whitespaces)
            guard q != s.lastSearched else { return }
            if q.count == 1 { s.dropStaleSearch() }
            try? await Task.sleep(nanoseconds: UInt64(DocSession.searchDelay(q) * 1_000_000_000))
            // زر البحث قد يكون بدأه أثناء الانتظار
            if !Task.isCancelled && s.searchOpen && q != s.lastSearched { s.runSearch() }
        }
        .onAppear { if s.searchQuery.isEmpty { focused = true } }
    }

    private var status: String {
        let s = session
        if s.searchQuery.trimmingCharacters(in: .whitespaces).isEmpty { return "" }
        if s.lastSearched.isEmpty { return "" }
        if s.searchHits.isEmpty { return s.searchBusy || s.searchReading ? "…" : L("لا نتائج", "No results") }
        let n = "\(s.searchHits.count)" + (s.searchHits.count >= DocSession.maxHits ? "+" : "")
        return L("\(s.searchIndex + 1) من \(n)", "\(s.searchIndex + 1) of \(n)")
    }

    private func round(_ label: String, _ icon: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            PhIcon(icon, Palette.barFg, 16, label)
                .frame(width: 34, height: 34)
                .background(Circle().fill(Palette.barFg.opacity(0.08)))
                .contentShape(Circle())
        }
        .buttonStyle(PressScale())
    }
}

/// علامات نتائج البحث على حافة الصفحة: مكان كل نتيجة في المستند كله، والحالية أغمق. النقر ينقل إليها.
struct SearchHitRail: View {
    @ObservedObject var session: DocSession
    /// حدّ لعدد العلامات (ملف فيه آلاف النتائج يبقى سريعًا)
    private let maxMarks = 400

    var body: some View {
        let s = session
        if s.searchOpen && !s.searchHits.isEmpty && s.pageCount > 0 {
            GeometryReader { g in
                let h = g.size.height
                ZStack(alignment: .top) {
                    RoundedRectangle(cornerRadius: 4).fill(Palette.barFg.opacity(0.06)).padding(.horizontal, 3)
                    ForEach(Array(s.searchHits.prefix(maxMarks).enumerated()), id: \.offset) { i, hit in
                        let cur = i == s.searchIndex
                        let mh: CGFloat = cur ? 6 : 4
                        let y = DocSession.railPosition(page: hit.page, fraction: s.hitFraction(hit), pageCount: s.pageCount) * h
                        ZStack {
                            Color.clear
                            RoundedRectangle(cornerRadius: 2)
                                .fill(cur ? Color(hex: 0xFFEA580C) : Color(hex: 0xFFF59E0B))
                                .frame(height: mh).padding(.horizontal, 2)
                        }
                        .frame(height: 14)
                        .contentShape(Rectangle())
                        .offset(y: min(max(0, y - 7), max(0, h - 14)))
                        .onTapGesture { s.showHit(i) }
                        .accessibilityLabel(L("نتيجة \(i + 1)", "Result \(i + 1)"))
                    }
                }
                .frame(maxHeight: .infinity, alignment: .top)
            }
            .frame(width: 14)
            .padding(.vertical, 12)
            // بجانب مقبض شريط الصفحات (عرضه 22 من الحافة)
            .padding(.trailing, 26)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .trailing)
            .transition(.opacity)
        }
    }
}

// ---------------------------------------------------------------- رقم الصفحة

/// رقم الصفحة وعددها في كبسولة عائمة: واضحة عند تغيّر الصفحة ثم تبهت بعد ثانيتين.
/// تُسحب إلى أي مكان ويُحفظ مكانها؛ النقر يفتح «الانتقال إلى صفحة»، والضغط المطوّل يفتح درج الصفحات.
struct PagePill: View {
    @ObservedObject var session: DocSession
    @EnvironmentObject var app: AppController
    @Binding var sheet: ReaderSheet?
    @State private var size: CGSize = .zero
    @State private var awake = true
    @State private var touch = 0
    @State private var dragFrom: CGPoint? = nil

    var body: some View {
        let s = session
        GeometryReader { g in
            let area = g.size
            let saved = app.pagePillFrac.map { CGPoint(x: $0.x * area.width, y: $0.y * area.height) }
            let pos = clamp(saved ?? CGPoint(x: (area.width - size.width) / 2, y: area.height - size.height - 20), in: area)
            let light = ThemeState.light
            Text("\(s.currentPage + 1) / \(max(1, s.pageCount))")
                .font(Fonts.sans(15, .bold)).monospacedDigit()
                .foregroundColor(light ? .white : Color(hex: 0xFF111111))
                .padding(.horizontal, 14).padding(.vertical, 7)
                .background(RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .fill(light ? Color(hex: 0xE6202024) : Color(hex: 0xEBF0F0F2))
                    .shadow(color: .black.opacity(0.18), radius: 4, y: 2))
                .fixedSize()
                .onGeometryChange(for: CGSize.self) { $0.size } action: { size = $0 }
                .opacity(awake ? 1 : 0.35)
                .contentShape(Rectangle())
                .offset(x: pos.x, y: pos.y)
                .gesture(
                    DragGesture(minimumDistance: 4, coordinateSpace: .global)
                        .onChanged { v in
                            if dragFrom == nil { app.focusSplit(s.id); dragFrom = pos; touch += 1 }
                            let start = dragFrom ?? pos
                            let p = clamp(CGPoint(x: start.x + v.translation.width, y: start.y + v.translation.height), in: area)
                            if area.width > 0, area.height > 0 { app.pagePillFrac = CGPoint(x: p.x / area.width, y: p.y / area.height) }
                        }
                        .onEnded { _ in dragFrom = nil; touch += 1 }
                )
                .onTapGesture { app.focusSplit(s.id); touch += 1; sheet = .jump }
                .onLongPressGesture(minimumDuration: 0.45) { app.focusSplit(s.id); touch += 1; withAnimation(Motion.enter) { s.drawerOpen = true } }
                .accessibilityLabel(L("الصفحة \(s.currentPage + 1) من \(s.pageCount)", "Page \(s.currentPage + 1) of \(s.pageCount)"))
                .accessibilityAddTraits(.isButton)
        }
        // المكان محسوب من اليسار في اللغتين
        .environment(\.layoutDirection, .leftToRight)
        .task(id: "\(s.currentPage)-\(touch)") {
            withAnimation(.easeOut(duration: 0.2)) { awake = true }
            try? await Task.sleep(nanoseconds: 2_000_000_000)
            if !Task.isCancelled && dragFrom == nil { withAnimation(.easeOut(duration: 0.3)) { awake = false } }
        }
    }

    private func clamp(_ p: CGPoint, in area: CGSize) -> CGPoint {
        let m: CGFloat = 8
        return CGPoint(x: min(max(m, p.x), max(m, area.width - size.width - m)),
                       y: min(max(m, p.y), max(m, area.height - size.height - m)))
    }
}

// ---------------------------------------------------------------- التكبير

/// نسبة التكبير مع زرّي التصغير والتكبير: تظهر في الزاوية أثناء التكبير وتختفي بعد ثانيتين.
/// النقر على النسبة يعيدها إلى 100%.
struct ZoomPill: View {
    @ObservedObject var session: DocSession
    @State private var shown = false
    @State private var stamp = 0
    /// تغيّر النسبة عند فتح المستند (ملاءمة العرض) لا يُظهر الكبسولة
    @State private var ready = false

    var body: some View {
        let s = session
        ZStack(alignment: .bottomTrailing) {
            if shown {
                HStack(spacing: 0) {
                    TBtn(action: { s.zoomHook?(1 / 1.25); bump() }) { PhIcon("ph_zoom_out", Palette.barFg, 22, L("تصغير", "Zoom out")) }
                    Button { s.zoomHook?(100 / CGFloat(max(1, s.scalePercent))); bump() } label: {
                        Text("\(s.scalePercent)%").font(Fonts.sans(14, .semibold)).foregroundColor(Palette.barFg).monospacedDigit()
                            .padding(.horizontal, 8).frame(height: 40).contentShape(Rectangle())
                    }
                    .buttonStyle(PressScale())
                    .accessibilityLabel(L("إعادة التكبير إلى 100%", "Reset zoom to 100%"))
                    TBtn(action: { s.zoomHook?(1.25); bump() }) { PhIcon("ph_zoom_in", Palette.barFg, 22, L("تكبير", "Zoom in")) }
                }
                .environment(\.layoutDirection, .leftToRight)
                .padding(.horizontal, 2).frame(height: Chrome.bar)
                .modifier(BarCapsule())
                .transition(.opacity)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomTrailing)
        // بعيدًا عن مقبض شريط الصفحات على الحافة
        .padding(.trailing, 32).padding(.bottom, 16)
        .onChange(of: s.scalePercent) { _, _ in if ready { bump() } }
        .task {
            try? await Task.sleep(nanoseconds: 1_500_000_000)
            ready = true
        }
        .task(id: stamp) {
            guard stamp > 0 else { return }
            try? await Task.sleep(nanoseconds: 2_000_000_000)
            if !Task.isCancelled { withAnimation(Motion.exit) { shown = false } }
        }
    }

    private func bump() {
        withAnimation(Motion.enter) { shown = true }
        stamp += 1
    }
}
