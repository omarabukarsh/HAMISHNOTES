package com.hamishnotes.app

import android.content.Context
import android.graphics.PorterDuff
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * الرسوم المتحركة التي تشرح الأدوات: شاشة القارئ مصغّرة بأشرطتها وأيقوناتها الحقيقية وألوان المظهر الحالي،
 * بلا نص حقيقي (خطوط رمادية وخط يد بلا حروف). كل رسم مشهدان: قبل الأداة ثم بعدها.
 * الإحداثيات كلها على لوحة 480×240 تُكبَّر إلى عرض المكان.
 */

private const val DEMO_W = 480f
private const val DEMO_H = 240f
/** بداية المشهد الثاني، ومدة التلاشي بين المشهدين (من دورة كاملة = 1). */
private const val DEMO_CUT = 0.46f
private const val DEMO_FADE = 0.05f
private const val DEMO_MS = 6000

private val InkBlue = Color(0xFF1565C0)
private val InkRed = Color(0xFFC62828)
private val InkGreen = Color(0xFF2E7D32)
private val BarBlue = Color(0xFF1265DB)
private val PageLine = Color(0xFFCBD2DC)
private val TapOrange = Color(0xFFFF9F0A)
private val HlYellow = Color(0xFFFFEB3B)
private val HlGreen = Color(0xFF69F0AE)
private val RibbonGold = Color(0xFFC9A44C)
private val RecRed = Color(0xFFE5484D)
private val TapeColor = Color(0xFFF2A65A)
private val NoteYellow = Color(0xFFF7E78F)

private val DemoStickers = listOf("bulb", "brain", "books", "bolt", "balloon", "cactus", "bird", "book")

/** رسم متحرك يشرح الأداة [id]، بنسبة عرض إلى ارتفاع 2:1. */
@Composable
fun ToolDemo(id: String, modifier: Modifier) {
    val t = rememberInfiniteTransition(label = "demo").animateFloat(
        0f, 1f, infiniteRepeatable(tween(DEMO_MS, easing = LinearEasing), RepeatMode.Restart), label = "t"
    )
    val ctx = LocalContext.current
    val art = remember(id, ThemeState.light) { DemoArt(ctx) }
    // الملصقات تُرسم في الخلفية، ويظهر كل واحد حين يجهز
    if (id == "stickers") LaunchedEffect(Unit) {
        StickerArt.init(ctx)
        withContext(Dispatchers.Default) { DemoStickers.forEach { StickerArt.load(it, StickerArt.bucket(200f)) } }
    }
    Canvas(modifier.clip(RoundedCornerShape(14.dp))) { drawToolDemo(id, t.value, art) }
}

/** لحظة [t] (0..1) من شرح الأداة. تُقرأ وقت الرسم فقط، فلا يُعاد تركيب شيء في كل إطار. */
internal fun DrawScope.drawToolDemo(id: String, t: Float, art: DemoArt) {
    val k = size.width / DEMO_W
    withTransform({ scale(k, k, Offset.Zero) }) {
        val s = DemoStage(this, art, k)
        // نهاية الدورة بالضبط (الحركة موقوفة في النظام): المشهد الثاني كاملًا
        if (t >= 1f) { s.scene(id, true, 1f); return@withTransform }
        if (t < DEMO_CUT) {
            s.scene(id, false, t / (DEMO_CUT - 0.04f))
            // المشهد الثاني من الدورة السابقة يتلاشى
            if (t < DEMO_FADE) s.faded(1f - t / DEMO_FADE) { s.scene(id, true, 1f) }
        } else {
            val a = (t - DEMO_CUT) / DEMO_FADE
            if (a < 1f) s.scene(id, false, 1f)
            s.faded(a.coerceAtMost(1f)) { s.scene(id, true, (t - DEMO_CUT) / (0.93f - DEMO_CUT)) }
        }
    }
}

/** ما يُحسب مرة واحدة لكل رسم: صور الأيقونات والمسارات. */
internal class DemoArt(private val ctx: Context) {
    private val icons = HashMap<Long, ImageBitmap?>()
    private val paths = HashMap<String, Path>()
    private val hands = HashMap<Long, FloatArray>()

    fun icon(id: Int, px: Int, tint: Color): ImageBitmap? =
        icons.getOrPut(((id and 0xFFFF).toLong() shl 44) or ((px and 0xFFF).toLong() shl 32) or (tint.toArgb().toLong() and 0xFFFFFFFFL)) {
            if (px < 1) return@getOrPut null
            val d = ctx.getDrawable(id)?.mutate() ?: return@getOrPut null
            val b = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888)
            d.setTintMode(PorterDuff.Mode.SRC_IN)
            d.setTint(tint.toArgb())
            d.setBounds(0, 0, px, px)
            d.draw(android.graphics.Canvas(b))
            b.asImageBitmap()
        }

    fun path(d: String): Path = paths.getOrPut(d) { PathParser().parsePathString(d).toPath() }

    /** نقاط خط يد بلا حروف: حلقات متتابعة تتغير أحجامها. */
    fun hand(x: Float, y: Float, w: Float, h: Float, per: Float): FloatArray =
        hands.getOrPut(((x * 7 + y * 4801).toLong() shl 32) xor (w * 13 + h * 9973 + per * 101).toLong()) {
            val n = (w * 1.6f).roundToInt()
            FloatArray((n + 1) * 2).also { out ->
                for (i in 0..n) {
                    val t = i / n.toFloat()
                    val a = t * w / per * PI.toFloat() * 2f
                    val k = 1f + .45f * sin(t * 17f + x)
                    out[i * 2] = x + t * w - sin(a) * h * .42f
                    out[i * 2 + 1] = y - cos(a + .5f) * h * .5f * k
                }
            }
        }
}

private class DemoStage(private val d: DrawScope, private val art: DemoArt, private val px: Float) {
    // ------------------------------------------------------------ أدوات الرسم

    fun faded(alpha: Float, body: () -> Unit) {
        if (alpha <= 0.001f) return
        if (alpha >= 0.999f) { body(); return }
        val c = d.drawContext.canvas
        c.saveLayer(Rect(0f, 0f, DEMO_W, DEMO_H), Paint().apply { this.alpha = alpha })
        body()
        c.restore()
    }

    fun rr(x: Float, y: Float, w: Float, h: Float, r: Float, c: Color) {
        if (w > 0f && h > 0f) d.drawRoundRect(c, Offset(x, y), Size(w, h), CornerRadius(minOf(r, w / 2f, h / 2f)))
    }

    fun box(x: Float, y: Float, w: Float, h: Float, r: Float, c: Color, sw: Float = 1f, dash: PathEffect? = null) {
        if (w > 0f && h > 0f) d.drawRoundRect(c, Offset(x, y), Size(w, h), CornerRadius(r), Stroke(sw, pathEffect = dash))
    }

    fun ci(x: Float, y: Float, r: Float, c: Color) { if (r > 0f) d.drawCircle(c, r, Offset(x, y)) }
    fun ring(x: Float, y: Float, r: Float, c: Color, sw: Float, dash: PathEffect? = null) { if (r > 0f) d.drawCircle(c, r, Offset(x, y), style = Stroke(sw, pathEffect = dash)) }
    fun ln(x1: Float, y1: Float, x2: Float, y2: Float, c: Color, w: Float = 2f, dash: PathEffect? = null) =
        d.drawLine(c, Offset(x1, y1), Offset(x2, y2), w, StrokeCap.Round, dash)

    fun st(w: Float, dash: PathEffect? = null) = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = dash)
    fun pa(p: String, c: Color, w: Float = 2f, dash: PathEffect? = null) = d.drawPath(art.path(p), c, style = st(w, dash))
    fun fill(p: String, c: Color) = d.drawPath(art.path(p), c, style = Fill)
    fun dash(a: Float, b: Float) = PathEffect.dashPathEffect(floatArrayOf(a, b))

    /** جزء من مسار (0..1): كأنه يُرسم الآن. يعيد نهايته ليوضع القلم عندها. */
    fun part(p: String, c: Color, w: Float, upto: Float, dash: PathEffect? = null): Offset {
        val m = androidx.compose.ui.graphics.PathMeasure().apply { setPath(art.path(p), false) }
        val out = Path()
        val len = m.length * upto.coerceIn(0f, 1f)
        if (len > 0f) { m.getSegment(0f, len, out, true); d.drawPath(out, c, style = st(w, dash)) }
        return m.getPosition(len)
    }

    fun ic(id: Int, x: Float, y: Float, s: Float, c: Color, rot: Float = 0f) {
        val b = art.icon(id, (s * px).roundToInt(), c) ?: return
        d.withTransform({
            translate(x - s / 2f, y - s / 2f)
            if (rot != 0f) rotate(rot, Offset(s / 2f, s / 2f))
            scale(1f / px, 1f / px, Offset.Zero)
        }) { drawImage(b) }
    }

    fun shadow(x: Float, y: Float, w: Float, h: Float, r: Float) {
        for (i in 3 downTo 1) rr(x - i, y - i + 2f, w + i * 2f, h + i * 2f, r + i, Color.Black.copy(alpha = .07f))
    }

    fun bar(x: Float, y: Float, w: Float, h: Float = 26f, r: Float = 9f) {
        shadow(x, y, w, h, r)
        rr(x, y, w, h, r, Palette.BarBg)
        box(x, y, w, h, r, Palette.BarLine)
    }

    fun drawer(x: Float, y: Float, w: Float, h: Float) {
        shadow(x, y, w, h, 11f)
        rr(x, y, w, h, 11f, Palette.Surface)
        box(x, y, w, h, 11f, Palette.Divider)
    }

    /** خط يد حتى [upto] من طوله؛ يعيد مكان رأس القلم. */
    fun hand(x: Float, y: Float, w: Float, h: Float = 9f, c: Color = InkBlue, sw: Float = 2.4f, upto: Float = 1f, per: Float = 11f): Offset {
        val pts = art.hand(x, y, w, h, per)
        val last = (((pts.size / 2) - 1) * upto.coerceIn(0f, 1f)).toInt()
        if (last > 0) {
            val p = Path()
            p.moveTo(pts[0], pts[1])
            for (i in 1..last) p.lineTo(pts[i * 2], pts[i * 2 + 1])
            d.drawPath(p, c, style = st(sw))
        }
        return Offset(pts[last * 2], pts[last * 2 + 1])
    }

    private val lineW = floatArrayOf(1f, .93f, .6f, .97f, .88f, .5f)
    fun lines(x: Float, y: Float, w: Float, n: Int, g: Float = 17f, c: Color = PageLine, h: Float = 6f) {
        for (i in 0 until n) rr(x, y + i * g, w * lineW[i % 6], h, h / 2f, c)
    }

    fun pen(at: Offset, c: Color = InkBlue) = d.withTransform({ translate(at.x, at.y); rotate(35f, Offset.Zero) }) {
        drawPath(art.path("M0 0L-4.5 -12H4.5Z"), Color(0xFFF3D9B1))
        drawPath(art.path("M0 0L-1.7 -4.6H1.7Z"), c)
        drawRoundRect(Color(0xFF2B2F38), Offset(-4.5f, -52f), Size(9f, 40f), CornerRadius(2.5f))
        drawRoundRect(Color.White, Offset(-4.5f, -52f), Size(9f, 40f), CornerRadius(2.5f), Stroke(.8f))
        drawRect(c, Offset(-4.5f, -20f), Size(9f, 4f))
    }

    /** إصبع يضغط: تتسع هالته مع [p] (0..1). */
    fun tap(x: Float, y: Float, k: Float = 1f, p: Float = 1f) {
        if (p <= 0f) return
        val wave = sin(p.coerceIn(0f, 1f) * PI.toFloat())
        ci(x, y, (15f + 5f * wave) * k, TapOrange.copy(alpha = .25f))
        ci(x, y, (8f - 1.2f * wave) * k, TapOrange.copy(alpha = .9f))
        ring(x, y, (8f - 1.2f * wave) * k, Color.White, 1.6f)
    }

    fun arrow(x1: Float, y1: Float, x2: Float, y2: Float, c: Color = TapOrange, p: Float = 1f) {
        if (p <= 0.02f) return
        val ex = x1 + (x2 - x1) * p
        val ey = y1 + (y2 - y1) * p
        val a = atan2(y2 - y1, x2 - x1)
        ln(x1, y1, ex, ey, c, 2.6f)
        for (k in floatArrayOf(.6f, -.6f)) ln(ex, ey, ex - 8f * cos(a + k), ey - 8f * sin(a + k), c, 2.6f)
    }

    fun hl(x: Float, y: Float, w: Float, c: Color = HlYellow, h: Float = 14f, upto: Float = 1f) {
        if (upto <= 0f) return
        d.drawRoundRect(c, Offset(x - 3f, y - 4f), Size((w + 6f) * upto, h), CornerRadius(4.5f), blendMode = BlendMode.Multiply)
    }

    fun page(x: Float = 14f, y: Float = 42f, w: Float = 452f, h: Float = 210f, f: Color = Color.White) = rr(x, y, w, h, 2f, f)
    fun rail() = d.drawRect(Palette.ChromeRail, Offset.Zero, Size(DEMO_W, DEMO_H))

    /** صفحة مصغّرة بأسطرها. */
    fun mini(x: Float, y: Float, w: Float, h: Float, n: Int = 5, border: Color? = null) {
        rr(x, y, w, h, 2.5f, Color.White)
        box(x, y, w, h, 2.5f, border ?: Color(0x22000000), if (border != null) 2.2f else 1f)
        lines(x + w * .12f, y + h * .13f, w * .76f, n, h * .15f, PageLine, maxOf(2.6f, h * .045f))
    }

    fun handles(x: Float, y: Float, w: Float, h: Float) {
        box(x, y, w, h, 2f, BarBlue, 1.6f)
        for (px in floatArrayOf(x, x + w)) for (py in floatArrayOf(y, y + h)) { ci(px, py, 4f, Color.White); ring(px, py, 4f, BarBlue, 1.8f) }
    }

    fun photo(x: Float, y: Float, w: Float, h: Float, k: Int = 0) {
        val c = when (k % 3) {
            0 -> Triple(Color(0xFFCFE6F8), Color(0xFF5B8DB8), Color(0xFF3E6E99))
            1 -> Triple(Color(0xFFFBE3C8), Color(0xFFE59B5B), Color(0xFFB86B3A))
            else -> Triple(Color(0xFFD8F0DA), Color(0xFF6FAE78), Color(0xFF3F7F4B))
        }
        d.clipRect(x, y, x + w, y + h) {
            withTransform({ translate(x, y); scale(w / 100f, h / 70f, Offset.Zero) }) {
                drawRect(c.first, Offset.Zero, Size(100f, 70f))
                drawCircle(Color(0xFFF4C95D), 8f, Offset(76f, 18f))
                drawPath(art.path("M0 70L34 26L62 70Z"), c.second)
                drawPath(art.path("M36 70L68 38L100 70Z"), c.third)
            }
        }
    }

    /** ملصق حقيقي من ملصقات التطبيق (على لوحة 100×100). */
    fun sticker(key: String, x: Float, y: Float, s: Float) {
        val b = StickerArt.anyCached(key) ?: return
        d.withTransform({ translate(x - s / 2f, y - s / 2f); scale(s / b.width, s / b.height, Offset.Zero) }) {
            drawImage(b, filterQuality = androidx.compose.ui.graphics.FilterQuality.High)
        }
    }

    fun wave(x: Float, y: Float, n: Int, c: Color, h: Float = 16f, step: Float = 4f, shift: Float = 0f) {
        for (i in 0 until n) {
            val k = abs(sin(i * 1.7f + shift) + sin(i * .6f + shift * .5f)) / 2f * h + 2f
            ln(x + i * step, y - k / 2f, x + i * step, y + k / 2f, c, 2f)
        }
    }

    // ------------------------------------------------------------ أشرطة القارئ

    private val white = Color.White
    private val soft get() = Palette.SoftFill
    /** أسطر النص داخل النوافذ. */
    private val ph get() = if (ThemeState.light) Color(0xFFD3D8E0) else Color(0xFF464B56)
    private val danger get() = if (ThemeState.light) Palette.Danger else Color(0xFFFF8A80)
    private val ok get() = if (ThemeState.light) Color(0xFF22C55E) else Color(0xFF4ADE80)

    private val topIcons = listOf(
        "pages" to R.drawable.ph_pages, "bookmark" to R.drawable.ph_bookmark, "timer" to R.drawable.ph_timer, "eye" to R.drawable.ph_eye,
        "pen" to R.drawable.ph_pen_nib, "eraser" to R.drawable.ph_eraser, "laser" to R.drawable.ph_laser, "lasso" to R.drawable.ph_lasso,
        "shapes" to R.drawable.ph_shapes, "tape" to R.drawable.ph_tape, "caret" to R.drawable.ph_caret_down, "fit" to R.drawable.ph_fit,
        "more" to R.drawable.ph_more, "summary" to R.drawable.ph_summary
    )
    private val topX = floatArrayOf(22f, 58f, 84f, 110f, 164f, 191f, 218f, 245f, 272f, 299f, 328f, 392f, 422f, 455f)
    private fun posOf(n: String) = topX[topIcons.indexOfFirst { it.first == n }]

    /** الشريط الأزرق، والأداة [sel] مختارة فيه. */
    fun top(sel: String = "", ins: Boolean = false, hl: Boolean = false, dot: Boolean = false, show: String = "") {
        shadow(8f, 5f, 464f, 31f, 10f)
        rr(8f, 5f, 464f, 31f, 10f, Palette.ChromeBg)
        for (i in topIcons.indices) {
            val (n, icon) = topIcons[i]
            val on = n == sel
            if (!on && n != show && (n == "bookmark" || n == "timer" || n == "eye" || n == "fit")) continue
            val x = topX[i]
            if (on) rr(x - 12.5f, 8f, 25f, 25f, 7f, Palette.ChromeChip)
            val id = when {
                n == "caret" && ins -> R.drawable.ph_caret_up
                n == "pen" && hl -> if (on) R.drawable.ph_highlighter_fill else R.drawable.ph_highlighter
                !on -> icon
                n == "pen" -> R.drawable.ph_pen_nib_fill
                n == "eraser" -> R.drawable.ph_eraser_fill
                n == "laser" -> R.drawable.ph_laser_fill
                n == "bookmark" -> R.drawable.ph_bookmark_fill
                else -> icon
            }
            ic(id, x, 20.5f, 16f, if (on) Palette.ChromeOnChip else Palette.ChromeFg)
            if (on) rr(x - 4.5f, 29.5f, 9f, 2f, 1f, Palette.Gold)
        }
        ln(39f, 12f, 39f, 29f, Palette.ChromeLine, 1f)
        ln(438f, 12f, 438f, 29f, Palette.ChromeLine, 1f)
        if (dot) ci(92f, 13f, 3.2f, ok)
    }

    private val insIcons = intArrayOf(
        R.drawable.ph_image, R.drawable.ph_sticker, R.drawable.ph_text, R.drawable.ph_sticky_note, R.drawable.ph_link, R.drawable.ph_split,
        R.drawable.ph_mic, R.drawable.ph_zoom_write, R.drawable.ph_add_page, R.drawable.ph_search, R.drawable.ph_export, R.drawable.ph_moon
    )
    private fun insX(id: Int) = 97f + insIcons.indexOf(id) * 26f

    /** شريط الإدراج تحت السهم، والأداة [sel] مختارة فيه. */
    fun insert(sel: Int, rec: Boolean = false) {
        bar(80f, 42f, 320f)
        for (n in insIcons) {
            val x = insX(n)
            val on = n == sel
            if (on) rr(x - 11.5f, 43.5f, 23f, 23f, 7f, Palette.BarChip)
            if (on && rec) ci(x, 55f, 5f, RecRed) else ic(n, x, 55f, 14.5f, if (on) Palette.BarOnChip else Palette.BarMuted)
        }
    }

    /** شريط الأقلام: [kind] 0 قلم، 2 هايلايتر. */
    fun penbar(kind: Int = 0, col: Int = 1, size: Int = 1, star: Boolean = false, aa: Boolean = false) {
        bar(72f, 42f, 336f)
        val icons = intArrayOf(R.drawable.ph_pen_nib, R.drawable.ph_pencil, R.drawable.ph_highlighter)
        for (i in 0..2) {
            val x = 88f + i * 26f
            val on = i == kind
            if (on) rr(x - 11.5f, 43.5f, 23f, 23f, 7f, Palette.BarChip)
            ic(if (!on) icons[i] else if (i == 0) R.drawable.ph_pen_nib_fill else R.drawable.ph_highlighter_fill, x, 55f, 15f, if (on) Palette.BarOnChip else Palette.BarMuted)
        }
        ln(157f, 48f, 157f, 62f, Palette.BarLine, 1f)
        ic(if (star) R.drawable.ph_star_fill else R.drawable.ph_star, 171f, 55f, 14.5f, Palette.GoldDeep)
        ic(R.drawable.ph_beautify, 197f, 55f, 15f, if (aa) Palette.GoldDeep else Palette.BarMuted)
        if (aa) ci(205f, 48f, 3f, Palette.Gold)
        ln(214f, 48f, 214f, 62f, Palette.BarLine, 1f)
        for (i in 0..2) {
            val x = 230f + i * 24f
            if (i == col) ring(x, 55f, 9.6f, Palette.BarFg, 1.8f)
            val c = if (kind == 2) (when (i) { 0 -> HlYellow; 1 -> HlGreen; else -> Color(0xFFFF80AB) }) else (when (i) { 0 -> Color.Black; 1 -> InkBlue; else -> InkRed })
            ci(x, 55f, 6.8f, c)
            ring(x, 55f, 6.8f, if (ThemeState.light) Color(0x22000000) else Color(0x55FFFFFF), 1f)
        }
        ic(R.drawable.ph_plus, 300f, 55f, 12f, Palette.BarMuted)
        ln(314f, 48f, 314f, 62f, Palette.BarLine, 1f)
        for (i in 0..2) {
            val x = 329f + i * 22f
            val h = when (i) { 0 -> 2f; 1 -> 4f; else -> 7f }
            if (i == size) rr(x - 10f, 45f, 20f, 20f, 6f, Palette.BarPresetChip)
            rr(x - 6.5f, 55f - h / 2f, 13f, h, h / 2f, Palette.BarFg)
        }
    }

    /** شريط صغير فوق التحديد، والزر [hot] مضغوط. */
    fun ctx(x: Float, y: Float, hot: Int, vararg items: Int) {
        val w = items.size * 34f + 6f
        d.withTransform({ translate(x, y + 24f) }) { drawPath(art.path("M-6 0L0 7L6 0Z"), Palette.BarBg) }
        bar(x - w / 2f, y, w, 25f)
        for (i in items.indices) {
            val cx = x - w / 2f + 20f + i * 34f
            if (i == hot) rr(cx - 15f, y + 3f, 30f, 19f, 6f, BarBlue)
            ic(items[i], cx, y + 12.5f, 13.5f, if (i == hot) white else if (items[i] == R.drawable.ph_trash) danger else Palette.BarFg)
        }
    }

    /** درج الصفحات بتبويباته الأربعة، والتبويب [tab] مفتوح. */
    fun pagesDrawer(tab: Int) {
        drawer(8f, 42f, 172f, 200f)
        rr(34f, 50f, 120f, 24f, 8f, soft)
        val icons = intArrayOf(R.drawable.ph_grid, R.drawable.ph_list, R.drawable.ph_bookmark, R.drawable.ph_waveform)
        for (i in 0..3) {
            if (i == tab) rr(37f + i * 29f, 52f, 28f, 20f, 6f, Palette.Surface)
            ic(icons[i], 51f + i * 29f, 62f, 13f, if (i == tab) Palette.NavyText else Palette.TextSecondary)
        }
    }

    /** درج الملخصات بعدد من البطاقات. */
    fun summaries(n: Int, last: Float = 1f) {
        val x = 300f
        drawer(x, 42f, 172f, 200f)
        ic(R.drawable.ph_summary_fill, x + 18f, 60f, 15f, Palette.NavyText)
        rr(x + 32f, 56f, 56f, 7f, 3.5f, Palette.TextPrimary)
        ic(R.drawable.ph_close, x + 156f, 60f, 11f, Palette.TextSecondary)
        ln(x + 1f, 75f, x + 171f, 75f, Palette.Gold, 1f)
        for (i in 0 until n) faded(if (i == n - 1) last else 1f) {
            val y = 86f + i * 42f
            rr(x + 10f, y, 152f, 34f, 7f, if (ThemeState.light) white else Color(0xFF262A32))
            box(x + 10f, y, 152f, 34f, 7f, Palette.Divider)
            rr(x + 16f, y + 7f, 3.5f, 20f, 2f, if (i == 1) HlGreen else HlYellow)
            lines(x + 26f, y + 9f, when (i) { 0 -> 120f; 1 -> 110f; else -> 90f }, 2, 11f, ph, 5f)
        }
    }

    // ------------------------------------------------------------ المشاهد

    private val x0 = 40f

    /** مشهد [after] من شرح الأداة، وتقدّمه [k] (0..1). */
    fun scene(id: String, after: Boolean, k: Float) {
        /** تقدم حركة بين اللحظتين a و b من المشهد. */
        fun p(a: Float, b: Float): Float { val v = ((k - a) / (b - a)).coerceIn(0f, 1f); return v * v * (3f - 2f * v) }
        rail()
        when (id) {
            "pen" -> {
                page(); lines(x0, 86f, 400f, 2)
                if (!after) {
                    val at = hand(44f, 142f, 330f, 16f, InkBlue, 2.8f, p(0f, .9f))
                    top("pen"); penbar(); pen(at)
                } else {
                    hand(44f, 142f, 330f, 16f, InkBlue, 2.8f)
                    val w = p(0f, .4f)
                    var at = part("M44 184C90 176 130 192 180 182S300 178 336 184", InkRed, if (w < 1f) 2f else 2.6f, w)
                    val b = p(.45f, .8f)
                    if (b > 0f) at = hand(44f, 212f, 190f, 13f, Color.Black, 1.6f, b)
                    top("pen"); penbar(col = if (b > 0f) 0 else 2, size = if (b > 0f) 0 else 1)
                    pen(at, if (b > 0f) Color.Black else InkRed)
                }
            }
            "highlighter" -> {
                page()
                val a = p(.05f, .85f)
                hl(x0, 122f, 400f, upto = if (after) 1f else a)
                if (after) { hl(x0, 140f, 240f, upto = p(0f, .3f)); hl(x0, 176f, 352f, HlGreen, upto = p(.35f, .75f)) }
                lines(x0, 86f, 400f, 2); lines(x0, 122f, 400f, 1); lines(x0, 140f, 240f, 1); lines(x0, 158f, 388f, 1); lines(x0, 176f, 352f, 1); lines(x0, 194f, 200f, 2)
                val green = after && k > .33f
                top("pen", hl = true); penbar(2, col = if (green) 1 else 0)
                pen(
                    when { !after -> Offset(x0 + 400f * a, 126f); green -> Offset(x0 + 352f * p(.35f, .75f), 180f); else -> Offset(x0 + 240f * p(0f, .3f), 144f) },
                    if (green) Color(0xFF2FBF71) else Color(0xFFF2C200)
                )
            }
            "eraser" -> {
                page(); lines(x0, 56f, 400f, 2)
                hand(44f, 112f, 330f, 16f, InkBlue, 2.8f)
                val ex = if (after) 388f else 44f + 330f * p(.1f, .95f)
                if (!after) d.clipRect(ex, 120f, DEMO_W, 200f) { hand(44f, 158f, 330f, 16f, InkRed, 2.8f) }
                hand(44f, 204f, 250f, 16f, InkGreen, 2.8f)
                if (!after || k < .5f) faded(if (after) 1f - p(.2f, .5f) else 1f) { ci(ex, 158f, 13f, white.copy(alpha = .9f)); ring(ex, 158f, 13f, Color(0xFF5E6166), 1.8f) }
                top("eraser")
            }
            "laser" -> {
                page(); lines(x0, 60f, 400f, 4); lines(x0, 140f, 400f, 5)
                val path = "M70 176C130 90 190 210 250 140S360 100 400 130"
                faded(if (after) 1f - p(.1f, .7f) else 1f) {
                    part(path, RecRed.copy(alpha = .22f), 12f, if (after) 1f else p(0f, .9f))
                    val at = part(path, RecRed, 4.5f, if (after) 1f else p(0f, .9f))
                    ci(at.x, at.y, 13f, RecRed.copy(alpha = .3f)); ci(at.x, at.y, 6f, RecRed)
                }
                top("laser")
            }
            "shapes" -> {
                page(); lines(x0, 86f, 130f, 8)
                box(186f, 112f, 60f, 80f, 2f, InkRed, 3.4f)
                if (!after) {
                    val at = part("M318 98C290 96 262 120 268 152C264 184 296 212 326 203C356 206 378 178 368 150C374 118 346 92 312 101", InkBlue, 3.4f, p(0f, .6f))
                    // الثبات في النهاية: دائرة الانتظار تكتمل ثم ينقلب الشكل مرتبًا
                    val wait = ((k - .62f) / .36f).coerceIn(0f, 1f)
                    if (wait > 0f) d.drawArc(TapOrange, -90f, 360f * wait, false, Offset(293f, 82f), Size(38f, 38f), style = st(2.6f))
                    top("pen"); penbar(); pen(at)
                } else {
                    ring(318f, 152f, 52f, InkBlue, 3.4f)
                    ring(318f, 152f, 52f + 12f * p(0f, .4f), InkBlue.copy(alpha = .3f * (1f - p(0f, .4f))), 5f)
                    top("pen"); penbar()
                }
            }
            "bookmark" -> if (!after) {
                page(); lines(x0, 60f, 400f, 10)
                val drop = p(.45f, .75f)
                if (drop > 0f) d.clipRect(400f, 42f, 440f, 42f + 56f * drop) { drawPath(art.path("M414 42h20v56l-10-9l-10 9Z"), RibbonGold) }
                top(if (k > .35f) "bookmark" else "", show = "bookmark")
                tap(posOf("bookmark") + 10f, 35f, .6f, p(.1f, .5f))
            } else {
                page(188f, 42f, 278f, 210f); lines(206f, 60f, 240f, 10)
                fill("M424 42h16v44l-8-7l-8 7Z", RibbonGold)
                pagesDrawer(2)
                for (i in 0..1) {
                    mini(20f + i * 78f, 86f, 66f, 88f, border = if (i == 0) BarBlue else null)
                    d.withTransform({ translate(i * 78f, 0f) }) { drawPath(art.path("M70 86h9v22l-4.5-4l-4.5 4Z"), RibbonGold) }
                }
                top("pages", show = "bookmark")
            }
            "timer" -> {
                page(); lines(x0, 60f, 400f, 10)
                val c = if (after) ok else if (ThemeState.light) BarBlue else Color(0xFF7FB0FF)
                faded(if (after) 1f else p(.3f, .5f)) {
                    bar(232f, 50f, 226f, 146f, 14f)
                    rr(332f, 56f, 26f, 3f, 1.5f, Palette.BarLine)
                    ci(250f, 76f, 4f, c); rr(260f, 73f, 62f, 6f, 3f, c)
                    rr(247f, 88f, 92f, 20f, 6f, Palette.BarFg); rr(247f, 117f, 50f, 5f, 2.5f, ph)
                    ring(412f, 100f, 25f, if (ThemeState.light) Color(0xFFE3E7EE) else Color(0xFF33363D), 7f)
                    d.drawArc(c, -90f, if (after) 60f + 90f * k else 90f + 200f * p(.45f, 1f), false, Offset(387f, 75f), Size(50f, 50f), style = st(7f))
                    ic(if (after) R.drawable.ph_book else R.drawable.ph_pen_nib, 412f, 100f, 17f, Palette.BarFg)
                    rr(246f, 146f, 78f, 34f, 10f, if (ThemeState.light) BarBlue else Color(0xFFF2F2F2))
                    ic(R.drawable.ph_pause, 285f, 163f, 15f, if (ThemeState.light) white else Color(0xFF111111))
                    rr(330f, 146f, 78f, 34f, 10f, soft); ic(R.drawable.ph_stop, 369f, 163f, 15f, danger)
                    rr(414f, 146f, 32f, 34f, 10f, soft); ic(R.drawable.ph_caret_up, 430f, 163f, 13f, Palette.BarFg)
                }
                top(show = "timer", dot = after || k > .3f)
                if (!after) tap(posOf("timer") + 10f, 35f, .6f, p(.05f, .4f))
            }
            "image" -> {
                page(); lines(x0, 82f, 400f, 2)
                if (!after) {
                    lines(x0, 116f, 400f, 8)
                    drawer(110f, 76f, 232f, 160f)
                    for (i in 0..5) photo(120f + (i % 3) * 72f, 86f + (i / 3) * 74f, 66f, 66f, i)
                } else {
                    val g = .72f + .28f * p(.25f, .7f)
                    photo(136f, 132f, 190f * g, 92f * g, 1); handles(136f, 132f, 190f * g, 92f * g)
                    lines(x0, 210f, 70f, 2)
                    ctx(231f, 96f, -1, R.drawable.ph_zoom_out, R.drawable.ph_zoom_in, R.drawable.ph_copy, R.drawable.ph_trash, R.drawable.ph_check)
                    tap(136f + 190f * g, 132f + 92f * g, .9f)
                }
                top("caret", ins = true); insert(R.drawable.ph_image)
                if (!after) tap(225f, 190f, 1f, p(.4f, .9f))
            }
            "stickers" -> {
                page(); lines(x0, 82f, 400f, 2)
                if (!after) {
                    lines(x0, 116f, 400f, 8)
                    drawer(150f, 76f, 220f, 160f)
                    DemoStickers.forEachIndexed { i, n -> sticker(n, 182f + (i % 4) * 52f, 112f + (i / 4) * 56f, 42f) }
                    rr(162f, 200f, 196f, 26f, 8f, BarBlue)
                    ic(R.drawable.ph_plus, 250f, 213f, 13f, white); ic(R.drawable.ph_image, 270f, 213f, 14f, white)
                } else {
                    lines(x0, 116f, 220f, 7)
                    val g = .7f + .3f * p(.2f, .65f)
                    sticker("bulb", 306f + 54f * g, 112f + 53f * g, 100f * g)
                    box(306f, 112f, 108f * g, 106f * g, 3f, BarBlue, 1.6f, dash(5f, 4f))
                    ic(R.drawable.ph_rotate, 306f + 54f * g, 102f, 14f, BarBlue)
                    tap(306f + 108f * g, 112f + 106f * g, .8f)
                }
                top("caret", ins = true); insert(R.drawable.ph_sticker)
                if (!after) tap(200f, 130f, .65f, p(.4f, .9f))
            }
            "lasso" -> {
                page(); lines(x0, 56f, 400f, 1)
                hand(64f, 216f, 220f, 14f, Color.Black, 2f)
                if (!after) {
                    hand(80f, 118f, 150f, 18f, InkBlue, 2.8f)
                    val at = part("M60 122C52 84 118 82 160 84S262 90 254 124S180 152 130 150S72 148 62 130", BarBlue, 2.2f, p(.05f, .9f), dash(7f, 5f))
                    pen(at, BarBlue)
                } else {
                    val m = p(.1f, .6f)
                    val dx = -170f * (1f - m)
                    val dy = -50f * (1f - m)
                    if (m > 0f) box(70f, 98f, 160f, 40f, 3f, TapOrange.copy(alpha = .7f * m), 1.6f, dash(3f, 5f))
                    d.withTransform({ translate(dx, dy) }) {
                        hand(250f, 168f, 150f, 18f, InkBlue, 2.8f)
                        box(238f, 146f, 174f, 44f, 3f, BarBlue, 1.8f, dash(6f, 5f))
                        ci(412f, 190f, 6.5f, BarBlue); ring(412f, 190f, 6.5f, white, 2f)
                    }
                    if (m < 1f) tap(325f + dx, 172f + dy, .9f)
                    faded(p(.62f, .8f)) { ctx(325f, 108f, -1, R.drawable.ph_play, R.drawable.ph_copy, R.drawable.ph_image, R.drawable.ph_trash, R.drawable.ph_more) }
                }
                top("lasso")
            }
            "autofont" -> {
                page(); lines(x0, 86f, 400f, 2)
                var at: Offset
                if (!after) at = hand(44f, 134f, 350f, 20f, InkBlue, 2.8f, p(.05f, .9f))
                else {
                    var x = 44f
                    for (w in floatArrayOf(42f, 64f, 28f, 76f, 50f, 36f)) { rr(x, 128f, w, 11f, 3f, InkBlue); x += w + 10f }
                    at = hand(44f, 186f, 180f, 18f, InkBlue, 2.8f, p(.3f, .95f))
                }
                top("pen"); penbar(aa = true); pen(at)
            }
            "shapetool" -> {
                val shapes = intArrayOf(R.drawable.ph_shape_rect, R.drawable.ph_shape_circle, R.drawable.ph_shape_triangle, R.drawable.ph_shape_diamond, R.drawable.ph_shape_line, R.drawable.ph_shape_curve, R.drawable.ph_shape_elbow)
                val g = p(.1f, .85f)
                page()
                if (!after) {
                    box(70f, 104f, 120f * g, 84f * g, 2f, InkBlue, 3.4f)
                    ci(70f, 104f, 4f, TapOrange)
                    if (g > .1f) ln(76f, 109f, 70f + 112f * g, 104f + 78f * g, TapOrange, 1.8f, dash(4f, 5f))
                } else {
                    box(70f, 104f, 120f, 84f, 2f, InkBlue, 3.4f)
                    arrow(200f, 146f, 262f, 146f, InkBlue)
                    ring(322f, 146f, 48f * g, InkBlue, 3.4f)
                }
                lines(x0, 210f, 400f, 2)
                top("shapes"); bar(112f, 42f, 256f)
                for (i in shapes.indices) {
                    val x = 126f + i * 25f
                    val on = i == if (after) 1 else 0
                    if (on) rr(x - 11.5f, 43.5f, 23f, 23f, 7f, Palette.BarChip)
                    ic(shapes[i], x, 55f, 15f, if (on) Palette.BarOnChip else Palette.BarMuted)
                }
                box(296f, 44f, 62f, 22f, 7f, Palette.NavyText, 1.4f)
                ln(304f, 55f, 326f, 55f, InkBlue, 3f); ci(337f, 55f, 5f, InkBlue); ic(R.drawable.ph_caret_down, 350f, 55f, 8f, Palette.NavyText)
                pen(if (after) Offset(322f + 34f * g, 146f + 34f * g) else Offset(70f + 120f * g, 104f + 84f * g))
            }
            "sticky" -> {
                val colors = longArrayOf(0xFFF6B3B5, 0xFFF9CFA6, 0xFFF7E78F, 0xFFC4EDA8, 0xFFAEE5DF, 0xFFCFE0FA, 0xFFE2D7FA)
                page(); lines(x0, 86f, 400f, 9)
                val s = if (after) 132f else 80f * p(.35f, .6f)
                var at: Offset? = null
                if (!after) { shadow(274f - s / 2f, 158f - s / 2f, s, s, 3f); rr(274f - s / 2f, 158f - s / 2f, s, s, 3f, NoteYellow); tap(274f, 158f, 1f, p(.1f, .6f)) }
                else {
                    shadow(206f, 92f, s, s, 3f); rr(206f, 92f, s, s, 3f, NoteYellow)
                    val ink = Color(0xFF1F3A5F)
                    at = hand(220f, 122f, 100f, 14f, ink, 2.3f, p(.05f, .35f))
                    if (k > .35f) at = hand(220f, 150f, 84f, 14f, ink, 2.3f, p(.35f, .6f))
                    if (k > .6f) at = hand(220f, 178f, 50f, 14f, ink, 2.3f, p(.6f, .8f))
                    ci(338f, 224f, 6f, white); ring(338f, 224f, 6f, BarBlue, 2f)
                    shadow(392f, 96f, 26f, 26f, 5f); rr(392f, 96f, 26f, 26f, 5f, NoteYellow); ic(R.drawable.ph_sticky_note, 405f, 109f, 15f, Color(0xFF6B4E00))
                }
                top("caret"); bar(124f, 42f, 232f)
                for (i in colors.indices) {
                    val x = 140f + i * 25f
                    if (i == 2) rr(x - 11.5f, 43.5f, 23f, 23f, 7f, Palette.NavySoft)
                    rr(x - 7f, 48f, 14f, 14f, 3.5f, Color(colors[i])); box(x - 7f, 48f, 14f, 14f, 3.5f, Color(0x22000000))
                }
                ln(311f, 48f, 311f, 62f, Palette.BarLine, 1f)
                ic(R.drawable.ph_caret_down, 322f, 55f, 11f, Palette.BarMuted); ic(R.drawable.ph_close, 343f, 55f, 11f, Palette.BarMuted)
                at?.let { pen(it, Color(0xFF1F3A5F)) }
            }
            "tape" -> {
                val word = Color(0xFF6B7686)
                page(); lines(x0, 86f, 400f, 1); lines(x0, 118f, 120f, 1)
                rr(170f, 118f, 140f, 6f, 3f, word); rr(320f, 118f, 110f, 6f, 3f, PageLine)
                lines(x0, 150f, 220f, 1); rr(270f, 150f, 120f, 6f, 3f, word); lines(x0, 182f, 400f, 3)
                val put = if (after) 1f else p(.1f, .9f)
                val open = if (after) p(.35f, .55f) else 0f
                tape(166f, 112f, 148f, 1f - .88f * open)
                tape(266f, 144f, 128f * put, 1f)
                top("tape"); bar(112f, 42f, 256f)
                rr(115.5f, 43.5f, 23f, 23f, 7f, Palette.BarChip); ic(R.drawable.ph_tape, 127f, 55f, 15f, Palette.BarOnChip)
                ln(144f, 48f, 144f, 62f, Palette.BarLine, 1f)
                for (i in 0..2) {
                    val x = 160f + i * 25f
                    val h = 5f + i * 4f
                    if (i == 1) rr(x - 11.5f, 43.5f, 23f, 23f, 7f, Palette.BarChip)
                    rr(x - 7f, 55f - h / 2f, 14f, h, 1.5f, if (i == 1) TapeColor else Palette.BarMuted.copy(alpha = .55f))
                }
                ln(226f, 48f, 226f, 62f, Palette.BarLine, 1f)
                val cs = longArrayOf(0xFFF2A65A, 0xFFEF8E8E, 0xFFF2D35B, 0xFF8CC08B, 0xFF7FB0DE)
                for (i in cs.indices) { ci(242f + i * 22f, 55f, if (i > 0) 6.5f else 8.5f, Color(cs[i])); if (i == 0) ring(242f, 55f, 8.5f, Palette.Gold, 2f) }
                ic(R.drawable.ph_close, 354f, 55f, 11f, Palette.BarMuted)
                if (after) tap(240f, 122f, 1f, p(.1f, .6f)) else pen(Offset(266f + 128f * put, 154f), Color(0xFFD98A3C))
            }
            "link" -> if (!after) {
                page(); lines(x0, 86f, 400f, 3)
                rr(x0, 138f, 170f, 24f, 12f, if (ThemeState.light) Color(0xFFE3EDFB) else Color(0xFF2D5894)); box(x0, 138f, 170f, 24f, 12f, Palette.Gold)
                ic(R.drawable.ph_link, x0 + 15f, 150f, 13f, Palette.NavyText)
                rr(x0 + 27f, 147f, 130f, 6f, 3f, if (ThemeState.light) Color(0xFF7FA9E6) else Color(0xFFBCD0EE))
                lines(x0, 176f, 400f, 5)
                top("caret", ins = true); insert(R.drawable.ph_link)
                // نقرتان تنقلان إلى الصفحة
                tap(190f, 152f, 1f, if (k < .5f) p(.15f, .45f) else p(.55f, .85f))
            } else {
                page(); rr(x0, 84f, 150f, 12f, 4f, Color(0xFF8E99AB))
                box(x0, 112f, 400f, 94f, 3f, PageLine, 2f)
                for (i in 0..2) { ln(x0, 135f + i * 24f, 440f, 135f + i * 24f, PageLine, 1.6f); rr(56f, 121f + i * 24f, 90f, 5f, 2.5f, PageLine); rr(190f, 121f + i * 24f, 80f, 5f, 2.5f, PageLine) }
                for (i in 1..2) ln(x0 + 133f * i, 112f, x0 + 133f * i, 206f, PageLine, 1.6f)
                faded(p(.25f, .45f)) {
                    shadow(322f, 206f, 136f, 28f, 14f); rr(322f, 206f, 136f, 28f, 14f, white)
                    ic(R.drawable.ph_undo, 340f, 220f, 14f, BarBlue); rr(354f, 217f, 66f, 6f, 3f, Color(0xFF7FA9E6)); ic(R.drawable.ph_close, 441f, 220f, 10f, Color(0xFF5E6166))
                }
                top("caret", ins = true)
            }
            "record" -> {
                page()
                if (!after) {
                    val first = hand(46f, 112f, 170f, 18f, InkBlue, 2.8f, p(0f, .5f))
                    val at = if (k > .5f) hand(46f, 156f, 130f, 18f, InkBlue, 2.8f, p(.5f, .95f)) else first
                    bar(258f, 82f, 196f, 112f, 14f); rr(343f, 88f, 26f, 3f, 1.5f, Palette.BarLine)
                    ci(276f, 106f, 4f, RecRed.copy(alpha = .55f + .45f * abs(sin(k * 9f)))); rr(286f, 103f, 56f, 6f, 3f, RecRed); rr(272f, 118f, 62f, 18f, 5f, Palette.BarFg)
                    wave(350f, 127f, 23, RecRed, 22f, shift = k * 14f)
                    rr(272f, 148f, 130f, 34f, 10f, Palette.Danger); ic(R.drawable.ph_stop, 337f, 165f, 15f, white)
                    rr(410f, 148f, 32f, 34f, 10f, soft); ic(R.drawable.ph_caret_up, 426f, 165f, 13f, Palette.BarFg)
                    top("caret", ins = true); insert(R.drawable.ph_mic, rec = true); pen(at)
                } else {
                    lines(x0, 60f, 400f, 1); hand(80f, 142f, 190f, 18f, InkBlue, 2.8f)
                    box(66f, 120f, 218f, 44f, 3f, BarBlue, 1.8f, dash(6f, 5f))
                    ctx(175f, 82f, 0, R.drawable.ph_play, R.drawable.ph_copy, R.drawable.ph_image, R.drawable.ph_trash)
                    tap(138f, 106f, .6f, p(.1f, .4f))
                    faded(p(.35f, .5f)) {
                        bar(118f, 196f, 244f, 36f, 13f); rr(125f, 201f, 26f, 26f, 8f, soft); ic(R.drawable.ph_pause, 138f, 214f, 13f, Palette.GoldDeep)
                        wave(164f, 214f, 34, ph, 18f)
                        val done = (34 * p(.45f, 1f)).roundToInt()
                        wave(164f, 214f, done, Palette.GoldDeep, 18f)
                        rr(306f, 211f, 24f, 6f, 3f, ph); ic(R.drawable.ph_close, 345f, 214f, 12f, Palette.BarFg)
                    }
                    top("caret", ins = true)
                }
            }
            "split" -> {
                // المستند الثاني يدخل من اليمين، ثم يُسحب الفاصل
                val m = if (after) 240f + 56f * p(.15f, .7f) else 480f - 240f * p(.45f, .85f)
                d.drawRect(Palette.ReaderDesk, Offset(0f, 40f), Size(DEMO_W, 200f))
                page(6f, 42f, m - 13f, 210f)
                lines(20f, if (after) 60f else 82f, m - 42f, 10); photo(20f, 146f, m - 42f, 60f)
                if (m < 474f) d.clipRect(m, 40f, DEMO_W, DEMO_H) {
                    page(m + 7f, 42f, DEMO_W - m - 13f, 210f, Color(0xFFFFFDF3))
                    d.withTransform({ translate(m - 240f, 0f) }) {
                        hand(260f, 92f, 194f, 14f, InkBlue, 2.4f); hand(260f, 120f, 136f, 14f, InkBlue, 2.4f)
                        hand(260f, 150f, 194f, 14f, InkRed, 2.4f); hand(260f, 180f, 97f, 14f, InkBlue, 2.4f)
                    }
                    // حافة الورقة والمكتب فوق ما خرج منها
                    d.drawRect(Palette.ReaderDesk, Offset(474f, 40f), Size(6f, 200f))
                }
                rr(m - 2.5f, 122f, 5f, 36f, 2.5f, Color(0xFF6B7A90))
                top("caret", ins = true)
                if (after) tap(m, 150f) else { insert(R.drawable.ph_split); tap(insX(R.drawable.ph_split) + 9f, 69f, .6f, p(.1f, .45f)) }
            }
            "zoomwin" -> {
                val up = if (after) .5f + .5f * p(0f, .7f) else .5f * p(.05f, .95f)
                page(14f, 42f, 452f, 96f); lines(x0, 84f, 300f, 1)
                hand(44f, 112f, 150f, 7f, InkBlue, 1.3f, up)
                rr(38f, 101f, 164f, 21f, 2f, BarBlue.copy(alpha = .07f)); box(38f, 101f, 164f, 21f, 2f, Palette.Gold, 1.8f)
                d.drawRect(if (ThemeState.light) Color(0xFFD9E6F9) else Color(0xFF17191E), Offset(0f, 138f), Size(DEMO_W, 102f))
                rr(10f, 146f, 418f, 86f, 9f, white); box(10f, 146f, 418f, 86f, 9f, Palette.Gold, 2f)
                ln(16f, 212f, 422f, 212f, Color(0xFFA9C7F3), 1.2f)
                val at = hand(30f, 190f, 376f, 40f, InkBlue, 4f, up, 27f)
                for (i in 0..3) { rr(436f, 146f + i * 22f, 34f, 20f, 6f, white); ic(if (i == 3) R.drawable.ph_close else R.drawable.ph_caret_down, 453f, 156f + i * 22f, 11f, BarBlue, when (i) { 0 -> -90f; 1 -> 90f; else -> 0f }) }
                top("caret", ins = true); insert(R.drawable.ph_zoom_write)
                if (up < 1f) pen(at)
            }
            "night" -> {
                page(f = if (after) Color(0xFF1E232B) else white)
                if (after) rr(37f, 118f, 306f, 14f, 4.5f, Color(0xFF8A7F1E)) else hl(x0, 122f, 300f)
                val c = if (after) Color(0xFFAEB6C2) else PageLine
                lines(x0, 86f, 400f, 2, c = c); lines(x0, 122f, 300f, 1, c = if (after) Color(0xFFF2F2F2) else PageLine); lines(x0, 140f, 400f, 2, c = c)
                hand(44f, 200f, 250f, 18f, if (after) Color(0xFF6FB1FF) else InkBlue, 2.8f)
                top("caret", ins = true); insert(R.drawable.ph_moon)
                if (!after) tap(insX(R.drawable.ph_moon) + 9f, 69f, .6f, p(.35f, .9f))
            }
            "text" -> {
                page()
                if (!after) {
                    lines(x0, 86f, 400f, 2); lines(x0, 184f, 400f, 3)
                    faded(p(.45f, .65f)) { box(x0, 124f, 300f, 40f, 4f, BarBlue, 1.8f); if (sin(k * 24f) > -.3f) ln(52f, 136f, 52f, 152f, BarBlue) }
                    tap(84f, 146f, 1f, p(.1f, .6f))
                } else {
                    box(x0, 90f, 300f, 56f, 4f, BarBlue, 1.8f)
                    val a = p(.1f, .5f)
                    val b = p(.5f, .85f)
                    rr(52f, 102f, 258f * a, 8f, 4f, Color(0xFF1F2937)); rr(52f, 122f, 150f * b, 8f, 4f, Color(0xFF1F2937))
                    if (b > 0f) ln(58f + 150f * b, 118f, 58f + 150f * b, 134f, BarBlue) else ln(58f + 258f * a, 98f, 58f + 258f * a, 114f, BarBlue)
                    val slide = 76f * (1f - p(0f, .12f))
                    d.drawRect(if (ThemeState.light) Color(0xFFD9DDE4) else Color(0xFF26282D), Offset(0f, 164f + slide), Size(DEMO_W, 76f))
                    val hot = (k * 40).toInt()
                    var n = 0
                    for (r in 0..2) for (i in 0 until 10 - r) {
                        val pressed = k in .1f.. .85f && n++ == (hot * 7) % 27
                        rr(24f + r * 21f + i * 43.4f, 170f + r * 22f + slide, 39f, 18f, 4f, if (pressed) Palette.Gold else if (ThemeState.light) white else Color(0xFF43464D))
                    }
                }
                top("caret", ins = true); insert(R.drawable.ph_text)
            }
            "addpage" -> {
                if (!after) {
                    for (i in 0..1) mini(if (i == 1) 330f else 22f, 80f, 128f, 154f, 6)
                    drawer(120f, 76f, 240f, 158f)
                    val pick = if (k > .3f) 1 else 0
                    for (i in 0..2) {
                        val x = 134f + i * 72f
                        rr(x, 88f, 64f, 78f, 5f, white)
                        if (i == 1) for (j in 0..5) ln(x + 6f, 100f + j * 11f, x + 58f, 100f + j * 11f, Color(0xFFBFD0E8), 1.2f)
                        if (i == 2) { for (j in 1..6) ln(x, 88f + j * 10.5f, x + 64f, 88f + j * 10.5f, Color(0xFFD3DEEE), 1f); for (j in 1..5) ln(x + j * 10.6f, 88f, x + j * 10.6f, 166f, Color(0xFFD3DEEE), 1f) }
                        box(x, 88f, 64f, 78f, 5f, if (i == pick) BarBlue else Color(0xFFD5D8DD), if (i == pick) 2.6f else 1f)
                    }
                    rr(134f, 180f, 98f, 34f, 10f, soft); ic(R.drawable.ph_book, 168f, 197f, 15f, Palette.TextPrimary); ic(R.drawable.ph_plus, 194f, 197f, 11f, Palette.TextPrimary)
                    rr(240f, 180f, 104f, 34f, 10f, BarBlue); ic(R.drawable.ph_plus, 292f, 197f, 14f, white)
                    if (k < .5f) tap(250f, 140f, .7f, p(.1f, .45f)) else tap(326f, 210f, .7f, p(.55f, .95f))
                } else {
                    val g = p(0f, .4f)
                    mini(28f, 80f, 128f, 154f, 6); mini(176f + 148f * g, 80f, 128f, 154f, 6)
                    faded(g) {
                        val y = 80f + 24f * (1f - g)
                        rr(176f, y, 128f, 154f, 3f, white)
                        for (j in 0..5) ln(188f, y + 24f + j * 22f, 292f, y + 24f + j * 22f, Color(0xFFBFD0E8), 1.3f)
                        box(176f, y, 128f, 154f, 3f, Color(0xFF7FB0FF), 3f)
                    }
                    val o = p(.45f, .6f)
                    ci(304f, 84f, 11f * o, ok); if (o >= 1f) ic(R.drawable.ph_check, 304f, 84f, 13f, white)
                }
                top("caret", ins = true); insert(R.drawable.ph_add_page)
            }
            "search" -> {
                page()
                val xs = floatArrayOf(150f, 260f, 80f, 330f)
                val ys = floatArrayOf(94f, 128f, 179f, 213f)
                val cur = if (k > .45f) 1 else 0
                if (after) for (i in 0..3) rr(xs[i] - 4f, ys[i] - 5f, 68f, 16f, 4f, if (i == cur) Color(0xFFFF9800) else Color(0xFFFFD79A))
                lines(x0, 94f, 400f, 9)
                if (after) for (i in 0..3) { rr(xs[i], ys[i], 60f, 6f, 3f, Color(0xFF4B5563)); rr(458f, ys[i], 6f, 4f, 2f, if (i == cur) Color(0xFFE07B00) else Color(0xFFFFC46B)) }
                top("caret", ins = true); bar(70f, 42f, 340f, 30f)
                ic(R.drawable.ph_search, 86f, 57f, 13f, Palette.BarMuted)
                val w = if (after) 70f else 70f * p(.2f, .95f)
                rr(100f, 53f, w, 8f, 4f, Palette.BarFg); ln(105f + w, 50f, 105f + w, 64f, Palette.Gold, 1.6f)
                if (after) rr(288f, 54f, 28f, 6f, 3f, Palette.BarMuted)
                ic3(338f, R.drawable.ph_caret_up); ic3(364f, R.drawable.ph_caret_down); ic3(390f, R.drawable.ph_close)
                if (after) tap(368f, 66f, .75f, p(.2f, .6f))
            }
            "export" -> {
                if (!after) {
                    doc(176f, 76f, 128f, 170f)
                    top("caret", ins = true); insert(R.drawable.ph_export); tap(insX(R.drawable.ph_export) + 9f, 69f, .6f, p(.35f, .9f))
                } else {
                    val g = p(0f, .3f)
                    doc(176f - 106f * g, 76f - 14f * g, 128f, 170f - 4f * g)
                    arrow(214f, 145f, 262f, 145f, p = p(.3f, .5f))
                    faded(p(.45f, .65f)) {
                        fill("M286 72h82l30 30v118a6 6 0 0 1-6 6H286a6 6 0 0 1-6-6V78a6 6 0 0 1 6-6Z", white)
                        fill("M368 72v24a6 6 0 0 0 6 6h24Z", PageLine)
                        hl(296f, 128f, 78f, h = 13f); lines(296f, 112f, 86f, 3, 16f, PageLine, 5f); hand(296f, 170f, 80f, 12f, InkBlue, 1.8f)
                        rr(268f, 188f, 74f, 26f, 6f, Color(0xFFD93A34)); ic(R.drawable.ph_download, 305f, 201f, 16f, white)
                    }
                    val o = p(.7f, .85f)
                    ci(398f, 216f, 13f * o, ok); if (o >= 1f) ic(R.drawable.ph_check, 398f, 216f, 15f, white)
                    top("caret", ins = true)
                }
            }
            "undo" -> {
                page(); lines(110f, 60f, 330f, 2); hand(44f, 118f, 330f, 18f, InkBlue, 2.8f)
                val back = after && k > .4f
                val at = if (!back) hand(44f, 172f, 300f, 18f, InkRed, 2.8f, if (after) 1f else p(.05f, .85f)) else null
                bar(20f, 48f, 74f, 32f, 11f)
                ic(R.drawable.ph_undo, 39f, 64f, 17f, Palette.BarFg); ic(R.drawable.ph_redo, 75f, 64f, 17f, if (back) Palette.BarFg else ph)
                top("pen")
                if (!after) at?.let { pen(it, InkRed) } else {
                    // إصبعان على الصفحة معًا
                    val q = p(.15f, .55f)
                    tap(376f, 200f, .9f, q); tap(406f, 188f, .9f, q)
                }
            }
            "fit" -> {
                if (!after) { page(); lines(x0, 60f, 400f, 6, 32f, PageLine, 11f) }
                else {
                    val g = p(0f, .45f)
                    val w = 452f - 316f * g
                    val h = 210f - 20f * g
                    d.clipRect(0f, 40f, DEMO_W, DEMO_H) { mini(240f - w / 2f, 42f + 2f * g, w, h + 300f * (1f - g) * .5f, 6) }
                }
                top(if (after || k > .8f) "fit" else "", show = "fit")
                if (!after) tap(posOf("fit") + 10f, 35f, .6f, p(.35f, .9f))
            }
            "focus" -> {
                // القلم يمرّر الصفحة ولا يكتب
                val up = if (after) 48f * p(.1f, .8f) else 0f
                page()
                d.clipRect(14f, 40f, 466f, DEMO_H) {
                    lines(x0, 48f - up, 400f, 8); photo(x0, 184f - up, 190f, 66f); lines(x0, 262f - up, 400f, 3)
                }
                top(if (after || k > .6f) "eye" else "", show = "eye")
                if (after) { if (up > 4f) arrow(330f, 200f, 330f, 200f - up * 1.6f); pen(Offset(330f, 200f - up * 1.6f), Color(0xFF6B7A90)) }
                else tap(posOf("eye") + 10f, 35f, .6f, p(.25f, .8f))
            }
            "summary" -> {
                page()
                hl(x0, 75f, 212f, upto = if (after) 1f else p(.05f, .45f))
                if (after) { hl(x0, 126f, 212f, HlGreen, upto = p(0f, .25f)); hl(x0, 177f, 150f, upto = p(.5f, .7f)) }
                lines(x0, 58f, 212f, 10)
                if (!after) { val q = p(.6f, .85f); summaries(if (q > 0f) 1 else 0, q); arrow(262f, 79f, 302f, 98f, p = p(.45f, .65f)) }
                else {
                    val q = p(.75f, .92f)
                    summaries(if (q > 0f) 3 else 2, if (q > 0f) q else p(.3f, .45f))
                    if (k < .5f) arrow(262f, 130f, 302f, 142f, p = p(.2f, .35f)) else arrow(200f, 181f, 302f, 186f, p = p(.65f, .8f))
                }
                top("summary")
            }
            "presets" -> {
                val inks = longArrayOf(0xFF1565C0, 0xFFE0B400, if (ThemeState.light) 0xFF455A64 else 0xFFA9BAC3, 0xFFC62828, 0xFF2E7D32)
                val icons = intArrayOf(R.drawable.ph_pen_nib_fill, R.drawable.ph_highlighter_fill, R.drawable.ph_pencil_fill, R.drawable.ph_pen_nib_fill, R.drawable.ph_brush)
                val sizes = floatArrayOf(2f, 5f, 1.6f, 3.4f, 4f)
                val red = after && k > .25f
                page(); lines(x0, 120f, 400f, 1); hand(44f, 152f, 300f, 16f, InkBlue, 2.8f)
                val at = if (after) hand(44f, 200f, 230f, 18f, InkRed, 4f, p(.35f, .95f)) else null
                top("pen"); penbar(col = if (red) 2 else 1, size = if (red) 2 else 1, star = after || k > .35f)
                faded(if (after) 1f else p(.4f, .6f)) {
                    bar(72f, 74f, 336f, 30f)
                    for (i in inks.indices) {
                        val x = 92f + i * 34f
                        if (i == if (red) 3 else 0) rr(x - 14f, 76f, 28f, 26f, 7f, Palette.BarPresetChip)
                        ic(icons[i], x, 85f, 12.5f, Color(inks[i]))
                        d.withTransform({ translate(x, 97f) }) { drawPath(art.path("M-9 0q4-5 8-1t10-2"), Color(inks[i]), style = st(sizes[i])) }
                    }
                    ln(374f, 80f, 374f, 98f, Palette.BarLine, 1f); ci(391f, 89f, 10f, BarBlue); ic(R.drawable.ph_plus, 391f, 89f, 11f, white)
                }
                if (after) tap(207f, 104f, .6f, p(.05f, .35f)) else tap(180f, 67f, .55f, p(.1f, .5f))
                if (at != null && k > .35f) pen(at, InkRed)
            }
            "outline" -> {
                page(188f, 42f, 278f, 210f)
                val moved = after && k > .35f
                if (moved) { rr(206f, 58f, 130f, 12f, 4f, Color(0xFF8E99AB)); lines(206f, 84f, 240f, 3); photo(206f, 140f, 240f, 80f) } else lines(206f, 60f, 240f, 10)
                pagesDrawer(1)
                val deep = intArrayOf(0, 1, 1, 0, 1, 1)
                val w = floatArrayOf(90f, 74f, 84f, 100f, 66f, 80f)
                for (i in 0..5) {
                    val y = 84f + i * 25f
                    val on = i == if (moved) 3 else 0
                    if (on) rr(15f, y, 158f, 22f, 7f, Palette.NavySoft)
                    rr(24f + deep[i] * 14f, y + 8f, w[i], 6f, 3f, if (on) Palette.NavyText else if (deep[i] > 0) ph else Palette.TextSecondary)
                    rr(152f, y + 8.5f, 12f, 5f, 2.5f, if (on) Palette.NavyText else ph)
                }
                top("pages")
                if (after) tap(108f, 170f, .9f, p(.05f, .45f))
            }
            "pages" -> {
                page(188f, 42f, 278f, 210f); lines(206f, 60f, 240f, 10); pagesDrawer(0)
                fun cell(i: Int, border: Color? = null) = mini(20f + (i % 2) * 80f, 84f + (i / 2) * 82f, 68f, 74f, 4, border)
                if (!after) {
                    for (i in 0..3) cell(i, if (i == 1 && k > .4f) BarBlue else null)
                    // ضغط مطوّل: دائرة تكتمل
                    tap(134f, 122f, 1f, .5f)
                    d.drawArc(TapOrange, -90f, 360f * p(.15f, .85f), false, Offset(112f, 100f), Size(44f, 44f), style = st(2.4f))
                } else {
                    val m = p(.1f, .7f)
                    cell(0); faded(.3f) { cell(1) }; cell(2, if (m > .5f) Color(0xFF16A34A) else null); cell(3)
                    val x = 100f - 60f * m
                    val y = 84f + 50f * m
                    d.withTransform({ rotate(-4f * m, Offset(x + 36f, y + 39f)) }) { shadow(x, y, 72f, 78f, 3f); mini(x, y, 72f, 78f, 4, BarBlue) }
                    tap(x + 40f, y + 52f)
                }
                top("pages")
            }
            "translate" -> {
                page()
                if (!after) { rr(38f, 122f, 352f * p(.1f, .5f), 18f, 2f, BarBlue.copy(alpha = .25f)) }
                lines(x0, 60f, 400f, 10)
                if (!after) {
                    val e = 38f + 352f * p(.1f, .5f)
                    for (q in floatArrayOf(38f, e)) { ln(q, 122f, q, 140f, BarBlue); ci(q, 145f, 5.5f, BarBlue) }
                    faded(p(.5f, .65f)) { ctx(188f, 86f, if (k > .75f) 3 else -1, R.drawable.ph_summary, R.drawable.ph_copy, R.drawable.ph_cards, R.drawable.ph_translate, R.drawable.ph_more) }
                    top("pen"); tap(226f, 110f, .6f, p(.68f, .98f))
                } else {
                    top("pen")
                    faded(p(0f, .15f)) {
                        d.drawRect(Color.Black.copy(alpha = .35f), Offset.Zero, Size(DEMO_W, DEMO_H))
                        shadow(110f, 54f, 260f, 176f, 16f); rr(110f, 54f, 260f, 176f, 16f, Palette.Surface)
                        rr(124f, 66f, 28f, 28f, 9f, Palette.GoldSoft); ic(R.drawable.ph_translate, 138f, 80f, 16f, Palette.GoldDeep)
                        rr(162f, 76f, 70f, 8f, 4f, Palette.TextPrimary); ic(R.drawable.ph_close, 352f, 80f, 12f, Palette.TextSecondary)
                        rr(124f, 104f, 232f, 44f, 9f, if (ThemeState.light) white else Color(0xFF17191E)); box(124f, 104f, 232f, 44f, 9f, Palette.Divider)
                        lines(136f, 116f, 200f, 2, 14f, ph); ic(R.drawable.ph_caret_down, 240f, 156f, 12f, Palette.TextSecondary)
                        rr(124f, 164f, 232f, 52f, 9f, Palette.GoldSoft); box(124f, 164f, 232f, 52f, 9f, Palette.Gold)
                        rr(136f, 177f, 190f * p(.3f, .6f), 7f, 3.5f, Palette.GoldDeep); rr(136f, 193f, 120f * p(.6f, .8f), 7f, 3.5f, Palette.GoldDeep)
                    }
                }
            }
            "exam" -> exam(after, k, ::p)
            "cards" -> {
                d.drawRect(Lib.bg, Offset.Zero, Size(DEMO_W, DEMO_H))
                val flip = if (after) p(0f, .35f) else 0f
                val sx = if (after) abs(cos(flip * PI.toFloat())) else 1f
                val back = flip > .5f
                d.withTransform({ scale(sx.coerceAtLeast(.01f), 1f, Offset(240f, 110f)) }) {
                    shadow(76f, 22f, 328f, 176f, 17f)
                    rr(76f, 22f, 328f, 176f, 17f, if (back) Palette.Ivory else if (ThemeState.light) white else Palette.Surface)
                    box(76f, 22f, 328f, 176f, 17f, if (back) Palette.Gold else Palette.Divider, 2f)
                    if (back) {
                        rr(196f, 46f, 88f, 7f, 3.5f, Palette.GoldDeep); rr(222f, 64f, 36f, 2.4f, 1f, Palette.Gold); lines(130f, 86f, 220f, 4, 20f, ph, 7f)
                    } else { rr(150f, 94f, 180f, 14f, 7f, Palette.TextPrimary); rr(188f, 120f, 104f, 14f, 7f, Palette.TextPrimary) }
                    ic(R.drawable.ph_flip, 240f, 182f, 14f, Palette.TextSecondary)
                }
                if (!after) tap(330f, 150f, 1f, p(.45f, .95f))
                for (i in 0..1) { ci(if (i == 1) 440f else 40f, 110f, 17f, soft); ic(R.drawable.ph_caret_down, if (i == 1) 440f else 40f, 110f, 15f, Palette.TextPrimary, if (i == 1) -90f else 90f) }
                for (i in 0..4) rr(205f + i * 13f + if (i > 1) 7f else 0f, 216f, if (i == 1) 14f else 7f, 6f, 3f, if (i == 1) Palette.Gold else ph)
            }
        }
    }

    private fun ic3(x: Float, id: Int) { ci(x, 57f, 10.5f, Palette.BarPresetChip); ic(id, x, 57f, 11f, Palette.BarFg) }

    private fun tape(x: Float, y: Float, w: Float, op: Float) {
        if (w < 4f) return
        val t = Path().apply {
            moveTo(x, y); lineTo(x + w, y)
            relativeLineTo(-3f, 4.5f); relativeLineTo(3f, 4.5f); relativeLineTo(-3f, 4.5f); relativeLineTo(3f, 4.5f)
            lineTo(x, y + 18f)
            relativeLineTo(3f, -4.5f); relativeLineTo(-3f, -4.5f); relativeLineTo(3f, -4.5f); close()
        }
        d.drawPath(t, TapeColor.copy(alpha = op))
        d.drawPath(t, Color(0xFFD98A3C).copy(alpha = if (op < .5f) .9f else .5f), style = Stroke(1f, pathEffect = if (op < .5f) dash(5f, 4f) else null))
    }

    private fun doc(x: Float, y: Float, w: Float, h: Float) {
        shadow(x, y, w, h, 3f); rr(x, y, w, h, 3f, Color.White)
        hl(x + w * .12f, y + h * .24f, w * .7f, h = h * .035f + 8f)
        lines(x + w * .12f, y + h * .13f, w * .76f, 3, h * .11f, PageLine, h * .035f)
        d.withTransform({ translate(x, y) }) { hand(w * .14f, 102f, w * .7f, 15f, InkBlue, 1.8f); hand(w * .14f, 132f, w * .45f, 15f, InkRed, 1.8f) }
    }

    /** المكتبة: ضغط مطوّل على موضوع، ثم اختيار يوم الامتحان من التقويم. */
    private fun exam(after: Boolean, k: Float, p: (Float, Float) -> Float) {
        fun folder(x: Float, y: Float, c: Long) = d.withTransform({ translate(x, y) }) { drawPath(art.path("M0 2.4a4 4 0 0 1 4-4h5.6l2 2.4h10a4 4 0 0 1 4 4v11a4 4 0 0 1-4 4h-17.6a4 4 0 0 1-4-4Z"), Color(c)) }
        d.drawRect(Lib.bg, Offset.Zero, Size(DEMO_W, DEMO_H))
        d.drawRect(Lib.side, Offset.Zero, Size(170f, DEMO_H))
        rr(20f, 18f, 76f, 10f, 5f, Palette.TextPrimary)
        val picked = after && k > .55f
        val cs = longArrayOf(0xFFF4C95D, 0xFF7FB0DE, 0xFF8CC08B, 0xFFEF8E8E)
        for (i in 0..3) {
            val y = 52f + i * 36f
            if (i == 1) rr(16f, y, 146f, 30f, 9f, Palette.NavySoft)
            folder(25f, y + 7f, cs[i])
            rr(58f, y + 12f, 54f, 6f, 3f, if (i == 1) Palette.NavyText else Palette.TextSecondary)
            if (i == 1 && picked) { rr(122f, y + 7f, 32f, 16f, 7f, if (ThemeState.light) Color(0xFFF6DEDD) else Color(0xFF3A1A1A)); rr(128f, y + 12.5f, 20f, 5f, 2.5f, if (ThemeState.light) Color(0xFF9C2F2C) else Color(0xFFF0A09B)) }
        }
        val covers = longArrayOf(0xFFCFE0FA, 0xFFF9CFA6, 0xFFC4EDA8, 0xFFE2D7FA, 0xFFF7E78F, 0xFFAEE5DF)
        for (i in 0..5) {
            val x = 190f + (i % 3) * 94f
            val y = 24f + (i / 3) * 110f
            rr(x, y, 80f, 98f, 8f, Lib.card); box(x, y, 80f, 98f, 8f, Palette.Divider)
            rr(x + 10f, y + 10f, 60f, 56f, 4f, Color(covers[i])); rr(x + 10f, y + 74f, 44f, 6f, 3f, ph)
        }
        if (!after) {
            tap(90f, 103f, 1f, p(.05f, .5f))
            faded(p(.4f, .55f)) {
                drawer(180f, 46f, 176f, 150f)
                val icons = intArrayOf(R.drawable.ph_pencil, R.drawable.ph_palette, R.drawable.ph_timer, R.drawable.ph_trash)
                val w = floatArrayOf(80f, 64f, 92f, 56f)
                for (i in 0..3) {
                    if (i == 2) rr(188f, 122f, 160f, 30f, 8f, Palette.NavySoft)
                    ic(icons[i], 206f, 69f + i * 34f, 15f, if (i == 3) danger else if (i == 2) Palette.NavyText else Palette.TextPrimary)
                    rr(224f, 66f + i * 34f, w[i], 6f, 3f, if (i == 2) Palette.NavyText else ph)
                }
            }
            tap(300f, 142f, .9f, p(.65f, .98f))
        } else {
            drawer(196f, 46f, 252f, 186f); rr(212f, 58f, 90f, 9f, 4f, Palette.TextPrimary)
            ic(R.drawable.ph_caret_down, 410f, 63f, 12f, Palette.TextSecondary, 90f); ic(R.drawable.ph_caret_down, 430f, 63f, 12f, Palette.TextSecondary, -90f)
            for (n in 3..32) {
                val x = 222f + (n % 7) * 33f
                val y = 90f + (n / 7) * 29f
                when {
                    n == 9 -> { ring(x, y, 11f, Palette.Gold, 1.6f); rr(x - 4f, y - 2f, 8f, 4f, 2f, Palette.TextSecondary) }
                    n == 24 && picked -> { ci(x, y, 12.5f, BarBlue); rr(x - 4f, y - 2f, 8f, 4f, 2f, white) }
                    else -> rr(x - 4f, y - 2f, 8f, 4f, 2f, if (picked && n in 10..23) Palette.Gold else ph)
                }
            }
            tap(326f, 184f, .6f, p(.3f, .7f))
        }
    }
}
