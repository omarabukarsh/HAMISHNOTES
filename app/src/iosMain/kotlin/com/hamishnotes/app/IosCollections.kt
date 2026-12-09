// طبقة توافق iOS: دوال مجموعات من مكتبة جافا يستعملها الكود (في نفس الحزمة فتُرى دون import).
package com.hamishnotes.app

fun <K : Comparable<K>, V> Map<out K, V>.toSortedMap(): java.util.TreeMap<K, V> {
    val m = java.util.TreeMap<K, V>()
    for ((k, v) in this) m[k] = v
    return m
}

fun <K, V> MutableMap<K, V>.putIfAbsent(key: K, value: V): V? {
    val old = this[key]
    if (old == null) this[key] = value
    return old
}

/**
 * LinkedHashMap بترتيب الاستعمال و removeEldestEntry كما في جافا (ذاكرة LRU).
 * يحل محل kotlin.collections.LinkedHashMap داخل حزمة التطبيق.
 */
open class LinkedHashMap<K, V>(initialCapacity: Int = 16, loadFactor: Float = 0.75f, private val accessOrder: Boolean = false) :
    AbstractMutableMap<K, V>() {
    constructor(initialCapacity: Int) : this(initialCapacity, 0.75f, false)
    constructor(other: Map<out K, V>) : this(16, 0.75f, false) { putAll(other) }

    private val map = kotlin.collections.LinkedHashMap<K, V>(initialCapacity)

    protected open fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean = false

    override val size: Int get() = map.size
    override fun containsKey(key: K) = map.containsKey(key)
    override fun containsValue(value: V) = map.containsValue(value)
    override fun get(key: K): V? {
        if (!accessOrder || !map.containsKey(key)) return map[key]
        @Suppress("UNCHECKED_CAST")
        val v = map.remove(key) as V
        map[key] = v
        return v
    }
    override fun put(key: K, value: V): V? {
        val old = if (accessOrder) map.remove(key) else null
        val prev = map.put(key, value) ?: old
        val eldest = map.entries.firstOrNull()
        if (eldest != null && removeEldestEntry(eldest)) map.remove(eldest.key)
        return prev
    }
    override fun remove(key: K): V? = map.remove(key)
    override fun clear() = map.clear()
    override val entries: MutableSet<MutableMap.MutableEntry<K, V>> get() = map.entries
    override val keys: MutableSet<K> get() = map.keys
    override val values: MutableCollection<V> get() = map.values
}
