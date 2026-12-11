package com.hamishnotes.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll


/** غلاف المستند في المكتبة: التصميم واللون المختاران، مع الملصق أو القفل وشارة النوع. */
@Composable
fun NotebookCover(entry: DocEntry, modifier: Modifier = Modifier, compact: Boolean = false) {
    val locked = entry.locked && entry.id !in AppController.unlocked
    BoxWithConstraints(modifier) {
        val w = maxWidth
        val k = 1f
        CoverArt(entry.coverSpec(), entry.name, Modifier.fillMaxWidth())
        // مركز وجه الغلاف: الهامش يمينه وأسفله للظل
        val sh = Covers.M / Covers.BOX_W
        val dx = -w * sh / 2f
        val dy = -w * sh / 2f
        Box(Modifier.matchParentSize()) {
            when {
                entry.isMap && !locked -> PhIcon(
                    R.drawable.ph_mindmap, Color.White.copy(alpha = 0.92f), if (compact) 26.dp else 44.dp,
                    modifier = Modifier.align(Alignment.Center).offset(x = dx + 6.dp, y = dy)
                )
                locked -> PhIcon(R.drawable.ph_lock, Color.White, if (compact) 22.dp else 36.dp, modifier = Modifier.align(Alignment.Center).offset(x = dx + 6.dp, y = dy))
                entry.sticker.isNotEmpty() -> StickerIcon(
                    entry.sticker, w * 0.42f * k,
                    Modifier.align(Alignment.Center).offset(x = dx + w * 0.05f * k, y = dy - w * 0.04f * k)
                )
            }
            val badge: Pair<String, Color>? = when {
                entry.isMap -> L("خريطة", "Map") to Color(0xFF1E2A44)
                else -> null
            }
            badge?.let { (label, bg) ->
                Box(
                    (if (Covers.style(entry.coverStyle).deco == Covers.Deco.RIBBON && entry.coverKind != Covers.KIND_PAGE) Modifier.align(Alignment.TopStart).padding(top = w * 0.06f * k, start = w * 0.26f * k)
                    else Modifier.align(Alignment.TopEnd).padding(top = w * 0.06f * k, end = w * sh + w * 0.07f))
                        .clip(RoundedCornerShape(6.dp)).background(if (entry.isMap) Color.White else bg)
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                ) { Text(label, color = if (entry.isMap) bg else Color.White, fontSize = if (compact) 8.sp else 10.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

/**
 * مجلد مادة: رسم مجلد أزرق، والاسم وعدد المستندات تحته.
 * section = true: مجلد قسم داخل المادة (أفتح بإطار أزرق). sections: عدد أقسام المادة (يُذكر تحتها).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun FolderTile(
    name: String, count: Int, selected: Boolean, modifier: Modifier = Modifier,
    section: Boolean = false, sections: Int = 0, pagesLeft: Int? = null,
    onLongClick: (() -> Unit)? = null, onClick: () -> Unit
) {
    Column(
        modifier.pressScale(0.95f).clip(RoundedCornerShape(14.dp))
            .background(if (selected) Lib.accentSoft else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(1.3f)) {
            // مجلد مسطّح بلونين: ظهر أغمق مع لسان، ووجه أزرق، وخط أبيض صغير
            val sx = size.width / 130f
            val sy = size.height / 100f
            val back = Path().apply {
                moveTo(8f * sx, 14f * sy)
                quadraticBezierTo(8f * sx, 8f * sy, 14f * sx, 8f * sy)
                lineTo(44f * sx, 8f * sy)
                quadraticBezierTo(48f * sx, 8f * sy, 50f * sx, 11f * sy)
                lineTo(55f * sx, 18f * sy)
                lineTo(116f * sx, 18f * sy)
                quadraticBezierTo(122f * sx, 18f * sy, 122f * sx, 24f * sy)
                lineTo(122f * sx, 86f * sy)
                quadraticBezierTo(122f * sx, 92f * sy, 116f * sx, 92f * sy)
                lineTo(14f * sx, 92f * sy)
                quadraticBezierTo(8f * sx, 92f * sy, 8f * sx, 86f * sy)
                close()
            }
            if (section) {
                // قسم: ظهر أزرق فاتح ووجه فاتح بإطار أزرق، فيُعرف أنه داخل المادة
                drawPath(back, Color(0xFF5B8FE0))
                val face = if (ThemeState.light) Color(0xFFE3EDFC) else Color(0xFF12264A)
                drawRoundRect(face, Offset(8f * sx, 24f * sy), Size(114f * sx, 68f * sy), CornerRadius(6f * sx))
                val bw = 2.dp.toPx()
                drawRoundRect(
                    Color(0xFF1265DB), Offset(8f * sx + bw / 2, 24f * sy + bw / 2), Size(114f * sx - bw, 68f * sy - bw),
                    CornerRadius(6f * sx), style = Stroke(bw)
                )
                drawRoundRect(Color(0xFF1265DB), Offset(20f * sx, 72f * sy), Size(34f * sx, 6f * sy), CornerRadius(3f * sy))
            } else {
                drawPath(back, Color(0xFF0E52B4))
                drawRoundRect(Color(0xFF1265DB), Offset(8f * sx, 24f * sy), Size(114f * sx, 68f * sy), CornerRadius(6f * sx))
                drawRoundRect(Color.White.copy(alpha = 0.85f), Offset(20f * sx, 72f * sy), Size(34f * sx, 6f * sy), CornerRadius(3f * sy))
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(name, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Lib.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val docsText = when (count) {
            0 -> if (section) L("فارغ", "empty") else L("فارغة، أضف ملفًا", "empty, add a PDF")
            1 -> L("مستند واحد", "1 document")
            2 -> L("مستندان", "2 documents")
            else -> L("$count مستندات", "$count documents")
        }
        val extra = when {
            sections == 1 -> L(" · قسم واحد", " · 1 section")
            sections == 2 -> L(" · قسمان", " · 2 sections")
            sections > 2 -> L(" · $sections أقسام", " · $sections sections")
            pagesLeft != null && pagesLeft > 0 -> L(" · $pagesLeft صفحة متبقية", " · $pagesLeft pages left")
            else -> ""
        }
        Text(docsText + extra, fontSize = 12.sp, color = Lib.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** عنوان كبير بخط أصفر منحنٍ تحته. */
@Composable
fun UnderlinedTitle(text: String, size: Int = 40) {
    Text(
        text, fontFamily = Fonts.Display, fontWeight = FontWeight.Bold, fontSize = size.sp, lineHeight = (size + 6).sp,
        color = Lib.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.drawBehind {
            val y = size.toFloat() * 0f + this.size.height - 4f
            val p = Path().apply {
                moveTo(0f, y)
                quadraticBezierTo(this@drawBehind.size.width * 0.5f, y + 8f, this@drawBehind.size.width, y - 3f)
            }
            drawPath(p, Lib.accent, style = Stroke(width = 7f, cap = StrokeCap.Round))
        }
    )
}

/** زر دائري بأيقونة فقط. */
@Composable
fun IconCircleButton(icon: Int, description: String, selected: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(46.dp).pressScale().clip(CircleShape)
            .background(if (selected) Lib.accentSoft else Lib.card)
            .border(1.dp, Lib.line, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { PhIcon(icon, Lib.text, 20.dp, description) }
}

/** زر «جديد» الأصفر: ملاحظة جديدة، ملاحظة من الصور، أو استيراد PDF (ملف أو أكثر). */
@Composable
fun NewMenuButton(onNewNote: () -> Unit, onImport: () -> Unit, onNewMap: () -> Unit = {}, onNewCard: () -> Unit = {}) {
    var open by remember { mutableStateOf(false) }
    val caret by animateFloatAsState(if (open) 180f else 0f, Motion.grow(), label = "newCaret")
    Box {
        Row(
            Modifier.height(46.dp).pressScale(0.95f).clip(RoundedCornerShape(23.dp)).background(Lib.accent)
                .clickable { open = true }.padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PhIcon(R.drawable.ph_plus, Color.White, 18.dp)
            Spacer(Modifier.width(6.dp))
            Text(L("جديد", "New"), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Spacer(Modifier.width(4.dp))
            PhIcon(R.drawable.ph_caret_down, Color.White, 14.dp, modifier = Modifier.rotate(caret))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Lib.card) {
            DropdownMenuItem(
                text = { Text(L("ملاحظة جديدة", "New note"), color = Lib.text) },
                leadingIcon = { PhIcon(R.drawable.ph_note, Lib.accentDeep, 20.dp) },
                onClick = { open = false; onNewNote() }
            )
            DropdownMenuItem(
                text = { Text(L("ملاحظة من الصور", "Note from photos"), color = Lib.text) },
                leadingIcon = { PhIcon(R.drawable.ph_image, Lib.accentDeep, 20.dp) },
                onClick = { open = false; ComposeImport.photoPick = true }
            )
            DropdownMenuItem(
                text = { Text(L("استيراد", "Import"), color = Lib.text) },
                leadingIcon = { PhIcon(R.drawable.ph_export, Lib.text, 20.dp, modifier = Modifier.rotate(180f)) },
                onClick = { open = false; onImport() }
            )
            DropdownMenuItem(
                text = { Text(L("خريطة ذهنية جديدة", "New mind map"), color = Lib.text) },
                leadingIcon = { PhIcon(R.drawable.ph_mindmap, Lib.iconBlue, 20.dp) },
                onClick = { open = false; onNewMap() }
            )
            DropdownMenuItem(
                text = { Text(L("بطاقة جديدة", "New card"), color = Lib.text) },
                leadingIcon = { PhIcon(R.drawable.ph_cards, CardTeal, 20.dp) },
                onClick = { open = false; onNewCard() }
            )
        }
    }
}

/** تخصيص غلاف الدفتر: تصميم ولون وملصق، أو صورة، أو صفحة من الـ PDF. */
@Composable
fun CoverDialog(entry: DocEntry, onDismiss: () -> Unit) {
    val draft = remember { CoverDraft(entry.coverSpec()) }
    var sticker by remember { mutableStateOf(entry.sticker) }
    val showPage = entry.type == DocType.PDF && !entry.isMap
    val cancel = { draft.cleanup(entry.coverImage); onDismiss() }
    AlertDialog(
        onDismissRequest = cancel,
        title = { Text(L("غلاف الدفتر", "Notebook cover")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Box(Modifier.width(110.dp).align(Alignment.CenterHorizontally)) {
                    NotebookCover(entry.withCover(draft.toSpec()).copy(sticker = sticker), Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(14.dp))
                CoverSourceTabs(draft, showPage, Modifier.align(Alignment.CenterHorizontally))
                Spacer(Modifier.height(14.dp))
                when (draft.kind) {
                    Covers.KIND_IMAGE -> CoverImageSection(draft, entry.name)
                    Covers.KIND_PAGE -> CoverPageSection(draft, entry)
                    else -> {
                        Text(L("التصميم", "Design"), fontSize = 13.sp, color = Palette.TextSecondary)
                        Spacer(Modifier.height(6.dp))
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Covers.styles.forEach { cs ->
                                Box(
                                    Modifier.width(46.dp).clip(RoundedCornerShape(8.dp))
                                        .background(if (cs.id == draft.style) Lib.accentSoft else Color.Transparent)
                                        .border(if (cs.id == draft.style) 2.dp else 0.dp, if (cs.id == draft.style) Lib.accent else Color.Transparent, RoundedCornerShape(8.dp))
                                        .clickable { draft.style = cs.id }.padding(6.dp)
                                ) { CoverArt(cs.id, Color(draft.color), null, Modifier.fillMaxWidth()) }
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(L("اللون", "Color"), fontSize = 13.sp, color = Palette.TextSecondary)
                        Spacer(Modifier.height(6.dp))
                        Covers.colors.chunked(8).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                                row.forEach { c ->
                                    Box(
                                        Modifier.weight(1f).aspectRatio(1f).clip(CircleShape).background(Color(c))
                                            .border(if (c == draft.color) 3.dp else 0.dp, Lib.accent, CircleShape)
                                            .clickable { draft.color = c }
                                    )
                                }
                                repeat(8 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
                if (draft.kind != Covers.KIND_PAGE) {
                    Spacer(Modifier.height(8.dp))
                    Text(L("الملصق", "Sticker"), fontSize = 13.sp, color = Palette.TextSecondary)
                    Spacer(Modifier.height(6.dp))
                    (listOf("") + CoverStickers).chunked(7).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            row.forEach { st ->
                                Box(
                                    Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(10.dp))
                                        .background(if (st == sticker) Lib.accentSoft else Color.Transparent)
                                        .clickable { sticker = st },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (st.isEmpty()) Text(L("بدون", "None"), fontSize = 10.sp, color = Palette.TextSecondary, textAlign = TextAlign.Center)
                                    else StickerIcon(st, 30.dp)
                                }
                            }
                            repeat(7 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val spec = draft.toSpec()
                AppController.setCover(entry.id, spec, if (spec.kind == Covers.KIND_PAGE) "" else sticker)
                draft.cleanup(spec.image); onDismiss()
            }) { Text(L("حفظ", "Save")) }
        },
        dismissButton = { TextButton(onClick = cancel) { Text(L("إلغاء", "Cancel")) } }
    )
}

/** نص بخط يدوي (Caveat) مثل «تابع من حيث توقفت». */
@Composable
fun ScriptLabel(text: String, color: Color = Lib.accentDeep, size: Int = 16) {
    Text(text, fontSize = (size + 4).sp, fontFamily = Fonts.Script, color = color, fontWeight = FontWeight.Medium)
}

/** رسم دفتر بعلامة حمراء وقلم أزرق لبطاقة «تابع من حيث توقفت». */
@Composable
fun ResumeIllustration(modifier: Modifier = Modifier) {
    Image(painterResource(R.drawable.ic_resume_notebook), null, modifier)
}
