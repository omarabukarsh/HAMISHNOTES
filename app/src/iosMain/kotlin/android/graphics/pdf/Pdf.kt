// طبقة توافق iOS: قراءة PDF بـ CoreGraphics (CGPDFDocument) وكتابته بـ CGPDFContext.
package android.graphics.pdf

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import kotlinx.cinterop.*
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import platform.CoreFoundation.*
import platform.CoreGraphics.*
import platform.Foundation.*

class PdfRenderer(pfd: android.os.ParcelFileDescriptor) : java.io.Closeable {
    private val doc: CGPDFDocumentRef

    init {
        val url = NSURL.fileURLWithPath(pfd.file.path)
        @Suppress("UNCHECKED_CAST")
        val d = CGPDFDocumentCreateWithURL(CFBridgingRetain(url) as CFURLRef?)
            ?: throw java.io.IOException("not a PDF")
        if (CGPDFDocumentIsEncrypted(d) && !CGPDFDocumentUnlockWithPassword(d, "")) {
            CGPDFDocumentRelease(d)
            throw SecurityException("password")
        }
        doc = d
    }

    val pageCount: Int get() = CGPDFDocumentGetNumberOfPages(doc).toInt()
    fun shouldScaleForPrinting(): Boolean = true

    fun openPage(index: Int): Page {
        val p = CGPDFDocumentGetPage(doc, (index + 1).toULong()) ?: throw IllegalArgumentException("page $index")
        return Page(index, p)
    }

    override fun close() { CGPDFDocumentRelease(doc) }

    class Page internal constructor(val index: Int, private val page: CGPDFPageRef) : java.io.Closeable {
        private val rot = ((CGPDFPageGetRotationAngle(page) % 360) + 360) % 360
        private val box = CGPDFPageGetBoxRect(page, CGPDFBox.kCGPDFCropBox).useContents { size.width to size.height }
        val width: Int get() = (if (rot == 90 || rot == 270) box.second else box.first).toInt()
        val height: Int get() = (if (rot == 90 || rot == 270) box.first else box.second).toInt()

        /**
         * يرسم الصفحة فوق الصورة. بلا transform: الصفحة كلها على مساحة الصورة كلها (كما في أندرويد).
         * transform: من إحداثيات الصفحة (نقاط، الأصل أعلى اليسار) إلى بكسلات الصورة.
         */
        fun render(dest: Bitmap, clip: Rect?, transform: Matrix?, mode: Int) {
            val w = dest.width
            val h = dest.height
            val bytesPerRow = w * 4
            val buf = ByteArray(bytesPerRow * h)
            buf.usePinned { pin ->
                val cs = CGColorSpaceCreateDeviceRGB()
                val ctx = CGBitmapContextCreate(pin.addressOf(0), w.toULong(), h.toULong(), 8u, bytesPerRow.toULong(), cs,
                    CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value)
                CGColorSpaceRelease(cs)
                if (ctx != null) {
                    // إحداثيات البكسل: الأصل أعلى اليسار
                    CGContextTranslateCTM(ctx, 0.0, h.toDouble())
                    CGContextScaleCTM(ctx, 1.0, -1.0)
                    clip?.let { CGContextClipToRect(ctx, CGRectMake(it.left.toDouble(), it.top.toDouble(), it.width().toDouble(), it.height().toDouble())) }
                    val m = transform ?: Matrix().apply { setScale(w / width.toFloat(), h / height.toFloat()) }
                    val v = FloatArray(9).also { m.getValues(it) }
                    CGContextConcatCTM(ctx, CGAffineTransformMake(v[0].toDouble(), v[3].toDouble(), v[1].toDouble(), v[4].toDouble(), v[2].toDouble(), v[5].toDouble()))
                    // من نقاط الصفحة (الأصل أعلى اليسار) إلى نظام PDF (الأصل أسفل اليسار)
                    CGContextTranslateCTM(ctx, 0.0, height.toDouble())
                    CGContextScaleCTM(ctx, 1.0, -1.0)
                    val t = CGPDFPageGetDrawingTransform(page, CGPDFBox.kCGPDFCropBox, CGRectMake(0.0, 0.0, width.toDouble(), height.toDouble()), 0, false)
                    CGContextConcatCTM(ctx, t)
                    CGContextSetInterpolationQuality(ctx, CGInterpolationQuality.kCGInterpolationHigh)
                    CGContextSetRenderingIntent(ctx, CGColorRenderingIntent.kCGRenderingIntentDefault)
                    CGContextDrawPDFPage(ctx, page)
                    CGContextRelease(ctx)
                }
            }
            val tmp = org.jetbrains.skia.Bitmap()
            tmp.allocPixels(ImageInfo(w, h, ColorType.RGBA_8888, ColorAlphaType.PREMUL))
            tmp.installPixels(buf)
            val c = org.jetbrains.skia.Canvas(dest.sk)
            c.drawImage(Image.makeFromBitmap(tmp), 0f, 0f)
            c.close()
            tmp.close()
        }

        override fun close() {}

        /** الصفحة الأصلية (للتصدير بالرسم المتجهي). */
        val cg: CGPDFPageRef get() = page

        companion object {
            const val RENDER_MODE_FOR_DISPLAY = 1
            const val RENDER_MODE_FOR_PRINT = 2
        }
    }

    companion object {
        const val PAGE_RENDER_MODE = 1
    }
}

/**
 * إنشاء PDF: كل صفحة تُرسم على Canvas (Skia) يُسجَّل كصورة Picture، ثم تُكتب الصفحات بـ CGPDFContext
 * كصور عالية الدقة (ضعف حجم الصفحة).
 */
class PdfDocument : java.io.Closeable {
    private val pages = ArrayList<Page>()

    class PageInfo private constructor(val pageWidth: Int, val pageHeight: Int, val pageNumber: Int) {
        val contentRect: Rect get() = Rect(0, 0, pageWidth, pageHeight)
        class Builder(private val w: Int, private val h: Int, private val n: Int) {
            fun setContentRect(r: Rect?): Builder = this
            fun create() = PageInfo(w, h, n)
        }
    }

    inner class Page internal constructor(val info: PageInfo) {
        internal val recorder = org.jetbrains.skia.PictureRecorder()
        val canvas: android.graphics.Canvas = recorder.beginRecording(org.jetbrains.skia.Rect.makeWH(info.pageWidth.toFloat(), info.pageHeight.toFloat())).also {
            android.graphics.registerCanvasSizePublic(it, info.pageWidth, info.pageHeight)
        }
        internal var picture: org.jetbrains.skia.Picture? = null
    }

    val pages_: List<Page> get() = pages

    fun startPage(info: PageInfo): Page = Page(info)
    fun finishPage(p: Page) {
        p.picture = p.recorder.finishRecordingAsPicture()
        pages.add(p)
    }

    fun writeTo(out: java.io.OutputStream) {
        val data = NSMutableData()
        val consumer = CGDataConsumerCreateWithCFData(CFBridgingRetain(data) as CFMutableDataRef?)
        val ctx = CGPDFContextCreate(consumer, null, null)
        for (p in pages) {
            val w = p.info.pageWidth.toDouble(); val h = p.info.pageHeight.toDouble()
            memScoped {
                val box = alloc<CGRect>()
                box.origin.x = 0.0; box.origin.y = 0.0; box.size.width = w; box.size.height = h
                CGContextBeginPage(ctx, box.ptr)
            }
            val scale = 2
            val bmp = org.jetbrains.skia.Bitmap()
            bmp.allocPixels(ImageInfo(p.info.pageWidth * scale, p.info.pageHeight * scale, ColorType.RGBA_8888, ColorAlphaType.PREMUL))
            bmp.erase(0)
            val c = org.jetbrains.skia.Canvas(bmp)
            c.scale(scale.toFloat(), scale.toFloat())
            p.picture?.let { c.drawPicture(it) }
            c.close()
            val img = com.hamishnotes.app.IosPlatform.cgImageOf(bmp)
            if (img != null) {
                CGContextDrawImage(ctx, CGRectMake(0.0, 0.0, w, h), img)
                CGImageRelease(img)
            }
            bmp.close()
            CGContextEndPage(ctx)
        }
        CGPDFContextClose(ctx)
        CGContextRelease(ctx)
        CGDataConsumerRelease(consumer)
        out.write(com.hamishnotes.app.IosPlatform.bytesOf(data))
    }

    override fun close() { pages.clear() }
}
