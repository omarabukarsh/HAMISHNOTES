package com.hamishnotes.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.material3.Text
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * ملصق على غلاف. المركز (x, y) والحجم بوحدات وجه الغلاف (164×214)، والدوران بالدرجات.
 * x = NaN: مكانه الافتراضي حسب التصميم (وسط الغلاف، أو تحت بطاقة الاسم في «بملصق»).
 */
data class CoverSticker(
    val key: String,
    val x: Float = Float.NaN,
    val y: Float = Float.NaN,
    val size: Float = SIZE,
    val rot: Float = 0f
) {
    val auto: Boolean get() = x.isNaN() || y.isNaN()

    /** داخل حدود الغلاف وبحجم مقبول. */
    fun fit(): CoverSticker {
        val s = if (size.isFinite()) size.coerceIn(MIN, MAX) else SIZE
        val r = if (rot.isFinite()) ((rot % 360f) + 360f) % 360f else 0f
        if (!x.isFinite() || !y.isFinite()) return copy(x = Float.NaN, y = Float.NaN, size = s, rot = r)
        // للرسمة هامش شفاف حولها
        val h = s * 0.42f
        return copy(x = x.coerceIn(h, W - h), y = y.coerceIn(h, H - h), size = s, rot = r)
    }

    companion object {
        const val W = 164f
        const val H = 214f
        const val SIZE = 75.6f
        /** حجم ما يُضاف بعد الملصق الأول. */
        const val NEXT = 44f
        const val MIN = 22f
        const val MAX = 150f
        /** أكثر عدد على الغلاف الواحد، فيبقى فتح المكتبة خفيفًا. */
        const val LIMIT = 12
    }
}

object StickerSet {
    /** بطاقة الاسم أعلى الغلاف: تُرسم في غلاف التصميم وحده. */
    fun labelOnTop(style: Int, kind: Int) = kind == Covers.KIND_DESIGN && Covers.style(style).deco == Covers.Deco.LABEL

    /** المكان الفعلي للملصق على هذا الغلاف. */
    fun place(s: CoverSticker, labelTop: Boolean): CoverSticker =
        if (!s.auto) s else if (labelTop) s.copy(x = 90f, y = 148f) else s.copy(x = 91f, y = 99.8f)

    /** ملصق جديد: الأول في مكانه الافتراضي، وما بعده في أوسع مكان خالٍ بعيدًا عن الاسم. */
    fun next(key: String, now: List<CoverSticker>, labelTop: Boolean): CoverSticker {
        if (now.isEmpty()) return CoverSticker(key)
        val r = CoverSticker.NEXT * 0.42f
        val placed = now.map { place(it, labelTop) }
        var best = CoverSticker(key, 90f, 107f, CoverSticker.NEXT)
        var top = -Float.MAX_VALUE
        // الاسم: بطاقة في الأعلى، أو سطر قرب الأسفل
        val from = if (labelTop) 84f else 6f
        val to = if (labelTop) CoverSticker.H - 6f else 156f
        var y = from + r
        while (y <= to - r) {
            var x = 20f + r
            while (x <= CoverSticker.W - 6f - r) {
                val gap = placed.minOf { hypot(it.x - x, it.y - y) - it.size * 0.42f - r }
                if (gap > top) { top = gap; best = CoverSticker(key, x, y, CoverSticker.NEXT) }
                x += 4f
            }
            y += 4f
        }
        return best
    }

    /** "sticker" = أول ملصق (تقرؤه النسخ الأقدم)، و"stickers" = الكل بمواضعها. */
    fun write(o: JSONObject, list: List<CoverSticker>): JSONObject {
        o.put("sticker", list.firstOrNull()?.key ?: "")
        if (list.size > 1 || list.any { it != CoverSticker(it.key) }) o.put("stickers", JSONArray().apply {
            list.forEach { s ->
                put(JSONObject().put("k", s.key).put("s", s.size.toDouble()).put("r", s.rot.toDouble()).apply {
                    if (!s.auto) put("x", s.x.toDouble()).put("y", s.y.toDouble())
                })
            }
        })
        return o
    }

    fun read(o: JSONObject): List<CoverSticker> {
        val a = o.optJSONArray("stickers")
        val first = o.optString("sticker", "")
        if (a == null) return if (first.isEmpty()) emptyList() else listOf(CoverSticker(first))
        return (0 until min(a.length(), CoverSticker.LIMIT)).mapNotNull { i ->
            val s = a.optJSONObject(i) ?: return@mapNotNull null
            val k = s.optString("k").ifEmpty { return@mapNotNull null }
            CoverSticker(
                k, s.optDouble("x", Double.NaN).toFloat(), s.optDouble("y", Double.NaN).toFloat(),
                s.optDouble("s", CoverSticker.SIZE.toDouble()).toFloat(), s.optDouble("r", 0.0).toFloat()
            ).fit()
        }
    }

    /** يجعل ملصقات الصور خاصة بالمستند (CoverImages.ownSticker)، والنسخ المتكررة تشترك في ملف واحد. */
    fun own(list: List<CoverSticker>, copyOwn: Boolean = false): List<CoverSticker> {
        val done = HashMap<String, String>()
        return list.mapNotNull { s ->
            val k = done.getOrPut(s.key) { CoverImages.ownSticker(s.key, copyOwn) }
            if (k.isEmpty()) null else if (k == s.key) s else s.copy(key = k)
        }
    }

    /** يحذف صور الملصقات التي لا يستعملها أي مستند من [others]. */
    fun drop(list: List<CoverSticker>, others: List<DocEntry>) {
        list.map { it.key }.distinct().filter { it.startsWith(CoverImages.STICKER_IMG) }
            .filter { k -> others.none { e -> e.stickers.any { it.key == k } } }
            .forEach { CoverImages.deleteSticker(it) }
    }
}

/** ملصقات الغلاف في أماكنها. w = عرض رسم الغلاف كاملًا (مع هامش الظل). */
@Composable
fun CoverStickerLayer(list: List<CoverSticker>, labelTop: Boolean, w: Dp, modifier: Modifier = Modifier) {
    val u = w / Covers.BOX_W
    Box(modifier, contentAlignment = AbsoluteAlignment.TopLeft) {
        list.forEach { raw ->
            val s = StickerSet.place(raw, labelTop)
            StickerIcon(
                s.key, u * s.size,
                Modifier.absoluteOffset(u * (s.x - s.size / 2f), u * (s.y - s.size / 2f)).graphicsLayer { rotationZ = s.rot }
            )
        }
    }
}

/** هامش اللمس حول الغلاف: مقابض الملصق القريب من الحافة تبقى قابلة للإمساك. */
private const val EDGE = 12f

/**
 * معاينة الغلاف مع تحريك ملصقاتها: السحب يحرّك، والمقبض الأزرق (أو إصبعان) يكبّر ويدوّر، و× يحذف.
 * أثناء السحب يُعاد رسم الملصق وحده؛ والمسودة تتغير عند رفع الإصبع.
 */
@Composable
fun CoverStickerBoard(
    draft: CoverDraft, entry: DocEntry, width: Dp, modifier: Modifier = Modifier,
    fallback: androidx.compose.ui.graphics.ImageBitmap? = null, enabled: Boolean = true
) {
    if (!enabled || entry.isMap || draft.kind == Covers.KIND_PAGE) {
        NotebookCover(entry, modifier.width(width), fallback = fallback)
        return
    }
    val labelTop = StickerSet.labelOnTop(entry.coverStyle, entry.coverKind)
    val label by rememberUpdatedState(labelTop)
    var live by remember { mutableStateOf<CoverSticker?>(null) }
    // أثناء السحب يظهر الملصق وحده، والإطار والمقابض تعود عند رفع الإصبع
    var bare by remember { mutableStateOf(false) }
    val hint = L("اسحب الملصق لتحريكه", "Drag a sticker to move it")
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    BoxWithConstraints(Modifier.width(width)) {
        val w = maxWidth
        val u = w / Covers.BOX_W
        NotebookCover(entry.copy(stickers = emptyList()), Modifier.fillMaxWidth(), fallback = fallback, stickerLayer = {
        Box(Modifier.fillMaxSize(), contentAlignment = AbsoluteAlignment.TopLeft) {
            draft.stickers.forEachIndexed { i, raw ->
                val s = StickerSet.place(raw, labelTop)
                key(i, s.key) {
                    StickerIcon(
                        s.key, u * s.size,
                        Modifier.absoluteOffset(u * (s.x - s.size / 2f), u * (s.y - s.size / 2f)).graphicsLayer {
                            val now = if (draft.picked == i) live ?: s else s
                            translationX = (now.x - s.x) * u.toPx(); translationY = (now.y - s.y) * u.toPx()
                            scaleX = now.size / s.size; scaleY = scaleX
                            rotationZ = now.rot
                        }
                    )
                }
            }
        }
        })
        // المقابض واللمس فوق الغلاف وهامش حوله
        val accent = Lib.accent
        if (draft.stickers.isNotEmpty()) Canvas(
            Modifier.matchParentSize().outset(u * EDGE).semantics { contentDescription = hint }
                .pointerInput(draft) {
                    val px = size.width / (Covers.BOX_W + 2 * EDGE)
                    val slop = viewConfiguration.touchSlop / px
                    fun pos(o: Offset) = Offset(o.x / px - EDGE, o.y / px - EDGE)
                    val grab = max(11f, 20.dp.toPx() / px)
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val p = pos(down.position)
                        fun at(i: Int) = StickerSet.place(draft.stickers[i], label)
                        val cur = draft.picked.takeIf { it in draft.stickers.indices }
                        var turn = false
                        if (cur != null) {
                            val s = at(cur)
                            val dDel = (handle(s, -1f) - p).getDistance()
                            val dTurn = (handle(s, 1f) - p).getDistance()
                            if (dDel <= grab && dDel <= dTurn) {
                                down.consume()
                                var inside = true
                                while (true) {
                                    val e = awaitPointerEvent()
                                    e.changes.forEach { inside = inside && !it.isConsumed; it.consume() }
                                    if (e.changes.none { it.pressed }) {
                                        if (inside && e.changes.any { (pos(it.position) - p).getDistance() < grab * 1.5f }) draft.removeSticker(cur)
                                        break
                                    }
                                }
                                return@awaitEachGesture
                            }
                            turn = dTurn <= grab
                        }
                        val i = when {
                            turn -> cur!!
                            cur != null && holds(at(cur), p) -> cur
                            else -> draft.stickers.indices.lastOrNull { holds(at(it), p) }
                        }
                        if (i == null) {
                            // نقرة خارج الملصقات تلغي التحديد، والسحب يبقى لتمرير النافذة
                            while (true) {
                                val e = awaitPointerEvent()
                                val c = e.changes.firstOrNull { it.id == down.id } ?: break
                                if (c.isConsumed || (pos(c.position) - p).getDistance() > slop) break
                                if (!c.pressed) { draft.picked = -1; break }
                            }
                            return@awaitEachGesture
                        }
                        down.consume()
                        draft.picked = i
                        val s0 = at(i)
                        val center = Offset(s0.x, s0.y)
                        val v0 = p - center
                        var s = s0
                        var held = Offset.Zero  // ما تحركه الإصبع ولم يُطبّق بعد (قبل تجاوز حد اللمس)
                        var moved = false
                        var canceled = false
                        while (true) {
                            val e = awaitPointerEvent()
                            if (e.changes.any { it.isConsumed }) { canceled = true; break }
                            val on = e.changes.filter { it.pressed }
                            if (on.isEmpty()) { e.changes.forEach { it.consume() }; break }
                            if (turn) {
                                val c = e.changes.firstOrNull { it.id == down.id }?.takeIf { it.pressed } ?: break
                                val v = pos(c.position) - center
                                if (!moved && (v - v0).getDistance() > slop / 2f) moved = true
                                if (moved && v0.getDistance() > 1f) {
                                    val a = Math.toDegrees((atan2(v.y, v.x) - atan2(v0.y, v0.x)).toDouble()).toFloat()
                                    s = s0.copy(size = s0.size * v.getDistance() / v0.getDistance(), rot = snapStraight(s0.rot + a)).fit()
                                }
                            } else {
                                held += e.calculatePan() / px
                                val far = e.changes.any { (pos(it.position) - pos(it.previousPosition)).getDistance() > 0f }
                                if (!moved && (on.size > 1 || on.any { it.id == down.id && (pos(it.position) - p).getDistance() > slop })) moved = true
                                if (moved && far) {
                                    val two = on.size > 1 && e.calculateCentroidSize() > 0f
                                    s = s.copy(
                                        x = s.x + held.x, y = s.y + held.y,
                                        size = if (two) s.size * e.calculateZoom() else s.size,
                                        rot = if (two) s.rot + e.calculateRotation() else s.rot
                                    ).fit()
                                    held = Offset.Zero
                                }
                            }
                            e.changes.forEach { it.consume() }
                            if (moved) { live = s; bare = !turn }
                        }
                        if (moved && !canceled && i in draft.stickers.indices) draft.stickers[i] = s
                        live = null
                        bare = false
                    }
                }
        ) {
            if (bare) return@Canvas
            val i = draft.picked
            val raw = draft.stickers.getOrNull(i) ?: return@Canvas
            val s = live ?: StickerSet.place(raw, labelTop)
            val px = size.width / (Covers.BOX_W + 2 * EDGE)
            fun at(o: Offset) = Offset((o.x + EDGE) * px, (o.y + EDGE) * px)
            val h = s.size / 2f * px
            val c = at(Offset(s.x, s.y))
            rotate(s.rot, c) {
                drawRoundRect(
                    accent, Offset(c.x - h, c.y - h), Size(2 * h, 2 * h), CornerRadius(4.dp.toPx()),
                    style = Stroke(1.6.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())))
                )
            }
            val r = 9.dp.toPx()
            val ink = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round)
            val d = at(handle(s, -1f))
            drawCircle(Color.White, r + 1.2.dp.toPx(), d); drawCircle(Color(0xFFE5484D), r, d)
            val q = r * 0.36f
            drawLine(Color.White, d - Offset(q, q), d + Offset(q, q), ink.width, StrokeCap.Round)
            drawLine(Color.White, d + Offset(-q, q), d + Offset(q, -q), ink.width, StrokeCap.Round)
            val t = at(handle(s, 1f))
            drawCircle(Color.White, r + 1.2.dp.toPx(), t); drawCircle(accent, r, t)
            // سهم دائري: تكبير وتدوير
            val a = r * 0.48f
            drawArc(Color.White, -50f, 280f, false, t - Offset(a, a), Size(2 * a, 2 * a), style = ink)
            val end = t + Offset(a * cos(Math.toRadians(-50.0)).toFloat(), a * sin(Math.toRadians(-50.0)).toFloat())
            drawPath(Path().apply {
                moveTo(end.x - r * 0.34f, end.y - r * 0.02f); lineTo(end.x + r * 0.02f, end.y + r * 0.04f); lineTo(end.x + r * 0.06f, end.y - r * 0.34f)
            }, Color.White, style = ink)
        }
    }
    if (draft.stickers.isNotEmpty()) Text(
        hint, fontSize = 12.sp, lineHeight = 16.sp, color = Palette.TextSecondary, textAlign = TextAlign.Center,
        modifier = Modifier.padding(top = 8.dp).clearAndSetSemantics {}
    )
    }
}

/** ركن الملصق المدوّر: side = -1 الأعلى الأيمن (حذف)، 1 الأسفل الأيمن (تكبير وتدوير). يبقى قرب الغلاف. */
private fun handle(s: CoverSticker, side: Float): Offset {
    val h = s.size / 2f
    val a = Math.toRadians(s.rot.toDouble())
    val dx = h; val dy = h * side
    return Offset(
        (s.x + dx * cos(a) - dy * sin(a)).toFloat().coerceIn(-4f, Covers.BOX_W - 8f),
        (s.y + dx * sin(a) + dy * cos(a)).toFloat().coerceIn(-4f, Covers.BOX_H - 8f)
    )
}

private fun holds(s: CoverSticker, p: Offset): Boolean {
    val a = Math.toRadians(-s.rot.toDouble())
    val dx = p.x - s.x; val dy = p.y - s.y
    val x = dx * cos(a) - dy * sin(a); val y = dx * sin(a) + dy * cos(a)
    val h = max(s.size * 0.5f, 14f)
    return abs(x) <= h && abs(y) <= h
}

/** يثبت على الوضع المستقيم إن اقترب منه. */
internal fun snapStraight(r: Float): Float {
    val n = Math.round(r / 90f) * 90f
    return if (abs(r - n) < 4f) n else r
}

/** يمد العنصر [by] خارج حدوده من كل جهة. */
private fun Modifier.outset(by: Dp): Modifier = layout { m, c ->
    val e = by.roundToPx()
    val p = m.measure(androidx.compose.ui.unit.Constraints.fixed(c.maxWidth + 2 * e, c.maxHeight + 2 * e))
    layout(c.maxWidth, c.maxHeight) { p.place(-e, -e) }
}
