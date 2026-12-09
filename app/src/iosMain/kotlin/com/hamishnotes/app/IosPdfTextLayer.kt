package com.hamishnotes.app

import kotlinx.cinterop.*
import platform.CoreGraphics.*
import platform.Foundation.*
import platform.PDFKit.*
import java.io.File
import java.text.Normalizer

/** نسخة الآيباد من PdfTextLayer: النص الرقمي في الملف ومواضعه عبر PDFKit. */
class PdfTextLayer(private val fileFor: (String) -> File?) {
    private val docs = HashMap<String, PDFDocument?>()
    private var closed = false

    private fun docFor(src: String): PDFDocument? = synchronized(this) {
        if (closed) return null
        if (docs.containsKey(src)) return docs[src]
        val f = fileFor(src)
        val d = try {
            if (f != null && f.exists()) PDFDocument(uRL = NSURL.fileURLWithPath(f.path)) else null
        } catch (t: Throwable) {
            null
        }
        docs[src] = d
        d
    }

    fun words(ref: PageRef): List<OcrWord> {
        if (ref.src.startsWith("blank:")) return emptyList()
        val doc = docFor(ref.src) ?: return emptyList()
        return synchronized(this) {
            if (closed) return emptyList()
            try {
                val page = doc.pageAtIndex(ref.index.toULong()) ?: return emptyList()
                if (((page.rotation % 360) + 360) % 360 != 0L) return emptyList()
                val s = page.string ?: return emptyList()
                val box = page.boundsForBox(kPDFDisplayBoxCropBox)
                val (bx, top, pageW) = box.useContents { Triple(origin.x, origin.y + size.height, size.width) }
                if (pageW <= 0.0) return emptyList()
                val out = ArrayList<OcrWord>()
                var line = 0
                var lineHasWords = false
                var i = 0
                val n = s.length
                while (i < n) {
                    val c = s[i]
                    if (c == '\n' || c == '\r' || c == ' ') {
                        if (lineHasWords) line++
                        lineHasWords = false
                        i++
                        continue
                    }
                    if (c.isWhitespace()) { i++; continue }
                    var j = i
                    while (j < n && !s[j].isWhitespace() && s[j] != ' ') j++
                    var l = Double.MAX_VALUE; var r = -Double.MAX_VALUE; var t = Double.MAX_VALUE; var b = -Double.MAX_VALUE
                    for (k in i until j) {
                        page.characterBoundsAtIndex(k.toLong()).useContents {
                            if (size.width > 0.0 || size.height > 0.0) {
                                l = minOf(l, origin.x - bx)
                                r = maxOf(r, origin.x + size.width - bx)
                                t = minOf(t, top - (origin.y + size.height))
                                b = maxOf(b, top - origin.y)
                            }
                        }
                    }
                    val word = Normalizer.normalize(s.substring(i, j), Normalizer.Form.NFKC)
                    if (r > l && b > t && word.isNotBlank()) {
                        out.add(OcrWord(word, (l / pageW).toFloat(), (t / pageW).toFloat(), (r / pageW).toFloat(), (b / pageW).toFloat(), line))
                        lineHasWords = true
                    }
                    i = j
                }
                out
            } catch (t: Throwable) {
                emptyList()
            }
        }
    }

    class OutlineItem(val title: String, val level: Int, val pageIndex: Int)

    fun outline(src: String): List<OutlineItem> {
        val doc = docFor(src) ?: return emptyList()
        return synchronized(this) {
            if (closed) return emptyList()
            val out = ArrayList<OutlineItem>()
            try {
                val root = doc.outlineRoot ?: return emptyList()
                fun walk(node: PDFOutline, level: Int) {
                    val count = node.numberOfChildren.toInt()
                    for (k in 0 until count) {
                        if (out.size >= 1500) return
                        val item = node.childAtIndex(k.toULong()) ?: continue
                        val page = item.destination?.page ?: (item.action as? PDFActionGoTo)?.destination?.page
                        val idx = if (page != null) doc.indexForPage(page).toInt() else -1
                        val title = (item.label ?: "").trim()
                        if (idx >= 0 && title.isNotEmpty()) out.add(OutlineItem(title, level, idx))
                        if (level < 4) walk(item, level + 1)
                    }
                }
                walk(root, 0)
            } catch (t: Throwable) {
            }
            out
        }
    }

    fun close() = synchronized(this) {
        closed = true
        docs.clear()
    }
}
