package com.hamishnotes.app

import android.graphics.Path as APath
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** يستقبل أجزاء شكل الخط: دوائر وأشكال رباعية محدبة، كلها بنفس الاتجاه (مع عقارب الساعة على الشاشة). */
internal interface OutlineSink {
    fun circle(x: Float, y: Float, r: Float)
    fun quad(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float, x4: Float, y4: Float)
}

/** يضيف الأجزاء إلى مسار Android واحد يُملأ مرة واحدة بقاعدة nonzero (فيصير اتحادها شكلاً واحدًا). */
internal class PathSink(val path: APath = APath()) : OutlineSink {
    override fun circle(x: Float, y: Float, r: Float) {
        // أربعة أقواس بالترتيب: يمين ← أسفل ← يسار ← أعلى (مع عقارب الساعة على الشاشة)
        val k = r * 0.5522848f
        path.moveTo(x + r, y)
        path.cubicTo(x + r, y + k, x + k, y + r, x, y + r)
        path.cubicTo(x - k, y + r, x - r, y + k, x - r, y)
        path.cubicTo(x - r, y - k, x - k, y - r, x, y - r)
        path.cubicTo(x + k, y - r, x + r, y - k, x + r, y)
        path.close()
    }

    override fun quad(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float, x4: Float, y4: Float) {
        // الاتجاه نفسه للجميع: وإلا ألغت قاعدة nonzero التداخل فظهرت ثقوب
        val area = (x1 * y2 - x2 * y1) + (x2 * y3 - x3 * y2) + (x3 * y4 - x4 * y3) + (x4 * y1 - x1 * y4)
        path.moveTo(x1, y1)
        if (area >= 0f) {
            path.lineTo(x2, y2); path.lineTo(x3, y3); path.lineTo(x4, y4)
        } else {
            path.lineTo(x4, y4); path.lineTo(x3, y3); path.lineTo(x2, y2)
        }
        path.close()
    }
}

/**
 * شكل خط قلم الحبر والفرشاة: شكل واحد مملوء بدل مقاطع منفصلة.
 *
 * - السماكة تُنعَّم وتُحدّ سرعة تغيّرها بالمسافة (لا قفزات ولا تموّج من اهتزاز الضغط).
 * - المسار منحنى Catmull-Rom (مركزي) عبر النقاط، مقسوم إلى خطوات قصيرة.
 * - كل خطوة = دائرة عند النقطة + الشكل المماس بين الدائرتين، والاتحاد يُملأ مرة واحدة،
 *   فالحافة متصلة ناعمة، والزوايا والحلقات تبقى كاملة بلا ثقوب.
 *
 * تراكمي: add() ثم flush() يُخرج الأجزاء التي لن تتغير بعد ذلك (للرسم الحي في صورة)،
 * و tail() يُخرج الجزء الأخير المؤقت. الرسم الكامل = flush ثم tail، فيطابق الحي المحفوظ تمامًا.
 *
 * الإحداثيات بالبكسل: نقطة الصفحة × scale.
 */
internal class PenOutline(private val scale: Float, private val width: Float, tool: Tool) {
    private val base = if (tool == Tool.BRUSH) 0.15f else 0.4f
    private val gain = if (tool == Tool.BRUSH) 1.5f else 1f

    private var xs = FloatArray(64)
    private var ys = FloatArray(64)
    private var rs = FloatArray(64)
    private var n = 0
    /** عدد المقاطع التي أُخرجت نهائيًا. */
    private var emitted = 0
    private var startDone = false

    val size: Int get() = n

    /** نصف السماكة بالبكسل لضغط p (نفس المعادلة القديمة). */
    fun radiusOf(p: Float): Float = width * scale * (base + gain * p) / 2f

    fun add(pt: Pt) = addPx(pt.x * scale, pt.y * scale, radiusOf(pt.p))

    fun addPx(x: Float, y: Float, rawR: Float) {
        if (n == 0) {
            push(x, y, max(rawR, MIN_R))
            return
        }
        val d = hypot(x - xs[n - 1], y - ys[n - 1])
        // نقاط متلاصقة: ضجيج لا يضيف شكلاً
        if (d < MIN_STEP) return
        val prev = rs[n - 1]
        var r = prev + (rawR - prev) * SMOOTH
        val lim = MAX_SLOPE * d
        r = r.coerceIn(prev - lim, prev + lim)
        push(x, y, max(r, MIN_R))
    }

    private fun push(x: Float, y: Float, r: Float) {
        if (n == xs.size) {
            xs = xs.copyOf(n * 2); ys = ys.copyOf(n * 2); rs = rs.copyOf(n * 2)
        }
        xs[n] = x; ys[n] = y; rs[n] = r
        n++
    }

    /** يُخرج الأجزاء النهائية الجديدة فقط. يُرجع true إن أخرج شيئًا. */
    fun flush(sink: OutlineSink): Boolean {
        var any = false
        if (!startDone && n >= 1) {
            sink.circle(xs[0], ys[0], rs[0])
            startDone = true
            any = true
        }
        // المقطع j نهائي حين توجد النقطة j+2 (يحتاجها المنحنى)
        while (emitted <= n - 3) {
            segment(emitted, sink)
            emitted++
            any = true
        }
        return any
    }

    /** الجزء الأخير (يتغير مع النقطة التالية): لا يغيّر الحالة. */
    fun tail(sink: OutlineSink) {
        if (n == 0) return
        if (!startDone) sink.circle(xs[0], ys[0], rs[0])
        for (j in emitted..n - 2) segment(j, sink)
    }

    /** الشكل كاملاً دفعة واحدة. */
    fun all(sink: OutlineSink) {
        flush(sink)
        tail(sink)
    }

    private fun segment(j: Int, sink: OutlineSink) {
        val i0 = max(j - 1, 0)
        val i3 = min(j + 2, n - 1)
        val p0x = xs[i0]; val p0y = ys[i0]
        val p1x = xs[j]; val p1y = ys[j]
        val p2x = xs[j + 1]; val p2y = ys[j + 1]
        val p3x = xs[i3]; val p3y = ys[i3]
        val r1 = rs[j]
        val r2 = rs[j + 1]

        // Catmull-Rom مركزي (لا التفافات ولا تجاوز عند تفاوت المسافات) بصيغة بيزييه
        val l1 = hypot(p1x - p0x, p1y - p0y)
        val l2 = hypot(p2x - p1x, p2y - p1y)
        val l3 = hypot(p3x - p2x, p3y - p2y)
        val d1 = sqrt(l1); val d2 = sqrt(l2); val d3 = sqrt(l3)
        val b1x: Float; val b1y: Float
        if (d1 < 1e-4f) {
            b1x = p1x + (p2x - p1x) / 3f; b1y = p1y + (p2y - p1y) / 3f
        } else {
            val den = 3f * d1 * (d1 + d2)
            val c = 2f * l1 + 3f * d1 * d2 + l2
            b1x = (l1 * p2x - l2 * p0x + c * p1x) / den
            b1y = (l1 * p2y - l2 * p0y + c * p1y) / den
        }
        val b2x: Float; val b2y: Float
        if (d3 < 1e-4f) {
            b2x = p2x - (p2x - p1x) / 3f; b2y = p2y - (p2y - p1y) / 3f
        } else {
            val den = 3f * d3 * (d3 + d2)
            val c = 2f * l3 + 3f * d3 * d2 + l2
            b2x = (l3 * p1x - l2 * p3x + c * p2x) / den
            b2y = (l3 * p1y - l2 * p3y + c * p2y) / den
        }

        val len = hypot(b1x - p1x, b1y - p1y) + hypot(b2x - b1x, b2y - b1y) + hypot(p2x - b2x, p2y - b2y)
        val step = (min(r1, r2) * 0.5f).coerceIn(0.75f, 3f)
        val m = ceil(len / step).toInt().coerceIn(1, 32)

        var ax = p1x; var ay = p1y; var ar = r1
        for (k in 1..m) {
            val t = k / m.toFloat()
            val u = 1f - t
            val w0 = u * u * u; val w1 = 3f * u * u * t; val w2 = 3f * u * t * t; val w3 = t * t * t
            val bx = w0 * p1x + w1 * b1x + w2 * b2x + w3 * p2x
            val by = w0 * p1y + w1 * b1y + w2 * b2y + w3 * p2y
            val br = r1 + (r2 - r1) * t
            hull(ax, ay, ar, bx, by, br, sink)
            sink.circle(bx, by, br)
            ax = bx; ay = by; ar = br
        }
    }

    /** الشكل المماس الخارجي بين دائرتين (يصل حافتيهما بخطين مستقيمين). */
    private fun hull(ax: Float, ay: Float, ar: Float, bx: Float, by: Float, br: Float, sink: OutlineSink) {
        val dx = bx - ax; val dy = by - ay
        val d = hypot(dx, dy)
        // إحدى الدائرتين داخل الأخرى: الدائرتان تكفيان
        if (d <= abs(ar - br) + 1e-3f) return
        val ux = dx / d; val uy = dy / d
        val nx = -uy; val ny = ux
        val s = (ar - br) / d
        val c = sqrt(max(0f, 1f - s * s))
        val lx = ux * s + nx * c; val ly = uy * s + ny * c
        val rx = ux * s - nx * c; val ry = uy * s - ny * c
        sink.quad(
            ax + lx * ar, ay + ly * ar,
            bx + lx * br, by + ly * br,
            bx + rx * br, by + ry * br,
            ax + rx * ar, ay + ry * ar
        )
    }

    companion object {
        /** أقل مسافة بين نقطتين بالبكسل. */
        const val MIN_STEP = 0.5f
        /** تنعيم السماكة (نسبة الاقتراب من الضغط الجديد في كل نقطة). */
        const val SMOOTH = 0.22f
        /** أقصى تغيّر لنصف السماكة لكل بكسل حركة. */
        const val MAX_SLOPE = 0.3f
        const val MIN_R = 0.35f

        /** مسار الخط كاملاً (extra نقطة تنبؤية اختيارية في آخره). */
        fun path(pts: List<Pt>, extra: Pt?, width: Float, scale: Float, tool: Tool): APath {
            val o = PenOutline(scale, width, tool)
            for (p in pts) o.add(p)
            if (extra != null) o.add(extra)
            val sink = PathSink()
            o.all(sink)
            return sink.path
        }
    }
}
