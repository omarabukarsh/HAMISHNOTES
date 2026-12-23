import Foundation

// أسطر الصفحة: من صورتها أو من نص الملف.

enum ListMark {
    /// نقاط التعداد، ومنها ما يخزّنه وورد من خطي Symbol وWingdings.
    static let dots = "•●▪◦■○➢➤❖✧◆♦►▶▸‣∙\u{F0B7}\u{F0A7}\u{F0D8}\u{F076}\u{F0FC}\u{F06E}\u{F071}\u{F075}\u{F0E0}\u{F0A8}\u{F06C}\u{F09F}\u{F0BE}\u{F077}"
    /// علامات لها معنى تبقى كما هي: صح، ومربع الخيار.
    static let kept = "✓✔✗✘✕□☐❑❏❒▢☑"
    static let mark = rx("[" + dots + kept + "·-]|–|\\(?([A-Za-z]|[0-9]{1,2}|[٠-٩]{1,2}|[أ-ي])[).]")
    /// رقم بند عربي انعكست علامته في نص الملف: «.4» و«-2» و«3(».
    static let mirror = rx("[.)(-]\\p{Nd}{1,2}|\\p{Nd}{1,2}[(-]|[أبجدهو]-")
    static let numeric = rx("[(\\-−–+±<>≤≥~€$£]{0,2}\\d[\\d.,]*(?:[-–−/]\\d[\\d.,]*)?\\s?[%‰]?[)*†]?")
    static let optionLow = rx("^\\(?[a-z][).]")
    static let option = rx("^\\(?[a-eA-E][).]")
    static let numbered = rx("^[(]?(\\p{Nd}{1,3}|[a-zA-Zأ-ي])[.)\\-]$")
    static let glued = rx("^[(]?(\\p{Nd}{1,2})[.)\\-](?=\\p{L}).*")

    static func isMark(_ s: String) -> Bool { s.matches(mark) }
    static func isMirror(_ s: String) -> Bool { s.matches(mirror) }
    static func isNumbered(_ s: String) -> Bool { s.has(numbered) || s.has(glued) }
    static func isDot(_ s: String) -> Bool { s.unicodeScalars.count == 1 && (s.head.isIn(dots) || s.head.isIn("·-–")) }
    static func isKept(_ s: String) -> Bool { s.unicodeScalars.count == 1 && s.head.isIn(kept) }
    static func isNumber(_ s: String) -> Bool { s.hasDigit && s.matches(numeric) || s == "-" || s == "–" || s == "—" }

    /// نقطة ملتصقة بأول كلمة. «-Aspirin» و«-الأسبرين» في أول السطر، لا «-COOH» ولا «-ve».
    static func stuck(_ s: String) -> Bool {
        let u = Array(s.unicodeScalars)
        if u.count > 2 && (u[0].isIn(dots) || u[0].isIn(kept)) && (RichText.isLetter(u[1]) || RichText.isDigit(u[1])) { return true }
        if u.count <= 3 || !u[0].isIn("-–") { return false }
        return u[1].isUp && u[2].isLow || RichText.isArabic(u[1]) && RichText.isArabic(u[2])
    }
}

extension RichAnalyzer {
    func firstWord(_ ln: RLine) -> RichWord? { RichText.lineOrder(ln.words, ln.rtl).first }

    func clip(_ b: Bx, _ m: Pix) -> PxRect {
        let l = min(m.w - 1, max(0, Int(b.l))), t = min(m.h - 1, max(0, Int(b.t)))
        return PxRect(x: l, y: t, w: min(m.w - l, max(1, Int(b.w))), h: min(m.h - t, max(1, Int(b.h))))
    }

    // ---------- من الصورة ----------

    func imageLines(_ clean: Pix, _ ink: Pix, _ found: [Bx], _ base: [RichWord], _ exact: Bool) throws -> [RLine] {
        var out: [RLine] = []
        let boxes = found.filter { $0.w > 6 && $0.h > 8 }
        if boxes.isEmpty { return out }
        let h = boxes.map { $0.h }.middle
        // خطوط الجداول والمربعات تُمسح من نسخة القراءة، كي لا تدخل في قص السطر
        var hz = ink.open(Int(3 * h), 1)
        let vt = ink.open(1, Int(1.6 * h))
        // صفحة فيها صور بنص دقيق: ارتفاع السطر الوسيط صغير، فتبدو سيقان حروف العنوان الكبير خطوطًا. يُقاس كل خط بسطره
        let large = boxes.filter { $0.h > 1.2 * h }
        if !large.isEmpty {
            keepLetters(hz, large) { b, q in CGFloat(q.w) < 3 * b.h }
            keepLetters(vt, large) { b, q in CGFloat(q.h) < 1.6 * b.h }
        }
        hz.or(vt)
        hz = hz.dilate(5, 5)
        let text = ink.copy()
        text.set(0, where: hz)
        let img = clean.copy()
        img.set(255, where: hz)

        var used = [Bool](repeating: false, count: base.count)
        for bx in boxes {
            guard let t = nets.tight(text, bx), t.h >= 0.2 * h else { continue }
            let r = try nets.readLine(img, text, t)
            let mine = base.indices.filter { !used[$0] && bx.has(base[$0]) }
            let ar = r.arabic
            let arabic = ar >= 1 && r.conf >= 0.55 && ar * 3 >= r.latin
            let seen = mine.map { base[$0] }
            for i in mine { used[i] = true }
            func plain(_ q: ReadWord) -> RichWord { RichWord(q, bx.t, bx.b) }
            var words: [RichWord] = []
            if arabic && exact {
                words = placed(r.words.map { q in var o = plain(q); o.text = ArabicLayer.whole(q.text); return o }, seen)
            } else if arabic {
                let read = r.words.map { q -> RichWord in var o = plain(q); o.text = ArabicLayer.whole(latinFix(q.text, q, seen)); return o }
                words = try numbers(read, seen, img, text, split: false)
            } else if !seen.isEmpty {
                words = try numbers(seen, r.words.map(plain), img, text, split: true)
            } else if r.conf >= 0.6 { words = r.words.map(plain) }
            if arabic { words = try dropped(words, img, text, t) }
            // رأس سهم أو جزء خط ظنه الكاشف نصًا: حرف واحد متصل بخط يمتد خارج المستطيل
            if words.reduce(0, { $0 + $1.text.len }) <= 2 && partOfDrawing(ink, bx, t) { continue }
            if !words.isEmpty { out.append(RLine(words, arabic, bx, t)) }
        }
        // كلمات رأتها القراءة العادية خارج كل سطر مكشوف
        for g in base.indices.filter({ !used[$0] && base[$0].text.alnum >= 2 }).grouped({ base[$0].line }) {
            let ws = g.items.map { base[$0] }
            let bx = Bx.of(ws)
            if !found.contains(where: { $0.inter(bx) > 0.3 * bx.area }) { out.append(RLine(ws, false, bx)) }
        }
        return out
    }

    /// «المادة 400 من»: قراءة السطر العربي تُسقط الرقم أحيانًا، وحبره باقٍ في فراغ بين كلمتين. يُقرأ وحده مرتين.
    private func dropped(_ words: [RichWord], _ img: Pix, _ ink: Pix, _ line: Bx) throws -> [RichWord] {
        let s = words.sorted { $0.l < $1.l }
        let h = line.h
        var out: [RichWord] = []
        var loose = Set<RichWord>()
        for (p, q) in s.pairs {
            if q.l - p.r < 0.75 * h { continue }
            guard let gap = nets.tight(ink, Bx(p.r, line.t, q.l, line.b)), gap.w >= 0.3 * h, gap.h >= 0.35 * h else { continue }
            let c = Bx(max(p.r, gap.l - 0.12 * h), line.t, min(q.l, gap.r + 0.12 * h), line.b)
            let a = try nets.readNumber(img, ink, c)
            let b = try nets.readLine(img, ink, gap).joined
            func core(_ t: String) -> String { t.uKeep { RichText.isDigit($0) || $0.isIn(".,/-") }.strip(".,-/") }
            let n = core(a)
            if !n.hasDigit || n.len > 9 || a.letters > 0 { continue }
            let sure = core(b) == n
            if !sure && n.len == 1 { continue }
            let round = (a + b).uCount { $0.isIn("()") } >= 2
            var t = (a + b).contains("±") ? "±" + n : n
            if round { t = "(\(t))" }
            out.append(RichWord(t, Bx(gap.l, q.t, gap.r, q.b), doubt: !sure))
            // قوس الرقم وحده قُرئ كلمة
            if round { for x in [p, q] where x.text == "(" || x.text == ")" { loose.insert(x) } }
        }
        return out.isEmpty ? words : (s.filter { !loose.contains($0) } + out).sorted { $0.l < $1.l }
    }

    private static let glueNumber = rx("و?[0-9][0-9.,]*")

    /// أرقام الملف وإنجليزيّه مكان ما قُرئ في مواضعها من السطر العربي.
    private func placed(_ read: [RichWord], _ sure: [RichWord]) -> [RichWord] {
        if sure.isEmpty || read.isEmpty { return read }
        func over(_ a: RichWord, _ b: RichWord) -> CGFloat { min(a.r, b.r) - max(a.l, b.l) }
        func arabic(_ w: RichWord) -> Int { w.text.uCount { RichText.isArabic($0) && RichText.isLetter($0) } }
        func bare(_ t: String) -> String { t.uKeep { RichText.isLetter($0) || RichText.isDigit($0) }.lowercased() }
        func same(_ a: String, _ b: String) -> Bool {
            let u = b.uKeep { $0.value >= 0x621 && $0.value <= 0x64A && $0 != "و" }
            return u.len >= 2 && a.contains(u)
        }
        // موضع الكلمة في الملف خطأ أحيانًا (سطر من لغتين): في مكانها كلمة عربية واضحة، أو قُرئت هي نفسها في مكان آخر
        let good = sure.filter { q in
            let under = read.filter { over($0, q) > 0.5 * min(q.w, $0.w) }
            if under.contains(where: { arabic($0) >= 3 && !$0.text.hasDigit && over($0, q) > 0.6 * $0.w && !same($0.text, q.text) }) { return false }
            return !q.text.hasLatin || !read.contains { !under.contains($0) && bare($0.text) == bare(q.text) }
        }
        var rest: [RichWord] = []
        for w in read {
            let hit = good.filter { over(w, $0) > 0 }
            let covered = hit.reduce(CGFloat(0)) { $0 + over(w, $1) }
            let ar = arabic(w)
            if !hit.isEmpty && covered >= 0.5 * w.w && ar <= hit.reduce(0, { $0 + arabic($1) }) + 3 { continue }
            // رقم التصق بكلمة عربية وهو نفسه رقم الملف: يبقى حرفها وحده
            let d = w.text.uKeep(RichText.isDigit)
            var o = w
            if !d.isEmpty && ar > 0 {
                let known = hit.sorted { $0.r > $1.r }.map { $0.text.uKeep(RichText.isDigit) }.joined()
                if known.contains(d) { o.text = w.text.replacing(RichAnalyzer.glueNumber, "").strip("().,") }
            }
            if !o.text.isEmpty { rest.append(o) }
        }
        let fixed = good.map { q -> RichWord in
            let seen = read.filter { $0.cx > q.l && $0.cx < q.r }.sorted { $0.r > $1.r }.map { $0.text }.joined()
            var o = q
            o.text = ArabicLayer.unit(q.text, seen)
            o.t = read[0].t
            o.b = read[0].b
            o.line = 0
            return o
        }
        return (rest + fixed).sorted { $0.l < $1.l }
    }

    /// يقارن كل رقم في القراءة المعتمدة بالقراءة الأخرى للموضع نفسه («41» و«4.1»). عند الخلاف تحسم قراءة ثالثة مكبّرة،
    /// وإن لم توافق الأخرى حرفيًا يبقى الرقم كما قُرئ.
    /// split: القراءة الأخرى تعرف الفراغ حول الشرطة: «16 - 12» ثلاث كلمات، فيصح اتجاه المدى في السطر العربي.
    private func numbers(_ main: [RichWord], _ other: [RichWord], _ img: Pix, _ ink: Pix, split: Bool) throws -> [RichWord] {
        func plain(_ s: String) -> String {
            var o = ""
            for u in s.unicodeScalars {
                switch u {
                case "–", "−": o += "-"
                case "،": o += ","
                case "٫": o += "."
                default: o.unicodeScalars.append(u)
                }
            }
            return o.strip(".,:", start: false)
        }
        func number(_ s: String) -> Bool { s.hasDigit && s.letters == 0 }
        var out: [RichWord] = []
        for w in main {
            if !number(w.text) { out.append(w); continue }
            let same = other.filter { $0.cx > w.l && $0.cx < w.r }.sorted { $0.l < $1.l }
            // كلمة أخرى تمتد خارج هذا الرقم ليست قراءة له
            if same.isEmpty || same.contains(where: { $0.w > 1.3 * w.w || $0.text.letters > 0 }) { out.append(w); continue }
            let a = plain(w.text), b = plain(same.map { $0.text }.joined())
            var o = w
            if a != b {
                if !b.hasDigit { out.append(w); continue }
                let third = plain(try nets.readNumber(img, ink, Bx(w)))
                // ثلاث قراءات مختلفة: يبقى الرقم كما قُرئ ويُنبَّه المستخدم إليه
                if third != b {
                    o.doubt = third != a
                    out.append(o)
                    continue
                }
                o.text = b
            }
            if split && same.count == 3 && same[1].text.uAll({ $0.isIn("-–−") }) && number(same[0].text) && number(same[2].text) {
                for var q in same {
                    q.t = w.t
                    q.b = w.b
                    q.line = w.line
                    out.append(q)
                }
            } else { out.append(o) }
        }
        return out
    }

    /// كلمة إنجليزية داخل سطر عربي: القراءة العادية لها أدق، إن كانت للكلمة نفسها.
    private func latinFix(_ t: String, _ x: ReadWord, _ seen: [RichWord]) -> String {
        if t.letters < 3 || RichText.hasArabic(t) { return t }
        // علامة ظهرت على يسار الكلمة هي بعدها في السطر العربي
        let core = t.strip(".,:", end: false)
        if core.len < t.len {
            let q = latinFix(core, x, seen)
            return q.tail.isIn(".,:") ? q : q + String(t.unicodeScalars.prefix(t.unicodeScalars.count - core.unicodeScalars.count))
        }
        func fits(_ q: RichWord) -> Bool { min(q.r, x.r) - max(q.l, x.l) > 0.6 * max(q.w, x.r - x.l) }
        guard let m = seen.filter(fits).max(by: { $0.text.len < $1.text.len })?.text else { return t }
        let d = editDistance(Array(m.lowercased().unicodeScalars), Array(t.lowercased().unicodeScalars))
        return Double(d) <= 0.34 * Double(max(m.len, t.len)) ? m : t
    }

    /// يزيل من قناع الخطوط ما هو جزء من حرف في سطر كبير.
    private func keepLetters(_ mask: Pix, _ boxes: [Bx], _ letter: (Bx, Part) -> Bool) {
        let lab = mask.parts()
        for i in lab.ids {
            let q = lab.all[i]
            let cx = CGFloat(q.x) + CGFloat(q.w) / 2, cy = CGFloat(q.y) + CGFloat(q.h) / 2
            if !boxes.contains(where: { $0.has(cx, cy) && letter($0, q) }) { continue }
            for y in q.y...q.b { for x in q.x...q.r where lab.p[y * lab.w + x] == Int32(i) { mask.p[y * mask.w + x] = 0 } }
        }
    }

    private func partOfDrawing(_ ink: Pix, _ bx: Bx, _ own: Bx) -> Bool {
        let g = bx.grow(bx.h)
        let x = min(ink.w - 2, max(0, Int(g.l))), y = min(ink.h - 2, max(0, Int(g.t)))
        let r = PxRect(x: x, y: y, w: min(ink.w - x, max(2, Int(g.w))), h: min(ink.h - y, max(2, Int(g.h))))
        let lab = ink.parts(r)
        func out(_ p: Part) -> CGFloat {
            let q = Bx(p)
            let l = q.l + CGFloat(x), rr = q.r + CGFloat(x), t = q.t + CGFloat(y), b = q.b + CGFloat(y)
            return max(max(bx.l - l, rr - bx.r), max(bx.t - t, b - bx.b))
        }
        // خط جدول قريب ليس جزءًا من الحرف: يجب أن يمر الخط بحبر الكلمة نفسها
        let l = min(r.w - 1, max(0, Int(own.l) - x)), t = min(r.h - 1, max(0, Int(own.t) - y))
        let w = min(r.w - l, max(1, Int(own.w))), hh = min(r.h - t, max(1, Int(own.h)))
        var ids = Set<Int32>()
        for yy in t..<(t + hh) { for xx in l..<(l + w) { ids.insert(lab.p[yy * r.w + xx]) } }
        return ids.contains { $0 > 0 && out(lab.all[Int($0)]) > 0.4 * bx.h }
    }

    /// سماكة خط كل سطر نسبةً إلى ارتفاعه: بها يُعرف السطر الغامق.
    func weigh(_ gray: Pix, _ lines: [RLine]) {
        let bold = gray.ink(32)
        let thin = bold.erode(3, 3)
        for ln in lines {
            // كل كلمة وحدها والوسيط: خط تحت بعض الكلمات أو زخرفة خلفها لا يغيّر الحكم
            let v: [CGFloat] = ln.words.filter { $0.text.alnum >= 2 }.compactMap { q in
                let c = clip(Bx(q), bold)
                let a = bold.count(c)
                // كتابة فاتحة على خلفية داكنة: المحسوب خلفيتها
                if Double(a) > 0.45 * Double(c.area) { return nil }
                let inner = thin.count(c)
                return 2 * CGFloat(a) / CGFloat(max(1, a - inner)) / q.h
            }
            ln.weight = v.middle
        }
        // الغامق بالمقارنة بسطور الصفحة العادية؛ صفحة كلها غامقة لا يميّز فيها شيئًا
        let ws = lines.map { $0.weight }.filter { $0 > 0 }.sorted()
        if ws.count < 3 { return }
        let normal = ws[ws.count / 4]
        for ln in lines { ln.strong = ln.weight > 1.28 * normal && ln.weight > 0.115 }
    }

    /// نقطة تعداد مرسومة قبل بداية السطر.
    func bulletBefore(_ ink: Pix, _ ln: RLine, _ h: CGFloat) -> Bool {
        guard let first = ln.rtl ? ln.words.max(by: { $0.r < $1.r }) : ln.words.min(by: { $0.l < $1.l }) else { return false }
        if first.text.unicodeScalars.count == 1 && first.text.head.isIn("•●▪◦■·") {
            ln.words = ln.words.filter { $0 != first }
            return !ln.words.isEmpty
        }
        // «a low hill»: أداة التنكير في أول السطر شكل صغير يشبه النقطة
        if first.text == "a" { return false }
        // أول شكل من جهة بداية السطر (قد يقع داخل مستطيل السطر أو قبله)
        let x0 = ln.rtl ? ln.inkBox.r - 1.6 * h : ln.inkBox.l - 2 * h
        let rx = min(ink.w - 2, max(0, Int(x0))), ry = min(ink.h - 2, max(0, Int(ln.box.t)))
        let r = PxRect(x: rx, y: ry, w: min(Int(3.6 * h), ink.w - rx), h: min(Int(ln.box.h), ink.h - ry))
        if r.w < 4 || r.h < 4 { return false }
        let lab = ink.parts(r)
        let cs = lab.ids.map { lab.all[$0] }.filter { $0.area >= 6 }
        let s = ln.rtl ? cs.sorted { $0.r > $1.r } : cs.sorted { $0.x < $1.x }
        if s.count < 2 { return false }
        let c = s[0], q = s[1]
        let gap = CGFloat(ln.rtl ? c.x - (q.x + q.w) : q.x - (c.x + c.w))
        let w = CGFloat(c.w), hh = CGFloat(c.h), cy = c.cy / CGFloat(r.h)
        func small(_ v: CGFloat) -> Bool { v >= 0.1 * h && v <= 0.45 * h }
        let ratio = w / hh
        let round = small(w) && small(hh) && ratio >= 0.7 && ratio <= 1.4 && CGFloat(c.area) > 0.62 * w * hh && cy >= 0.3 && cy <= 0.75
        if !round || gap < 0.22 * h { return false }
        // النقطة نفسها قد تُقرأ حرفًا: تُزال من الكلمة الأولى
        let lead = first.text.strip("•·.-●°*", end: false)
        if lead != first.text {
            ln.words = ln.words.compactMap { x in
                if x != first { return x }
                if lead.isEmpty { return nil }
                var o = x
                o.text = lead
                return o
            }
        }
        return !ln.words.isEmpty
    }

    // ---------- من نص الملف ----------

    private static let ties = "ffi|ffl|ff|fi|fl|ft|tt|ti|tf|ty|fy|tty|Th"
    private static func quote(_ s: String) -> String { NSRegularExpression.escapedPattern(for: s) }

    private func seenText(_ bgr: Pix, _ ink: Pix, _ b: Bx) throws -> String? {
        guard let t = nets.tight(ink, b) else { return nil }
        return try nets.readLine(bgr, ink, t).joined
    }

    /// «O?cer»: أحرف ملتصقة بلا نص في الملف، تُعرف من صورة الكلمة.
    func joined(_ bgr: Pix, _ ink: Pix, _ w: RichWord) throws -> String {
        let t = w.text
        if t.uCount({ $0.isLatin }) < 2 || t.uAny({ $0.value >= 0x590 && $0.value != 0xFFFD }) { return t.uKeep { $0.value >= 32 } }
        let bx = Bx(w)
        let got = try seenText(bgr, ink, bx.pad(bx.h * 0.15, bx.h * 0.12)) ?? ""
        var shape = ""
        for u in t.unicodeScalars { shape += RichAnalyzer.unknown(u) ? "(ffi|ffl|ff|fi|fl|ft|tt|ti|tf|Th)" : RichAnalyzer.quote(String(u)) }
        guard let m = got.groups(rx(shape, .caseInsensitive)) else { return t.uKeep { !RichAnalyzer.unknown($0) } }
        var k = 0
        var out = ""
        for u in t.unicodeScalars { if RichAnalyzer.unknown(u) { k += 1; out += m[k] } else { out.unicodeScalars.append(u) } }
        return out
    }

    /// «certi» و«Je»: أحرف ملتصقة لا يذكرها الملف أصلًا، يدل عليها حبر ملاصق للكلمة بلا نص. لا يُقبل إلا ما يكمل الكلمة نفسها.
    func ligatures(_ bgr: Pix, _ ink: Pix, _ base: [RichWord]) throws -> [RichWord] {
        func latin(_ q: RichWord) -> Bool { q.text.hasLatin && q.text.uAll { $0.value < 0x590 } }
        if !base.contains(where: latin) { return base }
        var gone = Set<Int>()
        var made: [Int: RichWord] = [:]
        var tries = 0
        let rows = base.indices.grouped { base[$0].line }.map { g in g.items.sorted { base[$0].l < base[$1].l } }
        // عمود حبر في وسط ارتفاع السطر
        func dark(_ q: RichWord, _ x: Int) -> Bool {
            for k in 0..<24 {
                let y = Int(q.t + q.h * (0.22 + 0.5 * CGFloat(k) / 24))
                if ink.p[min(ink.h - 1, max(0, y)) * ink.w + x] != 0 { return true }
            }
            return false
        }
        /// آخر عمود حبر قبل فراغ، من طرف الكلمة إلى الخارج.
        func reach(_ q: RichWord, _ from: Int, _ to: Int, _ step: Int) -> CGFloat {
            var end = from, blank = 0, x = from
            while (step > 0 ? x < to : x > to) && CGFloat(blank) < 0.16 * q.h {
                if dark(q, x) { end = x; blank = 0 } else { blank += 1 }
                x += step
            }
            return CGFloat(end)
        }
        // نص قراءة آلية قديمة: الحبر الزائد كثير ولا تفسير له
        func enough(_ n: Int) -> Bool { tries >= n && made.count * 3 < tries }
        for row in rows { for (i, k) in row.enumerated() {
            let q = base[k]
            if gone.contains(k) || !latin(q) || !RichText.isLetter(q.text.tail) { continue }
            if enough(10) { break }
            let hh = q.h
            let next = i + 1 < row.count ? row[i + 1] : -1
            let to = min(q.r + 1.3 * hh, next < 0 ? .infinity : base[next].l)
            if hh < 8 || to - q.r < 0.28 * hh || to >= CGFloat(ink.w) { continue }
            let from = Int(q.r) + 1, near = Int(q.r + 0.16 * hh)
            if from > near || !(from...near).contains(where: { dark(q, min(ink.w - 1, $0)) }) { continue }
            let end = reach(q, from, Int(to), 1)
            if end - q.r < 0.25 * hh || end - q.r > 1.15 * hh { continue }
            var rest: RichWord?
            if next >= 0 {
                let n = base[next]
                if n.l - end < 0.16 * hh && latin(n) && n.text.head.isLow { rest = n }
            }
            tries += 1
            let bx = Bx(q.l, q.t, rest?.r ?? end, q.b)
            guard let got = try seenText(bgr, ink, bx.pad(hh * 0.1, hh * 0.08)) else { continue }
            let tail = rest?.text ?? ""
            let re = rx(RichAnalyzer.quote(q.text) + "(" + RichAnalyzer.ties + ")" + RichAnalyzer.quote(tail))
            guard let m = got.groups(re) else { continue }
            var o = q
            o.text = q.text + m[1] + tail
            o.r = bx.r
            made[k] = o
            if rest != nil { gone.insert(next) }
        } }
        // «me» و«on»: الأحرف الساقطة في أول الكلمة («time»)
        if !made.isEmpty || tries < 10 {
            for row in rows { for (i, k) in row.enumerated() {
                let q = base[k]
                if gone.contains(k) || made[k] != nil || !latin(q) || !q.text.head.isLow || q.text.uAny(RichAnalyzer.unknown) { continue }
                if enough(20) { break }
                let hh = q.h
                let before = i > 0 ? (made[row[i - 1]] ?? base[row[i - 1]]).r : 0
                let from = max(q.l - 1.3 * hh, before)
                if hh < 8 || q.l - from < 0.28 * hh || q.l >= CGFloat(ink.w) { continue }
                let near = Int(q.l) - 1, far = max(0, Int(q.l - 0.16 * hh))
                if far > near || !(far...near).contains(where: { dark(q, $0) }) { continue }
                let end = reach(q, near, Int(from), -1)
                if q.l - end < 0.25 * hh || q.l - end > 1.15 * hh { continue }
                tries += 1
                guard let got = try seenText(bgr, ink, Bx(end, q.t, q.r, q.b).pad(hh * 0.1, hh * 0.08)) else { continue }
                guard let m = got.groups(rx("^(" + RichAnalyzer.ties + ")" + RichAnalyzer.quote(q.text))) else { continue }
                var o = q
                o.text = m[1] + q.text
                o.l = end
                made[k] = o
            } }
        }
        return made.isEmpty ? base : base.indices.filter { !gone.contains($0) }.map { made[$0] ?? base[$0] }
    }

    /// «1 4 T H   M A R C H»: حروف متباعدة للزينة تعود كلمات.
    func spelled(_ base: [RichWord]) -> [RichWord] {
        var out = base
        func one(_ q: RichWord) -> Bool { q.text.len == 1 }
        for g in base.grouped({ $0.line }) {
            let row = g.items.sorted { $0.l < $1.l }
            var i = 0
            while i < row.count {
                var j = i
                while j + 1 < row.count && one(row[j]) && one(row[j + 1]) && row[j + 1].l - row[j].r < 1.6 * row[j].h { j += 1 }
                let run = Array(row[i...j])
                i = j + 1
                if run.count < 7 || run.contains(where: { RichText.isArabic($0.text.head) }) { continue }
                let letters = run.filter { RichText.isLetter($0.text.head) }.count
                if letters < 4 && !(run.count >= 9 && run.contains { $0.text == ":" }) { continue }
                let gaps = run.pairs.map { $0.1.l - $0.0.r }
                let usual = gaps.middle
                var parts = [[run[0]]]
                for (k, q) in run.dropFirst().enumerated() {
                    if gaps[k] > usual * 1.5 + 0.08 * q.h { parts.append([q]) } else { parts[parts.count - 1].append(q) }
                }
                if !parts.contains(where: { $0.count >= 3 }) { continue }
                let old = Set(run)
                out = out.filter { !old.contains($0) } + parts.map { p in
                    var o = p[0]
                    let b = Bx.of(p)
                    o.text = p.map { $0.text }.joined()
                    o.r = p[p.count - 1].r
                    o.t = b.t
                    o.b = b.b
                    return o
                }
            }
        }
        return out
    }

    /// أرقام صفحات الفهرس في طرف السطر، بعيدة عن عناوينها: تعود كل واحدة إلى سطرها.
    func contents(_ lines: inout [RLine], _ h: CGFloat) {
        let nums = lines.filter { $0.words.count == 1 && $0.text.len <= 4 && !$0.text.isEmpty && $0.text.uAll { $0.isPlainDigit } }
        if nums.count < 4 { return }
        var done: [RLine] = []
        func isDone(_ l: RLine) -> Bool { done.contains { $0 === l } }
        for n in nums {
            if isDone(n) { continue }
            let col = nums.filter { !isDone($0) && abs($0.box.r - n.box.r) < 0.8 * h }.sorted { $0.box.cy < $1.box.cy }
            let v = col.map { Int($0.text) ?? 0 }
            if col.count < 4 || v.first == v.last || v.pairs.contains(where: { $0.1 < $0.0 }) { continue }
            // في السطر عنوان واحد لا غير، وكلها في جهة واحدة من الأرقام
            var pairs: [(num: RLine, title: RLine)] = []
            for q in col {
                let o = lines.filter { $0 !== q && $0.box.overY(q.box) > 0.4 * min($0.box.h, q.box.h) }
                if o.count == 1 && o[0].text.letters >= 3 { pairs.append((q, o[0])) }
            }
            let sides = Set(pairs.map { $0.title.box.r <= $0.num.box.l })
            if Double(pairs.count) < 0.8 * Double(col.count) || sides.count != 1 { continue }
            for (q, o) in pairs {
                guard let at = lines.firstIndex(where: { $0 === o }) else { continue }
                let ln = RLine((o.words + q.words).sorted { $0.l < $1.l }, o.arabic, nil, o.inkBox)
                ln.entry = true
                lines[at] = ln
                lines.removeAll { $0 === q }
                done.append(q)
            }
        }
    }

    /// نص الملف: السطر الواحد قد يضم عمودين متقابلين، فيُقسم عند كل فراغ كبير.
    func typedLines(_ base: [RichWord]) -> [RLine] {
        var out: [RLine] = []
        let rows = base.grouped { $0.line }.map { g in g.items.sorted { $0.l < $1.l } }
        struct Gap { var l: CGFloat; var r: CGFloat; var y: CGFloat }
        var wide: [Gap] = []
        for s in rows {
            var right = s[0].r
            for (p, q) in s.pairs {
                if q.l - right > 1.1 * min(q.h, p.h) { wide.append(Gap(l: right, r: q.l, y: q.cy)) }
                right = max(right, q.r)
            }
        }
        func crosses(_ x: CGFloat, _ q: RichWord) -> Bool { x > q.l && x < q.r }
        // سطر في عمود يكاد يلامس العمود المجاور: الفراغ نفسه واسع في أسطر قريبة ولا تقطعه كلمة منها
        func gutter(_ l: CGFloat, _ r: CGFloat, _ y: CGFloat, _ hh: CGFloat) -> Bool {
            let x = (l + r) / 2
            let near = wide.filter { x > $0.l && x < $0.r && abs($0.y - y) < 8 * hh && abs($0.y - y) > 0.5 * hh }.count
            return near >= 2 && !base.contains { crosses(x, $0) && abs($0.cy - y) < 4 * hh }
        }
        // فراغ واسع وسط سطر، وكلمات السطرين المجاورين تعبر مكانه: سطر مشدود لا عمودان
        func crossed(_ l: CGFloat, _ r: CGFloat, _ y: CGFloat, _ hh: CGFloat, _ even: Bool) -> Bool {
            let x = (l + r) / 2
            if r - l > 3.2 * hh || wide.contains(where: { x > $0.l && x < $0.r && abs($0.y - y) < 4 * hh && abs($0.y - y) > 0.5 * hh }) { return false }
            let over = base.filter { crosses(x, $0) && abs($0.cy - y) < 3.4 * hh && abs($0.cy - y) > 0.5 * hh && $0.text.letters > 0 }
            let both = over.contains { $0.cy < y } && over.contains { $0.cy > y }
            if Set(over.map { $0.line }).count >= 2 && (both || over.count >= 3) { return true }
            return even && over.contains { abs($0.cy - y) < 1.9 * hh }
        }
        // العمودان المتقابلان أولًا، كي يُنظر إلى سطر كل عمود وحده
        var segs: [[RichWord]] = []
        for s in rows {
            var part = [s[0]]
            var p = s[0]
            for q in s.dropFirst() {
                let hh = min(q.h, p.h)
                if q.l - p.r > 0.45 * hh && gutter(p.r, q.l, q.cy, hh) {
                    segs.append(part)
                    part = []
                    p = q
                }
                part.append(q)
                if q.r > p.r { p = q }
            }
            segs.append(part)
        }
        func most(_ g: [CGFloat]) -> CGFloat { g.max() ?? 0 }
        func least(_ g: [CGFloat]) -> CGFloat { g.min() ?? 0 }
        // أسطر متصلة بلا فراغ واسع: بها يُعرف عرض الفقرة (أو واسعة قليلًا متساوية كلها: سطر مشدود بدوره)
        let solid = segs.filter { s in
            if s.count < 4 { return false }
            let g = s.pairs.map { p, q in (q.l - p.r) / min(q.h, p.h) }
            return most(g) <= 1.1 || s.count >= 5 && most(g) <= 1.6 && most(g) < 1.35 * least(g)
        }.map { Bx.of($0) }
        func wordy(_ s: [RichWord]) -> Int { s.filter { $0.text.letters >= 2 }.count }
        // سطر قليل الكلمات شُدّ إلى حافتي الفقرة: فراغاته واسعة لكنها متساوية، وفوقه أو تحته سطر بالحافتين نفسيهما
        func stretched(_ s: [RichWord]) -> Bool {
            if s.count < 2 || Double(wordy(s)) < 0.6 * Double(s.count) { return false }
            let gaps = s.pairs.map { p, q in q.l - p.r }
            if most(gaps) > 1.7 * max(1, least(gaps)) { return false }
            let hh = s.map { $0.h }.middle
            let l = s[0].l, r = s.high { $0.r }
            let y = s.reduce(CGFloat(0)) { $0 + $1.cy } / CGFloat(s.count)
            // كلمات كثيرة بفراغ واحد تمامًا: يكفي أن حافتيها حافتا الفقرات القريبة
            let reach: CGFloat = s.count >= 4 && most(gaps) < 1.15 * least(gaps) ? 9 : 2.6
            return solid.contains { b in
                let d = abs(b.cy - y)
                return d >= 0.5 * hh && d <= reach * hh && abs(b.r - r) < 0.5 * hh && b.l < l + 0.5 * hh && b.l > l - 3 * hh
            }
        }
        for s in segs {
            if stretched(s) { out.append(RLine(s, RichText.isRtl(s))); continue }
            // فراغات كثيرة متساوية: سطر مشدود، ويكفيه سطر مجاور واحد يعبرها
            let g = s.pairs.map { p, q in q.l - p.r }
            let even = s.count >= 4 && least(g) > 0 && most(g) < 1.35 * least(g) && wordy(s) >= s.count - 1
            var cur = [s[0]]
            var p = s[0]
            for q in s.dropFirst() {
                let hh = min(q.h, p.h)
                if q.l - p.r > 1.1 * hh && !crossed(p.r, q.l, q.cy, hh, even) {
                    out.append(RLine(cur, RichText.isRtl(cur)))
                    cur = []
                    p = q
                }
                cur.append(q)
                if q.r > p.r { p = q }
            }
            out.append(RLine(cur, RichText.isRtl(cur)))
        }
        // علامة القائمة قد يفصلها عن نصها فراغ واسع أو خط أصغر: تُضم إلى سطرها
        func marked(_ l: RLine) -> Bool { l.words.count == 1 && ListMark.isMark(l.words[0].text) }
        for m in out where marked(m) || m.words.count == 1 && ListMark.isMirror(m.words[0].text) {
            var best: (line: RLine, gap: CGFloat)?
            for o in out where o !== m && (o.rtl || marked(m)) && !marked(o) && o.box.overY(m.box) > 0.5 * min(o.box.h, m.box.h) {
                let gap = o.rtl ? m.box.l - o.box.r : o.box.l - m.box.r
                if gap > -0.2 * o.box.h && gap < 3.5 * o.box.h && gap < best?.gap ?? .infinity { best = (o, gap) }
            }
            guard let near = best?.line, let k = out.firstIndex(where: { $0 === near }) else { continue }
            out[k] = RLine(near.words + [m.words[0]], near.arabic)
            out.removeAll { $0 === m }
        }
        return out
    }
}
