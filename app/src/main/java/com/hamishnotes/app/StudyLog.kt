package com.hamishnotes.app

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** فترة تركيز سجّلها المؤقت أو أضافها المستخدم: بدايتها ونهايتها (مللي ثانية) وموضوعها ("" = بدون موضوع). */
data class FocusPeriod(val start: Long, val end: Long, val subject: String) {
    val ms: Long get() = end - start
    val day: LocalDate get() = dayOfMs(start)
}

fun dayOfMs(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
fun hourStartMs(d: LocalDate, h: Int): Long = d.atTime(h, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
fun dayStartMs(d: LocalDate): Long = d.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

/** يقسم المدة عند منتصف الليل: كل جزء يُحسب لليوم الذي حدث فيه. */
fun splitByDay(from: Long, to: Long): List<Pair<Long, Long>> {
    val out = ArrayList<Pair<Long, Long>>()
    var a = from
    while (a < to) {
        val b = minOf(to, dayStartMs(dayOfMs(a).plusDays(1)))
        out.add(a to b)
        a = b
    }
    return out
}

/** وقت موضوع في يوم أو أكثر: القراءة من المستندات، والتركيز من المؤقت. */
class TopicTime(val subject: String, val reading: Long, val focus: Long, val docs: List<Pair<String, Long>>) {
    val total: Long get() = reading + focus
}

/** ما دُرس في ساعة واحدة من اليوم: الوقت لكل موضوع، والمستندات المقروءة فيها. */
class HourUse(val hour: Int, val topics: List<Pair<String, Long>>, val docs: List<Pair<String, Long>>) {
    val total: Long get() = topics.sumOf { it.second }
}

/** أرقام يوم واحد أو عدة أيام. */
class StudyReport(
    val total: Long,
    val topics: List<TopicTime>,
    val studyDays: Int,
    val goalDays: Int,
    val focus: Long,
    val sessions: Long,
    val files: Int
) {
    val average: Long get() = if (studyDays > 0) total / studyDays else 0L
}

/**
 * سجل الدراسة مرتبًا حسب اليوم. يُبنى مرة واحدة من الإحصاءات المحفوظة:
 * "اليوم" ← المجموع، و"اليوم|مستند" ← وقت المستند، و"focus|اليوم|موضوع" ← التركيز،
 * و"pomo|اليوم" ← الجلسات الكاملة، و"hour|اليوم|ساعة|مستند" ← وقت القراءة في تلك الساعة.
 */
class StudyLog(stats: Map<String, Long>, library: List<DocEntry>, private val sessionMin: Int) {
    private class Day {
        var total = 0L
        var sessions = 0L
        val docs = HashMap<String, Long>()
        val focus = HashMap<String, Long>()
        val hours = HashMap<Int, HashMap<String, Long>>()
    }

    private val days = HashMap<String, Day>()
    private val docsById = library.associateBy { it.id }

    init {
        stats.forEach { (k, v) ->
            val bar = k.indexOf('|')
            when {
                bar < 0 -> day(k).total = v
                k.startsWith("pomo|") -> day(k.substring(5)).sessions = v
                k.startsWith("focus|") -> {
                    val b = k.indexOf('|', 6)
                    if (b > 0) day(k.substring(6, b)).focus[k.substring(b + 1)] = v
                }
                k.startsWith("hour|") -> {
                    val p = k.split('|', limit = 4)
                    val h = p.getOrNull(2)?.toIntOrNull()
                    if (p.size == 4 && h != null) day(p[1]).hours.getOrPut(h) { HashMap() }[p[3]] = v
                }
                else -> day(k.substring(0, bar)).docs[k.substring(bar + 1)] = v
            }
        }
    }

    private fun day(k: String) = days.getOrPut(k) { Day() }

    fun total(d: LocalDate): Long = days[d.toString()]?.total ?: 0L

    fun report(list: Collection<LocalDate>, goalMs: Long): StudyReport {
        var total = 0L
        var sum = 0L
        var studied = 0
        var goals = 0
        var sessions = 0L
        var focusAll = 0L
        val focus = HashMap<String, Long>()
        val docs = HashMap<String, Long>()
        for (d in list) {
            val x = days[d.toString()] ?: continue
            total += x.total
            sessions += x.sessions
            if (x.total >= 60_000L) studied++
            if (x.total >= goalMs) goals++
            x.focus.forEach { (s, v) -> focus[s] = (focus[s] ?: 0L) + v; focusAll += v; sum += v }
            // الأيام القديمة (قبل تسجيل مدة التركيز): تُقدَّر بعدد الجلسات × مدة الجلسة
            if (x.focus.isEmpty()) focusAll += x.sessions * sessionMin * 60_000L
            x.docs.forEach { (id, v) -> if (id in docsById) { docs[id] = (docs[id] ?: 0L) + v; sum += v } }
        }
        val reading = HashMap<String, Long>()
        val names = HashMap<String, ArrayList<Pair<String, Long>>>()
        docs.forEach { (id, v) ->
            val e = docsById.getValue(id)
            val s = subjectOf(e.folder)
            reading[s] = (reading[s] ?: 0L) + v
            names.getOrPut(s) { ArrayList() }.add(e.name to v)
        }
        // وقت مستندات حُذفت من المكتبة يبقى في المجموع، فيظهر بلا موضوع
        if (total - sum > 0L) reading[""] = (reading[""] ?: 0L) + (total - sum)
        val topics = (reading.keys + focus.keys).map { s ->
            TopicTime(s, reading[s] ?: 0L, focus[s] ?: 0L, names[s].orEmpty().sortedByDescending { it.second })
        }.filter { it.total >= 60_000L }.sortedWith(compareBy<TopicTime> { it.subject.isEmpty() }.thenByDescending { it.total })
        return StudyReport(total, topics, studied, goals, focusAll, sessions, docs.size)
    }

    /** ساعات اليوم الأربع والعشرون: القراءة مع فترات المؤقت. */
    fun hours(d: LocalDate, periods: List<FocusPeriod>): List<HourUse> {
        val read = days[d.toString()]?.hours
        val from = dayStartMs(d)
        val to = dayStartMs(d.plusDays(1))
        val mine = periods.filter { it.end > from && it.start < to }
        return (0..23).map { h ->
            val sum = HashMap<String, Long>()
            val docs = ArrayList<Pair<String, Long>>()
            read?.get(h)?.forEach { (id, v) ->
                val e = docsById[id]
                val s = e?.let { subjectOf(it.folder) } ?: ""
                sum[s] = (sum[s] ?: 0L) + v
                if (e != null) docs.add(e.name to v)
            }
            val a = hourStartMs(d, h)
            val b = if (h == 23) to else hourStartMs(d, h + 1)
            mine.forEach { p ->
                val ms = minOf(p.end, b) - maxOf(p.start, a)
                if (ms > 0L) sum[p.subject] = (sum[p.subject] ?: 0L) + ms
            }
            HourUse(h, sum.toList().sortedByDescending { it.second }, docs.sortedByDescending { it.second })
        }
    }

    fun report(d: LocalDate, goalMs: Long) = report(listOf(d), goalMs)
}
