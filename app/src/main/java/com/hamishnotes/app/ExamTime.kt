package com.hamishnotes.app

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

// ---------------------------------------------------------------- كم بقي على الامتحان

/**
 * ما بقي على الامتحان. بلا ساعة ([timed] = false): أيام التقويم حتى نهاية يوم الامتحان.
 * ومع الساعة: أيام كاملة وساعات ودقائق حتى ساعته، ثم [done] إلى نهاية اليوم نفسه.
 */
data class ExamLeft(val days: Long, val hours: Int = 0, val minutes: Int = 0, val timed: Boolean = false, val done: Boolean = false)

/** [minute]: دقيقة اليوم (14:00 = 840) أو null. يعيد null إن مضى يوم الامتحان. */
fun examLeft(day: Long, minute: Int?, now: LocalDateTime): ExamLeft? {
    val days = day - now.toLocalDate().toEpochDay()
    if (days < 0) return null
    if (minute == null) return ExamLeft(days)
    val left = ChronoUnit.MINUTES.between(now.truncatedTo(ChronoUnit.MINUTES), LocalDate.ofEpochDay(day).atTime(minute / 60, minute % 60))
    if (left <= 0) return ExamLeft(0, timed = true, done = true)
    return ExamLeft(left / 1440, (left % 1440 / 60).toInt(), (left % 60).toInt(), timed = true)
}

/** أقرب امتحان لم يبدأ بعد من المحفوظ (للويدجت والتذكير). */
data class NextExam(val subject: String, val day: Long, val minute: Int?, val left: ExamLeft)

fun nextExam(prefs: SharedPreferences, now: LocalDateTime = LocalDateTime.now()): NextExam? = try {
    val dates = org.json.JSONObject(prefs.getString("exam_dates", "{}") ?: "{}")
    val times = org.json.JSONObject(prefs.getString("exam_times", "{}") ?: "{}")
    dates.keys().asSequence().mapNotNull { k ->
        val day = dates.getLong(k)
        val minute = times.optInt(k, -1).takeIf { it in 0..1439 }
        examLeft(day, minute, now)?.takeIf { !it.done }?.let { NextExam(k, day, minute, it) }
    }.minWithOrNull(compareBy({ it.day }, { it.minute ?: 0 }))
} catch (t: Throwable) {
    null
}

/** «14:00» أو «2:00 PM» حسب إعداد الجهاز. */
fun clockText(minute: Int, h24: Boolean): String {
    val m = (minute % 60).toString().padStart(2, '0')
    val h = minute / 60
    if (h24) return "$h:$m"
    return "${if (h % 12 == 0) 12 else h % 12}:$m ${if (h < 12) L("ص", "AM") else L("م", "PM")}"
}

fun clockText(ctx: Context, minute: Int): String = clockText(minute, android.text.format.DateFormat.is24HourFormat(ctx))

/** أقصر صورة لشارة القائمة الجانبية: 5d ثم 4h ثم 25m ثم Done. */
fun examShort(x: ExamLeft): String = when {
    x.done -> L("انتهى", "Done")
    !x.timed && x.days == 0L -> L("اليوم", "Today")
    !x.timed && x.days == 1L -> L("غدًا", "1d")
    x.days > 0 -> L("${x.days} ي", "{1}d", x.days)
    x.hours > 0 -> L("${x.hours} س", "{1}h", x.hours)
    else -> L("${x.minutes} د", "{1}m", x.minutes)
}

/** «الامتحان بعد 5 أيام و4 س» في الموضوع وقائمته. */
fun examLabel(x: ExamLeft): String = when {
    x.done -> L("انتهى الامتحان", "Exam done")
    !x.timed -> when (x.days) {
        0L -> L("الامتحان اليوم", "Exam today")
        1L -> L("الامتحان غدًا", "Exam tomorrow")
        else -> L("الامتحان بعد ${x.days} يومًا", "Exam in {1} days", x.days)
    }
    x.days > 0 && x.hours > 0 -> L("الامتحان بعد ${arDays(x.days)} و${x.hours} س", "Exam in {1} {1|day|days} {2} h", x.days, x.hours)
    x.days > 0 -> L("الامتحان بعد ${arDays(x.days)}", "Exam in {1} {1|day|days}", x.days)
    x.hours > 0 && x.minutes > 0 -> L("الامتحان بعد ${x.hours} س و${x.minutes} د", "Exam in {1} h {2} min", x.hours, x.minutes)
    x.hours > 0 -> L("الامتحان بعد ${x.hours} س", "Exam in {1} h", x.hours)
    else -> L("الامتحان بعد ${x.minutes} د", "Exam in {1} min", x.minutes)
}

private fun arDays(n: Long) = when (n) {
    1L -> "يوم"
    2L -> "يومين"
    in 3L..10L -> "$n أيام"
    else -> "$n يومًا"
}

/** «Tue, 5 Jan · 14:00»، وفي اليومين الأخيرين «Tomorrow · 9:00» و«Today · 14:00». */
fun examDateLabel(day: Long, minute: Int?, now: LocalDateTime, h24: Boolean): String {
    val x = examLeft(day, minute, now)
    if (x == null || x.done) return L("انتهى الامتحان", "Exam done")
    val date = LocalDate.ofEpochDay(day)
    val away = day - now.toLocalDate().toEpochDay()
    // بلا ساعة: «الامتحان اليوم» أوضح من «اليوم» وحدها
    if (minute == null && away <= 1) return examLabel(x)
    val d = when (away) {
        0L -> L("اليوم", "Today")
        1L -> L("غدًا", "Tomorrow")
        else -> date.format(DateTimeFormatter.ofPattern(if (I18n.english) "EEE, d MMM" else "EEEE d MMMM", I18n.locale))
    }
    return if (minute == null) d else "$d · ${clockText(minute, h24)}"
}

/** الوقت الآن بالدقائق لعدّادات الامتحان: تتحرك مرة في الدقيقة، والمكتبة وحدها تحرّكها وهي ظاهرة. */
object ExamClock {
    var now by mutableStateOf(LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES))
        private set

    fun tick() { now = LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES) }

    @Composable
    fun Run() {
        val owner = LocalLifecycleOwner.current
        LaunchedEffect(owner) {
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    tick()
                    delay(60_000L - System.currentTimeMillis() % 60_000L + 20L)
                }
            }
        }
    }
}

/** ما بقي على امتحان الموضوع، يُعاد رسم من يقرؤه حين يتغير فقط. */
@Composable
internal fun examLeftOf(folder: String): ExamLeft? {
    val c = AppController
    return remember(folder) { derivedStateOf { c.examLeft(folder) } }.value
}

/** نص الموعد في الموضوع وقائمته: ما بقي، أو الموعد نفسه، كما اختار المستخدم. */
@Composable
internal fun examPill(folder: String): String? {
    val c = AppController
    val ctx = LocalContext.current
    return remember(folder) {
        derivedStateOf {
            val s = subjectOf(folder)
            val left = c.examLeft(s)
            if (left == null) null
            else if (c.examShowDate) examDateLabel(c.examDates[s]!!, c.examTimes[s], ExamClock.now, android.text.format.DateFormat.is24HourFormat(ctx))
            else examLabel(left)
        }
    }.value
}

// ---------------------------------------------------------------- نافذة الموعد

private val WHEEL_ROW = 34.dp
private const val WHEEL_STEP = 5

/** موعد امتحان الموضوع: تقويم الشهر، والساعة (اختيارية)، وما يظهر في الموضوع. */
@Composable
fun ExamDateDialog(folder: String, onDismiss: () -> Unit) {
    val c = AppController
    val ctx = LocalContext.current
    val h24 = remember { android.text.format.DateFormat.is24HourFormat(ctx) }
    val today = remember { LocalDate.now() }
    var day by remember { mutableStateOf(c.examDates[folder]?.let { LocalDate.ofEpochDay(it) }?.takeIf { !it.isBefore(today) } ?: today.plusWeeks(2)) }
    var minute by remember { mutableStateOf(c.examTimes[folder]) }
    var showDate by remember { mutableStateOf(c.examShowDate) }
    var month by remember { mutableStateOf(YearMonth.from(day)) }
    var wheel by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = { if (wheel) wheel = false else onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val shape = RoundedCornerShape(22.dp)
        Box(
            Modifier.padding(vertical = 12.dp).width(332.dp).shadow(18.dp, shape).clip(shape).background(DlgColors.card)
                .border(1.dp, DlgColors.border, shape).verticalScroll(rememberScrollState())
        ) {
            Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PhIcon(R.drawable.ph_timer, DlgColors.icon, 22.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        L("امتحان $folder", "{1} exam", folder), fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = DlgColors.text,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier.size(28.dp).clip(CircleShape).background(DlgColors.secondary).clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) { PhIcon(R.drawable.ph_close, DlgColors.sub, 14.dp, L("إغلاق", "Close")) }
                }
                Spacer(Modifier.height(8.dp))
                MonthCalendar(month, day, today, { month = it }) { day = it }
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(DlgColors.border))
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ExamTimeButton(minute, h24, wheel, Modifier.width(if (h24 || minute == null) 116.dp else 132.dp)) {
                        if (minute == null) minute = 9 * 60
                        wheel = true
                    }
                    ExamShowChoice(showDate, Modifier.weight(1f)) { showDate = it }
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (c.examDates.containsKey(folder)) Box(
                        Modifier.width(44.dp).height(42.dp).clip(RoundedCornerShape(13.dp)).background(DlgColors.secondary)
                            .clickable { c.setExamDate(folder, null); onDismiss() },
                        contentAlignment = Alignment.Center
                    ) { PhIcon(R.drawable.ph_trash, DlgColors.danger, 19.dp, L("حذف الموعد", "Remove date")) }
                    Box(
                        Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(13.dp)).background(DlgColors.primary).clickable {
                            c.chooseExamShowDate(showDate)
                            c.setExamDate(folder, day.toEpochDay(), minute)
                            onDismiss()
                        },
                        contentAlignment = Alignment.Center
                    ) { Text(L("حفظ", "Save"), fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = Color.White) }
                }
            }
            // الضغط خارج العجلة يغلقها وحدها
            if (wheel) Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { wheel = false } })
            AnimatedVisibility(
                wheel, enter = fadeIn(tween(140)), exit = fadeOut(tween(110)),
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 20.dp, bottom = 122.dp)
            ) {
                TimeWheel(minute ?: 9 * 60, h24, { minute = it }) { minute = null; wheel = false }
            }
        }
    }
}

/** أول أيام الأسبوع في التقويم. */
internal fun weekStart(): DayOfWeek = when (I18n.lang) {
    "de", "es", "fr", "tr" -> DayOfWeek.MONDAY
    else -> DayOfWeek.SUNDAY
}

@Composable
private fun MonthCalendar(month: YearMonth, day: LocalDate, today: LocalDate, onMonth: (YearMonth) -> Unit, onPick: (LocalDate) -> Unit) {
    val first = weekStart()
    val canBack = month > YearMonth.from(today)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            month.format(DateTimeFormatter.ofPattern("LLLL yyyy", I18n.locale)).replaceFirstChar { it.titlecase(I18n.locale) },
            fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = DlgColors.text, modifier = Modifier.weight(1f).padding(start = 4.dp)
        )
        MonthArrow(back = true, canBack) { onMonth(month.minusMonths(1)) }
        MonthArrow(back = false, true) { onMonth(month.plusMonths(1)) }
    }
    Row(Modifier.fillMaxWidth().height(22.dp), verticalAlignment = Alignment.CenterVertically) {
        for (i in 0L..6L) Text(
            first.plus(i).getDisplayName(TextStyle.NARROW_STANDALONE, I18n.locale), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = DlgColors.sub,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.weight(1f)
        )
    }
    val skip = (month.atDay(1).dayOfWeek.value - first.value + 7) % 7
    val todayColor = if (ThemeState.light) Color(0xFF0E52B4) else Color(0xFF9CC3FF)
    // ستة صفوف دائمًا كي لا يتغير طول النافذة بين الشهور
    for (r in 0..5) Row(Modifier.fillMaxWidth().height(30.dp)) {
        for (q in 0..6) {
            val n = r * 7 + q - skip + 1
            Box(Modifier.weight(1f).height(30.dp), contentAlignment = Alignment.Center) {
                if (n in 1..month.lengthOfMonth()) {
                    val d = month.atDay(n)
                    val on = d == day
                    val past = d.isBefore(today)
                    Box(
                        Modifier.size(29.dp).clip(CircleShape).background(if (on) DlgColors.primary else Color.Transparent)
                            .clickable(enabled = !past) { onPick(d) }.semantics { selected = on },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "$n", fontSize = 13.5.sp, fontWeight = if (on || d == today) FontWeight.Bold else FontWeight.Normal,
                            color = if (on) Color.White else if (past) DlgColors.sub.copy(alpha = 0.45f) else if (d == today) todayColor else DlgColors.text
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthArrow(back: Boolean, enabled: Boolean, onClick: () -> Unit) {
    // السهم المتاح (caret_down) مُدارًا: ‹ و› حسب اتجاه الواجهة
    val left = back == (LocalLayoutDirection.current == LayoutDirection.Ltr)
    Box(Modifier.size(34.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        PhIcon(
            R.drawable.ph_caret_down, if (enabled) DlgColors.icon else DlgColors.sub.copy(alpha = 0.4f), 18.dp,
            if (back) L("الشهر السابق", "Previous month") else L("الشهر التالي", "Next month"),
            Modifier.graphicsLayer { rotationZ = if (left) 90f else -90f }
        )
    }
}

@Composable
private fun ExamTimeButton(minute: Int?, h24: Boolean, open: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val tint = if (ThemeState.light) Color(0xFFDCE8FB) else Color(0xFF1B2F55)
    val onTint = if (ThemeState.light) Color(0xFF0E52B4) else Color(0xFF9CC3FF)
    val name = L("ساعة الامتحان", "Exam time")
    Row(
        modifier.height(44.dp).clip(shape).background(if (open) tint else DlgColors.field)
            .border(if (open) 2.dp else 1.dp, if (open) DlgColors.primary else DlgColors.fieldBorder, shape)
            .clickable(onClick = onClick).semantics { contentDescription = name }.padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PhIcon(R.drawable.ph_clock, if (open) onTint else DlgColors.icon, 20.dp)
        Spacer(Modifier.width(7.dp))
        if (minute == null) FitText(L("أضف ساعة", "Add time"), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = DlgColors.text)
        else FitText(clockText(minute, h24), fontSize = if (h24) 22.sp else 19.sp, fontWeight = FontWeight.ExtraBold, color = DlgColors.text)
    }
}

/** ما يظهر في الموضوع: ما بقي، أو الموعد. */
@Composable
private fun ExamShowChoice(showDate: Boolean, modifier: Modifier, onPick: (Boolean) -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(modifier.height(44.dp).clip(shape).background(DlgColors.field).border(1.dp, DlgColors.fieldBorder, shape).padding(4.dp)) {
        listOf(false to L("كم بقي", "Time left"), true to L("الموعد", "Exam date")).forEach { (v, label) ->
            val on = v == showDate
            Box(
                Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(10.5.dp)).background(if (on) DlgColors.primary else Color.Transparent)
                    .clickable { onPick(v) }.semantics { selected = on }.padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                FitText(label, fontSize = 12.5.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, color = if (on) Color.White else DlgColors.text)
            }
        }
    }
}

/** عجلة صغيرة فوق زر الساعة: ساعة ودقيقة (كل خمس دقائق)، و«بلا ساعة». */
@Composable
private fun TimeWheel(minute: Int, h24: Boolean, onChange: (Int) -> Unit, onNone: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    val tint = if (ThemeState.light) Color(0xFFDCE8FB) else Color(0xFF1B2F55)
    var h by remember { mutableIntStateOf(minute / 60) }
    var m by remember { mutableIntStateOf(minute % 60 / WHEEL_STEP) }
    fun send() = onChange(h * 60 + m * WHEEL_STEP)
    // الساعة قبل الدقيقة من اليسار في كل اللغات
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(
            Modifier.width(if (h24) 150.dp else 204.dp).shadow(12.dp, shape).clip(shape)
                .background(if (ThemeState.light) Color.White else Color(0xFF23272F)).border(1.dp, DlgColors.fieldBorder, shape)
                .pointerInput(Unit) { detectTapGestures { } }.testTag("examWheel")
        ) {
            Box(Modifier.fillMaxWidth().padding(top = 8.dp).height(WHEEL_ROW * 3), contentAlignment = Alignment.Center) {
                Box(Modifier.padding(horizontal = 7.dp).fillMaxWidth().height(WHEEL_ROW).clip(RoundedCornerShape(10.dp)).background(tint))
                Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (h24) WheelColumn(remember { List(24) { it.toString().padStart(2, '0') } }, h, Modifier.weight(1f)) { h = it; send() }
                    else WheelColumn(remember { List(12) { if (it == 0) "12" else "$it" } }, h % 12, Modifier.weight(1f)) { h = h / 12 * 12 + it; send() }
                    Text(":", fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = DlgColors.text)
                    WheelColumn(remember { List(60 / WHEEL_STEP) { (it * WHEEL_STEP).toString().padStart(2, '0') } }, m, Modifier.weight(1f)) { m = it; send() }
                    if (!h24) WheelColumn(listOf(L("ص", "AM"), L("م", "PM")), h / 12, Modifier.weight(1f)) { h = it * 12 + h % 12; send() }
                }
            }
            Box(Modifier.padding(horizontal = 12.dp).fillMaxWidth().height(1.dp).background(DlgColors.fieldBorder))
            Box(Modifier.fillMaxWidth().height(40.dp).clickable(onClick = onNone), contentAlignment = Alignment.Center) {
                Text(
                    L("بلا ساعة", "No time"), fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    color = if (ThemeState.light) Color(0xFF0E52B4) else Color(0xFF9CC3FF)
                )
            }
        }
    }
}

@Composable
private fun WheelColumn(items: List<String>, at: Int, modifier: Modifier, onPick: (Int) -> Unit) {
    val state = rememberLazyListState(at)
    val scope = rememberCoroutineScope()
    val pick by rememberUpdatedState(onPick)
    val mid = remember(state) {
        derivedStateOf {
            val row = state.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: 1
            (state.firstVisibleItemIndex + if (state.firstVisibleItemScrollOffset > row / 2) 1 else 0).coerceIn(items.indices)
        }
    }
    LaunchedEffect(state) {
        var last = at
        snapshotFlow { mid.value }.collect { if (it != last) { last = it; pick(it) } }
    }
    LazyColumn(
        modifier.height(WHEEL_ROW * 3), state = state, contentPadding = PaddingValues(vertical = WHEEL_ROW),
        flingBehavior = rememberSnapFlingBehavior(state)
    ) {
        items(items.size) { i ->
            val on by remember(i) { derivedStateOf { mid.value == i } }
            Box(
                Modifier.fillMaxWidth().height(WHEEL_ROW).clickable(
                    remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null
                ) { scope.launch { state.animateScrollToItem(i) } },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    items[i], fontSize = if (on) 19.sp else 14.5.sp, maxLines = 1,
                    fontWeight = if (on) FontWeight.ExtraBold else FontWeight.Normal, color = if (on) DlgColors.text else DlgColors.sub
                )
            }
        }
    }
}
