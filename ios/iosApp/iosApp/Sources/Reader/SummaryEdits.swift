import Foundation

// تعديلات المستخدم على الملخص، تُحفظ مع المستند.

/// جدول من صنع المستخدم أو جدول عدّله.
struct TableGroup: Codable, Equatable {
    var id: String
    var keys: [String]
    var oneRow = false
    var cols = 0
    var rows: [[String]]? = nil
    var header = true
}

/// تعديلات المستخدم على الملخص فوق الترتيب التلقائي.
struct SummaryEdits: Codable, Equatable {
    var order: [String] = []
    var kinds: [String: String] = [:]
    var tables: [TableGroup] = []
    /// الخريطة الذهنية كما وضعها المستخدم (nil = لم تُبنَ بعد).
    var map: MapEdits? = nil

    var isEmpty: Bool { order.isEmpty && kinds.isEmpty && tables.isEmpty && (map?.isEmpty ?? true) }
}

extension TableGroup {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        keys = c.opt(.keys, [])
        oneRow = c.opt(.oneRow, false)
        cols = c.opt(.cols, 0)
        rows = try? c.decodeIfPresent([[String]].self, forKey: .rows)
        header = c.opt(.header, true)
    }
}

extension SummaryEdits {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        order = c.opt(.order, [])
        kinds = c.opt(.kinds, [:])
        tables = c.opt(.tables, [])
        map = try? c.decodeIfPresent(MapEdits.self, forKey: .map)
    }
}
