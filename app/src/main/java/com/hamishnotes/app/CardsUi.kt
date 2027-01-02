package com.hamishnotes.app

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * مكان بطاقات: كل البطاقات، أو الصعبة، أو مادة/مجلد (key = المسار، "" = بلا مادة)، أو مستند (key = معرّفه).
 * يُستعمل للتنقل في نافذة البطاقات، ولمكان حفظ البطاقة الجديدة، ولنطاق الحذف.
 */
data class CardPlace(val kind: Int, val key: String = "") {
    companion object {
        const val ALL = 0
        const val HARD = 1
        const val FOLDER = 2
        const val DOC = 3
        val All = CardPlace(ALL)
        val Hard = CardPlace(HARD)
        fun folder(path: String) = CardPlace(FOLDER, path)
        fun doc(id: String) = CardPlace(DOC, id)
    }

    fun matches(dc: DeckCard): Boolean = when (kind) {
        ALL -> true
        HARD -> dc.starred
        FOLDER -> if (key.isEmpty()) dc.path.isEmpty() else inFolder(dc.path, key)
        else -> dc.docId == key
    }

    /** مكان صالح لحفظ بطاقة (مادة/مجلد أو مستند). */
    val savable get() = kind == FOLDER || kind == DOC
}

fun cardDoc(id: String): DocEntry? = AppController.library.firstOrNull { it.id == id }

/** اسم المكان كاملًا: «المادة › المجلد › الملف». */
fun placeLabel(p: CardPlace): String = when (p.kind) {
    CardPlace.ALL -> L("كل البطاقات", "All cards")
    CardPlace.HARD -> L("البطاقات الصعبة في كل مكان", "Hard cards everywhere")
    CardPlace.FOLDER -> if (p.key.isEmpty()) L("بلا موضوع", "No topic") else folderLabel(p.key)
    else -> cardDoc(p.key)?.let { d -> if (d.folder.isEmpty()) d.name else folderLabel(d.folder) + " › " + d.name } ?: L("ملف", "Document")
}

/** اسم قصير: آخر جزء فقط. */
fun placeShort(p: CardPlace): String = when (p.kind) {
    CardPlace.FOLDER -> if (p.key.isEmpty()) L("بلا موضوع", "No topic") else leafOf(p.key)
    CardPlace.DOC -> cardDoc(p.key)?.name ?: L("ملف", "Document")
    else -> placeLabel(p)
}

/** المكان الذي تُحفظ فيه البطاقة الجديدة انطلاقًا من مكان العرض. */
fun savePlaceFor(p: CardPlace): CardPlace = if (p.savable) p else CardPlace.folder("")

/**
 * قائمة المواضيع: المواد، والسهم يفتح فروعها ثم ملفاتها. showAll يضيف «كل البطاقات» و«الصعبة».
 * counts يعيد عدد بطاقات كل مكان (null = لا يُعرض). docFilter يحدد الملفات التي تظهر.
 */
@Composable
fun CardPlaceMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    selected: CardPlace?,
    showAll: Boolean,
    counts: ((CardPlace) -> Int?)?,
    docFilter: (DocEntry) -> Boolean,
    width: Dp = 330.dp,
    onPick: (CardPlace) -> Unit
) {
    val c = AppController
    val selPath = when (selected?.kind) {
        CardPlace.FOLDER -> selected.key
        CardPlace.DOC -> cardDoc(selected.key)?.folder.orEmpty()
        else -> ""
    }
    var open by remember(expanded) {
        // المكان المختار يظهر مفتوحًا مع كل ما فوقه
        val s = HashSet<String>()
        var p = selPath
        if (selected?.kind == CardPlace.FOLDER) p = parentOf(p)
        while (p.isNotEmpty()) { s.add(p); p = parentOf(p) }
        if (selected?.kind == CardPlace.DOC && selPath.isNotEmpty()) s.add(selPath)
        mutableStateOf<Set<String>>(s)
    }
    val docsBy = remember(expanded, c.library.size) { c.library.filter { !it.isMap && docFilter(it) }.groupBy { it.folder } }
    DropdownMenu(
        expanded = expanded, onDismissRequest = onDismiss,
        shape = RoundedCornerShape(14.dp), containerColor = DlgColors.card,
        border = BorderStroke(1.dp, DlgColors.border), shadowElevation = 14.dp,
        modifier = Modifier.widthIn(min = width, max = width + 80.dp).heightIn(max = 520.dp)
    ) {
        @Composable
        fun row(place: CardPlace, icon: Int, label: String, depth: Int, caret: Boolean?, onCaret: () -> Unit = {}) {
            val sel = place == selected
            Row(
                Modifier.padding(horizontal = 6.dp).fillMaxWidth().clip(RoundedCornerShape(9.dp))
                    .background(if (sel) Lib.accentSoft else Color.Transparent)
                    .clickable { onPick(place); onDismiss() }
                    .padding(start = (10 + depth * 22).dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (caret != null) {
                    Box(Modifier.size(22.dp).clip(CircleShape).clickable(onClick = onCaret), contentAlignment = Alignment.Center) {
                        PhIcon(R.drawable.ph_caret_down, DlgColors.sub, 14.dp, if (caret) L("طي", "Collapse") else L("فتح", "Expand"),
                            Modifier.rotate(if (caret) 0f else if (I18n.english) -90f else 90f))
                    }
                    Spacer(Modifier.width(4.dp))
                } else if (depth > 0 || place.kind == CardPlace.FOLDER) Spacer(Modifier.width(26.dp))
                PhIcon(icon, if (sel) Lib.accentDeep else DlgColors.sub, 16.dp)
                Spacer(Modifier.width(9.dp))
                Text(
                    label, fontSize = 14.sp, color = if (sel) Lib.accentDeep else DlgColors.text,
                    fontWeight = if (sel) FontWeight.ExtraBold else FontWeight.Normal,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                )
                counts?.invoke(place)?.let { n ->
                    Spacer(Modifier.width(8.dp))
                    Text("$n", fontSize = 12.sp, color = DlgColors.sub, fontWeight = FontWeight.SemiBold)
                }
                if (sel) {
                    Spacer(Modifier.width(6.dp))
                    PhIcon(R.drawable.ph_check, Lib.accentDeep, 16.dp)
                }
            }
        }
        @Composable
        fun header(t: String) = Text(
            t, fontSize = 11.sp, letterSpacing = 1.sp, fontWeight = FontWeight.ExtraBold, color = DlgColors.sub,
            modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp)
        )
        @Composable
        fun divider() = Box(Modifier.padding(horizontal = 14.dp, vertical = 5.dp).fillMaxWidth().height(1.dp).background(DlgColors.border))

        if (showAll) {
            row(CardPlace.All, R.drawable.ph_cards, L("كل البطاقات", "All cards"), 0, null)
            row(CardPlace.Hard, R.drawable.ph_star, L("البطاقات الصعبة في كل مكان", "Hard cards everywhere"), 0, null)
        }
        row(CardPlace.folder(""), R.drawable.ph_cards, L("بلا موضوع", "No topic"), 0, null)
        divider()
        header(L("المواضيع", "TOPICS"))
        fun toggle(p: String) { open = if (p in open) open - p else open + p }
        @Composable
        fun folder(path: String, depth: Int) {
            val kids = c.childrenOf(path)
            val docs = docsBy[path].orEmpty()
            val hasInside = kids.isNotEmpty() || docs.isNotEmpty()
            val isOpen = path in open
            row(CardPlace.folder(path), R.drawable.ph_folder, leafOf(path), depth, if (hasInside) isOpen else null) { toggle(path) }
            if (isOpen) {
                kids.forEach { folder(it, depth + 1) }
                docs.forEach { d -> row(CardPlace.doc(d.id), R.drawable.ph_note, d.name, depth + 1, null) }
            }
        }
        c.folders.toList().forEach { folder(it, 0) }
    }
}

/** زر يعرض مكان الحفظ كاملًا ويفتح قائمة المواضيع. */
@Composable
fun CardPlaceField(place: CardPlace, label: String, modifier: Modifier = Modifier, showAll: Boolean = false, onPick: (CardPlace) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Box(modifier) {
        Row(
            Modifier.fillMaxWidth().clip(shape).background(DlgColors.card)
                .border(1.5.dp, if (open) DlgColors.focus else DlgColors.border, shape)
                .clickable { open = true }.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PhIcon(if (place.kind == CardPlace.DOC) R.drawable.ph_note else R.drawable.ph_folder, Lib.accentDeep, 18.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(label, fontSize = 11.sp, color = DlgColors.sub, fontWeight = FontWeight.SemiBold)
                Text(
                    placeLabel(place), fontSize = 14.sp, color = DlgColors.text, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
            }
            PhIcon(if (open) R.drawable.ph_caret_up else R.drawable.ph_caret_down, DlgColors.sub, 16.dp)
        }
        CardPlaceMenu(open, { open = false }, place, showAll, null, { true }, onPick = onPick)
    }
}

/** حقل نص متعدد الأسطر بعنوان صغير داخله (وجه البطاقة وظهرها). */
@Composable
fun CardTextField(value: String, onValueChange: (String) -> Unit, label: String, minHeight: Dp = 0.dp) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier.fillMaxWidth().heightIn(min = minHeight).clip(shape).background(DlgColors.field)
            .border(1.5.dp, DlgColors.fieldBorder, shape).padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Text(label, fontSize = 11.sp, color = DlgColors.sub)
        Spacer(Modifier.height(3.dp))
        BasicTextField(
            value = value, onValueChange = onValueChange,
            textStyle = TextStyle(fontSize = 15.sp, color = DlgColors.text),
            cursorBrush = SolidColor(DlgColors.focus),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** بطاقة جديدة: العنوان والمحتوى، و«حفظ في» (مادة أو فرع أو ملف)، و«حفظ وإضافة أخرى». */
@Composable
fun NewCardDialog(initial: CardPlace, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var front by remember { mutableStateOf("") }
    var back by remember { mutableStateOf("") }
    var place by remember { mutableStateOf(savePlaceFor(initial)) }
    var added by remember { mutableStateOf(0) }
    val ok = front.isNotBlank() && back.isNotBlank()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val shape = RoundedCornerShape(24.dp)
        Column(
            Modifier.padding(20.dp).widthIn(max = 520.dp).fillMaxWidth()
                .shadow(18.dp, shape).clip(shape).background(DlgColors.card).border(1.dp, DlgColors.border, shape)
                .verticalScroll(rememberScrollState()).padding(22.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Lib.accentSoft), contentAlignment = Alignment.Center) {
                    PhIcon(R.drawable.ph_pencil, CardTeal, 22.dp)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        L("بطاقة جديدة", "New card") + if (added > 0) L(" · أُضيفت $added", " · {1} added", added) else "",
                        fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = DlgColors.text
                    )
                    Text(L("اكتب السؤال والجواب", "Type the question and the answer"), fontSize = 12.5.sp, color = DlgColors.sub)
                }
            }
            Spacer(Modifier.height(14.dp))
            CardTextField(front, { front = it }, L("العنوان (الوجه)", "Title (front)"))
            Spacer(Modifier.height(8.dp))
            CardTextField(back, { back = it }, L("المحتوى (الظهر)", "Content (back)"), minHeight = 110.dp)
            Text(
                L("حفظ في", "SAVE TO"), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = DlgColors.sub,
                modifier = Modifier.padding(top = 16.dp, bottom = 6.dp, start = 2.dp)
            )
            CardPlaceField(place, L("موضوع أو فرع أو ملف", "Topic, folder or document")) { place = it }
            Text(
                L("اختر موضوعًا أو فرعًا لتكون من بطاقاته، أو ملفًا لتصبح من بطاقات الملف", "Pick a topic or a folder for its cards, or a document to make it that document’s card"),
                fontSize = 12.sp, color = DlgColors.sub, modifier = Modifier.padding(top = 8.dp)
            )
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DlgButton(L("إغلاق", "Close"), primary = false, modifier = Modifier.weight(1f), onClick = onDismiss)
                DlgButton(L("حفظ وإضافة أخرى", "Save and add another"), primary = true, enabled = ok, modifier = Modifier.weight(1f)) {
                    val f = front
                    val b = back
                    val p = place
                    if (p.kind == CardPlace.DOC) {
                        scope.launch {
                            if (CardDeck.addToDoc(p.key, listOf(f to b)).isNotEmpty()) added++
                        }
                        front = ""
                        back = ""
                    } else if (CardDeck.addLoose(f, b, p.key)) {
                        added++
                        front = ""
                        back = ""
                    }
                }
            }
        }
    }
}

/**
 * نافذة البطاقات: تملأ الشاشة، فيها التنقل بين المواضيع، وشريط التقدّم، والبطاقة، وأزرار التعديل والصعبة والحذف.
 * كل تعديل يُحفظ في مكان البطاقة الأصلي.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CardsScreen(initial: CardPlace, onDismiss: () -> Unit) {
    val c = AppController
    val scope = rememberCoroutineScope()
    var place by remember { mutableStateOf(initial) }
    var all by remember { mutableStateOf<List<DeckCard>?>(null) }
    LaunchedEffect(CardDeck.version) {
        val list = CardDeck.collect(null)
        all = list
        scope.launch(NonCancellable) { CardReview.applyMarks(c.appContext, list) }
    }
    // مواعيد المراجعة المشتركة مع الويدجت
    var srs by remember { mutableStateOf<Map<String, SrsState>>(emptyMap()) }
    LaunchedEffect(Unit) { srs = withContext(Dispatchers.IO) { WidgetData.srs(c.appContext) } }
    var rating by remember { mutableStateOf(false) }
    // ملف مفتوح: بطاقاته مباشرة من الجلسة (تتحدث فورًا)
    val live = if (place.kind == CardPlace.DOC) c.tabs.firstOrNull { it.id == place.key && it.status is SessionStatus.Ready } else null
    val loaded: List<DeckCard>? = if (live != null) {
        val e = cardDoc(live.id)
        live.customCards.map { DeckCard(it, live.id, e?.name ?: live.title, subjectOf(e?.folder.orEmpty()), it.id in live.starred, e?.folder.orEmpty()) }
    } else all?.filter { place.matches(it) }
    var hardOnly by remember { mutableStateOf(false) }
    var shuffled by remember { mutableStateOf<List<String>?>(null) }
    var flipped by remember { mutableStateOf(setOf<String>()) }
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<DeckCard?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var topics by remember { mutableStateOf(false) }
    val base = (loaded ?: emptyList()).filter { !hardOnly || it.starred }
    val deck = shuffled?.let { order -> order.mapNotNull { id -> base.firstOrNull { it.card.id == id } } + base.filter { it.card.id !in order } } ?: base
    val pager = rememberPagerState(pageCount = { deck.size })
    LaunchedEffect(place) {
        hardOnly = false
        shuffled = null
        flipped = emptySet()
        pager.scrollToPage(0)
    }
    fun restart() {
        flipped = emptySet()
        scope.launch { pager.scrollToPage(0) }
    }
    /** يحفظ التقييم وعلامة الصعبة، ثم ينتقل إلى البطاقة التالية. */
    fun rate(dc: DeckCard, r: Int) {
        if (rating) return
        rating = true
        scope.launch {
            try {
                // في «الصعبة فقط» تخرج البطاقة من القائمة وحدها فتظهر التالية مكانها
                val leaves = (hardOnly || place.kind == CardPlace.HARD) && r != 1
                val at = pager.currentPage
                // الحفظ يكتمل حتى لو أُغلقت الصفحة
                withContext(NonCancellable) {
                    srs = CardReview.rate(c.appContext, dc.card.id, r)
                    flipped = flipped - dc.card.id
                    if (dc.starred != (r == 1)) CardDeck.toggleStar(dc)
                    Widgets.refresh(c.appContext, Widgets.Group.CARDS)
                }
                if (!leaves) {
                    if (at < deck.lastIndex) pager.animateScrollToPage(at + 1)
                    else c.say(MsgKind.DONE, L("وصلت إلى آخر بطاقة", "You reached the last card"))
                }
            } finally { rating = false }
        }
    }
    val counts: (CardPlace) -> Int? = { p ->
        all?.let { list ->
            if (p.kind == CardPlace.DOC && p.key == live?.id) live.customCards.size else list.count { p.matches(it) }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Palette.Background)) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val narrow = maxWidth < 640.dp
                val short = maxHeight < 500.dp
                Column(Modifier.fillMaxSize().padding(start = 22.dp, end = 22.dp, top = if (short) 10.dp else 18.dp, bottom = if (short) 10.dp else 16.dp)) {
                    // الرأس: العنوان والموضوع، ثم الأزرار
                    val buttons: @Composable () -> Unit = {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            TopChip(R.drawable.ph_plus, L("بطاقة جديدة", "New card")) { adding = true }
                            if (place.kind != CardPlace.HARD) {
                                val hardN = (loaded ?: emptyList()).count { it.starred }
                                TopChip(R.drawable.ph_star, L("الصعبة فقط · $hardN", "Hard only · {1}", hardN), selected = hardOnly) { hardOnly = !hardOnly; restart() }
                            }
                            if (deck.size > 1) TopChip(R.drawable.ph_rotate, L("خلط", "Shuffle")) {
                                shuffled = deck.map { it.card.id }.shuffled(); restart()
                            }
                            TopChip(R.drawable.ph_trash, L("حذف…", "Delete…"), danger = true) { deleting = true }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(Lib.accentSoft), contentAlignment = Alignment.Center) {
                            PhIcon(R.drawable.ph_cards, CardTeal, 22.dp)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                L("بطاقات المراجعة", "Review cards"), fontFamily = Fonts.Display, fontWeight = FontWeight.Bold,
                                fontSize = 20.sp, color = Lib.text, maxLines = 1
                            )
                            Box {
                                val s = RoundedCornerShape(10.dp)
                                Row(
                                    Modifier.padding(top = 3.dp).clip(s).border(1.5.dp, Lib.accent, s).clickable { topics = true }
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    PhIcon(
                                        when (place.kind) {
                                            CardPlace.DOC -> R.drawable.ph_note
                                            CardPlace.FOLDER -> R.drawable.ph_folder
                                            CardPlace.HARD -> R.drawable.ph_star
                                            else -> R.drawable.ph_cards
                                        }, Lib.accentDeep, 14.dp
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        placeShort(place), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Lib.accentDeep,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 260.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    PhIcon(if (topics) R.drawable.ph_caret_up else R.drawable.ph_caret_down, Lib.accentDeep, 13.dp, L("تغيير الموضوع", "Change topic"))
                                }
                                CardPlaceMenu(topics, { topics = false }, place, showAll = true, counts = counts, docFilter = { d ->
                                    all?.any { it.docId == d.id } == true || d.id == live?.id
                                }) { place = it }
                            }
                        }
                        if (!narrow) {
                            Spacer(Modifier.width(10.dp))
                            buttons()
                        }
                        Spacer(Modifier.width(4.dp))
                        Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onDismiss), contentAlignment = Alignment.Center) {
                            PhIcon(R.drawable.ph_close, Lib.muted, 20.dp, L("إغلاق", "Close"))
                        }
                    }
                    if (narrow) {
                        Spacer(Modifier.height(10.dp))
                        Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) { buttons() }
                    }
                    // شريط التقدّم
                    Row(Modifier.padding(top = 14.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (deck.isEmpty()) "0 / 0" else "${pager.currentPage + 1} / ${deck.size}",
                            fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = Lib.muted
                        )
                        Spacer(Modifier.width(12.dp))
                        val frac = if (deck.isEmpty()) 0f else (pager.currentPage + 1f) / deck.size
                        val anim by animateFloatAsState(frac, tween(250), label = "progress")
                        Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(Lib.line)) {
                            Box(Modifier.fillMaxWidth(anim).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(Lib.accent))
                        }
                    }
                    when {
                        loaded == null -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                            androidx.compose.material3.CircularProgressIndicator(color = Lib.accent)
                        }
                        deck.isEmpty() -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                            Text(
                                if (hardOnly || place.kind == CardPlace.HARD) L("لا توجد بطاقات مميزة بنجمة هنا. قيّم أي بطاقة «صعب» لتظهر هنا.", "No hard cards here. Rate any card “Hard” to see it here.")
                                else L("لا توجد بطاقات هنا بعد. اضغط «بطاقة جديدة»، أو حدد نصًا في المستند أو الملخص واختر «اجعله بطاقة».", "No cards here yet. Tap “New card”, or select text in a document or summary and choose “Make it a card”."),
                                fontSize = 15.sp, lineHeight = 24.sp, color = Lib.muted, textAlign = TextAlign.Center,
                                modifier = Modifier.widthIn(max = 460.dp)
                            )
                        }
                        else -> {
                            HorizontalPager(
                                state = pager, pageSpacing = 16.dp,
                                modifier = Modifier.fillMaxWidth().weight(1f)
                            ) { i ->
                                val dc = deck[i]
                                val isFlipped = dc.card.id in flipped
                                BigFlipCard(dc, isFlipped, showSource = place.kind != CardPlace.DOC, short = short && !narrow) {
                                    flipped = if (isFlipped) flipped - dc.card.id else flipped + dc.card.id
                                }
                            }
                            val cur = deck.getOrNull(pager.currentPage)
                            val prev: @Composable () -> Unit = {
                                NavCircle(false, pager.currentPage > 0, L("السابقة", "Previous")) {
                                    scope.launch { pager.animateScrollToPage(pager.currentPage - 1) }
                                }
                            }
                            val next: @Composable () -> Unit = {
                                NavCircle(true, pager.currentPage < deck.lastIndex, L("التالية", "Next")) {
                                    scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
                                }
                            }
                            if (cur != null) {
                                val rates: @Composable (Modifier) -> Unit = { m ->
                                    RateRow(cur.card.id in flipped, CardReview.intervals(srs[cur.card.id]), m) { rate(cur, it) }
                                }
                                val edit: @Composable () -> Unit = {
                                    ActionPill(R.drawable.ph_pencil, L("تعديل", "Edit"), Lib.text) { editing = cur }
                                    ActionPill(R.drawable.ph_trash, L("حذف", "Delete"), DlgColors.danger) {
                                        scope.launch { CardDeck.deleteWithUndo(listOf(cur)) { L("حُذفت البطاقة", "Card deleted") } }
                                    }
                                }
                                // الشاشة القصيرة (هاتف بالعرض): الأزرار في صف السهمين لتبقى البطاقة أكبر
                                if (short && !narrow) Row(
                                    Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically
                                ) {
                                    prev()
                                    Row(Modifier.weight(1f).padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                                        rates(Modifier.weight(1f).widthIn(max = 340.dp))
                                        edit()
                                    }
                                    next()
                                } else Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    rates(Modifier.widthIn(max = 480.dp).fillMaxWidth())
                                    Spacer(Modifier.height(10.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { edit() }
                                }
                            }
                            if (!short || narrow) Row(verticalAlignment = Alignment.CenterVertically) {
                                prev()
                                Text(
                                    L("انقر البطاقة لقلبها، واسحب للتنقل", "Tap a card to flip it, swipe to move"),
                                    fontSize = 12.sp, color = Lib.muted, textAlign = TextAlign.Center, modifier = Modifier.weight(1f)
                                )
                                next()
                            }
                        }
                    }
                }
            }
            AppMessageHost(Modifier.align(Alignment.BottomCenter), bottom = 70.dp, inDialog = true)
            UndoBarHost(Modifier.align(Alignment.BottomCenter), bottom = 14.dp, inDialog = true)
        }
    }
    if (adding) NewCardDialog(savePlaceFor(place)) { adding = false }
    if (deleting) DeleteCardsDialog(place) { deleting = false }
    editing?.let { ec ->
        AddCardDialog(ec.card.front, ec.card.back, title = L("تعديل البطاقة", "Edit card"), confirm = L("حفظ", "Save"), onSave = { f, b ->
            scope.launch { CardDeck.update(ec, f, b) }
            editing = null
        }, onDismiss = { editing = null })
    }
}

/** صعب وجيد وسهل، وتحت كل منها متى تعود البطاقة. تظهر بعد قلب البطاقة، ومكانها محجوز قبله كي لا تتحرك الصفحة. */
@Composable
private fun RateRow(shown: Boolean, days: List<Int>, modifier: Modifier, onRate: (Int) -> Unit) {
    Box(modifier.height(50.dp)) {
        if (shown) Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(L("صعب", "Hard") to FolderColor.RED, L("جيد", "Good") to FolderColor.BLUE, L("سهل", "Easy") to FolderColor.GREEN).forEachIndexed { i, (name, color) ->
                Column(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(14.dp)).background(color.face).clickable { onRate(i + 1) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
                ) {
                    Text(name, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
                    Text(Flashcards.intervalLabel(days[i]), fontSize = 12.sp, lineHeight = 15.sp, color = Color.White, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun TopChip(icon: Int, label: String, selected: Boolean = false, danger: Boolean = false, onClick: () -> Unit) {
    val s = RoundedCornerShape(12.dp)
    val fg = when {
        danger -> DlgColors.danger
        selected -> Palette.GoldDeep
        else -> Lib.text
    }
    val border = when {
        danger -> DlgColors.danger.copy(alpha = 0.45f)
        selected -> Palette.Gold
        else -> Lib.line
    }
    Row(
        Modifier.clip(s).background(if (selected) Palette.Gold.copy(alpha = 0.12f) else Color.Transparent)
            .border(1.5.dp, border, s).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PhIcon(icon, fg, 15.dp)
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = fg, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun ActionPill(icon: Int, label: String, color: Color, onClick: () -> Unit) {
    val s = RoundedCornerShape(12.dp)
    Row(
        Modifier.clip(s).background(DlgColors.secondary).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PhIcon(icon, color, 16.dp)
        Spacer(Modifier.width(7.dp))
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = color, maxLines = 1)
    }
}

@Composable
private fun NavCircle(next: Boolean, enabled: Boolean, desc: String, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).alpha(if (enabled) 1f else 0.35f).clip(CircleShape)
            .background(if (next) Lib.accent else Color.Transparent)
            .border(1.5.dp, if (next) Lib.accent else Lib.line, CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        // السهم يتبع اتجاه اللغة
        val forward = next == I18n.english
        PhIcon(
            R.drawable.ph_caret_down, if (next) Color.White else Lib.accentDeep, 20.dp, desc,
            Modifier.rotate(if (forward) -90f else 90f)
        )
    }
}

/** يتلاشى طرف النص حين تكون له بقية في تلك الجهة. */
private fun Modifier.fadeMore(scroll: ScrollState): Modifier = graphicsLayer {
    compositingStrategy = if (scroll.maxValue in 1 until Int.MAX_VALUE) CompositingStrategy.Offscreen else CompositingStrategy.Auto
}.drawWithContent {
    drawContent()
    val edge = 28.dp.toPx().coerceAtMost(size.height / 3)
    if (scroll.canScrollBackward) drawRect(
        Brush.verticalGradient(listOf(Color.Transparent, Color.Black), 0f, edge), size = Size(size.width, edge), blendMode = BlendMode.DstIn
    )
    if (scroll.canScrollForward) drawRect(
        Brush.verticalGradient(listOf(Color.Black, Color.Transparent), size.height - edge, size.height),
        topLeft = Offset(0f, size.height - edge), size = Size(size.width, edge), blendMode = BlendMode.DstIn
    )
}

/** البطاقة الكبيرة: تنقلب عند النقر، السؤال على الوجه والجواب على خلفية ذهبية فاتحة. */
@Composable
private fun BigFlipCard(dc: DeckCard, flipped: Boolean, showSource: Boolean, short: Boolean, onFlip: () -> Unit) {
    val angle by animateFloatAsState(if (flipped) 180f else 0f, tween(380), label = "flip")
    val showBack = angle > 90f
    val shape = RoundedCornerShape(22.dp)
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer {
                rotationY = angle
                cameraDistance = 14f * density
            }
            .clip(shape)
            .background(if (showBack) Palette.Ivory else if (ThemeState.light) Color.White else Palette.Surface)
            .border(1.5.dp, if (showBack) Palette.Gold else Lib.line, shape)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onFlip)
    ) {
        // النص بين الرأس والعبارة السفلية: القصير في الوسط، والطويل يُمرَّر داخل مساحته. ولكل وجه موضع تمريره
        val scroll = key(showBack) { rememberScrollState() }
        // السحب من أي مكان في البطاقة يمرّر النص ولا يقلبها
        Box(Modifier.fillMaxSize().graphicsLayer { rotationY = if (showBack) 180f else 0f }.scrollable(scroll, Orientation.Vertical, reverseDirection = true)) {
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 14.dp, top = if (short) 9.dp else 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (showBack) L("الجواب", "ANSWER") else L("السؤال", "QUESTION"),
                    fontSize = 11.sp, letterSpacing = 1.sp, fontWeight = FontWeight.ExtraBold, color = Lib.muted,
                    modifier = Modifier.weight(1f)
                )
                if (showSource) Text(
                    dc.source + if (dc.path.isNotEmpty()) " · ${folderLabel(dc.path)}" else "",
                    fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (dc.docId == null) CardTeal else Lib.muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(8.dp)).background(DlgColors.secondary)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
            Column(
                Modifier.align(Alignment.Center).fillMaxWidth().padding(top = if (short) 36.dp else 42.dp, bottom = if (short) 28.dp else 42.dp).fadeMore(scroll).verticalScroll(scroll)
                    .padding(horizontal = 30.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (!showBack) {
                    Text(
                        dc.card.front, fontSize = 26.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold,
                        fontFamily = Fonts.Display, color = Lib.text, textAlign = TextAlign.Center,
                        modifier = Modifier.widthIn(max = 620.dp)
                    )
                } else {
                    Text(
                        dc.card.front.lineSequence().first(), fontSize = 13.sp, color = Palette.GoldDeep,
                        fontWeight = FontWeight.Bold, textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.width(48.dp).height(2.dp).background(Palette.Gold))
                    Spacer(Modifier.height(12.dp))
                    Text(
                        dc.card.back, fontSize = 18.sp, lineHeight = 28.sp, color = Palette.TextPrimary, textAlign = TextAlign.Center,
                        modifier = Modifier.widthIn(max = 620.dp)
                    )
                }
            }
            Row(Modifier.align(Alignment.BottomCenter).padding(bottom = if (short) 8.dp else 14.dp), verticalAlignment = Alignment.CenterVertically) {
                PhIcon(R.drawable.ph_flip, Lib.muted, 14.dp)
                Spacer(Modifier.width(6.dp))
                Text(
                    if (showBack) L("انقر لإرجاعها", "Tap to flip back") else L("انقر لرؤية الجواب · اسحب للتنقل", "Tap to see the answer · swipe to move"),
                    fontSize = 12.sp, color = Lib.muted
                )
            }
        }
    }
}
