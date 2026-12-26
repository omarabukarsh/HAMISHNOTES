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
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription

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
fun PaperPreview(kind: String, color: Int, ratio: Float, width: Dp, selected: Boolean, modifier: Modifier = Modifier) {
    val img = remember(kind, color, ratio) { PreviewCache.get(kind, color, ratio) }
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier.width(width).aspectRatio(ratio.coerceIn(0.4f, 2.5f))
            .shadow(if (selected) 6.dp else 2.dp, shape)
            .clip(shape)
            .background(Color(color))
            .border(if (selected) 3.dp else 1.dp, if (selected) Palette.Gold else Palette.Divider, shape)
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
    onCover: ((CoverSpec) -> Unit)? = null,
    onConfirm: (PaperChoice, String, Boolean) -> Unit
) {
    // ملاحظة جديدة: نافذة بنمط الإعدادات (قائمة جانبية للغلاف والورق ومحتوى في بطاقات)
    if (mode == PickerMode.NEW_NOTE) {
        NewNoteDialog(initial, sizeLocked, onDismiss, onCover, onConfirm)
        return
    }
    var choice by remember { mutableStateOf(initial) }
    var name by remember { mutableStateOf(L("ملاحظة جديدة", "New note")) }
    var atEnd by remember { mutableStateOf(false) }
    var makeDefault by remember { mutableStateOf(false) }
    var sizeMenu by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf(false) }
    val collapsed = remember { mutableStateMapOf<Int, Boolean>() }
    val ratio = choice.ratio()

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.fillMaxWidth(0.92f).widthIn(max = 1040.dp).fillMaxHeight(0.9f),
            shape = RoundedCornerShape(22.dp),
            color = Palette.DrawerBg,
            shadowElevation = 18.dp
        ) {
            Column(Modifier.fillMaxWidth()) {
                // العنوان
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
                Row(Modifier.weight(1f).fillMaxWidth()) {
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
                    // الخيارات والأقسام
                    Column(Modifier.weight(1f).fillMaxHeight()) {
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
                                    Modifier.clip(RoundedCornerShape(12.dp)).background(PillBg)
                                        .border(1.dp, Palette.Divider, RoundedCornerShape(12.dp))
                                ) {
                                    OrientationButton(portrait = true, selected = !choice.landscape) { choice = choice.copy(landscape = false) }
                                    OrientationButton(portrait = false, selected = choice.landscape) { choice = choice.copy(landscape = true) }
                                }
                            }
                            // لون الورقة
                            Box(Modifier.weight(1f)) {
                                PaperColorRow(choice.color, { choice = choice.copy(color = it) }, { picker = true })
                            }
                        }
                        Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.Divider))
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
                                    Text(if (closed) "▸" else "▾", fontSize = 14.sp, color = Palette.GoldDeep)
                                    Spacer(Modifier.width(8.dp))
                                    Text(cat.title(), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Palette.NavyText)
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
                                                        if (ratio > 1f) 108.dp else (140.dp * ratio).coerceAtMost(108.dp), sel
                                                    )
                                                }
                                                Spacer(Modifier.height(6.dp))
                                                Text(
                                                    k.label(), fontSize = 13.sp, textAlign = TextAlign.Center,
                                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                                                    color = if (sel) Palette.GoldDeep else Palette.TextPrimary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.Divider))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onPdf != null) {
                        TextButton(onClick = { onPdf(atEnd) }) { Text(L("إضافة ملف PDF…", "Add PDF file…"), color = Palette.NavyText) }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text(L("إلغاء", "Cancel"), color = Palette.TextSecondary) }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (makeDefault || mode == PickerMode.DEFAULT) Templates.saveDefault(choice)
                            onConfirm(choice, name, atEnd)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Palette.Navy)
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
        Modifier.clip(RoundedCornerShape(18.dp)).background(PillBg)
            .border(1.dp, Palette.Divider, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 9.dp)
    ) { Text(label, fontSize = 14.sp, color = Palette.TextPrimary, fontWeight = FontWeight.Medium) }
}

/** خلفية زر الحجم وأزرار الاتجاه: أبيض في النهاري، وسطح داكن في الداكن كي يبقى النص مقروءًا. */
private val PillBg: Color get() = if (ThemeState.light) Color.White else Color(0xFF262A33)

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


/** غلاف المستند وقالب صفحاته الجديدة، بنافذة «ملاحظة جديدة» نفسها. */
@Composable
fun NotebookSettingsDialog(entry: DocEntry, onDismiss: () -> Unit) {
    var spec: CoverSpec? = null
    NewNoteDialog(
        initial = Templates.choiceFor(entry.id), sizeLocked = false, onDismiss = onDismiss,
        onCover = { spec = it },
        onConfirm = { choice, name, _ ->
            spec?.let { AppController.setCover(entry.id, it) }
            AppController.setPaper(entry.id, choice)
            val n = name.trim()
            if (n.isNotEmpty() && n != entry.name) AppController.rename(entry.id, n)
            onDismiss()
        },
        entry = entry
    )
}

/** ملاحظة جديدة بنفس هوية نافذة الإعدادات: قائمة جانبية (معاينة، الاسم، الغلاف، الورق، إنشاء) ومحتوى بطاقات. */
@Composable
private fun NewNoteDialog(
    initial: PaperChoice,
    sizeLocked: Boolean,
    onDismiss: () -> Unit,
    onCover: ((CoverSpec) -> Unit)?,
    onConfirm: (PaperChoice, String, Boolean) -> Unit,
    /** مستند موجود: النافذة نفسها لتعديل غلافه وورقه الافتراضي. */
    entry: DocEntry? = null
) {
    var choice by remember { mutableStateOf(initial) }
    val draft = remember { CoverDraft(entry?.coverSpec() ?: CoverSpec(Covers.DEFAULT_STYLE, Covers.colors[1])) }
    var confirmed by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf(0) }  // 0 الغلاف، 1 الورق
    var name by remember { mutableStateOf(entry?.name ?: L("ملاحظة جديدة", "New note")) }
    var makeDefault by remember { mutableStateOf(false) }
    var sizeMenu by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf(false) }
    val ratio = choice.ratio()

    val previewEntry = coverPreviewEntry(draft.toSpec(), name, entry)
    val confirm = {
        if (makeDefault) Templates.saveDefault(choice)
        confirmed = true
        onCover?.invoke(draft.toSpec())
        draft.cleanup(draft.toSpec().image)
        onConfirm(choice, name, false)
    }
    val title = if (entry != null) L("الغلاف والورق", "Cover & paper") else L("ملاحظة جديدة", "New note")
    val nameField: @Composable () -> Unit = {
        OutlinedTextField(
            value = name, onValueChange = { name = it }, singleLine = true,
            label = { Text(L("الاسم", "Name")) }, modifier = Modifier.fillMaxWidth()
        )
    }
    val coverNav: @Composable (Modifier) -> Unit = { m ->
        Box(m) {
            NewNoteNavRow(page == 0, L("الغلاف", "Cover"), draft.label(), { page = 0 }) {
                CoverArt(draft.toSpec(), null, Modifier.width(22.dp))
            }
        }
    }
    val paperNav: @Composable (Modifier) -> Unit = { m ->
        Box(m) {
            NewNoteNavRow(
                page == 1, L("الورق", "Paper"),
                Templates.labelOf(choice.kind) + " · " + Templates.sizeOf(choice.size).label, { page = 1 }
            ) {
                PaperPreview(choice.kind, choice.color, ratio, if (ratio > 1f) 30.dp else 21.dp, selected = false)
            }
        }
    }
    val confirmButton: @Composable () -> Unit = {
        Button(
            onClick = confirm,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Palette.Navy)
        ) { Text(if (entry != null) L("حفظ", "Save") else L("إنشاء", "Create"), fontSize = 15.sp, fontWeight = FontWeight.Bold) }
    }
    val body: @Composable () -> Unit = {
        if (page != 0) Text(
            if (entry != null) L("القالب الافتراضي للصفحات الجديدة في هذا المستند", "Default template for new pages in this document")
            else L("مقاس الصفحات ولونها وقالبها", "Page size, colour and template"),
            fontSize = 13.sp, color = Palette.TextSecondary, modifier = Modifier.padding(top = 2.dp, bottom = 6.dp)
        )
        if (page == 0) {
            CoverEditorContent(draft, name, entry, showPage = entry != null && entry.type == DocType.PDF && !entry.isMap)
        } else {
            GroupLabel(L("الصفحة", "Page"))
            SettingsGroup {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically
                ) {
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
                        Row(
                            Modifier.clip(RoundedCornerShape(12.dp)).background(PillBg)
                                .border(1.dp, Palette.Divider, RoundedCornerShape(12.dp))
                        ) {
                            OrientationButton(portrait = true, selected = !choice.landscape) { choice = choice.copy(landscape = false) }
                            OrientationButton(portrait = false, selected = choice.landscape) { choice = choice.copy(landscape = true) }
                        }
                    }
                    Box(Modifier.weight(1f)) {
                        PaperColorRow(choice.color, { choice = choice.copy(color = it) }, { picker = true })
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.Divider))
                Row(
                    Modifier.fillMaxWidth().clickable { makeDefault = !makeDefault }.padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    androidx.compose.material3.Checkbox(checked = makeDefault, onCheckedChange = { makeDefault = it })
                    Text(L("اجعله القالب الافتراضي", "Make it the default"), fontSize = 14.sp, color = Palette.TextPrimary)
                }
            }
            Templates.categories.forEach { cat ->
                GroupLabel(cat.title())
                SettingsGroup {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top
                    ) {
                        cat.kinds.forEach { k ->
                            val sel = k.id == choice.kind
                            Column(
                                Modifier.width(118.dp).clip(RoundedCornerShape(12.dp))
                                    .background(if (sel) Palette.GoldSoft else Color.Transparent)
                                    .clickable { choice = choice.copy(kind = k.id) }
                                    .padding(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(Modifier.height(146.dp), contentAlignment = Alignment.Center) {
                                    PaperPreview(
                                        k.id, choice.color, ratio,
                                        if (ratio > 1f) 102.dp else (140.dp * ratio).coerceAtMost(102.dp), sel
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                FitText(
                                    k.label(), fontSize = 13.sp, textAlign = TextAlign.Center,
                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                                    color = if (sel) Palette.GoldDeep else Palette.TextPrimary
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    OriginDialog(onDismiss = { if (!confirmed) draft.cleanup(entry?.coverImage ?: ""); onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) { close ->
        Surface(
            Modifier.fillMaxWidth(0.94f).widthIn(max = 1040.dp).fillMaxHeight(0.92f),
            shape = RoundedCornerShape(24.dp),
            color = Palette.Background
        ) {
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                if (maxWidth < 600.dp) {
                    // الهاتف: المعاينة في الأعلى والخيارات تحتها في عمود واحد
                    Column(Modifier.fillMaxSize()) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp, top = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(title, fontFamily = Fonts.Display, fontWeight = FontWeight.Bold, fontSize = 22.sp,
                                color = Palette.NavyText, modifier = Modifier.weight(1f))
                            CloseButton(close)
                        }
                        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
                            Box(
                                Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(16.dp)).background(Palette.Surface)
                                    .border(1.dp, Palette.Divider, RoundedCornerShape(16.dp)).padding(vertical = 16.dp),
                                contentAlignment = Alignment.Center
                            ) { CoverStickerBoard(draft, previewEntry, if (page == 0) coverPreviewWidth(draft) else 104.dp, enabled = page == 0) }
                            Spacer(Modifier.height(10.dp))
                            nameField()
                            Spacer(Modifier.height(10.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                coverNav(Modifier.weight(1f)); paperNav(Modifier.weight(1f))
                            }
                            if (page != 0) Spacer(Modifier.height(6.dp))
                            body()
                            Spacer(Modifier.height(20.dp))
                        }
                        Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.Divider))
                        Box(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) { confirmButton() }
                    }
                } else Row(Modifier.fillMaxSize()) {
                    // القائمة الجانبية
                    Column(Modifier.width(260.dp).fillMaxHeight().background(Palette.Surface).padding(horizontal = 12.dp, vertical = 16.dp)) {
                        Text(
                            title, fontFamily = Fonts.Display, fontWeight = FontWeight.Bold,
                            fontSize = 22.sp, color = Palette.NavyText, modifier = Modifier.padding(start = 8.dp, bottom = 12.dp)
                        )
                        // المعاينة: الدفتر كما سيظهر في المكتبة
                        Box(
                            Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(16.dp)).background(Palette.Background)
                                .border(1.dp, Palette.Divider, RoundedCornerShape(16.dp)).padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CoverStickerBoard(draft, previewEntry, minOf(maxWidth * (if (draft.stickers.isEmpty()) 0.8f else 1f), (maxHeight - if (draft.stickers.isEmpty()) 0.dp else 44.dp).coerceAtLeast(60.dp) * 0.95f * Covers.ASPECT), enabled = page == 0)
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        nameField()
                        Spacer(Modifier.height(12.dp))
                        coverNav(Modifier.fillMaxWidth())
                        paperNav(Modifier.fillMaxWidth())
                        Spacer(Modifier.height(14.dp))
                        confirmButton()
                    }
                    Box(Modifier.width(1.dp).fillMaxHeight().background(Palette.Divider))
                    // المحتوى
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 24.dp, end = 14.dp, top = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (page == 0) L("الغلاف", "Cover") else L("الورق", "Paper"),
                                fontFamily = Fonts.Display, fontWeight = FontWeight.Bold,
                                fontSize = 24.sp, color = Palette.TextPrimary, modifier = Modifier.weight(1f)
                            )
                            CloseButton(close)
                        }
                        Column(
                            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                                .padding(start = 24.dp, end = 24.dp, bottom = 28.dp)
                        ) { body() }
                    }
                }
                UndoBarHost(Modifier.align(Alignment.BottomCenter), bottom = 76.dp, inDialog = true)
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

/** صف في القائمة الجانبية بنمط أقسام الإعدادات: صورة مصغّرة، العنوان والاختيار الحالي، وشريط عند التحديد. */
@Composable
private fun NewNoteNavRow(on: Boolean, title: String, value: String, onClick: () -> Unit, thumb: @Composable () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().padding(vertical = 1.dp).clip(shape)
            .background(if (on) Palette.NavySoft else Color.Transparent)
            .semantics { contentDescription = title }
            .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) { thumb() }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = if (on) Palette.NavyText else Palette.TextPrimary)
            Text(value, fontSize = 12.sp, color = Palette.TextSecondary, maxLines = 1)
        }
        if (on) Box(Modifier.size(width = 3.dp, height = 18.dp).clip(RoundedCornerShape(2.dp)).background(Palette.Gold))
    }
}
