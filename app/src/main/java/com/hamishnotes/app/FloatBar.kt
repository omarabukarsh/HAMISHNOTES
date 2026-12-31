package com.hamishnotes.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * «فتح المستندات في تبويبات» مطفأ: لا شريط تبويبات، وشريط الأدوات عائم والصفحات تمر خلفه.
 * الصفحة الأولى تبدأ من تحته، فلا يغطي أولها.
 */
internal object FloatBar {
    val TOP = 4.dp

    val on: Boolean get() = !AppController.openAsTabs

    private val prefs by lazy { AppController.appContext.getSharedPreferences("hamish_ui", android.content.Context.MODE_PRIVATE) }
    private var seen by mutableIntStateOf(0)

    /** ما يشغله الشريط من أعلى الصفحات، كما ظهر آخر مرة: المستند يُفتح في مكانه من أول إطار. */
    fun height(density: Float): Int {
        if (seen == 0) seen = prefs.getInt("float_bar", 0)
        return if (seen > 0) seen else ((FloatBar.TOP + BAR_H).value * density * UiPrefs.toolbarScale).toInt()
    }

    fun measured(px: Int) {
        if (px <= 0 || px == seen) return
        seen = px
        prefs.edit().putInt("float_bar", px).apply()
    }
}

/** الصفحة تتلاشى إلى لون المكتب قبل الساعة والبطارية. [height]: ما يشغله الشريط. */
internal fun DrawScope.drawTopFade(height: Float, at: Offset = Offset.Zero, width: Float = size.width) {
    if (height <= 0f) return
    val desk = Palette.ReaderDesk
    drawRect(
        Brush.verticalGradient(listOf(desk, desk.copy(alpha = 0f)), startY = at.y, endY = at.y + height * 0.7f),
        at, Size(width, height * 0.7f)
    )
}

/** مكان الشريط العائم قبل أن يُبنى (أثناء الفتح): لونه وشكله، بلا أزرار. */
internal fun DrawScope.drawFloatBar(height: Float, at: Offset = Offset.Zero, width: Float = size.width) {
    val k = UiPrefs.toolbarScale
    val top = FloatBar.TOP.toPx() * k
    val side = 12.dp.toPx() * k
    if (height <= top || width <= 2 * side) return
    drawRoundRect(Palette.ChromeBg, at + Offset(side, top), Size(width - 2 * side, height - top), CornerRadius(18.dp.toPx() * k))
}

/** زر المكتبة: أول الشريط العائم، مكان تبويبها. [label]: الاسم بجانب الأيقونة إن اتسع العرض. */
@Composable
internal fun FloatLibraryButton(label: Boolean) {
    val name = L("المكتبة", "Library")
    Row(
        Modifier.padding(horizontal = 2.dp).height(BAR_ITEM).pressScale().clip(RoundedCornerShape(12.dp))
            .clickable { AppController.activate(null) }.padding(horizontal = if (label) 14.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ToolIconScale { PhIcon(R.drawable.ph_books, Palette.ChromeFg, 22.dp, if (label) null else name) }
        if (label) {
            Spacer(Modifier.width(8.dp))
            Text(name, color = Palette.ChromeFg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}
