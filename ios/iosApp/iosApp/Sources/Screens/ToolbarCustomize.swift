import SwiftUI

// تخصيص شريط الأدوات و«تعرّف على الأدوات». الرسم المتحرك لكل أداة في ToolDemos.swift.

/// أقسام القائمة بترتيب ظهورها.
enum ToolGroup: CaseIterable {
    case basic, optional, more

    var title: String {
        switch self {
        case .basic: return L("الأساسيات", "Basics")
        case .optional: return L("أدوات اختيارية", "Optional tools")
        case .more: return L("المزيد في التطبيق", "More in the app")
        }
    }
}

struct ToolInfo: Identifiable {
    let id: String
    let name: String
    let benefit: String
    let icon: String
    var essential = false
    var tourOnly = false

    var group: ToolGroup { essential ? .basic : (tourOnly ? .more : .optional) }
}

enum ToolCatalog {
    static var all: [ToolInfo] { [
        ToolInfo(id: "pen", name: L("الأقلام", "Pens"), benefit: L("اكتب وارسم بقلم جاف أو حبر أو رصاص، بأي لون وحجم. الضغط على القلم يغيّر سماكة الخط.", "Write and draw with a ballpoint, fountain pen or pencil in any color and size. Pen pressure changes the line width."), icon: "ph_pen_nib", essential: true),
        ToolInfo(id: "highlighter", name: L("الهايلايتر", "Highlighter"), benefit: L("ظلّل الجمل المهمة. بحواف دائرية ناعمة ويظهر خلف النص فيبقى النص واضحًا.", "Highlight important sentences. Soft rounded edges, drawn behind the text so it stays clear."), icon: "ph_highlighter", essential: true),
        ToolInfo(id: "eraser", name: L("الممحاة", "Eraser"), benefit: L("تمسح الكتابة أو الكلمات المظللة التي تلمسها فقط، والباقي يبقى كما هو.", "Erases only the writing or highlighted words it touches; everything else stays."), icon: "ph_eraser", essential: true),
        ToolInfo(id: "laser", name: L("مؤشر الليزر", "Laser pointer"), benefit: L("للشرح أمام غيرك: نقطة متوهجة أو خط يختفي وحده دون أن يُحفظ.", "For presenting: a glowing dot or a line that fades by itself and is never saved."), icon: "ph_laser", essential: true),
        ToolInfo(id: "shapes", name: L("الأشكال", "Shapes"), benefit: L("ارسم خطًا أو سهمًا أو مستطيلًا أو دائرة باليد، وأبقِ القلم ثابتًا لحظة في نهاية الرسم فيصبح شكلًا مرتبًا.", "Draw a line, arrow, rectangle or circle by hand, and hold the pen still for a moment at the end: it becomes a neat shape."), icon: "ph_shapes", essential: true),
        ToolInfo(id: "bookmark", name: L("العلامة المرجعية", "Bookmark"), benefit: L("علّم الصفحات المهمة بشريط، وتجدها في «العلامات» داخل درج الصفحات.", "Mark important pages with a ribbon; find them under “Bookmarks” in the pages drawer."), icon: "ph_bookmark"),
        ToolInfo(id: "timer", name: L("مؤقت الدراسة", "Study timer"), benefit: L("جلسة دراسة ثم راحة بالمدة التي تختارها في الإعدادات، في نافذة عائمة تسحبها إلى أي مكان وتطويها إلى شريحة صغيرة. أوقفه مؤقتًا أو أنهه متى شئت، ووقته يُحسب في إحصاءاتك.", "A study session then a break, with durations you choose in Settings, in a floating window you can drag anywhere and fold into a small chip. Pause or stop it anytime; its time counts in your stats."), icon: "ph_timer"),
        ToolInfo(id: "image", name: L("إضافة صورة", "Add image"), benefit: L("أضف صورة فوق الصفحة، ثم حرّكها وغيّر حجمها.", "Place an image on the page, then move and resize it."), icon: "ph_image"),
        ToolInfo(id: "stickers", name: L("الملصقات", "Stickers"), benefit: L("ضع ملصقًا جاهزًا على الصفحة، أو اصنع ملصقاتك من صورة أو من رسمك فتبقى محفوظة في التطبيق.", "Put a ready-made sticker on the page, or make your own from a photo or your drawing; they stay saved in the app."), icon: "ph_sticker"),
        ToolInfo(id: "lasso", name: L("التحديد الحر", "Lasso"), benefit: L("أحِط بالقلم حول كتابتك لتحديدها، ثم اسحبها أو كبّرها بالمقبض أو غيّر لونها أو انسخها أو حوّلها إلى نص مكتوب أو احذفها.", "Loop around your writing to select it, then drag it, resize with the handle, recolor, duplicate, convert to typed text or delete."), icon: "ph_lasso"),
        ToolInfo(id: "autofont", name: L("Aa تحويل الكتابة تلقائياً", "Aa Auto-convert handwriting"), benefit: L("اكتب بالقلم كالعادة؛ عند إنهاء الجملة تتحول في مكانها إلى الخط الذي تختاره، والتراجع يعيدها لخط يدك.", "Write as usual; when you finish a sentence it turns into the font you chose, in place. Undo brings your handwriting back."), icon: "ph_beautify"),
        ToolInfo(id: "shapetool", name: L("أداة الأشكال", "Shapes tool"), benefit: L("ارسم مستطيلًا أو دائرة أو مثلثًا أو معينًا أو خطًا أو سهمًا أو موصلًا بالسحب، مع نمط الخط وسماكته ورؤوس الأسهم.", "Drag to draw rectangles, circles, triangles, diamonds, lines, arrows or connectors, with line style, thickness and arrowheads."), icon: "ph_shapes"),
        ToolInfo(id: "sticky", name: L("ملاحظة لاصقة", "Sticky note"), benefit: L("اختر لونًا وانقر على الصفحة لتضع ملاحظة تكتب عليها؛ اسحبها لتحريكها، واطوها لتصبح مربعًا صغيرًا.", "Pick a color and tap the page to place a note you write on; drag to move it, and collapse it to a small square."), icon: "ph_sticky_note"),
        ToolInfo(id: "tape", name: L("الشريط اللاصق", "Tape"), benefit: L("ضع شريطًا فوق الكلمات أو الإجابات لتخفيها، ثم انقر عليه لتكشف ما تحته وانقر مرة ثانية لتخفيه. مفيد للمراجعة واختبار نفسك.", "Put tape over words or answers to hide them, then tap it to reveal what is under it and tap again to hide it. Handy for review and self-testing."), icon: "ph_tape"),
        ToolInfo(id: "link", name: L("رابط إلى صفحة", "Page link"), benefit: L("ضع على الصفحة رابطًا إلى صفحة أخرى أو مستند آخر (مثل «جدول المضادات ص 12»)؛ انقر عليه لتنتقل، ويظهر زر للرجوع.", "Place a link to another page or document (e.g. “antibiotics table p. 12”); tap it to jump, with a Back button."), icon: "ph_link"),
        ToolInfo(id: "record", name: L("تسجيل المحاضرة", "Lecture recording"), benefit: L("سجّل الصوت أثناء الكتابة؛ كل خط يُربط بلحظته، فتحدد الكتابة لاحقًا وتسمع ما قيل وقتها.", "Record audio while writing; every stroke is linked to its moment, so you can lasso writing later and hear what was said."), icon: "ph_mic"),
        ToolInfo(id: "split", name: L("مستندان جنبًا إلى جنب", "Split view"), benefit: L("اعرض مستندًا آخر بجانب الحالي (مثل الكتاب والملخص) واسحب الفاصل لتغيير العرض.", "Show another document next to this one (e.g. book and notes) and drag the divider to resize."), icon: "ph_split"),
        ToolInfo(id: "zoomwin", name: L("نافذة الكتابة المكبّرة", "Zoom writing window"), benefit: L("اكتب بخط كبير في نافذة أسفل الشاشة فيظهر صغيرًا ومرتبًا على الصفحة. انقر الصفحة لنقل المنطقة.", "Write large in a window at the bottom; it appears small and neat on the page. Tap the page to move the area."), icon: "ph_zoom_write"),
        ToolInfo(id: "night", name: L("القراءة الليلية", "Night reading"), benefit: L("صفحات داكنة ونص فاتح للمذاكرة ليلًا، مع بقاء ألوان كتابتك وتظليلك.", "Dark pages with light text for night study; your ink and highlight colors are kept."), icon: "ph_moon"),
        ToolInfo(id: "text", name: L("مربع نص", "Text box"), benefit: L("اكتب بلوحة المفاتيح في أي مكان من الصفحة.", "Type with the keyboard anywhere on the page."), icon: "ph_text"),
        ToolInfo(id: "addpage", name: L("إضافة صفحات", "Add pages"), benefit: L("أضف صفحة فارغة (مسطرة أو مربعات) أو صفحات من ملف PDF آخر.", "Add a blank page (lined or grid) or pages from another PDF."), icon: "ph_add_page"),
        ToolInfo(id: "search", name: L("البحث", "Search"), benefit: L("ابحث عن كلمة داخل المستند، حتى في خط يدك، وتنقّل بين النتائج.", "Find a word in the document, even in your handwriting, and move between results."), icon: "ph_search"),
        ToolInfo(id: "export", name: L("الحفظ PDF", "Save as PDF"), benefit: L("احفظ المستند مع كتابتك وتظليلك، أو احفظ الملخص وحده كملف PDF.", "Save the document with your writing and highlights, or save the summary alone as a PDF."), icon: "ph_export"),
        ToolInfo(id: "undo", name: L("التراجع والإعادة", "Undo and redo"), benefit: L("نافذة صغيرة عائمة في أقصى يسار الصفحة تتراجع عن آخر تعديل أو تعيده. أو انقر الصفحة بإصبعين للتراجع وبثلاثة للإعادة.", "A small floating window at the far left of the page that undoes or redoes the last change. Or tap the page with two fingers to undo and three to redo."), icon: "ph_undo"),
        ToolInfo(id: "fit", name: L("ملاءمة الصفحة", "Fit page"), benefit: L("اعرض الصفحة كاملة على الشاشة، ونقرة ثانية تعيد ملء العرض.", "Show the whole page on screen; tap again to fill the width."), icon: "ph_fit"),
        ToolInfo(id: "focus", name: L("وضع القراءة فقط", "Read-only mode"), benefit: L("زر العين يوقف الكتابة ويخفي الأشرطة: القلم يمرّر الصفحة ولا يكتب ولا يمسح، فتقرأ دون أن تخطّ شيئًا بالخطأ. زر الخروج في الأعلى يعيد الأدوات. وضع التركيز (إخفاء الأشرطة فقط) في قائمة «⋮».", "The eye button stops writing and hides the bars: the pen scrolls the page and never writes or erases, so you can read without stray marks. The exit button at the top brings the tools back. Focus mode (hide bars only) is in the “⋮” menu."), icon: "ph_eye"),
        ToolInfo(id: "summary", name: L("الملخصات", "Summaries"), benefit: L("كل ما تلتقطه بالهايلايتر يُجمع مرتبًا في درج «ملخصات»: عناوين وفقرات وجداول تعدّلها بنفسك.", "Everything you snap with the highlighter is collected in the “Summaries” drawer: headings, paragraphs and tables you can edit."), icon: "ph_summary", tourOnly: true),
        ToolInfo(id: "presets", name: L("أقلامي المفضلة", "Favorite pens"), benefit: L("النجمة في شريط الأقلام تفتح أقلامك المفضلة تحته: «+» يحفظ القلم الحالي بلونه وحجمه، ونقرة واحدة تعيده. اضغط مطولًا لحذفه.", "The star in the pen bar opens your favorite pens below it: “+” saves the current pen with its color and size, and one tap brings it back. Long-press to remove."), icon: "ph_star", tourOnly: true),
        ToolInfo(id: "outline", name: L("فهرس المحاضرة", "Lecture contents"), benefit: L("إن كان في ملف PDF فهرس عناوين يظهر في درج الصفحات تحت «الفهرس»، والنقر ينقلك للفصل.", "If the PDF has a table of contents it appears under “Contents” in the pages drawer; tap to jump."), icon: "ph_list", tourOnly: true),
        ToolInfo(id: "pages", name: L("ترتيب الصفحات", "Arrange pages"), benefit: L("اضغط مطولًا على صفحة في درج الصفحات لتحريكها أو نسخها أو حذفها.", "Long-press a page in the pages drawer to move, duplicate or delete it."), icon: "ph_pages", tourOnly: true),
        ToolInfo(id: "translate", name: L("الترجمة", "Translation"), benefit: L("حدّد نصًا واختر «ترجمة»: 59 لغة على الجهاز، ويمكنك تعديل النص وترجمته.", "Select text and choose “Translate”: 59 languages on the device, and you can edit the text and its translation."), icon: "ph_translate", tourOnly: true),
        ToolInfo(id: "exam", name: L("موعد الامتحان", "Exam countdown"), benefit: L("اضغط مطولًا على الموضوع واختر «الامتحان»: تظهر الأيام المتبقية بجانب اسمه.", "Long-press a topic and choose “Exam”: the days left appear next to its name."), icon: "ph_timer", tourOnly: true),
        ToolInfo(id: "cards", name: L("البطاقات", "Cards"), benefit: L("اصنع بطاقة بعنوان ومحتوى تكتبهما بنفسك، واقلبها للمراجعة. من «بطاقات» في درج الملخصات.", "Make cards with your own title and content and flip them to review. From “Cards” in the summaries drawer."), icon: "ph_cards", tourOnly: true)
    ] }
    static var essentials: [ToolInfo] { all.filter { $0.essential } }
    static var optional: [ToolInfo] { all.filter { !$0.essential && !$0.tourOnly } }
    /// أدوات الإدراج: في شريط عائم ثانٍ يفتحه سهم في شريط الأدوات.
    static let insertKeys = ["image", "stickers", "text", "sticky", "link", "split", "record", "zoomwin", "addpage", "search", "night", "export"]
}
struct ToolbarCustomizeSheet: View {
    @EnvironmentObject var app: AppController
    @Environment(\.dismiss) private var dismiss
    @State private var selected = ToolbarCustomizeSheet.startTool
    /// الأداة المفتوحة أولًا (لقطات العرض تختار غيرها).
    static var startTool = 0

    var body: some View {
        VStack(spacing: 0) {
            header
            Rectangle().fill(Palette.divider).frame(height: 1)
            VStack(spacing: 16) {
                topRow
                bottomRow
            }
            .padding(.horizontal, 22).padding(.top, 18).padding(.bottom, 22)
        }
        .background(Palette.background)
    }

    private var header: some View {
        HStack {
            VStack(alignment: .leading, spacing: 2) {
                Text(L("شريط الأدوات", "Toolbar")).font(Fonts.display(24)).foregroundColor(Palette.textPrimary)
                Text(L("اختر شكل شريطك والأدوات التي تظهر فيه.", "Choose how your toolbar looks and which tools it shows.")).font(Fonts.sans(13)).foregroundColor(Palette.textSecondary)
            }
            Spacer()
            Button { app.resetToolbar() } label: {
                Text(L("↺ استعادة الافتراضي", "↺ Restore default")).font(Fonts.sans(13, .bold)).foregroundColor(Palette.goldDeep)
                    .padding(.horizontal, 14).padding(.vertical, 8).background(Capsule().fill(Palette.goldSoft))
            }
            CloseButton { dismiss() }.padding(.leading, 10)
        }
        .padding(.leading, 26).padding(.trailing, 18).padding(.vertical, 18)
        .background(Palette.surface)
    }

    /// المعاينة الحية وبجانبها خيارا شكل الشريط.
    private var topRow: some View {
        HStack(alignment: .top, spacing: 16) {
            livePreview.frame(maxWidth: .infinity)
            VStack(spacing: 12) {
                styleOption(.penBar, L("شريط الأقلام", "Pen bar"), L("زر قلم واحد يفتح شريطًا فيه كل الأقلام والألوان.", "One pen button opens a bar with all pens and colors."))
                styleOption(.classic, L("الكلاسيكي", "Classic"), L("القلم والهايلايتر زرّان منفصلان.", "Pen and highlighter as separate buttons."))
            }
            .frame(width: 300)
        }
        .fixedSize(horizontal: false, vertical: true)
    }

    /// قائمة كل الأدوات وبجانبها شرح الأداة المختارة.
    private var bottomRow: some View {
        let tools = ToolCatalog.all
        let i = min(max(selected, 0), tools.count - 1)
        return HStack(alignment: .top, spacing: 16) {
            toolList(tools, i).frame(width: 300)
            detail(tools, i).frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .frame(maxHeight: .infinity)
    }

    private func toolList(_ tools: [ToolInfo], _ sel: Int) -> some View {
        ScrollViewReader { proxy in
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 2) {
                    ForEach(Array(tools.enumerated()), id: \.element.id) { i, t in
                        if i == 0 || tools[i - 1].group != t.group { groupTitle(t.group, first: i == 0) }
                        toolRow(t, i == sel).id(i)
                            .contentShape(Rectangle())
                            .onTapGesture { selected = i }
                            .accessibilityElement(children: .combine)
                            .accessibilityIdentifier("tool-" + t.id)
                    }
                }
                .padding(8)
            }
            .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(Palette.surface))
            .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).stroke(Palette.divider, lineWidth: 1))
            .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
            .onAppear { if selected > 0 { proxy.scrollTo(selected, anchor: .center) } }
            .onChange(of: selected) { _, v in withAnimation(.easeOut(duration: 0.2)) { proxy.scrollTo(v, anchor: .center) } }
        }
    }

    private func groupTitle(_ g: ToolGroup, first: Bool) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            if !first { Rectangle().fill(Palette.divider).frame(height: 1).padding(.top, 8) }
            Text(g.title).font(Fonts.sans(12.5, .bold)).foregroundColor(Palette.textSecondary)
                .padding(.horizontal, 10).padding(.top, 12).padding(.bottom, 6)
        }
    }

    /// لون صف الأداة المختارة: أزرق فاتح يبقى معه المفتاح والنص واضحين.
    private var rowFill: Color { ThemeState.light ? Color(hex: 0xFFC9DCF9) : Color(hex: 0xFF1B3560) }

    private func toolRow(_ t: ToolInfo, _ on: Bool) -> some View {
        HStack(spacing: 12) {
            PhIcon(t.icon, Palette.textPrimary, 19).frame(width: 24, height: 32)
            Text(t.name).font(Fonts.sans(13.5, .bold)).foregroundColor(Palette.textPrimary).lineLimit(1).minimumScaleFactor(0.8)
            Spacer(minLength: 4)
            rowControl(t)
        }
        .padding(.horizontal, 10).padding(.vertical, 4)
        .frame(minHeight: 44)
        .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(on ? rowFill : Color.clear))
    }

    @ViewBuilder
    private func rowControl(_ t: ToolInfo) -> some View {
        if t.essential {
            alwaysOn
        } else if !t.tourOnly {
            Toggle("", isOn: visibleBinding(t.id)).labelsHidden().tint(Palette.gold)
        }
    }

    private var alwaysOn: some View {
        Text(L("دائمًا ظاهرة", "Always on")).font(Fonts.sans(10.5, .bold)).foregroundColor(Palette.goldDeep)
            .padding(.horizontal, 8).padding(.vertical, 3).background(Capsule().fill(Palette.goldSoft))
    }

    private func visibleBinding(_ id: String) -> Binding<Bool> {
        Binding(get: { app.toolVisible(id) }, set: { app.setToolVisible(id, $0) })
    }

    private func detail(_ tools: [ToolInfo], _ i: Int) -> some View {
        let t = tools[i]
        return VStack(alignment: .leading, spacing: 0) {
            ToolDemo(id: t.id).frame(maxWidth: .infinity, minHeight: 150, maxHeight: .infinity)
            HStack(spacing: 12) {
                PhIcon(t.icon, Palette.navy, 22).frame(width: 42, height: 42)
                    .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Palette.navySoft))
                Text(t.name).font(Fonts.display(20)).foregroundColor(Palette.textPrimary).lineLimit(1)
                Spacer(minLength: 8)
                detailBadge(t)
            }
            .padding(.top, 16)
            Text(t.benefit).font(Fonts.sans(14)).foregroundColor(Palette.textSecondary).lineSpacing(5)
                .fixedSize(horizontal: false, vertical: true).padding(.top, 8)
            HStack {
                arrow(I18n.english ? "‹" : "›", i > 0) { selected = i - 1 }
                Spacer()
                Text(L("\(i + 1) من \(tools.count)", "\(i + 1) of \(tools.count)")).font(Fonts.sans(12)).foregroundColor(Palette.textSecondary)
                Spacer()
                arrow(I18n.english ? "›" : "‹", i < tools.count - 1) { selected = i + 1 }
            }
            .padding(.top, 14)
        }
        .padding(18)
        .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(Palette.surface))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).stroke(Palette.divider, lineWidth: 1))
    }

    @ViewBuilder
    private func detailBadge(_ t: ToolInfo) -> some View {
        if t.essential {
            alwaysOn
        } else if !t.tourOnly {
            Toggle("", isOn: visibleBinding(t.id)).labelsHidden().tint(Palette.gold)
        }
    }

    private func arrow(_ g: String, _ enabled: Bool, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(g).font(.system(size: 20)).foregroundColor(enabled ? Palette.navy : Palette.divider)
                .frame(width: 38, height: 38).overlay(Circle().stroke(Palette.divider, lineWidth: 1))
        }
        .disabled(!enabled)
    }
    /// شريط مصغّر يطابق شريط القارئ الحقيقي: أزرق بأيقونات بيضاء والأداة المختارة على شريحة بيضاء،
    /// وأدوات الإدراج خلف السهم، ويتغيّر فورًا مع الاختيار. في نمط «شريط الأقلام» يكون الهايلايتر خلف زر القلم.
    private var livePreview: some View {
        let shown = ToolCatalog.essentials + ToolCatalog.optional.filter { app.toolVisible($0.id) }
        let penBar = app.toolbarStyle == .penBar
        // في نمط شريط الأقلام يدخل الهايلايتر في شريط القلم؛ والأشكال بتثبيت القلم بلا زر؛ والتراجع في نافذته العائمة
        let onBar = shown.filter { !(penBar && $0.id == "highlighter") && $0.id != "undo" && $0.id != "shapes" && !ToolCatalog.insertKeys.contains($0.id) }
        let essentialsOnBar = onBar.filter { $0.essential }.count
        let hasInsert = shown.contains { ToolCatalog.insertKeys.contains($0.id) }
        let light = ThemeState.light
        let stage = light ? [Color(hex: 0xFFE9EDF3), Color(hex: 0xFFDDE3EC)] : [Color(hex: 0xFF15171C), Color(hex: 0xFF101114)]
        let stageShape = RoundedRectangle(cornerRadius: 16, style: .continuous)
        return VStack(spacing: 8) {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 4) {
                        ForEach(Array(onBar.enumerated()), id: \.element.id) { i, t in
                            if i == essentialsOnBar { Rectangle().fill(Palette.chromeLine).frame(width: 1, height: 24).padding(.horizontal, 4) }
                            PhIcon(t.icon, i == 0 ? Palette.chromeOnChip : Palette.chromeFg, 20).frame(width: 38, height: 38)
                                .background(RoundedRectangle(cornerRadius: 11, style: .continuous).fill(i == 0 ? Palette.chromeChip : Color.clear))
                        }
                        if hasInsert {
                            Rectangle().fill(Palette.chromeLine).frame(width: 1, height: 24).padding(.horizontal, 4)
                            PhIcon("ph_caret_down", Palette.chromeFg, 18).frame(width: 38, height: 38)
                        }
                    }
                    .padding(.horizontal, 8).padding(.vertical, 6)
                    .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(Palette.chromeBg).shadow(color: .black.opacity(0.12), radius: 6, y: 2))
                    .padding(4)
                }
                .fixedSize(horizontal: false, vertical: true)
                Text(L("معاينة حية", "Live preview")).font(Fonts.sans(12)).foregroundColor(Palette.textSecondary)
            }
            .padding(.vertical, 14).padding(.horizontal, 10)
            .frame(maxWidth: .infinity)
            .frame(maxHeight: .infinity)
            .background(stageShape.fill(LinearGradient(colors: stage, startPoint: .top, endPoint: .bottom)))
            .overlay(stageShape.stroke(Palette.divider, lineWidth: 1))
    }

    private func styleOption(_ s: ToolbarStyle, _ t: String, _ d: String) -> some View {
        let sel = app.toolbarStyle == s
        let shape = RoundedRectangle(cornerRadius: 16, style: .continuous)
        return Button { app.toolbarStyle = s } label: {
            HStack(alignment: .top, spacing: 12) {
                Circle().stroke(sel ? Palette.navy : Color(hex: 0xFFCDD2DA), lineWidth: sel ? 6 : 2).frame(width: 20, height: 20).padding(.top, 1)
                VStack(alignment: .leading, spacing: 4) {
                    Text(t).font(Fonts.sans(15, .bold)).foregroundColor(Palette.textPrimary)
                    Text(d).font(Fonts.sans(12)).foregroundColor(Palette.textSecondary).multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 0)
            }
            .padding(14)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .background(shape.fill(Palette.surface))
            .overlay(shape.stroke(sel ? Palette.navy : Palette.divider, lineWidth: sel ? 2 : 1))
        }
    }
}
