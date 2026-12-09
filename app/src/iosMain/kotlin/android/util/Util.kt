package android.util

import kotlin.io.encoding.ExperimentalEncodingApi

object Log {
    fun d(tag: String?, msg: String) = 0.also { println("D/$tag: $msg") }
    fun i(tag: String?, msg: String) = 0.also { println("I/$tag: $msg") }
    fun w(tag: String?, msg: String, t: Throwable? = null) = 0.also { println("W/$tag: $msg ${t ?: ""}") }
    fun w(tag: String?, t: Throwable) = 0.also { println("W/$tag: $t") }
    fun e(tag: String?, msg: String, t: Throwable? = null) = 0.also { println("E/$tag: $msg ${t ?: ""}") }
    fun v(tag: String?, msg: String) = 0
}

@OptIn(ExperimentalEncodingApi::class)
object Base64 {
    const val DEFAULT = 0
    const val NO_PADDING = 1
    const val NO_WRAP = 2
    const val CRLF = 4
    const val URL_SAFE = 8
    private fun codec(flags: Int) = if (flags and URL_SAFE != 0) kotlin.io.encoding.Base64.UrlSafe else kotlin.io.encoding.Base64.Default
    fun decode(s: String, flags: Int): ByteArray {
        var t = s.filterNot { it.isWhitespace() }
        if (flags and URL_SAFE != 0) t = t.replace('+', '-').replace('/', '_')
        t = t.trimEnd('=')
        val pad = (4 - t.length % 4) % 4
        return codec(flags).decode(t + "=".repeat(pad))
    }
    fun decode(b: ByteArray, flags: Int): ByteArray = decode(b.decodeToString(), flags)
    fun encodeToString(b: ByteArray, flags: Int): String {
        var s = codec(flags).encode(b)
        if (flags and NO_PADDING != 0) s = s.trimEnd('=')
        if (flags and NO_WRAP == 0) s = s.chunked(76).joinToString("\n") + "\n"
        return s
    }
    fun encode(b: ByteArray, flags: Int): ByteArray = encodeToString(b, flags).encodeToByteArray()
}

/** نسخة LruCache بنفس واجهة أندرويد (الحجم بـ sizeOf). */
open class LruCache<K : Any, V : Any>(private var maxSize: Int) {
    private val map = LinkedHashMap<K, V>()
    private var size = 0
    protected open fun sizeOf(key: K, value: V): Int = 1
    protected open fun entryRemoved(evicted: Boolean, key: K, oldValue: V, newValue: V?) {}
    protected open fun create(key: K): V? = null
    fun get(key: K): V? = com.hamishnotes.app.synchronized(this) {
        val v = map.remove(key)
        if (v != null) { map[key] = v; return@synchronized v }
        null
    } ?: create(key)?.also { put(key, it) }
    fun put(key: K, value: V): V? {
        var old: V? = null
        com.hamishnotes.app.synchronized(this) {
            old = map.remove(key)
            if (old != null) size -= sizeOf(key, old)
            map[key] = value
            size += sizeOf(key, value)
        }
        if (old != null) entryRemoved(false, key, old, value)
        trimToSize(maxSize)
        return old
    }
    fun remove(key: K): V? {
        val old = com.hamishnotes.app.synchronized(this) { map.remove(key)?.also { size -= sizeOf(key, it) } }
        if (old != null) entryRemoved(false, key, old, null)
        return old
    }
    fun trimToSize(max: Int) {
        while (true) {
            val e = com.hamishnotes.app.synchronized(this) {
                if (size <= max || map.isEmpty()) null
                else map.entries.first().also { map.remove(it.key); size -= sizeOf(it.key, it.value) }.let { it.key to it.value }
            } ?: break
            entryRemoved(true, e.first, e.second, null)
        }
    }
    fun evictAll() = trimToSize(-1)
    fun size(): Int = size
    fun maxSize(): Int = maxSize
    fun resize(max: Int) { maxSize = max; trimToSize(max) }
    fun snapshot(): Map<K, V> = com.hamishnotes.app.synchronized(this) { LinkedHashMap(map) }
}

class Size(val width: Int, val height: Int) { fun getWidth() = width; fun getHeight() = height }
class SizeF(val width: Float, val height: Float)

class DisplayMetrics {
    val density: Float get() = com.hamishnotes.app.IosPlatform.screenScale()
    val densityDpi: Int get() = (density * 132).toInt()
    val xdpi: Float get() = density * 132f
    val ydpi: Float get() = xdpi
    val widthPixels: Int get() = (com.hamishnotes.app.IosPlatform.screenWidthDp() * density).toInt()
    val heightPixels: Int get() = (com.hamishnotes.app.IosPlatform.screenHeightDp() * density).toInt()
    val scaledDensity: Float get() = density
}

object TypedValue {
    const val COMPLEX_UNIT_DIP = 1
    const val COMPLEX_UNIT_SP = 2
    fun applyDimension(unit: Int, value: Float, m: DisplayMetrics) = value * m.density
}
