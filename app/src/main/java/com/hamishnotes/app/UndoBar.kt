package com.hamishnotes.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.delay

/**
 * لوحة التراجع في أسفل الشاشة بعد الحذف: عدّاد 10 ثوانٍ، وزر «تراجع»، وزر إغلاق.
 * الحذف النهائي (onCommit) يحدث عند انتهاء العدّاد أو الإغلاق أو بدء حذف آخر.
 */
object UndoBar {
    const val DURATION_MS = 10_000L
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    class Item(val title: String, val sub: String, val onUndo: () -> Unit, val onCommit: () -> Unit) {
        val startedAt = System.currentTimeMillis()
    }

    var current by mutableStateOf<Item?>(null)
        private set

    /** عدد اللوحات داخل النوافذ المفتوحة: اللوحة الرئيسية تختفي ما دامت إحداها ظاهرة. */
    internal var dialogHosts by mutableStateOf(0)

    fun show(title: String, sub: String, onUndo: () -> Unit, onCommit: () -> Unit = {}) {
        commitNow()
        val item = Item(title, sub, onUndo, onCommit)
        current = item
        // العدّاد مستقل عن الواجهة: ينتهي حتى لو لم تكن اللوحة ظاهرة
        handler.postDelayed({ expireIfDue(item) }, DURATION_MS)
    }

    /** ينهي الحذف المعلّق فورًا (لا تراجع بعده). */
    fun commitNow() {
        val it = current ?: return
        current = null
        runCatching { it.onCommit() }
    }

    fun undo() {
        val it = current ?: return
        current = null
        runCatching { it.onUndo() }
    }

    internal fun expireIfDue(item: Item) {
        if (current === item && System.currentTimeMillis() - item.startedAt >= DURATION_MS) commitNow()
    }
}

/** مكان لوحة التراجع: في الشاشة الرئيسية، وداخل النوافذ (inDialog) لأن النافذة تغطي ما تحتها. */
@Composable
fun UndoBarHost(modifier: Modifier = Modifier, bottom: Dp = 24.dp, inDialog: Boolean = false) {
    if (inDialog) {
        DisposableEffect(Unit) {
            UndoBar.dialogHosts++
            onDispose { UndoBar.dialogHosts-- }
        }
    }
    val item = UndoBar.current
    val visible = item != null && (inDialog || UndoBar.dialogHosts == 0)
    var last by remember { mutableStateOf<UndoBar.Item?>(null) }
    if (item != null) last = item
    val body: @Composable () -> Unit = {
        AnimatedVisibility(
            visible = visible,
            modifier = modifier,
            enter = slideInVertically { it / 2 } + fadeIn(),
            exit = slideOutVertically { it / 2 } + fadeOut()
        ) {
            last?.let { UndoPanel(it, bottom) }
        }
    }
    if (inDialog) {
        // داخل نافذة: اللوحة في أسفل الشاشة نفسها لا فوق محتوى النافذة
        if (visible || last != null) {
            Popup(popupPositionProvider = ScreenBottom, properties = PopupProperties(focusable = false, clippingEnabled = false)) { body() }
        }
    } else body()
}

/** يضع اللوحة في منتصف أسفل الشاشة مهما كان مكان النافذة. */
private object ScreenBottom : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset =
        IntOffset((windowSize.width - popupContentSize.width) / 2, windowSize.height - popupContentSize.height)
}

@Composable
private fun UndoPanel(item: UndoBar.Item, bottom: Dp) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(item) {
        while (UndoBar.current === item) {
            now = System.currentTimeMillis()
            if (now - item.startedAt >= UndoBar.DURATION_MS) {
                UndoBar.expireIfDue(item)
                break
            }
            delay(50)
        }
    }
    val left = (UndoBar.DURATION_MS - (now - item.startedAt)).coerceAtLeast(0)
    val frac = left / UndoBar.DURATION_MS.toFloat()
    val secs = ((left + 999) / 1000).toInt()
    val accent = if (ThemeState.light) Color(0xFF1265DB) else Color(0xFF4D8EF5)
    val soft = if (ThemeState.light) Color(0xFFE3ECFB) else Color(0xFF12264A)
    val deep = if (ThemeState.light) Color(0xFF0E52B4) else Color(0xFF7FB0FF)
    val shape = RoundedCornerShape(18.dp)
    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = bottom), contentAlignment = Alignment.BottomCenter) {
        Row(
            Modifier.widthIn(max = 580.dp).fillMaxWidth().shadow(14.dp, shape).clip(shape)
                .background(DlgColors.card).border(1.dp, DlgColors.border, shape)
                .padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                val track = DlgColors.border
                Canvas(Modifier.fillMaxSize()) {
                    val sw = 3.5.dp.toPx()
                    val d = size.minDimension - sw
                    val tl = Offset((size.width - d) / 2, (size.height - d) / 2)
                    drawArc(track, 0f, 360f, false, tl, Size(d, d), style = Stroke(sw))
                    drawArc(accent, -90f, 360f * frac, false, tl, Size(d, d), style = Stroke(sw, cap = StrokeCap.Round))
                }
                Text("$secs", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = DlgColors.text)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(item.title, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = DlgColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (item.sub.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(item.sub, fontSize = 12.sp, color = DlgColors.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(8.dp))
            Row(
                Modifier.clip(RoundedCornerShape(12.dp)).background(soft).clickable { UndoBar.undo() }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PhIcon(R.drawable.ph_undo, deep, 16.dp)
                Text(L("تراجع", "Undo"), fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = deep)
            }
            Box(
                Modifier.padding(start = 4.dp).size(38.dp).clip(CircleShape).clickable { UndoBar.commitNow() },
                contentAlignment = Alignment.Center
            ) { PhIcon(R.drawable.ph_close, DlgColors.sub, 18.dp, L("إغلاق", "Close")) }
        }
    }
}
