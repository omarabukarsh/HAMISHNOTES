package com.hamishnotes.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** ألوان المجلدات: وجه المجلد وظهره الأغمق. يُحفظ اسم اللون، والأزرق هو الافتراضي ولا يُحفظ. */
enum class FolderColor(val face: Color, val back: Color) {
    BLUE(Color(0xFF1265DB), Color(0xFF0E52B4)),
    TEAL(Color(0xFF0E8F86), Color(0xFF0A6B64)),
    GREEN(Color(0xFF2E9E4F), Color(0xFF20763A)),
    YELLOW(Color(0xFFE0A100), Color(0xFFAD7B00)),
    ORANGE(Color(0xFFEA6A1F), Color(0xFFB54D12)),
    RED(Color(0xFFD93B3B), Color(0xFFA62828)),
    PINK(Color(0xFFD6458F), Color(0xFFA3306B)),
    PURPLE(Color(0xFF7C4DDB), Color(0xFF5B34AB));

    val label: String
        get() = when (this) {
            BLUE -> L("أزرق", "Blue")
            TEAL -> L("فيروزي", "Teal")
            GREEN -> L("أخضر", "Green")
            YELLOW -> L("أصفر", "Yellow")
            ORANGE -> L("برتقالي", "Orange")
            RED -> L("أحمر", "Red")
            PINK -> L("وردي", "Pink")
            PURPLE -> L("بنفسجي", "Purple")
        }

    /** المجلد الصغير في القوائم؛ يُبنى مرة واحدة لكل لون. */
    val icon: ImageVector by lazy {
        ImageVector.Builder("folder_$name", 24.dp, 24.dp, 24f, 24f)
            .addPath(addPathNodes("M2.5,6a1.5,1.5 0 0 1 1.5,-1.5h5.2q0.8,0 1.2,0.6l1,1.4H20a1.5,1.5 0 0 1 1.5,1.5V18a1.5,1.5 0 0 1 -1.5,1.5H4A1.5,1.5 0 0 1 2.5,18z"), fill = SolidColor(back))
            .addPath(addPathNodes("M2.5,9.5a1.5,1.5 0 0 1 1.5,-1.5h16a1.5,1.5 0 0 1 1.5,1.5V18a1.5,1.5 0 0 1 -1.5,1.5H4A1.5,1.5 0 0 1 2.5,18z"), fill = SolidColor(face))
            .addPath(addPathNodes("M5,15.5h5.5v1.4H5z"), fill = SolidColor(Color.White.copy(alpha = 0.85f)))
            .build()
    }

    companion object {
        fun of(name: String?): FolderColor = values().firstOrNull { it.name == name } ?: BLUE
    }
}

@Composable
fun FolderIcon(color: FolderColor, size: Dp) = Image(color.icon, null, Modifier.size(size))

/** لون أيقونة المجلد الخطية: لونه إن اختير له لون، وإلا [default]. */
fun folderTint(path: String, default: Color): Color = AppController.folderColors[path]?.face ?: default

/** صف الألوان الثمانية؛ المختار بحلقة وعلامة. */
@Composable
fun FolderColorRow(selected: FolderColor, ring: Color, modifier: Modifier = Modifier, onPick: (FolderColor) -> Unit) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        FolderColor.values().forEach { c ->
            val on = c == selected
            Box(
                Modifier.size(36.dp).clip(CircleShape).clickable { onPick(c) }
                    .semantics { contentDescription = c.label; this.selected = on }
                    .then(if (on) Modifier.border(2.dp, ring, CircleShape) else Modifier),
                contentAlignment = Alignment.Center
            ) {
                Box(Modifier.size(27.dp).clip(CircleShape).background(c.face), contentAlignment = Alignment.Center) {
                    if (on) PhIcon(R.drawable.ph_check, Color.White, 15.dp)
                }
            }
        }
    }
}
