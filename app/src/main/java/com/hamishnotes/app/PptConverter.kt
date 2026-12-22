package com.hamishnotes.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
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
import android.text.style.ReplacementSpan
import android.text.style.UnderlineSpan
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * محوّل عروض باوربوينت القديمة (‎.ppt، صيغة 97–2003 الثنائية) إلى PDF، بلا مكتبات خارجية.
 *
 * الملف «مستند مركّب» (Compound File) فيه مجاري: «PowerPoint Document» (السجلات)،
 * و«Pictures» (الصور)، و«Current User» (موضع آخر حفظ). نقرأ دليل الحفظ (persist directory)
 * للوصول إلى المستند والشرائح والقوالب، ثم نرسم أشكال OfficeArt ونصوصها كما يرسمها محوّل pptx.
 *
 * المواصفات: [MS-CFB] و[MS-PPT] و[MS-ODRAW] (منشورة من مايكروسوفت).
 * غير المدعوم: صور WMF/EMF والكائنات المضمّنة بلا معاينة نقطية، والحركات والصوت.
 */
object PptConverter {

    /** وحدات «الماستر»: 576 في البوصة ← نقاط. */
    private const val MU = 8f
    private const val EMU = 12700f
    private const val T = 4f

    fun isPpt(file: File): Boolean = try {
        RandomAccessFile(file, "r").use { f ->
            val b = ByteArray(8); f.readFully(b)
            b.contentEquals(byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte()))
        }
    } catch (t: Throwable) {
        false
    }

    fun isConvertible(name: String?): Boolean {
        val n = name?.lowercase() ?: return false
        return n.endsWith(".ppt") || n.endsWith(".pps") || n.endsWith(".pot")
    }

    // ================================================================== المستند المركّب (CFB)

    internal class Cfb(file: File) : Closeable {
        val raf = RandomAccessFile(file, "r")
        val sectorSize: Int
        private val fat: IntArray
        private val miniFat: IntArray
        private val miniStream: IntArray   // سلسلة قطاعات المجرى الصغير
        private val cutoff: Int
        val entries = ArrayList<Triple<String, Int, Long>>()   // الاسم، أول قطاع، الحجم

        init {
            val h = ByteArray(512); raf.seek(0); raf.readFully(h)
            sectorSize = 1 shl u16(h, 0x1E)
            val nFat = i32(h, 0x2C)
            val firstDir = i32(h, 0x30)
            cutoff = i32(h, 0x38).let { if (it <= 0) 4096 else it }
            val firstMiniFat = i32(h, 0x3C)
            var difatSector = i32(h, 0x44)
            // قائمة قطاعات جدول FAT
            val fatSectors = ArrayList<Int>()
            for (i in 0 until 109) { val s = i32(h, 0x4C + i * 4); if (s >= 0) fatSectors.add(s) }
            var guard = 0
            while (difatSector >= 0 && fatSectors.size < nFat && guard++ < 10000) {
                val d = sector(difatSector)
                val per = sectorSize / 4 - 1
                for (i in 0 until per) { val s = i32(d, i * 4); if (s >= 0) fatSectors.add(s) }
                difatSector = i32(d, per * 4)
            }
            val perSector = sectorSize / 4
            fat = IntArray(fatSectors.size * perSector)
            fatSectors.forEachIndexed { k, s -> val d = sector(s); for (i in 0 until perSector) fat[k * perSector + i] = i32(d, i * 4) }
            // الدليل
            val dir = readChain(firstDir, -1)
            var root: Pair<Int, Long>? = null
            for (off in 0 until dir.size / 128) {
                val o = off * 128
                val nameLen = u16(dir, o + 64)
                val type = dir[o + 66].toInt()
                if (type == 0 || nameLen < 2) continue
                val name = String(dir, o, nameLen - 2, Charsets.UTF_16LE)
                val start = i32(dir, o + 116)
                val size = (i32(dir, o + 120).toLong() and 0xFFFFFFFFL)
                if (type == 5) root = start to size else if (type == 2) entries.add(Triple(name, start, size))
            }
            miniFat = if (firstMiniFat >= 0) readChain(firstMiniFat, -1).let { b -> IntArray(b.size / 4) { i32(b, it * 4) } } else IntArray(0)
            miniStream = root?.let { chain(it.first) } ?: IntArray(0)
        }

        private fun sector(s: Int): ByteArray {
            val b = ByteArray(sectorSize)
            raf.seek((s.toLong() + 1) * sectorSize)
            val n = raf.read(b)
            if (n < sectorSize && n >= 0) b.fill(0, n, sectorSize)
            return b
        }

        private fun chain(start: Int): IntArray {
            val out = ArrayList<Int>()
            var s = start
            while (s >= 0 && s < fat.size && out.size < fat.size) { out.add(s); s = fat[s] }
            return out.toIntArray()
        }

        private fun readChain(start: Int, size: Long): ByteArray {
            val c = chain(start)
            val total = if (size >= 0) size.toInt() else c.size * sectorSize
            val out = ByteArray(total)
            var pos = 0
            for (s in c) {
                if (pos >= total) break
                val d = sector(s)
                val n = min(sectorSize, total - pos)
                System.arraycopy(d, 0, out, pos, n); pos += n
            }
            return out
        }

        fun read(name: String): ByteArray? {
            val e = entries.firstOrNull { it.first.equals(name, ignoreCase = true) } ?: return null
            val size = e.third
            if (size > Int.MAX_VALUE) return null
            if (size >= cutoff) return readChain(e.second, size)
            // من المجرى الصغير
            val out = ByteArray(size.toInt())
            var s = e.second; var pos = 0
            var guard = 0
            while (s >= 0 && pos < out.size && guard++ < miniFat.size + 1) {
                val abs = s.toLong() * 64
                val sec = (abs / sectorSize).toInt()
                if (sec >= miniStream.size) break
                raf.seek((miniStream[sec].toLong() + 1) * sectorSize + abs % sectorSize)
                val n = min(64, out.size - pos)
                raf.readFully(out, pos, n); pos += n
                s = if (s < miniFat.size) miniFat[s] else -2
            }
            return out
        }

        override fun close() = raf.close()
    }

    private fun u16(b: ByteArray, o: Int): Int = if (o + 1 < b.size) (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) else 0
    private fun s16(b: ByteArray, o: Int): Int = u16(b, o).toShort().toInt()
    private fun i32(b: ByteArray, o: Int): Int =
        if (o + 3 < b.size) (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24) else 0

    // ================================================================== السجلات

    /** سجل: النوع والنسخة والمثيل وموضع البيانات وطولها. */
    internal class Rec(val b: ByteArray, val type: Int, val ver: Int, val inst: Int, val start: Int, val len: Int) {
        val end get() = start + len
        val isContainer get() = ver == 0xF
        fun kids(): List<Rec> = if (!isContainer) emptyList() else parseRecs(b, start, end)
        fun kid(t: Int): Rec? = kids().firstOrNull { it.type == t }
        fun kidsOf(t: Int) = kids().filter { it.type == t }
        fun deep(t: Int): Rec? { for (k in kids()) { if (k.type == t) return k; k.deep(t)?.let { return it } }; return null }
        fun u16(o: Int) = PptConverter.u16(b, start + o)
        fun s16(o: Int) = PptConverter.s16(b, start + o)
        fun i32(o: Int) = PptConverter.i32(b, start + o)
        fun bytes() = b.copyOfRange(start, min(end, b.size))
    }

    private fun recAt(b: ByteArray, off: Int): Rec? {
        if (off < 0 || off + 8 > b.size) return null
        val vi = u16(b, off)
        val len = i32(b, off + 4)
        if (len < 0 || off + 8 + len > b.size) return null
        return Rec(b, u16(b, off + 2), vi and 0xF, vi ushr 4, off + 8, len)
    }

    private fun parseRecs(b: ByteArray, from: Int, to: Int): List<Rec> {
        val out = ArrayList<Rec>()
        var o = from
        while (o + 8 <= to) {
            val r = recAt(b, o) ?: break
            if (r.end > to) break
            out.add(r)
            o = r.end
        }
        return out
    }

    // أنواع السجلات المستعملة
    private const val RT_DOCUMENT = 0x03E8
    private const val RT_DOCUMENT_ATOM = 0x03E9
    private const val RT_SLIDE = 0x03EE
    private const val RT_SLIDE_ATOM = 0x03EF
    private const val RT_SLIDE_SHOW_INFO = 0x03F9
    private const val RT_MAIN_MASTER = 0x03F8
    private const val RT_ENVIRONMENT = 0x03F2
    private const val RT_DRAWING_GROUP = 0x040B
    private const val RT_DRAWING = 0x040C
    private const val RT_SLW_TEXT = 0x0FF0
    private const val RT_SLIDE_PERSIST = 0x03F3
    private const val RT_TEXT_HEADER = 0x0F9F
    private const val RT_TEXT_CHARS = 0x0FA0
    private const val RT_TEXT_BYTES = 0x0FA8
    private const val RT_STYLE_TEXT = 0x0FA1
    private const val RT_TEXT_RULER = 0x0FA6
    private const val RT_OUTLINE_REF = 0x0F9E
    private const val RT_SLIDE_NUMBER = 0x0FD8
    private const val RT_MASTER_STYLE = 0x0FA3
    private const val RT_COLOR_SCHEME = 0x07F0
    private const val RT_FONT_COLLECTION = 0x07D5
    private const val RT_FONT_ENTITY = 0x0FB7
    private const val RT_PLACEHOLDER = 0x0BC3
    private const val RT_USER_EDIT = 0x0FF5
    private const val RT_PERSIST_DIR = 0x1772

    private const val F_DGG = 0xF000
    private const val F_BSTORE = 0xF001
    private const val F_DG = 0xF002
    private const val F_SPGR = 0xF003
    private const val F_SP = 0xF004
    private const val F_BSE = 0xF007
    private const val F_FSPGR = 0xF009
    private const val F_FSP = 0xF00A
    private const val F_OPT = 0xF00B
    private const val F_TEXTBOX = 0xF00D
    private const val F_CHILD_ANCHOR = 0xF00F
    private const val F_CLIENT_ANCHOR = 0xF010
    private const val F_CLIENT_DATA = 0xF011
    private const val F_TERT_OPT = 0xF122

    // ================================================================== العرض المقروء

    internal class TextBlock(val type: Int, val text: String, val style: ByteArray?, val ruler: ByteArray? = null, val pp9: ByteArray? = null)

    internal class Sheet(
        val rec: Rec,
        val texts: List<TextBlock>,       // نصوص المخطط (للعناصر النائبة)
        var parent: Sheet? = null
    ) {
        val atom: Rec? = rec.kid(RT_SLIDE_ATOM)
        val flags: Int get() = atom?.u16(20) ?: 0
        val masterId: Int get() = atom?.i32(12) ?: 0
        val followObjects get() = flags and 0x1 != 0
        val followScheme get() = flags and 0x2 != 0
        val followBackground get() = flags and 0x4 != 0
        val isMain get() = rec.type == RT_MAIN_MASTER
        val dg: Rec? = rec.kid(RT_DRAWING)?.kid(F_DG)
        val hidden: Boolean = rec.kid(RT_SLIDE_SHOW_INFO)?.let { (it.u16(10) and 0x4) != 0 } ?: false
    }

    class Deck internal constructor(
        private val cfb: Cfb,
        internal val doc: ByteArray,
        internal val pictures: ByteArray?,
        val widthPt: Float,
        val heightPt: Float,
        internal val fonts: List<String>,
        internal val defaultOpt: Map<Int, Int>,
        internal val blips: List<Rec>,
        internal val defaultStyle: Rec?,
        internal val firstNumber: Int = 1
    ) : Closeable {
        internal val slides = ArrayList<Sheet>()
        internal val masters = HashMap<Int, Sheet>()
        internal val imgCache = HashMap<Int, Bitmap?>()
        val slideCount: Int get() = slides.size
        override fun close() {
            imgCache.values.forEach { it?.recycle() }
            imgCache.clear()
            cfb.close()
        }
    }

    fun open(file: File): Deck {
        val cfb = Cfb(file)
        try {
            val doc = cfb.read("PowerPoint Document") ?: error("not a PowerPoint file")
            val pics = cfb.read("Pictures")
            // دليل الحفظ: نبدأ من آخر تعديل ونمشي للأقدم، والأحدث يغلب
            val persist = HashMap<Int, Int>()
            var editOff = cfb.read("Current User")?.let { cu -> recAt(cu, 0)?.let { i32(cu, it.start + 8) } } ?: -1
            if (recAt(doc, editOff)?.type != RT_USER_EDIT) {
                // احتياط: آخر سجل UserEditAtom في المجرى
                editOff = -1
                parseRecs(doc, 0, doc.size).forEach { if (it.type == RT_USER_EDIT) editOff = it.start - 8 }
            }
            var docRef = -1
            var guard = 0
            while (editOff >= 0 && guard++ < 1000) {
                val ue = recAt(doc, editOff) ?: break
                if (ue.type != RT_USER_EDIT) break
                if (docRef < 0) docRef = ue.i32(16)
                recAt(doc, ue.i32(12))?.takeIf { it.type == RT_PERSIST_DIR }?.let { pd ->
                    var o = 0
                    while (o + 4 <= pd.len) {
                        val e = pd.i32(o); o += 4
                        val id = e and 0xFFFFF; val n = e ushr 20
                        for (k in 0 until n) { if (o + 4 > pd.len) break; persist.putIfAbsent(id + k, pd.i32(o)); o += 4 }
                    }
                }
                val last = ue.i32(8)
                if (last <= 0 || last == editOff) break
                editOff = last
            }
            val docRec = persist[docRef]?.let { recAt(doc, it) }?.takeIf { it.type == RT_DOCUMENT }
                ?: parseRecs(doc, 0, doc.size).lastOrNull { it.type == RT_DOCUMENT }
                ?: error("no document record")
            val atom = docRec.kid(RT_DOCUMENT_ATOM)
            val w = (atom?.i32(0) ?: 5760) / MU
            val h = (atom?.i32(4) ?: 4320) / MU
            val env = docRec.kid(RT_ENVIRONMENT)
            val fonts = env?.kid(RT_FONT_COLLECTION)?.kidsOf(RT_FONT_ENTITY)?.map { fe ->
                val raw = String(fe.b, fe.start, min(64, fe.len), Charsets.UTF_16LE)
                raw.substringBefore('\u0000')
            } ?: emptyList()
            val dgg = docRec.kid(RT_DRAWING_GROUP)?.kid(F_DGG)
            // خصائص DggContainer هي افتراضيات «الأشكال الجديدة» في واجهة PowerPoint فقط،
            // ولا تُورَّث للأشكال المحفوظة (التي ترث افتراضيات المواصفات)، لذا لا نستعملها
            val defaultOpt = emptyMap<Int, Int>()
            val blips = dgg?.kid(F_BSTORE)?.kidsOf(F_BSE) ?: emptyList()
            val deck = Deck(cfb, doc, pics, w, h, fonts, defaultOpt, blips, env?.kidsOf(RT_MASTER_STYLE)?.firstOrNull(),
                atom?.takeIf { it.len >= 34 }?.u16(32) ?: 1)

            fun sheetFor(ref: Int, texts: List<TextBlock>): Sheet? =
                persist[ref]?.let { recAt(doc, it) }?.takeIf { it.type == RT_SLIDE || it.type == RT_MAIN_MASTER }?.let { Sheet(it, texts) }

            // القوالب (instance 1) ثم الشرائح (instance 0)
            docRec.kidsOf(RT_SLW_TEXT).forEach { lst ->
                val groups = ArrayList<Pair<Rec, ArrayList<TextBlock>>>()
                var curType = -1; var curText: String? = null; var curStyle: ByteArray? = null; var curRuler: ByteArray? = null
                fun flush() {
                    if (curText != null && groups.isNotEmpty()) groups.last().second.add(TextBlock(curType, curText!!, curStyle, curRuler))
                    curText = null; curStyle = null; curRuler = null
                }
                lst.kids().forEach { r ->
                    when (r.type) {
                        RT_SLIDE_PERSIST -> { flush(); groups.add(r to ArrayList()) }
                        RT_TEXT_HEADER -> { flush(); curType = r.i32(0) }
                        RT_TEXT_CHARS -> curText = String(r.b, r.start, r.len, Charsets.UTF_16LE)
                        RT_TEXT_BYTES -> curText = String(r.b, r.start, r.len, Charsets.ISO_8859_1)
                        RT_STYLE_TEXT -> curStyle = r.bytes()
                        RT_TEXT_RULER -> curRuler = r.bytes()
                    }
                }
                flush()
                for ((sp, texts) in groups) {
                    val sh = sheetFor(sp.i32(0), texts) ?: continue
                    if (lst.inst == 1) deck.masters[sp.i32(12)] = sh else if (lst.inst == 0) deck.slides.add(sh)
                }
            }
            // ربط كل شريحة بقالبها (وقالب العنوان بقالبه الرئيسي)
            fun link(s: Sheet) { if (s.parent == null && !s.isMain) s.parent = deck.masters[s.masterId] }
            deck.masters.values.forEach { link(it) }
            deck.slides.forEach { link(it) }
            return deck
        } catch (t: Throwable) {
            cfb.close()
            throw t
        }
    }

    /** يحوّل الملف كاملًا إلى PDF. يعيد عدد الصفحات. */
    fun convert(input: File, output: File, progress: (Int, Int) -> Unit = { _, _ -> }): Int {
        open(input).use { deck ->
            val doc = PdfDocument()
            try {
                var n = 0
                val pw = deck.widthPt.roundToInt().coerceAtLeast(1)
                val ph = deck.heightPt.roundToInt().coerceAtLeast(1)
                for (i in 0 until deck.slideCount) {
                    progress(i, deck.slideCount)
                    if (deck.slides[i].hidden) continue
                    val page = doc.startPage(PdfDocument.PageInfo.Builder(pw, ph, n + 1).create())
                    try { renderSlide(deck, i, page.canvas) } catch (t: Throwable) { }
                    doc.finishPage(page)
                    n++
                    deck.imgCache.values.forEach { it?.recycle() }
                    deck.imgCache.clear()
                }
                if (n == 0) return 0
                output.outputStream().use { doc.writeTo(it) }
                return n
            } finally {
                doc.close()
            }
        }
    }

    fun renderBitmap(deck: Deck, index: Int, scale: Float): Bitmap {
        val bmp = Bitmap.createBitmap((deck.widthPt * scale).roundToInt().coerceAtLeast(1), (deck.heightPt * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(scale, scale)
        renderSlide(deck, index, c)
        return bmp
    }

    // ================================================================== خصائص الأشكال (FOPT)

    private fun parseOpt(r: Rec): Pair<Map<Int, Int>, Map<Int, ByteArray>> {
        val simple = HashMap<Int, Int>()
        val complex = HashMap<Int, ByteArray>()
        val n = r.inst
        var data = r.start + n * 6
        for (i in 0 until n) {
            val o = r.start + i * 6
            if (o + 6 > r.end) break
            val id = u16(r.b, o)
            val pid = id and 0x3FFF
            val v = i32(r.b, o + 2)
            simple[pid] = v
            if (id and 0x8000 != 0 && v > 0) {
                var len = v
                // بعض البرامج (مثل LibreOffice) تحفظ طول المصفوفة دون ترويستها ذات الستة بايت
                if (pid in ARRAY_PROPS && data + 6 <= r.end) {
                    val n = u16(r.b, data); var es = u16(r.b, data + 4); if (es == 0xFFF0) es = 4
                    if (n * es == v && data + v + 6 <= r.end) len = v + 6
                }
                if (data + len <= r.end) complex[pid] = r.b.copyOfRange(data, data + len)
                data += len
            }
        }
        return simple to complex
    }

    /** خصائص الشكل بعد الدمج: افتراضيات المواصفات ← افتراضيات الملف ← الشكل. */
    private class Props(val v: Map<Int, Int>, val c: Map<Int, ByteArray>) {
        fun int(p: Int, d: Int) = v[p] ?: d
        fun has(p: Int) = v.containsKey(p)
        /** خاصية منطقية داخل مجموعة: bit هو موضع القيمة، والاستعمال في bit+16. */
        fun bool(group: Int, bit: Int, d: Boolean): Boolean {
            val g = v[group] ?: return d
            return if (g and (1 shl (bit + 16)) != 0) (g and (1 shl bit)) != 0 else d
        }
        fun fixed(p: Int, d: Float) = v[p]?.let { it / 65536f } ?: d
    }

    private fun mergeOpt(vararg layers: Map<Int, Int>): Map<Int, Int> {
        val out = HashMap<Int, Int>()
        for (l in layers) for ((k, v) in l) {
            if (k and 0x3F == 0x3F && out.containsKey(k)) {
                // دمج المجموعات المنطقية حسب بتات الاستعمال
                val use = (v ushr 16) and 0xFFFF
                val prev = out[k]!!
                val bits = (prev and use.inv() and 0xFFFF) or (v and use)
                out[k] = bits or ((((prev ushr 16) or use) and 0xFFFF) shl 16)
            } else out[k] = v
        }
        return out
    }

    // ================================================================== الرسم

    private class Ctx(
        val deck: Deck,
        val canvas: Canvas,
        val scheme: IntArray,
        val styles: Map<Int, Rec>,   // أنماط النص في القالب حسب النوع
        val texts: List<TextBlock>,
        val masterShapes: Map<Int, Rec>,
        /** رقم الشريحة كما يعرضه باوربوينت مكان حقل الرقم. */
        val number: Int = 1
    ) {
        /** داخل مجموعة معكوسة أفقيًا أو رأسيًا (لا كليهما). */
        var mirrored = false
    }

    private fun schemeOf(s: Sheet?): IntArray? {
        var cur = s
        while (cur != null) {
            if (!cur.followScheme || cur.isMain) {
                cur.rec.kidsOf(RT_COLOR_SCHEME).firstOrNull { it.inst == 1 }?.let { cs ->
                    return IntArray(8) { k -> Color.rgb(cs.b[cs.start + k * 4].toInt() and 0xFF, cs.b[cs.start + k * 4 + 1].toInt() and 0xFF, cs.b[cs.start + k * 4 + 2].toInt() and 0xFF) }
                }
            }
            cur = cur.parent
        }
        return null
    }

    private fun mainOf(s: Sheet): Sheet? {
        var cur: Sheet? = s
        while (cur != null && !cur.isMain) cur = cur.parent
        return cur
    }

    private fun renderSlide(deck: Deck, index: Int, canvas: Canvas) {
        val slide = deck.slides[index]
        val scheme = schemeOf(slide) ?: intArrayOf(Color.WHITE, Color.BLACK, Color.GRAY, Color.BLACK, 0xFFBBE0E3.toInt(), 0xFF333399.toInt(), 0xFF009999.toInt(), 0xFF99CC00.toInt())
        val main = mainOf(slide)
        val styles = HashMap<Int, Rec>()
        main?.rec?.kidsOf(RT_MASTER_STYLE)?.forEach { styles[it.inst] = it }
        // أشكال القوالب حسب المعرّف (للعناصر التي ترث من شكل في القالب)
        val masterShapes = HashMap<Int, Rec>()
        var m = slide.parent
        while (m != null) { m.dg?.let { collectShapes(it, masterShapes) }; m = m.parent }

        canvas.save()
        canvas.clipRect(0f, 0f, deck.widthPt, deck.heightPt)
        canvas.drawColor(Color.WHITE)
        // الخلفية
        var bgSheet: Sheet? = slide
        while (bgSheet != null && bgSheet.followBackground && bgSheet.parent != null) bgSheet = bgSheet.parent
        val bgShape = bgSheet?.dg?.kids()?.firstOrNull { it.type == F_SP }
        val ctxBase = Ctx(deck, canvas, scheme, styles, slide.texts, masterShapes, deck.firstNumber + index)
        if (bgShape != null) drawBackground(ctxBase, bgShape) else canvas.drawColor(scheme[0])
        // أشكال القوالب (بلا العناصر النائبة)
        val chain = ArrayList<Sheet>()
        var cur: Sheet = slide
        while (cur.followObjects && cur.parent != null) { cur = cur.parent!!; chain.add(0, cur) }
        for (ms in chain) {
            val mctx = Ctx(deck, canvas, scheme, styles, ms.texts, masterShapes, deck.firstNumber + index)
            ms.dg?.kid(F_SPGR)?.let { drawGroup(mctx, it, Matrix().apply { setScale(1f / MU, 1f / MU) }, master = true) }
        }
        slide.dg?.kid(F_SPGR)?.let { drawGroup(ctxBase, it, Matrix().apply { setScale(1f / MU, 1f / MU) }, master = false) }
        canvas.restore()
    }

    private fun collectShapes(r: Rec, out: HashMap<Int, Rec>) {
        for (k in r.kids()) when (k.type) {
            F_SP -> k.kid(F_FSP)?.let { out[it.i32(0)] = k }
            F_SPGR -> collectShapes(k, out)
        }
    }

    private class Shape(val sp: Rec) {
        val fsp = sp.kid(F_FSP)
        val type = fsp?.inst ?: 0
        val spid = fsp?.i32(0) ?: 0
        val flags = fsp?.i32(4) ?: 0
        val isGroup get() = flags and 0x1 != 0
        val deleted get() = flags and 0x8 != 0
        val flipH get() = flags and 0x40 != 0
        val flipV get() = flags and 0x80 != 0
        val isBackground get() = flags and 0x400 != 0
        val opt = sp.kid(F_OPT)?.let { parseOpt(it) }
        val tert = sp.kid(F_TERT_OPT)?.let { parseOpt(it) }
        val placeholder = sp.kid(F_CLIENT_DATA)?.kid(RT_PLACEHOLDER)
        fun anchor(): RectF? {
            sp.kid(F_CHILD_ANCHOR)?.let { a -> return RectF(a.i32(0).toFloat(), a.i32(4).toFloat(), a.i32(8).toFloat(), a.i32(12).toFloat()) }
            sp.kid(F_CLIENT_ANCHOR)?.let { a ->
                // ترتيب الحقول: أعلى، يسار، يمين، أسفل
                return if (a.len >= 16) RectF(a.i32(4).toFloat(), a.i32(0).toFloat(), a.i32(8).toFloat(), a.i32(12).toFloat())
                else RectF(a.s16(2).toFloat(), a.s16(0).toFloat(), a.s16(4).toFloat(), a.s16(6).toFloat())
            }
            return null
        }
    }

    private fun propsOf(ctx: Ctx, s: Shape): Props {
        val layers = ArrayList<Map<Int, Int>>()
        val cx = HashMap<Int, ByteArray>()
        layers.add(ctx.deck.defaultOpt)
        // شكل في القالب يرث منه (hspMaster)
        (s.opt?.first?.get(0x0301))?.let { id -> ctx.masterShapes[id]?.let { Shape(it) } }?.let { ms ->
            ms.opt?.let { layers.add(it.first); cx.putAll(it.second) }
        }
        s.opt?.let { layers.add(it.first); cx.putAll(it.second) }
        s.tert?.let { layers.add(it.first); cx.putAll(it.second) }
        return Props(mergeOpt(*layers.toTypedArray()), cx)
    }

    private fun drawGroup(ctx: Ctx, grp: Rec, m: Matrix, master: Boolean) {
        val items = grp.kids()
        // أول عنصر في المجموعة هو وصفها
        for ((i, k) in items.withIndex()) {
            if (k.type == F_SPGR) {
                val head = k.kids().firstOrNull { it.type == F_SP } ?: continue
                val hs = Shape(head)
                val fspgr = head.kid(F_FSPGR)
                val anchor = hs.anchor()
                val nm = Matrix(m)
                // دوران المجموعة وانعكاسها: نطبقهما على اللوحة حول مركز إطارها (بوحدات الإخراج)
                var rot = (hs.opt?.first?.get(0x0004) ?: 0) / 65536f
                rot = ((rot % 360f) + 360f) % 360f
                val a = anchor?.let { RectF(it) }
                if (a != null && ((rot >= 45f && rot < 135f) || (rot >= 225f && rot < 315f))) {
                    val cx = a.centerX(); val cy = a.centerY(); val hw = a.height() / 2; val hh = a.width() / 2
                    a.set(cx - hw, cy - hh, cx + hw, cy + hh)
                }
                if (fspgr != null && a != null) {
                    val src = RectF(fspgr.i32(0).toFloat(), fspgr.i32(4).toFloat(), fspgr.i32(8).toFloat(), fspgr.i32(12).toFloat())
                    if (src.width() != 0f && src.height() != 0f) {
                        val g = Matrix()
                        g.setRectToRect(src, a, Matrix.ScaleToFit.FILL)
                        nm.preConcat(g)
                    }
                }
                val turned = a != null && (rot != 0f || hs.flipH || hs.flipV)
                if (turned) {
                    val d = RectF(); m.mapRect(d, a!!)
                    ctx.canvas.save()
                    if (rot != 0f) ctx.canvas.rotate(rot, d.centerX(), d.centerY())
                    if (hs.flipH || hs.flipV) ctx.canvas.scale(if (hs.flipH) -1f else 1f, if (hs.flipV) -1f else 1f, d.centerX(), d.centerY())
                }
                val was = ctx.mirrored
                if (turned && hs.flipH != hs.flipV) ctx.mirrored = !was
                drawGroup(ctx, k, nm, master)
                ctx.mirrored = was
                if (turned) ctx.canvas.restore()
            } else if (k.type == F_SP) {
                if (i == 0) continue   // وصف المجموعة نفسها
                val s = Shape(k)
                if (s.deleted || s.isGroup || s.isBackground) continue
                if (master && s.placeholder != null) continue
                try { drawShape(ctx, s, m) } catch (t: Throwable) { }
            }
        }
    }

    private fun resolveColor(ctx: Ctx, raw: Int, p: Props?, fallback: Int = Color.BLACK): Int {
        val r = raw and 0xFF; val g = (raw ushr 8) and 0xFF; val b = (raw ushr 16) and 0xFF; val fl = (raw ushr 24) and 0xFF
        return when {
            fl and 0x08 != 0 -> ctx.scheme.getOrElse(r) { fallback }
            fl and 0x10 != 0 -> {
                // لون مشتق من لون التعبئة أو الخط مع تفتيح/تغميق
                val base = when (r) {
                    0xF0, 0xF7 -> p?.let { resolveColor(ctx, it.int(0x0181, 0xFFFFFF), null) } ?: fallback
                    0xF1, 0xF2, 0xF8 -> p?.let { resolveColor(ctx, it.int(0x01C0, 0), null) } ?: fallback
                    0xF5 -> p?.let { resolveColor(ctx, it.int(0x0183, 0xFFFFFF), null) } ?: fallback
                    else -> fallback
                }
                val fn = g and 0x0F
                val param = b / 255f
                when (fn) {
                    1 -> Color.rgb((Color.red(base) * param).roundToInt(), (Color.green(base) * param).roundToInt(), (Color.blue(base) * param).roundToInt())
                    2 -> Color.rgb((255 - (255 - Color.red(base)) * param).roundToInt(), (255 - (255 - Color.green(base)) * param).roundToInt(), (255 - (255 - Color.blue(base)) * param).roundToInt())
                    else -> base
                }
            }
            else -> Color.rgb(r, g, b)
        }
    }

    private fun withAlpha(c: Int, a: Float) = Color.argb((Color.alpha(c) * a.coerceIn(0f, 1f)).roundToInt(), Color.red(c), Color.green(c), Color.blue(c))

    /** تعبئة الشكل أو الخلفية. يعيد false إن لم تكن هناك تعبئة. */
    private fun paintFill(ctx: Ctx, p: Props, path: Path, bounds: RectF): Boolean {
        if (!p.bool(0x01BF, 4, true)) return false
        val c = ctx.canvas
        val col = withAlpha(resolveColor(ctx, p.int(0x0181, 0xFFFFFF), p, Color.WHITE), p.fixed(0x0182, 1f))
        val back = withAlpha(resolveColor(ctx, p.int(0x0183, 0xFFFFFF), p, Color.WHITE), p.fixed(0x0184, 1f))
        when (p.int(0x0180, 0)) {
            2, 3 -> {
                val bmp = blip(ctx.deck, p.int(0x0186, 0))
                if (bmp != null) {
                    if (p.int(0x0180, 0) == 2) {
                        val sh = BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
                            setLocalMatrix(Matrix().apply { setScale(0.75f, 0.75f); postTranslate(bounds.left, bounds.top) })
                        }
                        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { shader = sh })
                    } else {
                        c.save(); c.clipPath(path)
                        c.drawBitmap(bmp, null, bounds, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
                        c.restore()
                    }
                } else c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col })
            }
            4, 7, 8 -> {
                // تدرج خطي: الزاوية والتركيز (0: من اللون إلى الخلفي، 100: عكسه، 50: مرآة)
                val ang = p.fixed(0x018B, 0f)
                val focus = p.int(0x018C, 0)
                val (colors, pos) = when {
                    focus >= 100 || focus <= -100 -> intArrayOf(back, col) to floatArrayOf(0f, 1f)
                    focus == 0 -> intArrayOf(col, back) to floatArrayOf(0f, 1f)
                    focus > 0 -> intArrayOf(col, back, col) to floatArrayOf(0f, focus / 100f, 1f)
                    else -> intArrayOf(back, col, back) to floatArrayOf(0f, -focus / 100f, 1f)
                }
                // زاوية OfficeArt: 0 = من الأعلى للأسفل
                val a = ((ang + 90f) * PI / 180f).toFloat()
                val cx = bounds.centerX(); val cy = bounds.centerY()
                val half = max(0.5f, (abs(bounds.width() * cos(a)) + abs(bounds.height() * sin(a))) / 2f)
                c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(cx - cos(a) * half, cy - sin(a) * half, cx + cos(a) * half, cy + sin(a) * half, colors, pos, Shader.TileMode.CLAMP)
                })
            }
            5, 6 -> c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(bounds.centerX(), bounds.centerY(), max(1f, max(bounds.width(), bounds.height()) / 1.5f), back, col, Shader.TileMode.CLAMP)
            })
            9 -> c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ctx.scheme[0] })
            else -> c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col })
        }
        return true
    }

    private fun drawBackground(ctx: Ctx, sp: Rec) {
        val s = Shape(sp)
        val p = propsOf(ctx, s)
        val r = RectF(0f, 0f, ctx.deck.widthPt, ctx.deck.heightPt)
        ctx.canvas.drawColor(ctx.scheme[0])
        paintFill(ctx, p, Path().apply { addRect(r, Path.Direction.CW) }, r)
    }

    // أنواع الأشكال (MSOSPT) ← أسماء DrawingML
    private val SPT = mapOf(
        1 to "rect", 2 to "roundRect", 3 to "ellipse", 4 to "diamond", 5 to "triangle", 6 to "rtTriangle", 7 to "parallelogram",
        8 to "trapezoid", 9 to "hexagon", 10 to "octagon", 11 to "plus", 12 to "star5", 13 to "rightArrow", 14 to "rightArrow",
        15 to "homePlate", 16 to "rect", 19 to "arc", 20 to "line", 21 to "roundRect", 22 to "can", 23 to "donut",
        32 to "straightConnector1", 33 to "bentConnector2", 34 to "bentConnector3", 35 to "bentConnector3", 36 to "bentConnector3",
        37 to "curvedConnector3", 38 to "curvedConnector3", 39 to "curvedConnector3", 40 to "curvedConnector3",
        41 to "rect", 42 to "rect", 43 to "rect", 44 to "rect", 45 to "rect", 46 to "rect", 47 to "rect", 48 to "rect", 49 to "rect",
        51 to "wedgeRoundRectCallout", 52 to "wedgeRectCallout", 53 to "wedgeRectCallout", 55 to "chevron", 56 to "regularPentagon",
        61 to "wedgeRectCallout", 62 to "wedgeRoundRectCallout", 63 to "wedgeEllipseCallout", 65 to "rect",
        66 to "leftArrow", 67 to "downArrow", 68 to "upArrow", 69 to "rightArrow", 70 to "upArrow", 74 to "ellipse", 75 to "rect",
        84 to "rect", 85 to "leftBracket", 86 to "rightBracket", 87 to "leftBrace", 88 to "rightBrace", 92 to "star6", 93 to "rightArrow", 94 to "rightArrow", 98 to "roundRect", 106 to "cloudCallout",
        109 to "flowChartProcess", 110 to "flowChartDecision", 111 to "flowChartInputOutput", 112 to "flowChartPredefinedProcess",
        113 to "rect", 114 to "rect", 115 to "rect", 116 to "roundRect", 117 to "hexagon", 118 to "rect", 119 to "trapezoid",
        120 to "ellipse", 121 to "rect", 122 to "rect", 123 to "ellipse", 124 to "ellipse", 127 to "triangle", 128 to "triangle",
        130 to "rect", 132 to "can", 133 to "can", 134 to "rect", 135 to "roundRect",
        176 to "flowChartAlternateProcess", 185 to "bracketPair", 186 to "bracePair", 177 to "homePlate", 183 to "star6", 184 to "ellipse", 187 to "star4", 202 to "rect"
    )

    /** قيم التعديل في ppt (من 21600) ← قيم DrawingML (من 100000). */
    private fun adjFor(prst: String, p: Props, w: Float, h: Float): Map<String, Float> {
        val v = p.v[0x0147] ?: return emptyMap()
        val ss = min(w, h).coerceAtLeast(0.01f)
        return when (prst) {
            "roundRect" -> mapOf("adj" to v / 21600f * 100000f)
            "triangle" -> mapOf("adj" to v / 21600f * 100000f)
            "parallelogram", "hexagon", "trapezoid", "octagon" -> mapOf("adj" to v / 21600f * 100000f * w / ss)
            "chevron", "homePlate" -> mapOf("adj" to (21600 - v) / 21600f * 100000f * w / ss)
            "plus", "can", "donut" -> mapOf("adj" to v / 21600f * 100000f)
            "rightArrow", "leftArrow" -> mapOf("adj2" to (if (prst == "rightArrow") 21600 - v else v) / 21600f * 100000f * w / ss) +
                (p.v[0x0148]?.let { mapOf("adj1" to (21600 - 2 * it) / 21600f * 100000f) } ?: emptyMap())
            "leftBracket", "rightBracket" -> mapOf("adj" to v / 21600f * 100000f * h / ss)
            "leftBrace", "rightBrace" -> mapOf("adj1" to v / 21600f * 100000f * h / ss) +
                (p.v[0x0148]?.let { mapOf("adj2" to it / 21600f * 100000f) } ?: emptyMap())
            "bracketPair", "bracePair" -> mapOf("adj" to v / 21600f * 100000f)
            "upArrow", "downArrow" -> mapOf("adj2" to (if (prst == "downArrow") 21600 - v else v) / 21600f * 100000f * h / ss) +
                (p.v[0x0148]?.let { mapOf("adj1" to (21600 - 2 * it) / 21600f * 100000f) } ?: emptyMap())
            // رأس ذيل الفقاعة بإحداثيات الشكل (0..21600)، وفي DrawingML نسبةً للمركز
            "wedgeRectCallout", "wedgeRoundRectCallout", "wedgeEllipseCallout" -> mapOf(
                "adj1" to (v - 10800) / 21600f * 100000f,
                "adj2" to ((p.v[0x0148] ?: 25920) - 10800) / 21600f * 100000f
            )
            else -> emptyMap()
        }
    }

    /** هندسة حرة (pVertices + pSegmentInfo). */
    private val ARRAY_PROPS = setOf(0x0145, 0x0146, 0x0151, 0x0152, 0x0155, 0x0156, 0x0157, 0x0197, 0x01CF)

    private fun arrayItems(b: ByteArray): List<Int> /* إزاحات العناصر */ {
        if (b.size < 6) return emptyList()
        val n = u16(b, 0); var sz = u16(b, 4); if (sz == 0xFFF0) sz = 4
        if (sz <= 0) return emptyList()
        return (0 until n).map { 6 + it * sz }.filter { it + sz <= b.size }
    }

    /** يحسب معادلات الدليل (pGuides) للأشكال المخصصة. */
    private fun guides(p: Props, gw: Float, gh: Float, gl: Float, gt: Float, spt: Int = 0): FloatArray {
        val g = p.c[0x0156] ?: return FloatArray(0)
        val offs = arrayItems(g)
        val out = FloatArray(offs.size)
        fun ref(v: Int): Float = when (v) {
            0x0140 -> gl + gw / 2; 0x0141 -> gt + gh / 2
            0x0142 -> gw; 0x0143 -> gh
            in 0x0147..0x0150 -> p.int(v, defaultAdjust(spt, v - 0x0147)).toFloat()
            in 0x0400..0x047F -> out.getOrElse(v - 0x0400) { 0f }
            else -> 0f
        }
        fun ang(v: Float) = Math.toRadians((if (abs(v) > 720f) v / 65536f else v).toDouble())
        for ((i, o) in offs.withIndex()) {
            val f = u16(g, o)
            val a = if (f and 0x2000 != 0) ref(u16(g, o + 2)) else s16(g, o + 2).toFloat()
            val b = if (f and 0x4000 != 0) ref(u16(g, o + 4)) else s16(g, o + 4).toFloat()
            val c = if (f and 0x8000 != 0) ref(u16(g, o + 6)) else s16(g, o + 6).toFloat()
            out[i] = when (f and 0x1FFF) {
                0 -> a + b - c
                1 -> if (c == 0f) 0f else a * b / c
                2 -> (a + b) / 2
                3 -> abs(a)
                4 -> min(a, b)
                5 -> max(a, b)
                6 -> if (a > 0) b else c
                7 -> sqrt(a * a + b * b + c * c)
                8 -> (Math.toDegrees(atan2(b.toDouble(), a.toDouble())) * 65536).toFloat()
                9 -> (a * sin(ang(b))).toFloat()
                10 -> (a * cos(ang(b))).toFloat()
                11 -> (a * cos(atan2(c.toDouble(), b.toDouble()))).toFloat()
                12 -> (a * sin(atan2(c.toDouble(), b.toDouble()))).toFloat()
                13 -> sqrt(abs(a))
                14 -> a + b * 65536 - c * 65536
                15 -> if (b == 0f) 0f else c * sqrt(max(0f, 1 - (a / b) * (a / b)))
                16 -> (a * tan(ang(b))).toFloat()
                else -> 0f
            }
        }
        return out
    }

    /** القيم الافتراضية لمعاملات الضبط حين لا يخزنها الملف (للأشكال التي تُحفظ معادلاتها). */
    private fun defaultAdjust(spt: Int, i: Int): Int = when (spt) {
        100 -> if (i == 0) -90 * 65536 else 0          // قوس: من -90° إلى 0°
        19 -> if (i == 0) 180 * 65536 else if (i == 1) 5400 else 0  // قوس مصمت
        else -> 0
    }

    private fun freeform(p: Props, w: Float, h: Float, spt: Int = 0): Freeform? {
        val verts = p.c[0x0145] ?: return null
        val segs = p.c[0x0146]
        var gl = p.int(0x0140, 0).toFloat(); var gt = p.int(0x0141, 0).toFloat()
        var gr = p.int(0x0142, 21600).toFloat(); var gb = p.int(0x0143, 21600).toFloat()
        // LibreOffice يكتب إطاراً صفرياً ويستعمل أبعاد الشكل بوحدة 1/100 مم
        if (gr <= gl) { gl = 0f; gr = w * 2540f / 72f }
        if (gb <= gt) { gt = 0f; gb = h * 2540f / 72f }
        val gd = guides(p, gr - gl, gb - gt, gl, gt, spt)
        var vsz = u16(verts, 4); if (vsz == 0xFFF0) vsz = 4
        fun v32(x: Int): Float = if (x and 0x80000000.toInt() != 0) gd.getOrElse(x and 0xFFFF) { 0f } else x.toFloat()
        val pts = arrayItems(verts).map { o ->
            if (vsz == 4) s16(verts, o).toFloat() to s16(verts, o + 2).toFloat()
            else v32(i32(verts, o)) to v32(i32(verts, o + 4))
        }
        if (pts.isEmpty()) return null
        val sx = w / (gr - gl); val sy = h / (gb - gt)
        fun X(i: Int) = (pts[i.coerceIn(0, pts.size - 1)].first - gl) * sx
        fun Y(i: Int) = (pts[i.coerceIn(0, pts.size - 1)].second - gt) * sy
        val fillP = Path(); val strokeP = Path()
        if (segs == null) {
            fillP.moveTo(X(0), Y(0)); for (i in 1 until pts.size) fillP.lineTo(X(i), Y(i))
            strokeP.addPath(fillP)
            return Freeform(fillP, strokeP)
        }
        var cur = Path(); var noFill = false; var noLine = false
        var lx = 0f; var ly = 0f   // الموضع الحالي
        fun commit() {
            if (!cur.isEmpty) { if (!noFill) fillP.addPath(cur); if (!noLine) strokeP.addPath(cur) }
            cur = Path(); noFill = false; noLine = false
        }
        fun pt(i: Int) = if (i < pts.size) X(i) to Y(i) else lx to ly
        fun lineTo(i: Int) { if (i < pts.size) { cur.lineTo(X(i), Y(i)); lx = X(i); ly = Y(i) } }
        /** قوس داخل مستطيل (نقطتان) من نقطة بداية إلى نهاية؛ cw = مع عقارب الساعة. */
        fun arc(i: Int, cw: Boolean, connect: Boolean) {
            val (x1, y1) = pt(i); val (x2, y2) = pt(i + 1); val (sx0, sy0) = pt(i + 2); val (ex, ey) = pt(i + 3)
            val box = RectF(min(x1, x2), min(y1, y2), max(x1, x2), max(y1, y2))
            if (box.width() < 0.01f || box.height() < 0.01f) { if (connect) cur.lineTo(ex, ey) else cur.moveTo(ex, ey); lx = ex; ly = ey; return }
            fun angle(x: Float, y: Float) = Math.toDegrees(atan2(((y - box.centerY()) / box.height()).toDouble(), ((x - box.centerX()) / box.width()).toDouble())).toFloat()
            val a1 = angle(sx0, sy0); var sw = angle(ex, ey) - a1
            if (cw) { while (sw <= 0f) sw += 360f } else { while (sw >= 0f) sw -= 360f }
            if (!connect) cur.moveTo(sx0, sy0)
            cur.arcTo(box, a1, sw, false)
            lx = ex; ly = ey
        }
        var k = 0
        for (o in arrayItems(segs)) {
            val seg = u16(segs, o)
            val kind = seg ushr 13
            val cnt = (seg and 0x1FFF).coerceAtLeast(1)
            when (kind) {
                0 -> repeat(cnt) { lineTo(k); k++ }
                1 -> repeat(cnt) {
                    if (k + 2 < pts.size) { cur.cubicTo(X(k), Y(k), X(k + 1), Y(k + 1), X(k + 2), Y(k + 2)); lx = X(k + 2); ly = Y(k + 2) }
                    k += 3
                }
                2 -> { commit(); if (k < pts.size) { cur.moveTo(X(k), Y(k)); lx = X(k); ly = Y(k) }; k++ }
                3 -> cur.close()
                4 -> commit()
                5 -> { // رموز الهروب
                    val esc = (seg ushr 8) and 0x1F
                    val n = seg and 0xFF   // عدد النقاط المستعملة
                    when (esc) {
                        3, 5 -> { var j = 0; while (j + 4 <= n) { arc(k, esc == 5, true); k += 4; j += 4 } }
                        4, 6 -> { var j = 0; while (j + 4 <= n) { arc(k, esc == 6, false); k += 4; j += 4 } }
                        1, 2 -> { // قطع ناقص بالزوايا: مركز، حجم، زاويتان
                            var j = 0
                            while (j + 3 <= n) {
                                val (cx, cy) = pt(k); val w2 = pts.getOrNull(k + 1)?.first?.times(sx) ?: 0f; val h2 = pts.getOrNull(k + 1)?.second?.times(sy) ?: 0f
                                val st = (pts.getOrNull(k + 2)?.first ?: 0f) / 65536f; val sw = (pts.getOrNull(k + 2)?.second ?: 0f) / 65536f
                                val box = RectF(cx - w2, cy - h2, cx + w2, cy + h2)
                                if (esc == 2) cur.arcTo(box, -st, -sw, true) else cur.arcTo(box, -st, -sw, false)
                                k += 3; j += 3
                            }
                        }
                        7, 8 -> { // ربع قطع ناقص بين النقطة الحالية والتالية
                            var xq = esc == 7
                            repeat(n) {
                                if (k < pts.size) {
                                    val ex = X(k); val ey = Y(k)
                                    if (xq) cur.quadTo(ex, ly, ex, ey) else cur.quadTo(lx, ey, ex, ey)
                                    lx = ex; ly = ey
                                }
                                k++; xq = !xq
                            }
                        }
                        9 -> { var j = 0; while (j + 2 <= n) { if (k + 1 < pts.size) { cur.quadTo(X(k), Y(k), X(k + 1), Y(k + 1)); lx = X(k + 1); ly = Y(k + 1) }; k += 2; j += 2 } }
                        0x0A -> noFill = true
                        0x0B -> noLine = true
                        else -> k += n
                    }
                }
                else -> {}
            }
        }
        commit()
        return Freeform(fillP, strokeP)
    }

    private class Freeform(val fill: Path, val stroke: Path)

    private fun drawShape(ctx: Ctx, s: Shape, m: Matrix) {
        val a0 = s.anchor() ?: s.opt?.first?.get(0x0301)?.let { ctx.masterShapes[it] }?.let { Shape(it).anchor() } ?: return
        val r = RectF(); m.mapRect(r, a0)
        val p = propsOf(ctx, s)
        val c = ctx.canvas
        var rot = p.fixed(0x0004, 0f).let { if (s.flipH != s.flipV) -it else it }
        rot = ((rot % 360f) + 360f) % 360f
        // في ppt يُخزن إطار الأشكال المدارة بين 45 و135 درجة (أو 225 و315) مقلوب الأبعاد
        if ((rot >= 45f && rot < 135f) || (rot >= 225f && rot < 315f)) {
            val cx = r.centerX(); val cy = r.centerY(); val hw = r.height() / 2; val hh = r.width() / 2
            r.set(cx - hw, cy - hh, cx + hw, cy + hh)
        }
        val w = r.width(); val h = r.height()
        c.save()
        if (rot != 0f) c.rotate(rot, r.centerX(), r.centerY())
        if (s.flipH || s.flipV) c.scale(if (s.flipH) -1f else 1f, if (s.flipV) -1f else 1f, r.centerX(), r.centerY())

        val prst = SPT[s.type] ?: "rect"
        val isLine = prst == "line" || prst.contains("Connector") || PptxConverter.isOpenPreset(prst)
        val ff = (if (s.type == 0 || p.c.containsKey(0x0145)) freeform(p, w, h, s.type) else null)
            ?.takeIf { fp ->
                // شكل حر بمعادلات دليل خرج كثيراً عن إطاره = معادلات لم نفهمها؛ نرجع للشكل القياسي
                if (!p.c.containsKey(0x0156) || (p.int(0x0142, 21600) > 0 && p.int(0x0143, 21600) > 0)) return@takeIf true
                val b = RectF(); val b2 = RectF(); fp.fill.computeBounds(b, true); fp.stroke.computeBounds(b2, true)
                if (!fp.stroke.isEmpty) { if (fp.fill.isEmpty) b.set(b2) else b.union(b2) }
                val tx = max(w, 1f) * 0.15f; val ty = max(h, 1f) * 0.15f
                b.left >= -tx && b.top >= -ty && b.right <= w + tx && b.bottom <= h + ty
            }
        val path: Path = ff?.fill ?: PptxConverter.presetPath(prst, adjFor(prst, p, w, h), w, h)
        val strokePath: Path = ff?.stroke ?: path
        path.offset(r.left, r.top)
        if (strokePath !== path) strokePath.offset(r.left, r.top)

        // الظل
        if (p.bool(0x023F, 1, false) && !isLine) {
            val sc = withAlpha(resolveColor(ctx, p.int(0x0201, 0x808080), p), p.fixed(0x0204, 1f))
            c.save(); c.translate(p.int(0x0205, 25400) / EMU, p.int(0x0206, 25400) / EMU)
            c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = sc })
            c.restore()
        }
        // الصورة
        val pib = p.int(0x0104, 0)
        if (pib > 0) {
            val bmp = blip(ctx.deck, pib)
            if (bmp != null) {
                val ct = p.fixed(0x0100, 0f); val cb = p.fixed(0x0101, 0f); val cl = p.fixed(0x0102, 0f); val cr = p.fixed(0x0103, 0f)
                val src = Rect((bmp.width * cl).roundToInt(), (bmp.height * ct).roundToInt(), (bmp.width * (1 - cr)).roundToInt(), (bmp.height * (1 - cb)).roundToInt())
                c.save(); c.clipPath(path)
                if (src.width() > 0 && src.height() > 0) c.drawBitmap(bmp, src, r, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
                c.restore()
            }
        } else if (!isLine && s.type != 202 || p.bool(0x01BF, 4, false) && p.has(0x01BF)) {
            if (!isLine) paintFill(ctx, p, path, r)
        }
        // الخط
        // الصور لا ترث إطار الخط من افتراضيات الملف؛ تأخذه فقط إن حدده الشكل نفسه
        val ownLine = s.opt?.first?.get(0x01FF)
        val lineOn = if (pib != 0 && !isLine) ownLine != null && Props(mapOf(0x01FF to ownLine), emptyMap()).bool(0x01FF, 3, false)
        else p.bool(0x01FF, 3, s.type != 202 && pib == 0 || isLine)
        if (lineOn) {
            val lw = max(p.int(0x01CB, 9525) / EMU, 0.25f)
            val lc = withAlpha(resolveColor(ctx, p.int(0x01C0, 0), p), p.fixed(0x01C1, 1f))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; color = lc; strokeWidth = lw; strokeJoin = Paint.Join.ROUND
                when (p.int(0x01CE, 0)) {
                    1, 6, 7 -> pathEffect = android.graphics.DashPathEffect(floatArrayOf(lw * 4, lw * 3), 0f)
                    2, 5 -> pathEffect = android.graphics.DashPathEffect(floatArrayOf(lw, lw * 2), 0f)
                    3, 4, 8, 9, 10 -> pathEffect = android.graphics.DashPathEffect(floatArrayOf(lw * 4, lw * 2, lw, lw * 2), 0f)
                }
            }
            c.drawPath(strokePath, paint)
            if (isLine) {
                val (x0, y0, x1, y1) = listOf(r.left, r.top, r.right, r.bottom)
                arrow(c, p.int(0x01D0, 0), x1, y1, x0, y0, lw, lc)
                arrow(c, p.int(0x01D1, 0), x0, y0, x1, y1, lw, lc)
            }
        }
        // النص
        // انعكاس الشكل لا يعكس كلامه: باوربوينت يعرضه مقروءًا (والمقلوب رأسيًا يدور نصف دورة)
        if ((s.flipH != s.flipV) != ctx.mirrored) c.scale(-1f, 1f, r.centerX(), r.centerY())
        textOf(ctx, s)?.let { tb -> drawText(ctx, tb, s, p, r, prst) }
        c.restore()
    }

    private fun arrow(c: Canvas, kind: Int, fx: Float, fy: Float, tx: Float, ty: Float, lw: Float, col: Int) {
        if (kind == 0) return
        val len = max(lw * 3f, 4f)
        val ang = kotlin.math.atan2(ty - fy, tx - fx)
        val p = Path()
        p.moveTo(tx, ty)
        p.lineTo(tx - len * cos(ang - 0.45f), ty - len * sin(ang - 0.45f))
        p.lineTo(tx - len * cos(ang + 0.45f), ty - len * sin(ang + 0.45f))
        p.close()
        c.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col })
    }

    // ================================================================== الصور

    private fun blip(deck: Deck, pib: Int): Bitmap? = deck.imgCache.getOrPut(pib) {
        try {
            val bse = deck.blips.getOrNull(pib - 1) ?: return@getOrPut null
            val cbName = bse.b[bse.start + 33].toInt() and 0xFF
            val embedded = bse.start + 36 + cbName
            val rec: Rec? = if (embedded + 8 <= bse.end) recAt(bse.b, embedded)
            else deck.pictures?.let { recAt(it, bse.i32(28)) }
            rec?.let { decodeBlip(it) }
        } catch (t: Throwable) {
            null
        }
    }

    private fun decodeBlip(r: Rec): Bitmap? {
        if (r.type == 0xF01A || r.type == 0xF01B) return decodeMetaBlip(r)
        val (base, isBitmap) = when (r.type) {
            0xF01D -> (if (r.inst == 0x46A || r.inst == 0x46B) 0x46A else 0x6E2) to true   // JPEG
            0xF01E -> 0x6E0 to true    // PNG
            0xF01F -> 0x7A8 to true    // DIB
            0xF029 -> 0x6E4 to true    // TIFF
            else -> return null        // EMF/WMF/PICT غير مدعومة
        }
        if (!isBitmap) return null
        val uids = if (r.inst == base + 1) 32 else 16
        val off = r.start + uids + 1
        if (off >= r.end) return null
        var data = r.b.copyOfRange(off, r.end)
        if (r.type == 0xF01F) data = dibToBmp(data) ?: return null
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, o)
        if (o.outWidth <= 0) return null
        var sample = 1
        while (o.outWidth / sample > 2400 || o.outHeight / sample > 2400) sample *= 2
        return BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    /** صور EMF / WMF: ترويسة 34 بايت ثم بيانات مضغوطة بـ deflate غالباً. */
    private fun decodeMetaBlip(r: Rec): Bitmap? {
        val base = if (r.type == 0xF01A) 0x3D4 else 0x216
        val h = r.start + if (r.inst == base + 1) 32 else 16
        if (h + 34 > r.end) return null
        val size = i32(r.b, h)
        val bounds = RectF(i32(r.b, h + 4).toFloat(), i32(r.b, h + 8).toFloat(), i32(r.b, h + 12).toFloat(), i32(r.b, h + 16).toFloat())
        val compressed = (r.b[h + 32].toInt() and 0xFF) == 0
        val raw = r.b.copyOfRange(h + 34, r.end)
        val data = if (compressed) {
            val inf = java.util.zip.Inflater()
            try {
                inf.setInput(raw)
                val out = ByteArray(size.coerceIn(0, 64 shl 20))
                var n = 0
                while (n < out.size && !inf.finished()) { val k = inf.inflate(out, n, out.size - n); if (k == 0 && (inf.needsInput() || inf.needsDictionary())) break; n += k }
                out.copyOf(n)
            } finally { inf.end() }
        } else raw
        return Metafile.toBitmap(data, 1600, if (bounds.width() > 0 && bounds.height() > 0) bounds else null)
    }

    /** DIB بلا ترويسة ملف ← BMP كامل يفهمه BitmapFactory. */
    private fun dibToBmp(dib: ByteArray): ByteArray? {
        if (dib.size < 40) return null
        val hs = i32(dib, 0)
        val bits = u16(dib, 14)
        val comp = i32(dib, 16)
        var colors = i32(dib, 32)
        if (colors == 0 && bits <= 8) colors = 1 shl bits
        val extra = if (comp == 3 && hs == 40) 12 else 0
        val offset = 14 + hs + extra + colors * 4
        val out = ByteArray(14 + dib.size)
        out[0] = 'B'.code.toByte(); out[1] = 'M'.code.toByte()
        fun put32(o: Int, v: Int) { out[o] = v.toByte(); out[o + 1] = (v shr 8).toByte(); out[o + 2] = (v shr 16).toByte(); out[o + 3] = (v shr 24).toByte() }
        put32(2, out.size); put32(10, offset)
        System.arraycopy(dib, 0, out, 14, dib.size)
        return out
    }

    // ================================================================== النص

    private fun textOf(ctx: Ctx, s: Shape): TextBlock? {
        val tb = s.sp.kid(F_TEXTBOX) ?: return null
        var type = 4; var text: String? = null; var style: ByteArray? = null; var ruler: ByteArray? = null
        // امتداد PowerPoint 2000 (___PPT9) في ClientData: الترقيم التلقائي (1. 2. 3. …)
        val pp9 = pp9Of(s.sp.kid(F_CLIENT_DATA))
        val numberAt = tb.kids().filter { it.type == RT_SLIDE_NUMBER && it.len >= 4 }.map { it.i32(0) }
        for (r in tb.kids()) when (r.type) {
            RT_TEXT_RULER -> ruler = r.bytes()
            RT_TEXT_HEADER -> type = r.i32(0)
            RT_TEXT_CHARS -> text = String(r.b, r.start, r.len, Charsets.UTF_16LE)
            RT_TEXT_BYTES -> text = String(r.b, r.start, r.len, Charsets.ISO_8859_1)
            RT_STYLE_TEXT -> style = r.bytes()
            RT_OUTLINE_REF -> return ctx.texts.getOrNull(r.i32(0))?.let { t -> if (pp9 != null && t.pp9 == null) TextBlock(t.type, t.text, t.style, t.ruler, pp9) else t }
        }
        // حقل رقم الشريحة محفوظ نجمة، ومكانه سجل منفصل
        for (at in numberAt.sortedDescending()) text = text?.let { if (it.getOrNull(at) == '*') it.replaceRange(at, at + 1, ctx.number.toString()) else it }
        return text?.let { TextBlock(type, it, style, ruler, pp9) }
    }

    /** StyleTextProp9Atom من ProgTags ← ProgBinaryTag باسم ___PPT9. */
    private fun pp9Of(cd: Rec?): ByteArray? {
        val tags = cd?.kid(0x1388) ?: return null
        for (bt in tags.kidsOf(0x138A)) {
            val name = bt.kid(0x0FBA)?.let { String(it.b, it.start, it.len, Charsets.UTF_16LE) } ?: continue
            if (name != "___PPT9") continue
            // BinaryTagData ليست حاوية في ترويستها لكنها تضم سجلات
            val d = bt.kid(0x138B) ?: continue
            return parseRecs(d.b, d.start, d.end).firstOrNull { it.type == 0x0FAC }?.bytes()
        }
        return null
    }

    /** ترقيم تلقائي: (له ترقيم، النمط، رقم البداية) لكل سجل في StyleTextProp9Atom. */
    /** null = غير محدد في السجل، يُورث من الفقرة المرقّمة السابقة في المستوى نفسه. */
    private class AutoNum(val on: Boolean?, val scheme: Int?, val start: Int?)

    private fun parsePp9(b: ByteArray): List<AutoNum> {
        val out = ArrayList<AutoNum>()
        var o = 0
        try {
            while (o + 12 <= b.size) {
                val m = i32(b, o); o += 4
                var on: Boolean? = null; var scheme: Int? = null; var startAt: Int? = null
                if (m and (1 shl 23) != 0) o += 2
                // البت 25: هل للفقرة ترقيم تلقائي، والبت 24: نمط الترقيم ورقم البداية
                if (m and (1 shl 25) != 0) { on = u16(b, o) != 0; o += 2 }
                if (m and (1 shl 24) != 0) { scheme = u16(b, o); startAt = s16(b, o + 2); o += 4 }
                val cm = i32(b, o); o += 4
                if (cm and (1 shl 20) != 0) o += 4
                val si = i32(b, o); o += 4
                for (bitN in listOf(0, 1, 2, 6)) if (si and (1 shl bitN) != 0) o += 2
                if (si and (1 shl 9) != 0) { val n = i32(b, o); o += 4 + 4 * n }
                out.add(AutoNum(on, scheme, startAt?.let { max(1, it) }))
            }
        } catch (t: Throwable) {
        }
        return out
    }

    private fun autoNumLabel(scheme: Int, n: Int): String {
        fun roman(v: Int): String {
            val vals = intArrayOf(1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1)
            val syms = arrayOf("m", "cm", "d", "cd", "c", "xc", "l", "xl", "x", "ix", "v", "iv", "i")
            var x = v; val sb = StringBuilder()
            for (k in vals.indices) while (x >= vals[k]) { sb.append(syms[k]); x -= vals[k] }
            return sb.toString()
        }
        fun alpha(v: Int): String { var x = v; val sb = StringBuilder(); while (x > 0) { x--; sb.insert(0, ('a' + x % 26)); x /= 26 }; return sb.toString() }
        return when (scheme) {
            0 -> alpha(n) + "."
            1 -> alpha(n).uppercase() + "."
            2 -> "$n)"
            4 -> "(" + roman(n) + ")"
            5 -> roman(n) + ")"
            6 -> roman(n) + "."
            7 -> roman(n).uppercase() + "."
            8 -> "(" + alpha(n) + ")"
            9 -> alpha(n) + ")"
            10 -> "(" + alpha(n).uppercase() + ")"
            11 -> alpha(n).uppercase() + ")"
            12 -> "($n)"
            13 -> "$n"
            else -> "$n."
        }
    }

    /** خصائص الفقرة (TextPFException). */
    private class PF {
        var bulletOn: Boolean? = null; var bulletHasFont: Boolean? = null; var bulletHasColor: Boolean? = null; var bulletHasSize: Boolean? = null
        var bulletChar: Int? = null; var bulletFont: Int? = null; var bulletSize: Int? = null; var bulletColor: Int? = null
        var align: Int? = null; var lineSpacing: Int? = null; var spaceBefore: Int? = null; var spaceAfter: Int? = null
        var leftMargin: Int? = null; var indent: Int? = null; var rtl: Boolean? = null
        fun over(o: PF?): PF {
            if (o == null) return this
            val r = PF()
            fun <X> pick(a: X?, b: X?) = b ?: a
            r.bulletOn = pick(bulletOn, o.bulletOn); r.bulletHasFont = pick(bulletHasFont, o.bulletHasFont)
            r.bulletHasColor = pick(bulletHasColor, o.bulletHasColor); r.bulletHasSize = pick(bulletHasSize, o.bulletHasSize)
            r.bulletChar = pick(bulletChar, o.bulletChar); r.bulletFont = pick(bulletFont, o.bulletFont)
            r.bulletSize = pick(bulletSize, o.bulletSize); r.bulletColor = pick(bulletColor, o.bulletColor)
            r.align = pick(align, o.align); r.lineSpacing = pick(lineSpacing, o.lineSpacing)
            r.spaceBefore = pick(spaceBefore, o.spaceBefore); r.spaceAfter = pick(spaceAfter, o.spaceAfter)
            r.leftMargin = pick(leftMargin, o.leftMargin); r.indent = pick(indent, o.indent); r.rtl = pick(rtl, o.rtl)
            return r
        }
    }

    /** خصائص الحروف (TextCFException). */
    private class CF {
        var bold: Boolean? = null; var italic: Boolean? = null; var underline: Boolean? = null
        var font: Int? = null; var size: Int? = null; var color: Int? = null; var position: Int? = null
        var symFont: Int? = null
        /** فهرس سجل StyleTextProp9 (الترقيم التلقائي). */
        var pp9rt: Int? = null
        fun over(o: CF?): CF {
            if (o == null) return this
            val r = CF()
            r.bold = o.bold ?: bold; r.italic = o.italic ?: italic; r.underline = o.underline ?: underline
            r.symFont = o.symFont ?: symFont; r.pp9rt = o.pp9rt ?: pp9rt
            r.font = o.font ?: font; r.size = o.size ?: size; r.color = o.color ?: color; r.position = o.position ?: position
            return r
        }
    }

    /** يقرأ TextPFException ويعيد الموضع بعده. */
    private fun readPF(b: ByteArray, o0: Int, pf: PF): Int {
        var o = o0
        val m = i32(b, o); o += 4
        fun bit(n: Int) = m and (1 shl n) != 0
        if (bit(0) || bit(1) || bit(2) || bit(3)) {
            val f = u16(b, o); o += 2
            if (bit(0)) pf.bulletOn = f and 0x1 != 0
            if (bit(1)) pf.bulletHasFont = f and 0x2 != 0
            if (bit(2)) pf.bulletHasColor = f and 0x4 != 0
            if (bit(3)) pf.bulletHasSize = f and 0x8 != 0
        }
        if (bit(7)) { pf.bulletChar = u16(b, o); o += 2 }
        if (bit(4)) { pf.bulletFont = u16(b, o); o += 2 }
        if (bit(6)) { pf.bulletSize = s16(b, o); o += 2 }
        if (bit(5)) { pf.bulletColor = i32(b, o); o += 4 }
        if (bit(11)) { pf.align = u16(b, o); o += 2 }
        if (bit(12)) { pf.lineSpacing = s16(b, o); o += 2 }
        if (bit(13)) { pf.spaceBefore = s16(b, o); o += 2 }
        if (bit(14)) { pf.spaceAfter = s16(b, o); o += 2 }
        if (bit(8)) { pf.leftMargin = s16(b, o); o += 2 }
        if (bit(10)) { pf.indent = s16(b, o); o += 2 }
        if (bit(15)) o += 2
        if (bit(20)) { val n = u16(b, o); o += 2 + n * 4 }
        if (bit(16)) o += 2
        if (bit(17) || bit(18) || bit(19)) o += 2
        if (bit(21)) { pf.rtl = u16(b, o) == 1; o += 2 }
        return o
    }

    private fun readCF(b: ByteArray, o0: Int, cf: CF): Int {
        var o = o0
        val m = i32(b, o); o += 4
        fun bit(n: Int) = m and (1 shl n) != 0
        if (m and 0xFFFF != 0) {
            val f = u16(b, o); o += 2
            if (bit(0)) cf.bold = f and 0x1 != 0
            if (bit(1)) cf.italic = f and 0x2 != 0
            if (bit(2)) cf.underline = f and 0x4 != 0
            if (m and 0x3C00 != 0) cf.pp9rt = (f shr 10) and 0xF
        }
        if (bit(16)) { cf.font = u16(b, o); o += 2 }
        if (bit(21)) o += 2
        if (bit(22)) o += 2
        if (bit(23)) { cf.symFont = u16(b, o); o += 2 }
        if (bit(17)) { cf.size = u16(b, o); o += 2 }
        if (bit(18)) { cf.color = i32(b, o); o += 4 }
        if (bit(19)) { cf.position = s16(b, o); o += 2 }
        return o
    }

    /** أنماط القالب: لكل مستوى (PF، CF). */
    private fun masterLevels(r: Rec?): List<Pair<PF, CF>> {
        if (r == null) return emptyList()
        val out = ArrayList<Pair<PF, CF>>()
        val b = r.b
        var o = r.start
        val n = u16(b, o); o += 2
        for (i in 0 until min(n, 9)) {
            if (o >= r.end) break
            if (r.inst >= 5) o += 2
            val pf = PF(); o = readPF(b, o, pf)
            val cf = CF(); o = readCF(b, o, cf)
            out.add(pf to cf)
        }
        return out
    }

    private class Run(val start: Int, val end: Int, val cf: CF)
    private class ParaRun(val start: Int, val end: Int, val level: Int, val pf: PF)

    private fun isSymbolFont(f: String) = f.lowercase().let { it.contains("wingdings") || it.contains("sorts") || it.contains("dingbats") || it == "symbol" }

    private fun drawText(ctx: Ctx, tb: TextBlock, s: Shape, p: Props, box: RectF, prst: String) {
        val text = tb.text
        if (text.isEmpty()) return
        // الأشواط من StyleTextPropAtom
        val paras = ArrayList<ParaRun>(); val runs = ArrayList<Run>()
        tb.style?.let { b ->
            var o = 0; var pos = 0
            while (pos <= text.length && o + 6 <= b.size) {
                val cnt = i32(b, o); val lvl = u16(b, o + 4); o += 6
                val pf = PF(); o = readPF(b, o, pf)
                paras.add(ParaRun(pos, pos + cnt, lvl, pf)); pos += cnt
                if (cnt <= 0) break
            }
            pos = 0
            while (pos <= text.length && o + 4 <= b.size) {
                val cnt = i32(b, o); o += 4
                val cf = CF(); o = readCF(b, o, cf)
                runs.add(Run(pos, pos + cnt, cf)); pos += cnt
                if (cnt <= 0) break
            }
        }
        // نوع النص ← نمط القالب
        val baseType = when (tb.type) { 0, 6 -> 0; 1, 5, 7, 8 -> 1; 2 -> 2; else -> 4 }
        val mainLevels = masterLevels(ctx.styles[baseType])
        val specLevels = if (tb.type != baseType) masterLevels(ctx.styles[tb.type]) else emptyList()
        val docLevels = masterLevels(ctx.deck.defaultStyle)
        fun levelStyle(lvl: Int): Pair<PF, CF> {
            var pf = PF(); var cf = CF()
            for (l in 0..lvl) { docLevels.getOrNull(l)?.let { pf = pf.over(it.first); cf = cf.over(it.second) } }
            for (l in 0..lvl) { mainLevels.getOrNull(l)?.let { pf = pf.over(it.first); cf = cf.over(it.second) } }
            for (l in 0..lvl) { specLevels.getOrNull(l)?.let { pf = pf.over(it.first); cf = cf.over(it.second) } }
            return pf to cf
        }

        // مسطرة النص الخاصة بالشكل (TextRulerAtom) تتقدم على هوامش القالب: (هامش النص، موضع التعداد) لكل مستوى
        val rulerLevels = arrayOfNulls<Pair<Int?, Int?>>(5)
        tb.ruler?.let { b ->
            if (b.size < 4) return@let
            val m = i32(b, 0); var o = 4
            fun bit(n: Int) = m and (1 shl n) != 0
            if (bit(1)) o += 2
            if (bit(0)) o += 2
            if (bit(2) && o + 2 <= b.size) { val n = u16(b, o); o += 2 + n * 4 }
            for (l in 0 until 5) {
                var lm: Int? = null; var ind: Int? = null
                if (bit(3 + l) && o + 2 <= b.size) { lm = s16(b, o); o += 2 }
                if (bit(8 + l) && o + 2 <= b.size) { ind = s16(b, o); o += 2 }
                if (lm != null || ind != null) rulerLevels[l] = lm to ind
            }
        }

        // الهوامش ومستطيل النص
        val tr = PptxConverter.presetTextRect(prst, emptyMap(), box.width(), box.height()).apply { offset(box.left, box.top) }
        val insL = p.int(0x0081, 91440) / EMU; val insT = p.int(0x0082, 45720) / EMU
        val insR = p.int(0x0083, 91440) / EMU; val insB = p.int(0x0084, 45720) / EMU
        val wrap = p.int(0x0085, 0) != 2
        val anchor = p.int(0x0087, 0)
        val innerW = max(1f, tr.width() - insL - insR)

        fun build(fs: Float): ArrayList<Triple<StaticLayout, Float, Float>> {
        val layouts = ArrayList<Triple<StaticLayout, Float, Float>>()   // تخطيط، قبل، بعد
        var start = 0
        val pieces = text.split('\r')
        val autoNums = tb.pp9?.let { parsePp9(it) } ?: emptyList()
        val numCounters = IntArray(9)
        val numSchemes = IntArray(9) { 3 }
        for ((pi, piece0) in pieces.withIndex()) {
            val pStart = start
            start += piece0.length + 1
            if (pi == pieces.size - 1 && piece0.isEmpty() && pi > 0) break
            val pr = paras.firstOrNull { pStart >= it.start && pStart < it.end } ?: paras.lastOrNull()
            val lvl = (pr?.level ?: 0).coerceIn(0, 8)
            val (lpf, lcf) = levelStyle(lvl)
            val pf = lpf.over(pr?.pf)
            val piece = piece0.replace('\u000B', '\n')
            val sb = SpannableStringBuilder()
            var firstSize = 0f; var firstColor = 0; var lineK = 0f
            fun cfAt(i: Int) = lcf.over(runs.firstOrNull { i >= it.start && i < it.end }?.cf ?: runs.lastOrNull()?.cf)
            var i = 0
            while (i < piece.length) {
                val cf = cfAt(pStart + i)
                var j = i + 1
                val runEnd = runs.firstOrNull { pStart + i >= it.start && pStart + i < it.end }?.end?.minus(pStart) ?: piece.length
                j = max(j, min(piece.length, runEnd))
                val st = sb.length
                val face0 = ctx.deck.fonts.getOrNull(cf.font ?: 0) ?: "Arial"
                if (isSymbolFont(face0)) {
                    // نص بخط رموز (Wingdings وأمثاله): نحوّل كل حرف إلى ما يقابله في يونيكود
                    for (k in i until j) sb.append(PptxConverter.mapBulletChar(piece[k].toString(), face0).let { m -> if (m == "•" && piece[k] == ' ') " " else m })
                } else if ((i until j).any { piece[it].code in 0xF020..0xF0FF }) {
                    // رموز في منطقة الاستخدام الخاص تُرسم بخط الرموز المرتبط بالشوط
                    val sym = cf.symFont?.let { ctx.deck.fonts.getOrNull(it) } ?: "Wingdings"
                    for (k in i until j) { val ch = piece[k]; sb.append(if (ch.code in 0xF020..0xF0FF) PptxConverter.mapBulletChar(ch.toString(), sym) else ch.toString()) }
                } else sb.append(piece, i, j)
                val size = (cf.size ?: 18).toFloat() * fs
                if (firstSize == 0f) firstSize = size
                val col = cf.color?.let { colorIndex(ctx, it) } ?: if (baseType == 0) ctx.scheme[3] else ctx.scheme[1]
                if (st == 0) firstColor = col
                val face = if (isSymbolFont(face0)) "Arial" else face0
                val fi = PptxConverter.faceFor(face, cf.bold == true, cf.italic == true)
                if (lineK == 0f) lineK = fi.lineK
                sb.setSpan(AbsoluteSizeSpan((size * T).roundToInt().coerceAtLeast(1)), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.setSpan(ForegroundColorSpan(col), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.setSpan(PptxConverter.FaceSpan(fi.tf, fi.scaleX), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (cf.underline == true) sb.setSpan(UnderlineSpan(), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                i = j
            }
            val empty = sb.isEmpty()
            if (empty) {
                val cf = cfAt(pStart)
                firstSize = (cf.size ?: 18).toFloat() * fs
                sb.append("​")
                sb.setSpan(AbsoluteSizeSpan((firstSize * T).roundToInt()), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            val rl = rulerLevels[lvl.coerceAtMost(4)]
            val leftMargin = (rl?.first ?: pf.leftMargin ?: 0) / MU
            val indent = (rl?.second ?: pf.indent ?: 0) / MU
            // التعداد
            val rec = if (!empty && pf.bulletOn == true) cfAt(pStart).pp9rt?.let { autoNums.getOrNull(it) } else null
            // الحقول الغائبة في السجل تُورث من الفقرة المرقّمة السابقة في المستوى نفسه
            val auto = rec?.takeIf { it.on ?: (numCounters[lvl] > 0) }
            if (!empty) {
                // العدّاد يستمر عبر المستويات الأعمق، ويبدأ من جديد بعد فقرة غير مرقّمة في المستوى نفسه
                for (l in lvl + 1 until 9) numCounters[l] = 0
                if (auto != null) {
                    auto.scheme?.let { numSchemes[lvl] = it }
                    numCounters[lvl] = if (numCounters[lvl] == 0) (auto.start ?: 1) else numCounters[lvl] + 1
                } else numCounters[lvl] = 0
            }
            if (!empty && pf.bulletOn == true) {
                val ch = pf.bulletChar?.let { if (it == 0) null else it.toChar().toString() } ?: "•"
                val bFont = if (pf.bulletHasFont == true) ctx.deck.fonts.getOrNull(pf.bulletFont ?: -1) else null
                val glyph = if (auto != null) autoNumLabel(numSchemes[lvl], numCounters[lvl]) else PptxConverter.mapBulletChar(ch, bFont)
                val bs = pf.bulletSize ?: 100
                val bSize = if (pf.bulletHasSize == true) (if (bs > 0) firstSize * bs / 100f else -bs.toFloat() * fs) else firstSize
                val bCol = if (pf.bulletHasColor == true) pf.bulletColor?.let { colorIndex(ctx, it) } ?: firstColor else firstColor
                val width = max(leftMargin - indent, 0f)
                sb.insert(0, "￼")
                sb.setSpan(BulletSpan(glyph, bSize * T, bCol, width * T), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (width > 0f && indent >= 0f) {
                    sb.setSpan(LeadingMarginSpan.Standard((indent * T).roundToInt(), (leftMargin * T).roundToInt()), 0, sb.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
                } else if (leftMargin > 0f) sb.setSpan(LeadingMarginSpan.Standard((leftMargin * T).roundToInt(), (leftMargin * T).roundToInt()), 0, sb.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
            } else if (indent > 0f || leftMargin > 0f) {
                sb.setSpan(LeadingMarginSpan.Standard((indent * T).roundToInt(), (leftMargin * T).roundToInt()), 0, sb.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
            }
            val ls = pf.lineSpacing ?: 100
            // تباعد الأسطر بالنسبة يُطبَّق على كل سطر (ومنه الأخير والفقرة الفارغة) كما في PowerPoint،
            // لا عبر مضاعف StaticLayout الذي يتجاهل السطر الأخير
            val lk = (if (lineK > 0f) lineK else 1f) * (if (ls >= 0) max(0.5f, ls / 100f) else 1f)
            if (ls >= 0 && lk != 1f) sb.setSpan(PptxConverter.LineK(lk), 0, sb.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply { textSize = firstSize * T; color = Color.BLACK }
            val rtl = pf.rtl == true || (!empty && PptxConverter.startsRtl(sb))
            val dir = if (rtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR
            val align = when (pf.align ?: 0) {
                1 -> Layout.Alignment.ALIGN_CENTER
                2 -> if (rtl) Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_OPPOSITE
                else -> if (rtl) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL
            }
            val desired = Layout.getDesiredWidth(sb, paint)
            val width = if (wrap) innerW * T else max(innerW * T, desired + 2f)
            var mult = 1f; var add = 0f
            if (ls < 0) {
                val natural = paint.fontMetrics.let { it.descent - it.ascent }
                add = (-ls / MU) * fs * T - natural
            }
            val layout = StaticLayout.Builder.obtain(sb, 0, sb.length, paint, width.roundToInt().coerceAtLeast(1))
                .setAlignment(align).setTextDirection(dir).setLineSpacing(add, mult).setIncludePad(false).build()
            fun spc(v: Int?): Float = when { v == null -> 0f; v >= 0 -> firstSize * 1.2f * v / 100f; else -> -v / MU * fs }
            layouts.add(Triple(layout, if (pi == 0) 0f else spc(pf.spaceBefore), spc(pf.spaceAfter)))
        }
        return layouts
        }
        val layouts = build(1f)
        if (layouts.isEmpty()) return
        val total = layouts.sumOf { (it.second + it.first.height / T + it.third).toDouble() }.toFloat()
        val innerH = tr.height() - insT - insB
        var y = tr.top + insT + when (anchor) {
            1, 4, 7 -> (innerH - total) / 2f
            2, 5, 8 -> innerH - total
            else -> 0f
        }
        val c = ctx.canvas
        for ((l, before, after) in layouts) {
            y += before
            c.save()
            val lw = l.width / T
            c.translate(tr.left + insL + if (!wrap) (innerW - lw) / 2f else 0f, y)
            c.scale(1f / T, 1f / T)
            l.draw(c)
            c.restore()
            y += l.height / T + after
        }
    }

    /** ColorIndexStruct: أحمر، أخضر، أزرق، فهرس (0xFE = لون مباشر، 0..7 = لون المخطط). */
    private fun colorIndex(ctx: Ctx, v: Int): Int {
        val idx = (v ushr 24) and 0xFF
        return when {
            idx == 0xFE -> Color.rgb(v and 0xFF, (v ushr 8) and 0xFF, (v ushr 16) and 0xFF)
            idx < 8 -> ctx.scheme[idx]
            else -> Color.rgb(v and 0xFF, (v ushr 8) and 0xFF, (v ushr 16) and 0xFF)
        }
    }

    /** رمز التعداد بعرض ثابت حتى يبدأ النص عند الهامش الصحيح. */
    private class BulletSpan(val glyph: String, val sizePx: Float, val col: Int, val widthPx: Float) : ReplacementSpan() {
        override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
            val p = Paint(paint).apply { textSize = sizePx }
            return max(widthPx, p.measureText(glyph) + sizePx * 0.35f).roundToInt()
        }
        override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
            val p = Paint(paint).apply { textSize = sizePx; color = col; typeface = android.graphics.Typeface.DEFAULT }
            canvas.drawText(glyph, x, y.toFloat(), p)
        }
    }
}
