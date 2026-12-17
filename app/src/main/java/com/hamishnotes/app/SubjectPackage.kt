package com.hamishnotes.app

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * مشاركة مادة كاملة كملف واحد خاص بالتطبيق (CM341.hamish، وهو zip في داخله).
 * كل ملف أصلي يُخزَّن مرة واحدة كما هو، والكتابة بجانبه كبيانات مضغوطة (لا يُعاد رسم الـ PDF)،
 * فيبقى الحجم قريبًا من حجم الملفات نفسها. عند فتحه في التطبيق تُنشأ المادة ومجلداتها وكل ملف في مكانه.
 * لا يدخل فيه وقت القراءة ولا آخر صفحة ولا المفضلة ولا القراءة الضوئية.
 */
object SubjectPackage {
    const val EXT = "hamish"
    private const val FORMAT = "special-notebook-subject"
    private const val MANIFEST = "manifest.json"
    private const val VERSION = 1

    private const val TAG = "HamishPkg"
    private val c get() = AppController

    /** سبب مختصر يظهر في رسالة الخطأ. */
    private fun reason(t: Throwable): String {
        val r = generateSequence(t) { it.cause }.last()
        return when (r) {
            is java.io.EOFException, is java.util.zip.ZipException -> L(" (الملف ناقص أو تالف)", " (the file is incomplete or damaged)")
            is SecurityException -> L(" (لا توجد صلاحية لقراءة الملف)", " (no permission to read the file)")
            is java.io.FileNotFoundException -> L(" (الملف غير موجود)", " (file not found)")
            else -> " (" + r.javaClass.simpleName + (r.message?.let { ": " + it.take(80) } ?: "") + ")"
        }
    }
    private val repo get() = AppController.repo

    private class Cancelled : Exception()

    private class Item(val zipName: String, val file: File)

    /** أعداد وأحجام تقريبية لنافذة المشاركة. */
    class Stats(
        val filesOnly: Int, val filesAll: Int, val folders: Int,
        val bytesFiles: Long, val bytesAll: Long, val locked: Int
    )

    /** ملف مادة فُتح ويوجد في المكتبة مادة بالاسم نفسه: ننتظر اختيار المستخدم. */
    class Pending(val uri: Uri, val manifest: JSONObject) {
        val subject: String = manifest.optString("subject").trim().replace("/", "-").ifEmpty { L("مادة", "Subject") }
        val count: Int = manifest.optJSONArray("docs")?.length() ?: 0
    }

    var pending by mutableStateOf<Pending?>(null)

    // ---------------------------------------------------------------- التصدير

    private fun docsOf(list: List<DocEntry>, subject: String, withWriting: Boolean): List<DocEntry> =
        list.filter { inFolder(it.folder, subject) && (!it.locked || it.id in c.unlocked) && (withWriting || !it.isMap) }

    private fun dirItems(prefix: String, dir: File): List<Item> =
        if (!dir.isDirectory) emptyList()
        else dir.walkTopDown().filter { it.isFile }.map { Item(prefix + it.relativeTo(dir).invariantSeparatorsPath, it) }.toList()

    private fun docItems(i: Int, e: DocEntry, withWriting: Boolean): List<Item> {
        val p = "d/$i/"
        val out = ArrayList<Item>()
        repo.file(e).takeIf { it.isFile }?.let { out.add(Item(p + "main", it)) }
        repo.pagesFile(e.id).takeIf { it.isFile }?.let { out.add(Item(p + "pages.json", it)) }
        out.addAll(dirItems(p + "parts/", repo.partsDir(e.id)))
        repo.thumbFile(e.id).takeIf { it.isFile }?.let { out.add(Item(p + "thumb.jpg", it)) }
        if (withWriting) {
            repo.annFile(e.id).takeIf { it.isFile }?.let { out.add(Item(p + "ann.json", it)) }
            out.addAll(dirItems(p + "images/", repo.imagesDir(e.id)))
            out.addAll(dirItems(p + "extras/", repo.extrasDir(e.id)))
        }
        return out
    }

    /** صور الغلاف والملصق (مع نسخة المصدر إن وُجدت). */
    private fun coverNames(e: DocEntry): List<String> = buildList {
        if (e.coverImage.isNotEmpty()) add(e.coverImage)
        if (e.sticker.startsWith(CoverImages.STICKER_IMG)) add(e.sticker.removePrefix(CoverImages.STICKER_IMG))
    }

    private fun coverItems(name: String): List<Item> = listOfNotNull(
        CoverImages.file(name).takeIf { it.isFile }?.let { Item("c/$name", it) },
        CoverImages.sourceOf(name).takeIf { it.isFile }?.let { Item("c/" + it.name, it) }
    )

    suspend fun stats(subject: String): Stats {
        val list = c.library.toList()
        val unlockedLocked = list.count { inFolder(it.folder, subject) && it.locked && it.id !in c.unlocked }
        val folders = c.sections.count { it.startsWith("$subject/") }
        val files = docsOf(list, subject, false)
        val all = docsOf(list, subject, true)
        return withContext(Dispatchers.IO) {
            val bf = files.withIndex().sumOf { (i, e) -> docItems(i, e, false).sumOf { it.file.length() } }
            val ba = all.withIndex().sumOf { (i, e) ->
                docItems(i, e, true).sumOf { it.file.length() } + coverNames(e).flatMap { coverItems(it) }.sumOf { it.file.length() }
            }
            Stats(files.size, all.size, folders, bf, ba, unlockedLocked)
        }
    }

    private fun safeName(name: String) = name.replace(Regex("[\\\\/:*?\"<>|]"), "-").trim().take(80).ifBlank { "subject" }

    fun fileName(subject: String) = "${safeName(subject)}.$EXT"

    /** saveUri = null للمشاركة (تلغرام، واتساب…)، وإلا يُكتب في الملف الذي اختاره المستخدم. */
    fun export(context: Context, subject: String, withWriting: Boolean, saveUri: Uri?) {
        c.flush()
        val docs = docsOf(c.library.toList(), subject, withWriting)
        if (docs.isEmpty()) {
            c.say(MsgKind.ERROR, L("لا توجد ملفات في هذه المادة", "This subject has no files"))
            return
        }
        val task = c.startBg(
            true,
            if (saveUri == null) L("مشاركة مادة $subject", "Sharing $subject") else L("حفظ مادة $subject", "Saving $subject"),
            docs.map { it.name }
        ) ?: return
        val sections = c.sections.filter { it.startsWith("$subject/") }.map { it.removePrefix("$subject/") }
        val exam = if (withWriting) c.examDates[subject] else null
        val cards = if (withWriting) CardDeck.loose.filter { inFolder(it.folder, subject) }.toList() else emptyList()
        val app = context.applicationContext
        c.scope.launch {
            var tmp: File? = null
            try {
                withContext(Dispatchers.IO) {
                    val items = docs.mapIndexed { i, e -> docItems(i, e, withWriting) }
                    val m = JSONObject()
                        .put("format", FORMAT)
                        .put("version", VERSION)
                        .put("mode", if (withWriting) "full" else "files")
                        .put("subject", subject)
                        .put("sections", JSONArray(sections))
                    if (exam != null) m.put("exam", exam)
                    m.put("cards", JSONArray().apply {
                        cards.forEach { l ->
                            put(JSONObject().put("f", l.card.front).put("b", l.card.back).put("folder", rel(subject, l.folder)))
                        }
                    })
                    m.put("docs", JSONArray().apply {
                        docs.forEachIndexed { i, e ->
                            val o = JSONObject()
                                .put("name", e.name)
                                .put("ext", e.type.ext)
                                .put("folder", rel(subject, e.folder))
                                .put("size", repo.file(e).length())
                                .put("bytes", items[i].sumOf { it.file.length() })
                                .put("pages", e.pageCount)
                                .put("note", e.isNote)
                                .put("map", e.isMap)
                                .put("paper", e.paper)
                            if (withWriting) o.put(
                                "cover", JSONObject()
                                    .put("color", e.coverColor)
                                    .put("sticker", e.sticker)
                                    .put("style", e.coverStyle)
                                    .put("kind", e.coverKind)
                                    .put("image", e.coverImage)
                                    .put("flags", e.coverFlags)
                                    .put("page", e.coverPage)
                            )
                            put(o)
                        }
                    })
                    val out: OutputStream = if (saveUri != null) {
                        app.contentResolver.openOutputStream(saveUri, "wt") ?: throw IllegalStateException("no output")
                    } else {
                        val dir = File(app.cacheDir, "share/subject").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
                        File(dir, fileName(subject)).also { tmp = it }.outputStream()
                    }
                    ZipOutputStream(BufferedOutputStream(out, 256 * 1024)).use { zip ->
                        zip.setLevel(Deflater.BEST_COMPRESSION)
                        zip.putNextEntry(ZipEntry(MANIFEST))
                        zip.write(m.toString().toByteArray(Charsets.UTF_8))
                        zip.closeEntry()
                        val coversDone = HashSet<String>()
                        val buf = ByteArray(256 * 1024)
                        for ((i, list) in items.withIndex()) {
                            if (task.cancelled) throw Cancelled()
                            task.step(i, 0f)
                            val all = list + if (withWriting) coverNames(docs[i]).filter { coversDone.add(it) }.flatMap { coverItems(it) } else emptyList()
                            val total = all.sumOf { it.file.length() }.coerceAtLeast(1L)
                            var done = 0L
                            var lastP = -1
                            for (it in all) {
                                // النصوص (الكتابة والصفحات) تُضغط جيدًا؛ الملفات الأصلية مضغوطة أصلًا فتُخزَّن بسرعة
                                zip.setLevel(if (it.zipName.endsWith(".json")) Deflater.BEST_COMPRESSION else Deflater.BEST_SPEED)
                                zip.putNextEntry(ZipEntry(it.zipName).apply { time = it.file.lastModified() })
                                it.file.inputStream().use { ins ->
                                    while (true) {
                                        if (task.cancelled) throw Cancelled()
                                        val n = ins.read(buf)
                                        if (n < 0) break
                                        zip.write(buf, 0, n)
                                        done += n
                                        val p = (done * 100 / total).toInt()
                                        if (p != lastP) { lastP = p; task.step(i, p / 100f) }
                                    }
                                }
                                zip.closeEntry()
                            }
                        }
                        task.step(items.size, 0f)
                    }
                }
                val f = tmp
                if (f != null) {
                    val uri = androidx.core.content.FileProvider.getUriForFile(app, app.packageName + ".files", f)
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                        .setType("application/octet-stream")
                        .putExtra(android.content.Intent.EXTRA_STREAM, uri)
                        .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    app.startActivity(
                        android.content.Intent.createChooser(send, L("مشاركة عبر", "Share via"))
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                } else {
                    c.say(MsgKind.DONE, L("حُفظت المادة «$subject» في ملف واحد", "Saved “$subject” as one file"))
                }
            } catch (x: Cancelled) {
                tmp?.delete()
                saveUri?.let { u -> withContext(Dispatchers.IO) { try { android.provider.DocumentsContract.deleteDocument(app.contentResolver, u) } catch (t: Throwable) {} } }
                c.say(MsgKind.TIP, L("أُلغيت مشاركة المادة", "Subject sharing was cancelled"))
            } catch (x: kotlinx.coroutines.CancellationException) {
                throw x
            } catch (t: Throwable) {
                android.util.Log.e(TAG, "export failed", t)
                // لا يبقى على الجهاز ملف ناقص
                tmp?.delete()
                saveUri?.let { u -> withContext(Dispatchers.IO) { try { android.provider.DocumentsContract.deleteDocument(app.contentResolver, u) } catch (x: Throwable) {} } }
                c.say(MsgKind.ERROR, L("تعذر تجهيز ملف المادة", "Could not prepare the subject file") + reason(t))
            } finally {
                c.endBg(task)
            }
        }
    }

    /** المسار داخل المادة («» = المادة نفسها). */
    private fun rel(subject: String, folder: String): String =
        if (folder == subject) "" else folder.removePrefix("$subject/")

    // ---------------------------------------------------------------- الاستيراد

    /** يقرأ وصف الحزمة (أول ملف فيها)، أو null إن لم يكن ملف مادة من التطبيق. */
    private fun readManifest(context: Context, uri: Uri): JSONObject? = try {
        context.contentResolver.openInputStream(uri)?.use { raw ->
            ZipInputStream(BufferedInputStream(raw)).use { z ->
                val e = z.nextEntry
                if (e == null || e.name != MANIFEST) null
                else {
                    val text = readLimited(z, 8 * 1024 * 1024).toString(Charsets.UTF_8)
                    JSONObject(text).takeIf { it.optString("format") == FORMAT && it.has("docs") }
                }
            }
        }
    } catch (t: Throwable) {
        null
    }

    private fun readLimited(ins: InputStream, max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = ins.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > max) throw IllegalStateException("too large")
        }
        return out.toByteArray()
    }

    /** هل هذا الملف حزمة مادة؟ (خارج الخيط الرئيسي) */
    fun isPackage(context: Context, uri: Uri): Boolean = readManifest(context, uri) != null

    /** يفتح ملف مادة: من «استيراد مادة» أو من «فتح بـ» في تطبيق آخر. */
    fun open(context: Context, uri: Uri) {
        val app = context.applicationContext
        c.scope.launch {
            while (!c.libraryLoaded) kotlinx.coroutines.delay(50)
            val m = withContext(Dispatchers.IO) { readManifest(app, uri) }
            if (m == null) {
                c.say(MsgKind.ERROR, L("هذا الملف ليس مادة من Special notebook", "This file isn’t a Special notebook subject"))
                return@launch
            }
            val p = Pending(uri, m)
            // مادة بالاسم نفسه: نسأل كل مرة (مادة جديدة أم دمج)
            if (p.subject in c.folders) pending = p
            else runImport(app, p, p.subject, merge = false)
        }
    }

    /** «CM341 (2)» أول اسم غير مستعمل. */
    fun freeName(subject: String): String {
        var n = 2
        while ("$subject ($n)" in c.folders) n++
        return "$subject ($n)"
    }

    fun resolve(context: Context, p: Pending, merge: Boolean) {
        pending = null
        runImport(context.applicationContext, p, if (merge) p.subject else freeName(p.subject), merge)
    }

    private fun safePath(s: String) = s.isNotEmpty() && !s.startsWith("/") && '\\' !in s && s.split('/').none { it == ".." || it.isEmpty() }

    private fun runImport(app: Context, p: Pending, target: String, merge: Boolean) {
        val m = p.manifest
        val arr = m.optJSONArray("docs") ?: JSONArray()
        val metas = (0 until arr.length()).map { arr.getJSONObject(it) }
        fun mapFolder(rel: String): String {
            val r = rel.split('/').map { it.trim().replace("\\", "-") }.filter { it.isNotEmpty() && it != ".." }.joinToString("/")
            return if (r.isEmpty()) target else "$target/$r"
        }
        // الدمج: الملف الموجود في المجلد نفسه بالاسم والحجم نفسيهما لا يُضاف مرتين
        val skip = HashSet<Int>()
        if (merge) metas.forEachIndexed { i, d ->
            val f = mapFolder(d.optString("folder"))
            if (c.library.any { it.name == d.optString("name") && it.folder == f && it.sizeBytes == d.optLong("size", -1) }) skip.add(i)
        }
        val dupes = skip.size
        var wanted = metas.indices.filter { it !in skip }
        val allowed = if (Premium.free || Premium.active) wanted.size else minOf(wanted.size, Premium.freeSlots())
        if (allowed < wanted.size) {
            Premium.limitOpen = true
            wanted.drop(allowed).forEach { skip.add(it) }
            wanted = wanted.take(allowed)
        }
        val sections = m.optJSONArray("sections")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
        if (wanted.isEmpty()) {
            if (dupes > 0) {
                // كل الملفات موجودة: نضيف المجلدات فقط إن نقص شيء
                c.ensurePath(target)
                sections.forEach { c.ensurePath(mapFolder(it)) }
                c.saveFolders()
                c.say(MsgKind.DONE, L("كل ملفات المادة موجودة عندك بالفعل", "All of the subject’s files are already in your library"))
            }
            return
        }
        val pos = HashMap<Int, Int>().apply { wanted.forEachIndexed { k, i -> put(i, k) } }
        val task = c.startBg(false, L("استيراد مادة $target", "Importing $target"), wanted.map { metas[it].optString("name") }) ?: return
        c.scope.launch {
            val newIds = HashMap<Int, String>()
            val coverMap = HashMap<String, String>()
            val coverFiles = ArrayList<File>()
            var committed = false
            val written = LongArray(metas.size)
            var truncated = false
            try {
                withContext(Dispatchers.IO) {
                    val raw = app.contentResolver.openInputStream(p.uri) ?: throw IllegalStateException("no input")
                    ZipInputStream(BufferedInputStream(raw, 256 * 1024)).use { z ->
                        val buf = ByteArray(256 * 1024)
                        // ملف ناقص (انقطع حفظه): نتوقف عند موضع الانقطاع ونأخذ الملفات المكتملة قبله
                        try {
                        while (true) {
                            if (task.cancelled) throw Cancelled()
                            val ze = z.nextEntry ?: break
                            val name = ze.name
                            if (ze.isDirectory || !safePath(name) || name == MANIFEST) continue
                            var idx = -1
                            val dest: File = when {
                                name.startsWith("d/") -> {
                                    val rest = name.removePrefix("d/")
                                    idx = rest.substringBefore('/').toIntOrNull() ?: continue
                                    if (idx !in metas.indices || idx in skip) continue
                                    val sub = rest.substringAfter('/', "")
                                    val id = newIds.getOrPut(idx) { UUID.randomUUID().toString() }
                                    val ext = metas[idx].optString("ext", "pdf").filter { it.isLetterOrDigit() }.ifEmpty { "pdf" }
                                    when {
                                        sub == "main" -> repo.mainFile("$id.$ext")
                                        sub == "pages.json" -> repo.pagesFile(id)
                                        sub == "ann.json" -> repo.annFile(id)
                                        sub == "thumb.jpg" -> repo.thumbFile(id)
                                        sub.startsWith("parts/") -> File(repo.partsDir(id), sub.removePrefix("parts/"))
                                        sub.startsWith("images/") -> File(repo.imagesDir(id), sub.removePrefix("images/"))
                                        sub.startsWith("extras/") -> File(repo.extrasDir(id), sub.removePrefix("extras/"))
                                        else -> continue
                                    }
                                }
                                name.startsWith("c/") -> {
                                    val fn = name.removePrefix("c/")
                                    if ('/' in fn) continue
                                    val isSrc = fn.endsWith("-src.jpg")
                                    val oldBase = if (isSrc) fn.removeSuffix("-src.jpg") else fn.substringBeforeLast('.')
                                    val nb = coverMap.getOrPut(oldBase) { "c-" + UUID.randomUUID().toString().take(12) }
                                    val ext = fn.substringAfterLast('.', "jpg").filter { it.isLetterOrDigit() }.ifEmpty { "jpg" }
                                    (if (isSrc) File(CoverImages.dir(), "$nb-src.jpg") else CoverImages.file("$nb.$ext")).also { coverFiles.add(it) }
                                }
                                else -> continue
                            }
                            dest.parentFile?.mkdirs()
                            val total = if (idx >= 0) metas[idx].optLong("bytes", 1L).coerceAtLeast(1L) else 1L
                            var lastP = -1
                            dest.outputStream().use { out ->
                                while (true) {
                                    if (task.cancelled) throw Cancelled()
                                    val n = z.read(buf)
                                    if (n < 0) break
                                    out.write(buf, 0, n)
                                    if (idx >= 0) {
                                        written[idx] += n
                                        val pc = (written[idx] * 100 / total).toInt().coerceAtMost(100)
                                        if (pc != lastP) { lastP = pc; task.step(pos[idx] ?: 0, pc / 100f) }
                                    }
                                }
                            }
                        }
                        } catch (io: java.io.IOException) {
                            if (task.cancelled) throw Cancelled()
                            android.util.Log.e(TAG, "package cut off", io)
                            truncated = true
                        }
                    }
                    // المستندات التي لم تكتمل ملفاتها تُحذف
                    if (truncated) newIds.entries.toList().forEach { (i, id) ->
                        if (written[i] < metas[i].optLong("bytes", 0L)) {
                            val ext = metas[i].optString("ext", "pdf").filter { it.isLetterOrDigit() }.ifEmpty { "pdf" }
                            try { repo.delete(DocEntry(id, "", DocType.PDF, "$id.$ext", 0L, 0, 0L, 0L, false, 0)) } catch (t: Throwable) {}
                            newIds.remove(i)
                        }
                    }
                }
                // المستندات: بأسماء جديدة، كل ملف في مجلده
                val now = System.currentTimeMillis()
                val added = ArrayList<DocEntry>()
                for ((k, i) in wanted.withIndex()) {
                    val id = newIds[i] ?: continue
                    val d = metas[i]
                    val ext = d.optString("ext", "pdf").filter { it.isLetterOrDigit() }.ifEmpty { "pdf" }
                    val main = repo.mainFile("$id.$ext")
                    if (!main.isFile) continue
                    var e = DocEntry(
                        id = id,
                        name = d.optString("name").ifBlank { L("مستند", "Document") },
                        type = DocType.fromExt(ext) ?: DocType.PDF,
                        fileName = "$id.$ext",
                        sizeBytes = main.length(),
                        pageCount = d.optInt("pages", 1).coerceAtLeast(1),
                        addedAt = now - k,
                        lastOpened = 0L,
                        favorite = false,
                        lastPage = 0,
                        isNote = d.optBoolean("note"),
                        folder = mapFolder(d.optString("folder")),
                        paper = d.optString("paper", ""),
                        isMap = d.optBoolean("map")
                    )
                    d.optJSONObject("cover")?.let { cv ->
                        fun remap(n: String): String {
                            if (n.isEmpty()) return ""
                            val nb = coverMap[n.substringBeforeLast('.')] ?: return ""
                            val f = "$nb." + n.substringAfterLast('.', "jpg").filter { it.isLetterOrDigit() }.ifEmpty { "jpg" }
                            return if (CoverImages.file(f).isFile) f else ""
                        }
                        val sticker = cv.optString("sticker")
                        val newSticker = when {
                            sticker.startsWith(CoverImages.STICKER_IMG) ->
                                remap(sticker.removePrefix(CoverImages.STICKER_IMG)).let { if (it.isEmpty()) "" else CoverImages.STICKER_IMG + it }
                            sticker.startsWith(CoverImages.STICKER_MINE) -> ""
                            else -> sticker
                        }
                        val img = remap(cv.optString("image"))
                        val kind = cv.optInt("kind", 0)
                        e = e.copy(
                            coverColor = cv.optInt("color", 0),
                            sticker = newSticker,
                            coverStyle = cv.optInt("style", -1),
                            coverKind = if (img.isEmpty() && kind != 0) 0 else kind,
                            coverImage = img,
                            coverFlags = cv.optInt("flags", 7),
                            coverPage = cv.optInt("page", 0)
                        )
                    }
                    repo.dropThumb(id)
                    added.add(e)
                }
                if (added.isEmpty()) throw if (truncated) java.io.EOFException("cut off") else IllegalStateException("nothing imported")
                c.ensurePath(target)
                sections.forEach { c.ensurePath(mapFolder(it)) }
                c.saveFolders()
                c.library.addAll(0, added)
                c.saveLibrary()
                committed = true
                // ما بعد إضافة الملفات: خطأ هنا لا يحذف ما أُضيف
                try {
                // موعد الامتحان: لا نغيّر موعدًا حدده المستخدم لمادته
                if (m.has("exam") && (!merge || c.examDates[target] == null)) c.setExamDate(target, m.optLong("exam"))
                m.optJSONArray("cards")?.let { a ->
                    for (j in 0 until a.length()) {
                        val o = a.optJSONObject(j) ?: continue
                        val f = o.optString("f")
                        val b = o.optString("b")
                        val folder = mapFolder(o.optString("folder"))
                        if (CardDeck.loose.none { it.card.front == f && it.card.back == b && it.folder == folder }) CardDeck.addLoose(f, b, folder)
                    }
                }
                added.forEach { c.queueOcr(it) }
                } catch (t: Throwable) {
                    android.util.Log.e(TAG, "import extras failed", t)
                }
                val lost = wanted.size - added.size
                if (truncated && lost > 0) c.say(
                    MsgKind.ERROR,
                    L("ملف المادة ناقص (انقطع حفظه): أُضيفت ${added.size} ملفات إلى «$target»، وتعذر $lost", "The subject file is incomplete: added ${added.size} files to “$target”; $lost couldn’t be recovered")
                ) else c.say(
                    MsgKind.DONE,
                    if (dupes > 0) L("أُضيفت ${added.size} ملفات إلى «$target»، وتُخطي $dupes موجود", "Added ${added.size} files to “$target”; skipped $dupes already there")
                    else L("أُضيفت المادة «$target» (${added.size} ملفات)", "Added the subject “$target” (${added.size} files)")
                )
            } catch (x: Throwable) {
                if (x is kotlinx.coroutines.CancellationException) throw x
                android.util.Log.e(TAG, "import failed", x)
                // تنظيف ما كُتب (إلا إن أُضيفت الملفات إلى المكتبة)
                if (!committed) withContext(Dispatchers.IO) {
                    newIds.forEach { (i, id) ->
                        val ext = metas[i].optString("ext", "pdf").filter { it.isLetterOrDigit() }.ifEmpty { "pdf" }
                        try {
                            repo.delete(DocEntry(id, "", DocType.PDF, "$id.$ext", 0L, 0, 0L, 0L, false, 0))
                        } catch (t: Throwable) {
                        }
                    }
                    coverFiles.forEach { it.delete() }
                }
                if (x is Cancelled) c.say(MsgKind.TIP, L("أُلغي استيراد المادة", "Subject import was cancelled"))
                else c.say(MsgKind.ERROR, L("تعذر استيراد المادة", "Could not import the subject") + reason(x))
            } finally {
                c.endBg(task)
            }
        }
    }
}
