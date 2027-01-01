package com.hamishnotes.app

import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.geometry.Offset

import androidx.compose.animation.togetherWith

import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.layout

import androidx.compose.foundation.interaction.collectIsPressedAsState

import android.os.Build
import kotlinx.coroutines.launch
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.zIndex
import kotlin.math.abs
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : androidx.fragment.app.FragmentActivity() {
    /** نحفظ مكان كل لمسة لتخرج النافذة التي تفتحها منه. */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) TouchOrigin.record(ev.rawX, ev.rawY)
        // راحة اليد أثناء الكتابة: نقيس مساحة اللمس وعدد الأصابع لكل لمسة
        PalmGuard.observe(ev, resources.displayMetrics)
        // التعرّف على القلم ومعايرته قبل أن يصل الحدث إلى الواجهة
        PenInput.observe(ev)
        return super.dispatchTouchEvent(ev)
    }

    /** أحداث تحويم القلم فوق الشاشة. */
    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        PenInput.observe(ev)
        return super.dispatchGenericMotionEvent(ev)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppController.initialize(applicationContext)
        Premium.init(applicationContext)
        requestHighRefreshRate()
        handleOpenIntent(intent)
        AppController.askNotifications = {
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) notifPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            val light = ThemeState.light
            SideEffect { applySystemBars(light) }
            // حجم الكتابة في التطبيق (من الإعدادات)
            val d = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, d.fontScale * UiPrefs.textScale)
            ) {
                // نافذة «صورة داخل صورة» تعرض المؤقت وحده
                MyNotesTheme {
                    if (AppController.inPip) PipTimer() else MyNotesApp()
                    // «بطاقة» من ويدجت الاختصارات: نافذة بطاقة جديدة فوق آخر مستند، بمادته
                    if (AppController.widgetRequest == "card" && !AppController.inPip) {
                        val folder = AppController.library.firstOrNull { it.id == AppController.activeId }?.folder.orEmpty()
                        NewLooseCardDialog(initialFolder = folder) { AppController.widgetRequest = null }
                    }
                    if (AppController.askOverlay) OverlayPermissionDialog(
                        onOpenSettings = {
                            AppController.askOverlay = false
                            try {
                                startActivity(
                                    android.content.Intent(
                                        android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        android.net.Uri.parse("package:$packageName")
                                    )
                                )
                            } catch (_: Throwable) {}
                        },
                        onNotNow = { AppController.declineOverlay() }
                    )
                }
            }
            // أزرار نافذة المؤقت والدخول التلقائي إليها تتبع حالة المؤقت
            LaunchedEffect(AppController.pomoPhase, AppController.pomoPaused, AppController.pomoOverlay) { updatePip() }
        }
    }

    private val notifPermission = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {
        // بعد الموافقة يظهر إشعار المؤقت فورًا
        StudyTimer.sync(applicationContext)
    }

    // ---------- «صورة داخل صورة»: نافذة المؤقت الصغيرة عند الخروج من التطبيق والمؤقت يعمل ----------

    private val pipSupported by lazy {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.O)
    private fun pipParams(): android.app.PictureInPictureParams {
        val c = AppController
        fun act(icon: Int, label: String, a: String) = android.app.RemoteAction(
            android.graphics.drawable.Icon.createWithResource(this, icon), label, label, StudyTimer.actionIntent(this, a)
        )
        val actions = if (c.pomoPhase == 0) emptyList() else listOf(
            if (c.pomoPaused) act(R.drawable.ph_play, L("متابعة", "Resume"), StudyTimer.A_RESUME)
            else act(R.drawable.ph_pause, L("إيقاف مؤقت", "Pause"), StudyTimer.A_PAUSE),
            act(R.drawable.ph_redo, L("تخطٍّ", "Skip"), StudyTimer.A_SKIP),
            act(R.drawable.ph_stop, L("إنهاء", "End"), StudyTimer.A_END)
        )
        val b = android.app.PictureInPictureParams.Builder()
            .setAspectRatio(android.util.Rational(16, 10))
            .setActions(actions)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // مع إذن «الظهور فوق التطبيقات» تظهر نافذة المؤقت العادية بدل «صورة داخل صورة»
            b.setAutoEnterEnabled(c.pomoPhase != 0 && !AppController.overlayActive()).setSeamlessResizeEnabled(false)
        }
        return b.build()
    }

    private fun updatePip() {
        if (!pipSupported) return
        try { setPictureInPictureParams(pipParams()) } catch (_: Throwable) {}
        // انتهى المؤقت والنافذة الصغيرة مفتوحة: نرجع إلى التطبيق كاملًا
        if (AppController.pomoPhase == 0 && isInPictureInPictureMode) moveTaskToBack(false)
    }

    /** Android 8–11: الدخول إلى النافذة الصغيرة عند الخروج بزر الشاشة الرئيسية (12+ يدخلها تلقائيًا). */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // الخروج بـ«الرئيسية» أو «الأخيرة» (لا يُستدعى عند فتح منتقي الملفات أو البصمة): تُقفل المستندات المقفلة من جديد
        AppController.relockAll()
        if (pipSupported && Build.VERSION.SDK_INT < Build.VERSION_CODES.S && AppController.pomoPhase != 0 && !isInPictureInPictureMode && !AppController.overlayActive()) {
            try { enterPictureInPictureMode(pipParams()) } catch (_: Throwable) {}
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        AppController.inPip = isInPictureInPictureMode
    }

    /**
     * من Android 15 يُرسم التطبيق خلف شريطي النظام إلزاميًا (edge-to-edge) ولا يُقبل تلوينهما:
     * نجعلهما شفافين ونرسم لونهما بأنفسنا (systemBarColor)، مع أيقونات داكنة أو فاتحة حسب الوضع.
     */
    private fun applySystemBars(light: Boolean) {
        val transparent = android.graphics.Color.TRANSPARENT
        val style = if (light) SystemBarStyle.light(transparent, transparent) else SystemBarStyle.dark(transparent)
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }

    /**
     * يطلب أعلى معدل تحديث تدعمه الشاشة (90/120/144 هرتز) بنفس الدقة،
     * فتكون الحركة والتمرير والكتابة بالقلم أنعم على الشاشات عالية الهرتز.
     */
    private fun requestHighRefreshRate() {
        try {
            @Suppress("DEPRECATION")
            val d = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) display else windowManager.defaultDisplay) ?: return
            val cur = d.mode
            val best = d.supportedModes
                .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
                .maxByOrNull { it.refreshRate } ?: return
            val lp = window.attributes
            lp.preferredDisplayModeId = best.modeId
            lp.preferredRefreshRate = best.refreshRate
            window.attributes = lp
            // النوافذ المنبثقة (نوافذ الأدوات) تطلب المعدل نفسه
            HighRefresh.modeId = best.modeId
            HighRefresh.rate = best.refreshRate
        } catch (t: Throwable) {
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleOpenIntent(intent)
    }

    /** ملف PDF فُتح من تطبيق آخر: يُضاف إلى المكتبة (أو يُفتح إن كان موجودًا) ويظهر مباشرة. */
    private fun handleOpenIntent(i: android.content.Intent?) {
        // أداة الشاشة الرئيسية: متابعة آخر مستند
        if (i?.getBooleanExtra("open_last", false) == true) {
            i.removeExtra("open_last")
            AppController.openLast()
            return
        }
        // ويدجيز الشاشة الرئيسية
        i?.getStringExtra("w_action")?.let { a ->
            val doc = i.getStringExtra("w_doc")
            i.removeExtra("w_action")
            i.removeExtra("w_doc")
            AppController.widgetAction(a, doc)
            return
        }
        if (i?.action != android.content.Intent.ACTION_VIEW) return
        val uri = i.data ?: return
        val type = i.type
        i.data = null
        AppController.openExternal(uri, type)
    }

    /** النقر المزدوج على القلم يصل كمفتاح (حسب نوع القلم والجهاز). */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        if (event.action == KeyEvent.ACTION_DOWN || event.action == KeyEvent.ACTION_UP) {
            if (AppController.handlePenKey(event.keyCode, down, event.repeatCount)) return true
        }
        // الكيبورد الفيزيائي: إن لم تكن خانة كتابة مفتوحة فالاختصارات أولًا (كي لا تأخذ الواجهة الأسهم للتنقل)،
        // وإلا تُترك الضغطة للخانة (نسخ ولصق النص)، وما لم تستعمله يصل إلى الاختصارات بعدها
        if (down && event.device?.isVirtual == false) {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
            if (!imm.isAcceptingText && KeyShortcuts.handle(event)) return true
            if (super.dispatchKeyEvent(event)) return true
            return imm.isAcceptingText && KeyShortcuts.handle(event)
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onStart() {
        super.onStart()
        // داخل التطبيق تظهر نافذة المؤقت الداخلية
        TimerOverlay.onAppVisible(this)
    }

    override fun onResume() {
        super.onResume()
        updatePip()
        requestHighRefreshRate()
        AppController.setVisible(true)
        Premium.attach(this)
        Premium.evaluate()
    }

    override fun onPause() {
        super.onPause()
        AppController.setVisible(false)
        AppController.flushSwitch()
        PenInput.flush()
    }

    override fun onStop() {
        super.onStop()
        AppController.flush()
        // خرج المستخدم من التطبيق والمؤقت يعمل: نافذة المؤقت فوق التطبيقات الأخرى
        if (!isChangingConfigurations && !isInPictureInPictureMode && AppController.pomoPhase != 0) TimerOverlay.show(this)
    }
}

@Composable
fun MyNotesApp() {
    val c = AppController
    // المظهر «تلقائي»: يتبع مظهر الجهاز ويتغير وحده معه
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    LaunchedEffect(c.themeFollowsSystem, systemDark) {
        if (c.themeFollowsSystem) ThemeState.theme = if (systemDark) AppTheme.NAVY else AppTheme.LIGHT
    }

    // المكتبة خارج أي مجلد: سحبة الرجوع الأولى تنبّه، والثانية خلال ثانيتين تخرج من التطبيق
    var exitArmed by remember { mutableStateOf(false) }
    LaunchedEffect(exitArmed) { if (exitArmed) { kotlinx.coroutines.delay(2000); exitArmed = false } }
    BackHandler(enabled = c.activeId == null && c.libraryFolder == null && !exitArmed && c.loginSeen) {
        exitArmed = true
        c.say(MsgKind.TIP, L("اسحب مرة أخرى للخروج", "Swipe back again to exit"))
    }
    // داخل مجلد: الرجوع يصعد إلى المجلد الأب، ومن المادة إلى المكتبة
    BackHandler(enabled = c.activeId == null && c.libraryFolder != null) {
        c.libraryFolder = c.libraryFolder?.let { parentOf(it) }?.takeIf { it.isNotEmpty() }
    }
    // زر الرجوع من المستند يعيد إلى المكتبة بدل إغلاق التطبيق
    BackHandler(enabled = c.activeId != null) { c.activate(null) }
    // في وضع التركيز: الرجوع يخرج من الوضع أولًا
    BackHandler(enabled = c.focusMode) { c.exitFocus() }

    // أول فتح للتطبيق: صفحة تسجيل الدخول (يمكن تخطيها)
    if (!c.loginSeen) {
        SignInScreen()
        return
    }
    // تنبيه مرة واحدة عند تحديث سياسة الخصوصية أو الشروط
    PolicyUpdateNotice()

    Box(
        // بلا تبويبات: الساعة والبطارية على لون مكتب المستند، فلا شريط ملوّن فوق شريط الأدوات العائم
        Modifier.fillMaxSize().background(
            if (FloatBar.on && c.tabs.any { it.id == c.activeId && !it.isMap }) Palette.ReaderDesk else systemBarColor(ThemeState.light)
        ).systemBarsPadding().background(Palette.Background)
            // أي لمسة تعني أن المستخدم حاضر (لعداد القراءة)، دون التأثير على اللمس نفسه
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        c.noteInteraction()
                    }
                }
            }
    ) {
        // شريط التبويبات أقصر في المكتبة. مساحة الشاشات ثابتة تحت القصير، وللمستند هامش بالفرق:
        // فالشريط والمكتبة يتحركان معًا في الرسم وحده، ولا يُعاد قياس شيء ولا ينزاح المستند
        val strip = c.tabStrip && !(c.focusMode && c.activeId != null)
        val density = LocalDensity.current
        val stripPx = remember(density, UiPrefs.toolbarScale) { StripSize(density, UiPrefs.toolbarScale) }
        val tall = androidx.compose.animation.core.animateFloatAsState(if (c.activeId == null) 0f else 1f, TabSlide, label = "stripHeight")
        val band = if (strip) stripPx.doc - stripPx.library else 0
        Box(Modifier.fillMaxSize()) {
            if (strip) BarScale { TabBar(stripPx) { tall.value } }
            Box(Modifier.fillMaxSize().padding(top = if (strip) with(density) { stripPx.library.toDp() } else 0.dp)) {
                // الانتقال بين المكتبة والمستندات وبين التبويبات: القديم يبقى حتى يجهز الجديد (ScreenSwitch.kt)
                val active = c.tabs.firstOrNull { it.id == c.activeId }
                ScreenHost(Screen(active, active?.let { a -> c.tabs.firstOrNull { it.id == c.splitId && it.id != a.id } }), onShown = { c.shownTab = it.first?.id }) { sc ->
                    val first = sc.first
                    val second = sc.second
                    if (first == null) Box(Modifier.fillMaxSize().graphicsLayer { translationY = kotlin.math.round(band * tall.value) }.testTag("library")) { LibraryScreen() }
                    else Box(Modifier.fillMaxSize().background(Palette.ChromeRail).padding(top = with(density) { band.toDp() }).testTag("document")) {
                        if (second == null || c.focusMode) key(first.id) { ReaderScreen(first) }
                        else SplitReaders(first, second)
                    }
                }
            }
        }
        // إحصاءات الدراسة صفحة فوق المكتبة كلها
        StatsHost()
        // داخل المستند في الهاتف: فوق الشريط السفلي حتى لا يغطيها
        // لوحة التراجع تأخذ أسفل الشاشة: الرسائل تظهر فوقها
        AppMessageHost(
            Modifier.align(Alignment.BottomCenter),
            bottom = (if (c.activeId != null && isPhoneWidth() && !c.focusMode && !c.readOnly) PHONE_DOCK_SPACE else 16.dp) +
                // فوق شريط الاستماع كي لا تغطي أزراره
                (if (AudioNotes.playing?.let { it.docId == c.activeId || it.docId == c.splitId } == true) 64.dp else 0.dp) +
                (if (UndoBar.current != null) 84.dp else 0.dp) +
                // فوق شريط التحديد السفلي في المكتبة
                (if (c.activeId == null) SelectionDockState.space else 0.dp)
        )
        UndoBarHost(
            Modifier.align(Alignment.BottomCenter),
            bottom = if (c.activeId != null && isPhoneWidth() && !c.focusMode && !c.readOnly) PHONE_DOCK_SPACE
                else if (c.activeId == null && SelectionDockState.space > 0.dp) SelectionDockState.space else 24.dp
        )
    }
    TourHost()
    if (c.settingsOpen) SettingsDialog(onDismiss = { c.settingsOpen = false })
    PremiumHost()
    ImportProgressDialog()
    SubjectImportConflictDialog()
    SubjectCheckReportDialog()
    // عرض باوربوينت فُتح من تطبيق آخر: تحويله إلى PDF
    PresentationConvertDialog()
    LockDialogs()
}

/** انزلاق التبويبات إلى أماكنها. */
private val TabSlide = androidx.compose.animation.core.tween<Float>(240, easing = androidx.compose.animation.core.FastOutSlowInEasing)

/** [tall]: من ارتفاعه في المكتبة (0) إلى ارتفاعه في المستند (1)، يُقرأ وقت الرسم. */
@Composable
private fun TabBar(px: StripSize, tall: () -> Float) {
    val c = AppController
    // المستند: التبويب النشط بلون بطاقة الأدوات ويتصل بها، والشريط بلون مكتب القراءة.
    // المكتبة: لا تبويب نشط، وتبويبها نفسه مخفي وتنزلق المستندات إلى مكانه.
    val libraryActive = c.activeId == null
    val activeBg = Palette.ChromeBg
    val railBg = if (libraryActive) Palette.TabRail else Palette.ChromeRail
    // ترتيب التبويبات: ضغط مطوّل ثم سحب أفقي
    var dragId by remember { mutableStateOf<String?>(null) }
    var dragDx by remember { mutableStateOf(0f) }
    val widths = remember { mutableMapOf<String, Int>() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val slideScope = rememberCoroutineScope()
    // الهاتف: المكتبة أيقونة فقط، ويظهر تبويبان للمستندات في الشاشة (يُسحب الشريط للباقي)
    val phone = isPhoneWidth()
    // عرض تبويب المكتبة معروف حتى وهو مخفي، فتبدأ حركة البقية من مكانها الصحيح
    var libraryW by remember { mutableIntStateOf(0) }
    val libraryAlpha = androidx.compose.animation.core.animateFloatAsState(if (libraryActive) 0f else 1f, TabSlide, label = "libraryTab")
    Row(
        Modifier.zIndex(1f).fillMaxWidth()
            .drawWithContent {
                // بكسل كامل، فلا يظهر خط بينه وبين المكتبة
                val h = px.library + kotlin.math.round((px.doc - px.library) * tall())
                drawRect(railBg, size = size.copy(height = h))
                // عند الدخول إلى مستند: التبويب المفتوح متصل بشريط أدواته من أول إطار، قبل أن يكتمل الارتفاع
                clipRect(bottom = if (libraryActive) h else size.height) { this@drawWithContent.drawContent() }
            }
            .graphicsLayer { translationY = -STRIP_LIFT.toPx() * (1f - tall()) }
            .padding(start = if (phone) 6.dp else LibraryTab.X, end = TOOLBAR_EDGE + TAB_R, top = STRIP_TOP),
        verticalAlignment = Alignment.Bottom
    ) {
        // «المكتبة» ثابتة في البداية؛ تبويبات المستندات بعدها تتقاسم العرض ثم تثبت وتُسحب
        TabItem(
            title = L("المكتبة", "Library"),
            active = false,
            home = true,
            activeBg = activeBg,
            onClick = { c.activate(null) },
            onClose = null,
            iconOnly = phone && c.tabs.isNotEmpty(),
            modifier = Modifier
                .layout { m, k ->
                    val p = m.measure(k)
                    if (libraryW != p.width) libraryW = p.width
                    layout(if (libraryActive) 0 else p.width, p.height) { if (!libraryActive) p.place(0, 0) }
                }
                .graphicsLayer { alpha = libraryAlpha.value }
        )
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f)) {
        val n = c.tabs.size
        // عرض التبويب: يتقاسم المستندون الشريط (حتى 240)، ويصغر حتى 170 ثم يثبت ويُسحب الباقي
        val tabW = if (n == 0) 0.dp
            else if (phone) ((maxWidth - 36.dp - 2.dp) / 2).coerceAtLeast(96.dp)
            else ((maxWidth - 36.dp - (n * 1).dp) / n).coerceIn(170.dp, 240.dp)
        val scroll = rememberScrollState()
        val density = androidx.compose.ui.platform.LocalDensity.current
        // التبويب النشط يظهر دائمًا (عند فتحه أو التنقل إليه)
        LaunchedEffect(c.activeId, n, tabW, maxWidth) {
            val i = c.tabs.indexOfFirst { it.id == c.activeId }
            if (i < 0) return@LaunchedEffect
            // بعد قياس الشريط بعدد تبويباته الجديد، وإلا توقف التمرير قبل نهاية التبويب الأخير
            androidx.compose.runtime.withFrameNanos { }
            val edge = with(density) { TAB_R.toPx() }
            val left = edge + i * with(density) { (tabW + 1.dp).toPx() }
            val right = left + with(density) { tabW.toPx() }
            val view = with(density) { maxWidth.toPx() }
            // التبويب ومعه زاويتاه المقعّرتان داخل الشريط كاملًا
            val target = when {
                left - edge < scroll.value -> kotlin.math.floor(left - edge)
                right + edge > scroll.value + view -> kotlin.math.ceil(right + edge - view)
                else -> return@LaunchedEffect
            }
            scroll.animateScrollTo(target.toInt().coerceAtLeast(0))
        }
        val strip = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
        // هامش بقدر نصف قطر الزاوية كي لا تقصّ حاوية التمرير الزاويتين المقعّرتين خارج حدود التبويب
        Row(Modifier.onPlaced { strip[0] = it }.horizontalScroll(scroll).padding(horizontal = 18.dp), verticalAlignment = Alignment.Bottom) {
        c.tabs.forEachIndexed { i, s ->
            val prevActive = if (i == 0) libraryActive else c.activeId == c.tabs[i - 1].id
            key(s.id) {
                val dragging = dragId == s.id
                var tabMenu by remember { mutableStateOf(false) }
                // مكان التبويب في الشريط. حين يتغير (دخول المكتبة، إغلاق تبويب، ترتيب) يُرسم من مكانه القديم وينزلق إليه:
                // إزاحة في طبقة الرسم وحدها، بلا إعادة تركيب ولا قياس.
                val place = (if (libraryActive) 0 else libraryW) + i * with(density) { tabW.toPx() }
                val placeNow by androidx.compose.runtime.rememberUpdatedState(place)
                val at = remember(libraryW > 0) { androidx.compose.animation.core.Animatable(place) }
                LaunchedEffect(at, place) { if (dragging) at.snapTo(place) else at.animateTo(place, TabSlide) }
                fun drop() {
                    val from = placeNow + if (rtl) -dragDx else dragDx
                    dragId = null
                    dragDx = 0f
                    slideScope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                        at.snapTo(from)
                        at.animateTo(placeNow, TabSlide)
                    }
                    c.commitTabOrder()
                }
                Row(
                    Modifier.zIndex(if (dragging) 1f else 0f).graphicsLayer {
                        val d = if (dragging) 0f else at.value - place
                        translationX = if (rtl) -d else d
                    },
                    verticalAlignment = Alignment.Bottom
                ) {
                if (!prevActive && c.activeId != s.id) TabSeparator()
                Box {
                TabItem(
                    title = s.title,
                    active = c.activeId == s.id,
                    home = false,
                    activeBg = activeBg,
                    // نقرة على التبويب المفتوح تفتح قائمته
                    onClick = { if (c.activeId != s.id) c.activate(s.id) else if (c.tabTapOpensMenu(s.id)) tabMenu = true },
                    onClose = { c.closeTab(s.id) },
                    fixedWidth = tabW,
                    foot = { STRIP_LIFT * (1f - tall()) },
                    // ما يظهر من التبويب داخل الشريط، بإحداثياته هو. القراءة في الرسم وحده: السحب لا يعيد التركيب
                    shown = { tab, edge ->
                        scroll.value; at.value; if (dragging) dragDx
                        val view = strip[0]
                        if (view == null || !view.isAttached || !tab.isAttached) null
                        else {
                            val x = view.localPositionOf(tab, Offset.Zero).x
                            Offset(edge - x, view.size.width - edge - x)
                        }
                    },
                    modifier = Modifier
                        .onSizeChanged { widths[s.id] = it.width }
                        .graphicsLayer {
                            translationX = if (dragging) dragDx else 0f
                            val sc = if (dragging) 1.05f else 1f
                            scaleX = sc
                            scaleY = sc
                            alpha = if (dragging) 0.92f else 1f
                        }
                        .pointerInput(s.id, at) {
                            val gap = 0f
                            detectDragGesturesAfterLongPress(
                                onDragStart = { dragId = s.id; dragDx = 0f },
                                onDragEnd = { drop() },
                                onDragCancel = { drop() }
                            ) { change, amount ->
                                change.consume()
                                dragDx += amount.x
                                val idx = c.tabs.indexOfFirst { it.id == s.id }
                                val dir = if (dragDx > 0f) 1 else -1
                                val nIdx = idx + (if (rtl) -dir else dir)
                                val nw = c.tabs.getOrNull(nIdx)?.let { widths[it.id] } ?: 0
                                if (idx >= 0 && nw > 0 && abs(dragDx) > nw / 2f) {
                                    c.moveTab(idx, nIdx)
                                    dragDx -= dir * (nw + gap)
                                }
                            }
                        }
                )
                TabMenu(s.id, tabMenu) { tabMenu = false }
                }
                }
            }
        }
        }
        }
    }
}

/** قائمة التبويب المفتوح: الاسم ووقت القراءة والمادة، ثم خيارات المستند. */
@Composable
private fun TabMenu(id: String, expanded: Boolean, onDismiss: () -> Unit) {
    val c = AppController
    var renameOpen by remember { mutableStateOf(false) }
    var moveOpen by remember { mutableStateOf(false) }
    var shareOpen by remember { mutableStateOf(false) }
    var infoOpen by remember { mutableStateOf(false) }
    val entry = c.library.firstOrNull { it.id == id }
    androidx.compose.material3.DropdownMenu(
        expanded = expanded && entry != null, onDismissRequest = onDismiss,
        shape = RoundedCornerShape(16.dp), containerColor = DlgColors.card, shadowElevation = 10.dp,
        modifier = Modifier.width(290.dp).border(1.dp, DlgColors.border, RoundedCornerShape(16.dp)).padding(horizontal = 6.dp)
    ) {
        if (entry == null) return@DropdownMenu
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(entry.name, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = DlgColors.text, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                PhIcon(R.drawable.ph_timer, DlgColors.sub, 14.dp)
                Spacer(Modifier.width(5.dp))
                Text(
                    if (entry.readMs >= 60_000L) formatReading(entry.readMs) else L("أقل من دقيقة", "Under a minute"),
                    fontSize = 12.5.sp, color = DlgColors.sub
                )
                Text(" · ", fontSize = 12.5.sp, color = DlgColors.sub)
                Text(
                    if (entry.folder.isEmpty()) L("بدون موضوع", "No topic") else entry.folder.replace("/", " › "),
                    fontSize = 12.5.sp, color = DlgColors.sub, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            }
        }
        TabMenuDivider()
        TabMenuItem(L("إعادة تسمية", "Rename"), R.drawable.ph_pencil) { onDismiss(); renameOpen = true }
        TabMenuItem(L("نقل إلى مجلد…", "Move to folder…"), R.drawable.ph_folder) { onDismiss(); moveOpen = true }
        TabMenuItem(
            if (entry.favorite) L("إزالة من المفضلة", "Remove from favorites") else L("إضافة إلى المفضلة", "Add to favorites"),
            if (entry.favorite) R.drawable.ph_star_fill else R.drawable.ph_star,
            tint = if (entry.favorite) Palette.GoldDeep else DlgColors.sub
        ) { onDismiss(); c.toggleFavorite(id) }
        TabMenuItem(L("حفظ PDF", "Save as PDF"), R.drawable.ph_export) {
            onDismiss()
            if (entry.locked && id !in c.unlocked) c.say(MsgKind.ERROR, L("افتح قفل المستند أولًا", "Unlock the document first")) else shareOpen = true
        }
        TabMenuItem(L("معلومات المستند", "Document info"), R.drawable.ph_info) { onDismiss(); infoOpen = true }
        TabMenuDivider()
        TabMenuItem(L("إغلاق التبويب", "Close tab"), R.drawable.ph_close) { onDismiss(); c.closeTab(id) }
        if (c.tabs.size > 1) TabMenuItem(L("إغلاق التبويبات الأخرى", "Close other tabs"), R.drawable.ph_close) { onDismiss(); c.closeOtherTabs(id) }
    }
    if (renameOpen && entry != null) RenameDocDialog(id, entry.name) { renameOpen = false }
    if (moveOpen && entry != null) MoveToFolderDialog(listOf(entry)) { moveOpen = false }
    if (shareOpen) ShareExportDialog(id) { shareOpen = false }
    if (infoOpen && entry != null) {
        AppDialog(
            icon = R.drawable.ph_info,
            title = L("معلومات المستند", "Document info"),
            subtitle = entry.name,
            confirm = L("تم", "Done"),
            onConfirm = { infoOpen = false },
            onDismiss = { infoOpen = false },
            dismissLabel = L("إغلاق", "Close")
        ) {
            @Composable
            fun row(k: String, v: String) {
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                    Text(k, fontSize = 14.sp, color = DlgColors.sub, modifier = Modifier.weight(1f))
                    Text(v, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = DlgColors.text)
                }
            }
            row(L("عدد الصفحات", "Pages"), "${entry.pageCount}")
            row(L("وقت القراءة", "Reading time"), if (entry.readMs >= 60_000L) formatReading(entry.readMs) else L("أقل من دقيقة", "Under a minute"))
            row(L("الموضوع", "Topic"), if (entry.folder.isEmpty()) L("بدون موضوع", "No topic") else entry.folder.replace("/", " › "))
            if (entry.sizeBytes > 0L) row(L("الحجم", "Size"), android.text.format.Formatter.formatShortFileSize(androidx.compose.ui.platform.LocalContext.current, entry.sizeBytes))
            row(L("أُضيف", "Added"), java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(entry.addedAt)))
        }
    }
}

@Composable
internal fun TabMenuItem(label: String, icon: Int, tint: Color = DlgColors.sub, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PhIcon(icon, tint, 19.dp)
        Spacer(Modifier.width(14.dp))
        Text(label, fontSize = 15.sp, color = DlgColors.text, maxLines = 1)
    }
}

@Composable
internal fun TabMenuDivider() {
    Box(Modifier.padding(horizontal = 10.dp, vertical = 4.dp).fillMaxWidth().height(1.dp).background(DlgColors.border))
}

/** فاصل رفيع بين تبويبين غير نشطين. */
@Composable
private fun TabSeparator() {
    Box(Modifier.padding(bottom = 14.dp).width(1.dp).height(16.dp).background(Palette.TextSecondary.copy(alpha = 0.25f)))
}

internal val TAB_R = 18.dp

/**
 * حدود التبويب المفتوح داخل الشريط، و[k] نصف قطر زواياه.
 * إن وصل طرف الشريط (سحب التبويبات) ينتهي عند [from]..[to]، وإن لم يبقَ له مكان ينخفض حتى يختفي (null).
 */
internal class TabBody(val left: Float, val top: Float, val right: Float, val k: Float)

internal fun tabBody(w: Float, h: Float, r: Float, from: Float, to: Float): TabBody? {
    val left = from.coerceAtLeast(0f)
    val right = to.coerceAtMost(w)
    val room = ((right - left) / (2 * r)).coerceIn(0f, 1f)
    if (room <= 0f) return null
    val top = h * (1f - room)
    return TabBody(left, top, right, minOf(r, (right - left) / 2, (h - top) / 2))
}

/** شكله قطعة واحدة: زاويتان علويتان مستديرتان وزاويتان مقعّرتان تنسابان في الشريط تحته. */
private fun TabBody.into(path: androidx.compose.ui.graphics.Path, h: Float) {
    fun arc(l: Float, t: Float, start: Float, sweep: Float) =
        path.arcTo(androidx.compose.ui.geometry.Rect(l, t, l + 2 * k, t + 2 * k), start, sweep, false)
    path.moveTo(left - k, h)
    arc(left - 2 * k, h - 2 * k, 90f, -90f)
    arc(left, top, 180f, 90f)
    arc(right - 2 * k, top, 270f, 90f)
    arc(right, h - 2 * k, 180f, -90f)
    path.close()
}

/**
 * تبويب كتبويبات المستندات: غير النشط نص فقط بلا خلفية، والنشط بلون ما تحته
 * بزوايا علوية مستديرة وزاويتين مقعّرتين أسفله فينساب في البطاقة التي تحته بلا زوايا حادة.
 */
@Composable
private fun TabItem(
    title: String,
    active: Boolean,
    home: Boolean,
    activeBg: Color,
    onClick: () -> Unit,
    onClose: (() -> Unit)?,
    fixedWidth: androidx.compose.ui.unit.Dp? = null,
    iconOnly: Boolean = false,
    shown: ((androidx.compose.ui.layout.LayoutCoordinates, Float) -> Offset?)? = null,
    /** ما بين أسفل التبويب وشريط الأدوات أثناء الحركة: يمتد إليه شكله. */
    foot: () -> androidx.compose.ui.unit.Dp = { 0.dp },
    modifier: Modifier = Modifier
) {
    val r = TAB_R
    val path = remember { androidx.compose.ui.graphics.Path() }
    val self = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    // أثر النقر: إضاءة ناعمة داخل شكل التبويب تتلاشى (بدل التموّج المستطيل الحاد)
    val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val glow by androidx.compose.animation.core.animateFloatAsState(
        if (pressed) 1f else 0f, androidx.compose.animation.core.tween(if (pressed) 90 else 220), label = "tabPress"
    )
    val shape = RoundedCornerShape(topStart = r, topEnd = r)
    val bg = if (active) activeBg else Color.Transparent
    // لون النص حسب خلفية التبويب (داكنة أو فاتحة)
    val under = if (active) activeBg else (if (AppController.activeId == null) Palette.TabRail else Palette.ChromeRail)
    val darkBg = under.luminance() < 0.4f
    val fg = if (darkBg) Color(0xFFEDE6D4) else Palette.NavyText
    val fgMuted = if (darkBg) Color(0xFFB4BFD0) else Palette.TextSecondary
    Column(if (fixedWidth != null) modifier.width(fixedWidth) else modifier.width(IntrinsicSize.Max)) {
        Row(
            Modifier.height(BAR_H).testTag(if (home) "libraryTab" else "docTab")
                .onPlaced { self[0] = it }
                .then(
                    if (!active) Modifier.clip(shape)
                    else Modifier.drawWithContent {
                        val edge = r.toPx()
                        val h = size.height + foot().toPx()
                        val span = self[0]?.let { shown?.invoke(it, edge) }
                        val body = tabBody(size.width, h, edge, span?.x ?: 0f, span?.y ?: size.width) ?: return@drawWithContent
                        path.rewind()
                        body.into(path, h)
                        drawPath(path, bg)
                        clipPath(path) { this@drawWithContent.drawContent() }
                    }
                )
                .drawBehind {
                    if (glow > 0f) {
                        val inset = 3.dp.toPx()
                        drawRoundRect(
                            fg.copy(alpha = 0.10f * glow),
                            topLeft = Offset(inset, inset),
                            size = androidx.compose.ui.geometry.Size(size.width - inset * 2, size.height - inset * 2),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(10.dp.toPx())
                        )
                    }
                }
                .clickable(interactionSource = press, indication = null, onClick = onClick)
                .padding(start = 14.dp, end = if (iconOnly) 14.dp else if (onClose == null) 16.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (home) {
                PhIcon(
                    if (active) R.drawable.ph_books_fill else R.drawable.ph_books,
                    if (active) Palette.Gold else fgMuted, 18.dp, if (iconOnly) title else null
                )
                if (!iconOnly) Spacer(Modifier.width(7.dp))
            } else if (active) {
                // نقطة ذهبية تميّز المستند المفتوح حاليًا
                Box(Modifier.size(6.dp).clip(CircleShape).background(Palette.Gold))
                Spacer(Modifier.width(8.dp))
            }
            if (!iconOnly) Text(
                title,
                fontSize = 14.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                color = if (active) fg else fgMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (fixedWidth != null) Modifier.weight(1f) else Modifier.widthIn(max = 200.dp)
            )
            if (onClose != null) {
                Spacer(Modifier.width(2.dp))
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(30.dp).clip(CircleShape)
                ) {
                    PhIcon(R.drawable.ph_close, fgMuted, 15.dp, L("إغلاق التبويب", "Close tab"))
                }
            }
        }
    }
}

/** لون شريطي النظام (يُرسم خلفهما): بلون شريط التبويبات، كحلي أو رمادي فاتح. */
fun systemBarColor(light: Boolean): Color = if (light) ThemeState.scheme.drawer else ThemeState.scheme.rail


/** نافذة إضافة ملف: الاسم والنسبة والمرحلة وزر الإلغاء؛ التطبيق يبقى يستجيب أثناءها. */
@Composable
private fun ImportProgressDialog() {
    val c = AppController
    val p = c.importProgress ?: return
    androidx.compose.ui.window.Dialog(
        onDismissRequest = {},
        properties = androidx.compose.ui.window.DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)
    ) {
        val frac by androidx.compose.animation.core.animateFloatAsState(p.fraction, label = "importFrac")
        Column(
            Modifier.width(360.dp).clip(RoundedCornerShape(22.dp)).background(Palette.Surface).padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            androidx.compose.material3.CircularProgressIndicator(Modifier.size(40.dp), color = Palette.NavyText, strokeWidth = 3.5.dp)
            Spacer(Modifier.height(12.dp))
            Text(
                p.title ?: if (p.count > 1) L("جارٍ إضافة الملفات (${p.index + 1} من ${p.count})…", "Adding files ({1} of {2})…", p.index + 1, p.count)
                else L("جارٍ إضافة الملف…", "Adding the file…"),
                fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Palette.TextPrimary
            )
            Spacer(Modifier.height(4.dp))
            Text(p.name, fontSize = 13.sp, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(14.dp))
            androidx.compose.material3.LinearProgressIndicator(
                progress = { frac },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                color = Palette.NavyText, trackColor = Palette.NavySoft
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth()) {
                Text("${(frac * 100).toInt()}%", fontSize = 12.5.sp, color = Palette.TextSecondary)
                Spacer(Modifier.weight(1f))
                Text(p.phase, fontSize = 12.5.sp, color = Palette.TextSecondary)
            }
            Spacer(Modifier.height(10.dp))
            androidx.compose.material3.TextButton(onClick = { c.importCancel = true }) {
                Text(L("إلغاء", "Cancel"), color = Palette.Danger, fontSize = 14.sp)
            }
        }
    }
}
