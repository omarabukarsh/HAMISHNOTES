// طبقة توافق iOS لجزء PDFBox الذي يستعمله التصدير: الصفحات الأصلية تُرسم كما هي
// (نصها يبقى نصًا) بـ CGContextDrawPDFPage، والتعليقات أوامر رسم CoreGraphics فوقها.
package com.tom_roush.pdfbox.pdmodel

import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import kotlinx.cinterop.*
import platform.CoreFoundation.*
import platform.CoreGraphics.*
import platform.Foundation.*

class PDDocument() : java.io.Closeable {
    private var source: CGPDFDocumentRef? = null
    private val list = ArrayList<PDPage>()
    private val images = ArrayList<PDImageXObject>()
    /** مرفقات تُضاف للملف عند الحفظ (اسم ← بيانات). */
    internal val attachments = java.util.TreeMap<String, ByteArray>()

    val numberOfPages: Int get() = source?.let { CGPDFDocumentGetNumberOfPages(it).toInt() } ?: list.size
    val pages: List<PDPage> get() = if (source != null) (0 until numberOfPages).map { getPage(it) } else list

    fun getPage(i: Int): PDPage {
        val s = source ?: return list[i]
        val p = CGPDFDocumentGetPage(s, (i + 1).toULong()) ?: throw IndexOutOfBoundsException("page $i")
        return PDPage(p)
    }

    fun addPage(p: PDPage) { list.add(p) }

    fun importPage(p: PDPage): PDPage {
        val copy = PDPage(p.src!!)
        list.add(copy)
        return copy
    }

    internal fun track(img: PDImageXObject) { images.add(img) }

    fun save(f: java.io.File) = f.writeBytes(render())
    fun save(out: java.io.OutputStream) = out.write(render())

    private fun render(): ByteArray {
        val data = NSMutableData()
        val consumer = CGDataConsumerCreateWithCFData(CFBridgingRetain(data) as CFMutableDataRef?)
        val ctx = CGPDFContextCreate(consumer, null, null)
        for (p in list) {
            val box = p.cropBox
            memScoped {
                val r = alloc<CGRect>()
                r.origin.x = box.lowerLeftX.toDouble(); r.origin.y = box.lowerLeftY.toDouble()
                r.size.width = box.width.toDouble(); r.size.height = box.height.toDouble()
                CGContextBeginPage(ctx, r.ptr)
            }
            p.src?.let {
                CGContextSaveGState(ctx)
                CGContextDrawPDFPage(ctx, it)
                CGContextRestoreGState(ctx)
            }
            if (p.ops.isNotEmpty()) {
                val st = DrawState(ctx)
                CGContextSaveGState(ctx)
                p.ops.forEach { it(st) }
                CGContextRestoreGState(ctx)
            }
            CGContextEndPage(ctx)
        }
        CGPDFContextClose(ctx)
        CGContextRelease(ctx)
        CGDataConsumerRelease(consumer)
        val bytes = com.hamishnotes.app.IosPlatform.bytesOf(data)
        return if (attachments.isEmpty()) bytes else com.hamishnotes.app.PdfAttach.append(bytes, attachments)
    }

    override fun close() {
        images.forEach { CGImageRelease(it.cg) }
        images.clear()
        source?.let { CGPDFDocumentRelease(it) }
        source = null
    }

    companion object {
        fun load(f: java.io.File): PDDocument {
            val url = NSURL.fileURLWithPath(f.path)
            val d = CGPDFDocumentCreateWithURL(CFBridgingRetain(url) as CFURLRef?) ?: throw java.io.IOException("not a PDF")
            if (CGPDFDocumentIsEncrypted(d) && !CGPDFDocumentUnlockWithPassword(d, "")) {
                CGPDFDocumentRelease(d)
                throw java.io.IOException("password")
            }
            return PDDocument().also { it.source = d }
        }
    }
}

class PDPage private constructor(internal val src: CGPDFPageRef?, private val size: PDRectangle?) {
    constructor(box: PDRectangle) : this(null, box)
    constructor() : this(null, PDRectangle.LETTER)
    internal constructor(page: CGPDFPageRef) : this(page, null)

    internal val ops = ArrayList<(DrawState) -> Unit>()
    val cosObject = COSDictionary()
    var resources: Any? = null

    val rotation: Int get() = src?.let { ((CGPDFPageGetRotationAngle(it) % 360) + 360) % 360 } ?: 0

    private fun box(b: CGPDFBox): PDRectangle = size ?: CGPDFPageGetBoxRect(src, b).useContents {
        PDRectangle(origin.x.toFloat(), origin.y.toFloat(), size.width.toFloat(), size.height.toFloat())
    }
    val cropBox: PDRectangle get() = box(CGPDFBox.kCGPDFCropBox)
    val mediaBox: PDRectangle get() = box(CGPDFBox.kCGPDFMediaBox)
}

/** حالة الرسم: ألوان التعبئة والخط بشفافيتهما (CoreGraphics لا يفصل الشفافيتين). */
internal class DrawState(val ctx: CGContextRef?) {
    class S(var fill: FloatArray = floatArrayOf(0f, 0f, 0f), var fillA: Float = 1f, var stroke: FloatArray = floatArrayOf(0f, 0f, 0f), var strokeA: Float = 1f)
    var cur = S()
    val stack = ArrayList<S>()
    fun applyFill() = CGContextSetRGBFillColor(ctx, cur.fill[0].toDouble(), cur.fill[1].toDouble(), cur.fill[2].toDouble(), cur.fillA.toDouble())
    fun applyStroke() = CGContextSetRGBStrokeColor(ctx, cur.stroke[0].toDouble(), cur.stroke[1].toDouble(), cur.stroke[2].toDouble(), cur.strokeA.toDouble())
}

class PDPageContentStream(doc: PDDocument, private val page: PDPage, mode: AppendMode = AppendMode.OVERWRITE, compress: Boolean = true, resetContext: Boolean = false) : java.io.Closeable {
    constructor(doc: PDDocument, page: PDPage) : this(doc, page, AppendMode.OVERWRITE, true, false)
    enum class AppendMode { OVERWRITE, APPEND, PREPEND }

    private fun op(f: (DrawState) -> Unit) { page.ops.add(f) }

    fun saveGraphicsState() = op { s ->
        CGContextSaveGState(s.ctx)
        s.stack.add(DrawState.S(s.cur.fill.copyOf(), s.cur.fillA, s.cur.stroke.copyOf(), s.cur.strokeA))
    }
    fun restoreGraphicsState() = op { s ->
        CGContextRestoreGState(s.ctx)
        if (s.stack.isNotEmpty()) s.cur = s.stack.removeAt(s.stack.size - 1)
    }
    fun setGraphicsStateParameters(gs: PDExtendedGraphicsState) {
        val blend = gs.blendMode
        val fa = gs.nonStrokingAlphaConstant
        val sa = gs.strokingAlphaConstant
        op { s ->
            blend?.let { CGContextSetBlendMode(s.ctx, it.cg) }
            fa?.let { s.cur.fillA = it; s.applyFill() }
            sa?.let { s.cur.strokeA = it; s.applyStroke() }
        }
    }
    fun setNonStrokingColor(r: Float, g: Float, b: Float) = op { s -> s.cur.fill = floatArrayOf(r, g, b); s.applyFill() }
    fun setNonStrokingColor(r: Int, g: Int, b: Int) = setNonStrokingColor(r / 255f, g / 255f, b / 255f)
    fun setStrokingColor(r: Float, g: Float, b: Float) = op { s -> s.cur.stroke = floatArrayOf(r, g, b); s.applyStroke() }
    fun setStrokingColor(r: Int, g: Int, b: Int) = setStrokingColor(r / 255f, g / 255f, b / 255f)
    fun setLineWidth(w: Float) = op { CGContextSetLineWidth(it.ctx, w.toDouble()) }
    fun setLineCapStyle(c: Int) = op {
        CGContextSetLineCap(it.ctx, when (c) { 1 -> CGLineCap.kCGLineCapRound; 2 -> CGLineCap.kCGLineCapSquare; else -> CGLineCap.kCGLineCapButt })
    }
    fun setLineJoinStyle(j: Int) = op {
        CGContextSetLineJoin(it.ctx, when (j) { 1 -> CGLineJoin.kCGLineJoinRound; 2 -> CGLineJoin.kCGLineJoinBevel; else -> CGLineJoin.kCGLineJoinMiter })
    }
    fun setMiterLimit(m: Float) = op { CGContextSetMiterLimit(it.ctx, m.toDouble()) }
    fun setLineDashPattern(pattern: FloatArray, phase: Float) {
        val p = pattern.map { it.toDouble() }.toDoubleArray()
        op { s ->
            if (p.isEmpty()) CGContextSetLineDash(s.ctx, 0.0, null, 0u)
            else p.usePinned { pin -> CGContextSetLineDash(s.ctx, phase.toDouble(), pin.addressOf(0), p.size.toULong()) }
        }
    }
    fun addRect(x: Float, y: Float, w: Float, h: Float) = op { CGContextAddRect(it.ctx, CGRectMake(x.toDouble(), y.toDouble(), w.toDouble(), h.toDouble())) }
    fun moveTo(x: Float, y: Float) = op { CGContextMoveToPoint(it.ctx, x.toDouble(), y.toDouble()) }
    fun lineTo(x: Float, y: Float) = op { CGContextAddLineToPoint(it.ctx, x.toDouble(), y.toDouble()) }
    fun curveTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) = op {
        CGContextAddCurveToPoint(it.ctx, x1.toDouble(), y1.toDouble(), x2.toDouble(), y2.toDouble(), x3.toDouble(), y3.toDouble())
    }
    fun closePath() = op { CGContextClosePath(it.ctx) }
    fun fill() = op { CGContextFillPath(it.ctx) }
    fun stroke() = op { CGContextStrokePath(it.ctx) }
    fun fillAndStroke() = op { CGContextDrawPath(it.ctx, CGPathDrawingMode.kCGPathFillStroke) }
    fun drawImage(img: PDImageXObject, x: Float, y: Float, w: Float, h: Float) = op { s ->
        CGContextSaveGState(s.ctx)
        CGContextSetAlpha(s.ctx, s.cur.fillA.toDouble())
        CGContextDrawImage(s.ctx, CGRectMake(x.toDouble(), y.toDouble(), w.toDouble(), h.toDouble()), img.cg)
        CGContextRestoreGState(s.ctx)
    }

    override fun close() {}
}
