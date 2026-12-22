package com.hamishnotes.app

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.TabStopSpan
import android.text.style.LineHeightSpan
import android.text.style.MetricAffectingSpan
import android.text.style.StrikethroughSpan
import android.text.style.UnderlineSpan
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.File
import java.util.Locale
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * محوّل باوربوينت (PPTX) إلى PDF مكتوب بالكامل داخل التطبيق، بلا أي مكتبة خارجية:
 * يقرأ الملف (ZIP + XML)، ويرسم كل شريحة على Canvas (الخلفية، الأشكال، النصوص، الصور، الجداول،
 * المجموعات، SmartArt)، ثم يكتب الصفحات PDF عبر PdfDocument من أندرويد نفسه.
 *
 * الوحدات: كل الإحداثيات بالنقطة (pt = 1/72 بوصة)، وملف PPTX يستعمل EMU (12700 لكل نقطة).
 * غير مدعوم حاليًا: المخططات البيانية (Charts)، صور EMF/WMF، الصوت والفيديو، والحركات.
 */
object PptxConverter {
    private const val EMU = 12700f

    /** عرض مفتوح للقراءة. */
    class Deck internal constructor(
        internal val zip: ZipFile,
        val widthPt: Float,
        val heightPt: Float,
        internal val slides: List<String>,
        internal val defaultText: Element?,
        internal val tableStyles: Element? = null,
        internal val firstNumber: Int = 1
    ) : java.io.Closeable {
        val slideCount: Int get() = slides.size
        internal val xmlCache = HashMap<String, Element?>()
        internal val relCache = HashMap<String, Map<String, Rel>>()
        internal val imgCache = HashMap<String, Bitmap?>()
        override fun close() {
            imgCache.values.forEach { it?.recycle() }
            imgCache.clear()
            zip.close()
        }
    }

    internal class Rel(val type: String, val target: String)

    fun isConvertible(name: String?): Boolean {
        val n = name?.lowercase() ?: return false
        return n.endsWith(".pptx") || n.endsWith(".ppsx") || n.endsWith(".pptm") || n.endsWith(".potx")
    }

    // ------------------------------------------------------------------ الواجهة العامة

    fun open(file: File): Deck {
        val zip = ZipFile(file)
        try {
            val pres = readXml(zip, "ppt/presentation.xml") ?: error("not a presentation")
            val sz = pres.kid("sldSz")
            val w = (sz?.attr("cx")?.toFloatOrNull() ?: 9144000f) / EMU
            val h = (sz?.attr("cy")?.toFloatOrNull() ?: 6858000f) / EMU
            val rels = readRels(zip, "ppt/presentation.xml")
            val slides = pres.kid("sldIdLst")?.kids()?.mapNotNull { rels[it.rid("id")]?.target }
                ?.filter { zip.getEntry(it) != null } ?: emptyList()
            val ts = rels.values.firstOrNull { it.type.endsWith("/tableStyles") }?.target?.let { readXml(zip, it) }
            return Deck(zip, w, h, slides, pres.kid("defaultTextStyle"), ts, pres.num("firstSlideNum")?.toInt() ?: 1)
        } catch (t: Throwable) {
            zip.close()
            throw t
        }
    }

    /** يحوّل الملف كاملًا إلى PDF. يعيد عدد الصفحات المكتوبة. */
    fun convert(input: File, output: File, progress: (Int, Int) -> Unit = { _, _ -> }): Int {
        open(input).use { deck ->
            val doc = PdfDocument()
            try {
                var n = 0
                val pw = deck.widthPt.roundToInt().coerceAtLeast(1)
                val ph = deck.heightPt.roundToInt().coerceAtLeast(1)
                for (i in 0 until deck.slideCount) {
                    progress(i, deck.slideCount)
                    if (isHidden(deck, i)) continue
                    val page = doc.startPage(PdfDocument.PageInfo.Builder(pw, ph, n + 1).create())
                    try {
                        renderSlide(deck, i, page.canvas)
                    } catch (t: Throwable) {
                        // شريحة معطوبة لا توقف الملف كله
                    }
                    doc.finishPage(page)
                    n++
                    // الصور الكبيرة تُحرّر بين الشرائح
                    deck.imgCache.values.forEach { it?.recycle() }
                    deck.imgCache.clear()
                }
                if (n == 0) error("no slides")
                output.outputStream().use { doc.writeTo(it) }
                return n
            } finally {
                doc.close()
            }
        }
    }

    /** صورة لشريحة واحدة (للمعاينة والاختبار). scale = بكسل لكل نقطة. */
    fun renderBitmap(deck: Deck, index: Int, scale: Float): Bitmap {
        val bmp = Bitmap.createBitmap(
            (deck.widthPt * scale).roundToInt().coerceAtLeast(1),
            (deck.heightPt * scale).roundToInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        c.scale(scale, scale)
        renderSlide(deck, index, c)
        return bmp
    }

    fun isHidden(deck: Deck, index: Int): Boolean =
        part(deck, deck.slides[index])?.root?.attr("show") == "0"

    /** يرسم الشريحة على Canvas وحدته النقطة. */
    fun renderSlide(deck: Deck, index: Int, canvas: Canvas) {
        val slide = part(deck, deck.slides[index]) ?: return
        val layout = slide.relOfType("slideLayout")?.let { part(deck, it) }
        val master = layout?.relOfType("slideMaster")?.let { part(deck, it) }
        val theme = master?.relOfType("theme")?.let { part(deck, it) }?.root
        val clrMap = HashMap<String, String>()
        master?.root?.kid("clrMap")?.let { m -> m.attrMap().forEach { (k, v) -> clrMap[k] = v } }
        slide.root.kid("clrMapOvr")?.kid("overrideClrMapping")?.attrMap()?.forEach { (k, v) -> clrMap[k] = v }
        val ctx = Ctx(deck, slide, layout, master, theme, clrMap, canvas, number = deck.firstNumber + index)

        canvas.save()
        canvas.clipRect(0f, 0f, deck.widthPt, deck.heightPt)
        canvas.drawColor(Color.WHITE)
        drawBackground(ctx)
        // أشكال القالب الرئيسي ثم التخطيط ثم الشريحة (الحاويات النائبة في القوالب لا تُرسم)
        val showMaster = slide.root.attr("showMasterSp") != "0" && layout?.root?.attr("showMasterSp") != "0"
        if (master != null && showMaster) drawTree(ctx.on(master), master.spTree(), templateLayer = true)
        if (layout != null && slide.root.attr("showMasterSp") != "0") drawTree(ctx.on(layout), layout.spTree(), templateLayer = true)
        drawTree(ctx, slide.spTree(), templateLayer = false)
        canvas.restore()
    }

    // ------------------------------------------------------------------ الأجزاء والعلاقات

    internal class Part(val path: String, val root: Element, val rels: Map<String, Rel>) {
        fun relOfType(suffix: String): String? = rels.values.firstOrNull { it.type.endsWith("/$suffix") }?.target
        fun spTree(): Element? = root.kid("cSld")?.kid("spTree")
    }

    private fun part(deck: Deck, path: String): Part? {
        val root = deck.xmlCache.getOrPut(path) { readXml(deck.zip, path) } ?: return null
        val rels = deck.relCache.getOrPut(path) { readRels(deck.zip, path) }
        return Part(path, root, rels)
    }

    private val dbf: DocumentBuilderFactory by lazy {
        DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isExpandEntityReferences = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        }
    }

    private fun readXml(zip: ZipFile, path: String): Element? {
        val e = zip.getEntry(path) ?: return null
        return try {
            zip.getInputStream(e).use { synchronized(dbf) { dbf.newDocumentBuilder() }.parse(it).documentElement }
        } catch (t: Throwable) {
            null
        }
    }

    private fun readRels(zip: ZipFile, path: String): Map<String, Rel> {
        val dir = path.substringBeforeLast('/', "")
        val name = path.substringAfterLast('/')
        val relPath = (if (dir.isEmpty()) "" else "$dir/") + "_rels/$name.rels"
        val root = readXml(zip, relPath) ?: return emptyMap()
        val out = HashMap<String, Rel>()
        root.kids().forEach { r ->
            if (r.attr("TargetMode") == "External") return@forEach
            val id = r.attr("Id") ?: return@forEach
            val t = r.attr("Target") ?: return@forEach
            out[id] = Rel(r.attr("Type") ?: "", resolve(dir, t))
        }
        return out
    }

    private fun resolve(dir: String, target: String): String {
        if (target.startsWith("/")) return target.drop(1)
        val parts = ArrayList<String>()
        if (dir.isNotEmpty()) parts.addAll(dir.split('/'))
        target.split('/').forEach { s ->
            when (s) {
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                ".", "" -> {}
                else -> parts.add(s)
            }
        }
        return parts.joinToString("/")
    }

    // ------------------------------------------------------------------ أدوات XML

    private fun Element.kids(): List<Element> {
        val out = ArrayList<Element>()
        var n: Node? = firstChild
        while (n != null) {
            if (n is Element) out.add(n)
            n = n.nextSibling
        }
        return out
    }

    private fun Element.ln(): String = localName ?: nodeName.substringAfter(':')

    private fun Element.kid(name: String): Element? {
        var n: Node? = firstChild
        while (n != null) {
            if (n is Element && n.ln() == name) return n
            n = n.nextSibling
        }
        return null
    }

    private fun Element.kidsNamed(name: String): List<Element> = kids().filter { it.ln() == name }

    private fun Element.attr(name: String): String? {
        val a = attributes ?: return null
        for (i in 0 until a.length) {
            val n = a.item(i)
            val l = n.localName ?: n.nodeName.substringAfter(':')
            if (l == name) return n.nodeValue
        }
        return null
    }

    /** خاصية علاقة (r:id، r:embed…): لها نطاق أسماء، بخلاف id العادي. */
    private fun Element.rid(name: String): String? {
        val a = attributes ?: return null
        for (i in 0 until a.length) {
            val n = a.item(i)
            val l = n.localName ?: n.nodeName.substringAfter(':')
            if (l == name && (n.namespaceURI != null || n.nodeName.contains(':'))) return n.nodeValue
        }
        return null
    }

    private fun Element.attrMap(): Map<String, String> {
        val a = attributes ?: return emptyMap()
        val m = HashMap<String, String>()
        for (i in 0 until a.length) {
            val n = a.item(i)
            if (n.nodeName.startsWith("xmlns")) continue
            m[n.localName ?: n.nodeName.substringAfter(':')] = n.nodeValue
        }
        return m
    }

    private fun Element.num(name: String): Float? = attr(name)?.toFloatOrNull()

    // ------------------------------------------------------------------ سياق الرسم

    private class Ctx(
        val deck: Deck,
        val slide: Part,
        val layout: Part?,
        val master: Part?,
        val theme: Element?,
        val clrMap: Map<String, String>,
        val canvas: Canvas,
        /** الجزء الذي تُقرأ منه العلاقات (الصور) للشكل الحالي. */
        val owner: Part = slide,
        val number: Int = 1
    ) {
        fun on(p: Part) = Ctx(deck, slide, layout, master, theme, clrMap, canvas, p, number)
        val scheme: Element? get() = theme?.kid("themeElements")?.kid("clrScheme")
        val fmt: Element? get() = theme?.kid("themeElements")?.kid("fmtScheme")
        val fonts: Element? get() = theme?.kid("themeElements")?.kid("fontScheme")
    }

    // ------------------------------------------------------------------ الألوان

    private val colorTags = setOf("srgbClr", "schemeClr", "sysClr", "prstClr", "scrgbClr", "hslClr")

    /** اللون من عنصر حاوٍ (solidFill…) أو من عنصر اللون نفسه. */
    private fun color(ctx: Ctx, el: Element?, ph: Int? = null): Int? {
        if (el == null) return null
        val c = if (el.ln() in colorTags) el else el.kids().firstOrNull { it.ln() in colorTags } ?: return null
        var argb: Int = when (c.ln()) {
            "srgbClr" -> parseHex(c.attr("val")) ?: return null
            "sysClr" -> parseHex(c.attr("lastClr")) ?: if (c.attr("val") == "window") Color.WHITE else Color.BLACK
            "schemeClr" -> {
                val v = c.attr("val") ?: return null
                if (v == "phClr") ph ?: Color.BLACK else schemeColor(ctx, v) ?: return null
            }
            "prstClr" -> presetColor(c.attr("val"))
            "scrgbClr" -> {
                fun p(n: String) = ((c.num(n) ?: 0f) / 100000f * 255f).roundToInt().coerceIn(0, 255)
                Color.rgb(p("r"), p("g"), p("b"))
            }
            "hslClr" -> {
                val hsl = floatArrayOf((c.num("hue") ?: 0f) / 60000f, (c.num("sat") ?: 0f) / 100000f, (c.num("lum") ?: 0f) / 100000f)
                hslToRgb(hsl)
            }
            else -> return null
        }
        // التعديلات: الشفافية، الإضاءة، التفتيح والتغميق
        c.kids().forEach { m ->
            val v = (m.num("val") ?: 0f) / 100000f
            argb = when (m.ln()) {
                "alpha" -> (argb and 0x00FFFFFF) or ((v * 255f).roundToInt().coerceIn(0, 255) shl 24)
                "lumMod" -> modHsl(argb) { it[2] = (it[2] * v).coerceIn(0f, 1f) }
                "lumOff" -> modHsl(argb) { it[2] = (it[2] + v).coerceIn(0f, 1f) }
                "satMod" -> modHsl(argb) { it[1] = (it[1] * v).coerceIn(0f, 1f) }
                // tint وshade يُحسبان في الفضاء الخطي (scRGB) كما يفعل باوربوينت
                "tint" -> mapRgb(argb) { ch -> toSrgb(1f - (1f - toLinear(ch)) * v) }
                "shade" -> mapRgb(argb) { ch -> toSrgb(toLinear(ch) * v) }
                else -> argb
            }
        }
        return argb
    }

    private fun toLinear(ch: Int): Float {
        val c = ch / 255f
        return if (c <= 0.04045f) c / 12.92f else Math.pow(((c + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
    }

    private fun toSrgb(l0: Float): Float {
        val l = l0.coerceIn(0f, 1f)
        val c = if (l <= 0.0031308f) l * 12.92f else 1.055f * Math.pow(l.toDouble(), 1 / 2.4).toFloat() - 0.055f
        return c * 255f
    }

    private fun schemeColor(ctx: Ctx, v0: String): Int? {
        val v = when (v0) {
            "bg1", "tx1", "bg2", "tx2" -> ctx.clrMap[v0] ?: mapOf("bg1" to "lt1", "tx1" to "dk1", "bg2" to "lt2", "tx2" to "dk2")[v0]!!
            else -> v0
        }
        val node = ctx.scheme?.kid(v) ?: return when (v) {
            "dk1" -> Color.BLACK
            "lt1" -> Color.WHITE
            else -> null
        }
        val c = node.kids().firstOrNull() ?: return null
        return when (c.ln()) {
            "srgbClr" -> parseHex(c.attr("val"))
            "sysClr" -> parseHex(c.attr("lastClr")) ?: if (c.attr("val") == "window") Color.WHITE else Color.BLACK
            else -> null
        }
    }

    private fun parseHex(s: String?): Int? {
        if (s == null || s.length != 6) return null
        return s.toLongOrNull(16)?.let { (0xFF000000 or it).toInt() }
    }

    private fun presetColor(name: String?): Int = when (name?.lowercase()) {
        "white" -> Color.WHITE
        "red" -> Color.RED
        "green" -> Color.rgb(0, 128, 0)
        "blue" -> Color.BLUE
        "yellow" -> Color.YELLOW
        "gray", "grey" -> Color.GRAY
        "orange" -> Color.rgb(255, 165, 0)
        "purple" -> Color.rgb(128, 0, 128)
        else -> Color.BLACK
    }

    private fun mapRgb(c: Int, f: (Int) -> Float): Int =
        Color.argb(Color.alpha(c), f(Color.red(c)).roundToInt().coerceIn(0, 255), f(Color.green(c)).roundToInt().coerceIn(0, 255), f(Color.blue(c)).roundToInt().coerceIn(0, 255))

    private fun modHsl(c: Int, f: (FloatArray) -> Unit): Int {
        val hsl = rgbToHsl(c)
        f(hsl)
        return (hslToRgb(hsl) and 0x00FFFFFF) or (c and 0xFF000000.toInt())
    }

    private fun rgbToHsl(c: Int): FloatArray {
        val r = Color.red(c) / 255f; val g = Color.green(c) / 255f; val b = Color.blue(c) / 255f
        val mx = max(r, max(g, b)); val mn = min(r, min(g, b))
        val l = (mx + mn) / 2f
        if (mx == mn) return floatArrayOf(0f, 0f, l)
        val d = mx - mn
        val s = if (l > 0.5f) d / (2f - mx - mn) else d / (mx + mn)
        val h = when (mx) {
            r -> ((g - b) / d + (if (g < b) 6f else 0f))
            g -> ((b - r) / d + 2f)
            else -> ((r - g) / d + 4f)
        }
        return floatArrayOf(h, s, l)   // h بوحدة السدس (0..6)
    }

    private fun hslToRgb(hsl: FloatArray): Int {
        val h = hsl[0] / 6f; val s = hsl[1]; val l = hsl[2]
        if (s == 0f) { val v = (l * 255f).roundToInt(); return Color.rgb(v, v, v) }
        val q = if (l < 0.5f) l * (1 + s) else l + s - l * s
        val p = 2 * l - q
        fun hue(t0: Float): Float {
            var t = t0
            if (t < 0) t += 1f
            if (t > 1) t -= 1f
            return when {
                t < 1f / 6f -> p + (q - p) * 6f * t
                t < 1f / 2f -> q
                t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
                else -> p
            }
        }
        return Color.rgb((hue(h + 1f / 3f) * 255f).roundToInt(), (hue(h) * 255f).roundToInt(), (hue(h - 1f / 3f) * 255f).roundToInt())
    }

    // ------------------------------------------------------------------ التعبئة والخط

    private sealed class Fill {
        class Solid(val color: Int) : Fill()
        class Grad(val stops: List<Pair<Float, Int>>, val angle: Float, val radial: Boolean) : Fill()
        class Image(val bmp: Bitmap, val crop: RectF?, val tile: Element? = null) : Fill()
    }

    private fun fillFrom(ctx: Ctx, el: Element, ph: Int?): Fill? = when (el.ln()) {
        "solidFill" -> color(ctx, el, ph)?.let { Fill.Solid(it) }
        "gradFill" -> {
            val stops = el.kid("gsLst")?.kids()?.mapNotNull { gs ->
                val c = color(ctx, gs, ph) ?: return@mapNotNull null
                ((gs.num("pos") ?: 0f) / 100000f) to c
            }?.sortedBy { it.first } ?: emptyList()
            val lin = el.kid("lin")
            when {
                stops.isEmpty() -> null
                stops.size == 1 -> Fill.Solid(stops[0].second)
                else -> Fill.Grad(stops, (lin?.num("ang") ?: 5400000f) / 60000f, el.kid("path") != null)
            }
        }
        "pattFill" -> color(ctx, el.kid("fgClr"), ph)?.let { Fill.Solid(it) }
        "blipFill" -> blipBitmap(ctx, el)?.let { Fill.Image(it, srcRect(el), el.kid("tile")) }
        else -> null
    }

    /** null = لا تعبئة. */
    private fun shapeFill(ctx: Ctx, spPr: Element?, style: Element?, inherited: Element?): Fill? {
        val own = listOfNotNull(spPr, inherited).firstNotNullOfOrNull { pr ->
            pr.kids().firstOrNull { it.ln() in setOf("noFill", "solidFill", "gradFill", "blipFill", "pattFill", "grpFill") }
        }
        if (own != null) return if (own.ln() == "noFill" || own.ln() == "grpFill") null else fillFrom(ctx, own, null)
        val ref = style?.kid("fillRef") ?: return null
        val idx = ref.num("idx")?.toInt() ?: 0
        val ph = color(ctx, ref)
        if (idx <= 0) return null
        val list = if (idx >= 1000) ctx.fmt?.kid("bgFillStyleLst") else ctx.fmt?.kid("fillStyleLst")
        val item = list?.kids()?.getOrNull((if (idx >= 1000) idx - 1000 else idx) - 1)
        return item?.let { fillFrom(ctx, it, ph) } ?: ph?.let { Fill.Solid(it) }
    }

    private class Stroke(val color: Int, val width: Float, val dash: FloatArray?, val headEnd: String?, val tailEnd: String?, val grad: Fill.Grad? = null)

    private fun shapeLine(ctx: Ctx, spPr: Element?, style: Element?, inherited: Element?): Stroke? {
        val ln = spPr?.kid("ln") ?: inherited?.kid("ln")
        val ref = style?.kid("lnRef")
        val refIdx = ref?.num("idx")?.toInt() ?: 0
        val refColor = ref?.let { color(ctx, it) }
        val themeLn = if (refIdx > 0) ctx.fmt?.kid("lnStyleLst")?.kids()?.getOrNull(refIdx - 1) else null
        if (ln?.kid("noFill") != null) return null
        val col = ln?.kid("solidFill")?.let { color(ctx, it) }
            ?: ln?.kid("gradFill")?.let { (fillFrom(ctx, it, null) as? Fill.Grad)?.stops?.first()?.second }
            ?: themeLn?.kid("solidFill")?.let { color(ctx, it, refColor) }
            ?: refColor
            ?: return null
        val w = (ln?.num("w") ?: themeLn?.num("w") ?: 9525f) / EMU
        val dash = when (ln?.kid("prstDash")?.attr("val")) {
            "dash", "lgDash", "sysDash" -> floatArrayOf(w * 4, w * 3)
            "dot", "sysDot" -> floatArrayOf(w, w * 2)
            "dashDot", "lgDashDot" -> floatArrayOf(w * 4, w * 2, w, w * 2)
            else -> null
        }
        val grad = ln?.kid("gradFill")?.let { fillFrom(ctx, it, null) as? Fill.Grad }
        return Stroke(col, max(w, 0.25f), dash, ln?.kid("headEnd")?.attr("type"), ln?.kid("tailEnd")?.attr("type"), grad)
    }

    private fun outerShadow(ctx: Ctx, spPr: Element?, style: Element?): Element? {
        spPr?.kid("effectLst")?.let { return it.kid("outerShdw") }
        val idx = style?.kid("effectRef")?.num("idx")?.toInt() ?: return null
        if (idx <= 0) return null
        return ctx.fmt?.kid("effectStyleLst")?.kids()?.getOrNull(idx - 1)?.kid("effectLst")?.kid("outerShdw")
    }

    private fun drawShadow(ctx: Ctx, sh: Element, path: Path) {
        val col = color(ctx, sh) ?: return
        val blur = (sh.num("blurRad") ?: 0f) / EMU
        val dist = (sh.num("dist") ?: 0f) / EMU
        val dir = (sh.num("dir") ?: 0f) / 60000f * PI.toFloat() / 180f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = col
            if (blur > 0.5f) maskFilter = BlurMaskFilter(blur / 2f, BlurMaskFilter.Blur.NORMAL)
        }
        val c = ctx.canvas
        c.save()
        c.translate(cos(dir) * dist, sin(dir) * dist)
        c.drawPath(path, p)
        c.restore()
    }

    private fun gradShader(f: Fill.Grad, bounds: RectF): Shader {
        val colors = f.stops.map { it.second }.toIntArray()
        val pos = f.stops.map { it.first }.toFloatArray()
        if (f.radial) return RadialGradient(bounds.centerX(), bounds.centerY(), max(1f, max(bounds.width(), bounds.height()) / 1.6f), colors, pos, Shader.TileMode.CLAMP)
        val a = f.angle * PI.toFloat() / 180f
        val cx = bounds.centerX(); val cy = bounds.centerY()
        val half = max(0.5f, (abs(bounds.width() * cos(a)) + abs(bounds.height() * sin(a))) / 2f)
        return LinearGradient(cx - cos(a) * half, cy - sin(a) * half, cx + cos(a) * half, cy + sin(a) * half, colors, pos, Shader.TileMode.CLAMP)
    }

    private fun paintFill(ctx: Ctx, f: Fill, path: Path, bounds: RectF) {
        val c = ctx.canvas
        when (f) {
            is Fill.Solid -> c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = f.color })
            is Fill.Grad -> {
                c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = gradShader(f, bounds) })
            }
            is Fill.Image -> {
                val t = f.tile
                if (t != null) {
                    // تبليط: حجم الصورة الطبيعي (96 نقطة في البوصة) × sx/sy مع إزاحة tx/ty
                    val sx = (t.num("sx") ?: 100000f) / 100000f * 0.75f
                    val sy = (t.num("sy") ?: 100000f) / 100000f * 0.75f
                    val m = Matrix().apply {
                        setScale(sx, sy)
                        postTranslate(bounds.left + (t.num("tx") ?: 0f) / EMU, bounds.top + (t.num("ty") ?: 0f) / EMU)
                    }
                    val sh = BitmapShader(f.bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply { setLocalMatrix(m) }
                    c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { shader = sh })
                } else {
                    c.save()
                    c.clipPath(path)
                    drawBitmap(c, f.bmp, f.crop, bounds)
                    c.restore()
                }
            }
        }
    }

    private fun strokePath(ctx: Ctx, s: Stroke, path: Path) {
        ctx.canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = s.color
            strokeWidth = s.width
            strokeJoin = Paint.Join.ROUND
            if (s.dash != null) pathEffect = android.graphics.DashPathEffect(s.dash, 0f)
            s.grad?.let { g -> shader = gradShader(g, RectF().also { path.computeBounds(it, true) }) }
        })
    }

    // ------------------------------------------------------------------ الصور

    private fun srcRect(blipFill: Element): RectF? {
        val r = blipFill.kid("srcRect") ?: return null
        fun v(n: String) = (r.num(n) ?: 0f) / 100000f
        return RectF(v("l"), v("t"), v("r"), v("b"))
    }

    private fun blipBitmap(ctx: Ctx, blipFill: Element): Bitmap? {
        val blip = blipFill.kid("blip") ?: return null
        val id = blip.rid("embed") ?: return null
        val path = ctx.owner.rels[id]?.target ?: return null
        val src = image(ctx.deck, path) ?: return null
        // clrChange: لون معيّن (غالبًا الأبيض) يصير شفافًا
        val cc = blip.kid("clrChange") ?: return src
        val from = color(ctx, cc.kid("clrFrom")) ?: return src
        val toEl = cc.kid("clrTo")
        val to = color(ctx, toEl) ?: return src
        val key = "$path#clr${Integer.toHexString(from)}>${Integer.toHexString(to)}"
        if (ctx.deck.imgCache.containsKey(key)) return ctx.deck.imgCache[key]
        val out = try { replaceColor(src, from, to) } catch (t: OutOfMemoryError) { src }
        ctx.deck.imgCache[key] = out
        return out
    }

    /** يستبدل اللون (بتسامح بسيط لضغط JPEG) بلون آخر قد يكون شفافًا. */
    private fun replaceColor(src: Bitmap, from: Int, to: Int): Bitmap {
        val w = src.width; val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        val fr = Color.red(from); val fg = Color.green(from); val fb = Color.blue(from)
        val tol = 18
        for (i in px.indices) {
            val p = px[i]
            if (Color.alpha(p) == 0) continue
            if (kotlin.math.abs(Color.red(p) - fr) <= tol && kotlin.math.abs(Color.green(p) - fg) <= tol &&
                kotlin.math.abs(Color.blue(p) - fb) <= tol) px[i] = to
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun image(deck: Deck, path: String): Bitmap? = deck.imgCache.getOrPut(path) {
        val e = deck.zip.getEntry(path) ?: return@getOrPut null
        try {
            val bytes = deck.zip.getInputStream(e).use { it.readBytes() }
            if (Metafile.isEmf(bytes) || Metafile.isWmf(bytes)) return@getOrPut Metafile.toBitmap(bytes, 1600)
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
            if (o.outWidth <= 0) return@getOrPut null
            // حد أقصى معقول لحجم الصورة داخل الـ PDF
            var sample = 1
            while (o.outWidth / sample > 2400 || o.outHeight / sample > 2400) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        } catch (t: Throwable) {
            null
        }
    }

    private fun drawBitmap(c: Canvas, bmp: Bitmap, crop: RectF?, dst: RectF) {
        val src = if (crop == null) Rect(0, 0, bmp.width, bmp.height) else Rect(
            (bmp.width * crop.left).roundToInt(), (bmp.height * crop.top).roundToInt(),
            (bmp.width * (1f - crop.right)).roundToInt(), (bmp.height * (1f - crop.bottom)).roundToInt()
        )
        c.drawBitmap(bmp, src, dst, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    }

    // ------------------------------------------------------------------ الخلفية

    private fun drawBackground(ctx: Ctx) {
        val full = RectF(0f, 0f, ctx.deck.widthPt, ctx.deck.heightPt)
        for (p in listOfNotNull(ctx.slide, ctx.layout, ctx.master)) {
            val bg = p.root.kid("cSld")?.kid("bg") ?: continue
            val pc = ctx.on(p)
            val fill: Fill? = bg.kid("bgPr")?.let { pr ->
                pr.kids().firstOrNull { it.ln() != "effectLst" && it.ln() != "extLst" }?.let { if (it.ln() == "noFill") null else fillFrom(pc, it, null) }
            } ?: bg.kid("bgRef")?.let { ref ->
                val idx = ref.num("idx")?.toInt() ?: 0
                val ph = color(pc, ref)
                val item = if (idx >= 1001) pc.fmt?.kid("bgFillStyleLst")?.kids()?.getOrNull(idx - 1001)
                else if (idx > 0) pc.fmt?.kid("fillStyleLst")?.kids()?.getOrNull(idx - 1) else null
                item?.let { fillFrom(pc, it, ph) } ?: ph?.let { Fill.Solid(it) }
            }
            if (fill != null) {
                paintFill(pc, fill, Path().apply { addRect(full, Path.Direction.CW) }, full)
                return
            }
        }
    }

    // ------------------------------------------------------------------ الأشجار والأشكال

    private fun drawTree(ctx: Ctx, tree: Element?, templateLayer: Boolean) {
        tree ?: return
        for (el in expand(tree)) {
            try {
                when (el.ln()) {
                    "sp" -> {
                        if (templateLayer && placeholder(el) != null) continue
                        drawSp(ctx, el)
                    }
                    "cxnSp" -> drawSp(ctx, el)
                    "pic" -> {
                        if (templateLayer && placeholder(el) != null) continue
                        drawPic(ctx, el)
                    }
                    "grpSp" -> drawGroup(ctx, el, templateLayer)
                    "graphicFrame" -> drawGraphicFrame(ctx, el)
                }
            } catch (t: Throwable) {
                // شكل لا نفهمه يُتجاوز
            }
        }
    }

    /** يفك AlternateContent: نأخذ البديل الاحتياطي إن وُجد. */
    private fun expand(tree: Element): List<Element> = tree.kids().flatMap { k ->
        if (k.ln() == "AlternateContent") {
            val pick = k.kid("Fallback") ?: k.kid("Choice")
            pick?.kids() ?: emptyList()
        } else listOf(k)
    }

    private class Ph(val type: String?, val idx: String?)

    private fun placeholder(el: Element): Ph? {
        val nv = el.kids().firstOrNull { it.ln().startsWith("nv") } ?: return null
        val ph = nv.kid("nvPr")?.kid("ph") ?: return null
        return Ph(ph.attr("type"), ph.attr("idx"))
    }

    private fun findPh(part: Part?, ph: Ph, byTypeOnly: Boolean): Element? {
        val tree = part?.spTree() ?: return null
        val all = expand(tree).filter { it.ln() == "sp" || it.ln() == "pic" }
        fun typeOf(e: Element) = placeholder(e)?.type ?: "body"
        val want = ph.type ?: "body"
        if (!byTypeOnly && ph.idx != null) {
            all.firstOrNull { placeholder(it)?.idx == ph.idx }?.let { return it }
        }
        fun norm(t: String) = when (t) { "ctrTitle" -> "title"; "subTitle", "obj" -> "body"; else -> t }
        return all.firstOrNull { placeholder(it) != null && typeOf(it) == want }
            ?: all.firstOrNull { placeholder(it) != null && norm(typeOf(it)) == norm(want) }
    }

    /** الحاويات الموروثة للشكل: [تخطيط، قالب رئيسي]. */
    private fun inheritedFor(ctx: Ctx, el: Element): List<Element> {
        val ph = placeholder(el) ?: return emptyList()
        return when (ctx.owner) {
            ctx.slide -> listOfNotNull(findPh(ctx.layout, ph, false), findPh(ctx.master, ph, true))
            ctx.layout -> listOfNotNull(findPh(ctx.master, ph, true))
            else -> emptyList()
        }
    }

    private class Xf(val x: Float, val y: Float, val w: Float, val h: Float, val rot: Float, val flipH: Boolean, val flipV: Boolean)

    private fun xfrmOf(pr: Element?): Xf? = pr?.kid("xfrm")?.let { xf(it) }

    /** تحويل إحداثيات أبناء المجموعة إلى إحداثيات الشريحة: x' = sx·x + tx.
     *  لا نكبّر اللوحة نفسها، فيبقى سُمك الخطوط وحجم النص كما هو في باوربوينت. */
    private class GMap(val sx: Float, val sy: Float, val tx: Float, val ty: Float, val mirrored: Boolean = false)
    private val gmap = ThreadLocal<GMap?>()

    private fun xf(x: Element): Xf? {
        val off = x.kid("off") ?: return null
        val ext = x.kid("ext") ?: return null
        var px = (off.num("x") ?: 0f) / EMU; var py = (off.num("y") ?: 0f) / EMU
        var pw = (ext.num("cx") ?: 0f) / EMU; var phh = (ext.num("cy") ?: 0f) / EMU
        gmap.get()?.let { g -> px = g.sx * px + g.tx; py = g.sy * py + g.ty; pw *= g.sx; phh *= g.sy }
        return Xf(px, py, pw, phh, (x.num("rot") ?: 0f) / 60000f, x.attr("flipH") == "1", x.attr("flipV") == "1")
    }

    private fun drawSp(ctx: Ctx, sp: Element) {
        val spPr = sp.kid("spPr")
        val inh = inheritedFor(ctx, sp)
        val xf = xfrmOf(spPr) ?: inh.firstNotNullOfOrNull { xfrmOf(it.kid("spPr")) } ?: return
        val style = sp.kid("style")
        val c = ctx.canvas
        c.save()
        rotate(c, xf)
        val geomPr = if (spPr?.kid("prstGeom") != null || spPr?.kid("custGeom") != null) spPr else inh.firstOrNull { it.kid("spPr")?.kid("prstGeom") != null }?.kid("spPr") ?: spPr
        val bounds = RectF(xf.x, xf.y, xf.x + xf.w, xf.y + xf.h)
        val path = geometry(geomPr, xf.w, xf.h)
        if (path != null) {
            val m = Matrix()
            if (xf.flipH || xf.flipV) m.setScale(if (xf.flipH) -1f else 1f, if (xf.flipV) -1f else 1f, xf.w / 2f, xf.h / 2f)
            m.postTranslate(xf.x, xf.y)
            path.transform(m)
            val fill = shapeFill(ctx, spPr, style, inh.firstOrNull()?.kid("spPr"))
            if (fill != null && !isLineOnly(geomPr)) {
                outerShadow(ctx, spPr, style)?.let { sh -> drawShadow(ctx, sh, path) }
                paintFill(ctx, fill, path, bounds)
            }
            shapeLine(ctx, spPr, style, inh.firstOrNull()?.kid("spPr"))?.let { s ->
                strokePath(ctx, s, path)
                arrowHeads(ctx, s, geomPr, xf)
            }
        }
        sp.kid("txBody")?.let { tb ->
            val txXf = sp.kid("txXfrm")?.let { xf(it) }
            val box = if (txXf != null) RectF(txXf.x, txXf.y, txXf.x + txXf.w, txXf.y + txXf.h)
                else textRect(geomPr, xf.w, xf.h).apply { offset(xf.x, xf.y) }
            // المجموعة المعكوسة تعكس أشكالها لا كلامها
            val back = gmap.get()?.mirrored == true
            if (back) { ctx.canvas.save(); ctx.canvas.scale(-1f, 1f, box.centerX(), box.centerY()) }
            drawText(ctx, tb, box, sp, inh, style)
            if (back) ctx.canvas.restore()
        }
        c.restore()
    }

    private fun rotate(c: Canvas, xf: Xf) {
        if (xf.rot != 0f) c.rotate(xf.rot, xf.x + xf.w / 2f, xf.y + xf.h / 2f)
    }

    private fun isLineOnly(pr: Element?): Boolean {
        val p = pr?.kid("prstGeom")?.attr("prst") ?: return false
        return p == "line" || p.contains("Connector") || isOpenPreset(p)
    }

    private fun arrowHeads(ctx: Ctx, s: Stroke, pr: Element?, xf: Xf) {
        if (!isLineOnly(pr)) return
        val sx = if (xf.flipH) xf.x + xf.w else xf.x
        val sy = if (xf.flipV) xf.y + xf.h else xf.y
        val ex = if (xf.flipH) xf.x else xf.x + xf.w
        val ey = if (xf.flipV) xf.y else xf.y + xf.h
        fun head(tx: Float, ty: Float, fx: Float, fy: Float) {
            val a = kotlin.math.atan2(ty - fy, tx - fx)
            val l = max(s.width * 4f, 5f)
            val p = Path().apply {
                moveTo(tx, ty)
                lineTo(tx - l * cos(a - 0.45f), ty - l * sin(a - 0.45f))
                lineTo(tx - l * cos(a + 0.45f), ty - l * sin(a + 0.45f))
                close()
            }
            ctx.canvas.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.color })
        }
        if (s.tailEnd != null && s.tailEnd != "none") head(ex, ey, sx, sy)
        if (s.headEnd != null && s.headEnd != "none") head(sx, sy, ex, ey)
    }

    private fun drawPic(ctx: Ctx, pic: Element) {
        val spPr = pic.kid("spPr")
        val inh = inheritedFor(ctx, pic)
        val xf = xfrmOf(spPr) ?: inh.firstNotNullOfOrNull { xfrmOf(it.kid("spPr")) } ?: return
        val bf = pic.kid("blipFill") ?: return
        val bmp = blipBitmap(ctx, bf)
        val c = ctx.canvas
        c.save()
        rotate(c, xf)
        val bounds = RectF(xf.x, xf.y, xf.x + xf.w, xf.y + xf.h)
        val path = geometry(spPr, xf.w, xf.h)?.also { it.offset(xf.x, xf.y) }
        if (bmp != null) {
            c.save()
            if (path != null) c.clipPath(path)
            if (xf.flipH || xf.flipV) c.scale(if (xf.flipH) -1f else 1f, if (xf.flipV) -1f else 1f, bounds.centerX(), bounds.centerY())
            drawBitmap(c, bmp, srcRect(bf), bounds)
            c.restore()
        }
        if (path != null) shapeLine(ctx, spPr, pic.kid("style"), null)?.let { strokePath(ctx, it, path) }
        c.restore()
    }

    private fun drawGroup(ctx: Ctx, grp: Element, templateLayer: Boolean) {
        val x = grp.kid("grpSpPr")?.kid("xfrm")
        val c = ctx.canvas
        val parent = gmap.get()
        c.save()
        try {
            val g = x?.let { xf(it) }
            if (x != null && g != null) {
                val chOff = x.kid("chOff"); val chExt = x.kid("chExt")
                val cx = (chOff?.num("x") ?: 0f) / EMU; val cy = (chOff?.num("y") ?: 0f) / EMU
                val cw = (chExt?.num("cx") ?: 0f) / EMU; val chh = (chExt?.num("cy") ?: 0f) / EMU
                if (g.rot != 0f) c.rotate(g.rot, g.x + g.w / 2f, g.y + g.h / 2f)
                if (g.flipH || g.flipV) c.scale(if (g.flipH) -1f else 1f, if (g.flipV) -1f else 1f, g.x + g.w / 2f, g.y + g.h / 2f)
                val sx = if (cw > 0f) g.w / cw else 1f
                val sy = if (chh > 0f) g.h / chh else 1f
                gmap.set(GMap(sx, sy, g.x - cx * sx, g.y - cy * sy, (g.flipH != g.flipV) != (parent?.mirrored == true)))
            }
            drawTree(ctx, grp, templateLayer)
        } finally {
            gmap.set(parent)
            c.restore()
        }
    }

    // ------------------------------------------------------------------ المخططات البيانية

    private class Series(val name: String, val cats: List<String>, val vals: List<Double?>, val xs: List<Double?>, val color: Int, val ser: Element)

    private fun cache(e: Element?): List<String?> {
        val c = e?.let { it.kid("strRef")?.kid("strCache") ?: it.kid("numRef")?.kid("numCache") ?: it.kid("strLit") ?: it.kid("numLit")
            ?: it.kid("multiLvlStrRef")?.kid("multiLvlStrCache")?.kidsNamed("lvl")?.firstOrNull() } ?: return emptyList()
        val n = c.kid("ptCount")?.num("val")?.toInt() ?: 0
        val pts = c.kidsNamed("pt")
        val size = max(n, (pts.maxOfOrNull { it.num("idx")?.toInt() ?: 0 } ?: -1) + 1)
        val out = arrayOfNulls<String>(size)
        pts.forEach { p -> val i = p.num("idx")?.toInt() ?: return@forEach; if (i in out.indices) out[i] = p.kid("v")?.textContent }
        return out.toList()
    }

    private fun chartText(e: Element?): String? {
        val rich = e?.kid("tx")?.kid("rich") ?: return null
        return rich.kidsNamed("p").joinToString("\n") { p -> p.kidsNamed("r").joinToString("") { it.kid("t")?.textContent ?: "" } }
    }

    private fun spColor(ctx: Ctx, spPr: Element?): Int? {
        val f = spPr?.kids()?.firstOrNull { it.ln() in setOf("solidFill", "gradFill", "noFill", "pattFill") } ?: return null
        return when (f.ln()) {
            "solidFill" -> color(ctx, f)
            "gradFill" -> (fillFrom(ctx, f, null) as? Fill.Grad)?.stops?.firstOrNull()?.second
            "pattFill" -> color(ctx, f.kid("fgClr"))
            else -> Color.TRANSPARENT
        }
    }

    private fun accentFor(ctx: Ctx, i: Int): Int {
        val base = schemeColor(ctx, "accent${i % 6 + 1}") ?: 0xFF4472C4.toInt()
        val round = i / 6
        return if (round == 0) base else modHsl(base) { it[2] = (it[2] * (1f - 0.25f * round)).coerceIn(0f, 1f) }
    }

    private fun fmtNum(v: Double, pct: Boolean = false): String {
        if (pct) return "${(v * 100).roundToInt()}%"
        val a = abs(v)
        return when {
            a >= 1e6 && a % 1e5 == 0.0 -> "${(v / 1e6).let { if (it % 1.0 == 0.0) it.toLong().toString() else "%.1f".format(Locale.US, it) }}M"
            v % 1.0 == 0.0 -> v.toLong().toString()
            a >= 10 -> "%.1f".format(Locale.US, v).trimEnd('0').trimEnd('.')
            else -> "%.2f".format(Locale.US, v).trimEnd('0').trimEnd('.')
        }
    }

    /** خطوة محاور "جميلة" (1، 2، 5 × 10^n). */
    private fun niceStep(range: Double, target: Int = 6): Double {
        if (range <= 0) return 1.0
        val raw = range / target
        val p = Math.pow(10.0, Math.floor(Math.log10(raw)))
        val m = raw / p
        return p * when { m <= 1 -> 1.0; m <= 2 -> 2.0; m <= 2.5 -> 2.5; m <= 5 -> 5.0; else -> 10.0 }
    }

    private fun drawChart(ctx: Ctx, root: Element, box: RectF): Boolean {
        val chart = root.kid("chart") ?: return false
        val plot = chart.kid("plotArea") ?: return false
        val kinds = setOf("barChart", "bar3DChart", "lineChart", "line3DChart", "areaChart", "area3DChart", "pieChart", "pie3DChart",
            "doughnutChart", "scatterChart", "radarChart", "ofPieChart")
        val groups = plot.kids().filter { it.ln() in kinds }
        if (groups.isEmpty()) return false
        val c = ctx.canvas
        val baseSz = (root.kid("txPr")?.kidsNamed("p")?.firstOrNull()?.kid("pPr")?.kid("defRPr")?.num("sz") ?: 1000f) / 100f
        val textCol = schemeColor(ctx, "tx1")?.let { Color.argb(200, Color.red(it), Color.green(it), Color.blue(it)) } ?: 0xFF595959.toInt()
        val tf = typeface(ctx, "+mn-lt", false, false)
        fun paint(sz: Float, col: Int = textCol, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = sz; color = col; typeface = if (bold) Typeface.create(tf.tf, Typeface.BOLD) else tf.tf; textScaleX = tf.scaleX
        }
        // خلفية المخطط
        spColor(ctx, root.kid("spPr"))?.takeIf { Color.alpha(it) > 0 }?.let { c.drawRect(box, Paint().apply { color = it }) }

        // السلاسل
        var sIdx = 0
        val all = ArrayList<Pair<Element, List<Series>>>()
        for (g in groups) {
            val vary = g.kid("varyColors")?.attr("val") == "1"
            val list = g.kidsNamed("ser").map { ser ->
                val i = ser.kid("idx")?.num("val")?.toInt() ?: sIdx
                sIdx++
                val name = cache(ser.kid("tx")).firstOrNull() ?: ser.kid("tx")?.kid("v")?.textContent ?: "Series ${i + 1}"
                val catsRaw = cache(ser.kid("cat") ?: ser.kid("xVal"))
                val vals = cache(ser.kid("val") ?: ser.kid("yVal")).map { it?.toDoubleOrNull() }
                val xs = cache(ser.kid("xVal")).map { it?.toDoubleOrNull() }
                val col = spColor(ctx, ser.kid("spPr")) ?: if (g.ln().startsWith("line") || g.ln() == "scatterChart")
                    ser.kid("spPr")?.kid("ln")?.kid("solidFill")?.let { color(ctx, it) } ?: accentFor(ctx, i) else accentFor(ctx, i)
                Series(name, catsRaw.mapIndexed { k, s -> s ?: "${k + 1}" }, vals, xs, col, ser)
            }
            all.add(g to list)
        }
        val series = all.flatMap { it.second }
        if (series.isEmpty()) return false

        // العنوان
        var top = box.top + box.height() * 0.03f
        val titleEl = chart.kid("title")
        val deleted = chart.kid("autoTitleDeleted")?.attr("val") == "1"
        val firstKind0 = groups[0].ln()
        val pieLike = firstKind0.startsWith("pie") || firstKind0.startsWith("doughnut")
        // عنوان تلقائي باسم السلسلة: عند وجود عنصر العنوان، أو للدوائر ذات السلسلة الواحدة
        val title = chartText(titleEl) ?: if (series.size == 1 && !deleted && (titleEl != null || pieLike)) series[0].name else null
        if (title != null) {
            val tsz = (titleEl?.kid("tx")?.kid("rich")?.kidsNamed("p")?.firstOrNull()?.kid("pPr")?.kid("defRPr")?.num("sz")?.div(100f)) ?: (baseSz * 1.4f)
            val tp = paint(tsz, textCol, bold = true).apply { textAlign = Paint.Align.CENTER }
            title.split("\n").forEach { line -> top += tsz; c.drawText(line, box.centerX(), top, tp) }
            top += tsz * 0.5f
        }
        val firstKind = groups[0].ln()
        val isPie = firstKind.startsWith("pie") || firstKind.startsWith("doughnut") || firstKind == "ofPieChart"

        // وسيلة الإيضاح
        val legend = chart.kid("legend")
        val legendPos = legend?.kid("legendPos")?.attr("val") ?: "r"
        var plotRect = RectF(box.left + box.width() * 0.03f, top, box.right - box.width() * 0.03f, box.bottom - box.height() * 0.03f)
        val lp = paint(baseSz)
        val entries: List<Pair<String, Int>> = if (isPie) {
            val s = series[0]
            s.cats.indices.map { k -> s.cats[k] to pointColor(ctx, s, k, true) }
        } else series.map { it.name to it.color }
        if (legend != null && entries.isNotEmpty()) {
            val sw = baseSz * 0.8f
            if (legendPos == "r" || legendPos == "l") {
                val lw = (entries.maxOf { lp.measureText(it.first) } + sw * 2.2f).coerceAtMost(box.width() * 0.4f)
                val lh = entries.size * baseSz * 1.5f
                var ly = plotRect.centerY() - lh / 2f
                val lx = if (legendPos == "r") plotRect.right - lw else plotRect.left
                entries.forEach { (n, col) ->
                    c.drawRect(lx, ly + baseSz * 0.35f, lx + sw, ly + baseSz * 0.35f + sw, Paint().apply { color = col })
                    c.drawText(n, lx + sw * 1.6f, ly + baseSz * 1.1f, lp)
                    ly += baseSz * 1.5f
                }
                plotRect = if (legendPos == "r") RectF(plotRect.left, plotRect.top, plotRect.right - lw - sw, plotRect.bottom)
                else RectF(plotRect.left + lw + sw, plotRect.top, plotRect.right, plotRect.bottom)
            } else {
                val widths = entries.map { lp.measureText(it.first) + sw * 2.6f }
                var lx = plotRect.centerX() - widths.sum().coerceAtMost(plotRect.width()) / 2f
                val ly = if (legendPos == "t") plotRect.top else plotRect.bottom - baseSz * 1.4f
                entries.forEachIndexed { k, (n, col) ->
                    c.drawRect(lx, ly + baseSz * 0.35f, lx + sw, ly + baseSz * 0.35f + sw, Paint().apply { color = col })
                    c.drawText(n, lx + sw * 1.6f, ly + baseSz * 1.1f, lp)
                    lx += widths[k]
                }
                plotRect = if (legendPos == "t") RectF(plotRect.left, plotRect.top + baseSz * 1.8f, plotRect.right, plotRect.bottom)
                else RectF(plotRect.left, plotRect.top, plotRect.right, plotRect.bottom - baseSz * 1.8f)
            }
        }

        if (isPie) { drawPie(ctx, groups[0], series[0], plotRect, baseSz, lp); return true }

        // المحاور
        val valAx = plot.kidsNamed("valAx").firstOrNull()
        val horizontal = groups.any { it.ln().startsWith("bar") && it.kid("barDir")?.attr("val") == "bar" }
        val grouping = groups[0].kid("grouping")?.attr("val") ?: "clustered"
        val stacked = grouping == "stacked" || grouping == "percentStacked"
        val percent = grouping == "percentStacked"
        val scatter = firstKind == "scatterChart"
        val nCat = series.maxOf { max(it.vals.size, it.cats.size) }.coerceAtLeast(1)
        val cats = series.maxByOrNull { it.cats.size }?.cats ?: emptyList()

        var vMin: Double; var vMax: Double
        if (stacked) {
            val pos = (0 until nCat).map { k -> series.sumOf { (it.vals.getOrNull(k) ?: 0.0).coerceAtLeast(0.0) } }
            val neg = (0 until nCat).map { k -> series.sumOf { (it.vals.getOrNull(k) ?: 0.0).coerceAtMost(0.0) } }
            vMax = if (percent) 1.0 else pos.maxOrNull() ?: 1.0
            vMin = if (percent) (if (neg.any { it < 0 }) -1.0 else 0.0) else neg.minOrNull() ?: 0.0
        } else {
            val v = series.flatMap { it.vals.filterNotNull() }
            vMax = v.maxOrNull() ?: 1.0; vMin = v.minOrNull() ?: 0.0
            if (vMin > 0) vMin = 0.0
            if (vMax < 0) vMax = 0.0
        }
        valAx?.kid("scaling")?.kid("max")?.num("val")?.let { vMax = it.toDouble() }
        valAx?.kid("scaling")?.kid("min")?.num("val")?.let { vMin = it.toDouble() }
        if (vMax == vMin) vMax = vMin + 1
        val step = valAx?.kid("majorUnit")?.num("val")?.toDouble() ?: niceStep(vMax - vMin)
        val lo = Math.floor(vMin / step) * step
        val hi = Math.ceil(vMax / step - 1e-9) * step
        val ticks = generateSequence(lo) { it + step }.takeWhile { it <= hi + step * 1e-6 }.toList()
        val tickLabels = ticks.map { fmtNum(it, percent) }
        val axisP = paint(baseSz)
        val showVal = valAx?.kid("delete")?.attr("val") != "1"
        val catAx = plot.kidsNamed("catAx").firstOrNull() ?: plot.kidsNamed("valAx").getOrNull(1)
        val showCat = catAx?.kid("delete")?.attr("val") != "1"

        // مساحة التسميات
        val labelW = if (horizontal) (if (showCat) cats.maxOfOrNull { axisP.measureText(it) } ?: 0f else 0f) else (if (showVal) tickLabels.maxOf { axisP.measureText(it) } else 0f)
        val pr = RectF(plotRect.left + labelW + baseSz * 0.6f, plotRect.top + baseSz * 0.5f, plotRect.right - baseSz * 0.5f, plotRect.bottom - baseSz * 1.6f)
        if (pr.width() <= 4f || pr.height() <= 4f) return false
        spColor(ctx, plot.kid("spPr"))?.takeIf { Color.alpha(it) > 0 }?.let { c.drawRect(pr, Paint().apply { color = it }) }
        val gridP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD9D9D9.toInt(); strokeWidth = 0.75f }
        val axisLineP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFBFBFBF.toInt(); strokeWidth = 0.75f }
        val grid = valAx?.kid("majorGridlines") != null
        fun vPos(v: Double): Float = if (horizontal) pr.left + ((v - lo) / (hi - lo) * pr.width()).toFloat()
            else pr.bottom - ((v - lo) / (hi - lo) * pr.height()).toFloat()
        ticks.forEachIndexed { k, t ->
            val p = vPos(t)
            if (horizontal) {
                if (grid) c.drawLine(p, pr.top, p, pr.bottom, gridP)
                if (showVal) c.drawText(tickLabels[k], p, pr.bottom + baseSz * 1.3f, axisP.apply { textAlign = Paint.Align.CENTER })
            } else {
                if (grid) c.drawLine(pr.left, p, pr.right, p, gridP)
                if (showVal) c.drawText(tickLabels[k], pr.left - baseSz * 0.4f, p + baseSz * 0.35f, axisP.apply { textAlign = Paint.Align.RIGHT })
            }
        }
        // محور الفئات
        val zero = vPos(0.0.coerceIn(lo, hi))
        if (horizontal) c.drawLine(zero, pr.top, zero, pr.bottom, axisLineP) else c.drawLine(pr.left, zero, pr.right, zero, axisLineP)

        // سلاسل كل مجموعة
        val catW = (if (horizontal) pr.height() else pr.width()) / nCat
        fun catPos(k: Int): Float = if (horizontal) pr.bottom - catW * (k + 0.5f) else pr.left + catW * (k + 0.5f)
        if (scatter) {
            val xsAll = series.flatMap { it.xs.filterNotNull() }
            val xLo = xsAll.minOrNull() ?: 0.0; val xHi = (xsAll.maxOrNull() ?: 1.0).let { if (it == xLo) xLo + 1 else it }
            val xStep = niceStep(xHi - minOf(0.0, xLo))
            val x0 = Math.floor(minOf(0.0, xLo) / xStep) * xStep; val x1 = Math.ceil(xHi / xStep) * xStep
            fun xPos(x: Double) = pr.left + ((x - x0) / (x1 - x0) * pr.width()).toFloat()
            generateSequence(x0) { it + xStep }.takeWhile { it <= x1 + xStep * 1e-6 }.forEach { t ->
                c.drawText(fmtNum(t), xPos(t), pr.bottom + baseSz * 1.3f, axisP.apply { textAlign = Paint.Align.CENTER })
            }
            val scStyle = groups[0].kid("scatterStyle")?.attr("val") ?: "marker"
            series.forEach { s ->
                val pts = s.vals.indices.mapNotNull { k -> val y = s.vals[k] ?: return@mapNotNull null; val x = s.xs.getOrNull(k) ?: (k + 1).toDouble(); xPos(x) to vPos(y) }
                val noLine = s.ser.kid("spPr")?.kid("ln")?.kid("noFill") != null || scStyle == "marker"
                if (!noLine && pts.size > 1) c.drawPath(Path().apply { moveTo(pts[0].first, pts[0].second); pts.drop(1).forEach { lineTo(it.first, it.second) } },
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.color; style = Paint.Style.STROKE; strokeWidth = 2f })
                pts.forEach { c.drawCircle(it.first, it.second, 2.5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.color }) }
            }
            return true
        }
        if (showCat) {
            val maxW = catW * 0.95f
            cats.take(nCat).forEachIndexed { k, label ->
                val sz = if (!horizontal && axisP.measureText(label) > maxW) baseSz * max(0.55f, maxW / axisP.measureText(label)) else baseSz
                val p = paint(sz)
                if (horizontal) c.drawText(label, pr.left - baseSz * 0.4f, catPos(k) + baseSz * 0.35f, p.apply { textAlign = Paint.Align.RIGHT })
                else c.drawText(label, catPos(k), pr.bottom + baseSz * 1.3f, p.apply { textAlign = Paint.Align.CENTER })
            }
        }
        for ((g, list) in all) {
            val kind = g.ln()
            if (kind.startsWith("bar")) {
                val gap = (g.kid("gapWidth")?.num("val") ?: 150f) / 100f
                val overlap = (g.kid("overlap")?.num("val") ?: (if (stacked) 100f else 0f)) / 100f
                val n = list.size
                val barW = catW / (gap + if (stacked) 1f else n - (n - 1) * overlap)
                val posAcc = DoubleArray(nCat); val negAcc = DoubleArray(nCat)
                list.forEachIndexed { si, s ->
                    for (k in 0 until nCat) {
                        var v = s.vals.getOrNull(k) ?: continue
                        if (percent) { val tot = list.sumOf { abs(it.vals.getOrNull(k) ?: 0.0) }; v = if (tot == 0.0) 0.0 else v / tot }
                        val base: Double
                        if (stacked) { if (v >= 0) { base = posAcc[k]; posAcc[k] += v } else { base = negAcc[k]; negAcc[k] += v } } else base = 0.0
                        val off = catW * (gap / (gap + if (stacked) 1f else n - (n - 1) * overlap)) / 2f +
                            (if (stacked) 0f else si * barW * (1f - overlap))
                        val a = vPos(base); val b = vPos(base + v)
                        val r = if (horizontal) {
                            val yBottom = catPos(k) + catW / 2f - off
                            RectF(min(a, b), yBottom - barW, max(a, b), yBottom)
                        } else {
                            val x = catPos(k) - catW / 2f + off
                            RectF(x, min(a, b), x + barW, max(a, b))
                        }
                        c.drawRect(r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pointColor(ctx, s, k, g.kid("varyColors")?.attr("val") == "1" && n == 1) })
                        dataLabel(ctx, g, s, v, percent, r, horizontal, baseSz)
                    }
                }
            } else if (kind.startsWith("line") || kind.startsWith("area")) {
                val acc = DoubleArray(nCat)
                val area = kind.startsWith("area")
                list.forEach { s ->
                    val pts = ArrayList<Pair<Float, Float>>()
                    val basePts = ArrayList<Pair<Float, Float>>()
                    for (k in 0 until nCat) {
                        var v = s.vals.getOrNull(k) ?: continue
                        if (percent) { val tot = list.sumOf { abs(it.vals.getOrNull(k) ?: 0.0) }; v = if (tot == 0.0) 0.0 else v / tot }
                        val b = if (stacked) acc[k] else 0.0
                        if (stacked) acc[k] += v
                        pts.add(catPos(k) to vPos(b + v)); basePts.add(catPos(k) to vPos(b))
                    }
                    if (pts.isEmpty()) return@forEach
                    val path = Path().apply { moveTo(pts[0].first, pts[0].second); pts.drop(1).forEach { lineTo(it.first, it.second) } }
                    if (area) {
                        basePts.reversed().forEach { path.lineTo(it.first, it.second) }
                        path.close()
                        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.color })
                    } else {
                        val w = (s.ser.kid("spPr")?.kid("ln")?.num("w") ?: 28575f) / EMU
                        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.color; style = Paint.Style.STROKE; strokeWidth = w; strokeJoin = Paint.Join.ROUND })
                        val marker = s.ser.kid("marker")?.kid("symbol")?.attr("val") ?: (if (g.kid("marker")?.attr("val") == "0") "none" else "circle")
                        if (marker != "none") pts.forEach { c.drawCircle(it.first, it.second, w * 1.4f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.color }) }
                    }
                }
            }
        }
        return true
    }

    private fun pointColor(ctx: Ctx, s: Series, k: Int, vary: Boolean): Int {
        s.ser.kidsNamed("dPt").firstOrNull { it.kid("idx")?.num("val")?.toInt() == k }?.let { dpt -> spColor(ctx, dpt.kid("spPr"))?.let { return it } }
        return if (vary) accentFor(ctx, k) else s.color
    }

    private fun dataLabel(ctx: Ctx, g: Element, s: Series, v: Double, pct: Boolean, r: RectF, horizontal: Boolean, sz: Float) {
        val dl = s.ser.kid("dLbls") ?: g.kid("dLbls") ?: return
        if (dl.kid("showVal")?.attr("val") != "1") return
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sz; color = 0xFF404040.toInt(); textAlign = Paint.Align.CENTER }
        val t = fmtNum(v, pct)
        if (horizontal) ctx.canvas.drawText(t, r.right + p.measureText(t) / 2f + sz * 0.3f, r.centerY() + sz * 0.35f, p)
        else ctx.canvas.drawText(t, r.centerX(), r.top - sz * 0.3f, p)
    }

    private fun drawPie(ctx: Ctx, g: Element, s: Series, area: RectF, sz: Float, lp: Paint) {
        val c = ctx.canvas
        val vals = s.vals.map { abs(it ?: 0.0) }
        val total = vals.sum().takeIf { it > 0 } ?: return
        val d = min(area.width(), area.height()) * 0.9f
        val oval = RectF(area.centerX() - d / 2, area.centerY() - d / 2, area.centerX() + d / 2, area.centerY() + d / 2)
        var ang = -90f + (g.kid("firstSliceAng")?.num("val") ?: 0f)
        val hole = if (g.ln() == "doughnutChart") (g.kid("holeSize")?.num("val") ?: 50f) / 100f else 0f
        val showPct = (s.ser.kid("dLbls") ?: g.kid("dLbls"))?.kid("showPercent")?.attr("val") == "1"
        val showVal = (s.ser.kid("dLbls") ?: g.kid("dLbls"))?.kid("showVal")?.attr("val") == "1"
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 1f }
        vals.forEachIndexed { k, v ->
            val sweep = (v / total * 360.0).toFloat()
            val col = pointColor(ctx, s, k, true)
            if (hole > 0f) {
                val ring = d / 2 * (1 - hole)
                val o2 = RectF(oval).apply { inset(ring / 2, ring / 2) }
                c.drawArc(o2, ang, sweep, false, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col; style = Paint.Style.STROKE; strokeWidth = ring })
            } else {
                c.drawArc(oval, ang, sweep, true, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col })
                c.drawArc(oval, ang, sweep, true, border)
            }
            if ((showPct || showVal) && sweep > 8f) {
                val mid = Math.toRadians((ang + sweep / 2).toDouble())
                val rr = d / 2 * (if (hole > 0) (1 + hole) / 2 else 0.65f)
                val tx = oval.centerX() + (cos(mid) * rr).toFloat(); val ty = oval.centerY() + (sin(mid) * rr).toFloat()
                val label = if (showPct) "${(v / total * 100).roundToInt()}%" else fmtNum(v)
                c.drawText(label, tx, ty + sz * 0.35f, Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sz; color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD })
            }
            ang += sweep
        }
    }

    // ------------------------------------------------------------------ الإطارات: جداول وSmartArt

    private fun drawGraphicFrame(ctx: Ctx, gf: Element) {
        val x = gf.kid("xfrm")?.let { xf(it) } ?: return
        val fx = x.x; val fy = x.y; val fw = x.w; val fh = x.h
        val data = gf.kid("graphic")?.kid("graphicData") ?: return
        data.kid("tbl")?.let { drawTable(ctx, it, fx, fy, fw); return }
        // SmartArt: رسمة جاهزة يحفظها باوربوينت بجانب البيانات
        data.kid("relIds")?.let { ids ->
            val dm = ids.rid("dm")?.let { ctx.owner.rels[it]?.target } ?: return
            val dmRoot = part(ctx.deck, dm)?.root ?: return
            val ext2 = dmRoot.kid("extLst")?.kids()?.flatMap { it.kids() }?.firstOrNull { it.ln() == "dataModelExt" }
            val drawingPath = ext2?.attr("relId")?.let { ctx.owner.rels[it]?.target }
                ?: ctx.owner.rels.values.firstOrNull { it.type.endsWith("/diagramDrawing") }?.target
                ?: return
            val drawing = part(ctx.deck, drawingPath) ?: return
            val tree = drawing.root.kid("spTree") ?: return
            val parent = gmap.get()
            gmap.set(GMap(parent?.sx ?: 1f, parent?.sy ?: 1f, fx, fy, parent?.mirrored == true))
            try {
                drawTree(ctx.on(drawing), tree, templateLayer = false)
            } finally {
                gmap.set(parent)
            }
            return
        }
        // كائن OLE مضمّن (مثلاً شريحة أو ملف Excel): نرسم صورة المعاينة المحفوظة معه
        val ole = data.getElementsByTagNameNS("*", "oleObj").let { if (it.length > 0) it.item(it.length - 1) as Element else null }
        if (ole != null) {
            val bmp = ole.kid("pic")?.kid("blipFill")?.let { blipBitmap(ctx, it) } ?: oleVmlPreview(ctx, ole)
            if (bmp != null) drawBitmap(ctx.canvas, bmp, null, RectF(fx, fy, fx + fw, fy + fh))
            return
        }
        // المخططات البيانية: نرسمها من القيم المخزّنة داخل الملف
        if (data.attr("uri")?.contains("chart") == true) {
            val path = data.kid("chart")?.rid("id")?.let { ctx.owner.rels[it]?.target }
            val chart = path?.let { part(ctx.deck, it) }
            val ok = chart != null && runCatching { drawChart(ctx.on(chart), chart.root, RectF(fx, fy, fx + fw, fy + fh)) }.getOrDefault(false)
            if (!ok) ctx.canvas.drawRect(fx, fy, fx + fw, fy + fh, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; color = 0x33000000; strokeWidth = 0.75f
            })
        }
    }

    /** الصيغة القديمة: معاينة الكائن في ملف VML حسب spid. */
    private fun oleVmlPreview(ctx: Ctx, ole: Element): Bitmap? {
        val spid = ole.attr("spid") ?: return null
        val vml = ctx.owner.rels.values.firstOrNull { it.type.endsWith("/vmlDrawing") }?.target ?: return null
        val text = ctx.deck.zip.getEntry(vml)?.let { e -> ctx.deck.zip.getInputStream(e).use { it.readBytes().toString(Charsets.UTF_8) } } ?: return null
        val start = text.indexOf("id=\"$spid\"").takeIf { it >= 0 } ?: return null
        val end = text.indexOf("</v:shape>", start).takeIf { it >= 0 } ?: text.length
        val relId = Regex("o:relid=\"([^\"]+)\"").find(text.substring(start, end))?.groupValues?.get(1) ?: return null
        val target = readRels(ctx.deck.zip, vml)[relId]?.target ?: return null
        return image(ctx.deck, target)
    }

    /** خصائص جزء من نمط الجدول (wholeTbl، firstRow، band1H …) بعد دمج الأجزاء المنطبقة. */
    private val A_NS = "http://schemas.openxmlformats.org/drawingml/2006/main"

    private class CellStyle {
        var fill: Fill? = null
        var bold = false
        var italic = false
        var color: Int? = null
        val borders = HashMap<String, Element?>()   // left/right/top/bottom → ln (أو null = بلا حد)
    }

    private fun drawTable(ctx: Ctx, tbl: Element, x0: Float, y0: Float, w0: Float) {
        val cols = tbl.kid("tblGrid")?.kidsNamed("gridCol")?.map { (it.num("w") ?: 0f) / EMU } ?: return
        val tblPr = tbl.kid("tblPr")
        fun flag(n: String) = tblPr?.attr(n).let { it == "1" || it == "true" }
        val styleId = tblPr?.kid("tableStyleId")?.textContent?.trim()
        val tStyle = ctx.deck.tableStyles?.kidsNamed("tblStyle")?.firstOrNull { it.attr("styleId") == styleId }
        // بلا نمط محفوظ: نقرّب النمط الافتراضي (Medium Style 2 - Accent 1) إن طُلب
        val fallback = tStyle == null && (styleId == null && (flag("firstRow") || flag("bandRow")) || styleId == "{5C22544A-7EE6-4342-B048-85BDC9FD1C3A}")
        val accent = schemeColor(ctx, "accent1") ?: 0xFF4472C4.toInt()
        val band = modHsl(accent) { it[2] = it[2] + (1f - it[2]) * 0.8f }
        val band2 = modHsl(accent) { it[2] = it[2] + (1f - it[2]) * 0.9f }
        val rows = tbl.kidsNamed("tr")
        val nCols = cols.size
        val white = tbl.ownerDocument.createElementNS(A_NS, "a:ln").also { ln ->
            ln.setAttribute("w", "12700")
            ln.appendChild(tbl.ownerDocument.createElementNS(A_NS, "a:solidFill").also { sf ->
                sf.appendChild(tbl.ownerDocument.createElementNS(A_NS, "a:srgbClr").also { it.setAttribute("val", "FFFFFF") })
            })
        }

        fun styleFor(ri: Int, ci: Int, span: Int): CellStyle {
            val cs = CellStyle()
            val firstRow = flag("firstRow") && ri == 0
            val lastRow = flag("lastRow") && ri == rows.size - 1
            val dataRow = ri - (if (flag("firstRow")) 1 else 0)
            if (fallback) {
                cs.fill = Fill.Solid(if (firstRow) accent else if (flag("bandRow") && dataRow % 2 == 1) band2 else band)
                listOf("left", "right", "top", "bottom").forEach { cs.borders[it] = white }
                if (firstRow) { cs.bold = true; cs.color = Color.WHITE }
                return cs
            }
            val st = tStyle ?: return cs
            val parts = ArrayList<Pair<Element, Int>>()   // جزء + نوعه (لمعرفة الحدود الداخلية)
            st.kid("wholeTbl")?.let { parts.add(it to 0) }
            if (flag("bandRow") && !firstRow && !lastRow) st.kid(if (dataRow % 2 == 0) "band1H" else "band2H")?.let { parts.add(it to 1) }
            if (flag("bandCol")) {
                val dc = ci - (if (flag("firstCol")) 1 else 0)
                st.kid(if (dc % 2 == 0) "band1V" else "band2V")?.let { parts.add(it to 1) }
            }
            if (flag("firstCol") && ci == 0) st.kid("firstCol")?.let { parts.add(it to 2) }
            if (flag("lastCol") && ci + span >= nCols) st.kid("lastCol")?.let { parts.add(it to 2) }
            if (lastRow) st.kid("lastRow")?.let { parts.add(it to 2) }
            if (firstRow) st.kid("firstRow")?.let { parts.add(it to 2) }
            for ((part, _) in parts) {
                val tc = part.kid("tcStyle")
                tc?.kid("fill")?.kids()?.firstOrNull()?.let { f ->
                    cs.fill = if (f.ln() == "noFill") null else fillFrom(ctx, f, null)
                }
                tc?.kid("fillRef")?.let { ref ->
                    val idx = ref.num("idx")?.toInt() ?: 0
                    val th = if (idx > 0) ctx.fmt?.kid("fillStyleLst")?.kids()?.getOrNull(idx - 1) else null
                    val col = color(ctx, ref)
                    cs.fill = if (th == null || th.ln() == "noFill") null else if (col != null) Fill.Solid(col) else fillFrom(ctx, th, null)
                }
                tc?.kid("tcBdr")?.let { bdr ->
                    fun ln(e: Element?): Element? = e?.kid("ln") ?: e?.kid("lnRef")?.let { ref ->
                        val i = ref.num("idx")?.toInt() ?: 0
                        ctx.fmt?.kid("lnStyleLst")?.kids()?.getOrNull(i - 1)
                    }
                    fun put(side: String, outer: Boolean, innerName: String) {
                        val e = if (outer) bdr.kid(side) else bdr.kid(innerName)
                        if (e != null) cs.borders[side] = ln(e)
                    }
                    put("left", ci == 0, "insideV")
                    put("right", ci + span >= nCols, "insideV")
                    put("top", ri == 0, "insideH")
                    put("bottom", ri == rows.size - 1, "insideH")
                }
                part.kid("tcTxStyle")?.let { tx ->
                    tx.attr("b")?.let { cs.bold = it == "on" }
                    tx.attr("i")?.let { cs.italic = it == "on" }
                    (color(ctx, tx) ?: tx.kid("fontRef")?.let { color(ctx, it) })?.let { cs.color = it }
                }
            }
            return cs
        }

        var y = y0
        rows.forEachIndexed { ri, tr ->
            val cells = tr.kidsNamed("tc")
            var rowH = (tr.num("h") ?: 0f) / EMU
            var ci = 0
            val placed = ArrayList<Triple<Element, Float, Float>>()
            val colIdx = ArrayList<Pair<Int, Int>>()
            var x = x0
            cells.forEach { tc ->
                val span = tc.attr("gridSpan")?.toIntOrNull() ?: 1
                val w = (ci until min(cols.size, ci + span)).sumOf { cols[it].toDouble() }.toFloat()
                if (tc.attr("hMerge") != "1" && tc.attr("vMerge") != "1") { placed.add(Triple(tc, x, w)); colIdx.add(ci to span) }
                x += w
                ci += span
            }
            placed.forEach { (tc, _, w) ->
                tc.kid("txBody")?.let { rowH = max(rowH, measureText(ctx, it, w, tableCellInsets(tc))) }
            }
            placed.forEachIndexed { k, (tc, cx, w) ->
                val (cIndex, span) = colIdx[k]
                val cs = styleFor(ri, cIndex, span)
                val rowSpan = tc.attr("rowSpan")?.toIntOrNull() ?: 1
                val h = if (rowSpan > 1) rowH + (1 until rowSpan).sumOf { (rows.getOrNull(ri + it)?.num("h") ?: 0f).toDouble() / EMU }.toFloat() else rowH
                val rect = RectF(cx, y, cx + w, y + h)
                val tcPr = tc.kid("tcPr")
                val own = tcPr?.kids()?.firstOrNull { it.ln() in setOf("solidFill", "gradFill", "noFill", "blipFill") }
                val fill = if (own != null) (if (own.ln() == "noFill") null else fillFrom(ctx, own, null)) else cs.fill
                fill?.let { paintFill(ctx, it, Path().apply { addRect(rect, Path.Direction.CW) }, rect) }
                // الحدود: الخلية أولاً ثم النمط
                mapOf("left" to "lnL", "right" to "lnR", "top" to "lnT", "bottom" to "lnB").forEach { (side, own2) ->
                    val ln = if (tcPr?.kid(own2) != null) tcPr.kid(own2) else cs.borders[side]
                    if (ln == null || ln.kid("noFill") != null) return@forEach
                    val col = ln.kid("solidFill")?.let { color(ctx, it) } ?: return@forEach
                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col; strokeWidth = max((ln.num("w") ?: 12700f) / EMU, 0.25f); style = Paint.Style.STROKE }
                    when (side) {
                        "left" -> ctx.canvas.drawLine(rect.left, rect.top, rect.left, rect.bottom, p)
                        "right" -> ctx.canvas.drawLine(rect.right, rect.top, rect.right, rect.bottom, p)
                        "top" -> ctx.canvas.drawLine(rect.left, rect.top, rect.right, rect.top, p)
                        else -> ctx.canvas.drawLine(rect.left, rect.bottom, rect.right, rect.bottom, p)
                    }
                }
                tc.kid("txBody")?.let { tb ->
                    drawParagraphs(
                        ctx, tb, rect, tableCellInsets(tc), tcPr?.attr("anchor") ?: "t", wrap = true, scale = 1f, spcRed = 0f,
                        levelSources = { lvl -> tableLevelSources(ctx, tb, lvl) },
                        baseColor = cs.color, baseBold = cs.bold, fontRefFace = null
                    )
                }
            }
            y += rowH
        }
    }

    private fun tableCellInsets(tc: Element): RectF {
        val p = tc.kid("tcPr")
        fun v(n: String, d: Float) = (p?.num(n) ?: d) / EMU
        return RectF(v("marL", 91440f), v("marT", 45720f), v("marR", 91440f), v("marB", 45720f))
    }

    private fun tableLevelSources(ctx: Ctx, tb: Element, lvl: Int): List<Element> = listOfNotNull(
        tb.kid("lstStyle")?.kid("lvl${lvl + 1}pPr"),
        ctx.master?.root?.kid("txStyles")?.kid("otherStyle")?.kid("lvl${lvl + 1}pPr"),
        ctx.deck.defaultText?.kid("lvl${lvl + 1}pPr")
    )

    private fun measureText(ctx: Ctx, tb: Element, w: Float, ins: RectF): Float {
        var h = 0f
        buildParagraphs(ctx, tb, w - ins.left - ins.right, true, 1f, 0f, { lvl -> tableLevelSources(ctx, tb, lvl) }, null, false, null)
            .forEach { h += it.before + it.layout.height / T + it.after }
        return h + ins.top + ins.bottom
    }

    // ------------------------------------------------------------------ الهندسة

    /** مستطيل النص داخل الشكل الجاهز (كما في مواصفة presetShapeDefinitions، بتقريب). */
    private fun textRect(pr: Element?, w: Float, h: Float): RectF {
        val pg = pr?.kid("prstGeom") ?: return RectF(0f, 0f, w, h)
        val adj = HashMap<String, Float>()
        pg.kid("avLst")?.kidsNamed("gd")?.forEach { gd ->
            val f = gd.attr("fmla") ?: return@forEach
            if (f.startsWith("val ")) f.removePrefix("val ").trim().toFloatOrNull()?.let { adj[gd.attr("name") ?: ""] = it }
        }
        return presetTextRect(pg.attr("prst") ?: "rect", adj, w, h)
    }

    internal fun presetTextRect(prst: String, adj: Map<String, Float>, w: Float, h: Float): RectF {
        fun a(n: String, d: Float) = (adj[n] ?: d) / 100000f
        val ss = min(w, h)
        return when (prst) {
            "ellipse", "flowChartConnector" -> { val k = 0.14645f; RectF(w * k, h * k, w * (1 - k), h * (1 - k)) }
            "roundRect", "flowChartAlternateProcess" -> { val d = ss * a("adj", 16667f) * 0.29289f; RectF(d, d, w - d, h - d) }
            "diamond", "flowChartDecision" -> RectF(w / 4, h / 4, w * 3 / 4, h * 3 / 4)
            "triangle", "flowChartExtract" -> { val t = w * a("adj", 50000f); RectF(t / 2, h / 2, (t + w) / 2, h) }
            "rtTriangle" -> RectF(w / 12, h * 7 / 12, w * 7 / 12, h * 11 / 12)
            "parallelogram", "flowChartInputOutput", "trapezoid" -> { val o = ss * a("adj", 25000f) * 0.66f; RectF(o, h * 0.1f, w - o, h * 0.9f) }
            "hexagon" -> { val o = ss * a("adj", 25000f) * 0.66f; RectF(o, h * 0.15f, w - o, h * 0.85f) }
            "octagon" -> { val o = ss * a("adj", 29289f) / 2; RectF(o, o, w - o, h - o) }
            "chevron" -> { val o = ss * a("adj", 50000f); val l = min(o, w - o); val r = max(o, w - o); if (r - l < 1f) RectF(w / 2 - 0.5f, 0f, w / 2 + 0.5f, h) else RectF(l, 0f, r, h) }
            "pentagon", "homePlate" -> { val o = ss * a("adj", 50000f); RectF(0f, 0f, w - o / 2, h) }
            "star4" -> RectF(w * 0.33f, h * 0.33f, w * 0.67f, h * 0.67f)
            "star5" -> RectF(w * 0.31f, h * 0.40f, w * 0.69f, h * 0.73f)
            "star6", "star7", "star8" -> RectF(w * 0.25f, h * 0.25f, w * 0.75f, h * 0.75f)
            "rightArrow", "leftArrow" -> { val t = h * (1 - a("adj1", 50000f)) / 2; RectF(0f, t, w, h - t) }
            "upArrow", "downArrow" -> { val t = w * (1 - a("adj1", 50000f)) / 2; RectF(t, 0f, w - t, h) }
            "plus", "mathPlus" -> { val o = ss * a("adj", 25000f); RectF(0f, o, w, h - o) }
            "flowChartTerminator" -> RectF(w * 0.07f, h * 0.15f, w * 0.93f, h * 0.85f)
            "cloud", "cloudCallout" -> RectF(w * 0.15f, h * 0.15f, w * 0.85f, h * 0.85f)
            "heart" -> RectF(w * 0.2f, h * 0.2f, w * 0.8f, h * 0.75f)
            "can" -> { val d = ss * a("adj", 25000f); RectF(0f, d, w, h - d / 2) }
            else -> RectF(0f, 0f, w, h)
        }
    }

    private fun geometry(pr: Element?, w: Float, h: Float): Path? {
        val cust = pr?.kid("custGeom")
        if (cust != null) return customPath(cust, w, h)
        val pg = pr?.kid("prstGeom")
        val prst = pg?.attr("prst") ?: "rect"
        val adj = HashMap<String, Float>()
        pg?.kid("avLst")?.kidsNamed("gd")?.forEach { gd ->
            val f = gd.attr("fmla") ?: return@forEach
            if (f.startsWith("val ")) f.removePrefix("val ").trim().toFloatOrNull()?.let { adj[gd.attr("name") ?: ""] = it }
        }
        return presetPath(prst, adj, w, h)
    }

    /** مسار شكل جاهز باسمه في DrawingML (يستعمله أيضًا محوّل ppt). */
    internal fun presetPath(prst: String, adj: Map<String, Float>, w: Float, h: Float): Path {
        fun a(n: String, d: Float) = (adj[n] ?: d) / 100000f
        val ss = min(w, h)
        val p = Path()
        when (prst) {
            "rect", "flowChartProcess", "textBox" -> p.addRect(0f, 0f, w, h, Path.Direction.CW)
            "roundRect", "flowChartAlternateProcess" -> { val r = ss * a("adj", 16667f); p.addRoundRect(0f, 0f, w, h, r, r, Path.Direction.CW) }
            "ellipse", "flowChartConnector" -> p.addOval(0f, 0f, w, h, Path.Direction.CW)
            "line", "straightConnector1" -> { p.moveTo(0f, 0f); p.lineTo(w, h) }
            "bentConnector2" -> { p.moveTo(0f, 0f); p.lineTo(w, 0f); p.lineTo(w, h) }
            "bentConnector3" -> { val m = w * a("adj1", 50000f); p.moveTo(0f, 0f); p.lineTo(m, 0f); p.lineTo(m, h); p.lineTo(w, h) }
            "curvedConnector3" -> { p.moveTo(0f, 0f); p.cubicTo(w / 2f, 0f, w / 2f, h, w, h) }
            "triangle", "flowChartExtract" -> { val t = w * a("adj", 50000f); p.moveTo(t, 0f); p.lineTo(w, h); p.lineTo(0f, h); p.close() }
            "rtTriangle" -> { p.moveTo(0f, 0f); p.lineTo(w, h); p.lineTo(0f, h); p.close() }
            "diamond", "flowChartDecision" -> { p.moveTo(w / 2, 0f); p.lineTo(w, h / 2); p.lineTo(w / 2, h); p.lineTo(0f, h / 2); p.close() }
            "parallelogram", "flowChartInputOutput" -> { val o = ss * a("adj", 25000f); p.moveTo(o, 0f); p.lineTo(w, 0f); p.lineTo(w - o, h); p.lineTo(0f, h); p.close() }
            "trapezoid" -> { val o = ss * a("adj", 25000f); p.moveTo(o, 0f); p.lineTo(w - o, 0f); p.lineTo(w, h); p.lineTo(0f, h); p.close() }
            "pentagon", "homePlate" -> { val o = ss * a("adj", 50000f); p.moveTo(0f, 0f); p.lineTo(w - o, 0f); p.lineTo(w, h / 2); p.lineTo(w - o, h); p.lineTo(0f, h); p.close() }
            "chevron" -> { val o = ss * a("adj", 50000f); p.moveTo(0f, 0f); p.lineTo(w - o, 0f); p.lineTo(w, h / 2); p.lineTo(w - o, h); p.lineTo(0f, h); p.lineTo(o, h / 2); p.close() }
            "hexagon" -> { val o = ss * a("adj", 25000f); p.moveTo(o, 0f); p.lineTo(w - o, 0f); p.lineTo(w, h / 2); p.lineTo(w - o, h); p.lineTo(o, h); p.lineTo(0f, h / 2); p.close() }
            "octagon" -> { val o = ss * a("adj", 29289f); p.moveTo(o, 0f); p.lineTo(w - o, 0f); p.lineTo(w, o); p.lineTo(w, h - o); p.lineTo(w - o, h); p.lineTo(o, h); p.lineTo(0f, h - o); p.lineTo(0f, o); p.close() }
            "regularPentagon" -> polygon(p, 5, w, h)
            "star5" -> star(p, 5, w, h, 0.38f)
            "star4" -> star(p, 4, w, h, 0.25f)
            "star6" -> star(p, 6, w, h, 0.5f)
            "rightArrow" -> { val sh = h * a("adj1", 50000f); val hd = ss * a("adj2", 50000f); p.moveTo(0f, (h - sh) / 2); p.lineTo(w - hd, (h - sh) / 2); p.lineTo(w - hd, 0f); p.lineTo(w, h / 2); p.lineTo(w - hd, h); p.lineTo(w - hd, (h + sh) / 2); p.lineTo(0f, (h + sh) / 2); p.close() }
            "leftArrow" -> { val sh = h * a("adj1", 50000f); val hd = ss * a("adj2", 50000f); p.moveTo(w, (h - sh) / 2); p.lineTo(hd, (h - sh) / 2); p.lineTo(hd, 0f); p.lineTo(0f, h / 2); p.lineTo(hd, h); p.lineTo(hd, (h + sh) / 2); p.lineTo(w, (h + sh) / 2); p.close() }
            "upArrow" -> { val sh = w * a("adj1", 50000f); val hd = ss * a("adj2", 50000f); p.moveTo((w - sh) / 2, h); p.lineTo((w - sh) / 2, hd); p.lineTo(0f, hd); p.lineTo(w / 2, 0f); p.lineTo(w, hd); p.lineTo((w + sh) / 2, hd); p.lineTo((w + sh) / 2, h); p.close() }
            "downArrow" -> { val sh = w * a("adj1", 50000f); val hd = ss * a("adj2", 50000f); p.moveTo((w - sh) / 2, 0f); p.lineTo((w - sh) / 2, h - hd); p.lineTo(0f, h - hd); p.lineTo(w / 2, h); p.lineTo(w, h - hd); p.lineTo((w + sh) / 2, h - hd); p.lineTo((w + sh) / 2, 0f); p.close() }
            "plus", "flowChartPredefinedProcess" -> if (prst == "plus") { val o = ss * a("adj", 25000f); p.moveTo(o, 0f); p.lineTo(w - o, 0f); p.lineTo(w - o, o); p.lineTo(w, o); p.lineTo(w, h - o); p.lineTo(w - o, h - o); p.lineTo(w - o, h); p.lineTo(o, h); p.lineTo(o, h - o); p.lineTo(0f, h - o); p.lineTo(0f, o); p.lineTo(o, o); p.close() } else p.addRect(0f, 0f, w, h, Path.Direction.CW)
            "snip1Rect" -> { val o = ss * a("adj", 16667f); p.moveTo(0f, 0f); p.lineTo(w - o, 0f); p.lineTo(w, o); p.lineTo(w, h); p.lineTo(0f, h); p.close() }
            "round1Rect" -> { val r = ss * a("adj", 16667f); p.addRoundRect(RectF(0f, 0f, w, h), floatArrayOf(0f, 0f, r, r, 0f, 0f, 0f, 0f), Path.Direction.CW) }
            "round2SameRect" -> { val r = ss * a("adj1", 16667f); p.addRoundRect(RectF(0f, 0f, w, h), floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f), Path.Direction.CW) }
            "donut" -> { p.addOval(0f, 0f, w, h, Path.Direction.CW); val d = ss * a("adj", 25000f); p.addOval(d, d, w - d, h - d, Path.Direction.CCW) }
            "can", "flowChartMagneticDisk" -> { val e = h * 0.12f; p.addRoundRect(0f, 0f, w, h, w / 2, e, Path.Direction.CW) }
            "cloud", "cloudCallout" -> p.addOval(0f, 0f, w, h, Path.Direction.CW)
            "wedgeRectCallout", "wedgeRoundRectCallout" -> {
                val r = if (prst == "wedgeRoundRectCallout") ss * 0.16f else 0f
                p.addRoundRect(0f, 0f, w, h, r, r, Path.Direction.CW)
                // ذيل الفقاعة: رأسه عند (المركز + adj1·w ، المركز + adj2·h)
                val tx = w / 2f + w * a("adj1", -20833f); val ty = h / 2f + h * a("adj2", 62500f)
                if (tx < 0f || tx > w || ty < 0f || ty > h) {
                    val dx = (tx - w / 2f) / w; val dy = (ty - h / 2f) / h
                    val tail = Path()
                    if (kotlin.math.abs(dx) > kotlin.math.abs(dy)) {
                        val ex = if (dx < 0f) 0f else w
                        val (y1, y2) = if (dy < 0f) h * 2f / 12f to h * 5f / 12f else h * 7f / 12f to h * 10f / 12f
                        tail.moveTo(ex, y1); tail.lineTo(tx, ty); tail.lineTo(ex, y2)
                    } else {
                        val ey = if (dy < 0f) 0f else h
                        val (x1, x2) = if (dx < 0f) w * 2f / 12f to w * 5f / 12f else w * 7f / 12f to w * 10f / 12f
                        tail.moveTo(x1, ey); tail.lineTo(tx, ty); tail.lineTo(x2, ey)
                    }
                    tail.close()
                    p.op(tail, Path.Op.UNION)
                }
            }
            "wedgeEllipseCallout" -> {
                p.addOval(0f, 0f, w, h, Path.Direction.CW)
                val tx = w / 2f + w * a("adj1", -20833f); val ty = h / 2f + h * a("adj2", 62500f)
                val nx = (tx - w / 2f) / (w / 2f); val ny = (ty - h / 2f) / (h / 2f)
                if (nx * nx + ny * ny > 1f) {
                    val ang = kotlin.math.atan2(ny, nx)
                    val tail = Path()
                    tail.moveTo(w / 2f + w / 2f * cos(ang - 0.25f), h / 2f + h / 2f * sin(ang - 0.25f))
                    tail.lineTo(tx, ty)
                    tail.lineTo(w / 2f + w / 2f * cos(ang + 0.25f), h / 2f + h / 2f * sin(ang + 0.25f))
                    tail.close()
                    p.op(tail, Path.Op.UNION)
                }
            }
            "arc", "blockArc", "pie", "chord" -> p.addArc(0f, 0f, w, h, 270f, 90f)
            "frame" -> { val d = ss * a("adj1", 12500f); p.addRect(0f, 0f, w, h, Path.Direction.CW); p.addRect(d, d, w - d, h - d, Path.Direction.CCW) }
            "rightBracket", "leftBracket" -> {
                val y1 = min(ss * a("adj", 8333f), h / 2)
                p.moveTo(0f, 0f); p.quadTo(w, 0f, w, y1); p.lineTo(w, h - y1); p.quadTo(w, h, 0f, h)
                if (prst == "leftBracket") mirrorX(p, w)
            }
            "rightBrace", "leftBrace" -> {
                val y1 = min(ss * a("adj1", 8333f), h / 4); val ym = h * a("adj2", 50000f)
                val m = w / 2
                p.moveTo(0f, 0f); p.quadTo(m, 0f, m, y1); p.lineTo(m, ym - y1); p.quadTo(m, ym, w, ym)
                p.quadTo(m, ym, m, ym + y1); p.lineTo(m, h - y1); p.quadTo(m, h, 0f, h)
                if (prst == "leftBrace") mirrorX(p, w)
            }
            "bracketPair" -> {
                val r = ss * a("adj", 16667f)
                p.moveTo(r, 0f); p.quadTo(0f, 0f, 0f, r); p.lineTo(0f, h - r); p.quadTo(0f, h, r, h)
                p.moveTo(w - r, 0f); p.quadTo(w, 0f, w, r); p.lineTo(w, h - r); p.quadTo(w, h, w - r, h)
            }
            "bracePair" -> {
                val r = ss * a("adj", 8333f); val ym = h / 2
                p.moveTo(2 * r, 0f); p.quadTo(r, 0f, r, r); p.lineTo(r, ym - r); p.quadTo(r, ym, 0f, ym)
                p.quadTo(r, ym, r, ym + r); p.lineTo(r, h - r); p.quadTo(r, h, 2 * r, h)
                p.moveTo(w - 2 * r, 0f); p.quadTo(w - r, 0f, w - r, r); p.lineTo(w - r, ym - r); p.quadTo(w - r, ym, w, ym)
                p.quadTo(w - r, ym, w - r, ym + r); p.lineTo(w - r, h - r); p.quadTo(w - r, h, w - 2 * r, h)
            }
            else -> p.addRect(0f, 0f, w, h, Path.Direction.CW)
        }
        return p
    }

    /** الأشكال المفتوحة (أقواس) تُرسم خطًا فقط بلا تعبئة. */
    internal fun isOpenPreset(prst: String) = prst == "arc" || prst.endsWith("Bracket") || prst.endsWith("Brace") ||
        prst == "bracketPair" || prst == "bracePair"

    private fun mirrorX(p: Path, w: Float) {
        p.transform(android.graphics.Matrix().apply { setScale(-1f, 1f); postTranslate(w, 0f) })
    }

    private fun polygon(p: Path, n: Int, w: Float, h: Float) {
        for (i in 0 until n) {
            val a = -PI / 2 + i * 2 * PI / n
            val x = w / 2 + (w / 2) * cos(a).toFloat(); val y = h / 2 + (h / 2) * sin(a).toFloat()
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
    }

    private fun star(p: Path, n: Int, w: Float, h: Float, inner: Float) {
        for (i in 0 until n * 2) {
            val r = if (i % 2 == 0) 1f else inner
            val a = -PI / 2 + i * PI / n
            val x = w / 2 + (w / 2) * r * cos(a).toFloat(); val y = h / 2 + (h / 2) * r * sin(a).toFloat()
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
    }

    private fun customPath(cust: Element, w: Float, h: Float): Path? {
        val out = Path()
        val paths = cust.kid("pathLst")?.kidsNamed("path") ?: return null
        for (pe in paths) {
            val pw = pe.num("w") ?: 0f; val phh = pe.num("h") ?: 0f
            val sx = if (pw > 0) w / pw else 1f / EMU
            val sy = if (phh > 0) h / phh else 1f / EMU
            var cx = 0f; var cy = 0f
            fun pt(e: Element): Pair<Float, Float> = ((e.num("x") ?: 0f) * sx) to ((e.num("y") ?: 0f) * sy)
            for (cmd in pe.kids()) {
                val pts = cmd.kidsNamed("pt").map { pt(it) }
                when (cmd.ln()) {
                    "moveTo" -> pts.firstOrNull()?.let { out.moveTo(it.first, it.second); cx = it.first; cy = it.second }
                    "lnTo" -> pts.firstOrNull()?.let { out.lineTo(it.first, it.second); cx = it.first; cy = it.second }
                    "cubicBezTo" -> if (pts.size == 3) { out.cubicTo(pts[0].first, pts[0].second, pts[1].first, pts[1].second, pts[2].first, pts[2].second); cx = pts[2].first; cy = pts[2].second }
                    "quadBezTo" -> if (pts.size == 2) { out.quadTo(pts[0].first, pts[0].second, pts[1].first, pts[1].second); cx = pts[1].first; cy = pts[1].second }
                    "arcTo" -> {
                        val wr = (cmd.num("wR") ?: 0f) * sx; val hr = (cmd.num("hR") ?: 0f) * sy
                        val st = (cmd.num("stAng") ?: 0f) / 60000f; val sw = (cmd.num("swAng") ?: 0f) / 60000f
                        val rad = st * PI.toFloat() / 180f
                        val ocx = cx - wr * cos(rad); val ocy = cy - hr * sin(rad)
                        out.arcTo(RectF(ocx - wr, ocy - hr, ocx + wr, ocy + hr), st, sw, false)
                        val er = (st + sw) * PI.toFloat() / 180f
                        cx = ocx + wr * cos(er); cy = ocy + hr * sin(er)
                    }
                    "close" -> out.close()
                }
            }
        }
        return out
    }

    // ------------------------------------------------------------------ النصوص

    /** النص يُرسم بدقة مضاعفة ثم يُصغَّر: أحجام الخطوط الصغيرة تبقى دقيقة. */
    private const val T = 4f

    private class Para(val layout: StaticLayout, val before: Float, val after: Float, val indentPx: Float)

    private fun drawText(ctx: Ctx, tb: Element, box: RectF, sp: Element, inh: List<Element>, style: Element?) {
        val bodyPrs = listOfNotNull(tb.kid("bodyPr")) + inh.mapNotNull { it.kid("txBody")?.kid("bodyPr") }
        fun bp(n: String): String? = bodyPrs.firstNotNullOfOrNull { it.attr(n) }
        fun ins(n: String, d: Float) = (bp(n)?.toFloatOrNull() ?: d) / EMU
        val insets = RectF(ins("lIns", 91440f), ins("tIns", 45720f), ins("rIns", 91440f), ins("bIns", 45720f))
        val anchor = bp("anchor") ?: "t"
        val wrap = bp("wrap") != "none"
        val auto = bodyPrs.firstNotNullOfOrNull { it.kid("normAutofit") }
        val scale = (auto?.num("fontScale") ?: 100000f) / 100000f
        val red = (auto?.num("lnSpcReduction") ?: 0f) / 100000f
        val ph = placeholder(sp)
        val kind = when (ph?.type) {
            null -> if (ph == null) "other" else "body"
            "title", "ctrTitle" -> "title"
            "dt", "ftr", "sldNum" -> "other"
            else -> "body"
        }
        val fontRef = style?.kid("fontRef")
        val fontRefColor = fontRef?.let { color(ctx, it) }
        val fontRefFace = fontRef?.attr("idx")
        // يُدار النص مع الشكل: rot في bodyPr يضاف للدوران (نتجاهل النص العمودي)
        drawParagraphs(
            ctx, tb, box, insets, anchor, wrap, scale, red,
            levelSources = { lvl ->
                val key = "lvl${lvl + 1}pPr"
                val styleName = when (kind) { "title" -> "titleStyle"; "body" -> "bodyStyle"; else -> "otherStyle" }
                listOfNotNull(tb.kid("lstStyle")?.kid(key)) +
                    inh.mapNotNull { it.kid("txBody")?.kid("lstStyle")?.kid(key) } +
                    // صناديق النص الحرة في الشريحة تأخذ أولًا إعدادات العرض العامة (defaultTextStyle)
                    // كما يفعل باوربوينت؛ otherStyle للقالب الرئيسي نفسه
                    if (kind == "other" && ctx.owner != ctx.master) listOfNotNull(
                        ctx.deck.defaultText?.kid(key),
                        ctx.master?.root?.kid("txStyles")?.kid(styleName)?.kid(key)
                    ) else listOfNotNull(
                        ctx.master?.root?.kid("txStyles")?.kid(styleName)?.kid(key),
                        ctx.deck.defaultText?.kid(key)
                    )
            },
            baseColor = fontRefColor, baseBold = false, fontRefFace = fontRefFace
        )
    }

    private fun drawParagraphs(
        ctx: Ctx, tb: Element, box: RectF, insets: RectF, anchor: String, wrap: Boolean, scale: Float, spcRed: Float,
        levelSources: (Int) -> List<Element>, baseColor: Int?, baseBold: Boolean, fontRefFace: String?
    ) {
        val innerW = box.width() - insets.left - insets.right
        val paras = buildParagraphs(ctx, tb, innerW, wrap, scale, spcRed, levelSources, baseColor, baseBold, fontRefFace)
        if (paras.isEmpty()) return
        val total = paras.sumOf { (it.before + it.layout.height / T + it.after).toDouble() }.toFloat()
        val innerH = box.height() - insets.top - insets.bottom
        var y = box.top + insets.top + when (anchor) {
            "ctr" -> (innerH - total) / 2f
            "b" -> innerH - total
            else -> 0f
        }
        val c = ctx.canvas
        paras.forEachIndexed { i, p ->
            y += if (i == 0) 0f else p.before
            c.save()
            val lw = p.layout.width / T
            val x = box.left + insets.left + if (!wrap) (innerW - lw) / 2f else 0f
            c.translate(x, y)
            c.scale(1f / T, 1f / T)
            p.layout.draw(c)
            c.restore()
            y += p.layout.height / T + p.after
        }
    }

    private fun lvlAttr(own: Element?, srcs: List<Element>, name: String): String? =
        own?.attr(name) ?: srcs.firstNotNullOfOrNull { it.attr(name) }

    private fun lvlKid(own: Element?, srcs: List<Element>, name: String): Element? =
        own?.kid(name) ?: srcs.firstNotNullOfOrNull { it.kid(name) }

    private fun buildParagraphs(
        ctx: Ctx, tb: Element, innerW: Float, wrap: Boolean, scale: Float, spcRed: Float,
        levelSources: (Int) -> List<Element>, baseColor: Int?, baseBold: Boolean, fontRefFace: String?
    ): List<Para> {
        val out = ArrayList<Para>()
        val autoNum = HashMap<Int, Int>()
        for (p in tb.kidsNamed("p")) {
            val pPr = p.kid("pPr")
            val lvl = pPr?.num("lvl")?.toInt() ?: 0
            val srcs = levelSources(lvl)
            val defR = srcs.mapNotNull { it.kid("defRPr") }
            val algn = lvlAttr(pPr, srcs, "algn") ?: "l"
            val rtl = lvlAttr(pPr, srcs, "rtl") == "1"
            val marL = (lvlAttr(pPr, srcs, "marL")?.toFloatOrNull() ?: 0f) / EMU
            val indent = (lvlAttr(pPr, srcs, "indent")?.toFloatOrNull() ?: 0f) / EMU

            val sb = SpannableStringBuilder()
            var firstSize = 0f
            var lineK = 0f
            fun runSize(rPr: Element?): Float {
                val sz = rPr?.num("sz") ?: defR.firstNotNullOfOrNull { it.num("sz") } ?: 1800f
                return sz / 100f * scale
            }
            fun appendRun(text: String, rPr: Element?) {
                if (text.isEmpty()) return
                val start = sb.length
                sb.append(text)
                val end = sb.length
                val size = runSize(rPr)
                if (firstSize == 0f) firstSize = size
                sb.setSpan(AbsoluteSizeSpan((size * T).roundToInt().coerceAtLeast(1)), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                // الرابط: لون hlink من الثيم وخط تحته، كما يعرضه باوربوينت
                val link = !rPr?.kid("hlinkClick")?.rid("id").isNullOrEmpty()
                val col = rPr?.kid("solidFill")?.let { color(ctx, it) }
                    ?: rPr?.kid("gradFill")?.let { (fillFrom(ctx, it, null) as? Fill.Grad)?.stops?.first()?.second }
                    ?: (if (link) schemeColor(ctx, "hlink") else null)
                    ?: baseColor
                    ?: defR.firstNotNullOfOrNull { d -> d.kid("solidFill")?.let { color(ctx, it) } }
                    ?: schemeColor(ctx, "tx1") ?: Color.BLACK
                sb.setSpan(ForegroundColorSpan(col), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                val bold = (rPr?.attr("b") ?: defR.firstNotNullOfOrNull { it.attr("b") })?.let { it == "1" || it == "true" } ?: baseBold
                val italic = (rPr?.attr("i") ?: defR.firstNotNullOfOrNull { it.attr("i") }).let { it == "1" || it == "true" }
                val face = rPr?.kid("latin")?.attr("typeface") ?: rPr?.kid("cs")?.attr("typeface")
                    ?: defR.firstNotNullOfOrNull { it.kid("latin")?.attr("typeface") }
                    ?: if (fontRefFace == "major") "+mj-lt" else "+mn-lt"
                val fi = typeface(ctx, face, bold, italic)
                if (lineK == 0f) lineK = fi.lineK
                sb.setSpan(FaceSpan(fi.tf, fi.scaleX), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                val u = rPr?.attr("u") ?: defR.firstNotNullOfOrNull { it.attr("u") }
                if ((u != null && u != "none") || (link && u == null)) sb.setSpan(UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                val st = rPr?.attr("strike")
                if (st != null && st != "noStrike") sb.setSpan(StrikethroughSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                val cap = rPr?.attr("cap") ?: defR.firstNotNullOfOrNull { it.attr("cap") }
                if (cap == "all") sb.replace(start, end, text.uppercase())
            }
            for (r in p.kids()) when (r.ln()) {
                "r" -> appendRun(r.kid("t")?.textContent ?: "", r.kid("rPr"))
                // رقم الشريحة يُحسب: بعض الملفات تحفظ مكانه «‹#›»
                "fld" -> appendRun(if (r.attr("type") == "slidenum") ctx.number.toString() else r.kid("t")?.textContent ?: "", r.kid("rPr"))
                "br" -> appendRun("\n", r.kid("rPr"))
            }
            val endSize = runSize(p.kid("endParaRPr"))
            val empty = sb.isEmpty()
            if (empty) {
                sb.append("​")
                sb.setSpan(AbsoluteSizeSpan((endSize * T).roundToInt().coerceAtLeast(1)), 0, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                firstSize = endSize
            }
            // التعداد النقطي والرقمي
            var bulletW = 0f
            if (!empty && pPr?.kid("buNone") == null) {
                val buChar = lvlKid(pPr, srcs, "buChar")
                val buNum = lvlKid(pPr, srcs, "buAutoNum")
                val buNone = srcs.firstOrNull { it.kid("buNone") != null || it.kid("buChar") != null || it.kid("buAutoNum") != null }?.kid("buNone")
                var isNum = false
                val bullet: String? = when {
                    pPr?.kid("buChar") != null -> pPr.kid("buChar")!!.attr("char")
                    pPr?.kid("buAutoNum") != null -> { isNum = true; number(pPr.kid("buAutoNum")!!, lvl, autoNum) }
                    buNone != null -> null
                    buChar != null -> buChar.attr("char")
                    buNum != null -> { isNum = true; number(buNum, lvl, autoNum) }
                    else -> null
                }
                if (buNum == null && pPr?.kid("buAutoNum") == null) autoNum.remove(lvl)
                if (bullet != null) {
                    // الأرقام لا تمر على خطوط الرموز (Wingdings…)
                    val ch = if (isNum) bullet else mapBulletChar(bullet, lvlKid(pPr, srcs, "buFont")?.attr("typeface"))
                    val pct = (lvlKid(pPr, srcs, "buSzPct")?.num("val") ?: 100000f) / 100000f
                    val bSize = firstSize * pct
                    val col = lvlKid(pPr, srcs, "buClr")?.let { color(ctx, it) }
                        ?: (sb.getSpans(0, 1, ForegroundColorSpan::class.java).firstOrNull()?.foregroundColor ?: Color.BLACK)
                    val prefix = "$ch "
                    sb.insert(0, prefix)
                    sb.setSpan(AbsoluteSizeSpan((bSize * T).roundToInt().coerceAtLeast(1)), 0, prefix.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(ForegroundColorSpan(col), 0, prefix.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = bSize * T }
                    bulletW = tp.measureText(prefix) / T
                }
            } else if (!empty) {
                // السطر الفارغ لا يقطع الترقيم (كما في باوربوينت)
                autoNum.remove(lvl)
            }
            // الهامش: السطر الأول يبدأ عند marL + indent، والبقية عند marL
            val first = max(0f, marL + indent)
            val rest = max(0f, marL)
            val firstPx = if (bulletW > 0f && indent < 0f) max(0f, rest - bulletW) else first
            if (firstPx > 0f || rest > 0f) {
                sb.setSpan(LeadingMarginSpan.Standard((firstPx * T).roundToInt(), (rest * T).roundToInt()), 0, sb.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
            }
            // مواضع الـ Tab: المحددة في الفقرة ثم الافتراضية (كل defTabSz، بوصة عادةً)
            if (sb.indexOf('\t') >= 0) {
                val defTab = ((lvlAttr(pPr, srcs, "defTabSz")?.toFloatOrNull() ?: 914400f) / EMU).coerceAtLeast(6f)
                val custom = lvlKid(pPr, srcs, "tabLst")?.kidsNamed("tab")?.mapNotNull { it.num("pos")?.div(EMU) }?.sorted() ?: emptyList()
                val stops = ArrayList<Float>()
                custom.forEach { if (it - firstPx > 0f) stops.add(it - firstPx) }
                var k = ((custom.lastOrNull() ?: 0f) / defTab).toInt() + 1
                val limit = max(innerW, (custom.lastOrNull() ?: 0f)) + defTab * 2
                while (k * defTab < limit) {
                    val pos = k * defTab - firstPx
                    if (pos > 0f) stops.add(pos)
                    k++
                }
                stops.forEach { sb.setSpan(TabStopSpan.Standard((it * T).roundToInt()), 0, sb.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE) }
            }

            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
                textSize = (if (firstSize > 0f) firstSize else 18f) * T
                color = Color.BLACK
            }
            val desired = Layout.getDesiredWidth(sb, paint)
            val width = if (wrap) max(1f, innerW * T) else max(innerW * T, desired + 2f)
            val dir = if (rtl || (!empty && startsRtl(sb))) TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR
            val isRtl = dir == TextDirectionHeuristics.RTL
            val align = when (algn) {
                "ctr" -> Layout.Alignment.ALIGN_CENTER
                "r" -> if (isRtl) Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_OPPOSITE
                "just", "dist" -> if (isRtl) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL
                else -> if (isRtl) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL
            }
            // تباعد الأسطر
            val ln = lvlKid(pPr, srcs, "lnSpc")
            // ارتفاع السطر الطبيعي بحسب الخط الأصلي لا البديل (إلا مع تباعد بالنقاط)
            var mult = 1f
            var add = 0f
            ln?.kid("spcPct")?.num("val")?.let { mult = it / 100000f }
            ln?.kid("spcPts")?.num("val")?.let { pts ->
                val natural = paint.fontMetrics.let { (it.descent - it.ascent) / T }
                add = (pts / 100f - natural) * T
            }
            mult = max(0.5f, mult - spcRed)
            // النسبة تُطبَّق على كل سطر (ومنه الأخير) عبر ارتفاع السطر نفسه، لا مضاعف StaticLayout
            if (ln?.kid("spcPts") == null) {
                val lk = (if (lineK > 0f) lineK else 1f) * mult
                if (lk != 1f) sb.setSpan(LineK(lk), 0, sb.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
                mult = 1f
            }
            val layout = StaticLayout.Builder.obtain(sb, 0, sb.length, paint, width.roundToInt().coerceAtLeast(1))
                .setAlignment(align)
                .setTextDirection(dir)
                .setLineSpacing(add, mult)
                .setIncludePad(false)
                .build()
            fun spacing(name: String): Float {
                val e = lvlKid(pPr, srcs, name) ?: return 0f
                e.kid("spcPts")?.num("val")?.let { return it / 100f }
                e.kid("spcPct")?.num("val")?.let { return firstSize * 1.2f * it / 100000f }
                return 0f
            }
            out.add(Para(layout, spacing("spcBef") * (1f - spcRed), spacing("spcAft") * (1f - spcRed), firstPx))
        }
        return out
    }

    internal fun startsRtl(s: CharSequence): Boolean {
        for (ch in s) {
            val d = Character.getDirectionality(ch)
            if (d == Character.DIRECTIONALITY_RIGHT_TO_LEFT || d == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC) return true
            if (d == Character.DIRECTIONALITY_LEFT_TO_RIGHT) return false
        }
        return false
    }

    private fun number(e: Element, lvl: Int, counters: HashMap<Int, Int>): String {
        val start = e.num("startAt")?.toInt() ?: 1
        val n = (counters[lvl] ?: (start - 1)) + 1
        counters[lvl] = n
        val type = e.attr("type") ?: "arabicPeriod"
        val core = when {
            type.startsWith("alphaLc") -> ('a' + (n - 1) % 26).toString()
            type.startsWith("alphaUc") -> ('A' + (n - 1) % 26).toString()
            type.startsWith("romanLc") -> roman(n).lowercase()
            type.startsWith("romanUc") -> roman(n)
            type.startsWith("arabicAbjad") || type.startsWith("hindiNum") -> n.toString().map { if (it.isDigit()) '٠' + (it - '0') else it }.joinToString("")
            else -> n.toString()
        }
        return when {
            type.endsWith("ParenBoth") -> "($core)"
            type.endsWith("ParenR") -> "$core)"
            type.endsWith("Plain") -> core
            type.endsWith("Minus") -> "$core -"
            else -> "$core."
        }
    }

    private fun roman(n0: Int): String {
        var n = n0
        val v = intArrayOf(1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1)
        val s = arrayOf("M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I")
        val sb = StringBuilder()
        for (i in v.indices) while (n >= v[i]) { sb.append(s[i]); n -= v[i] }
        return sb.toString()
    }

    /** رموز Wingdings/Symbol الشائعة إلى مقابلها في يونيكود. */
    internal fun mapBulletChar(ch: String?, font: String?): String {
        var c = ch ?: "•"
        // خطوط الرموز تُخزَّن أحياناً في منطقة الاستخدام الخاص (U+F020..U+F0FF)
        if (c.length == 1 && c[0].code in 0xF020..0xF0FF) c = (c[0].code - 0xF000).toChar().toString()
        val f = font?.lowercase() ?: ""
        if (f.contains("wingdings")) return when (c) {
            "§" -> "▪"; "Ø" -> "➢"; "ü" -> "✔"; "û" -> "✘"; "q" -> "❑"; "v" -> "❖"; "n" -> "■"; "l" -> "●"; "Ú" -> "➤"; "o" -> "□"
            "à" -> "→"; "è" -> "➔"; "ð" -> "⇨"; "u" -> "◆"; "w" -> "⬥"; "Ÿ" -> "•"; "¨" -> "◻"; "¡" -> "○"; "J" -> "☺"
            "F" -> "☞"; "«" -> "★"; "²" -> "✦"; "Þ" -> "➢"; "ß" -> "⇦"; "ä" -> "⮚"; "Ü" -> "➤"
            else -> "•"
        }
        if (f.contains("sorts") || f.contains("dingbats")) return when (c) {
            "u" -> "◆"; "l" -> "●"; "n" -> "■"; "H" -> "★"; "4" -> "✔"; "o" -> "❏"; "q" -> "❑"; "v" -> "❖"; "Ø" -> "➘"
            else -> "•"
        }
        if (f.contains("symbol")) return when (c) { "·" -> "•"; "Ø" -> "⇒"; "®" -> "→"; "¨" -> "♦"; else -> c }
        return c
    }

    internal class FaceSpan(val tf: Typeface, val sx: Float) : MetricAffectingSpan() {
        override fun updateDrawState(tp: TextPaint) { tp.typeface = tf; if (sx != 1f) tp.textScaleX = sx }
        override fun updateMeasureState(tp: TextPaint) { tp.typeface = tf; if (sx != 1f) tp.textScaleX = sx }
    }

    /** يضبط ارتفاع السطر ليقارب ارتفاعه بالخط الأصلي. */
    internal class LineK(val k: Float) : LineHeightSpan {
        // StaticLayout يعيد تمرير نفس المقاييس للأسطر التالية من الفقرة؛ نتذكر الأصل حتى لا يتراكم التصغير
        private var inA = 0; private var inD = 0; private var outA = Int.MIN_VALUE; private var outD = Int.MIN_VALUE
        override fun chooseHeight(text: CharSequence, start: Int, end: Int, spanstartv: Int, lineHeight: Int, fm: Paint.FontMetricsInt) {
            if (fm.ascent != outA || fm.descent != outD) { inA = fm.ascent; inD = fm.descent }
            fm.ascent = (inA * k).roundToInt(); fm.descent = (inD * k).roundToInt()
            fm.top = fm.ascent; fm.bottom = fm.descent
            outA = fm.ascent; outD = fm.descent
        }
    }

    internal class FaceInfo(val tf: Typeface, val scaleX: Float, val lineK: Float)

    private val faceCache = HashMap<String, FaceInfo>()

    /**
     * نختار أقرب خط من خطوط النظام، ونصحح عرض الحروف وارتفاع السطر ليقاربا الخط الأصلي
     * (القيم مقاسة على خطوط متطابقة القياس: Liberation وCarlito وCaladea مقابل Roboto وNoto Serif).
     */
    private fun typeface(ctx: Ctx, face0: String, bold: Boolean, italic: Boolean): FaceInfo {
        val face = when (face0) {
            "+mj-lt" -> ctx.fonts?.kid("majorFont")?.kid("latin")?.attr("typeface") ?: "sans-serif"
            "+mn-lt" -> ctx.fonts?.kid("minorFont")?.kid("latin")?.attr("typeface") ?: "sans-serif"
            "+mj-cs" -> ctx.fonts?.kid("majorFont")?.kid("cs")?.attr("typeface") ?: "sans-serif"
            "+mn-cs" -> ctx.fonts?.kid("minorFont")?.kid("cs")?.attr("typeface") ?: "sans-serif"
            else -> face0
        }
        return faceFor(face, bold, italic)
    }

    /** أقرب خط نظام لاسم خط أصلي، مع تصحيح العرض وارتفاع السطر. */
    internal fun faceFor(face: String, bold: Boolean, italic: Boolean): FaceInfo {
        val f = face.lowercase()
        // العائلة البديلة، عرض الخط الأصلي نسبةً للبديل (عادي، عريض)، وارتفاع سطره الطبيعي نسبةً لحجمه
        class M(val family: String, val w: Float, val wb: Float, val lh: Float)
        val m = when {
            f.contains("times") -> M("serif", 0.84f, 0.85f, 1.15f)
            f.contains("cambria") -> M("serif", 0.85f, 0.86f, 1.17f)
            f.contains("garamond") -> M("serif", 0.80f, 0.82f, 1.12f)
            f.contains("georgia") -> M("serif", 0.95f, 0.97f, 1.14f)
            f.contains("book antiqua") || f.contains("palatino") -> M("serif", 0.88f, 0.89f, 1.17f)
            f.contains("baskerville") || f.contains("constantia") || f.contains("serif") -> M("serif", 0.88f, 0.89f, 1.17f)
            f.contains("traditional arabic") -> M("serif", 1f, 1f, 1.36f)
            f.contains("courier") || f.contains("consolas") || f.contains("mono") || f.contains("lucida console") -> M("monospace", 1f, 1f, 1.13f)
            f.contains("narrow") || f.contains("condensed") -> M("sans-serif-condensed", 0.92f, 0.95f, 1.15f)
            f.contains("light") -> M("sans-serif-light", 0.95f, 0.95f, 1.2f)
            f.contains("calibri") || f.contains("candara") -> M("sans-serif", 0.92f, 0.92f, 1.22f)
            f.contains("verdana") -> M("sans-serif", 1.13f, 1.18f, 1.21f)
            f.contains("tahoma") -> M("sans-serif", 0.98f, 1.03f, 1.21f)
            f.contains("century gothic") -> M("sans-serif", 1.1f, 1.12f, 1.23f)
            f.contains("segoe") || f.contains("trebuchet") || f.contains("gill sans") || f.contains("franklin") -> M("sans-serif", 0.96f, 0.98f, 1.2f)
            f.contains("arial") || f.contains("helvetica") || f.contains("aptos") -> M("sans-serif", 1f, 1.06f, 1.15f)
            else -> M("sans-serif", 1f, 1f, 1.17f)
        }
        val style = when {
            bold && italic -> Typeface.BOLD_ITALIC
            bold -> Typeface.BOLD
            italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        // خطوط مضمّنة بنفس مقاسات خطوط Office، حتى لا يتغير التفاف الأسطر حين يستبدل الجهاز خطوط النظام
        val office = when {
            f.contains("times") || f.contains("serif") && !f.contains("sans") -> "LiberationSerif"
            f.contains("arial") || f.contains("helvetica") -> "LiberationSans"
            f.contains("calibri") -> "Carlito"
            f.contains("cambria") -> "Caladea"
            else -> null
        }
        return faceCache.getOrPut("$f/$style") {
            val otf = office?.let { officeFace(it, bold, italic) }
            val tf = otf ?: Typeface.create(m.family, style)
            val w = if (otf != null) 1f else if (bold) m.wb else m.w
            // الارتفاع الطبيعي للخط البديل كما يقيسه النظام فعلاً
            val fm = TextPaint().apply { typeface = tf; textSize = 100f }.fontMetrics
            val natural = ((fm.descent - fm.ascent) / 100f).takeIf { it > 0.5f } ?: 1.17f
            FaceInfo(tf, w, m.lh / natural)
        }
    }

    private val officeFaces = HashMap<String, Typeface?>()

    private fun officeFace(name: String, bold: Boolean, italic: Boolean): Typeface? {
        val sfx = when {
            bold && italic -> "BoldItalic"
            bold -> "Bold"
            italic -> "Italic"
            else -> "Regular"
        }
        val key = "$name-$sfx"
        return synchronized(officeFaces) {
            officeFaces.getOrPut(key) {
                try {
                    Typeface.createFromAsset(AppController.appContext.assets, "fonts/office/$key.ttf")
                } catch (t: Throwable) {
                    null
                }
            }
        }
    }
}
