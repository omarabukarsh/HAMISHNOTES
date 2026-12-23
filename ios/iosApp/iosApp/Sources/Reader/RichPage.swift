import Foundation

/// القراءة المحسّنة لصفحة: كلماتها مع معرفة السطر والجزء (عنوان، فقرة، بند، جدول، معادلة) والأسهم بين النصوص.
/// تُستعمل للملخصات فقط؛ البحث والنسخ والتحديد تبقى على القراءة العادية كما هي.
/// الإحداثيات بنفس نظام OcrWord (نسبةً لعرض الصفحة).
struct RichWord: Codable, Equatable {
    var text: String
    var l: CGFloat, t: CGFloat, r: CGFloat, b: CGFloat
    var line: Int
    var block: Int
    /// موضع الكلمة في الجدول؛ -1 = ليست في جدول. العمود 0 هو أول عمود في اتجاه القراءة.
    var row = -1
    var col = -1
    /// معادلة كاملة ككلمة واحدة.
    var formula = false
    /// رقم لم تتفق عليه القراءات: يحتاج نظرة من المستخدم.
    var doubt = false

    var cx: CGFloat { (l + r) / 2 }
    var cy: CGFloat { (t + b) / 2 }
}

/// P فقرة، H عنوان، L بند قائمة، T جدول، F معادلة في سطر وحدها. الترتيب في القائمة هو ترتيب القراءة.
enum RichKind: String, Codable { case P, H, L, T, F }

/// سهم من نص (أرقام أسطره) إلى نص.
struct RichLink: Codable, Equatable {
    var from: [Int]
    var to: [Int]
    var both = false
}

struct RichPage: Codable, Equatable {
    /// يتغير عند تحسين القارئ نفسه، فتُعاد قراءة ما حُفظ بنسخة أقدم.
    static let reader = 1

    var words: [RichWord]
    var blocks: [RichKind]
    var links: [RichLink] = []
    var version = RichPage.reader

    /// بصمة القراءة: تتغير إن تغيّر تقسيم الصفحة.
    var print: Int {
        var h: Int32 = 0
        for k in blocks { h = h &* 31 &+ Int32(k.rawValue.utf16.first!) }
        return Int(h) + words.count * 31
    }
}
