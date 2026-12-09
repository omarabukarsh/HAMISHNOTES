package com.google.mlkit.common.model

import com.google.android.gms.tasks.Task

class DownloadConditions private constructor() {
    class Builder {
        fun requireWifi() = this
        fun requireCharging() = this
        fun requireDeviceIdle() = this
        fun build() = DownloadConditions()
    }
}

abstract class RemoteModel

/** على الآيباد لا حِزم تُنزّل: القراءة بإطار Vision المدمج. */
class RemoteModelManager private constructor() {
    fun isModelDownloaded(model: RemoteModel): Task<Boolean> = Task.succeeded(true)
    fun download(model: RemoteModel, conditions: DownloadConditions): Task<Unit> = Task.succeeded(Unit)
    fun deleteDownloadedModel(model: RemoteModel): Task<Unit> = Task.succeeded(Unit)
    companion object {
        private val instance = RemoteModelManager()
        fun getInstance() = instance
    }
}
