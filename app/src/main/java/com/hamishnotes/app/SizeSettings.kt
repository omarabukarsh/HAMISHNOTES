package com.hamishnotes.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

private const val MIN = 0.8f
private const val MAX = 1.3f

/**
 * أحجام الأشرطة وأيقوناتها، والمجلدات والأغلفة، ومعاينة حية فوق كل مجموعة.
 * أثناء السحب تتغير المعاينة وحدها، ويُحفظ الحجم عند رفع الإصبع: ما تحت النافذة لا يُعاد بناؤه مع كل حركة.
 */
@Composable
internal fun SizeSettings() {
    var bars by remember(UiPrefs.toolbarScale) { mutableFloatStateOf(UiPrefs.toolbarScale) }
    var icons by remember(UiPrefs.iconScale) { mutableFloatStateOf(UiPrefs.iconScale) }
    var shelf by remember(UiPrefs.libraryScale) { mutableFloatStateOf(UiPrefs.libraryScale) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { GroupLabel(L("الأشرطة", "Toolbars")) }
        Text(
            L("إعادة الأحجام", "Reset sizes"), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Palette.GoldDeep,
            modifier = Modifier.padding(top = 8.dp).clip(RoundedCornerShape(8.dp)).clickable {
                UiPrefs.resetScales(); bars = 1f; icons = 1f; shelf = 1f
            }.padding(horizontal = 6.dp, vertical = 5.dp)
        )
    }
    SettingsGroup {
        BarsPreview(bars, icons)
        SizeSlider(
            R.drawable.ph_sliders, TileGray, L("حجم الأشرطة", "Bars size"),
            L("التبويبات وشريط الأدوات وشريط القلم والتراجع معًا", "Tabs, toolbar, pen bar and undo together"),
            bars, { bars = it }
        ) { UiPrefs.changeToolbarScale(bars) }
        GroupDivider()
        SizeSlider(
            R.drawable.tool_pencil, TileBlue, L("أيقونات الأدوات", "Tool icons"),
            L("بلا تغيير ارتفاع الأشرطة", "Without changing the height of the bars"),
            icons, { icons = it }
        ) { UiPrefs.changeIconScale(icons) }
    }
    GroupLabel(L("المكتبة", "Library"))
    SettingsGroup {
        ShelfPreview(shelf)
        SizeSlider(
            R.drawable.ph_folder, TileGold, L("المجلدات والأغلفة", "Folders and covers"),
            L("الأصغر يُظهر عددًا أكبر في الصف", "Smaller shows more in each row"),
            shelf, { shelf = it }
        ) { UiPrefs.changeLibraryScale(shelf) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SizeSlider(icon: Int, color: Color, title: String, desc: String, value: Float, onChange: (Float) -> Unit, onDone: () -> Unit) {
    Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(icon, color)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Palette.TextPrimary)
                Text(desc, fontSize = 12.sp, lineHeight = 17.sp, color = Palette.TextSecondary)
            }
            Spacer(Modifier.width(10.dp))
            Text("${(value * 100).roundToInt()}%", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Palette.GoldDeep)
        }
        val fill = Palette.Gold
        val rest = Palette.Divider
        val mark = Palette.TextSecondary
        Slider(
            value = value, valueRange = MIN..MAX,
            // بالواحد في المئة، والاقتراب من 100 يقف عندها
            onValueChange = { v -> val p = (v * 100).roundToInt(); onChange(if (p in 99..101) 1f else p / 100f) },
            onValueChangeFinished = onDone,
            modifier = Modifier.padding(start = 38.dp).height(38.dp).semantics { contentDescription = title },
            thumb = {
                Box(Modifier.size(22.dp).shadow(2.dp, CircleShape).background(fill, CircleShape).border(3.dp, Palette.Surface, CircleShape))
            },
            track = { state ->
                Canvas(Modifier.fillMaxWidth().height(10.dp)) {
                    val rtl = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl
                    fun x(f: Float) = if (rtl) size.width * (1f - f) else size.width * f
                    val y = size.height / 2
                    val w = 4.dp.toPx()
                    drawLine(rest, Offset(w / 2, y), Offset(size.width - w / 2, y), w, StrokeCap.Round)
                    drawLine(fill, Offset(x(0f).coerceIn(w / 2, size.width - w / 2), y), Offset(x((state.value - MIN) / (MAX - MIN)), y), w, StrokeCap.Round)
                    // علامة الحجم العادي
                    val m = x((1f - MIN) / (MAX - MIN))
                    drawLine(mark, Offset(m, 0f), Offset(m, size.height), 2.dp.toPx(), StrokeCap.Round)
                }
            }
        )
    }
}

// ---------------------------------------------------------------- المعاينة

/** تبويب وشريط أدوات وتراجع وشريط قلم بالمقاسات الحقيقية. ارتفاعها ثابت كي لا يتحرك المقبض تحت الإصبع. */
@Composable
private fun BarsPreview(bars: Float, icons: Float) {
    Box(Modifier.fillMaxWidth().height(238.dp).clipToBounds().background(Palette.ReaderDesk).clearAndSetSemantics { }) {
        BarScale(bars) {
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxWidth().background(Palette.ChromeRail).padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 8.dp)) {
                    Row(Modifier.padding(start = 24.dp).wrapContentWidth(Alignment.Start, unbounded = true), verticalAlignment = Alignment.CenterVertically) {
                        val bg = Palette.ChromeBg
                        Row(
                            Modifier.width(170.dp).height(BAR_H).drawBehind { drawPath(tabShape(18.dp.toPx()), bg) }.padding(start = 16.dp, end = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(6.dp).background(Palette.Gold, CircleShape))
                            Spacer(Modifier.width(8.dp))
                            TabName(L("أطلس التشريح", "Anatomy atlas"), Color(0xFFEDE6D4), true, Modifier.weight(1f))
                            PhIcon(R.drawable.ph_close, Color(0xFFB4BFD0), 14.dp)
                        }
                        Spacer(Modifier.width(22.dp))
                        TabName(L("ملاحظات المحاضرة", "Lecture notes"), Color(0xFFB4BFD0), false)
                    }
                    CenterAfter(0.dp, Modifier.fillMaxWidth().height(BAR_H).background(Palette.ChromeBg, ToolbarShape), {
                        PreviewBar(Modifier, 6.dp) {
                            PreviewTool(icons) { PagesGlyph(chromeTint(false)) }
                            ToolbarSep()
                        }
                    }) { PreviewBar(Modifier, 0.dp) {
                        PreviewTool(icons, Palette.ChromeChip) { ToolGlyph(Tool.FOUNTAIN, chromeTint(true), Color(0xFFC62828), filled = true) }
                        PreviewTool(icons) { ToolGlyph(Tool.ERASER, chromeTint(false), null, filled = false) }
                        for (i in listOf(R.drawable.tool_laser, R.drawable.ph_lasso, R.drawable.ph_shapes)) PreviewTool(icons) { PhIcon(i, chromeTint(false)) }
                    } }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    Box(Modifier.fillMaxSize().padding(start = 10.dp, end = 10.dp, top = 12.dp).background(Color.White, RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)))
                    val m = Modifier.shadow(6.dp, BarShape).background(Palette.BarBg, BarShape).border(1.dp, Palette.BarLine, BarShape)
                    CenterAfter(12.dp, Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 10.dp), {
                        PreviewBar(m, 1.dp) {
                            PreviewTool(icons) { UndoGlyph(Palette.BarFg) }
                            PreviewTool(icons) { UndoGlyph(Palette.BarMuted, redo = true) }
                        }
                    }) {
                        PreviewBar(m, 1.dp) {
                            PreviewTool(icons, Palette.BarChip) { ToolGlyph(Tool.FOUNTAIN, barTint(true), Color(0xFFC62828), filled = true) }
                            PreviewTool(icons) { ToolGlyph(Tool.PENCIL, barTint(false), null, filled = false) }
                            PreviewTool(icons) { ToolGlyph(Tool.HIGHLIGHTER, barTint(false), null, filled = false) }
                            PreviewTool(icons) { PhIcon(R.drawable.ph_star, Palette.GoldDeep, 20.dp) }
                            Box(Modifier.barItem(), contentAlignment = Alignment.Center) { Box(Modifier.size(24.dp).background(Color(0xFFC62828), CircleShape)) }
                        }
                    }
                }
            }
        }
    }
}

/** شكل التبويب النشط: زاويتان علويتان، وزاويتان مقعّرتان تنسابان في الشريط تحته. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.tabShape(r: Float) = Path().apply {
    val w = size.width
    val h = size.height
    moveTo(-r, h)
    arcTo(Rect(-2 * r, h - 2 * r, 0f, h), 90f, -90f, false)
    arcTo(Rect(Offset.Zero, Size(2 * r, 2 * r)), 180f, 90f, false)
    arcTo(Rect(w - 2 * r, 0f, w, 2 * r), -90f, 90f, false)
    arcTo(Rect(w, h - 2 * r, w + 2 * r, h), 180f, -90f, false)
    close()
}

@Composable
private fun TabName(text: String, color: Color, bold: Boolean, modifier: Modifier = Modifier) = Text(
    text, fontSize = 14.sp, color = color, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, modifier = modifier
)

/** [first] في البداية و[center] في وسط العرض كما في البرنامج؛ وإن ضاق المكان جاء بعد [first] مباشرة. */
@Composable
private fun CenterAfter(gap: Dp, modifier: Modifier, first: @Composable () -> Unit, center: @Composable () -> Unit) =
    androidx.compose.ui.layout.Layout(contents = listOf(first, center), modifier = modifier) { (fm, cm), k ->
        val loose = k.copy(minWidth = 0, minHeight = 0)
        val a = fm.first().measure(loose)
        val x = a.width + gap.roundToPx()
        val b = cm.first().measure(loose.copy(maxWidth = (k.maxWidth - x).coerceAtLeast(0)))
        layout(k.maxWidth, maxOf(a.height, b.height, k.minHeight)) {
            a.placeRelative(0, 0)
            b.placeRelative(maxOf(x, (k.maxWidth - b.width) / 2), 0)
        }
    }

/** شريط بارتفاعه الحقيقي؛ ما لا يتسع يُقص عند حافته. */
@Composable
private fun PreviewBar(modifier: Modifier, pad: Dp, content: @Composable RowScope.() -> Unit) = Box(modifier.height(BAR_H).clip(BarShape)) {
    Row(Modifier.fillMaxHeight().wrapContentWidth(Alignment.Start, unbounded = true).padding(horizontal = pad), verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
private fun PreviewTool(icons: Float, chip: Color = Color.Transparent, content: @Composable () -> Unit) =
    Box(Modifier.barItem().background(chip, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) { ToolIconScale(icons, content) }

@Composable
private fun ShelfPreview(k: Float) {
    Row(
        Modifier.fillMaxWidth().height(148.dp).clipToBounds().background(Lib.bg).clearAndSetSemantics { }
            .wrapContentWidth(Alignment.Start, unbounded = true).padding(start = 16.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Bottom
    ) {
        for (n in listOf(L("تشريح", "Anatomy"), L("أدوية", "Pharmacology"))) PreviewItem(n, 98.dp * k) {
            FolderIcon(FolderColor.BLUE, 98.dp * k)
        }
        for ((n, col) in listOf(L("أطلس", "Atlas") to Color(0xFF1E4FA0), L("ملاحظات", "Notes") to Color.White, L("شرائح", "Slides") to Color(0xFF1E4FA0))) PreviewItem(n, 66.dp * k) {
            Row(Modifier.width(62.dp * k).height(80.dp * k).clip(RoundedCornerShape(5.dp)).background(col).border(1.dp, Color.Black.copy(alpha = 0.13f), RoundedCornerShape(5.dp))) {
                Spacer(Modifier.width(7.dp * k))
                Box(Modifier.width(1.5.dp).fillMaxHeight().background(Color.Black.copy(alpha = 0.2f)))
            }
        }
    }
}

@Composable
private fun PreviewItem(name: String, width: Dp, art: @Composable () -> Unit) = Column(Modifier.width(width), horizontalAlignment = Alignment.CenterHorizontally) {
    art()
    Spacer(Modifier.height(6.dp))
    FitText(name, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Lib.text)
}
