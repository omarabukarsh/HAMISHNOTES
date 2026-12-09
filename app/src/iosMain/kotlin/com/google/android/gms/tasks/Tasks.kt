package com.google.android.gms.tasks

import kotlinx.coroutines.launch

import com.hamishnotes.app.IosPlatform

fun interface OnSuccessListener<T> { fun onSuccess(result: T) }
fun interface OnFailureListener { fun onFailure(e: Exception) }
fun interface OnCompleteListener<T> { fun onComplete(task: Task<T>) }
fun interface OnCanceledListener { fun onCanceled() }

/** مهمة بسيطة على نمط Google Tasks: المستمعون يُستدعون على الخيط الرئيسي. */
open class Task<T> {
    private var done = false
    private var value: T? = null
    private var error: Exception? = null
    private val success = ArrayList<OnSuccessListener<T>>()
    private val failure = ArrayList<OnFailureListener>()
    private val complete = ArrayList<OnCompleteListener<T>>()

    val isComplete: Boolean get() = done
    val isSuccessful: Boolean get() = done && error == null
    val isCanceled: Boolean get() = false
    val exception: Exception? get() = error
    @Suppress("UNCHECKED_CAST")
    val result: T get() = error?.let { throw it } ?: value as T

    fun addOnSuccessListener(l: OnSuccessListener<T>): Task<T> {
        if (done) { if (error == null) post { @Suppress("UNCHECKED_CAST") l.onSuccess(value as T) } } else success.add(l)
        return this
    }
    fun addOnFailureListener(l: OnFailureListener): Task<T> {
        if (done) { error?.let { e -> post { l.onFailure(e) } } } else failure.add(l)
        return this
    }
    fun addOnCompleteListener(l: OnCompleteListener<T>): Task<T> {
        if (done) post { l.onComplete(this) } else complete.add(l)
        return this
    }
    fun addOnCanceledListener(l: OnCanceledListener): Task<T> = this

    internal fun finish(v: T?, e: Exception?) = post {
        if (done) return@post
        done = true; value = v; error = e
        @Suppress("UNCHECKED_CAST")
        if (e == null) success.forEach { it.onSuccess(v as T) } else failure.forEach { it.onFailure(e) }
        complete.forEach { it.onComplete(this) }
        success.clear(); failure.clear(); complete.clear()
    }

    private fun post(f: () -> Unit) = IosPlatform.runOnMain(f)

    companion object {
        fun <T> succeeded(v: T): Task<T> = Task<T>().also { it.finish(v, null) }
        fun <T> failed(e: Exception): Task<T> = Task<T>().also { it.finish(null, e) }
        /** يشغّل العمل في الخلفية ويكمل المهمة بنتيجته. */
        fun <T> background(work: () -> T): Task<T> {
            val t = Task<T>()
            @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class) kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.Default) {
                try {
                    t.finish(work(), null)
                } catch (e: Exception) {
                    t.finish(null, e)
                }
            }
            return t
        }
    }
}

object Tasks {
    fun <T> forResult(v: T): Task<T> = Task.succeeded(v)
    fun <T> forException(e: Exception): Task<T> = Task.failed(e)
}
