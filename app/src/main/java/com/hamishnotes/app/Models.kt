package com.hamishnotes.app

import androidx.compose.ui.graphics.Color

enum class Tool { BALLPOINT, FOUNTAIN, PENCIL, HIGHLIGHTER, ERASER, LASER, BRUSH }

/** نمط الخط: متصل، متقطع، منقّط. */
object LineStyle {
    const val SOLID = 0
    const val DASHED = 1
    const val DOTTED = 2
}

/** أشكال أداة «الأشكال». */
enum class ShapeKind { LINE, ELBOW, CURVE, RECT, CIRCLE, TRIANGLE, DIAMOND, ELLIPSE }

/** شكل مغلق (له داخل يمكن ملؤه). */
fun ShapeKind.closed(): Boolean = this != ShapeKind.LINE && this != ShapeKind.ELBOW && this != ShapeKind.CURVE

/** رأس السهم في طرف الخط. */
enum class ArrowHead { NONE, OPEN, CLOSED }

/**
 * ملاحظة لاصقة على الصفحة: مربع ملوّن يُكتب عليه بالقلم.
 * x, y, w, h نسبية لعرض الصفحة؛ ink بإحداثيات نسبية لعرض الملاحظة (0..1).
 * style: 0 سادة، 1 بشريط جانبي، 2 مسطّرة، 3 مربعات.
 */
data class StickyNote(
    val id: String,
    val page: Int,
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    val color: Int,
    val style: Int = 0,
    val collapsed: Boolean = false,
    val author: String = "",
    val ink: List<Ink> = emptyList(),
    /** نص مكتوب بلوحة المفاتيح. */
    val text: String = ""
)

/** حجم خط نص الملاحظة (نسبة لعرض الصفحة). */
fun StickyNote.textSize(): Float = (w * 0.075f).coerceIn(0.008f, 0.03f)

/** نص الملاحظة كمربع نص (للتصدير). */
fun StickyNote.textBox(): TextBox? =
    if (collapsed || text.isBlank()) null
    else TextBox("note-" + id, page, x + w * 0.06f, y + w * 0.06f, w * 0.88f, text, androidx.compose.ui.graphics.Color(0xFF1F2933), textSize())

/** خطوط الملاحظة بإحداثيات الصفحة. */
fun StickyNote.pageInk(): List<Ink> =
    if (collapsed) emptyList() else ink.map { s -> s.copy(pts = s.pts.map { Pt(x + it.x * w, y + it.y * w, it.p) }, width = s.width * w) }

/** عنوان في فهرس المستند (قابل للتعديل): page = رقم الصفحة الحالي. */
data class OutlineEntry(val title: String, val level: Int, val page: Int)

/** نمط الليزر: نقطة متوهجة، أو خط مستمر يتلاشى بعد ثانية ونصف. */
enum class LaserMode { DOT, LINE }

/** نمط الممحاة: STROKE يمسح الخط المرسوم دفعة واحدة كاملًا، AREA يمسح الجزء الذي تلمسه فقط. */
enum class EraserMode { STROKE, AREA }

/** شكل شريط الأدوات: الكلاسيكي (القلم والهايلايتر زرّان)، أو شريط ثانٍ لكل الأقلام يظهر عند الضغط على القلم. */
enum class ToolbarStyle { CLASSIC, PEN_BAR }

/** الأقلام العادية الثلاثة (جاف، حبر، رصاص). */
fun Tool.isPen(): Boolean =
    this == Tool.BALLPOINT || this == Tool.FOUNTAIN || this == Tool.PENCIL || this == Tool.BRUSH

data class Pt(val x: Float, val y: Float, val p: Float)

/** كل الإحداثيات نسبية لعرض الصفحة (x و y كلاهما مقسوم على العرض). */
data class Ink(
    val pts: List<Pt>,
    val color: Color,
    val width: Float,
    val tool: Tool = Tool.FOUNTAIN,
    /** وقت كتابة الخط (للربط بتسجيل الصوت)؛ 0 = غير معروف. */
    val t: Long = 0L,
    /** نمط الخط (LineStyle). */
    val style: Int = LineStyle.SOLID,
    /** رُسم بأداة الأشكال أو حُوّل إلى شكل. */
    val shape: Boolean = false,
    /**
     * حرف مملوء من خط (تجميل خط اليد): النقاط حدود شكل الحرف (InkFill)، ويُرسم مملوءاً.
     * width هنا تعريض إضافي حول الحرف (0 = بلا).
     */
    val fill: Boolean = false,
    /**
     * للحروف المملوءة: خط قاعدة السطر وحجم الخط كنسبة من ارتفاع حدود هذا الحرف
     * (فتبقى صحيحة بعد تحريك الحرف أو تكبيره بالتحديد الحر). -1 = غير معروف.
     */
    val lineF: Float = -1f,
    val emF: Float = 0f,
    /** شكل مغلق بملء خفيف بلونه (يُرسم تحت الكتابة). */
    val shapeFill: Boolean = false,
    /** شفافية ملء الشكل (0..1). */
    val fillAlpha: Float = SHAPE_FILL_ALPHA,
    /** للحروف المحوّلة: الكلمة التي ينتمي إليها الحرف ورقمها (لقراءة الصفحة والتمييز والبحث). */
    val word: String = "",
    val wid: Long = 0L
)

/** صورة مضافة فوق صفحة. x و y الزاوية العليا اليسرى، w العرض، aspect = العرض ÷ الارتفاع. */
data class ImageItem(
    val id: String,
    val file: String,
    val page: Int,
    val x: Float,
    val y: Float,
    val w: Float,
    val aspect: Float
)

/** مستطيل بإحداثيات نسبية لعرض الصفحة. */
data class MarkRect(val l: Float, val t: Float, val r: Float, val b: Float)

/**
 * تمييز ملتقط على النص: مستطيلات خلف الأسطر المميزة، مع النص نفسه.
 * يظهر في درج «ملخصات» الخاص بالمستند. text قابل للتعديل من الدرج.
 */
data class TextMark(
    val id: String,
    val page: Int,
    val rects: List<MarkRect>,
    val color: Color,
    val text: String,
    val createdAt: Long,
    /** 1 عادي، 2 مهم (ظُلّل مرتين): يظهر بخط عريض وتظليل أقوى. */
    val level: Int = 1,
    /** أجزاء من النص ظُلّلت مرة ثانية؛ تظهر بخط عريض في الملخص. */
    val emphasis: List<String> = emptyList(),
    /** مستطيلات الأجزاء المظللة مرة ثانية (تظليل أقوى على الصفحة). */
    val strongRects: List<MarkRect> = emptyList(),
    /** false = تمييز على الصفحة فقط، لا يظهر في الملخصات. */
    val inSummary: Boolean = true,
    /** صورة مقصوصة من الصفحة بدل النص (rects فارغة: لا يُرسم شيء على الصفحة). */
    val image: MarkImage? = null,
    /** من أين جاءت فقرات النص في القراءة المحسّنة (null = غير معروف). */
    val source: MarkSource? = null
) {
    /** موضع البداية على الصفحة (لترتيب الملخص والانتقال إليه). */
    val top: Float get() = image?.box?.t ?: rects.minOfOrNull { it.t } ?: 0f
    val left: Float get() = image?.box?.l ?: rects.minOfOrNull { it.l } ?: 0f
}

/**
 * موضع فقرة من نص التمييز في صفحتها: جزؤها (block)، وأول كلمة وآخر كلمة مظللة منه (في الجدول: الصفوف)، وعدد كلماته كلها.
 * kind نوع الجزء (RichKind، أو A لأسهم المخطط)، و edge = في رأس الصفحة أو تذييلها.
 */
data class MarkPart(val block: Int, val from: Int, val to: Int, val size: Int, val kind: Char, val edge: Boolean) {
    /** بدأ التظليل بعد بداية الجزء. */
    val cut: Boolean get() = from > 0
    val ended: Boolean get() = to >= size - 1
}

/** parts فقرة بفقرة كما في النص؛ page بصمة القراءة التي أُخذت منها (لا تُقارن مواضع من قراءتين مختلفتين). */
data class MarkSource(val page: Int, val parts: List<MarkPart>) {
    fun toInts(): List<Int> = listOf(page) + parts.flatMap { listOf(it.block, it.from, it.to, it.size, it.kind.code, if (it.edge) 1 else 0) }

    companion object {
        fun of(v: List<Int>): MarkSource? = if (v.isEmpty() || v.size % 6 != 1) null else MarkSource(
            v[0], v.drop(1).chunked(6).map { MarkPart(it[0], it[1], it[2], it[3], it[4].toChar(), it[5] == 1) }
        )
    }
}

/**
 * صورة في الملخص: اسم ملفها في صور المستند، وموضعها من الصفحة، ونسبة العرض إلى الارتفاع.
 * free = شكل حر (بلا إطار). بعد حذف صفحتها تبقى في الملخص مكانها (box.t ≥ GONE).
 */
data class MarkImage(val file: String, val box: MarkRect, val aspect: Float, val free: Boolean) {
    val gone: Boolean get() = box.t >= GONE

    companion object { const val GONE = 100f }
}

/*
 * صيغة نص التمييز (قابلة للتعديل من الملخصات):
 *   فقرة عن فقرة بسطر فارغ، والسطر داخل الفقرة يُدمج عند الترتيب.
 *   "# " في أول الفقرة = عنوان (نص أكبر من نص الصفحة)، و"## " عنوان فرعي.
 *   العلامة الخفية (RichText.VERBATIM) في أول الفقرة = بند أو معادلة أو سهم، والفراغات بعدها مستوى البند؛
 *   وفي أول سطر داخل الفقرة = بداية سطر مقصودة.
 *   صفوف الجدول: الخلايا يفصلها " | ".
 */

/** مربع نص مكتوب بالكيبورد فوق صفحة. x و y الزاوية العليا، w العرض، size حجم الخط نسبةً لعرض الصفحة. */
data class TextBox(
    val id: String,
    val page: Int,
    val x: Float,
    val y: Float,
    val w: Float,
    val text: String,
    val color: Color,
    val size: Float,
    /** ملاحظة لاصقة: تظهر أيقونة صغيرة مطوية، وتُفتح بالنقر. */
    val sticky: Boolean = false,
    /** رابط إلى مستند (معرّفه) وصفحة فيه؛ null = ليس رابطًا. */
    val linkDoc: String? = null,
    val linkPage: Int = 0,
    /** اسم الخط من مكتبة الخطوط؛ فارغ = الخط الافتراضي. */
    val font: String = "",
    /** الكتابة اليدوية التي حُوّلت إلى هذا النص (لإرجاعها)؛ فارغة لمربعات النص العادية. */
    val ink: List<Ink> = emptyList(),
    /** بدائل القراءة لكل كلمة متحولة (للتصحيح بالنقر): الكلمة ← قراءات أخرى لها. */
    val alts: Map<String, List<String>> = emptyMap(),
    /** نمط النص: عريض، مائل، تحته خط. */
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    /** المحاذاة: 0 البداية، 1 الوسط، 2 النهاية. */
    val align: Int = 0
)

/** عشرة أحجام لكل أداة. للممحاة القيمة هي نصف القطر، وللهايلايتر عرض الشريط. */
object Sizes {
    const val COUNT = 10

    fun width(tool: Tool, index: Int): Float {
        val i = index.coerceIn(0, COUNT - 1)
        return when (tool) {
            Tool.HIGHLIGHTER -> 0.010f + i * 0.0035f
            Tool.ERASER -> 0.006f + i * 0.004f
            Tool.LASER -> 0.004f + i * 0.0015f
            else -> 0.0012f + i * 0.0009f
        }
    }
}

// ---------- القراءة الضوئية (OCR) ----------

data class OcrWord(
    val text: String,
    val l: Float,
    val t: Float,
    val r: Float,
    val b: Float,
    val line: Int,
    /** خط عريض في ملف PDF (لاكتشاف العناوين الفرعية في ترتيب الملخص). */
    val bold: Boolean = false,
    /** خط مائل. */
    val italic: Boolean = false,
    /** تحته خط (من تحليل صورة الصفحة). */
    val underline: Boolean = false,
    /** لون الحبر RGB (0xRRGGBB)، -1 = غير معروف. */
    val color: Int = -1,
    /** ثقة القراءة الضوئية 0..1، -1 = غير معروفة (نص رقمي من الملف ثقته كاملة). */
    val conf: Float = -1f,
    /** رقم كتلة النص (ترتيب القراءة بين الأعمدة والفقرات). */
    val block: Int = 0
) {
    /** الكلمة بنصها ومكانها دون أنماطها (للمقارنة). */
    fun plain() = OcrWord(text, l, t, r, b, line)
}

/** شكل على الصفحة: خط أفقي (0) أو رأسي (1) من تحليل الصورة (حدود جداول، فواصل، خطوط مخططات). نسبيًا لعرض الصفحة. */
data class OcrShape(val kind: Int, val l: Float, val t: Float, val r: Float, val b: Float)

data class OcrPage(val words: List<OcrWord>, val version: Int, val shapes: List<OcrShape> = emptyList())

/** نقطة أضافها المستخدم من تحديد نص إلى الخريطة الذهنية، مع عنوانها في المستند إن عُرف. */
data class MindNote(val id: String, val page: Int, val text: String, val title: String?, val sub: String?)

data class SearchHit(val page: Int, val start: Int, val end: Int)

data class TextSelection(val page: Int, val start: Int, val end: Int)

// ---------- المكتبة ----------

/**
 * أنواع المستندات. للإضافة لاحقًا (DOCX / PPTX) يكفي تحويل supported إلى true
 * وتوفير مسار فتح/تحويل للنوع الجديد في المستودع.
 */
enum class DocType(val ext: String, val mime: String, val supported: Boolean) {
    PDF("pdf", "application/pdf", true),
    DOCX("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", false),
    PPTX("pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation", false);

    companion object {
        fun fromExt(ext: String): DocType? =
            values().firstOrNull { it.ext.equals(ext, ignoreCase = true) }
    }
}

data class DocEntry(
    val id: String,
    val name: String,
    val type: DocType,
    val fileName: String,
    val sizeBytes: Long,
    val pageCount: Int,
    val addedAt: Long,
    val lastOpened: Long,
    val favorite: Boolean,
    val lastPage: Int,
    val isNote: Boolean = false,
    /** مجموع وقت القراءة الفعلي بالمللي ثانية. */
    val readMs: Long = 0L,
    /** المادة (المجلد) التي ينتمي إليها المستند؛ فارغ = بدون مادة. */
    val folder: String = "",
    /** مستند مقفل برمز أو بصمة. */
    val locked: Boolean = false,
    /** لون غلاف الدفتر في المكتبة (ARGB)؛ 0 = اللون الافتراضي. */
    val coverColor: Int = 0,
    /** ملصق على الغلاف (رمز تعبيري)؛ فارغ = بدون. */
    val sticker: String = "",
    /** تصميم الغلاف (Covers.styles)؛ -1 = التصميم الافتراضي. */
    val coverStyle: Int = -1,
    /** مصدر الغلاف (Covers.KIND_*): تصميم، أو صورة، أو صفحة من الـ PDF. */
    val coverKind: Int = 0,
    /** اسم ملف صورة الغلاف في مجلد covers؛ فارغ = بلا صورة. */
    val coverImage: String = "",
    /** خيارات غلاف الصورة أو الصفحة (Covers.F_*). */
    val coverFlags: Int = 7,
    /** رقم الصفحة المستعملة غلافًا (من 0). */
    val coverPage: Int = 0,
    /** قالب الصفحات الجديدة في المستند (Templates.encode)؛ فارغ = القالب الافتراضي. */
    val paper: String = "",
    /** خريطة ذهنية مستقلة (من «جديد»): تُفتح على الخريطة مباشرة، وكل عقدها نصوص حرة. */
    val isMap: Boolean = false
)

fun DocEntry.activityAt(): Long = maxOf(lastOpened, addedAt)

enum class LibraryFilter { RECENT, ALL, FAVORITES }

enum class SortMode { LAST_OPENED, NAME, DATE_ADDED }

// ---------- المجلدات: حقل folder = «المادة» أو «المادة/مجلد/مجلد…» بلا حد للعمق ----------

/** المادة (المستوى الأعلى) من مسار المجلد («PH343/Practical/Week 1» → «PH343»). */
fun subjectOf(folder: String): String = folder.substringBefore('/')

/** اسم المجلد الأخير في المسار، أو "" إن كان المسار مادة. */
fun sectionOf(folder: String): String = folder.substringAfterLast('/', "")

/** المجلد الأب، أو "" إن كان المسار مادة. */
fun parentOf(folder: String): String = folder.substringBeforeLast('/', "")

/** اسم المجلد نفسه (آخر جزء من المسار). */
fun leafOf(folder: String): String = folder.substringAfterLast('/')

/** عمق المجلد: 0 للمادة، 1 لما بداخلها، وهكذا. */
fun depthOf(folder: String): Int = folder.count { it == '/' }

/** هل المستند (مجلده docFolder) داخل target؟ كل مجلد يشمل كل ما تحته. */
fun inFolder(docFolder: String, target: String): Boolean =
    docFolder == target || docFolder.startsWith("$target/")

/** اسم يُعرض للمستخدم: «PH343 › Practical › Week 1». */
fun folderLabel(folder: String): String = folder.replace("/", " › ")
