// طبقة توافق iOS: امتدادات kotlinx.coroutines الخاصة بـ JVM
package kotlinx.coroutines

fun java.util.concurrent.ExecutorService.asCoroutineDispatcher(): CoroutineDispatcher = coroutineDispatcher
