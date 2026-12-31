package com.hamishnotes.app

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * بيانات ويدجيز الشاشة الرئيسية: تُقرأ من ملفات التطبيق وتفضيلاته مباشرة،
 * فتعمل الويدجيز حتى والتطبيق مغلق.
 */
internal object WidgetData {
    const val PREFS = "mynotes_session"
    /** مفتاح ملف المراجعة المتباعدة لبطاقات الويدجت. */
    private const val SRS_KEY = "_widget"

    fun prefs(ctx: Context): SharedPreferences = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun repo(ctx: Context) = LibraryRepository(ctx.applicationContext)

    /** لغة الواجهة كما اختارها المستخدم داخل التطبيق. */
    fun applyLang(ctx: Context) {
        I18n.load(ctx, prefs(ctx))
    }

    // ---------- وقت الدراسة ----------

    fun stats(ctx: Context): Map<String, Long> =
        try { repo(ctx).loadStats() } catch (t: Throwable) { emptyMap() }

    fun dayMs(stats: Map<String, Long>, d: LocalDate): Long = stats[d.toString()] ?: 0L

    fun goalMs(ctx: Context): Long = prefs(ctx).getInt("goal_min", 60).coerceAtLeast(1) * 60_000L

    /** الأيام المتتالية التي دُرست فيها دقيقة أو أكثر (حتى اليوم أو أمس). */
    fun streak(stats: Map<String, Long>): Int {
        var d = LocalDate.now()
        if (dayMs(stats, d) < 60_000L) d = d.minusDays(1)
        var n = 0
        while (dayMs(stats, d) >= 60_000L) { n++; d = d.minusDays(1) }
        return n
    }

    /** أول يوم في الأسبوع (السبت). */
    fun weekStart(today: LocalDate = LocalDate.now()): LocalDate =
        today.with(TemporalAdjusters.previousOrSame(DayOfWeek.SATURDAY))

    fun weekMs(stats: Map<String, Long>): Long {
        val s = weekStart()
        return (0..6).sumOf { dayMs(stats, s.plusDays(it.toLong())) }
    }

    /** مدة مختصرة: «6س 10د» أو «43 د». */
    fun short(ms: Long): String {
        val m = ms / 60_000L
        val h = m / 60
        val mm = m % 60
        return when {
            h == 0L -> L("$mm د", "{1}m", mm)
            mm == 0L -> L("${h}س", "{1}h", h)
            else -> L("${h}س ${mm}د", "{1}h {2}m", h, mm)
        }
    }

    fun dayName(d: LocalDate): String {
        val ar = listOf("إثنين", "ثلاثاء", "أربعاء", "خميس", "جمعة", "سبت", "أحد")
        return if (I18n.english) d.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, I18n.locale).removeSuffix(".")
        else ar[d.dayOfWeek.value - 1]
    }

    fun longDate(d: LocalDate): String =
        d.format(DateTimeFormatter.ofPattern("EEEE d MMMM", I18n.locale))

    /** «Fri 18 Dec» للمقاسات الضيقة. */
    fun shortDate(d: LocalDate): String =
        d.format(DateTimeFormatter.ofPattern(if (I18n.english) "EEE d MMM" else "EEEE d MMMM", I18n.locale))

    // ---------- المكتبة ----------

    fun library(ctx: Context): List<DocEntry> =
        try { repo(ctx).loadIndex() } catch (t: Throwable) { emptyList() }

    fun lastDoc(lib: List<DocEntry>): DocEntry? = lib.filter { !it.locked }.maxByOrNull { it.lastOpened }

    fun recents(lib: List<DocEntry>, n: Int): List<DocEntry> =
        lib.filter { !it.isMap }.sortedByDescending { it.lastOpened }.take(n)

    /** «قبل ساعة»، «أمس»، «الأحد»… */
    fun ago(t: Long): String {
        if (t <= 0L) return ""
        val now = System.currentTimeMillis()
        val min = (now - t) / 60_000L
        val day = java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        val days = LocalDate.now().toEpochDay() - day.toEpochDay()
        return when {
            min < 2 -> L("الآن", "now")
            min < 60 -> L("قبل $min د", "{1}m ago", min)
            days == 0L -> { val h = min / 60; if (h <= 1) L("قبل ساعة", "an hour ago") else L("قبل $h ساعات", "{1}h ago", h) }
            days == 1L -> L("أمس", "yesterday")
            days == 2L -> L("قبل يومين", "2 days ago")
            days < 7 -> dayName(day).let { if (I18n.english) it else "ال$it" }
            else -> L("قبل $days يومًا", "{1} days ago", days)
        }
    }

    // ---------- الامتحانات ----------

    data class Exam(val subject: String, val daysLeft: Long, val date: LocalDate, val time: String? = null) {
        /** التاريخ ومعه الساعة إن حُددت. */
        fun at(date: String): String = if (time == null) date else "$date · $time"
    }

    /** الأيام الكاملة حتى ساعة الامتحان كشارة المكتبة؛ وفي آخر 24 ساعة: يوم إن كان غدًا، و0 إن كان اليوم. */
    fun nearestExam(ctx: Context): Exam? = nextExam(prefs(ctx))?.let { e ->
        val calendar = e.day - LocalDate.now().toEpochDay()
        Exam(
            e.subject, if (e.left.timed && e.left.days > 0) e.left.days else calendar.coerceIn(0, if (e.left.timed) 1 else Long.MAX_VALUE),
            LocalDate.ofEpochDay(e.day), e.minute?.let { clockText(ctx, it) }
        )
    }

    fun daysWord(n: Long): String = when {
        I18n.english -> L("", "{1|day|days}", n)
        n == 1L -> "يوم"
        n == 2L -> "يومان"
        n in 3..10 -> "أيام"
        else -> "يومًا"
    }

    // ---------- المواد هذا الشهر ----------

    /** وقت كل مادة هذا الشهر (القراءة + التركيز)، الأكثر أولًا. */
    fun subjectsMonth(stats: Map<String, Long>, lib: List<DocEntry>): List<Pair<String, Long>> {
        val today = LocalDate.now()
        val first = today.withDayOfMonth(1)
        val keys = (0 until today.lengthOfMonth()).map { first.plusDays(it.toLong()).toString() }.toSet()
        val byId = lib.associateBy { it.id }
        val out = HashMap<String, Long>()
        stats.forEach { (k, v) ->
            if (k.startsWith("focus|")) {
                val rest = k.removePrefix("focus|")
                val bar = rest.indexOf('|')
                if (bar > 0 && rest.substring(0, bar) in keys) {
                    val s = rest.substring(bar + 1)
                    out[s] = (out[s] ?: 0L) + v
                }
            } else if (!k.startsWith("pomo|")) {
                val bar = k.indexOf('|')
                if (bar > 0 && k.substring(0, bar) in keys) {
                    val e = byId[k.substring(bar + 1)] ?: return@forEach
                    val s = subjectOf(e.folder)
                    out[s] = (out[s] ?: 0L) + v
                }
            }
        }
        return out.filter { it.value >= 60_000L }.toList()
            .map { (k, v) -> (k.ifEmpty { L("بدون موضوع", "No topic") }) to v }
            .sortedByDescending { it.second }
    }

    // ---------- البطاقات والمراجعة المتباعدة ----------

    data class WCard(val card: Card, val subject: String)

    @Volatile private var cardsCache: List<WCard>? = null
    @Volatile private var cardsAt = 0L

    /** تغيّرت البطاقات في التطبيق: يُعاد جمعها في التحديث التالي. */
    fun invalidateCards() { cardsCache = null }

    /** كل البطاقات (بطاقات المستندات غير المقفلة والبطاقات بلا ملف). تُخزَّن مؤقتًا لأن قراءتها ثقيلة. */
    fun allCards(ctx: Context): List<WCard> {
        cardsCache?.let { if (System.currentTimeMillis() - cardsAt < 30 * 60_000L) return it }
        val out = ArrayList<WCard>()
        val repo = repo(ctx)
        library(ctx).filter { !it.locked && !it.isMap }.forEach { e ->
            try {
                repo.loadDocData(e.id).cards.forEach { if (it.front.isNotBlank()) out.add(WCard(it, subjectOf(e.folder))) }
            } catch (_: Throwable) {}
        }
        try {
            val sp = ctx.getSharedPreferences("hamish_cards", Context.MODE_PRIVATE)
            val arr = org.json.JSONArray(sp.getString("loose", "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val c = Card(o.getString("id"), o.optString("f"), o.optString("b"))
                if (c.front.isNotBlank()) out.add(WCard(c, subjectOf(o.optString("folder", ""))))
            }
        } catch (_: Throwable) {}
        cardsCache = out
        cardsAt = System.currentTimeMillis()
        return out
    }

    fun srs(ctx: Context): Map<String, SrsState> = try { repo(ctx).loadSrs(SRS_KEY) } catch (t: Throwable) { emptyMap() }

    suspend fun saveSrs(ctx: Context, m: Map<String, SrsState>) = repo(ctx).saveSrs(SRS_KEY, m)

    fun due(ctx: Context): List<WCard> {
        val all = allCards(ctx)
        val ids = Flashcards.dueCards(all.map { it.card }, srs(ctx)).map { it.id }.toSet()
        return all.filter { it.card.id in ids }
    }

    /** ما رُوجع اليوم من الويدجت (لعدّاد «3 / 24»). */
    fun reviewedToday(ctx: Context): Int {
        val p = prefs(ctx)
        return if (p.getString("wg_rev_day", "") == LocalDate.now().toString()) p.getInt("wg_rev_done", 0) else 0
    }

    // ---------- المؤقت ----------

    data class Timer(
        val phase: Int, val paused: Boolean, val endsAt: Long, val leftMs: Long,
        val session: Int, val subject: String, val phaseMs: Long
    ) {
        val left get() = if (paused) leftMs else (endsAt - System.currentTimeMillis()).coerceAtLeast(0L)
        val frac get() = if (phaseMs <= 0) 0f else (1f - left.toFloat() / phaseMs).coerceIn(0f, 1f)
    }

    fun timer(ctx: Context): Timer {
        val c = AppController
        val p = prefs(ctx)
        if (c.ready) {
            return Timer(c.pomoPhase, c.pomoPaused, c.pomoEndsAtMs, c.pomoLeftMs, c.pomoSession, c.pomoSubject, c.pomoPhaseMin * 60_000L)
        }
        val phase = p.getInt("pt_phase", 0)
        val min = if (phase == 2) p.getInt("pt_break", 5) else p.getInt("pomo_study", 25)
        return Timer(
            phase, p.getBoolean("pt_paused", false), p.getLong("pt_end", 0L), p.getLong("pt_left", 0L),
            p.getInt("pt_session", 1), p.getString("pt_subject", "") ?: "", min * 60_000L
        )
    }

    fun clock(ms: Long): String {
        val s = (ms + 999) / 1000
        return "%02d:%02d".format(Locale.US, s / 60, s % 60)
    }

    // ---------- الرسومات (حلقات، خريطة الدراسة) ----------

    /** حلقة تقدّم بالبكسل (تُرسم صورةً لأن الويدجيز لا تدعم الرسم المباشر). */
    fun ring(ctx: Context, sizeDp: Int, strokeDp: Float, frac: Float, color: Int, track: Int): Bitmap {
        val d = ctx.resources.displayMetrics.density
        val px = (sizeDp * d).toInt().coerceAtLeast(8)
        val sw = strokeDp * d
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = sw; strokeCap = Paint.Cap.ROUND }
        val r = RectF(sw / 2, sw / 2, px - sw / 2, px - sw / 2)
        p.color = track
        cv.drawArc(r, 0f, 360f, false, p)
        if (frac > 0f) {
            p.color = color
            cv.drawArc(r, -90f, 360f * frac.coerceIn(0.01f, 1f), false, p)
        }
        return b
    }

    /** دائرة يوم من أيام الأسبوع: 0 لم يُدرس، 1 دُرس، 2 اليوم. */
    fun dayDot(ctx: Context, state: Int): Bitmap {
        val d = ctx.resources.displayMetrics.density
        val px = (22 * d).toInt()
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        val c = px / 2f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        when (state) {
            1 -> {
                p.color = 0x66FFFFFF; cv.drawCircle(c, c, 10 * d, p)
                p.color = 0xFFFFFFFF.toInt(); cv.drawCircle(c, c, 5 * d, p)
            }
            2 -> {
                p.color = 0x55FFFFFF; cv.drawCircle(c, c, 11 * d, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = 3 * d; p.color = 0xFFFFFFFF.toInt(); cv.drawCircle(c, c, 7.5f * d, p)
            }
            else -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = 0x8CFFFFFF.toInt(); cv.drawCircle(c, c, 9 * d, p)
            }
        }
        return b
    }

    private val heatLevels = intArrayOf(0x268A94A6, 0x5C3F86E8, 0x993F86E8.toInt(), 0xD13F86E8.toInt(), 0xFF3F86E8.toInt())

    private fun heatLevel(ms: Long, goal: Long) = when {
        ms < 60_000L -> 0
        ms < goal / 4 -> 1
        ms < goal / 2 -> 2
        ms < goal -> 3
        else -> 4
    }

    /** أيام هذا الأسبوع صفًّا واحدًا (لخريطة الدراسة بصف واحد). الأيام القادمة باهتة. */
    fun weekStrip(ctx: Context, stats: Map<String, Long>, goal: Long, cellDp: Float, gapDp: Float): Bitmap {
        val d = ctx.resources.displayMetrics.density
        val cell = cellDp * d
        val gap = gapDp * d
        val b = Bitmap.createBitmap((7 * cell + 6 * gap).toInt().coerceAtLeast(1), cell.toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val today = LocalDate.now()
        val s = weekStart(today)
        for (i in 0 until 7) {
            val day = s.plusDays(i.toLong())
            p.color = if (day.isAfter(today)) 0x128A94A6 else heatLevels[heatLevel(dayMs(stats, day), goal)]
            val x = i * (cell + gap)
            cv.drawRoundRect(RectF(x, 0f, x + cell, cell), 3 * d, 3 * d, p)
        }
        return b
    }

    /** خريطة الدراسة: أعمدة الأسابيع (الأحدث يمينًا)، كل مربع يوم، ولونه حسب نسبته من هدف اليوم. */
    fun heatmap(ctx: Context, stats: Map<String, Long>, goal: Long, weeks: Int, cellDp: Float = 13f, gapDp: Float = 4f): Bitmap {
        val d = ctx.resources.displayMetrics.density
        val cell = cellDp * d
        val gap = gapDp * d
        val w = (weeks * cell + (weeks - 1) * gap).toInt()
        val h = (7 * cell + 6 * gap).toInt()
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val levels = intArrayOf(0x268A94A6, 0x5C3F86E8, 0x993F86E8.toInt(), 0xD13F86E8.toInt(), 0xFF3F86E8.toInt())
        val today = LocalDate.now()
        val firstWeek = weekStart(today).minusWeeks((weeks - 1).toLong())
        for (col in 0 until weeks) for (row in 0 until 7) {
            val day = firstWeek.plusDays((col * 7 + row).toLong())
            if (day.isAfter(today)) continue
            val ms = dayMs(stats, day)
            val lv = when {
                ms < 60_000L -> 0
                ms < goal / 4 -> 1
                ms < goal / 2 -> 2
                ms < goal -> 3
                else -> 4
            }
            p.color = levels[lv]
            val x = col * (cell + gap)
            val y = row * (cell + gap)
            cv.drawRoundRect(RectF(x, y, x + cell, y + cell), 3 * d, 3 * d, p)
        }
        return b
    }
}
