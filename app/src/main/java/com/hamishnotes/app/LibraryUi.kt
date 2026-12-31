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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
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
import androidx.compose.ui.graphics.lerp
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
fun NotebookCover(entry: DocEntry, modifier: Modifier = Modifier, compact: Boolean = false, fallback: androidx.compose.ui.graphics.ImageBitmap? = null,
    /** طبقة ملصقات بديلة (معاينة المحرر أثناء التحريك). */
    stickerLayer: (@Composable () -> Unit)? = null
) {
    val locked = entry.locked && entry.id !in AppController.unlocked
    BoxWithConstraints(modifier) {
        val w = maxWidth
        val k = 1f
        // مركز وجه الغلاف: الهامش يمينه وأسفله للظل
        val sh = Covers.M / Covers.BOX_W
        val dx = -w * sh / 2f
        val dy = -w * sh / 2f
        // «بملصق»: الاسم في الأعلى، فينزل الرسم إلى وسط المساحة التي تحته
        val labelTop = StickerSet.labelOnTop(entry.coverStyle, entry.coverKind)
        // الترتيب: الغلاف، ثم الملصقات، ثم الاسم فوقها
        CoverArt(
            entry.coverSpec(), entry.name, Modifier.fillMaxWidth(), fallback,
            under = stickerLayer ?: if (locked || entry.isMap || entry.stickers.isEmpty()) null
            else ({ CoverStickerLayer(entry.stickers, labelTop, w, Modifier.fillMaxSize()) })
        )
        val down = if (labelTop) w * (41f / Covers.BOX_W) else 0.dp
        Box(Modifier.matchParentSize()) {
            when {
                entry.isMap && !locked -> PhIcon(
                    R.drawable.ph_mindmap, Color.White.copy(alpha = 0.92f), if (compact) 26.dp else 44.dp,
                    modifier = Modifier.align(Alignment.Center).offset(x = dx + 6.dp, y = dy + down)
                )
                locked -> PhIcon(R.drawable.ph_lock, Color.White, if (compact) 22.dp else 36.dp, modifier = Modifier.align(Alignment.Center).offset(x = dx + 6.dp, y = dy + down))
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
 * مجلد مادة: رسم مجلد أزرق، وتحته الاسم وزر خياراته (وفي الصغير عدد المستندات معه).
 * section = true: مجلد داخل المادة (أفتح بإطار أزرق).
 * أثناء التحديد: الدائرة ([onToggle]) تحدد المجلد كاملًا وبقية البطاقة تفتحه، و[inside] عدد المحدد بداخله.
 */
@Composable
fun FolderTile(
    name: String, count: Int, selected: Boolean, modifier: Modifier = Modifier,
    section: Boolean = false, small: Boolean = false, color: FolderColor = FolderColor.BLUE,
    selecting: Boolean = false, picked: Boolean = false, inside: Int = 0, onToggle: () -> Unit = {},
    menu: @Composable (Boolean, () -> Unit) -> Unit = { _, _ -> },
    onClick: () -> Unit
) {
    @Composable
    fun Dots() {
        var open by remember(name) { mutableStateOf(false) }
        Box {
            Box(
                // في الصغير: مساحة اللمس أكبر من مكانه، فلا يبتعد السطر عن الاسم
                (if (small) Modifier.size(20.dp, 18.dp).requiredSize(34.dp, 30.dp) else Modifier.size(32.dp)).clip(RoundedCornerShape(8.dp)).clickable { open = true },
                contentAlignment = Alignment.Center
            ) { PhIcon(R.drawable.ph_more, Lib.muted, if (small) 15.dp else 19.dp, L("خيارات المجلد", "Folder options")) }
            menu(open) { open = false }
        }
    }
    Box(modifier.pressScale(0.95f)) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(if (selected || picked) Lib.accentSoft else Color.Transparent)
            .clickable(onClick = onClick).padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = if (small) 5.dp else 2.dp),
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
                val blue = color == FolderColor.BLUE
                drawPath(back, if (blue) Color(0xFF5B8FE0) else lerp(color.face, Color.White, 0.3f))
                val face = if (blue) (if (ThemeState.light) Color(0xFFE3EDFC) else Color(0xFF12264A))
                    else if (ThemeState.light) lerp(color.face, Color.White, 0.88f) else lerp(color.face, Color.Black, 0.7f)
                drawRoundRect(face, Offset(8f * sx, 24f * sy), Size(114f * sx, 68f * sy), CornerRadius(6f * sx))
                val bw = 2.dp.toPx()
                drawRoundRect(
                    color.face, Offset(8f * sx + bw / 2, 24f * sy + bw / 2), Size(114f * sx - bw, 68f * sy - bw),
                    CornerRadius(6f * sx), style = Stroke(bw)
                )
                drawRoundRect(color.face, Offset(20f * sx, 72f * sy), Size(34f * sx, 6f * sy), CornerRadius(3f * sy))
            } else {
                drawPath(back, color.back)
                drawRoundRect(color.face, Offset(8f * sx, 24f * sy), Size(114f * sx, 68f * sy), CornerRadius(6f * sx))
                drawRoundRect(Color.White.copy(alpha = 0.85f), Offset(20f * sx, 72f * sy), Size(34f * sx, 6f * sy), CornerRadius(3f * sy))
            }
        }
        Spacer(Modifier.height(if (small) 3.dp else 2.dp))
        if (small) {
            Text(name, fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, color = Lib.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    L("$count مستند", "{1} {1|doc|docs}", count), fontSize = 10.sp, lineHeight = 13.sp, color = Lib.muted, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).padding(start = 4.dp)
                )
                Dots()
            }
        } else Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                name, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Lib.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).padding(start = 10.dp)
            )
            Dots()
        }
    }
    FolderMark(selecting, picked, if (small) 22.dp else 26.dp, Modifier.align(Alignment.TopStart).padding(start = 5.dp, top = 4.dp), onToggle)
    FolderBadge(inside, Modifier.align(Alignment.TopEnd).padding(end = 5.dp, top = 4.dp))
    }
}

/** عنوان كبير بخط أصفر منحنٍ تحته. */
@Composable
fun UnderlinedTitle(text: String, size: Int = 40, modifier: Modifier = Modifier) {
    Text(
        text, fontFamily = Fonts.Display, fontWeight = FontWeight.Bold, fontSize = size.sp, lineHeight = (size + 6).sp,
        color = Lib.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = modifier.drawBehind {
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

/** أيقونة بلا دائرة ولا إطار: خلفية خفيفة تظهر عند الضغط فقط. */
@Composable
fun IconPlainButton(icon: Int, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).pressScale().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { PhIcon(icon, Lib.text, 22.dp, description) }
}

/** زر «جديد» الأصفر: ملاحظة جديدة، ملاحظة من الصور، أو استيراد PDF (ملف أو أكثر). */
@Composable
fun NewMenuButton(onNewNote: () -> Unit, onImport: () -> Unit, onNewMap: () -> Unit = {}, onNewCard: () -> Unit = {}, compact: Boolean = false) {
    var open by remember { mutableStateOf(false) }
    var cardsChooser by remember { mutableStateOf(false) }
    val caret by animateFloatAsState(if (open) 180f else 0f, Motion.grow(), label = "newCaret")
    Box {
        Row(
            Modifier.height(if (compact) 38.dp else 46.dp).pressScale(0.95f).clip(RoundedCornerShape(23.dp)).background(Lib.accent)
                .clickable { open = true }.padding(horizontal = if (compact) 13.dp else 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PhIcon(R.drawable.ph_plus, Color.White, if (compact) 16.dp else 18.dp)
            Spacer(Modifier.width(if (compact) 5.dp else 6.dp))
            Text(L("جديد", "New"), fontSize = if (compact) 14.sp else 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
            if (!compact) {
                Spacer(Modifier.width(4.dp))
                PhIcon(R.drawable.ph_caret_down, Color.White, 14.dp, modifier = Modifier.rotate(caret))
            }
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
                text = {
                    MenuTwoLines(L("استيراد", "Import"), L("PDF أو باوربوينت أو صور أو ملف موضوع", "PDF, PowerPoint, photos or a topic file"))
                },
                leadingIcon = { PhIcon(R.drawable.ph_export, Lib.text, 20.dp, modifier = Modifier.rotate(180f)) },
                onClick = { open = false; onImport() }
            )
            DropdownMenuItem(
                text = { Text(L("خريطة ذهنية جديدة", "New mind map"), color = Lib.text) },
                leadingIcon = { PhIcon(R.drawable.ph_mindmap, Lib.iconBlue, 20.dp) },
                onClick = { open = false; onNewMap() }
            )
            DropdownMenuItem(
                text = { MenuTwoLines(L("البطاقات", "Flashcards"), L("اكتب بطاقة أو استوردها من ملف", "Write a card or import from a file")) },
                leadingIcon = { PhIcon(R.drawable.ph_cards, CardTeal, 20.dp) },
                trailingIcon = { Text("›", color = Lib.muted, fontSize = 18.sp) },
                onClick = { open = false; cardsChooser = true }
            )
        }
    }
    if (cardsChooser) {
        CardsChooserDialog(
            onWrite = { cardsChooser = false; onNewCard() },
            onImport = { cardsChooser = false; CardDeck.importFor = AppController.libraryFolder.orEmpty() },
            onDismiss = { cardsChooser = false }
        )
    }
}

@Composable
private fun MenuTwoLines(title: String, sub: String) {
    Column {
        Text(title, color = Lib.text)
        FitText(sub, color = Lib.muted, fontSize = 11.5.sp)
    }
}

/** «البطاقات» من قائمة «جديد»: كتابة بطاقة أو استيرادها من ملف. */
@Composable
private fun CardsChooserDialog(onWrite: () -> Unit, onImport: () -> Unit, onDismiss: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        val shape = RoundedCornerShape(24.dp)
        val soft = if (ThemeState.light) Color(0xFFE3ECFB) else Color(0xFF12264A)
        val deep = if (ThemeState.light) Color(0xFF0E52B4) else Color(0xFF7FB0FF)
        Column(
            Modifier.padding(20.dp).widthIn(max = 440.dp).fillMaxWidth()
                .shadow(18.dp, shape).clip(shape).background(DlgColors.card).border(1.dp, DlgColors.border, shape)
                .padding(22.dp)
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(soft), contentAlignment = Alignment.Center) {
                    PhIcon(R.drawable.ph_cards, CardTeal, 22.dp)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(L("البطاقات", "Flashcards"), fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, color = DlgColors.text)
                    Spacer(Modifier.height(3.dp))
                    Text(L("تُضاف إلى «كل البطاقات» أو إلى الموضوع المفتوح", "Add cards to “All cards” or the open topic"), fontSize = 12.5.sp, color = DlgColors.sub)
                }
            }
            Spacer(Modifier.height(8.dp))
            listOf(
                Triple(R.drawable.ph_pencil, L("كتابة بطاقة", "Write a card") to L("اكتب السؤال والجواب", "Type the question and the answer"), onWrite),
                Triple(R.drawable.ph_cards_down, L("استيراد بطاقات من ملف", "Import cards from a file") to
                    L("من ملف يصنعه لك الذكاء الاصطناعي مثل ChatGPT أو Claude", "From a file an AI like ChatGPT or Claude makes for you"), onImport)
            ).forEach { (icon, texts, action) ->
                val o = RoundedCornerShape(16.dp)
                Row(
                    Modifier.padding(top = 10.dp).fillMaxWidth().clip(o).border(1.5.dp, DlgColors.border, o).clickable(onClick = action).padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(soft), contentAlignment = Alignment.Center) {
                        PhIcon(icon, deep, 22.dp)
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(texts.first, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = DlgColors.text)
                        Text(texts.second, fontSize = 12.sp, color = DlgColors.sub)
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            DlgButton(L("إلغاء", "Cancel"), primary = false, modifier = Modifier.fillMaxWidth(), onClick = onDismiss)
        }
    }
}

/** تخصيص غلاف الدفتر: تصميم ولون وملصق، أو صورة، أو صفحة من الـ PDF. */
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
