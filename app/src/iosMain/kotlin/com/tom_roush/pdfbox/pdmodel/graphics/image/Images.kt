package com.tom_roush.pdfbox.pdmodel.graphics.image

import android.graphics.Bitmap
import com.hamishnotes.app.IosPlatform
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.cinterop.*
import platform.CoreFoundation.CFDataRef
import platform.CoreGraphics.*
import platform.Foundation.CFBridgingRetain
import java.net.toNSData

/** صورة جاهزة للرسم في الملف (CGImage)؛ تُحرَّر عند إغلاق المستند. */
class PDImageXObject internal constructor(internal val cg: CGImageRef, val width: Int, val height: Int)

object LosslessFactory {
    fun createFromImage(doc: PDDocument, image: Bitmap): PDImageXObject {
        val cg = IosPlatform.cgImageOf(image.sk) ?: throw java.io.IOException("image")
        return PDImageXObject(cg, image.width, image.height).also { doc.track(it) }
    }
}

object JPEGFactory {
    fun createFromImage(doc: PDDocument, image: Bitmap): PDImageXObject = createFromImage(doc, image, 0.85f)
    fun createFromImage(doc: PDDocument, image: Bitmap, quality: Float): PDImageXObject {
        val data = org.jetbrains.skia.Image.makeFromBitmap(image.sk)
            .encodeToData(org.jetbrains.skia.EncodedImageFormat.JPEG, (quality * 100).toInt())?.bytes
            ?: return LosslessFactory.createFromImage(doc, image)
        val provider = CGDataProviderCreateWithCFData(CFBridgingRetain(data.toNSData()) as CFDataRef?)
        val cg = CGImageCreateWithJPEGDataProvider(provider, null, true, CGColorRenderingIntent.kCGRenderingIntentDefault)
        CGDataProviderRelease(provider)
        if (cg == null) return LosslessFactory.createFromImage(doc, image)
        return PDImageXObject(cg, image.width, image.height).also { doc.track(it) }
    }
}
