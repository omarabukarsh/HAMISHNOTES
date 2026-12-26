package com.hamishnotes.app

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat

/** نقطة التسجيل ونصّه: أحمر يُقرأ على خلفية النافذة في الوضعين. */
private val RecRed: Color get() = if (ThemeState.light) Color(0xFFB0413E) else Color(0xFFFF8A80)

/** أرقام بعرض ثابت كي لا يهتز الوقت، ومن اليسار إلى اليمين دائمًا. */
private val Digits = TextStyle(fontFeatureSettings = "tnum", textDirection = TextDirection.Ltr)

/** اتجاه نافذة التسجيل وتنبيهها من لغة البرنامج، لا من لغة الجهاز. */
@Composable
private fun UiDirection(content: @Composable () -> Unit) = CompositionLocalProvider(
    LocalLayoutDirection provides if (I18n.english) LayoutDirection.Ltr else LayoutDirection.Rtl, content = content
)

/** موضع نافذة التسجيل وطيّها ما دام التطبيق يعمل. */
internal object RecordingWindowState : FloatingWindowState {
    override var pos by mutableStateOf<Offset?>(null)
    override var collapsed by mutableStateOf(false)
}

/**
 * زر الميكروفون: ضغطة تبدأ التسجيل فورًا وتُظهر نافذته، وأثناء التسجيل تفتح النافذة إن كانت مطويّة.
 * قبل أول تسجيل فقط يظهر التنبيه القانوني (شروط الاستخدام، البند 4).
 */
@Composable
internal fun rememberRecordStarter(docId: String): () -> Unit {
    val ctx = LocalContext.current
    var notice by remember { mutableStateOf(false) }
    fun begin() {
        if (AudioNotes.start(docId)) RecordingWindowState.collapsed = false
        else AppController.say(MsgKind.ERROR, L("تعذر بدء التسجيل", "Could not start recording"))
    }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) begin() else AppController.say(MsgKind.ERROR, L("يلزم إذن الميكروفون للتسجيل", "Microphone permission is required"))
    }
    fun ask() {
        val granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (granted) begin() else perm.launch(Manifest.permission.RECORD_AUDIO)
    }
    if (notice) RecordNoticeDialog(
        onStart = { notice = false; AppController.markRecordNoticeSeen(); ask() },
        onDismiss = { notice = false }
    )
    return {
        when {
            AudioNotes.recordingDoc != null -> RecordingWindowState.collapsed = false
            !AppController.recordNoticeSeen -> notice = true
            else -> ask()
        }
    }
}

@Composable
internal fun RecordNoticeDialog(onStart: () -> Unit, onDismiss: () -> Unit) {
    // الاتجاه داخل النافذة: Dialog يعيده إلى اتجاه لغة الجهاز
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) { UiDirection {
        val shape = RoundedCornerShape(26.dp)
        Column(
            Modifier.padding(20.dp).widthIn(max = 420.dp).fillMaxWidth()
                .shadow(18.dp, shape).clip(shape).background(DlgColors.card).border(1.dp, DlgColors.border, shape)
                .padding(24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(Palette.GoldSoft),
                    contentAlignment = Alignment.Center
                ) { PhIcon(R.drawable.ph_mic, Palette.GoldDeep, 26.dp) }
                Spacer(Modifier.width(14.dp))
                Text(L("قبل أن تسجّل", "Before you record"), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = DlgColors.text)
            }
            Spacer(Modifier.height(16.dp))
            Text(
                L("تأكد أن لديك إذنًا بالتسجيل من المحاضر أو وفق أنظمة جامعتك.",
                    "Make sure you have permission to record from the lecturer or under your university's rules."),
                fontSize = 15.sp, lineHeight = 25.sp, color = DlgColors.text
            )
            Spacer(Modifier.height(8.dp))
            Text(
                L("كل ما تكتبه أثناء التسجيل يُربط بلحظته.", "Everything you write while recording is linked to its moment."),
                fontSize = 13.sp, lineHeight = 21.sp, color = DlgColors.sub
            )
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DlgButton(L("إلغاء", "Cancel"), primary = false, modifier = Modifier.weight(1f), onClick = onDismiss)
                Box(
                    Modifier.weight(1.6f).height(46.dp).clip(RoundedCornerShape(14.dp)).background(Palette.Danger).clickable(onClick = onStart),
                    contentAlignment = Alignment.Center
                ) { FitText(L("بدء التسجيل", "Start recording"), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
            }
        }
    } }
}

/**
 * نافذة التسجيل العائمة: تظهر ما دام التسجيل يعمل، في أي مستند وفي المكتبة، وتُسحب وتُطوى مثل نافذة المؤقت.
 */
@Composable
fun BoxScope.FloatingRecordingWindow(startAtBottom: Boolean = false) {
    val docId = AudioNotes.recordingDoc ?: return
    val rtl = !I18n.english
    val timer = if (AppController.pomoPhase != 0) TimerWindowState.placed else Rect.Zero
    FloatingWindow(
        RecordingWindowState, RecRed,
        start = { area, w ->
            val margin = 16.dp.toPx()
            val gap = 12.dp.toPx()
            val x = if (rtl) margin else area.width - w.width - margin
            // تحت شريط القلم (وفي المكتبة أسفل الشاشة)، ولا تغطي نافذة المؤقت إن كانت في طريقها
            var y = if (startAtBottom) area.height - w.height - margin else 72.dp.toPx()
            val here = Rect(Offset(x, y), Size(w.width.toFloat(), w.height.toFloat()))
            if (!timer.isEmpty && timer.overlaps(here)) y = if (startAtBottom) timer.top - gap - w.height else timer.bottom + gap
            Offset(x, y)
        },
        bottomSpace = if (startAtBottom) SelectionDockState.space else 0.dp,
        chip = { UiDirection { RecordingChip() } },
        panel = { UiDirection { RecordingPanel(AppController.library.firstOrNull { it.id == docId }?.name ?: "") } }
    )
}

/** الشكل المصغّر: نقطة حمراء والوقت وزر لفتح النافذة. */
@Composable
private fun RecordingChip() {
    Row(
        Modifier.pointerInput(Unit) { detectTapGestures(onTap = { RecordingWindowState.collapsed = false }) }
            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(RecRed))
        Spacer(Modifier.width(8.dp))
        Text(mmss(AudioNotes.recElapsed), color = Palette.BarFg, fontWeight = FontWeight.Bold, fontSize = 15.sp, style = Digits)
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier.size(28.dp).clip(RoundedCornerShape(9.dp)).background(Palette.SoftFill),
            contentAlignment = Alignment.Center
        ) { PhIcon(R.drawable.ph_caret_down, Palette.BarFg, 14.dp, L("فتح نافذة التسجيل", "Open recording window")) }
    }
}

@Composable
private fun RecordingPanel(docName: String) {
    Column(Modifier.width(290.dp).padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 14.dp)) {
        // مقبض السحب
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(Modifier.width(36.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Palette.BarFg.copy(alpha = 0.22f)))
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(RecRed))
            Spacer(Modifier.width(7.dp))
            Text(L("يسجّل الآن", "Recording"), color = RecRed, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Spacer(Modifier.width(12.dp))
            Text(
                docName, color = Palette.BarMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                mmss(AudioNotes.recElapsed), color = Palette.BarFg, fontSize = 32.sp, lineHeight = 40.sp,
                fontWeight = FontWeight.ExtraBold, maxLines = 1, style = Digits
            )
            Spacer(Modifier.width(14.dp))
            SoundLevels(Modifier.weight(1f).height(34.dp))
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(12.dp)).background(Palette.Danger)
                    .clickable {
                        if (AudioNotes.stop()) AppController.say(MsgKind.DONE, L("حُفظ التسجيل في تبويب التسجيلات", "Saved in the Recordings tab"))
                    },
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
            ) {
                PhIcon(R.drawable.ph_stop, Color.White, 16.dp)
                Spacer(Modifier.width(6.dp))
                FitText(L("إنهاء وحفظ", "Stop & save"), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            Box(
                Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(Palette.SoftFill)
                    .clickable { RecordingWindowState.collapsed = true },
                contentAlignment = Alignment.Center
            ) { PhIcon(R.drawable.ph_caret_up, Palette.BarFg, 16.dp, L("طيّ نافذة التسجيل", "Collapse recording window")) }
        }
    }
}

/** مؤشر حي لمستوى الصوت: الأحدث في اليمين والأقدم يبهت نحو اليسار. يُقرأ أثناء الرسم فقط. */
@Composable
private fun SoundLevels(modifier: Modifier) {
    val color = RecRed
    Canvas(modifier) {
        val levels = AudioNotes.levels
        val w = 3.dp.toPx()
        val step = 6.dp.toPx()
        val n = minOf(levels.size, (size.width / step).toInt())
        for (k in 0 until n) {
            val h = w + (size.height - w) * levels[levels.size - 1 - k]
            val x = size.width - w / 2f - k * step
            drawLine(
                color.copy(alpha = 1f - 0.65f * k / LEVELS),
                Offset(x, (size.height - h + w) / 2f), Offset(x, (size.height + h - w) / 2f), w, StrokeCap.Round
            )
        }
    }
}

/** شريط الاستماع أسفل الصفحة. ترتيبه من اليسار إلى اليمين في اللغتين (الرجوع يسارًا والتقديم يمينًا). */
@Composable
fun AudioPlayerBar(rec: AudioNotes.Rec, modifier: Modifier) {
    val shape = RoundedCornerShape(20.dp)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier.shadow(8.dp, shape).background(Palette.BarBg, shape).border(1.dp, Palette.BarLine, shape).padding(7.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            BarKey({ AudioNotes.seekBy(-10_000) }) { SeekLabel("−10") }
            BarKey({ AudioNotes.togglePause() }) {
                if (AudioNotes.paused) PhIcon(R.drawable.ph_play, Palette.GoldDeep, 18.dp, L("متابعة", "Resume"))
                else PhIcon(R.drawable.ph_pause, Palette.GoldDeep, 18.dp, L("إيقاف مؤقت", "Pause"))
            }
            BarKey({ AudioNotes.seekBy(10_000) }) { SeekLabel("+10") }
            Row(Modifier.padding(horizontal = 6.dp)) {
                Text(mmss(AudioNotes.playPos), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Palette.BarFg, maxLines = 1, style = Digits)
                Text(" / " + mmss(rec.durationMs), fontSize = 14.sp, color = Palette.BarMuted, maxLines = 1, style = Digits)
            }
            BarKey({ AudioNotes.stopPlayback() }) { PhIcon(R.drawable.ph_close, Palette.BarFg, 18.dp, L("إيقاف الاستماع", "Stop listening")) }
        }
    }
}

@Composable
private fun SeekLabel(t: String) = Text(t, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Palette.BarFg, maxLines = 1, style = Digits)

@Composable
private fun BarKey(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(Palette.SoftFill).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}
