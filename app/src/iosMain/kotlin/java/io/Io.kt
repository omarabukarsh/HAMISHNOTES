// طبقة توافق iOS: تنفيذ الجزء الذي يستخدمه التطبيق من java.io فوق POSIX و Foundation،
// كي تُبنى ملفات كود أندرويد نفسها لنسخة iPad دون تغيير.
package java.io

import kotlinx.cinterop.*
import platform.Foundation.*
import platform.posix.*

open class IOException(message: String? = null, cause: Throwable? = null) : Exception(message, cause)
class FileNotFoundException(message: String? = null) : IOException(message)
class EOFException(message: String? = null) : IOException(message)

interface Closeable : AutoCloseable {
    override fun close()
}

interface Flushable { fun flush() }

abstract class InputStream : Closeable {
    abstract fun read(): Int
    open fun read(b: ByteArray): Int = read(b, 0, b.size)
    open fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        var c = read()
        if (c == -1) return -1
        b[off] = c.toByte()
        var i = 1
        while (i < len) {
            c = read()
            if (c == -1) break
            b[off + i] = c.toByte()
            i++
        }
        return i
    }
    open fun available(): Int = 0
    open fun skip(n: Long): Long {
        var left = n
        val buf = ByteArray(8192)
        while (left > 0) {
            val r = read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (r <= 0) break
            left -= r
        }
        return n - left
    }
    override fun close() {}
    open fun readBytes(): ByteArray {
        val out = ByteArrayOutputStream()
        copyTo(out)
        return out.toByteArray()
    }
    fun readAllBytes(): ByteArray = readBytes()
    fun copyTo(out: OutputStream, bufferSize: Int = 8192): Long {
        val buf = ByteArray(bufferSize)
        var total = 0L
        while (true) {
            val r = read(buf, 0, buf.size)
            if (r < 0) break
            if (r > 0) { out.write(buf, 0, r); total += r }
        }
        return total
    }
    fun transferTo(out: OutputStream): Long = copyTo(out)
    fun bufferedReader(): BufferedReader = BufferedReader(InputStreamReader(this))
    fun reader(): InputStreamReader = InputStreamReader(this)
    fun buffered(size: Int = 8192): InputStream = this
}

abstract class OutputStream : Closeable, Flushable {
    abstract fun write(b: Int)
    open fun write(b: ByteArray) = write(b, 0, b.size)
    open fun write(b: ByteArray, off: Int, len: Int) { for (i in off until off + len) write(b[i].toInt()) }
    override fun flush() {}
    override fun close() {}
    fun buffered(size: Int = 8192): OutputStream = this
    fun bufferedWriter(): BufferedWriter = BufferedWriter(OutputStreamWriter(this))
    fun writer(): OutputStreamWriter = OutputStreamWriter(this)
}

open class ByteArrayInputStream(private val data: ByteArray, offset: Int = 0, length: Int = data.size) : InputStream() {
    private var pos = offset
    private val end = minOf(data.size, offset + length)
    override fun read(): Int = if (pos < end) data[pos++].toInt() and 0xff else -1
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (pos >= end) return -1
        val n = minOf(len, end - pos)
        data.copyInto(b, off, pos, pos + n)
        pos += n
        return n
    }
    override fun available(): Int = end - pos
}

open class ByteArrayOutputStream(initial: Int = 64) : OutputStream() {
    private var buf = ByteArray(maxOf(initial, 16))
    private var count = 0
    private fun ensure(n: Int) {
        if (count + n > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, count + n))
    }
    override fun write(b: Int) { ensure(1); buf[count++] = b.toByte() }
    override fun write(b: ByteArray, off: Int, len: Int) { ensure(len); b.copyInto(buf, count, off, off + len); count += len }
    fun toByteArray(): ByteArray = buf.copyOf(count)
    fun size(): Int = count
    fun reset() { count = 0 }
    override fun toString(): String = toByteArray().decodeToString()
    fun writeTo(out: OutputStream) = out.write(buf, 0, count)
}

class BufferedOutputStream(private val out: OutputStream, size: Int = 8192) : OutputStream() {
    override fun write(b: Int) = out.write(b)
    override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
    override fun flush() = out.flush()
    override fun close() = out.close()
}

class BufferedInputStream(private val inp: InputStream, size: Int = 8192) : InputStream() {
    override fun read(): Int = inp.read()
    override fun read(b: ByteArray, off: Int, len: Int): Int = inp.read(b, off, len)
    override fun close() = inp.close()
}

open class FileInputStream(file: File) : InputStream() {
    constructor(path: String) : this(File(path))
    private val fp: CPointer<FILE> = fopen(file.path, "rb") ?: throw FileNotFoundException(file.path)
    override fun read(): Int = fgetc(fp).let { if (it == EOF) -1 else it and 0xff }
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        val n = b.usePinned { fread(it.addressOf(off), 1u, len.convert(), fp).toInt() }
        return if (n <= 0) -1 else n
    }
    private var closed = false
    override fun close() { if (!closed) { closed = true; fclose(fp) } }
}

open class FileOutputStream(file: File, append: Boolean = false) : OutputStream() {
    constructor(path: String, append: Boolean = false) : this(File(path), append)
    private val fp: CPointer<FILE> = fopen(file.path, if (append) "ab" else "wb") ?: throw FileNotFoundException(file.path)
    override fun write(b: Int) { fputc(b and 0xff, fp) }
    override fun write(b: ByteArray, off: Int, len: Int) {
        if (len == 0) return
        val n = b.usePinned { fwrite(it.addressOf(off), 1u, len.convert(), fp).toInt() }
        if (n != len) throw IOException("write failed")
    }
    override fun flush() { fflush(fp) }
    private var closed = false
    override fun close() { if (!closed) { closed = true; fclose(fp) } }
}

abstract class Reader : Closeable {
    abstract fun readAll(): String
    fun readText(): String = readAll()
    override fun close() {}
}

open class InputStreamReader(private val inp: InputStream, charset: Any? = null) : Reader() {
    override fun readAll(): String = inp.readBytes().decodeToString()
    override fun close() = inp.close()
}

class StringReader(private val s: String) : Reader() { override fun readAll() = s }

open class BufferedReader(private val r: Reader) : Reader() {
    private var lines: ArrayDeque<String>? = null
    private fun loaded(): ArrayDeque<String> = lines ?: ArrayDeque(r.readAll().lines().let { l ->
        if (l.isNotEmpty() && l.last().isEmpty()) l.dropLast(1) else l
    }).also { lines = it }
    override fun readAll(): String = if (lines == null) r.readAll() else loaded().joinToString("\n").also { lines = ArrayDeque() }
    fun readLine(): String? = loaded().removeFirstOrNull()
    fun readLines(): List<String> = loaded().toList().also { lines = ArrayDeque() }
    fun lineSequence(): Sequence<String> = readLines().asSequence()
    fun <T> useLines(block: (Sequence<String>) -> T): T = try { block(lineSequence()) } finally { close() }
    fun forEachLine(action: (String) -> Unit) = readLines().forEach(action)
    override fun close() = r.close()
}

abstract class Writer : Closeable, Flushable {
    abstract fun write(s: String)
    fun append(s: CharSequence): Writer { write(s.toString()); return this }
    override fun flush() {}
}

open class OutputStreamWriter(private val out: OutputStream, charset: Any? = null) : Writer() {
    override fun write(s: String) = out.write(s.encodeToByteArray())
    override fun flush() = out.flush()
    override fun close() = out.close()
}

class BufferedWriter(private val w: Writer) : Writer() {
    override fun write(s: String) = w.write(s)
    fun newLine() = w.write("\n")
    override fun flush() = w.flush()
    override fun close() = w.close()
}

class StringWriter : Writer() {
    private val sb = StringBuilder()
    override fun write(s: String) { sb.append(s) }
    override fun close() {}
    override fun toString(): String = sb.toString()
}

/** ملف أو مجلد في نظام ملفات iOS (داخل حاوية التطبيق). */
class File(path: String) : Comparable<File> {
    constructor(parent: File?, child: String) : this(if (parent == null) child else join(parent.path, child))
    constructor(parent: String?, child: String) : this(if (parent == null) child else join(parent, child))

    val path: String = path.let { if (it.length > 1) it.trimEnd('/') else it }
    val absolutePath: String get() = path
    val canonicalPath: String get() = path
    val absoluteFile: File get() = this
    val canonicalFile: File get() = this
    val name: String get() = path.substringAfterLast('/')
    val parent: String? get() = path.substringBeforeLast('/', "").ifEmpty { null }
    val parentFile: File? get() = parent?.let { File(it) }
    val nameWithoutExtension: String get() = name.substringBeforeLast('.')
    val extension: String get() = name.substringAfterLast('.', "")

    private val fm get() = NSFileManager.defaultManager

    fun exists(): Boolean = fm.fileExistsAtPath(path)
    fun isDirectory(): Boolean = memScoped {
        val d = alloc<BooleanVar>()
        fm.fileExistsAtPath(path, d.ptr) && d.value
    }
    val isDirectory: Boolean get() = isDirectory()
    fun isFile(): Boolean = exists() && !isDirectory()
    val isFile: Boolean get() = isFile()
    fun canRead(): Boolean = exists()
    fun canWrite(): Boolean = true

    fun length(): Long = memScoped {
        val st = alloc<stat>()
        if (stat(path, st.ptr) == 0) st.st_size else 0L
    }

    fun lastModified(): Long = memScoped {
        val st = alloc<stat>()
        if (stat(path, st.ptr) == 0) st.st_mtimespec.tv_sec * 1000L + st.st_mtimespec.tv_nsec / 1_000_000L else 0L
    }

    fun setLastModified(time: Long): Boolean {
        val date = NSDate.dateWithTimeIntervalSince1970(time / 1000.0)
        return fm.setAttributes(mapOf(NSFileModificationDate to date), path, null)
    }

    fun mkdirs(): Boolean = if (exists()) false else fm.createDirectoryAtPath(path, true, null, null)
    fun mkdir(): Boolean = if (exists()) false else fm.createDirectoryAtPath(path, false, null, null)
    fun delete(): Boolean = remove(path) == 0 || (isDirectory() && rmdir(path) == 0)
    fun deleteRecursively(): Boolean = !exists() || fm.removeItemAtPath(path, null)
    fun deleteOnExit() {}
    fun createNewFile(): Boolean {
        if (exists()) return false
        return fm.createFileAtPath(path, null, null)
    }
    fun renameTo(dest: File): Boolean {
        if (dest.exists() && !dest.isDirectory()) dest.delete()
        return rename(path, dest.path) == 0
    }

    fun list(): Array<String>? {
        if (!isDirectory()) return null
        @Suppress("UNCHECKED_CAST")
        val items = fm.contentsOfDirectoryAtPath(path, null) as? List<String> ?: return null
        return items.toTypedArray()
    }
    fun listFiles(): Array<File>? = list()?.map { File(this, it) }?.toTypedArray()
    fun listFiles(filter: (File) -> Boolean): Array<File>? = listFiles()?.filter(filter)?.toTypedArray()
    fun listFiles(filter: FileFilter): Array<File>? = listFiles()?.filter { filter.accept(it) }?.toTypedArray()

    fun walk(): Sequence<File> = walkTopDown()
    fun walkTopDown(): Sequence<File> = sequence {
        yield(this@File)
        if (isDirectory()) listFiles()?.forEach { yieldAll(it.walkTopDown()) }
    }
    fun walkBottomUp(): Sequence<File> = sequence {
        if (isDirectory()) listFiles()?.forEach { yieldAll(it.walkBottomUp()) }
        yield(this@File)
    }

    fun readBytes(): ByteArray = FileInputStream(this).use { it.readBytes() }
    fun readText(charset: Any? = null): String = readBytes().decodeToString()
    fun readLines(charset: Any? = null): List<String> = readText().lines().let { if (it.isNotEmpty() && it.last().isEmpty()) it.dropLast(1) else it }
    fun forEachLine(charset: Any? = null, action: (String) -> Unit) = readLines().forEach(action)
    fun <T> useLines(charset: Any? = null, block: (Sequence<String>) -> T): T = block(readLines().asSequence())
    fun writeBytes(array: ByteArray) = FileOutputStream(this).use { it.write(array) }
    fun writeText(text: String, charset: Any? = null) = writeBytes(text.encodeToByteArray())
    fun appendText(text: String, charset: Any? = null) = FileOutputStream(this, true).use { it.write(text.encodeToByteArray()) }
    fun appendBytes(array: ByteArray) = FileOutputStream(this, true).use { it.write(array) }
    fun inputStream(): FileInputStream = FileInputStream(this)
    fun outputStream(): FileOutputStream = FileOutputStream(this)
    fun bufferedReader(charset: Any? = null): BufferedReader = inputStream().bufferedReader()
    fun bufferedWriter(charset: Any? = null): BufferedWriter = outputStream().bufferedWriter()
    fun reader(charset: Any? = null): InputStreamReader = InputStreamReader(inputStream())
    fun writer(charset: Any? = null): OutputStreamWriter = OutputStreamWriter(outputStream())

    fun copyTo(target: File, overwrite: Boolean = false, bufferSize: Int = 8192): File {
        if (target.exists()) {
            if (!overwrite) throw IOException("File exists: ${target.path}")
            target.deleteRecursively()
        }
        if (isDirectory()) target.mkdirs()
        else {
            target.parentFile?.mkdirs()
            inputStream().use { i -> target.outputStream().use { o -> i.copyTo(o, bufferSize) } }
        }
        return target
    }

    fun copyRecursively(target: File, overwrite: Boolean = false, onError: ((File, Exception) -> Any?)? = null): Boolean {
        if (!exists()) return false
        return try {
            walkTopDown().forEach { src ->
                val rel = src.path.removePrefix(path).trimStart('/')
                val dst = if (rel.isEmpty()) target else File(target, rel)
                if (src.isDirectory()) dst.mkdirs() else src.copyTo(dst, overwrite)
            }
            true
        } catch (e: Exception) { false }
    }

    fun relativeTo(base: File): File = File(path.removePrefix(base.path).trimStart('/'))
    fun toURI(): NSURL = NSURL.fileURLWithPath(path)
    fun resolve(relative: String): File = File(this, relative)
    fun resolveSibling(relative: String): File = File(parentFile, relative)
    val freeSpace: Long get() = Long.MAX_VALUE / 4
    val usableSpace: Long get() = freeSpace

    override fun compareTo(other: File): Int = path.compareTo(other.path)
    override fun equals(other: Any?): Boolean = other is File && other.path == path
    override fun hashCode(): Int = path.hashCode()
    override fun toString(): String = path

    companion object {
        const val separator = "/"
        const val separatorChar = '/'
        const val pathSeparator = ":"
        private fun join(a: String, b: String) = if (a.endsWith("/")) a + b else "$a/$b"
        private var counter = 0
        fun createTempFile(prefix: String, suffix: String? = null, directory: File? = null): File {
            val dir = directory ?: File(NSTemporaryDirectory())
            dir.mkdirs()
            val f = File(dir, "$prefix${NSUUID().UUIDString}${suffix ?: ".tmp"}")
            f.createNewFile()
            return f
        }
    }
}

fun interface FileFilter { fun accept(f: File): Boolean }

class PrintWriter(private val w: Writer) : Writer() {
    constructor(out: OutputStream) : this(OutputStreamWriter(out))
    override fun write(s: String) = w.write(s)
    fun print(s: Any?) = w.write(s.toString())
    fun println(s: Any? = "") = w.write("$s\n")
    override fun flush() = w.flush()
    override fun close() = w.close()
}

class RandomAccessFile(file: File, mode: String) : Closeable {
    private val fp: CPointer<FILE> = fopen(file.path, if (mode.contains('w')) "r+b" else "rb")
        ?: fopen(file.path, "w+b") ?: throw FileNotFoundException(file.path)
    fun length(): Long { val cur = ftell(fp); fseek(fp, 0, SEEK_END); val l = ftell(fp); fseek(fp, cur, SEEK_SET); return l }
    fun seek(pos: Long) { fseek(fp, pos, SEEK_SET) }
    fun read(b: ByteArray, off: Int = 0, len: Int = b.size): Int =
        if (len == 0) 0 else b.usePinned { fread(it.addressOf(off), 1u, len.convert(), fp).toInt() }.let { if (it <= 0) -1 else it }
    fun readFully(b: ByteArray) { if (read(b, 0, b.size) != b.size) throw EOFException() }
    fun write(b: ByteArray, off: Int = 0, len: Int = b.size) { if (len > 0) b.usePinned { fwrite(it.addressOf(off), 1u, len.convert(), fp) } }
    override fun close() { fclose(fp) }
}
