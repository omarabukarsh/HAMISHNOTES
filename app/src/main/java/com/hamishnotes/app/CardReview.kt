package com.hamishnotes.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/** تقييم البطاقات (صعب/جيد/سهل): موعد واحد مشترك بين صفحة البطاقات والويدجت. */
internal object CardReview {
    private val lock = Mutex()

    /** الفاصل بالأيام لكل تقييم: صعب، جيد، سهل. */
    fun intervals(s: SrsState?): List<Int> = (1..3).map { Flashcards.schedule(s, it).interval }

    /** «3d» للأزرار الضيقة. */
    fun brief(days: Int): String =
        if (days < 30) L("$days ي", "{1}d", days) else L("${days / 30} ش", "{1}mo", days / 30)

    /** يحفظ التقييم ويعيد المواعيد كلها. البطاقة المستحقة تُحسب في عدّاد اليوم. */
    suspend fun rate(ctx: Context, id: String, rating: Int): Map<String, SrsState> = lock.withLock {
        withContext(Dispatchers.IO) {
            val srs = WidgetData.srs(ctx).toMutableMap()
            val old = srs[id]
            srs[id] = Flashcards.schedule(old, rating)
            WidgetData.saveSrs(ctx, srs)
            val p = WidgetData.prefs(ctx)
            val e = p.edit()
            if (old == null || old.due <= Flashcards.today())
                e.putInt("wg_rev_done", WidgetData.reviewedToday(ctx) + 1).putString("wg_rev_day", LocalDate.now().toString())
            if (p.getString("wg_rev_id", null) == id) e.remove("wg_rev_id").putBoolean("wg_rev_show", false)
            e.commit()
            srs
        }
    }

    /** تقييم من الويدجت: علامة «الصعبة» تُحفظ هنا، وتُطبَّق على البطاقة عند فتح صفحة البطاقات دون لمس ملفها في الخلفية. */
    fun keepMark(ctx: Context, id: String, hard: Boolean) {
        val p = WidgetData.prefs(ctx)
        val o = marks(ctx)
        p.edit().putString("wg_marks", o.put(id, hard).toString()).commit()
    }

    private fun marks(ctx: Context) = try { JSONObject(WidgetData.prefs(ctx).getString("wg_marks", "{}") ?: "{}") } catch (_: Throwable) { JSONObject() }

    suspend fun applyMarks(ctx: Context, cards: List<DeckCard>) {
        val o = marks(ctx)
        if (o.length() == 0) return
        WidgetData.prefs(ctx).edit().remove("wg_marks").commit()
        cards.filter { o.has(it.card.id) && it.starred != o.optBoolean(it.card.id) }.forEach { CardDeck.toggleStar(it) }
    }
}

/** صورة المستخدم خلف ويدجت الامتحان. لا ملف = بطاقة سادة. */
internal object ExamPhoto {
    private fun file(ctx: Context) = File(ctx.filesDir, "wg_exam_photo.jpg")

    fun exists(ctx: Context) = file(ctx).exists()

    fun load(ctx: Context): Bitmap? = try {
        if (exists(ctx)) BitmapFactory.decodeFile(file(ctx).path) else null
    } catch (_: Throwable) { null }

    /** ينسخ الصورة المختارة مصغّرة، فلا يحتاج التطبيق إلى إذن الصور. */
    suspend fun set(ctx: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val b = PhotoLibrary.loadBitmap(ctx, uri, 720) ?: return@withContext false
            val s = minOf(1f, 1080f / maxOf(b.width, b.height))
            val small = if (s < 1f) Bitmap.createScaledBitmap(b, (b.width * s).toInt().coerceAtLeast(1), (b.height * s).toInt().coerceAtLeast(1), true) else b
            val tmp = File(ctx.filesDir, "wg_exam_photo.tmp")
            tmp.outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            tmp.renameTo(file(ctx))
        } catch (_: Throwable) { false }
    }

    fun clear(ctx: Context) { file(ctx).delete() }
}
