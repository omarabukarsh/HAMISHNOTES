package com.hamishnotes.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp

/** ارتفاع واحد لكل الأشرطة: التبويب، شريط الأدوات، شريط القلم والأشرطة العائمة، التراجع، وشريط الهاتف السفلي. */
internal val BAR_H = 48.dp

/** فوق التبويبات داخل المستند. */
internal val STRIP_TOP = 8.dp

/** في المكتبة لا شيء يتصل بالتبويبات: الأسماء أعلى بهذا، والشريط كله أقصر بـ[STRIP_LESS]. */
internal val STRIP_LIFT = 5.dp
internal val STRIP_LESS = 9.dp

/** خلفية الأداة المختارة وكل عنصر داخل الشريط: يبقى فوقها وتحتها 4. */
internal val BAR_ITEM = 40.dp

/** «حجم الأشرطة» من المظهر: كثافة مكبّرة أو مصغّرة لما بداخله، فتتبعه كل الأشرطة معًا. */
@Composable
internal fun BarScale(scale: Float = UiPrefs.toolbarScale, content: @Composable () -> Unit) {
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density * scale, d.fontScale), content = content)
}

/** ارتفاع شريط التبويبات بالبكسل كما يُقاس داخل [BarScale]: في المستند، وفي المكتبة. */
internal class StripSize(d: Density, scale: Float) {
    private val inner = Density(d.density * scale, d.fontScale)
    val doc = with(inner) { STRIP_TOP.roundToPx() + BAR_H.roundToPx() }
    val library = doc - with(inner) { STRIP_LESS.roundToPx() }
}

/** تكبير أيقونات الشريط العلوي في التابلت. */
internal val LocalToolBoost = staticCompositionLocalOf { 1f }

/** «أيقونات الأدوات» من المظهر: الأيقونة وحدها تكبر أو تصغر، ومكانها وارتفاع الشريط ثابتان. */
@Composable
internal fun ToolIconScale(scale: Float = UiPrefs.iconScale, content: @Composable () -> Unit) {
    val k = LocalToolBoost.current * scale
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density * k, d.fontScale), content = content)
}
