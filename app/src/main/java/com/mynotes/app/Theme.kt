package com.mynotes.app

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * الثيم المختار. NAVY = كحلي فاخر (افتراضي)، LIGHT = فاتح كلاسيكي بأشرطة رمادية فاتحة.
 * الأيقونات والخطوط والذهبي نفسها في الثيمين؛ تتغير ألوان الأشرطة والخلفيات فقط.
 */
enum class AppTheme { NAVY, LIGHT }

/** مجموعة ألوان المظهر الفاتح. الأيقونات والواجهة نفسها؛ تتغير الألوان فقط. المظهر الداكن لا يتأثر. */
class ColorScheme(
    val id: String, val nameAr: String, val nameEn: String,
    /** اللون الأساسي (الأغمق): شريط التبويبات وبطاقة الأدوات والأشرطة العائمة. */
    val deep: Color, val rail: Color,
    /** لون يصلح للنص والأيقونات على الأسطح الفاتحة (تباين 4.5:1 على الفاتح). */
    val strong: Color,
    val soft: Color, val raised: Color, val line: Color, val drawer: Color, val desk: Color,
    val textPri: Color, val textSec: Color,
    val onDeep: Color, val onDeepMuted: Color,
    val chip: Color, val sel: Color, val chromeLine: Color, val accent: Color
)

object Schemes {
    private fun c(v: Long) = Color(v)
    val Green = ColorScheme("green", "أخضر", "Green",
        c(0xFF1E4D2B), c(0xFF0F2E19), c(0xFF1E4D2B), c(0xFFE6F2EB), c(0xFFEDF6F0), c(0xFFD7E5DC), c(0xFFE1ECE5), c(0xFFE7EDE8),
        c(0xFF1B2B22), c(0xFF5F7068), c(0xFFF2F7F4), c(0xFFB9D8C4), c(0xFFA6E8BC), c(0xFF3C7A52), c(0xFF2E6340), c(0xFFA6D8B8))
    val Ocean = ColorScheme("ocean", "أزرق محيطي", "Ocean Blue",
        c(0xFF3A7F8B), c(0xFF24545D), c(0xFF2B6B76), c(0xFFE4F3F3), c(0xFFEEF8F8), c(0xFFC5E0E2), c(0xFFD6EAEB), c(0xFFE3EEEF),
        c(0xFF0F2428), c(0xFF4A6468), c(0xFFFFFFFF), c(0xFFDEF1F1), c(0xFF6EB3BE), c(0xFF2E6A75), c(0xFF2E6A75), c(0xFF6EB3BE))
    val Violet = ColorScheme("violet", "بنفسجي", "Violet",
        c(0xFF5B4B8A), c(0xFF372C5C), c(0xFF5B4B8A), c(0xFFECE8F6), c(0xFFF3F0FA), c(0xFFDAD3EC), c(0xFFE4DFF1), c(0xFFEAE7F1),
        c(0xFF20193A), c(0xFF5E5878), c(0xFFFFFFFF), c(0xFFD9D2EE), c(0xFFC9BDF0), c(0xFF7664A8), c(0xFF4A3C78), c(0xFFC9BDF0))
    val Terracotta = ColorScheme("terracotta", "طوبي", "Terracotta",
        c(0xFFA0522D), c(0xFF6B3519), c(0xFFA0522D), c(0xFFF8EBE3), c(0xFFFBF1EB), c(0xFFEBD6C9), c(0xFFF1E0D5), c(0xFFF0E6E0),
        c(0xFF33201A), c(0xFF7A5C4F), c(0xFFFFF8F3), c(0xFFF0D5C4), c(0xFFF2C4A6), c(0xFFB05A35), c(0xFF85421F), c(0xFFF2C4A6))
    val Charcoal = ColorScheme("charcoal", "فحمي", "Charcoal",
        c(0xFF3A3F47), c(0xFF22252A), c(0xFF3A3F47), c(0xFFE9EBEE), c(0xFFF1F2F4), c(0xFFD5D8DD), c(0xFFE0E3E7), c(0xFFE6E8EB),
        c(0xFF1C1F24), c(0xFF555B64), c(0xFFF4F5F7), c(0xFFCDD1D7), c(0xFFD5DAE0), c(0xFF565C66), c(0xFF4B515A), c(0xFFC8CED6))
    val Black = ColorScheme("black", "أسود", "Black",
        c(0xFF202020), c(0xFF000000), c(0xFF202020), c(0xFFEDEDED), c(0xFFF4F4F4), c(0xFFD9D9D9), c(0xFFE4E4E4), c(0xFFE8E8E8),
        c(0xFF111111), c(0xFF555555), c(0xFFFFFFFF), c(0xFFCFCFCF), c(0xFFD9D9D9), c(0xFF3A3A3A), c(0xFF3A3A3A), c(0xFFC9C9C9))
    val all = listOf(Green, Ocean, Violet, Terracotta, Charcoal, Black)
    const val CUSTOM_ID = "custom"
    fun byId(id: String?) = if (id == CUSTOM_ID) CustomColors.build() else all.firstOrNull { it.id == id } ?: Green
}

/** تباين WCAG بين لونين (1..21). */
fun contrastRatio(a: Color, b: Color): Float {
    val la = a.luminance(); val lb = b.luminance()
    return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
}

/** أسود أو أبيض أيهما أوضح فوق هذا اللون. */
fun bestOn(bg: Color): Color = if (contrastRatio(Color.Black, bg) >= contrastRatio(Color.White, bg)) Color.Black else Color.White

/** يعتّم أو يفتّح [c] حتى يبلغ التباين [min] مع [bg]. */
fun fixContrast(c: Color, bg: Color, min: Float): Color {
    if (contrastRatio(c, bg) >= min) return c
    val target = if (bg.luminance() > 0.5f) Color.Black else Color.White
    var t = 0.05f; var r = c
    while (t <= 1f) { r = androidx.compose.ui.graphics.lerp(c, target, t); if (contrastRatio(r, bg) >= min) return r; t += 0.05f }
    return target
}

/** ألوان يختارها المستخدم بنفسه (لوحة «مخصّص» في المظهر). */
object CustomColors {
    var bar by mutableStateOf(Color(0xFF3A7F8B))
    var icon by mutableStateOf(Color(0xFFFFFFFF))
    var text by mutableStateOf(Color(0xFF111111))
    var accent by mutableStateOf(Color(0xFFA6D8B8))
    var penBg by mutableStateOf<Color?>(null)
    var penFg by mutableStateOf<Color?>(null)

    fun build(): ColorScheme {
        fun mix(t: Float, to: Color = Color.White) = androidx.compose.ui.graphics.lerp(bar, to, t)
        val soft = mix(0.88f)
        return ColorScheme(
            Schemes.CUSTOM_ID, "مخصّص", "Custom",
            bar, mix(0.4f, Color.Black), fixContrast(bar, soft, 4.5f),
            soft, mix(0.93f), mix(0.75f), mix(0.84f), mix(0.9f),
            text, fixContrast(androidx.compose.ui.graphics.lerp(text, Color.White, 0.35f), Color(0xFFF5F7F8), 4.5f),
            icon, androidx.compose.ui.graphics.lerp(icon, bar, 0.25f),
            accent, mix(0.16f), mix(0.25f, Color.Black), accent
        )
    }
}

object ThemeState {
    var theme by mutableStateOf(AppTheme.NAVY)
    val light: Boolean get() = theme == AppTheme.LIGHT
    var scheme by mutableStateOf(Schemes.Green)
}

/**
 * هوية MyNotes: مجلد دراسة فاخر. كحلي داكن مثل جلد الكعب، ذهبي كختم رقيق، وورق عاجي.
 * الذهبي للخطوط الرفيعة والتحديد فقط، لا للمساحات الكبيرة.
 */
object Palette {
    // الكحلي
    private val D: Boolean get() = !ThemeState.light
    /** الكحلي: في الداكن أفتح قليلًا كي يُقرأ على الخلفيات الداكنة (والنص الأبيض عليه يبقى واضحًا). */
    val Navy: Color get() = if (D) ThemeState.scheme.sel else ThemeState.scheme.deep
    /** كعب المجلد: شريط التبويبات (وفي الكحلي الشريط الجانبي أيضًا). */
    val Ink: Color get() = ThemeState.scheme.deep
    /** الشريط الجانبي للمكتبة. */
    val Spine: Color get() = if (ThemeState.light) ThemeState.scheme.soft else Color(0xFF0A0A0A)
    val InkRaised: Color get() = if (ThemeState.light) ThemeState.scheme.raised else Color(0xFF1C1C1C)
    val InkLine: Color get() = if (ThemeState.light) ThemeState.scheme.line else Color(0xFF262626)
    /** لون النص والأيقونات على الأسطح (يبقى مقروءًا في الداكن). أما Navy فللتعبئة التي عليها نص أبيض. */
    val NavyText: Color get() = if (D) ThemeState.scheme.chip else ThemeState.scheme.strong
    val NavySoft: Color get() = if (D) androidx.compose.ui.graphics.lerp(ThemeState.scheme.rail, Color.White, 0.14f) else ThemeState.scheme.soft

    // الذهبي
    val Gold = Color(0xFFC9A44C)
    val GoldDeep: Color get() = if (D) Color(0xFFE0B84A) else Color(0xFF8C6A1F)
    val GoldSoft: Color get() = if (D) Color(0xFF3A3220) else Color(0xFFF4E9CB)

    // الورق والأسطح
    val Background: Color get() = if (ThemeState.light) Color(0xFFF5F7F8) else Color(0xFF15171C)
    /** سطح النوافذ والبطاقات (الإعدادات، الأدراج، القوائم المنسدلة): أبيض في الفاتح، فحمي في الداكن. */
    val Surface: Color get() = if (D) Color(0xFF1E2128) else Color(0xFFFAFBFC)
    val Ivory: Color get() = if (D) Color(0xFF1A1D23) else Color(0xFFFCFBF4)
    val DrawerBg: Color get() = if (D) Color(0xFF17191E) else ThemeState.scheme.drawer
    val Divider: Color get() = if (D) Color(0xFF30343D) else ThemeState.scheme.line

    /** مكتب القراءة: رمادي أزرق هادئ يُظهر بياض الصفحات. */
    val Desk: Color get() = if (ThemeState.light) ThemeState.scheme.desk else Color(0xFFDCE1E8)
    val ReaderBackground = Color(0xFFD9DEE5)
    val TabBar: Color get() = Ink
    /** خلفية شريط التبويبات: أغمق من الشريط الجانبي للمكتبة كي يظهر التبويب النشط متصلًا بما تحته. */
    val TabRail: Color get() = ThemeState.scheme.rail
    /** التبويبات غير النشطة: لون ثالث واضح بين الشريط والتبويب النشط. */
    val TabIdle: Color get() = if (ThemeState.light) Color(0xFFCFCBB6) else Color(0xFF1F1F1F)

    // النص
    val TextPrimary: Color get() = if (D) Color(0xFFE8EAEF) else ThemeState.scheme.textPri
    val TextSecondary: Color get() = if (D) Color(0xFF9AA3B2) else ThemeState.scheme.textSec
    val OnInk: Color get() = if (ThemeState.light) ThemeState.scheme.onDeep else Color(0xFFF2F2F2)
    val OnInkMuted: Color get() = if (ThemeState.light) ThemeState.scheme.onDeepMuted else Color(0xFF9A9A9A)

    val Danger = Color(0xFFB3261E)
    /** خط منقّط تحت رقم يحتاج مراجعة. */
    val Doubt: Color get() = if (D) Color(0xFFF5B041) else Color(0xFFB45309)

    // واجهة المحرر (التبويبات، بطاقة الأدوات، الأشرطة العائمة): فاتحة في المظهر الفاتح، وفحمية داكنة في الكحلي
    val ChromeBg: Color get() = ThemeState.scheme.deep
    val ChromeFg: Color get() = ThemeState.scheme.onDeep
    val ChromeMuted: Color get() = ThemeState.scheme.onDeepMuted
    /** الأداة المختارة: كحلي في الفاتح، وذهبي فاتح في الداكن. */
    val ChromeAccent: Color get() = ThemeState.scheme.chip
    /** خلفية الأداة المختارة (شريحة مينت ساطعة على الشريط الأخضر الداكن) ولون أيقونتها. */
    val ChromeChip: Color get() = ThemeState.scheme.chip
    val ChromeOnChip: Color get() = bestOn(ThemeState.scheme.chip)
    val ChromeSel: Color get() = ThemeState.scheme.sel
    val ChromeLine: Color get() = ThemeState.scheme.chromeLine
    /** شريط التبويبات ومكتب القراءة خلف الصفحات. */
    val ChromeRail: Color get() = ThemeState.scheme.rail
    // الأشرطة العائمة فوق الصفحة (القلم، التراجع، الإدراج…): أبيض بأيقونات سوداء في الفاتح، وأسود بأيقونات بيضاء في الداكن
    val BarBg: Color get() = CustomColors.penBg.takeIf { ThemeState.scheme.id == Schemes.CUSTOM_ID } ?: if (ThemeState.light) Color(0xFFFFFFFF) else Color(0xFF1C1C1C)
    val BarFg: Color get() = CustomColors.penFg.takeIf { ThemeState.scheme.id == Schemes.CUSTOM_ID } ?: if (ThemeState.light) Color(0xFF111111) else Color(0xFFF2F2F2)
    val BarMuted: Color get() = CustomColors.penFg.takeIf { ThemeState.scheme.id == Schemes.CUSTOM_ID } ?: if (ThemeState.light) Color(0xFF3A3A3A) else Color(0xFFC8C8C8)
    val BarLine: Color get() = if (ThemeState.light) Color(0xFFD5D8DD) else Color(0xFF333333)
    val BarAccent: Color get() = ThemeState.scheme.sel
    val BarOnChip: Color get() = bestOn(ThemeState.scheme.chip)
    /** لون العلامة للأزرار الممتلئة بنص أبيض (يتبع الثيم في الوضعين). */
    val Brand: Color get() = ThemeState.scheme.deep
    /** مفاتيح التبديل: مسار فاتح وإبهام داكن في الوضع الداكن كي يظهر المفعّل. */
    val TrackOn: Color get() = if (ThemeState.light) ThemeState.scheme.deep else ThemeState.scheme.chip
    val ThumbOn: Color get() = if (ThemeState.light) Color.White else Color(0xFF111111)
    /** أسطح فاتحة ثابتة سابقًا (أزرار مجزّأة، شرائح): تتبع الوضع الليلي. */
    val SoftFill: Color get() = if (ThemeState.light) Color(0xFFEEF0F4) else Color(0xFF2A2D35)
    val CreamFill: Color get() = if (ThemeState.light) Color(0xFFFBF4E2) else Color(0xFF3A3220)
    val ReaderDesk: Color get() = if (ThemeState.light) Desk else Color(0xFF121212)
}

/**
 * ألوان المكتبة: فاتح كريمي دافئ، أو داكن أسود تمامًا (يوفّر البطارية في شاشات OLED).
 */
object Lib {
    private val L get() = ThemeState.light
    val bg: Color get() = if (L) Color(0xFFF5F7F8) else Color(0xFF000000)
    val side: Color get() = if (L) ThemeState.scheme.soft else Color(0xFF0A0A0A)
    val card: Color get() = if (L) Color(0xFFFAFBFC) else Color(0xFF141414)
    val text: Color get() = if (L) ThemeState.scheme.textPri else Color(0xFFF2F2F2)
    val muted: Color get() = if (L) ThemeState.scheme.textSec else Color(0xFF9A9A9A)
    val line: Color get() = if (L) ThemeState.scheme.line else Color(0xFF262626)
    val accent: Color get() = if (L) ThemeState.scheme.accent else Color(0xFFF4C95D)
    val accentDeep: Color get() = if (L) ThemeState.scheme.strong else Color(0xFFB8860B)
    val accentSoft: Color get() = if (L) ThemeState.scheme.soft else Color(0xFF2B2410)
    val resume: Color get() = if (L) ThemeState.scheme.raised else Color(0xFF17140A)
    /** الزر الرئيسي الداكن (في الوضع الداكن يصبح فاتحًا). */
    val strong: Color get() = if (L) ThemeState.scheme.strong else Color(0xFFF2F2F2)
    val onStrong: Color get() = if (L) Color.White else Color(0xFF000000)
    val exam = Color(0xFFB0413E)
    /** أيقونات القائمة الجانبية الملوّنة (الكتب والنجمة). */
    val iconBlue: Color get() = if (L) ThemeState.scheme.sel else Color(0xFF8FA8D6)
    val study: Color get() = if (L) ThemeState.scheme.raised else Color(0xFF10141C)
    /** لون غلاف الدفتر الافتراضي. */
    val cover = Color(0xFF2F4B7C)
}

/**
 * الخط: Almarai لكل التطبيق (عربي ولاتيني بتصميم واحد).
 * Display = نفس العائلة بوزن أثقل للعناوين وأسماء المستندات.
 */
object Fonts {
    val Sans = FontFamily(
        Font(R.font.almarai_light, FontWeight.Light),
        Font(R.font.almarai_regular, FontWeight.Normal),
        Font(R.font.almarai_bold, FontWeight.Bold),
        Font(R.font.almarai_extrabold, FontWeight.ExtraBold)
    )
    /** خط يدوي للنصوص الصغيرة المائلة (Caveat). */
    val Script = FontFamily(Font(R.font.caveat_medium, FontWeight.Medium))
    val Display = FontFamily(
        Font(R.font.almarai_bold, FontWeight.Normal),
        Font(R.font.almarai_extrabold, FontWeight.Bold)
    )
}

private fun appColors() = (if (ThemeState.light) lightColorScheme() else androidx.compose.material3.darkColorScheme()).copy(
    primary = Palette.Navy,
    onPrimary = Color.White,
    primaryContainer = Palette.NavySoft,
    onPrimaryContainer = Palette.Navy,
    secondary = Palette.GoldDeep,
    onSecondary = Color.White,
    secondaryContainer = Palette.GoldSoft,
    onSecondaryContainer = Palette.GoldDeep,
    background = Palette.Background,
    onBackground = Palette.TextPrimary,
    surface = Palette.Surface,
    onSurface = Palette.TextPrimary,
    surfaceVariant = Palette.NavySoft,
    onSurfaceVariant = Palette.TextSecondary,
    surfaceContainer = Palette.Ivory,
    surfaceContainerHigh = Palette.Ivory,
    surfaceContainerHighest = Palette.Ivory,
    surfaceContainerLow = Palette.Ivory,
    outline = Palette.Divider,
    outlineVariant = Palette.Divider,
    error = Palette.Danger
)

private fun sans(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = Fonts.Sans, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight)

private fun serif(size: Int, line: Int, weight: FontWeight = FontWeight.Bold) =
    TextStyle(fontFamily = Fonts.Display, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight)

/** مقياس الخطوط: العربية تحتاج ارتفاع سطر أكبر من اللاتينية. */
private val AppType = Typography(
    displayLarge = serif(48, 64),
    displayMedium = serif(40, 54),
    displaySmall = serif(34, 46),
    headlineLarge = serif(30, 42),
    headlineMedium = serif(26, 36),
    headlineSmall = serif(22, 32),
    titleLarge = sans(20, 30, FontWeight.SemiBold),
    titleMedium = sans(16, 26, FontWeight.SemiBold),
    titleSmall = sans(14, 22, FontWeight.Medium),
    bodyLarge = sans(16, 26),
    bodyMedium = sans(14, 22),
    bodySmall = sans(12, 19),
    labelLarge = sans(14, 20, FontWeight.Medium),
    labelMedium = sans(12, 18, FontWeight.Medium),
    labelSmall = sans(11, 16, FontWeight.Medium)
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun MyNotesTheme(content: @Composable () -> Unit) {
    val theme = ThemeState.theme
    // كل الألوان (والنوافذ المنسدلة والرسائل) تتبع المظهر: فاتح أو داكن
    val scheme = remember(theme) { appColors() }
    MaterialTheme(colorScheme = scheme, typography = AppType, shapes = AppShapes, content = content)
}
