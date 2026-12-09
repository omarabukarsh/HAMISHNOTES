// بدائل iPad لملفات أندرويد وحده (الشراء من Google Play، تسجيل الدخول بـ Google، Play Integrity، الأداة، التذكير).
// نسخة iPad تجريبية (TEST_PREMIUM): زر الاشتراك يفتح المزايا محليًا كما في نسخ أندرويد التجريبية.
package com.hamishnotes.app

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

object BuildConfig {
    const val DEBUG = false
    const val APPLICATION_ID = "com.hamishnotes.app"
    const val VERSION_NAME = "1.0-ipad"
    const val VERSION_CODE = 1
    const val GOOGLE_WEB_CLIENT_ID = ""
    const val SUPABASE_URL = "https://nuwbcgpsyrdqaqzablis.supabase.co"
    const val SUPABASE_ANON_KEY = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6Im51d2JjZ3BzeXJkcWFxemFibGlzIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTMzNjQ2ODgsImV4cCI6MjEwODk0MDY4OH0.7umRZmCBShbped48zBM_r_5RX6qBsWg165VHcnKWeO4"
    const val CLOUD_PROJECT_NUMBER = 0L
    const val PREMIUM_PRODUCT = "hamish_premium"
    const val TEST_PREMIUM = true
    const val SIGNERS = ""
}

fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return IosActivity
}

/** على iPad: لا Google Play. */
internal object PlayBilling {
    class Purchase(val purchaseToken: String)
    var price by mutableStateOf<String?>(null)
    var trialAvailable by mutableStateOf(true)
    var busy by mutableStateOf(false)
    fun init(context: Context) {}
    suspend fun load() {}
    suspend fun buy(activity: Activity, userId: String): Boolean = false
    suspend fun owned(): List<Purchase> = emptyList()
}

object GoogleAuth {
    class NotConfigured : Exception()
    val configured: Boolean get() = false
    suspend fun signIn(activity: Activity): Result<Pair<String, String?>> = Result.failure(NotConfigured())
    suspend fun signOut(activity: Activity?) {}
    fun messageFor(e: Throwable): String = L("تسجيل الدخول بـ Google غير متاح في نسخة iPad بعد", "Google sign-in isn’t available on iPad yet")
}

internal object Integrity {
    suspend fun token(context: Context, requestHash: String): String = throw IllegalStateException("Play Integrity is Android-only")
    suspend fun showGetLicensed(activity: Activity) {}
    suspend fun showGetIntegrity(activity: Activity) {}
}

/** أداة الشاشة الرئيسية: غير مفعّلة في iPad بعد. */
class StudyWidget {
    companion object { fun refresh(context: Context) {} }
}

object Reminders {
    fun schedule(context: Context) = IosReminders.schedule(context)
    fun message(context: Context): Pair<String, String> = L("وقت المذاكرة", "Study time") to L("افتح هامش وتابع من حيث توقفت", "Open Hamish and pick up where you left off")
    fun show(context: Context) {}
}
