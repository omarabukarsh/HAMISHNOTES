package com.hamishnotes.app

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.util.Locale

/** لغة من لغات الواجهة واسمها كما يكتبه أهلها. */
class AppLang(val code: String, val native: String, val locale: Locale)

/**
 * لغة الواجهة. النصوص تُكتب في الكود بالعربية والإنجليزية: L(عربي، إنجليزي)،
 * وبقية اللغات في assets/i18n/<رمز>.json بمفتاح النص الإنجليزي؛ وما لا ترجمة له يظهر بالإنجليزية.
 */
object I18n {
    const val AR = "ar"
    const val EN = "en"

    val all = listOf(
        AppLang(AR, "العربية", Locale(AR)),
        AppLang(EN, "English", Locale.ENGLISH),
        AppLang("id", "Indonesia", Locale("id")),
        AppLang("de", "Deutsch", Locale.GERMAN),
        AppLang("es", "Español", Locale("es")),
        AppLang("fr", "Français", Locale.FRENCH),
        AppLang("pt", "Português", Locale("pt", "BR")),
        AppLang("tr", "Türkçe", Locale("tr"))
    )

    var lang by mutableStateOf(AR)
        private set

    /** ترجمات اللغة الحالية (فارغة للعربية والإنجليزية). تُبدَّل قبل lang. */
    private var table: Map<String, String> = emptyMap()

    /** الواجهة ليست عربية: من اليسار إلى اليمين. */
    val english: Boolean get() = lang != AR

    val locale: Locale get() = of(lang).locale

    fun of(code: String): AppLang = all.firstOrNull { it.code == code } ?: all[1]

    fun use(ctx: Context, code: String) {
        val c = of(code).code
        if (c == lang) return
        table = if (c == AR || c == EN) emptyMap() else read(ctx, c)
        lang = c
    }

    private fun read(ctx: Context, code: String): Map<String, String> = try {
        val o = JSONObject(ctx.assets.open("i18n/$code.json").bufferedReader().use { it.readText() })
        HashMap<String, String>(o.length() * 2).apply { for (k in o.keys()) put(k, o.getString(k)) }
    } catch (t: Throwable) {
        emptyMap()
    }

    /** يطبّق اللغة المحفوظة. */
    fun load(ctx: Context, prefs: SharedPreferences) {
        val code = saved(prefs) ?: first(prefs.all.isNotEmpty(), Locale.getDefault().language).also {
            prefs.edit().putString("lang", it).apply()
        }
        use(ctx, code)
    }

    /** المحفوظ، أو ما اختاره المستخدم في الإصدارات السابقة (lang_en)، أو null إن لم يُحفظ شيء. */
    fun saved(prefs: SharedPreferences): String? =
        prefs.getString("lang", null) ?: if (prefs.contains("lang_en")) (if (prefs.getBoolean("lang_en", false)) EN else AR) else null

    /** بلا لغة محفوظة: من استعمل التطبيق قبل هذا الإصدار تبقى له العربية، والتثبيت الجديد يبدأ بلغة الجهاز أو الإنجليزية. */
    fun first(usedBefore: Boolean, device: String): String {
        if (usedBefore) return AR
        val d = if (device == "in") "id" else device
        return if (all.any { it.code == d }) d else EN
    }

    fun text(ar: String, en: String, args: Array<out Any?>): String {
        if (lang == AR) return ar
        val t = if (lang == EN) en else table["$en¦$ar"] ?: table[en] ?: en
        return if (args.isEmpty()) t else fill(t, args, zeroIsOne = lang == "fr" || lang == "pt")
    }

    private val slot = Regex("\\{(\\d)(?:\\|([^|}]*)\\|([^}]*))?\\}")

    /** {1} القيمة الأولى، و{1|يوم|أيام} المفرد أو الجمع حسبها. */
    fun fill(t: String, args: Array<out Any?>, zeroIsOne: Boolean = false): String = slot.replace(t) { m ->
        val v = args.getOrNull(m.groupValues[1].toInt() - 1).toString()
        if (m.groups[2] == null) v
        else if (v == "1" || zeroIsOne && v == "0") m.groupValues[2] else m.groupValues[3]
    }

    /** اسم لغة بلغة الواجهة. */
    fun nameOf(code: String): String = name(code, locale)

    /** اسم لغة كما يكتبه أهلها. */
    fun nativeOf(code: String): String = all.firstOrNull { it.code == code }?.native ?: name(code, Locale(code))

    private fun name(code: String, into: Locale): String =
        Locale(code).getDisplayLanguage(into).replaceFirstChar { it.titlecase(into) }
}

/**
 * نص الواجهة باللغة المختارة. النص الإنجليزي هو مفتاح الترجمة، فالمتغيرات فيه مواضع مرقّمة:
 * L("$n صفحة", "{1} pages", n)، والمفرد والجمع: "{1} {1|page|pages}".
 * معنيان بنص إنجليزي واحد: مفتاح الثاني في الملف «الإنجليزي¦العربي».
 */
fun L(ar: String, en: String, vararg args: Any?): String = I18n.text(ar, en, args)
