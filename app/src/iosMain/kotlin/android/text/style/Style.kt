package android.text.style

import android.graphics.Typeface

class StyleSpan(val style: Int)
class TypefaceSpan(val typeface: Typeface?) { constructor(family: String) : this(Typeface.create(family, Typeface.NORMAL)) }
class BackgroundColorSpan(val backgroundColor: Int)
class ForegroundColorSpan(val foregroundColor: Int)
class UnderlineSpan
class RelativeSizeSpan(val sizeChange: Float)
class AbsoluteSizeSpan(val size: Int, val dip: Boolean = false)
