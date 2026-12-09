package android.content.pm

import android.content.Intent

class PackageManager private constructor() {
    fun queryIntentActivities(intent: Intent, flags: Int): List<ResolveInfo> = emptyList()
    fun getInstallerPackageName(pkg: String): String? = null
    fun getInstallSourceInfo(pkg: String): InstallSourceInfo = InstallSourceInfo()
    fun getPackageInfo(pkg: String, flags: Int): PackageInfo = PackageInfo()
    fun hasSystemFeature(f: String) = false
    fun getPackageArchiveInfo(path: String, flags: Int): PackageInfo? = null
    class InstallSourceInfo { val installingPackageName: String? = null }
    companion object {
        val instance = PackageManager()
        const val PERMISSION_GRANTED = 0
        const val PERMISSION_DENIED = -1
        const val MATCH_DEFAULT_ONLY = 0x10000
        const val GET_SIGNING_CERTIFICATES = 0x08000000
        const val GET_SIGNATURES = 0x40
    }
}

class ResolveInfo {
    val activityInfo = ActivityInfo()
    fun loadLabel(pm: PackageManager): CharSequence = ""
    fun loadIcon(pm: PackageManager): android.graphics.drawable.Drawable = android.graphics.drawable.Drawable()
}
class ActivityInfo { val packageName = ""; val name = "" }
class PackageInfo { val signingInfo: SigningInfo? = null; val signatures: Array<Signature>? = null; val versionName: String = "1.0"; val versionCode: Int = 1; val longVersionCode: Long = 1L; val firstInstallTime: Long = 0L }
class ApplicationInfo { val sourceDir: String? = null; val dataDir: String? = null; val flags: Int = 0 }
class SigningInfo { val apkContentsSigners: Array<Signature>? = emptyArray(); val signingCertificateHistory: Array<Signature>? = emptyArray(); fun hasMultipleSigners() = false }
class Signature { fun toByteArray() = ByteArray(0) }
