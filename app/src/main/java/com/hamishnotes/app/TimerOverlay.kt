package com.hamishnotes.app

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlin.math.roundToInt

/**
 * نافذة المؤقت فوق التطبيقات الأخرى (إذن «الظهور فوق التطبيقات»): تظهر حين يخرج المستخدم من التطبيق
 * والمؤقت يعمل، وتختفي حين يعود إليه أو ينتهي المؤقت. تُسحب إلى أي مكان ويُحفظ موضعها.
 */
object TimerOverlay {
    private var view: ComposeView? = null
    private var owner: OverlayOwner? = null
    private var params: WindowManager.LayoutParams? = null

    fun canShow(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(ctx)

    val showing get() = view != null

    fun show(ctx: Context) {
        if (view != null || AppController.pomoPhase == 0 || !canShow(ctx)) return
        val app = ctx.applicationContext
        val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val prefs = app.getSharedPreferences("mynotes_session", Context.MODE_PRIVATE)
        val dm = app.resources.displayMetrics
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("overlay_x", (dm.widthPixels - 330 * dm.density).roundToInt().coerceAtLeast(0))
            y = prefs.getInt("overlay_y", (80 * dm.density).roundToInt())
        }
        val o = OverlayOwner().apply { create() }
        val v = ComposeView(app).apply {
            setViewTreeLifecycleOwner(o)
            setViewTreeSavedStateRegistryOwner(o)
            setContent {
                MyNotesTheme {
                    OverlayTimerCard(
                        onDrag = { d ->
                            lp.x = (lp.x + d.x).roundToInt().coerceIn(0, (dm.widthPixels - 60).coerceAtLeast(0))
                            lp.y = (lp.y + d.y).roundToInt().coerceIn(0, (dm.heightPixels - 60).coerceAtLeast(0))
                            try { wm.updateViewLayout(this, lp) } catch (_: Throwable) {}
                        },
                        onDragEnd = { prefs.edit().putInt("overlay_x", lp.x).putInt("overlay_y", lp.y).apply() }
                    )
                }
            }
        }
        try {
            wm.addView(v, lp)
            o.resume()
            view = v; owner = o; params = lp
        } catch (_: Throwable) {
            o.destroy()
        }
    }

    fun hide(ctx: Context) {
        val v = view ?: return
        try { (ctx.applicationContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(v) } catch (_: Throwable) {}
        owner?.destroy()
        view = null; owner = null; params = null
    }
}

/** دورة حياة بسيطة لـ ComposeView خارج أي Activity. */
private class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

    fun create() {
        saved.performAttach()
        saved.performRestore(null)
        registry.currentState = Lifecycle.State.CREATED
    }
    fun resume() { registry.currentState = Lifecycle.State.RESUMED }
    fun destroy() { registry.currentState = Lifecycle.State.DESTROYED }
}
