package android.content.res

class Resources private constructor() {
    val displayMetrics = android.util.DisplayMetrics()
    val configuration = Configuration()
    fun getString(id: Int) = ""
    fun getFont(id: Int): android.graphics.Typeface {
        val name = com.hamishnotes.app.R.nameOf(id) ?: throw NotFoundException("font $id")
        return android.graphics.Typeface.createFromFile(java.io.File(com.hamishnotes.app.IosPlatform.resDir, "font/$name.ttf"))
    }
    class NotFoundException(msg: String) : RuntimeException(msg)
    companion object { val instance = Resources() }
}

class Configuration {
    val screenWidthDp: Int get() = com.hamishnotes.app.IosPlatform.screenWidthDp()
    val screenHeightDp: Int get() = com.hamishnotes.app.IosPlatform.screenHeightDp()
    val smallestScreenWidthDp: Int get() = minOf(screenWidthDp, screenHeightDp)
    val orientation: Int get() = if (screenWidthDp > screenHeightDp) ORIENTATION_LANDSCAPE else ORIENTATION_PORTRAIT
    val fontScale: Float = 1f
    val densityDpi: Int = 264
    val uiMode: Int = 0
    companion object { const val ORIENTATION_PORTRAIT = 1; const val ORIENTATION_LANDSCAPE = 2; const val UI_MODE_NIGHT_MASK = 0x30; const val UI_MODE_NIGHT_YES = 0x20 }
}
