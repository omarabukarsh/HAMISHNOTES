package com.hamishnotes.app

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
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

@Composable
private fun Badge(icon: Int, tint: ColorProvider, bg: ColorProvider, size: Int = 34, iconSize: Int = 18) {
    Box(
        GlanceModifier.size(size.dp).background(bg).cornerRadius((size * 0.32f).dp),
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
 * فئة مقاس الويدجت حسب حجمها الحقيقي على الشاشة (بوحدة dp): صف واحد، صفّان، ثلاثة صفوف فأكثر؛
 * وعرض ضيّق (خانتان) أو عريض (أربع خانات).
 */
private enum class Sz { S21, S22, S41, S42, S43 }

/** المساحة الداخلية (بعد هامش البطاقة) بوحدة dp. */
@Composable
private fun inner(pad: Int = 14): Pair<Float, Float> {
    val s = LocalSize.current
    return (s.width.value - 2 * pad) to (s.height.value - 2 * pad)
}

@Composable
private fun size(): Sz {
    val s = LocalSize.current
    val wide = s.width >= 200.dp
    return when {
        s.height >= 235.dp && wide -> Sz.S43
        s.height >= 130.dp -> if (wide) Sz.S42 else Sz.S22
        else -> if (wide) Sz.S41 else Sz.S21
    }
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

/** أساس كل الويدجيز: يضبط اللغة ويقرأ البيانات خارج الخيط الرئيسي ثم يرسم. */
abstract class BaseWidget : GlanceAppWidget() {
    // تُرسم بحجمها الحقيقي على الشاشة (لا بمقاس تقديري) فلا يُقص منها شيء
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        WidgetData.applyLang(context)
        val data = kotlinx.coroutines.withContext(Dispatchers.IO) { load(context) }
        provideContent { Directed(context) { Draw(context, data) } }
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
        val frac = (g.today.toFloat() / g.goal).coerceIn(0f, 1f)
        val left = (g.goal - g.today).coerceAtLeast(0L)
        val title = if (left > 0) L("باقي ${WidgetData.short(left)}", "${WidgetData.short(left)} left")
        else L("أتممت الهدف", "Goal done")
        val ringCenter: @Composable ColumnScope.() -> Unit = {
            T(WidgetData.short(g.today), 18, WC.white, true, align = TextAlign.Center)
            T(L("من ", "of ") + WidgetData.short(g.goal), 11, WC.white85, align = TextAlign.Center)
        }
        val streakLine = L("${g.streak} ${WidgetData.daysWord(g.streak.toLong())} متتالية", "${g.streak}-day streak")
        when (size()) {
            Sz.S22, Sz.S21 -> WCard(hero = true, onClick = open(ctx, "last")) {
                val (iw, ih) = inner()
                val rs = minOf(iw, ih - 26f).toInt().coerceIn(56, 110)
                Column(GlanceModifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
                    if (rs >= 84) Ring(rs, 9f, frac, 0xFFFFFFFF.toInt(), 0x40FFFFFF, ringCenter)
                    else Ring(rs, 7f, frac, 0xFFFFFFFF.toInt(), 0x40FFFFFF) { T("${(frac * 100).toInt()}%", 13, WC.white, true, align = TextAlign.Center) }
                    Gap(h = 8)
                    DRow(items = listOf({ Icon(R.drawable.wg_flame, WC.flameOnHero, 12) }, { Gap(w = 4) }, { T(L("${g.streak} ${WidgetData.daysWord(g.streak.toLong())}", "${g.streak} ${WidgetData.daysWord(g.streak.toLong())}"), 12, WC.white) }))
                }
            }
            Sz.S41 -> WCard(hero = true, pad = 12, onClick = open(ctx, "last")) {
                DRow(GlanceModifier.fillMaxSize(), items = listOf(
                    { Ring(58, 7f, frac, 0xFFFFFFFF.toInt(), 0x40FFFFFF) { T("${(frac * 100).toInt()}%", 13, WC.white, true, align = TextAlign.Center) } },
                    { Gap(w = 12) },
                    {
                        Column(GlanceModifier.defaultWeight(), horizontalAlignment = LocalDir.current.h(Alignment.Start)) {
                            T(L("${WidgetData.short(g.today)} من ${WidgetData.short(g.goal)} اليوم", "${WidgetData.short(g.today)} of ${WidgetData.short(g.goal)} today"), 16, WC.white, true, GlanceModifier.fillMaxWidth())
                            T(L("${g.streak} ${WidgetData.daysWord(g.streak.toLong())} متتالية", "${g.streak}-day streak"), 12, WC.white85, modifier = GlanceModifier.fillMaxWidth())
                        }
                    }
                ))
            }
            else -> WCard(hero = true) {
                // 4×2: الحلقة والعنوان وزر الملف، وتحتها الأرقام الثلاثة إن اتسعت. 4×3: ومعها أيام الأسبوع
                val big = size() == Sz.S43
                val ih = inner().second
                val mini = ih >= 140f
                val rs = if (big) 108 else minOf(92f, ih).toInt().coerceAtLeast(60)
                DRow(GlanceModifier.fillMaxWidth(), items = listOf(
                    {
                        Column(GlanceModifier.defaultWeight(), horizontalAlignment = LocalDir.current.h(Alignment.Start)) {
                            if (big) T("Special notebook", 12, WC.white85, true, GlanceModifier.fillMaxWidth())
                            T(title, 18, WC.white, true, GlanceModifier.fillMaxWidth())
                            Gap(h = 5)
                            Box(GlanceModifier.background(WC.whiteChip).cornerRadius(20.dp).padding(horizontal = 10.dp, vertical = 3.dp)) {
                                DRow(items = listOf({ Icon(R.drawable.wg_flame, WC.flameOnHero, 12) }, { Gap(w = 5) }, { T(streakLine, 12, WC.white) }))
                            }
                            Gap(h = 8)
                            val last = g.last
                            Box(
                                GlanceModifier.fillMaxWidth().background(WC.white).cornerRadius(20.dp).padding(vertical = 6.dp, horizontal = 12.dp)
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
                    { Ring(rs, 9f, frac, 0xFFFFFFFF.toInt(), 0x40FFFFFF, ringCenter) }
                ))
                if (mini || big) {
                    if (big) Spacer(GlanceModifier.defaultWeight()) else Gap(h = 10)
                    DRow(GlanceModifier.fillMaxWidth(), items = listOf(
                        { Mini(WidgetData.short(g.week), L("هذا الأسبوع", "This week"), GlanceModifier.defaultWeight()) }, { Gap(w = 6) },
                        { Mini("${g.due}", L("بطاقة مستحقة", "Cards due"), GlanceModifier.defaultWeight()) }, { Gap(w = 6) },
                        {
                            val e = g.exam
                            Mini(if (e != null) "${e.daysLeft} ${WidgetData.daysWord(e.daysLeft)}" else "—",
                                if (e != null) L("امتحان ${e.subject}", "${e.subject} exam") else L("لا امتحانات", "No exams"), GlanceModifier.defaultWeight())
                        }
                    ))
                }
                if (big) {
                    Spacer(GlanceModifier.defaultWeight())
                    val ctxDots = LocalContext.current
                    DRow(GlanceModifier.fillMaxWidth(), horizontal = Alignment.CenterHorizontally, items = g.days.mapIndexed { i, (name, st) ->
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
    }

    @Composable
    private fun Mini(big: String, label: String, modifier: GlanceModifier) {
        Column(modifier.background(WC.whiteChip).cornerRadius(12.dp).padding(horizontal = 8.dp, vertical = 6.dp), horizontalAlignment = LocalDir.current.h(Alignment.Start)) {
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
        val sz = size()
        if (t.phase == 0) {
            // لا مؤقت يعمل: زر لبدء جلسة
            WCard(onClick = open(ctx, "timer"), pad = if (sz == Sz.S21) 12 else 14) {
                Column(GlanceModifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
                    if (sz == Sz.S21) {
                        DRow(items = listOf({ Badge(R.drawable.ph_timer, WC.blue, WC.blueBg, 36) }, { Gap(w = 10) }, { T(L("ابدأ جلسة دراسة", "Start a study session"), 14, WC.text, true) }))
                    } else {
                        Badge(R.drawable.ph_play, WC.blue, WC.blueBg, 52, 24)
                        Gap(h = 10)
                        T(L("ابدأ جلسة دراسة", "Start a study session"), 15, WC.text, true, align = TextAlign.Center)
                        T(L("مؤقت التركيز", "Focus timer"), 12, WC.sub, align = TextAlign.Center)
                    }
                }
            }
            return
        }
        val brk = t.phase == 2
        val accent = if (brk) WC.green else WC.blue
        val ringColor = if (brk) 0xFF3FB97A.toInt() else 0xFF4D8EF0.toInt()
        val label = if (brk) L("استراحة", "Break") else L("دراسة · ${(t.session - 1) % 4 + 1}/4", "Study · ${(t.session - 1) % 4 + 1}/4")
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
        val pauseBtn: @Composable () -> Unit = {
            Box(
                GlanceModifier.size(40.dp).background(if (brk) WC.greenBg else WC.blueBg).cornerRadius(20.dp)
                    .clickable(timerAction(ctx, if (t.paused) StudyTimer.A_RESUME else StudyTimer.A_PAUSE)),
                contentAlignment = Alignment.Center
            ) { Icon(if (t.paused) R.drawable.ph_play else R.drawable.ph_pause, accent, 16) }
        }
        val stopBtn: @Composable () -> Unit = {
            Box(
                GlanceModifier.size(40.dp).background(if (brk) WC.greenBg else WC.blueBg).cornerRadius(20.dp)
                    .clickable(timerAction(ctx, StudyTimer.A_END)),
                contentAlignment = Alignment.Center
            ) { Icon(R.drawable.ph_stop, accent, 16) }
        }
        when (sz) {
            Sz.S21, Sz.S41 -> WCard(pad = 12, onClick = open(ctx, "home")) {
                DRow(GlanceModifier.fillMaxSize(), items = listOf(
                    {
                        if (brk) Badge(R.drawable.ph_timer, WC.green, WC.greenBg, 38)
                        else Ring(50, 5f, t.frac, ringColor, 0x335B6472) {}
                    },
                    { Gap(w = 10) },
                    {
                        Column(GlanceModifier.defaultWeight(), horizontalAlignment = LocalDir.current.h(Alignment.Start)) {
                            Clock(false)
                            T(label, 11, accent, true, GlanceModifier.fillMaxWidth())
                        }
                    },
                    { pauseBtn() }
                ))
            }
            Sz.S22 -> WCard(onClick = open(ctx, "home")) {
                val (iw, ih) = inner()
                val rs = minOf(iw, ih - 48f).toInt().coerceIn(60, 130)
                Column(GlanceModifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
                    Ring(rs, 8f, t.frac, ringColor, 0x335B6472) {
                        if (rs >= 100) T(label, 11, accent, align = TextAlign.Center)
                        Clock(rs >= 100)
                    }
                    Gap(h = 8)
                    DRow(items = listOf({ stopBtn() }, { Gap(w = 12) }, { pauseBtn() }))
                }
            }
            else -> WCard(onClick = open(ctx, "home")) {
                DRow(GlanceModifier.fillMaxSize(), items = listOf(
                    {
                        val rs = minOf(124f, inner().second).toInt().coerceAtLeast(64)
                        Ring(rs, 8f, t.frac, ringColor, 0x335B6472) {
                            if (rs >= 100) T(label, 11, accent, align = TextAlign.Center)
                            Clock(rs >= 100)
                        }
                    },
                    { Gap(w = 16) },
                    {
                        Column(GlanceModifier.defaultWeight(), horizontalAlignment = LocalDir.current.h(Alignment.Start)) {
                            T(if (brk) L("استراحة قصيرة", "Short break") else L("الجلسة ${t.session}", "Session ${t.session}"), 13, WC.sub, modifier = GlanceModifier.fillMaxWidth())
                            T(L("المادة: ", "Subject: ") + t.subject.ifEmpty { L("بدون مادة", "No subject") }, 17, WC.text, true, GlanceModifier.fillMaxWidth())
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
        if (size() == Sz.S21 || size() == Sz.S41) {
            WCard(pad = 12, onClick = open(ctx, "review")) {
                DRow(GlanceModifier.fillMaxSize(), items = listOf(
                    { Badge(R.drawable.ph_cards, WC.purple, WC.purpleBg, 38) }, { Gap(w = 10) },
                    {
                        Column(horizontalAlignment = LocalDir.current.h(Alignment.Start)) {
                            T("$n", 24, WC.text, true)
                            T(L("بطاقة مستحقة", "cards due"), 12, WC.sub)
                        }
                    }
                ))
            }
        } else {
            WCard {
                Badge(R.drawable.ph_cards, WC.purple, WC.purpleBg)
                Gap(h = 8)
                T("$n", 40, WC.text, true, GlanceModifier.fillMaxWidth())
                T(if (n > 0) L("بطاقة مستحقة اليوم", "cards due today") else L("لا بطاقات مستحقة", "Nothing due"), 13, WC.sub, modifier = GlanceModifier.fillMaxWidth())
                Spacer(GlanceModifier.defaultWeight())
                Box(
                    GlanceModifier.fillMaxWidth().background(WC.btn).cornerRadius(20.dp).padding(vertical = 8.dp).clickable(open(ctx, "review")),
                    contentAlignment = Alignment.Center
                ) { T(L("ابدأ المراجعة", "Start review"), 13, WC.btnText, true, align = TextAlign.Center) }
            }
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
        val small = size() == Sz.S21 || size() == Sz.S41
        if (e == null) {
            WCard(pad = if (small) 12 else 14, onClick = open(ctx, "home")) {
                DRow(GlanceModifier.fillMaxWidth(), items = listOf(
                    { Badge(R.drawable.ph_bookmark_fill, WC.red, WC.redBg, if (small) 38 else 34) }, { Gap(w = 10) },
                    {
                        Column(horizontalAlignment = LocalDir.current.h(Alignment.Start)) {
                            T(L("لا امتحانات قريبة", "No upcoming exams"), 13, WC.text, true)
                            T(L("أضف موعدًا من المكتبة", "Add a date in the library"), 11, WC.sub)
                        }
                    }
                ))
            }
            return
        }
        val dw = WidgetData.daysWord(e.daysLeft)
        if (small) {
            WCard(pad = 12, onClick = open(ctx, "home")) {
                DRow(GlanceModifier.fillMaxSize(), items = listOf(
                    { Badge(R.drawable.ph_bookmark_fill, WC.red, WC.redBg, 38) }, { Gap(w = 10) },
                    {
                        Column(horizontalAlignment = LocalDir.current.h(Alignment.Start)) {
                            T(L("امتحان ${e.subject}", "${e.subject} exam"), 12, WC.sub)
                            if (e.daysLeft == 0L) T(L("اليوم!", "Today!"), 22, WC.red, true)
                            else DRow(vertical = Alignment.Bottom, items = listOf({ T("${e.daysLeft}", 24, WC.red, true) }, { Gap(w = 4) }, { T(dw, 14, WC.text) }))
                        }
                    }
                ))
            }
        } else {
            WCard(onClick = open(ctx, "home")) {
                DRow(items = listOf({ Badge(R.drawable.ph_bookmark_fill, WC.red, WC.redBg) }, { Gap(w = 8) }, { T(L("امتحان قريب", "Upcoming exam"), 13, WC.text, true) }))
                Gap(h = 10)
                T(e.subject, 18, WC.text, true, GlanceModifier.fillMaxWidth())
                if (e.daysLeft == 0L) T(L("اليوم!", "Today!"), 34, WC.red, true, GlanceModifier.fillMaxWidth())
                else DRow(GlanceModifier.fillMaxWidth(), vertical = Alignment.Bottom, items = listOf({ T("${e.daysLeft}", 50, WC.red, true) }, { Gap(w = 6) }, { T(dw, 15, WC.sub) }))
                Spacer(GlanceModifier.defaultWeight())
                T(WidgetData.longDate(e.date), 12, WC.sub, modifier = GlanceModifier.fillMaxWidth())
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
        @Composable
        fun Item(q: Q, modifier: GlanceModifier) {
            Column(modifier.clickable(open(ctx, q.action)), horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
                Badge(q.icon, q.tint, q.bg, 44, 20)
                Gap(h = 6)
                T(q.label, 12, WC.text, true, align = TextAlign.Center)
            }
        }
        WCard(pad = 10) {
            if (size() == Sz.S22 || size() == Sz.S21) {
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
private fun SmallStat(ctx: Context, badge: @Composable () -> Unit, big: String, label: String) {
    WCard(pad = 12, onClick = open(ctx, "home")) {
        DRow(GlanceModifier.fillMaxSize(), items = listOf(
            { badge() }, { Gap(w = 12) },
            {
                Column(horizontalAlignment = LocalDir.current.h(Alignment.Start)) {
                    T(big, 24, WC.text, true)
                    T(label, 12, WC.sub)
                }
            }
        ))
    }
}

class StreakWidget : BaseWidget() {
    override fun load(ctx: Context): Any = WidgetData.streak(WidgetData.stats(ctx))

    @Composable
    override fun Draw(ctx: Context, data: Any?) {
        val n = data as Int
        SmallStat(ctx, { Badge(R.drawable.wg_flame, WC.fire, WC.fireBg, 38) }, "$n",
            L("${WidgetData.daysWord(n.toLong())} متتالية", if (n == 1) "day streak" else "days in a row"))
    }
}

class WeekWidget : BaseWidget() {
    override fun load(ctx: Context): Any = WidgetData.weekMs(WidgetData.stats(ctx))

    @Composable
    override fun Draw(ctx: Context, data: Any?) {
        SmallStat(ctx, { Badge(R.drawable.ph_timer, WC.blue, WC.blueBg, 38) }, WidgetData.short(data as Long), L("هذا الأسبوع", "This week"))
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
        val sz = size()
        WCard {
            DRow(GlanceModifier.fillMaxWidth(), items = listOf(
                { Badge(R.drawable.ph_recent, WC.blue, WC.blueBg, 30, 16) }, { Gap(w = 8) },
                { T(L("آخر ما قرأت", "Recently read"), 15, WC.text, true, GlanceModifier.defaultWeight()) },
                { T(L("الكل", "All"), 13, WC.blue, true, GlanceModifier.clickable(open(ctx, "home"))) }
            ))
            if (docs.isEmpty()) {
                Gap(h = 12)
                T(L("لم تقرأ أي ملف بعد", "Nothing read yet"), 13, WC.sub, modifier = GlanceModifier.fillMaxWidth())
                return@WCard
            }
            fun color(i: Int, e: DocEntry) = ColorProvider(Color(if (e.coverColor != 0) e.coverColor.toLong() and 0xFFFFFFFFL else CoverColors[i % CoverColors.size]))
            fun pages(e: DocEntry) = L("ص ${e.lastPage + 1} من ${e.pageCount}", "p. ${e.lastPage + 1} of ${e.pageCount}")
            fun frac(e: DocEntry) = if (e.pageCount <= 0) 0f else (e.lastPage + 1f) / e.pageCount
            if (sz == Sz.S22 || sz == Sz.S21) {
                val e = docs[0]
                Column(GlanceModifier.fillMaxWidth().defaultWeight().clickable(open(ctx, "doc", e.id)), horizontalAlignment = LocalDir.current.h(Alignment.Start)) {
                    Gap(h = 6)
                    Cover(color(0, e), 40, 52)
                    Gap(h = 6)
                    T(e.name, 14, WC.text, true, GlanceModifier.fillMaxWidth())
                    T(pages(e) + " · " + WidgetData.ago(e.lastOpened), 11, WC.sub, modifier = GlanceModifier.fillMaxWidth())
                    Spacer(GlanceModifier.defaultWeight())
                    Bar(frac(e), WC.blueBar)
                }
            } else {
                // عدد الملفات الذي يتسع للارتفاع الحقيقي (العنوان نحو 34، وكل ملف نحو 56)
                val n = ((inner().second - 34f) / 56f).toInt().coerceIn(1, 4)
                docs.take(n).forEachIndexed { i, e ->
                    if (i > 0) Box(GlanceModifier.fillMaxWidth().height(1.dp).background(WC.divider)) {}
                    DRow(GlanceModifier.fillMaxWidth().padding(vertical = 5.dp).clickable(open(ctx, "doc", e.id)), items = listOf(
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
            }
        }
    }

    @Composable
    private fun Cover(c: ColorProvider, w: Int, h: Int) {
        Box(GlanceModifier.width(w.dp).height(h.dp).background(c).cornerRadius(7.dp).padding(start = 6.dp, end = 6.dp, top = 7.dp)) {
            Box(GlanceModifier.fillMaxWidth().height(8.dp).background(ColorProvider(Color(0xD9FFFFFF))).cornerRadius(2.dp)) {}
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
        val full = size() == Sz.S43
        WCard {
            DRow(GlanceModifier.fillMaxWidth(), items = listOf(
                { Badge(R.drawable.ph_cards, WC.purple, WC.purpleBg, 30, 16) }, { Gap(w = 8) },
                {
                    val subj = r.card?.subject?.takeIf { it.isNotEmpty() }
                    T(L("مراجعة سريعة", "Quick review") + (if (subj != null) " · $subj" else ""), 14, WC.text, true, GlanceModifier.defaultWeight())
                },
                { T("${r.done} / ${r.total}", 12, WC.sub) }
            ))
            Gap(h = 8)
            Bar(if (r.total == 0) 0f else r.done.toFloat() / r.total, WC.blueBar)
            Gap(h = 10)
            val card = r.card
            if (card == null) {
                Box(GlanceModifier.fillMaxWidth().defaultWeight().background(WC.qa).cornerRadius(16.dp).clickable(open(ctx, "review")), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        T(L("أنهيت مراجعة اليوم 🎉", "All done for today"), 15, WC.text, true, align = TextAlign.Center)
                        T(L("أضف بطاقات من الملفات أو من «جديد»", "Add cards from your files or “New”"), 12, WC.sub, align = TextAlign.Center)
                    }
                }
                return@WCard
            }
            val showAnswer = r.shown && full
            // المقاس 4×2: ضغطة تُظهر الجواب مكان السؤال، والضغطة التالية تفتح المراجعة في التطبيق
            val answerOnly = r.shown && !full
            Box(
                GlanceModifier.fillMaxWidth().defaultWeight().background(WC.qa).cornerRadius(16.dp).padding(10.dp)
                    .clickable(if (answerOnly) open(ctx, "review") else actionRunCallback<RevealCardAction>()),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
                    if (answerOnly) {
                        T(L("الجواب", "Answer"), 12, WC.sub, align = TextAlign.Center)
                        T(card.card.back, 15, WC.blue, true, align = TextAlign.Center, lines = 2)
                        T(L("اضغط لتقييمها في التطبيق", "Tap to rate it in the app"), 11, WC.sub, align = TextAlign.Center)
                        return@Column
                    }
                    T(L("السؤال", "Question"), 12, WC.sub, align = TextAlign.Center)
                    T(card.card.front, 16, WC.text, true, align = TextAlign.Center, lines = if (showAnswer) 2 else 3)
                    if (showAnswer) {
                        Gap(h = 6)
                        Box(GlanceModifier.width(160.dp).height(1.dp).background(WC.divider)) {}
                        Gap(h = 6)
                        T(L("الجواب", "Answer"), 12, WC.sub, align = TextAlign.Center)
                        T(card.card.back, 14, WC.blue, true, align = TextAlign.Center, lines = 3)
                    } else {
                        Gap(h = 6)
                        T(L("اضغط لإظهار الجواب", "Tap to show the answer"), 12, WC.blue, true, align = TextAlign.Center)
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
                            GlanceModifier.defaultWeight().background(b.bg).cornerRadius(12.dp).padding(vertical = 5.dp)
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
        p.edit().putString("wg_rev_id", card.card.id).putBoolean("wg_rev_show", true).apply()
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
            .apply()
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
        val wide = size() == Sz.S42 || size() == Sz.S43
        val (iw, ih) = inner()
        // حجم المربع حسب الارتفاع المتاح (7 أيام)، ثم عدد الأسابيع الذي يتسع للعرض
        val gap = 4f
        val cell = ((ih - 40f - 6 * gap) / 7f).coerceIn(6f, 13f)
        val weeks = ((iw + gap) / (cell + gap)).toInt().coerceIn(5, 26)
        WCard(onClick = open(ctx, "home")) {
            DRow(GlanceModifier.fillMaxWidth(), items = listOf(
                { Badge(R.drawable.wg_flame, WC.fire, WC.fireBg, 30, 15) }, { Gap(w = 8) },
                { T(L("${h.streak} ${WidgetData.daysWord(h.streak.toLong())} متتالية", "${h.streak}-day streak"), 14, WC.text, true, GlanceModifier.defaultWeight()) },
                { if (wide) T(WidgetData.short(h.week) + L(" هذا الأسبوع", " this week"), 12, WC.blue, true) }
            ))
            Spacer(GlanceModifier.defaultWeight())
            Box(GlanceModifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Image(ImageProvider(WidgetData.heatmap(ctx, h.stats, h.goal, weeks, cell, gap)), L("خريطة الدراسة", "Study map"))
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
        val wide = size() == Sz.S42 || size() == Sz.S43
        val max = subs.maxOfOrNull { it.second }?.coerceAtLeast(1L) ?: 1L
        WCard(onClick = open(ctx, "home")) {
            DRow(GlanceModifier.fillMaxWidth(), items = listOf(
                { T(L("المواد هذا الشهر", "Subjects this month"), 14, WC.text, true, GlanceModifier.defaultWeight()) },
                { if (wide) T(WidgetData.longDate(LocalDate.now()).substringAfterLast(' '), 12, WC.sub) }
            ))
            if (subs.isEmpty()) {
                Gap(h = 12)
                T(L("لا وقت دراسة مسجل هذا الشهر", "No study time this month"), 12, WC.sub, modifier = GlanceModifier.fillMaxWidth())
                return@WCard
            }
            subs.take(if (wide) 4 else 3).forEachIndexed { i, (name, ms) ->
                val c = ColorProvider(WC.subjects[i % WC.subjects.size])
                val frac = ms.toFloat() / max
                if (wide) {
                    Gap(h = 10)
                    DRow(GlanceModifier.fillMaxWidth(), items = listOf(
                        { Box(GlanceModifier.size(12.dp).background(c).cornerRadius(4.dp)) {} }, { Gap(w = 10) },
                        { T(name, 13, WC.text, true, GlanceModifier.width(64.dp)) }, { Gap(w = 6) },
                        { Bar(frac, c, 6, GlanceModifier.defaultWeight()) }, { Gap(w = 10) },
                        { T(WidgetData.short(ms), 13, WC.blue, true, GlanceModifier.width(62.dp)) }
                    ))
                } else {
                    Gap(h = 8)
                    DRow(GlanceModifier.fillMaxWidth(), items = listOf(
                        { T(name, 12, WC.text, modifier = GlanceModifier.defaultWeight()) },
                        { T(WidgetData.short(ms), 12, WC.blue, true) }
                    ))
                    Gap(h = 3)
                    Bar(frac, c, 5)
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
        ids.forEach { id -> try { w.update(app, gm.getGlanceIdBy(id)) } catch (_: Throwable) {} }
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
