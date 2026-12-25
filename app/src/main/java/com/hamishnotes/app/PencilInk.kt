package com.hamishnotes.app

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * قلم الرصاص: خط بحبيبات ورق ناعمة، والضغط يغيّر الغمق والعرض معًا.
 *
 * يُرسم الخط أولًا «شدةً» (رمادي على أسود، والأقوى يغلب فلا تتراكم المقاطع المتداخلة)، ثم تُضرب
 * الشدة في حبيبات الورق، ثم يحوّلها مرشّح لوني إلى شفافية بلون القلم: الخفيف يترك فراغات كثيرة
 * والقوي يملأ معظمها. الحبيبات مثبّتة على الصفحة (نسبةً لعرضها)، فلا تتحرك مع التمرير أو التكبير،
 * وكل الخطوط في المكان نفسه تشترك فيها. وكل مرور يملأ من فراغاتها للمرور الذي بعده (PencilPasses.kt).
 *
 * الرسم الحي والمحفوظ والتصدير والملصقات كلها من هنا، ولا يُحفظ شيء لكل خط.
 */
internal object PencilInk {
    /** ضغط ثابت لما لا ضغط له (إصبع، قلم بلا ضغط، شكل). */
    const val FLAT = 0.55f

    private const val GRAIN = 512
    /** عرض الصفحة بالبكسل الذي تكون فيه حبة النسيج بكسلًا واحدًا. */
    private const val GRAIN_W = 2400f
    /** أعمق حبة: كم تُنقص من الشدة. */
    private const val DEPTH = 0.78f
    /** الشدة بعد الحبيبات ← شفافية: a = GAIN·v − CUT. */
    private const val GAIN = 2.5f
    private const val CUT = 0.33f
    /** درجات الضغط: مقاطع الدرجة نفسها مسار واحد. */
    private const val LEVELS = 10
    private const val TILE = 512
    private const val TILED_AREA = 800_000f

    /** حافة ناعمة في الثلث الخارجي: نسبة العرض ونسبة الشدة لكل طبقة. */
    private val SOFT = arrayOf(floatArrayOf(1f, 0.3f), floatArrayOf(0.84f, 0.65f), floatArrayOf(0.68f, 1f))
    private val THIN = arrayOf(floatArrayOf(1f, 0.5f), floatArrayOf(0.7f, 1f))
    private val QUICK = arrayOf(floatArrayOf(0.85f, 1f))

    fun widthOf(p: Float): Float = 0.62f + 0.5f * p
    fun strengthOf(p: Float): Float = (0.23f + 0.75f * p).coerceIn(0f, 1f)
    fun levelOf(p: Float): Int = (p.coerceIn(0f, 1f) * LEVELS).roundToInt()

    /** مقاطع متتالية بدرجة ضغط واحدة. */
    class Run(val path: Path, val level: Int, val dash: Int = LineStyle.SOLID)

    /**
     * مقاطع الخط من القطعة [from] إلى [to] (القطعة k تنتهي عند منتصف النقطتين k وk+1، والأخيرة عند آخر نقطة):
     * المنحنيات نفسها في buildPath.
     */
    fun runs(pts: List<Pt>, w: Float, from: Int = 1, to: Int = pts.size - 1): List<Run> {
        val n = pts.size
        if (n == 0) return emptyList()
        if (n == 1) return listOf(Run(Path().apply { moveTo(pts[0].x * w, pts[0].y * w); lineTo(pts[0].x * w + 0.01f, pts[0].y * w) }, levelOf(pts[0].p)))
        val out = ArrayList<Run>()
        var cur: Run? = null
        for (k in from..to) {
            val q = pts[k]
            val lv = levelOf(q.p)
            var r = cur
            if (r == null || r.level != lv) {
                r = Run(Path(), lv)
                val a = pts[k - 1]
                if (k == 1) r.path.moveTo(a.x * w, a.y * w) else r.path.moveTo((a.x + q.x) / 2f * w, (a.y + q.y) / 2f * w)
                out.add(r)
                cur = r
            }
            if (k < n - 1) {
                val b = pts[k + 1]
                r.path.quadTo(q.x * w, q.y * w, (q.x + b.x) / 2f * w, (q.y + b.y) / 2f * w)
            } else r.path.lineTo(q.x * w, q.y * w)
        }
        return out
    }

    /** خط متقطع أو شكل: مسار واحد بضغط ثابت. */
    private fun flatRun(pts: List<Pt>, w: Float, style: Int, sharp: Boolean): Run {
        val path = Path()
        path.moveTo(pts[0].x * w, pts[0].y * w)
        if (pts.size == 1) path.lineTo(pts[0].x * w + 0.01f, pts[0].y * w)
        if (sharp) {
            val closed = isClosedShape(pts)
            for (i in 1 until (if (closed) pts.size - 1 else pts.size)) path.lineTo(pts[i].x * w, pts[i].y * w)
            if (closed) path.close()
        } else {
            for (i in 1 until pts.size - 1) path.quadTo(pts[i].x * w, pts[i].y * w, (pts[i].x + pts[i + 1].x) / 2f * w, (pts[i].y + pts[i + 1].y) / 2f * w)
            if (pts.size > 1) path.lineTo(pts.last().x * w, pts.last().y * w)
        }
        return Run(path, levelOf(FLAT), style)
    }

    private fun strokePaint(sharp: Boolean) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = if (sharp) Paint.Join.MITER else Paint.Join.ROUND
        strokeMiter = 10f
        xfermode = PorterDuffXfermode(PorterDuff.Mode.LIGHTEN)
    }

    /** يرسم الشدة فوق أسود معتم. */
    fun drawField(c: Canvas, runs: List<Run>, widthPx: Float, sharp: Boolean = false, quick: Boolean = false) {
        val p = strokePaint(sharp)
        for (r in runs) {
            val q = r.level / LEVELS.toFloat()
            val full = max(widthPx * widthOf(q), 1f)
            val s = strengthOf(q)
            for (e in if (quick) QUICK else if (full < 8f) THIN else SOFT) {
                p.strokeWidth = full * e[0]
                val v = (s * e[1] * 255f).roundToInt()
                p.color = (255 shl 24) or (v shl 16) or (v shl 8) or v
                p.pathEffect = when (r.dash) {
                    LineStyle.DASHED -> DashPathEffect(floatArrayOf(full * 3.2f + 6f, full * 2.6f + 5f), 0f)
                    LineStyle.DOTTED -> DashPathEffect(floatArrayOf(0.1f, full * 2.2f + 3f), 0f)
                    else -> null
                }
                c.drawPath(r.path, p)
            }
        }
    }

    /**
     * طبقة قلم الرصاص: يرسم [field] الشدة داخلها، ثم الحبيبات، ثم تظهر بلون القلم.
     * [grainW]: عرض الصفحة بالبكسل في إحداثيات هذه اللوحة (يحدد حجم الحبيبات ومكانها).
     */
    fun layer(c: Canvas, box: RectF, color: Int, grainW: Float, under: PencilDensity? = null, w: Float = grainW, field: (Canvas) -> Unit) {
        val l = floor(box.left)
        val t = floor(box.top)
        val r = ceil(box.right)
        val b = ceil(box.bottom)
        if (r <= l || b <= t) return
        val a = (color ushr 24) / 255f
        val out = Paint().apply {
            colorFilter = ColorMatrixColorFilter(
                floatArrayOf(
                    0f, 0f, 0f, 0f, ((color shr 16) and 255).toFloat(),
                    0f, 0f, 0f, 0f, ((color shr 8) and 255).toFloat(),
                    0f, 0f, 0f, 0f, (color and 255).toFloat(),
                    GAIN * a, 0f, 0f, 0f, -CUT * a * 255f
                )
            )
        }
        val save = c.saveLayer(l, t, r, b, out)
        c.drawRect(l, t, r, b, Paint().apply { this.color = 0xFF000000.toInt() })
        field(c)
        if (under != null && under.touches(box, w)) {
            // الحبيبات بعد أن ملأ الرصاص السابق بعضها
            c.saveLayer(l, t, r, b, multiply)
            c.drawRect(l, t, r, b, grainPaint(grainW, over = true))
            under.fill(c, w)
        } else c.drawRect(l, t, r, b, grainPaint(grainW))
        c.restoreToCount(save)
    }

    fun padOf(px: Float, sharp: Boolean): Float = max(px, 1f) * (if (sharp) 3f else 0.6f) + 2f

    /**
     * يرسم خطًا كاملًا. pts نسبية لـ[w].
     * كل مرور فوق مكان سبق رسمه يملأ فراغات الورق ويغمّقه: [density] ما تراكم قبل هذا الخط،
     * ويُضاف إليه الخط بعد رسمه إلا إن كان [keep] خطأ (رسم مؤقت لا يغيّره).
     */
    fun draw(
        c: Canvas, pts: List<Pt>, color: Int, width: Float, w: Float,
        grainW: Float = w, style: Int = LineStyle.SOLID, sharp: Boolean = false,
        density: PencilDensity? = null, keep: Boolean = true
    ) {
        if (pts.isEmpty()) return
        val px = width * w
        val pad = padOf(px, sharp)
        val box = boxOf(pts, w, pad)
        if (c.quickReject(box, Canvas.EdgeType.AA)) return
        val flat = sharp || style != LineStyle.SOLID
        val starts = if (flat) listOf(1) else PassSplitter.starts(pts, width)
        var under = density
        if (starts.size > 1 && (density == null || !keep)) {
            under = if (density != null) density.copy() else {
                val clip = c.clipBounds
                val b = RectF(box)
                if (!clip.isEmpty && !b.intersect(RectF(clip))) return
                PencilDensity.of(b, w, grainW)
            }
        }
        val write = under != null && (keep && density != null || starts.size > 1)
        for ((i, from) in starts.withIndex()) {
            val to = if (i + 1 < starts.size) starts[i + 1] - 1 else pts.size - 1
            val rs = if (flat) listOf(flatRun(pts, w, style, sharp)) else runs(pts, w, from, to)
            val a = if (starts.size == 1) 0 else from - 1
            val b = if (starts.size == 1) pts.size - 1 else to
            for (r in boxes(pts, a, b, w, pad, c.isHardwareAccelerated)) {
                if (c.quickReject(r, Canvas.EdgeType.AA)) continue
                val save = c.save()
                c.clipRect(floor(r.left), floor(r.top), ceil(r.right), ceil(r.bottom))
                layer(c, r, color, grainW, under, w) { drawField(it, rs, px, sharp) }
                c.restoreToCount(save)
            }
            if (write && under != null) {
                val dw = under.w
                val dr = if (flat) listOf(flatRun(pts, dw, style, sharp)) else runs(pts, dw, from, to)
                under.deposit(boxes(pts, a, b, dw, padOf(width * dw, sharp), false)) { drawField(it, dr, width * dw, sharp) }
            }
        }
    }

    /** مساحة النقاط من [a] إلى [b]: مستطيل واحد، أو للخط الطويل مربعات على مساره فقط، فلا تُحجز طبقة بحجم الصفحة. */
    private fun boxes(pts: List<Pt>, a: Int, b: Int, w: Float, pad: Float, one: Boolean): List<RectF> {
        val box = boxOf(if (a == 0 && b == pts.size - 1) pts else pts.subList(a, b + 1), w, pad)
        if (one || box.width() * box.height() < TILED_AREA) return listOf(box)
        val seen = LinkedHashSet<Long>()
        for (i in a..b) {
            val p = pts[i]
            val q = pts[if (i < b) i + 1 else i]
            val x0 = floor((min(p.x, q.x) * w - pad) / TILE).toInt()
            val x1 = floor((max(p.x, q.x) * w + pad) / TILE).toInt()
            val y0 = floor((min(p.y, q.y) * w - pad) / TILE).toInt()
            val y1 = floor((max(p.y, q.y) * w + pad) / TILE).toInt()
            for (ty in y0..y1) for (tx in x0..x1) seen.add((ty.toLong() shl 32) or (tx.toLong() and 0xFFFFFFFFL))
        }
        val out = ArrayList<RectF>(seen.size)
        for (key in seen) {
            val tx = key.toInt()
            val ty = (key shr 32).toInt()
            val tile = RectF(tx * TILE.toFloat(), ty * TILE.toFloat(), (tx + 1f) * TILE, (ty + 1f) * TILE)
            if (tile.intersect(box)) out.add(tile)
        }
        return out
    }

    /** خطوط متتالية بلون واحد في طبقة واحدة وبحافة بسيطة: قبل أن تجهز صورة الصفحة (إطار أو اثنان). */
    fun drawQuick(c: Canvas, list: List<Ink>, color: Int, w: Float) {
        val box = RectF()
        for (s in list) if (s.pts.isNotEmpty()) box.union(boxOf(s.pts, w, s.width * w + 2f))
        layer(c, box, color, w) { cv ->
            for (s in list) if (s.pts.isNotEmpty()) {
                val flat = s.shape || s.style != LineStyle.SOLID
                drawField(cv, if (flat) listOf(flatRun(s.pts, w, s.style, s.shape)) else runs(s.pts, w), s.width * w, s.shape, quick = true)
            }
        }
    }

    fun boxOf(pts: List<Pt>, w: Float, pad: Float): RectF {
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (p in pts) {
            if (p.x < l) l = p.x; if (p.x > r) r = p.x
            if (p.y < t) t = p.y; if (p.y > b) b = p.y
        }
        return RectF(l * w - pad, t * w - pad, r * w + pad, b * w + pad)
    }

    // ---------- حبيبات الورق ----------

    /** النسيج بأحجام متناصفة: المصغّر متوسط الأكبر، فلا يتلألأ في الصور المصغّرة. */
    private val grain: List<Bitmap> by lazy {
        var size = GRAIN
        var g = grainValues(size)
        val out = ArrayList<Bitmap>()
        while (size >= 32) {
            val n = size
            val v = g
            out.add(Bitmap.createBitmap(IntArray(n * n) { i ->
                val k = ((1f - DEPTH * v[i]) * 255f).roundToInt().coerceIn(0, 255)
                (255 shl 24) or (k shl 16) or (k shl 8) or k
            }, n, n, Bitmap.Config.ARGB_8888))
            val h = n / 2
            g = FloatArray(h * h) { i ->
                val x = i % h * 2
                val y = i / h * 2
                (v[y * n + x] + v[y * n + x + 1] + v[(y + 1) * n + x] + v[(y + 1) * n + x + 1]) / 4f
            }
            size = h
        }
        out
    }

    /** ضجيج ناعم (حبة وحبتان) يتكرر بلا حد ظاهر، موزّع بالتساوي بين 0 و1، وثابت دائمًا. */
    fun grainValues(n: Int): FloatArray {
        val rnd = java.util.Random(20481)
        val fine = FloatArray(n * n) { rnd.nextFloat() }
        val base = FloatArray(n * n) { rnd.nextFloat() }
        val mix = FloatArray(n * n) { i ->
            val x = i % n
            val y = i / n
            var s = 0f
            for (dy in 0..1) for (dx in 0..1) s += base[(y + dy) % n * n + (x + dx) % n]
            fine[i] * 0.4f + s / 4f * 1.2f
        }
        val order = (0 until n * n).sortedBy { mix[it] }
        val out = FloatArray(n * n)
        for ((rank, i) in order.withIndex()) out[i] = rank / (n * n - 1f)
        return out
    }

    private val multiply = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY) }

    private fun grainPaint(grainW: Float, over: Boolean = false): Paint {
        val s = grainW / GRAIN_W
        val lv = if (s >= 1f) 0 else floor(ln(1f / s) / ln(2f)).toInt().coerceIn(0, grain.size - 1)
        val bmp = grain[lv]
        return Paint(Paint.FILTER_BITMAP_FLAG).apply {
            shader = BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
                val k = s * GRAIN / bmp.width
                setLocalMatrix(Matrix().apply { setScale(k, k) })
            }
            if (!over) xfermode = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)
        }
    }
}
