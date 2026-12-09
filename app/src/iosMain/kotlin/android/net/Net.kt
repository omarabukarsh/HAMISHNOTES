package android.net

import platform.Foundation.NSURL

/** رابط ملف أو رابط ويب. على iPad الملفات المختارة تُنسخ إلى حاوية التطبيق فتكون file://. */
class Uri private constructor(private val s: String) {
    val scheme: String? get() = s.substringBefore(':', "").ifEmpty { null }
    val path: String? get() = if (s.startsWith("file://")) NSURL(string = s).path ?: s.removePrefix("file://") else NSURL(string = s).path
    val lastPathSegment: String? get() = path?.substringAfterLast('/')
    val host: String? get() = NSURL(string = s).host
    fun getQueryParameter(k: String): String? = s.substringAfter('?', "").split('&').firstOrNull { it.substringBefore('=') == k }?.substringAfter('=')
    fun buildUpon() = Builder(s)
    override fun toString() = s
    override fun equals(other: Any?) = other is Uri && other.s == s
    override fun hashCode() = s.hashCode()
    class Builder(private var s: String = "") {
        fun appendQueryParameter(k: String, v: String): Builder { s += (if (s.contains('?')) "&" else "?") + "$k=$v"; return this }
        fun build() = Uri(s)
    }
    companion object {
        val EMPTY = Uri("")
        fun parse(s: String) = Uri(s)
        fun fromFile(f: java.io.File?): Uri = if (f == null) throw NullPointerException() else Uri(NSURL.fileURLWithPath(f.path).absoluteString ?: "file://${f.path}")
        fun encode(s: String): String = java.net.URLEncoder.encode(s).replace("+", "%20")
    }
}

class ConnectivityManager {
    val isActiveNetworkMetered: Boolean get() = false
}
