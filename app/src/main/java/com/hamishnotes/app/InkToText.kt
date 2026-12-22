package com.hamishnotes.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizerOptions
import java.util.UUID
import kotlin.math.abs
import kotlin.math.hypot
import com.google.mlkit.vision.digitalink.recognition.Ink as MlInk

/**
 * تحويل الكتابة اليدوية المحددة (بالتحديد الحر) إلى نص: سطرًا سطرًا، بالعربية أو الإنجليزية.
 * يحتاج تنزيل حزمة اللغة مرة واحدة (نحو 20 ميغابايت)، ثم يعمل دون إنترنت.
 */
object InkToText {
    private fun part(v: List<Float>, p: Float): Float = v.sorted().let { it[((it.size - 1) * p).toInt()] }

    /** ارتفاع الكتابة المعتاد في هذه الخطوط (الحروف لا النقاط). */
    internal fun writingHeight(strokes: List<Ink>): Float {
        val hs = strokes.filter { it.pts.isNotEmpty() }.map { s -> s.pts.maxOf { it.y } - s.pts.minOf { it.y } }
        if (hs.isEmpty()) return 0.004f
        val big = part(hs, 0.7f)
        return part(hs.filter { it >= 0.3f * big }, 0.6f).coerceAtLeast(0.002f)
    }

    /** شطب أو شخبطة: القلم يذهب ويعود مرات كثيرة في مكان واحد، وليس حروفًا. */
    internal fun scratch(s: Ink, height: Float): Boolean {
        if (s.pts.size < 12) return false
        val h = s.pts.maxOf { it.y } - s.pts.minOf { it.y }
        if (h < 1.3f * height) return false
        var turns = 0
        var from = s.pts[0].y
        var dir = 0
        for (p in s.pts) {
            val d = p.y - from
            if (dir == 0 || d * dir > 0) {
                if (abs(d) > 0.45f * h || dir != 0) {
                    if (dir == 0) dir = if (d > 0) 1 else -1
                    from = p.y
                }
            } else if (abs(d) > 0.45f * h) {
                turns++
                dir = -dir
                from = p.y
            }
        }
        return turns >= 6
    }

    /** خط قلم مع حدوده ومتوسط ارتفاع نقاطه (cy): لا يسحبه ذيل حرف نازل مثل y بقدر ما يسحبه منتصف الحدود. */
    private class Mark(val ink: Ink, val order: Int) {
        val l = ink.pts.minOf { it.x }
        val r = ink.pts.maxOf { it.x }
        val t = ink.pts.minOf { it.y }
        val b = ink.pts.maxOf { it.y }
        val h = b - t
        val cy = (ink.pts.sumOf { it.y.toDouble() } / ink.pts.size).toFloat()

        /** الفراغ بين حدود الخطين (صفر إن تداخلا). */
        fun gapX(o: Mark) = maxOf(0f, l - o.r, o.l - r)
        fun distance(o: Mark) = hypot(gapX(o), maxOf(0f, t - o.b, o.t - b))
    }

    /** الارتفاع المعتاد للحروف: وسيط الخطوط دون النقاط والتشكيل، فلا يضخّمه خط طويل أو شخبطة. */
    private fun typicalHeight(heights: List<Float>): Float {
        val hs = heights.sorted()
        val main = hs.filter { it >= hs[hs.size * 3 / 4] * 0.35f }
        return main[main.size / 2].coerceAtLeast(1e-4f)
    }

    /**
     * يقسم الخطوط إلى أسطر (من الأعلى للأسفل، وخطوط كل سطر بترتيب كتابتها).
     * كل سطر يُتتبَّع بمتوسط ارتفاع آخر حروفه لا بحدوده، فلا يكبر بسبب حرف نازل أو خط مائل حتى يبتلع
     * السطر الذي تحته، ويبقى السطر المكتوب بميل سطرًا واحدًا.
     */
    fun lines(strokes: List<Ink>): List<List<Ink>> {
        val marks = strokes.filter { it.pts.isNotEmpty() && !it.fill }.mapIndexed { i, s -> Mark(s, i) }
        return group(marks)
            .sortedBy { g -> g.sumOf { it.cy.toDouble() } / g.size }
            .map { g -> g.sortedBy { it.order }.map { it.ink } }
    }

    private fun group(marks: List<Mark>): List<List<Mark>> {
        if (marks.isEmpty()) return emptyList()
        val typ = typicalHeight(marks.map { it.h })
        val small = marks.filter { it.h < typ * 0.35f }
        val big = marks.filter { it.h > typ * 2.5f }
        val letters = marks.filter { it.h >= typ * 0.35f && it.h <= typ * 2.5f }
        // نقاط أو شرطات بلا أي حرف
        if (letters.isEmpty()) return track(marks, typ)
        val lines = track(letters, typ)

        // خط أطول من الحروف (قوس، حرف كبير): من السطر الذي يتوسطه، وإلا فهو كتابة كبيرة أو شخبطة تُقسَّم وحدها
        val apart = ArrayList<Mark>()
        for (m in big) {
            val line = if (m.h > typ * 3.5f) null else nearestLine(m, lines, typ * 0.5f, typ * 6f)
            if (line != null) line.add(m) else apart.add(m)
        }
        // النقاط والتشكيل والشرطات: إلى سطر أقرب حرف إليها، وإلا إلى السطر الذي تقع على امتداده
        val loose = ArrayList<Mark>()
        val anchors = lines.flatMap { line -> line.map { it to line } }
        for (m in small) {
            val near = anchors.minByOrNull { (a, _) -> m.distance(a) }
            val line = if (near != null && m.distance(near.first) <= typ * 1.5f) near.second
            else nearestLine(m, lines, typ * 0.8f, typ * 6f)
            if (line != null) line.add(m) else loose.add(m)
        }
        val rest = ArrayList<List<Mark>>()
        // كل نداء يستبعد خطوط الارتفاع المعتاد، فالعدد ينقص دائمًا
        if (apart.isNotEmpty()) rest.addAll(group(apart))
        if (loose.isNotEmpty()) rest.addAll(group(loose))
        return lines + rest
    }

    /** ارتفاع السطر عند موضع [m]: متوسط أقرب خطوطه أفقيًا. */
    private fun levelAt(line: List<Mark>, m: Mark): Float =
        line.sortedBy { it.gapX(m) }.take(3).map { it.cy }.average().toFloat()

    /** كم يتقاطع الخط رأسيًا مع جاراته في السطر (نسبةً إلى الأقصر منهما). */
    private fun shared(line: List<Mark>, m: Mark): Float {
        val near = line.sortedBy { it.gapX(m) }.take(3)
        val t = near.map { it.t }.sorted()[near.size / 2]
        val b = near.map { it.b }.sorted()[near.size / 2]
        return ((minOf(b, m.b) - maxOf(t, m.t)) / minOf(b - t, m.h).coerceAtLeast(1e-6f)).coerceIn(0f, 1f)
    }

    private fun nearestLine(m: Mark, lines: List<MutableList<Mark>>, maxDy: Float, maxDx: Float): MutableList<Mark>? =
        lines.filter { line -> line.minOf { it.gapX(m) } <= maxDx }
            .map { it to abs(levelAt(it, m) - m.cy) }
            .filter { it.second <= maxDy }
            .minByOrNull { it.second }?.first

    private fun track(letters: List<Mark>, typ: Float): List<MutableList<Mark>> {
        val lines = ArrayList<MutableList<Mark>>()
        fun level(line: List<Mark>) = line.takeLast(4).map { it.cy }.average().toFloat()
        for (m in letters.sortedBy { it.l }) {
            val line = lines.minByOrNull { abs(level(it) - m.cy) }
            if (line != null && abs(level(line) - m.cy) <= typ * 0.8f) line.add(m) else lines.add(mutableListOf(m))
        }
        // سطر بدأ بحرف مرتفع أو منخفض فانقسم: جزآن على نفس الارتفاع عند موضع التقائهما سطر واحد
        var merged = true
        while (merged) {
            merged = false
            search@ for (a in lines.sortedBy { it.size }) for (b in lines) {
                if (a === b || a.size > b.size) continue
                // سطر بعيد رأسيًا: لا حاجة لمقارنة حروفه
                val mid = a.map { it.cy }.average()
                if (mid < b.minOf { it.cy } - typ * 1.1f || mid > b.maxOf { it.cy } + typ * 1.1f) continue
                val apart = a.map { abs(levelAt(b, it) - it.cy) }.average()
                // حروف نازلة أو مرتفعة (y، g) متوسطها أبعد، لكنها تتقاطع مع ارتفاع جاراتها
                if (apart <= typ * 0.55f || (apart <= typ * 1.1f && a.map { shared(b, it) }.average() >= 0.5f)) {
                    b.addAll(a)
                    b.sortBy { it.l }
                    lines.removeAll { it === a }
                    merged = true
                    break@search
                }
            }
        }
        return lines
    }
}

@Composable
fun InkToTextDialog(s: DocSession, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val sel = s.lassoSel ?: return
    var arabic by remember { mutableStateOf(!I18n.english) }
    var text by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(true) }
    var removeInk by remember { mutableStateOf(true) }

    DisposableEffect(arabic) {
        var alive = true
        busy = true
        text = ""
        // فحص مستقل داخل الخاصية نفسها، فلا يكفي تعديل بوّابة واحدة لفتحها
        if (!Premium.confirm()) {
            status = L("هذه الميزة من مزايا Premium", "This is a Premium feature")
            busy = false
            return@DisposableEffect onDispose { alive = false }
        }
        status = L("جارٍ تجهيز حزمة اللغة…", "Preparing language pack…")
        val id = DigitalInkRecognitionModelIdentifier.fromLanguageTag(if (arabic) "ar" else "en-US")
        if (id == null) {
            status = L("هذه اللغة غير مدعومة", "This language isn’t supported")
            busy = false
        } else {
            val model = DigitalInkRecognitionModel.builder(id).build()
            val recognizer = DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(model).build())
            RemoteModelManager.getInstance().download(model, DownloadConditions.Builder().build())
                .addOnSuccessListener {
                    if (!alive) return@addOnSuccessListener
                    status = L("جارٍ التعرّف على الكتابة…", "Recognizing handwriting…")
                    val groups = InkToText.lines(sel.strokes)
                    val results = arrayOfNulls<String>(groups.size)
                    var left = groups.size
                    if (left == 0) {
                        busy = false
                        status = ""
                    }
                    groups.forEachIndexed { i, g ->
                        val b = MlInk.builder()
                        g.forEach { st ->
                            val sb = MlInk.Stroke.builder()
                            st.pts.forEach { p -> sb.addPoint(MlInk.Point.create(p.x * 1000f, p.y * 1000f)) }
                            b.addStroke(sb.build())
                        }
                        recognizer.recognize(b.build())
                            .addOnSuccessListener { r -> results[i] = r.candidates.firstOrNull()?.text ?: "" }
                            .addOnFailureListener { results[i] = "" }
                            .addOnCompleteListener {
                                left--
                                if (left == 0 && alive) {
                                    text = results.filterNotNull().filter { it.isNotBlank() }.joinToString("\n")
                                    busy = false
                                    status = if (text.isBlank()) L("لم يُتعرّف على نص", "No text recognized") else ""
                                }
                            }
                    }
                }
                .addOnFailureListener {
                    if (!alive) return@addOnFailureListener
                    busy = false
                    status = L(
                        "تعذر تنزيل حزمة اللغة. تحتاج إنترنت أول مرة، وقد لا تعمل على أجهزة بدون خدمات Google.",
                        "Could not download the language pack. It needs internet the first time and may not work without Google services."
                    )
                }
            return@DisposableEffect onDispose {
                alive = false
                recognizer.close()
            }
        }
        onDispose { alive = false }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L("تحويل الكتابة إلى نص", "Handwriting to text")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoiceChip("العربية", arabic) { arabic = true }
                    ChoiceChip("English", !arabic) { arabic = false }
                }
                if (busy) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(status, fontSize = 14.sp)
                    }
                } else {
                    if (status.isNotEmpty()) Text(status, fontSize = 13.sp, color = Palette.TextSecondary)
                    OutlinedTextField(
                        value = text, onValueChange = { text = it },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp)
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = removeInk, onCheckedChange = { removeInk = it })
                        Text(L("احذف الكتابة اليدوية بعد الإدراج", "Remove the handwriting after inserting"), fontSize = 13.sp)
                    }
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(enabled = !busy && text.isNotBlank(), onClick = {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("MyNotes", text))
                    AppController.say(MsgKind.DONE, L("تم النسخ", "Copied"))
                }) { Text(L("نسخ", "Copy")) }
                TextButton(enabled = !busy && text.isNotBlank(), onClick = {
                    val bb = s.lassoBounds()
                    val color = sel.strokes.firstOrNull()?.color ?: Palette.NavyText
                    val lineCount = text.lines().size.coerceAtLeast(1)
                    val size = if (bb != null) ((bb[3] - bb[1]) / lineCount * 0.55f).coerceIn(0.012f, 0.05f) else 0.024f
                    if (removeInk) s.lassoDelete()
                    s.addTextBox(
                        TextBox(
                            id = UUID.randomUUID().toString(), page = sel.page,
                            x = bb?.get(0) ?: 0.1f, y = bb?.get(1) ?: 0.1f,
                            w = ((bb?.let { it[2] - it[0] } ?: 0.5f) * 1.15f).coerceIn(0.2f, 0.9f),
                            text = text.trim(), color = color, size = size
                        )
                    )
                    onDismiss()
                }) { Text(L("إدراج كنص", "Insert as text")) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L("إلغاء", "Cancel")) } }
    )
}
