// الجسر بين كود التطبيق المشترك و iPad: المسارات، اختيار الملفات، المشاركة، الحافظة، الشاشة.
package com.hamishnotes.app

import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import kotlinx.cinterop.*
import platform.CoreGraphics.*
import platform.Foundation.*
import platform.UIKit.*
import platform.UniformTypeIdentifiers.*
import platform.darwin.*
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.toByteArray
import java.net.toNSData

object IosPlatform {
    val appContext: Context by lazy { object : Context() {} }

    private fun dir(kind: NSSearchPathDirectory): String =
        (NSSearchPathForDirectoriesInDomains(kind, NSUserDomainMask, true).firstOrNull() as? String) ?: NSTemporaryDirectory()

    /** مثل /data/data/<pkg>/files في أندرويد: داخل Application Support (لا يظهر للمستخدم، ويُنسخ احتياطيًا). */
    val filesDir: File by lazy { File(File(dir(NSApplicationSupportDirectory)), "files").apply { mkdirs() } }
    val cacheDir: File by lazy { File(dir(NSCachesDirectory)).apply { mkdirs() } }
    /** مجلد assets الخاص بأندرويد، منسوخًا داخل حزمة التطبيق. */
    val assetsDir: File by lazy { File(NSBundle.mainBundle.resourcePath + "/assets") }
    val resDir: File by lazy { File(NSBundle.mainBundle.resourcePath ?: "") }

    // ------------------------------------------------------------ الخيط الرئيسي

    fun runOnMain(block: () -> Unit) {
        if (NSThread.isMainThread) block() else dispatch_async(dispatch_get_main_queue()) { block() }
    }
    fun runOnMain(delayMs: Long, block: () -> Unit) {
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW, delayMs * 1_000_000), dispatch_get_main_queue()) { block() }
    }

    // ------------------------------------------------------------ الشاشة

    fun screenScale(): Float = UIScreen.mainScreen.scale.toFloat()
    fun screenWidthDp(): Int = UIScreen.mainScreen.bounds.useContents { size.width.toInt() }
    fun screenHeightDp(): Int = UIScreen.mainScreen.bounds.useContents { size.height.toInt() }
    fun deviceId(): String = UIDevice.currentDevice.identifierForVendor?.UUIDString ?: "ipad"

    fun topController(): UIViewController? {
        var vc = UIApplication.sharedApplication.connectedScenes.mapNotNull { (it as? UIWindowScene)?.windows }
            .flatMap { it }.mapNotNull { it as? UIWindow }.firstOrNull { it.isKeyWindow() }?.rootViewController
            ?: UIApplication.sharedApplication.keyWindow?.rootViewController
        while (vc?.presentedViewController != null) vc = vc.presentedViewController
        return vc
    }

    private fun present(vc: UIViewController, anchor: Boolean = true) = runOnMain {
        val top = topController() ?: return@runOnMain
        vc.popoverPresentationController?.let { pop ->
            pop.sourceView = top.view
            val sc = screenScale().toDouble()
            val o = TouchOrigin.recent()
            val x = o?.x?.div(sc) ?: (screenWidthDp() / 2.0)
            val y = o?.y?.div(sc) ?: (screenHeightDp() / 2.0)
            pop.sourceRect = CGRectMake(x, y, 1.0, 1.0)
        }
        top.presentViewController(vc, true, null)
    }

    // ------------------------------------------------------------ الحافظة

    fun setClipboard(text: String) { UIPasteboard.generalPasteboard.string = text }

    // ------------------------------------------------------------ الملفات

    fun localFile(uri: Uri): File? {
        val s = uri.toString()
        if (!s.startsWith("file:")) return null
        return uri.path?.let { File(it) }
    }

    fun openInputStream(uri: Uri): InputStream? = localFile(uri)?.takeIf { it.exists() }?.inputStream()

    /** ملفات «حفظ باسم»: نكتب في ملف مؤقت، وعند إغلاقه تظهر نافذة «حفظ في الملفات». */
    fun openOutputStream(uri: Uri): OutputStream? {
        val f = localFile(uri) ?: return null
        f.parentFile?.mkdirs()
        val export = pendingExports.remove(uri.toString())
        val base = java.io.FileOutputStream(f)
        if (!export) return base
        return object : OutputStream() {
            override fun write(b: Int) = base.write(b)
            override fun write(b: ByteArray, off: Int, len: Int) = base.write(b, off, len)
            override fun flush() = base.flush()
            override fun close() {
                base.close()
                exportToFiles(f)
            }
        }
    }

    internal val pendingExports = HashSet<String>()

    fun mimeOf(uri: Uri): String? {
        val ext = uri.toString().substringAfterLast('.', "").lowercase()
        return when (ext) {
            "pdf" -> "application/pdf"; "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"; "heic" -> "image/heic"
            "webp" -> "image/webp"; "gif" -> "image/gif"
            "ppt" -> "application/vnd.ms-powerpoint"; "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            "doc" -> "application/msword"; "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "txt" -> "text/plain"; "json" -> "application/json"
            else -> null
        }
    }

    fun queryOpenable(uri: Uri, columns: Array<String>): Cursor? {
        val f = localFile(uri) ?: return null
        val names = pickedNames[uri.toString()] ?: f.name
        val row = columns.map { c ->
            when (c) {
                android.provider.OpenableColumns.DISPLAY_NAME -> names
                android.provider.OpenableColumns.SIZE -> f.length()
                else -> null
            }
        }
        return Cursor(columns.toList(), listOf(row))
    }

    /** الاسم الأصلي للملف المختار (قبل نسخه إلى المجلد المؤقت). */
    internal val pickedNames = HashMap<String, String>()

    // ------------------------------------------------------------ اختيار ملفات (مثل OpenDocument في أندرويد)

    private var pickerDelegate: NSObject? = null

    fun pickDocuments(mimeTypes: Array<String>, multiple: Boolean, onResult: (List<Uri>) -> Unit) = runOnMain {
        val types = mimeTypes.flatMap { utTypesFor(it) }.ifEmpty { listOf(UTTypeItem) }
        val picker = UIDocumentPickerViewController(forOpeningContentTypes = types, asCopy = true)
        picker.allowsMultipleSelection = multiple
        val delegate = object : NSObject(), UIDocumentPickerDelegateProtocol {
            override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
                val uris = didPickDocumentsAtURLs.mapNotNull { it as? NSURL }.mapNotNull { url ->
                    // ننسخ الملف إلى مجلد مؤقت خاص بنا (النسخة التي يعطيها النظام قد تُحذف)
                    val src = url.path ?: return@mapNotNull null
                    val dir = File(cacheDir, "picked/" + NSUUID().UUIDString).apply { mkdirs() }
                    val dst = File(dir, src.substringAfterLast('/'))
                    runCatching { File(src).copyTo(dst, true) }.getOrNull() ?: return@mapNotNull null
                    Uri.fromFile(dst).also { pickedNames[it.toString()] = dst.name }
                }
                pickerDelegate = null
                onResult(uris)
            }
            override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
                pickerDelegate = null
                onResult(emptyList())
            }
        }
        pickerDelegate = delegate
        picker.delegate = delegate
        present(picker)
    }

    /** اختيار مجلد (مثل OpenDocumentTree): يبقى الوصول إليه مفتوحًا أثناء الجلسة. */
    fun pickFolder(onResult: (Uri?) -> Unit) = runOnMain {
        val picker = UIDocumentPickerViewController(forOpeningContentTypes = listOf(UTTypeFolder), asCopy = false)
        val delegate = object : NSObject(), UIDocumentPickerDelegateProtocol {
            override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
                val url = didPickDocumentsAtURLs.firstOrNull() as? NSURL
                pickerDelegate = null
                val path = url?.path
                if (url == null || path == null) { onResult(null); return }
                url.startAccessingSecurityScopedResource()
                onResult(Uri.fromFile(File(path)))
            }
            override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
                pickerDelegate = null
                onResult(null)
            }
        }
        pickerDelegate = delegate
        picker.delegate = delegate
        present(picker)
    }

    private fun utTypesFor(mime: String): List<UTType> = when {
        mime == "*/*" -> listOf(UTTypeItem)
        mime == "application/pdf" -> listOf(UTTypePDF)
        mime.startsWith("image/") -> listOf(UTTypeImage)
        mime.contains("presentation") || mime.contains("powerpoint") -> listOfNotNull(UTType.typeWithFilenameExtension("pptx"), UTType.typeWithFilenameExtension("ppt"))
        mime.contains("word") -> listOfNotNull(UTType.typeWithFilenameExtension("docx"), UTType.typeWithFilenameExtension("doc"))
        else -> listOfNotNull(UTType.typeWithMIMEType(mime))
    }

    /** «حفظ باسم»: ملف مؤقت بالاسم المقترح، يُعرض للحفظ في «الملفات» عند انتهاء الكتابة. */
    fun createDocumentUri(name: String): Uri {
        val dir = File(cacheDir, "export/" + NSUUID().UUIDString).apply { mkdirs() }
        val f = File(dir, name.ifBlank { "document.pdf" })
        val u = Uri.fromFile(f)
        pendingExports.add(u.toString())
        return u
    }

    fun exportToFiles(f: File) = runOnMain {
        val url = NSURL.fileURLWithPath(f.path)
        val picker = UIDocumentPickerViewController(forExportingURLs = listOf(url), asCopy = true)
        present(picker)
    }

    // ------------------------------------------------------------ المشاركة وفتح الروابط (startActivity)

    fun startActivity(intent: Intent) {
        when (intent.action) {
            Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE -> {
                val items = ArrayList<Any>()
                when (val s = intent.extras[Intent.EXTRA_STREAM]) {
                    is Uri -> localFile(s)?.let { items.add(NSURL.fileURLWithPath(it.path)) }
                    is List<*> -> s.mapNotNull { it as? Uri }.mapNotNull { localFile(it) }.forEach { items.add(NSURL.fileURLWithPath(it.path)) }
                }
                (intent.extras[Intent.EXTRA_TEXT] as? CharSequence)?.let { items.add(it.toString()) }
                if (items.isEmpty()) return
                runOnMain { present(UIActivityViewController(activityItems = items, applicationActivities = null)) }
            }
            Intent.ACTION_VIEW -> {
                val d = intent.data ?: return
                val s = d.toString()
                if (s.startsWith("http")) runOnMain {
                    NSURL(string = s).let { UIApplication.sharedApplication.openURL(it, emptyMap<Any?, Any>(), null) }
                } else localFile(d)?.let { f ->
                    runOnMain { present(UIActivityViewController(activityItems = listOf(NSURL.fileURLWithPath(f.path)), applicationActivities = null)) }
                }
            }
        }
    }

    // ------------------------------------------------------------ تحويلات Skia ↔ CoreGraphics

    fun cgImageOf(bmp: org.jetbrains.skia.Bitmap): CGImageRef? {
        val w = bmp.width; val h = bmp.height
        val info = org.jetbrains.skia.ImageInfo(w, h, org.jetbrains.skia.ColorType.RGBA_8888, org.jetbrains.skia.ColorAlphaType.PREMUL)
        val bytes = bmp.readPixels(info, w * 4, 0, 0) ?: return null
        val data = bytes.toNSData()
        val provider = CGDataProviderCreateWithCFData(platform.Foundation.CFBridgingRetain(data) as platform.CoreFoundation.CFDataRef?)
        val cs = CGColorSpaceCreateDeviceRGB()
        val img = CGImageCreate(w.toULong(), h.toULong(), 8u, 32u, (w * 4).toULong(), cs,
            CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value, provider, null, true, CGColorRenderingIntent.kCGRenderingIntentDefault)
        CGColorSpaceRelease(cs)
        CGDataProviderRelease(provider)
        return img
    }

    fun bytesOf(d: NSData): ByteArray = d.toByteArray()
}

