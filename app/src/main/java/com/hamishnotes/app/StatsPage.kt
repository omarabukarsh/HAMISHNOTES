package com.hamishnotes.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.format.TextStyle as NameStyle

/** صفحة إحصاءات الدراسة: تغطي التطبيق كله فوق المكتبة. */
@Composable
fun StatsHost() {
    val c = AppController
    LaunchedEffect(c.activeId) { if (c.activeId != null) c.statsOpen = false }
    AnimatedVisibility(
        c.statsOpen,
        enter = fadeIn(tween(200)) + slideInVertically(tween(300, easing = FastOutSlowInEasing)) { it / 24 },
        exit = fadeOut(tween(160)) + slideOutVertically(tween(200, easing = FastOutSlowInEasing)) { it / 30 }
    ) { StatsPage { c.statsOpen = false } }
}

/** زر Esc في الكيبورد: خطوة واحدة للخلف داخل الصفحة. */
object StatsKeys { var back: (() -> Unit)? = null }

private enum class StatsView { MONTH, DAYS, MONTHS }

private val Smooth = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
private val NoTopicFace = Color(0xFF6B7A90)

internal fun topicColor(subject: String): Color = if (subject.isEmpty()) NoTopicFace else AppController.folderColor(subject).face
private fun topicName(subject: String): String = subject.ifEmpty { L("بدون موضوع", "No topic") }

private val calendarIcon: ImageVector by lazy {
    ImageVector.Builder("calendar", 18.dp, 18.dp, 18f, 18f)
        .addPath(addPathNodes("M4.2,3.2H13.8a2,2 0 0 1 2,2V13.8a2,2 0 0 1 -2,2H4.2a2,2 0 0 1 -2,-2V5.2a2,2 0 0 1 2,-2zM2.5,7H15.5M5.8,1.8V4.4M12.2,1.8V4.4"),
            stroke = SolidColor(Color.Black), strokeLineWidth = 1.4f, strokeLineCap = StrokeCap.Round)
        .build()
}

/** لون الموضوع وحده؛ لا يظهر شكل المجلد في هذه الصفحة. */
@Composable
private fun TopicDot(subject: String, size: Dp) = Box(Modifier.size(size).clip(CircleShape).background(topicColor(subject)))

/** وقت قصير يدخل في خانة اليوم: «2h 5m». */
private fun shortTime(ms: Long): String {
    val m = ms / 60_000L
    return when {
        m < 60 -> L("$m د", "{1}m", m)
        m % 60 == 0L -> L("${m / 60} س", "{1}h", m / 60)
        else -> L("${m / 60}س ${m % 60}د", "{1}h {2}m", m / 60, m % 60)
    }
}

private fun hoursOnly(ms: Long): String = if (ms < 3_600_000L) shortTime(ms) else L("${ms / 3_600_000L} س", "{1} h", ms / 3_600_000L)

private fun daysText(n: Int): String = L(if (n == 1) "يوم واحد" else if (n == 2) "يومان" else if (n in 3..10) "$n أيام" else "$n يومًا", "{1} {1|day|days}", n)

private fun fmt(pattern: String): DateTimeFormatter = DateTimeFormatter.ofPattern(pattern, I18n.locale)
private fun monthName(m: YearMonth, short: Boolean = false): String =
    m.month.getDisplayName(if (short) NameStyle.SHORT_STANDALONE else NameStyle.FULL_STANDALONE, I18n.locale)
private fun dayTitle(d: LocalDate): String = d.format(fmt("EEEE d"))

private fun List<TopicTime>.segments(): List<Pair<Color, Long>> = sortedByDescending { it.total }.map { topicColor(it.subject) to it.total }

// ---------------------------------------------------------------- الرسم

/** مستطيلات المواضيع فوق بعضها: الأكبر في الأسفل، وبينها فراغ. */
private fun DrawScope.drawBlocks(area: Rect, segs: List<Pair<Color, Long>>, frac: Float, gap: Float, radius: Float, alpha: Float = 1f, each: ((Int, Rect) -> Unit)? = null) {
    val total = segs.sumOf { it.second }
    if (total <= 0L || frac <= 0f) return
    val h = area.height * frac
    val least = 3.dp.toPx()
    // الفراغات تُطرح من الارتفاع، فلا يزيد العمود بعدد مواضيعه
    val room = (h - gap * (segs.size - 1)).coerceAtLeast(least * segs.size)
    var y = area.bottom
    segs.forEachIndexed { i, (color, ms) ->
        val bh = (room * (ms.toFloat() / total)).coerceAtLeast(least)
        val top = (y - bh).coerceAtLeast(area.top)
        if (y - top > 0.5f) {
            val r = minOf(radius, (y - top) / 2f)
            drawRoundRect(color, Offset(area.left, top), Size(area.width, y - top), CornerRadius(r), alpha = alpha)
            each?.invoke(i, Rect(area.left, top, area.right, y))
        }
        y = top - gap
    }
}

/** زوايا أجزاء الحلقة: الجزء الصغير يأخذ على الأقل [least] درجة كي لا يلمس جاره، ويُخصم ذلك من الأجزاء الكبيرة. */
internal fun ringSweeps(shares: List<Float>, least: Float): List<Float> {
    val min = minOf(least, 360f / shares.size)
    val small = BooleanArray(shares.size)
    while (true) {
        val left = 360f - small.count { it } * min
        val sum = shares.filterIndexed { i, _ -> !small[i] }.sum().coerceAtLeast(1e-6f)
        val out = shares.mapIndexed { i, s -> if (small[i]) min else left * s / sum }
        val next = out.indices.filter { !small[it] && out[it] < min - 0.001f }
        if (next.isEmpty()) return out
        next.forEach { small[it] = true }
    }
}

/** حلقة المواضيع ومجموع وقتها في وسطها. */
@Composable
private fun Donut(r: StudyReport, size: Dp, grow: State<Float>) {
    val sum = r.topics.sumOf { it.total }.coerceAtLeast(1L)
    val parts = r.topics.map { topicColor(it.subject) to it.total.toFloat() / sum }
    val track = Lib.line
    Box(Modifier.size(size).semantics { contentDescription = formatReading(r.total) }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = this.size.width * 0.115f
            val radius = this.size.width / 2f - w / 2f - 1f
            val at = Offset(center.x - radius, center.y - radius)
            val box = Size(radius * 2, radius * 2)
            if (parts.isEmpty()) { drawCircle(track, radius, style = Stroke(w)); return@Canvas }
            if (parts.size == 1) { drawArc(parts[0].first, -90f, 360f * grow.value, false, at, box, style = Stroke(w, cap = StrokeCap.Round)); return@Canvas }
            // نهايات مستديرة: تُحجز لها مسافتها كي لا تلمس الجزء المجاور
            val cap = Math.toDegrees((w / 2f / radius).toDouble()).toFloat()
            val gap = Math.toDegrees(0.045).toFloat()
            val sweeps = ringSweeps(parts.map { it.second }, 2 * cap + gap + 0.6f)
            val shown = -90f + 360f * grow.value
            var a = -90f
            parts.forEachIndexed { i, (color, _) ->
                val start = a + cap + gap / 2
                val end = minOf(a + sweeps[i] - cap - gap / 2, shown - cap)
                if (end > start || shown >= a + sweeps[i])
                    drawArc(color, start, (end - start).coerceAtLeast(0.6f), false, at, box, style = Stroke(w, cap = StrokeCap.Round))
                a += sweeps[i]
            }
        }
        val k = size.value / 190f
        val m = r.total / 60_000L
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val big = if (m >= 60) L("${m / 60} س", "{1} h", m / 60) else L("$m د", "{1} min", m)
            Text(big, fontFamily = Fonts.Display, fontWeight = FontWeight.Bold, fontSize = ((if (m >= 6000) 30 else 34) * k).sp, lineHeight = (38 * k).sp, color = Lib.text, maxLines = 1)
            if (m >= 60 && m % 60 > 0) Text(
                L("${m % 60} د", "{1} min", m % 60), fontSize = maxOf(12f, 17 * k).sp, lineHeight = maxOf(15f, 21 * k).sp,
                fontWeight = FontWeight.Bold, color = Lib.muted, maxLines = 1
            )
        }
    }
}

// ---------------------------------------------------------------- الصفحة

/** اليوم المفتوح ومكان خانته في الشهر (تكبر منه وتعود إليه). */
private class OpenDay(val date: LocalDate, val from: Rect)

@Stable
private class StatsSizes(val w: Dp) {
    val wide = w >= 840.dp
    val phone = w < 600.dp
    val pad = if (phone) 18.dp else 28.dp
    val gap = if (phone) 6.dp else 8.dp
    val donut = if (w >= 1050.dp) 188.dp else if (wide) 150.dp else if (phone) 122.dp else 168.dp
    val percent = !phone && (!wide || w >= 1050.dp)
    val strip = if (wide) 34.dp else if (phone) 22.dp else 28.dp
    val inset = if (phone) 5.dp else 7.dp
    val blockGap = if (phone) 2.dp else 3.dp
    val blockRadius = if (phone) 3.dp else 6.dp
    val number = if (wide) 16.sp else 14.sp
}

@Composable
private fun StatsPage(onClose: () -> Unit) {
    val c = AppController
    val today = LocalDate.now()
    val goalMs = c.goalMinutes * 60_000L
    val log by remember { derivedStateOf { StudyLog(c.stats.toMap(), c.library.toList(), c.studyMin) } }

    var view by remember { mutableStateOf(StatsView.MONTH) }
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    var year by remember { mutableStateOf(today.year) }
    var pickedDays by remember { mutableStateOf(emptySet<LocalDate>()) }
    var pickedMonths by remember { mutableStateOf(setOf(YearMonth.from(today))) }
    var editGoal by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    var opened by remember { mutableStateOf<OpenDay?>(null) }
    val open = remember { Animatable(0f) }
    fun openDay(d: OpenDay) {
        if (opened != null) return
        opened = d
        scope.launch { open.snapTo(0f); open.animateTo(1f, tween(620, easing = LinearEasing)) }
    }
    fun closeDay() {
        scope.launch { open.animateTo(0f, tween(480, easing = LinearEasing)); opened = null }
    }
    fun back() {
        when {
            opened != null -> closeDay()
            view != StatsView.MONTH -> { view = StatsView.MONTH; pickedDays = emptySet() }
            else -> onClose()
        }
    }
    val goBack by rememberUpdatedState(::back)
    BackHandler { goBack() }
    DisposableEffect(Unit) {
        val f = { goBack() }
        StatsKeys.back = f
        onDispose { if (StatsKeys.back === f) StatsKeys.back = null }
    }

    // الألوان ترتفع يومًا بعد يوم، والحلقة تكتمل معها
    val rise = remember { Animatable(0f) }
    LaunchedEffect(view, if (view == StatsView.MONTHS) year else month) { rise.snapTo(0f); rise.animateTo(1f, tween(1100, easing = LinearEasing)) }
    val riseState = rise.asState()
    val ring = remember { derivedStateOf { Smooth.transform((rise.value * 1.6f).coerceIn(0f, 1f)) } }

    BoxWithConstraints(
        Modifier.fillMaxSize().background(systemBarColor(ThemeState.light))
            .clickable(remember { MutableInteractionSource() }, null) {}.testTag("stats")
    ) {
        val sz = remember(maxWidth) { StatsSizes(maxWidth) }
        val corner = if (sz.phone) 16.dp else 22.dp
        Column(
            Modifier.fillMaxSize().padding(top = 5.dp).clip(RoundedCornerShape(topStart = corner, topEnd = corner)).background(Lib.bg)
        ) {
            Header(
                sz, month, view == StatsView.MONTHS, monthsOnly = view == StatsView.MONTHS || !Premium.active, showMonths = Premium.active,
                canNext = month < YearMonth.from(today),
                onBack = { if (opened != null || view != StatsView.MONTH) back() else onClose() },
                onPrev = { if (opened == null) month = month.minusMonths(1) else { closeDay(); month = month.minusMonths(1) } },
                onNext = { if (opened != null) closeDay(); month = month.plusMonths(1) },
                onMonths = {
                    if (opened != null) closeDay()
                    pickedDays = emptySet()
                    if (view == StatsView.MONTHS) view = StatsView.MONTH
                    else { pickedMonths = setOf(month); year = month.year; view = StatsView.MONTHS }
                }
            )
            Box(Modifier.padding(horizontal = sz.pad).fillMaxWidth().height(1.dp).background(Lib.divider))
            if (!Premium.active) FreeStats(log, today, goalMs, sz) { editGoal = true }
            else Body(
                sz, log, view, month, year, today, goalMs, pickedDays, pickedMonths, opened, open.asState(), riseState, ring,
                onDay = ::openDay,
                onToggleDay = { d -> pickedDays = if (d in pickedDays) pickedDays - d else pickedDays + d },
                onSelectMode = { view = StatsView.DAYS },
                onWeek = {
                    var d = today
                    while (d.dayOfWeek != weekStart()) d = d.minusDays(1)
                    month = YearMonth.from(today)
                    pickedDays = (0..ChronoUnit.DAYS.between(d, today)).map { d.plusDays(it) }.toSet()
                },
                onClear = { pickedDays = emptySet(); view = StatsView.MONTH },
                onToggleMonth = { m -> pickedMonths = if (m in pickedMonths) pickedMonths - m else pickedMonths + m },
                onYear = { year = it },
                onAllYear = { pickedMonths = (1..12).map { YearMonth.of(year, it) }.filter { it <= YearMonth.from(today) }.toSet() },
                onGoal = { editGoal = true },
                onCloseDay = ::closeDay
            )
        }
    }
    if (editGoal) GoalDialog(c.goalMinutes, onSave = { c.setGoal(it); editGoal = false }, onDismiss = { editGoal = false })
}

@Composable
private fun Header(
    sz: StatsSizes, month: YearMonth, monthsOn: Boolean, monthsOnly: Boolean, showMonths: Boolean, canNext: Boolean,
    onBack: () -> Unit, onPrev: () -> Unit, onNext: () -> Unit, onMonths: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(start = sz.pad - 11.dp, end = sz.pad, top = if (sz.phone) 12.dp else 18.dp, bottom = if (sz.phone) 10.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        Box(
            Modifier.size(44.dp).pressScale().clip(RoundedCornerShape(12.dp)).clickable(onClick = onBack),
            contentAlignment = Alignment.Center
        ) { PhIcon(R.drawable.ph_arrow_down, Lib.text, if (sz.phone) 20.dp else 22.dp, L("رجوع", "Back"), Modifier.rotate(if (rtl) -90f else 90f)) }
        Spacer(Modifier.width(if (sz.phone) 4.dp else 12.dp))
        Box(Modifier.weight(1f)) {
            UnderlinedTitle(L("إحصاءات الدراسة", "Study stats"), if (sz.wide) 40 else if (sz.phone) 23 else 34)
        }
        Spacer(Modifier.width(8.dp))
        if (!monthsOnly) {
            CaretButton(false, true, L("الشهر السابق", "Previous month"), onClick = onPrev)
            Text(
                monthName(month, sz.phone) + " " + month.year, fontFamily = Fonts.Display, fontWeight = FontWeight.Bold,
                fontSize = if (sz.phone) 14.sp else 16.sp, color = Lib.text, maxLines = 1, modifier = Modifier.padding(horizontal = if (sz.phone) 2.dp else 6.dp)
            )
            CaretButton(true, canNext, L("الشهر التالي", "Next month"), onClick = onNext)
            Spacer(Modifier.width(if (sz.phone) 4.dp else 12.dp))
        }
        if (showMonths) {
            val shape = RoundedCornerShape(50)
            val label = L("الشهور", "Months")
            Row(
                Modifier.height(if (sz.phone) 40.dp else 42.dp).then(if (sz.phone) Modifier.width(40.dp) else Modifier).pressScale(0.95f).clip(shape)
                    .background(if (monthsOn) Lib.accentSoft else Color.Transparent).border(1.dp, if (monthsOn) Lib.accent else Lib.divider, shape)
                    .clickable(onClick = onMonths).semantics { selected = monthsOn; if (sz.phone) contentDescription = label }
                    .padding(horizontal = if (sz.phone) 0.dp else 16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center
            ) {
                androidx.compose.material3.Icon(calendarIcon, null, Modifier.size(18.dp), tint = Lib.accentDeep)
                if (!sz.phone) {
                    Spacer(Modifier.width(8.dp))
                    Text(label, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Lib.accentDeep, maxLines = 1)
                }
            }
        }
    }
}

/** سهم للسابق أو التالي (يتبع اتجاه اللغة). */
@Composable
private fun CaretButton(next: Boolean, enabled: Boolean, desc: String, onClick: () -> Unit) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(
        Modifier.size(38.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center
    ) { PhIcon(R.drawable.ph_caret_down, if (enabled) Lib.text else Lib.divider, 15.dp, desc, Modifier.rotate(if (next != rtl) -90f else 90f)) }
}

@Composable
private fun LinkText(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        text, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Lib.accentDeep, maxLines = 1,
        modifier = modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 8.dp)
    )
}

/** جزء من حركة فتح اليوم: 0 قبل [from] و1 بعد [to]، بتباطؤ ناعم. */
private fun part(t: Float, from: Float, to: Float): Float = Smooth.transform(((t - from) / (to - from)).coerceIn(0f, 1f))

@Composable
private fun Body(
    sz: StatsSizes, log: StudyLog, view: StatsView, month: YearMonth, year: Int, today: LocalDate, goalMs: Long,
    pickedDays: Set<LocalDate>, pickedMonths: Set<YearMonth>, opened: OpenDay?, open: State<Float>, rise: State<Float>, ring: State<Float>,
    onDay: (OpenDay) -> Unit, onToggleDay: (LocalDate) -> Unit, onSelectMode: () -> Unit, onWeek: () -> Unit, onClear: () -> Unit,
    onToggleMonth: (YearMonth) -> Unit, onYear: (Int) -> Unit, onAllYear: () -> Unit, onGoal: () -> Unit, onCloseDay: () -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth
        val h = maxHeight
        // الشاشة العريضة: التقويم 54% من العرض، ومع فتح يوم يضيق إلى 35%
        val calW = if (sz.wide) w * 0.54f else w
        val dayW = if (sz.wide) w * 0.35f else w
        val root = remember { arrayOfNulls<LayoutCoordinates>(1) }
        val first = weekStart()
        val lead = ((month.atDay(1).dayOfWeek.value - first.value) + 7) % 7
        val rows = (lead + month.lengthOfMonth() + 6) / 7
        val select = view == StatsView.DAYS
        // ارتفاع الخانة: يملأ الشهر الشاشة العريضة بلا تمرير ما دام فيها مكان
        val cellH = when {
            sz.wide -> ((h - 34.dp - (if (select) 44.dp else 0.dp) - 60.dp - sz.gap * (rows - 1)) / rows).coerceIn(74.dp, 122.dp)
            sz.phone -> 50.dp
            else -> 78.dp
        }
        val gridH = cellH * rows + sz.gap * (rows - 1)
        val onCell: (LocalDate, LayoutCoordinates) -> Unit = { d, at ->
            if (select) onToggleDay(d) else root[0]?.let { r -> if (at.isAttached) onDay(OpenDay(d, r.localBoundingBoxOf(at, false))) }
        }
        val report = remember(log, view, month, pickedDays, pickedMonths, goalMs) {
            when (view) {
                StatsView.MONTH -> log.report((1..month.lengthOfMonth()).map { month.atDay(it) }, goalMs)
                StatsView.DAYS -> log.report(pickedDays, goalMs)
                StatsView.MONTHS -> log.report(pickedMonths.flatMap { m -> (1..m.lengthOfMonth()).map { m.atDay(it) } }, goalMs)
            }
        }
        val left: @Composable () -> Unit = {
            if (view == StatsView.MONTHS) MonthsGrid(sz, log, year, today, pickedMonths, goalMs, rise, onYear, onAllYear, onToggleMonth)
            else MonthGrid(sz, log, month, today, goalMs, lead, rows, cellH, select, pickedDays, rise, onCell, onSelectMode, onWeek, onClear)
        }
        val covered = opened != null

        Box(Modifier.fillMaxSize().onPlaced { root[0] = it }) {
            // الشهر كله يختفي حين يُفتح يوم
            val away = Modifier.graphicsLayer { alpha = 1f - part(open.value, 0f, 0.45f) }
                .then(if (covered) Modifier.clearAndSetSemantics {} else Modifier)
            if (sz.wide) {
                Box(away.width(calW).fillMaxHeight().verticalScroll(rememberScrollState()).padding(start = sz.pad, end = sz.pad)) { left() }
                Column(
                    away.padding(start = calW).fillMaxSize().verticalScroll(rememberScrollState()).padding(start = sz.pad, end = sz.pad, top = 18.dp, bottom = 24.dp)
                ) {
                    ReportTop(sz, view, report, log, today, goalMs, pickedDays, pickedMonths, ring, onGoal)
                    ReportNumbers(sz, view, report, month, today, title = false)
                }
                val line = Lib.divider
                val dir = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 1f else -1f
                Box(
                    Modifier.offset(x = calW).width(1.dp).fillMaxHeight().padding(bottom = 18.dp)
                        .graphicsLayer {
                            translationX = dir * (calW - dayW).toPx() * part(open.value, 0.05f, 0.85f)
                        }.background(line)
                )
            } else Column(away.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = sz.pad, end = sz.pad, top = 14.dp, bottom = 28.dp)) {
                if (view == StatsView.MONTH) {
                    ReportTop(sz, view, report, log, today, goalMs, pickedDays, pickedMonths, ring, onGoal)
                    Spacer(Modifier.height(10.dp))
                    left()
                } else {
                    left()
                    Spacer(Modifier.height(16.dp))
                    ReportTop(sz, view, report, log, today, goalMs, pickedDays, pickedMonths, ring, onGoal)
                }
                ReportNumbers(sz, view, report, month, today, title = true)
            }

            if (opened != null) key(opened) {
                val one = log.report(opened.date, goalMs)
                val blocker = Modifier.clickable(remember { MutableInteractionSource() }, null) {}
                if (sz.wide) {
                    Box(blocker.fillMaxSize()) {
                        BigDay(sz, opened, one, goalMs, open, Modifier.zIndex(1f).padding(start = sz.pad, top = 34.dp).width(dayW - sz.pad * 2 + 4.dp).height(gridH.coerceAtMost(h - 52.dp)), Offset(sz.pad.value, 34f), w)
                        Column(Modifier.padding(start = dayW).fillMaxSize().verticalScroll(rememberScrollState()).padding(start = sz.pad, end = sz.pad, top = 18.dp, bottom = 24.dp)) {
                            DayDetails(sz, opened.date, one, log, goalMs, open, onCloseDay)
                        }
                    }
                } else Column(blocker.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = sz.pad, end = sz.pad, top = 20.dp, bottom = 28.dp)) {
                    BigDay(sz, opened, one, goalMs, open, Modifier.zIndex(1f).fillMaxWidth().height(if (sz.phone) 170.dp else 210.dp), Offset(sz.pad.value, 20f), w)
                    Spacer(Modifier.height(14.dp))
                    DayDetails(sz, opened.date, one, log, goalMs, open, onCloseDay)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- التقويم

@Composable
private fun MonthGrid(
    sz: StatsSizes, log: StudyLog, month: YearMonth, today: LocalDate, goalMs: Long, lead: Int, rows: Int, cellH: Dp,
    select: Boolean, picked: Set<LocalDate>, rise: State<Float>, onCell: (LocalDate, LayoutCoordinates) -> Unit,
    onSelectMode: () -> Unit, onWeek: () -> Unit, onClear: () -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        if (select) Row(Modifier.fillMaxWidth().padding(top = if (sz.wide) 8.dp else 0.dp).height(36.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(L("حدّد أيامًا", "Select days"), fontFamily = Fonts.Display, fontWeight = FontWeight.Bold, fontSize = if (sz.phone) 16.sp else 18.sp, color = Lib.text, maxLines = 1, modifier = Modifier.weight(1f))
            LinkText(L("هذا الأسبوع", "This week"), onClick = onWeek)
            Spacer(Modifier.width(10.dp))
            LinkText(L("مسح", "Clear"), Modifier.offset(x = 6.dp), onClear)
        }
        Row(Modifier.fillMaxWidth().height(34.dp), horizontalArrangement = Arrangement.spacedBy(sz.gap), verticalAlignment = Alignment.CenterVertically) {
            (0..6).forEach { i ->
                val d = weekStart().plus(i.toLong())
                Text(
                    d.getDisplayName(if (sz.phone) NameStyle.NARROW_STANDALONE else NameStyle.SHORT_STANDALONE, I18n.locale),
                    fontSize = 13.sp, color = Lib.muted, textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.weight(1f)
                )
            }
        }
        val days = remember(log, month, goalMs) { (1..month.lengthOfMonth()).map { log.report(month.atDay(it), goalMs).let { r -> r.total to r.topics.segments() } } }
        // تغيير لون مجلد يظهر فورًا
        Column(verticalArrangement = Arrangement.spacedBy(sz.gap)) {
            (0 until rows).forEach { r ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(sz.gap)) {
                    (0..6).forEach { col ->
                        val n = r * 7 + col - lead + 1
                        if (n !in 1..month.lengthOfMonth()) Spacer(Modifier.weight(1f).height(cellH))
                        else {
                            val d = month.atDay(n)
                            val (total, segs) = days[n - 1]
                            DayCell(
                                sz, d, total, segs, goalMs, isToday = d == today, future = d > today, select = select,
                                picked = d in picked, dim = select && picked.isNotEmpty() && d !in picked, rise = rise,
                                modifier = Modifier.weight(1f).height(cellH), onClick = { onCell(d, it) }
                            )
                        }
                    }
                }
            }
        }
        if (!select) LinkText(L("حدّد أيامًا", "Select days"), Modifier.padding(top = 8.dp).offset(x = (-6).dp), onSelectMode)
    }
}

/** علامة الاختيار الزرقاء في خانة اليوم أو الشهر. */
@Composable
private fun PickMark(size: Dp) {
    Box(Modifier.size(size).clip(CircleShape).background(Lib.accent), contentAlignment = Alignment.Center) { PhIcon(R.drawable.ph_check, Color.White, size * 0.6f) }
}

@Composable
private fun DayCell(
    sz: StatsSizes, d: LocalDate, total: Long, segs: List<Pair<Color, Long>>, goalMs: Long, isToday: Boolean, future: Boolean, select: Boolean,
    picked: Boolean, dim: Boolean, rise: State<Float>, modifier: Modifier, onClick: (LayoutCoordinates) -> Unit
) {
    val at = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val shape = RoundedCornerShape(12.dp)
    val goal = total >= goalMs
    val frac = (total.toFloat() / goalMs).coerceIn(0f, 1f)
    val ringColor = Lib.text
    val i = d.dayOfMonth
    val label = d.format(fmt("d MMMM")) + if (total >= 60_000L) ", " + formatReading(total) else ""
    Box(
        modifier.onPlaced { at[0] = it }
            .graphicsLayer { alpha = if (dim) 0.42f else if (future) 0.55f else 1f }
            .drawBehind {
                if (isToday && !picked || picked) {
                    val g = 2.5.dp.toPx()
                    drawRoundRect(ringColor, Offset(-g, -g), Size(size.width + 2 * g, size.height + 2 * g), CornerRadius(12.dp.toPx() + g), style = Stroke(2.dp.toPx()))
                }
            }
            .clip(shape).border(1.dp, if (goal) Lib.accent else Lib.divider, shape)
            .clickable(enabled = !future) { at[0]?.let(onClick) }
            .semantics { contentDescription = label; if (select) selected = picked }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val inset = sz.inset.toPx()
            val p = Smooth.transform(((rise.value * 1250f - i * 25f) / 450f).coerceIn(0f, 1f))
            drawBlocks(
                Rect(inset, sz.strip.toPx(), size.width - inset, size.height - inset), segs, frac * p, sz.blockGap.toPx(), sz.blockRadius.toPx()
            )
        }
        Row(
            Modifier.fillMaxWidth().height(sz.strip).padding(start = if (sz.phone) 7.dp else 11.dp, end = if (sz.phone) 4.dp else 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("$i", fontFamily = Fonts.Display, fontWeight = FontWeight.Bold, fontSize = sz.number, color = Lib.text, maxLines = 1)
            Spacer(Modifier.width(4.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                if (picked) PickMark(if (sz.phone) 15.dp else 19.dp)
                else if (!sz.phone && total >= 60_000L) FitText(
                    shortTime(total), if (sz.wide) 13.sp else 12.sp, if (goal) Lib.accentDeep else Lib.muted, fontWeight = if (goal) FontWeight.Bold else null
                )
            }
        }
    }
}

/** اليوم المختار وهو يكبر من خانته حتى يملأ مكان الشهر، وفيه أسماء المواضيع. كله في الرسم، فلا يُقاس شيء أثناء الحركة. */
@Composable
private fun BigDay(sz: StatsSizes, day: OpenDay, r: StudyReport, goalMs: Long, open: State<Float>, modifier: Modifier, origin: Offset, rootW: Dp) {
    val tm: TextMeasurer = rememberTextMeasurer(64)
    val segs = r.topics.sortedByDescending { it.total }
    val colors = segs.map { topicColor(it.subject) to it.total }
    val text = Lib.text
    val muted = Lib.muted
    val goal = r.total >= goalMs
    val edge = if (goal) Lib.accent else Lib.divider
    val timeColor = if (goal) Lib.accentDeep else muted
    val bg = Lib.bg
    val frac = (r.total.toFloat() / goalMs).coerceIn(0f, 1f)
    val bigNum = if (sz.wide) 54 else if (sz.phone) 34 else 42
    val numStyle = TextStyle(fontFamily = Fonts.Display, fontWeight = FontWeight.Bold, fontSize = bigNum.sp, color = text)
    val bigTime = if (sz.wide) 20 else 18
    val timeStyle = TextStyle(fontFamily = Fonts.Display, fontSize = bigTime.sp, color = timeColor, fontWeight = if (goal) FontWeight.Bold else FontWeight.Normal)
    val nameSize = if (sz.wide) 22.sp else 17.sp
    val desc = dayTitle(day.date)
    Canvas(modifier.semantics { contentDescription = desc }) {
        val rtl = layoutDirection == LayoutDirection.Rtl
        val p = part(open.value, 0f, 0.9f)
        fun mix(a: Float, b: Float) = a + (b - a) * p
        // مكان الخانة بالنسبة إلى هذا الرسم (الهامش من الحافة التي تبدأ منها اللغة)
        val ox = day.from.left - if (rtl) rootW.toPx() - origin.x.dp.toPx() - size.width else origin.x.dp.toPx()
        val oy = day.from.top - origin.y.dp.toPx()
        val box = Rect(mix(ox, 0f), mix(oy, 0f), mix(ox + day.from.width, size.width), mix(oy + day.from.height, size.height))
        val radius = CornerRadius(mix(12.dp.toPx(), 20.dp.toPx()))
        drawRoundRect(bg, box.topLeft, box.size, radius)
        val strip = mix(sz.strip.toPx(), (if (sz.wide) 90 else if (sz.phone) 56 else 74).dp.toPx())
        val inset = mix(sz.inset.toPx(), 12.dp.toPx())
        val names = ((open.value - 0.5f) / 0.35f).coerceIn(0f, 1f)
        drawBlocks(
            Rect(box.left + inset, box.top + strip, box.right - inset, box.bottom - inset), colors, mix(frac, 1f),
            mix(sz.blockGap.toPx(), 6.dp.toPx()), mix(sz.blockRadius.toPx(), 14.dp.toPx())
        ) { i, b ->
            if (names > 0f && b.height > 24.dp.toPx()) {
                // الأصفر وما يشبهه: نص داكن
                val ink = if (colors[i].first.luminance() > 0.38f) Color(0xFF161616) else Color.White
                val padX = 15.dp.toPx()
                val time = tm.measure(formatReading(segs[i].total), TextStyle(fontFamily = Fonts.Display, fontSize = if (sz.wide) 16.sp else 14.sp, color = ink))
                val name = tm.measure(
                    topicName(segs[i].subject), TextStyle(fontFamily = Fonts.Display, fontWeight = FontWeight.Bold, fontSize = nameSize, color = ink),
                    overflow = TextOverflow.Ellipsis, maxLines = 1,
                    constraints = androidx.compose.ui.unit.Constraints(maxWidth = (b.width - padX * 3 - time.size.width).toInt().coerceAtLeast(1))
                )
                val y = b.top + minOf(13.dp.toPx(), (b.height - name.size.height) / 2f)
                drawText(name, topLeft = Offset(if (rtl) b.right - padX - name.size.width else b.left + padX, y), alpha = names)
                drawText(time, topLeft = Offset(if (rtl) b.left + padX else b.right - padX - time.size.width, y + (name.size.height - time.size.height) / 2f), alpha = names)
            }
        }
        // الرقم والوقت: يُقاسان مرة واحدة بالحجم الكبير ويُصغَّران في الرسم
        val num = tm.measure("${day.date.dayOfMonth}", numStyle)
        val k = mix(sz.number.value / bigNum, 1f)
        val px = mix((if (sz.phone) 7 else 11).dp.toPx(), 22.dp.toPx())
        val ny = box.top + (strip - num.size.height * k) / 2f
        val nx = if (rtl) box.right - px - num.size.width * k else box.left + px
        scale(k, k, Offset(nx, ny)) { drawText(num, topLeft = Offset(nx, ny)) }
        if (r.total >= 60_000L) {
            val t = tm.measure(shortTime(r.total), timeStyle)
            val tk = mix((if (sz.wide) 13f else 12f) / bigTime, 1f)
            val ex = mix(9.dp.toPx(), 22.dp.toPx())
            val tx = if (rtl) box.left + ex else box.right - ex - t.size.width * tk
            val ty = box.top + (strip - t.size.height * tk) / 2f
            scale(tk, tk, Offset(tx, ty)) { drawText(t, topLeft = Offset(tx, ty), alpha = if (sz.phone) p else 1f) }
        }
        drawRoundRect(edge, box.topLeft, box.size, radius, style = Stroke(1.dp.toPx()))
    }
}

// ---------------------------------------------------------------- الشهور

@Composable
private fun MonthsGrid(
    sz: StatsSizes, log: StudyLog, year: Int, today: LocalDate, picked: Set<YearMonth>, goalMs: Long, rise: State<Float>,
    onYear: (Int) -> Unit, onAllYear: () -> Unit, onToggle: (YearMonth) -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(bottom = if (sz.wide) 20.dp else 0.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = if (sz.wide) 8.dp else 0.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.offset(x = (-11).dp)) { CaretButton(false, true, L("السنة السابقة", "Previous year")) { onYear(year - 1) } }
            Text("$year", fontFamily = Fonts.Display, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Lib.text)
            CaretButton(true, year < today.year, L("السنة التالية", "Next year")) { onYear(year + 1) }
            Spacer(Modifier.weight(1f))
            LinkText(L("كل السنة", "All year"), Modifier.offset(x = 6.dp), onAllYear)
        }
        val months = remember(log, year, goalMs) {
            (1..12).map { YearMonth.of(year, it) }.map { m -> log.report((1..m.lengthOfMonth()).map { m.atDay(it) }, goalMs).let { Triple(m, it.total, it.topics.segments()) } }
        }
        val max = months.maxOf { it.second }.coerceAtLeast(1L)
        val cellH = if (sz.wide) 186.dp else if (sz.phone) 84.dp else 120.dp
        val gap = if (sz.phone) 8.dp else 10.dp
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            months.chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    row.forEach { (m, total, segs) ->
                        val sel = m in picked
                        val future = m > YearMonth.from(today)
                        val shape = RoundedCornerShape(if (sz.phone) 12.dp else 14.dp)
                        val ringColor = Lib.text
                        val name = monthName(m, true)
                        val desc = monthName(m) + " " + m.year
                        Box(
                            Modifier.weight(1f).height(cellH).graphicsLayer { alpha = if (total < 60_000L && !sel) 0.5f else 1f }
                                .drawBehind {
                                    if (sel) {
                                        val g = 2.dp.toPx()
                                        drawRoundRect(ringColor, Offset(-g, -g), Size(size.width + 2 * g, size.height + 2 * g), CornerRadius((if (sz.phone) 12 else 14).dp.toPx() + g), style = Stroke(2.dp.toPx()))
                                    }
                                }
                                .clip(shape).border(1.dp, Lib.divider, shape).clickable(enabled = !future) { onToggle(m) }
                                .semantics { contentDescription = desc; selected = sel }
                        ) {
                            val top = if (sz.phone) 32.dp else 40.dp
                            val inset = if (sz.phone) 6.dp else 9.dp
                            Canvas(Modifier.fillMaxSize()) {
                                val p = Smooth.transform(((rise.value * 1100f - m.monthValue * 45f) / 500f).coerceIn(0f, 1f))
                                drawBlocks(
                                    Rect(inset.toPx(), top.toPx(), size.width - inset.toPx(), size.height - inset.toPx()), segs,
                                    total.toFloat() / max * p, sz.blockGap.toPx(), sz.blockRadius.toPx() + 1.dp.toPx()
                                )
                            }
                            Row(Modifier.fillMaxWidth().height(top).padding(start = if (sz.phone) 8.dp else 13.dp, end = if (sz.phone) 6.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                FitText(name, if (sz.phone) 14.sp else 16.sp, Lib.text, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.width(4.dp))
                                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                                    if (total >= 60_000L && !(sz.phone && sel)) FitText(hoursOnly(total), if (sz.phone) 12.sp else 14.sp, Lib.muted)
                                }
                                if (sel) { Spacer(Modifier.width(6.dp)); PickMark(if (sz.phone) 17.dp else 20.dp) }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- التقرير

private fun monthsTitle(p: Set<YearMonth>, today: LocalDate): String {
    val s = p.sorted()
    val a = s.first()
    val b = s.last()
    return when {
        s.size == 1 -> monthName(a) + " " + a.year
        ChronoUnit.MONTHS.between(a, b) == s.size - 1L -> {
            val from = if (a.year == b.year) monthName(a) else monthName(a) + " " + a.year
            val to = if (a.year == b.year && b.year == today.year) monthName(b) else monthName(b) + " " + b.year
            L("$from إلى $to", "{1} to {2}", from, to)
        }
        else -> s.joinToString(L("، ", ", ")) { monthName(it, true) }
    }
}

@Composable
private fun ReportTop(
    sz: StatsSizes, view: StatsView, r: StudyReport, log: StudyLog, today: LocalDate, goalMs: Long,
    days: Set<LocalDate>, months: Set<YearMonth>, ring: State<Float>, onGoal: () -> Unit
) {
    if (view != StatsView.MONTH) {
        val title = if (view == StatsView.DAYS) (if (days.isEmpty()) null else daysText(days.size)) else if (months.isEmpty()) null else monthsTitle(months, today)
        if (title == null) {
            Text(
                if (view == StatsView.DAYS) L("اضغط الأيام التي تريد تقريرها.", "Tap the days you want a report for.") else L("اضغط الشهور التي تريد تقريرها.", "Tap the months you want a report for."),
                fontSize = 15.sp, lineHeight = 22.sp, color = Lib.muted
            )
            return
        }
        Text(title, fontFamily = Fonts.Display, fontWeight = FontWeight.Bold, fontSize = if (sz.phone) 20.sp else 24.sp, lineHeight = 30.sp, color = Lib.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            if (view == StatsView.DAYS) days.sorted().groupBy { YearMonth.from(it) }.entries.joinToString(" · ") { (m, l) -> monthName(m) + " " + l.joinToString(L("، ", ", ")) { "${it.dayOfMonth}" } }
            else months.size.let { n -> L(if (n == 1) "شهر واحد محدد" else if (n == 2) "شهران محددان" else if (n in 3..10) "$n شهور محددة" else "$n شهرًا محددًا", "{1} {1|month|months} selected", n) },
            fontSize = 14.sp, lineHeight = 20.sp, color = Lib.muted, maxLines = 2, overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(14.dp))
    }
    if (r.topics.isEmpty()) {
        if (view != StatsView.MONTH || !sz.phone) Text(L("لا يوجد وقت دراسة مسجّل هنا.", "No study time recorded here."), fontSize = 15.sp, color = Lib.muted, modifier = Modifier.padding(bottom = 8.dp))
    } else Row(Modifier.fillMaxWidth()) {
        Donut(r, sz.donut, ring)
        Spacer(Modifier.width(if (sz.phone) 16.dp else 28.dp))
        // القائمة القصيرة في وسط ارتفاع الحلقة، والطويلة تنزل تحتها والحلقة ثابتة
        Box(Modifier.weight(1f).heightIn(min = sz.donut), contentAlignment = Alignment.CenterStart) { TopicList(r, sz) }
    }
    if (view == StatsView.MONTH) {
        if (r.topics.isNotEmpty()) { Spacer(Modifier.height(18.dp)); Divider() }
        Spacer(Modifier.height(16.dp))
        TodayBlock(sz, log.total(today), today, goalMs, onGoal)
    }
}

@Composable
private fun Divider() = Box(Modifier.fillMaxWidth().height(1.dp).background(Lib.divider.copy(alpha = 0.7f)))

/** المواضيع بجانب الحلقة: حتى ستة كلها، وأكثر من ذلك أكبر خمسة والباقي في سطر يُضغط. */
@Composable
private fun TopicList(r: StudyReport, sz: StatsSizes) {
    var openTopic by remember { mutableStateOf<String?>(null) }
    var all by remember { mutableStateOf(false) }
    val many = r.topics.size > 6
    // «بدون موضوع» آخر القائمة دائمًا، إلا حين يُطوى الأصغر فيُرتَّب الكل بالوقت
    val topics = if (many) r.topics.sortedByDescending { it.total } else r.topics
    val sum = topics.sumOf { it.total }.coerceAtLeast(1L)
    val rest = if (many) topics.drop(5) else emptyList()
    val line = Modifier.padding(vertical = if (topics.size > 4 || sz.phone) 7.dp else 11.dp)
    val name = if (sz.phone) 14.sp else 15.sp
    val dot = if (sz.phone) 11.dp else 12.dp
    val tail: @Composable (Long, Color, Boolean) -> Unit = { ms, color, up ->
        if (sz.percent) Text("${Math.round(ms * 100f / sum)}%", fontSize = 13.sp, color = Lib.muted, modifier = Modifier.padding(horizontal = 12.dp))
        else Spacer(Modifier.width(6.dp))
        Text(formatReading(ms), fontFamily = Fonts.Display, fontSize = if (sz.phone) 13.sp else 15.sp, fontWeight = FontWeight.Bold, color = color, maxLines = 1)
        Spacer(Modifier.width(if (sz.phone) 6.dp else 10.dp))
        PhIcon(if (up) R.drawable.ph_caret_up else R.drawable.ph_caret_down, if (color == Lib.text) Lib.muted else color, 13.dp)
    }
    Column(Modifier.fillMaxWidth().animateContentSize(tween(220, easing = FastOutSlowInEasing))) {
        (if (many && !all) topics.take(5) else topics).forEachIndexed { i, t ->
            if (i > 0) Divider()
            val on = openTopic == t.subject
            Row(Modifier.fillMaxWidth().clickable { openTopic = if (on) null else t.subject }.then(line), verticalAlignment = Alignment.CenterVertically) {
                TopicDot(t.subject, dot)
                Spacer(Modifier.width(if (sz.phone) 8.dp else 10.dp))
                Text(topicName(t.subject), fontSize = name, fontWeight = FontWeight.Bold, color = Lib.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                tail(t.total, Lib.text, on)
            }
            if (on) Column(Modifier.padding(start = if (sz.phone) 0.dp else 22.dp, bottom = 8.dp)) {
                Text(
                    if (t.focus < 60_000L) L("قراءة فقط", "Reading only")
                    else L("قراءة ${formatReading(t.reading)}، تركيز ${formatReading(t.focus)}", "Reading {1}, focus {2}", formatReading(t.reading), formatReading(t.focus)),
                    fontSize = 13.sp, lineHeight = 18.sp, color = Lib.muted, modifier = Modifier.padding(bottom = 2.dp)
                )
                DocLines(t.docs)
            }
        }
        if (many) {
            Divider()
            Row(Modifier.fillMaxWidth().clickable { all = !all }.then(line), verticalAlignment = Alignment.CenterVertically) {
                if (all) {
                    Text(L("عرض أقل", "Show less"), fontSize = name, fontWeight = FontWeight.Bold, color = Lib.accentDeep, maxLines = 1, modifier = Modifier.weight(1f))
                    PhIcon(R.drawable.ph_caret_up, Lib.accentDeep, 13.dp)
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy((-4).dp)) {
                        rest.take(3).forEach { Box(Modifier.size(dot + 2.dp).clip(CircleShape).background(Lib.bg), contentAlignment = Alignment.Center) { TopicDot(it.subject, dot) } }
                    }
                    Spacer(Modifier.width(if (sz.phone) 6.dp else 9.dp))
                    val n = rest.size
                    Text(
                        L(if (n == 2) "موضوعان آخران" else if (n in 3..10) "$n مواضيع أخرى" else "$n موضوعًا آخر", "{1} more topics", n),
                        fontSize = name, fontWeight = FontWeight.Bold, color = Lib.accentDeep, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                    )
                    // عمود ضيق: الاسم أهم من الوقت
                    if (sz.percent || sz.phone) tail(rest.sumOf { it.total }, Lib.accentDeep, false)
                    else PhIcon(R.drawable.ph_caret_down, Lib.accentDeep, 13.dp)
                }
            }
        }
    }
}

/** المستندات ووقت كل منها؛ وما فُتح أثناء التركيز وقته محسوب في المؤقت فيظهر اسمه وحده. */
@Composable
private fun DocLines(docs: List<Pair<String, Long>>) {
    val (shown, rest) = docs.partition { it.second >= 60_000L || it.second == 0L }
    shown.forEach { (name, ms) ->
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(name, fontSize = 14.sp, color = Lib.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (ms > 0L) { Spacer(Modifier.width(12.dp)); Text(formatReading(ms), fontSize = 14.sp, color = Lib.muted, maxLines = 1) }
        }
    }
    val small = rest.size
    if (small > 0) Text(
        L("+ $small ${if (small == 1) "مستند" else "مستندات"} أقل من دقيقة", "+ {1} {1|document|documents} under a minute", small),
        fontSize = 13.sp, color = Lib.muted, modifier = Modifier.padding(vertical = 4.dp)
    )
}

@Composable
private fun TodayBlock(sz: StatsSizes, ms: Long, today: LocalDate, goalMs: Long, onGoal: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val name = dayTitle(today)
        Text(L("اليوم، $name", "Today, {1}", name), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Lib.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        val n = studyStreak()
        if (n > 0) {
            Flame(20.dp)
            Spacer(Modifier.width(6.dp))
            Text(L(if (n == 1) "يوم واحد متتالٍ" else if (n == 2) "يومان متتاليان" else if (n in 3..10) "$n أيام متتالية" else "$n يومًا متتاليًا", "{1} {1|day|days} in a row", n), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Lib.text, maxLines = 1)
        }
    }
    Text(formatReading(ms), fontFamily = Fonts.Display, fontWeight = FontWeight.Bold, fontSize = if (sz.wide) 46.sp else 40.sp, lineHeight = if (sz.wide) 56.sp else 50.sp, color = Lib.text, maxLines = 1)
    Spacer(Modifier.height(8.dp))
    val frac = (ms.toFloat() / goalMs).coerceIn(0f, 1f)
    Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(Lib.line)) {
        if (frac > 0f) Box(Modifier.fillMaxWidth(frac).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(Lib.accent))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        val goal = formatReading(goalMs)
        val left = formatReading(goalMs - ms / 60_000L * 60_000L) // يكمل الوقت المكتوب فوقه
        Text(
            if (ms >= goalMs) L("حققت هدف اليوم", "Today’s goal reached") else L("باقي $left من $goal", "{1} left of {2}", left, goal),
            fontSize = 14.sp, color = Lib.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
        )
        LinkText(L("تغيير الهدف", "Change goal"), Modifier.offset(x = 6.dp), onGoal)
    }
}

/** أرقام التقرير ثلاثة في كل صف. [title]: اسم الشهر حين تكون بعيدة عن الحلقة، و[total]: المجموع حين لا توجد حلقة. */
@Composable
private fun ReportNumbers(sz: StatsSizes, view: StatsView, r: StudyReport, month: YearMonth, today: LocalDate, title: Boolean, total: Boolean = false) {
    if (view != StatsView.MONTH && r.total < 60_000L) return
    Spacer(Modifier.height(14.dp))
    if (title && view == StatsView.MONTH) Text(
        if (month == YearMonth.from(today)) L("هذا الشهر", "This month") else monthName(month) + " " + month.year,
        fontFamily = Fonts.Display, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Lib.text, modifier = Modifier.padding(bottom = 12.dp)
    ) else { Divider(); Spacer(Modifier.height(18.dp)) }
    val nums = ArrayList<Pair<String, String>>()
    if (total) nums.add(formatReading(r.total) to L("المجموع", "Total"))
    if (view != StatsView.DAYS) nums.add("${r.studyDays}" to L("أيام الدراسة", "Study days"))
    nums.add(formatReading(r.average) to L("متوسط يوم الدراسة", "Average study day"))
    nums.add(daysText(r.goalDays) to L("حققت الهدف", "Goal reached"))
    nums.add(formatReading(r.focus) to L("تركيز", "Focus"))
    nums.add("${r.sessions}" to L("جلسات كاملة", "Full sessions"))
    nums.add("${r.files}" to L("ملفات مفتوحة", "Files opened"))
    Column(verticalArrangement = Arrangement.spacedBy(if (sz.phone) 16.dp else 22.dp)) {
        nums.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { (v, l) ->
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                        FitText(v, if (sz.phone) 17.sp else 20.sp, Lib.text, fontWeight = FontWeight.Bold, fontFamily = Fonts.Display)
                        Text(l, fontSize = if (sz.phone) 12.sp else 13.sp, lineHeight = 17.sp, color = Lib.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

// ---------------------------------------------------------------- تفاصيل اليوم وتعديل فترات المؤقت

/** صفوف تفاصيل اليوم تدخل واحدًا بعد آخر. */
@Composable
private fun Modifier.rowIn(i: Int, open: State<Float>): Modifier {
    val dir = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    return graphicsLayer {
    val s = 0.3f + minOf(i, 6) * 0.055f
    val p = part(open.value, s, s + 0.37f)
    alpha = p
    translationX = (1f - p) * 36.dp.toPx() * dir
    }
}

@Composable
private fun DayDetails(sz: StatsSizes, d: LocalDate, r: StudyReport, log: StudyLog, goalMs: Long, open: State<Float>, onClose: () -> Unit) {
    val c = AppController
    // الفترة المفتوحة للتعديل: "p" + بدايتها (و"h" من ساعات الرسم)، أو "t" + موضوع له مدة بلا ساعات، أو "new"
    var editing by remember { mutableStateOf<String?>(null) }
    val periods = c.periods.filter { it.day == d && it.ms >= 60_000L }.sortedBy { it.start }
    Row(Modifier.fillMaxWidth().rowIn(0, open), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(dayTitle(d), fontFamily = Fonts.Display, fontWeight = FontWeight.Bold, fontSize = if (sz.phone) 20.sp else 24.sp, lineHeight = 30.sp, color = Lib.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val t = formatReading(r.total)
            Text(if (r.total >= goalMs) L("$t، حققت الهدف", "{1}, goal reached", t) else t, fontSize = 14.sp, lineHeight = 20.sp, color = Lib.muted)
        }
        Box(Modifier.offset(x = 11.dp)) { IconPlainButton(R.drawable.ph_close, L("إغلاق", "Close"), onClose) }
    }
    val hours = log.hours(d, c.periods.toList())
    val timed = hours.any { it.total >= 60_000L }
    // الساعة المضغوطة في الرسم: تظهر فتراتها تحته
    var hour by remember { mutableStateOf<Int?>(null) }
    val picked = hour?.let { hours[it] }?.takeIf { it.total >= 60_000L }
    // الموضوع الذي فُتحت قائمة فتراته
    var listed by remember { mutableStateOf(emptySet<String>()) }
    val ring = remember { derivedStateOf { part(open.value, 0.45f, 1f) } }
    DayNumbers(
        sz, listOf(
            formatReading((r.total - r.topics.sumOf { it.focus }).coerceAtLeast(0L)) to L("قراءة", "Reading"),
            formatReading(r.focus) to L("تركيز", "Focus"),
            "${r.sessions}" to L("جلسات كاملة", "Full sessions"),
            "${r.files}" to L("ملفات مفتوحة", "Files opened")
        ), r, ring, Modifier.rowIn(1, open), chart = if (!timed) null else { m -> HourBars(d, hours, picked?.hour, ring, m) { hour = if (hour == it) null else it } }
    )
    if (picked != null) Column(Modifier.padding(bottom = 14.dp)) {
        EditorFrame {
            Column {
                val a = hourStartMs(d, picked.hour)
                val b = if (picked.hour == 23) dayStartMs(d.plusDays(1)) else hourStartMs(d, picked.hour + 1)
                c.periods.filter { it.end > a && it.start < b && it.ms >= 60_000L }.sortedBy { it.start }.forEach { p ->
                    PeriodLine(sz, p, "h${p.start}", editing) { editing = it }
                }
                DocLines(picked.docs)
            }
        }
    }
    Box(Modifier.rowIn(2, open)) { Divider() }
    r.topics.forEachIndexed { i, t ->
        Column(Modifier.rowIn(i + 2, open)) {
            Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TopicDot(t.subject, 14.dp)
                Spacer(Modifier.width(14.dp))
                Text(topicName(t.subject), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Lib.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(formatReading(t.total), fontFamily = Fonts.Display, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Lib.text, maxLines = 1)
            }
            Column(Modifier.padding(start = 28.dp, bottom = 12.dp).animateContentSize(tween(220, easing = FastOutSlowInEasing))) {
                DocLines(t.docs)
                val mine = periods.filter { it.subject == t.subject }
                val many = mine.size > 2
                val showAll = !many || t.subject in listed
                if (many) Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { listed = if (showAll) listed - t.subject else listed + t.subject }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PhIcon(R.drawable.ph_timer, Lib.accentDeep, 18.dp)
                    Spacer(Modifier.width(10.dp))
                    val n = mine.size
                    Text(L(if (n in 3..10) "$n فترات تركيز" else "$n فترة تركيز", "{1} focus times", n), fontSize = 15.sp, color = Lib.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(formatReading(mine.sumOf { it.ms }), fontSize = 15.sp, color = Lib.text, maxLines = 1)
                    Spacer(Modifier.width(14.dp))
                    PhIcon(R.drawable.ph_caret_down, Lib.muted, 14.dp, null, Modifier.rotate(if (showAll) 180f else 0f))
                }
                if (showAll) mine.forEach { p -> PeriodLine(sz, p, "p${p.start}", editing) { editing = it } }
                // أيام ما قبل تسجيل الساعات: مدة المؤقت وحدها
                val loose = t.focus - mine.sumOf { it.ms }
                if (loose >= 60_000L) {
                    val id = "t${t.subject}"
                    if (editing == id) TotalEditor(sz, d, t.subject, loose) { editing = null }
                    else TimerLine(L("مؤقت الدراسة", "Study timer"), loose) { editing = id }
                }
            }
            Divider()
        }
    }
    Column(Modifier.padding(top = 10.dp).rowIn(r.topics.size + 2, open).animateContentSize(tween(220, easing = FastOutSlowInEasing))) {
        if (editing == "new") PeriodEditor(sz, d, null, r.topics.firstOrNull()?.subject ?: "") { editing = null }
        else Row(
            Modifier.offset(x = (-6).dp).clip(RoundedCornerShape(10.dp)).clickable { editing = "new" }.padding(horizontal = 6.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PhIcon(R.drawable.ph_plus, Lib.accentDeep, 18.dp)
            Spacer(Modifier.width(10.dp))
            Text(L("إضافة وقت دراسة", "Add study time"), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Lib.accentDeep)
        }
    }
}

/** فترة من المؤقت وزر تعديلها، أو محرّرها إن فُتح. */
@Composable
private fun PeriodLine(sz: StatsSizes, p: FocusPeriod, id: String, editing: String?, onEdit: (String?) -> Unit) {
    val ctx = LocalContext.current
    if (editing == id) PeriodEditor(sz, p.day, p, p.subject) { onEdit(null) }
    else {
        val a = clockText(ctx, minuteOf(p.day, p.start))
        val b = clockText(ctx, minuteOf(p.day, p.end))
        TimerLine(L("$a إلى $b", "{1} to {2}", a, b), p.ms) { onEdit(id) }
    }
}

@Composable
private fun DayNumber(v: String, l: String, size: Int, small: Int) = Column {
    Text(v, fontFamily = Fonts.Display, fontWeight = FontWeight.Bold, fontSize = size.sp, color = Lib.text, maxLines = 1)
    Text(l, fontSize = small.sp, color = Lib.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** أرقام اليوم الأربعة مع الحلقة وأعمدة الساعات. في الهاتف الأرقام بجانب الحلقة والأعمدة تحتهما. */
@Composable
private fun DayNumbers(sz: StatsSizes, nums: List<Pair<String, String>>, r: StudyReport, ring: State<Float>, modifier: Modifier, chart: (@Composable (Modifier) -> Unit)?) {
    if (sz.phone || chart == null) Column(modifier.fillMaxWidth().padding(top = 12.dp, bottom = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Donut(r, if (sz.phone) 122.dp else 168.dp, ring)
            Spacer(Modifier.width(if (sz.phone) 20.dp else 32.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (sz.phone) 14.dp else 24.dp)) {
                nums.chunked(2).forEach { two ->
                    Row(Modifier.fillMaxWidth()) { two.forEach { (v, l) -> Box(Modifier.weight(1f)) { DayNumber(v, l, if (sz.phone) 16 else 24, if (sz.phone) 12 else 14) } } }
                }
            }
        }
        if (chart != null) { Spacer(Modifier.height(16.dp)); chart(Modifier.fillMaxWidth()) }
    } else Column(modifier.fillMaxWidth().padding(top = 8.dp, bottom = 14.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { nums.forEach { (v, l) -> DayNumber(v, l, 20, 13) } }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Donut(r, 144.dp, ring)
            Spacer(Modifier.width(32.dp))
            chart(Modifier.weight(1f))
        }
    }
}

/** أول ساعة وآخر ساعة في الرسم: ساعات الدراسة وما حولها، وثمانٍ على الأقل. */
internal fun hourRange(hours: List<HourUse>): IntRange {
    val used = hours.filter { it.total >= 60_000L }
    var a = used.firstOrNull()?.hour ?: return 0..23
    var b = used.last().hour
    while (b - a < 7) {
        if (a > 0) a--
        if (b - a < 7 && b < 23) b++
    }
    return a..b
}

/** عمود لكل ساعة بألوان مواضيعها؛ الارتفاع الكامل 60 دقيقة. الضغط على عمود يختار ساعته. */
@Composable
private fun HourBars(d: LocalDate, hours: List<HourUse>, picked: Int?, grow: State<Float>, modifier: Modifier, onPick: (Int) -> Unit) {
    val ctx = LocalContext.current
    val h24 = remember { android.text.format.DateFormat.is24HourFormat(ctx) }
    fun name(h: Int) = if (h24) "$h:00" else "${if (h % 12 == 0) 12 else h % 12} ${if (h < 12) L("ص", "AM") else L("م", "PM")}"
    val line = Lib.divider
    val measurer = rememberTextMeasurer()
    val scaleStyle = TextStyle(fontSize = 11.sp, color = Lib.muted, fontFamily = Fonts.Sans)
    Column(modifier) {
        Text(L("الدراسة بالساعات", "Study by hour"), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Lib.text, maxLines = 1)
        BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            val range = hourRange(hours)
            // مكان مقياس الدقائق بعد آخر عمود
            val scaleW = 32.dp
            val cell = (maxWidth - scaleW) / range.count()
            val step = (1..12).first { cell * it >= 46.dp || it == 12 }
            val top = 18.dp
            val full = 92.dp
            Canvas(Modifier.fillMaxWidth().height(top + full)) {
                val dash = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 5.dp.toPx()))
                for (m in listOf(60, 30, 0)) {
                    val y = size.height - full.toPx() * m / 60f - if (m == 0) 0.5.dp.toPx() else 0f
                    drawLine(line, Offset(0f, y), Offset(size.width, y), 1.dp.toPx(), pathEffect = if (m == 0) null else dash)
                }
            }
            Row(Modifier.fillMaxWidth().padding(end = scaleW)) {
                range.forEach { h ->
                    val x = hours[h]
                    val on = x.total >= 60_000L
                    val sel = picked == h
                    val segs = x.topics.map { topicColor(it.first) to it.second }
                    val label = name(h) + if (on) ", " + formatReading(x.total) else ""
                    Column(
                        Modifier.weight(1f)
                            .then(if (on) Modifier.clickable(remember { MutableInteractionSource() }, null) { onPick(h) }.semantics { contentDescription = label; selected = sel } else Modifier),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        val dim = if (picked == null || sel) 1f else 0.35f
                        Box(Modifier.fillMaxWidth().height(top + full), contentAlignment = Alignment.BottomCenter) {
                            val frac = (x.total / 3_600_000f).coerceAtMost(1f)
                            if (on) Canvas(Modifier.width(minOf(40.dp, cell - if (cell < 30.dp) 4.dp else 8.dp)).fillMaxHeight()) {
                                drawBlocks(Rect(0f, top.toPx(), size.width, size.height), segs, frac * grow.value, 2.dp.toPx(), 6.dp.toPx(), dim)
                            }
                            if (sel) Text(
                                shortTime(x.total), fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, color = Lib.text, maxLines = 1, softWrap = false,
                                modifier = Modifier.wrapContentWidth(unbounded = true).padding(bottom = full * frac + 2.dp)
                            )
                        }
                        Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.Center) {
                            if ((h - range.first) % step == 0) Text(
                                name(h), fontSize = 12.sp, maxLines = 1, softWrap = false, color = if (sel) Lib.text else Lib.muted,
                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.wrapContentWidth(unbounded = true)
                            )
                        }
                    }
                }
            }
            // مقياس الدقائق في نهاية الخطين
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            Canvas(Modifier.fillMaxWidth().height(top + full)) {
                for (m in listOf(60, 30)) {
                    val t = measurer.measure(shortTime(m * 60_000L).let { if (m == 60) L("60د", "{1}m", 60) else it }, scaleStyle)
                    val y = size.height - full.toPx() * m / 60f
                    drawText(t, topLeft = Offset(if (rtl) 0f else size.width - t.size.width, y - t.size.height))
                }
            }
        }
    }
}

private fun minuteOf(d: LocalDate, ms: Long): Int = (((ms - dayStartMs(d)) / 60_000L).toInt() % (24 * 60) + 24 * 60) % (24 * 60)

@Composable
private fun TimerLine(text: String, ms: Long, onEdit: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        PhIcon(R.drawable.ph_timer, Lib.accentDeep, 18.dp)
        Spacer(Modifier.width(10.dp))
        Text(text, fontSize = 15.sp, color = Lib.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(formatReading(ms), fontSize = 15.sp, color = Lib.text, maxLines = 1)
        Box(
            Modifier.offset(x = 11.dp).size(40.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onEdit), contentAlignment = Alignment.Center
        ) { PhIcon(R.drawable.ph_pencil, Lib.accentDeep, 18.dp, L("تعديل", "Edit")) }
    }
}

/** ناقص أو زائد؛ الضغط المستمر يكرّر. */
@Composable
private fun StepButton(plus: Boolean, desc: String, onStep: () -> Unit) {
    val step by rememberUpdatedState(onStep)
    val scope = rememberCoroutineScope()
    val ink = Lib.text
    Box(
        Modifier.size(38.dp).clip(CircleShape).background(Lib.card).border(1.dp, Lib.divider, CircleShape)
            .semantics { contentDescription = desc; role = Role.Button; onClick { step(); true } }
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    step()
                    val job = scope.launch { delay(400); while (true) { step(); delay(90) } }
                    tryAwaitRelease()
                    job.cancel()
                })
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(14.dp)) {
            val s = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round).width
            drawLine(ink, Offset(0f, center.y), Offset(size.width, center.y), s, StrokeCap.Round)
            if (plus) drawLine(ink, Offset(center.x, 0f), Offset(center.x, size.height), s, StrokeCap.Round)
        }
    }
}

@Composable
private fun TimeStep(label: String?, value: String, less: String, more: String, onLess: () -> Unit, onMore: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (label != null) { Text(label, fontSize = 14.sp, color = Lib.muted, maxLines = 1); Spacer(Modifier.width(8.dp)) }
        StepButton(false, less, onLess)
        Text(value, fontFamily = Fonts.Display, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Lib.text, textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.widthIn(min = 66.dp).padding(horizontal = 4.dp))
        StepButton(true, more, onMore)
    }
}

/** اختيار موضوع الوقت من مواضيع المكتبة. */
@Composable
private fun TopicPick(subject: String, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    Box {
        Row(
            Modifier.height(38.dp).clip(shape).background(Lib.card).border(1.dp, Lib.divider, shape).clickable { open = true }.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TopicDot(subject, 12.dp)
            Spacer(Modifier.width(8.dp))
            Text(topicName(subject), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Lib.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp))
            Spacer(Modifier.width(8.dp))
            PhIcon(R.drawable.ph_caret_down, Lib.muted, 12.dp)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Lib.card) {
            (AppController.folders.toList() + "").forEach { f ->
                Row(
                    Modifier.widthIn(min = 200.dp).fillMaxWidth().clickable { open = false; onPick(f) }.padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TopicDot(f, 13.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(topicName(f), fontSize = 15.sp, color = Lib.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (f == subject) { Spacer(Modifier.width(12.dp)); PhIcon(R.drawable.ph_check, Lib.accentDeep, 16.dp) }
                }
            }
        }
    }
}

@Composable
private fun EditorFrame(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(Modifier.padding(vertical = 6.dp).fillMaxWidth().clip(shape).border(1.dp, Lib.divider, shape).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
}

@Composable
private fun EditorButtons(ms: Long, deletable: Boolean, onDelete: () -> Unit, onCancel: () -> Unit, onSave: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (deletable) Text(
            L("حذف", "Delete"), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = if (ThemeState.light) Lib.exam else Color(0xFFFF8A80),
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onDelete).padding(horizontal = 6.dp, vertical = 8.dp)
        )
        Spacer(Modifier.weight(1f))
        LinkText(L("إلغاء", "Cancel"), onClick = onCancel)
        Spacer(Modifier.width(10.dp))
        val t = formatReading(ms)
        Box(
            Modifier.height(40.dp).pressScale(0.95f).clip(RoundedCornerShape(20.dp)).background(Lib.accent).clickable(onClick = onSave).padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center
        ) { Text(L("حفظ $t", "Save {1}", t), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1) }
    }
}

/** يقرّب إلى أقرب خمس دقائق في اتجاه الضغط: 9:12 ناقص ← 9:10، زائد ← 9:15. */
internal fun stepFive(minute: Int, up: Boolean): Int = if (up) (minute / 5 + 1) * 5 else ((minute + 4) / 5 - 1) * 5

/** تعديل فترة ([p]) أو إضافة جديدة (null): من، إلى، والموضوع. */
@Composable
private fun PeriodEditor(sz: StatsSizes, d: LocalDate, p: FocusPeriod?, subject: String, onDone: () -> Unit) {
    val c = AppController
    val ctx = LocalContext.current
    val base = remember(d) { dayStartMs(d) }
    // آخر وقت مسموح: الآن إن كان اليوم، وإلا منتصف الليل
    val limit = remember(d) { if (d == LocalDate.now()) ((System.currentTimeMillis() - base) / 60_000L).toInt().coerceAtLeast(1) else 24 * 60 }
    val init = remember(d) {
        if (p != null) ((p.start - base) / 60_000L).toInt() to ((p.end - base) / 60_000L).toInt()
        else {
            val last = c.periods.filter { it.day == d }.maxOfOrNull { ((it.end - base) / 60_000L).toInt() }
            val e = if (limit < 24 * 60) limit else minOf((last ?: (16 * 60)) + 30, 24 * 60)
            (e - 30).coerceAtLeast(0) to e
        }
    }
    var from by remember { mutableStateOf(init.first) }
    var to by remember { mutableStateOf(init.second) }
    var topic by remember { mutableStateOf(subject) }
    // ما لم يُغيَّر يبقى بثوانيه كما سجّله المؤقت
    val start = if (p != null && from == init.first) p.start else base + from * 60_000L
    val end = if (p != null && to == init.second) p.end else base + to * 60_000L
    EditorFrame {
        val a: @Composable () -> Unit = {
            TimeStep(L("البداية", "Starts"), clockText(ctx, from % 1440), L("البداية أبكر", "Start earlier"), L("البداية متأخرة أكثر", "Start later"),
                { from = stepFive(from, false).coerceAtLeast(0) }, { from = stepFive(from, true).coerceAtMost(to - 1).coerceAtLeast(from) })
        }
        val b: @Composable () -> Unit = {
            TimeStep(L("النهاية", "Ends"), clockText(ctx, to % 1440), L("النهاية أبكر", "End earlier"), L("النهاية متأخرة أكثر", "End later"),
                { to = stepFive(to, false).coerceAtLeast(from + 1).coerceAtMost(to) }, { to = stepFive(to, true).coerceAtMost(limit).coerceAtLeast(to) })
        }
        if (sz.phone) { a(); b() } else Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) { a(); b() }
        TopicPick(topic) { topic = it }
        EditorButtons(end - start, p != null, onDelete = {
            if (p != null) {
                c.deletePeriod(p)
                val x = clockText(ctx, init.first % 1440)
                val y = clockText(ctx, init.second % 1440)
                UndoBar.show(L("حُذف وقت الدراسة", "Study time deleted"), L("$x إلى $y", "{1} to {2}", x, y), onUndo = { c.addPeriod(p.start, p.end, p.subject) })
            }
            onDone()
        }, onCancel = onDone) {
            if (p == null) c.addPeriod(start, end, topic) else if (start != p.start || end != p.end || topic != p.subject) c.editPeriod(p, start, end, topic)
            onDone()
        }
    }
}

/** يوم قديم: مدة المؤقت لموضوع بلا ساعات بداية ونهاية. */
@Composable
private fun TotalEditor(sz: StatsSizes, d: LocalDate, subject: String, was: Long, onDone: () -> Unit) {
    val c = AppController
    var ms by remember { mutableStateOf(was) }
    var topic by remember { mutableStateOf(subject) }
    EditorFrame {
        TimeStep(null, formatReading(ms), L("وقت أقل", "Less time"), L("وقت أكثر", "More time"),
            { ms = (stepFive((ms / 60_000L).toInt(), false).coerceAtLeast(1)) * 60_000L }, { ms = stepFive((ms / 60_000L).toInt(), true).coerceAtMost(24 * 60) * 60_000L })
        TopicPick(topic) { topic = it }
        EditorButtons(ms, true, onDelete = {
            c.editFocusTotal(d, subject, was, 0L, subject)
            UndoBar.show(L("حُذف وقت الدراسة", "Study time deleted"), formatReading(was), onUndo = { c.editFocusTotal(d, subject, 0L, was, subject) })
            onDone()
        }, onCancel = onDone) {
            c.editFocusTotal(d, subject, was, ms, topic)
            onDone()
        }
    }
}

// ---------------------------------------------------------------- الخطة المجانية

/** اليوم والأرقام وآخر سبعة أيام؛ التقويم والمواضيع في Premium. */
@Composable
private fun FreeStats(log: StudyLog, today: LocalDate, goalMs: Long, sz: StatsSizes, onGoal: () -> Unit) {
    val month = YearMonth.from(today)
    val r = log.report((1..month.lengthOfMonth()).map { month.atDay(it) }, goalMs)
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 720.dp).padding(horizontal = sz.pad, vertical = 18.dp)) {
            TodayBlock(sz, log.total(today), today, goalMs, onGoal)
            Spacer(Modifier.height(16.dp))
            WeekBars(log, today, goalMs, 96.dp, if (sz.phone) 30.dp else 44.dp, colored = false, Modifier.fillMaxWidth())
            Spacer(Modifier.height(20.dp))
            PremiumTeaser(
                L("افتح الإحصاءات الكاملة", "Unlock full study stats"),
                L("مخطط الشهر وتقرير وقتك في كل موضوع.", "The monthly chart and a report of your time in each topic.")
            )
            ReportNumbers(sz, StatsView.MONTH, r, month, today, title = true, total = true)
        }
    }
}

/** آخر سبعة أيام بألوان المواضيع، وتحت كل يوم حرفه. */
@Composable
private fun WeekBars(log: StudyLog, today: LocalDate, goalMs: Long, height: Dp, bar: Dp, colored: Boolean, modifier: Modifier) {
    val days = (6 downTo 0).map { today.minusDays(it.toLong()) }
    val accent = Lib.accent
    val track = Lib.divider
    Row(modifier, horizontalArrangement = Arrangement.SpaceBetween) {
        days.forEach { d ->
            val r = log.report(d, goalMs)
            val segs = if (colored) r.topics.segments() else if (r.total >= 60_000L) listOf(accent to r.total) else emptyList()
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(Modifier.width(bar).height(height)) {
                    if (segs.isEmpty()) drawRoundRect(track, Offset(0f, size.height - 3.dp.toPx()), Size(size.width, 3.dp.toPx()), CornerRadius(1.5.dp.toPx()))
                    else drawBlocks(
                        Rect(0f, 0f, size.width, size.height), segs, (r.total.toFloat() / goalMs).coerceIn(0f, 1f),
                        (if (bar < 20.dp) 1.5.dp else 3.dp).toPx(), (if (bar < 20.dp) 3.dp else 8.dp).toPx()
                    )
                }
                Text(
                    d.dayOfWeek.getDisplayName(NameStyle.NARROW_STANDALONE, I18n.locale), fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, softWrap = false,
                    color = if (d == today) Lib.text else Lib.muted, fontWeight = if (d == today) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}

/** بطاقة الدراسة أسفل قائمة المكتبة: وقت اليوم وآخر سبعة أيام، وتفتح الصفحة. */
@Composable
internal fun StudyCard() {
    val c = AppController
    val today = LocalDate.now()
    val goalMs = c.goalMinutes * 60_000L
    val log by remember { derivedStateOf { StudyLog(c.stats.toMap(), c.library.toList(), c.studyMin) } }
    val shape = RoundedCornerShape(18.dp)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Column(
        Modifier.fillMaxWidth().pressScale(0.97f).clip(shape).background(Lib.card).border(1.dp, Lib.line, shape)
            .clickable { c.statsOpen = true }.padding(horizontal = 13.dp, vertical = 13.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(L("إحصاءات الدراسة", "Study stats"), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Lib.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            PhIcon(R.drawable.ph_caret_down, Lib.muted, 14.dp, modifier = Modifier.rotate(if (rtl) 90f else -90f))
        }
        Spacer(Modifier.height(9.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                FitText(formatReading(log.total(today)), 19.sp, Lib.text, fontWeight = FontWeight.Bold, fontFamily = Fonts.Display)
                Text(L("اليوم", "Today"), fontSize = 13.sp, lineHeight = 16.sp, color = Lib.muted, maxLines = 1)
            }
            Spacer(Modifier.width(8.dp))
            WeekBars(log, today, goalMs, 38.dp, 9.dp, colored = Premium.active, Modifier.width(88.dp))
        }
    }
}
