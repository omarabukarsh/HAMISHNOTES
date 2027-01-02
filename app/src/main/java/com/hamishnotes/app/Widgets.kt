package com.hamishnotes.app

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionSendBroadcast
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

    /** الحجم الحقيقي للويدجت على الشاشة بوحدة dp. */
    fun real(w: Float, h: Float): DpSize {
        if (!huawei) return DpSize(w.dp, h.dp)
        val wi = HW_W.indexOfLast { w >= it - 0.5f }.coerceAtLeast(0)
        val hi = HW_H.indexOfLast { h >= it - 0.5f }.coerceAtLeast(0)
        return DpSize(REAL_W[wi].dp, REAL_H[hi].dp)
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
            // يُعرف المقاس فيظهر تصميمه الثابت
            val s = LocalSize.current.let { WSize.real(it.width.value, it.height.value) }
            val rtl = !I18n.english
            val sysRtl = context.resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL
            Draw(context, Wg(context, boardFor(s.width.value, s.height.value), s.width.value, s.height.value, rtl, rtl != sysRtl), data)
        }
    }

    abstract fun load(ctx: Context): Any?

    @Composable
    internal abstract fun Draw(ctx: Context, g: Wg, data: Any?)
}

// ======================================================================
// الويدجيز: كل واحدة تقرأ بياناتها، ورسمها في WidgetUi.kt
// ======================================================================

/** 1. الهدف اليومي (يحل محل الويدجت القديمة: StudyWidget). */
class GoalWidget : BaseWidget() {
    override fun load(ctx: Context): Any = WidgetData.study(ctx)

    @Composable
    override fun Draw(ctx: Context, g: Wg, data: Any?) = GoalFace(g, data as WStudy, open(ctx, "last"))
}

/** الاسم القديم للمستقبِل: الويدجت المثبتة سابقًا على الشاشة تتحول تلقائيًا إلى «الهدف اليومي». */
class StudyWidget : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = GoalWidget()
}

/** 2. المؤقت. */
class TimerWidget : BaseWidget() {
    override fun load(ctx: Context): Any {
        val t = WidgetData.timer(ctx)
        val colors = WidgetData.topicColors(ctx)
        return t to WTimer(
            t.phase, t.paused, t.left, if (t.phaseMs <= 0) 0f else (t.left.toFloat() / t.phaseMs).coerceIn(0f, 1f), WidgetData.topicName(t.subject),
            if (t.phase == 2) WGreen else colors(t.subject), WidgetData.clockAt(ctx, t.endsAt), WidgetData.prefs(ctx).getInt("pomo_study", 25)
        )
    }

    @Composable
    override fun Draw(ctx: Context, g: Wg, data: Any?) {
        @Suppress("UNCHECKED_CAST") val d = data as Pair<WidgetData.Timer, WTimer>
        val t = d.second
        // الرسم قد يتأخر عن القراءة: الباقي يُحسب لحظة الرسم كي لا يتأخر العدّ
        val now = if (t.phase == 0 || t.paused) t else WTimer(t.phase, false, d.first.left, t.frac, t.name, t.color, t.ends, t.studyMin)
        TimerFace(
            g, now, open(ctx, if (t.phase == 0) "timer" else "home"),
            timerAction(ctx, if (t.paused) StudyTimer.A_RESUME else StudyTimer.A_PAUSE), timerAction(ctx, StudyTimer.A_END)
        )
    }
}

/** 3. البطاقات المستحقة. */
class CardsWidget : BaseWidget() {
    override fun load(ctx: Context): Any {
        val due = try { WidgetData.due(ctx) } catch (_: Throwable) { emptyList() }
        val colors = WidgetData.topicColors(ctx)
        return WDue(due.size, due.groupingBy { it.subject }.eachCount().entries.sortedByDescending { it.value }.map { Triple(WidgetData.topicName(it.key), colors(it.key), it.value) })
    }

    @Composable
    override fun Draw(ctx: Context, g: Wg, data: Any?) { val d = data as WDue; CardsFace(g, d, open(ctx, if (d.n > 0) "review" else "card")) }
}

/** 4. امتحان قريب. */
class ExamWidget : BaseWidget() {
    override fun load(ctx: Context): Any = WidgetData.exam(ctx) to ExamPhoto.load(ctx)

    @Composable
    override fun Draw(ctx: Context, g: Wg, data: Any?) {
        val (e, photo) = data as Pair<*, *>
        ExamFace(g, e as WExam?, photo as android.graphics.Bitmap?, open(ctx, "home"))
    }
}

/** 5. الاختصارات. */
class QuickWidget : BaseWidget() {
    override fun load(ctx: Context): Any? = null

    @Composable
    override fun Draw(ctx: Context, g: Wg, data: Any?) = QuickFace(g) { open(ctx, it) }
}

/** 6. السلسلة. */
class StreakWidget : BaseWidget() {
    override fun load(ctx: Context): Any = WidgetData.study(ctx)

    @Composable
    override fun Draw(ctx: Context, g: Wg, data: Any?) = StreakFace(g, data as WStudy, open(ctx, "home"))
}

/** 7. وقت الأسبوع. */
class WeekWidget : BaseWidget() {
    override fun load(ctx: Context): Any = WidgetData.study(ctx)

    @Composable
    override fun Draw(ctx: Context, g: Wg, data: Any?) = WeekFace(g, data as WStudy, open(ctx, "home"))
}

/** 8. آخر ما قرأت. */
class RecentWidget : BaseWidget() {
    override fun load(ctx: Context): Any {
        val colors = WidgetData.topicColors(ctx)
        return WidgetData.recents(WidgetData.library(ctx), 3).map { WFile(it.id, it.name, colors(subjectOf(it.folder)), it.lastPage + 1, it.pageCount) }
    }

    @Composable
    override fun Draw(ctx: Context, g: Wg, data: Any?) {
        @Suppress("UNCHECKED_CAST") val docs = data as List<WFile>
        RecentFace(g, docs, open(ctx, "home")) { open(ctx, "doc", it) }
    }
}

/** 9. مراجعة سريعة. */
class ReviewWidget : BaseWidget() {
    override fun load(ctx: Context): Any? {
        val p = WidgetData.prefs(ctx)
        val due = try { WidgetData.due(ctx) } catch (_: Throwable) { emptyList() }
        val done = WidgetData.reviewedToday(ctx)
        val cur = p.getString("wg_rev_id", null)
        val card = due.firstOrNull { it.card.id == cur } ?: due.firstOrNull() ?: return null
        return WReview(
            card.card.front, card.card.back, WidgetData.topicColors(ctx)(card.subject), card.card.id == cur && p.getBoolean("wg_rev_show", false),
            done, done + due.size, CardReview.intervals(WidgetData.srs(ctx)[card.card.id])
        )
    }

    @Composable
    override fun Draw(ctx: Context, g: Wg, data: Any?) =
        ReviewFace(g, data as WReview?, open(ctx, "card"), open(ctx, "review"), actionRunCallback<RevealCardAction>()) {
            actionRunCallback<RateCardAction>(actionParametersOf(RateCardAction.KEY to it))
        }
}

/** 10. خريطة الدراسة. */
class HeatWidget : BaseWidget() {
    override fun load(ctx: Context): Any = WidgetData.study(ctx)

    @Composable
    override fun Draw(ctx: Context, g: Wg, data: Any?) = HeatFace(g, data as WStudy, open(ctx, "home"))
}

/** 11. المواضيع هذا الشهر. */
class SubjectsWidget : BaseWidget() {
    override fun load(ctx: Context): Any = WidgetData.study(ctx)

    @Composable
    override fun Draw(ctx: Context, g: Wg, data: Any?) = TopicsFace(g, data as WStudy, open(ctx, "home"), open(ctx, "timer"))
}

/** إظهار الجواب. */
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
        val id = WidgetData.prefs(context).getString("wg_rev_id", null) ?: return
        CardReview.rate(context, id, rating)
        CardReview.keepMark(context, id, rating == 1)
        Widgets.update(context, Widgets.Kind.REVIEW)
        Widgets.update(context, Widgets.Kind.CARDS)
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
