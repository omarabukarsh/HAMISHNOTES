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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.drawWithContent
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
import androidx.compose.runtime.getValue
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
    ) { picked: List<Uri> ->
        // عدة ملفات (PDF وعروض PowerPoint معًا) تفتح نافذة المراجعة: مستند واحد أم كل ملف وحده، مع الأغلفة.
        // ملف واحد يُستورد مباشرة؛ العرض يُحوَّل إلى PDF داخل التطبيق
        when {
            picked.size > 1 -> ComposeImport.pdfs = picked
            picked.size == 1 && c.isPresentationUri(picked[0]) -> c.importPresentations(picked)
            picked.size == 1 -> c.importDocuments(picked)
        }
    }
    val mimes = remember {
        (DocType.values().filter { it.supported }.map { it.mime } + Presentations.mimes).distinct().toTypedArray()
    }
    val startImport: () -> Unit = { picker.launch(mimes) }

    var renameTarget by remember { mutableStateOf<DocEntry?>(null) }
    var deleteTarget by remember { mutableStateOf<DocEntry?>(null) }
    var moveTarget by remember { mutableStateOf<DocEntry?>(null) }
    var showNewNote by remember { mutableStateOf(false) }
    var showNewMap by remember { mutableStateOf(false) }
    var showNewCard by remember { mutableStateOf(false) }
    // تحديد أكثر من مستند (MyNotes Pro)
    var selecting by remember { mutableStateOf(false) }
    val selected = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    var moveMany by remember { mutableStateOf(false) }
    var shareMany by remember { mutableStateOf(false) }
    var deleteMany by remember { mutableStateOf(false) }

    val query = c.libraryQuery.trim()
    val folder = c.libraryFolder
    val base = c.library.toList().filter {
        (query.isEmpty() || it.name.contains(query, ignoreCase = true)) && when {
            folder == null -> true
            // داخل مجلد المادة: «بلا قسم» فقط، أو كل مستنداتها مع أقسامها (أو عند البحث)
            '/' !in folder && !c.subjectShowAll && query.isEmpty() && c.sectionsOf(folder).isNotEmpty() -> it.folder == folder
            else -> inFolder(it.folder, folder)
        }
    }
    // أقسام المادة المفتوحة (تظهر كمجلدات فوق المستندات)
    val openSections: List<String> =
        if (folder != null && '/' !in folder && query.isEmpty()) c.sectionsOf(folder) else emptyList()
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

    BoxWithConstraints(Modifier.fillMaxSize().background(Lib.bg)) {
        val wide = maxWidth >= 840.dp
        Row(Modifier.fillMaxSize()) {
            if (wide) Spine()
            Column(Modifier.weight(1f).fillMaxHeight()) {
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
                            onFavorite = {
                                val list = c.library.filter { it.id in selected }
                                val allFav = list.all { it.favorite }
                                list.filter { it.favorite == allFav }.forEach { c.toggleFavorite(it.id) }
                            },
                            onDuplicate = { c.library.filter { it.id in selected }.forEach { c.duplicate(it) }; selected.clear(); selecting = false },
                            onMove = { moveMany = true },
                            onDelete = { deleteMany = true },
                            onDone = { selected.clear(); selecting = false },
                            onShare = { shareMany = true }
                        )
                    } else {
                        LibraryHeader(
                            wide, docs.size, startImport, onSelect = { selecting = true },
                            onNewMap = { showNewMap = true }, onNewCard = { showNewCard = true }
                        ) { showNewNote = true }
                    }
                }
                if (!wide) FilterRow()
                c.libraryFolder?.let { f ->
                    ExamPlanCard(f)
                    SubjectCardsButton(f)
                }
                if (c.importing) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = Lib.accent)
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        !c.libraryLoaded -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                            CircularProgressIndicator(color = Palette.NavyText)
                        }
                        c.library.isEmpty() -> EmptyLibrary(startImport, { showNewMap = true }, { showNewCard = true }) { showNewNote = true }
                        docs.isEmpty() && (openSections.isEmpty() || query.isNotEmpty()) -> NoResults(
                            if (folder != null && query.isEmpty() && c.libraryFilter != LibraryFilter.FAVORITES)
                                L("لا توجد مستندات هنا بعد. انقلها من قائمة أي مستند «نقل إلى مادة».", "No documents here yet. Move one here with “Move to subject” in any document’s menu.")
                            else if (c.libraryFilter == LibraryFilter.FAVORITES && query.isEmpty())
                                L("لا توجد مستندات مفضلة بعد. اختر «إضافة إلى المفضلة» من قائمة أي مستند.", "No favorites yet. Choose “Add to favorites” from any document’s menu.")
                            else
                                L("لا يوجد مستند باسم «$query»", "No document named “$query”")
                        )
                        else -> LazyVerticalGrid(
                            columns = GridCells.Adaptive(if (wide) 164.dp else 140.dp),
                            contentPadding = PaddingValues(start = 28.dp, end = 28.dp, top = 8.dp, bottom = 32.dp),
                            horizontalArrangement = Arrangement.spacedBy(24.dp),
                            verticalArrangement = Arrangement.spacedBy(26.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            if (resume != null || (wide && c.libraryFolder == null && c.folders.isNotEmpty() && query.isEmpty())) {
                                item(key = "resume", span = { GridItemSpan(maxLineSpan) }) {
                                    ResumeRow(resume, wide)
                                }
                            }
                            // داخل مجلد المادة: أقسامها كمجلدات، ثم زر «قسم جديد»
                            if (folder != null && '/' !in folder && query.isEmpty()) {
                                item(key = "sections", span = { GridItemSpan(maxLineSpan) }) {
                                    SectionFolders(folder, openSections, wide)
                                }
                            }
                            item(key = "docs-title", span = { GridItemSpan(maxLineSpan) }) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                                    Text(
                                        L("المستندات", "Documents"), fontFamily = Fonts.Display, fontWeight = FontWeight.Bold,
                                        fontSize = 22.sp, color = Lib.text, modifier = Modifier.weight(1f)
                                    )
                                    if (openSections.isNotEmpty()) {
                                        SectionDocsToggle(folder ?: "")
                                        Spacer(Modifier.width(10.dp))
                                    }
                                    if (c.libraryFilter != LibraryFilter.RECENT) SortMenu(c.librarySort) { c.librarySort = it }
                                }
                            }
                            if (docs.isEmpty()) {
                                item(key = "docs-empty", span = { GridItemSpan(maxLineSpan) }) {
                                    Text(
                                        L("كل مستندات المادة داخل أقسامها", "All of this subject’s documents are in its sections"),
                                        fontSize = 14.sp, color = Lib.muted
                                    )
                                }
                            }
                            items(docs, key = { it.id }) { e ->
                                DocCard(
                                    modifier = Modifier.animateItem(),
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
    }

    val rt = renameTarget
    if (rt != null) {
        var name by remember(rt.id) { mutableStateOf(rt.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text(L("إعادة تسمية المستند", "Rename document")) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    c.rename(rt.id, name)
                    renameTarget = null
                }) { Text(L("حفظ", "Save")) }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text(L("إلغاء", "Cancel")) }
            }
        )
    }

    ComposeImportHost(initialFolder = c.libraryFolder.orEmpty())
    if (showNewMap) NewMapDialog(initialFolder = c.libraryFolder.orEmpty()) { showNewMap = false }
    if (showNewCard) NewLooseCardDialog(initialFolder = c.libraryFolder.orEmpty()) { showNewCard = false }
    CardDeck.openDeck?.let { d -> DeckDialog(if (d == CardDeck.ALL) null else d) { CardDeck.openDeck = null } }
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
        val list = c.library.filter { it.id in selected }
        AlertDialog(
            onDismissRequest = { deleteMany = false },
            title = { Text(L("حذف ${list.size} مستندات؟", "Delete ${list.size} documents?")) },
            text = { Text(L("ستُحذف المستندات المحددة وكل الكتابة عليها نهائيًا، ولا يمكن التراجع.", "The selected documents and everything written on them will be deleted permanently. This cannot be undone.")) },
            confirmButton = {
                TextButton(onClick = {
                    list.forEach { c.delete(it) }
                    deleteMany = false
                    selected.clear()
                    selecting = false
                }) { Text(L("حذف", "Delete"), color = Palette.Danger) }
            },
            dismissButton = { TextButton(onClick = { deleteMany = false }) { Text(L("إلغاء", "Cancel")) } }
        )
    }

    val mt = moveTarget
    if (mt != null) {
        MoveToFolderDialog(listOf(mt), onDismiss = { moveTarget = null })
    }

    val dt = deleteTarget
    if (dt != null) {
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(L("حذف المستند؟", "Delete document?")) },
            text = { Text(L("سيتم حذف «${dt.name}» وكل الكتابة عليه نهائيًا، ولا يمكن التراجع.", "“${dt.name}” and everything written on it will be deleted permanently. This cannot be undone.")) },
            confirmButton = {
                TextButton(onClick = {
                    c.delete(dt)
                    deleteTarget = null
                }) { Text(L("حذف", "Delete"), color = Palette.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text(L("إلغاء", "Cancel")) }
            }
        )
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
private fun docsCount(n: Int): String = when {
    n == 0 -> L("لا مستندات", "No documents")
    n == 1 -> L("مستند واحد", "1 document")
    n == 2 -> L("مستندان", "2 documents")
    n % 100 in 3..10 -> L("$n مستندات", "$n documents")
    else -> L("$n مستندًا", "$n documents")
}

private fun pagesCount(n: Int): String = when {
    n == 1 -> L("صفحة واحدة", "1 page")
    n == 2 -> L("صفحتان", "2 pages")
    n % 100 in 3..10 -> L("$n صفحات", "$n pages")
    else -> L("$n صفحة", "$n pages")
}

// ---------------------------------------------------------------- الكعب (الشريط الجانبي)

@Composable
private fun Spine() {
    val c = AppController
    val favCount = c.library.count { it.favorite }
    Column(
        Modifier.width(248.dp).fillMaxHeight().background(Lib.side)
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
        Spacer(Modifier.height(22.dp))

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

        // المواد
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
            FolderSection()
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
            Text(L("جرّب Premium", "Try Premium"), fontFamily = Fonts.Display, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Lib.text, maxLines = 1)
            Text(L("${Premium.TRIAL_DAYS} أيام مجانًا", "${Premium.TRIAL_DAYS} days free"), fontSize = 12.sp, color = Lib.muted, maxLines = 1)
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
    sub: String? = null,
    filled: Boolean = false,
    tint: Color = Lib.text,
    folderIcon: Boolean = false,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    val bg by androidx.compose.animation.animateColorAsState(
        if (selected) Lib.accentSoft else Color.Transparent, androidx.compose.animation.core.tween(Motion.ENTER), label = "spine"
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
            if (sub != null) Text(sub, fontSize = 11.sp, color = Lib.exam, fontWeight = FontWeight.Bold)
        }
        if (count != null) Text("$count", fontSize = 13.sp, color = Lib.muted)
    }
}

/** زر «بحث داخل النصوص» ونافذته. */
@Composable
private fun TextSearchButton() {
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(24.dp)
    Row(
        Modifier.height(48.dp).pressScale(0.96f).clip(shape).background(Lib.card).border(1.dp, Lib.line, shape)
            .clickable { open = true }.padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PhIcon(R.drawable.ph_search_all, Lib.text, 19.dp)
        Spacer(Modifier.width(6.dp))
        Text(L("داخل النصوص", "In text"), fontSize = 14.sp, color = Lib.text, maxLines = 1, softWrap = false)
    }
    if (open) LibrarySearchDialog(onDismiss = { open = false })
}

@Composable
private fun LibrarySearchDialog(onDismiss: () -> Unit) {
    val c = AppController
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<AppController.LibraryHit>?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun run() {
        if (q.isBlank()) return
        busy = true
        scope.launch {
            results = c.searchLibrary(q)
            busy = false
        }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        androidx.compose.material3.Surface(
            Modifier.fillMaxWidth(0.82f).heightIn(min = 300.dp, max = 680.dp),
            shape = RoundedCornerShape(22.dp), color = Palette.Ivory
        ) {
            Column(Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        L("بحث داخل نصوص المكتبة", "Search inside library text"), fontFamily = Fonts.Display, fontWeight = FontWeight.Bold,
                        fontSize = 20.sp, color = Palette.NavyText, modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss) { PhIcon(R.drawable.ph_close, Palette.TextSecondary, 20.dp, L("إغلاق", "Close")) }
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = q, onValueChange = { q = it }, singleLine = true,
                        placeholder = { Text(L("كلمة أو جملة، عربي أو إنجليزي", "A word or phrase, Arabic or English")) },
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { run() }),
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { run() }, colors = ButtonDefaults.buttonColors(containerColor = Palette.Navy)) { Text(L("بحث", "Search")) }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    L("يشمل الصفحات التي قُرئ نصها. المستندات المستوردة تُقرأ تلقائيًا في الخلفية.", "Covers pages whose text has been read. Imported documents are read automatically in the background."),
                    fontSize = 12.sp, color = Palette.TextSecondary
                )
                Spacer(Modifier.height(10.dp))
                val r = results
                when {
                    busy -> LinearProgressIndicator(Modifier.fillMaxWidth(), color = Palette.Gold)
                    r == null -> {}
                    r.isEmpty() -> Text(L("لا نتائج", "No results"), color = Palette.TextSecondary)
                    else -> {
                        Text(L("${r.size} نتيجة", "${r.size} results"), fontSize = 13.sp, color = Palette.TextSecondary)
                        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth()) {
                            items(r.size) { i ->
                                val h = r[i]
                                Column(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            c.openAt(h.docId, h.page, q.trim())
                                            onDismiss()
                                        }
                                        .padding(horizontal = 10.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        L("${h.docName} — صفحة ${h.page + 1}", "${h.docName} — page ${h.page + 1}"), fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold, color = Palette.NavyText, maxLines = 1
                                    )
                                    Text(
                                        emphasized(h.snippet, listOf(q.trim())), fontSize = 14.sp,
                                        lineHeight = 21.sp, color = Palette.TextPrimary, maxLines = 3
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** قائمة المواد في الشريط الجانبي: اختيار، إضافة، إعادة تسمية، حذف. */
@Composable
private fun FolderSection() {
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
        Text(L("المواد", "SUBJECTS"), color = Lib.muted, fontSize = 12.sp, letterSpacing = 1.5.sp, modifier = Modifier.weight(1f).padding(start = 8.dp))
        Text(
            L("+ مادة", "+ Subject"), color = Lib.accentDeep, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { adding = true }
                .padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
    if (c.folders.isEmpty()) {
        Text(
            L("رتّب مستنداتك حسب المادة: أضف مادة، ثم «نقل إلى مادة» من قائمة أي مستند.", "Organize documents by subject: add a subject, then “Move to subject” from any document’s menu."),
            color = Lib.muted, fontSize = 12.sp, lineHeight = 18.sp,
            modifier = Modifier.padding(top = 4.dp, start = 4.dp)
        )
    }
    var examFor by remember { mutableStateOf<String?>(null) }
    var sectionFor by remember { mutableStateOf<String?>(null) }
    c.folders.toList().forEach { f ->
        var menu by remember(f) { mutableStateOf(false) }
        val subs = c.sectionsOf(f)
        val open = f in c.expandedSubjects
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // سهم فتح/طي أقسام المادة (مكانه محجوز لكل المواد لتبقى متحاذية)
                Box(
                    Modifier.size(20.dp, 46.dp).clip(RoundedCornerShape(6.dp))
                        .then(if (subs.isNotEmpty()) Modifier.clickable { c.toggleSubjectExpanded(f) } else Modifier),
                    contentAlignment = Alignment.Center
                ) {
                    if (subs.isNotEmpty()) Icon(
                        Icons.Filled.KeyboardArrowDown, L("الأقسام", "Sections"), tint = Lib.muted,
                        modifier = Modifier.size(18.dp).rotate(if (open) 0f else if (I18n.english) -90f else 90f)
                    )
                }
                Box(Modifier.weight(1f)) {
                    SpineItem(
                        f, R.drawable.ph_folder, c.countIn(f), c.libraryFolder == f,
                        onLongClick = { menu = true }, sub = c.daysToExam(f)?.let { examLabel(it) }, folderIcon = true
                    ) {
                        c.libraryFolder = f
                        c.libraryFilter = LibraryFilter.ALL
                    }
                }
            }
            if (open) subs.forEach { path ->
                var smenu by remember(path) { mutableStateOf(false) }
                Box(Modifier.padding(start = 40.dp)) {
                    SpineItem(
                        sectionOf(path), R.drawable.ph_folder, c.countIn(path), c.libraryFolder == path,
                        onLongClick = { smenu = true }
                    ) {
                        c.libraryFolder = path
                        c.libraryFilter = LibraryFilter.ALL
                    }
                    DropdownMenu(expanded = smenu, onDismissRequest = { smenu = false }) {
                        DropdownMenuItem(text = { Text(L("إعادة تسمية", "Rename")) }, onClick = { smenu = false; renaming = path })
                        DropdownMenuItem(
                            text = { Text(L("حذف القسم (تبقى المستندات)", "Delete section (documents stay)"), color = Palette.Danger) },
                            onClick = { smenu = false; c.deleteFolder(path) }
                        )
                    }
                }
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(L("قسم جديد…", "New section…")) }, onClick = { menu = false; sectionFor = f })
                DropdownMenuItem(text = { Text(L("حفظ ملخص المادة كاملة (PDF)", "Save the whole subject summary (PDF)")) }, onClick = {
                    menu = false
                    exportFolder = f
                    val safeF = f.replace(Regex("[\\\\/:*?\"<>|]"), "-")
                    saver.launch(L("ملخص مادة $safeF.pdf", "Subject summary $safeF.pdf"))
                })
                DropdownMenuItem(text = { Text(L("بطاقات المادة", "Subject cards")) }, onClick = { menu = false; CardDeck.openDeck = f })
                DropdownMenuItem(text = { Text(L("موعد الامتحان…", "Exam date…")) }, onClick = { menu = false; examFor = f })
                DropdownMenuItem(text = { Text(L("إعادة تسمية", "Rename")) }, onClick = { menu = false; renaming = f })
                DropdownMenuItem(
                    text = { Text(L("حذف المادة (تبقى المستندات)", "Delete subject (documents stay)"), color = Palette.Danger) },
                    onClick = { menu = false; c.deleteFolder(f) }
                )
            }
        }
    }
    examFor?.let { f -> ExamDateDialog(f) { examFor = null } }
    sectionFor?.let { f -> NewSectionDialog(f) { sectionFor = null } }
    if (adding) {
        NameDialog(L("مادة جديدة", "New subject"), "", onSave = { c.addFolder(it); adding = false }, onDismiss = { adding = false })
    }
    val r = renaming
    if (r != null) {
        NameDialog(if ('/' in r) L("إعادة تسمية القسم", "Rename section") else L("إعادة تسمية المادة", "Rename subject"), sectionOf(r).ifEmpty { r }, onSave = { c.renameFolder(r, it); renaming = null }, onDismiss = { renaming = null })
    }
}

/** «امتحان بعد N يومًا» بكلمات قصيرة. */
fun examLabel(days: Long): String = when (days) {
    0L -> L("الامتحان اليوم", "Exam today")
    1L -> L("الامتحان غدًا", "Exam tomorrow")
    else -> L("الامتحان بعد $days يومًا", "Exam in $days days")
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
                    L("موعد امتحان $folder", "$folder exam date"),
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
            Text(L("بطاقات المادة", "Subject cards"), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White)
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
                Text(L("المادة", "Subject"), fontSize = 13.sp, color = Palette.TextSecondary)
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
private fun ExamPlanCard(folder: String) {
    val c = AppController
    var picking by remember { mutableStateOf(false) }
    val days = c.daysToExam(folder)
    val left = c.pagesLeft(folder)
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 4.dp).clip(shape)
            .background(Palette.GoldSoft).border(1.dp, Palette.Gold.copy(alpha = 0.5f), shape)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PhIcon(R.drawable.ph_timer, Palette.GoldDeep, 22.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            if (days == null) {
                Text(
                    L("حدد موعد امتحان المادة لترى خطتك اليومية", "Set the exam date to see your daily plan"),
                    fontSize = 14.sp, color = Palette.NavyText, fontWeight = FontWeight.Medium
                )
            } else {
                Text(examLabel(days), fontSize = 16.sp, color = Palette.NavyText, fontWeight = FontWeight.Bold)
                val perDay = if (left <= 0) 0 else ((left + days) / (days + 1)).toInt().coerceAtLeast(1)
                Text(
                    if (left <= 0) L("وصلت إلى آخر صفحة في كل مستندات المادة، ركّز على المراجعة", "You reached the last page of every document, focus on review")
                    else L("باقي $left صفحة لم تصلها: نحو $perDay صفحة يوميًا", "$left pages left: about $perDay pages a day"),
                    fontSize = 13.sp, color = Palette.TextSecondary
                )
            }
        }
        TextButton(onClick = { picking = true }) {
            Text(if (days == null) L("تحديد الموعد", "Set date") else L("تغيير", "Change"), color = Palette.GoldDeep, fontWeight = FontWeight.Bold)
        }
    }
    if (picking) ExamDateDialog(subjectOf(folder)) { picking = false }
}

@Composable
private fun NameDialog(title: String, initial: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text(L("الاسم", "Name")) }) },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onSave(name) }) { Text(L("حفظ", "Save")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L("إلغاء", "Cancel")) } }
    )
}

/** نقل مستند إلى مادة موجودة أو جديدة، أو إزالته من مادته. */
@Composable
private fun MoveToFolderDialog(entries: List<DocEntry>, onDismiss: () -> Unit) {
    val c = AppController
    var newName by remember { mutableStateOf("") }
    val one = entries.singleOrNull()
    val cur = if (entries.map { it.folder }.distinct().size == 1) entries.first().folder else null
    fun move(f: String) = entries.forEach { c.moveToFolder(it.id, f) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (one != null) L("نقل «${one.name}» إلى مادة", "Move “${one.name}” to a subject")
                else L("نقل ${entries.size} مستندات إلى مادة", "Move ${entries.size} documents to a subject")
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ChoiceChip(L("بدون مادة", "No subject"), cur == "") { move(""); onDismiss() }
                    c.folders.toList().forEach { f ->
                        ChoiceChip(f, cur == f) { move(f); onDismiss() }
                    }
                }
                // أقسام كل مادة تحت اسمها
                c.folders.toList().filter { c.sectionsOf(it).isNotEmpty() }.forEach { f ->
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()).padding(start = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("$f ›", fontSize = 13.sp, color = Lib.muted, maxLines = 1)
                        c.sectionsOf(f).forEach { path ->
                            ChoiceChip(sectionOf(path), cur == path) { move(path); onDismiss() }
                        }
                    }
                }
                OutlinedTextField(
                    value = newName, onValueChange = { newName = it }, singleLine = true,
                    label = { Text(L("أو اكتب اسم مادة جديدة", "or type a new subject name")) }
                )
            }
        },
        confirmButton = {
            TextButton(enabled = newName.isNotBlank(), onClick = { move(newName.trim()); onDismiss() }) {
                Text(L("نقل", "Move"))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L("إلغاء", "Cancel")) } }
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
            Text(L("اليوم ${formatReading(today)}", "Today ${formatReading(today)}"), color = Lib.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            val streak = studyStreak()
            Text(
                if (streak > 0) L(
                    "سلسلة $streak ${if (streak == 1) "يوم" else "أيام"}، الهدف ${formatReading(c.goalMinutes * 60_000L)}",
                    "Streak $streak ${if (streak == 1) "day" else "days"}, goal ${formatReading(c.goalMinutes * 60_000L)}"
                )
                else L("الهدف ${formatReading(c.goalMinutes * 60_000L)}", "Goal ${formatReading(c.goalMinutes * 60_000L)}"),
                color = Lib.muted, fontSize = 11.sp
            )
        }
    }
    if (open) StatsDialog(onDismiss = { open = false })
}

// ---------------------------------------------------------------- الترويسة والتصفية

@Composable
private fun FilterRow() {
    val c = AppController
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        LibraryFilter.values().forEach { f ->
            ChoiceChip(filterTitle(f), c.libraryFolder == null && c.libraryFilter == f) {
                c.libraryFolder = null
                c.libraryFilter = f
            }
        }
        c.folders.toList().forEach { f ->
            ChoiceChip(f, c.libraryFolder == f) {
                c.libraryFolder = f
                c.libraryFilter = LibraryFilter.ALL
            }
        }
        ChoiceChip("▤ " + L("كل البطاقات", "All cards"), false) { CardDeck.openDeck = CardDeck.ALL }
    }
}

@Composable
private fun LibraryHeader(
    wide: Boolean, shown: Int, onImport: () -> Unit, onSelect: () -> Unit,
    onNewMap: () -> Unit = {}, onNewCard: () -> Unit = {}, onNewNote: () -> Unit
) {
    val c = AppController
    val title = c.libraryFolder?.let { sectionOf(it).ifEmpty { it } } ?: filterTitle(c.libraryFilter)
    Column(
        Modifier.fillMaxWidth().padding(start = if (wide) 28.dp else 20.dp, end = if (wide) 28.dp else 20.dp, top = if (wide) 24.dp else 16.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    UnderlinedTitle(title, if (wide) 40 else 30)
                }
                c.libraryFolder?.let { FolderBreadcrumb(it) }
            }
            PomodoroControl(showStartLabel = false)
            if (!wide) {
                IconCircleButton(R.drawable.ph_sliders, L("الإعدادات", "Settings")) { c.settingsOpen = true }
            }
            IconCircleButton(R.drawable.ph_check, L("تحديد", "Select"), onClick = onSelect)
            NewMenuButton(onNewNote, onImport, onNewMap, onNewCard)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SearchField(c.libraryQuery, { c.libraryQuery = it }, Modifier.weight(1f))
            TextSearchButton()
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
    onShare: () -> Unit = {}
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp)
            .clip(RoundedCornerShape(18.dp)).background(Palette.Navy)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            if (count == 0) L("اختر المستندات", "Choose documents") else L("$count محدد", "$count selected"),
            fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White,
            modifier = Modifier.padding(end = 10.dp)
        )
        BarAction(if (allSelected) L("إلغاء تحديد الكل", "Deselect all") else L("تحديد الكل", "Select all"), true, onSelectAll)
        BarAction(L("مشاركة أو حفظ", "Share or save"), count > 0, onShare)
        BarAction(L("المفضلة", "Favorite"), count > 0, onFavorite)
        BarAction(L("نقل إلى مادة", "Move to subject"), count > 0, onMove)
        BarAction(L("نسخ", "Duplicate"), count > 0, onDuplicate)
        BarAction(L("حذف", "Delete"), count > 0, onDelete, danger = true)
        BarAction(L("تم", "Done"), true, onDone, gold = true)
    }
}

@Composable
private fun BarAction(label: String, enabled: Boolean, onClick: () -> Unit, danger: Boolean = false, gold: Boolean = false) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier.clip(shape)
            .background(if (gold) Palette.Gold else Color.White.copy(alpha = if (enabled) 0.12f else 0.05f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(
            label, fontSize = 14.sp, fontWeight = FontWeight.Medium,
            color = when {
                gold -> Palette.NavyText
                !enabled -> Color.White.copy(alpha = 0.4f)
                danger -> Color(0xFFFF8A80)
                else -> Color.White
            }
        )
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
private fun SearchField(value: String, onChange: (String) -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(24.dp)
    Row(
        modifier.height(48.dp)
            .clip(shape)
            .background(Lib.card)
            .border(1.dp, Lib.line, shape)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PhIcon(R.drawable.ph_search, Lib.muted, 19.dp)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(L("ابحث باسم المستند", "Search by document name"), color = Lib.muted, fontSize = 15.sp, maxLines = 1)
            }
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(color = Lib.text, fontSize = 15.sp, fontFamily = Fonts.Sans),
                cursorBrush = SolidColor(Palette.Navy),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (value.isNotEmpty()) {
            IconButton(onClick = { onChange("") }, modifier = Modifier.size(28.dp)) {
                PhIcon(R.drawable.ph_close, Palette.TextSecondary, 16.dp, L("مسح البحث", "Clear search"))
            }
        }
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
private fun ResumeRow(resume: DocEntry?, wide: Boolean) {
    val c = AppController
    // بدون «تابع من حيث توقفت» (كل المستندات): كل المواد بحجم صغير، وتلتف على أسطر
    if (resume == null) {
        @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
        androidx.compose.foundation.layout.FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            c.folders.toList().forEach { f ->
                FolderTile(f, c.countIn(f), c.libraryFolder == f, Modifier.width(if (wide) 150.dp else 120.dp), sections = c.sectionsOf(f).size) {
                    c.libraryFolder = f
                    c.libraryFilter = LibraryFilter.ALL
                }
            }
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
                    L("المواد", "Subjects"), fontFamily = Fonts.Display, fontWeight = FontWeight.Bold,
                    fontSize = 18.sp, color = Lib.text, modifier = Modifier.padding(top = 16.dp, bottom = 10.dp)
                )
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    c.folders.toList().forEach { f ->
                        FolderTile(f, c.countIn(f), c.libraryFolder == f, Modifier.width(130.dp), sections = c.sectionsOf(f).size) {
                            c.libraryFolder = f
                            c.libraryFilter = LibraryFilter.ALL
                        }
                    }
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
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                c.folders.toList().take(3).forEach { f ->
                    FolderTile(f, c.countIn(f), c.libraryFolder == f, Modifier.weight(1f), sections = c.sectionsOf(f).size) {
                        c.libraryFolder = f
                        c.libraryFilter = LibraryFilter.ALL
                    }
                }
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
                    L("الصفحة $page من $total", "Page $page of $total") +
                        (if (readMin >= 1) " · " + L("$readMin د قراءة", "$readMin min read") else ""),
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
    modifier: Modifier = Modifier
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
        modifier.background(bg, RoundedCornerShape(12.dp))
            .combinedClickable(onClick = { if (selecting) onToggleSelect() else onOpen() }, onLongClick = onToggleSelect)
    ) {
        Box(Modifier.fillMaxWidth().padding(end = 6.dp).pressScale(0.96f)) {
            NotebookCover(entry, Modifier.fillMaxWidth())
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
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    entry.name, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold,
                    color = Lib.text, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    (if (entry.isMap) L("خريطة ذهنية", "Mind map") + " · " else "") + (
                        if (entry.lastOpened > 0L) L("فُتح ", "Opened ") + formatRelative(entry.lastOpened)
                        else L("أُضيف ", "Added ") + formatRelative(entry.addedAt)
                        ),
                    fontSize = 12.sp, color = Lib.muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                // في «كل المستندات»: مكان المستند «المادة › القسم»
                if (AppController.libraryFolder == null && entry.folder.isNotEmpty()) {
                    Text(
                        folderLabel(entry.folder), fontSize = 11.sp, color = Lib.accentDeep, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 3.dp).clip(RoundedCornerShape(6.dp)).background(Lib.accentSoft)
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    )
                }
            }
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(30.dp)) {
                    PhIcon(R.drawable.ph_more, Lib.muted, 20.dp, L("خيارات المستند", "Document options"))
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
                                L("${entry.pageCount} صفحة", "${entry.pageCount} pages") + if (entry.folder.isNotEmpty()) " · " + folderLabel(entry.folder) else "",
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
                        if (entry.folder.isEmpty()) L("نقل إلى مادة…", "Move to subject…") else L("المادة: ${folderLabel(entry.folder)}…", "Subject: ${folderLabel(entry.folder)}…"),
                        R.drawable.ph_folder
                    ) { menu = false; onMove() }
                    DocMenuItem(if (entry.locked) L("إلغاء القفل", "Unlock") else L("قفل المستند", "Lock document"), R.drawable.ph_lock) {
                        menu = false; AppController.toggleLock(entry.id)
                    }
                    DocMenuDivider()
                    DocMenuItem(L("حذف", "Delete"), R.drawable.ph_trash, tint = Palette.Danger, textColor = Palette.Danger) { menu = false; onDelete() }
                }
            }
            if (shareOpen) ShareExportDialog(entry.id) { shareOpen = false }
            if (coverOpen) NotebookSettingsDialog(entry) { coverOpen = false }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            if (entry.readMs >= 60_000L) ReadingTimeBadge(entry.readMs, Lib.accentDeep, 11, showIcon = false)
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
        d < 7 -> L("قبل $d أيام", "$d days ago")
        else -> SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(ts))
    }
}

/** مجلدات أقسام المادة المفتوحة، ثم بطاقة «قسم جديد». */
@Composable
private fun SectionFolders(subject: String, sections: List<String>, wide: Boolean) {
    val c = AppController
    var adding by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<String?>(null) }
    val tileW = if (wide) 150.dp else 120.dp
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            L("الأقسام", "Sections"), fontFamily = Fonts.Display, fontWeight = FontWeight.Bold,
            fontSize = 22.sp, color = Lib.text
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            sections.forEach { path ->
                var menu by remember(path) { mutableStateOf(false) }
                Box {
                    FolderTile(
                        sectionOf(path), c.countIn(path), c.libraryFolder == path, Modifier.width(tileW),
                        section = true, pagesLeft = c.pagesLeft(path), onLongClick = { menu = true }
                    ) {
                        c.libraryFolder = path
                        c.libraryFilter = LibraryFilter.ALL
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(L("إعادة تسمية", "Rename")) }, onClick = { menu = false; renaming = path })
                        DropdownMenuItem(
                            text = { Text(L("حذف القسم (تبقى المستندات)", "Delete section (documents stay)"), color = Palette.Danger) },
                            onClick = { menu = false; deleting = path }
                        )
                    }
                }
            }
            // بطاقة «قسم جديد» بإطار متقطع
            Column(
                Modifier.width(tileW).pressScale(0.95f).clip(RoundedCornerShape(14.dp))
                    .clickable { adding = true }.padding(8.dp),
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
                Text(L("قسم جديد", "New section"), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Lib.text, maxLines = 1)
                Text(L("داخل $subject", "in $subject"), fontSize = 12.sp, color = Lib.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    if (adding) NewSectionDialog(subject) { adding = false }
    renaming?.let { r ->
        NameDialog(L("إعادة تسمية القسم", "Rename section"), sectionOf(r), onSave = { c.renameFolder(r, it); renaming = null }, onDismiss = { renaming = null })
    }
    deleting?.let { d -> DeleteSectionDialog(d) { deleting = null } }
}

/** نافذة «قسم جديد» داخل مادة. */
@Composable
fun NewSectionDialog(subject: String, onDismiss: () -> Unit) {
    val c = AppController
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L("قسم جديد في $subject", "New section in $subject")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it.replace("/", "") }, singleLine = true,
                    label = { Text(L("اسم القسم", "Section name")) }
                )
                Text(L("مثال: الامتحان العملي، الفصل الأول", "e.g. Practical exam, Chapter 1"), fontSize = 12.sp, color = Lib.muted)
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                c.addSection(subject, name)
                onDismiss()
            }) { Text(L("إنشاء", "Create")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L("إلغاء", "Cancel")) } }
    )
}

/** تأكيد حذف قسم: مستنداته ترجع إلى المادة. */
@Composable
private fun DeleteSectionDialog(path: String, onDismiss: () -> Unit) {
    val c = AppController
    val subject = subjectOf(path)
    val n = c.countIn(path)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L("حذف قسم «${sectionOf(path)}»؟", "Delete section “${sectionOf(path)}”?")) },
        text = {
            Text(
                if (n == 0) L("القسم فارغ.", "The section is empty.")
                else L("لن تُحذف المستندات ($n)، سترجع إلى مادة «$subject».", "Its $n documents won’t be deleted; they return to “$subject”.")
            )
        },
        confirmButton = {
            TextButton(onClick = { c.deleteFolder(path); onDismiss() }) {
                Text(L("حذف القسم", "Delete section"), color = Palette.Danger)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L("إلغاء", "Cancel")) } }
    )
}

/** «بلا قسم» / «الكل N» داخل المادة. */
@Composable
private fun SectionDocsToggle(subject: String) {
    val c = AppController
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
        seg(L("بلا قسم", "Not in a section"), !c.subjectShowAll) { c.subjectShowAll = false }
        seg(L("الكل ${c.countIn(subject)}", "All ${c.countIn(subject)}"), c.subjectShowAll) { c.subjectShowAll = true }
    }
}

/** مسار المجلد: المكتبة › المادة › القسم (كل جزء قابل للضغط). */
@Composable
private fun FolderBreadcrumb(folder: String) {
    val c = AppController
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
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
        sep()
        val subject = subjectOf(folder)
        part(subject, '/' !in folder) { c.libraryFolder = subject }
        if ('/' in folder) {
            sep()
            part(sectionOf(folder), true) {}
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
