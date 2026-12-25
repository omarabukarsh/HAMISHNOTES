package com.hamishnotes.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.math.roundToInt

/** صورة الصفحة الأخيرة بكتابتها، محفوظة على الجهاز. [plain]: لا صور ولا ملاحظات فيها (ألوانها لا تُعكس ليلًا). */
internal class PagePicture(val page: Int, val image: ImageBitmap, val plain: Boolean)

/**
 * صورة آخر صفحة لكل مستند، تُحفظ عند إغلاقه أو الخروج من التطبيق، وتظهر فور فتحه.
 * اسم الملف يحمل بصمة ما حُفظ منه، فأي تغيير بعدها يجعلها قديمة ولا تُعرض. لا صورة لمستند مقفل.
 */
internal object LastPage {
    private const val KEEP = 40
    private const val MIN_WIDTH = 600

    private fun dir() = File(AppController.appContext.cacheDir, "lastpage")

    private fun files(id: String) = dir().listFiles { f -> f.name.startsWith("$id@") }?.toList() ?: emptyList()

    /** بصمة الصفحة والملف والكتابة المحفوظة. خارج الخيط الرئيسي. */
    private fun name(id: String, file: File, page: Int): String {
        val r = AppController.repo
        val sign = listOf(r.annFile(id), r.pagesFile(id), file).flatMap { listOf(it.lastModified(), it.length()) }.hashCode()
        return "$id@$page@${sign.toUInt().toString(16)}"
    }

    fun drop(id: String) { files(id).forEach { it.delete() } }

    private fun allowed(id: String) = AppController.library.firstOrNull { it.id == id }?.locked == false

    /** يحفظ صورة الصفحة الظاهرة من صورتها الجاهزة (لا يرسم الصفحة من جديد). من الخيط الرئيسي، بعد طلب حفظ المستند. */
    fun save(s: DocSession) {
        val doc = s.pdf ?: return
        if (s.isMap || s.status !is SessionStatus.Ready || !allowed(s.id)) return
        val file = AppController.library.first { it.id == s.id }.let { AppController.repo.file(it) }
        val page = s.listState.firstVisibleItemIndex
        val ref = doc.pages.getOrNull(page) ?: return
        val base = doc.bestCached(ref, 1200)?.takeIf { it.width >= MIN_WIDTH } ?: return
        // الملاحظة النصية المصغّرة تُرسم في الصورة نصًا كاملًا: ليست كما على الشاشة
        if (s.texts[page].orEmpty().any { it.sticky }) return
        val id = s.id
        val marks = s.marks[page].orEmpty()
        val images = s.images[page].orEmpty()
        val ink = s.annotations[page].orEmpty()
        val notes = s.notes[page].orEmpty()
        val tapes = s.tapes[page].orEmpty()
        val texts = s.texts[page].orEmpty()
        AppController.scope.launch(Dispatchers.IO) {
            try {
                // ما طُلب حفظه قبلها يُكتب أولًا، فالبصمة لما في الملف فعلًا
                AppController.repo.afterWrites()
                val name = name(id, file, page)
                val old = files(id)
                if (old.any { it.name.startsWith(name) }) return@launch
                val out = base.copy(Bitmap.Config.ARGB_8888, true) ?: return@launch
                Exporter.drawPageLayers(Canvas(out), out.width.toFloat(), id, marks, images, ink, texts, notes, tapes)
                val f = File(dir().apply { mkdirs() }, name + if (images.isEmpty() && notes.isEmpty()) "@p" else "@i")
                val tmp = File(dir(), "tmp-$id")
                tmp.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                old.forEach { it.delete() }
                // قُفل أو حُذف أثناء ذلك: لا تبقى صورته
                tmp.renameTo(f)
                if (!withContext(Dispatchers.Main) { allowed(id) }) drop(id)
                dir().listFiles()?.sortedByDescending { it.lastModified() }?.drop(KEEP)?.forEach { it.delete() }
            } catch (t: Throwable) {
            }
        }
    }

    /** الصورة إن كانت حديثة. خارج الخيط الرئيسي. */
    fun load(id: String, file: File, page: Int): PagePicture? = try {
        val name = name(id, file, page)
        files(id).firstOrNull { it.name.startsWith("$name@") }?.let { f ->
            BitmapFactory.decodeFile(f.path)?.let { PagePicture(page, it.asImageBitmap(), f.name.endsWith("@p")) }
        }
    } catch (t: Throwable) {
        null
    }
}

/** تُعرض الآن: غير مقفل، وألوانها صحيحة في الوضع الحالي. */
internal fun DocSession.openingPictureNow(): PagePicture? =
    openingPicture?.takeIf { (it.plain || !AppController.nightPages) && !AppController.isLockedNow(id) }

internal fun DrawScope.drawPicture(p: PagePicture, at: Offset, width: Float) {
    val h = width * p.image.height / p.image.width
    drawImage(
        p.image, dstOffset = IntOffset(at.x.roundToInt(), at.y.roundToInt()), dstSize = IntSize(width.roundToInt(), h.roundToInt()),
        colorFilter = if (AppController.nightPages) ColorFilter.colorMatrix(ColorMatrix(NightMatrix)) else null, filterQuality = FilterQuality.Medium
    )
}

/** شاشة القراءة بُنيت وصفحتها لم تُرسم بعد: الصورة تبقى في مكانها فوقها حتى تجهز، فلا تومض. */
@Composable
internal fun OpeningCover(s: DocSession) {
    val pic = s.openingPicture ?: return
    LaunchedEffect(s) {
        val from = AppController.lastInteractionAt
        withTimeoutOrNull(1500L) {
            snapshotFlow { s.screenReady() || s.listState.isScrollInProgress || s.listState.firstVisibleItemIndex != pic.page || s.scale != 1f }.first { it }
            if (AppController.lastInteractionAt == from) repeat(2) { withFrameNanos { } }
        }
        s.openingPicture = null
    }
    val shown = s.openingPictureNow() ?: return
    var origin by remember { mutableStateOf(Offset.Zero) }
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize().onGloballyPositioned { origin = it.boundsInWindow().topLeft }) {
        val v = s.pagesViewport
        if (v.isEmpty || s.listState.firstVisibleItemIndex != shown.page || s.listState.firstVisibleItemScrollOffset != 0 || s.scale != 1f) return@Canvas
        val pad = 12.dp.toPx()
        val a = v.translate(-origin)
        exceptBars(origin) { clipRect(a.left, a.top, a.right, a.bottom) { drawPicture(shown, Offset(a.left + pad, a.top + pad), a.width - 2 * pad) } }
    }
}
