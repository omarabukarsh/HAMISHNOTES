package com.hamishnotes.app

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyRow
import android.graphics.Bitmap
import android.graphics.Paint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * مسودة الغلاف أثناء تعديله: لكل مصدر قيمه (التصميم، الصورة، الصفحة)، فالتنقل بين
 * التبويبات لا يضيّع ما اختير في غيرها. toSpec() يعطي الغلاف النهائي للمصدر المختار.
 */
class CoverDraft(init: CoverSpec, /** الصفحة تُرسم بعد الاستيراد (لا ملف بعد). */ val pageLater: Boolean = false) {
    var kind by mutableStateOf(init.kind)
    var style by mutableStateOf(if (init.kind == Covers.KIND_DESIGN) Covers.style(init.style).id else Covers.DEFAULT_STYLE)
    var color by mutableStateOf(if (init.color != 0) init.color else Covers.colors[1])
    var image by mutableStateOf(if (init.kind == Covers.KIND_IMAGE) init.image else "")
    var imageStyle by mutableStateOf(if (init.kind == Covers.KIND_IMAGE && init.style in Covers.imageStyles) init.style else Covers.imageStyles[0])
    var imageFlags by mutableStateOf(if (init.kind == Covers.KIND_IMAGE) init.flags else Covers.DEFAULT_FLAGS)
    var pageImage by mutableStateOf(if (init.kind == Covers.KIND_PAGE) init.image else "")
    var pageFlags by mutableStateOf(if (init.kind == Covers.KIND_PAGE) init.flags else Covers.F_SPINE)
    var page by mutableStateOf(if (init.kind == Covers.KIND_PAGE) init.page else 0)
    val stickers = androidx.compose.runtime.mutableStateListOf<CoverSticker>().apply { addAll(init.stickers) }
    /** الملصق المحدد على المعاينة؛ -1 = لا شيء. */
    var picked by mutableStateOf(-1)
    /** صور ملصقات الغلاف المحفوظة: تبقى في القائمة وإن أُزيلت من الغلاف قبل الحفظ. */
    val ownStickers = init.stickers.map { it.key }.filter { it.startsWith(CoverImages.STICKER_IMG) }.distinct()

    fun addSticker(key: String) {
        if (stickers.size >= CoverSticker.LIMIT) return
        val now = toSpec()
        stickers.add(StickerSet.next(key, stickers, StickerSet.labelOnTop(now.style, now.kind)))
        picked = stickers.lastIndex
        StickerStore.used(key)
    }

    fun removeSticker(i: Int) {
        if (i !in stickers.indices) return
        picked = -1
        stickers.removeAt(i)
    }

    fun toSpec(): CoverSpec = when {
        kind == Covers.KIND_IMAGE && image.isNotEmpty() -> CoverSpec(imageStyle, color, Covers.KIND_IMAGE, image, imageFlags, stickers = stickers.toList())
        kind == Covers.KIND_PAGE && (pageImage.isNotEmpty() || pageLater) -> CoverSpec(style, color, Covers.KIND_PAGE, pageImage, pageFlags, page)
        else -> CoverSpec(style, color, stickers = stickers.toList())
    }

    /** يحذف صور المسودة غير المستعملة (عند الإلغاء أو بعد الحفظ)، إلا keep. */
    fun cleanup(keep: String) {
        listOf(image, pageImage).filter { it != keep }.forEach { dropIfUnused(it) }
    }

    /** وصف قصير للمصدر (في القائمة الجانبية). */
    fun label(): String = when (toSpec().kind) {
        Covers.KIND_IMAGE -> L("صورة", "Image")
        Covers.KIND_PAGE -> L("الصفحة ${page + 1}", "Page {1}", page + 1)
        else -> Covers.style(style).label()
    }
}

/** صورة الغلاف لم تعد مستعملة في أي مستند: تُحذف (تبقى إن كانت لمستند محفوظ). */
private fun dropIfUnused(name: String) {
    if (name.isNotEmpty() && name !in CoverImages.pinned && AppController.library.none { it.coverImage == name }) CoverImages.delete(name)
}

/** اختيار مصدر الغلاف: شريط صغير من نصوص فقط. */
@Composable
fun CoverSourceTabs(draft: CoverDraft, showPage: Boolean, modifier: Modifier = Modifier) {
    val items = buildList {
        add(Covers.KIND_DESIGN to L("تصميم", "Design"))
        add(Covers.KIND_IMAGE to L("صورة", "Image"))
        if (showPage) add(Covers.KIND_PAGE to L("الصفحة الأولى", "First page"))
    }
    Row(
        modifier.clip(RoundedCornerShape(12.dp)).background(Palette.Surface)
            .border(1.dp, Palette.Divider, RoundedCornerShape(12.dp)).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        items.forEach { (k, label) ->
            val sel = draft.kind == k
            Box(
                Modifier.clip(RoundedCornerShape(9.dp)).background(if (sel) Palette.Navy else Color.Transparent)
                    .clickable { draft.kind = k }.padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (sel) Color.White else Palette.TextSecondary)
            }
        }
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(18.dp)).background(if (selected) Palette.Gold else Palette.NavySoft)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp)
    ) { Text(label, fontSize = 14.sp, color = if (selected) Color.White else Palette.TextPrimary, fontWeight = FontWeight.Medium) }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 14.sp, color = Palette.TextPrimary, modifier = Modifier.weight(1f))
        Switch(checked, onChange, colors = SwitchDefaults.colors(checkedTrackColor = Palette.Gold))
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Palette.GoldDeep, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
}

/** تبويب «صورة»: اختيار صورة من المعرض وضبطها، وخيارات العنوان والكعب والزخرفة. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CoverImageSection(draft: CoverDraft, title: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var cropSrc by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            cropSrc = withContext(Dispatchers.IO) { CoverImages.decode(ctx, uri) }
            busy = false
            if (cropSrc == null) AppController.say(MsgKind.ERROR, L("تعذر فتح الصورة", "Could not open the image"))
        }
    }
    val pick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    GroupLabel(L("الصورة", "Image"))
    if (draft.image.isEmpty()) {
        SettingsGroup {
            Row(
                Modifier.fillMaxWidth().clickable { pick() }.padding(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.width(64.dp).aspectRatio(Covers.ASPECT).clip(RoundedCornerShape(10.dp)).background(Palette.NavySoft),
                    contentAlignment = Alignment.Center
                ) {
                    if (busy) CircularProgressIndicator(Modifier.size(24.dp), color = Palette.Gold, strokeWidth = 3.dp)
                    else Text("+", fontSize = 26.sp, color = Palette.GoldDeep, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(18.dp))
                Column(Modifier.weight(1f)) {
                    Text(L("اختر صورة", "Choose an image"), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Palette.TextPrimary)
                    Spacer(Modifier.height(4.dp))
                    Text(L("تملأ الصورة الغلاف، وتضبط موضعها بعد اختيارها", "The image fills the cover; you can adjust it after picking"),
                        fontSize = 13.sp, color = Palette.TextSecondary)
                }
            }
        }
    } else {
        SettingsGroup {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val wide = maxWidth > 560.dp
                val toggles: @Composable () -> Unit = {
                    ToggleRow(L("إظهار العنوان", "Show title"), draft.imageFlags and Covers.F_TITLE != 0) {
                        draft.imageFlags = draft.imageFlags xor Covers.F_TITLE
                    }
                }
                Column(Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CoverArt(draft.toSpec(), null, Modifier.width(if (wide) 96.dp else 78.dp))
                        Spacer(Modifier.width(20.dp))
                        Column(Modifier.weight(1f)) {
                            Text(L("صورة الغلاف", "Cover image"), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Palette.TextPrimary)
                            Spacer(Modifier.height(4.dp))
                            Text(L("تملأ الصورة الغلاف، والكعب والعنوان فوقها.", "The image fills the cover; the spine and title sit on top."),
                                fontSize = 13.sp, color = Palette.TextSecondary)
                            Spacer(Modifier.height(12.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Chip(L("تغيير الصورة", "Change image"), true) { pick() }
                                val src = CoverImages.sourceOf(draft.image)
                                if (src.exists()) Chip(L("ضبط القص", "Adjust crop"), false) {
                                    scope.launch { cropSrc = withContext(Dispatchers.IO) { CoverImages.decodeFile(src) } }
                                }
                                Chip(L("إزالة", "Remove"), false) {
                                    dropIfUnused(draft.image); draft.image = ""
                                }
                            }
                        }
                        if (wide) {
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.width(190.dp)) { toggles() }
                        }
                    }
                    if (!wide) { Spacer(Modifier.height(8.dp)); toggles() }
                }
            }
        }
        GroupLabel(L("الزخرفة", "Style"))
        SettingsGroup {
            FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    L("مع غلاف الصورة تتغير الإضافات فقط:", "With an image cover, only the overlays below change:"),
                    fontSize = 14.sp, color = Palette.TextSecondary, modifier = Modifier.align(Alignment.CenterVertically)
                )
                // الكعب أحد خيارات الزخرفة: «سادة» بلا كعب، و«كعب» السادة مع شريط الكعب
                val spine = draft.imageFlags and Covers.F_SPINE != 0
                val plain = Covers.imageStyles[0]
                Chip(L("سادة", "Plain"), draft.imageStyle == plain && !spine) {
                    draft.imageStyle = plain; draft.imageFlags = draft.imageFlags and Covers.F_SPINE.inv()
                }
                Chip(L("كعب", "Spine"), draft.imageStyle == plain && spine) {
                    draft.imageStyle = plain; draft.imageFlags = draft.imageFlags or Covers.F_SPINE
                }
                Covers.imageStyles.drop(1).forEach { id ->
                    Chip(Covers.style(id).label(), draft.imageStyle == id) {
                        draft.imageStyle = id; draft.imageFlags = draft.imageFlags and Covers.F_SPINE.inv()
                    }
                }
            }
        }
    }

    cropSrc?.let { src ->
        CoverCropDialog(
            src, title, darken = draft.imageFlags and Covers.F_DARKEN != 0,
            onDismiss = { cropSrc = null },
            onDone = { out, darken ->
                cropSrc = null
                scope.launch {
                    val name = withContext(Dispatchers.IO) {
                        // الأصل يُحفظ مصغّرًا لإعادة الضبط لاحقًا
                        val k = min(1f, 1600f / max(src.width, src.height))
                        val small = if (k < 1f) Bitmap.createScaledBitmap(src, (src.width * k).roundToInt(), (src.height * k).roundToInt(), true) else src
                        CoverImages.save(out, small)
                    }
                    val old = draft.image
                    draft.image = name
                    draft.imageFlags = if (darken) draft.imageFlags or Covers.F_DARKEN else draft.imageFlags and Covers.F_DARKEN.inv()
                    if (old != name) dropIfUnused(old)
                }
            }
        )
    }
}

/** تبويب «الصفحة الأولى» لملفات PDF: صفحة من الملف غلافًا، تملأه أو تظهر كاملة. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CoverPageSection(draft: CoverDraft, entry: DocEntry?, thumb: androidx.compose.ui.graphics.ImageBitmap? = null) {
    if (entry == null) { CoverPageLater(draft, thumb); return }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val pages = max(1, entry.pageCount)
    fun render(index: Int) {
        busy = true
        scope.launch {
            val name = withContext(Dispatchers.IO) {
                CoverImages.renderPage(AppController.repo.file(entry), index)?.let { CoverImages.save(it) }
            }
            busy = false
            if (name == null) { AppController.say(MsgKind.ERROR, L("تعذر قراءة الصفحة", "Could not read the page")); return@launch }
            val old = draft.pageImage
            draft.pageImage = name; draft.page = index
            if (old != name) dropIfUnused(old)
        }
    }
    LaunchedEffect(Unit) { if (draft.pageImage.isEmpty()) render(draft.page.coerceIn(0, pages - 1)) }

    GroupLabel(L("الصفحة", "Page"))
    SettingsGroup {
        Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(96.dp), contentAlignment = Alignment.Center) {
                if (draft.pageImage.isNotEmpty()) CoverArt(draft.toSpec(), null, Modifier.fillMaxWidth())
                if (busy) CircularProgressIndicator(Modifier.size(28.dp), color = Palette.Gold, strokeWidth = 3.dp)
            }
            Spacer(Modifier.width(20.dp))
            Column(Modifier.weight(1f)) {
                Text(L("صفحة من المستند", "A page of the document"), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Palette.TextPrimary)
                Spacer(Modifier.height(4.dp))
                Text(L("تظهر الصفحة المختارة على غلاف الدفتر في المكتبة.", "The chosen page shows on the notebook cover in the library."),
                    fontSize = 13.sp, color = Palette.TextSecondary)
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("−", false) { if (draft.page > 0 && !busy) render(draft.page - 1) }
                    Text(L("${draft.page + 1} من $pages", "{1} of {2}", draft.page + 1, pages), fontSize = 15.sp, color = Palette.TextPrimary,
                        modifier = Modifier.widthIn(min = 64.dp))
                    Chip("+", false) { if (draft.page < pages - 1 && !busy) render(draft.page + 1) }
                    if (draft.page != 0) Chip(L("الأولى", "First"), false) { if (!busy) render(0) }
                }
            }
        }
    }
    PageFitOptions(draft)
}

/** خيارات غلاف الصفحة: الملاءمة والكعب، في بطاقة. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PageFitOptions(draft: CoverDraft) {
    GroupLabel(L("الملاءمة والكعب", "Fit & spine"))
    SettingsGroup {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(L("الملاءمة:", "Fit:"), fontSize = 14.sp, color = Palette.TextSecondary, modifier = Modifier.align(Alignment.CenterVertically).widthIn(min = 70.dp))
                Chip(L("تملأ الغلاف", "Fill cover"), draft.pageFlags and Covers.F_WHOLE == 0) { draft.pageFlags = draft.pageFlags and Covers.F_WHOLE.inv() }
                Chip(L("الصفحة كاملة", "Whole page"), draft.pageFlags and Covers.F_WHOLE != 0) { draft.pageFlags = draft.pageFlags or Covers.F_WHOLE }
            }
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(L("الكعب:", "Spine:"), fontSize = 14.sp, color = Palette.TextSecondary, modifier = Modifier.align(Alignment.CenterVertically).widthIn(min = 70.dp))
                Chip(L("إظهار", "Show"), draft.pageFlags and Covers.F_SPINE != 0) { draft.pageFlags = draft.pageFlags or Covers.F_SPINE }
                Chip(L("إخفاء", "Hide"), draft.pageFlags and Covers.F_SPINE == 0) { draft.pageFlags = draft.pageFlags and Covers.F_SPINE.inv() }
            }
        }
    }
}

/**
 * نافذة ضبط صورة الغلاف: إطار بمقاس الغلاف فوق الصورة؛ السحب يحرّكها والقرص أو الشريط يكبّرها،
 * مع التدوير والقلب. «استعمال كغلاف» يقص الصورة بمقاس الغلاف (CoverImages.OUT_W×OUT_H).
 */
@Composable
fun CoverCropDialog(src: Bitmap, title: String, darken: Boolean, onDismiss: () -> Unit, onDone: (Bitmap, Boolean) -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(0.92f).widthIn(max = 920.dp).fillMaxHeight(0.9f), shape = RoundedCornerShape(22.dp), color = Palette.Background) {
            CoverCropContent(src, title, darken, onDismiss, onDone)
        }
    }
}

/** محتوى نافذة ضبط الصورة. */
@Composable
fun CoverCropContent(src: Bitmap, title: String, darken: Boolean, onDismiss: () -> Unit, onDone: (Bitmap, Boolean) -> Unit) {
    val img = remember(src) { src.asImageBitmap() }
    var rot by remember { mutableStateOf(0) }
    var flip by remember { mutableStateOf(false) }
    var zoom by remember { mutableStateOf(1f) }
    var off by remember { mutableStateOf(Offset.Zero) }
    var dark by remember { mutableStateOf(darken) }
    var stage by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current

    // الإطار: بنسبة وجه الغلاف، بارتفاع 88% من المساحة
    val fh = min(stage.height * 0.88f, stage.width * 0.9f * 214f / 164f)
    val fw = fh * 164f / 214f
    val iw = if (rot % 180 == 0) src.width else src.height
    val ih = if (rot % 180 == 0) src.height else src.width
    val base = if (fw > 0f) max(fw / iw, fh / ih) else 1f
    val scale = base * zoom
    fun clamp(o: Offset): Offset {
        val mx = max(0f, (iw * scale - fw) / 2f); val my = max(0f, (ih * scale - fh) / 2f)
        return Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my))
    }

    run {
        run {
            Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(L("ضبط صورة الغلاف", "Adjust cover image"), fontFamily = Fonts.Display, fontWeight = FontWeight.Bold,
                        fontSize = 22.sp, color = Palette.TextPrimary, modifier = Modifier.weight(1f))
                    CloseButton(onDismiss)
                }
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF0D0F14))
                        .onSizeChanged { stage = it }
                        .pointerInput(rot, fw) {
                            detectTransformGestures { _, pan, z, _ ->
                                zoom = (zoom * z).coerceIn(1f, 5f)
                                off = clamp(off + pan)
                            }
                        }
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        if (fw <= 0f) return@Canvas
                        val cx = size.width / 2f; val cy = size.height / 2f
                        withTransform({
                            translate(cx + off.x, cy + off.y)
                            rotate(rot.toFloat(), Offset.Zero)
                            scale(if (flip) -scale else scale, scale, Offset.Zero)
                        }) {
                            drawImage(img, dstOffset = IntOffset(-src.width / 2, -src.height / 2), dstSize = IntSize(src.width, src.height), filterQuality = FilterQuality.Medium)
                        }
                        val l = cx - fw / 2f; val t = cy - fh / 2f
                        val r = 11f * fw / 164f
                        val frame = RoundRect(l, t, l + fw, t + fh, CornerRadius(r * 0.25f), CornerRadius(r), CornerRadius(r), CornerRadius(r * 0.25f))
                        // تعتيم ما خارج الإطار
                        drawPath(Path().apply {
                            fillType = PathFillType.EvenOdd
                            addRect(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height)); addRoundRect(frame)
                        }, Color.Black.copy(alpha = 0.6f))
                        if (dark) drawRect(
                            androidx.compose.ui.graphics.Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.6f), startY = t, endY = t + fh),
                            Offset(l, t), Size(fw, fh)
                        )
                        // الكعب وخطوط التقسيم
                        val sw = 16f * fw / 164f
                        drawRect(Color.Black.copy(alpha = 0.22f), Offset(l, t), Size(sw, fh))
                        drawLine(Color.White.copy(alpha = 0.6f), Offset(l + sw, t), Offset(l + sw, t + fh), 1.5f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)))
                        for (k in 1..2) {
                            drawLine(Color.White.copy(alpha = 0.3f), Offset(l + fw * k / 3f, t), Offset(l + fw * k / 3f, t + fh), 1f)
                            drawLine(Color.White.copy(alpha = 0.3f), Offset(l, t + fh * k / 3f), Offset(l + fw, t + fh * k / 3f), 1f)
                        }
                        drawPath(Path().apply { addRoundRect(frame) }, Color.White, style = Stroke(2f * density.density))
                    }
                    if (fw > 0f && title.isNotBlank()) {
                        val fs = 14f * fw / 164f / density.density
                        with(density) {
                            Text(
                                title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = fs.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                                style = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 1f), 6f)),
                                modifier = Modifier.offset {
                                    IntOffset(((stage.width - fw) / 2f + 34f * fw / 164f).roundToInt(), ((stage.height - fh) / 2f + fh * 178f / 214f - fs.sp.toPx() * 0.62f).roundToInt())
                                }.width(((fw * (164f - 34f - 18f) / 164f)).toDp())
                            )
                        }
                    }
                    Text(
                        L("اسحب للتحريك · قرّب بإصبعين للتكبير", "Drag to move · pinch to zoom"), fontSize = 12.sp, color = Color(0xFFDFE5F1),
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp).clip(RoundedCornerShape(12.dp))
                            .background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("−", fontSize = 20.sp, color = Palette.TextPrimary)
                    Slider(
                        zoom, { zoom = it; off = clamp(off) }, valueRange = 1f..5f, modifier = Modifier.weight(1f),
                        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Palette.Gold)
                    )
                    Text("+", fontSize = 20.sp, color = Palette.TextPrimary)
                    ToolBtn(R.drawable.ph_rotate) { rot = (rot + 90) % 360; zoom = 1f; off = Offset.Zero }
                    ToolBtn(R.drawable.ph_flip) { flip = !flip }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(L("تعتيم الأسفل ليظهر العنوان", "Darken bottom for the title"), fontSize = 14.sp, color = Palette.TextPrimary)
                    Spacer(Modifier.width(10.dp))
                    Switch(dark, { dark = it }, colors = SwitchDefaults.colors(checkedTrackColor = Palette.Gold))
                    Spacer(Modifier.weight(1f))
                    Text(
                        L("إلغاء", "Cancel"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Palette.GoldDeep,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onDismiss).padding(horizontal = 18.dp, vertical = 12.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        L("استعمال كغلاف", "Use as cover"), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Palette.Navy).clickable {
                            if (fw > 0f) onDone(cropCover(src, rot, flip, scale, off, fw), dark)
                        }.padding(horizontal = 22.dp, vertical = 12.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ToolBtn(icon: Int, onClick: () -> Unit) {
    Box(
        Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(Palette.NavySoft).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { PhIcon(icon, Palette.TextPrimary, 20.dp) }
}

/** يقص الصورة بمقاس الغلاف كما تظهر داخل الإطار. */
private fun cropCover(src: Bitmap, rot: Int, flip: Boolean, scale: Float, off: Offset, fw: Float): Bitmap {
    val out = Bitmap.createBitmap(CoverImages.OUT_W, CoverImages.OUT_H, Bitmap.Config.ARGB_8888)
    val k = CoverImages.OUT_W / fw
    val m = android.graphics.Matrix().apply {
        postTranslate(-src.width / 2f, -src.height / 2f)
        postScale(if (flip) -scale * k else scale * k, scale * k)
        postRotate(rot.toFloat())
        postTranslate(CoverImages.OUT_W / 2f + off.x * k, CoverImages.OUT_H / 2f + off.y * k)
    }
    android.graphics.Canvas(out).apply {
        drawColor(android.graphics.Color.WHITE)
        drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    }
    return out
}


/** مربع «+ من صورة» في شبكة الملصقات. */
private const val ADD_STICKER = "+add"

/** مستند مؤقت لمعاينة الغلاف كما سيظهر في المكتبة (مع الملصق). */
/** عرض المعاينة في الهاتف: يكبر مع الملصقات ليسهل تحريكها بالإصبع. */
@Composable
fun coverPreviewWidth(draft: CoverDraft): androidx.compose.ui.unit.Dp =
    androidx.compose.animation.core.animateDpAsState(if (draft.stickers.isEmpty() || draft.kind == Covers.KIND_PAGE) 104.dp else 184.dp, label = "cover").value

fun coverPreviewEntry(spec: CoverSpec, name: String, entry: DocEntry? = null): DocEntry =
    (entry ?: DocEntry("", name, DocType.PDF, "", 0, 0, 0, 0, false, 0, isNote = true)).withCover(spec).copy(name = name, locked = false)

/** غلاف «الصفحة الأولى» لعدة ملفات قبل استيرادها: الخيارات فقط، والصفحة تُرسم من كل ملف بعد الاستيراد. */
@Composable
private fun CoverPageLater(draft: CoverDraft, thumb: androidx.compose.ui.graphics.ImageBitmap?) {
    GroupLabel(L("الصفحة", "Page"))
    SettingsGroup {
        Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            CoverArt(draft.toSpec(), null, Modifier.width(78.dp), fallback = thumb)
            Spacer(Modifier.width(20.dp))
            Column(Modifier.weight(1f)) {
                Text(L("الصفحة الأولى من كل ملف", "First page of each file"), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Palette.TextPrimary)
                Spacer(Modifier.height(4.dp))
                Text(L("تُستعمل أول صفحة من كل ملف غلافًا له بعد استيراده.", "Each file's first page becomes its cover after import."),
                    fontSize = 13.sp, color = Palette.TextSecondary)
            }
        }
    }
    PageFitOptions(draft)
}

/**
 * محرر الغلاف الكامل (المصدر، اللون، التصميم، الصورة، الصفحة الأولى، الملصق) بنمط نافذة الإعدادات.
 * يُستعمل في «ملاحظة جديدة» و«الغلاف والورق» واختيار غلاف الملفات المستوردة.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun CoverEditorContent(draft: CoverDraft, title: String, entry: DocEntry?, showPage: Boolean, pageThumb: androidx.compose.ui.graphics.ImageBitmap? = null) {
    CoverSourceTabs(draft, showPage = showPage, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
    when (draft.kind) {
        Covers.KIND_IMAGE -> CoverImageSection(draft, title)
        Covers.KIND_PAGE -> CoverPageSection(draft, entry, pageThumb)
        else -> {
            GroupLabel(L("اللون", "Colour"))
            SettingsGroup {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Covers.colors.chunked(8).forEach { colorRow ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
                        ) {
                            colorRow.forEach { c ->
                                val sel = c == draft.color
                                Box(
                                    Modifier.size(34.dp).clip(CircleShape)
                                        .border(if (sel) 2.dp else 0.dp, if (sel) Palette.Gold else Color.Transparent, CircleShape)
                                        .padding(if (sel) 4.dp else 0.dp)
                                        .clip(CircleShape).background(Color(c))
                                        .clickable { draft.color = c }
                                )
                            }
                        }
                    }
                }
            }
            GroupLabel(L("التصميم", "Design"))
            SettingsGroup {
                BoxWithConstraints(Modifier.padding(12.dp)) {
                    val cols = (maxWidth / 96.dp).toInt().coerceIn(3, 6)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Covers.styles.chunked(cols).forEach { rowStyles ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                rowStyles.forEach { cs ->
                                    val sel = cs.id == draft.style
                                    Column(
                                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                                            .background(if (sel) Palette.GoldSoft else Color.Transparent)
                                            .border(if (sel) 2.dp else 0.dp, if (sel) Palette.Gold else Color.Transparent, RoundedCornerShape(12.dp))
                                            .clickable { draft.style = cs.id }
                                            .padding(10.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        CoverArt(cs.id, Color(draft.color), null, Modifier.fillMaxWidth())
                                        Spacer(Modifier.height(8.dp))
                                        Text(
                                            cs.label(), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                                            color = if (sel) Palette.GoldDeep else Palette.TextPrimary
                                        )
                                    }
                                }
                                repeat(cols - rowStyles.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }
    }
    // ملصق جديد من صورة: يُضاف إلى «ملصقاتي» ويُختار للغلاف
    var waitSticker by remember { mutableStateOf(-1) }
    // آخر ما استُعمل أولًا، بترتيب لحظة فتح النافذة
    val ranks = remember(StickerStore.added) { StickerStore.ranks() }
    val groups = StickerArt.groups.map { g -> StickerStore.shown(g.keys, ranks) { it } }
    // تبويب الملصقات: -1 «ملصقاتي»، ثم مجموعات الرسومات. يبدأ بمجموعة آخر ملصق على الغلاف
    var tabPicked by remember {
        val last = draft.stickers.lastOrNull()?.key
        mutableStateOf(if (last != null && CoverImages.isImageSticker(last)) -1 else StickerArt.groups.indexOfFirst { last in it.keys }.coerceAtLeast(0))
    }
    val stickerPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) { waitSticker = StickerStore.mine.size; StickerStore.addFromUri(uri) }
    }
    val pickSticker = { stickerPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    LaunchedEffect(StickerStore.mine.size) {
        if (waitSticker >= 0 && StickerStore.mine.size > waitSticker) {
            draft.addSticker(CoverImages.STICKER_MINE + StickerStore.mine[0].name)
            tabPicked = -1
            waitSticker = -1
        }
    }
    if (draft.kind != Covers.KIND_PAGE) {
        val count = draft.stickers.size
        val full = count >= CoverSticker.LIMIT
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                GroupLabel(L("الملصقات", "Stickers") + if (full) " · $count / ${CoverSticker.LIMIT}" else if (count > 0) " · $count" else "")
            }
            if (count > 0) Text(
                L("إزالة الكل", "Remove all"), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Palette.GoldDeep,
                modifier = Modifier.padding(top = 8.dp).clip(RoundedCornerShape(8.dp))
                    .clickable { draft.picked = -1; draft.stickers.clear() }.padding(horizontal = 8.dp, vertical = 6.dp)
            )
        }
        // تبويب حُذفت كل ملصقاته يختفي حتى تُستعاد
        val stickerTab = if (tabPicked >= 0 && groups.getOrNull(tabPicked).isNullOrEmpty()) groups.indexOfFirst { it.isNotEmpty() } else tabPicked
        val visible = groups.indices.filter { groups[it].isNotEmpty() }
        val tabs = rememberLazyListState((visible.indexOf(stickerTab) + 1).coerceAtLeast(0))
        LazyRow(
            state = tabs, horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
        ) {
            item { ChoiceChip("★ " + L("ملصقاتي", "My stickers"), stickerTab == -1) { tabPicked = -1 } }
            itemsIndexed(visible) { _, i -> ChoiceChip(StickerArt.groups[i].label(), stickerTab == i) { tabPicked = i } }
        }
        SettingsGroup {
            BoxWithConstraints(Modifier.padding(10.dp)) {
                val cols = (maxWidth / 52.dp).toInt().coerceIn(5, 12)
                Column {
                    // «ملصقاتي»: المرسومة والمقصوصة، و«+» يصنع ملصقًا من صورة
                    val shown = groups.getOrNull(stickerTab)
                        ?: (listOf(ADD_STICKER) + StickerStore.shown(draft.ownStickers + StickerStore.mine.map(StickerStore::idOf), ranks) { it })
                    shown.chunked(cols).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            row.forEach { st ->
                                val times = draft.stickers.count { it.key == st }
                                val sel = times > 0
                                var menu by remember(st) { mutableStateOf(false) }
                                Box(
                                    Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(10.dp))
                                        .background(if (sel) Palette.GoldSoft else if (st == ADD_STICKER) Palette.NavySoft else Color.Transparent)
                                        .border(if (sel) 2.dp else 0.dp, if (sel) Palette.Gold else Color.Transparent, RoundedCornerShape(10.dp))
                                        .combinedClickable(
                                            onLongClick = if (st == ADD_STICKER) null else ({ menu = true })
                                        ) { if (!full) { if (st == ADD_STICKER) pickSticker() else draft.addSticker(st) } }
                                        .alpha(if (full && !sel) 0.4f else 1f),
                                    contentAlignment = Alignment.Center
                                ) {
                                    when {
                                        st == ADD_STICKER -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text("+", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Palette.GoldDeep)
                                            FitText(L("من صورة", "Image"), fontSize = 10.sp, color = Palette.TextSecondary)
                                        }
                                        else -> StickerIcon(st, 42.dp)
                                    }
                                    if (menu) StickerMenu(true, st) { menu = false }
                                    // عدد نسخ هذا الملصق على الغلاف
                                    if (sel) Box(
                                        Modifier.align(Alignment.TopEnd).padding(3.dp).size(16.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Lib.accent),
                                        contentAlignment = Alignment.Center
                                    ) { Text("$times", fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold, color = Color.White) }
                                }
                            }
                            repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
        RestoreStickers(Modifier.padding(top = 8.dp))
    }
}

/**
 * نافذة اختيار غلاف مستقلة (لملفات قبل استيرادها): معاينة ومحرر الغلاف بنمط التطبيق.
 * pageLater: «الصفحة الأولى» متاح دون ملف، وتُرسم الصفحة بعد الاستيراد.
 */
@Composable
fun CoverPickDialog(
    init: CoverSpec, title: String, pageLater: Boolean, onDismiss: () -> Unit,
    heading: String = L("الغلاف", "Cover"),
    pageThumb: androidx.compose.ui.graphics.ImageBitmap? = null,
    onReset: (() -> Unit)? = null,
    onDone: (CoverSpec) -> Unit
) {
    val draft = remember { CoverDraft(init, pageLater = pageLater) }
    var done by remember { mutableStateOf(false) }
    val cancel = { if (!done) draft.cleanup(init.image); onDismiss() }
    val finish = {
        done = true
        val spec = draft.toSpec()
        draft.cleanup(spec.image)
        onDone(spec)
    }
    OriginDialog(onDismiss = cancel, properties = DialogProperties(usePlatformDefaultWidth = false)) { close ->
        Surface(
            Modifier.fillMaxWidth(0.94f).widthIn(max = 1040.dp).fillMaxHeight(0.92f),
            shape = RoundedCornerShape(24.dp), color = Palette.Background
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
              if (maxWidth < 600.dp) {
                // الهاتف: المعاينة في الأعلى والخيارات تحتها
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(heading, fontFamily = Fonts.Display, fontWeight = FontWeight.Bold, fontSize = 22.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, color = Palette.NavyText, modifier = Modifier.weight(1f))
                        CloseButton(close)
                    }
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
                        Box(
                            Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(16.dp)).background(Palette.Surface)
                                .border(1.dp, Palette.Divider, RoundedCornerShape(16.dp)).padding(vertical = 16.dp),
                            contentAlignment = Alignment.Center
                        ) { CoverStickerBoard(draft, coverPreviewEntry(draft.toSpec(), title), coverPreviewWidth(draft), fallback = pageThumb) }
                        CoverEditorContent(draft, title, null, showPage = true, pageThumb = pageThumb)
                        Spacer(Modifier.height(20.dp))
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.Divider))
                    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (onReset != null) androidx.compose.material3.OutlinedButton(
                            onClick = { draft.cleanup(""); done = true; onReset() },
                            modifier = Modifier.weight(1f).height(48.dp), shape = RoundedCornerShape(14.dp)
                        ) { Text(L("الغلاف الموحّد", "Shared cover"), fontSize = 14.sp, color = Palette.TextPrimary) }
                        androidx.compose.material3.Button(
                            onClick = finish, modifier = Modifier.weight(1f).height(48.dp), shape = RoundedCornerShape(14.dp),
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Palette.Navy)
                        ) { Text(L("تم", "Done"), fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                    }
                }
              } else Row(Modifier.fillMaxSize()) {
                // القائمة الجانبية كما في «ملاحظة جديدة»: العنوان والمعاينة والزر
                Column(Modifier.width(260.dp).fillMaxHeight().background(Palette.Surface).padding(horizontal = 12.dp, vertical = 16.dp)) {
                    Text(
                        heading, fontFamily = Fonts.Display, fontWeight = FontWeight.Bold, fontSize = 22.sp, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, color = Palette.NavyText, modifier = Modifier.padding(start = 8.dp, bottom = 12.dp)
                    )
                    Box(
                        Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(16.dp)).background(Palette.Background)
                            .border(1.dp, Palette.Divider, RoundedCornerShape(16.dp)).padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CoverStickerBoard(draft, coverPreviewEntry(draft.toSpec(), title), minOf(maxWidth * (if (draft.stickers.isEmpty()) 0.8f else 1f), (maxHeight - if (draft.stickers.isEmpty()) 0.dp else 44.dp).coerceAtLeast(60.dp) * 0.95f * Covers.ASPECT), fallback = pageThumb)
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    if (onReset != null) {
                        androidx.compose.material3.OutlinedButton(
                            onClick = { draft.cleanup(""); done = true; onReset() },
                            modifier = Modifier.fillMaxWidth().height(44.dp), shape = RoundedCornerShape(14.dp)
                        ) { Text(L("استعمال الغلاف الموحّد", "Use the shared cover"), fontSize = 14.sp, color = Palette.TextPrimary) }
                        Spacer(Modifier.height(8.dp))
                    }
                    androidx.compose.material3.Button(
                        onClick = finish,
                        modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(14.dp),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Palette.Navy)
                    ) { Text(L("تم", "Done"), fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                }
                Box(Modifier.width(1.dp).fillMaxHeight().background(Palette.Divider))
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 14.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(L("الغلاف", "Cover"), fontFamily = Fonts.Display, fontWeight = FontWeight.Bold, fontSize = 24.sp,
                            color = Palette.TextPrimary, modifier = Modifier.weight(1f))
                        CloseButton(close)
                    }
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 28.dp)) {
                        CoverEditorContent(draft, title, null, showPage = true, pageThumb = pageThumb)
                    }
                }
              }
              UndoBarHost(Modifier.align(Alignment.BottomCenter), bottom = 76.dp, inDialog = true)
            }
        }
    }
}
