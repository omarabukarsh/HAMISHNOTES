package com.hamishnotes.app

import android.os.BatteryManager
import android.os.Process
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * قراءة نص الصفحات في الخلفية: صفحة واحدة ومستند واحد في كل مرة، وبأولوية منخفضة.
 *  - البحث: كل صفحات المستند الذي يُبحث فيه، تباعًا
 *  - القريب: الصفحة المفتوحة وجارتاها، بعد أن تظهر ويهدأ المستخدم
 *  - الباقي: ببطء، والتطبيق مفتوح دون لمس، أو أثناء الشحن
 * أي لمسة أو كتابة أو تمرير توقفها، وما يطلبه المستخدم بنفسه (تمييز، تحديد) يسبقها.
 */
internal object BackgroundReader {
    enum class Need { SEARCH, NEAR, REST }

    /** التطبيق ظاهر على الشاشة. */
    @Volatile var visible = false
        set(v) {
            field = v
            if (v) wake()
        }

    /** قراءات يطلبها المستخدم الآن. */
    val urgent = AtomicInteger()

    private var job: Job? = null

    /** للاختبار: الساعة والشحن. */
    internal var clock: () -> Long = System::currentTimeMillis
    internal var charging: () -> Boolean = {
        runCatching { AppController.appContext.getSystemService(BatteryManager::class.java)?.isCharging == true }.getOrDefault(false)
    }

    /** خيط واحد أقل أولوية من الواجهة. */
    val lane: CoroutineDispatcher by lazy {
        Executors.newSingleThreadExecutor { r ->
            Thread({
                runCatching { Process.setThreadPriority(LOW_PRIORITY) }
                r.run()
            }, "page-reader").apply { isDaemon = true }
        }.asCoroutineDispatcher()
    }

    /** مستند جاهز، أو صفحة جديدة، أو بحث: يبدأ إن كان متوقفًا. من الخيط الرئيسي. */
    fun wake() {
        if (!visible || job?.isActive == true) return
        job = AppController.scope.launch {
            var last: DocSession? = null
            while (isActive && visible) {
                val (s, page, need) = next() ?: break
                if (!mayRead(need)) {
                    delay(CHECK_MS)
                    continue
                }
                // مستند واحد في كل مرة: ذاكرة السابق تُفرغ
                if (last !== s && last?.id != AppController.activeId) last?.releaseText()
                last = s
                rest(need, read(s, page, need))
            }
            if (last?.id != AppController.activeId) last?.releaseText()
        }
    }

    private fun shown(): List<DocSession> = AppController.run { tabs.filter { it.id == activeId || it.id == splitId }.sortedBy { it.id != activeId } }

    /** الصفحة التالية ولماذا تُقرأ، أو null إن قُرئ كل شيء. */
    internal fun next(): Triple<DocSession, Int, Need>? {
        val c = AppController
        val shown = shown().filter { !c.isLockedNow(it.id) }
        for (s in shown) if (s.wantsAll()) s.nextUnread()?.let { return Triple(s, it, Need.SEARCH) }
        for (s in shown) s.nearUnread()?.let { return Triple(s, it, Need.NEAR) }
        for (s in shown + c.tabs.filter { it !in shown && !c.isLockedNow(it.id) }) s.nextUnread()?.let { return Triple(s, it, Need.REST) }
        return null
    }

    /** يحق للقراءة أن تبدأ الآن. */
    internal fun mayRead(need: Need): Boolean {
        if (!visible || urgent.get() > 0) return false
        val open = shown()
        if (open.any { it.listState.isScrollInProgress || !it.screenReady() }) return false
        val c = AppController
        val quiet = clock() - maxOf(c.lastInteractionAt, c.lastInkAt, open.maxOfOrNull { it.lastScrollAt } ?: 0L)
        return when (need) {
            Need.SEARCH -> quiet > 600L
            Need.NEAR -> quiet > 1200L
            Need.REST -> (quiet > IDLE_MS || quiet > 3000L && charging()) && !RichReader.deviceBusy(c.appContext)
        }
    }

    /** يقرأ صفحة، ويعود بما استغرقته. */
    private suspend fun read(s: DocSession, page: Int, need: Need): Long {
        val from = clock()
        val ref = s.pdf?.pages?.getOrNull(page) ?: return 0L
        // لمسة أثناء القراءة توقفها، وتُعاد الصفحة لاحقًا
        fun go() = visible && urgent.get() == 0 &&
            (need == Need.SEARCH || AppController.lastInteractionAt <= from && AppController.lastInkAt <= from)
        val done = s.ocrPage(page, ::go)
        if (done == null && go()) s.cannotRead(ref)
        s.checkSearching()
        return clock() - from
    }

    /** راحة بين صفحة وأخرى: المعالج لا يعمل أكثر من نصف الوقت. */
    private suspend fun rest(need: Need, took: Long) {
        when (need) {
            Need.SEARCH -> delay(10L)
            Need.NEAR -> delay(100L)
            Need.REST -> delay(took.coerceIn(400L, 4000L))
        }
    }

    /** ملف استُورد ولم يُفتح: يُقرأ بعد التبويبات المفتوحة وبالشروط نفسها. */
    suspend fun readImported(s: DocSession, stop: () -> Boolean) {
        while (!stop()) {
            val p = s.nextUnread() ?: return
            if (job?.isActive == true || !mayRead(Need.REST)) delay(1000L) else rest(Need.REST, read(s, p, Need.REST))
        }
    }

    /** ينتظر وقتًا يصلح لقراءة ملف مستورد، فلا يُحمَّل قبله. */
    suspend fun awaitIdle() {
        while (job?.isActive == true || !mayRead(Need.REST)) delay(2000L)
    }

    private const val LOW_PRIORITY = 5
    private const val CHECK_MS = 400L
    private const val IDLE_MS = 15_000L
}
