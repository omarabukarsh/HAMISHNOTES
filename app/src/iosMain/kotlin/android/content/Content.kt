// طبقة توافق iOS: Context وما حوله. Context واحد للتطبيق كله، ملفاته في حاوية التطبيق على iPad.
package android.content

import android.net.Uri
import android.content.pm.PackageManager
import android.content.res.Resources
import android.database.Cursor
import com.hamishnotes.app.IosPlatform
import java.io.File
import java.io.InputStream
import java.io.OutputStream

open class Context {
    open val applicationContext: Context get() = IosPlatform.appContext
    open val filesDir: File get() = IosPlatform.filesDir
    open val cacheDir: File get() = IosPlatform.cacheDir
    open val noBackupFilesDir: File get() = filesDir
    open val externalCacheDir: File? get() = cacheDir
    open fun getExternalFilesDir(type: String?): File? = filesDir
    open fun getDir(name: String, mode: Int): File = File(filesDir, "app_$name").apply { mkdirs() }
    open val packageName: String get() = "com.hamishnotes.app"
    open val contentResolver: ContentResolver get() = ContentResolver
    open val packageManager: PackageManager get() = PackageManager.instance
    open val applicationInfo: android.content.pm.ApplicationInfo get() = android.content.pm.ApplicationInfo()
    open val resources: Resources get() = Resources.instance
    open val assets: AssetManager get() = AssetManager
    open fun getSharedPreferences(name: String, mode: Int): SharedPreferences = SharedPreferencesImpl.get(name)
    open fun deleteSharedPreferences(name: String): Boolean { SharedPreferencesImpl.get(name).edit().clear().commit(); return true }
    open fun getString(id: Int): String = ""
    open fun getString(id: Int, vararg args: Any?): String = ""
    open fun startActivity(intent: Intent) = IosPlatform.startActivity(intent)
    open fun getSystemService(name: String): Any? = when (name) {
        CLIPBOARD_SERVICE -> ClipboardManager
        CONNECTIVITY_SERVICE -> android.net.ConnectivityManager()
        else -> null
    }
    open fun checkSelfPermission(permission: String): Int = PackageManager.PERMISSION_GRANTED
    open fun sendBroadcast(intent: Intent) {}
    open val theme: Any? get() = null

    companion object {
        const val MODE_PRIVATE = 0
        const val CLIPBOARD_SERVICE = "clipboard"
        const val CONNECTIVITY_SERVICE = "connectivity"
        const val WINDOW_SERVICE = "window"
        const val ALARM_SERVICE = "alarm"
        const val NOTIFICATION_SERVICE = "notification"
        const val VIBRATOR_SERVICE = "vibrator"
    }
}

open class ContextWrapper(val baseContext: Context? = null) : Context()

class Intent(var action: String? = null, var data: Uri? = null) {
    var type: String? = null
    var flags: Int = 0
    val extras = HashMap<String, Any?>()
    var component: ComponentName? = null
    var `package`: String? = null
    constructor(context: Context, cls: Any) : this(null, null)

    fun setType(t: String?): Intent { type = t; return this }
    fun setDataAndType(d: Uri?, t: String?): Intent { data = d; type = t; return this }
    fun setData(d: Uri?): Intent { data = d; return this }
    fun setAction(a: String?): Intent { action = a; return this }
    fun addFlags(f: Int): Intent { flags = flags or f; return this }
    fun setFlags(f: Int): Intent { flags = f; return this }
    fun setPackage(p: String?): Intent { `package` = p; return this }
    fun setClassName(pkg: String, cls: String): Intent { component = ComponentName(pkg, cls); return this }
    fun putExtra(k: String, v: Any?): Intent { extras[k] = v; return this }
    fun putParcelableArrayListExtra(k: String, v: ArrayList<Uri>): Intent { extras[k] = v; return this }
    fun getBooleanExtra(k: String, d: Boolean) = extras[k] as? Boolean ?: d
    fun getStringExtra(k: String) = extras[k] as? String
    fun removeExtra(k: String) { extras.remove(k) }
    fun addCategory(c: String): Intent = this

    companion object {
        const val ACTION_VIEW = "android.intent.action.VIEW"
        const val ACTION_SEND = "android.intent.action.SEND"
        const val ACTION_SEND_MULTIPLE = "android.intent.action.SEND_MULTIPLE"
        const val ACTION_BOOT_COMPLETED = "android.intent.action.BOOT_COMPLETED"
        const val ACTION_MY_PACKAGE_REPLACED = "android.intent.action.MY_PACKAGE_REPLACED"
        const val ACTION_OPEN_DOCUMENT = "android.intent.action.OPEN_DOCUMENT"
        const val EXTRA_STREAM = "android.intent.extra.STREAM"
        const val EXTRA_TEXT = "android.intent.extra.TEXT"
        const val EXTRA_SUBJECT = "android.intent.extra.SUBJECT"
        const val EXTRA_TITLE = "android.intent.extra.TITLE"
        const val CATEGORY_OPENABLE = "android.intent.category.OPENABLE"
        const val FLAG_ACTIVITY_NEW_TASK = 0x10000000
        const val FLAG_GRANT_READ_URI_PERMISSION = 1
        const val FLAG_GRANT_WRITE_URI_PERMISSION = 2
        const val FLAG_ACTIVITY_CLEAR_TOP = 0x04000000
        const val FLAG_IMMUTABLE = 0x04000000
        const val FLAG_UPDATE_CURRENT = 0x08000000
        fun createChooser(target: Intent, title: CharSequence?): Intent = target
    }
}

class ComponentName(val packageName: String, val className: String)

object ContentUris {
    fun withAppendedId(uri: Uri, id: Long): Uri = Uri.parse("$uri/$id")
}

abstract class BroadcastReceiver {
    abstract fun onReceive(context: Context, intent: Intent)
}

interface SharedPreferences {
    fun getString(key: String, defValue: String?): String?
    fun getStringSet(key: String, defValues: Set<String>?): Set<String>?
    fun getInt(key: String, defValue: Int): Int
    fun getLong(key: String, defValue: Long): Long
    fun getFloat(key: String, defValue: Float): Float
    fun getBoolean(key: String, defValue: Boolean): Boolean
    fun contains(key: String): Boolean
    val all: Map<String, *>
    fun edit(): Editor
    fun registerOnSharedPreferenceChangeListener(l: OnSharedPreferenceChangeListener) {}
    fun unregisterOnSharedPreferenceChangeListener(l: OnSharedPreferenceChangeListener) {}

    fun interface OnSharedPreferenceChangeListener { fun onSharedPreferenceChanged(p: SharedPreferences, key: String?) }

    interface Editor {
        fun putString(key: String, value: String?): Editor
        fun putStringSet(key: String, values: Set<String>?): Editor
        fun putInt(key: String, value: Int): Editor
        fun putLong(key: String, value: Long): Editor
        fun putFloat(key: String, value: Float): Editor
        fun putBoolean(key: String, value: Boolean): Editor
        fun remove(key: String): Editor
        fun clear(): Editor
        fun commit(): Boolean
        fun apply()
    }
}

/** تفضيلات محفوظة كملف JSON لكل اسم داخل حاوية التطبيق (مثل XML في أندرويد). */
internal class SharedPreferencesImpl private constructor(private val file: File) : SharedPreferences {
    private val values = LinkedHashMap<String, Any?>()

    init {
        if (file.exists()) runCatching {
            val o = org.json.JSONObject(file.readText())
            o.keys().forEach { k ->
                val v = o.get(k)
                values[k] = when (v) {
                    is org.json.JSONObject -> when (v.optString("t")) {
                        "set" -> v.getJSONArray("v").let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
                        "f" -> v.getDouble("v").toFloat()
                        "l" -> v.getLong("v")
                        else -> null
                    }
                    else -> v
                }
            }
        }
    }

    private fun save() {
        val o = org.json.JSONObject()
        values.forEach { (k, v) ->
            when (v) {
                null -> {}
                is Set<*> -> o.put(k, org.json.JSONObject().put("t", "set").put("v", org.json.JSONArray(v.toList())))
                is Float -> o.put(k, org.json.JSONObject().put("t", "f").put("v", v.toDouble()))
                is Long -> o.put(k, org.json.JSONObject().put("t", "l").put("v", v))
                else -> o.put(k, v)
            }
        }
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(o.toString())
        tmp.renameTo(file)
    }

    override fun getString(key: String, defValue: String?) = com.hamishnotes.app.synchronized(this) { values[key] as? String ?: defValue }
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: Set<String>?) = com.hamishnotes.app.synchronized(this) { values[key] as? Set<String> ?: defValues }
    override fun getInt(key: String, defValue: Int) = com.hamishnotes.app.synchronized(this) { (values[key] as? Number)?.toInt() ?: defValue }
    override fun getLong(key: String, defValue: Long) = com.hamishnotes.app.synchronized(this) { (values[key] as? Number)?.toLong() ?: defValue }
    override fun getFloat(key: String, defValue: Float) = com.hamishnotes.app.synchronized(this) { (values[key] as? Number)?.toFloat() ?: defValue }
    override fun getBoolean(key: String, defValue: Boolean) = com.hamishnotes.app.synchronized(this) { values[key] as? Boolean ?: defValue }
    override fun contains(key: String) = com.hamishnotes.app.synchronized(this) { values.containsKey(key) }
    override val all: Map<String, *> get() = com.hamishnotes.app.synchronized(this) { LinkedHashMap(values) }

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val changes = LinkedHashMap<String, Any?>()
        private val removed = HashSet<String>()
        private var clear = false
        override fun putString(key: String, value: String?) = also { changes[key] = value }
        override fun putStringSet(key: String, values: Set<String>?) = also { changes[key] = values?.toSet() }
        override fun putInt(key: String, value: Int) = also { changes[key] = value }
        override fun putLong(key: String, value: Long) = also { changes[key] = value }
        override fun putFloat(key: String, value: Float) = also { changes[key] = value }
        override fun putBoolean(key: String, value: Boolean) = also { changes[key] = value }
        override fun remove(key: String) = also { removed.add(key) }
        override fun clear() = also { clear = true }
        override fun commit(): Boolean {
            com.hamishnotes.app.synchronized(this@SharedPreferencesImpl) {
                if (clear) values.clear()
                removed.forEach { values.remove(it) }
                changes.forEach { (k, v) -> if (v == null) values.remove(k) else values[k] = v }
                save()
            }
            return true
        }
        override fun apply() { commit() }
    }

    companion object {
        private val cache = HashMap<String, SharedPreferencesImpl>()
        fun get(name: String): SharedPreferencesImpl = com.hamishnotes.app.synchronized(cache) {
            cache.getOrPut(name) { SharedPreferencesImpl(File(File(IosPlatform.filesDir.parentFile, "shared_prefs"), "$name.json")) }
        }
    }
}

object ContentResolver {
    fun openInputStream(uri: Uri): InputStream? = IosPlatform.openInputStream(uri)
    fun openOutputStream(uri: Uri): OutputStream? = IosPlatform.openOutputStream(uri)
    fun openOutputStream(uri: Uri, mode: String): OutputStream? = IosPlatform.openOutputStream(uri)
    fun openFileDescriptor(uri: Uri, mode: String): android.os.ParcelFileDescriptor? =
        IosPlatform.localFile(uri)?.let { android.os.ParcelFileDescriptor.open(it, android.os.ParcelFileDescriptor.MODE_READ_ONLY) }
    fun getType(uri: Uri): String? = IosPlatform.mimeOf(uri)
    fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor? =
        IosPlatform.queryOpenable(uri, projection ?: emptyArray())
    fun takePersistableUriPermission(uri: Uri, flags: Int) {}
    fun loadThumbnail(uri: Uri, size: android.util.Size, signal: Any?): android.graphics.Bitmap =
        android.graphics.BitmapFactory.decodeStream(openInputStream(uri)) ?: throw java.io.IOException("thumbnail")
}

object AssetManager {
    fun open(path: String): InputStream = java.io.FileInputStream(File(IosPlatform.assetsDir, path))
    fun list(path: String): Array<String>? = File(IosPlatform.assetsDir, path).list()
}

class ClipData private constructor(val text: CharSequence?) {
    companion object { fun newPlainText(label: CharSequence?, text: CharSequence?) = ClipData(text) }
}

object ClipboardManager {
    fun setPrimaryClip(clip: ClipData) { IosPlatform.setClipboard(clip.text?.toString() ?: "") }
}
