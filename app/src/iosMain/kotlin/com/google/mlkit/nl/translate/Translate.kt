package com.google.mlkit.nl.translate

import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions

object TranslateLanguage {
    const val ARABIC = "ar"
    const val ENGLISH = "en"
}

class TranslatorOptions private constructor(val source: String, val target: String) {
    class Builder {
        private var s = TranslateLanguage.ENGLISH
        private var t = TranslateLanguage.ARABIC
        fun setSourceLanguage(l: String) = apply { s = l }
        fun setTargetLanguage(l: String) = apply { t = l }
        fun build() = TranslatorOptions(s, t)
    }
}

/** الترجمة دون إنترنت غير متاحة على الآيباد في هذه النسخة: تُرجع خطأ فتظهر رسالة التطبيق المعتادة. */
interface Translator : AutoCloseable {
    fun translate(text: String): Task<String>
    fun downloadModelIfNeeded(): Task<Unit>
    fun downloadModelIfNeeded(conditions: DownloadConditions): Task<Unit>
}

object Translation {
    fun getClient(options: TranslatorOptions): Translator = object : Translator {
        override fun translate(text: String): Task<String> = Task.failed(UnsupportedOperationException("translation"))
        override fun downloadModelIfNeeded(): Task<Unit> = Task.failed(UnsupportedOperationException("translation"))
        override fun downloadModelIfNeeded(conditions: DownloadConditions): Task<Unit> = downloadModelIfNeeded()
        override fun close() {}
    }
}
