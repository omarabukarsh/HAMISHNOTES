import Foundation
import UIKit
import CoreGraphics
import ImageIO

/// محوّل عروض باوربوينت القديمة (‎.ppt، صيغة 97–2003 الثنائية) إلى PDF، بلا مكتبات خارجية (نقل لمحوّل أندرويد).
///
/// الملف «مستند مركّب» (Compound File) فيه مجاري: «PowerPoint Document» (السجلات)، و«Pictures» (الصور)،
/// و«Current User» (موضع آخر حفظ). نقرأ دليل الحفظ (persist directory) للوصول إلى المستند والشرائح والقوالب،
/// ثم نرسم أشكال OfficeArt ونصوصها بأدوات محوّل pptx نفسها (الأشكال الجاهزة والخطوط).
///
/// المواصفات: [MS-CFB] و[MS-PPT] و[MS-ODRAW]. غير المدعوم: صور WMF/EMF، والحركات والصوت.
enum PptConverter {
    /// وحدات «الماستر»: 576 في البوصة ← نقاط.
    static let MU: CGFloat = 8
    static let EMU: CGFloat = 12700

    static func isConvertible(_ url: URL) -> Bool {
        ["ppt", "pps", "pot"].contains(url.pathExtension.lowercased())
    }

    static func isPpt(_ url: URL) -> Bool {
        guard let h = try? FileHandle(forReadingFrom: url) else { return false }
        defer { try? h.close() }
        let b = (try? h.read(upToCount: 8)) ?? Data()
        return [UInt8](b) == [0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1]
    }

    /// يحوّل الملف كاملًا إلى PDF. يعيد عدد الصفحات.
    @discardableResult
    static func convert(_ input: URL, to output: URL, progress: ((Int, Int) -> Void)? = nil) throws -> Int {
        OfficeFonts.register()
        let deck = try PptDeck.open(input)
        let bounds = CGRect(x: 0, y: 0, width: max(1, deck.width.rounded()), height: max(1, deck.height.rounded()))
        let fmt = UIGraphicsPDFRendererFormat()
        fmt.documentInfo = [kCGPDFContextCreator as String: "Special notebook"]
        var n = 0
        try UIGraphicsPDFRenderer(bounds: bounds, format: fmt).writePDF(to: output) { pdf in
            for i in 0..<deck.slides.count {
                progress?(i, deck.slides.count)
                if deck.slides[i].hidden { continue }
                pdf.beginPage()
                autoreleasepool { PptRenderer(deck, pdf.cgContext).renderSlide(i) }
                n += 1
                deck.imgCache.removeAll()
            }
        }
        if n == 0 { try? FileManager.default.removeItem(at: output); throw PptxConverter.Failure.noSlides }
        return n
    }

    /// صورة لشريحة واحدة (للمعاينة والاختبار).
    static func renderImage(_ input: URL, index: Int, scale: CGFloat) throws -> UIImage {
        OfficeFonts.register()
        let deck = try PptDeck.open(input)
        let fmt = UIGraphicsImageRendererFormat()
        fmt.scale = scale
        return UIGraphicsImageRenderer(size: CGSize(width: deck.width, height: deck.height), format: fmt).image { c in
            PptRenderer(deck, c.cgContext).renderSlide(index)
        }
    }
}

// ================================================================== قراءة البايتات

private func rdU16(_ b: [UInt8], _ o: Int) -> Int {
    guard o >= 0, o + 1 < b.count else { return 0 }
    return Int(b[o]) | Int(b[o + 1]) << 8
}

private func rdS16(_ b: [UInt8], _ o: Int) -> Int { Int(Int16(truncatingIfNeeded: rdU16(b, o))) }

private func rdI32(_ b: [UInt8], _ o: Int) -> Int {
    guard o >= 0, o + 3 < b.count else { return 0 }
    let v = UInt32(b[o]) | UInt32(b[o + 1]) << 8 | UInt32(b[o + 2]) << 16 | UInt32(b[o + 3]) << 24
    return Int(Int32(bitPattern: v))
}

private func utf16le(_ b: [UInt8], _ from: Int, _ len: Int) -> [UInt16] {
    var out: [UInt16] = []
    out.reserveCapacity(len / 2)
    var o = from
    let end = min(b.count, from + len)
    while o + 1 < end { out.append(UInt16(b[o]) | UInt16(b[o + 1]) << 8); o += 2 }
    return out
}

private func latin1(_ b: [UInt8], _ from: Int, _ len: Int) -> [UInt16] {
    let end = min(b.count, from + len)
    guard from < end else { return [] }
    return b[from..<end].map { UInt16($0) }
}

private func str(_ u: [UInt16]) -> String { String(decoding: u, as: UTF16.self) }

// ================================================================== المستند المركّب (CFB)

final class PptCfb {
    private let data: [UInt8]
    let sectorSize: Int
    private var fat: [Int] = []
    private var miniFat: [Int] = []
    private var miniStream: [Int] = []
    private let cutoff: Int
    private(set) var entries: [(String, Int, Int)] = []   // الاسم، أول قطاع، الحجم

    init(_ url: URL) throws {
        data = [UInt8](try Data(contentsOf: url, options: .mappedIfSafe))
        guard data.count >= 512 else { throw PptxConverter.Failure.notPresentation }
        let h = Array(data[0..<512])
        guard h[0] == 0xD0, h[1] == 0xCF, h[2] == 0x11, h[3] == 0xE0 else { throw PptxConverter.Failure.notPresentation }
        let shift = rdU16(h, 0x1E)
        guard shift >= 7, shift <= 16 else { throw PptxConverter.Failure.notPresentation }
        sectorSize = 1 << shift
        let nFat = rdI32(h, 0x2C)
        let firstDir = rdI32(h, 0x30)
        let c = rdI32(h, 0x38)
        cutoff = c <= 0 ? 4096 : c
        let firstMiniFat = rdI32(h, 0x3C)
        var difat = rdI32(h, 0x44)
        var fatSectors: [Int] = []
        for i in 0..<109 { let s = rdI32(h, 0x4C + i * 4); if s >= 0 { fatSectors.append(s) } }
        var guardN = 0
        while difat >= 0 && fatSectors.count < nFat && guardN < 10_000 {
            guardN += 1
            let d = sector(difat)
            let per = sectorSize / 4 - 1
            for i in 0..<per { let s = rdI32(d, i * 4); if s >= 0 { fatSectors.append(s) } }
            difat = rdI32(d, per * 4)
        }
        let perSector = sectorSize / 4
        fat = [Int](repeating: -1, count: fatSectors.count * perSector)
        for (k, s) in fatSectors.enumerated() {
            let d = sector(s)
            for i in 0..<perSector { fat[k * perSector + i] = rdI32(d, i * 4) }
        }
        let dir = readChain(firstDir, -1)
        var root: (Int, Int)? = nil
        for off in 0..<(dir.count / 128) {
            let o = off * 128
            let nameLen = rdU16(dir, o + 64)
            let type = Int(dir[o + 66])
            if type == 0 || nameLen < 2 { continue }
            let name = str(utf16le(dir, o, min(64, nameLen - 2)))
            let start = rdI32(dir, o + 116)
            let size = Int(UInt32(bitPattern: Int32(truncatingIfNeeded: rdI32(dir, o + 120))))
            if type == 5 { root = (start, size) } else if type == 2 { entries.append((name, start, size)) }
        }
        if firstMiniFat >= 0 {
            let b = readChain(firstMiniFat, -1)
            miniFat = (0..<(b.count / 4)).map { rdI32(b, $0 * 4) }
        }
        if let r = root { miniStream = chain(r.0) }
    }

    private func sector(_ s: Int) -> [UInt8] {
        let off = (s + 1) * sectorSize
        guard off >= 0, off < data.count else { return [UInt8](repeating: 0, count: sectorSize) }
        let end = min(data.count, off + sectorSize)
        var b = Array(data[off..<end])
        if b.count < sectorSize { b += [UInt8](repeating: 0, count: sectorSize - b.count) }
        return b
    }

    private func chain(_ start: Int) -> [Int] {
        var out: [Int] = []
        var s = start
        while s >= 0 && s < fat.count && out.count < fat.count { out.append(s); s = fat[s] }
        return out
    }

    private func readChain(_ start: Int, _ size: Int) -> [UInt8] {
        let c = chain(start)
        let total = size >= 0 ? size : c.count * sectorSize
        var out: [UInt8] = []
        out.reserveCapacity(total)
        for s in c {
            if out.count >= total { break }
            let d = sector(s)
            out += d.prefix(min(sectorSize, total - out.count))
        }
        if out.count < total { out += [UInt8](repeating: 0, count: total - out.count) }
        return out
    }

    func read(_ name: String) -> [UInt8]? {
        guard let e = entries.first(where: { $0.0.lowercased() == name.lowercased() }) else { return nil }
        let size = e.2
        if size >= cutoff { return readChain(e.1, size) }
        // من المجرى الصغير
        var out: [UInt8] = []
        out.reserveCapacity(size)
        var s = e.1
        var guardN = 0
        while s >= 0 && out.count < size && guardN < miniFat.count + 1 {
            guardN += 1
            let abs = s * 64
            let sec = abs / sectorSize
            if sec >= miniStream.count { break }
            let off = (miniStream[sec] + 1) * sectorSize + abs % sectorSize
            let n = min(64, size - out.count)
            guard off >= 0, off + n <= data.count else { break }
            out += data[off..<(off + n)]
            s = s < miniFat.count ? miniFat[s] : -2
        }
        return out
    }
}

// ================================================================== السجلات

struct PptRec {
    let b: [UInt8]
    let type: Int
    let ver: Int
    let inst: Int
    let start: Int
    let len: Int

    var end: Int { start + len }
    var isContainer: Bool { ver == 0xF }
    func kids() -> [PptRec] { isContainer ? PptRec.parse(b, start, end) : [] }
    func kid(_ t: Int) -> PptRec? { kids().first { $0.type == t } }
    func kidsOf(_ t: Int) -> [PptRec] { kids().filter { $0.type == t } }
    func u16(_ o: Int) -> Int { rdU16(b, start + o) }
    func s16(_ o: Int) -> Int { rdS16(b, start + o) }
    func i32(_ o: Int) -> Int { rdI32(b, start + o) }
    func bytes() -> [UInt8] { start < min(end, b.count) ? Array(b[start..<min(end, b.count)]) : [] }

    static func at(_ b: [UInt8], _ off: Int) -> PptRec? {
        guard off >= 0, off + 8 <= b.count else { return nil }
        let vi = rdU16(b, off)
        let len = rdI32(b, off + 4)
        guard len >= 0, off + 8 + len <= b.count else { return nil }
        return PptRec(b: b, type: rdU16(b, off + 2), ver: vi & 0xF, inst: vi >> 4, start: off + 8, len: len)
    }

    static func parse(_ b: [UInt8], _ from: Int, _ to: Int) -> [PptRec] {
        var out: [PptRec] = []
        var o = from
        while o + 8 <= to {
            guard let r = at(b, o), r.end <= to else { break }
            out.append(r)
            o = r.end
        }
        return out
    }
}


// أنواع السجلات المستعملة
private let RT_DOCUMENT = 0x03E8
private let RT_DOCUMENT_ATOM = 0x03E9
private let RT_SLIDE = 0x03EE
private let RT_SLIDE_ATOM = 0x03EF
private let RT_SLIDE_SHOW_INFO = 0x03F9
private let RT_MAIN_MASTER = 0x03F8
private let RT_ENVIRONMENT = 0x03F2
private let RT_DRAWING_GROUP = 0x040B
private let RT_DRAWING = 0x040C
private let RT_SLW_TEXT = 0x0FF0
private let RT_SLIDE_PERSIST = 0x03F3
private let RT_TEXT_HEADER = 0x0F9F
private let RT_TEXT_CHARS = 0x0FA0
private let RT_TEXT_BYTES = 0x0FA8
private let RT_STYLE_TEXT = 0x0FA1
private let RT_TEXT_RULER = 0x0FA6
private let RT_OUTLINE_REF = 0x0F9E
private let RT_SLIDE_NUMBER = 0x0FD8
private let RT_MASTER_STYLE = 0x0FA3
private let RT_COLOR_SCHEME = 0x07F0
private let RT_FONT_COLLECTION = 0x07D5
private let RT_FONT_ENTITY = 0x0FB7
private let RT_PLACEHOLDER = 0x0BC3
private let RT_USER_EDIT = 0x0FF5
private let RT_PERSIST_DIR = 0x1772

private let F_DGG = 0xF000
private let F_BSTORE = 0xF001
private let F_DG = 0xF002
private let F_SPGR = 0xF003
private let F_SP = 0xF004
private let F_BSE = 0xF007
private let F_FSPGR = 0xF009
private let F_FSP = 0xF00A
private let F_OPT = 0xF00B
private let F_TEXTBOX = 0xF00D
private let F_CHILD_ANCHOR = 0xF00F
private let F_CLIENT_ANCHOR = 0xF010
private let F_CLIENT_DATA = 0xF011
private let F_TERT_OPT = 0xF122

// ================================================================== العرض المقروء

struct PptTextBlock {
    let type: Int
    let text: [UInt16]
    let style: [UInt8]?
    var ruler: [UInt8]? = nil
    var pp9: [UInt8]? = nil
}

final class PptSheet {
    let rec: PptRec
    let texts: [PptTextBlock]
    var parent: PptSheet? = nil
    let atom: PptRec?
    let dg: PptRec?
    let hidden: Bool

    init(_ rec: PptRec, _ texts: [PptTextBlock]) {
        self.rec = rec
        self.texts = texts
        atom = rec.kid(RT_SLIDE_ATOM)
        dg = rec.kid(RT_DRAWING)?.kid(F_DG)
        hidden = rec.kid(RT_SLIDE_SHOW_INFO).map { ($0.u16(10) & 0x4) != 0 } ?? false
    }

    var flags: Int { atom?.u16(20) ?? 0 }
    var masterId: Int { atom?.i32(12) ?? 0 }
    var followObjects: Bool { flags & 0x1 != 0 }
    var followScheme: Bool { flags & 0x2 != 0 }
    var followBackground: Bool { flags & 0x4 != 0 }
    var isMain: Bool { rec.type == RT_MAIN_MASTER }
}

final class PptDeck {
    let doc: [UInt8]
    let pictures: [UInt8]?
    let width: CGFloat
    let height: CGFloat
    let fonts: [String]
    let blips: [PptRec]
    let defaultStyle: PptRec?
    /// رقم أول شريحة كما في إعدادات العرض.
    let firstNumber: Int
    var slides: [PptSheet] = []
    var masters: [Int: PptSheet] = [:]
    var imgCache: [Int: CGImage?] = [:]

    private init(doc: [UInt8], pictures: [UInt8]?, width: CGFloat, height: CGFloat, fonts: [String], blips: [PptRec], defaultStyle: PptRec?, firstNumber: Int) {
        self.doc = doc
        self.pictures = pictures
        self.width = width
        self.height = height
        self.fonts = fonts
        self.blips = blips
        self.defaultStyle = defaultStyle
        self.firstNumber = firstNumber
    }

    static func open(_ url: URL) throws -> PptDeck {
        let cfb = try PptCfb(url)
        guard let doc = cfb.read("PowerPoint Document") else { throw PptxConverter.Failure.notPresentation }
        let pics = cfb.read("Pictures")
        // دليل الحفظ: نبدأ من آخر تعديل ونمشي للأقدم، والأحدث يغلب
        var persist: [Int: Int] = [:]
        var editOff = -1
        if let cu = cfb.read("Current User"), let r = PptRec.at(cu, 0) { editOff = rdI32(cu, r.start + 8) }
        if PptRec.at(doc, editOff)?.type != RT_USER_EDIT {
            editOff = -1
            for r in PptRec.parse(doc, 0, doc.count) where r.type == RT_USER_EDIT { editOff = r.start - 8 }
        }
        var docRef = -1
        var guardN = 0
        while editOff >= 0 && guardN < 1000 {
            guardN += 1
            guard let ue = PptRec.at(doc, editOff), ue.type == RT_USER_EDIT else { break }
            if docRef < 0 { docRef = ue.i32(16) }
            if let pd = PptRec.at(doc, ue.i32(12)), pd.type == RT_PERSIST_DIR {
                var o = 0
                while o + 4 <= pd.len {
                    let e = pd.i32(o); o += 4
                    let id = e & 0xFFFFF, n = (e >> 20) & 0xFFF
                    for k in 0..<n {
                        if o + 4 > pd.len { break }
                        if persist[id + k] == nil { persist[id + k] = pd.i32(o) }
                        o += 4
                    }
                }
            }
            let last = ue.i32(8)
            if last <= 0 || last == editOff { break }
            editOff = last
        }
        let docRec0 = persist[docRef].flatMap { PptRec.at(doc, $0) }.flatMap { $0.type == RT_DOCUMENT ? $0 : nil }
        guard let docRec = docRec0 ?? PptRec.parse(doc, 0, doc.count).last(where: { $0.type == RT_DOCUMENT }) else {
            throw PptxConverter.Failure.notPresentation
        }
        let atom = docRec.kid(RT_DOCUMENT_ATOM)
        let w = CGFloat(atom?.i32(0) ?? 5760) / PptConverter.MU
        let h = CGFloat(atom?.i32(4) ?? 4320) / PptConverter.MU
        let env = docRec.kid(RT_ENVIRONMENT)
        let fonts: [String] = env?.kid(RT_FONT_COLLECTION)?.kidsOf(RT_FONT_ENTITY).map { fe in
            let raw = str(utf16le(fe.b, fe.start, min(64, fe.len)))
            return raw.components(separatedBy: "\u{0}").first ?? raw
        } ?? []
        let dgg = docRec.kid(RT_DRAWING_GROUP)?.kid(F_DGG)
        let blips = dgg?.kid(F_BSTORE)?.kidsOf(F_BSE) ?? []
        var firstNumber = 1
        if let a = atom, a.len >= 34 { firstNumber = a.u16(32) }
        let deck = PptDeck(doc: doc, pictures: pics, width: w, height: h, fonts: fonts, blips: blips,
                           defaultStyle: env?.kidsOf(RT_MASTER_STYLE).first, firstNumber: firstNumber)

        func sheetFor(_ ref: Int, _ texts: [PptTextBlock]) -> PptSheet? {
            guard let off = persist[ref], let r = PptRec.at(doc, off), r.type == RT_SLIDE || r.type == RT_MAIN_MASTER else { return nil }
            return PptSheet(r, texts)
        }

        // القوالب (instance 1) ثم الشرائح (instance 0)
        for lst in docRec.kidsOf(RT_SLW_TEXT) {
            var groups: [(PptRec, [PptTextBlock])] = []
            var curType = -1
            var curText: [UInt16]? = nil
            var curStyle: [UInt8]? = nil
            var curRuler: [UInt8]? = nil
            func flush() {
                if let t = curText, !groups.isEmpty { groups[groups.count - 1].1.append(PptTextBlock(type: curType, text: t, style: curStyle, ruler: curRuler)) }
                curText = nil; curStyle = nil; curRuler = nil
            }
            for r in lst.kids() {
                switch r.type {
                case RT_SLIDE_PERSIST: flush(); groups.append((r, []))
                case RT_TEXT_HEADER: flush(); curType = r.i32(0)
                case RT_TEXT_CHARS: curText = utf16le(r.b, r.start, r.len)
                case RT_TEXT_BYTES: curText = latin1(r.b, r.start, r.len)
                case RT_STYLE_TEXT: curStyle = r.bytes()
                case RT_TEXT_RULER: curRuler = r.bytes()
                default: break
                }
            }
            flush()
            for (sp, texts) in groups {
                guard let sh = sheetFor(sp.i32(0), texts) else { continue }
                if lst.inst == 1 { deck.masters[sp.i32(12)] = sh } else if lst.inst == 0 { deck.slides.append(sh) }
            }
        }
        // ربط كل شريحة بقالبها (وقالب العنوان بقالبه الرئيسي)
        func link(_ s: PptSheet) { if s.parent == nil && !s.isMain { s.parent = deck.masters[s.masterId] } }
        deck.masters.values.forEach(link)
        deck.slides.forEach(link)
        if deck.slides.isEmpty { throw PptxConverter.Failure.noSlides }
        return deck
    }
}

// ================================================================== خصائص الأشكال (FOPT)

private let ARRAY_PROPS: Set<Int> = [0x0145, 0x0146, 0x0151, 0x0152, 0x0155, 0x0156, 0x0157, 0x0197, 0x01CF]

private func parseOpt(_ r: PptRec) -> ([Int: Int], [Int: [UInt8]]) {
    var simple: [Int: Int] = [:]
    var complex: [Int: [UInt8]] = [:]
    let n = r.inst
    var data = r.start + n * 6
    for i in 0..<n {
        let o = r.start + i * 6
        if o + 6 > r.end { break }
        let id = rdU16(r.b, o)
        let pid = id & 0x3FFF
        let v = rdI32(r.b, o + 2)
        simple[pid] = v
        if id & 0x8000 != 0 && v > 0 {
            var len = v
            // بعض البرامج (مثل LibreOffice) تحفظ طول المصفوفة دون ترويستها ذات الستة بايت
            if ARRAY_PROPS.contains(pid) && data + 6 <= r.end {
                let cnt = rdU16(r.b, data)
                var es = rdU16(r.b, data + 4)
                if es == 0xFFF0 { es = 4 }
                if cnt * es == v && data + v + 6 <= r.end { len = v + 6 }
            }
            if data + len <= r.end { complex[pid] = Array(r.b[data..<(data + len)]) }
            data += len
        }
    }
    return (simple, complex)
}

/// خصائص الشكل بعد الدمج.
private struct Props {
    let v: [Int: Int]
    let c: [Int: [UInt8]]
    func int(_ p: Int, _ d: Int) -> Int { v[p] ?? d }
    func has(_ p: Int) -> Bool { v[p] != nil }
    /// خاصية منطقية داخل مجموعة: bit هو موضع القيمة، والاستعمال في bit+16.
    func bool(_ group: Int, _ bit: Int, _ d: Bool) -> Bool {
        guard let g = v[group] else { return d }
        return g & (1 << (bit + 16)) != 0 ? (g & (1 << bit)) != 0 : d
    }
    func fixed(_ p: Int, _ d: CGFloat) -> CGFloat { v[p].map { CGFloat($0) / 65536 } ?? d }
}

private func mergeOpt(_ layers: [[Int: Int]]) -> [Int: Int] {
    var out: [Int: Int] = [:]
    for l in layers {
        for (k, v) in l {
            if k & 0x3F == 0x3F, let prev = out[k] {
                // دمج المجموعات المنطقية حسب بتات الاستعمال
                let use = (v >> 16) & 0xFFFF
                let bits = (prev & ~use & 0xFFFF) | (v & use)
                out[k] = bits | ((((prev >> 16) | use) & 0xFFFF) << 16)
            } else { out[k] = v }
        }
    }
    return out
}

private struct Shape {
    let sp: PptRec
    let fsp: PptRec?
    let type: Int
    let flags: Int
    let opt: ([Int: Int], [Int: [UInt8]])?
    let tert: ([Int: Int], [Int: [UInt8]])?
    let placeholder: PptRec?

    init(_ sp: PptRec) {
        self.sp = sp
        fsp = sp.kid(F_FSP)
        type = fsp?.inst ?? 0
        flags = fsp?.i32(4) ?? 0
        opt = sp.kid(F_OPT).map(parseOpt)
        tert = sp.kid(F_TERT_OPT).map(parseOpt)
        placeholder = sp.kid(F_CLIENT_DATA)?.kid(RT_PLACEHOLDER)
    }

    var isGroup: Bool { flags & 0x1 != 0 }
    var deleted: Bool { flags & 0x8 != 0 }
    var flipH: Bool { flags & 0x40 != 0 }
    var flipV: Bool { flags & 0x80 != 0 }
    var isBackground: Bool { flags & 0x400 != 0 }

    func anchor() -> CGRect? {
        func R(_ l: Int, _ t: Int, _ r: Int, _ b: Int) -> CGRect { CGRect(x: CGFloat(l), y: CGFloat(t), width: CGFloat(r - l), height: CGFloat(b - t)) }
        if let a = sp.kid(F_CHILD_ANCHOR) { return R(a.i32(0), a.i32(4), a.i32(8), a.i32(12)) }
        if let a = sp.kid(F_CLIENT_ANCHOR) {
            // ترتيب الحقول: أعلى، يسار، يمين، أسفل
            return a.len >= 16 ? R(a.i32(4), a.i32(0), a.i32(8), a.i32(12)) : R(a.s16(2), a.s16(0), a.s16(4), a.s16(6))
        }
        return nil
    }
}

// ================================================================== الرسم

private final class PptRenderer {
    let deck: PptDeck
    let g: CGContext
    var scheme: [ARGB] = []
    var styles: [Int: PptRec] = [:]
    var texts: [PptTextBlock] = []
    var masterShapes: [Int: PptRec] = [:]
    /// رقم الشريحة كما يعرضه باوربوينت مكان حقل الرقم.
    var number = 1
    /// داخل مجموعة معكوسة أفقيًا أو رأسيًا (لا كليهما).
    var mirrored = false
    let MU = PptConverter.MU
    let EMU = PptConverter.EMU

    init(_ deck: PptDeck, _ g: CGContext) {
        self.deck = deck
        self.g = g
    }

    func schemeOf(_ s: PptSheet?) -> [ARGB]? {
        var cur = s
        while let c = cur {
            if !c.followScheme || c.isMain, let cs = c.rec.kidsOf(RT_COLOR_SCHEME).first(where: { $0.inst == 1 }) {
                return (0..<8).map { k in OColor.rgb(Int(cs.b[safe: cs.start + k * 4]), Int(cs.b[safe: cs.start + k * 4 + 1]), Int(cs.b[safe: cs.start + k * 4 + 2])) }
            }
            cur = c.parent
        }
        return nil
    }

    func renderSlide(_ index: Int) {
        guard index >= 0, index < deck.slides.count else { return }
        let slide = deck.slides[index]
        number = deck.firstNumber + index
        mirrored = false
        scheme = schemeOf(slide) ?? [OColor.white, OColor.black, OColor.rgb(136, 136, 136), OColor.black,
                                     0xFFBBE0E3, 0xFF333399, 0xFF009999, 0xFF99CC00]
        var main: PptSheet? = slide
        while let m = main, !m.isMain { main = m.parent }
        styles = [:]
        for r in main?.rec.kidsOf(RT_MASTER_STYLE) ?? [] { styles[r.inst] = r }
        masterShapes = [:]
        var m = slide.parent
        while let ms = m { if let dg = ms.dg { collectShapes(dg) }; m = ms.parent }

        let full = CGRect(x: 0, y: 0, width: deck.width, height: deck.height)
        g.saveGState()
        g.clip(to: full)
        g.setFillColor(OColor.cg(OColor.white))
        g.fill(full)
        // الخلفية
        var bgSheet: PptSheet? = slide
        while let b = bgSheet, b.followBackground, b.parent != nil { bgSheet = b.parent }
        texts = slide.texts
        if let bg = bgSheet?.dg?.kids().first(where: { $0.type == F_SP }) { drawBackground(bg) }
        else { g.setFillColor(OColor.cg(scheme[0])); g.fill(full) }
        // أشكال القوالب (بلا العناصر النائبة)
        var chain: [PptSheet] = []
        var cur = slide
        while cur.followObjects, let p = cur.parent { cur = p; chain.insert(cur, at: 0) }
        let base = CGAffineTransform(scaleX: 1 / MU, y: 1 / MU)
        for ms in chain {
            texts = ms.texts
            if let grp = ms.dg?.kid(F_SPGR) { drawGroup(grp, base, master: true) }
        }
        texts = slide.texts
        if let grp = slide.dg?.kid(F_SPGR) { drawGroup(grp, base, master: false) }
        g.restoreGState()
    }

    func collectShapes(_ r: PptRec) {
        for k in r.kids() {
            if k.type == F_SP, let f = k.kid(F_FSP) { masterShapes[f.i32(0)] = k }
            else if k.type == F_SPGR { collectShapes(k) }
        }
    }

    func propsOf(_ s: Shape) -> Props {
        var layers: [[Int: Int]] = []
        var cx: [Int: [UInt8]] = [:]
        // شكل في القالب يرث منه (hspMaster)
        if let id = s.opt?.0[0x0301], let mr = masterShapes[id], let mo = Shape(mr).opt {
            layers.append(mo.0); cx.merge(mo.1) { $1 }
        }
        if let o = s.opt { layers.append(o.0); cx.merge(o.1) { $1 } }
        if let t = s.tert { layers.append(t.0); cx.merge(t.1) { $1 } }
        return Props(v: mergeOpt(layers), c: cx)
    }

    // ------------------------------------------------------------ تحويلات اللوحة

    func rotate(_ deg: CGFloat, _ c: CGPoint) {
        g.translateBy(x: c.x, y: c.y)
        g.rotate(by: deg * .pi / 180)
        g.translateBy(x: -c.x, y: -c.y)
    }

    func flip(_ h: Bool, _ v: Bool, _ c: CGPoint) {
        g.translateBy(x: c.x, y: c.y)
        g.scaleBy(x: h ? -1 : 1, y: v ? -1 : 1)
        g.translateBy(x: -c.x, y: -c.y)
    }

    static func swapIfTurned(_ r: CGRect, _ rot: CGFloat) -> CGRect {
        // في ppt يُخزن إطار الأشكال المدارة بين 45 و135 درجة (أو 225 و315) مقلوب الأبعاد
        guard (rot >= 45 && rot < 135) || (rot >= 225 && rot < 315) else { return r }
        return CGRect(x: r.midX - r.height / 2, y: r.midY - r.width / 2, width: r.height, height: r.width)
    }

    func drawGroup(_ grp: PptRec, _ m: CGAffineTransform, master: Bool) {
        let items = grp.kids()
        for (i, k) in items.enumerated() {
            if k.type == F_SPGR {
                guard let head = k.kids().first(where: { $0.type == F_SP }) else { continue }
                let hs = Shape(head)
                let fspgr = head.kid(F_FSPGR)
                var nm = m
                var rot = CGFloat(hs.opt?.0[0x0004] ?? 0) / 65536
                rot = (rot.truncatingRemainder(dividingBy: 360) + 360).truncatingRemainder(dividingBy: 360)
                let a = hs.anchor().map { PptRenderer.swapIfTurned($0, rot) }
                if let f = fspgr, let a = a {
                    let src = CGRect(x: CGFloat(f.i32(0)), y: CGFloat(f.i32(4)), width: CGFloat(f.i32(8) - f.i32(0)), height: CGFloat(f.i32(12) - f.i32(4)))
                    if src.width != 0 && src.height != 0 {
                        let sx = a.width / src.width, sy = a.height / src.height
                        let t = CGAffineTransform(a: sx, b: 0, c: 0, d: sy, tx: a.minX - src.minX * sx, ty: a.minY - src.minY * sy)
                        nm = t.concatenating(m)
                    }
                }
                let turned = a != nil && (rot != 0 || hs.flipH || hs.flipV)
                if turned, let a = a {
                    let d = a.applying(m)
                    g.saveGState()
                    let c = CGPoint(x: d.midX, y: d.midY)
                    if rot != 0 { rotate(rot, c) }
                    if hs.flipH || hs.flipV { flip(hs.flipH, hs.flipV, c) }
                }
                let was = mirrored
                if turned && hs.flipH != hs.flipV { mirrored = !was }
                drawGroup(k, nm, master: master)
                mirrored = was
                if turned { g.restoreGState() }
            } else if k.type == F_SP {
                if i == 0 { continue }   // وصف المجموعة نفسها
                let s = Shape(k)
                if s.deleted || s.isGroup || s.isBackground { continue }
                if master && s.placeholder != nil { continue }
                g.saveGState()
                drawShape(s, m)
                g.restoreGState()
            }
        }
    }

    // ------------------------------------------------------------ الألوان

    func resolveColor(_ raw: Int, _ p: Props?, _ fallback: ARGB = OColor.black) -> ARGB {
        let r = raw & 0xFF, gg = (raw >> 8) & 0xFF, b = (raw >> 16) & 0xFF, fl = (raw >> 24) & 0xFF
        if fl & 0x08 != 0 { return r < scheme.count ? scheme[r] : fallback }
        if fl & 0x10 != 0 {
            // لون مشتق من لون التعبئة أو الخط مع تفتيح/تغميق
            let base: ARGB
            switch r {
            case 0xF0, 0xF7: base = p.map { resolveColor($0.int(0x0181, 0xFFFFFF), nil) } ?? fallback
            case 0xF1, 0xF2, 0xF8: base = p.map { resolveColor($0.int(0x01C0, 0), nil) } ?? fallback
            case 0xF5: base = p.map { resolveColor($0.int(0x0183, 0xFFFFFF), nil) } ?? fallback
            default: base = fallback
            }
            let fn = gg & 0x0F
            let param = CGFloat(b) / 255
            switch fn {
            case 1: return OColor.mapRgb(base) { CGFloat($0) * param }
            case 2: return OColor.mapRgb(base) { 255 - (255 - CGFloat($0)) * param }
            default: return base
            }
        }
        return OColor.rgb(r, gg, b)
    }

    func withAlpha(_ c: ARGB, _ a: CGFloat) -> ARGB {
        OColor.argb(Int((CGFloat(OColor.a(c)) * max(0, min(1, a))).rounded()), OColor.r(c), OColor.g(c), OColor.b(c))
    }

    /// ColorIndexStruct: أحمر، أخضر، أزرق، فهرس (0xFE = لون مباشر، 0..7 = لون المخطط).
    func colorIndex(_ v: Int) -> ARGB {
        let idx = (v >> 24) & 0xFF
        if idx < 8 && idx < scheme.count { return scheme[idx] }
        return OColor.rgb(v & 0xFF, (v >> 8) & 0xFF, (v >> 16) & 0xFF)
    }

    // ------------------------------------------------------------ التعبئة

    func fillPath(_ path: CGPath, _ col: ARGB, evenOdd: Bool) {
        g.saveGState()
        g.addPath(path)
        g.setFillColor(OColor.cg(col))
        g.fillPath(using: evenOdd ? .evenOdd : .winding)
        g.restoreGState()
    }

    func clip(_ path: CGPath, evenOdd: Bool) {
        g.addPath(path)
        g.clip(using: evenOdd ? .evenOdd : .winding)
    }

    /// تعبئة الشكل أو الخلفية. يعيد false إن لم تكن هناك تعبئة.
    @discardableResult
    func paintFill(_ p: Props, _ path: CGPath, _ bounds: CGRect, evenOdd: Bool = false) -> Bool {
        if !p.bool(0x01BF, 4, true) { return false }
        let col = withAlpha(resolveColor(p.int(0x0181, 0xFFFFFF), p, OColor.white), p.fixed(0x0182, 1))
        let back = withAlpha(resolveColor(p.int(0x0183, 0xFFFFFF), p, OColor.white), p.fixed(0x0184, 1))
        let type = p.int(0x0180, 0)
        switch type {
        case 2, 3:
            guard let img = blip(p.int(0x0186, 0)) else { fillPath(path, col, evenOdd: evenOdd); return true }
            g.saveGState()
            clip(path, evenOdd: evenOdd)
            g.interpolationQuality = .high
            if type == 2 {
                // نقش مكرر بحجم 75% (بكسل ← نقطة)
                let tw = CGFloat(img.width) * 0.75, th = CGFloat(img.height) * 0.75
                g.translateBy(x: bounds.minX, y: bounds.minY)
                g.scaleBy(x: 1, y: -1)
                g.draw(img, in: CGRect(x: 0, y: -th, width: tw, height: th), byTiling: true)
            } else {
                drawImage(img, nil, bounds)
            }
            g.restoreGState()
        case 4, 7, 8:
            // تدرج خطي: الزاوية والتركيز (0: من اللون إلى الخلفي، 100: عكسه، 50: مرآة)
            let ang = p.fixed(0x018B, 0)
            let focus = p.int(0x018C, 0)
            let colors: [ARGB], pos: [CGFloat]
            if focus >= 100 || focus <= -100 { colors = [back, col]; pos = [0, 1] }
            else if focus == 0 { colors = [col, back]; pos = [0, 1] }
            else if focus > 0 { colors = [col, back, col]; pos = [0, CGFloat(focus) / 100, 1] }
            else { colors = [back, col, back]; pos = [0, CGFloat(-focus) / 100, 1] }
            // زاوية OfficeArt: 0 = من الأعلى للأسفل
            let a = (ang + 90) * .pi / 180
            let cx = bounds.midX, cy = bounds.midY
            let half = max(0.5, (abs(bounds.width * cos(a)) + abs(bounds.height * sin(a))) / 2)
            if let grad = CGGradient(colorsSpace: CGColorSpace(name: CGColorSpace.sRGB), colors: colors.map { OColor.cg($0) } as CFArray, locations: pos) {
                g.saveGState()
                clip(path, evenOdd: evenOdd)
                g.drawLinearGradient(grad, start: CGPoint(x: cx - cos(a) * half, y: cy - sin(a) * half),
                                     end: CGPoint(x: cx + cos(a) * half, y: cy + sin(a) * half),
                                     options: [.drawsBeforeStartLocation, .drawsAfterEndLocation])
                g.restoreGState()
            }
        case 5, 6:
            if let grad = CGGradient(colorsSpace: CGColorSpace(name: CGColorSpace.sRGB), colors: [OColor.cg(back), OColor.cg(col)] as CFArray, locations: [0, 1]) {
                g.saveGState()
                clip(path, evenOdd: evenOdd)
                let c = CGPoint(x: bounds.midX, y: bounds.midY)
                g.drawRadialGradient(grad, startCenter: c, startRadius: 0, endCenter: c,
                                     endRadius: max(1, max(bounds.width, bounds.height) / 1.5), options: [.drawsAfterEndLocation])
                g.restoreGState()
            }
        case 9: fillPath(path, scheme[0], evenOdd: evenOdd)
        default: fillPath(path, col, evenOdd: evenOdd)
        }
        return true
    }

    func drawBackground(_ sp: PptRec) {
        let s = Shape(sp)
        let p = propsOf(s)
        let r = CGRect(x: 0, y: 0, width: deck.width, height: deck.height)
        g.setFillColor(OColor.cg(scheme[0]))
        g.fill(r)
        paintFill(p, CGPath(rect: r, transform: nil), r)
    }

    // ------------------------------------------------------------ الأشكال

    // أنواع الأشكال (MSOSPT) ← أسماء DrawingML
    static let SPT: [Int: String] = [
        1: "rect", 2: "roundRect", 3: "ellipse", 4: "diamond", 5: "triangle", 6: "rtTriangle", 7: "parallelogram",
        8: "trapezoid", 9: "hexagon", 10: "octagon", 11: "plus", 12: "star5", 13: "rightArrow", 14: "rightArrow",
        15: "homePlate", 16: "rect", 19: "arc", 20: "line", 21: "roundRect", 22: "can", 23: "donut",
        32: "straightConnector1", 33: "bentConnector2", 34: "bentConnector3", 35: "bentConnector3", 36: "bentConnector3",
        37: "curvedConnector3", 38: "curvedConnector3", 39: "curvedConnector3", 40: "curvedConnector3",
        41: "rect", 42: "rect", 43: "rect", 44: "rect", 45: "rect", 46: "rect", 47: "rect", 48: "rect", 49: "rect",
        51: "wedgeRoundRectCallout", 52: "wedgeRectCallout", 53: "wedgeRectCallout", 55: "chevron", 56: "regularPentagon",
        61: "wedgeRectCallout", 62: "wedgeRoundRectCallout", 63: "wedgeEllipseCallout", 65: "rect",
        66: "leftArrow", 67: "downArrow", 68: "upArrow", 69: "rightArrow", 70: "upArrow", 74: "ellipse", 75: "rect",
        84: "rect", 85: "leftBracket", 86: "rightBracket", 87: "leftBrace", 88: "rightBrace", 92: "star6", 93: "rightArrow", 94: "rightArrow",
        98: "roundRect", 106: "cloudCallout",
        109: "flowChartProcess", 110: "flowChartDecision", 111: "flowChartInputOutput", 112: "flowChartPredefinedProcess",
        113: "rect", 114: "rect", 115: "rect", 116: "roundRect", 117: "hexagon", 118: "rect", 119: "trapezoid",
        120: "ellipse", 121: "rect", 122: "rect", 123: "ellipse", 124: "ellipse", 127: "triangle", 128: "triangle",
        130: "rect", 132: "can", 133: "can", 134: "rect", 135: "roundRect",
        176: "flowChartAlternateProcess", 185: "bracketPair", 186: "bracePair", 177: "homePlate", 183: "star6", 184: "ellipse", 187: "star4", 202: "rect",
    ]

    /// قيم التعديل في ppt (من 21600) ← قيم DrawingML (من 100000).
    func adjFor(_ prst: String, _ p: Props, _ w: CGFloat, _ h: CGFloat) -> [String: CGFloat] {
        guard let v0 = p.v[0x0147] else { return [:] }
        let v = CGFloat(v0)
        let ss = max(0.01, min(w, h))
        let k: CGFloat = 100_000 / 21_600
        let v2 = p.v[0x0148].map { CGFloat($0) }
        switch prst {
        case "roundRect", "triangle", "plus", "can", "donut", "bracketPair", "bracePair": return ["adj": v * k]
        case "parallelogram", "hexagon", "trapezoid", "octagon": return ["adj": v * k * w / ss]
        case "chevron", "homePlate": return ["adj": (21_600 - v) * k * w / ss]
        case "rightArrow", "leftArrow":
            var out = ["adj2": (prst == "rightArrow" ? 21_600 - v : v) * k * w / ss]
            if let b = v2 { out["adj1"] = (21_600 - 2 * b) * k }
            return out
        case "upArrow", "downArrow":
            var out = ["adj2": (prst == "downArrow" ? 21_600 - v : v) * k * h / ss]
            if let b = v2 { out["adj1"] = (21_600 - 2 * b) * k }
            return out
        case "leftBracket", "rightBracket": return ["adj": v * k * h / ss]
        case "leftBrace", "rightBrace":
            var out = ["adj1": v * k * h / ss]
            if let b = v2 { out["adj2"] = b * k }
            return out
        case "wedgeRectCallout", "wedgeRoundRectCallout", "wedgeEllipseCallout":
            // رأس ذيل الفقاعة بإحداثيات الشكل (0..21600)، وفي DrawingML نسبةً للمركز
            return ["adj1": (v - 10_800) * k, "adj2": ((v2 ?? 25_920) - 10_800) * k]
        default: return [:]
        }
    }

    func arrayItems(_ b: [UInt8]) -> [Int] {
        if b.count < 6 { return [] }
        let n = rdU16(b, 0)
        var sz = rdU16(b, 4)
        if sz == 0xFFF0 { sz = 4 }
        if sz <= 0 { return [] }
        return (0..<n).map { 6 + $0 * sz }.filter { $0 + sz <= b.count }
    }

    /// القيم الافتراضية لمعاملات الضبط حين لا يخزنها الملف.
    func defaultAdjust(_ spt: Int, _ i: Int) -> Int {
        switch spt {
        case 100: return i == 0 ? -90 * 65536 : 0          // قوس: من -90° إلى 0°
        case 19: return i == 0 ? 180 * 65536 : (i == 1 ? 5400 : 0)
        default: return 0
        }
    }

    /// يحسب معادلات الدليل (pGuides) للأشكال المخصصة.
    func guides(_ p: Props, _ gw: CGFloat, _ gh: CGFloat, _ gl: CGFloat, _ gt: CGFloat, _ spt: Int) -> [CGFloat] {
        guard let gb = p.c[0x0156] else { return [] }
        let offs = arrayItems(gb)
        var out = [CGFloat](repeating: 0, count: offs.count)
        func ref(_ v: Int) -> CGFloat {
            switch v {
            case 0x0140: return gl + gw / 2
            case 0x0141: return gt + gh / 2
            case 0x0142: return gw
            case 0x0143: return gh
            case 0x0147...0x0150: return CGFloat(p.int(v, defaultAdjust(spt, v - 0x0147)))
            case 0x0400...0x047F: return v - 0x0400 < out.count ? out[v - 0x0400] : 0
            default: return 0
            }
        }
        func ang(_ v: CGFloat) -> CGFloat { (abs(v) > 720 ? v / 65536 : v) * .pi / 180 }
        for (i, o) in offs.enumerated() {
            let f = rdU16(gb, o)
            let a = f & 0x2000 != 0 ? ref(rdU16(gb, o + 2)) : CGFloat(rdS16(gb, o + 2))
            let b = f & 0x4000 != 0 ? ref(rdU16(gb, o + 4)) : CGFloat(rdS16(gb, o + 4))
            let c = f & 0x8000 != 0 ? ref(rdU16(gb, o + 6)) : CGFloat(rdS16(gb, o + 6))
            let r: CGFloat
            switch f & 0x1FFF {
            case 0: r = a + b - c
            case 1: r = c == 0 ? 0 : a * b / c
            case 2: r = (a + b) / 2
            case 3: r = abs(a)
            case 4: r = min(a, b)
            case 5: r = max(a, b)
            case 6: r = a > 0 ? b : c
            case 7: r = sqrt(a * a + b * b + c * c)
            case 8: r = atan2(b, a) * 180 / .pi * 65536
            case 9: r = a * sin(ang(b))
            case 10: r = a * cos(ang(b))
            case 11: r = a * cos(atan2(c, b))
            case 12: r = a * sin(atan2(c, b))
            case 13: r = sqrt(abs(a))
            case 14: r = a + b * 65536 - c * 65536
            case 15: r = b == 0 ? 0 : c * sqrt(max(0, 1 - (a / b) * (a / b)))
            case 16: r = a * tan(ang(b))
            default: r = 0
            }
            out[i] = r.isFinite ? r : 0
        }
        return out
    }

    struct Freeform { let fill: CGMutablePath; let stroke: CGMutablePath }

    /// هندسة حرة (pVertices + pSegmentInfo).
    func freeform(_ p: Props, _ w: CGFloat, _ h: CGFloat, _ spt: Int) -> Freeform? {
        guard let verts = p.c[0x0145] else { return nil }
        let segs = p.c[0x0146]
        var gl = CGFloat(p.int(0x0140, 0)), gt = CGFloat(p.int(0x0141, 0))
        var gr = CGFloat(p.int(0x0142, 21600)), gb = CGFloat(p.int(0x0143, 21600))
        // LibreOffice يكتب إطاراً صفرياً ويستعمل أبعاد الشكل بوحدة 1/100 مم
        if gr <= gl { gl = 0; gr = w * 2540 / 72 }
        if gb <= gt { gt = 0; gb = h * 2540 / 72 }
        let gd = guides(p, gr - gl, gb - gt, gl, gt, spt)
        var vsz = rdU16(verts, 4)
        if vsz == 0xFFF0 { vsz = 4 }
        func v32(_ x: Int) -> CGFloat {
            if x & 0x8000_0000 != 0 { let k = x & 0xFFFF; return k < gd.count ? gd[k] : 0 }
            return CGFloat(x)
        }
        let pts: [(CGFloat, CGFloat)] = arrayItems(verts).map { o in
            vsz == 4 ? (CGFloat(rdS16(verts, o)), CGFloat(rdS16(verts, o + 2))) : (v32(rdI32(verts, o)), v32(rdI32(verts, o + 4)))
        }
        if pts.isEmpty { return nil }
        let sx = w / (gr - gl), sy = h / (gb - gt)
        func X(_ i: Int) -> CGFloat { (pts[max(0, min(pts.count - 1, i))].0 - gl) * sx }
        func Y(_ i: Int) -> CGFloat { (pts[max(0, min(pts.count - 1, i))].1 - gt) * sy }
        func P(_ i: Int) -> CGPoint { CGPoint(x: X(i), y: Y(i)) }
        let fillP = CGMutablePath(), strokeP = CGMutablePath()
        guard let segs = segs else {
            fillP.move(to: P(0))
            for i in 1..<max(1, pts.count) { fillP.addLine(to: P(i)) }
            strokeP.addPath(fillP)
            return Freeform(fill: fillP, stroke: strokeP)
        }
        var cur = CGMutablePath()
        var noFill = false, noLine = false
        var lx: CGFloat = 0, ly: CGFloat = 0
        func ensure() { if cur.isEmpty { cur.move(to: .zero) } }
        func commit() {
            if !cur.isEmpty { if !noFill { fillP.addPath(cur) }; if !noLine { strokeP.addPath(cur) } }
            cur = CGMutablePath(); noFill = false; noLine = false
        }
        func pt(_ i: Int) -> (CGFloat, CGFloat) { i < pts.count ? (X(i), Y(i)) : (lx, ly) }
        func lineTo(_ i: Int) { if i < pts.count { ensure(); cur.addLine(to: P(i)); lx = X(i); ly = Y(i) } }
        /// قوس داخل مستطيل (نقطتان) من نقطة بداية إلى نهاية؛ cw = مع عقارب الساعة.
        func arc(_ i: Int, _ cw: Bool, _ connect: Bool) {
            let (x1, y1) = pt(i), (x2, y2) = pt(i + 1), (sx0, sy0) = pt(i + 2), (ex, ey) = pt(i + 3)
            let box = CGRect(x: min(x1, x2), y: min(y1, y2), width: abs(x2 - x1), height: abs(y2 - y1))
            if box.width < 0.01 || box.height < 0.01 {
                if connect { ensure(); cur.addLine(to: CGPoint(x: ex, y: ey)) } else { cur.move(to: CGPoint(x: ex, y: ey)) }
                lx = ex; ly = ey
                return
            }
            func angle(_ x: CGFloat, _ y: CGFloat) -> CGFloat { atan2((y - box.midY) / box.height, (x - box.midX) / box.width) * 180 / .pi }
            let a1 = angle(sx0, sy0)
            var sw = angle(ex, ey) - a1
            if cw { while sw <= 0 { sw += 360 } } else { while sw >= 0 { sw -= 360 } }
            if !connect { cur.move(to: CGPoint(x: sx0, y: sy0)) }
            PptxShapes.addArc(cur, box, a1, sw)
            lx = ex; ly = ey
        }
        var k = 0
        for o in arrayItems(segs) {
            let seg = rdU16(segs, o)
            let kind = seg >> 13
            let cnt = max(1, seg & 0x1FFF)
            switch kind {
            case 0: for _ in 0..<cnt { lineTo(k); k += 1 }
            case 1:
                for _ in 0..<cnt {
                    if k + 2 < pts.count { ensure(); cur.addCurve(to: P(k + 2), control1: P(k), control2: P(k + 1)); lx = X(k + 2); ly = Y(k + 2) }
                    k += 3
                }
            case 2:
                commit()
                if k < pts.count { cur.move(to: P(k)); lx = X(k); ly = Y(k) }
                k += 1
            case 3: if !cur.isEmpty { cur.closeSubpath() }
            case 4: commit()
            case 5:
                // رموز الهروب
                let esc = (seg >> 8) & 0x1F
                let n = seg & 0xFF
                switch esc {
                case 3, 5: var j = 0; while j + 4 <= n { arc(k, esc == 5, true); k += 4; j += 4 }
                case 4, 6: var j = 0; while j + 4 <= n { arc(k, esc == 6, false); k += 4; j += 4 }
                case 1, 2:
                    // قطع ناقص بالزوايا: مركز، حجم، زاويتان
                    var j = 0
                    while j + 3 <= n {
                        let (cx, cy) = pt(k)
                        let w2 = k + 1 < pts.count ? pts[k + 1].0 * sx : 0, h2 = k + 1 < pts.count ? pts[k + 1].1 * sy : 0
                        let st = (k + 2 < pts.count ? pts[k + 2].0 : 0) / 65536, sw = (k + 2 < pts.count ? pts[k + 2].1 : 0) / 65536
                        let box = CGRect(x: cx - w2, y: cy - h2, width: 2 * w2, height: 2 * h2)
                        PptxShapes.addArc(cur, box, -st, -sw, moveFirst: esc == 2)
                        k += 3; j += 3
                    }
                case 7, 8:
                    // ربع قطع ناقص بين النقطة الحالية والتالية
                    var xq = esc == 7
                    for _ in 0..<n {
                        if k < pts.count {
                            let ex = X(k), ey = Y(k)
                            ensure()
                            cur.addQuadCurve(to: CGPoint(x: ex, y: ey), control: xq ? CGPoint(x: ex, y: ly) : CGPoint(x: lx, y: ey))
                            lx = ex; ly = ey
                        }
                        k += 1; xq.toggle()
                    }
                case 9:
                    var j = 0
                    while j + 2 <= n {
                        if k + 1 < pts.count { ensure(); cur.addQuadCurve(to: P(k + 1), control: P(k)); lx = X(k + 1); ly = Y(k + 1) }
                        k += 2; j += 2
                    }
                case 0x0A: noFill = true
                case 0x0B: noLine = true
                default: k += n
                }
            default: break
            }
        }
        commit()
        return Freeform(fill: fillP, stroke: strokeP)
    }

    func drawShape(_ s: Shape, _ m: CGAffineTransform) {
        let a0: CGRect
        if let a = s.anchor() { a0 = a }
        else if let id = s.opt?.0[0x0301], let mr = masterShapes[id], let a = Shape(mr).anchor() { a0 = a }
        else { return }
        let p = propsOf(s)
        var rot = p.fixed(0x0004, 0)
        if s.flipH != s.flipV { rot = -rot }
        rot = (rot.truncatingRemainder(dividingBy: 360) + 360).truncatingRemainder(dividingBy: 360)
        let r = PptRenderer.swapIfTurned(a0.applying(m), rot)
        let w = r.width, h = r.height
        let c = CGPoint(x: r.midX, y: r.midY)
        if rot != 0 { rotate(rot, c) }
        if s.flipH || s.flipV { flip(s.flipH, s.flipV, c) }

        let prst = PptRenderer.SPT[s.type] ?? "rect"
        let isLine = prst == "line" || prst.contains("Connector") || PptxShapes.isOpenPreset(prst)
        var ff: Freeform? = nil
        if s.type == 0 || p.c[0x0145] != nil, let f = freeform(p, w, h, s.type) {
            // شكل حر بمعادلات دليل خرج كثيراً عن إطاره = معادلات لم نفهمها؛ نرجع للشكل القياسي
            var ok = true
            if p.c[0x0156] != nil && !(p.int(0x0142, 21600) > 0 && p.int(0x0143, 21600) > 0) {
                var b = f.fill.isEmpty ? CGRect.null : f.fill.boundingBoxOfPath
                if !f.stroke.isEmpty { b = b.union(f.stroke.boundingBoxOfPath) }
                let tx = max(w, 1) * 0.15, ty = max(h, 1) * 0.15
                ok = b.isNull || (b.minX >= -tx && b.minY >= -ty && b.maxX <= w + tx && b.maxY <= h + ty)
            }
            if ok { ff = f }
        }
        let move = CGAffineTransform(translationX: r.minX, y: r.minY)
        var evenOdd = false
        let path: CGPath
        let strokePath: CGPath
        if let f = ff {
            path = f.fill.copy(using: [move]) ?? f.fill
            strokePath = f.stroke.copy(using: [move]) ?? f.stroke
        } else {
            let geo = PptxShapes.presetPath(prst, adjFor(prst, p, w, h), w, h)
            evenOdd = geo.evenOdd
            path = geo.path.copy(using: [move]) ?? geo.path
            strokePath = path
        }

        // الظل
        if p.bool(0x023F, 1, false) && !isLine {
            let sc = withAlpha(resolveColor(p.int(0x0201, 0x808080), p), p.fixed(0x0204, 1))
            g.saveGState()
            g.translateBy(x: CGFloat(p.int(0x0205, 25400)) / EMU, y: CGFloat(p.int(0x0206, 25400)) / EMU)
            fillPath(path, sc, evenOdd: evenOdd)
            g.restoreGState()
        }
        // الصورة
        let pib = p.int(0x0104, 0)
        if pib > 0 {
            if let img = blip(pib) {
                let crop = CGRect(x: p.fixed(0x0102, 0), y: p.fixed(0x0100, 0), width: p.fixed(0x0103, 0), height: p.fixed(0x0101, 0))
                g.saveGState()
                clip(path, evenOdd: evenOdd)
                drawImage(img, crop, r)
                g.restoreGState()
            }
        } else if !isLine {
            if s.type != 202 || (p.bool(0x01BF, 4, false) && p.has(0x01BF)) { paintFill(p, path, r, evenOdd: evenOdd) }
        }
        // الخط: الصور لا ترث إطار الخط من افتراضيات الملف؛ تأخذه فقط إن حدده الشكل نفسه
        let lineOn: Bool
        if pib != 0 && !isLine {
            if let own = s.opt?.0[0x01FF] { lineOn = Props(v: [0x01FF: own], c: [:]).bool(0x01FF, 3, false) } else { lineOn = false }
        } else {
            lineOn = p.bool(0x01FF, 3, (s.type != 202 && pib == 0) || isLine)
        }
        if lineOn {
            let lw = max(CGFloat(p.int(0x01CB, 9525)) / EMU, 0.25)
            let lc = withAlpha(resolveColor(p.int(0x01C0, 0), p), p.fixed(0x01C1, 1))
            g.saveGState()
            g.addPath(strokePath)
            g.setStrokeColor(OColor.cg(lc))
            g.setLineWidth(lw)
            g.setLineJoin(.round)
            switch p.int(0x01CE, 0) {
            case 1, 6, 7: g.setLineDash(phase: 0, lengths: [lw * 4, lw * 3])
            case 2, 5: g.setLineDash(phase: 0, lengths: [lw, lw * 2])
            case 3, 4, 8, 9, 10: g.setLineDash(phase: 0, lengths: [lw * 4, lw * 2, lw, lw * 2])
            default: break
            }
            g.strokePath()
            g.restoreGState()
            if isLine {
                arrow(p.int(0x01D0, 0), r.maxX, r.maxY, r.minX, r.minY, lw, lc)
                arrow(p.int(0x01D1, 0), r.minX, r.minY, r.maxX, r.maxY, lw, lc)
            }
        }
        // النص
        // انعكاس الشكل لا يعكس كلامه: باوربوينت يعرضه مقروءًا (والمقلوب رأسيًا يدور نصف دورة)
        if let tb = textOf(s) {
            if (s.flipH != s.flipV) != mirrored { flip(true, false, c) }
            drawText(tb, s, p, r, prst)
        }
    }

    func arrow(_ kind: Int, _ fx: CGFloat, _ fy: CGFloat, _ tx: CGFloat, _ ty: CGFloat, _ lw: CGFloat, _ col: ARGB) {
        if kind == 0 { return }
        let len = max(lw * 3, 4)
        let ang = atan2(ty - fy, tx - fx)
        let p = CGMutablePath()
        p.move(to: CGPoint(x: tx, y: ty))
        p.addLine(to: CGPoint(x: tx - len * cos(ang - 0.45), y: ty - len * sin(ang - 0.45)))
        p.addLine(to: CGPoint(x: tx - len * cos(ang + 0.45), y: ty - len * sin(ang + 0.45)))
        p.closeSubpath()
        fillPath(p, col, evenOdd: false)
    }

    // ------------------------------------------------------------ الصور

    /// يرسم الصورة في dst (y للأسفل). crop: كسور القص (يسار، أعلى، يمين، أسفل).
    func drawImage(_ img: CGImage, _ crop: CGRect?, _ dst: CGRect) {
        var full = dst
        if let c = crop {
            let fw = 1 - c.minX - c.width, fh = 1 - c.minY - c.height
            guard fw > 0.0001, fh > 0.0001 else { return }
            full = CGRect(x: dst.minX - c.minX / fw * dst.width, y: dst.minY - c.minY / fh * dst.height, width: dst.width / fw, height: dst.height / fh)
        }
        g.saveGState()
        g.clip(to: dst)
        g.interpolationQuality = .high
        g.translateBy(x: full.minX, y: full.maxY)
        g.scaleBy(x: 1, y: -1)
        g.draw(img, in: CGRect(x: 0, y: 0, width: full.width, height: full.height))
        g.restoreGState()
    }

    func blip(_ pib: Int) -> CGImage? {
        if let c = deck.imgCache[pib] { return c }
        var out: CGImage? = nil
        if pib >= 1 && pib <= deck.blips.count {
            let bse = deck.blips[pib - 1]
            let cbName = Int(bse.b[safe: bse.start + 33])
            let embedded = bse.start + 36 + cbName
            let rec: PptRec? = embedded + 8 <= bse.end ? PptRec.at(bse.b, embedded) : deck.pictures.flatMap { PptRec.at($0, bse.i32(28)) }
            out = rec.flatMap(decodeBlip)
        }
        deck.imgCache[pib] = out
        return out
    }

    func decodeBlip(_ r: PptRec) -> CGImage? {
        let base: Int
        switch r.type {
        case 0xF01D: base = (r.inst == 0x46A || r.inst == 0x46B) ? 0x46A : 0x6E2   // JPEG
        case 0xF01E: base = 0x6E0   // PNG
        case 0xF01F: base = 0x7A8   // DIB
        case 0xF029: base = 0x6E4   // TIFF
        default: return nil         // EMF/WMF/PICT غير مدعومة
        }
        let uids = r.inst == base + 1 ? 32 : 16
        let off = r.start + uids + 1
        guard off < r.end, r.end <= r.b.count else { return nil }
        var data = Array(r.b[off..<r.end])
        if r.type == 0xF01F { guard let bmp = dibToBmp(data) else { return nil }; data = bmp }
        guard let src = CGImageSourceCreateWithData(Data(data) as CFData, nil) else { return nil }
        if let props = CGImageSourceCopyPropertiesAtIndex(src, 0, nil) as? [CFString: Any],
           let pw = props[kCGImagePropertyPixelWidth] as? Int, let ph = props[kCGImagePropertyPixelHeight] as? Int, max(pw, ph) <= 2400 {
            return CGImageSourceCreateImageAtIndex(src, 0, nil)
        }
        let opts: [CFString: Any] = [kCGImageSourceCreateThumbnailFromImageAlways: true,
                                     kCGImageSourceThumbnailMaxPixelSize: 2400,
                                     kCGImageSourceCreateThumbnailWithTransform: true]
        return CGImageSourceCreateThumbnailAtIndex(src, 0, opts as CFDictionary)
    }

    /// DIB بلا ترويسة ملف ← BMP كامل.
    func dibToBmp(_ dib: [UInt8]) -> [UInt8]? {
        if dib.count < 40 { return nil }
        let hs = rdI32(dib, 0)
        let bits = rdU16(dib, 14)
        let comp = rdI32(dib, 16)
        var colors = rdI32(dib, 32)
        if colors == 0 && bits <= 8 { colors = 1 << bits }
        let extra = comp == 3 && hs == 40 ? 12 : 0
        let offset = 14 + hs + extra + colors * 4
        var out = [UInt8](repeating: 0, count: 14)
        out[0] = 0x42; out[1] = 0x4D
        func put32(_ o: Int, _ v: Int) { for k in 0..<4 { out[o + k] = UInt8(truncatingIfNeeded: v >> (8 * k)) } }
        put32(2, 14 + dib.count)
        put32(10, offset)
        return out + dib
    }

    // ------------------------------------------------------------ النص

    func textOf(_ s: Shape) -> PptTextBlock? {
        guard let tb = s.sp.kid(F_TEXTBOX) else { return nil }
        var type = 4
        var text: [UInt16]? = nil
        var style: [UInt8]? = nil
        var ruler: [UInt8]? = nil
        // امتداد PowerPoint 2000 (___PPT9) في ClientData: الترقيم التلقائي
        let pp9 = pp9Of(s.sp.kid(F_CLIENT_DATA))
        let numberAt: [Int] = tb.kids().filter { $0.type == RT_SLIDE_NUMBER && $0.len >= 4 }.map { $0.i32(0) }
        for r in tb.kids() {
            switch r.type {
            case RT_TEXT_RULER: ruler = r.bytes()
            case RT_TEXT_HEADER: type = r.i32(0)
            case RT_TEXT_CHARS: text = utf16le(r.b, r.start, r.len)
            case RT_TEXT_BYTES: text = latin1(r.b, r.start, r.len)
            case RT_STYLE_TEXT: style = r.bytes()
            case RT_OUTLINE_REF:
                let i = r.i32(0)
                guard i >= 0, i < texts.count else { return nil }
                var t = texts[i]
                if pp9 != nil && t.pp9 == nil { t.pp9 = pp9 }
                return t
            default: break
            }
        }
        // حقل رقم الشريحة محفوظ نجمة، ومكانه سجل منفصل
        if var t = text {
            for at in numberAt.sorted(by: >) where t.indices.contains(at) && t[at] == 0x2A {
                t.replaceSubrange(at...at, with: Array(String(number).utf16))
            }
            text = t
        }
        return text.map { PptTextBlock(type: type, text: $0, style: style, ruler: ruler, pp9: pp9) }
    }

    /// StyleTextProp9Atom من ProgTags ← ProgBinaryTag باسم ___PPT9.
    func pp9Of(_ cd: PptRec?) -> [UInt8]? {
        guard let tags = cd?.kid(0x1388) else { return nil }
        for bt in tags.kidsOf(0x138A) {
            guard let nm = bt.kid(0x0FBA), str(utf16le(nm.b, nm.start, nm.len)) == "___PPT9", let d = bt.kid(0x138B) else { continue }
            // BinaryTagData ليست حاوية في ترويستها لكنها تضم سجلات
            return PptRec.parse(d.b, d.start, d.end).first { $0.type == 0x0FAC }?.bytes()
        }
        return nil
    }

    /// null = غير محدد في السجل، يُورث من الفقرة المرقّمة السابقة في المستوى نفسه.
    struct AutoNum { let on: Bool?; let scheme: Int?; let start: Int? }

    func parsePp9(_ b: [UInt8]) -> [AutoNum] {
        var out: [AutoNum] = []
        var o = 0
        while o + 12 <= b.count {
            let m = rdI32(b, o); o += 4
            var on: Bool? = nil, scheme: Int? = nil, startAt: Int? = nil
            if m & (1 << 23) != 0 { o += 2 }
            if m & (1 << 25) != 0 { on = rdU16(b, o) != 0; o += 2 }
            if m & (1 << 24) != 0 { scheme = rdU16(b, o); startAt = rdS16(b, o + 2); o += 4 }
            let cm = rdI32(b, o); o += 4
            if cm & (1 << 20) != 0 { o += 4 }
            let si = rdI32(b, o); o += 4
            for bitN in [0, 1, 2, 6] where si & (1 << bitN) != 0 { o += 2 }
            if si & (1 << 9) != 0 { let n = rdI32(b, o); o += 4 + 4 * max(0, n) }
            out.append(AutoNum(on: on, scheme: scheme, start: startAt.map { max(1, $0) }))
        }
        return out
    }

    func autoNumLabel(_ scheme: Int, _ n: Int) -> String {
        let roman = PptxFonts.roman(n).lowercased()
        func alpha(_ v: Int) -> String {
            var x = v, s = ""
            while x > 0 { x -= 1; s = String(UnicodeScalar(UInt8(97 + x % 26))) + s; x /= 26 }
            return s
        }
        switch scheme {
        case 0: return alpha(n) + "."
        case 1: return alpha(n).uppercased() + "."
        case 2: return "\(n))"
        case 4: return "(" + roman + ")"
        case 5: return roman + ")"
        case 6: return roman + "."
        case 7: return roman.uppercased() + "."
        case 8: return "(" + alpha(n) + ")"
        case 9: return alpha(n) + ")"
        case 10: return "(" + alpha(n).uppercased() + ")"
        case 11: return alpha(n).uppercased() + ")"
        case 12: return "(\(n))"
        case 13: return "\(n)"
        default: return "\(n)."
        }
    }

    /// خصائص الفقرة (TextPFException).
    struct PF {
        var bulletOn: Bool?, bulletHasFont: Bool?, bulletHasColor: Bool?, bulletHasSize: Bool?
        var bulletChar: Int?, bulletFont: Int?, bulletSize: Int?, bulletColor: Int?
        var align: Int?, lineSpacing: Int?, spaceBefore: Int?, spaceAfter: Int?
        var leftMargin: Int?, indent: Int?, rtl: Bool?
        func over(_ o: PF?) -> PF {
            guard let o = o else { return self }
            var r = self
            r.bulletOn = o.bulletOn ?? bulletOn; r.bulletHasFont = o.bulletHasFont ?? bulletHasFont
            r.bulletHasColor = o.bulletHasColor ?? bulletHasColor; r.bulletHasSize = o.bulletHasSize ?? bulletHasSize
            r.bulletChar = o.bulletChar ?? bulletChar; r.bulletFont = o.bulletFont ?? bulletFont
            r.bulletSize = o.bulletSize ?? bulletSize; r.bulletColor = o.bulletColor ?? bulletColor
            r.align = o.align ?? align; r.lineSpacing = o.lineSpacing ?? lineSpacing
            r.spaceBefore = o.spaceBefore ?? spaceBefore; r.spaceAfter = o.spaceAfter ?? spaceAfter
            r.leftMargin = o.leftMargin ?? leftMargin; r.indent = o.indent ?? indent; r.rtl = o.rtl ?? rtl
            return r
        }
    }

    /// خصائص الحروف (TextCFException).
    struct CF {
        var bold: Bool?, italic: Bool?, underline: Bool?
        var font: Int?, size: Int?, color: Int?, position: Int?
        var symFont: Int?
        /// فهرس سجل StyleTextProp9 (الترقيم التلقائي).
        var pp9rt: Int?
        func over(_ o: CF?) -> CF {
            guard let o = o else { return self }
            var r = self
            r.bold = o.bold ?? bold; r.italic = o.italic ?? italic; r.underline = o.underline ?? underline
            r.symFont = o.symFont ?? symFont; r.pp9rt = o.pp9rt ?? pp9rt
            r.font = o.font ?? font; r.size = o.size ?? size; r.color = o.color ?? color; r.position = o.position ?? position
            return r
        }
    }

    func readPF(_ b: [UInt8], _ o0: Int, _ pf: inout PF) -> Int {
        var o = o0
        let m = rdI32(b, o); o += 4
        func bit(_ n: Int) -> Bool { m & (1 << n) != 0 }
        if bit(0) || bit(1) || bit(2) || bit(3) {
            let f = rdU16(b, o); o += 2
            if bit(0) { pf.bulletOn = f & 0x1 != 0 }
            if bit(1) { pf.bulletHasFont = f & 0x2 != 0 }
            if bit(2) { pf.bulletHasColor = f & 0x4 != 0 }
            if bit(3) { pf.bulletHasSize = f & 0x8 != 0 }
        }
        if bit(7) { pf.bulletChar = rdU16(b, o); o += 2 }
        if bit(4) { pf.bulletFont = rdU16(b, o); o += 2 }
        if bit(6) { pf.bulletSize = rdS16(b, o); o += 2 }
        if bit(5) { pf.bulletColor = rdI32(b, o); o += 4 }
        if bit(11) { pf.align = rdU16(b, o); o += 2 }
        if bit(12) { pf.lineSpacing = rdS16(b, o); o += 2 }
        if bit(13) { pf.spaceBefore = rdS16(b, o); o += 2 }
        if bit(14) { pf.spaceAfter = rdS16(b, o); o += 2 }
        if bit(8) { pf.leftMargin = rdS16(b, o); o += 2 }
        if bit(10) { pf.indent = rdS16(b, o); o += 2 }
        if bit(15) { o += 2 }
        if bit(20) { let n = rdU16(b, o); o += 2 + n * 4 }
        if bit(16) { o += 2 }
        if bit(17) || bit(18) || bit(19) { o += 2 }
        if bit(21) { pf.rtl = rdU16(b, o) == 1; o += 2 }
        return o
    }

    func readCF(_ b: [UInt8], _ o0: Int, _ cf: inout CF) -> Int {
        var o = o0
        let m = rdI32(b, o); o += 4
        func bit(_ n: Int) -> Bool { m & (1 << n) != 0 }
        if m & 0xFFFF != 0 {
            let f = rdU16(b, o); o += 2
            if bit(0) { cf.bold = f & 0x1 != 0 }
            if bit(1) { cf.italic = f & 0x2 != 0 }
            if bit(2) { cf.underline = f & 0x4 != 0 }
            if m & 0x3C00 != 0 { cf.pp9rt = (f >> 10) & 0xF }
        }
        if bit(16) { cf.font = rdU16(b, o); o += 2 }
        if bit(21) { o += 2 }
        if bit(22) { o += 2 }
        if bit(23) { cf.symFont = rdU16(b, o); o += 2 }
        if bit(17) { cf.size = rdU16(b, o); o += 2 }
        if bit(18) { cf.color = rdI32(b, o); o += 4 }
        if bit(19) { cf.position = rdS16(b, o); o += 2 }
        return o
    }

    /// أنماط القالب: لكل مستوى (PF، CF).
    func masterLevels(_ r: PptRec?) -> [(PF, CF)] {
        guard let r = r else { return [] }
        var out: [(PF, CF)] = []
        var o = r.start
        let n = rdU16(r.b, o); o += 2
        for _ in 0..<min(n, 9) {
            if o >= r.end { break }
            if r.inst >= 5 { o += 2 }
            var pf = PF(); o = readPF(r.b, o, &pf)
            var cf = CF(); o = readCF(r.b, o, &cf)
            out.append((pf, cf))
        }
        return out
    }

    struct Run { let start: Int; let end: Int; let cf: CF }
    struct ParaRun { let start: Int; let end: Int; let level: Int; let pf: PF }

    func isSymbolFont(_ f: String) -> Bool {
        let l = f.lowercased()
        return l.contains("wingdings") || l.contains("sorts") || l.contains("dingbats") || l == "symbol"
    }

    func fontName(_ i: Int?) -> String? {
        guard let i = i, i >= 0, i < deck.fonts.count else { return nil }
        return deck.fonts[i]
    }

    func drawText(_ tb: PptTextBlock, _ s: Shape, _ p: Props, _ box: CGRect, _ prst: String) {
        let text = tb.text
        if text.isEmpty { return }
        // الأشواط من StyleTextPropAtom
        var paras: [ParaRun] = []
        var runs: [Run] = []
        if let b = tb.style {
            var o = 0, pos = 0
            while pos <= text.count && o + 6 <= b.count {
                let cnt = rdI32(b, o), lvl = rdU16(b, o + 4); o += 6
                var pf = PF(); o = readPF(b, o, &pf)
                paras.append(ParaRun(start: pos, end: pos + cnt, level: lvl, pf: pf)); pos += cnt
                if cnt <= 0 { break }
            }
            pos = 0
            while pos <= text.count && o + 4 <= b.count {
                let cnt = rdI32(b, o); o += 4
                var cf = CF(); o = readCF(b, o, &cf)
                runs.append(Run(start: pos, end: pos + cnt, cf: cf)); pos += cnt
                if cnt <= 0 { break }
            }
        }
        // نوع النص ← نمط القالب
        let baseType: Int
        switch tb.type {
        case 0, 6: baseType = 0
        case 1, 5, 7, 8: baseType = 1
        case 2: baseType = 2
        default: baseType = 4
        }
        let mainLevels = masterLevels(styles[baseType])
        let specLevels = tb.type != baseType ? masterLevels(styles[tb.type]) : []
        let docLevels = masterLevels(deck.defaultStyle)
        func levelStyle(_ lvl: Int) -> (PF, CF) {
            var pf = PF(), cf = CF()
            for src in [docLevels, mainLevels, specLevels] {
                for l in 0...lvl where l < src.count { pf = pf.over(src[l].0); cf = cf.over(src[l].1) }
            }
            return (pf, cf)
        }

        // مسطرة النص الخاصة بالشكل (TextRulerAtom) تتقدم على هوامش القالب
        var rulerLevels = [(Int?, Int?)?](repeating: nil, count: 5)
        if let b = tb.ruler, b.count >= 4 {
            let m = rdI32(b, 0)
            var o = 4
            func bit(_ n: Int) -> Bool { m & (1 << n) != 0 }
            if bit(1) { o += 2 }
            if bit(0) { o += 2 }
            if bit(2) && o + 2 <= b.count { let n = rdU16(b, o); o += 2 + n * 4 }
            for l in 0..<5 {
                var lm: Int? = nil, ind: Int? = nil
                if bit(3 + l) && o + 2 <= b.count { lm = rdS16(b, o); o += 2 }
                if bit(8 + l) && o + 2 <= b.count { ind = rdS16(b, o); o += 2 }
                if lm != nil || ind != nil { rulerLevels[l] = (lm, ind) }
            }
        }

        // الهوامش ومستطيل النص
        let tr = PptxShapes.presetTextRect(prst, [:], box.width, box.height).offsetBy(dx: box.minX, dy: box.minY)
        let insL = CGFloat(p.int(0x0081, 91440)) / EMU, insT = CGFloat(p.int(0x0082, 45720)) / EMU
        let insR = CGFloat(p.int(0x0083, 91440)) / EMU, insB = CGFloat(p.int(0x0084, 45720)) / EMU
        let wrap = p.int(0x0085, 0) != 2
        let anchor = p.int(0x0087, 0)
        let innerW = max(1, tr.width - insL - insR)

        var layouts: [PptxRenderer.Para] = []
        var start = 0
        let pieces = text.split(separator: 13, omittingEmptySubsequences: false).map { Array($0) }
        let autoNums = tb.pp9.map(parsePp9) ?? []
        var numCounters = [Int](repeating: 0, count: 9)
        var numSchemes = [Int](repeating: 3, count: 9)
        for (pi, piece0) in pieces.enumerated() {
            let pStart = start
            start += piece0.count + 1
            if pi == pieces.count - 1 && piece0.isEmpty && pi > 0 { break }
            let pr = paras.first { pStart >= $0.start && pStart < $0.end } ?? paras.last
            let lvl = max(0, min(8, pr?.level ?? 0))
            let (lpf, lcf) = levelStyle(lvl)
            let pf = lpf.over(pr?.pf)
            let piece = piece0.map { $0 == 0x0B ? UInt16(0x2028) : $0 }
            let sb = NSMutableAttributedString()
            var firstSize: CGFloat = 0
            var firstColor: ARGB = OColor.black
            var lineK: CGFloat = 0
            func runAt(_ i: Int) -> Run? { runs.first { i >= $0.start && i < $0.end } }
            func cfAt(_ i: Int) -> CF { lcf.over(runAt(i)?.cf ?? runs.last?.cf) }
            var i = 0
            while i < piece.count {
                let cf = cfAt(pStart + i)
                let runEnd = runAt(pStart + i).map { $0.end - pStart } ?? piece.count
                let j = max(i + 1, min(piece.count, runEnd))
                let face0 = fontName(cf.font ?? 0) ?? "Arial"
                let seg = Array(piece[i..<j])
                var chunk: String
                if isSymbolFont(face0) {
                    // نص بخط رموز (Wingdings وأمثاله): نحوّل كل حرف إلى ما يقابله في يونيكود
                    chunk = seg.map { u -> String in
                        let m = PptxFonts.mapBulletChar(str([u]), face0)
                        return m == "•" && u == 32 ? " " : m
                    }.joined()
                } else if seg.contains(where: { (0xF020...0xF0FF).contains($0) }) {
                    // رموز في منطقة الاستخدام الخاص تُرسم بخط الرموز المرتبط بالشوط
                    let sym = fontName(cf.symFont) ?? "Wingdings"
                    chunk = seg.map { (0xF020...0xF0FF).contains($0) ? PptxFonts.mapBulletChar(str([$0]), sym) : str([$0]) }.joined()
                } else {
                    chunk = str(seg)
                }
                if chunk.isEmpty { chunk = " " }
                let size = max(1, CGFloat(cf.size ?? 18))
                if firstSize == 0 { firstSize = size }
                let col = cf.color.map(colorIndex) ?? (baseType == 0 ? scheme[3] : scheme[1])
                if sb.length == 0 { firstColor = col }
                let face = isSymbolFont(face0) ? "Arial" : face0
                let fi = PptxFonts.faceFor(face, cf.bold == true, cf.italic == true)
                if lineK == 0 { lineK = fi.lineK }
                var attrs: [NSAttributedString.Key: Any] = [.font: fi.make(size), .foregroundColor: UIColor(cgColor: OColor.cg(col))]
                if abs(fi.scaleX - 1) > 0.005 { attrs[.expansion] = NSNumber(value: Double(log(fi.scaleX))) }
                if cf.underline == true { attrs[.underlineStyle] = NSUnderlineStyle.single.rawValue }
                if let pos = cf.position, pos != 0 { attrs[.baselineOffset] = size * CGFloat(pos) / 100 * 0.6 }
                sb.append(NSAttributedString(string: chunk, attributes: attrs))
                i = j
            }
            let empty = sb.length == 0
            if empty {
                let cf = cfAt(pStart)
                firstSize = max(1, CGFloat(cf.size ?? 18))
                sb.append(NSAttributedString(string: "\u{200B}", attributes: [.font: PptxFonts.faceFor("Arial", false, false).make(firstSize)]))
            }
            let rl = rulerLevels[min(lvl, 4)]
            let leftMargin = CGFloat(rl?.0 ?? pf.leftMargin ?? 0) / MU
            let indent = CGFloat(rl?.1 ?? pf.indent ?? 0) / MU
            // التعداد: الحقول الغائبة في السجل تُورث من الفقرة المرقّمة السابقة في المستوى نفسه
            let rec: AutoNum? = (!empty && pf.bulletOn == true) ? cfAt(pStart).pp9rt.flatMap { $0 < autoNums.count ? autoNums[$0] : nil } : nil
            let auto: AutoNum? = rec.flatMap { ($0.on ?? (numCounters[lvl] > 0)) ? $0 : nil }
            if !empty {
                // العدّاد يستمر عبر المستويات الأعمق، ويبدأ من جديد بعد فقرة غير مرقّمة في المستوى نفسه
                for l in (lvl + 1)..<9 { numCounters[l] = 0 }
                if let a = auto {
                    if let sc = a.scheme { numSchemes[lvl] = sc }
                    numCounters[lvl] = numCounters[lvl] == 0 ? (a.start ?? 1) : numCounters[lvl] + 1
                } else { numCounters[lvl] = 0 }
            }
            let ps = NSMutableParagraphStyle()
            ps.lineBreakMode = .byWordWrapping
            ps.firstLineHeadIndent = max(0, indent)
            ps.headIndent = max(0, leftMargin)
            if !empty && pf.bulletOn == true {
                let ch = pf.bulletChar.flatMap { $0 == 0 ? nil : str([UInt16(truncatingIfNeeded: $0)]) } ?? "•"
                let bFont = pf.bulletHasFont == true ? fontName(pf.bulletFont ?? -1) : nil
                let glyph = auto != nil ? autoNumLabel(numSchemes[lvl], numCounters[lvl]) : PptxFonts.mapBulletChar(ch, bFont)
                let bs = pf.bulletSize ?? 100
                let bSize = max(1, pf.bulletHasSize == true ? (bs > 0 ? firstSize * CGFloat(bs) / 100 : CGFloat(-bs)) : firstSize)
                let bCol = pf.bulletHasColor == true ? (pf.bulletColor.map(colorIndex) ?? firstColor) : firstColor
                let gap = leftMargin - indent
                let battrs: [NSAttributedString.Key: Any] = [.font: UIFont.systemFont(ofSize: bSize), .foregroundColor: UIColor(cgColor: OColor.cg(bCol))]
                let gw = NSAttributedString(string: glyph, attributes: battrs).size().width
                if gap > gw + 1 && indent >= 0 {
                    // الرمز عند موضع التعداد، والنص يبدأ عند الهامش (بعلامة جدولة)
                    ps.tabStops = [NSTextTab(textAlignment: .natural, location: leftMargin)]
                    sb.insert(NSAttributedString(string: glyph + "\t", attributes: battrs), at: 0)
                } else {
                    sb.insert(NSAttributedString(string: glyph + " ", attributes: battrs), at: 0)
                    if indent < 0 { ps.firstLineHeadIndent = max(0, leftMargin + indent) }
                }
            }
            let ls = pf.lineSpacing ?? 100
            if ls < 0 {
                let fixedH = CGFloat(-ls) / MU
                ps.minimumLineHeight = fixedH
                ps.maximumLineHeight = fixedH
            } else {
                // تباعد الأسطر بالنسبة يُطبَّق على كل سطر كما في PowerPoint
                let lk = (lineK > 0 ? lineK : 1) * max(0.5, CGFloat(ls) / 100)
                if abs(lk - 1) > 0.001 { ps.lineHeightMultiple = lk }
            }
            let rtl = pf.rtl == true || (!empty && PptxFonts.startsRtl(sb.string))
            ps.baseWritingDirection = rtl ? .rightToLeft : .leftToRight
            switch pf.align ?? 0 {
            case 1: ps.alignment = .center
            case 2: ps.alignment = .right
            case 3: ps.alignment = .justified
            default: ps.alignment = rtl ? .right : .left
            }
            sb.addAttribute(.paragraphStyle, value: ps, range: NSRange(location: 0, length: sb.length))
            let desired = ceil(sb.boundingRect(with: CGSize(width: CGFloat.greatestFiniteMagnitude, height: .greatestFiniteMagnitude),
                                               options: [.usesLineFragmentOrigin], context: nil).width)
            let width = wrap ? innerW : max(innerW, desired + 2)
            let height = ceil(sb.boundingRect(with: CGSize(width: width, height: .greatestFiniteMagnitude),
                                              options: [.usesLineFragmentOrigin], context: nil).height)
            func spc(_ v: Int?) -> CGFloat {
                guard let v = v else { return 0 }
                return v >= 0 ? firstSize * 1.2 * CGFloat(v) / 100 : CGFloat(-v) / MU
            }
            layouts.append(PptxRenderer.Para(text: sb, width: width, height: height, before: pi == 0 ? 0 : spc(pf.spaceBefore), after: spc(pf.spaceAfter)))
        }
        if layouts.isEmpty { return }
        let total = layouts.reduce(CGFloat(0)) { $0 + $1.before + $1.height + $1.after }
        let innerH = tr.height - insT - insB
        var y = tr.minY + insT
        switch anchor {
        case 1, 4, 7: y += (innerH - total) / 2
        case 2, 5, 8: y += innerH - total
        default: break
        }
        UIGraphicsPushContext(g)
        defer { UIGraphicsPopContext() }
        for l in layouts {
            y += l.before
            let x = tr.minX + insL + (wrap ? 0 : (innerW - l.width) / 2)
            l.text.draw(with: CGRect(x: x, y: y, width: l.width, height: l.height + 2), options: [.usesLineFragmentOrigin], context: nil)
            y += l.height + l.after
        }
    }
}

private extension Array where Element == UInt8 {
    subscript(safe i: Int) -> UInt8 { i >= 0 && i < count ? self[i] : 0 }
}
