package com.mynotes.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val PRESETS = listOf(
    0xFF1E4D2B, 0xFF3A7F8B, 0xFF5B4B8A, 0xFFA0522D, 0xFF3A3F47, 0xFF000000,
    0xFFFFFFFF, 0xFFF2F7F4, 0xFFDEF1F1, 0xFFF4C95D, 0xFFE5484D, 0xFF2F6FDB
).map { Color(it) }

private fun hexOf(c: Color) = String.format("#%06X", c.toArgb() and 0xFFFFFF)

private fun parseHex(s: String): Color? {
    val t = s.trim().removePrefix("#")
    if (t.length != 6 || !t.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
    return Color(0xFF000000.toInt() or t.toInt(16))
}

private fun toHsv(c: Color): FloatArray = FloatArray(3).also { android.graphics.Color.colorToHSV(c.toArgb(), it) }
private fun fromHsv(h: FloatArray): Color = Color(android.graphics.Color.HSVToColor(h))

/** لوحة عائمة لتجربة ألوان الواجهة مباشرة؛ التغييرات تظهر في البرنامج خلفها فور تحريكها. */
@Composable
fun ColorEditorPanel(modifier: Modifier = Modifier) {
    val c = AppController
    var collapsed by remember { mutableStateOf(false) }
    var openKey by remember { mutableStateOf<String?>("bar") }
    val page = Color(0xFFF5F7F8)

    val barOk = contrastRatio(CustomColors.icon, CustomColors.bar) >= 3f
    val textOk = contrastRatio(CustomColors.text, page) >= 4.5f
    val penBgNow = Palette.BarBg
    val penOk = contrastRatio(Palette.BarFg, penBgNow) >= 3f

    Surface(
        modifier.padding(12.dp).width(390.dp),
        shape = RoundedCornerShape(20.dp), color = Palette.Surface, shadowElevation = 18.dp,
        border = BorderStroke(1.dp, Palette.Divider)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    L("ألوان مخصّصة", "Custom colors"), fontSize = 17.sp, fontWeight = FontWeight.Bold,
                    color = Palette.TextPrimary, modifier = Modifier.weight(1f)
                )
                Pill(if (collapsed) L("توسيع", "Expand") else L("طيّ", "Collapse"), false) { collapsed = !collapsed }
                Spacer(Modifier.width(6.dp))
                Pill(L("تم", "Done"), true) { c.colorEditorOpen = false }
            }
            if (!collapsed) {
                Text(
                    L("غيّر الألوان وشاهد الأثر مباشرة في البرنامج.", "Change colors and watch the app update live."),
                    fontSize = 12.sp, color = Palette.TextSecondary, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
                )
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    ColorRow("bar", L("لون الأشرطة والتبويبات", "Bars and tabs"), CustomColors.bar, null, openKey, { openKey = it }) {
                        c.applyCustom(bar = it)
                    }
                    ColorRow("icon", L("لون الأيقونات", "Icons"), CustomColors.icon, if (barOk) null else L("الأيقونات غير واضحة على الأشرطة", "Icons are hard to see on the bars"), openKey, { openKey = it }) {
                        c.applyCustom(icon = it)
                    }
                    ColorRow("text", L("لون الخط", "Text"), CustomColors.text, if (textOk) null else L("الخط غير واضح على الصفحات الفاتحة", "Text is hard to read on light pages"), openKey, { openKey = it }) {
                        c.applyCustom(text = it)
                    }
                    ColorRow("accent", L("لون التمييز (الأداة المختارة)", "Accent (selected tool)"), CustomColors.accent, null, openKey, { openKey = it }) {
                        c.applyCustom(accent = it)
                    }
                    ColorRow(
                        "penBg", L("خلفية شريط القلم", "Pen bar background"), penBgNow, null, openKey, { openKey = it },
                        auto = CustomColors.penBg == null, onAuto = { c.applyCustom(penBg = null) }
                    ) { c.applyCustom(penBg = it) }
                    ColorRow(
                        "penFg", L("أيقونات شريط القلم", "Pen bar icons"), Palette.BarFg,
                        if (penOk) null else L("الأيقونات غير واضحة على الشريط", "Icons are hard to see on the bar"),
                        openKey, { openKey = it }, auto = CustomColors.penFg == null, onAuto = { c.applyCustom(penFg = null) }
                    ) { c.applyCustom(penFg = it) }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill(L("تصحيح تلقائي", "Auto-fix"), false) {
                        c.applyCustom(
                            icon = fixContrast(CustomColors.icon, CustomColors.bar, 3f),
                            text = fixContrast(CustomColors.text, page, 4.5f),
                            penFg = CustomColors.penFg?.let { fixContrast(it, penBgNow, 3f) }
                        )
                    }
                    Pill(L("إعادة الضبط", "Reset"), false) {
                        c.applyCustom(Color(0xFF3A7F8B), Color.White, Color(0xFF111111), Color(0xFFA6D8B8), null, null)
                    }
                }
            }
        }
    }
}

@Composable
private fun Pill(label: String, primary: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50))
            .background(if (primary) Palette.Brand else Palette.SoftFill)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (primary) Color.White else Palette.TextPrimary)
    }
}

@Composable
private fun ColorRow(
    key: String, label: String, color: Color, warning: String?, openKey: String?, setOpen: (String?) -> Unit,
    auto: Boolean? = null, onAuto: () -> Unit = {}, onChange: (Color) -> Unit
) {
    val open = openKey == key
    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .clickable { setOpen(if (open) null else key) }.padding(vertical = 6.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(26.dp).clip(CircleShape).background(color).border(1.5.dp, Palette.Divider, CircleShape))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Palette.TextPrimary)
                if (warning != null) Text("⚠ $warning", fontSize = 11.sp, color = Palette.Danger)
            }
            Text(if (auto == true) L("تلقائي", "Auto") else hexOf(color), fontSize = 12.sp, color = Palette.TextSecondary)
        }
        if (open) Picker(key, color, auto, onAuto, onChange)
    }
}

@Composable
private fun Picker(key: String, color: Color, auto: Boolean?, onAuto: () -> Unit, onChange: (Color) -> Unit) {
    var hsv by remember(key) { mutableStateOf(toHsv(color)) }
    var hex by remember(key) { mutableStateOf(hexOf(color)) }
    LaunchedEffect(color) { if (parseHex(hex) != color) hex = hexOf(color) }

    fun push(h: FloatArray) {
        hsv = h
        val col = fromHsv(h)
        onChange(col)
    }

    Column(Modifier.padding(start = 4.dp, end = 4.dp, bottom = 6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 4.dp)) {
            PRESETS.take(6).forEach { p -> Swatch(p) { hsv = toHsv(p); onChange(p) } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 4.dp)) {
            PRESETS.drop(6).forEach { p -> Swatch(p) { hsv = toHsv(p); onChange(p) } }
        }
        HsvSlider(L("اللون", "Hue"), hsv[0], 0f, 360f) { push(floatArrayOf(it, hsv[1], hsv[2])) }
        HsvSlider(L("التشبّع", "Saturation"), hsv[1], 0f, 1f) { push(floatArrayOf(hsv[0], it, hsv[2])) }
        HsvSlider(L("السطوع", "Brightness"), hsv[2], 0f, 1f) { push(floatArrayOf(hsv[0], hsv[1], it)) }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            BasicTextField(
                value = hex, onValueChange = { t ->
                    hex = t
                    parseHex(t)?.let { hsv = toHsv(it); onChange(it) }
                },
                singleLine = true,
                textStyle = TextStyle(color = Palette.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                cursorBrush = SolidColor(Palette.TextPrimary),
                modifier = Modifier.width(110.dp).clip(RoundedCornerShape(10.dp)).background(Palette.SoftFill)
                    .padding(horizontal = 12.dp, vertical = 9.dp)
            )
            if (auto != null) {
                Spacer(Modifier.width(8.dp))
                Pill(L("تلقائي", "Auto"), auto) { onAuto() }
            }
        }
    }
}

@Composable
private fun Swatch(c: Color, onClick: () -> Unit) {
    Box(Modifier.size(30.dp).clip(CircleShape).background(c).border(1.5.dp, Palette.Divider, CircleShape).clickable(onClick = onClick))
}

@Composable
private fun HsvSlider(label: String, value: Float, min: Float, max: Float, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 12.sp, color = Palette.TextSecondary, modifier = Modifier.width(64.dp))
        Slider(
            value = value, onValueChange = onChange, valueRange = min..max,
            modifier = Modifier.weight(1f).height(28.dp),
            colors = SliderDefaults.colors(thumbColor = Palette.Brand, activeTrackColor = Palette.Brand, inactiveTrackColor = Palette.SoftFill)
        )
    }
}
