package com.hamishnotes.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** ما يملأ الشاشة تحت التبويبات: المكتبة (null)، أو مستند، أو مستندان متجاوران. يمسك الجلسة نفسها، ولو أُغلق تبويبها. */
internal class Screen(val first: DocSession?, val second: DocSession?)

/** صورة شاشة مستند كما تُركت. [top]: أسفل شريط أدواته؛ ما فوقه يُعرض حيًّا متى وُجد. */
internal class Still(val image: ImageBitmap, val top: Float)

/** حالة الانتقال الجاري. */
private class Switching(first: Any) {
    var key: Any = first
    /** الصورة المعروضة فوق كل شيء، ولمن هي. */
    var cover by mutableStateOf<Still?>(null)
    var coverOf: Any? = null
    /** تلاشي الشاشة القديمة: جديد مع كل انتقال، فالقديمة ظاهرة كاملة من أول إطار. */
    var alpha = Animatable(1f)
    val layers = HashMap<Any, GraphicsLayer>()
}

/**
 * الانتقال بين الشاشات بلا فراغ ولا انتظار:
 *  - للجديدة صورة محفوظة ([still]): تظهر فورًا، وتُبنى الشاشة الحية تحتها ثم تحل محلها دون أن يتغير شيء
 *  - بلا صورة: القديمة تبقى ظاهرة، والجديدة تُجهَّز تحتها، ثم تحل محلها مرة واحدة
 * لا يتداخل نصّا مستندين، ولا تظهر خلفية ولا صفحة ضبابية بينهما.
 *
 * @param of ما يميّز الشاشة: تغيّره وحده انتقال
 * @param ready اكتملت الشاشة الجديدة (حالة تُراقَب)
 * @param limitMs أقصى انتظار لها قبل أن تظهر كما هي (بلا صورة)
 * @param fadeMs تلاشي القديمة بعد جهوز الجديدة؛ 0 = تبديل مباشر
 * @param settleMs ما تحتاجه الجديدة بعد جهوزها وهي تحت صورتها
 * @param onLeavingAlpha ظهور القديمة في كل إطار (للاختبارات)
 * @param leave قبل أن تُزال القديمة: طبقة رسمها لأخذ صورتها
 */
@Composable
internal fun <T> SwitchHost(
    target: T, of: (T) -> Any, ready: (T) -> Boolean, limitMs: (from: T, to: T) -> Long, fadeMs: (from: T, to: T) -> Int,
    still: (T) -> Still? = { null }, leave: suspend (T, GraphicsLayer) -> Unit = { _, _ -> },
    settleMs: (T) -> Long = { 0L }, onLeavingAlpha: (Float) -> Unit = {},
    content: @Composable (T) -> Unit
) {
    var shown by remember { mutableStateOf(target) }
    val now by rememberUpdatedState(target)
    val sw = remember { Switching(of(target)) }
    val id = of(target)
    val moving = of(shown) != id
    if (sw.key != id) {
        sw.key = id
        sw.alpha = Animatable(1f)
        val s = if (moving) still(target) else null
        if (s != null || !moving) {
            sw.cover = s
            sw.coverOf = id
        }
    }
    val alpha = sw.alpha
    val cover = sw.cover
    val covered = cover != null && sw.coverOf == id
    // الشاشة نفسها بمحتوى جديد (تقسيم الشاشة مثلًا): بلا انتقال
    if (!moving) SideEffect { shown = target }
    LaunchedEffect(id) {
        if (of(shown) != id) {
            val from = shown
            val layer = sw.layers[of(from)]
            if (sw.coverOf == id && sw.cover != null) {
                // الصورة على الشاشة أولًا، ثم العمل الثقيل: صورة القديمة وبناء الجديدة
                withFrameNanos { }
                withFrameNanos { }
                if (layer != null) leave(from, layer)
            } else {
                if (layer != null && sw.cover == null) leave(from, layer)
                withTimeoutOrNull(limitMs(from, now)) { snapshotFlow { ready(now) }.first { it } }
                // إطار تُرسم فيه الجديدة تحت القديمة
                withFrameNanos { }
                withFrameNanos { }
                val ms = fadeMs(from, now)
                if (ms > 0) alpha.animateTo(0f, tween(ms))
                sw.cover = null
            }
            shown = now
        }
        if (sw.cover != null) {
            withTimeoutOrNull(COVER_LIMIT_MS) { snapshotFlow { ready(now) }.first { it } }
            delay(settleMs(now))
            withFrameNanos { }
            withFrameNanos { }
            sw.cover = null
        }
    }
    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            // لمسة على الشاشة الجديدة: تظهر الحية فورًا
            awaitPointerEventScope {
                while (true) {
                    awaitPointerEvent(PointerEventPass.Initial)
                    if (sw.cover != null && of(shown) == of(now)) sw.cover = null
                }
            }
        }
    ) {
        // مع الصورة لا تُبنى الجديدة قبل أن تظهر الصورة: بناؤها يشغل الخيط الرئيسي
        for (s in if (!moving) listOf(target) else if (covered) listOf(shown) else listOf(target, shown)) key(of(s)) {
            val leaving = moving && s === shown
            val layer = rememberGraphicsLayer()
            DisposableEffect(layer) {
                val k = of(s)
                sw.layers[k] = layer
                onDispose { if (sw.layers[k] === layer) sw.layers.remove(k) }
            }
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer {
                        this.alpha = if (leaving) alpha.value else 1f
                        if (leaving) onLeavingAlpha(alpha.value)
                    }
                    .drawWithContent {
                        layer.record { this@drawWithContent.drawContent() }
                        drawLayer(layer)
                    }
                    // القديمة صورة فقط: لا كتابة ولا نقر عليها
                    .then(if (leaving) Modifier.pointerInput(Unit) {
                        awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
                    } else Modifier)
            ) { content(s) }
        }
        if (cover != null) {
            // شريط الأدوات الحي (للقديمة أو للجديدة) أحدث من صورته
            val live = !moving || shown.let { of(it) != LIBRARY }
            Canvas(Modifier.fillMaxSize().graphicsLayer { this.alpha = if (covered) 1f else alpha.value }.testTag("still")) {
                clipRect(top = if (live) cover.top else 0f) { drawImage(cover.image) }
            }
        }
    }
}

/** أطول بقاء للصورة فوق شاشة لم تكتمل. */
private const val COVER_LIMIT_MS = 2500L

/**
 * آخر صورة لكل نوت مفتوحة، أُخذت لحظة تركها. في الذاكرة فقط وبحد ثابت.
 * لا تُعرض إلا إن كان كل ما يظهر في النوت كما كان: كتابتها وصفحاتها وموضعها والمظهر والمقاس.
 */
internal object TabPictures {
    private class Entry(val still: Still, val sign: List<Any?>) {
        val bytes get() = still.image.width.toLong() * still.image.height * 4L
    }

    private val map = LinkedHashMap<DocSession, Entry>(8, 0.75f, true)
    internal var maxBytes = (Runtime.getRuntime().maxMemory() / 8L).coerceAtMost(64L * 1024L * 1024L)

    private class Same(private val o: Any?) {
        override fun equals(other: Any?) = other is Same && other.o === o
        override fun hashCode() = System.identityHashCode(o)
    }

    fun sign(s: DocSession): List<Any?> {
        val c = AppController
        return listOf(
            Same(s.annotations), Same(s.images), Same(s.texts), Same(s.notes), Same(s.tapes), Same(s.marks), Same(s.pdf?.pages),
            s.bookmarks.toList(), s.scale, s.panX, s.listState.firstVisibleItemIndex, s.listState.firstVisibleItemScrollOffset,
            s.drawerOpen, s.summaryOpen, s.searchOpen, c.nightPages, c.focusMode, c.readOnly, ThemeState.theme,
            I18n.lang, UiPrefs.toolbarScale, c.appContext.resources.configuration.run { listOf(screenWidthDp, screenHeightDp, densityDpi) }
        )
    }

    /** [sign]: حالة النوت قبل أخذ الصورة. */
    fun put(s: DocSession, still: Still, sign: List<Any?>) {
        map[s] = Entry(still, sign)
        val it = map.entries.iterator()
        var sum = map.values.sumOf { e -> e.bytes }
        while (sum > maxBytes && it.hasNext()) {
            sum -= it.next().value.bytes
            it.remove()
        }
    }

    fun get(s: DocSession): Still? {
        val e = map[s] ?: return null
        if (s.status is SessionStatus.Ready && !AppController.isLockedNow(s.id) && AppController.library.any { it.id == s.id } && e.sign == sign(s)) return e.still
        map.remove(s)
        return null
    }

    fun drop(s: DocSession) { map.remove(s) }

    fun clear() = map.clear()

    val size get() = map.size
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
internal fun ScreenHost(target: Screen, content: @Composable (Screen) -> Unit) {
    val top = remember { floatArrayOf(0f) }
    Box(Modifier.fillMaxSize().onGloballyPositioned { top[0] = it.boundsInWindow().top }) { ScreenSwitcher(target, { top[0] }, content) }
}

@Composable
private fun ScreenSwitcher(target: Screen, hostTop: () -> Float, content: @Composable (Screen) -> Unit) = SwitchHost(
    target,
    of = { it.first ?: LIBRARY },
    still = { sc -> sc.first?.takeIf { sc.second == null }?.let { TabPictures.get(it) } },
    // المكبّرة: الجزء الظاهر يُرسم بدقة الشاشة بعد الصفحة بلحظة
    settleMs = { sc -> if ((sc.first?.scale ?: 1f) > SHARP_MIN_RATIO) 350L else 0L },
    leave = { sc, layer ->
        val s = sc.first
        // أُغلقت أو لم تكتمل بعد: لا صورة
        if (s != null && sc.second == null && !s.isMap && s.pdf != null && s.screenReady() && !s.listState.isScrollInProgress && layer.size.width > 0) {
            try {
                val sign = TabPictures.sign(s)
                TabPictures.put(s, Still(layer.toImageBitmap(), (s.pagesViewport.top - hostTop()).coerceAtLeast(0f)), sign)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                TabPictures.drop(s)
            }
        }
    },
    ready = { (it.first?.screenReady() ?: true) && (it.second?.screenReady() ?: true) },
    limitMs = { from, _ ->
        val id = from.first?.id
        val c = AppController
        when {
            // من المكتبة: صفحة الفتح السريعة تكفي
            id == null -> 200L
            // قُفل أو حُذف: لا يبقى ظاهرًا
            c.library.none { it.id == id } || c.isLockedNow(id) -> 0L
            else -> 500L
        }
    },
    fadeMs = { from, to -> if (from.first == null || to.first == null) 120 else 0 },
    content = content
)
