package com.hamishnotes.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * صور الأغلفة: صورة مقصوصة بمقاس الغلاف (أو صفحة من الـ PDF)، تُحفظ داخل التطبيق
 * فلا تتأثر بحذف الأصل من المعرض. الأصل يُحفظ أيضًا (مصغّرًا) لإعادة ضبط القص لاحقًا.
 */
object CoverImages {
    /** صور أغلفة مختارة لملفات لم تُستورد بعد: لا تُحذف كصور غير مستعملة. */
    val pinned: MutableSet<String> = java.util.Collections.synchronizedSet(mutableSetOf())

    /** مقاس الصورة المحفوظة: بنسبة وجه الغلاف 164×214. */
    const val OUT_W = 656
    const val OUT_H = 856

    private val cache = LruCache<String, ImageBitmap>(24)

    fun dir(ctx: Context = AppController.appContext): File = File(ctx.filesDir, "covers").apply { mkdirs() }

    fun file(name: String): File = File(dir(), name)

    /** الأصل المصغّر لصورة الغلاف (لنافذة الضبط). */
    fun sourceOf(name: String): File = File(dir(), name.substringBeforeLast('.') + "-src.jpg")

    fun cached(name: String): ImageBitmap? = if (name.isEmpty()) null else cache.get(name)

    suspend fun load(name: String): ImageBitmap? {
        if (name.isEmpty()) return null
        cache.get(name)?.let { return it }
        return withContext(Dispatchers.IO) {
            try {
                val f = file(name)
                if (!f.exists()) null else BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap()?.also { cache.put(name, it) }
            } catch (t: Throwable) {
                null
            }
        }
    }

    /** يحفظ صورة غلاف جديدة ويعيد اسمها. src = الأصل المصغّر (اختياري). */
    fun save(bmp: Bitmap, src: Bitmap? = null, png: Boolean = false): String {
        val name = "c-" + UUID.randomUUID().toString().take(12) + if (png) ".png" else ".jpg"
        file(name).outputStream().use { bmp.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 92, it) }
        src?.let { s -> sourceOf(name).outputStream().use { s.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
        cache.put(name, bmp.asImageBitmap())
        return name
    }

    /** نسخة مستقلة من صورة غلاف (لكل مستند صورته، فلا يحذفها حذف مستند آخر). */
    fun copy(name: String): String? = try {
        val f = file(name)
        if (!f.exists()) null else {
            val out = "c-" + UUID.randomUUID().toString().take(12) + "." + name.substringAfterLast('.', "jpg")
            f.copyTo(file(out))
            sourceOf(name).takeIf { it.exists() }?.copyTo(sourceOf(out))
            out
        }
    } catch (t: Throwable) {
        null
    }

    /** ملصق غلاف من صورة: «img:» نسخة الغلاف في مجلد الأغلفة، و«mine:» ملصق من «ملصقاتي» (قبل الحفظ). */
    const val STICKER_IMG = "img:"
    const val STICKER_MINE = "mine:"

    fun isImageSticker(key: String) = key.startsWith(STICKER_IMG) || key.startsWith(STICKER_MINE)

    fun stickerFile(key: String): File? = when {
        key.startsWith(STICKER_IMG) -> file(key.removePrefix(STICKER_IMG))
        key.startsWith(STICKER_MINE) -> StickerStore.file(key.removePrefix(STICKER_MINE))
        else -> null
    }

    /**
     * يجعل ملصق الصورة خاصًا بالمستند: ملصق «ملصقاتي» يُنسخ إلى مجلد الأغلفة فيبقى إن حُذف من «ملصقاتي».
     * copyOwn: ينسخ أيضًا ملصق «img:» (لمستند جديد يأخذ غلاف غيره). خارج الخيط الرئيسي يفضَّل.
     */
    fun ownSticker(key: String, copyOwn: Boolean = false): String {
        if (!key.startsWith(STICKER_MINE) && !(copyOwn && key.startsWith(STICKER_IMG))) return key
        return try {
            val src = stickerFile(key) ?: return ""
            if (!src.exists()) return ""
            val name = "s-" + UUID.randomUUID().toString().take(12) + ".png"
            src.copyTo(file(name))
            STICKER_IMG + name
        } catch (t: Throwable) {
            ""
        }
    }

    /** صور الملصقات المعروضة: مصغّرة ومشتركة بين الأغلفة، فلا تُقرأ لكل نسخة. */
    private val stickers = object : LruCache<String, ImageBitmap>(12 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = (value.width * value.height * 4) / 1024 + 1
    }

    fun cachedSticker(key: String): ImageBitmap? = stickers.get(key)

    fun keepSticker(key: String, img: ImageBitmap) { stickers.put(key, img) }

    /** خارج الخيط الرئيسي. */
    fun loadSticker(key: String): ImageBitmap? {
        stickers.get(key)?.let { return it }
        val f = stickerFile(key)?.takeIf { it.exists() } ?: return null
        return try {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.absolutePath, o)
            var s = 1
            while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= 384) s *= 2
            BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = s })?.asImageBitmap()?.also { stickers.put(key, it) }
        } catch (t: Throwable) {
            null
        }
    }

    fun deleteSticker(key: String) {
        stickers.remove(key)
        if (key.startsWith(STICKER_IMG)) delete(key.removePrefix(STICKER_IMG))
    }

    fun delete(name: String) {
        if (name.isEmpty()) return
        cache.remove(name)
        file(name).delete()
        sourceOf(name).delete()
    }

    /** يقرأ صورة من المعرض بأطول ضلع maxSide تقريبًا وباتجاهها الصحيح. */
    fun decode(ctx: Context, uri: Uri, maxSide: Int = 2048): Bitmap? = try {
        val r = ctx.contentResolver
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        r.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        var s = 1
        while (o.outWidth / (s * 2) >= maxSide || o.outHeight / (s * 2) >= maxSide) s *= 2
        val b = r.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) }
        val deg = try {
            r.openInputStream(uri)?.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        } catch (t: Throwable) {
            0f
        }
        if (b != null && deg != 0f) Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(deg) }, true) else b
    } catch (t: Throwable) {
        null
    }

    fun decodeFile(f: File): Bitmap? = try {
        if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
    } catch (t: Throwable) {
        null
    }

    /** يرسم صفحة من ملف PDF صورةً لغلاف (بخلفية بيضاء). */
    fun renderPage(pdf: File, index: Int, width: Int = 720): Bitmap? = try {
        ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { r ->
                r.openPage(index.coerceIn(0, r.pageCount - 1)).use { page ->
                    val h = (width * page.height.toFloat() / page.width).toInt().coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(android.graphics.Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            }
        }
    } catch (t: Throwable) {
        null
    }
}

/** صورة الغلاف محمّلة (null أثناء التحميل أو إن لم توجد). */
@Composable
fun rememberCoverImage(name: String): ImageBitmap? {
    val img by produceState(CoverImages.cached(name), name) { value = CoverImages.load(name) }
    return img
}
