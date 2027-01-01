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
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.TextView
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.IntSize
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
 * - الشريحة والبطاقة نافذتان منفصلتان. البطاقة تُضاف مباشرة في مكانها وبحجمها النهائي فوق الشريحة،
 *   وتتمدد داخلها من ركن الشريحة؛ وعند الطيّ تنكمش إلى الركن ثم تظهر الشريحة وتُزال نافذة البطاقة.
 *   لا يتغيّر حجم أي نافذة ولا موضعها أثناء الحركة، فلا يضيف النظام انزلاقه (هواوي) ولا يتأخر الفتح.
 * - تبقى كاملة داخل الشاشة دائمًا (حتى عند فتحها من الشريحة أو تدوير الجهاز).
 * - عند إفلاتها بعد السحب تلتصق بأقرب حافة يمينًا أو يسارًا، ويُحفظ موضعها.
 * - سحبها إلى دائرة ✕ أسفل الشاشة يخفيها حتى المرة التالية التي يُترك فيها التطبيق.
 */
object TimerOverlay {
    private class Win(val view: ComposeView, val owner: OverlayOwner, val lp: WindowManager.LayoutParams, val isCard: Boolean)

    private var chip: Win? = null
    private var card: Win? = null
    private var target: TextView? = null
    private var callbacks: ComponentCallbacks? = null
    private var snapAnim: ValueAnimator? = null

    /** النافذة ملتصقة بالحافة اليمنى. */
    private var anchorRight = true

    /** أخفاها المستخدم بسحبها إلى ✕: لا تظهر حتى يعود إلى التطبيق ثم يخرج منه. */
    private var dismissed = false

    /** مقاس الشريحة الداخلي بالبكسل: منه تبدأ البطاقة تمددها. */
    private var chipInner = IntSize.Zero

    /** البطاقة طُويت عند الحافة بالسحب: تختفي مباشرة دون حركة انكماش. */
    private var instantFold = false

    fun canShow(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(ctx)

    /** عاد المستخدم إلى التطبيق: تُخفى النافذة، ويُلغى إخفاؤها اليدوي للمرة القادمة. */
    fun onAppVisible(ctx: Context) {
        dismissed = false
        hide(ctx)
    }

    private fun wm(ctx: Context) = ctx.applicationContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("mynotes_session", Context.MODE_PRIVATE)

    /** المساحة المتاحة على الشاشة (بإحداثيات النافذة) دون شريطي النظام. */
    private fun area(ctx: Context): Rect {
        val wm = wm(ctx)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val m = wm.maximumWindowMetrics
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

    /**
     * حدود الشاشة كلها. لا تُؤخذ من currentWindowMetrics: فهي حدود نافذة التطبيق نفسه، وتضيق عند تقسيم
     * الشاشة، فتقفز نافذة المؤقت بعيدًا عن الإصبع عند سحبها.
     */
    internal fun bounds(ctx: Context): Rect {
        val wm = wm(ctx)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Rect(wm.maximumWindowMetrics.bounds)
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
    private fun leftOf(ctx: Context, w: Win) =
        if (pinnedRight(w.lp)) bounds(ctx).width() - w.lp.x - w.view.width else w.lp.x

    /** الحافة العليا للنافذة على الشاشة، أيًّا كان الركن المثبّتة به. */
    private fun topOf(ctx: Context, w: Win) = topOf(ctx, w.lp, w.view.height)

    private fun topOf(ctx: Context, lp: WindowManager.LayoutParams, h: Int) =
        if (pinnedBottom(lp)) bounds(ctx).height() - lp.y - h else lp.y

    private fun update(ctx: Context, w: Win) {
        try { wm(ctx).updateViewLayout(w.view, w.lp) } catch (_: Throwable) {}
    }

    /** تحرير النافذة من ركنها (للسحب والحركة): الإزاحة تُقاس من أعلى يسار الشاشة. */
    private fun unpin(ctx: Context, w: Win) {
        val lp = w.lp
        if (!pinnedRight(lp) && !pinnedBottom(lp)) return
        // مكانها الفعلي على الشاشة، لا المحسوب من عرضها: فلا تتحرك من تحت الإصبع عند بدء السحب
        val at = IntArray(2)
        if (w.view.isAttachedToWindow && w.view.width > 0) w.view.getLocationOnScreen(at)
        else { at[0] = leftOf(ctx, w); at[1] = topOf(ctx, w) }
        lp.x = at[0]; lp.y = at[1]
        lp.gravity = Gravity.TOP or Gravity.LEFT
        update(ctx, w)
    }

    /**
     * تثبيت النافذة بالركن الأقرب: أفقيًا بحافتها الجانبية، وعموديًا بالأعلى إن كانت في النصف العلوي
     * وبالأسفل إن كانت في النصف السفلي، فتتمدد البطاقة دائمًا عكس الحواف نحو داخل الشاشة.
     * [top] و[h]: موضع النافذة العلوي على الشاشة وارتفاعها.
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

    /** يعيد الشريحة إلى ركنها وداخل الشاشة (بعد ظهورها أول مرة أو تدوير الجهاز). */
    private fun clamp(ctx: Context, w: Win) {
        if (snapAnim?.isRunning == true || w.view.height <= 0) return
        pin(ctx, anchorRight, topOf(ctx, w), w.view.height, w.lp)
        update(ctx, w)
    }

    /**
     * البطاقة خرج طرفها من الشاشة (شاشة قصيرة أو كبر محتواها): تُزاح بقدر ذلك فقط ويبقى ركنها المثبّت.
     */
    private fun fitCard(ctx: Context, w: Win) {
        if (snapAnim?.isRunning == true || w.view.height <= 0) return
        val h = w.view.height
        val top = topOf(ctx, w)
        val t = fitY(ctx, top, h)
        if (t != top) {
            w.lp.y = if (pinnedBottom(w.lp)) bounds(ctx).height() - (t + h) else t
            update(ctx, w)
        }
    }

    /** يحفظ موضع النافذة (بموضع الشريحة المقابل لها) لتظهر فيه في المرة القادمة. */
    private fun save(ctx: Context, w: Win) {
        val chipH = chip?.view?.height?.takeIf { it > 0 } ?: dp(ctx, 52f)
        val top = if (w.isCard && pinnedBottom(w.lp)) topOf(ctx, w) + w.view.height - chipH else topOf(ctx, w)
        prefs(ctx).edit().putBoolean("overlay_right", anchorRight).putInt("overlay_y", top).apply()
    }

    /** يلصق النافذة (البطاقة أو الشريحة) بأقرب حافة يمينًا أو يسارًا بحركة قصيرة، على الارتفاع نفسه. */
    private fun snap(ctx: Context, w: Win) {
        val lp = w.lp
        unpin(ctx, w)
        val a = area(ctx)
        val right = lp.x + w.view.width / 2 >= (a.left + a.right) / 2
        val dest = if (right) a.right - inset(ctx) - w.view.width else a.left + inset(ctx)
        val y0 = lp.y
        val y1 = fitY(ctx, lp.y, w.view.height)
        snapAnim?.cancel()
        snapAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            val x0 = lp.x
            duration = 220
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                if (!alive(w)) return@addUpdateListener
                val f = it.animatedValue as Float
                lp.x = (x0 + (dest - x0) * f).roundToInt()
                lp.y = (y0 + (y1 - y0) * f).roundToInt()
                update(ctx, w)
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (cancelled || !alive(w)) return
                    pin(ctx, right, lp.y, w.view.height, lp)
                    update(ctx, w)
                    save(ctx, w)
                }
            })
            start()
        }
    }

    private fun alive(w: Win) = w === chip || w === card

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
    private fun overTarget(ctx: Context, w: Win): Boolean {
        val a = area(ctx)
        val cx = leftOf(ctx, w) + w.view.width / 2f
        val cy = topOf(ctx, w) + w.view.height / 2f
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
    ).also {
        // بلا حركة نظام عند الظهور والاختفاء
        it.windowAnimations = 0
        noMoveAnimation(it)
    }

    /** نافذة الشريحة أو البطاقة: ملتصقة بركن، بحجم محتواها. */
    private fun windowParams(from: WindowManager.LayoutParams? = null) =
        baseParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT).apply {
            flags = flags or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            if (from != null) { gravity = from.gravity; x = from.x; y = from.y }
        }

    /**
     * بعض الأنظمة (مثل هواوي) تحرّك النافذة بانزلاق خاص بها كلما تغيّر موضعها. هذا الخيار يطلب منها
     * ألا تفعل (إن لم يتوفر يُتجاهل). الفتح والطيّ لا يغيّران موضع أي نافذة أصلًا.
     */
    private fun noMoveAnimation(lp: WindowManager.LayoutParams) {
        try {
            val cls = WindowManager.LayoutParams::class.java
            val flag = try { cls.getField("PRIVATE_FLAG_NO_MOVE_ANIMATION").getInt(null) } catch (_: Throwable) { 0x40 }
            val f = cls.getField("privateFlags")
            f.setInt(lp, f.getInt(lp) or flag)
        } catch (_: Throwable) {}
    }

    /** ينفّذ [block] بعد أن تُرسم النافذة على الشاشة أول مرة (أو بعد 300ms على الأكثر). */
    private fun afterDraw(v: View, block: () -> Unit) {
        var done = false
        val run = { if (!done) { done = true; block() } }
        val l = object : ViewTreeObserver.OnDrawListener {
            override fun onDraw() {
                val self = this
                v.post {
                    v.viewTreeObserver.removeOnDrawListener(self)
                    // إطار إضافي: ما رُسم يصل إلى الشاشة
                    v.postDelayed({ run() }, 16)
                }
            }
        }
        v.viewTreeObserver.addOnDrawListener(l)
        v.invalidate()
        v.postDelayed({ run() }, 300)
    }

    // ---------- النوافذ ----------

    /** ينشئ نافذة الشريحة أو البطاقة ويضيفها. */
    private fun addWin(app: Context, lp: WindowManager.LayoutParams, isCard: Boolean, startOpen: Boolean = false, shift: Int = 0): Win? {
        val wm = wm(app)
        val o = OverlayOwner().apply { create() }
        val v = ComposeView(app)
        v.setViewTreeLifecycleOwner(o)
        v.setViewTreeSavedStateRegistryOwner(o)
        val w = Win(v, o, lp, isCard)
        v.setContent {
            MyNotesTheme {
                OverlayTimerCard(
                    asCard = isCard,
                    startOpen = startOpen,
                    chipInner = { chipInner },
                    chipShift = shift,
                    skipCollapse = { instantFold },
                    onChipSize = { chipInner = it },
                    onExpand = { openCard(app, w) },
                    onCollapsed = { closeCard(app, w) },
                    onDragStart = {
                        snapAnim?.cancel()
                        unpin(app, w)
                        showTarget(app)
                    },
                    onDrag = { d ->
                        // تتبع الإصبع وقد يخرج جزء منها من الشاشة أثناء السحب
                        lp.x += d.x.roundToInt()
                        lp.y += d.y.roundToInt()
                        update(app, w)
                        target?.let { t ->
                            val on = overTarget(app, w)
                            t.scaleX = if (on) 1.25f else 1f
                            t.scaleY = if (on) 1.25f else 1f
                        }
                    },
                    onDragEnd = { finger -> dragEnd(app, w, finger) },
                    edgeDist = { x ->
                        val a = area(app)
                        val fx = lp.x + x
                        minOf(fx - a.left, a.right - fx)
                    },
                    onOpenApp = { openApp(app) }
                )
            }
        }
        // أول ظهور أو تغيّر الحجم: تبقى داخل الشاشة
        v.addOnLayoutChangeListener { _: View, l, t, r, b, ol, ot, or_, ob ->
            if (r - l == or_ - ol && b - t == ob - ot) return@addOnLayoutChangeListener
            if (!isCard) { if (or_ - ol <= 0) v.post { if (alive(w)) clamp(app, w) } }
            else v.post {
                if (!alive(w)) return@post
                if (b - t > 0) prefs(app).edit().putInt("overlay_card_h", b - t).apply()
                fitCard(app, w)
            }
        }
        return try {
            wm.addView(v, lp)
            o.resume()
            w
        } catch (_: Throwable) {
            o.destroy()
            null
        }
    }

    private fun removeWin(ctx: Context, w: Win?) {
        w ?: return
        try { wm(ctx).removeView(w.view) } catch (_: Throwable) {}
        w.owner.destroy()
    }

    /** انتهى السحب: إخفاء فوق ✕، أو طيّ عند الحافة، أو التصاق بأقرب حافة. */
    private fun dragEnd(app: Context, w: Win, finger: Offset) {
        val drop = overTarget(app, w)
        hideTarget(app)
        if (drop) {
            dismissed = true
            hide(app)
            return
        }
        val a = area(app)
        val fx = w.lp.x + finger.x
        val near = dp(app, 36f)
        if (fx <= a.left + near || fx >= a.right - near) {
            // الإصبع لمس الحافة: الشريحة تلتصق بها عند ارتفاع الإصبع
            val right = fx >= a.right - near
            val chipH = chip?.view?.height?.takeIf { it > 0 } ?: dp(app, 52f)
            val top = w.lp.y + finger.y.roundToInt() - chipH / 2
            if (!w.isCard) {
                pin(app, right, top, w.view.height, w.lp)
                update(app, w)
                save(app, w)
            } else {
                // البطاقة: تختفي مباشرة، وتظهر الشريحة عند الحافة في نافذتها
                instantFold = true
                w.view.alpha = 0f
                AppController.pomoCollapsed = true
                val lp = windowParams()
                pin(app, right, top, chipH, lp)
                showChipAt(app, lp) { removeCard(app, w) }
            }
        } else snap(app, w)
    }

    /** تُظهر الشريحة بهذا الموضع: تُضاف من جديد إن تغيّر موضعها (الإضافة لا ينزلق فيها النظام). */
    private fun showChipAt(app: Context, lp: WindowManager.LayoutParams, then: () -> Unit) {
        val ch = chip
        if (ch != null && ch.lp.gravity == lp.gravity && ch.lp.x == lp.x && ch.lp.y == lp.y) {
            setChipVisible(app, ch, true)
            ch.view.post { then() }
            return
        }
        removeWin(app, ch)
        chip = null
        val nw = addWin(app, lp, isCard = false)
        chip = nw
        if (nw == null) { then(); return }
        afterDraw(nw.view) {
            save(app, nw)
            then()
        }
    }

    /** الشريحة المخفية تحت البطاقة لا تستقبل اللمس (موضعها لا يتغيّر). */
    private fun setChipVisible(app: Context, w: Win, visible: Boolean) {
        w.view.alpha = if (visible) 1f else 0f
        val f = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val nf = if (visible) w.lp.flags and f.inv() else w.lp.flags or f
        if (nf != w.lp.flags) { w.lp.flags = nf; update(app, w) }
    }

    private fun removeCard(app: Context, w: Win) {
        if (card === w) card = null
        removeWin(app, w)
        instantFold = false
    }

    /**
     * فتح البطاقة من الشريحة: نافذتها تُضاف في مكانها النهائي بحجمها النهائي فوق الشريحة، مثبّتة بالركن نفسه
     * (وتُزاح عموديًا إن لم تتسع الشاشة)، ثم تتمدد داخلها من الشريحة. [instant]: تظهر مفتوحة مباشرة.
     */
    private fun openCard(app: Context, from: Win?, instant: Boolean = false) {
        if (card != null) return
        val ch = chip ?: return
        if (from != null && from !== ch) return
        instantFold = false
        val lp = windowParams(ch.lp)
        val chipH = ch.view.height.takeIf { it > 0 } ?: dp(app, 52f)
        val h = prefs(app).getInt("overlay_card_h", 0).takeIf { it > 0 } ?: dp(app, 340f)
        val bottom = pinnedBottom(lp)
        val chipTop = topOf(app, ch.lp, chipH)
        val wanted = if (bottom) chipTop + chipH - h else chipTop
        val t = fitY(app, wanted, h)
        // إزاحة الشريحة عن ركن البطاقة (موجبة للأسفل)
        val shift = if (bottom) (chipTop + chipH) - (t + h) else chipTop - t
        lp.y = if (bottom) bounds(app).height() - (t + h) else t
        val w = addWin(app, lp, isCard = true, startOpen = instant, shift = shift) ?: return
        card = w
        // البطاقة رُسمت فوق الشريحة بمقاسها: تُخفى الشريحة (دون تغيير موضعها)
        afterDraw(w.view) { if (card === w && alive(ch)) setChipVisible(app, ch, false) }
    }

    /** انتهى انكماش البطاقة إلى ركنها: تظهر الشريحة مكانها وتُزال نافذة البطاقة. */
    private fun closeCard(app: Context, w: Win) {
        if (card !== w) return
        showChipAt(app, windowParams(w.lp)) { removeCard(app, w) }
    }

    // ---------- الإظهار والإخفاء ----------

    fun show(ctx: Context) {
        if (chip != null || dismissed || AppController.pomoPhase == 0 || !AppController.pomoOverlay || !canShow(ctx)) return
        val app = ctx.applicationContext
        val prefs = prefs(app)
        val a = area(app)
        val lp = windowParams().apply { y = prefs.getInt("overlay_y", a.top + dp(app, 72f)) }
        // تظهر دائمًا ملتصقة بحافة (الموضع القديم المحفوظ وسط الشاشة يُنقل إلى أقرب حافة)
        val right = if (prefs.contains("overlay_right")) prefs.getBoolean("overlay_right", true)
        else prefs.getInt("overlay_x", a.right) + dp(app, 80f) >= (a.left + a.right) / 2
        pin(app, right, lp.y, dp(app, 52f), lp)
        val w = addWin(app, lp, isCard = false) ?: return
        chip = w
        // خرج المستخدم والبطاقة مفتوحة: تظهر مفتوحة مباشرة فوق الشريحة
        if (!AppController.pomoCollapsed) openCard(app, w, instant = true)
        // تدوير الجهاز أو تغيّر حجم الشاشة
        callbacks = object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) {
                chip?.let { c -> c.view.post { if (alive(c)) clamp(app, c) } }
                card?.let { c -> c.view.post { if (alive(c)) fitCard(app, c) } }
            }
            @Deprecated("Deprecated in Java") override fun onLowMemory() {}
        }.also { app.registerComponentCallbacks(it) }
    }

    fun hide(ctx: Context) {
        snapAnim?.cancel(); snapAnim = null
        instantFold = false
        hideTarget(ctx)
        callbacks?.let { ctx.applicationContext.unregisterComponentCallbacks(it) }
        callbacks = null
        val c = card; val s = chip
        card = null; chip = null
        removeWin(ctx, c)
        removeWin(ctx, s)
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
