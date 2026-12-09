// طبقة توافق iOS: الجزء المستخدم من java.util
package java.util

import kotlin.native.identityHashCode

import platform.Foundation.*

class UUID private constructor(private val s: String) {
    val mostSignificantBits: Long get() = s.replace("-", "").take(16).toULong(16).toLong()
    val leastSignificantBits: Long get() = s.replace("-", "").drop(16).toULong(16).toLong()
    override fun toString() = s
    override fun equals(other: Any?) = other is UUID && other.s == s
    override fun hashCode() = s.hashCode()
    companion object {
        fun randomUUID(): UUID = UUID(NSUUID().UUIDString.lowercase())
        fun fromString(s: String): UUID = UUID(s.lowercase())
        fun nameUUIDFromBytes(b: ByteArray): UUID {
            val h = b.contentHashCode().toUInt().toString(16).padStart(8, '0')
            return UUID("$h-0000-3000-8000-${b.size.toString(16).padStart(12, '0')}")
        }
    }
}

class Locale(val language: String, val country: String = "") {
    fun getLanguage(): String = language
    fun toLanguageTag(): String = if (country.isEmpty()) language else "$language-$country"
    val displayLanguage: String get() = language
    override fun toString() = if (country.isEmpty()) language else "${language}_$country"
    override fun equals(other: Any?) = other is Locale && other.language == language && other.country == country
    override fun hashCode() = language.hashCode() * 31 + country.hashCode()
    companion object {
        val US = Locale("en", "US")
        val ENGLISH = Locale("en")
        val ROOT = Locale("")
        val UK = Locale("en", "GB")
        fun getDefault(): Locale = Locale(NSLocale.currentLocale.languageCode ?: "en")
        fun forLanguageTag(t: String) = Locale(t.substringBefore('-'), t.substringAfter('-', ""))
    }
}

open class Date(val time: Long = (NSDate().timeIntervalSince1970 * 1000).toLong()) : Comparable<Date> {
    fun getTime(): Long = time
    override fun compareTo(other: Date) = time.compareTo(other.time)
    fun toNSDate(): NSDate = NSDate.dateWithTimeIntervalSince1970(time / 1000.0)
}

/** تقويم ميلادي بالمنطقة الزمنية المحلية، عبر NSCalendar. */
class Calendar private constructor() {
    var timeInMillis: Long = Date().time
    private val cal = NSCalendar.currentCalendar
    private fun comps(): NSDateComponents = cal.components(ALL, Date(timeInMillis).toNSDate())
    private fun apply(c: NSDateComponents) { cal.dateFromComponents(c)?.let { timeInMillis = (it.timeIntervalSince1970 * 1000).toLong() } }
    fun get(field: Int): Int {
        val c = comps()
        return when (field) {
            YEAR -> c.year.toInt(); MONTH -> c.month.toInt() - 1; DAY_OF_MONTH -> c.day.toInt()
            HOUR_OF_DAY -> c.hour.toInt(); MINUTE -> c.minute.toInt(); SECOND -> c.second.toInt()
            MILLISECOND -> (timeInMillis % 1000).toInt(); DAY_OF_WEEK -> c.weekday.toInt()
            DAY_OF_YEAR -> cal.ordinalityOfUnit(NSCalendarUnitDay, NSCalendarUnitYear, Date(timeInMillis).toNSDate()).toInt()
            else -> 0
        }
    }
    fun set(field: Int, value: Int) {
        if (field == MILLISECOND) { timeInMillis = timeInMillis - timeInMillis % 1000 + value; return }
        val c = comps()
        when (field) {
            YEAR -> c.year = value.toLong(); MONTH -> c.month = (value + 1).toLong(); DAY_OF_MONTH -> c.day = value.toLong()
            HOUR_OF_DAY -> c.hour = value.toLong(); MINUTE -> c.minute = value.toLong(); SECOND -> c.second = value.toLong()
        }
        val ms = timeInMillis % 1000
        apply(c)
        timeInMillis += ms
    }
    fun add(field: Int, amount: Int) {
        val unit = when (field) { YEAR -> NSCalendarUnitYear; MONTH -> NSCalendarUnitMonth; HOUR_OF_DAY -> NSCalendarUnitHour; MINUTE -> NSCalendarUnitMinute; SECOND -> NSCalendarUnitSecond; else -> NSCalendarUnitDay }
        cal.dateByAddingUnit(unit, amount.toLong(), Date(timeInMillis).toNSDate(), 0u)?.let { timeInMillis = (it.timeIntervalSince1970 * 1000).toLong() }
    }
    var time: Date
        get() = Date(timeInMillis)
        set(v) { timeInMillis = v.time }
    companion object {
        private val ALL = NSCalendarUnitYear or NSCalendarUnitMonth or NSCalendarUnitDay or NSCalendarUnitHour or
            NSCalendarUnitMinute or NSCalendarUnitSecond or NSCalendarUnitWeekday
        const val YEAR = 1; const val MONTH = 2; const val DAY_OF_MONTH = 5; const val DAY_OF_YEAR = 6; const val DAY_OF_WEEK = 7
        const val HOUR_OF_DAY = 11; const val MINUTE = 12; const val SECOND = 13; const val MILLISECOND = 14
        fun getInstance(): Calendar = Calendar()
    }
}

open class TreeMap<K : Comparable<K>, V> : AbstractMutableMap<K, V>() {
    private val m = LinkedHashMap<K, V>()
    override fun put(key: K, value: V): V? = m.put(key, value)
    override val entries: MutableSet<MutableMap.MutableEntry<K, V>>
        get() {
            val sorted = m.entries.sortedBy { it.key }
            return object : AbstractMutableSet<MutableMap.MutableEntry<K, V>>() {
                override val size get() = sorted.size
                override fun add(element: MutableMap.MutableEntry<K, V>) = throw UnsupportedOperationException()
                override fun iterator(): MutableIterator<MutableMap.MutableEntry<K, V>> {
                    val it = sorted.iterator()
                    return object : MutableIterator<MutableMap.MutableEntry<K, V>> {
                        var last: K? = null
                        override fun hasNext() = it.hasNext()
                        override fun next() = it.next().also { e -> last = e.key }
                        override fun remove() { m.remove(last) }
                    }
                }
            }
        }
}

/** خريطة بالهوية (===) لا بالمساواة. */
class IdentityHashMap<K, V> : AbstractMutableMap<K, V>() {
    private class Key<K>(val k: K) {
        override fun equals(other: Any?) = other is Key<*> && other.k === k
        override fun hashCode() = (k as Any?)?.let { @OptIn(kotlin.experimental.ExperimentalNativeApi::class) it.identityHashCode() } ?: 0
    }
    private val m = LinkedHashMap<Key<K>, V>()
    override fun put(key: K, value: V): V? = m.put(Key(key), value)
    override fun get(key: K): V? = m[Key(key)]
    override fun containsKey(key: K) = m.containsKey(Key(key))
    override fun remove(key: K): V? = m.remove(Key(key))
    override val entries: MutableSet<MutableMap.MutableEntry<K, V>>
        get() = object : AbstractMutableSet<MutableMap.MutableEntry<K, V>>() {
            override val size get() = m.size
            override fun add(element: MutableMap.MutableEntry<K, V>) = throw UnsupportedOperationException()
            override fun iterator(): MutableIterator<MutableMap.MutableEntry<K, V>> {
                val it = m.entries.iterator()
                return object : MutableIterator<MutableMap.MutableEntry<K, V>> {
                    override fun hasNext() = it.hasNext()
                    override fun next(): MutableMap.MutableEntry<K, V> {
                        val e = it.next()
                        return object : MutableMap.MutableEntry<K, V> {
                            override val key get() = e.key.k
                            override val value get() = e.value
                            override fun setValue(newValue: V) = e.setValue(newValue)
                        }
                    }
                    override fun remove() = it.remove()
                }
            }
        }
}

object Collections {
    fun <E> newSetFromMap(map: MutableMap<E, Boolean>): MutableSet<E> = object : AbstractMutableSet<E>() {
        override val size get() = map.size
        override fun add(element: E) = map.put(element, true) == null
        override fun contains(element: E) = map.containsKey(element)
        override fun remove(element: E) = map.remove(element) != null
        override fun iterator(): MutableIterator<E> = map.keys.iterator()
    }
    fun <T> emptyList(): List<T> = kotlin.collections.emptyList()
    fun <T> unmodifiableList(l: List<T>): List<T> = l
    fun <T> synchronizedList(l: MutableList<T>): MutableList<T> = l
    fun <K, V> synchronizedMap(m: MutableMap<K, V>): MutableMap<K, V> = m
}

class Random(seed: Long = 0) {
    private val r = kotlin.random.Random(seed)
    fun nextInt(n: Int) = r.nextInt(n)
    fun nextInt() = r.nextInt()
    fun nextFloat() = r.nextFloat()
    fun nextDouble() = r.nextDouble()
    fun nextBoolean() = r.nextBoolean()
}

class Base64Impl
