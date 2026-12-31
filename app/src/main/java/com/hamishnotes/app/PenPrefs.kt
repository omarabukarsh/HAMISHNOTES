package com.hamishnotes.app

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * إعدادات الأقلام والممحاة والتحديد والأشكال (تُحفظ في الجهاز).
 */
object PenPrefs {
    private lateinit var sp: SharedPreferences

    // ---- القلم ----
    var lineStyle by mutableStateOf(LineStyle.SOLID); private set
    /** حدة الطرف 0..1: تدبيب بداية ونهاية خط قلم الحبر والفرشاة. */
    var sharpness by mutableStateOf(0.25f); private set
    /** حساسية الضغط 0..1 (0.5 = الافتراضي). */
    var pressure by mutableStateOf(0.5f); private set
    /** تثبيت الخط 0..1: تنعيم ارتعاش اليد أثناء الكتابة. */
    var stabilize by mutableStateOf(0f); private set
    /** ارسم ثم أبقِ القلم ثابتًا لحظة: يتحول الرسم إلى شكل مرتب. */
    var drawAndHold by mutableStateOf(true); private set
    /** «المسح بالخربشة» (RubErase.kt). */
    var rubErase by mutableStateOf(true); private set
    /** «انتشار الحبر» أثناء الكتابة بقلم الحبر والفرشاة (InkSpread.kt). */
    var inkSpread by mutableStateOf(true); private set
    /** لغة خط اليد التي يُقرأ بها (HwLang): الاثنان، أو عربي، أو إنجليزي. */
    var hwLang by mutableStateOf(HwLang.BOTH); private set

    // ---- الهايلايتر ----
    var hlStabilize by mutableStateOf(0.3f); private set
    /** الهايلايتر يرسم خطًا مستقيمًا من بداية السحب إلى نهايته. */
    var hlStraight by mutableStateOf(true); private set

    // ---- الممحاة ----
    var erasePen by mutableStateOf(true); private set
    var erasePencil by mutableStateOf(true); private set
    var eraseHighlighter by mutableStateOf(true); private set
    var eraseShapes by mutableStateOf(true); private set
    /** بعد المسح يعود إلى آخر قلم تلقائيًا. */
    var autoDeselect by mutableStateOf(false); private set

    // ---- التحديد ----
    var lassoRect by mutableStateOf(false); private set
    var lassoInk by mutableStateOf(true); private set
    var lassoHighlight by mutableStateOf(true); private set
    var lassoShapes by mutableStateOf(true); private set
    var lassoImages by mutableStateOf(true); private set
    var lassoTexts by mutableStateOf(true); private set
    var lassoStickies by mutableStateOf(true); private set

    // ---- الأشكال ----
    /** أداة الأشكال فعّالة. */
    var shapeActive by mutableStateOf(false)
    var shapeKind by mutableStateOf(ShapeKind.RECT); private set
    var shapeStyle by mutableStateOf(LineStyle.SOLID); private set
    var shapeSize by mutableStateOf(2); private set
    var shapeRounded by mutableStateOf(true); private set
    /** «تتبّع السهم للشكل»: طرف السهم يميل نحو الشكل القريب منه. */
    var arrowTrack by mutableStateOf(true); private set
    /** «إظهار الزوايا»: درجات الأشكال والخطوط المتصلة تبقى ظاهرة ما دام شريط الأشكال مفتوحًا (وإلا تظهر أثناء الرسم فقط). */
    var showAngles by mutableStateOf(false); private set
    /** ملء خفيف بلون الشكل للأشكال المغلقة (تحت الكتابة). */
    var shapeFill by mutableStateOf(false); private set
    /** شفافية ملء الأشكال (0.1..1). */
    var shapeFillAlpha by mutableStateOf(SHAPE_FILL_ALPHA); private set
    var arrowStart by mutableStateOf(ArrowHead.NONE); private set
    /** السهم يبدأ برأس مفتوح؛ «بدون» يرسم خطًا بلا رأس. */
    var arrowEnd by mutableStateOf(ArrowHead.OPEN); private set
    var shapeColor by mutableStateOf(0xFF000000.toInt()); private set

    // ---- الملاحظات اللاصقة ----
    /** وضع إضافة ملاحظة: النقرة التالية على الصفحة تضع ملاحظة. */
    var stickyActive by mutableStateOf(false)
    /** أداة النص: النقرة التالية على الصفحة تضع مربع كتابة مباشرة في مكانها. */
    var textActive by mutableStateOf(false)
    var stickyColor by mutableStateOf(0xFFF6B3B5.toInt()); private set
    var stickyStyle by mutableStateOf(0); private set
    /** الاسم الذي يظهر أسفل الملاحظات. */
    var author by mutableStateOf(""); private set

    fun changeStickyColor(v: Int) { stickyColor = v; put("sticky_color", v) }
    fun changeStickyStyle(v: Int) { stickyStyle = v; put("sticky_style", v) }
    fun changeAuthor(v: String) { author = v; put("author", v) }

    /** آخر نوع قلم (حبر/جاف/فرشاة) يظهر في زر القلم. */
    var inkPen by mutableStateOf(Tool.FOUNTAIN)
        private set

    fun noteInkPen(t: Tool) {
        if (t == Tool.FOUNTAIN || t == Tool.BALLPOINT || t == Tool.BRUSH) { inkPen = t; put("ink_pen", t.name) }
    }

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("mynotes_pens", Context.MODE_PRIVATE)
        stickyColor = sp.getInt("sticky_color", 0xFFF6B3B5.toInt())
        stickyStyle = sp.getInt("sticky_style", 0)
        author = sp.getString("author", "") ?: ""
        inkPen = try { Tool.valueOf(sp.getString("ink_pen", "FOUNTAIN")!!) } catch (t: Throwable) { Tool.FOUNTAIN }
        lineStyle = sp.getInt("line_style", 0)
        sharpness = sp.getFloat("sharpness", 0.25f)
        pressure = sp.getFloat("pressure", 0.5f)
        stabilize = sp.getFloat("stabilize", 0f)
        drawAndHold = sp.getBoolean("draw_hold", true)
        rubErase = sp.getBoolean("rub_erase", true)
        inkSpread = sp.getBoolean("ink_spread", true)
        hwLang = sp.getInt("hw_lang", HwLang.BOTH).coerceIn(0, 2)
        hlStabilize = sp.getFloat("hl_stabilize", 0.3f)
        hlStraight = sp.getBoolean("hl_straight", true)
        erasePen = sp.getBoolean("er_pen", true)
        erasePencil = sp.getBoolean("er_pencil", true)
        eraseHighlighter = sp.getBoolean("er_hl", true)
        eraseShapes = sp.getBoolean("er_shapes", true)
        autoDeselect = sp.getBoolean("auto_deselect", false)
        lassoRect = sp.getBoolean("lasso_rect", false)
        lassoInk = sp.getBoolean("ls_ink", true)
        lassoHighlight = sp.getBoolean("ls_hl", true)
        lassoShapes = sp.getBoolean("ls_shapes", true)
        lassoImages = sp.getBoolean("ls_img", true)
        lassoTexts = sp.getBoolean("ls_txt", true)
        lassoStickies = sp.getBoolean("ls_sticky", true)
        shapeKind = try { ShapeKind.valueOf(sp.getString("shape_kind", "RECT")!!) } catch (t: Throwable) { ShapeKind.RECT }
        shapeStyle = sp.getInt("shape_style", 0)
        shapeSize = sp.getInt("shape_size", 2)
        shapeRounded = sp.getBoolean("shape_round", true)
        showAngles = sp.getBoolean("shape_angles", false)
        arrowTrack = sp.getBoolean("arrow_track", true)
        shapeFill = sp.getBoolean("shape_fill", false)
        shapeFillAlpha = sp.getFloat("shape_fill_a", SHAPE_FILL_ALPHA).coerceIn(0.1f, 1f)
        arrowStart = try { ArrowHead.valueOf(sp.getString("arrow_s", "NONE")!!) } catch (t: Throwable) { ArrowHead.NONE }
        arrowEnd = savedArrowEnd(sp.getString("arrow_e2", null), sp.getString("arrow_e", null))
        shapeColor = sp.getInt("shape_color", 0xFF000000.toInt())
    }

    private fun put(k: String, v: Any) {
        if (!::sp.isInitialized) return
        val e = sp.edit()
        when (v) {
            is Boolean -> e.putBoolean(k, v)
            is Int -> e.putInt(k, v)
            is Float -> e.putFloat(k, v)
            is String -> e.putString(k, v)
        }
        e.apply()
    }

    fun changeLineStyle(v: Int) { lineStyle = v; put("line_style", v) }
    fun changeSharpness(v: Float) { sharpness = v; put("sharpness", v) }
    fun changePressure(v: Float) { pressure = v; put("pressure", v) }
    fun changeStabilize(v: Float) { stabilize = v; put("stabilize", v) }
    fun changeRubErase(v: Boolean) { rubErase = v; put("rub_erase", v) }
    fun changeInkSpread(v: Boolean) { inkSpread = v; put("ink_spread", v) }
    fun changeDrawAndHold(v: Boolean) { drawAndHold = v; put("draw_hold", v) }
    fun changeHwLang(v: Int) {
        hwLang = v.coerceIn(0, 2)
        put("hw_lang", hwLang)
        HandwritingReader.prefetch(hwLang)
    }
    fun resetPen() {
        changeLineStyle(0); changeSharpness(0.25f); changePressure(0.5f); changeStabilize(0f)
    }

    fun changeHlStabilize(v: Float) { hlStabilize = v; put("hl_stabilize", v) }
    fun changeHlStraight(v: Boolean) { hlStraight = v; put("hl_straight", v) }

    /** التثبيت حسب الأداة. */
    fun stabilizeFor(t: Tool): Float = if (t == Tool.HIGHLIGHTER) hlStabilize else stabilize

    /** خط الهايلايتر المستقيم: من أول نقطة إلى آخر نقطة. */
    fun straighten(pts: List<Pt>): List<Pt> {
        if (pts.size < 2) return pts
        val a = pts.first(); val b = pts.last()
        val n = 12
        return (0..n).map { i -> val f = i / n.toFloat(); Pt(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f, 0.5f) }
    }

    // ---- الأحجام الثلاثة السريعة لكل أداة ----
    private val slotState = androidx.compose.runtime.mutableStateMapOf<Tool, List<Int>>()

    fun slots(t: Tool): List<Int> = slotState[t] ?: run {
        val def = if (t == Tool.HIGHLIGHTER) listOf(2, 4, 7) else listOf(1, 3, 6)
        val saved = if (::sp.isInitialized) sp.getString("slots_" + t.name, null) else null
        val l = saved?.split(",")?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 3 } ?: def
        slotState[t] = l
        l
    }

    fun setSlot(t: Tool, i: Int, size: Int) {
        val l = slots(t).toMutableList()
        l[i] = size.coerceIn(0, Sizes.COUNT - 1)
        slotState[t] = l
        put("slots_" + t.name, l.joinToString(","))
    }

    fun changeErasePen(v: Boolean) { erasePen = v; put("er_pen", v) }
    fun changeErasePencil(v: Boolean) { erasePencil = v; put("er_pencil", v) }
    fun changeEraseHighlighter(v: Boolean) { eraseHighlighter = v; put("er_hl", v) }
    fun changeEraseShapes(v: Boolean) { eraseShapes = v; put("er_shapes", v) }
    fun changeAutoDeselect(v: Boolean) { autoDeselect = v; put("auto_deselect", v) }

    fun changeLassoRect(v: Boolean) { lassoRect = v; put("lasso_rect", v) }
    fun changeLassoInk(v: Boolean) { lassoInk = v; put("ls_ink", v) }
    fun changeLassoHighlight(v: Boolean) { lassoHighlight = v; put("ls_hl", v) }
    fun changeLassoShapes(v: Boolean) { lassoShapes = v; put("ls_shapes", v) }
    fun changeLassoImages(v: Boolean) { lassoImages = v; put("ls_img", v) }
    fun changeLassoTexts(v: Boolean) { lassoTexts = v; put("ls_txt", v) }
    fun changeLassoStickies(v: Boolean) { lassoStickies = v; put("ls_sticky", v) }

    fun changeShapeKind(v: ShapeKind) { shapeKind = v; put("shape_kind", v.name) }
    fun changeShapeStyle(v: Int) { shapeStyle = v; put("shape_style", v) }
    fun changeShapeSize(v: Int) { shapeSize = v; put("shape_size", v) }
    fun changeArrowTrack(v: Boolean) { arrowTrack = v; put("arrow_track", v) }
    fun changeShowAngles(v: Boolean) { showAngles = v; put("shape_angles", v) }
    fun changeShapeRounded(v: Boolean) { shapeRounded = v; put("shape_round", v) }
    fun changeShapeFill(v: Boolean) { shapeFill = v; put("shape_fill", v) }
    fun changeShapeFillAlpha(v: Float) { shapeFillAlpha = v.coerceIn(0.1f, 1f); put("shape_fill_a", shapeFillAlpha) }
    fun changeArrowStart(v: ArrowHead) { arrowStart = v; put("arrow_s", v.name) }
    fun changeArrowEnd(v: ArrowHead) { arrowEnd = v; put("arrow_e2", v.name) }

    /** «بدون» في المفتاح القديم كان الافتراض لا اختيارًا، فيصير رأسًا مفتوحًا؛ وما يُختار الآن يُحفظ في المفتاح الجديد ويُحترم. */
    internal fun savedArrowEnd(now: String?, old: String?): ArrowHead {
        fun read(v: String?) = ArrowHead.values().firstOrNull { it.name == v }
        return read(now) ?: read(old)?.takeIf { it != ArrowHead.NONE } ?: ArrowHead.OPEN
    }
    fun changeShapeColor(v: Int) { shapeColor = v; put("shape_color", v) }
    fun resetShape() {
        changeShapeStyle(0); changeShapeSize(2); changeShapeRounded(true); changeShowAngles(false); changeArrowTrack(true); changeArrowStart(ArrowHead.NONE); changeArrowEnd(ArrowHead.OPEN)
    }

    /** هل تمسح الممحاة هذا الخط حسب «فلتر الممحاة». */
    fun erasable(s: Ink): Boolean = when {
        s.shape -> eraseShapes
        s.tool == Tool.HIGHLIGHTER -> eraseHighlighter
        s.tool == Tool.PENCIL -> erasePencil
        else -> erasePen
    }

    /** هل يدخل هذا الخط في التحديد الحر. */
    fun lassoable(s: Ink): Boolean = when {
        s.shape -> lassoShapes
        s.tool == Tool.HIGHLIGHTER -> lassoHighlight
        else -> lassoInk
    }

    /** عرض الخط بالمليمتر تقريبًا (الصفحة A4 عرضها 210 مم). */
    fun mm(width: Float): String = "%.2f mm".format(java.util.Locale.US, width * 210f)

    // ---------- معالجة الكتابة ----------

    /** الضغط بعد تطبيق حساسية الضغط. */
    fun applyPressure(p: Float): Float {
        val k = pressure * 2f // 0..2
        return (0.55f + (p - 0.55f) * k).coerceIn(0.05f, 1f)
    }

    /** تدبيب طرفي الخط حسب حدة الطرف (لقلم الحبر والفرشاة). */
    fun taper(pts: List<Pt>, tool: Tool): List<Pt> {
        if (sharpness <= 0.01f || pts.size < 4 || !(tool == Tool.FOUNTAIN || tool == Tool.BRUSH)) return pts
        var total = 0f
        for (i in 1 until pts.size) total += hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
        if (total <= 0f) return pts
        val span = min(total * 0.3f, 0.02f + sharpness * 0.03f)
        val out = ArrayList<Pt>(pts.size)
        var d = 0f
        for (i in pts.indices) {
            if (i > 0) d += hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
            val fromEnd = total - d
            val f = min(1f, min(d, fromEnd) / span)
            val k = (1f - sharpness) + sharpness * f
            out.add(Pt(pts[i].x, pts[i].y, pts[i].p * k))
        }
        return out
    }
}

/** بناء نقاط الأشكال من نقطة البداية a إلى النهاية b. كل قائمة = خط مستقل. */
object ShapeBuilder {
    private fun p(x: Float, y: Float) = Pt(x, y, 0.5f)

    /**
     * [aim]: شكل قرب نهاية السهم؛ المستقيم ينحني آخره إليه ورأسه يتبع خطه، والمنكسر والمنحني يدخل خطهما نحوه.
     * [aimStart]: شكل قرب بداية السهم المستقيم.
     */
    internal fun build(kind: ShapeKind, a: Pt, b: Pt, rounded: Boolean, start: ArrowHead, end: ArrowHead, width: Float, aim: ArrowSnap.Hit? = null, aimStart: ArrowSnap.Hit? = null): List<List<Pt>> {
        val l = min(a.x, b.x); val r = maxOf(a.x, b.x)
        val t = min(a.y, b.y); val bt = maxOf(a.y, b.y)
        val cx = (l + r) / 2f; val cy = (t + bt) / 2f
        val body: List<Pt> = when (kind) {
            ShapeKind.JOINT -> listOf(p(a.x, a.y), p(b.x, b.y))
            ShapeKind.LINE -> bentLine(a, b, headLen(width), aim, aimStart)
            ShapeKind.ELBOW -> {
                val corner = if (abs(b.x - a.x) >= abs(b.y - a.y)) p(b.x, a.y) else p(a.x, b.y)
                val raw = (if (aim != null) elbowInto(a, b, aim.angle, headLen(width)) else null) ?: listOf(p(a.x, a.y), corner, p(b.x, b.y))
                if (rounded) roundCorners(raw, false) else raw
            }
            ShapeKind.CURVE -> {
                // منحنى S بين النقطتين
                val out = ArrayList<Pt>()
                val c1 = p(a.x + (b.x - a.x) * 0.5f, a.y)
                val c2 = if (aim == null) p(a.x + (b.x - a.x) * 0.5f, b.y) else {
                    // مقبض النهاية يدور نحو الشكل، فينساب الخط إليه
                    val ang = turned(if (b.x >= a.x) 0f else Math.PI.toFloat(), aim)
                    val reach = abs(b.x - a.x) * 0.5f
                    val k = reach + (hypot(b.x - a.x, b.y - a.y) * 0.42f - reach) * aim.pull
                    p(b.x - cos(ang) * k, b.y - sin(ang) * k)
                }
                for (i in 0..32) {
                    val f = i / 32f; val g = 1 - f
                    out.add(p(
                        g * g * g * a.x + 3 * g * g * f * c1.x + 3 * g * f * f * c2.x + f * f * f * b.x,
                        g * g * g * a.y + 3 * g * g * f * c1.y + 3 * g * f * f * c2.y + f * f * f * b.y
                    ))
                }
                out
            }
            ShapeKind.RECT -> closed(listOf(p(l, t), p(r, t), p(r, bt), p(l, bt)), rounded)
            ShapeKind.TRIANGLE -> closed(listOf(p(cx, t), p(r, bt), p(l, bt)), rounded)
            ShapeKind.DIAMOND -> closed(listOf(p(cx, t), p(r, cy), p(cx, bt), p(l, cy)), rounded)
            ShapeKind.CIRCLE -> {
                val rad = min(r - l, bt - t) / 2f
                // الدائرة تبدأ من نقطة البداية باتجاه السحب
                val ox = a.x + (if (b.x >= a.x) rad else -rad)
                val oy = a.y + (if (b.y >= a.y) rad else -rad)
                ellipse(ox, oy, rad, rad)
            }
            ShapeKind.ELLIPSE -> ellipse(cx, cy, (r - l) / 2f, (bt - t) / 2f)
        }
        if ((kind == ShapeKind.LINE || kind == ShapeKind.ELBOW || kind == ShapeKind.CURVE) && body.size >= 2 &&
            (start != ArrowHead.NONE || end != ArrowHead.NONE)
        ) {
            val len = headLen(width)
            var shaft = body
            val heads = ArrayList<List<Pt>>()
            // اتجاه الرأس من نقطة على الخط بعيدة بطول الرأس (لا من آخر نقطتين بعد تدوير الزاوية)
            if (end != ArrowHead.NONE) {
                val from = pointBack(body, len)
                val tip = body.last()
                heads.add(head(from, tip, end, width))
                // الخط يقف عند قاعدة المثلث
                if (end == ArrowHead.CLOSED) shaft = trimEnd(shaft, len * cos(SPREAD))
            }
            if (start != ArrowHead.NONE) {
                val rev = body.asReversed()
                heads.add(head(pointBack(rev, len), body.first(), start, width))
                if (start == ArrowHead.CLOSED) shaft = trimEnd(shaft.asReversed(), len * cos(SPREAD)).asReversed()
            }
            return listOf(shaft) + heads
        }
        return listOf(body)
    }

    /** الاتجاه [from] بعد ميله نحو الشكل. */
    private fun turned(from: Float, aim: ArrowSnap.Hit): Float = from + Joints.angleOf(from, aim.angle) * aim.pull

    /** عدد نقاط السهم المستقيم: بلا انحناء، وبانحناء عند طرف، وعند الطرفين. */
    internal val LINE_SIZES = setOf(2, 15, 28)
    private const val BEND = 0.045f

    /**
     * خط مستقيم من بدايته، ينحني جزؤه الأخير وحده برفق نحو الشكل ثم يستقيم بطول رأس السهم [head]،
     * فيبقى الرأس على امتداده. القصير يبقى مستقيمًا.
     */
    private fun bentLine(a: Pt, b: Pt, head: Float, end: ArrowSnap.Hit?, start: ArrowSnap.Hit?): List<Pt> {
        val len = hypot(b.x - a.x, b.y - a.y)
        val sides = listOfNotNull(end, start).size
        val k = if (sides == 0) 0f else ((len / head - 1.4f * sides) / 1.5f).coerceIn(0f, 1f)
        if (k == 0f) return listOf(p(a.x, a.y), p(b.x, b.y))
        val dir = atan2(b.y - a.y, b.x - a.x)
        val h = min(BEND, (len - head * sides) / sides * 0.4f)
        /** اتجاه الطرف نحو شكله. الشكل الذي تجاوزه السهم (خلفه) لا يلفّه. */
        fun toward(from: Float, hit: ArrowSnap.Hit): Float {
            val off = Joints.angleOf(from, hit.angle)
            val f = ((2.6f - abs(off)) / 1.3f).coerceIn(0f, 1f)
            return from + off * hit.pull * k * f * f * (3f - 2f * f)
        }
        val ue = end?.let { toward(dir, it) }
        val us = start?.let { toward(dir + Math.PI.toFloat(), it) }
        // نقطتا الانحناء: عندهما يلتقي الجزء المستقيم بامتداد الطرف
        val ce = if (ue == null) b else p(b.x - cos(ue) * (head + h), b.y - sin(ue) * (head + h))
        val cs = if (us == null) a else p(a.x - cos(us) * (head + h), a.y - sin(us) * (head + h))
        val mid = hypot(ce.x - cs.x, ce.y - cs.y)
        val g = min(h, mid * 0.45f)
        val mx = (ce.x - cs.x) / mid.coerceAtLeast(1e-6f) * g
        val my = (ce.y - cs.y) / mid.coerceAtLeast(1e-6f) * g
        val out = arrayListOf(p(a.x, a.y))
        fun bend(x0: Float, y0: Float, c: Pt, x1: Float, y1: Float) {
            for (i in 0..12) {
                val f = i / 12f
                val q = 1f - f
                out.add(p(q * q * x0 + 2 * q * f * c.x + f * f * x1, q * q * y0 + 2 * q * f * c.y + f * f * y1))
            }
        }
        if (us != null) bend(a.x - cos(us) * head, a.y - sin(us) * head, cs, cs.x + mx, cs.y + my)
        if (ue != null) bend(ce.x - mx, ce.y - my, ce, b.x - cos(ue) * head, b.y - sin(ue) * head)
        out.add(p(b.x, b.y))
        return out
    }

    /** سهم منكسر آخره عمودي نحو الشكل: بزاوية واحدة إن أمكن، وإلا بزاويتين. */
    private fun elbowInto(a: Pt, b: Pt, angle: Float, head: Float): List<Pt>? {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val ux = cos(angle)
        val uy = sin(angle)
        // المحور الأقرب إلى الاتجاه؛ وعند التقارب يبقى الاتجاه المرسوم فلا يتقلب
        val drawnUp = abs(dx) >= abs(dy)
        val up = if (drawnUp) abs(uy) * 1.25f >= abs(ux) else abs(uy) > abs(ux) * 1.25f
        val sx = if (up) 0f else if (ux >= 0f) 1f else -1f
        val sy = if (!up) 0f else if (uy >= 0f) 1f else -1f
        val room = head * 1.6f
        if (up && dy * sy >= head * 1.1f) return listOf(p(a.x, a.y), p(b.x, a.y), p(b.x, b.y))
        if (!up && dx * sx >= head * 1.1f) return listOf(p(a.x, a.y), p(a.x, b.y), p(b.x, b.y))
        if (hypot(dx, dy) < room) return null
        val q = p(b.x - sx * room, b.y - sy * room)
        return if (up) listOf(p(a.x, a.y), p(a.x, q.y), q, p(b.x, b.y)) else listOf(p(a.x, a.y), p(q.x, a.y), q, p(b.x, b.y))
    }

    private fun ellipse(cx: Float, cy: Float, rx: Float, ry: Float): List<Pt> =
        (0..64).map { i -> val a = (i / 64.0 * 2 * Math.PI); p(cx + rx * cos(a).toFloat(), cy + ry * sin(a).toFloat()) }

    private fun closed(corners: List<Pt>, rounded: Boolean): List<Pt> =
        if (rounded) roundCorners(corners, true) else corners + corners.first()

    /** زوايا مستديرة: كل زاوية تُستبدل بقوس صغير. */
    private fun roundCorners(pts: List<Pt>, closedShape: Boolean): List<Pt> {
        val n = pts.size
        val out = ArrayList<Pt>()
        val range = if (closedShape) 0 until n else 1 until n - 1
        if (!closedShape) out.add(pts.first())
        for (i in range) {
            val prev = pts[(i - 1 + n) % n]; val cur = pts[i]; val next = pts[(i + 1) % n]
            val d1 = hypot(cur.x - prev.x, cur.y - prev.y); val d2 = hypot(next.x - cur.x, next.y - cur.y)
            val rad = min(min(d1, d2) * 0.25f, 0.02f)
            if (rad <= 1e-5f) { out.add(cur); continue }
            val ax = cur.x + (prev.x - cur.x) / d1 * rad; val ay = cur.y + (prev.y - cur.y) / d1 * rad
            val bx = cur.x + (next.x - cur.x) / d2 * rad; val by = cur.y + (next.y - cur.y) / d2 * rad
            for (k in 0..6) {
                val f = k / 6f; val g = 1 - f
                out.add(p(g * g * ax + 2 * g * f * cur.x + f * f * bx, g * g * ay + 2 * g * f * cur.y + f * f * by))
            }
        }
        if (closedShape) out.add(out.first()) else out.add(pts.last())
        return out
    }

    /** نصف زاوية رأس السهم. */
    private const val SPREAD = 0.45f

    private fun headLen(width: Float) = 0.018f + width * 3f

    /**
     * رأس السهم عند tip، متجهاً من from. حاد دائماً (لا تدوير للزوايا)؛ المغلق مثلث مغلق
     * (يُملأ بلون الخط عند الرسم).
     */
    private fun head(from: Pt, tip: Pt, kind: ArrowHead, width: Float): List<Pt> {
        val ang = atan2(tip.y - from.y, tip.x - from.x)
        val len = headLen(width)
        val l = p(tip.x - len * cos(ang - SPREAD), tip.y - len * sin(ang - SPREAD))
        val r = p(tip.x - len * cos(ang + SPREAD), tip.y - len * sin(ang + SPREAD))
        val t = p(tip.x, tip.y)
        return if (kind == ArrowHead.CLOSED) listOf(l, t, r, l) else listOf(l, t, r)
    }

    /** نقطة على الخط تبعد dist عن آخره (مقيسة على طول الخط). */
    internal fun pointBack(pts: List<Pt>, dist: Float): Pt {
        var left = dist
        for (i in pts.size - 1 downTo 1) {
            val a = pts[i]
            val b = pts[i - 1]
            val d = hypot(b.x - a.x, b.y - a.y)
            if (d >= left && d > 0f) {
                val f = left / d
                return p(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f)
            }
            left -= d
        }
        return pts.first()
    }

    /** يقصّر الخط من آخره بمقدار dist (ليتوقف عند قاعدة رأس السهم المغلق). */
    internal fun trimEnd(pts: List<Pt>, dist: Float): List<Pt> {
        var left = dist
        for (i in pts.size - 1 downTo 1) {
            val a = pts[i]
            val b = pts[i - 1]
            val d = hypot(b.x - a.x, b.y - a.y)
            if (d >= left && d > 0f) {
                val f = left / d
                return pts.subList(0, i) + p(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f)
            }
            left -= d
        }
        return pts
    }
}
