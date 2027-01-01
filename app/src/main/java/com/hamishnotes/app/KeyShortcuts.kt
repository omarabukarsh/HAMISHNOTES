package com.hamishnotes.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.KeyEvent
import androidx.compose.foundation.gestures.animateScrollBy
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/**
 * اختصارات الكيبورد الفيزيائي (المتصل بالتابلت).
 * تصل هنا الضغطات التي لم تستعملها خانة كتابة، فالنسخ واللصق داخل النصوص يبقى كما هو.
 */
object KeyShortcuts {
    private val scope = MainScope()

    /** المكتبة تسجّل هنا أوامرها (البحث، ملاحظة جديدة، الأسهم بين البطاقات). */
    var library: ((KeyEvent) -> Boolean)? = null

    fun handle(e: KeyEvent): Boolean {
        if (e.action != KeyEvent.ACTION_DOWN) return false
        val c = AppController
        val ctrl = e.isCtrlPressed || e.isMetaPressed
        // صفحة الإحصاءات فوق المكتبة: Esc يرجع خطوة، وباقي اختصارات المكتبة لا تعمل تحتها
        if (c.statsOpen && c.activeId == null) {
            if (e.keyCode == KeyEvent.KEYCODE_ESCAPE) { StatsKeys.back?.invoke(); return true }
            return false
        }
        // على مستوى التطبيق: التبويبات
        if (ctrl && e.keyCode == KeyEvent.KEYCODE_TAB) {
            val ids = listOf<String?>(null) + c.tabs.map { it.id }
            val i = ids.indexOf(c.activeId).coerceAtLeast(0)
            c.activate(ids[(i + if (e.isShiftPressed) ids.size - 1 else 1) % ids.size])
            return true
        }
        if (ctrl && e.keyCode == KeyEvent.KEYCODE_W) {
            c.activeId?.let { c.closeTab(it); return true }
            return false
        }
        val s = c.tabs.firstOrNull { it.id == c.focusedId }
        if (s == null) return library?.invoke(e) ?: false
        return reader(s, e, ctrl)
    }

    private fun reader(s: DocSession, e: KeyEvent, ctrl: Boolean): Boolean {
        val c = AppController
        val shift = e.isShiftPressed
        if (ctrl) when (e.keyCode) {
            KeyEvent.KEYCODE_Z -> { if (shift) s.redo() else s.undo(); return true }
            KeyEvent.KEYCODE_Y -> { s.redo(); return true }
            KeyEvent.KEYCODE_C -> return copy(s, cut = false)
            KeyEvent.KEYCODE_X -> return copy(s, cut = true)
            KeyEvent.KEYCODE_V -> {
                if (PageClipboard.clip == null) return false
                s.pasteClip(); return true
            }
            KeyEvent.KEYCODE_F -> { s.searchOpen = true; return true }
            KeyEvent.KEYCODE_S -> {
                s.flushPersist()
                c.say(MsgKind.DONE, L("تم الحفظ", "Saved"))
                return true
            }
            KeyEvent.KEYCODE_D -> { if (s.lassoSel != null) { s.lassoDuplicate(); return true } }
        }
        if (ctrl) return false
        when (e.keyCode) {
            KeyEvent.KEYCODE_ESCAPE -> {
                when {
                    s.searchOpen -> s.closeSearch()
                    hasSelection(s) -> clearSelection(s)
                    else -> return false
                }
                return true
            }
            KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_FORWARD_DEL -> return delete(s)
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val up = e.keyCode == KeyEvent.KEYCODE_DPAD_UP
                val down = e.keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                val left = e.keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                // شيء محدد: الأسهم تحرّكه (Shift = خطوة أكبر)
                if (hasSelection(s) && s.selection == null) {
                    val step = if (shift) 0.03f else 0.006f
                    val dx = when { left -> -step; e.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT -> step; else -> 0f }
                    val dy = when { up -> -step; down -> step; else -> 0f }
                    return nudge(s, dx, dy)
                }
                if (up || down) {
                    scope.launch { s.listState.animateScrollBy(if (up) -260f else 260f) }
                } else {
                    // ← و→ حسب اتجاه القراءة: في العربية ← للتالية
                    val next = if (I18n.english) !left else left
                    goTo(s, s.currentPage() + if (next) 1 else -1)
                }
                return true
            }
            KeyEvent.KEYCODE_PAGE_DOWN -> { goTo(s, s.currentPage() + 1); return true }
            KeyEvent.KEYCODE_PAGE_UP -> { goTo(s, s.currentPage() - 1); return true }
            KeyEvent.KEYCODE_MOVE_HOME -> { goTo(s, 0); return true }
            KeyEvent.KEYCODE_MOVE_END -> { goTo(s, Int.MAX_VALUE); return true }
            // الأدوات
            KeyEvent.KEYCODE_P -> { c.selectTool(c.lastPen); return true }
            KeyEvent.KEYCODE_H -> { c.selectTool(Tool.HIGHLIGHTER); return true }
            KeyEvent.KEYCODE_E -> { c.selectTool(Tool.ERASER); return true }
            KeyEvent.KEYCODE_L -> {
                c.readOnly = false
                c.lassoActive = true
                PenPrefs.shapeActive = false
                TapeTool.active = false
                return true
            }
        }
        return false
    }

    private fun goTo(s: DocSession, page: Int) {
        val last = (s.listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
        scope.launch { s.listState.animateScrollToItem(page.coerceIn(0, last)) }
    }

    private fun hasSelection(s: DocSession) =
        s.lassoSel != null || s.lassoArea != null || s.selectedImageId != null || s.selectedTextId != null || s.selectedNoteId != null || s.selection != null

    private fun clearSelection(s: DocSession) {
        s.lassoSel = null
        s.selectedImageId = null
        s.selectedTextId = null
        s.selectedNoteId = null
        s.selection = null
    }

    private fun copy(s: DocSession, cut: Boolean): Boolean {
        // نص محدد من المستند: إلى حافظة الجهاز
        if (s.selection != null) {
            val text = s.selectionText()
            if (text.isBlank()) return false
            val cm = AppController.appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("text", text))
            AppController.say(MsgKind.DONE, L("تم نسخ النص", "Text copied"))
            return true
        }
        val page = s.lassoSel?.page
        when {
            s.lassoSel != null -> { s.lassoCopy(); if (cut) s.lassoDelete() }
            s.selectedImageId != null -> {
                val im = s.images.values.flatten().firstOrNull { it.id == s.selectedImageId } ?: return false
                s.copyItem(image = im); if (cut) s.deleteSelectedImage()
            }
            s.selectedTextId != null -> {
                val tb = s.texts.values.flatten().firstOrNull { it.id == s.selectedTextId } ?: return false
                s.copyItem(text = tb); if (cut) s.deleteTextBox(tb.id)
            }
            s.selectedNoteId != null -> {
                val n = s.notes.values.flatten().firstOrNull { it.id == s.selectedNoteId } ?: return false
                s.copyItem(note = n); if (cut) s.deleteNote(n.id)
            }
            else -> return false
        }
        if (page != null && cut) s.lassoSel = null
        return true
    }

    private fun delete(s: DocSession): Boolean {
        when {
            s.lassoSel != null -> s.lassoDelete()
            s.selectedImageId != null -> s.deleteSelectedImage()
            s.selectedTextId != null -> s.selectedTextId?.let { s.deleteTextBox(it) }
            s.selectedNoteId != null -> s.selectedNoteId?.let { s.deleteNote(it) }
            else -> return false
        }
        return true
    }

    /** تحريك المحدد بالأسهم خطوة صغيرة. */
    private fun nudge(s: DocSession, dx: Float, dy: Float): Boolean {
        when {
            s.lassoSel != null -> { s.beginEdit(); s.lassoTransform(dx, dy); s.endEdit() }
            s.selectedImageId != null -> {
                val id = s.selectedImageId
                val page = s.images.entries.firstOrNull { en -> en.value.any { it.id == id } }?.key ?: return false
                s.beginEdit()
                s.images = s.images + (page to s.images[page]!!.map { if (it.id == id) it.copy(x = it.x + dx, y = it.y + dy) else it })
                s.endEdit()
            }
            s.selectedTextId != null -> {
                val id = s.selectedTextId
                val page = s.texts.entries.firstOrNull { en -> en.value.any { it.id == id } }?.key ?: return false
                s.beginEdit()
                s.texts = s.texts + (page to s.texts[page]!!.map { if (it.id == id) it.copy(x = it.x + dx, y = it.y + dy) else it })
                s.endEdit()
            }
            s.selectedNoteId != null -> {
                val id = s.selectedNoteId
                val page = s.notes.entries.firstOrNull { en -> en.value.any { it.id == id } }?.key ?: return false
                s.beginEdit()
                s.notes = s.notes + (page to s.notes[page]!!.map { if (it.id == id) it.copy(x = it.x + dx, y = it.y + dy) else it })
                s.endEdit()
            }
            else -> return false
        }
        return true
    }
}
