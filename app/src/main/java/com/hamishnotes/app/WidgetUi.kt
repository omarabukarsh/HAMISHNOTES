package com.hamishnotes.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.clickable
import androidx.glance.action.Action
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.Row
import androidx.glance.layout.RowScope
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.layout.wrapContentSize
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import java.time.LocalDate
import kotlin.math.ceil
import kotlin.math.min
import androidx.glance.color.ColorProvider as DayNight

// ======================================================================
// المقاسات: لكل مقاس تصميم ثابت. يُعرف المقاس من حجم الويدجت على الشاشة فيظهر تصميمه كما رُسم.
// ======================================================================

/** أشكال الويدجت المصممة: 2×1 و4×1 و2×2 و4×2 و4×3. */
internal enum class Face { S, W, T, L, XL }

/** لوحة تصميم ثابتة بوحدة dp. */
internal class Board(val face: Face, val w: Float, val h: Float)

/** اللوحة المختارة لمساحة الويدجت؛ k تكبير اللوحة كلها كصورة واحدة دون تغيير ترتيبها. */
internal class Pick(val board: Board, val k: Float)

internal val Boards = listOf(
    // التابلت
    Board(Face.S, 125f, 89f), Board(Face.W, 255f, 89f), Board(Face.T, 125f, 186f), Board(Face.L, 255f, 186f), Board(Face.XL, 255f, 280f),
    // الهاتف
    Board(Face.S, 174f, 92f), Board(Face.W, 358f, 92f), Board(Face.T, 174f, 196f), Board(Face.L, 358f, 196f), Board(Face.XL, 358f, 300f)
)

/** التصميم الذي يملأ المساحة أكثر من غيره. المساحة التي لا تصميم لها يظهر فيها أقرب تصميم في الوسط. */
internal fun boardFor(w: Float, h: Float): Pick = Boards.map { Pick(it, min(min(w / it.w, h / it.h), 1.6f)) }
    .maxByOrNull { it.board.w * it.board.h * it.k * it.k * min(it.k, 1f) }!!

// ======================================================================
// ما تعرضه الويدجيز
// ======================================================================

internal class WTopic(val name: String, val color: Color, val ms: Long)
/** يوم في الأسبوع: حرفه ووقت كل موضوع فيه. */
internal class WDay(val letter: String, val parts: List<Pair<Color, Long>>, val total: Long, val today: Boolean)
internal class WFile(val id: String, val name: String, val color: Color, val page: Int, val pages: Int) {
    val frac get() = if (pages <= 0) 0f else (page.toFloat() / pages).coerceIn(0f, 1f)
}
/** المؤقت؛ phase = 0 لا يعمل، 1 دراسة، 2 راحة. */
internal class WTimer(val phase: Int, val paused: Boolean, val left: Long, val frac: Float, val name: String, val color: Color, val ends: String, val studyMin: Int)
internal class WExam(val name: String, val color: Color, val days: Int, val hours: Int, val minutes: Int, val timed: Boolean, val date: String, val time: String?)
internal class WReview(val front: String, val back: String, val color: Color, val shown: Boolean, val done: Int, val total: Int, val days: List<Int>)
internal class WStudy(
    val today: Long, val goal: Long, val streak: Int, val week: List<WDay>, val weekMs: Long,
    val topics: List<WTopic> = emptyList(), val days: Map<String, Long> = emptyMap(), val now: LocalDate = LocalDate.now()
)
internal class WDue(val n: Int, val topics: List<Triple<String, Color, Int>>)

// ======================================================================
// الألوان والخطوط
// ======================================================================

private object K {
    val text = DayNight(Color(0xFF141821), Color(0xFFF4F4F5))
    val sub = DayNight(Color(0xFF5B6472), Color(0xFF9EA3AC))
    val track = DayNight(Color(0xFFE1E8F3), Color(0xFF24272D))
    val blue = DayNight(Color(0xFF1265DB), Color(0xFF4D8EF0))
    val link = DayNight(Color(0xFF0E52B4), Color(0xFF8DB8FF))
    val white = ColorProvider(Color.White)
    val flame = ColorProvider(Color(0xFFE8864A))
    val onPhoto = ColorProvider(Color(0xFFECE7DF))
}

private val Blue = Color(0xFF1265DB)
private val Purple = Color(0xFF7C4DDB)
private val Yellow = Color(0xFFE0A100)
private val Teal = Color(0xFF0E8F86)
internal val WGray = Color(0xFF6B7A90)
private val Red = Color(0xFFD93B3B)
internal val WGreen = Color(0xFF2E9E4F)
private val WInk = Color(0xFF161616)
private const val FAINT = 0x386B7A90
private const val LETTER = 0xFF8A93A1.toInt()
private const val FLAME = 0xFFE8864A.toInt()

private fun mix(a: Color, b: Color, t: Float) = ColorProvider(lerp(a, b, t))

/** لون الكتابة فوق لون الموضوع: داكن على الأصفر الفاتح، وأبيض على غيره. */
private fun darkOn(c: Color) = c.luminance() > .38f

private object Faces {
    private var fonts: Array<Typeface>? = null
    operator fun get(ctx: Context, bold: Int): Typeface {
        val f = fonts ?: arrayOf(R.font.almarai_regular, R.font.almarai_bold, R.font.almarai_extrabold).map { id ->
            try { ctx.resources.getFont(id) } catch (_: Throwable) { if (id == R.font.almarai_regular) Typeface.DEFAULT else Typeface.DEFAULT_BOLD }
        }.toTypedArray().also { fonts = it }
        return f[bold]
    }
}

// ======================================================================
// أدوات الرسم
// ======================================================================

/** لوحة واحدة أثناء رسمها. كل الأرقام في التصاميم بوحدة اللوحة، و[dp] يحوّلها إلى الشاشة. */
internal class Wg(val ctx: Context, val pick: Pick, val slotW: Float, val slotH: Float, val rtl: Boolean, val flip: Boolean) {
    val face = pick.board.face
    val k = pick.k
    val w = pick.board.w
    val h = pick.board.h
    val rows = when (face) { Face.S, Face.W -> 1; Face.T, Face.L -> 2; Face.XL -> 3 }
    val wide = face == Face.W || face == Face.L || face == Face.XL
    val pad = if (rows == 1) 12f else 14f
    val iw = w - 2 * pad
    val ih = h - 2 * pad
    val px = ctx.resources.displayMetrics.density * k
    fun dp(v: Number): Dp = (v.toFloat() * k).dp
    fun start(a: Alignment): Alignment = if (!flip) a else Alignment(
        when (a.horizontal) { Alignment.Start -> Alignment.End; Alignment.End -> Alignment.Start; else -> a.horizontal }, a.vertical
    )
    val begin get() = if (flip) Alignment.End else Alignment.Start
}

private class Items { val list = ArrayList<@Composable RowScope.() -> Unit>(); fun i(f: @Composable RowScope.() -> Unit) { list.add(f) } }

/** صف يبدأ من جهة لغة التطبيق. */
@Composable
private fun Rw(g: Wg, m: GlanceModifier = GlanceModifier, v: Alignment.Vertical = Alignment.CenterVertically, build: Items.() -> Unit) {
    val l = Items().apply(build).list
    Row(m, verticalAlignment = v, horizontalAlignment = g.begin) { (if (g.flip) l.asReversed() else l).forEach { it() } }
}

@Composable
private fun Co(g: Wg, m: GlanceModifier = GlanceModifier, v: Alignment.Vertical = Alignment.Top, c: @Composable ColumnScope.() -> Unit) =
    Column(m, horizontalAlignment = g.begin, verticalAlignment = v, content = c)

@Composable
private fun Mid(c: @Composable ColumnScope.() -> Unit) =
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically, content = c)

@Composable
private fun Sp(g: Wg, w: Number = 0, h: Number = 0) = Spacer(GlanceModifier.width(g.dp(w)).height(g.dp(h)))

private fun paint(g: Wg, size: Float, bold: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size * g.px; color = -1; typeface = Faces[g.ctx, bold] }

private fun fits(g: Wg, s: String, size: Float, bold: Int, maxW: Float) = paint(g, size, bold).measureText(s) <= maxW * g.px

/** الرموز التعبيرية لا تُلوَّن، فنصها يُكتب بخط الجهاز. */
private fun hasEmoji(s: String) = s.codePoints().anyMatch { it > 0xFFFF || it in 0x2600..0x27BF || it in 0x2B00..0x2BFF }

/**
 * نص بخط التطبيق مرسوم صورةً بمقاس محسوب، فيظهر كما صُمم على كل جهاز.
 * bold: 0 عادي، 1 عريض، 2 الأعرض. fit: يصغر (حتى 11) ليتسع لعرضه قبل أن يُختصر.
 */
@Composable
private fun Tx(
    g: Wg, s: String, size: Number, c: ColorProvider, bold: Int = 0, maxW: Float = g.iw, lines: Int = 1,
    center: Boolean = false, fit: Boolean = false
) {
    if (s.isEmpty()) return
    var z = size.toFloat()
    if (fit) while (z > 11f && !fits(g, s, z, bold, maxW)) z -= .5f
    if (lines > 1) {
        val longest = s.split(" ").maxOf { paint(g, z, bold).measureText(it) }
        val max = maxW * g.px - 2
        if (longest > max) z = maxOf(z * max / longest, 11f)
    }
    if (hasEmoji(s)) {
        Box(GlanceModifier.let { if (center || lines > 1 || !fits(g, s, z, bold, maxW * .9f)) it.width(g.dp(maxW)) else it }) {
            Text(
                s, style = TextStyle(
                    color = c, fontSize = TextUnit(z * g.k * .94f / g.ctx.resources.configuration.fontScale, TextUnitType.Sp),
                    fontWeight = if (bold > 0) FontWeight.Bold else FontWeight.Normal,
                    textAlign = if (center) TextAlign.Center else if (g.rtl) TextAlign.Right else TextAlign.Left
                ), maxLines = lines
            )
        }
        return
    }
    val p = paint(g, z, bold)
    fun lay(w: Int) = StaticLayout.Builder.obtain(s, 0, s.length, p, w).setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false)
        .setAlignment(if (center) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL).build()
    val full = (maxW * g.px).toInt().coerceAtLeast(1)
    val a = lay(full)
    val l = lay((ceil((0 until a.lineCount).maxOf { a.getLineWidth(it) }).toInt() + 1).coerceAtMost(full))
    val b = Bitmap.createBitmap(l.width.coerceAtLeast(1), l.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    l.draw(Canvas(b))
    Image(ImageProvider(b), s, GlanceModifier.width(g.dp(b.width / g.px)).height(g.dp(b.height / g.px)), colorFilter = ColorFilter.tint(c))
}

/** رسم حر بوحدة اللوحة. tint: يُرسم أبيض ويُلوَّن حسب الفاتح والداكن. */
@Composable
private fun Pic(g: Wg, w: Float, h: Float, tint: ColorProvider? = null, res: Float = g.px, draw: Canvas.() -> Unit) {
    val b = Bitmap.createBitmap((w * res).toInt().coerceAtLeast(1), (h * res).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    Canvas(b).apply { scale(b.width / w, b.height / h); draw() }
    Image(ImageProvider(b), null, GlanceModifier.width(g.dp(w)).height(g.dp(h)), androidx.glance.layout.ContentScale.FillBounds, tint?.let { ColorFilter.tint(it) })
}

private fun fill(c: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c }
private fun line(c: Int, w: Float) = fill(c).apply { style = Paint.Style.STROKE; strokeWidth = w; strokeCap = Paint.Cap.ROUND }
private fun Wg.letters(bold: Boolean) = fill(LETTER).apply { textSize = 11f; textAlign = Paint.Align.CENTER; typeface = Faces[ctx, if (bold) 1 else 0] }

/** بطاقة الويدجت. fill: لون كامل بدل الأبيض/الأسود. */
@Composable
private fun Card(g: Wg, fill: Color? = null, onClick: Action? = null, photo: Bitmap? = null, content: @Composable () -> Unit) {
    // اللوحة تملأ خانتها إن كانت بمقاسها، وإلا بقيت بحجمها في الوسط
    val w = g.w * g.k
    val h = g.h * g.k
    var m = GlanceModifier
        .let { if (g.slotW - w < g.slotW * .07f) it.fillMaxWidth() else it.width(w.dp) }
        .let { if (g.slotH - h < g.slotH * .07f) it.fillMaxHeight() else it.height(h.dp) }
    m = if (fill == null) m.background(ImageProvider(R.drawable.wg_card))
    else m.background(ImageProvider(R.drawable.wg_r24), colorFilter = ColorFilter.tint(ColorProvider(fill)))
    if (onClick != null) m = m.clickable(onClick)
    Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(m) {
            if (photo != null) Image(ImageProvider(cover(g, photo)), null, GlanceModifier.fillMaxSize(), androidx.glance.layout.ContentScale.FillBounds)
            content()
        }
    }
}

/** صورة المستخدم خلف الامتحان: تملأ البطاقة بزواياها المستديرة، ومعتّمة قليلًا لتُقرأ الكتابة فوقها. */
private fun cover(g: Wg, photo: Bitmap): Bitmap {
    val res = min(g.px, 2f)
    val b = Bitmap.createBitmap((g.w * res).toInt(), (g.h * res).toInt(), Bitmap.Config.ARGB_8888)
    val s = maxOf(b.width.toFloat() / photo.width, b.height.toFloat() / photo.height)
    val sw = (b.width / s).toInt().coerceIn(1, photo.width)
    val sh = (b.height / s).toInt().coerceIn(1, photo.height)
    val x = (photo.width - sw) / 2
    val y = (photo.height - sh) / 2
    Canvas(b).apply {
        val all = RectF(0f, 0f, b.width.toFloat(), b.height.toFloat())
        val r = 24f / g.k * res
        drawRoundRect(all, r, r, fill(-1))
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_IN) }
        drawBitmap(photo, Rect(x, y, x + sw, y + sh), all, p)
        drawPaint(Paint().apply {
            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_ATOP)
            shader = LinearGradient(0f, 0f, 0f, all.bottom, intArrayOf(0x99000000.toInt(), 0x59000000, 0x4D000000), null, Shader.TileMode.CLAMP)
        })
    }
    return b
}

@Composable
private fun Inside(g: Wg, a: Alignment, c: @Composable () -> Unit) =
    Box(GlanceModifier.fillMaxSize().padding(g.dp(g.pad)), contentAlignment = g.start(a)) { c() }

@Composable
private fun Dot(g: Wg, c: Color, s: Float = 10f) = Pic(g, s, s) { drawCircle(s / 2, s / 2, s / 2, fill(c.toArgb())) }

@Composable
private fun Ic(g: Wg, icon: Int, c: ColorProvider, s: Number) =
    Image(ImageProvider(icon), null, GlanceModifier.size(g.dp(s)), colorFilter = ColorFilter.tint(c))

@Composable
private fun Bar(g: Wg, f: Float, c: ColorProvider, h: Float, w: Float) = Box(GlanceModifier.width(g.dp(w)).height(g.dp(h))) {
    Pic(g, w, h, K.track) { drawRoundRect(RectF(0f, 0f, w, h), h / 2, h / 2, fill(-1)) }
    if (f > 0f) Pic(g, w, h, c) { val q = maxOf(w * f.coerceAtMost(1f), h); drawRoundRect(if (g.rtl) RectF(w - q, 0f, w, h) else RectF(0f, 0f, q, h), h / 2, h / 2, fill(-1)) }
}

@Composable
private fun Round(g: Wg, icon: Int, bg: ColorProvider, ink: ColorProvider, s: Float, label: String? = null, onClick: Action? = null) =
    Box(GlanceModifier.size(g.dp(s)).let { if (onClick != null) it.clickable(onClick) else it }, contentAlignment = Alignment.Center) {
        Pic(g, s, s, bg) { drawCircle(s / 2, s / 2, s / 2, fill(-1)) }
        Image(ImageProvider(icon), label, GlanceModifier.size(g.dp(s * .45f)), colorFilter = ColorFilter.tint(ink))
    }

/** حلقة بخط واحد سلس ونهايات مستديرة. */
@Composable
private fun Arc(g: Wg, z: Float, f: Float, c: ColorProvider, track: ColorProvider = K.track, th: Float = if (g.wide) .17f else .115f, onClick: Action? = null, inside: @Composable () -> Unit = {}) {
    val t = z * th
    val o = RectF(t / 2, t / 2, z - t / 2, z - t / 2)
    Box(GlanceModifier.size(g.dp(z)).let { if (onClick != null) it.clickable(onClick) else it }, contentAlignment = Alignment.Center) {
        Pic(g, z, z, track) { drawOval(o, line(-1, t)) }
        if (f > 0) Pic(g, z, z, c) { if (f >= 1f) drawOval(o, line(-1, t)) else drawArc(o, -90f, (360 * f).coerceAtLeast(.5f), false, line(-1, t)) }
        inside()
    }
}

/** قطر الحلقة في كل مقاس. */
private val Wg.ring get() = when (face) { Face.S -> 60f; Face.W -> 56f; Face.T -> min(iw, ih - 46); Face.L -> 90f; Face.XL -> 138f }

/** العنوان والقيمة فوق، والرسم أسفل الزاوية المقابلة، والتفاصيل أسفل زاوية البداية. */
@Composable
private fun Frame(
    g: Wg, title: String, onClick: Action, ink: ColorProvider = K.text, fill: Color? = null, art: Float = g.ring, big: Boolean = false,
    value: @Composable (Float, Int) -> Unit, details: (@Composable () -> Unit)? = null, draw: @Composable () -> Unit
) {
    val a = when (g.face) { Face.S -> if (big) 32 else 14; Face.W -> 21; Face.T -> 18; Face.L -> 24; Face.XL -> 28 }
    val tw = if (g.rows == 1) g.iw - art - 6 else g.iw
    Card(g, fill, onClick) {
        Inside(g, if (g.rows == 1) Alignment.CenterStart else Alignment.TopStart) {
            Co(g) {
                Tx(g, title, a, ink, 2, tw, fit = title.length < 14)
                Sp(g, h = if (g.rows == 1) 3 else 1)
                value(tw, when (g.face) { Face.S -> 12; Face.T -> 13; else -> a - 3 })
            }
        }
        if (details != null && g.rows > 1 && g.wide) Inside(g, Alignment.BottomStart) { details() }
        Inside(g, if (g.rows == 1) Alignment.CenterEnd else if (g.wide) Alignment.BottomEnd else Alignment.BottomCenter) { draw() }
    }
}

/** لا بيانات بعد: جملة وزر. */
@Composable
private fun Empty(g: Wg, title: String, sub: String, button: String, onClick: Action) = Card(g, onClick = onClick) {
    Inside(g, if (g.rows == 1) Alignment.CenterStart else Alignment.TopStart) {
        Co(g) {
            when (g.face) {
                Face.S -> { Tx(g, title, 14, K.text, 1, lines = 2); Sp(g, h = 4); Tx(g, button, 12.5f, K.link, 1, fit = true) }
                Face.W -> { Tx(g, title, 17, K.text, 1, fit = true); Sp(g, h = 4); Tx(g, sub, 12.5f, K.sub, fit = true) }
                else -> { Tx(g, title, if (g.wide) 20 else 16, K.text, 1, lines = 3); Sp(g, h = 5); Tx(g, sub, 12.5f, K.sub, lines = 3) }
            }
        }
    }
    if (g.rows > 1) Inside(g, Alignment.BottomCenter) {
        Box(GlanceModifier.width(g.dp(g.iw)).height(g.dp(40)), contentAlignment = Alignment.Center) {
            Pic(g, g.iw, 40f) { drawRoundRect(RectF(0f, 0f, g.iw, 40f), 20f, 20f, fill(Blue.toArgb())) }
            Tx(g, button, 14, K.white, 1, g.iw - 12, fit = true)
        }
    }
}

// ======================================================================
// كلمات مشتركة
// ======================================================================

/** «1 h 49 min». */
internal fun wDur(ms: Long): String {
    val m = ms / 60_000L
    return when {
        m < 60 -> L("$m د", "{1} min", m)
        m % 60 == 0L -> L("${m / 60} س", "{1} h", m / 60)
        else -> L("${m / 60} س ${m % 60} د", "{1} h {2} min", m / 60, m % 60)
    }
}

internal fun wDays(n: Int): String = L(when (n) { 1 -> "يوم"; 2 -> "يومان"; else -> "$n ${WidgetData.daysWord(n.toLong())}" }, "{1} {1|day|days}", n)
private fun wHours(n: Int): String = L(when (n) { 1 -> "ساعة"; 2 -> "ساعتان"; in 3..10 -> "$n ساعات"; else -> "$n ساعة" }, "{1} {1|hr|hrs}", n)
private fun inRow(n: Int): String = L(when (n) { 1 -> "متتالٍ"; 2 -> "متتاليان"; in 3..10 -> "متتالية"; else -> "متتاليًا" }, "in a row")

/** الساعات كبيرة وتحتها الدقائق، داخل الحلقة الصغيرة. */
@Composable
private fun InRing(g: Wg, z: Float, ms: Long) {
    val m = ms / 60_000L
    Mid {
        if (m >= 60) {
            Tx(g, L("${m / 60} س", "{1} h", m / 60), z * .27f, K.text, 2, z * .54f, fit = true)
            if (m % 60 > 0) Tx(g, L("${m % 60} د", "{1} min", m % 60), maxOf(11f, z * .13f), K.sub, 1, z * .64f)
        } else Tx(g, L("$m د", "{1} min", m), z * .2f, K.text, 2, z * .64f, fit = true)
    }
}

@Composable
private fun Flame(g: Wg, streak: Int, s: Int, size: Int, word: Boolean, maxW: Float) = Rw(g) {
    i { Ic(g, R.drawable.wg_flame, if (streak > 0) K.flame else ColorProvider(WGray), s) }
    i { Sp(g, 4) }
    i { Tx(g, if (word) wDays(streak) else "$streak", size, K.text, 1, maxW - s - 4, fit = true) }
}

// ======================================================================
// 1. الهدف اليومي
// ======================================================================

@Composable
internal fun GoalFace(g: Wg, d: WStudy, tap: Action) {
    val f = (d.today.toFloat() / d.goal).coerceIn(0f, 1f)
    val left = if (d.today >= d.goal) L("بلغت الهدف", "Goal reached") else L("باقي ${wDur(d.goal - d.today)}", "{1} left", wDur(d.goal - d.today))
    val z = g.ring
    Frame(g, L("اليوم", "Today"), tap, value = { w, a ->
        when (g.face) {
            Face.S -> if (d.streak > 999) Tx(g, "${d.streak}", 12, K.flame, 1) else Flame(g, d.streak, 13, 12, false, w)
            Face.T -> Tx(g, left, a, K.sub, 1, w, fit = true)
            else -> Tx(g, wDur(d.today), a, K.sub, 1, w, fit = true)
        }
    }, details = {
        Co(g) { Flame(g, d.streak, 18, 14, true, g.iw - z - 8); Sp(g, h = 4); Tx(g, left, 13, K.sub, 1, g.iw - z - 8, fit = true) }
    }) { Arc(g, z, f, K.blue) { if (!g.wide) InRing(g, z, d.today) } }
}

// ======================================================================
// 2. المؤقت
// ======================================================================

@Composable
internal fun TimerFace(g: Wg, t: WTimer, tap: Action, toggle: Action, stop: Action) {
    val on = t.phase != 0
    val col = if (on) t.color else null
    val dark = col != null && darkOn(col)
    val ink = if (!on) K.text else if (dark) ColorProvider(WInk) else K.white
    val soft = if (col == null) K.sub else mix(col, if (dark) WInk else Color.White, .84f)
    val glass = if (col == null) K.track else mix(col, if (dark) Color.Black else Color.White, .22f)
    val sz = when (g.face) { Face.S -> 18f; Face.W -> 27f; Face.T -> 34f; Face.L -> 40f; Face.XL -> 52f }
    val halt: @Composable (Float) -> Unit = { s -> Round(g, R.drawable.ph_stop, glass, ink, s, L("إنهاء", "End"), stop) }
    val main: @Composable (Float, Int) -> Unit = { z, i ->
        Arc(g, z, if (on) t.frac else 0f, if (on) ink else K.blue, glass, onClick = if (on) toggle else tap) {
            Ic(g, if (on && !t.paused) R.drawable.ph_pause else R.drawable.ph_play, if (on) ink else K.text, i)
        }
    }
    Frame(
        g, if (!on) L("تركيز", "Focus") else if (t.phase == 2) L("استراحة", "Break") else t.name, tap, ink, col,
        art = when (g.face) { Face.S -> 42f; Face.W -> if (on) 112f else 58f; else -> g.ring },
        value = { w, _ ->
            if (!on) Tx(g, WidgetData.clock(t.studyMin * 60_000L), sz, K.text, 2, w, fit = true)
            else if (t.paused) Tx(g, WidgetData.clock(t.left), sz, ink, 2, w, fit = true)
            else {
                // يعدّ كل ثانية وحده دون تحديث الويدجت، بخط الجهاز
                val rv = RemoteViews(g.ctx.packageName, R.layout.wg_chrono_lg)
                // ساعة فأكثر: الرقم أطول فيصغر
                rv.setTextViewTextSize(R.id.wg_chrono, android.util.TypedValue.COMPLEX_UNIT_DIP, sz * g.k * if (t.left >= 3_600_000L) .74f else 1f)
                rv.setTextColor(R.id.wg_chrono, if (dark) WInk.toArgb() else -1)
                rv.setChronometer(R.id.wg_chrono, SystemClock.elapsedRealtime() + t.left, null, true)
                rv.setChronometerCountDown(R.id.wg_chrono, true)
                AndroidRemoteViews(rv, GlanceModifier.wrapContentSize())
            }
        },
        details = {
            Co(g) {
                if (on) {
                    halt(if (g.face == Face.XL) 48f else 40f)
                    Sp(g, h = 7)
                    Tx(g, if (t.paused) L("متوقف", "Paused") else L("ينتهي ${t.ends}", "Ends {1}", t.ends), 12.5f, soft, 1, g.iw - g.ring - 6, fit = true)
                } else Tx(g, L("اضغط للبدء", "Tap to start"), 13, K.sub, 1, g.iw - g.ring - 6, fit = true)
            }
        }
    ) {
        when (g.face) {
            Face.S -> main(42f, 16)
            Face.W -> Rw(g) { if (on) { i { halt(44f) }; i { Sp(g, 10) } }; i { main(56f, 20) } }
            Face.T -> if (on) Rw(g, GlanceModifier.fillMaxWidth(), Alignment.Bottom) { i { halt(34f) }; i { Spacer(GlanceModifier.defaultWeight()) }; i { main(58f, 22) } } else main(80f, 28)
            Face.L -> main(90f, 30)
            Face.XL -> main(138f, 44)
        }
    }
}

// ======================================================================
// 3. البطاقات المستحقة
// ======================================================================

/** بطاقات فوق بعضها. */
@Composable
private fun Stack(g: Wg, w: Float, h: Float, c: Color, content: @Composable ColumnScope.() -> Unit) =
    Box(GlanceModifier.width(g.dp(w)).height(g.dp(h)), contentAlignment = Alignment.Center) {
        val tall = h > 80
        Pic(g, w, h) {
            val s = if (tall) 7f else 5f
            val r = if (tall) 15f else 11f
            drawRoundRect(RectF(s * 2, 0f, w - s * 2, h - s), r, r, fill(c.copy(alpha = .35f).toArgb()))
            drawRoundRect(RectF(s, s, w - s, h - s / 2), r, r, fill(c.copy(alpha = .6f).toArgb()))
            drawRoundRect(RectF(0f, s * 2, w, h), r, r, fill(c.toArgb()))
        }
        Column(GlanceModifier.padding(top = g.dp(if (tall) 13 else 9)), horizontalAlignment = Alignment.CenterHorizontally, content = content)
    }

@Composable
internal fun CardsFace(g: Wg, d: WDue, tap: Action) {
    val c = if (d.n == 0) WGray else Purple
    val unit = L(if (d.n in 3..10) "بطاقات مستحقة" else "بطاقة مستحقة", "{1|card due|cards due}", d.n)
    if (g.face == Face.S) {
        Card(g, onClick = tap) {
            Inside(g, Alignment.CenterStart) {
                Rw(g) {
                    i { Stack(g, 48f, 56f, c) { Tx(g, "${d.n}", 28, K.white, 2, 38f, fit = true) } }
                    i { Sp(g, 9) }
                    i { Tx(g, unit, 13, K.text, 1, g.iw - 58, 2) }
                }
            }
        }
        return
    }
    val w = when (g.face) { Face.W -> 74f; Face.T -> g.iw; Face.L -> 100f; else -> 126f }
    val h = when (g.face) { Face.W -> 60f; Face.T -> g.ih - 52; Face.L -> 94f; else -> 146f }
    Frame(
        g, L(if (d.n in 3..10) "${d.n} بطاقات" else "${d.n} بطاقة", "{1} {1|card|cards}", d.n), tap, art = w,
        value = { q, a -> Tx(g, if (d.n > 0) L("مستحقة اليوم", "due today") else L("أنهيت اليوم", "All done"), a, K.sub, 1, q, fit = true) },
        details = {
            val lw = g.iw - w - 14
            Co(g) {
                d.topics.take(3).forEach { (name, color, n) ->
                    Rw(g, GlanceModifier.width(g.dp(lw)).height(g.dp(23))) {
                        i { Dot(g, color) }
                        i { Sp(g, 7) }
                        i { Box(GlanceModifier.defaultWeight(), contentAlignment = g.start(Alignment.CenterStart)) { Tx(g, name, 13.5f, K.text, 1, lw - 40) } }
                        i { Tx(g, "$n", 13.5f, K.sub, 1) }
                    }
                }
            }
        }
    ) {
        Stack(g, w, h, c) {
            if (g.rows > 1) { Ic(g, R.drawable.ph_cards, K.white, if (g.face == Face.XL) 38 else 26); Sp(g, h = 6) }
            Tx(g, if (d.n > 0) L("راجع", "Review") else L("أضف بطاقة", "Add a card"), if (g.face == Face.XL) 16 else 13.5f, K.white, 1, w - 10, fit = true)
        }
    }
}

// ======================================================================
// 4. امتحان قريب
// ======================================================================

@Composable
internal fun ExamFace(g: Wg, e: WExam?, photo: Bitmap?, tap: Action) {
    if (e == null) {
        Empty(g, L("لا امتحانات قريبة", "No upcoming exams"), L("أضف موعدًا من المكتبة", "Add a date in the library"), L("المكتبة", "Library"), tap)
        return
    }
    val ink = if (photo != null) K.white else K.text
    val sub = if (photo != null) K.onPhoto else K.sub
    val n = e.days
    // ما بقي: الأيام والساعات، ثم الساعات وحدها، ثم الدقائق؛ وبلا ساعة محددة: الأيام أو «اليوم»
    val rest = if (!e.timed) "" else if (e.hours > 0) wHours(e.hours) else if (n == 0) L("${e.minutes} د", "{1} min", e.minutes) else ""
    val left = when {
        n == 0 && rest.isEmpty() -> L("اليوم", "Today")
        n == 0 -> rest
        rest.isEmpty() -> wDays(n)
        else -> L("${wDays(n)} و$rest", "{1}, {2}", wDays(n), rest)
    }
    val big = if (n > 0) "$n" else if (!e.timed) "" else if (e.hours > 0) "${e.hours}" else "${e.minutes}"
    val unit = when {
        n > 0 -> L(WidgetData.daysWord(n.toLong()), "{1|day|days}", n)
        !e.timed -> L("اليوم", "Today")
        e.hours > 0 -> L(if (e.hours in 3..10) "ساعات" else "ساعة", "{1|hr|hrs}", e.hours)
        else -> L("د", "min")
    }
    // الحلقة تمثل كم بقي: ممتلئة عند 30 يومًا فأكثر وتفرغ حتى الموعد
    val f = ((n + (e.hours + e.minutes / 60f) / 24f) / 30f).coerceIn(.01f, 1f)
    val z = if (g.face == Face.W) 54f else g.ring
    val ring: @Composable () -> Unit = {
        val t = z * if (g.wide) .185f else .12f
        val o = RectF(t / 2, t / 2, z - t / 2, z - t / 2)
        Box(GlanceModifier.size(g.dp(z)), contentAlignment = Alignment.Center) {
            Pic(g, z, z, if (photo != null) null else K.track) { drawOval(o, line(if (photo != null) 0x66000000 else -1, t)) }
            Pic(g, z, z) { if (f >= 1f) drawOval(o, line(e.color.toArgb(), t)) else drawArc(o, -90f, 360 * f, false, line(e.color.toArgb(), t)) }
            if (!g.wide) Mid {
                val w = z * .58f
                Tx(g, big, if (g.face == Face.S) 24 else 34, ink, 2, w, fit = true)
                Tx(g, unit, if (big.isEmpty()) (if (g.face == Face.S) 13 else 18) else if (g.face == Face.S) 11 else 12.5f, if (big.isEmpty()) ink else sub, 1, w, fit = true)
                if (g.face == Face.T && n > 0) Tx(g, rest, 12, sub, 0, w, fit = true)
            }
        }
    }
    Card(g, onClick = tap, photo = photo) {
        when (g.face) {
            Face.S -> Inside(g, Alignment.CenterStart) {
                val w = g.iw - z - 5
                Co(g) {
                    val two = " " in e.name && e.name.split(" ").all { it.length < 8 }
                    Tx(g, e.name, 13, ink, 2, w, if (two) 2 else 1, fit = e.name.length < 7)
                    Sp(g, h = 2)
                    Tx(g, if (n > 0 && rest.isNotEmpty()) (if (e.hours > 0) L("${e.hours} س", "{1} {1|hr|hrs}", e.hours) else rest) else e.time ?: L("امتحان", "Exam"), 12, sub, 1, w, fit = true)
                }
            }
            Face.T -> Inside(g, Alignment.TopStart) { Co(g) { Tx(g, e.name, 18, ink, 2); Tx(g, e.date, 12.5f, sub, fit = true) } }
            else -> {
                val a = when (g.face) { Face.W -> 22; Face.L -> 25; else -> 29 }
                val w = if (g.face == Face.W) g.iw - z - 8 else g.iw
                Inside(g, if (g.face == Face.W) Alignment.CenterStart else Alignment.TopStart) {
                    Co(g) { Tx(g, e.name, a, ink, 2, w); Sp(g, h = 2); Tx(g, left, a - 2, sub, 1, w, fit = true) }
                }
                if (g.rows > 1) Inside(g, Alignment.BottomStart) {
                    Co(g) { Tx(g, e.date, 14, ink, 1, g.iw - z - 8, fit = true); if (e.time != null) Tx(g, e.time, 13.5f, sub, 0, g.iw - z - 8) }
                }
            }
        }
        Inside(g, if (g.rows == 1) Alignment.CenterEnd else if (g.wide) Alignment.BottomEnd else Alignment.BottomCenter) { ring() }
    }
}

// ======================================================================
// 5. الاختصارات
// ======================================================================

@Composable
internal fun QuickFace(g: Wg, tap: (String) -> Action) {
    class Q(val icon: Int, val label: String, val short: String, val color: Color, val action: String)
    val qs = listOf(
        Q(R.drawable.ph_sticky_note, L("ملاحظة", "Note"), L("ملاحظة", "Note"), Yellow, "note"),
        Q(R.drawable.ph_add_page, L("استيراد PDF", "Import PDF"), "PDF", Blue, "import"),
        Q(R.drawable.ph_cards, L("بطاقة", "Card"), L("بطاقة", "Card"), Purple, "card"),
        Q(R.drawable.ph_mindmap, L("خريطة ذهنية", "Mind map"), L("خريطة", "Map"), Teal, "map")
    )
    val grid = g.face != Face.W
    val tw = if (grid) (g.w - 28) / 2 else (g.w - 44) / 4
    val th = if (grid) (g.h - 28) / 2 else g.h - 20
    val tile: @Composable (Q) -> Unit = { q ->
        val ink = if (darkOn(q.color)) ColorProvider(WInk) else K.white
        Box(GlanceModifier.width(g.dp(tw)).height(g.dp(th)).clickable(tap(q.action)), contentAlignment = Alignment.Center) {
            Pic(g, tw, th) { drawRoundRect(RectF(0f, 0f, tw, th), 14f, 14f, fill(q.color.toArgb())) }
            Mid {
                Image(ImageProvider(q.icon), q.label, GlanceModifier.size(g.dp(if (th > 90) 30 else if (th > 50) 23 else 19)), colorFilter = ColorFilter.tint(ink))
                if (th > 50) { Sp(g, h = 5); Tx(g, if (tw > 76) q.label else q.short, if (tw > 76) 13 else 12, ink, 1, tw - 6, fit = true) }
            }
        }
    }
    Card(g) {
        Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (grid) Column {
                Rw(g) { i { tile(qs[0]) }; i { Sp(g, 8) }; i { tile(qs[1]) } }
                Sp(g, h = 8)
                Rw(g) { i { tile(qs[2]) }; i { Sp(g, 8) }; i { tile(qs[3]) } }
            } else Rw(g) { qs.forEachIndexed { n, q -> if (n > 0) i { Sp(g, 8) }; i { tile(q) } } }
        }
    }
}

// ======================================================================
// 6. السلسلة — 7. وقت الأسبوع
// ======================================================================

@Composable
private fun WeekDots(g: Wg, week: List<WDay>, w: Float) = Pic(g, w, 34f) {
    val s = w / 7
    val r = min(s * .38f, 8f)
    week.forEachIndexed { n, d ->
        val cx = s * (if (g.rtl) 6 - n else n) + s / 2
        if (d.total >= 60_000L) drawCircle(cx, 9f, r, fill(FLAME)) else drawCircle(cx, 9f, r - .8f, line(0x736B7A90, 1.5f))
        drawText(d.letter, cx, 31f, g.letters(d.today))
    }
}

@Composable
internal fun StreakFace(g: Wg, d: WStudy, tap: Action) {
    val z = when (g.face) { Face.S -> 46f; Face.W -> 54f; Face.T -> 62f; Face.L -> 84f; Face.XL -> 124f }
    val flame: @Composable () -> Unit = { Ic(g, R.drawable.wg_flame, if (d.streak > 0) K.flame else ColorProvider(WGray), z) }
    val s = g.face == Face.S
    Frame(
        g, if (s) "${d.streak}" else wDays(d.streak), tap, art = z, big = s,
        value = { w, a -> Tx(g, if (s) L(WidgetData.daysWord(d.streak.toLong()), "{1|day|days}", d.streak) else inRow(d.streak), a, K.sub, 1, w, fit = true) },
        details = { WeekDots(g, d.week, g.iw - z - 10) }
    ) { if (g.face == Face.T) Mid { flame(); Sp(g, h = 8); WeekDots(g, d.week, g.iw - 2) } else flame() }
}

/** أعمدة الأسبوع: كل عمود يوم، وألوانه مواضيعه. */
@Composable
private fun WeekBars(g: Wg, week: List<WDay>, w: Float, h: Float, letters: Boolean) = Pic(g, w, h) {
    val ch = h - if (letters) 15f else 0f
    val step = w / 7
    val bw = min(step * .68f, 30f)
    val max = week.maxOf { d -> d.parts.sumOf { it.second } }.coerceAtLeast(1L)
    val r = min(bw / 4, 6f)
    week.forEachIndexed { n, d ->
        val cx = step * (if (g.rtl) 6 - n else n) + step / 2
        val sum = d.parts.sumOf { it.second }
        if (sum == 0L) drawRoundRect(RectF(cx - bw / 2, ch - 4, cx + bw / 2, ch), 2f, 2f, fill(FAINT))
        else {
            val least = min(4f, ch / d.parts.size - 2f)
            val full = (ch * sum / max).coerceAtLeast((least + 2) * d.parts.size - 2)
            // كل موضوع له أقل ارتفاع يُرى، والباقي حسب وقته
            val free = full - (least + 2) * d.parts.size + 2
            var y = ch
            d.parts.forEach { (c, ms) -> val hh = least + free * ms / sum; drawRoundRect(RectF(cx - bw / 2, y - hh, cx + bw / 2, y), min(r, hh / 2), min(r, hh / 2), fill(c.toArgb())); y -= hh + 2 }
        }
        if (letters) drawText(d.letter, cx, h - 2f, g.letters(d.today))
    }
}

@Composable
internal fun WeekFace(g: Wg, d: WStudy, tap: Action) {
    if (g.face == Face.S) {
        Card(g, onClick = tap) {
            Inside(g, Alignment.TopStart) { Tx(g, wDur(d.weekMs), 19, K.text, 2, fit = true) }
            Inside(g, Alignment.BottomCenter) { WeekBars(g, d.week, g.iw - 2, g.ih - 31, false) }
        }
        return
    }
    val w = if (g.face == Face.W) 108f else g.iw
    val h = g.ih - when (g.face) { Face.W -> 0; Face.T -> 48; Face.L -> 62; else -> 76 }
    Frame(g, L("هذا الأسبوع", "This week"), tap, art = w, value = { q, a -> Tx(g, wDur(d.weekMs), a, K.sub, 1, q, fit = true) }) { WeekBars(g, d.week, w, h, true) }
}

// ======================================================================
// 8. آخر ما قرأت
// ======================================================================

@Composable
internal fun RecentFace(g: Wg, docs: List<WFile>, home: Action, open: (String) -> Action) {
    val d = docs.firstOrNull()
    if (d == null) {
        Empty(g, L("لم تقرأ أي ملف بعد", "Nothing read yet"), L("ملفاتك الأخيرة تظهر هنا", "Your recent files show up here"), L("المكتبة", "Library"), home)
        return
    }
    val pages = L("ص ${d.page} من ${d.pages}", "p. {1} of {2}", d.page, d.pages)
    val color = ColorProvider(d.color)
    if (g.face == Face.S) {
        Card(g, onClick = open(d.id)) {
            Inside(g, Alignment.CenterStart) {
                Co(g) { Tx(g, d.name, 14.5f, K.text, 1, fit = d.name.length < 20); Tx(g, pages, 11.5f, K.sub, fit = true); Sp(g, h = 6); Bar(g, d.frac, color, 5f, g.iw) }
            }
        }
        return
    }
    val w = when (g.face) { Face.W -> 46f; Face.T -> g.iw; Face.L -> 76f; else -> 112f }
    val h = when (g.face) { Face.W -> 60f; Face.T -> g.ih - 48; Face.L -> 94f; else -> 142f }
    val ink = if (darkOn(d.color)) ColorProvider(WInk) else color
    Frame(
        g, d.name, open(d.id), art = w, value = { q, a -> Tx(g, pages, a, K.sub, 1, q, fit = true) },
        details = {
            val bw = g.iw - w - 16
            Co(g) {
                if (g.face == Face.XL) {
                    docs.drop(1).take(2).forEach { x ->
                        Rw(g, GlanceModifier.height(g.dp(25)).clickable(open(x.id))) { i { Dot(g, x.color) }; i { Sp(g, 7) }; i { Tx(g, x.name, 13, K.text, 1, bw - 18) } }
                    }
                    Sp(g, h = 14)
                }
                Tx(g, "${(d.frac * 100).toInt()}%", if (g.face == Face.XL) 24 else 20, K.text, 2)
                Sp(g, h = 5)
                Bar(g, d.frac, color, 7f, bw)
            }
        }
    ) {
        val one = g.face == Face.W
        Box(GlanceModifier.width(g.dp(w)).height(g.dp(h)), contentAlignment = if (one) Alignment.BottomCenter else g.start(Alignment.BottomEnd)) {
            Pic(g, w, h) {
                val r = if (one) 9f else 14f
                drawRoundRect(RectF(0f, 0f, w, h), r, r, fill(d.color.toArgb()))
                val m = w * .16f
                val t = if (one) 3f else 4.5f
                listOf(.95f, .7f, .84f).take(if (one) 2 else 3).forEachIndexed { n, q ->
                    val y = m + n * h * .1f
                    val lw = (w - 2 * m) * q
                    val x = if (g.rtl) w - m - lw else m
                    drawRoundRect(RectF(x, y, x + lw, y + t), t / 2, t / 2, fill(0xD9FFFFFF.toInt()))
                }
            }
            Box(GlanceModifier.padding(g.dp(8))) { Round(g, R.drawable.ph_play, K.white, ink, when (g.face) { Face.W -> 24f; Face.XL -> 38f; else -> 30f }) }
        }
    }
}

// ======================================================================
// 9. مراجعة سريعة
// ======================================================================

@Composable
internal fun ReviewFace(g: Wg, r: WReview?, add: Action, open: Action, reveal: Action, rate: (Int) -> Action) {
    if (r == null) {
        Empty(g, L("أنهيت مراجعة اليوم", "All done for today"), L("أضف بطاقات من ملفاتك", "Add cards from your files"), L("أضف بطاقة", "Add a card"), add)
        return
    }
    val dark = darkOn(r.color)
    val ink = if (dark) ColorProvider(WInk) else K.white
    val soft = mix(r.color, if (dark) WInk else Color.White, .84f)
    val count = L("${r.done} من ${r.total}", "{1} of {2}", r.done, r.total)
    val f = if (r.total == 0) 0f else r.done.toFloat() / r.total
    class B(val name: String, val color: Color, val days: Int, val rating: Int)
    val rates = listOf(B(L("صعب", "Hard"), Red, r.days[0], 1), B(L("جيد", "Good"), Blue, r.days[1], 2), B(L("سهل", "Easy"), WGreen, r.days[2], 3))
    when (g.face) {
        // الأصغر لا يتسع للسؤال والجواب: الضغط يفتح المراجعة في التطبيق
        Face.S -> Card(g, onClick = open) {
            Inside(g, Alignment.CenterStart) { Co(g) { Tx(g, L("مراجعة", "Review"), 14, K.text, 1, g.iw - 52, fit = true); Sp(g, h = 2); Tx(g, count, 12, K.sub, 0, g.iw - 52, fit = true) } }
            Inside(g, Alignment.CenterEnd) { Arc(g, 46f, f, ColorProvider(r.color)) { Ic(g, R.drawable.ph_cards, K.text, 18) } }
        }
        Face.W -> if (!r.shown) Card(g, onClick = reveal) {
            Inside(g, Alignment.CenterStart) { Co(g) { Tx(g, r.front, 15, K.text, 1, g.iw - 70, 2); Sp(g, h = 2); Tx(g, count, 12, K.sub) } }
            Inside(g, Alignment.CenterEnd) { Arc(g, 58f, f, ColorProvider(r.color)) { Ic(g, R.drawable.ph_cards, K.text, 22) } }
        } else Card(g) {
            Inside(g, Alignment.CenterStart) { Tx(g, r.back, 15, K.text, 1, g.iw - 134, 3) }
            Inside(g, Alignment.CenterEnd) {
                Rw(g) {
                    rates.forEachIndexed { n, b ->
                        if (n > 0) i { Sp(g, 4) }
                        i {
                            Column(GlanceModifier.width(g.dp(40)).clickable(rate(b.rating)), horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(GlanceModifier.size(g.dp(36)), contentAlignment = Alignment.Center) { Dot(g, b.color, 36f); Tx(g, CardReview.brief(b.days), 11.5f, K.white, 1, 32f, fit = true) }
                                Sp(g, h = 3)
                                Tx(g, b.name, 11.5f, K.sub, 1, 40f, fit = true)
                            }
                        }
                    }
                }
            }
        }
        else -> Card(g) {
            val box = ColorProvider(r.color)
            val w = g.iw - 22
            val head = if (g.wide) 44f else 37f
            val foot = if (!r.shown) 0f else when (g.face) { Face.T -> 40f; Face.L -> 46f; else -> 54f }
            val bh = g.ih - head - 9 - foot
            Inside(g, Alignment.TopStart) {
                Co(g) { Tx(g, if (g.wide) L("مراجعة سريعة", "Quick review") else L("مراجعة", "Review"), if (g.wide) 20 else 16, K.text, 2, g.iw - 44, fit = true); Tx(g, count, if (g.wide) 14 else 12.5f, K.sub, 1, g.iw - 44, fit = true) }
            }
            Inside(g, Alignment.TopEnd) { Arc(g, if (g.wide) 40f else 32f, f, box) }
            Box(GlanceModifier.fillMaxSize().padding(start = g.dp(g.pad), end = g.dp(g.pad), bottom = g.dp(g.pad + foot)), contentAlignment = Alignment.BottomCenter) {
                Box(GlanceModifier.width(g.dp(g.iw)).height(g.dp(bh)).let { if (r.shown) it else it.clickable(reveal) }, contentAlignment = Alignment.Center) {
                    Pic(g, g.iw, bh) { drawRoundRect(RectF(0f, 0f, g.iw, bh), 14f, 14f, fill(r.color.toArgb())) }
                    Mid {
                        if (!r.shown) {
                            Tx(g, r.front, if (g.wide) 17 else 13, ink, 1, w, when (g.face) { Face.T -> 4; Face.L -> 2; else -> 5 }, true)
                            Sp(g, h = 7)
                            Tx(g, if (g.wide) L("اضغط لإظهار الجواب", "Tap to show the answer") else L("اضغط للجواب", "Tap to show"), 12, soft, 0, w, fit = true)
                        } else {
                            if (g.face == Face.XL) { Tx(g, r.front, 12.5f, soft, 0, w, 2, true); Sp(g, h = 7) }
                            Tx(g, r.back, when (g.face) { Face.T -> 12.5f; Face.L -> 15f; else -> 18f }, ink, 1, w, when (g.face) { Face.T -> 3; Face.L -> 2; else -> 4 }, true)
                        }
                    }
                }
            }
            if (r.shown) Inside(g, Alignment.BottomCenter) {
                val gap = if (g.wide) 8f else 5f
                val bw = (g.iw - 2 * gap) / 3
                val rh = when (g.face) { Face.T -> 32f; Face.L -> 38f; else -> 46f }
                // الأسماء إن اتسعت كلها للأزرار الضيقة، وإلا المدد
                val names = rates.all { fits(g, it.name, 11f, 1, bw - 2) }
                Rw(g) {
                    rates.forEachIndexed { n, b ->
                        if (n > 0) i { Sp(g, gap) }
                        i {
                            Box(GlanceModifier.width(g.dp(bw)).height(g.dp(rh)).clickable(rate(b.rating)), contentAlignment = Alignment.Center) {
                                Pic(g, bw, rh) { drawRoundRect(RectF(0f, 0f, bw, rh), if (g.wide) 13f else 10f, if (g.wide) 13f else 10f, fill(b.color.toArgb())) }
                                if (!g.wide) Tx(g, if (names) b.name else CardReview.brief(b.days), 11.5f, K.white, 1, bw - 2, fit = true)
                                else Mid { Tx(g, b.name, 13.5f, K.white, 1, bw - 6, fit = true); Tx(g, Flashcards.intervalLabel(b.days), 11, K.white, 0, bw - 6) }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ======================================================================
// 10. خريطة الدراسة
// ======================================================================

private val HeatLevels = intArrayOf(FAINT, 0x5C2F7BEA, 0x992F7BEA.toInt(), 0xD12F7BEA.toInt(), 0xFF2F7BEA.toInt())

/** 0 لم يُدرس، ثم أقل من ربع الهدف، ونصفه، وكله، وبلوغه. */
internal fun heatLevel(ms: Long, goal: Long) = when {
    ms < 60_000L -> 0
    ms < goal / 4 -> 1
    ms < goal / 2 -> 2
    ms < goal -> 3
    else -> 4
}

@Composable
private fun WeekSquares(g: Wg, d: WStudy, w: Float) = Pic(g, w, 34f) {
    val q = min((w - 21f) / 7, 15f)
    val st = (w - q) / 6
    d.week.forEachIndexed { n, day ->
        val x = st * if (g.rtl) 6 - n else n
        drawRoundRect(RectF(x, 18 - q, x + q, 18f), 3.5f, 3.5f, fill(HeatLevels[heatLevel(day.total, d.goal)]))
        drawText(day.letter, x + q / 2, 31f, g.letters(day.today))
    }
}

@Composable
internal fun HeatFace(g: Wg, d: WStudy, tap: Action) = Card(g, onClick = tap) {
    val week = L("${wDur(d.weekMs)} هذا الأسبوع", "{1} this week", wDur(d.weekMs))
    when (g.face) {
        Face.S -> Inside(g, Alignment.Center) { Co(g) { Flame(g, d.streak, 19, 16, true, g.iw); Sp(g, h = 4); WeekSquares(g, d, g.iw - 2) } }
        Face.W -> {
            Inside(g, Alignment.CenterStart) { Flame(g, d.streak, 22, 17, true, g.iw * .45f - 8) }
            Inside(g, Alignment.CenterEnd) { WeekSquares(g, d, g.iw * .55f) }
        }
        else -> {
            when (g.face) {
                Face.T -> Inside(g, Alignment.TopStart) { Tx(g, wDays(d.streak), 18, K.text, 2, fit = true) }
                Face.L -> {
                    Inside(g, Alignment.TopStart) { Tx(g, wDays(d.streak), 21, K.text, 2, g.iw - 128, fit = true) }
                    Box(GlanceModifier.fillMaxSize().padding(start = g.dp(g.pad), end = g.dp(g.pad), top = g.dp(g.pad + 5)), contentAlignment = g.start(Alignment.TopEnd)) { Tx(g, week, 13, K.sub, 1, 122f, fit = true) }
                }
                else -> Inside(g, Alignment.TopStart) {
                    Co(g) {
                        Tx(g, L("${wDays(d.streak)} ${inRow(d.streak)}", "{1} {1|day|days} in a row", d.streak), 25, K.text, 2, fit = true)
                        Sp(g, h = 2)
                        Tx(g, week, 17, K.sub, 1, fit = true)
                    }
                }
            }
            val gap = 3.5f
            val c = min((g.ih - (if (g.face == Face.XL) 78 else 50) - 6 * gap) / 7, 27f)
            val w = g.iw - 2
            val weeks = ((w + gap) / (c + gap)).toInt().coerceAtMost(26)
            val cw = (w - (weeks - 1) * gap) / weeks
            val grid = 7 * c + 6 * gap
            Inside(g, Alignment.BottomCenter) {
                Pic(g, w, grid + 17) {
                    val first = WidgetData.weekStart(d.now).minusWeeks(weeks - 1L)
                    val p = fill(LETTER).apply { textSize = 11f; typeface = Faces[g.ctx, 0] }
                    val marks = ArrayList<Pair<Float, String>>()
                    for (n in 0 until weeks) {
                        val x = (if (g.rtl) weeks - 1 - n else n) * (cw + gap)
                        for (row in 0..6) {
                            val day = first.plusDays(n * 7L + row)
                            if (day.isAfter(d.now)) continue
                            val y = row * (c + gap)
                            drawRoundRect(RectF(x, y, x + cw, y + c), 3.5f, 3.5f, fill(HeatLevels[heatLevel(d.days[day.toString()] ?: 0L, d.goal)]))
                            if (day.dayOfMonth == 1) {
                                val s = day.format(java.time.format.DateTimeFormatter.ofPattern("MMM", I18n.locale)).removeSuffix(".")
                                val lw = p.measureText(s)
                                marks.add((if (g.rtl) (x + cw - lw).coerceAtLeast(0f) else x.coerceAtMost(w - lw)) to s)
                            }
                        }
                    }
                    // الأحدث أولًا، ولا يتلامس اسما شهرين
                    var last: RectF? = null
                    marks.asReversed().forEach { (x, s) ->
                        val b = RectF(x, 0f, x + p.measureText(s), 1f)
                        val o = last
                        if (o == null || b.right + 5 < o.left || b.left > o.right + 5) { drawText(s, x, grid + 14, p); last = b }
                    }
                }
            }
        }
    }
}

// ======================================================================
// 11. المواضيع هذا الشهر
// ======================================================================

@Composable
internal fun TopicsFace(g: Wg, d: WStudy, tap: Action, start: Action) {
    if (d.topics.isEmpty()) {
        Empty(g, L("لا وقت دراسة بعد", "No study time yet"), L("مواضيع هذا الشهر تظهر هنا", "This month’s topics show up here"), L("ابدأ الدراسة", "Start studying"), start)
        return
    }
    val sum = d.topics.sumOf { it.ms }
    fun pct(t: WTopic) = "${Math.round(t.ms * 100f / sum)}%"
    val z = if (g.face == Face.XL) 114f else g.ring
    val n = if (g.face == Face.XL) 6 else 4
    val many = d.topics.size > n
    Frame(g, if (g.face == Face.S) L("الشهر", "Month") else L("هذا الشهر", "This month"), tap, value = { w, a ->
        if (g.wide) Tx(g, wDur(sum), a, K.sub, 1, w, fit = true)
        else Rw(g) {
            val t = d.topics[0]
            i { Dot(g, t.color, 8f) }
            i { Sp(g, 4) }
            i { Tx(g, if (g.face == Face.S) pct(t) else t.name, a, K.sub, 1, w - 14, fit = g.face == Face.S || t.name.length < 12) }
        }
    }, details = {
        val lw = g.iw - z - 14
        Co(g) {
            d.topics.take(if (many) n - 1 else n).forEach { t ->
                Rw(g, GlanceModifier.width(g.dp(lw)).height(g.dp(22))) {
                    i { Dot(g, t.color) }
                    i { Sp(g, 6) }
                    i { Box(GlanceModifier.defaultWeight(), contentAlignment = g.start(Alignment.CenterStart)) { Tx(g, t.name, 13, K.text, 1, lw - 50, fit = t.name.length < 10) } }
                    i { Tx(g, pct(t), 12, K.sub, 1) }
                }
            }
            if (many) Box(GlanceModifier.height(g.dp(22)), contentAlignment = Alignment.Center) { val x = d.topics.size - n + 1; Tx(g, L("+$x أخرى", "+{1} more", x), 12.5f, K.sub, 1, lw, fit = true) }
        }
    }) {
        Box(GlanceModifier.size(g.dp(z)), contentAlignment = Alignment.Center) {
            Pic(g, z, z) {
                val w = z * if (g.wide) .15f else .115f
                val r = z / 2 - w / 2 - .5f
                val o = RectF(z / 2 - r, z / 2 - r, z / 2 + r, z / 2 + r)
                if (d.topics.size == 1) drawOval(o, line(d.topics[0].color.toArgb(), w))
                else {
                    val cap = Math.toDegrees((w / 2 / r).toDouble()).toFloat()
                    val gap = 2.6f
                    val sweeps = ringSweeps(d.topics.map { it.ms.toFloat() / sum }, 2 * cap + gap + .6f)
                    var a = -90f
                    d.topics.forEachIndexed { k, t -> drawArc(o, a + cap + gap / 2, (sweeps[k] - 2 * cap - gap).coerceAtLeast(.6f), false, line(t.color.toArgb(), w)); a += sweeps[k] }
                }
            }
            if (!g.wide) InRing(g, z, sum)
        }
    }
}
