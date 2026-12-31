package com.hamishnotes.app

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** حجم شريط الأدوات، حجم الكتابة في التطبيق، وتفعيل الملخصات. */
/** أنواع الرسائل المنبثقة أسفل الشاشة (لكل نوع مفتاح في الإعدادات). */
/** رسالة منبثقة: نوعها ونصها، وزر اختياري (مثل «تراجع»). */
class AppMsg(val kind: MsgKind, val text: String, val action: String? = null, val onAction: (() -> Unit)? = null)

enum class MsgKind {
    /** إرشادات تشرح كيف تُستعمل الأداة. */
    TIP,
    /** تأكيد أن شيئاً تم. */
    DONE,
    /** خطأ، أو شيء يحتاج من المستخدم فعلاً. */
    ERROR
}

object UiPrefs {
    private var sp: SharedPreferences? = null

    /** مقياس أشرطة الأدوات (0.8 .. 1.3). */
    var toolbarScale by mutableStateOf(1f); private set
    /** مقياس أيقونات الأدوات وحدها، لا يغيّر ارتفاع الأشرطة (0.8 .. 1.3). */
    var iconScale by mutableStateOf(1f); private set
    /** مقياس المجلدات والأغلفة في المكتبة (0.8 .. 1.3). */
    var libraryScale by mutableStateOf(1f); private set
    /** القائمة اليسرى في المكتبة (التابلت) مفتوحة. */
    var sideOpen by mutableStateOf(true); private set
    /** مقياس حجم الخط في التطبيق (0.85 .. 1.3). */
    var textScale by mutableStateOf(1f); private set
    /** ميزة الملخصات (زر الدرج، وإضافة التمييز إلى الملخص). */
    var summariesOn by mutableStateOf(true); private set
    /** الرسائل المنبثقة حسب النوع، ونافذة قراءات الكلمة البديلة. */
    var tipsOn by mutableStateOf(true); private set
    var doneOn by mutableStateOf(true); private set
    var errorsOn by mutableStateOf(true); private set
    var wordAltsOn by mutableStateOf(true); private set

    fun init(ctx: Context) {
        val p = ctx.getSharedPreferences("mynotes_ui", Context.MODE_PRIVATE)
        sp = p
        // المحفوظ في الإصدارات السابقة: الحجم 1.3 كان يُعرض «أكبر» (1.15)
        toolbarScale = scale(p.getFloat("bars_scale", p.getFloat("toolbar_scale", 1f).let { if (it > 1.2f) 1.15f else it }))
        iconScale = scale(p.getFloat("icon_scale", 1f))
        libraryScale = scale(p.getFloat("library_scale", 1f))
        sideOpen = p.getBoolean("side_open", true)
        textScale = p.getFloat("text_scale", 1f)
        summariesOn = p.getBoolean("summaries_on", true)
        tipsOn = p.getBoolean("msg_tips", true)
        doneOn = p.getBoolean("msg_done", true)
        errorsOn = p.getBoolean("msg_errors", true)
        wordAltsOn = p.getBoolean("word_alts", true)
    }

    private fun scale(v: Float) = v.coerceIn(0.8f, 1.3f)
    fun changeToolbarScale(v: Float) { toolbarScale = scale(v); sp?.edit()?.putFloat("bars_scale", toolbarScale)?.apply() }
    fun changeIconScale(v: Float) { iconScale = scale(v); sp?.edit()?.putFloat("icon_scale", iconScale)?.apply() }
    fun changeLibraryScale(v: Float) { libraryScale = scale(v); sp?.edit()?.putFloat("library_scale", libraryScale)?.apply() }
    fun resetScales() { changeToolbarScale(1f); changeIconScale(1f); changeLibraryScale(1f) }
    fun changeSideOpen(v: Boolean) { sideOpen = v; sp?.edit()?.putBoolean("side_open", v)?.apply() }
    fun changeTextScale(v: Float) { textScale = v.coerceIn(0.85f, 1.3f); sp?.edit()?.putFloat("text_scale", textScale)?.apply() }
    fun changeSummariesOn(v: Boolean) { summariesOn = v; sp?.edit()?.putBoolean("summaries_on", v)?.apply() }

    fun showsMessages(kind: MsgKind): Boolean = when (kind) {
        MsgKind.TIP -> tipsOn
        MsgKind.DONE -> doneOn
        MsgKind.ERROR -> errorsOn
    }
    fun changeTips(v: Boolean) { tipsOn = v; sp?.edit()?.putBoolean("msg_tips", v)?.apply() }
    fun changeDone(v: Boolean) { doneOn = v; sp?.edit()?.putBoolean("msg_done", v)?.apply() }
    fun changeErrors(v: Boolean) { errorsOn = v; sp?.edit()?.putBoolean("msg_errors", v)?.apply() }
    fun changeWordAlts(v: Boolean) { wordAltsOn = v; sp?.edit()?.putBoolean("word_alts", v)?.apply() }
}
