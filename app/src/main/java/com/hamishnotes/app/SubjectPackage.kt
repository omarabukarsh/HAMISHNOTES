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

    /** ملف داخل الحزمة: من القرص، أو من الذاكرة (كتابة بعد حذف أجزاء لم تُختر). */
    private class Item(val zipName: String, val file: File, val bytes: ByteArray? = null) {
        val length: Long get() = bytes?.size?.toLong() ?: file.length()
        fun open(): InputStream = bytes?.inputStream() ?: file.inputStream()
    }

    /** ما يُشارك مع الملفات من عمل المستخدم. */
    data class Parts(
        val writing: Boolean = true,
        val highlights: Boolean = true,
        val summaries: Boolean = true,
        val maps: Boolean = true,
        val cards: Boolean = true,
        val exam: Boolean = true,
        val covers: Boolean = true
    ) {
        val list: List<Boolean> get() = listOf(writing, highlights, summaries, maps, cards, exam, covers)
        val count: Int get() = list.count { it }
        val any: Boolean get() = count > 0
        /** هل يُكتب ملف بيانات المستند (ann.json)؟ */
        val ann: Boolean get() = writing || highlights || summaries || cards
        val fullAnn: Boolean get() = writing && highlights && summaries && cards

        companion object {
            val NONE = Parts(false, false, false, false, false, false, false)
            const val TOTAL = 7
        }
    }

    /** أعداد وأحجام تقريبية لنافذة المشاركة. */
    class Stats(
        val filesOnly: Int, val filesAll: Int, val folders: Int,
        val bytesFiles: Long, val bytesAll: Long, val locked: Int,
        val cards: Int, val hasExam: Boolean
    )

    /** ملف مادة فُتح: ننتظر تأكيد المستخدم (وإن وُجدت مادة بالاسم نفسه: مادة جديدة أم دمج). */
    class Pending(val uri: Uri, val manifest: JSONObject) {
        val subject: String = manifest.optString("subject").trim().replace("/", "-").ifEmpty { L("موضوع", "Topic") }
        val count: Int = manifest.optJSONArray("docs")?.length() ?: 0
        /** بطاقات بلا ملف في الحزمة، وبطاقات داخل المستندات (لا يُعرف عددها قبل القراءة). */
        val cards: Int = manifest.optJSONArray("cards")?.length() ?: 0
        val docCards: Boolean = manifest.optBoolean("docCards", manifest.optString("mode") == "full")
        val conflict: Boolean get() = subject in c.folders
    }

    var pending by mutableStateOf<Pending?>(null)

    // ---------------------------------------------------------------- التصدير

    private fun docsOf(list: List<DocEntry>, scope: String, parts: Parts): List<DocEntry> =
        list.filter { inFolder(it.folder, scope) && (!it.locked || it.id in c.unlocked) && (parts.maps || !it.isMap) }

    private fun dirItems(prefix: String, dir: File): List<Item> =
        if (!dir.isDirectory) emptyList()
        else dir.walkTopDown().filter { it.isFile }.map { Item(prefix + it.relativeTo(dir).invariantSeparatorsPath, it) }.toList()

    /** بيانات المستند بعد حذف ما لم يُختر. */
    private fun filteredAnn(file: File, parts: Parts): ByteArray? = try {
        val o = JSONObject(file.readText())
        if (!parts.writing) listOf("pages", "images", "texts", "notes", "tapes", "bookmarks").forEach { o.remove(it) }
        if (!parts.highlights) { o.remove("marks"); o.remove("summary") }
        if (!parts.summaries) {
            o.remove("summary")
            o.optJSONArray("marks")?.let { a ->
                // صور الملخص لا معنى لها دونه
                val kept = org.json.JSONArray()
                for (i in 0 until a.length()) a.optJSONObject(i)?.takeIf { !it.has("img") }?.let { kept.put(it.put("sum", false)) }
                o.put("marks", kept)
            }
        }
        if (!parts.cards) { o.remove("cards"); o.remove("starred") }
        o.toString().toByteArray(Charsets.UTF_8)
    } catch (t: Throwable) {
        null
    }

    private fun docItems(i: Int, e: DocEntry, parts: Parts, forSize: Boolean = false): List<Item> {
        val p = "d/$i/"
        val out = ArrayList<Item>()
        repo.file(e).takeIf { it.isFile }?.let { out.add(Item(p + "main", it)) }
        repo.pagesFile(e.id).takeIf { it.isFile }?.let { out.add(Item(p + "pages.json", it)) }
        out.addAll(dirItems(p + "parts/", repo.partsDir(e.id)))
        repo.thumbFile(e.id).takeIf { it.isFile }?.let { out.add(Item(p + "thumb.jpg", it)) }
        if (parts.ann) repo.annFile(e.id).takeIf { it.isFile }?.let { f ->
            if (parts.fullAnn || forSize) out.add(Item(p + "ann.json", f))
            else filteredAnn(f, parts)?.let { out.add(Item(p + "ann.json", f, it)) }
        }
        if (parts.writing) {
            out.addAll(dirItems(p + "images/", repo.imagesDir(e.id)))
            out.addAll(dirItems(p + "extras/", repo.extrasDir(e.id)))
        } else if (parts.ann && parts.highlights && parts.summaries) {
            // الملخص دون الكتابة: صوره فقط
            out.addAll(dirItems(p + "images/", repo.imagesDir(e.id)).filter { it.zipName.substringAfterLast('/').startsWith(AreaImage.SUMMARY) })
        }
        return out
    }

    /** صور الغلاف والملصق (مع نسخة المصدر إن وُجدت). */
    private fun coverNames(e: DocEntry): List<String> = buildList {
        if (e.coverImage.isNotEmpty()) add(e.coverImage)
        e.stickers.map { it.key }.distinct().filter { it.startsWith(CoverImages.STICKER_IMG) }.forEach { add(it.removePrefix(CoverImages.STICKER_IMG)) }
    }

    private fun coverItems(name: String): List<Item> = listOfNotNull(
        CoverImages.file(name).takeIf { it.isFile }?.let { Item("c/$name", it) },
        CoverImages.sourceOf(name).takeIf { it.isFile }?.let { Item("c/" + it.name, it) }
    )

    /** المجلدات الفرعية داخل النطاق (مادة كاملة أو مجلد فيها). */
    private fun sectionsIn(scope: String): List<String> =
        c.sections.filter { it.startsWith("$scope/") || (it == scope && scope.contains('/')) }

    suspend fun stats(scope: String): Stats {
        val list = c.library.toList()
        val lockedHidden = list.count { inFolder(it.folder, scope) && it.locked && it.id !in c.unlocked }
        val folders = sectionsIn(scope).count { it != scope }
        val files = docsOf(list, scope, Parts.NONE)
        val all = docsOf(list, scope, Parts())
        val cards = CardDeck.loose.count { inFolder(it.folder, scope) }
        val exam = c.examDates[subjectOf(scope)] != null
        return withContext(Dispatchers.IO) {
            val bf = files.withIndex().sumOf { (i, e) -> docItems(i, e, Parts.NONE).sumOf { it.length } }
            val ba = all.withIndex().sumOf { (i, e) ->
                docItems(i, e, Parts(), forSize = true).sumOf { it.length } + coverNames(e).flatMap { coverItems(it) }.sumOf { it.length }
            }
            Stats(files.size, all.size, folders, bf, ba, lockedHidden, cards, exam)
        }
    }

    private fun safeName(name: String) = name.replace(Regex("[\\\\/:*?\"<>|]"), "-").trim().take(80).ifBlank { "subject" }

    /** اسم الملف: «المادة» أو «المادة - المجلد». */
    fun fileName(scope: String) = "${safeName(scope.replace("/", " - "))}.$EXT"

    /** الملفات النصية تُضغط؛ الملفات الأصلية والصور مضغوطة أصلًا فتُخزَّن كما هي. */
    private fun storedOk(name: String) = !name.endsWith(".json")

    /**
     * يكتب الحزمة. لا يُغيَّر مستوى الضغط بين الملفات أبدًا: تغييره على أندرويد أفسد أول ملف بعده
     * في نسخ سابقة (حُفظ ملف «تالف» لا يُستورد). الملفات المضغوطة أصلًا تُخزَّن بلا ضغط.
     */
    private fun writeZip(out: OutputStream, manifest: JSONObject, items: List<List<Item>>, covers: List<List<Item>>, task: AppController.BgTask, step: (Int, Float) -> Unit): Int {
        var entries = 0
        ZipOutputStream(BufferedOutputStream(out, 256 * 1024)).use { zip ->
            zip.putNextEntry(ZipEntry(MANIFEST))
            zip.write(manifest.toString().toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            entries++
            val buf = ByteArray(256 * 1024)
            for ((i, list) in items.withIndex()) {
                if (task.cancelled) throw Cancelled()
                step(i, 0f)
                val all = list + covers[i]
                val total = all.sumOf { it.length }.coerceAtLeast(1L)
                var done = 0L
                var lastP = -1
                for (it in all) {
                    val ze = ZipEntry(it.zipName).apply { time = it.file.lastModified() }
                    if (storedOk(it.zipName)) {
                        // التخزين بلا ضغط يحتاج الحجم والـ CRC قبل الكتابة
                        val crc = java.util.zip.CRC32()
                        var size = 0L
                        it.open().use { ins ->
                            while (true) {
                                if (task.cancelled) throw Cancelled()
                                val n = ins.read(buf)
                                if (n < 0) break
                                crc.update(buf, 0, n)
                                size += n
                            }
                        }
                        ze.method = ZipEntry.STORED
                        ze.size = size
                        ze.compressedSize = size
                        ze.crc = crc.value
                    }
                    zip.putNextEntry(ze)
                    it.open().use { ins ->
                        while (true) {
                            if (task.cancelled) throw Cancelled()
                            val n = ins.read(buf)
                            if (n < 0) break
                            zip.write(buf, 0, n)
                            done += n
                            val p = (done * 100 / total).toInt()
                            if (p != lastP) { lastP = p; step(i, p / 100f * 0.95f) }
                        }
                    }
                    zip.closeEntry()
                    entries++
                }
            }
        }
        return entries
    }

    /** يعيد قراءة الحزمة كاملة بعد كتابتها (كل ملف بالـ CRC). يعيد عدد الملفات السليمة، أو يرمي إن وُجد تلف. */
    private fun verify(open: () -> InputStream?, expected: Int, task: AppController.BgTask, step: (Float) -> Unit): Boolean {
        val ins = try { open() } catch (t: Throwable) { null } ?: return true // لا يسمح المكان بالقراءة: لا نفحص
        var n = 0
        ZipInputStream(BufferedInputStream(ins, 256 * 1024)).use { z ->
            val buf = ByteArray(256 * 1024)
            while (true) {
                if (task.cancelled) throw Cancelled()
                z.nextEntry ?: break
                while (z.read(buf) >= 0) { }
                n++
                step((n.toFloat() / expected).coerceAtMost(1f))
            }
        }
        if (n != expected) throw java.util.zip.ZipException("verify: $n of $expected entries")
        return true
    }

    /** ما يُكتب في ملف مادة واحدة: يُجمع على الخيط الرئيسي، ثم يُكتب ويُفحص في الخلفية. */
    private class Pack(val scope: String, val parts: Parts, val docs: List<DocEntry>) {
        private val subject = subjectOf(scope)
        private val sections = sectionsIn(scope).map { rel(subject, it) }.filter { it.isNotEmpty() }
        private val exam = if (parts.exam) c.examDates[subject] else null
        private val examTime = if (exam != null) c.examTimes[subject] else null
        private val cards = if (parts.cards) CardDeck.loose.filter { inFolder(it.folder, scope) }.toList() else emptyList()

        /** step: رقم المستند (وبعدها الفحص) ونسبته. */
        fun write(out: OutputStream, reopen: () -> InputStream?, task: AppController.BgTask, step: (Int, Float) -> Unit) {
            val items = docs.mapIndexed { i, e -> docItems(i, e, parts) }
            val coversDone = HashSet<String>()
            val covers = docs.map { e ->
                if (parts.covers) coverNames(e).filter { coversDone.add(it) }.flatMap { coverItems(it) } else emptyList()
            }
            val m = JSONObject()
                .put("format", FORMAT)
                .put("version", VERSION)
                .put("mode", if (parts.any) "full" else "files")
                .put("subject", subject)
                .put("sections", JSONArray(sections))
                .put("docCards", parts.cards)
            if (scope != subject) m.put("folder", rel(subject, scope))
            if (exam != null) m.put("exam", exam)
            if (examTime != null) m.put("examTime", examTime)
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
                        .put("bytes", items[i].sumOf { it.length })
                        .put("pages", e.pageCount)
                        .put("note", e.isNote)
                        .put("map", e.isMap)
                        .put("paper", e.paper)
                    if (parts.covers) o.put(
                        "cover", JSONObject()
                            .put("color", e.coverColor)
                            .put("style", e.coverStyle)
                            .put("kind", e.coverKind)
                            .put("image", e.coverImage)
                            .put("flags", e.coverFlags)
                            .put("page", e.coverPage)
                            .let { StickerSet.write(it, e.stickers) }
                    )
                    put(o)
                }
            })
            val entries = writeZip(out, m, items, covers, task, step)
            step(docs.size, 0f)
            verify(reopen, entries, task) { step(docs.size, it) }
        }
    }

    /** المستندات التي تُشارك من [scope] مع كل ما كُتب فيها (بلا المقفلة). */
    fun docsIn(scope: String): List<DocEntry> = docsOf(c.library.toList(), scope, Parts())

    /**
     * مشاركة عدة مواد أو مجلدات دفعة واحدة: ملف مستقل لكل واحدة بكل ما فيها، ومعها [docIds] بصيغة PDF.
     */
    fun exportMany(context: Context, scopes: List<String>, docIds: List<String>) {
        c.flush()
        val packs = scopes.map { Pack(it, Parts(), docsIn(it)) }.filter { it.docs.isNotEmpty() }
        val pdfs = c.library.filter { it.id in docIds && (!it.locked || it.id in c.unlocked) }
        val total = packs.size + pdfs.size
        if (total == 0) {
            c.say(MsgKind.ERROR, L("لا توجد ملفات هنا", "There are no files here"))
            return
        }
        // أسماء غير مكررة داخل المجموعة
        val used = HashSet<String>()
        fun unique(base: String, ext: String): String {
            var name = "$base.$ext"
            var n = 2
            while (!used.add(name.lowercase())) name = "$base (${n++}).$ext"
            return name
        }
        val names = packs.map { unique(fileName(it.scope).removeSuffix(".$EXT"), EXT) } + pdfs.map { unique(safeName(it.name), "pdf") }
        val task = c.startBg(true, L("مشاركة $total ملفات", "Sharing {1} files", total), names) ?: return
        val app = context.applicationContext
        c.scope.launch {
            val done = ArrayList<File>()
            var failed = 0
            try {
                val dir = withContext(Dispatchers.IO) { File(app.cacheDir, "share/subject").apply { mkdirs(); listFiles()?.forEach { it.delete() } } }
                for (i in names.indices) {
                    if (task.cancelled) throw Cancelled()
                    task.step(i, 0f)
                    val f = File(dir, names[i])
                    try {
                        if (i < packs.size) withContext(Dispatchers.IO) {
                            val p = packs[i]
                            p.write(f.outputStream(), { f.inputStream() }, task) { k, part -> task.step(i, (k + part) / (p.docs.size + 1)) }
                        } else c.docPdf(context, pdfs[i - packs.size].id, f) { task.step(i, it) }
                        done.add(f)
                    } catch (x: Cancelled) {
                        throw x
                    } catch (x: kotlinx.coroutines.CancellationException) {
                        throw x
                    } catch (t: Throwable) {
                        android.util.Log.e(TAG, "export failed", t)
                        f.delete()
                        failed++
                    }
                }
                if (task.cancelled) throw Cancelled()
                if (done.isNotEmpty()) {
                    val uris = ArrayList(done.map { androidx.core.content.FileProvider.getUriForFile(app, app.packageName + ".files", it) })
                    val send = (if (uris.size == 1) android.content.Intent(android.content.Intent.ACTION_SEND).putExtra(android.content.Intent.EXTRA_STREAM, uris[0])
                    else android.content.Intent(android.content.Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(android.content.Intent.EXTRA_STREAM, uris))
                        .setType(if (pdfs.isEmpty()) "application/octet-stream" else "*/*")
                        .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    // إذن القراءة لكل الملفات، لا لأولها فقط
                    send.clipData = android.content.ClipData.newRawUri("", uris[0]).apply { uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) } }
                    app.startActivity(
                        android.content.Intent.createChooser(send, L("مشاركة عبر", "Share via")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
                if (failed > 0) c.say(MsgKind.ERROR, L("تعذر تجهيز $failed من الملفات", "Could not prepare {1} of the files", failed))
            } catch (x: Cancelled) {
                done.forEach { it.delete() }
                c.say(MsgKind.TIP, L("أُلغيت المشاركة", "Sharing was cancelled"))
            } catch (x: kotlinx.coroutines.CancellationException) {
                throw x
            } catch (t: Throwable) {
                android.util.Log.e(TAG, "export failed", t)
                c.say(MsgKind.ERROR, L("تعذر تجهيز الملفات", "Could not prepare the files"))
            } finally {
                c.endBg(task)
            }
        }
    }

    /**
     * scope: المادة أو مجلد داخلها. parts = NONE للملفات فقط.
     * saveUri = null للمشاركة (تلغرام، واتساب…)، وإلا يُكتب في الملف الذي اختاره المستخدم.
     */
    fun export(context: Context, scope: String, parts: Parts, saveUri: Uri?) {
        c.flush()
        val docs = docsOf(c.library.toList(), scope, parts)
        val label = leafOf(scope)
        if (docs.isEmpty()) {
            c.say(MsgKind.ERROR, L("لا توجد ملفات هنا", "There are no files here"))
            return
        }
        val checking = L("فحص الملف", "Checking the file")
        val task = c.startBg(
            true,
            if (saveUri == null) L("مشاركة $label", "Sharing {1}", label) else L("حفظ $label", "Saving {1}", label),
            docs.map { it.name } + checking
        ) ?: return
        val pack = Pack(scope, parts, docs)
        val app = context.applicationContext
        c.scope.launch {
            var tmp: File? = null
            try {
                withContext(Dispatchers.IO) {
                    val out: OutputStream = if (saveUri != null) {
                        app.contentResolver.openOutputStream(saveUri, "wt") ?: throw IllegalStateException("no output")
                    } else {
                        val dir = File(app.cacheDir, "share/subject").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
                        File(dir, fileName(scope)).also { tmp = it }.outputStream()
                    }
                    val t = tmp
                    pack.write(out, { if (t != null) t.inputStream() else app.contentResolver.openInputStream(saveUri!!) }, task, task::step)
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
                    c.say(MsgKind.DONE, L("حُفظت «$label» في ملف واحد وفُحص وهو سليم", "Saved “{1}” as one file, checked and intact", label))
                }
            } catch (x: Cancelled) {
                tmp?.delete()
                saveUri?.let { u -> withContext(Dispatchers.IO) { try { android.provider.DocumentsContract.deleteDocument(app.contentResolver, u) } catch (t: Throwable) {} } }
                c.say(MsgKind.TIP, L("أُلغيت المشاركة", "Sharing was cancelled"))
            } catch (x: kotlinx.coroutines.CancellationException) {
                throw x
            } catch (t: Throwable) {
                android.util.Log.e(TAG, "export failed", t)
                // لا يبقى على الجهاز ملف ناقص أو تالف
                tmp?.delete()
                saveUri?.let { u -> withContext(Dispatchers.IO) { try { android.provider.DocumentsContract.deleteDocument(app.contentResolver, u) } catch (x: Throwable) {} } }
                c.say(MsgKind.ERROR, L("تعذر تجهيز الملف، أو خرج تالفًا. جرّب مرة أخرى", "Could not prepare the file, or it came out damaged. Try again") + reason(t))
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
                c.say(MsgKind.ERROR, L("هذا الملف ليس موضوعًا من Special notebook", "This file isn’t a Special notebook topic"))
                return@launch
            }
            val p = Pending(uri, m)
            // نسأل إن وُجدت مادة بالاسم نفسه (مادة جديدة أم دمج) أو كان فيه بطاقات (تُضاف أم لا)
            if (p.conflict || p.cards > 0 || p.docCards) pending = p
            else runImport(app, p, p.subject, merge = false, addCards = true)
        }
    }

    /** «CM341 (2)» أول اسم غير مستعمل. */
    fun freeName(subject: String): String {
        var n = 2
        while ("$subject ($n)" in c.folders) n++
        return "$subject ($n)"
    }

    fun resolve(context: Context, p: Pending, merge: Boolean, addCards: Boolean) {
        pending = null
        val target = if (!p.conflict) p.subject else if (merge) p.subject else freeName(p.subject)
        runImport(context.applicationContext, p, target, merge && p.conflict, addCards)
    }

    private fun safePath(s: String) = s.isNotEmpty() && !s.startsWith("/") && '\\' !in s && s.split('/').none { it == ".." || it.isEmpty() }

    /** نسخة من الملف المستلَم في الذاكرة المؤقتة: تسمح بقراءة كل ملف فيه وحده (ملف تالف لا يوقف الباقي). */
    private fun copyToCache(app: Context, uri: Uri, task: AppController.BgTask): File {
        val dir = File(app.cacheDir, "import").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val f = File(dir, "pkg.zip")
        val total = try {
            app.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }?.takeIf { it > 0 } ?: -1L
        } catch (t: Throwable) { -1L }
        val raw = app.contentResolver.openInputStream(uri) ?: throw IllegalStateException("no input")
        raw.use { ins ->
            f.outputStream().use { out ->
                val buf = ByteArray(256 * 1024)
                var done = 0L
                var lastP = -1
                while (true) {
                    if (task.cancelled) throw Cancelled()
                    val n = ins.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    if (total > 0) {
                        val pc = (done * 100 / total).toInt()
                        if (pc != lastP) { lastP = pc; task.step(0, pc / 100f * 0.3f) }
                    }
                }
            }
        }
        return f
    }

    /** يقرأ ملفات الحزمة واحدًا واحدًا: من الفهرس في آخرها إن وُجد، وإلا بالتتابع (ملف انقطع حفظه). */
    private fun forEachEntry(f: File, onEntry: (String, InputStream) -> Unit, onDamaged: (String, Throwable) -> Unit): Boolean {
        val zf = try { java.util.zip.ZipFile(f) } catch (t: Throwable) { null }
        if (zf != null) {
            zf.use { z ->
                for (ze in z.entries()) {
                    if (ze.isDirectory) continue
                    try {
                        z.getInputStream(ze).use { onEntry(ze.name, it) }
                    } catch (x: Cancelled) {
                        throw x
                    } catch (io: java.io.IOException) {
                        android.util.Log.e(TAG, "damaged entry ${ze.name}", io)
                        onDamaged(ze.name, io)
                    }
                }
            }
            return false
        }
        // بلا فهرس: الملف انقطع حفظه. نأخذ ما قبل موضع الانقطاع
        var truncated = false
        ZipInputStream(BufferedInputStream(f.inputStream(), 256 * 1024)).use { z ->
            try {
                while (true) {
                    val ze = z.nextEntry ?: break
                    if (ze.isDirectory) continue
                    onEntry(ze.name, z)
                }
            } catch (x: Cancelled) {
                throw x
            } catch (io: java.io.IOException) {
                android.util.Log.e(TAG, "package cut off", io)
                truncated = true
            }
        }
        return truncated
    }

    private fun runImport(app: Context, p: Pending, target: String, merge: Boolean, addCards: Boolean) {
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
        val sections = (m.optJSONArray("sections")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()) +
            listOfNotNull(m.optString("folder").takeIf { it.isNotBlank() })
        if (wanted.isEmpty()) {
            if (dupes > 0) {
                // كل الملفات موجودة: نضيف المجلدات فقط إن نقص شيء
                c.ensurePath(target)
                sections.forEach { c.ensurePath(mapFolder(it)) }
                c.saveFolders()
                c.say(MsgKind.DONE, L("كل الملفات موجودة عندك بالفعل", "All of these files are already in your library"))
            }
            return
        }
        val pos = HashMap<Int, Int>().apply { wanted.forEachIndexed { k, i -> put(i, k) } }
        val task = c.startBg(false, L("استيراد $target", "Importing {1}", target), wanted.map { metas[it].optString("name") }) ?: return
        c.scope.launch {
            val newIds = HashMap<Int, String>()
            val coverMap = HashMap<String, String>()
            val coverFiles = ArrayList<File>()
            var committed = false
            val written = LongArray(metas.size)
            var truncated = false
            // ملفات تالفة داخل الحزمة: الأساسية تُسقط المستند، والصور والمصغّرات لا
            val damagedDocs = HashSet<Int>()
            val partlyDocs = HashSet<Int>()
            var tmp: File? = null
            try {
                withContext(Dispatchers.IO) {
                    val f = copyToCache(app, p.uri, task).also { tmp = it }
                    val buf = ByteArray(256 * 1024)
                    fun destOf(name: String): Pair<File, Int>? {
                        if (!safePath(name) || name == MANIFEST) return null
                        return when {
                            name.startsWith("d/") -> {
                                val rest = name.removePrefix("d/")
                                val idx = rest.substringBefore('/').toIntOrNull() ?: return null
                                if (idx !in metas.indices || idx in skip) return null
                                val sub = rest.substringAfter('/', "")
                                val id = newIds.getOrPut(idx) { UUID.randomUUID().toString() }
                                val ext = metas[idx].optString("ext", "pdf").filter { it.isLetterOrDigit() }.ifEmpty { "pdf" }
                                val dest = when {
                                    sub == "main" -> repo.mainFile("$id.$ext")
                                    sub == "pages.json" -> repo.pagesFile(id)
                                    sub == "ann.json" -> repo.annFile(id)
                                    sub == "thumb.jpg" -> repo.thumbFile(id)
                                    sub.startsWith("parts/") -> File(repo.partsDir(id), sub.removePrefix("parts/"))
                                    sub.startsWith("images/") -> File(repo.imagesDir(id), sub.removePrefix("images/"))
                                    sub.startsWith("extras/") -> File(repo.extrasDir(id), sub.removePrefix("extras/"))
                                    else -> return null
                                }
                                dest to idx
                            }
                            name.startsWith("c/") -> {
                                val fn = name.removePrefix("c/")
                                if ('/' in fn) return null
                                val isSrc = fn.endsWith("-src.jpg")
                                val oldBase = if (isSrc) fn.removeSuffix("-src.jpg") else fn.substringBeforeLast('.')
                                val nb = coverMap.getOrPut(oldBase) { "c-" + UUID.randomUUID().toString().take(12) }
                                val ext = fn.substringAfterLast('.', "jpg").filter { it.isLetterOrDigit() }.ifEmpty { "jpg" }
                                (if (isSrc) File(CoverImages.dir(), "$nb-src.jpg") else CoverImages.file("$nb.$ext")).also { coverFiles.add(it) } to -1
                            }
                            else -> null
                        }
                    }
                    fun essential(name: String): Boolean {
                        val sub = name.removePrefix("d/").substringAfter('/', "")
                        return !(sub == "thumb.jpg" || sub.startsWith("images/") || sub.startsWith("extras/"))
                    }
                    truncated = forEachEntry(f, { name, ins ->
                        if (task.cancelled) throw Cancelled()
                        val (dest, idx) = destOf(name) ?: return@forEachEntry
                        dest.parentFile?.mkdirs()
                        val total = if (idx >= 0) metas[idx].optLong("bytes", 1L).coerceAtLeast(1L) else 1L
                        try {
                            if (!addCards && name.endsWith("/ann.json")) {
                                // البطاقات لم تُختر: تُحذف من بيانات المستند
                                val o = JSONObject(readLimited(ins, 64 * 1024 * 1024).toString(Charsets.UTF_8))
                                o.remove("cards"); o.remove("starred")
                                val bytes = o.toString().toByteArray(Charsets.UTF_8)
                                dest.writeBytes(bytes)
                                if (idx >= 0) written[idx] += bytes.size
                            } else dest.outputStream().use { out ->
                                var lastP = -1
                                while (true) {
                                    if (task.cancelled) throw Cancelled()
                                    val n = ins.read(buf)
                                    if (n < 0) break
                                    out.write(buf, 0, n)
                                    if (idx >= 0) {
                                        written[idx] += n
                                        val pc = (written[idx] * 100 / total).toInt().coerceAtMost(100)
                                        if (pc != lastP) { lastP = pc; task.step(pos[idx] ?: 0, pc / 100f) }
                                    }
                                }
                            }
                        } catch (t: Throwable) {
                            dest.delete()
                            throw t
                        }
                    }, { name, _ ->
                        destOf(name)?.let { (dest, idx) ->
                            dest.delete()
                            if (idx >= 0) { if (essential(name)) damagedDocs.add(idx) else partlyDocs.add(idx) }
                        }
                    })
                    // المستندات التي لم تكتمل ملفاتها (انقطاع) أو تلف ملف أساسي فيها تُحذف
                    newIds.entries.toList().forEach { (i, id) ->
                        val cut = truncated && written[i] < metas[i].optLong("bytes", 0L)
                        if (cut || i in damagedDocs) {
                            val ext = metas[i].optString("ext", "pdf").filter { it.isLetterOrDigit() }.ifEmpty { "pdf" }
                            try { repo.delete(DocEntry(id, "", DocType.PDF, "$id.$ext", 0L, 0, 0L, 0L, false, 0)) } catch (t: Throwable) {}
                            newIds.remove(i)
                            if (!cut) damagedDocs.add(i)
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
                        val newStickers = StickerSet.read(cv).mapNotNull { s ->
                            when {
                                s.key.startsWith(CoverImages.STICKER_IMG) ->
                                    remap(s.key.removePrefix(CoverImages.STICKER_IMG)).let { if (it.isEmpty()) null else s.copy(key = CoverImages.STICKER_IMG + it) }
                                s.key.startsWith(CoverImages.STICKER_MINE) -> null
                                else -> s
                            }
                        }
                        val img = remap(cv.optString("image"))
                        val kind = cv.optInt("kind", 0)
                        e = e.copy(
                            coverColor = cv.optInt("color", 0),
                            stickers = newStickers,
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
                if (added.isEmpty()) throw if (truncated || damagedDocs.isNotEmpty()) java.io.EOFException("cut off") else IllegalStateException("nothing imported")
                c.ensurePath(target)
                sections.forEach { c.ensurePath(mapFolder(it)) }
                c.saveFolders()
                c.library.addAll(0, added)
                c.saveLibrary()
                committed = true
                // ما بعد إضافة الملفات: خطأ هنا لا يحذف ما أُضيف
                try {
                    // موعد الامتحان: لا نغيّر موعدًا حدده المستخدم لمادته
                    if (m.has("exam") && (!merge || c.examDates[target] == null)) c.setExamDate(target, m.optLong("exam"), m.optInt("examTime", -1).takeIf { it in 0..1439 })
                    if (addCards) m.optJSONArray("cards")?.let { a ->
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
                val names = { s: Set<Int> -> s.sorted().take(4).joinToString("، ") { "«" + metas[it].optString("name").take(40) + "»" } + if (s.size > 4) "…" else "" }
                val lost = wanted.size - added.size
                when {
                    damagedDocs.isNotEmpty() -> c.say(
                        MsgKind.ERROR,
                        L("أُضيفت ${added.size} ملفات إلى «$target». ${damagedDocs.size} تالفة في الملف ولم تُضف: ", "Added {1} files to “{2}”. {3} are damaged in the file and weren’t added: ", added.size, target, damagedDocs.size) +
                            names(damagedDocs) +
                            if (partlyDocs.isNotEmpty()) L(". وبعض الصور مفقودة في ", ". Some pictures are missing in ") + names(partlyDocs) else ""
                    )
                    truncated && lost > 0 -> c.say(
                        MsgKind.ERROR,
                        L("ملف الموضوع ناقص (انقطع حفظه): أُضيفت ${added.size} ملفات إلى «$target»، وتعذر $lost", "The topic file is incomplete: added {1} files to “{2}”; {3} couldn’t be recovered", added.size, target, lost)
                    )
                    partlyDocs.isNotEmpty() -> c.say(
                        MsgKind.DONE,
                        L("أُضيفت «$target» (${added.size} ملفات)، وبعض الصور مفقودة في ", "Added “{1}” ({2} files); some pictures are missing in ", target, added.size) + names(partlyDocs)
                    )
                    else -> c.say(
                        MsgKind.DONE,
                        if (dupes > 0) L("أُضيفت ${added.size} ملفات إلى «$target»، وتُخطي $dupes موجود", "Added {1} files to “{2}”; skipped {3} already there", added.size, target, dupes)
                        else L("أُضيفت «$target» (${added.size} ملفات)", "Added “{1}” ({2} files)", target, added.size)
                    )
                }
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
                if (x is Cancelled) c.say(MsgKind.TIP, L("أُلغي الاستيراد", "Import was cancelled"))
                else c.say(MsgKind.ERROR, L("تعذر استيراد الموضوع", "Could not import the topic") + reason(x))
            } finally {
                tmp?.let { t -> withContext(Dispatchers.IO) { t.delete() } }
                c.endBg(task)
            }
        }
    }

    // ---------------------------------------------------------------- فحص ملف مادة

    private fun sizeText(b: Long): String = when {
        b < 1024 * 1024 -> "${(b / 1024).coerceAtLeast(1)} KB"
        else -> String.format(java.util.Locale.US, "%.1f MB", b / (1024.0 * 1024.0))
    }

    /** تقرير فحص ملف مادة (لا يُستورد شيء). null = لا يوجد. */
    var checkReport by mutableStateOf<String?>(null)

    /** يقرأ ملف المادة كاملًا ويكتب تقريرًا: عدد الملفات، وأين يتوقف وسبب التوقف. */
    fun check(context: Context, uri: Uri) {
        val app = context.applicationContext
        val name = CardImport.nameOf(app, uri, uri.lastPathSegment ?: "subject.$EXT")
        val task = c.startBg(false, L("فحص $name", "Checking {1}", name), listOf(name)) ?: return
        c.scope.launch {
            var tmp: File? = null
            val sb = StringBuilder()
            try {
                withContext(Dispatchers.IO) {
                    val f = copyToCache(app, uri, task).also { tmp = it }
                    sb.append("File          ").append(name).append('\n')
                    sb.append("Size          ").append(sizeText(f.length())).append(" (").append(f.length()).append(" bytes)\n")
                    val m = readManifest(app, Uri.fromFile(f))
                    if (m == null) {
                        sb.append("Manifest      MISSING (not a subject file, or damaged at the start)\n")
                    } else {
                        sb.append("Subject       ").append(m.optString("subject")).append('\n')
                        m.optString("folder").takeIf { it.isNotBlank() }?.let { sb.append("Folder        ").append(it).append('\n') }
                        sb.append("Documents     ").append(m.optJSONArray("docs")?.length() ?: 0).append('\n')
                        sb.append("Flashcards    ").append(m.optJSONArray("cards")?.length() ?: 0).append('\n')
                        sb.append("Mode          ").append(m.optString("mode")).append(" v").append(m.optInt("version")).append('\n')
                    }
                    val docs = m?.optJSONArray("docs")
                    var entries = 0
                    var bytes = 0L
                    val bad = ArrayList<String>()
                    val buf = ByteArray(256 * 1024)
                    val cut = forEachEntry(f, { n, ins ->
                        if (task.cancelled) throw Cancelled()
                        while (true) { val k = ins.read(buf); if (k < 0) break; bytes += k }
                        entries++
                        task.step(0, 0.3f + 0.7f * (entries % 100) / 100f)
                    }, { n, t ->
                        val idx = n.removePrefix("d/").substringBefore('/').toIntOrNull()
                        val doc = if (n.startsWith("d/") && idx != null) docs?.optJSONObject(idx)?.optString("name") else null
                        bad.add(n + (doc?.let { "  ($it)" } ?: "") + "  — " + (t.message ?: t.javaClass.simpleName).take(60))
                    })
                    sb.append("Files inside  ").append(entries + bad.size).append('\n')
                    sb.append("Read OK       ").append(entries).append("  (").append(sizeText(bytes)).append(")\n")
                    if (cut) sb.append("Index         MISSING — the file was cut off while saving\n")
                    if (bad.isEmpty() && !cut) sb.append("Result        OK — no damage found\n")
                    else {
                        sb.append("Damaged       ").append(bad.size).append('\n')
                        bad.take(30).forEach { sb.append("  ").append(it).append('\n') }
                    }
                    sb.append("App           ").append(BuildConfig.VERSION_NAME).append(" (").append(BuildConfig.VERSION_CODE).append(")\n")
                }
                checkReport = sb.toString()
            } catch (x: Throwable) {
                if (x is kotlinx.coroutines.CancellationException) throw x
                if (x is Cancelled) c.say(MsgKind.TIP, L("أُلغي الفحص", "Check was cancelled"))
                else {
                    sb.append("Error         ").append(x.javaClass.simpleName).append(": ").append(x.message?.take(100)).append('\n')
                    checkReport = sb.toString()
                }
            } finally {
                tmp?.let { t -> withContext(Dispatchers.IO) { t.delete() } }
                c.endBg(task)
            }
        }
    }
}
