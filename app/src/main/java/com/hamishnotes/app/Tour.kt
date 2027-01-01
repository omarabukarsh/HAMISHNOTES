package com.hamishnotes.app

import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * جولة أول تشغيل، على مرحلتين: في المكتبة بعد تسجيل الدخول، ثم في أول مستند يُفتح.
 * تظهر وحدها لمن يفتح التطبيق أول مرة فقط، وتُعاد من الإعدادات ← حول.
 */
object AppTour {
    enum class Stage { NONE, LIBRARY, DOCUMENT }

    var stage by mutableStateOf(Stage.NONE)
        private set
    /** الخطوة داخل المرحلة؛ -1 = بطاقة الترحيب. */
    var step by mutableIntStateOf(-1)
        private set
    /** نافذة «شريط الأدوات» فُتحت من آخر خطوة. */
    var toolsOpen by mutableStateOf(false)

    /** أماكن الأزرار التي تشير إليها الجولة، في النافذة. */
    internal val anchors = mutableStateMapOf<String, Rect>()
    private var prefs: SharedPreferences? = null

    fun load(p: SharedPreferences) {
        prefs = p
        stage = Stage.entries.getOrElse(p.getInt(KEY, 0)) { Stage.NONE }
        step = if (stage == Stage.DOCUMENT) 0 else -1
    }

    private fun go(st: Stage) {
        stage = st
        step = if (st == Stage.LIBRARY) -1 else 0
        if (st == Stage.NONE) anchors.clear()
        prefs?.edit()?.putInt(KEY, st.ordinal)?.apply()
    }

    /** مستخدم جديد، أو إعادة الجولة من الإعدادات. */
    fun begin() = go(Stage.LIBRARY)

    fun skip() = go(Stage.NONE)

    fun back() { if (step > 0) step-- }

    /** الخطوة التالية من [count]، وبعد آخرها المرحلة التالية. */
    fun next(count: Int) {
        if (step + 1 < count) step++
        else go(if (stage == Stage.LIBRARY) Stage.DOCUMENT else Stage.NONE)
    }

    private const val KEY = "tour_stage"
}

/** يسجّل مكان العنصر للجولة. بلا جولة لا يفعل شيئًا. */
@Composable
fun Modifier.tourAnchor(name: String): Modifier =
    if (AppTour.stage == AppTour.Stage.NONE) this
    else onGloballyPositioned { val r = it.boundsInWindow(); if (AppTour.anchors[name] != r) AppTour.anchors[name] = r }

/** خطوة: ما تشير إليه، ونصها. */
private class TourStep(val spots: List<String>, val title: String, val body: String, val radius: Dp = 16.dp, val tools: Boolean = false, val fingers: Boolean = false)

@Composable
private fun librarySteps(phone: Boolean): List<TourStep> = buildList {
    add(TourStep(listOf("new"), L("ابدأ من هنا", "Start here"), L("استورد PDF أو باوربوينت أو صورًا، أو أنشئ ملاحظة فارغة.", "Import a PDF, PowerPoint or photos, or create a blank note."), radius = 29.dp))
    // نصف الشاشة: القائمة خلف زر كما في الهاتف
    val hidden = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp < LIBRARY_WIDE && AppTour.anchors["menu"] != null
    if (phone || hidden) add(TourStep(listOf("menu"), L("رتّب حسب الموضوع", "Organize by topic"), L("افتح هذه القائمة لتضيف موضوعًا لكل مادة، ثم انقل المستندات إليه.", "Open this menu to add a topic for each subject, then move documents into it."), radius = 14.dp))
    else if (AppTour.anchors["topics"] != null) add(TourStep(listOf("topics"), L("رتّب حسب الموضوع", "Organize by topic"), L("أضف موضوعًا لكل مادة، ثم انقل المستندات إليه.", "Add a topic for each subject, then move documents into it.")))
}

@Composable
private fun documentSteps(phone: Boolean): List<TourStep> {
    val penBar = AppController.toolbarStyle == ToolbarStyle.PEN_BAR
    return listOf(
        if (phone || !penBar) TourStep(listOf("pen"), L("اختر قلمك", "Choose your pen"), L("انقر على القلم لتكتب، وانقر عليه مرة ثانية لألوانه وأحجامه.", "Tap a pen to write. Tap it again for its colors and sizes."), radius = 14.dp)
        else TourStep(listOf("pen", "penbar"), L("اختر قلمك", "Choose your pen"), L("انقر على القلم ليفتح هذا الشريط: الأقلام والألوان والأحجام.", "Tap the pen to open this bar: pens, colors and sizes."), radius = 16.dp),
        TourStep(emptyList(), L("تراجع بنقرة", "Undo with a tap"), L("انقر الصفحة بإصبعين للتراجع، وبثلاثة للإعادة.", "Tap the page with two fingers to undo, with three to redo."), radius = 22.dp, fingers = true),
        TourStep(
            listOf("more", "insertbar"), L("أدوات أكثر هنا", "More tools here"),
            if (phone) L("الصور والملصقات والنص والتسجيل وغيرها تُفتح من زر «+».", "Images, stickers, text, recording and more open from the plus.")
            else L("الصور والملصقات والنص والتسجيل وغيرها تُفتح من هذا السهم.", "Images, stickers, text, recording and more open from this arrow.")
        ),
        TourStep(
            listOf("toolbar"), L("الشريط كما تحب", "Make the toolbar yours"),
            L("اعرف ماذا تفعل كل أداة، واختر ما يظهر منها. تجدها لاحقًا في الإعدادات، القلم والإيماءات.", "See what each tool does, and choose which ones to show. You can find it later in Settings, Pen & gestures."),
            tools = true
        )
    )
}

/** الجولة فوق الشاشة كلها. تظهر حين تكون شاشتها أمام المستخدم ولا نافذة فوقها. */
@Composable
fun TourHost() {
    val c = AppController
    if (AppTour.toolsOpen) ToolbarCustomizeDialog(onDismiss = { AppTour.toolsOpen = false })
    val stage = AppTour.stage
    if (stage == AppTour.Stage.NONE || c.settingsOpen || c.statsOpen || AppTour.toolsOpen) return
    val phone = isPhoneWidth()
    if (stage == AppTour.Stage.LIBRARY) {
        if (c.activeId != null) return
        if (AppTour.step < 0) TourWelcome() else TourOverlay(librarySteps(phone))
        return
    }
    val doc = c.tabs.firstOrNull { it.id == c.activeId } ?: return
    // بعد أن يكتمل ظهور المستند، وليس فوق الخرائط الذهنية ولا وضع التركيز
    if (doc.isMap || doc.status !is SessionStatus.Ready || c.shownTab != doc.id || c.focusMode) return
    val steps = documentSteps(phone)
    // الجولة تفتح الشريط الذي تشرحه، ثم يعود كل شيء كما كان
    androidx.compose.runtime.DisposableEffect(Unit) {
        val pen = c.penBarOpen
        val ins = c.insertBarOpen
        c.readOnly = false
        onDispose { c.penBarOpen = pen; c.insertBarOpen = ins }
    }
    LaunchedEffect(AppTour.step, phone) {
        when (AppTour.step) {
            0 -> { c.insertBarOpen = false; c.selectTool(c.lastPen); if (!phone) c.penBarOpen = true }
            2 -> { c.penBarOpen = false; c.insertBarOpen = true }
            else -> { c.penBarOpen = false; c.insertBarOpen = false }
        }
    }
    TourOverlay(steps)
}

/** لا تمر أي لمسة إلى ما تحت الجولة. */
private fun Modifier.blockAll() = pointerInput(Unit) {
    awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
}

@Composable
private fun TourWelcome() {
    BackHandler { AppTour.skip() }
    Box(Modifier.fillMaxSize().blockAll().background(Color.Black.copy(alpha = 0.6f)).padding(20.dp), contentAlignment = Alignment.Center) {
        val shape = RoundedCornerShape(24.dp)
        Column(
            Modifier.widthIn(max = 370.dp).fillMaxWidth().shadow(18.dp, shape).clip(shape).background(DlgColors.card)
                .verticalScroll(rememberScrollState()).padding(26.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Image(painterResource(R.drawable.logo_app), null, Modifier.size(76.dp).clip(RoundedCornerShape(18.dp)))
            Spacer(Modifier.height(14.dp))
            Text(
                L("أهلًا بك في Special notebook", "Welcome to Special notebook"), fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.ExtraBold,
                color = DlgColors.text, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                L("جولة قصيرة تريك كيف تبدأ وتكتب وتجد كل أداة.", "A short tour shows you how to start, write and find every tool."),
                fontSize = 14.sp, lineHeight = 22.sp, color = DlgColors.sub, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(20.dp))
            TourButton(L("ابدأ الجولة", "Start the tour"), true, Modifier.fillMaxWidth()) { AppTour.next(1) }
            Spacer(Modifier.height(4.dp))
            SkipText(Modifier.padding(vertical = 3.dp)) { AppTour.skip() }
        }
    }
}

@Composable
private fun SkipText(modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        L("تخطٍّ", "Skip"), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = DlgColors.sub,
        modifier = modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp)
    )
}

@Composable
private fun TourButton(label: String, primary: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp)).background(if (primary) DlgColors.primary else DlgColors.secondary)
            .clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) { Text(label, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, color = if (primary) Color.White else DlgColors.text) }
}

/** أين توضع البطاقة من البقعة المضيئة، ومكان سهمها. */
internal class TourPlace(val x: Int, val y: Int, val side: Side, val arrow: Int) {
    enum class Side { BELOW, ABOVE, RIGHT, LEFT, CENTER }
}

/** تحت البقعة إن اتسع المكان، وإلا بجانبها إن كانت طويلة عند حافة، وإلا فوقها. لا تخرج عن الشاشة أبدًا. */
internal fun placeTour(screen: IntSize, card: IntSize, spot: Rect?, gap: Int, margin: Int): TourPlace {
    fun cx(v: Int) = v.coerceIn(margin, maxOf(margin, screen.width - card.width - margin))
    fun cy(v: Int) = v.coerceIn(margin, maxOf(margin, screen.height - card.height - margin))
    if (spot == null) return TourPlace(cx((screen.width - card.width) / 2), cy((screen.height - card.height) / 2), TourPlace.Side.CENTER, 0)
    val mid = spot.center
    val besides = spot.width < screen.width * 0.45f && spot.height > card.height * 0.35f
    val right = spot.right + gap + card.width + margin <= screen.width
    val left = spot.left - gap - card.width - margin >= 0
    val below = spot.bottom + gap + card.height + margin <= screen.height
    val above = spot.top - gap - card.height - margin >= 0
    val side = when {
        besides && right && spot.left < screen.width / 3f -> TourPlace.Side.RIGHT
        besides && left && spot.right > screen.width * 2f / 3f -> TourPlace.Side.LEFT
        below && !(above && mid.y > screen.height * 0.55f) -> TourPlace.Side.BELOW
        above -> TourPlace.Side.ABOVE
        right -> TourPlace.Side.RIGHT
        left -> TourPlace.Side.LEFT
        else -> TourPlace.Side.CENTER
    }
    return when (side) {
        TourPlace.Side.BELOW -> TourPlace(cx((mid.x - card.width / 2f).roundToInt()), (spot.bottom + gap).roundToInt(), side, mid.x.roundToInt())
        TourPlace.Side.ABOVE -> TourPlace(cx((mid.x - card.width / 2f).roundToInt()), (spot.top - gap - card.height).roundToInt(), side, mid.x.roundToInt())
        TourPlace.Side.RIGHT -> TourPlace((spot.right + gap).roundToInt(), cy((mid.y - card.height / 2f).roundToInt()), side, mid.y.roundToInt())
        TourPlace.Side.LEFT -> TourPlace((spot.left - gap - card.width).roundToInt(), cy((mid.y - card.height / 2f).roundToInt()), side, mid.y.roundToInt())
        TourPlace.Side.CENTER -> TourPlace(cx((screen.width - card.width) / 2), cy(screen.height - card.height - margin), side, 0)
    }
}

@Composable
private fun TourOverlay(steps: List<TourStep>) {
    val i = AppTour.step.coerceIn(0, steps.lastIndex)
    val st = steps[i]
    BackHandler { if (i > 0) AppTour.back() else AppTour.skip() }
    val density = androidx.compose.ui.platform.LocalDensity.current
    var origin by remember { mutableStateOf(Offset.Zero) }
    var area by remember { mutableStateOf(IntSize.Zero) }
    val grow = with(density) { 6.dp.toPx() }
    val spots = if (st.fingers) {
        // مكان على الصفحة لإصبعين
        val w = with(density) { 130.dp.toPx() }
        val h = with(density) { 96.dp.toPx() }
        listOf(Rect(Offset(area.width * 0.64f - w / 2f, area.height * 0.62f), Size(w, h)))
    } else st.spots.mapNotNull { AppTour.anchors[it] }.map { it.translate(-origin.x, -origin.y).inflate(grow) }
    val shown = remember { Animatable(0f) }
    LaunchedEffect(i) { shown.snapTo(0f); shown.animateTo(1f, tween(Motion.ENTER)) }
    val pulse = if (st.fingers) rememberInfiniteTransition(label = "tap").animateFloat(0f, 1f, infiniteRepeatable(tween(1400), RepeatMode.Restart), label = "tap") else null

    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInWindow() }.onSizeChanged { area = it }.blockAll()) {
        Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
            val r = CornerRadius(st.radius.toPx())
            drawRect(Color.Black.copy(alpha = 0.62f))
            for (s in spots) {
                drawRoundRect(Color.Black, s.topLeft, s.size, r, blendMode = BlendMode.Clear)
                drawRoundRect(Color.White, s.topLeft, s.size, r, style = Stroke(2.5.dp.toPx()))
            }
            pulse?.let { p ->
                val w = sin(p.value * PI.toFloat())
                val b = spots[0]
                for (o in listOf(Offset(b.left + b.width * 0.3f, b.center.y + 10.dp.toPx()), Offset(b.left + b.width * 0.7f, b.center.y - 10.dp.toPx()))) {
                    drawCircle(Color(0x40FF9F0A), (22 + 6 * w).dp.toPx(), o)
                    drawCircle(Color(0xE6FF9F0A), (12 - 2 * w).dp.toPx(), o)
                    drawCircle(Color.White, (12 - 2 * w).dp.toPx(), o, style = Stroke(2.dp.toPx()))
                }
            }
        }
        // البطاقة تتبع آخر بقعة (الشريط الذي فُتح)، والسهم إليها
        val target = spots.lastOrNull()
        Layout(
            content = {
                TourCard(st, i, steps.size)
                for (turn in listOf(0f, 180f, 270f, 90f)) Canvas(Modifier.size(22.dp).graphicsLayer { rotationZ = turn }) {
                    drawPath(Path().apply { moveTo(0f, size.height * 0.52f); lineTo(size.width / 2f, 0f); lineTo(size.width, size.height * 0.52f); close() }, DlgColors.card)
                }
            },
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = shown.value }
        ) { m, cs ->
            val margin = 14.dp.roundToPx()
            val maxW = (if (st.tools) 380.dp else 344.dp).roundToPx().coerceAtMost(cs.maxWidth - 2 * margin)
            val card = m[0].measure(cs.copy(minWidth = maxW, maxWidth = maxW, minHeight = 0, maxHeight = (cs.maxHeight - 2 * margin).coerceAtLeast(0)))
            val arrows = (1..4).map { m[it].measure(cs.copy(minWidth = 0, minHeight = 0)) }
            val p = placeTour(IntSize(cs.maxWidth, cs.maxHeight), IntSize(card.width, card.height), target, 18.dp.roundToPx(), margin)
            layout(cs.maxWidth, cs.maxHeight) {
                val half = arrows[0].width / 2
                val out = 11.dp.roundToPx()
                val ax = p.arrow.coerceIn(p.x + 2 * half, p.x + card.width - 2 * half) - half
                val ay = p.arrow.coerceIn(p.y + 2 * half, maxOf(p.y + 2 * half, p.y + card.height - 2 * half)) - half
                when (p.side) {
                    TourPlace.Side.BELOW -> arrows[0].place(ax, p.y - out)
                    TourPlace.Side.ABOVE -> arrows[1].place(ax, p.y + card.height - out)
                    TourPlace.Side.RIGHT -> arrows[2].place(p.x - out, ay)
                    TourPlace.Side.LEFT -> arrows[3].place(p.x + card.width - out, ay)
                    TourPlace.Side.CENTER -> {}
                }
                card.place(p.x, p.y)
            }
        }
    }
}

@Composable
private fun TourCard(st: TourStep, i: Int, count: Int) {
    val last = i == count - 1
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(DlgColors.card).verticalScroll(rememberScrollState())
            .padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 16.dp)
    ) {
        Row(Modifier.heightIn(min = 34.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(st.title, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.ExtraBold, color = DlgColors.text, modifier = Modifier.weight(1f))
            if (!last) SkipText { AppTour.skip() }
        }
        Text(st.body, fontSize = 14.sp, lineHeight = 21.sp, color = DlgColors.sub, modifier = Modifier.padding(top = 2.dp))
        if (st.tools) Row(
            Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(DlgColors.secondary)
                .clickable { AppTour.skip(); AppTour.toolsOpen = true }.heightIn(min = 44.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PhIcon(R.drawable.ph_sliders, DlgColors.text, 19.dp)
            Spacer(Modifier.width(10.dp))
            Text(L("عرض كل الأدوات", "See all tools"), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = DlgColors.text, modifier = Modifier.weight(1f))
            Text(if (I18n.english) "›" else "‹", fontSize = 18.sp, color = DlgColors.sub)
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (count > 1) repeat(count) { j ->
                    Box(Modifier.size(if (j == i) 16.dp else 6.dp, 6.dp).clip(CircleShape).background(if (j == i) Lib.accent else DlgColors.border))
                }
            }
            if (i > 0) TourButton(L("السابق", "Back"), false) { AppTour.back() }
            TourButton(if (last) L("تم", "Done") else L("التالي", "Next"), true) { AppTour.next(count) }
        }
    }
}
