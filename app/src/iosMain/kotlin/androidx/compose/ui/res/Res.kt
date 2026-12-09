// painterResource(R.drawable.x) كما في أندرويد: يبحث عن الصورة نفسها في موارد Compose
package androidx.compose.ui.res

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import com.hamishnotes.app.R
import com.hamishnotes.app.res.Res
import com.hamishnotes.app.res.allDrawableResources

@Composable
fun painterResource(id: Int): Painter {
    val name = R.nameOf(id) ?: error("unknown drawable $id")
    val res = Res.allDrawableResources[name] ?: error("missing drawable $name")
    return org.jetbrains.compose.resources.painterResource(res)
}
