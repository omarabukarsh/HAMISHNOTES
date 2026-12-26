import Foundation

/// رقم مشكوك فيه: موضعه من نص الجزء (وفي الجدول من نص الخلية) بوحدات UTF-16، وترتيبه بين أرقام تمييزه المشكوك فيها.
struct Doubt: Equatable {
    var at: Int
    var len: Int
    var mark: String
    var n: Int
    var row = -1
    var col = -1
    var range: NSRange { NSRange(location: at, length: len) }
}

/// text نص، item بند قائمة، label عنوان صغير يسبق شرحه، tag شارة مثل «HY».
enum SStyle { case text, item, label, tag }

/// level: 1 عنوان، 2 عنوان فرعي.
struct SHeading {
    var text: String
    var marks: [TextMark]
    var key = ""
    var level = 1
    var doubts: [Doubt] = []
}

/// فقرة؛ emphasis = أجزاء تظهر بخط عريض وتظليل (نص ظُلّل مرتين).
/// marker = علامة البند (• أو 1. أو ←) ولا يحتويها text، و level مستواه.
struct SPara {
    var text: String
    var emphasis: [String]
    var marks: [TextMark]
    var key = ""
    var style = SStyle.text
    var level = 0
    var marker = ""
    var doubts: [Doubt] = []
    /// النص كما يُنسخ: بعلامته ومستواه.
    var full: String { String(repeating: "    ", count: level) + (marker.isEmpty ? "" : marker + " ") + text }
}

/// header = الصف الأول عناوين أعمدة. tidy = «مرتّب»: نقاط الخلية كل واحدة في سطر، والعمود الأول عريض.
struct STable {
    var rows: [[String]]
    var marks: [TextMark]
    var key = ""
    var header = true
    var tidy = false
    var doubts: [Doubt] = []
}

/// صورة قُصت من الصفحة. width = ما أخذته من عرض الصفحة (0..1).
struct SImage {
    var file: String
    var aspect: CGFloat
    var width: CGFloat
    var free: Bool
    var marks: [TextMark]
    var key = ""
}

/// جزء من الملخص (دون أسماء الصفحات). يستخدمه درج «ملخصات» وتصدير PDF معًا فيظهر بنفس الشكل في الاثنين.
enum SBlock {
    case heading(SHeading)
    case para(SPara)
    case table(STable)
    case image(SImage)

    var key: String {
        switch self {
        case .heading(let b): return b.key
        case .para(let b): return b.key
        case .table(let b): return b.key
        case .image(let b): return b.key
        }
    }

    /// التمييزات التي جاء منها هذا الجزء (للانتقال إلى موضعها).
    var marks: [TextMark] {
        switch self {
        case .heading(let b): return b.marks
        case .para(let b): return b.marks
        case .table(let b): return b.marks
        case .image(let b): return b.marks
        }
    }

    var para: SPara? { if case .para(let p) = self { return p } else { return nil } }
    var heading: SHeading? { if case .heading(let p) = self { return p } else { return nil } }
    var table: STable? { if case .table(let p) = self { return p } else { return nil } }
    var image: SImage? { if case .image(let p) = self { return p } else { return nil } }

    /// نصه كما يُنسخ.
    var plain: String {
        switch self {
        case .heading(let b): return b.text
        case .para(let b): return b.full
        case .table(let b): return b.rows.map { $0.joined(separator: " | ") }.joined(separator: "\n")
        case .image: return L("[صورة]", "[Image]")
        }
    }
}

/// سطر داخل خلية جدول.
struct CellLine: Equatable { var marker: String; var text: String; var tag: Bool }
