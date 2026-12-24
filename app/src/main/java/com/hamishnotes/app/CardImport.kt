package com.hamishnotes.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * استيراد بطاقات من ملف نصي يصنعه الذكاء الاصطناعي (أو Anki أو Excel):
 * كل سطر بطاقة «السؤال | الجواب»، ويُقبل أيضًا Tab والفاصلة المنقوطة وCSV بعلامات تنصيص.
 */
object CardImport {
    class Parsed(val cards: List<Pair<String, String>>, val skipped: Int, val joined: Boolean = false, val raw: String = "")

    /** الموجّه الذي يُنسخ للذكاء الاصطناعي، مع عدد البطاقات المطلوب (0 = يختار هو حسب الملف). */
    fun prompt(count: Int): String {
        val p = prompt()
        if (count <= 0) return p
        return p.replace(
            "- غطِّ كل الأفكار المهمة في الملف، ولا تكرر نفس المعلومة.",
            "- اصنع $count بطاقة بالضبط، واختر أهم الأفكار في الملف، ولا تكرر نفس المعلومة."
        ).replace(
            "- Cover every important idea in the file, without repeating the same fact.",
            "- Make exactly $count cards. Pick the most important ideas in the file, without repeating the same fact."
        )
    }

    /** الموجّه الذي يُنسخ للذكاء الاصطناعي ليكتب الملف بالصيغة التي يفهمها البرنامج. */
    fun prompt(): String = L(
        """اصنع بطاقات مراجعة (Flashcards) من الملف المرفق.
القواعد:
- كل بطاقة في سطر واحد بالشكل: السؤال | الجواب
- لا تكتب ترقيمًا ولا عناوين ولا أي نص قبل البطاقات أو بعدها.
- لا تستخدم الرمز | داخل السؤال أو الجواب.
- إذا احتاج الجواب أكثر من سطر فاكتب <br> بدل السطر الجديد.
- سؤال قصير وواضح، وجواب مختصر (جملة أو جملتان).
- غطِّ كل الأفكار المهمة في الملف، ولا تكرر نفس المعلومة.
- اكتب البطاقات بنفس لغة الملف.
- أعطني النتيجة كملف نصي باسم cards.txt، وإن لم تستطع فاكتبها في كتلة نص واحدة.""",
        """Make study flashcards from the attached file.
Rules:
- One card per line, in this form: Question | Answer
- No numbering, no headings, and no text before or after the cards.
- Don't use the | character inside a question or an answer.
- If an answer needs more than one line, write <br> instead of a line break.
- Keep questions short and clear, and answers brief (one or two sentences).
- Cover every important idea in the file, without repeating the same fact.
- Write the cards in the same language as the file.
- Give me the result as a text file named cards.txt; if you can't, put it in a single text block."""
    )

    private val numbering = Regex("^\\s*(?:\\d{1,4}[.)\\-]|[-*•▪●])\\s+")
    private val tags = Regex("<[^>]{1,40}>")
    private val headerWords = setOf(
        "question", "answer", "front", "back", "q", "a", "السؤال", "الجواب", "سؤال", "جواب", "الوجه", "الظهر"
    )

    private fun clean(s: String): String {
        var t = s.trim()
        if (t.length >= 2 && t.startsWith("\"") && t.endsWith("\"")) t = t.substring(1, t.length - 1).replace("\"\"", "\"")
        t = t.replace(Regex("(?i)<br\\s*/?>"), "\n").replace(tags, "")
            .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        // **عريض** من الذكاء الاصطناعي
        t = t.replace("**", "")
        return t.lines().joinToString("\n") { it.trim() }.trim()
    }

    /** سطر CSV بعلامات تنصيص (فاصلة أو فاصلة منقوطة). */
    private fun csvSplit(line: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var quoted = false
        var i = 0
        val sep = if (line.count { it == ';' } > line.count { it == ',' }) ';' else ','
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' && quoted && i + 1 < line.length && line[i + 1] == '"' -> { sb.append('"'); i++ }
                ch == '"' -> quoted = !quoted
                ch == sep && !quoted -> { out.add(sb.toString()); sb.clear() }
                else -> sb.append(ch)
            }
            i++
        }
        out.add(sb.toString())
        return out
    }

    /** سطر يُتجاهل: فارغ، أو سياج كود، أو عنوان، أو فاصل جدول Markdown. */
    private fun ignorable(line: String) =
        line.isEmpty() || line.startsWith("```") || line.startsWith("#") ||
            line.all { it == '|' || it == '-' || it == ':' || it == ' ' }

    private val terminal = Regex("[.!?؟。…:)\\]\"'”»0-9%]$")

    /**
     * ملف «مكسور الأسطر»: نص البطاقات لُفّ في منتصف الجمل (كل سطر يبدأ ببقية جملة السطر السابق)،
     * فيُعرف بأجوبة لا تنتهي بعلامة نهاية جملة، أو بأسطر بلا فاصل بين أسطر فيها فاصل.
     */
    private fun looksWrapped(lines: List<String>): Boolean {
        val withBar = lines.filter { '|' in it.trim().removePrefix("|").removeSuffix("|") }
        if (withBar.size < 3) return false
        val open = withBar.count { !terminal.containsMatchIn(clean(it.trim().removeSuffix("|").substringAfterLast('|'))) }
        // سؤال يبدأ بحرف صغير: بقية جملة من السطر السابق
        val lower = withBar.count { l -> clean(l.replace(numbering, "").trim().removePrefix("|")).firstOrNull()?.isLowerCase() == true }
        val bare = lines.count { '|' !in it }
        return (bare > 0 && open > 0) || (open * 4 >= withBar.size && lower * 4 >= withBar.size)
    }

    /** آخر نهاية جملة في المقطع: ما قبلها جواب، وما بعدها سؤال البطاقة التالية. */
    private val sentenceEnd = Regex("[.!?؟。…]\\s+(?=\\S)")

    /**
     * الأسطر المكسورة: يُجمع النص كله ثم يُقسم عند الفاصل |، وكل مقطع بين فاصلين فيه جواب بطاقة
     * ثم سؤال التالية، يُفصلان عند آخر نهاية جملة. null إن لم يصلح هذا التقسيم.
     */
    private fun parseWrapped(lines: List<String>): List<Pair<String, String>>? {
        // تبقى حدود الأسطر معروفة: إن لم توجد نهاية جملة في مقطع نقسمه عند آخر سطر فيه
        val stream = lines.joinToString("\n") { it.replace(numbering, "").trim().removePrefix("|").removeSuffix("|").trim() }
        val segs = stream.split('|').map { it.trim() }
        if (segs.size < 3) return null
        val out = ArrayList<Pair<String, String>>()
        var q = segs[0]
        for (k in 1 until segs.size) {
            val seg = segs[k]
            if (k == segs.size - 1) {
                out.add(q to seg)
                break
            }
            val m = sentenceEnd.findAll(seg).lastOrNull()
            if (m != null) {
                out.add(q to seg.substring(0, m.range.first + 1))
                q = seg.substring(m.range.last + 1)
            } else {
                val nl = seg.lastIndexOf('\n').takeIf { it > 0 } ?: return null
                out.add(q to seg.substring(0, nl))
                q = seg.substring(nl + 1)
            }
        }
        val cards = out.map { clean(it.first.replace('\n', ' ')) to clean(it.second.replace('\n', ' ')) }
        if (cards.any { it.first.isEmpty() || it.second.isEmpty() }) return null
        return cards
    }

    fun parse(text: String): Parsed {
        val all = text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').lines().map { it.trim() }
        val lines = all.filterNot { ignorable(it) }
        if (looksWrapped(lines)) {
            val w = parseWrapped(lines.filterIndexed { i, l ->
                // صف العناوين (السؤال | الجواب) في أول الملف
                !(i == 0 && l.split('|').map { clean(it).lowercase() }.filter { it.isNotEmpty() }.let { it.size == 2 && it.all { x -> x in headerWords } })
            })
            if (w != null) return Parsed(w, 0, joined = true, raw = text)
        }
        val cards = ArrayList<Pair<String, String>>()
        var skipped = 0
        lines.forEach { line ->
            var l = line.replace(numbering, "")
            // جدول Markdown: | سؤال | جواب |
            if (l.startsWith("|") && l.endsWith("|") && l.length > 2) l = l.substring(1, l.length - 1)
            val parts: List<String>? = when {
                '|' in l -> listOf(l.substringBefore('|'), l.substringAfter('|'))
                '\t' in l -> l.split('\t').let { if (it.size >= 2) listOf(it[0], it[1]) else null }
                l.startsWith("\"") -> csvSplit(l).takeIf { it.size >= 2 }?.let { listOf(it[0], it[1]) }
                ';' in l -> listOf(l.substringBefore(';'), l.substringAfter(';'))
                else -> null
            }
            if (parts == null) { skipped++; return@forEach }
            val f = clean(parts[0])
            val b = clean(parts[1].removeSuffix("|"))
            if (f.isEmpty() || b.isEmpty()) { skipped++; return@forEach }
            // صف العناوين (السؤال | الجواب) لا يُعدّ بطاقة
            if (cards.isEmpty() && f.lowercase() in headerWords && b.lowercase() in headerWords) return@forEach
            cards.add(f to b)
        }
        return Parsed(cards, skipped, raw = text)
    }

    fun readUri(context: Context, uri: Uri): String? = try {
        context.contentResolver.openInputStream(uri)?.use { ins ->
            val bytes = ins.readBytes().let { if (it.size > 5 * 1024 * 1024) it.copyOf(5 * 1024 * 1024) else it }
            when {
                bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> String(bytes, Charsets.UTF_16LE)
                bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> String(bytes, Charsets.UTF_16BE)
                else -> String(bytes, Charsets.UTF_8)
            }
        }
    } catch (t: Throwable) {
        null
    }

    fun nameOf(context: Context, uri: Uri, fallback: String = "cards.txt"): String = try {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (t: Throwable) { null } ?: fallback
}

private enum class CiStage { START, PASTE, PREVIEW }

/** نافذة «استيراد بطاقات»: نسخ الموجّه، ثم اختيار ملف أو لصق نص، ثم معاينة واختيار المادة. */
@Composable
fun CardImportDialog(initialFolder: String, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var stage by remember { mutableStateOf(CiStage.START) }
    var copied by remember { mutableStateOf(false) }
    var pasted by remember { mutableStateOf("") }
    var parsed by remember { mutableStateOf<CardImport.Parsed?>(null) }
    var source by remember { mutableStateOf("") }
    var place by remember { mutableStateOf(CardPlace.folder(initialFolder)) }
    var loading by remember { mutableStateOf(false) }
    // عدد البطاقات الذي يُطلب من الذكاء الاصطناعي (0 = تلقائي)
    var count by remember { mutableStateOf(0) }

    fun show(p: CardImport.Parsed, from: String) {
        if (p.cards.isEmpty()) {
            AppController.say(MsgKind.ERROR, L("لم أجد بطاقات بالشكل «السؤال | الجواب» في هذا النص", "No cards in the form “Question | Answer” were found"))
            return
        }
        parsed = p
        source = from
        stage = CiStage.PREVIEW
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            loading = true
            scope.launch {
                val r = withContext(Dispatchers.IO) {
                    CardImport.readUri(ctx, uri)?.let { CardImport.parse(it) to CardImport.nameOf(ctx, uri) }
                }
                loading = false
                if (r == null) AppController.say(MsgKind.ERROR, L("تعذرت قراءة الملف", "Could not read the file"))
                else show(r.first, r.second)
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val shape = RoundedCornerShape(24.dp)
        Column(
            Modifier.padding(20.dp).widthIn(max = 460.dp).fillMaxWidth()
                .shadow(18.dp, shape).clip(shape).background(DlgColors.card).border(1.dp, DlgColors.border, shape)
                .padding(22.dp)
        ) {
            when (stage) {
                CiStage.START -> {
                    CiTitle(L("استيراد بطاقات", "Import cards"), L("من ملف يصنعه لك الذكاء الاصطناعي مثل ChatGPT أو Claude", "From a file an AI like ChatGPT or Claude makes for you"))
                    CiStep(1, L("انسخ الموجّه", "Copy the prompt"),
                        L("افتح الذكاء الاصطناعي، أرفق ملف المحاضرة، والصق الموجّه. سيعطيك ملف cards.txt.",
                            "Open the AI, attach your lecture file and paste the prompt. It will give you a cards.txt file.")) {
                        Text(L("كم بطاقة؟", "How many cards?"), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = DlgColors.sub)
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                CiChip(L("تلقائي", "Auto"), count == 0) { count = 0; copied = false }
                                listOf(10, 20, 30, 50).forEach { n -> CiChip("$n", count == n) { count = n; copied = false } }
                            }
                            Spacer(Modifier.width(8.dp))
                            CountStepper(count) { count = it; copied = false }
                        }
                        Text(
                            if (count == 0) L("يختار الذكاء الاصطناعي العدد حسب الملف", "The AI picks how many from the file")
                            else L("سيطلب الموجّه $count بطاقة بالضبط", "The prompt asks for exactly {1} cards", count),
                            fontSize = 12.sp, color = DlgColors.sub, modifier = Modifier.padding(top = 6.dp, bottom = 10.dp)
                        )
                        DlgButton(L("نسخ الموجّه", "Copy the prompt"), primary = true, modifier = Modifier.fillMaxWidth()) {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText(L("موجّه البطاقات", "Cards prompt"), CardImport.prompt(count)))
                            copied = true
                        }
                    }
                    if (copied) Text(
                        L("✓ نُسخ الموجّه", "✓ Prompt copied"), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF2E9E5B),
                        modifier = Modifier.padding(bottom = 8.dp, start = 4.dp)
                    )
                    CiStep(2, L("أضف البطاقات", "Add the cards"),
                        L("اختر الملف الذي أعطاك إياه، أو الصق النص إن كتبه في المحادثة.",
                            "Choose the file it gave you, or paste the text if it wrote it in the chat.")) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DlgButton(
                                if (loading) L("جارٍ القراءة…", "Reading…") else L("اختيار ملف", "Choose file"),
                                primary = true, enabled = !loading, modifier = Modifier.weight(1f)
                            ) { picker.launch(arrayOf("text/*", "application/csv", "application/vnd.ms-excel", "application/octet-stream")) }
                            DlgButton(L("لصق النص", "Paste text"), primary = false, modifier = Modifier.weight(1f)) {
                                // ما في الحافظة يُوضع جاهزًا إن لم يكن الموجّه نفسه
                                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val clip = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
                                if (pasted.isEmpty() && clip != CardImport.prompt(count)) pasted = clip
                                stage = CiStage.PASTE
                            }
                        }
                    }
                    CiCancel(onDismiss)
                }
                CiStage.PASTE -> {
                    CiTitle(L("لصق البطاقات", "Paste cards"), L("كل سطر: السؤال | الجواب", "One per line: Question | Answer"))
                    val fieldShape = RoundedCornerShape(14.dp)
                    Box(
                        Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 320.dp).clip(fieldShape)
                            .background(DlgColors.field).border(1.dp, DlgColors.fieldBorder, fieldShape).padding(12.dp)
                    ) {
                        BasicTextField(
                            value = pasted, onValueChange = { pasted = it },
                            textStyle = TextStyle(fontSize = 14.sp, color = DlgColors.text),
                            cursorBrush = SolidColor(DlgColors.focus),
                            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                        )
                        if (pasted.isEmpty()) Text(
                            L("الصق هنا ما كتبه الذكاء الاصطناعي", "Paste what the AI wrote here"),
                            fontSize = 14.sp, color = DlgColors.placeholder
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DlgButton(L("رجوع", "Back"), primary = false, modifier = Modifier.weight(1f)) { stage = CiStage.START }
                        DlgButton(L("متابعة", "Continue"), primary = true, enabled = pasted.isNotBlank(), modifier = Modifier.weight(1f)) {
                            show(CardImport.parse(pasted), L("النص الملصق", "pasted text"))
                        }
                    }
                }
                CiStage.PREVIEW -> {
                    val p = parsed ?: return@Column
                    val folder = if (place.kind == CardPlace.FOLDER) place.key else ""
                    val toDoc = place.kind == CardPlace.DOC
                    var docExisting by remember(p, place) { mutableStateOf(0) }
                    if (toDoc) LaunchedEffect(p, place) { docExisting = CardDeck.countExistingInDoc(place.key, p.cards) }
                    val existing = if (toDoc) docExisting else CardDeck.countExisting(p.cards, folder)
                    val dupInFile = p.cards.size - p.cards.map { it.first.trim() + "\u0000" + it.second.trim() }.toSet().size
                    val toAdd = (p.cards.size - existing - dupInFile).coerceAtLeast(0)
                    CiTitle(L("${p.cards.size} بطاقة جاهزة", "{1} cards ready", p.cards.size), L("من ", "From ") + source)
                    Text(L("حفظ في", "Save to"), fontSize = 13.sp, color = DlgColors.sub)
                    Spacer(Modifier.height(6.dp))
                    CardPlaceField(place, L("مادة أو فرع أو ملف", "Subject, folder or document")) { if (it.savable) place = it }
                    Spacer(Modifier.height(12.dp))
                    Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                        p.cards.take(5).forEach { (f, b) ->
                            val cs = RoundedCornerShape(12.dp)
                            Column(
                                Modifier.fillMaxWidth().padding(bottom = 7.dp).clip(cs).border(1.dp, DlgColors.border, cs)
                                    .padding(horizontal = 12.dp, vertical = 9.dp)
                            ) {
                                Text(f, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = DlgColors.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                Text(b, fontSize = 12.5.sp, color = DlgColors.sub, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
                            }
                        }
                    }
                    if (p.cards.size > 5) Text(
                        L("و${p.cards.size - 5} غيرها", "and {1} more", p.cards.size - 5), fontSize = 13.sp, color = DlgColors.sub,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                    val broken = remember(p, place) { if (toDoc) emptyList() else CardDeck.brokenFrom(p.raw, p.cards, folder) }
                    if (p.joined || broken.isNotEmpty()) Text(
                        buildList {
                            add(L("✓ ${p.cards.size} بطاقة", "✓ {1} cards", p.cards.size))
                            if (p.joined) add(L("جُمعت الأسطر المكسورة", "broken lines were joined"))
                            if (broken.isNotEmpty()) add(L("تُستبدل ${broken.size} بطاقة مكسورة من استيراد سابق", "replaces {1} broken cards from an earlier import", broken.size))
                        }.joinToString(" · "),
                        fontSize = 12.sp, color = if (ThemeState.light) Color(0xFF1E8E5A) else Color(0xFF4CC38A),
                        modifier = Modifier.padding(top = 2.dp, bottom = 6.dp)
                    )
                    val notes = buildList {
                        if (p.skipped > 0) add(L("تُخطي ${p.skipped} سطر لم يُفهم", "Skipped {1} line(s) that couldn’t be read", p.skipped))
                        if (existing + dupInFile > 0) add(L("${existing + dupInFile} مكررة لا تُضاف مرتين", "{1} duplicate(s) won’t be added twice", existing + dupInFile))
                    }
                    if (notes.isNotEmpty()) Text(
                        notes.joinToString(" · "), fontSize = 12.sp, color = if (ThemeState.light) Color(0xFFB26A00) else Color(0xFFE0A040),
                        modifier = Modifier.padding(top = 2.dp, bottom = 10.dp)
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DlgButton(L("رجوع", "Back"), primary = false, modifier = Modifier.weight(1f)) { stage = CiStage.START }
                        DlgButton(
                            L("إضافة $toAdd بطاقة", "Add {1} cards", toAdd), primary = true, enabled = toAdd > 0, modifier = Modifier.weight(1f)
                        ) {
                            if (toDoc) {
                                val docId = place.key
                                val name = placeShort(place)
                                AppController.scope.launch {
                                    val ids = CardDeck.addToDoc(docId, p.cards)
                                    AppController.say(MsgKind.DONE, L("أُضيفت ${ids.size} بطاقة إلى $name", "Added {1} cards to {2}", ids.size, name), L("تراجع", "Undo")) {
                                        AppController.scope.launch { CardDeck.removeFromDoc(docId, ids.toSet()) }
                                    }
                                }
                                onDismiss()
                                return@DlgButton
                            }
                            val removed = CardDeck.removeLooseIds(broken.map { it.card.id }.toSet())
                            val ids = CardDeck.addLooseManyIds(p.cards, folder)
                            val n = ids.size
                            // «تراجع»: تُحذف البطاقات المضافة وتعود المكسورة التي استُبدلت
                            AppController.say(
                                MsgKind.DONE,
                                if (folder.isEmpty()) L("أُضيفت $n بطاقة", "Added {1} cards", n)
                                else L("أُضيفت $n بطاقة إلى ${folderLabel(folder)}", "Added {1} cards to {2}", n, folderLabel(folder)),
                                L("تراجع", "Undo")
                            ) {
                                CardDeck.removeLooseIds(ids.toSet())
                                CardDeck.restoreLoose(removed)
                            }
                            onDismiss()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CiTitle(title: String, sub: String) {
    Text(title, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, color = DlgColors.text)
    Spacer(Modifier.height(3.dp))
    Text(sub, fontSize = 12.5.sp, color = DlgColors.sub, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Spacer(Modifier.height(14.dp))
}

@Composable
private fun CiStep(n: Int, title: String, desc: String, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(shape).border(1.5.dp, DlgColors.border, shape).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(22.dp).clip(CircleShape).background(Lib.accent), contentAlignment = Alignment.Center) {
                Text("$n", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
            Spacer(Modifier.width(8.dp))
            Text(title, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = DlgColors.text)
        }
        Text(desc, fontSize = 12.sp, lineHeight = 19.sp, color = DlgColors.sub, modifier = Modifier.padding(top = 6.dp, bottom = 10.dp))
        content()
    }
}

@Composable
private fun CiChip(label: String, on: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    FitText(
        label, fontSize = 13.sp,
        fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
        color = if (on) Color.White else DlgColors.text,
        modifier = Modifier.clip(shape).background(if (on) Lib.accent else Color.Transparent)
            .border(1.dp, if (on) Lib.accent else DlgColors.border, shape)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp)
    )
}

@Composable
private fun CiCancel(onDismiss: () -> Unit) {
    Text(
        L("إلغاء", "Cancel"), fontSize = 13.5.sp, color = DlgColors.sub, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onDismiss).padding(vertical = 6.dp)
    )
}

/** عدّاد −/+ لعدد البطاقات (5 إلى 200). */
@Composable
private fun CountStepper(value: Int, onChange: (Int) -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(Modifier.clip(shape).border(1.5.dp, DlgColors.border, shape), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).clickable { onChange(if (value <= 5) 0 else value - 5) }, contentAlignment = Alignment.Center) {
            Text("−", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = Lib.accentDeep)
        }
        Text(
            if (value == 0) "–" else "$value", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = DlgColors.text,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.width(44.dp)
        )
        Box(Modifier.size(36.dp).clickable { onChange(if (value == 0) 20 else (value + 5).coerceAtMost(200)) }, contentAlignment = Alignment.Center) {
            Text("+", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = Lib.accentDeep)
        }
    }
}
