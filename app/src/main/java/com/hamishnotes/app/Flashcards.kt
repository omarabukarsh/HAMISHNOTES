package com.hamishnotes.app

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.TextButton
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.math.roundToInt

/** حالة بطاقة في المراجعة المتباعدة: سهولة، فاصل بالأيام، يوم الاستحقاق (epochDay)، عدد مرات النجاح. */
data class SrsState(val ease: Float, val interval: Int, val due: Long, val reps: Int, val intro: Long = -1L)

/** بطاقة يصنعها المستخدم: الوجه عنوان، والظهر المحتوى. */
data class Card(val id: String, val front: String, val back: String, val cloze: Boolean = false)

object Flashcards {
    // ---------- الجدولة (SM-2 مبسطة) ----------

    fun today(): Long = LocalDate.now().toEpochDay()

    /** 0 مرة أخرى، 1 صعب، 2 جيد، 3 سهل. */
    fun schedule(s: SrsState?, rating: Int): SrsState {
        val cur = s ?: SrsState(2.5f, 0, today(), 0, intro = today())
        return when (rating) {
            0 -> cur.copy(ease = (cur.ease - 0.2f).coerceAtLeast(1.3f), interval = 0, due = today(), reps = 0)
            1 -> {
                val i = maxOf(1, (cur.interval * 1.2f).roundToInt())
                cur.copy(ease = (cur.ease - 0.15f).coerceAtLeast(1.3f), interval = i, due = today() + i, reps = cur.reps + 1)
            }
            2 -> {
                val i = when (cur.reps) {
                    0 -> 1
                    1 -> 3
                    else -> maxOf(cur.interval + 1, (cur.interval * cur.ease).roundToInt())
                }
                cur.copy(interval = i, due = today() + i, reps = cur.reps + 1)
            }
            else -> {
                val base = when (cur.reps) {
                    0 -> 3
                    1 -> 5
                    else -> maxOf(cur.interval + 2, (cur.interval * cur.ease * 1.3f).roundToInt())
                }
                cur.copy(ease = cur.ease + 0.15f, interval = base, due = today() + base, reps = cur.reps + 1)
            }
        }
    }

    fun intervalLabel(days: Int): String = when {
        days <= 0 -> L("الآن", "now")
        days == 1 -> L("غدًا", "tomorrow")
        days < 30 -> L("$days يوم", "{1} days", days)
        else -> L("${days / 30} شهر", "{1} months", days / 30)
    }

    /** البطاقات المستحقة اليوم، والجديدة بحد 20 بطاقة جديدة في اليوم (لا في كل جلسة). */
    fun dueCards(cards: List<Card>, state: Map<String, SrsState>): List<Card> {
        val t = today()
        val due = cards.filter { c -> state[c.id]?.let { it.due <= t } ?: false }
        val introducedToday = state.values.count { it.intro == t }
        val fresh = cards.filter { it.id !in state }.take((20 - introducedToday).coerceAtLeast(0))
        return due + fresh
    }
}

/** بطاقات ملف مفتوح: نافذة البطاقات على هذا الملف (ومنها التنقل لأي موضوع). */
@Composable
fun StudyDialog(s: DocSession, @Suppress("UNUSED_PARAMETER") cards: List<Card>, onDismiss: () -> Unit) {
    CardsScreen(CardPlace.doc(s.id), onDismiss)
}

/** إضافة بطاقة أو تعديلها: العنوان (الوجه) والمحتوى (الظهر) يكتبهما المستخدم. */
@Composable
fun AddCardDialog(
    initialFront: String,
    initialBack: String,
    title: String = L("بطاقة جديدة", "New card"),
    confirm: String = L("إضافة", "Add"),
    onSave: (String, String) -> Unit,
    onDismiss: () -> Unit,
    dismissLabel: String = L("إلغاء", "Cancel")
) {
    var front by remember { mutableStateOf(initialFront) }
    var back by remember { mutableStateOf(initialBack) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                androidx.compose.material3.OutlinedTextField(
                    value = front, onValueChange = { front = it },
                    label = { Text(L("عنوان البطاقة", "Card title")) }, modifier = Modifier.fillMaxWidth()
                )
                androidx.compose.material3.OutlinedTextField(
                    value = back, onValueChange = { back = it },
                    label = { Text(L("محتوى البطاقة", "Card content")) }, modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp)
                )
            }
        },
        confirmButton = {
            TextButton(enabled = front.isNotBlank() && back.isNotBlank(), onClick = { onSave(front, back) }) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismissLabel) } }
    )
}

/** اختيار المادة: «بلا مادة» ثم مواد المكتبة. */
@Composable
fun SubjectChips(selected: String, onSelect: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ChoiceChip(L("بلا مادة", "No subject"), selected.isEmpty()) { onSelect("") }
        AppController.folders.toList().forEach { f -> ChoiceChip(f, selected == f) { onSelect(f) } }
    }
}

/** بطاقة جديدة من المكتبة أو الأداة: تبدأ بالمادة/المجلد المفتوح، ويمكن اختيار فرع أو ملف. */
@Composable
fun NewLooseCardDialog(initialFolder: String, onDismiss: () -> Unit) {
    NewCardDialog(CardPlace.folder(initialFolder), onDismiss)
}

/** مراجعة من المكتبة: folder = null لكل البطاقات، وإلا بطاقات المادة أو المجلد. */
@Composable
fun DeckDialog(folder: String?, onDismiss: () -> Unit) {
    CardsScreen(if (folder == null) CardPlace.All else CardPlace.folder(folder), onDismiss)
}

/**
 * حذف البطاقات دفعة واحدة: هذا الموضوع، أو مادة/مجلد/ملف يُختار من قائمة المواضيع، أو كل البطاقات.
 * بطاقات الملفات لا تُحذف إلا بتحديد مربعها (إلا إن كان النطاق ملفًا). تظهر بعد الحذف لوحة «تراجع» لمدة 10 ثوانٍ.
 */
@Composable
fun DeleteCardsDialog(folder: String?, onDismiss: () -> Unit) {
    DeleteCardsDialog(if (folder == null) CardPlace.All else CardPlace.folder(folder), onDismiss)
}

@Composable
fun DeleteCardsDialog(current: CardPlace, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var all by remember { mutableStateOf<List<DeckCard>?>(null) }
    LaunchedEffect(Unit) { all = CardDeck.collect(null) }
    val hasTopic = current.kind != CardPlace.ALL
    // 0 = هذا الموضوع، 1 = مكان يُختار، 2 = كل البطاقات
    var mode by remember { mutableStateOf(if (hasTopic) 0 else 2) }
    var picked by remember {
        mutableStateOf(if (current.savable) current else CardPlace.folder(AppController.folders.firstOrNull().orEmpty()))
    }
    var withDocs by remember { mutableStateOf(false) }
    val loaded = all ?: emptyList()
    val scopePlace = when (mode) { 0 -> current; 1 -> picked; else -> CardPlace.All }
    val scoped = loaded.filter { scopePlace.matches(it) }
    val docOnly = scopePlace.kind == CardPlace.DOC
    val docCount = scoped.count { it.docId != null }
    val target = scoped.filter { docOnly || withDocs || it.docId == null }
    AppDialog(
        icon = R.drawable.ph_trash,
        title = L("حذف البطاقات", "Delete cards"),
        subtitle = L("يمكنك التراجع خلال 10 ثوانٍ من اللوحة التي تظهر في الأسفل", "You can undo this for 10 seconds from the panel at the bottom"),
        confirm = L("حذف ${target.size} بطاقة", "Delete {1} cards", target.size),
        confirmEnabled = target.isNotEmpty(),
        danger = true,
        onConfirm = {
            val list = target
            val where = if (scopePlace.kind == CardPlace.ALL) null else placeShort(scopePlace)
            onDismiss()
            scope.launch {
                CardDeck.deleteWithUndo(list) { n ->
                    if (where != null) L("حُذفت $n بطاقة من $where", "Deleted {1} cards from {2}", n, where) else L("حُذفت $n بطاقة", "Deleted {1} cards", n)
                }
            }
        },
        onDismiss = onDismiss
    ) {
        if (all == null) {
            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                androidx.compose.material3.CircularProgressIndicator(color = Palette.NavyText, modifier = Modifier.size(24.dp))
            }
            return@AppDialog
        }
        if (hasTopic) {
            DeleteScopeOption(
                L("هذا الموضوع · ${loaded.count { current.matches(it) }}", "This topic · {1}", loaded.count { current.matches(it) }),
                placeLabel(current), mode == 0
            ) { mode = 0 }
            Spacer(Modifier.height(8.dp))
        }
        DeleteScopeOption(
            L("مادة أو مجلد", "A subject or folder"),
            L("اختر من أين تحذف", "Pick where to delete from"), mode == 1
        ) { mode = 1 }
        if (mode == 1) {
            CardPlaceField(
                picked, L("مادة أو مجلد أو ملف", "Subject, folder or document"),
                Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp)
            ) { picked = it }
            Text(
                L("${loaded.count { picked.matches(it) }} بطاقة هنا", "{1} cards here", loaded.count { picked.matches(it) }),
                fontSize = 12.sp, color = DlgColors.sub, modifier = Modifier.padding(start = 14.dp, top = 4.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
        DeleteScopeOption(
            L("كل بطاقات التطبيق · ${loaded.size}", "All cards in the app · {1}", loaded.size),
            L("كل المواد، والبطاقات بلا مادة", "Every subject, and cards without a subject"), mode == 2
        ) { mode = 2 }
        if (docCount > 0 && !docOnly) {
            Spacer(Modifier.height(4.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { withDocs = !withDocs }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                androidx.compose.material3.Checkbox(
                    checked = withDocs, onCheckedChange = { withDocs = it },
                    colors = androidx.compose.material3.CheckboxDefaults.colors(checkedColor = DlgColors.danger, uncheckedColor = DlgColors.sub)
                )
                Column(Modifier.weight(1f)) {
                    Text(L("ومعها بطاقات الملفات · $docCount", "Also cards made inside documents · {1}", docCount), fontSize = 14.sp, color = DlgColors.text)
                    Text(L("البطاقات التي أضفتها داخل ملف أو من الملخصات", "Cards you added inside a file or from summaries"), fontSize = 12.sp, color = DlgColors.sub)
                }
            }
        }
    }
}

@Composable
private fun DeleteScopeOption(title: String, desc: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .border(1.5.dp, if (selected) DlgColors.danger else DlgColors.border, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        androidx.compose.material3.RadioButton(
            selected = selected, onClick = onClick,
            colors = androidx.compose.material3.RadioButtonDefaults.colors(selectedColor = DlgColors.danger, unselectedColor = DlgColors.sub)
        )
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = DlgColors.text)
            Text(desc, fontSize = 12.sp, color = DlgColors.sub)
        }
    }
}
