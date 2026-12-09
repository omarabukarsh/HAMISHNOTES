// طبقة توافق iOS: org.json (JSONObject و JSONArray) بنفس سلوك نسخة أندرويد
package org.json

open class JSONException(message: String?) : RuntimeException(message)

class JSONObject() {
    internal val map = LinkedHashMap<String, Any?>()

    constructor(text: String?) : this() {
        val v = JSONTokener(text ?: throw JSONException("null")).nextValue()
        if (v !is JSONObject) throw JSONException("Value is not a JSONObject")
        map.putAll(v.map)
    }
    constructor(m: Map<*, *>) : this() { m.forEach { (k, v) -> map[k.toString()] = wrap(v) } }

    fun length() = map.size
    fun has(name: String) = map.containsKey(name)
    fun isNull(name: String) = map[name].let { it == null || it == NULL }
    fun keys(): Iterator<String> = map.keys.toList().iterator()
    fun names(): JSONArray? = if (map.isEmpty()) null else JSONArray(map.keys.toList())
    fun remove(name: String): Any? = map.remove(name)

    fun put(name: String, value: Any?): JSONObject {
        if (value == null) map.remove(name) else {
            if (value is Double && (value.isNaN() || value.isInfinite())) throw JSONException("Forbidden numeric value: $value")
            if (value is Float && (value.isNaN() || value.isInfinite())) throw JSONException("Forbidden numeric value: $value")
            map[name] = value
        }
        return this
    }
    fun put(name: String, value: Boolean) = put(name, value as Any?)
    fun put(name: String, value: Int) = put(name, value as Any?)
    fun put(name: String, value: Long) = put(name, value as Any?)
    fun put(name: String, value: Double) = put(name, value as Any?)
    fun putOpt(name: String?, value: Any?): JSONObject { if (name != null && value != null) put(name, value); return this }
    fun accumulate(name: String, value: Any?): JSONObject {
        val cur = map[name]
        when (cur) {
            null -> put(name, value)
            is JSONArray -> cur.put(value)
            else -> map[name] = JSONArray().put(cur).put(value)
        }
        return this
    }

    fun get(name: String): Any = map[name] ?: throw JSONException("No value for $name")
    fun opt(name: String): Any? = map[name]

    fun getString(name: String): String = when (val v = get(name)) { is String -> v; else -> toStr(v) }
    fun optString(name: String, fallback: String = ""): String = map[name].let { if (it == null || it == NULL) fallback else if (it is String) it else toStr(it) }
    fun getInt(name: String): Int = num(get(name), name).toInt()
    fun optInt(name: String, fallback: Int = 0): Int = optNum(map[name])?.toInt() ?: fallback
    fun getLong(name: String): Long = get(name).let { if (it is Long) it else if (it is Int) it.toLong() else num(it, name).toLong() }
    fun optLong(name: String, fallback: Long = 0L): Long = map[name].let { if (it is Long) it else if (it is Int) it.toLong() else optNum(it)?.toLong() ?: fallback }
    fun getDouble(name: String): Double = num(get(name), name)
    fun optDouble(name: String, fallback: Double = Double.NaN): Double = optNum(map[name]) ?: fallback
    fun getBoolean(name: String): Boolean = bool(get(name)) ?: throw JSONException("Value at $name is not a boolean")
    fun optBoolean(name: String, fallback: Boolean = false): Boolean = bool(map[name]) ?: fallback
    fun getJSONObject(name: String): JSONObject = get(name) as? JSONObject ?: throw JSONException("Value at $name is not a JSONObject")
    fun optJSONObject(name: String): JSONObject? = map[name] as? JSONObject
    fun getJSONArray(name: String): JSONArray = get(name) as? JSONArray ?: throw JSONException("Value at $name is not a JSONArray")
    fun optJSONArray(name: String): JSONArray? = map[name] as? JSONArray

    override fun toString(): String = StringBuilder().also { write(it, 0, 0) }.toString()
    fun toString(indent: Int): String = StringBuilder().also { write(it, indent, 0) }.toString()

    internal fun write(sb: StringBuilder, indent: Int, level: Int) {
        sb.append('{')
        var first = true
        for ((k, v) in map) {
            if (!first) sb.append(',')
            first = false
            if (indent > 0) { sb.append('\n'); repeat((level + 1) * indent) { sb.append(' ') } }
            quoteTo(sb, k)
            sb.append(':')
            if (indent > 0) sb.append(' ')
            writeValue(sb, v, indent, level + 1)
        }
        if (indent > 0 && map.isNotEmpty()) { sb.append('\n'); repeat(level * indent) { sb.append(' ') } }
        sb.append('}')
    }

    override fun equals(other: Any?) = other is JSONObject && other.map == map
    override fun hashCode() = map.hashCode()

    companion object {
        val NULL: Any = object { override fun toString() = "null"; override fun equals(other: Any?) = other == null || other === this; override fun hashCode() = 0 }
        fun quote(s: String?): String = StringBuilder().also { quoteTo(it, s ?: "") }.toString()
        fun wrap(o: Any?): Any? = when (o) {
            null -> NULL
            is JSONObject, is JSONArray, is String, is Number, is Boolean -> o
            is Collection<*> -> JSONArray(o)
            is Array<*> -> JSONArray(o.toList())
            is Map<*, *> -> JSONObject(o)
            else -> o.toString()
        }
        fun numberToString(n: Number): String = toStr(n)
    }
}

class JSONArray() {
    internal val list = ArrayList<Any?>()

    constructor(text: String?) : this() {
        val v = JSONTokener(text ?: throw JSONException("null")).nextValue()
        if (v !is JSONArray) throw JSONException("Value is not a JSONArray")
        list.addAll(v.list)
    }
    constructor(c: Collection<*>) : this() { c.forEach { list.add(JSONObject.wrap(it)) } }
    constructor(a: Any?) : this() {
        when (a) {
            is Collection<*> -> a.forEach { list.add(JSONObject.wrap(it)) }
            is IntArray -> a.forEach { list.add(it) }
            is LongArray -> a.forEach { list.add(it) }
            is FloatArray -> a.forEach { list.add(it.toDouble()) }
            is DoubleArray -> a.forEach { list.add(it) }
            is BooleanArray -> a.forEach { list.add(it) }
            is Array<*> -> a.forEach { list.add(JSONObject.wrap(it)) }
            else -> throw JSONException("Not a primitive array")
        }
    }

    fun length() = list.size
    fun put(value: Any?): JSONArray { list.add(value ?: JSONObject.NULL); return this }
    fun put(value: Boolean) = put(value as Any?)
    fun put(value: Int) = put(value as Any?)
    fun put(value: Long) = put(value as Any?)
    fun put(value: Double): JSONArray {
        if (value.isNaN() || value.isInfinite()) throw JSONException("Forbidden numeric value: $value")
        return put(value as Any?)
    }
    fun put(index: Int, value: Any?): JSONArray {
        while (list.size <= index) list.add(JSONObject.NULL)
        list[index] = value ?: JSONObject.NULL
        return this
    }
    fun remove(index: Int): Any? = if (index in list.indices) list.removeAt(index) else null

    fun get(i: Int): Any = list.getOrNull(i)?.takeIf { it != JSONObject.NULL } ?: throw JSONException("Index $i out of range")
    fun opt(i: Int): Any? = list.getOrNull(i)
    fun isNull(i: Int) = list.getOrNull(i).let { it == null || it == JSONObject.NULL }
    fun getString(i: Int): String = get(i).let { if (it is String) it else toStr(it) }
    fun optString(i: Int, fallback: String = ""): String = list.getOrNull(i).let { if (it == null || it == JSONObject.NULL) fallback else if (it is String) it else toStr(it) }
    fun getInt(i: Int): Int = num(get(i), "$i").toInt()
    fun optInt(i: Int, fallback: Int = 0): Int = optNum(list.getOrNull(i))?.toInt() ?: fallback
    fun getLong(i: Int): Long = get(i).let { if (it is Long) it else if (it is Int) it.toLong() else num(it, "$i").toLong() }
    fun optLong(i: Int, fallback: Long = 0L): Long = list.getOrNull(i).let { if (it is Long) it else if (it is Int) it.toLong() else optNum(it)?.toLong() ?: fallback }
    fun getDouble(i: Int): Double = num(get(i), "$i")
    fun optDouble(i: Int, fallback: Double = Double.NaN): Double = optNum(list.getOrNull(i)) ?: fallback
    fun getBoolean(i: Int): Boolean = bool(get(i)) ?: throw JSONException("Value at $i is not a boolean")
    fun optBoolean(i: Int, fallback: Boolean = false): Boolean = bool(list.getOrNull(i)) ?: fallback
    fun getJSONObject(i: Int): JSONObject = get(i) as? JSONObject ?: throw JSONException("Value at $i is not a JSONObject")
    fun optJSONObject(i: Int): JSONObject? = list.getOrNull(i) as? JSONObject
    fun getJSONArray(i: Int): JSONArray = get(i) as? JSONArray ?: throw JSONException("Value at $i is not a JSONArray")
    fun optJSONArray(i: Int): JSONArray? = list.getOrNull(i) as? JSONArray
    fun join(sep: String): String = list.joinToString(sep) { StringBuilder().also { sb -> writeValue(sb, it, 0, 0) }.toString() }

    override fun toString(): String = StringBuilder().also { write(it, 0, 0) }.toString()
    fun toString(indent: Int): String = StringBuilder().also { write(it, indent, 0) }.toString()
    internal fun write(sb: StringBuilder, indent: Int, level: Int) {
        sb.append('[')
        list.forEachIndexed { i, v ->
            if (i > 0) sb.append(',')
            if (indent > 0) { sb.append('\n'); repeat((level + 1) * indent) { sb.append(' ') } }
            writeValue(sb, v, indent, level + 1)
        }
        if (indent > 0 && list.isNotEmpty()) { sb.append('\n'); repeat(level * indent) { sb.append(' ') } }
        sb.append(']')
    }
    override fun equals(other: Any?) = other is JSONArray && other.list == list
    override fun hashCode() = list.hashCode()
}

class JSONTokener(private val s: String) {
    private var i = 0
    private fun skip() { while (i < s.length && s[i].isWhitespace()) i++ }
    fun nextValue(): Any {
        skip()
        if (i >= s.length) throw JSONException("End of input")
        return when (val c = s[i]) {
            '{' -> obj()
            '[' -> arr()
            '"', '\'' -> str(c)
            else -> literal()
        }
    }
    private fun obj(): JSONObject {
        val o = JSONObject()
        i++
        skip()
        if (i < s.length && s[i] == '}') { i++; return o }
        while (true) {
            skip()
            val k = when (val v = nextValue()) { is String -> v; else -> v.toString() }
            skip()
            if (i >= s.length || (s[i] != ':' && s[i] != '=')) throw JSONException("Expected ':' at $i")
            i++
            if (i < s.length && s[i] == '>') i++
            o.map[k] = nextValue()
            skip()
            if (i >= s.length) throw JSONException("Unterminated object")
            when (s[i]) {
                ',', ';' -> { i++; skip(); if (i < s.length && s[i] == '}') { i++; return o } }
                '}' -> { i++; return o }
                else -> throw JSONException("Unterminated object at $i")
            }
        }
    }
    private fun arr(): JSONArray {
        val a = JSONArray()
        i++
        skip()
        if (i < s.length && s[i] == ']') { i++; return a }
        while (true) {
            a.list.add(nextValue())
            skip()
            if (i >= s.length) throw JSONException("Unterminated array")
            when (s[i]) {
                ',' -> { i++; skip(); if (i < s.length && s[i] == ']') { i++; return a } }
                ']' -> { i++; return a }
                else -> throw JSONException("Unterminated array at $i")
            }
        }
    }
    private fun str(q: Char): String {
        i++
        val sb = StringBuilder()
        while (i < s.length) {
            val c = s[i++]
            if (c == q) return sb.toString()
            if (c == '\\') {
                when (val e = s[i++]) {
                    'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r')
                    'b' -> sb.append('\b'); 'f' -> sb.append('\u000c')
                    'u' -> { sb.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                    else -> sb.append(e)
                }
            } else sb.append(c)
        }
        throw JSONException("Unterminated string")
    }
    private fun literal(): Any {
        val start = i
        while (i < s.length && s[i] !in ",:]}/\\\"[{;=#" && !s[i].isWhitespace()) i++
        val t = s.substring(start, i)
        return when {
            t.equals("null", true) -> JSONObject.NULL
            t.equals("true", true) -> true
            t.equals("false", true) -> false
            t.isEmpty() -> throw JSONException("Expected literal value at $start")
            else -> {
                if (t.none { it == '.' || it == 'e' || it == 'E' }) {
                    t.toLongOrNull()?.let { l -> return if (l in Int.MIN_VALUE..Int.MAX_VALUE) l.toInt() else l }
                }
                t.toDoubleOrNull() ?: t
            }
        }
    }
}

private fun num(v: Any, name: String): Double = optNum(v) ?: throw JSONException("Value $v at $name is not a number")
private fun optNum(v: Any?): Double? = when (v) {
    is Number -> v.toDouble()
    is String -> v.toDoubleOrNull()
    else -> null
}
private fun bool(v: Any?): Boolean? = when (v) {
    is Boolean -> v
    is String -> when { v.equals("true", true) -> true; v.equals("false", true) -> false; else -> null }
    else -> null
}

/** أرقام بنفس كتابة org.json: 2.0 تصبح 2، والكسور بأقصر تمثيل. */
private fun toStr(v: Any): String = when (v) {
    is Double -> if (v == kotlin.math.floor(v) && kotlin.math.abs(v) < 1e15) v.toLong().toString() else v.toString()
    is Float -> v.toDouble().let { d -> if (d == kotlin.math.floor(d) && kotlin.math.abs(d) < 1e15) d.toLong().toString() else v.toString() }
    else -> v.toString()
}

internal fun writeValue(sb: StringBuilder, v: Any?, indent: Int, level: Int) {
    when (v) {
        null -> sb.append("null")
        is JSONObject -> v.write(sb, indent, level)
        is JSONArray -> v.write(sb, indent, level)
        is String -> quoteTo(sb, v)
        is Number -> sb.append(toStr(v))
        is Boolean -> sb.append(v)
        else -> if (v == JSONObject.NULL) sb.append("null") else quoteTo(sb, v.toString())
    }
}

internal fun quoteTo(sb: StringBuilder, s: String) {
    sb.append('"')
    for (c in s) {
        when (c) {
            '"' -> sb.append("\\\""); '\\' -> sb.append("\\\\"); '/' -> sb.append("\\/")
            '\n' -> sb.append("\\n"); '\r' -> sb.append("\\r"); '\t' -> sb.append("\\t")
            '\b' -> sb.append("\\b"); '\u000c' -> sb.append("\\f")
            else -> if (c < ' ' || c in ' '..' ') sb.append("\\u").append(c.code.toString(16).padStart(4, '0')) else sb.append(c)
        }
    }
    sb.append('"')
}
