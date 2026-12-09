// CompositionLocals الخاصة بأندرويد، بقيم iPad
package androidx.compose.ui.platform

import androidx.compose.runtime.staticCompositionLocalOf

val LocalContext = staticCompositionLocalOf<android.content.Context> { com.hamishnotes.app.IosActivity }
val LocalView = staticCompositionLocalOf<android.view.View> { android.view.View.root }
val LocalConfiguration = staticCompositionLocalOf<android.content.res.Configuration> { android.content.res.Configuration() }
val LocalLifecycleOwner get() = androidx.lifecycle.compose.LocalLifecycleOwner
