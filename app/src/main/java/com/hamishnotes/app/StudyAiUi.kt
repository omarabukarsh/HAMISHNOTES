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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class StudyTab { POINTS, CARDS, MAP }

/** أحمر يُقرأ على السطح الداكن أيضًا. */
private val Warn: Color get() = if (ThemeState.light) Palette.Danger else Color(0xFFFF8A80)

/** كل سطر باتجاه لغته: علامته تبدأ من جهة نصه. */
@Composable
private fun Dir(text: String, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalLayoutDirection provides if (Summary.rtl(text)) LayoutDirection.Rtl else LayoutDirection.Ltr, content)

/** «مراجعة ذكية»: نقاط وبطاقات وأفكار من النص المظلل وحده، تُصنع على الجهاز وتُحفظ مع الملف. */
@Composable
fun StudyAiDialog(s: DocSession, onDismiss: () -> Unit) {
    val marks = s.allMarks()
    val edits = s.summaryEdits
    val sections = remember(marks, edits) { StudyAi.sections(s) }
    val saved = StudyAi.result(s.id)
    val running = StudyAi.runningDoc == s.id
    var consent by remember { mutableStateOf(false) }
    // أول مرة: يبدأ وحده. وبعدها يُحدَّث بزر «إكمال»
    LaunchedEffect(Unit) { if (saved == null) StudyAi.start(s, sections) }
    StudyAiPanel(
        StudyView(
            title = s.title, topics = if (running && StudyAi.live.isNotEmpty()) StudyAi.live else saved?.shown.orEmpty(),
            running = running, checking = running && StudyAi.checking, progress = StudyAi.progress, failed = StudyAi.failed[s.id] == true,
            stale = saved != null && saved.key != StudyAi.keyOf(sections), checks = saved?.checks.orEmpty(),
            auto = StudyAi.auto, autoCards = StudyAi.autoCards, web = StudyAi.web
        ),
        object : StudyActions {
            override fun close() = onDismiss()
            override fun update() = StudyAi.start(s, sections)
            override fun stop() = StudyAi.stop()
            override fun check() { if (StudyAi.web) StudyAi.check(s) else consent = true }
            override fun edit(point: String, text: String) = StudyAi.editPoint(s.id, point, text)
            override fun fix(c: StudyCheck) = StudyAi.fix(s, c)
            override fun dismiss(c: StudyCheck) = StudyAi.dismiss(s.id, c)
            override fun addCards(cards: List<StudyCard>) = s.addStudyCards(cards)
            override fun addMap(topics: List<StudyTopic>) = s.addStudyMap(topics)
            override fun toggleAuto() = StudyAi.toggleAuto()
            override fun toggleAutoCards() = StudyAi.toggleAutoCards()
            override fun toggleWeb() { if (StudyAi.web) StudyAi.setWebOn(false) else consent = true }
        }
    )
    if (consent) WebConsent(onDismiss = { consent = false }) { consent = false; StudyAi.setWebOn(true); StudyAi.check(s) }
}

/** ما يُرسل إلى الإنترنت، قبل أول استخدام. */
@Composable
internal fun WebConsent(onDismiss: () -> Unit, onAccept: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(L("التحقق من الإنترنت", "Check with the internet")) },
    text = {
        Text(
            L("تُرسل كلمات البحث المأخوذة من نقاطك (لا ملفك ولا اسمك) إلى MedlinePlus وopenFDA وEurope PMC وويكيبيديا، والحكم يتم على جهازك. قد يخطئ الحكم، فقارن بنص المصدر قبل التصحيح.",
                "Search words taken from your points (not your file or name) are sent to MedlinePlus, openFDA, Europe PMC and Wikipedia; the comparison runs on your device. It can be wrong, so compare with the source text before correcting."),
            fontSize = 14.sp, lineHeight = 22.sp, color = Palette.TextPrimary
        )
    },
    confirmButton = { TextButton(onClick = onAccept) { Text(L("تفعيل", "Turn on"), fontWeight = FontWeight.Bold) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text(L("إلغاء", "Cancel")) } }
)

internal data class StudyView(
    val title: String, val topics: List<StudyTopic>, val running: Boolean = false, val checking: Boolean = false, val progress: Float = 1f,
    val failed: Boolean = false, val stale: Boolean = false, val checks: Map<String, StudyCheck> = emptyMap(),
    val auto: Boolean = false, val autoCards: Boolean = false, val web: Boolean = false
)

internal interface StudyActions {
    fun close() {}
    fun update() {}
    fun stop() {}
    fun check() {}
    fun edit(point: String, text: String) {}
    fun fix(c: StudyCheck) {}
    fun dismiss(c: StudyCheck) {}
    fun addCards(cards: List<StudyCard>) {}
    fun addMap(topics: List<StudyTopic>) {}
    fun toggleAuto() {}
    fun toggleAutoCards() {}
    fun toggleWeb() {}
}

@Composable
internal fun StudyAiPanel(v: StudyView, act: StudyActions, start: StudyTab = StudyTab.POINTS) {
    val topics = v.topics
    val ctx = LocalContext.current
    var tab by remember { mutableStateOf(start) }
    // ما أزاله المستخدم من القائمة قبل الإضافة
    var off by remember { mutableStateOf(emptySet<String>()) }
    val cards = topics.flatMap { it.cards }
    val done = !v.running
    var editing by remember { mutableStateOf<String?>(null) }
    var settings by remember { mutableStateOf(false) }
    var allLines by remember { mutableStateOf(false) }
    val ideas = if (allLines) topics.map { it.copy(points = it.all) } else topics
    val wrong = topics.sumOf { t -> t.points.count { v.checks[it]?.verdict == Verdict.WRONG } }
    Dialog(onDismissRequest = { act.close() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(12.dp).widthIn(max = 640.dp).fillMaxWidth().fillMaxHeight(0.9f), shape = ChromeShape, color = Palette.Surface) {
            Column {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(L("مراجعة ذكية", "Smart review"), fontFamily = Fonts.Display, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Palette.NavyText)
                        Text(v.title, fontSize = 12.sp, color = Palette.TextSecondary, maxLines = 1)
                    }
                    IconButton(onClick = { settings = true }) { PhIcon(R.drawable.ph_sliders, Palette.TextSecondary, 20.dp, L("إعدادات المراجعة", "Review settings")) }
                    IconButton(onClick = { act.close() }) { PhIcon(R.drawable.ph_close, Palette.TextSecondary, 20.dp, L("إغلاق", "Close")) }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChoiceChip(L("نقاط", "Points"), tab == StudyTab.POINTS) { tab = StudyTab.POINTS }
                    ChoiceChip(L("بطاقات ${cards.size}", "Cards ${cards.size}"), tab == StudyTab.CARDS) { tab = StudyTab.CARDS }
                    ChoiceChip(L("أفكار الخريطة", "Map ideas"), tab == StudyTab.MAP) { tab = StudyTab.MAP }
                }
                if (v.running) {
                    LinearProgressIndicator(progress = { v.progress }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), color = Palette.Gold, trackColor = Palette.Divider)
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (v.checking) L("يقارن النقاط بالمصادر…", "Comparing the points with sources…") else L("يقرأ ما ظلّلته على جهازك…", "Reading your highlights on this device…"),
                            fontSize = 12.sp, color = Palette.TextSecondary, modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { act.stop() }) { Text(L("إيقاف", "Stop"), fontSize = 13.sp) }
                    }
                } else if (v.stale || topics.isNotEmpty() && tab == StudyTab.POINTS) Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically
                ) {
                    if (v.stale) TextButton(onClick = { act.update() }) { Text(L("إكمال بالتظليل الجديد", "Continue with new highlights"), fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                    Spacer(Modifier.weight(1f))
                    if (tab == StudyTab.POINTS) TextButton(onClick = { act.check() }) {
                        Text(
                            if (wrong > 0) L("يخالف المصدر: $wrong", "Differs from source: $wrong") else L("تحقّق من الإنترنت", "Check online"),
                            fontSize = 13.sp, color = if (wrong > 0) Warn else Palette.GoldDeep, fontWeight = FontWeight.Bold
                        )
                    }
                }
                if (done && topics.isEmpty()) Text(
                    if (v.failed) L("تعذّر تشغيل النموذج على هذا الجهاز. أغلق التطبيقات الأخرى ثم أعد المحاولة.", "The model could not run on this device. Close other apps and try again.")
                    else L("ظلّل نصًا يظهر في الملخص، ثم افتح المراجعة الذكية.", "Highlight text that appears in the summary, then open Smart review."),
                    fontSize = 14.sp, color = Palette.TextPrimary, modifier = Modifier.padding(20.dp)
                )
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
                    when (tab) {
                        StudyTab.POINTS -> topics.forEach { t ->
                            item { Head(t.title) }
                            items(t.points) { p -> PointRow(p, v.checks[p], act, done) { editing = p } }
                        }
                        StudyTab.CARDS -> items(cards) { c ->
                            val on = c.front !in off
                            Dir(c.front) { Column(
                                Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(RoundedCornerShape(12.dp))
                                    .background(if (on) Palette.GoldSoft.copy(alpha = 0.45f) else Palette.Surface)
                                    .border(1.dp, if (on) Palette.Gold else Palette.Divider, RoundedCornerShape(12.dp))
                                    .clickable { off = if (on) off + c.front else off - c.front }.padding(12.dp)
                            ) {
                                Body(c.front, true, on)
                                Spacer(Modifier.height(4.dp))
                                Body(c.back, false, on)
                            } }
                        }
                        StudyTab.MAP -> {
                            item {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    ChoiceChip(L("المهم فقط", "Key points"), !allLines) { allLines = false }
                                    ChoiceChip(L("كل النقاط", "All points"), allLines) { allLines = true }
                                }
                            }
                            ideas.forEachIndexed { i, t ->
                            item {
                                Dir(t.title) { Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.width(5.dp).height(22.dp).clip(RoundedCornerShape(3.dp)).background(mapBranchColor(i)))
                                    Spacer(Modifier.width(8.dp))
                                    Body(t.title, true, true)
                                } }
                            }
                            items(t.points) { Line("–", it) }
                            }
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
                            TextButton(enabled = chosen.isNotEmpty(), onClick = { act.addCards(chosen) }) {
                                Text(L("إضافة البطاقات (${chosen.size})", "Add cards (${chosen.size})"), fontWeight = FontWeight.Bold)
                            }
                        }
                        StudyTab.MAP -> TextButton(onClick = { act.addMap(ideas) }) { Text(L("إضافة إلى الخريطة", "Add to map"), fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }
    }
    editing?.let { p ->
        var t by remember(p) { mutableStateOf(p) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(L("تعديل النقطة", "Edit point")) },
            text = { OutlinedTextField(t, { t = it }, Modifier.fillMaxWidth(), textStyle = TextStyle(fontSize = 15.sp, textDirection = TextDirection.Content)) },
            confirmButton = { TextButton(enabled = t.isNotBlank(), onClick = { act.edit(p, t); editing = null }) { Text(L("حفظ", "Save"), fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { act.edit(p, ""); editing = null }) { Text(L("حذف النقطة", "Delete point"), color = Warn) } }
        )
    }
    if (settings) AlertDialog(
        onDismissRequest = { settings = false },
        title = { Text(L("إعدادات المراجعة الذكية", "Smart review settings")) },
        text = {
            Column {
                Toggle(L("تحديث المراجعة تلقائيًا بعد التظليل", "Update the review after highlighting"), v.auto) { act.toggleAuto() }
                Toggle(L("إضافة البطاقات الجديدة تلقائيًا", "Add new cards automatically"), v.autoCards) { act.toggleAutoCards() }
                Toggle(L("التحقق من الإنترنت بعد كل مراجعة", "Check online after each review"), v.web) { act.toggleWeb() }
            }
        },
        confirmButton = { TextButton(onClick = { settings = false }) { Text(L("إغلاق", "Close")) } }
    )
}

@Composable
private fun Toggle(label: String, on: Boolean, flip: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable { flip() }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically
) {
    Text(label, fontSize = 14.sp, color = Palette.TextPrimary, modifier = Modifier.weight(1f))
    Switch(checked = on, onCheckedChange = { flip() })
}

/** نقطة، وتحتها نتيجة التحقق إن وُجدت: مصدر يوافقها، أو نص المصدر الذي يخالفها مع زر التصحيح. */
@Composable
private fun PointRow(p: String, c: StudyCheck?, act: StudyActions, enabled: Boolean, onEdit: () -> Unit) {
    val uri = LocalUriHandler.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = enabled, onClick = onEdit)) {
        Line("•", p)
        if (c?.verdict == Verdict.OK && c.url.isNotEmpty()) Row(
            Modifier.clickable { runCatching { uri.openUri(c.url) } }.padding(start = 16.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(L("يوافق المصدر", "Matches"), fontSize = 12.sp, color = Palette.GoldDeep, fontWeight = FontWeight.Bold)
            Text(c.title, fontSize = 12.sp, color = Palette.TextSecondary, maxLines = 1)
        }
        if (c?.verdict == Verdict.WRONG) Column(
            Modifier.fillMaxWidth().padding(start = 16.dp, bottom = 6.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, Warn, RoundedCornerShape(12.dp)).padding(12.dp)
        ) {
            Text(L("قد يخالف المصدر", "May differ from the source"), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Warn)
            if (c.old.isNotEmpty()) Text(L("في الشيت ${c.old}، وفي المصدر ${c.new}", "Sheet: ${c.old}. Source: ${c.new}"), fontSize = 14.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold, color = Palette.TextPrimary)
            Text(c.quote, fontSize = 13.5.sp, lineHeight = 21.sp, color = Palette.TextPrimary, style = TextStyle(textDirection = TextDirection.Content), modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
            Text(c.title, fontSize = 12.sp, color = Palette.GoldDeep, modifier = Modifier.clickable { runCatching { uri.openUri(c.url) } }.padding(vertical = 4.dp))
            Row {
                TextButton(enabled = enabled, onClick = { act.fix(c) }) {
                    Text(if (c.old.isNotEmpty()) L("صحّح إلى ${c.new}", "Correct to ${c.new}") else L("استبدل بنص المصدر", "Replace with source text"), fontWeight = FontWeight.Bold)
                }
                TextButton(enabled = enabled, onClick = { act.dismiss(c) }) { Text(L("نقطتي صحيحة", "Mine is right"), color = Palette.TextSecondary) }
            }
        }
    }
}

/** «اشرح»: ما تقوله المصادر عن النص المحدد، بنصها ورابطها. */
@Composable
fun ExplainDialog(text: String, onDismiss: () -> Unit) {
    val uri = LocalUriHandler.current
    var found by remember(text) { mutableStateOf<List<Passage>?>(null) }
    var offline by remember(text) { mutableStateOf(false) }
    if (!StudyAi.web) { WebConsent(onDismiss) { StudyAi.setWebOn(true) }; return }
    LaunchedEffect(text) {
        found = withContext(Dispatchers.IO) {
            val c = SourceCheck(SourceCheck::http)
            c.passages("", text.take(300), 0.4).take(4).also { offline = !c.reached }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L("شرح من المصادر", "Explained by sources")) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                val f = found
                if (f == null) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Palette.Gold, trackColor = Palette.Divider)
                else if (f.isEmpty()) Text(
                    if (offline) L("لا اتصال بالمصادر الآن. تحقق من الإنترنت ثم أعد المحاولة.", "Can’t reach the sources now. Check your connection and try again.")
                    else L("لم أجد في المصادر ما يشرح هذا النص. جرّب تحديد المصطلح وحده مع كلمة أو كلمتين حوله.", "The sources have nothing on this text. Try selecting just the term with a word or two around it."),
                    fontSize = 14.sp, lineHeight = 22.sp, color = Palette.TextPrimary
                )
                f?.forEach { p ->
                    Body(p.text, false, true)
                    Text(p.doc.title, fontSize = 12.sp, color = Palette.GoldDeep, modifier = Modifier.clickable { runCatching { uri.openUri(p.doc.url) } }.padding(top = 2.dp, bottom = 14.dp))
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(L("إغلاق", "Close")) } }
    )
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
private fun Line(mark: String, t: String) = Dir(t) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(mark, fontSize = 15.sp, lineHeight = 24.sp, color = Palette.GoldDeep, fontWeight = FontWeight.Bold, modifier = Modifier.width(16.dp))
        Body(t, false, true)
    }
}
