package com.hamishnotes.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Executors

class DocData(
    val ink: Map<Int, List<Ink>>,
    val images: Map<Int, List<ImageItem>>,
    val marks: Map<Int, List<TextMark>> = emptyMap(),
    val texts: Map<Int, List<TextBox>> = emptyMap(),
    val edits: SummaryEdits = SummaryEdits(),
    /** بطاقات صنعها المستخدم بنفسه. */
    val cards: List<Card> = emptyList(),
    /** معرّفات البطاقات المميزة بنجمة (صعبة). */
    val starred: Set<String> = emptySet(),
    /** الصفحات المعلَّمة (أرقام من 0). */
    val bookmarks: Set<Int> = emptySet(),
    /** الملاحظات اللاصقة لكل صفحة. */
    val notes: Map<Int, List<StickyNote>> = emptyMap(),
    /** الأشرطة اللاصقة لكل صفحة (Tape.kt). */
    val tapes: Map<Int, List<Tape>> = emptyMap()
)

/** أطول ضلع لصورة تصبح صفحة (بكسل): واضحة للقراءة والكتابة عليها دون ملف ضخم. */
private const val IMAGE_PAGE_MAX = 2200

/**
 * كل الملفات داخل مساحة التطبيق الخاصة:
 *  files/docs/<id>.pdf          نسخة المستند المستورد
 *  files/annotations/<id>.json  الكتابة اليدوية والصور والتمييزات الملتقطة ومربعات النص
 *  files/images/<id>/           ملفات الصور المضافة
 *  files/ocr/<id>/<page>.json   نتيجة القراءة الضوئية لكل صفحة
 *  files/thumbs/<id>.jpg        الصورة المصغرة
 *  files/library.json           فهرس المكتبة
 */
class LibraryRepository(context: Context) {
    private val resolver = context.contentResolver
    private val root = context.filesDir
    private val docsDir = File(root, "docs").apply { mkdirs() }
    private val annDir = File(root, "annotations").apply { mkdirs() }
    private val thumbDir = File(root, "thumbs").apply { mkdirs() }
    private val imgRoot = File(root, "images").apply { mkdirs() }
    private val ocrRoot = File(root, "ocr").apply { mkdirs() }
    /** القراءة المحسّنة للملخصات، منفصلة عن القراءة العادية. */
    private val richRoot = File(root, "ocr2").apply { mkdirs() }
    private val partsRoot = File(root, "parts").apply { mkdirs() }
    /** مرفقات تطبيق الآيباد في النسخ القابلة للتعديل: تُحفظ كما هي ويُعاد إرفاقها عند التصدير. */
    private val extrasRoot = File(root, "extras").apply { mkdirs() }
    private val pagesDir = File(root, "pages").apply { mkdirs() }
    /** مقاسات صفحات كل ملف، محفوظة بعد أول فتح (تُستنتج من الملف نفسه عند الحاجة). */
    private val sizesDir = File(root, "sizes").apply { mkdirs() }
    private val indexFile = File(root, "library.json")
    private val statsFile = File(root, "stats.json")
    private val periodsFile = File(root, "periods.json")
    private val srsDir = File(root, "srs").apply { mkdirs() }

    private val writer = Executors.newSingleThreadExecutor { r ->
        Thread(r, "mynotes-writer").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    private val thumbCache = LruCache<String, Bitmap>(40)

    fun file(entry: DocEntry): File = File(docsDir, entry.fileName)

    fun imageFile(docId: String, name: String): File = File(File(imgRoot, docId), name)

    fun partsDir(docId: String): File = File(partsRoot, docId)

    fun extrasDir(docId: String): File = File(extrasRoot, docId)

    // مسارات ملفات المستند (لحزمة المادة)
    fun annFile(docId: String): File = File(annDir, "$docId.json")
    fun thumbFile(docId: String): File = File(thumbDir, "$docId.jpg")
    fun pagesFile(docId: String): File = File(pagesDir, "$docId.json")
    fun imagesDir(docId: String): File = File(imgRoot, docId)
    fun mainFile(fileName: String): File = File(docsDir, fileName)
    fun dropThumb(docId: String) = thumbCache.remove(docId)

    // ---------- أدوات مساعدة ----------

    private fun atomicWrite(target: File, text: String) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.renameTo(target)
        }
    }

    private fun queryName(uri: Uri): String? =
        try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (e: Throwable) {
            null
        }

    private fun querySize(uri: Uri): Long =
        try {
            resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
            } ?: -1L
        } catch (e: Throwable) {
            -1L
        }

    private fun probePageCount(f: File): Int {
        val pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
        try {
            val r = PdfRenderer(pfd)
            try {
                return r.pageCount
            } finally {
                r.close()
            }
        } finally {
            pfd.close()
        }
    }

    // ---------- الفهرس ----------

    fun loadIndex(): List<DocEntry> {
        if (!indexFile.exists()) return emptyList()
        return try {
            val arr = JSONObject(indexFile.readText()).getJSONArray("docs")
            (0 until arr.length()).mapNotNull { i ->
                try {
                    val o = arr.getJSONObject(i)
                    DocEntry(
                        id = o.getString("id"),
                        name = o.getString("name"),
                        type = DocType.fromExt(o.optString("type", "pdf")) ?: DocType.PDF,
                        fileName = o.getString("file"),
                        sizeBytes = o.optLong("size"),
                        pageCount = o.optInt("pages"),
                        addedAt = o.optLong("added"),
                        lastOpened = o.optLong("opened"),
                        favorite = o.optBoolean("fav"),
                        lastPage = o.optInt("page"),
                        isNote = o.optBoolean("note"),
                        readMs = o.optLong("read"),
                        folder = o.optString("folder", ""),
                        locked = o.optBoolean("lock", false),
                        coverColor = o.optInt("cover", 0),
                        stickers = StickerSet.read(o),
                        coverStyle = o.optInt("coverStyle", -1),
                        coverKind = o.optInt("coverKind", 0),
                        coverImage = o.optString("coverImage", ""),
                        coverFlags = o.optInt("coverFlags", 7),
                        coverPage = o.optInt("coverPage", 0),
                        paper = o.optString("paper", ""),
                        isMap = o.optBoolean("map", false)
                    )
                } catch (e: Throwable) {
                    null
                }
            }
        } catch (e: Throwable) {
            try {
                indexFile.copyTo(File(root, "library.json.bad"), overwrite = true)
            } catch (x: Throwable) {
            }
            emptyList()
        }
    }

    suspend fun saveIndex(list: List<DocEntry>) {
        withContext(writer) {
            try {
                val arr = JSONArray()
                list.forEach { e ->
                    arr.put(
                        JSONObject()
                            .put("id", e.id)
                            .put("name", e.name)
                            .put("type", e.type.ext)
                            .put("file", e.fileName)
                            .put("size", e.sizeBytes)
                            .put("pages", e.pageCount)
                            .put("added", e.addedAt)
                            .put("opened", e.lastOpened)
                            .put("fav", e.favorite)
                            .put("page", e.lastPage)
                            .put("note", e.isNote)
                            .put("read", e.readMs)
                            .put("folder", e.folder)
                            .put("lock", e.locked)
                            .put("cover", e.coverColor)
                            .put("coverStyle", e.coverStyle)
                            .put("coverKind", e.coverKind)
                            .put("coverImage", e.coverImage)
                            .put("coverFlags", e.coverFlags)
                            .put("coverPage", e.coverPage)
                            .put("paper", e.paper)
                            .put("map", e.isMap)
                            .let { StickerSet.write(it, e.stickers) }
                    )
                }
                atomicWrite(indexFile, JSONObject().put("version", 1).put("docs", arr).toString())
            } catch (e: Throwable) {
            }
        }
    }

    // ---------- إحصاءات الدراسة ----------

    /** مفاتيح: "2026-10-22" مجموع اليوم، و"2026-10-22|<id>" وقت مستند في ذلك اليوم (مللي ثانية). */
    fun loadStats(): Map<String, Long> {
        if (!statsFile.exists()) return emptyMap()
        return try {
            val o = JSONObject(statsFile.readText())
            val out = HashMap<String, Long>()
            for (k in o.keys()) out[k] = o.optLong(k)
            out
        } catch (e: Throwable) {
            emptyMap()
        }
    }

    /** فترات التركيز: [بداية، نهاية، موضوع] لكل فترة. */
    fun loadPeriods(): List<FocusPeriod> {
        if (!periodsFile.exists()) return emptyList()
        return try {
            val a = JSONArray(periodsFile.readText())
            (0 until a.length()).map { i -> a.getJSONArray(i).let { FocusPeriod(it.getLong(0), it.getLong(1), it.optString(2)) } }
        } catch (e: Throwable) {
            emptyList()
        }
    }

    private var savedPeriods: List<FocusPeriod>? = null

    suspend fun savePeriods(list: List<FocusPeriod>) {
        withContext(writer) {
            if (list == savedPeriods) return@withContext
            try {
                val a = JSONArray()
                list.forEach { a.put(JSONArray().put(it.start).put(it.end).put(it.subject)) }
                atomicWrite(periodsFile, a.toString())
                savedPeriods = list
            } catch (e: Throwable) {
            }
        }
    }

    suspend fun saveStats(stats: Map<String, Long>) {
        withContext(writer) {
            try {
                val o = JSONObject()
                stats.forEach { (k, v) -> o.put(k, v) }
                atomicWrite(statsFile, o.toString())
            } catch (e: Throwable) {
            }
        }
    }

    // ---------- بطاقات المراجعة (المراجعة المتباعدة) ----------

    fun loadSrs(docId: String): Map<String, SrsState> {
        val f = File(srsDir, "$docId.json")
        if (!f.exists()) return emptyMap()
        return try {
            val o = JSONObject(f.readText())
            val out = HashMap<String, SrsState>()
            for (k in o.keys()) {
                val a = o.getJSONArray(k)
                out[k] = SrsState(a.getDouble(0).toFloat(), a.getInt(1), a.getLong(2), a.getInt(3), a.optLong(4, -1L))
            }
            out
        } catch (e: Throwable) {
            emptyMap()
        }
    }

    suspend fun saveSrs(docId: String, data: Map<String, SrsState>) {
        withContext(writer) {
            try {
                val o = JSONObject()
                data.forEach { (k, s) ->
                    o.put(k, JSONArray().put(s.ease.toDouble()).put(s.interval).put(s.due).put(s.reps).put(s.intro))
                }
                atomicWrite(File(srsDir, "$docId.json"), o.toString())
            } catch (e: Throwable) {
            }
        }
    }

    // ---------- الاستيراد والنسخ والحذف ----------

    /** ينسخ الملف إلى مساحة التطبيق ويتحقق أنه سليم. يجب استدعاؤها خارج الخيط الرئيسي. */
    /**
     * progress(نسبة 0..1، المرحلة) يُستدعى أثناء النسخ وقراءة الصفحات؛ cancelled() يوقف الاستيراد.
     */
    fun importFile(
        uri: Uri,
        progress: (Float, String) -> Unit = { _, _ -> },
        cancelled: () -> Boolean = { false }
    ): DocEntry {
        val displayName = queryName(uri) ?: "document.pdf"
        val ext = displayName.substringAfterLast('.', "").lowercase()
        val mime = try {
            resolver.getType(uri)
        } catch (e: Throwable) {
            null
        }
        val type = when {
            mime == DocType.PDF.mime || ext == "pdf" -> DocType.PDF
            else -> DocType.fromExt(ext)
        }
        if (type == null || !type.supported) throw IOException(L("نوع الملف غير مدعوم بعد", "This file type is not supported yet"))

        val id = UUID.randomUUID().toString()
        val fileName = "$id.${type.ext}"
        val dest = File(docsDir, fileName)
        try {
            val input = resolver.openInputStream(uri) ?: throw IOException(L("تعذر قراءة الملف", "Could not read the file"))
            val total = querySize(uri)
            input.use { ins ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(256 * 1024)
                    var done = 0L
                    var lastP = -1
                    while (true) {
                        if (cancelled()) throw java.util.concurrent.CancellationException()
                        val n = ins.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) {
                            val p = (done * 85 / total).toInt()
                            if (p != lastP) { lastP = p; progress(p / 100f, L("نسخ الملف…", "Copying the file…")) }
                        }
                    }
                }
            }
            progress(0.88f, L("قراءة الصفحات…", "Reading the pages…"))
            // نسخة «قابلة للتعديل» من هامش: تُستعاد تعليقاتها قابلة للتعديل
            if (type == DocType.PDF) {
                EditablePdf.restore(dest, { json -> atomicWrite(File(annDir, "$id.json"), json) }, File(imgRoot, id), File(extrasRoot, id))
            }
            val pages = probePageCount(dest)
            if (pages <= 0) throw IOException(L("الملف فارغ", "The file is empty"))
            val now = System.currentTimeMillis()
            val entry = DocEntry(
                id = id,
                name = displayName.substringBeforeLast('.', displayName).ifBlank { L("مستند", "Document") },
                type = type,
                fileName = fileName,
                sizeBytes = dest.length(),
                pageCount = pages,
                addedAt = now,
                lastOpened = 0L,
                favorite = false,
                lastPage = 0
            )
            progress(0.95f, L("تجهيز الغلاف…", "Preparing the cover…"))
            makeThumbnail(entry)
            progress(1f, L("تم", "Done"))
            return entry
        } catch (t: Throwable) {
            dest.delete()
            throw t
        }
    }

    fun duplicate(src: DocEntry, suffix: String): DocEntry {
        val id = UUID.randomUUID().toString()
        val fileName = "$id.${src.type.ext}"
        file(src).copyTo(File(docsDir, fileName))
        File(annDir, "${src.id}.json").takeIf { it.exists() }?.copyTo(File(annDir, "$id.json"))
        File(thumbDir, "${src.id}.jpg").takeIf { it.exists() }?.copyTo(File(thumbDir, "$id.jpg"))
        File(imgRoot, src.id).takeIf { it.exists() }?.copyRecursively(File(imgRoot, id))
        File(ocrRoot, src.id).takeIf { it.exists() }?.copyRecursively(File(ocrRoot, id))
        File(richRoot, src.id).takeIf { it.exists() }?.copyRecursively(File(richRoot, id))
        File(pagesDir, "${src.id}.json").takeIf { it.exists() }?.copyTo(File(pagesDir, "$id.json"))
        File(partsRoot, src.id).takeIf { it.exists() }?.copyRecursively(File(partsRoot, id))
        File(extrasRoot, src.id).takeIf { it.exists() }?.copyRecursively(File(extrasRoot, id))
        return src.copy(
            id = id,
            name = src.name + suffix,
            fileName = fileName,
            addedAt = System.currentTimeMillis(),
            lastOpened = 0L,
            favorite = false,
            lastPage = 0,
            readMs = 0L,
            // للنسخة صورة غلافها وملصقها الخاصان، فلا يحذفهما حذف المستند الأصلي
            coverImage = if (src.coverImage.isEmpty()) "" else CoverImages.copy(src.coverImage) ?: "",
            stickers = StickerSet.own(src.stickers, copyOwn = true)
        )
    }

    fun delete(entry: DocEntry) {
        file(entry).delete()
        File(annDir, "${entry.id}.json").delete()
        File(thumbDir, "${entry.id}.jpg").delete()
        LastPage.drop(entry.id)
        File(imgRoot, entry.id).deleteRecursively()
        File(ocrRoot, entry.id).deleteRecursively()
        File(richRoot, entry.id).deleteRecursively()
        File(pagesDir, "${entry.id}.json").delete()
        File(sizesDir, "${entry.id}.json").delete()
        File(partsRoot, entry.id).deleteRecursively()
        File(extrasRoot, entry.id).deleteRecursively()
        File(srsDir, "${entry.id}.json").delete()
        if (entry.coverImage.isNotEmpty()) CoverImages.delete(entry.coverImage)
        thumbCache.remove(entry.id)
        PageCache.removePrefix("${entry.id}:")
    }

    // ---------- الصور المصغرة ----------

    fun thumbnail(entry: DocEntry): Bitmap? {
        thumbCache.get(entry.id)?.let { return it }
        val f = File(thumbDir, entry.id + ".jpg")
        if (!f.exists()) makeThumbnail(entry)
        if (!f.exists()) return null
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
        val b = BitmapFactory.decodeFile(f.absolutePath, opts)
        if (b != null) thumbCache.put(entry.id, b)
        return b
    }

    private fun makeThumbnail(entry: DocEntry) {
        try {
            val pfd = ParcelFileDescriptor.open(file(entry), ParcelFileDescriptor.MODE_READ_ONLY)
            try {
                val r = PdfRenderer(pfd)
                try {
                    val page = r.openPage(0)
                    try {
                        val w = 420
                        val h = (w * page.height.toFloat() / page.width).toInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(android.graphics.Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        File(thumbDir, entry.id + ".jpg").outputStream().use { out ->
                            bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
                        }
                        bmp.recycle()
                    } finally {
                        page.close()
                    }
                } finally {
                    r.close()
                }
            } finally {
                pfd.close()
            }
        } catch (e: Throwable) {
        }
    }

    // ---------- الكتابة اليدوية والصور المضافة ----------

    fun loadDocData(id: String): DocData {
        val f = File(annDir, "$id.json")
        if (!f.exists()) return DocData(emptyMap(), emptyMap())
        return try {
            parseDocData(f.readText())
        } catch (e: Throwable) {
            try {
                f.copyTo(File(annDir, "$id.json.bad"), overwrite = true)
            } catch (x: Throwable) {
            }
            DocData(emptyMap(), emptyMap())
        }
    }

    /** يقرأ بيانات المستند من نص JSON (يرمي استثناءً إن كان تالفًا). */
    fun parseDocData(text: String): DocData {
        run {
            val root = JSONObject(text)

            val ink = HashMap<Int, List<Ink>>()
            val pages = root.optJSONObject("pages")
            if (pages != null) {
                for (key in pages.keys()) {
                    val arr = pages.getJSONArray(key)
                    val list = ArrayList<Ink>(arr.length())
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        val flat = o.getJSONArray("p")
                        val pts = ArrayList<Pt>(flat.length() / 3)
                        var j = 0
                        while (j + 2 < flat.length()) {
                            pts.add(
                                Pt(
                                    flat.getDouble(j).toFloat(),
                                    flat.getDouble(j + 1).toFloat(),
                                    flat.getDouble(j + 2).toFloat()
                                )
                            )
                            j += 3
                        }
                        val kind = try {
                            Tool.valueOf(o.optString("k", "FOUNTAIN"))
                        } catch (e: Throwable) {
                            Tool.FOUNTAIN
                        }
                        val safeKind = if (kind == Tool.ERASER || kind == Tool.LASER) Tool.FOUNTAIN else kind
                        list.add(Ink(pts, Color(o.getInt("c")), o.getDouble("w").toFloat(), safeKind, o.optLong("t", 0L), o.optInt("ls", 0), o.optBoolean("sh", false), o.optBoolean("fl", false), o.optDouble("lf", -1.0).toFloat(), o.optDouble("ef", 0.0).toFloat(), o.optBoolean("sf", false), o.optDouble("sfa", SHAPE_FILL_ALPHA.toDouble()).toFloat(), o.optString("wd", ""), o.optLong("wi", 0L), o.optBoolean("jn", false)))
                    }
                    ink[key.toInt()] = list
                }
            }

            val images = HashMap<Int, List<ImageItem>>()
            val imgArr = root.optJSONArray("images")
            if (imgArr != null) {
                val all = ArrayList<ImageItem>()
                for (i in 0 until imgArr.length()) {
                    try {
                        val o = imgArr.getJSONObject(i)
                        all.add(
                            ImageItem(
                                id = o.getString("id"),
                                file = o.getString("file"),
                                page = o.getInt("page"),
                                x = o.getDouble("x").toFloat(),
                                y = o.getDouble("y").toFloat(),
                                w = o.getDouble("w").toFloat(),
                                aspect = o.getDouble("a").toFloat(),
                                rot = o.optDouble("r", 0.0).toFloat()
                            )
                        )
                    } catch (e: Throwable) {
                    }
                }
                all.groupBy { it.page }.forEach { (p, l) -> images[p] = l }
            }

            val marks = HashMap<Int, List<TextMark>>()
            val markArr = root.optJSONArray("marks")
            if (markArr != null) {
                val all = ArrayList<TextMark>()
                for (i in 0 until markArr.length()) {
                    try {
                        val o = markArr.getJSONObject(i)
                        val flat = o.getJSONArray("r")
                        val rects = ArrayList<MarkRect>(flat.length() / 4)
                        var j = 0
                        while (j + 3 < flat.length()) {
                            rects.add(
                                MarkRect(
                                    flat.getDouble(j).toFloat(),
                                    flat.getDouble(j + 1).toFloat(),
                                    flat.getDouble(j + 2).toFloat(),
                                    flat.getDouble(j + 3).toFloat()
                                )
                            )
                            j += 4
                        }
                        val em = o.optJSONArray("em")
                        val sr = o.optJSONArray("sr")
                        val strong = ArrayList<MarkRect>()
                        if (sr != null) {
                            var k = 0
                            while (k + 3 < sr.length()) {
                                strong.add(
                                    MarkRect(
                                        sr.getDouble(k).toFloat(), sr.getDouble(k + 1).toFloat(),
                                        sr.getDouble(k + 2).toFloat(), sr.getDouble(k + 3).toFloat()
                                    )
                                )
                                k += 4
                            }
                        }
                        all.add(
                            TextMark(
                                id = o.getString("id"),
                                page = o.getInt("page"),
                                rects = rects,
                                color = Color(o.getInt("c")),
                                text = o.optString("t", ""),
                                createdAt = o.optLong("at"),
                                level = o.optInt("lv", 1),
                                emphasis = if (em == null) emptyList() else (0 until em.length()).map { em.getString(it) },
                                strongRects = strong,
                                inSummary = o.optBoolean("sum", true),
                                source = o.optJSONArray("src")?.let { a -> MarkSource.of(List(a.length()) { a.getInt(it) }) },
                                image = o.optJSONObject("img")?.let { g ->
                                    val b = g.getJSONArray("b")
                                    MarkImage(
                                        // اسم فقط: ملف مستورد لا يصل إلى خارج مجلد صور المستند
                                        File(g.getString("f")).name,
                                        MarkRect(b.getDouble(0).toFloat(), b.getDouble(1).toFloat(), b.getDouble(2).toFloat(), b.getDouble(3).toFloat()),
                                        g.optDouble("a", 1.0).toFloat().takeIf { it > 0f } ?: 1f, g.optBoolean("free")
                                    )
                                }
                            )
                        )
                    } catch (e: Throwable) {
                    }
                }
                all.groupBy { it.page }.forEach { (p, l) -> marks[p] = l }
            }

            val texts = HashMap<Int, List<TextBox>>()
            val textArr = root.optJSONArray("texts")
            if (textArr != null) {
                val all = ArrayList<TextBox>()
                for (i in 0 until textArr.length()) {
                    try {
                        val o = textArr.getJSONObject(i)
                        all.add(
                            TextBox(
                                id = o.getString("id"),
                                page = o.getInt("page"),
                                x = o.getDouble("x").toFloat(),
                                y = o.getDouble("y").toFloat(),
                                w = o.getDouble("w").toFloat(),
                                text = o.optString("t", ""),
                                color = Color(o.getInt("c")),
                                size = o.getDouble("s").toFloat(),
                                sticky = o.optBoolean("st", false),
                                linkDoc = o.optString("ld", "").ifEmpty { null },
                                linkPage = o.optInt("lp", 0),
                                font = o.optString("f", ""),
                                ink = parseInkArray(o.optJSONArray("ink")),
                                alts = o.optJSONObject("alts")?.let { ao ->
                                    ao.keys().asSequence().associateWith { k ->
                                        val arr = ao.optJSONArray(k)
                                        if (arr == null) emptyList() else (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotEmpty() }
                                    }
                                } ?: emptyMap(),
                                bold = o.optBoolean("b", false),
                                italic = o.optBoolean("i", false),
                                underline = o.optBoolean("u", false),
                                align = o.optInt("al", 0)
                            )
                        )
                    } catch (e: Throwable) {
                    }
                }
                all.groupBy { it.page }.forEach { (p, l) -> texts[p] = l }
            }
            val cards = root.optJSONArray("cards")?.let { a ->
                (0 until a.length()).mapNotNull { i ->
                    try {
                        val o = a.getJSONObject(i)
                        Card(o.getString("id"), o.getString("f"), o.getString("b"))
                    } catch (e: Throwable) {
                        null
                    }
                }
            } ?: emptyList()
            val starred = root.optJSONArray("starred")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: emptySet()
            val bookmarks = root.optJSONArray("bookmarks")?.let { a -> (0 until a.length()).map { a.getInt(it) }.toSet() } ?: emptySet()
            val notes = HashMap<Int, List<StickyNote>>()
            root.optJSONArray("notes")?.let { a ->
                val all = ArrayList<StickyNote>()
                for (i in 0 until a.length()) {
                    try {
                        val o = a.getJSONObject(i)
                        val inks = ArrayList<Ink>()
                        o.optJSONArray("ink")?.let { ia ->
                            for (k in 0 until ia.length()) {
                                val so = ia.getJSONObject(k)
                                val flat = so.getJSONArray("p")
                                val pts = ArrayList<Pt>(flat.length() / 3)
                                var j = 0
                                while (j + 2 < flat.length()) {
                                    pts.add(Pt(flat.getDouble(j).toFloat(), flat.getDouble(j + 1).toFloat(), flat.getDouble(j + 2).toFloat()))
                                    j += 3
                                }
                                val kind = try { Tool.valueOf(so.optString("k", "FOUNTAIN")) } catch (e: Throwable) { Tool.FOUNTAIN }
                                inks.add(Ink(pts, Color(so.getInt("c")), so.getDouble("w").toFloat(), kind, so.optLong("t", 0L), so.optInt("ls", 0), so.optBoolean("sh", false), so.optBoolean("fl", false), so.optDouble("lf", -1.0).toFloat(), so.optDouble("ef", 0.0).toFloat(), so.optBoolean("sf", false), so.optDouble("sfa", SHAPE_FILL_ALPHA.toDouble()).toFloat(), so.optString("wd", ""), so.optLong("wi", 0L), so.optBoolean("jn", false)))
                            }
                        }
                        all.add(
                            StickyNote(
                                id = o.getString("id"), page = o.getInt("page"),
                                x = o.getDouble("x").toFloat(), y = o.getDouble("y").toFloat(),
                                w = o.getDouble("w").toFloat(), h = o.getDouble("h").toFloat(),
                                color = o.getInt("c"), style = o.optInt("st", 0),
                                collapsed = o.optBoolean("cl", false), author = o.optString("a", ""),
                                ink = inks, text = o.optString("tx", "")
                            )
                        )
                    } catch (e: Throwable) {
                    }
                }
                all.groupBy { it.page }.forEach { (p, l) -> notes[p] = l }
            }
            return DocData(ink, images, marks, texts, parseEdits(root.optJSONObject("summary")), cards, starred, bookmarks, notes, parseTapes(root.optJSONArray("tapes")))
        }
    }

    /** نص JSON لبيانات المستند (الكتابة، الصور، التمييز، النصوص، الملاحظات…). */
    fun docDataJson(data: DocData): String {
        val ink = data.ink
        val images = data.images
            val pages = JSONObject()
            ink.forEach { (page, list) ->
                if (list.isNotEmpty()) {
                    val arr = JSONArray()
                    list.forEach { s ->
                        val flat = JSONArray()
                        s.pts.forEach {
                            flat.put(it.x.toDouble())
                            flat.put(it.y.toDouble())
                            flat.put(it.p.toDouble())
                        }
                        arr.put(
                            JSONObject()
                                .put("c", s.color.toArgb())
                                .put("w", s.width.toDouble())
                                .put("k", s.tool.name)
                                .put("t", s.t)
                                .apply { if (s.style != 0) put("ls", s.style); if (s.shape) put("sh", true); if (s.joint) put("jn", true); if (s.fill) put("fl", true); if (s.lineF >= 0f) { put("lf", s.lineF.toDouble()); put("ef", s.emF.toDouble()) }; if (s.shapeFill) { put("sf", true); put("sfa", s.fillAlpha.toDouble()) }; if (s.word.isNotEmpty()) { put("wd", s.word); put("wi", s.wid) } }
                                .put("p", flat)
                        )
                    }
                    pages.put(page.toString(), arr)
                }
            }
            val imgs = JSONArray()
            images.values.forEach { list ->
                list.forEach { im ->
                    imgs.put(
                        JSONObject()
                            .put("id", im.id)
                            .put("file", im.file)
                            .put("page", im.page)
                            .put("x", im.x.toDouble())
                            .put("y", im.y.toDouble())
                            .put("w", im.w.toDouble())
                            .put("a", im.aspect.toDouble())
                            .apply { if (im.rot != 0f) put("r", im.rot.toDouble()) }
                    )
                }
            }
            val marks = JSONArray()
            data.marks.values.forEach { list ->
                list.forEach { m ->
                    val flat = JSONArray()
                    m.rects.forEach {
                        flat.put(it.l.toDouble())
                        flat.put(it.t.toDouble())
                        flat.put(it.r.toDouble())
                        flat.put(it.b.toDouble())
                    }
                    marks.put(
                        JSONObject()
                            .put("id", m.id)
                            .put("page", m.page)
                            .put("c", m.color.toArgb())
                            .put("t", m.text)
                            .put("at", m.createdAt)
                            .put("r", flat)
                            .put("lv", m.level)
                            .put("sum", m.inSummary)
                            .put("em", JSONArray().apply { m.emphasis.forEach { put(it) } })
                            .put("sr", JSONArray().apply {
                                m.strongRects.forEach {
                                    put(it.l.toDouble()); put(it.t.toDouble()); put(it.r.toDouble()); put(it.b.toDouble())
                                }
                            })
                            .apply {
                                m.source?.let { put("src", JSONArray(it.toInts())) }
                                m.image?.let { g ->
                                    put("img", JSONObject().put("f", g.file).put("a", g.aspect.toDouble()).put("free", g.free).put("b", JSONArray().apply {
                                        put(g.box.l.toDouble()); put(g.box.t.toDouble()); put(g.box.r.toDouble()); put(g.box.b.toDouble())
                                    }))
                                }
                            }
                    )
                }
            }
            val texts = JSONArray()
            data.texts.values.forEach { list ->
                list.forEach { tb ->
                    texts.put(
                        JSONObject()
                            .put("id", tb.id)
                            .put("page", tb.page)
                            .put("x", tb.x.toDouble())
                            .put("y", tb.y.toDouble())
                            .put("w", tb.w.toDouble())
                            .put("t", tb.text)
                            .put("c", tb.color.toArgb())
                            .put("s", tb.size.toDouble())
                            .put("st", tb.sticky)
                            .put("ld", tb.linkDoc ?: "")
                            .put("lp", tb.linkPage)
                            .apply {
                                if (tb.font.isNotEmpty()) put("f", tb.font)
                                if (tb.bold) put("b", true)
                                if (tb.italic) put("i", true)
                                if (tb.underline) put("u", true)
                                if (tb.align != 0) put("al", tb.align)
                                if (tb.ink.isNotEmpty()) put("ink", inkArray(tb.ink))
                                if (tb.alts.isNotEmpty()) put("alts", JSONObject().apply {
                                    tb.alts.forEach { (k, v) -> put(k, JSONArray(v)) }
                                })
                            }
                    )
                }
            }
            return JSONObject().put("version", 3).put("pages", pages).put("images", imgs)
                    .put("marks", marks).put("texts", texts).put("summary", editsJson(data.edits))
                    .put("cards", JSONArray().apply {
                        data.cards.forEach { c -> put(JSONObject().put("id", c.id).put("f", c.front).put("b", c.back)) }
                    })
                    .put("starred", JSONArray().apply { data.starred.forEach { put(it) } })
                    .put("bookmarks", JSONArray().apply { data.bookmarks.sorted().forEach { put(it) } })
                    .apply { if (data.tapes.values.any { it.isNotEmpty() }) put("tapes", tapesJson(data.tapes)) }
                    .put("notes", JSONArray().apply {
                        data.notes.values.forEach { list ->
                            list.forEach { n ->
                                put(
                                    JSONObject().put("id", n.id).put("page", n.page)
                                        .put("x", n.x.toDouble()).put("y", n.y.toDouble())
                                        .put("w", n.w.toDouble()).put("h", n.h.toDouble())
                                        .put("c", n.color).put("st", n.style).put("cl", n.collapsed).put("a", n.author).put("tx", n.text)
                                        .put("ink", JSONArray().apply {
                                            n.ink.forEach { s ->
                                                val flat = JSONArray()
                                                s.pts.forEach { flat.put(it.x.toDouble()); flat.put(it.y.toDouble()); flat.put(it.p.toDouble()) }
                                                put(
                                                    JSONObject().put("c", s.color.toArgb()).put("w", s.width.toDouble())
                                                        .put("k", s.tool.name).put("t", s.t)
                                                        .apply { if (s.style != 0) put("ls", s.style); if (s.shape) put("sh", true); if (s.joint) put("jn", true); if (s.fill) put("fl", true); if (s.lineF >= 0f) { put("lf", s.lineF.toDouble()); put("ef", s.emF.toDouble()) }; if (s.shapeFill) { put("sf", true); put("sfa", s.fillAlpha.toDouble()) }; if (s.word.isNotEmpty()) { put("wd", s.word); put("wi", s.wid) } }
                                                        .put("p", flat)
                                                )
                                            }
                                        })
                                )
                            }
                        }
                    })
                    .toString()
    }

    /** يعود بعد أن يُكتب كل ما طُلب حفظه قبله. */
    suspend fun afterWrites() = withContext(writer) { }

    suspend fun saveDocData(id: String, data: DocData) {
        withContext(writer) {
            try {
                atomicWrite(File(annDir, "$id.json"), docDataJson(data))
            } catch (e: Throwable) {
            }
        }
    }

    private fun parseEdits(o: JSONObject?): SummaryEdits {
        if (o == null) return SummaryEdits()
        return try {
            val order = o.optJSONArray("order")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
            val kinds = HashMap<String, String>()
            o.optJSONObject("kinds")?.let { k -> for (key in k.keys()) kinds[key] = k.getString(key) }
            val tables = o.optJSONArray("tables")?.let { a ->
                (0 until a.length()).map { i ->
                    val t = a.getJSONObject(i)
                    val ks = t.getJSONArray("keys")
                    val rowsArr = t.optJSONArray("rows")
                    TableGroup(
                        id = t.getString("id"),
                        keys = (0 until ks.length()).map { ks.getString(it) },
                        oneRow = t.optBoolean("row"),
                        cols = t.optInt("cols", 0),
                        rows = rowsArr?.let { ra ->
                            (0 until ra.length()).map { r ->
                                val cells = ra.getJSONArray(r)
                                (0 until cells.length()).map { cells.getString(it) }
                            }
                        },
                        header = t.optBoolean("header", true)
                    )
                }
            } ?: emptyList()
            SummaryEdits(order, kinds, tables, parseMap(o.optJSONObject("map")))
        } catch (e: Throwable) {
            SummaryEdits()
        }
    }

    private fun editsJson(e: SummaryEdits): JSONObject {
        val kinds = JSONObject()
        e.kinds.forEach { (k, v) -> kinds.put(k, v) }
        val tables = JSONArray()
        e.tables.forEach { g ->
            tables.put(
                JSONObject().put("id", g.id).put("row", g.oneRow).put("cols", g.cols).put("header", g.header)
                    .put("keys", JSONArray().apply { g.keys.forEach { put(it) } })
                    .apply {
                        val rows = g.rows
                        if (rows != null) {
                            put("rows", JSONArray().apply { rows.forEach { r -> put(JSONArray().apply { r.forEach { put(it) } }) } })
                        }
                    }
            )
        }
        return JSONObject()
            .put("order", JSONArray().apply { e.order.forEach { put(it) } })
            .put("kinds", kinds)
            .put("tables", tables)
            .apply { if (!e.map.isEmpty()) put("map", mapJson(e.map)) }
    }

    /** خطوط كتابة يدوية بنفس صيغة الحفظ («p» نقاط مسطحة x,y,ضغط). */
    private fun inkArray(list: List<Ink>): JSONArray = JSONArray().apply {
        list.forEach { s ->
            val flat = JSONArray()
            s.pts.forEach { flat.put(it.x.toDouble()); flat.put(it.y.toDouble()); flat.put(it.p.toDouble()) }
            put(
                JSONObject().put("c", s.color.toArgb()).put("w", s.width.toDouble()).put("k", s.tool.name).put("t", s.t)
                    .apply { if (s.style != 0) put("ls", s.style); if (s.shape) put("sh", true); if (s.joint) put("jn", true); if (s.fill) put("fl", true); if (s.lineF >= 0f) { put("lf", s.lineF.toDouble()); put("ef", s.emF.toDouble()) }; if (s.shapeFill) { put("sf", true); put("sfa", s.fillAlpha.toDouble()) }; if (s.word.isNotEmpty()) { put("wd", s.word); put("wi", s.wid) } }
                    .put("p", flat)
            )
        }
    }

    private fun parseInkArray(a: JSONArray?): List<Ink> {
        if (a == null) return emptyList()
        val out = ArrayList<Ink>()
        for (k in 0 until a.length()) {
            try {
                val so = a.getJSONObject(k)
                val flat = so.getJSONArray("p")
                val pts = ArrayList<Pt>(flat.length() / 3)
                var j = 0
                while (j + 2 < flat.length()) {
                    pts.add(Pt(flat.getDouble(j).toFloat(), flat.getDouble(j + 1).toFloat(), flat.getDouble(j + 2).toFloat()))
                    j += 3
                }
                val kind = try { Tool.valueOf(so.optString("k", "FOUNTAIN")) } catch (e: Throwable) { Tool.FOUNTAIN }
                out.add(Ink(pts, Color(so.getInt("c")), so.getDouble("w").toFloat(), kind, so.optLong("t", 0L), so.optInt("ls", 0), so.optBoolean("sh", false), so.optBoolean("fl", false), so.optDouble("lf", -1.0).toFloat(), so.optDouble("ef", 0.0).toFloat(), so.optBoolean("sf", false), so.optDouble("sfa", SHAPE_FILL_ALPHA.toDouble()).toFloat(), so.optString("wd", ""), so.optLong("wi", 0L), so.optBoolean("jn", false)))
            } catch (e: Throwable) {
            }
        }
        return out
    }

    private fun parseMap(o: JSONObject?): MapEdits {
        if (o == null) return MapEdits()
        return try {
            val nodes = LinkedHashMap<String, MapNodeEdit>()
            o.optJSONObject("nodes")?.let { n ->
                for (k in n.keys()) {
                    val v = n.getJSONObject(k)
                    val role = runCatching { MapRole.valueOf(v.getString("role")) }.getOrNull() ?: continue
                    if (role == MapRole.HIDDEN) continue
                    val pos = if (v.has("pos")) v.optDouble("pos") else null
                    nodes[k] = MapNodeEdit(role, v.optString("parent").takeIf { it.isNotEmpty() }, pos)
                }
            }
            val collapsed = o.optJSONArray("collapsed")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: emptySet()
            val texts = LinkedHashMap<String, String>()
            o.optJSONObject("texts")?.let { tx -> for (k in tx.keys()) tx.optString(k).takeIf { it.isNotBlank() }?.let { texts[k] = it } }
            val free = LinkedHashMap<String, String>()
            o.optJSONObject("free")?.let { fr -> for (k in fr.keys()) fr.optString(k).takeIf { it.isNotBlank() }?.let { free[k] = it } }
            MapEdits(nodes, collapsed, texts, free)
        } catch (e: Throwable) {
            MapEdits()
        }
    }

    private fun mapJson(m: MapEdits): JSONObject {
        val nodes = JSONObject()
        m.nodes.forEach { (k, v) ->
            nodes.put(k, JSONObject().put("role", v.role.name).apply {
                v.parent?.let { put("parent", it) }
                v.pos?.let { put("pos", it) }
            })
        }
        return JSONObject().put("nodes", nodes)
            .put("collapsed", JSONArray().apply { m.collapsed.forEach { put(it) } })
            .apply { if (m.texts.isNotEmpty()) put("texts", JSONObject().apply { m.texts.forEach { (k, v) -> put(k, v) } }) }
            .apply { if (m.free.isNotEmpty()) put("free", JSONObject().apply { m.free.forEach { (k, v) -> put(k, v) } }) }
    }

    /** يحفظ صورة جاهزة (مثل الخريطة الذهنية) لتوضع على صفحة. خارج الخيط الرئيسي. */
    fun saveImage(docId: String, bmp: Bitmap): String {
        val dir = File(imgRoot, docId).apply { mkdirs() }
        // حد أقصى معقول للحجم كما في الصور المستوردة
        val k = minOf(1f, 2400f / maxOf(bmp.width, bmp.height))
        val scaled = if (k < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt().coerceAtLeast(1), (bmp.height * k).toInt().coerceAtLeast(1), true) else bmp
        val name = UUID.randomUUID().toString() + ".png"
        File(dir, name).outputStream().use { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return name
    }

    /** ينسخ الصورة إلى مساحة التطبيق بعد تصغيرها وتصحيح اتجاهها. خارج الخيط الرئيسي. */
    fun importImage(docId: String, uri: Uri): Pair<String, Float> {
        val dir = File(imgRoot, docId).apply { mkdirs() }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException(L("صورة غير صالحة", "Invalid image"))

        var sample = 1
        while (bounds.outWidth / sample > 2000 || bounds.outHeight / sample > 2000) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        var bmp = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: throw IOException(L("تعذر قراءة الصورة", "Could not read the image"))

        val degrees = exifDegrees(uri)
        if (degrees != 0f) {
            val m = Matrix().apply { postRotate(degrees) }
            val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            if (rotated !== bmp) bmp.recycle()
            bmp = rotated
        }

        val isPng = try {
            resolver.getType(uri) == "image/png" || uri.path?.endsWith(".png", ignoreCase = true) == true
        } catch (e: Throwable) {
            false
        }
        val name = UUID.randomUUID().toString() + if (isPng) ".png" else ".jpg"
        File(dir, name).outputStream().use { out ->
            if (isPng) bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            else bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        val aspect = bmp.width.toFloat() / bmp.height.toFloat()
        bmp.recycle()
        return Pair(name, aspect)
    }

    /** زاوية تدوير الصورة كما تحفظها الكاميرا (EXIF). */
    private fun exifDegrees(uri: Uri): Float {
        val orientation = try {
            resolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (e: Throwable) {
            ExifInterface.ORIENTATION_NORMAL
        }
        return when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
    }

    /**
     * يقرأ صورة لتصبح صفحة: أطول ضلع لها maxSide على الأكثر، باتجاهها الصحيح،
     * ومضغوطة JPEG (الشفافية تصير بيضاء). يعيد (البايتات، العرض، الارتفاع).
     */
    private fun pageJpeg(uri: Uri, maxSide: Int): Triple<ByteArray, Int, Int> {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException(L("صورة غير صالحة", "Invalid image"))
        var sample = 1
        // نصغّر عند القراءة ما دامت النتيجة تبقى قريبة من الحد، ثم نصغّر بدقة إلى الحد
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide * 3 / 4) sample *= 2
        var bmp = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: throw IOException(L("تعذر قراءة الصورة", "Could not read the image"))
        try {
            val k = minOf(1f, maxSide.toFloat() / maxOf(bmp.width, bmp.height))
            val degrees = exifDegrees(uri)
            if (k < 1f || degrees != 0f) {
                val m = Matrix().apply {
                    postScale(k, k)
                    postRotate(degrees)
                }
                val t = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                if (t !== bmp) bmp.recycle()
                bmp = t
            }
            if (bmp.hasAlpha()) {
                val flat = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
                flat.eraseColor(android.graphics.Color.WHITE)
                android.graphics.Canvas(flat).drawBitmap(bmp, 0f, 0f, null)
                bmp.recycle()
                bmp = flat
            }
            val out = java.io.ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
            return Triple(out.toByteArray(), bmp.width, bmp.height)
        } finally {
            bmp.recycle()
        }
    }

    // ---------- بنية الصفحات (إضافة صفحات وملفات) ----------

    /** guessed: صفحات لم يُقرأ مقاسها بعد؛ تُحفظ بعلامة ليُقرأ عند الفتح القادم. */
    suspend fun savePages(id: String, pages: List<PageRef>, guessed: (PageRef) -> Boolean = { false }) {
        withContext(writer) {
            try {
                val arr = JSONArray()
                pages.forEach {
                    arr.put(
                        JSONObject()
                            .put("s", it.src)
                            .put("i", it.index)
                            .put("r", it.ratio.toDouble())
                            .apply { if (guessed(it)) put("g", true) }
                    )
                }
                atomicWrite(
                    File(pagesDir, "$id.json"),
                    JSONObject().put("version", 1).put("pages", arr).toString()
                )
            } catch (e: Throwable) {
            }
        }
    }

    fun loadPages(id: String): List<PageRef>? {
        val f = File(pagesDir, "$id.json")
        if (!f.exists()) return null
        return try {
            val arr = JSONObject(f.readText()).getJSONArray("pages")
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                PageRef(o.getString("s"), o.getInt("i"), if (o.optBoolean("g")) 0f else o.getDouble("r").toFloat())
            }
        } catch (e: Throwable) {
            null
        }
    }

    // ---------- مقاسات الصفحات (حتى لا تُفتح كل صفحة عند كل فتح) ----------

    private fun sourceFile(id: String, main: File, src: String): File? = when {
        src == "main" -> main
        src.startsWith("part:") -> File(partsDir(id), src.removePrefix("part:"))
        else -> null
    }

    /** المقاسات المحفوظة لملفات المستند التي لم تتغيّر منذ حفظها. خارج الخيط الرئيسي. */
    fun loadSizes(id: String, main: File): Map<String, FloatArray> {
        val out = HashMap<String, FloatArray>()
        try {
            val f = File(sizesDir, "$id.json")
            if (!f.exists()) return out
            val root = JSONObject(f.readText())
            for (src in root.keys()) {
                val o = root.getJSONObject(src)
                val file = sourceFile(id, main, src) ?: continue
                if (file.length() != o.getLong("len") || file.lastModified() != o.getLong("mod")) continue
                val a = o.getJSONArray("r")
                out[src] = FloatArray(a.length()) { a.getDouble(it).toFloat() }
            }
        } catch (e: Throwable) {
            return emptyMap()
        }
        return out
    }

    fun hasSizes(id: String): Boolean = File(sizesDir, "$id.json").exists()

    suspend fun saveSizes(id: String, main: File, sizes: Map<String, FloatArray>) {
        withContext(writer) {
            try {
                val root = JSONObject()
                sizes.forEach { (src, list) ->
                    val file = sourceFile(id, main, src)
                    // المستند حُذف أثناء ذلك: لا يُترك له أثر
                    if (file != null && file.exists()) {
                        val a = JSONArray()
                        list.forEach { a.put(it.toDouble()) }
                        root.put(src, JSONObject().put("len", file.length()).put("mod", file.lastModified()).put("r", a))
                    }
                }
                if (root.length() > 0) atomicWrite(File(sizesDir, "$id.json"), root.toString())
            } catch (e: Throwable) {
            }
        }
    }

    /** ينسخ ملف PDF مضافًا إلى مجلد المستند. يعيد (اسم الملف، عدد الصفحات). خارج الخيط الرئيسي. */
    fun importPart(docId: String, uri: Uri): Pair<String, Int> {
        val dir = partsDir(docId).apply { mkdirs() }
        val name = UUID.randomUUID().toString() + ".pdf"
        val dest = File(dir, name)
        try {
            val input = resolver.openInputStream(uri) ?: throw IOException(L("تعذر قراءة الملف", "Could not read the file"))
            input.use { ins -> dest.outputStream().use { out -> ins.copyTo(out) } }
            val pages = probePageCount(dest)
            if (pages <= 0) throw IOException(L("الملف فارغ", "The file is empty"))
            return Pair(name, pages)
        } catch (t: Throwable) {
            dest.delete()
            throw t
        }
    }

    /** ينشئ ملاحظة جديدة: ملف PDF من صفحة A4 واحدة بالقالب المختار. خارج الخيط الرئيسي. */
    fun createNote(name: String, template: String, color: Int, pw: Int = 595, ph: Int = 842): DocEntry {
        val id = UUID.randomUUID().toString()
        val fileName = "$id.pdf"
        val dest = File(docsDir, fileName)
        val pdf = PdfDocument()
        try {
            val info = PdfDocument.PageInfo.Builder(pw, ph, 1).create()
            val page = pdf.startPage(info)
            Templates.draw(page.canvas, pw.toFloat(), ph.toFloat(), template, color)
            pdf.finishPage(page)
            dest.outputStream().use { out -> pdf.writeTo(out) }
        } catch (t: Throwable) {
            dest.delete()
            throw t
        } finally {
            pdf.close()
        }
        val entry = DocEntry(
            id = id,
            name = name.trim().ifBlank { L("ملاحظة جديدة", "New note") },
            type = DocType.PDF,
            fileName = fileName,
            sizeBytes = dest.length(),
            pageCount = 1,
            addedAt = System.currentTimeMillis(),
            lastOpened = 0L,
            favorite = false,
            lastPage = 0,
            isNote = true
        )
        makeThumbnail(entry)
        return entry
    }

    /**
     * ملاحظة من صور: كل صورة صفحة على مقاسها (العرض عرض A4 والارتفاع حسب الصورة).
     * progress(رقم الصورة) قبل كل صورة؛ cancelled() يوقف الإنشاء. يعيد (المستند، عدد الصور التي تعذرت قراءتها).
     * خارج الخيط الرئيسي.
     */
    fun createNoteFromImages(
        name: String,
        uris: List<Uri>,
        folder: String,
        progress: (Int) -> Unit,
        cancelled: () -> Boolean
    ): Pair<DocEntry, Int> {
        val id = UUID.randomUUID().toString()
        val fileName = "$id.pdf"
        val dest = File(docsDir, fileName)
        var pages = 0
        var failed = 0
        try {
            dest.outputStream().use { os ->
                val w = ImagePdfWriter(os)
                for ((i, u) in uris.withIndex()) {
                    if (cancelled()) throw java.util.concurrent.CancellationException()
                    progress(i)
                    val img = try {
                        pageJpeg(u, IMAGE_PAGE_MAX)
                    } catch (t: Throwable) {
                        failed++
                        null
                    } ?: continue
                    val (jpeg, iw, ih) = img
                    val pw = 595f
                    // صورة بانورامية أو طويلة جدًا: نحد شكل الصفحة ونضع الصورة في وسطها
                    val ph = (pw * ih / iw).coerceIn(pw / 4f, pw * 4f)
                    val k = minOf(pw / iw, ph / ih)
                    val dw = iw * k
                    val dh = ih * k
                    w.addPage(jpeg, iw, ih, pw, ph, (pw - dw) / 2f, (ph - dh) / 2f, dw, dh)
                    pages++
                }
                if (pages == 0) throw IOException(L("تعذرت قراءة الصور", "Could not read the images"))
                w.finish()
            }
            if (probePageCount(dest) != pages) throw IOException(L("تعذر إنشاء الملاحظة", "Could not create the note"))
            val entry = DocEntry(
                id = id,
                name = name.trim().ifBlank { L("ملاحظة من الصور", "Photo note") },
                type = DocType.PDF,
                fileName = fileName,
                sizeBytes = dest.length(),
                pageCount = pages,
                addedAt = System.currentTimeMillis(),
                lastOpened = 0L,
                favorite = false,
                lastPage = 0,
                isNote = true,
                folder = folder
            )
            makeThumbnail(entry)
            return Pair(entry, failed)
        } catch (t: Throwable) {
            dest.delete()
            throw t
        }
    }

    /** نسبة عرض كل صفحة إلى ارتفاعها في ملف PDF. */
    private fun pageRatios(f: File): List<Float> {
        val pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
        try {
            val r = PdfRenderer(pfd)
            try {
                return (0 until r.pageCount).map { i ->
                    val p = r.openPage(i)
                    try {
                        if (p.height > 0) p.width.toFloat() / p.height.toFloat() else 0.707f
                    } finally {
                        p.close()
                    }
                }
            } finally {
                r.close()
            }
        } finally {
            pfd.close()
        }
    }

    /**
     * يجمع عدة ملفات PDF في مستند واحد بترتيبها: أول ملف سليم هو ملف المستند الأساسي،
     * والباقي أجزاء مضافة (part:) كما في «إضافة صفحات من ملف».
     * progress(رقم الملف، النسبة، المرحلة). يعيد (المستند، صفحاته بالترتيب، عدد الملفات التي تعذرت).
     * على المستدعي حفظ الصفحات (savePages) قبل فتح المستند. خارج الخيط الرئيسي.
     */
    fun importMerged(
        uris: List<Uri>,
        name: String,
        folder: String,
        progress: (Int, Float, String) -> Unit,
        cancelled: () -> Boolean
    ): Triple<DocEntry, List<PageRef>, Int> {
        var main: DocEntry? = null
        val pages = ArrayList<PageRef>()
        var failed = 0
        var size = 0L
        try {
            for ((i, u) in uris.withIndex()) {
                if (cancelled()) throw java.util.concurrent.CancellationException()
                try {
                    val m = main
                    if (m == null) {
                        val e = importFile(u, { f, ph -> progress(i, f, ph) }, cancelled)
                        main = e
                        pages += pageRatios(file(e)).mapIndexed { k, r -> PageRef("main", k, r) }
                        size += e.sizeBytes
                    } else {
                        progress(i, 0.2f, L("نسخ الملف…", "Copying the file…"))
                        val part = importPart(m.id, u)
                        val f = File(partsDir(m.id), part.first)
                        progress(i, 0.85f, L("قراءة الصفحات…", "Reading the pages…"))
                        pages += pageRatios(f).mapIndexed { k, r -> PageRef("part:" + part.first, k, r) }
                        size += f.length()
                        progress(i, 1f, L("تم", "Done"))
                    }
                } catch (c: java.util.concurrent.CancellationException) {
                    throw c
                } catch (t: Throwable) {
                    failed++
                }
            }
            val m = main ?: throw IOException(L("تعذر الاستيراد. تأكد أن الملفات PDF سليمة.", "Import failed. Make sure the files are valid PDFs."))
            val entry = m.copy(
                name = name.trim().ifBlank { m.name },
                pageCount = pages.size,
                sizeBytes = size,
                folder = folder
            )
            return Triple(entry, pages, failed)
        } catch (t: Throwable) {
            main?.let { delete(it) }
            throw t
        }
    }

    /** يعيد كتابة نتائج القراءة الضوئية كلها (بعد إزاحة أرقام الصفحات). خارج الخيط الرئيسي. */
    fun rewriteOcr(id: String, data: Map<Int, OcrPage>) {
        File(ocrRoot, id).deleteRecursively()
        data.forEach { (page, ocrPage) -> saveOcrPage(id, page, ocrPage) }
    }

    // ---------- القراءة الضوئية ----------

    fun richStore(id: String) = RichStore(File(richRoot, id))

    fun saveOcrPage(id: String, page: Int, data: OcrPage) {
        try {
            val dir = File(ocrRoot, id).apply { mkdirs() }
            val arr = JSONArray()
            data.words.forEach { w ->
                arr.put(
                    JSONArray()
                        .put(w.text)
                        .put(w.l.toDouble())
                        .put(w.t.toDouble())
                        .put(w.r.toDouble())
                        .put(w.b.toDouble())
                        .put(w.line)
                        .put(if (w.hand) 1 else 0)
                )
            }
            atomicWrite(
                File(dir, "$page.json"),
                JSONObject().put("v", data.version).put("w", arr).toString()
            )
        } catch (e: Throwable) {
        }
    }

    /** أرقام الصفحات التي لها قراءة محفوظة. */
    fun ocrPages(id: String): List<Int> =
        File(ocrRoot, id).list()?.mapNotNull { n -> if (n.endsWith(".json")) n.removeSuffix(".json").toIntOrNull() else null } ?: emptyList()

    /** القراءة المحفوظة لصفحة واحدة، أو null إن لم توجد أو كانت تالفة. */
    fun loadOcrPage(id: String, page: Int): OcrPage? = try {
        val o = JSONObject(File(File(ocrRoot, id), "$page.json").readText())
        val arr = o.getJSONArray("w")
        val words = ArrayList<OcrWord>(arr.length())
        for (i in 0 until arr.length()) {
            val a = arr.getJSONArray(i)
            words.add(
                OcrWord(
                    a.getString(0),
                    a.getDouble(1).toFloat(),
                    a.getDouble(2).toFloat(),
                    a.getDouble(3).toFloat(),
                    a.getDouble(4).toFloat(),
                    a.getInt(5),
                    a.optInt(6) == 1
                )
            )
        }
        OcrPage(words, o.getInt("v"))
    } catch (e: Throwable) {
        null
    }

    fun loadOcrAll(id: String): Map<Int, OcrPage> {
        val out = HashMap<Int, OcrPage>()
        for (p in ocrPages(id)) loadOcrPage(id, p)?.let { out[p] = it }
        return out
    }
}
