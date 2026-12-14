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
private fun approxSize(b: Long): String {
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
private fun PkgOption(title: String, desc: String, size: String?, selected: Boolean, onClick: () -> Unit) {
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

/** مشاركة مادة كاملة كملف واحد: الملفات فقط، أو مع ما كتبه المستخدم. */
@Composable
fun SubjectShareDialog(subject: String, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var withWriting by remember { mutableStateOf(true) }
    var stats by remember { mutableStateOf<SubjectPackage.Stats?>(null) }
    LaunchedEffect(subject) { stats = SubjectPackage.stats(subject) }
    // النافذة تبقى مفتوحة حتى يعود اختيار مكان الحفظ، وإلا يضيع استقبال النتيجة
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        if (uri != null) SubjectPackage.export(ctx, subject, withWriting, uri)
        onDismiss()
    }
    val st = stats
    val count = st?.let { if (withWriting) it.filesAll else it.filesOnly }
    val sub = buildString {
        if (st != null) {
            append(filesWord(if (withWriting) st.filesAll else st.filesOnly))
            if (st.folders > 0) append(L(" في ", " in ") + foldersWord(st.folders))
            append(" · ")
        }
        append(L("تُفتح في Special notebook كمادة واحدة", "Opens in Special notebook as one subject"))
    }
    PkgDialogFrame(L("مشاركة مادة $subject", "Share $subject"), sub, onDismiss) {
        PkgOption(
            L("الملفات فقط", "Files only"),
            L("الملفات الأصلية في مجلداتها، بلا كتابتك.", "The original files in their folders, without your writing."),
            st?.let { approxSize(it.bytesFiles) }, !withWriting
        ) { withWriting = false }
        Spacer(Modifier.height(10.dp))
        PkgOption(
            L("الملفات مع ما كتبته", "Files with your work"),
            L("مع الكتابة والتظليل والملخصات والخريطة الذهنية والبطاقات وموعد الامتحان والأغلفة.",
                "With your writing, highlights, summaries, mind maps, cards, exam date and covers."),
            st?.let { approxSize(it.bytesAll) }, withWriting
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
                SubjectPackage.export(ctx, subject, withWriting, null)
            }
            DlgButton(L("حفظ على الجهاز", "Save to device"), primary = false, enabled = ready, modifier = Modifier.weight(1f)) {
                saver.launch(SubjectPackage.fileName(subject))
            }
        }
        if (count == 0) {
            Text(L("لا توجد ملفات في هذه المادة", "This subject has no files"), fontSize = 12.sp, color = DlgColors.sub, modifier = Modifier.padding(top = 8.dp))
        }
        PkgCancelLink(onDismiss)
    }
}

/** ملف مادة مستلَم وعندك مادة بالاسم نفسه: مادة جديدة أم دمج (يُسأل كل مرة). */
@Composable
fun SubjectImportConflictDialog() {
    val p = SubjectPackage.pending ?: return
    val ctx = LocalContext.current
    var merge by remember(p) { mutableStateOf(false) }
    val folders = p.manifest.optJSONArray("sections")?.length() ?: 0
    val sub = L("الملف المستلَم: ", "Received file: ") + filesWord(p.count) +
        if (folders > 0) L(" في ", " in ") + foldersWord(folders) else ""
    PkgDialogFrame(L("عندك مادة باسم ${p.subject}", "You already have ${p.subject}"), sub, { SubjectPackage.pending = null }) {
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
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            DlgButton(L("إضافة", "Add"), primary = true, modifier = Modifier.weight(1f)) { SubjectPackage.resolve(ctx, p, merge) }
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
