package com.hamishnotes.app

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * علامة الكتابة المربوطة بالتسجيل: دائرة تشغيل وخط مرسومان كأنهما بالقلم بجانب كل فقرة كُتبت أثناء تسجيل.
 * تُرسم على الشاشة فقط (لا تُحفظ مع الخطوط ولا تدخل في التصدير)، وتحت طبقات الكتابة فلا تغطي حرفًا.
 */

/** فقرة كُتبت أثناء تسجيل. الحدود بوحدات عرض الصفحة. side: -1 العلامة يسارها، 1 يمينها. */
internal class AudioPara(val rec: String, val first: Long, val last: Long, val box: Rect, val side: Int) {
    val id = "$rec:$first"
}

internal object AudioMarks {
    /** يبدأ التشغيل قبل أول خط بثانيتين، كما في شريط التحديد. */
    const val LEAD = 2000L

    /** المساحة التي تحتاجها العلامة بجانب الفقرة (dp). */
    const val ROOM = 40f

    fun fromMs(p: AudioPara, recStart: Long): Long = (p.first - recStart - LEAD).coerceAtLeast(0L)

    private class Node(val s: Ink, val b: Rect)

    private fun bounds(s: Ink): Rect {
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (p in s.pts) { l = min(l, p.x); t = min(t, p.y); r = max(r, p.x); b = max(b, p.y) }
        return Rect(l, t, r, b)
    }

    /**
     * يجمع خطوط القلم المكتوبة أثناء تسجيل في فقرات: المتقارب معًا، والتسجيلان المختلفان لا يجتمعان.
     * room: عرض العلامة بوحدات عرض الصفحة. خارج الخيط الرئيسي.
     */
    fun paragraphs(strokes: List<Ink>, recs: List<AudioNotes.Rec>, lang: Int, room: Float): List<AudioPara> {
        if (recs.isEmpty()) return emptyList()
        fun recOf(t: Long) = if (t <= 0) null else recs.firstOrNull { t >= it.start && t <= it.start + it.durationMs }
        val out = ArrayList<AudioPara>()
        val byRec = LinkedHashMap<String, ArrayList<Ink>>()
        for (s in strokes) if (HandwritingLayout.eligible(s)) recOf(s.t)?.let { byRec.getOrPut(it.id) { ArrayList() }.add(s) }
        for ((rec, list) in byRec) {
            val h = InkToText.writingHeight(list).coerceIn(0.008f, 0.06f)
            for (g in groups(list, 1.8f * h, 0.9f * h)) {
                val b = g.map { it.b }.reduce { x, y -> Rect(min(x.left, y.left), min(x.top, y.top), max(x.right, y.right), max(x.bottom, y.bottom)) }
                // نقطة أو شرطة شاردة ليست فقرة
                if (max(b.width, b.height) < 0.4f * h) continue
                val ink = g.map { it.s }
                out.add(AudioPara(rec, ink.minOf { it.t }, ink.maxOf { it.t }, b, side(ink, b, lang, room)))
            }
        }
        return out.sortedBy { it.box.top }
    }

    /** مجموعات متصلة: خطان متجاوران إن كان الفراغ بين مستطيليهما أقل من (gx, gy). بترتيب الرسم داخل كل مجموعة. */
    private fun groups(list: List<Ink>, gx: Float, gy: Float): List<List<Node>> {
        val n = list.map { Node(it, bounds(it)) }
        val up = IntArray(n.size) { it }
        fun root(i: Int): Int { var k = i; while (up[k] != k) { up[k] = up[up[k]]; k = up[k] }; return k }
        val order = n.indices.sortedBy { n[it].b.top }
        val tall = n.maxOf { it.b.height }
        for (a in order.indices) {
            val i = order[a]
            var c = a - 1
            while (c >= 0) {
                val j = order[c--]
                if (n[j].b.top + tall + gy < n[i].b.top) break
                val p = n[i].b; val q = n[j].b
                if (p.left - gx <= q.right && q.left - gx <= p.right && p.top - gy <= q.bottom && q.top - gy <= p.bottom) up[root(i)] = root(j)
            }
        }
        return n.indices.groupBy { root(it) }.values.map { l -> l.map { n[it] } }
    }

    /** يمين العربية ويسار غيرها؛ وإن جُهل الاتجاه أو لم تتسع جهته فالجهة الأوسع. */
    private fun side(ink: List<Ink>, b: Rect, lang: Int, room: Float): Int {
        val wide = if (1f - b.right > b.left) 1 else -1
        val want = when (rtl(ink, lang)) { true -> 1; false -> -1; null -> wide }
        val free = if (want == 1) 1f - b.right else b.left
        return if (free >= room) want else wide
    }

    /** اتجاه أغلب الكلمات، أو null إن لم يكشفه الخط (يتبع الافتراضي في الحالتين). */
    private fun rtl(ink: List<Ink>, lang: Int): Boolean? {
        if (lang == HwLang.ARABIC) return true
        if (lang == HwLang.ENGLISH) return false
        fun vote(default: Boolean): Boolean? {
            val w = HandwritingLayout.lines(ink, lang, default).flatMap { l -> l.runs.flatMap { it.words } }
            return if (w.isEmpty()) null else w.count { it.rtl } * 2 > w.size
        }
        val a = vote(true)
        return if (a != null && a == vote(false)) a else null
    }

    /**
     * الفقرة التي يُسمع ما كُتب فيها الآن: آخر فقرة بدأ وقتها. starts: بدايات فقرات هذا التسجيل في الصفحات المعروضة.
     * تعيد التقدم داخلها (0..1)، أو null إن لم تكن هي.
     */
    fun progress(p: AudioPara, recStart: Long, durationMs: Long, pos: Long, starts: Collection<Long>): Float? {
        val from = fromMs(p, recStart)
        val next = starts.filter { it > from }.minOrNull() ?: Long.MAX_VALUE
        if (pos < from - 300 || pos >= next) return null
        val to = min(min(p.last - recStart + LEAD, next), durationMs).coerceAtLeast(from + 1000)
        return ((pos - from).toFloat() / (to - from)).coerceIn(0f, 1f)
    }

    // ---------- الألوان ----------

    val BASE = Color(0xFF1265DB)

    /** مزج مباشر في sRGB. */
    fun mix(a: Color, b: Color, t: Float) =
        Color(a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t)

    /** يقرّب اللون من الأسود أو الأبيض (أيهما أوضح على الورقة) حتى يبلغ التباين المطلوب. */
    fun adapt(base: Color, bg: Color, min: Float = 5f): Color {
        if (contrastRatio(base, bg) >= min) return base
        val to = bestOn(bg)
        for (i in 1..24) mix(base, to, i * 0.04f).let { if (contrastRatio(it, bg) >= min) return it }
        return to
    }

    /** أخف ما يبقى مقروءًا من اللون على الورقة. */
    fun softer(col: Color, bg: Color, min: Float = 3.5f): Color {
        for (i in 0..23) mix(bg, col, 0.3f + i * 0.03f).let { if (contrastRatio(it, bg) >= min) return it }
        return col
    }

    /** لون الورقة تحت العلامة من صورة الصفحة (الوسيط: لا تغيّره حروف أو أسطر رفيعة). area بوحدات عرض الصفحة. */
    fun paperAt(bmp: Bitmap, area: Rect): Color {
        val w = bmp.width
        val px = ArrayList<Int>(144)
        for (i in 0 until 12) for (j in 0 until 12) {
            val x = ((area.left + area.width * (i + 0.5f) / 12f) * w).toInt().coerceIn(0, w - 1)
            val y = ((area.top + area.height * (j + 0.5f) / 12f) * w).toInt().coerceIn(0, bmp.height - 1)
            px.add(bmp.getPixel(x, y))
        }
        fun mid(shift: Int) = px.map { (it shr shift) and 0xFF }.sorted()[px.size / 2]
        return Color(mid(16), mid(8), mid(0))
    }

    // ---------- الرسم بأسلوب القلم ----------

    /** خط قلم: يمر بالنقاط (Catmull-Rom) وتتغير سماكته كضغط اليد، ويرق طرفاه بقدر taper. */
    fun outline(pts: List<Offset>, w: Float, sd: Float, taper: Float): List<Offset> {
        val c = ArrayList<Offset>(pts.size * 14 + 1)
        for (i in 0 until pts.size - 1) {
            val p0 = pts[max(0, i - 1)]; val p1 = pts[i]; val p2 = pts[i + 1]; val p3 = pts[min(pts.size - 1, i + 2)]
            for (k in 0 until 14) {
                val t = k / 14f; val t2 = t * t; val t3 = t2 * t
                fun q(a: Float, b: Float, d: Float, e: Float) =
                    0.5f * (2 * b + (d - a) * t + (2 * a - 5 * b + 4 * d - e) * t2 + (3 * b - a - 3 * d + e) * t3)
                c.add(Offset(q(p0.x, p1.x, p2.x, p3.x), q(p0.y, p1.y, p2.y, p3.y)))
            }
        }
        c.add(pts.last())
        val n = c.size
        val left = ArrayList<Offset>(n); val right = ArrayList<Offset>(n)
        for (i in 0 until n) {
            val u = i / (n - 1f)
            val hw = w / 2f * (taper + (1 - taper) * min(1f, min(u, 1 - u) / 0.12f)) *
                (1 + 0.17f * sin(u * 9 + sd * 2.1f) + 0.08f * sin(u * 23 + sd))
            val d = c[min(n - 1, i + 1)] - c[max(0, i - 1)]
            val len = hypot(d.x, d.y).coerceAtLeast(1e-4f)
            val nx = -d.y / len * hw; val ny = d.x / len * hw
            left.add(Offset(c[i].x + nx, c[i].y + ny)); right.add(Offset(c[i].x - nx, c[i].y - ny))
        }
        return left + right.asReversed()
    }

    private fun Path.pen(pts: List<Offset>, w: Float, sd: Float, taper: Float) {
        outline(pts, w, sd, taper).forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }
        close()
    }

    private fun pen(pts: List<Offset>, w: Float, sd: Float, taper: Float) = Path().apply { pen(pts, w, sd, taper) }

    const val R = 13f

    fun ring(sd: Float): Path {
        val st = -2.2f + sin(sd) * 0.25f
        return pen((0..18).map { i ->
            val u = i / 18f; val a = st + u * 7f
            val k = 1.15f - 0.27f * u + 0.035f * sin(a * 2 + sd) + 0.02f * sin(a * 3 + sd * 1.7f)
            Offset(cos(a) * R * k * 1.04f, sin(a) * R * k * 0.97f)
        }, 2.2f, sd, 0.35f)
    }

    fun triangle(sd: Float): Path {
        val r = R * 0.82f; val cx = 0.4f
        val s = sin(sd) * 0.05f
        val a = Offset(cx - r * 0.36f, -r * 0.56f); val b = Offset(cx + r * (0.62f + s), r * 0.02f); val c = Offset(cx - r * 0.4f, r * 0.56f)
        return Path().apply {
            pen(listOf(Offset(a.x + 0.3f, a.y - 0.6f), Offset((a.x + b.x) / 2 + 0.3f, (a.y + b.y) / 2 - 0.5f), b), 2.3f, sd, 0.8f)
            pen(listOf(b, Offset((c.x + b.x) / 2 - 0.2f, (c.y + b.y) / 2 + 0.6f), c), 2.3f, sd + 1, 0.8f)
            pen(listOf(Offset(c.x + 0.2f, c.y + 0.7f), Offset(cx - r * 0.45f, 0f), Offset(a.x - 0.3f, a.y - 0.8f)), 2.3f, sd + 2, 0.8f)
        }
    }

    fun bars(sd: Float): Path = Path().apply {
        for (k in intArrayOf(-1, 1)) pen(
            listOf(Offset(k * R * 0.28f + 0.4f, -R * 0.5f), Offset(k * R * 0.27f - 0.5f * k, 0f), Offset(k * R * 0.3f - 0.3f, R * 0.52f)),
            2.8f, sd + k, 0.8f
        )
    }

    fun hatch(sd: Float): Path = Path().apply {
        for (i in 0 until 5) {
            val o = -8 + i * 4.2f
            val h = sqrt(max(0f, (R - 1.5f) * (R - 1.5f) - o * o))
            pen(listOf(Offset(o - h * 0.62f, h * 0.75f), Offset(o + 0.3f, 0.4f), Offset(o + h * 0.62f, -h * 0.75f)), 2.2f, sd + i, 0.7f)
        }
    }

    /** الخط الجانبي من تحت الدائرة بطول len، متموج قليلًا. */
    fun line(len: Float, w: Float, sd: Float): Path {
        val n = max(3, (len / 16f).roundToInt())
        return pen((0..n).map { Offset(sin(it * 1.9f + sd) * 1.3f, len * it / n) }, w, sd, 0.45f)
    }

    /** بداية الخط تحت مركز الدائرة. */
    const val LINE_TOP = R + 6f

    /** حجم العلامة: ثابت على الجهاز اللوحي، ويتبع عرض الصفحة عند التصغير والتكبير بحدود. */
    fun unit(pageW: Float, density: Float): Float = (pageW / density / 800f).coerceIn(0.72f, 1.5f) * density

    /** مواضع مراكز الدوائر بالبكسل: داخل الصفحة، ولا تتراكب دائرتان. */
    fun centers(list: List<AudioPara>, w: Float, h: Float, u: Float): List<Offset> {
        val edge = (R * 1.2f + 2f) * u
        val out = ArrayList<Offset>()
        for (p in list) {
            val x = (if (p.side < 0) p.box.left * w - 24 * u else p.box.right * w + 24 * u).coerceIn(edge, max(edge, w - edge))
            var y = p.box.top * w + 14 * u
            out.filter { abs(it.x - x) < 2 * edge }.sortedBy { it.y }.forEach { if (abs(it.y - y) < 2 * edge) y = it.y + 2 * edge }
            out.add(Offset(x, y.coerceIn(edge, max(edge, h - edge))))
        }
        return out
    }
}

/** علامة جاهزة للرسم: ألوانها ومساراتها (بوحدات العلامة، والأصل مركز الدائرة). */
internal class AudioMarkArt(val para: AudioPara, val center: Offset, val u: Float, len: Float, val bg: Color) {
    val sd = (para.first % 997) / 100f
    val len = if (len > 8f) len else 0f
    val col = AudioMarks.adapt(AudioMarks.BASE, bg)
    val soft = AudioMarks.softer(col, bg)
    val shade = AudioMarks.mix(bg, col, 0.27f)
    val ring = AudioMarks.ring(sd)
    val tri = AudioMarks.triangle(sd)
    val bars = AudioMarks.bars(sd)
    val hatch = AudioMarks.hatch(sd)
    val idle = if (this.len > 0f) AudioMarks.line(this.len, 2.5f, sd) else null
    val thin = if (this.len > 0f) AudioMarks.line(this.len, 1.9f, sd) else null
    val done = if (this.len > 0f) AudioMarks.line(this.len, 3.4f, sd) else null
}

/** يرسم العلامة. active: 0 ساكنة .. 1 هذه الفقرة تُسمع؛ sound: 0 مثلث .. 1 إيقاف (يتبدلان بتلاشٍ). */
internal fun DrawScope.drawAudioMark(m: AudioMarkArt, active: Float, sound: Float, progress: Float) {
    drawContext.canvas.save()
    drawContext.transform.scale(m.u, m.u, Offset.Zero)
    drawCircle(m.bg, AudioMarks.R - 0.5f, Offset.Zero)
    if (sound > 0f) drawPath(m.hatch, m.shade, alpha = sound)
    drawPath(m.ring, m.col)
    if (sound < 1f) drawPath(m.tri, m.col, alpha = 1f - sound)
    if (sound > 0f) drawPath(m.bars, m.col, alpha = sound)
    if (m.idle != null && m.thin != null && m.done != null) translate(0f, AudioMarks.LINE_TOP) {
        if (active < 1f) drawPath(m.idle, m.soft, alpha = 1f - active)
        if (active > 0f) {
            drawPath(m.thin, m.soft, alpha = active)
            clipRect(-20f, -4f, 20f, m.len * progress) { drawPath(m.done, m.col, alpha = active) }
        }
    }
    drawContext.canvas.restore()
}

/** نقرة إصبع عند (x, y) بالبكسل داخل الصفحة: تشغّل تسجيل الفقرة أو توقفه. */
internal fun DocSession.audioMarkAt(page: Int, at: Offset, reach: Float): AudioPara? =
    audioMarks[page]?.filter { (it.center - at).getDistance() <= reach }?.minByOrNull { (it.center - at).getDistance() }?.para

internal fun DocSession.audioProgress(p: AudioPara): Float? {
    val rec = AudioNotes.playing?.takeIf { it.id == p.rec } ?: return null
    return AudioMarks.progress(p, rec.start, rec.durationMs, AudioNotes.playPos, audioStarts.values.flatten().filter { it.first == p.rec }.map { it.second })
}

internal fun DocSession.tapAudioMark(p: AudioPara) {
    if (audioProgress(p) != null) {
        AudioNotes.togglePause()
        return
    }
    val rec = AudioNotes.list(id).firstOrNull { it.id == p.rec } ?: return
    AudioNotes.play(rec, AudioMarks.fromMs(p, rec.start))
}

/** علامات صفحة واحدة. تُحسب خارج الخيط الرئيسي بعد أن تهدأ الكتابة، فلا تؤخر الرسم ولا التمرير. */
@Composable
internal fun BoxScope.AudioMarkLayer(s: DocSession, page: Int, strokes: List<Ink>, ratio: Float, wPx: Int, paper: Color?, bmp: Bitmap?, night: Boolean) {
    val density = LocalDensity.current.density
    // مستند بلا تسجيل (الغالب): لا حساب ولا رسم
    val recs = AudioNotes.known(s.id)
    LaunchedEffect(s.id) { AudioNotes.loadList(s.id) }
    val shown = remember { mutableStateListOf<Pair<AudioMarkArt, MutableTransitionState<Boolean>>>() }
    if (recs.isNullOrEmpty() && shown.isEmpty()) return
    val lang = PenPrefs.hwLang
    var art by remember { mutableStateOf<List<AudioMarkArt>>(emptyList()) }
    LaunchedEffect(strokes, recs, wPx, ratio, paper, bmp, night, lang) {
        if (wPx <= 0 || paper == null && bmp == null) return@LaunchedEffect
        delay(if (art.isEmpty()) 150L else 350L)
        art = withContext(Dispatchers.Default) {
            val w = wPx.toFloat()
            val u = AudioMarks.unit(w, density)
            val list = AudioMarks.paragraphs(strokes, recs.orEmpty(), lang, AudioMarks.ROOM * u / w)
            val at = AudioMarks.centers(list, w, w / ratio, u)
            list.mapIndexed { i, p ->
                val c = at[i]
                val r = AudioMarks.R * u
                val bg = paper ?: try {
                    AudioMarks.paperAt(bmp!!, Rect((c.x - r) / w, (c.y - r) / w, (c.x + r) / w, (c.y + r) / w))
                } catch (t: Throwable) {
                    Color.White
                }
                AudioMarkArt(p, c, u, (min(p.box.bottom * w, w / ratio) - c.y) / u - AudioMarks.LINE_TOP, if (night) nightOf(bg) else bg)
            }
        }
    }
    LaunchedEffect(art) {
        s.audioMarks[page] = art
        val starts = art.map { m -> m.para.rec to AudioMarks.fromMs(m.para, recs.orEmpty().first { it.id == m.para.rec }.start) }
        if (starts.isEmpty()) s.audioStarts.remove(page) else s.audioStarts[page] = starts
        val ids = art.associateBy { it.para.id }
        for (i in shown.indices) shown[i].let { (m, st) -> ids[m.para.id]?.let { shown[i] = it to st } ?: run { st.targetState = false } }
        for (m in art) shown.firstOrNull { it.first.para.id == m.para.id }?.let { it.second.targetState = true }
            ?: shown.add(m to MutableTransitionState(false).apply { targetState = true })
    }
    DisposableEffect(s, page) { onDispose { s.audioMarks.remove(page); s.audioStarts.remove(page) } }
    shown.toList().forEach { (m, st) ->
        key(m.para.id) {
            if (st.isIdle && !st.currentState && !st.targetState) LaunchedEffect(Unit) { shown.removeAll { it.second === st } }
            MarkView(s, m, st)
        }
    }
}

@Composable
private fun BoxScope.MarkView(s: DocSession, m: AudioMarkArt, st: MutableTransitionState<Boolean>) {
    val density = LocalDensity.current
    val now = s.audioProgress(m.para)
    val active by animateFloatAsState(if (now != null) 1f else 0f, tween(if (now != null) 220 else 160), label = "active")
    val sound by animateFloatAsState(if (now != null && !AudioNotes.paused) 1f else 0f, tween(if (now != null) 220 else 160), label = "sound")
    val prog by animateFloatAsState(now ?: 0f, if (now == null || now == 0f) tween(0) else tween(400, easing = LinearEasing), label = "progress")
    val half = (AudioMarks.R * 1.25f + 3f) * m.u
    val high = half + max(half, (AudioMarks.LINE_TOP + m.len + 3f) * m.u)
    val label = if (now != null && !AudioNotes.paused) L("إيقاف التسجيل مؤقتًا", "Pause recording") else L("تشغيل تسجيل هذه الفقرة", "Play this paragraph's recording")
    Box(
        Modifier.align(AbsoluteAlignment.TopLeft)
            .absoluteOffset { IntOffset((m.center.x - half).roundToInt(), (m.center.y - half).roundToInt()) }
    ) {
        val origin = TransformOrigin(0.5f, half / high)
        AnimatedVisibility(
            st,
            enter = fadeIn(tween(220)) + scaleIn(Motion.grow(), 0.6f, origin),
            exit = fadeOut(tween(160)) + scaleOut(tween(Motion.EXIT), 0.6f, origin)
        ) {
            Canvas(
                Modifier.size(with(density) { (2 * half).toDp() }, with(density) { high.toDp() })
                    .semantics { contentDescription = label; onClick { s.tapAudioMark(m.para); true } }
            ) {
                translate(half, half) { drawAudioMark(m, active, sound, prog) }
            }
        }
    }
}
