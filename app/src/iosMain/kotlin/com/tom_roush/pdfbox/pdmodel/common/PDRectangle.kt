package com.tom_roush.pdfbox.pdmodel.common

class PDRectangle(val lowerLeftX: Float, val lowerLeftY: Float, val width: Float, val height: Float) {
    constructor(width: Float, height: Float) : this(0f, 0f, width, height)
    val upperRightX get() = lowerLeftX + width
    val upperRightY get() = lowerLeftY + height
    companion object {
        val A4 = PDRectangle(595.27563f, 841.8898f)
        val LETTER = PDRectangle(612f, 792f)
    }
}
