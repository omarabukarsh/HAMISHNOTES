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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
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

/**
 * صورة شاشة مستند كما تُركت. [top]: أسفل شريط أدواته؛ ما فوقه يُعرض حيًّا متى وُجد.
 * [behindBar]: الشريط عائم والصفحات خلفه، فالصورة تملأ الشاشة ويبقى الشريط الحي فوقها.
 * [shrink]: 1 بدقتها الكاملة، وإلا فقد قُسم عرضها وارتفاعها عليه (تُعرض بحجم الشاشة).
 */
internal class Still(val image: ImageBitmap, val top: Float, val shrink: Int = 1, val behindBar: Boolean = false) : Cover

/** حالة الانتقال الجاري. */
private class Switching(first: Any) {
    var key: Any = first
    /** الصورة المعروضة فوق كل شيء، ولمن هي. */
    var cover by mutableStateOf<Cover?>(null)
    /** تُجهَّز نسختها السريعة الآن: لا تُبنى شاشتها قبل أن تظهر. */
    var asking by mutableStateOf<Any?>(null)
    /** لمس المستخدم الغطاء: تُبنى الشاشة الآن. */
    var hurry by mutableStateOf(false)
    var coverOf: Any? = null
    /** تلاشي الشاشة القديمة: جديد مع كل انتقال، فالقديمة ظاهرة كاملة من أول إطار. */
    var alpha = Animatable(1f)
    val layers = HashMap<Any, GraphicsLayer>()
}

/**
 * الانتقال بين الشاشات بلا فراغ ولا انتظار:
 *  - للجديدة صورة محفوظة ([still]): تظهر فورًا، وتُبنى الشاشة الحية تحتها ثم تحل محلها دون أن يتغير شيء
 *  - بلا صورة: نسخة سريعة من صفحتها ([quick]) بدل الصورة، إن أمكنت
 *  - بلا هذه ولا تلك: القديمة تبقى ظاهرة، والجديدة تُجهَّز تحتها، ثم تحل محلها مرة واحدة
 * لا يتداخل نصّا مستندين، ولا تظهر خلفية ولا صفحة ضبابية بينهما.
 *
 * @param of ما يميّز الشاشة: تغيّره وحده انتقال
 * @param ready اكتملت الشاشة الجديدة (حالة تُراقَب)
 * @param limitMs أقصى انتظار لها قبل أن تظهر كما هي (بلا صورة)
 * @param fadeMs تلاشي القديمة بعد جهوز الجديدة؛ 0 = تبديل مباشر
 * @param quick يجهّز نسخة سريعة في الخلفية، أو null إن لم تُمكن لهذه الشاشة
 * @param pauseMs مع الغطاء: ما ينتظره بعد آخر ضغطة قبل بناء الشاشة، فالتنقل السريع يبني الأخيرة وحدها
 * @param onShown اكتمل الانتقال وزال الغطاء
 * @param settleMs ما تحتاجه الجديدة بعد جهوزها وهي تحت صورتها
 * @param onLeavingAlpha ظهور القديمة في كل إطار (للاختبارات)
 * @param leave قبل أن تُزال القديمة: طبقة رسمها لأخذ صورتها
 */
@Composable
internal fun <T> SwitchHost(
    target: T, of: (T) -> Any, ready: (T) -> Boolean, limitMs: (from: T, to: T) -> Long, fadeMs: (from: T, to: T) -> Int,
    still: (T) -> Cover? = { null }, quick: (T) -> (suspend () -> Cover?)? = { null }, pauseMs: Long = 0L,
    leave: suspend (T, GraphicsLayer) -> Unit = { _, _ -> }, onShown: (T) -> Unit = {},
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
        sw.asking = if (moving && s == null && quick(target) != null) id else null
        sw.hurry = false
    }
    val alpha = sw.alpha
    val cover = sw.cover
    val covered = cover != null && sw.coverOf == id
    val asking = sw.asking == id
    var origin by remember { mutableStateOf(Offset.Zero) }
    // الشاشة نفسها بمحتوى جديد (تقسيم الشاشة مثلًا): بلا انتقال
    if (!moving) SideEffect { shown = target }
    LaunchedEffect(id) {
        if (of(shown) != id) {
            val from = shown
            val layer = sw.layers[of(from)]
            if (sw.asking == id) {
                val q = withTimeoutOrNull(QUICK_LIMIT_MS) { quick(now)?.invoke() }
                if (q != null) {
                    sw.coverOf = id
                    sw.cover = q
                }
                sw.asking = null
            }
            if (sw.coverOf == id && sw.cover != null) {
                // الصورة على الشاشة أولًا، ثم العمل الثقيل: صورة القديمة وبناء الجديدة
                withFrameNanos { }
                withFrameNanos { }
                if (pauseMs > 0) withTimeoutOrNull(pauseMs) { snapshotFlow { sw.hurry }.first { it } }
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
        onShown(now)
    }
    Box(
        Modifier.fillMaxSize().onGloballyPositioned { origin = it.boundsInWindow().topLeft }.pointerInput(Unit) {
            // لمسة على الشاشة الجديدة: تظهر الحية فورًا
            awaitPointerEventScope {
                while (true) {
                    awaitPointerEvent(PointerEventPass.Initial)
                    if (sw.cover != null) { if (of(shown) == of(now)) sw.cover = null else sw.hurry = true }
                }
            }
        }
    ) {
        // مع الصورة لا تُبنى الجديدة قبل أن تظهر الصورة: بناؤها يشغل الخيط الرئيسي
        for (s in if (!moving) listOf(target) else if (covered || asking) listOf(shown) else listOf(target, shown)) key(of(s)) {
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
                when (cover) {
                    is Still -> clipRect(top = if (live) cover.top else 0f) {
                        // المصغّرة أقل وضوحًا: الأشرطة العائمة تبقى الحية
                        val big = IntSize(size.width.roundToInt(), size.height.roundToInt())
                        when {
                            cover.shrink == 1 && !(live && cover.behindBar) -> drawImage(cover.image)
                            live -> exceptBars(origin) { drawImage(cover.image, dstSize = big, filterQuality = FilterQuality.Medium) }
                            else -> drawImage(cover.image, dstSize = big, filterQuality = FilterQuality.Medium)
                        }
                    }
                    is Quick -> if (live) exceptBars(origin) { drawQuick(cover, full = false) } else drawQuick(cover, full = true)
                }
            }
        }
    }
}

/** أطول بقاء للصورة فوق شاشة لم تكتمل. */
private const val COVER_LIMIT_MS = 2500L

/** أطول انتظار للنسخة السريعة قبل العودة إلى انتظار الشاشة نفسها. */
private const val QUICK_LIMIT_MS = 250L

/** ضغطات أقرب من هذا = تنقل سريع. */
internal const val TAB_PAUSE_MS = 250L

/** بعد استقرار الشاشة: تجهيز نسخ بقية التبويبات. */
private const val PREPARE_TABS_MS = 1500L

/**
 * آخر صورة لكل نوت مفتوحة، أُخذت لحظة تركها. في الذاكرة فقط وبحد ثابت:
 * الأحدث ([FULL]) بدقتها الكاملة، والأقدم بنصف العرض والارتفاع، ثم بربعهما إن ضاق الحد.
 * لا تُعرض إلا إن كان كل ما يظهر في النوت كما كان: كتابتها وصفحاتها وموضعها والمظهر والمقاس.
 */
internal object TabPictures {
    private class Entry(var still: Still, val sign: List<Any?>) {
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
            s.drawerOpen, s.summaryOpen, s.searchOpen, c.nightPages, c.focusMode, c.readOnly, c.openAsTabs, ThemeState.theme,
            I18n.lang, UiPrefs.toolbarScale, UiPrefs.iconScale, UiPrefs.libraryScale, UiPrefs.sideOpen, c.appContext.resources.configuration.run { listOf(screenWidthDp, screenHeightDp, densityDpi) }
        )
    }

    /** كم صورة تبقى بدقتها الكاملة. */
    private const val FULL = 3
    private const val SMALLEST = 4

    val bytes: Long get() = map.values.sumOf { it.bytes }

    /**
     * الخطوة التالية ليتسع الحد لصورة جديدة حجمها [extra]: صورة تُصغَّر، أو تُحذف (التصغير لا يكفي). null = يتسع.
     * [last]: الصورة التي أُضيفت للتو، تُصغَّر آخر الكل.
     */
    private fun next(extra: Long, last: Entry?): Pair<Entry, Boolean>? {
        val old = map.values.filter { it !== last }
        val whole = old.filter { it.still.shrink == 1 }
        if (whole.size > FULL - 1) return whole.first() to true
        if (bytes + extra <= maxBytes) return null
        (whole.firstOrNull() ?: old.firstOrNull { it.still.shrink < SMALLEST })?.let { return it to true }
        old.firstOrNull()?.let { return it to false }
        return last?.let { it to (it.still.shrink < SMALLEST) }
    }

    private fun smaller(st: Still): Still? = try {
        val b = st.image.asAndroidBitmap()
        val s = android.graphics.Bitmap.createScaledBitmap(b, (b.width / 2).coerceAtLeast(1), (b.height / 2).coerceAtLeast(1), true)
        Still(s.asImageBitmap(), st.top, st.shrink * 2, st.behindBar)
    } catch (t: Throwable) {
        null
    }

    private fun apply(e: Entry, small: Still?) {
        if (small != null) e.still = small else map.entries.removeAll { it.value === e }
    }

    /** يفسح مكانًا لصورة حجمها [extra] قبل أخذها، والتصغير خارج الخيط الرئيسي. */
    suspend fun makeRoom(s: DocSession, extra: Long) {
        map.remove(s)
        while (true) {
            val (e, shrink) = next(extra, null) ?: return
            val from = e.still
            val small = if (shrink) withContext(Dispatchers.Default) { smaller(from) } else null
            if (e.still === from) apply(e, small)
        }
    }

    /** [sign]: حالة النوت قبل أخذ الصورة. */
    fun put(s: DocSession, still: Still, sign: List<Any?>) {
        val mine = Entry(still, sign)
        map.remove(s)
        map[s] = mine
        while (true) {
            val (e, shrink) = next(0L, mine) ?: return
            apply(e, if (shrink) smaller(e.still) else null)
        }
    }

    /** لها صورة صالحة الآن (دون أن تصير الأحدث استعمالًا). */
    fun has(s: DocSession): Boolean = map.entries.any { it.key === s && it.value.sign == sign(s) }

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
internal fun ScreenHost(target: Screen, onShown: (Screen) -> Unit = {}, content: @Composable (Screen) -> Unit) {
    val host = remember { arrayOf(Rect.Zero) }
    Box(Modifier.fillMaxSize().onGloballyPositioned { host[0] = it.boundsInWindow() }) { ScreenSwitcher(target, { host[0] }, onShown, content) }
}

@Composable
private fun ScreenSwitcher(target: Screen, host: () -> Rect, onShown: (Screen) -> Unit, content: @Composable (Screen) -> Unit) {
    val density = LocalDensity.current.density
    val phone = isPhoneWidth()
    val widthDp = LocalConfiguration.current.screenWidthDp
    val c = AppController
    val padBottom = (if (phone && !c.focusMode && !c.readOnly) PHONE_DOCK_SPACE.value else 12f) * density
    /** منطقة الصفحات داخل هذه الشاشة: كما كانت لآخر مستند عُرض. */
    val lastArea = remember(c.openAsTabs) { arrayOf(Rect.Zero) }
    fun area(): Rect {
        val h = host()
        val a = lastArea[0]
        // المكان نفسه لكل المستندات، إلا إن تغيّر مقاس الشاشة
        val top = if (a.width == h.width && a.bottom <= h.bottom && a.top >= h.top) a.top else PagesTop.get(widthDp)
        val bottom = if (a.width == h.width && a.bottom <= h.bottom) a.bottom else h.bottom
        return Rect(0f, (top - h.top).coerceAtLeast(0f), h.width, bottom - h.top)
    }
    fun note(sc: Screen) { sc.first?.takeIf { sc.second == null && !it.pagesViewport.isEmpty }?.let { lastArea[0] = it.pagesViewport } }
    var settled by remember { mutableStateOf<DocSession?>(null) }
    SwitchHost(
        target,
        of = { it.first ?: LIBRARY },
        still = { sc -> sc.first?.takeIf { sc.second == null }?.let { TabPictures.get(it) ?: QuickPages.ready(it, area(), density, padBottom) } },
        quick = { sc -> sc.first?.takeIf { sc.second == null && QuickPages.allowed(it) }?.let { s -> { QuickPages.prepare(s, area(), density, padBottom) } } },
        pauseMs = TAB_PAUSE_MS,
        // المكبّرة: الجزء الظاهر يُرسم بدقة الشاشة بعد الصفحة بلحظة
        settleMs = { sc -> if ((sc.first?.scale ?: 1f) > SHARP_MIN_RATIO) 350L else 0L },
        leave = { sc, layer ->
            val s = sc.first
            note(sc)
            // أُغلقت أو لم تكتمل بعد: لا صورة
            if (s != null && sc.second == null && !s.isMap && s.pdf != null && s.screenReady() && !s.listState.isScrollInProgress && layer.size.width > 0) {
                try {
                    TabPictures.makeRoom(s, layer.size.width.toLong() * layer.size.height * 4L)
                    val sign = TabPictures.sign(s)
                    TabPictures.put(s, (s.pagesViewport.top - host().top).coerceAtLeast(0f).let { Still(layer.toImageBitmap(), if (FloatBar.on) 0f else it, behindBar = FloatBar.on) }, sign)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    TabPictures.drop(s)
                }
            }
        },
        ready = { (it.first?.screenReady() ?: true) && (it.second?.screenReady() ?: true) },
        limitMs = { from, to ->
            val id = from.first?.id
            when {
                // من المكتبة، أو إلى ما لم يُحمَّل بعد: صفحة الفتح السريعة تكفي
                id == null || to.first?.status is SessionStatus.Loading -> 200L
                // قُفل أو حُذف: لا يبقى ظاهرًا
                c.library.none { it.id == id } || c.isLockedNow(id) -> 0L
                else -> 500L
            }
        },
        fadeMs = { from, to -> if (from.first == null || to.first == null) 120 else 0 },
        onShown = { sc ->
            settled = sc.first
            onShown(sc)
        },
        content = content
    )
    // بعد أن يستقر المستخدم: نسخة سريعة لكل تبويب بلا صورة، واحدًا بعد الآخر
    LaunchedEffect(settled, target.first, target.second, c.tabs.size) {
        val now = settled ?: return@LaunchedEffect
        if (now !== target.first || target.second != null) return@LaunchedEffect
        delay(PREPARE_TABS_MS)
        note(target)
        for (t in c.tabs.toList()) {
            if (t === now || t.parked) continue
            // التبويبات المستعادة عند التشغيل تُحمَّل بعد المفتوح
            withTimeoutOrNull(20_000L) { snapshotFlow { t.status }.first { it !is SessionStatus.Loading } }
            if (t !in c.tabs || TabPictures.has(t)) continue
            QuickPages.prepare(t, area(), density, padBottom)
        }
    }
}
