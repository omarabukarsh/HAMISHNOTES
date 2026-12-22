package com.hamishnotes.app

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** سطر نص أثناء التحليل. */
internal class RLine(var words: List<RichWord>, val box: Bx, val arabic: Boolean, tight: Bx? = null) {
    /** حدود الحبر نفسه (بلا هامش): ارتفاعه أصدق لحجم الخط. */
    val inkBox: Bx = tight ?: box
    var bullet = false
    var weight = 0f
    /** بخط غامق بين أسطر عادية. */
    var strong = false
    /** بند في فهرس: عنوان ورقم صفحته. */
    var entry = false
    var id = -1
    val rtl: Boolean by lazy { RichText.isRtl(words) }
    val text: String get() = RichText.lineText(words, rtl)
}

/**
 * يحلل صورة صفحة واحدة: قراءة الأسطر (العربية بـ PaddleOCR والإنجليزية بما قرأه ML Kit)، ثم الجداول والمعادلات
 * والأسهم والأعمدة والعناوين والقوائم. لا يعتمد على واجهات أندرويد، فيُختبر كما هو على الحاسوب.
 */
internal class RichAnalyzer(private val nets: RichNets) {
    /** أزمنة آخر صفحة بالميلي ثانية (للقياس). */
    val times = LinkedHashMap<String, Long>()
    private var inkH = 1f
    private var long = emptyList<Float>()

    private inline fun <T> timed(name: String, f: () -> T): T {
        val t = System.nanoTime()
        return f().also { times[name] = (times[name] ?: 0) + (System.nanoTime() - t) / 1_000_000 }
    }

    /**
     * @param input صورة الصفحة BGR
     * @param printed كلمات القراءة العادية للصفحة (نص الملف أو ML Kit)
     * @param typed الكلمات من نص الملف نفسه: لا تُقرأ من الصورة
     * @param extra كلمات خط اليد: تبقى كما هي في أسطرها
     * @param inkOnly كتابة المستخدم وحدها على أبيض (لأسهم القلم)، أو null
     */
    fun read(input: Mat, layer: List<OcrWord>, typed: Boolean, extra: List<OcrWord>, inkOnly: Mat?, version: Int): RichPage {
        times.clear()
        // «❏ » بفراغ ملتصق بها: الرمز وحده هو الكلمة
        val printed = layer.mapNotNull { q -> val t = q.text.trim { it.isWhitespace() || it == '\u00A0' }; if (t.isEmpty()) null else if (t.length == q.text.length || ArabicLayer.letters(t) > 0) q else q.copy(text = t) }
        if (!typed) return readPage(input, printed, false, extra, inkOnly, version)
        // صفحة ممسوحة ضوئيًا تحتها نص قراءة آلية قديمة لا تطابق مواضعه الحبر: تُقرأ كأي صورة، ونصها قراءة مساعدة
        if (timed("scan") { misplaced(input, printed) }) return readPage(input, printed, false, extra, inkOnly, version)
        val fixed = timed("numbers") { numbers(input, ArabicLayer.repair(printed)) }
        // نص عربي تالف في الملف: تُقرأ الصفحة من صورتها، ويبقى من نص الملف إنجليزيه وأرقامه
        val seen = timed("layout") { nets.layout(input) }
        // ما في الملف صحيح لكنه ناقص: يبقى كله، ويُقرأ الباقي من الصورة
        if (timed("missing") { missing(input, fixed, seen) }) return readPage(input, fixed.filter { it.text[0] != RichText.DOUBT }, false, extra, inkOnly, version, true)
        val broken = !ArabicLayer.urdu(fixed) && (ArabicLayer.damaged(fixed) || ArabicLayer.suspicious(fixed) && timed("check") { !agrees(input, fixed) })
        return if (broken) readPage(input, fixed.filter { ArabicLayer.exact(it.text) && it.text[0] != RichText.DOUBT }, false, extra, inkOnly, version, true)
        else readPage(input, fixed.map { w -> ArabicLayer.whole(w.text).let { if (it == w.text) w else w.copy(text = it) } }, true, extra, inkOnly, version, seen = seen)
    }

    /** أغلب كلام الصفحة المطبوع غائب عن نص الملف (خطه بلا جدول حروف): لا يكفي ما في الملف. */
    private fun missing(input: Mat, words: List<OcrWord>, seen: List<Region>): Boolean {
        val w = input.cols().toFloat()
        val boxes = words.map { Bx(it.l * w, it.t * w, it.r * w, it.b * w) }
        // نظرة سريعة: أشرطة حبر بشكل أسطر، لا نص فوقها
        val gray = Mat()
        Imgproc.cvtColor(input, gray, Imgproc.COLOR_BGR2GRAY)
        val ink = RichArrows.ink(gray)
        for (b in boxes) b.grow(0.15f * b.h).let { Imgproc.rectangle(ink, Point(it.l.toDouble(), it.t.toDouble()), Point(it.r.toDouble(), it.b.toDouble()), Scalar(0.0), -1) }
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(max(3.0, 0.014 * w), 1.0))
        Imgproc.dilate(ink, ink, kernel)
        val stats = Mat()
        val lab = Mat()
        val ce = Mat()
        val n = Imgproc.connectedComponentsWithStats(ink, lab, stats, ce, 8, CvType.CV_32S)
        val bands = (1 until n).count { i ->
            val bw = stats.get(i, 2)[0]
            val bh = stats.get(i, 3)[0]
            bh in 0.008 * w..0.05 * w && bw > 5 * bh && stats.get(i, 4)[0] > 0.3 * bw * bh
        }
        listOf(ink, kernel, stats, lab, ce).forEach { it.release() }
        if (bands < 4) return false.also { gray.release() }
        // ثم يُتأكد بأسطر مكتوبة فعلًا خارج الصور، وهي أكثر من نص الملف
        val pictures = seen.filter { it.score >= 0.5f && it.label in setOf("image", "chart", "seal", "header_image", "footer_image") }.map { it.box }
        val rows = nets.detect(input).map { it.first }.filter { b -> b.w > 5 * b.h && pictures.none { it.inter(b) > 0.6f * b.area } }
        val bare = rows.filter { b -> boxes.none { it.inter(b) > 0.2f * it.area } }
        if (bare.size < 4 || bare.sumOf { it.w.toDouble() } <= 0.5 * rows.sumOf { it.w.toDouble() }) return false.also { gray.release() }
        // صورة كود أو شاشة مُلصقة ليست نصًا ناقصًا: المقصود كلام عربي بخط لا يُنسخ
        val full = RichArrows.ink(gray)
        val some = listOf(1, 3, 5).map { bare.sortedBy { b -> b.t }[it * bare.size / 6] }
        val arabic = some.count { b -> nets.readLine(input, full, nets.tight(full, b) ?: b).let { it.arabic >= 6 && it.arabic > it.latin } }
        listOf(gray, full).forEach { it.release() }
        return arabic >= 2
    }

    private fun dark(gray: ByteArray, mean: ByteArray, at: Int) = (gray[at].toInt() and 255) < (mean[at].toInt() and 255) - 25

    /** ما حول النقطة داكن بلون واحد، ولا حبر أغمق منه فيه. */
    private fun plainDark(gray: Mat, x: Float, y: Float, h: Float): Boolean {
        val r = max(4, h.toInt())
        val x0 = max(0, x.toInt() - r)
        val y0 = max(0, y.toInt() - r)
        val x1 = min(gray.cols(), x.toInt() + r)
        val y1 = min(gray.rows(), y.toInt() + r)
        if (x1 - x0 < 4 || y1 - y0 < 4) return false
        val m = gray.submat(y0, y1, x0, x1)
        val px = ByteArray((x1 - x0) * (y1 - y0))
        m.get(0, 0, px)
        m.release()
        val v = px.map { it.toInt() and 255 }.sorted()
        return v[v.size / 2] < 110 && v[v.size / 2] - v[v.size / 20] < 20
    }

    /** حواف كلمات كثيرة تقطع الحبر: مواضع النص تقديرية، وليست مواضع الحروف المرسومة. */
    private fun misplaced(input: Mat, words: List<OcrWord>): Boolean {
        val w = input.cols().toFloat()
        // العربية حروفها متصلة فتقطع الحافة الحبر وهي سليمة
        val boxes = words.filter { q -> q.text.length >= 2 && q.text.none { it.code >= 0x590 } }.map { Bx(it.l * w, it.t * w, it.r * w, it.b * w) }
            .filter { it.h >= 8f && it.l >= 3f && it.r < w - 3f && it.t >= 0f && it.b < input.rows() }
        if (boxes.size < 12) return false
        val gray = Mat()
        val mean = Mat()
        Imgproc.cvtColor(input, gray, Imgproc.COLOR_BGR2GRAY)
        Imgproc.blur(gray, mean, Size(41.0, 41.0))
        val g = ByteArray(gray.rows() * gray.cols()).also { gray.get(0, 0, it) }
        val m = ByteArray(g.size).also { mean.get(0, 0, it) }
        val cols = gray.cols()
        listOf(gray, mean).forEach { it.release() }
        // الحبر متصل من داخل المربع إلى خارجه بمسافة واضحة؛ ذيل حرف مائل لا يبلغها
        fun cut(x: Float, b: Bx, side: Int): Boolean {
            val from = (b.t + b.h / 4).toInt()
            val to = (b.b - b.h / 4).toInt()
            val out = max(2, (b.h * 0.22f).toInt())
            if (x.toInt() + side * out !in 0 until cols) return false
            return (-1..out).all { d ->
                (from until to).any { y -> dark(g, m, y * cols + x.toInt() + side * d) }
            }
        }
        // كتابة فاتحة على خلفية داكنة: المحسوب حبرًا خلفيتها
        val dark = boxes.filter { b ->
            var n = 0
            var all = 0
            val seen = IntArray(256)
            for (y in b.t.toInt() until b.b.toInt() step 2) for (x in b.l.toInt() until b.r.toInt() step 2) {
                all++
                if (dark(g, m, y * cols + x)) n++
                seen[g[y * cols + x].toInt() and 255]++
            }
            // ورق ممسوح رمادي وحبره أغمق منه: ليس كتابة فاتحة
            fun at(part: Float): Int {
                var c = 0
                return seen.indices.firstOrNull { c += seen[it]; c > part * all } ?: 0
            }
            val mid = at(0.5f)
            n < 0.5f * all && !(mid < 110 && at(0.95f) - mid > mid - at(0.05f))
        }
        return dark.size >= 12 && dark.count { cut(it.l, it, -1) || cut(it.r, it, 1) } > 0.33f * dark.size
    }

    private val digits = Regex("[0-9]+|[\u0660-\u0669]+")

    private fun runs(s: String) = digits.findAll(s).map { m -> m.value.map { if (it > '9') '0' + (it - '\u0660') else it }.joinToString("") }.toList()

    /**
     * بعض الملفات العربية تخزّن أرقامًا غير المطبوعة («4880» والمطبوع «1997»). تُقارن عيّنة من أرقام الصفحة بصورتها،
     * فإن اختلفت قُرئت أرقامها كلها من الصورة. ما تعذّرت قراءته يحمل علامة الشك.
     */
    private fun numbers(input: Mat, words: List<OcrWord>): List<OcrWord> {
        if (words.count { ArabicLayer.letters(it.text) > 0 } < 12) return words
        val all = words.indices.filter { i -> runs(words[i].text).isNotEmpty() && words[i].text.length <= 24 }
        // أرقام الأسطر العربية بخطها هي؛ أرقام الجداول والإنجليزية بخط آخر سليم غالبًا
        val prose = HashSet<Int>()
        for (g in words.indices.groupBy { words[it].line }.values) {
            var part = ArrayList<Int>()
            fun close() {
                if (part.count { ArabicLayer.letters(words[it].text) > 1 } >= 3) prose.addAll(part)
                part = ArrayList()
            }
            for (i in g.sortedBy { words[it].l }) {
                val p = part.lastOrNull()?.let { words[it] }
                if (p != null && words[i].l - p.r > 1.3f * (p.b - p.t)) close()
                part.add(i)
            }
            close()
        }
        val long = all.filter { i -> runs(words[i].text).sumOf { it.length } >= 3 }
        if (long.size < 2) return words
        val w = input.cols().toFloat()
        val gray = Mat()
        Imgproc.cvtColor(input, gray, Imgproc.COLOR_BGR2GRAY)
        val ink = RichArrows.ink(gray)
        val got = HashMap<Int, List<String>?>()
        fun seen(i: Int): List<String>? = got.getOrPut(i) {
            val q = words[i]
            val box = Bx(q.l * w, q.t * w, q.r * w, q.b * w)
            val t = nets.tight(ink, box.pad(box.h * 0.12f, box.h * 0.1f)) ?: return@getOrPut null
            val s = nets.readLine(input, ink, t)
            if (s.conf < 0.75f) null else runs(s.words.joinToString(" ") { it.first })
        }
        // رقم واحد مختلف قد يكون خطأ قراءة؛ رقمان فأكثر في العدد نفسه: الملف يكذب
        fun lies(i: Int): Boolean? {
            val a = runs(words[i].text)
            val b = seen(i) ?: return null
            if (a.map { it.length } != b.map { it.length }) return null
            return a.zip(b).sumOf { (p, q) -> p.indices.count { p[it] != q[it] } } >= 2
        }
        val pool = long.filter { it in prose }.ifEmpty { long }
        val some = (0 until min(8, pool.size)).map { pool[it * pool.size / min(8, pool.size)] }
        val first = some.mapNotNull { lies(it) }
        var out = words
        if (first.any { it }) {
            val every = pool.mapNotNull { lies(it) }
            val whole = every.count { it } >= 2 && every.count { it } > 0.4f * every.size
            out = words.mapIndexed { i, q ->
                if (i !in all || !(whole && i in prose) && (i !in long || lies(i) != true)) return@mapIndexed q
                val b = seen(i)
                val a = runs(q.text)
                if (b != null && a.map { it.length } == b.map { it.length }) {
                    var k = 0
                    val t = digits.replace(q.text) { b[k++] }
                    if (t == q.text) q else q.copy(text = t)
                } else q.copy(text = RichText.DOUBT + q.text)
            }
            lastNumbers = "${every.count { it }}/${every.size}"
        } else lastNumbers = ""
        listOf(gray, ink).forEach { it.release() }
        return out
    }

    var lastNumbers = ""

    /** يقرأ من الصورة بضعة أسطر عربية ويقارنها بنص الملف. */
    private fun agrees(input: Mat, words: List<OcrWord>): Boolean {
        val w = input.cols().toFloat()
        val lines = words.groupBy { it.line }.values.filter { l -> l.sumOf { ArabicLayer.letters(it.text) } >= 12 && l.none { q -> q.text.any { it.isLetter() && it.code < 0x590 } } }
        if (lines.isEmpty()) return true
        val gray = Mat()
        Imgproc.cvtColor(input, gray, Imgproc.COLOR_BGR2GRAY)
        val ink = RichArrows.ink(gray)
        // من أماكن متفرقة في الصفحة
        val some = (0 until min(5, lines.size)).map { lines[it * lines.size / min(5, lines.size)] }
        val got = some.mapNotNull { l ->
            val box = Bx(l.minOf { it.l } * w, l.minOf { it.t } * w, l.maxOf { it.r } * w, l.maxOf { it.b } * w)
            val t = nets.tight(ink, box.pad(box.h * 0.2f, box.h * 0.12f)) ?: return@mapNotNull null
            val seen = nets.readLine(input, ink, t)
            if (seen.conf < 0.6f) return@mapNotNull null
            fun line(ws: List<RichWord>) = RichText.lineText(ws, true)
            ArabicLayer.similar(line(l.map { RichWord(it.text, it.l, it.t, it.r, it.b, 0, 0) }), line(seen.words.map { (q, x) -> RichWord(q, x.start, 0f, x.endInclusive, 1f, 0, 0) }))
        }.sorted()
        listOf(gray, ink).forEach { it.release() }
        lastCheck = got.joinToString(" ") { "%.2f".format(java.util.Locale.ROOT, it) }
        // سطران بعيدان جدًا: خط واحد من خطوط الصفحة تالف
        return got.isEmpty() || got[got.size / 2] > 0.86f && (got.size < 4 || got[1] > 0.6f)
    }

    var lastCheck = ""

    private fun readPage(input: Mat, printed: List<OcrWord>, typed: Boolean, extra: List<OcrWord>, inkOnly: Mat?, version: Int, exact: Boolean = false, seen: List<Region>? = null): RichPage {
        val w = input.cols().toFloat()
        var bgr = input
        var base = printed.map { RichWord(it.text.removePrefix(RichText.DOUBT.toString()), it.l * w, it.t * w, it.r * w, it.b * w, it.line, 0, doubt = it.text.startsWith(RichText.DOUBT)) }
        var skew = 0f
        var found: List<Pair<Bx, Float>> = emptyList()
        if (!typed) {
            found = timed("det") { nets.detect(bgr) }
            val long = found.filter { it.first.w > 5 * it.first.h }.map { it.second }.sorted()
            if (long.size >= 2) skew = lineAngle(input, long[long.size / 2])
            if (abs(skew) in 0.35f..12f) {
                bgr = rotate(input, skew)
                base = base.map { turn(it, input, skew) }
                found = timed("det") { nets.detect(bgr) }
            } else skew = 0f
        }
        val clean = if (typed) bgr else flatten(bgr)
        val gray = Mat()
        Imgproc.cvtColor(clean, gray, Imgproc.COLOR_BGR2GRAY)
        val ink = RichArrows.ink(gray)

        if (typed) base = base.map {
            when {
                it.text.any(::unknown) -> it.copy(text = joined(bgr, ink, it))
                // مثلث التعداد في عروض LaTeX يُخزَّن حرف I، وعرضه ثلاثة أمثال الحرف
                it.text == "I" && it.r - it.l > 0.6f * (it.b - it.t) -> it.copy(text = "▶")
                else -> it
            }
        }
        if (typed) base = spelled(timed("ligatures") { ligatures(bgr, ink, base) })
        if (typed && base.isNotEmpty()) timed("matrix") {
            base = RichMatrix.fold(ink, base, base.map { it.b - it.t }.sorted().let { it[it.size / 2] })
        }
        val lines = ArrayList<RLine>()
        if (typed) typedLines(base, lines) else timed("lines") { imageLines(clean, ink, found.map { it.first }, base, lines, exact) }
        // كلام دقيق كثير داخل الصور لا يحدد حجم خط الصفحة: السطر يُوزن بحروفه حين يختلف الحسابان كثيرًا
        fun usual(size: (RLine) -> Float): Float? {
            val l = lines.sortedBy(size)
            if (l.isEmpty()) return null
            val mid = size(l[l.size / 2])
            if (typed) return mid
            var left = l.sumOf { it.text.length } / 2
            val heavy = size(l.first { left -= it.text.length; left <= 0 })
            return if (heavy > 1.35f * mid) heavy else mid
        }
        val h = usual { it.box.h } ?: (w * 0.02f)
        inkH = usual { it.inkBox.h } ?: h
        long = lines.filter { it.words.size >= 6 }.map { it.box.h }
        val regions = seen ?: timed("layout") { nets.layout(clean) }

        // ---------- الجداول ----------
        val tables = ArrayList<Pair<Bx, List<RichWord>>>()
        timed("table") {
            // بالخطوط الداكنة وحدها ثم مع الحدود الفاتحة؛ يُعتمد ما يفصل خلايا أكثر
            fun cells(ws: List<RichWord>) = ws.map { it.row to it.col }.distinct().size
            for (g in ruled(ink, null, h) + ruled(ink, clean, h)) {
                val t = assign(g, lines)?.let { sound(it, g.box, lines, h) } ?: continue
                val same = tables.filter { it.first.inter(g.box) > 0.3f * min(g.box.area, it.first.area) }
                if (same.isNotEmpty() && same.sumOf { cells(it.second) } >= cells(t)) continue
                tables.removeAll(same)
                tables.add(g.box to t)
            }
            // المرسوم مربع داخلي من جدول أكبر (جدول 2×2 في الإحصاء الطبي): يُعتمد الأكبر إن وُجدت فيه خلايا أكثر
            if (tables.isNotEmpty()) for (b in lineWork(ink, h)) {
                val has = tables.filter { it.first.inter(b) > 0.9f * it.first.area }
                val sum = has.sumOf { it.first.area.toDouble() }
                // لا إطار الصفحة نفسها
                if (has.isEmpty() || sum > 0.6 * b.area || sum < 0.12 * b.area || b.area > 0.45f * w * input.rows()) continue
                val t = plainTable(clean, b, lines, h) ?: continue
                if (cells(t) < 1.8f * has.sumOf { cells(it.second) }) continue
                tables.removeAll(has)
                tables.add(b to t)
            }
            for (r in regions.filter { it.label == "table" && it.score >= 0.45f }) {
                val has = tables.filter { it.first.inter(r.box) > 0.3f * min(r.box.area, it.first.area) }
                if (has.isNotEmpty()) continue
                if (lines.any { l -> l.words.any { it.formula && r.box.has(it.cx, it.cy) } }) continue
                plainTable(clean, r.box, lines, h)?.let { tables.add(r.box to it) }
            }
            tables += numericTables(lines, tables.map { it.first }, h)
        }
        rules = longRules(ink, w, h, tables.map { it.first })
        for ((bx, _) in tables) {
            val g = bx.grow(2f)
            lines.replaceEach { ln -> if (g.has(ln.box.cx, ln.box.cy)) null else ln }
        }
        contents(lines, h)

        // ---------- المعادلات ----------
        val formulas = ArrayList<RichWord>()
        val frames = RichArrows.boxes(ink, lines.map { it.box }, h).map { it.second }
        // كلمة ملاصقة لمربع من خارجه ليست من سطره
        for (f in frames.filter { it.h < 6 * h }) for (ln in lines.toList()) {
            if (ln.words.size < 2 || min(ln.box.b, f.b) - max(ln.box.t, f.t) < 0.7f * ln.box.h) continue
            val (a, b) = ln.words.partition { f.has(it.cx, it.cy) }
            // الحافة تمر بين كلمتين، لا فوق كلمة (تظليل أو خط داخل السطر)
            if (a.isEmpty() || b.isEmpty() || ln.words.any { it.l < f.l - 0.1f * h && it.r > f.l + 0.1f * h || it.l < f.r - 0.1f * h && it.r > f.r + 0.1f * h }) continue
            val k = lines.indexOf(ln)
            lines.removeAt(k)
            for (part in listOf(b, a)) lines.add(k, RLine(part, Bx.of(part.map { Bx(it.l, it.t, it.r, it.b) }), ln.arabic))
        }
        timed("formula") {
            val cand = regions.filter { it.label == "formula" && it.score >= 0.36f }.sortedByDescending { it.score }
            val kept = ArrayList<Bx>()
            val unsure = HashSet<Bx>()
            for (c in cand) {
                if (kept.any { it.inter(c.box) > 0.3f * min(it.area, c.box.area) } || tables.any { it.first.inter(c.box) > 0.3f * c.box.area }) continue
                if (!looksFormula(c.box, lines)) continue
                // مصفوفة قُرئت من خاناتها: لا تُقرأ مرة أخرى
                if (lines.any { l -> l.words.any { it.formula && c.box.inter(Bx(it.l, it.t, it.r, it.b)) > 0f } }) continue
                if (typed && plainRow(c.box, lines)) continue
                kept.add(c.box)
                if (c.score < 0.45f) unsure.add(c.box)
            }
            for (k in kept) {
                var box = k.grow(h * 0.12f)
                // إطار مرسوم حول المعادلة: تُقرأ من داخله
                frames.filter { it.area > 0.6f * k.area && it.inter(k) > 0.6f * it.area }.minByOrNull { it.area }?.let { f ->
                    val m = h * 0.3f
                    box = Bx(max(box.l, f.l + m), max(box.t, f.t + m), min(box.r, f.r - m), min(box.b, f.b - m))
                }
                val text = LatexText.convert(nets.formula(clean, box)) ?: continue
                if (text.length > 220 || text.none { it.isLetterOrDigit() }) continue
                // كشف غير مؤكد: يُقبل فقط إن كان الناتج معادلة فعلًا
                if (k in unsure && text.none { it in "=√Σ∫≤≥≈∞" }) continue
                formulas.add(RichWord(text, k.l, k.t, k.r, k.b, 0, 0, formula = true))
            }
        }
        val alone = ArrayList<RichWord>()
        for (f in formulas) {
            val fb = Bx(f.l, f.t, f.r, f.b)
            // السطر الذي تقع المعادلة داخله
            var host: RLine? = null
            lines.replaceEach { ln ->
                val rest = ln.words.filterNot { fb.has(it.cx, it.cy) || fb.inter(Bx(it.l, it.t, it.r, it.b)) > 0.4f * Bx(it.l, it.t, it.r, it.b).area }
                val sameRow = min(ln.box.b, fb.b) - max(ln.box.t, fb.t) > 0.5f * min(ln.box.h, fb.h)
                when {
                    rest.size == ln.words.size && !(sameRow && ln.box.inter(fb) > 0.5f * fb.area) -> ln
                    rest.none { it.text.any { c -> c.isLetterOrDigit() } } -> null
                    else -> RLine(rest, ln.box, ln.arabic, ln.inkBox).also { if (sameRow && host == null) host = it }
                }
            }
            val hl = host
            if (hl != null) {
                // حرف مفرد قُرئ من المعادلة نفسها ووقع بجوارها
                hl.words = hl.words.filterNot { it.text == f.text && f.text.length <= 2 && min(abs(f.l - it.r), abs(it.l - f.r)) < 0.6f * h } + f
            } else alone.add(f)
        }

        if (typed) timed("unsaid") { unsaid(bgr, ink, lines, tables.map { it.first } + formulas.map { Bx(it.l, it.t, it.r, it.b) }, h) }

        // ---------- الأسهم ----------
        val boxes = RichArrows.boxes(ink, lines.map { it.box }, h)
        val arrows = timed("arrows") {
            // العلامة المائية الباهتة ليست سهمًا
            val bold = RichArrows.ink(gray, 32.0)
            // يُمسح السطر كاملًا إلا فراغًا واسعًا بين كلمتين (قد يكون فيه سهم)
            val wordBoxes = lines.flatMap { l ->
                val s = l.words.sortedBy { it.l }
                val out = ArrayList<Bx>()
                var from = l.inkBox.l
                for ((p, q) in s.zipWithNext()) if (q.l - p.r > (if (typed) 0.6f else 1.1f) * h) {
                    out.add(Bx(from, l.box.t, p.r, l.box.b))
                    from = q.l
                }
                out.add(Bx(from, l.box.t, l.inkBox.r, l.box.b))
                out
            }
            val skip = tables.map { it.first } + formulas.map { Bx(it.l, it.t, it.r, it.b).grow(h * 0.3f) }
            val a = RichArrows.upright(bold, RichArrows.find(bold, wordBoxes, boxes, skip, h), lines.map { it.box }, skip, h)
            if (inkOnly == null) a else {
                val turned = if (skew != 0f) rotate(inkOnly, skew) else inkOnly
                val g = Mat()
                Imgproc.cvtColor(turned, g, Imgproc.COLOR_BGR2GRAY)
                a + RichArrows.find(RichArrows.ink(g), emptyList(), emptyList(), emptyList(), h)
            }
        }
        // شريط الخلفية الداكنة بين سطرين أبيضين: لا يميّزه عما حوله شيء
        .filterNot { a -> listOf(0.25f, 0.5f, 0.75f).count { t -> plainDark(gray, a.x1 + (a.x2 - a.x1) * t, a.y1 + (a.y2 - a.y1) * t, h) } >= 2 }
        // خط تحت رابط ليس سهمًا
        .filterNot { a ->
            typed && abs(a.y1 - a.y2) < 0.2f * h && lines.any { l ->
                val y = (a.y1 + a.y2) / 2f
                y > l.box.cy && y < l.box.b + 0.3f * h && l.words.sumOf { max(0f, min(it.r, max(a.x1, a.x2)) - max(it.l, min(a.x1, a.x2))).toDouble() } > 0.6 * abs(a.x1 - a.x2)
            }
        }
        // نقاط رسم بياني قُرئت حروفًا متفرقة
        val marks = lines.filter { it.words.size == 1 && it.text in setOf("x", "X", "×", "+", "*", "•") }
        if (!typed && marks.size >= 6) lines.removeAll(marks)
        // زخرفة «‹‹‹‹‹» قُرئت رقمًا واحدًا مكررًا
        if (!typed) lines.removeAll { l -> l.text.filterNot { it.isWhitespace() }.let { it.length >= 5 && it.toSet().size == 1 && it[0].isLetterOrDigit() } }
        weigh(gray, lines)
        val drawn = RichArrows.joined(ink, lines.map { it.box }, boxes, h).map { g -> g.map { boxes[it].second } }
        for (ln in lines) ln.bullet = !typed && bulletBefore(ink, ln, h)
        // نقطة تعداد مزخرفة قُرئت حرفًا وحده بجانب بداية السطر
        if (!typed) for (m in lines.filter { it.words.size == 1 && it.words[0].text in setOf("C", "c", "O", "o", "0", "e", "Q", "©", "®", "•", "●") }) {
            val ln = lines.firstOrNull { o ->
                o !== m && o.words.size >= 2 && min(o.box.b, m.box.b) - max(o.box.t, m.box.t) > 0.5f * m.box.h && (if (o.rtl) m.box.l - o.box.r else o.box.l - m.box.r) in -0.3f * h..1.6f * h
            } ?: continue
            ln.bullet = true
            lines.remove(m)
        }
        // خط اليد: أسطر مستقلة في مكانها
        extra.groupBy { it.line }.values.forEach { g ->
            val ws = g.map { RichWord(it.text, it.l * w, it.t * w, it.r * w, it.b * w, 0, 0) }.map { if (skew != 0f) turn(it, input, skew) else it }
            lines.add(RLine(ws, Bx.of(ws.map { Bx(it.l, it.t, it.r, it.b) }), false))
        }
        lines.forEachIndexed { i, l -> l.id = i }
        val prose = lines.filter { it.words.size >= 5 }.associateBy { it.id }
        val links = link(arrows, lines, boxes.map { it.second }, h, w)
            // سطران طويلان متتاليان في فقرة واحدة: بقايا حبر بينهما لا سهم
            .filterNot { k ->
                val a = k.from.mapNotNull { prose[it] }.firstOrNull()
                val b = k.to.mapNotNull { prose[it] }.firstOrNull()
                a != null && b != null && min(a.box.r, b.box.r) - max(a.box.l, b.box.l) > 0.7f * min(a.box.w, b.box.w) && max(a.box.t, b.box.t) - min(a.box.b, b.box.b) < 2.5f * h
            }
            // ختم أو رمز مربع بين عمودين: طرفاه سطران وسط فقرتين مشدودتين
            .filterNot { k ->
                k.from.size == 1 && k.to.size == 1 && (k.from + k.to).count { id ->
                    val a = lines.first { it.id == id }
                    a.words.size >= 4 && lines.any { it !== a && it.words.size >= 4 && abs(it.box.r - a.box.r) < 0.4f * h && abs(it.box.l - a.box.l) < 0.4f * h && max(it.box.t, a.box.t) - min(it.box.b, a.box.b) < 0.6f * h }
                } >= (if (k.both) 1 else 2)
            }
            .filterNot { k -> (k.from + k.to).any { id -> lines.any { it.id == id && it.entry } } }
        val page = assemble(lines, tables, alone, regions, links, drawn, boxes.map { it.second }, h, w, input.rows().toFloat(), version)
        listOf(gray, ink).forEach { it.release() }
        if (clean !== bgr) clean.release()
        val words = page.words.map { q ->
            val z = if (skew != 0f) turn(q, input, -skew) else q
            z.copy(l = z.l / w, t = z.t / w, r = z.r / w, b = z.b / w)
        }
        if (bgr !== input) bgr.release()
        return page.copy(words = words)
    }

    /**
     * عنوان عربي خطه بلا جدول حروف: مرسوم على الصفحة وغائب عن نصها («مشكلة الدراسة»). سطر حبر بلا نص بين سطرين من العمود نفسه
     * يُقرأ من الصورة. ما في الصور والأشكال لا يُقرأ.
     */
    private fun unsaid(bgr: Mat, ink: Mat, lines: MutableList<RLine>, skip: List<Bx>, h: Float) {
        if (lines.sumOf { l -> l.words.count { ArabicLayer.letters(it.text) > 0 } } < 40) return
        val m = ink.clone()
        val black = Scalar(0.0)
        for (b in lines.flatMap { l -> l.words.map { Bx(it.l, it.t, it.r, it.b) } + l.box } + skip) b.grow(0.2f * h).let { Imgproc.rectangle(m, Point(it.l.toDouble(), it.t.toDouble()), Point(it.r.toDouble(), it.b.toDouble()), black, -1) }
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(max(3.0, 0.9 * h), 3.0))
        Imgproc.dilate(m, m, kernel)
        val stats = Mat()
        val lab = Mat()
        val ce = Mat()
        val n = Imgproc.connectedComponentsWithStats(m, lab, stats, ce, 8, CvType.CV_32S)
        val found = (1 until n).map { i ->
            val x = stats.get(i, 0)[0].toFloat()
            val y = stats.get(i, 1)[0].toFloat()
            Bx(x + 0.45f * h, y, x + stats.get(i, 2)[0].toFloat() - 0.45f * h, y + stats.get(i, 3)[0].toFloat())
        }.filter { it.w > 2.5f * h && it.h in 0.7f * h..2.4f * h }
        listOf(m, kernel, stats, lab, ce).forEach { it.release() }
        if (found.size > 14) return
        for (b in found) {
            // فوقه وتحته كلام من عموده
            fun column(l: RLine) = l.words.size >= 3 && min(l.box.r, b.r) - max(l.box.l, b.l) > 0.8f * b.w && l.box.w > b.w
            // (أو عنوان آخر مثله)
            fun beside(o: Bx) = o !== b && min(o.r, b.r) - max(o.l, b.l) > 0.4f * min(o.w, b.w)
            val near = -0.3f * h..3.5f * h
            val below = lines.any { column(it) && it.box.t - b.b in near }
            val above = lines.any { column(it) && b.t - it.box.b in near }
            if (!below && !above || !below && found.none { beside(it) && it.t - b.b in near } || !above && found.none { beside(it) && b.t - it.b in near }) continue
            val t = nets.tight(ink, b.pad(0.3f * h, 0.1f * h)) ?: continue
            val s = nets.readLine(bgr, ink, t)
            val text = s.words.joinToString(" ") { it.first }
            if (s.conf < 0.85f || ArabicLayer.letters(text) < 5 || ArabicLayer.letters(text) < 0.7f * text.count { !it.isWhitespace() }) continue
            lines.add(RLine(s.words.map { (q, x) -> RichWord(q, x.start, t.t, x.endInclusive, t.b, 0, 0) }, t, true))
        }
    }

    private fun MutableList<RLine>.replaceEach(f: (RLine) -> RLine?) {
        val n = mapNotNull(f)
        clear()
        addAll(n)
    }

    // ---------- الصورة ----------

    /** ميل الأسطر بدقة: الزاوية التي يصير عندها توزيع الحبر على الأسطر أوضح ما يكون، قريبًا من التقدير الأول أو من الصفر. */
    private fun lineAngle(m: Mat, guess: Float): Float {
        val small = Mat()
        val k = 900.0 / m.cols()
        Imgproc.resize(m, small, Size(900.0, m.rows() * k), 0.0, 0.0, Imgproc.INTER_AREA)
        Imgproc.cvtColor(small, small, Imgproc.COLOR_BGR2GRAY)
        val ink = RichArrows.ink(small)
        val w = ink.cols()
        val h = ink.rows()
        val px = ByteArray(w * h)
        ink.get(0, 0, px)
        val at = px.indices.filter { px[it].toInt() != 0 }.let { p -> if (p.size > 60000) p.filterIndexed { i, _ -> i % (p.size / 60000 + 1) == 0 } else p }.toIntArray()
        small.release()
        ink.release()
        if (at.size < 200) return 0f
        fun sharp(deg: Float): Double {
            val t = kotlin.math.tan(Math.toRadians(deg.toDouble())).toFloat()
            val pad = (w * abs(t)).toInt() + 2
            val c = IntArray(h + 2 * pad)
            for (p in at) c[(p / w - (p % w) * t).toInt() + pad]++
            var sum = 0.0
            for (i in 1 until c.size) sum += (c[i] - c[i - 1]).toDouble().let { it * it }
            return sum
        }
        var best = 0f
        var top = sharp(0f) * 1.03
        var a = min(0f, guess) - 1f
        while (a <= max(0f, guess) + 1f) {
            val v = sharp(a)
            if (v > top) { top = v; best = a }
            a += 0.1f
        }
        return best
    }

    private fun rotate(m: Mat, deg: Float): Mat {
        val r = Imgproc.getRotationMatrix2D(Point(m.cols() / 2.0, m.rows() / 2.0), deg.toDouble(), 1.0)
        return Mat().also { Imgproc.warpAffine(m, it, r, m.size(), Imgproc.INTER_LINEAR, Core.BORDER_CONSTANT, Scalar(255.0, 255.0, 255.0)) }
    }

    /** ينقل مستطيل كلمة مع تدوير الصفحة (المركز يدور والحجم يبقى). */
    private fun turn(q: RichWord, m: Mat, deg: Float): RichWord {
        val a = Math.toRadians(deg.toDouble())
        val cx = m.cols() / 2f
        val cy = m.rows() / 2f
        val x = q.cx - cx
        val y = q.cy - cy
        val nx = (cos(a) * x + sin(a) * y).toFloat() + cx
        val ny = (-sin(a) * x + cos(a) * y).toFloat() + cy
        return q.copy(l = q.l + nx - q.cx, r = q.r + nx - q.cx, t = q.t + ny - q.cy, b = q.b + ny - q.cy)
    }

    /** إضاءة غير متساوية (صورة بالهاتف): تُقسم الصورة على خلفيتها. الصفحات النظيفة لا تُمس. */
    private fun flatten(bgr: Mat): Mat {
        val g = Mat()
        Imgproc.cvtColor(bgr, g, Imgproc.COLOR_BGR2GRAY)
        val s = Mat()
        Imgproc.resize(g, s, Size(g.cols() / 8.0, g.rows() / 8.0), 0.0, 0.0, Imgproc.INTER_AREA)
        val k = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(15.0, 15.0))
        Imgproc.dilate(s, s, k)
        Imgproc.GaussianBlur(s, s, Size(15.0, 15.0), 0.0)
        val mm = Core.minMaxLoc(s)
        g.release()
        if (mm.minVal > 235 || mm.maxVal - mm.minVal < 12 || mm.minVal < 40) {
            s.release()
            return bgr
        }
        val bg = Mat()
        Imgproc.resize(s, bg, bgr.size(), 0.0, 0.0, Imgproc.INTER_LINEAR)
        val bg3 = Mat()
        Imgproc.cvtColor(bg, bg3, Imgproc.COLOR_GRAY2BGR)
        val out = Mat()
        Core.divide(bgr, bg3, out, 250.0)
        listOf(s, bg, bg3).forEach { it.release() }
        return out
    }

    // ---------- الأسطر ----------

    private fun imageLines(clean: Mat, ink: Mat, found: List<Bx>, base: List<RichWord>, out: MutableList<RLine>, exact: Boolean = false) {
        val boxes = found.filter { it.w > 6 && it.h > 8 }
        if (boxes.isEmpty()) return
        val h = boxes.map { it.h }.sorted().let { it[it.size / 2] }
        // خطوط الجداول والمربعات تُمسح من نسخة القراءة، كي لا تدخل في قص السطر
        val hz = Mat()
        val vt = Mat()
        Imgproc.morphologyEx(ink, hz, Imgproc.MORPH_OPEN, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0 * h, 1.0)))
        Imgproc.morphologyEx(ink, vt, Imgproc.MORPH_OPEN, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(1.0, 1.6 * h)))
        // صفحة فيها صور بنص دقيق: ارتفاع السطر الوسيط صغير، فتبدو سيقان حروف العنوان الكبير خطوطًا. يُقاس كل خط بسطره
        val large = boxes.filter { it.h > 1.2f * h }
        if (large.isNotEmpty()) {
            keepLetters(hz, large) { b, c -> c.width < 3f * b.h }
            keepLetters(vt, large) { b, c -> c.height < 1.6f * b.h }
        }
        Core.bitwise_or(hz, vt, hz)
        Imgproc.dilate(hz, hz, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(5.0, 5.0)))
        val text = ink.clone()
        text.setTo(Scalar(0.0), hz)
        val img = clean.clone()
        img.setTo(Scalar(255.0, 255.0, 255.0), hz)

        val used = BooleanArray(base.size)
        for (bx in boxes) {
            val t = nets.tight(text, bx) ?: continue
            if (t.h < 0.2f * h) continue
            val r = nets.readLine(img, text, t)
            val mine = base.indices.filter { !used[it] && bx.has(base[it].cx, base[it].cy) }
            val arabic = r.arabic >= 1 && r.conf >= 0.55f && r.arabic * 3 >= r.latin
            val seen = mine.map { base[it] }
            mine.forEach { used[it] = true }
            var words = when {
                arabic && exact -> placed(r.words.map { (q, x) -> RichWord(ArabicLayer.whole(q), x.start, bx.t, x.endInclusive, bx.b, 0, 0) }, seen)
                arabic -> numbers(r.words.map { (q, x) -> RichWord(ArabicLayer.whole(latinFix(q, x, seen)), x.start, bx.t, x.endInclusive, bx.b, 0, 0) }, seen, img, text, false)
                seen.isNotEmpty() -> numbers(seen, r.words.map { (q, x) -> RichWord(q, x.start, bx.t, x.endInclusive, bx.b, 0, 0) }, img, text, true)
                r.conf >= 0.6f -> r.words.map { (q, x) -> RichWord(q, x.start, bx.t, x.endInclusive, bx.b, 0, 0) }
                else -> emptyList()
            }
            if (arabic) words = dropped(words, img, text, t)
            // رأس سهم أو جزء خط ظنه الكاشف نصًا: حرف واحد متصل بخط يمتد خارج المستطيل
            if (words.sumOf { it.text.length } <= 2 && partOfDrawing(ink, bx, t)) continue
            if (words.isNotEmpty()) out.add(RLine(words, bx, arabic, t))
        }
        listOf(hz, vt, text, img).forEach { it.release() }
        // كلمات رأتها القراءة العادية خارج كل سطر مكشوف
        base.indices.filter { !used[it] && base[it].text.count { c -> c.isLetterOrDigit() } >= 2 }.groupBy { base[it].line }.values.forEach { g ->
            val ws = g.map { base[it] }
            val bx = Bx.of(ws.map { Bx(it.l, it.t, it.r, it.b) })
            if (found.none { it.inter(bx) > 0.3f * bx.area }) out.add(RLine(ws, bx, false))
        }
    }

    /** «المادة 400 من»: قراءة السطر العربي تُسقط الرقم أحيانًا، وحبره باقٍ في فراغ بين كلمتين. يُقرأ وحده مرتين. */
    private fun dropped(words: List<RichWord>, img: Mat, ink: Mat, line: Bx): List<RichWord> {
        val s = words.sortedBy { it.l }
        val h = line.h
        val out = ArrayList<RichWord>()
        val loose = HashSet<RichWord>()
        for ((p, q) in s.zipWithNext()) {
            if (q.l - p.r < 0.75f * h) continue
            val gap = nets.tight(ink, Bx(p.r, line.t, q.l, line.b)) ?: continue
            if (gap.w < 0.3f * h || gap.h < 0.35f * h) continue
            val c = Bx(max(p.r, gap.l - 0.12f * h), line.t, min(q.l, gap.r + 0.12f * h), line.b)
            val a = nets.readNumber(img, ink, c)
            val b = nets.readLine(img, ink, gap).words.joinToString("") { it.first }
            fun core(t: String) = t.filter { it.isDigit() || it == '.' || it == ',' || it == '/' || it == '-' }.trim('.', ',', '-', '/')
            val n = core(a)
            if (n.none { it.isDigit() } || n.length > 9 || a.any { it.isLetter() }) continue
            val sure = core(b) == n
            if (!sure && n.length == 1) continue
            val round = (a + b).count { it in "()" } >= 2
            out.add(RichWord((if ('±' in a + b) "±$n" else n).let { if (round) "($it)" else it }, gap.l, q.t, gap.r, q.b, 0, 0, doubt = !sure))
            // قوس الرقم وحده قُرئ كلمة
            if (round) loose += listOf(p, q).filter { it.text == "(" || it.text == ")" }
        }
        return if (out.isEmpty()) words else (s - loose + out).sortedBy { it.l }
    }

    /** أرقام الملف وإنجليزيّه مكان ما قُرئ في مواضعها من السطر العربي. */
    private fun placed(read: List<RichWord>, sure: List<RichWord>): List<RichWord> {
        if (sure.isEmpty()) return read
        fun over(a: RichWord, b: RichWord) = min(a.r, b.r) - max(a.l, b.l)
        fun arabic(w: RichWord) = w.text.count { RichText.isArabic(it) && it.isLetter() }
        fun bare(t: String) = t.filter { it.isLetterOrDigit() }.lowercase()
        fun same(a: String, b: String) = b.filter { it in '\u0621'..'\u064A' && it != 'و' }.let { it.length >= 2 && it in a }
        // موضع الكلمة في الملف خطأ أحيانًا (سطر من لغتين): في مكانها كلمة عربية واضحة، أو قُرئت هي نفسها في مكان آخر
        val good = sure.filter { q ->
            val under = read.filter { over(it, q) > 0.5f * min(q.r - q.l, it.r - it.l) }
            under.none { arabic(it) >= 3 && it.text.none { c -> c.isDigit() } && over(it, q) > 0.6f * (it.r - it.l) && !same(it.text, q.text) } &&
                (q.text.none { it in 'a'..'z' || it in 'A'..'Z' } || read.none { it !in under && bare(it.text) == bare(q.text) })
        }
        val rest = read.filter { w ->
            val hit = good.filter { over(w, it) > 0f }
            hit.isEmpty() || hit.sumOf { over(w, it).toDouble() } < 0.5f * (w.r - w.l) || arabic(w) > hit.sumOf { arabic(it) } + 3
        }.map { w ->
            // رقم التصق بكلمة عربية وهو نفسه رقم الملف: يبقى حرفها وحده
            val d = w.text.filter { it.isDigit() }
            if (d.isEmpty() || arabic(w) == 0 || d !in good.filter { over(w, it) > 0f }.sortedByDescending { it.r }.joinToString("") { it.text.filter { c -> c.isDigit() } }) w
            else w.copy(text = w.text.replace(Regex("و?[0-9][0-9.,]*"), "").trim('(', ')', '.', ','))
        }.filter { it.text.isNotEmpty() }
        return (rest + good.map { q ->
            val seen = read.filter { it.cx > q.l && it.cx < q.r }.sortedByDescending { it.r }.joinToString("") { it.text }
            q.copy(text = ArabicLayer.unit(q.text, seen), t = read[0].t, b = read[0].b, line = 0)
        }).sortedBy { it.l }
    }

    private fun unknown(c: Char) = c < ' ' || c == '\uFFFD'

    /** «O?cer»: أحرف ملتصقة بلا نص في الملف، تُعرف من صورة الكلمة. */
    private fun joined(bgr: Mat, ink: Mat, w: RichWord): String {
        val t = w.text
        if (t.count { it in 'a'..'z' || it in 'A'..'Z' } < 2 || t.any { it.code >= 0x590 && it != '\uFFFD' }) return t.filterNot { it < ' ' }
        val bx = Bx(w.l, w.t, w.r, w.b)
        val got = nets.tight(ink, bx.pad(bx.h * 0.15f, bx.h * 0.12f))?.let { nets.readLine(bgr, ink, it) }?.words?.joinToString("") { it.first } ?: ""
        val shape = Regex(t.map { if (unknown(it)) "(ffi|ffl|ff|fi|fl|ft|tt|ti|tf|Th)" else Regex.escape(it.toString()) }.joinToString(""), RegexOption.IGNORE_CASE)
        val m = shape.find(got) ?: return t.filterNot(::unknown)
        var k = 0
        return buildString { for (c in t) append(if (unknown(c)) m.groupValues[++k] else c) }
    }

    private val tied = "ffi|ffl|ff|fi|fl|ft|tt|ti|tf|ty|fy|tty|Th"

    /** «certi» و«Je»: أحرف ملتصقة لا يذكرها الملف أصلًا، يدل عليها حبر ملاصق للكلمة بلا نص. لا يُقبل إلا ما يكمل الكلمة نفسها. */
    private fun ligatures(bgr: Mat, ink: Mat, base: List<RichWord>): List<RichWord> {
        fun latin(q: RichWord) = q.text.any { it in 'a'..'z' || it in 'A'..'Z' } && q.text.none { it.code >= 0x590 }
        if (base.none(::latin)) return base
        val wide = ink.cols()
        val px = ByteArray(ink.rows() * wide).also { ink.get(0, 0, it) }
        val gone = HashSet<RichWord>()
        val made = HashMap<RichWord, RichWord>()
        var tries = 0
        for (row in base.groupBy { it.line }.values.map { g -> g.sortedBy { it.l } }) for ((i, q) in row.withIndex()) {
            if (q in gone || !latin(q) || !q.text.last().isLetter()) continue
            // نص قراءة آلية قديمة: الحبر الزائد كثير ولا تفسير له
            if (tries >= 10 && made.size * 3 < tries) break
            val hh = q.b - q.t
            val next = row.getOrNull(i + 1)
            val to = min(q.r + 1.3f * hh, next?.l ?: Float.MAX_VALUE)
            if (hh < 8f || to - q.r < 0.28f * hh || to >= ink.cols()) continue
            // عمود حبر في وسط ارتفاع السطر
            fun dark(x: Int) = (0 until 24).any { k -> px[(q.t + hh * (0.22f + 0.5f * k / 24)).toInt().coerceIn(0, ink.rows() - 1) * wide + x].toInt() != 0 }
            val from = q.r.toInt() + 1
            if ((from..(q.r + 0.16f * hh).toInt()).none(::dark)) continue
            var end = from
            var blank = 0
            var x = from
            while (x < to.toInt() && blank < 0.16f * hh) {
                if (dark(x)) { end = x; blank = 0 } else blank++
                x++
            }
            if (end - q.r < 0.25f * hh || end - q.r > 1.15f * hh) continue
            val rest = next?.takeIf { it.l - end < 0.16f * hh && latin(it) && it.text[0].isLowerCase() }
            tries++
            val bx = Bx(q.l, q.t, rest?.r ?: end.toFloat(), q.b)
            val got = nets.tight(ink, bx.pad(hh * 0.1f, hh * 0.08f))?.let { nets.readLine(bgr, ink, it) }?.words?.joinToString("") { it.first } ?: continue
            val m = Regex(Regex.escape(q.text) + "(" + tied + ")" + if (rest != null) Regex.escape(rest.text) else "").find(got) ?: continue
            made[q] = q.copy(text = q.text + m.groupValues[1] + (rest?.text ?: ""), r = bx.r)
            if (rest != null) gone.add(rest)
        }
        // «me» و«on»: الأحرف الساقطة في أول الكلمة («time»)
        if (made.isNotEmpty() || tries < 10) for (row in base.groupBy { it.line }.values.map { g -> g.sortedBy { it.l } }) for ((i, q) in row.withIndex()) {
            if (q in gone || q in made || !latin(q) || !q.text[0].isLowerCase() || q.text.any(::unknown)) continue
            if (tries >= 20 && made.size * 3 < tries) break
            val hh = q.b - q.t
            val from = max(q.l - 1.3f * hh, row.getOrNull(i - 1)?.let { (made[it] ?: it).r } ?: 0f)
            if (hh < 8f || q.l - from < 0.28f * hh || q.l >= ink.cols()) continue
            fun dark(x: Int) = (0 until 24).any { k -> px[(q.t + hh * (0.22f + 0.5f * k / 24)).toInt().coerceIn(0, ink.rows() - 1) * wide + x].toInt() != 0 }
            val near = q.l.toInt() - 1
            if (((q.l - 0.16f * hh).toInt().coerceAtLeast(0)..near).none(::dark)) continue
            var end = near
            var blank = 0
            var x = near
            while (x > from.toInt() && blank < 0.16f * hh) {
                if (dark(x)) { end = x; blank = 0 } else blank++
                x--
            }
            if (q.l - end < 0.25f * hh || q.l - end > 1.15f * hh) continue
            tries++
            val got = nets.tight(ink, Bx(end.toFloat(), q.t, q.r, q.b).pad(hh * 0.1f, hh * 0.08f))?.let { nets.readLine(bgr, ink, it) }?.words?.joinToString("") { it.first } ?: continue
            val m = Regex("^(" + tied + ")" + Regex.escape(q.text)).find(got) ?: continue
            made[q] = q.copy(text = m.groupValues[1] + q.text, l = end.toFloat())
        }
        return if (made.isEmpty()) base else base.filter { it !in gone }.map { made[it] ?: it }
    }

    /** «1 4 T H   M A R C H»: حروف متباعدة للزينة تعود كلمات. */
    private fun spelled(base: List<RichWord>): List<RichWord> {
        var out = base
        for (row in base.groupBy { it.line }.values.map { g -> g.sortedBy { it.l } }) {
            var i = 0
            while (i < row.size) {
                var j = i
                while (j + 1 < row.size && row[j].text.length == 1 && row[j + 1].text.length == 1 && row[j + 1].l - row[j].r < 1.6f * (row[j].b - row[j].t)) j++
                val run = row.subList(i, j + 1)
                if (run.size >= 7 && (run.count { it.text[0].isLetter() } >= 4 || run.size >= 9 && run.any { it.text == ":" }) && run.none { RichText.isArabic(it.text[0]) }) {
                    val gaps = run.zipWithNext { p, q -> q.l - p.r }
                    val usual = gaps.sorted()[gaps.size / 2]
                    val parts = arrayListOf(arrayListOf(run[0]))
                    for ((k, q) in run.drop(1).withIndex()) {
                        if (gaps[k] > usual * 1.5f + 0.08f * (q.b - q.t)) parts.add(arrayListOf())
                        parts.last().add(q)
                    }
                    if (parts.any { it.size >= 3 }) out = out - run.toSet() + parts.map { p -> p[0].copy(text = p.joinToString("") { it.text }, r = p.last().r, t = p.minOf { it.t }, b = p.maxOf { it.b }) }
                }
                i = j + 1
            }
        }
        return out
    }

    /** أرقام صفحات الفهرس في طرف السطر، بعيدة عن عناوينها: تعود كل واحدة إلى سطرها. */
    private fun contents(lines: MutableList<RLine>, h: Float) {
        val nums = lines.filter { it.words.size == 1 && it.text.length <= 4 && it.text.all { c -> c in '0'..'9' } }
        if (nums.size < 4) return
        val done = ArrayList<RLine>()
        for (n in nums) {
            if (done.any { it === n }) continue
            val col = nums.filter { done.none { d -> d === it } && abs(it.box.r - n.box.r) < 0.8f * h }.sortedBy { it.box.cy }
            val v = col.map { it.text.toInt() }
            if (col.size < 4 || v.first() == v.last() || v.zipWithNext().any { (a, b) -> b < a }) continue
            // في السطر عنوان واحد لا غير، وكلها في جهة واحدة من الأرقام
            val pairs = col.mapNotNull { q ->
                lines.filter { o -> o !== q && min(o.box.b, q.box.b) - max(o.box.t, q.box.t) > 0.4f * min(o.box.h, q.box.h) }
                    .singleOrNull()?.takeIf { o -> o.text.count { it.isLetter() } >= 3 }?.let { q to it }
            }
            if (pairs.size < 0.8f * col.size || pairs.map { (q, o) -> o.box.r <= q.box.l }.distinct().size != 1) continue
            for ((q, o) in pairs) {
                val ws = (o.words + q.words).sortedBy { it.l }
                val at = lines.indexOf(o)
                if (at < 0) continue
                lines[at] = RLine(ws, Bx.of(ws.map { Bx(it.l, it.t, it.r, it.b) }), o.arabic, o.inkBox).also { it.entry = true }
                lines.remove(q)
                done.add(q)
            }
        }
    }

    /**
     * يقارن كل رقم في القراءة المعتمدة بالقراءة الأخرى للموضع نفسه («41» و«4.1»). عند الخلاف تحسم قراءة ثالثة مكبّرة،
     * وإن لم توافق الأخرى حرفيًا يبقى الرقم كما قُرئ.
     * @param split القراءة الأخرى تعرف الفراغ حول الشرطة: «16 - 12» ثلاث كلمات، فيصح اتجاه المدى في السطر العربي.
     */
    private fun numbers(main: List<RichWord>, other: List<RichWord>, img: Mat, ink: Mat, split: Boolean): List<RichWord> {
        fun plain(s: String) = s.replace('–', '-').replace('−', '-').replace('،', ',').replace('٫', '.').trimEnd('.', ',', ':')
        fun number(s: String) = s.any { it.isDigit() } && s.none { it.isLetter() }
        return main.flatMap { w ->
            if (!number(w.text)) return@flatMap listOf(w)
            val same = other.filter { it.cx > w.l && it.cx < w.r }.sortedBy { it.l }
            // كلمة أخرى تمتد خارج هذا الرقم ليست قراءة له
            if (same.isEmpty() || same.any { q -> q.r - q.l > 1.3f * (w.r - w.l) || q.text.any { it.isLetter() } }) return@flatMap listOf(w)
            val b = plain(same.joinToString("") { it.text })
            val agree = b == plain(w.text)
            if (!agree) {
                if (b.none { it.isDigit() }) return@flatMap listOf(w)
                val third = plain(nets.readNumber(img, ink, Bx(w.l, w.t, w.r, w.b)))
                // ثلاث قراءات مختلفة: يبقى الرقم كما قُرئ ويُنبَّه المستخدم إليه
                if (third != b) return@flatMap listOf(w.copy(doubt = third != plain(w.text)))
            }
            when {
                split && same.size == 3 && same[1].text in "-–−" && number(same[0].text) && number(same[2].text) ->
                    same.map { it.copy(t = w.t, b = w.b, line = w.line) }
                agree -> listOf(w)
                else -> listOf(w.copy(text = b))
            }
        }
    }

    /** سماكة خط كل سطر نسبةً إلى ارتفاعه: بها يُعرف السطر الغامق. */
    private fun weigh(gray: Mat, lines: List<RLine>) {
        val bold = RichArrows.ink(gray, 32.0)
        val thin = Mat()
        Imgproc.erode(bold, thin, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0)))
        for (ln in lines) {
            // كل كلمة وحدها والوسيط: خط تحت بعض الكلمات أو زخرفة خلفها لا يغيّر الحكم
            ln.weight = ln.words.filter { it.text.count { c -> c.isLetterOrDigit() } >= 2 }.mapNotNull { q ->
                val c = clipTo(Bx(q.l, q.t, q.r, q.b), 0, 0, bold)
                val a = Core.countNonZero(bold.submat(c))
                // كتابة فاتحة على خلفية داكنة: المحسوب خلفيتها
                if (a > 0.45f * c.area()) return@mapNotNull null
                val inner = Core.countNonZero(thin.submat(c))
                2f * a / max(1, a - inner) / (q.b - q.t)
            }.sorted().let { if (it.isEmpty()) 0f else it[it.size / 2] }
        }
        bold.release()
        thin.release()
        // الغامق بالمقارنة بسطور الصفحة العادية؛ صفحة كلها غامقة لا يميّز فيها شيئًا
        val ws = lines.filter { it.weight > 0f }.map { it.weight }.sorted()
        if (ws.size < 3) return
        val normal = ws[ws.size / 4]
        for (ln in lines) ln.strong = ln.weight > 1.28f * normal && ln.weight > 0.115f
    }

    /** يزيل من قناع الخطوط ما هو جزء من حرف في سطر كبير. */
    private fun keepLetters(mask: Mat, boxes: List<Bx>, letter: (Bx, org.opencv.core.Rect) -> Boolean) {
        val lab = Mat()
        val st = Mat()
        val ce = Mat()
        val n = Imgproc.connectedComponentsWithStats(mask, lab, st, ce, 8, CvType.CV_32S)
        for (i in 1 until n) {
            val r = org.opencv.core.Rect(st.get(i, 0)[0].toInt(), st.get(i, 1)[0].toInt(), st.get(i, 2)[0].toInt(), st.get(i, 3)[0].toInt())
            val cx = r.x + r.width / 2f
            val cy = r.y + r.height / 2f
            if (boxes.none { it.has(cx, cy) && letter(it, r) }) continue
            val part = Mat()
            Core.compare(lab.submat(r), Scalar(i.toDouble()), part, Core.CMP_EQ)
            mask.submat(r).setTo(Scalar(0.0), part)
            part.release()
        }
        listOf(lab, st, ce).forEach { it.release() }
    }

    private fun clipTo(b: Bx, x: Int, y: Int, m: Mat): org.opencv.core.Rect {
        val l = (b.l.toInt() - x).coerceIn(0, m.cols() - 1)
        val t = (b.t.toInt() - y).coerceIn(0, m.rows() - 1)
        return org.opencv.core.Rect(l, t, b.w.toInt().coerceIn(1, m.cols() - l), b.h.toInt().coerceIn(1, m.rows() - t))
    }

    private fun partOfDrawing(ink: Mat, bx: Bx, own: Bx): Boolean {
        val g = bx.grow(bx.h)
        val x = g.l.toInt().coerceIn(0, ink.cols() - 2)
        val y = g.t.toInt().coerceIn(0, ink.rows() - 2)
        val r = org.opencv.core.Rect(x, y, (g.w.toInt()).coerceIn(2, ink.cols() - x), (g.h.toInt()).coerceIn(2, ink.rows() - y))
        val lab = Mat()
        val st = Mat()
        val ce = Mat()
        val n = Imgproc.connectedComponentsWithStats(ink.submat(r), lab, st, ce, 8, CvType.CV_32S)
        var res = false
        for (i in 1 until n) {
            val b = Bx((st.get(i, 0)[0] + x).toFloat(), (st.get(i, 1)[0] + y).toFloat(), (st.get(i, 0)[0] + st.get(i, 2)[0] + x).toFloat(), (st.get(i, 1)[0] + st.get(i, 3)[0] + y).toFloat())
            if (b.inter(bx) <= 0f) continue
            val out = max(max(bx.l - b.l, b.r - bx.r), max(bx.t - b.t, b.b - bx.b))
            if (out > 0.4f * bx.h) res = true
        }
        // خط جدول قريب ليس جزءًا من الحرف: يجب أن يمر الخط بحبر الكلمة نفسها
        if (res) {
            val inner = clipTo(own, x, y, lab)
            val px = IntArray(inner.width * inner.height)
            lab.submat(inner).clone().get(0, 0, px)
            res = px.toHashSet().any { i ->
                i > 0 && max(max(bx.l - x - st.get(i, 0)[0].toFloat(), st.get(i, 0)[0].toFloat() + st.get(i, 2)[0].toFloat() - (bx.r - x)),
                    max(bx.t - y - st.get(i, 1)[0].toFloat(), st.get(i, 1)[0].toFloat() + st.get(i, 3)[0].toFloat() - (bx.b - y))) > 0.4f * bx.h
            }
        }
        listOf(lab, st, ce).forEach { it.release() }
        return res
    }

    /** كلمة إنجليزية داخل سطر عربي: قراءة ML Kit لها أدق، إن كانت للكلمة نفسها. */
    private fun latinFix(t: String, x: ClosedFloatingPointRange<Float>, seen: List<RichWord>): String {
        if (t.count { it.isLetter() } < 3 || t.any { RichText.isArabic(it) }) return t
        // علامة ظهرت على يسار الكلمة هي بعدها في السطر العربي
        val tail = t.takeWhile { it in ".,:" }
        if (tail.isNotEmpty()) return latinFix(t.drop(tail.length), x, seen).let { if (it.last() in ".,:") it else it + tail }
        val m = seen.filter { min(it.r, x.endInclusive) - max(it.l, x.start) > 0.6f * max(it.r - it.l, x.endInclusive - x.start) }.maxByOrNull { it.text.length } ?: return t
        return if (distance(m.text.lowercase(), t.lowercase()) <= 0.34f * max(m.text.length, t.length)) m.text else t
    }

    private fun distance(a: String, b: String): Int {
        var p = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val c = IntArray(b.length + 1)
            c[0] = i
            for (j in 1..b.length) c[j] = min(min(c[j - 1], p[j]) + 1, p[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            p = c
        }
        return p[b.length]
    }

    /** نص الملف: السطر الواحد قد يضم عمودين متقابلين، فيُقسم عند كل فراغ كبير. */
    private fun typedLines(base: List<RichWord>, out: MutableList<RLine>) {
        val rows = base.groupBy { it.line }.values.map { g -> g.sortedBy { it.l } }
        class Gap(val l: Float, val r: Float, val y: Float)
        val wide = ArrayList<Gap>()
        for (s in rows) {
            var right = s[0].r
            for ((p, q) in s.zipWithNext()) {
                if (q.l - right > 1.1f * min(q.b - q.t, p.b - p.t)) wide.add(Gap(right, q.l, q.cy))
                right = max(right, q.r)
            }
        }
        // سطر في عمود يكاد يلامس العمود المجاور: الفراغ نفسه واسع في أسطر قريبة ولا تقطعه كلمة منها
        fun gutter(l: Float, r: Float, y: Float, hh: Float): Boolean {
            val x = (l + r) / 2f
            val near = wide.count { x > it.l && x < it.r && abs(it.y - y) < 8f * hh && abs(it.y - y) > 0.5f * hh }
            return near >= 2 && base.none { x > it.l && x < it.r && abs(it.cy - y) < 4f * hh }
        }
        // فراغ واسع وسط سطر، وكلمات السطرين المجاورين تعبر مكانه: سطر مشدود لا عمودان
        fun crossed(l: Float, r: Float, y: Float, hh: Float, even: Boolean): Boolean {
            val x = (l + r) / 2f
            if (r - l > 3.2f * hh || wide.any { x > it.l && x < it.r && abs(it.y - y) < 4f * hh && abs(it.y - y) > 0.5f * hh }) return false
            val over = base.filter { x > it.l && x < it.r && abs(it.cy - y) < 3.4f * hh && abs(it.cy - y) > 0.5f * hh && it.text.any { c -> c.isLetter() } }
            return over.map { it.line }.distinct().size >= 2 && (over.any { it.cy < y } && over.any { it.cy > y } || over.size >= 3) || even && over.any { abs(it.cy - y) < 1.9f * hh }
        }
        // العمودان المتقابلان أولًا، كي يُنظر إلى سطر كل عمود وحده
        val segs = rows.flatMap { s ->
            val parts = arrayListOf(arrayListOf(s[0]))
            for (q in s.drop(1)) {
                val p = parts.last().maxByOrNull { it.r }!!
                val hh = min(q.b - q.t, p.b - p.t)
                if (q.l - p.r > 0.45f * hh && gutter(p.r, q.l, q.cy, hh)) parts.add(arrayListOf())
                parts.last().add(q)
            }
            parts
        }
        // أسطر متصلة بلا فراغ واسع: بها يُعرف عرض الفقرة
        // (أو واسعة قليلًا متساوية كلها: سطر مشدود بدوره)
        val solid = segs.filter { s ->
            val gaps = s.zipWithNext { p, q -> (q.l - p.r) / min(q.b - q.t, p.b - p.t) }
            s.size >= 4 && (gaps.all { it <= 1.1f } || s.size >= 5 && gaps.max() <= 1.6f && gaps.max() < 1.35f * gaps.min())
        }
            .map { s -> Bx.of(s.map { Bx(it.l, it.t, it.r, it.b) }) }
        // سطر قليل الكلمات شُدّ إلى حافتي الفقرة: فراغاته واسعة لكنها متساوية، وفوقه أو تحته سطر بالحافتين نفسيهما
        fun stretched(s: List<RichWord>): Boolean {
            if (s.size < 2 || s.count { q -> q.text.count { it.isLetter() } >= 2 } < 0.6f * s.size) return false
            val gaps = s.zipWithNext { p, q -> q.l - p.r }
            if (gaps.max() > 1.7f * max(1f, gaps.min())) return false
            val hh = s.map { it.b - it.t }.sorted()[s.size / 2]
            val l = s.first().l
            val r = s.maxOf { it.r }
            val y = s.map { it.cy }.average().toFloat()
            // كلمات كثيرة بفراغ واحد تمامًا: يكفي أن حافتيها حافتا الفقرات القريبة
            val reach = if (s.size >= 4 && gaps.max() < 1.15f * gaps.min()) 9f else 2.6f
            return solid.any { abs(it.cy - y) in 0.5f * hh..reach * hh && abs(it.r - r) < 0.5f * hh && it.l < l + 0.5f * hh && it.l > l - 3f * hh }
        }
        for (s in segs) {
            if (stretched(s)) {
                out.add(RLine(s, Bx.of(s.map { Bx(it.l, it.t, it.r, it.b) }), RichText.isRtl(s)))
                continue
            }
            // فراغات كثيرة متساوية: سطر مشدود، ويكفيه سطر مجاور واحد يعبرها
            val even = s.size >= 4 && s.zipWithNext { p, q -> q.l - p.r }.let { g -> g.min() > 0f && g.max() < 1.35f * g.min() } && s.count { q -> q.text.count { it.isLetter() } >= 2 } >= s.size - 1
            var cur = arrayListOf(s[0])
            fun flush() = out.add(RLine(cur, Bx.of(cur.map { Bx(it.l, it.t, it.r, it.b) }), RichText.isRtl(cur)))
            for (q in s.drop(1)) {
                val p = cur.maxByOrNull { it.r }!!
                val hh = min(q.b - q.t, p.b - p.t)
                val gap = q.l - p.r
                if (gap > 1.1f * hh && !crossed(p.r, q.l, q.cy, hh, even)) {
                    flush()
                    cur = arrayListOf()
                }
                cur.add(q)
            }
            flush()
        }
        // علامة القائمة قد يفصلها عن نصها فراغ واسع أو خط أصغر: تُضم إلى سطرها
        for (m in out.filter { it.words.size == 1 && (MARK.matches(it.words[0].text) || MIRROR.matches(it.words[0].text)) }) {
            val near = out.filter { o ->
                o !== m && (o.rtl || MARK.matches(m.words[0].text)) && min(o.box.b, m.box.b) - max(o.box.t, m.box.t) > 0.5f * min(o.box.h, m.box.h) && !(o.words.size == 1 && MARK.matches(o.words[0].text))
            }.mapNotNull { o ->
                val gap = if (o.rtl) m.box.l - o.box.r else o.box.l - m.box.r
                if (gap > -0.2f * o.box.h && gap < 3.5f * o.box.h) o to gap else null
            }.minByOrNull { it.second }?.first ?: continue
            val ws = near.words + m.words[0]
            out[out.indexOf(near)] = RLine(ws, Bx.of(ws.map { Bx(it.l, it.t, it.r, it.b) }), near.arabic)
            out.remove(m)
        }
    }

    /** نص الملف نفسه في سطر واحد مستوٍ بلا أس ولا كسر: لا يحتاج إلى قراءة من الصورة. */
    private fun plainRow(box: Bx, lines: List<RLine>): Boolean {
        val q = lines.flatMap { l -> l.words.filter { box.has(it.cx, it.cy) } }
        if (q.isEmpty()) return false
        val hh = q.maxOf { it.b - it.t }
        return q.all { abs(it.b - q[0].b) < 0.12f * hh && it.b - it.t > 0.8f * hh } && box.h < 1.9f * hh &&
            q.none { w -> w.text.any { it in "√∑∫∏" } }
    }

    private fun looksFormula(box: Bx, lines: List<RLine>): Boolean {
        val inside = lines.flatMap { l -> l.words.filter { box.has(it.cx, it.cy) } }
        if (inside.any { q -> q.text.count { RichText.isArabic(it) && it.isLetter() } >= 2 }) return false
        val names = setOf("sin", "cos", "tan", "log", "lim", "max", "min", "exp", "det", "var")
        return inside.count { q -> q.text.length >= 4 && q.text.all { it in 'a'..'z' || it in 'A'..'Z' } && q.text.lowercase() !in names } < 2
    }

    /** نقطة تعداد مرسومة قبل بداية السطر. */
    private fun bulletBefore(ink: Mat, ln: RLine, h: Float): Boolean {
        val first = ln.words.let { if (ln.rtl) it.maxByOrNull { q -> q.r } else it.minByOrNull { q -> q.l } } ?: return false
        if (first.text.length == 1 && first.text[0] in "•●▪◦■·") {
            ln.words = ln.words - first
            return ln.words.isNotEmpty()
        }
        // «a low hill»: أداة التنكير في أول السطر شكل صغير يشبه النقطة
        if (first.text == "a") return false
        // أول شكل من جهة بداية السطر (قد يقع داخل مستطيل السطر أو قبله)
        val edge = if (ln.rtl) ln.inkBox.r else ln.inkBox.l
        val x0 = if (ln.rtl) edge - 1.6f * h else edge - 2f * h
        val rx = x0.toInt().coerceIn(0, ink.cols() - 2)
        val ry = ln.box.t.toInt().coerceIn(0, ink.rows() - 2)
        val r = org.opencv.core.Rect(rx, ry, min((3.6f * h).toInt(), ink.cols() - rx), min(ln.box.h.toInt(), ink.rows() - ry))
        if (r.width < 4 || r.height < 4) return false
        val lab = Mat()
        val st = Mat()
        val ce = Mat()
        val n = Imgproc.connectedComponentsWithStats(ink.submat(r), lab, st, ce, 8, CvType.CV_32S)
        class C(val x: Double, val w: Double, val hh: Double, val a: Double, val cy: Double)
        val cs = (1 until n).map { C(st.get(it, 0)[0], st.get(it, 2)[0], st.get(it, 3)[0], st.get(it, 4)[0], ce.get(it, 1)[0] / r.height) }.filter { it.a >= 6 }
        listOf(lab, st, ce).forEach { it.release() }
        val sorted = if (ln.rtl) cs.sortedByDescending { it.x + it.w } else cs.sortedBy { it.x }
        if (sorted.size < 2) return false
        val c = sorted[0]
        val q = sorted[1]
        val gap = if (ln.rtl) c.x - (q.x + q.w) else q.x - (c.x + c.w)
        val round = c.w in 0.1 * h..0.45 * h && c.hh in 0.1 * h..0.45 * h && c.w / c.hh in 0.7..1.4 && c.a > 0.62 * c.w * c.hh && c.cy in 0.3..0.75
        if (!round || gap < 0.22 * h) return false
        // النقطة نفسها قد تُقرأ حرفًا: تُزال من الكلمة الأولى
        val lead = first.text.trimStart('•', '·', '.', '-', '●', '°', '*')
        if (lead != first.text) ln.words = ln.words.mapNotNull { if (it !== first) it else if (lead.isEmpty()) null else it.copy(text = lead) }
        return ln.words.isNotEmpty()
    }

    // ---------- الجداول ----------

    private class Grid(val box: Bx, val xs: List<Float>, val ys: List<Float>, val cell: Array<IntArray>)

    /** جداول بخطوط مرسومة: الصفوف والأعمدة من الخطوط نفسها، مع الخلايا المدموجة. */
    private fun ruled(ink: Mat, color: Mat?, h: Float): List<Grid> {
        val hz = Mat()
        val vt = Mat()
        Imgproc.morphologyEx(ink, hz, Imgproc.MORPH_OPEN, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(max(25.0, h * 1.6), 1.0)))
        Imgproc.morphologyEx(ink, vt, Imgproc.MORPH_OPEN, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(1.0, max(25.0, h * 1.2))))
        // حدود فاتحة أو مجرد تغيّر في لون الخلفية بين الخلايا
        if (color != null) {
            faintLines(color, hz, true, max(40.0, h * 2.5))
            faintLines(color, vt, false, max(30.0, h * 1.4))
        }
        val k = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(5.0, 5.0))
        Imgproc.dilate(hz, hz, k)
        Imgproc.dilate(vt, vt, k)
        val all = Mat()
        Core.bitwise_or(hz, vt, all)
        val lab = Mat()
        val st = Mat()
        val ce = Mat()
        val n = Imgproc.connectedComponentsWithStats(all, lab, st, ce, 8, CvType.CV_32S)
        val out = ArrayList<Grid>()
        for (i in 1 until n) {
            val x = st.get(i, 0)[0].toInt()
            val y = st.get(i, 1)[0].toInt()
            val w = st.get(i, 2)[0].toInt()
            val hh = st.get(i, 3)[0].toInt()
            if (w < 5 * h || hh < 2 * h) continue
            val r = org.opencv.core.Rect(x, y, w, hh)
            val ys = peaks(hz.submat(r), horizontal = true, h)
            val xs = peaks(vt.submat(r), horizontal = false, h)
            if (ys.size < 3 || xs.size < 3) continue
            val hs = hz.submat(r)
            val vs = vt.submat(r)
            val rows = ys.size - 1
            val cols = xs.size - 1
            // خلايا مدموجة: لا خط بينها
            val id = IntArray(rows * cols) { it }
            fun root(a: Int): Int { var q = a; while (id[q] != q) q = id[q]; return q }
            fun filled(m: Mat, x1: Int, y1: Int, x2: Int, y2: Int, horizontal: Boolean): Boolean {
                val a = max(0, min(x1, m.cols() - 1))
                val b = max(0, min(y1, m.rows() - 1))
                val s = m.submat(b, max(b + 1, min(m.rows(), y2)), a, max(a + 1, min(m.cols(), x2)))
                val red = Mat()
                Core.reduce(s, red, if (horizontal) 0 else 1, Core.REDUCE_MAX)
                return Core.countNonZero(red) >= 0.5 * (if (horizontal) s.cols() else s.rows())
            }
            for (a in 0 until rows) for (b in 0 until cols) {
                if (b + 1 < cols && !filled(vs, (xs[b + 1] - 6).toInt(), (ys[a] + 5).toInt(), (xs[b + 1] + 7).toInt(), (ys[a + 1] - 5).toInt(), false)) id[root(a * cols + b + 1)] = root(a * cols + b)
                if (a + 1 < rows && !filled(hs, (xs[b] + 5).toInt(), (ys[a + 1] - 6).toInt(), (xs[b + 1] - 5).toInt(), (ys[a + 1] + 7).toInt(), true)) id[root((a + 1) * cols + b)] = root(a * cols + b)
            }
            // مخطط من مربعات وأسهم ليس جدولًا: أغلب خلاياه يجب أن تبقى منفصلة وحدوده كاملة
            val roots = (0 until rows * cols).map { root(it) }.toSet().size
            if (roots < 0.5f * rows * cols || roots < 3) continue
            fun edge(m: Mat, p: Float, horizontal: Boolean) =
                if (horizontal) filled80(m, 0, (p - 6).toInt(), m.cols(), (p + 7).toInt(), true) else filled80(m, (p - 6).toInt(), 0, (p + 7).toInt(), m.rows(), false)
            // عمودان لكل منهما فواصله الخاصة: صفحة بعمودين لا جدول
            if (cols == 2) {
                val left = (0 until rows - 1).count { root(it * 2) != root(it * 2 + 2) && root(it * 2 + 1) == root(it * 2 + 3) }
                val right = (0 until rows - 1).count { root(it * 2) == root(it * 2 + 2) && root(it * 2 + 1) != root(it * 2 + 3) }
                if (left > 0 && right > 0 && left + right > 0.5f * (rows - 1)) continue
            }
            val sides = listOf(edge(hs, ys.first(), true), edge(hs, ys.last(), true), edge(vs, xs.first(), false), edge(vs, xs.last(), false)).count { it }
            if (sides < 2) continue
            out.add(
                Grid(
                    Bx(x + xs.first(), y + ys.first(), x + xs.last(), y + ys.last()), xs.map { it + x }, ys.map { it + y },
                    Array(rows) { a -> IntArray(cols) { b -> root(a * cols + b) } }
                )
            )
        }
        listOf(hz, vt, all, lab, st, ce).forEach { it.release() }
        return out
    }

    private fun faintLines(color: Mat, into: Mat, horizontal: Boolean, len: Double) {
        val d = 2
        val a = if (horizontal) color.rowRange(0, color.rows() - d) else color.colRange(0, color.cols() - d)
        val b = if (horizontal) color.rowRange(d, color.rows()) else color.colRange(d, color.cols())
        val diff = Mat()
        Core.absdiff(a, b, diff)
        val ch = ArrayList<Mat>()
        Core.split(diff, ch)
        val m = ch[0]
        for (i in 1 until min(3, ch.size)) Core.max(m, ch[i], m)
        Imgproc.threshold(m, m, 7.0, 255.0, Imgproc.THRESH_BINARY)
        Imgproc.morphologyEx(m, m, Imgproc.MORPH_OPEN, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, if (horizontal) Size(len, 1.0) else Size(1.0, len)))
        val to = if (horizontal) into.rowRange(1, 1 + m.rows()) else into.colRange(1, 1 + m.cols())
        Core.bitwise_or(to, m, to)
        ch.forEach { it.release() }
        diff.release()
    }

    private fun filled80(m: Mat, x1: Int, y1: Int, x2: Int, y2: Int, horizontal: Boolean): Boolean {
        val s = m.submat(max(0, y1), min(m.rows(), max(y2, 1)), max(0, x1), min(m.cols(), max(x2, 1)))
        val red = Mat()
        Core.reduce(s, red, if (horizontal) 0 else 1, Core.REDUCE_MAX)
        return Core.countNonZero(red) >= 0.8 * (if (horizontal) s.cols() else s.rows())
    }

    /** مواضع الخطوط: صفوف (أو أعمدة) فيها حبر على ثلث الطول على الأقل. */
    private fun peaks(m: Mat, horizontal: Boolean, h: Float): List<Float> {
        val red = Mat()
        Core.reduce(m, red, if (horizontal) 1 else 0, Core.REDUCE_SUM, CvType.CV_32S)
        val n = if (horizontal) m.rows() else m.cols()
        val full = if (horizontal) m.cols() else m.rows()
        val v = IntArray(n)
        red.get(0, 0, v)
        val out = ArrayList<Float>()
        var s = -1
        for (i in 0..n) {
            val on = i < n && v[i] / 255 >= 0.33 * full
            if (on && s < 0) s = i
            if (!on && s >= 0) {
                out.add((s + i - 1) / 2f)
                s = -1
            }
        }
        val merged = ArrayList<Float>()
        for (p in out) if (merged.isEmpty() || p - merged.last() > 0.6f * h) merged.add(p)
        return merged
    }

    private fun assign(g: Grid, lines: List<RLine>): List<RichWord>? {
        val cols = g.xs.size - 1
        val raw = ArrayList<RichWord>()
        for ((li, ln) in lines.withIndex()) for (q in ln.words) {
            if (!g.box.grow(2f).has(q.cx, q.cy)) continue
            val c = (0 until cols).firstOrNull { q.cx < g.xs[it + 1] } ?: (cols - 1)
            val r = (0 until g.ys.size - 1).firstOrNull { q.cy < g.ys[it + 1] } ?: (g.ys.size - 2)
            raw.add(q.copy(line = li, row = r, col = c))
        }
        // «حدود» تشق الكلمات نفسها: سيقان حروف في مربع ملوّن لا جدول
        val words = raw.filter { q -> q.text.count { it.isLetterOrDigit() } >= 3 }
        val split = words.count { q ->
            (1 until cols).any { c -> g.xs[c] > q.l + 0.2f * (q.r - q.l) && g.xs[c] < q.r - 0.2f * (q.r - q.l) && g.cell[q.row][c - 1] != g.cell[q.row][c] }
        }
        if (split >= 2 && split > 0.3f * words.size) return null
        // «السنة» فوق «1 | 2» والخط بينهما لا يفصلها: رأس يمتد فوق عمودين، وما تحته صف وحده
        val under = HashSet<RichWord>()
        val over = HashMap<RichWord, Int>()
        for (q in words) for (c in 1 until cols) {
            if (g.xs[c] < q.l + 0.2f * (q.r - q.l) || g.xs[c] > q.r - 0.2f * (q.r - q.l) || g.cell[q.row][c - 1] == g.cell[q.row][c]) continue
            val pair = raw.filter { it.row == q.row && (it.col == c || it.col == c - 1) && it.t > q.cy }
            if (pair.map { it.col }.distinct().size == 2 && raw.none { it !== q && it.row == q.row && (it.col == c || it.col == c - 1) && it !in pair && abs(it.cy - q.cy) > 0.5f * (q.b - q.t) }) {
                under += pair
                over[q] = c - 1
            }
        }
        // خلايا بدت مدموجة لأن حدودها بلون خلفيتها، وفي كل منها رقم وحده: ليست مدموجة
        val loose = raw.groupBy { g.cell[it.row][it.col] }.filter { (top, ws) ->
            val base = g.cell.sumOf { r -> r.count { it == top } }
            base >= 3 && ws.all { isNumber(it.text) } && ws.size == ws.map { it.row to it.col }.distinct().size && ws.size >= 0.8f * base
        }.keys
        // شريط رفيع بلا كلام عند حافة الصف (حد سميك) ليس صفًا تبدأ منه خلية دون جارتها
        val used = raw.map { it.row }.distinct().sorted()
        return finishTable(raw.map { q ->
            val top = g.cell[q.row][q.col].let { t -> (used.firstOrNull { it >= t / cols } ?: (t / cols)) * cols + t % cols }
            when {
                q in under -> q.copy(row = 2 * q.row + 1)
                q in over -> q.copy(row = 2 * (top / cols), col = over.getValue(q))
                g.cell[q.row][q.col] in loose -> q.copy(row = 2 * q.row)
                else -> q.copy(row = 2 * (top / cols), col = top % cols)
            }
        })
    }

    /** حدود كل مجموعة خطوط متصلة (أفقية ورأسية). */
    private fun lineWork(ink: Mat, h: Float): List<Bx> {
        val a = Mat()
        val b = Mat()
        val lab = Mat()
        val st = Mat()
        val ce = Mat()
        Imgproc.morphologyEx(ink, a, Imgproc.MORPH_OPEN, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size((4 * h).toDouble(), 1.0)))
        Imgproc.morphologyEx(ink, b, Imgproc.MORPH_OPEN, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(1.0, (1.6f * h).toDouble())))
        Core.bitwise_or(a, b, a)
        Imgproc.dilate(a, a, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(5.0, 5.0)))
        val n = Imgproc.connectedComponentsWithStats(a, lab, st, ce, 8, org.opencv.core.CvType.CV_32S)
        val out = (1 until n).map { i ->
            fun v(k: Int) = st.get(i, k)[0].toFloat()
            Bx(v(Imgproc.CC_STAT_LEFT), v(Imgproc.CC_STAT_TOP), v(Imgproc.CC_STAT_LEFT) + v(Imgproc.CC_STAT_WIDTH), v(Imgproc.CC_STAT_TOP) + v(Imgproc.CC_STAT_HEIGHT))
        }.filter { it.w > 12 * h && it.h > 4 * h }
        listOf(a, b, lab, st, ce).forEach { it.release() }
        return out
    }

    private fun isNumber(s: String) = s.any { it.isDigit() } && NUMERIC.matches(s) || s in setOf("-", "–", "—")

    /** جدول بلا خطوط ولم يُكشف: أسماء مصطفة، وأمام كل اسم رقم أو أكثر في أعمدة مصطفة. */
    private fun numericTables(lines: List<RLine>, taken: List<Bx>, h: Float): List<Pair<Bx, List<RichWord>>> {
        val free = lines.filter { l -> taken.none { it.has(l.box.cx, l.box.cy) } }
        val nums = free.filter { l -> l.words.size <= 2 && l.words.all { isNumber(it.text) } }
        val left = nums.filter { l -> l.words.any { it.text.any(Char::isDigit) } }.sortedBy { it.box.cy }.toMutableList()
        /** صفوف الجدول: الاسم وما أمامه. */
        class Col(val rows: List<Pair<RLine, RLine>>)
        val cols = ArrayList<Col>()
        while (left.isNotEmpty()) {
            val c = arrayListOf(left.removeAt(0))
            for (n in nums.sortedBy { it.box.cy }) {
                val p = c.last()
                if (n !== p && (abs(n.box.r - p.box.r) < 0.4f * h || abs(n.box.cx - p.box.cx) < 0.3f * h) && n.box.cy - p.box.cy in 0.8f * h..5f * h) c.add(n)
            }
            left.removeAll(c.toSet())
            if (c.size < 4) continue
            val rows = c.mapNotNull { n ->
                free.filter { l -> abs(l.box.cy - n.box.cy) < 0.5f * h && l.words.any { q -> q.text.count { it.isLetter() } >= 2 } && (if (l.rtl) l.box.l > n.box.r else l.box.r < n.box.l) }
                    .minByOrNull { l -> max(n.box.l - l.box.r, l.box.l - n.box.r) }?.let { it to n }
            }
            if (rows.size < 0.8f * c.size || rows.size < 4 || rows.any { it.first.words.size > 9 }) continue
            val edges = rows.map { if (it.first.rtl) -it.first.box.r else it.first.box.l }
            if (edges.maxOf { e -> edges.count { abs(it - e) < 0.6f * h } } < 0.6f * rows.size) continue
            // فهرس المحتويات: أرقام صفحات تتزايد
            val v = rows.map { (_, n) -> n.words[0].text.toIntOrNull() }
            if (v.all { it != null } && v.zipWithNext().all { (p, q) -> q!! >= p!! }) continue
            cols.add(Col(rows))
        }
        val out = ArrayList<Pair<Bx, List<RichWord>>>()
        while (cols.isNotEmpty()) {
            val names = cols[0].rows.map { it.first }.toSet()
            val same = cols.filter { c -> c.rows.count { it.first in names } >= 0.5f * c.rows.size }
            cols.removeAll(same.toSet())
            var box = Bx.of(same.flatMap { c -> c.rows.flatMap { listOf(it.first.box, it.second.box) } })
            // عناوين الأعمدة فوقه
            val pitch = pitchOf(same.maxByOrNull { it.rows.size }!!.rows.map { it.second.box.cy })
            for (k in 0 until 2) {
                val head = free.filter { l -> l.box.b <= box.t + 0.3f * h && box.t - l.box.b < max(1.8f * h, pitch) && l.box.l > box.l - 0.6f * h && l.box.r < box.r + 0.8f * h && l.words.size <= 6 }
                val aligned = head.filter { l -> same.any { c -> c.rows[0].second.box.let { abs(it.r - l.box.r) < 0.6f * h || abs(it.cx - l.box.cx) < 0.6f * h } } }
                if (aligned.isEmpty()) break
                val t = aligned.minOf { it.box.t }
                box = Bx(min(box.l, head.minOf { it.box.l }), t, max(box.r, aligned.maxOf { it.box.r }), box.b)
            }
            if (taken.any { it.inter(box) > 0f } || out.any { it.first.inter(box) > 0f }) continue
            val inside = free.withIndex().filter { box.grow(1f).has(it.value.box.cx, it.value.box.cy) }
            // سطر يخرج عن حدوده: فقرة لا جدول
            if (inside.any { (_, l) -> l.words.size > 12 || l.box.l < box.l - h || l.box.r > box.r + h } ||
                free.any { l -> !box.has(l.box.cx, l.box.cy) && l.box.inter(box) > 0.3f * l.box.area }) continue
            val ws = inside.flatMap { (i, l) -> l.words.map { it.copy(line = i) } }
            if (ws.any { it.formula }) continue
            val t = byPosition(ws, h) ?: continue
            val nr = t.maxOf { it.row } + 1
            val nc = t.maxOf { it.col } + 1
            if (nc > same.size + 3 || t.map { it.row to it.col }.distinct().size < 0.6f * nr * nc) continue
            lastTable += " num ${nr}x$nc"
            out.add(box to t)
        }
        return out
    }

    /** المسافة المعتادة بين صفين. */
    private fun pitchOf(cy: List<Float>): Float = cy.sorted().zipWithNext { a, b -> b - a }.sorted().let { if (it.isEmpty()) 0f else it[it.size / 2] }

    /** أرقام محور في رسم بياني: متساوية التباعد ومتساوية الزيادة، تُكتب معًا في جزء واحد بعيدًا عن النص. */
    private fun axes(body: List<Item>, h: Float, frameOf: HashMap<Int, Bx>): List<List<Item>> {
        val nums = body.filter { i -> i.line != null && i.line.words.size == 1 && i.line.id !in frameOf && NUMERIC.matches(i.line.text) }
        fun value(i: Item) = i.line!!.text.replace('−', '-').filter { it.isDigit() || it == '.' || it == '-' }.toFloatOrNull()
        val used = HashSet<Item>()
        val out = ArrayList<List<Item>>()
        for (flat in listOf(true, false)) for (seed in nums.sortedBy { if (flat) it.box.cx else it.box.cy }) {
            if (seed in used) continue
            val line = nums.filter { it !in used && if (flat) abs(it.box.cy - seed.box.cy) < 0.3f * h else abs(it.box.r - seed.box.r) < 0.3f * h || abs(it.box.cx - seed.box.cx) < 0.3f * h }
                .sortedBy { if (flat) it.box.cx else it.box.cy }
            fun at(i: Item) = if (flat) i.box.cx else i.box.cy
            var run = ArrayList<Item>()
            fun steady(l: List<Item>): Boolean {
                val gap = at(l[1]) - at(l[0])
                val step = (value(l[1]) ?: return false) - (value(l[0]) ?: return false)
                return step != 0f && gap > 0.8f * h && l.zipWithNext().all { (p, q) ->
                    abs(at(q) - at(p) - gap) < 0.12f * gap + 0.3f * h && abs((value(q) ?: return false) - value(p)!! - step) < 0.02f * abs(step) + 1e-4f
                }
            }
            fun close() {
                if (run.size >= 4) {
                    out.add(run)
                    used += run
                    val box = Bx.of(run.map { it.box })
                    run.forEach { frameOf[it.line!!.id] = box }
                }
            }
            for (i in line) {
                if (run.size < 1 || steady(run + i)) run.add(i) else {
                    close()
                    run = arrayListOf(run.last(), i).let { l -> if (l[0] !in used && steady(l)) l else arrayListOf(i) }
                }
            }
            close()
        }
        return out
    }

    /** يرتب الأعمدة باتجاه القراءة، ويحذف الصفوف والأعمدة الفارغة. null = ليس جدولًا فعلًا. */
    private fun finishTable(ws: List<RichWord>): List<RichWord>? {
        if (ws.isEmpty()) return null
        val rows = ws.map { it.row }.distinct().sorted()
        val cols = ws.map { it.col }.distinct().sorted().let { if (RichText.isRtl(ws)) it.reversed() else it }
        if (rows.size < 2 || cols.size < 2) return null
        if (rows.size == 2 && ws.map { it.row to it.col }.distinct().size < 1.3f * cols.size) return null
        // خيارات أسئلة متتالية داخل خلية: صفحة أسئلة لا جدول
        val options = ws.groupBy { it.row to it.col }.values.count { c ->
            c.groupBy { it.line }.values.count { l -> OPTION.containsMatchIn(l.minByOrNull { it.l }!!.text) } >= 3
        }
        if (options >= 2) return null
        // نقاط تعداد في خانة ونصها في التي بجانبها: قائمة لا جدول
        val apart = ws.groupBy { it.line }.values.count { l ->
            val s = RichText.lineOrder(l, RichText.isRtl(l))
            s.size >= 2 && isDot(s[0].text) && s[0].text !in "-–" && s[0].col != s[1].col
        }
        if (apart >= 3) return null
        // أسطر الخلية كما تُرى: النقطة أو العلامة التي في السطر نفسه تسبق نصه
        var n = 0
        return ws.groupBy { it.row to it.col }.values.flatMap { c ->
            val seen = ArrayList<MutableList<RichWord>>()
            for (q in c.sortedBy { it.cy }) {
                val on = seen.lastOrNull()?.takeIf { l ->
                    val b = Bx.of(l.map { Bx(it.l, it.t, it.r, it.b) })
                    min(b.b, q.b) - max(b.t, q.t) > 0.5f * min(b.h, q.b - q.t) && l.none { min(it.r, q.r) - max(it.l, q.l) > 0.3f * min(it.r - it.l, q.r - q.l) }
                }
                if (on != null) on.add(q) else seen.add(mutableListOf(q))
            }
            seen.flatMap { l -> val id = n++; l.map { it.copy(line = id, row = rows.indexOf(it.row), col = cols.indexOf(it.col)) } }
        }
    }

    /** جدول بلا خطوط: نموذج SLANet، ويُراجع بمواضع الكلمات؛ إن اختلفا في عدد الأعمدة تُعتمد المواضع. */
    private fun plainTable(bgr: Mat, box: Bx, lines: List<RLine>, h: Float): List<RichWord>? {
        val g = box.grow(h * 0.2f)
        val ws = lines.withIndex().flatMap { (i, l) -> l.words.filter { g.has(it.cx, it.cy) }.map { it.copy(line = i) } }
        if (ws.size < 4) return null
        val geo = byPosition(ws, h)
        val cells = nets.table(bgr, g)
        val net = byCells(ws, cells)
        val gc = geo?.maxOf { it.col } ?: 0
        val nc = net?.maxOf { it.col } ?: 0
        lastTable = "geo ${geo?.maxOf { it.row }?.plus(1)}x${gc + 1} net ${net?.maxOf { it.row }?.plus(1)}x${nc + 1}"
        fun cells(l: List<RichWord>) = l.map { it.row to it.col }.distinct().size
        // اتفقا في الشكل وضمّ النموذج خانتين في واحدة: المواضع أدق
        val finer = geo != null && net != null && geo.maxOf { it.row } == net.maxOf { it.row } && cells(geo) > cells(net)
        val out = (if (net != null && nc == gc && !finer) net else geo ?: net) ?: return null
        // سطران متفرقا الكلمات ليسا جدولًا
        val rows = out.maxOf { it.row } + 1
        if (prose(out) || twoColumns(out)) return null
        val full = out.map { it.row to it.col }.distinct().size
        return if (rows <= 3 && full < 0.67f * rows * (out.maxOf { it.col } + 1)) null else out
    }

    /** حدود مرسومة ناقصة (صفوف ملوّنة بلا خطوط): الرقم البعيد دخل خلية الاسم، أو صفان في صف. تُصحح بمواضع الكلمات. */
    private fun sound(t: List<RichWord>, box: Bx, lines: List<RLine>, h: Float): List<RichWord>? {
        fun torn(ws: List<RichWord>) = ws.groupBy { it.row to it.col }.values.count { c ->
            c.groupBy { it.line }.values.any { l -> l.sortedBy { it.l }.zipWithNext().any { (p, q) -> q.l - p.r > 2.5f * h && q.text.any { it.isDigit() } } }
        }
        val bad = torn(t)
        if (bad >= 2) {
            val ws = lines.withIndex().flatMap { (i, l) -> l.words.filter { box.has(it.cx, it.cy) }.map { it.copy(line = i) } }
            val geo = byPosition(ws, h)
            if (geo != null && torn(geo) == 0 && geo.maxOf { it.row } >= 2) return geo
        }
        // صفان كاملان في صف واحد، وبقية الجدول سطر في كل صف
        val rows = t.groupBy { it.row }
        val cols = t.maxOf { it.col } + 1
        fun levels(ws: List<RichWord>): List<Float> {
            val out = ArrayList<Float>()
            for (y in ws.map { it.cy }.sorted()) if (out.isEmpty() || y - out.last() > 0.6f * h) out.add(y)
            return out
        }
        if (cols < 3 || rows.size < 3) return t
        val twice = rows.filterValues { ws ->
            val y = levels(ws)
            y.size == 2 && (0 until cols).all { c -> levels(ws.filter { it.col == c }).let { it.size == 2 && abs(it[0] - y[0]) < 0.4f * h && abs(it[1] - y[1]) < 0.4f * h } }
        }
        if (twice.size != 1 || rows.any { (r, ws) -> r !in twice && levels(ws).size > 1 }) return t
        val at = twice.keys.first()
        val mid = levels(twice.getValue(at)).average()
        return t.map { if (it.row > at || it.row == at && it.cy > mid) it.copy(row = it.row + 1) else it }
    }

    /** فقرة شُدّت كلماتها إلى الحافتين: في كل خانة كلمة من جملة، وخانات كثيرة فارغة. */
    private fun prose(t: List<RichWord>): Boolean {
        val rows = t.maxOf { it.row } + 1
        val cols = t.maxOf { it.col } + 1
        val cells = t.groupBy { it.row to it.col }.values
        if (rows < 3 || cols < 3 || cells.size > (if (cols < 5) 0.5f else 0.65f) * rows * cols) return false
        val low = t.count { it.text.first().isLowerCase() }
        return cells.count { it.size <= (if (cols < 5) 2 else 1) } > 0.8f * cells.size && low > 0.3f * t.size && t.count { it.text.any { c -> c.isDigit() } } < 0.15f * t.size
    }

    /** عمودا نص متجاوران (كود أو أسئلة): أسطر كل عمود تملؤه، وأسطر العمودين لا تتقابل. */
    private fun twoColumns(t: List<RichWord>): Boolean {
        val rows = t.groupBy { it.row }.values
        if (t.maxOf { it.col } != 1 || rows.size < 15 || rows.count { r -> r.map { it.col }.distinct().size == 2 } > 0.85f * rows.size) return false
        val l = t.minOf { it.l }
        val r = t.maxOf { it.r }
        val right = t.groupBy { it.col }.values.map { c -> c.minOf { it.l } }.max()
        val at = (right - l) / (r - l)
        return at in 0.4f..0.6f && t.groupBy { it.col }.values.all { c -> c.groupBy { it.row }.values.count { g -> g.maxOf { it.r } - g.minOf { it.l } > 0.3f * (r - l) } >= 0.25f * rows.size }
    }

    var lastTable = ""

    private companion object {
        /** نقاط التعداد، ومنها ما يخزّنه وورد من خطي Symbol وWingdings. */
        const val DOTS = "•●▪◦■○➢➤❖✧◆♦►▶▸‣∙\uF0B7\uF0A7\uF0D8\uF076\uF0FC\uF06E\uF071\uF075\uF0E0\uF0A8\uF06C\uF09F\uF0BE\uF077"
        /** علامات لها معنى تبقى كما هي: صح، ومربع الخيار. */
        const val KEPT = "✓✔✗✘✕□☐❑❏❒▢☑"
        val MARK = Regex("[$DOTS$KEPT·-]|–|\\(?([A-Za-z]|[0-9]{1,2}|[٠-٩]{1,2}|[أ-ي])[).]")
        /** رقم بند عربي انعكست علامته في نص الملف: «.4» و«-2» و«3(». */
        val MIRROR = Regex("[.)(-]\\p{Nd}{1,2}|\\p{Nd}{1,2}[(-]|[أبجدهو]-")
        val NUMERIC = Regex("[(\\-−–+±<>≤≥~€$£]{0,2}\\d[\\d.,]*(?:[-–−/]\\d[\\d.,]*)?\\s?[%‰]?[)*†]?")
        val OPTION_LOW = Regex("^\\(?[a-z][).]")
        val OPTION = Regex("^\\(?[a-eA-E][).]")
    }

    private fun byCells(ws: List<RichWord>, cells: List<RichNets.TCell>): List<RichWord>? {
        if (cells.size < 4) return null
        var lost = 0
        val out = ws.map { q ->
            val b = Bx(q.l, q.t, q.r, q.b)
            val c = cells.maxByOrNull { it.box.inter(b) }!!
            val best = if (c.box.inter(b) > 0.2f * b.area) c else {
                lost++
                cells.minByOrNull { it.box.dist(q.cx, q.cy) }!!
            }
            q.copy(row = best.row, col = best.col)
        }
        if (lost > 0.2f * ws.size) return null
        // سطر قراءة واحد لا يتوزع على صفين
        val fixed = out.groupBy { it.line }.values.flatMap { g ->
            val r = g.groupingBy { it.row }.eachCount().maxByOrNull { it.value }!!.key
            g.map { it.copy(row = r) }
        }
        return finishTable(fixed)
    }

    private fun byPosition(ws: List<RichWord>, h: Float): List<RichWord>? {
        // أعمدة: فراغات رأسية لا تقطعها كلمة في أغلب الصفوف
        val rows = ArrayList<MutableList<RichWord>>()
        for (q in ws.sortedBy { it.cy }) {
            val r = rows.lastOrNull()
            if (r != null && abs(q.cy - r.map { it.cy }.average()) < 0.5f * h) r.add(q) else rows.add(mutableListOf(q))
        }
        val l = ws.minOf { it.l }.toInt()
        val r = ws.maxOf { it.r }.toInt()
        val hit = IntArray(r - l + 1)
        for (row in rows) {
            val seen = BooleanArray(hit.size)
            for (q in row) for (x in q.l.toInt()..q.r.toInt()) seen[(x - l).coerceIn(0, hit.size - 1)] = true
            for (x in hit.indices) if (seen[x]) hit[x]++
        }
        val limit = rows.size * 0.15f
        val cuts = ArrayList<Float>()
        var s = -1
        for (x in hit.indices) {
            val free = hit[x] <= limit
            if (free && s < 0) s = x
            if (!free && s >= 0) {
                if (x - s > 0.7f * h) cuts.add(l + (s + x) / 2f)
                s = -1
            }
        }
        if (cuts.isEmpty() || rows.size < 2) return null
        val out = ArrayList<RichWord>()
        var ri = -1
        var prevB = 0f
        val rtl = RichText.isRtl(ws)
        val lead = if (rtl) cuts.size else 0
        val gaps = rows.zipWithNext { a, b -> b.minOf { it.t } - a.maxOf { it.b } }.sorted()
        var wide = false
        for (row in rows) {
            val cols = row.map { q -> cuts.count { q.cx > it } }
            val gap = row.minOf { it.t } - prevB
            // «Icebreaker Oden» سطر ثانٍ لاسم الصف نفسه: أقرب إلى ما فوقه من بعد الصفوف المعتاد
            val more = wide && cols.all { it == lead } && gap < 0.65f * gaps[gaps.size / 2]
            wide = cols.distinct().size > 1
            if (more) {
                row.forEachIndexed { i, q -> out.add(q.copy(row = ri, col = cols[i])) }
                prevB = row.maxOf { it.b }
                continue
            }
            // صف بلا خلية أولى وقريب مما قبله: تكملة لخلية متعددة الأسطر
            if (ri < 0 || lead in cols || gap > 0.6f * h) ri++
            row.forEachIndexed { i, q -> out.add(q.copy(row = ri, col = cols[i])) }
            prevB = row.maxOf { it.b }
        }
        return finishTable(out)
    }

    // ---------- الأسهم ----------

    private fun link(arrows: List<ArrowSeg>, lines: MutableList<RLine>, boxes: List<Bx>, h: Float, w: Float): List<RichLink> {
        val inner = boxes.filter { b -> boxes.none { it !== b && it.area < b.area && b.has(it.cx, it.cy) } }
        fun group(seed: RLine): List<Int> {
            val out = arrayListOf(seed)
            var grew = true
            while (grew && out.size < 5) {
                grew = false
                val u = Bx.of(out.map { it.box })
                for (l in lines) {
                    if (l in out) continue
                    val gap = max(l.box.t - u.b, u.t - l.box.b)
                    val ov = min(l.box.r, u.r) - max(l.box.l, u.l)
                    if (gap < 0.35f * h && ov > 0.5f * min(l.box.w, u.w) && abs(l.box.h - seed.box.h) < 0.3f * seed.box.h) {
                        out.add(l)
                        grew = true
                        break
                    }
                }
            }
            return out.sortedBy { it.box.cy }.map { it.id }
        }
        fun node(x: Float, y: Float, ox: Float, oy: Float): Pair<List<Int>, RLine?>? {
            val bx = inner.minByOrNull { it.dist(x, y) }
            if (bx != null && bx.dist(x, y) < 1.2f * h) {
                val ids = lines.filter { bx.has(it.box.cx, it.box.cy) }.sortedBy { it.box.cy }
                if (ids.isNotEmpty()) return ids.map { it.id } to ids[0]
            }
            // أقرب نص في اتجاه السهم
            val ln = lines.filter { it.words.any { q -> q.text.any { c -> c.isLetterOrDigit() } } }.minByOrNull { l ->
                val px = x.coerceIn(l.box.l, l.box.r) - x
                val py = y.coerceIn(l.box.t, l.box.b) - y
                val back = px * (x - ox) + py * (y - oy) < 0
                // السهم الأفقي يشير إلى ما في صفه، لا إلى سطر أقرب تحته
                val off = abs(y - oy) < 0.15f * abs(x - ox) && (y < l.box.t - 0.2f * h || y > l.box.b + 0.2f * h)
                l.box.dist(x, y) + (if (back) 1.5f * h else 0f) + if (off) 1.2f * h else 0f
            } ?: return null
            val ahead = (ln.box.cx - x) * (x - ox) + (ln.box.cy - y) * (y - oy) > 0
            if (ln.box.dist(x, y) > (if (ahead) 2.6f else 1.5f) * h) return null
            return group(ln) to ln
        }
        val out = ArrayList<RichLink>()
        val inline = ArrayList<Triple<RLine, RLine, ArrowSeg?>>()
        for (a in arrows) {
            if (max(a.x1, a.x2) < 0.012f * w || min(a.x1, a.x2) > 0.988f * w) continue // حافة الصفحة
            val mark = upDown(a, lines, inner, h)
            if (mark != null) {
                // العلامة في وسط سطر قُسم عندها: يعود سطرًا واحدًا
                val prev = lines.filter { it !== mark && abs(it.box.cy - mark.box.cy) < 0.4f * h && mark.box.l - it.box.r in 0f..2.2f * h }.maxByOrNull { it.box.r }
                if (prev != null && !mark.rtl && mark.words.minByOrNull { it.l }!!.text in setOf("↑", "↓")) inline.add(Triple(prev, mark, null))
                continue
            }
            if (alongText(a, lines, h)) continue
            val boxed = inner.any { it.dist(a.x1, a.y1) < 1.2f * h || it.dist(a.x2, a.y2) < 1.2f * h }
            if (!boxed && hypot(a.x1 - a.x2, a.y1 - a.y2) < 1.1f * h) continue
            if (!boxed && a.head1 != a.head2 && abs(a.y1 - a.y2) < 0.25f * abs(a.x1 - a.x2)) {
                // سهم أفقي بين جزأي سطر واحد: يبقى داخل الجملة
                val x1 = min(a.x1, a.x2)
                val x2 = max(a.x1, a.x2)
                val y = (a.y1 + a.y2) / 2
                val row = lines.filter { inline.none { t -> t.third == null && t.second === it } || a.head2 == (a.x2 > a.x1) }.filter { y > it.box.t + 0.15f * it.box.h && y < it.box.b - 0.15f * it.box.h }
                val left = row.filter { it.box.r < x1 + 0.6f * h && x1 - it.box.r < 1.5f * h }.maxByOrNull { it.box.r }
                val right = row.filter { it.box.l > x2 - 0.6f * h && it.box.l - x2 < 1.5f * h }.minByOrNull { it.box.l }
                val from = if ((a.x2 > a.x1) == a.head2) left else right
                val sentence = from != null && (from.words.size >= 3 || inline.any { it.second === from } || firstWord(from)?.let { MARK.matches(it.text) } == true || from.bullet || continued(from, lines, h))
                if (left != null && right != null && sentence) {
                    inline.add(Triple(left, right, a))
                    continue
                }
                // في آخر السطر ولا شيء أمامه: الكلام يكمل في السطر التالي
                if (from != null && sentence && (left == null || right == null)) {
                    // شكل مائل في زخرفة الصفحة ليس سهمًا يكمل الجملة
                    if (abs(a.y1 - a.y2) < 0.1f * abs(a.x1 - a.x2)) from.words = from.words + RichWord(if (from === left) "→" else "←", x1, from.box.t, x2, from.box.b, 0, 0)
                    continue
                }
            }
            val p = node(a.x1, a.y1, a.x2, a.y2) ?: continue
            val q = node(a.x2, a.y2, a.x1, a.y1) ?: continue
            if (p.first == q.first) {
                // سهم بين كلمتين في السطر نفسه: يعود إلى مكانه في السطر
                val ln = p.second ?: continue
                if (p.first.size == 1 && ln.box.has((a.x1 + a.x2) / 2, (a.y1 + a.y2) / 2) && abs(a.y1 - a.y2) < 0.4f * h && a.head1 != a.head2) {
                    val right = if (a.head2) a.x2 > a.x1 else a.x1 > a.x2
                    ln.words = ln.words + RichWord(if (right) "→" else "←", min(a.x1, a.x2), ln.box.t, max(a.x1, a.x2), ln.box.b, 0, 0)
                }
                continue
            }
            if (p.first.any { it in q.first }) continue
            if (listOf(p, q).any { n -> edgeOf(a, Bx.of(lines.filter { it.id in n.first }.map { it.box }), h) }) continue
            // سهم رأسي بلا مربعات يجب أن يقع فوق النص أو تحته، لا بعد نهايته
            if (!boxed && abs(a.x1 - a.x2) < 0.2f * abs(a.y1 - a.y2)) {
                val x = (a.x1 + a.x2) / 2
                if (listOf(p, q).any { n -> lines.filter { it.id in n.first }.none { x > it.box.l - 0.3f * h && x < it.box.r + 0.3f * h } }) continue
            }
            val k = when {
                a.head1 && a.head2 -> RichLink(p.first, q.first, true)
                a.head2 -> RichLink(p.first, q.first)
                else -> RichLink(q.first, p.first)
            }
            if (out.none { it.from == k.from && it.to == k.to }) out.add(k)
        }
        val moved = HashMap<RLine, RLine>()
        for ((l0, r0, a) in inline) {
            var l = l0
            while (moved[l] != null) l = moved[l]!!
            var q = r0
            while (moved[q] != null) q = moved[q]!!
            if (l === q) continue
            val sign = a?.let { listOf(RichWord(if ((a.x2 > a.x1) == a.head2) "→" else "←", min(a.x1, a.x2), l.box.t, max(a.x1, a.x2), l.box.b, 0, 0)) }.orEmpty()
            val ws = l.words + sign + q.words
            val one = RLine(ws, Bx.of(listOf(l.box, q.box)), l.arabic, l.inkBox).also { it.id = l.id; it.bullet = l.bullet }
            lines[lines.indexOf(l)] = one
            lines.remove(q)
            moved[l] = one
            moved[q] = one
            for ((i, k) in out.withIndex()) if (q.id in k.from || q.id in k.to) {
                out[i] = RichLink(k.from.map { if (it == q.id) l.id else it }.distinct(), k.to.map { if (it == q.id) l.id else it }.distinct(), k.both)
            }
        }
        return out
    }

    /** «سهم» طويل يبدأ قبل النص وينتهي بعده: حافة لوحة ملوّنة، والسهم الحقيقي يقف عند النص. */
    private fun edgeOf(a: ArrowSeg, text: Bx, h: Float): Boolean {
        val flat = abs(a.x1 - a.x2) >= abs(a.y1 - a.y2)
        val from = if (flat) min(a.x1, a.x2) else min(a.y1, a.y2)
        val to = if (flat) max(a.x1, a.x2) else max(a.y1, a.y2)
        return to - from > 8f * h && (if (flat) text.l else text.t) > from && (if (flat) text.r else text.b) < to
    }

    /** سطر يكمل جملة السطر الذي فوقه. */
    private fun continued(ln: RLine, lines: List<RLine>, h: Float): Boolean {
        if (firstWord(ln)?.text?.firstOrNull()?.isLowerCase() != true) return false
        return lines.any { p ->
            p !== ln && p.words.size >= 3 && ln.box.t - p.box.b in -0.6f * h..0.6f * h && p.box.cy < ln.box.cy - 0.5f * h &&
                abs(p.box.l - ln.box.l) < 2f * h && p.text.trimEnd().last() !in ".:؛;؟?!"
        }
    }

    /** خط تحت الكلام أو زخرفة بمحاذاته: السهم الحقيقي يقع بين النصين لا بجانبهما. */
    private fun alongText(a: ArrowSeg, lines: List<RLine>, h: Float): Boolean {
        val dx = abs(a.x1 - a.x2)
        val dy = abs(a.y1 - a.y2)
        val l = min(a.x1, a.x2)
        val r = max(a.x1, a.x2)
        val t = min(a.y1, a.y2)
        val b = max(a.y1, a.y2)
        if (dy < 0.2f * dx) {
            val y = (t + b) / 2
            return lines.any { ln ->
                y > ln.box.t && y < ln.box.b + 0.5f * h && ln.words.sumOf { max(0f, min(r, it.r) - max(l, it.l)).toDouble() } > 0.5 * dx
            }
        }
        if (dx < 0.2f * dy) {
            val x = (l + r) / 2
            val beside = lines.filter { x > it.box.l - 1.2f * h && x < it.box.r + 1.2f * h }
            return beside.sumOf { max(0f, min(b, it.box.b) - max(t, it.box.t)).toDouble() } > 0.5 * dy
        }
        return false
    }

    /** سهم رأسي قصير بجانب كلمة (↑CO2 أو HCL ↓): زيادة أو نقصان، وليس ربطًا بين سطرين. */
    private fun upDown(a: ArrowSeg, lines: List<RLine>, boxes: List<Bx>, h: Float): RLine? {
        val dy = abs(a.y1 - a.y2)
        if (a.head1 == a.head2 || abs(a.x1 - a.x2) > 0.35f * dy || dy > 2.9f * h) return null
        val x = (a.x1 + a.x2) / 2
        val t = min(a.y1, a.y2)
        val b = max(a.y1, a.y2)
        if (boxes.any { it.dist(x, t) < 0.5f * h && it.dist(x, b) > 0.5f * h || it.dist(x, b) < 0.5f * h && it.dist(x, t) > 0.5f * h }) return null
        // سهم أطول بين نصين فوقه وتحته: ربط، والكلمة بجانبه تسمية له
        if (dy > 2.4f * h && lines.any { it.box.b <= t + 0.3f * h && it.box.dist(x, t) < h } && lines.any { it.box.t >= b - 0.3f * h && it.box.dist(x, b) < h }) return null
        val tail = if (a.head2) a.y1 else a.y2
        class Near(val line: RLine, val word: RichWord, val gap: Float, val cover: Float)
        val near = lines.flatMap { l -> l.words.filter { q -> q.text.any { it.isLetterOrDigit() } }.map { q ->
            Near(l, q, max(0f, max(q.l - x, x - q.r)), (min(b, q.b) - max(t, q.t)) / (q.b - q.t))
        } }.filter { it.gap < 1.3f * h && it.cover > (if (tail in it.word.t..it.word.b) 0.3f else 0.55f) }
        val best = near.minByOrNull { n -> n.gap - n.cover * h + if (tail < n.word.t - 0.3f * h || tail > n.word.b + 0.6f * h) 0.5f * h else 0f } ?: return null
        if (best.line.entry) return null
        val up = (if (a.head2) a.y2 < a.y1 else a.y1 < a.y2)
        val q = best.word
        // قبل الكلمة إن كان عند بدايتها، وبعدها إن كان عند نهايتها
        val before = x < (q.l + q.r) / 2
        val at = if (before) min(x, q.l) - 1f else max(x, q.r) + 1f
        best.line.words = best.line.words + RichWord(if (up) "↑" else "↓", at - 1f, q.t, at, q.b, 0, 0)
        return best.line
    }

    // ---------- الترتيب والبنية ----------

    private class Item(val box: Bx, val line: RLine? = null, val table: Int = -1, val formula: RichWord? = null)

    /** الخطوط الأفقية الطويلة المرسومة في الصفحة خارج الجداول. */
    private var rules: List<Bx> = emptyList()

    private fun longRules(ink: Mat, w: Float, h: Float, tables: List<Bx>): List<Bx> {
        val m = Mat()
        val lab = Mat()
        val st = Mat()
        val ce = Mat()
        Imgproc.morphologyEx(ink, m, Imgproc.MORPH_OPEN, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size((0.45f * w).toDouble(), 1.0)))
        val n = Imgproc.connectedComponentsWithStats(m, lab, st, ce, 8, org.opencv.core.CvType.CV_32S)
        val out = (1 until n).map { i ->
            fun v(k: Int) = st.get(i, k)[0].toFloat()
            Bx(v(Imgproc.CC_STAT_LEFT), v(Imgproc.CC_STAT_TOP), v(Imgproc.CC_STAT_LEFT) + v(Imgproc.CC_STAT_WIDTH), v(Imgproc.CC_STAT_TOP) + v(Imgproc.CC_STAT_HEIGHT))
        }.filter { q -> q.h < 0.6f * h && tables.none { it.grow(0.5f * h).has(q.cx, q.cy) } }
        listOf(m, lab, st, ce).forEach { it.release() }
        return out
    }

    private fun assemble(
        lines: List<RLine>, tables: List<Pair<Bx, List<RichWord>>>, alone: List<RichWord>, regions: List<Region>,
        links: List<RichLink>, drawn: List<List<Bx>>, frames: List<Bx>, h: Float, w: Float, tall: Float, version: Int
    ): RichPage {
        val items = ArrayList<Item>()
        lines.forEach { items.add(Item(it.box, line = it)) }
        tables.forEachIndexed { i, t -> items.add(Item(t.first, table = i)) }
        alone.forEach { items.add(Item(Bx(it.l, it.t, it.r, it.b), formula = it)) }
        val rtl = RichText.isRtl(lines.flatMap { it.words } + tables.flatMap { it.second })
        val (top, body, foot) = margins(items, h, tall)
        fun row(l: List<Item>) = l.sortedWith(compareBy<Item> { (it.box.cy / h).toInt() }.thenBy { if (rtl) -it.box.r else it.box.l })
        val frameOf = HashMap<Int, Bx>()
        val charts = drawn.mapNotNull { chart(it, body, rtl, h, w, frameOf) }.let { it + axes(body, h, frameOf) }.let { it + cards(frames, body - it.flatten().toSet(), rtl, h, w) }
        // محور أفقي: سطر واحد
        val axisLine = HashMap<Int, Int>()
        for (c in charts) if (c.size >= 4 && c.all { i -> i.line?.let { NUMERIC.matches(it.text) } == true } && c.maxOf { it.box.cy } - c.minOf { it.box.cy } < 0.6f * h) c.forEach { axisLine[it.line!!.id] = c[0].line!!.id }
        // المخطط يدخل في ترتيب الصفحة كأنه عنصر واحد، ثم تُكتب كلماته بترتيبها داخله
        val ordered = if (charts.isEmpty()) row(top) + order(body, rtl, h, w, 0) + row(foot) else {
            val inside = charts.flatten().toSet()
            val whole = charts.associateBy { c -> Item(Bx.of(c.map { it.box })) }
            row(top) + order(body.filter { it !in inside } + whole.keys, rtl, h, w, 0).flatMap { whole[it] ?: listOf(it) } + row(foot)
        }

        val nodes = links.flatMap { listOf(it.from, it.to) }
        val nodeOf = HashMap<Int, Int>()
        nodes.forEachIndexed { i, n -> n.forEach { nodeOf.getOrPut(it) { i } } }
        val gaps = ordered.zipWithNext().mapNotNull { (a, b) ->
            if (a.line == null || b.line == null) null else (b.box.t - a.box.b).takeIf { it > -0.6f * h && it < 1.2f * h }
        }.sorted()
        // التباعد المعتاد بين سطري الفقرة الواحدة: الربع الأصغر من الفراغات
        // (تباعد واسع يُقبل فقط إن تكرر في الصفحة، وإلا فهو فراغ بين فقرات قصيرة)
        val usual = if (gaps.isEmpty()) 0.3f * h else gaps[gaps.size / 4]
        val steady = gaps.size >= 6 && gaps.count { abs(it - usual) < 0.12f * h } >= 0.4f * gaps.size
        val leading = min(usual, if (steady) 0.95f * h else 0.45f * h)

        val open = doubled(ordered.mapNotNull { it.line }, leading, h, w)

        // «1.» غامق و«2.» عادي في القائمة نفسها: بنود لا عناوين. وكذلك سطر تكمل جملته في سطر عادي
        val titled = ordered.indices.mapNotNull { k ->
            val ln = ordered[k].line?.takeIf(::caption) ?: return@mapNotNull null
            val next = count(ln)?.let { n -> ordered.subList(k + 1, ordered.size).firstNotNullOfOrNull { q -> q.line?.takeIf { count(it) == n + 1 && abs(it.box.l - ln.box.l) < 2f * h } } }
            val under = ordered.getOrNull(k + 1)?.line
            val runs = under != null && !under.strong && ln.text.trimEnd().last() != ':' && under.box.t - ln.box.b < 0.6f * h &&
                (ln.text.count { it == '(' } > ln.text.count { it == ')' } || firstWord(under)?.text?.firstOrNull()?.isLowerCase() == true)
            ln.id.takeIf { !runs && (next == null || caption(next)) }
        }.toSet()

        val words = ArrayList<RichWord>()
        val kinds = ArrayList<RichKind>()
        var nextLine = lines.size
        var prev: Item? = null
        var firstOfBlock: RLine? = null
        for ((at, it) in ordered.withIndex()) {
            val ln = it.line
            if (it.table >= 0) {
                kinds.add(RichKind.T)
                val ids = HashMap<Triple<Int, Int, Int>, Int>()
                for (q in tables[it.table].second) words.add(q.copy(block = kinds.lastIndex, line = ids.getOrPut(Triple(q.line, q.row, q.col)) { nextLine++ }))
            } else if (it.formula != null) {
                kinds.add(RichKind.F)
                words.add(it.formula.copy(block = kinds.lastIndex, line = nextLine++))
            } else if (ln != null) {
                var rest = false
                val kind = kindOf(ln, regions, h, w).let { k ->
                    val before = prev?.line
                    when {
                        k == RichKind.H && (frameOf[ln.id] != null || it in foot) -> RichKind.P
                        k == RichKind.H && before != null && kinds.last() != RichKind.H && kinds.last() != RichKind.T && continues(before, ln, leading, h, w) -> RichKind.P
                        k == RichKind.L && ln.id in titled && frameOf[ln.id] == null && ordered.subList(at + 1, min(ordered.size, at + 9)).count { n -> n.line?.let { firstWord(it) }?.let { OPTION.containsMatchIn(it.text) } == true } < 3 -> RichKind.H
                        k == RichKind.H && before != null && (kinds.last() == RichKind.P || kinds.last() == RichKind.L) && rests(before, ln) -> RichKind.P.also { rest = true }
                        // عنوان التفّ على سطرين
                        k == RichKind.P && before != null && kinds.last() == RichKind.H && wraps(before, ln, h) -> RichKind.H
                        // سطر العنوان الأول العريض أو المنتهي بفاصلة، وتحته بقيته بحجمه نفسه
                        k == RichKind.P && ln.box.h >= 1.25f * h && frameOf[ln.id] == null && ln.words.size <= 12 && ln.text.trimEnd().last() !in ".:؛;" && ordered.getOrNull(at + 1)?.line?.let { n ->
                            abs(n.box.h - ln.box.h) < 0.06f * ln.box.h && n.box.t - ln.box.b in -0.4f * ln.box.h..0.6f * ln.box.h && min(n.box.r, ln.box.r) > max(n.box.l, ln.box.l) && kindOf(n, regions, h, w) == RichKind.H
                        } == true -> RichKind.H
                        else -> k
                    }
                }
                val p = prev?.line
                val fo = firstOfBlock
                val frame = frameOf[ln.id]
                val join = p != null && fo != null && nodeOf[p.id] == nodeOf[ln.id] && if (frame != null || frameOf[p.id] != null) {
                    // مربع في مخطط: كلامه كله جزء واحد، إلا بنود قائمة فيه
                    frame === frameOf[p.id] && kind == RichKind.P && (kinds.last() == RichKind.P || kinds.last() == RichKind.L)
                } else when (kinds.last()) {
                    RichKind.H -> kind == RichKind.H && !(firstWord(ln)?.let { numbered.matches(it.text) || glued.matches(it.text) } ?: false) && abs(p.box.h - ln.box.h) < 0.2f * p.box.h && (ln.box.t - p.box.b < 0.8f * h || rest(p, ln)) && ln.box.t - p.box.b > -0.6f * p.box.h
                    RichKind.T, RichKind.F -> false
                    else -> kind == RichKind.P && (!newParagraph(p, fo, ln, kinds.last(), leading, h) || kinds.last() == RichKind.P && ln.id in open || rest)
                }
                if (!join) {
                    kinds.add(kind)
                    firstOfBlock = ln
                }
                val clean = if (!join && kind == RichKind.L) bulleted(ln) else ln.words
                for (q in clean) words.add(q.copy(block = kinds.lastIndex, line = axisLine[ln.id] ?: ln.id))
            }
            prev = it
        }
        return RichPage(words, kinds, links, version)
    }

    /** مربعات متجاورة في كل منها سطران فأكثر: يُقرأ كل مربع كاملًا قبل الذي يليه. */
    private fun cards(frames: List<Bx>, body: List<Item>, rtl: Boolean, h: Float, w: Float): List<List<Item>> {
        val full = frames.filter { it.w < 0.48f * w }.map { b ->
            b to body.filter { b.has(it.box.cx, it.box.cy) && it.box.l > b.l - 0.3f * h && it.box.r < b.r + 0.3f * h }
        }.filter { (b, l) -> l.size >= 2 && l.all { it.line != null } && l.sumOf { it.box.h.toDouble() } > 0.25 * b.h }
        val inner = full.filter { (b, _) -> full.none { (o, _) -> o !== b && o.area < b.area && b.has(o.cx, o.cy) } }
        return inner.filter { (b, _) ->
            inner.any { (o, _) -> o !== b && min(b.b, o.b) - max(b.t, o.t) > 0.5f * min(b.h, o.h) && (o.l > b.r - 0.5f * h || o.r < b.l + 0.5f * h) }
        }.map { order(it.second, rtl, h, w, 0) }
    }

    /**
     * كلمات مخطط من مربعات موصولة: صفًا بعد صف، وأسطر المربع الواحد معًا. null = مربعات فيها فقرات لا مخطط.
     * @param frameOf يُملأ بمربع كل سطر، ليُجمع نصه.
     */
    private fun chart(boxes: List<Bx>, body: List<Item>, rtl: Boolean, h: Float, w: Float, frameOf: HashMap<Int, Bx>): List<Item>? {
        val inner = boxes.filter { b -> boxes.none { it !== b && it.area < b.area && b.has(it.cx, it.cy) } }
        val nodes = inner.map { b -> b to body.filter { it.line != null && b.has(it.box.cx, it.box.cy) }.sortedBy { it.box.cy } }.filter { it.second.isNotEmpty() }
        if (nodes.size < 3 || nodes.count { (_, l) -> l.size <= 4 && l.sumOf { it.line!!.words.size } <= 12 } < 0.8f * nodes.size) return null
        val area = Bx.of(nodes.map { it.first })
        val used = nodes.flatMap { it.second }.toSet()
        // تسميات بين المربعات بلا إطار
        val loose = body.filter { it !in used && it.table < 0 && area.has(it.box.cx, it.box.cy) }
        if (loose.any { it.box.w > 0.5f * w }) return null
        val cells = nodes.map { (b, l) -> b to l } + loose.map { it.box to listOf(it) }
        val rows = ArrayList<MutableList<Pair<Bx, List<Item>>>>()
        for (c in cells.sortedBy { it.first.cy }) {
            val r = rows.lastOrNull()?.takeIf { r -> r.any { min(it.first.b, c.first.b) - max(it.first.t, c.first.t) > 0.5f * min(it.first.h, c.first.h) } }
            if (r != null) r.add(c) else rows.add(mutableListOf(c))
        }
        for ((b, l) in nodes) l.forEach { frameOf[it.line!!.id] = b }
        return rows.flatMap { r -> (if (rtl) r.sortedByDescending { it.first.cx } else r.sortedBy { it.first.cx }).flatMap { it.second } }
    }

    private val numbered = Regex("^[(]?(\\p{Nd}{1,3}|[a-zA-Zأ-ي])[.)\\-]$")
    private val glued = Regex("^[(]?(\\p{Nd}{1,2})[.)\\-](?=\\p{L}).*")

    private fun firstWord(ln: RLine): RichWord? = RichText.lineOrder(ln.words, ln.rtl).firstOrNull()

    /** بند القائمة يبدأ بـ «• »؛ البند المرقّم يحتفظ برقمه. */
    private fun bulleted(ln: RLine): List<RichWord> {
        val f = firstWord(ln) ?: return ln.words
        if (ln.rtl && MIRROR.matches(f.text)) {
            val n = f.text.filter { it.isDigit() }
            val mark = if ('-' in f.text) "-" else if ('.' in f.text) "." else ")"
            return ln.words.map { if (it === f) it.copy(text = n + mark) else it }
        }
        if (f.text.length == 1 && f.text[0] in KEPT) return ln.words
        if (isDot(f.text)) return ln.words.map { if (it === f) it.copy(text = "•") else it }
        if (stuck(f.text)) {
            // النقطة ملتصقة بأول كلمة: تصيران كلمتين
            val cut = (f.r - f.l) / f.text.length
            val dot = f.copy(text = if (f.text[0] in KEPT) f.text.take(1) else "•", l = if (ln.rtl) f.r - cut else f.l, r = if (ln.rtl) f.r else f.l + cut)
            val rest = f.copy(text = f.text.drop(1), l = if (ln.rtl) f.l else f.l + cut, r = if (ln.rtl) f.r - cut else f.r)
            return ln.words.flatMap { if (it === f) listOf(dot, rest) else listOf(it) }
        }
        if (!ln.bullet) return ln.words
        val x = if (ln.rtl) f.r else f.l
        return ln.words + RichWord("•", x, f.t, x, f.b, 0, 0).let { if (ln.rtl) it.copy(l = x + 1, r = x + 2) else it.copy(l = x - 2, r = x - 1) }
    }

    /** عنوان مرقّم: «5. Effect on GIT» بخط غامق بين أسطر عادية، وليس سؤالًا ولا جملة. */
    private fun caption(ln: RLine): Boolean {
        val f = firstWord(ln) ?: return false
        val t = ln.text.trimEnd()
        return ln.strong && !ln.bullet && ln.words.size in 2..13 && (numbered.matches(f.text) || glued.matches(f.text)) && !OPTION_LOW.containsMatchIn(f.text) &&
            t.last() !in ".,،؛;?؟" && t.count { it.isLetter() } >= 3
    }

    /** رقم البند: «2.» ← 2. */
    private fun count(ln: RLine): Int? = firstWord(ln)?.text?.takeIf { numbered.matches(it) || glued.matches(it) }?.trimStart('(')?.takeWhile { it.isDigit() }?.toIntOrNull()

    /** سطر أخير من فقرة، أقصر من الذي فوقه وجملته لم تنته: ليس عنوانًا وإن بدا حرفه أكبر قليلًا. */
    private fun continues(p: RLine, n: RLine, leading: Float, h: Float, w: Float): Boolean {
        if (n.strong && !p.strong || p.rtl != n.rtl || p.box.w < 0.35f * w || p.box.w < 0.95f * n.box.w) return false
        val edge = if (n.rtl) abs(p.box.r - n.box.r) else abs(p.box.l - n.box.l)
        val start = n.text.trimStart().firstOrNull() ?: return false
        return edge < 0.8f * h && n.box.t - p.box.b in -0.6f * h..leading + 0.28f * h && n.box.h < 1.4f * p.box.h &&
            p.text.trimEnd().last() !in ".:؟?!" && (n.rtl || start.isLowerCase())
    }

    /** سطر بحجم ما فوقه وثقله ومن حافته وملاصق له: بقيته («2. Nominate URL … &» ثم «Data Archive»)، لا عنوان جديد. */
    private fun rests(p: RLine, n: RLine): Boolean {
        if (p.strong != n.strong || p.rtl != n.rtl || abs(n.box.h - p.box.h) > 0.06f * p.box.h || (p.text.trimEnd().lastOrNull() ?: ' ') in ".:؟?!") return false
        val edge = if (n.rtl) p.box.r - n.box.r else n.box.l - p.box.l
        return n.box.t - p.box.b in -0.4f * p.box.h..0.75f * p.box.h && edge in -0.5f * p.box.h..2.5f * p.box.h && n.box.w < 1.1f * p.box.w &&
            firstWord(n)?.let { !numbered.matches(it.text) && !glued.matches(it.text) } == true
    }

    private fun wraps(p: RLine, n: RLine, h: Float): Boolean {
        val t = n.text.trimStart()
        val open = p.text.count { it == '(' } > p.text.count { it == ')' }
        return n.strong && p.strong && abs(n.box.h - p.box.h) < 0.2f * p.box.h && n.box.t - p.box.b in -0.5f * h..0.8f * h && n.words.size <= 12 &&
            (open || p.text.trimEnd().endsWith('-') || t.first() == '(' || t.first().isLowerCase()) && min(p.box.r, n.box.r) > max(p.box.l, n.box.l)
    }

    /** بقية عنوان كبير التفّ على سطرين متباعدين قليلًا. */
    private fun rest(p: RLine, n: RLine) = abs(p.box.h - n.box.h) < 0.06f * p.box.h && p.text.trimEnd().last() !in ".:?!؟" && p.words.size >= 3 &&
        n.box.t - p.box.b < (if (firstWord(n)?.text?.first()?.isLowerCase() == true) 0.9f else 0.75f) * p.box.h

    private fun isDot(s: String) = s.length == 1 && (s[0] in DOTS || s[0] in "·-–")

    private fun stuck(s: String) = s.length > 2 && (s[0] in DOTS || s[0] in KEPT) && s[1].isLetterOrDigit() ||
        // «-Aspirin» و«-الأسبرين» في أول السطر، لا «-COOH» ولا «-ve»
        s.length > 3 && s[0] in "-–" && (s[1].isUpperCase() && s[2].isLowerCase() || RichText.isArabic(s[1]) && RichText.isArabic(s[2]))

    /** «messAge fRom»: حروف كبيرة صغيرة الحجم يحفظها الملف مختلطة، وهي عنوان. */
    private val CAPS = Regex("[a-z][A-Z]")
    private val SECTION = Regex("\\d{1,2}(\\.\\d{1,2}){1,3}\\.?")

    private fun kindOf(ln: RLine, regions: List<Region>, h: Float, w: Float): RichKind {
        val f = firstWord(ln)
        if (ln.bullet) return RichKind.L
        if (ln.words.any { it.formula && ';' in it.text }) return RichKind.P
        if (f != null && ln.words.size > 1) {
            if (isDot(f.text) || f.text.length == 1 && f.text[0] in KEPT || stuck(f.text) || ln.rtl && MIRROR.matches(f.text) || numbered.matches(f.text)) return RichKind.L
        }
        if (f != null && glued.matches(f.text)) return RichKind.L
        val txt = ln.text
        val short = ln.words.size <= 12 && txt.lastOrNull() !in listOf('.', '،', ',', '؛', ';', ':')
        if (!short || txt.none { it.isLetter() }) return RichKind.P
        // قطعة من معادلة لم تُقرأ كاملة
        if (txt.any { it in "(){}=,+≡←→↔⇒⇔≤≥" } && !Regex("\\p{L}{3}").containsMatchIn(txt)) return RichKind.P
        val hinted = regions.any { r -> (r.label == "paragraph_title" || r.label == "doc_title") && r.score >= 0.4f && r.box.inter(ln.inkBox) > 0.5f * ln.inkBox.area && r.box.h < 2.2f * ln.box.h }
        // حجم الخط من الحبر نفسه ومن المستطيل معًا: الأصغر منهما، كي لا يصير سطر فيه حرف طويل عنوانًا
        val ratio = ln.box.h / h
        val inked = ln.inkBox.h / inkH
        if (ln.strong && ratio >= 1.1f && inked >= 1f) return RichKind.H
        // جدول كبير بخط أصغر يخدع القياس: ما تكرّر بحجمه خمسة أسطر طويلة فأكثر كلام عادي
        // إلا العنوان المرقّم («4.3.2 تمويل رأس المال»)
        val section = f != null && SECTION.matches(f.text) && ln.words.size > 2
        if (!hinted && !ln.strong && !section && long.count { abs(it - ln.box.h) < 0.05f * ln.box.h } >= 5) return RichKind.P
        // «has no solution, and the»: بقية جملة قطعتها معادلة عالية، في صفحة كلامها أسطر طويلة
        if (!hinted && !ln.strong && long.size >= 5 && (ln.words.size >= 4 && txt[0] in 'a'..'z' && !CAPS.containsMatchIn(txt) || txt.count { it.isLetter() } < 2)) return RichKind.P
        return if (ln.box.w < 0.62f * w && (min(ratio, inked) >= 1.25f || max(ratio, inked) >= 1.35f && min(ratio, inked) >= 1.15f) || hinted && max(ratio, inked) >= 0.92f) RichKind.H else RichKind.P
    }

    /**
     * صفحة بتباعد مزدوج: فراغ واسع ثابت بين أسطر الفقرة نفسها. يعيد الأسطر التي تكمل ما فوقها.
     * الفقرة الجديدة هنا تُعرف ببداية سطرها المزاحة أو بقِصر السطر الذي قبلها، لا بالفراغ.
     */
    private fun doubled(ls: List<RLine>, leading: Float, h: Float, w: Float): Set<Int> {
        fun start(a: RLine, b: RLine) = if (a.rtl) a.box.r - b.box.r else b.box.l - a.box.l   // موجب: b مزاح إلى الداخل
        val pairs = ls.zipWithNext().filter { (a, b) ->
            a.rtl == b.rtl && a.words.size >= 5 && a.box.w > 0.3f * w && abs(a.box.h - b.box.h) < 0.2f * a.box.h && a.strong == b.strong && !a.entry && !b.entry &&
                b.box.t - a.box.b in leading + 0.28f * h..2.6f * a.box.h && min(a.box.r, b.box.r) - max(a.box.l, b.box.l) > 0.6f * min(a.box.w, b.box.w)
        }
        if (pairs.size < 5) return emptySet()
        val gaps = pairs.map { (a, b) -> b.box.t - a.box.b }.sorted()
        val gap = gaps[gaps.size / 2]
        val same = pairs.filter { (a, b) -> abs(b.box.t - a.box.b - gap) < 0.25f * h }
        if (same.size < 5 || same.size < 0.7f * pairs.size) return emptySet()
        // جمل تكمل في السطر التالي، لا بنود كل منها سطر
        val runs = same.count { (a, b) -> (a.text.trimEnd().lastOrNull() ?: ' ') !in ".:؟?!؛" && (b.rtl || (b.text.trimStart().firstOrNull() ?: ' ').let { it.isLowerCase() || !it.isUpperCase() }) }
        if (runs < 0.45f * same.size) return emptySet()
        val far = if (ls.count { it.rtl } > ls.size / 2) same.minOf { it.first.box.l } else same.maxOf { it.first.box.r }
        return same.filter { (a, b) -> start(a, b) < 0.8f * h && abs((if (a.rtl) a.box.l else a.box.r) - far) < 0.12f * w }.map { it.second.id }.toSet()
    }

    private fun newParagraph(p: RLine, first: RLine, n: RLine, kind: RichKind, leading: Float, h: Float): Boolean {
        if (n.entry || p.entry) return true
        val gap = n.box.t - p.box.b
        if (gap < -1.0f * h) return true // عمود آخر
        if (min(p.box.r, n.box.r) - max(p.box.l, n.box.l) < 0.1f * min(p.box.w, n.box.w)) return true
        if (gap > leading + 0.28f * h) return true
        if (abs(n.box.h - p.box.h) > 0.35f * h) return true
        // بند قائمة: تكملته تبدأ من نفس حافة نصه
        if (kind == RichKind.L) return if (n.rtl) n.box.r > first.box.r + 0.8f * h else n.box.l < first.box.l - 0.8f * h
        return false
    }

    /** رأس الصفحة وتذييلها: سطر قصير في طرفها يفصله فراغ عن كل ما بعده، فلا يقطع كلام الأعمدة. */
    private fun margins(items: List<Item>, h: Float, tall: Float): Triple<List<Item>, List<Item>, List<Item>> {
        if (items.size < 6) return Triple(emptyList(), items, emptyList())
        val y0 = items.minOf { it.box.t }
        val y1 = items.maxOf { it.box.b }
        fun edge(l: List<Item>, gap: Float) = l.isNotEmpty() && l.size <= 4 && gap > 1.5f * h && l.all { it.table < 0 && it.box.h < 2.2f * h && (it.line?.words?.size ?: 99) <= 16 }
        val a = items.filter { it.box.cy < y0 + 1.3f * h && it.box.cy < 0.1f * tall }
        val z = items.filter { it.box.cy > y1 - 1.3f * h && it.box.cy > 0.9f * tall }
        val mid = items.filter { it !in a && it !in z }
        if (mid.size < 4) return Triple(emptyList(), items, emptyList())
        val top = if (a.isNotEmpty() && a.all { it.box.h < 1.35f * h } && edge(a, mid.minOf { it.box.t } - a.maxOf { it.box.b })) a else emptyList()
        val foot = if (z.isNotEmpty() && edge(z, z.minOf { it.box.t } - mid.maxOf { it.box.b })) z else emptyList()
        return Triple(top, items.filter { it !in top && it !in foot }, foot)
    }

    /** سطر قصير وحيد بجانب عمود متصل (تعليق صورة): يُقرأ بعد العمود، لا في وسط جملته. */
    private fun aside(items: List<Item>, rtl: Boolean, h: Float): Item? {
        if (items.size < 6) return null
        val alone = items.filter { x ->
            x.line != null && x.line.words.size in 1..6 && x.box.h < 1.6f * h && x.line.text.any { it.isLetter() } && run {
                val side = items.filter { it !== x && if (rtl) it.box.l > x.box.r + 2f * h else it.box.r < x.box.l - 2f * h }
                val near = side.filter { it.line != null && abs(it.box.cy - x.box.cy) < 3.2f * h }.sortedBy { it.box.t }
                // لا شيء تحته ولا فوقه قريبًا في جهته، والعمود بجانبه أسطر متلاحقة
                items.none { it !== x && it !in side && abs(it.box.cy - x.box.cy) < 5f * h } && near.size >= 3 &&
                    near.map { if (rtl) it.box.r else it.box.l }.let { e -> e.max() - e.min() < 6f * h } &&
                    // «Answer: D» في سطر وحده مكانه بين السطرين
                    near.any { min(it.box.b, x.box.b) - max(it.box.t, x.box.t) > 0.3f * x.box.h } &&
                    near.first().box.cy < x.box.cy - 0.5f * h && near.last().box.cy > x.box.cy + 0.5f * h &&
                    near.zipWithNext().all { (a, b) -> b.box.t - a.box.b in -0.5f * h..1.1f * h } && near.count { it.line!!.words.size >= 2 } >= 3
            }
        }
        return alone.singleOrNull()
    }

    /** ترتيب القراءة: يفصل الأعمدة أينما وُجد فراغ رأسي بين مجموعتين، والعنوان العريض فوقها يبقى قبلها. */
    private fun order(items: List<Item>, rtl: Boolean, h: Float, w: Float, depth: Int): List<Item> {
        if (items.size < 2 || depth > 8) return items
        aside(items, rtl, h)?.let { a -> return order(items.filter { it !== a }, rtl, h, w, depth + 1) + a }
        // شرائح أفقية لا يقطع حدودها أي عنصر
        val strips = ArrayList<MutableList<Item>>()
        var bottom = -1f
        for (i in items.sortedBy { it.box.t }) {
            if (strips.isEmpty() || i.box.t >= bottom - 0.25f * h) strips.add(mutableListOf(i)) else strips.last().add(i)
            bottom = max(bottom, i.box.b)
        }
        val out = ArrayList<Item>()
        var i = 0
        while (i < strips.size) {
            var best: Pair<List<Item>, List<Item>>? = null
            var end = i
            for (j in strips.size - 1 downTo i) {
                val c = split(strips.subList(i, j + 1).flatten(), h, w) ?: continue
                // خط مرسوم بعرض العمودين يفصل ما فوقه عما تحته
                val u = Bx.of((c.first + c.second).map { it.box })
                val a = c.first.maxOf { it.box.r }
                val b = c.second.minOf { it.box.l }
                if (rules.any { q -> q.cy > u.t + 0.5f * h && q.cy < u.b - 0.5f * h && q.l < a - 2 * h && q.r > b + 2 * h }) continue
                best = c
                end = j
                break
            }
            if (best == null) {
                // «الاسم = كسر» أو كلام بجانب جدول: جهة فيها عنصر واحد، فتُقرأ كل جهة من أعلاها
                val s = strips[i].sortedBy { it.box.l }
                val cut = if (s.size < 3) null else (1 until s.size).map { k -> k to s[k].box.l - s.subList(0, k).maxOf { it.box.r } }.maxByOrNull { it.second }
                if (cut != null && cut.second > 0.5f * h) {
                    val (a, b) = s.subList(0, cut.first) to s.subList(cut.first, s.size)
                    for (g in if (rtl) listOf(b, a) else listOf(a, b)) out += if (g.size == 1) g else order(g, rtl, h, w, depth + 1)
                } else out += rows(s, rtl)
                i++
            } else {
                val (a, b) = best
                val first = if (rtl) b else a
                val second = if (rtl) a else b
                out += order(first, rtl, h, w, depth + 1)
                out += order(second, rtl, h, w, depth + 1)
                i = end + 1
            }
        }
        return out
    }

    /** أسطر متقاربة تتداخل مربعاتها قليلًا تبقى من أعلى إلى أسفل، وما في السطر الواحد باتجاه القراءة. */
    private fun rows(items: List<Item>, rtl: Boolean): List<Item> {
        val out = ArrayList<MutableList<Item>>()
        for (i in items.sortedBy { it.box.cy }) {
            val a = out.lastOrNull()?.first()?.box
            if (a != null && min(a.b, i.box.b) - max(a.t, i.box.t) > 0.5f * min(a.h, i.box.h)) out.last().add(i) else out.add(mutableListOf(i))
        }
        return out.flatMap { l -> if (rtl) l.sortedByDescending { it.box.r } else l.sortedBy { it.box.l } }
    }

    /** أوسع فراغ رأسي يقسم العناصر إلى عمودين حقيقيين (سطران فأكثر في كل جهة، متقابلان رأسيًا). */
    private fun split(items: List<Item>, h: Float, w: Float): Pair<List<Item>, List<Item>>? {
        if (items.size < 4) return null
        val s = items.sortedBy { it.box.l }
        var right = s[0].box.r
        var best = -1
        var gapBest = 0.7f * h
        for (i in 1 until s.size) {
            val gap = s[i].box.l - right
            if (gap > gapBest && i >= 2 && s.size - i >= 2) {
                gapBest = gap
                best = i
            }
            right = max(right, s[i].box.r)
        }
        if (best < 0) return null
        val a = s.subList(0, best)
        val b = s.subList(best, s.size)
        val ba = Bx.of(a.map { it.box })
        val bb = Bx.of(b.map { it.box })
        val ov = min(ba.b, bb.b) - max(ba.t, bb.t)
        if (ov < 0.4f * min(ba.h, bb.h) || min(ba.w, bb.w) < 0.12f * w) return null
        return a to b
    }
}
