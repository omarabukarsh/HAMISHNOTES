package com.hamishnotes.app

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfInt
import org.opencv.core.MatOfPoint
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** طرفا سهم بالبكسل، وهل عند كل طرف رأس. */
internal class ArrowSeg(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val head1: Boolean, val head2: Boolean)

/**
 * كشف الأسهم المرسومة (مستقيمة أو منحنية) بـ OpenCV: تُمسح الكلمات والمربعات حولها، ثم يُتتبَّع كل خط باقٍ
 * من طرف إلى طرف، والطرف الأكثر سماكة هو الرأس. ما فيه شك يُترك دون ربط.
 */
internal object RichArrows {
    /** حبر الصفحة أبيض على أسود. */
    fun ink(gray: Mat, contrast: Double = 18.0): Mat {
        val out = Mat()
        Imgproc.adaptiveThreshold(gray, out, 255.0, Imgproc.ADAPTIVE_THRESH_MEAN_C, Imgproc.THRESH_BINARY_INV, 51, contrast)
        return out
    }

    /** المربعات (وأي شكل مغلق محدّب) المحيطة بنص. */
    fun boxes(ink: Mat, lines: List<Bx>, h: Float): List<Pair<MatOfPoint, Bx>> {
        val cs = ArrayList<MatOfPoint>()
        val hier = Mat()
        Imgproc.findContours(ink, cs, hier, Imgproc.RETR_CCOMP, Imgproc.CHAIN_APPROX_SIMPLE)
        val out = ArrayList<Pair<MatOfPoint, Bx>>()
        for ((i, c) in cs.withIndex()) {
            if (hier.get(0, i)[3] < 0) continue // ثقب داخل خط، لا الشكل نفسه
            val r = Imgproc.boundingRect(c)
            if (r.height < 1.1f * h || r.width < 1.5f * h || r.width > ink.cols() * 0.9f || r.height > ink.rows() * 0.85f) continue
            val bx = Bx(r.x.toFloat(), r.y.toFloat(), (r.x + r.width).toFloat(), (r.y + r.height).toFloat())
            if (lines.none { bx.has(it.cx, it.cy) }) continue
            val hull = MatOfInt()
            Imgproc.convexHull(c, hull)
            val pts = c.toArray()
            val area = Imgproc.contourArea(MatOfPoint(*hull.toArray().map { pts[it] }.toTypedArray()))
            if (area <= 0 || Imgproc.contourArea(c) / area < 0.85) continue
            out.add(c to bx)
        }
        return out
    }

    /**
     * @param words مستطيلات الكلمات (تُمسح)
     * @param skip مناطق لا أسهم فيها (جداول ومعادلات)
     */
    fun find(ink: Mat, words: List<Bx>, boxes: List<Pair<MatOfPoint, Bx>>, skip: List<Bx>, h: Float): List<ArrowSeg> {
        val m = ink.clone()
        val zero = Scalar(0.0)
        for (w in words) {
            // هامش صغير: السهم قد يبدأ ملاصقًا للكلمة
            Imgproc.rectangle(m, Point(w.l.toDouble(), w.t.toDouble()), Point(w.r.toDouble(), w.b.toDouble()), zero, -1)
        }
        for (s in skip) Imgproc.rectangle(m, Point(s.l.toDouble(), s.t.toDouble()), Point(s.r.toDouble(), s.b.toDouble()), zero, -1)
        val thick = max(5, (h * 0.3f).toInt())
        for ((c, _) in boxes) Imgproc.drawContours(m, listOf(c), 0, zero, thick)

        val lab = Mat()
        val st = Mat()
        val ce = Mat()
        val n = Imgproc.connectedComponentsWithStats(m, lab, st, ce, 8, CvType.CV_32S)
        val out = ArrayList<ArrowSeg>()
        for (i in 1 until n) {
            val x = st.get(i, Imgproc.CC_STAT_LEFT)[0].toInt()
            val y = st.get(i, Imgproc.CC_STAT_TOP)[0].toInt()
            val w = st.get(i, Imgproc.CC_STAT_WIDTH)[0].toInt()
            val hh = st.get(i, Imgproc.CC_STAT_HEIGHT)[0].toInt()
            val area = st.get(i, Imgproc.CC_STAT_AREA)[0].toInt()
            if (max(w, hh) < 0.7f * h || area < 0.02f * h * h) continue
            // صورة أو تظليل: مساحة ممتلئة كبيرة ليست خطًا
            if (area > 0.5f * w * hh && min(w, hh) > 0.6f * h) continue
            if (w > ink.cols() * 0.95f && hh < h * 0.3f) continue
            val sub = Mat()
            Core.compare(lab.submat(y, y + hh, x, x + w), Scalar(i.toDouble()), sub, Core.CMP_EQ)
            val px = ByteArray(w * hh)
            sub.get(0, 0, px)
            sub.release()
            component(px, w, hh, area, h)?.let { l -> out += l.map { a -> ArrowSeg(a.x1 + x, a.y1 + y, a.x2 + x, a.y2 + y, a.head1, a.head2) } }
        }
        listOf(m, lab, st, ce).forEach { it.release() }
        return out
    }

    /** مجموعات المربعات التي تصل بينها خطوط مرسومة (مخطط شجري بلا رؤوس أسهم مثلًا): فهارس [boxes]. */
    fun joined(ink: Mat, words: List<Bx>, boxes: List<Pair<MatOfPoint, Bx>>, h: Float): List<Set<Int>> {
        if (boxes.size < 3) return emptyList()
        val m = ink.clone()
        for (w in words) Imgproc.rectangle(m, Point(w.l.toDouble(), w.t.toDouble()), Point(w.r.toDouble(), w.b.toDouble()), Scalar(0.0), -1)
        for ((c, _) in boxes) Imgproc.drawContours(m, listOf(c), 0, Scalar(0.0), max(5, (h * 0.3f).toInt()))
        val lab = Mat()
        val st = Mat()
        val ce = Mat()
        val n = Imgproc.connectedComponentsWithStats(m, lab, st, ce, 8, CvType.CV_32S)
        val groups = ArrayList<MutableSet<Int>>()
        for (i in 1 until n) {
            val l = st.get(i, Imgproc.CC_STAT_LEFT)[0].toFloat()
            val t = st.get(i, Imgproc.CC_STAT_TOP)[0].toFloat()
            val r = l + st.get(i, Imgproc.CC_STAT_WIDTH)[0].toFloat()
            val b = t + st.get(i, Imgproc.CC_STAT_HEIGHT)[0].toFloat()
            if (max(r - l, b - t) < 0.4f * h || st.get(i, Imgproc.CC_STAT_AREA)[0] > 0.5 * (r - l) * (b - t) && min(r - l, b - t) > 0.6f * h) continue
            // الخط نفسه يلامس المربع، لا مستطيله المحيط وحده
            val touch = boxes.indices.filter { k ->
                val g = boxes[k].second.grow(0.45f * h)
                val x0 = max(l, g.l).toInt()
                val y0 = max(t, g.t).toInt()
                val x1 = min(r, g.r).toInt()
                val y1 = min(b, g.b).toInt()
                if (x1 <= x0 || y1 <= y0) return@filter false
                val px = IntArray((x1 - x0) * (y1 - y0))
                lab.submat(y0, y1, x0, x1).clone().get(0, 0, px)
                px.any { it == i }
            }.toMutableSet()
            if (touch.size < 2) continue
            val near = groups.filter { g -> g.any { it in touch } }
            groups.removeAll(near)
            near.forEach { touch += it }
            groups.add(touch)
        }
        listOf(m, lab, st, ce).forEach { it.release() }
        return groups
    }

    /**
     * أسهم رأسية ملاصقة لكلمة أو مارة فوقها (↑PH)، فتُمسح مع السطر في [find]: خط أطول من أي حرف في السطر،
     * وعند أحد طرفيه وحده ضلعان متماثلان. تُضاف إلى [known] ويُحذف منها ما كان جزءًا منها.
     */
    fun upright(ink: Mat, known: List<ArrowSeg>, lines: List<Bx>, skip: List<Bx>, h: Float): List<ArrowSeg> {
        val bars = Mat()
        Imgproc.morphologyEx(ink, bars, Imgproc.MORPH_OPEN, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(1.0, 1.3 * h)))
        val lab = Mat()
        val st = Mat()
        val ce = Mat()
        val n = Imgproc.connectedComponentsWithStats(bars, lab, st, ce, 8, CvType.CV_32S)
        val px = ByteArray(ink.rows() * ink.cols())
        ink.get(0, 0, px)
        fun on(x: Int, y: Int) = x >= 0 && y >= 0 && x < ink.cols() && y < ink.rows() && px[y * ink.cols() + x].toInt() != 0
        val out = known.toMutableList()
        for (i in 1 until n) {
            val l = st.get(i, Imgproc.CC_STAT_LEFT)[0].toInt()
            val t = st.get(i, Imgproc.CC_STAT_TOP)[0].toInt()
            val w = st.get(i, Imgproc.CC_STAT_WIDTH)[0].toInt()
            val hh = st.get(i, Imgproc.CC_STAT_HEIGHT)[0].toInt()
            val x = l + (w - 1) / 2f
            if (w > 0.45f * h || hh > 3f * h || hh < 3 * w || skip.any { it.has(x, t + hh / 2f) }) continue
            // حرف في عنوان كبير: الخط كله داخل سطره
            if (lines.any { x > it.l - 0.2f * h && x < it.r + 0.2f * h && t > it.t - 0.3f * it.h && t + hh < it.b + 0.3f * it.h }) continue
            // فراغ بين حروف فاتحة على خلفية داكنة: حوله حبر من كل جهة
            fun beside(q: Float) = (t until t + hh).count { y -> on(q.toInt(), y) } > 0.5f * hh
            if (listOf(0.15f, 0.25f, 0.4f).any { k -> beside(l - k * h) || beside(l + w + k * h) }) continue
            /** أفضل تطابق مع ضلعين يخرجان من الطرف: نسبة ما عليهما حبر في الأضعف منهما. */
            fun arms(top: Boolean): Pair<Float, Int> {
                // محور الخط وسماكته من جهة الذيل: عند الرأس قد يلتصق به حرف
                val side = (if (top) t + hh * 3 / 4 until t + hh else t until t + hh / 4).map { y -> (l until l + w).filter { on(it, y) } }.filter { it.isNotEmpty() }
                if (side.isEmpty()) return 0f to 0
                val x = side.map { (it.first() + it.last()) / 2f }.sorted()[side.size / 2]
                val w = side.map { it.last() - it.first() + 1 }.sorted()[side.size / 2]
                var best = 0f
                var at = 0
                // الطرف قد يمر فوق حرف في السطر المجاور فيبدو الخط أطول من السهم
                for (tip in -3..(if (hh > 1.7f * h) (0.4f * hh).toInt() else 3)) for (slope in listOf(0.4f, 0.55f, 0.7f, 0.85f, 1f)) {
                    val y0 = if (top) t + tip else t + hh - 1 - tip
                    // الضلع يبرز عن الخط بخُمس ارتفاع السطر على الأقل
                    val reach = (w / 2f + 0.18f * h) / slope
                    if (reach > 0.6f * hh) continue
                    val m = reach.toInt()
                    var a = 0
                    var b = 0
                    for (d in 1..m) {
                        val y = if (top) y0 + d else y0 - d
                        if (on((x - slope * d).toInt(), y)) a++
                        if (on((x + slope * d + 0.5f).toInt(), y)) b++
                    }
                    val v = min(a, b) / m.toFloat()
                    if (v <= best) continue
                    // خط أفقي يعبر الطرف (تفرّع مخطط أو حرف T) يمتد أبعد من الضلعين في الجهتين
                    val far = slope * m + 0.15f * h
                    val rows = 0..m / 2
                    val blank = max(rows.count { d -> !on((x - far).toInt(), if (top) y0 + d else y0 - d) }, rows.count { d -> !on((x + far).toInt(), if (top) y0 + d else y0 - d) })
                    if (blank < 0.6f * (m / 2 + 1)) continue
                    best = v
                    at = max(0, tip)
                }
                return best to at
            }
            val (up, upAt) = arms(true)
            val (down, downAt) = arms(false)
            if (max(up, down) < 0.9f || min(up, down) > 0.8f) continue
            val same = out.filter { a ->
                val cx = (a.x1 + a.x2) / 2
                val cy = (a.y1 + a.y2) / 2
                abs(cx - x) < 0.6f * h && cy > t - 0.3f * h && cy < t + hh + 0.3f * h && abs(a.x1 - a.x2) < h
            }
            // ضلع رأس سهم مائل كبير، لا سهم وحده
            val bar = Bx(l.toFloat(), t.toFloat(), (l + w).toFloat(), (t + hh).toFloat())
            if (out.any { it !in same && abs(it.y1 - it.y2) > 0.4f * abs(it.x1 - it.x2) && min(bar.dist(it.x1, it.y1), bar.dist(it.x2, it.y2)) < 0.6f * h }) continue
            if (same.any { abs(it.y1 - it.y2) > 0.8f * hh }) continue
            out.removeAll(same)
            out.add(ArrowSeg(x, (t + if (up > down) upAt else 0).toFloat(), x, (t + hh - 1 - if (down > up) downAt else 0).toFloat(), up > down, down > up))
        }
        listOf(bars, lab, st, ce).forEach { it.release() }
        return out
    }

    private fun geodesic(px: ByteArray, w: Int, h: Int, start: Int): IntArray {
        // مسافة 5 للجار المباشر و 7 للقطري (تقريب للمسافة الحقيقية ×5)
        val d = IntArray(px.size) { Int.MAX_VALUE }
        val buckets = Array(8) { ArrayDeque<Int>() }
        d[start] = 0
        buckets[0].add(start)
        var cur = 0
        var empty = 0
        while (empty < 8) {
            val q = buckets[cur and 7]
            if (q.isEmpty()) {
                empty++
                cur++
                continue
            }
            empty = 0
            val p = q.removeFirst()
            if (d[p] != cur) continue
            val x = p % w
            val y = p / w
            for (dy in -1..1) for (dx in -1..1) {
                if (dx == 0 && dy == 0) continue
                val nx = x + dx
                val ny = y + dy
                if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue
                val q2 = ny * w + nx
                if (px[q2].toInt() == 0) continue
                val nd = cur + if (dx == 0 || dy == 0) 5 else 7
                if (nd < d[q2]) {
                    d[q2] = nd
                    buckets[nd and 7].add(q2)
                }
            }
        }
        return d
    }

    /**
     * سهم مستقيم برأس ممتلئ، أو مفرّغ بإطار (يُملأ داخله أولًا): عرض ثابت من الذيل، ثم رأس أعرض ينتهي بطرف مدبب.
     * null إن لم يكن الشكل كذلك تمامًا.
     */
    private fun solid(px: ByteArray, w: Int, h: Int, th: Float): ArrowSeg? {
        val outside = BooleanArray(px.size)
        val q = IntArray(px.size)
        var from = 0
        var to = 0
        fun add(i: Int) { if (!outside[i] && px[i].toInt() == 0) { outside[i] = true; q[to++] = i } }
        for (x in 0 until w) { add(x); add((h - 1) * w + x) }
        for (y in 0 until h) { add(y * w); add(y * w + w - 1) }
        while (from < to) {
            val i = q[from++]
            val x = i % w
            if (x > 0) add(i - 1)
            if (x < w - 1) add(i + 1)
            if (i >= w) add(i - w)
            if (i < px.size - w) add(i + w)
        }
        // أكبر من أطول سهم بأعرض رأس (شبكة جدول مثلًا): لا داعي لفحصه نقطة نقطة
        if (px.size - to > 1.6 * th * (hypot(w.toFloat(), h.toFloat()) + 2)) return null
        val pts = px.indices.filter { !outside[it] }
        val mx = pts.sumOf { it % w }.toDouble() / pts.size
        val my = pts.sumOf { it / w }.toDouble() / pts.size
        var xx = 0.0
        var yy = 0.0
        var xy = 0.0
        for (i in pts) {
            val dx = i % w - mx
            val dy = i / w - my
            xx += dx * dx; yy += dy * dy; xy += dx * dy
        }
        val ang = 0.5 * kotlin.math.atan2(2 * xy, xx - yy)
        val ux = kotlin.math.cos(ang)
        val uy = kotlin.math.sin(ang)
        val along = pts.map { (it % w - mx) * ux + (it / w - my) * uy }
        val lo = along.min()
        val n = (along.max() - lo).toInt() + 1
        if (n < max(0.7f * th, 12f)) return null
        val a = DoubleArray(n) { Double.MAX_VALUE }
        val b = DoubleArray(n) { -Double.MAX_VALUE }
        for ((k, i) in pts.withIndex()) {
            val s = (along[k] - lo).toInt().coerceIn(0, n - 1)
            val c = -(i % w - mx) * uy + (i / w - my) * ux
            a[s] = min(a[s], c)
            b[s] = max(b[s], c)
        }
        val wide = DoubleArray(n) { if (a[it] > b[it]) 0.0 else b[it] - a[it] + 1 }
        if (pts.size < 0.85 * wide.sum()) return null
        val top = wide.indices.maxByOrNull { wide[it] }!!
        val wm = wide[top]
        val atEnd = top > n / 2
        fun v(fromTail: Int) = if (atEnd) wide[fromTail] else wide[n - 1 - fromTail]
        val shaft = (2 until (n * 0.45).toInt()).map { v(it) }
        if (shaft.size < 3) return null
        val w0 = shaft.sorted()[shaft.size / 2]
        val headAt = if (atEnd) top else n - 1 - top
        return if (w0 > 0.75 * th || wm < 1.7 * w0 || wm > 1.6 * th || n < 1.7 * wm || shaft.any { it > 1.35 * w0 || it < 0.6 * w0 } ||
            headAt < n * 0.55 || headAt > n - 1 - 0.2 * wm || v(n - 2) > 0.6 * wm || abs((a[top] + b[top]) / 2) > 0.2 * wm
        ) null else {
            fun at(s: Double) = (mx + s * ux).toFloat() to (my + s * uy).toFloat()
            val (x1, y1) = at(lo)
            val (x2, y2) = at(lo + n - 1)
            ArrowSeg(x1, y1, x2, y2, !atEnd, atEnd)
        }
    }

    /** دائرة أو إطار مغلق: ما يحيط به فراغ كبير ليس سهمًا، وكل نقطة فيه يمر بها الخط من جهتين فتبدو رأسًا. */
    private fun ring(px: ByteArray, w: Int, h: Int): Boolean {
        val out = BooleanArray(px.size)
        val todo = ArrayDeque<Int>()
        fun add(i: Int) {
            if (!out[i] && px[i].toInt() == 0) {
                out[i] = true
                todo.add(i)
            }
        }
        for (x in 0 until w) { add(x); add((h - 1) * w + x) }
        for (y in 0 until h) { add(y * w); add(y * w + w - 1) }
        while (todo.isNotEmpty()) {
            val i = todo.removeLast()
            if (i % w > 0) add(i - 1)
            if (i % w < w - 1) add(i + 1)
            if (i >= w) add(i - w)
            if (i < w * (h - 1)) add(i + w)
        }
        return px.indices.count { px[it].toInt() == 0 && !out[it] } > 0.4f * w * h
    }

    private fun component(px: ByteArray, w: Int, h: Int, area: Int, th: Float): List<ArrowSeg>? {
        val first = px.indices.firstOrNull { px[it].toInt() != 0 } ?: return null
        solid(px, w, h, th)?.let { return listOf(it) }
        fun far(d: IntArray): Int {
            var best = first
            for (i in d.indices) if (d[i] != Int.MAX_VALUE && d[i] > d[best]) best = i
            return best
        }
        val d0 = geodesic(px, w, h, first)
        val a = far(d0)
        val da = geodesic(px, w, h, a)
        val b = far(da)
        val db = geodesic(px, w, h, b)
        val len = da[b] / 5f
        if (len < 0.8f * th) return null
        // سماكة الخط = ضعف المساحة ÷ المحيط (تصلح للخط المستقيم والمنحني والمتقاطع)
        var edge = 0
        for (i in px.indices) if (px[i].toInt() != 0) {
            val x = i % w
            val y = i / w
            if (x == 0 || y == 0 || x == w - 1 || y == h - 1 || px[i - 1].toInt() == 0 || px[i + 1].toInt() == 0 || px[i - w].toInt() == 0 || px[i + w].toInt() == 0) edge++
        }
        val sw = max(2f, 2f * area / max(1, edge))
        if (sw > 0.45f * th || len < 6f * sw) return null

        // أطراف الشكل: أبعد نقاط محليًا عن a أو b
        val rad = min(max(4.5f * sw, 0.4f * th), 0.45f * len)
        val tips = ArrayList<Int>()
        tips.add(a)
        tips.add(b)
        fun near(p: Int, q: Int) = hypot((p % w - q % w).toFloat(), (p / w - q / w).toFloat())
        for (d in listOf(da, db)) {
            val order = px.indices.filter { px[it].toInt() != 0 }.sortedByDescending { d[it] }
            for (p in order) {
                if (tips.any { near(p, it) < 1.6f * rad }) continue
                val x = p % w
                val y = p / w
                var peak = true
                val rr = max(2, (rad * 0.6f).toInt())
                loop@ for (yy in max(0, y - rr)..min(h - 1, y + rr)) for (xx in max(0, x - rr)..min(w - 1, x + rr)) {
                    val q = yy * w + xx
                    if (px[q].toInt() != 0 && d[q] > d[p]) {
                        peak = false
                        break@loop
                    }
                }
                if (peak) tips.add(p)
                if (tips.size > 6) return null
            }
        }
        /** كتلة الحبر حول الطرف مقارنةً بخط عادي. */
        fun mass(p: Int): Float {
            val x = p % w
            val y = p / w
            val r = rad.toInt()
            var c = 0
            for (yy in max(0, y - r)..min(h - 1, y + r)) for (xx in max(0, x - r)..min(w - 1, x + r)) {
                if (px[yy * w + xx].toInt() != 0 && hypot((xx - x).toFloat(), (yy - y).toFloat()) <= rad) c++
            }
            return c.toFloat()
        }
        val line = rad * sw
        val ms = tips.map { mass(it) / line }
        // خط مرقّم أو متقطع يُهمل هنا
        fun head(i: Int) = ms[i] >= 1.45f
        fun seg(i: Int, j: Int) = ArrowSeg((tips[i] % w).toFloat(), (tips[i] / w).toFloat(), (tips[j] % w).toFloat(), (tips[j] / w).toFloat(), head(i), head(j))
        // أيهما الرأس حين يتقارب الطرفان: الأوضح فقط
        fun decide(i: Int, j: Int): ArrowSeg? {
            val s = seg(i, j)
            return when {
                !s.head1 && !s.head2 -> null
                s.head1 && s.head2 && max(ms[i], ms[j]) > 1.6f * min(ms[i], ms[j]) -> ArrowSeg(s.x1, s.y1, s.x2, s.y2, ms[i] > ms[j], ms[j] > ms[i])
                else -> s
            }
        }
        if (tips.size == 2) return if (ring(px, w, h)) null else decide(0, 1)?.let { listOf(it) }

        // أكثر من طرفين: خطوط متقاطعة. يُقبل كل زوج يصل بينهما خط مستقيم من الحبر
        fun straight(i: Int, j: Int): Boolean {
            val x1 = tips[i] % w
            val y1 = tips[i] / w
            val x2 = tips[j] % w
            val y2 = tips[j] / w
            val n = max(abs(x2 - x1), abs(y2 - y1))
            if (n < th) return false
            var ok = 0
            for (k in 0..n) {
                val x = x1 + (x2 - x1) * k / n
                val y = y1 + (y2 - y1) * k / n
                val s = max(3, (sw * 1.6f).toInt())
                var hit = false
                for (yy in max(0, y - s)..min(h - 1, y + s)) for (xx in max(0, x - s)..min(w - 1, x + s)) if (px[yy * w + xx].toInt() != 0) hit = true
                if (hit) ok++
            }
            return ok >= 0.93f * (n + 1)
        }
        val pairs = ArrayList<Pair<Int, Int>>()
        for (i in tips.indices) for (j in i + 1 until tips.size) if (straight(i, j)) pairs.add(i to j)
        val count = IntArray(tips.size)
        pairs.forEach { count[it.first]++; count[it.second]++ }
        if (tips.size % 2 == 0 && count.all { it == 1 }) return pairs.mapNotNull { (i, j) -> decide(i, j) }
        // ذيل واحد يتفرع إلى رأسين أو أكثر
        // طرف خط سميك له كتلة رأس لكنه مقطوع لا مدبب
        fun blunt(i: Int): Boolean {
            val x = tips[i] % w
            val y = tips[i] / w
            val r = rad.toInt()
            val near = ArrayList<Pair<Int, Int>>()
            for (yy in max(0, y - r)..min(h - 1, y + r)) for (xx in max(0, x - r)..min(w - 1, x + r))
                if (px[yy * w + xx].toInt() != 0 && hypot((xx - x).toFloat(), (yy - y).toFloat()) <= rad) near.add(xx - x to yy - y)
            val mx = near.sumOf { it.first }.toDouble() / near.size
            val my = near.sumOf { it.second }.toDouble() / near.size
            val ang = 0.5 * kotlin.math.atan2(
                2 * near.sumOf { (it.first - mx) * (it.second - my) },
                near.sumOf { (it.first - mx) * (it.first - mx) } - near.sumOf { (it.second - my) * (it.second - my) }
            )
            // المحور من الطرف إلى الداخل
            val sign = if (mx * kotlin.math.cos(ang) + my * kotlin.math.sin(ang) < 0) -1 else 1
            val ux = sign * kotlin.math.cos(ang)
            val uy = sign * kotlin.math.sin(ang)
            val ps = near.map { (it.first * ux + it.second * uy) to (it.second * ux - it.first * uy) }
            val lo = ps.minOf { it.first }
            fun span(from: Double, to: Double): Double =
                ps.filter { it.first - lo in from..to }.let { v -> if (v.isEmpty()) 0.0 else v.maxOf { it.second } - v.minOf { it.second } + 1 }
            return span(0.0, 0.2 * rad) > 0.8 * span(0.2 * rad, rad.toDouble())
        }
        val tails = tips.indices.filter { !head(it) || blunt(it) }
        if (tails.size == 1) return tips.indices.filter { it != tails[0] }.mapNotNull { decide(tails[0], it) }
        // خط يصب في وسط سهم: يبقى السهم المستقيم نفسه
        val heads = tips.indices.filter { it !in tails }
        if (heads.size == 1) return tails.filter { straight(it, heads[0]) }.takeIf { it.size == 1 }?.map { t ->
            seg(t, heads[0]).let { ArrowSeg(it.x1, it.y1, it.x2, it.y2, false, true) }
        }
        return null
    }
}
