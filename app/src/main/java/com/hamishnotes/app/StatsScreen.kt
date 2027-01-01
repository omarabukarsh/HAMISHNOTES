package com.hamishnotes.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.LocalDate

private fun dayMs(day: LocalDate): Long = AppController.stats[day.toString()] ?: 0L

/** عدد الأيام المتتالية التي قرأت فيها دقيقة أو أكثر (حتى اليوم أو أمس). */
fun studyStreak(): Int {
    var d = LocalDate.now()
    if (dayMs(d) < 60_000L) d = d.minusDays(1)
    var n = 0
    while (dayMs(d) >= 60_000L) {
        n++
        d = d.minusDays(1)
    }
    return n
}

/** تحديد الهدف اليومي بأي عدد من الساعات والدقائق. */
@Composable
internal fun GoalDialog(current: Int, onSave: (Int) -> Unit, onDismiss: () -> Unit) {
    var hours by remember { mutableStateOf((current / 60).toString()) }
    var minutes by remember { mutableStateOf((current % 60).toString()) }
    val total = ((hours.toIntOrNull() ?: 0) * 60 + (minutes.toIntOrNull() ?: 0)).coerceIn(5, 1440)
    AppDialog(
        icon = R.drawable.ph_timer,
        title = L("الهدف اليومي", "Daily goal"),
        subtitle = L("${formatReading(total * 60_000L)} يوميًا", "{1} a day", formatReading(total * 60_000L)),
        confirm = L("حفظ", "Save"),
        onConfirm = { onSave(total) },
        onDismiss = onDismiss
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DlgNumberField(L("الساعات", "Hours"), hours, { hours = it }, 0..24, { n -> L(if (n in 3..10) "ساعات" else "ساعة", "{1|hour|hours}", n) }, Modifier.weight(1f))
            DlgNumberField(L("الدقائق", "Minutes"), minutes, { minutes = it }, 0..59, ::minutesUnit, Modifier.weight(1f))
        }
    }
}

/** لهب صغير بنفس رسم حلقة الهدف. */
@Composable
internal fun Flame(size: Dp) {
    val flamePath = remember {
        androidx.compose.ui.graphics.vector.PathParser()
            .parsePathString("M12,2C12,2 18,7 18,13.5A6,6 0 0 1 6,13.5C6,11 7.2,9.4 8.4,8.2C8.6,9.8 9.4,10.8 10.4,10.8C10.4,7.4 11.6,5 12,2Z")
            .toPath()
    }
    Canvas(Modifier.size(size)) {
        val k = this.size.width / 24f
        withTransform({ scale(k, k, pivot = Offset.Zero) }) { drawPath(flamePath, Color(0xFFE8864A)) }
    }
}
