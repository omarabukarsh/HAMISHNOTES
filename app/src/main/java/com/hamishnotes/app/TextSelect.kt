package com.hamishnotes.app

/** تحديد النص بالضغط المطوّل: ترتيب الكلمات، وشكل التحديد ومقبضاه. السطر العربي يبدأ من يمينه. */
internal object TextSelect {
    /** فهارس كلمات الصفحة بترتيب القراءة: عمودًا بعد عمود إن عُرفت الأعمدة، والسطر العربي من اليمين. */
    fun order(page: RichPage?, words: List<OcrWord>): IntArray {
        val seq = page?.let { RichText.columnOrder(it, words) } ?: IntArray(words.size) { it }
        val out = IntArray(seq.size)
        var i = 0
        while (i < seq.size) {
            var j = i
            while (j < seq.size && words[seq[j]].line == words[seq[i]].line) j++
            val run = seq.slice(i until j)
            // «line» هنا يحمل فهرس الكلمة ليُعرف مكانها بعد الترتيب
            val ws = run.map { k -> words[k].let { RichWord(it.text, it.l, it.t, it.r, it.b, k, 0) } }
            val ids = if (RichText.isRtl(ws)) RichText.lineOrder(ws, true).map { it.line } else run
            for ((n, k) in ids.withIndex()) out[i + n] = k
            i = j
        }
        return out
    }

    /** الكلمات من [a] إلى [b] بالترتيب، أيهما جاء أولًا. */
    fun between(order: IntArray, a: Int, b: Int): List<Int> {
        val x = order.indexOf(a)
        val y = order.indexOf(b)
        if (x < 0 || y < 0) return emptyList()
        return order.slice(minOf(x, y)..maxOf(x, y))
    }

    /** نص الكلمات المختارة كما يُنسخ: كل سطر في سطره، والكلمة العربية المقطوعة موصولة. */
    fun text(words: List<OcrWord>, picked: List<Int>): String {
        val join = ArabicLayer.spaced(words)
        val sb = StringBuilder()
        var last: OcrWord? = null
        for (i in picked) {
            val w = words.getOrNull(i) ?: continue
            last?.let { p -> if (!(join && ArabicLayer.glued(p, w))) sb.append(if (w.line == p.line) " " else "\n") }
            sb.append(ArabicLayer.fix(w.text))
            last = w
        }
        return sb.toString()
    }

    /** سطر من التحديد: حدوده، وهل بدايته من اليمين. */
    class Line(var l: Float, var t: Float, var r: Float, var b: Float, val rtl: Boolean)

    fun lines(words: List<OcrWord>, picked: List<Int>): List<Line> {
        val rtl = HashMap<Int, Boolean>()
        fun dir(line: Int) = rtl.getOrPut(line) {
            RichText.isRtl(words.filter { it.line == line }.map { RichWord(it.text, it.l, it.t, it.r, it.b, 0, 0) })
        }
        val out = ArrayList<Line>()
        var cur = Int.MIN_VALUE
        for (i in picked) {
            val w = words.getOrNull(i) ?: continue
            val last = out.lastOrNull()
            val h = w.b - w.t
            val near = last != null && w.line == cur && if (last.rtl) w.r <= last.r + h else w.l >= last.l - h
            if (last != null && near) {
                last.l = minOf(last.l, w.l)
                last.t = minOf(last.t, w.t)
                last.r = maxOf(last.r, w.r)
                last.b = maxOf(last.b, w.b)
            } else {
                out.add(Line(w.l, w.t, w.r, w.b, dir(w.line)))
                cur = w.line
            }
        }
        // لا فراغ بين سطرين متتاليين
        for ((c, n) in out.zipWithNext()) {
            val gap = n.t - c.b
            if (gap > 0f && gap < (c.b - c.t) * 0.9f) {
                val mid = (c.b + n.t) / 2f
                c.b = mid
                n.t = mid
            }
        }
        return out
    }

    /** المقبض: خط رأسي عند x، والدائرة خارج النص (يسارها حين يكون النص على يمين الخط). */
    class Knob(val x: Float, val t: Float, val b: Float, val left: Boolean)

    /** مقبضا البداية والنهاية: البداية يمين السطر العربي ويسار الإنجليزي، والنهاية بعكسها. */
    fun knobs(lines: List<Line>): Pair<Knob, Knob>? {
        val f = lines.firstOrNull() ?: return null
        val e = lines.last()
        return (if (f.rtl) Knob(f.r, f.t, f.b, false) else Knob(f.l, f.t, f.b, true)) to
            (if (e.rtl) Knob(e.l, e.t, e.b, true) else Knob(e.r, e.t, e.b, false))
    }
}
