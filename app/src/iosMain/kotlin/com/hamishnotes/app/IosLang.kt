// طبقة توافق iOS: ما يأتي تلقائيًا من java.lang و kotlin.jvm في أندرويد.
// في نفس حزمة التطبيق فيجده الكود دون import.
package com.hamishnotes.app

import kotlinx.cinterop.*
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import platform.Foundation.*
import platform.posix.*
import kotlin.native.identityHashCode
import kotlinx.coroutines.launch
import kotlin.math.pow

typealias Volatile = kotlin.concurrent.Volatile
typealias JvmStatic = kotlin.jvm.JvmStatic
typealias JvmField = kotlin.jvm.JvmField
typealias JvmOverloads = kotlin.jvm.JvmOverloads

/** على iOS: Dispatchers.IO امتداد يحتاج import؛ هنا يصبح مرئيًا كما في أندرويد. */
val Dispatchers.IO: CoroutineDispatcher get() = kotlinx.coroutines.Dispatchers.IO

/** قفل واحد متكرر لكل synchronized: بسيط وآمن (الكود يستخدمه لأقسام قصيرة فقط). */
val globalSyncLock = NSRecursiveLock()
inline fun <R> synchronized(lock: Any, block: () -> R): R {
    globalSyncLock.lock()
    try { return block() } finally { globalSyncLock.unlock() }
}

object System {
    fun currentTimeMillis(): Long = (NSDate().timeIntervalSince1970 * 1000.0).toLong()
    fun nanoTime(): Long = memScoped {
        val ts = alloc<timespec>()
        clock_gettime(CLOCK_MONOTONIC.convert(), ts.ptr)
        ts.tv_sec * 1_000_000_000L + ts.tv_nsec
    }
    fun identityHashCode(o: Any?): Int = o.identityHashCode()
    fun arraycopy(src: Any, srcPos: Int, dest: Any, destPos: Int, length: Int) {
        when (src) {
            is ByteArray -> src.copyInto(dest as ByteArray, destPos, srcPos, srcPos + length)
            is IntArray -> src.copyInto(dest as IntArray, destPos, srcPos, srcPos + length)
            is FloatArray -> src.copyInto(dest as FloatArray, destPos, srcPos, srcPos + length)
            is LongArray -> src.copyInto(dest as LongArray, destPos, srcPos, srcPos + length)
            is CharArray -> src.copyInto(dest as CharArray, destPos, srcPos, srcPos + length)
            is Array<*> -> @Suppress("UNCHECKED_CAST") (src as Array<Any?>).copyInto(dest as Array<Any?>, destPos, srcPos, srcPos + length)
            else -> error("arraycopy")
        }
    }
    fun getProperty(key: String): String? = null
    fun gc() {}
    fun lineSeparator(): String = "\n"
}


object Math {
    const val PI = kotlin.math.PI
    const val E = kotlin.math.E
    fun toDegrees(r: Double) = r * 180.0 / PI
    fun toRadians(d: Double) = d * PI / 180.0
    fun abs(x: Int) = kotlin.math.abs(x)
    fun abs(x: Float) = kotlin.math.abs(x)
    fun abs(x: Double) = kotlin.math.abs(x)
    fun abs(x: Long) = kotlin.math.abs(x)
    fun max(a: Int, b: Int) = kotlin.math.max(a, b)
    fun max(a: Float, b: Float) = kotlin.math.max(a, b)
    fun max(a: Double, b: Double) = kotlin.math.max(a, b)
    fun max(a: Long, b: Long) = kotlin.math.max(a, b)
    fun min(a: Int, b: Int) = kotlin.math.min(a, b)
    fun min(a: Float, b: Float) = kotlin.math.min(a, b)
    fun min(a: Double, b: Double) = kotlin.math.min(a, b)
    fun min(a: Long, b: Long) = kotlin.math.min(a, b)
    fun sqrt(x: Double) = kotlin.math.sqrt(x)
    fun pow(a: Double, b: Double) = kotlin.math.run { a.pow(b) }
    fun floor(x: Double) = kotlin.math.floor(x)
    fun ceil(x: Double) = kotlin.math.ceil(x)
    fun round(x: Float): Int = kotlin.math.round(x).toInt()
    fun round(x: Double): Long = kotlin.math.round(x).toLong()
    fun hypot(a: Double, b: Double) = kotlin.math.hypot(a, b)
    fun atan2(y: Double, x: Double) = kotlin.math.atan2(y, x)
    fun sin(x: Double) = kotlin.math.sin(x)
    fun cos(x: Double) = kotlin.math.cos(x)
    fun log(x: Double) = kotlin.math.ln(x)
    fun exp(x: Double) = kotlin.math.exp(x)
    fun signum(x: Float) = kotlin.math.sign(x)
    fun floorMod(a: Int, b: Int) = a.mod(b)
    fun floorMod(a: Long, b: Long) = a.mod(b)
    fun floorDiv(a: Long, b: Long) = kotlin.math.floor(a.toDouble() / b).toLong()
    fun random() = kotlin.random.Random.nextDouble()
}

object Character {
    const val NON_SPACING_MARK: Byte = 6
    const val ENCLOSING_MARK: Byte = 7
    const val COMBINING_SPACING_MARK: Byte = 8
    const val FORMAT: Byte = 16
    fun getType(c: Char): Int = when (c.category) {
        CharCategory.NON_SPACING_MARK -> 6
        CharCategory.ENCLOSING_MARK -> 7
        CharCategory.COMBINING_SPACING_MARK -> 8
        CharCategory.FORMAT -> 16
        else -> 0
    }
    fun getType(cp: Int): Int = if (cp < 0x10000) getType(cp.toChar()) else 0
    fun isLowSurrogate(c: Char) = c.isLowSurrogate()
    fun isHighSurrogate(c: Char) = c.isHighSurrogate()
    fun isLetter(c: Char) = c.isLetter()
    fun isDigit(c: Char) = c.isDigit()
    fun isLetterOrDigit(c: Char) = c.isLetterOrDigit()
    fun isWhitespace(c: Char) = c.isWhitespace()
    fun isUpperCase(c: Char) = c.isUpperCase()
    fun toChars(cp: Int): CharArray = if (cp < 0x10000) charArrayOf(cp.toChar()) else {
        val v = cp - 0x10000
        charArrayOf((0xD800 + (v shr 10)).toChar(), (0xDC00 + (v and 0x3FF)).toChar())
    }
    fun charCount(cp: Int) = if (cp >= 0x10000) 2 else 1
}

class Runtime private constructor() {
    fun maxMemory(): Long = NSProcessInfo.processInfo.physicalMemory.toLong() / 4
    fun totalMemory(): Long = maxMemory()
    fun freeMemory(): Long = maxMemory() / 2
    fun availableProcessors(): Int = NSProcessInfo.processInfo.activeProcessorCount.toInt()
    companion object {
        private val rt = Runtime()
        fun getRuntime(): Runtime = rt
    }
}

/** لا توجد خيوط جافا في iOS: Thread هنا يشغّل العمل على coroutines (يكفي ما يستخدمه التطبيق). */
open class Thread(private val runnable: Runnable? = null, val name: String = "") {
    constructor(name: String) : this(null, name)
    var isDaemon: Boolean = false
    var priority: Int = 5
    open fun run() { runnable?.run() }
    @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
    fun start() {
        kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.IO) { run() }
    }
    fun interrupt() {}
    fun join() {}
    companion object {
        fun sleep(ms: Long) { usleep((ms * 1000).toUInt()) }
        fun currentThread(): Thread = Thread()
        const val MIN_PRIORITY = 1
        const val MAX_PRIORITY = 10
    }
}


fun interface Runnable { fun run() }

typealias SecurityException = IllegalStateException
typealias InterruptedException = IllegalStateException
typealias CloneNotSupportedException = IllegalStateException
typealias OutOfMemoryError = Error

object Charsets {
    val UTF_8 = Charset("UTF-8")
    val US_ASCII = Charset("US-ASCII")
    val ISO_8859_1 = Charset("ISO-8859-1")
    val UTF_16 = Charset("UTF-16")
}
class Charset(val name: String) { override fun toString() = name }

fun String.toByteArray(charset: Charset = Charsets.UTF_8): ByteArray = when (charset.name) {
    "UTF-8" -> encodeToByteArray()
    else -> ByteArray(length) { this[it].code.toByte() }
}
fun String(bytes: ByteArray, charset: Charset = Charsets.UTF_8): String = when (charset.name) {
    "UTF-8" -> bytes.decodeToString()
    else -> CharArray(bytes.size) { (bytes[it].toInt() and 0xff).toChar() }.concatToString()
}
fun String(bytes: ByteArray, offset: Int, length: Int, charset: Charset = Charsets.UTF_8): String =
    String(bytes.copyOfRange(offset, offset + length), charset)
fun String(chars: CharArray): String = chars.concatToString()
fun ByteArray.toString(charset: Charset): String = String(this, charset)
fun ByteArray.decodeToString(charset: Charset): String = String(this, charset)
