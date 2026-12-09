package android.os

import com.hamishnotes.app.IosPlatform

object Build {
    const val BRAND = "Apple"
    const val MANUFACTURER = "Apple"
    const val MODEL = "iPad"
    const val DEVICE = "ipad"
    const val PRODUCT = "ipad"
    object VERSION { const val SDK_INT = 35; const val RELEASE = "15" }
    object VERSION_CODES {
        const val M = 23; const val N = 24; const val O = 26; const val P = 28; const val Q = 29; const val R = 30
        const val S = 31; const val TIRAMISU = 33; const val UPSIDE_DOWN_CAKE = 34; const val VANILLA_ICE_CREAM = 35
    }
}

class Bundle {
    private val m = HashMap<String, Any?>()
    fun putString(k: String, v: String?) { m[k] = v }
    fun getString(k: String): String? = m[k] as? String
}

class Looper private constructor() { companion object { fun getMainLooper() = Looper(); fun myLooper() = Looper() } }

class Handler(looper: Looper? = null) {
    fun post(r: () -> Unit): Boolean { IosPlatform.runOnMain(r); return true }
    fun post(r: com.hamishnotes.app.Runnable): Boolean { IosPlatform.runOnMain { r.run() }; return true }
    fun postDelayed(r: () -> Unit, ms: Long): Boolean { IosPlatform.runOnMain(ms, r); return true }
    fun removeCallbacksAndMessages(token: Any?) {}
}

object SystemClock {
    fun uptimeMillis(): Long = com.hamishnotes.app.System.nanoTime() / 1_000_000
    fun elapsedRealtime(): Long = uptimeMillis()
    fun elapsedRealtimeNanos(): Long = com.hamishnotes.app.System.nanoTime()
}

/** ملف مفتوح للقراءة (يكفي PdfRenderer على iOS: يحمل المسار فقط). */
class ParcelFileDescriptor private constructor(val file: java.io.File) : java.io.Closeable {
    override fun close() {}
    val statSize: Long get() = file.length()
    companion object {
        const val MODE_READ_ONLY = 0x10000000
        fun open(file: java.io.File, mode: Int): ParcelFileDescriptor {
            if (!file.exists()) throw java.io.FileNotFoundException(file.path)
            return ParcelFileDescriptor(file)
        }
    }
}

class CancellationSignal { fun cancel() {} }
