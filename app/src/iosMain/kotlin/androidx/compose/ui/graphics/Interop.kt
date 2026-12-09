// تحويلات أندرويد ↔ Compose على iPad (Skia في الطرفين، بلا نسخ)
package androidx.compose.ui.graphics

fun android.graphics.Bitmap.asImageBitmap(): ImageBitmap = sk.asComposeImageBitmap()
fun ImageBitmap.asAndroidBitmap(): android.graphics.Bitmap = android.graphics.Bitmap.wrap(asSkiaBitmap())
fun Path.asAndroidPath(): android.graphics.Path = android.graphics.Path.wrapSkia(asSkiaPath())
fun android.graphics.Path.asComposePath(): Path = sk.asComposePath()
