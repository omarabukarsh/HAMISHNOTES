package com.hamishnotes.app

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * هوية «الهامش» (Margin): نظام التصميم الموحّد للتطبيق كله، المكتبة والمحرر معًا.
 *
 * الفكرة: الهامش الأحمر في دفتر الورق. سطح ورقي محايد دافئ، وحبر أخضر داكن (Verdigris) للتفاعل،
 * وخط هامش أحمر قرمزي (Vermilion) علامة وحيدة لـ«أنت هنا»: التبويب النشط، العنصر المحدد، الصفحة الحالية، التسجيل.
 * القاعدة: 60% ورق ومحايد، 30% حبر ونص، 10% هامش. لا تدرّجات زخرفية، ولا ظلال ثقيلة.
 *
 * كل لون في الواجهة يأتي من هنا (عبر Palette و Lib و MaterialTheme). قيم الضوء والظلام محسوبة بنسب تباين WCAG:
 * النص الأساسي ≥ 14:1، والثانوي ≥ 5.6:1، والحبر على السطح ≥ 7:1 في الوضعين.
 */
object Tone {
    private val light: Boolean get() = ThemeState.light
    private fun pick(l: Long, d: Long): Color = Color(if (light) l else d)

    // ── الأسطح (من الأعمق إلى الأعلى)
    /** خلفية التطبيق ومكتب القراءة حول الصفحات. */
    val canvas: Color get() = pick(0xFFF3F2EF, 0xFF0E0F11)
    /** المكتب خلف صفحات المستند: أغمق قليلًا من الخلفية كي تبرز الصفحة البيضاء. */
    val desk: Color get() = pick(0xFFE7E5E0, 0xFF0A0B0C)
    /** الشريط الجانبي للمكتبة وشريط التبويبات. */
    val sidebar: Color get() = pick(0xFFFAF9F7, 0xFF131416)
    /** البطاقات والنوافذ وشريط الأدوات. */
    val surface: Color get() = pick(0xFFFFFFFF, 0xFF18191C)
    /** سطح مرفوع داخل سطح (حقول، صفوف مجمّعة، أدراج). */
    val raised: Color get() = pick(0xFFF7F6F3, 0xFF202125)

    // ── الخطوط
    val line: Color get() = pick(0xFFE4E1DB, 0xFF2A2C30)
    val lineStrong: Color get() = pick(0xFFCFCBC3, 0xFF3B3E43)

    // ── النص
    val text: Color get() = pick(0xFF1B1E22, 0xFFECEBE7)
    val textMuted: Color get() = pick(0xFF5B6068, 0xFFA2A5AB)
    /** للزخرفة والعناصر المعطّلة فقط، لا لنص يجب قراءته. */
    val textFaint: Color get() = pick(0xFF8B9097, 0xFF6E7278)

    // ── الحبر (اللون الأساسي للتفاعل)
    /** حبر للمحتوى: نص وأيقونات وخطوط وحدود. */
    val ink: Color get() = pick(0xFF1D5C53, 0xFF6CC0AF)
    /** حبر للتعبئة: أزرار وخلفيات عليها محتوى onInk. أغمق في الداكن كي يبقى النص الأبيض واضحًا (4.9:1). */
    val inkFill: Color get() = pick(0xFF1D5C53, 0xFF2F7D70)
    val onInk: Color get() = Color.White
    /** خلفية التحديد الناعمة، والمحتوى فوقها ink. */
    val inkSoft: Color get() = pick(0xFFE2EEEB, 0xFF1B2F2B)

    // ── الهامش (العلامة الوحيدة لـ«أنت هنا»)
    val margin: Color get() = pick(0xFFB8431D, 0xFFFF865E)
    val onMargin: Color get() = pick(0xFFFFFFFF, 0xFF2A0D04)
    val marginSoft: Color get() = pick(0xFFFBE8E0, 0xFF3A2018)

    // ── الحالات
    val danger: Color get() = pick(0xFFB42318, 0xFFF97066)
    val success: Color get() = pick(0xFF1F7A4D, 0xFF5FCB8F)
    /** حدّ دوائر الألوان كي يظهر الحبر الأسود على الداكن والأبيض على الفاتح. */
    val swatchRing: Color get() = if (light) Color(0x1F000000) else Color(0x59FFFFFF)
    val scrim: Color get() = Color(0x66000000)
}

/** مقياس المسافات: أساس 4dp. لا قيم خارج المقياس إلا لمحاذاة بصرية موثّقة. */
object Space {
    val xxs = 2.dp
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
    val xxxl = 48.dp
    /** حافة المحتوى في المكتبة والإعدادات على اللوحي. */
    val gutter = 32.dp
}

/**
 * مقياس الزوايا: أحدّ من السابق، فالأداة احترافية لا لعبة.
 * الحاويات 16، العناصر داخلها 12، الشرائح 10، الشارات 6. التبويب العلوي 14.
 */
object Radius {
    val xs = 6.dp
    val sm = 10.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 22.dp
    val container = RoundedCornerShape(lg)
    val item = RoundedCornerShape(md)
    val chip = RoundedCornerShape(sm)
    val badge = RoundedCornerShape(xs)
    val dialog = RoundedCornerShape(xl)
}

/**
 * الارتفاع: الطبقات تُفصل بالحدود أولًا ثم بظل ناعم. ثلاث درجات فقط.
 * 0 = مسطح مع حد، 1 = شريط عائم فوق الصفحة، 2 = نافذة منبثقة.
 */
object Elevation {
    val flat = 0.dp
    val floating = 6.dp
    val overlay = 16.dp
}

/** سماكات الخطوط. */
object Strokes {
    val hairline = 1.dp
    val focus = 2.dp
    /** خط الهامش: علامة العنصر النشط. */
    val margin = 3.dp
}

/**
 * زمن الحركة ومنحنياتها. الحركة تجيب على فعل المستخدم فقط، والخروج أسرع من الدخول.
 * القلم لا ينتظر أي حركة: لا شيء من هذا يعمل على مسار الحبر.
 */
object Durations {
    const val instant = 90
    const val quick = 160
    const val standard = 240
    const val emphasized = 320
    /** المنحنى القياسي (Material emphasized-decelerate مبسّط). */
    val enter: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val exit: Easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    val move: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
}

/** أحجام أهداف اللمس. */
object Touch {
    /** الحد الأدنى لكل زر يُلمس بالإصبع. */
    val min = 48.dp
    /** زر شريط الأدوات: أصغر قليلًا ليتسع الشريط لكل الأدوات، ويبقى ≥ 44 مع الهامش. */
    val toolbar = 44.dp
}
