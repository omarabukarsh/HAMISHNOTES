package com.hamishnotes.app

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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** أشكال أغلفة الدفاتر: الكعب والزخرفة حول الاسم. */
object Covers {
    enum class Spine { FULL, NONE, GROOVE, SOFT, CLOTH, CORNERS }
    enum class Deco { DOUBLE, SHORT, DIAMOND, FRAME, TWO, STITCH }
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
        Style(10, Spine.CORNERS, Deco.TWO) { L("قماشي بزوايا", "Cloth & corners") }
    )

    /** ألوان الأغلفة. */
    val colors = listOf(
        0xFF1265DB, 0xFF24406E, 0xFF33373F, 0xFF2F5D50, 0xFF5E7D63, 0xFF2F7A7A,
        0xFF7A2E3B, 0xFF6B4A7A, 0xFFC8664A, 0xFFE8806C, 0xFFD9A53A, 0xFFC9B48E
    ).map { it.toInt() }

    fun style(id: Int) = styles.getOrElse(id) { styles[0] }
}

private fun Color.darker(f: Float = 0.86f) = Color(red * f, green * f, blue * f, alpha)

/**
 * غلاف دفتر مرسوم: الغلاف الأمامي، وتحته حافة الأوراق والغلاف الخلفي (سُمك الدفتر).
 * الكعب على اليسار بزوايا مستديرة قليلًا، وجهة الفتح أكثر استدارة. title = null للمعاينات الصغيرة.
 */
@Composable
fun CoverArt(styleId: Int, color: Color, title: String?, modifier: Modifier = Modifier) {
    val st = Covers.style(styleId)
    // وحدات الرسم بمقياس عرض 164 (الغلاف 164×206 والسُّمك 8)
    BoxWithConstraints(modifier.aspectRatio(164f / 214f)) {
        val u = maxWidth / 164f
        Canvas(Modifier.fillMaxSize()) {
            val s = size.width / 164f
            drawCover(st, color, s)
        }
        if (!title.isNullOrBlank()) {
            val left = when (st.spine) { Covers.Spine.NONE, Covers.Spine.SOFT -> 22f; Covers.Spine.CLOTH, Covers.Spine.CORNERS -> 52f; else -> 38f }
            val inset = if (st.deco == Covers.Deco.FRAME || st.deco == Covers.Deco.STITCH) 26f else 18f
            val centerY = when (st.deco) {
                Covers.Deco.TWO -> 206f - 48f
                Covers.Deco.DOUBLE -> 206f - 35f
                Covers.Deco.SHORT -> 206f - 45f
                Covers.Deco.DIAMOND -> 206f - 35f
                Covers.Deco.FRAME, Covers.Deco.STITCH -> 206f - 37f
            }
            val fs = (if (title.length < 15) 14f else 11f) * u.value
            Text(
                title, color = Color.White, fontSize = fs.sp, lineHeight = (fs * 1.2f).sp,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = if (st.deco == Covers.Deco.DIAMOND) TextAlign.Center else TextAlign.End,
                modifier = Modifier.align(Alignment.TopStart)
                    .offset(x = u * left, y = u * centerY - (fs * 0.62f).dp)
                    .width(u * (164f - left - inset))
            )
        }
    }
}

private fun DrawScope.drawCover(st: Covers.Style, fill: Color, s: Float) {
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
    drawPath(shape(2f * s, 10f * s, w - 4f * s, h), Color(0x220B1020))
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
            Covers.Spine.NONE -> {}
        }
    }
    drawPath(cover, Color(0x1F000000), style = Stroke(s))
    // الزخرفة حول الاسم
    val ink = Color.White
    val left = when (st.spine) { Covers.Spine.NONE, Covers.Spine.SOFT -> 22f; Covers.Spine.CLOTH, Covers.Spine.CORNERS -> 52f; else -> 38f } * s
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
    }
}
