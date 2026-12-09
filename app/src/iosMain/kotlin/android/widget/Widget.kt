package android.widget

class Toast private constructor() {
    fun show() {}
    companion object {
        const val LENGTH_SHORT = 0; const val LENGTH_LONG = 1
        fun makeText(c: android.content.Context, text: CharSequence, d: Int) = Toast()
    }
}
