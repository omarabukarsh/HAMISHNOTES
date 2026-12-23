import Foundation

/// مستطيل بإحداثيات نسبية لعرض الصفحة (مثل أندرويد).
struct MarkRect: Codable, Equatable {
    var l: CGFloat, t: CGFloat, r: CGFloat, b: CGFloat
    init(l: CGFloat, t: CGFloat, r: CGFloat, b: CGFloat) { self.l = l; self.t = t; self.r = r; self.b = b }
    /// المستطيل بنقاط صفحة عرضها w.
    func scaled(_ w: CGFloat) -> CGRect { CGRect(x: l * w, y: t * w, width: (r - l) * w, height: (b - t) * w) }
}

/// تمييز ملتقط على النص: يظهر في درج «ملخصات» (نفس نموذج أندرويد).
struct TextMark: Codable, Identifiable, Equatable {
    var id: String
    var page: String          // معرّف الصفحة
    var rects: [MarkRect]
    var color: UInt32
    var text: String
    var createdAt: Int64
    /// 1 عادي، 2 مهم (ظُلّل مرتين).
    var level = 1
    var inSummary = true
    /// تمييز حر (رسم بالهايلايتر دون نص) لا يدخل الملخص.
    var free = false
    /// أجزاء ظُلّلت مرة ثانية؛ تظهر بخط عريض في الملخص.
    var emphasis: [String] = []
    /// مستطيلات الأجزاء المظللة مرة ثانية (تظليل أقوى على الصفحة).
    var strongRects: [MarkRect] = []
    /// صورة مقصوصة من الصفحة بدل النص (rects فارغة: لا يُرسم شيء على الصفحة).
    var image: MarkImage? = nil
    /// من أين جاءت فقرات النص في القراءة المحسّنة (nil = غير معروف).
    var source: MarkSource? = nil

    /// موضع البداية على الصفحة (لترتيب الملخص والانتقال إليه).
    var top: CGFloat { image?.box.t ?? rects.map { $0.t }.min() ?? 0 }
    var left: CGFloat { image?.box.l ?? rects.map { $0.l }.min() ?? 0 }

    init(id: String, page: String, rects: [MarkRect], color: UInt32, text: String, createdAt: Int64,
         level: Int = 1, inSummary: Bool = true, free: Bool = false, emphasis: [String] = [], strongRects: [MarkRect] = [],
         image: MarkImage? = nil, source: MarkSource? = nil) {
        self.id = id; self.page = page; self.rects = rects; self.color = color; self.text = text; self.createdAt = createdAt
        self.level = level; self.inSummary = inSummary; self.free = free; self.emphasis = emphasis; self.strongRects = strongRects
        self.image = image; self.source = source
    }

    init(from d: Decoder) throws {
        let c = try d.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        page = try c.decode(String.self, forKey: .page)
        rects = try c.decode([MarkRect].self, forKey: .rects)
        color = try c.decode(UInt32.self, forKey: .color)
        text = try c.decode(String.self, forKey: .text)
        createdAt = try c.decode(Int64.self, forKey: .createdAt)
        level = try c.decodeIfPresent(Int.self, forKey: .level) ?? 1
        inSummary = try c.decodeIfPresent(Bool.self, forKey: .inSummary) ?? true
        free = try c.decodeIfPresent(Bool.self, forKey: .free) ?? false
        emphasis = try c.decodeIfPresent([String].self, forKey: .emphasis) ?? []
        strongRects = try c.decodeIfPresent([MarkRect].self, forKey: .strongRects) ?? []
        image = try? c.decodeIfPresent(MarkImage.self, forKey: .image)
        source = try? c.decodeIfPresent(MarkSource.self, forKey: .source)
    }
}

/// موضع فقرة من نص التمييز في صفحتها: جزؤها (block)، وأول كلمة وآخر كلمة مظللة منه (في الجدول: الصفوف)، وعدد كلماته كلها.
/// kind نوع الجزء (RichKind، أو A لأسهم المخطط)، و edge = في رأس الصفحة أو تذييلها.
struct MarkPart: Codable, Equatable {
    var block: Int
    var from: Int
    var to: Int
    var size: Int
    var kind: String
    var edge = false

    /// بدأ التظليل بعد بداية الجزء.
    var cut: Bool { from > 0 }
    var ended: Bool { to >= size - 1 }
}

/// parts فقرة بفقرة كما في النص؛ page بصمة القراءة التي أُخذت منها (لا تُقارن مواضع من قراءتين مختلفتين).
struct MarkSource: Codable, Equatable {
    var page: Int
    var parts: [MarkPart]
}

extension MarkSource {
    /// كما يُكتب في ملف أندرويد.
    var ints: [Int] {
        [page] + parts.flatMap { p -> [Int] in [p.block, p.from, p.to, p.size, Int(p.kind.unicodeScalars.first?.value ?? 80), p.edge ? 1 : 0] }
    }

    init?(_ a: [Int]) {
        guard a.count % 6 == 1 else { return nil }
        page = a[0]
        parts = stride(from: 1, to: a.count, by: 6).map { i in
            let kind = Unicode.Scalar(UInt32(clamping: a[i + 4])).map { String($0) } ?? "P"
            return MarkPart(block: a[i], from: a[i + 1], to: a[i + 2], size: a[i + 3], kind: kind, edge: a[i + 5] == 1)
        }
    }
}

/// صورة في الملخص: اسم ملفها في صور المستند، وموضعها من الصفحة، ونسبة العرض إلى الارتفاع.
/// free = شكل حر (بلا إطار). بعد حذف صفحتها تبقى في الملخص مكانها (box.t ≥ gone).
struct MarkImage: Codable, Equatable {
    static let goneTop: CGFloat = 100
    var file: String
    var box: MarkRect
    var aspect: CGFloat
    var free: Bool
    var gone: Bool { box.t >= MarkImage.goneTop }
}
