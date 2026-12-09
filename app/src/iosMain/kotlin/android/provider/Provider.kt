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
