package com.google.mlkit.vision.text.latin

import com.google.mlkit.vision.text.TextRecognizerOptionsInterface

class TextRecognizerOptions private constructor() : TextRecognizerOptionsInterface {
    class Builder { fun build() = TextRecognizerOptions() }
    companion object { val DEFAULT_OPTIONS = TextRecognizerOptions() }
}
