// طبقة توافق iOS: android.graphics فوق Skia (المحرك نفسه الذي يرسم به أندرويد).
// Canvas هو Canvas الخاص بـ Skia نفسه (كما يعيده nativeCanvas في Compose على iOS)، وعليه دوال أندرويد كامتدادات.
package android.graphics

import org.jetbrains.skia.BlendMode as SkBlend
import org.jetbrains.skia.ClipMode
import kotlin.native.identityHashCode
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.PaintStrokeCap
import org.jetbrains.skia.PaintStrokeJoin
import org.jetbrains.skia.PathDirection
import org.jetbrains.skia.PathFillMode
import org.jetbrains.skia.RRect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.TextLine
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.VertexMode
import org.jetbrains.skia.Rect as SkRect

typealias Canvas = org.jetbrains.skia.Canvas

// ---------------------------------------------------------------- Color

object Color {
    const val BLACK = 0xFF000000.toInt()
    const val WHITE = 0xFFFFFFFF.toInt()
    const val TRANSPARENT = 0
    const val RED = 0xFFFF0000.toInt()
    const val GREEN = 0xFF00FF00.toInt()
    const val BLUE = 0xFF0000FF.toInt()
    const val GRAY = 0xFF888888.toInt()
    const val LTGRAY = 0xFFCCCCCC.toInt()
    const val DKGRAY = 0xFF444444.toInt()
    const val YELLOW = 0xFFFFFF00.toInt()
    fun argb(a: Int, r: Int, g: Int, b: Int) = (a shl 24) or (r shl 16) or (g shl 8) or b
    fun argb(a: Float, r: Float, g: Float, b: Float) = argb((a * 255 + .5f).toInt(), (r * 255 + .5f).toInt(), (g * 255 + .5f).toInt(), (b * 255 + .5f).toInt())
    fun rgb(r: Int, g: Int, b: Int) = argb(255, r, g, b)
    fun rgb(r: Float, g: Float, b: Float) = argb(1f, r, g, b)
    fun alpha(c: Int) = c ushr 24
    fun red(c: Int) = (c shr 16) and 0xff
    fun green(c: Int) = (c shr 8) and 0xff
    fun blue(c: Int) = c and 0xff
    fun parseColor(s: String): Int {
        val h = s.removePrefix("#")
        val v = h.toLong(16).toInt()
        return if (h.length == 6) v or (0xFF shl 24) else v
    }
    fun colorToHSV(color: Int, hsv: FloatArray) {
        val r = red(color) / 255f; val g = green(color) / 255f; val b = blue(color) / 255f
        val max = maxOf(r, g, b); val min = minOf(r, g, b); val d = max - min
        var h = when {
            d == 0f -> 0f
            max == r -> 60f * (((g - b) / d) % 6f)
            max == g -> 60f * (((b - r) / d) + 2f)
            else -> 60f * (((r - g) / d) + 4f)
        }
        if (h < 0) h += 360f
        hsv[0] = h; hsv[1] = if (max == 0f) 0f else d / max; hsv[2] = max
    }
    fun HSVToColor(hsv: FloatArray): Int = HSVToColor(255, hsv)
    fun HSVToColor(alpha: Int, hsv: FloatArray): Int {
        val h = ((hsv[0] % 360f) + 360f) % 360f; val s = hsv[1]; val v = hsv[2]
        val c = v * s; val x = c * (1 - kotlin.math.abs((h / 60f) % 2 - 1)); val m = v - c
        val (r, g, b) = when ((h / 60f).toInt()) {
            0 -> Triple(c, x, 0f); 1 -> Triple(x, c, 0f); 2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c); 4 -> Triple(x, 0f, c); else -> Triple(c, 0f, x)
        }
        return argb(alpha, ((r + m) * 255 + .5f).toInt(), ((g + m) * 255 + .5f).toInt(), ((b + m) * 255 + .5f).toInt())
    }
}

// ---------------------------------------------------------------- Rect / RectF / Point

class Rect(@kotlin.jvm.JvmField var left: Int = 0, @kotlin.jvm.JvmField var top: Int = 0, @kotlin.jvm.JvmField var right: Int = 0, @kotlin.jvm.JvmField var bottom: Int = 0) {
    constructor(r: Rect) : this(r.left, r.top, r.right, r.bottom)
    fun width() = right - left
    fun height() = bottom - top
    fun centerX() = (left + right) / 2
    fun centerY() = (top + bottom) / 2
    fun exactCenterX() = (left + right) / 2f
    fun exactCenterY() = (top + bottom) / 2f
    fun isEmpty() = left >= right || top >= bottom
    val isEmpty: Boolean get() = left >= right || top >= bottom
    fun set(l: Int, t: Int, r: Int, b: Int) { left = l; top = t; right = r; bottom = b }
    fun set(r: Rect) = set(r.left, r.top, r.right, r.bottom)
    fun setEmpty() = set(0, 0, 0, 0)
    fun offset(dx: Int, dy: Int) { left += dx; right += dx; top += dy; bottom += dy }
    fun contains(x: Int, y: Int) = x >= left && x < right && y >= top && y < bottom
    fun inset(dx: Int, dy: Int) { left += dx; top += dy; right -= dx; bottom -= dy }
    fun intersect(r: Rect): Boolean {
        if (left < r.right && r.left < right && top < r.bottom && r.top < bottom) {
            left = maxOf(left, r.left); top = maxOf(top, r.top); right = minOf(right, r.right); bottom = minOf(bottom, r.bottom); return true
        }
        return false
    }
    fun union(r: Rect) { if (r.isEmpty()) return; if (isEmpty()) set(r) else { left = minOf(left, r.left); top = minOf(top, r.top); right = maxOf(right, r.right); bottom = maxOf(bottom, r.bottom) } }
    internal fun sk() = SkRect.makeLTRB(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
    override fun equals(other: Any?) = other is Rect && other.left == left && other.top == top && other.right == right && other.bottom == bottom
    override fun hashCode() = ((left * 31 + top) * 31 + right) * 31 + bottom
    override fun toString() = "Rect($left, $top - $right, $bottom)"
}

class RectF(@kotlin.jvm.JvmField var left: Float = 0f, @kotlin.jvm.JvmField var top: Float = 0f, @kotlin.jvm.JvmField var right: Float = 0f, @kotlin.jvm.JvmField var bottom: Float = 0f) {
    constructor(r: RectF) : this(r.left, r.top, r.right, r.bottom)
    constructor(r: Rect) : this(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat())
    fun width() = right - left
    fun height() = bottom - top
    fun centerX() = (left + right) / 2f
    fun centerY() = (top + bottom) / 2f
    val isEmpty: Boolean get() = left >= right || top >= bottom
    fun set(l: Float, t: Float, r: Float, b: Float) { left = l; top = t; right = r; bottom = b }
    fun set(r: RectF) = set(r.left, r.top, r.right, r.bottom)
    fun setEmpty() = set(0f, 0f, 0f, 0f)
    fun offset(dx: Float, dy: Float) { left += dx; right += dx; top += dy; bottom += dy }
    fun offsetTo(x: Float, y: Float) = offset(x - left, y - top)
    fun inset(dx: Float, dy: Float) { left += dx; top += dy; right -= dx; bottom -= dy }
    fun contains(x: Float, y: Float) = x >= left && x < right && y >= top && y < bottom
    fun contains(r: RectF) = !isEmpty && left <= r.left && top <= r.top && right >= r.right && bottom >= r.bottom
    fun intersects(l: Float, t: Float, r: Float, b: Float) = left < r && l < right && top < b && t < bottom
    fun intersect(r: RectF): Boolean {
        if (left < r.right && r.left < right && top < r.bottom && r.top < bottom) {
            left = maxOf(left, r.left); top = maxOf(top, r.top); right = minOf(right, r.right); bottom = minOf(bottom, r.bottom); return true
        }
        return false
    }
    fun union(r: RectF) { if (r.isEmpty) return; if (isEmpty) set(r) else { left = minOf(left, r.left); top = minOf(top, r.top); right = maxOf(right, r.right); bottom = maxOf(bottom, r.bottom) } }
    fun union(x: Float, y: Float) { if (x < left) left = x else if (x > right) right = x; if (y < top) top = y else if (y > bottom) bottom = y }
    fun round(dst: Rect) = dst.set(kotlin.math.round(left).toInt(), kotlin.math.round(top).toInt(), kotlin.math.round(right).toInt(), kotlin.math.round(bottom).toInt())
    fun roundOut(dst: Rect) = dst.set(kotlin.math.floor(left).toInt(), kotlin.math.floor(top).toInt(), kotlin.math.ceil(right).toInt(), kotlin.math.ceil(bottom).toInt())
    fun sort() { if (left > right) { val t = left; left = right; right = t }; if (top > bottom) { val t = top; top = bottom; bottom = t } }
    internal fun sk() = SkRect.makeLTRB(left, top, right, bottom)
    override fun equals(other: Any?) = other is RectF && other.left == left && other.top == top && other.right == right && other.bottom == bottom
    override fun hashCode() = ((left.hashCode() * 31 + top.hashCode()) * 31 + right.hashCode()) * 31 + bottom.hashCode()
    override fun toString() = "RectF($left, $top, $right, $bottom)"
}

class Point(@kotlin.jvm.JvmField var x: Int = 0, @kotlin.jvm.JvmField var y: Int = 0)
class PointF(@kotlin.jvm.JvmField var x: Float = 0f, @kotlin.jvm.JvmField var y: Float = 0f) { fun set(a: Float, b: Float) { x = a; y = b } }

// ---------------------------------------------------------------- Matrix

class Matrix() {
    /** [scaleX, skewX, transX, skewY, scaleY, transY, persp0, persp1, persp2] كما في أندرويد */
    internal val v = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
    constructor(src: Matrix) : this() { src.v.copyInto(v) }
    fun reset() { floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f).copyInto(v) }
    fun set(src: Matrix?) { if (src == null) reset() else src.v.copyInto(v) }
    fun isIdentity() = v.contentEquals(floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f))
    fun getValues(out: FloatArray) = v.copyInto(out)
    fun setValues(src: FloatArray) = src.copyInto(v, 0, 0, 9)
    private fun mul(a: FloatArray, b: FloatArray): FloatArray {
        val r = FloatArray(9)
        for (i in 0..2) for (j in 0..2) r[i * 3 + j] = a[i * 3] * b[j] + a[i * 3 + 1] * b[3 + j] + a[i * 3 + 2] * b[6 + j]
        return r
    }
    private fun post(m: FloatArray): Boolean { mul(m, v).copyInto(v); return true }
    private fun pre(m: FloatArray): Boolean { mul(v, m).copyInto(v); return true }
    private fun scaleM(sx: Float, sy: Float, px: Float = 0f, py: Float = 0f) = floatArrayOf(sx, 0f, px - sx * px, 0f, sy, py - sy * py, 0f, 0f, 1f)
    private fun rotM(deg: Float, px: Float = 0f, py: Float = 0f): FloatArray {
        val r = deg * kotlin.math.PI.toFloat() / 180f
        val c = kotlin.math.cos(r); val s = kotlin.math.sin(r)
        return floatArrayOf(c, -s, px - c * px + s * py, s, c, py - s * px - c * py, 0f, 0f, 1f)
    }
    fun setScale(sx: Float, sy: Float) { scaleM(sx, sy).copyInto(v) }
    fun setScale(sx: Float, sy: Float, px: Float, py: Float) { scaleM(sx, sy, px, py).copyInto(v) }
    fun setTranslate(dx: Float, dy: Float) { floatArrayOf(1f, 0f, dx, 0f, 1f, dy, 0f, 0f, 1f).copyInto(v) }
    fun setRotate(deg: Float) { rotM(deg).copyInto(v) }
    fun setRotate(deg: Float, px: Float, py: Float) { rotM(deg, px, py).copyInto(v) }
    fun postScale(sx: Float, sy: Float) = post(scaleM(sx, sy))
    fun postScale(sx: Float, sy: Float, px: Float, py: Float) = post(scaleM(sx, sy, px, py))
    fun postTranslate(dx: Float, dy: Float) = post(floatArrayOf(1f, 0f, dx, 0f, 1f, dy, 0f, 0f, 1f))
    fun postRotate(deg: Float) = post(rotM(deg))
    fun postRotate(deg: Float, px: Float, py: Float) = post(rotM(deg, px, py))
    fun postConcat(m: Matrix) = post(m.v)
    fun preScale(sx: Float, sy: Float) = pre(scaleM(sx, sy))
    fun preScale(sx: Float, sy: Float, px: Float, py: Float) = pre(scaleM(sx, sy, px, py))
    fun preTranslate(dx: Float, dy: Float) = pre(floatArrayOf(1f, 0f, dx, 0f, 1f, dy, 0f, 0f, 1f))
    fun preRotate(deg: Float) = pre(rotM(deg))
    fun preRotate(deg: Float, px: Float, py: Float) = pre(rotM(deg, px, py))
    fun preConcat(m: Matrix) = pre(m.v)
    fun setConcat(a: Matrix, b: Matrix): Boolean { mul(a.v, b.v).copyInto(v); return true }
    fun mapPoints(pts: FloatArray) = mapPoints(pts, pts)
    fun mapPoints(dst: FloatArray, src: FloatArray) {
        var i = 0
        while (i + 1 < src.size) {
            val x = src[i]; val y = src[i + 1]
            val w = v[6] * x + v[7] * y + v[8]
            dst[i] = (v[0] * x + v[1] * y + v[2]) / w
            dst[i + 1] = (v[3] * x + v[4] * y + v[5]) / w
            i += 2
        }
    }
    fun mapRect(r: RectF): Boolean {
        val p = floatArrayOf(r.left, r.top, r.right, r.top, r.right, r.bottom, r.left, r.bottom)
        mapPoints(p)
        r.set(minOf(p[0], p[2], p[4], p[6]), minOf(p[1], p[3], p[5], p[7]), maxOf(p[0], p[2], p[4], p[6]), maxOf(p[1], p[3], p[5], p[7]))
        return true
    }
    fun mapRect(dst: RectF, src: RectF): Boolean { dst.set(src); return mapRect(dst) }
    fun mapRadius(r: Float): Float = r * kotlin.math.sqrt(kotlin.math.abs(v[0] * v[4] - v[1] * v[3]))
    fun invert(inverse: Matrix): Boolean {
        val a = v
        val det = a[0] * (a[4] * a[8] - a[5] * a[7]) - a[1] * (a[3] * a[8] - a[5] * a[6]) + a[2] * (a[3] * a[7] - a[4] * a[6])
        if (det == 0f) return false
        val r = floatArrayOf(
            (a[4] * a[8] - a[5] * a[7]) / det, (a[2] * a[7] - a[1] * a[8]) / det, (a[1] * a[5] - a[2] * a[4]) / det,
            (a[5] * a[6] - a[3] * a[8]) / det, (a[0] * a[8] - a[2] * a[6]) / det, (a[2] * a[3] - a[0] * a[5]) / det,
            (a[3] * a[7] - a[4] * a[6]) / det, (a[1] * a[6] - a[0] * a[7]) / det, (a[0] * a[4] - a[1] * a[3]) / det,
        )
        r.copyInto(inverse.v)
        return true
    }
    fun setRectToRect(src: RectF, dst: RectF, stf: ScaleToFit): Boolean {
        if (src.isEmpty) { reset(); return false }
        var sx = dst.width() / src.width(); var sy = dst.height() / src.height()
        if (stf != ScaleToFit.FILL) { val s = minOf(sx, sy); sx = s; sy = s }
        var tx = dst.left - src.left * sx; var ty = dst.top - src.top * sy
        if (stf == ScaleToFit.CENTER) { tx += (dst.width() - src.width() * sx) / 2; ty += (dst.height() - src.height() * sy) / 2 }
        else if (stf == ScaleToFit.END) { tx += dst.width() - src.width() * sx; ty += dst.height() - src.height() * sy }
        floatArrayOf(sx, 0f, tx, 0f, sy, ty, 0f, 0f, 1f).copyInto(v)
        return true
    }
    enum class ScaleToFit { FILL, START, CENTER, END }
    internal fun sk() = Matrix33(*v)
    companion object {
        const val MSCALE_X = 0; const val MSKEW_X = 1; const val MTRANS_X = 2
        const val MSKEW_Y = 3; const val MSCALE_Y = 4; const val MTRANS_Y = 5
        const val MPERSP_0 = 6; const val MPERSP_1 = 7; const val MPERSP_2 = 8
    }
}

// ---------------------------------------------------------------- PorterDuff / effects / shaders

object PorterDuff {
    enum class Mode(internal val sk: SkBlend) {
        CLEAR(SkBlend.CLEAR), SRC(SkBlend.SRC), DST(SkBlend.DST), SRC_OVER(SkBlend.SRC_OVER), DST_OVER(SkBlend.DST_OVER),
        SRC_IN(SkBlend.SRC_IN), DST_IN(SkBlend.DST_IN), SRC_OUT(SkBlend.SRC_OUT), DST_OUT(SkBlend.DST_OUT),
        SRC_ATOP(SkBlend.SRC_ATOP), DST_ATOP(SkBlend.DST_ATOP), XOR(SkBlend.XOR), DARKEN(SkBlend.DARKEN),
        LIGHTEN(SkBlend.LIGHTEN), MULTIPLY(SkBlend.MULTIPLY), SCREEN(SkBlend.SCREEN), ADD(SkBlend.PLUS), OVERLAY(SkBlend.OVERLAY)
    }
}

open class Xfermode
class PorterDuffXfermode(val mode: PorterDuff.Mode) : Xfermode()

open class PathEffect { internal open fun sk(): org.jetbrains.skia.PathEffect? = null }
class DashPathEffect(private val intervals: FloatArray, private val phase: Float) : PathEffect() {
    override fun sk() = org.jetbrains.skia.PathEffect.makeDash(intervals, phase)
}
class CornerPathEffect(private val radius: Float) : PathEffect() {
    override fun sk() = org.jetbrains.skia.PathEffect.makeCorner(radius)
}

open class Shader { internal open fun sk(): org.jetbrains.skia.Shader? = null
    enum class TileMode(internal val sk: org.jetbrains.skia.FilterTileMode) { CLAMP(org.jetbrains.skia.FilterTileMode.CLAMP), REPEAT(org.jetbrains.skia.FilterTileMode.REPEAT), MIRROR(org.jetbrains.skia.FilterTileMode.MIRROR) }
}
class LinearGradient(private val x0: Float, private val y0: Float, private val x1: Float, private val y1: Float, private val colors: IntArray, private val positions: FloatArray?, private val tile: Shader.TileMode) : Shader() {
    constructor(x0: Float, y0: Float, x1: Float, y1: Float, c0: Int, c1: Int, tile: Shader.TileMode) : this(x0, y0, x1, y1, intArrayOf(c0, c1), null, tile)
    override fun sk() = org.jetbrains.skia.Shader.makeLinearGradient(x0, y0, x1, y1, colors, positions, org.jetbrains.skia.GradientStyle(tile.sk, true, null))
}
class BitmapShader(private val bmp: Bitmap, private val tx: Shader.TileMode, private val ty: Shader.TileMode) : Shader() {
    override fun sk() = Image.makeFromBitmap(bmp.sk).makeShader(tx.sk, ty.sk, SamplingMode.LINEAR, null)
}
open class ColorFilter { internal open fun sk(): org.jetbrains.skia.ColorFilter? = null }
class PorterDuffColorFilter(private val color: Int, private val mode: PorterDuff.Mode) : ColorFilter() {
    override fun sk() = org.jetbrains.skia.ColorFilter.makeBlend(color, mode.sk)
}
open class MaskFilter
class BlurMaskFilter(val radius: Float, val style: Blur) : MaskFilter() { enum class Blur { NORMAL, SOLID, OUTER, INNER } }

// ---------------------------------------------------------------- Typeface

class Typeface internal constructor(internal val sk: org.jetbrains.skia.Typeface?, val style: Int = NORMAL) {
    fun skTypeface(): org.jetbrains.skia.Typeface? = sk
    val isBold: Boolean get() = style and BOLD != 0
    val isItalic: Boolean get() = style and ITALIC != 0
    companion object {
        const val NORMAL = 0; const val BOLD = 1; const val ITALIC = 2; const val BOLD_ITALIC = 3
        private fun fs(style: Int) = when (style) { BOLD -> FontStyle.BOLD; ITALIC -> FontStyle.ITALIC; BOLD_ITALIC -> FontStyle.BOLD_ITALIC; else -> FontStyle.NORMAL }
        private fun named(name: String?, style: Int) = Typeface(FontMgr.default.matchFamilyStyle(name, fs(style)) ?: FontMgr.default.legacyMakeTypeface(name ?: "", fs(style)), style)
        val DEFAULT: Typeface by lazy { named(null, NORMAL) }
        val DEFAULT_BOLD: Typeface by lazy { named(null, BOLD) }
        val SANS_SERIF: Typeface by lazy { named("Helvetica Neue", NORMAL) }
        val SERIF: Typeface by lazy { named("Times New Roman", NORMAL) }
        val MONOSPACE: Typeface by lazy { named("Menlo", NORMAL) }
        fun create(family: Typeface?, style: Int): Typeface {
            val base = family?.sk ?: return defaultFromStyle(style)
            val name = base.familyName
            return Typeface(FontMgr.default.matchFamilyStyle(name, fs(style)) ?: base, style)
        }
        fun create(family: String?, style: Int): Typeface = named(family, style)
        fun create(family: Typeface?, weight: Int, italic: Boolean): Typeface = create(family, (if (weight >= 600) BOLD else 0) or (if (italic) ITALIC else 0))
        fun defaultFromStyle(style: Int): Typeface = if (style == NORMAL) DEFAULT else named(null, style)
        fun createFromFile(path: String): Typeface {
            val t = FontMgr.default.makeFromFile(path, 0) ?: throw RuntimeException("Font asset not found $path")
            return Typeface(t)
        }
        fun createFromFile(f: java.io.File): Typeface = createFromFile(f.path)
        fun createFromAsset(mgr: android.content.AssetManager, path: String): Typeface =
            createFromFile(java.io.File(com.hamishnotes.app.IosPlatform.assetsDir, path))
    }
}

// ---------------------------------------------------------------- Paint

open class Paint(flags: Int = 0) {
    enum class Style { FILL, STROKE, FILL_AND_STROKE }
    enum class Cap { BUTT, ROUND, SQUARE }
    enum class Join { MITER, ROUND, BEVEL }
    enum class Align { LEFT, CENTER, RIGHT }

    class FontMetrics { @kotlin.jvm.JvmField var top = 0f; @kotlin.jvm.JvmField var ascent = 0f; @kotlin.jvm.JvmField var descent = 0f; @kotlin.jvm.JvmField var bottom = 0f; @kotlin.jvm.JvmField var leading = 0f }
    class FontMetricsInt { var top = 0; var ascent = 0; var descent = 0; var bottom = 0; var leading = 0 }

    var color: Int = Color.BLACK
    var alpha: Int
        get() = color ushr 24
        set(a) { color = (color and 0x00FFFFFF) or ((a.coerceIn(0, 255)) shl 24) }
    var style: Style = Style.FILL
    var strokeWidth: Float = 0f
    var strokeCap: Cap = Cap.BUTT
    var strokeJoin: Join = Join.MITER
    var strokeMiter: Float = 4f
    var isAntiAlias: Boolean = flags and ANTI_ALIAS_FLAG != 0
    var isFilterBitmap: Boolean = flags and FILTER_BITMAP_FLAG != 0
    var isDither: Boolean = flags and DITHER_FLAG != 0
    var textSize: Float = 12f
    var typeface: Typeface = Typeface.DEFAULT
    var textAlign: Align = Align.LEFT
    var isFakeBoldText: Boolean = flags and FAKE_BOLD_TEXT_FLAG != 0
    var isUnderlineText: Boolean = false
    var isStrikeThruText: Boolean = false
    var textSkewX: Float = 0f
    var textScaleX: Float = 1f
    var letterSpacing: Float = 0f
    var xfermode: Xfermode? = null
    var pathEffect: PathEffect? = null
    var shader: Shader? = null
    var colorFilter: ColorFilter? = null
    var maskFilter: MaskFilter? = null
    var isLinearText = false
    var isSubpixelText = false
    var flags: Int = flags
    var textLocale: java.util.Locale? = null
    private var shadow: FloatArray? = null
    private var shadowColor = 0

    constructor(p: Paint) : this(0) { set(p) }

    fun set(p: Paint) {
        color = p.color; style = p.style; strokeWidth = p.strokeWidth; strokeCap = p.strokeCap; strokeJoin = p.strokeJoin
        strokeMiter = p.strokeMiter; isAntiAlias = p.isAntiAlias; isFilterBitmap = p.isFilterBitmap; isDither = p.isDither
        textSize = p.textSize; typeface = p.typeface; textAlign = p.textAlign; isFakeBoldText = p.isFakeBoldText
        isUnderlineText = p.isUnderlineText; textSkewX = p.textSkewX; letterSpacing = p.letterSpacing; xfermode = p.xfermode
        pathEffect = p.pathEffect; shader = p.shader; colorFilter = p.colorFilter; maskFilter = p.maskFilter
        shadow = p.shadow; shadowColor = p.shadowColor
    }
    fun reset() = set(Paint())
    fun setARGB(a: Int, r: Int, g: Int, b: Int) { color = Color.argb(a, r, g, b) }
    fun setShadowLayer(radius: Float, dx: Float, dy: Float, color: Int) { shadow = floatArrayOf(radius, dx, dy); shadowColor = color }
    fun clearShadowLayer() { shadow = null }

    /** نسخة Skia من الفرشاة لرسمة واحدة. */
    internal fun sk(forceMode: PaintMode? = null): org.jetbrains.skia.Paint {
        val p = org.jetbrains.skia.Paint()
        p.color = color
        p.mode = forceMode ?: when (style) { Style.FILL -> PaintMode.FILL; Style.STROKE -> PaintMode.STROKE; Style.FILL_AND_STROKE -> PaintMode.STROKE_AND_FILL }
        p.strokeWidth = strokeWidth
        p.strokeCap = when (strokeCap) { Cap.BUTT -> PaintStrokeCap.BUTT; Cap.ROUND -> PaintStrokeCap.ROUND; Cap.SQUARE -> PaintStrokeCap.SQUARE }
        p.strokeJoin = when (strokeJoin) { Join.MITER -> PaintStrokeJoin.MITER; Join.ROUND -> PaintStrokeJoin.ROUND; Join.BEVEL -> PaintStrokeJoin.BEVEL }
        p.strokeMiter = strokeMiter
        p.isAntiAlias = isAntiAlias
        p.isDither = isDither
        (xfermode as? PorterDuffXfermode)?.let { p.blendMode = it.mode.sk }
        pathEffect?.sk()?.let { p.pathEffect = it }
        shader?.sk()?.let { p.shader = it }
        colorFilter?.sk()?.let { p.colorFilter = it }
        (maskFilter as? BlurMaskFilter)?.let { p.maskFilter = org.jetbrains.skia.MaskFilter.makeBlur(org.jetbrains.skia.FilterBlurMode.NORMAL, it.radius / 2f) }
        shadow?.let { s -> p.imageFilter = org.jetbrains.skia.ImageFilter.makeDropShadow(s[1], s[2], s[0] / 2f, s[0] / 2f, shadowColor) }
        return p
    }

    internal fun font(): Font = Font((typeface ?: Typeface.DEFAULT).sk, textSize).apply {
        if (isFakeBoldText) isEmboldened = true
        skewX = textSkewX
        scaleX = textScaleX
        isSubpixel = true
        edging = org.jetbrains.skia.FontEdging.ANTI_ALIAS
    }

    internal fun line(text: String): TextLine = TextLine.make(text, font())

    fun measureText(text: String): Float = if (text.isEmpty()) 0f else line(text).width + letterSpacing * textSize * text.length
    fun measureText(text: CharSequence, start: Int, end: Int): Float = measureText(text.subSequence(start, end).toString())
    fun measureText(text: CharArray, index: Int, count: Int): Float = measureText(text.concatToString(index, index + count))
    fun getTextWidths(text: String, widths: FloatArray): Int {
        for (i in text.indices) widths[i] = measureText(text[i].toString())
        return text.length
    }
    fun breakText(text: String, measureForwards: Boolean, maxWidth: Float, measuredWidth: FloatArray?): Int {
        var n = 0
        while (n < text.length && measureText(text, 0, n + 1) <= maxWidth) n++
        measuredWidth?.set(0, measureText(text, 0, n))
        return n
    }

    fun getTextBounds(text: String, start: Int, end: Int, bounds: Rect) {
        val s = text.substring(start, end)
        if (s.isEmpty()) { bounds.setEmpty(); return }
        val path = Path()
        getTextPath(s, 0, s.length, 0f, 0f, path)
        val b = path.sk.computeTightBounds()
        bounds.set(kotlin.math.floor(b.left).toInt(), kotlin.math.floor(b.top).toInt(), kotlin.math.ceil(b.right).toInt(), kotlin.math.ceil(b.bottom).toInt())
    }
    fun getTextBounds(text: CharSequence, start: Int, end: Int, bounds: Rect) = getTextBounds(text.toString(), start, end, bounds)

    /** مسار النص بعد التشكيل (العربي متصل)، من محرك HarfBuzz في Skia. */
    fun getTextPath(text: String, start: Int, end: Int, x: Float, y: Float, path: Path) {
        path.reset()
        val s = text.substring(start, end)
        if (s.isEmpty()) return
        val tl = line(s)
        val font = font()
        val dx = when (textAlign) { Align.LEFT -> 0f; Align.CENTER -> -tl.width / 2; Align.RIGHT -> -tl.width }
        val blob = tl.textBlob ?: return
        val glyphs = blob.glyphs
        val pos = blob.positions
        for (i in glyphs.indices) {
            val gp = font.getPath(glyphs[i]) ?: continue
            path.sk.addPath(gp, x + dx + pos[i * 2], y + pos[i * 2 + 1], false)
        }
    }

    /** المسافة من بداية النص حتى الموضع offset (يكفي استخدام التطبيق: النص كله تشغيلة واحدة). */
    fun getRunAdvance(text: CharSequence, start: Int, end: Int, contextStart: Int, contextEnd: Int, isRtl: Boolean, offset: Int): Float {
        val s = text.substring(contextStart, contextEnd)
        if (s.isEmpty()) return 0f
        val tl = line(s)
        val full = tl.width
        val x = tl.getCoordAtOffset(offset - contextStart)
        return if (isRtl) full - x else x
    }
    fun getRunAdvance(text: CharArray, start: Int, end: Int, contextStart: Int, contextEnd: Int, isRtl: Boolean, offset: Int): Float =
        getRunAdvance(text.concatToString(), start, end, contextStart, contextEnd, isRtl, offset)

    val fontMetrics: FontMetrics get() = getFontMetrics()
    fun getFontMetrics(): FontMetrics {
        val m = font().metrics
        return FontMetrics().also { it.top = m.top; it.ascent = m.ascent; it.descent = m.descent; it.bottom = m.bottom; it.leading = m.leading }
    }
    fun getFontMetrics(fm: FontMetrics?): Float {
        val m = getFontMetrics()
        fm?.let { it.top = m.top; it.ascent = m.ascent; it.descent = m.descent; it.bottom = m.bottom; it.leading = m.leading }
        return m.descent - m.ascent + m.leading
    }
    val fontSpacing: Float get() = getFontMetrics(null)
    fun ascent(): Float = getFontMetrics().ascent
    fun descent(): Float = getFontMetrics().descent
    fun hasGlyph(s: String): Boolean = font().getStringGlyphs(s).none { it.toInt() == 0 }

    companion object {
        const val ANTI_ALIAS_FLAG = 1
        const val FILTER_BITMAP_FLAG = 2
        const val DITHER_FLAG = 4
        const val UNDERLINE_TEXT_FLAG = 8
        const val FAKE_BOLD_TEXT_FLAG = 32
        const val LINEAR_TEXT_FLAG = 64
        const val SUBPIXEL_TEXT_FLAG = 128
    }
}

// ---------------------------------------------------------------- Path

open class Path internal constructor(internal val sk: org.jetbrains.skia.Path) {
    constructor() : this(org.jetbrains.skia.Path())
    constructor(src: Path) : this(org.jetbrains.skia.Path().apply { addPath(src.sk, false) ; fillMode = src.sk.fillMode })

    companion object { fun wrapSkia(p: org.jetbrains.skia.Path) = Path(p) }

    enum class Direction(internal val sk: PathDirection) { CW(PathDirection.CLOCKWISE), CCW(PathDirection.COUNTER_CLOCKWISE) }
    enum class FillType(internal val sk: PathFillMode) {
        WINDING(PathFillMode.WINDING), EVEN_ODD(PathFillMode.EVEN_ODD), INVERSE_WINDING(PathFillMode.INVERSE_WINDING), INVERSE_EVEN_ODD(PathFillMode.INVERSE_EVEN_ODD)
    }
    enum class Op(internal val sk: org.jetbrains.skia.PathOp) {
        DIFFERENCE(org.jetbrains.skia.PathOp.DIFFERENCE), INTERSECT(org.jetbrains.skia.PathOp.INTERSECT), UNION(org.jetbrains.skia.PathOp.UNION),
        XOR(org.jetbrains.skia.PathOp.XOR), REVERSE_DIFFERENCE(org.jetbrains.skia.PathOp.REVERSE_DIFFERENCE)
    }

    var fillType: FillType
        get() = FillType.entries.first { it.sk == sk.fillMode }
        set(v) { sk.fillMode = v.sk }
    val isEmpty: Boolean get() = sk.isEmpty
    fun isEmpty(): Boolean = sk.isEmpty
    fun moveTo(x: Float, y: Float) { sk.moveTo(x, y) }
    fun lineTo(x: Float, y: Float) { sk.lineTo(x, y) }
    fun rMoveTo(dx: Float, dy: Float) { sk.rMoveTo(dx, dy) }
    fun rLineTo(dx: Float, dy: Float) { sk.rLineTo(dx, dy) }
    fun quadTo(x1: Float, y1: Float, x2: Float, y2: Float) { sk.quadTo(x1, y1, x2, y2) }
    fun rQuadTo(x1: Float, y1: Float, x2: Float, y2: Float) { sk.rQuadTo(x1, y1, x2, y2) }
    fun cubicTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) { sk.cubicTo(x1, y1, x2, y2, x3, y3) }
    fun rCubicTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) { sk.rCubicTo(x1, y1, x2, y2, x3, y3) }
    fun arcTo(oval: RectF, startAngle: Float, sweepAngle: Float, forceMoveTo: Boolean = false) { sk.arcTo(oval.sk(), startAngle, sweepAngle, forceMoveTo) }
    fun arcTo(l: Float, t: Float, r: Float, b: Float, startAngle: Float, sweepAngle: Float, forceMoveTo: Boolean) = arcTo(RectF(l, t, r, b), startAngle, sweepAngle, forceMoveTo)
    fun close() { sk.closePath() }
    fun reset() { sk.reset() }
    fun rewind() { sk.rewind() }
    fun set(src: Path) { sk.reset(); sk.addPath(src.sk, false); sk.fillMode = src.sk.fillMode }
    fun addRect(l: Float, t: Float, r: Float, b: Float, dir: Direction) { sk.addRect(SkRect.makeLTRB(l, t, r, b), dir.sk, 0) }
    fun addRect(rect: RectF, dir: Direction) { sk.addRect(rect.sk(), dir.sk, 0) }
    fun addRoundRect(rect: RectF, rx: Float, ry: Float, dir: Direction) { sk.addRRect(RRect.makeLTRB(rect.left, rect.top, rect.right, rect.bottom, rx, ry), dir.sk, 0) }
    fun addRoundRect(l: Float, t: Float, r: Float, b: Float, rx: Float, ry: Float, dir: Direction) = addRoundRect(RectF(l, t, r, b), rx, ry, dir)
    fun addRoundRect(rect: RectF, radii: FloatArray, dir: Direction) {
        sk.addRRect(RRect.makeComplexLTRB(rect.left, rect.top, rect.right, rect.bottom, radii), dir.sk, 0)
    }
    fun addCircle(x: Float, y: Float, r: Float, dir: Direction) { sk.addCircle(x, y, r, dir.sk) }
    fun addOval(oval: RectF, dir: Direction) { sk.addOval(oval.sk(), dir.sk, 1) }
    fun addOval(l: Float, t: Float, r: Float, b: Float, dir: Direction) = addOval(RectF(l, t, r, b), dir)
    fun addArc(oval: RectF, startAngle: Float, sweepAngle: Float) { sk.addArc(oval.sk(), startAngle, sweepAngle) }
    fun addPath(src: Path) { sk.addPath(src.sk, false) }
    fun addPath(src: Path, dx: Float, dy: Float) { sk.addPath(src.sk, dx, dy, false) }
    fun addPath(src: Path, m: Matrix) { sk.addPath(src.sk, m.sk(), false) }
    fun offset(dx: Float, dy: Float) { sk.offset(dx, dy, null) }
    fun offset(dx: Float, dy: Float, dst: Path?) { if (dst == null) offset(dx, dy) else { dst.set(this); dst.offset(dx, dy) } }
    fun transform(m: Matrix) { sk.transform(m.sk()) }
    fun transform(m: Matrix, dst: Path?) { if (dst == null) transform(m) else { dst.set(this); dst.transform(m) } }
    fun computeBounds(bounds: RectF, exact: Boolean) {
        val b = if (exact) sk.computeTightBounds() else sk.bounds
        bounds.set(b.left, b.top, b.right, b.bottom)
    }
    fun op(path: Path, op: Op): Boolean {
        val r = org.jetbrains.skia.Path.makeCombining(sk, path.sk, op.sk) ?: return false
        sk.reset(); sk.addPath(r, false); sk.fillMode = r.fillMode
        return true
    }
    fun op(p1: Path, p2: Path, op: Op): Boolean {
        val r = org.jetbrains.skia.Path.makeCombining(p1.sk, p2.sk, op.sk) ?: return false
        sk.reset(); sk.addPath(r, false); sk.fillMode = r.fillMode
        return true
    }
    fun setLastPoint(x: Float, y: Float) { sk.setLastPt(x, y) }
    fun incReserve(n: Int) {}
    fun approximate(acceptableError: Float): FloatArray {
        val out = ArrayList<Float>()
        val m = org.jetbrains.skia.PathMeasure(sk, false)
        var acc = 0f
        do {
            val len = m.length
            val steps = maxOf(2, (len / maxOf(acceptableError * 4, 0.5f)).toInt())
            for (i in 0..steps) {
                val d = len * i / steps
                val p = m.getPosition(d) ?: continue
                out.add(((acc + d) / maxOf(1f, len)).coerceIn(0f, 1f)); out.add(p.x); out.add(p.y)
            }
            acc += len
        } while (m.nextContour())
        return out.toFloatArray()
    }
}

class PathMeasure(path: Path? = null, forceClosed: Boolean = false) {
    private var m = org.jetbrains.skia.PathMeasure(path?.sk ?: org.jetbrains.skia.Path(), forceClosed, 1f)
    fun setPath(path: Path?, forceClosed: Boolean) { m = org.jetbrains.skia.PathMeasure(path?.sk ?: org.jetbrains.skia.Path(), forceClosed, 1f) }
    val length: Float get() = m.length
    fun getLength(): Float = m.length
    fun getPosTan(distance: Float, pos: FloatArray?, tan: FloatArray?): Boolean {
        val p = m.getPosition(distance) ?: return false
        pos?.let { it[0] = p.x; it[1] = p.y }
        tan?.let { t -> m.getTangent(distance)?.let { t[0] = it.x; t[1] = it.y } }
        return true
    }
    fun getSegment(start: Float, stop: Float, dst: Path, startWithMoveTo: Boolean): Boolean = m.getSegment(start, stop, dst.sk, startWithMoveTo)
    fun nextContour(): Boolean = m.nextContour()
    fun isClosed(): Boolean = m.isClosed
}

// ---------------------------------------------------------------- Bitmap

class Bitmap internal constructor(internal var sk: org.jetbrains.skia.Bitmap, var config: Config = Config.ARGB_8888) {
    enum class Config { ALPHA_8, RGB_565, ARGB_4444, ARGB_8888, RGBA_F16, HARDWARE }
    enum class CompressFormat(internal val sk: EncodedImageFormat) {
        JPEG(EncodedImageFormat.JPEG), PNG(EncodedImageFormat.PNG), WEBP(EncodedImageFormat.WEBP),
        WEBP_LOSSY(EncodedImageFormat.WEBP), WEBP_LOSSLESS(EncodedImageFormat.WEBP)
    }

    val width: Int get() = sk.width
    val height: Int get() = sk.height
    fun getWidth() = width
    fun getHeight() = height
    var isRecycled: Boolean = false
        private set
    val isMutable: Boolean get() = !sk.isImmutable
    var density: Int = 0
    val byteCount: Int get() = sk.rowBytes * sk.height
    val allocationByteCount: Int get() = byteCount
    val rowBytes: Int get() = sk.rowBytes
    fun hasAlpha(): Boolean = !sk.isOpaque
    fun setHasAlpha(v: Boolean) {}
    fun prepareToDraw() {}

    fun recycle() {
        if (isRecycled) return
        isRecycled = true
        // لا نحرر ذاكرة Skia هنا: قد تكون صورة Compose ما زالت مرسومة؛ يحررها جامع القمامة
    }

    fun eraseColor(c: Int) { sk.erase(c) }
    fun getPixel(x: Int, y: Int): Int = sk.getColor(x, y)
    fun setPixel(x: Int, y: Int, c: Int) {
        val canvas = org.jetbrains.skia.Canvas(sk)
        canvas.drawRect(SkRect.makeXYWH(x.toFloat(), y.toFloat(), 1f, 1f), org.jetbrains.skia.Paint().apply { color = c; blendMode = SkBlend.SRC })
        canvas.close()
    }
    fun getPixels(out: IntArray, offset: Int, stride: Int, x: Int, y: Int, w: Int, h: Int) {
        val bytes = sk.readPixels(ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL), w * 4, x, y) ?: return
        for (row in 0 until h) for (col in 0 until w) {
            val i = (row * w + col) * 4
            out[offset + row * stride + col] = ((bytes[i + 3].toInt() and 0xff) shl 24) or ((bytes[i + 2].toInt() and 0xff) shl 16) or
                ((bytes[i + 1].toInt() and 0xff) shl 8) or (bytes[i].toInt() and 0xff)
        }
    }
    fun setPixels(src: IntArray, offset: Int, stride: Int, x: Int, y: Int, w: Int, h: Int) {
        val bytes = ByteArray(w * h * 4)
        for (row in 0 until h) for (col in 0 until w) {
            val c = src[offset + row * stride + col]
            val i = (row * w + col) * 4
            bytes[i] = c.toByte(); bytes[i + 1] = (c shr 8).toByte(); bytes[i + 2] = (c shr 16).toByte(); bytes[i + 3] = (c ushr 24).toByte()
        }
        val tmp = org.jetbrains.skia.Bitmap()
        tmp.allocPixels(ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL))
        tmp.installPixels(bytes)
        val c = org.jetbrains.skia.Canvas(sk)
        c.drawImage(Image.makeFromBitmap(tmp), x.toFloat(), y.toFloat(), org.jetbrains.skia.Paint().apply { blendMode = SkBlend.SRC })
        c.close()
    }

    fun compress(format: CompressFormat, quality: Int, out: java.io.OutputStream): Boolean {
        val data = Image.makeFromBitmap(sk).encodeToData(format.sk, quality) ?: return false
        out.write(data.bytes)
        return true
    }

    fun copy(config: Config?, isMutable: Boolean): Bitmap {
        val b = org.jetbrains.skia.Bitmap()
        b.allocPixels(sk.imageInfo)
        val c = org.jetbrains.skia.Canvas(b)
        c.drawImage(Image.makeFromBitmap(sk), 0f, 0f)
        c.close()
        return Bitmap(b, config ?: this.config)
    }

    fun extractAlpha(): Bitmap = copy(config, true)!!

    companion object {
        private fun alloc(w: Int, h: Int, config: Config): org.jetbrains.skia.Bitmap {
            val b = org.jetbrains.skia.Bitmap()
            b.allocPixels(ImageInfo.makeN32Premul(maxOf(1, w), maxOf(1, h)))
            b.erase(0)
            return b
        }
        fun createBitmap(w: Int, h: Int, config: Config): Bitmap = Bitmap(alloc(w, h, config), config)
        fun createBitmap(w: Int, h: Int, config: Config, hasAlpha: Boolean): Bitmap = createBitmap(w, h, config)
        fun createBitmap(src: Bitmap): Bitmap = src.copy(src.config, true)!!
        fun createBitmap(src: Bitmap, x: Int, y: Int, w: Int, h: Int): Bitmap = createBitmap(src, x, y, w, h, null, false)
        fun createBitmap(src: Bitmap, x: Int, y: Int, w: Int, h: Int, m: Matrix?, filter: Boolean): Bitmap {
            val srcRect = RectF(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat())
            val dstRect = RectF(0f, 0f, w.toFloat(), h.toFloat())
            m?.mapRect(dstRect)
            val out = createBitmap(kotlin.math.round(dstRect.width()).toInt(), kotlin.math.round(dstRect.height()).toInt(), src.config)
            val c = org.jetbrains.skia.Canvas(out.sk)
            c.translate(-dstRect.left, -dstRect.top)
            m?.let { c.concat(it.sk()) }
            c.drawImageRect(Image.makeFromBitmap(src.sk), srcRect.sk(), SkRect.makeWH(w.toFloat(), h.toFloat()),
                if (filter) SamplingMode.LINEAR else SamplingMode.DEFAULT, null, true)
            c.close()
            return out
        }
        fun createScaledBitmap(src: Bitmap, w: Int, h: Int, filter: Boolean): Bitmap {
            val out = createBitmap(w, h, src.config)
            val c = org.jetbrains.skia.Canvas(out.sk)
            c.drawImageRect(Image.makeFromBitmap(src.sk), SkRect.makeWH(src.width.toFloat(), src.height.toFloat()), SkRect.makeWH(w.toFloat(), h.toFloat()),
                if (filter) SamplingMode.MITCHELL else SamplingMode.DEFAULT, null, true)
            c.close()
            return out
        }
        fun wrap(sk: org.jetbrains.skia.Bitmap) = Bitmap(sk)
    }
}

object BitmapFactory {
    class Options {
        @kotlin.jvm.JvmField var inJustDecodeBounds = false
        @kotlin.jvm.JvmField var inSampleSize = 1
        @kotlin.jvm.JvmField var inPreferredConfig: Bitmap.Config? = Bitmap.Config.ARGB_8888
        @kotlin.jvm.JvmField var inMutable = false
        @kotlin.jvm.JvmField var inScaled = true
        @kotlin.jvm.JvmField var inDensity = 0
        @kotlin.jvm.JvmField var inTargetDensity = 0
        @kotlin.jvm.JvmField var outWidth = -1
        @kotlin.jvm.JvmField var outHeight = -1
        @kotlin.jvm.JvmField var outMimeType: String? = null
    }

    fun decodeByteArray(data: ByteArray, offset: Int, length: Int, opts: Options? = null): Bitmap? {
        val bytes = if (offset == 0 && length == data.size) data else data.copyOfRange(offset, offset + length)
        val img = try { Image.makeFromEncoded(bytes) } catch (t: Throwable) { null } ?: return null
        opts?.outWidth = img.width
        opts?.outHeight = img.height
        opts?.outMimeType = when {
            bytes.size > 3 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() -> "image/png"
            bytes.size > 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "image/jpeg"
            else -> "image/*"
        }
        if (opts?.inJustDecodeBounds == true) { img.close(); return null }
        val sample = maxOf(1, opts?.inSampleSize ?: 1)
        val w = maxOf(1, img.width / sample); val h = maxOf(1, img.height / sample)
        val b = org.jetbrains.skia.Bitmap()
        b.allocPixels(ImageInfo.makeN32Premul(w, h))
        val c = org.jetbrains.skia.Canvas(b)
        c.drawImageRect(img, SkRect.makeWH(img.width.toFloat(), img.height.toFloat()), SkRect.makeWH(w.toFloat(), h.toFloat()), if (sample > 1) SamplingMode.MITCHELL else SamplingMode.DEFAULT, null, true)
        c.close()
        img.close()
        return Bitmap(b)
    }
    fun decodeByteArray(data: ByteArray, offset: Int, length: Int): Bitmap? = decodeByteArray(data, offset, length, null)
    fun decodeFile(path: String?, opts: Options? = null): Bitmap? =
        try { path?.let { java.io.File(it).readBytes() }?.let { decodeByteArray(it, 0, it.size, opts) } } catch (t: Throwable) { null }
    fun decodeFile(path: String?): Bitmap? = decodeFile(path, null)
    fun decodeStream(input: java.io.InputStream?, outPadding: Rect? = null, opts: Options? = null): Bitmap? =
        try { input?.readBytes()?.let { decodeByteArray(it, 0, it.size, opts) } } catch (t: Throwable) { null }
    fun decodeStream(input: java.io.InputStream?): Bitmap? = decodeStream(input, null, null)
    fun decodeResource(res: android.content.res.Resources, id: Int): Bitmap? = null
}

// ---------------------------------------------------------------- Canvas (امتدادات على Canvas الخاص بـ Skia)

/** حجم ما نرسم عليه (Skia لا يحفظه في Canvas نفسه). */
private val canvasSizes = HashMap<Int, Pair<Int, Int>>()
@OptIn(kotlin.experimental.ExperimentalNativeApi::class)
private fun keyOf(c: Canvas): Int = c.identityHashCode()

fun Canvas(bitmap: Bitmap): Canvas {
    val c = org.jetbrains.skia.Canvas(bitmap.sk)
    com.hamishnotes.app.synchronized(canvasSizes) {
        if (canvasSizes.size > 256) canvasSizes.clear()
        canvasSizes[keyOf(c)] = bitmap.width to bitmap.height
    }
    return c
}

/** Canvas للرسم المؤجل (نُعيد تسجيل الحجم). */
fun registerCanvasSizePublic(c: Canvas, w: Int, h: Int) { com.hamishnotes.app.synchronized(canvasSizes) { canvasSizes[keyOf(c)] = w to h } }

val Canvas.width: Int get() = com.hamishnotes.app.synchronized(canvasSizes) { canvasSizes[keyOf(this)]?.first } ?: (com.hamishnotes.app.IosPlatform.screenWidthDp() * com.hamishnotes.app.IosPlatform.screenScale()).toInt()
val Canvas.height: Int get() = com.hamishnotes.app.synchronized(canvasSizes) { canvasSizes[keyOf(this)]?.second } ?: (com.hamishnotes.app.IosPlatform.screenHeightDp() * com.hamishnotes.app.IosPlatform.screenScale()).toInt()
fun Canvas.getWidth() = width
fun Canvas.getHeight() = height

fun Canvas.setBitmap(b: Bitmap?) {}

fun Canvas.drawColor(color: Int) { drawPaint(org.jetbrains.skia.Paint().apply { this.color = color; blendMode = SkBlend.SRC_OVER }) }
fun Canvas.drawColor(color: Int, mode: PorterDuff.Mode) { drawPaint(org.jetbrains.skia.Paint().apply { this.color = color; blendMode = mode.sk }) }
fun Canvas.drawARGB(a: Int, r: Int, g: Int, b: Int) = drawColor(Color.argb(a, r, g, b))
fun Canvas.drawRGB(r: Int, g: Int, b: Int) = drawColor(Color.rgb(r, g, b))
fun Canvas.drawPaint(p: Paint) { drawPaint(p.sk(PaintMode.FILL)) }

fun Canvas.drawLine(x0: Float, y0: Float, x1: Float, y1: Float, p: Paint) {
    drawLine(x0, y0, x1, y1, p.sk(PaintMode.STROKE))
}
fun Canvas.drawLines(pts: FloatArray, p: Paint) = drawLines(pts, 0, pts.size, p)
fun Canvas.drawLines(pts: FloatArray, offset: Int, count: Int, p: Paint) {
    val sp = p.sk(PaintMode.STROKE)
    var i = offset
    while (i + 3 < offset + count) { drawLine(pts[i], pts[i + 1], pts[i + 2], pts[i + 3], sp); i += 4 }
}
fun Canvas.drawPoint(x: Float, y: Float, p: Paint) { drawPoint(x, y, p.sk(PaintMode.STROKE)) }
fun Canvas.drawPoints(pts: FloatArray, p: Paint) { drawPoints(pts, p.sk(PaintMode.STROKE)) }
fun Canvas.drawPoints(pts: FloatArray, offset: Int, count: Int, p: Paint) { drawPoints(pts.copyOfRange(offset, offset + count), p.sk(PaintMode.STROKE)) }
fun Canvas.drawRect(l: Float, t: Float, r: Float, b: Float, p: Paint) { drawRect(SkRect.makeLTRB(l, t, r, b), p.sk()) }
fun Canvas.drawRect(r: RectF, p: Paint) { drawRect(r.sk(), p.sk()) }
fun Canvas.drawRect(r: Rect, p: Paint) { drawRect(r.sk(), p.sk()) }
fun Canvas.drawRoundRect(r: RectF, rx: Float, ry: Float, p: Paint) { drawRRect(RRect.makeLTRB(r.left, r.top, r.right, r.bottom, rx, ry), p.sk()) }
fun Canvas.drawRoundRect(l: Float, t: Float, r: Float, b: Float, rx: Float, ry: Float, p: Paint) = drawRoundRect(RectF(l, t, r, b), rx, ry, p)
fun Canvas.drawCircle(cx: Float, cy: Float, r: Float, p: Paint) { drawCircle(cx, cy, r, p.sk()) }
fun Canvas.drawOval(r: RectF, p: Paint) { drawOval(r.sk(), p.sk()) }
fun Canvas.drawOval(l: Float, t: Float, r: Float, b: Float, p: Paint) = drawOval(RectF(l, t, r, b), p)
fun Canvas.drawArc(oval: RectF, start: Float, sweep: Float, useCenter: Boolean, p: Paint) { drawArc(oval.left, oval.top, oval.right, oval.bottom, start, sweep, useCenter, p.sk()) }
fun Canvas.drawPath(path: Path, p: Paint) { drawPath(path.sk, p.sk()) }

fun Canvas.drawBitmap(b: Bitmap, left: Float, top: Float, p: Paint?) {
    drawImage(Image.makeFromBitmap(b.sk), left, top, p?.sk(PaintMode.FILL))
}
fun Canvas.drawBitmap(b: Bitmap, src: Rect?, dst: RectF, p: Paint?) {
    val s = src?.sk() ?: SkRect.makeWH(b.width.toFloat(), b.height.toFloat())
    drawImageRect(Image.makeFromBitmap(b.sk), s, dst.sk(), if (p?.isFilterBitmap != false) SamplingMode.LINEAR else SamplingMode.DEFAULT, p?.sk(PaintMode.FILL), true)
}
fun Canvas.drawBitmap(b: Bitmap, src: Rect?, dst: Rect, p: Paint?) = drawBitmap(b, src, RectF(dst), p)
fun Canvas.drawBitmap(b: Bitmap, m: Matrix, p: Paint?) {
    save()
    concat(m.sk())
    drawImageRect(Image.makeFromBitmap(b.sk), SkRect.makeWH(b.width.toFloat(), b.height.toFloat()), SkRect.makeWH(b.width.toFloat(), b.height.toFloat()),
        if (p?.isFilterBitmap != false) SamplingMode.LINEAR else SamplingMode.DEFAULT, p?.sk(PaintMode.FILL), true)
    restore()
}

/** الشبكة المشوّهة (حركة الانثناء): مثلثات بإحداثيات صورة. */
fun Canvas.drawBitmapMesh(b: Bitmap, meshWidth: Int, meshHeight: Int, verts: FloatArray, vertOffset: Int, colors: IntArray?, colorOffset: Int, p: Paint?) {
    val cols = meshWidth + 1
    val rows = meshHeight + 1
    val positions = FloatArray(cols * rows * 2) { verts[vertOffset + it] }
    val tex = FloatArray(cols * rows * 2)
    for (y in 0 until rows) for (x in 0 until cols) {
        val i = (y * cols + x) * 2
        tex[i] = b.width * x / meshWidth.toFloat()
        tex[i + 1] = b.height * y / meshHeight.toFloat()
    }
    val idx = ShortArray(meshWidth * meshHeight * 6)
    var k = 0
    for (y in 0 until meshHeight) for (x in 0 until meshWidth) {
        val a = (y * cols + x).toShort(); val bb = (y * cols + x + 1).toShort()
        val c = ((y + 1) * cols + x).toShort(); val d = ((y + 1) * cols + x + 1).toShort()
        idx[k++] = a; idx[k++] = bb; idx[k++] = c
        idx[k++] = bb; idx[k++] = d; idx[k++] = c
    }
    val paint = (p?.sk(PaintMode.FILL) ?: org.jetbrains.skia.Paint()).apply {
        shader = Image.makeFromBitmap(b.sk).makeShader(org.jetbrains.skia.FilterTileMode.CLAMP, org.jetbrains.skia.FilterTileMode.CLAMP, SamplingMode.LINEAR, null)
    }
    drawVertices(VertexMode.TRIANGLES, positions, null, tex, idx, SkBlend.MODULATE, paint)
}

fun Canvas.drawText(text: String, x: Float, y: Float, p: Paint) {
    if (text.isEmpty()) return
    val tl = p.line(text)
    val dx = when (p.textAlign) { Paint.Align.LEFT -> 0f; Paint.Align.CENTER -> -tl.width / 2; Paint.Align.RIGHT -> -tl.width }
    drawTextLine(tl, x + dx, y, p.sk())
    if (p.isUnderlineText) {
        val m = p.getFontMetrics()
        drawRect(SkRect.makeLTRB(x + dx, y + m.descent * 0.35f, x + dx + tl.width, y + m.descent * 0.35f + maxOf(1f, p.textSize / 18f)), p.sk(PaintMode.FILL))
    }
}
fun Canvas.drawText(text: CharSequence, start: Int, end: Int, x: Float, y: Float, p: Paint) = drawText(text.subSequence(start, end).toString(), x, y, p)
fun Canvas.drawText(text: CharArray, index: Int, count: Int, x: Float, y: Float, p: Paint) = drawText(text.concatToString(index, index + count), x, y, p)
fun Canvas.drawTextRun(text: CharSequence, start: Int, end: Int, cs: Int, ce: Int, x: Float, y: Float, rtl: Boolean, p: Paint) = drawText(text.subSequence(start, end).toString(), x, y, p)

fun Canvas.saveLayer(bounds: RectF?, p: Paint?): Int = saveLayer(bounds?.sk(), p?.sk(PaintMode.FILL))
fun Canvas.saveLayer(l: Float, t: Float, r: Float, b: Float, p: Paint?): Int = saveLayer(SkRect.makeLTRB(l, t, r, b), p?.sk(PaintMode.FILL))
fun Canvas.saveLayerAlpha(bounds: RectF?, alpha: Int): Int = saveLayer(bounds?.sk(), org.jetbrains.skia.Paint().apply { this.alpha = alpha })
fun Canvas.concat(m: Matrix) { concat(m.sk()) }
fun Canvas.scale(sx: Float, sy: Float, px: Float, py: Float) { translate(px, py); scale(sx, sy); translate(-px, -py) }
fun Canvas.rotate(deg: Float, px: Float, py: Float) { translate(px, py); rotate(deg); translate(-px, -py) }
fun Canvas.clipRect(r: RectF): Boolean { clipRect(r.sk(), ClipMode.INTERSECT, true); return true }
fun Canvas.clipRect(r: Rect): Boolean { clipRect(r.sk(), ClipMode.INTERSECT, true); return true }
fun Canvas.clipRect(l: Float, t: Float, r: Float, b: Float): Boolean { clipRect(SkRect.makeLTRB(l, t, r, b), ClipMode.INTERSECT, true); return true }
fun Canvas.clipRect(l: Int, t: Int, r: Int, b: Int): Boolean = clipRect(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat())
fun Canvas.clipPath(path: Path): Boolean { clipPath(path.sk, ClipMode.INTERSECT, true); return true }
fun Canvas.clipOutPath(path: Path): Boolean { clipPath(path.sk, ClipMode.DIFFERENCE, true); return true }
fun Canvas.clipOutRect(r: RectF): Boolean { clipRect(r.sk(), ClipMode.DIFFERENCE, true); return true }
