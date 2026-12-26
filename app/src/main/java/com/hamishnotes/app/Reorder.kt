package com.hamishnotes.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** اتجاه السحب: قائمة رأسية أو صف أفقي. */
enum class ReorderAxis { VERTICAL, HORIZONTAL }

/** يضع أسماء [order] بترتيبها في الأماكن التي تشغلها داخل [all]، وما ليس فيها يبقى مكانه. */
internal fun applyOrder(all: List<String>, order: List<String>): List<String> {
    val has = all.toHashSet()
    val next = order.filter { it in has }.distinct()
    val set = next.toHashSet()
    val it = next.iterator()
    return all.map { x -> if (x in set) it.next() else x }
}

/**
 * ترتيب عناصر بالضغط المطوّل ثم السحب. أثناء السحب لا يتغير الترتيب ولا يُعاد تركيب الشاشة:
 * العناصر تنزاح في طبقة الرسم فقط، ثم يُحفظ الترتيب مرة واحدة عند رفع الإصبع.
 */
class ReorderState internal constructor(private val scope: CoroutineScope, val axis: ReorderAxis) {
    internal var keys: List<String> = emptyList()
    internal var onDrop: (List<String>) -> Unit = {}
    internal var scroll: ScrollableState? = null
    internal var rtl = false

    internal var box: LayoutCoordinates? = null
    internal val slots = HashMap<String, LayoutCoordinates>()

    /** العنصر المرفوع الآن (يبقى حتى يستقر في مكانه بعد الإفلات). */
    var active by mutableStateOf<String?>(null)
        private set
    /** إصبع على عنصر: القائمة يفتحها [reorderHandle]، لا زر الضغط المطوّل في العنصر. */
    internal var touching = false

    private var order: List<String> = emptyList()
    private var rects: Map<String, Rect> = emptyMap()
    private var gap = 0f
    private var start = Offset.Zero
    private var pointer = Offset.Zero
    private var target by mutableIntStateOf(-1)
    private var settling = false
    private var auto: Job? = null
    internal val shifts = HashMap<String, Animatable<Offset, androidx.compose.animation.core.AnimationVector2D>>()

    internal fun shiftOf(key: String): Offset = if (active == null) Offset.Zero else shifts[key]?.value ?: Offset.Zero

    /** مكان الإفلات الحالي، لرسم الإطار المتقطع. */
    internal fun hole(): Rect? {
        val a = active ?: return null
        val r = rects[a] ?: return null
        return Rect(place(orderWith(target))[a] ?: return null, r.size)
    }

    private fun orderWith(i: Int): List<String> {
        val a = active ?: return order
        return order.toMutableList().apply { remove(a); add(i.coerceIn(0, size), a) }
    }

    /** أماكن العناصر لو كان ترتيبها [o]. في القائمة الرأسية تختلف الارتفاعات (مادة مفتوحة تحتها مجلداتها). */
    private fun place(o: List<String>): Map<String, Offset> {
        if (axis != ReorderAxis.VERTICAL) return o.mapIndexed { i, k -> k to rects.getValue(order[i]).topLeft }.toMap()
        var y = rects.getValue(order[0]).top
        return o.associateWith { k -> Offset(rects.getValue(k).left, y).also { y += rects.getValue(k).height + gap } }
    }

    internal fun begin(key: String, at: Offset): Boolean {
        val b = box?.takeIf { it.isAttached } ?: return false
        if (active != null || key !in keys) return false
        val m = HashMap<String, Rect>()
        for (k in keys) {
            val c = slots[k]?.takeIf { it.isAttached } ?: return false
            m[k] = Rect(b.localPositionOf(c, Offset.Zero), c.size.toSize())
        }
        order = keys
        rects = m
        gap = if (order.size > 1) m.getValue(order[1]).top - m.getValue(order[0]).bottom else 0f
        shifts.clear()
        order.forEach { shifts[it] = Animatable(Offset.Zero, Offset.VectorConverter) }
        start = at
        pointer = at
        target = order.indexOf(key)
        settling = false
        active = key
        return true
    }

    internal fun move(at: Offset, edge: Float) {
        if (active == null || settling) return
        pointer = at
        update()
        if (auto?.isActive != true) auto = scope.launch { autoScroll(edge) }
    }

    private fun update() {
        val a = active ?: return
        val r = rects.getValue(a)
        val lo = Offset(rects.values.minOf { it.left }, rects.values.minOf { it.top })
        val hi = Offset(rects.values.maxOf { it.right } - r.width, rects.values.maxOf { it.bottom } - r.height)
        val d = pointer - start
        // لا يخرج العنصر من مجموعته
        val pos = Offset(
            if (axis == ReorderAxis.VERTICAL) r.left else (r.left + d.x).coerceIn(lo.x, maxOf(lo.x, hi.x)),
            if (axis == ReorderAxis.HORIZONTAL) r.top else (r.top + d.y).coerceIn(lo.y, maxOf(lo.y, hi.y))
        )
        val sh = shifts.getValue(a)
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { sh.snapTo(pos - r.topLeft) }
        val best = order.indices.minByOrNull { (place(orderWith(it)).getValue(a) - pos).getDistanceSquared() } ?: return
        if (best == target) return
        target = best
        val p = place(orderWith(best))
        for (k in order) if (k != a) {
            val to = p.getValue(k) - rects.getValue(k).topLeft
            val an = shifts.getValue(k)
            if (an.targetValue != to) scope.launch { an.animateTo(to, spring(dampingRatio = 0.86f, stiffness = 500f)) }
        }
    }

    /** عند طرف الجزء الظاهر تتمرر القائمة وحدها، ما دام هناك مكان بعده. */
    private suspend fun autoScroll(edge: Float) {
        val s = scroll ?: return
        val horiz = axis == ReorderAxis.HORIZONTAL
        while (scope.isActive && active != null && !settling) {
            val b = box?.takeIf { it.isAttached } ?: return
            val vis = b.findRootCoordinates().localBoundingBoxOf(b, clipBounds = true)
            val at = b.findRootCoordinates().localPositionOf(b, pointer)
            val full = b.size.toSize()
            val corner = b.findRootCoordinates().localPositionOf(b, Offset.Zero)
            val (v, before, after) = if (horiz) Triple(at.x, vis.left, vis.right) else Triple(at.y, vis.top, vis.bottom)
            val hidBefore = before - (if (horiz) corner.x else corner.y) > 1f
            val hidAfter = (if (horiz) corner.x + full.width else corner.y + full.height) - after > 1f
            val speed = edge * 0.22f
            val dir = when {
                v < before + edge && hidBefore -> -((before + edge - v) / edge).coerceIn(0f, 1f)
                v > after - edge && hidAfter -> ((v - after + edge) / edge).coerceIn(0f, 1f)
                else -> 0f
            }
            if (dir == 0f) {
                // يعود للعمل مع الحركة التالية
                return
            }
            val sign = if (horiz && rtl) -1f else 1f
            val used = s.scrollBy(dir * speed * sign) * sign
            if (used == 0f) return
            // المحتوى تحرك تحت الإصبع الثابت
            pointer += if (horiz) Offset(used, 0f) else Offset(0f, used)
            update()
            androidx.compose.runtime.withFrameNanos { }
        }
    }

    /** رفع الإصبع: يستقر العنصر في مكانه ثم يُحفظ الترتيب. */
    internal fun drop() {
        val a = active ?: return
        if (settling) return
        settling = true
        auto?.cancel()
        val o = orderWith(target)
        val to = place(o).getValue(a) - rects.getValue(a).topLeft
        scope.launch {
            try {
                shifts.getValue(a).animateTo(to, spring(dampingRatio = 0.9f, stiffness = 700f))
            } finally {
                androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
                    active = null
                    if (o != order) onDrop(o)
                }
            }
        }
    }

    /** انقطع اللمس (اختفى العنصر أو أخذ النظام الإيماءة): يعود كل شيء مكانه. */
    internal fun cancel() {
        if (settling) return
        auto?.cancel()
        active = null
    }
}

@Composable
fun rememberReorder(
    axis: ReorderAxis, keys: List<String>, scroll: ScrollableState?, onDrop: (List<String>) -> Unit
): ReorderState {
    val scope = rememberCoroutineScope()
    val s = remember(axis) { ReorderState(scope, axis) }
    s.rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    s.scroll = scroll
    s.onDrop = onDrop
    s.keys = keys
    s.slots.keys.retainAll(keys.toHashSet())
    return s
}

/** حاوية العناصر: تُوضع بعد التمرير، وترسم إطارًا متقطعًا مكان الإفلات. */
fun Modifier.reorderBox(s: ReorderState): Modifier = onGloballyPositioned { s.box = it }.drawBehind {
    val h = s.hole() ?: return@drawBehind
    val w = 1.5.dp.toPx()
    val i = 3.dp.toPx()
    drawRoundRect(
        Lib.accent.copy(alpha = 0.7f), Offset(h.left + i, h.top + i), Size(h.width - 2 * i, h.height - 2 * i), CornerRadius(14.dp.toPx()),
        style = Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))
    )
}

private val LiftShape = RoundedCornerShape(14.dp)

/** عنصر في المجموعة: ينزاح ليفسح المكان، أو يرتفع إن كان هو المسحوب. */
fun Modifier.reorderSlot(s: ReorderState, key: String): Modifier {
    val lifted = s.active == key
    return onGloballyPositioned { s.slots[key] = it }
        .zIndex(if (lifted) 1f else 0f)
        .graphicsLayer {
            val d = s.shiftOf(key)
            translationX = d.x
            translationY = d.y
            if (lifted) {
                scaleX = 1.03f
                scaleY = 1.03f
                shadowElevation = 10.dp.toPx()
                shape = LiftShape
            }
        }
        .then(
            if (lifted) Modifier.drawBehind {
                drawRoundRect(if (ThemeState.light) androidx.compose.ui.graphics.Color.White else androidx.compose.ui.graphics.Color(0xFF1B1D22), cornerRadius = CornerRadius(14.dp.toPx()))
            } else Modifier
        )
}

/**
 * مقبض السحب: ضغط مطوّل ثم حركة = ترتيب. [onHold]: true عند اكتمال الضغط والإصبع ما زال على الشاشة
 * (تُفتح قائمة العنصر وتبقى بعد رفعه)، وfalse إن بدأ السحب بعدها (تُغلق).
 * التمرير والنقر يبقيان كما هما، لأن اللمس لا يُؤخذ قبل اكتمال الضغط المطوّل.
 */
fun Modifier.reorderHandle(s: ReorderState, key: String, onHold: ((Boolean) -> Unit)? = null): Modifier = composed {
    val hold by rememberUpdatedState(onHold)
    val haptic = LocalHapticFeedback.current
    val own = remember { arrayOfNulls<LayoutCoordinates>(1) }
    onGloballyPositioned { own[0] = it }.pointerInput(s, key) {
        val edge = 56.dp.toPx()
        fun inBox(p: Offset): Offset? {
            val b = s.box?.takeIf { it.isAttached } ?: return null
            val o = own[0]?.takeIf { it.isAttached } ?: return null
            return b.localPositionOf(o, p)
        }
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val slop = viewConfiguration.touchSlop
            s.touching = true
            var dragging = false
            var done = false
            try {
                // قبل اكتمال الضغط: أي حركة أو رفع يترك اللمس للنقر والتمرير
                val early = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Final)
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed || (ch.position - down.position).getDistance() > slop) break
                    }
                    true
                }
                if (early != null) return@awaitEachGesture
                // مع القائمة: الاهتزاز من زر الضغط المطوّل في العنصر نفسه
                if (hold == null) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                hold?.invoke(true)
                val from = inBox(down.position)
                while (true) {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                    val up = !ch.pressed
                    // قطع النظام للمس يصل رفعًا مستهلكًا مسبقًا: لا ترتيب ولا قائمة
                    if (up && ch.isConsumed) break
                    if (!up && !dragging && s.keys.size > 1 && from != null && (ch.position - down.position).getDistance() > slop) {
                        dragging = s.begin(key, from)
                        if (dragging) hold?.invoke(false)
                    }
                    if (dragging) inBox(ch.position)?.let { s.move(it, edge) }
                    ev.changes.forEach { it.consume() }
                    if (up) {
                        done = true
                        if (dragging) s.drop()
                        break
                    }
                }
            } finally {
                s.touching = false
                if (dragging && !done) s.cancel()
            }
        }
    }
}
