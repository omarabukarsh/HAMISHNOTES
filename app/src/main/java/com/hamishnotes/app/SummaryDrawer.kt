package com.hamishnotes.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.unit.sp

/**
 * درج «ملخصات»: كل ما ظُلّل في هذا المستند فقط، كمستند واحد متصل على ورق عاجي.
 * لا تظهر أسماء الصفحات؛ النص الأكبر على الصفحة يظهر عنوانًا، والجداول جداول،
 * والنص المظلل مرتين يظهر بخط عريض وتظليل.
 */
@Composable
fun SummaryDrawer(
    s: DocSession,
    onJump: (TextMark) -> Unit,
    onExport: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = AppController
    val context = LocalContext.current
    val all = s.allMarks()
    val tidy = c.summaryTidy
    val edits = s.summaryEdits
    var colorFilter by remember { mutableStateOf<Int?>(null) }
    val byColor = c.summaryByColor
    val blocks = remember(all, tidy, edits, colorFilter, byColor) {
        Summary.display(all, tidy, edits, colorFilter, byColor) { c.labelOf(it) }
    }
    // الصورة الضيقة تبدأ من جهة نص الملخص
    val docRtl = remember(blocks) { blocks.firstOrNull { it is SPara || it is SHeading }?.let { Summary.rtl(if (it is SPara) it.text else (it as SHeading).text) } ?: false }
    // الألوان المستخدمة في هذا المستند (للتصفية)
    val usedColors = remember(all) {
        val m = LinkedHashMap<Int, Color>()
        all.forEach { m.putIfAbsent(Summary.argbOf(it.color), it.color) }
        m.values.toList()
    }
    var editing by remember { mutableStateOf<TextMark?>(null) }
    // وضع اختيار أجزاء لصنع جدول
    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(listOf<String>()) }
    // null = صنع جدول جديد، وإلا مفتاح جدول تُضم إليه النصوص المختارة
    var tableTarget by remember { mutableStateOf<String?>(null) }
    var tableCols by remember { mutableStateOf(2) }
    var editingTable by remember { mutableStateOf<STable?>(null) }
    var studying by remember { mutableStateOf(false) }
    // البطاقات يصنعها المستخدم بنفسه فقط (عنوان ومحتوى)
    val cards = s.customCards
    var cardFrom by remember { mutableStateOf<SBlock?>(null) }

    // الخريطة الذهنية: تُبنى من «كما التُقط»
    var mapOpen by remember { mutableStateOf(false) }
    // «مراجعة ذكية»: تظهر فقط إن وصل النموذج مع التطبيق وكان الجهاز يكفيه
    var smartOpen by remember { mutableStateOf(false) }
    val smart = remember { StudyModel.available(context) }
    var selectForMap by remember { mutableStateOf(false) }
    // نصوص تُوضع الآن: تفتح الخريطة لاختيار مكانها
    var placeKeys by remember { mutableStateOf<List<String>?>(null) }
    // صنع بطاقة من النصوص المختارة: لكل نص دوره (true = عنوان). null = ليس في هذا الوضع
    var cardRoles by remember { mutableStateOf<Map<String, Boolean>?>(null) }
    var cardDraft by remember { mutableStateOf<Pair<String, String>?>(null) }
    // التنقل داخل الملخص: زر «الصفحة الحالية» وزر «الأسفل»، والنص الذي يُميَّز لحظة بعد الانتقال إليه
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val density = androidx.compose.ui.platform.LocalDensity.current
    var flashKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(flashKey) { if (flashKey != null) { delay(1600); flashKey = null } }
    fun goToBlock(i: Int) {
        if (i !in blocks.indices) return
        scope.launch {
            listState.animateScrollToItem(i + 1, -with(density) { 40.dp.roundToPx() })
            flashKey = blocks[i].key
        }
    }
    // نقرة إصبع على تظليل في الصفحة: الملخص ينتقل إلى نصه
    val focus = s.summaryFocus
    LaunchedEffect(focus) {
        val f = focus ?: return@LaunchedEffect
        s.summaryFocus = null
        goToBlock(blocks.indexOfFirst { b -> b.marks.any { it.id == f.first } })
    }
    val curPage by remember(s) { derivedStateOf { s.currentPage() } }
    val pinIdx = remember(blocks, curPage) { blocks.indexOfFirst { b -> b.marks.any { it.page == curPage } } }
    val pinShown by remember(pinIdx) {
        derivedStateOf { pinIdx >= 0 && listState.layoutInfo.visibleItemsInfo.none { it.index == pinIdx + 1 } }
    }
    val downShown by remember { derivedStateOf { listState.canScrollForward } }
    fun endSelecting() {
        selecting = false
        selectForMap = false
        selected = emptyList()
        cardRoles = null
    }

    Surface(
        modifier.fillMaxHeight().padding(end = 12.dp, top = 4.dp, bottom = 12.dp).width(420.dp),
        shape = ChromeShape,
        color = Palette.Surface,
        shadowElevation = 4.dp
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SummaryGlyph(Palette.NavyText, Palette.Gold, filled = true)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        L("ملخصات", "Summaries"), fontFamily = Fonts.Display, fontSize = 22.sp, lineHeight = 28.sp,
                        fontWeight = FontWeight.Bold, color = Palette.NavyText
                    )
                    Text(
                        s.title, fontSize = 12.sp, color = Palette.TextSecondary, maxLines = 1
                    )
                }
                Row(
                    Modifier.clip(RoundedCornerShape(16.dp))
                        .background(Brush.linearGradient(listOf(if (ThemeState.light) Color(0xFFFFF6DD) else Palette.GoldSoft, Palette.GoldSoft)))
                        .border(1.dp, Palette.Gold, RoundedCornerShape(16.dp))
                        .clickable { mapOpen = true }.padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PhIcon(R.drawable.ph_mindmap, Palette.GoldDeep, 16.dp)
                    Spacer(Modifier.width(5.dp))
                    Text(L("خريطة", "Map"), fontSize = 13.sp, color = Palette.GoldDeep, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(6.dp))
                run {
                    Row(
                        Modifier.clip(RoundedCornerShape(16.dp)).border(1.dp, Palette.Gold, RoundedCornerShape(16.dp))
                            .clickable { studying = true }.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PhIcon(R.drawable.ph_books, Palette.GoldDeep, 16.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(L("بطاقات ${cards.size}", "Cards ${cards.size}"), fontSize = 13.sp, color = Palette.GoldDeep, fontWeight = FontWeight.Bold)
                    }
                }
                IconButton(onClick = { s.summaryOpen = false }) {
                    PhIcon(R.drawable.ph_close, Palette.TextSecondary, 20.dp, L("إغلاق الملخصات", "Close summaries"))
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ChoiceChip(L("مرتّب", "Tidy"), tidy) { if (!tidy) c.toggleSummaryTidy() }
                ChoiceChip(L("كما التُقط", "As captured"), !tidy) { if (tidy) c.toggleSummaryTidy() }
                Spacer(Modifier.weight(1f))
                TextButton(enabled = blocks.isNotEmpty(), onClick = {
                    copy(context, Summary.plainText(s.title, blocks))
                }) { Text(L("نسخ الكل", "Copy all"), fontSize = 13.sp) }
                if (smart) TextButton(enabled = blocks.isNotEmpty(), onClick = { smartOpen = true }) {
                    Text(L("مراجعة ذكية", "Smart review"), fontSize = 13.sp, color = Palette.GoldDeep, fontWeight = FontWeight.Bold)
                }
                TextButton(enabled = blocks.isNotEmpty(), onClick = onExport) {
                    Text("PDF", fontSize = 13.sp)
                }
            }
            if (usedColors.size > 1 || colorFilter != null) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp).padding(bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ChoiceChip(L("كل الألوان", "All colors"), colorFilter == null) { colorFilter = null }
                    usedColors.forEach { col ->
                        val argb = Summary.argbOf(col)
                        val sel = colorFilter == argb
                        val shape = RoundedCornerShape(18.dp)
                        Row(
                            Modifier.clip(shape)
                                .background(if (sel) Palette.Navy else Palette.Surface)
                                .border(1.dp, if (sel) Palette.NavyText else Palette.Divider, shape)
                                .clickable { colorFilter = if (sel) null else argb }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(12.dp).clip(RoundedCornerShape(6.dp)).background(col))
                            Spacer(Modifier.width(6.dp))
                            Text(c.labelOf(col), fontSize = 13.sp, color = if (sel) Color.White else Palette.TextPrimary)
                        }
                    }
                    ChoiceChip(L("تجميع حسب اللون", "Group by color"), byColor) { c.toggleSummaryByColor() }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.Gold.copy(alpha = 0.45f)))
            val roles = cardRoles
            if (selecting && selectForMap && roles != null) {
                CardRoleBar(
                    titles = roles.values.count { it },
                    contents = roles.values.count { !it },
                    onBack = { cardRoles = null },
                    onNext = {
                        // العنوان: النصوص المختارة عنوانًا بترتيبها، والمحتوى نقاط بترتيب الاختيار
                        val texts = selected.mapNotNull { k -> blocks.firstOrNull { it.key == k }?.let { k to Summary.plainText("", listOf(it)).trim() } }
                            .filter { it.second.isNotEmpty() }
                        val front = texts.filter { roles[it.first] == true }.joinToString(" · ") { it.second.replace('\n', ' ') }
                        val body = texts.filter { roles[it.first] != true }.map { it.second }
                        val back = if (body.size == 1) body[0] else body.joinToString("\n") { "• $it" }
                        cardDraft = front to back
                    },
                    onCancel = { endSelecting() }
                )
            } else if (selecting && selectForMap) {
                MapSelectBar(
                    count = selected.size,
                    onPlace = { placeKeys = selected.mapNotNull { MindMap.nodeKey(it) } },
                    onCancel = { endSelecting() },
                    // رقم ١ عنوان تلقائيًا، والباقي محتوى
                    onCard = { cardRoles = selected.mapIndexed { i, k -> k to (i == 0) }.toMap() }
                )
            }
            if (selecting && !selectForMap) {
                Column(Modifier.fillMaxWidth().background(Palette.NavySoft).padding(horizontal = 14.dp, vertical = 8.dp)) {
                    val target = tableTarget
                    Text(
                        when {
                            target != null && selected.isEmpty() -> L("اختر النصوص التي تريد ضمها إلى الجدول", "Choose the texts to add to the table")
                            target != null -> L("اخترت ${selected.size}، وستُضاف كصفوف في آخر الجدول", "${selected.size} selected; they will be added as rows at the end of the table")
                            selected.isEmpty() -> L("اختر النصوص بالترتيب الذي تريده في الجدول", "Choose texts in the order you want in the table")
                            else -> L("اخترت ${selected.size}. النصوص تملأ الصفوف بالترتيب حسب عدد الأعمدة", "${selected.size} selected. Texts fill the rows in order by column count")
                        },
                        fontSize = 13.sp, color = Palette.NavyText, fontWeight = FontWeight.Bold
                    )
                    if (target == null) {
                        Row(
                            Modifier.padding(top = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(L("الأعمدة:", "Columns:"), fontSize = 13.sp, color = Palette.TextSecondary)
                            listOf(1, 2, 3, 4).forEach { n ->
                                ChoiceChip("$n", tableCols == n) { tableCols = n }
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (target == null) {
                            TextButton(enabled = selected.isNotEmpty(), onClick = {
                                // ترتيب الاختيار نفسه هو ترتيب الخلايا
                                s.makeTable(selected, cols = tableCols)
                                selecting = false
                                selected = emptyList()
                            }) { Text(L("إنشاء الجدول", "Create table"), fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                        } else {
                            TextButton(enabled = selected.isNotEmpty(), onClick = {
                                val newRows = selected.mapNotNull { k -> blocks.firstOrNull { it.key == k } }.flatMap { b ->
                                    when (b) {
                                        is STable -> b.rows
                                        is SHeading -> listOf(listOf(b.text))
                                        is SPara -> listOf(b.text.split('|').map { it.trim() })
                                        is SImage -> emptyList()
                                    }
                                }
                                s.addToTable(target, selected, newRows)
                                selecting = false
                                selected = emptyList()
                                tableTarget = null
                            }) { Text(L("إضافة إلى الجدول", "Add to table"), fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = {
                            selecting = false
                            selected = emptyList()
                            tableTarget = null
                        }) { Text(L("إلغاء", "Cancel"), fontSize = 13.sp, color = Palette.TextSecondary) }
                    }
                }
            }

            if (blocks.isEmpty()) {
                EmptySummary()
            } else {
                // ورقة واحدة متصلة
                val paper = RoundedCornerShape(8.dp)
                Box(Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 72.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item(key = "top") {
                        Box(
                            Modifier.fillMaxWidth().height(18.dp)
                                .shadow(2.dp, RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                                .background(Palette.Ivory, RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                        )
                    }
                    blocks.forEachIndexed { i, b ->
                        item(key = "b$i") {
                            val isSel = b.key in selected
                            val cr = cardRoles
                            val role = cr?.get(b.key)
                            val flash by animateColorAsState(if (flashKey == b.key) Palette.GoldSoft else Palette.GoldSoft.copy(alpha = 0f), label = "flash")
                            val flashLine by animateColorAsState(if (flashKey == b.key) Palette.Gold else Palette.Gold.copy(alpha = 0f), label = "flashLine")
                            Box(
                                Modifier.fillMaxWidth().background(Palette.Ivory)
                                    .padding(horizontal = 14.dp)
                                    .clip(RoundedCornerShape(8.dp)).background(flash).border(1.5.dp, flashLine, RoundedCornerShape(8.dp))
                                    .then(
                                        when {
                                            // صنع بطاقة: العنوان كحلي، والمحتوى أخضر، وغير المختار باهت
                                            cr != null && role != null -> Modifier.clip(RoundedCornerShape(8.dp))
                                                .background(if (role) Palette.NavySoft else CardTeal.copy(alpha = 0.08f))
                                                .border(2.dp, if (role) Palette.NavyText else CardTeal, RoundedCornerShape(8.dp))
                                            cr != null -> Modifier.alpha(0.4f)
                                            selecting -> Modifier.clip(RoundedCornerShape(8.dp))
                                                .background(if (isSel) Palette.GoldSoft else Color.Transparent)
                                                .border(1.dp, if (isSel) Palette.Gold else Palette.Divider, RoundedCornerShape(8.dp))
                                            else -> Modifier
                                        }
                                    )
                                    .padding(horizontal = 6.dp)
                            ) {
                                BlockView(
                                    s = s,
                                    b = b,
                                    shownKeys = blocks.map { it.key },
                                    selecting = selecting,
                                    onToggleSelect = {
                                        if (cr != null) {
                                            // لمسة على نص مختار تبدّل دوره
                                            if (role != null) cardRoles = cr + (b.key to !role)
                                        } else if (b !is SImage && b.key != tableTarget && (!selectForMap || MindMap.nodeKey(b.key) != null)) {
                                            selected = if (isSel) selected - b.key else selected + b.key
                                        }
                                    },
                                    selectable = if (cr != null) role != null
                                    else !(selecting && b is SImage) && !(selecting && b.key == tableTarget) && !(selecting && selectForMap && MindMap.nodeKey(b.key) == null),
                                    mapKey = if (tidy || b is SImage) null else MindMap.nodeKey(b.key),
                                    onMapPlace = { k -> placeKeys = listOf(k) },
                                    onMapSelect = {
                                        selecting = true
                                        selectForMap = true
                                        tableTarget = null
                                        selected = listOf(b.key)
                                    },
                                    selectionIndex = selected.indexOf(b.key),
                                    onStartTable = {
                                        selecting = true
                                        selectForMap = false
                                        tableTarget = null
                                        selected = listOf(b.key)
                                    },
                                    onAddToTable = {
                                        selecting = true
                                        selectForMap = false
                                        tableTarget = b.key
                                        selected = emptyList()
                                    },
                                    onEditTable = { editingTable = it },
                                    onMakeCard = { cardFrom = it },
                                    onJump = onJump,
                                    onEdit = { editing = it },
                                    isTableTarget = tableTarget != null && b.key == tableTarget,
                                    rtl = docRtl
                                )
                                if (cr != null && role != null) {
                                    CardRoleChips(
                                        title = role,
                                        onSelect = { v -> cardRoles = cr + (b.key to v) },
                                        modifier = Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                    item(key = "end") {
                        Box(
                            Modifier.fillMaxWidth().height(22.dp)
                                .background(Palette.Ivory, RoundedCornerShape(bottomStart = 8.dp, bottomEnd = 8.dp))
                        )
                    }
                }
                if (pinShown || downShown) {
                    // شريط عائم بثيم البرنامج (مثل شريط التراجع): أبيض بأيقونات سوداء، أو أسود بأيقونات بيضاء
                    val bar = RoundedCornerShape(18.dp)
                    Row(
                        Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 16.dp)
                            .shadow(6.dp, bar).clip(bar).background(Palette.BarBg)
                            .border(1.dp, Palette.BarFg.copy(alpha = 0.08f), bar).padding(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (pinShown) Row(
                            Modifier.clip(RoundedCornerShape(14.dp)).clickable { goToBlock(pinIdx) }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PhIcon(R.drawable.ph_map_pin, Palette.BarFg, 19.dp, L("نصوص هذه الصفحة", "This page's texts"))
                            Spacer(Modifier.width(6.dp))
                            Text(L("ص ${curPage + 1}", "p.${curPage + 1}"), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Palette.BarFg)
                        }
                        if (pinShown && downShown) Box(Modifier.width(1.dp).height(22.dp).background(Palette.BarFg.copy(alpha = 0.12f)))
                        if (downShown) Box(
                            Modifier.clip(RoundedCornerShape(14.dp))
                                .clickable { scope.launch { listState.animateScrollToItem(blocks.size + 1) } }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) { PhIcon(R.drawable.ph_arrow_down, Palette.BarFg, 19.dp, L("أسفل الملخص", "Bottom of the summary")) }
                    }
                }
                }
            }
        }
    }

    if (studying) StudyDialog(s, cards, onDismiss = { studying = false })

    if (smartOpen) StudyAiDialog(s, blocks, onDismiss = { smartOpen = false })

    if (mapOpen) MindMapDialog(s, onJump = { m -> mapOpen = false; onJump(m) }, onDismiss = { mapOpen = false })

    val pk = placeKeys
    if (pk != null && pk.isNotEmpty()) {
        MindMapDialog(
            s,
            onJump = { m -> placeKeys = null; onJump(m) },
            onDismiss = { placeKeys = null },
            placing = pk,
            onPlaced = { placeKeys = null; endSelecting() }
        )
    }

    val cd = cardDraft
    if (cd != null) {
        AddCardDialog(
            initialFront = cd.first,
            initialBack = cd.second,
            confirm = L("حفظ البطاقة", "Save card"),
            dismissLabel = L("رجوع للاختيار", "Back to selection"),
            onSave = { f, bk ->
                s.addCustomCard(f, bk)
                cardDraft = null
                endSelecting()
            },
            onDismiss = { cardDraft = null }
        )
    }

    val cf = cardFrom
    if (cf != null) {
        val body = Summary.plainText("", listOf(cf)).trim()
        AddCardDialog(
            initialFront = if (cf is SHeading) cf.text else "",
            initialBack = if (cf is SHeading) "" else body,
            onSave = { f, bk -> s.addCustomCard(f, bk); cardFrom = null },
            onDismiss = { cardFrom = null }
        )
    }

    val et = editingTable
    if (et != null) {
        TableEditorDialog(
            initial = et.rows,
            initialHeader = et.header,
            onSave = { rows, header ->
                s.saveTable(et.key, rows, header)
                editingTable = null
            },
            onDismiss = { editingTable = null }
        )
    }

    val e = editing
    if (e != null) {
        EditMarkDialog(
            initial = e.text,
            onSave = {
                s.updateMarkText(e.id, it)
                editing = null
            },
            onDismiss = { editing = null }
        )
    }
}

internal fun copyStudy(context: Context, text: String) = copy(context, text)

private fun copy(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("MyNotes", text))
    AppController.say(MsgKind.DONE, L("تم النسخ", "Copied"))
}

/** نص الفقرة مع إبراز الأجزاء المهمة بخط عريض وتظليل ذهبي فاتح. */
fun emphasized(text: String, emphasis: List<String>): AnnotatedString = buildAnnotatedString {
    append(text)
    for (r in Summary.emphasisRanges(text, emphasis)) {
        addStyle(
            SpanStyle(fontWeight = FontWeight.ExtraBold, background = Palette.GoldSoft, color = Palette.TextPrimary),
            r.first, r.last + 1
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BlockView(
    s: DocSession,
    b: SBlock,
    shownKeys: List<String>,
    selecting: Boolean,
    selectable: Boolean,
    selectionIndex: Int,
    onToggleSelect: () -> Unit,
    onStartTable: () -> Unit,
    onAddToTable: () -> Unit,
    onEditTable: (STable) -> Unit,
    onMakeCard: (SBlock) -> Unit,
    onJump: (TextMark) -> Unit,
    onEdit: (TextMark) -> Unit,
    mapKey: String? = null,
    onMapPlace: (String) -> Unit = {},
    onMapSelect: () -> Unit = {},
    isTableTarget: Boolean = false,
    rtl: Boolean = false
) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val first = b.marks.firstOrNull()
    val edits = s.summaryEdits
    val userTable = b.key.startsWith("g:")
    val overridden = userTable || edits.kinds.containsKey(b.key) || b.key in edits.order
    val pos = shownKeys.indexOf(b.key)
    // أثناء اختيار النصوص تبقى الضغطة للاختيار
    val onDoubt: ((Doubt) -> Unit)? = if (selecting) null else s::clearDoubt
    Box {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                .combinedClickable(
                    onClick = { if (selecting) onToggleSelect() else menu = true },
                    // ضغط مطوّل في «كما التُقط»: اختيار عدة نصوص للخريطة
                    onLongClick = { if (!selecting && mapKey != null) onMapSelect() else if (selecting) onToggleSelect() else menu = true }
                )
                .padding(vertical = if (b is SPara && b.style != SStyle.TEXT) 3.dp else 5.dp)
        ) {
            if (selecting && selectionIndex >= 0) {
                Text(
                    "${selectionIndex + 1}", fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Palette.GoldDeep)
                        .padding(horizontal = 7.dp, vertical = 1.dp)
                )
            }
            if (selecting && isTableTarget) {
                Text(L("الجدول الذي تضم إليه", "Table you are adding to"), fontSize = 11.sp, color = Palette.GoldDeep)
            }
            when (b) {
                is SHeading -> DoubtText(
                    AnnotatedString(b.text), b.doubts, onDoubt, fontFamily = Fonts.Display, fontWeight = FontWeight.Bold,
                    fontSize = if (b.level > 1) 17.sp else 20.sp, lineHeight = if (b.level > 1) 26.sp else 30.sp, color = Palette.NavyText,
                    modifier = Modifier.padding(top = if (b.level > 1) 4.dp else 10.dp)
                )
                is SPara -> ParaView(b, onDoubt)
                is STable -> TableView(b.rows, b.header, b.tidy, b.doubts, onDoubt)
                is SImage -> ImageView(s, b, rtl)
            }
        }
        // تبويب صغير يظهر عند الضغط على الجزء
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (mapKey != null) {
                Text(
                    L("الخريطة الذهنية", "Mind map"), fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Palette.GoldDeep,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
                MenuRow(L("ضعه في الخريطة…", "Place on the map…"), R.drawable.ph_mindmap) { menu = false; onMapPlace(mapKey) }
                MenuRow(L("اختيار عدة نصوص…", "Select several texts…"), R.drawable.ph_pages) { menu = false; onMapSelect() }
                Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(Palette.Divider))
            }
            when (b) {
                is SHeading -> MenuRow(L("نص عادي", "Plain text"), R.drawable.ph_text) { menu = false; s.setBlockKind(b.key, "p") }
                is SPara -> MenuRow(L("اجعله عنوانًا", "Make heading"), R.drawable.ph_text) { menu = false; s.setBlockKind(b.key, "h") }
                is SImage -> {}
                is STable -> if (!userTable) {
                    MenuRow(L("تحويل إلى نص", "Convert to text"), R.drawable.ph_text) { menu = false; s.setBlockKind(b.key, "p") }
                }
            }
            if (b is STable) {
                MenuRow(L("تحرير الجدول", "Edit table"), R.drawable.ph_sliders) { menu = false; onEditTable(b) }
                MenuRow(L("ضم نصوص إلى هذا الجدول", "Add texts to this table"), R.drawable.ph_plus) { menu = false; onAddToTable() }
            }
            if (userTable) {
                MenuRow(L("فك الجدول", "Unmake table"), R.drawable.ph_close) { menu = false; s.removeTable(b.key) }
            } else if (b !is STable && b !is SImage) {
                MenuRow(L("ضعه في جدول…", "Put in a table…"), R.drawable.ph_pages) { menu = false; onStartTable() }
            }
            if (pos > 0) MenuRow(L("تحريك لأعلى", "Move up"), R.drawable.ph_caret_up) { menu = false; s.moveBlock(shownKeys, b.key, -1) }
            if (pos >= 0 && pos < shownKeys.lastIndex) {
                MenuRow(L("تحريك لأسفل", "Move down"), R.drawable.ph_caret_down) { menu = false; s.moveBlock(shownKeys, b.key, 1) }
            }
            if (overridden) {
                MenuRow(L("كما اكتشفه البرنامج", "As detected"), R.drawable.ph_recent) { menu = false; s.resetBlock(b.key) }
            }
            Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(Palette.Divider))
            if (first != null) {
                if (first.image?.gone != true) MenuRow(L("انتقال إلى الموضع", "Go to location"), R.drawable.ph_search) { menu = false; onJump(first) }
                if (b !is SImage) MenuRow(L("تعديل النص", "Edit text"), R.drawable.ph_note) { menu = false; onEdit(first) }
            }
            if (b !is SImage) MenuRow(L("اجعله بطاقة", "Make it a card"), R.drawable.ph_cards) { menu = false; onMakeCard(b) }
            MenuRow(L("نسخ", "Copy"), R.drawable.ph_copy) {
                menu = false
                if (b is SImage) s.copySummaryImage(context, b) else copy(context, Summary.plainText("", listOf(b)).trim())
            }
            MenuRow(if (b is SImage) L("حذف الصورة", "Delete image") else L("حذف التمييز", "Delete highlight"), R.drawable.ph_trash, Palette.Danger) {
                menu = false
                b.marks.forEach { s.deleteMark(it.id) }
            }
        }
    }
}

@Composable
private fun MenuRow(label: String, icon: Int, color: Color = Palette.TextPrimary, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label, fontSize = 14.sp, color = color) },
        leadingIcon = { PhIcon(icon, if (color == Palette.TextPrimary) Palette.TextSecondary else color, 18.dp) },
        onClick = onClick
    )
}

/** نص تحت أرقامه المشكوك فيها خط منقّط؛ ضغطة على الرقم تزيله. shift = بداية هذا النص من النص الذي حُسبت فيه المواضع. */
@Composable
private fun DoubtText(
    text: AnnotatedString, doubts: List<Doubt>, onDoubt: ((Doubt) -> Unit)?, shift: Int = 0, modifier: Modifier = Modifier,
    fontSize: TextUnit, lineHeight: TextUnit, color: Color, fontWeight: FontWeight? = null, fontFamily: FontFamily? = null
) {
    if (doubts.isEmpty()) {
        Text(text, modifier, color = color, fontSize = fontSize, lineHeight = lineHeight, fontWeight = fontWeight, fontFamily = fontFamily)
        return
    }
    var lay by remember(text) { mutableStateOf<TextLayoutResult?>(null) }
    fun boxOf(d: Doubt): Rect? {
        val r = lay ?: return null
        val a = d.at - shift
        val z = (a + d.len).coerceAtMost(r.layoutInput.text.length) - 1
        if (a < 0 || z < a) return null
        val p = r.getBoundingBox(a)
        val q = r.getBoundingBox(z)
        return Rect(minOf(p.left, q.left), p.top, maxOf(p.right, q.right), r.getLineBaseline(r.getLineForOffset(a)))
    }
    val tone = Palette.Doubt
    Text(
        text,
        modifier.drawBehind {
            val w = 2.dp.toPx()
            for (d in doubts) boxOf(d)?.let { b ->
                val y = b.bottom + 4.dp.toPx()
                drawLine(tone, Offset(b.left + w / 2, y), Offset(b.right, y), w, StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(0.01f, 2f * w)))
            }
        }.then(
            if (onDoubt == null) Modifier else Modifier.pointerInput(doubts, text) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val pad = 8.dp.toPx()
                    val hit = doubts.firstOrNull { d -> boxOf(d)?.let { Rect(it.left - pad, it.top - pad / 2, it.right + pad, it.bottom + pad).contains(down.position) } == true }
                        ?: return@awaitEachGesture
                    // الضغطة للرقم وحده، فلا تفتح قائمة الجزء
                    down.consume()
                    waitForUpOrCancellation()?.let {
                        it.consume()
                        onDoubt(hit)
                    }
                }
            }
        ),
        color = color, fontSize = fontSize, lineHeight = lineHeight, fontWeight = fontWeight, fontFamily = fontFamily, onTextLayout = { lay = it }
    )
}

/** فقرة أو بند بعلامته ومستواه أو عنوان صغير أو شارة؛ الاتجاه من النص نفسه. */
@Composable
private fun ParaView(b: SPara, onDoubt: ((Doubt) -> Unit)?) = ByText(b.text) {
    val grids = remember(b.text) { MatrixText.pieces(b.text) }
    if (grids != null && b.doubts.isEmpty() && b.style != SStyle.TAG) Row(Modifier.padding(start = (22 * b.level).dp)) {
        if (b.style == SStyle.ITEM) Text(
            b.marker, Modifier.align(Alignment.CenterVertically).padding(end = 8.dp).widthIn(min = 14.dp),
            fontSize = 15.sp, lineHeight = 25.sp, color = Palette.Gold, fontWeight = FontWeight.Bold
        )
        MatrixView(grids, b.emphasis)
    } else when (b.style) {
        SStyle.TAG -> Badge(b.text)
        SStyle.ITEM -> Row(Modifier.padding(start = (22 * b.level).dp)) {
            Text(
                if (b.level > 0 && b.marker == "•") "–" else if (b.marker == "→" && RichText.isArabic(b.text.first())) "←" else b.marker,
                fontSize = 15.sp, lineHeight = 25.sp, color = Palette.Gold, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(end = 8.dp).widthIn(min = 14.dp)
            )
            DoubtText(emphasized(b.text, b.emphasis), b.doubts, onDoubt, fontSize = 15.sp, lineHeight = 25.sp, color = Palette.TextPrimary)
        }
        else -> DoubtText(
            emphasized(b.text, b.emphasis), b.doubts, onDoubt, fontSize = 15.sp, lineHeight = 25.sp, color = Palette.TextPrimary,
            fontWeight = if (b.style == SStyle.LABEL) FontWeight.Bold else FontWeight.Normal
        )
    }
}

/** معادلة فيها مصفوفات: كل مصفوفة شبكة بين قوسين مربعين، وما بينها في وسط ارتفاعها. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun MatrixView(pieces: List<Any>, emphasis: List<String>) {
    androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = Arrangement.spacedBy(9.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        for (p in pieces) if (p is MatrixText.Matrix) MatrixGrid(p, Modifier.align(Alignment.CenterVertically)) else {
            val t = p as String
            val arrow = t.all { it in "→←↔⇒⇔⟶ " }
            Text(
                emphasized(t, emphasis), Modifier.align(Alignment.CenterVertically),
                fontSize = 15.sp, lineHeight = 25.sp, color = if (arrow) Palette.Gold else Palette.TextPrimary
            )
        }
    }
}

@Composable
private fun MatrixGrid(m: MatrixText.Matrix, modifier: Modifier) = CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    val ink = Palette.TextPrimary
    val thin = Palette.TextSecondary
    // المصفوفة الأعرض من الدرج تُسحب أفقيًا
    Box(modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState())) {
        Row(
            Modifier.drawBehind {
                val w = 1.4.dp.toPx()
                val tick = 6.dp.toPx()
                for ((x, d) in listOf(w / 2 to tick, size.width - w / 2 to -tick)) {
                    drawLine(ink, Offset(x, 0f), Offset(x, size.height), w)
                    drawLine(ink, Offset(x, w / 2), Offset(x + d, w / 2), w)
                    drawLine(ink, Offset(x, size.height - w / 2), Offset(x + d, size.height - w / 2), w)
                }
            }.padding(horizontal = 9.dp, vertical = 4.dp)
        ) {
            for (c in m.rows[0].indices) {
                val bar = m.split > 0 && c == m.split
                Column(
                    Modifier.then(
                        if (bar) Modifier.padding(start = 9.dp).drawBehind { drawLine(thin, Offset(0f, 2.dp.toPx()), Offset(0f, size.height - 2.dp.toPx()), 1.dp.toPx()) }.padding(start = 10.dp)
                        else if (c > 0) Modifier.padding(start = 14.dp) else Modifier
                    ),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    for (row in m.rows) Text(row[c], fontSize = 15.sp, lineHeight = 25.sp, color = ink, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

/** صورة من الصفحة: تُقرأ من الملف مصغّرة عند ظهورها فقط. المستطيلة بإطار رفيع، والحرة بشكلها. */
@Composable
private fun ImageView(s: DocSession, b: SImage, rtl: Boolean) {
    val path = AppController.repo.imageFile(s.id, b.file).absolutePath
    val bmp by androidx.compose.runtime.produceState(ImageCache.get("$path#s"), path) {
        if (value == null) value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            AreaImage.load(java.io.File(path), 700)?.also { ImageCache.put("$path#s", it) }
        }
    }
    val shape = RoundedCornerShape(if (b.free) 0.dp else 8.dp)
    CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        Box(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
            Box(
                // الصورة الطويلة لا تتجاوز ارتفاع الدرج
                Modifier.fillMaxWidth(minOf(AreaImage.widthOf(b), 1.3f * b.aspect)).aspectRatio(b.aspect)
                    .then(if (b.free) Modifier else Modifier.clip(shape).border(1.dp, Palette.Divider, shape))
            ) {
                bmp?.let { androidx.compose.foundation.Image(it.asImageBitmap(), L("صورة من الصفحة", "Image from the page"), Modifier.fillMaxSize()) }
            }
        }
    }
}

@Composable
private fun ByText(text: String, content: @Composable () -> Unit) {
    val dir = if (Summary.rtl(text)) LayoutDirection.Rtl else LayoutDirection.Ltr
    CompositionLocalProvider(LocalLayoutDirection provides dir) { Box(Modifier.fillMaxWidth()) { content() } }
}

@Composable
private fun Badge(text: String) = Text(
    text, fontSize = 12.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, color = Palette.Gold,
    modifier = Modifier.border(1.dp, Palette.Gold, RoundedCornerShape(9.dp)).padding(horizontal = 8.dp, vertical = 1.dp)
)

@Composable
private fun TableView(
    rows: List<List<String>>, header: Boolean = true, tidy: Boolean = false, doubts: List<Doubt> = emptyList(), onDoubt: ((Doubt) -> Unit)? = null
) {
    val cols = rows.maxOfOrNull { it.size } ?: 1
    val line = Palette.Divider
    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp)
            .clip(RoundedCornerShape(6.dp)).border(1.dp, line, RoundedCornerShape(6.dp))
    ) {
        rows.forEachIndexed { ri, row ->
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min)
                    .background(if (header && ri == 0) Palette.NavySoft else Color.Transparent)
            ) {
                for (ci in 0 until cols) {
                    Box(
                        Modifier.weight(1f).fillMaxHeight()
                            .border(0.5.dp, line)
                            .padding(horizontal = 6.dp, vertical = 5.dp)
                    ) {
                        val cell = row.getOrNull(ci) ?: ""
                        val weight = if (header && (ri == 0 || tidy && ci == 0)) FontWeight.Bold else FontWeight.Normal
                        val mine = doubts.filter { it.row == ri && it.col == ci }
                        val lines = if (tidy) Summary.cellLines(cell) else emptyList()
                        if (lines.size < 2 && lines.none { it.tag || it.marker.isNotEmpty() }) {
                            DoubtText(AnnotatedString(cell), mine, onDoubt, fontSize = 12.sp, lineHeight = 17.sp, fontWeight = weight, color = Palette.TextPrimary)
                        } else ByText(cell) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                // أسطر الخلية مقاطع متتابعة من نصها
                                var from = 0
                                val starts = lines.map { q -> cell.indexOf(q.text, from).also { if (it >= 0) from = it + q.text.length } }
                                for ((k, q) in lines.withIndex()) if (q.tag) Badge(q.text) else Row {
                                    if (q.marker.isNotEmpty()) Text(
                                        q.marker, fontSize = 12.sp, lineHeight = 17.sp, color = Palette.Gold, fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(end = 5.dp)
                                    )
                                    val here = mine.filter { starts[k] >= 0 && it.at in starts[k] until starts[k] + q.text.length }
                                    DoubtText(AnnotatedString(q.text), here, onDoubt, shift = starts[k], fontSize = 12.sp, lineHeight = 17.sp, fontWeight = weight, color = Palette.TextPrimary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptySummary() {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            L("لا توجد ملخصات بعد", "No summaries yet"),
            fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Palette.TextPrimary
        )
        Spacer(Modifier.height(8.dp))
        Text(
            L("اختر الهايلايتر، واضغط عليه مرة ثانية وفعّل «التقاط النص»، ثم مرّر على أي سطر. ", "Pick the highlighter, tap it again and turn on “Text snap”, then run it over any line. ") +
                L("ظلّل نفس النص مرتين ليظهر مهمًا بخط عريض.\nيعمل مع العربية والإنجليزية في ملفات PDF الرقمية.", "Highlight the same text twice to make it important in bold.\nWorks with Arabic and English in digital PDFs."),
            fontSize = 13.sp, color = Palette.TextSecondary, lineHeight = 21.sp
        )
    }
}

/** تعديل نص تمييز، مع زر «ترتيب» يصلح الأسطر والترقيم. */
@Composable
private fun EditMarkDialog(initial: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L("تعديل النص", "Edit text")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp)
                )
                Text(
                    L("سطر يبدأ بـ # يصبح عنوانًا. خلايا الجدول يفصلها |. سطر فارغ يبدأ فقرة جديدة.", "A line starting with # becomes a heading. Table cells are separated by |. A blank line starts a new paragraph."),
                    fontSize = 12.sp, lineHeight = 18.sp, color = Palette.TextSecondary
                )
                Box(
                    Modifier.clip(RoundedCornerShape(18.dp))
                        .border(1.dp, Palette.Gold, RoundedCornerShape(18.dp))
                        .clickable {
                            text = text.split(Regex("\\n\\s*\\n")).joinToString("\n\n") { para ->
                                val t = para.trim()
                                if (t.startsWith("#") || t.startsWith(RichText.VERBATIM) || t.split('\n').all { it.contains('|') }) t
                                else TextTidy.sentences(TextTidy.clean(t)).joinToString(" ")
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(L("ترتيب النص", "Tidy text"), fontSize = 14.sp, color = Palette.GoldDeep, fontWeight = FontWeight.Bold)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (text.isNotBlank()) onSave(text.trim()) }) { Text(L("حفظ", "Save")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L("إلغاء", "Cancel")) } }
    )
}
