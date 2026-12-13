package com.hamishnotes.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.launch
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * أزرار مؤقت الدراسة (25 دقيقة دراسة ثم 5 راحة)، نفسها داخل وضع التركيز وخارجه:
 * تشغيل، ثم إيقاف مؤقت / متابعة، وإنهاء.
 */
@Composable
fun PomodoroControl(showStartLabel: Boolean = true) {
    val c = AppController
    val shape = RoundedCornerShape(10.dp)
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (c.pomoPhase == 0) {
            Row(
                Modifier.clip(shape).clickable { c.startPomodoro() }
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PhIcon(R.drawable.ph_timer, Palette.NavyText, 20.dp, L("تشغيل مؤقت الدراسة", "Start study timer"))
                if (showStartLabel) {
                    Spacer(Modifier.width(6.dp))
                    Text(L("مؤقت ${c.studyMin} د", "Timer ${c.studyMin} min"), color = Palette.NavyText, fontSize = 13.sp)
                }
            }
        } else {
            val left = c.pomoLeftMs / 1000
            val study = c.pomoPhase == 1
            Text(
                (if (study) L("دراسة ", "Study ") else L("راحة ", "Break ")) + "%02d:%02d".format(left / 60, left % 60),
                color = when {
                    c.pomoPaused -> Palette.TextSecondary
                    study -> Palette.NavyText
                    else -> Palette.GoldDeep
                },
                fontWeight = FontWeight.Bold, fontSize = 14.sp,
                modifier = Modifier.padding(horizontal = 6.dp)
            )
            Row(
                Modifier.clip(shape)
                    .clickable { if (c.pomoPaused) c.resumePomodoro() else c.pausePomodoro() }
                    .padding(8.dp)
            ) {
                if (c.pomoPaused) PhIcon(R.drawable.ph_play, Palette.NavyText, 18.dp, L("متابعة المؤقت", "Resume timer"))
                else PhIcon(R.drawable.ph_pause, Palette.NavyText, 18.dp, L("إيقاف مؤقت", "Pause"))
            }
            Row(Modifier.clip(shape).clickable { c.stopPomodoro() }.padding(8.dp)) {
                PhIcon(R.drawable.ph_stop, Palette.TextSecondary, 18.dp, L("إنهاء المؤقت", "Stop timer"))
            }
        }
    }
}

/** زر المؤقت في شريط الأدوات: يبدأ المؤقت ويُظهر النافذة العائمة، ونقطة خضراء عليه ما دام يعمل. */
@Composable
fun TimerToolbarButton() {
    val c = AppController
    val running = c.pomoPhase != 0
    TBtn(selected = false, onClick = {
        if (!running) c.startPomodoro() else c.pomoCollapsed = false
    }) {
        Box {
            PhIcon(R.drawable.ph_timer, Palette.ChromeFg, 22.dp, L("مؤقت الدراسة", "Study timer"))
            if (running) Box(
                Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-2).dp).size(9.dp).clip(CircleShape)
                    .background(if (c.pomoPaused) Color(0xFF9AA3B2) else TimerGreen)
                    .border(1.5.dp, Palette.ChromeBg, CircleShape)
            )
        }
    }
}

private val TimerGreen: Color get() = if (ThemeState.light) Color(0xFF22C55E) else Color(0xFF4ADE80)

/**
 * نافذة مؤقت الدراسة العائمة: تظهر ما دام المؤقت يعمل، وتُسحب إلى أي مكان فوق الصفحة،
 * وتُطوى إلى شريحة صغيرة فيها الوقت فقط. بيضاء في الوضع النهاري وسوداء في الداكن.
 */
@Composable
fun BoxScope.FloatingTimerWindow(startAtBottom: Boolean = false) {
    val c = AppController
    if (c.pomoPhase == 0) return
    val density = LocalDensity.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var size by remember { mutableStateOf(IntSize.Zero) }
    // أثناء السحب: النافذة تتبع الإصبع وقد يخرج جزء منها من الشاشة
    var dragging by remember { mutableStateOf(false) }
    var finger by remember { mutableStateOf(Offset.Zero) }      // موضع الإصبع داخل النافذة
    var shrinkTarget by remember { mutableStateOf(1f) }
    val shrink by androidx.compose.animation.core.animateFloatAsState(
        shrinkTarget, androidx.compose.animation.core.spring(stiffness = 520f), label = "edgeShrink"
    )
    val fold = rememberFoldAnimation()
    BoxWithConstraints(Modifier.matchParentSize()) {
        val maxW = constraints.maxWidth.toFloat()
        val maxH = constraints.maxHeight.toFloat()
        val margin = with(density) { 16.dp.toPx() }
        fun clamp(p: Offset) = Offset(
            p.x.coerceIn(0f, (maxW - size.width).coerceAtLeast(0f)),
            p.y.coerceIn(0f, (maxH - size.height).coerceAtLeast(0f))
        )
        // موضعه الأول: أعلى الصفحة في المحرر، وأسفلها في المكتبة كي لا يغطي أزرار الرأس
        val raw = c.pomoWindowPos ?: Offset(maxW - size.width - margin, if (startAtBottom) maxH - size.height - margin else margin)
        val pos = if (dragging) raw else clamp(raw)
        val rightSide = pos.x + size.width / 2f > maxW / 2f
        val shape = RoundedCornerShape(if (c.pomoCollapsed) 20.dp else 22.dp)
        Box(
            Modifier.align(AbsoluteAlignment.TopLeft)
                .absoluteOffset { IntOffset(pos.x.roundToInt(), pos.y.roundToInt()) }
                .onSizeChanged { n ->
                    // فتح الشريحة أو طيّ النافذة: تبقى ملتصقة بالحافة القريبة منها (اليمنى تحتفظ بحافتها اليمنى)
                    val old = size
                    if (old != IntSize.Zero && n.width != old.width && c.pomoWindowPos != null && pos.x + old.width / 2f > maxW / 2f) {
                        c.pomoWindowPos = Offset(pos.x + old.width - n.width, pos.y)
                    }
                    size = n
                }
                .pointerInput(maxW, maxH, size) {
                    detectDragGestures(
                        onDragStart = { at -> dragging = true; finger = at; c.pomoWindowPos = pos },
                        onDragEnd = {
                            dragging = false
                            shrinkTarget = 1f
                            val cur = c.pomoWindowPos ?: pos
                            val fx = cur.x + finger.x
                            val fy = cur.y + finger.y
                            val near = 36.dp.toPx()
                            if (fx <= near || fx >= maxW - near) {
                                // الإصبع لمس الحافة: تنطوي في مكانه (بارتفاع الإصبع)، والشريحة لا تخرج من الشاشة
                                val right = fx >= maxW - near
                                val chipH = 40.dp.toPx()
                                c.pomoWindowPos = Offset(if (right) maxW - size.width else 0f, (fy - chipH / 2f).coerceIn(0f, maxH - chipH))
                                c.pomoCollapsed = true
                            } else {
                                // بعيدًا عن الحافة: تلتصق بأقرب حافة وهي كاملة داخل الشاشة
                                val y = cur.y.coerceIn(0f, (maxH - size.height).coerceAtLeast(0f))
                                val startX = cur.x
                                val destX = if (fx > maxW / 2f) (maxW - size.width - margin).coerceAtLeast(0f) else margin.coerceAtMost((maxW - size.width).coerceAtLeast(0f))
                                scope.launch {
                                    androidx.compose.animation.core.animate(startX, destX, animationSpec = androidx.compose.animation.core.tween(240, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { v, _ ->
                                        c.pomoWindowPos = Offset(v, y)
                                    }
                                }
                            }
                        },
                        onDragCancel = { dragging = false; shrinkTarget = 1f }
                    ) { ch, d ->
                        ch.consume()
                        finger = ch.position
                        val cur = (c.pomoWindowPos ?: pos) + d
                        c.pomoWindowPos = cur
                        shrinkTarget = edgeShrinkTarget(edgeDistance(cur.x + ch.position.x, maxW), density.density)
                    }
                }
                .graphicsLayer {
                    val sc = shrink
                    scaleX = sc; scaleY = sc
                    transformOrigin = if (dragging && size.width > 0 && size.height > 0)
                        TransformOrigin((finger.x / size.width).coerceIn(0f, 1f), (finger.y / size.height).coerceIn(0f, 1f))
                    else TransformOrigin(if (rightSide) 1f else 0f, 0.5f)
                }
                .shadow(10.dp, shape)
                .background(Palette.BarBg, shape)
                .border(if (c.pomoCollapsed) 2.dp else 1.dp, if (c.pomoCollapsed) timerAccent() else Palette.BarLine, shape)
                .clip(shape)
                .animateContentSize(foldSizeSpec(), if (rightSide) AbsoluteAlignment.TopRight else AbsoluteAlignment.TopLeft)
        ) {
            Box(
                Modifier
                    .wrapContentSize(if (rightSide) AbsoluteAlignment.TopRight else AbsoluteAlignment.TopLeft, unbounded = true)
                    .graphicsLayer { alpha = fold.content.value }
            ) {
                if (c.pomoCollapsed) TimerChip() else TimerPanel()
            }
        }
    }
}

/** بُعد الإصبع عن أقرب حافة جانبية للشاشة. */
internal fun edgeDistance(x: Float, width: Float): Float = minOf(x, width - x)

/** تصغير النافذة كلما اقترب الإصبع من الحافة: يبدأ على بعد 150dp ويبلغ 80% عند 36dp. */
internal fun edgeShrinkTarget(dist: Float, density: Float): Float {
    val far = 150f * density
    val near = 36f * density
    val t = ((far - dist) / (far - near)).coerceIn(0f, 1f)
    return 1f - 0.2f * t
}

/**
 * حركة الفتح والإغلاق: حجم البطاقة نفسه يتمدد من الشريحة إلى النافذة (أو ينكمش إليها) بنابض خفيف،
 * والمحتوى الجديد يظهر تدريجيًا: عند الفتح بعد أن يكاد التمدد ينتهي، وعند الإغلاق أثناء الانكماش. لا نبضة بعد الإغلاق.
 */
internal class FoldAnimation {
    val content = androidx.compose.animation.core.Animatable(1f)
}

/** نابض تمدد البطاقة وانكماشها (نحو ثلث ثانية مع تجاوز خفيف). */
internal fun <T> foldSizeSpec() = androidx.compose.animation.core.spring<T>(dampingRatio = 0.72f, stiffness = 380f)

@Composable
internal fun rememberFoldAnimation(): FoldAnimation {
    val c = AppController
    val f = remember { FoldAnimation() }
    var first by remember { mutableStateOf(true) }
    androidx.compose.runtime.LaunchedEffect(c.pomoCollapsed) {
        if (first) { first = false; return@LaunchedEffect }
        f.content.snapTo(0f)
        if (!c.pomoCollapsed) {
            f.content.animateTo(1f, androidx.compose.animation.core.tween(200))
        } else {
            f.content.animateTo(1f, androidx.compose.animation.core.tween(200))
        }
    }
    return f
}

private fun timerText(ms: Long): String { val s = ms / 1000; return "%02d:%02d".format(s / 60, s % 60) }

/** الشكل المصغّر: نقطة الحالة والوقت وزر لفتح النافذة. */
@Composable
private fun TimerChip() {
    val c = AppController
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    Row(
        Modifier
            .pointerInput(c.pomoDoubleTap) {
                // ضغطة: تفتح النافذة؛ ضغطتان (إن فُعّل في الإعدادات): إيقاف مؤقت / استئناف
                if (c.pomoDoubleTap) detectTapGestures(
                    onTap = { c.pomoCollapsed = false },
                    onDoubleTap = {
                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                        if (c.pomoPaused) c.resumePomodoro() else c.pausePomodoro()
                    }
                ) else detectTapGestures(onTap = { c.pomoCollapsed = false })
            }
            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (c.pomoPaused) PhIcon(R.drawable.ph_pause, timerAccent(), 12.dp)
        else Box(Modifier.size(8.dp).clip(CircleShape).background(timerAccent()))
        Spacer(Modifier.width(8.dp))
        Text(timerText(c.pomoLeftMs), color = Palette.BarFg, fontWeight = FontWeight.Bold, fontSize = 15.sp, style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"))
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier.size(28.dp).clip(RoundedCornerShape(9.dp)).background(Palette.SoftFill),
            contentAlignment = Alignment.Center
        ) { PhIcon(R.drawable.ph_caret_down, Palette.BarFg, 14.dp, L("فتح المؤقت", "Open timer")) }
    }
}

/** لون الحالة: أزرق للدراسة، أخضر للراحة، رمادي عند الإيقاف المؤقت. */
@Composable
private fun timerAccent(): Color {
    val c = AppController
    return when {
        c.pomoPaused -> Color(0xFF9AA3B2)
        c.pomoPhase == 2 -> TimerGreen
        else -> if (ThemeState.light) Color(0xFF1265DB) else Color(0xFF7FB0FF)
    }
}

/** النافذة الكاملة: الحالة والوقت ورقم الجلسة، وحلقة التقدّم، وأزرار الإيقاف والإنهاء والطيّ. */
@Composable
private fun TimerPanel(onOpenApp: (() -> Unit)? = null) {
    val c = AppController
    val accent = timerAccent()
    val total = c.pomoPhaseMin * 60_000L
    val progress = if (total > 0) (1f - c.pomoLeftMs.toFloat() / total).coerceIn(0f, 1f) else 0f
    Column(Modifier.width(290.dp).padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 14.dp)) {
        // مقبض السحب
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(Modifier.width(36.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Palette.BarFg.copy(alpha = 0.22f)))
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        when {
                            c.pomoPaused -> L("متوقف مؤقتًا", "Paused")
                            c.pomoPhase == 2 -> L("استراحة", "Break")
                            else -> L("جلسة دراسة", "Study session")
                        },
                        color = accent, fontSize = 13.sp, fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    timerText(c.pomoLeftMs), color = Palette.BarFg, fontSize = 32.sp, lineHeight = 36.sp,
                    fontWeight = FontWeight.ExtraBold,
                    // خارج التطبيق: الضغط على الوقت يعيدك إلى الدفتر
                    modifier = if (onOpenApp != null) Modifier.clickable { onOpenApp() } else Modifier,
                    style = androidx.compose.ui.text.TextStyle(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr)
                )
                Text(
                    (if (c.pomoPhase == 2) L("ثم الجلسة ${c.pomoSession + 1}", "Then session ${c.pomoSession + 1}")
                    else L("الجلسة ${c.pomoSession}", "Session ${c.pomoSession}")) +
                        (if (onOpenApp != null) c.activeDocTitle?.let { " · $it" } ?: "" else ""),
                    color = Palette.BarMuted, fontSize = 12.sp, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(12.dp))
            TimerRing(progress, accent)
        }
        Spacer(Modifier.height(10.dp))
        SubjectPicker()
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val lightMode = ThemeState.light
            // إيقاف مؤقت / متابعة
            Row(
                Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (lightMode) Color(0xFF1265DB) else Color(0xFFF2F2F2))
                    .clickable { if (c.pomoPaused) c.resumePomodoro() else c.pausePomodoro() },
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
            ) {
                val fg = if (lightMode) Color.White else Color(0xFF111111)
                PhIcon(if (c.pomoPaused) R.drawable.ph_play else R.drawable.ph_pause, fg, 16.dp)
                Spacer(Modifier.width(6.dp))
                Text(if (c.pomoPaused) L("متابعة", "Resume") else L("إيقاف", "Pause"), color = fg, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
            // إنهاء
            Row(
                Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(12.dp)).background(Palette.SoftFill)
                    .clickable { c.stopPomodoro() },
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
            ) {
                val red = if (lightMode) Color(0xFFB0413E) else Color(0xFFFF8A80)
                PhIcon(R.drawable.ph_stop, red, 16.dp)
                Spacer(Modifier.width(6.dp))
                Text(L("إنهاء", "End"), color = red, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
            // خارج التطبيق: العودة إلى الدفتر
            if (onOpenApp != null) Box(
                Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(Palette.SoftFill)
                    .clickable { onOpenApp() },
                contentAlignment = Alignment.Center
            ) { PhIcon(R.drawable.ph_note, Palette.BarFg, 18.dp, L("العودة إلى الدفتر", "Back to notebook")) }
            // طيّ النافذة
            Box(
                Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(Palette.SoftFill)
                    .clickable { c.pomoCollapsed = true },
                contentAlignment = Alignment.Center
            ) { PhIcon(R.drawable.ph_caret_up, Palette.BarFg, 16.dp, L("طيّ المؤقت", "Collapse timer")) }
        }
    }
}

/** المادة التي يُحسب لها وقت التركيز: سطر يفتح قائمة المواد داخل النافذة نفسها. */
@Composable
private fun SubjectPicker() {
    val c = AppController
    var open by remember { mutableStateOf(false) }
    val none = L("بدون مادة", "No subject")
    val shape = RoundedCornerShape(10.dp)
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clip(shape).background(Palette.SoftFill).clickable { open = !open }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PhIcon(R.drawable.ph_books, Palette.BarMuted, 14.dp)
            Spacer(Modifier.width(6.dp))
            Text(L("المادة: ", "Subject: "), color = Palette.BarMuted, fontSize = 12.sp)
            Text(
                c.pomoSubject.ifEmpty { none }, color = Palette.BarFg, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
            )
            PhIcon(if (open) R.drawable.ph_caret_up else R.drawable.ph_caret_down, Palette.BarMuted, 12.dp)
        }
        if (open) {
            Column(
                Modifier.padding(top = 4.dp).fillMaxWidth().heightIn(max = 168.dp).clip(shape)
                    .border(1.dp, Palette.BarLine, shape)
                    .verticalScroll(androidx.compose.foundation.rememberScrollState())
                    .padding(4.dp)
            ) {
                (c.folders.toList() + "").forEach { f ->
                    val sel = f == c.pomoSubject
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                            .background(if (sel) timerAccent().copy(alpha = 0.18f) else Color.Transparent)
                            .clickable { c.choosePomoSubject(f); open = false }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            f.ifEmpty { none }, color = if (f.isEmpty()) Palette.BarMuted else Palette.BarFg, fontSize = 13.sp,
                            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                        )
                        if (sel) PhIcon(R.drawable.ph_check, timerAccent(), 14.dp)
                    }
                }
            }
        }
    }
}

/** حلقة التقدّم مع النسبة في وسطها. */
@Composable
private fun TimerRing(progress: Float, accent: Color) {
    val track = if (ThemeState.light) Color(0xFFE3EDFC) else Color(0xFF12264A)
    Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val sw = 7.dp.toPx()
            val inset = sw / 2f
            val arcSize = Size(size.width - sw, size.height - sw)
            drawArc(track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(sw))
            drawArc(accent, -90f, 360f * progress, false, Offset(inset, inset), arcSize, style = Stroke(sw, cap = StrokeCap.Round))
        }
        Text("${(progress * 100).roundToInt()}%", color = Palette.BarFg, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

/**
 * نافذة «صورة داخل صورة» عند الخروج من التطبيق والمؤقت يعمل: المرحلة ورقم الجلسة، والوقت كبيرًا،
 * وشريط التقدّم. أزرار الإيقاف والتخطّي والإنهاء يضيفها النظام فوق النافذة.
 */
@Composable
fun PipTimer() {
    val c = AppController
    val accent = timerAccent()
    val total = c.pomoPhaseMin * 60_000L
    val progress = if (total > 0) (1f - c.pomoLeftMs.toFloat() / total).coerceIn(0f, 1f) else 0f
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF141414)), contentAlignment = Alignment.Center) {
        val h = maxHeight.value
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(accent))
                Spacer(Modifier.width(6.dp))
                Text(
                    when {
                        c.pomoPhase == 0 -> L("انتهى المؤقت", "Timer ended")
                        c.pomoPaused -> L("متوقف مؤقتًا", "Paused")
                        c.pomoPhase == 2 -> L("راحة", "Break")
                        else -> L("دراسة · الجلسة ${c.pomoSession}", "Studying · Session ${c.pomoSession}")
                    },
                    color = Color(0xFFB8BEC9), fontSize = (h * 0.09f).coerceIn(10f, 16f).sp, maxLines = 1
                )
            }
            Text(
                timerText(c.pomoLeftMs), color = Color.White, fontWeight = FontWeight.Bold,
                fontSize = (h * 0.34f).coerceIn(22f, 72f).sp, maxLines = 1
            )
            Box(Modifier.fillMaxWidth(0.8f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFF2C3446))) {
                Box(Modifier.fillMaxWidth(progress).height(4.dp).background(accent))
            }
        }
    }
}

/**
 * نافذة المؤقت فوق التطبيقات الأخرى: البطاقة نفسها التي داخل البرنامج (أو الشريحة المطوية)،
 * بإطار رفيع بلا ظل (الظل يُقطع عند حدود النافذة). سحبها يحرّك النافذة على الشاشة (بالبكسل).
 *
 * الشريحة والبطاقة نافذتان منفصلتان، وحجم كل نافذة وموضعها لا يتغيّران أثناء الفتح والطيّ
 * (بعض الأنظمة مثل هواوي تحرّك النافذة بانزلاق بطيء كلما تغيّر حجمها أو موضعها):
 * - [asCard] = false: الشريحة. الضغط عليها يطلب فتح البطاقة ([onExpand]).
 * - [asCard] = true: البطاقة، ونافذتها بحجمها النهائي من البداية. تتمدد داخلها من ركن الشريحة
 *   (مقاسها [chipInner] وإزاحتها العمودية [chipShift] بالبكسل) إلى حجمها الكامل، وعند الطيّ تنكمش إلى الركن
 *   ثم تُبلغ [onCollapsed]. [startOpen]: تظهر مفتوحة دون حركة.
 * البطاقة تُطوى وحدها إلى الشريحة بعد مدة الطيّ التلقائي (الإعدادات) دون لمس.
 */
@Composable
fun OverlayTimerCard(
    asCard: Boolean,
    startOpen: Boolean = false,
    chipInner: () -> IntSize = { IntSize.Zero },
    chipShift: Int = 0,
    skipCollapse: () -> Boolean = { false },
    onChipSize: (IntSize) -> Unit = {},
    onExpand: () -> Unit = {},
    onCollapsed: () -> Unit = {},
    onDragStart: () -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: (finger: Offset) -> Unit,
    edgeDist: (fingerX: Float) -> Float,
    onOpenApp: () -> Unit
) {
    val c = AppController
    if (c.pomoPhase == 0) return
    val density = LocalDensity.current
    // كل لمسة تعيد عدّ ثواني الطيّ التلقائي
    var touches by remember { mutableStateOf(0) }
    if (asCard) androidx.compose.runtime.LaunchedEffect(c.pomoCollapsed, touches, c.pomoFoldSec) {
        if (!c.pomoCollapsed && c.pomoFoldSec > 0) {
            kotlinx.coroutines.delay(c.pomoFoldSec * 1000L)
            c.pomoCollapsed = true
        }
    }
    // الشريحة: طُلب الفتح (ضغطة عليها)
    if (!asCard) androidx.compose.runtime.LaunchedEffect(c.pomoCollapsed) { if (!c.pomoCollapsed) onExpand() }

    // البطاقة: نسبة التمدد (0 = بمقاس الشريحة عند الركن، 1 = كاملة) وظهور المحتوى تدريجيًا
    val prog = remember { androidx.compose.animation.core.Animatable(if (asCard && !startOpen) 0f else 1f) }
    val contentAlpha = remember { androidx.compose.animation.core.Animatable(if (asCard && !startOpen) 0f else 1f) }
    var shift by remember { mutableStateOf(chipShift) }
    // أثناء الانكماش يظهر محتوى الشريحة داخل البطاقة، فتتطابق مع الشريحة حين تظهر مكانها
    var chipContent by remember { mutableStateOf(false) }
    var fullSize by remember { mutableStateOf(IntSize.Zero) }
    if (asCard) androidx.compose.runtime.LaunchedEffect(c.pomoCollapsed) {
        if (!c.pomoCollapsed) {
            if (prog.value < 1f) {
                chipContent = false
                contentAlpha.snapTo(0f)
                launch { contentAlpha.animateTo(1f, androidx.compose.animation.core.tween(200)) }
                prog.animateTo(1f, foldSizeSpec())
            }
        } else {
            if (skipCollapse()) return@LaunchedEffect
            shift = 0
            chipContent = true
            contentAlpha.snapTo(0f)
            launch { contentAlpha.animateTo(1f, androidx.compose.animation.core.tween(200)) }
            prog.animateTo(0f, foldSizeSpec())
            onCollapsed()
        }
    }

    var dragging by remember { mutableStateOf(false) }
    var finger by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var shrinkTarget by remember { mutableStateOf(1f) }
    val shrink by androidx.compose.animation.core.animateFloatAsState(
        shrinkTarget, androidx.compose.animation.core.spring(stiffness = 520f), label = "edgeShrink"
    )
    val right = overlayAnchorRight
    val bottom = overlayAnchorBottom
    val corner = androidx.compose.ui.BiasAbsoluteAlignment(if (right) 1f else -1f, if (bottom) 1f else -1f)
    val chipStyle = !asCard || chipContent
    val radius = with(density) { (if (chipStyle) 20.dp else 22.dp).toPx() }
    val borderW = with(density) { (if (chipStyle) 2.dp else 1.dp).toPx() }
    val borderColor = if (chipStyle) timerAccent() else Palette.BarLine
    val bg = Palette.BarBg
    // هامش شفاف حول البطاقة كي لا تُقصّ حركة التجاوز والنبضة عند حدود النافذة
    val pad = 6.dp
    Box(
        Modifier
            .onSizeChanged { size = it }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        if (e.type == androidx.compose.ui.input.pointer.PointerEventType.Press) touches++
                    }
                }
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { at -> dragging = true; finger = at; onDragStart() },
                    onDragEnd = { dragging = false; shrinkTarget = 1f; onDragEnd(finger) },
                    onDragCancel = { dragging = false; shrinkTarget = 1f; onDragEnd(finger) }
                ) { ch, d ->
                    ch.consume()
                    finger = ch.position
                    onDrag(d)
                    shrinkTarget = edgeShrinkTarget(edgeDist(ch.position.x), density.density)
                }
            }
            .padding(pad)
            .then(if (!asCard) Modifier.onSizeChanged { onChipSize(it) } else Modifier)
            .graphicsLayer {
                val sc = shrink
                scaleX = sc; scaleY = sc
                val p = pad.toPx()
                val w = (size.width - 2 * p).coerceAtLeast(1f)
                val h = (size.height - 2 * p).coerceAtLeast(1f)
                transformOrigin = if (dragging) TransformOrigin(((finger.x - p) / w).coerceIn(0f, 1f), ((finger.y - p) / h).coerceIn(0f, 1f))
                else TransformOrigin(if (right) 1f else 0f, 0.5f)
            }
            .drawWithContent {
                // المستطيل الظاهر: من مقاس الشريحة عند الركن (مع إزاحتها) إلى الحجم الكامل
                val fw = this.size.width
                val fh = this.size.height
                val p = prog.value
                val chip = chipInner()
                val cw = if (asCard && chip.width > 0) chip.width.toFloat().coerceAtMost(fw) else fw
                val chh = if (asCard && chip.height > 0) chip.height.toFloat().coerceAtMost(fh) else fh
                val sx = if (right) fw - cw else 0f
                val sy = (if (bottom) fh - chh else 0f) + shift
                val m = pad.toPx()
                val l = (sx + (0f - sx) * p).coerceAtLeast(-m)
                val t = (sy + (0f - sy) * p).coerceAtLeast(-m)
                val r = (sx + cw + (fw - sx - cw) * p).coerceAtMost(fw + m)
                val b = (sy + chh + (fh - sy - chh) * p).coerceAtMost(fh + m)
                if (r - l < 1f || b - t < 1f) return@drawWithContent
                val path = androidx.compose.ui.graphics.Path().apply {
                    addRoundRect(androidx.compose.ui.geometry.RoundRect(l, t, r, b, androidx.compose.ui.geometry.CornerRadius(radius)))
                }
                clipPath(path) {
                    drawRect(bg)
                    this@drawWithContent.drawContent()
                }
                val h = borderW / 2
                drawRoundRect(
                    borderColor, Offset(l + h, t + h), Size(r - l - borderW, b - t - borderW),
                    androidx.compose.ui.geometry.CornerRadius((radius - h).coerceAtLeast(0f)), style = Stroke(borderW)
                )
            }
    ) {
        val fixed = if (asCard && chipContent && fullSize != IntSize.Zero)
            with(density) { Modifier.size(fullSize.width.toDp(), fullSize.height.toDp()) } else Modifier
        Box(fixed, contentAlignment = corner) {
            Box(Modifier.graphicsLayer { alpha = contentAlpha.value }) {
                if (asCard && !chipContent) Box(Modifier.onSizeChanged { fullSize = it }) { TimerPanel(onOpenApp) }
                else TimerChip()
            }
        }
    }
}

/** جهة الحافة التي التصقت بها نافذة المؤقت فوق التطبيقات (لحركة الطيّ والفتح). */
internal var overlayAnchorRight by mutableStateOf(true)

/** النافذة مثبّتة بالأسفل (في النصف السفلي من الشاشة): تتمدد نحو الأعلى. */
internal var overlayAnchorBottom by mutableStateOf(false)

/** أول تشغيل للمؤقت: طلب إذن «الظهور فوق التطبيقات» كي تبقى نافذة المؤقت ظاهرة خارج التطبيق. */
@Composable
fun OverlayPermissionDialog(onOpenSettings: () -> Unit, onNotNow: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    androidx.compose.ui.window.Dialog(onDismissRequest = onNotNow) {
        Column(
            Modifier.widthIn(max = 420.dp).clip(shape).background(Lib.card).border(1.dp, Lib.line, shape)
                .padding(start = 20.dp, end = 12.dp, top = 20.dp, bottom = 8.dp)
        ) {
            Text(L("إظهار المؤقت فوق التطبيقات الأخرى؟", "Show the timer over other apps?"), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Lib.text)
            Spacer(Modifier.height(8.dp))
            Text(
                L(
                    "تبقى نافذة المؤقت ظاهرة وأنت تستعمل تطبيقات أخرى. فعّل «الظهور فوق التطبيقات الأخرى» لهذا التطبيق.",
                    "The study timer stays on screen while you use other apps. Turn on “Display over other apps” for this app."
                ),
                fontSize = 14.sp, lineHeight = 20.sp, color = Lib.muted, modifier = Modifier.padding(end = 8.dp)
            )
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                androidx.compose.material3.TextButton(onClick = onNotNow) { Text(L("ليس الآن", "Not now"), color = Lib.muted) }
                androidx.compose.material3.TextButton(onClick = onOpenSettings) {
                    Text(L("فتح الإعدادات", "Open settings"), color = Lib.accentDeep, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
