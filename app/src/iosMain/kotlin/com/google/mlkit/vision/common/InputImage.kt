package com.google.mlkit.vision.common

import android.graphics.Bitmap

class InputImage private constructor(val bitmap: Bitmap, val rotationDegrees: Int) {
    val width get() = bitmap.width
    val height get() = bitmap.height
    companion object {
        fun fromBitmap(bitmap: Bitmap, rotationDegrees: Int) = InputImage(bitmap, rotationDegrees)
    }
}
