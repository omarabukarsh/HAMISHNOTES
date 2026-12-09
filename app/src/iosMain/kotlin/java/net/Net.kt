// طبقة توافق iOS: HttpURLConnection متزامن فوق NSURLSession (يُستدعى من Dispatchers.IO)
package java.net

import kotlinx.cinterop.*
import platform.Foundation.*
import platform.darwin.*
import java.io.*

class URL(val spec: String) {
    fun openConnection(): URLConnection = HttpURLConnection(this)
    override fun toString() = spec
}

abstract class URLConnection(val url: URL) {
    var connectTimeout: Int = 15_000
    var readTimeout: Int = 30_000
    var doOutput: Boolean = false
    var doInput: Boolean = true
    var useCaches: Boolean = false
}

open class HttpURLConnection(url: URL) : URLConnection(url) {
    var requestMethod: String = "GET"
    var instanceFollowRedirects: Boolean = true
    private val headers = mutableMapOf<String, String>()
    private val body = ByteArrayOutputStream()
    private var done = false
    private var code = -1
    private var data: ByteArray = ByteArray(0)
    private var respHeaders: Map<Any?, *> = emptyMap<Any?, Any?>()

    fun setRequestProperty(k: String, v: String) { headers[k] = v }
    fun addRequestProperty(k: String, v: String) { headers[k] = v }
    val outputStream: OutputStream get() = body

    private fun run() {
        if (done) return
        done = true
        val req = NSMutableURLRequest(uRL = NSURL(string = url.spec)!!)
        req.setHTTPMethod(requestMethod)
        req.setTimeoutInterval((connectTimeout + readTimeout) / 1000.0)
        headers.forEach { (k, v) -> req.setValue(v, forHTTPHeaderField = k) }
        val bytes = body.toByteArray()
        if (bytes.isNotEmpty()) req.HTTPBody = bytes.toNSData()
        val sem = dispatch_semaphore_create(0)
        var result: NSData? = null
        var response: NSHTTPURLResponse? = null
        var failure: String? = null
        NSURLSession.sharedSession.dataTaskWithRequest(req) { d, r, e ->
            result = d
            response = r as? NSHTTPURLResponse
            failure = e?.localizedDescription
            dispatch_semaphore_signal(sem)
        }.resume()
        dispatch_semaphore_wait(sem, DISPATCH_TIME_FOREVER)
        if (response == null) throw IOException(failure ?: "network error")
        code = response!!.statusCode.toInt()
        respHeaders = response!!.allHeaderFields
        data = result?.toByteArray() ?: ByteArray(0)
    }

    val responseCode: Int get() { run(); return code }
    val inputStream: InputStream get() { run(); if (code >= 400) throw IOException("HTTP $code"); return ByteArrayInputStream(data) }
    val errorStream: InputStream? get() { run(); return if (code >= 400) ByteArrayInputStream(data) else null }
    val contentLength: Int get() { run(); return data.size }
    val contentLengthLong: Long get() = contentLength.toLong()
    fun getHeaderField(name: String): String? { run(); return respHeaders.entries.firstOrNull { (it.key as? String)?.equals(name, true) == true }?.value as? String }
    fun connect() = run()
    fun disconnect() {}

    companion object {
        const val HTTP_OK = 200
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_NOT_FOUND = 404
    }
}

class URLEncoder { companion object {
    @Suppress("CAST_NEVER_SUCCEEDS")
    fun encode(s: String, enc: String = "UTF-8"): String =
        (s as NSString).stringByAddingPercentEncodingWithAllowedCharacters(NSCharacterSet.alphanumericCharacterSet)?.replace("%20", "+") ?: s
} }

class URLDecoder { companion object {
    @Suppress("CAST_NEVER_SUCCEEDS")
    fun decode(s: String, enc: String = "UTF-8"): String = (s.replace("+", " ") as NSString).stringByRemovingPercentEncoding ?: s
} }

class UnknownHostException(m: String? = null) : IOException(m)
class SocketTimeoutException(m: String? = null) : IOException(m)

fun ByteArray.toNSData(): NSData = if (isEmpty()) NSData() else usePinned { NSData.dataWithBytes(it.addressOf(0), size.toULong()) }
fun NSData.toByteArray(): ByteArray {
    val n = length.toInt()
    if (n == 0) return ByteArray(0)
    val out = ByteArray(n)
    out.usePinned { platform.posix.memcpy(it.addressOf(0), bytes, length) }
    return out
}
