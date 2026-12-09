// Font(R.font.x) كما في أندرويد: يقرأ ملف الخط من حزمة التطبيق (مجلد font)
package androidx.compose.ui.text.font

import com.hamishnotes.app.IosPlatform
import com.hamishnotes.app.R

fun Font(resId: Int, weight: FontWeight = FontWeight.Normal, style: FontStyle = FontStyle.Normal): Font {
    val name = R.nameOf(resId) ?: error("unknown font $resId")
    val bytes = java.io.File(IosPlatform.resDir, "font/$name.ttf").readBytes()
    return androidx.compose.ui.text.platform.Font("$name-${weight.weight}", bytes, weight, style)
}
