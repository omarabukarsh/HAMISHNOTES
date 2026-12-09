// طبقة توافق iOS: تخطيط النص متعدد الأسطر (StaticLayout) فوق Skia Paragraph (عربي، التفاف، محاذاة، تنسيقات)
package android.text

import android.graphics.Paint
import android.graphics.Typeface
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.paragraph.*

open class TextPaint(flags: Int = 0) : Paint(flags) {
    constructor(p: Paint) : this(0) { set(p) }
    var bgColor: Int = 0
    var linkColor: Int = 0
}

interface Spanned : CharSequence {
    fun getSpans(): List<Triple<Any, Int, Int>>
    companion object {
        const val SPAN_EXCLUSIVE_EXCLUSIVE = 33
        const val SPAN_INCLUSIVE_EXCLUSIVE = 17
        const val SPAN_EXCLUSIVE_INCLUSIVE = 34
        const val SPAN_INCLUSIVE_INCLUSIVE = 18
    }
}
interface Spannable : Spanned { fun setSpan(what: Any, start: Int, end: Int, flags: Int) }

class SpannableString(private val text: CharSequence) : Spannable, CharSequence by text {
    private val spans = ArrayList<Triple<Any, Int, Int>>()
    override fun setSpan(what: Any, start: Int, end: Int, flags: Int) { spans.add(Triple(what, start, end)) }
    override fun getSpans(): List<Triple<Any, Int, Int>> = spans
    override fun toString() = text.toString()
}
class SpannableStringBuilder(text: CharSequence = "") : Spannable, CharSequence {
    private val sb = StringBuilder(text)
    private val spans = ArrayList<Triple<Any, Int, Int>>()
    override val length get() = sb.length
    override fun get(index: Int) = sb[index]
    override fun subSequence(startIndex: Int, endIndex: Int) = sb.subSequence(startIndex, endIndex)
    fun append(t: CharSequence): SpannableStringBuilder { sb.append(t); return this }
    override fun setSpan(what: Any, start: Int, end: Int, flags: Int) { spans.add(Triple(what, start, end)) }
    override fun getSpans() = spans
    override fun toString() = sb.toString()
}

object TextUtils {
    fun isEmpty(s: CharSequence?) = s.isNullOrEmpty()
    enum class TruncateAt { START, MIDDLE, END, MARQUEE }
}

open class Layout internal constructor() {
    enum class Alignment { ALIGN_NORMAL, ALIGN_OPPOSITE, ALIGN_CENTER }
}

class StaticLayout private constructor(
    private val text: CharSequence, private val paint: TextPaint, val width: Int,
    private val align: Layout.Alignment, private val spacingMult: Float, private val spacingAdd: Float,
) : Layout() {
    private val paragraph: Paragraph = build()

    private fun styleFor(p: Paint, bold: Boolean = false, bg: Int? = null): TextStyle {
        val tf = p.typeface ?: Typeface.DEFAULT
        val family = registerFamily(tf)
        return TextStyle().apply {
            color = p.color
            fontSize = p.textSize
            setFontFamilies(arrayOf(family))
            height = spacingMult
            if (bold || p.isFakeBoldText) fontStyle = org.jetbrains.skia.FontStyle.BOLD
            if (p.isUnderlineText) decorationStyle = DecorationStyle(true, false, false, false, p.color, DecorationLineStyle.SOLID, 0f)
            bg?.let { background = org.jetbrains.skia.Paint().apply { color = it } }
        }
    }

    private fun build(): Paragraph {
        val ps = ParagraphStyle().apply {
            alignment = when (align) {
                Alignment.ALIGN_NORMAL -> Alignment_START
                Alignment.ALIGN_OPPOSITE -> Alignment_END
                Alignment.ALIGN_CENTER -> org.jetbrains.skia.paragraph.Alignment.CENTER
            }
            textStyle = styleFor(paint)
        }
        val b = ParagraphBuilder(ps, fonts)
        val s = text.toString()
        val spans = (text as? Spanned)?.getSpans().orEmpty()
        if (spans.isEmpty()) {
            b.pushStyle(styleFor(paint)); b.addText(s); b.popStyle()
        } else {
            // نقسم النص عند حدود التنسيقات
            val cuts = (spans.flatMap { listOf(it.second, it.third) } + 0 + s.length).filter { it in 0..s.length }.distinct().sorted()
            for (i in 0 until cuts.size - 1) {
                val a = cuts[i]; val e = cuts[i + 1]
                if (a >= e) continue
                val active = spans.filter { it.second <= a && it.third >= e }
                val p = TextPaint(paint)
                var bold = false
                var bg: Int? = null
                active.forEach { (what, _, _) ->
                    when (what) {
                        is android.text.style.TypefaceSpan -> what.typeface?.let { p.typeface = it }
                        is android.text.style.StyleSpan -> if (what.style and Typeface.BOLD != 0) bold = true
                        is android.text.style.BackgroundColorSpan -> bg = what.backgroundColor
                        is android.text.style.ForegroundColorSpan -> p.color = what.foregroundColor
                        is android.text.style.UnderlineSpan -> p.isUnderlineText = true
                        is android.text.style.RelativeSizeSpan -> p.textSize = paint.textSize * what.sizeChange
                    }
                }
                b.pushStyle(styleFor(p, bold, bg)); b.addText(s.substring(a, e)); b.popStyle()
            }
        }
        val para = b.build()
        para.layout(width.toFloat())
        return para
    }

    val height: Int get() = kotlin.math.ceil(paragraph.height + spacingAdd * maxOf(0, lineCount - 1)).toInt()
    val lineCount: Int get() = paragraph.lineNumber.toInt()
    fun getHeight() = height
    fun getLineCount() = lineCount
    fun getLineWidth(line: Int): Float = paragraph.lineMetrics.getOrNull(line)?.width?.toFloat() ?: 0f
    fun getLineTop(line: Int): Int = paragraph.lineMetrics.getOrNull(line)?.let { (it.baseline - it.ascent).toInt() } ?: 0
    fun getLineBottom(line: Int): Int = paragraph.lineMetrics.getOrNull(line)?.let { (it.baseline + it.descent).toInt() } ?: height
    fun getLineBaseline(line: Int): Int = paragraph.lineMetrics.getOrNull(line)?.baseline?.toInt() ?: 0
    fun getLineMax(line: Int): Float = getLineWidth(line)
    fun getLineLeft(line: Int): Float = paragraph.lineMetrics.getOrNull(line)?.left?.toFloat() ?: 0f
    fun getLineRight(line: Int): Float = getLineLeft(line) + getLineWidth(line)
    fun getLineStart(line: Int): Int = paragraph.lineMetrics.getOrNull(line)?.startIndex?.toInt() ?: 0
    fun getLineEnd(line: Int): Int = paragraph.lineMetrics.getOrNull(line)?.endIndex?.toInt() ?: text.length
    fun getLineForVertical(v: Int): Int = paragraph.lineMetrics.indexOfFirst { it.baseline + it.descent >= v }.let { if (it < 0) lineCount - 1 else it }
    fun getText(): CharSequence = text
    fun draw(c: android.graphics.Canvas) { paragraph.paint(c, 0f, 0f) }

    class Builder private constructor(private val text: CharSequence, private val paint: TextPaint, private val width: Int) {
        private var align = Alignment.ALIGN_NORMAL
        private var mult = 1f
        private var add = 0f
        fun setAlignment(a: Alignment) = apply { align = a }
        fun setLineSpacing(add: Float, mult: Float) = apply { this.add = add; this.mult = mult }
        fun setIncludePad(b: Boolean) = this
        fun setMaxLines(n: Int) = this
        fun setEllipsize(e: TextUtils.TruncateAt?) = this
        fun setBreakStrategy(s: Int) = this
        fun setHyphenationFrequency(f: Int) = this
        fun setTextDirection(d: Any?) = this
        fun setJustificationMode(m: Int) = this
        fun build() = StaticLayout(text, paint, width, align, mult, add)
        companion object {
            fun obtain(text: CharSequence, start: Int, end: Int, paint: TextPaint, width: Int) = Builder(text.subSequence(start, end), paint, width)
        }
    }

    companion object {
        private val Alignment_START = org.jetbrains.skia.paragraph.Alignment.START
        private val Alignment_END = org.jetbrains.skia.paragraph.Alignment.END
        private val provider = TypefaceFontProvider()
        private val registered = HashMap<Typeface, String>()
        internal val fonts: FontCollection by lazy {
            FontCollection().apply {
                setDynamicFontManager(provider)
                setDefaultFontManager(FontMgr.default)
                setEnableFallback(true)
            }
        }
        internal fun registerFamily(tf: Typeface): String = com.hamishnotes.app.synchronized(registered) {
            registered.getOrPut(tf) {
                val name = "hamish-tf-${registered.size}"
                tf.skTypeface()?.let { provider.registerTypeface(it, name) }
                name
            }
        }
    }
}

private typealias Alignment = Layout.Alignment
