// طبقة توافق iOS: الجزء المستخدم من java.time (تقويم ميلادي، أيام منذ 1970)
package java.time

import platform.Foundation.*

private fun floorDiv(a: Long, b: Long): Long { val q = a / b; return if ((a % b != 0L) && ((a < 0) != (b < 0))) q - 1 else q }
private fun floorMod(a: Long, b: Long): Long = a - floorDiv(a, b) * b

enum class DayOfWeek {
    MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY, SUNDAY;
    val value: Int get() = ordinal + 1
    fun getValue(): Int = value
    fun getDisplayName(style: java.time.format.TextStyle, locale: java.util.Locale): String {
        val f = NSDateFormatter().apply { setLocale(NSLocale(localeIdentifier = locale.toLanguageTag())) }
        @Suppress("UNCHECKED_CAST")
        val names = (if (style == java.time.format.TextStyle.FULL) f.standaloneWeekdaySymbols else f.shortStandaloneWeekdaySymbols) as List<String>
        // NSDateFormatter يبدأ بالأحد
        return names[(ordinal + 1) % 7]
    }
}

enum class Month {
    JANUARY, FEBRUARY, MARCH, APRIL, MAY, JUNE, JULY, AUGUST, SEPTEMBER, OCTOBER, NOVEMBER, DECEMBER;
    val value: Int get() = ordinal + 1
    fun getValue(): Int = value
    fun getDisplayName(style: java.time.format.TextStyle, locale: java.util.Locale): String {
        val f = NSDateFormatter().apply { setLocale(NSLocale(localeIdentifier = locale.toLanguageTag())) }
        @Suppress("UNCHECKED_CAST")
        val names = (if (style == java.time.format.TextStyle.FULL) f.standaloneMonthSymbols else f.shortStandaloneMonthSymbols) as List<String>
        return names[ordinal]
    }
    companion object { fun of(m: Int) = entries[m - 1] }
}

class LocalDate private constructor(val year: Int, val monthValue: Int, val dayOfMonth: Int) : Comparable<LocalDate> {
    val month: Month get() = Month.of(monthValue)
    fun getYear() = year
    fun getMonthValue() = monthValue
    fun getDayOfMonth() = dayOfMonth
    val dayOfWeek: DayOfWeek get() = DayOfWeek.entries[floorMod(toEpochDay() + 3, 7).toInt()]
    val isLeapYear: Boolean get() = leap(year.toLong())
    fun lengthOfMonth(): Int = monthLength(year, monthValue)
    fun lengthOfYear(): Int = if (isLeapYear) 366 else 365
    val dayOfYear: Int get() = (toEpochDay() - of(year, 1, 1).toEpochDay()).toInt() + 1

    fun toEpochDay(): Long {
        val y = year.toLong(); val m = monthValue.toLong()
        var total = 365 * y
        total += if (y >= 0) (y + 3) / 4 - (y + 99) / 100 + (y + 399) / 400 else -(y / -4 - y / -100 + y / -400)
        total += (367 * m - 362) / 12
        total += dayOfMonth - 1
        if (m > 2) { total--; if (!leap(y)) total-- }
        return total - DAYS_0000_TO_1970
    }

    fun plusDays(n: Long) = ofEpochDay(toEpochDay() + n)
    fun plusDays(n: Int) = plusDays(n.toLong())
    fun minusDays(n: Long) = plusDays(-n)
    fun minusDays(n: Int) = plusDays(-n.toLong())
    fun plusWeeks(n: Long) = plusDays(n * 7)
    fun plusWeeks(n: Int) = plusWeeks(n.toLong())
    fun minusWeeks(n: Long) = plusDays(-n * 7)
    fun plusMonths(n: Long): LocalDate {
        val idx = year * 12L + (monthValue - 1) + n
        val y = floorDiv(idx, 12).toInt(); val m = floorMod(idx, 12).toInt() + 1
        return of(y, m, minOf(dayOfMonth, monthLength(y, m)))
    }
    fun plusMonths(n: Int) = plusMonths(n.toLong())
    fun minusMonths(n: Long) = plusMonths(-n)
    fun minusMonths(n: Int) = plusMonths(-n.toLong())
    fun plusYears(n: Long) = plusMonths(n * 12)
    fun withDayOfMonth(d: Int) = of(year, monthValue, d)
    fun isBefore(o: LocalDate) = this < o
    fun isAfter(o: LocalDate) = this > o
    fun isEqual(o: LocalDate) = this == o
    fun atStartOfDay(): LocalDateTime = LocalDateTime(this, 0, 0, 0)
    fun atStartOfDay(zone: ZoneId): ZonedDateTime = ZonedDateTime(atStartOfDay(), zone)
    fun atTime(h: Int, m: Int): LocalDateTime = LocalDateTime(this, h, m, 0)
    fun atTime(h: Int, m: Int, s: Int): LocalDateTime = LocalDateTime(this, h, m, s)

    override fun compareTo(other: LocalDate) = toEpochDay().compareTo(other.toEpochDay())
    override fun equals(other: Any?) = other is LocalDate && other.toEpochDay() == toEpochDay()
    override fun hashCode() = toEpochDay().hashCode()
    override fun toString() = "${year.toString().padStart(4, '0')}-${monthValue.toString().padStart(2, '0')}-${dayOfMonth.toString().padStart(2, '0')}"

    companion object {
        private const val DAYS_0000_TO_1970 = 719528L
        private fun leap(y: Long) = (y % 4 == 0L) && (y % 100 != 0L || y % 400 == 0L)
        private fun monthLength(y: Int, m: Int) = when (m) { 2 -> if (leap(y.toLong())) 29 else 28; 4, 6, 9, 11 -> 30; else -> 31 }
        fun of(y: Int, m: Int, d: Int) = LocalDate(y, m, d)
        fun of(y: Int, m: Month, d: Int) = LocalDate(y, m.value, d)
        fun ofEpochDay(epochDay: Long): LocalDate {
            var zeroDay = epochDay + DAYS_0000_TO_1970 - 60
            var adjust = 0L
            if (zeroDay < 0) { val c = (zeroDay + 1) / 146097 - 1; adjust = c * 400; zeroDay += -c * 146097 }
            var yearEst = (400 * zeroDay + 591) / 146097
            var doyEst = zeroDay - (365 * yearEst + yearEst / 4 - yearEst / 100 + yearEst / 400)
            if (doyEst < 0) { yearEst--; doyEst = zeroDay - (365 * yearEst + yearEst / 4 - yearEst / 100 + yearEst / 400) }
            yearEst += adjust
            val marchDoy0 = doyEst.toInt()
            val marchMonth0 = (marchDoy0 * 5 + 2) / 153
            val month = (marchMonth0 + 2) % 12 + 1
            val dom = marchDoy0 - (marchMonth0 * 306 + 5) / 10 + 1
            yearEst += marchMonth0 / 10
            return LocalDate(yearEst.toInt(), month, dom)
        }
        fun now(): LocalDate = LocalDateTime.now().toLocalDate()
        fun now(zone: ZoneId): LocalDate = now()
        fun parse(s: String): LocalDate { val p = s.split('-'); return of(p[0].toInt(), p[1].toInt(), p[2].toInt()) }
    }
}

class LocalDateTime(private val date: LocalDate, val hour: Int, val minute: Int, val second: Int) : Comparable<LocalDateTime> {
    fun toLocalDate() = date
    val year get() = date.year
    val monthValue get() = date.monthValue
    val dayOfMonth get() = date.dayOfMonth
    val dayOfWeek get() = date.dayOfWeek
    fun atZone(zone: ZoneId) = ZonedDateTime(this, zone)
    fun plusDays(n: Long) = LocalDateTime(date.plusDays(n), hour, minute, second)
    fun plusMinutes(n: Long): LocalDateTime {
        val total = hour * 60L + minute + n
        val days = floorDiv(total, 1440)
        val mins = floorMod(total, 1440)
        return LocalDateTime(date.plusDays(days), (mins / 60).toInt(), (mins % 60).toInt(), second)
    }
    fun isBefore(o: LocalDateTime) = this < o
    fun isAfter(o: LocalDateTime) = this > o
    internal fun secondsOfDay() = hour * 3600L + minute * 60L + second
    override fun compareTo(other: LocalDateTime): Int =
        compareValuesBy(this, other, { it.date.toEpochDay() }, { it.secondsOfDay() })
    companion object {
        fun now(): LocalDateTime {
            val nowS = NSDate().timeIntervalSince1970
            val off = NSTimeZone.localTimeZone.secondsFromGMT.toLong()
            val local = nowS.toLong() + off
            val day = floorDiv(local, 86400)
            val sod = floorMod(local, 86400)
            return LocalDateTime(LocalDate.ofEpochDay(day), (sod / 3600).toInt(), ((sod / 60) % 60).toInt(), (sod % 60).toInt())
        }
    }
}

open class ZoneId(val id: String) {
    internal open fun offsetSeconds(): Long = NSTimeZone.localTimeZone.secondsFromGMT.toLong()
    companion object { fun systemDefault(): ZoneId = ZoneId(NSTimeZone.localTimeZone.name) }
}
class ZoneOffset private constructor(private val secs: Long) : ZoneId("UTC") {
    override fun offsetSeconds() = secs
    companion object { val UTC = ZoneOffset(0) }
}

class ZonedDateTime(private val ldt: LocalDateTime, private val zone: ZoneId) {
    fun toInstant(): Instant = Instant((ldt.toLocalDate().toEpochDay() * 86400 + ldt.secondsOfDay() - zone.offsetSeconds()) * 1000)
    fun toLocalDate(): LocalDate = ldt.toLocalDate()
    fun toLocalDateTime(): LocalDateTime = ldt
    fun toEpochSecond(): Long = toInstant().epochMs / 1000
}

class Instant(internal val epochMs: Long) {
    fun toEpochMilli() = epochMs
    val epochSecond: Long get() = epochMs / 1000
    fun atZone(zone: ZoneId): ZonedDateTime {
        val local = floorDiv(epochMs, 1000) + zone.offsetSeconds()
        val day = floorDiv(local, 86400); val sod = floorMod(local, 86400)
        return ZonedDateTime(LocalDateTime(LocalDate.ofEpochDay(day), (sod / 3600).toInt(), ((sod / 60) % 60).toInt(), (sod % 60).toInt()), zone)
    }
    companion object {
        fun ofEpochMilli(ms: Long) = Instant(ms)
        fun now() = Instant((NSDate().timeIntervalSince1970 * 1000).toLong())
    }
}

class Duration private constructor(val ms: Long) {
    fun toMillis() = ms
    fun toMinutes() = ms / 60000
    companion object {
        fun ofMillis(ms: Long) = Duration(ms)
        fun ofMinutes(m: Long) = Duration(m * 60000)
        fun ofDays(d: Long) = Duration(d * 86400000)
    }
}
