package java.text

import platform.Foundation.*

class SimpleDateFormat(pattern: String, locale: java.util.Locale = java.util.Locale.getDefault()) {
    private val f = NSDateFormatter().apply {
        dateFormat = pattern
        setLocale(NSLocale(localeIdentifier = locale.toLanguageTag()))
    }
    fun format(d: java.util.Date): String = f.stringFromDate(d.toNSDate())
    fun format(ms: Long): String = format(java.util.Date(ms))
    fun parse(s: String): java.util.Date? = f.dateFromString(s)?.let { java.util.Date((it.timeIntervalSince1970 * 1000).toLong()) }
}

object Normalizer {
    enum class Form { NFC, NFD, NFKC, NFKD }
    @Suppress("CAST_NEVER_SUCCEEDS")
    fun normalize(s: CharSequence, form: Form): String {
        val ns = s.toString() as NSString
        return when (form) {
            Form.NFC -> ns.precomposedStringWithCanonicalMapping
            Form.NFD -> ns.decomposedStringWithCanonicalMapping
            Form.NFKC -> ns.precomposedStringWithCompatibilityMapping
            Form.NFKD -> ns.decomposedStringWithCompatibilityMapping
        }
    }
}

class DecimalFormat(private val pattern: String) {
    fun format(v: Double): String {
        val decimals = pattern.substringAfter('.', "").length
        return com.hamishnotes.app.fixed(v, decimals).let { if (pattern.contains('#') && it.contains('.')) it.trimEnd('0').trimEnd('.') else it }
    }
}
