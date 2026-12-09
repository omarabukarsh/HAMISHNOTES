package java.lang.ref

class WeakReference<T : Any>(referent: T?) {
    @OptIn(kotlin.experimental.ExperimentalNativeApi::class)
    private val ref = referent?.let { kotlin.native.ref.WeakReference(it) }
    @OptIn(kotlin.experimental.ExperimentalNativeApi::class)
    fun get(): T? = ref?.get()
    fun clear() {}
}
