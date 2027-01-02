import SwiftUI
import AudioToolbox
import PDFKit
import UserNotifications
import LocalAuthentication
import Combine

/// أنواع الرسائل المنبثقة أسفل الشاشة.
enum MsgKind { case tip, done, error }

/// حالة التطبيق كله: المكتبة، التبويبات المفتوحة، الأدوات، والإعدادات.
final class AppController: ObservableObject {
    static let shared = AppController()

    let repo = Repository.shared
    private let prefs = UserDefaults.standard

    // ---------- المكتبة ----------
    @Published var library: [DocEntry] = []
    @Published var libraryLoaded = false
    @Published var importing = false
    /// نافذة إضافة الملف: الاسم والنسبة والمرحلة (nil = لا نافذة).
    /// title: عنوان النافذة بدل «جارٍ إضافة الملفات» (مثل إنشاء ملاحظة من الصور).
    struct ImportProgress: Equatable { var name: String; var fraction: Double; var phase: String; var index: Int; var count: Int; var title: String? = nil }
    @Published var importProgress: ImportProgress? = nil
    var importCancel = false
    @Published var libraryFilter: LibraryFilter = .recent
    @Published var libraryFolder: String? = nil
    @Published var folders: [String] = []
    /// ترتيب المواد والمجلدات في صفحة المكتبة (folders و sections بترتيب القائمة الجانبية).
    @Published var pageOrder: [String] = []
    /// أقسام المواد (مستوى واحد): كل قسم مسار «المادة/القسم»، وحقل folder في المستند يحمل المسار نفسه
    /// حين يكون داخل قسم. المستندات القديمة (اسم المادة فقط) تبقى كما هي.
    @Published var sections: [String] = []
    @Published private(set) var folderColors: [String: FolderColor] = [:]
    /// المواد المفتوحة أقسامها في الشريط الجانبي.
    @Published var expandedSubjects: [String] = []
    /// داخل مجلد المادة: true = كل مستنداتها مع الأقسام، false = التي بلا قسم فقط.
    @Published var subjectShowAll = false
    /// زر «الكل» في «كل المستندات» مغلق: المستندات التي ليست في أي مادة فقط (الافتراضي).
    @Published var allLooseOnly = true
    /// للقطات: معرض الأدوات (الصفحة 1 أو 2؛ سالبة = الوضع الداكن).
    @Published var demoGallery: Int? = nil
    /// صفحة PDF محوّلة من عرض (لقطات المحاكي فقط).
    @Published var demoSlide: UIImage? = nil
    /// للقطات: يطلب فتح قائمة المجلد التجريبية.
    @Published var demoMenuTick = 0
    @Published var librarySort: SortMode = .lastOpened { didSet { prefs.set(librarySort.rawValue, forKey: "lib_sort") } }
    @Published var libraryQuery = ""
    /// طلب فتح صفحة البحث في المكتبة (من اختصار لوحة المفاتيح أو لقطات المعاينة).
    @Published var librarySearchRequest: String? = nil
    /// طلب فتح نافذة النقل لهذه المستندات (لقطات المعاينة).
    @Published var libraryMoveRequest: [String] = []
    /// لفتح نافذة من المكتبة: "cover:<id>" أو "newnote".
    @Published var librarySheetRequest: String?
    /// ملف مادة بالاسم نفسه لمادة موجودة: ينتظر «مادة جديدة» أو «دمج».
    @Published var subjectImportPending: SubjectPackage.Pending? {
        didSet { if oldValue != nil && subjectImportPending == nil { SubjectPackage.nextWaiting() } }
    }

    // ---------- التبويبات ----------
    @Published var tabs: [DocSession] = []
    /// مستندات لها تبويب ولم تُحمَّل بعد (فُتحت مع مجموعة): تُحمَّل عند ضغط تبويبها.
    @Published private(set) var waitingTabs: [String] = []
    /// ترتيب التبويبات كلها، المحمّلة والمنتظرة.
    @Published private var tabOrder: [String] = []

    struct TabRef: Identifiable, Equatable {
        let id: String
        let title: String
    }

    /// التبويبات كما تظهر في الشريط.
    var strip: [TabRef] {
        let all = tabs.map { TabRef(id: $0.id, title: $0.title) } + waitingTabs.compactMap { id in entry(id).map { TabRef(id: id, title: $0.name) } }
        let at = Dictionary(tabOrder.enumerated().map { ($0.element, $0.offset) }, uniquingKeysWith: { a, _ in a })
        // ما ليس في الترتيب بعد يأتي في آخره
        return all.enumerated().sorted { (at[$0.element.id] ?? tabOrder.count + $0.offset) < (at[$1.element.id] ?? tabOrder.count + $1.offset) }.map(\.element)
    }
    @Published var activeId: String? = nil
    @Published var splitId: String? = nil
    /// آخر مستند لُمس في الشاشة المقسومة (انظر focusId).
    @Published var splitFocusId: String? = nil
    @Published var focusMode = false
    /// وضع القراءة فقط: القلم لا يكتب ولا يمسح (يمرّر الصفحة كالإصبع)، وتُخفى الأشرطة كلها كوضع التركيز.
    @Published var readOnly = false
    @Published var linkBack: (String, Int)? = nil

    // ---------- نوافذ عامة ----------
    @Published var settingsOpen = false
    @Published var toast: String? = nil
    /// زر في الرسالة المنبثقة (مثل «↶ تراجع» بعد نقل صفحة).
    @Published var toastAction: (String, () -> Void)? = nil
    /// نوع الرسالة الظاهرة (لأيقونتها)؛ nil = رسالة عامة.
    @Published var toastKind: MsgKind? = nil
    @Published var openDeck: String? = nil   // "*" = كل البطاقات
    @Published var statsOpen = false
    /// نافذة المراجعة (ملاحظة من الصور، أو عدة ملفات PDF). الطلب يبقى حتى يُستبدل كي لا تفرغ النافذة أثناء انكماشها.
    @Published var compose: ComposeRequest? = nil
    @Published var composeOpen = false

    func openCompose(_ r: ComposeRequest) {
        compose = r
        composeOpen = true
    }
    private var toastWork: DispatchWorkItem?

    // ---------- الحساب ----------
    @Published var accountEmail: String? = nil
    @Published var accountName: String? = nil
    @Published var loginSeen = true

    // ---------- الأدوات ----------
    @Published private(set) var tool: Tool = .fountain
    @Published private(set) var lastPen: Tool = .fountain
    @Published private(set) var lastWriting: Tool = .fountain
    @Published private var colorOf: [String: UInt32] = [:]
    @Published private var sizeOf: [String: Int] = [:]
    @Published var customColors: [UInt32] = []
    @Published var lassoActive = false
    @Published var shapeActive = false
    @Published var textActive = false
    // الرسائل المنبثقة حسب النوع
    @Published var tipsOn = true { didSet { prefs.set(tipsOn, forKey: "msg_tips") } }
    @Published var doneOn = true { didSet { prefs.set(doneOn, forKey: "msg_done") } }
    @Published var errorsOn = true { didSet { prefs.set(errorsOn, forKey: "msg_err") } }
    @Published var stickyActive = false
    /// أداة الشريط اللاصق (Tape.swift): سحب القلم يضع شريطًا يخفي ما تحته، والنقرة تكشفه أو تخفيه.
    @Published var tapeActive = false
    @Published var tapeStraight = true { didSet { prefs.set(tapeStraight, forKey: "tape_straight") } }
    @Published var tapeSize = 1 { didSet { prefs.set(tapeSize, forKey: "tape_size") } }
    @Published var tapeColor: UInt32 = 0xFFF2A65A { didSet { prefs.set(Int(tapeColor), forKey: "tape_color") } }
    /// نافذة إعدادات الشريط اللاصق مفتوحة.
    @Published var tapeMenuOpen = false
    @Published var tapeStyle = TapeStyle.washi { didSet { prefs.set(tapeStyle, forKey: "tape_style") } }
    /// يزيد كلما اختار المستخدم أداة من القسم الأيسر: يُطفئ أداة القسم الأوسط (الدرج، النص، الملاحظة)
    /// فلا يظهر زران مختاران معًا.
    @Published var leftToolPick = 0
    @Published var shapeKind: ShapeKind = .line
    @Published var stickyColor: UInt32 = 0xFFFFF59D
    /// نمط الملاحظة: 0 سادة، 1 شريط، 2 أسطر، 3 مربعات.
    @Published var stickyStyle = 0 { didSet { prefs.set(stickyStyle, forKey: "sticky_style") } }
    /// الاسم على الملاحظات (اختياري).
    @Published var noteAuthor = "" { didSet { prefs.set(noteAuthor, forKey: "note_author") } }
    /// ملاحظة منسوخة أو مقصوصة تنتظر اللصق.
    @Published var noteClipboard: StickyNote? = nil
    @Published var penBarOpen = false
    /// كُتب بقلم Apple مرة على هذا الجهاز: زر «الإصبع يكتب» يختفي من شريط الأدوات (يبقى في الإعدادات).
    @Published var pencilSeen = false { didSet { prefs.set(pencilSeen, forKey: "pencil_seen") } }
    @Published var fingerWrites = false { didSet { prefs.set(fingerWrites, forKey: "finger_writes") } }
    @Published var toolbarStyle: ToolbarStyle = .penBar { didSet { prefs.set(toolbarStyle.rawValue, forKey: "toolbar_style") } }
    @Published var hiddenTools: [String] = [] { didSet { prefs.set(hiddenTools, forKey: "hidden_tools") } }
    @Published var laserMode: LaserMode = .dot { didSet { prefs.set(laserMode.rawValue, forKey: "laser_mode") } }
    @Published var eraserMode: EraserMode = .stroke { didSet { prefs.set(eraserMode.rawValue, forKey: "eraser_mode") } }
    /// شريط الأقلام المفضلة مفتوح تحت شريط القلم (تفتحه النجمة).
    @Published var favPensOpen = false
    @Published var presets: [PenPreset] = [] { didSet { saveCodable(presets, "pen_presets") } }
    // الأشكال: النمط والسماكة واللون والزوايا ورؤوس الأسهم، و«ارسم وأبقِ»
    @Published var shapeStyle: LineStyle = .solid { didSet { prefs.set(shapeStyle.rawValue, forKey: "shape_style") } }
    @Published var shapeSize = 2 { didSet { prefs.set(shapeSize, forKey: "shape_size") } }
    @Published var shapeRounded = true { didSet { prefs.set(shapeRounded, forKey: "shape_round") } }
    /// زوايا الأشكال والخطوط المتصلة ظاهرة ما دام شريط الأشكال مفتوحًا، لا أثناء الرسم فقط.
    @Published var shapeAngles = false { didSet { prefs.set(shapeAngles, forKey: "shape_angles") } }
    /// طرف السهم ينحني نحو الشكل القريب.
    @Published var arrowTrack = true { didSet { prefs.set(arrowTrack, forKey: "arrow_track") } }
    /// ملء الأشكال المغلقة بلونها، وشفافية الملء.
    @Published var shapeFill = false { didSet { prefs.set(shapeFill, forKey: "shape_fill") } }
    @Published var shapeFillAlpha: Double = 0.2 { didSet { prefs.set(shapeFillAlpha, forKey: "shape_fill_a") } }
    @Published var arrowStart: ArrowHead = .none { didSet { prefs.set(arrowStart.rawValue, forKey: "arrow_s") } }
    @Published var arrowEnd: ArrowHead = .open { didSet { prefs.set(arrowEnd.rawValue, forKey: "arrow_end") } }
    /// السهم المستقيم يبدأ برأس مفتوح كأيقونته. «بدون» القديمة (arrow_e) كانت البداية لا اختيارًا؛ والمختارة بعدها تبقى.
    static func arrowEnd(saved: String?, old: String?) -> ArrowHead {
        if let h = saved.flatMap(ArrowHead.init(rawValue:)) { return h }
        let h = old.flatMap(ArrowHead.init(rawValue:)) ?? .open
        return h == .none ? .open : h
    }
    @Published var shapeColor: UInt32 = 0xFF000000 { didSet { prefs.set(Int(shapeColor), forKey: "shape_color") } }
    @Published var drawAndHold = true { didSet { prefs.set(drawAndHold, forKey: "draw_hold") } }
    /// فرك القلم ذهابًا وإيابًا فوق الكتابة يمسحها.
    @Published var rubErase = true { didSet { prefs.set(rubErase, forKey: "rub_erase") } }
    /// نمط خط الأقلام (متصل، متقطع، منقّط).
    @Published var penStyle: LineStyle = .solid { didSet { prefs.set(penStyle.rawValue, forKey: "pen_style") } }
    // إعدادات القلم المتقدمة (كما في أندرويد): حدة الطرف، حساسية الضغط، تثبيت الخط
    @Published var penSharpness: Double = 0.25 { didSet { prefs.set(penSharpness, forKey: "pen_sharp") } }
    @Published var penPressure: Double = 0.5 { didSet { prefs.set(penPressure, forKey: "pen_pressure") } }
    @Published var penStabilize: Double = 0 { didSet { prefs.set(penStabilize, forKey: "pen_stab") } }
    // الهايلايتر: تثبيت الخط والرسم بخط مستقيم
    @Published var hlStabilize: Double = 0.3 { didSet { prefs.set(hlStabilize, forKey: "hl_stab") } }
    @Published var hlStraight = true { didSet { prefs.set(hlStraight, forKey: "hl_straight") } }
    // فلتر الممحاة: ما تمسحه الممحاة، والرجوع إلى القلم بعد المسح
    @Published var erasePen = true { didSet { prefs.set(erasePen, forKey: "er_pen") } }
    @Published var erasePencil = true { didSet { prefs.set(erasePencil, forKey: "er_pencil") } }
    @Published var eraseHighlighter = true { didSet { prefs.set(eraseHighlighter, forKey: "er_hl") } }
    @Published var eraseShapes = true { didSet { prefs.set(eraseShapes, forKey: "er_shapes") } }
    @Published var autoDeselect = false { didSet { prefs.set(autoDeselect, forKey: "er_auto") } }
    /// لغة قراءة خط اليد: 0 عربي، 1 إنجليزي، 2 كلاهما.
    @Published var hwLang = 2 { didSet { prefs.set(hwLang, forKey: "hw_lang"); if started { InkReader.prefetch(hwLang) } } }
    /// انتهى تحميل الإعدادات (لا تنزيل لحزم خط اليد أثناء التحميل).
    private var started = false
    // التحديد الحر: نوعه (حر/مستطيل) وما يدخل فيه
    @Published var lassoRect = false { didSet { prefs.set(lassoRect, forKey: "lasso_rect") } }
    @Published var lassoInk = true { didSet { prefs.set(lassoInk, forKey: "lasso_ink") } }
    @Published var lassoHighlight = true { didSet { prefs.set(lassoHighlight, forKey: "lasso_hl") } }
    @Published var lassoShapes = true { didSet { prefs.set(lassoShapes, forKey: "lasso_shapes") } }
    @Published var lassoImages = true { didSet { prefs.set(lassoImages, forKey: "lasso_images") } }
    @Published var lassoTexts = true { didSet { prefs.set(lassoTexts, forKey: "lasso_texts") } }
    @Published var lassoStickies = true { didSet { prefs.set(lassoStickies, forKey: "lasso_stickies") } }

    let penPalette: [UInt32] = [0xFF000000, 0xFF455A64, 0xFF1565C0, 0xFFC62828, 0xFF2E7D32, 0xFFEF6C00, 0xFF6A1B9A, 0xFF795548]
    let highlightPalette: [UInt32] = [0xFFFFEB3B, 0xFF69F0AE, 0xFFFF80AB, 0xFF40C4FF, 0xFFFFAB40]
    let stickyPalette: [UInt32] = [0xFFFFF59D, 0xFFFFCC80, 0xFFF8BBD0, 0xFFB3E5FC, 0xFFC8E6C9, 0xFFE1BEE7]

    // ---------- الهايلايتر والملخصات ----------
    @Published var highlightToSummary = true {
        didSet {
            prefs.set(highlightToSummary, forKey: "hl_summary")
            if started, oldValue != highlightToSummary {
                say(.tip, highlightToSummary ? L("التمييز الجديد يُضاف إلى الملخصات", "New highlights are added to summaries")
                                             : L("التمييز الجديد يبقى على الصفحة فقط ولا يُضاف إلى الملخصات", "New highlights stay on the page only and are not added to summaries"))
            }
        }
    }
    @Published var highlightSnap = false {
        didSet {
            prefs.set(highlightSnap, forKey: "hl_snap")
            if started, oldValue != highlightSnap {
                say(.tip, highlightSnap ? L("التقاط النص مفعّل: مرّر الهايلايتر على السطر ليُظلَّل ويُضاف إلى الملخصات", "Text snap on: run the highlighter over a line to mark it and add it to summaries")
                                        : L("التقاط النص متوقف: الهايلايتر يرسم بحرية", "Text snap off: the highlighter draws freely"))
            }
        }
    }
    @Published var summaryTidy = true { didSet { prefs.set(summaryTidy, forKey: "sum_tidy") } }
    @Published var summariesOn = true { didSet { prefs.set(summariesOn, forKey: "summaries_on") } }
    @Published var summaryByColor = false { didSet { prefs.set(summaryByColor, forKey: "sum_by_color") } }
    @Published var colorLabels: [String: String] = [:] { didSet { prefs.set(colorLabels, forKey: "color_labels") } }

    // ---------- المظهر واللغة ----------
    @Published var theme: AppTheme = .navy
    @Published private(set) var lang: AppLang = .ar
    /// لغة الترجمة (الافتراضية لغة الواجهة).
    /// لغة الترجمة التي اختارها المستخدم، أو nil: تتبع لغة التطبيق.
    @Published private var translatePick: String? { didSet { prefs.set(translatePick, forKey: "translate_to") } }
    var translateTo: String {
        get { translatePick ?? TranslateLang.standard(lang.code2) }
        set { translatePick = newValue }
    }
    /// واجهة من اليسار إلى اليمين (كل اللغات غير العربية).
    var english: Bool { lang != .ar }
    @Published var toolbarScale: CGFloat = 1 { didSet { prefs.set(Double(toolbarScale), forKey: "toolbar_scale") } }
    /// حجم أيقونات الأدوات داخل الأشرطة (لا يغيّر ارتفاعها).
    @Published var iconScale: CGFloat = 1 { didSet { prefs.set(Double(iconScale), forKey: "tool_icon_scale") } }
    /// حجم المجلدات والأغلفة في المكتبة.
    @Published var coverScale: CGFloat = 1 { didSet { prefs.set(Double(coverScale), forKey: "cover_scale") } }
    /// أصغر حجم وأكبره للثلاثة.
    static let sizeRange: ClosedRange<CGFloat> = 0.8...1.3
    /// القائمة اليسرى مغلقة: المكتبة بعرض الشاشة.
    @Published var sidebarHidden = false { didSet { prefs.set(sidebarHidden, forKey: "sidebar_hidden") } }
    @Published var textScale: CGFloat = 1 { didSet { prefs.set(Double(textScale), forKey: "text_scale"); Fonts.scale = textScale } }
    @Published var nightPages = false { didSet { prefs.set(nightPages, forKey: "night_pages") } }

    // ---------- المستندات ----------
    @Published var resumeLast = true { didSet { prefs.set(resumeLast, forKey: "resume_last") } }
    @Published var openAsTabs = true {
        didSet {
            prefs.set(openAsTabs, forKey: "open_as_tabs")
            // بلا تبويبات: يبقى آخر مستند استُخدم، وتُغلق البقية بعد حفظها
            if oldValue && !openAsTabs {
                keepOnly(activeId ?? tabs.max { (entry($0.id)?.lastOpened ?? 0) < (entry($1.id)?.lastOpened ?? 0) }?.id)
            }
        }
    }
    /// شريط التبويبات ظاهر فوق الشاشات، ولو بلا مستندات مفتوحة كي لا يتحرك ما تحته (يختفي حين يوقف المستخدم «فتح المستندات في تبويبات»).
    var tabBarShown: Bool { openAsTabs }
    /// تصدير مستندات بالاسم نفسه: 0 اسأل كل مرة، 1 أبقِ الجميع بترقيم الاسم، 2 صدّر الأول فقط.
    @Published var exportSameName = 0 { didSet { prefs.set(exportSameName, forKey: "export_same_name") } }
    @Published var penDoubleTapEnabled = true { didSet { prefs.set(penDoubleTapEnabled, forKey: "pen_dbl") } }
    /// انتشار الحبر أثناء الكتابة (InkSpread).
    @Published var inkSpread = true { didSet { prefs.set(inkSpread, forKey: "ink_spread") } }
    @Published var fingerUndo = true { didSet { prefs.set(fingerUndo, forKey: "finger_undo") } }
    /// نقرة على كلمة محوّلة تعرض قراءات أخرى لتصحيحها.
    @Published var wordAlts = true { didSet { prefs.set(wordAlts, forKey: "word_alts") } }

    var exportSameNameLabel: String {
        switch exportSameName {
        case 1: return L("ترقيم الأسماء", "Number the names")
        case 2: return L("الأول فقط", "First only")
        default: return L("اسأل كل مرة", "Ask every time")
        }
    }

    // ---------- المذاكرة ----------
    @Published var stats: [String: Int64] = [:]
    @Published var goalMinutes = 60 { didSet { prefs.set(goalMinutes, forKey: "goal_min") } }
    @Published var examDates: [String: Int] = [:] { didSet { prefs.set(examDates, forKey: "exam_dates") } }
    /// ساعة الامتحان (دقائق من بداية اليوم) لمن حدّدها.
    @Published var examTimes: [String: Int] = [:] { didSet { prefs.set(examTimes, forKey: "exam_times") } }
    /// زر الامتحان داخل الموضوع يعرض تاريخه بدل ما بقي عليه (لكل المواضيع).
    @Published var examShowDate = false { didSet { prefs.set(examShowDate, forKey: "exam_show_date") } }
    @Published var reminderOn = false
    @Published var reminderMinute = 20 * 60
    /// ما كُتب للنظام آخر مرة.
    private var reminderPlanned: [String]?
    /// 0 متوقف، 1 دراسة، 2 راحة.
    @Published private(set) var pomoPhase = 0
    @Published private(set) var pomoLeftMs: Int64 = 0
    @Published private(set) var pomoPaused = false
    @Published private(set) var studyMin = 25
    @Published private(set) var breakMin = 5
    /// رقم جلسة الدراسة الحالية (يبدأ من 1 مع كل تشغيل للمؤقت).
    @Published private(set) var pomoSession = 0
    /// نافذة المؤقت العائمة مطويّة إلى شريحة صغيرة فيها الوقت فقط.
    @Published var pomoCollapsed = false
    /// مكان نافذة المؤقت العائمة (من أعلى يسار مساحة الصفحة)؛ nil = مكانها الافتراضي أعلى اليمين.
    @Published var pomoWindowPos: CGPoint? = nil
    /// مكان كبسولة رقم الصفحة كنسبة من مساحة الصفحة (0…1)؛ nil = أسفل الوسط. يُحفظ بين الجلسات.
    @Published var pagePillFrac: CGPoint? = nil {
        didSet {
            if let f = pagePillFrac { prefs.set([Double(f.x), Double(f.y)], forKey: "page_pill") } else { prefs.removeObject(forKey: "page_pill") }
        }
    }
    private var pomoEndsAt: Int64 = 0
    private var pomoTimer: Timer?
    /// وقت انتهاء المرحلة الحالية (مللي ثانية)، للنشاط المباشر.
    var pomoEndsAtMs: Int64 { pomoEndsAt }

    // ---------- خيارات المؤقت (الإعدادات ← المذاكرة)، بنفس مفاتيح أندرويد ----------
    /// راحة طويلة (15 دقيقة) بعد كل 4 جلسات دراسة.
    @Published private(set) var pomoLongBreak = false
    /// تبدأ المرحلة التالية وحدها؛ إن أُطفئ ينتظر المؤقت «متابعة» بعد كل مرحلة.
    @Published private(set) var pomoAutoNext = true
    @Published private(set) var pomoSound = true
    @Published private(set) var pomoVibrate = true
    /// الضغط مرتين على شريحة المؤقت يوقفه مؤقتًا أو يستأنفه.
    @Published private(set) var pomoDoubleTap = true
    /// ثواني الطيّ التلقائي لنافذة المؤقت بلا لمس (0 = أبدًا).
    @Published private(set) var pomoFoldSec = 10
    /// آخر مدة مخصّصة حفظها المستخدم (دراسة، راحة)، تبقى في قائمة المدد.
    @Published private(set) var customPomo: PomoPreset? = nil
    /// مدة الراحة الحالية بالدقائق (قصيرة أو طويلة).
    @Published private(set) var pomoBreakNow = 5
    /// المادة التي يُسجَّل لها وقت التركيز ("" = بدون مادة).
    @Published private(set) var pomoSubject = ""
    /// فترات المؤقت (study_spans.json): منها تُعرض أوقاتها في صفحة الإحصاءات وتُعدَّل. المجاميع تبقى في stats.
    @Published private(set) var studyLog = StudyLog()
    private static let spansFile = "study_spans.json"
    /// وقت التركيز المتجمّع ولم يُسجَّل بعد (من، إلى)، ووقت آخر حساب له.
    private var focusPending: [(Int64, Int64)] = []
    private var focusTickAt: Int64 = 0
    private var focusTicks = 0

    // ---------- البطاقات ----------
    @Published var cards: [Card] = [] { didSet { repo.saveJSON("cards.json", cards) } }

    // ---------- القفل ----------
    @Published var unlocked: Set<String> = []
    @Published var unlockRequest: String? = nil
    @Published var setPinFor: String? = nil

    private var lastInteraction: Int64 = 0
    private var readTimer: Timer?
    private var visible = true

    private init() {}

    // ======================================================== البداية

    func initialize() {
        let p = prefs
        theme = AppTheme(rawValue: p.string(forKey: "theme") ?? "") ?? .navy
        ThemeState.theme = theme
        themeFollowsSystem = p.bool(forKey: "theme_system")
        AppTour.decide(p, hasLibrary: repo.hasLibrary)
        lang = AppController.firstLang(p, existing: repo.hasLibrary)
        I18n.lang = lang
        p.set(lang.rawValue, forKey: "app_lang")
        translatePick = p.string(forKey: "translate_to")
        func size(_ key: String) -> CGFloat {
            min(Self.sizeRange.upperBound, max(Self.sizeRange.lowerBound, CGFloat(p.object(forKey: key) as? Double ?? 1)))
        }
        toolbarScale = size("toolbar_scale")
        iconScale = size("tool_icon_scale")
        coverScale = size("cover_scale")
        sidebarHidden = p.bool(forKey: "sidebar_hidden")
        textScale = CGFloat(p.object(forKey: "text_scale") as? Double ?? 1)
        Fonts.scale = textScale
        summariesOn = p.object(forKey: "summaries_on") as? Bool ?? true
        highlightToSummary = p.object(forKey: "hl_summary") as? Bool ?? true
        highlightSnap = p.bool(forKey: "hl_snap")
        lassoRect = p.bool(forKey: "lasso_rect")
        shapeStyle = LineStyle(rawValue: p.integer(forKey: "shape_style")) ?? .solid
        shapeSize = p.object(forKey: "shape_size") as? Int ?? 2
        shapeRounded = p.object(forKey: "shape_round") as? Bool ?? true
        shapeAngles = p.bool(forKey: "shape_angles")
        arrowTrack = p.object(forKey: "arrow_track") as? Bool ?? true
        shapeFill = p.bool(forKey: "shape_fill")
        shapeFillAlpha = min(1, max(0.1, p.object(forKey: "shape_fill_a") as? Double ?? 0.2))
        arrowStart = ArrowHead(rawValue: p.string(forKey: "arrow_s") ?? "") ?? .none
        arrowEnd = AppController.arrowEnd(saved: p.string(forKey: "arrow_end"), old: p.string(forKey: "arrow_e"))
        shapeColor = UInt32(truncatingIfNeeded: p.object(forKey: "shape_color") as? Int ?? 0xFF000000)
        drawAndHold = p.object(forKey: "draw_hold") as? Bool ?? true
        rubErase = p.object(forKey: "rub_erase") as? Bool ?? true
        stickyStyle = p.integer(forKey: "sticky_style")
        tapeStraight = p.object(forKey: "tape_straight") as? Bool ?? true
        tapeSize = min(2, max(0, p.object(forKey: "tape_size") as? Int ?? 1))
        tapeColor = UInt32(truncatingIfNeeded: p.object(forKey: "tape_color") as? Int ?? 0xFFF2A65A)
        tapeStyle = min(3, max(0, p.object(forKey: "tape_style") as? Int ?? TapeStyle.washi))
        noteAuthor = p.string(forKey: "note_author") ?? ""
        tipsOn = p.object(forKey: "msg_tips") as? Bool ?? true
        doneOn = p.object(forKey: "msg_done") as? Bool ?? true
        errorsOn = p.object(forKey: "msg_err") as? Bool ?? true
        penStyle = LineStyle(rawValue: p.integer(forKey: "pen_style")) ?? .solid
        hwLang = p.object(forKey: "hw_lang") as? Int ?? 2
        penSharpness = p.object(forKey: "pen_sharp") as? Double ?? 0.25
        penPressure = p.object(forKey: "pen_pressure") as? Double ?? 0.5
        penStabilize = p.object(forKey: "pen_stab") as? Double ?? 0
        hlStabilize = p.object(forKey: "hl_stab") as? Double ?? 0.3
        hlStraight = p.object(forKey: "hl_straight") as? Bool ?? true
        erasePen = p.object(forKey: "er_pen") as? Bool ?? true
        erasePencil = p.object(forKey: "er_pencil") as? Bool ?? true
        eraseHighlighter = p.object(forKey: "er_hl") as? Bool ?? true
        eraseShapes = p.object(forKey: "er_shapes") as? Bool ?? true
        autoDeselect = p.object(forKey: "er_auto") as? Bool ?? false
        defer { started = true }
        lassoInk = p.object(forKey: "lasso_ink") as? Bool ?? true
        lassoHighlight = p.object(forKey: "lasso_hl") as? Bool ?? true
        lassoShapes = p.object(forKey: "lasso_shapes") as? Bool ?? true
        lassoImages = p.object(forKey: "lasso_images") as? Bool ?? true
        lassoTexts = p.object(forKey: "lasso_texts") as? Bool ?? true
        lassoStickies = p.object(forKey: "lasso_stickies") as? Bool ?? true
        summaryTidy = p.object(forKey: "sum_tidy") as? Bool ?? true
        summaryByColor = p.bool(forKey: "sum_by_color")
        colorLabels = p.dictionary(forKey: "color_labels") as? [String: String] ?? [:]
        resumeLast = p.object(forKey: "resume_last") as? Bool ?? true
        openAsTabs = p.object(forKey: "open_as_tabs") == nil || p.bool(forKey: "open_as_tabs")
        exportSameName = min(2, max(0, p.integer(forKey: "export_same_name")))
        penDoubleTapEnabled = p.object(forKey: "pen_dbl") as? Bool ?? true
        inkSpread = p.object(forKey: "ink_spread") as? Bool ?? true
        fingerUndo = p.object(forKey: "finger_undo") as? Bool ?? true
        wordAlts = p.object(forKey: "word_alts") as? Bool ?? true
        fingerWrites = p.bool(forKey: "finger_writes")
        pencilSeen = p.bool(forKey: "pencil_seen")
        if let a = p.array(forKey: "page_pill") as? [Double], a.count == 2 { pagePillFrac = CGPoint(x: a[0], y: a[1]) }
        nightPages = p.bool(forKey: "night_pages")
        toolbarStyle = ToolbarStyle(rawValue: p.string(forKey: "toolbar_style") ?? "") ?? .penBar
        hiddenTools = p.stringArray(forKey: "hidden_tools") ?? Self.defaultHiddenTools
        if p.integer(forKey: "toolbar_v") < 3 {
            hiddenTools.removeAll { Self.edgeTools.contains($0) }
            p.set(3, forKey: "toolbar_v")
        }
        laserMode = LaserMode(rawValue: p.string(forKey: "laser_mode") ?? "") ?? .dot
        eraserMode = EraserMode(rawValue: p.string(forKey: "eraser_mode") ?? "") ?? .stroke
        librarySort = SortMode(rawValue: p.string(forKey: "lib_sort") ?? "") ?? .lastOpened
        folders = p.stringArray(forKey: "folders") ?? []
        sections = p.stringArray(forKey: "sections") ?? []
        pageOrder = p.stringArray(forKey: "page_order") ?? []
        expandedSubjects = p.stringArray(forKey: "expanded_subjects") ?? []
        examDates = p.dictionary(forKey: "exam_dates") as? [String: Int] ?? [:]
        examTimes = p.dictionary(forKey: "exam_times") as? [String: Int] ?? [:]
        examShowDate = p.bool(forKey: "exam_show_date")
        folderColors = (p.dictionary(forKey: "folder_colors") as? [String: String] ?? [:]).compactMapValues { FolderColor(rawValue: $0) }
        goalMinutes = p.object(forKey: "goal_min") as? Int ?? 60
        studyMin = p.object(forKey: "pomo_study") as? Int ?? 25
        breakMin = p.object(forKey: "pomo_break") as? Int ?? 5
        pomoLongBreak = p.bool(forKey: "pomo_long")
        pomoAutoNext = p.object(forKey: "pomo_auto") as? Bool ?? true
        pomoSound = p.object(forKey: "pomo_sound") as? Bool ?? true
        pomoVibrate = p.object(forKey: "pomo_vib") as? Bool ?? true
        pomoDoubleTap = p.object(forKey: "pomo_dbl") as? Bool ?? true
        pomoFoldSec = p.object(forKey: "pomo_fold") as? Int ?? 10
        if let st = p.object(forKey: "pomo_custom_study") as? Int { customPomo = PomoPreset(study: st, rest: p.object(forKey: "pomo_custom_break") as? Int ?? 5) }
        pomoBreakNow = breakMin
        reminderOn = p.bool(forKey: "reminder_on")
        reminderMinute = p.object(forKey: "reminder_min") as? Int ?? 20 * 60
        colorOf = p.dictionary(forKey: "tool_colors") as? [String: UInt32] ?? [:]
        sizeOf = p.dictionary(forKey: "tool_sizes") as? [String: Int] ?? [:]
        customColors = (p.array(forKey: "custom_colors") as? [UInt32]) ?? []
        if let t = Tool(rawValue: p.string(forKey: "tool") ?? "") { tool = t.isWriting ? t : .fountain }
        if let t = Tool(rawValue: p.string(forKey: "last_pen") ?? ""), t.isPen { lastPen = t }
        lastWriting = tool.isWriting ? tool : lastPen
        presets = loadCodable("pen_presets") ?? []
        accountEmail = p.string(forKey: "account_email")
        accountName = p.string(forKey: "account_name")
        loginSeen = p.bool(forKey: "login_seen")
        stats = (p.dictionary(forKey: "stats") as? [String: Int64]) ?? [:]
        cards = repo.loadList("cards.json", Card.self)
        studyLog = StudyLog(repo.loadList(Self.spansFile, StudySpan.self))
        pruneStats()

        library = repo.loadLibrary()
        purgeInterruptedDeletes()
        // مستندات في أقسام لم تُسجَّل هنا (مثلًا من نسخة احتياطية أو جهاز آخر): تظهر أقسامها
        for f in Set(library.map { $0.folder }) where f.contains("/") && !sections.contains(f) { ensurePath(f) }
        libraryLoaded = true
        if repo.libraryRepaired {
            // الفهرس كان تالفًا أو ناقصًا وأُصلح: يُحفظ الآن كي لا يتكرر الإصلاح في كل تشغيل
            saveLibrary()
            DispatchQueue.main.async {
                self.say(.error, L("كان فهرس المكتبة تالفًا، فاستُعيدت مستنداتك من الجهاز", "The library index was damaged, so your documents were recovered from the device"))
            }
        }
        // المستندات التي كانت مفتوحة
        if resumeLast, var open = p.stringArray(forKey: "open_tabs") {
            // بلا تبويبات: مستند واحد
            if !openAsTabs, let one = p.string(forKey: "active_tab") ?? open.last { open = [one] }
            let waiting = openAsTabs ? Set(p.stringArray(forKey: "waiting_tabs") ?? []) : []
            let last = p.string(forKey: "active_tab")
            open = open.filter { id in library.contains { $0.id == id && !$0.locked } }
            // كلها منتظرة أولًا، فيبقى ترتيبها وهي تُحمَّل
            waitingTabs = open
            tabOrder = open
            for id in open where !waiting.contains(id) { openDocument(id, activate: false) }
            if let a = last, tabs.contains(where: { $0.id == a }) { activeId = a }
            saveSession()
        }
        startReadTimer()
        restorePomoState()
        Repository.io.async { Repository.cleanTemp() }
    }

    private func saveCodable<T: Encodable>(_ v: T, _ key: String) {
        if let d = try? JSONEncoder().encode(v) { prefs.set(d, forKey: key) }
    }

    private func loadCodable<T: Decodable>(_ key: String) -> T? {
        guard let d = prefs.data(forKey: key) else { return nil }
        return try? JSONDecoder().decode(T.self, from: d)
    }

    /// رسالة منبثقة حسب نوعها (لكل نوع مفتاح في الإعدادات، كما في أندرويد 1.0.271).
    /// زر العين: وضع القراءة فقط يُفتح ويُغلق.
    func toggleReadOnly() {
        readOnly.toggle()
        if readOnly {
            for t in tabs { t.insertBarOpen = false }
            penBarOpen = false
            lassoActive = false
            shapeActive = false
            stickyActive = false
            tapeActive = false
            textActive = false
            for s in tabs {
                s.trayMode = nil
                s.pendingPlace = nil
            }
        }
        focusMode = readOnly
        say(.tip, readOnly
            ? L("وضع القراءة فقط: أُخفيت الأدوات والقلم لا يكتب. اضغط زر الخروج في الأعلى للعودة", "Read-only mode: tools are hidden and the pen won’t write. Tap the exit button at the top to return")
            : L("عادت الكتابة", "Writing is back on"))
    }

    /// أول لمسة بقلم Apple (مرة واحدة لكل جهاز).
    static func notePencil() {
        if !shared.pencilSeen { shared.pencilSeen = true }
    }

    /// الخروج من وضع التركيز، ومعه وضع القراءة فقط إن كان مفعّلًا.
    func exitFocus() {
        focusMode = false
        if readOnly {
            readOnly = false
            say(.tip, L("عادت الكتابة", "Writing is back on"))
        }
    }

    func say(_ kind: MsgKind, _ s: String) {
        switch kind {
        case .tip: if !tipsOn { return }
        case .done: if !doneOn { return }
        case .error: if !errorsOn { return }
        }
        message(s, kind: kind)
    }

    /// رسالة بزر (تبقى أطول قليلًا).
    func message(_ s: String, action: String, _ run: @escaping () -> Void) {
        message(s, kind: .done, duration: 5)
        toastAction = (action, run)
    }

    /// الرسالة الجديدة تحل محل القديمة.
    func message(_ s: String, kind: MsgKind? = nil, duration: Double = 3.2) {
        toastAction = nil
        toastKind = kind
        toastWork?.cancel()
        withAnimation(Motion.enter) { toast = s }
        let w = DispatchWorkItem { [weak self] in self?.dismissToast() }
        toastWork = w
        DispatchQueue.main.asyncAfter(deadline: .now() + duration, execute: w)
    }

    func dismissToast() {
        toastWork?.cancel()
        withAnimation(Motion.exit) { toast = nil; toastAction = nil }
    }

    // ======================================================== الحساب والمظهر

    func setAccount(email: String?, name: String?) {
        accountEmail = email
        accountName = name
        prefs.set(email, forKey: "account_email")
        prefs.set(name, forKey: "account_name")
        loginSeen = true
        prefs.set(true, forKey: "login_seen")
    }

    /// يربط الحساب بـ Supabase برمز هوية Apple أو Google (نفس حساب نسخة أندرويد)، ثم يحفظه محليًا.
    /// إن تعذّر الربط (لا إنترنت، أو مزوّد الدخول غير مُعدّ في Supabase) يبقى الحساب محليًا ويُبلَّغ المستخدم.
    @MainActor
    func signInCloud(provider: String, idToken: String, nonce: String?, email: String?, name: String?) async {
        if Cloud.configured {
            do {
                _ = try await Cloud.signIn(provider: provider, idToken: idToken, nonce: nonce)
            } catch {
                say(.error, L("دخلت على هذا الجهاز، لكن تعذّر ربط حسابك بالخادم الآن", "Signed in on this device, but linking your account to the server failed for now"))
            }
        }
        prefs.set(provider, forKey: "account_provider")
        setAccount(email: email ?? accountEmail ?? (provider == "apple" ? L("حساب Apple", "Apple account") : nil), name: name ?? accountName)
        Premium.shared.onAccountChanged()
    }

    func signOutAccount() {
        accountEmail = nil
        accountName = nil
        prefs.removeObject(forKey: "account_email")
        prefs.removeObject(forKey: "account_name")
        prefs.removeObject(forKey: "account_provider")
        Cloud.signOut()
        Premium.shared.onAccountChanged()
    }

    /// حذف الحساب: من الخادم أولًا (Supabase وRevenueCat)، ثم بيانات الحساب في هذا التطبيق (الملفات تبقى على الجهاز).
    /// false إن تعذّر الحذف من الخادم، فلا يُحذف شيء.
    @MainActor
    func deleteAccount() async -> Bool {
        if Cloud.userId != nil {
            do {
                _ = try await Cloud.function("delete-account", [:])
            } catch let e as Cloud.HTTPError where e.code == 401 {
                // الجلسة انتهت أو الحساب محذوف أصلًا: نكمل الحذف المحلي
            } catch {
                say(.error, L("تعذّر حذف الحساب الآن، تحقق من الاتصال وحاول مجددًا", "Couldn’t delete your account now, check your connection and try again"))
                return false
            }
        }
        signOutAccount()
        prefs.removeObject(forKey: "apple_user")
        prefs.removeObject(forKey: "account_apple_id")
        return true
    }

    func skipLogin() {
        loginSeen = true
        prefs.set(true, forKey: "login_seen")
    }

    /// المظهر يتبع مظهر الجهاز (داكن/فاتح) ويتغير وحده معه.
    @Published var themeFollowsSystem = false

    func setTheme(_ t: AppTheme) {
        ThemeState.theme = t
        themeFollowsSystem = false
        withAnimation(Motion.enter) { theme = t }
        prefs.set(t.rawValue, forKey: "theme")
        prefs.set(false, forKey: "theme_system")
    }

    /// يجعل المظهر يتبع الجهاز (يُطبَّق المظهر نفسه من RootView حين يتغير مظهر الجهاز).
    func setThemeSystem() {
        themeFollowsSystem = true
        prefs.set(true, forKey: "theme_system")
    }

    func applySystemTheme(dark: Bool) {
        let t: AppTheme = dark ? .navy : .light
        guard t != theme || ThemeState.theme != t else { return }
        ThemeState.theme = t
        withAnimation(Motion.enter) { theme = t }
    }

    func setLanguage(_ l: AppLang) {
        I18n.lang = l
        lang = l
        prefs.set(l.rawValue, forKey: "app_lang")
        WidgetBridge.update(force: true)
    }

    /// اللغة عند الفتح: المختارة، ثم اختيار النسخ السابقة، ثم العربية لمن يستعمل التطبيق من قبل
    /// (كانت لغته دون أن يختار)، ثم لغة الجهاز لأول تثبيت.
    static func firstLang(_ p: UserDefaults, existing: Bool, device: [String] = Locale.preferredLanguages) -> AppLang {
        if let l = p.string(forKey: "app_lang").flatMap(AppLang.init) { return l }
        if p.object(forKey: "english") != nil { return p.bool(forKey: "english") ? .en : .ar }
        return existing ? .ar : AppLang.device(device)
    }

    // ======================================================== المواد

    /// لون كل مجلد غيّر المستخدم لونه (الأزرق هو الأصل ولا يُحفظ). المفتاح مسار المجلد.
    func folderColor(_ path: String) -> FolderColor { folderColors[path] ?? .blue }

    func setFolderColor(_ path: String, _ c: FolderColor) {
        folderColors[path] = c == .blue ? nil : c
        saveFolders()
    }

    func saveFolders() {
        let known = Set(folders + sections)
        if folderColors.contains(where: { !known.contains($0.key) }) { folderColors = folderColors.filter { known.contains($0.key) } }
        prefs.set(folderColors.mapValues { $0.rawValue }, forKey: "folder_colors")
        prefs.set(folders, forKey: "folders")
        prefs.set(sections, forKey: "sections")
        prefs.set(pageOrder, forKey: "page_order")
        prefs.set(expandedSubjects, forKey: "expanded_subjects")
    }

    /// اسم مادة أو قسم: «/» تفصل المادة عن القسم فلا تكون جزءًا من الاسم.
    private static func cleanName(_ name: String) -> String {
        name.trimmingCharacters(in: .whitespaces).replacingOccurrences(of: "/", with: "-")
    }

    @discardableResult
    func addFolder(_ name: String, color: FolderColor = .blue) -> String? {
        let n = Self.cleanName(name)
        guard !n.isEmpty else { return nil }
        if !folders.contains(n) {
            folders.append(n)
            if color != .blue { folderColors[n] = color }
            saveFolders()
        }
        return n
    }

    /// يضمن وجود المسار وكل المجلدات فوقه (دون حفظ).
    func ensurePath(_ path: String) {
        guard !path.isEmpty else { return }
        let parts = path.split(separator: "/", omittingEmptySubsequences: false).map(String.init)
        if !folders.contains(parts[0]) { folders.append(parts[0]) }
        var p = parts[0]
        for part in parts.dropFirst() {
            p += "/" + part
            if !sections.contains(p) { sections.append(p) }
        }
    }

    /// يضيف مجلدًا داخل parent (مادة أو مجلد بأي عمق) ويعيد مساره.
    @discardableResult
    func addSection(_ parent: String, _ name: String) -> String? {
        let n = Self.cleanName(name)
        guard !n.isEmpty, !parent.isEmpty else { return nil }
        ensurePath(parent)
        let path = parent + "/" + n
        if !sections.contains(path) { sections.append(path) }
        if !expandedSubjects.contains(parent) { expandedSubjects.append(parent) }
        saveFolders()
        return path
    }

    /// مجلد وصل من استيراد أو نقل: يُسجَّل بكل ما فوقه إن لم يكن موجودًا.
    func registerFolder(_ folder: String) {
        guard !folder.isEmpty else { return }
        ensurePath(folder)
        saveFolders()
    }

    /// المجلدات المباشرة داخل parent.
    func childrenOf(_ parent: String) -> [String] { sections.filter { parentOf($0) == parent } }

    /// كل المجلدات داخل المادة بأي عمق (للتوافق مع الاستعمالات القديمة).
    func sectionsOf(_ subject: String) -> [String] { sections.filter { subjectOf($0) == subject } }

    /// كل المجلدات بترتيب الشجرة: كل مادة ثم ما بداخلها.
    func folderTree() -> [String] {
        let byParent = Dictionary(grouping: sections, by: { parentOf($0) })
        var out: [String] = []
        func walk(_ p: String) {
            out.append(p)
            byParent[p]?.forEach { walk($0) }
        }
        folders.forEach { walk($0) }
        return out
    }

    func toggleSubjectExpanded(_ subject: String) {
        if let i = expandedSubjects.firstIndex(of: subject) { expandedSubjects.remove(at: i) } else { expandedSubjects.append(subject) }
        saveFolders()
    }

    /// عدد مستندات المجلد مع كل ما تحته.
    func countIn(_ folder: String) -> Int { library.filter { inFolder($0.folder, folder) }.count }

    /// يغيّر بادئة المسار old إلى new في كل مكان: المجلدات الفرعية والمستندات والمفتوح والبطاقات.
    private func remapPrefix(_ old: String, _ new: String) {
        func m(_ p: String) -> String? {
            if p == old { return new }
            if p.hasPrefix(old + "/") { return new + p.dropFirst(old.count) }
            return nil
        }
        var ns: [String] = []
        for p in sections { let q = m(p) ?? p; if q.contains("/") && !ns.contains(q) { ns.append(q) } }
        sections = ns
        var ne: [String] = []
        for p in expandedSubjects { let q = m(p) ?? p; if !q.isEmpty && !ne.contains(q) { ne.append(q) } }
        expandedSubjects = ne
        // ما انتقل إلى مجلد آخر يصير في آخره
        var no: [String] = []
        for p in pageOrder {
            let q = m(p) ?? p
            let left = q != p && (p == old ? parentOf(p) != parentOf(q) : new == parentOf(old) && parentOf(p) == old)
            if !left && !q.isEmpty && !no.contains(q) { no.append(q) }
        }
        pageOrder = no
        if !folderColors.isEmpty {
            var nc = folderColors.filter { m($0.key) == nil }
            for (p, v) in folderColors { if let q = m(p), !q.isEmpty, nc[q] == nil { nc[q] = v } }
            folderColors = nc
        }
        var lib = library
        for k in lib.indices { if let q = m(lib[k].folder) { lib[k].folder = q } }
        library = lib
        if let lf = libraryFolder, let q = m(lf) { libraryFolder = q.isEmpty ? nil : q }
        if cards.contains(where: { m($0.folder) != nil }) {
            var cs = cards
            for k in cs.indices { if let q = m(cs[k].folder) { cs[k].folder = q } }
            cards = cs
        }
    }

    func renameFolder(_ old: String, _ new: String) {
        let n = Self.cleanName(new)
        guard !n.isEmpty, n != leafOf(old) else { return }
        let parent = parentOf(old)
        let path = parent.isEmpty ? n : parent + "/" + n
        if parent.isEmpty {
            guard let i = folders.firstIndex(of: old) else { return }
            // الاسم الجديد موجود: تُدمج المادتان في واحدة بدل ظهور مادتين بالاسم نفسه
            if folders.contains(n) { folders.remove(at: i); folderColors[old] = nil } else { folders[i] = n }
            let time = examTimes.removeValue(forKey: old)
            if let d = examDates.removeValue(forKey: old), examDates[n] == nil {
                examDates[n] = d
                examTimes[n] = time
            }
        } else if !sections.contains(old) { return }
        else if sections.contains(path) { folderColors[old] = nil }
        remapPrefix(old, path)
        // وقت المؤقت المسجّل لهذا الموضوع يتبع اسمه الجديد
        if parent.isEmpty {
            editStudy { $0.rename(old, n, &$1) }
            if pomoSubject == old { choosePomoSubject(n) }
        }
        saveFolders()
        saveLibrary()
    }

    /// عدد البطاقات المسجّلة على المادة نفسها (لا بطاقات مستنداتها).
    func folderCardCount(_ name: String) -> Int { cards.filter { $0.folder == name }.count }

    /// deleteCards: تُحذف بطاقات المادة معها؛ وإلا تبقى البطاقات بلا مادة.
    /// المجلد الداخلي: مستنداته ومجلداته الفرعية تصعد إلى المجلد الأب، ولا يُحذف شيء منها.
    func deleteFolder(_ name: String, deleteCards: Bool = false) {
        let parent = parentOf(name)
        if !parent.isEmpty {
            // لونه لا ينتقل إلى المجلد الأب
            folderColors[name] = nil
            remapPrefix(name, parent)
            saveFolders()
            saveLibrary()
            return
        }
        if cards.contains(where: { $0.folder == name }) {
            if deleteCards {
                cards.removeAll { $0.folder == name }
            } else {
                var list = cards
                for k in list.indices where list[k].folder == name { list[k].folder = "" }
                cards = list
            }
        }
        folders.removeAll { $0 == name }
        sections.removeAll { subjectOf($0) == name }
        pageOrder.removeAll { subjectOf($0) == name }
        expandedSubjects.removeAll { subjectOf($0) == name }
        saveFolders()
        for k in library.indices where inFolder(library[k].folder, name) { library[k].folder = "" }
        examDates.removeValue(forKey: name)
        examTimes.removeValue(forKey: name)
        if let lf = libraryFolder, inFolder(lf, name) { libraryFolder = nil }
        saveLibrary()
    }

    /// هل يمكن نقل المجلد path إلى داخل newParent ("" = مادة مستقلة)؟
    func canMoveFolder(_ path: String, _ newParent: String) -> Bool {
        newParent != path && !newParent.hasPrefix(path + "/") && parentOf(path) != newParent
    }

    /// ينقل المجلد بكل ما فيه إلى داخل newParent، أو يجعله مادة مستقلة إن كان newParent = "".
    func moveFolder(_ path: String, _ newParent: String, quiet: Bool = false) {
        guard canMoveFolder(path, newParent) else { return }
        let leaf = leafOf(path)
        let dest = newParent.isEmpty ? leaf : newParent + "/" + leaf
        if !path.contains("/") {
            folders.removeAll { $0 == path }
            examDates.removeValue(forKey: path)
            examTimes.removeValue(forKey: path)
        }
        // مجلد بالاسم نفسه هناك: يُدمجان ويبقى لونه
        if folders.contains(dest) || sections.contains(dest) { folderColors[path] = nil }
        if newParent.isEmpty { if !folders.contains(dest) { folders.append(dest) } } else { ensurePath(newParent) }
        if dest.contains("/") && !sections.contains(dest) { sections.append(dest) }
        remapPrefix(path, dest)
        if !newParent.isEmpty && !expandedSubjects.contains(newParent) { expandedSubjects.append(newParent) }
        saveFolders()
        saveLibrary()
        if quiet { return }
        say(.done, L("نُقل المجلد إلى «\(newParent.isEmpty ? "المواضيع" : folderLabel(newParent))»",
                     "Folder moved to “\(newParent.isEmpty ? "Topics" : folderLabel(newParent))”"))
    }

    /// ينقل مجلدات ومستندات محددة معًا إلى folder، برسالة واحدة وتراجع واحد.
    func moveSelection(_ paths: [String], _ ids: [String], _ folder: String) {
        let restore = folderSnapshot()
        for p in paths { moveFolder(p, folder, quiet: true) }
        let set = Set(ids)
        var lib = library
        for k in lib.indices where set.contains(lib[k].id) { lib[k].folder = folder }
        library = lib
        saveLibrary()
        guard doneOn else { return }
        message(L("نُقل المحدد إلى «\(folder.isEmpty ? "المواضيع" : folderLabel(folder))»",
                  "Selection moved to “\(folder.isEmpty ? "Topics" : folderLabel(folder))”"), action: L("تراجع", "Undo"), restore)
    }

    func moveToFolder(_ id: String, _ folder: String) { moveDocs([id], folder) }

    /// ينقل المستندات إلى folder ("" = بلا مادة) دفعة واحدة، ثم رسالة واحدة بعدد ما نُقل فعلًا
    /// (ما كان في المجلد من قبل لا يُحسب)، مع زر «تراجع».
    func moveDocs(_ ids: [String], _ folder: String) {
        if !folder.isEmpty { ensurePath(folder); saveFolders() }
        var prev: [(String, String)] = []
        var lib = library
        for id in ids {
            guard let i = lib.firstIndex(where: { $0.id == id }), lib[i].folder != folder else { continue }
            prev.append((id, lib[i].folder))
            lib[i].folder = folder
        }
        if !prev.isEmpty { library = lib; saveLibrary() }
        let text = Self.moveMessage(total: ids.count, moved: prev.count, folder: folder)
        guard !prev.isEmpty else { say(.done, text); return }
        guard doneOn else { return }
        message(text, action: L("تراجع", "Undo")) { [weak self] in
            guard let self = self else { return }
            var lib = self.library
            for (id, f) in prev {
                if !f.isEmpty { self.ensurePath(f) }
                if let i = lib.firstIndex(where: { $0.id == id }) { lib[i].folder = f }
            }
            self.library = lib
            self.saveFolders()
            self.saveLibrary()
        }
    }

    /// «مستند واحد / مستندان / 3 مستندات / 11 مستندًا».
    static func docsAr(_ n: Int) -> String {
        if n == 1 { return "مستند واحد" }
        if n == 2 { return "مستندان" }
        return (3...10).contains(n % 100) ? "\(n) مستندات" : "\(n) مستندًا"
    }

    /// نص رسالة النقل (منفصل كي يُختبر).
    static func moveMessage(total: Int, moved: Int, folder: String) -> String {
        let label = folderLabel(folder)
        let skipped = total - moved
        var text: String
        if moved == 0 && folder.isEmpty { text = L("المستندات بلا موضوع من قبل", "Already without a topic") }
        else if moved == 0 { text = L("المستندات في «\(label)» من قبل", "Already in “\(label)”") }
        else if total == 1 && folder.isEmpty { text = L("أُزيل المستند من الموضوع", "Document removed from the topic") }
        else if total == 1 { text = L("نُقل المستند إلى «\(label)»", "Document moved to “\(label)”") }
        else if folder.isEmpty { text = L("أُزيل \(docsAr(moved)) من الموضوع", "\(moved) {1|document|documents} removed from their topic") }
        else {
            let verb = moved == 1 ? "نُقل مستند واحد" : moved == 2 ? "نُقل مستندان" : "نُقل " + docsAr(moved)
            text = L("\(verb) إلى «\(label)»", "\(moved) {1|document|documents} moved to “\(label)”")
        }
        if moved > 0 && skipped > 0 {
            text += L(" · \(skipped) كانت فيه من قبل", skipped == 1 ? " · 1 was already there" : " · \(skipped) were already there")
        }
        return text
    }

    // ======================================================== المستندات

    func saveLibrary() { repo.saveLibrary(library) }

    func entry(_ id: String) -> DocEntry? { library.first { $0.id == id } }

    func update(_ id: String, _ f: (inout DocEntry) -> Void) {
        guard let i = library.firstIndex(where: { $0.id == id }) else { return }
        f(&library[i])
        saveLibrary()
    }

    func toggleFavorite(_ id: String) { update(id) { $0.favorite.toggle() } }

    func rename(_ id: String, _ name: String) {
        let n = name.trimmingCharacters(in: .whitespaces)
        guard !n.isEmpty else { return }
        update(id) { $0.name = n }
        tabs.first { $0.id == id }?.title = n
    }

    func setCover(_ id: String, color: UInt32, sticker: String) {
        update(id) { $0.coverColor = color; $0.sticker = sticker; $0.stickers = [] }
    }

    func setCover(_ id: String, _ spec: CoverSpec) {
        let prev = entry(id)
        update(id) { $0.apply(spec) }
        // صور الغلاف والملصق السابقة تُحذف إن لم تعد مستعملة
        if let p = prev {
            CoverFiles.dropIfUnused(p.coverImage)
            p.coverSpec.stickerFiles.forEach { CoverFiles.dropIfUnused($0) }
        }
    }

    /// قالب الصفحات الجديدة في المستند.
    func setPaper(_ id: String, _ choice: PaperChoice) {
        update(id) { $0.paper = Templates.encode(choice) }
    }

    func duplicate(_ e: DocEntry) {
        // المستند المقفل: نسخه يحتاج الرمز أو البصمة، والنسخة تبقى مقفلة
        if e.locked && !unlocked.contains(e.id) {
            authenticate(reason: L("إنشاء نسخة من المستند المقفل", "Duplicate the locked document"), docId: e.id) { ok in
                guard ok else { return }
                self.unlocked.insert(e.id)
                self.duplicate(e)
            }
            return
        }
        guard Premium.shared.canAdd() else { return }
        tabs.first { $0.id == e.id }?.flush()
        if let n = repo.duplicate(e, newName: e.name + L(" (نسخة)", " (copy)")) {
            library.append(n)
            saveLibrary()
            say(.done, L("تم تكرار المستند", "Document duplicated"))
        } else {
            say(.error, L("تعذر تكرار المستند", "Could not duplicate the document"))
        }
    }

    // ---------- الحذف مع التراجع ----------

    /// مستندات حُذفت من المكتبة وتنتظر انتهاء عدّاد التراجع؛ تبقى ملفاتها حتى ذلك الحين.
    private var pendingDocs: [DocEntry] = []

    private func savePendingIds() {
        prefs.set(pendingDocs.map { $0.id }.joined(separator: ","), forKey: "pending_delete")
    }

    /// عند التشغيل: مستندات حُذفت ثم أُغلق التطبيق قبل انتهاء العدّاد تُحذف نهائيًا.
    private func purgeInterruptedDeletes() {
        let ids = Set((prefs.string(forKey: "pending_delete") ?? "").split(separator: ",").map(String.init))
        prefs.removeObject(forKey: "pending_delete")
        guard !ids.isEmpty else { return }
        let gone = library.filter { ids.contains($0.id) }
        if !gone.isEmpty {
            library.removeAll { ids.contains($0.id) }
            saveLibrary()
        }
        for id in ids where Repository.safeName(id) { repo.delete(id) }
        cards.removeAll { $0.docId.map(ids.contains) ?? false }
    }

    static func docsWord(_ n: Int) -> String {
        switch n {
        case 1: return L("مستند واحد", "1 document")
        case 2: return L("مستندان", "2 documents")
        case 3...10: return L("\(n) مستندات", "\(n) documents")
        default: return L("\(n) مستندًا", "\(n) documents")
        }
    }

    /// يحذف المستندات بلا سؤال، مع لوحة «تراجع» لمدة 10 ثوانٍ قبل حذف ملفاتها نهائيًا.
    func deleteDocs(_ list: [DocEntry]) {
        let ids = Set(list.map { $0.id })
        let positions = library.enumerated().filter { ids.contains($0.element.id) }.map { ($0.offset, $0.element) }
        guard !positions.isEmpty else { return }
        let removed = positions.map { $0.1 }
        for e in removed {
            if AudioNotes.shared.recordingDoc == e.id { AudioNotes.shared.stop() }
            closeTab(e.id)
        }
        library.removeAll { ids.contains($0.id) }
        let removedCards = cards.filter { $0.docId.map(ids.contains) ?? false }
        if !removedCards.isEmpty { cards.removeAll { $0.docId.map(ids.contains) ?? false } }
        pendingDocs.append(contentsOf: removed)
        savePendingIds()
        saveLibrary()
        let n = removed.count
        UndoBar.shared.show(
            n == 1 ? L("حُذف «\(removed[0].name)»", "Deleted “\(removed[0].name)”") : L("حُذف \(Self.docsWord(n))", "Deleted \(Self.docsWord(n))"),
            L("يُحذف نهائيًا عند انتهاء العدّاد", "Removed for good when the timer ends"),
            onUndo: { [weak self] in
                guard let self else { return }
                self.pendingDocs.removeAll { ids.contains($0.id) }
                self.savePendingIds()
                // يرجع كل مستند إلى مكانه في المكتبة
                var lib = self.library
                for (i, e) in positions where !lib.contains(where: { $0.id == e.id }) { lib.insert(e, at: min(i, lib.count)) }
                self.library = lib
                self.cards.append(contentsOf: removedCards.filter { c in !self.cards.contains { $0.id == c.id } })
                self.saveLibrary()
            },
            onCommit: { [weak self] in
                guard let self else { return }
                self.pendingDocs.removeAll { ids.contains($0.id) }
                self.savePendingIds()
                removed.forEach { self.purge($0) }
            })
    }

    /// يحفظ حالة المجلدات وأماكن المستندات والبطاقات، ويعيد دالة ترجعها كما كانت (للتراجع عن حذف مادة أو مجلد).
    private func folderSnapshot() -> () -> Void {
        let snapFolders = folders, snapSections = sections, snapExpanded = expandedSubjects, snapOrder = pageOrder
        let snapDocs = Dictionary(library.map { ($0.id, $0.folder) }, uniquingKeysWith: { a, _ in a })
        let snapExam = examDates, snapTimes = examTimes, snapColors = folderColors
        let snapLib = libraryFolder
        let snapCards = cards
        return { [weak self] in
            guard let self else { return }
            self.folders = snapFolders
            self.sections = snapSections
            self.expandedSubjects = snapExpanded
            self.pageOrder = snapOrder
            var lib = self.library
            for k in lib.indices { if let f = snapDocs[lib[k].id], lib[k].folder != f { lib[k].folder = f } }
            self.library = lib
            self.examDates = snapExam
            self.examTimes = snapTimes
            self.folderColors = snapColors
            self.libraryFolder = snapLib
            // البطاقات كما كانت (المحذوفة منها ترجع، وما أُضيف بعد الحذف يبقى)
            let snapIds = Set(snapCards.map { $0.id })
            self.cards = snapCards + self.cards.filter { !snapIds.contains($0.id) }
            self.saveFolders()
            self.saveLibrary()
        }
    }

    /// حذف مادة أو مجلد مع لوحة «تراجع» تُرجع كل شيء كما كان.
    func deleteFolderWithUndo(_ name: String, deleteCards: Bool = false) {
        let restore = folderSnapshot()
        let sub = name.contains("/")
        deleteFolder(name, deleteCards: deleteCards)
        UndoBar.shared.show(
            sub ? L("حُذف المجلد «\(leafOf(name))»", "Deleted folder “\(leafOf(name))”") : L("حُذف الموضوع «\(name)»", "Deleted topic “\(name)”"),
            sub ? L("مستنداته رجعت إلى «\(folderLabel(parentOf(name)))»", "Its documents moved to “\(folderLabel(parentOf(name)))”")
                : L("مستنداتها باقية في «كل المستندات»", "Its documents stay in All documents"),
            onUndo: restore)
    }

    /// المادة التي تُسأل عن حذفها الآن (نافذة «حذف المادة»)، nil = لا شيء.
    @Published var deletingSubject: String? = nil

    /// يحذف المادة وكل ما بداخلها: المستندات والخرائط الذهنية (وبطاقاتها معها) والبطاقات بلا ملف.
    /// لا يُحذف شيء نهائيًا قبل انتهاء لوحة التراجع (10 ثوانٍ).
    func deleteSubjectEverything(_ name: String) { deleteSelection([name], [], everything: true) }

    /// يحذف مجلدات (وحدها أو بكل ما بداخلها) ومعها مستندات محددة، بتراجع واحد عن الكل.
    func deleteSelection(_ paths: [String], _ extra: [DocEntry], everything: Bool) {
        let restore = folderSnapshot()
        func inside(_ f: String) -> Bool { everything && paths.contains { inFolder(f, $0) } }
        let picked = Set(extra.map { $0.id })
        let positions = library.enumerated().filter { picked.contains($0.element.id) || inside($0.element.folder) }.map { ($0.offset, $0.element) }
        let docs = positions.map { $0.1 }
        let ids = Set(docs.map { $0.id })
        for e in docs {
            if AudioNotes.shared.recordingDoc == e.id { AudioNotes.shared.stop() }
            closeTab(e.id)
        }
        library.removeAll { ids.contains($0.id) }
        pendingDocs.append(contentsOf: docs)
        savePendingIds()
        let loose = cards.filter { $0.docId == nil && inside($0.folder) }.count
        cards.removeAll { ($0.docId.map(ids.contains) ?? false) || ($0.docId == nil && inside($0.folder)) }
        for p in paths {
            // حذف المجلد وحده يرفع ما بداخله إلى الأب؛ ومع كل شيء تُحذف مجلداته الداخلية أيضًا
            if everything && p.contains("/") {
                let under = p + "/"
                if let lf = libraryFolder, lf.hasPrefix(under) { libraryFolder = p }
                sections.removeAll { $0.hasPrefix(under) }
                expandedSubjects.removeAll { $0.hasPrefix(under) }
                pageOrder.removeAll { $0.hasPrefix(under) }
            }
            deleteFolder(p, deleteCards: everything)
        }
        saveLibrary()
        let n = docs.count
        let title: String
        if paths.count == 1 && extra.isEmpty {
            title = everything ? L("حُذف الموضوع «\(leafOf(paths[0]))» وكل ما بداخله", "Deleted “\(leafOf(paths[0]))” and everything in it")
                : L("حُذف المجلد «\(leafOf(paths[0]))»", "Deleted folder “\(leafOf(paths[0]))”")
        } else {
            title = L("حُذف \(paths.count + extra.count) عناصر", "Deleted \(paths.count + extra.count) items")
        }
        UndoBar.shared.show(
            title,
            everything ? L("\(Self.docsWord(n)) و\(loose) بطاقة بلا ملف", "\(Self.docsWord(n)), \(loose) cards without a file")
                : L("مستندات المجلدات باقية في مكتبتك", "The folders’ documents stay in your library"),
            onUndo: { [weak self] in
                guard let self else { return }
                self.pendingDocs.removeAll { ids.contains($0.id) }
                self.savePendingIds()
                var lib = self.library
                for (i, e) in positions where !lib.contains(where: { $0.id == e.id }) { lib.insert(e, at: min(i, lib.count)) }
                self.library = lib
                restore()
            },
            onCommit: { [weak self] in
                guard let self else { return }
                self.pendingDocs.removeAll { ids.contains($0.id) }
                self.savePendingIds()
                docs.forEach { self.purge($0) }
            })
    }

    /// يحذف بطاقات مع لوحة «تراجع».
    func deleteCardsWithUndo(_ list: [Card], title: String? = nil) {
        guard !list.isEmpty else { return }
        let ids = Set(list.map { $0.id })
        let positions = cards.enumerated().filter { ids.contains($0.element.id) }.map { ($0.offset, $0.element) }
        cards.removeAll { ids.contains($0.id) }
        let n = list.count
        UndoBar.shared.show(
            title ?? (n == 1 ? L("حُذفت البطاقة", "Card deleted") : L("حُذفت \(n) بطاقة", "Deleted \(n) cards")),
            L("يمكنك التراجع خلال 10 ثوانٍ", "You can undo it for 10 seconds"),
            onUndo: { [weak self] in
                guard let self else { return }
                var cs = self.cards
                for (i, c) in positions where !cs.contains(where: { $0.id == c.id }) { cs.insert(c, at: min(i, cs.count)) }
                self.cards = cs
            })
    }

    /// الحذف النهائي لملفات مستند خرج من المكتبة.
    private func purge(_ e: DocEntry) {
        pendingRead.removeValue(forKey: e.id)
        pendingStudy = pendingStudy.filter { !$0.key.hasSuffix("|" + e.id) }
        let suffix = "|" + e.id
        if stats.keys.contains(where: { $0.hasSuffix(suffix) }) {
            stats = stats.filter { !$0.key.hasSuffix(suffix) }
            prefs.set(stats, forKey: "stats")
        }
        repo.delete(e.id)
    }

    func delete(_ e: DocEntry) {
        if AudioNotes.shared.recordingDoc == e.id { AudioNotes.shared.stop() }
        pendingRead.removeValue(forKey: e.id)
        pendingStudy = pendingStudy.filter { !$0.key.hasSuffix("|" + e.id) }
        // تفاصيل وقت هذا المستند في الأيام (مجموع كل يوم يبقى)
        let suffix = "|" + e.id
        if stats.keys.contains(where: { $0.hasSuffix(suffix) }) {
            stats = stats.filter { !$0.key.hasSuffix(suffix) }
            prefs.set(stats, forKey: "stats")
        }
        closeTab(e.id)
        repo.delete(e.id)
        library.removeAll { $0.id == e.id }
        cards.removeAll { $0.docId == e.id }
        saveLibrary()
        say(.done, L("تم حذف المستند", "Document deleted"))
    }

    /// folder: مادة المستندات المستوردة (nil = المادة المفتوحة في المكتبة).
    func importDocuments(_ urls: [URL], folder: String? = nil) {
        // عروض الباوربوينت ومستندات Word وKeynote: تُحوَّل إلى PDF أولًا
        let office = urls.filter { OfficeConverter.handles($0) }
        if !office.isEmpty {
            let rest = urls.filter { !OfficeConverter.handles($0) }
            importing = true
            message(L("جارٍ تحويل الملف إلى PDF…", "Converting the file to PDF…"))
            var converted: [URL] = []
            var left = office.count
            for u in office {
                OfficeConverter.convert(u) { out in
                    if let o = out { converted.append(o) } else {
                        self.say(.error, L("تعذر تحويل «\(u.lastPathComponent)». صدّره إلى PDF ثم افتحه", "Couldn’t convert “\(u.lastPathComponent)”. Export it to PDF, then open it"))
                    }
                    left -= 1
                    if left == 0 {
                        self.importing = false
                        if !converted.isEmpty || !rest.isEmpty { self.importDocuments(rest + converted, folder: folder) }
                    }
                }
            }
            return
        }
        let pdfs = urls.filter { $0.pathExtension.lowercased() == "pdf" }
        guard !pdfs.isEmpty else {
            if !urls.isEmpty { message(L("هذا النوع من الملفات غير مدعوم بعد. افتح ملف PDF", "This file type isn’t supported yet. Open a PDF")) }
            return
        }
        guard Premium.shared.canAdd(pdfs.count) else { return }
        importing = true
        importCancel = false
        let folder = folder ?? libraryFolder ?? ""
        importProgress = ImportProgress(name: pdfs[0].deletingPathExtension().lastPathComponent, fraction: 0,
                                        phase: L("بدء الإضافة…", "Starting…"), index: 0, count: pdfs.count)
        DispatchQueue.global(qos: .userInitiated).async {
            var added: [DocEntry] = []
            for (i, u) in pdfs.enumerated() {
                if self.importCancel { break }
                let scoped = u.startAccessingSecurityScopedResource()
                defer { if scoped { u.stopAccessingSecurityScopedResource() } }
                let name = u.deletingPathExtension().lastPathComponent
                let e = self.repo.importPDF(from: u, folder: folder, progress: { f, ph in
                    DispatchQueue.main.async { self.importProgress = ImportProgress(name: name, fraction: f, phase: ph, index: i, count: pdfs.count) }
                }, cancelled: { self.importCancel })
                if let e { added.append(e) }
            }
            DispatchQueue.main.async {
                self.importing = false
                self.importProgress = nil
                if self.importCancel && added.isEmpty {
                    self.say(.tip, L("أُلغيت إضافة الملف", "Adding the file was cancelled"))
                    return
                }
                self.library.append(contentsOf: added)
                self.saveLibrary()
                let failed = pdfs.count - added.count
                let auto = Premium.shared.active
                if added.count == 1 && failed == 0 {
                    self.openDocument(added[0].id)
                    self.say(.done, auto ? L("تم استيراد المستند، ويُقرأ نصه تلقائيًا", "Document imported; its text is read automatically")
                                         : L("تم استيراد المستند", "Document imported"))
                } else if added.isEmpty {
                    self.say(.error, L("فشل الاستيراد. تأكد أن الملف PDF صالح.", "Import failed. Make sure the file is a valid PDF."))
                } else if failed > 0 {
                    self.say(.error, L("استُورد \(added.count)، وفشل استيراد \(failed)", "Imported \(added.count), failed to import \(failed)"))
                } else {
                    self.say(.done, auto ? L("تم استيراد \(added.count) مستندات، ويُقرأ نصها تلقائيًا", "Imported \(added.count) documents; their text is read automatically")
                                         : L("تم استيراد \(added.count) مستندات", "Imported \(added.count) documents"))
                }
            }
        }
    }

    /// يجمع عدة ملفات PDF في مستند واحد بالترتيب المعطى، ثم يفتحه (كما في أندرويد).
    func importMerged(_ urls: [URL], name: String, folder: String) {
        guard !urls.isEmpty, Premium.shared.canAdd() else { return }
        importing = true
        importCancel = false
        let names = urls.map { $0.deletingPathExtension().lastPathComponent }
        importProgress = ImportProgress(name: names[0], fraction: 0, phase: L("بدء الإضافة…", "Starting…"), index: 0, count: urls.count)
        DispatchQueue.global(qos: .userInitiated).async {
            let (e, failed) = self.repo.importMerged(urls, name: name, folder: folder, progress: { i, f, ph in
                DispatchQueue.main.async { self.importProgress = ImportProgress(name: names[min(i, names.count - 1)], fraction: f, phase: ph, index: i, count: urls.count) }
            }, cancelled: { self.importCancel })
            DispatchQueue.main.async {
                self.importing = false
                self.importProgress = nil
                guard let e else {
                    if self.importCancel { self.say(.tip, L("أُلغيت إضافة الملفات", "Adding the files was cancelled")) }
                    else { self.say(.error, L("تعذر الاستيراد. تأكد أن الملفات PDF سليمة.", "Import failed. Make sure the files are valid PDFs.")) }
                    return
                }
                self.registerFolder(folder)
                self.library.append(e)
                self.saveLibrary()
                self.openDocument(e.id)
                self.say(failed == 0 ? .done : .error, failed == 0
                    ? L("جُمعت الملفات في مستند واحد (\(e.pageCount) صفحة)", "Combined the files into one document (\(e.pageCount) pages)")
                    : L("جُمعت الملفات (\(e.pageCount) صفحة)، وتعذرت إضافة \(failed) من \(urls.count)", "Combined \(urls.count - failed) files (\(e.pageCount) pages); \(failed) could not be added"))
            }
        }
    }

    /// ملاحظة جديدة من صور: كل صورة صفحة بالترتيب المعطى، ثم تُفتح (كما في أندرويد).
    func createImageNote(_ images: [Data], name: String, folder: String) {
        guard !images.isEmpty, Premium.shared.canAdd() else { return }
        importing = true
        importCancel = false
        let title = L("جارٍ إنشاء الملاحظة…", "Creating the note…")
        func step(_ i: Int) -> ImportProgress {
            ImportProgress(name: name, fraction: Double(i) / Double(images.count),
                           phase: L("الصورة \(i + 1) من \(images.count)", "Photo \(i + 1) of \(images.count)"), index: 0, count: 1, title: title)
        }
        importProgress = step(0)
        DispatchQueue.global(qos: .userInitiated).async {
            let (e, failed) = self.repo.createNoteFromImages(images, name: name, folder: folder, progress: { i in
                DispatchQueue.main.async { self.importProgress = step(i) }
            }, cancelled: { self.importCancel })
            DispatchQueue.main.async {
                self.importing = false
                self.importProgress = nil
                guard let e else {
                    if self.importCancel { self.say(.tip, L("أُلغي إنشاء الملاحظة", "Creating the note was cancelled")) }
                    else { self.say(.error, L("تعذر إنشاء الملاحظة من الصور", "Could not create the note from the photos")) }
                    return
                }
                self.registerFolder(folder)
                self.library.append(e)
                self.saveLibrary()
                self.openDocument(e.id)
                self.say(failed == 0 ? .done : .error, failed == 0
                    ? L("أُنشئت الملاحظة من الصور (\(e.pageCount) صفحة)", "Created the note from your photos (\(e.pageCount) pages)")
                    : L("أُنشئت الملاحظة (\(e.pageCount) صفحة)، وتعذرت قراءة \(failed) من \(images.count)", "Created the note (\(e.pageCount) pages); \(failed) photos could not be read"))
            }
        }
    }

    func importScan(_ images: [UIImage]) {
        guard !images.isEmpty, Premium.shared.canAdd() else { return }
        let f = DateFormatter()
        f.dateFormat = "d MMM HH:mm"
        f.locale = I18n.locale
        if let e = repo.importImages(images, name: L("مسح ", "Scan ") + f.string(from: Date()), folder: libraryFolder ?? "") {
            library.append(e)
            saveLibrary()
            openDocument(e.id)
        } else {
            say(.error, L("تعذر حفظ المسح. تأكد من وجود مساحة كافية على الجهاز", "Couldn’t save the scan. Make sure the device has enough free space"))
        }
    }

    /// ملف فُتح من تطبيق آخر: يُضاف إلى المكتبة ويظهر مباشرة.
    func openExternal(_ url: URL) {
        if url.pathExtension.lowercased() == SubjectPackage.ext { SubjectPackage.open(url); return }
        importDocuments([url])
    }

    func createNote(_ name: String, _ choice: PaperChoice, cover: CoverSpec? = nil) {
        guard Premium.shared.canAdd() else { return }
        let n = name.trimmingCharacters(in: .whitespaces).isEmpty ? L("ملاحظة جديدة", "New note") : name
        if var e = repo.createNote(name: n, choice: choice, folder: libraryFolder ?? "") {
            if let c = cover { e.apply(c) }
            e.paper = Templates.encode(choice)
            library.append(e)
            saveLibrary()
            openDocument(e.id)
        } else {
            say(.error, L("تعذر إنشاء الملاحظة", "Could not create the note"))
        }
    }

    func createMap(_ name: String, folder: String) {
        guard Premium.shared.canAdd() else { return }
        let e = repo.createMap(name: name, folder: folder)
        registerFolder(folder)
        library.append(e)
        saveLibrary()
        openDocument(e.id)
    }

    // ======================================================== التبويبات

    func openDocument(_ id: String, activate: Bool = true) {
        guard let e = entry(id) else { return }
        if e.locked && !unlocked.contains(id) {
            unlockRequest = id
            return
        }
        if tabs.first(where: { $0.id == id }) == nil {
            let s = DocSession(entry: e)
            // ملف تعذّر فتحه: رسالة بدل شاشة بيضاء
            if !e.isMap && s.pdf == nil {
                say(.error, L("تعذّر فتح «\(e.name)»", "Couldn’t open “\(e.name)”"))
                if waitingTabs.contains(id) { waitingTabs.removeAll { $0 == id }; saveSession() }
                return
            }
            // (لاحقًا: تُفتح المستندات السابقة أثناء إنشاء AppController نفسه)
            DispatchQueue.main.async { [weak s] in s?.warmText() }
            tabs.append(s)
            waitingTabs.removeAll { $0 == id }
        }
        update(id) { $0.lastOpened = nowMs() }
        if activate {
            self.activate(id)
            // بلا تبويبات: الجديد يحل محل المفتوح
            if !openAsTabs { keepOnly(id) }
        }
        saveSession()
    }

    /// يفتح مجموعة كل واحد في تبويب ويظهر الأول. الأول وحده يُحمَّل الآن، والمفتوح من قبل لا يتكرر.
    func openAll(_ ids: [String]) {
        let ids = ids.filter { id in entry(id).map { !$0.locked || unlocked.contains(id) } ?? false }
        guard let first = ids.first else { return }
        if ids.count > 1 && !openAsTabs { openAsTabs = true }
        for id in ids where !waitingTabs.contains(id) && !tabs.contains(where: { $0.id == id }) { waitingTabs.append(id) }
        tabOrder = strip.map(\.id)
        openDocument(first)
    }

    func openPage(_ id: String, _ page: Int) {
        openDocument(id)
        tabs.first { $0.id == id }?.goTo(page: page)
    }

    func openAt(_ id: String, _ page: Int, query: String) {
        openPage(id, page)
        if let s = tabs.first(where: { $0.id == id }) {
            s.openSearch()
            s.searchQuery = query
            s.searchPreferPage = page
            s.runSearch()
        }
    }

    func followLink(from s: DocSession, docId: String, page: Int, pageId: String? = nil) {
        guard entry(docId) != nil else {
            say(.error, L("المستند المرتبط لم يعد موجودًا", "The linked document no longer exists"))
            return
        }
        linkBack = (s.id, s.currentPage)
        openDocument(docId)
        guard let t = tabs.first(where: { $0.id == docId }) else { return }
        // الصفحة نفسها إن عُرفت (حتى لو تغيّر رقمها)، وإلا الرقم المحفوظ
        t.goTo(page: pageId.flatMap { t.index(of: $0) } ?? page)
    }

    /// معرّف صفحة في مستند (مفتوح أو لا) برقمها.
    func pageId(of docId: String, index: Int) -> String? {
        if let t = tabs.first(where: { $0.id == docId }) { return t.pageId(index) }
        let pages = repo.loadData(docId).pages
        return pages.indices.contains(index) ? pages[index].id : nil
    }

    func openLast() {
        if let e = library.filter({ $0.lastOpened > 0 }).max(by: { $0.lastOpened < $1.lastOpened }) { openDocument(e.id) }
    }

    func activate(_ id: String?) {
        // تبويب لم يُحمَّل بعد
        if let id, waitingTabs.contains(id) { return openDocument(id) }
        if id != activeId {
            for s in tabs where s.id == activeId || s.id == splitId { s.takePicture() }
        }
        if let cur = activeId { tabs.first { $0.id == cur }?.leave() }
        withAnimation(Motion.enter) { activeId = id }
        // الرجوع إلى المكتبة يُنهي وضع التركيز ووضع القراءة فقط
        if id == nil { focusMode = false; readOnly = false }
        prefs.set(id, forKey: "active_tab")
    }

    /// wait = false: من شريط التبويبات، فلا تتوقف الواجهة حتى يُكتب كل شيء (من يقرأ الملف بعدها ينتظره وحده).
    func closeTab(_ id: String, wait: Bool = true) {
        if waitingTabs.contains(id) {
            waitingTabs.removeAll { $0 == id }
            saveSession()
            return
        }
        guard let i = tabs.firstIndex(where: { $0.id == id }) else { return }
        let place = strip.firstIndex { $0.id == id } ?? 0
        tabs[i].finishInlineEdit()
        tabs[i].takePicture()
        tabs[i].flush(wait: wait)
        tabs[i].keepPicture()
        tabs[i].closed()
        tabs.remove(at: i)
        if splitId == id {
            if let a = activeId, a != id { focusSplit(a) }
            splitFocusId = nil
            splitId = nil
        }
        if activeId == id {
            let left = strip
            activate(left.isEmpty ? nil : left[max(0, place - 1)].id)
            // الجار لم يُفتح (ملف تالف)
            if activeId == id { activate(nil) }
        }
        saveSession()
    }

    func moveTab(from: Int, to: Int) {
        var ids = strip.map(\.id)
        guard ids.indices.contains(from), ids.indices.contains(to) else { return }
        ids.insert(ids.remove(at: from), at: to)
        tabOrder = ids
        tabs.sort { (ids.firstIndex(of: $0.id) ?? 0) < (ids.firstIndex(of: $1.id) ?? 0) }
        saveSession()
    }

    func openSplit(_ id: String) {
        openDocument(id, activate: false)
        // ملف لم يُفتح (مقفل أو تالف): لا شاشة مقسومة
        guard id != activeId, tabs.contains(where: { $0.id == id }) else { return }
        if let a = activeId { focusSplit(a) }
        splitFocusId = nil
        withAnimation(Motion.enter) { splitId = id }
        if !openAsTabs { keepOnly(activeId) }
    }

    func closeSplit() {
        if let a = activeId { focusSplit(a) }
        splitFocusId = nil
        withAnimation(Motion.enter) { splitId = nil }
        if !openAsTabs { keepOnly(activeId) }
    }

    /// يغلق كل المستندات المفتوحة إلا هذا وما يُعرض بجانبه.
    private func keepOnly(_ id: String?) {
        waitingTabs = []
        for t in tabs.map({ $0.id }) where t != id && t != splitId { closeTab(t, wait: false) }
    }

    private func saveSession() {
        let ids = strip.map(\.id)
        if tabOrder != ids { tabOrder = ids }
        prefs.set(ids, forKey: "open_tabs")
        prefs.set(waitingTabs, forKey: "waiting_tabs")
        prefs.set(activeId, forKey: "active_tab")
    }

    func flush() {
        commitReading()
        if focusRunning { tickFocus(nowMs()); flushFocus() }
        tabs.forEach { $0.flush() }
        saveLibrary()
        prefs.set(stats, forKey: "stats")
    }

    func onPagesChanged(_ id: String, count: Int) {
        update(id) { $0.pageCount = count; $0.sizeBytes = repo.fileSize(id) }
    }

    func setLastPage(_ id: String, _ page: Int) {
        guard let i = library.firstIndex(where: { $0.id == id }), library[i].lastPage != page else { return }
        library[i].lastPage = page
    }

    // ======================================================== الأدوات

    func selectTool(_ t: Tool) {
        tool = t
        if t.isPen { lastPen = t; prefs.set(t.rawValue, forKey: "last_pen") }
        if t.isWriting { lastWriting = t }
        if t == .eraser || t == .laser { shapeActive = false }
        lassoActive = false
        tapeActive = false
        prefs.set(t.rawValue, forKey: "tool")
    }

    /// اختيار أداة من القسم الأيسر بيد المستخدم: أداة القسم الأوسط تُطفأ (يبقى زر واحد مختارًا).
    func pickLeft() {
        textActive = false
        stickyActive = false
        leftToolPick &+= 1
    }

    /// استعادة إعدادات القلم الافتراضية.
    func resetPen() {
        penStyle = .solid
        penSharpness = 0.25
        penPressure = 0.5
        penStabilize = 0
        setSize(2)
    }

    /// هل تمسح الممحاة هذا الخط؟ (فلتر الممحاة)
    func canErase(_ s: InkStroke) -> Bool {
        if s.shape || s.shapeFill { return eraseShapes }
        switch s.tool {
        case .highlighter: return eraseHighlighter
        case .pencil: return erasePencil
        default: return erasePen
        }
    }

    func selectToolWithHint(_ t: Tool) {
        let was = tool
        pickLeft()
        // اختيار أداة بيد المستخدم يطفئ الأشكال (كما في أندرويد)، وإلا بقي القلم يرسم أشكالًا
        shapeActive = false
        selectTool(t)
        if was == t { return }
        if t == .highlighter && highlightSnap {
            message(L("التقاط النص مفعّل: مرّر الهايلايتر على السطر", "Text snap on: run the highlighter over a line"))
        }
    }

    func colorFor(_ t: Tool) -> UInt32 {
        if let c = colorOf[t.rawValue] { return c }
        switch t {
        case .highlighter: return 0xFFFFEB3B
        case .laser: return 0xFFFF1744
        default: return 0xFF000000
        }
    }

    func sizeFor(_ t: Tool) -> Int {
        if let s = sizeOf[t.rawValue] { return s }
        switch t {
        case .highlighter: return 4
        case .eraser: return 3
        case .laser: return 4
        default: return 2
        }
    }

    func paletteFor(_ t: Tool) -> [UInt32] { t == .highlighter ? highlightPalette : penPalette }

    func setColor(_ c: UInt32) {
        colorOf[tool.rawValue] = c
        prefs.set(colorOf, forKey: "tool_colors")
    }

    func setSize(_ i: Int) {
        sizeOf[tool.rawValue] = max(0, min(Sizes.count - 1, i))
        prefs.set(sizeOf, forKey: "tool_sizes")
    }

    func addCustomColor(_ c: UInt32) {
        customColors.removeAll { $0 == c }
        customColors.insert(c, at: 0)
        if customColors.count > 8 { customColors.removeLast() }
        prefs.set(customColors, forKey: "custom_colors")
    }

    func addPreset() {
        let p = PenPreset(tool: tool, color: colorFor(tool), size: sizeFor(tool))
        if presets.contains(where: { $0.tool == p.tool && $0.color == p.color && $0.size == p.size }) {
            say(.tip, L("هذا القلم محفوظ من قبل", "This pen is already saved"))
            return
        }
        if presets.count >= 12 {
            say(.error, L("المفضلة ممتلئة (12 قلمًا). اضغط مطولًا على قلم لحذفه أولًا", "Favorites are full (12 pens). Long-press a pen to remove it first"))
            return
        }
        presets.append(p)
    }

    func applyPreset(_ p: PenPreset) {
        pickLeft()
        selectTool(p.tool)
        colorOf[p.tool.rawValue] = p.color
        sizeOf[p.tool.rawValue] = p.size
        prefs.set(colorOf, forKey: "tool_colors")
        prefs.set(sizeOf, forKey: "tool_sizes")
    }

    func toolVisible(_ id: String) -> Bool { !hiddenTools.contains(id) }

    func setToolVisible(_ id: String, _ v: Bool) {
        if v { hiddenTools.removeAll { $0 == id } } else if !hiddenTools.contains(id) { hiddenTools.append(id) }
    }

    /// الشريط الافتراضي: الأدوات الأساسية، ومعها على الطرفين العلامة والمؤقت ووضع القراءة والملاءمة
    /// (كما في شريط أندرويد على الجهاز اللوحي)؛ والباقي يُضاف من «تخصيص شريط الأدوات».
    static let defaultHiddenTools = ["zoomwin", "ocr", "zoom", "night", "nav", "link", "split", "readtimer"]
    /// أزرار طرفي الشريط التي صارت ظاهرة افتراضيًا (ترقية مرة واحدة للتثبيتات القديمة).
    static let edgeTools = ["bookmark", "timer", "focus", "fit"]

    func resetToolbar() {
        // عداد وقت القراءة إعداد في «المذاكرة» لا أداة في الشريط: يبقى كما اختاره المستخدم
        let counter = toolVisible("readtimer")
        hiddenTools = Self.defaultHiddenTools.filter { !(counter && $0 == "readtimer") }
        toolbarStyle = .penBar
    }

    /// النقر المزدوج على Apple Pencil: يبدّل بين الممحاة وآخر قلم.
    func penDoubleTap() {
        guard penDoubleTapEnabled else { return }
        pickLeft()
        if tool == .eraser { selectTool(lastWriting) } else { selectTool(.eraser) }
    }

    func labelOf(_ c: UInt32) -> String {
        if let l = colorLabels[String(c)] { return l }
        switch c {
        case 0xFFFFEB3B: return L("تعريف", "Definition")
        case 0xFF69F0AE: return L("دواء", "Drug")
        case 0xFFFF80AB: return L("ملاحظة امتحان", "Exam note")
        case 0xFF40C4FF: return L("مفهوم", "Concept")
        case 0xFFFFAB40: return L("مهم", "Important")
        default: return L("لون آخر", "Other color")
        }
    }

    func setLabel(_ c: UInt32, _ label: String) { colorLabels[String(c)] = label }

    // ======================================================== وقت القراءة والإحصاءات

    static func dayKey(_ d: Date = Date()) -> String {
        let f = DateFormatter()
        f.calendar = Calendar(identifier: .gregorian)
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "yyyy-MM-dd"
        return f.string(from: d)
    }

    func todayKey() -> String { Self.dayKey() }

    func noteInteraction() { lastInteraction = nowMs(); PageReader.noteTouch() }

    func setVisible(_ v: Bool, save: Bool = false) {
        visible = v
        if PageReader.visible != v { PageReader.visible = v }
        if save { flush() }
    }

    /// حفظ خفيف عند «غير نشط» (انظر DocSession.quickSave).
    func quickSave() {
        for s in tabs where s.id == activeId || s.id == splitId { s.takePicture() }
        tabs.forEach { $0.quickSave() }
        for s in tabs where s.id == activeId || s.id == splitId { s.keepPicture() }
    }

    private func startReadTimer() {
        readTimer?.invalidate()
        readTimer = Timer.scheduledTimer(withTimeInterval: 5, repeats: true) { [weak self] _ in self?.tickReading() }
    }

    /// كل 5 ثوانٍ: إن كان مستند مفتوحًا والمستخدم تفاعل خلال دقيقتين، يُضاف الوقت.
    private func tickReading() {
        guard visible, let id = focusId, nowMs() - lastInteraction < 120_000 else { return }
        // الوقت يُجمع هنا ويُضاف كل نصف دقيقة: لا تُكتب المكتبة ولا تُعاد رسم الواجهة كل 5 ثوانٍ
        pendingRead[id, default: 0] += 5000
        // أثناء جلسة التركيز يُحسب الوقت مرة واحدة: للتركيز (في المؤقت، حسب مادته) لا للقراءة.
        // يُقرَّر هنا لا عند الحفظ، فلا تُحسب آخر ثواني الجلسة مرة ثانية بعد انتهائها
        if !focusRunning {
            let now = nowMs()
            StudyLog.read(now - 5000, now, counted: focusCounted, doc: id, &pendingStudy)
        }
        pendingTicks += 1
        if pendingTicks >= 6 { commitReading() }
    }

    /// تفاصيل «اليوم|المستند» الأقدم من 13 شهرًا تُحذف (يبقى مجموع كل يوم)، فلا تكبر الإحصاءات بلا حد.
    private func pruneStats() {
        let limit = Self.dayKey(Date().addingTimeInterval(-400 * 86400))
        if studyLog.spans.contains(where: { $0.day < limit }) {
            studyLog.prune(before: limit)
            saveStudyLog()
        }
        let old = stats.keys.filter { k in
            if k.hasPrefix("hour|") { return String(k.dropFirst(5).prefix(10)) < limit }
            guard !k.hasPrefix("pomo|"), !k.hasPrefix("focus|"), let bar = k.firstIndex(of: "|") else { return false }
            return String(k[..<bar]) < limit
        }
        guard !old.isEmpty else { return }
        var st = stats
        old.forEach { st.removeValue(forKey: $0) }
        stats = st
        prefs.set(stats, forKey: "stats")
    }

    private var pendingRead: [String: Int64] = [:]
    /// ما سيُضاف إلى الإحصاءات، بمفاتيحها.
    private var pendingStudy: [String: Int64] = [:]
    /// آخر لحظة حسبها المؤقت للتركيز.
    private var focusCounted: Int64 = 0
    private var pendingTicks = 0

    /// يضيف وقت القراءة المجموع إلى المستندات والإحصاءات ويحفظه.
    private func commitReading() {
        pendingTicks = 0
        guard !pendingRead.isEmpty else { return }
        let add = pendingRead
        pendingRead = [:]
        var lib = library
        var st = stats
        for (id, ms) in add {
            if let i = lib.firstIndex(where: { $0.id == id }) { lib[i].readMs += ms }
        }
        // «اليوم» و«اليوم|المستند» و«hour|اليوم|الساعة|المستند»، بنفس مفاتيح أندرويد
        st.merge(pendingStudy, uniquingKeysWith: +)
        pendingStudy = [:]
        library = lib
        stats = st
        saveLibrary()
        prefs.set(stats, forKey: "stats")
        WidgetBridge.update()
    }

    func setGoal(_ minutes: Int) { goalMinutes = max(5, min(24 * 60, minutes)); WidgetBridge.update(force: true) }

    /// رقم اليوم (منذ 1970) لتاريخ كما يراه المستخدم في تقويمه، بلا تأثر بفرق التوقيت عن UTC.
    static func civilDay(_ d: Date = Date()) -> Int {
        var local = Calendar(identifier: .gregorian)
        local.timeZone = .current
        let c = local.dateComponents([.year, .month, .day], from: d)
        var utc = Calendar(identifier: .gregorian)
        utc.timeZone = TimeZone(secondsFromGMT: 0) ?? .current
        guard let u = utc.date(from: DateComponents(year: c.year, month: c.month, day: c.day)) else {
            return Int(d.timeIntervalSince1970 / 86400)
        }
        return Int((u.timeIntervalSince1970 / 86400).rounded())
    }

    /// بداية ذلك اليوم بتوقيت المستخدم.
    static func date(civilDay n: Int) -> Date {
        var utc = Calendar(identifier: .gregorian)
        utc.timeZone = TimeZone(secondsFromGMT: 0) ?? .current
        let c = utc.dateComponents([.year, .month, .day], from: Date(timeIntervalSince1970: Double(n) * 86400))
        var local = Calendar(identifier: .gregorian)
        local.timeZone = .current
        return local.date(from: DateComponents(year: c.year, month: c.month, day: c.day)) ?? Date(timeIntervalSince1970: Double(n) * 86400)
    }

    /// minute: ساعة الامتحان بالدقائق من بداية اليوم، أو nil لموعد بلا ساعة.
    func setExamDate(_ folder: String, _ date: Date?, minute: Int? = nil) {
        examTimes[folder] = date == nil ? nil : minute
        if let d = date { examDates[folder] = Self.civilDay(d) }
        else { examDates.removeValue(forKey: folder) }
        WidgetBridge.update(force: true)
    }

    /// ما بقي على امتحان الموضوع؛ nil = بلا موعد أو مضى يومه.
    func examLeft(_ folder: String, now: Date = Date()) -> ExamLeft? {
        examDates[folder].flatMap { ExamClock.left(day: $0, minute: examTimes[folder], now: now) }
    }

    /// تاريخ الامتحان، وساعته إن حُددت: «Tue, 5 Jan, 14:00».
    func examDateText(_ folder: String) -> String? {
        guard let d = examDate(folder) else { return nil }
        let f = DateFormatter()
        f.locale = I18n.locale
        f.calendar = Calendar(identifier: .gregorian)
        f.setLocalizedDateFormatFromTemplate("EEEdMMM")
        return WidgetBridge.latinDigits(f.string(from: d)) + (examTimes[folder].map { L("، ", ", ") + ExamClock.timeText($0) } ?? "")
    }

    func examDate(_ folder: String) -> Date? {
        examDates[folder].map { Self.date(civilDay: $0) }
    }

    func pagesLeft(_ folder: String) -> Int {
        library.filter { inFolder($0.folder, folder) && !$0.isMap }.reduce(0) { $0 + max(0, $1.pageCount - ($1.lastPage + 1)) }
    }

    // ======================================================== مؤقت الدراسة

    static let longBreakMin = 15
    /// المدد الجاهزة في قائمة الإعدادات (دراسة / راحة)، كما في أندرويد.
    static let pomoPresets = [PomoPreset(study: 25, rest: 5), PomoPreset(study: 45, rest: 10),
                              PomoPreset(study: 50, rest: 10), PomoPreset(study: 90, rest: 15)]

    /// جلسة الدراسة تعمل الآن (لا يُحسب وقت القراءة مرتين).
    var focusRunning: Bool { pomoPhase == 1 && !pomoPaused }
    /// مدة المرحلة الحالية بالدقائق، لحلقة التقدّم.
    var pomoPhaseMin: Int { pomoPhase == 2 ? pomoBreakNow : studyMin }

    /// مدة الراحة بعد جلسة الدراسة رقم session.
    static func breakFor(session: Int, longBreak: Bool, breakMin: Int) -> Int {
        longBreak && session > 0 && session % 4 == 0 ? longBreakMin : breakMin
    }

    /// حدود المدة: الدراسة 5–180 دقيقة، والراحة 1–60.
    static func clampPomo(study: Int, rest: Int) -> PomoPreset {
        PomoPreset(study: max(5, min(180, study)), rest: max(1, min(60, rest)))
    }

    func setPomodoro(study: Int, rest: Int) {
        let p = Self.clampPomo(study: study, rest: rest)
        studyMin = p.study
        breakMin = p.rest
        prefs.set(studyMin, forKey: "pomo_study")
        prefs.set(breakMin, forKey: "pomo_break")
        if pomoPhase == 0 { pomoBreakNow = breakMin }
    }

    func saveCustomPomodoro(study: Int, rest: Int) {
        setPomodoro(study: study, rest: rest)
        customPomo = PomoPreset(study: studyMin, rest: breakMin)
        prefs.set(studyMin, forKey: "pomo_custom_study")
        prefs.set(breakMin, forKey: "pomo_custom_break")
    }

    func setPomoOption(_ key: String, _ on: Bool) {
        switch key {
        case "pomo_long": pomoLongBreak = on
        case "pomo_auto": pomoAutoNext = on
        case "pomo_sound": pomoSound = on
        case "pomo_vib": pomoVibrate = on
        case "pomo_dbl": pomoDoubleTap = on
        default: return
        }
        prefs.set(on, forKey: key)
        if key == "pomo_sound" { schedulePomoNotice() }
    }

    func setPomoFold(_ sec: Int) {
        pomoFoldSec = max(0, sec)
        prefs.set(pomoFoldSec, forKey: "pomo_fold")
    }

    func choosePomoSubject(_ subject: String) {
        if focusRunning { tickFocus(nowMs()); flushFocus() }
        pomoSubject = subject
        savePomoState()
    }

    func startPomodoro() {
        pomoPhase = 1
        pomoSession = 1
        pomoSubject = library.first(where: { $0.id == activeId }).map { subjectOf($0.folder) } ?? ""
        pomoCollapsed = false
        pomoPaused = false
        pomoBreakNow = breakMin
        pomoLeftMs = Int64(studyMin) * 60_000
        runPomodoro()
        pomoChanged()
    }

    func pausePomodoro() {
        guard pomoPhase != 0, !pomoPaused else { return }
        let now = nowMs()
        if pomoPhase == 1 { tickFocus(now); flushFocus() }
        pomoLeftMs = max(0, pomoEndsAt - now)
        pomoPaused = true
        pomoTimer?.invalidate()
        pomoChanged()
    }

    func resumePomodoro() {
        guard pomoPhase != 0, pomoPaused else { return }
        pomoPaused = false
        runPomodoro()
        pomoChanged()
    }

    func togglePomodoroPause() { pomoPaused ? resumePomodoro() : pausePomodoro() }

    /// تخطّي المرحلة الحالية (الدراسة إلى الراحة، أو الراحة إلى جلسة جديدة) بلا تنبيه.
    func skipPomodoroPhase() {
        guard pomoPhase != 0 else { return }
        let now = nowMs()
        if focusRunning { tickFocus(now) }
        pomoPaused = false
        advancePomodoro(now, skipped: true)
        runPomodoro(keepEnd: true)
    }

    func stopPomodoro() {
        if focusRunning { tickFocus(nowMs()) }
        flushFocus()
        pomoPhase = 0
        pomoPaused = false
        pomoTimer?.invalidate()
        pomoChanged()
    }

    /// يضيف وقت التركيز منذ آخر حساب (حتى نهاية جلسة الدراسة، ولو كان التطبيق في الخلفية).
    private func tickFocus(_ now: Int64) {
        guard pomoPhase == 1 else { focusTickAt = now; return }
        let until = min(now, pomoEndsAt)
        guard until > focusTickAt else { return }
        if let last = focusPending.last, last.1 == focusTickAt { focusPending[focusPending.count - 1].1 = until } else { focusPending.append((focusTickAt, until)) }
        focusTickAt = until
        focusCounted = until
    }

    /// يسجّل وقت التركيز المتجمّع في يومه (ولو عبر منتصف الليل) وفي مادة الجلسة ("focus|اليوم|المادة")، ومعه فترته.
    private func flushFocus() {
        guard !focusPending.isEmpty else { return }
        var st = stats, log = studyLog
        for (a, b) in focusPending { log.record(a, b, pomoSubject, &st) }
        focusPending = []
        setStudy(log, st)
        prefs.set(focusTickAt, forKey: "pt_tick")
        WidgetBridge.update()
    }

    private func setStudy(_ log: StudyLog, _ st: [String: Int64]) {
        stats = st
        prefs.set(stats, forKey: "stats")
        if log != studyLog {
            studyLog = log
            saveStudyLog()
        }
    }

    private func saveStudyLog() {
        let list = studyLog.spans, repo = repo
        Repository.io.async { repo.saveJSON(Self.spansFile, list) }
    }

    /// تعديل من صفحة الإحصاءات: يتغير مجموع اليوم والموضوع والسلسلة والأدوات معًا.
    func editStudy(_ change: (inout StudyLog, inout [String: Int64]) -> Void) {
        // ما تجمّع من المؤقت الجاري يُسجَّل أولًا
        if focusRunning { tickFocus(nowMs()); flushFocus() }
        var log = studyLog, st = stats
        change(&log, &st)
        setStudy(log, st)
        WidgetBridge.update(force: true)
    }

    /// المراحل التي انتهت دون أن يعمل التطبيق: وقت دراستها وعدد جلساتها يُسجَّلان في أيامها.
    private func catchUp(_ now: Int64, keepLast: Bool) -> Bool {
        var c = PomoClock(phase: pomoPhase, endsAt: pomoEndsAt, session: pomoSession, rest: pomoBreakNow, tick: focusTickAt)
        let was = c
        let r = c.run(to: now, .init(study: studyMin, rest: breakMin, long: pomoLongBreak, auto: pomoAutoNext), keepLast: keepLast)
        pomoLeftMs = c.left
        guard c.phase != was.phase || c.endsAt != was.endsAt || c.paused else { return false }
        focusPending.append(contentsOf: r.studied)
        if let last = r.studied.last { focusCounted = last.1 }
        focusTickAt = c.tick
        flushFocus()
        if !r.done.isEmpty {
            var st = stats
            for t in r.done { st["pomo|" + Self.dayKey(Date(timeIntervalSince1970: Double(t) / 1000)), default: 0] += 1 }
            stats = st
            prefs.set(stats, forKey: "stats")
        }
        pomoPhase = c.phase
        pomoEndsAt = c.endsAt
        pomoSession = c.session
        pomoBreakNow = c.rest
        pomoPaused = c.paused
        return true
    }

    /// وقت التركيز لكل مادة خلال الأيام المعطاة (مفاتيح "focus|اليوم|المادة").
    func focusBySubject(days: Set<String>) -> [String: Int64] {
        var out: [String: Int64] = [:]
        for (k, v) in stats where k.hasPrefix("focus|") {
            let parts = k.split(separator: "|", maxSplits: 2, omittingEmptySubsequences: false)
            guard parts.count == 3, days.contains(String(parts[1])) else { continue }
            out[String(parts[2]), default: 0] += v
        }
        return out
    }

    /// نهاية مرحلة: دراسة → راحة، أو راحة → جلسة جديدة، مع تنبيه.
    private func advancePomodoro(_ now: Int64, skipped: Bool = false) {
        let studyDone = pomoPhase == 1
        if studyDone {
            flushFocus()
            if !skipped {
                stats["pomo|" + Self.dayKey(Date(timeIntervalSince1970: Double(min(now, pomoEndsAt)) / 1000)), default: 0] += 1
                prefs.set(stats, forKey: "stats")
            }
            pomoPhase = 2
            pomoBreakNow = Self.breakFor(session: pomoSession, longBreak: pomoLongBreak, breakMin: breakMin)
            pomoEndsAt = now + Int64(pomoBreakNow) * 60_000
            if !skipped {
                say(.done, pomoAutoNext
                    ? L("انتهت جلسة الدراسة. استرح \(pomoBreakNow) دقائق", "Study session finished. Take a \(pomoBreakNow)-minute break")
                    : L("انتهت جلسة الدراسة. اضغط «متابعة» لبدء الراحة", "Study session finished. Tap Resume to start your break"))
            }
        } else {
            pomoPhase = 1
            pomoSession += 1
            pomoEndsAt = now + Int64(studyMin) * 60_000
            if !skipped {
                say(.done, pomoAutoNext
                    ? L("انتهت الراحة. جلسة دراسة جديدة \(studyMin) دقيقة", "Break over. New \(studyMin)-minute study session")
                    : L("انتهت الراحة. اضغط «متابعة» لبدء الجلسة", "Break over. Tap Resume to start the session"))
            }
        }
        focusTickAt = now
        pomoLeftMs = pomoEndsAt - now
        // بلا بدء تلقائي: تنتظر المرحلة الجديدة كاملةً ضغطة «متابعة»
        if !skipped && !pomoAutoNext {
            pomoPaused = true
            pomoTimer?.invalidate()
        }
        if !skipped {
            pomoCollapsed = false
            if pomoVibrate { UINotificationFeedbackGenerator().notificationOccurred(.success) }
            if pomoSound { AudioServicesPlaySystemSound(1007) }
        }
        pomoChanged()
    }

    /// إشعار بانتهاء المرحلة الحالية إن كان التطبيق في الخلفية (في الواجهة تظهر الرسالة المنبثقة).
    private func schedulePomoNotice() {
        let center = UNUserNotificationCenter.current()
        center.removePendingNotificationRequests(withIdentifiers: ["pomo"])
        guard pomoPhase != 0, !pomoPaused else { return }
        let ends = pomoEndsAt
        let study = pomoPhase == 1
        let rest = Self.breakFor(session: pomoSession, longBreak: pomoLongBreak, breakMin: breakMin), work = studyMin
        let auto = pomoAutoNext, sound = pomoSound
        // صور المحاكي: لا نافذة إذن الإشعارات فوق الشاشة
        if ProcessInfo.processInfo.arguments.contains("-hamishDemo") { return }
        center.requestAuthorization(options: [.alert, .sound]) { ok, _ in
            guard ok else { return }
            DispatchQueue.main.async {
                // المؤقت أُوقف أو تغيّر قبل وصول الإذن
                guard self.pomoPhase != 0, !self.pomoPaused, self.pomoEndsAt == ends else { return }
                let secs = Double(ends - nowMs()) / 1000
                guard secs > 1 else { return }
                let c = UNMutableNotificationContent()
                c.title = study ? L("انتهت جلسة الدراسة", "Study session finished") : L("انتهت الراحة", "Break over")
                c.body = !auto ? L("افتح التطبيق واضغط «متابعة»", "Open the app and tap Resume")
                    : study ? L("استرح \(rest) دقائق", "Take a \(rest)-minute break")
                    : L("جلسة دراسة جديدة \(work) دقيقة", "New \(work)-minute study session")
                c.sound = sound ? .default : nil
                center.add(UNNotificationRequest(identifier: "pomo", content: c,
                                                 trigger: UNTimeIntervalNotificationTrigger(timeInterval: secs, repeats: false)))
            }
        }
    }

    /// يشغّل العدّ التنازلي من الوقت المتبقي (أو من وقت الانتهاء المضبوط إن keepEnd).
    private func runPomodoro(keepEnd: Bool = false) {
        let start = nowMs()
        if !keepEnd { pomoEndsAt = start + pomoLeftMs }
        focusTickAt = start
        pomoTimer?.invalidate()
        focusTicks = 0
        pomoTimer = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in
            guard let self = self, self.pomoPhase != 0, !self.pomoPaused else { return }
            let now = nowMs()
            if self.pomoPhase == 1 {
                self.noteInteraction()
                self.tickFocus(now)
                self.focusTicks += 1
                if self.focusTicks % 30 == 0 { self.flushFocus() }
            }
            // المراحل التي انتهت والتطبيق في الخلفية تُتجاوز بهدوء، والأخيرة فقط تُنبِّه
            let moved = self.catchUp(now, keepLast: true)
            if moved { self.tickFocus(now) }
            if now >= self.pomoEndsAt {
                // المرحلة التالية بدأت حين انتهت هذه، لا حين عاد التطبيق
                self.advancePomodoro(self.pomoAutoNext ? self.pomoEndsAt : now)
                if !self.pomoPaused { self.pomoLeftMs = max(0, self.pomoEndsAt - now) }
            } else if moved {
                self.pomoChanged()
            }
        }
    }

    /// حالة المؤقت تغيّرت: تُحفظ (كي لا تضيع إن أغلق النظام التطبيق) ويُحدَّث الإشعار والنشاط المباشر.
    private func pomoChanged() {
        WidgetBridge.update(force: true)
        savePomoState()
        schedulePomoNotice()
        TimerActivity.sync(self)
    }

    private func savePomoState() {
        prefs.set(pomoPhase, forKey: "pt_phase")
        prefs.set(pomoPaused, forKey: "pt_paused")
        prefs.set(pomoEndsAt, forKey: "pt_end")
        prefs.set(pomoLeftMs, forKey: "pt_left")
        prefs.set(pomoSession, forKey: "pt_session")
        prefs.set(pomoSubject, forKey: "pt_subject")
        prefs.set(pomoBreakNow, forKey: "pt_break")
        prefs.set(focusTickAt, forKey: "pt_tick")
    }

    /// يستعيد المؤقت بعد إغلاق التطبيق: يكمل من حيث كان، وما دُرس أثناء الإغلاق يُحسب بهدوء.
    private func restorePomoState() {
        let p = prefs
        let phase = p.integer(forKey: "pt_phase")
        guard phase != 0 else { TimerActivity.endAll(); return }
        pomoPhase = phase
        pomoPaused = p.bool(forKey: "pt_paused")
        pomoSession = max(1, p.integer(forKey: "pt_session"))
        pomoSubject = p.string(forKey: "pt_subject") ?? ""
        pomoBreakNow = p.object(forKey: "pt_break") as? Int ?? breakMin
        pomoEndsAt = (p.object(forKey: "pt_end") as? NSNumber)?.int64Value ?? 0
        pomoLeftMs = (p.object(forKey: "pt_left") as? NSNumber)?.int64Value ?? 0
        if pomoPaused { pomoChanged(); return }
        let now = nowMs()
        // حُسب وقت التركيز حتى هنا قبل الإغلاق (النسخ السابقة لم تحفظه: يُحسب من الآن)
        focusTickAt = (p.object(forKey: "pt_tick") as? NSNumber)?.int64Value ?? min(now, pomoEndsAt)
        _ = catchUp(now, keepLast: false)
        if pomoPaused { pomoChanged(); return }
        tickFocus(now)
        flushFocus()
        runPomodoro(keepEnd: true)
        pomoChanged()
    }

    // ======================================================== التذكير اليومي

    func setReminder(_ on: Bool, minute: Int? = nil) {
        if let m = minute { reminderMinute = m }
        prefs.set(reminderMinute, forKey: "reminder_min")
        let center = UNUserNotificationCenter.current()
        center.removePendingNotificationRequests(withIdentifiers: ReminderPlan.ids)
        reminderPlanned = nil
        guard on else {
            reminderOn = false
            prefs.set(false, forKey: "reminder_on")
            return
        }
        center.requestAuthorization(options: [.alert, .sound]) { ok, _ in
            DispatchQueue.main.async {
                self.reminderOn = ok
                self.prefs.set(ok, forKey: "reminder_on")
                guard ok else {
                    self.say(.error, L("اسمح بالإشعارات من إعدادات الجهاز", "Allow notifications in the device settings"))
                    return
                }
                self.refreshReminder(force: true)
            }
        }
    }

    /// يكتب نصوص التذكير للأيام القادمة إن تغيّر فيها شيء (موعد امتحان، أو يوم جديد، أو اللغة).
    func refreshReminder(force: Bool = false) {
        guard reminderOn, !ProcessInfo.processInfo.arguments.contains("-hamishDemo") else { return }
        let exams = examDates.map { WExam(subject: $0.key, day: $0.value, minute: examTimes[$0.key], long: "", short: "") }
        let items = ReminderPlan.items(exams, minute: reminderMinute, now: Date(), en: english)
        let title = L("وقت المذاكرة", "Study time")
        let key = items.isEmpty ? [title, ReminderPlan.body, "\(reminderMinute)"] : [title] + items.map { "\($0.at.timeIntervalSince1970) \($0.text)" }
        guard force || key != reminderPlanned else { return }
        reminderPlanned = key
        let center = UNUserNotificationCenter.current()
        center.removePendingNotificationRequests(withIdentifiers: ReminderPlan.ids)
        func add(_ id: String, _ text: String, _ when: DateComponents, repeats: Bool) {
            let c = UNMutableNotificationContent()
            c.title = title
            c.body = text
            c.sound = .default
            center.add(UNNotificationRequest(identifier: id, content: c, trigger: UNCalendarNotificationTrigger(dateMatching: when, repeats: repeats)))
        }
        if items.isEmpty {
            add(ReminderPlan.repeating, ReminderPlan.body, DateComponents(hour: reminderMinute / 60, minute: reminderMinute % 60), repeats: true)
        } else {
            for (i, x) in items.enumerated() {
                add("daily-\(i)", x.text, Calendar(identifier: .gregorian).dateComponents([.year, .month, .day, .hour, .minute], from: x.at), repeats: false)
            }
        }
    }

    // ======================================================== قفل المستندات

    func hasPin() -> Bool { PinStore.load() != nil || prefs.string(forKey: "lock_pin") != nil }

    /// الصيغة القديمة للرمز (تبقى تُقبل مرة واحدة ثم تُحوَّل إلى الجديدة).
    private func legacyHash(_ pin: String) -> String {
        var h: UInt64 = 1469598103934665603
        for b in ("hamish:" + pin).utf8 { h = (h ^ UInt64(b)) &* 1099511628211 }
        return String(h, radix: 16)
    }

    func setPin(_ pin: String) {
        PinStore.save(pin)
        prefs.removeObject(forKey: "lock_pin")
    }

    func checkPin(_ pin: String) -> Bool {
        if let stored = PinStore.load() { return PinStore.matches(pin, stored) }
        guard prefs.string(forKey: "lock_pin") == legacyHash(pin) else { return false }
        setPin(pin)
        return true
    }

    func toggleLock(_ id: String) {
        guard let e = entry(id) else { return }
        if e.locked {
            authenticate(reason: L("إلغاء قفل المستند", "Unlock the document"), purpose: .remove, docId: id) { ok in
                if ok {
                    self.update(id) { $0.locked = false }
                    self.say(.done, L("أُلغي قفل المستند", "Document unlocked"))
                }
            }
            return
        }
        guard Premium.shared.require(.lock) else { return }
        if !hasPin() {
            setPinFor = id
            return
        }
        update(id) { $0.locked = true }
        unlocked.remove(id)
        closeTab(id)
        Repository.io.async { LastPage.drop(id) }
        message(L("قُفل المستند: يحتاج رمزك أو بصمتك لفتحه", "Document locked: needs your PIN or fingerprint to open"))
    }

    /// نافذة القفل: Face ID / Touch ID بحركتها، أو الرمز.
    func authenticate(reason: String, purpose: LockPurpose = .other, docId: String? = nil, _ done: @escaping (Bool) -> Void) {
        pinPrompt = PinPrompt(reason: reason, purpose: purpose, docId: docId, done: done)
    }

    enum LockPurpose { case open, remove, change, other }

    struct PinPrompt: Identifiable {
        let id = UUID()
        let reason: String
        var purpose: LockPurpose = .other
        var docId: String? = nil
        let done: (Bool) -> Void
    }

    /// تغيير الرمز يحتاج الرمز الحالي (أو البصمة) أولًا.
    func requestPinChange() {
        guard hasPin() else { setPinFor = ""; return }
        authenticate(reason: L("تغيير رمز القفل", "Change the lock PIN"), purpose: .change) { ok in
            guard ok else { return }
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { self.setPinFor = "" }
        }
    }

    /// الخروج من التطبيق: المستندات المقفلة المفتوحة تُقفل من جديد وتُغلق تبويباتها.
    func relockAll() {
        guard !unlocked.isEmpty else { return }
        let ids = unlocked
        unlocked.removeAll()
        for id in ids where library.contains(where: { $0.id == id && $0.locked }) { closeTab(id) }
    }

    @Published var pinPrompt: PinPrompt? = nil

    func requestUnlock(_ id: String) {
        authenticate(reason: L("فتح المستند المقفل", "Open the locked document"), purpose: .open, docId: id) { ok in
            self.unlockRequest = nil
            if ok {
                self.unlocked.insert(id)
                self.openDocument(id)
            }
        }
    }

    // ======================================================== البحث في المكتبة

    struct LibraryHit: Identifiable {
        let id = UUID()
        let docId: String
        let docName: String
        let page: Int
        let snippet: String
    }

    func searchLibrary(_ q: String, _ done: @escaping ([LibraryHit]) -> Void) {
        let query = q.trimmingCharacters(in: .whitespaces)
        let docs = library.filter { !$0.isMap && !($0.locked && !unlocked.contains($0.id)) }
        DispatchQueue.global(qos: .userInitiated).async {
            var hits: [LibraryHit] = []
            for e in docs {
                guard let pdf = PDFDocument(url: self.repo.pdfURL(e.id)) else { continue }
                let found = pdf.findString(query, withOptions: [.caseInsensitive, .diacriticInsensitive])
                for sel in found.prefix(30) {
                    guard let p = sel.pages.first else { continue }
                    let ext = sel.copy() as! PDFSelection
                    ext.extendForLineBoundaries()
                    let snippet = (ext.string ?? query).replacingOccurrences(of: "\n", with: " ")
                    hits.append(LibraryHit(docId: e.id, docName: e.name, page: pdf.index(for: p), snippet: snippet))
                }
                // الصفحات التي قُرئ نصها (صور ممسوحة) والكتابة المجمَّلة
                let data = self.repo.loadData(e.id)
                var pageIndex: [String: Int] = [:]
                for (i, p) in data.pages.enumerated() { pageIndex[p.id] = i }
                var texts: [Int: [String]] = [:]
                if let d = try? Data(contentsOf: self.repo.dir(e.id).appendingPathComponent("ocr.json")),
                   let ocr = try? JSONDecoder().decode([String: [OcrWord]].self, from: d) {
                    for (pid, words) in ocr {
                        guard let i = pageIndex[pid], (pdf.page(at: i)?.string ?? "").count <= 20 else { continue }
                        texts[i, default: []].append(words.map { $0.text }.joined(separator: " "))
                    }
                }
                for line in data.converted {
                    guard let i = pageIndex[line.page] else { continue }
                    texts[i, default: []].append(line.words.map { $0.text }.joined(separator: " "))
                }
                for i in texts.keys.sorted() {
                    let text = (texts[i] ?? []).joined(separator: " ")
                    guard let r = text.range(of: query, options: [.caseInsensitive, .diacriticInsensitive]) else { continue }
                    let from = text.index(r.lowerBound, offsetBy: -40, limitedBy: text.startIndex) ?? text.startIndex
                    let to = text.index(r.upperBound, offsetBy: 60, limitedBy: text.endIndex) ?? text.endIndex
                    hits.append(LibraryHit(docId: e.id, docName: e.name, page: i, snippet: String(text[from..<to])))
                }
                if hits.count > 200 { break }
            }
            DispatchQueue.main.async { done(hits) }
        }
    }

    // ======================================================== البطاقات

    func addCard(front: String, back: String, folder: String, docId: String? = nil, source: String = "") {
        cards.append(Card(id: UUID().uuidString, front: front, back: back, folder: folder, docId: docId, source: source))
    }

    /// يضيف عدة بطاقات بلا ملف دفعة واحدة (استيراد)، ويتخطى المكرر في المادة نفسها. يعيد عدد ما أُضيف.
    @discardableResult
    func addCardsMany(_ list: [(String, String)], folder: String) -> Int {
        var seen = Set(cards.filter { $0.docId == nil && $0.folder == folder }.map { CardImport.key($0.front, $0.back) })
        var fresh: [Card] = []
        for (f, b) in list {
            let ft = f.trimmingCharacters(in: .whitespacesAndNewlines), bt = b.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !ft.isEmpty, !bt.isEmpty, seen.insert(CardImport.key(ft, bt)).inserted else { continue }
            fresh.append(Card(id: UUID().uuidString, front: ft, back: bt, folder: folder))
        }
        if !fresh.isEmpty { cards.append(contentsOf: fresh) }
        return fresh.count
    }

    /// كم بطاقة من القائمة موجودة بالفعل في المادة.
    func countExistingCards(_ list: [(String, String)], folder: String) -> Int {
        let have = Set(cards.filter { $0.docId == nil && $0.folder == folder }.map { CardImport.key($0.front, $0.back) })
        return list.filter { have.contains(CardImport.key($0.0, $0.1)) }.count
    }

    func cardsIn(_ deck: String?) -> [Card] {
        guard let d = deck else { return cards }
        if d.hasPrefix("doc:") { let id = String(d.dropFirst(4)); return cards.filter { $0.docId == id } }
        return cards.filter { $0.folder == d }
    }
}
