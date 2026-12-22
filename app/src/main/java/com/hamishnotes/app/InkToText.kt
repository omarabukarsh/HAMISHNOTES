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
import com.google.mlkit.vision.digitalink.recognition.Ink as MlInk

/**
 * تحويل الكتابة اليدوية المحددة (بالتحديد الحر) إلى نص: سطرًا سطرًا، بالعربية أو الإنجليزية.
 * يحتاج تنزيل حزمة اللغة مرة واحدة (نحو 20 ميغابايت)، ثم يعمل دون إنترنت.
 */
object InkToText {
    private class St(val s: Ink) {
        val l = s.pts.minOf { it.x }
        val r = s.pts.maxOf { it.x }
        val t = s.pts.minOf { it.y }
        val b = s.pts.maxOf { it.y }
        val h get() = b - t
        val size get() = maxOf(b - t, r - l)
        /** مركز الثقل: ذيل حرف طويل لا يزيحه كما يزيح منتصف المستطيل. */
        val cy = (s.pts.sumOf { it.y.toDouble() } / s.pts.size).toFloat()
        val cx get() = (l + r) / 2f
    }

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
        val b = St(s)
        if (b.h < 1.3f * height) return false
        var turns = 0
        var from = s.pts[0].y
        var dir = 0
        for (p in s.pts) {
            val d = p.y - from
            if (dir == 0 || d * dir > 0) {
                if (kotlin.math.abs(d) > 0.45f * b.h || dir != 0) {
                    if (dir == 0) dir = if (d > 0) 1 else -1
                    from = p.y
                }
            } else if (kotlin.math.abs(d) > 0.45f * b.h) {
                turns++
                dir = -dir
                from = p.y
            }
        }
        return turns >= 6
    }

    /**
     * يقسم الخطوط إلى أسطر. كل سطر يُتبع من طرفه إلى طرفه بمركز حروفه الأخيرة، فلا يبتلع ما تحته بسبب
     * ذيل «y» أو خط طويل يعبر عدة أسطر؛ والخطوط الأطول من الكتابة بكثير تُجمع وحدها.
     */
    fun lines(strokes: List<Ink>): List<List<Ink>> {
        val all = strokes.filter { it.pts.isNotEmpty() && !it.fill }.map(::St)
        if (all.isEmpty()) return emptyList()
        val lh = writingHeight(all.map { it.s })
        val tall = all.filter { it.h > 2.4f * lh }
        // العناوين الكبيرة والشخبطة: أسطرها مستقلة عن الكتابة العادية
        if (tall.isNotEmpty() && tall.size < all.size) {
            val rest = lines(all.filter { it.h <= 2.4f * lh }.map { it.s })
            val high = lines(tall.map { it.s })
            return join(rest + high, lh).sortedBy { g -> part(g.map { St(it).cy }, 0.5f) }.map { inOrder(it, strokes) }
        }
        val small = all.filter { it.size < 0.35f * lh }
        val main = all.filter { it.size >= 0.35f * lh }.sortedBy { it.cx }
        if (main.isEmpty()) return listOf(all.map { it.s })

        class Row(val items: MutableList<St>) {
            fun end() = part(items.takeLast(6).map { it.cy }, 0.5f)
            fun start() = part(items.take(6).map { it.cy }, 0.5f)
            val l get() = items.minOf { it.l }
            val r get() = items.maxOf { it.r }
        }
        val rows = ArrayList<Row>()
        for (s in main) {
            val best = rows.minByOrNull { kotlin.math.abs(it.end() - s.cy) }
            if (best != null && kotlin.math.abs(best.end() - s.cy) <= 0.6f * lh) best.items.add(s) else rows.add(Row(mutableListOf(s)))
        }
        // قطعة بدأت سطرًا وحدها (حرف له ذيل طويل، شرطة، همزة) تعود إلى السطر الذي تقع بين حروفه
        var again = true
        while (again && rows.size > 1) {
            again = false
            for (a in rows.sortedBy { it.items.size }) {
                val b = rows.filter { it !== a && it.items.size >= a.items.size }.minByOrNull { o -> gap(a.items, o.items) } ?: continue
                val near = b.items.sortedBy { o -> a.items.minOf { maxOf(0f, maxOf(it.l, o.l) - minOf(it.r, o.r)) } }.take(6)
                val away = kotlin.math.abs(part(a.items.map { it.cy }, 0.5f) - part(near.map { it.cy }, 0.5f))
                if (away <= (if (a.items.size <= 2) 0.85f else 0.5f) * lh) {
                    b.items.addAll(a.items)
                    b.items.sortBy { it.cx }
                    rows.removeAll { it === a }
                    again = true
                    break
                }
            }
        }
        // النقاط والهمزات والتشكيل: إلى أقرب حرف
        val far = ArrayList<Ink>()
        for (d in small) {
            val row = rows.minByOrNull { r ->
                r.items.minOf { o ->
                    val dx = maxOf(0f, maxOf(d.l, o.l) - minOf(d.r, o.r))
                    val dy = maxOf(0f, maxOf(d.t, o.t) - minOf(d.b, o.b))
                    dx + dy + 0.15f * kotlin.math.abs(d.cy - o.cy)
                }
            }!!
            // بعيدة عن كل الأسطر: كتابة مستقلة
            val dy = row.items.minOf { o -> maxOf(0f, maxOf(d.t, o.t) - minOf(d.b, o.b)) }
            val dx = row.items.minOf { o -> maxOf(0f, maxOf(d.l, o.l) - minOf(d.r, o.r)) }
            if (dy > 1.2f * lh || dx > 6f * lh) far.add(d.s) else row.items.add(d)
        }
        return join(rows.map { r -> r.items.map { it.s } } + lines(far), lh).sortedBy { g -> part(g.map { St(it).cy }, 0.5f) }.map { inOrder(it, strokes) }
    }

    /** خطوط السطر بترتيب كتابتها. */
    private fun inOrder(g: List<Ink>, strokes: List<Ink>): List<Ink> {
        val set = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Ink, Boolean>()).apply { addAll(g) }
        return strokes.filter { it in set }
    }

    private fun gap(a: List<St>, b: List<St>): Float =
        kotlin.math.abs(part(a.map { it.cy }, 0.5f) - part(b.map { it.cy }, 0.5f)) +
            0.2f * maxOf(0f, maxOf(a.minOf { it.l }, b.minOf { it.l }) - minOf(a.maxOf { it.r }, b.maxOf { it.r }))

    /**
     * مجموعة أغلب خطوطها ملاصقة لحروف سطر آخر وتتقاطع معها في الارتفاع («y» و«g» بذيل طويل، قوس، حرف كُتب وحده)
     * جزء من ذلك السطر. ما يعبر عدة أسطر لا يجمعها.
     */
    private fun join(groups: List<List<Ink>>, lh: Float): List<List<Ink>> {
        val out = groups.map { g -> g.map(::St).toMutableList() }.toMutableList()
        fun touches(a: St, b: List<St>) = a.h < 3.6f * lh && (a.h <= 2.4f * lh || a.r - a.l < 1.6f * lh) && b.any { o ->
            maxOf(a.l, o.l) - minOf(a.r, o.r) < 0.7f * lh && minOf(a.b, o.b) - maxOf(a.t, o.t) >= 0.4f * minOf(a.h, o.h).coerceAtLeast(0.2f * lh) && o.h < 3.6f * lh
        }
        var again = true
        while (again && out.size > 1) {
            again = false
            for (a in out.sortedBy { it.size }) {
                val main = a.filter { it.size >= 0.35f * lh }.ifEmpty { a }
                val b = out.filter { it !== a && it.size >= a.size }.maxByOrNull { o -> main.count { touches(it, o) } } ?: continue
                if (main.count { touches(it, b) } >= 0.6f * main.size) {
                    b.addAll(a)
                    out.removeAll { it === a }
                    again = true
                    break
                }
            }
        }
        return out.map { g -> g.map { it.s } }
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
