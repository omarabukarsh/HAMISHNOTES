package com.hamishnotes.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

/** قطعة من الرسم: مسار، ولون ملء وخط (ARGB، أو null بلا). */
internal class StickerPiece(val d: String, val fill: Int?, val stroke: Int?, val w: Float)

/**
 * الملصقات المرسومة (للأغلفة والصفحات) في مربع 100×100، وأول قطعة حافتها البيضاء.
 * كل ملصق ملف وحده في assets/stickers يُقرأ عند عرضه فقط، وصورته تُحفظ في ذاكرة ملصقات الأغلفة.
 * المفتاح هو ما يُحفظ في فهرس المستند: لا يُغيَّر ولا يُحذف.
 */
internal object StickerArt {
    class Group(val id: String, val label: () -> String, val keys: List<String>)

    val groups: List<Group> = listOf(
        Group("medical", { L("طب", "Medical") }, "pill ribbon brain heart lungs dna germ tooth bone syringe microscope flask book pencil star leaf bolt target trophy globe".split(' ')),
        Group("study", { L("دراسة", "Study") }, "books bulb clock backpack paperplane pencilcup".split(' ')),
        Group("work", { L("العمل", "Work") }, "laptop hardhat gear briefcase calendar blueprint".split(' ')),
        Group("nature", { L("الطبيعة", "Nature") }, "cactus sunflower monstera tulip mushroom autumn".split(' ')),
        Group("sky", { L("السماء", "Sky") }, "sun moon raincloud rainbow planet rocket".split(' ')),
        Group("food", { L("أكل وشرب", "Food & drink") }, "coffee minttea cake orange watermelon icecream".split(' ')),
        Group("travel", { L("السفر", "Travel") }, "suitcase airplane camera compass balloon mountains".split(' ')),
        Group("hobbies", { L("الهوايات", "Hobbies") }, "headphones guitar palette football gamepad clapper".split(' ')),
        Group("animals", { L("الحيوانات", "Animals") }, "cat fox bird butterfly fish turtle".split(' ')),
        Group("decor", { L("للتزيين", "Decor") }, "stickynote tape banner bubble geostar lantern".split(' ')),
        Group("mascot", { L("شخصية البرنامج", "Mascot") }, "me_hello me_done me_idea me_sleep me_coffee me_write".split(' ')),
        Group("flowers", { L("الأزهار", "Flowers") }, "rose daisy hibiscus lavender lotus poppy blossom jasmine daffodil pansy calla lilyvalley".split(' ')),
        Group("landscapes", { L("المناظر", "Landscapes") }, "peaks plains desert oasis beach forest lake waterfall volcano winter canyon lighthouse".split(' '))
    )
    private val known = groups.flatMapTo(HashSet()) { it.keys }

    private var app: Context? = null
    fun init(ctx: Context) { if (app == null) app = ctx.applicationContext }

    fun has(key: String) = key in known

    /** اسم رسم لا تعرفه هذه النسخة (من نسخة أحدث): لا يُكتب اسمه على الغلاف. */
    fun isName(key: String) = key.isNotEmpty() && key.all { it in 'a'..'z' || it == '_' }

    fun pieces(key: String): List<StickerPiece>? {
        if (!has(key)) return null
        return try {
            val a = JSONArray(app!!.assets.open("stickers/$key.json").use { it.readBytes().decodeToString() })
            List(a.length()) { i ->
                val p = a.getJSONArray(i)
                StickerPiece(p.getString(0), color(p, 1), color(p, 2), p.optDouble(3, 0.0).toFloat())
            }
        } catch (t: Throwable) {
            null
        }
    }

    /** #RRGGBB أو #RRGGBBAA. */
    private fun color(p: JSONArray, i: Int): Int? {
        if (p.isNull(i)) return null
        val h = p.getString(i).removePrefix("#")
        val rgb = h.take(6).toInt(16)
        val a = if (h.length == 8) h.substring(6).toInt(16) else 0xFF
        return (a shl 24) or rgb
    }

    /** يرسم الملصق صورة شفافة مربعة. خارج الخيط الرئيسي. */
    fun draw(key: String, px: Int): Bitmap? {
        val pieces = pieces(key) ?: return null
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        c.scale(px / 100f, px / 100f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        for (p in pieces) {
            val path = PathParser().parsePathString(p.d).toPath().asAndroidPath()
            p.fill?.let {
                paint.style = Paint.Style.FILL
                paint.color = it
                c.drawPath(path, paint)
            }
            p.stroke?.let {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = p.w
                paint.color = it
                c.drawPath(path, paint)
            }
        }
        return bmp
    }

    val sizes = intArrayOf(128, 256, 512)

    /** أقرب مقاس محفوظ يكفي لعرض بحجم px. */
    fun bucket(px: Float): Int = sizes.firstOrNull { it >= px * 0.9f } ?: sizes.last()

    private fun id(key: String, px: Int) = "art:$key@$px"

    fun cached(key: String, px: Int): ImageBitmap? = CoverImages.cachedSticker(id(key, px))

    /** أي مقاس محفوظ يُعرض حتى يجهز المطلوب. */
    fun anyCached(key: String): ImageBitmap? = sizes.asIterable().firstNotNullOfOrNull { cached(key, it) }

    fun load(key: String, px: Int): ImageBitmap? =
        cached(key, px) ?: draw(key, px)?.asImageBitmap()?.also { CoverImages.keepSticker(id(key, px), it) }
}

/** صورة ملصق مرسوم بالحجم المعروض: من الذاكرة فورًا، أو تُرسم في الخلفية. */
@Composable
internal fun rememberStickerArt(key: String, size: Dp): ImageBitmap? {
    StickerArt.init(LocalContext.current)
    val px = StickerArt.bucket(with(LocalDensity.current) { size.toPx() })
    return key(key) {
        val img by produceState(StickerArt.cached(key, px) ?: StickerArt.anyCached(key), px) {
            StickerArt.cached(key, px)?.let { value = it; return@produceState }
            withContext(Dispatchers.Default) { StickerArt.load(key, px) }?.let { value = it }
        }
        img
    }
}

/** يرسم الملصق بحجم مربع (size × size). */
@Composable
fun StickerIcon(key: String, size: Dp, modifier: Modifier = Modifier) {
    val img = when {
        // ملصق من صورة (من «ملصقاتي» أو نسخة الغلاف)
        CoverImages.isImageSticker(key) -> produceState(CoverImages.cachedSticker(key), key) {
            if (value == null) value = withContext(Dispatchers.IO) { CoverImages.loadSticker(key) }
        }.value
        StickerArt.has(key) -> rememberStickerArt(key, size)
        StickerArt.isName(key) -> null
        else -> {
            // إيموجي قديم
            Text(key, fontSize = (size.value * 0.85f).sp, modifier = modifier)
            return
        }
    }
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        img?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
    }
}
