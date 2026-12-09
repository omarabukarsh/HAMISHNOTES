// فتح المستندات المقفلة: Face ID / Touch ID عبر LocalAuthentication
package androidx.biometric

import androidx.fragment.app.FragmentActivity
import platform.LocalAuthentication.*

class BiometricManager private constructor() {
    fun canAuthenticate(authenticators: Int): Int {
        val ok = LAContext().canEvaluatePolicy(LAPolicyDeviceOwnerAuthentication, null)
        return if (ok) BIOMETRIC_SUCCESS else BIOMETRIC_ERROR_NONE_ENROLLED
    }
    object Authenticators { const val BIOMETRIC_STRONG = 15; const val BIOMETRIC_WEAK = 255; const val DEVICE_CREDENTIAL = 32768 }
    companion object {
        const val BIOMETRIC_SUCCESS = 0
        const val BIOMETRIC_ERROR_NONE_ENROLLED = 11
        const val BIOMETRIC_ERROR_NO_HARDWARE = 12
        const val BIOMETRIC_ERROR_HW_UNAVAILABLE = 1
        fun from(context: android.content.Context) = BiometricManager()
    }
}

class BiometricPrompt(private val activity: FragmentActivity, private val executor: Any?, private val callback: AuthenticationCallback) {
    constructor(activity: FragmentActivity, callback: AuthenticationCallback) : this(activity, null, callback)

    abstract class AuthenticationCallback {
        open fun onAuthenticationSucceeded(result: AuthenticationResult) {}
        open fun onAuthenticationError(errorCode: Int, errString: CharSequence) {}
        open fun onAuthenticationFailed() {}
    }
    class AuthenticationResult
    class PromptInfo private constructor(val title: CharSequence) {
        class Builder {
            private var title: CharSequence = ""
            fun setTitle(t: CharSequence) = apply { title = t }
            fun setSubtitle(t: CharSequence?) = this
            fun setDescription(t: CharSequence?) = this
            fun setNegativeButtonText(t: CharSequence) = this
            fun setAllowedAuthenticators(a: Int) = this
            fun setConfirmationRequired(b: Boolean) = this
            fun build() = PromptInfo(title)
        }
    }

    fun authenticate(info: PromptInfo) {
        LAContext().evaluatePolicy(LAPolicyDeviceOwnerAuthentication, info.title.toString().ifEmpty { "Hamish" }) { ok, err ->
            com.hamishnotes.app.IosPlatform.runOnMain {
                if (ok) callback.onAuthenticationSucceeded(AuthenticationResult())
                else callback.onAuthenticationError(ERROR_USER_CANCELED, err?.localizedDescription ?: "")
            }
        }
    }
    fun cancelAuthentication() {}

    companion object {
        const val ERROR_USER_CANCELED = 10
        const val ERROR_NEGATIVE_BUTTON = 13
        const val ERROR_CANCELED = 5
        const val ERROR_LOCKOUT = 7
    }
}
