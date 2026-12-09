package android.provider

import android.content.ContentResolver
import android.net.Uri

object OpenableColumns { const val DISPLAY_NAME = "_display_name"; const val SIZE = "_size" }

object Settings {
    object Secure {
        const val ANDROID_ID = "android_id"
        fun getString(r: ContentResolver, key: String): String? = com.hamishnotes.app.IosPlatform.deviceId()
    }
    const val ACTION_APPLICATION_DETAILS_SETTINGS = "settings"
}

object MediaStore {
    object Images { object Media {
        val EXTERNAL_CONTENT_URI: Uri = Uri.parse("photos://images")
        const val _ID = "_id"
        const val DATE_ADDED = "date_added"
        const val DATE_TAKEN = "datetaken"
        const val DATE_MODIFIED = "date_modified"
        const val MIME_TYPE = "mime_type"
        const val SIZE = "_size"
        const val DISPLAY_NAME = "_display_name"
        const val BUCKET_DISPLAY_NAME = "bucket_display_name"
        const val ORIENTATION = "orientation"
        const val WIDTH = "width"
        const val HEIGHT = "height"
    } }
    object MediaColumns { const val _ID = "_id"; const val DISPLAY_NAME = "_display_name"; const val DATE_ADDED = "date_added"; const val SIZE = "_size" }
    const val ACTION_IMAGE_CAPTURE = "capture"
    const val EXTRA_OUTPUT = "output"
}

/** المجلدات على الآيباد مسارات ملفات عادية (بإذن الوصول من منتقي المجلد). */
object DocumentsContract {
    fun getTreeDocumentId(tree: android.net.Uri): String = ""
    fun buildDocumentUriUsingTree(tree: android.net.Uri, id: String): android.net.Uri = tree
    fun createDocument(resolver: android.content.ContentResolver, parent: android.net.Uri, mime: String, name: String): android.net.Uri? {
        val dir = java.io.File(parent.path ?: return null)
        var f = java.io.File(dir, name)
        var n = 2
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "")
        while (f.exists()) { f = java.io.File(dir, if (ext.isEmpty()) "$base ($n)" else "$base ($n).$ext"); n++ }
        return if (f.createNewFile() || f.exists()) android.net.Uri.fromFile(f) else null
    }
    fun deleteDocument(resolver: android.content.ContentResolver, uri: android.net.Uri): Boolean { return java.io.File(uri.path ?: return false).delete() }
}
