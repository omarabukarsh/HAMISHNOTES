package com.hamishnotes.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * الرسائل المنبثقة بألوان البرنامج: بطاقة داكنة في الوضع الليلي وفاتحة في النهاري،
 * وأيقونة حسب النوع. الرسالة الجديدة تحل محل القديمة فورًا (لا طابور).
 */
/** عدد النوافذ المفتوحة التي فيها مضيف رسائل خاص بها؛ المضيف الرئيسي يسكت ما دامت مفتوحة. */
object DialogMessages {
    var hosts by mutableStateOf(0)
}

/** inDialog: مضيف داخل نافذة منبثقة كي تظهر رسائلها (مثل «تراجع») فوق النافذة وتُلمس. */
@Composable
fun AppMessageHost(modifier: Modifier = Modifier, bottom: Dp = 16.dp, inDialog: Boolean = false) {
    val c = AppController
    if (inDialog) DisposableEffect(Unit) {
        DialogMessages.hosts++
        onDispose { DialogMessages.hosts-- }
    }
    // seq يميّز رسالتين بالنص نفسه كي تبدأ مدة الثانية من جديد
    var current by remember { mutableStateOf<Pair<Int, AppMsg>?>(null) }
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        var seq = 0
        c.messages.collect { m ->
            if (!inDialog && DialogMessages.hosts > 0) return@collect
            current = ++seq to m
            visible = true
        }
    }
    val cur = current
    LaunchedEffect(cur?.first) {
        val m = cur?.second ?: return@LaunchedEffect
        delay(
            when {
                m.action != null -> 5000L
                m.kind == MsgKind.ERROR -> 6000L
                m.kind == MsgKind.TIP -> 4000L
                else -> 2500L
            }
        )
        visible = false
    }
    Box(modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = bottom), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(
            visible = visible && cur != null,
            enter = fadeIn(tween(Motion.ENTER)) + slideInVertically(tween(Motion.ENTER)) { it / 2 },
            exit = fadeOut(tween(Motion.EXIT)) + slideOutVertically(tween(Motion.EXIT)) { it / 2 }
        ) {
            cur?.let { (id, m) -> MessageCard(id, m) { visible = false } }
        }
    }
}

@Composable
private fun MessageCard(id: Int, m: AppMsg, onDismiss: () -> Unit) {
    val light = ThemeState.light
    val shape = RoundedCornerShape(14.dp)
    val (iconBg, iconFg, glyph) = when (m.kind) {
        MsgKind.DONE -> Triple(if (light) Color(0xFFDCFCE7) else Color(0xFF12351F), if (light) Color(0xFF15803D) else Color(0xFF4ADE80), "✓")
        MsgKind.ERROR -> Triple(if (light) Color(0xFFFEE2E2) else Color(0xFF3A1414), if (light) Color(0xFFB91C1C) else Color(0xFFF87171), "!")
        MsgKind.TIP -> Triple(Lib.accentSoft, Lib.accentDeep, "i")
    }
    // السحب جانبًا يغلق الرسالة
    val dx = remember(id) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    Row(
        Modifier
            .widthIn(max = 560.dp)
            .graphicsLayer { translationX = dx.value }
            .alpha((1f - abs(dx.value) / 600f).coerceIn(0.2f, 1f))
            .pointerInput(id) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        scope.launch {
                            if (abs(dx.value) > 120f) onDismiss() else dx.animateTo(0f, tween(Motion.EXIT))
                        }
                    },
                    onDragCancel = { scope.launch { dx.animateTo(0f) } }
                ) { ch, amount ->
                    ch.consume()
                    scope.launch { dx.snapTo(dx.value + amount) }
                }
            }
            .shadow(if (light) 10.dp else 14.dp, shape)
            .clip(shape)
            .background(Lib.card)
            .border(1.dp, Lib.line, shape)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(iconBg), contentAlignment = Alignment.Center) {
            Text(glyph, color = iconFg, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(12.dp))
        Text(
            m.text, color = Lib.text, fontSize = 15.sp, lineHeight = 20.sp,
            modifier = Modifier.weight(1f, fill = false).padding(vertical = 6.dp)
        )
        Spacer(Modifier.width(8.dp))
        if (m.action != null) {
            Text(
                m.action, color = Lib.accentDeep, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                    m.onAction?.invoke()
                    onDismiss()
                }.padding(horizontal = 10.dp, vertical = 8.dp)
            )
        } else {
            Text(
                "✕", color = Lib.muted, fontSize = 16.sp,
                modifier = Modifier.clip(CircleShape).clickable(onClick = onDismiss).padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }
    }
}
