package com.hamishnotes.app

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.DpSize
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionSendBroadcast
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.Row
import androidx.glance.layout.RowScope
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import androidx.glance.color.ColorProvider as DayNight

// ======================================================================
// ألوان الويدجيز (فاتح / داكن حسب النظام) — مطابقة للتصاميم
// ======================================================================

private object WC {
    val text = DayNight(Color(0xFF141821), Color(0xFFF2F4F8))
    val sub = DayNight(Color(0xFF5B6472), Color(0xFF9AA3B2))
    val track = DayNight(Color(0xFFE3E8F0), Color(0xFF262A33))
    val divider = DayNight(Color(0xFFDCE3EE), Color(0xFF23262D))
    val blue = DayNight(Color(0xFF1265DB), Color(0xFF8DB8FF))
    val blueBar = DayNight(Color(0xFF1265DB), Color(0xFF4D8EF0))
    val blueBg = DayNight(Color(0xFFE3EDFB), Color(0xFF16284A))
    val fire = DayNight(Color(0xFFE8730C), Color(0xFFF08A3C))
    val fireBg = DayNight(Color(0xFFFDEBD9), Color(0xFF2E2018))
    val red = DayNight(Color(0xFFC62828), Color(0xFFE86A5E))
    val redBg = DayNight(Color(0xFFFBE3E3), Color(0xFF3A1E1E))
    val green = DayNight(Color(0xFF1E8A55), Color(0xFF3FB97A))
    val greenBg = DayNight(Color(0xFFDDF3E7), Color(0xFF17301F))
    val purple = DayNight(Color(0xFF6D3FD6), Color(0xFF9B7BF2))
    val purpleBg = DayNight(Color(0xFFECE5FB), Color(0xFF241F3A))
    val amber = DayNight(Color(0xFFB07A00), Color(0xFFE8B84A))
    val amberBg = DayNight(Color(0xFFFBF0D6), Color(0xFF33291A))
    val qa = DayNight(Color(0xFFEEF3FC), Color(0xFF142B52))
    val btn = DayNight(Color(0xFF141821), Color(0xFFF2F4F8))
    val btnText = DayNight(Color(0xFFFFFFFF), Color(0xFF121418))
    val white = ColorProvider(Color.White)
    val white85 = ColorProvider(Color(0xD9FFFFFF))
    val whiteChip = ColorProvider(Color(0x29FFFFFF))
    val heroBlue = ColorProvider(Color(0xFF0F4FC2))
    val flameOnHero = ColorProvider(Color(0xFFFFB067))
    /** ألوان المواد في «المواد هذا الشهر». */
    val subjects = listOf(Color(0xFF4D8EF0), Color(0xFF3FB97A), Color(0xFF9B7BF2), Color(0xFFE86A5E))
}

// ======================================================================
// الاتجاه: العربية من اليمين. الويدجت يأخذ اتجاه لغة النظام، فإن اختلفت عن لغة التطبيق تُعكس الصفوف.
// ======================================================================

private class Dir(val rtl: Boolean, val flip: Boolean) {
    /** محاذاة «البداية» المنطقية (يمين العربية). */
    fun h(a: Alignment.Horizontal): Alignment.Horizontal = when {
        !flip -> a
        a == Alignment.Start -> Alignment.End
        a == Alignment.End -> Alignment.Start
        else -> a
    }
    val text get() = if (rtl) TextAlign.Right else TextAlign.Left
}

private val LocalDir = compositionLocalOf { Dir(true, false) }

@Composable
private fun Directed(ctx: Context, content: @Composable () -> Unit) {
    val rtl = !I18n.english
    val sysRtl = ctx.resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL
    CompositionLocalProvider(LocalDir provides Dir(rtl, rtl != sysRtl)) { content() }
}

/** صف بترتيب منطقي (الأول في البداية) أيًّا كان اتجاه النظام. */
@Composable
private fun DRow(
    modifier: GlanceModifier = GlanceModifier,
    horizontal: Alignment.Horizontal = Alignment.Start,
    vertical: Alignment.Vertical = Alignment.CenterVertically,
    items: List<@Composable RowScope.() -> Unit>
) {
    val d = LocalDir.current
    Row(modifier, horizontalAlignment = d.h(horizontal), verticalAlignment = vertical) {
        (if (d.flip) items.asReversed() else items).forEach { it() }
    }
}

@Composable
private fun T(
    text: String, size: Int, color: ColorProvider, bold: Boolean = false,
    modifier: GlanceModifier = GlanceModifier, align: TextAlign? = null, lines: Int = 1
) {
    Text(
        text, modifier,
        style = TextStyle(color = color, fontSize = size.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, textAlign = align ?: LocalDir.current.text),
        maxLines = lines
    )
}

/** بطاقة الويدجت: خلفية مستديرة (بيضاء أو شبه سوداء، أو زرقاء متدرجة للهدف اليومي). */
@Composable
private fun WCard(hero: Boolean = false, pad: Int = 14, onClick: Action? = null, content: @Composable ColumnScope.() -> Unit) {
    var m = GlanceModifier.fillMaxSize()
        .background(ImageProvider(if (hero) R.drawable.wg_hero else R.drawable.wg_card))
        .cornerRadius(24.dp)
        .padding(pad.dp)
    if (onClick != null) m = m.clickable(onClick)
    Column(m, horizontalAlignment = LocalDir.current.h(Alignment.Start)) { content() }
}

/**
 * خلفية ملوّنة بزوايا مستديرة. cornerRadius لا يعمل قبل أندرويد 12، فتُرسم هناك بصورة شكل مستدير ملوّن.
 */
private fun GlanceModifier.rounded(color: ColorProvider, radius: Number): GlanceModifier {
    val r = radius.toFloat()
    if (android.os.Build.VERSION.SDK_INT >= 31) return background(color).cornerRadius(r.dp)
    // الأبيض الشفاف (على بطاقة الهدف): صورة بشفافيتها، لأن التلوين يجعله أبيض صلبًا
    if (color === WC.whiteChip) return background(ImageProvider(when {
        r <= 12f -> R.drawable.wg_glass_r10
        r <= 17f -> R.drawable.wg_glass_r14
        else -> R.drawable.wg_glass_r20
    }))
    val res = when {
        r <= 5f -> R.drawable.wg_r4
        r <= 8f -> R.drawable.wg_r6
        r <= 12f -> R.drawable.wg_r10
        r <= 17f -> R.drawable.wg_r14
        else -> R.drawable.wg_r20
    }
    return background(ImageProvider(res), colorFilter = ColorFilter.tint(color))
}

@Composable
private fun Badge(icon: Int, tint: ColorProvider, bg: ColorProvider, size: Int = 34, iconSize: Int = 18, drop: Int = 0) {
    if (drop > 0) { Box(GlanceModifier.padding(top = drop.dp)) { Badge(icon, tint, bg, size, iconSize) }; return }
    Box(
        GlanceModifier.size(size.dp).rounded(bg, size * 0.32f),
        contentAlignment = Alignment.Center
    ) {
        Image(ImageProvider(icon), null, GlanceModifier.size(iconSize.dp), colorFilter = ColorFilter.tint(tint))
    }
}

@Composable
private fun Icon(icon: Int, tint: ColorProvider, size: Int) =
    Image(ImageProvider(icon), null, GlanceModifier.size(size.dp), colorFilter = ColorFilter.tint(tint))

@Composable
private fun Gap(w: Int = 0, h: Int = 0) = Spacer(GlanceModifier.width(w.dp).height(h.dp))

@Composable
private fun Bar(frac: Float, color: ColorProvider, h: Int = 4, modifier: GlanceModifier = GlanceModifier.fillMaxWidth()) {
    // شريط التقدّم يبدأ من «البداية» (يمين العربية). النظام يعكسه وحده حسب لغته، فيُعكس هنا فقط إن اختلفت لغة التطبيق
    val d = LocalDir.current
    LinearProgressIndicator(
        progress = if (d.flip) 1f - frac.coerceIn(0f, 1f) else frac.coerceIn(0f, 1f),
        modifier = modifier.height(h.dp).cornerRadius((h / 2f).dp),
        color = if (d.flip) WC.track else color,
        backgroundColor = if (d.flip) color else WC.track
    )
}

/** حلقة تقدّم مع محتوى في وسطها. */
@Composable
private fun Ring(sizeDp: Int, strokeDp: Float, frac: Float, color: Int, track: Int, center: @Composable ColumnScope.() -> Unit) {
    val ctx = LocalContext.current
    Box(GlanceModifier.size(sizeDp.dp), contentAlignment = Alignment.Center) {
        Image(ImageProvider(WidgetData.ring(ctx, sizeDp, strokeDp, frac, color, track)), null, GlanceModifier.size(sizeDp.dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) { center() }
    }
}

/**
 * مقاس الويدجت: عدد الصفوف (1 إلى 3) وهل هي عريضة (أربع خانات)، وحجمها الحقيقي على الشاشة بوحدة dp.
 */
internal class Geo(val rows: Int, val wide: Boolean, val w: Float, val h: Float) {
    /** المساحة الداخلية بعد هامش البطاقة. */
    fun iw(pad: Int = 14) = w - 2 * pad
    fun ih(pad: Int = 14) = h - 2 * pad
}

/**
 * مقاسات الويدجيز. أجهزة هواوي وهونر تعطي التطبيق مقاس الويدجت أصغر من حجمها الحقيقي (نحو 0.655 منه)،
 * فتُعلن لها مقاسات مضبوطة على ما تعطيه، ويُرسم كل تصميم بحجمه الحقيقي على شاشتها.
 * باقي الأجهزة تعطي الحجم الحقيقي، فتُرسم الويدجت بحجمها كما هو.
 */
internal object WSize {
    /** للتجربة فقط: محاكاة جهاز هواوي أو غيره. */
    @Volatile var huaweiOverride: Boolean? = null

    private val isHuawei: Boolean by lazy {
        listOf(android.os.Build.MANUFACTURER, android.os.Build.BRAND).any {
            val s = it.orEmpty().trim().lowercase()
            s == "huawei" || s == "honor"
        }
    }
    val huawei: Boolean get() = huaweiOverride ?: isHuawei

    /** ما يعطيه هواوي تقريبًا (مع هامش صغير): خانتان، ثلاث، أربع / صف، صفّان، ثلاثة صفوف. */
    val HW_W = floatArrayOf(78f, 120f, 160f)
    val HW_H = floatArrayOf(54f, 116f, 178f)
    /** الحجم الحقيقي المقابل على الشاشة. */
    private val REAL_W = floatArrayOf(125f, 190f, 255f)
    private val REAL_H = floatArrayOf(89f, 186f, 280f)

    private val responsive = SizeMode.Responsive(HW_W.flatMap { w -> HW_H.map { h -> DpSize(w.dp, h.dp) } }.toSet())
    val mode: SizeMode get() = if (huawei) responsive else SizeMode.Exact

    fun geo(w: Float, h: Float): Geo = if (huawei) {
        val wi = HW_W.indexOfLast { w >= it - 0.5f }.coerceAtLeast(0)
        val hi = HW_H.indexOfLast { h >= it - 0.5f }.coerceAtLeast(0)
        Geo(hi + 1, wi == 2, REAL_W[wi], REAL_H[hi])
    } else Geo(if (h >= 220f) 3 else if (h >= 110f) 2 else 1, w >= 240f, w, h)
}

@Composable
private fun geo(): Geo {
    val s = LocalSize.current
    return WSize.geo(s.width.value, s.height.value)
}

// ======================================================================
// فتح التطبيق من الويدجيز
// ======================================================================

private fun open(ctx: Context, action: String, doc: String? = null): Action =
    actionStartActivity(
        Intent(ctx, StartActivity::class.java)
            .setAction("com.hamishnotes.app.WIDGET.$action.${doc ?: ""}")
            .putExtra("w_action", action)
            .apply { if (doc != null) putExtra("w_doc", doc) }
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )

private fun timerAction(ctx: Context, a: String): Action =
    actionSendBroadcast(Intent(ctx, TimerActionReceiver::class.java).setAction(a))

/**
 * أساس كل الويدجيز: يضبط اللغة ويقرأ البيانات خارج الخيط الرئيسي ثم يرسم.
 * جلسة الويدجت تبقى مفتوحة مدة بعد رسمها، والتحديث أثناءها يعيد الرسم فقط؛ لذلك يرفع كل تحديث
 * رقمًا في حالة الويدجت ([Widgets.VER])، فتعيد قراءة البيانات كلما تغيّر.
 */
abstract class BaseWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode get() = WSize.mode

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        WidgetData.applyLang(context)
        val first = withContext(Dispatchers.IO) { load(context) }
        provideContent {
            val ver = (androidx.glance.LocalState.current as? androidx.datastore.preferences.core.Preferences)?.get(Widgets.VER) ?: 0L
            var data by remember { mutableStateOf(first) }
            var seen by remember { mutableStateOf(ver) }
            LaunchedEffect(ver) {
                if (ver != seen) {
                    seen = ver
                    data = withContext(Dispatchers.IO) {
                        WidgetData.applyLang(context)
                        load(context)
                    }
                }
            }
            Directed(context) { Draw(context, data) }
        }
    }

    abstract fun load(ctx: Context): Any?

    @Composable
    abstract fun Draw(ctx: Context, data: Any?)
}

// ======================================================================
// 1. الهدف اليومي (يحل محل الويدجت القديمة: StudyWidget)
// ======================================================================

private class GoalData(
    val today: Long, val goal: Long, val streak: Int, val last: DocEntry?,
    val week: Long, val due: Int, val exam: WidgetData.Exam?, val days: List<Pair<String, Int>>
)

class GoalWidget : BaseWidget() {
    override fun load(ctx: Context): Any {
        val st = WidgetData.stats(ctx)
        val lib = WidgetData.library(ctx)
        val today = LocalDate.now()
        val ws = WidgetData.weekStart(today)
        val days = (0..6).map {
            val d = ws.plusDays(it.toLong())
            WidgetData.dayName(d) to when {
                d == today -> 2
                !d.isAfter(today) && WidgetData.dayMs(st, d) >= 60_000L -> 1
                else -> 0
            }
        }
        val due = try { WidgetData.due(ctx).size } catch (t: Throwable) { 0 }
        return GoalData(
            WidgetData.dayMs(st, today), WidgetData.goalMs(ctx), WidgetData.streak(st), WidgetData.lastDoc(lib),
            WidgetData.weekMs(st), due, WidgetData.nearestExam(ctx), days
        )
    }

    @Composable
    override fun Draw(ctx: Context, data: Any?) {
        val g = data as GoalData
        val geo = geo()
        val frac = (g.today.toFloat() / g.goal).coerceIn(0f, 1f)
        val left = (g.goal - g.today).coerceAtLeast(0L)
        val title = if (left > 0) L("باقي ${WidgetData.short(left)}", "{1} left", WidgetData.short(left))
        else L("أتممت الهدف", "Goal done")
        val ringCenter: @Composable ColumnScope.() -> Unit = {
            T(WidgetData.short(g.today), 18, WC.white, true, align = TextAlign.Center)
            T(L("من ", "of ") + WidgetData.short(g.goal), 11, WC.white85, align = TextAlign.Center)
        }
        val pct: @Composable ColumnScope.() -> Unit = { T("${(frac * 100).toInt()}%", 13, WC.white, true, align = TextAlign.Center) }
        val streakLine = L("${g.streak} ${WidgetData.daysWord(g.streak.toLong())} متتالية", "{1}-day streak", g.streak)
        val streakShort = "${g.streak} ${WidgetData.daysWord(g.streak.toLong())}"
        val flame: @Composable () -> Unit = { Icon(R.drawable.wg_flame, WC.flameOnHero, 12) }

        // صف واحد: الحلقة، ثم «1h 49m of 1h today» والسلسلة (العريضة)، أو الرقم والسلسلة (الضيقة)
        if (geo.rows == 1) {
            WCard(hero = true, pad = 12, onClick = open(ctx, "last")) {
                val roomy = geo.iw(12) >= 200
                val rs = if (roomy) geo.ih(12).toInt().coerceIn(40, 64) else 44
                DRow(GlanceModifier.fillMaxSize(), items = listOf(
                    { Ring(rs, if (rs >= 56) 7f else 5f, frac, 0xFFFFFFFF.toInt(), 0x40FFFFFF) { T("${(frac * 100).toInt()}%", if (rs >= 56) 13 else 11, WC.white, true, align = TextAlign.Center) } },
                    { Gap(w = if (roomy) 12 else 8) },
                    {
                        Column(GlanceModifier.defaultWeight(), horizontalAlignment = LocalDir.current.h(Alignment.Start)) {
                            if (geo.iw(12) - rs >= 150) {
                                T(L("${WidgetData.short(g.today)} من ${WidgetData.short(g.goal)} اليوم", "{1} of {2} today", WidgetData.short(g.today), WidgetData.short(g.goal)), 16, WC.white, true, GlanceModifier.fillMaxWidth())
                                Gap(h = 2)
                                DRow(items = listOf({ flame() }, { Gap(w = 4) }, { T(streakLine, 12, WC.white85) }))
                            } else {
                                T(WidgetData.short(g.today), 13, WC.white, true, GlanceModifier.fillMaxWidth())
                                DRow(items = listOf({ flame() }, { Gap(w = 3) }, { T(streakShort, 11, WC.white85) }))
                            }
                        }
                    }
                ))
            }
            return
        }

        // ضيقة (خانتان أو ثلاث): الحلقة في الوسط وتحتها السلسلة
        if (!geo.wide) {
            WCard(hero = true, onClick = open(ctx, "last")) {
                val rs = minOf(geo.iw(), geo.ih() - 30f).toInt().coerceIn(56, 130)
                Column(GlanceModifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
                    if (rs >= 84) Ring(rs, if (rs >= 110) 10f else 9f, frac, 0xFFFFFFFF.toInt(), 0x40FFFFFF, ringCenter)
                    else Ring(rs, 7f, frac, 0xFFFFFFFF.toInt(), 0x40FFFFFF, pct)
                    Gap(h = 8)
                    DRow(items = listOf({ flame() }, { Gap(w = 4) }, { T(streakShort, 12, WC.white) }))
                }
            }
            return
        }

        // عريضة: صفّان = العنوان والسلسلة وزر الملف والحلقة، وتحتها الأرقام الثلاثة؛ ثلاثة صفوف = ومعها الاسم وأيام الأسبوع
        val big = geo.rows >= 3
        val ih = geo.ih()
        val mini = big || ih >= 140f
        WCard(hero = true) {
            val rs = when {
                big -> 108
                mini -> minOf(92f, ih - 56f).toInt().coerceAtLeast(64)
                else -> minOf(92f, ih).toInt().coerceAtLeast(56)
            }
            if (big) T("Special notebook", 12, WC.white85, true, GlanceModifier.fillMaxWidth())
            DRow(GlanceModifier.fillMaxWidth(), items = listOf(
                {
                    Column(GlanceModifier.defaultWeight(), horizontalAlignment = LocalDir.current.h(Alignment.Start)) {
                        T(title, 18, WC.white, true, GlanceModifier.fillMaxWidth())
                        Gap(h = 5)
                        Box(GlanceModifier.rounded(WC.whiteChip, 20).padding(horizontal = 10.dp, vertical = 3.dp)) {
                            DRow(items = listOf({ flame() }, { Gap(w = 5) }, { T(streakLine, 12, WC.white) }))
                        }
                        Gap(h = 8)
                        val last = g.last
                        Box(
                            GlanceModifier.fillMaxWidth().rounded(WC.white, 20).padding(vertical = 6.dp, horizontal = 12.dp)
                                .clickable(if (last != null) open(ctx, "doc", last.id) else open(ctx, "home")),
                            contentAlignment = Alignment.Center
                        ) {
                            DRow(items = listOf(
                                { Icon(R.drawable.ph_play, WC.heroBlue, 12) }, { Gap(w = 6) },
                                { T(last?.name ?: L("افتح المكتبة", "Open library"), 13, WC.heroBlue, true) }
                            ))
                        }
                    }
                },
                { Gap(w = 12) },
                { Ring(rs, 9f, frac, 0xFFFFFFFF.toInt(), 0x40FFFFFF, if (rs >= 84) ringCenter else pct) }
            ))
            if (mini) {
                Spacer(GlanceModifier.defaultWeight())
                DRow(GlanceModifier.fillMaxWidth(), items = listOf(
                    { Mini(WidgetData.short(g.week), L("هذا الأسبوع", "This week"), GlanceModifier.defaultWeight()) }, { Gap(w = 6) },
                    { Mini("${g.due}", L("بطاقة مستحقة", "Cards due"), GlanceModifier.defaultWeight()) }, { Gap(w = 6) },
                    {
                        val e = g.exam
                        Mini(if (e != null) "${e.daysLeft} ${WidgetData.daysWord(e.daysLeft)}" else "—",
                            if (e != null) L("امتحان ${e.subject}", "{1} exam", e.subject) else L("لا امتحانات", "No exams"), GlanceModifier.defaultWeight())
                    }
                ))
            }
            if (big) {
                Spacer(GlanceModifier.defaultWeight())
                val ctxDots = LocalContext.current
                DRow(GlanceModifier.fillMaxWidth(), horizontal = Alignment.CenterHorizontally, items = g.days.map { (name, st) ->
                    val item: @Composable RowScope.() -> Unit = {
                        Column(GlanceModifier.defaultWeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                            Image(ImageProvider(WidgetData.dayDot(ctxDots, st)), null, GlanceModifier.size(22.dp))
                            Gap(h = 2)
                            T(name, 10, WC.white85, align = TextAlign.Center)
                        }
                    }
                    item
                })
            }
        }
    }

    @Composable
    private fun Mini(big: String, label: String, modifier: GlanceModifier) {
        Column(modifier.rounded(WC.whiteChip, 12).padding(horizontal = 8.dp, vertical = 6.dp), horizontalAlignment = LocalDir.current.h(Alignment.Start)) {
            T(big, 15, WC.white, true, GlanceModifier.fillMaxWidth())
            T(label, 10, WC.white85, modifier = GlanceModifier.fillMaxWidth())
        }
    }
}

/** الاسم القديم للمستقبِل: الويدجت المثبتة سابقًا على الشاشة تتحول تلقائيًا إلى «الهدف اليومي». */
class StudyWidget : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = GoalWidget()
}

// ======================================================================
// 2. المؤقت
// ======================================================================

class TimerWidget : BaseWidget() {
    override fun load(ctx: Context): Any = WidgetData.timer(ctx)

    @Composable
    override fun Draw(ctx: Context, data: Any?) {
        val t = data as WidgetData.Timer
        val geo = geo()
        if (t.phase == 0) {
            // لا مؤقت يعمل: زر لبدء جلسة
            WCard(onClick = open(ctx, "timer"), pad = if (geo.rows == 1) 12 else 14) {
                Column(GlanceModifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
                    if (geo.rows == 1) {
                        val narrow = geo.iw(12) < 180
                        DRow(GlanceModifier.fillMaxWidth(), horizontal = Alignment.CenterHorizontally, items = listOf(
                            { Badge(if (narrow) R.drawable.ph_play else R.drawable.ph_timer, WC.blue, WC.blueBg, if (narrow) 32 else 34, if (narrow) 14 else 17, drop = if (narrow) 0 else 3) }, { Gap(w = if (narrow) 8 else 10) },
                            {
                                if (narrow) T(L("ابدأ الدراسة", "Start studying"), 13, WC.text, true, GlanceModifier.defaultWeight(), lines = 2)
                                else Column(GlanceModifier.defaultWeight(), horizontalAlignment = LocalDir.current.h(Alignment.Start)) {
                                    T(L("ابدأ جلسة دراسة", "Start a study session"), 17, WC.text, true, GlanceModifier.fillMaxWidth())
                                    T(L("مؤقت التركيز", "Focus timer"), 13, WC.sub, modifier = GlanceModifier.fillMaxWidth())
                                }
                            }
                        ))
                    } else {
                        val b = if (geo.ih() >= 120) 56 else 44
                        Badge(R.drawable.ph_play, WC.blue, WC.blueBg, b, b * 3 / 7)
                        Gap(h = 10)
                        T(L("ابدأ جلسة دراسة", "Start a study session"), 15, WC.text, true, align = TextAlign.Center, lines = 2)
                        T(L("مؤقت التركيز", "Focus timer"), 12, WC.sub, align = TextAlign.Center)
                    }
                }
            }
            return
        }
        val brk = t.phase == 2
        val accent = if (brk) WC.green else WC.blue
        val ringColor = if (brk) 0xFF3FB97A.toInt() else 0xFF4D8EF0.toInt()
        val label = if (brk) L("استراحة", "Break") else L("دراسة · ${(t.session - 1) % 4 + 1}/4", "Study · {1}/4", (t.session - 1) % 4 + 1)
        @Composable
        fun Clock(big: Boolean) {
            if (t.paused) T(WidgetData.clock(t.leftMs), if (big) 27 else 22, WC.text, true, align = TextAlign.Center)
            else {
                val rv = RemoteViews(ctx.packageName, if (big) R.layout.wg_chrono_lg else R.layout.wg_chrono_md)
                rv.setChronometer(R.id.wg_chrono, SystemClock.elapsedRealtime() + t.left, null, true)
                rv.setChronometerCountDown(R.id.wg_chrono, true)
                AndroidRemoteViews(rv)
            }
        }
        @Composable
        fun RoundBtn(icon: Int, action: Action, s: Int = 40) {
            Box(
                GlanceModifier.size(s.dp).rounded(if (brk) WC.greenBg else WC.blueBg, s / 2).clickable(action),
                contentAlignment = Alignment.Center
            ) { Icon(icon, accent, 16) }
        }
        val pauseBtn: @Composable () -> Unit = { RoundBtn(if (t.paused) R.drawable.ph_play else R.drawable.ph_pause, timerAction(ctx, if (t.paused) StudyTimer.A_RESUME else StudyTimer.A_PAUSE)) }
        val stopBtn: @Composable () -> Unit = { RoundBtn(R.drawable.ph_stop, timerAction(ctx, StudyTimer.A_END)) }
        when {
            geo.rows == 1 -> WCard(pad = 12, onClick = open(ctx, "home")) {
                // الضيقة: الوقت وزر الإيقاف فقط
                val roomy = geo.iw(12) >= 190
                DRow(GlanceModifier.fillMaxSize(), items = listOf(
                    {
                        if (roomy) {
                            if (brk) Badge(R.drawable.ph_timer, WC.green, WC.greenBg, 42)
                            else Ring(geo.ih(12).toInt().coerceIn(40, 56), 5f, t.frac, ringColor, 0x335B6472) {}
                        }
                    },
                    { if (roomy) Gap(w = 10) },
                    {
                        Column(GlanceModifier.defaultWeight(), horizontalAlignment = LocalDir.current.h(Alignment.Start)) {
                            Clock(false)
                            T(label, 11, accent, true, GlanceModifier.fillMaxWidth())
                        }
                    },
                    { if (roomy) { stopBtn(); Gap(w = 8) } },
                    { pauseBtn() }
                ))
            }
            !geo.wide -> WCard(onClick = open(ctx, "home")) {
                val rs = minOf(geo.iw(), geo.ih() - 52f).toInt().coerceIn(60, 140)
                Column(GlanceModifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
                    Ring(rs, 8f, t.frac, ringColor, 0x335B6472) {
                        if (rs >= 100) T(label, 11, accent, align = TextAlign.Center)
                        Clock(rs >= 100)
                    }
                    Gap(h = 10)
                    DRow(items = listOf({ stopBtn() }, { Gap(w = 12) }, { pauseBtn() }))
                }
            }
            geo.rows >= 3 -> WCard(onClick = open(ctx, "home")) {
                // كبيرة: الحلقة في الأعلى، وتحتها المادة والأزرار
                val rs = minOf(geo.ih() - 64f, 170f).toInt().coerceAtLeast(80)
                Column(GlanceModifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
                    Ring(rs, 10f, t.frac, ringColor, 0x335B6472) {
                        T(label, 12, accent, align = TextAlign.Center)
                        Clock(true)
                    }
                    Spacer(GlanceModifier.defaultWeight())
                    DRow(GlanceModifier.fillMaxWidth(), items = listOf(
                        {
                            Column(GlanceModifier.defaultWeight(), horizontalAlignment = LocalDir.current.h(Alignment.Start)) {
                                T(if (brk) L("استراحة قصيرة", "Short break") else L("الجلسة ${t.session}", "Session {1}", t.session), 12, WC.sub, modifier = GlanceModifier.fillMaxWidth())
                                T(t.subject.ifEmpty { L("بدون موضوع", "No topic") }, 16, WC.text, true, GlanceModifier.fillMaxWidth())
                            }
                        },
                        { stopBtn() }, { Gap(w = 10) }, { pauseBtn() }
                    ))
                }
            }
            else -> WCard(onClick = open(ctx, "home")) {
                DRow(GlanceModifier.fillMaxSize(), items = listOf(
                    {
                        val rs = minOf(130f, geo.ih()).toInt().coerceAtLeast(64)
                        Ring(rs, 8f, t.frac, ringColor, 0x335B6472) {
                            if (rs >= 100) T(label, 11, accent, align = TextAlign.Center)
                            Clock(rs >= 100)
                        }
                    },
                    { Gap(w = 16) },
                    {
                        Column(GlanceModifier.defaultWeight(), horizontalAlignment = LocalDir.current.h(Alignment.Start)) {
                            T(if (brk) L("استراحة قصيرة", "Short break") else L("الجلسة ${t.session}", "Session {1}", t.session), 13, WC.sub, modifier = GlanceModifier.fillMaxWidth())
                            T(L("الموضوع: ", "Topic: ") + t.subject.ifEmpty { L("بدون موضوع", "No topic") }, 17, WC.text, true, GlanceModifier.fillMaxWidth(), lines = 2)
                            Gap(h = 12)
                            DRow(items = listOf({ stopBtn() }, { Gap(w = 12) }, { pauseBtn() }))
                        }
                    }
                ))
            }
        }
    }
}

// ======================================================================
// 3. البطاقات المستحقة
// ======================================================================

class CardsWidget : BaseWidget() {
    override fun load(ctx: Context): Any = try { WidgetData.due(ctx).size } catch (t: Throwable) { 0 }

    @Composable
    override fun Draw(ctx: Context, data: Any?) {
        val n = data as Int
        val geo = geo()
        val label = if (n > 0) L("بطاقة مستحقة اليوم", "cards due today") else L("لا بطاقات مستحقة", "Nothing due")
        if (geo.rows == 1) {
            WCard(pad = 12, onClick = open(ctx, "review")) {
                DRow(GlanceModifier.fillMaxSize(), items = listOf(
                    { Badge(R.drawable.ph_cards, WC.purple, WC.purpleBg, 38, 19, drop = 5) }, { Gap(w = 10) },
                    {
                        Column(GlanceModifier.defaultWeight(), horizontalAlignment = LocalDir.current.h(Alignment.Start)) {
                            T("$n", 24, WC.text, true)
                            T(if (geo.wide) label else L("مستحقة", "due"), 12, WC.sub, modifier = GlanceModifier.fillMaxWidth())
                        }
                    },
                    {
                        if (geo.wide) Box(
                            GlanceModifier.rounded(WC.btn, 18).padding(horizontal = 14.dp, vertical = 8.dp).clickable(open(ctx, "review")),
                            contentAlignment = Alignment.Center
                        ) { T(L("ابدأ المراجعة", "Start review"), 13, WC.btnText, true, align = TextAlign.Center) }
                    }
                ))
            }
            return
        }
        val roomy = geo.ih() >= 130
        WCard {
            if (roomy) {
                Badge(R.drawable.ph_cards, WC.purple, WC.purpleBg, 36, 18)
                Spacer(GlanceModifier.defaultWeight())
            }
            T("$n", if (geo.rows >= 3) 52 else 40, WC.text, true, GlanceModifier.fillMaxWidth())
            T(label, 13, WC.sub, modifier = GlanceModifier.fillMaxWidth())
            Spacer(GlanceModifier.defaultWeight())
            Box(
                GlanceModifier.fillMaxWidth().rounded(WC.btn, 20).padding(vertical = 9.dp).clickable(open(ctx, "review")),
                contentAlignment = Alignment.Center
            ) { T(L("ابدأ المراجعة", "Start review"), 13, WC.btnText, true, align = TextAlign.Center) }
        }
    }
}

// ======================================================================
// 4. امتحان قريب
// ======================================================================

class ExamWidget : BaseWidget() {
    override fun load(ctx: Context): Any? = WidgetData.nearestExam(ctx)

    @Composable
    override fun Draw(ctx: Context, data: Any?) {
        val e = data as WidgetData.Exam?
        val geo = geo()
        val small = geo.rows == 1
        if (e == null) {
            WCard(pad = if (small) 12 else 14, onClick = open(ctx, "home")) {
                if (!geo.wide && !small) {
                    // ضيقة: الشارة في الوسط وتحتها النص
                    Column(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally) {
                        Badge(R.drawable.ph_bookmark_fill, WC.red, WC.redBg, 40, 20)
                        Gap(h = 8)
                        T(L("لا امتحانات قريبة", "No upcoming exams"), 13, WC.text, true, align = TextAlign.Center, lines = 2)
                        T(L("أضف موعدًا من المكتبة", "Add a date in the library"), 11, WC.sub, align = TextAlign.Center, lines = 2)
                    }
                    return@WCard
                }
                Column(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalAlignment = LocalDir.current.h(Alignment.Start)) {
                    DRow(GlanceModifier.fillMaxWidth(), items = listOf(
                        { if (geo.wide) Badge(R.drawable.ph_bookmark_fill, WC.red, WC.redBg, 34, 17, drop = 3) }, { if (geo.wide) Gap(w = 10) },
                        {
                            Column(GlanceModifier.defaultWeight(), horizontalAlignment = LocalDir.current.h(Alignment.Start)) {
                                T(L("لا امتحانات قريبة", "No upcoming exams"), if (geo.wide) 17 else 13, WC.text, true, GlanceModifier.fillMaxWidth(), lines = 2)
                                T(L("أضف موعدًا من المكتبة", "Add a date in the library"), if (geo.wide) 13 else 11, WC.sub, modifier = GlanceModifier.fillMaxWidth(), lines = 2)
                            }
                        }
                    ))
                }
            }
            return
        }
        val dw = WidgetData.daysWord(e.daysLeft)
        if (small) {
            WCard(pad = 12, onClick = open(ctx, "home")) {
                DRow(GlanceModifier.fillMaxSize(), items = listOf(
                    { Badge(R.drawable.ph_bookmark_fill, WC.red, WC.redBg, 40) }, { Gap(w = 10) },
                    {
                        Column(GlanceModifier.defaultWeight(), horizontalAlignment = LocalDir.current.h(Alignment.Start)) {
                            T(L("امتحان ${e.subject}", "{1} exam", e.subject), 12, WC.sub, modifier = GlanceModifier.fillMaxWidth())
                            if (e.daysLeft == 0L) T(L("اليوم!", "Today!"), 22, WC.red, true)
                            else DRow(vertical = Alignment.Bottom, items = listOf({ T("${e.daysLeft}", 24, WC.red, true) }, { Gap(w = 4) }, { T(dw, 14, WC.text) }))
                        }
                    },
                    { if (geo.wide) T(e.at(WidgetData.longDate(e.date)), 12, WC.sub) }
                ))
            }
        } else {
            val roomy = geo.ih() >= 140
            WCard(onClick = open(ctx, "home")) {
                if (geo.wide) DRow(GlanceModifier.fillMaxWidth(), items = listOf({ Badge(R.drawable.ph_bookmark_fill, WC.red, WC.redBg) }, { Gap(w = 8) }, { T(L("امتحان قريب", "Upcoming exam"), 13, WC.text, true, GlanceModifier.defaultWeight()) }))
                else Badge(R.drawable.ph_bookmark_fill, WC.red, WC.redBg)
                Spacer(GlanceModifier.defaultWeight())
                T(e.subject, 18, WC.text, true, GlanceModifier.fillMaxWidth())
                val num = if (geo.rows >= 3) 64 else if (roomy) 50 else 36
                if (e.daysLeft == 0L) T(L("اليوم!", "Today!"), num * 2 / 3, WC.red, true, GlanceModifier.fillMaxWidth())
                else DRow(GlanceModifier.fillMaxWidth(), vertical = Alignment.Bottom, items = listOf({ T("${e.daysLeft}", num, WC.red, true) }, { Gap(w = 6) }, { T(dw, 15, WC.sub) }))
                Spacer(GlanceModifier.defaultWeight())
                if (roomy) T(if (geo.wide) e.at(WidgetData.longDate(e.date)) else e.at(WidgetData.shortDate(e.date)), 12, WC.sub, modifier = GlanceModifier.fillMaxWidth())
            }
        }
    }
}

// ======================================================================
// 5. الاختصارات
// ======================================================================

class QuickWidget : BaseWidget() {
    override fun load(ctx: Context): Any? = null

    @Composable
    override fun Draw(ctx: Context, data: Any?) {
        class Q(val icon: Int, val label: String, val tint: ColorProvider, val bg: ColorProvider, val action: String)
        val qs = listOf(
            Q(R.drawable.ph_mindmap, L("خريطة ذهنية", "Mind map"), WC.green, WC.greenBg, "map"),
            Q(R.drawable.ph_cards, L("بطاقة", "Card"), WC.purple, WC.purpleBg, "card"),
            Q(R.drawable.ph_sticky_note, L("ملاحظة", "Note"), WC.amber, WC.amberBg, "note"),
            Q(R.drawable.ph_add_page, L("استيراد PDF", "Import PDF"), WC.blue, WC.blueBg, "import")
        )
        val geo = geo()
        val pad = 10
        // صفّان من الأيقونات في المربع، وصف واحد في غيره
        val grid = geo.rows >= 2 && (!geo.wide || geo.rows >= 3)
        val cellW = if (grid) geo.iw(pad) / 2 else geo.iw(pad) / 4
        val cellH = if (grid) geo.ih(pad) / 2 else geo.ih(pad)
        // الاسم يظهر إن اتسع تحت الأيقونة
        val labels = cellW >= 52 && cellH >= 52
        val badge = (if (labels) minOf(cellH - 22f, cellW - 8f) else minOf(cellH, cellW) - 6f).toInt().coerceIn(24, 56)
        @Composable
        fun Item(q: Q, modifier: GlanceModifier) {
            Column(modifier.clickable(open(ctx, q.action)), horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
                Badge(q.icon, q.tint, q.bg, badge, (badge * 0.46f).toInt())
                if (labels) {
                    Gap(h = 4)
                    T(q.label, if (cellW >= 70) 12 else 11, WC.text, true, align = TextAlign.Center)
                }
            }
        }
        WCard(pad = pad) {
            if (grid) {
                DRow(GlanceModifier.fillMaxWidth().defaultWeight(), items = listOf({ Item(qs[0], GlanceModifier.defaultWeight().fillMaxHeight()) }, { Item(qs[1], GlanceModifier.defaultWeight().fillMaxHeight()) }))
                DRow(GlanceModifier.fillMaxWidth().defaultWeight(), items = listOf({ Item(qs[2], GlanceModifier.defaultWeight().fillMaxHeight()) }, { Item(qs[3], GlanceModifier.defaultWeight().fillMaxHeight()) }))
            } else {
                DRow(GlanceModifier.fillMaxSize(), items = qs.map { q -> val f: @Composable RowScope.() -> Unit = { Item(q, GlanceModifier.defaultWeight().fillMaxHeight()) }; f })
            }
        }
    }
}

// ======================================================================
// 6. السلسلة — 7. وقت الأسبوع
// ======================================================================

@Composable
private fun SmallStat(ctx: Context, icon: Int, tint: ColorProvider, bg: ColorProvider, big: String, label: String) {
    val geo = geo()
    if (geo.rows == 1) {
        WCard(pad = 12, onClick = open(ctx, "home")) {
            // الضيقة: الرقم والوصف وحدهما كي لا يُقصّا
            val narrow = geo.iw(12) < 150
            DRow(GlanceModifier.fillMaxSize(), items = listOf(
                { if (!narrow) Badge(icon, tint, bg, 38, 19, drop = 5) }, { if (!narrow) Gap(w = 12) },
                {
                    Column(GlanceModifier.defaultWeight(), horizontalAlignment = LocalDir.current.h(Alignment.Start)) {
                        T(big, minOf(24, (geo.iw(12) / (big.length * 0.6f)).toInt()).coerceAtLeast(16), WC.text, true)
                        T(label, 12, WC.sub, modifier = GlanceModifier.fillMaxWidth())
                    }
                }
            ))
        }
    } else {
        // صفّان فأكثر: الشارة والرقم الكبير والوصف في الوسط؛ حجم الرقم يتسع للعرض
        val fit = (geo.iw() / (big.length * 0.6f)).toInt()
        val size = minOf(if (geo.rows >= 3) 52 else 40, fit).coerceAtLeast(20)
        WCard(onClick = open(ctx, "home")) {
            Column(GlanceModifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
                Badge(icon, tint, bg, if (geo.rows >= 3) 52 else 44, if (geo.rows >= 3) 26 else 22)
                Gap(h = 10)
                T(big, size, WC.text, true, align = TextAlign.Center)
                T(label, 13, WC.sub, align = TextAlign.Center)
            }
        }
    }
}

class StreakWidget : BaseWidget() {
    override fun load(ctx: Context): Any = WidgetData.streak(WidgetData.stats(ctx))

    @Composable
    override fun Draw(ctx: Context, data: Any?) {
        val n = data as Int
        SmallStat(ctx, R.drawable.wg_flame, WC.fire, WC.fireBg, "$n",
            L("${WidgetData.daysWord(n.toLong())} متتالية", "{1|day streak|days in a row}", n))
    }
}

class WeekWidget : BaseWidget() {
    override fun load(ctx: Context): Any = WidgetData.weekMs(WidgetData.stats(ctx))

    @Composable
    override fun Draw(ctx: Context, data: Any?) {
        SmallStat(ctx, R.drawable.ph_timer, WC.blue, WC.blueBg, WidgetData.short(data as Long), L("هذا الأسبوع", "This week"))
    }
}

// ======================================================================
// 8. آخر ما قرأت
// ======================================================================

private val CoverColors = listOf(0xFF2B4E8C, 0xFF23885A, 0xFF7B4FD6, 0xFFD14848, 0xFFB07A00, 0xFF0E7C86)

class RecentWidget : BaseWidget() {
    override fun load(ctx: Context): Any = WidgetData.recents(WidgetData.library(ctx), 4)

    @Composable
    override fun Draw(ctx: Context, data: Any?) {
        @Suppress("UNCHECKED_CAST") val docs = data as List<DocEntry>
        val geo = geo()
        fun color(i: Int, e: DocEntry) = ColorProvider(Color(if (e.coverColor != 0) e.coverColor.toLong() and 0xFFFFFFFFL else CoverColors[i % CoverColors.size]))
        fun pages(e: DocEntry) = L("ص ${e.lastPage + 1} من ${e.pageCount}", "p. {1} of {2}", e.lastPage + 1, e.pageCount)
        fun frac(e: DocEntry) = if (e.pageCount <= 0) 0f else (e.lastPage + 1f) / e.pageCount
        @Composable
        fun DocRow(i: Int, e: DocEntry, modifier: GlanceModifier = GlanceModifier.fillMaxWidth()) {
            DRow(modifier.clickable(open(ctx, "doc", e.id)), items = listOf(
                { Cover(color(i, e), 32, 42) }, { Gap(w = 12) },
                {
                    Column(GlanceModifier.defaultWeight(), horizontalAlignment = LocalDir.current.h(Alignment.Start)) {
                        T(e.name, 14, WC.text, true, GlanceModifier.fillMaxWidth())
                        T(pages(e) + " · " + WidgetData.ago(e.lastOpened), 11, WC.sub, modifier = GlanceModifier.fillMaxWidth())
                        Gap(h = 4)
                        Bar(frac(e), WC.blueBar)
                    }
                }
            ))
        }
        // صف واحد: آخر ملف فقط بلا عنوان
        if (geo.rows == 1) {
            WCard(pad = 12, onClick = open(ctx, "home")) {
                Column(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    if (docs.isEmpty()) T(L("لم تقرأ أي ملف بعد", "Nothing read yet"), 13, WC.sub, modifier = GlanceModifier.fillMaxWidth())
                    else DocRow(0, docs[0])
                }
            }
            return
        }
        WCard {
            if (geo.wide) DRow(GlanceModifier.fillMaxWidth(), items = listOf(
                { Badge(R.drawable.ph_recent, WC.blue, WC.blueBg, 30, 16) }, { Gap(w = 8) },
                { T(L("آخر ما قرأت", "Recently read"), 15, WC.text, true, GlanceModifier.defaultWeight()) },
                { T(L("الكل", "All"), 13, WC.blue, true, GlanceModifier.clickable(open(ctx, "home"))) }
            ))
            else T(L("آخر ما قرأت", "Recently read"), 14, WC.text, true, GlanceModifier.fillMaxWidth().clickable(open(ctx, "home")))
            if (docs.isEmpty()) {
                Column(GlanceModifier.fillMaxWidth().defaultWeight(), verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally) {
                    T(L("لم تقرأ أي ملف بعد", "Nothing read yet"), 13, WC.sub, align = TextAlign.Center, lines = 2)
                }
                return@WCard
            }
            if (!geo.wide) {
                // ضيقة: الملف الأخير بغلاف كبير
                val e = docs[0]
                Column(GlanceModifier.fillMaxWidth().defaultWeight().clickable(open(ctx, "doc", e.id)), horizontalAlignment = LocalDir.current.h(Alignment.Start)) {
                    Spacer(GlanceModifier.defaultWeight())
                    Cover(color(0, e), 40, 52)
                    Gap(h = 6)
                    T(e.name, 14, WC.text, true, GlanceModifier.fillMaxWidth(), lines = if (geo.rows >= 3) 2 else 1)
                    T(pages(e) + " · " + WidgetData.ago(e.lastOpened), 11, WC.sub, modifier = GlanceModifier.fillMaxWidth())
                    Spacer(GlanceModifier.defaultWeight())
                    Bar(frac(e), WC.blueBar)
                }
                return@WCard
            }
            // عريضة: صفّان = ملفان، ثلاثة صفوف = أربعة ملفات (أو ما يتسع للارتفاع الحقيقي)
            val fit = ((geo.ih() - 34f) / 52f).toInt()
            val n = (if (geo.rows >= 3) 4 else 2).coerceAtMost(fit).coerceAtLeast(1)
            // كل ملف في خانة بارتفاع متساوٍ (العمود في الويدجت يقبل عشرة عناصر على الأكثر)
            Column(GlanceModifier.fillMaxWidth().defaultWeight()) {
                docs.take(n).forEachIndexed { i, e ->
                    if (i > 0) Box(GlanceModifier.fillMaxWidth().height(1.dp).background(WC.divider)) {}
                    Column(GlanceModifier.fillMaxWidth().defaultWeight(), verticalAlignment = Alignment.CenterVertically) { DocRow(i, e) }
                }
            }
        }
    }

    @Composable
    private fun Cover(c: ColorProvider, w: Int, h: Int) {
        Box(GlanceModifier.width(w.dp).height(h.dp).rounded(c, 7).padding(start = 6.dp, end = 6.dp, top = 7.dp)) {
            Box(GlanceModifier.fillMaxWidth().height(8.dp).rounded(ColorProvider(Color(0xD9FFFFFF)), 2)) {}
        }
    }
}

// ======================================================================
// 9. مراجعة سريعة
// ======================================================================

private class ReviewData(val card: WidgetData.WCard?, val shown: Boolean, val done: Int, val total: Int, val labels: List<String>)

class ReviewWidget : BaseWidget() {
    override fun load(ctx: Context): Any {
        val p = WidgetData.prefs(ctx)
        val due = try { WidgetData.due(ctx) } catch (t: Throwable) { emptyList() }
        val done = WidgetData.reviewedToday(ctx)
        val curId = p.getString("wg_rev_id", null)
        val card = due.firstOrNull { it.card.id == curId } ?: due.firstOrNull()
        val srs = WidgetData.srs(ctx)
        val labels = if (card == null) emptyList() else (1..3).map { Flashcards.intervalLabel(Flashcards.schedule(srs[card.card.id], it).interval) }
        return ReviewData(card, card != null && card.card.id == curId && p.getBoolean("wg_rev_show", false), done, done + due.size, labels)
    }

    @Composable
    override fun Draw(ctx: Context, data: Any?) {
        val r = data as ReviewData
        val geo = geo()
        val card = r.card
        // صف واحد: السؤال والعدّاد، والضغط يفتح المراجعة في التطبيق
        if (geo.rows == 1) {
            WCard(pad = 12, onClick = open(ctx, "review")) {
                DRow(GlanceModifier.fillMaxSize(), items = listOf(
                    { if (geo.wide) Badge(R.drawable.ph_cards, WC.purple, WC.purpleBg, 34, 17, drop = 3) }, { if (geo.wide) Gap(w = 10) },
                    {
                        Column(GlanceModifier.defaultWeight(), horizontalAlignment = LocalDir.current.h(Alignment.Start)) {
                            T(card?.card?.front ?: (if (geo.wide) L("أنهيت مراجعة اليوم", "All done for today") else L("أنهيت اليوم", "All done")), if (geo.wide) 17 else 14, WC.text, true, GlanceModifier.fillMaxWidth())
                            T((if (geo.wide) L("مراجعة سريعة", "Quick review") + " · " else "") + "${r.done} / ${r.total}", if (geo.wide) 13 else 11, WC.sub, modifier = GlanceModifier.fillMaxWidth())
                        }
                    }
                ))
            }
            return
        }
        val full = geo.rows >= 3 && geo.wide
        WCard(pad = if (geo.wide) 14 else 10) {
            DRow(GlanceModifier.fillMaxWidth(), items = listOf(
                { if (geo.wide) Badge(R.drawable.ph_cards, WC.purple, WC.purpleBg, 30, 16) }, { if (geo.wide) Gap(w = 8) },
                {
                    val subj = card?.subject?.takeIf { it.isNotEmpty() && geo.wide }
                    T((if (geo.wide) L("مراجعة سريعة", "Quick review") else L("مراجعة", "Review")) + (if (subj != null) " · $subj" else ""), 14, WC.text, true, GlanceModifier.defaultWeight())
                },
                { T("${r.done} / ${r.total}", 12, WC.sub) }
            ))
            Gap(h = 8)
            Bar(if (r.total == 0) 0f else r.done.toFloat() / r.total, WC.blueBar)
            Gap(h = 10)
            if (card == null) {
                Box(GlanceModifier.fillMaxWidth().defaultWeight().rounded(WC.qa, 16).padding(8.dp).clickable(open(ctx, "review")), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        T(L("أنهيت مراجعة اليوم 🎉", "All done for today"), 15, WC.text, true, align = TextAlign.Center, lines = 2)
                        T(L("أضف بطاقات من الملفات أو من «جديد»", "Add cards from your files or “New”"), 12, WC.sub, align = TextAlign.Center, lines = 2)
                    }
                }
                return@WCard
            }
            val showAnswer = r.shown && full
            // غير الكبيرة: ضغطة تُظهر الجواب مكان السؤال، والضغطة التالية تفتح المراجعة في التطبيق
            val answerOnly = r.shown && !full
            Box(
                GlanceModifier.fillMaxWidth().defaultWeight().rounded(WC.qa, 16).padding(if (geo.wide) 10.dp else 6.dp)
                    .clickable(if (answerOnly) open(ctx, "review") else actionRunCallback<RevealCardAction>()),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
                    if (answerOnly) {
                        T(L("الجواب", "Answer"), 12, WC.sub, align = TextAlign.Center)
                        T(card.card.back, if (geo.wide) 15 else 13, WC.blue, true, align = TextAlign.Center, lines = if (geo.wide) 3 else 4)
                        T(if (geo.wide) L("اضغط لتقييمها في التطبيق", "Tap to rate it in the app") else L("قيّمها في التطبيق", "Rate in the app"), 11, WC.sub, align = TextAlign.Center)
                        return@Column
                    }
                    // الارتفاع القليل مع أزرار التقييم: السؤال سطر واحد خافت والجواب تحته بلا عناوين
                    if (showAnswer && geo.ih() < 250) {
                        T(card.card.front, 13, WC.sub, align = TextAlign.Center, lines = 1)
                        Gap(h = 4)
                        T(card.card.back, 15, WC.blue, true, align = TextAlign.Center, lines = 2)
                        return@Column
                    }
                    if (geo.wide) T(L("السؤال", "Question"), 12, WC.sub, align = TextAlign.Center)
                    T(card.card.front, if (geo.wide) 16 else 12, WC.text, true, align = TextAlign.Center, lines = if (showAnswer) 2 else if (geo.wide) 3 else 4)
                    if (showAnswer) {
                        Gap(h = 6)
                        Box(GlanceModifier.width(160.dp).height(1.dp).background(WC.divider)) {}
                        Gap(h = 6)
                        T(L("الجواب", "Answer"), 12, WC.sub, align = TextAlign.Center)
                        T(card.card.back, 14, WC.blue, true, align = TextAlign.Center, lines = 3)
                    } else {
                        Gap(h = 6)
                        T(if (geo.wide) L("اضغط لإظهار الجواب", "Tap to show the answer") else L("اضغط للجواب", "Tap to reveal"), if (geo.wide) 12 else 11, WC.blue, true, align = TextAlign.Center)
                    }
                }
            }
            if (full && r.shown) {
                Gap(h = 10)
                class B(val label: String, val c: ColorProvider, val bg: ColorProvider, val rating: Int)
                val bs = listOf(
                    B(L("صعب", "Hard"), WC.red, WC.redBg, 1),
                    B(L("جيد", "Good"), WC.blue, WC.blueBg, 2),
                    B(L("سهل", "Easy"), WC.green, WC.greenBg, 3)
                )
                DRow(GlanceModifier.fillMaxWidth(), items = bs.mapIndexed { i, b ->
                    val f: @Composable RowScope.() -> Unit = {
                        if (i > 0) Gap(w = 8)
                        Column(
                            GlanceModifier.defaultWeight().rounded(b.bg, 12).padding(vertical = 5.dp)
                                .clickable(actionRunCallback<RateCardAction>(actionParametersOf(RateCardAction.KEY to b.rating))),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            T(b.label, 14, b.c, true, align = TextAlign.Center)
                            T(r.labels.getOrElse(b.rating - 1) { "" }, 11, b.c, align = TextAlign.Center)
                        }
                    }
                    f
                })
            }
        }
    }
}

/** إظهار الجواب (في المقاس الصغير يفتح المراجعة في التطبيق). */
class RevealCardAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val due = WidgetData.due(context)
        val p = WidgetData.prefs(context)
        val cur = p.getString("wg_rev_id", null)
        val card = due.firstOrNull { it.card.id == cur } ?: due.firstOrNull() ?: return
        p.edit().putString("wg_rev_id", card.card.id).putBoolean("wg_rev_show", true).commit()
        Widgets.update(context, Widgets.Kind.REVIEW)
    }
}

/** تقييم البطاقة (صعب/جيد/سهل): تُجدول بالمراجعة المتباعدة وتظهر التالية. */
class RateCardAction : ActionCallback {
    companion object { val KEY = ActionParameters.Key<Int>("rating") }

    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val rating = parameters[KEY] ?: return
        val p = WidgetData.prefs(context)
        val id = p.getString("wg_rev_id", null) ?: return
        val srs = WidgetData.srs(context).toMutableMap()
        srs[id] = Flashcards.schedule(srs[id], rating)
        WidgetData.saveSrs(context, srs)
        val today = LocalDate.now().toString()
        val done = if (p.getString("wg_rev_day", "") == today) p.getInt("wg_rev_done", 0) else 0
        val next = WidgetData.due(context).firstOrNull { it.card.id != id }
        p.edit()
            .putString("wg_rev_day", today).putInt("wg_rev_done", done + 1)
            .putString("wg_rev_id", next?.card?.id).putBoolean("wg_rev_show", false)
            .commit()
        Widgets.update(context, Widgets.Kind.REVIEW)
        Widgets.update(context, Widgets.Kind.CARDS)
        Widgets.update(context, Widgets.Kind.GOAL)
    }
}

// ======================================================================
// 10. خريطة الدراسة — 11. المواد هذا الشهر
// ======================================================================

private class HeatData(val stats: Map<String, Long>, val goal: Long, val streak: Int, val week: Long)

class HeatWidget : BaseWidget() {
    override fun load(ctx: Context): Any {
        val st = WidgetData.stats(ctx)
        return HeatData(st, WidgetData.goalMs(ctx), WidgetData.streak(st), WidgetData.weekMs(st))
    }

    @Composable
    override fun Draw(ctx: Context, data: Any?) {
        val h = data as HeatData
        val geo = geo()
        val streak = L("${h.streak} ${WidgetData.daysWord(h.streak.toLong())} متتالية", "{1}-day streak", h.streak)
        if (geo.rows == 1) {
            // صف واحد: السلسلة ووقت الأسبوع، وأيام هذا الأسبوع صفًّا واحدًا
            val cell = 9f
            val stripW = 7 * cell + 18f
            // العرض الباقي للنص بعد الشارة وشريط الأيام
            val textW = geo.iw(12) - 42f - (if (geo.wide) stripW + 8f else 0f)
            WCard(pad = 12, onClick = open(ctx, "home")) {
                DRow(GlanceModifier.fillMaxSize(), items = listOf(
                    { Badge(R.drawable.wg_flame, WC.fire, WC.fireBg, 32, 16, drop = 2) }, { Gap(w = 10) },
                    {
                        Column(GlanceModifier.defaultWeight(), horizontalAlignment = LocalDir.current.h(Alignment.Start)) {
                            T(if (textW >= 98) streak else "${h.streak} ${WidgetData.daysWord(h.streak.toLong())}", 16, WC.text, true, GlanceModifier.fillMaxWidth())
                            T(WidgetData.short(h.week) + (if (textW >= 135) L(" هذا الأسبوع", " this week") else ""), 13, WC.blue, true, GlanceModifier.fillMaxWidth())
                        }
                    },
                    { if (geo.wide) Gap(w = 8) },
                    {
                        if (geo.wide) {
                            Image(ImageProvider(WidgetData.weekStrip(ctx, h.stats, h.goal, cell, 3f)), null,
                                GlanceModifier.width(stripW.dp).height(cell.dp))
                        }
                    }
                ))
            }
            return
        }
        // المربعات تملأ المساحة: عدد الأسابيع حسب العرض، وحجم المربع حسب العرض والارتفاع
        val gap = if (geo.wide) 4f else 3.5f
        val header = 30f + 10f
        val maxCell = (geo.ih() - header - 6 * gap) / 7f
        val iw = geo.iw()
        var weeks = ((iw + gap) / (minOf(maxCell, 16f) + gap)).toInt().coerceIn(5, 26)
        var cell = minOf(maxCell, (iw - (weeks - 1) * gap) / weeks).coerceIn(6f, 22f)
        if (cell * weeks + gap * (weeks - 1) > iw) weeks = ((iw + gap) / (cell + gap)).toInt().coerceAtLeast(1)
        val imgW = weeks * cell + (weeks - 1) * gap
        val imgH = 7 * cell + 6 * gap
        WCard(onClick = open(ctx, "home")) {
            DRow(GlanceModifier.fillMaxWidth(), items = listOf(
                { Badge(R.drawable.wg_flame, WC.fire, WC.fireBg, 30, 15) }, { Gap(w = 8) },
                { T(if (geo.wide) streak else "${h.streak} ${WidgetData.daysWord(h.streak.toLong())}", 14, WC.text, true, GlanceModifier.defaultWeight()) },
                { if (geo.wide) T(WidgetData.short(h.week) + L(" هذا الأسبوع", " this week"), 12, WC.blue, true) }
            ))
            Spacer(GlanceModifier.defaultWeight())
            Box(GlanceModifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Image(ImageProvider(WidgetData.heatmap(ctx, h.stats, h.goal, weeks, cell, gap)), L("خريطة الدراسة", "Study map"),
                    GlanceModifier.width(imgW.dp).height(imgH.dp))
            }
            Spacer(GlanceModifier.defaultWeight())
        }
    }
}

class SubjectsWidget : BaseWidget() {
    override fun load(ctx: Context): Any = WidgetData.subjectsMonth(WidgetData.stats(ctx), WidgetData.library(ctx))

    @Composable
    override fun Draw(ctx: Context, data: Any?) {
        @Suppress("UNCHECKED_CAST") val subs = data as List<Pair<String, Long>>
        val geo = geo()
        val max = subs.maxOfOrNull { it.second }?.coerceAtLeast(1L) ?: 1L
        val title = if (geo.wide) L("المواضيع هذا الشهر", "Topics this month") else L("المواضيع", "Topics")
        @Composable
        fun WideRow(i: Int, name: String, ms: Long) {
            val c = ColorProvider(WC.subjects[i % WC.subjects.size])
            DRow(GlanceModifier.fillMaxWidth(), items = listOf(
                { Box(GlanceModifier.size(12.dp).rounded(c, 4)) {} }, { Gap(w = 10) },
                { T(name, 13, WC.text, true, GlanceModifier.width(70.dp)) }, { Gap(w = 6) },
                { Bar(ms.toFloat() / max, c, 6, GlanceModifier.defaultWeight()) }, { Gap(w = 10) },
                { T(WidgetData.short(ms), 13, WC.blue, true, GlanceModifier.width(62.dp)) }
            ))
        }
        if (geo.rows == 1) {
            WCard(pad = 12, onClick = open(ctx, "home")) {
                Column(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    T(title, 13, WC.text, true, GlanceModifier.fillMaxWidth())
                    Gap(h = 8)
                    if (subs.isEmpty()) T(L("لا وقت دراسة مسجل", "No study time yet"), 12, WC.sub, modifier = GlanceModifier.fillMaxWidth())
                    else if (geo.wide) WideRow(0, subs[0].first, subs[0].second)
                    else DRow(GlanceModifier.fillMaxWidth(), items = listOf(
                        { T(subs[0].first, 12, WC.text, modifier = GlanceModifier.defaultWeight()) },
                        { T(WidgetData.short(subs[0].second), 12, WC.blue, true) }
                    ))
                }
            }
            return
        }
        WCard(onClick = open(ctx, "home")) {
            DRow(GlanceModifier.fillMaxWidth(), items = listOf(
                { T(title, 14, WC.text, true, GlanceModifier.defaultWeight()) },
                { if (geo.wide) T(WidgetData.longDate(LocalDate.now()).substringAfterLast(' '), 12, WC.sub) }
            ))
            if (subs.isEmpty()) {
                Spacer(GlanceModifier.defaultWeight())
                T(L("لا وقت دراسة مسجل هذا الشهر", "No study time this month"), 12, WC.sub, modifier = GlanceModifier.fillMaxWidth(), align = TextAlign.Center, lines = 2)
                Spacer(GlanceModifier.defaultWeight())
                return@WCard
            }
            // عدد المواد الذي يتسع للارتفاع الحقيقي، والمسافات بينها موزّعة بالتساوي
            val per = if (geo.wide) 32f else 38f
            val n = ((geo.ih() - 26f) / per).toInt().coerceIn(1, 6)
            // كل مادة في خانة بارتفاع متساوٍ (العمود في الويدجت يقبل عشرة عناصر على الأكثر)
            Gap(h = 4)
            Column(GlanceModifier.fillMaxWidth().defaultWeight()) {
                subs.take(n).forEachIndexed { i, (name, ms) ->
                    Column(GlanceModifier.fillMaxWidth().defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
                        if (geo.wide) WideRow(i, name, ms)
                        else {
                            val c = ColorProvider(WC.subjects[i % WC.subjects.size])
                            DRow(GlanceModifier.fillMaxWidth(), items = listOf(
                                { T(name, 12, WC.text, modifier = GlanceModifier.defaultWeight()) },
                                { T(WidgetData.short(ms), 12, WC.blue, true) }
                            ))
                            Gap(h = 3)
                            Bar(ms.toFloat() / max, c, 5)
                        }
                    }
                }
            }
        }
    }
}

// ======================================================================
// المستقبِلات (كل ويدجت تظهر وحدها في قائمة النظام)
// ======================================================================

class TimerWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = TimerWidget() }
class CardsWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = CardsWidget() }
class ExamWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = ExamWidget() }
class QuickWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = QuickWidget() }
class StreakWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = StreakWidget() }
class WeekWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = WeekWidget() }
class RecentWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = RecentWidget() }
class ReviewWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = ReviewWidget() }
class HeatWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = HeatWidget() }
class SubjectsWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = SubjectsWidget() }

// ======================================================================
// التحديث: يُجمَّع خلال ثانية ونصف كي لا تُعاد الويدجيز مع كل تغيير صغير
// ======================================================================

object Widgets {
    enum class Group { STUDY, TIMER, CARDS, EXAM, LIBRARY }

    /** رقم يزيد مع كل تحديث لنسخة الويدجت، فتعيد قراءة بياناتها. */
    internal val VER = longPreferencesKey("wg_ver")

    /** كل ويدجت ومستقبِلها: التحديث يمرّ بأرقام نسخها المثبتة على الشاشة، فلا تختلط ويدجت بأخرى. */
    internal enum class Kind(val make: () -> GlanceAppWidget, val receiver: Class<*>) {
        GOAL({ GoalWidget() }, StudyWidget::class.java),
        TIMER({ TimerWidget() }, TimerWidgetReceiver::class.java),
        CARDS({ CardsWidget() }, CardsWidgetReceiver::class.java),
        EXAM({ ExamWidget() }, ExamWidgetReceiver::class.java),
        STREAK({ StreakWidget() }, StreakWidgetReceiver::class.java),
        WEEK({ WeekWidget() }, WeekWidgetReceiver::class.java),
        RECENT({ RecentWidget() }, RecentWidgetReceiver::class.java),
        REVIEW({ ReviewWidget() }, ReviewWidgetReceiver::class.java),
        HEAT({ HeatWidget() }, HeatWidgetReceiver::class.java),
        SUBJECTS({ SubjectsWidget() }, SubjectsWidgetReceiver::class.java)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val jobs = HashMap<Group, Job>()

    private fun kinds(g: Group): List<Kind> = when (g) {
        Group.STUDY -> listOf(Kind.GOAL, Kind.STREAK, Kind.WEEK, Kind.HEAT, Kind.SUBJECTS)
        Group.TIMER -> listOf(Kind.TIMER)
        Group.CARDS -> listOf(Kind.CARDS, Kind.REVIEW, Kind.GOAL)
        Group.EXAM -> listOf(Kind.EXAM, Kind.GOAL)
        Group.LIBRARY -> listOf(Kind.RECENT, Kind.GOAL, Kind.SUBJECTS)
    }

    /** يحدّث نسخ هذه الويدجت المثبتة على الشاشة الآن. */
    internal suspend fun update(ctx: Context, k: Kind) {
        val app = ctx.applicationContext
        val ids = try {
            android.appwidget.AppWidgetManager.getInstance(app).getAppWidgetIds(android.content.ComponentName(app, k.receiver))
        } catch (_: Throwable) { IntArray(0) }
        if (ids.isEmpty()) return
        val gm = androidx.glance.appwidget.GlanceAppWidgetManager(app)
        val w = k.make()
        ids.forEach { id ->
            try {
                val gid = gm.getGlanceIdBy(id)
                // رقم جديد في حالة الويدجت: إن كانت جلستها مفتوحة تعيد قراءة البيانات (لا الرسم فقط)
                updateAppWidgetState(app, gid) { it[VER] = (it[VER] ?: 0L) + 1L }
                w.update(app, gid)
            } catch (_: Throwable) {}
        }
    }

    fun refresh(ctx: Context, vararg groups: Group) {
        val app = ctx.applicationContext
        synchronized(jobs) {
            groups.forEach { g ->
                if (g == Group.CARDS) WidgetData.invalidateCards()
                jobs[g]?.cancel()
                jobs[g] = scope.launch {
                    delay(1500)
                    kinds(g).forEach { update(app, it) }
                }
            }
        }
    }

    fun refreshAll(ctx: Context) = refresh(ctx, *Group.values())
}
