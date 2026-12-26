package com.hamishnotes.app

import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import kotlin.math.roundToInt

/** أشكال أغلفة الدفاتر: الكعب والزخرفة حول الاسم. */
object Covers {
    enum class Spine { FULL, NONE, GROOVE, SOFT, CLOTH, CORNERS, FLAT }
    enum class Deco { DOUBLE, SHORT, DIAMOND, FRAME, TWO, STITCH, NONE, LABEL, BAND, RIBBON }
    class Style(val id: Int, val spine: Spine, val deco: Deco, val label: () -> String)

    val styles = listOf(
        Style(0, Spine.FULL, Deco.DOUBLE) { L("كلاسيكي", "Classic") },
        Style(1, Spine.FULL, Deco.SHORT) { L("عصري", "Modern") },
        Style(2, Spine.FULL, Deco.DIAMOND) { L("معيّن", "Diamond") },
        Style(3, Spine.FULL, Deco.FRAME) { L("إطار", "Frame") },
        Style(4, Spine.FULL, Deco.TWO) { L("بين خطين", "Ruled") },
        Style(5, Spine.FULL, Deco.STITCH) { L("مخيط", "Stitched") },
        Style(6, Spine.NONE, Deco.TWO) { L("ناعم", "Plain") },
        Style(7, Spine.GROOVE, Deco.TWO) { L("أخدود", "Groove") },
        Style(8, Spine.SOFT, Deco.TWO) { L("ظل", "Shadow") },
        Style(9, Spine.CLOTH, Deco.TWO) { L("قماشي", "Cloth") },
        Style(10, Spine.CORNERS, Deco.TWO) { L("قماشي بزوايا", "Cloth & corners") },
        Style(11, Spine.FLAT, Deco.NONE) { L("مسطّح", "Flat") },
        Style(12, Spine.FLAT, Deco.LABEL) { L("بملصق", "Label") },
        Style(13, Spine.FLAT, Deco.BAND) { L("بشريط مطاطي", "Elastic band") },
        Style(14, Spine.FLAT, Deco.RIBBON) { L("بفاصل", "Bookmark") }
    )

    /** التصميم الافتراضي للمستندات التي لم يُختر لها غلاف. */
    const val DEFAULT_STYLE = 11

    /** ألوان الأغلفة. */
    val colors = listOf(
        0xFF1265DB, 0xFF24406E, 0xFF33373F, 0xFF2F5D50, 0xFF5E7D63, 0xFF2F7A7A,
        0xFF7A2E3B, 0xFF6B4A7A, 0xFFC8664A, 0xFFE8806C, 0xFFD9A53A, 0xFFC9B48E,
        0xFFFBBF2E, 0xFFE8523A, 0xFF2D5B8C, 0xFF353535
    ).map { it.toInt() }

    /**
     * كل الأغلفة بالمقاس نفسه: وجه الغلاف 164×214 وحدة (مع حافة الأوراق في التصاميم الكلاسيكية)،
     * وهامش M يمينه وأسفله يُرسم فيه ظل الغلاف المسطّح. فلا يختلف حجم غلاف عن آخر.
     */
    const val M = 16f
    const val BOX_W = 164f + M
    const val BOX_H = 214f + M
    const val ASPECT = BOX_W / BOX_H

    /** مصدر الغلاف. */
    const val KIND_DESIGN = 0
    const val KIND_IMAGE = 1
    const val KIND_PAGE = 2

    /** خيارات غلاف الصورة والصفحة. */
    const val F_TITLE = 1
    const val F_SPINE = 2
    const val F_DARKEN = 4
    const val F_WHOLE = 8
    const val DEFAULT_FLAGS = F_TITLE or F_SPINE or F_DARKEN

    /** التصاميم المتاحة فوق الصورة: سادة، شريط مطاطي، فاصل. */
    val imageStyles = listOf(11, 13, 14)

    fun style(id: Int) = styles.getOrElse(if (id < 0) DEFAULT_STYLE else id) { styles[DEFAULT_STYLE] }
}

/** غلاف المستند كاملًا: التصميم واللون، أو صورة، أو صفحة من الـ PDF. */
data class CoverSpec(
    val style: Int = -1,
    val color: Int = 0,
    val kind: Int = Covers.KIND_DESIGN,
    val image: String = "",
    val flags: Int = Covers.DEFAULT_FLAGS,
    val page: Int = 0,
    val stickers: List<CoverSticker> = emptyList()
)

fun DocEntry.coverSpec() = CoverSpec(coverStyle, coverColor, coverKind, coverImage, coverFlags, coverPage, stickers)

fun DocEntry.withCover(c: CoverSpec) = copy(
    coverStyle = c.style, coverColor = c.color, coverKind = c.kind, coverImage = c.image, coverFlags = c.flags, coverPage = c.page,
    stickers = if (c.kind == Covers.KIND_PAGE) emptyList() else c.stickers
)

private fun Color.darker(f: Float = 0.86f) = Color(red * f, green * f, blue * f, alpha)

/**
 * غلاف دفتر مرسوم: الغلاف الأمامي، وتحته حافة الأوراق والغلاف الخلفي (سُمك الدفتر).
 * الكعب على اليسار بزوايا مستديرة قليلًا، وجهة الفتح أكثر استدارة. title = null للمعاينات الصغيرة.
 */
@Composable
fun CoverArt(styleId: Int, color: Color, title: String?, modifier: Modifier = Modifier) =
    CoverArt(CoverSpec(styleId, color.toArgb()), title, modifier)

@Composable
fun CoverArt(
    spec: CoverSpec, title: String?, modifier: Modifier = Modifier, fallback: androidx.compose.ui.graphics.ImageBitmap? = null,
    /** ما بين الغلاف والاسم (الملصقات): يُقص منه مكان الاسم، فيظهر فيه الغلاف نفسه. */
    under: (@Composable () -> Unit)? = null
) {
    val st = Covers.style(spec.style)
    // fallback: صورة تُعرض ما دامت صورة الغلاف غير موجودة (مثل أول صفحة من ملف لم يُستورد بعد)
    val img = if (spec.kind != Covers.KIND_DESIGN) rememberCoverImage(spec.image) ?: fallback else null
    // صورة لم تُحمَّل بعد أو حُذفت: يظهر الغلاف المسطّح بلونه
    val kind = if (img == null) Covers.KIND_DESIGN else spec.kind
    val color = if (spec.color != 0) Color(spec.color) else Color(Covers.colors[1])
    val flags = spec.flags
    BoxWithConstraints(modifier.aspectRatio(Covers.ASPECT)) {
        val u = maxWidth / Covers.BOX_W
        val light = ThemeState.light
        Canvas(Modifier.fillMaxSize()) {
            val s = size.width / Covers.BOX_W
            val flat = kind != Covers.KIND_DESIGN || spec.kind != Covers.KIND_DESIGN || st.spine == Covers.Spine.FLAT
            drawSoftShadow(s, if (flat) 11f else 18f, light)
            when {
                img != null && kind != Covers.KIND_DESIGN -> drawImageCover(st, img, s, flags, kind == Covers.KIND_PAGE)
                else -> drawCover(if (spec.kind != Covers.KIND_DESIGN) Covers.style(Covers.DEFAULT_STYLE) else st, color, s)
            }
        }
        val showTitle = !title.isNullOrBlank() && when (kind) {
            Covers.KIND_DESIGN -> true
            Covers.KIND_IMAGE -> flags and Covers.F_TITLE != 0
            else -> false
        }
        val name = remember { mutableStateOf<TextLayoutResult?>(null) }
        val nameAt = remember { mutableStateOf(Offset.Zero) }
        if (under != null) {
            val plate = showTitle && StickerSet.labelOnTop(spec.style, kind)
            Box(Modifier.matchParentSize().then(if (!showTitle) Modifier else Modifier.drawWithContent {
                val s = size.width / Covers.BOX_W
                val hole = if (plate) labelPlate(s) else name.value?.let { nameHole(it, nameAt.value, s) }
                if (hole == null) drawContent()
                else clipPath(Path().apply { addRoundRect(hole) }, ClipOp.Difference) { this@drawWithContent.drawContent() }
            })) { under() }
        }
        if (showTitle) {
            val onImage = kind == Covers.KIND_IMAGE
            val left = if (onImage) (if (flags and Covers.F_SPINE != 0) 34f else 18f) else coverLeft(st)
            val inset = if (st.deco == Covers.Deco.FRAME || st.deco == Covers.Deco.STITCH || st.deco == Covers.Deco.BAND) 30f else 18f
            val deco = if (onImage && st.deco == Covers.Deco.LABEL) Covers.Deco.NONE else st.deco
            val centerY = when (deco) {
                Covers.Deco.TWO -> 206f - 48f
                Covers.Deco.DOUBLE -> 206f - 35f
                Covers.Deco.SHORT -> 206f - 45f
                Covers.Deco.DIAMOND -> 206f - 35f
                Covers.Deco.FRAME, Covers.Deco.STITCH -> 206f - 37f
                Covers.Deco.LABEL -> 58f
                Covers.Deco.NONE, Covers.Deco.BAND, Covers.Deco.RIBBON -> 214f - 36f
            }
            val fs = (if (title!!.length < 15) 14f else 11f) * u.value
            val onLabel = deco == Covers.Deco.LABEL
            val dark = !onImage && (onLabel || color.luminance() > 0.55f)
            Text(
                title, color = if (dark) Color(0xFF1E2A44) else Color.White, fontSize = fs.sp, lineHeight = (fs * 1.2f).sp,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = if (deco == Covers.Deco.DIAMOND || onLabel) TextAlign.Center else TextAlign.End,
                style = if (onImage) TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 1f), 6f)) else TextStyle.Default,
                onTextLayout = { if (under != null) name.value = it },
                modifier = Modifier.align(Alignment.TopStart)
                    .offset(x = u * (if (onLabel) left + 6f else left), y = u * centerY - (fs * 0.62f).dp)
                    .width(u * (164f - left - inset - if (onLabel) 12f else 0f))
                    .onPlaced { if (under != null) nameAt.value = it.positionInParent() }
            )
        }
    }
}

/** بطاقة الاسم في «بملصق». */
private fun labelPlate(s: Float) = RoundRect(Rect(Offset(34f * s, 34f * s), Size(112f * s, 48f * s)), CornerRadius(5f * s))

/** مكان الكلمات المكتوبة فعلًا (لا عرض السطر كله) بهامش صغير. */
private fun nameHole(t: TextLayoutResult, at: Offset, s: Float): RoundRect? {
    if (t.lineCount == 0) return null
    val l = t.getLineLeft(0); val r = t.getLineRight(0)
    if (r - l < 1f) return null
    return RoundRect(
        Rect(
            at.x + maxOf(0f, l) - 3f * s, at.y + t.getLineTop(0) - 1f * s,
            at.x + minOf(t.size.width.toFloat(), r) + 3f * s, at.y + t.getLineBottom(0) + 1f * s
        ), CornerRadius(4f * s)
    )
}

private fun coverLeft(st: Covers.Style) = when (st.spine) {
    Covers.Spine.NONE, Covers.Spine.SOFT -> 22f
    Covers.Spine.CLOTH, Covers.Spine.CORNERS -> 52f
    Covers.Spine.FLAT -> 34f
    else -> 38f
}

private fun DrawScope.drawCover(st: Covers.Style, fill: Color, s: Float) {
    if (st.spine == Covers.Spine.FLAT) { drawFlatCover(st, fill, s); return }
    val w = 164f * s; val h = 206f * s
    val rL = 7f * s; val rR = 22f * s
    fun shape(x: Float, y: Float, ww: Float, hh: Float) = Path().apply {
        addRoundRect(
            RoundRect(
                x, y, x + ww, y + hh,
                topLeftCornerRadius = CornerRadius(rL), topRightCornerRadius = CornerRadius(rR),
                bottomRightCornerRadius = CornerRadius(rR), bottomLeftCornerRadius = CornerRadius(rL)
            )
        )
    }
    val sp = fill.darker()
    // ظل ناعم تحت الدفتر
    // الغلاف الخلفي ثم حافة الأوراق
    drawPath(shape(0f, 8f * s, w, h), sp.darker(0.82f))
    drawPath(shape(0f, 5f * s, w - 2f * s, h), Color(0xFFF4EFE3))
    for (k in listOf(1.6f, 3.2f)) {
        drawLine(Color(0x1A000000), Offset(24f * s, h + k * s), Offset(w - rR, h + k * s), strokeWidth = 0.7f * s)
    }
    // الغلاف الأمامي
    val cover = shape(0f, 0f, w, h)
    drawPath(cover, fill)
    drawPath(
        cover, Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.22f), 0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.16f),
            start = Offset.Zero, end = Offset(w, h)
        )
    )
    val spineGrad = { x0: Float, x1: Float ->
        Brush.horizontalGradient(
            0f to Color.Black.copy(alpha = 0.10f), 0.7f to Color.White.copy(alpha = 0.10f), 1f to Color.Black.copy(alpha = 0.28f),
            startX = x0, endX = x1
        )
    }
    clipPath(cover) {
        when (st.spine) {
            Covers.Spine.FULL -> {
                drawRect(sp, size = Size(24f * s, h))
                drawRect(spineGrad(0f, 24f * s), size = Size(24f * s, h))
                drawRect(
                    Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.22f), Color.Transparent), 24f * s, 34f * s),
                    topLeft = Offset(24f * s, 0f), size = Size(10f * s, h)
                )
                drawLine(Color.White.copy(alpha = 0.25f), Offset(24.5f * s, 0f), Offset(24.5f * s, h), strokeWidth = s)
            }
            Covers.Spine.GROOVE -> {
                drawRect(Color.Black.copy(alpha = 0.10f), size = Size(14f * s, h))
                drawLine(Color.Black.copy(alpha = 0.18f), Offset(14f * s, 0f), Offset(14f * s, h), strokeWidth = s)
                drawLine(Color.White.copy(alpha = 0.22f), Offset(15f * s, 0f), Offset(15f * s, h), strokeWidth = s)
            }
            Covers.Spine.SOFT -> drawRect(spineGrad(0f, 18f * s), size = Size(18f * s, h))
            Covers.Spine.CLOTH, Covers.Spine.CORNERS -> {
                val cloth = Color(0x8C1F2340)
                drawRect(cloth, size = Size(40f * s, h))
                drawRect(spineGrad(0f, 40f * s), size = Size(40f * s, h))
                drawLine(Color.White.copy(alpha = 0.3f), Offset(40f * s, 0f), Offset(40f * s, h), strokeWidth = s)
                if (st.spine == Covers.Spine.CORNERS) {
                    drawPath(Path().apply { moveTo(w, 0f); lineTo(w, 34f * s); lineTo(w - 34f * s, 0f); close() }, cloth)
                    drawPath(Path().apply { moveTo(w, h); lineTo(w, h - 34f * s); lineTo(w - 34f * s, h); close() }, cloth)
                }
            }
            Covers.Spine.NONE, Covers.Spine.FLAT -> {}
        }
    }
    drawPath(cover, Color(0x1F000000), style = Stroke(s))
    // الزخرفة حول الاسم
    val ink = Color.White
    val left = coverLeft(st) * s
    val right = w - 18f * s
    fun line(y: Float, a: Float, x0: Float = left, x1: Float = right, width: Float = s) =
        drawLine(ink.copy(alpha = a), Offset(x0, y), Offset(x1, y), strokeWidth = width, cap = StrokeCap.Round)
    when (st.deco) {
        Covers.Deco.TWO -> { line(h - 66f * s, 0.55f); line(h - 30f * s, 0.55f) }
        Covers.Deco.DOUBLE -> { line(h - 58f * s, 0.7f); line(h - 54f * s, 0.4f) }
        Covers.Deco.SHORT -> line(h - 62f * s, 1f, right - 26f * s, right, 2.5f * s)
        Covers.Deco.DIAMOND -> {
            val m = (left + right) / 2; val y = h - 56f * s
            line(y, 0.6f, left, m - 7f * s); line(y, 0.6f, m + 7f * s, right)
            rotate(45f, Offset(m, y)) { drawRect(ink, Offset(m - 3f * s, y - 3f * s), Size(6f * s, 6f * s)) }
        }
        Covers.Deco.FRAME -> {
            drawRoundRect(
                ink.copy(alpha = 0.45f), Offset(34f * s, 10f * s), Size(w - 44f * s, h - 20f * s),
                CornerRadius(14f * s), style = Stroke(s)
            )
            line(h - 56f * s, 0.45f, 44f * s, right - 8f * s)
        }
        Covers.Deco.STITCH -> {
            val p = Path().apply {
                moveTo(36f * s, 9f * s); lineTo(w - 24f * s, 9f * s)
                quadraticTo(w - 10f * s, 9f * s, w - 10f * s, 23f * s)
                lineTo(w - 10f * s, h - 23f * s)
                quadraticTo(w - 10f * s, h - 9f * s, w - 24f * s, h - 9f * s)
                lineTo(36f * s, h - 9f * s)
            }
            drawPath(p, ink.copy(alpha = 0.6f), style = Stroke(1.3f * s, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f * s, 4f * s))))
            line(h - 56f * s, 0.5f, 44f * s, right - 8f * s)
        }
        else -> {}
    }
}

/**
 * غلاف مسطّح: لون واحد، وكعب أغمق على اليسار، وظل طويل مائل نحو الأسفل واليمين.
 * الظل يُرسم خارج حدود الرسم قليلًا ويتلاشى.
 */
private fun DrawScope.drawFlatCover(st: Covers.Style, fill: Color, s: Float) {
    val w = 164f * s; val h = 214f * s
    val cover = flatFace(s)
    drawPath(cover, fill)
    val dark = fill.darker(0.84f)
    val sw = 16f * s
    clipPath(cover) {
        drawRect(dark, size = Size(sw, h))
        drawLine(Color.White.copy(alpha = 0.18f), Offset(sw + 0.8f * s, 0f), Offset(sw + 0.8f * s, h), strokeWidth = 1.2f * s)
        // ظل خفيف داخل الغلاف يكمل الظل الطويل
        drawRect(
            Brush.linearGradient(
                0f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.08f),
                start = Offset(w * 0.3f, h * 0.3f), end = Offset(w, h)
            ), size = Size(w, h)
        )
        drawFlatDeco(st, fill, dark, w, h, s)
    }
}

/** وجه الغلاف المسطّح: الكعب على اليسار بزوايا صغيرة، وجهة الفتح أكثر استدارة. */
private fun flatFace(s: Float) = Path().apply {
    val rL = 3f * s; val rR = 11f * s
    addRoundRect(
        RoundRect(
            0f, 0f, 164f * s, 214f * s,
            topLeftCornerRadius = CornerRadius(rL), topRightCornerRadius = CornerRadius(rR),
            bottomRightCornerRadius = CornerRadius(rR), bottomLeftCornerRadius = CornerRadius(rL)
        )
    )
}

/**
 * ظل خفيف جدًا تحت الغلاف ويمينه قليلًا، لكل أنواع الأغلفة. ناعم ورمادي في الوضع النهاري،
 * ولا يكاد يُرى في الليلي. يُرسم داخل هامش الغلاف فلا يغيّر مقاسه.
 */
private fun DrawScope.drawSoftShadow(s: Float, radius: Float, light: Boolean) {
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = if (light) 0x2E0F192D else 0x55000000
        maskFilter = android.graphics.BlurMaskFilter(7f * s, android.graphics.BlurMaskFilter.Blur.NORMAL)
    }
    drawIntoCanvas {
        it.nativeCanvas.drawRoundRect(2f * s, 4f * s, 164f * s + 2f * s, 214f * s + 4f * s, radius * s, radius * s, paint)
    }
}

/** غلاف من صورة (مقصوصة مسبقًا بمقاس الوجه) أو من صفحة PDF. */
private fun DrawScope.drawImageCover(st: Covers.Style, img: ImageBitmap, s: Float, flags: Int, page: Boolean) {
    val w = 164f * s; val h = 214f * s
    val face = flatFace(s)
    clipPath(face) {
        val iw = img.width.toFloat(); val ih = img.height.toFloat()
        if (page) {
            drawRect(Color.White, size = Size(w, h))
            if (flags and Covers.F_WHOLE != 0) {
                // الصفحة كاملة في الوسط
                val k = minOf(w / iw, h / ih)
                val dw = iw * k; val dh = ih * k
                drawImage(img, IntOffset.Zero, IntSize(img.width, img.height),
                    IntOffset(((w - dw) / 2).roundToInt(), ((h - dh) / 2).roundToInt()), IntSize(dw.roundToInt(), dh.roundToInt()),
                    filterQuality = FilterQuality.High)
            } else {
                // تملأ الغلاف: يبقى أعلى الصفحة ويسارها (حيث العنوان غالبًا)، ويُقص الباقي
                val k = maxOf(w / iw, h / ih)
                val sw = (w / k).coerceAtMost(iw); val sh = (h / k).coerceAtMost(ih)
                drawImage(img, IntOffset.Zero, IntSize(sw.roundToInt(), sh.roundToInt()),
                    IntOffset.Zero, IntSize(w.roundToInt(), h.roundToInt()), filterQuality = FilterQuality.High)
            }
        } else {
            drawImage(img, IntOffset.Zero, IntSize(img.width, img.height), IntOffset.Zero, IntSize(w.roundToInt(), h.roundToInt()),
                filterQuality = FilterQuality.High)
            if (flags and Covers.F_DARKEN != 0 && flags and Covers.F_TITLE != 0) {
                drawRect(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.6f), startY = 0f, endY = h), size = Size(w, h))
            }
        }
        if (flags and Covers.F_SPINE != 0) {
            val sw = 16f * s
            drawRect(Color.Black.copy(alpha = 0.24f), size = Size(sw, h))
            drawLine(Color.White.copy(alpha = 0.3f), Offset(sw + 0.8f * s, 0f), Offset(sw + 0.8f * s, h), strokeWidth = 1.2f * s)
        }
        if (!page && st.deco != Covers.Deco.LABEL) drawFlatDeco(st, Color(0xFF2D5B8C), Color(0xFF1E2430), w, h, s)
    }
    drawPath(face, Color(0x1F000000), style = Stroke(s))
}

private fun DrawScope.drawFlatDeco(st: Covers.Style, fill: Color, dark: Color, w: Float, h: Float, s: Float) {
    val sw = 16f * s
        when (st.deco) {
            Covers.Deco.LABEL -> {
                drawRoundRect(Color(0xFFF7F3EA), Offset(sw + 18f * s, 34f * s), Size(w - sw - 36f * s, 48f * s), CornerRadius(5f * s))
                drawRoundRect(
                    Color(0x22000000), Offset(sw + 22f * s, 38f * s), Size(w - sw - 44f * s, 40f * s),
                    CornerRadius(3f * s), style = Stroke(0.8f * s)
                )
            }
            Covers.Deco.BAND -> {
                val x = w - 22f * s
                drawRect(dark.darker(0.8f), Offset(x, 0f), Size(7f * s, h))
                drawRect(Color.White.copy(alpha = 0.12f), Offset(x, 0f), Size(1.4f * s, h))
            }
            Covers.Deco.RIBBON -> {
                val x = w - 46f * s
                val rib = Path().apply {
                    moveTo(x, 0f); lineTo(x + 14f * s, 0f); lineTo(x + 14f * s, 52f * s)
                    lineTo(x + 7f * s, 45f * s); lineTo(x, 52f * s); close()
                }
                drawPath(rib, Color(0xFFE8523A).takeIf { fill.red < 0.8f || fill.green > 0.6f } ?: Color(0xFF2D5B8C))
                drawPath(rib, Color.Black.copy(alpha = 0.12f), style = Stroke(0.8f * s))
            }
            else -> {}
        }
    }
