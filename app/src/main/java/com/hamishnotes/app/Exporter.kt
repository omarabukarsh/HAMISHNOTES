package com.hamishnotes.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.style.BackgroundColorSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.os.Build
import androidx.compose.ui.graphics.toArgb
import kotlin.math.max

/**
 * تصدير ملفات PDF إلى مكان يختاره المستخدم (التنزيلات، Drive…):
 *  - المستند كما يظهر: الصفحة + التمييز الملتقط + الصور + الكتابة اليدوية + مربعات النص
 *  - الملخصات: صفحات نصية مرتبة حسب صفحات المستند
 * كل الدوال خارج الخيط الرئيسي.
 */
object Exporter {
    private const val RENDER_W = 1400
    private const val PDF_W = 595 // نقاط A4

    // ---------------------------------------------------------------- المستند مع التعليقات

    class Snapshot(
        val pdf: PdfDoc,
        val pages: List<PageRef>,
        val ink: Map<Int, List<Ink>>,
        val images: Map<Int, List<ImageItem>>,
        val marks: Map<Int, List<TextMark>>,
        val texts: Map<Int, List<TextBox>>,
        val docId: String,
        val notes: Map<Int, List<StickyNote>> = emptyMap(),
        /** الأشرطة اللاصقة: المغطّية تُرسم فوق كل شيء، والمكشوفة لا تُرسم. */
        val tapes: Map<Int, List<Tape>> = emptyMap()
    )

    fun snapshotOf(s: DocSession): Snapshot? {
        val pdf = s.pdf ?: return null
        // الملاحظات اللاصقة تُحفظ في الملف كنص مقروء بعرض مناسب
        val texts = s.texts.mapValues { (_, l) ->
            l.map { if (it.sticky) it.copy(w = 0.3f, x = it.x.coerceAtMost(0.68f)) else it }
        }
        return Snapshot(pdf, pdf.pages, s.annotations, s.images, s.marks, texts, s.id, s.notes, s.tapes)
    }

    /** يعيد عدد الصفحات المصدَّرة. */
    fun exportAnnotated(context: Context, snap: Snapshot, uri: Uri, onPage: (Int) -> Unit): Int {
        val out = PdfDocument()
        try {
            snap.pages.forEachIndexed { i, ref ->
                onPage(i)
                val base = snap.pdf.renderFresh(ref, RENDER_W) ?: throw IllegalStateException("render")
                try {
                    val w = base.width.toFloat()
                    val c = Canvas(base)
                    drawPageLayers(
                        c, w, snap.docId, snap.marks[i] ?: emptyList(), snap.images[i] ?: emptyList(),
                        snap.ink[i] ?: emptyList(), snap.texts[i] ?: emptyList(), snap.notes[i] ?: emptyList(),
                        snap.tapes[i] ?: emptyList()
                    )

                    val ph = max(1, (PDF_W / ref.ratio).toInt())
                    val page = out.startPage(PdfDocument.PageInfo.Builder(PDF_W, ph, i + 1).create())
                    page.canvas.drawBitmap(
                        base, null, RectF(0f, 0f, PDF_W.toFloat(), ph.toFloat()),
                        Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
                    )
                    out.finishPage(page)
                } finally {
                    base.recycle()
                }
            }
            val os = context.contentResolver.openOutputStream(uri, "wt") ?: throw IllegalStateException("output")
            os.use { out.writeTo(it) }
            return snap.pages.size
        } finally {
            out.close()
        }
    }

    /**
     * حفظ بنص قابل للتحديد: تُنسخ صفحات الملف الأصلية كما هي (نصها يبقى نصًا)، وتُرسم فوقها
     * التمييزات والكتابة اليدوية والصور ومربعات النص. الصفحات الفارغة والمدوّرة تُرسم كصورة.
     * إن فشل أي شيء يرجع المستدعي للحفظ كصور.
     */
    fun exportVector(
        context: Context,
        snap: Snapshot,
        fileFor: (String) -> java.io.File?,
        uri: Uri,
        onPage: (Int) -> Unit,
        /** بيانات النسخة القابلة للتعديل (null = نسخة نهائية). */
        editableData: String? = null,
        editableImages: List<java.io.File> = emptyList(),
        /** مرفقات الآيباد المحفوظة من الاستيراد: يُعاد إرفاقها كما هي. */
        editableExtras: List<java.io.File> = emptyList()
    ): Int {
        val out = com.tom_roush.pdfbox.pdmodel.PDDocument()
        val counts = ArrayList<Int>()
        val built = ArrayList<com.tom_roush.pdfbox.pdmodel.PDPage>()
        var origFile: java.io.File? = null
        val sources = HashMap<String, com.tom_roush.pdfbox.pdmodel.PDDocument>()
        try {
            snap.pages.forEachIndexed { i, ref ->
                onPage(i)
                var page: com.tom_roush.pdfbox.pdmodel.PDPage? = null
                if (!ref.src.startsWith("blank:")) {
                    val src = sources.getOrPut(ref.src) {
                        val f = fileFor(ref.src) ?: throw IllegalStateException("source")
                        com.tom_roush.pdfbox.pdmodel.PDDocument.load(f)
                    }
                    val original = src.getPage(ref.index)
                    if (original.rotation % 360 == 0) {
                        val imported = out.importPage(original)
                        // الموارد (الخطوط والصور) قد تكون موروثة من شجرة الصفحات في الملف الأصلي
                        if (!original.cosObject.containsKey(com.tom_roush.pdfbox.cos.COSName.RESOURCES)) {
                            imported.resources = original.resources
                        }
                        page = imported
                    }
                }
                if (page == null) {
                    // صفحة فارغة أو مدوّرة: صورة الصفحة كاملة
                    val ph = PDF_W / ref.ratio
                    page = com.tom_roush.pdfbox.pdmodel.PDPage(
                        com.tom_roush.pdfbox.pdmodel.common.PDRectangle(PDF_W.toFloat(), ph)
                    )
                    out.addPage(page)
                    val bmp = snap.pdf.renderFresh(ref, RENDER_W) ?: throw IllegalStateException("render")
                    try {
                        val img = com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory.createFromImage(out, bmp)
                        com.tom_roush.pdfbox.pdmodel.PDPageContentStream(out, page).use { cs ->
                            cs.drawImage(img, 0f, 0f, PDF_W.toFloat(), ph)
                        }
                    } finally {
                        bmp.recycle()
                    }
                }
                built.add(page)
            }
            // النسخة القابلة للتعديل: الملف النظيف (قبل رسم التعليقات) يُرفق داخلها أصلًا للفتح
            if (editableData != null) {
                try {
                    val f = java.io.File.createTempFile("hamish-orig", ".pdf", context.cacheDir)
                    origFile = f
                    out.save(f)
                } catch (t: Throwable) {
                    origFile?.delete()
                    origFile = null
                }
            }
            built.forEachIndexed { i, page ->
                counts.add(EditablePdf.contentCount(page))
                drawOverlay(out, page, snap, i)
            }
            if (editableData != null) EditablePdf.embed(out, editableData, counts, editableImages, origFile, editableExtras)
            val os = context.contentResolver.openOutputStream(uri, "wt") ?: throw IllegalStateException("output")
            os.use { out.save(it) }
            return snap.pages.size
        } finally {
            try {
                out.close()
            } catch (e: Throwable) {
            }
            origFile?.delete()
            sources.values.forEach {
                try {
                    it.close()
                } catch (e: Throwable) {
                }
            }
        }
    }

    /** يرسم تعليقات صفحة فوق محتواها الأصلي بإحداثيات PDF (الأصل أسفل اليسار). */
    internal fun drawOverlay(
        doc: com.tom_roush.pdfbox.pdmodel.PDDocument,
        page: com.tom_roush.pdfbox.pdmodel.PDPage,
        snap: Snapshot,
        i: Int
    ) {
        val box = page.cropBox
        val w = box.width
        val x0 = box.lowerLeftX
        val top = box.upperRightY
        fun px(nx: Float) = x0 + nx * w
        fun py(ny: Float) = top - ny * w

        val marks = snap.marks[i] ?: emptyList()
        val images = snap.images[i] ?: emptyList()
        val pageNotes = snap.notes[i] ?: emptyList()
        val ink = (snap.ink[i] ?: emptyList()) + pageNotes.flatMap { it.pageInk() }
        val texts = (snap.texts[i] ?: emptyList()) + pageNotes.mapNotNull { it.textBox() }
        val pageTapes = (snap.tapes[i] ?: emptyList()).filter { !it.revealed && it.pts.size >= 4 }
        if (marks.isEmpty() && images.isEmpty() && ink.isEmpty() && texts.isEmpty() && pageNotes.isEmpty() && pageTapes.isEmpty()) return

        com.tom_roush.pdfbox.pdmodel.PDPageContentStream(
            doc, page, com.tom_roush.pdfbox.pdmodel.PDPageContentStream.AppendMode.APPEND, true, true
        ).use { cs ->
            // الملاحظات اللاصقة: مربعات ملوّنة (خطوطها تُرسم مع الكتابة)
            for (n in pageNotes) {
                val col = androidx.compose.ui.graphics.Color(n.color)
                val nw = if (n.collapsed) NOTE_COLLAPSED else n.w
                val nh = if (n.collapsed) NOTE_COLLAPSED else n.h
                cs.setNonStrokingColor(col.red, col.green, col.blue)
                cs.addRect(px(n.x), py(n.y + nh), nw * w, nh * w)
                cs.fill()
            }
            // التمييز الملتقط: مستطيلات بمزج «ضرب» خلف النص
            if (marks.isNotEmpty()) {
                val gs = com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState()
                gs.blendMode = com.tom_roush.pdfbox.pdmodel.graphics.blend.BlendMode.MULTIPLY
                cs.saveGraphicsState()
                cs.setGraphicsStateParameters(gs)
                for (m in marks) {
                    val col = markColor(m.color, strong = m.level >= 2)
                    cs.setNonStrokingColor(col.red, col.green, col.blue)
                    for (r in m.rects) addRoundRect(cs, px(r.l), py(r.b), (r.r - r.l) * w, (r.b - r.t) * w)
                    cs.fill()
                    if (m.level < 2 && m.strongRects.isNotEmpty()) {
                        val strong = markColor(m.color, strong = true)
                        cs.setNonStrokingColor(strong.red, strong.green, strong.blue)
                        for (r in m.strongRects) addRoundRect(cs, px(r.l), py(r.b), (r.r - r.l) * w, (r.b - r.t) * w)
                        cs.fill()
                    }
                    val important = if (m.level >= 2) m.rects else m.strongRects
                    if (important.isNotEmpty()) {
                        cs.setNonStrokingColor(Palette.GoldDeep.red, Palette.GoldDeep.green, Palette.GoldDeep.blue)
                        for (r in important) cs.addRect(px(r.l), py(r.b), (r.r - r.l) * w, w * 0.0016f)
                        cs.fill()
                    }
                }
                cs.restoreGraphicsState()
            }
            // الصور
            for (item in images) {
                val f = AppController.repo.imageFile(snap.docId, item.file)
                val want = (item.w * w).toInt().coerceAtLeast(1)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= want) sample *= 2
            val bmp = BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample }) ?: continue
                try {
                    val img = com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(doc, bmp)
                    val h = item.w / item.aspect
                    if (item.rot == 0f) cs.drawImage(img, px(item.x), py(item.y + h), item.w * w, h * w)
                    else {
                        // محور الصفحة في PDF إلى الأعلى، فالزاوية بالعكس
                        cs.saveGraphicsState()
                        cs.transform(com.tom_roush.pdfbox.util.Matrix.getRotateInstance(-Math.toRadians(item.rot.toDouble()), px(item.center.x), py(item.center.y)))
                        cs.drawImage(img, -item.w * w / 2f, -h * w / 2f, item.w * w, h * w)
                        cs.restoreGraphicsState()
                    }
                } finally {
                    bmp.recycle()
                }
            }
            // الهايلايتر وملء الأشكال: تحت النص والكتابة
            for (s in ink) {
                if (!s.shapeFill || s.pts.size < 3) continue
                cs.saveGraphicsState()
                val gs = com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState()
                gs.nonStrokingAlphaConstant = s.color.alpha * s.fillAlpha
                cs.setGraphicsStateParameters(gs)
                cs.setNonStrokingColor(s.color.red, s.color.green, s.color.blue)
                cs.moveTo(px(s.pts[0].x), py(s.pts[0].y))
                for (j in 1 until s.pts.size) cs.lineTo(px(s.pts[j].x), py(s.pts[j].y))
                cs.closePath()
                cs.fill()
                cs.restoreGraphicsState()
            }
            // الهايلايتر قبل مربعات النص، وبقية الكتابة بعدها
            val ordered = ink.filter { it.tool == Tool.HIGHLIGHTER } + ink.filter { it.tool != Tool.HIGHLIGHTER }
            val textAfter = ink.count { it.tool == Tool.HIGHLIGHTER }
            // مربعات النص: تُرسم كصورة شفافة حتى يبقى شكل الحروف العربية صحيحًا
            fun drawTextBoxes() = texts.forEach { tb ->
                if (tb.text.isBlank()) return@forEach
                val scale = 3f
                val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = tb.color.toArgb()
                    textSize = tb.size * w * scale
                    applyTextStyle(this, tb)
                }
                val lw = (tb.w * w * scale).toInt().coerceAtLeast(10)
                val layout = layoutOf(tb.text, tp, lw, 1.25f, alignOf(tb))
                val bmp = Bitmap.createBitmap(lw, layout.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                try {
                    layout.draw(Canvas(bmp))
                    val img = com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(doc, bmp)
                    val hh = layout.height / scale
                    cs.drawImage(img, px(tb.x), py(tb.y) - hh, tb.w * w, hh)
                } finally {
                    bmp.recycle()
                }
            }
            // الكتابة اليدوية (الهايلايتر أولاً، ثم مربعات النص، ثم بقية الكتابة)
            // قلم الرصاص: صور شفافة بحبيباته (الخطوط المتتالية المتقاربة في صورة واحدة)
            val pencil = ArrayList<Ink>()
            val density = ink.filter { it.isPencil() }.takeIf { it.size > 1 }?.let { PencilDensity.of(pencilBox(it), PENCIL_W) }
            fun flushPencil() {
                if (pencil.isEmpty()) return
                val box = pencilBox(pencil)
                val iw = (box.right - box.left).toInt().coerceAtLeast(1)
                val ih = (box.bottom - box.top).toInt().coerceAtLeast(1)
                val bmp = Bitmap.createBitmap(iw, ih, Bitmap.Config.ARGB_8888)
                try {
                    val pc = Canvas(bmp)
                    pc.translate(-box.left, -box.top)
                    pencil.forEach { drawInk(pc, it, PENCIL_W, density) }
                    val img = com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(doc, bmp)
                    cs.drawImage(img, px(box.left / PENCIL_W), py((box.top + ih) / PENCIL_W), iw / PENCIL_W * w, ih / PENCIL_W * w)
                } finally {
                    bmp.recycle()
                    pencil.clear()
                }
            }
            for ((k, s) in ordered.withIndex()) {
                if (k == textAfter) { flushPencil(); drawTextBoxes() }
                if (s.pts.isEmpty()) continue
                if (s.tool == Tool.PENCIL && !s.fill) {
                    if (pencil.isNotEmpty() && pencilBox(pencil + s).let { it.width() * it.height() } > PENCIL_AREA) flushPencil()
                    pencil.add(s)
                    continue
                }
                flushPencil()
                if (s.fill) {
                    // حرف مملوء من خط: مسار مغلق لكل حد، يُملأ بقاعدة nonzero
                    cs.saveGraphicsState()
                    cs.setNonStrokingColor(s.color.red, s.color.green, s.color.blue)
                    cs.setStrokingColor(s.color.red, s.color.green, s.color.blue)
                    for (ct in InkFill.contours(s.pts)) {
                        if (ct.size < 2) continue
                        cs.moveTo(px(ct[0].x), py(ct[0].y))
                        for (j in 1 until ct.size) cs.lineTo(px(ct[j].x), py(ct[j].y))
                        cs.closePath()
                    }
                    if (s.width > 0f) {
                        cs.setLineWidth(s.width * w)
                        cs.setLineJoinStyle(1)
                        cs.fillAndStroke()
                    } else cs.fill()
                    cs.restoreGraphicsState()
                    continue
                }
                val alpha = when (s.tool) {
                    Tool.HIGHLIGHTER -> 0.35f
                    else -> 1f
                }
                cs.saveGraphicsState()
                if (alpha < 1f) {
                    val gs = com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState()
                    gs.strokingAlphaConstant = alpha
                    cs.setGraphicsStateParameters(gs)
                }
                cs.setStrokingColor(s.color.red, s.color.green, s.color.blue)
                cs.setLineCapStyle(if (s.tool == Tool.HIGHLIGHTER) 2 else 1)
                // الأشكال بوصلات حادة (الزوايا المستديرة مبنية في نقاط الشكل)
                cs.setLineJoinStyle(if (s.shape) 0 else 1)
                if (s.shape) cs.setMiterLimit(10f)
                val base = s.width * w
                val pts = s.pts
                if (s.style == LineStyle.DASHED) cs.setLineDashPattern(floatArrayOf(base * 3.2f + 3f, base * 2.6f + 2.5f), 0f)
                else if (s.style == LineStyle.DOTTED) cs.setLineDashPattern(floatArrayOf(0.05f, base * 2.2f + 1.5f), 0f)
                if ((s.tool == Tool.FOUNTAIN || s.tool == Tool.BRUSH) && pts.size > 1 && s.style == LineStyle.SOLID && !s.shape) {
                    // قلم الحبر: سماكة تتغير مع الضغط، فكل مقطع بخطه
                    for (j in 1 until pts.size) {
                        cs.setLineWidth(s.width * w * (if (s.tool == Tool.BRUSH) 0.15f + 1.5f * pts[j].p else 0.4f + pts[j].p))
                        cs.moveTo(px(pts[j - 1].x), py(pts[j - 1].y))
                        cs.lineTo(px(pts[j].x), py(pts[j].y))
                        cs.stroke()
                    }
                } else {
                    cs.setLineWidth(base)
                    cs.moveTo(px(pts[0].x), py(pts[0].y))
                    if (pts.size == 1) {
                        cs.lineTo(px(pts[0].x) + 0.01f, py(pts[0].y))
                    } else if (s.shape && isClosedShape(pts)) {
                        for (j in 1 until pts.size - 1) cs.lineTo(px(pts[j].x), py(pts[j].y))
                        cs.closePath()
                    } else {
                        for (j in 1 until pts.size) cs.lineTo(px(pts[j].x), py(pts[j].y))
                    }
                    cs.stroke()
                }
                cs.restoreGraphicsState()
            }
            flushPencil()
            if (textAfter >= ordered.size) drawTextBoxes()
            // الأشرطة اللاصقة المغطّية: فوق كل شيء، بلونها ونقشها
            for (t in pageTapes) {
                val col = androidx.compose.ui.graphics.Color(t.color)
                val tw = t.width * w
                fun tapeLine() {
                    cs.moveTo(px(t.pts[0]), py(t.pts[1]))
                    var j = 2
                    while (j + 1 < t.pts.size) { cs.lineTo(px(t.pts[j]), py(t.pts[j + 1])); j += 2 }
                }
                cs.saveGraphicsState()
                cs.setStrokingColor(col.red, col.green, col.blue)
                cs.setLineCapStyle(0)
                cs.setLineJoinStyle(1)
                cs.setLineWidth(tw)
                tapeLine()
                cs.stroke()
                val gs = com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState()
                gs.strokingAlphaConstant = 0.22f
                cs.setGraphicsStateParameters(gs)
                cs.setStrokingColor(1f, 1f, 1f)
                cs.setLineWidth(tw * 0.62f)
                cs.setLineDashPattern(floatArrayOf(tw * 0.28f, tw * 0.28f), 0f)
                tapeLine()
                cs.stroke()
                cs.restoreGraphicsState()
            }
        }
    }

    private fun roundRect(c: Canvas, r: MarkRect, w: Float, p: Paint) {
        val rad = markCorner((r.b - r.t) * w)
        c.drawRoundRect(r.l * w, r.t * w, r.r * w, r.b * w, rad, rad, p)
    }

    /** مستطيل بحواف دائرية في ملف PDF (منحنيات بيزييه). */
    private fun addRoundRect(cs: com.tom_roush.pdfbox.pdmodel.PDPageContentStream, x: Float, y: Float, rw: Float, rh: Float) {
        val rad = markCorner(rh).coerceAtMost(minOf(rw, rh) / 2f)
        val k = rad * 0.5523f
        cs.moveTo(x + rad, y)
        cs.lineTo(x + rw - rad, y)
        cs.curveTo(x + rw - rad + k, y, x + rw, y + rad - k, x + rw, y + rad)
        cs.lineTo(x + rw, y + rh - rad)
        cs.curveTo(x + rw, y + rh - rad + k, x + rw - rad + k, y + rh, x + rw - rad, y + rh)
        cs.lineTo(x + rad, y + rh)
        cs.curveTo(x + rad - k, y + rh, x, y + rh - rad + k, x, y + rh - rad)
        cs.lineTo(x, y + rad)
        cs.curveTo(x, y + rad - k, x + rad - k, y, x + rad, y)
        cs.closePath()
    }

    /** كل طبقات الصفحة فوق صورتها بالترتيب نفسه الظاهر في القارئ (تُستعمل للتصدير وللصور المصغّرة). */
    internal fun drawPageLayers(
        c: Canvas, w: Float, docId: String, marks: List<TextMark>, images: List<ImageItem>,
        ink: List<Ink>, texts: List<TextBox>, notes: List<StickyNote>, tapes: List<Tape>
    ) {
        drawMarks(c, marks, w)
        drawImages(c, docId, images, w)
        // الهايلايتر وملء الأشكال تحت النص والكتابة
        ink.forEach { if (it.inUnderlay()) drawUnder(c, it, w) }
        drawTexts(c, texts, w)
        val density = PencilDensity.forStrokes(c, ink, w)
        ink.forEach { if (it.inOverlay()) drawInk(c, it, w, density) }
        // الملاحظات اللاصقة فوق الصفحة
        notes.forEach { n ->
            val nw = if (n.collapsed) NOTE_COLLAPSED else n.w
            val nh = if (n.collapsed) NOTE_COLLAPSED else n.h
            c.drawRect(n.x * w, n.y * w, (n.x + nw) * w, (n.y + nh) * w, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = n.color })
            val ni = n.pageInk()
            ni.forEach { if (it.inUnderlay()) drawUnder(c, it, w) }
            val noteDensity = PencilDensity.forStrokes(c, ni, w)
            ni.forEach { if (it.inOverlay()) drawInk(c, it, w, noteDensity) }
            n.textBox()?.let { drawTexts(c, listOf(it), w) }
        }
        // الأشرطة اللاصقة المغطّية فوق كل شيء
        drawTapesOn(c, tapes, w)
    }

    private fun drawMarks(c: Canvas, marks: List<TextMark>, w: Float) {
        if (marks.isEmpty()) return
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.xfermode = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.GoldDeep.toArgb() }
        for (m in marks) {
            p.color = markColor(m.color, strong = m.level >= 2).toArgb()
            for (r in m.rects) roundRect(c, r, w, p)
            if (m.level < 2) {
                p.color = markColor(m.color, strong = true).toArgb()
                for (r in m.strongRects) roundRect(c, r, w, p)
            }
            // خط ذهبي تحت النص المهم
            val important = if (m.level >= 2) m.rects else m.strongRects
            for (r in important) c.drawRect(r.l * w, r.b * w - w * 0.0016f, r.r * w, r.b * w, line)
        }
    }

    private fun drawImages(c: Canvas, docId: String, items: List<ImageItem>, w: Float) {
        val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        for (item in items) {
            val f = AppController.repo.imageFile(docId, item.file)
            val bmp = BitmapFactory.decodeFile(f.absolutePath) ?: continue
            try {
                val x = item.x * w
                val y = item.y * w
                c.save()
                c.rotate(item.rot, item.center.x * w, item.center.y * w)
                c.drawBitmap(bmp, null, RectF(x, y, x + item.w * w, y + item.w / item.aspect * w), p)
                c.restore()
            } finally {
                bmp.recycle()
            }
        }
    }

    /** ما يُرسم من الخط تحت النص: الهايلايتر كاملاً، أو ملء الشكل. */
    private fun drawUnder(c: Canvas, s: Ink, w: Float) {
        if (s.tool == Tool.HIGHLIGHTER) { drawInk(c, s, w); return }
        if (!s.shapeFill || s.pts.size < 3) return
        val path = Path()
        path.moveTo(s.pts[0].x * w, s.pts[0].y * w)
        for (j in 1 until s.pts.size) path.lineTo(s.pts[j].x * w, s.pts[j].y * w)
        path.close()
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.color.copy(alpha = s.color.alpha * s.fillAlpha).toArgb(); style = Paint.Style.FILL })
    }

    /** عرض الصفحة الذي تُرسم به صور قلم الرصاص في ملف PDF، وأكبر مساحة لصورة تجمع عدة خطوط. */
    private const val PENCIL_W = 2400f
    private const val PENCIL_AREA = 2_000_000f

    /** حدود الخطوط بعرض [PENCIL_W]، ببكسلات صحيحة. */
    private fun pencilBox(list: List<Ink>): RectF {
        val b = RectF()
        list.forEach { s -> b.union(PencilInk.boxOf(s.pts, PENCIL_W, s.width * PENCIL_W * (if (s.shape) 3f else 0.6f) + 2f)) }
        return RectF(kotlin.math.floor(b.left), kotlin.math.floor(b.top), kotlin.math.ceil(b.right), kotlin.math.ceil(b.bottom))
    }

    private fun drawInk(c: Canvas, s: Ink, w: Float, density: PencilDensity? = null) {
        val pts = s.pts
        if (pts.isEmpty()) return
        if (s.fill) {
            // حرف مملوء من خط
            val path = Path().apply { fillType = Path.FillType.WINDING }
            for (ct in InkFill.contours(pts)) {
                if (ct.size < 2) continue
                path.moveTo(ct[0].x * w, ct[0].y * w)
                for (i in 1 until ct.size) path.lineTo(ct[i].x * w, ct[i].y * w)
                path.close()
            }
            val fp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.color.toArgb(); style = Paint.Style.FILL }
            c.drawPath(path, fp)
            if (s.width > 0f) {
                fp.style = Paint.Style.STROKE; fp.strokeWidth = s.width * w; fp.strokeJoin = Paint.Join.ROUND
                c.drawPath(path, fp)
            }
            return
        }
        if (s.tool == Tool.PENCIL) {
            PencilInk.draw(c, pts, s.color.toArgb(), s.width, w, style = s.style, sharp = s.shape, density = density)
            return
        }
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.style = Paint.Style.STROKE
        p.strokeJoin = Paint.Join.ROUND
        p.strokeCap = Paint.Cap.ROUND
        val styled = s.style != LineStyle.SOLID || s.shape
        when (if (styled && (s.tool == Tool.FOUNTAIN || s.tool == Tool.BRUSH)) Tool.BALLPOINT else s.tool) {
            Tool.FOUNTAIN, Tool.BRUSH -> {
                // نفس شكل الشاشة: شكل واحد مملوء (InkOutline.kt)
                p.color = s.color.toArgb()
                p.style = Paint.Style.FILL
                c.drawPath(PenOutline.path(pts, null, s.width, w, s.tool), p)
                return
            }
            Tool.HIGHLIGHTER -> {
                p.color = s.color.copy(alpha = 0.35f).toArgb()
                p.strokeWidth = s.width * w
                p.strokeCap = Paint.Cap.SQUARE
            }
            else -> {
                p.color = s.color.toArgb()
                p.strokeWidth = s.width * w
            }
        }
        if (s.style == LineStyle.DASHED) p.pathEffect = android.graphics.DashPathEffect(floatArrayOf(p.strokeWidth * 3.2f + 6f, p.strokeWidth * 2.6f + 5f), 0f)
        else if (s.style == LineStyle.DOTTED) p.pathEffect = android.graphics.DashPathEffect(floatArrayOf(0.1f, p.strokeWidth * 2.2f + 3f), 0f)
        if (s.shape) {
            p.strokeJoin = Paint.Join.MITER
            p.strokeMiter = 10f
            val path = Path()
            path.moveTo(pts[0].x * w, pts[0].y * w)
            if (isClosedShape(pts)) {
                for (i in 1 until pts.size - 1) path.lineTo(pts[i].x * w, pts[i].y * w)
                path.close()
            } else {
                for (i in 1 until pts.size) path.lineTo(pts[i].x * w, pts[i].y * w)
            }
            c.drawPath(path, p)
        } else c.drawPath(smoothPath(pts, w), p)
    }

    /** نفس تنعيم buildPath في InkRender لكن لـ android.graphics. */
    private fun smoothPath(pts: List<Pt>, w: Float): Path {
        val path = Path()
        path.moveTo(pts[0].x * w, pts[0].y * w)
        if (pts.size == 1) {
            path.lineTo(pts[0].x * w + 0.01f, pts[0].y * w)
            return path
        }
        for (i in 1 until pts.size - 1) {
            val mx = (pts[i].x + pts[i + 1].x) / 2f * w
            val my = (pts[i].y + pts[i + 1].y) / 2f * w
            path.quadTo(pts[i].x * w, pts[i].y * w, mx, my)
        }
        path.lineTo(pts.last().x * w, pts.last().y * w)
        return path
    }

    private fun drawTexts(c: Canvas, boxes: List<TextBox>, w: Float) {
        for (tb in boxes) {
            if (tb.text.isBlank()) continue
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
            tp.color = tb.color.toArgb()
            tp.textSize = tb.size * w
            applyTextStyle(tp, tb)
            val layout = layoutOf(tb.text, tp, (tb.w * w).toInt().coerceAtLeast(10), 1.25f, alignOf(tb))
            c.save()
            c.translate(tb.x * w, tb.y * w)
            layout.draw(c)
            c.restore()
        }
    }

    /** خط مربع النص ونمطه (عريض/مائل/تحته خط) على قلم الرسم. */
    private fun applyTextStyle(tp: TextPaint, tb: TextBox) {
        val base = FontStore.typeface(tb.font) ?: Typeface.DEFAULT
        val style = when {
            tb.bold && tb.italic -> Typeface.BOLD_ITALIC
            tb.bold -> Typeface.BOLD
            tb.italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        tp.typeface = if (style != Typeface.NORMAL) Typeface.create(base, style) else base
        // الخطوط بلا نسخة عريضة/مائلة: محاكاة
        if (tb.bold && !tp.typeface.isBold) tp.isFakeBoldText = true
        if (tb.italic && !tp.typeface.isItalic) tp.textSkewX = -0.22f
        tp.isUnderlineText = tb.underline
    }

    private fun alignOf(tb: TextBox): Layout.Alignment = when (tb.align) {
        1 -> Layout.Alignment.ALIGN_CENTER
        2 -> Layout.Alignment.ALIGN_OPPOSITE
        else -> Layout.Alignment.ALIGN_NORMAL
    }

    private fun layoutOf(text: CharSequence, tp: TextPaint, width: Int, spacing: Float, align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, tp, width)
            .setAlignment(align)
            .setLineSpacing(0f, spacing)
            .setIncludePad(false)
            .build()

    // ---------------------------------------------------------------- الملخصات

    /** يحفظ الملخص بنفس شكل الدرج: عناوين، فقرات (المهم بخط عريض وتظليل)، وجداول. */
    fun exportSummary(context: Context, title: String, docId: String, blocks: List<SBlock>, uri: Uri): Int =
        exportSummarySections(context, title, listOf(Section("", docId, blocks)), uri)

    /** ملخص مستند واحد؛ docId لقراءة صوره. */
    class Section(val title: String, val docId: String, val blocks: List<SBlock>)

    /** عدة أقسام (مستند لكل قسم) في ملف واحد؛ القسم بعنوان فارغ لا يُطبع عنوانه. */
    fun exportSummarySections(context: Context, title: String, sections: List<Section>, uri: Uri): Int {
        val pageW = PDF_W
        val pageH = 842
        val margin = 50f
        val contentW = (pageW - 2 * margin).toInt()
        val sans = context.resources.getFont(R.font.almarai_regular)
        val bold = context.resources.getFont(R.font.almarai_extrabold)

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(0x1B, 0x36, 0x5D); textSize = 21f; typeface = bold
        }
        val headPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(0x1B, 0x36, 0x5D); textSize = 15f; typeface = bold
        }
        val sectionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Palette.GoldDeep.toArgb(); textSize = 17f; typeface = bold
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(0x1A, 0x22, 0x30); textSize = 11.5f; typeface = sans
        }
        val subPaint = TextPaint(headPaint).apply { textSize = 13f }
        val labelPaint = TextPaint(bodyPaint).apply { typeface = bold }
        val markPaint = TextPaint(labelPaint).apply { color = Palette.GoldDeep.toArgb() }
        val cellPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(0x1A, 0x22, 0x30); textSize = 10f; typeface = sans
        }
        val cellHeadPaint = TextPaint(cellPaint).apply { typeface = bold }
        val rule = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.Gold.toArgb(); strokeWidth = 1.2f }
        val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Palette.Divider.toArgb(); strokeWidth = 0.8f; style = Paint.Style.STROKE
        }
        val headFill = Paint().apply { color = android.graphics.Color.rgb(0xE8, 0xED, 0xF5) }
        val bg = Palette.Ivory.toArgb()

        val out = PdfDocument()
        var pageNo = 0
        var page: PdfDocument.Page? = null
        var y = 0f

        // صور الصفحة الحالية: تُحرَّر بعد إنهائها كي لا تجتمع كلها في الذاكرة
        val drawn = ArrayList<Bitmap>()
        fun newPage() {
            page?.let { out.finishPage(it) }
            drawn.forEach { it.recycle() }
            drawn.clear()
            pageNo++
            val p = out.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNo).create())
            p.canvas.drawColor(bg)
            page = p
            y = margin
        }

        fun ensure(hgt: Float) {
            if (page == null || y + hgt > pageH - margin) newPage()
        }

        fun put(layout: StaticLayout, gapBefore: Float, gapAfter: Float) {
            ensure(gapBefore + layout.height)
            if (y > margin) y += gapBefore
            val c = page!!.canvas
            c.save()
            c.translate(margin, y)
            layout.draw(c)
            c.restore()
            y += layout.height + gapAfter
        }

        fun spanned(text: String, emphasis: List<String>): CharSequence {
            val sp = SpannableString(text)
            for (r in Summary.emphasisRanges(text, emphasis)) {
                val boldSpan: Any = if (Build.VERSION.SDK_INT >= 28) TypefaceSpan(bold) else StyleSpan(Typeface.BOLD)
                sp.setSpan(boldSpan, r.first, r.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sp.setSpan(BackgroundColorSpan(Palette.GoldSoft.toArgb()), r.first, r.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            return sp
        }

        try {
            newPage()
            put(layoutOf(title, titlePaint, contentW, 1.2f), 0f, 6f)
            page!!.canvas.drawLine(margin, y, pageW - margin, y, rule)
            y += 14f
            for (sec in sections) {
            val secTitle = sec.title
            val blocks = sec.blocks
            val docRtl = blocks.firstOrNull { it is SPara || it is SHeading }?.let { Summary.rtl(if (it is SPara) it.text else (it as SHeading).text) } ?: false
            if (secTitle.isNotEmpty()) {
                put(layoutOf(secTitle, sectionPaint, contentW, 1.2f), 18f, 4f)
                page!!.canvas.drawLine(margin, y, margin + 60f, y, rule)
                y += 10f
            }
            for (b in blocks) {
                when (b) {
                    is SHeading -> if (b.level > 1) put(layoutOf(b.text, subPaint, contentW, 1.25f), 6f, 3f) else put(layoutOf(b.text, headPaint, contentW, 1.25f), 10f, 4f)
                    is SPara -> if (b.style != SStyle.TAG && MatrixText.pieces(b.text) != null) {
                        val from = margin + 16f * b.level
                        val end = margin + contentW
                        val gap = 7f
                        val rowH = 17f
                        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bodyPaint.color; strokeWidth = 1f; style = Paint.Style.STROKE }
                        val thin = Paint(stroke).apply { strokeWidth = 0.7f; alpha = 150 }
                        class Part(val w: Float, val h: Float, val draw: (Canvas, Float, Float) -> Unit)
                        val parts = (if (b.marker.isEmpty()) emptyList() else listOf<Any>(b.marker + " ")).plus(MatrixText.pieces(b.text)!!).map { p ->
                            if (p is MatrixText.Matrix) {
                                fun widths(paint: TextPaint) = p.rows[0].indices.map { c -> p.rows.maxOf { paint.measureText(it[c]) } }
                                fun wide(w: List<Float>, k: Float) = w.sum() + k * (12f * (w.size - 1) + 14f + if (p.split > 0) 4f else 0f)
                                // الأعرض من الصفحة يُصغّر ليسعها
                                val k = minOf(1f, (end - from) / wide(widths(bodyPaint), 1f))
                                val paint = TextPaint(bodyPaint).apply { textSize = bodyPaint.textSize * k }
                                val ws = widths(paint)
                                val total = wide(ws, k)
                                val high = p.rows.size * rowH * k + 5f
                                Part(total, high) { c, x, top ->
                                    for ((edge, d) in listOf(x to 4f, x + total to -4f)) c.drawPath(android.graphics.Path().apply {
                                        moveTo(edge + d, top); lineTo(edge, top); lineTo(edge, top + high); lineTo(edge + d, top + high)
                                    }, stroke)
                                    var at = x + 7f * k
                                    for ((ci, w) in ws.withIndex()) {
                                        if (p.split > 0 && ci == p.split) {
                                            c.drawLine(at - 4f * k, top + 2f, at - 4f * k, top + high - 2f, thin)
                                            at += 4f * k
                                        }
                                        p.rows.forEachIndexed { ri, r -> c.drawText(r[ci], at + (w - paint.measureText(r[ci])) / 2, top + 2.5f + ri * rowH * k + 12.5f * k, paint) }
                                        at += w + 12f * k
                                    }
                                }
                            } else {
                                val t = p as String
                                val paint = if (p === b.marker || t.all { it in "→←↔⇒⇔⟶ " }) markPaint else bodyPaint
                                val l = layoutOf(spanned(t, b.emphasis), paint, minOf(paint.measureText(t) + 4f, end - from).toInt() + 1, 1.45f)
                                Part(l.width.toFloat(), l.height.toFloat()) { c, x, top -> c.save(); c.translate(x, top); l.draw(c); c.restore() }
                            }
                        }
                        // أسطر المعادلة: ما لا يسعه السطر ينتقل إلى الذي بعده
                        val rows = ArrayList<ArrayList<Part>>()
                        for (p in parts) {
                            val row = rows.lastOrNull()
                            if (row != null && row.sumOf { (it.w + gap).toDouble() } + p.w <= end - from) row.add(p) else rows.add(arrayListOf(p))
                        }
                        y += 2f
                        for (row in rows) {
                            val high = row.maxOf { it.h }
                            ensure(high + 6f)
                            var x = from
                            for (p in row) {
                                p.draw(page!!.canvas, x, y + (high - p.h) / 2)
                                x += p.w + gap
                            }
                            y += high + 6f
                        }
                        y += 2f
                    } else if (b.style == SStyle.ITEM) {
                        // العلامة في الهامش والنص بجانبها، من جهة بداية النص
                        val rtl = Summary.rtl(b.text)
                        val sign = if (b.level > 0 && b.marker == "•") "–" else if (b.marker == "→" && rtl) "←" else b.marker
                        val lead = maxOf(14f, markPaint.measureText(sign) + 6f)
                        val pad = 16f * b.level
                        val parts = TextTidy.pieces(b.text, 900)
                        parts.forEachIndexed { k, part ->
                            val l = layoutOf(spanned(part, b.emphasis), bodyPaint, (contentW - pad - lead).toInt(), 1.45f)
                            ensure(l.height + 1f)
                            val c = page!!.canvas
                            if (k == 0) {
                                val m = layoutOf(sign, markPaint, lead.toInt() + 2, 1.45f)
                                c.save()
                                c.translate(if (rtl) margin + contentW - pad - markPaint.measureText(sign) else margin + pad, y)
                                m.draw(c)
                                c.restore()
                            }
                            c.save()
                            c.translate(if (rtl) margin else margin + pad + lead, y)
                            l.draw(c)
                            c.restore()
                            y += l.height + if (k == parts.lastIndex) 4f else 0f
                        }
                    } else if (b.style != SStyle.TEXT) {
                        put(layoutOf(b.text, if (b.style == SStyle.TAG) markPaint else labelPaint, contentW, 1.3f), 4f, 3f)
                    } else {
                        val whole = layoutOf(spanned(b.text, b.emphasis), bodyPaint, contentW, 1.45f)
                        if (whole.height <= pageH - 2 * margin - 20f) {
                            put(whole, 2f, 7f)
                        } else {
                            // فقرة أطول من صفحة: تُكتب جملة جملة لتنتقل بين الصفحات دون أن تُقطع
                            val parts = TextTidy.pieces(b.text, 900)
                            parts.forEachIndexed { k, part ->
                                put(
                                    layoutOf(spanned(part, b.emphasis), bodyPaint, contentW, 1.45f),
                                    if (k == 0) 2f else 0f, if (k == parts.lastIndex) 7f else 1f
                                )
                            }
                        }
                    }
                    is STable -> {
                        val cols = b.rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
                        val colW = contentW / cols
                        y += 4f
                        b.rows.forEachIndexed { ri, row ->
                            val cells = (0 until cols).map { ci ->
                                val paint = if (b.header && (ri == 0 || b.tidy && ci == 0)) cellHeadPaint else cellPaint
                                val cell = row.getOrNull(ci) ?: ""
                                val text = if (b.tidy) Summary.cellLines(cell).joinToString("\n") { q -> (if (q.marker.isEmpty()) "" else q.marker + " ") + q.text } else cell
                                layoutOf(text, paint, (colW - 10).coerceAtLeast(10), 1.25f)
                            }
                            val rowH = (cells.maxOf { it.height } + 10).toFloat()
                            ensure(rowH)
                            val c = page!!.canvas
                            if (b.header && ri == 0) c.drawRect(margin, y, margin + colW * cols, y + rowH, headFill)
                            cells.forEachIndexed { ci, l ->
                                val x = margin + ci * colW
                                c.drawRect(x, y, x + colW, y + rowH, grid)
                                c.save()
                                c.translate(x + 5f, y + 5f)
                                l.draw(c)
                                c.restore()
                            }
                            y += rowH
                        }
                        y += 8f
                    }
                    is SImage -> AreaImage.load(AppController.repo.imageFile(sec.docId, b.file), 1100)?.let { bmp ->
                        var iw = contentW * AreaImage.widthOf(b)
                        var ih = iw / b.aspect
                        val room = pageH - 2 * margin - 16f
                        if (ih > room) { iw *= room / ih; ih = room }
                        ensure(ih + 14f)
                        y += 4f
                        val x = if (docRtl) margin + contentW - iw else margin
                        val c = page!!.canvas
                        val at = RectF(x, y, x + iw, y + ih)
                        c.drawBitmap(bmp, null, at, Paint(Paint.FILTER_BITMAP_FLAG))
                        if (!b.free) c.drawRect(at, grid)
                        drawn.add(bmp)
                        y += ih + 10f
                    }
                }
            }
            }
            page?.let { out.finishPage(it) }
            page = null
            drawn.forEach { it.recycle() }
            val os = context.contentResolver.openOutputStream(uri, "wt") ?: throw IllegalStateException("output")
            os.use { out.writeTo(it) }
            return pageNo
        } finally {
            out.close()
        }
    }

    /** شدة لون التمييز الملتقط. */
    const val MARK_ALPHA = 0.55f

    /**
     * لون التمييز ممزوجًا مسبقًا بالأبيض وبشفافية كاملة، ليُرسم بمزج «ضرب»:
     * الورق الأبيض يأخذ لون التمييز والنص الداكن يبقى داكنًا تمامًا (على كل إصدارات أندرويد).
     */
    fun markColor(c: androidx.compose.ui.graphics.Color, strong: Boolean = false): androidx.compose.ui.graphics.Color {
        val k = if (strong) 0.9f else MARK_ALPHA
        return androidx.compose.ui.graphics.Color(
            red = 1f - k + k * c.red,
            green = 1f - k + k * c.green,
            blue = 1f - k + k * c.blue,
            alpha = 1f
        )
    }
}
