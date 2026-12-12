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
import androidx.compose.ui.graphics.SolidColor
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
                            modifier = Modifier.fillMaxWidth().focusRequester(focus)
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
                        Column(Modifier.clip(RoundedCornerShape(10.dp)).clickable { onClose(); c.openDocument(e.id) }) {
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
                    item(span = { GridItemSpan(maxLineSpan) }) { SearchHeading(L("داخل النوتس", "Inside notes"), h.size) }
                    items(h, span = { GridItemSpan(maxLineSpan) }) { hit ->
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .clickable { onClose(); c.openAt(hit.docId, hit.page, query) }
                                .padding(horizontal = 6.dp, vertical = 6.dp)
                        ) {
                            Text(
                                L("${hit.docName} — صفحة ${hit.page + 1}", "${hit.docName} — page ${hit.page + 1}"),
                                fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Lib.text, maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                emphasized(hit.snippet, listOf(query)), fontSize = 14.sp, lineHeight = 21.sp,
                                color = Lib.muted, maxLines = 3
                            )
                        }
                    }
                }
            }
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
private fun SearchHeading(text: String, count: Int?) {
    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.Bottom) {
        Text(text, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Lib.text)
        if (count != null) Text("  ($count)", fontSize = 13.sp, color = Lib.muted)
    }
}
