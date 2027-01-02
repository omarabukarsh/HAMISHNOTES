package com.hamishnotes.app

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.ui.graphics.Color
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

    fun dayName(d: LocalDate): String {
        val ar = listOf("إثنين", "ثلاثاء", "أربعاء", "خميس", "جمعة", "سبت", "أحد")
        return if (I18n.english) d.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, I18n.locale).removeSuffix(".")
        else ar[d.dayOfWeek.value - 1]
    }

    /** «Fri 18 Dec» للمقاسات الضيقة. */
    fun shortDate(d: LocalDate): String =
        d.format(DateTimeFormatter.ofPattern(if (I18n.english) "EEE d MMM" else "EEEE d MMMM", I18n.locale))

    // ---------- المكتبة ----------

    fun library(ctx: Context): List<DocEntry> =
        try { repo(ctx).loadIndex() } catch (t: Throwable) { emptyList() }

    fun lastDoc(lib: List<DocEntry>): DocEntry? = lib.filter { !it.locked }.maxByOrNull { it.lastOpened }

    fun recents(lib: List<DocEntry>, n: Int): List<DocEntry> =
        lib.filter { !it.isMap }.sortedByDescending { it.lastOpened }.take(n)

    // ---------- الامتحانات ----------

    /** أقرب امتحان وما بقي عليه بالأيام والساعات والدقائق إن حُددت ساعته. */
    fun exam(ctx: Context): WExam? = nextExam(prefs(ctx))?.let { e ->
        WExam(
            topicName(e.subject), topicColors(ctx)(e.subject), e.left.days.toInt(), e.left.hours, e.left.minutes, e.left.timed,
            shortDate(LocalDate.ofEpochDay(e.day)), e.minute?.let { clockText(ctx, it) }
        )
    }

    fun daysWord(n: Long): String = when {
        I18n.english -> L("", "{1|day|days}", n)
        n == 1L -> "يوم"
        n == 2L -> "يومان"
        n in 3..10 -> "أيام"
        else -> "يومًا"
    }

    // ---------- المواضيع والأسبوع ----------

    fun topicName(subject: String): String = subject.ifEmpty { L("بدون موضوع", "No topic") }

    /** لون كل موضوع كما اختير لمجلده، من المحفوظ كي تعمل الويدجت والتطبيق مغلق. */
    fun topicColors(ctx: Context): (String) -> Color {
        val o = try { org.json.JSONObject(prefs(ctx).getString("folder_colors", "{}") ?: "{}") } catch (_: Throwable) { org.json.JSONObject() }
        return { s -> if (s.isEmpty()) WGray else (FolderColor.entries.firstOrNull { it.name == o.optString(s) } ?: FolderColor.BLUE).face }
    }

    /** حرف اليوم تحت الرسم. */
    private fun dayLetter(d: LocalDate): String =
        if (I18n.english) d.dayOfWeek.getDisplayName(java.time.format.TextStyle.NARROW_STANDALONE, I18n.locale).let { if (it.firstOrNull()?.isDigit() != false) dayName(d).take(1) else it }
        else listOf("ن", "ث", "ر", "خ", "ج", "س", "ح")[d.dayOfWeek.value - 1]

    /** وقت اليوم والأسبوع والشهر والسلسلة، بالأرقام نفسها في Study stats. */
    fun study(ctx: Context): WStudy {
        val st = stats(ctx)
        val now = LocalDate.now()
        val goal = goalMs(ctx)
        val log = StudyLog(st, library(ctx), prefs(ctx).getInt("pomo_study", 25))
        val colors = topicColors(ctx)
        val first = weekStart(now)
        val week = (0..6).map { n ->
            val d = first.plusDays(n.toLong())
            WDay(dayLetter(d), log.report(d, goal).topics.map { colors(it.subject) to it.total }, dayMs(st, d), d == now)
        }
        val month = log.report((1..now.dayOfMonth).map { now.withDayOfMonth(it) }, goal)
        return WStudy(
            dayMs(st, now), goal, streak(st), week, weekMs(st), month.topics.map { WTopic(topicName(it.subject), colors(it.subject), it.total) },
            st.filterKeys { '|' !in it }, now
        )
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

    /** «10:45 PM» لوقت انتهاء المؤقت. */
    fun clockAt(ctx: Context, ms: Long): String {
        val t = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault())
        return clockText(ctx, t.hour * 60 + t.minute)
    }
}
