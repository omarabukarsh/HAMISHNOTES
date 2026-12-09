package android.text.format

object Formatter {
    fun formatShortFileSize(context: android.content.Context?, bytes: Long): String = fmt(bytes)
    fun formatFileSize(context: android.content.Context?, bytes: Long): String = fmt(bytes)
    private fun fmt(b: Long): String {
        val units = listOf("B", "kB", "MB", "GB", "TB")
        var v = b.toDouble()
        var u = 0
        while (v >= 900 && u < units.size - 1) { v /= 1000; u++ }
        val s = if (u == 0 || v >= 100) v.toLong().toString() else com.hamishnotes.app.fixed(v, if (v >= 10) 1 else 2)
        return "$s ${units[u]}"
    }
}

object DateUtils {
    const val SECOND_IN_MILLIS = 1000L
    const val MINUTE_IN_MILLIS = 60_000L
    const val HOUR_IN_MILLIS = 3_600_000L
    const val DAY_IN_MILLIS = 86_400_000L
    const val WEEK_IN_MILLIS = 604_800_000L
    fun getRelativeTimeSpanString(time: Long): CharSequence = getRelativeTimeSpanString(time, com.hamishnotes.app.System.currentTimeMillis(), MINUTE_IN_MILLIS)
    fun getRelativeTimeSpanString(time: Long, now: Long, minResolution: Long): CharSequence {
        val f = platform.Foundation.NSRelativeDateTimeFormatter()
        f.unitsStyle = platform.Foundation.NSRelativeDateTimeFormatterUnitsStyleFull
        val d = java.util.Date(time).toNSDate()
        val ref = java.util.Date(now).toNSDate()
        return f.localizedStringForDate(d, ref)
    }
    fun isToday(time: Long): Boolean = platform.Foundation.NSCalendar.currentCalendar.isDateInToday(java.util.Date(time).toNSDate())
}
