package com.hamishnotes.app

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File
import java.text.Normalizer

/**
 * طبقة النص الحقيقية داخل ملف PDF (النص الرقمي المكتوب في الملف نفسه، لا صورة الصفحة).
 * أدق من القراءة الضوئية، وتدعم العربية، وتحفظ الرموز مثل β و →.
 * الإحداثيات تُعاد بنفس نظام OcrWord: نسبةً لعرض الصفحة (x و y كلاهما ÷ العرض).
 * الصفحات الممسوحة ضوئيًا (صور بلا نص) تعيد قائمة فارغة، فتُقرأ بالقراءة الضوئية بدلًا منها.
 */
class PdfTextLayer(private val fileFor: (String) -> File?) {
    private val docs = HashMap<String, PDDocument?>()
    private var closed = false

    private fun docFor(src: String): PDDocument? = synchronized(this) {
        if (closed) return null
        if (docs.containsKey(src)) return docs[src]
        val f = fileFor(src)
        val d = try {
            if (f != null && f.exists()) PDDocument.load(f) else null
        } catch (t: Throwable) {
            null
        }
        docs[src] = d
        d
    }

    /** كلمات صفحة واحدة من ملفها الأصلي، أو قائمة فارغة إن لم يكن فيها نص رقمي. */
    fun words(ref: PageRef): List<OcrWord> {
        if (ref.src.startsWith("blank:")) return emptyList()
        val doc = docFor(ref.src) ?: return emptyList()
        return synchronized(this) {
            if (closed) return emptyList()
            try {
                val page = doc.getPage(ref.index)
                val box = page.cropBox
                val rot = page.rotation % 360
                // الصفحات المدوّرة نتركها للقراءة الضوئية حتى لا تنحرف المواضع
                if (rot != 0) return emptyList()
                val collector = Collector(box.width)
                collector.sortByPosition = true
                collector.startPage = ref.index + 1
                collector.endPage = ref.index + 1
                collector.getText(doc)
                collector.out
            } catch (t: Throwable) {
                emptyList()
            }
        }
    }

    /** عنصر في فهرس الملف: عنوان، مستواه، ورقم صفحته في الملف الأصلي (من 0). */
    class OutlineItem(val title: String, val level: Int, val pageIndex: Int)

    /** فهرس عناوين الملف (Bookmarks) إن وُجد. */
    fun outline(src: String): List<OutlineItem> {
        val doc = docFor(src) ?: return emptyList()
        return synchronized(this) {
            if (closed) return emptyList()
            val out = ArrayList<OutlineItem>()
            try {
                val root = doc.documentCatalog.documentOutline ?: return emptyList()
                fun walk(node: com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode, level: Int) {
                    var item = node.firstChild
                    var guard = 0
                    while (item != null && guard++ < 2000 && out.size < 1500) {
                        val page = try {
                            item.findDestinationPage(doc)
                        } catch (t: Throwable) {
                            null
                        }
                        val idx = if (page != null) doc.pages.indexOf(page) else -1
                        val title = (item.title ?: "").trim()
                        if (idx >= 0 && title.isNotEmpty()) out.add(OutlineItem(title, level, idx))
                        if (level < 4) walk(item, level + 1)
                        item = item.nextSibling
                    }
                }
                walk(root, 0)
            } catch (t: Throwable) {
            }
            out
        }
    }

    fun close() = synchronized(this) {
        closed = true
        docs.values.forEach {
            try {
                it?.close()
            } catch (e: Throwable) {
            }
        }
        docs.clear()
    }

    /** يجمع الكلمات بمواضعها. PDFBox يستدعي writeString لكل كلمة بنصها المنطقي (يصلح العربية). */
    private class Collector(private val pageW: Float) : PDFTextStripper() {
        val out = ArrayList<OcrWord>()
        private var line = 0
        private var lineHasWords = false

        override fun writeString(text: String, textPositions: MutableList<TextPosition>) {
            if (textPositions.isEmpty() || pageW <= 0f) return
            // قد يحمل الاستدعاء الواحد عدة كلمات بينها مسافات: نقسم المواضع عند كل مسافة
            val groups = ArrayList<List<TextPosition>>()
            var cur = ArrayList<TextPosition>()
            for (p in textPositions) {
                val u = p.unicode ?: ""
                if (u.isBlank()) {
                    if (cur.isNotEmpty()) groups.add(cur)
                    cur = ArrayList()
                } else {
                    // «انطلاقاً من»: PDFBox يدمج التنوين في المسافة التي بعد الكلمة، فهو أول الكلمة التالية من اليسار
                    if (u.any { it.isWhitespace() } && cur.isNotEmpty()) {
                        groups.add(cur)
                        cur = ArrayList()
                    }
                    cur.add(p)
                }
            }
            if (cur.isNotEmpty()) groups.add(cur)
            if (groups.isEmpty()) return
            if (scattered(groups)) {
                for (g in groups) for (run in runs(g)) emit(normalize(run.joinToString("") { it.unicode ?: "" }).trim(), run)
                lineHasWords = true
                return
            }
            val parts = normalize(text).trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            val rtl = parts.any { w -> w.any { it in '\u0600'..'\u06FF' } }
            // المواضع بترتيب بصري؛ في العربية الكلمات المنطقية بالعكس
            val ordered = if (rtl) parts.reversed() else parts
            if (ordered.size == groups.size) {
                val own = if (rtl) match(ordered, groups.map { g -> g.joinToString("", transform = ::shape) }) else ordered.indices.toList()
                groups.forEachIndexed { k, g -> emit(if (rtl) ligatures(ordered[own[k]], g) else ordered[k], g) }
            } else {
                // عدد الكلمات في النص غير عددها على الصفحة: كل كلمة من أشكالها هي، لا السطر كله كلمة واحدة
                for (g in groups) emit(if (rtl) rebuild(g.map { Triple(it.xDirAdj, it.widthDirAdj, shape(it)) }) else g.joinToString("", transform = ::shape), g)
            }
            lineHasWords = true
        }

        private fun size(p: TextPosition) = kotlin.math.abs(p.textMatrix.scalingFactorY).takeIf { it > 0f } ?: p.fontSizeInPt

        private fun piece(p: TextPosition) = (p.unicode ?: "").let { u -> u.isNotEmpty() && u.all(::bracketPiece) || tallBracket.matches(u) }

        /** المصفوفات: قطع القوس الكبير وأرقام من صفوف مختلفة تأتي ملتصقة في كلمة واحدة. */
        private fun scattered(groups: List<List<TextPosition>>): Boolean =
            groups.any { g -> g.any(::piece) || g.zipWithNext().any { (p, q) -> apart(p, q) } } &&
                groups.none { g -> g.any { p -> normalize(p.unicode ?: "").any { it in '\u0590'..'\u08FF' } } }

        private fun apart(p: TextPosition, q: TextPosition) = kotlin.math.abs(p.yDirAdj - q.yDirAdj) > 0.6f * maxOf(size(p), size(q)) ||
            // بسط فوق الجذر لا عدد تحته: «1/√2»
            p.unicode == "√" && q.xDirAdj < p.xDirAdj + 0.8f * p.widthDirAdj

        private fun runs(g: List<TextPosition>): List<List<TextPosition>> {
            val out = ArrayList<List<TextPosition>>()
            var cur = ArrayList<TextPosition>()
            fun end() {
                if (cur.isNotEmpty()) out.add(cur)
                cur = ArrayList()
            }
            for (p in g) {
                if (piece(p)) {
                    end()
                    continue
                }
                if (cur.isNotEmpty() && apart(cur.last(), p)) end()
                cur.add(p)
            }
            end()
            return out
        }

        /**
         * «لا» كثيرًا ما تكون شكلًا واحدًا في الملف بحرفين، فتنعكس مع عكس الكلمة («العلاج» ← «العالج»).
         * تُبنى الكلمة من أشكالها نفسها من اليمين إلى اليسار، ويبقى ترتيب الحروف داخل كل شكل.
         */
        private fun ligatures(word: String, ps: List<TextPosition>): String =
            fixWord(word, ps.map { Triple(it.xDirAdj, it.widthDirAdj, shape(it)) })

        private fun emit(word: String, ps: List<TextPosition>) {
            if (word.isBlank() || ps.isEmpty()) return
            var l = Float.MAX_VALUE
            var r = -Float.MAX_VALUE
            var t = Float.MAX_VALUE
            var b = -Float.MAX_VALUE
            // التنوين المدموج في المسافة عرضه عرضها: لا يوسّع مربع الكلمة
            val solid = ps.filter { p -> (p.unicode ?: "").none { it.isWhitespace() } }.ifEmpty { ps }
            for (p in solid) {
                // إحداثيات PDFBox نسبية لصندوق القص أصلًا
                val x = p.xDirAdj
                // بعض الخطوط المضمّنة (مثل ملفات العروض المحوّلة) تعطي ارتفاعًا مبالغًا فيه،
                // فيُحصر الارتفاع بحجم الخط حتى يطابق التظليل النص
                // الحجم الفعلي من مصفوفة الرسم (تشمل تصغير cm)، لا حجم Tf وحده
                val fs = kotlin.math.abs(p.textMatrix.scalingFactorY).takeIf { it > 0f } ?: p.fontSizeInPt
                val h = if (fs > 2f) p.heightDir.coerceIn(fs * 0.62f, fs * 0.78f) else p.heightDir.coerceAtMost(fs)
                val below = if (fs > 2f) fs * 0.2f else h * 0.22f
                val base = p.yDirAdj
                l = minOf(l, x)
                r = maxOf(r, x + p.widthDirAdj)
                t = minOf(t, base - h)
                b = maxOf(b, base + below)
            }
            if (r <= l || b <= t) return
            out.add(OcrWord(word, l / pageW, t / pageW, r / pageW, b / pageW, line, isBold(ps), isItalic(ps)))
        }

        /** الكلمة عريضة إن كان خط أغلب حروفها عريضًا (من اسم الخط أو وزنه). */
        private fun isBold(ps: List<TextPosition>): Boolean {
            var bold = 0
            for (p in ps) {
                val f = try { p.font } catch (t: Throwable) { null } ?: continue
                val name = (try { f.name } catch (t: Throwable) { null } ?: "").lowercase()
                val d = try { f.fontDescriptor } catch (t: Throwable) { null }
                val weight = try { d?.fontWeight ?: 0f } catch (t: Throwable) { 0f }
                val force = try { d?.isForceBold == true } catch (t: Throwable) { false }
                if (force || weight >= 600f || name.contains("bold") || name.contains("black") ||
                    name.contains("heavy") || name.contains("semibold") || name.contains("demi")
                ) bold++
            }
            return bold * 2 > ps.size
        }

        /** الكلمة مائلة إن كان خط أغلب حروفها مائلًا (من اسم الخط أو زاوية الميل أو علامة الخط). */
        private fun isItalic(ps: List<TextPosition>): Boolean {
            var it = 0
            for (p in ps) {
                val f = try { p.font } catch (t: Throwable) { null } ?: continue
                val name = (try { f.name } catch (t: Throwable) { null } ?: "").lowercase()
                val d = try { f.fontDescriptor } catch (t: Throwable) { null }
                val angle = try { d?.italicAngle ?: 0f } catch (t: Throwable) { 0f }
                val flag = try { d?.isItalic == true } catch (t: Throwable) { false }
                if (flag || angle != 0f || name.contains("italic") || name.contains("oblique")) it++
            }
            return it * 2 > ps.size
        }

        override fun writeLineSeparator() {
            if (lineHasWords) line++
            lineHasWords = false
        }
    }

    companion object {
        /** قطع الأقواس الكبيرة كما تخزّنها خطوط الرياضيات: رسم لا نص. */
        internal fun bracketPiece(c: Char) = c in '\u239B'..'\u23AE' || c in '\uF8E6'..'\uF8FE'

        /** قوس بارتفاع عدة أسطر تكتبه خطوط LaTeX الحديثة قوسًا عاديًا بعده علامة حجم. */
        internal val tallBracket = Regex("[(){}\\[\\]|⟨⟩][\\uFE03-\\uFE0F]|[\\u20D2\\u20D3\\uFE00-\\uFE0F]+")
        private val start = Regex("[وفبك]?ا?")
        private val sizes = Regex("[\\uFE00-\\uFE0F]")

        /**
         * في سطر يجمع العربية والإنجليزية لا ينعكس ترتيب الكلمات كله: كل كلمة لموضع أشكالها هي.
         * @param shapes حروف كل موضع من اليسار إلى اليمين كما في الملف.
         * @return رقم الكلمة لكل موضع.
         */
        internal fun match(words: List<String>, shapes: List<String>): List<Int> {
            fun key(s: String) = String(normalize(s).replace(')', '(').replace(']', '[').toCharArray().apply { sort() })
            val w = words.map(::key)
            val g = shapes.map(::key)
            if (w == g) return words.indices.toList()
            val free = words.indices.toMutableList()
            val out = arrayOfNulls<Int>(shapes.size)
            for (k in g.indices) if (w[k] == g[k]) out[k] = k.also { free.remove(k) }
            for (k in g.indices) if (out[k] == null) free.firstOrNull { w[it] == g[k] }?.let { out[k] = it; free.remove(it) }
            for (k in g.indices) if (out[k] == null) out[k] = free.minByOrNull { kotlin.math.abs(it - k) }!!.also { free.remove(it) }
            return out.map { it!! }
        }

        private fun normalize(s: String): String =
            // أشكال الحروف العربية المتصلة (Presentation Forms) تُعاد لحروفها الأصلية
            Normalizer.normalize(s, Normalizer.Form.NFKC).replace(' ', ' ').replace(sizes, "")

        /**
         * «را» في خطوط مثل Simplified Arabic: ذيل الراء يمتد تحت الألف فتبدأ قبلها، فينقلب ترتيبهما («الدراسة» ← «الدارسة»).
         * @param glyphs بداية كل شكل وعرضه ونصه.
         */
        internal fun fixWord(word: String, glyphs: List<Triple<Float, Float, String>>): String = fixWord(word, glyphs, false)

        /** كلمة من أشكالها المرسومة وحدها. */
        internal fun rebuild(glyphs: List<Triple<Float, Float, String>>): String = fixWord(glyphs.joinToString("") { it.third }, glyphs, true)

        internal fun shape(p: TextPosition): String = normalize(p.unicode ?: "").trim()

        private fun fixWord(word: String, glyphs: List<Triple<Float, Float, String>>, always: Boolean): String {
            val s = glyphs.sortedBy { it.first }.toMutableList()
            var kerned = false
            for (i in 0 until s.size - 1) {
                val a = normalize(s[i].third)
                val b = normalize(s[i + 1].third)
                if (a.length == 1 && a[0] in "رزو" && b.isNotEmpty() && b[0] in "اأإآ" && s[i + 1].first - s[i].first < 0.35f * s[i].second) {
                    s[i] = s[i + 1].also { s[i + 1] = s[i] }
                    kerned = true
                }
            }
            return brackets(fixLigatures(word, s.map { it.third }, kerned || always), s.map { it.third })
        }

        /**
         * الأقواس في السطر العربي تُخزَّن بشكلها أو بمعناها حسب البرنامج، فتأتي معكوسة: «)2001(». الموضع المرسوم لا يكذب:
         * القوس الملاصق ليسار الكلمة يفتح نحوها، والملاصق ليمينها يغلق.
         * @param glyphs أشكال الكلمة من اليسار إلى اليمين.
         */
        internal fun brackets(word: String, glyphs: List<String>): String {
            val g = glyphs.joinToString("") { normalize(it) }
            val at = g.indices.filter { g[it] in "()" }
            if (at.isEmpty() || at.size > 2 || word.count { it in "()" } != at.size || g.none { it.isLetterOrDigit() }) return word
            fun edge(i: Int, from: Int, to: Int) = (from until to).none { g[it].isLetterOrDigit() }
            // من اليسار: الأول يفتح والثاني يغلق؛ والوحيد يُعرف من جهته
            val shape = when {
                at.size == 2 -> "()"
                edge(at[0], 0, at[0]) -> "("
                edge(at[0], at[0] + 1, g.length) -> ")"
                else -> return word
            }
            if (word.any { it in '\u0620'..'\u064A' }) {
                // الكلمة العربية من اليمين: يمينها أولها
                val own = shape.reversed().map { if (it == '(') ')' else '(' }
                var k = 0
                return word.map { if (it in "()") own[k++] else it }.joinToString("")
            }
            var k = 0
            val seen = g.map { if (it in "()") shape[k++] else it }.joinToString("")
            // الفاصلة على اليسار تأتي بعد الكلمة في السطر العربي
            // أما «.(Deep Learning)» فالنقطة لما بعد آخر الجملة الإنجليزية لا لكلمتها الأولى
            val tail = seen.takeWhile { it in ".،,:؛;" }
            // ورقم وحده في السطر العربي يُغلق القوس عن يساره: «(كريم، 2014)،»
            if (shape == "(") return if (seen.any { it.isLetter() }) seen else seen.drop(tail.length + 1) + ")" + tail.reversed()
            return seen.drop(tail.length) + tail.reversed()
        }

        /** @param glyphs أشكال الكلمة من اليسار إلى اليمين كما تظهر. الشك (حروف لا تتطابق) يُبقي الكلمة كما هي. */
        internal fun fixLigatures(word: String, glyphs: List<String>, always: Boolean = false): String {
            fun arabic(c: Char) = c in '\u0620'..'\u064A'
            val gs = glyphs.map { normalize(it) }
            if (!always && gs.none { g -> g.count(::arabic) >= 2 }) return word
            fun ltr(g: String) = g.any { it.isDigit() || it.isLetter() && it < '\u0590' }
            val out = StringBuilder()
            var i = gs.lastIndex
            while (i >= 0) {
                if (!ltr(gs[i])) {
                    val g = gs[i--]
                    // بعض الملفات تخزّن الشكل مقلوبًا أصلًا: الألف لا تتصل بما بعدها، فـ«ال» في شكل واحد هي «لا»
                    // وكذلك «لم» و«لج» و«لح» بعد «ا» التعريف أو أول الكلمة؛ لا في آخرها («حامل»)
                    val head = out.length < 3 && start.matches(out)
                    out.append(if (g.length == 2 && g[1] == 'ل' && (g[0] in "اأإآ" || head && g[0] in "مجحخ")) "ل" + g[0] else g)
                    continue
                }
                // رقم أو كلمة لاتينية: من اليسار إلى اليمين
                var j = i
                // «1.5» و«2019/3» رقم واحد
                while (j > 0 && (ltr(gs[j - 1]) || j > 1 && gs[j - 1].length == 1 && gs[j - 1][0] in ".,:/%@_-" && ltr(gs[j - 2]))) j--
                for (k in j..i) out.append(gs[k])
                i = j - 1
            }
            val s = out.toString()
            return if (s.toList().sorted() == word.toList().sorted()) s else word
        }
    }
}
