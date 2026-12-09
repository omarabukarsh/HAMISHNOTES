package com.hamishnotes.app

import kotlinx.cinterop.*
import platform.CoreFoundation.*
import platform.CoreGraphics.*
import platform.Foundation.*

/**
 * مرفقات ملفات PDF على الآيباد: الكتابة بتحديث تزايدي يُلحق بآخر الملف (كائنات جديدة + جدول xref)،
 * والقراءة بـ CGPDFDocument. الصيغة نفسها التي يكتبها PDFBox في أندرويد (EmbeddedFiles).
 */
object PdfAttach {
    private fun latin1(b: ByteArray, from: Int = 0, to: Int = b.size): String =
        CharArray(to - from) { (b[from + it].toInt() and 0xff).toChar() }.concatToString()

    private fun bytes(s: String): ByteArray = ByteArray(s.length) { s[it].code.toByte() }

    private fun pdfString(s: String): String {
        val sb = StringBuilder("(")
        for (c in s) when {
            c == '(' || c == ')' || c == '\\' -> sb.append('\\').append(c)
            c.code in 32..126 -> sb.append(c)
            else -> {
                // أسماء غير لاتينية: بايتات UTF-8 بصيغة ثمانية
                for (b in c.toString().encodeToByteArray()) sb.append('\\').append((b.toInt() and 0xff).toString(8).padStart(3, '0'))
            }
        }
        return sb.append(")").toString()
    }

    /** يعيد الملف بعد إلحاق المرفقات، أو الملف كما هو إن تعذّر فهم بنيته. */
    fun append(pdf: ByteArray, files: Map<String, ByteArray>): ByteArray {
        try {
            val tailFrom = (pdf.size - 4096).coerceAtLeast(0)
            val tail = latin1(pdf, tailFrom)
            val startxref = Regex("startxref\\s+(\\d+)").findAll(tail).lastOrNull()?.groupValues?.get(1)?.toLong() ?: return pdf
            val tIdx = tail.lastIndexOf("trailer")
            if (tIdx < 0) return pdf
            val trailer = tail.substring(tIdx)
            val size = Regex("/Size\\s+(\\d+)").find(trailer)?.groupValues?.get(1)?.toInt() ?: return pdf
            val root = Regex("/Root\\s+(\\d+)\\s+(\\d+)\\s+R").find(trailer) ?: return pdf
            val info = Regex("/Info\\s+(\\d+)\\s+(\\d+)\\s+R").find(trailer)?.value
            val id = Regex("/ID\\s*\\[[^\\]]*\\]").find(trailer)?.value
            val rootNum = root.groupValues[1]
            val rootGen = root.groupValues[2]
            val all = latin1(pdf)
            val objM = Regex("(?<![0-9])$rootNum\\s+$rootGen\\s+obj").findAll(all).lastOrNull() ?: return pdf
            var i = all.indexOf("<<", objM.range.last)
            if (i < 0) return pdf
            val start = i
            var depth = 0
            while (i < all.length - 1) {
                if (all[i] == '<' && all[i + 1] == '<') { depth++; i += 2; continue }
                if (all[i] == '>' && all[i + 1] == '>') { depth--; i += 2; if (depth == 0) break; continue }
                i++
            }
            if (depth != 0) return pdf
            var catalog = all.substring(start + 2, i - 2)
            catalog = catalog.replace(Regex("/Names\\s+\\d+\\s+\\d+\\s+R"), "")

            val out = java.io.ByteArrayOutputStream()
            out.write(pdf)
            if (pdf.isNotEmpty() && pdf.last() != '\n'.code.toByte()) out.write(bytes("\n"))
            val offsets = ArrayList<Pair<Int, Int>>() // رقم الكائن ← موضعه
            var next = size
            fun obj(body: ByteArray): Int {
                val n = next++
                offsets.add(n to out.size())
                out.write(bytes("$n 0 obj\n"))
                out.write(body)
                out.write(bytes("\nendobj\n"))
                return n
            }
            val specs = ArrayList<Pair<String, Int>>()
            for ((name, data) in files) {
                val head = bytes("<< /Type /EmbeddedFile /Subtype /application#2Foctet-stream /Length ${data.size} /Params << /Size ${data.size} >> >>\nstream\n")
                val stream = obj(head + data + bytes("\nendstream"))
                val ps = pdfString(name)
                specs.add(name to obj(bytes("<< /Type /Filespec /F $ps /UF $ps /EF << /F $stream 0 R >> >>")))
            }
            val arr = specs.sortedBy { it.first }.joinToString(" ") { "${pdfString(it.first)} ${it.second} 0 R" }
            val tree = obj(bytes("<< /Names [ $arr ] >>"))
            val names = obj(bytes("<< /EmbeddedFiles $tree 0 R >>"))
            // الفهرس الجديد بنفس رقمه: يحل محل القديم
            val rootOffset = out.size()
            out.write(bytes("$rootNum $rootGen obj\n<<$catalog /Names $names 0 R >>\nendobj\n"))
            val xref = out.size()
            val sb = StringBuilder("xref\n")
            sb.append("$rootNum 1\n").append(rootOffset.toString().padStart(10, '0')).append(" ").append(rootGen.padStart(5, '0')).append(" n \n")
            sb.append("$size ${offsets.size}\n")
            for ((_, off) in offsets) sb.append(off.toString().padStart(10, '0')).append(" 00000 n \n")
            sb.append("trailer\n<< /Size $next /Root $rootNum $rootGen R")
            if (info != null) sb.append(" ").append(info)
            if (id != null) sb.append(" ").append(id)
            sb.append(" /Prev $startxref >>\nstartxref\n$xref\n%%EOF\n")
            out.write(bytes(sb.toString()))
            return out.toByteArray()
        } catch (t: Throwable) {
            return pdf
        }
    }

    /** كل مرفقات الملف بأسمائها، أو null إن لم يكن فيه مرفقات. */
    fun read(file: java.io.File): Map<String, ByteArray>? {
        val url = NSURL.fileURLWithPath(file.path)
        val doc = CGPDFDocumentCreateWithURL(CFBridgingRetain(url) as CFURLRef?) ?: return null
        try {
            val catalog = CGPDFDocumentGetCatalog(doc) ?: return null
            return memScoped {
                val names = alloc<CGPDFDictionaryRefVar>()
                if (!CGPDFDictionaryGetDictionary(catalog, "Names", names.ptr)) return@memScoped null
                val ef = alloc<CGPDFDictionaryRefVar>()
                if (!CGPDFDictionaryGetDictionary(names.value, "EmbeddedFiles", ef.ptr)) return@memScoped null
                val out = LinkedHashMap<String, ByteArray>()
                walk(ef.value, out, 0)
                out
            }
        } finally {
            CGPDFDocumentRelease(doc)
        }
    }

    private fun walk(node: CGPDFDictionaryRef?, out: MutableMap<String, ByteArray>, depth: Int): Unit = memScoped {
        if (node == null || depth > 20) return@memScoped
        val arr = alloc<CGPDFArrayRefVar>()
        if (CGPDFDictionaryGetArray(node, "Names", arr.ptr)) {
            val n = CGPDFArrayGetCount(arr.value).toInt()
            var k = 0
            while (k + 1 < n) {
                val str = alloc<CGPDFStringRefVar>()
                val spec = alloc<CGPDFDictionaryRefVar>()
                if (CGPDFArrayGetString(arr.value, k.toULong(), str.ptr) && CGPDFArrayGetDictionary(arr.value, (k + 1).toULong(), spec.ptr)) {
                    val name = stringOf(str.value)
                    val data = fileData(spec.value)
                    if (name != null && data != null) out[name] = data
                }
                k += 2
            }
        }
        val kids = alloc<CGPDFArrayRefVar>()
        if (CGPDFDictionaryGetArray(node, "Kids", kids.ptr)) {
            val n = CGPDFArrayGetCount(kids.value).toInt()
            for (k in 0 until n) {
                val kid = alloc<CGPDFDictionaryRefVar>()
                if (CGPDFArrayGetDictionary(kids.value, k.toULong(), kid.ptr)) walk(kid.value, out, depth + 1)
            }
        }
    }

    private fun stringOf(s: CGPDFStringRef?): String? {
        val cf = CGPDFStringCopyTextString(s) ?: return null
        return CFBridgingRelease(cf) as? String
    }

    private fun fileData(spec: CGPDFDictionaryRef?): ByteArray? = memScoped {
        val ef = alloc<CGPDFDictionaryRefVar>()
        if (!CGPDFDictionaryGetDictionary(spec, "EF", ef.ptr)) return@memScoped null
        val stream = alloc<CGPDFStreamRefVar>()
        if (!CGPDFDictionaryGetStream(ef.value, "F", stream.ptr)) return@memScoped null
        val fmt = alloc<CGPDFDataFormat.Var>()
        val data = CGPDFStreamCopyData(stream.value, fmt.ptr) ?: return@memScoped null
        val ns = CFBridgingRelease(data) as? NSData ?: return@memScoped null
        IosPlatform.bytesOf(ns)
    }
}
