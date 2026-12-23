import Foundation
import PDFKit
import UIKit
import Vision

// كلمات صفحة PDF: من طبقة النص، أو بالقراءة الضوئية للصفحات الممسوحة.
extension TextLayout {
    // ---------- كلمات الصفحة ----------

    /// كلمات صفحة PDF من طبقة النص، بإحداثيات نسبية لعرض الصفحة (الأصل أعلى اليسار).
    /// مقاس الصفحة كما تُعرض (بعد تدويرها).
    static func displaySize(_ page: PDFPage) -> CGSize {
        let b = page.bounds(for: .cropBox)
        return (page.rotation % 180) != 0 ? CGSize(width: b.height, height: b.width) : b.size
    }

    /// مستطيل من إحداثيات ملف PDF إلى إحداثيات العرض (بعد تدوير الصفحة، الأصل أعلى اليسار) بالنقاط.
    static func displayRect(_ r: CGRect, page: PDFPage) -> CGRect {
        let b = page.bounds(for: .cropBox)
        let rot = ((page.rotation % 360) + 360) % 360
        func map(_ p: CGPoint) -> CGPoint {
            let u = p.x - b.minX, v = p.y - b.minY
            switch rot {
            case 90: return CGPoint(x: v, y: u)
            case 180: return CGPoint(x: b.width - u, y: v)
            case 270: return CGPoint(x: b.height - v, y: b.width - u)
            default: return CGPoint(x: u, y: b.height - v)
            }
        }
        let a = map(CGPoint(x: r.minX, y: r.minY)), c = map(CGPoint(x: r.maxX, y: r.maxY))
        return CGRect(x: min(a.x, c.x), y: min(a.y, c.y), width: abs(a.x - c.x), height: abs(a.y - c.y))
    }

    /// الكلمات من تحديد كل كلمة كاملة: مواضع الحروف المفردة في PDFKit لا توافق ترتيب النص (لا تعدّ نهايات الأسطر،
    /// وهي في العربية بترتيب الرسم لا القراءة)، أما موضع مدى من الحروف فصحيح.
    static func pdfWords(_ page: PDFPage) -> [OcrWord] {
        // صفحة حُرّر مستندها يختلف ترتيب نصها عن مواضعه.
        // نص يضيفه النظام لصفحة ممسوحة أثناء عرضها: طلب مواضعه يُسقط التطبيق
        guard page.document != nil, hasFonts(page), let str = page.string, page.numberOfCharacters > 0 else { return [] }
        let chars = Array(str.utf16)
        let W = max(1, displaySize(page).width)
        let styled = page.attributedString
        var glyphs: [CGRect]?
        /// خطوط الرياضيات وبعض الخطوط المضمّنة ارتفاع سطرها مبالغ فيه فتتداخل الصفوف: يُحصر بحجم الخط حول الحروف.
        func fit(_ r: CGRect, _ size: CGFloat) -> CGRect {
            guard size > 0, r.height > 1.25 * size else { return r }
            let all = glyphs ?? (0..<page.numberOfCharacters).map { page.characterBounds(at: $0) }
            glyphs = all
            let own = all.filter { !$0.isNull && $0.width > 0 && $0.height > 0 && r.contains(CGPoint(x: $0.midX, y: $0.midY)) }
            guard let top = own.map({ $0.maxY }).max(), let low = own.map({ $0.minY }).min(), top - low <= 1.4 * size else { return r }
            return CGRect(x: r.minX, y: (top + low - size) / 2, width: r.width, height: size)
        }
        var words: [OcrWord] = []
        var line = 0, from = -1
        var last: CGRect?
        for (range, row) in wordRanges(chars) {
            guard let sel = page.selection(for: range) else { continue }
            if row != from { if from >= 0 { line += 1 }; from = row; last = nil }
            var size: CGFloat = 0
            if let a = styled, range.location < a.length, let f = a.attribute(.font, at: range.location, effectiveRange: nil) as? UIFont { size = f.pointSize }
            var parts = [(plainForms(String(utf16CodeUnits: Array(chars[range.location..<range.location + range.length]), count: range.length)), sel.bounds(for: page))]
            // كلمة ملتصقة من سطرين (بلا مسافة ولا سطر جديد في النص)
            if size > 0, parts[0].1.height > 1.9 * size {
                let rows = sel.selectionsByLine()
                if rows.count > 1 { parts = rows.map { (plainForms(($0.string ?? "").trimmingCharacters(in: .whitespacesAndNewlines)), $0.bounds(for: page)) } }
            }
            for (text, raw) in parts where !text.isEmpty && !raw.isNull && raw.width > 0 && raw.height > 0 {
                // بإحداثيات العرض: الصفحة المدوَّرة تُلتقط كلماتها في مكانها الصحيح
                let b = displayRect(fit(raw, size), page: page)
                // قفزة رأسية كبيرة دون سطر جديد في النص = سطر آخر، وفراغ واسع = خلية أو عمود آخر
                if let q = last, abs(b.midY - q.midY) > b.height * 0.8 || wideGap(q, b) { line += 1 }
                last = b
                words.append(OcrWord(text: text, l: b.minX / W, t: b.minY / W, r: b.maxX / W, b: b.maxY / W, line: line))
            }
        }
        return untangled(words)
    }

    /// فراغ أفقي أوسع مما بين كلمات سطر واحد (ولو كان مضبوط الطرفين).
    static func wideGap(_ a: CGRect, _ b: CGRect, _ k: CGFloat = 2.2) -> Bool { max(b.minX - a.maxX, a.minX - b.maxX) > k * max(a.height, b.height) }

    /// في الصفحة نص حقيقي من الملف (لا قراءة النظام لصورتها).
    static func hasText(_ page: PDFPage) -> Bool {
        hasFonts(page) && (page.string ?? "").trimmingCharacters(in: .whitespacesAndNewlines).count > 20
    }

    /// في الصفحة خطوط، أي نص حقيقي. الصفحة الممسوحة قد يعطي النظام نصًا لها قرأه من صورتها، وليس فيها خط واحد.
    static func hasFonts(_ page: PDFPage) -> Bool {
        guard let d = page.pageRef?.dictionary else { return true }
        func search(_ res: CGPDFDictionaryRef, _ depth: Int) -> Bool {
            var fonts: CGPDFDictionaryRef?
            if CGPDFDictionaryGetDictionary(res, "Font", &fonts), let f = fonts, CGPDFDictionaryGetCount(f) > 0 { return true }
            var forms: CGPDFDictionaryRef?
            guard depth < 4, CGPDFDictionaryGetDictionary(res, "XObject", &forms), let x = forms else { return false }
            var hit = false
            CGPDFDictionaryApplyBlock(x, { _, obj, _ in
                var st: CGPDFStreamRef?
                guard CGPDFObjectGetValue(obj, .stream, &st), let s = st, let sd = CGPDFStreamGetDictionary(s) else { return true }
                var inner: CGPDFDictionaryRef?
                if CGPDFDictionaryGetDictionary(sd, "Resources", &inner), let r = inner, search(r, depth + 1) { hit = true }
                return !hit
            }, nil)
            return hit
        }
        // الموارد قد تكون موروثة من مجموعة الصفحات
        var node: CGPDFDictionaryRef? = d
        for _ in 0..<20 {
            guard let n = node else { break }
            var res: CGPDFDictionaryRef?
            if CGPDFDictionaryGetDictionary(n, "Resources", &res), let r = res { return search(r, 0) }
            var up: CGPDFDictionaryRef?
            node = CGPDFDictionaryGetDictionary(n, "Parent", &up) ? up : nil
        }
        return false
    }

    /// القراءة الضوئية في الخلفية: صفحة بعد صفحة لكل المستندات المفتوحة، فلا تتزاحم.
    static let ocrQueue = DispatchQueue(label: "hamish.ocr", qos: .utility)

    /// كلمات صورة الصفحة بالقراءة الضوئية (Vision)، بإحداثيات نسبية لعرض الصفحة.
    static func ocrWords(_ page: PDFPage) -> [OcrWord] {
        let b = CGRect(origin: .zero, size: displaySize(page))
        let scale: CGFloat = 2.5
        let img = page.thumbnail(of: CGSize(width: b.width * scale, height: b.height * scale), for: .cropBox)
        guard let cg = img.cgImage else { return [] }
        let req = VNRecognizeTextRequest()
        req.recognitionLevel = .accurate
        req.usesLanguageCorrection = true
        let supported = (try? req.supportedRecognitionLanguages()) ?? []
        req.recognitionLanguages = ["ar-SA", "en-US"].filter { supported.contains($0) }
        try? VNImageRequestHandler(cgImage: cg, options: [:]).perform([req])
        let aspect = b.height / max(1, b.width)
        var out: [OcrWord] = []
        var li = -1
        for o in req.results ?? [] {
            li += 1
            var last: CGRect?
            guard let cand = o.topCandidates(1).first else { continue }
            let s = cand.string
            var idx = s.startIndex
            for part in s.split(separator: " ", omittingEmptySubsequences: true) {
                guard let range = s.range(of: part, range: idx..<s.endIndex) else { continue }
                idx = range.upperBound
                let box = (try? cand.boundingBox(for: range))?.boundingBox ?? o.boundingBox
                let r = CGRect(x: box.minX, y: (1 - box.maxY) * aspect, width: box.width, height: box.height * aspect)
                // قد يجمع القارئ سطري عمودين متجاورين في سطر واحد (ومربعاته أعلى من الحروف)
                if let q = last, wideGap(q, r, 1.5) { li += 1 }
                last = r
                out.append(OcrWord(text: String(part), l: r.minX, t: r.minY, r: r.maxX, b: r.maxY, line: li))
            }
        }
        return out
    }
}

