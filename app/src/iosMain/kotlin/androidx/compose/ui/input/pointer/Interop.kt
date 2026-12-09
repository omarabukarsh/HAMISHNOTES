package androidx.compose.ui.input.pointer

import androidx.compose.ui.Modifier

/** أحداث MotionEvent غير موجودة في iPad؛ القلم والإصبع يصلان عبر pointerInput. */
fun Modifier.pointerInteropFilter(requestDisallowInterceptTouchEvent: Any? = null, onTouchEvent: (android.view.MotionEvent) -> Boolean): Modifier = this
