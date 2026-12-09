// طبقة توافق iOS: android.view (أحداث MotionEvent لا تصل في iPad؛ القلم عبر pointerInput في Compose)
package android.view

import android.content.Context

open class View internal constructor() {
    open val context: Context get() = com.hamishnotes.app.IosActivity
    open val parent: ViewParent? get() = null
    open val rootView: View get() = this
    open var layoutParams: Any? = null
    open fun requestUnbufferedDispatch(ev: MotionEvent) {}
    open fun performHapticFeedback(type: Int): Boolean = false
    open fun post(r: () -> Unit): Boolean { com.hamishnotes.app.IosPlatform.runOnMain(r); return true }
    open val width: Int get() = 0
    open val height: Int get() = 0
    companion object {
        val root = View()
        const val VISIBLE = 0; const val INVISIBLE = 4; const val GONE = 8
    }
}
interface ViewParent

class Window {
    var callback: Callback? = null
    var attributes: WindowManager.LayoutParams = WindowManager.LayoutParams()
    interface Callback {
        fun dispatchTouchEvent(event: MotionEvent): Boolean
        fun dispatchGenericMotionEvent(event: MotionEvent): Boolean
        fun dispatchKeyEvent(event: KeyEvent): Boolean
    }
}

interface WindowManager {
    fun updateViewLayout(view: View, params: Any?)
    class LayoutParams { var preferredDisplayModeId: Int = 0; var preferredRefreshRate: Float = 0f }
}

class MotionEvent private constructor() {
    val actionMasked: Int = 0
    val action: Int = 0
    val pointerCount: Int = 0
    val historySize: Int = 0
    val deviceId: Int = 0
    val buttonState: Int = 0
    val rawX: Float = 0f
    val rawY: Float = 0f
    val x: Float = 0f
    val y: Float = 0f
    val eventTime: Long = 0
    val source: Int = 0
    fun getToolType(i: Int): Int = TOOL_TYPE_FINGER
    fun getPressure(i: Int = 0): Float = 0f
    fun getHistoricalPressure(i: Int, pos: Int): Float = 0f
    fun getAxisValue(axis: Int, i: Int = 0): Float = 0f
    fun getTouchMajor(i: Int = 0): Float = 0f
    fun getX(i: Int): Float = 0f
    fun getY(i: Int): Float = 0f
    fun getPointerId(i: Int): Int = i
    companion object {
        const val ACTION_DOWN = 0; const val ACTION_UP = 1; const val ACTION_MOVE = 2; const val ACTION_CANCEL = 3
        const val ACTION_POINTER_DOWN = 5; const val ACTION_POINTER_UP = 6
        const val ACTION_HOVER_MOVE = 7; const val ACTION_HOVER_ENTER = 9; const val ACTION_HOVER_EXIT = 10
        const val TOOL_TYPE_UNKNOWN = 0; const val TOOL_TYPE_FINGER = 1; const val TOOL_TYPE_STYLUS = 2; const val TOOL_TYPE_MOUSE = 3; const val TOOL_TYPE_ERASER = 4
        const val AXIS_PRESSURE = 2; const val AXIS_TILT = 25; const val AXIS_ORIENTATION = 8
        const val BUTTON_STYLUS_PRIMARY = 32; const val BUTTON_STYLUS_SECONDARY = 64
    }
}

class KeyEvent private constructor() {
    val action: Int = 0
    val keyCode: Int = 0
    val repeatCount: Int = 0
    companion object { const val ACTION_DOWN = 0; const val ACTION_UP = 1; const val KEYCODE_HOME = 3; const val KEYCODE_BACK = 4 }
}

class InputDevice private constructor() {
    val sources: Int = 0
    val name: String = ""
    val descriptor: String = ""
    fun getMotionRange(axis: Int, source: Int): MotionRange? = null
    class MotionRange { val range: Float = 0f; val min: Float = 0f; val max: Float = 0f }
    companion object {
        const val SOURCE_STYLUS = 0x4002
        const val SOURCE_BLUETOOTH_STYLUS = 0xC002
        const val SOURCE_TOUCHSCREEN = 0x1002
        fun getDeviceIds(): IntArray = IntArray(0)
        fun getDevice(id: Int): InputDevice? = null
    }
}

object HapticFeedbackConstants { const val LONG_PRESS = 0; const val CLOCK_TICK = 4; const val CONFIRM = 16 }
