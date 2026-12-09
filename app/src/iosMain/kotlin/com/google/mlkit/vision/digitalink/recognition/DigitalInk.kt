package com.google.mlkit.vision.digitalink.recognition

import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.RemoteModel
import com.hamishnotes.app.IosPlatform
import com.hamishnotes.app.IosVision
import org.jetbrains.skia.*

class Ink private constructor(val strokes: List<Stroke>) {
    class Point private constructor(val x: Float, val y: Float, val timestamp: Long?) {
        companion object {
            fun create(x: Float, y: Float) = Point(x, y, null)
            fun create(x: Float, y: Float, t: Long) = Point(x, y, t)
        }
    }
    class Stroke private constructor(val points: List<Point>) {
        class Builder {
            private val pts = ArrayList<Point>()
            fun addPoint(p: Point) = apply { pts.add(p) }
            fun build() = Stroke(pts.toList())
        }
        companion object { fun builder() = Builder() }
    }
    class Builder {
        private val list = ArrayList<Stroke>()
        fun addStroke(s: Stroke) = apply { list.add(s) }
        fun build() = Ink(list.toList())
    }
    companion object { fun builder() = Builder() }
}

class WritingArea(val width: Float, val height: Float)

class RecognitionContext private constructor(val preContext: String, val writingArea: WritingArea?) {
    class Builder {
        private var pre = ""
        private var area: WritingArea? = null
        fun setPreContext(s: String) = apply { pre = s }
        fun setWritingArea(a: WritingArea) = apply { area = a }
        fun build() = RecognitionContext(pre, area)
    }
    companion object { fun builder() = Builder() }
}

class DigitalInkRecognitionModelIdentifier private constructor(val languageTag: String) {
    companion object {
        fun fromLanguageTag(tag: String): DigitalInkRecognitionModelIdentifier? = DigitalInkRecognitionModelIdentifier(tag)
    }
}

class DigitalInkRecognitionModel private constructor(val id: DigitalInkRecognitionModelIdentifier) : RemoteModel() {
    class Builder(private val id: DigitalInkRecognitionModelIdentifier) { fun build() = DigitalInkRecognitionModel(id) }
    companion object { fun builder(id: DigitalInkRecognitionModelIdentifier) = Builder(id) }
}

class DigitalInkRecognizerOptions private constructor(val model: DigitalInkRecognitionModel) {
    class Builder(private val model: DigitalInkRecognitionModel) { fun build() = DigitalInkRecognizerOptions(model) }
    companion object { fun builder(model: DigitalInkRecognitionModel) = Builder(model) }
}

class RecognitionCandidate(val text: String, val score: Float?)
class RecognitionResult(val candidates: List<RecognitionCandidate>)

/** خط اليد على الآيباد: يُرسم الحبر صورةً ثم يُقرأ بإطار Vision. */
class DigitalInkRecognizer internal constructor(private val options: DigitalInkRecognizerOptions) : AutoCloseable {
    fun recognize(ink: Ink): Task<RecognitionResult> = recognize(ink, null)
    fun recognize(ink: Ink, context: RecognitionContext?): Task<RecognitionResult> = Task.background { run(ink) }
    override fun close() {}

    private fun run(ink: Ink): RecognitionResult {
        val pts = ink.strokes.flatMap { it.points }
        if (pts.isEmpty()) return RecognitionResult(emptyList())
        val minX = pts.minOf { it.x }; val maxX = pts.maxOf { it.x }
        val minY = pts.minOf { it.y }; val maxY = pts.maxOf { it.y }
        val bw = (maxX - minX).coerceAtLeast(1f)
        val bh = (maxY - minY).coerceAtLeast(1f)
        // ارتفاع السطر نحو 120 بكسل، مع هامش
        val scale = (120f / bh).coerceIn(0.05f, 8f).let { s -> if (bw * s > 3000f) 3000f / bw else s }
        val pad = 40
        val w = (bw * scale).toInt() + pad * 2
        val h = (bh * scale).toInt() + pad * 2
        val bmp = Bitmap()
        bmp.allocPixels(ImageInfo(w, h, ColorType.RGBA_8888, ColorAlphaType.PREMUL))
        val canvas = Canvas(bmp)
        canvas.clear(Color.WHITE)
        val paint = Paint().apply {
            color = Color.BLACK
            mode = PaintMode.STROKE
            strokeWidth = (bh * scale / 22f).coerceIn(3f, 9f)
            strokeCap = PaintStrokeCap.ROUND
            strokeJoin = PaintStrokeJoin.ROUND
            isAntiAlias = true
        }
        for (s in ink.strokes) {
            if (s.points.isEmpty()) continue
            val p = Path()
            p.moveTo((s.points[0].x - minX) * scale + pad, (s.points[0].y - minY) * scale + pad)
            if (s.points.size == 1) p.lineTo((s.points[0].x - minX) * scale + pad + 0.5f, (s.points[0].y - minY) * scale + pad)
            for (k in 1 until s.points.size) p.lineTo((s.points[k].x - minX) * scale + pad, (s.points[k].y - minY) * scale + pad)
            canvas.drawPath(p, paint)
        }
        val cg = IosPlatform.cgImageOf(bmp) ?: return RecognitionResult(emptyList())
        try {
            val tag = options.model.id.languageTag
            val lines = IosVision.recognize(cg, w, h, listOf(if (tag.startsWith("ar")) "ar" else "en-US"), maxCandidates = 5)
            if (lines.isEmpty()) return RecognitionResult(emptyList())
            if (lines.size == 1) return RecognitionResult(lines[0].candidates.map { RecognitionCandidate(it, null) })
            return RecognitionResult(listOf(RecognitionCandidate(lines.joinToString(" ") { it.text }, null)))
        } finally {
            platform.CoreGraphics.CGImageRelease(cg)
            bmp.close()
        }
    }
}

object DigitalInkRecognition {
    fun getClient(options: DigitalInkRecognizerOptions) = DigitalInkRecognizer(options)
}
