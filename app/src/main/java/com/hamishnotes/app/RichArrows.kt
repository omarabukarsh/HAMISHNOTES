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

    private fun component(px: ByteArray, w: Int, h: Int, area: Int, th: Float): List<ArrowSeg>? {
        val first = px.indices.firstOrNull { px[it].toInt() != 0 } ?: return null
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
        if (tips.size == 2) return decide(0, 1)?.let { listOf(it) }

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
        val tails = tips.indices.filter { !head(it) }
        if (tails.size == 1) return tips.indices.filter { it != tails[0] }.mapNotNull { decide(tails[0], it) }
        return null
    }
}
