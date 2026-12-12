package com.hamishnotes.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * صفحة البحث في المكتبة: تفتح فارغة والمؤشر في الخانة، والنتائج تظهر مع كل حرف.
 * البحث بالاسم (المواد والمستندات) دائمًا؛ «داخل النوتس» يضيف البحث في نصوص الصفحات.
 */
@Composable
fun LibrarySearchPage(onClose: () -> Unit) {
    val c = AppController
    var q by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<AppController.LibraryHit>?>(null) }
    var busy by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    BackHandler(onBack = onClose)
    LaunchedEffect(Unit) { focus.requestFocus() }

    val query = q.trim()
    val inside = c.searchInsideNotes
    // البحث داخل النصوص أثقل: ينتظر توقف الكتابة قليلًا
    LaunchedEffect(query, inside) {
        if (!inside || query.isEmpty()) { hits = null; busy = false; return@LaunchedEffect }
        delay(300)
        busy = true
        hits = c.searchLibrary(query)
        busy = false
    }
    val subjects: List<String> = if (query.isEmpty()) emptyList() else
        c.folders.toList().flatMap { f -> listOf(f) + c.sectionsOf(f).map { "$f/$it" } }
            .filter { sectionOf(it).ifEmpty { it }.contains(query, ignoreCase = true) }
    val docs: List<DocEntry> = if (query.isEmpty()) emptyList() else
        c.library.toList().filter { it.name.contains(query, ignoreCase = true) }
            .sortedByDescending { it.activityAt() }

    // الكيبورد الفيزيائي: ↑↓ بين النتائج، وEnter يفتح المختارة
    val hitOrder: List<AppController.LibraryHit> =
        if (inside) (hits ?: emptyList()).groupBy { it.docId }.values.flatten() else emptyList()
    val order: List<String> = subjects.map { "s:$it" } + docs.map { "d:" + it.id } + hitOrder.indices.map { "h:$it" }
    var selKey by remember { mutableStateOf<String?>(null) }
    if (selKey != null && selKey !in order) selKey = null
    fun openKey(k: String) {
        when {
            k.startsWith("s:") -> { c.libraryFolder = k.removePrefix("s:"); c.libraryFilter = LibraryFilter.ALL; onClose() }
            k.startsWith("d:") -> { onClose(); c.openDocument(k.removePrefix("d:")) }
            k.startsWith("h:") -> hitOrder.getOrNull(k.removePrefix("h:").toInt())?.let { onClose(); c.openAt(it.docId, it.page, query) }
        }
    }
    Box(
        Modifier.fillMaxSize().background(Lib.bg)
            // تمنع اللمس من الوصول إلى المكتبة تحت الصفحة
            .clickable(remember { MutableInteractionSource() }, indication = null) {}
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 10.dp, end = 20.dp, top = 14.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClose),
                    contentAlignment = Alignment.Center
                ) {
                    // السهم يشير إلى الخلف: يمين في العربية ويسار في الإنجليزية
                    PhIcon(
                        R.drawable.ph_caret_down, Lib.text, 22.dp, L("رجوع", "Back"),
                        modifier = Modifier.rotate(if (I18n.english) 90f else -90f)
                    )
                }
                Spacer(Modifier.width(6.dp))
                val shape = RoundedCornerShape(26.dp)
                Row(
                    Modifier.weight(1f).height(50.dp).clip(shape).background(Lib.card)
                        .border(2.dp, Lib.accent, shape).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PhIcon(R.drawable.ph_search, Lib.accent, 19.dp)
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (q.isEmpty()) Text(
                            L("ابحث باسم الملاحظة أو المادة…", "Search notes and subjects…"),
                            color = Lib.muted, fontSize = 16.sp, maxLines = 1
                        )
                        BasicTextField(
                            value = q, onValueChange = { q = it }, singleLine = true,
                            textStyle = TextStyle(color = Lib.text, fontSize = 16.sp, fontFamily = Fonts.Sans),
                            cursorBrush = SolidColor(Lib.accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus).onPreviewKeyEvent { ev ->
                                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                val i = order.indexOf(selKey)
                                when (ev.key) {
                                    Key.DirectionDown -> { if (order.isNotEmpty()) selKey = order[(i + 1).coerceAtMost(order.lastIndex)]; order.isNotEmpty() }
                                    Key.DirectionUp -> { if (i > 0) selKey = order[i - 1] else selKey = null; i >= 0 }
                                    Key.Enter, Key.NumPadEnter -> { (selKey ?: order.firstOrNull())?.let { openKey(it) }; true }
                                    Key.Escape -> { onClose(); true }
                                    else -> false
                                }
                            }
                        )
                    }
                    if (q.isNotEmpty()) Box(
                        Modifier.size(32.dp).clip(RoundedCornerShape(16.dp)).clickable { q = ""; focus.requestFocus() },
                        contentAlignment = Alignment.Center
                    ) { PhIcon(R.drawable.ph_close, Lib.text, 16.dp, L("مسح البحث", "Clear search")) }
                }
            }
            Row(Modifier.padding(start = 60.dp, bottom = 6.dp)) { InsideNotesToggle() }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 20.dp), color = Lib.accent)

            if (query.isEmpty()) {
                Column(
                    Modifier.fillMaxWidth().padding(top = 110.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    PhIcon(R.drawable.ph_search, Lib.line, 56.dp)
                    Spacer(Modifier.height(14.dp))
                    Text(L("اكتب للبحث في كل الملاحظات والمواد", "Type to search all notes and subjects"), color = Lib.muted, fontSize = 16.sp)
                }
                return@Column
            }
            val h = hits
            val nothing = subjects.isEmpty() && docs.isEmpty() && (!inside || (h != null && h.isEmpty()))
            LazyVerticalGrid(
                columns = GridCells.Adaptive(130.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 40.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (nothing) item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        L("لا نتائج لـ «$query»", "No results for “$query”"), color = Lib.muted, fontSize = 15.sp,
                        modifier = Modifier.padding(top = 30.dp)
                    )
                }
                if (subjects.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) { SearchHeading(L("المواد", "Subjects"), null) }
                    items(subjects, span = { GridItemSpan(maxLineSpan) }) { f ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .background(if (selKey == "s:$f") Lib.accentSoft else androidx.compose.ui.graphics.Color.Transparent)
                                .clickable { c.libraryFolder = f; c.libraryFilter = LibraryFilter.ALL; onClose() }
                                .padding(vertical = 6.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PhIcon(R.drawable.ph_folder, Lib.accent, 30.dp)
                            Spacer(Modifier.width(12.dp))
                            Text(
                                folderLabel(f), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Lib.text,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(docsCount(c.countIn(f)), fontSize = 13.sp, color = Lib.muted)
                        }
                    }
                }
                if (docs.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) { SearchHeading(L("الملاحظات", "Notes"), docs.size) }
                    items(docs, key = { "d-" + it.id }) { e ->
                        Column(
                            Modifier.clip(RoundedCornerShape(10.dp))
                                .then(if (selKey == "d:" + e.id) Modifier.border(3.dp, Lib.accent, RoundedCornerShape(10.dp)) else Modifier)
                                .clickable { onClose(); c.openDocument(e.id) }
                        ) {
                            NotebookCover(e, Modifier.fillMaxWidth())
                            Spacer(Modifier.height(8.dp))
                            Text(
                                e.name, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Lib.text,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            if (e.folder.isNotEmpty()) Text(
                                folderLabel(e.folder), fontSize = 11.sp, color = Lib.accentDeep, fontWeight = FontWeight.Bold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 3.dp).clip(RoundedCornerShape(6.dp)).background(Lib.accentSoft)
                                    .padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                if (inside && !h.isNullOrEmpty()) {
                    // مجمّعة حسب الملف: بطاقة لكل ملف، وتحتها مواضعه صفوفًا مرتبة
                    val groups = h.groupBy { it.docId }
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        SearchHeading(
                            L("داخل النوتس", "Inside notes"), null,
                            L("${h.size} مواضع في ${groups.size} ملف", "${h.size} matches in ${groups.size} files")
                        )
                    }
                    items(groups.entries.toList(), key = { "h-" + it.key }, span = { GridItemSpan(maxLineSpan) }) { (id, list) ->
                        val selHit = selKey?.takeIf { it.startsWith("h:") }?.let { hitOrder.getOrNull(it.removePrefix("h:").toInt()) }
                        HitGroupCard(c.library.firstOrNull { it.id == id }, list, query, selHit) { hit -> onClose(); c.openAt(hit.docId, hit.page, query) }
                    }
                }
            }
        }
    }
}

/** بطاقة ملف في نتائج «داخل النوتس»: الغلاف والاسم والمادة وعدد المواضع، ثم صف لكل موضع. */
@Composable
internal fun HitGroupCard(
    entry: DocEntry?, hits: List<AppController.LibraryHit>, query: String, selected: AppController.LibraryHit?,
    onOpen: (AppController.LibraryHit) -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(shape).background(Lib.card).border(1.dp, Lib.line, shape)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (entry != null) {
                // حجم ثابت للغلاف الصغير
                Box(Modifier.size(34.dp, 34.dp / Covers.ASPECT)) { NotebookCover(entry, Modifier.fillMaxWidth(), compact = true) }
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    entry?.name ?: hits.first().docName, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Lib.text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!entry?.folder.isNullOrEmpty()) {
                        Text(
                            folderLabel(entry!!.folder), fontSize = 11.sp, color = Lib.accentDeep, fontWeight = FontWeight.Bold, maxLines = 1,
                            modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Lib.accentSoft).padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        if (hits.size == 1) L("موضع واحد", "1 match") else L("${hits.size} مواضع", "${hits.size} matches"),
                        fontSize = 12.sp, color = Lib.muted
                    )
                }
            }
        }
        hits.forEach { hit ->
            Box(Modifier.fillMaxWidth().height(1.dp).background(Lib.line))
            Row(
                Modifier.fillMaxWidth().background(if (hit === selected) Lib.accentSoft else Color.Transparent)
                    .clickable { onOpen(hit) }.padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    L("ص ${hit.page + 1}", "p. ${hit.page + 1}"), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Lib.accentDeep, maxLines = 1,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Lib.accentSoft).padding(horizontal = 8.dp, vertical = 3.dp)
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    highlighted(hit.snippet, query), fontSize = 14.sp, lineHeight = 20.sp, color = Lib.text,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                PhIcon(R.drawable.ph_caret_down, Lib.muted, 16.dp, modifier = Modifier.rotate(if (I18n.english) -90f else 90f))
            }
        }
    }
}

/** يظلّل كلمات البحث بالأصفر كقلم التظليل. */
private fun highlighted(text: String, query: String): AnnotatedString = buildAnnotatedString {
    append(text)
    val lower = text.lowercase()
    query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }.forEach { t ->
        var i = lower.indexOf(t)
        while (i >= 0) {
            addStyle(SpanStyle(background = Color(0xFFFDE68A), color = Color.Black, fontWeight = FontWeight.Bold), i, i + t.length)
            i = lower.indexOf(t, i + t.length)
        }
    }
}

/** زر تشغيل/إيقاف البحث داخل نصوص الملاحظات. */
@Composable
private fun InsideNotesToggle() {
    val c = AppController
    val on = c.searchInsideNotes
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.height(36.dp).clip(shape).background(if (on) Lib.accent else Lib.card)
            .border(1.dp, if (on) Lib.accent else Lib.line, shape)
            .clickable { c.searchInsideNotes = !on }.padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val fg = if (on) Lib.onStrong else Lib.text
        PhIcon(R.drawable.ph_search_all, fg, 16.dp)
        Spacer(Modifier.width(6.dp))
        Text(L("داخل النوتس", "Inside notes") + if (on) "  ✓" else "", fontSize = 14.sp, color = fg, maxLines = 1)
    }
}

@Composable
private fun SearchHeading(text: String, count: Int?, note: String? = null) {
    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.Bottom) {
        Text(text, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Lib.text)
        if (count != null) Text("  ($count)", fontSize = 13.sp, color = Lib.muted)
        if (note != null) Text("  ($note)", fontSize = 13.sp, color = Lib.muted)
    }
}
