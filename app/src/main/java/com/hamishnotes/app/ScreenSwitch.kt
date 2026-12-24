package com.hamishnotes.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** ما يملأ الشاشة تحت التبويبات: المكتبة (null)، أو مستند، أو مستندان متجاوران. يمسك الجلسة نفسها، ولو أُغلق تبويبها. */
internal class Screen(val first: DocSession?, val second: DocSession?)

/**
 * الانتقال بين الشاشات بلا فراغ: القديمة تبقى ظاهرة كما هي، والجديدة تُجهَّز تحتها، ثم تحل محلها مرة واحدة.
 * لا يتداخل نصّا مستندين، ولا تظهر خلفية ولا صفحة ضبابية بينهما.
 *
 * @param of ما يميّز الشاشة: تغيّره وحده انتقال
 * @param ready اكتملت الشاشة الجديدة (حالة تُراقَب)
 * @param limitMs أقصى انتظار لها قبل أن تظهر كما هي
 * @param fadeMs تلاشي القديمة بعد جهوز الجديدة؛ 0 = تبديل مباشر
 */
@Composable
internal fun <T> SwitchHost(
    target: T, of: (T) -> Any, ready: (T) -> Boolean, limitMs: (from: T, to: T) -> Long, fadeMs: (from: T, to: T) -> Int,
    content: @Composable (T) -> Unit
) {
    var shown by remember { mutableStateOf(target) }
    val alpha = remember { Animatable(1f) }
    val now by rememberUpdatedState(target)
    val moving = of(shown) != of(target)
    // الشاشة نفسها بمحتوى جديد (تقسيم الشاشة مثلًا): بلا انتقال
    if (!moving) SideEffect { shown = target }
    LaunchedEffect(of(target)) {
        alpha.snapTo(1f)
        if (of(shown) == of(now)) return@LaunchedEffect
        withTimeoutOrNull(limitMs(shown, now)) { snapshotFlow { ready(now) }.first { it } }
        // إطار تُرسم فيه الجديدة تحت القديمة
        withFrameNanos { }
        withFrameNanos { }
        val ms = fadeMs(shown, now)
        if (ms > 0) alpha.animateTo(0f, tween(ms))
        shown = now
    }
    Box(Modifier.fillMaxSize()) {
        for (s in if (moving) listOf(target, shown) else listOf(target)) key(of(s)) {
            val leaving = moving && s === shown
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer { this.alpha = if (leaving) alpha.value else 1f }
                    // القديمة صورة فقط: لا كتابة ولا نقر عليها
                    .then(if (leaving) Modifier.pointerInput(Unit) {
                        awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
                    } else Modifier)
            ) { content(s) }
        }
    }
}

/** المستند جاهز للظهور: كل صفحة ظاهرة رُسمت بوضوحها. */
internal fun DocSession.screenReady(): Boolean = when (status) {
    is SessionStatus.Loading -> false
    is SessionStatus.Failed -> true
    is SessionStatus.Ready -> isMap || listState.layoutInfo.visibleItemsInfo.let { l -> l.isNotEmpty() && l.all { it.index in sharpPages } }
}

private const val LIBRARY = "library"

/** المكتبة والمستندات المفتوحة. */
@Composable
internal fun ScreenHost(target: Screen, content: @Composable (Screen) -> Unit) = SwitchHost(
    target,
    of = { it.first ?: LIBRARY },
    ready = { (it.first?.screenReady() ?: true) && (it.second?.screenReady() ?: true) },
    limitMs = { from, _ ->
        val id = from.first?.id
        val c = AppController
        when {
            // من المكتبة: صفحة الفتح السريعة تكفي
            id == null -> 250L
            // قُفل أو حُذف: لا يبقى ظاهرًا
            c.library.none { it.id == id } || c.isLockedNow(id) -> 0L
            else -> 900L
        }
    },
    fadeMs = { from, to -> if (from.first == null || to.first == null) 140 else 0 },
    content = content
)
