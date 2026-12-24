package com.hamishnotes.app

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit

/**
 * سطر واحد في مكان ثابت العرض: إن لم يتسع (كلمات بعض اللغات أطول) صغُر خطه حتى يتسع،
 * وأقصاه نحو ثلث الحجم، ثم «…». ما يتسع يبقى كما هو.
 */
@Composable
internal fun FitText(
    text: String, fontSize: TextUnit, color: Color, modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null, fontFamily: FontFamily? = null, lineHeight: TextUnit = TextUnit.Unspecified, textAlign: TextAlign? = null
) {
    var scale by remember(text, fontSize) { mutableStateOf(1f) }
    Text(
        text, fontSize = fontSize * scale, color = color, modifier = modifier, fontWeight = fontWeight, fontFamily = fontFamily,
        lineHeight = lineHeight, textAlign = textAlign, maxLines = 1, overflow = TextOverflow.Ellipsis,
        onTextLayout = { if (it.hasVisualOverflow && scale > 0.7f) scale *= 0.94f }
    )
}
