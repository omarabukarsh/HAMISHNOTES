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

    private fun bounds(ctx: Context): Rect {
        val wm = wm(ctx)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Rect(wm.currentWindowMetrics.bounds)
        else {
            val dm = android.util.DisplayMetrics()
            @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(dm)
            Rect(0, 0, dm.widthPixels, dm.heightPixels)
        }
    }

    /** المسافة بين النافذة والحافة التي التصقت بها (البطاقة نفسها لها هامش شفاف 6dp). */
    private fun inset(ctx: Context) = dp(ctx, 4f)

    private fun pinnedRight(lp: WindowManager.LayoutParams) =
        lp.gravity and Gravity.HORIZONTAL_GRAVITY_MASK == Gravity.RIGHT

    private fun pinnedBottom(lp: WindowManager.LayoutParams) =
        lp.gravity and Gravity.VERTICAL_GRAVITY_MASK == Gravity.BOTTOM

    /** الحافة اليسرى للنافذة على الشاشة، أيًّا كان الركن المثبّتة به. */
    private fun leftOf(ctx: Context, v: View, lp: WindowManager.LayoutParams) =
        if (pinnedRight(lp)) bounds(ctx).width() - lp.x - v.width else lp.x

    /** الحافة العليا للنافذة على الشاشة، أيًّا كان الركن المثبّتة به. */
    private fun topOf(ctx: Context, v: View, lp: WindowManager.LayoutParams) =
        if (pinnedBottom(lp)) bounds(ctx).height() - lp.y - v.height else lp.y

    /** تحرير النافذة من ركنها (للسحب والحركة): الإزاحة تُقاس من أعلى يسار الشاشة. */
    private fun unpin(ctx: Context) {
        val v = view ?: return
        val lp = params ?: return
        if (!pinnedRight(lp) && !pinnedBottom(lp)) return
        val x = leftOf(ctx, v, lp)
        val y = topOf(ctx, v, lp)
        lp.x = x; lp.y = y
        lp.gravity = Gravity.TOP or Gravity.LEFT
        try { wm(ctx).updateViewLayout(v, lp) } catch (_: Throwable) {}
    }

    /**
     * تثبيت النافذة بالركن الأقرب: أفقيًا بحافتها الجانبية، وعموديًا بالأعلى إن كانت في النصف العلوي
     * وبالأسفل إن كانت في النصف السفلي. حين يتغيّر حجمها (فتح/طيّ) يبقى ذلك الركن مكانه،
     * فتتمدد دائمًا عكس الحواف نحو داخل الشاشة.
     * [top] و[h]: موضع النافذة العلوي على الشاشة وارتفاعها الحالي.
     */
    private fun pin(ctx: Context, right: Boolean, top: Int, h: Int, lp: WindowManager.LayoutParams) {
        val a = area(ctx)
        val sb = bounds(ctx)
        val t = fitY(ctx, top, h)
        val bottom = t + h / 2 > (a.top + a.bottom) / 2
        anchorRight = right
        overlayAnchorRight = right
        overlayAnchorBottom = bottom
        lp.gravity = (if (right) Gravity.RIGHT else Gravity.LEFT) or (if (bottom) Gravity.BOTTOM else Gravity.TOP)
        lp.x = if (right) sb.width() - a.right + inset(ctx) else a.left + inset(ctx)
        lp.y = if (bottom) sb.height() - (t + h) else t
    }

    /** الارتفاع داخل الشاشة لنافذة بهذا الارتفاع. */
    private fun fitY(ctx: Context, y: Int, h: Int): Int {
        val a = area(ctx)
        val m = dp(ctx, 8f)
        return y.coerceIn(a.top + m, (a.bottom - h - m).coerceAtLeast(a.top + m))
    }

    /** يعيد النافذة إلى ركنها وداخل الشاشة (بعد ظهورها أول مرة أو تدوير الجهاز). */
    private fun clamp(ctx: Context) {
        val v = view ?: return
        val lp = params ?: return
        if (snapAnim?.isRunning == true || v.height <= 0) return
        pin(ctx, anchorRight, topOf(ctx, v, lp), v.height, lp)
        try { wm(ctx).updateViewLayout(v, lp) } catch (_: Throwable) {}
    }

    private fun save(ctx: Context) {
        val v = view ?: return
        val lp = params ?: return
        ctx.applicationContext.getSharedPreferences("mynotes_session", Context.MODE_PRIVATE).edit()
            .putBoolean("overlay_right", anchorRight).putInt("overlay_y", topOf(ctx, v, lp)).apply()
    }

    /** يلصق النافذة (كاملة أو شريحة) بأقرب حافة يمينًا أو يسارًا بحركة قصيرة، على الارتفاع نفسه. */
    private fun snap(ctx: Context) {
        val v = view ?: return
        val lp = params ?: return
        unpin(ctx)
        val a = area(ctx)
        val right = lp.x + v.width / 2 >= (a.left + a.right) / 2
        val dest = if (right) a.right - inset(ctx) - v.width else a.left + inset(ctx)
        val y0 = lp.y
        val y1 = fitY(ctx, lp.y, v.height)
        snapAnim?.cancel()
        snapAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            val x0 = lp.x
            duration = 220
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                if (view == null) return@addUpdateListener
                val f = it.animatedValue as Float
                lp.x = (x0 + (dest - x0) * f).roundToInt()
                lp.y = (y0 + (y1 - y0) * f).roundToInt()
                try { wm(ctx).updateViewLayout(v, lp) } catch (_: Throwable) {}
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    val vv = view ?: return
                    if (cancelled) return
                    pin(ctx, right, lp.y, vv.height, lp)
                    try { wm(ctx).updateViewLayout(vv, lp) } catch (_: Throwable) {}
                    save(ctx)
                }
            })
            start()
        }
    }

    /** الطيّ عند الحافة بالسحب: النافذة مخفية حتى تصغر إلى الشريحة. */
    private var foldPending: Runnable? = null

    /** إظهار النافذة بعد أن تستقر في ركنها إثر تمددها. */
    private var growReveal: Runnable? = null

    /**
     * تغيّر حجم النافذة (تتمدد أو تنكمش). الركن المثبّت يبقى مكانه؛ وإن خرج طرفها الآخر من الشاشة
     * (شاشة قصيرة) تُزاح بقدر ذلك فقط.
     */
    private fun resized(ctx: Context, v: View) {
        val lp = params ?: return
        if (snapAnim?.isRunning == true) return
        val h = v.height
        val top = topOf(ctx, v, lp)
        val t = fitY(ctx, top, h)
        if (t != top) {
            lp.y = if (pinnedBottom(lp)) bounds(ctx).height() - (t + h) else t
            try { wm(ctx).updateViewLayout(v, lp) } catch (_: Throwable) {}
        }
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
        val cx = leftOf(ctx, v, lp) + v.width / 2f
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
            flags = flags or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            y = prefs.getInt("overlay_y", a.top + dp(app, 72f))
        }
        // تظهر دائمًا ملتصقة بحافة (الموضع القديم المحفوظ وسط الشاشة يُنقل إلى أقرب حافة)
        val right = if (prefs.contains("overlay_right")) prefs.getBoolean("overlay_right", true)
        else prefs.getInt("overlay_x", a.right) + dp(app, 80f) >= (a.left + a.right) / 2
        pin(app, right, lp.y, dp(app, 52f), lp)
        val o = OverlayOwner().apply { create() }
        val v = ComposeView(app)
        v.setViewTreeLifecycleOwner(o)
        v.setViewTreeSavedStateRegistryOwner(o)
        v.setContent {
            MyNotesTheme {
                OverlayTimerCard(
                    onDragStart = {
                        snapAnim?.cancel()
                        foldPending?.let { v.removeCallbacks(it) }; foldPending = null
                        v.alpha = 1f
                        unpin(app)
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
                                // الإصبع لمس الحافة: تنطوي عند ارتفاع الإصبع ملتصقة بالحافة مباشرة.
                                // النافذة الكاملة تُخفى حتى تصغر إلى الشريحة كي لا تُرى في مكانها الجديد بحجمها القديم.
                                val chipH = dp(app, 52f)
                                val wasOpen = !AppController.pomoCollapsed
                                pin(app, fx >= a.right - near, lp.y + finger.y.roundToInt() - chipH / 2, chipH, lp)
                                if (wasOpen) {
                                    // النافذة الكاملة تُخفى، وتصغر مباشرة إلى الشريحة (دون انكماش) ثم تظهر الشريحة عند الحافة
                                    overlayFoldInstant = true
                                    v.alpha = 0f
                                    val show = Runnable { foldPending = null; overlayFoldInstant = false; v.alpha = 1f }
                                    foldPending = show
                                    v.postDelayed(show, 400)
                                } else {
                                    // الشريحة نفسها: ركنها الأسفل يُقاس بارتفاعها الحالي
                                    pin(app, anchorRight, lp.y + finger.y.roundToInt() - chipH / 2, v.height, lp)
                                }
                                try { wm.updateViewLayout(v, lp) } catch (_: Throwable) {}
                                AppController.pomoCollapsed = true
                                save(app)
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
            val h = b - t
            if (w == or_ - ol && h == ob - ot) return@addOnLayoutChangeListener
            // تتمدد (فتح البطاقة): بعض الأجهزة ترسم الإطار الأول بالحجم الجديد قبل أن تنقل النافذة إلى ركنها،
            // فيظهر جزء منها خارج الشاشة لحظة. تُخفى إطارين حتى يستقر موضعها
            if (or_ - ol > 0 && (w > or_ - ol || h > ob - ot) && foldPending == null) {
                v.alpha = 0f
                growReveal?.let { v.removeCallbacks(it) }
                growReveal = Runnable { growReveal = null; if (foldPending == null) v.alpha = 1f }.also { v.postDelayed(it, 48) }
            }
            foldPending?.let { show ->
                // صغرت إلى الشريحة: تظهر في الإطار التالي ملتصقة بالحافة
                v.removeCallbacks(show)
                foldPending = null
                v.postDelayed({ overlayFoldInstant = false; v.alpha = 1f }, 32)
            }
            if (or_ - ol <= 0) v.post { clamp(app) } else v.post { resized(app, v) }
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
        foldPending = null
        growReveal = null
        overlayFoldInstant = false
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
