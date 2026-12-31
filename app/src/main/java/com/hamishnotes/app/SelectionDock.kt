package com.hamishnotes.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** الشريط السفلي للتحديد في الشاشات الضيقة: ما يأخذه من أسفل المكتبة، كي ترتفع فوقه الرسائل والنوافذ العائمة. */
internal object SelectionDockState {
    var space by mutableStateOf(0.dp)
}

/** إجراءات التحديد في شريط عائم أسفل الشاشة: كلها ظاهرة بعرض متساوٍ ودون تمرير. */
@Composable
internal fun SelectionDock(
    visible: Boolean,
    enabled: Boolean,
    /** لا مواضيع في المحدد: «مفضلة» و«نسخة» للمستندات فقط. */
    docsOnly: Boolean,
    onOpen: () -> Unit,
    canOpen: Boolean,
    onShare: () -> Unit,
    onFavorite: () -> Unit,
    onMove: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    var height by remember { mutableStateOf(0.dp) }
    val space = if (visible) height else 0.dp
    SideEffect { SelectionDockState.space = space }
    DisposableEffect(Unit) { onDispose { SelectionDockState.space = 0.dp } }
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = slideInVertically(tween(Motion.ENTER, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(220)),
        exit = slideOutVertically(tween(Motion.EXIT, easing = FastOutLinearInEasing)) { it } + fadeOut(tween(160))
    ) {
        val shape = RoundedCornerShape(20.dp)
        Row(
            Modifier.fillMaxWidth().onSizeChanged { height = with(density) { it.height.toDp() } }
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 14.dp)
                .shadow(10.dp, shape).clip(shape).background(DlgColors.card).border(1.dp, DlgColors.border, shape)
                // اللمس بين الأزرار لا يصل إلى المستندات تحت الشريط
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val cell = Modifier.weight(1f)
            SelAction(R.drawable.ph_book, L("فتح", "Open"), enabled && canOpen, onOpen, modifier = cell)
            SelAction(R.drawable.ph_export, L("مشاركة", "Share"), enabled, onShare, modifier = cell)
            SelAction(R.drawable.ph_star, L("مفضلة", "Favorite"), enabled && docsOnly, onFavorite, modifier = cell)
            SelAction(R.drawable.ph_folder, L("نقل", "Move"), enabled, onMove, modifier = cell)
            SelAction(R.drawable.ph_copy, L("نسخة", "Duplicate"), enabled && docsOnly, onDuplicate, modifier = cell)
            Box(Modifier.padding(horizontal = 2.dp).width(1.dp).height(34.dp).background(DlgColors.border))
            SelAction(R.drawable.ph_trash, L("حذف", "Delete"), enabled, onDelete, danger = true, modifier = cell)
        }
    }
}

/** هوامش القائمة مع مساحة متحركة في نهايتها: تُقرأ عند القياس فقط، فلا يُعاد تركيب المكتبة أثناء الحركة. */
internal class DockPadding(private val base: PaddingValues, private val extra: State<Dp>) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection) = base.calculateLeftPadding(layoutDirection)
    override fun calculateRightPadding(layoutDirection: LayoutDirection) = base.calculateRightPadding(layoutDirection)
    override fun calculateTopPadding() = base.calculateTopPadding()
    override fun calculateBottomPadding() = base.calculateBottomPadding() + extra.value
}
