package com.hamishnotes.app

import kotlinx.cinterop.*
import platform.CoreGraphics.*
import platform.Foundation.*
import platform.Vision.*

/** قراءة النص من صورة بإطار Vision (بديل ML Kit على الآيباد). */
object IosVision {
    /** سطر مقروء: نصه، وكلماته بمربعاتها، بإحداثيات بكسل من أعلى اليسار. */
    class Word(val text: String, val l: Float, val t: Float, val r: Float, val b: Float)
    class Line(val text: String, val l: Float, val t: Float, val r: Float, val b: Float, val words: List<Word>, val candidates: List<String>)

    fun recognize(img: CGImageRef, w: Int, h: Int, languages: List<String>, maxCandidates: Int = 1): List<Line> = memScoped {
        val req = VNRecognizeTextRequest()
        req.recognitionLevel = VNRequestTextRecognitionLevelAccurate
        req.usesLanguageCorrection = true
        if (languages.isNotEmpty()) {
            val supported = try {
                req.supportedRecognitionLanguagesAndReturnError(null)?.map { it.toString() } ?: emptyList()
            } catch (t: Throwable) { emptyList() }
            val langs = languages.filter { l -> supported.any { it.equals(l, true) || it.startsWith(l.substringBefore('-'), true) } }
                .map { l -> supported.firstOrNull { it.equals(l, true) } ?: supported.first { it.startsWith(l.substringBefore('-'), true) } }
            if (langs.isNotEmpty()) req.recognitionLanguages = langs
        }
        val handler = VNImageRequestHandler(cGImage = img, options = emptyMap<Any?, Any>())
        val err = alloc<ObjCObjectVar<NSError?>>()
        if (!handler.performRequests(listOf(req), err.ptr)) return@memScoped emptyList()
        val out = ArrayList<Line>()
        fun box(r: CValue<CGRect>): FloatArray = r.useContents {
            floatArrayOf(
                (origin.x * w).toFloat(), ((1.0 - origin.y - size.height) * h).toFloat(),
                ((origin.x + size.width) * w).toFloat(), ((1.0 - origin.y) * h).toFloat()
            )
        }
        req.results?.forEach { o ->
            val obs = o as? VNRecognizedTextObservation ?: return@forEach
            val cands = obs.topCandidates(maxCandidates.toULong()).mapNotNull { it as? VNRecognizedText }
            val top = cands.firstOrNull() ?: return@forEach
            val s = top.string
            val lb = box(obs.boundingBox)
            val words = ArrayList<Word>()
            var i = 0
            while (i < s.length) {
                if (s[i].isWhitespace()) { i++; continue }
                var j = i
                while (j < s.length && !s[j].isWhitespace()) j++
                val wb = try {
                    top.boundingBoxForRange(NSMakeRange(i.toULong(), (j - i).toULong()), null)?.boundingBox?.let { box(it) }
                } catch (t: Throwable) { null }
                val b = wb ?: lb
                words.add(Word(s.substring(i, j), b[0], b[1], b[2], b[3]))
                i = j
            }
            out.add(Line(s, lb[0], lb[1], lb[2], lb[3], words, cands.map { it.string }))
        }
        // من أعلى لأسفل
        out.sortBy { it.t }
        out
    }
}
