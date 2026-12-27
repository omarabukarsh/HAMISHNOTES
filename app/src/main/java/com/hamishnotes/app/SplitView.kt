package com.hamishnotes.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val SPLIT_GAP = 14.dp

/**
 * مستندان جنبًا إلى جنب بفاصل قابل للسحب، وفوقهما شريط أدوات واحد بعرض الشاشة.
 * الأداة المختارة تكتب على الاثنين مباشرة، وأزرار المستند (التراجع، الصفحات، البحث…) تعمل على آخر مستند لُمس.
 */
@Composable
fun SplitReaders(first: DocSession, second: DocSession) {
    val c = AppController
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val density = LocalDensity.current
    val focused = if (c.focusedId == second.id) second else first
    // الشريط لمستند جاهز: الخريطة الذهنية وما لم يُفتح بعد لا أدوات لهما
    val s = listOf(focused, first, second).firstOrNull { !it.isMap && it.shownPdf != null }
    val count = s?.shownPdf?.count ?: 0
    val float = FloatBar.on
    var topGroup by remember { mutableIntStateOf(0) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().background(Palette.ReaderDesk)) {
            if (s != null && !float) ReaderChrome(s, count)
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val total = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                CompositionLocalProvider(LocalSplitPane provides true) {
                    Row(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(c.splitFrac).fillMaxHeight().clipToBounds().focusOnTouch(first.id)) { key(first.id) { ReaderScreen(first) } }
                        Box(
                            Modifier.width(SPLIT_GAP).fillMaxHeight().background(Palette.ReaderDesk)
                                .pointerInput(Unit) {
                                    detectHorizontalDragGestures { ch, dx ->
                                        ch.consume()
                                        val d = (if (rtl) -dx else dx) / total
                                        c.splitFrac = (c.splitFrac + d).coerceIn(0.25f, 0.75f)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(Modifier.width(4.dp).heightIn(min = 48.dp).size(4.dp, 48.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFF98A2B3)))
                        }
                        Box(Modifier.weight(1f - c.splitFrac).fillMaxHeight().clipToBounds().focusOnTouch(second.id)) { key(second.id) { ReaderScreen(second) } }
                    }
                }
                if (s != null) {
                    val inset = if (float) maxOf(FloatBar.height(density.density), topGroup) else 0
                    val panes = maxWidth - SPLIT_GAP
                    val sides = splitSides(panelSides(first), panelSides(second), panes * c.splitFrac, panes * (1f - c.splitFrac), SPLIT_GAP)
                    Box(Modifier.fillMaxSize().padding(top = with(density) { inset.toDp() })) {
                        // نافذة التراجع في أقصى اليسار: تختفي إن كانت لوحة الصفحات مفتوحة تحتها
                        ReaderFloats(s, count, sides, undoFree = !(if (rtl) second else first).drawerOpen)
                    }
                    if (float) Column(Modifier.fillMaxWidth().onSizeChanged { topGroup = it.height }) { ReaderChrome(s, count) }
                }
            }
        }
        if (s != null) {
            SideTray(s)
            TrayDragGhost(s)
        }
    }
}

/**
 * لمس المستند يجعله هدف أزرار الشريط. عند رفع الإصبع أو القلم لا عند نزوله، فلا يُعاد بناء الشريط أثناء الكتابة،
 * ولا تُستهلك اللمسة.
 */
private fun Modifier.focusOnTouch(id: String): Modifier = pointerInput(id) {
    awaitPointerEventScope {
        while (true) {
            val e = awaitPointerEvent(PointerEventPass.Initial)
            if (e.type == PointerEventType.Release && e.changes.none { it.pressed }) AppController.focusSplit(id)
        }
    }
}

/** المستندات المتاحة للعرض بجانب [current]: الأحدث فتحًا أولًا، بلا المقفلة، ومطابقة للبحث في الاسم أو الموضوع. */
internal fun splitChoices(library: List<DocEntry>, current: String, query: String): List<DocEntry> {
    val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return library.filter { d ->
        d.id != current && !d.locked && words.all { d.name.contains(it, true) || (d.folder.isNotEmpty() && folderLabel(d.folder).contains(it, true)) }
    }.sortedByDescending { it.lastOpened }
}

/** النص مع تظليل ما طابق البحث. */
private fun marked(text: String, query: String): AnnotatedString = buildAnnotatedString {
    append(text)
    val color = if (ThemeState.light) Color(0xFFD6E6FD) else Color(0xFF23467C)
    for (w in query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }) {
        var i = text.indexOf(w, ignoreCase = true)
        while (i >= 0) {
            addStyle(SpanStyle(background = color), i, i + w.length)
            i = text.indexOf(w, i + w.length, ignoreCase = true)
        }
    }
}

/** اختيار المستند الذي يُعرض بجانب المستند الحالي: بحث بالاسم أو الموضوع، والأحدث أولًا. نقرة واحدة تفتحه. */
@Composable
fun SplitPickerDialog(current: DocSession, onDismiss: () -> Unit) {
    val c = AppController
    var query by remember { mutableStateOf("") }
    val docs = splitChoices(c.library, current.id, query)
    AppDialog(
        icon = R.drawable.ph_split,
        title = L("عرض مستند بجانبه", "Open side by side"),
        subtitle = L("اختر المستند الثاني", "Choose the second document"),
        confirm = null, onConfirm = {}, onDismiss = onDismiss
    ) {
        SearchField(query, { query = it }, L("ابحث بالاسم أو الموضوع", "Search by name or topic"))
        Spacer(Modifier.height(12.dp))
        // ارتفاع ثابت: النافذة لا تتحرك أثناء الكتابة
        val h = (LocalConfiguration.current.screenHeightDp * 0.45f).dp.coerceIn(140.dp, 380.dp)
        if (docs.isEmpty()) Column(
            Modifier.fillMaxWidth().height(h), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
        ) {
            val none = query.isBlank()
            PhIcon(if (none) R.drawable.ph_book else R.drawable.ph_search, DlgColors.sub, 30.dp)
            Spacer(Modifier.height(10.dp))
            Text(
                if (none) L("لا توجد مستندات أخرى", "No other documents") else L("لا توجد مستندات مطابقة", "No documents found"),
                fontSize = 16.sp, fontWeight = FontWeight.Bold, color = DlgColors.text
            )
            if (!none) Text(L("جرّب اسمًا أو موضوعًا آخر.", "Try another name or topic."), fontSize = 13.sp, color = DlgColors.sub, modifier = Modifier.padding(top = 5.dp))
        } else {
            val list = rememberLazyListState()
            LaunchedEffect(query) { list.scrollToItem(0) }
            val card = DlgColors.card
            LazyColumn(
                Modifier.fillMaxWidth().height(h).drawWithContent {
                    drawContent()
                    // تحته المزيد: يتلاشى أسفل القائمة
                    if (list.canScrollForward) {
                        val f = 56.dp.toPx()
                        drawRect(Brush.verticalGradient(listOf(card.copy(alpha = 0f), card), size.height - f, size.height), Offset(0f, size.height - f), Size(size.width, f))
                    }
                },
                state = list
            ) {
                items(docs, key = { it.id }) { d ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { c.openSplit(d.id); onDismiss() }.padding(vertical = 7.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(36.dp, 36.dp / Covers.ASPECT)) { NotebookCover(d, Modifier.fillMaxWidth(), compact = true) }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(marked(d.name, query), fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = DlgColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val topic = if (d.folder.isEmpty()) "" else folderLabel(d.folder) + " · "
                            Text(
                                marked(topic, query) + AnnotatedString(formatRelative(d.lastOpened)),
                                fontSize = 12.5.sp, color = DlgColors.sub, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/** حقل بحث بشكل حقول النوافذ، بعدسة وزر مسح. لا يفتح لوحة المفاتيح وحده. */
@Composable
private fun SearchField(value: String, onChange: (String) -> Unit, hint: String) {
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    val keys = LocalSoftwareKeyboardController.current
    val shape = RoundedCornerShape(14.dp)
    BasicTextField(
        value, onChange, singleLine = true, interactionSource = src,
        textStyle = TextStyle(fontSize = 16.sp, color = DlgColors.text), cursorBrush = SolidColor(DlgColors.focus),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { keys?.hide() }),
        modifier = Modifier.fillMaxWidth()
    ) { inner ->
        Row(
            Modifier.fillMaxWidth().height(50.dp).clip(shape).background(DlgColors.field)
                .border(1.5.dp, if (focused) DlgColors.focus else DlgColors.fieldBorder, shape).padding(start = 14.dp, end = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PhIcon(R.drawable.ph_search, DlgColors.sub, 19.dp)
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f)) {
                if (value.isEmpty()) Text(hint, fontSize = 16.sp, color = DlgColors.placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis)
                inner()
            }
            if (value.isNotEmpty()) Box(Modifier.size(40.dp).clip(CircleShape).clickable { onChange("") }, contentAlignment = Alignment.Center) {
                PhIcon(R.drawable.ph_close, DlgColors.sub, 15.dp, L("مسح", "Clear"))
            }
        }
    }
}
