package com.hamishnotes.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

/**
 * الملصقات: جاهزة (رسومات وإيموجي وشارات نصية)، و«ملصقاتي» التي يصنعها المستخدم من صورة
 * أو من رسمه. «ملصقاتي» صور PNG شفافة في مجلد التطبيق، فتبقى في كل المستندات.
 * الملصق يوضع على الصفحة كصورة (يُحرَّك ويُكبَّر مثل الصور).
 */
object StickerStore {
    private lateinit var app: Context
    val mine = mutableStateListOf<File>()

    // ---------------------------------------------------------------- الترتيب والحذف من القوائم

    /** ما استُعمل أو أُضيف، الأحدث أولًا (مشترك بين الغلاف والصفحة). */
    private val recent = ArrayList<String>()
    /** ما حذفه المستخدم من القوائم. ما يستعمله من دفاتر وصفحات يبقى، ويمكن استعادته. */
    val hidden = mutableStateListOf<String>()
    /** يزيد عند صنع ملصق جديد: القائمة المفتوحة تعيد ترتيبها ليظهر أولًا. */
    var added by mutableIntStateOf(0)
        private set

    fun idOf(f: File) = CoverImages.STICKER_MINE + f.name

    private fun prefs() = app.getSharedPreferences("stickers", Context.MODE_PRIVATE)
    private fun read(key: String): List<String> = try {
        val a = org.json.JSONArray(prefs().getString(key, "[]"))
        List(a.length()) { a.getString(it) }
    } catch (t: Throwable) {
        emptyList()
    }

    fun used(id: String) {
        if (!::app.isInitialized || id.startsWith(CoverImages.STICKER_IMG) || recent.firstOrNull() == id) return
        recent.remove(id)
        recent.add(0, id)
        while (recent.size > 300) recent.removeAt(recent.lastIndex)
        prefs().edit().putString("recent", org.json.JSONArray(recent).toString()).apply()
    }

    /** ترتيب القائمة وقت فتحها: لا يتغير تحت إصبع المستخدم وهو يختار. */
    fun ranks(): Map<String, Int> = recent.withIndex().associate { (i, id) -> id to i }

    /** المعروض من [list]: بلا المحذوف، وآخر ما استُعمل أولًا ثم الباقي بترتيبه. */
    fun <T> shown(list: List<T>, ranks: Map<String, Int>, id: (T) -> String): List<T> =
        list.filter { id(it) !in hidden }.sortedBy { ranks[id(it)] ?: Int.MAX_VALUE }

    private fun saveHidden() { prefs().edit().putString("hidden", org.json.JSONArray(hidden.toList()).toString()).apply() }

    /** يحذف الملصق من القوائم مع لوحة «تراجع». */
    fun hide(id: String) {
        if (id in hidden) return
        hidden.add(id)
        saveHidden()
        UndoBar.show(
            L("حُذف الملصق", "Sticker deleted"),
            L("ما وضعته منه على الأغلفة والصفحات يبقى", "It stays on the covers and pages that use it"),
            onUndo = { hidden.remove(id); saveHidden() }
        )
    }

    fun restoreAll() {
        hidden.clear()
        saveHidden()
    }

    fun init(ctx: Context) {
        app = ctx.applicationContext
        recent.clear(); recent.addAll(read("recent"))
        hidden.clear(); hidden.addAll(read("hidden"))
        mine.clear()
        dir().listFiles { f -> f.name.endsWith(".png") }?.sortedByDescending { it.lastModified() }?.let { mine.addAll(it) }
    }

    private fun dir() = File(app.filesDir, "stickers").apply { mkdirs() }

    fun file(name: String): File = File(dir(), name)

    fun save(bmp: Bitmap): File {
        val f = File(dir(), UUID.randomUUID().toString() + ".png")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        mine.add(0, f)
        used(idOf(f))
        added++
        return f
    }

    /** ملصق من صورة: مربع من وسطها بحواف مستديرة. */
    fun addFromUri(uri: Uri) {
        AppController.scope.launch {
            val ok = withContext(Dispatchers.IO) {
                val src = PhotoLibrary.loadBitmap(app, uri, 512) ?: return@withContext false
                val side = min(src.width, src.height)
                val out = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
                val c = Canvas(out)
                val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                val clip = android.graphics.Path().apply { addRoundRect(RectF(0f, 0f, 512f, 512f), 64f, 64f, android.graphics.Path.Direction.CW) }
                c.clipPath(clip)
                c.drawBitmap(
                    src,
                    android.graphics.Rect((src.width - side) / 2, (src.height - side) / 2, (src.width + side) / 2, (src.height + side) / 2),
                    RectF(0f, 0f, 512f, 512f), p
                )
                src.recycle()
                withContext(Dispatchers.Main) { save(out) }
                true
            }
            AppController.say(MsgKind.DONE, if (ok) L("أُضيف إلى «ملصقاتي»", "Added to “My stickers”") else L("تعذر قراءة الصورة", "Could not read the image"))
        }
    }

    /** ملصق من الكتابة المحددة بالتحديد الحر (بخلفية شفافة). */
    fun saveFromLasso(s: DocSession) {
        val sel = s.lassoSel ?: return
        val strokes = sel.strokes.filter { it.pts.isNotEmpty() }
        if (strokes.isEmpty()) {
            AppController.say(MsgKind.ERROR, L("حدّد رسمًا أو كتابة بالقلم أولًا", "Select a drawing or pen writing first"))
            return
        }
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (st in strokes) {
            val pad = st.width
            for (p in st.pts) {
                l = min(l, p.x - pad); r = max(r, p.x + pad); t = min(t, p.y - pad); b = max(b, p.y + pad)
            }
        }
        val span = max(r - l, b - t).coerceAtLeast(0.001f)
        // أطول ضلع 640 بكسل
        val k = 640f / span
        val bw = ((r - l) * k).toInt().coerceIn(8, 1024)
        val bh = ((b - t) * k).toInt().coerceIn(8, 1024)
        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.translate(-l * k, -t * k)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val density = PencilDensity.forStrokes(c, strokes, k)
        for (st in strokes) {
            if (st.tool == Tool.PENCIL && !st.fill) {
                PencilInk.draw(c, st.pts, st.color.toArgb(), st.width, k, style = st.style, sharp = st.shape, density = density)
                continue
            }
            paint.color = st.color.toArgb()
            paint.alpha = when (st.tool) {
                Tool.HIGHLIGHTER -> 90
                else -> 255
            }
            paint.strokeWidth = (st.width * k).coerceAtLeast(1.5f)
            if (st.pts.size == 1) {
                paint.style = Paint.Style.FILL
                c.drawCircle(st.pts[0].x * k, st.pts[0].y * k, paint.strokeWidth / 2f, paint)
                paint.style = Paint.Style.STROKE
            } else {
                c.drawPath(buildPath(st.pts, k, null).asAndroidPath(), paint)
            }
        }
        save(bmp)
        s.lassoSel = null
        AppController.say(MsgKind.DONE, L("حُفظ الملصق في «ملصقاتي»، وتجده في أداة الملصقات", "Saved to “My stickers” — find it in the stickers tool"))
    }

    // ---------------------------------------------------------------- الملصقات الجاهزة

    /** ملصق جاهز: c: رسم غلاف، e: إيموجي، t: شارة نصية. */
    class Builtin(val kind: Char, val value: String, val color: Long = 0xFF1B365D, name: String = value) {
        /** اسم ثابت لا تغيّره لغة التطبيق؛ والمرسوم باسمه نفسه على الغلاف. */
        val id = if (kind == 'c') value else "$kind:$name"
    }

    /** المرسومة أولًا، تبويب لكل مجموعة («دراسة» بعدها إيموجيها)، ثم الشارات والإيموجي. */
    val categories: List<Pair<String, List<Builtin>>> get() {
        fun emoji(t: String) = t.split(' ').distinct().map { Builtin('e', it) }
        return StickerArt.groups.map { g ->
            g.label() to g.keys.map { Builtin('c', it) } +
                if (g.id == "study") emoji("📚 ✏️ 📝 📌 📎 🗂️ ⏰ 💡 ❓ ✅ ❌ ⚠️ 🎯 🔖 🧠 📊 📅 🏆 ⭐ 🔥") else emptyList()
        } + listOf(
            L("تنبيهات", "Labels") to listOf(
                Builtin('t', L("مهم", "Important"), 0xFFD9467A, "Important"), Builtin('t', L("امتحان", "Exam"), 0xFF2F6FDB, "Exam"),
                Builtin('t', L("راجع", "Review"), 0xFFE08A1E, "Review"), Builtin('t', L("سؤال", "Question"), 0xFF6D4AC2, "Question"),
                Builtin('t', L("تعريف", "Definition"), 0xFF0F766E, "Definition"), Builtin('t', L("قاعدة", "Rule"), 0xFF1B365D, "Rule"),
                Builtin('t', L("مثال", "Example"), 0xFF2E9D6B, "Example"), Builtin('t', L("ملاحظة", "Note"), 0xFF8C6A1F, "Note"),
                Builtin('t', L("احفظ", "Memorize"), 0xFFB4232A, "Memorize"), Builtin('t', "✓ " + L("تم", "Done"), 0xFF1F7A4D, "Done"),
                Builtin('t', "!!", 0xFFB4232A), Builtin('t', "?", 0xFF6D4AC2)
            ),
            L("علوم", "Science") to emoji("🧪 🧬 🦠 🔬 🫀 🫁 🦷 🦴 💊 💉 🩺 ⚗️ 🌡️ 🧫 🩸 👁️ 🦴 ⚛️ 🧲 🌍"),
            L("وجوه", "Faces") to emoji("😀 😅 😴 🤯 🥳 😎 🤔 😭 😍 🙃 👍 👏 🙏 💪 ❤️ 💯")
        )
    }

    fun render(b: Builtin, px: Int = 400): Bitmap? = when (b.kind) {
        'c' -> StickerArt.draw(b.value, px)
        'e' -> Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888).also { bmp ->
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = px * 0.8f; textAlign = Paint.Align.CENTER }
            val fm = p.fontMetrics
            Canvas(bmp).drawText(b.value, px / 2f, px / 2f - (fm.ascent + fm.descent) / 2f, p)
        }
        else -> {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 120f
                color = android.graphics.Color.WHITE
                isFakeBoldText = true
                FontStore.typeface("Tajawal")?.let { typeface = android.graphics.Typeface.create(it, android.graphics.Typeface.BOLD) }
            }
            val tw = p.measureText(b.value)
            val w = (tw + 120).toInt()
            val h = 200
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bmp ->
                val c = Canvas(bmp)
                val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = b.color.toInt() }
                c.drawRoundRect(RectF(6f, 6f, w - 6f, h - 6f), 60f, 60f, bg)
                val fm = p.fontMetrics
                c.drawText(b.value, (w - tw) / 2f, h / 2f - (fm.ascent + fm.descent) / 2f, p)
            }
        }
    }

    /** ملصق جاهز: يُرسم في الخلفية ثم يوضع على الصفحة. */
    fun place(
        s: DocSession, b: Builtin, page: Int = s.currentPage(), at: androidx.compose.ui.geometry.Offset? = s.visibleCenter(page),
        onDone: (() -> Unit)? = null
    ) {
        AppController.scope.launch {
            val bmp = withContext(Dispatchers.Default) { render(b, if (b.kind == 'c') 600 else 400) }
            if (bmp == null) onDone?.invoke() else place(s, bmp, page, at, onDone)
        }
    }

    /** يضع الملصق على الصفحة (الحالية افتراضياً) في نقطة at (افتراضياً وسط الجزء الظاهر). */
    fun place(
        s: DocSession, bmp: Bitmap, page: Int = s.currentPage(), at: androidx.compose.ui.geometry.Offset? = s.visibleCenter(page),
        onDone: (() -> Unit)? = null
    ) {
        AppController.scope.launch {
            val f = try {
                withContext(Dispatchers.IO) {
                    File(app.cacheDir, "sticker-" + UUID.randomUUID() + ".png").also { out -> out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                }
            } catch (t: Throwable) {
                onDone?.invoke()
                return@launch
            }
            val w = if (bmp.width > bmp.height * 1.5f) 0.26f else 0.16f
            AppController.insertImage(s, Uri.fromFile(f), page, width = w, quiet = true, at = at, onDone = onDone)
            AppController.say(MsgKind.TIP, L("أُضيف الملصق. اسحبه لتحريكه، ومن زواياه لتكبيره، ومن المقبض تحته لتدويره", "Sticker added. Drag to move, corners to resize, the round handle to turn"))
        }
    }

    fun place(
        s: DocSession, f: File, page: Int = s.currentPage(), at: androidx.compose.ui.geometry.Offset? = s.visibleCenter(page),
        onDone: (() -> Unit)? = null
    ) {
        AppController.insertImage(s, Uri.fromFile(f), page, width = 0.16f, quiet = true, at = at, onDone = onDone)
    }
}

/** صورة ملصق جاهز في القائمة. */
@Composable
internal fun rememberBuiltin(b: StickerStore.Builtin): ImageBitmap? =
    if (b.kind == 'c') rememberStickerArt(b.value, 64.dp) else remember(b) { StickerStore.render(b, 200)?.asImageBitmap() }

/** قائمة الضغط المطوّل على ملصق: حذفه من القوائم. */
@Composable
internal fun StickerMenu(open: Boolean, id: String, onDismiss: () -> Unit) {
    DropdownMenu(
        expanded = open, onDismissRequest = onDismiss, containerColor = Lib.card,
        shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, Lib.line), shadowElevation = 10.dp
    ) {
        FolderMenuRow(R.drawable.ph_trash, L("حذف الملصق", "Delete sticker"), danger = true) { onDismiss(); StickerStore.hide(id) }
    }
}

/** «استعادة الملصقات المحذوفة»: يظهر في نافذة الملصقات ما دام فيها محذوف. */
@Composable
internal fun RestoreStickers(modifier: Modifier = Modifier) {
    val n = StickerStore.hidden.size
    if (n == 0) return
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier.fillMaxWidth().clip(shape).border(1.dp, Lib.line, shape).clickable { StickerStore.restoreAll() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
    ) {
        PhIcon(R.drawable.ph_undo, Lib.accentDeep, 15.dp)
        Spacer(Modifier.width(8.dp))
        Text(
            L("استعادة الملصقات المحذوفة ($n)", "Restore deleted stickers ({1})", n),
            fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Lib.accentDeep, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}
