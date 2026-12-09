package androidx.core.content

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import java.io.File

/** inline edit {} من androidx.core */
inline fun SharedPreferences.edit(commit: Boolean = false, action: SharedPreferences.Editor.() -> Unit) {
    val e = edit()
    action(e)
    if (commit) e.commit() else e.apply()
}


object ContextCompat {
    fun checkSelfPermission(context: Context, permission: String): Int = 0
    fun getMainExecutor(context: Context): java.util.concurrent.Executor = object : java.util.concurrent.Executor {
        override fun execute(command: com.hamishnotes.app.Runnable) = com.hamishnotes.app.IosPlatform.runOnMain { command.run() }
    }
}

class FileProvider { companion object {
    fun getUriForFile(context: Context, authority: String, file: File): Uri = Uri.fromFile(file)
} }
