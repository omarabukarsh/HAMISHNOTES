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

/** ألوان أغلفة الدفاتر التي يختار منها المستخدم. */
val CoverColors = listOf(
    0xFF2F4B7C, 0xFF1F6F6B, 0xFF7A3E48, 0xFF5B4B8A, 0xFF8A5A2B,
    0xFF2E2E2E, 0xFF3F6E3A, 0xFFB5651D, 0xFF9C2F2F, 0xFF486581
).map { it.toInt() }

fun DocEntry.coverColorOrDefault(): Color = if (coverColor != 0) Color(coverColor) else Lib.cover

/** غلاف دفتر: كعب داكن، وملصق أبيض باسم المستند، وملصق مرسوم اختياري، وأوراق خلفه. */
@Composable
fun NotebookCover(entry: DocEntry, modifier: Modifier = Modifier, compact: Boolean = false) {
    val col = entry.coverColorOrDefault()
    val locked = entry.locked && entry.id !in AppController.unlocked
    BoxWithConstraints(modifier.aspectRatio(0.8f)) {
        val w = maxWidth
        val h = maxHeight
        // أوراق تطل من الجانب
        if (entry.pageCount > 1) {
            Box(
                Modifier.fillMaxSize().padding(top = 5.dp, bottom = 5.dp).offset(x = 5.dp)
                    .clip(RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp))
                    .background(Color(0xFFF4EFE4)).border(1.dp, Color(0xFFE2D8C3), RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp))
            )
        }
        Box(
            Modifier.fillMaxSize().shadow(5.dp, RoundedCornerShape(10.dp)).clip(RoundedCornerShape(10.dp)).background(col)
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                .drawBehind {
                    // الكعب: شريط أغمق مع خط خياطة رفيع (لون الغلاف موحّد بلا تظليل)
                    val sw = size.width * 0.085f
                    drawRect(Color.Black.copy(alpha = 0.24f), size = Size(sw, size.height))
                    drawLine(Color.White.copy(alpha = 0.16f), Offset(sw * 1.3f, 0f), Offset(sw * 1.3f, size.height), strokeWidth = 2f)
                }
        ) {
            // ملصق الاسم
            Box(
                Modifier.align(Alignment.TopCenter).padding(top = if (compact) 8.dp else 14.dp, start = if (compact) 14.dp else 22.dp, end = if (compact) 6.dp else 10.dp)
                    .fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Color.White)
                    .padding(horizontal = if (compact) 6.dp else 9.dp, vertical = if (compact) 4.dp else 7.dp)
            ) {
                Text(
                    entry.name, fontSize = if (compact) 9.sp else 13.sp, lineHeight = if (compact) 11.sp else 16.sp,
                    fontWeight = FontWeight.Bold, color = Color(0xFF1E2A44),
                    maxLines = 3, overflow = TextOverflow.Ellipsis
                )
            }
            when {
                entry.isMap && !locked -> PhIcon(
                    R.drawable.ph_mindmap, Color.White.copy(alpha = 0.92f), if (compact) 26.dp else 44.dp,
                    modifier = Modifier.align(Alignment.Center).offset(x = 6.dp, y = 14.dp)
                )
                locked -> PhIcon(R.drawable.ph_lock, Lib.accent, if (compact) 22.dp else 36.dp, modifier = Modifier.align(Alignment.Center).offset(x = 6.dp, y = 14.dp))
                entry.sticker.isNotEmpty() -> StickerIcon(
                    entry.sticker, w * 0.5f,
                    Modifier.align(Alignment.Center).offset(x = w * 0.05f, y = h * 0.15f)
                )
            }
            if (entry.isMap) {
                Box(
                    Modifier.align(Alignment.BottomEnd).padding(8.dp)
                        .clip(RoundedCornerShape(6.dp)).background(Color.White)
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                ) { Text(L("خريطة", "Map"), color = Color(0xFF1E2A44), fontSize = 10.sp, fontWeight = FontWeight.Bold) }
            } else if (entry.isNote) {
                Box(
                    Modifier.align(Alignment.BottomEnd).padding(8.dp)
                        .clip(RoundedCornerShape(6.dp)).background(Lib.accent)
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                ) { Text(L("ملاحظة", "Note"), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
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
                text = { Text(L("استيراد PDF", "Import PDF"), color = Lib.text) },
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

/** تخصيص غلاف الدفتر: اللون والملصق. */
@Composable
fun CoverDialog(entry: DocEntry, onDismiss: () -> Unit) {
    var color by remember { mutableStateOf(entry.coverColorOrDefault().toArgb()) }
    var sticker by remember { mutableStateOf(entry.sticker) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L("غلاف الدفتر", "Notebook cover")) },
        text = {
            Column {
                Box(Modifier.width(120.dp).align(Alignment.CenterHorizontally)) {
                    NotebookCover(entry.copy(coverColor = color, sticker = sticker), Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(14.dp))
                Text(L("اللون", "Color"), fontSize = 13.sp, color = Palette.TextSecondary)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    CoverColors.forEach { c ->
                        Box(
                            Modifier.weight(1f).aspectRatio(1f).clip(CircleShape).background(Color(c))
                                .border(if (c == color) 3.dp else 0.dp, Lib.accent, CircleShape)
                                .clickable { color = c }
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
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
        },
        confirmButton = {
            TextButton(onClick = { AppController.setCover(entry.id, color, sticker); onDismiss() }) { Text(L("حفظ", "Save")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L("إلغاء", "Cancel")) } }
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
