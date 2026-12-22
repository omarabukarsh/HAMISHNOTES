package com.hamishnotes.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/** آخر ناتج لكل ملف في هذه الجلسة، فلا يُعاد التوليد ما دام النص المظلل كما هو. */
private val studyCache = HashMap<String, Pair<Int, List<StudyTopic>>>()

internal enum class StudyTab { POINTS, CARDS, MAP }

/** «مراجعة ذكية»: نقاط وبطاقات وأفكار من النص المظلل وحده، تُصنع على الجهاز. */
@Composable
fun StudyAiDialog(s: DocSession, blocks: List<SBlock>, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val sections = remember(blocks) { StudyGen.sections(blocks) }
    val key = remember(sections) { sections.map { it.heading to it.units }.hashCode() }
    var topics by remember(key) { mutableStateOf(studyCache[s.id]?.takeIf { it.first == key }?.second.orEmpty()) }
    var progress by remember(key) { mutableStateOf(if (topics.isEmpty()) 0f else 1f) }
    var failed by remember(key) { mutableStateOf(false) }
    LaunchedEffect(key) {
        if (progress >= 1f) return@LaunchedEffect
        val out = withContext(Dispatchers.Default) {
            runCatching {
                StudyModel.open(ctx.applicationContext).use { m ->
                    val live = ArrayList<StudyTopic>()
                    StudyGen(m).run(sections, stop = { !isActive }) { t, p ->
                        // جزء جديد من القسم نفسه يحل محل فرعه
                        if (live.lastOrNull()?.title == t.title) live[live.lastIndex] = t else live.add(t)
                        topics = live.toList()
                        progress = p.coerceAtMost(0.99f)
                    }
                }
            }
        }
        out.onSuccess { topics = it; studyCache[s.id] = key to it }.onFailure { failed = true }
        progress = 1f
    }
    StudyAiPanel(
        title = s.title, topics = topics, progress = progress, failed = failed, onDismiss = onDismiss,
        onAddCards = { s.addStudyCards(it) },
        onAddMap = { s.addStudyMap(it) }
    )
}

@Composable
internal fun StudyAiPanel(
    title: String, topics: List<StudyTopic>, progress: Float, failed: Boolean, onDismiss: () -> Unit,
    onAddCards: (List<StudyCard>) -> Unit, onAddMap: (List<StudyTopic>) -> Unit, start: StudyTab = StudyTab.POINTS
) {
    val ctx = LocalContext.current
    var tab by remember { mutableStateOf(start) }
    // ما أزاله المستخدم من القائمة قبل الإضافة
    var off by remember { mutableStateOf(emptySet<String>()) }
    val cards = topics.flatMap { it.cards }
    val done = progress >= 1f
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(12.dp).widthIn(max = 640.dp).fillMaxWidth().fillMaxHeight(0.9f), shape = ChromeShape, color = Palette.Surface) {
            Column {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(L("مراجعة ذكية", "Smart review"), fontFamily = Fonts.Display, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Palette.NavyText)
                        Text(title, fontSize = 12.sp, color = Palette.TextSecondary, maxLines = 1)
                    }
                    IconButton(onClick = onDismiss) { PhIcon(R.drawable.ph_close, Palette.TextSecondary, 20.dp, L("إغلاق", "Close")) }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChoiceChip(L("نقاط", "Points"), tab == StudyTab.POINTS) { tab = StudyTab.POINTS }
                    ChoiceChip(L("بطاقات ${cards.size}", "Cards ${cards.size}"), tab == StudyTab.CARDS) { tab = StudyTab.CARDS }
                    ChoiceChip(L("أفكار الخريطة", "Map ideas"), tab == StudyTab.MAP) { tab = StudyTab.MAP }
                }
                if (!done) {
                    LinearProgressIndicator(progress = { progress }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), color = Palette.Gold, trackColor = Palette.Divider)
                    Text(
                        L("يقرأ ما ظلّلته على جهازك، بلا إنترنت…", "Reading your highlights on this device, no internet…"),
                        fontSize = 12.sp, color = Palette.TextSecondary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }
                if (done && topics.isEmpty()) Text(
                    if (failed) L("تعذّر تشغيل النموذج على هذا الجهاز. أغلق التطبيقات الأخرى ثم أعد المحاولة.", "The model could not run on this device. Close other apps and try again.")
                    else L("ظلّل نصًا يظهر في الملخص، ثم افتح المراجعة الذكية.", "Highlight text that appears in the summary, then open Smart review."),
                    fontSize = 14.sp, color = Palette.TextPrimary, modifier = Modifier.padding(20.dp)
                )
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
                    when (tab) {
                        StudyTab.POINTS -> topics.forEach { t ->
                            item { Head(t.title) }
                            items(t.points) { Line("•", it) }
                        }
                        StudyTab.CARDS -> items(cards) { c ->
                            val on = c.front !in off
                            Column(
                                Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(RoundedCornerShape(12.dp))
                                    .background(if (on) Palette.GoldSoft.copy(alpha = 0.45f) else Palette.Surface)
                                    .border(1.dp, if (on) Palette.Gold else Palette.Divider, RoundedCornerShape(12.dp))
                                    .clickable { off = if (on) off + c.front else off - c.front }.padding(12.dp)
                            ) {
                                Body(c.front, true, on)
                                Spacer(Modifier.height(4.dp))
                                Body(c.back, false, on)
                            }
                        }
                        StudyTab.MAP -> topics.forEachIndexed { i, t ->
                            item {
                                Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.width(5.dp).height(22.dp).clip(RoundedCornerShape(3.dp)).background(mapBranchColor(i)))
                                    Spacer(Modifier.width(8.dp))
                                    Body(t.title, true, true)
                                }
                            }
                            items(t.points) { Line("–", it) }
                        }
                    }
                }
                if (done && topics.isNotEmpty()) Row(
                    Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        L("راجع الناتج قبل الاعتماد عليه", "Check the result before relying on it"),
                        fontSize = 11.5.sp, color = Palette.TextSecondary, modifier = Modifier.weight(1f).padding(start = 6.dp)
                    )
                    when (tab) {
                        StudyTab.POINTS -> TextButton(onClick = {
                            copyStudy(ctx, topics.joinToString("\n\n") { t -> t.title + "\n" + t.points.joinToString("\n") { "• $it" } })
                        }) { Text(L("نسخ النقاط", "Copy points"), fontWeight = FontWeight.Bold) }
                        StudyTab.CARDS -> cards.filter { it.front !in off }.let { chosen ->
                            TextButton(enabled = chosen.isNotEmpty(), onClick = { onAddCards(chosen) }) {
                                Text(L("إضافة البطاقات (${chosen.size})", "Add cards (${chosen.size})"), fontWeight = FontWeight.Bold)
                            }
                        }
                        StudyTab.MAP -> TextButton(onClick = { onAddMap(topics) }) { Text(L("إضافة إلى الخريطة", "Add to map"), fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Head(t: String) = Text(
    t, fontFamily = Fonts.Display, fontSize = 18.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, color = Palette.NavyText,
    style = TextStyle(textDirection = TextDirection.Content), modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp)
)

@Composable
private fun Body(t: String, bold: Boolean, on: Boolean) = Text(
    t, fontSize = 15.sp, lineHeight = 24.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
    color = if (on) Palette.TextPrimary else Palette.TextSecondary, style = TextStyle(textDirection = TextDirection.Content)
)

@Composable
private fun Line(mark: String, t: String) = Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
    Text(mark, fontSize = 15.sp, lineHeight = 24.sp, color = Palette.GoldDeep, fontWeight = FontWeight.Bold, modifier = Modifier.width(16.dp))
    Body(t, false, true)
}
