import Foundation
import PDFKit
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

    static func pdfWords(_ page: PDFPage) -> [OcrWord] {
        let n = page.numberOfCharacters
        guard n > 0, let str = page.string else { return [] }
        let chars = Array(str.utf16)
        let W = max(1, displaySize(page).width)
        var words: [OcrWord] = []
        var cur = ""
        var rect = CGRect.null
        var line = 0
        var lastMidY: CGFloat? = nil
        func flush() {
            if !cur.trimmingCharacters(in: .whitespaces).isEmpty && !rect.isNull {
                words.append(OcrWord(text: cur, l: rect.minX / W, t: rect.minY / W, r: rect.maxX / W, b: rect.maxY / W, line: line))
            }
            cur = ""
            rect = .null
        }
        // مواضع الحروف في PDFKit لا تعدّ نهايات الأسطر التي يضيفها هو إلى النص
        let boxes = (0..<n).map { page.characterBounds(at: $0) }
        let skips = skipsBreaks(chars, boxes)
        var breaks = 0
        for i in 0..<chars.count {
            let u = chars[i]
            let s = String(utf16CodeUnits: [u], count: 1)
            if u == 10 || u == 13 {
                flush()
                line += 1
                lastMidY = nil
                if skips { breaks += 1 }
                continue
            }
            if s.trimmingCharacters(in: .whitespaces).isEmpty {
                flush()
                continue
            }
            guard boxes.indices.contains(i - breaks) else { break }
            let raw = boxes[i - breaks]
            if raw.isEmpty || raw.width <= 0 { cur += s; continue }
            // بإحداثيات العرض: الصفحة المدوَّرة تُلتقط كلماتها في مكانها الصحيح
            let b = displayRect(raw, page: page)
            // قفزة رأسية كبيرة دون سطر جديد في النص = سطر آخر
            if let m = lastMidY, abs(b.midY - m) > b.height * 0.8 {
                flush()
                line += 1
            }
            lastMidY = b.midY
            cur += s
            rect = rect.union(b)
        }
        flush()
        return words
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
        for (li, o) in (req.results ?? []).enumerated() {
            guard let cand = o.topCandidates(1).first else { continue }
            let s = cand.string
            var idx = s.startIndex
            for part in s.split(separator: " ", omittingEmptySubsequences: true) {
                guard let range = s.range(of: part, range: idx..<s.endIndex) else { continue }
                idx = range.upperBound
                let box = (try? cand.boundingBox(for: range))?.boundingBox ?? o.boundingBox
                out.append(OcrWord(text: String(part), l: box.minX, t: (1 - box.maxY) * aspect, r: box.maxX, b: (1 - box.minY) * aspect, line: li))
            }
        }
        return out
    }
}

