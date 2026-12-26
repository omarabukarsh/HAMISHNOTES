package com.hamishnotes.app

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.flow.drop
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.ui.composed
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

// ---------------------------------------------------------------- الشاشة

@Composable
fun LibraryScreen() {
    val c = AppController

    val pickCtx = androidx.compose.ui.platform.LocalContext.current
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { all: List<Uri> ->
        // «استيراد» واحد: ملف المادة يُعرف من اسمه ويفتح نافذة استيراد المادة (وفيها الفحص)
        val (pkgs, picked) = all.partition { CardImport.nameOf(pickCtx, it, "").lowercase().endsWith("." + SubjectPackage.EXT) }
        pkgs.forEach { SubjectPackage.open(pickCtx, it) }
        // عدة ملفات (PDF وعروض PowerPoint معًا) تفتح نافذة المراجعة: مستند واحد أم كل ملف وحده، مع الأغلفة.
        // ملف واحد يُستورد مباشرة (ملف مادة وصل باسم آخر يُعرف من محتواه)؛ العرض يُحوَّل إلى PDF داخل التطبيق
        when {
            picked.size > 1 -> ComposeImport.pdfs = picked
            picked.size == 1 && c.isPresentationUri(picked[0]) -> c.importPresentations(picked)
            picked.size == 1 -> c.importDocuments(picked)
        }
    }
    val mimes = remember {
        // ملف المادة (.hamish) يصل غالبًا بنوع عام أو zip
        (DocType.values().filter { it.supported }.map { it.mime } + Presentations.mimes +
            listOf("application/octet-stream", "application/zip", "application/x-zip-compressed")).distinct().toTypedArray()
    }
    val startImport: () -> Unit = { picker.launch(mimes) }

    var renameTarget by remember { mutableStateOf<DocEntry?>(null) }
    var deleteTarget by remember { mutableStateOf<DocEntry?>(null) }
    var moveTarget by remember { mutableStateOf<DocEntry?>(null) }
    var showNewNote by remember { mutableStateOf(false) }
    var showNewMap by remember { mutableStateOf(false) }
    var showNewCard by remember { mutableStateOf(false) }
    // طلبات ويدجيز الشاشة الرئيسية: استيراد، خريطة ذهنية، مراجعة البطاقات
    androidx.compose.runtime.LaunchedEffect(c.widgetRequest) {
        when (c.widgetRequest) {
            "import" -> { c.widgetRequest = null; startImport() }
            "map" -> { c.widgetRequest = null; showNewMap = true }
            "review" -> { c.widgetRequest = null; CardDeck.openDeck = CardDeck.ALL }
        }
    }
    // تحديد أكثر من مستند (MyNotes Pro)
    var selecting by remember { mutableStateOf(false) }
    val selected = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    var moveMany by remember { mutableStateOf(false) }
    var shareMany by remember { mutableStateOf(false) }
    var deleteMany by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    // الرجوع أثناء التحديد يُنهي التحديد أولًا
    androidx.activity.compose.BackHandler(enabled = selecting) { selected.clear(); selecting = false }
    // الكيبورد الفيزيائي: المستند المختار بالأسهم (إطار أزرق)
    var cursor by remember { mutableStateOf<String?>(null) }
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()

    val query = c.libraryQuery.trim()
    val folder = c.libraryFolder
    val base = c.library.toList().filter {
        (query.isEmpty() || it.name.contains(query, ignoreCase = true)) && when {
            // «كل المستندات» مع «خارج المواد»: المستندات التي ليست في أي مادة فقط
            folder == null -> !(c.allLooseOnly && c.libraryFilter == LibraryFilter.ALL && query.isEmpty()) || it.folder.isEmpty()
            // داخل المجلد: المباشرة فقط، أو كل مستنداته مع مجلداته الفرعية (أو عند البحث)
            !c.subjectShowAll && query.isEmpty() && c.childrenOf(folder).isNotEmpty() -> it.folder == folder
            else -> inFolder(it.folder, folder)
        }
    }
    // مجلدات المجلد المفتوح (تظهر فوق المستندات)
    val openSections: List<String> =
        if (folder != null && query.isEmpty()) c.childrenOf(folder) else emptyList()
    val docs: List<DocEntry> = when (c.libraryFilter) {
        LibraryFilter.RECENT -> base.sortedByDescending { it.activityAt() }.take(24)
        LibraryFilter.ALL -> sortDocs(base, c.librarySort)
        LibraryFilter.FAVORITES -> sortDocs(base.filter { it.favorite }, c.librarySort)
    }
    // «متابعة القراءة»: آخر مستند فُتح، يظهر في «الأحدث» فقط ودون بحث
    val resume: DocEntry? =
        if (c.libraryFilter == LibraryFilter.RECENT && query.isEmpty())
            docs.firstOrNull { it.lastOpened > 0L }
        else null

    val docsNow by androidx.compose.runtime.rememberUpdatedState(docs)
    val scopeKeys = androidx.compose.runtime.rememberCoroutineScope()
    androidx.compose.runtime.DisposableEffect(Unit) {
        KeyShortcuts.library = handler@{ e ->
            val ctrl = e.isCtrlPressed || e.isMetaPressed
            if (searchOpen) {
                if (e.keyCode == android.view.KeyEvent.KEYCODE_ESCAPE) { searchOpen = false; return@handler true }
                return@handler false
            }
            if (ctrl) return@handler when (e.keyCode) {
                android.view.KeyEvent.KEYCODE_F -> { searchOpen = true; true }
                android.view.KeyEvent.KEYCODE_N -> { showNewNote = true; true }
                else -> false
            }
            val list = docsNow
            if (list.isEmpty()) return@handler false
            val idx = list.indexOfFirst { it.id == cursor }
            // عدد الأعمدة من الشبكة الظاهرة
            val cols = gridState.layoutInfo.visibleItemsInfo
                .filter { (it.key as? String) in list.map { d -> d.id } }
                .maxOfOrNull { it.column + 1 } ?: 1
            fun move(d: Int): Boolean {
                val n = if (idx < 0) 0 else (idx + d).coerceIn(0, list.lastIndex)
                cursor = list[n].id
                val key = list[n].id
                val pos = gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
                if (pos == null || pos.offset.y < 0 || pos.offset.y + pos.size.height > gridState.layoutInfo.viewportEndOffset) {
                    // المستندات آخر عناصر الشبكة
                    val all = gridState.layoutInfo.totalItemsCount
                    scopeKeys.launch { gridState.animateScrollToItem((all - list.size + n).coerceIn(0, (all - 1).coerceAtLeast(0))) }
                }
                return true
            }
            // ← و→ حسب اتجاه الشاشة: في العربية ← للتالي
            val fwd = if (I18n.english) android.view.KeyEvent.KEYCODE_DPAD_RIGHT else android.view.KeyEvent.KEYCODE_DPAD_LEFT
            val back = if (I18n.english) android.view.KeyEvent.KEYCODE_DPAD_LEFT else android.view.KeyEvent.KEYCODE_DPAD_RIGHT
            when (e.keyCode) {
                fwd -> move(1)
                back -> move(-1)
                android.view.KeyEvent.KEYCODE_DPAD_DOWN -> move(cols)
                android.view.KeyEvent.KEYCODE_DPAD_UP -> move(-cols)
                android.view.KeyEvent.KEYCODE_ENTER, android.view.KeyEvent.KEYCODE_NUMPAD_ENTER ->
                    list.firstOrNull { it.id == cursor }?.let { c.openDocument(it.id); true } ?: false
                android.view.KeyEvent.KEYCODE_DEL, android.view.KeyEvent.KEYCODE_FORWARD_DEL ->
                    list.firstOrNull { it.id == cursor }?.let { deleteTarget = it; true } ?: false
                android.view.KeyEvent.KEYCODE_ESCAPE -> if (cursor != null) { cursor = null; true } else false
                else -> false
            }
        }
        onDispose { KeyShortcuts.library = null }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Lib.bg)) {
        val wide = maxWidth >= LIBRARY_WIDE
        // الهاتف فقط (أضيق من 600dp): قائمة جانبية مخفية وخطوط أصغر؛ التابلت لا يتغير
        val phone = maxWidth < 600.dp
        // لا يتسع سطر واحد للعنوان وأزراره: إجراءات التحديد في شريط سفلي، وعنوان «المستندات» في سطر وحده
        val narrow = maxWidth < 720.dp
        val favoriteMany = {
            val list = c.library.filter { it.id in selected }
            val allFav = list.all { it.favorite }
            list.filter { it.favorite == allFav }.forEach { c.toggleFavorite(it.id) }
        }
        val duplicateMany = { c.library.filter { it.id in selected }.forEach { c.duplicate(it) }; selected.clear(); selecting = false }
        val dockSpace = androidx.compose.animation.core.animateDpAsState(
            SelectionDockState.space, androidx.compose.animation.core.tween(Motion.ENTER), label = "dockSpace"
        )
        var drawerOpen by remember { mutableStateOf(false) }
        // فوق المكتبة شريط التبويبات، أو شريط النظام إن لم يُفتح مستند
        val bar = if (c.tabs.isNotEmpty()) Palette.TabRail else systemBarColor(ThemeState.light)
        Row(Modifier.fillMaxSize().then(if (wide) Modifier.libraryFrame(bar) else Modifier)) {
            if (wide) Spine()
            Column(Modifier.weight(1f).fillMaxHeight().padding(top = if (wide) FRAME_DROP else 0.dp)) {
                androidx.compose.animation.AnimatedContent(
                    targetState = selecting,
                    transitionSpec = {
                        (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220)) +
                            androidx.compose.animation.slideInVertically(
                                androidx.compose.animation.core.tween(Motion.ENTER, easing = androidx.compose.animation.core.FastOutSlowInEasing)
                            ) { -it / 4 }) togetherWith
                            androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(140))
                    },
                    label = "libraryHeader"
                ) { isSelecting ->
                    if (isSelecting) {
                        SelectionBar(
                            count = selected.size,
                            allSelected = docs.isNotEmpty() && docs.all { it.id in selected },
                            onSelectAll = {
                                if (docs.all { it.id in selected }) selected.clear()
                                else docs.forEach { if (it.id !in selected) selected.add(it.id) }
                            },
                            onFavorite = favoriteMany,
                            onDuplicate = duplicateMany,
                            onMove = { moveMany = true },
                            onDelete = { deleteMany = true },
                            onDone = { selected.clear(); selecting = false },
                            onShare = { shareMany = true },
                            narrow = narrow
                        )
                    } else {
                        LibraryHeader(
                            wide, docs.size, startImport, onSelect = { selecting = true }, onSearch = { searchOpen = true },
                            onNewMap = { showNewMap = true }, onNewCard = { showNewCard = true },
                            phone = phone, onMenu = { drawerOpen = true }
                        ) { showNewNote = true }
                    }
                }
                if (phone) PhoneCardsRow() else if (!wide) FilterRow()
                c.libraryFolder?.let { f ->
                    SubjectCardsButton(f)
                }
                // ثابت فوق القائمة المتمررة
                if (wide) SideLine(28.dp, Modifier.padding(top = if (c.libraryFolder != null) 6.dp else 0.dp, bottom = 4.dp))
                if (c.importing) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = Lib.accent)
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        !c.libraryLoaded -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                            CircularProgressIndicator(color = Palette.NavyText)
                        }
                        c.library.isEmpty() -> EmptyLibrary(startImport, { showNewMap = true }, { showNewCard = true }) { showNewNote = true }
                        // المادة الفارغة تبقى في الشبكة كي يظهر زر «قسم جديد»
                        docs.isEmpty() && (openSections.isEmpty() || query.isNotEmpty()) &&
                            !(folder != null && query.isEmpty()) &&
                            // «خارج المواد» الفارغ يبقى في الشبكة كي يبقى الزر ظاهرًا للرجوع إلى «الكل»
                            !(folder == null && c.allLooseOnly && c.libraryFilter == LibraryFilter.ALL && query.isEmpty()) -> NoResults(
                            if (folder != null && query.isEmpty() && c.libraryFilter != LibraryFilter.FAVORITES)
                                L("لا توجد مستندات هنا بعد. انقلها من قائمة أي مستند «نقل إلى موضوع».", "No documents here yet. Move one here with “Move to topic” in any document’s menu.")
                            else if (c.libraryFilter == LibraryFilter.FAVORITES && query.isEmpty())
                                L("لا توجد مستندات مفضلة بعد. اختر «إضافة إلى المفضلة» من قائمة أي مستند.", "No favorites yet. Choose “Add to favorites” from any document’s menu.")
                            else
                                L("لا يوجد مستند باسم «$query»", "No document named “{1}”", query)
                        )
                        else -> LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Adaptive(if (wide) 164.dp else if (phone) 96.dp else 140.dp),
                            contentPadding = remember(phone) {
                                DockPadding(
                                    if (phone) PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp)
                                    else PaddingValues(start = 28.dp, end = 28.dp, top = 8.dp, bottom = 32.dp),
                                    dockSpace
                                )
                            },
                            horizontalArrangement = Arrangement.spacedBy(if (phone) 10.dp else 24.dp),
                            verticalArrangement = Arrangement.spacedBy(if (phone) 14.dp else 26.dp),
                            modifier = Modifier.fillMaxSize().dragToSelect(
                                gridState, docs.map { it.id }, selected, selecting,
                                onStart = { selecting = true }
                            )
                        ) {
                            if (resume != null || (wide && c.libraryFolder == null && c.folders.isNotEmpty() && query.isEmpty())) {
                                item(key = "resume", span = { GridItemSpan(maxLineSpan) }) {
                                    ResumeRow(resume, wide, gridState)
                                }
                            }
                            // الهاتف، «كل المستندات»: مجلدات المواد فوق الملفات في صف يُسحب أفقيًا
                            if (phone && folder == null && c.libraryFilter == LibraryFilter.ALL && query.isEmpty() && c.folders.isNotEmpty()) {
                                item(key = "phone-folders", span = { GridItemSpan(maxLineSpan) }) {
                                    PhoneFolderRow()
                                }
                            }
                            // داخل المجلد: مجلداته الفرعية، ثم زر «مجلد جديد»
                            if (folder != null && query.isEmpty()) {
                                item(key = "sections", span = { GridItemSpan(maxLineSpan) }) {
                                    SectionFolders(folder, wide)
                                }
                            }
                            item(key = "docs-title", span = { GridItemSpan(maxLineSpan) }) {
                                val sections = openSections.isNotEmpty()
                                val loose = !sections && folder == null && c.libraryFilter == LibraryFilter.ALL && query.isEmpty() && c.folders.isNotEmpty()
                                DocsTitle(
                                    phone, stacked = narrow && (sections || loose),
                                    toggle = if (sections) ({ SectionDocsToggle(folder ?: "") }) else if (loose) ({
                                        DocsToggle(
                                            L("خارج المواضيع", "Not in a topic"), c.allLooseOnly, { c.allLooseOnly = true },
                                            L("الكل ${c.library.size}", "All {1}", c.library.size), { c.allLooseOnly = false }
                                        )
                                    }) else null,
                                    sort = if (c.libraryFilter != LibraryFilter.RECENT) ({ SortMenu(c.librarySort) { c.librarySort = it } }) else null
                                )
                            }
                            if (docs.isEmpty()) {
                                item(key = "docs-empty", span = { GridItemSpan(maxLineSpan) }) {
                                    Text(
                                        if (folder == null && c.allLooseOnly && c.libraryFilter == LibraryFilter.ALL && query.isEmpty() && c.library.isNotEmpty())
                                            L("كل المستندات داخل المواضيع", "All documents are inside topics")
                                        else if (openSections.isEmpty())
                                            L("لا توجد مستندات هنا بعد. انقلها من قائمة أي مستند «نقل إلى موضوع».", "No documents here yet. Move one here with “Move to topic” in any document’s menu.")
                                        else L("كل المستندات هنا داخل المجلدات", "All documents here are inside folders"),
                                        fontSize = 14.sp, color = Lib.muted
                                    )
                                }
                            }
                            items(docs, key = { it.id }) { e ->
                                DocCard(
                                    modifier = Modifier.animateItem(),
                                    compact = phone,
                                    focused = e.id == cursor,
                                    entry = e,
                                    selecting = selecting,
                                    selected = e.id in selected,
                                    onToggleSelect = {
                                        if (!selecting) selecting = true
                                        if (e.id in selected) selected.remove(e.id) else selected.add(e.id)
                                    },
                                    onOpen = { c.openDocument(e.id) },
                                    onFavorite = { c.toggleFavorite(e.id) },
                                    onRename = { renameTarget = e },
                                    onDuplicate = { c.duplicate(e) },
                                    onMove = { moveTarget = e },
                                    onDelete = { deleteTarget = e }
                                )
                            }
                        }
                    }
                }
            }
        }
        SelectionDock(
            visible = selecting && narrow, enabled = selected.isNotEmpty(),
            onShare = { shareMany = true }, onFavorite = { favoriteMany() }, onMove = { moveMany = true },
            onDuplicate = { duplicateMany() }, onDelete = { deleteMany = true },
            modifier = Modifier.align(Alignment.BottomCenter)
        )
        // الهاتف: القائمة الجانبية المخفية (نفس قائمة التابلت) تنزلق من الحافة
        if (phone) {
            androidx.activity.compose.BackHandler(drawerOpen) { drawerOpen = false }
            androidx.compose.animation.AnimatedVisibility(
                visible = drawerOpen,
                enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut()
            ) {
                Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
                        .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { drawerOpen = false }
                )
            }
            val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
            androidx.compose.animation.AnimatedVisibility(
                visible = drawerOpen,
                modifier = Modifier.align(Alignment.CenterStart),
                enter = Motion.drawerEnter(fromStart = !rtl), exit = Motion.drawerExit(toStart = !rtl)
            ) {
                // اختيار قسم أو مادة أو فتح البطاقات/الإعدادات يغلق القائمة
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    androidx.compose.runtime.snapshotFlow {
                        listOf(c.libraryFolder, c.libraryFilter, CardDeck.openDeck, c.settingsOpen)
                    }.drop(1).collect { drawerOpen = false }
                }
                Box(Modifier.fillMaxHeight().clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {}) {
                    Spine(width = 300.dp, onSelect = { drawerOpen = false; selecting = true })
                }
            }
        }
        // نافذة مؤقت الدراسة العائمة تبقى ظاهرة في المكتبة ما دام المؤقت يعمل
        if (!searchOpen) FloatingTimerWindow(startAtBottom = true)
        // والتسجيل كذلك: يُنهى من أي مكان
        if (!searchOpen) FloatingRecordingWindow(startAtBottom = true)
        if (searchOpen) LibrarySearchPage(onClose = { searchOpen = false })
    }

    val rt = renameTarget
    if (rt != null) RenameDocDialog(rt.id, rt.name) { renameTarget = null }


    ComposeImportHost(initialFolder = c.libraryFolder.orEmpty())
    if (showNewMap) NewMapDialog(initialFolder = c.libraryFolder.orEmpty()) { showNewMap = false }
    if (showNewCard) NewLooseCardDialog(initialFolder = c.libraryFolder.orEmpty()) { showNewCard = false }
    CardDeck.importFor?.let { f -> CardImportDialog(initialFolder = f) { CardDeck.importFor = null } }
    CardDeck.openDeck?.let { d -> DeckDialog(if (d == CardDeck.ALL) null else d) { CardDeck.openDeck = null } }
    c.deletingSubject?.let { f -> DeleteSubjectDialog(f) { c.deletingSubject = null } }
    if (showNewNote) {
        var cover by remember { mutableStateOf(CoverSpec()) }
        TemplatePickerDialog(
            mode = PickerMode.NEW_NOTE,
            onDismiss = { showNewNote = false },
            onCover = { cover = it },
            onConfirm = { choice, n, _ ->
                showNewNote = false
                c.createNote(n, choice, cover)
            }
        )
    }

    if (shareMany) {
        val ids = c.library.filter { it.id in selected }.map { it.id }
        if (ids.isEmpty()) shareMany = false
        else ShareManyDialog(ids, onDismiss = { shareMany = false }, onStarted = { shareMany = false; selected.clear(); selecting = false })
    }
    if (moveMany) {
        val list = c.library.filter { it.id in selected }
        if (list.isEmpty()) moveMany = false
        else MoveToFolderDialog(list, onDismiss = { moveMany = false; selected.clear(); selecting = false })
    }
    if (deleteMany) {
        // الحذف بلا سؤال: لوحة «تراجع» لمدة 10 ثوانٍ
        LaunchedEffect(Unit) {
            c.deleteDocs(c.library.filter { it.id in selected })
            deleteMany = false
            selected.clear()
            selecting = false
        }
    }

    val mt = moveTarget
    if (mt != null) {
        MoveToFolderDialog(listOf(mt), onDismiss = { moveTarget = null })
    }

    val dt = deleteTarget
    if (dt != null) {
        LaunchedEffect(dt) {
            c.deleteDocs(listOf(dt))
            deleteTarget = null
        }
    }
}

private fun sortDocs(list: List<DocEntry>, mode: SortMode): List<DocEntry> = when (mode) {
    SortMode.LAST_OPENED -> list.sortedByDescending { it.activityAt() }
    SortMode.NAME -> list.sortedBy { it.name.lowercase() }
    SortMode.DATE_ADDED -> list.sortedByDescending { it.addedAt }
}

private fun filterTitle(f: LibraryFilter): String = when (f) {
    LibraryFilter.RECENT -> L("الأحدث", "Recent")
    LibraryFilter.ALL -> L("كل المستندات", "All documents")
    LibraryFilter.FAVORITES -> L("المفضلة", "Favorites")
}

private fun sortLabel(m: SortMode): String = when (m) {
    SortMode.LAST_OPENED -> L("آخر فتح", "Last opened")
    SortMode.NAME -> L("الاسم", "Name")
    SortMode.DATE_ADDED -> L("تاريخ الإضافة", "Date added")
}

/** صيغة العدد العربية: مستند واحد، مستندان، 3 مستندات، 11 مستندًا. */
internal fun docsCount(n: Int): String = when {
    n == 0 -> L("لا مستندات", "No documents")
    n == 1 -> L("مستند واحد", "1 document")
    n == 2 -> L("مستندان", "2 documents")
    n % 100 in 3..10 -> L("$n مستندات", "{1} documents", n)
    else -> L("$n مستندًا", "{1} documents", n)
}

private fun pagesCount(n: Int): String = when {
    n == 1 -> L("صفحة واحدة", "1 page")
    n == 2 -> L("صفحتان", "2 pages")
    n % 100 in 3..10 -> L("$n صفحات", "{1} pages", n)
    else -> L("$n صفحة", "{1} pages", n)
}

// ---------------------------------------------------------------- الكعب (الشريط الجانبي)

/** القائمة ثابتة بجانب الصفحة (لا المنسدلة في الهاتف): لها الخطوط الفاصلة، وخلفيتها في libraryFrame. */
private val LocalSideFixed = androidx.compose.runtime.staticCompositionLocalOf { false }

/** خط فاصل أفقي بهامش من الجهتين. */
@Composable
private fun SideLine(margin: Dp, modifier: Modifier = Modifier) =
    Box(modifier.fillMaxWidth().padding(horizontal = margin).height(1.dp).background(Lib.divider))

/** القائمة ثابتة بجانب الصفحة من هذا العرض فأكثر. */
internal val LIBRARY_WIDE = 840.dp
private val SPINE_W = 248.dp

/** نصف قطر كل منحنيات إطار المكتبة. */
private val FRAME_R = 22.dp
/** ما ينزله الشريط العلوي فوق صفحة المحتوى. */
private val FRAME_DROP = 5.dp
/** نصف القوس عند حافة الشاشة: طوله عليها (r·sin45). */
internal val FRAME_EDGE = FRAME_R * 0.70711f

/**
 * إطار المكتبة مع القائمة الثابتة: كل المنحنيات بنصف قطر واحد. زاوية القائمة العليا من جهة الصفحة كاملة،
 * وما يلامس حافة الشاشة يظهر نصف قوسه فقط. [bar]: لون الشريط الذي فوقها.
 */
private fun Modifier.libraryFrame(bar: Color) = drawWithCache {
    val r = FRAME_R.toPx()
    val e = FRAME_EDGE.toPx()
    val drop = FRAME_DROP.toPx()
    val w = SPINE_W.toPx()
    val half = 0.5.dp.toPx()
    val sw = size.width
    val sh = size.height
    fun around(x: Float, y: Float, rad: Float) = androidx.compose.ui.geometry.Rect(x - rad, y - rad, x + rad, y + rad)
    val spine = androidx.compose.ui.graphics.Path().apply {
        moveTo(0f, sh)
        arcTo(around(e, r, r), 225f, 45f, false)
        arcTo(around(w - r, r, r), -90f, 90f, false)
        arcTo(around(w - r, sh - e, r), 0f, 45f, false)
        close()
    }
    val page = androidx.compose.ui.graphics.Path().apply {
        moveTo(w - r, sh)
        lineTo(w - r, drop)
        arcTo(around(sw - e, drop + r, r), -90f, 45f, false)
        lineTo(sw, sh)
        close()
    }
    val edge = androidx.compose.ui.graphics.Path().apply {
        arcTo(around(w - r, r, r - half), -90f, 90f, true)
        arcTo(around(w - r, sh - e, r - half), 0f, 45f, false)
        // حتى حافة الشاشة تمامًا
        relativeLineTo(-half, half)
    }
    val line = Lib.divider
    // كامل حتى حد الشريط، ثم يتلاشى على بقية القوس
    val ink = androidx.compose.ui.graphics.Brush.verticalGradient(listOf(line.copy(alpha = 0f), line), startY = 0f, endY = drop)
    val stroke = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx())
    val bg = Lib.bg
    val side = Lib.side
    onDrawBehind {
        scale(if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) -1f else 1f, 1f) {
            // الشريط خلف ما فوق المنحنيات وحده
            drawRect(bar, size = androidx.compose.ui.geometry.Size(sw, drop + r))
            drawPath(page, bg)
            drawPath(spine, side)
            drawPath(edge, ink, style = stroke)
        }
    }
}

@Composable
private fun Spine(width: Dp = SPINE_W, onSelect: (() -> Unit)? = null) {
    androidx.compose.runtime.CompositionLocalProvider(LocalSideFixed provides (onSelect == null)) { SpineContent(width, onSelect) }
}

@Composable
private fun SpineContent(width: Dp, onSelect: (() -> Unit)?) {
    val fixed = LocalSideFixed.current
    val c = AppController
    val favCount = c.library.count { it.favorite }
    Column(
        Modifier.width(width).fillMaxHeight().then(if (fixed) Modifier else Modifier.background(Lib.side))
            .padding(horizontal = 16.dp, vertical = 22.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp)) {
            androidx.compose.foundation.Image(
                androidx.compose.ui.res.painterResource(R.drawable.ic_logo), null, Modifier.size(42.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column {
                Text(
                    L("Special notebook", "Special notebook"), color = Lib.text, fontFamily = Fonts.Display,
                    fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 28.sp
                )
                Text(L("مكتبة الدراسة", "Study library"), color = Lib.muted, fontSize = 12.sp, lineHeight = 16.sp)
            }
        }
        if (fixed) SideLine(8.dp, Modifier.padding(top = 14.dp, bottom = 12.dp)) else Spacer(Modifier.height(22.dp))

        val noFolder = c.libraryFolder == null
        SpineItem(L("الأحدث", "Recent"), R.drawable.ph_recent, null, noFolder && c.libraryFilter == LibraryFilter.RECENT) {
            c.libraryFolder = null
            c.libraryFilter = LibraryFilter.RECENT
        }
        SpineItem(L("كل المستندات", "All documents"), R.drawable.ph_books, c.library.size, noFolder && c.libraryFilter == LibraryFilter.ALL, filled = true, tint = Lib.iconBlue) {
            c.libraryFolder = null
            c.libraryFilter = LibraryFilter.ALL
        }
        SpineItem(L("المفضلة", "Favorites"), R.drawable.ph_star, favCount, noFolder && c.libraryFilter == LibraryFilter.FAVORITES, filled = true, tint = Lib.iconBlue) {
            c.libraryFolder = null
            c.libraryFilter = LibraryFilter.FAVORITES
        }
        SpineItem(L("كل البطاقات", "All cards"), R.drawable.ph_cards, null, false, tint = CardTeal) { CardDeck.openDeck = CardDeck.ALL }
        SpineItem(L("الإعدادات", "Settings"), R.drawable.ph_sliders, null, false) { c.settingsOpen = true }
        if (onSelect != null) SpineItem(L("تحديد مستندات", "Select documents"), R.drawable.ph_check, null, false) { onSelect() }

        // المواد
        if (fixed) SideLine(8.dp, Modifier.padding(top = 10.dp))
        // قائمة المواد تتمرر وحدها؛ حين يبقى تحتها مواد يتلاشى أسفلها تدريجيًا ليعرف المستخدم أن هناك المزيد
        val subjectsScroll = rememberScrollState()
        val fadeMore = subjectsScroll.canScrollForward
        val sideColor = Lib.side
        Column(
            Modifier.weight(1f).fillMaxWidth()
                .drawWithContent {
                    drawContent()
                    if (fadeMore) {
                        val fadeH = 80.dp.toPx().coerceAtMost(size.height * 0.6f)
                        drawRect(
                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                0f to sideColor.copy(alpha = 0f), 0.55f to sideColor.copy(alpha = 0.6f), 1f to sideColor.copy(alpha = 0.95f),
                                startY = size.height - fadeH, endY = size.height
                            ),
                            topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - fadeH),
                            size = androidx.compose.ui.geometry.Size(size.width, fadeH)
                        )
                    }
                }
                .verticalScroll(subjectsScroll)
                .padding(bottom = 12.dp)
        ) {
            FolderSection(subjectsScroll)
        }

        if (!Premium.active) {
            PremiumRow()
            Spacer(Modifier.height(10.dp))
        }
        // إحصاءات الدراسة في أسفل الشريط الجانبي (المظهر انتقل إلى الإعدادات)
        StudyCard()
    }
}

/** سطر الاشتراك الهادئ في أسفل القائمة الجانبية: يفتح شاشة الاشتراك عند الضغط. */
@Composable
private fun PremiumRow() {
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape)
            .border(1.dp, Lib.line, shape)
            .clickable { Premium.paywallOpen = true }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(Lib.accentSoft), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Star, null, tint = Lib.accentDeep, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            FitText(L("جرّب Premium", "Try Premium"), fontFamily = Fonts.Display, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Lib.text)
            FitText(L("${Premium.TRIAL_DAYS} أيام مجانًا", "{1} days free", Premium.TRIAL_DAYS), fontSize = 12.sp, color = Lib.muted)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Lib.accentDeep, modifier = Modifier.size(22.dp))
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun SpineItem(
    label: String,
    icon: Int,
    count: Int?,
    selected: Boolean,
    onLongClick: (() -> Unit)? = null,
    examDays: Long? = null,
    filled: Boolean = false,
    tint: Color = Lib.text,
    folderIcon: Boolean = false,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    val bg by androidx.compose.animation.animateColorAsState(
        if (!selected) Color.Transparent else if (LocalSideFixed.current) Lib.picked else Lib.accentSoft,
        androidx.compose.animation.core.tween(Motion.ENTER), label = "spine"
    )
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp).heightIn(min = 46.dp).pressScale(0.97f).clip(shape)
            .background(bg)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (folderIcon) {
            Image(androidx.compose.ui.res.painterResource(R.drawable.ic_folder_yellow), null, Modifier.size(22.dp))
        } else {
            PhIcon(if (filled) filledOf(icon) else icon, tint, 20.dp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                label, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, color = Lib.text
            )
        }
        if (examDays != null) ExamBadge(examDays)
        if (count != null) Text(
            "$count", fontSize = 13.sp, color = Lib.muted, textAlign = TextAlign.End,
            modifier = if (examDays != null) Modifier.widthIn(min = 26.dp) else Modifier
        )
    }
}

/** قائمة المواد في الشريط الجانبي: اختيار، إضافة، إعادة تسمية، حذف. */
@Composable
private fun FolderSection(scroll: androidx.compose.foundation.ScrollState) {
    val c = AppController
    var adding by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<String?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    var exportFolder by remember { mutableStateOf<String?>(null) }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri: Uri? ->
        val f = exportFolder
        if (uri != null && f != null) c.exportFolderSummary(context, f, uri)
        exportFolder = null
    }
    Spacer(Modifier.height(16.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(L("المواضيع", "Topics"), color = Lib.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(start = 8.dp))
        Text(
            L("+ إضافة", "+ Add"), color = Lib.accentDeep, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { adding = true }
                .padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
    if (c.folders.isEmpty()) {
        Text(
            L("رتّب مستنداتك حسب الموضوع: أضف موضوعًا، ثم «نقل إلى موضوع» من قائمة أي مستند.", "Organize documents by topic: add a topic, then “Move to topic” from any document’s menu."),
            color = Lib.muted, fontSize = 12.sp, lineHeight = 18.sp,
            modifier = Modifier.padding(top = 4.dp, start = 4.dp)
        )
    }
    var examFor by remember { mutableStateOf<String?>(null) }
    var sectionFor by remember { mutableStateOf<String?>(null) }
    var movingFolder by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<String?>(null) }
    var sharingSubject by remember { mutableStateOf<String?>(null) }
    var deletingCards by remember { mutableStateOf<String?>(null) }
    val act: (FolderAct, String) -> Unit = { a, p ->
        when (a) {
            FolderAct.SHARE -> sharingSubject = p
            FolderAct.NEW -> sectionFor = p
            FolderAct.RENAME -> renaming = p
            FolderAct.MOVE -> movingFolder = p
            FolderAct.DELETE -> deleting = p
        }
    }
    val order = c.folders.toList()
    val drag = rememberReorder(ReorderAxis.VERTICAL, order, scroll) { c.reorderSide("", it) }
    Column(Modifier.reorderBox(drag)) {
    order.forEach { f -> key(f) {
        var menu by remember(f) { mutableStateOf(false) }
        val subs = c.childrenOf(f)
        val open = f in c.expandedSubjects
        Column(Modifier.reorderSlot(drag, f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // سهم فتح/طي مجلدات المادة (مكانه محجوز لكل المواد لتبقى متحاذية)
                ExpandArrow(subs.isNotEmpty(), open) { c.toggleSubjectExpanded(f) }
                Box(Modifier.weight(1f).reorderHandle(drag, f) { menu = true }) {
                    SpineItem(
                        f, R.drawable.ph_folder, c.countIn(f), c.libraryFolder == f,
                        onLongClick = { if (!drag.touching) menu = true }, examDays = c.daysToExam(f), folderIcon = true
                    ) {
                        c.libraryFolder = f
                        c.libraryFilter = LibraryFilter.ALL
                    }
                }
            }
            if (open) SidebarSubfolders(f, subs, 1, scroll, act)
            SubjectMenu(
                f, menu, { menu = false },
                onShare = { sharingSubject = f }, onExam = { examFor = f }, onRename = { renaming = f },
                onNewFolder = { sectionFor = f }, onMove = { movingFolder = f }, onDeleteCards = { deletingCards = f },
                onSavePdf = {
                    exportFolder = f
                    val safeF = f.replace(Regex("[\\\\/:*?\"<>|]"), "-")
                    saver.launch(L("ملخص موضوع $safeF.pdf", "Topic summary {1}.pdf", safeF))
                }
            )
        }
    } }
    }
    examFor?.let { f -> ExamDateDialog(f) { examFor = null } }
    sectionFor?.let { f -> NewSectionDialog(f) { sectionFor = null } }
    movingFolder?.let { f -> MoveFolderDialog(f) { movingFolder = null } }
    deleting?.let { d -> DeleteSectionDialog(d) { deleting = null } }
    sharingSubject?.let { f -> SubjectShareDialog(f) { sharingSubject = null } }
    deletingCards?.let { f -> DeleteCardsDialog(f) { deletingCards = null } }
    if (adding) {
        NameDialog(L("موضوع جديد", "New topic"), "", onSave = { c.addFolder(it); adding = false }, onDismiss = { adding = false })
    }
    val r = renaming
    if (r != null) {
        NameDialog(if ('/' in r) L("إعادة تسمية المجلد", "Rename folder") else L("إعادة تسمية الموضوع", "Rename topic"), leafOf(r), onSave = { c.renameFolder(r, it); renaming = null }, onDismiss = { renaming = null })
    }
}

enum class FolderAct { SHARE, NEW, RENAME, MOVE, DELETE }

/** سهم فتح/طي في الشريط الجانبي؛ مكانه محجوز حتى إن لم يكن للمجلد مجلدات. */
@Composable
private fun ExpandArrow(has: Boolean, open: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(20.dp, 46.dp).clip(RoundedCornerShape(6.dp))
            .then(if (has) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        if (has) Icon(
            Icons.Filled.KeyboardArrowDown, L("المجلدات", "Folders"), tint = Lib.muted,
            modifier = Modifier.size(18.dp).rotate(if (open) 0f else if (I18n.english) -90f else 90f)
        )
    }
}

/** مجلدات parent في الشريط الجانبي، ويُعاد ترتيبها بينها بالسحب. */
@Composable
private fun SidebarSubfolders(parent: String, subs: List<String>, depth: Int, scroll: androidx.compose.foundation.ScrollState, act: (FolderAct, String) -> Unit) {
    val drag = rememberReorder(ReorderAxis.VERTICAL, subs, scroll) { AppController.reorderSide(parent, it) }
    Column(Modifier.reorderBox(drag)) {
        subs.forEach { key(it) { SidebarSubfolder(it, depth, drag, scroll, act) } }
    }
}

/** مجلد داخل مادة في الشريط الجانبي، ومجلداته تحته (بلا حد للعمق). */
@Composable
private fun SidebarSubfolder(path: String, depth: Int, drag: ReorderState, scroll: androidx.compose.foundation.ScrollState, act: (FolderAct, String) -> Unit) {
    val c = AppController
    var menu by remember(path) { mutableStateOf(false) }
    val subs = c.childrenOf(path)
    val open = path in c.expandedSubjects
    Column(Modifier.reorderSlot(drag, path)) {
    Row(Modifier.padding(start = (20 * depth.coerceAtMost(5)).dp), verticalAlignment = Alignment.CenterVertically) {
        ExpandArrow(subs.isNotEmpty(), open) { c.toggleSubjectExpanded(path) }
        Box(Modifier.weight(1f).reorderHandle(drag, path) { menu = true }) {
            SpineItem(leafOf(path), R.drawable.ph_folder, c.countIn(path), c.libraryFolder == path, onLongClick = { if (!drag.touching) menu = true }) {
                c.libraryFolder = path
                c.libraryFilter = LibraryFilter.ALL
            }
            FolderMenu(menu, { menu = false }, path, act)
        }
    }
    if (open) SidebarSubfolders(path, subs, depth + 1, scroll, act)
    }
}

/** قائمة المجلد الداخلي: مجلد جديد بداخله، إعادة تسمية، نقل، حذف. */
@Composable
private fun FolderMenu(expanded: Boolean, onDismiss: () -> Unit, path: String, act: (FolderAct, String) -> Unit) {
    val c = AppController
    FolderActionMenu(
        expanded, onDismiss, leafOf(path),
        docsCountLabel(c.countIn(path)) + L(" · في ${folderLabel(parentOf(path))}", " · in {1}", folderLabel(parentOf(path))),
        quick = listOf(
            MenuQuick(R.drawable.ph_export, L("مشاركة", "Share")) { act(FolderAct.SHARE, path) },
            MenuQuick(R.drawable.ph_pencil, L("تسمية", "Rename")) { act(FolderAct.RENAME, path) },
            MenuQuick(R.drawable.ph_folder_down, L("نقل", "Move")) { act(FolderAct.MOVE, path) }
        )
    ) {
        FolderMenuRow(R.drawable.ph_plus, L("مجلد جديد بداخله…", "New folder inside…")) { onDismiss(); act(FolderAct.NEW, path) }
        MenuDivider()
        FolderMenuRow(R.drawable.ph_trash, L("حذف المجلد", "Delete folder"), danger = true, hint = L("تبقى المستندات", "documents stay")) {
            onDismiss(); act(FolderAct.DELETE, path)
        }
    }
}

/** قائمة المادة (الشريط الجانبي وشريحة المادة في الهاتف). onSavePdf = null يخفي حفظ الملخص. */
@Composable
private fun SubjectMenu(
    f: String,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onShare: () -> Unit,
    onExam: () -> Unit,
    onRename: () -> Unit,
    onNewFolder: () -> Unit,
    onMove: () -> Unit,
    onDeleteCards: () -> Unit,
    onSavePdf: (() -> Unit)?
) {
    val c = AppController
    FolderActionMenu(
        expanded, onDismiss, f, docsCountLabel(c.countIn(f)), c.daysToExam(f)?.let { examLabel(it) },
        quick = listOf(
            MenuQuick(R.drawable.ph_cards, L("البطاقات", "Cards")) { CardDeck.openDeck = f },
            MenuQuick(R.drawable.ph_export, L("مشاركة", "Share"), onShare),
            MenuQuick(R.drawable.ph_timer, L("الامتحان", "Exam"), onExam),
            MenuQuick(R.drawable.ph_pencil, L("تسمية", "Rename"), onRename)
        )
    ) {
        FolderMenuRow(R.drawable.ph_plus, L("مجلد جديد بداخلها…", "New folder inside…")) { onDismiss(); onNewFolder() }
        if (onSavePdf != null) {
            FolderMenuRow(R.drawable.ph_arrow_down, L("حفظ ملخص الموضوع كاملًا (PDF)", "Save the whole summary (PDF)")) { onDismiss(); onSavePdf() }
        }
        FolderMenuRow(R.drawable.ph_folder_down, L("نقل الموضوع إلى مجلد…", "Move into a folder…")) { onDismiss(); onMove() }
        MenuDivider()
        FolderMenuRow(R.drawable.ph_cards, L("حذف بطاقات الموضوع…", "Delete topic cards…"), danger = true) { onDismiss(); onDeleteCards() }
        FolderMenuRow(R.drawable.ph_trash, L("حذف الموضوع…", "Delete topic…"), danger = true) {
            onDismiss(); c.deletingSubject = f
        }
    }
}

/** نقل مجلد بكل ما فيه إلى مجلد آخر، أو جعله مادة مستقلة. */
@Composable
fun MoveFolderDialog(path: String, onDismiss: () -> Unit) {
    val c = AppController
    FolderPickDialog(
        title = L("نقل «${leafOf(path)}»", "Move “{1}”", leafOf(path)),
        subtitle = L("اختر المجلد الذي سيوضع بداخله", "Choose the folder to put it in"),
        selected = parentOf(path),
        noneLabel = L("موضوع مستقل (المستوى الأعلى)", "Its own topic (top level)"),
        allowCreate = false,
        disabled = { it == path || it.startsWith("$path/") },
        onPick = { dest -> if (c.canMoveFolder(path, dest)) c.moveFolder(path, dest); onDismiss() },
        onDismiss = onDismiss
    )
}

/** «امتحان بعد N يومًا» بكلمات قصيرة. */
fun examLabel(days: Long): String = when (days) {
    0L -> L("الامتحان اليوم", "Exam today")
    1L -> L("الامتحان غدًا", "Exam tomorrow")
    else -> L("الامتحان بعد $days يومًا", "Exam in {1} days", days)
}

/** ما بقي على الامتحان بأقصر صورة، لشارة القائمة الجانبية. */
fun examShort(days: Long): String = when (days) {
    0L -> L("اليوم", "Today")
    1L -> L("غدًا", "1d")
    else -> L("$days ي", "{1}d", days)
}

/** شارة الامتحان بجانب عدد المستندات: رمادية، وحمراء في الأيام السبعة الأخيرة. */
@Composable
private fun ExamBadge(days: Long) {
    val soon = days <= 7
    val light = ThemeState.light
    val full = examLabel(days)
    Text(
        examShort(days), fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        color = if (soon) (if (light) Color(0xFF9C2F2C) else Color(0xFFF0A09B)) else if (light) Lib.muted else Color(0xFFA9ADB5),
        modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(8.dp))
            .background(if (soon) (if (light) Color(0xFFF6DEDD) else Color(0xFF3A1A1A)) else if (light) Lib.bg else Color(0xFF1A1C21))
            .padding(horizontal = 7.dp, vertical = 3.dp).semantics { contentDescription = full }
    )
}

/** اختيار موعد امتحان المادة (أو حذفه). */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ExamDateDialog(folder: String, onDismiss: () -> Unit) {
    val c = AppController
    val initial = c.examDates[folder]?.let { java.time.LocalDate.ofEpochDay(it) } ?: java.time.LocalDate.now().plusWeeks(2)
    val state = androidx.compose.material3.rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
    )
    androidx.compose.material3.DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { ms ->
                    val day = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneOffset.UTC).toLocalDate().toEpochDay()
                    c.setExamDate(folder, day)
                }
                onDismiss()
            }) { Text(L("حفظ", "Save")) }
        },
        dismissButton = {
            Row {
                if (c.examDates.containsKey(folder)) {
                    TextButton(onClick = { c.setExamDate(folder, null); onDismiss() }) {
                        Text(L("حذف الموعد", "Remove date"), color = Palette.Danger)
                    }
                }
                TextButton(onClick = onDismiss) { Text(L("إلغاء", "Cancel")) }
            }
        }
    ) {
        androidx.compose.material3.DatePicker(
            state = state,
            title = {
                Text(
                    L("موعد امتحان $folder", "{1} exam date", folder),
                    modifier = Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp)
                )
            }
        )
    }
}

/** بطاقة المادة المختارة: العد التنازلي للامتحان وخطة القراءة اليومية. */
/** زر «بطاقات المادة» داخل المادة: يفتح بطاقاتها فقط. */
@Composable
private fun SubjectCardsButton(folder: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 4.dp)) {
        Row(
            Modifier.clip(RoundedCornerShape(20.dp)).background(CardTeal)
                .clickable { CardDeck.openDeck = folder }.padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PhIcon(R.drawable.ph_cards, Color.White, 17.dp)
            Spacer(Modifier.width(6.dp))
            Text(L("بطاقات الموضوع", "Topic cards"), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
        // موعد الامتحان في زر صغير: «موعد الامتحان» قبل تحديده، و«الامتحان بعد … يومًا» بعده
        run {
            val days = AppController.daysToExam(folder)
            var picking by remember { mutableStateOf(false) }
            val shape = RoundedCornerShape(20.dp)
            Spacer(Modifier.width(10.dp))
            Row(
                Modifier.clip(shape).border(1.dp, Lib.line, shape)
                    .clickable { picking = true }.padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PhIcon(R.drawable.ph_timer, if (days == null) Lib.text else Lib.exam, 16.dp)
                Spacer(Modifier.width(6.dp))
                Text(
                    if (days == null) L("موعد الامتحان", "Exam date") else examLabel(days), fontSize = 14.sp, color = Lib.text,
                    fontWeight = if (days == null) FontWeight.Normal else FontWeight.Bold
                )
            }
            if (picking) ExamDateDialog(subjectOf(folder)) { picking = false }
        }
    }
}

/** خريطة ذهنية جديدة بلا ملف: الاسم والمادة. */
@Composable
private fun NewMapDialog(initialFolder: String, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf(initialFolder) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L("خريطة ذهنية جديدة", "New mind map")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                androidx.compose.material3.OutlinedTextField(
                    value = name, onValueChange = { name = it }, singleLine = true,
                    label = { Text(L("الاسم (المركز)", "Name (center)")) }, modifier = Modifier.fillMaxWidth()
                )
                Text(L("الموضوع", "Topic"), fontSize = 13.sp, color = Palette.TextSecondary)
                SubjectChips(folder) { folder = it }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                AppController.createMap(name.trim(), folder)
                onDismiss()
            }) { Text(L("إنشاء", "Create"), fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L("إلغاء", "Cancel")) } }
    )
}

@Composable
private fun NameDialog(title: String, initial: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AppDialog(
        icon = R.drawable.ph_folder,
        title = title,
        subtitle = L("الاسم الحالي: $initial", "Current name: {1}", initial),
        confirm = L("حفظ", "Save"),
        confirmEnabled = name.isNotBlank(),
        onConfirm = { onSave(name) },
        onDismiss = onDismiss
    ) {
        DlgTextField(name, { name = it.replace("/", "") }, L("الاسم", "Name"), onDone = { if (name.isNotBlank()) onSave(name) })
    }
}

/** نقل مستند (أو عدة مستندات) إلى مادة أو مجلد، موجود أو جديد، أو إزالته من مادته. */
@Composable
internal fun MoveToFolderDialog(entries: List<DocEntry>, onDismiss: () -> Unit) {
    val c = AppController
    val one = entries.singleOrNull()
    val cur = if (entries.map { it.folder }.distinct().size == 1) entries.first().folder else null
    FolderPickDialog(
        title = if (one != null) L("نقل «${one.name}»", "Move “{1}”", one.name)
        else L("نقل ${entries.size} مستندات", "Move {1} documents", entries.size),
        subtitle = L("اختر موضوعًا أو مجلدًا", "Choose a topic or a folder"),
        selected = cur,
        noneLabel = L("بدون موضوع", "No topic"),
        allowCreate = true,
        onPick = { f -> c.moveDocs(entries.map { it.id }, f); onDismiss() },
        onDismiss = onDismiss
    )
}

/** بطاقة الدراسة في الشريط الجانبي: هدف اليوم والسلسلة، وتفتح الإحصاءات. */
@Composable
private fun StudyCard() {
    var open by remember { mutableStateOf(false) }
    val c = AppController
    val today = c.stats[c.todayKey()] ?: 0L
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.fillMaxWidth().pressScale(0.97f).clip(shape).background(Lib.study).border(1.dp, Lib.line, shape)
            .clickable { open = true }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GoalRing(40.dp, 4.dp, Lib.line, flame = true)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(L("اليوم ${formatReading(today)}", "Today {1}", formatReading(today)), color = Lib.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            val streak = studyStreak()
            Text(
                if (streak > 0) L(
                    "سلسلة $streak ${if (streak == 1) "يوم" else "أيام"}، الهدف ${formatReading(c.goalMinutes * 60_000L)}",
                    "Streak {1} {1|day|days}, goal {2}", streak, formatReading(c.goalMinutes * 60_000L)
                )
                else L("الهدف ${formatReading(c.goalMinutes * 60_000L)}", "Goal {1}", formatReading(c.goalMinutes * 60_000L)),
                color = Lib.muted, fontSize = 11.sp
            )
        }
    }
    if (open) StatsDialog(onDismiss = { open = false })
}

// ---------------------------------------------------------------- الترويسة والتصفية

/** الهاتف: «الأحدث / الكل / المفضلة» أزرار متصلة، وتحتها صف: كل البطاقات | + مادة ثم المواد (ضغطة طويلة = قائمة المادة). */
@Composable
private fun PhoneCardsRow() {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        LibChip(L("كل البطاقات", "All cards"), R.drawable.ph_cards, Lib.card, Lib.text, border = Lib.line, small = true) {
            CardDeck.openDeck = CardDeck.ALL
        }
    }
}

/** الهاتف: مجلدات المواد في «كل المستندات»، صف واحد يُسحب أفقيًا. */
@Composable
private fun PhoneFolderRow() {
    val c = AppController
    val order = c.pageFolders()
    val rowScroll = rememberScrollState()
    val drag = rememberReorder(ReorderAxis.HORIZONTAL, order, rowScroll) { c.reorderPage("", it) }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rowScroll).reorderBox(drag),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        order.forEach { f -> key(f) {
            FolderTile(f, c.countIn(f), c.libraryFolder == f, Modifier.reorderSlot(drag, f).reorderHandle(drag, f).width(84.dp), sections = c.childrenOf(f).size, small = true) {
                c.libraryFolder = f
                c.libraryFilter = LibraryFilter.ALL
            }
        } }
    }
}

@Composable
private fun FilterRow() {
    val c = AppController
    var adding by remember { mutableStateOf(false) }
    val segShape = RoundedCornerShape(14.dp)
    Column {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 4.dp)
                .clip(segShape).background(Lib.card).border(1.dp, Lib.line, segShape).padding(3.dp)
        ) {
            LibraryFilter.values().forEach { f ->
                val on = c.libraryFolder == null && c.libraryFilter == f
                val col = if (on) Color.White else Lib.muted
                Row(
                    Modifier.weight(1f).clip(RoundedCornerShape(11.dp)).background(if (on) Lib.accent else Color.Transparent)
                        .clickable {
                            c.libraryFolder = null
                            c.libraryFilter = f
                        }.padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PhIcon(
                        when (f) {
                            LibraryFilter.RECENT -> R.drawable.ph_clock
                            LibraryFilter.ALL -> R.drawable.ph_books
                            LibraryFilter.FAVORITES -> R.drawable.ph_star
                        }, col, 16.dp
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        filterTitle(f), fontSize = 14.sp, color = col, maxLines = 1,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Normal
                    )
                }
            }
        }
        val order = c.pageFolders()
        val rowScroll = rememberScrollState()
        val drag = rememberReorder(ReorderAxis.HORIZONTAL, order, rowScroll) { c.reorderPage("", it) }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rowScroll)
                .padding(horizontal = 20.dp, vertical = 6.dp).reorderBox(drag),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LibChip(L("كل البطاقات", "All cards"), R.drawable.ph_cards, Lib.card, Lib.text, border = Lib.line) {
                CardDeck.openDeck = CardDeck.ALL
            }
            Box(Modifier.width(1.dp).height(22.dp).background(Lib.line))
            LibChip(L("موضوع", "Topic"), R.drawable.ph_plus, Color.Transparent, Lib.accent, dashed = true, bold = true) { adding = true }
            order.forEach { f -> key(f) { SubjectChip(f, drag) } }
        }
    }
    if (adding) {
        NameDialog(L("موضوع جديد", "New topic"), "", onSave = { c.addFolder(it); adding = false }, onDismiss = { adding = false })
    }
}

/** شريحة في صف المكتبة (الهاتف). dashed = إطار متقطع لزر «+ مادة». */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibChip(
    label: String, icon: Int, bg: Color, fg: Color, border: Color? = null, dashed: Boolean = false, bold: Boolean = false,
    onLongClick: (() -> Unit)? = null, small: Boolean = false, onClick: () -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    val dash = fg
    Row(
        Modifier.clip(shape).background(bg)
            .then(if (border != null) Modifier.border(1.dp, border, shape) else Modifier)
            .then(
                if (dashed) Modifier.drawBehind {
                    val w = 1.2.dp.toPx()
                    drawRoundRect(
                        dash, topLeft = androidx.compose.ui.geometry.Offset(w / 2, w / 2),
                        size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(18.dp.toPx()),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(
                            w, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.dp.toPx()))
                        )
                    )
                } else Modifier
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = if (small) 11.dp else 13.dp, vertical = if (small) 6.dp else 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PhIcon(icon, fg, if (small) 15.dp else 16.dp)
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = if (small) 13.sp else 14.sp, color = fg, maxLines = 1, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
    }
}

/** شريحة مادة: نقرة تفتحها، وضغطة طويلة تفتح قائمتها (مشاركة، موعد الامتحان، إعادة تسمية، نقل، حذف). */
@Composable
private fun SubjectChip(f: String, drag: ReorderState) {
    val c = AppController
    val on = c.libraryFolder?.let { subjectOf(it) } == f
    var menu by remember(f) { mutableStateOf(false) }
    var sharing by remember(f) { mutableStateOf(false) }
    var exam by remember(f) { mutableStateOf(false) }
    var renaming by remember(f) { mutableStateOf(false) }
    var moving by remember(f) { mutableStateOf(false) }
    var deletingCards by remember(f) { mutableStateOf(false) }
    var newFolder by remember(f) { mutableStateOf(false) }
    Box(Modifier.reorderSlot(drag, f).reorderHandle(drag, f) { menu = true }) {
        LibChip(
            f, R.drawable.ph_book, if (on) Lib.accent else Lib.accentSoft, if (on) Color.White else Lib.accentDeep,
            bold = on, onLongClick = { if (!drag.touching) menu = true }
        ) {
            c.libraryFolder = f
            c.libraryFilter = LibraryFilter.ALL
        }
        SubjectMenu(
            f, menu, { menu = false },
            onShare = { sharing = true }, onExam = { exam = true }, onRename = { renaming = true },
            onNewFolder = { newFolder = true }, onMove = { moving = true }, onDeleteCards = { deletingCards = true },
            onSavePdf = null
        )
    }
    if (sharing) SubjectShareDialog(f) { sharing = false }
    if (newFolder) NewSectionDialog(f) { newFolder = false }
    if (deletingCards) DeleteCardsDialog(f) { deletingCards = false }
    if (exam) ExamDateDialog(f) { exam = false }
    if (moving) MoveFolderDialog(f) { moving = false }
    if (renaming) {
        NameDialog(L("إعادة تسمية الموضوع", "Rename topic"), f, onSave = { c.renameFolder(f, it); renaming = false }, onDismiss = { renaming = false })
    }
}

@Composable
private fun LibraryHeader(
    wide: Boolean, shown: Int, onImport: () -> Unit, onSelect: () -> Unit, onSearch: () -> Unit,
    onNewMap: () -> Unit = {}, onNewCard: () -> Unit = {},
    phone: Boolean = false, onMenu: () -> Unit = {}, onNewNote: () -> Unit
) {
    val c = AppController
    val title = c.libraryFolder?.let { sectionOf(it).ifEmpty { it } } ?: filterTitle(c.libraryFilter)
    Column(
        Modifier.fillMaxWidth().padding(
            start = if (wide) 28.dp else if (phone) 6.dp else 20.dp, end = if (wide) 28.dp else if (phone) 14.dp else 20.dp,
            top = if (wide) 24.dp else if (phone) 10.dp else 16.dp, bottom = if (phone) 6.dp else 12.dp
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (phone) 4.dp else 10.dp)) {
            if (phone) IconPlainButton(R.drawable.ph_sidebar, L("القائمة", "Menu"), onClick = onMenu)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    UnderlinedTitle(title, if (wide) 40 else if (phone) 21 else 30, modifier = Modifier.weight(1f, fill = false))
                    // مشاركة المادة كاملة كملف واحد
                    c.libraryFolder?.let { f ->
                        var sharing by remember(f) { mutableStateOf(false) }
                        Spacer(Modifier.width(6.dp))
                        Box(
                            Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).clickable { sharing = true },
                            contentAlignment = Alignment.Center
                        ) { PhIcon(R.drawable.ph_export, Lib.accentDeep, 20.dp, L("مشاركة الموضوع", "Share topic")) }
                        if (sharing) SubjectShareDialog(subjectOf(f)) { sharing = false }
                    }
                }
                c.libraryFolder?.let { FolderBreadcrumb(it) }
            }
            // أيقونات بلا إطار: بحث، الإعدادات (في الهاتف)، تحديد
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                BgTaskRing()
                IconPlainButton(R.drawable.ph_search, L("بحث", "Search"), onClick = onSearch)
                // الهاتف: الإعدادات والتحديد في القائمة الجانبية
                if (!wide && !phone) {
                    IconPlainButton(R.drawable.ph_sliders, L("الإعدادات", "Settings")) { c.settingsOpen = true }
                }
                if (!phone) IconPlainButton(R.drawable.ph_check, L("تحديد", "Select"), onClick = onSelect)
            }
            NewMenuButton(onNewNote, onImport, onNewMap, onNewCard, compact = phone)
        }
    }
}

/** زر «تحديد»: يبدأ تحديد أكثر من مستند. */
@Composable
private fun SelectButton(onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier.height(44.dp).clip(shape).background(Color.White).border(1.dp, Palette.Divider, shape)
            .clickable(onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PhIcon(R.drawable.ph_check, Palette.NavyText, 18.dp)
        Spacer(Modifier.width(6.dp))
        Text(L("تحديد", "Select"), fontSize = 14.sp, color = Palette.NavyText, fontWeight = FontWeight.Medium)
    }
}

/** عنوان «المستندات» مع زر التصفية والترتيب: في سطر واحد، أو العنوان وحده وتحته الأزرار ([stacked]). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun DocsTitle(phone: Boolean, stacked: Boolean, toggle: (@Composable () -> Unit)?, sort: (@Composable () -> Unit)?) {
    @Composable
    fun title(m: Modifier) = Text(
        L("المستندات", "Documents"), fontFamily = Fonts.Display, fontWeight = FontWeight.Bold,
        fontSize = if (phone) 17.sp else 22.sp, color = Lib.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = m
    )
    if (stacked) Column(Modifier.fillMaxWidth().padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        title(Modifier)
        // إن طال النص في لغة ما ينزل الترتيب إلى سطر جديد بدل أن يُقص
        androidx.compose.foundation.layout.FlowRow(
            Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(Modifier.align(Alignment.CenterVertically)) { toggle?.invoke() }
            Box(Modifier.align(Alignment.CenterVertically)) { sort?.invoke() }
        }
    } else Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
        title(Modifier.weight(1f))
        if (toggle != null) {
            toggle()
            Spacer(Modifier.width(10.dp))
        }
        sort?.invoke()
    }
}

/** شريط وضع التحديد: العدد والإجراءات على المستندات المحددة. */
@Composable
private fun SelectionBar(
    count: Int,
    allSelected: Boolean,
    onSelectAll: () -> Unit,
    onFavorite: () -> Unit,
    onDuplicate: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    onDone: () -> Unit,
    onShare: () -> Unit = {},
    narrow: Boolean = false
) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = if (narrow) 16.dp else 20.dp, vertical = 12.dp)
            .shadow(10.dp, shape).clip(shape).background(DlgColors.card).border(1.dp, DlgColors.border, shape)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // ✕ للخروج من التحديد
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(DlgColors.secondary).clickable(onClick = onDone),
            contentAlignment = Alignment.Center
        ) { PhIcon(R.drawable.ph_close, DlgColors.sub, 16.dp, L("إنهاء التحديد", "Done selecting")) }
        Spacer(Modifier.width(10.dp))
        // الشاشة الضيقة: العدد و«تحديد الكل» فقط، والإجراءات في [SelectionDock] أسفل الشاشة
        if (narrow) FitText(
            if (count == 0) L("اختر المستندات", "Choose documents") else L("$count محدد", "{1} selected", count),
            17.sp, DlgColors.text, Modifier.weight(1f), fontWeight = FontWeight.ExtraBold
        ) else Column(Modifier.weight(1f, fill = false)) {
            Text(
                if (count == 0) L("اختر المستندات", "Choose documents") else L("$count محدد", "{1} selected", count),
                fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = DlgColors.text, maxLines = 1
            )
            Text(
                L("اضغط مطولًا ثم اسحب لتحديد المزيد", "Long-press, then drag to select more"),
                fontSize = 11.5.sp, color = DlgColors.sub, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            if (allSelected) L("إلغاء الكل", "Deselect all") else L("تحديد الكل", "Select all"),
            fontSize = 13.sp, fontWeight = FontWeight.Bold, color = DlgColors.focus, maxLines = 1,
            modifier = Modifier.clip(RoundedCornerShape(12.dp)).border(1.dp, DlgColors.border, RoundedCornerShape(12.dp))
                .clickable(onClick = onSelectAll).padding(horizontal = 12.dp, vertical = 7.dp)
        )
        if (narrow) return@Row
        Spacer(Modifier.weight(1f))
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            SelAction(R.drawable.ph_export, L("مشاركة", "Share"), count > 0, onShare)
            SelAction(R.drawable.ph_star, L("مفضلة", "Favorite"), count > 0, onFavorite)
            SelAction(R.drawable.ph_folder, L("نقل", "Move"), count > 0, onMove)
            SelAction(R.drawable.ph_copy, L("نسخة", "Duplicate"), count > 0, onDuplicate)
            Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(34.dp).background(DlgColors.border))
            SelAction(R.drawable.ph_trash, L("حذف", "Delete"), count > 0, onDelete, danger = true)
        }
    }
}

/** زر في شريط التحديد: أيقونة وتحتها اسمها. */
@Composable
internal fun SelAction(
    icon: Int, label: String, enabled: Boolean, onClick: () -> Unit, danger: Boolean = false,
    /** في الشريط السفلي: خلية بعرض محدد، والنص الطويل يصغر ليظهر كاملًا. */
    modifier: Modifier? = null
) {
    val col = (if (danger) DlgColors.danger else DlgColors.text).copy(alpha = if (enabled) 1f else 0.35f)
    Column(
        (modifier ?: Modifier).clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled, onClick = onClick)
            .then(if (modifier == null) Modifier.widthIn(min = 60.dp).padding(horizontal = 8.dp, vertical = 5.dp) else Modifier.padding(horizontal = 2.dp, vertical = 5.dp)),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        PhIcon(icon, col, 21.dp)
        Spacer(Modifier.height(3.dp))
        if (modifier != null) FitText(label, 11.5.sp, col, fontWeight = FontWeight.SemiBold)
        else Text(label, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = col, maxLines = 1)
    }
}

@Composable
private fun ImportButton(onClick: () -> Unit) {
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Palette.Navy),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
    ) {
        PhIcon(R.drawable.ph_plus, Color.White, 18.dp)
        Spacer(Modifier.width(6.dp))
        Text(L("استيراد", "Import"), fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun NewNoteButton(onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, Palette.Gold),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Palette.GoldDeep),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
    ) {
        PhIcon(R.drawable.ph_note, Palette.GoldDeep, 18.dp)
        Spacer(Modifier.width(6.dp))
        Text(L("ملاحظة جديدة", "New note"), fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun SortMenu(sort: SortMode, onSelect: (SortMode) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { open = true },
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, Lib.line),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Lib.text),
            modifier = Modifier.height(40.dp)
        ) {
            Text(L("الترتيب: ", "Sort: ") + sortLabel(sort), fontSize = 13.sp, maxLines = 1, softWrap = false)
            PhIcon(R.drawable.ph_caret_down, Palette.TextSecondary, 16.dp)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SortMode.values().forEach { m ->
                DropdownMenuItem(
                    text = {
                        Text(
                            sortLabel(m),
                            fontWeight = if (m == sort) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (m == sort) Palette.NavyText else Palette.TextPrimary
                        )
                    },
                    onClick = {
                        onSelect(m)
                        open = false
                    }
                )
            }
        }
    }
}

// ---------------------------------------------------------------- متابعة القراءة

/** صف «تابع من حيث توقفت» مع مجلدات المواد بجانبه. */
@Composable
private fun ResumeRow(resume: DocEntry?, wide: Boolean, page: androidx.compose.foundation.gestures.ScrollableState) {
    val c = AppController
    val order = c.pageFolders()
    // بدون «تابع من حيث توقفت» (كل المستندات): كل المواد بحجم صغير، وتلتف على أسطر
    if (resume == null) {
        val drag = rememberReorder(ReorderAxis.FLOW, order, page) { c.reorderPage("", it) }
        @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
        androidx.compose.foundation.layout.FlowRow(
            Modifier.fillMaxWidth().reorderBox(drag),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            order.forEach { f -> key(f) {
                FolderTile(f, c.countIn(f), c.libraryFolder == f, Modifier.reorderSlot(drag, f).reorderHandle(drag, f).width(if (wide) 150.dp else 120.dp), sections = c.childrenOf(f).size) {
                    c.libraryFolder = f
                    c.libraryFilter = LibraryFilter.ALL
                }
            } }
        }
        return
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    // جنبًا إلى جنب فقط إن اتسعت المساحة فعلًا (التابلت أفقيًا). في الأضيق (التابلت عموديًا) كانت البطاقة
    // تنضغط إلى عمود طويل فارغ ويُقطع عنوانها: هنا تأخذ العرض كله، والمواد تحتها في صف يُسحب أفقيًا.
    val sideBySide = wide && c.folders.isNotEmpty() && maxWidth >= 760.dp
    if (!sideBySide) {
        Column(Modifier.fillMaxWidth()) {
            ResumeCard(resume, wide, Modifier.fillMaxWidth()) { c.openDocument(resume.id) }
            if (wide && c.folders.isNotEmpty()) {
                Text(
                    L("المواضيع", "Topics"), fontFamily = Fonts.Display, fontWeight = FontWeight.Bold,
                    fontSize = 18.sp, color = Lib.text, modifier = Modifier.padding(top = 16.dp, bottom = 10.dp)
                )
                val rowScroll = rememberScrollState()
                val drag = rememberReorder(ReorderAxis.HORIZONTAL, order, rowScroll) { c.reorderPage("", it) }
                Row(Modifier.fillMaxWidth().horizontalScroll(rowScroll).reorderBox(drag), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    order.forEach { f -> key(f) {
                        FolderTile(f, c.countIn(f), c.libraryFolder == f, Modifier.reorderSlot(drag, f).reorderHandle(drag, f).width(130.dp), sections = c.childrenOf(f).size) {
                            c.libraryFolder = f
                            c.libraryFilter = LibraryFilter.ALL
                        }
                    } }
                }
            }
        }
        return@BoxWithConstraints
    }
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
        if (resume != null) {
            ResumeCard(resume, wide, Modifier.weight(if (wide && c.folders.isNotEmpty()) 1.25f else 1f)) { c.openDocument(resume.id) }
        }
        if (wide && c.folders.isNotEmpty()) {
            val drag = rememberReorder(ReorderAxis.HORIZONTAL, order.take(3), null) { c.reorderPage("", it) }
            Row(Modifier.weight(1f).reorderBox(drag), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                order.take(3).forEach { f -> key(f) {
                    FolderTile(f, c.countIn(f), c.libraryFolder == f, Modifier.weight(1f).reorderSlot(drag, f).reorderHandle(drag, f), sections = c.childrenOf(f).size) {
                        c.libraryFolder = f
                        c.libraryFilter = LibraryFilter.ALL
                    }
                } }
                repeat((3 - c.folders.size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    }
}

@Composable
private fun ResumeCard(entry: DocEntry, wide: Boolean, modifier: Modifier, onOpen: () -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    val total = maxOf(1, entry.pageCount)
    val page = (entry.lastPage + 1).coerceIn(1, total)
    val readMin = entry.readMs / 60_000L
    Row(
        modifier.padding(bottom = 4.dp)
            .pressScale(0.98f)
            .clip(shape)
            .background(Lib.resume)
            .border(1.dp, Lib.accent.copy(alpha = 0.45f), shape)
            .clickable(onClick = onOpen)
            .padding(horizontal = 22.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ResumeIllustration(Modifier.size(if (wide) 124.dp else 84.dp))
        Spacer(Modifier.width(22.dp))
        Column(Modifier.weight(1f)) {
            ScriptLabel(L("تابع من حيث توقفت", "continue where you left off"), Lib.accentDeep, 15)
            Text(
                entry.name, fontFamily = Fonts.Display, fontWeight = FontWeight.Bold,
                fontSize = if (wide) 30.sp else 22.sp, lineHeight = if (wide) 38.sp else 28.sp,
                color = Lib.text, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(10.dp))
            // شريط التقدم مع مقبض دائري
            val frac = page.toFloat() / total
            Box(Modifier.fillMaxWidth().height(14.dp), contentAlignment = Alignment.CenterStart) {
                Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Lib.accent.copy(alpha = 0.35f)))
                Box(Modifier.fillMaxWidth(frac).height(6.dp).clip(RoundedCornerShape(3.dp)).background(Lib.strong))
                Box(Modifier.fillMaxWidth(frac), contentAlignment = Alignment.CenterEnd) {
                    Box(Modifier.size(14.dp).clip(CircleShape).background(Lib.strong).border(2.dp, Lib.resume, CircleShape))
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    L("الصفحة $page من $total", "Page {1} of {2}", page, total) +
                        (if (readMin >= 1) " · " + L("$readMin د قراءة", "{1} min read", readMin) else ""),
                    fontSize = 13.sp, color = Lib.muted, modifier = Modifier.weight(1f)
                )
                if (wide) {
                    Box(
                        Modifier.pressScale(0.95f).clip(RoundedCornerShape(22.dp)).background(Lib.strong)
                            .clickable(onClick = onOpen).padding(horizontal = 22.dp, vertical = 12.dp)
                    ) { Text(L("متابعة القراءة", "Continue reading"), color = Lib.onStrong, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- بطاقة المستند

/** ما بين حافة البطاقة اليمنى وحافة الغلاف الظاهرة: فراغ ثم هامش الظل. */
private val COVER_GAP = 6.dp
private fun androidx.compose.ui.unit.Density.coverInset(w: Float): Float = COVER_GAP.toPx() + (w - COVER_GAP.toPx()) * Covers.M / Covers.BOX_W

/** المستند كدفتر على الرف: غلاف بلون يختاره المستخدم واسم وملصق. */
@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun DocCard(
    entry: DocEntry,
    selecting: Boolean,
    selected: Boolean,
    onToggleSelect: () -> Unit,
    onOpen: () -> Unit,
    onFavorite: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    focused: Boolean = false
) {
    var menu by remember { mutableStateOf(false) }
    var shareOpen by remember { mutableStateOf(false) }
    var coverOpen by remember { mutableStateOf(false) }
    val bg by androidx.compose.animation.animateColorAsState(
        if (selected) Lib.accentSoft else Color.Transparent, androidx.compose.animation.core.tween(Motion.ENTER), label = "doc"
    )
    // في وضع التحديد: النقر يحدد، والضغط المطول يبدأ التحديد
    // بلا قص للبطاقة: القص المستدير كان يقطع زاوية الغلاف العليا
    Column(
        modifier
            // خلفية التحديد: بهامش واحد حول الغلاف الظاهر والنص (يمين الرسم هامش للظل)
            .drawBehind {
                if (bg.alpha == 0f) return@drawBehind
                val g = (if (compact) 5.dp else 9.dp).toPx()
                drawRoundRect(
                    bg, androidx.compose.ui.geometry.Offset(-g, -g),
                    androidx.compose.ui.geometry.Size(size.width - coverInset(size.width) + 2 * g, size.height + 2 * g),
                    androidx.compose.ui.geometry.CornerRadius((if (compact) 12.dp else 18.dp).toPx())
                )
            }
            // إطار المستند المختار بالكيبورد: خارج البطاقة قليلًا كي لا يلمس النص
            .then(if (focused) Modifier.drawBehind {
                val g = 8.dp.toPx()
                drawRoundRect(
                    Lib.accent, androidx.compose.ui.geometry.Offset(-g, -g),
                    androidx.compose.ui.geometry.Size(size.width + 2 * g, size.height + 2 * g),
                    androidx.compose.ui.geometry.CornerRadius(14.dp.toPx()),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx())
                )
            } else Modifier)
            .combinedClickable(onClick = { if (selecting) onToggleSelect() else onOpen() }, onLongClick = onToggleSelect)
    ) {
        Box(Modifier.fillMaxWidth().absolutePadding(right = COVER_GAP).pressScale(0.96f)) {
            NotebookCover(entry, Modifier.fillMaxWidth())
            // ما فوق الغلاف يلزم وجهه الظاهر: هامش الظل دائمًا يمينه، حتى بالعربية
            Box(Modifier.matchParentSize().layout { m, c ->
                val p = m.measure(androidx.compose.ui.unit.Constraints.fixed((c.maxWidth * (1f - Covers.M / Covers.BOX_W)).roundToInt(), c.maxHeight))
                layout(c.maxWidth, c.maxHeight) { p.place(0, 0) }
            }) {
            androidx.compose.animation.AnimatedVisibility(
                visible = selecting,
                modifier = Modifier.align(Alignment.TopStart),
                enter = androidx.compose.animation.scaleIn(Motion.grow(), initialScale = 0.2f) + androidx.compose.animation.fadeIn(),
                exit = androidx.compose.animation.scaleOut(targetScale = 0.2f) + androidx.compose.animation.fadeOut()
            ) {
                Box(
                    Modifier.padding(8.dp).size(26.dp).clip(CircleShape)
                        .background(if (selected) Lib.strong else Color.White.copy(alpha = 0.9f))
                        .border(2.dp, if (selected) Lib.accent else Lib.line, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = selected,
                        enter = androidx.compose.animation.scaleIn(Motion.grow(), initialScale = 0.2f) + androidx.compose.animation.fadeIn(),
                        exit = androidx.compose.animation.scaleOut(targetScale = 0.2f) + androidx.compose.animation.fadeOut()
                    ) { PhIcon(R.drawable.ph_check, Lib.onStrong, 15.dp) }
                }
            }
            if (entry.favorite) {
                Box(
                    Modifier.align(Alignment.BottomStart).padding(start = 14.dp, bottom = 8.dp).size(26.dp)
                        .clip(CircleShape).background(Color.Black.copy(alpha = 0.35f))
                        .clickable(onClick = onFavorite),
                    contentAlignment = Alignment.Center
                ) { StarGlyph(filled = true, tint = Lib.accent, modifier = Modifier.size(15.dp)) }
            }
            }
        }
        Spacer(Modifier.height(if (compact) 6.dp else 10.dp))
        // النص والزر ينتهيان عند حافة الغلاف الظاهرة
        val edge = Modifier.layout { m, c ->
            val cut = coverInset(c.maxWidth.toFloat()).roundToInt()
            val p = m.measure(c.copy(minWidth = 0, maxWidth = (c.maxWidth - cut).coerceAtLeast(0)))
            layout(c.maxWidth, p.height) { p.place(0, 0) }
        }
        Row(edge, verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    entry.name, fontSize = if (compact) 12.sp else 15.sp, lineHeight = if (compact) 16.sp else 20.sp, fontWeight = FontWeight.Bold,
                    color = Lib.text, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    (if (entry.isMap) L("خريطة ذهنية", "Mind map") + " · " else "") + (
                        if (entry.lastOpened > 0L) L("فُتح ", "Opened ") + formatRelative(entry.lastOpened)
                        else L("أُضيف ", "Added ") + formatRelative(entry.addedAt)
                        ),
                    fontSize = if (compact) 10.sp else 12.sp, color = Lib.muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(if (compact) 24.dp else 30.dp)) {
                    PhIcon(R.drawable.ph_more, Lib.muted, if (compact) 16.dp else 20.dp, L("خيارات المستند", "Document options"))
                }
                DocMenu(expanded = menu, onDismiss = { menu = false }) {
                    // الرأس: غلاف المستند واسمه
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        // حجم ثابت: القائمة تقيس أبناءها مسبقًا، والغلاف لا يدعم هذا القياس
                        Box(Modifier.size(34.dp, 34.dp / Covers.ASPECT)) { NotebookCover(entry, Modifier.fillMaxWidth(), compact = true) }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f, fill = false)) {
                            Text(entry.name, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Lib.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                L("${entry.pageCount} صفحة", "{1} pages", entry.pageCount) + if (entry.folder.isNotEmpty()) " · " + folderLabel(entry.folder) else "",
                                fontSize = 12.sp, color = Lib.muted, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    // أزرار سريعة لأكثر الخيارات استعمالًا
                    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp).padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DocQuickAction(Modifier.weight(1f), L("مفضلة", "Favorite"), if (entry.favorite) R.drawable.ph_star_fill else R.drawable.ph_star, Palette.GoldDeep) { menu = false; onFavorite() }
                        DocQuickAction(Modifier.weight(1f), L("تسمية", "Rename"), R.drawable.ph_pencil) { menu = false; onRename() }
                        DocQuickAction(Modifier.weight(1f), L("نسخة", "Duplicate"), R.drawable.ph_copy) { menu = false; onDuplicate() }
                        DocQuickAction(Modifier.weight(1f), L("مشاركة", "Share"), R.drawable.ph_export) {
                            menu = false
                            if (entry.locked) AppController.say(MsgKind.ERROR, L("افتح قفل المستند أولًا", "Unlock the document first"))
                            else shareOpen = true
                        }
                    }
                    DocMenuDivider()
                    DocMenuItem(L("الغلاف والورق…", "Cover & paper…"), R.drawable.ph_palette) { menu = false; coverOpen = true }
                    DocMenuItem(
                        if (entry.folder.isEmpty()) L("نقل إلى موضوع…", "Move to topic…") else L("الموضوع: ${folderLabel(entry.folder)}…", "Topic: {1}…", folderLabel(entry.folder)),
                        R.drawable.ph_folder
                    ) { menu = false; onMove() }
                    DocMenuItem(if (entry.locked) L("إلغاء القفل", "Unlock") else L("قفل المستند", "Lock document"), R.drawable.ph_lock) {
                        menu = false; AppController.toggleLock(entry.id)
                    }
                    DocMenuDivider()
                    DocMenuItem(L("حذف", "Delete"), R.drawable.ph_trash, tint = Palette.Danger, textColor = Palette.Danger) { menu = false; onDelete() }
                }
            }
            if (shareOpen) ShareExportDialog(entry.id, background = true) { shareOpen = false }
            if (coverOpen) NotebookSettingsDialog(entry) { coverOpen = false }
        }
        // سطر بارتفاع ثابت لكل المستندات: مكان المستند «الموضوع › القسم» في «كل المستندات»، ووقت القراءة
        val line = with(androidx.compose.ui.platform.LocalDensity.current) { (if (compact) 14.sp else 16.sp).toDp() } + 2.dp
        Row(edge.padding(top = 3.dp).height(line), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                if (AppController.libraryFolder == null && entry.folder.isNotEmpty()) Text(
                    folderLabel(entry.folder), fontSize = if (compact) 9.sp else 11.sp, lineHeight = if (compact) 13.sp else 16.sp,
                    color = Lib.accentDeep, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp))
                        // على خلفية التحديد: أقوى قليلًا كي تظهر
                        .background(if (!selected) Lib.accentSoft else if (ThemeState.light) Lib.picked else androidx.compose.ui.graphics.lerp(Lib.accentSoft, Lib.accent, 0.2f))
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                )
            }
            if (entry.readMs >= 60_000L) {
                Spacer(Modifier.width(4.dp))
                ReadingTimeBadge(entry.readMs, Lib.accentDeep, if (compact) 9 else 11, showIcon = false)
            }
        }
    }
}

@Composable
private fun Thumbnail(entry: DocEntry) {
    // المستند المقفل لا تظهر صفحته الأولى في المكتبة
    if (entry.locked && entry.id !in AppController.unlocked) {
        Box(Modifier.fillMaxSize().background(Palette.Navy), contentAlignment = Alignment.Center) {
            PhIcon(R.drawable.ph_lock, Palette.Gold, 40.dp)
        }
        return
    }
    val bmp by produceState<Bitmap?>(null, entry.id) {
        value = withContext(Dispatchers.IO) {
            try {
                AppController.repo.thumbnail(entry)
            } catch (t: Throwable) {
                null
            }
        }
    }
    val b = bmp
    if (b != null) {
        val img = remember(b) { b.asImageBitmap() }
        Image(
            bitmap = img,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopCenter
        )
    } else {
        Box(Modifier.fillMaxSize().background(Palette.Ivory), contentAlignment = Alignment.Center) {
            Text("PDF", color = Palette.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

// ---------------------------------------------------------------- الحالات الفارغة

@Composable
private fun EmptyLibrary(onImport: () -> Unit, onNewMap: () -> Unit = {}, onNewCard: () -> Unit = {}, onNewNote: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        EmptyShelfArt()
        Spacer(Modifier.height(20.dp))
        Text(L("ابدأ مكتبتك", "Start your library"), style = MaterialTheme.typography.headlineMedium, color = Lib.text)
        Spacer(Modifier.height(6.dp))
        Text(
            L("استورد محاضرة أو كتابًا بصيغة PDF لتقرأه وتكتب عليه بالقلم،\nأو أنشئ ملاحظة فارغة.", "Import a lecture or book as PDF to read and write on it with your pen,\nor create a blank note."),
            fontSize = 15.sp, lineHeight = 24.sp, color = Palette.TextSecondary, textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        NewMenuButton(onNewNote, onImport, onNewMap, onNewCard)
    }
}

@Composable
private fun NoResults(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, fontSize = 15.sp, lineHeight = 24.sp, color = Palette.TextSecondary, textAlign = TextAlign.Center)
    }
}

// ---------------------------------------------------------------- تنسيق

private fun formatSize(b: Long): String =
    if (b >= 1024L * 1024L) String.format(Locale.US, "%.1f MB", b / 1048576.0)
    else String.format(Locale.US, "%d KB", maxOf(1L, b / 1024L))

private fun dayStart(t: Long): Long {
    val c = Calendar.getInstance()
    c.timeInMillis = t
    c.set(Calendar.HOUR_OF_DAY, 0)
    c.set(Calendar.MINUTE, 0)
    c.set(Calendar.SECOND, 0)
    c.set(Calendar.MILLISECOND, 0)
    return c.timeInMillis
}

private fun formatRelative(ts: Long): String {
    if (ts <= 0L) return "—"
    val d = ((dayStart(System.currentTimeMillis()) - dayStart(ts)) / 86_400_000.0).roundToInt()
    return when {
        d <= 0 -> L("اليوم", "today")
        d == 1 -> L("أمس", "yesterday")
        d < 7 -> L("قبل $d أيام", "{1} days ago", d)
        else -> SimpleDateFormat("d MMM yyyy", if (I18n.english) I18n.locale else Locale.getDefault()).format(Date(ts))
    }
}

/** المجلدات داخل المجلد المفتوح، ثم بطاقة «مجلد جديد». */
@Composable
private fun SectionFolders(subject: String, wide: Boolean) {
    val c = AppController
    var adding by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<String?>(null) }
    var moving by remember { mutableStateOf<String?>(null) }
    var sharing by remember { mutableStateOf<String?>(null) }
    val act: (FolderAct, String) -> Unit = { a, p ->
        when (a) {
            FolderAct.SHARE -> sharing = p
            FolderAct.NEW -> adding = p
            FolderAct.RENAME -> renaming = p
            FolderAct.MOVE -> moving = p
            FolderAct.DELETE -> deleting = p
        }
    }
    val tileW = if (wide) 150.dp else 120.dp
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            L("المجلدات", "Folders"), fontFamily = Fonts.Display, fontWeight = FontWeight.Bold,
            fontSize = 22.sp, color = Lib.text
        )
        val order = c.pageChildren(subject)
        val rowScroll = rememberScrollState()
        val drag = rememberReorder(ReorderAxis.HORIZONTAL, order, rowScroll) { c.reorderPage(subject, it) }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rowScroll).reorderBox(drag),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            order.forEach { path -> key(path) {
                var menu by remember(path) { mutableStateOf(false) }
                Box(Modifier.reorderSlot(drag, path).reorderHandle(drag, path) { menu = true }) {
                    FolderTile(
                        leafOf(path), c.countIn(path), c.libraryFolder == path, Modifier.width(tileW),
                        section = true, sections = c.childrenOf(path).size, pagesLeft = c.pagesLeft(path), onLongClick = { if (!drag.touching) menu = true }
                    ) {
                        c.libraryFolder = path
                        c.libraryFilter = LibraryFilter.ALL
                    }
                    FolderMenu(menu, { menu = false }, path, act)
                }
            } }
            // بطاقة «مجلد جديد» بإطار متقطع
            Column(
                Modifier.width(tileW).pressScale(0.95f).clip(RoundedCornerShape(14.dp))
                    .clickable { adding = subject }.padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(1.3f).drawBehind {
                        val sw = 2.dp.toPx()
                        drawRoundRect(
                            Lib.muted, topLeft = androidx.compose.ui.geometry.Offset(sw, sw),
                            size = androidx.compose.ui.geometry.Size(size.width - 2 * sw, size.height - 2 * sw),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(10.dp.toPx()),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(
                                sw, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 5.dp.toPx()))
                            )
                        )
                    },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.Add, null, tint = Lib.muted, modifier = Modifier.size(30.dp))
                }
                Spacer(Modifier.height(6.dp))
                Text(L("مجلد جديد", "New folder"), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Lib.text, maxLines = 1)
                Text(L("داخل ${leafOf(subject)}", "in {1}", leafOf(subject)), fontSize = 12.sp, color = Lib.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    adding?.let { p -> NewSectionDialog(p) { adding = null } }
    moving?.let { p -> MoveFolderDialog(p) { moving = null } }
    renaming?.let { r ->
        NameDialog(L("إعادة تسمية المجلد", "Rename folder"), leafOf(r), onSave = { c.renameFolder(r, it); renaming = null }, onDismiss = { renaming = null })
    }
    deleting?.let { d -> DeleteSectionDialog(d) { deleting = null } }
    sharing?.let { f -> SubjectShareDialog(f) { sharing = null } }
}

/** نافذة «مجلد جديد» داخل مادة أو مجلد. */
@Composable
fun NewSectionDialog(subject: String, onDismiss: () -> Unit) {
    val c = AppController
    var name by remember { mutableStateOf("") }
    fun create() { if (name.isNotBlank()) { c.addSection(subject, name); onDismiss() } }
    AppDialog(
        icon = R.drawable.ph_folder,
        title = L("مجلد جديد", "New folder"),
        subtitle = L("داخل ${leafOf(subject)}", "Inside {1}", leafOf(subject)),
        confirm = L("إنشاء", "Create"),
        confirmEnabled = name.isNotBlank(),
        onConfirm = { create() },
        onDismiss = onDismiss
    ) {
        DlgTextField(name, { name = it.replace("/", "") }, L("اسم المجلد", "Folder name"), onDone = { create() })
    }
}

/** تأكيد حذف مجلد: مستنداته ومجلداته ترجع إلى المجلد الأب. */
@Composable
private fun DeleteSectionDialog(path: String, onDismiss: () -> Unit) {
    val c = AppController
    val parent = leafOf(parentOf(path))
    val n = c.countIn(path)
    val kids = c.childrenOf(path).size
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L("حذف مجلد «${leafOf(path)}»؟", "Delete folder “{1}”?", leafOf(path))) },
        text = {
            Text(
                if (n == 0 && kids == 0) L("المجلد فارغ.", "The folder is empty.")
                else L("لن يُحذف ما بداخله ($n مستند)، سيرجع إلى «$parent».", "What’s inside ({1} documents) won’t be deleted; it returns to “{2}”.", n, parent)
            )
        },
        confirmButton = {
            TextButton(onClick = { c.deleteFolderWithUndo(path); onDismiss() }) {
                Text(L("حذف المجلد", "Delete folder"), color = Palette.Danger)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L("إلغاء", "Cancel")) } }
    )
}

/** «خارج المجلدات» / «الكل N» داخل المجلد. */
@Composable
private fun SectionDocsToggle(subject: String) {
    val c = AppController
    DocsToggle(
        L("خارج المجلدات", "Not in a folder"), !c.subjectShowAll, { c.subjectShowAll = false },
        L("الكل ${c.countIn(subject)}", "All {1}", c.countIn(subject)), { c.subjectShowAll = true }
    )
}

/** زر من جزأين: الأول (leftSel) أو الثاني. */
@Composable
private fun DocsToggle(left: String, leftSel: Boolean, onLeft: () -> Unit, right: String, onRight: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.clip(shape).background(Lib.card).border(1.dp, Lib.line, shape).padding(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        @Composable
        fun seg(label: String, sel: Boolean, onClick: () -> Unit) {
            Text(
                label, fontSize = 13.sp, maxLines = 1,
                fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                color = if (sel) Color.White else Lib.text,
                modifier = Modifier.clip(shape).background(if (sel) Lib.accentDeep else Color.Transparent)
                    .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
        seg(left, leftSel, onLeft)
        seg(right, !leftSel, onRight)
    }
}

/** مسار المجلد: المكتبة › المادة › مجلد › … (كل جزء قابل للضغط). */
@Composable
private fun FolderBreadcrumb(folder: String) {
    val c = AppController
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp).horizontalScroll(rememberScrollState())) {
        @Composable
        fun part(label: String, last: Boolean, onClick: () -> Unit) {
            Text(
                label, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (last) Lib.text else Lib.accentDeep,
                fontWeight = if (last) FontWeight.Bold else FontWeight.Normal,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(enabled = !last, onClick = onClick)
                    .padding(horizontal = 2.dp, vertical = 2.dp)
            )
        }
        @Composable
        fun sep() = Text(" › ", fontSize = 13.sp, color = Lib.muted)
        part(L("المكتبة", "Library"), false) { c.libraryFolder = null }
        val parts = folder.split('/')
        parts.forEachIndexed { i, name ->
            sep()
            val p = parts.take(i + 1).joinToString("/")
            part(name, i == parts.lastIndex) { c.libraryFolder = p }
        }
    }
}


/** قائمة خيارات المستند بنمط بطاقات المكتبة: زوايا مستديرة وحد رفيع وأيقونات متسقة. */
@Composable
private fun DocMenu(expanded: Boolean, onDismiss: () -> Unit, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    DropdownMenu(
        expanded = expanded, onDismissRequest = onDismiss,
        shape = RoundedCornerShape(16.dp), containerColor = Lib.card,
        shadowElevation = 8.dp,
        modifier = Modifier.width(300.dp).padding(horizontal = 6.dp),
        content = content
    )
}

@Composable
private fun DocMenuItem(label: String, icon: Int, tint: Color = Lib.muted, textColor: Color = Lib.text, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PhIcon(icon, tint, 19.dp)
        Spacer(Modifier.width(14.dp))
        Text(label, fontSize = 15.sp, color = textColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun DocMenuDivider() {
    Box(Modifier.padding(horizontal = 10.dp, vertical = 4.dp).fillMaxWidth().height(1.dp).background(Lib.line))
}

/** زر سريع مربع في رأس قائمة المستند: أيقونة وتحتها اسم قصير. */
@Composable
private fun DocQuickAction(modifier: Modifier, label: String, icon: Int, tint: Color = Lib.text, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).background(Lib.accentSoft.copy(alpha = if (ThemeState.light) 0.6f else 0.5f))
            .clickable(onClick = onClick).padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        PhIcon(icon, tint, 20.dp)
        Spacer(Modifier.height(5.dp))
        Text(label, fontSize = 12.sp, color = Lib.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** إعادة تسمية مستند (من المكتبة أو من قائمة التبويب). */
@Composable
internal fun RenameDocDialog(id: String, current: String, onDismiss: () -> Unit) {
    var name by remember(id) { mutableStateOf(current) }
    fun save() { if (name.isNotBlank()) { AppController.rename(id, name); onDismiss() } }
    AppDialog(
        icon = R.drawable.ph_pencil,
        title = L("إعادة تسمية المستند", "Rename document"),
        subtitle = current,
        confirm = L("حفظ", "Save"),
        confirmEnabled = name.isNotBlank(),
        onConfirm = { save() },
        onDismiss = onDismiss
    ) {
        DlgTextField(name, { name = it }, L("اسم المستند", "Document name"), onDone = { save() })
    }
}

/**
 * التحديد بالسحب فوق الأغلفة: ضغط مطوّل على مستند ثم سحب دون رفع الإصبع، أو (أثناء التحديد) سحب أفقي يبدأ فوق مستند.
 * يُحدَّد كل ما بين المستند الأول والمستند تحت الإصبع، فالرجوع يلغي تحديد ما تجاوزه. قرب الحافتين تتمرر القائمة وحدها.
 */
private fun Modifier.dragToSelect(
    grid: androidx.compose.foundation.lazy.grid.LazyGridState,
    ids: List<String>,
    selected: androidx.compose.runtime.snapshots.SnapshotStateList<String>,
    selecting: Boolean,
    onStart: () -> Unit
): Modifier = composed {
    val scope = rememberCoroutineScope()
    val idsNow by androidx.compose.runtime.rememberUpdatedState(ids)
    val selectingNow by androidx.compose.runtime.rememberUpdatedState(selecting)
    pointerInput(grid) {
        fun hit(p: Offset): Int {
            val info = grid.layoutInfo.visibleItemsInfo.firstOrNull {
                p.x >= it.offset.x && p.x < it.offset.x + it.size.width && p.y >= it.offset.y && p.y < it.offset.y + it.size.height
            } ?: return -1
            return idsNow.indexOf(info.key as? String ?: return -1)
        }
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
            val anchor = hit(down.position)
            if (anchor < 0) return@awaitEachGesture
            val slop = viewConfiguration.touchSlop
            var start = false
            var last = down.position
            // ننتظر: ضغط مطوّل دون حركة، أو (أثناء التحديد) سحب أفقي أولًا
            val decided = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull false
                    if (!ch.pressed) return@withTimeoutOrNull false
                    val d = ch.position - down.position
                    if (d.getDistance() > slop) {
                        return@withTimeoutOrNull if (selectingNow && kotlin.math.abs(d.x) > kotlin.math.abs(d.y)) { last = ch.position; true } else false
                    }
                }
                @Suppress("UNREACHABLE_CODE") false
            }
            when (decided) {
                false -> return@awaitEachGesture
                null -> start = true      // ضغط مطوّل: يحدد المستند نفسه زر الضغط المطوّل في البطاقة
                true -> start = true
            }
            if (!start) return@awaitEachGesture
            onStart()
            val anchorId = idsNow.getOrNull(anchor) ?: return@awaitEachGesture
            val base = selected.toSet() - anchorId
            fun apply(p: Offset) {
                val cur = hit(p)
                if (cur < 0) return
                val lo = minOf(anchor, cur); val hi = maxOf(anchor, cur)
                val want = base + idsNow.subList(lo, hi + 1)
                selected.removeAll { it !in want }
                want.forEach { if (it !in selected) selected.add(it) }
            }
            if (decided == true) apply(last)
            // تمرير تلقائي قرب الحافتين
            var auto: kotlinx.coroutines.Job? = null
            val edge = 64.dp.toPx()
            while (true) {
                val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                if (!ch.pressed) break
                ch.consume()
                last = ch.position
                apply(last)
                val h = size.height
                val dir = when {
                    last.y > h - edge - SelectionDockState.space.toPx() -> 1f
                    last.y < edge -> -1f
                    else -> 0f
                }
                if (dir != 0f && auto?.isActive != true) {
                    auto = scope.launch {
                        while (true) {
                            val d2 = if (last.y > size.height - edge - SelectionDockState.space.toPx()) 1f else if (last.y < edge) -1f else 0f
                            if (d2 == 0f) break
                            grid.scrollBy(d2 * 18.dp.toPx())
                            apply(last)
                            kotlinx.coroutines.delay(16)
                        }
                    }
                }
            }
            auto?.cancel()
        }
    }
}

/** حذف مادة: «المادة فقط» (مستنداتها تبقى) أو «كل ما بداخلها» (المحدد تلقائيًا)، مع تراجع 10 ثوانٍ في الحالتين. */
@Composable
private fun DeleteSubjectDialog(name: String, onDismiss: () -> Unit) {
    val c = AppController
    var everything by remember { mutableStateOf(true) }
    val docs = c.library.filter { inFolder(it.folder, name) }
    val maps = docs.count { it.isMap }
    val files = docs.size - maps
    var cards by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(name) {
        // بطاقات المستندات المقفلة لا تُجمع، فتُحسب مع بطاقاتها بلا ملف فقط
        cards = CardDeck.collect(name).size
    }
    AppDialog(
        icon = R.drawable.ph_trash,
        title = L("حذف الموضوع «$name»؟", "Delete topic “{1}”?", name),
        subtitle = L("اختر ماذا يحدث لما بداخلها", "Choose what happens to what’s inside it"),
        confirm = if (everything) L("حذف كل شيء", "Delete everything") else L("حذف", "Delete"),
        danger = true,
        onConfirm = {
            onDismiss()
            if (everything) c.deleteSubjectEverything(name) else c.deleteFolderWithUndo(name)
        },
        onDismiss = onDismiss
    ) {
        SubjectDeleteOption(
            L("حذف الموضوع فقط", "Delete the topic only"),
            L("المستندات تنتقل إلى «كل المستندات»، والبطاقات والخرائط الذهنية تبقى في «بلا موضوع»", "Documents move to All documents, cards and mind maps stay in “No topic”"),
            !everything, danger = false
        ) { everything = false }
        Spacer(Modifier.height(10.dp))
        SubjectDeleteOption(
            L("حذف كل ما بداخلها", "Delete everything inside it"),
            L("يُحذف مع الموضوع:", "These are deleted with the topic:"),
            everything, danger = true
        ) {
            everything = true
        }
        Row(Modifier.padding(start = 46.dp, top = 6.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SubjectDeletePill(R.drawable.ph_note, L("$files مستند", "{1} documents", files))
            SubjectDeletePill(R.drawable.ph_cards, cards?.let { L("$it بطاقة", "{1} cards", it) } ?: "…")
            SubjectDeletePill(R.drawable.ph_mindmap, L("$maps خريطة ذهنية", "{1} mind maps", maps))
        }
        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            PhIcon(R.drawable.ph_undo, DlgColors.sub, 14.dp)
            Spacer(Modifier.width(6.dp))
            Text(L("يمكنك التراجع خلال 10 ثوانٍ", "You can undo it for 10 seconds"), fontSize = 12.sp, color = DlgColors.sub)
        }
    }
}

@Composable
private fun SubjectDeleteOption(title: String, desc: String, selected: Boolean, danger: Boolean, onClick: () -> Unit) {
    val accent = if (danger) DlgColors.danger else DlgColors.focus
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape)
            .background(if (selected) accent.copy(alpha = 0.08f) else Color.Transparent)
            .border(1.5.dp, if (selected) accent else DlgColors.border, shape)
            .clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        androidx.compose.material3.RadioButton(
            selected = selected, onClick = onClick,
            colors = androidx.compose.material3.RadioButtonDefaults.colors(selectedColor = accent, unselectedColor = DlgColors.sub)
        )
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = DlgColors.text)
            Text(desc, fontSize = 12.sp, color = DlgColors.sub)
        }
    }
}

@Composable
private fun SubjectDeletePill(icon: Int, label: String) {
    Row(
        Modifier.clip(RoundedCornerShape(9.dp)).background(DlgColors.secondary).padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PhIcon(icon, DlgColors.text, 14.dp)
        Spacer(Modifier.width(5.dp))
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = DlgColors.text, maxLines = 1)
    }
}
