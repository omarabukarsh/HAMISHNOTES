package com.hamishnotes.app

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

/** أزمنة قراءة صفحات المستند كلها (نسخة TEST): القراءة العادية والمحسّنة لكل صفحة. */
class ReadTimes(val pages: Int, val old: Map<Int, Long>, val new: Map<Int, Long>) {
    val done: Int get() = new.size
    val total: Long get() = old.values.sum() + new.values.sum()
    fun page(i: Int): Long = (old[i] ?: 0L) + (new[i] ?: 0L)
    val slowest: Int get() = new.keys.maxByOrNull { page(it) } ?: 0
    fun perMinute(ms: Long = total): Double = if (ms <= 0 || done == 0) 0.0 else done * 60_000.0 / ms

    fun report(name: String): String {
        val f = { ms: Long -> String.format(Locale.US, "%.2f", ms / 1000.0) }
        return buildString {
            append("TEST ${BuildConfig.VERSION_NAME} · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}\n")
            append("$name\n")
            append("pages: $done/$pages\n")
            append("total: ${f(total)} s · ${String.format(Locale.US, "%.1f", perMinute())} pages/min\n")
            append("current reading: ${f(old.values.sum())} s\n")
            append("new reading: ${f(new.values.sum())} s\n")
            append("page: current / new (s)\n")
            for (i in new.keys.sorted()) append("${i + 1}: ${f(old[i] ?: 0L)} / ${f(new[i] ?: 0L)}\n")
        }.trim()
    }
}

private fun clock(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) else String.format(Locale.US, "%02d:%02d", s / 60, s % 60)
}

private fun rate(v: Double) = if (v >= 10) Math.round(v).toString() else String.format(Locale.US, "%.1f", v)

/** بطاقة المؤقت أسفل صفحة القراءة (نسخة TEST فقط). */
@Composable
fun ReadTimerCard(s: DocSession) {
    val t = s.readTimes ?: return
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(0L) }
    var small by remember { mutableStateOf(false) }
    val finished = t.done >= t.pages
    LaunchedEffect(finished) {
        while (!finished) {
            now = System.currentTimeMillis()
            kotlinx.coroutines.delay(500)
        }
    }
    val shape = RoundedCornerShape(16.dp)
    Box(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().clip(shape).background(Palette.Surface)
                .border(1.dp, Palette.Divider, shape).padding(16.dp)
        ) {
            // الضغط على العنوان يطوي البطاقة، كي لا تحجب الصفحة أثناء تجربة الملخصات
            Row(Modifier.fillMaxWidth().clickable { small = !small }, horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (finished) L("اكتملت القراءة", "Reading complete") else L("جارٍ قراءة الملف", "Reading the file"),
                    color = Palette.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold
                )
                Text(
                    if (finished) L("${t.pages} صفحة", "${t.pages} pages") else L("الصفحة ${t.done + 1} من ${t.pages}", "Page ${t.done + 1} of ${t.pages}"),
                    color = Palette.TextSecondary, fontSize = 13.sp
                )
            }
            if (small) return@Column
            if (!finished) {
                Spacer(Modifier.height(12.dp))
                Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Palette.GoldSoft)) {
                    Box(Modifier.fillMaxWidth(t.done.toFloat() / t.pages.coerceAtLeast(1)).height(6.dp).clip(RoundedCornerShape(3.dp)).background(Palette.Gold))
                }
            }
            Spacer(Modifier.height(14.dp))
            val running = s.pageStartedAt.let { if (finished || it == 0L) 0L else (now - it).coerceAtLeast(0L) }
            Row(Modifier.fillMaxWidth()) {
                Figure(if (finished) L("وقت الملف كاملًا", "Whole file") else L("الوقت المنقضي", "Elapsed"), clock(t.total + running), Modifier.weight(1f))
                Figure(L("صفحة في الدقيقة", "Pages per minute"), if (t.done == 0) "–" else rate(t.perMinute()), Modifier.weight(1f))
            }
            if (finished) {
                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = Palette.Divider)
                Spacer(Modifier.height(10.dp))
                val sec = { ms: Long -> String.format(Locale.US, "%.1f", ms / 1000.0) + L(" ث", " s") }
                Line(L("متوسط الصفحة", "Average page"), sec(t.total / t.done.coerceAtLeast(1)))
                Line(L("أبطأ صفحة (${t.slowest + 1})", "Slowest page (${t.slowest + 1})"), sec(t.page(t.slowest)))
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CardButton(L("نسخ النتائج", "Copy results"), Color(0xFF1265DB), Color.White, Modifier.weight(1f)) {
                        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("TEST", t.report(s.title)))
                        AppController.say(MsgKind.DONE, L("نُسخت النتائج", "Results copied"))
                    }
                    CardButton(L("قياس من جديد", "Measure again"), Palette.GoldSoft, Palette.GoldDeep, Modifier.weight(1f)) { s.measureAgain() }
                }
            }
        }
    }
}

@Composable
private fun Figure(label: String, value: String, modifier: Modifier) {
    Column(modifier) {
        Text(label, color = Palette.TextSecondary, fontSize = 13.sp)
        Spacer(Modifier.height(4.dp))
        Text(value, color = Palette.TextPrimary, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
private fun Line(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Palette.TextSecondary, fontSize = 13.sp)
        Text(value, color = Palette.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CardButton(text: String, bg: Color, fg: Color, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.height(44.dp).clip(RoundedCornerShape(10.dp)).background(bg).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(text, color = fg, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

/** علامة «TEST» في الشريط العلوي. */
@Composable
fun TestTag() {
    Text(
        "TEST", color = Palette.ChromeFg, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold,
        modifier = Modifier.padding(horizontal = 4.dp).border(1.dp, Palette.ChromeFg, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp)
    )
}
