// عقود فتح الملفات وحفظها وطلب الأذونات، بتنفيذ iPad (نافذة «الملفات»)
package androidx.activity.result.contract

import android.net.Uri
import com.hamishnotes.app.IosPlatform

abstract class ActivityResultContract<I, O> {
    internal abstract fun launch(input: I, done: (O) -> Unit)
}

class ActivityResultContracts {
    class OpenDocument : ActivityResultContract<Array<String>, Uri?>() {
        override fun launch(input: Array<String>, done: (Uri?) -> Unit) = IosPlatform.pickDocuments(input, false) { done(it.firstOrNull()) }
    }
    class OpenDocumentTree : ActivityResultContract<Uri?, Uri?>() {
        override fun launch(input: Uri?, done: (Uri?) -> Unit) = IosPlatform.pickFolder(done)
    }
    class OpenMultipleDocuments : ActivityResultContract<Array<String>, List<Uri>>() {
        override fun launch(input: Array<String>, done: (List<Uri>) -> Unit) = IosPlatform.pickDocuments(input, true, done)
    }
    class GetContent : ActivityResultContract<String, Uri?>() {
        override fun launch(input: String, done: (Uri?) -> Unit) = IosPlatform.pickDocuments(arrayOf(input), false) { done(it.firstOrNull()) }
    }
    class GetMultipleContents : ActivityResultContract<String, List<Uri>>() {
        override fun launch(input: String, done: (List<Uri>) -> Unit) = IosPlatform.pickDocuments(arrayOf(input), true, done)
    }
    class CreateDocument(private val mime: String = "*/*") : ActivityResultContract<String, Uri?>() {
        override fun launch(input: String, done: (Uri?) -> Unit) = done(IosPlatform.createDocumentUri(input))
    }
    class RequestPermission : ActivityResultContract<String, Boolean>() {
        override fun launch(input: String, done: (Boolean) -> Unit) = done(true)
    }
    class RequestMultiplePermissions : ActivityResultContract<Array<String>, Map<String, Boolean>>() {
        override fun launch(input: Array<String>, done: (Map<String, Boolean>) -> Unit) = done(input.associateWith { true })
    }
    class StartActivityForResult : ActivityResultContract<android.content.Intent, ActivityResult>() {
        override fun launch(input: android.content.Intent, done: (ActivityResult) -> Unit) = done(ActivityResult(0, null))
    }
    class TakePicture : ActivityResultContract<Uri, Boolean>() {
        override fun launch(input: Uri, done: (Boolean) -> Unit) = done(false)
    }
    class PickVisualMedia : ActivityResultContract<Any?, Uri?>() {
        override fun launch(input: Any?, done: (Uri?) -> Unit) = IosPlatform.pickDocuments(arrayOf("image/*"), false) { done(it.firstOrNull()) }
    }
}

class ActivityResult(val resultCode: Int, val data: android.content.Intent?)
