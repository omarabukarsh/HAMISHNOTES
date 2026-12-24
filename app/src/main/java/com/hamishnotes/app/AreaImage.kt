package com.hamishnotes.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** ما رسمه المستخدم بأداة التحديد (بوحدات عرض الصفحة): شكل حر أو مستطيل. */
class LassoArea(val page: Int, val poly: List<Pt>, val free: Boolean) {
    val l = poly.minOf { it.x }
    val t = poly.minOf { it.y }
    val r = poly.maxOf { it.x }
    val b = poly.maxOf { it.y }

    /** لمسة أو خط صغير ليس تحديدًا. */
    fun usable() = r - l >= 0.03f && b - t >= 0.015f
}

/**
 * التحديد كصورة: يُقص من الصفحة ما حُدد فقط مرة واحدة عند الطلب، بما عليها من خط اليد، ويُحفظ صورة صغيرة
 * مع المستند. لا يُعاد رسمه بعد ذلك.
 */
object AreaImage {
    /** أطول ضلع للصورة بالبكسل. */
    private const val LONG_SIDE = 1500f
    private const val MAX_PAGE_W = 2600f
    const val SUMMARY = "sum-"
    const val CLIP = "clip-"

    class Cut(val bitmap: Bitmap, val box: MarkRect)

    /** يقص المساحة؛ ما خارج الشكل الحر شفاف. */
    fun cut(snap: Exporter.Snapshot, area: LassoArea): Cut? {
        val ref = snap.pages.getOrNull(area.page) ?: return null
        val l = area.l.coerceIn(0f, 1f)
        val r = area.r.coerceIn(0f, 1f)
        val t = area.t.coerceIn(0f, 1f / ref.ratio)
        val b = area.b.coerceIn(0f, 1f / ref.ratio)
        if (r - l < 0.01f || b - t < 0.005f) return null
        val full = min(MAX_PAGE_W, LONG_SIDE / max(r - l, b - t)).roundToInt()
        val left = (l * full).roundToInt()
        val top = (t * full).roundToInt()
        val w = ((r - l) * full).roundToInt().coerceAtLeast(1)
        val h = ((b - t) * full).roundToInt().coerceAtLeast(1)
        val page = snap.pdf.renderRegion(ref, full, left, top, w, h) ?: return null
        val c = Canvas(page)
        c.translate(-left.toFloat(), -top.toFloat())
        val i = area.page
        Exporter.drawPageLayers(
            c, full.toFloat(), snap.docId, snap.marks[i] ?: emptyList(), snap.images[i] ?: emptyList(), snap.ink[i] ?: emptyList(),
            snap.texts[i] ?: emptyList(), snap.notes[i] ?: emptyList(), snap.tapes[i] ?: emptyList()
        )
        val box = MarkRect(l, t, r, b)
        if (!area.free) return Cut(page, box)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val oc = Canvas(out)
        val path = Path()
        area.poly.forEachIndexed { k, p -> if (k == 0) path.moveTo(p.x * full - left, p.y * full - top) else path.lineTo(p.x * full - left, p.y * full - top) }
        path.close()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        oc.drawPath(path, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        oc.drawBitmap(page, 0f, 0f, paint)
        page.recycle()
        return Cut(out, box)
    }

    @Suppress("DEPRECATION")
    fun write(b: Bitmap, f: File) {
        f.parentFile?.mkdirs()
        // WEBP يحفظ الشفافية بحجم صغير
        f.outputStream().use { check(b.compress(Bitmap.CompressFormat.WEBP, 90, it)) }
    }

    /** خارج البرنامج: ما خارج الشكل أبيض، لأن كثيرًا من البرامج تُظهر الشفاف أسود. */
    private fun png(b: Bitmap, out: java.io.OutputStream) {
        val flat = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        Canvas(flat).apply { drawColor(android.graphics.Color.WHITE); drawBitmap(b, 0f, 0f, null) }
        check(flat.compress(Bitmap.CompressFormat.PNG, 100, out))
        flat.recycle()
    }

    /** يضع الصورة في حافظة الجهاز لتُلصق في أي برنامج آخر. */
    fun toSystemClipboard(context: Context, b: Bitmap) {
        val dir = File(context.cacheDir, "clips").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val f = File(dir, "image-${System.currentTimeMillis()}.png")
        f.outputStream().use { png(b, it) }
        val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", f)
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newUri(context.contentResolver, "MyNotes", uri))
    }

    /** يحفظ في «الصور» (أندرويد 10 فما فوق، بلا إذن). */
    fun toPhotos(context: Context, b: Bitmap) {
        check(Build.VERSION.SDK_INT >= 29)
        val cr = context.contentResolver
        val v = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "MyNotes-${System.currentTimeMillis()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/MyNotes")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: throw IllegalStateException("insert")
        try {
            (cr.openOutputStream(uri) ?: throw IllegalStateException("output")).use { png(b, it) }
            cr.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        } catch (t: Throwable) {
            cr.delete(uri, null, null)
            throw t
        }
    }

    fun toUri(context: Context, b: Bitmap, uri: Uri) =
        (context.contentResolver.openOutputStream(uri, "wt") ?: throw IllegalStateException("output")).use { png(b, it) }

    /** صورة محفوظة مع المستند، مصغّرة إلى العرض المطلوب تقريبًا. */
    fun load(f: File, width: Int): Bitmap? {
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(f.absolutePath, o)
        if (o.outWidth <= 0) return null
        var s = 1
        while (o.outWidth / (s * 2) >= width) s *= 2
        return android.graphics.BitmapFactory.decodeFile(f.absolutePath, android.graphics.BitmapFactory.Options().apply { inSampleSize = s })
    }

    /** نسبة عرض الصورة في الملخص: بمقدار ما أخذته من عرض الصفحة. */
    fun widthOf(b: SImage): Float = (b.width * 1.2f).coerceIn(0.35f, 1f)
}

/** المساحة التي ستُقص: ما رسمه المستخدم، أو إطار العناصر المحددة بعد تحريكها. */
internal fun DocSession.areaToCut(): LassoArea? = lassoArea ?: lassoSel?.let { sel ->
    lassoBounds()?.let { b -> LassoArea(sel.page, listOf(Pt(b[0], b[1], 0.5f), Pt(b[2], b[1], 0.5f), Pt(b[2], b[3], 0.5f), Pt(b[0], b[3], 0.5f)), false) }
}

/** يقص في الخلفية ثم ينفّذ use (على خيط الخلفية)، ثم done على الخيط الرئيسي. */
private fun DocSession.withCut(use: (AreaImage.Cut) -> Unit, done: (AreaImage.Cut) -> Unit) {
    val area = areaToCut() ?: return
    val snap = Exporter.snapshotOf(this) ?: return
    val ref = snap.pages.getOrNull(area.page)
    AppController.scope.launch {
        try {
            val cut = withContext(Dispatchers.IO) { AreaImage.cut(snap, area)?.also(use) } ?: throw IllegalStateException("cut")
            // تغيّرت الصفحات أثناء القص: لا توضع في صفحة خاطئة
            if (ref?.samePage(pdf?.pages?.getOrNull(area.page)) == true) done(cut)
            cut.bitmap.recycle()
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            AppController.say(MsgKind.ERROR, L("تعذر قص الصورة", "Could not crop the image"))
        }
    }
}

/** يضيف المحدد صورةً إلى الملخص في موضعه من ترتيب الصفحة. */
internal fun DocSession.areaToSummary() {
    val area = areaToCut() ?: return
    val name = AreaImage.SUMMARY + UUID.randomUUID() + ".webp"
    withCut({ AreaImage.write(it.bitmap, AppController.repo.imageFile(id, name)) }) { cut ->
        addImageMark(
            TextMark(
                id = UUID.randomUUID().toString(), page = area.page, rects = emptyList(), color = AppController.colorFor(Tool.HIGHLIGHTER),
                text = "", createdAt = System.currentTimeMillis(),
                image = MarkImage(name, cut.box, cut.bitmap.width.toFloat() / cut.bitmap.height, area.free)
            )
        )
        lassoSel = null
        AppController.say(MsgKind.DONE, L("أُضيفت الصورة إلى الملخصات", "Image added to summaries"))
    }
}

/** ينسخ المحدد صورةً: تُلصق في أي صفحة هنا، أو في أي برنامج آخر. */
internal fun DocSession.areaCopy(context: Context) {
    val page = areaToCut()?.page ?: return
    val app = context.applicationContext
    val name = AreaImage.CLIP + UUID.randomUUID() + ".webp"
    withCut({ AreaImage.write(it.bitmap, AppController.repo.imageFile(id, name)); AreaImage.toSystemClipboard(app, it.bitmap) }) { cut ->
        val b = cut.box
        PageClipboard.clip = PageClip(
            id, emptyList(),
            listOf(ImageItem(UUID.randomUUID().toString(), name, page, b.l, b.t, b.r - b.l, cut.bitmap.width.toFloat() / cut.bitmap.height)), emptyList()
        )
        lassoSel = null
        AppController.say(MsgKind.DONE, L("نُسخت الصورة — الصقها هنا أو في أي برنامج", "Image copied — paste it here or in any app"))
    }
}

/** ينسخ صورة من الملخص. */
internal fun DocSession.copySummaryImage(context: Context, im: SImage) {
    val app = context.applicationContext
    val m = im.marks.firstOrNull()?.image ?: return
    AppController.scope.launch {
        val ok = withContext(Dispatchers.IO) {
            runCatching { AreaImage.toSystemClipboard(app, AreaImage.load(AppController.repo.imageFile(id, im.file), 4000)!!) }.isSuccess
        }
        if (!ok) { AppController.say(MsgKind.ERROR, L("تعذر نسخ الصورة", "Could not copy the image")); return@launch }
        PageClipboard.clip = PageClip(
            id, emptyList(), listOf(ImageItem(UUID.randomUUID().toString(), im.file, 0, m.box.l, 0f, m.box.r - m.box.l, im.aspect)), emptyList()
        )
        AppController.say(MsgKind.DONE, L("نُسخت الصورة — الصقها هنا أو في أي برنامج", "Image copied — paste it here or in any app"))
    }
}

/** أمر «حفظ»: في الصور مباشرة، وعلى أندرويد 8 و9 يختار المستخدم المكان. */
@Composable
internal fun rememberAreaSaver(s: DocSession): () -> Unit {
    val app = LocalContext.current.applicationContext
    fun saved() {
        s.lassoSel = null
        AppController.say(MsgKind.DONE, L("حُفظت الصورة في الجهاز", "Image saved to the device"))
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri: Uri? ->
        if (uri != null) s.withCut({ AreaImage.toUri(app, it.bitmap, uri) }) { saved() }
    }
    return {
        if (Build.VERSION.SDK_INT >= 29) s.withCut({ AreaImage.toPhotos(app, it.bitmap) }) { saved() }
        else picker.launch("MyNotes-${System.currentTimeMillis()}.png")
    }
}

/** تحديد ليس فيه إلا محتوى الصفحة المطبوع. */
@Composable
internal fun AreaBar(s: DocSession) {
    val context = LocalContext.current
    val save = rememberAreaSaver(s)
    CtxBar {
        if (UiPrefs.summariesOn) CtxBtn(L("كصورة إلى الملخصات", "Image to summaries"), primary = true) { s.areaToSummary() }
        CtxBtn(L("نسخ", "Copy")) { s.areaCopy(context) }
        CtxBtn(L("حفظ", "Save")) { save() }
        CtxBtn(L("إلغاء", "Cancel")) { s.lassoArea = null }
    }
}

/** «كصورة ▾» في شريط التحديد الذي فيه خط يد أو عناصر. */
@Composable
internal fun AsImageBtn(s: DocSession) {
    val context = LocalContext.current
    val save = rememberAreaSaver(s)
    CtxMenu(L("كصورة", "As image") + " ▾") { close ->
        if (UiPrefs.summariesOn) TabMenuItem(L("إلى الملخصات", "To summaries"), R.drawable.ph_summary) { close(); s.areaToSummary() }
        TabMenuItem(L("نسخ كصورة", "Copy as image"), R.drawable.ph_copy) { close(); s.areaCopy(context) }
        TabMenuItem(L("حفظ في الجهاز", "Save to device"), R.drawable.ph_export) { close(); save() }
    }
}
