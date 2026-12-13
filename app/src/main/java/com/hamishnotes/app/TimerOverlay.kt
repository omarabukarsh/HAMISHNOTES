package com.hamishnotes.app

import android.animation.ValueAnimator
import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.TextView
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * نافذة المؤقت فوق التطبيقات الأخرى (إذن «الظهور فوق التطبيقات»): تظهر حين يخرج المستخدم من التطبيق
 * والمؤقت يعمل، وتختفي حين يعود إليه أو ينتهي المؤقت.
 * - تبقى كاملة داخل الشاشة دائمًا (حتى عند فتحها من الشريحة أو تدوير الجهاز).
 * - عند إفلاتها بعد السحب تلتصق بأقرب حافة يمينًا أو يسارًا، ويُحفظ موضعها.
 * - سحبها إلى دائرة ✕ أسفل الشاشة يخفيها حتى المرة التالية التي يُترك فيها التطبيق.
 */
object TimerOverlay {
    private var view: ComposeView? = null
    private var owner: OverlayOwner? = null
    private var params: WindowManager.LayoutParams? = null
    private var target: TextView? = null
    private var callbacks: ComponentCallbacks? = null
    private var snapAnim: ValueAnimator? = null

    /** النافذة ملتصقة بالحافة اليمنى: يتغيّر حجمها (فتح/طيّ) وتبقى حافتها اليمنى مكانها. */
    private var anchorRight = true

    /** أخفاها المستخدم بسحبها إلى ✕: لا تظهر حتى يعود إلى التطبيق ثم يخرج منه. */
    private var dismissed = false

    fun canShow(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(ctx)

    /** عاد المستخدم إلى التطبيق: تُخفى النافذة، ويُلغى إخفاؤها اليدوي للمرة القادمة. */
    fun onAppVisible(ctx: Context) {
        dismissed = false
        hide(ctx)
    }

    private fun wm(ctx: Context) = ctx.applicationContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    /** المساحة المتاحة على الشاشة (بإحداثيات النافذة) دون شريطي النظام. */
    private fun area(ctx: Context): Rect {
        val wm = wm(ctx)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val m = wm.currentWindowMetrics
            val ins = m.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val b = m.bounds
            Rect(ins.left, ins.top, b.width() - ins.right, b.height() - ins.bottom)
        } else {
            val dm = android.util.DisplayMetrics()
            @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(dm)
            val res = ctx.resources
            fun dimen(name: String): Int {
                val id = res.getIdentifier(name, "dimen", "android")
                return if (id > 0) res.getDimensionPixelSize(id) else 0
            }
            Rect(0, dimen("status_bar_height"), dm.widthPixels, dm.heightPixels - dimen("navigation_bar_height"))
        }
    }

    private fun dp(ctx: Context, v: Float) = (v * ctx.resources.displayMetrics.density).roundToInt()

    /** يعيد النافذة إلى داخل الشاشة إن كان جزء منها خارجها. */
    private fun clamp(ctx: Context, update: Boolean = true) {
        val v = view ?: return
        val lp = params ?: return
        val a = area(ctx)
        val m = dp(ctx, 8f)
        val w = v.width.takeIf { it > 0 } ?: return
        val h = v.height.takeIf { it > 0 } ?: return
        val nx = lp.x.coerceIn(a.left + m, (a.right - w - m).coerceAtLeast(a.left + m))
        val ny = lp.y.coerceIn(a.top + m, (a.bottom - h - m).coerceAtLeast(a.top + m))
        if (nx != lp.x || ny != lp.y) {
            lp.x = nx; lp.y = ny
            if (update) try { wm(ctx).updateViewLayout(v, lp) } catch (_: Throwable) {}
        }
    }

    private fun save(ctx: Context) {
        val lp = params ?: return
        ctx.applicationContext.getSharedPreferences("mynotes_session", Context.MODE_PRIVATE).edit()
            .putInt("overlay_x", lp.x).putInt("overlay_y", lp.y).apply()
    }

    /** يلصق النافذة بأقرب حافة (يمين أو يسار) بحركة قصيرة. */
    private fun snap(ctx: Context) {
        val v = view ?: return
        val lp = params ?: return
        val a = area(ctx)
        val m = dp(ctx, 8f)
        val left = a.left + m
        val right = (a.right - v.width - m).coerceAtLeast(left)
        val dest = if (lp.x + v.width / 2 < (a.left + a.right) / 2) left else right
        snapAnim?.cancel()
        snapAnim = ValueAnimator.ofInt(lp.x, dest).apply {
            duration = 220
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                if (view == null) return@addUpdateListener
                lp.x = it.animatedValue as Int
                try { wm(ctx).updateViewLayout(v, lp) } catch (_: Throwable) {}
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    val vv = view ?: return
                    anchorRight = dest != left
                    overlayAnchorRight = anchorRight
                    // ربما تغيّر حجمها أثناء الحركة (طُويت): تُلصق بالحافة بحجمها الحالي
                    lp.x = if (anchorRight) (a.right - vv.width - m).coerceAtLeast(left) else left
                    try { wm(ctx).updateViewLayout(vv, lp) } catch (_: Throwable) {}
                    clamp(ctx)
                    save(ctx)
                }
            })
            start()
        }
    }

    /** حجم النافذة تغيّر: الملتصقة يمينًا تحتفظ بحافتها اليمنى، ثم تبقى داخل الشاشة. */
    private fun resized(ctx: Context, oldW: Int, newW: Int) {
        val v = view ?: return
        val lp = params ?: return
        if (oldW <= 0) {
            val a = area(ctx)
            anchorRight = lp.x + newW / 2 > (a.left + a.right) / 2
            overlayAnchorRight = anchorRight
        } else if (anchorRight && snapAnim?.isRunning != true) {
            lp.x += oldW - newW
            try { wm(ctx).updateViewLayout(v, lp) } catch (_: Throwable) {}
        }
        clamp(ctx)
    }

    /** يفتح التطبيق على المستند الحالي (زر «العودة إلى الدفتر» أو الضغط على الوقت). */
    private fun openApp(ctx: Context) {
        try {
            ctx.startActivity(
                android.content.Intent(ctx, StartActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Throwable) {}
        hide(ctx)
    }

    // ---------- دائرة الإخفاء أسفل الشاشة ----------

    private fun targetSize(ctx: Context) = dp(ctx, 64f)

    private fun showTarget(ctx: Context) {
        if (target != null) return
        val s = targetSize(ctx)
        val t = TextView(ctx.applicationContext).apply {
            text = "✕"
            textSize = 24f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xCC1F2229.toInt())
                setStroke(dp(ctx, 2f), 0x66FFFFFF)
            }
            contentDescription = L("إخفاء المؤقت", "Hide timer")
        }
        val lp = baseParams(s, s).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(ctx, 40f)
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        try {
            wm(ctx).addView(t, lp)
            target = t
        } catch (_: Throwable) {}
    }

    private fun hideTarget(ctx: Context) {
        val t = target ?: return
        try { wm(ctx).removeView(t) } catch (_: Throwable) {}
        target = null
    }

    /** هل مركز النافذة فوق دائرة الإخفاء؟ */
    private fun overTarget(ctx: Context): Boolean {
        val v = view ?: return false
        val lp = params ?: return false
        val a = area(ctx)
        val cx = lp.x + v.width / 2f
        val cy = lp.y + v.height / 2f
        val tx = (a.left + a.right) / 2f
        val ty = a.bottom - dp(ctx, 40f) - targetSize(ctx) / 2f
        return hypot(cx - tx, cy - ty) < dp(ctx, 90f)
    }

    private fun baseParams(w: Int, h: Int) = WindowManager.LayoutParams(
        w, h,
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    )

    // ---------- الإظهار والإخفاء ----------

    fun show(ctx: Context) {
        if (view != null || dismissed || AppController.pomoPhase == 0 || !AppController.pomoOverlay || !canShow(ctx)) return
        val app = ctx.applicationContext
        val wm = wm(app)
        val prefs = app.getSharedPreferences("mynotes_session", Context.MODE_PRIVATE)
        val a = area(app)
        val lp = baseParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.START
            flags = flags or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            x = prefs.getInt("overlay_x", a.right - dp(app, 320f))
            y = prefs.getInt("overlay_y", a.top + dp(app, 72f))
        }
        val o = OverlayOwner().apply { create() }
        val v = ComposeView(app)
        v.setViewTreeLifecycleOwner(o)
        v.setViewTreeSavedStateRegistryOwner(o)
        v.setContent {
            MyNotesTheme {
                OverlayTimerCard(
                    onDragStart = {
                        snapAnim?.cancel()
                        showTarget(app)
                    },
                    onDrag = { d ->
                        // تتبع الإصبع وقد يخرج جزء منها من الشاشة أثناء السحب
                        lp.x += d.x.roundToInt()
                        lp.y += d.y.roundToInt()
                        try { wm.updateViewLayout(v, lp) } catch (_: Throwable) {}
                        target?.let { t ->
                            val on = overTarget(app)
                            t.scaleX = if (on) 1.25f else 1f
                            t.scaleY = if (on) 1.25f else 1f
                        }
                    },
                    onDragEnd = { finger ->
                        val drop = overTarget(app)
                        hideTarget(app)
                        if (drop) {
                            dismissed = true
                            hide(app)
                        } else {
                            val a = area(app)
                            val fx = lp.x + finger.x
                            val near = dp(app, 36f)
                            if (fx <= a.left + near || fx >= a.right - near) {
                                // الإصبع لمس الحافة: تنطوي عند ارتفاع الإصبع، والشريحة داخل الشاشة
                                anchorRight = fx >= a.right - near
                                overlayAnchorRight = anchorRight
                                val chipH = dp(app, 52f)
                                lp.y = (lp.y + finger.y.roundToInt() - chipH / 2).coerceIn(a.top, a.bottom - chipH)
                                lp.x = if (anchorRight) a.right - v.width else a.left
                                try { wm.updateViewLayout(v, lp) } catch (_: Throwable) {}
                                AppController.pomoCollapsed = true
                                v.post { clamp(app); save(app) }
                            } else snap(app)
                        }
                    },
                    edgeDist = { x ->
                        val a = area(app)
                        val fx = lp.x + x
                        minOf(fx - a.left, a.right - fx)
                    },
                    onOpenApp = { openApp(app) }
                )
            }
        }
        // حجم النافذة تغيّر (فُتحت من الشريحة أو طُويت): تبقى داخل الشاشة
        v.addOnLayoutChangeListener { _: View, l, t, r, b, ol, ot, or_, ob ->
            val w = r - l
            val ow = or_ - ol
            if (w != ow || b - t != ob - ot) v.post { resized(app, ow, w) }
        }
        try {
            wm.addView(v, lp)
            o.resume()
            view = v; owner = o; params = lp
            // تدوير الجهاز أو تغيّر حجم الشاشة
            callbacks = object : ComponentCallbacks {
                override fun onConfigurationChanged(newConfig: Configuration) { view?.post { clamp(app) } }
                @Deprecated("Deprecated in Java") override fun onLowMemory() {}
            }.also { app.registerComponentCallbacks(it) }
        } catch (_: Throwable) {
            o.destroy()
        }
    }

    fun hide(ctx: Context) {
        snapAnim?.cancel(); snapAnim = null
        hideTarget(ctx)
        callbacks?.let { ctx.applicationContext.unregisterComponentCallbacks(it) }
        callbacks = null
        val v = view ?: return
        try { wm(ctx).removeView(v) } catch (_: Throwable) {}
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
