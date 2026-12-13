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
    var size by remember { mutableStateOf(IntSize.Zero) }
    BoxWithConstraints(Modifier.matchParentSize()) {
        val maxW = constraints.maxWidth.toFloat()
        val maxH = constraints.maxHeight.toFloat()
        val margin = with(density) { 16.dp.toPx() }
        fun clamp(p: Offset) = Offset(
            p.x.coerceIn(0f, (maxW - size.width).coerceAtLeast(0f)),
            p.y.coerceIn(0f, (maxH - size.height).coerceAtLeast(0f))
        )
        // موضعه الأول: أعلى الصفحة في المحرر، وأسفلها في المكتبة كي لا يغطي أزرار الرأس
        val pos = clamp(c.pomoWindowPos ?: Offset(maxW - size.width - margin, if (startAtBottom) maxH - size.height - margin else margin))
        val edge = with(density) { 24.dp.toPx() }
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
                .shadow(10.dp, shape)
                .background(Palette.BarBg, shape)
                .border(if (c.pomoCollapsed) 2.dp else 1.dp, if (c.pomoCollapsed) timerAccent() else Palette.BarLine, shape)
                .clip(shape)
                .pointerInput(maxW, maxH, size) {
                    detectDragGestures(onDragEnd = {
                        // إفلات النافذة المفتوحة عند الطرف يطويها فورًا
                        val cur = clamp(c.pomoWindowPos ?: pos)
                        if (!c.pomoCollapsed && (cur.x <= edge || cur.x + size.width >= maxW - edge)) c.pomoCollapsed = true
                    }) { ch, d ->
                        ch.consume()
                        val cur = c.pomoWindowPos ?: pos
                        c.pomoWindowPos = clamp(cur + d)
                    }
                }
        ) {
            if (c.pomoCollapsed) TimerChip() else TimerPanel()
        }
    }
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
        Text(timerText(c.pomoLeftMs), color = Palette.BarFg, fontWeight = FontWeight.Bold, fontSize = 15.sp)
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
 * النافذة الكاملة تُطوى وحدها إلى الشريحة بعد مدة الطيّ التلقائي (الإعدادات) دون لمس.
 */
@Composable
fun OverlayTimerCard(onDragStart: () -> Unit, onDrag: (Offset) -> Unit, onDragEnd: () -> Unit, onOpenApp: () -> Unit) {
    val c = AppController
    if (c.pomoPhase == 0) return
    // كل لمسة تعيد عدّ الثواني العشر
    var touches by remember { mutableStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(c.pomoCollapsed, touches, c.pomoFoldSec) {
        if (!c.pomoCollapsed && c.pomoFoldSec > 0) {
            kotlinx.coroutines.delay(c.pomoFoldSec * 1000L)
            c.pomoCollapsed = true
        }
    }
    val shape = RoundedCornerShape(if (c.pomoCollapsed) 20.dp else 22.dp)
    Box(
        Modifier
            .background(Palette.BarBg, shape)
            .border(if (c.pomoCollapsed) 2.dp else 1.dp, if (c.pomoCollapsed) timerAccent() else Palette.BarLine, shape)
            .clip(shape)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        if (e.type == androidx.compose.ui.input.pointer.PointerEventType.Press) touches++
                    }
                }
            }
            .pointerInput(Unit) {
                detectDragGestures(onDragStart = { onDragStart() }, onDragEnd = onDragEnd, onDragCancel = onDragEnd) { ch, d ->
                    ch.consume()
                    onDrag(d)
                }
            }
    ) {
        if (c.pomoCollapsed) TimerChip() else TimerPanel(onOpenApp)
    }
}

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
