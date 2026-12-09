package android.database

/** مؤشر بسيط على صفوف في الذاكرة. */
open class Cursor(private val columns: List<String>, private val rows: List<List<Any?>>) : java.io.Closeable {
    private var pos = -1
    val count: Int get() = rows.size
    fun moveToFirst(): Boolean { pos = 0; return rows.isNotEmpty() }
    fun moveToNext(): Boolean { pos++; return pos < rows.size }
    fun moveToPosition(p: Int): Boolean { pos = p; return p in rows.indices }
    fun getColumnIndex(name: String): Int = columns.indexOf(name)
    fun getColumnIndexOrThrow(name: String): Int = columns.indexOf(name).also { if (it < 0) throw IllegalArgumentException(name) }
    fun isNull(i: Int): Boolean = rows.getOrNull(pos)?.getOrNull(i) == null
    fun getString(i: Int): String = rows.getOrNull(pos)?.getOrNull(i)?.toString() ?: ""
    fun getLong(i: Int): Long = (rows.getOrNull(pos)?.getOrNull(i) as? Number)?.toLong() ?: 0L
    fun getInt(i: Int): Int = (rows.getOrNull(pos)?.getOrNull(i) as? Number)?.toInt() ?: 0
    override fun close() {}
}
