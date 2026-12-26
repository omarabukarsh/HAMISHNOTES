import Foundation
import SwiftUI

/// الأدوات: نفس أدوات تطبيق أندرويد.
enum Tool: String, Codable, CaseIterable {
    case ballpoint, fountain, pencil, brush, highlighter, eraser, laser

    var isPen: Bool { self == .ballpoint || self == .fountain || self == .pencil || self == .brush }
    var isWriting: Bool { isPen || self == .highlighter }

    var title: String {
        switch self {
        case .ballpoint: return L("قلم جاف", "Ballpoint")
        case .fountain: return L("قلم حبر", "Fountain pen")
        case .pencil: return L("قلم رصاص", "Pencil")
        case .brush: return L("فرشاة", "Brush")
        case .highlighter: return L("هايلايتر", "Highlighter")
        case .eraser: return L("ممحاة", "Eraser")
        case .laser: return L("ليزر", "Laser")
        }
    }

    var icon: String {
        switch self {
        case .ballpoint: return "ph_pen"
        case .fountain: return "ph_pen_nib"
        case .pencil: return "ph_pencil"
        case .brush: return "ph_brush"
        case .highlighter: return "ph_highlighter"
        case .eraser: return "ph_eraser"
        case .laser: return "ph_laser"
        }
    }
}

enum LaserMode: String, Codable { case dot, line }
enum EraserMode: String, Codable { case stroke, area }
enum ToolbarStyle: String, Codable { case classic, penBar }
enum ShapeKind: String, Codable, CaseIterable { case line, joint, elbow, curve, rect, circle, triangle, diamond, ellipse
    /// خط برؤوس أسهم اختيارية.
    var headed: Bool { self == .line || self == .elbow || self == .curve }
    /// شكل مغلق يقبل الملء.
    var closed: Bool { !headed && self != .joint }
}

/// عشرة أحجام لكل أداة (بالنقاط على صفحة عرضها نحو 600 نقطة).
enum Sizes {
    static let count = 10
    static func width(_ tool: Tool, _ index: Int) -> CGFloat {
        let i = CGFloat(max(0, min(count - 1, index)))
        switch tool {
        case .highlighter: return (0.010 + i * 0.0035) * 600
        case .eraser: return (0.006 + i * 0.004) * 600 * 2
        case .laser: return (0.004 + i * 0.0015) * 600
        default: return (0.0012 + i * 0.0009) * 600
        }
    }
}

enum LibraryFilter: String, Codable, CaseIterable { case recent, all, favorites }
enum SortMode: String, Codable, CaseIterable { case lastOpened, name, dateAdded }

/// مستند في المكتبة.
struct DocEntry: Codable, Identifiable, Equatable {
    var id: String
    var name: String
    var fileName: String = "doc.pdf"
    var sizeBytes: Int64 = 0
    var pageCount: Int = 0
    var addedAt: Int64
    var lastOpened: Int64 = 0
    var favorite = false
    var lastPage = 0
    var isNote = false
    var readMs: Int64 = 0
    var folder = ""
    var locked = false
    var coverColor: UInt32 = 0
    /// ملصق الغلاف (أولها إن كثرت: للنسخ القديمة).
    var sticker = ""
    /// ملصقات الغلاف بأماكنها؛ فارغة = الملصق الواحد في مكانه التلقائي.
    var stickers: [CoverSticker] = []
    var isMap = false
    /// تصميم الغلاف (Covers.styles)؛ -1 = التصميم الافتراضي. الحقول بأسماء أندرويد نفسها.
    var coverStyle = -1
    /// مصدر الغلاف (Covers.kind*): تصميم، أو صورة، أو صفحة من الـ PDF.
    var coverKind = 0
    /// اسم ملف صورة الغلاف في مجلد covers؛ فارغ = بلا صورة.
    var coverImage = ""
    /// خيارات غلاف الصورة أو الصفحة (Covers.f*).
    var coverFlags = 7
    /// رقم الصفحة لغلاف «صفحة من الملف».
    var coverPage = 0
    /// قالب الصفحات الجديدة في هذا المستند (Templates.encode)؛ فارغ = القالب الافتراضي.
    var paper = ""

    var activityAt: Int64 { max(lastOpened, addedAt) }
    var coverColorOrDefault: Color { coverColor != 0 ? Color(hex: coverColor) : Lib.cover }
}

/// مربع نص فوق الصفحة. x و y الزاوية العليا، w العرض، size حجم الخط (نقاط).
struct TextBox: Codable, Identifiable, Equatable {
    var id: String
    var page: String
    var x: CGFloat, y: CGFloat, w: CGFloat
    var text: String
    var color: UInt32 = 0xFF1A2230
    var size: CGFloat = 16
    var font = ""
    var linkDoc: String? = nil
    var linkPage = 0
    /// الكتابة اليدوية الأصلية لنص تحوّل منها (لزر «رجوع لخط يدي»).
    var ink: Data? = nil
    var bold = false
    var italic = false
    var underline = false
    /// 0 بداية، 1 وسط، 2 نهاية.
    var align = 0
    /// معرّف الصفحة المرتبط بها: الرابط يتبعها إن تغيّر ترتيب الصفحات (linkPage يبقى للملفات القديمة ولأندرويد).
    var linkPageId: String? = nil
}

extension TextBox {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        page = try c.decode(String.self, forKey: .page)
        x = try c.decode(CGFloat.self, forKey: .x)
        y = try c.decode(CGFloat.self, forKey: .y)
        w = try c.decode(CGFloat.self, forKey: .w)
        text = try c.decodeIfPresent(String.self, forKey: .text) ?? ""
        color = try c.decodeIfPresent(UInt32.self, forKey: .color) ?? 0xFF1A2230
        size = try c.decodeIfPresent(CGFloat.self, forKey: .size) ?? 16
        font = try c.decodeIfPresent(String.self, forKey: .font) ?? ""
        linkDoc = try c.decodeIfPresent(String.self, forKey: .linkDoc)
        linkPage = try c.decodeIfPresent(Int.self, forKey: .linkPage) ?? 0
        ink = try c.decodeIfPresent(Data.self, forKey: .ink)
        bold = try c.decodeIfPresent(Bool.self, forKey: .bold) ?? false
        italic = try c.decodeIfPresent(Bool.self, forKey: .italic) ?? false
        underline = try c.decodeIfPresent(Bool.self, forKey: .underline) ?? false
        align = try c.decodeIfPresent(Int.self, forKey: .align) ?? 0
        linkPageId = try? c.decodeIfPresent(String.self, forKey: .linkPageId)
    }
}

/// صورة أو ملصق فوق الصفحة.
struct ImageItem: Codable, Identifiable, Equatable {
    var id: String
    var file: String          // اسم الملف في مجلد المستند، أو "sticker:key"
    var page: String
    var x: CGFloat, y: CGFloat, w: CGFloat
    var aspect: CGFloat       // العرض ÷ الارتفاع
    /// الدوران حول الوسط بالدرجات مع عقارب الساعة. x و y و w للصورة قبل دورانها.
    var rot: CGFloat = 0
}

extension ImageItem {
    private enum CodingKeys: String, CodingKey { case id, file, page, x, y, w, aspect, rot }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        file = try c.decode(String.self, forKey: .file)
        page = try c.decode(String.self, forKey: .page)
        x = try c.decode(CGFloat.self, forKey: .x)
        y = try c.decode(CGFloat.self, forKey: .y)
        w = try c.decode(CGFloat.self, forKey: .w)
        aspect = try c.decode(CGFloat.self, forKey: .aspect)
        rot = try c.decodeIfPresent(CGFloat.self, forKey: .rot) ?? 0
    }

    /// الدوران يُكتب إن وُجد فقط: ما لم يُدوَّر يبقى كما كان في الملفات والصور المصغّرة.
    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(file, forKey: .file)
        try c.encode(page, forKey: .page)
        try c.encode(x, forKey: .x)
        try c.encode(y, forKey: .y)
        try c.encode(w, forKey: .w)
        try c.encode(aspect, forKey: .aspect)
        if rot != 0 { try c.encode(rot, forKey: .rot) }
    }

    /// مكانها قبل الدوران.
    var rect: CGRect { CGRect(x: x, y: y, width: w, height: w / max(0.01, aspect)) }
    var angle: CGFloat { rot * .pi / 180 }

    /// ما تشغله على الصفحة بعد الدوران.
    var bounds: CGRect {
        guard rot != 0 else { return rect }
        let r = rect
        let b = CGRect(x: -r.width / 2, y: -r.height / 2, width: r.width, height: r.height).applying(CGAffineTransform(rotationAngle: angle))
        return b.offsetBy(dx: r.midX, dy: r.midY)
    }

    /// هل النقطة على الصورة (بدورانها)؟
    func contains(_ p: CGPoint) -> Bool {
        guard rot != 0 else { return rect.contains(p) }
        let r = rect
        let q = CGPoint(x: p.x - r.midX, y: p.y - r.midY).applying(CGAffineTransform(rotationAngle: -angle))
        return abs(q.x) <= r.width / 2 && abs(q.y) <= r.height / 2
    }

    /// زاوية بين −180 و180، وتلتصق بالأوضاع القائمة (0 و90 و180) إن اقتربت منها.
    static func snapped(_ deg: CGFloat) -> CGFloat {
        var d = deg.truncatingRemainder(dividingBy: 360)
        if d > 180 { d -= 360 }
        if d <= -180 { d += 360 }
        let q = (d / 90).rounded() * 90
        if abs(d - q) <= 4 { d = q == -180 ? 180 : q }
        return (d * 10).rounded() / 10
    }
}

/// ملاحظة لاصقة: مربع ملوّن يُكتب عليه.
struct StickyNote: Codable, Identifiable, Equatable {
    var id: String
    var page: String
    var x: CGFloat, y: CGFloat, w: CGFloat, h: CGFloat
    var color: UInt32
    var style = 0
    var collapsed = false
    var text = ""
    /// الاسم على الملاحظة (اختياري).
    var author = ""
    /// الكتابة بالقلم داخل الملاحظة (بنقاط الملاحظة).
    var ink: Data? = nil
}

extension StickyNote {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        page = try c.decode(String.self, forKey: .page)
        x = try c.decode(CGFloat.self, forKey: .x)
        y = try c.decode(CGFloat.self, forKey: .y)
        w = try c.decode(CGFloat.self, forKey: .w)
        h = try c.decode(CGFloat.self, forKey: .h)
        color = try c.decodeIfPresent(UInt32.self, forKey: .color) ?? 0xFFFFE27A
        style = try c.decodeIfPresent(Int.self, forKey: .style) ?? 0
        collapsed = try c.decodeIfPresent(Bool.self, forKey: .collapsed) ?? false
        text = try c.decodeIfPresent(String.self, forKey: .text) ?? ""
        author = try c.decodeIfPresent(String.self, forKey: .author) ?? ""
        ink = try c.decodeIfPresent(Data.self, forKey: .ink)
    }
}

/// عنوان في فهرس المستند.
struct OutlineEntry: Codable, Equatable, Identifiable {
    var id = UUID().uuidString
    var title: String
    var level: Int
    var page: Int
}

/// صفحة في المستند: معرّف ثابت (للحبر والتمييز) ومصدرها.
struct PageInfo: Codable, Equatable {
    var id: String
    /// "pdf" أو "blank:قالب:لون"
    var src: String = "pdf"
}

/// كل ما يُكتب على المستند (يُحفظ بجانب ملف PDF).
struct DocData: Codable {
    var pages: [PageInfo] = []
    var bookmarks: [String] = []
    var marks: [TextMark] = []
    var boxes: [TextBox] = []
    var images: [ImageItem] = []
    var notes: [StickyNote] = []
    var outline: [OutlineEntry] = []
    var map: MindMapData? = nil
    var recordings: [AudioRec] = []
    /// تعديلات المستخدم على الملخص (عناوين، ترتيب، جداول).
    var summaryEdits: SummaryEdits? = nil
    /// ملء الأشكال المغلقة (تحت الكتابة).
    var fills: [ShapeFill] = []
    /// نصوص الكتابة المجمَّلة إلى حبر: تُقرأ في البحث والتقاط النص والملخصات.
    var converted: [ConvertedLine] = []
    /// الأشرطة اللاصقة (Tape.swift).
    var tapes: [Tape] = []
}

extension DocData {
    /// قراءة متسامحة: الحقول الجديدة اختيارية فلا تضيع بيانات الملفات القديمة.
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        pages = try c.decodeIfPresent([PageInfo].self, forKey: .pages) ?? []
        bookmarks = try c.decodeIfPresent([String].self, forKey: .bookmarks) ?? []
        marks = try c.decodeIfPresent([TextMark].self, forKey: .marks) ?? []
        boxes = try c.decodeIfPresent([TextBox].self, forKey: .boxes) ?? []
        images = try c.decodeIfPresent([ImageItem].self, forKey: .images) ?? []
        notes = try c.decodeIfPresent([StickyNote].self, forKey: .notes) ?? []
        outline = try c.decodeIfPresent([OutlineEntry].self, forKey: .outline) ?? []
        map = try c.decodeIfPresent(MindMapData.self, forKey: .map)
        recordings = try c.decodeIfPresent([AudioRec].self, forKey: .recordings) ?? []
        summaryEdits = try c.decodeIfPresent(SummaryEdits.self, forKey: .summaryEdits)
        fills = try c.decodeIfPresent([ShapeFill].self, forKey: .fills) ?? []
        converted = try c.decodeIfPresent([ConvertedLine].self, forKey: .converted) ?? []
        tapes = try c.decodeIfPresent([Tape].self, forKey: .tapes) ?? []
    }
}

/// ملء شكل مغلق: مضلع بنقاط الصفحة، مرتبط بخط إطاره (وقت إنشائه) فيُمسح ويتحرك معه.
struct ShapeFill: Codable, Identifiable, Equatable {
    var id: String
    var page: String
    var pts: [CGPoint]
    var color: UInt32
    var alpha: CGFloat
    /// وقت إنشاء خط الإطار (timeIntervalSinceReferenceDate).
    var key: Double
}

/// سطر كتابة مجمَّل إلى حبر: نصه وكلماته بمواضعها، ومفتاح خطوطه (وقت إنشائها).
struct ConvertedLine: Codable, Identifiable, Equatable {
    var id: String
    var page: String
    var key: Double
    var words: [OcrWord]
    /// خط القاعدة والحجم والامتداد الأفقي (بنقاط الصفحة)، لإكمال السطر لاحقًا.
    var baseline: CGFloat = 0
    var size: CGFloat = 16
    var minX: CGFloat = 0
    var maxX: CGFloat = 0
    var rtl = false
    var font = ""
    /// قراءات أخرى لكل كلمة (بترتيب words)، لتصحيحها بنقرة.
    var alts: [[String]]? = nil
}

/// تسجيل صوتي مرتبط بالمستند.
struct AudioRec: Codable, Identifiable, Equatable {
    var id: String
    var start: Int64
    var durationMs: Int64
    var file: String
}

// ---------- البطاقات ----------

struct SrsState: Codable, Equatable {
    var ease: Double = 2.5
    var interval: Int = 0
    var due: Int64 = 0
    var reps: Int = 0
}

struct Card: Codable, Identifiable, Equatable {
    var id: String
    var front: String
    var back: String
    var folder: String = ""
    var docId: String? = nil
    var source: String = ""
    var starred = false
    var srs = SrsState()
    var createdAt: Int64 = nowMs()
}

// ---------- الخريطة الذهنية ----------

struct MapNodeData: Codable, Identifiable, Equatable {
    var id: String = UUID().uuidString
    var text: String
    var markId: String? = nil
    var collapsed = false
    var children: [MapNodeData] = []

    var count: Int { children.count + children.reduce(0) { $0 + $1.count } }
}

struct MindMapData: Codable, Equatable {
    var title: String
    var branches: [MapNodeData] = []
}

// ---------- أنماط الأقلام المحفوظة ----------

struct PenPreset: Codable, Identifiable, Equatable {
    var id = UUID().uuidString
    var tool: Tool
    var color: UInt32
    var size: Int
}

// ---------- قراءة متسامحة ----------
// الحقول الناقصة (ملف من نسخة أقدم) تأخذ قيمها الافتراضية بدل أن تفشل قراءة الملف كله.

extension KeyedDecodingContainer {
    /// قيمة الحقل، أو d إن كان ناقصًا أو بنوع غير متوقع.
    func opt<T: Decodable>(_ key: Key, _ d: T) -> T { (try? decodeIfPresent(T.self, forKey: key)) ?? d }
}

/// عنصر في قائمة: إن تعذرت قراءته يُتخطى وحده ولا تضيع القائمة.
struct Lossy<T: Decodable>: Decodable {
    let value: T?
    init(from decoder: Decoder) throws { value = try? T(from: decoder) }
}

extension DocEntry {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        name = c.opt(.name, "")
        fileName = c.opt(.fileName, "doc.pdf")
        sizeBytes = c.opt(.sizeBytes, 0)
        pageCount = c.opt(.pageCount, 0)
        addedAt = c.opt(.addedAt, 0)
        lastOpened = c.opt(.lastOpened, 0)
        favorite = c.opt(.favorite, false)
        lastPage = c.opt(.lastPage, 0)
        isNote = c.opt(.isNote, false)
        readMs = c.opt(.readMs, 0)
        folder = c.opt(.folder, "")
        locked = c.opt(.locked, false)
        // أندرويد يحفظ اللون عددًا بإشارة (Int)، فيُقبل الشكلان
        coverColor = (try? c.decodeIfPresent(UInt32.self, forKey: .coverColor)).flatMap { $0 }
            ?? (try? c.decodeIfPresent(Int64.self, forKey: .coverColor)).flatMap { $0 }.map { UInt32(truncatingIfNeeded: $0) } ?? 0
        sticker = c.opt(.sticker, "")
        stickers = c.opt(.stickers, [Lossy<CoverSticker>]()).compactMap { $0.value?.clamped }
        isMap = c.opt(.isMap, false)
        coverStyle = c.opt(.coverStyle, -1)
        coverKind = c.opt(.coverKind, 0)
        coverImage = c.opt(.coverImage, "")
        coverFlags = c.opt(.coverFlags, 7)
        coverPage = c.opt(.coverPage, 0)
        paper = c.opt(.paper, "")
    }
}

extension OutlineEntry {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = c.opt(.id, UUID().uuidString)
        title = c.opt(.title, "")
        level = c.opt(.level, 0)
        page = c.opt(.page, 0)
    }
}

extension PageInfo {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        src = c.opt(.src, "pdf")
    }
}

extension ConvertedLine {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        page = try c.decode(String.self, forKey: .page)
        key = try c.decode(Double.self, forKey: .key)
        words = c.opt(.words, [])
        baseline = c.opt(.baseline, 0)
        size = c.opt(.size, 16)
        minX = c.opt(.minX, 0)
        maxX = c.opt(.maxX, 0)
        rtl = c.opt(.rtl, false)
        font = c.opt(.font, "")
        alts = try? c.decodeIfPresent([[String]].self, forKey: .alts)
    }
}

extension SrsState {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        ease = c.opt(.ease, 2.5)
        interval = c.opt(.interval, 0)
        due = c.opt(.due, 0)
        reps = c.opt(.reps, 0)
    }
}

extension Card {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        front = c.opt(.front, "")
        back = c.opt(.back, "")
        folder = c.opt(.folder, "")
        docId = try? c.decodeIfPresent(String.self, forKey: .docId)
        source = c.opt(.source, "")
        starred = c.opt(.starred, false)
        srs = c.opt(.srs, SrsState())
        createdAt = c.opt(.createdAt, nowMs())
    }
}

extension MapNodeData {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = c.opt(.id, UUID().uuidString)
        text = c.opt(.text, "")
        markId = try? c.decodeIfPresent(String.self, forKey: .markId)
        collapsed = c.opt(.collapsed, false)
        children = c.opt(.children, [])
    }
}

extension MindMapData {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        title = c.opt(.title, "")
        branches = c.opt(.branches, [])
    }
}

extension PenPreset {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = c.opt(.id, UUID().uuidString)
        tool = c.opt(.tool, Tool.fountain)
        color = c.opt(.color, 0xFF000000)
        size = c.opt(.size, 2)
    }
}

// ---------- المجلدات: حقل folder = «المادة» أو «المادة/مجلد/مجلد…» بلا حد للعمق (كما في أندرويد) ----------

/// المادة (المستوى الأعلى) من مسار المجلد («PH343/Practical/Week 1» ← «PH343»).
func subjectOf(_ folder: String) -> String {
    folder.firstIndex(of: "/").map { String(folder[..<$0]) } ?? folder
}

/// اسم المجلد الأخير في المسار، أو "" إن كان المسار مادة.
func sectionOf(_ folder: String) -> String {
    folder.lastIndex(of: "/").map { String(folder[folder.index(after: $0)...]) } ?? ""
}

/// المجلد الأب، أو "" إن كان المسار مادة.
func parentOf(_ folder: String) -> String {
    folder.lastIndex(of: "/").map { String(folder[..<$0]) } ?? ""
}

/// اسم المجلد نفسه (آخر جزء من المسار).
func leafOf(_ folder: String) -> String {
    folder.lastIndex(of: "/").map { String(folder[folder.index(after: $0)...]) } ?? folder
}

/// عمق المجلد: 0 للمادة، 1 لما بداخلها، وهكذا.
func depthOf(_ folder: String) -> Int { folder.reduce(0) { $1 == "/" ? $0 + 1 : $0 } }

/// هل المستند (مجلده docFolder) داخل target؟ كل مجلد يشمل كل ما تحته.
func inFolder(_ docFolder: String, _ target: String) -> Bool {
    docFolder == target || docFolder.hasPrefix(target + "/")
}

/// اسم يُعرض للمستخدم: «PH343 › Practical › Week 1».
func folderLabel(_ folder: String) -> String { folder.replacingOccurrences(of: "/", with: " › ") }

/// مدة مؤقت الدراسة: دقائق الدراسة ثم دقائق الراحة.
struct PomoPreset: Equatable, Hashable {
    var study: Int
    var rest: Int
}
