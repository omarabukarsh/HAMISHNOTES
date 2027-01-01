package com.hamishnotes.app

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import kotlin.math.cbrt
import kotlin.math.max

/**
 * «انتشار الحبر» أثناء الكتابة بقلم الحبر والفرشاة: كل نقطة تصل بـ 70% من عرضها وتكتمل في 110 ms.
 * العرض وحده يتغير: رأس الخط يبقى عند القلم، والخط المحفوظ هو نفسه بلا الحركة.
 *
 * الكلفة ثابتة مهما طال الخط: ما اكتمل عرضه يثبت في صورة الخط الحي، ولا يُرسم في كل إطار إلا آخر
 * 110 ms منه. لا يعمل شيء بعد أن تنتهي الحركة، وتتوقف مع توفير الطاقة أو إن تأخرت الإطارات.
 */
internal object InkSpread {
    const val MS = 110f
    const val START = 0.7f
    /** وقت وصول نقطة مكتملة من البداية (بلا حركة). */
    const val OLD = -1e9f

    /** الساعة (تُستبدل في الاختبارات). */
    var clock: () -> Long = { SystemClock.uptimeMillis() }

    fun growing(born: Float, now: Float) = now - born < MS

    /** نسبة العرض عند [now] لنقطة وصلت عند [born]. */
    fun growth(born: Float, now: Float): Float {
        val t = (now - born) / MS
        if (t >= 1f) return 1f
        val u = 1f - max(0f, t)
        return START + (1f - START) * (1f - u * u * u)
    }

    /**
     * وقت وصول نقطة تبعد [d] عن سابقتها ([prev]): بعد توقف القلم يكون آخر الخط مكتملًا، فينزل عرض ما
     * بعده بالتدريج مع المسافة بدل درجة ظاهرة.
     */
    fun follow(prev: Float, born: Float, d: Float, half: Float): Float {
        if (born <= OLD) return OLD
        val least = growth(prev, born) - (1f - START) * d / (3f * max(half, 1f))
        if (least <= START) return born
        return born - MS * (1f - cbrt(1f - (least - START) / (1f - START)))
    }

    // ---------------------------------------------------------------- متى تعمل

    private const val REST_MS = 60_000L
    private var restUntil = 0L
    private var saverAt = Long.MIN_VALUE / 2
    private var saver = false
    private var late = 0

    /** يُسأل عند نزول القلم. */
    fun allowed(context: Context): Boolean {
        if (!PenPrefs.inkSpread) return false
        val now = clock()
        if (now < restUntil) return false
        if (now - saverAt > 3000L) {
            saverAt = now
            saver = try {
                context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true ||
                    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
            } catch (t: Throwable) {
                false
            }
        }
        return !saver
    }

    /** لا حركة الآن: الجهاز متأخر. */
    val resting: Boolean get() = clock() < restUntil

    /** زمن إطار أثناء الحركة ([ms])، و[period] زمن الإطار المعتاد للشاشة: تأخر متكرر يوقفها دقيقة. */
    fun frame(ms: Float, period: Float) {
        if (ms > max(24f, period * 2.2f)) late += 4 else if (late > 0) late--
        if (late >= 16) {
            late = 0
            restUntil = clock() + REST_MS
        }
    }

    internal fun reset() {
        restUntil = 0L
        saverAt = Long.MIN_VALUE / 2
        late = 0
        held.clear()
    }

    // ---------------------------------------------------------------- خط رُفع عنه القلم

    /** خطوط آخرها ما زال ينتشر، ومتى ينتهي: لا تدخل صورة الصفحة (بعرضها الكامل) قبل ذلك. الخيط الرئيسي. */
    private val held = ArrayList<Pair<Ink, Long>>(4)

    fun hold(ink: Ink, until: Long) { held.add(ink to until) }

    /** ما يجوز رسمه الآن في الصورة: القائمة نفسها، أو ما قبل أول خط لم يكتمل. */
    fun ready(list: List<Ink>): List<Ink> {
        if (held.isEmpty()) return list
        val now = clock()
        held.removeAll { it.second <= now }
        if (held.isEmpty()) return list
        val from = max(0, list.size - 40)
        for (i in from until list.size) if (held.any { it.first === list[i] }) return ArrayList(list.subList(0, i))
        return list
    }

    /** كم يبقى حتى يكتمل أقربها. */
    fun wait(): Long = max(1L, (held.minOfOrNull { it.second } ?: 0L) - clock())
}

/** خط رُفع عنه القلم وآخره ما زال ينتشر: ما اكتمل مسار جاهز، ولا يُبنى في كل إطار إلا الذيل. */
internal class SpreadTail(val ink: Ink, private val outline: PenOutline, private val scale: Float, private val t0: Long) {
    private val base: Path? = PathSink().let { if (outline.settled(it)) it.path.asComposePath() else null }

    private fun now() = (InkSpread.clock() - t0).toFloat()

    fun growing() = outline.growing(now())

    /** false = اكتمل (أو تغيّر حجم الصفحة): يُرسم كأي خط. */
    fun draw(ds: DrawScope, color: Color, visible: Rect): Boolean {
        if (ds.size.width != scale || !growing()) return false
        val tail = PathSink().also { outline.tail(it, now()) }.path.asComposePath()
        val solid = color.copy(alpha = 1f)
        fun paint() {
            base?.let { ds.drawPath(it, solid) }
            ds.drawPath(tail, solid)
        }
        if (color.alpha >= 1f) paint() else ds.drawIntoCanvas { c ->
            c.saveLayer(if (visible.isEmpty) Rect(0f, 0f, ds.size.width, ds.size.height) else visible, Paint().apply { alpha = color.alpha })
            paint()
            c.restore()
        }
        return true
    }
}
