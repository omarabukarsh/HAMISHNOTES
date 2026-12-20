package com.hamishnotes.app

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private val DoneGreen = Color(0xFF2E9E5B)

/**
 * الحلقة الصغيرة بجانب البحث: تمتلئ مع التقدم، سهم للأعلى للمشاركة والحفظ وللأسفل للاستيراد.
 * بالضغط عليها قائمة الملفات: ما انتهى ✓، والحالي بنسبته وشريطه، والباقي «ينتظر»، وزر «إلغاء».
 */
@Composable
fun BgTaskRing() {
    val t = AppController.bgTask ?: return
    var open by remember { mutableStateOf(false) }
    val track = Lib.accentSoft
    val accent = Lib.accent
    val overall = t.overall
    Box {
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).clickable { open = true },
            contentAlignment = Alignment.Center
        ) {
            Canvas(Modifier.size(30.dp)) {
                val w = 3.dp.toPx()
                val inset = w / 2 + 0.5f
                val sz = Size(size.width - inset * 2, size.height - inset * 2)
                drawArc(track, 0f, 360f, false, Offset(inset, inset), sz, style = Stroke(w))
                drawArc(accent, -90f, 360f * overall, false, Offset(inset, inset), sz, style = Stroke(w, cap = StrokeCap.Round))
            }
            PhIcon(
                R.drawable.ph_arrow_down, accent, 14.dp, L("عملية جارية", "Task in progress"),
                modifier = if (t.upload) Modifier.rotate(180f) else Modifier
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Lib.card) {
            Column(Modifier.width(264.dp).padding(horizontal = 16.dp, vertical = 6.dp)) {
                Text(t.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Lib.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                    t.items.forEachIndexed { i, name ->
                        val state = when {
                            i < t.index -> 0
                            i == t.index -> 1
                            else -> 2
                        }
                        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (state == 0) {
                                Text("✓", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = DoneGreen)
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(
                                name, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = if (state == 2) Lib.muted else Lib.text, modifier = Modifier.weight(1f)
                            )
                            if (state == 1) {
                                Text("${(t.fraction * 100).toInt().coerceIn(0, 100)}%", fontSize = 12.sp, color = Lib.muted)
                            } else if (state == 2) {
                                Text(L("ينتظر", "Waiting"), fontSize = 12.sp, color = Lib.muted)
                            }
                        }
                        if (state == 1) {
                            Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(Lib.accentSoft)) {
                                Box(Modifier.fillMaxWidth(t.fraction.coerceIn(0f, 1f)).height(5.dp).background(Lib.accent))
                            }
                        }
                    }
                }
                Text(
                    if (t.cancelled) L("جارٍ الإلغاء…", "Cancelling…") else L("إلغاء", "Cancel"),
                    fontSize = 13.sp, fontWeight = FontWeight.Bold, color = DlgColors.danger,
                    modifier = Modifier.padding(top = 8.dp, bottom = 2.dp).clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = !t.cancelled) { t.cancelled = true }.padding(vertical = 4.dp, horizontal = 2.dp)
                )
            }
        }
    }
}

/** حجم تقريبي: «نحو 38 MB». */
internal fun approxSize(b: Long): String {
    val mb = b / (1024.0 * 1024.0)
    val s = when {
        b <= 0 -> "0 KB"
        mb < 1 -> "${(b / 1024).coerceAtLeast(1)} KB"
        mb < 10 -> String.format(java.util.Locale.US, "%.1f MB", mb)
        else -> "${mb.toLong()} MB"
    }
    return L("نحو $s", "About $s")
}

/** إطار النوافذ بتصميم التطبيق (بطاقة بحواف 24، عنوان وسطر صغير). */
@Composable
private fun PkgDialogFrame(title: String, subtitle: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val shape = RoundedCornerShape(24.dp)
        Column(
            Modifier.padding(20.dp).widthIn(max = 440.dp).fillMaxWidth()
                .shadow(18.dp, shape).clip(shape).background(DlgColors.card).border(1.dp, DlgColors.border, shape)
                .padding(22.dp)
        ) {
            Text(title, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, color = DlgColors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(3.dp))
            Text(subtitle, fontSize = 12.5.sp, color = DlgColors.sub)
            Spacer(Modifier.height(16.dp))
            content()
        }
    }
}

@Composable
private fun PkgOption(
    title: String, desc: String, size: String?, selected: Boolean,
    footer: (@Composable () -> Unit)? = null, onClick: () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape)
            .background(if (selected) Lib.accentSoft else Color.Transparent)
            .border(1.5.dp, if (selected) Lib.accent else DlgColors.border, shape)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top
    ) {
        // زر اختيار دائري
        Box(
            Modifier.padding(top = 2.dp).size(18.dp).clip(CircleShape)
                .border(if (selected) 5.dp else 2.dp, if (selected) Lib.accent else DlgColors.sub, CircleShape)
        )
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = DlgColors.text)
            Text(desc, fontSize = 12.sp, lineHeight = 18.sp, color = DlgColors.sub, modifier = Modifier.padding(top = 3.dp))
            if (size != null) Text(size, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Lib.accentDeep, modifier = Modifier.padding(top = 4.dp))
            footer?.invoke()
        }
    }
}

@Composable
private fun PkgCancelLink(onClick: () -> Unit) {
    Text(
        L("إلغاء", "Cancel"), fontSize = 13.5.sp, color = DlgColors.sub, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 6.dp)
    )
}

private fun filesWord(n: Int) = when {
    n == 1 -> L("ملف واحد", "1 file")
    n == 2 -> L("ملفان", "2 files")
    n in 3..10 -> L("$n ملفات", "$n files")
    else -> L("$n ملفًا", "$n files")
}

private fun foldersWord(n: Int) = when {
    n == 1 -> L("مجلد واحد", "1 folder")
    n == 2 -> L("مجلدين", "2 folders")
    n in 3..10 -> L("$n مجلدات", "$n folders")
    else -> L("$n مجلدًا", "$n folders")
}

/** مشاركة مادة أو مجلد داخلها كملف واحد: الملفات فقط، أو مع ما يختاره المستخدم من عمله. */
@Composable
fun SubjectShareDialog(scope: String, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var withWriting by remember { mutableStateOf(true) }
    var parts by remember { mutableStateOf(SubjectPackage.Parts()) }
    var choosing by remember { mutableStateOf(false) }
    var stats by remember { mutableStateOf<SubjectPackage.Stats?>(null) }
    LaunchedEffect(scope) { stats = SubjectPackage.stats(scope) }
    val chosen = if (withWriting) parts else SubjectPackage.Parts.NONE
    // النافذة تبقى مفتوحة حتى يعود اختيار مكان الحفظ، وإلا يضيع استقبال النتيجة
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        if (uri != null) SubjectPackage.export(ctx, scope, chosen, uri)
        onDismiss()
    }
    val st = stats
    val isFolder = scope.contains('/')
    val count = st?.let { if (withWriting && parts.maps) it.filesAll else it.filesOnly }
    val sub = buildString {
        if (isFolder) append(L("من ", "From ") + subjectOf(scope) + " · ")
        if (st != null) {
            append(filesWord(count ?: 0))
            if (st.folders > 0) append(L(" في ", " in ") + foldersWord(st.folders))
            append(" · ")
        }
        append(L("تُفتح في Special notebook كمادة واحدة", "Opens in Special notebook as one subject"))
    }
    PkgDialogFrame(L("مشاركة ${leafOf(scope)}", "Share ${leafOf(scope)}"), sub, onDismiss) {
        PkgOption(
            L("الملفات فقط", "Files only"),
            L("الملفات الأصلية في مجلداتها، بلا كتابتك.", "The original files in their folders, without your writing."),
            st?.let { approxSize(it.bytesFiles) }, !withWriting
        ) { withWriting = false }
        Spacer(Modifier.height(10.dp))
        PkgOption(
            L("الملفات مع ما كتبته", "Files with your work"),
            L("مع الكتابة والتظليل والملخصات والخريطة الذهنية والبطاقات وموعد الامتحان والأغلفة.",
                "Your writing, highlights, summaries, mind maps, cards, exam date and covers."),
            st?.let { approxSize(it.bytesAll) }, withWriting,
            footer = {
                // سطر «اختيار» الأجزاء: يفتح نافذة منفصلة
                Box(Modifier.fillMaxWidth().padding(top = 9.dp).height(1.dp).background(DlgColors.border))
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { withWriting = true; choosing = true }
                        .padding(top = 8.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        L("${parts.count} من ${SubjectPackage.Parts.TOTAL} أجزاء", "${parts.count} of ${SubjectPackage.Parts.TOTAL} parts"),
                        fontSize = 13.sp, color = DlgColors.text, modifier = Modifier.weight(1f)
                    )
                    Text(L("اختيار ›", "Choose ›"), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Lib.accentDeep)
                }
            }
        ) { withWriting = true }
        if (st != null && st.locked > 0) {
            Text(
                L("${st.locked} مستند مقفل لن يُضاف", "${st.locked} locked document(s) won’t be included"),
                fontSize = 12.sp, color = DlgColors.danger, modifier = Modifier.padding(top = 8.dp)
            )
        }
        Spacer(Modifier.height(16.dp))
        val ready = count != null && count > 0
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            DlgButton(L("مشاركة", "Share"), primary = true, enabled = ready, modifier = Modifier.weight(1f)) {
                onDismiss()
                SubjectPackage.export(ctx, scope, chosen, null)
            }
            DlgButton(L("حفظ على الجهاز", "Save to device"), primary = false, enabled = ready, modifier = Modifier.weight(1f)) {
                saver.launch(SubjectPackage.fileName(scope))
            }
        }
        if (count == 0) {
            Text(L("لا توجد ملفات هنا", "There are no files here"), fontSize = 12.sp, color = DlgColors.sub, modifier = Modifier.padding(top = 8.dp))
        }
        PkgCancelLink(onDismiss)
    }
    if (choosing) SharePartsDialog(parts, st, { parts = it }) { choosing = false }
}

/** نافذة «ما يُشارك من عملك»: مربعات اختيار لكل جزء. */
@Composable
private fun SharePartsDialog(
    parts: SubjectPackage.Parts, st: SubjectPackage.Stats?,
    onChange: (SubjectPackage.Parts) -> Unit, onDismiss: () -> Unit
) {
    var p by remember { mutableStateOf(parts) }
    class Part(val icon: Int, val title: String, val desc: String, val on: Boolean, val set: (Boolean) -> Unit)
    val inside = listOf(
        Part(R.drawable.ph_pen, L("الكتابة والرسم", "Writing & drawings"), L("القلم والنصوص والصور والملاحظات", "Pen, text, images and notes"), p.writing) { p = p.copy(writing = it) },
        Part(R.drawable.ph_highlighter, L("التظليل", "Highlights"), L("النص المظلل في ملفاتك", "Marked text in your files"), p.highlights) { p = p.copy(highlights = it, summaries = p.summaries && it) },
        Part(R.drawable.ph_summary, L("الملخصات", "Summaries"), L("التظليل الذي أضفته إلى الملخصات", "Highlights you added to summaries"), p.summaries) { p = p.copy(summaries = it, highlights = p.highlights || it) },
        Part(R.drawable.ph_mindmap, L("الخرائط الذهنية", "Mind maps"), L("خرائط صُنعت من ملفاتك", "Maps made from your files"), p.maps) { p = p.copy(maps = it) }
    )
    val withSubject = listOf(
        Part(
            R.drawable.ph_cards, L("البطاقات", "Flashcards"),
            st?.let { L("${it.cards} بطاقة", if (it.cards == 1) "1 card" else "${it.cards} cards") } ?: L("بطاقات المادة", "Subject cards"), p.cards
        ) { p = p.copy(cards = it) },
        Part(
            R.drawable.ph_timer, L("موعد الامتحان", "Exam date"),
            if (st?.hasExam == false) L("غير محدد", "Not set") else L("يصل مع المادة", "Comes with the subject"), p.exam
        ) { p = p.copy(exam = it) },
        Part(R.drawable.ph_palette, L("الأغلفة", "Covers"), L("الألوان والملصقات والصور", "Colours, stickers and images"), p.covers) { p = p.copy(covers = it) }
    )
    val all = inside + withSubject
    val onCount = all.count { it.on }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val shape = RoundedCornerShape(24.dp)
        Column(
            Modifier.padding(20.dp).widthIn(max = 470.dp).fillMaxWidth()
                .shadow(18.dp, shape).clip(shape).background(DlgColors.card).border(1.dp, DlgColors.border, shape)
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(L("ما يُشارك من عملك", "Your work to include"), fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, color = DlgColors.text)
                    Spacer(Modifier.height(3.dp))
                    Text(L("اختر ما يذهب مع الملفات", "Choose what goes with the files"), fontSize = 12.5.sp, color = DlgColors.sub)
                }
                val allOn = onCount == all.size
                Text(
                    if (allOn) L("إلغاء الكل", "Clear all") else L("تحديد الكل", "Select all"),
                    fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Lib.accentDeep,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                        val v = !allOn
                        p = p.copy(writing = v, highlights = v, summaries = v, maps = v, cards = v, exam = v, covers = v)
                    }.padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }
            PartsGroup(L("داخل المستندات", "INSIDE THE DOCUMENTS"), inside.map { PartRowData(it.icon, it.title, it.desc, it.on, it.set) })
            PartsGroup(L("مع المادة", "WITH THE SUBJECT"), withSubject.map { PartRowData(it.icon, it.title, it.desc, it.on, it.set) })
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(L("$onCount من ${all.size} أجزاء", "$onCount of ${all.size} parts"), fontSize = 12.5.sp, color = DlgColors.sub, modifier = Modifier.weight(1f))
                DlgButton(L("تم", "Done"), primary = true, modifier = Modifier.width(120.dp)) {
                    onChange(p)
                    onDismiss()
                }
            }
        }
    }
}

private class PartRowData(val icon: Int, val title: String, val desc: String, val on: Boolean, val set: (Boolean) -> Unit)

@Composable
private fun PartsGroup(label: String, rows: List<PartRowData>) {
    Text(
        label.uppercase(), fontSize = 11.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.Bold, color = DlgColors.sub,
        modifier = Modifier.padding(start = 2.dp, top = 16.dp, bottom = 6.dp)
    )
    val shape = RoundedCornerShape(16.dp)
    Column(Modifier.fillMaxWidth().clip(shape).border(1.dp, DlgColors.border, shape)) {
        rows.forEachIndexed { i, r ->
            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(DlgColors.border))
            Row(
                Modifier.fillMaxWidth().clickable { r.set(!r.on) }.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(DlgColors.secondary),
                    contentAlignment = Alignment.Center
                ) { PhIcon(r.icon, DlgColors.text, 18.dp) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(r.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = DlgColors.text)
                    Text(r.desc, fontSize = 11.5.sp, color = DlgColors.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(8.dp))
                PartSwitch(r.on)
            }
        }
    }
}

/** مفتاح تشغيل صغير بألوان البرنامج. */
@Composable
private fun PartSwitch(on: Boolean) {
    val x by androidx.compose.animation.core.animateDpAsState(if (on) 19.dp else 3.dp, label = "sw")
    val track = if (on) Lib.accent else if (ThemeState.light) Color(0xFFC9CFD9) else Color(0xFF3A404C)
    Box(Modifier.size(40.dp, 24.dp).clip(RoundedCornerShape(12.dp)).background(track)) {
        Box(Modifier.padding(start = x, top = 3.dp).size(18.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color.White))
    }
}

@Composable
private fun PkgCheck(on: Boolean) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        Modifier.size(20.dp).clip(shape).background(if (on) Lib.accent else Color.Transparent)
            .border(2.dp, if (on) Lib.accent else DlgColors.sub, shape),
        contentAlignment = Alignment.Center
    ) {
        if (on) Text("✓", fontSize = 13.sp, fontWeight = FontWeight.Black, color = Color.White)
    }
}

/** ملف مادة مستلَم: مادة جديدة أم دمج (إن وُجدت بالاسم نفسه)، وهل تُضاف بطاقاتها. */
@Composable
fun SubjectImportConflictDialog() {
    val p = SubjectPackage.pending ?: return
    val ctx = LocalContext.current
    var merge by remember(p) { mutableStateOf(false) }
    var addCards by remember(p) { mutableStateOf(true) }
    val folders = p.manifest.optJSONArray("sections")?.length() ?: 0
    val sub = L("الملف المستلَم: ", "Received file: ") + filesWord(p.count) +
        if (folders > 0) L(" في ", " in ") + foldersWord(folders) else ""
    val title = if (p.conflict) L("عندك مادة باسم ${p.subject}", "You already have ${p.subject}") else L("استيراد ${p.subject}", "Import ${p.subject}")
    PkgDialogFrame(title, sub, { SubjectPackage.pending = null }) {
        if (p.conflict) {
            PkgOption(
                L("مادة جديدة", "New subject"),
                L("تُضاف باسم «${SubjectPackage.freeName(p.subject)}»، ولا يتغير شيء في مادتك.",
                    "Added as “${SubjectPackage.freeName(p.subject)}”; nothing changes in your subject."),
                null, !merge
            ) { merge = false }
            Spacer(Modifier.height(10.dp))
            PkgOption(
                L("دمج مع مادتي", "Merge with mine"),
                L("كل ملف في مجلده داخل مادتك. الملف الموجود عندك لا يُضاف مرتين.",
                    "Each file goes into its folder in your subject. Files you already have aren’t added twice."),
                null, merge
            ) { merge = true }
            Spacer(Modifier.height(4.dp))
        }
        if (p.cards > 0 || p.docCards) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { addCards = !addCards }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PkgCheck(addCards)
                Spacer(Modifier.width(11.dp))
                Column {
                    Text(L("إضافة بطاقاتها", "Add its flashcards"), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = DlgColors.text)
                    Text(
                        if (p.cards > 0) L("${p.cards} بطاقة مع هذه المادة", "${p.cards} cards come with this subject")
                        else L("البطاقات التي داخل ملفاتها", "The cards inside its files"),
                        fontSize = 12.sp, color = DlgColors.sub
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            DlgButton(L("إضافة", "Add"), primary = true, modifier = Modifier.weight(1f)) { SubjectPackage.resolve(ctx, p, merge, addCards) }
            DlgButton(L("إلغاء", "Cancel"), primary = false, modifier = Modifier.weight(1f)) { SubjectPackage.pending = null }
        }
    }
}

/** زر صغير لاختيار ملف مادة واستيراده (من قائمة «جديد»). */
@Composable
fun rememberSubjectImporter(): () -> Unit {
    val ctx = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) SubjectPackage.open(ctx, uri)
    }
    return { picker.launch(arrayOf("*/*")) }
}

/** اختيار ملف مادة لفحصه فقط (من قائمة «جديد»). */
@Composable
fun rememberSubjectChecker(): () -> Unit {
    val ctx = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) SubjectPackage.check(ctx, uri)
    }
    return { picker.launch(arrayOf("*/*")) }
}

/** تقرير «فحص ملف المادة»: يُرسل نصه كما هو. */
@Composable
fun SubjectCheckReportDialog() {
    val r = SubjectPackage.checkReport ?: return
    val ctx = LocalContext.current
    PkgDialogFrame(L("فحص ملف المادة", "Check subject file"), L("لم يُستورد شيء", "Nothing was imported"), { SubjectPackage.checkReport = null }) {
        val shape = RoundedCornerShape(12.dp)
        Box(
            Modifier.fillMaxWidth().heightIn(max = 340.dp).clip(shape).background(DlgColors.field)
                .border(1.dp, DlgColors.border, shape).verticalScroll(rememberScrollState()).padding(12.dp)
        ) {
            Text(
                r, fontSize = 12.sp, lineHeight = 18.sp, color = DlgColors.text,
                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            DlgButton(L("مشاركة التقرير", "Share report"), primary = true, modifier = Modifier.weight(1f)) {
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(android.content.Intent.EXTRA_TEXT, r)
                ctx.startActivity(android.content.Intent.createChooser(send, L("مشاركة عبر", "Share via")))
            }
            DlgButton(L("إغلاق", "Close"), primary = false, modifier = Modifier.weight(1f)) { SubjectPackage.checkReport = null }
        }
    }
}
