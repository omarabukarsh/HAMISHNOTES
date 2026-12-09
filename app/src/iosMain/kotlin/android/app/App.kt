package android.app

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent

open class Activity : ContextWrapper() {
    open fun finish() {}
    open val isFinishing: Boolean get() = false
    open val isDestroyed: Boolean get() = false
    open var intent: Intent? = null
    open fun runOnUiThread(r: () -> Unit) = com.hamishnotes.app.IosPlatform.runOnMain(r)
}

class PendingIntent private constructor() {
    companion object {
        const val FLAG_IMMUTABLE = 0x04000000
        const val FLAG_UPDATE_CURRENT = 0x08000000
        fun getActivity(c: Context, code: Int, i: Intent, flags: Int) = PendingIntent()
        fun getBroadcast(c: Context, code: Int, i: Intent, flags: Int) = PendingIntent()
    }
}
