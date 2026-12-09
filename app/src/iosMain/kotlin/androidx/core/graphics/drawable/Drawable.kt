package androidx.core.graphics.drawable

fun android.graphics.drawable.Drawable.toBitmap(width: Int = 1, height: Int = 1, config: android.graphics.Bitmap.Config? = null): android.graphics.Bitmap =
    android.graphics.Bitmap.createBitmap(maxOf(1, width), maxOf(1, height), android.graphics.Bitmap.Config.ARGB_8888)
