package java.util.concurrent

import com.hamishnotes.app.Runnable
import kotlinx.coroutines.*

typealias CancellationException = kotlin.coroutines.cancellation.CancellationException
typealias ConcurrentHashMap<K, V> = HashMap<K, V>
typealias CopyOnWriteArrayList<E> = ArrayList<E>

fun interface ThreadFactory { fun newThread(r: Runnable): com.hamishnotes.app.Thread }

/** منفّذ تسلسلي (مهمة بعد مهمة) فوق coroutines، بديل newSingleThreadExecutor. */
class ExecutorService internal constructor(parallel: Int) : Executor {
    @OptIn(ExperimentalCoroutinesApi::class)
    private val dispatcher = Dispatchers.Default.limitedParallelism(parallel)
    @OptIn(DelicateCoroutinesApi::class)
    override fun execute(command: Runnable) { GlobalScope.launch(dispatcher) { command.run() } }
    fun execute(command: () -> Unit) = execute(Runnable { command() })
    fun submit(command: () -> Unit) = execute(command)
    fun shutdown() {}
    val coroutineDispatcher: CoroutineDispatcher get() = dispatcher
}

interface Executor { fun execute(command: Runnable) }

object Executors {
    fun newSingleThreadExecutor(): ExecutorService = ExecutorService(1)
    fun newSingleThreadExecutor(factory: ThreadFactory): ExecutorService = ExecutorService(1)
    fun newFixedThreadPool(n: Int): ExecutorService = ExecutorService(n)
}


enum class TimeUnit { MILLISECONDS, SECONDS, MINUTES;
    fun toMillis(v: Long) = when (this) { MILLISECONDS -> v; SECONDS -> v * 1000; MINUTES -> v * 60000 }
}

class AtomicBoolean(var value: Boolean = false) { fun get() = value; fun set(v: Boolean) { value = v }
    fun getAndSet(v: Boolean): Boolean { val o = value; value = v; return o }
    fun compareAndSet(e: Boolean, v: Boolean): Boolean = if (value == e) { value = v; true } else false }
