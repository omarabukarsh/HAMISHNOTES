package com.google.mlkit.vision.text

import android.graphics.Rect
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.hamishnotes.app.IosPlatform
import com.hamishnotes.app.IosVision

class Text(val text: String, val textBlocks: List<TextBlock>) {
    class TextBlock(val text: String, val boundingBox: Rect?, val lines: List<Line>)
    class Line(val text: String, val boundingBox: Rect?, val elements: List<Element>)
    class Element(val text: String, val boundingBox: Rect?)
}

interface TextRecognizerOptionsInterface

interface TextRecognizer : AutoCloseable {
    fun process(image: InputImage): Task<Text>
}

object TextRecognition {
    fun getClient(options: TextRecognizerOptionsInterface): TextRecognizer = object : TextRecognizer {
        override fun process(image: InputImage): Task<Text> = Task.background {
            val bmp = image.bitmap
            val cg = IosPlatform.cgImageOf(bmp.sk) ?: throw IllegalStateException("image")
            try {
                val lines = IosVision.recognize(cg, bmp.width, bmp.height, listOf("en-US", "ar"))
                fun r(l: Float, t: Float, rr: Float, b: Float) = Rect(l.toInt(), t.toInt(), rr.toInt(), b.toInt())
                val blocks = lines.map { ln ->
                    val line = Text.Line(ln.text, r(ln.l, ln.t, ln.r, ln.b), ln.words.map { Text.Element(it.text, r(it.l, it.t, it.r, it.b)) })
                    Text.TextBlock(ln.text, line.boundingBox, listOf(line))
                }
                Text(lines.joinToString("\n") { it.text }, blocks)
            } finally {
                platform.CoreGraphics.CGImageRelease(cg)
            }
        }
        override fun close() {}
    }
}
