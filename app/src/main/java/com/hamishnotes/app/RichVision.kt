package com.hamishnotes.app

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.nio.ByteBuffer
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** مستطيل بالبكسل. */
internal class Bx(val l: Float, val t: Float, val r: Float, val b: Float) {
    val w: Float get() = r - l
    val h: Float get() = b - t
    val cx: Float get() = (l + r) / 2f
    val cy: Float get() = (t + b) / 2f
    val area: Float get() = max(0f, w) * max(0f, h)
    fun has(x: Float, y: Float) = x in l..r && y in t..b
    fun inter(o: Bx): Float = max(0f, min(r, o.r) - max(l, o.l)) * max(0f, min(b, o.b) - max(t, o.t))
    fun grow(d: Float) = Bx(l - d, t - d, r + d, b + d)
    fun pad(dx: Float, dy: Float) = Bx(l - dx, t - dy, r + dx, b + dy)
    fun dist(x: Float, y: Float): Float {
        val dx = max(0f, max(l - x, x - r))
        val dy = max(0f, max(t - y, y - b))
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }
    companion object {
        fun of(list: List<Bx>) = Bx(list.minOf { it.l }, list.minOf { it.t }, list.maxOf { it.r }, list.maxOf { it.b })
    }
}

/**
 * نماذج القراءة (ONNX) ومعالجة الصورة (OpenCV). كلها داخل التطبيق وتعمل دون إنترنت:
 *  det/ar   كشف الأسطر وقراءة العربية (PaddleOCR، Apache 2.0)
 *  layout   تخطيط الصفحة (PP-DocLayout-S، Apache 2.0)
 *  table    بنية الجدول (SLANet_plus من PP-Structure، Apache 2.0)
 *  mfr      قراءة المعادلة (Pix2Text MFR 1.5، MIT)
 */
internal class RichModels(private val bytes: (String) -> ByteBuffer, private val text: (String) -> String, private val threads: Int) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val open = HashMap<String, OrtSession>()

    fun session(name: String): OrtSession = open.getOrPut(name) {
        OrtSession.SessionOptions().use { o ->
            o.setIntraOpNumThreads(threads)
            o.setInterOpNumThreads(1)
            // الأسطر بأطوال مختلفة: إعادة استعمال خطة الذاكرة تضخّم الاستهلاك
            o.setMemoryPatternOptimization(false)
            // دون هذا تبقى الخيوط تدور في الانتظار وتستهلك البطارية
            o.addConfigEntry("session.intra_op.allow_spinning", "0")
            env.createSession(bytes("$name.onnx"), o)
        }
    }

    fun floats(data: FloatArray, vararg shape: Long): OnnxTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(data), shape)
    fun longs(data: LongArray, vararg shape: Long): OnnxTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(data), shape)

    /** حروف نموذج العربية: الفهرس 0 فراغ CTC، والأخير مسافة. */
    val arChars: List<String> by lazy { listOf("") + text("ar_chars.txt").trimEnd('\n').split('\n') + " " }
    val tableTokens: List<String> by lazy { text("table_tokens.txt").trimEnd('\n').split('\n') }
    val formulaTokens: List<String> by lazy { text("mfr_tokens.txt").trimEnd('\n').split('\n') }

    override fun close() {
        open.values.forEach { runCatching { it.close() } }
        open.clear()
    }
}

/** قراءة سطر: حروفه من اليسار لليمين كما تظهر، مع موضع كل حرف. */
internal class LineRead(val words: List<Pair<String, ClosedFloatingPointRange<Float>>>, val conf: Float) {
    val arabic: Int = words.sumOf { w -> w.first.count { RichText.isArabic(it) && it.isLetter() } }
    val latin: Int = words.sumOf { w -> w.first.count { it.isLetter() && !RichText.isArabic(it) } }
    fun size() = words.sumOf { it.first.length }

    companion object {
        /** الثقة موزونة بطول كل مقطع. */
        fun join(l: List<LineRead>): LineRead {
            val n = l.sumOf { it.size() }
            return LineRead(l.flatMap { it.words }, if (n == 0) 0f else l.sumOf { (it.conf * it.size()).toDouble() }.toFloat() / n)
        }
    }
}

internal class Region(val label: String, val score: Float, val box: Bx)

private val NUMBER = Regex("[\\d.,]+%?")

internal class RichNets(private val m: RichModels) {
    private fun chw(src: Mat, mean: FloatArray, std: FloatArray, rgb: Boolean): FloatArray {
        val w = src.cols()
        val h = src.rows()
        val px = ByteArray(w * h * 3)
        src.get(0, 0, px)
        val out = FloatArray(px.size)
        val n = w * h
        for (c in 0..2) {
            val s = if (rgb) 2 - c else c
            for (i in 0 until n) out[c * n + i] = ((px[i * 3 + s].toInt() and 255) / 255f - mean[c]) / std[c]
        }
        return out
    }

    private fun resized(src: Mat, w: Int, h: Int, inter: Int = Imgproc.INTER_LINEAR): Mat = Mat().also { Imgproc.resize(src, it, Size(w.toDouble(), h.toDouble()), 0.0, 0.0, inter) }

    private val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
    private val std = floatArrayOf(0.229f, 0.224f, 0.225f)
    private val half = floatArrayOf(0.5f, 0.5f, 0.5f)

    /** أسطر النص في الصورة (DB). */
    fun detect(bgr: Mat, side: Int = 1600): List<Pair<Bx, Float>> {
        val k = min(1f, side.toFloat() / max(bgr.cols(), bgr.rows()))
        val w = max(32, Math.round(bgr.cols() * k / 32f) * 32)
        val h = max(32, Math.round(bgr.rows() * k / 32f) * 32)
        val small = resized(bgr, w, h)
        val data = chw(small, mean, std, false)
        small.release()
        val prob = m.floats(data, 1, 3, h.toLong(), w.toLong()).use { x ->
            m.session("det").run(mapOf("x" to x)).use { r ->
                val fb = (r.get(0) as OnnxTensor).floatBuffer
                FloatArray(w * h).also { fb.get(it) }
            }
        }
        val pm = Mat(h, w, CvType.CV_32F)
        pm.put(0, 0, prob)
        val bin = Mat()
        Core.compare(pm, Scalar(0.3), bin, Core.CMP_GT)
        val contours = ArrayList<MatOfPoint>()
        Imgproc.findContours(bin, contours, Mat(), Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
        val sx = bgr.cols() / w.toFloat()
        val sy = bgr.rows() / h.toFloat()
        val out = ArrayList<Pair<Bx, Float>>()
        for (c in contours) {
            val r = Imgproc.boundingRect(c)
            if (r.width < 3 || r.height < 3) continue
            val mask = Mat.zeros(r.height, r.width, CvType.CV_8U)
            Imgproc.drawContours(mask, listOf(c), 0, Scalar(255.0), -1, 8, Mat(), 0, Point(-r.x.toDouble(), -r.y.toDouble()))
            val sub = pm.submat(r)
            val score = Core.mean(sub, mask).`val`[0]
            mask.release()
            if (score < 0.55) continue
            val rr = Imgproc.minAreaRect(MatOfPoint2f(*c.toArray()))
            val rw = max(rr.size.width, rr.size.height)
            val rh = min(rr.size.width, rr.size.height)
            val d = (rw * rh * 1.6 / (2 * (rw + rh))).toFloat()
            var a = rr.angle.toFloat()
            if (rr.size.width < rr.size.height) a -= 90f
            while (a <= -45f) a += 90f
            while (a > 45f) a -= 90f
            out.add(
                Bx(
                    max(0f, (r.x - d) * sx), max(0f, (r.y - d) * sy),
                    min(bgr.cols().toFloat(), (r.x + r.width + d) * sx), min(bgr.rows().toFloat(), (r.y + r.height + d) * sy)
                ) to a
            )
        }
        pm.release()
        bin.release()
        return out
    }

    /** حدود الحبر داخل مستطيل: القص الملاصق للحروف يرفع دقة نموذج العربية كثيرًا. */
    fun tight(ink: Mat, box: Bx): Bx? {
        val r = clip(ink, box)
        val sub = ink.submat(r)
        val rows = profile(sub, 1)
        val mid = rows.indices.filter { rows[it] > 0 }
        if (mid.isEmpty()) return null
        // أطراف سطر مجاور دخلت من أعلى المستطيل أو أسفله: شريط رفيع يفصله فراغ عن السطر نفسه
        var top = mid.first()
        var bottom = mid.last()
        val bands = ArrayList<IntRange>()
        var s = -1
        for (i in 0..rows.size) {
            val on = i < rows.size && rows[i] > 0
            if (on && s < 0) s = i
            if (!on && s >= 0) {
                bands.add(s until i)
                s = -1
            }
        }
        if (bands.size > 1) {
            val h = r.height
            bands.first().let { if (it.first == 0 && it.last < 0.15 * h) top = bands[1].first }
            bands.last().let { if (it.last >= h - 1 && it.first > 0.85 * h) bottom = bands[bands.size - 2].last }
        }
        val cols = profile(sub.submat(top, max(top + 1, bottom + 1), 0, r.width), 0)
        val c = cols.indices.filter { cols[it] > 0 }
        if (c.isEmpty()) return null
        return Bx((r.x + c.first()).toFloat(), (r.y + top).toFloat(), (r.x + c.last() + 1).toFloat(), (r.y + bottom + 1).toFloat())
    }

    private fun profile(m: Mat, dim: Int): IntArray {
        val red = Mat()
        Core.reduce(m, red, dim, Core.REDUCE_SUM, CvType.CV_32S)
        val v = IntArray(if (dim == 1) m.rows() else m.cols())
        red.get(0, 0, v)
        red.release()
        return v
    }

    /** يقسم سطرًا عند الفراغات بين الكلمات إلى مقاطع لا يزيد عرضها على ratio من ارتفاعه. */
    private fun chunks(ink: Mat, line: Bx, ratio: Float, gapK: Float): List<Bx> {
        val r = clip(ink, line)
        val cols = profile(ink.submat(r), 0)
        val h = line.h
        val cuts = ArrayList<Int>()
        var s = -1
        for (i in cols.indices) {
            if (cols[i] == 0) { if (s < 0) s = i } else if (s >= 0) {
                if (i - s > gapK * h && s > 0) cuts.add((s + i) / 2)
                s = -1
            }
        }
        val out = ArrayList<Bx>()
        var x = 0
        while (r.width - x > ratio * h) {
            val c = cuts.lastOrNull { it > x + 0.3f * ratio * h && it <= x + ratio * h } ?: cuts.firstOrNull { it > x + ratio * h } ?: break
            out.add(Bx((r.x + x).toFloat(), line.t, (r.x + c).toFloat(), line.b))
            x = c
        }
        out.add(Bx((r.x + x).toFloat(), line.t, line.r, line.b))
        return out
    }

    /**
     * يقرأ سطرًا بنموذج العربية: مقاطع قصيرة بقص ملاصق. المقطع المشكوك فيه أو المختلط (عربي وإنجليزي)
     * يُقرأ مرة ثانية كلمة كلمة، وتبقى القراءة الأعلى ثقة.
     */
    fun readLine(bgr: Mat, ink: Mat, line: Bx): LineRead {
        // النموذج يُسقط النقطة والنقطتين غالبًا: تُعرفان من شكلهما، ويُقرأ ما بينهما
        val out = ArrayList<LineRead>()
        var from = line.l
        for ((x, mark) in stops(ink, line)) {
            val part = if (x.start - from < 0.15f * line.h) null else readPart(bgr, ink, Bx(from, line.t, x.start, line.b))
            if (part != null) out.add(part)
            from = x.endInclusive
            out.add(LineRead(listOf(mark to x), 1f))
        }
        if (line.r - from > 0.15f * line.h) out.add(readPart(bgr, ink, Bx(from, line.t, line.r, line.b)))
        val all = LineRead.join(out)
        if (all.arabic == 0) return if (out.size == 1) all else readPart(bgr, ink, line)
        // العلامة تلتصق بالكلمة التي قبلها منطقيًا: التي إلى يمينها في العربية
        val words = ArrayList<Pair<String, ClosedFloatingPointRange<Float>>>()
        var mark = ""
        for (w in all.words) {
            if (w.first == "." || w.first == ":") { mark = w.first; continue }
            // «1.5» اتسع ما حول نقطته: عدد واحد، لا نهاية جملة
            val p = words.lastOrNull()
            if (mark == "." && p != null && p.first.all { it in '0'..'9' } && w.first[0] in '0'..'9' && w.second.start - p.second.endInclusive < 0.75f * line.h) {
                words[words.lastIndex] = p.first + "." + w.first to p.second.start..w.second.endInclusive
                mark = ""
                continue
            }
            if (mark.isNotEmpty() && w.first.last() !in ".:،؛؟!") words.add((w.first + mark) to w.second) else words.add(w)
            mark = ""
        }
        return LineRead(words, all.conf)
    }

    /** نقطة نهاية الجملة أو النقطتان: شكل صغير لا حبر فوقه ولا تحته، وبعده فراغ (فلا تُحسب نقطة 13.5). */
    private fun stops(ink: Mat, line: Bx): List<Pair<ClosedFloatingPointRange<Float>, String>> {
        val r = clip(ink, line)
        val sub = ink.submat(r)
        val cols = profile(sub, 0)
        val h = line.h
        val segs = ArrayList<IntRange>()
        var s = -1
        for (i in 0..cols.size) {
            val on = i < cols.size && cols[i] > 0
            if (on && s < 0) s = i
            if (!on && s >= 0) { segs.add(s until i); s = -1 }
        }
        val out = ArrayList<Pair<ClosedFloatingPointRange<Float>, String>>()
        for ((k, g) in segs.withIndex()) {
            val w = g.last - g.first + 1
            if (w > 0.22f * h || w < 0.05f * h) continue
            val left = if (k == 0) h else (g.first - segs[k - 1].last).toFloat()
            // في السطر العربي ما بعد النقطة على يسارها
            if (left < 0.13f * h) continue
            val rows = profile(sub.submat(0, r.height, g.first, g.last + 1), 1)
            val bands = ArrayList<IntRange>()
            var q = -1
            for (i in 0..rows.size) {
                val on = i < rows.size && rows[i] > 0
                if (on && q < 0) q = i
                if (!on && q >= 0) { bands.add(q until i); q = -1 }
            }
            // الدال والهمزة صغيرتان أيضًا لكنهما مجوّفتان، والنقطة ممتلئة
            fun dot(b: IntRange) = (b.last - b.first + 1).let { it <= 1.45f * w && it >= 0.65f * w && b.sumOf { y -> rows[y] } / 255f > 0.54f * w * it }
            val mark = when {
                bands.size == 1 && dot(bands[0]) && (bands[0].first + bands[0].last) / 2f > 0.5f * r.height -> "."
                bands.size == 2 && bands.all { dot(it) } -> ":"
                else -> continue
            }
            out.add((r.x + g.first).toFloat()..(r.x + g.last + 1).toFloat() to mark)
        }
        return if (out.size > 6) emptyList() else out
    }

    private fun readPart(bgr: Mat, ink: Mat, line: Bx): LineRead {
        val cs = chunks(ink, line, 6f, 0.2f)
        val parts = cs.mapTo(ArrayList()) { c ->
            val r = readChunk(bgr, c.pad(line.h * 0.08f, 0f))
            val mixed = r.arabic > 0 && r.latin > 0
            if (r.conf >= 0.93f && !mixed) return@mapTo r
            var best = r
            tight(ink, c)?.let { t -> readChunk(bgr, t.pad(t.h * 0.1f, t.h * 0.05f)).let { if (it.conf > best.conf && it.size() >= best.size() * 0.7f) best = it } }
            if (mixed || best.conf < 0.85f) {
                val ws = chunks(ink, c, 0.1f, 0.22f)
                if (ws.size > 1) {
                    val rs = ws.mapNotNull { w -> tight(ink, w)?.let { t -> readChunk(bgr, Bx(t.l, line.t, t.r, line.b).pad(t.h * 0.1f, 0f)) } }.filter { it.words.isNotEmpty() }
                    val joined = LineRead.join(rs)
                    if (mixed && joined.conf > best.conf - 0.06f || joined.conf > best.conf) best = joined
                }
            }
            best
        }
        // رقم انقسم بين مقطعين («51» «8»): الفراغ حول 1 أضيق من فراغ بين كلمتين
        for (i in 1 until parts.size) {
            val a = parts[i - 1].words.lastOrNull() ?: continue
            val b = parts[i].words.firstOrNull() ?: continue
            if (!NUMBER.matches(a.first) || !NUMBER.matches(b.first)) continue
            val gap = (tight(ink, cs[i])?.l ?: continue) - (tight(ink, cs[i - 1])?.r ?: continue)
            if (gap > 0.4f * line.h) continue
            parts[i - 1] = LineRead(parts[i - 1].words.dropLast(1), parts[i - 1].conf)
            parts[i] = LineRead(listOf(a.first + b.first to a.second.start..b.second.endInclusive) + parts[i].words.drop(1), parts[i].conf)
        }
        return LineRead.join(parts.filter { it.words.isNotEmpty() })
    }

    /** قراءة مستقلة لرقم واحد بهامش أوسع، لحسم خلاف قراءتين. */
    fun readNumber(bgr: Mat, ink: Mat, box: Bx): String =
        (tight(ink, box) ?: box).let { t -> readChunk(bgr, t.pad(t.h * 0.35f, t.h * 0.18f)).words.joinToString("") { it.first } }

    private fun readChunk(bgr: Mat, box: Bx): LineRead {
        val rect = clip(bgr, box)
        val crop = bgr.submat(rect)
        val w = Math.round(48f * rect.width / rect.height).coerceIn(16, 3200)
        val net = max(w, 160)
        val small = resized(crop, w, 48, if (rect.height > 48) Imgproc.INTER_AREA else Imgproc.INTER_CUBIC)
        val padded = Mat()
        Core.copyMakeBorder(small, padded, 0, 0, 0, net - w, Core.BORDER_CONSTANT, Scalar(127.5, 127.5, 127.5))
        val data = chw(padded, half, half, false)
        small.release()
        padded.release()
        val chars = m.arChars
        return m.floats(data, 1, 3, 48, net.toLong()).use { x ->
            m.session("ar").run(mapOf("x" to x)).use { r ->
                val tn = r.get(0) as OnnxTensor
                val steps = tn.info.shape[1].toInt()
                val n = tn.info.shape[2].toInt()
                val fb = tn.floatBuffer
                val row = FloatArray(n)
                val px = net.toFloat() / steps * rect.width / w
                val got = ArrayList<Triple<String, Float, Float>>() // حرف، موضعه، ثقته
                var last = 0
                for (s in 0 until steps) {
                    fb.get(row)
                    var best = 0
                    for (k in 1 until n) if (row[k] > row[best]) best = k
                    if (best != 0 && best != last && best < chars.size) got.add(Triple(chars[best], rect.x + (s + 0.5f) * px, row[best]))
                    last = best
                }
                val words = ArrayList<Pair<String, ClosedFloatingPointRange<Float>>>()
                val step = rect.height * 0.25f
                var cur = ArrayList<Triple<String, Float, Float>>()
                fun flush() {
                    if (cur.isNotEmpty()) {
                        val a = max(box.l, cur.first().second - step)
                        words.add(logical(cur.map { it.first }) to (a..max(a + 1, min(box.r, cur.last().second + step))))
                    }
                    cur = ArrayList()
                }
                for ((i, g) in got.withIndex()) {
                    if (g.first.isBlank()) { flush(); continue }
                    // «12 - 16»: النموذج قد يُسقط المسافات حول الشرطة، وهي تغيّر ترتيب الأرقام في السطر العربي
                    if (g.first == "-" && cur.isNotEmpty() && i + 1 < got.size && cur.last().first[0].isDigit() &&
                        got[i + 1].first[0].isDigit() && got[i + 1].second - cur.last().second > 0.75f * rect.height
                    ) {
                        flush(); cur.add(g); flush(); continue
                    }
                    if (g.first == "-" && cur.isEmpty() && words.isNotEmpty() && words.last().first.last().isDigit()) { cur.add(g); flush(); continue }
                    cur.add(g)
                }
                flush()
                // ألف وحدها ليست كلمة عربية: هي الرقم 1 («1 غرام»)
                for (k in words.indices) if (words[k].first == "ا" && words.size > 1) words[k] = "1" to words[k].second
                LineRead(words, if (got.isEmpty()) 0f else got.map { it.third }.average().toFloat())
            }
        }
    }

    /** النموذج يعطي الحروف كما تظهر من اليسار؛ الكلمة العربية تُعكس، والأرقام والحروف اللاتينية داخلها لا تُعكس. */
    private fun logical(chars: List<String>): String {
        val s = chars.joinToString("")
        if (s.none { RichText.isArabic(it) }) return s
        // «GI» قُرئت «Gا»: ألف بين حروف لاتينية وحدها هي I
        if (s.any { it in 'A'..'Z' || it in 'a'..'z' } && s.all { !RichText.isArabic(it) || it == 'ا' }) return s.replace('ا', 'I')
        val parts = ArrayList<String>()
        val run = StringBuilder()
        for (c in chars) {
            if (c.length == 1 && (c[0] in 'a'..'z' || c[0] in 'A'..'Z' || c[0].isDigit() || c[0] in ":*./%+-")) run.append(c)
            else {
                if (run.isNotEmpty()) parts.add(run.toString())
                run.setLength(0)
                parts.add(c)
            }
        }
        if (run.isNotEmpty()) parts.add(run.toString())
        return parts.reversed().joinToString("")
    }

    private val labels = listOf(
        "paragraph_title", "image", "text", "number", "abstract", "content", "figure_title", "formula", "table", "table_title",
        "reference", "doc_title", "footnote", "header", "algorithm", "footer", "seal", "chart_title", "chart", "formula_number",
        "header_image", "footer_image", "aside_text"
    )

    fun layout(bgr: Mat): List<Region> {
        val small = resized(bgr, 480, 480, Imgproc.INTER_CUBIC)
        val data = chw(small, mean, std, true)
        small.release()
        m.floats(data, 1, 3, 480, 480).use { x ->
            m.floats(floatArrayOf(480f / bgr.rows(), 480f / bgr.cols()), 1, 2).use { s ->
                m.session("layout").run(mapOf("image" to x, "scale_factor" to s)).use { r ->
                    val tn = r.get(0) as OnnxTensor
                    val n = tn.info.shape[0].toInt()
                    val fb = tn.floatBuffer
                    val row = FloatArray(6)
                    val out = ArrayList<Region>()
                    repeat(n) {
                        fb.get(row)
                        if (row[1] >= 0.35f && row[0].toInt() in labels.indices) out.add(Region(labels[row[0].toInt()], row[1], Bx(row[2], row[3], row[4], row[5])))
                    }
                    return out
                }
            }
        }
    }

    /** خلايا جدول: صف، عمود، امتداد الأعمدة، مستطيل. */
    class TCell(val row: Int, val col: Int, val span: Int, val box: Bx)

    fun table(bgr: Mat, box: Bx): List<TCell> {
        val b = clip(bgr, box)
        val crop = bgr.submat(b)
        val k = 488f / max(b.width, b.height)
        val w = max(1, (b.width * k).toInt())
        val h = max(1, (b.height * k).toInt())
        val small = resized(crop, w, h)
        val full = chw(small, mean, std, false)
        small.release()
        val data = FloatArray(3 * 488 * 488)
        for (c in 0..2) for (y in 0 until h) System.arraycopy(full, (c * h + y) * w, data, (c * 488 + y) * 488, w)
        val vocab = listOf("sos") + mergedTokens() + "eos"
        m.floats(data, 1, 3, 488, 488).use { x ->
            m.session("table").run(mapOf("x" to x)).use { r ->
                val a = r.get(0) as OnnxTensor
                val c = r.get(1) as OnnxTensor
                val (loc, probs) = if (a.info.shape[2] == 8L) a to c else c to a
                val steps = probs.info.shape[1].toInt()
                val n = probs.info.shape[2].toInt()
                val pf = probs.floatBuffer
                val lf = loc.floatBuffer
                val row = FloatArray(n)
                val lb = FloatArray(8)
                val out = ArrayList<TCell>()
                var ri = -1
                var ci = 0
                val taken = HashSet<Pair<Int, Int>>()
                var pending: Bx? = null
                var cs = 1
                var rs = 1
                fun place(bx: Bx) {
                    if (ri < 0) ri = 0
                    while ((ri to ci) in taken) ci++
                    for (y in 0 until rs) for (z in 0 until cs) taken.add((ri + y) to (ci + z))
                    out.add(TCell(ri, ci, cs, bx))
                    ci += cs
                    cs = 1
                    rs = 1
                }
                for (s in 0 until steps) {
                    pf.get(row)
                    lf.get(lb)
                    var best = 0
                    for (q in 1 until n) if (row[q] > row[best]) best = q
                    val tk = vocab.getOrElse(best) { "eos" }
                    if (tk == "eos" && s > 0) break
                    fun bx(): Bx {
                        val xs = listOf(lb[0], lb[2], lb[4], lb[6]).map { it * 488f / k + b.x }
                        val ys = listOf(lb[1], lb[3], lb[5], lb[7]).map { it * 488f / k + b.y }
                        return Bx(xs.min(), ys.min(), xs.max(), ys.max())
                    }
                    when {
                        tk == "<tr>" -> { ri++; ci = 0 }
                        tk == "<td></td>" -> place(bx())
                        tk == "<td" -> pending = bx()
                        tk.startsWith(" colspan") -> cs = tk.filter { it.isDigit() }.toInt()
                        tk.startsWith(" rowspan") -> rs = tk.filter { it.isDigit() }.toInt()
                        tk == ">" -> pending?.let { place(it); pending = null }
                    }
                }
                return out
            }
        }
    }

    /** نفس قاموس TableLabelDecode في PaddleOCR مع merge_no_span_structure. */
    private fun mergedTokens(): List<String> {
        val t = m.tableTokens.toMutableList()
        if ("<td></td>" !in t) t.add("<td></td>")
        t.remove("<td>")
        return t
    }

    private fun clip(m: Mat, b: Bx): Rect {
        val l = b.l.toInt().coerceIn(0, m.cols() - 2)
        val t = b.t.toInt().coerceIn(0, m.rows() - 2)
        return Rect(l, t, (b.r.toInt() - l).coerceIn(2, m.cols() - l), (b.b.toInt() - t).coerceIn(2, m.rows() - t))
    }

    /** يقرأ معادلة ويعيدها LaTeX. */
    fun formula(bgr: Mat, box: Bx): String {
        val small = resized(bgr.submat(clip(bgr, box)), 384, 384, Imgproc.INTER_CUBIC)
        val data = chw(small, half, half, true)
        small.release()
        val toks = m.formulaTokens
        m.floats(data, 1, 3, 384, 384).use { x ->
            m.session("mfr_encoder").run(mapOf("pixel_values" to x)).use { er ->
                val hidden = er.get(0) as OnnxTensor
                val dec = m.session("mfr_decoder")
                val ids = ArrayList<Long>()
                ids.add(1L)
                val sb = java.io.ByteArrayOutputStream()
                while (ids.size < 220) {
                    val next = m.longs(ids.toLongArray(), 1, ids.size.toLong()).use { t ->
                        dec.run(mapOf("input_ids" to t, "encoder_hidden_states" to hidden)).use { r ->
                            val tn = r.get(0) as OnnxTensor
                            val n = tn.info.shape[2].toInt()
                            val fb = tn.floatBuffer
                            fb.position((ids.size - 1) * n)
                            val row = FloatArray(n)
                            fb.get(row)
                            var best = 0
                            for (q in 1 until n) if (row[q] > row[best]) best = q
                            best
                        }
                    }
                    if (next == 2) break
                    ids.add(next.toLong())
                    if (next > 3) for (ch in toks[next]) byteOf[ch]?.let { sb.write(it) }
                }
                return String(sb.toByteArray(), Charsets.UTF_8)
            }
        }
    }

    /** ترميز GPT-2 للبايتات (ByteLevel BPE). */
    private val byteOf: Map<Char, Int> = buildMap {
        val keep = (33..126) + (161..172) + (174..255)
        keep.forEach { put(it.toChar(), it) }
        var n = 0
        for (b in 0..255) if (b !in keep) put((256 + n++).toChar(), b)
    }
}
