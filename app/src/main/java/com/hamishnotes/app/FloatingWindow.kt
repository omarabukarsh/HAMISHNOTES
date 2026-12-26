package com.hamishnotes.app

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** موضع نافذة عائمة (بالبكسل من أعلى يسار منطقتها؛ null = الموضع الأول) وهل هي مطويّة. */
internal interface FloatingWindowState {
    var pos: Offset?
    var collapsed: Boolean
}

/**
 * نافذة عائمة داخل التطبيق (المؤقت والتسجيل): تُسحب إلى أي مكان، وتلتصق بأقرب حافة،
 * وتنطوي إلى شريحة صغيرة حين يلمس الإصبع الحافة.
 */
@Composable
internal fun BoxScope.FloatingWindow(
    state: FloatingWindowState,
    accent: Color,
    start: Density.(area: IntSize, window: IntSize) -> Offset,
    onPlaced: (Rect) -> Unit = {},
    /** مساحة أسفل المنطقة يشغلها شريط: النافذة ترتفع فوقها وتعود بعد اختفائه. */
    bottomSpace: Dp = 0.dp,
    chip: @Composable () -> Unit,
    panel: @Composable () -> Unit
) {
    val density = LocalDensity.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var size by remember { mutableStateOf(IntSize.Zero) }
    // أثناء السحب: النافذة تتبع الإصبع وقد يخرج جزء منها من الشاشة
    var dragging by remember { mutableStateOf(false) }
    var finger by remember { mutableStateOf(Offset.Zero) }      // النقطة التي أمسكها الإصبع من النافذة
    val placed = remember { arrayOf(IntOffset.Zero) }           // مكان النافذة المرسوم فعلًا
    var settle by remember { mutableStateOf<Job?>(null) }
    var shrinkTarget by remember { mutableStateOf(1f) }
    val shrink by androidx.compose.animation.core.animateFloatAsState(
        shrinkTarget, androidx.compose.animation.core.spring(stiffness = 520f), label = "edgeShrink"
    )
    val fold = rememberFoldAnimation(state.collapsed)
    BoxWithConstraints(Modifier.matchParentSize()) {
        val maxW = constraints.maxWidth.toFloat()
        val lift by androidx.compose.animation.core.animateDpAsState(
            bottomSpace, androidx.compose.animation.core.tween(Motion.ENTER, easing = androidx.compose.animation.core.FastOutSlowInEasing), label = "dockLift"
        )
        val maxH = constraints.maxHeight - with(density) { lift.toPx() }
        val margin = with(density) { 16.dp.toPx() }
        fun clamp(p: Offset) = Offset(
            p.x.coerceIn(0f, (maxW - size.width).coerceAtLeast(0f)),
            p.y.coerceIn(0f, (maxH - size.height).coerceAtLeast(0f))
        )
        val raw = state.pos ?: density.start(IntSize(constraints.maxWidth, maxH.roundToInt()), size)
        val pos = if (dragging) raw else clamp(raw)
        // السحب يعمل في كوروتين قديم: يقرأ الموضع الحالي لا الموضع يوم بدأ الكوروتين
        val livePos by androidx.compose.runtime.rememberUpdatedState(pos)
        if (size != IntSize.Zero) androidx.compose.runtime.SideEffect {
            onPlaced(Rect(pos, Size(size.width.toFloat(), size.height.toFloat())))
        }
        val rightSide = pos.x + size.width / 2f > maxW / 2f
        val shape = RoundedCornerShape(if (state.collapsed) 20.dp else 22.dp)
        Box(
            Modifier.align(AbsoluteAlignment.TopLeft)
                .absoluteOffset { IntOffset(pos.x.roundToInt(), pos.y.roundToInt()).also { placed[0] = it } }
                .onSizeChanged { n ->
                    // فتح الشريحة أو طيّ النافذة: تبقى ملتصقة بالحافة القريبة منها (اليمنى تحتفظ بحافتها اليمنى)
                    val old = size
                    if (old != IntSize.Zero && n.width != old.width && state.pos != null && pos.x + old.width / 2f > maxW / 2f) {
                        state.pos = Offset(pos.x + old.width - n.width, pos.y)
                    }
                    size = n
                }
                .pointerInput(maxW, maxH, size) {
                    detectDragGestures(
                        onDragStart = { at -> dragging = true; finger = at; settle?.cancel(); state.pos = livePos },
                        onDragEnd = {
                            dragging = false
                            shrinkTarget = 1f
                            val cur = state.pos ?: livePos
                            val fx = cur.x + finger.x
                            val fy = cur.y + finger.y
                            val near = 36.dp.toPx()
                            if (fx <= near || fx >= maxW - near) {
                                // الإصبع لمس الحافة: تنطوي في مكانه (بارتفاع الإصبع)، والشريحة لا تخرج من الشاشة
                                val right = fx >= maxW - near
                                val chipH = 40.dp.toPx()
                                state.pos = Offset(if (right) maxW - size.width else 0f, (fy - chipH / 2f).coerceIn(0f, maxH - chipH))
                                state.collapsed = true
                            } else {
                                // بعيدًا عن الحافة: تلتصق بأقرب حافة وهي كاملة داخل الشاشة
                                val y = cur.y.coerceIn(0f, (maxH - size.height).coerceAtLeast(0f))
                                val startX = cur.x
                                val destX = if (fx > maxW / 2f) (maxW - size.width - margin).coerceAtLeast(0f) else margin.coerceAtMost((maxW - size.width).coerceAtLeast(0f))
                                settle = scope.launch {
                                    androidx.compose.animation.core.animate(startX, destX, animationSpec = androidx.compose.animation.core.tween(240, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { v, _ ->
                                        state.pos = Offset(v, y)
                                    }
                                }
                            }
                        },
                        onDragCancel = { dragging = false; shrinkTarget = 1f }
                    ) { ch, _ ->
                        ch.consume()
                        // من مكان النافذة لا بجمع الفروق: Compose يُسقط الحركة إن بقي الإصبع على النقطة نفسها من النافذة
                        val cur = Offset(placed[0].x.toFloat(), placed[0].y.toFloat()) + ch.position - finger
                        state.pos = cur
                        shrinkTarget = edgeShrinkTarget(edgeDistance(cur.x + finger.x, maxW), density.density)
                    }
                }
                .graphicsLayer {
                    val sc = shrink
                    scaleX = sc; scaleY = sc
                    transformOrigin = if (dragging && size.width > 0 && size.height > 0)
                        TransformOrigin((finger.x / size.width).coerceIn(0f, 1f), (finger.y / size.height).coerceIn(0f, 1f))
                    else TransformOrigin(if (rightSide) 1f else 0f, 0.5f)
                }
                .shadow(10.dp, shape)
                .background(Palette.BarBg, shape)
                .border(if (state.collapsed) 2.dp else 1.dp, if (state.collapsed) accent else Palette.BarLine, shape)
                .clip(shape)
                .animateContentSize(foldSizeSpec(), if (rightSide) AbsoluteAlignment.TopRight else AbsoluteAlignment.TopLeft)
        ) {
            Box(
                Modifier
                    .wrapContentSize(if (rightSide) AbsoluteAlignment.TopRight else AbsoluteAlignment.TopLeft, unbounded = true)
                    .graphicsLayer { alpha = fold.content.value }
            ) {
                if (state.collapsed) chip() else panel()
            }
        }
    }
}

/** بُعد الإصبع عن أقرب حافة جانبية للشاشة. */
internal fun edgeDistance(x: Float, width: Float): Float = minOf(x, width - x)

/** تصغير النافذة كلما اقترب الإصبع من الحافة: يبدأ على بعد 150dp ويبلغ 80% عند 36dp. */
internal fun edgeShrinkTarget(dist: Float, density: Float): Float {
    val far = 150f * density
    val near = 36f * density
    val t = ((far - dist) / (far - near)).coerceIn(0f, 1f)
    return 1f - 0.2f * t
}

/**
 * حركة الفتح والإغلاق: حجم البطاقة نفسه يتمدد من الشريحة إلى النافذة (أو ينكمش إليها) بنابض خفيف،
 * والمحتوى الجديد يظهر تدريجيًا: عند الفتح بعد أن يكاد التمدد ينتهي، وعند الإغلاق أثناء الانكماش. لا نبضة بعد الإغلاق.
 */
internal class FoldAnimation {
    val content = androidx.compose.animation.core.Animatable(1f)
}

/** نابض تمدد البطاقة وانكماشها (نحو ثلث ثانية مع تجاوز خفيف). */
internal fun <T> foldSizeSpec() = androidx.compose.animation.core.spring<T>(dampingRatio = 0.72f, stiffness = 380f)

@Composable
internal fun rememberFoldAnimation(collapsed: Boolean): FoldAnimation {
    val f = remember { FoldAnimation() }
    var first by remember { mutableStateOf(true) }
    androidx.compose.runtime.LaunchedEffect(collapsed) {
        if (first) { first = false; return@LaunchedEffect }
        f.content.snapTo(0f)
        f.content.animateTo(1f, androidx.compose.animation.core.tween(200))
    }
    return f
}
