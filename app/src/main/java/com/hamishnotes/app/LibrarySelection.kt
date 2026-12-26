package com.hamishnotes.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * ما حُدد في المكتبة: مستندات ومواد ومجلدات معًا، ويبقى عند التنقل بين المجلدات.
 * تحديد مادة يعني كل ما بداخلها؛ وإزالة شيء منها يحوّلها إلى بقية محتواها.
 */
class LibrarySelection {
    private val c get() = AppController
    var on by mutableStateOf(false)
    val docs = mutableStateListOf<String>()
    val folders = mutableStateListOf<String>()

    /** مجلد محدد أُعيدت تسميته أو نُقل: يبقى محددًا بمساره الجديد. */
    fun moved(old: String, new: String) {
        for (i in folders.indices) if (inFolder(folders[i], old)) folders[i] = new + folders[i].substring(old.length)
    }

    fun end() { docs.clear(); folders.clear(); on = false }

    /** المجلد المحدد الذي يقع [folder] داخله (أو هو نفسه). */
    private fun cover(folder: String): String? = folders.firstOrNull { inFolder(folder, it) }

    fun hasFolder(path: String) = cover(path) != null
    fun hasDoc(e: DocEntry) = e.id in docs || cover(e.folder) != null

    /** المواد والمجلدات المحددة، دون ما يقع داخل محدد آخر. */
    fun topFolders(): List<String> =
        folders.distinct().filter { p -> (p in c.folders || p in c.sections) && folders.none { it != p && inFolder(p, it) } }

    /** المستندات المحددة وحدها، دون ما يدخل مع مادة محددة. */
    fun looseDocs(): List<DocEntry> {
        val set = docs.toHashSet()
        return if (set.isEmpty()) emptyList() else c.library.filter { it.id in set && cover(it.folder) == null }
    }

    val count: Int get() = topFolders().size + looseDocs().size

    /** عدد المحدد داخل مادة غير محددة. */
    fun inside(path: String): Int =
        if (hasFolder(path)) 0 else topFolders().count { it.startsWith("$path/") } + looseDocs().count { inFolder(it.folder, path) }

    /** يفكّ المجلدات المحددة فوق [container] إلى محتواها، دون [skip] (مسار مجلد أو معرّف مستند). */
    private fun split(container: String, skip: String) {
        while (true) {
            val p = cover(container) ?: return
            folders.removeAll { it == p }
            c.childrenOf(p).forEach { if (it != skip && it !in folders) folders.add(it) }
            c.library.forEach { if (it.folder == p && it.id != skip && it.id !in docs) docs.add(it.id) }
        }
    }

    fun toggleFolder(path: String) {
        on = true
        if (!hasFolder(path)) { folders.add(path); return }
        split(parentOf(path), path)
        // ولا يبقى شيء محدد بداخله
        folders.removeAll { inFolder(it, path) }
        val inside = c.library.filter { inFolder(it.folder, path) }.map { it.id }.toHashSet()
        docs.removeAll { it in inside }
    }

    fun toggleDoc(e: DocEntry) {
        on = true
        if (!hasDoc(e)) { docs.add(e.id); return }
        split(e.folder, e.id)
        docs.remove(e.id)
    }

    fun allOf(list: List<DocEntry>, paths: List<String>) =
        (list.isNotEmpty() || paths.isNotEmpty()) && list.all { hasDoc(it) } && paths.all { hasFolder(it) }

    /** «تحديد الكل»: ما في الصفحة المفتوحة فقط، وما حُدد في غيرها يبقى. */
    fun toggleAll(list: List<DocEntry>, paths: List<String>) {
        if (allOf(list, paths)) {
            paths.forEach { if (hasFolder(it)) toggleFolder(it) }
            list.forEach { if (hasDoc(it)) toggleDoc(it) }
        } else {
            paths.forEach { if (!hasFolder(it)) folders.add(it) }
            list.forEach { if (!hasDoc(it)) docs.add(it.id) }
        }
    }
}

/** أماكن بلاطات المجلدات المعروضة معًا، للتحديد بالسحب فوقها. */
class FolderSpots {
    internal val map = HashMap<String, LayoutCoordinates>()
}

fun Modifier.folderSpot(s: FolderSpots, key: String): Modifier = onGloballyPositioned { s.map[key] = it }

/**
 * ضغط مطوّل على مجلد يحدده فورًا، والسحب بعدها فوق غيره يحدد ما بينهما (كالمستندات)، والرجوع يلغي ما تجاوزه.
 * يوضع خارج التمرير الأفقي ([scroll])، فيتمرر الصف وحده عند طرفيه. [wrap]: بلاطات على أسطر، فيكفي سحب أفقي أثناء التحديد.
 */
fun Modifier.dragToSelectFolders(
    spots: FolderSpots, keys: List<String>, sel: LibrarySelection, scroll: ScrollState?, wrap: Boolean = false
): Modifier = composed {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val now by rememberUpdatedState(keys)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val own = remember { arrayOfNulls<LayoutCoordinates>(1) }
    onGloballyPositioned { own[0] = it }.pointerInput(spots, sel, rtl) {
        fun hit(p: Offset): Int {
            val o = own[0]?.takeIf { it.isAttached } ?: return -1
            return now.indexOfFirst { k ->
                val s = spots.map[k]?.takeIf { it.isAttached } ?: return@indexOfFirst false
                Rect(o.localPositionOf(s, Offset.Zero), s.size.toSize()).contains(p)
            }
        }
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val anchor = hit(down.position)
            if (anchor < 0) return@awaitEachGesture
            var last = down.position
            val early = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val ch = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull false
                    if (!ch.pressed) return@withTimeoutOrNull false
                    val d = ch.position - down.position
                    if (d.getDistance() > viewConfiguration.touchSlop) {
                        last = ch.position
                        return@withTimeoutOrNull wrap && sel.on && kotlin.math.abs(d.x) > kotlin.math.abs(d.y)
                    }
                }
                @Suppress("UNREACHABLE_CODE") false
            }
            if (early == false) return@awaitEachGesture
            if (early == null) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            sel.on = true
            val base = sel.folders.toList()
            fun apply(p: Offset) {
                val cur = hit(p)
                if (cur < 0 || anchor > now.lastIndex) return
                val want = (base + now.subList(minOf(anchor, cur), maxOf(anchor, cur) + 1)).distinct()
                sel.folders.removeAll { it !in want }
                want.forEach { if (it !in sel.folders) sel.folders.add(it) }
            }
            apply(last)
            var auto: Job? = null
            val edge = 40.dp.toPx()
            fun dir() = if (scroll == null) 0f else if (last.x > size.width - edge) 1f else if (last.x < edge) -1f else 0f
            try {
                while (true) {
                    val ch = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    ch.consume()
                    if (!ch.pressed) break
                    last = ch.position
                    apply(last)
                    // لا يتمرر الصف قبل أن يتحرك الإصبع من مكانه
                    if (dir() != 0f && (last - down.position).getDistance() > viewConfiguration.touchSlop && auto?.isActive != true) auto = scope.launch {
                        while (dir() != 0f) {
                            scroll!!.scrollBy(dir() * 9.dp.toPx() * if (rtl) -1f else 1f)
                            apply(last)
                            kotlinx.coroutines.delay(16)
                        }
                    }
                }
            } finally {
                auto?.cancel()
            }
        }
    }
}

/** دائرة التحديد على المجلد: الضغط عليها يحدد المجلد كاملًا، وعلى بقية البطاقة يفتحه. */
@Composable
internal fun FolderMark(visible: Boolean, on: Boolean, size: Dp, modifier: Modifier = Modifier, onClick: () -> Unit) {
    AnimatedVisibility(
        visible, modifier,
        enter = scaleIn(Motion.grow(), initialScale = 0.2f) + fadeIn(), exit = scaleOut(targetScale = 0.2f) + fadeOut()
    ) {
        Box(
            Modifier.size(size + 14.dp).clickable(remember { MutableInteractionSource() }, null, onClickLabel = L("تحديد", "Select"), onClick = onClick),
            contentAlignment = Alignment.TopStart
        ) {
            Box(
                Modifier.size(size).clip(CircleShape).background(if (on) Lib.accent else Color.White.copy(alpha = 0.92f))
                    .border(2.dp, if (on) Color.White else Lib.line, CircleShape),
                contentAlignment = Alignment.Center
            ) { if (on) PhIcon(R.drawable.ph_check, Color.White, size * 0.58f) }
        }
    }
}

/** عدد المحدد داخل المجلد. */
@Composable
internal fun FolderBadge(n: Int, modifier: Modifier = Modifier) {
    AnimatedVisibility(n > 0, modifier, enter = fadeIn(tween(160)), exit = fadeOut(tween(160))) {
        var last by remember { mutableStateOf(n) }
        if (n > 0) last = n
        Box(
            Modifier.height(20.dp).widthIn(min = 20.dp).clip(CircleShape).background(Lib.accent).border(1.5.dp, Color.White, CircleShape).padding(horizontal = 5.dp),
            contentAlignment = Alignment.Center
        ) { Text("$last", fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1) }
    }
}

/** نقل المحدد كله إلى موضوع أو مجلد. */
@Composable
internal fun MoveSelectionDialog(paths: List<String>, docs: List<DocEntry>, onDismiss: () -> Unit, onDone: () -> Unit) {
    FolderPickDialog(
        title = L("نقل ${paths.size + docs.size} عناصر", "Move {1} {1|item|items}", paths.size + docs.size),
        subtitle = L("اختر الموضوع أو المجلد الذي توضع بداخله", "Choose the topic or folder to put them in"),
        selected = null,
        noneLabel = L("خارج المواضيع (المستوى الأعلى)", "Outside topics (top level)"),
        allowCreate = true,
        disabled = { d -> paths.any { inFolder(d, it) } },
        onPick = { dest -> AppController.moveSelection(paths, docs.map { it.id }, dest); onDone() },
        onDismiss = onDismiss
    )
}

/** «موضوع واحد · مجلدان · 3 مستندات». */
internal fun pickedLabel(paths: List<String>, docs: List<DocEntry>): String {
    val topics = paths.count { '/' !in it }
    val inner = paths.size - topics
    return listOfNotNull(
        L("$topics موضوع", "{1} {1|topic|topics}", topics).takeIf { topics > 0 },
        L("$inner مجلد", "{1} {1|folder|folders}", inner).takeIf { inner > 0 },
        docsCountLabel(docs.size).takeIf { docs.isNotEmpty() }
    ).joinToString(" · ")
}

/** سؤال واحد عند حذف مواد ومجلدات: وحدها، أو مع مستنداتها. */
@Composable
internal fun DeleteSelectionDialog(paths: List<String>, docs: List<DocEntry>, onDismiss: () -> Unit, onDone: () -> Unit) {
    var everything by remember { mutableStateOf(false) }
    val n = AppController.library.count { e -> paths.any { inFolder(e.folder, it) } }
    AppDialog(
        icon = R.drawable.ph_trash,
        title = L("حذف ${paths.size + docs.size} عناصر؟", "Delete {1} {1|item|items}?", paths.size + docs.size),
        subtitle = pickedLabel(paths, docs),
        confirm = L("حذف", "Delete"), danger = true,
        onConfirm = { AppController.deleteSelection(paths, docs, everything); onDone() },
        onDismiss = onDismiss
    ) {
        SubjectDeleteOption(
            L("المواضيع والمجلدات فقط", "Topics and folders only"),
            L("تبقى مستنداتها (${n})", "Their documents stay ({1})", n), !everything, danger = false
        ) { everything = false }
        Spacer(Modifier.height(10.dp))
        SubjectDeleteOption(
            L("مع مستنداتها", "With their documents"),
            L("يُحذف كل ما بداخلها (${n} مستند)", "Everything inside is deleted ({1} {1|document|documents})", n), everything, danger = true
        ) { everything = true }
        if (docs.isNotEmpty()) Text(
            L("والمستندات المحددة وحدها (${docs.size}) تُحذف في الحالتين", "The {1} {1|document|documents} you selected separately {1|is|are} deleted either way", docs.size),
            fontSize = 12.sp, color = DlgColors.sub, modifier = Modifier.padding(top = 10.dp)
        )
        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            PhIcon(R.drawable.ph_undo, DlgColors.sub, 14.dp)
            Spacer(Modifier.width(6.dp))
            Text(L("يمكنك التراجع خلال 10 ثوانٍ", "You can undo it for 10 seconds"), fontSize = 12.sp, color = DlgColors.sub)
        }
    }
}

/** مشاركة عدة مواضيع: ملف مستقل لكل موضوع بكل ما فيه، ومعها المستندات المحددة بصيغة PDF. */
@Composable
internal fun ShareTopicsSheet(paths: List<String>, docs: List<DocEntry>, phone: Boolean, onDismiss: () -> Unit, onStarted: () -> Unit) {
    val ctx = LocalContext.current
    val sizes = paths.map { it to SubjectPackage.docsIn(it).size }
    val pdfs = docs.filter { !it.locked || it.id in AppController.unlocked }
    val locked = docs.size - pdfs.size + AppController.library.count { e -> e.locked && e.id !in AppController.unlocked && paths.any { inFolder(e.folder, it) } }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // الهاتف: من أسفل الشاشة
        if (phone) (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
            ?.setGravity(android.view.Gravity.BOTTOM)
        val shape = RoundedCornerShape(24.dp)
        Column(
            Modifier.padding(16.dp).widthIn(max = 440.dp).fillMaxWidth()
                .shadow(18.dp, shape).clip(shape).background(DlgColors.card).border(1.dp, DlgColors.border, shape).padding(20.dp)
        ) {
            Text(
                if (docs.isEmpty()) L("مشاركة ${paths.size} مواضيع", "Share {1} {1|topic|topics}", paths.size)
                else L("مشاركة ${paths.size + docs.size} عناصر", "Share {1} {1|item|items}", paths.size + docs.size),
                fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, color = DlgColors.text
            )
            Text(
                if (docs.isEmpty()) L("ملف مستقل لكل موضوع", "One file for each topic")
                else L("ملف مستقل لكل موضوع، وPDF لكل مستند", "One file for each topic, a PDF for each document"),
                fontSize = 12.5.sp, color = DlgColors.sub, modifier = Modifier.padding(top = 3.dp, bottom = 12.dp)
            )
            Column(Modifier.weight(1f, fill = false).heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                sizes.forEach { (p, n) ->
                    ShareFileRow(R.drawable.ph_folder, SubjectPackage.fileName(p), if (n == 0) L("لا توجد ملفات هنا", "There are no files here") else docsCountLabel(n), n > 0)
                }
                pdfs.forEach { ShareFileRow(R.drawable.ph_note, it.name + ".pdf", pagesCount(it.pageCount), true) }
            }
            if (locked > 0) Text(
                L("$locked مستند مقفل لن يُضاف", "{1} locked document(s) won’t be included", locked),
                fontSize = 12.sp, color = DlgColors.danger, modifier = Modifier.padding(top = 4.dp)
            )
            Row(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                DlgButton(L("مشاركة", "Share"), primary = true, enabled = pdfs.isNotEmpty() || sizes.any { it.second > 0 }, modifier = Modifier.weight(1f)) {
                    SubjectPackage.exportMany(ctx, paths, docs.map { it.id })
                    onStarted()
                }
            }
        }
    }
}

@Composable
private fun ShareFileRow(icon: Int, name: String, info: String, enabled: Boolean) {
    val shape = RoundedCornerShape(16.dp)
    val a = if (enabled) 1f else 0.45f
    Row(
        Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(shape).border(1.dp, DlgColors.border, shape).padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(Lib.accentSoft), contentAlignment = Alignment.Center) {
            PhIcon(icon, Lib.accentDeep.copy(alpha = a), 20.dp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = DlgColors.text.copy(alpha = a), maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            Text(info, fontSize = 12.sp, color = DlgColors.sub, maxLines = 1)
        }
    }
}
