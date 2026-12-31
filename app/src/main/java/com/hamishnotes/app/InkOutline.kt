package com.hamishnotes.app

import android.graphics.Path as APath
import androidx.compose.ui.graphics.asComposePath
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * يستقبل أجزاء شكل الخط. كل جزء «مقطع متصل»: count عيّنة متتالية من buf بدءًا من العيّنة from،
 * كل عيّنة STRIDE قيم: x, y, نصف السماكة r، واتجاه المسار (tx, ty) كمتجه وحدة.
 */
internal interface OutlineSink {
    fun run(buf: FloatArray, from: Int, count: Int)
}

/**
 * يحوّل كل مقطع إلى محيط واحد: الحافة اليسرى ذهابًا، طرف دائري، الحافة اليمنى إيابًا، طرف دائري.
 * كل المحيطات بنفس الاتجاه، فالمسار المملوء بقاعدة nonzero = اتحادها.
 */
internal class PathSink(val path: APath = APath()) : OutlineSink {
    override fun run(buf: FloatArray, from: Int, count: Int) {
        val k = 0.5522848f
        val p = path
        // الحافة اليسرى (n = t مدار 90°)
        for (i in 0 until count) {
            val b = (from + i) * PenOutline.STRIDE
            val x = buf[b]; val y = buf[b + 1]; val r = buf[b + 2]
            val nx = -buf[b + 4]; val ny = buf[b + 3]
            if (i == 0) p.moveTo(x + nx * r, y + ny * r) else p.lineTo(x + nx * r, y + ny * r)
        }
        // طرف النهاية: نصف دائرة من n إلى t إلى -n
        run {
            val b = (from + count - 1) * PenOutline.STRIDE
            val x = buf[b]; val y = buf[b + 1]; val r = buf[b + 2]
            val tx = buf[b + 3]; val ty = buf[b + 4]
            val nx = -ty; val ny = tx
            p.cubicTo(x + r * (nx + k * tx), y + r * (ny + k * ty), x + r * (tx + k * nx), y + r * (ty + k * ny), x + r * tx, y + r * ty)
            p.cubicTo(x + r * (tx - k * nx), y + r * (ty - k * ny), x + r * (-nx + k * tx), y + r * (-ny + k * ty), x - r * nx, y - r * ny)
        }
        // الحافة اليمنى إيابًا
        for (i in count - 2 downTo 0) {
            val b = (from + i) * PenOutline.STRIDE
            val x = buf[b]; val y = buf[b + 1]; val r = buf[b + 2]
            val nx = -buf[b + 4]; val ny = buf[b + 3]
            p.lineTo(x - nx * r, y - ny * r)
        }
        // طرف البداية: نصف دائرة من -n إلى -t إلى n
        run {
            val b = from * PenOutline.STRIDE
            val x = buf[b]; val y = buf[b + 1]; val r = buf[b + 2]
            val tx = buf[b + 3]; val ty = buf[b + 4]
            val nx = -ty; val ny = tx
            p.cubicTo(x + r * (-nx - k * tx), y + r * (-ny - k * ty), x + r * (-tx - k * nx), y + r * (-ty - k * ny), x - r * tx, y - r * ty)
            p.cubicTo(x + r * (-tx + k * nx), y + r * (-ty + k * ny), x + r * (nx - k * tx), y + r * (ny - k * ty), x + r * nx, y + r * ny)
        }
        p.close()
    }
}

/**
 * شكل خط قلم الحبر والفرشاة: شكل مملوء بحافة متصلة بدل مقاطع منفصلة.
 *
 * - السماكة تُنعَّم وتُحدّ سرعة تغيّرها بالمسافة (لا قفزات ولا تموّج من اهتزاز الضغط).
 * - المسار منحنى Catmull-Rom (مركزي) عبر النقاط، تؤخذ منه عيّنات متقاربة مع اتجاهه الدقيق.
 * - العيّنات تُرسم كمحيط واحد (حافتان وطرفان دائريان)، ويُقسم المقطع فقط حيث تنطوي الحافة
 *   الداخلية على نفسها (منعطف حاد أو حلقة ضيقة)، فلا ثقوب ولا أجزاء متراكبة كثيرة تثقل الرسم.
 *
 * تراكمي: add() ثم flush() يُخرج ما لن يتغير بعد ذلك (للرسم الحي في صورة)، و tail() الجزء الأخير
 * المؤقت. الأجزاء المتتالية تشترك في عيّنة وطرفاها الدائريان متراكبان، فلا يظهر خط فاصل بينها.
 *
 * الإحداثيات بالبكسل: نقطة الصفحة × scale.
 */
internal class PenOutline(private val scale: Float, private val width: Float, tool: Tool) {
    /** انتشار الحبر (InkSpread.kt): كل نقطة تحمل وقت وصولها، وما لم يكتمل عرضه يبقى في الذيل. */
    var spread = false
    private val base = baseOf(tool)
    private val gain = gainOf(tool)

    // نقاط القلم المقبولة (بالبكسل) ونصف سماكتها بعد التنعيم
    private var xs = FloatArray(64)
    private var ys = FloatArray(64)
    private var rs = FloatArray(64)
    /** وقت وصول كل نقطة (انتشار الحبر). */
    private var bs = FloatArray(64)
    private var n = 0

    /** العيّنات النهائية. */
    private val smp = Samples()
    /** عدد مقاطع المنحنى التي أُخذت عيّناتها نهائيًا. */
    private var segDone = 0
    /** أول عيّنة لم تُخرج بعد (الجزء التالي يبدأ منها). */
    private var pieceFrom = 0
    private val tmp = Samples()

    val size: Int get() = n

    /** مسافة التنعيم بالبكسل: بحسب سماكة القلم، ولا تقل عن جزء من عرض الصفحة (فلا تتغير مع التكبير). */
    private val smoothLen = max(SMOOTH_WIDTHS * width * scale, SMOOTH_PAGE * scale)

    /** نصف السماكة بالبكسل لضغط p (نفس المعادلة القديمة). */
    fun radiusOf(p: Float): Float = width * scale * (base + gain * p) / 2f

    fun add(pt: Pt, born: Float = InkSpread.OLD) = addPx(pt.x * scale, pt.y * scale, radiusOf(pt.p), born)

    fun addPx(x: Float, y: Float, rawR: Float, born: Float = InkSpread.OLD) {
        if (n == 0) {
            push(x, y, max(rawR, MIN_R), born)
            return
        }
        val d = len2(x - xs[n - 1], y - ys[n - 1])
        if (d < MIN_STEP) return
        val prev = rs[n - 1]
        // تنعيم بالمسافة لا بعدد النقاط: بعض الأقلام ترسل الضغط على قفزات متباعدة، ونقاط القلم متقاربة
        // جدًا، فالتنعيم لكل نقطة كان يمتص القفزة في بكسلات قليلة فتظهر السماكة «درجات»
        val a = 1f - exp(-d / smoothLen)
        var r = prev + (rawR - prev) * a
        val lim = MAX_SLOPE * d
        r = r.coerceIn(prev - lim, prev + lim)
        // نقطة أقرب من نصف سماكة الخط: اهتزاز القلم (خاصة حين يتباطأ في آخر الخط) يقلب اتجاه المسار
        // بين نقطتين متلاصقتين فينقسم الخط وتظهر عُقد. لا تُعتمد، وتبقى «معلّقة» حتى تُرسم نهاية الخط في مكانها.
        if (d < MIN_STEP_R * prev) {
            if (!hasPend) pendB = InkSpread.follow(bs[n - 1], born, d, prev)
            hasPend = true; pendX = x; pendY = y; pendR = max(r, MIN_R)
            return
        }
        // القلم توقف (اكتمل عرض آخر الخط) ثم تحرك: العرض ينزل بالتدريج مع المسافة لا دفعة واحدة
        val b = InkSpread.follow(bs[n - 1], born, d, prev)
        hasPend = false
        push(x, y, max(r, MIN_R), b)
    }

    // آخر نقطة لم تُعتمد (قريبة جدًا من سابقتها): تُضاف مؤقتًا في الذيل فقط فلا يقصر الخط
    private var hasPend = false
    private var pendX = 0f
    private var pendY = 0f
    private var pendR = 0f
    private var pendB = 0f

    private inline fun <T> withPending(block: () -> T): T {
        if (!hasPend) return block()
        push(pendX, pendY, pendR, pendB)
        try { return block() } finally { n-- }
    }

    private fun push(x: Float, y: Float, r: Float, born: Float) {
        if (n == xs.size) {
            xs = xs.copyOf(n * 2); ys = ys.copyOf(n * 2); rs = rs.copyOf(n * 2); bs = bs.copyOf(n * 2)
        }
        xs[n] = x; ys[n] = y; rs[n] = r; bs[n] = born
        n++
    }

    /** هل في الخط ما لم يكتمل عرضه عند [now]؟ */
    fun growing(now: Float): Boolean {
        if (!spread || n == 0) return false
        if (hasPend && InkSpread.growing(pendB, now)) return true
        // المواقيت متزايدة تقريبًا: تكفي أواخر النقاط
        for (i in n - 1 downTo max(0, n - 4)) if (InkSpread.growing(bs[i], now)) return true
        return false
    }

    /** وقت وصول أحدث نقطة. */
    fun newest(): Float {
        var b = if (hasPend) pendB else InkSpread.OLD
        for (i in n - 1 downTo max(0, n - 4)) b = max(b, bs[i])
        return b
    }

    /** كل ما ثبت شكله ومكانه حتى الآن، مسارًا واحدًا (لخط رُفع عنه القلم وآخره ما زال ينتشر). */
    fun settled(sink: OutlineSink): Boolean {
        if (pieceFrom < 1) return false
        emit(smp, 0, pieceFrom, sink)
        return true
    }

    /** يُخرج الأجزاء النهائية الجديدة فقط (وعند الانتشار: ما اكتمل عرضه عند [now]). يُرجع true إن أخرج شيئًا. */
    fun flush(sink: OutlineSink, now: Float = 0f): Boolean {
        // المقطع j نهائي حين توجد النقطة j+2 (يحتاجها المنحنى)
        while (segDone <= n - 3) {
            sample(segDone, smp, start = smp.count == 0)
            segDone++
        }
        var last = smp.count - 1
        if (spread) {
            last = pieceFrom
            while (last + 1 < smp.count && !InkSpread.growing(smp.born[last + 1], now)) last++
        }
        if (last - pieceFrom < 1) return false
        emit(smp, pieceFrom, last, sink)
        pieceFrom = last
        return true
    }

    /** الجزء الأخير (يتغير مع النقطة التالية): لا يغيّر الحالة. */
    fun tail(sink: OutlineSink, now: Float = 0f) = withPending {
        if (n == 0) return@withPending
        tmp.count = 0
        if (smp.count > 0) tmp.copyFrom(smp, pieceFrom, smp.count - pieceFrom)
        if (n == 1) {
            tmp.add(xs[0], ys[0], rs[0], 1f, 0f, bs[0])
        } else {
            for (j in segDone..n - 2) sample(j, tmp, start = tmp.count == 0)
        }
        if (spread) for (i in 0 until tmp.count) tmp.buf[i * STRIDE + 2] *= InkSpread.growth(tmp.born[i], now)
        if (tmp.count > 0) emit(tmp, 0, tmp.count - 1, sink)
    }

    /** الشكل كاملاً دفعة واحدة. */
    fun all(sink: OutlineSink) {
        flush(sink)
        tail(sink)
    }

    /** كل العيّنات النهائية ثم المؤقتة (للاختبار). */
    internal fun allSamples(): FloatArray {
        while (segDone <= n - 3) {
            sample(segDone, smp, start = smp.count == 0)
            segDone++
        }
        val out = Samples()
        out.copyFrom(smp, 0, smp.count)
        withPending {
            if (n == 1) out.add(xs[0], ys[0], rs[0], 1f, 0f, bs[0])
            else for (j in segDone..n - 2) sample(j, out, start = out.count == 0)
        }
        return out.buf.copyOf(out.count * STRIDE)
    }

    /** يُخرج العيّنات from..to، مقسومة حيث تنطوي إحدى الحافتين. */
    private fun emit(s: Samples, from: Int, to: Int, sink: OutlineSink) {
        var start = from
        for (k in from + 1..to) {
            if (folds(s.buf, k - 1, k)) {
                sink.run(s.buf, start, k - start + 1)
                start = k
            }
        }
        sink.run(s.buf, start, to - start + 1)
    }

    /** هل تنطوي حافة المحيط بين العيّنتين a و b (منعطف حاد، أو حافة داخلية ترجع للخلف)؟ */
    private fun folds(b: FloatArray, a: Int, c: Int): Boolean {
        val i = a * STRIDE; val j = c * STRIDE
        val tax = b[i + 3]; val tay = b[i + 4]
        val tbx = b[j + 3]; val tby = b[j + 4]
        if (tax * tbx + tay * tby < 0.5f) return true
        var mx = tax + tbx; var my = tay + tby
        val ml = len2(mx, my)
        if (ml < 1e-4f) return true
        mx /= ml; my /= ml
        val dx = b[j] - b[i]; val dy = b[j + 1] - b[i + 1]
        val ds = len2(dx, dy)
        val ra = b[i + 2]; val rb = b[j + 2]
        if (abs(rb - ra) > 0.9f * ds) return true
        // تقدّم كل حافة على اتجاه المسار
        val nax = -tay; val nay = tax
        val nbx = -tby; val nby = tbx
        val left = (dx + nbx * rb - nax * ra) * mx + (dy + nby * rb - nay * ra) * my
        val right = (dx - nbx * rb + nax * ra) * mx + (dy - nby * rb + nay * ra) * my
        return left < 0.02f * ds || right < 0.02f * ds
    }

    /** يأخذ عيّنات المقطع j (من النقطة j إلى j+1) إلى out؛ start: أضف نقطة البداية أيضًا. */
    private fun sample(j: Int, out: Samples, start: Boolean) {
        val i0 = max(j - 1, 0)
        val i3 = min(j + 2, n - 1)
        val p0x = xs[i0]; val p0y = ys[i0]
        val p1x = xs[j]; val p1y = ys[j]
        val p2x = xs[j + 1]; val p2y = ys[j + 1]
        val p3x = xs[i3]; val p3y = ys[i3]
        val r1 = rs[j]
        val r2 = rs[j + 1]

        // Catmull-Rom مركزي (لا التفافات ولا تجاوز عند تفاوت المسافات) بصيغة بيزييه
        val l1 = len2(p1x - p0x, p1y - p0y)
        val l2 = len2(p2x - p1x, p2y - p1y)
        val l3 = len2(p3x - p2x, p3y - p2y)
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

        // عدد العيّنات: بقدر ما يلزم فقط (كل عيّنة كلفة رسم): خطوة بحسب السماكة، وانعطاف لا يتجاوز ~20°
        // لكل خطوة. أغلب مقاطع الكتابة عيّنة واحدة أو اثنتان (نقاط القلم متقاربة أصلاً).
        val len = len2(b1x - p1x, b1y - p1y) + len2(b2x - b1x, b2y - b1y) + len2(p2x - b2x, p2y - b2y)
        val step = (min(r1, r2) * 1.5f).coerceIn(2f, 8f)
        val turn = turnAngle(b1x - p1x, b1y - p1y, p2x - b2x, p2y - b2y)
        val m = max(ceil(len / step).toInt(), ceil(turn / 0.35f).toInt()).coerceIn(1, 16)

        // اتجاه احتياطي إن انعدمت المشتقة
        var fx = p2x - p1x; var fy = p2y - p1y
        val fl = len2(fx, fy)
        if (fl > 1e-6f) { fx /= fl; fy /= fl } else { fx = 1f; fy = 0f }

        for (k in (if (start) 0 else 1)..m) {
            val t = k / m.toFloat()
            val u = 1f - t
            val w0 = u * u * u; val w1 = 3f * u * u * t; val w2 = 3f * u * t * t; val w3 = t * t * t
            val x = w0 * p1x + w1 * b1x + w2 * b2x + w3 * p2x
            val y = w0 * p1y + w1 * b1y + w2 * b2y + w3 * p2y
            var tx = 3f * u * u * (b1x - p1x) + 6f * u * t * (b2x - b1x) + 3f * t * t * (p2x - b2x)
            var ty = 3f * u * u * (b1y - p1y) + 6f * u * t * (b2y - b1y) + 3f * t * t * (p2y - b2y)
            val tl = len2(tx, ty)
            if (tl > 1e-5f) { tx /= tl; ty /= tl } else { tx = fx; ty = fy }
            out.add(x, y, r1 + (r2 - r1) * t, tx, ty, bs[j] + (bs[j + 1] - bs[j]) * t)
        }
    }

    private fun turnAngle(ax: Float, ay: Float, bx: Float, by: Float): Float {
        val la = len2(ax, ay); val lb = len2(bx, by)
        if (la < 1e-6f || lb < 1e-6f) return 0f
        return acos(((ax * bx + ay * by) / (la * lb)).coerceIn(-1f, 1f))
    }

    /** مصفوفة عيّنات قابلة للنمو. */
    internal class Samples {
        var buf = FloatArray(STRIDE * 128)
        var born = FloatArray(128)
        var count = 0

        fun add(x: Float, y: Float, r: Float, tx: Float, ty: Float, b0: Float) {
            ensure(count + 1)
            val b = count * STRIDE
            buf[b] = x; buf[b + 1] = y; buf[b + 2] = r; buf[b + 3] = tx; buf[b + 4] = ty
            born[count] = b0
            count++
        }

        fun copyFrom(o: Samples, from: Int, cnt: Int) {
            if (cnt <= 0) return
            ensure(count + cnt)
            System.arraycopy(o.born, from, born, count, cnt)
            System.arraycopy(o.buf, from * STRIDE, buf, count * STRIDE, cnt * STRIDE)
            count += cnt
        }

        private fun ensure(c: Int) {
            if (c * STRIDE > buf.size) buf = buf.copyOf(max(c * STRIDE, buf.size * 2))
            if (c > born.size) born = born.copyOf(max(c, born.size * 2))
        }
    }

    companion object {
        const val STRIDE = 5
        /** أقل مسافة بين نقطتين بالبكسل... */
        const val MIN_STEP = 0.5f
        /** ...وبنسبة إلى نصف سماكة الخط. */
        const val MIN_STEP_R = 0.5f
        /** مسافة تنعيم السماكة: بعدد مرات سماكة القلم... */
        const val SMOOTH_WIDTHS = 1f
        /** ...وبحد أدنى نسبةً إلى عرض الصفحة. */
        const val SMOOTH_PAGE = 0.01f
        /** أقصى تغيّر لنصف السماكة لكل بكسل حركة. */
        const val MAX_SLOPE = 0.2f
        const val MIN_R = 0.35f

        private fun baseOf(tool: Tool) = if (tool == Tool.BRUSH) 0.15f else 0.4f
        private fun gainOf(tool: Tool) = if (tool == Tool.BRUSH) 1.5f else 1f

        /** نصف سماكة الخط لضغط p نسبةً لعرض الصفحة. */
        fun halfOf(width: Float, tool: Tool, p: Float) = width * (baseOf(tool) + gainOf(tool) * p) / 2f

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

/** طول المتجه (أسرع كثيرًا من hypot التي تتجنب الفيض بثمن كبير، ولا حاجة لذلك هنا). */
@Suppress("NOTHING_TO_INLINE")
private inline fun len2(x: Float, y: Float): Float = sqrt(x * x + y * y)

/**
 * مسارات الخطوط المحفوظة، لا تُبنى من جديد في كل إطار (نافذة الكتابة المكبّرة، والخطوط بانتظار
 * صورة الصفحة، والتحديد). المفتاح هو الخط نفسه (ثابت لا يتغير) والمقياس. في الخيط الرئيسي فقط.
 */
internal object PenPathCache {
    private class Key(val ink: Ink, val scale: Float) {
        override fun equals(other: Any?): Boolean = other is Key && other.ink === ink && other.scale == scale
        override fun hashCode(): Int = System.identityHashCode(ink) * 31 + scale.hashCode()
    }

    private val map = object : LinkedHashMap<Key, androidx.compose.ui.graphics.Path>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, androidx.compose.ui.graphics.Path>?): Boolean = size > 600
    }

    fun get(ink: Ink, scale: Float): androidx.compose.ui.graphics.Path {
        fun build() = PenOutline.path(ink.pts, null, ink.width, scale, ink.tool).asComposePath()
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) return build()
        return map.getOrPut(Key(ink, scale)) { build() }
    }
}
