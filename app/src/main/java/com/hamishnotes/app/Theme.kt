package com.hamishnotes.app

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

object ThemeState {
    var theme by mutableStateOf(AppTheme.NAVY)
    val light: Boolean get() = theme == AppTheme.LIGHT
}

/**
 * أسماء الألوان القديمة في الشيفرة، موجّهة الآن إلى هوية «الهامش» في Tone (DesignTokens.kt).
 * الأسماء باقية كي لا تتغير مئات المواضع، لكن معناها صار دلاليًا:
 * Navy = الحبر، Gold = خط الهامش، Ivory = سطح مرفوع، Divider = خط.
 */
object Palette {
    /** الحبر للمحتوى (نص، أيقونات، حدود). */
    val Navy: Color get() = Tone.ink
    /** الحبر للتعبئة: خلفية عليها نص أبيض. */
    val NavyFill: Color get() = Tone.inkFill
    val Ink: Color get() = Tone.sidebar
    val Spine: Color get() = Tone.sidebar
    val InkRaised: Color get() = Tone.raised
    val InkLine: Color get() = Tone.line
    val NavySoft: Color get() = Tone.inkSoft

    /** خط الهامش: العلامة الوحيدة للعنصر النشط والمختار. */
    val Gold: Color get() = Tone.margin
    val GoldDeep: Color get() = Tone.margin
    val GoldSoft: Color get() = Tone.marginSoft
    val OnGold: Color get() = Tone.onMargin

    val Background: Color get() = Tone.canvas
    val Surface: Color get() = Tone.surface
    val Ivory: Color get() = Tone.raised
    val DrawerBg: Color get() = Tone.raised
    val Divider: Color get() = Tone.line

    val Desk: Color get() = Tone.desk
    val ReaderBackground: Color get() = Tone.desk
    val TabBar: Color get() = Tone.sidebar
    /** شريط التبويبات: بلون الشريط الجانبي، والتبويب النشط بلون ما تحته فيتصل به. */
    val TabRail: Color get() = Tone.canvas
    val TabIdle: Color get() = Tone.raised

    val TextPrimary: Color get() = Tone.text
    val TextSecondary: Color get() = Tone.textMuted
    val OnInk: Color get() = Tone.text
    val OnInkMuted: Color get() = Tone.textMuted

    val Danger: Color get() = Tone.danger

    // واجهة المحرر
    val ChromeBg: Color get() = Tone.surface
    val ChromeFg: Color get() = Tone.text
    val ChromeMuted: Color get() = Tone.textMuted
    val ChromeAccent: Color get() = Tone.ink
    val ChromeSel: Color get() = Tone.inkSoft
    val ChromeLine: Color get() = Tone.line
    val SwatchLine: Color get() = Tone.swatchRing
    val ChromeRail: Color get() = Tone.desk
    val ReaderDesk: Color get() = Tone.desk
}

/** ألوان المكتبة: نفس الهوية، لا لوحة منفصلة. */
object Lib {
    val bg: Color get() = Tone.canvas
    val side: Color get() = Tone.sidebar
    val card: Color get() = Tone.surface
    val text: Color get() = Tone.text
    val muted: Color get() = Tone.textMuted
    val line: Color get() = Tone.line
    /** لون التمييز للتعبئة (زر «جديد»، المؤشرات، التحديد)؛ المحتوى فوقه onAccent. */
    val accent: Color get() = Tone.inkFill
    val onAccent: Color get() = Tone.onInk
    val accentDeep: Color get() = Tone.ink
    val accentSoft: Color get() = Tone.inkSoft
    val resume: Color get() = Tone.raised
    val strong: Color get() = Tone.text
    val onStrong: Color get() = Tone.surface
    val exam: Color get() = Tone.margin
    val iconBlue: Color get() = Tone.ink
    val study: Color get() = Tone.inkSoft
    /** غلاف الدفتر الافتراضي: الحبر الداكن نفسه في الوضعين. */
    val cover = Color(0xFF1D5C53)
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
    primary = Tone.inkFill,
    onPrimary = Tone.onInk,
    primaryContainer = Tone.inkSoft,
    onPrimaryContainer = Tone.ink,
    secondary = Tone.margin,
    onSecondary = Tone.onMargin,
    secondaryContainer = Tone.marginSoft,
    onSecondaryContainer = Tone.margin,
    tertiary = Tone.ink,
    background = Tone.canvas,
    onBackground = Tone.text,
    surface = Tone.surface,
    onSurface = Tone.text,
    surfaceVariant = Tone.raised,
    onSurfaceVariant = Tone.textMuted,
    surfaceContainerLowest = Tone.surface,
    surfaceContainerLow = Tone.surface,
    surfaceContainer = Tone.surface,
    surfaceContainerHigh = Tone.surface,
    surfaceContainerHighest = Tone.raised,
    surfaceTint = Color.Transparent,
    outline = Tone.lineStrong,
    outlineVariant = Tone.line,
    error = Tone.danger,
    scrim = Tone.scrim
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
    extraSmall = Radius.badge,
    small = Radius.chip,
    medium = Radius.item,
    large = Radius.container,
    extraLarge = Radius.dialog
)

@Composable
fun MyNotesTheme(content: @Composable () -> Unit) {
    val theme = ThemeState.theme
    // كل الألوان (والنوافذ المنسدلة والرسائل) تتبع المظهر: فاتح أو داكن
    val scheme = remember(theme) { appColors() }
    MaterialTheme(colorScheme = scheme, typography = AppType, shapes = AppShapes, content = content)
}
