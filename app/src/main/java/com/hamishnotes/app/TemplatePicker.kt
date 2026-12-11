package com.hamishnotes.app

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.offset

/** لماذا فُتح منتقي الورق. */
enum class PickerMode { NEW_NOTE, ADD_PAGE, CHANGE, DEFAULT }

/** صور مصغّرة للقوالب، تُرسم مرة واحدة لكل قالب ولون ونسبة. */
private object PreviewCache {
    val map = mutableStateMapOf<String, ImageBitmap>()
    fun get(kind: String, color: Int, ratio: Float): ImageBitmap {
        val k = "$kind:$color:${(ratio * 1000).toInt()}"
        map[k]?.let { return it }
        val w = 260
        val h = (w / ratio).toInt().coerceIn(120, 600)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Templates.draw(Canvas(b), w.toFloat(), h.toFloat(), kind, color)
        val img = b.asImageBitmap()
        map[k] = img
        return img
    }
}

/** صورة مصغّرة لورقة بقالبها ولونها ونسبتها. */
@Composable
fun PaperPreview(kind: String, color: Int, ratio: Float, width: Dp, selected: Boolean, modifier: Modifier = Modifier, accent: Color = Palette.Gold) {
    val img = remember(kind, color, ratio) { PreviewCache.get(kind, color, ratio) }
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier.width(width).aspectRatio(ratio.coerceIn(0.4f, 2.5f))
            .shadow(if (selected) 6.dp else 2.dp, shape)
            .clip(shape)
            .background(Color(color))
            .border(if (selected) 3.dp else 1.dp, if (selected) accent else Palette.Divider, shape)
    ) {
        Image(img, contentDescription = null, modifier = Modifier.fillMaxWidth().aspectRatio(ratio.coerceIn(0.4f, 2.5f)))
    }
}

/**
 * منتقي الورق: صورة القالب كما سيظهر بلونه ومقاسه، مقسّم إلى أقسام.
 * يُستعمل لإنشاء ملاحظة، إضافة صفحة، تغيير قالب صفحة، واختيار القالب الافتراضي.
 * onConfirm(اختيار، الاسم، في نهاية الملف، اجعله الافتراضي)
 */
@Composable
fun TemplatePickerDialog(
    mode: PickerMode,
    initial: PaperChoice = Templates.defaultChoice(),
    sizeLocked: Boolean = false,
    onDismiss: () -> Unit,
    onPdf: ((Boolean) -> Unit)? = null,
    onCover: ((Int, Int) -> Unit)? = null,
    onConfirm: (PaperChoice, String, Boolean) -> Unit
) {
    var choice by remember { mutableStateOf(initial) }
    var coverStyle by remember { mutableStateOf(0) }
    var coverColor by remember { mutableStateOf(Covers.colors[1]) }
    val withCover = mode == PickerMode.NEW_NOTE
    var tab by remember { mutableStateOf(0) }  // 0 الغلاف، 1 الورق
    var name by remember { mutableStateOf(L("ملاحظة جديدة", "New note")) }
    var atEnd by remember { mutableStateOf(false) }
    var makeDefault by remember { mutableStateOf(false) }
    var sizeMenu by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf(false) }
    val collapsed = remember { mutableStateMapOf<Int, Boolean>() }
    val ratio = choice.ratio()
    // نافذة الملاحظة الجديدة: إطار أسود، والمختار (اللوحة ونصف العمود) أزرق شريط المحرر
    val frame = Color(0xFF0F1013)
    val card = if (withCover) Palette.ChromeRail else Palette.DrawerBg
    val cText = if (withCover) Palette.ChromeFg else Palette.TextPrimary
    val cTitle = if (withCover) Palette.ChromeFg else Palette.NavyText
    val cSel = if (withCover) Palette.ChromeFg else Palette.GoldDeep
    val cAccent = if (withCover) Color(0xFF8DBBFF) else Palette.Gold
    val cLine = if (withCover) Palette.ChromeFg.copy(alpha = 0.18f) else Palette.Divider
    val cSelBg = if (withCover) Color.White.copy(alpha = 0.12f) else Palette.GoldSoft

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.fillMaxWidth(0.92f).widthIn(max = 1040.dp).fillMaxHeight(0.9f),
            shape = RoundedCornerShape(22.dp),
            // نافذة الملاحظة الجديدة: إطار واحد بلون شريط المحرر، واللوحة بطاقة فاتحة داخله
            color = if (withCover) frame else Palette.DrawerBg,
            shadowElevation = 18.dp
        ) {
            Column(Modifier.fillMaxWidth()) {
                // العنوان
                if (withCover) {
                    Text(
                        L("ملاحظة جديدة", "New note"),
                        fontFamily = Fonts.Display, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Palette.ChromeFg,
                        modifier = Modifier.padding(start = 26.dp, end = 26.dp, top = 18.dp, bottom = 14.dp)
                    )
                } else {
                Text(
                    when (mode) {
                        PickerMode.NEW_NOTE -> L("ملاحظة جديدة", "New note")
                        PickerMode.ADD_PAGE -> L("إضافة صفحة", "Add page")
                        PickerMode.CHANGE -> L("تغيير قالب الصفحة", "Change page template")
                        PickerMode.DEFAULT -> L("القالب الافتراضي للملاحظات", "Default notebook template")
                    },
                    fontFamily = Fonts.Display, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Palette.NavyText,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 18.dp, bottom = 12.dp)
                )
                Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.Gold.copy(alpha = 0.45f)))
                }
                Row(Modifier.weight(1f).fillMaxWidth().padding(horizontal = if (withCover) 14.dp else 0.dp)) {
                    if (withCover) {
                    // العمود الجانبي مقسوم بين الغلاف والورق فوق بعض، والمختار يتصل باللوحة
                    Column(Modifier.width(268.dp).fillMaxHeight()) {
                        SideTile(tab == 0, true, L("الغلاف", "Cover"), Covers.style(coverStyle).label(), Modifier.weight(1f), { tab = 0 }) { w, h ->
                            CoverArt(coverStyle, Color(coverColor), name, Modifier.width(minOf(w * 0.62f, h * 0.9f * 164f / 214f)))
                        }
                        SideTile(
                            tab == 1, false, L("الورق", "Paper"),
                            Templates.labelOf(choice.kind) + " · " + Templates.sizeOf(choice.size).label,
                            Modifier.weight(1f), { tab = 1 }
                        ) { w, h ->
                            PaperPreview(choice.kind, choice.color, ratio, minOf(w * if (ratio > 1f) 0.78f else 0.55f, h * 0.9f * ratio), selected = false)
                        }
                    }
                    } else {
                    // العمود الجانبي: الورقة المختارة كبيرة
                    Column(
                        Modifier.width(280.dp).fillMaxHeight().background(Palette.Ivory)
                            .verticalScroll(rememberScrollState()).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (mode == PickerMode.NEW_NOTE) {
                            OutlinedTextField(
                                value = name, onValueChange = { name = it }, singleLine = true,
                                label = { Text(L("الاسم", "Name")) }
                            )
                        }
                        if (mode == PickerMode.ADD_PAGE) {
                            Text(L("المكان", "Position"), fontSize = 13.sp, color = Palette.TextSecondary)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                ChoiceChip(L("بعد الحالية", "After current"), !atEnd) { atEnd = false }
                                ChoiceChip(L("في النهاية", "At the end"), atEnd) { atEnd = true }
                            }
                        }
                        run {
                        Text(L("الورقة", "Paper"), fontSize = 13.sp, color = Palette.TextSecondary)
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            PaperPreview(
                                choice.kind, choice.color, ratio,
                                if (ratio > 1f) 220.dp else (220.dp * ratio).coerceAtLeast(130.dp), selected = true
                            )
                        }
                        Text(
                            Templates.labelOf(choice.kind) + " · " + Templates.sizeOf(choice.size).label +
                                if (choice.landscape) L(" · أفقي", " · landscape") else "",
                            fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Palette.NavyText,
                            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
                        )
                        }
                        if (mode == PickerMode.NEW_NOTE || mode == PickerMode.ADD_PAGE) {
                            Row(
                                Modifier.clip(RoundedCornerShape(8.dp)).clickable { makeDefault = !makeDefault }.padding(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                androidx.compose.material3.Checkbox(checked = makeDefault, onCheckedChange = { makeDefault = it })
                                Text(L("اجعله القالب الافتراضي", "Make it the default"), fontSize = 13.sp, color = Palette.TextPrimary)
                            }
                        }
                    }
                    Box(Modifier.width(1.dp).fillMaxHeight().background(Palette.Divider))
                    }
                    // الخيارات والأقسام
                    val cr = 22.dp
                    Column(
                        Modifier.weight(1f).fillMaxHeight().then(
                            if (withCover) Modifier.clip(
                                // الزاوية الملاصقة للنصف المختار مستقيمة كي يتصلا بلا فاصل
                                RoundedCornerShape(
                                    topStart = if (tab == 0) 0.dp else cr, bottomStart = if (tab == 1) 0.dp else cr,
                                    topEnd = cr, bottomEnd = cr
                                )
                            ).background(card) else Modifier
                        )
                    ) {
                        if (withCover && tab == 0) {
                            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 18.dp)) {
                                SectionTitle(L("اللون", "Color"), cTitle)
                                Row(
                                    Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 26.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Covers.colors.forEach { c ->
                                        val sel = c == coverColor
                                        Box(
                                            Modifier.size(34.dp).clip(androidx.compose.foundation.shape.CircleShape)
                                                .border(if (sel) 2.dp else 0.dp, if (sel) cAccent else Color.Transparent, androidx.compose.foundation.shape.CircleShape)
                                                .padding(if (sel) 4.dp else 0.dp)
                                                .clip(androidx.compose.foundation.shape.CircleShape).background(Color(c))
                                                .clickable { coverColor = c }
                                        )
                                    }
                                }
                                SectionTitle(L("التصميم", "Design"), cTitle)
                                Spacer(Modifier.height(12.dp))
                                Covers.styles.chunked(6).forEach { rowStyles ->
                                    Row(
                                        Modifier.fillMaxWidth().padding(bottom = 14.dp),
                                        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top
                                    ) {
                                        rowStyles.forEach { cs ->
                                            val sel = cs.id == coverStyle
                                            Column(
                                                Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                                                    .background(if (sel) cSelBg else Color.Transparent)
                                                    .border(if (sel) 2.dp else 0.dp, if (sel) cAccent else Color.Transparent, RoundedCornerShape(14.dp))
                                                    .clickable { coverStyle = cs.id }
                                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally
                                            ) {
                                                CoverArt(cs.id, Color(coverColor), null, Modifier.fillMaxWidth())
                                                Spacer(Modifier.height(8.dp))
                                                Text(
                                                    cs.label(), fontSize = 13.sp, textAlign = TextAlign.Center, maxLines = 1,
                                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                                                    color = if (sel) cSel else cText
                                                )
                                            }
                                        }
                                        repeat(6 - rowStyles.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            }
                        } else {
                        // بلا تمرير أفقي هنا: صف الألوان نفسه يتمرر داخل عرض محدد (تمريران متداخلان يسببان إغلاق التطبيق)
                        Row(
                            Modifier.fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // المقاس
                            if (!sizeLocked) {
                                Box {
                                    PillButton(Templates.sizeOf(choice.size).label + "  ▾") { sizeMenu = true }
                                    DropdownMenu(expanded = sizeMenu, onDismissRequest = { sizeMenu = false }) {
                                        Templates.sizes.forEach { sz ->
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        sz.label, fontSize = 15.sp,
                                                        fontWeight = if (sz.id == choice.size) FontWeight.Bold else FontWeight.Normal,
                                                        color = if (sz.id == choice.size) Palette.GoldDeep else Palette.TextPrimary
                                                    )
                                                },
                                                onClick = { choice = choice.copy(size = sz.id); sizeMenu = false }
                                            )
                                        }
                                    }
                                }
                                // الاتجاه
                                Row(
                                    Modifier.clip(RoundedCornerShape(12.dp)).background(Color.White)
                                        .border(1.dp, cLine, RoundedCornerShape(12.dp))
                                ) {
                                    OrientationButton(portrait = true, selected = !choice.landscape) { choice = choice.copy(landscape = false) }
                                    OrientationButton(portrait = false, selected = choice.landscape) { choice = choice.copy(landscape = true) }
                                }
                            }
                            // لون الورقة
                            Box(Modifier.weight(1f)) {
                                PaperColorRow(choice.color, { choice = choice.copy(color = it) }, { picker = true }, cAccent)
                            }
                        }
                        Box(Modifier.fillMaxWidth().height(1.dp).background(cLine))
                        Column(
                            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                                .padding(vertical = 8.dp)
                        ) {
                            Templates.categories.forEachIndexed { ci, cat ->
                                val closed = collapsed[ci] == true
                                Row(
                                    Modifier.fillMaxWidth().clickable { collapsed[ci] = !closed }
                                        .padding(horizontal = 18.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(if (closed) "▸" else "▾", fontSize = 14.sp, color = cSel)
                                    Spacer(Modifier.width(8.dp))
                                    Text(cat.title(), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = cTitle)
                                }
                                if (!closed) {
                                    Row(
                                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                                            .padding(horizontal = 18.dp).padding(bottom = 14.dp),
                                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        cat.kinds.forEach { k ->
                                            val sel = k.id == choice.kind
                                            Column(
                                                Modifier.width(118.dp).clip(RoundedCornerShape(10.dp))
                                                    .clickable { choice = choice.copy(kind = k.id) }
                                                    .padding(4.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally
                                            ) {
                                                Box(Modifier.height(150.dp), contentAlignment = Alignment.Center) {
                                                    PaperPreview(
                                                        k.id, choice.color, ratio,
                                                        if (ratio > 1f) 108.dp else (140.dp * ratio).coerceAtMost(108.dp), sel, accent = cAccent
                                                    )
                                                }
                                                Spacer(Modifier.height(6.dp))
                                                Text(
                                                    k.label(), fontSize = 13.sp, textAlign = TextAlign.Center,
                                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                                                    color = if (sel) cSel else cText
                                                )
                                            }
                                        }
                                    }
                                }
                        }
                            }
                        }
                    }
                }
                // الشريط السفلي بلون شريط أدوات المحرر
                val fg = Palette.ChromeFg
                Row(
                    Modifier.fillMaxWidth().background(if (withCover) frame else Palette.ChromeRail).padding(horizontal = 26.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (withCover) {
                        OutlinedTextField(
                            value = name, onValueChange = { name = it }, singleLine = true,
                            label = { Text(L("الاسم", "Name")) }, modifier = Modifier.width(300.dp),
                            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                                focusedTextColor = fg, unfocusedTextColor = fg, cursorColor = fg,
                                focusedBorderColor = fg, unfocusedBorderColor = Palette.ChromeMuted,
                                focusedLabelColor = fg, unfocusedLabelColor = Palette.ChromeMuted
                            )
                        )
                        Spacer(Modifier.width(12.dp))
                        Row(
                            Modifier.clip(RoundedCornerShape(8.dp)).clickable { makeDefault = !makeDefault }.padding(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            androidx.compose.material3.Checkbox(
                                checked = makeDefault, onCheckedChange = { makeDefault = it },
                                colors = androidx.compose.material3.CheckboxDefaults.colors(
                                    checkedColor = Palette.ChromeChip, checkmarkColor = Palette.ChromeOnChip, uncheckedColor = Palette.ChromeMuted
                                )
                            )
                            Text(L("اجعل الورق افتراضيًا", "Make paper the default"), fontSize = 13.sp, color = fg)
                        }
                    }
                    if (onPdf != null) {
                        TextButton(onClick = { onPdf(atEnd) }) { Text(L("إضافة ملف PDF…", "Add PDF file…"), color = fg) }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text(L("إلغاء", "Cancel"), color = Palette.ChromeMuted) }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (makeDefault || mode == PickerMode.DEFAULT) Templates.saveDefault(choice)
                            if (withCover) onCover?.invoke(coverStyle, coverColor)
                            onConfirm(choice, name, atEnd)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Palette.ChromeChip, contentColor = Palette.ChromeOnChip)
                    ) {
                        Text(
                            when (mode) {
                                PickerMode.NEW_NOTE -> L("إنشاء", "Create")
                                PickerMode.ADD_PAGE -> L("إضافة صفحة", "Add page")
                                PickerMode.CHANGE -> L("تطبيق", "Apply")
                                PickerMode.DEFAULT -> L("حفظ", "Save")
                            }
                        )
                    }
                }
            }
        }
    }
    if (picker) {
        ColorPickerDialog(
            initial = Color(choice.color),
            onPick = { choice = choice.copy(color = it.toArgb()); picker = false },
            onDismiss = { picker = false }
        )
    }
}

@Composable
private fun PillButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(18.dp)).background(Color.White)
            .border(1.dp, Palette.Divider, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 9.dp)
    ) { Text(label, fontSize = 14.sp, color = Palette.TextPrimary, fontWeight = FontWeight.Medium) }
}

/** زر الاتجاه: مستطيل طولي أو عرضي صغير. */
@Composable
private fun OrientationButton(portrait: Boolean, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(width = 46.dp, height = 40.dp)
            .background(if (selected) Palette.NavySoft else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(width = if (portrait) 14.dp else 22.dp, height = if (portrait) 20.dp else 14.dp)
                .border(2.dp, if (selected) Palette.NavyText else Palette.TextSecondary, RoundedCornerShape(3.dp))
        )
    }
}

/**
 * نصف العمود الجانبي على إطار النافذة الداكن: المختار بطاقة فاتحة بلون اللوحة تتصل بها
 * بزاوية مقعّرة ناعمة كتبويبات المحرر، وغير المختار يبقى على الإطار نفسه.
 */
@Composable
private fun SideTile(
    on: Boolean, first: Boolean, label: String, value: String, modifier: Modifier, onClick: () -> Unit,
    preview: @Composable (Dp, Dp) -> Unit
) {
    val bg = Palette.ChromeRail
    val r = 22.dp
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier.fillMaxWidth()
            .drawBehind {
                if (!on) return@drawBehind
                val rp = r.toPx(); val w = size.width; val h = size.height
                // الحافة الملاصقة للوحة (يمين في LTR، يسار في RTL)
                val x = if (rtl) 0f else w
                val d = if (rtl) 1f else -1f   // اتجاه الدخول نحو البطاقة
                val y = if (first) h else 0f
                val dy = if (first) 1f else -1f
                val fillet = Path().apply {
                    moveTo(x, y); lineTo(x, y + dy * rp); lineTo(x + d * 0f, y + dy * rp)
                    // ربع دائرة مقعّرة: من (x, y+dy·r) إلى (x+d·r, y)
                    val cx = x + d * rp; val cy = y + dy * rp
                    reset(); moveTo(x, y); lineTo(x, cy)
                    quadraticBezierTo(x, y, cx, y)
                    close()
                }
                drawPath(fillet, bg)
            }
            .clip(
                if (!on) RoundedCornerShape(0.dp)
                else RoundedCornerShape(topStart = r, bottomStart = r)
            )
            .background(if (on) bg else Color.Transparent)
            .semantics { contentDescription = label }
            .clickable(onClick = onClick)
    ) {
        val labelH = 52.dp
        val pw = maxWidth; val ph = maxHeight - labelH - 28.dp
        Column(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.fillMaxWidth().height(ph)
                    .graphicsLayer { alpha = if (on) 1f else 0.75f },
                contentAlignment = Alignment.Center
            ) { preview(pw, ph) }
            Column(Modifier.height(labelH), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(label, fontSize = 13.sp, color = Palette.ChromeMuted)
                Text(
                    value, fontSize = 14.sp, maxLines = 1,
                    fontWeight = FontWeight.Bold, color = Palette.ChromeFg
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String, color: Color = Palette.NavyText) {
    Text(text, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = color)
}

@Composable
private fun SummaryLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.sp, color = Palette.TextSecondary)
        Spacer(Modifier.weight(1f))
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Palette.NavyText, maxLines = 1)
    }
}
