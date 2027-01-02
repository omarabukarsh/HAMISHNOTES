package com.hamishnotes.app

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * حالة التطبيق كاملة. كائن وحيد يعيش مع العملية، لذلك تبقى التبويبات وسجل التراجع
 * عند تدوير الشاشة. وتُحفظ قائمة التبويبات في SharedPreferences لاستعادتها بعد إغلاق التطبيق.
 */
object AppController {
    lateinit var repo: LibraryRepository
        private set
    private lateinit var prefs: SharedPreferences
    lateinit var appContext: Context
        private set
    private var initialized = false
    /** هل اكتملت التهيئة (للمستقبِلات والخدمة التي قد تعمل قبل فتح التطبيق). */
    val ready get() = initialized

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val messages = MutableSharedFlow<AppMsg>(extraBufferCapacity = 8)

    /** رسالة منبثقة أسفل الشاشة، تظهر إن لم يُطفئ المستخدم نوعها من الإعدادات. */
    fun say(kind: MsgKind, text: String) {
        if (UiPrefs.showsMessages(kind)) messages.tryEmit(AppMsg(kind, text))
    }

    /** رسالة بزر (مثل «تراجع»). */
    fun say(kind: MsgKind, text: String, action: String, onAction: () -> Unit) {
        if (UiPrefs.showsMessages(kind)) messages.tryEmit(AppMsg(kind, text, action, onAction))
    }

    /** آخر لحظة كتب فيها المستخدم بالقلم؛ تتوقف القراءة الضوئية مؤقتًا بعدها كي لا تؤخّر الكتابة. */
    @Volatile
    var lastInkAt: Long = 0L


    val library = mutableStateListOf<DocEntry>()
    val tabs = mutableStateListOf<DocSession>()

    /** null يعني أن المكتبة هي الشاشة الظاهرة. */
    var activeId by mutableStateOf<String?>(null)
        private set
    var libraryLoaded by mutableStateOf(false)
        private set
    var importing by mutableStateOf(false)
        private set

    /** نافذة إضافة الملف: الاسم والنسبة والمرحلة (null = لا نافذة). */
    /** title: عنوان النافذة بدل «جارٍ إضافة الملفات» (مثل إنشاء ملاحظة من الصور). */
    class ImportProgress(val name: String, val fraction: Float, val phase: String, val index: Int, val count: Int, val title: String? = null)
    var importProgress by mutableStateOf<ImportProgress?>(null)
    @Volatile var importCancel = false

    var libraryFilter by mutableStateOf(LibraryFilter.RECENT)

    // ---------- المواد (مجلدات المكتبة) ----------

    /** أسماء المواد بالترتيب. null في libraryFolder = كل المواد. */
    val folders = mutableStateListOf<String>()
    var libraryFolder by mutableStateOf<String?>(null)
    /** ما حُدد في المكتبة من مستندات ومواضيع ومجلدات. */
    val selection by lazy { LibrarySelection() }

    /**
     * المجلدات داخل المواد بأي عمق: كل مجلد يُحفظ بمساره الكامل «المادة/مجلد/مجلد…»، وحقل folder
     * في المستند يحمل المسار نفسه. المستندات القديمة (اسم المادة فقط، أو «المادة/القسم») تبقى كما هي.
     */
    val sections = mutableStateListOf<String>()
    /** المجلدات المفتوحة في الشريط الجانبي (مسارات). */
    val expandedSubjects = mutableStateListOf<String>()
    /** داخل المجلد: true = كل مستنداته مع ما في مجلداته الفرعية، false = المباشرة فقط (الافتراضي). */
    var subjectShowAll by mutableStateOf(false)
    /** «كل المستندات»: true = التي ليست في أي مادة فقط (الافتراضي). */
    var allLooseOnly by mutableStateOf(true)

    /** لون كل مجلد اختير له لون (بمساره)؛ غير الموجود أزرق. تقرؤه الصفحة والقائمة الجانبية معًا. */
    val folderColors = mutableStateMapOf<String, FolderColor>()

    fun folderColor(path: String): FolderColor = folderColors[path] ?: FolderColor.BLUE

    fun setFolderColor(path: String, color: FolderColor) {
        if (color == FolderColor.BLUE) folderColors.remove(path) else folderColors[path] = color
        saveFolders()
        // الويدجيز تأخذ لون الموضوع من مجلده
        Widgets.refreshAll(appContext)
    }

    /** ألوان مجلدات لم تعد موجودة. */
    private fun pruneFolderColors() {
        if (folderColors.isEmpty()) return
        val known = HashSet<String>(folders).apply { addAll(sections) }
        folderColors.keys.filter { it !in known }.forEach { folderColors.remove(it) }
    }

    internal fun saveFolders() {
        pruneFolderColors()
        val colors = org.json.JSONObject()
        folderColors.forEach { (k, v) -> colors.put(k, v.name) }
        prefs.edit().putString("folder_colors", colors.toString())
            .putString("folders", org.json.JSONArray(folders.toList()).toString())
            .putString("sections", org.json.JSONArray(sections.toList()).toString())
            .putString("expanded_subjects", org.json.JSONArray(expandedSubjects.toList()).toString())
            .remove("page_order")
            .apply()
    }

    private fun cleanName(name: String) = name.trim().replace("/", "-")

    fun addFolder(name: String, color: FolderColor = FolderColor.BLUE): String? {
        val n = cleanName(name)
        if (n.isEmpty()) return null
        if (n !in folders) {
            folders.add(n)
            if (color != FolderColor.BLUE) folderColors[n] = color
            saveFolders()
        }
        return n
    }

    /** يضمن وجود المسار وكل المجلدات فوقه (دون حفظ). */
    internal fun ensurePath(path: String) {
        if (path.isEmpty()) return
        val parts = path.split('/')
        if (parts[0] !in folders) folders.add(parts[0])
        var p = parts[0]
        for (i in 1 until parts.size) {
            p = "$p/${parts[i]}"
            if (p !in sections) sections.add(p)
        }
    }

    /** يضيف مجلدًا داخل parent (مادة أو مجلد بأي عمق) ويعيد مساره. */
    fun addSection(parent: String, name: String): String? {
        val n = cleanName(name)
        if (n.isEmpty() || parent.isEmpty()) return null
        ensurePath(parent)
        val path = "$parent/$n"
        if (path !in sections) sections.add(path)
        if (parent !in expandedSubjects) expandedSubjects.add(parent)
        saveFolders()
        return path
    }

    /** المجلدات المباشرة داخل parent. */
    fun childrenOf(parent: String): List<String> = sections.filter { parentOf(it) == parent }

    /** ترتيب جديد لمواد المستوى الأول (parent = "") أو لمجلدات parent، واحد في القائمة الجانبية وفي الصفحة. */
    fun reorderSide(parent: String, order: List<String>) {
        val list = if (parent.isEmpty()) folders else sections
        val next = applyOrder(list.toList(), order)
        list.clear(); list.addAll(next)
        saveFolders()
    }

    /** كل المجلدات بترتيب الشجرة: كل مادة ثم ما بداخلها. */
    fun folderTree(): List<String> {
        val out = ArrayList<String>()
        val byParent = sections.groupBy { parentOf(it) }
        fun walk(p: String) {
            out.add(p)
            byParent[p]?.forEach { walk(it) }
        }
        folders.forEach { walk(it) }
        return out
    }

    fun toggleSubjectExpanded(subject: String) {
        if (subject in expandedSubjects) expandedSubjects.remove(subject) else expandedSubjects.add(subject)
        saveFolders()
    }

    /** عدد مستندات المجلد مع كل ما تحته. */
    fun countIn(folder: String): Int = library.count { inFolder(it.folder, folder) }

    /** يغيّر بادئة المسار old إلى new في كل مكان: المجلدات الفرعية والمستندات والمفتوح والبطاقات. */
    private fun remapPrefix(old: String, new: String) {
        fun m(p: String): String? = when {
            p == old -> new
            p.startsWith("$old/") -> new + p.substring(old.length)
            else -> null
        }
        val ns = LinkedHashSet<String>()
        sections.forEach { p -> (m(p) ?: p).takeIf { '/' in it }?.let { ns.add(it) } }
        sections.clear(); sections.addAll(ns)
        val ne = LinkedHashSet<String>()
        expandedSubjects.forEach { p -> (m(p) ?: p).takeIf { it.isNotEmpty() }?.let { ne.add(it) } }
        expandedSubjects.clear(); expandedSubjects.addAll(ne)
        for (k in library.indices) m(library[k].folder)?.let { library[k] = library[k].copy(folder = it) }
        val nc = folderColors.toMap()
        folderColors.clear()
        nc.forEach { (p, v) -> folderColors[m(p) ?: p] = v }
        libraryFolder?.let { lf -> m(lf)?.let { libraryFolder = it.ifEmpty { null } } }
        CardDeck.remapFolders { m(it) }
        if ('/' !in old && new.isNotEmpty()) renameFocus(old, subjectOf(new))
    }

    fun renameFolder(old: String, new: String) {
        val n = cleanName(new)
        if (n.isEmpty() || n == leafOf(old)) return
        val parent = parentOf(old)
        val path = if (parent.isEmpty()) n else "$parent/$n"
        if (parent.isEmpty()) {
            val i = folders.indexOf(old)
            if (i < 0) return
            // دمج في موضوع موجود: يبقى لون الموجود
            if (n in folders) { folders.removeAt(i); folderColors.remove(old) } else folders[i] = n
            examDates.remove(old)?.let { d ->
                examDates[n] = d
                val t = examTimes.remove(old)
                if (t == null) examTimes.remove(n) else examTimes[n] = t
                saveExamDates()
            }
        } else if (old !in sections) return
        else if (path in sections) folderColors.remove(old)
        remapPrefix(old, path)
        selection.moved(old, path)
        saveFolders()
        saveLibrary()
    }

    /** حذف مادة أو مجلد مع لوحة «تراجع» تُرجع كل شيء كما كان. */
    /** يحفظ حالة المجلدات وأماكن المستندات والبطاقات، ويعيد دالة ترجعها كما كانت (للتراجع عن حذف مادة أو مجلد). */
    private fun folderSnapshot(): () -> Unit {
        val snapFolders = folders.toList()
        val snapSections = sections.toList()
        val snapExpanded = expandedSubjects.toList()
        val snapDocs = library.associate { it.id to it.folder }
        val snapExam = examDates.toMap()
        val snapTimes = examTimes.toMap()
        val snapColors = folderColors.toMap()
        val snapLib = libraryFolder
        val snapCards = CardDeck.looseFolders()
        return {
            folders.clear(); folders.addAll(snapFolders)
            sections.clear(); sections.addAll(snapSections)
            expandedSubjects.clear(); expandedSubjects.addAll(snapExpanded)
            for (k in library.indices) snapDocs[library[k].id]?.let { f -> if (library[k].folder != f) library[k] = library[k].copy(folder = f) }
            examDates.clear(); examDates.putAll(snapExam)
            examTimes.clear(); examTimes.putAll(snapTimes)
            folderColors.clear(); folderColors.putAll(snapColors)
            libraryFolder = snapLib
            CardDeck.restoreLooseFolders(snapCards)
            saveExamDates()
            saveFolders()
            saveLibrary()
        }
    }

    fun deleteFolderWithUndo(name: String) {
        val restore = folderSnapshot()
        val sub = '/' in name
        deleteFolder(name)
        UndoBar.show(
            if (sub) L("حُذف المجلد «${leafOf(name)}»", "Deleted folder “{1}”", leafOf(name)) else L("حُذف الموضوع «$name»", "Deleted topic “{1}”", name),
            if (sub) L("مستنداته رجعت إلى «${folderLabel(parentOf(name))}»", "Its documents moved to “{1}”", folderLabel(parentOf(name)))
            else L("مستنداتها باقية في «كل المستندات»", "Its documents stay in All documents"),
            onUndo = restore
        )
    }

    /** المادة التي تُسأل عن حذفها الآن (نافذة «حذف المادة»)، null = لا شيء. */
    var deletingSubject by mutableStateOf<String?>(null)

    /** يحذف المادة وكل ما بداخلها: المستندات والخرائط الذهنية (وبطاقاتها معها) والبطاقات بلا ملف. */
    fun deleteSubjectEverything(name: String) = deleteSelection(listOf(name), emptyList(), true)

    /**
     * يحذف مواد ومجلدات [paths] مع مستندات [docs] دفعة واحدة. [everything]: مع كل ما بداخلها، وإلا تبقى مستنداتها.
     * لا يُحذف شيء نهائيًا قبل انتهاء لوحة التراجع (10 ثوانٍ).
     */
    fun deleteSelection(paths: List<String>, docs: List<DocEntry>, everything: Boolean) {
        if (paths.isEmpty()) return deleteDocs(docs)
        val restore = folderSnapshot()
        val picked = docs.map { it.id }.toSet()
        fun inside(f: String) = everything && paths.any { inFolder(f, it) }
        val positions = library.withIndex().filter { it.value.id in picked || inside(it.value.folder) }.map { it.index to it.value }
        val gone = positions.map { it.second }
        val ids = gone.map { it.id }.toSet()
        gone.forEach { closeTab(it.id) }
        library.removeAll { it.id in ids }
        pendingDocs.addAll(gone)
        savePendingIds()
        val removedLoose = CardDeck.removeLooseIds(CardDeck.loose.filter { inside(it.folder) }.map { it.card.id }.toSet())
        if (everything) {
            sections.removeAll { s -> paths.any { s.startsWith("$it/") } }
            pruneFolderColors()
        }
        paths.forEach { deleteFolder(it) }
        val n = gone.size
        val one = paths.singleOrNull()?.takeIf { docs.isEmpty() }
        UndoBar.show(
            if (one != null && everything) L("حُذف الموضوع «$one» وكل ما بداخله", "Deleted “{1}” and everything in it", leafOf(one))
            else if (one != null) L("حُذف الموضوع «$one»", "Deleted topic “{1}”", leafOf(one))
            else L("حُذفت ${paths.size + docs.size} عناصر", "Deleted {1} items", paths.size + docs.size),
            if (everything) L("${docsAr(n)} و${removedLoose.size} بطاقة بلا ملف", "{1} {1|document|documents}, {2} cards without a file", n, removedLoose.size)
            else L("المستندات التي بداخلها باقية", "The documents inside them stay"),
            onUndo = {
                pendingDocs.removeAll { p -> p.id in ids }
                savePendingIds()
                positions.forEach { (i, e) -> if (library.none { it.id == e.id }) library.add(i.coerceAtMost(library.size), e) }
                CardDeck.restoreLoose(removedLoose)
                restore()
            },
            onCommit = {
                pendingDocs.removeAll { p -> p.id in ids }
                savePendingIds()
                gone.forEach { purge(it) }
                saveLibrary()
            }
        )
    }

    fun deleteFolder(name: String) {
        // مجلد داخلي: مستنداته ومجلداته الفرعية تصعد إلى المجلد الأب، ولا يُحذف شيء منها
        val parent = parentOf(name)
        if (parent.isNotEmpty()) {
            folderColors.remove(name)
            remapPrefix(name, parent)
            saveFolders()
            saveLibrary()
            return
        }
        folders.remove(name)
        sections.removeAll { subjectOf(it) == name }
        expandedSubjects.removeAll { subjectOf(it) == name }
        for (k in library.indices) if (inFolder(library[k].folder, name)) library[k] = library[k].copy(folder = "")
        if (libraryFolder?.let { inFolder(it, name) } == true) libraryFolder = null
        examTimes.remove(name)
        if (examDates.remove(name) != null) saveExamDates()
        CardDeck.remapFolders { if (inFolder(it, name)) "" else null }
        saveFolders()
        saveLibrary()
    }

    /** هل يمكن نقل المجلد path إلى داخل newParent ("" = مادة مستقلة)؟ */
    fun canMoveFolder(path: String, newParent: String): Boolean =
        newParent != path && !newParent.startsWith("$path/") && parentOf(path) != newParent

    /** ينقل المجلد بكل ما فيه إلى داخل newParent، أو يجعله مادة مستقلة إن كان newParent = "". */
    fun moveFolder(path: String, newParent: String) {
        if (!relocate(path, newParent)) return
        saveFolders()
        saveLibrary()
        say(MsgKind.DONE, L("نُقل المجلد إلى «${if (newParent.isEmpty()) L("المواضيع", "Topics") else folderLabel(newParent)}»", "Folder moved to “{1}”", if (newParent.isEmpty()) L("المواضيع", "Topics") else folderLabel(newParent)))
    }

    /** النقل نفسه دون حفظ ولا رسالة. */
    private fun relocate(path: String, newParent: String): Boolean {
        if (!canMoveFolder(path, newParent)) return false
        val leaf = leafOf(path)
        val dest = if (newParent.isEmpty()) leaf else "$newParent/$leaf"
        if (dest in folders || dest in sections) folderColors.remove(path)
        if ('/' !in path) {
            folders.remove(path)
            examTimes.remove(path)
            if (examDates.remove(path) != null) saveExamDates()
        }
        if (newParent.isEmpty()) { if (dest !in folders) folders.add(dest) } else ensurePath(newParent)
        if ('/' in dest && dest !in sections) sections.add(dest)
        remapPrefix(path, dest)
        selection.moved(path, dest)
        if (newParent.isNotEmpty() && newParent !in expandedSubjects) expandedSubjects.add(newParent)
        return true
    }

    /** ينقل مواد ومجلدات ومستندات معًا إلى [dest] ("" = المستوى الأعلى)، برسالة واحدة وزر «تراجع». */
    fun moveSelection(paths: List<String>, docIds: List<String>, dest: String) {
        if (paths.isEmpty()) return moveDocs(docIds, dest)
        val restore = folderSnapshot()
        if (dest.isNotEmpty()) ensurePath(dest)
        var moved = paths.count { relocate(it, dest) }
        docIds.forEach { id ->
            if (library.any { it.id == id && it.folder != dest }) { updateEntry(id) { it.copy(folder = dest) }; moved++ }
        }
        saveFolders()
        saveLibrary()
        val label = if (dest.isEmpty()) L("المواضيع", "Topics") else folderLabel(dest)
        if (moved == 0) say(MsgKind.DONE, L("كلها في «$label» من قبل", "Already in “{1}”", label))
        else say(MsgKind.DONE, L("نُقلت $moved عناصر إلى «$label»", "{1} {1|item|items} moved to “{2}”", moved, label), L("تراجع", "Undo")) { restore() }
    }

    /** ينقل مستندًا واحدًا. */
    fun moveToFolder(id: String, folder: String) = moveDocs(listOf(id), folder)

    /**
     * ينقل المستندات إلى folder ("" = بلا مادة) دفعة واحدة، ثم رسالة واحدة بعدد ما نُقل فعلًا
     * (ما كان في المجلد من قبل لا يُحسب)، مع زر «تراجع».
     */
    fun moveDocs(ids: Collection<String>, folder: String) {
        if (folder.isNotEmpty()) { ensurePath(folder); saveFolders() }
        val prev = LinkedHashMap<String, String>()
        ids.forEach { id ->
            val e = library.firstOrNull { it.id == id } ?: return@forEach
            if (e.folder != folder) {
                prev[id] = e.folder
                updateEntry(id) { it.copy(folder = folder) }
            }
        }
        val moved = prev.size
        val skipped = ids.size - moved
        if (moved > 0) saveLibrary()
        val label = folderLabel(folder)
        val text = when {
            moved == 0 && folder.isEmpty() -> L("المستندات بلا موضوع من قبل", "Already without a topic")
            moved == 0 -> L("المستندات في «$label» من قبل", "Already in “{1}”", label)
            ids.size == 1 && folder.isEmpty() -> L("أُزيل المستند من الموضوع", "Document removed from the topic")
            ids.size == 1 -> L("نُقل المستند إلى «$label»", "Document moved to “{1}”", label)
            folder.isEmpty() -> L("أُزيل ${docsAr(moved)} من الموضوع", "{1} {1|document|documents} removed from their topic", moved)
            else -> L("${movedAr(moved)} إلى «$label»", "{1} {1|document|documents} moved to “{2}”", moved, label)
        } + if (moved > 0 && skipped > 0) L(" · $skipped كانت فيه من قبل", " · {1} {1|was|were} already there", skipped) else ""
        if (moved == 0) { say(MsgKind.DONE, text); return }
        say(MsgKind.DONE, text, L("تراجع", "Undo")) {
            prev.forEach { (id, f) ->
                if (f.isNotEmpty()) ensurePath(f)
                updateEntry(id) { it.copy(folder = f) }
            }
            saveFolders()
            saveLibrary()
        }
    }

    /** «مستند واحد / مستندان / 3 مستندات / 11 مستندًا». */
    private fun docsAr(n: Int) = when {
        n == 1 -> "مستند واحد"
        n == 2 -> "مستندان"
        n % 100 in 3..10 -> "$n مستندات"
        else -> "$n مستندًا"
    }
    private fun movedAr(n: Int) = when {
        n == 1 -> "نُقل مستند واحد"
        n == 2 -> "نُقل مستندان"
        n % 100 in 3..10 -> "نُقلت $n مستندات"
        else -> "نُقل $n مستندًا"
    }

    // ---------- إحصاءات الدراسة ----------

    /** "yyyy-MM-dd" ← مللي ثانية لذلك اليوم، و"yyyy-MM-dd|id" ← وقت المستند في اليوم. */
    val stats = mutableStateMapOf<String, Long>()
    var goalMinutes by mutableStateOf(60)
        private set

    // ---------- حساب Google (اختياري) ----------
    var accountEmail by mutableStateOf<String?>(null)
        private set
    var accountName by mutableStateOf<String?>(null)
        private set
    /** هل ظهرت صفحة تسجيل الدخول الأولى (دخل المستخدم أو تخطّاها). */
    var loginSeen by mutableStateOf(true)
        private set

    fun setAccount(email: String, name: String?) {
        accountEmail = email
        accountName = name
        // أول فتح للتطبيق فقط: جولة التعريف تبدأ في المكتبة
        if (!loginSeen) AppTour.begin()
        loginSeen = true
        prefs.edit().putString("acct_email", email).putString("acct_name", name).putBoolean("login_seen", true).apply()
        Premium.onAccountChanged()
    }

    fun signOutAccount() {
        accountEmail = null
        accountName = null
        prefs.edit().remove("acct_email").remove("acct_name").apply()
        Cloud.signOut()
        Premium.onAccountChanged()
    }

    fun skipLogin() {
        if (!loginSeen) AppTour.begin()
        loginSeen = true
        prefs.edit().putBoolean("login_seen", true).apply()
    }

    fun setGoal(minutes: Int) {
        goalMinutes = minutes.coerceIn(5, 24 * 60)
        prefs.edit().putInt("goal_min", goalMinutes).apply()
    }

    fun todayKey(): String = java.time.LocalDate.now().toString()

    private fun addStudy(id: String, dt: Long) {
        val day = todayKey()
        stats[day] = (stats[day] ?: 0L) + dt
        val k = "$day|$id"
        stats[k] = (stats[k] ?: 0L) + dt
        // ساعة القراءة، لرسم اليوم في الإحصاءات
        val h = "hour|$day|${java.time.LocalTime.now().hour}|$id"
        stats[h] = (stats[h] ?: 0L) + dt
    }

    /** أثناء التركيز وقت الملف محسوب في المؤقت، ويُسجَّل هنا أنه فُتح في هذا اليوم فقط. */
    private fun noteOpened(id: String) {
        val k = "${todayKey()}|$id"
        if (k !in stats) stats[k] = 0L
    }

    private var statsLoaded = false
    /** سُجّل وقت قبل انتهاء تحميل الإحصاءات: يُحفظ بعد تحميلها. */
    private var statsDirty = false

    private fun saveStats() {
        if (!statsLoaded) { statsDirty = true; return }
        val snap = stats.toMap()
        val spans = periods.toList()
        scope.launch {
            repo.saveStats(snap)
            repo.savePeriods(spans)
            Widgets.refresh(appContext, Widgets.Group.STUDY)
        }
    }

    // ---------- فترات التركيز وتعديلها ----------

    /** كل فترة عدّها المؤقت أو أضافها المستخدم. المجاميع في [stats]، وهذه للعرض والتعديل. */
    val periods = androidx.compose.runtime.mutableStateListOf<FocusPeriod>()

    private fun changeFocus(day: String, subject: String, dt: Long) {
        val k = "focus|$day|$subject"
        val was = stats[k] ?: 0L
        val now = (was + dt).coerceAtLeast(0L)
        if (now == 0L) stats.remove(k) else stats[k] = now
        stats[day] = ((stats[day] ?: 0L) + now - was).coerceAtLeast(0L)
    }

    /** يضيف وقت تركيز بدأ في [from] وانتهى في [to]، ويصله بآخر فترة إن كان متابعةً لها. */
    private fun addFocus(from: Long, to: Long, subject: String) {
        splitByDay(from, to).forEach { (a, b) ->
            changeFocus(dayOfMs(a).toString(), subject, b - a)
            val i = periods.indexOfLast { it.end == a && it.subject == subject && it.day == dayOfMs(a) }
            if (i >= 0) periods[i] = periods[i].copy(end = b) else periods.add(FocusPeriod(a, b, subject))
        }
    }

    /** فترة بدأت قبل إغلاق التطبيق وأكملت بعده فترةٌ واحدة. */
    private fun joinPeriods() {
        var i = 1
        while (i < periods.size) {
            val a = periods[i - 1]
            val b = periods[i]
            if (a.end == b.start && a.subject == b.subject && a.day == b.day) { periods[i - 1] = a.copy(end = b.end); periods.removeAt(i) } else i++
        }
    }

    fun addPeriod(start: Long, end: Long, subject: String) {
        if (end <= start) return
        periods.add(FocusPeriod(start, end, subject))
        splitByDay(start, end).forEach { (a, b) -> changeFocus(dayOfMs(a).toString(), subject, b - a) }
        saveStats()
    }

    fun deletePeriod(p: FocusPeriod) {
        if (!periods.remove(p)) return
        splitByDay(p.start, p.end).forEach { (a, b) -> changeFocus(dayOfMs(a).toString(), p.subject, a - b) }
        saveStats()
    }

    fun editPeriod(p: FocusPeriod, start: Long, end: Long, subject: String) {
        if (end <= start || p !in periods) return
        deletePeriod(p)
        addPeriod(start, end, subject)
    }

    /** تركيز يومٍ قديم له مجموع بلا ساعات بداية ونهاية: تتغيّر مدته أو موضوعه. */
    fun editFocusTotal(day: java.time.LocalDate, subject: String, was: Long, ms: Long, newSubject: String) {
        changeFocus(day.toString(), subject, -was)
        changeFocus(day.toString(), newSubject, ms.coerceAtLeast(0L))
        saveStats()
    }

    /** أُعيدت تسمية موضوع أو دُمج في غيره: وقته المسجّل يتبعه. */
    private fun renameFocus(old: String, new: String) {
        val suffix = "|$old"
        stats.keys.filter { it.startsWith("focus|") && it.substring(6).substringAfter('|') == old }.forEach { k ->
            val v = stats.remove(k) ?: return@forEach
            val n = k.removeSuffix(suffix) + "|" + new
            stats[n] = (stats[n] ?: 0L) + v
        }
        for (i in periods.indices) if (periods[i].subject == old) periods[i] = periods[i].copy(subject = new)
        if (pomoSubject == old) { pomoSubject = new; savePomoState() }
        saveStats()
    }
    var librarySort by mutableStateOf(SortMode.LAST_OPENED)
    var libraryQuery by mutableStateOf("")
    /** صفحة البحث في المكتبة: يبحث أيضًا داخل نصوص الملاحظات عند تفعيله. */
    var searchInsideNotes by mutableStateOf(false)

    // ---------- إعدادات الأدوات ----------

    var tool by mutableStateOf(Tool.FOUNTAIN)
        private set
    var lastPen by mutableStateOf(Tool.FOUNTAIN)
        private set

    private val colorOf = mutableStateMapOf<Tool, Color>()
    private val sizeOf = mutableStateMapOf<Tool, Int>()

    val penPalette = listOf(
        Color(0xFF000000),
        Color(0xFF455A64),
        Color(0xFF1565C0),
        Color(0xFFC62828),
        Color(0xFF2E7D32),
        Color(0xFFEF6C00),
        Color(0xFF6A1B9A),
        Color(0xFF795548)
    )
    val highlightPalette = listOf(
        Color(0xFFFFEB3B),
        Color(0xFF69F0AE),
        Color(0xFFFF80AB),
        Color(0xFF40C4FF),
        Color(0xFFFFAB40)
    )
    val customColors = mutableStateListOf<Color>()

    /** عند تفعيله يلتقط الهايلايتر النص الذي يمرّ عليه ويضعه خلفه، ويضيفه إلى «ملخصات». */
    /** التمييز الجديد يُضاف إلى الملخصات (false = تمييز على الصفحة فقط). */
    var highlightToSummary by mutableStateOf(true)
        private set

    fun toggleHighlightToSummary() {
        highlightToSummary = !highlightToSummary
        prefs.edit().putBoolean("hl_summary", highlightToSummary).apply()
        say(MsgKind.TIP, 
            if (highlightToSummary) L("التمييز الجديد يُضاف إلى الملخصات", "New highlights are added to summaries")
            else L("التمييز الجديد يبقى على الصفحة فقط ولا يظهر في الملخصات", "New highlights stay on the page only and are not added to summaries")
        )
    }

    var highlightSnap by mutableStateOf(false)
        private set

    /** عرض الملخصات مرتبةً (جمل منظمة) بدل النص الأصلي كما التُقط. */
    var summaryTidy by mutableStateOf(true)
        private set

    fun toggleHighlightSnap() {
        highlightSnap = !highlightSnap
        prefs.edit().putBoolean("hl_snap", highlightSnap).apply()
        say(MsgKind.TIP, 
            if (highlightSnap) L("التقاط النص مفعّل: مرّر الهايلايتر على السطر ليُميَّز ويُضاف إلى الملخصات", "Text snap on: run the highlighter over a line to mark it and add it to summaries")
            else L("التقاط النص متوقف: الهايلايتر يرسم بحرية", "Text snap off: the highlighter draws freely")
        )
    }

    fun toggleSummaryTidy() {
        summaryTidy = !summaryTidy
        prefs.edit().putBoolean("sum_tidy", summaryTidy).apply()
    }

    fun paletteFor(t: Tool): List<Color> =
        if (t == Tool.HIGHLIGHTER) highlightPalette else penPalette

    fun colorFor(t: Tool): Color = colorOf[t] ?: when (t) {
        Tool.HIGHLIGHTER -> Color(0xFFFFEB3B)
        Tool.LASER -> Color(0xFFFF1744)
        else -> Color(0xFF000000)
    }

    fun sizeFor(t: Tool): Int = sizeOf[t] ?: when (t) {
        Tool.HIGHLIGHTER -> 4
        Tool.ERASER -> 3
        Tool.LASER -> 4
        else -> 2
    }

    /** آخر أداة كتابة (قلم أو هايلايتر)، لزر القلم في نمط «شريط الأقلام». */
    var lastWriting by mutableStateOf(Tool.FOUNTAIN)
        private set

    /** ملاحظة لاصقة منسوخة أو مقصوصة (للّصق). */
    var noteClipboard by mutableStateOf<StickyNote?>(null)
    /** النقرة التالية في وضع الملاحظات تلصق الملاحظة المنسوخة. */
    var notePastePending by mutableStateOf(false)

    /** أداة التحديد الحر (لاسو) فعّالة بدل أداة الكتابة. */
    var lassoActive by mutableStateOf(false)

    /** يزيد مع كل اختيار أداة (حتى لو كانت نفسها)، لتُغلق أداة النص ومربع الكتابة المفتوح. */
    var toolPickSeq by mutableStateOf(0); private set

    /** لا أداة وضعية فعّالة (تحديد/أشكال/شريط/نص/ملاحظة/قراءة): الأقلام تظهر مختارة. */
    val toolFree: Boolean get() = !lassoActive && !readOnly && !PenPrefs.shapeActive && !TapeTool.active &&
        !PenPrefs.textActive && !PenPrefs.stickyActive

    fun selectTool(t: Tool) {
        readOnly = false
        lassoActive = false
        TapeTool.active = false
        PenPrefs.shapeActive = false
        PenPrefs.textActive = false
        PenPrefs.stickyActive = false
        toolPickSeq++
        PenPrefs.noteInkPen(t)
        tool = t
        if (t.isPen()) lastPen = t
        if (t.isPen() || t == Tool.HIGHLIGHTER) lastWriting = t
    }

    /** المظهر يتبع مظهر الجهاز (داكن/فاتح) ويتغير وحده معه. */
    var themeFollowsSystem by mutableStateOf(false); private set

    fun setTheme(t: AppTheme) {
        ThemeState.theme = t
        themeFollowsSystem = false
        prefs.edit().putString("theme", t.name).putBoolean("theme_system", false).apply()
    }

    /** يجعل المظهر يتبع الجهاز؛ dark = مظهر الجهاز الآن. */
    fun setThemeSystem(dark: Boolean) {
        themeFollowsSystem = true
        ThemeState.theme = if (dark) AppTheme.NAVY else AppTheme.LIGHT
        prefs.edit().putBoolean("theme_system", true).apply()
    }

    // ---------- وضع التركيز ومؤقت الدراسة (25 دقيقة دراسة ثم 5 راحة) ----------

    var focusMode by mutableStateOf(false)

    /** وضع القراءة فقط: القلم لا يكتب ولا يمسح (يمرّر الصفحة كالإصبع)، وتُخفى أشرطة الأدوات العائمة. */
    var readOnly by mutableStateOf(false)

    /** الخروج من وضع التركيز، ومعه وضع القراءة فقط إن كان مفعّلًا. */
    fun exitFocus() {
        focusMode = false
        if (readOnly) {
            readOnly = false
            say(MsgKind.TIP, L("عادت الكتابة", "Writing is back on"))
        }
    }

    fun toggleReadOnly() {
        readOnly = !readOnly
        if (readOnly) {
            penBarOpen = false
            insertBarOpen = false
            lassoActive = false
            PenPrefs.shapeActive = false
            PenPrefs.stickyActive = false
            TapeTool.active = false
        }
        // وضع القراءة فقط يخفي كل الأشرطة مثل وضع التركيز
        focusMode = readOnly
        say(
            MsgKind.TIP,
            if (readOnly) L("وضع القراءة فقط: أُخفيت الأدوات والقلم لا يكتب. اضغط زر الخروج في الأعلى للعودة", "Read-only mode: tools are hidden and the pen won't write. Tap the exit button at the top to return")
            else L("عادت الكتابة", "Writing is back on")
        )
    }

    /** 0 متوقف، 1 دراسة، 2 راحة. */
    var pomoPhase by mutableStateOf(0)
        private set
    var pomoLeftMs by mutableStateOf(0L)
        private set
    private var pomoEndsAt = 0L
    private var pomoJob: Job? = null
    /** مدة جلسة الدراسة والراحة بالدقائق (يختارها المستخدم). */
    var studyMin by mutableStateOf(25)
        private set
    var breakMin by mutableStateOf(5)
        private set
    private val STUDY_MS get() = studyMin * 60_000L
    private val LONG_BREAK_MIN = 15

    fun setPomodoro(study: Int, rest: Int) {
        studyMin = study.coerceIn(5, 180)
        breakMin = rest.coerceIn(1, 60)
        prefs.edit().putInt("pomo_study", studyMin).putInt("pomo_break", breakMin).apply()
    }

    // ---------- خيارات المؤقت (الإعدادات ← المذاكرة) ----------

    /** راحة طويلة (15 دقيقة) بعد كل 4 جلسات دراسة. */
    var pomoLongBreak by mutableStateOf(false)
        private set
    /** تبدأ المرحلة التالية وحدها؛ إن أُطفئ ينتظر المؤقت ضغطة «متابعة» بعد كل مرحلة. */
    var pomoAutoNext by mutableStateOf(true)
        private set
    /** صوت واهتزاز تنبيه انتهاء المرحلة. */
    var pomoSound by mutableStateOf(true)
        private set
    var pomoVibrate by mutableStateOf(true)
        private set
    /** الإشعار الدائم بالعدّ والأزرار؛ إن أُطفئ يبقى إشعار بسيط (يحتاجه النظام ليعمل المؤقت في الخلفية). */
    var pomoLiveNotif by mutableStateOf(true)
        private set
    /** نافذة المؤقت فوق التطبيقات الأخرى (وإلا «صورة داخل صورة»). */
    var pomoOverlay by mutableStateOf(true)
        private set
    /** ثواني الطيّ التلقائي لنافذة المؤقت خارج التطبيق (0 = أبدًا). */
    var pomoFoldSec by mutableStateOf(10)
        private set
    /** الضغط مرتين على شريحة المؤقت يوقفه مؤقتًا أو يستأنفه. */
    var pomoDoubleTap by mutableStateOf(true)
        private set

    fun setPomoOption(key: String, on: Boolean) {
        when (key) {
            "pomo_long" -> pomoLongBreak = on
            "pomo_auto" -> pomoAutoNext = on
            "pomo_sound" -> pomoSound = on
            "pomo_vib" -> pomoVibrate = on
            "pomo_live" -> pomoLiveNotif = on
            "pomo_dbl" -> pomoDoubleTap = on
            "pomo_overlay" -> { pomoOverlay = on; prefs.edit().putBoolean("overlay_no", !on).apply() }
        }
        prefs.edit().putBoolean(key, on).apply()
        if (key == "pomo_live" && pomoPhase != 0) StudyTimer.sync(appContext)
    }

    fun setPomoFold(sec: Int) {
        pomoFoldSec = sec
        prefs.edit().putInt("pomo_fold", sec).apply()
    }

    private fun loadPomoOptions() {
        pomoLongBreak = prefs.getBoolean("pomo_long", false)
        pomoAutoNext = prefs.getBoolean("pomo_auto", true)
        pomoSound = prefs.getBoolean("pomo_sound", true)
        pomoVibrate = prefs.getBoolean("pomo_vib", true)
        pomoLiveNotif = prefs.getBoolean("pomo_live", true)
        pomoOverlay = !prefs.getBoolean("overlay_no", false)
        pomoFoldSec = prefs.getInt("pomo_fold", 10)
        pomoDoubleTap = prefs.getBoolean("pomo_dbl", true)
        if (prefs.contains("pomo_custom_study")) customPomo = prefs.getInt("pomo_custom_study", 25) to prefs.getInt("pomo_custom_break", 5)
        if (prefs.contains("page_pill_x")) pagePillFrac = androidx.compose.ui.geometry.Offset(prefs.getFloat("page_pill_x", 0.5f), prefs.getFloat("page_pill_y", 0.9f))
    }

    /** النافذة فوق التطبيقات مفعّلة ومسموح بها. */
    fun overlayActive(): Boolean = pomoOverlay && TimerOverlay.canShow(appContext)

    /** مدة الراحة الحالية بالدقائق (قصيرة أو طويلة). */
    var pomoBreakNow by mutableStateOf(5)
        private set
    /** مدة المرحلة الحالية بالدقائق، لحلقة التقدّم والإشعار. */
    val pomoPhaseMin get() = if (pomoPhase == 2) pomoBreakNow else studyMin

    /** المادة التي يُسجَّل لها وقت التركيز ("" = بدون مادة). تُضبط عند التشغيل على مادة المستند المفتوح. */
    var pomoSubject by mutableStateOf("")

    fun choosePomoSubject(subject: String) {
        catchUpPomodoro(alert = false)
        countFocus()
        pomoSubject = subject
        savePomoState()
    }

    /** آخر مدة مخصّصة حفظها المستخدم (دراسة، راحة)، تبقى في القائمة دائمًا. */
    var customPomo by mutableStateOf<Pair<Int, Int>?>(null)
        private set

    fun saveCustomPomodoro(study: Int, rest: Int) {
        setPomodoro(study, rest)
        customPomo = studyMin to breakMin
        prefs.edit().putInt("pomo_custom_study", studyMin).putInt("pomo_custom_break", breakMin).apply()
    }

    /**
     * بداية الجزء الذي لم يُسجَّل بعد من جلسة التركيز (مللي ثانية، 0 = لا شيء).
     * الوقت يُحسب من الساعة نفسها لا من عدد الثواني التي عدّها التطبيق، فلا يضيع وقت والشاشة مطفأة والجهاز نائم.
     */
    private var focusFrom = 0L
    /** آخر لحظة سجّلها المؤقت؛ عداد القراءة لا يحسب ما قبلها. */
    private var focusTo = 0L

    /** يسجّل وقت التركيز حتى [upTo] (ولا يتجاوز نهاية الجلسة) في الإحصاءات والفترات. */
    private fun countFocus(upTo: Long = System.currentTimeMillis()) {
        if (pomoPhase != 1 || pomoPaused || focusFrom == 0L) return
        val to = minOf(upTo, pomoEndsAt)
        if (to > focusFrom) {
            addFocus(focusFrom, to, pomoSubject)
            saveStats()
            focusFrom = to
            focusTo = to
        } else if (upTo < focusFrom) { focusFrom = upTo; focusTo = upTo } // أُرجعت ساعة الجهاز
        if (::prefs.isInitialized) prefs.edit().putLong("pt_from", focusFrom).apply()
    }

    /** اسم المستند المفتوح (لنافذة المؤقت خارج التطبيق). */
    val activeDocTitle: String? get() = tabs.firstOrNull { it.id == activeId }?.title

    /** المؤقت متوقف مؤقتًا (يحتفظ بالوقت المتبقي). */
    var pomoPaused by mutableStateOf(false)
        private set
    /** رقم جلسة الدراسة الحالية منذ تشغيل المؤقت (1، 2، …). */
    var pomoSession by mutableStateOf(0)
        private set
    /** نافذة المؤقت العائمة مطويّة إلى شريحة صغيرة فيها الوقت فقط. */
    var pomoCollapsed by mutableStateOf(false)
    /** موضع نافذة المؤقت العائمة (بالبكسل من أعلى يسار منطقة القراءة)؛ null = الموضع الافتراضي أعلى اليمين. */
    var pomoWindowPos by mutableStateOf<androidx.compose.ui.geometry.Offset?>(null)

    /** ظهر تنبيه إذن المحاضر قبل أول تسجيل (يظهر مرة واحدة). */
    val recordNoticeSeen: Boolean get() = prefs.getBoolean("rec_notice_seen", false)
    fun markRecordNoticeSeen() = prefs.edit().putBoolean("rec_notice_seen", true).apply()

    /** موضع نافذة رقم الصفحة العائمة (نسبة من عرض منطقة القراءة وارتفاعها)؛ null = أسفل الوسط. */
    var pagePillFrac by mutableStateOf<androidx.compose.ui.geometry.Offset?>(null)
        private set

    fun setPagePill(f: androidx.compose.ui.geometry.Offset) {
        pagePillFrac = f
        prefs.edit().putFloat("page_pill_x", f.x).putFloat("page_pill_y", f.y).apply()
    }

    /** وقت انتهاء المرحلة الحالية (مللي ثانية)، للإشعار الدائم. */
    val pomoEndsAtMs get() = pomoEndsAt
    /** النشاط في وضع «صورة داخل صورة»: تُعرض نافذة المؤقت الصغيرة وحدها. */
    var inPip by mutableStateOf(false)
    /** يطلب إذن الإشعارات (تضبطه MainActivity). */
    var askNotifications: (() -> Unit)? = null

    /** يُظهر نافذة طلب إذن «الظهور فوق التطبيقات». */
    var askOverlay by mutableStateOf(false)

    /** «ليس الآن»: لا يُسأل عن الإذن مرة أخرى (يبقى «صورة داخل صورة»). */
    fun declineOverlay() {
        askOverlay = false
        pomoOverlay = false
        prefs.edit().putBoolean("overlay_no", true).putBoolean("pomo_overlay", false).apply()
    }

    fun startPomodoro() {
        askNotifications?.invoke()
        catchUpPomodoro(alert = false)
        countFocus()
        if (!TimerOverlay.canShow(appContext) && pomoOverlay) askOverlay = true
        pomoPhase = 1
        pomoSession = 1
        pomoSubject = library.firstOrNull { it.id == activeId }?.let { subjectOf(it.folder) } ?: ""
        pomoCollapsed = false
        pomoPaused = false
        pomoLeftMs = STUDY_MS
        runPomodoro()
        pomoChanged()
    }

    fun pausePomodoro() {
        catchUpPomodoro(alert = false)
        if (pomoPhase == 0 || pomoPaused) return
        countFocus()
        pomoLeftMs = (pomoEndsAt - System.currentTimeMillis()).coerceAtLeast(0L)
        pomoPaused = true
        pomoJob?.cancel()
        pomoJob = null
        pomoChanged()
    }

    fun resumePomodoro() {
        if (pomoPhase == 0 || !pomoPaused) return
        pomoPaused = false
        runPomodoro()
        pomoChanged()
    }

    /** تخطّي المرحلة الحالية (الدراسة إلى الراحة، أو الراحة إلى جلسة جديدة). */
    fun skipPomodoroPhase() {
        catchUpPomodoro(alert = false)
        if (pomoPhase == 0) return
        countFocus()
        pomoPaused = false
        advancePomodoro(System.currentTimeMillis(), skipped = true)
        runPomodoro(keepEnd = true)
    }

    /**
     * المرحلة انتهت (والجهاز ربما كان نائمًا وقتها): ينتقل إلى التالية من وقت النهاية الحقيقي، لا من وقت الاستيقاظ.
     * وإن انتهت أكثر من مرحلة يمرّ بها كلها، والتنبيه لآخرها فقط.
     */
    fun catchUpPomodoro(now: Long = System.currentTimeMillis(), alert: Boolean = true) {
        while (pomoPhase != 0 && !pomoPaused && now >= pomoEndsAt) {
            countFocus(pomoEndsAt)
            val at = pomoEndsAt
            val next = at + if (pomoPhase == 1) nextBreakMin() * 60_000L else STUDY_MS
            advancePomodoro(at, quiet = !alert || (pomoAutoNext && next <= now))
            if (!pomoPaused) pomoLeftMs = (pomoEndsAt - now).coerceAtLeast(0L)
        }
    }

    private fun nextBreakMin() = if (pomoLongBreak && pomoSession % 4 == 0) LONG_BREAK_MIN else breakMin

    /** نهاية مرحلة في الوقت [now]: دراسة → راحة، أو راحة → جلسة جديدة، مع تنبيه (إلا إن [quiet]). */
    private fun advancePomodoro(now: Long, skipped: Boolean = false, quiet: Boolean = skipped) {
        val studyDone = pomoPhase == 1
        if (studyDone) {
            if (!skipped) {
                val k = "pomo|" + dayOfMs(now - 1)
                stats[k] = (stats[k] ?: 0L) + 1L
                saveStats()
            }
            pomoPhase = 2
            pomoBreakNow = nextBreakMin()
            pomoEndsAt = now + pomoBreakNow * 60_000L
            if (!quiet) say(MsgKind.DONE,
                if (pomoAutoNext) L("انتهت جلسة الدراسة. استرح $pomoBreakNow دقائق", "Study session finished. Take a {1}-minute break", pomoBreakNow)
                else L("انتهت جلسة الدراسة. اضغط «متابعة» لبدء الراحة", "Study session finished. Tap Resume to start your break"))
        } else {
            pomoPhase = 1
            pomoSession++
            pomoEndsAt = now + STUDY_MS
            if (!quiet) say(MsgKind.DONE,
                if (pomoAutoNext) L("انتهت الراحة. جلسة دراسة جديدة $studyMin دقيقة", "Break over. New {1}-minute study session", studyMin)
                else L("انتهت الراحة. اضغط «متابعة» لبدء الجلسة", "Break over. Tap Resume to start the session"))
        }
        pomoLeftMs = pomoEndsAt - now
        focusFrom = now
        // بدون البدء التلقائي: تنتظر المرحلة الجديدة كاملةً ضغطة «متابعة»
        if (!skipped && !pomoAutoNext) pomoPaused = true
        if (!quiet) {
            pomoCollapsed = false
            StudyTimer.phaseEnded(appContext, studyDone)
        }
        pomoChanged()
    }

    /** يشغّل العدّ التنازلي من الوقت المتبقي الحالي (أو من وقت الانتهاء المضبوط إن keepEnd). */
    private fun runPomodoro(keepEnd: Boolean = false, restored: Boolean = false) {
        if (!keepEnd) pomoEndsAt = System.currentTimeMillis() + pomoLeftMs
        pomoJob?.cancel()
        if (!restored) focusFrom = System.currentTimeMillis()
        pomoJob = scope.launch {
            var ticks = 0
            while (isActive && pomoPhase != 0 && !pomoPaused) {
                delay(1000)
                val now = System.currentTimeMillis()
                // أثناء جلسة الدراسة: يُحسب وقت التركيز (داخل التطبيق وخارجه) ضمن وقت الدراسة
                if (pomoPhase == 1) noteInteraction()
                if (++ticks % 30 == 0) countFocus(now)
                pomoLeftMs = (pomoEndsAt - now).coerceAtLeast(0L)
                // حلقة ويدجت المؤقت تتقدّم كل دقيقة (الأرقام تعدّ وحدها كل ثانية)
                if (ticks % 60 == 0) Widgets.refresh(appContext, Widgets.Group.TIMER)
                catchUpPomodoro(now)
            }
        }
    }

    fun stopPomodoro() {
        catchUpPomodoro(alert = false)
        countFocus()
        pomoPhase = 0
        pomoPaused = false
        pomoJob?.cancel()
        pomoJob = null
        pomoChanged()
    }

    /** حالة المؤقت تغيّرت: تُحفظ على الجهاز (كي لا يضيع عند تثبيت تحديث أو إغلاق النظام للتطبيق) ويُحدَّث إشعاره. */
    private fun pomoChanged() {
        savePomoState()
        StudyTimer.sync(appContext)
        Widgets.refresh(appContext, Widgets.Group.TIMER)
    }

    private fun savePomoState() {
        if (!::prefs.isInitialized) return
        prefs.edit()
            .putInt("pt_phase", pomoPhase)
            .putBoolean("pt_paused", pomoPaused)
            .putLong("pt_end", pomoEndsAt)
            .putLong("pt_left", pomoLeftMs)
            .putLong("pt_from", focusFrom)
            .putInt("pt_session", pomoSession)
            .putString("pt_subject", pomoSubject)
            .putInt("pt_break", pomoBreakNow)
            .apply()
    }

    /**
     * يستعيد المؤقت بعد أن أُغلق التطبيق (تحديث، أو إغلاق النظام له): يكمل من حيث كان،
     * والمراحل التي انتهت أثناء الإغلاق تُتجاوز إلى المرحلة الصحيحة الآن، لا جلسة جديدة من الصفر.
     * الجلسة التي كانت تعمل عند الإغلاق تُحسب كاملة؛ وما بعدها لا يُحسب لأن تنبيهه لم يصل إلى المستخدم.
     */
    private fun restorePomoState() {
        val phase = prefs.getInt("pt_phase", 0)
        if (phase == 0) return
        pomoPhase = phase
        pomoPaused = prefs.getBoolean("pt_paused", false)
        pomoSession = prefs.getInt("pt_session", 1).coerceAtLeast(1)
        pomoSubject = prefs.getString("pt_subject", "") ?: ""
        pomoBreakNow = prefs.getInt("pt_break", breakMin)
        pomoEndsAt = prefs.getLong("pt_end", 0L)
        pomoLeftMs = prefs.getLong("pt_left", 0L)
        if (pomoPaused) {
            pomoChanged()
            return
        }
        val now = System.currentTimeMillis()
        focusFrom = prefs.getLong("pt_from", now).let { if (it == 0L || it > now) now else it }
        val endedAt = pomoEndsAt
        val studyEnded = pomoPhase == 1 && endedAt <= now
        if (studyEnded) {
            countFocus(endedAt)
            val k = "pomo|" + dayOfMs(endedAt - 1)
            stats[k] = (stats[k] ?: 0L) + 1L
            saveStats()
        }
        // أيقظ التنبيهُ التطبيقَ عند نهاية المرحلة: يصل إشعارها الآن
        val fresh = endedAt <= now && now - endedAt < ALERT_LATE_MS
        var guard = 0
        while (pomoEndsAt <= now && guard++ < 500) {
            if (pomoPhase == 1) {
                pomoPhase = 2
                pomoBreakNow = nextBreakMin()
                pomoEndsAt += pomoBreakNow * 60_000L
            } else {
                pomoPhase = 1
                pomoSession++
                pomoEndsAt += STUDY_MS
            }
            if (!pomoAutoNext) {
                // بلا بدء تلقائي: المرحلة الجديدة تنتظر «متابعة» كاملة
                pomoPaused = true
                pomoLeftMs = (if (pomoPhase == 2) pomoBreakNow * 60_000L else STUDY_MS)
                if (fresh) StudyTimer.phaseEnded(appContext, studyEnded)
                pomoChanged()
                return
            }
        }
        pomoLeftMs = (pomoEndsAt - now).coerceAtLeast(0L)
        if (endedAt <= now) focusFrom = now
        runPomodoro(keepEnd = true, restored = true)
        if (fresh) StudyTimer.phaseEnded(appContext, studyEnded)
        pomoChanged()
    }

    private const val ALERT_LATE_MS = 15 * 60_000L

    // ---------- ألوان التمييز كتصنيفات ----------

    private val defaultLabels get() = mapOf(
        0xFFFFEB3B.toInt() to L("تعريف", "Definition"),
        0xFF69F0AE.toInt() to L("دواء", "Drug"),
        0xFFFF80AB.toInt() to L("ملاحظة امتحان", "Exam note"),
        0xFF40C4FF.toInt() to L("مفهوم", "Concept"),
        0xFFFFAB40.toInt() to L("مهم", "Important")
    )
    private val colorLabels = mutableStateMapOf<Int, String>()

    /** تجميع الملخص حسب لون التمييز (كل لون قسم بعنوان تصنيفه). */
    var summaryByColor by mutableStateOf(false)
        private set

    fun labelOf(c: Color): String {
        val k = c.toArgb()
        return colorLabels[k] ?: defaultLabels[k] ?: L("لون آخر", "Other color")
    }

    fun setLabel(c: Color, label: String) {
        colorLabels[c.toArgb()] = label
        prefs.edit().putString(
            "color_labels",
            org.json.JSONObject().apply { colorLabels.forEach { (k, v) -> put(k.toString(), v) } }.toString()
        ).apply()
    }

    fun toggleSummaryByColor() {
        summaryByColor = !summaryByColor
        prefs.edit().putBoolean("sum_by_color", summaryByColor).apply()
    }

    /** تحويل رسم القلم إلى أشكال مرتبة (خط، سهم، مستطيل، مثلث، دائرة). */
    // ---------- إيماءات القلم والأصابع ----------

    /** نقرتان على القلم (أو زره) تبدّلان بين الممحاة وآخر قلم مستخدم. */
    var penDoubleTapEnabled by mutableStateOf(true)
        private set

    // ---------- أقلامي المفضلة ----------

    class PenPreset(val tool: Tool, val color: Int, val size: Int)

    val presets = mutableStateListOf<PenPreset>()

    /** شريط الأقلام المفضلة مفتوح تحت شريط القلم (تفتحه النجمة). */
    var favPensOpen by mutableStateOf(false)

    private fun savePresets() {
        val a = org.json.JSONArray()
        presets.forEach { a.put(org.json.JSONObject().put("t", it.tool.name).put("c", it.color).put("s", it.size)) }
        prefs.edit().putString("pen_presets", a.toString()).apply()
    }

    /** يحفظ الأداة الحالية بلونها وحجمها كقلم مفضل. */
    fun addPreset() {
        val t = tool
        if (!(t.isPen() || t == Tool.HIGHLIGHTER)) return
        val p = PenPreset(t, colorFor(t).toArgb(), sizeFor(t))
        if (presets.any { it.tool == p.tool && it.color == p.color && it.size == p.size }) {
            say(MsgKind.TIP, L("هذا القلم محفوظ من قبل", "This pen is already saved"))
            return
        }
        if (presets.size >= 12) {
            say(MsgKind.ERROR, L("المفضلة ممتلئة (12 قلمًا). اضغط مطولًا على قلم لحذفه أولًا", "Favorites are full (12 pens). Long-press a pen to remove it first"))
            return
        }
        presets.add(p)
        savePresets()
        say(MsgKind.TIP, L("حُفظ في أقلامي المفضلة (اضغط مطولًا لحذفه)", "Saved to favorite pens (long-press to remove)"))
    }

    fun applyPreset(p: PenPreset) {
        selectTool(p.tool)
        setColor(Color(p.color))
        setSize(p.size)
    }

    fun removePreset(p: PenPreset) {
        presets.remove(p)
        savePresets()
    }

    // ---------- القراءة الليلية ----------

    /** عكس ألوان الصفحات (خلفية داكنة ونص فاتح) مع الحفاظ على ألوان الكتابة والتمييز. */
    var nightPages by mutableStateOf(false)
        private set

    fun toggleNightPages() {
        nightPages = !nightPages
        prefs.edit().putBoolean("night_pages", nightPages).apply()
    }

    // ---------- مواعيد الامتحانات ----------

    /** موعد امتحان كل مادة (epochDay). */
    val examDates = mutableStateMapOf<String, Long>()
    /** ساعة الامتحان بدقائق اليوم، لمن حُددت له ساعة. */
    val examTimes = mutableStateMapOf<String, Int>()
    /** في الموضوع: الموعد نفسه بدل ما بقي عليه (لكل المواضيع معًا). */
    var examShowDate by mutableStateOf(false)
        private set

    fun chooseExamShowDate(on: Boolean) {
        examShowDate = on
        prefs.edit().putBoolean("exam_show_date", on).apply()
    }

    internal fun saveExamDates() {
        val o = org.json.JSONObject()
        examDates.forEach { (k, v) -> o.put(k, v) }
        val t = org.json.JSONObject()
        examTimes.forEach { (k, v) -> if (k in examDates) t.put(k, v) }
        prefs.edit().putString("exam_dates", o.toString()).putString("exam_times", t.toString()).apply()
        Reminders.schedule(appContext)
        Widgets.refresh(appContext, Widgets.Group.EXAM)
    }

    /** [minute]: ساعة الامتحان بدقائق اليوم، أو null بلا ساعة. */
    fun setExamDate(folder: String, epochDay: Long?, minute: Int? = null) {
        if (epochDay == null) examDates.remove(folder) else examDates[folder] = epochDay
        if (epochDay == null || minute == null || minute !in 0..1439) examTimes.remove(folder) else examTimes[folder] = minute
        saveExamDates()
    }

    /** ما بقي على امتحان المادة، أو null إن لم يُحدد أو مضى يومه. */
    fun examLeft(folder: String): ExamLeft? {
        val s = subjectOf(folder)
        val d = examDates[s] ?: return null
        return examLeft(d, examTimes[s], ExamClock.now)
    }

    /** الصفحات التي لم تصلها بعد في مستندات المادة. */
    fun pagesLeft(folder: String): Int =
        library.filter { inFolder(it.folder, folder) }.sumOf { e -> (e.pageCount - (e.lastPage + 1)).coerceAtLeast(0) }

    // ---------- التذكير اليومي ----------

    var reminderOn by mutableStateOf(false)
        private set
    var reminderMinute by mutableStateOf(20 * 60)
        private set

    fun setReminder(on: Boolean, minuteOfDay: Int = reminderMinute) {
        reminderOn = on
        reminderMinute = minuteOfDay.coerceIn(0, 24 * 60 - 1)
        prefs.edit().putBoolean("reminder_on", reminderOn).putInt("reminder_min", reminderMinute).apply()
        Reminders.schedule(appContext)
    }

    // ---------- قفل المستندات ----------

    /** مستندات فُتح قفلها في هذه الجلسة (تُقفل من جديد عند إعادة تشغيل التطبيق). */
    val unlocked = mutableStateListOf<String>()

    /** مستند ينتظر إدخال الرمز أو البصمة قبل فتحه. */
    var unlockRequest by mutableStateOf<String?>(null)

    /** ما يحدث بعد التحقق: 0 فتح المستند، 1 إلغاء قفله، 2 تغيير الرمز (unlockRequest = ""). */
    var unlockPurpose by mutableStateOf(0)

    /** تغيير الرمز يحتاج الرمز الحالي أولًا. */
    fun requestPinChange() {
        unlockPurpose = 2
        unlockRequest = ""
    }

    /** طلب تعيين رمز جديد (ثم قفل هذا المستند). */
    var setPinFor by mutableStateOf<String?>(null)

    fun hasPin(): Boolean = prefs.getString("lock_pin", null) != null

    private fun hashPin(pin: String): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        return md.digest(("mynotes:" + pin).toByteArray()).joinToString("") { "%02x".format(it) }
    }

    fun setPin(pin: String) {
        prefs.edit().putString("lock_pin", hashPin(pin)).apply()
    }

    fun checkPin(pin: String): Boolean = prefs.getString("lock_pin", null) == hashPin(pin)

    fun toggleLock(id: String) {
        val e = library.firstOrNull { it.id == id } ?: return
        // القفل من مزايا Premium، أما فك القفل فمتاح دائمًا. فحص مستقل إضافي داخل الخاصية
        if (!e.locked && (!Premium.require(PremiumFeature.LOCK) || !Premium.confirm())) return
        if (!e.locked && !hasPin()) {
            setPinFor = id
            return
        }
        // إلغاء القفل يحتاج الرمز أو البصمة إن لم يُفتح المستند في هذه الجلسة
        if (e.locked && id !in unlocked && hasPin()) {
            unlockPurpose = 1
            unlockRequest = id
            return
        }
        updateEntry(id) { it.copy(locked = !it.locked) }
        unlocked.remove(id)
        if (!e.locked) LastPage.drop(id)
        // قُفل الآن: يُغلق تبويبه، ويحتاج الرمز أو البصمة في الفتح التالي
        if (!e.locked) closeTab(id)
        saveLibrary()
        say(MsgKind.DONE, if (e.locked) L("أُلغي قفل المستند", "Document unlocked") else L("قُفل المستند: يحتاج الرمز أو البصمة لفتحه", "Document locked: needs your PIN or fingerprint to open"))
    }

    /** خرج المستخدم من التطبيق: تُقفل المستندات المقفلة من جديد وتُغلق تبويباتها. */
    fun relockAll() {
        if (unlocked.isEmpty()) return
        val ids = unlocked.toList()
        unlocked.clear()
        ids.filter { id -> library.any { it.id == id && it.locked } }.forEach { closeTab(it) }
    }

    /** بعد التحقق: يُفتح المستند المطلوب. */
    fun unlockGranted() {
        val id = unlockRequest ?: return
        val purpose = unlockPurpose
        unlockRequest = null
        unlockPurpose = 0
        when (purpose) {
            2 -> setPinFor = ""
            1 -> {
                if (id !in unlocked) unlocked.add(id)
                toggleLock(id)
            }
            else -> {
                if (id !in unlocked) unlocked.add(id)
                openDocument(id)
            }
        }
    }

    /** فتح آخر مستند (من أداة الشاشة الرئيسية). */
    fun openLast() {
        scope.launch {
            while (!libraryLoaded) kotlinx.coroutines.delay(50)
            library.filter { !it.locked }.maxByOrNull { it.lastOpened }?.let { openDocument(it.id) }
        }
    }

    /** طلب من ويدجت ينتظر شاشته: "import" أو "map" أو "review" (في المكتبة)، أو "card" (فوق المستند). */
    var widgetRequest by mutableStateOf<String?>(null)

    /** ضغطة في ويدجت الشاشة الرئيسية. */
    fun widgetAction(action: String, doc: String?) {
        scope.launch {
            while (!libraryLoaded) kotlinx.coroutines.delay(50)
            val last = library.filter { !it.locked }.maxByOrNull { it.lastOpened }
            when (action) {
                "doc" -> if (doc != null && library.any { it.id == doc }) openDocument(doc) else activate(null)
                "last" -> if (last != null) openDocument(last.id)
                "note" -> {
                    if (last == null) { activate(null); return@launch }
                    openDocument(last.id)
                    readOnly = false
                    lassoActive = false
                    PenPrefs.shapeActive = false
                    PenPrefs.textActive = false
                    TapeTool.active = false
                    PenPrefs.stickyActive = true
                    say(MsgKind.TIP, L("اختر لونًا ثم انقر على الصفحة لتضع الملاحظة", "Pick a color and tap the page to place the note"))
                }
                "card" -> {
                    if (last != null) openDocument(last.id)
                    widgetRequest = "card"
                }
                "timer" -> if (pomoPhase == 0) startPomodoro()
                "import", "map", "review" -> {
                    activate(null)
                    widgetRequest = action
                }
                else -> {}
            }
        }
    }

    /** لغة الواجهة. */
    fun setLanguage(code: String) {
        I18n.use(appContext, code)
        prefs.edit().putString("lang", I18n.lang).apply()
    }

    fun togglePenDoubleTap() {
        penDoubleTapEnabled = !penDoubleTapEnabled
        prefs.edit().putBoolean("pen_dtap", penDoubleTapEnabled).apply()
    }

    /** نقرة بإصبعين للتراجع، وبثلاثة للإعادة. */
    var fingerUndo by mutableStateOf(true)
        private set

    fun toggleFingerUndo() {
        fingerUndo = !fingerUndo
        prefs.edit().putBoolean("finger_undo", fingerUndo).apply()
    }

    /** رمز المفتاح الذي يرسله القلم عند النقر المزدوج (يتعلّمه التطبيق إن لم يكن معروفًا). */
    var penKeyCode by mutableStateOf(-1)
        private set
    var penKeyLearning by mutableStateOf(false)
        private set
    private var learnJob: Job? = null

    /** يبدأ تعلّم إشارة القلم لمدة 20 ثانية فقط، حتى لا يُلتقط مفتاح لوحة مفاتيح لاحقًا بالخطأ. */
    fun learnPenKey(on: Boolean) {
        learnJob?.cancel()
        penKeyLearning = on
        if (on) learnJob = scope.launch {
            delay(20_000)
            if (penKeyLearning) {
                penKeyLearning = false
                say(MsgKind.ERROR, L("لم تصل إشارة من القلم، أُلغي التعليم", "No signal from the pen; teaching cancelled"))
            }
        }
    }

    private var lastPenToggleAt = 0L

    fun penDoubleTap() {
        if (!penDoubleTapEnabled || activeId == null) return
        val now = System.currentTimeMillis()
        if (now - lastPenToggleAt < 600L) return
        lastPenToggleAt = now
        if (tool == Tool.ERASER) selectTool(lastWriting) else selectTool(Tool.ERASER)
    }

    /**
     * مفاتيح القلم: أزرار القلم في أندرويد 14 (308..311)، و718 الذي يرسله قلم هواوي M-Pencil
     * عند النقر المزدوج (يصل مرتين لكل نقرة مزدوجة، فنعدّهما نقرة واحدة).
     */
    private val stylusKeys = setOf(308, 309, 310, 311, 718)

    /** يعالج مفتاحًا من القلم؛ true = استُهلك. */
    fun handlePenKey(code: Int, down: Boolean, repeat: Int): Boolean {
        if (penKeyLearning && down && code != android.view.KeyEvent.KEYCODE_BACK &&
            code != android.view.KeyEvent.KEYCODE_HOME
        ) {
            learnPenKey(false)
            penKeyCode = code
            prefs.edit().putInt("pen_key", code).apply()
            say(MsgKind.DONE, L("تم: نقرتا القلم تبدّلان الآن بين الممحاة وآخر قلم", "Done: double-tapping the pen now switches between the eraser and your last pen"))
            return true
        }
        if (code in stylusKeys || (penKeyCode >= 0 && code == penKeyCode)) {
            if (down && repeat == 0) penDoubleTap()
            return activeId != null && penDoubleTapEnabled
        }
        return false
    }

    // ---------- الإعدادات: شكل شريط الأدوات والأدوات الظاهرة ----------

    /** نافذة الإعدادات (تُفتح من المكتبة أو من داخل المستند). */
    /** صفحة إحصاءات الدراسة مفتوحة فوق المكتبة. */
    var statsOpen by mutableStateOf(false)
    var settingsOpen by mutableStateOf(false)

    var toolbarStyle by mutableStateOf(ToolbarStyle.PEN_BAR)
        private set

    fun updateToolbarStyle(st: ToolbarStyle) {
        toolbarStyle = st
        prefs.edit().putString("toolbar_style", st.name).apply()
    }

    /** شريط الأقلام الثاني مفتوح (في نمط «شريط الأقلام»). */
    var penBarOpen by mutableStateOf(false)
    /** شريط الإدراج الثاني (الصورة … المشاركة) مفتوح. */
    var insertBarOpen by mutableStateOf(false)

    /** الأدوات الاختيارية المخفية من شريط الأدوات (الأدوات الأساسية لا تُخفى). */
    val hiddenTools = mutableStateListOf<String>()

    fun toolVisible(id: String): Boolean = id !in hiddenTools

    /** الأدوات المخفية في الشريط الافتراضي (تظهر بقية الأدوات). */
    // الشريط الافتراضي: الأدوات الأساسية فقط (تحديد، أقلام، ممحاة، نص، صورة، ملاحظة، ليزر، تسجيل، بحث، إضافة صفحة، حفظ، تراجع)،
    // وبقية الأدوات تُضاف من «تخصيص شريط الأدوات»
    val DEFAULT_HIDDEN_TOOLS = listOf(
        "zoomwin", "ocr", "zoom", "night", "nav", "bookmark", "timer", "link", "split", "fit", "focus", "readtimer"
    )

    fun resetToolbar() {
        hiddenTools.clear()
        hiddenTools.addAll(DEFAULT_HIDDEN_TOOLS)
        prefs.edit().putString("hidden_tools", hiddenTools.joinToString(",")).apply()
    }

    fun setToolVisible(id: String, visible: Boolean) {
        if (visible) hiddenTools.remove(id) else if (id !in hiddenTools) hiddenTools.add(id)
        prefs.edit().putString("hidden_tools", hiddenTools.joinToString(",")).apply()
    }

    var shapeSnap by mutableStateOf(true)
        private set

    fun toggleShapeSnap() {
        shapeSnap = !shapeSnap
        prefs.edit().putBoolean("shape_snap", shapeSnap).apply()
    }

    var laserMode by mutableStateOf(LaserMode.DOT)
        private set

    var eraserMode by mutableStateOf(EraserMode.STROKE)
        private set

    fun updateEraserMode(m: EraserMode) {
        eraserMode = m
        prefs.edit().putString("eraser_mode", m.name).apply()
    }

    fun updateLaserMode(m: LaserMode) {
        laserMode = m
        prefs.edit().putString("laser_mode", m.name).apply()
    }

    /** يختار الأداة، ويذكّر مرة واحدة فقط بأن النقرة الثانية تفتح إعداداتها. */
    fun selectToolWithHint(t: Tool) {
        selectTool(t)
        if (!prefs.getBoolean("tool_hint_shown", false)) {
            prefs.edit().putBoolean("tool_hint_shown", true).apply()
            say(MsgKind.TIP, L("اضغط على الأداة مرة ثانية لفتح إعداداتها: النوع واللون والحجم", "Tap the tool again to open its settings: type, color and size"))
        }
    }

    fun setColor(c: Color) {
        if (tool != Tool.ERASER) colorOf[tool] = c
    }

    fun setSize(i: Int) {
        sizeOf[tool] = i.coerceIn(0, Sizes.COUNT - 1)
    }

    fun addCustomColor(c: Color) {
        customColors.remove(c)
        customColors.add(0, c)
        while (customColors.size > 10) customColors.removeAt(customColors.lastIndex)
        prefs.edit()
            .putString("custom_colors", customColors.joinToString(",") { it.toArgb().toString() })
            .apply()
    }

    // ---------- التهيئة ----------

    fun initialize(context: Context) {
        if (initialized) return
        initialized = true
        val app = context.applicationContext
        appContext = app
        repo = LibraryRepository(app)
        AudioNotes.init(app)
        PenPrefs.init(app)
        PenInput.init(app)
        UiPrefs.init(app)
        CardDeck.init(app)
        FontStore.init(app)
        StickerStore.init(app)
        StickerArt.init(app)
        PhotoLibrary.init(app)
        PolicyNotice.init(app)
        AutoFont.init(app)
        TextPrefs.init(app)
        try {
            com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(app)
            PdfTextLayer.clearTemp()
        } catch (t: Throwable) {
        }
        prefs = app.getSharedPreferences("mynotes_session", Context.MODE_PRIVATE)

        (prefs.getString("custom_colors", "") ?: "")
            .split(",")
            .mapNotNull { it.toIntOrNull() }
            .forEach { customColors.add(Color(it)) }
        highlightSnap = prefs.getBoolean("hl_snap", false)
        highlightToSummary = prefs.getBoolean("hl_summary", true)
        shapeSnap = prefs.getBoolean("shape_snap", true)
        penDoubleTapEnabled = prefs.getBoolean("pen_dtap", true)
        fingerUndo = prefs.getBoolean("finger_undo", true)
        penKeyCode = prefs.getInt("pen_key", -1)
        I18n.load(app, prefs)
        TranslatePrefs.init(prefs)
        studyMin = prefs.getInt("pomo_study", 25)
        breakMin = prefs.getInt("pomo_break", 5)
        loadPomoOptions()
        try { restorePomoState() } catch (t: Throwable) {}
        nightPages = prefs.getBoolean("night_pages", false)
        reminderOn = prefs.getBoolean("reminder_on", false)
        reminderMinute = prefs.getInt("reminder_min", 20 * 60)
        try {
            val a = org.json.JSONArray(prefs.getString("pen_presets", "[]") ?: "[]")
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                presets.add(PenPreset(Tool.valueOf(o.getString("t")), o.getInt("c"), o.getInt("s")))
            }
        } catch (e: Throwable) {
        }
        try {
            val o = org.json.JSONObject(prefs.getString("exam_dates", "{}") ?: "{}")
            for (k in o.keys()) examDates[k] = o.getLong(k)
            val t = org.json.JSONObject(prefs.getString("exam_times", "{}") ?: "{}")
            for (k in t.keys()) if (k in examDates) examTimes[k] = t.getInt(k)
        } catch (e: Throwable) {
        }
        examShowDate = prefs.getBoolean("exam_show_date", false)
        eraserMode = try {
            EraserMode.valueOf(prefs.getString("eraser_mode", "STROKE") ?: "STROKE")
        } catch (e: Throwable) {
            EraserMode.STROKE
        }
        toolbarStyle = try {
            ToolbarStyle.valueOf(prefs.getString("toolbar_style", "PEN_BAR") ?: "PEN_BAR")
        } catch (e: Throwable) {
            ToolbarStyle.PEN_BAR
        }
        hiddenTools.clear()
        // أول تشغيل: الشريط الافتراضي، ثم يضيف المستخدم ما يريد من الإعدادات
        // ترقية مرة واحدة إلى الشريط الافتراضي الجديد
        if (prefs.getInt("toolbar_v", 1) < 2) {
            prefs.edit().putString("hidden_tools", DEFAULT_HIDDEN_TOOLS.joinToString(",")).putInt("toolbar_v", 2).apply()
        }
        val savedHidden = prefs.getString("hidden_tools", null)
        (savedHidden?.split(",")?.filter { it.isNotBlank() } ?: DEFAULT_HIDDEN_TOOLS).forEach { hiddenTools.add(it) }
        summaryByColor = prefs.getBoolean("sum_by_color", false)
        try {
            val o = org.json.JSONObject(prefs.getString("color_labels", "{}") ?: "{}")
            for (k in o.keys()) k.toIntOrNull()?.let { colorLabels[it] = o.getString(k) }
        } catch (e: Throwable) {
        }
        goalMinutes = prefs.getInt("goal_min", 60)
        accountEmail = prefs.getString("acct_email", null)
        accountName = prefs.getString("acct_name", null)
        loginSeen = prefs.getBoolean("login_seen", false)
        AppTour.load(prefs)
        try {
            val arr = org.json.JSONArray(prefs.getString("folders", "[]") ?: "[]")
            for (i in 0 until arr.length()) folders.add(arr.getString(i))
            val sec = org.json.JSONArray(prefs.getString("sections", "[]") ?: "[]")
            for (i in 0 until sec.length()) sections.add(sec.getString(i))
            val fc = org.json.JSONObject(prefs.getString("folder_colors", "{}") ?: "{}")
            for (k in fc.keys()) FolderColor.of(fc.optString(k)).let { if (it != FolderColor.BLUE) folderColors[k] = it }
            val ex = org.json.JSONArray(prefs.getString("expanded_subjects", "[]") ?: "[]")
            for (i in 0 until ex.length()) expandedSubjects.add(ex.getString(i))
        } catch (e: Throwable) {
        }
        ThemeState.theme = try {
            AppTheme.valueOf(prefs.getString("theme", "NAVY") ?: "NAVY")
        } catch (e: Throwable) {
            AppTheme.NAVY
        }
        themeFollowsSystem = prefs.getBoolean("theme_system", false)
        laserMode = try {
            LaserMode.valueOf(prefs.getString("laser_mode", "DOT") ?: "DOT")
        } catch (e: Throwable) {
            LaserMode.DOT
        }
        summaryTidy = prefs.getBoolean("sum_tidy", true)
        resumeLast = prefs.getBoolean("resume_last", true)
        openAsTabs = prefs.getBoolean("open_as_tabs", true)

        scope.launch {
            val list = withContext(Dispatchers.IO) { repo.loadIndex().toMutableList().also { purgeInterruptedDeletes(it) } }
            library.clear()
            library.addAll(list)
            // مواد موجودة في المستندات ولم تُسجَّل بعد
            list.map { subjectOf(it.folder) }.filter { it.isNotEmpty() && it !in folders }.distinct().forEach { folders.add(it) }
            list.map { it.folder }.filter { '/' in it }.distinct().forEach { ensurePath(it) }
            // دمج بالجمع: لا يضيع وقت سُجّل قبل انتهاء التحميل
            withContext(Dispatchers.IO) { repo.loadStats() }.forEach { (k, v) -> stats[k] = (stats[k] ?: 0L) + v }
            val spans = withContext(Dispatchers.IO) { repo.loadPeriods() }
            periods.addAll(0, spans)
            joinPeriods()
            statsLoaded = true
            if (statsDirty) { statsDirty = false; saveStats() }
            // «المتابعة من حيث توقفت»: إن أُطفئ يبدأ التطبيق من المكتبة
            val ids = if (!resumeLast) emptyList() else (prefs.getString("open", "") ?: "").split(",").filter { it.isNotBlank() }
            val active = prefs.getString("active", null)
            // بلا تبويبات: المستند الظاهر وحده. وتبويبات كثيرة: كل واحد يُحمَّل حين يُضغط
            ids.filter { openAsTabs || it == active }.forEach { id ->
                // المستندات المقفلة لا تُفتح تلقائيًا بعد إعادة تشغيل التطبيق
                library.firstOrNull { it.id == id && !it.locked }?.let { openSession(it, activate = false, restoring = true, parked = ids.size > OPEN_ASK) }
            }
            activeId = active?.takeIf { a -> tabs.any { it.id == a } }
            libraryLoaded = true
            // الويدجيز على الشاشة تُعاد بأحدث البيانات (وتُصلَح أي ويدجت رُسمت مكان أخرى في نسخة سابقة)
            Widgets.refreshAll(appContext)
        }
    }

    // ---------- التبويبات ----------

    fun openDocument(id: String) {
        val e0 = library.firstOrNull { it.id == id }
        if (e0 != null && e0.locked && id !in unlocked) {
            unlockPurpose = 0
            unlockRequest = id
            return
        }
        if (tabs.any { it.id == id }) {
            activate(id)
            return
        }
        val entry = library.firstOrNull { it.id == id } ?: return
        // «فتح المستندات في تبويبات» مطفأ: المستند الجديد يحل محل المفتوح
        if (!openAsTabs) tabs.map { it.id }.forEach { closeTab(it) }
        openSession(entry, activate = true)
        updateEntry(id) { it.copy(lastOpened = System.currentTimeMillis()) }
        saveLibrary()
    }

    /** تبويب مستعاد عند تشغيل التطبيق ينتظر حتى يظهر المستند المفتوح أمام المستخدم، فلا يزاحمه. */
    private fun mustWait(s: DocSession): Boolean {
        if (!libraryLoaded) return true
        val now = tabs.firstOrNull { it.id == activeId } ?: return false
        return now !== s && s.id != splitId && now.status is SessionStatus.Loading
    }

    /**
     * «فتح المحدد»: تبويب لكل مستند بترتيبه، والأول ظاهر. البقية تُحمَّل حين يُضغط تبويبها، والمفتوح من قبل لا يتكرر.
     * المقفلة تبقى مغلقة مع رسالة، والمستند الوحيد يُفتح كضغطة عليه.
     */
    fun openMany(ids: List<String>) {
        if (ids.size == 1) { openDocument(ids[0]); return }
        val free = ids.filter { !isLockedNow(it) }
        val left = ids.size - free.size
        if (free.isNotEmpty()) {
            if (free.size > 1 && !openAsTabs) toggleOpenAsTabs()
            if (free.size == 1) openDocument(free[0])
            else {
                free.forEach { id -> if (tabs.none { it.id == id }) library.firstOrNull { it.id == id }?.let { openSession(it, activate = false, parked = true) } }
                activate(free[0])
            }
        }
        if (left > 0) say(
            if (free.isEmpty()) MsgKind.ERROR else MsgKind.TIP,
            if (free.isEmpty()) L("المستندات المحددة مقفلة، افتح كلًا منها وحده", "These documents are locked. Open them one at a time")
            else L("بقي $left مقفلًا دون فتح", "{1} locked {1|document was|documents were} left out", left)
        )
    }

    private fun openSession(entry: DocEntry, activate: Boolean, restoring: Boolean = false, parked: Boolean = false) {
        val s = DocSession(entry)
        s.parked = parked
        tabs.add(s)
        if (activate) activeId = entry.id
        scope.launch {
            if (parked) {
                androidx.compose.runtime.snapshotFlow { activeId == s.id || splitId == s.id || s !in tabs }.first { it }
                s.parked = false
            }
            if (restoring) while (mustWait(s)) delay(30)
            if (s !in tabs) return@launch
            s.load(repo.file(entry), repo)
            if (s.status is SessionStatus.Ready) {
                s.applyPending()
                BackgroundReader.wake()
            }
        }
        saveSession()
    }

    // ---------- عرض مستندين جنبًا إلى جنب ----------

    /** المستند الظاهر في النصف الثاني من الشاشة؛ null = بدون تقسيم. */
    var splitId by mutableStateOf<String?>(null)
        private set
    /** نسبة عرض المستند الأول (0.25..0.75). */
    var splitFrac by mutableStateOf(0.5f)

    /** آخر مستند لمسه المستخدم من المستندين المعروضين معًا: أزرار الشريط المشترك تعمل عليه. */
    private var splitFocus by mutableStateOf<String?>(null)
    /** المستندان ظاهران الآن معًا (وضع التركيز يعرض الأول وحده). */
    val splitShown: Boolean get() = splitId != null && !focusMode
    val focusedId: String? get() = splitFocus?.takeIf { it == splitId && splitShown } ?: activeId

    /** لمسة على مستند منهما. درج الصور والملصقات المفتوح ينتقل معه فلا يُغلق. */
    fun focusSplit(id: String) {
        if (splitId == null || id == focusedId || (id != splitId && id != activeId)) return
        val old = tabs.firstOrNull { it.id == focusedId }
        val new = tabs.firstOrNull { it.id == id } ?: return
        if (old != null) {
            new.trayAnchors.putAll(old.trayAnchors)
            new.trayMode = old.trayMode
            old.trayMode = null
        }
        splitFocus = id
    }

    fun openSplit(id: String) {
        if (!Premium.confirm()) return
        val entry = library.firstOrNull { it.id == id } ?: return
        if (entry.locked && id !in unlocked) {
            say(MsgKind.ERROR, L("افتح قفل المستند أولًا", "Unlock the document first"))
            return
        }
        if (id == activeId) return
        if (tabs.none { it.id == id }) openSession(entry, activate = false)
        splitId = id
        splitFocus = null
        closeHidden()
        updateEntry(id) { it.copy(lastOpened = System.currentTimeMillis()) }
    }

    fun closeSplit() {
        splitId = null
        closeHidden()
    }

    /** بلا تبويبات لا طريق إلى مستند غير ظاهر إلا المكتبة: يُحفظ ويُغلق، ويبقى المستند [keep]. */
    private fun closeHidden(keep: String? = activeId) {
        if (openAsTabs) return
        tabs.map { it.id }.filter { it != keep && it != splitId }.forEach { closeTab(it) }
    }

    /** إعدادات المستندات. */
    var resumeLast by mutableStateOf(true)
        private set
    var openAsTabs by mutableStateOf(true)
        private set
    fun toggleResumeLast() { resumeLast = !resumeLast; prefs.edit().putBoolean("resume_last", resumeLast).apply() }
    fun toggleOpenAsTabs() {
        openAsTabs = !openAsTabs
        prefs.edit().putBoolean("open_as_tabs", openAsTabs).apply()
        closeHidden()
    }
    /** شريط التبويبات ظاهر (في غير وضع التركيز). */
    val tabStrip: Boolean get() = openAsTabs && tabs.isNotEmpty()

    /** المستند الذي اكتمل ظهوره (بعد زوال غطاء الانتقال)، ومتى ضُغط تبويبه. */
    var shownTab by mutableStateOf<String?>(null)
    private var activatedAt = 0L
    private var switchSave: Job? = null

    /** ضغطة على التبويب المفتوح تفتح قائمته، إلا إن كانت تكرارًا للضغطة التي فتحته أو لم يكتمل ظهوره. */
    fun tabTapOpensMenu(id: String, now: Long = System.currentTimeMillis()): Boolean =
        activeId == id && shownTab == id && now - activatedAt > TAB_MENU_AFTER_MS

    /** ما أجّله التنقل بين التبويبات يُكتب الآن (الخروج من التطبيق). */
    fun flushSwitch() {
        val j = switchSave ?: return
        j.cancel()
        switchSave = null
        saveLibrary()
        saveSession()
    }

    /** الحفظ بعد أن يتوقف التنقل: كل ضغطة تؤجله. */
    private fun saveSwitchSoon() {
        switchSave?.cancel()
        switchSave = scope.launch {
            delay(SWITCH_SAVE_MS)
            switchSave = null
            tabs.forEach { if (it.id != activeId && it.id != splitId) it.releaseText() }
            saveLibrary()
            saveSession()
        }
    }

    private const val SWITCH_SAVE_MS = 800L
    private const val TAB_MENU_AFTER_MS = 700L

    fun activate(id: String?) {
        if (id != null && tabs.none { it.id == id }) return
        if (id == null || id == splitId) splitId = null
        recordPage(activeId)
        // المستند الذي كنت تقرؤه للتو، والذي تنتقل إليه، يصيران «آخر ما فُتح» (أعلى «الأحدث»)
        val now = System.currentTimeMillis()
        val keep = id ?: activeId
        activeId?.let { old -> updateEntry(old) { it.copy(lastOpened = now) } }
        if (id != null) updateEntry(id) { it.copy(lastOpened = now + 1) }
        if (activeId != id) activatedAt = now
        activeId = id
        noteInteraction()
        closeHidden(keep)
        saveSwitchSoon()
    }

    /** يحرّك تبويبًا إلى موضع جديد (السحب في شريط التبويبات). الحفظ عند انتهاء السحب. */
    fun moveTab(from: Int, to: Int) {
        if (from !in tabs.indices || to !in tabs.indices || from == to) return
        val t = tabs.removeAt(from)
        tabs.add(to, t)
    }

    fun commitTabOrder() = saveSession()

    /** يغلق كل التبويبات عدا هذا. */
    fun closeOtherTabs(id: String) {
        tabs.map { it.id }.filter { it != id }.forEach { closeTab(it) }
        activate(id)
        flushSwitch()
    }

    /** مستند مقفل لم يُفتح قفله الآن. */
    fun isLockedNow(id: String): Boolean = id !in unlocked && library.any { it.id == id && it.locked }

    fun closeTab(id: String) {
        val idx = tabs.indexOfFirst { it.id == id }
        if (idx < 0) return
        val s = tabs[idx]
        // يُحفظ كل شيء في آخر هذه الدالة
        switchSave?.cancel()
        switchSave = null
        recordPage(id)
        tabs.removeAt(idx)
        TabPictures.drop(s)
        s.dispose()
        if (splitId == id) splitId = null
        if (activeId == id) {
            activeId = tabs.getOrNull(minOf(idx, tabs.lastIndex))?.id
        }
        saveLibrary()
        saveSession()
    }

    private fun recordPage(id: String?) {
        if (id == null) return
        val s = tabs.firstOrNull { it.id == id } ?: return
        if (s.status !is SessionStatus.Ready) return
        val page = s.listState.firstVisibleItemIndex
        updateEntry(id) { it.copy(lastPage = page) }
    }

    fun flush() {
        switchSave?.cancel()
        switchSave = null
        tabs.forEach { it.flushPersist() }
        tabs.forEach { if (it.id == activeId || it.id == splitId) LastPage.save(it) }
        tabs.forEach { recordPage(it.id) }
        saveLibrary()
        if (stats.isNotEmpty()) saveStats()
        saveSession()
    }

    // ---------- البحث في نص كل المكتبة ----------

    class LibraryHit(val docId: String, val docName: String, val page: Int, val snippet: String)

    /** يبحث في النص المقروء لكل المستندات (طبقة النص أو القراءة الضوئية المحفوظة). */
    suspend fun searchLibrary(query: String): List<LibraryHit> = withContext(Dispatchers.IO) {
        val tokens = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return@withContext emptyList()
        val out = ArrayList<LibraryHit>()
        for (e in library.toList()) {
            if (e.locked && e.id !in unlocked) continue
            val pages = repo.loadOcrAll(e.id)
            for (page in pages.keys.sorted()) {
                val words = pages[page]?.words ?: continue
                var i = 0
                var perPage = 0
                while (i + tokens.size <= words.size && perPage < 3) {
                    val ok = tokens.indices.all { j -> words[i + j].text.lowercase().contains(tokens[j]) }
                    if (ok) {
                        val a = (i - 6).coerceAtLeast(0)
                        val z = (i + tokens.size + 10).coerceAtMost(words.size)
                        val snippet = (if (a > 0) "… " else "") + words.subList(a, z).joinToString(" ") { it.text } +
                            (if (z < words.size) " …" else "")
                        out.add(LibraryHit(e.id, e.name, page, snippet))
                        perPage++
                        i += tokens.size
                    } else {
                        i++
                    }
                }
                if (out.size >= 300) return@withContext out
            }
        }
        out
    }

    /** يفتح مستندًا ويبحث فيه عن النص وينتقل إلى الصفحة. */
    /** الرجوع من آخر رابط تبعته (المستند والصفحة). */
    var linkBack by mutableStateOf<Pair<String, Int>?>(null)

    /** يتبع رابطًا: يفتح المستند على الصفحة، ويحفظ مكانك للرجوع. */
    fun followLink(from: DocSession, docId: String, page: Int) {
        if (library.none { it.id == docId }) {
            say(MsgKind.ERROR, L("المستند المرتبط لم يعد موجودًا", "The linked document no longer exists"))
            return
        }
        linkBack = from.id to from.listState.firstVisibleItemIndex
        openPage(docId, page)
    }

    /** يفتح مستندًا على صفحة محددة. */
    fun openPage(id: String, page: Int) {
        openDocument(id)
        val s = tabs.firstOrNull { it.id == id } ?: return
        if (s.status is SessionStatus.Ready) {
            scope.launch { s.listState.scrollToItem(page.coerceIn(0, maxOf(0, (s.pdf?.count ?: 1) - 1))) }
        } else {
            s.pendingJump = page
        }
    }

    fun openAt(id: String, page: Int, query: String) {
        openDocument(id)
        val s = tabs.firstOrNull { it.id == id } ?: return
        s.pendingQuery = query
        s.pendingPage = page
        if (s.status is SessionStatus.Ready) s.applyPending()
    }

    // ---------- ملخص المادة كاملة ----------

    /** يجمع ملخصات كل مستندات المادة في ملف PDF واحد، قسم لكل مستند. */
    fun exportFolderSummary(context: Context, folder: String, uri: Uri) {
        if (exporting != null) return
        val docs = library.filter { inFolder(it.folder, folder) }
        if (docs.isEmpty()) return
        // الملخص يُقرأ من الملفات المحفوظة: ما لم يُحفظ بعد من المستندات المفتوحة يُكتب أولًا
        tabs.forEach { it.flushPersist() }
        exporting = L("جارٍ حفظ ملخص الموضوع…", "Saving topic summary…")
        scope.launch {
            try {
                val pages = withContext(Dispatchers.IO) {
                    val sections = docs.mapNotNull { e ->
                        val data = repo.loadDocData(e.id)
                        val marks = MarkMerge.readingOrder(data.marks.values).filter { it.inSummary }
                        val blocks = Summary.display(marks, summaryTidy, data.edits, null, summaryByColor) { labelOf(it) }
                        if (blocks.isEmpty()) null else Exporter.Section(e.name, e.id, blocks)
                    }
                    if (sections.isEmpty()) 0
                    else Exporter.exportSummarySections(context.applicationContext, L("ملخص موضوع: $folder", "Topic summary: {1}", folder), sections, uri)
                }
                say(MsgKind.ERROR, if (pages == 0) L("لا توجد ملخصات في مستندات هذا الموضوع", "No summaries in this topic’s documents") else L("تم حفظ ملخص الموضوع ($pages صفحة)", "Topic summary saved ({1} pages)", pages))
            } catch (t: Throwable) {
                say(MsgKind.ERROR, L("تعذر حفظ ملخص الموضوع", "Could not save the topic summary"))
            } finally {
                exporting = null
            }
        }
    }

    // ---------- عداد وقت القراءة ----------

    /** آخر لمسة أو حركة قلم في التطبيق؛ يتوقف العداد إن لم يتفاعل المستخدم 5 دقائق. */
    @Volatile
    var lastInteractionAt: Long = 0L

    private var clockJob: Job? = null
    private const val IDLE_MS = 5L * 60L * 1000L
    private const val TICK_MS = 15_000L

    fun noteInteraction() {
        lastInteractionAt = System.currentTimeMillis()
    }

    /** يُستدعى من MainActivity عند ظهور التطبيق واختفائه. يحسب الوقت للمستند المفتوح فقط. */
    fun setVisible(visible: Boolean) {
        BackgroundReader.visible = visible
        clockJob?.cancel()
        clockJob = null
        if (!visible) return
        noteInteraction()
        clockJob = scope.launch {
            var last = System.currentTimeMillis()
            var ticks = 0
            while (isActive) {
                delay(TICK_MS)
                val now = System.currentTimeMillis()
                val dt = (now - last).coerceIn(0L, TICK_MS * 2)
                last = now
                val id = activeId ?: continue
                if (now - lastInteractionAt > IDLE_MS) continue
                updateEntry(id) { it.copy(readMs = it.readMs + dt) }
                countReading(id, now - dt, now)
                ticks++
                if (ticks % 4 == 0) {
                    saveLibrary()
                    saveStats()
                }
            }
        }
    }

    /**
     * يضيف القراءة من [from] إلى [now] إلى إحصاءات الدراسة. أي وقت عدّه المؤقت لا يُحسب مرة ثانية:
     * لا شيء أثناء جلسة التركيز، وبعد نهايتها أو إيقافها يُحسب ما بعد آخر لحظة سجّلها المؤقت فقط.
     */
    private fun countReading(id: String, from: Long, now: Long) {
        val rest = if (pomoPhase == 1 && !pomoPaused) 0L else now - maxOf(from, focusTo)
        if (rest > 0L) addStudy(id, rest) else noteOpened(id)
    }

    fun readMsOf(id: String): Long = library.firstOrNull { it.id == id }?.readMs ?: 0L

    // ---------- قراءة النص في الخلفية للملفات المستوردة ----------

    private val ocrQueue = ArrayDeque<DocEntry>()
    private var ocrWorker: Job? = null

    /** يضع مستندًا مستوردًا في طابور القراءة الضوئية؛ يُقرأ تباعًا في الخلفية دون فتحه. */
    fun queueOcr(entry: DocEntry) {
        if (entry.isNote) return
        ocrQueue.addLast(entry)
        if (ocrWorker?.isActive == true) return
        ocrWorker = scope.launch {
            while (ocrQueue.isNotEmpty()) {
                val e = ocrQueue.removeFirst()
                if (library.none { it.id == e.id }) continue
                BackgroundReader.awaitIdle()
                if (tabs.any { it.id == e.id } || library.none { it.id == e.id }) continue
                val s = DocSession(e)
                try {
                    s.load(repo.file(e), repo)
                    // تتوقف إن فتح المستخدم المستند، فيكملها هو من حيث وصلت
                    if (s.status is SessionStatus.Ready) BackgroundReader.readImported(s) { tabs.any { it.id == e.id } || library.none { it.id == e.id } }
                } finally {
                    s.dispose()
                }
            }
        }
    }

    // ---------- الصور ----------

    /** index: ترتيب الصورة بين عدة صور مختارة معًا (تُزاح قليلًا حتى لا تتطابق). width: عرضها نسبةً للصفحة. */
    /**
     * يضيف صورة إلى الصفحة. at = وسط الصورة بوحدات عرض الصفحة (مكان الإسقاط أو وسط الجزء الظاهر)؛
     * null = أعلى الصفحة كما كان.
     */
    fun insertImage(
        s: DocSession, uri: Uri, page: Int, index: Int = 0, width: Float = 0.45f, quiet: Boolean = false,
        at: androidx.compose.ui.geometry.Offset? = null,
        /** بعد إضافة الصورة إلى الصفحة (أو فشلها). */
        onDone: (() -> Unit)? = null
    ) {
        scope.launch {
            try {
                val res = withContext(Dispatchers.IO) { repo.importImage(s.id, uri) }
                val shift = (index % 8) * 0.035f
                val aspect = if (res.second > 0f) res.second else 1f
                val pageH = 1f / (s.pdf?.ratio(page) ?: 0.707f)
                val h = width / aspect
                val x = if (at != null) at.x - width / 2f + shift else (1f - width) / 2f + shift
                val y = if (at != null) at.y - h / 2f + shift else 0.15f + shift
                s.addImage(
                    ImageItem(
                        id = UUID.randomUUID().toString(),
                        file = res.first,
                        page = page,
                        x = x.coerceIn(0f, (1f - width).coerceAtLeast(0f)),
                        y = y.coerceIn(0f, (pageH - h).coerceAtLeast(0f)),
                        w = width,
                        aspect = res.second
                    )
                )
                s.activePage = page
                if (!quiet) say(MsgKind.TIP, L("أُضيفت الصورة. اسحبها لتحريكها، ومن زواياها لتكبيرها، ومن المقبض تحتها لتدويرها", "Image added. Drag to move, corners to resize, the round handle to turn"))
            } catch (t: Throwable) {
                say(MsgKind.ERROR, L("تعذر إضافة الصورة", "Could not add the image"))
            } finally {
                onDone?.invoke()
            }
        }
    }

    /** نسخة من صورة في مستند إلى صفحة في مستند آخر، وسطها عند [at]. الأصل يبقى مكانه. */
    fun copyImage(s: DocSession, fromDoc: String, item: ImageItem, page: Int, at: androidx.compose.ui.geometry.Offset, onDone: () -> Unit) {
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val dst = repo.imageFile(s.id, item.file)
                    if (!dst.exists()) { dst.parentFile?.mkdirs(); repo.imageFile(fromDoc, item.file).copyTo(dst) }
                }
                val pageH = 1f / (s.pdf?.ratio(page) ?: 0.707f)
                val h = item.w / item.aspect
                s.addImage(item.copy(
                    id = UUID.randomUUID().toString(), page = page,
                    x = (at.x - item.w / 2f).coerceIn(0f, (1f - item.w).coerceAtLeast(0f)),
                    y = (at.y - h / 2f).coerceIn(0f, (pageH - h).coerceAtLeast(0f))
                ))
            } catch (t: Throwable) {
                say(MsgKind.ERROR, L("تعذر إضافة الصورة", "Could not add the image"))
            } finally {
                onDone()
            }
        }
    }

    // ---------- مربعات النص ----------

    /** ينشئ مربع نص جديدًا في أعلى الصفحة بلون القلم الحالي، أو يعدّل نص مربع موجود. */
    fun saveTextBox(s: DocSession, req: TextDialogReq, text: String) {
        val clean = text.trimEnd()
        val existing = s.textBox(req.boxId)
        if (existing != null) {
            if (clean.isBlank()) {
                s.deleteTextBox(existing.id)
            } else {
                s.beginEdit()
                s.updateTextBox(existing.id) { it.copy(text = clean) }
                s.endEdit()
            }
            return
        }
        if (clean.isBlank()) return
        if (req.sticky) {
            s.addTextBox(
                TextBox(
                    id = UUID.randomUUID().toString(), page = req.page,
                    x = 0.82f, y = 0.08f, w = 0.05f,
                    text = clean, color = Color(0xFF6B4E00), size = 0.022f, sticky = true
                )
            )
            say(MsgKind.TIP, L("أُضيفت الملاحظة اللاصقة. انقر عليها لفتحها، واسحبها لتحريكها", "Sticky note added. Tap to open it, drag to move it"))
            return
        }
        val pen = if (tool.isPen()) tool else lastPen
        s.addTextBox(
            TextBox(
                id = UUID.randomUUID().toString(),
                page = req.page,
                x = 0.12f,
                y = 0.12f,
                w = 0.6f,
                text = clean,
                color = colorFor(pen),
                size = 0.024f
            )
        )
        say(MsgKind.TIP, L("أُضيف النص. اسحبه بإصبعك لتحريكه، وانقر عليه مرة ثانية لتعديله", "Text added. Drag it with your finger to move it, tap it again to edit"))
    }

    // ---------- التصدير ----------

    /** نص حالة التصدير الجاري (null = لا يوجد تصدير). */
    var exporting by mutableStateOf<String?>(null)
        private set

    /**
     * عملية تجري في الخلفية والتطبيق يبقى قابلًا للاستخدام (مشاركة/حفظ من المكتبة، مشاركة مادة، استيراد مادة).
     * تظهر كحلقة صغيرة بجانب البحث، وبالضغط عليها قائمة الملفات.
     */
    class BgTask(val upload: Boolean, val title: String, val items: List<String>) {
        var index by mutableStateOf(0)
        var fraction by mutableStateOf(0f)
        var done by mutableStateOf(false)
        @Volatile var cancelled = false
        val overall: Float get() = if (items.isEmpty()) 0f else ((index + fraction.coerceIn(0f, 1f)) / items.size).coerceIn(0f, 1f)
        fun step(i: Int, f: Float) {
            AppController.scope.launch { index = i; fraction = f }
        }
    }
    var bgTask by mutableStateOf<BgTask?>(null)
        private set

    /** يبدأ مهمة خلفية، أو يرفض إن كانت هناك أخرى جارية. */
    fun startBg(upload: Boolean, title: String, items: List<String>): BgTask? {
        if (bgTask?.done == false) {
            say(MsgKind.ERROR, L("انتظر حتى تنتهي العملية الجارية", "Wait for the current task to finish"))
            return null
        }
        return BgTask(upload, title, items).also { bgTask = it }
    }

    fun endBg(t: BgTask) {
        t.done = true
        if (bgTask === t) bgTask = null
    }

    /** يكتب PDF المستند مع التعليقات. editable = نسخة قابلة للتعديل عند فتحها في التطبيق. يعيد true إن كان النص قابلًا للتحديد. */
    private suspend fun writeDocPdf(context: Context, s: DocSession, uri: Uri, editable: Boolean, onPage: ((Float) -> Unit)? = null): Boolean {
        val snap = Exporter.snapshotOf(s) ?: throw IllegalStateException("not ready")
        val total = snap.pages.size
        val data = if (editable) repo.docDataJson(
            DocData(s.annotations, s.images, s.marks, s.texts, s.summaryEdits, s.customCards, s.starred, s.bookmarks, s.notes, s.tapes)
        ) else null
        val imgs = if (editable) (s.images.values.flatten().map { it.file } + s.marks.values.flatten().mapNotNull { it.image?.file }).distinct().map { repo.imageFile(s.id, it) } else emptyList()
        val extras = if (editable) repo.extrasDir(s.id).listFiles()?.toList() ?: emptyList() else emptyList()
        return withContext(Dispatchers.IO) {
            val entry = library.firstOrNull { it.id == s.id }
            val partsDir = repo.partsDir(s.id)
            try {
                // أولًا: نص قابل للتحديد فوق صفحات الملف الأصلية
                Exporter.exportVector(context.applicationContext, snap, { src ->
                    when {
                        src == "main" && entry != null -> repo.file(entry)
                        src.startsWith("part:") -> File(partsDir, src.removePrefix("part:"))
                        else -> null
                    }
                }, uri, { i -> if (onPage != null) onPage((i + 1f) / total.coerceAtLeast(1)) else exporting = L("جارٍ تجهيز PDF: صفحة ${i + 1} من $total", "Preparing PDF: page {1} of {2}", i + 1, total) }, data, imgs, extras)
                true
            } catch (t: Throwable) {
                // احتياط: صفحات كصور (نسخة نهائية فقط)
                Exporter.exportAnnotated(context.applicationContext, snap, uri) { i ->
                    if (onPage != null) onPage((i + 1f) / total.coerceAtLeast(1)) else exporting = L("جارٍ تجهيز PDF كصور: صفحة ${i + 1} من $total", "Preparing PDF as images: page {1} of {2}", i + 1, total)
                }
                false
            }
        }
    }

    /** المستند مفتوحًا في تبويب، أو تحميله مؤقتًا (من المكتبة) ثم إغلاقه. */
    private suspend fun <T> withDocSession(id: String, block: suspend (DocSession) -> T): T? {
        tabs.firstOrNull { it.id == id && it.status is SessionStatus.Ready }?.let {
            it.awaitLoaded()
            return block(it)
        }
        val entry = library.firstOrNull { it.id == id } ?: return null
        val s = DocSession(entry)
        s.load(repo.file(entry), repo)
        return try {
            if (s.status is SessionStatus.Ready) {
                s.awaitLoaded()
                block(s)
            } else null
        } finally {
            s.dispose()
        }
    }

    private fun shareTarget(name: String): File {
        val dir = File(appContext.cacheDir, "share").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val safe = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(80).ifBlank { "document" }
        return File(dir, "$safe.pdf")
    }

    private fun launchShare(context: Context, f: File) {
        val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", f)
        val send = android.content.Intent(android.content.Intent.ACTION_SEND)
            .setType("application/pdf")
            .putExtra(android.content.Intent.EXTRA_STREAM, uri)
            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = android.content.Intent.createChooser(send, L("مشاركة عبر", "Share via"))
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }

    /**
     * مشاركة المستند (تلغرام، واتساب…) أو حفظه على الجهاز.
     * saveUri = null للمشاركة. editable = نسخة قابلة للتعديل عند فتحها في التطبيق.
     */
    fun shareOrSaveDoc(context: Context, docId: String, editable: Boolean, saveUri: Uri?, background: Boolean = false) {
        // من المكتبة: في الخلفية مع الحلقة الصغيرة بجانب البحث
        if (background) return shareOrSaveDocs(context, listOf(docId), editable, null, saveUri)
        if (exporting != null) return
        val name = library.firstOrNull { it.id == docId }?.name ?: "document"
        exporting = L("جارٍ تجهيز PDF…", "Preparing PDF…")
        scope.launch {
            try {
                val file = if (saveUri == null) shareTarget(name + if (editable) "" else L(" - نهائي", " - final")) else null
                val target = saveUri ?: Uri.fromFile(file)
                val selectable = withDocSession(docId) { s -> writeDocPdf(context, s, target, editable) }
                    ?: throw IllegalStateException("not ready")
                if (file != null) launchShare(context, file)
                else say(MsgKind.DONE, 
                    when {
                        editable && selectable -> L("حُفظت نسخة قابلة للتعديل: افتحها في التطبيق لتعديل الكتابة", "Editable copy saved: open it in the app to edit the writing")
                        selectable -> L("حُفظت نسخة نهائية مع التعليقات", "Final copy saved with annotations")
                        else -> L("حُفظ المستند كصور (نسخة نهائية)", "Document saved as images (final copy)")
                    }
                )
                if (editable && !selectable) say(MsgKind.ERROR, L("تعذر عمل نسخة قابلة للتعديل لهذا الملف، فحُفظت نسخة نهائية", "Couldn’t make an editable copy of this file; a final copy was made"))
            } catch (t: Throwable) {
                say(MsgKind.ERROR, L("تعذر تجهيز ملف PDF", "Could not prepare the PDF"))
            } finally {
                exporting = null
            }
        }
    }

    /** يكتب مستندًا واحدًا بصيغة PDF قابلة للتعديل في [f]. */
    internal suspend fun docPdf(context: Context, id: String, f: File, onPage: (Float) -> Unit) {
        withDocSession(id) { s -> writeDocPdf(context, s, Uri.fromFile(f), true, onPage) } ?: throw IllegalStateException("not ready")
    }

    /** مشاركة الملخصات أو حفظها (saveUri = null للمشاركة). */
    fun shareOrSaveSummary(context: Context, docId: String, saveUri: Uri?) {
        if (exporting != null) return
        val name = library.firstOrNull { it.id == docId }?.name ?: "document"
        exporting = L("جارٍ تجهيز الملخصات…", "Preparing summaries…")
        scope.launch {
            try {
                val file = if (saveUri == null) shareTarget(L("ملخص ", "Summary ") + name) else null
                val target = saveUri ?: Uri.fromFile(file)
                val pages = withDocSession(docId) { s ->
                    val blocks = Summary.display(s.allMarks(), summaryTidy, s.summaryEdits, null, summaryByColor) { labelOf(it) }
                    val title = s.title
                    withContext(Dispatchers.IO) { Exporter.exportSummary(context.applicationContext, title, docId, blocks, target) }
                } ?: throw IllegalStateException("not ready")
                if (file != null) launchShare(context, file)
                else say(MsgKind.DONE, L("تم حفظ الملخصات ($pages صفحة)", "Summaries saved ({1} pages)", pages))
            } catch (t: Throwable) {
                say(MsgKind.ERROR, L("تعذر تجهيز الملخصات", "Could not prepare the summaries"))
            } finally {
                exporting = null
            }
        }
    }

    /**
     * مشاركة عدة مستندات معًا (ملف PDF لكل مستند) أو حفظها في مجلد يختاره المستخدم.
     * folderUri = null للمشاركة. المستندات المقفلة تُتخطى.
     */
    fun shareOrSaveDocs(context: Context, ids: List<String>, editable: Boolean, folderUri: Uri?, saveUri: Uri? = null) {
        val entries = ids.mapNotNull { id -> library.firstOrNull { it.id == id } }
        val open = entries.filter { !it.locked || it.id in unlocked }
        val skipped = entries.size - open.size
        if (open.isEmpty()) {
            say(MsgKind.ERROR, L("افتح قفل المستندات أولًا", "Unlock the documents first"))
            return
        }
        val task = startBg(
            true,
            if (folderUri != null || saveUri != null) L("حفظ ${open.size} ملفات", "Saving {1} files", open.size) else L("مشاركة ${open.size} ملفات", "Sharing {1} files", open.size),
            open.map { it.name }
        ) ?: return
        scope.launch {
            val resolver = context.contentResolver
            val done = ArrayList<File>()
            var saved = 0
            var failed = 0
            try {
                val dir = if (folderUri == null && saveUri == null) {
                    File(appContext.cacheDir, "share").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
                } else null
                val parent = folderUri?.let {
                    android.provider.DocumentsContract.buildDocumentUriUsingTree(it, android.provider.DocumentsContract.getTreeDocumentId(it))
                }
                val used = HashSet<String>()
                for ((i, e) in open.withIndex()) {
                    if (task.cancelled) break
                    task.index = i
                    task.fraction = 0f
                    // أسماء غير مكررة داخل المجموعة نفسها
                    val base = (e.name + if (editable) "" else L(" - نهائي", " - final"))
                        .replace(Regex("[\\\\/:*?\"<>|]"), "_").take(80).ifBlank { "document" }
                    var name = base
                    var n = 2
                    while (!used.add(name.lowercase())) name = "$base ($n)".also { n++ }
                    try {
                        val target: Uri = when {
                            saveUri != null -> saveUri
                            dir != null -> Uri.fromFile(File(dir, "$name.pdf"))
                            else -> withContext(Dispatchers.IO) {
                                android.provider.DocumentsContract.createDocument(resolver, parent!!, "application/pdf", "$name.pdf")
                            } ?: throw IllegalStateException("create failed")
                        }
                        withDocSession(e.id) { s -> writeDocPdf(context, s, target, editable) { f -> task.step(i, f) } } ?: throw IllegalStateException("not ready")
                        if (dir != null) done.add(File(dir, "$name.pdf")) else saved++
                        task.index = i + 1
                        task.fraction = 0f
                    } catch (c: kotlinx.coroutines.CancellationException) {
                        throw c
                    } catch (t: Throwable) {
                        failed++
                    }
                }
                if (task.cancelled) {
                    say(MsgKind.TIP, L("أُلغيت العملية", "Cancelled"))
                } else if (dir != null) {
                    if (done.isNotEmpty()) launchShareMany(context, done)
                } else if (saved > 0) {
                    say(
                        MsgKind.DONE,
                        if (saveUri != null) L("حُفظ الملف", "File saved")
                        else L("حُفظت $saved ملفات في المجلد الذي اخترته", "Saved {1} files to the folder you chose", saved)
                    )
                }
                if (failed > 0) say(MsgKind.ERROR, L("تعذر تجهيز $failed من الملفات", "Could not prepare {1} of the files", failed))
                if (skipped > 0) say(MsgKind.ERROR, L("تُخطي $skipped مستند مقفل", "Skipped {1} locked document(s)", skipped))
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (t: Throwable) {
                say(MsgKind.ERROR, L("تعذر تجهيز الملفات", "Could not prepare the files"))
            } finally {
                endBg(task)
            }
        }
    }

    private fun launchShareMany(context: Context, files: List<File>) {
        if (files.size == 1) return launchShare(context, files[0])
        val uris = ArrayList<Uri>(files.map { androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", it) })
        val send = android.content.Intent(android.content.Intent.ACTION_SEND_MULTIPLE)
            .setType("application/pdf")
            .putParcelableArrayListExtra(android.content.Intent.EXTRA_STREAM, uris)
            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = android.content.Intent.createChooser(send, L("مشاركة عبر", "Share via"))
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }

    fun exportDocument(context: Context, s: DocSession, uri: Uri) = shareOrSaveDoc(context, s.id, false, uri)

    fun exportSummary(context: Context, s: DocSession, uri: Uri) = shareOrSaveSummary(context, s.id, uri)

    // ---------- الصفحات والملاحظات ----------

    fun createNote(name: String, choice: PaperChoice, cover: CoverSpec = CoverSpec()) {
        if (!Premium.canAdd()) return
        scope.launch {
            try {
                val (pw, ph) = choice.points()
                val own = withContext(Dispatchers.IO) { cover.copy(stickers = StickerSet.own(cover.stickers, copyOwn = true)) }
                val e = withContext(Dispatchers.IO) { repo.createNote(name, choice.kind, choice.color, pw, ph) }
                    .withCover(own).copy(paper = Templates.encode(choice))
                library.add(0, e)
                saveLibrary()
                openDocument(e.id)
            } catch (t: Throwable) {
                say(MsgKind.ERROR, L("تعذر إنشاء الملاحظة", "Could not create the note"))
            }
        }
    }

    /** خريطة ذهنية جديدة بلا ملف (تُحفظ كمستند في المكتبة، ويمكن وضعها في مادة). */
    fun createMap(name: String, folder: String) {
        if (!Premium.canAdd()) return
        scope.launch {
            try {
                val e = withContext(Dispatchers.IO) { repo.createNote(name, "plain", 0xFFFFFFFF.toInt()) }
                    .copy(isMap = true, isNote = false, folder = folder)
                library.add(0, e)
                saveLibrary()
                openDocument(e.id)
            } catch (t: Throwable) {
                say(MsgKind.ERROR, L("تعذر إنشاء الخريطة", "Could not create the map"))
            }
        }
    }

    fun onPagesChanged(id: String, count: Int) {
        updateEntry(id) { it.copy(pageCount = count) }
        saveLibrary()
    }

    /** يضيف صفحة فارغة كاملة بعد الصفحة رقم after (من 0). */
    fun addBlankPage(s: DocSession, after: Int, template: String, color: Int, pageRatio: Float? = null) {
        val doc = s.pdf ?: return
        val base = after.coerceIn(0, maxOf(0, doc.count - 1))
        val ratio = pageRatio ?: doc.ratio(base)
        s.insertPages(after, listOf(PageRef(Templates.src(template, color), 0, ratio)))
        scope.launch { s.listState.scrollToItem((after + 1).coerceAtLeast(0)) }
        say(MsgKind.DONE, L("أُضيفت صفحة جديدة (${doc.count} صفحة الآن)", "New page added ({1} pages now)", doc.count))
    }

    /** يضيف كل صفحات ملف PDF آخر إلى هذا المستند بعد الصفحة رقم after. */
    fun addPdfPages(s: DocSession, uri: Uri, after: Int) {
        val doc = s.pdf ?: return
        scope.launch {
            try {
                val refs = withContext(Dispatchers.IO) {
                    val part = repo.importPart(s.id, uri)
                    doc.addSource("part:" + part.first, File(repo.partsDir(s.id), part.first))
                }
                s.insertPages(after, refs)
                s.listState.scrollToItem((after + 1).coerceAtLeast(0))
                say(MsgKind.DONE, L("أُضيفت ${refs.size} صفحة من الملف (${doc.count} صفحة الآن)", "Added {1} pages from the file ({2} pages now)", refs.size, doc.count))
            } catch (t: Throwable) {
                say(MsgKind.ERROR, L("تعذر إضافة الملف. تأكد أنه PDF سليم.", "Could not add the file. Make sure it is a valid PDF."))
            }
        }
    }

    // ---------- المكتبة ----------

    private fun updateEntry(id: String, transform: (DocEntry) -> DocEntry) {
        val i = library.indexOfFirst { it.id == id }
        if (i < 0) return
        library[i] = transform(library[i])
    }

    internal fun saveLibrary() {
        if (!libraryLoaded) return
        // المحذوف بانتظار التراجع يبقى في الفهرس المحفوظ (يُحذف عند التشغيل التالي إن أُغلق التطبيق)
        val snap = library.toList() + pendingDocs.toList()
        scope.launch {
            repo.saveIndex(snap)
            Widgets.refresh(appContext, Widgets.Group.LIBRARY)
        }
    }

    private fun saveSession() {
        if (!libraryLoaded && tabs.isEmpty()) return
        prefs.edit()
            .putString("open", tabs.joinToString(",") { it.id })
            .putString("active", activeId)
            .apply()
    }

    /** اسم الملف كما يظهر للمستخدم (بلا الامتداد). */
    fun displayNameOf(u: Uri): String = try {
        appContext.contentResolver.query(u, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (t: Throwable) { null }?.substringBeforeLast('.') ?: L("مستند", "Document")

    /** folder: مادة المستندات المستوردة (null = بلا تغيير، أي بلا مادة). */
    fun importDocuments(uris: List<Uri>, folder: String? = null, covers: List<CoverSpec?> = emptyList()) {
        if (uris.isEmpty()) return
        // الخطة المجانية: نستورد ما يتسع له الحد ونعرض نافذة الحد للباقي
        val allowed = if (Premium.active) uris.size else minOf(uris.size, Premium.freeSlots())
        if (allowed < uris.size) Premium.limitOpen = true
        if (allowed == 0) return
        val uris = uris.take(allowed)
        scope.launch {
            importing = true
            importCancel = false
            var ok = 0
            var failed = 0
            val added = ArrayList<DocEntry>()
            for ((i, u) in uris.withIndex()) {
                if (importCancel) break
                val name = displayNameOf(u)
                importProgress = ImportProgress(name, 0f, L("بدء الإضافة…", "Starting…"), i, uris.size)
                try {
                    val e = withContext(Dispatchers.IO) {
                        repo.importFile(u, { f, ph ->
                            scope.launch { importProgress = ImportProgress(name, f, ph, i, uris.size) }
                        }, { importCancel })
                    }
                    val covered = withContext(Dispatchers.IO) { withChosenCover(e, covers.getOrNull(i)) }
                    val placed = if (folder != null) covered.copy(folder = folder) else covered
                    library.add(0, placed)
                    added.add(placed)
                    ok++
                } catch (t: Throwable) {
                    if (!importCancel) failed++
                }
            }
            importProgress = null
            saveLibrary()
            importing = false
            if (importCancel && ok == 0) {
                say(MsgKind.TIP, L("أُلغيت إضافة الملف", "Adding the file was cancelled"))
                return@launch
            }
            val msg = when {
                failed == 0 && ok == 1 -> L("تم استيراد المستند، وتبدأ قراءة نصه تلقائيًا", "Document imported; its text is read automatically")
                failed == 0 -> L("تم استيراد $ok مستندات، وتبدأ قراءة نصوصها تلقائيًا", "Imported {1} documents; their text is read automatically", ok)
                ok == 0 -> L("تعذر الاستيراد. تأكد أن الملف PDF سليم.", "Import failed. Make sure the file is a valid PDF.")
                else -> L("تم استيراد $ok وتعذر استيراد $failed", "Imported {1}, failed to import {2}", ok, failed)
            }
            say(MsgKind.DONE, msg)
            added.forEach { queueOcr(it) }
        }
    }

    /** يجمع عدة ملفات PDF في مستند واحد بالترتيب المعطى، ثم يفتحه. */
    fun importMerged(uris: List<Uri>, name: String, folder: String, cover: CoverSpec? = null) {
        if (uris.isEmpty()) return
        if (!Premium.canAdd()) return
        scope.launch {
            importing = true
            importCancel = false
            val names = withContext(Dispatchers.IO) { uris.map { displayNameOf(it) } }
            importProgress = ImportProgress(names[0], 0f, L("بدء الإضافة…", "Starting…"), 0, uris.size)
            try {
                val (e, pages, failed) = withContext(Dispatchers.IO) {
                    repo.importMerged(uris, name, folder, { i, f, ph ->
                        scope.launch { importProgress = ImportProgress(names[i], f, ph, i, uris.size) }
                    }, { importCancel })
                }
                repo.savePages(e.id, pages)
                val covered = withContext(Dispatchers.IO) { withChosenCover(e, cover) }
                library.add(0, covered)
                saveLibrary()
                openDocument(e.id)
                val joined = uris.size - failed
                say(
                    MsgKind.DONE,
                    if (failed == 0) L("جُمعت الملفات في مستند واحد (${pages.size} صفحة)", "Combined the files into one document ({1} pages)", pages.size)
                    else L("جُمعت الملفات (${pages.size} صفحة)، وتعذرت إضافة $failed من ${uris.size}", "Combined {1} files ({2} pages); {3} could not be added", joined, pages.size, failed)
                )
            } catch (t: Throwable) {
                if (importCancel) say(MsgKind.TIP, L("أُلغيت إضافة الملفات", "Adding the files was cancelled"))
                else say(MsgKind.ERROR, L("تعذر الاستيراد. تأكد أن الملفات PDF سليمة.", "Import failed. Make sure the files are valid PDFs."))
            } finally {
                importing = false
                importProgress = null
            }
        }
    }

    /**
     * غلاف اختير في نافذة الاستيراد: «الصفحة الأولى» تُرسم من الملف بعد استيراده،
     * والصورة تُنسخ لكل مستند. خارج الخيط الرئيسي.
     */
    private fun withChosenCover(e: DocEntry, chosen: CoverSpec?): DocEntry {
        if (chosen == null) return e
        val spec = chosen.copy(stickers = StickerSet.own(chosen.stickers, copyOwn = true))
        return try {
            when {
                spec.kind == Covers.KIND_PAGE -> {
                    val img = CoverImages.renderPage(repo.file(e), spec.page.coerceIn(0, kotlin.math.max(0, e.pageCount - 1)))?.let { CoverImages.save(it) }
                    if (img == null) e else e.withCover(spec.copy(image = img))
                }
                spec.kind == Covers.KIND_IMAGE -> CoverImages.copy(spec.image)?.let { e.withCover(spec.copy(image = it)) } ?: e
                else -> e.withCover(spec)
            }
        } catch (t: Throwable) {
            e
        }
    }

    /**
     * استيراد مختلط من نافذة المراجعة: ملفات PDF وعروض PowerPoint معًا. العروض تُحوَّل أولًا إلى PDF،
     * ثم تُجمع الملفات في مستند واحد (merged) أو يُستورد كل ملف وحده، مع غلاف كل ملف (covers بالترتيب).
     */
    fun importBatch(uris: List<Uri>, merged: Boolean, name: String, folder: String, covers: List<CoverSpec?>) {
        if (uris.isEmpty()) return
        val chosen = covers.filterNotNull().filter { it.kind == Covers.KIND_IMAGE }.map { it.image }.distinct()
        scope.launch {
            try {
                while (!libraryLoaded) kotlinx.coroutines.delay(50)
                if (merged && !Premium.canAdd()) return@launch
                val allowed = if (merged || Premium.active) uris.size else minOf(uris.size, Premium.freeSlots())
                if (allowed == 0) { Premium.limitOpen = true; return@launch }
                val list = uris.take(allowed)
                val conv = toPdfUris(list)
                if (importCancel) { say(MsgKind.TIP, L("أُلغيت إضافة الملفات", "Adding the files was cancelled")); return@launch }
                val ok = list.indices.filter { conv[it] != null }
                val failedPres = list.size - ok.size
                if (ok.isEmpty()) {
                    say(MsgKind.ERROR, L("تعذر تحويل العروض إلى PDF", "Could not convert the presentations to PDF"))
                    return@launch
                }
                if (failedPres > 0) say(MsgKind.ERROR, L("تعذر تحويل $failedPres من العروض، وتُستورد البقية", "{1} presentations could not be converted; importing the rest", failedPres))
                val pdfs = ok.map { conv[it]!! }
                // ننتظر انتهاء الاستيراد لحذف الصور الأصلية المختارة (لكل مستند نسخته)
                if (merged) importMerged(pdfs, name, folder, covers.firstOrNull())
                else importDocuments(pdfs, folder, ok.map { covers.getOrNull(it) })
                kotlinx.coroutines.delay(100)
                while (importing) kotlinx.coroutines.delay(200)
            } finally {
                chosen.forEach { img -> if (library.none { it.coverImage == img }) CoverImages.delete(img) }
            }
        }
    }

    /** يحوّل عروض PowerPoint إلى ملفات PDF مؤقتة (روابط مشاركة)، ويترك ملفات PDF كما هي. null = تعذّر. */
    private suspend fun toPdfUris(uris: List<Uri>): List<Uri?> {
        if (uris.none { isPresentationUri(it) }) return uris
        val dir = withContext(Dispatchers.IO) { File(Presentations.dir(appContext), "batch").apply { deleteRecursively(); mkdirs() } }
        val out = ArrayList<Uri?>()
        for ((i, u) in uris.withIndex()) {
            if (importCancel) { out += null; continue }
            if (!isPresentationUri(u)) { out += u; continue }
            val name = rawNameOf(u) ?: "presentation.pptx"
            val pdf = try {
                val src = withContext(Dispatchers.IO) {
                    val sub = File(dir, "$i").apply { mkdirs() }
                    val f = File(sub, name.replace(Regex("[\\/:*?\"<>|]"), "-"))
                    appContext.contentResolver.openInputStream(u)!!.use { ins -> f.outputStream().use { ins.copyTo(it) } }
                    f
                }
                convertPresentation(name, src)
            } catch (t: Throwable) {
                null
            }
            out += pdf?.let { Presentations.shareUri(appContext, it) }
        }
        return out
    }

    fun isPresentationUri(u: Uri): Boolean =
        Presentations.isPresentation(runCatching { appContext.contentResolver.getType(u) }.getOrNull(), rawNameOf(u))

    /** اسم الملف كما هو (مع الامتداد). */
    fun rawNameOf(u: Uri): String? = try {
        appContext.contentResolver.query(u, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (t: Throwable) { null }

    /** ملاحظة جديدة من صور: كل صورة صفحة بالترتيب المعطى، ثم تُفتح. */
    fun createImageNote(uris: List<Uri>, name: String, folder: String) {
        if (uris.isEmpty()) return
        if (!Premium.canAdd()) return
        scope.launch {
            importing = true
            importCancel = false
            val title = L("جارٍ إنشاء الملاحظة…", "Creating the note…")
            fun step(i: Int) = ImportProgress(
                name, i.toFloat() / uris.size,
                L("الصورة ${i + 1} من ${uris.size}", "Photo {1} of {2}", i + 1, uris.size), 0, 1, title
            )
            importProgress = step(0)
            try {
                val (e, failed) = withContext(Dispatchers.IO) {
                    repo.createNoteFromImages(name, uris, folder, { i -> scope.launch { importProgress = step(i) } }, { importCancel })
                }
                library.add(0, e)
                saveLibrary()
                openDocument(e.id)
                say(
                    MsgKind.DONE,
                    if (failed == 0) L("أُنشئت الملاحظة من الصور (${e.pageCount} صفحة)", "Created the note from your photos ({1} pages)", e.pageCount)
                    else L("أُنشئت الملاحظة (${e.pageCount} صفحة)، وتعذرت قراءة $failed من ${uris.size}", "Created the note ({1} pages); {2} photos could not be read", e.pageCount, failed)
                )
            } catch (t: Throwable) {
                if (importCancel) say(MsgKind.TIP, L("أُلغي إنشاء الملاحظة", "Creating the note was cancelled"))
                else say(MsgKind.ERROR, L("تعذر إنشاء الملاحظة من الصور", "Could not create the note from the photos"))
            } finally {
                importing = false
                importProgress = null
            }
        }
    }

    /**
     * يفتح ملف PDF جاء من تطبيق آخر. إن كان في المكتبة نفس الملف (نفس الاسم والحجم) يُفتح هو،
     * وإلا يُستورد ثم يُفتح، فتبقى كتابتك محفوظة عليه في المكتبة.
     */
    /** عرض باوربوينت ينتظر التحويل إلى PDF (تعرضه نافذة التحويل). */
    var pptJob by mutableStateOf<Presentations.Job?>(null)

    fun openExternal(uri: Uri, mime: String? = null) {
        scope.launch { openExternalNow(uri, mime) }
    }

    /** يستورد عروض PowerPoint من زر الاستيراد: تُحوَّل واحدًا بعد الآخر وتُضاف إلى المكتبة. */
    fun importPresentations(uris: List<Uri>) {
        scope.launch { for (u in uris) openExternalNow(u, null) }
    }

    private suspend fun openExternalNow(uri: Uri, mime: String?) {
        // ننتظر تحميل المكتبة حتى لا يتكرر الملف
        while (!libraryLoaded) kotlinx.coroutines.delay(50)
        val info = withContext(Dispatchers.IO) {
            try {
                appContext.contentResolver.query(
                    uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE),
                    null, null, null
                )?.use { cur ->
                    if (cur.moveToFirst()) {
                        val n = cur.getString(0)
                        val sz = if (cur.isNull(1)) -1L else cur.getLong(1)
                        n to sz
                    } else null
                }
            } catch (t: Throwable) {
                null
            }
        }
        val baseName = info?.first?.substringBeforeLast('.', info.first)
        val size = info?.second ?: -1L
        val realMime = mime ?: try {
            appContext.contentResolver.getType(uri)
        } catch (t: Throwable) {
            null
        }
        // ملف مادة من التطبيق (.hamish): تلغرام وواتساب قد يرسلانه كملف عام أو zip
        val fname = info?.first.orEmpty().lowercase()
        if (fname.endsWith("." + SubjectPackage.EXT) ||
            ((realMime == null || realMime == "application/octet-stream" || realMime.contains("zip")) && !fname.endsWith(".pdf") &&
                withContext(Dispatchers.IO) { SubjectPackage.isPackage(appContext, uri) })
        ) {
            SubjectPackage.open(appContext, uri)
            return
        }
        // باوربوينت: نسخة مؤقتة تُرسل إلى أداة التحويل
        if (Presentations.isPresentation(realMime, info?.first)) {
            if (!Premium.canAdd()) return
            val name = info?.first ?: "presentation.pptx"
            try {
                val f = withContext(Dispatchers.IO) {
                    val dir = Presentations.dir(appContext)
                    dir.listFiles()?.forEach { it.delete() }
                    val out = File(dir, name.replace(Regex("[\\/:*?\"<>|]"), "-"))
                    appContext.contentResolver.openInputStream(uri)!!.use { ins -> out.outputStream().use { ins.copyTo(it) } }
                    out
                }
                // ملفات pptx الحديثة و ppt القديمة تُحوَّل داخل التطبيق مباشرة، بلا إنترنت ولا تطبيق آخر
                val pdf = if (PptxConverter.isConvertible(name) || PptConverter.isConvertible(name) || PptConverter.isPpt(f))
                    convertPresentation(name, f) else null
                if (pdf != null) {
                    openExternalNow(Presentations.shareUri(appContext, pdf), "application/pdf")
                } else if (!importCancel) {
                    // تعذّر التحويل: نعرض نافذة التحويل بتطبيق خارجي كما كان
                    pptJob = Presentations.Job(name, f, Presentations.mimeFor(name))
                }
            } catch (t: Throwable) {
                say(MsgKind.ERROR, L("تعذر قراءة ملف العرض", "Could not read the presentation"))
            }
            return
        }
        val existing = if (baseName != null && size > 0) {
            library.firstOrNull { !it.isNote && it.name == baseName && it.sizeBytes == size }
        } else null
        if (existing != null) {
            openDocument(existing.id)
            return
        }
        if (!Premium.canAdd()) return
        importing = true
        importCancel = false
        val name = displayNameOf(uri)
        importProgress = ImportProgress(name, 0f, L("بدء الإضافة…", "Starting…"), 0, 1)
        try {
            val e = withContext(Dispatchers.IO) {
                repo.importFile(uri, { f, ph -> scope.launch { importProgress = ImportProgress(name, f, ph, 0, 1) } }, { importCancel })
            }
            library.add(0, e)
            saveLibrary()
            openDocument(e.id)
            queueOcr(e)
        } catch (t: Throwable) {
            if (!importCancel) say(MsgKind.ERROR, L("تعذر فتح الملف. تأكد أنه PDF سليم.", "Could not open the file. Make sure it is a valid PDF."))
        } finally {
            importing = false
            importProgress = null
        }
    }

    /** يحوّل عرض pptx أو ppt إلى PDF بجانبه مع إظهار التقدّم. يعيد null عند الفشل أو الإلغاء. */
    private suspend fun convertPresentation(name: String, src: File): File? {
        importing = true
        importCancel = false
        val title = name.substringBeforeLast('.', name)
        importProgress = ImportProgress(title, 0f, L("تحويل الشرائح…", "Converting slides…"), 0, 1)
        val out = File(src.parentFile, title.replace(Regex("[\\/:*?\"<>|]"), "-") + ".pdf")
        return try {
            val progress: (Int, Int) -> Unit = { i, n ->
                if (importCancel) throw kotlinx.coroutines.CancellationException()
                scope.launch {
                    importProgress = ImportProgress(title, i / n.toFloat().coerceAtLeast(1f),
                        L("تحويل الشريحة ${i + 1} من $n", "Converting slide {1} of {2}", i + 1, n), 0, 1)
                }
            }
            val pages = withContext(Dispatchers.Default) {
                // نختار المحوّل حسب محتوى الملف لا امتداده (ملف ppt قد يحمل اسم pptx والعكس)
                if (PptConverter.isPpt(src)) PptConverter.convert(src, out, progress)
                else PptxConverter.convert(src, out, progress)
            }
            if (pages > 0 && out.length() > 0) out else null.also { out.delete() }
        } catch (t: Throwable) {
            out.delete()
            null
        } finally {
            importing = false
            importProgress = null
        }
    }

    /** غلاف الدفتر في المكتبة: اللون والملصق. */
    /** قالب الصفحات الجديدة في المستند. */
    fun setPaper(id: String, choice: PaperChoice) {
        updateEntry(id) { it.copy(paper = Templates.encode(choice)) }
        saveLibrary()
    }

    fun setCover(id: String, chosen: CoverSpec) {
        val prev = library.firstOrNull { it.id == id }
        // ملصق من «ملصقاتي» يُنسخ للمستند، والملصقات السابقة تُحذف صورها إن لم تعد مستعملة
        val cover = chosen.copy(stickers = StickerSet.own(chosen.stickers))
        val old = prev?.coverImage ?: ""
        // صورة الغلاف السابقة لم تعد مستعملة
        if (old.isNotEmpty() && old != cover.image && library.none { it.id != id && it.coverImage == old }) CoverImages.delete(old)
        updateEntry(id) { it.withCover(cover) }
        prev?.let { StickerSet.drop(it.stickers, library) }
        saveLibrary()
    }

    fun toggleFavorite(id: String) {
        updateEntry(id) { it.copy(favorite = !it.favorite) }
        saveLibrary()
    }

    fun rename(id: String, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        updateEntry(id) { it.copy(name = clean) }
        tabs.firstOrNull { it.id == id }?.title = clean
        saveLibrary()
    }

    fun duplicate(entry: DocEntry) {
        // المستند المفتوح قد يكون له حفظ منتظر: يُكتب أولًا حتى تشمله النسخة
        if (!Premium.canAdd()) return
        tabs.firstOrNull { it.id == entry.id }?.flushPersist()
        scope.launch {
            try {
                val copy = withContext(Dispatchers.IO) { repo.duplicate(entry, L(" (نسخة)", " (copy)")) }
                library.add(0, copy)
                saveLibrary()
                say(MsgKind.DONE, L("تم إنشاء نسخة من المستند", "Document duplicated"))
            } catch (t: Throwable) {
                say(MsgKind.ERROR, L("تعذر نسخ المستند", "Could not duplicate the document"))
            }
        }
    }

    // ---------- حذف المستندات مع التراجع ----------

    /** مستندات حُذفت من المكتبة وتنتظر انتهاء عدّاد التراجع؛ تبقى ملفاتها حتى ذلك الحين. */
    private val pendingDocs = mutableListOf<DocEntry>()

    private fun savePendingIds() {
        prefs.edit().putString("pending_delete", pendingDocs.joinToString(",") { it.id }).apply()
    }

    /** عند التشغيل: مستندات حُذفت ثم أُغلق التطبيق قبل انتهاء العدّاد تُحذف نهائيًا. */
    private fun purgeInterruptedDeletes(list: MutableList<DocEntry>) {
        val ids = (prefs.getString("pending_delete", "") ?: "").split(",").filter { it.isNotBlank() }.toSet()
        if (ids.isEmpty()) return
        val gone = list.filter { it.id in ids }
        list.removeAll { it.id in ids }
        prefs.edit().remove("pending_delete").apply()
        gone.forEach { e ->
            val keepCover = e.coverImage.isNotEmpty() && list.any { it.coverImage == e.coverImage }
            StickerSet.drop(e.stickers, list)
            runCatching { repo.delete(if (keepCover) e.copy(coverImage = "") else e) }
        }
        if (gone.isNotEmpty()) scope.launch { repo.saveIndex(list.toList()) }
    }

    /** يحذف المستندات بلا سؤال، مع لوحة «تراجع» لمدة 10 ثوانٍ قبل حذف ملفاتها نهائيًا. */
    fun deleteDocs(list: List<DocEntry>) {
        val ids = list.map { it.id }.toSet()
        val positions = library.withIndex().filter { it.value.id in ids }.map { it.index to it.value }
        if (positions.isEmpty()) return
        val removed = positions.map { it.second }
        removed.forEach { closeTab(it.id) }
        library.removeAll { it.id in ids }
        pendingDocs.addAll(removed)
        savePendingIds()
        saveLibrary()
        val n = removed.size
        UndoBar.show(
            if (n == 1) L("حُذف «${removed[0].name}»", "Deleted “{1}”", removed[0].name) else L("حُذف ${docsAr(n)}", "Deleted {1} {1|document|documents}", n),
            L("يُحذف نهائيًا عند انتهاء العدّاد", "Removed for good when the timer ends"),
            onUndo = {
                pendingDocs.removeAll { p -> p.id in ids }
                savePendingIds()
                // يرجع كل مستند إلى مكانه في المكتبة
                positions.forEach { (i, e) -> if (library.none { it.id == e.id }) library.add(i.coerceAtMost(library.size), e) }
                saveLibrary()
            },
            onCommit = {
                pendingDocs.removeAll { p -> p.id in ids }
                savePendingIds()
                removed.forEach { purge(it) }
                saveLibrary()
            }
        )
    }

    /** الحذف النهائي لملفات مستند خرج من المكتبة. */
    private fun purge(entry: DocEntry) {
        StickerSet.drop(entry.stickers, library + pendingDocs)
        val shared = entry.coverImage.isNotEmpty() && (library.any { it.coverImage == entry.coverImage } || pendingDocs.any { it.coverImage == entry.coverImage })
        val gone = if (shared) entry.copy(coverImage = "") else entry
        scope.launch { withContext(Dispatchers.IO) { repo.delete(gone) } }
    }

    fun delete(entry: DocEntry) {
        tabs.firstOrNull { it.id == entry.id }?.cancelPendingPersist()
        closeTab(entry.id)
        library.removeAll { it.id == entry.id }
        saveLibrary()
        // ملصق الصورة يُحذف إن لم يعد مستعملًا (النسخة المكررة من المستند تشاركه)
        StickerSet.drop(entry.stickers, library)
        // نسخ قديمة كانت تشارك صورة الغلاف: لا تُحذف الصورة ما دام مستند آخر يستعملها
        val gone = if (entry.coverImage.isNotEmpty() && library.any { it.coverImage == entry.coverImage }) entry.copy(coverImage = "") else entry
        scope.launch { withContext(Dispatchers.IO) { repo.delete(gone) } }
        say(MsgKind.DONE, L("تم حذف المستند", "Document deleted"))
    }
}
