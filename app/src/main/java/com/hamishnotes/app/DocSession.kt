package com.hamishnotes.app

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID
import kotlin.math.abs
import kotlin.math.hypot

sealed interface SessionStatus {
    object Loading : SessionStatus
    object Ready : SessionStatus
    class Failed(val message: String) : SessionStatus
}

/** يمسح كل خط تلمسه الممحاة كاملًا. يعيد القائمة نفسها إن لم يتغير شيء. */
fun eraseStrokes(list: List<Ink>, at: Offset, radius: Float, canErase: (Ink) -> Boolean = { true }): List<Ink> {
    var changed = false
    val out = ArrayList<Ink>(list.size)
    for (s in list) {
        val hit = canErase(s) && when {
            s.fill -> InkFill.hit(s.pts, at.x, at.y, radius, s.width)
            // الشكل: خطه كله، لا رؤوسه فقط
            s.shape -> outlineDist(s.pts, at.x, at.y) < radius
            else -> s.pts.any { hypot(it.x - at.x, it.y - at.y) < radius }
        }
        val inside = !hit && canErase(s) && s.shapeFill && InkFill.winding(at.x, at.y, listOf(s.pts)) != 0
        when {
            hit || (inside && s.isArrowHead()) -> changed = true
            // داخل شكل مملوء: يزول الملء كله ويبقى الخط الخارجي
            inside -> { changed = true; out.add(s.copy(shapeFill = false)) }
            else -> out.add(s)
        }
    }
    return if (changed) out else list
}

/**
 * يمسح الجزء الذي تلمسه الممحاة فقط: يُقسم الخط عند دائرة الممحاة إلى قطعتين ويبقى الباقي.
 * تُضاف نقاط وسيطة أولًا حتى لا تعبر الممحاة بين نقطتين متباعدتين دون أن تقطع الخط.
 */
fun eraseStrokesArea(list: List<Ink>, at: Offset, radius: Float, canErase: (Ink) -> Boolean = { true }): List<Ink> {
    fun inside(p: Pt) = hypot(p.x - at.x, p.y - at.y) < radius
    var changed = false
    val out = ArrayList<Ink>(list.size + 2)
    for (s in list) {
        if (!canErase(s)) {
            out.add(s); continue
        }
        // حرف مملوء (تجميل الخط): يُقص منه ما مرت عليه الممحاة فقط
        if (s.fill) {
            val parts = InkCut.cut(s, at.x, at.y, radius)
            if (parts == null) out.add(s) else { changed = true; out.addAll(parts) }
            continue
        }
        // رفض سريع بالمستطيل المحيط
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        for (p in s.pts) {
            if (p.x < minX) minX = p.x; if (p.x > maxX) maxX = p.x
            if (p.y < minY) minY = p.y; if (p.y > maxY) maxY = p.y
        }
        if (at.x < minX - radius || at.x > maxX + radius || at.y < minY - radius || at.y > maxY + radius) {
            out.add(s); continue
        }
        val step = (radius * 0.4f).coerceAtLeast(1e-4f)
        val dense = ArrayList<Pt>(s.pts.size * 2)
        for (i in s.pts.indices) {
            val b = s.pts[i]
            if (i > 0) {
                val a = s.pts[i - 1]
                val d = hypot(b.x - a.x, b.y - a.y)
                val n = (d / step).toInt().coerceAtMost(200)
                for (k in 1 until n) {
                    val f = k.toFloat() / n
                    dense.add(Pt(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f, a.p + (b.p - a.p) * f))
                }
            }
            dense.add(b)
        }
        if (dense.none { inside(it) }) {
            // داخل شكل مملوء دون لمس خطه: يزول الملء كله ويبقى الخط الخارجي
            if (s.shapeFill && !s.isArrowHead() && InkFill.winding(at.x, at.y, listOf(s.pts)) != 0) {
                changed = true
                out.add(s.copy(shapeFill = false))
            } else out.add(s)
            continue
        }
        changed = true
        var cur = ArrayList<Pt>()
        for (p in dense) {
            if (inside(p)) {
                // الشكل المقطوع لم يعد مغلقاً: بلا ملء
                if (cur.size >= 2) out.add(s.copy(pts = cur, shapeFill = false))
                cur = ArrayList()
            } else {
                cur.add(p)
            }
        }
        if (cur.size >= 2) out.add(s.copy(pts = cur, shapeFill = false))
    }
    return if (changed) out else list
}

/** طلب فتح نافذة مربع النص: boxId = null لإنشاء مربع جديد في الصفحة page. */
data class TextDialogReq(val boxId: String?, val page: Int, val sticky: Boolean = false)

/** منطقة نافذة الكتابة المكبّرة على الصفحة (إحداثيات الصفحة، h يُحسب من نسبة النافذة). */
data class ZoomBox(val page: Int, val x: Float, val y: Float, val w: Float, val h: Float = w * 0.3f)

/** خطوط محددة بأداة التحديد الحر في صفحة واحدة (المقارنة بالمرجع ===). */
class LassoSel(
    val page: Int,
    val strokes: List<Ink>,
    val imageIds: List<String> = emptyList(),
    val textIds: List<String> = emptyList()
) {
    fun isEmpty() = strokes.isEmpty() && imageIds.isEmpty() && textIds.isEmpty()
}

/** ما نُسخ بأداة التحديد: يُلصق في أي صفحة أو أي مستند آخر. */
class PageClip(
    val docId: String, val strokes: List<Ink>, val images: List<ImageItem>, val texts: List<TextBox>,
    val notes: List<StickyNote> = emptyList()
)

object PageClipboard {
    var clip by mutableStateOf<PageClip?>(null)
}

class EditSnapshot(
    val ink: Map<Int, List<Ink>>,
    val images: Map<Int, List<ImageItem>>,
    val marks: Map<Int, List<TextMark>>,
    val texts: Map<Int, List<TextBox>>,
    val edits: SummaryEdits,
    val notes: Map<Int, List<StickyNote>> = emptyMap(),
    val tapes: Map<Int, List<Tape>> = emptyMap()
)

/**
 * حالة مستند مفتوح في تبويب. تبقى حية عند تبديل التبويبات وعند تدوير الشاشة،
 * والكتابة والصور وبنية الصفحات تُحفظ على القرص بعد كل تعديل.
 */
/** حجم الملاحظة المطوية (نسبة لعرض الصفحة). */
const val NOTE_COLLAPSED = 0.045f

class DocSession(entry: DocEntry) {
    val id: String = entry.id
    /** خريطة ذهنية مستقلة: تُعرض الخريطة بدل الصفحات. */
    val isMap: Boolean = entry.isMap

    var title by mutableStateOf(entry.name)
    var status by mutableStateOf<SessionStatus>(SessionStatus.Loading)
    var pdf by mutableStateOf<PdfDoc?>(null)
    /** تبويب فُتح مع غيره ولم يُضغط بعد: لا يُحمَّل ولا ينتظره أحد. */
    var parked by mutableStateOf(false)

    // ---- التكبير والتحريك ----
    var scale by mutableStateOf(1f)
    var panX by mutableStateOf(0f)

    /** تضبطه شاشة القراءة؛ يكبّر/يصغّر حول مركز العرض (لأزرار + و −). */
    var zoomHook: ((Float) -> Unit)? = null

    // ---- درج الصفحات ----
    var drawerOpen by mutableStateOf(false)
    var drawerWidth by mutableStateOf(150f)

    var annotations by mutableStateOf<Map<Int, List<Ink>>>(emptyMap())
    var images by mutableStateOf<Map<Int, List<ImageItem>>>(emptyMap())
    private var selImage = mutableStateOf<String?>(null)
    var selectedImageId: String?
        get() = selImage.value
        set(v) { if (v != null && v != selImage.value) barHidden = false; selImage.value = v }

    /**
     * شريط العنصر المحدد مخفي: يختفي أثناء سحب العنصر ويبقى مخفيًا بعد الإفلات،
     * ويعود بضغطة مطوّلة على العنصر. تحديد عنصر جديد يُظهره من جديد.
     */
    var barHidden by mutableStateOf(false)
    /** الإصبع ما زال يحدد (نصًا أو بسحب): الشريط لا يظهر إلا بعد اكتمال التحديد. */
    var selecting by mutableStateOf(false)

    /** تمييزات النص الملتقطة (مصدر درج «ملخصات»)، ومربعات النص المكتوب. */
    var marks by mutableStateOf<Map<Int, List<TextMark>>>(emptyMap())
    var texts by mutableStateOf<Map<Int, List<TextBox>>>(emptyMap())
    private var selText = mutableStateOf<String?>(null)
    var selectedTextId: String?
        get() = selText.value
        set(v) { if (v != null && v != selText.value) barHidden = false; selText.value = v }

    /** الملاحظات اللاصقة والمحددة منها. */
    var notes by mutableStateOf<Map<Int, List<StickyNote>>>(emptyMap())
    private var selNote = mutableStateOf<String?>(null)
    var selectedNoteId: String?
        get() = selNote.value
        set(v) { if (v != null && v != selNote.value) barHidden = false; selNote.value = v }
    /** ملاحظة يُكتب نصها الآن بلوحة المفاتيح. */
    var noteTextEditId by mutableStateOf<String?>(null)

    /** الأشرطة اللاصقة لكل صفحة (Tape.kt)، والشريط الذي يُرسم الآن. */
    var tapes by mutableStateOf<Map<Int, List<Tape>>>(emptyMap())
    var tapeDraft by mutableStateOf<Tape?>(null)

    var textDialog by mutableStateOf<TextDialogReq?>(null)

    // ---- درج الملخصات ----
    var summaryOpen by mutableStateOf(false)
    /** تظليل لُمس بالإصبع والملخص مفتوح: الملخص ينتقل إليه (المعرّف ووقت اللمس). */
    var summaryFocus by mutableStateOf<Pair<String, Long>?>(null)
    /** وقت آخر إصبع نزل على تظليل والملخص مفتوح: هذه اللمسة لا تغلق الملخص. */
    @Volatile var markTapDownAt = 0L

    /** التظليل الظاهر في الملخص عند نقطة على الصفحة (إحداثيات منسوبة لعرض الصفحة). */
    fun markAt(page: Int, x: Float, y: Float): TextMark? {
        val pad = 0.004f
        return marks[page]?.firstOrNull { m ->
            m.inSummary && m.rects.any { r -> x >= r.l - pad && x <= r.r + pad && y >= r.t - pad && y <= r.b + pad }
        }
    }

    /** درج خيارات الصفحة على اليمين. */
    var pageMenuOpen by mutableStateOf(false)

    /** تعديلات المستخدم على الملخص (عنوان/نص، جداول، ترتيب) فوق الترتيب التلقائي. */
    var summaryEdits by mutableStateOf(SummaryEdits())

    // ---- بطاقات المستخدم، والنجوم، والعلامات المرجعية ----
    var customCards by mutableStateOf<List<Card>>(emptyList())
    var starred by mutableStateOf<Set<String>>(emptySet())
    var bookmarks by mutableStateOf<Set<Int>>(emptySet())

    /** نص يُبحث عنه فور فتح المستند (من البحث في كل المكتبة). */
    var pendingQuery: String? = null

    var pendingPage: Int = 0

    /** يطبق بحثًا مؤجلًا (من البحث في كل المكتبة): يفتح شريط البحث وينتقل لأول نتيجة في الصفحة المطلوبة. */
    /** صفحة يُنتقل إليها بعد اكتمال فتح المستند (من رابط)، -1 = لا شيء. */
    var pendingJump = -1

    fun applyPending() {
        val j = pendingJump
        if (j >= 0) {
            pendingJump = -1
            AppController.scope.launch { listState.scrollToItem(j.coerceIn(0, maxOf(0, (pdf?.count ?: 1) - 1))) }
        }
        val q = pendingQuery ?: return
        pendingQuery = null
        searchOpen = true
        val page = pendingPage
        fun go() = runSearch(q, navigate = false, fromPage = page)
        val loading = loadAllText()
        if (loading == null) {
            go()
            return
        }
        // النص المحفوظ ما زال يُحمَّل: الصفحة المطلوبة تظهر الآن، ثم ينتقل إلى النتيجة نفسها
        searchQuery = q
        if (j < 0) AppController.scope.launch { listState.scrollToItem(page.coerceIn(0, maxOf(0, (pdf?.count ?: 1) - 1))) }
        AppController.scope.launch {
            loading.join()
            if (!disposed && searchOpen && searchQuery == q) go()
        }
    }

    fun addCustomCard(front: String, back: String) {
        val f = front.trim()
        val b = back.trim()
        if (f.isEmpty() || b.isEmpty()) return
        customCards = customCards + Card("u:" + UUID.randomUUID().toString(), f, b)
        persist()
        Widgets.refresh(AppController.appContext, Widgets.Group.CARDS)
        AppController.say(MsgKind.DONE, L("أُضيفت البطاقة", "Card added"))
    }

    fun updateCustomCard(cardId: String, front: String, back: String) {
        val f = front.trim()
        val b = back.trim()
        if (f.isEmpty() || b.isEmpty()) return
        customCards = customCards.map { if (it.id == cardId) it.copy(front = f, back = b) else it }
        persist()
        Widgets.refresh(AppController.appContext, Widgets.Group.CARDS)
    }

    fun deleteCustomCard(cardId: String) {
        customCards = customCards.filter { it.id != cardId }
        starred = starred - cardId
        persist()
        Widgets.refresh(AppController.appContext, Widgets.Group.CARDS)
    }

    fun toggleStar(cardId: String) {
        starred = if (cardId in starred) starred - cardId else starred + cardId
        persist()
    }

    fun toggleBookmark(page: Int) {
        bookmarks = if (page in bookmarks) bookmarks - page else bookmarks + page
        persist()
        AppController.say(MsgKind.DONE, if (page in bookmarks) L("أُضيفت علامة على الصفحة ${page + 1}", "Bookmarked page {1}", page + 1) else L("أُزيلت العلامة", "Bookmark removed"))
    }

    /** تضبطهما شاشة القراءة: الانتقال إلى موضع تمييز، وملاءمة الصفحة كاملة/عرض الشاشة. */
    var jumpHook: ((TextMark) -> Unit)? = null
    var fitHook: (() -> Unit)? = null

    val undoStack = mutableStateListOf<EditSnapshot>()
    val redoStack = mutableStateListOf<EditSnapshot>()

    val listState = LazyListState(entry.lastPage.coerceIn(0, maxOf(0, entry.pageCount - 1)), 0)

    // ---- الصفحة الحالية: آخر صفحة لُمست أو كُتب عليها، وإلا الأكثر ظهوراً على الشاشة ----
    /** آخر صفحة لمسها المستخدم (-1 = لا شيء؛ تُلغى عند التمرير باليد). */
    var activePage by mutableStateOf(-1)

    /** الصفحة الأكثر ظهوراً في الشاشة الآن. */
    fun mostVisiblePage(): Int {
        val info = listState.layoutInfo
        val vis = info.visibleItemsInfo
        if (vis.isEmpty()) return listState.firstVisibleItemIndex
        val top = info.viewportStartOffset + topInset
        val bottom = info.viewportEndOffset
        return vis.maxByOrNull { minOf(it.offset + it.size, bottom) - maxOf(it.offset, top) }?.index
            ?: listState.firstVisibleItemIndex
    }

    /** رقم الصفحة الذي يظهر في الشريط وتعمل عليه الأزرار (إضافة صورة، ملصق، ...). */
    fun currentPage(): Int {
        val n = pdf?.count ?: Int.MAX_VALUE
        val a = activePage
        if (a in 0 until n && listState.layoutInfo.visibleItemsInfo.any { it.index == a }) return a
        return mostVisiblePage().coerceIn(0, maxOf(0, n - 1))
    }

    /** وسط الجزء الظاهر من الصفحة (بوحدات عرض الصفحة): هنا توضع الصورة أو الملصق عند النقر. */
    fun visibleCenter(page: Int): Offset {
        val ratio = pdf?.ratio(page) ?: 0.707f
        val pageH = 1f / ratio
        val info = listState.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { v -> v.index == page } ?: return Offset(0.5f, pageH / 2f)
        if (item.size <= 0) return Offset(0.5f, pageH / 2f)
        val top = maxOf(item.offset, info.viewportStartOffset + topInset)
        val bottom = minOf(item.offset + item.size, info.viewportEndOffset)
        val cy = ((top + bottom) / 2f - item.offset) / item.size * pageH
        return Offset(0.5f, cy.coerceIn(0f, pageH))
    }

    /** مواضع الصفحات الظاهرة في النافذة (لإسقاط الصور والملصقات المسحوبة عليها). */
    val pageWindowRects = HashMap<Int, androidx.compose.ui.geometry.Rect>()
    /** يزيد كلما تحركت صفحة في النافذة (تمرير، تكبير): الأشرطة فوق العناصر تعيد تموضعها فقط حينها. */
    var pageRectsVersion by androidx.compose.runtime.mutableIntStateOf(0)
    /** ما يغطيه شريط الأدوات العائم من أعلى قائمة الصفحات. */
    var topInset = 0
    /** الجزء الظاهر من قائمة الصفحات في النافذة، تحت شريط الأدوات (للتمرير التلقائي أثناء سحب عنصر إليها). */
    var pagesViewport = androidx.compose.ui.geometry.Rect.Zero

    /** الصفحة التي تقع تحت نقطة في النافذة، وموضعها داخل الصفحة بوحدات عرض الصفحة. */
    fun pageAt(win: Offset): Pair<Int, Offset>? {
        val vis = listState.layoutInfo.visibleItemsInfo.map { it.index }.toSet()
        val hit = pageWindowRects.entries.firstOrNull { it.key in vis && it.value.contains(win) } ?: return null
        val r = hit.value
        if (r.width <= 0f) return null
        return hit.key to Offset((win.x - r.left) / r.width, (win.y - r.top) / r.width)
    }

    // ---- الكتابة المباشرة على الصفحة ----
    /** مربع النص الذي يُكتب فيه الآن مباشرة على الصفحة (null = لا شيء). */
    var inlineEditId by mutableStateOf<String?>(null)

    /** يبدأ الكتابة المباشرة في مربع موجود. */
    fun startInlineEdit(boxId: String) {
        if (inlineEditId != null && inlineEditId != boxId) finishInlineEdit()
        beginEdit()
        inlineEditId = boxId
        selectedTextId = boxId
        selectedImageId = null
    }

    /** ينهي الكتابة المباشرة: مربع فارغ يُحذف، وإلا يُحفظ التعديل كخطوة تراجع واحدة. */
    fun finishInlineEdit() {
        val id = inlineEditId ?: return
        inlineEditId = null
        val tb = textBox(id)
        if (tb != null && tb.text.isBlank()) {
            texts = texts + (tb.page to (texts[tb.page] ?: emptyList()).filter { it.id != id })
            if (selectedTextId == id) selectedTextId = null
        }
        if (snapshot != null) endEdit() else persist()
    }

    /** يحذف مربع النص المفتوح للكتابة (خطوة تراجع واحدة مع ما كُتب فيه). */
    fun deleteInlineBox() {
        val id = inlineEditId ?: return
        updateTextBox(id) { it.copy(text = "") }
        finishInlineEdit()
    }

    /**
     * يضع مربع نص فارغاً ويفتح الكتابة فيه مباشرة: عند النقر (y مستوى السطر) بعرض افتراضي،
     * أو في المستطيل الذي رسمه المستخدم (top = true: y أعلى المربع، و[width] عرضه).
     */
    fun placeInlineText(page: Int, x: Float, y: Float, color: Color, size: Float, width: Float = 0.42f, top: Boolean = false) {
        finishInlineEdit()
        val ratio = pdf?.ratio(page) ?: 0.707f
        val w = width.coerceIn(0.04f, 1f)
        val tb = TextBox(
            UUID.randomUUID().toString(), page,
            x.coerceIn(0f, 1f - w * 0.3f), (if (top) y else y - size * 0.6f).coerceIn(0f, maxOf(0f, 1f / ratio - size * 1.4f)),
            w, "", color, size
        )
        beginEdit()
        texts = texts + (page to ((texts[page] ?: emptyList()) + tb))
        inlineEditId = tb.id
        selectedTextId = tb.id
        selectedImageId = null
        activePage = page
    }

    /** تخطيط النص المعروض لكل مربع نص وعرض الصفحة بالبكسل (لمعرفة الكلمة تحت الإصبع أو القلم). */
    val textLayouts = HashMap<String, Pair<androidx.compose.ui.text.TextLayoutResult, Float>>()

    /** بدائل كلمة متحولة معروضة للتصحيح: [start, end) موضع الكلمة في نص المربع. */
    class AltPopup(val boxId: String, val page: Int, val start: Int, val end: Int, val alts: List<String>, val at: Offset)
    var altPopup by mutableStateOf<AltPopup?>(null)

    /** يستبدل الكلمة المعروضة ببديل (خطوة تراجع واحدة). */
    fun applyAlt(p: AltPopup, word: String) {
        altPopup = null
        val tb = textBox(p.boxId) ?: return
        if (p.end > tb.text.length || p.start > p.end) return
        val old = tb.text.substring(p.start, p.end)
        beginEdit()
        updateTextBox(p.boxId) {
            val others = (it.alts[old] ?: emptyList()) + old
            it.copy(
                text = it.text.substring(0, p.start) + word + it.text.substring(p.end),
                alts = it.alts - old + (word to others.filter { o -> o != word }.distinct())
            )
        }
        endEdit()
    }

    /** مكان زري الصور والملصقات في النافذة: درجهما يخرج من الزر ويستقر تحته. */
    val trayAnchors = androidx.compose.runtime.mutableStateMapOf<String, androidx.compose.ui.geometry.Rect>()

    /** الدرج الجانبي المفتوح: "stickers" أو "photos" أو null. */
    var trayMode by mutableStateOf<String?>(null)

    // ---- القراءة الضوئية والتحديد والبحث ----
    val ocr = mutableStateMapOf<Int, OcrPage>()
    /** البحث لم يشمل كل الصفحات بعد: بقيتها تُحمَّل أو تُقرأ الآن. */
    var searching by mutableStateOf(false)
        private set
    /** صورة الصفحة الأخيرة محفوظة من قبل: تظهر حتى تجهز الصفحة الحية. */
    internal var openingPicture by mutableStateOf<PagePicture?>(null)
    /** هايلايتر على صفحة لم تُقرأ بعد: يظهر كما رُسم حتى يُلتقط على كلماته. */
    val waitingMarks = mutableStateMapOf<Int, List<Ink>>()
    /** آخر لحظة تمرير (تُحدَّث من شاشة القراءة). */
    @Volatile var lastScrollAt = 0L
    var pageBusy by mutableStateOf<Int?>(null)
    var selection by mutableStateOf<TextSelection?>(null)

    var searchOpen by mutableStateOf(false)
    var searchQuery by mutableStateOf("")
    var hits by mutableStateOf<List<SearchHit>>(emptyList())
        private set
    /** النتائج نفسها حسب الصفحة، فلا تصفّي كل صفحة ظاهرة آلاف النتائج. */
    var hitsByPage by mutableStateOf<Map<Int, List<SearchHit>>>(emptyMap())
        private set
    var hitIndex by mutableStateOf(0)
    var hitNav by mutableStateOf(0)

    /** النص الرقمي داخل ملفات PDF (يدعم العربية). يُنشأ عند فتح المستند. */
    private var textLayer: PdfTextLayer? = null
    /** الصفحات الموجودة في القائمة التي رُسمت بوضوحها. */
    val sharpPages = androidx.compose.runtime.mutableStateMapOf<Int, Boolean>()
    /** ما يعرضه القارئ: يبقى بعد الإغلاق حتى تحل محله الشاشة التالية (صوره في الذاكرة، ولا يُرسم منه جديد). */
    val shownPdf: PdfDoc? get() = pdf ?: closedPdf
    private var closedPdf: PdfDoc? = null

    /** يفرغ ذاكرة قارئ النص إن لم تكن هناك قراءة جارية؛ يُفتح الملف من جديد عند الحاجة. */
    fun releaseText() {
        val layer = textLayer ?: return
        if (reading > 0 || richJob?.isActive == true) return
        AppController.scope.launch(Dispatchers.IO) { layer.release() }
    }

    /** فهرس عناوين الملف الأصلي (فارغ إن لم يكن فيه فهرس). */
    var outline by mutableStateOf<List<PdfTextLayer.OutlineItem>>(emptyList())

    // ---- الفهرس القابل للتعديل ----
    private val outlinePrefs by lazy {
        AppController.appContext.getSharedPreferences("mynotes_outline", android.content.Context.MODE_PRIVATE)
    }

    /** فهرس عدّله المستخدم؛ null = فهرس الملف الأصلي كما هو. */
    var outlineCustom by mutableStateOf<List<OutlineEntry>?>(null)
        private set
    private var outlineLoaded = false

    /** العناوين المعروضة في درج الصفحات. */
    fun outlineEntries(): List<OutlineEntry> {
        if (!outlineLoaded) {
            outlineLoaded = true
            outlineCustom = try {
                val raw = outlinePrefs.getString(id, null)
                if (raw == null) null else {
                    val a = org.json.JSONArray(raw)
                    (0 until a.length()).map { i ->
                        val o = a.getJSONObject(i)
                        OutlineEntry(o.getString("t"), o.optInt("l", 0), o.optInt("p", 0))
                    }
                }
            } catch (t: Throwable) {
                null
            }
        }
        return outlineCustom ?: outline.map { OutlineEntry(it.title, it.level, pageOfMain(it.pageIndex)) }
    }

    fun saveOutline(list: List<OutlineEntry>) {
        outlineCustom = list
        val a = org.json.JSONArray()
        list.forEach { a.put(org.json.JSONObject().put("t", it.title).put("l", it.level).put("p", it.page)) }
        outlinePrefs.edit().putString(id, a.toString()).apply()
    }

    /** يضيف عنوانًا للصفحة في موضعه حسب ترتيب الصفحات. */
    fun addOutlineEntry(page: Int, title: String) {
        // فهرس الملف نفسه لم يُقرأ بعد: العنوان يُضاف إليه، لا بدلًا منه
        val loading = loadOutline()
        if (loading == null) insertOutline(page, title) else AppController.scope.launch {
            loading.join()
            if (!disposed) insertOutline(page, title)
        }
    }

    private fun insertOutline(page: Int, title: String) {
        val list = outlineEntries().toMutableList()
        val at = list.indexOfFirst { it.page > page }.let { if (it < 0) list.size else it }
        list.add(at, OutlineEntry(title, 0, page))
        saveOutline(list)
    }

    fun resetOutline() {
        outlineCustom = null
        outlinePrefs.edit().remove(id).apply()
    }

    /** رقم الصفحة الحالي لصفحة من الملف الأصلي (بعد أي إضافة أو ترتيب)، أو -1. */
    fun pageOfMain(mainIndex: Int): Int =
        pdf?.pages?.indexOfFirst { it.src == "main" && it.index == mainIndex } ?: -1
    private var snapshot: EditSnapshot? = null
    private var disposed = false

    /** علامات التسجيل المعروضة في كل صفحة (AudioMarks.kt)، لنقرة الإصبع. */
    internal val audioMarks = HashMap<Int, List<AudioMarkArt>>()
    /** بدايات الفقرات المسجّلة في الصفحات المعروضة: (التسجيل، الموضع فيه). */
    internal val audioStarts = mutableStateMapOf<Int, List<Pair<String, Long>>>()

    /** الملف مفتوحًا قبل اكتمال تحميل الكتابة: تُعرض منه الصفحة الأخيرة فورًا للقراءة فقط. */
    var previewDoc by mutableStateOf<PdfDoc?>(null)
        private set

    /** الصفحة التي سيُفتح عليها المستند (رابط، أو نتيجة بحث، أو آخر صفحة). */
    fun openingPage(): Int = when {
        pendingJump >= 0 -> pendingJump
        pendingQuery != null -> pendingPage
        else -> listState.firstVisibleItemIndex
    }

    /**
     * يفتح المستند. الكتابة والتمييزات تُحمَّل كاملة قبل أن يصير جاهزًا (فلا يُحفظ شيء فوقها)،
     * أما مقاسات بقية الصفحات والنص المقروء فتُحمَّل في الخلفية بعد ظهور الصفحة؛ من يحتاجها كاملة ينتظر awaitLoaded.
     */
    suspend fun load(file: File, repo: LibraryRepository, opener: (File) -> PageSource = ::PdfFileSource) {
        var opened: PdfDoc? = null
        try {
            coroutineScope {
                val reading = async(Dispatchers.IO) { if (file.exists()) repo.loadDocData(id) else throw FileNotFoundException() }
                val richReading = async(Dispatchers.IO) { repo.richStore(id) }
                val at = openingPage()
                val names = async(Dispatchers.IO) { repo.ocrPages(id).toSet() }
                launch {
                    val picture = withContext(Dispatchers.IO) { LastPage.load(id, file, at) }
                    if (!disposed && status is SessionStatus.Loading && !isMap) openingPicture = picture
                }
                val doc = withContext(Dispatchers.IO) {
                    if (!file.exists()) throw FileNotFoundException()
                    PdfDoc.open(id, file, repo.partsDir(id), repo.loadPages(id), at, repo.loadSizes(id, file), opener).also { opened = it }
                }
                if (!disposed) previewDoc = doc
                val data = reading.await()
                val store = richReading.await()
                savedText = names.await()
                if (disposed) {
                    previewDoc = null
                    doc.close()
                    return@coroutineScope
                }
                ready(doc, data, store, file, repo)
            }
        } catch (e: CancellationException) {
            previewDoc = null
            opened?.close()
            throw e
        } catch (t: Throwable) {
            previewDoc = null
            opened?.close()
            status = SessionStatus.Failed(
                when (t) {
                    is FileNotFoundException -> L("الملف غير موجود، ربما حُذف أو نُقل.", "File not found; it may have been deleted or moved.")
                    is SecurityException -> L("الملف محمي بكلمة مرور ولا يمكن فتحه.", "The file is password-protected and cannot be opened.")
                    else -> L("تعذر فتح الملف، قد يكون تالفًا.", "Could not open the file; it may be damaged.")
                }
            )
        }
    }

    private fun ready(doc: PdfDoc, data: DocData, store: RichStore, file: File, repo: LibraryRepository) {
        pdf = doc
        val partsDir = repo.partsDir(id)
        textLayer = PdfTextLayer { src ->
            when {
                src == "main" -> file
                src.startsWith("part:") -> File(partsDir, src.removePrefix("part:"))
                else -> null
            }
        }
        annotations = data.ink
        notes = data.notes
        tapes = data.tapes
        images = data.images
        marks = data.marks
        texts = data.texts
        summaryEdits = data.edits
        customCards = data.cards
        starred = data.starred
        bookmarks = data.bookmarks
        rich = store
        probeSizesLater(doc, file, repo)
        status = SessionStatus.Ready
        previewDoc = null
    }

    // ---------- ما يُحمَّل بعد ظهور الصفحة ----------

    private var ocrLoad: Job? = null
    private var sizesJob: Job? = null
    private var outlineJob: Job? = null

    /** فهرس الملف يُقرأ الآن. */
    var outlineLoading by mutableStateOf(false)
        private set
    private var outlineRead = false

    /** يقرأ فهرس الملف مرة واحدة، حين يُفتح درج الصفحات: قراءته تمر على الملف كله. null = جاهز. */
    fun loadOutline(): Job? {
        if (outlineRead || disposed) return null
        outlineJob?.takeIf { it.isActive }?.let { return it }
        val layer = textLayer ?: return null
        outlineLoading = true
        return AppController.scope.launch {
            try {
                val items = withContext(Dispatchers.IO) { layer.outline("main") }
                if (!disposed) {
                    outline = items
                    outlineRead = true
                }
            } finally {
                outlineLoading = false
            }
        }.also { outlineJob = it }
    }

    /** الصفحات التي لها نص محفوظ على الجهاز ولم يُحمَّل كله بعد. */
    private var savedText: Set<Int> = emptySet()
    /** كل النص المحفوظ في الذاكرة. */
    private var textLoaded = false

    /** تغييرات ترتيب الصفحات التي حدثت قبل اكتمال تحميل النص: رقم الصفحة القديم ← أرقامها الجديدة. */
    private val ocrMoves = ArrayList<(Int) -> List<Int>>()

    /** ينتظر اكتمال النص المقروء ومقاسات كل الصفحات (للتصدير مثلًا). */
    suspend fun awaitLoaded() {
        ocrLoad?.join()
        sizesJob?.join()
    }

    /** يحمّل النص المحفوظ لصفحة واحدة. */
    private suspend fun loadText(page: Int) {
        ocrLoad?.join()
        if (textLoaded || page in ocr || page !in savedText) return
        val got = withContext(Dispatchers.IO) { AppController.repo.loadOcrPage(id, page) }
        // تغيّرت أرقام الصفحات أو بدأ تحميل الكل أثناء ذلك
        if (ocrLoad != null || textLoaded) ocrLoad?.join()
        else if (got != null) { if (page !in ocr) ocr[page] = got }
        else savedText = savedText - page
    }

    /** توقف المستخدم على هذه الصفحات: نصها المحفوظ جاهز للتحديد والتمييز، وغير المقروء منها يُقرأ قبل غيره. */
    suspend fun warmText(pages: Iterable<Int>) {
        for (p in pages) loadText(p)
        BackgroundReader.wake()
    }

    /** يحمّل النص المحفوظ لكل الصفحات (للبحث، أو لتغيير ترتيبها)، الأقرب إلى الصفحة المفتوحة أولًا. null = محمَّل. */
    private fun loadAllText(): Job? {
        ocrLoad?.let { return it }
        if (textLoaded) return null
        val repo = AppController.repo
        val from = openingPage()
        ocrMoves.clear()
        ocrLoad = AppController.scope.launch {
            val order = withContext(Dispatchers.IO) { repo.ocrPages(id) }.sortedBy { abs(it - from) }
            var i = 0
            while (i < order.size) {
                val part = order.subList(i, minOf(order.size, i + if (i == 0) 6 else 60))
                val got = withContext(Dispatchers.IO) { part.mapNotNull { p -> repo.loadOcrPage(id, p)?.let { p to it } } }
                val new = ArrayList<Int>()
                for ((p, o) in got) {
                    for (n in ocrMoves.fold(listOf(p)) { l, move -> l.flatMap(move) }) if (n !in ocr) {
                        ocr[n] = o
                        new.add(n)
                    }
                }
                if (!disposed) addHits(new)
                i += part.size
            }
            ocrMoves.clear()
            ocrLoad = null
            textLoaded = true
            savedText = emptySet()
            if (!disposed) {
                checkSearching()
                BackgroundReader.wake()
            }
        }.takeIf { it.isActive }
        return ocrLoad
    }

    // ---------- ما بقي دون قراءة ----------

    /** صفحات تعذرت قراءتها: لا تُعاد المحاولة بلا نهاية. */
    private val unreadable = HashSet<PageRef>()
    /** قراءات تأكدت حداثتها (مقارنة بالمرجع)، فلا تُحسب بصمة الكتابة في كل مرة. */
    private val known = HashMap<Int, Triple<OcrPage, List<Ink>?, Int>>()
    private var readAll = false
    /** قراءات جارية الآن. */
    private var reading = 0

    private fun needsReading(p: Int): Boolean {
        val o = ocr[p]
        if (o == null) return p !in savedText && pdf?.pages?.getOrNull(p) !in unreadable
        val ink = annotations[p]
        known[p]?.let { if (it.first === o && it.second === ink && it.third == PenPrefs.hwLang) return false }
        if (!isFresh(o, ink ?: emptyList())) return pdf?.pages?.getOrNull(p) !in unreadable
        known[p] = Triple(o, ink, PenPrefs.hwLang)
        return false
    }

    private fun readable(): Int = if (disposed || isMap || ocrLoad != null || status !is SessionStatus.Ready) 0 else pdf?.count ?: 0

    /** الصفحة المفتوحة، ثم جارتاها. */
    internal fun nearUnread(): Int? {
        val n = readable()
        val cur = listState.firstVisibleItemIndex
        return listOf(cur, cur + 1, cur - 1).firstOrNull { it in 0 until n && needsReading(it) }
    }

    /** أول صفحة غير مقروءة من الصفحة المفتوحة إلى الأمام، ثم من البداية. */
    internal fun nextUnread(): Int? {
        val n = readable()
        val cur = listState.firstVisibleItemIndex.coerceAtLeast(0)
        return (0 until n).asSequence().map { (cur + it) % n }.firstOrNull { needsReading(it) }
    }

    /** المستخدم ينتظر كل الصفحات: بحث، أو «قراءة الكل». */
    internal fun wantsAll(): Boolean = searching || readAll

    internal fun cannotRead(ref: PageRef) { unreadable.add(ref) }

    /** ينتهي البحث حين لا تبقى صفحة لم تُقرأ. */
    internal fun checkSearching() {
        if ((searching || readAll) && ocrLoad == null && scanJob?.isActive != true && nextUnread() == null) {
            searching = false
            readAll = false
        }
    }

    /** «قراءة الكل»: يعيد كذلك المحاولة مع ما تعذر. */
    fun readEverything() {
        unreadable.clear()
        loadAllText()
        readAll = true
        if (searchOpen && searchQuery.isNotBlank() && !searchWaiting) searching = true
        BackgroundReader.wake()
    }

    /** يقرأ مقاسات الصفحات التي لم تُعرف، الأقرب إلى ما يراه المستخدم أولًا، ويحفظها للفتح القادم. */
    private fun probeSizesLater(doc: PdfDoc, file: File, repo: LibraryRepository) {
        sizesJob = null
        if (doc.pages.none { doc.needsProbe(it) } && repo.hasSizes(id)) return
        sizesJob = AppController.scope.launch {
            try {
                while (isActive && !disposed) {
                    val here = listState.firstVisibleItemIndex
                    val left = doc.pages.withIndex().filter { doc.needsProbe(it.value) }
                    if (left.isEmpty()) break
                    val part = left.sortedBy { abs(it.index - here) }.take(40)
                    withContext(Dispatchers.IO) { part.forEach { if (!disposed) doc.probe(it.value) } }
                    if (!disposed) doc.applyKnownRatios()
                }
                // عُدّلت الصفحات قبل اكتمال المقاسات: تُحفظ القائمة بمقاساتها الحقيقية
                if (!disposed && pagesEdited) repo.savePages(id, doc.pages) { doc.needsProbe(it) }
            } finally {
                val known = doc.knownRatios()
                withContext(NonCancellable) { repo.saveSizes(id, file, known) }
            }
        }
    }

    /** أُضيفت صفحات أو رُتبت أثناء قراءة المقاسات. */
    private var pagesEdited = false

    // ---------- التحرير والتراجع ----------

    private fun snap() = EditSnapshot(annotations, images, marks, texts, summaryEdits, notes, tapes)

    private fun restore(s: EditSnapshot) {
        annotations = s.ink
        images = s.images
        marks = s.marks
        texts = s.texts
        summaryEdits = s.edits
        notes = s.notes
        tapes = s.tapes
        selectedNoteId = null
        selectedImageId = null
        selectedTextId = null
        lassoSel = null
    }

    fun beginEdit() {
        snapshot = snap()
    }

    // ---------- التحديد الحر (لاسو) ----------

    private var lassoState by mutableStateOf<LassoSel?>(null)
    var lassoSel: LassoSel?
        get() = lassoState
        set(v) {
            lassoState = v
            lassoArea = null
        }

    /** المساحة المحددة كما رُسمت (لقصها صورة)؛ وحدها إن لم يكن فيها إلا محتوى الصفحة المطبوع. */
    var lassoArea by mutableStateOf<LassoArea?>(null)

    /** نافذة الكتابة المكبّرة (null = مغلقة). */
    var zoomBox by mutableStateOf<ZoomBox?>(null)

    /** يحدد الخطوط التي يقع معظمها داخل المضلع (إحداثيات الصفحة). */
    fun lassoSelect(page: Int, poly: List<Pt>, free: Boolean = true) {
        barHidden = false
        val list = annotations[page] ?: emptyList()
        if (poly.size < 3) {
            lassoSel = null
            return
        }
        fun inside(x: Float, y: Float): Boolean {
            var c = false
            var j = poly.size - 1
            for (i in poly.indices) {
                val a = poly[i]
                val b = poly[j]
                if ((a.y > y) != (b.y > y) && x < (b.x - a.x) * (y - a.y) / (b.y - a.y) + a.x) c = !c
                j = i
            }
            return c
        }
        val picked = list.filter { s ->
            PenPrefs.lassoable(s) && s.pts.isNotEmpty() && s.pts.count { inside(it.x, it.y) } >= s.pts.size * 0.6f
        }
        // الصور ومربعات النص والملاحظات اللاصقة: يكفي أن يقع مركزها داخل التحديد
        val imgs = if (!PenPrefs.lassoImages) emptyList() else (images[page] ?: emptyList()).filter { im ->
            inside(im.x + im.w / 2f, im.y + im.w / im.aspect / 2f)
        }.map { it.id }
        val txts = (texts[page] ?: emptyList()).filter { tb ->
            (if (tb.sticky) PenPrefs.lassoStickies else PenPrefs.lassoTexts) && inside(tb.x + tb.w / 2f, tb.y + textHeightOf(tb) / 2f)
        }.map { it.id }
        val sel = LassoSel(page, picked, imgs, txts)
        lassoSel = if (sel.isEmpty()) null else sel
        val area = LassoArea(page, poly, free)
        if (area.usable()) lassoArea = area
        else if (sel.isEmpty()) AppController.say(MsgKind.ERROR, L("لم تحدد أي شيء", "Nothing selected"))
    }

    /**
     * تحريك/تكبير التحديد أثناء السحب: يُعرض فقط (طبقة فوق الصفحة)، والخطوط تُعدَّل مرة واحدة عند الرفع.
     * x' = px + (x - px)·k + dx، أو تدوير بزاوية rot (راديان) حول (px, py).
     */
    class LassoPreview(
        val dx: Float, val dy: Float, val k: Float, val px: Float, val py: Float,
        val rot: Float = 0f,
        /** أثناء التدوير: الإطار كما كان قبله (يُرسم مائلًا). */
        val frame: FloatArray? = null
    ) {
        private val c = kotlin.math.cos(rot)
        private val s = kotlin.math.sin(rot)
        fun turn(x: Float, y: Float, p: Float) = Pt(px + (x - px) * c - (y - py) * s, py + (x - px) * s + (y - py) * c, p)
        fun x(v: Float) = px + (v - px) * k + dx
        fun y(v: Float) = py + (v - py) * k + dy
    }
    var lassoPreview by mutableStateOf<LassoPreview?>(null)

    /** حدود خطوط التحديد محفوظة لكل تحديد (لا تُحسب من آلاف النقاط في كل إطار أثناء السحب). */
    private var strokeBoxOf: LassoSel? = null
    private var strokeBox: FloatArray? = null

    /** المستطيل المحيط بالتحديد (l, t, r, b) بإحداثيات الصفحة. */
    fun lassoBounds(): FloatArray? {
        val sel = lassoSel ?: return null
        lassoPreview?.frame?.let { return it }
        if (strokeBoxOf !== sel) {
            var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
            for (s in sel.strokes) for (p in s.pts) {
                if (p.x < l) l = p.x; if (p.x > r) r = p.x
                if (p.y < t) t = p.y; if (p.y > b) b = p.y
            }
            strokeBox = floatArrayOf(l, t, r, b)
            strokeBoxOf = sel
        }
        val sb = strokeBox!!
        var l = sb[0]; var t = sb[1]; var r = sb[2]; var b = sb[3]
        // أثناء السحب: حدود الخطوط بعد التحريك المعروض
        val pv = lassoPreview
        if (pv != null && l <= r) {
            l = pv.x(l); r = pv.x(r); t = pv.y(t); b = pv.y(b)
        }
        fun box(x0: Float, y0: Float, x1: Float, y1: Float) {
            if (x0 < l) l = x0; if (x1 > r) r = x1
            if (y0 < t) t = y0; if (y1 > b) b = y1
        }
        (images[sel.page] ?: emptyList()).filter { it.id in sel.imageIds }.forEach { val r = it.bounds(); box(r.left, r.top, r.right, r.bottom) }
        (texts[sel.page] ?: emptyList()).filter { it.id in sel.textIds }.forEach { box(it.x, it.y, it.x + it.w, it.y + textHeightOf(it)) }
        if (l > r) return null
        val pad = 0.008f
        return floatArrayOf(l - pad, t - pad, r + pad, b + pad)
    }

    /** يستبدل الخطوط المحددة بنسخ معدّلة (دون تسجيل في التراجع؛ يُلف بـ beginEdit/endEdit). */
    private fun lassoReplace(transform: (Ink) -> Ink?) {
        val sel = lassoSel ?: return
        val list = annotations[sel.page] ?: return
        val picked = sel.strokes
        val next = ArrayList<Ink>(list.size)
        val newSel = ArrayList<Ink>()
        for (s in list) {
            if (picked.any { it === s }) {
                val t = transform(s)
                if (t != null) {
                    next.add(t)
                    newSel.add(t)
                }
            } else next.add(s)
        }
        annotations = annotations + (sel.page to next)
        val ns = LassoSel(sel.page, newSel, sel.imageIds, sel.textIds)
        lassoSel = if (ns.isEmpty()) null else ns
    }

    /** ارتفاع تقريبي لمربع نص (نسبة لعرض الصفحة). */
    fun textHeightOf(tb: TextBox): Float =
        if (tb.sticky) 0.045f else (tb.size * 1.45f * tb.text.lines().size.coerceAtLeast(1)).coerceAtLeast(0.02f)

    /** تحريك بمقدار (dx, dy) وتكبير بنسبة k حول النقطة (px, py). */
    fun lassoTransform(dx: Float, dy: Float, k: Float = 1f, px: Float = 0f, py: Float = 0f) {
        lassoMoveObjects(dx, dy, k, px, py)
        lassoReplace { s ->
            s.copy(
                pts = s.pts.map { p -> Pt(px + (p.x - px) * k + dx, py + (p.y - py) * k + dy, p.p) },
                width = s.width * k
            )
        }
    }

    /** ينهي السحب: يطبّق التحريك المعروض على الخطوط مرة واحدة، ويعيد الخطوط بعد التعديل. */
    fun lassoCommitPreview(): List<Ink> {
        val pv = lassoPreview ?: return emptyList()
        lassoPreview = null
        if (pv.dx == 0f && pv.dy == 0f && pv.k == 1f && pv.rot == 0f) return emptyList()
        lassoReplace { s ->
            // الحرف المائل: خط سطره لم يعد نسبةً من ارتفاعه
            if (pv.rot != 0f) s.copy(pts = s.pts.map { p -> pv.turn(p.x, p.y, p.p) }, lineF = -1f, emF = 0f) else
            s.copy(pts = s.pts.map { p -> Pt(pv.x(p.x), pv.y(p.y), p.p) }, width = s.width * pv.k)
        }
        return lassoSel?.strokes ?: emptyList()
    }

    /** يحرّك صور ومربعات نص التحديد فقط (عناصر خفيفة تتحرك مباشرة أثناء السحب). */
    fun lassoMoveObjects(dx: Float, dy: Float, k: Float = 1f, px: Float = 0f, py: Float = 0f) {
        val sel = lassoSel ?: return
        lassoArea = null
        if (sel.imageIds.isNotEmpty()) {
            val list = images[sel.page] ?: emptyList()
            images = images + (sel.page to list.map { im ->
                if (im.id in sel.imageIds) im.copy(x = px + (im.x - px) * k + dx, y = py + (im.y - py) * k + dy, w = im.w * k) else im
            })
        }
        if (sel.textIds.isNotEmpty()) {
            val list = texts[sel.page] ?: emptyList()
            texts = texts + (sel.page to list.map { tb ->
                if (tb.id in sel.textIds) tb.copy(
                    x = px + (tb.x - px) * k + dx, y = py + (tb.y - py) * k + dy,
                    w = tb.w * k, size = if (tb.sticky) tb.size else tb.size * k
                ) else tb
            })
        }
    }

    /** أثناء التدوير: الصور ومربعات النص تدور أماكنها حول المركز وتبقى قائمة. */
    fun lassoTurnObjects(rot: Float, px: Float, py: Float) {
        val sel = lassoSel ?: return
        lassoArea = null
        val t = LassoPreview(0f, 0f, 1f, px, py, rot)
        if (sel.imageIds.isNotEmpty()) images = images + (sel.page to (images[sel.page] ?: emptyList()).map { im ->
            if (im.id !in sel.imageIds) im else {
                val hw = im.w / 2f; val hh = im.w / im.aspect / 2f
                val c = t.turn(im.x + hw, im.y + hh, 0f)
                im.copy(x = c.x - hw, y = c.y - hh)
            }
        })
        if (sel.textIds.isNotEmpty()) texts = texts + (sel.page to (texts[sel.page] ?: emptyList()).map { tb ->
            if (tb.id !in sel.textIds) tb else {
                val hw = tb.w / 2f; val hh = textHeightOf(tb) / 2f
                val c = t.turn(tb.x + hw, tb.y + hh, 0f)
                tb.copy(x = c.x - hw, y = c.y - hh)
            }
        })
    }

    fun lassoRecolor(color: Color) {
        val sel = lassoSel ?: return
        val area = lassoArea
        beginEdit()
        if (sel.textIds.isNotEmpty()) {
            texts = texts + (sel.page to (texts[sel.page] ?: emptyList()).map { if (it.id in sel.textIds && !it.sticky) it.copy(color = color) else it })
        }
        lassoReplace { it.copy(color = color) }
        endEdit()
        lassoArea = area // اللون لا يغيّر الشكل المحدد
    }

    fun lassoDelete() {
        val sel = lassoSel ?: return
        beginEdit()
        if (sel.imageIds.isNotEmpty()) images = images + (sel.page to (images[sel.page] ?: emptyList()).filter { it.id !in sel.imageIds })
        if (sel.textIds.isNotEmpty()) texts = texts + (sel.page to (texts[sel.page] ?: emptyList()).filter { it.id !in sel.textIds })
        lassoSel = LassoSel(sel.page, sel.strokes)
        lassoReplace { null }
        lassoSel = null
        endEdit()
    }

    /** ينسخ التحديد إلى الحافظة ليلصق في صفحة أخرى. */
    fun lassoCopy() {
        val sel = lassoSel ?: return
        PageClipboard.clip = PageClip(
            id, sel.strokes,
            (images[sel.page] ?: emptyList()).filter { it.id in sel.imageIds },
            (texts[sel.page] ?: emptyList()).filter { it.id in sel.textIds }
        )
        AppController.say(MsgKind.DONE, L("تم النسخ — افتح أي صفحة واضغط «لصق»", "Copied — open any page and tap Paste"))
    }

    /** مكان الضغط المطوّل على الصفحة (لفقاعة «لصق» فوقه)؛ null = لا فقاعة. */
    var pasteAt by mutableStateOf<Pair<Int, Offset>?>(null)

    /** هل النقطة (بوحدات عرض الصفحة) على العنصر المحدد الآن في هذه الصفحة. */
    fun hitsSelected(page: Int, x: Float, y: Float): Boolean {
        fun inR(l: Float, t: Float, r: Float, b: Float) = x >= l - 0.01f && x <= r + 0.01f && y >= t - 0.01f && y <= b + 0.01f
        lassoSel?.takeIf { it.page == page }?.let { lassoRect()?.let { r -> if (inR(r.left, r.top, r.right, r.bottom)) return true } }
        selectedImageId?.let { id -> images[page]?.firstOrNull { it.id == id }?.let { if (it.holds(x, y, 0.01f)) return true } }
        selectedTextId?.let { id -> texts[page]?.firstOrNull { it.id == id }?.let { if (inR(it.x, it.y, it.x + it.w, it.y + textHeightOf(it))) return true } }
        selectedNoteId?.let { id -> notes[page]?.firstOrNull { it.id == id }?.let { if (inR(it.x, it.y, it.x + it.w, it.y + it.h)) return true } }
        return false
    }

    /** ينسخ عنصرًا واحدًا (مربع نص، صورة، ملاحظة) ليلصق بضغطة مطوّلة في أي ورقة. */
    fun copyItem(image: ImageItem? = null, text: TextBox? = null, note: StickyNote? = null) {
        PageClipboard.clip = PageClip(id, emptyList(), listOfNotNull(image), listOfNotNull(text), listOfNotNull(note))
        AppController.say(MsgKind.DONE, L("تم النسخ — اضغط مطوّلًا في أي مكان للّصق", "Copied — long-press anywhere to paste"))
    }

    /** يلصق محتوى الحافظة: وسطه عند at (أو وسط الجزء الظاهر من الصفحة)، ويصبح هو المحدد لتحريكه. */
    fun pasteClip(page: Int = currentPage(), at: Offset? = null) {
        val clip = PageClipboard.clip ?: return
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        fun add(x: Float, y: Float) { minX = minOf(minX, x); minY = minOf(minY, y); maxX = maxOf(maxX, x); maxY = maxOf(maxY, y) }
        clip.strokes.forEach { s -> s.pts.forEach { add(it.x, it.y) } }
        clip.images.forEach { val r = it.bounds(); add(r.left, r.top); add(r.right, r.bottom) }
        clip.texts.forEach { add(it.x, it.y); add(it.x + it.w, it.y + textHeightOf(it)) }
        clip.notes.forEach { add(it.x, it.y); add(it.x + it.w, it.y + it.h) }
        if (minX > maxX) return
        val c = at ?: visibleCenter(page)
        val dx = c.x - (minX + maxX) / 2f
        val dy = c.y - (minY + maxY) / 2f
        beginEdit()
        val strokes = clip.strokes.map { s -> s.copy(pts = s.pts.map { Pt(it.x + dx, it.y + dy, it.p) }) }
        if (strokes.isNotEmpty()) annotations = annotations + (page to ((annotations[page] ?: emptyList()) + strokes))
        val imgs = clip.images.map { im ->
            if (clip.docId != id) runCatching {
                val src = AppController.repo.imageFile(clip.docId, im.file)
                val dst = AppController.repo.imageFile(id, im.file)
                if (src.exists() && !dst.exists()) { dst.parentFile?.mkdirs(); src.copyTo(dst) }
            }
            im.copy(id = UUID.randomUUID().toString(), page = page, x = im.x + dx, y = im.y + dy)
        }
        if (imgs.isNotEmpty()) images = images + (page to ((images[page] ?: emptyList()) + imgs))
        val txts = clip.texts.map { it.copy(id = UUID.randomUUID().toString(), page = page, x = it.x + dx, y = it.y + dy) }
        if (txts.isNotEmpty()) texts = texts + (page to ((texts[page] ?: emptyList()) + txts))
        val nts = clip.notes.map { it.copy(id = UUID.randomUUID().toString(), page = page, x = it.x + dx, y = it.y + dy) }
        if (nts.isNotEmpty()) notes = notes + (page to ((notes[page] ?: emptyList()) + nts))
        lassoSel = if (strokes.isEmpty() && imgs.isEmpty() && txts.isEmpty()) null else LassoSel(page, strokes, imgs.map { it.id }, txts.map { it.id })
        if (nts.size == 1 && lassoSel == null) selectedNoteId = nts[0].id
        endEdit()
    }

    /** نسخة مزاحة قليلًا من التحديد، وتصبح هي المحددة. */
    fun lassoDuplicate() {
        val sel = lassoSel ?: return
        beginEdit()
        val copies = sel.strokes.map { s -> s.copy(pts = s.pts.map { Pt(it.x + 0.03f, it.y + 0.03f, it.p) }) }
        annotations = annotations + (sel.page to ((annotations[sel.page] ?: emptyList()) + copies))
        val imgCopies = (images[sel.page] ?: emptyList()).filter { it.id in sel.imageIds }
            .map { it.copy(id = java.util.UUID.randomUUID().toString(), x = it.x + 0.03f, y = it.y + 0.03f) }
        if (imgCopies.isNotEmpty()) images = images + (sel.page to ((images[sel.page] ?: emptyList()) + imgCopies))
        val txtCopies = (texts[sel.page] ?: emptyList()).filter { it.id in sel.textIds }
            .map { it.copy(id = java.util.UUID.randomUUID().toString(), x = it.x + 0.03f, y = it.y + 0.03f) }
        if (txtCopies.isNotEmpty()) texts = texts + (sel.page to ((texts[sel.page] ?: emptyList()) + txtCopies))
        lassoSel = LassoSel(sel.page, copies, imgCopies.map { it.id }, txtCopies.map { it.id })
        endEdit()
    }

    fun addInk(page: Int, ink: Ink) {
        annotations = annotations + (page to ((annotations[page] ?: emptyList()) + ink))
    }

    /** يستبدل خطًا بآخر في مكانه (يُلف بـ beginEdit/endEdit). */
    fun replaceInk(page: Int, old: Ink, new: Ink) {
        val list = annotations[page] ?: return
        if (list.any { it === old }) annotations = annotations + (page to list.map { if (it === old) new else it })
    }

    /** يستبدل خطوطًا رُسمت معًا (خط السهم ورأساه) بأخرى في مكان أولها. */
    fun replaceInks(page: Int, old: List<Ink>, new: List<Ink>) {
        val list = annotations[page] ?: return
        val head = old.firstOrNull() ?: return
        if (list.none { it === head }) return
        annotations = annotations + (page to list.flatMap { s -> if (s === head) new else if (old.any { it === s }) emptyList() else listOf(s) })
    }

    /** يمسح ما احتكّت به الخربشة (RubErase)؛ [note]: داخل ملاحظة لاصقة، وخطوط الخربشة نُسخ بإحداثيات الصفحة. */
    internal fun rubOut(page: Int, rub: RubErase, note: String? = null, original: (Ink) -> Ink = { it }) {
        val gone = java.util.IdentityHashMap<Ink, List<Ink>>()
        val area = AppController.eraserMode == EraserMode.AREA
        rub.covered.forEach { gone[original(it)] = rub.remains(it, area) }
        if (note == null) annotations = annotations + (page to (annotations[page] ?: return).flatMap { gone[it] ?: listOf(it) })
        else updateNote(note) { n -> n.copy(ink = n.ink.flatMap { s -> gone[s]?.map { n.toLocal(it) } ?: listOf(s) }) }
    }

    fun eraseAt(page: Int, at: Offset, radius: Float) {
        val cur = annotations[page]
        if (cur != null) {
            val next = if (AppController.eraserMode == EraserMode.AREA) eraseStrokesArea(cur, at, radius, PenPrefs::erasable)
            else eraseStrokes(cur, at, radius, PenPrefs::erasable)
            if (next !== cur) annotations = annotations + (page to next)
        }
        eraseNotesAt(page, at, radius)
        eraseTapesAt(page, at, radius)
        // الممحاة تزيل من التمييز الملتقط الكلمات التي تمرّ عليها فقط، ويبقى باقي التمييز ونصه في الملخص
        val ms = marks[page] ?: return
        val words = markWords(page)
        var changed = false
        val next = ms.mapNotNull { m ->
            val touched = m.rects.any { r ->
                at.x >= r.l - radius && at.x <= r.r + radius && at.y >= r.t - radius && at.y <= r.b + radius
            }
            if (!touched) return@mapNotNull m
            if (words == null) {
                // بدون كلمات الصفحة: نزيل المقاطع التي لمستها الممحاة فقط
                val rest = m.rects.filterNot { r ->
                    at.x >= r.l - radius && at.x <= r.r + radius && at.y >= r.t - radius && at.y <= r.b + radius
                }
                changed = true
                return@mapNotNull if (rest.isEmpty()) null else m.copy(rects = rest)
            }
            val inside = TextLayout.wordsInside(words, m.rects)
            val erased = inside.filter { i ->
                val w = words[i]
                at.x >= w.l - radius && at.x <= w.r + radius && at.y >= w.t - radius && at.y <= w.b + radius
            }.toSet()
            if (erased.isEmpty()) return@mapNotNull m
            changed = true
            val remaining = inside.filter { it !in erased }
            if (remaining.isEmpty()) return@mapNotNull null
            val rects = TextLayout.rectsFor(words, remaining)
            m.copy(
                rects = rects,
                text = summaryText(page, words, remaining).trim(),
                source = summaryOf(page, words, remaining).second,
                strongRects = m.strongRects.filter { s -> TextLayout.overlap(listOf(s), rects) > 0f }
            )
        }
        if (changed) marks = marks + (page to next)
    }

    /** يثبّت العملية في سجل التراجع فقط إذا تغيّر شيء فعلًا، ثم يحفظ على القرص. */
    fun endEdit() {
        val s = snapshot ?: return
        snapshot = null
        if (s.ink === annotations && s.images === images && s.marks === marks && s.texts === texts &&
            s.edits === summaryEdits && s.notes === notes && s.tapes === tapes
        ) return
        undoStack.add(s)
        if (undoStack.size > 100) undoStack.removeAt(0)
        redoStack.clear()
        persist()
    }

    fun undo() {
        if (inlineEditId != null) finishInlineEdit()
        if (undoStack.isEmpty()) return
        redoStack.add(snap())
        restore(undoStack.removeAt(undoStack.lastIndex))
        persist()
    }

    fun redo() {
        if (inlineEditId != null) finishInlineEdit()
        if (redoStack.isEmpty()) return
        undoStack.add(snap())
        restore(redoStack.removeAt(redoStack.lastIndex))
        persist()
    }

    // ---------- الملاحظات اللاصقة ----------

    fun note(id: String?): StickyNote? =
        if (id == null) null else notes.values.firstNotNullOfOrNull { l -> l.firstOrNull { it.id == id } }

    fun addNote(n: StickyNote) {
        beginEdit()
        notes = notes + (n.page to ((notes[n.page] ?: emptyList()) + n))
        selectedNoteId = n.id
        endEdit()
    }

    /** يعدّل ملاحظة دون تسجيله في التراجع؛ يُلف بـ beginEdit/endEdit. */
    fun updateNote(id: String, transform: (StickyNote) -> StickyNote) {
        val page = notes.entries.firstOrNull { e -> e.value.any { it.id == id } }?.key ?: return
        notes = notes + (page to (notes[page] ?: emptyList()).map { if (it.id == id) transform(it) else it })
    }

    fun editNote(id: String, transform: (StickyNote) -> StickyNote) {
        beginEdit()
        updateNote(id, transform)
        endEdit()
    }

    fun deleteNote(id: String) {
        val page = notes.entries.firstOrNull { e -> e.value.any { it.id == id } }?.key ?: return
        beginEdit()
        notes = notes + (page to (notes[page] ?: emptyList()).filter { it.id != id })
        if (selectedNoteId == id) selectedNoteId = null
        endEdit()
    }

    fun duplicateNote(id: String) {
        val n = note(id) ?: return
        addNote(n.copy(id = UUID.randomUUID().toString(), x = n.x + 0.03f, y = n.y + 0.03f))
    }

    /** أعلى ملاحظة (غير مطوية) تحت النقطة على الصفحة. */
    fun noteAt(page: Int, x: Float, y: Float, includeCollapsed: Boolean = false): StickyNote? =
        (notes[page] ?: emptyList()).lastOrNull { n ->
            val w = if (n.collapsed) NOTE_COLLAPSED else n.w
            val h = if (n.collapsed) NOTE_COLLAPSED else n.h
            (includeCollapsed || !n.collapsed) && x >= n.x && x <= n.x + w && y >= n.y && y <= n.y + h
        }

    /** يضيف خطًا إلى ملاحظة (نقاط الصفحة تُحوَّل إلى إحداثيات الملاحظة). */
    private fun StickyNote.toLocal(i: Ink) = i.copy(pts = i.pts.map { Pt((it.x - x) / w, (it.y - y) / w, it.p) }, width = i.width / w)

    fun addNoteInk(id: String, ink: Ink) {
        updateNote(id) { n ->
            n.copy(ink = n.ink + n.toLocal(ink))
        }
    }

    /** الممحاة على الملاحظات: تمسح من خطوطها حسب نمط الممحاة. */
    fun eraseNotesAt(page: Int, at: Offset, radius: Float) {
        val list = notes[page] ?: return
        var changed = false
        val next = list.map { n ->
            if (n.collapsed || n.ink.isEmpty() || at.x < n.x - radius || at.x > n.x + n.w + radius || at.y < n.y - radius || at.y > n.y + n.h + radius) n
            else {
                val local = Offset((at.x - n.x) / n.w, (at.y - n.y) / n.w)
                val r = radius / n.w
                val ink = if (AppController.eraserMode == EraserMode.AREA) eraseStrokesArea(n.ink, local, r, PenPrefs::erasable)
                else eraseStrokes(n.ink, local, r, PenPrefs::erasable)
                if (ink !== n.ink) { changed = true; n.copy(ink = ink) } else n
            }
        }
        if (changed) notes = notes + (page to next)
    }

    // ---------- الصور ----------

    fun addImage(item: ImageItem) {
        beginEdit()
        images = images + (item.page to ((images[item.page] ?: emptyList()) + item))
        selectedImageId = item.id
        endEdit()
    }

    /** يعدّل صورة دون تسجيلها في التراجع؛ يجب لفّها بـ beginEdit/endEdit. */
    fun updateImage(imageId: String, transform: (ImageItem) -> ImageItem) {
        val page = images.entries.firstOrNull { e -> e.value.any { it.id == imageId } }?.key ?: return
        val list = images[page] ?: return
        images = images + (page to list.map { if (it.id == imageId) transform(it) else it })
    }

    /** الصور كما كانت عند beginEdit: العنصر يعود إلى مكانه، ولا خطوة تراجع بعدها. */
    fun revertImages() { snapshot?.let { images = it.images } }

    fun deleteSelectedImage() {
        val imageId = selectedImageId ?: return
        val page = images.entries.firstOrNull { e -> e.value.any { it.id == imageId } }?.key
        if (page == null) {
            selectedImageId = null
            return
        }
        beginEdit()
        images = images + (page to (images[page] ?: emptyList()).filter { it.id != imageId })
        selectedImageId = null
        endEdit()
    }

    // ---------- ترتيب الصفحات: حذف، نسخ، تحريك ----------

    /**
     * يعيد بناء المستند بترتيب جديد: order[i] = رقم الصفحة القديمة التي تصبح في الموضع i
     * (صفحة محذوفة لا تظهر، وصفحة منسوخة تظهر مرتين). الكتابة والصور والتمييز تنتقل مع صفحاتها.
     */
    fun rearrangePages(order: List<Int>) {
        val doc = pdf ?: return
        val old = doc.pages
        if (order.isEmpty() || order.any { it !in old.indices }) return
        stopOcr()
        // ملفات النص مرقّمة بترتيب الصفحات القديم: تُحمَّل كلها ثم تُكتب بالجديد
        loadAllText()
        doc.replacePages(order.map { old[it] })
        val seen = HashSet<Int>()
        val nAnn = HashMap<Int, List<Ink>>()
        val nImg = HashMap<Int, List<ImageItem>>()
        val nMarks = HashMap<Int, List<TextMark>>()
        val nTexts = HashMap<Int, List<TextBox>>()
        val nNotes = HashMap<Int, List<StickyNote>>()
        val nTapes = HashMap<Int, List<Tape>>()
        val nBm = HashSet<Int>()
        val nOcr = HashMap<Int, OcrPage>()
        order.forEachIndexed { ni, oi ->
            val first = seen.add(oi)
            fun newId(id: String) = if (first) id else UUID.randomUUID().toString()
            annotations[oi]?.let { nAnn[ni] = it }
            images[oi]?.let { l -> nImg[ni] = l.map { it.copy(page = ni, id = newId(it.id)) } }
            marks[oi]?.let { l -> nMarks[ni] = l.map { it.copy(page = ni, id = newId(it.id)) } }
            texts[oi]?.let { l -> nTexts[ni] = l.map { it.copy(page = ni, id = newId(it.id)) } }
            notes[oi]?.let { l -> nNotes[ni] = l.map { it.copy(page = ni, id = newId(it.id)) } }
            tapes[oi]?.let { l -> nTapes[ni] = l.map { it.copy(page = ni, id = newId(it.id)) } }
            if (oi in bookmarks) nBm.add(ni)
            ocr[oi]?.let { nOcr[ni] = it }
        }
        // صور الملخص من صفحة محذوفة تبقى في الملخص بعد آخر صفحة باقية قبلها
        for (oi in marks.keys.filter { it !in seen }.sorted()) {
            val kept = marks[oi].orEmpty().filter { it.image != null }
            if (kept.isEmpty()) continue
            val ni = (oi - 1 downTo 0).firstOrNull { it in seen }?.let { order.lastIndexOf(it) } ?: 0
            nMarks[ni] = nMarks[ni].orEmpty() + kept.map { m ->
                val g = m.image!!
                m.copy(page = ni, image = if (g.gone) g else g.copy(box = g.box.copy(t = MarkImage.GONE + oi + g.box.t / 100f)))
            }
        }
        val places = order.indices.groupBy { order[it] }
        if (ocrLoad != null) ocrMoves.add { places[it].orEmpty() }
        annotations = nAnn
        images = nImg
        marks = nMarks
        texts = nTexts
        notes = nNotes
        tapes = nTapes
        bookmarks = nBm
        ocr.clear()
        ocr.putAll(nOcr)
        richKeys.clear()
        afterPagesChanged()
    }

    // ---------- إدراج صفحات ----------

    /**
     * يُدرج صفحات بعد الصفحة رقم after (من 0؛ -1 = في البداية).
     * تُزاح كتابات المستخدم والصور ونتائج القراءة الضوئية لتبقى مع صفحاتها،
     * ويُمسح سجل التراجع لأن أرقام الصفحات تغيّرت.
     */
    fun insertPages(after: Int, refs: List<PageRef>) {
        val doc = pdf ?: return
        val n = refs.size
        if (n == 0) return
        stopOcr()
        loadAllText()
        val old = doc.pages
        val at = (after + 1).coerceIn(0, old.size)
        doc.replacePages(old.subList(0, at) + refs + old.subList(at, old.size))

        fun shift(k: Int): Int = if (k >= at) k + n else k
        annotations = annotations.mapKeys { shift(it.key) }
        val movedImages = HashMap<Int, List<ImageItem>>()
        images.forEach { (k, list) ->
            val nk = shift(k)
            movedImages[nk] = list.map { it.copy(page = nk) }
        }
        images = movedImages
        val movedMarks = HashMap<Int, List<TextMark>>()
        marks.forEach { (k, list) ->
            val nk = shift(k)
            movedMarks[nk] = list.map { it.copy(page = nk) }
        }
        marks = movedMarks
        val movedTexts = HashMap<Int, List<TextBox>>()
        texts.forEach { (k, list) ->
            val nk = shift(k)
            movedTexts[nk] = list.map { it.copy(page = nk) }
        }
        texts = movedTexts
        notes = notes.entries.associate { (k, l) -> shift(k) to l.map { it.copy(page = shift(k)) } }
        tapes = tapes.entries.associate { (k, l) -> shift(k) to l.map { it.copy(page = shift(k)) } }
        bookmarks = bookmarks.map { shift(it) }.toSet()
        if (ocrLoad != null) ocrMoves.add { listOf(shift(it)) }
        val shiftedOcr = HashMap<Int, OcrPage>()
        ocr.forEach { (k, v) -> shiftedOcr[shift(k)] = v }
        ocr.clear()
        ocr.putAll(shiftedOcr)
        richKeys.clear()
        afterPagesChanged()
    }

    /** يغيّر مصدر صفحة (مثل قالب صفحة فارغة)، وتبقى كتابتها كما هي. */
    fun setPageSrc(page: Int, src: String) {
        val doc = pdf ?: return
        val old = doc.pages
        if (page !in old.indices) return
        loadAllText()
        doc.replacePages(old.mapIndexed { i, r -> if (i == page) r.copy(src = src) else r })
        afterPagesChanged()
    }

    /** يمسح عناصر من صفحة: الكتابة اليدوية، التظليل، النصوص والملاحظات، الصور. يمكن التراجع عنه. */
    fun clearPageItems(page: Int, ink: Boolean, highlights: Boolean, texts: Boolean, pics: Boolean) {
        beginEdit()
        if (ink) {
            annotations = annotations - page
            tapes = tapes - page
        }
        if (highlights) marks = marks - page
        if (texts) {
            this.texts = this.texts - page
            notes = notes - page
        }
        if (pics) images = images - page
        endEdit()
    }

    /** بعد تغيّر أرقام الصفحات: مسح التراجع والتحديد، والحفظ، وإعادة تشغيل القراءة. */
    private fun afterPagesChanged() {
        val doc = pdf ?: return
        lassoSel = null
        zoomBox = null
        inlineEditId = null
        undoStack.clear()
        redoStack.clear()
        snapshot = null
        selection = null
        selectedImageId = null
        selectedTextId = null
        selectedNoteId = null
        clearHits()
        if (searchOpen && searchQuery.isNotBlank() && !searchWaiting) runSearch(searchQuery, navigate = false)

        val pagesSnap = doc.pages
        val data = DocData(annotations, images, marks, texts, summaryEdits, customCards, starred, bookmarks, notes, tapes)
        val loading = ocrLoad
        val ocrNow = ocr.toMap()
        pagesEdited = true
        baseWords.clear()
        AppController.onPagesChanged(id, pagesSnap.size)
        AppController.scope.launch {
            AppController.repo.savePages(id, pagesSnap) { doc.needsProbe(it) }
            AppController.repo.saveDocData(id, data)
            // إعادة الكتابة تحذف الملفات القديمة: لا تبدأ قبل أن يُحمَّل كل ما فيها
            loading?.join()
            val ocrSnap = if (loading == null) ocrNow else ocr.toMap()
            withContext(Dispatchers.IO) { AppController.repo.rewriteOcr(id, ocrSnap) }
            if (!disposed) BackgroundReader.wake()
        }
    }

    // ---------- القراءة الضوئية ----------

    /** إصدار قراءة الصفحة: يتغيّر مع كتابة المستخدم ولغة خط اليد ومصدر القراءة. */
    private fun ocrVersion(strokes: List<Ink>): Int = (OcrEngine.versionOf(strokes) * 31 + 7) * 4 + PenPrefs.hwLang

    /** إصدار القراءة الاحتياطية (خط اليد داخل الصورة) حين لا تكون حزمة اللغة جاهزة. */
    private fun fallbackVersion(ver: Int): Int = ver xor 0x20000000

    /** القراءة المحفوظة للصفحة ما زالت صالحة لكتابتها الحالية. */
    private fun isFresh(existing: OcrPage, strokes: List<Ink>): Boolean {
        val ver = ocrVersion(strokes)
        return existing.version == ver ||
            (existing.version == fallbackVersion(ver) && !HandwritingReader.isReady(PenPrefs.hwLang))
    }

    /** قراءة الصورة دون خط اليد (للصفحات الممسوحة)؛ لا تتغيّر بالكتابة فتُحفظ مؤقتًا. */
    private val baseWords = java.util.concurrent.ConcurrentHashMap<Int, List<OcrWord>>()

    /**
     * يقرأ صفحة واحدة (إن لم تكن مقروءة أو تغيّرت كتابة المستخدم عليها).
     * [alive]: قراءة في الخلفية تتوقف حين يصبح false (null، ولا يُحفظ شيء). بدونه: المستخدم ينتظرها، فتسبق غيرها.
     */
    suspend fun ocrPage(page: Int, alive: (() -> Boolean)? = null): OcrPage? {
        ocr[page]?.let { if (isFresh(it, annotations[page] ?: emptyList())) return it }
        if (alive == null) BackgroundReader.urgent.incrementAndGet()
        reading++
        try {
            return readPage(page, alive)
        } finally {
            reading--
            if (alive == null) BackgroundReader.urgent.decrementAndGet()
        }
    }

    private suspend fun readPage(page: Int, alive: (() -> Boolean)?): OcrPage? {
        fun stopped() = alive != null && !alive()
        fun picture(doc: PdfDoc, ref: PageRef) = if (alive == null) doc.renderFresh(ref, 1800) else doc.renderForReading(ref, 1800, alive)
        // القراءة المحفوظة على الجهاز أولًا: لا تُقرأ الصفحة من جديد
        loadText(page)
        val doc = pdf ?: return null
        val strokes = annotations[page] ?: emptyList()
        val ver = ocrVersion(strokes)
        val existing = ocr[page]
        if (existing != null && isFresh(existing, strokes)) return existing
        // حزم لغة خط اليد تُنزَّل في الخلفية أول مرة، ثم تعمل دون إنترنت
        HandwritingReader.prefetch(PenPrefs.hwLang)
        val lang = PenPrefs.hwLang
        val startedAt = System.currentTimeMillis()
        val refRead = doc.pages.getOrNull(page)

        val found: OcrPage? = try {
            withContext(if (alive == null) Dispatchers.Default else BackgroundReader.lane) {
                val ref = refRead ?: return@withContext null
                // 1) النص الرقمي داخل الملف: دقيق ويدعم العربية
                val layerWords = try {
                    textLayer?.words(ref) ?: emptyList()
                } catch (t: Throwable) {
                    emptyList()
                }
                if (stopped()) return@withContext null
                fun withHand(base: List<OcrWord>, hand: List<OcrWord>): List<OcrWord> {
                    if (hand.isEmpty()) return base
                    // كلمات خط اليد تُضاف دائمًا، ولو كانت فوق نص الملف أو بين سطوره
                    val offset = (base.maxOfOrNull { it.line } ?: -1) + 1
                    return base + hand.map { it.copy(line = it.line + offset) }
                }
                // 2) خط اليد: يُقرأ من خطوط القلم نفسها بالعربية والإنجليزية (null = حزمة اللغة غير جاهزة)
                val hand: List<OcrWord>? = try {
                    HandwritingReader.read(strokes, lang, 0)?.let(HandwritingLayout::evenHeights)
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    null
                }
                if (hand != null) {
                    if (layerWords.size >= 3) return@withContext OcrPage(withHand(layerWords, hand), ver)
                    // صفحة ممسوحة: القراءة الضوئية للصورة وحدها، ثم كلمات خط اليد
                    // (صفحة فارغة من قوالبنا: لا شيء في صورتها)
                    val seen = if (ref.src.startsWith("blank:")) emptyList() else baseWords[page] ?: run {
                        val base = picture(doc, ref) ?: return@withContext null
                        try {
                            if (stopped()) return@withContext null
                            OcrEngine.recognize(base)
                        } finally {
                            base.recycle()
                        }
                    }.also { baseWords[page] = it }
                    return@withContext OcrPage(withHand(seen, hand), ver)
                }

                // 3) احتياطي: الطريقة القديمة (خط اليد داخل صورة الصفحة)
                val handwriting = strokes.any { it.tool != Tool.HIGHLIGHTER }
                if (handwriting) rereadWhenReady()
                if (layerWords.size >= 3 && !handwriting) return@withContext OcrPage(layerWords, ver)
                if (ref.src.startsWith("blank:") && !handwriting) return@withContext OcrPage(emptyList(), ver)
                val base = picture(doc, ref) ?: return@withContext null
                try {
                    if (stopped()) return@withContext null
                    val src = OcrEngine.compose(base, strokes)
                    try {
                        val seen = OcrEngine.recognize(src)
                        if (layerWords.size >= 3) {
                            // نص الملف + ما قرأته القراءة الضوئية من خط اليد فقط (الكلمات التي لا تقع على نص الملف)
                            val offset = (layerWords.maxOfOrNull { it.line } ?: 0) + 1
                            val extra = seen.filter { w ->
                                val cx = (w.l + w.r) / 2f
                                val cy = (w.t + w.b) / 2f
                                layerWords.none { o -> cx >= o.l && cx <= o.r && cy >= o.t && cy <= o.b }
                            }.map { it.copy(line = it.line + offset) }
                            OcrPage(layerWords + extra, fallbackVersion(ver))
                        } else {
                            OcrPage(seen, fallbackVersion(ver))
                        }
                    } finally {
                        if (src !== base) src.recycle()
                    }
                } finally {
                    base.recycle()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            null
        }

        // توقفت في منتصفها، أو تغيّر ترتيب الصفحات أثناءها: لا تُحفظ
        if (found == null && stopped() || refRead == null || !refRead.samePage(pdf?.pages?.getOrNull(page))) return null
        // الكتابة المحوّلة (تجميل الخط): كلماتها محفوظة مع حروفها، فتُضاف بأماكنها
        // (وتحل محل ما قرأته القراءة الضوئية في نفس المكان)
        val converted = ConvertedWords.read(strokes)
        val result = if (converted.isEmpty()) found else {
            val others = (found?.words ?: emptyList()).filter { w ->
                val cx = (w.l + w.r) / 2f
                val cy = (w.t + w.b) / 2f
                converted.none { c -> cx >= c.l && cx <= c.r && cy >= c.t && cy <= c.b }
            }
            val offset = (others.maxOfOrNull { it.line } ?: -1) + 1
            OcrPage(others + converted.map { it.copy(line = it.line + offset) }, found?.version ?: ver)
        }
        if (result != null) {
            ocr[page] = result
            addHits(listOf(page))
            withContext(Dispatchers.IO) { AppController.repo.saveOcrPage(id, page, result) }
        }
        return result
    }

    private var inkReadJob: Job? = null
    private var packJob: Job? = null

    /** الحزمة تُنزَّل: حين تجهز تُعاد قراءة ما كُتب بالقلم بها بدل القراءة الاحتياطية. */
    private fun rereadWhenReady() {
        if (packJob?.isActive == true) return
        packJob = AppController.scope.launch {
            if (HandwritingReader.awaitReady(PenPrefs.hwLang) && !disposed) scheduleInkRead()
        }
    }

    /**
     * بعد ثانية ونصف من التوقف عن الكتابة: تُقرأ الصفحة الحالية، وكل صفحة مقروءة تغيّرت كتابتها،
     * فيجد الهايلايتر والبحث ما كُتب للتو. القراءة وحدها لا تضيف شيئًا إلى الملخصات.
     */
    private fun scheduleInkRead() {
        if (disposed || pdf == null) return
        inkReadJob?.cancel()
        inkReadJob = AppController.scope.launch {
            delay(1500)
            while (isActive && System.currentTimeMillis() - AppController.lastInkAt < 1500L) delay(250)
            ocrLoad?.join()
            val cur = listState.firstVisibleItemIndex
            // وكل ما على الشاشة: كتابته قد تتغير ونصه المحفوظ لم يُحمَّل
            for (p in listState.layoutInfo.visibleItemsInfo.map { it.index }) loadText(p)
            val pages = (listOf(cur) + ocr.keys.sorted()).distinct()
            for (p in pages) {
                if (!isActive || disposed) break
                val e = ocr[p]
                if (e == null && p != cur) continue
                if (e == null || !isFresh(e, annotations[p] ?: emptyList())) ocrPage(p)
            }
            if (summaryOpen) startRich()
        }
    }

    // ---------- القراءة المحسّنة للملخصات ----------

    private var rich: RichStore? = null
    private var richJob: Job? = null
    private var richNow: Job? = null
    /** تقرأ الآن أو تنتظر دورها (لتتنحى عنها قراءة المستندات الأخرى). */
    @Volatile var richRunning = false
        private set

    /** بصمة كل صفحة محسوبة مرة لكل قراءة (OcrPage). */
    private val richKeys = HashMap<Int, Triple<PageRef, OcrPage, Long>>()
    private val richFailed = HashSet<Long>()

    /** بصمة الصفحة الحالية، أو null إن لم تُقرأ قراءة عادية حديثة. */
    private fun richKey(page: Int): Long? {
        val ref = pdf?.pages?.getOrNull(page) ?: return null
        val o = ocr[page] ?: return null
        if (!isFresh(o, annotations[page] ?: emptyList())) return null
        richKeys[page]?.let { if (it.first.samePage(ref) && it.second === o) return it.third }
        return RichStore.key(ref, o).also { richKeys[page] = Triple(ref, o, it) }
    }

    private fun richPage(page: Int): RichPage? = richKey(page)?.let { rich?.get(it) }

    /**
     * كلمات الصفحة لالتقاط التمييز: كلمات القراءة العادية بترتيبها نفسه، ثم ما لم تره هي وقرأته المحسّنة
     * (العربية داخل الصور). التحديد والنسخ والبحث لا تستعملها.
     */
    private fun markWords(page: Int): List<OcrWord>? {
        val base = ocr[page]?.words ?: return null
        val r = richPage(page) ?: return base
        val missed = r.words.filter { w -> base.none { it.l < w.r && it.r > w.l && it.t < w.cy && it.b > w.cy } }
        if (missed.isEmpty()) return base
        val offset = (base.maxOfOrNull { it.line } ?: -1) + 1
        return base + missed.map { OcrWord(it.text, it.l, it.t, it.r, it.b, offset + it.line) }
    }

    /** نص الملخص لكلمات مختارة: من القراءة المحسّنة إن كانت جاهزة، وإلا بالطريقة العادية. */
    private fun summaryText(page: Int, words: List<OcrWord>, idx: Collection<Int>): String = summaryOf(page, words, idx).first

    private fun summaryOf(page: Int, words: List<OcrWord>, idx: Collection<Int>): Pair<String, MarkSource?> {
        val plain = TextLayout.buildText(words, idx)
        val r = richPage(page) ?: return plain to null
        val better = try {
            RichText.buildWithSource(r, words, idx)
        } catch (t: Throwable) {
            "" to null
        }
        // لا يضيع نص: إن خرج أقصر بكثير من العادي يبقى العادي
        val n = { s: String -> s.count { it.isLetterOrDigit() } }
        return if (n(better.first) > 0 && n(better.first) >= 0.5f * n(plain)) better else plain to null
    }

    /** تمييزات أُضيفت قبل أن تُقرأ صفحتها قراءة محسّنة: المعرّف ← النص الذي وُضع مؤقتًا. */
    private val waiting = HashMap<String, String>()

    /** يستبدل النص المؤقت بعد قراءة الصفحة، ما لم يعدّله المستخدم. لا يُحسب عملية في التراجع. */
    private fun upgradeMarks(page: Int) {
        val words = markWords(page) ?: return
        val new = HashMap<String, TextMark>()
        for (m in marks[page] ?: emptyList()) {
            val old = waiting.remove(m.id) ?: continue
            if (m.text != old) continue
            val (raw, source) = summaryOf(page, words, TextLayout.wordsInside(words, m.rects))
            val text = raw.trim()
            if (text.isEmpty() || text == old && source == null) continue
            val emphasis = if (m.level >= 2 || m.emphasis.isEmpty()) m.emphasis else m.strongRects.map { r ->
                MarkMerge.flat(summaryText(page, words, TextLayout.wordsInside(words, listOf(r))).trim())
            }.filter { it.isNotEmpty() }.distinct()
            new[m.id] = m.copy(text = text, emphasis = emphasis, source = source)
        }
        if (new.isEmpty()) return
        fun fix(all: Map<Int, List<TextMark>>): Map<Int, List<TextMark>> = all.mapValues { (_, l) ->
            l.map { m -> new[m.id]?.takeIf { (m.text != it.text || m.source != it.source) && m.rects == it.rects }?.let { m.copy(text = it.text, source = it.source, emphasis = if (m.emphasis.isEmpty()) m.emphasis else it.emphasis) } ?: m }
        }
        val before = marks
        val after = fix(before)
        fun EditSnapshot.fixed() = EditSnapshot(ink, images, if (marks === before) after else fix(marks), texts, edits, notes, tapes)
        snapshot = snapshot?.fixed()
        for (i in undoStack.indices) undoStack[i] = undoStack[i].fixed()
        for (i in redoStack.indices) redoStack[i] = redoStack[i].fixed()
        marks = after
        persist()
    }

    /** يقرأ صفحة قراءة محسّنة ويحفظها (إن لم تكن محفوظة). */
    private suspend fun readRich(page: Int) {
        val store = rich ?: return
        val ref = pdf?.pages?.getOrNull(page) ?: return
        val o = ocrPage(page) ?: return
        val key = richKey(page) ?: return
        if (store.has(key) || key in richFailed) return
        val strokes = annotations[page] ?: emptyList()
        val res = withContext(Dispatchers.Default) { analyzePage(ref, page, o, strokes) }
        if (res == null) {
            richFailed.add(key)
        } else {
            withContext(Dispatchers.IO) { store.put(key, res) }
        }
        if (!disposed && ref.samePage(pdf?.pages?.getOrNull(page)) && richKey(page) == key) upgradeMarks(page)
        readVersion++
    }

    private suspend fun analyzePage(ref: PageRef, page: Int, o: OcrPage, strokes: List<Ink>): RichPage? {
        val doc = pdf ?: return null
        val blank = ref.src.startsWith("blank:")
        val pen = strokes.any { it.tool != Tool.HIGHLIGHTER }
        if (blank && !pen) return RichPage(emptyList(), emptyList(), emptyList(), RichPage.READER)
        val layer = if (blank) emptyList() else try {
            textLayer?.words(ref) ?: emptyList()
        } catch (t: Throwable) {
            emptyList()
        }
        val typed = layer.size >= 3
        val img = if (blank) null else doc.renderForReading(ref, RichReader.WIDTH) { !disposed } ?: return null
        var ink: android.graphics.Bitmap? = null
        try {
            // المطبوع وخط اليد يُفصلان: المطبوع وحده يُقارن بالصورة
            val printed = when {
                blank -> emptyList()
                typed -> layer
                !pen -> o.words
                else -> baseWords[page] ?: OcrEngine.recognize(img!!)
            }
            val known = printed.toHashSet()
            val fallback = o.version == fallbackVersion(ocrVersion(strokes))
            val hand = if (!pen) emptyList() else o.words.filter { w ->
                val cx = (w.l + w.r) / 2f
                val cy = (w.t + w.b) / 2f
                w !in known && (!fallback || printed.none { cx >= it.l && cx <= it.r && cy >= it.t && cy <= it.b })
            }
            val height = img?.height ?: (RichReader.WIDTH / ref.ratio.coerceIn(0.2f, 5f)).toInt()
            if (pen) {
                val white = android.graphics.Bitmap.createBitmap(RichReader.WIDTH, height, android.graphics.Bitmap.Config.ARGB_8888)
                white.eraseColor(android.graphics.Color.WHITE)
                ink = OcrEngine.compose(white, strokes).also { if (it !== white) white.recycle() }
            }
            return RichReader.read(AppController.appContext, img, height, printed, typed, hand, ink)
        } finally {
            img?.recycle()
            ink?.recycle()
        }
    }

    /**
     * القراءة المحسّنة حين يُحتاج إليها: الملخص مفتوح، فتُقرأ الصفحة المفتوحة وجارتاها، ثم الصفحات التي فيها تمييز.
     * (والتمييز الجديد يقرأ صفحته وحدها: readRichNow.) تتوقف بإغلاق الملخص وتكمل من حيث وصلت،
     * وتنتظر أثناء اللمس والكتابة والتمرير، وعند انخفاض البطارية أو ارتفاع الحرارة.
     */
    fun startRich() {
        if (richJob?.isActive == true || disposed || !UiPrefs.summariesOn) return
        val store = rich ?: return
        val failed = HashSet<Int>()
        richJob = AppController.scope.launch {
            try {
                while (isActive && !disposed && !RichReader.unavailable && summaryOpen) {
                    val count = pdf?.count ?: break
                    val cur = listState.firstVisibleItemIndex.coerceIn(0, (count - 1).coerceAtLeast(0))
                    fun todo(p: Int) = p in 0 until count && p !in failed && richKey(p).let { it == null || !store.has(it) && it !in richFailed }
                    val p = listOf(cur, cur + 1, cur - 1).firstOrNull { todo(it) }
                        ?: marks.keys.sorted().firstOrNull { p -> marks[p]?.any { it.inSummary } == true && todo(p) } ?: break
                    richRunning = true
                    while (isActive && !disposed && (richMustWait() || RichReader.deviceBusy(AppController.appContext))) delay(300)
                    if (!isActive || disposed || !summaryOpen) break
                    readRich(p)
                    // تعذرت القراءة العادية لهذه الصفحة: لا تُعاد المحاولة بلا نهاية
                    if (richKey(p) == null) failed.add(p)
                }
                val count = pdf?.count ?: 0
                val used = (0 until count).map { richKey(it) }
                if (isActive && !disposed && count > 0 && used.none { it == null }) withContext(Dispatchers.IO) { store.keepOnly(used.filterNotNull().toSet()) }
            } finally {
                richRunning = false
            }
        }
    }

    private fun richMustWait(): Boolean {
        val now = System.currentTimeMillis()
        val open = AppController.tabs.firstOrNull { it.id == AppController.activeId }
        return now - AppController.lastInkAt < 4000L || now - AppController.lastInteractionAt < 1200L || now - (open?.lastScrollAt ?: 0L) < 800L ||
            open?.listState?.isScrollInProgress == true || (open != null && open !== this && open.richRunning)
    }

    /** تمييز على صفحة لم تُقرأ بعد: تُقرأ الآن قبل غيرها. */
    private fun readRichNow(page: Int) {
        val before = richNow
        richNow = AppController.scope.launch {
            before?.join()
            if (!disposed) readRich(page)
        }
    }

    /** يمسح القراءة المحفوظة ويعيد قراءة الملف كله. */
    internal fun rereadAll() {
        val store = rich ?: return
        stopOcr()
        AppController.scope.launch {
            richNow?.join()
            ocrLoad?.join()
            withContext(Dispatchers.IO) { synchronized(store) { store.clear() } }
            richFailed.clear()
            baseWords.clear()
            ocr.clear()
            savedText = emptySet()
            textLoaded = true
            if (!disposed) {
                readEverything()
                if (summaryOpen) startRich()
            }
        }
    }

    fun stopOcr() {
        richJob?.cancel()
    }

    // ---------- التحديد والنسخ ----------

    private class ReadOrder(val ocr: OcrPage, val rich: Boolean, val order: IntArray)

    private val readOrders = HashMap<Int, ReadOrder>()

    /** ترتيب كلمات الصفحة كما تُقرأ: عمودًا بعد عمود (بعد القراءة المحسّنة)، والسطر العربي من يمينه. */
    private fun readOrder(page: Int): IntArray {
        val o = ocr[page] ?: return IntArray(0)
        readOrders[page]?.let { if (it.ocr === o && it.rich) return it.order }
        val r = richPage(page)
        readOrders[page]?.let { if (it.ocr === o && r == null) return it.order }
        val order = try {
            TextSelect.order(r, o.words)
        } catch (t: Throwable) {
            IntArray(o.words.size) { it }
        }
        readOrders[page] = ReadOrder(o, r != null, order)
        return order
    }

    /** يتغيّر كلما انتهت قراءة صفحة: التحديد المرسوم قبلها يُعاد رسمه بترتيب أعمدتها. */
    private var readVersion by androidx.compose.runtime.mutableIntStateOf(0)

    /** الكلمات المحددة بترتيب القراءة: من البداية إلى النهاية داخل العمود، لا عبر العمودين. */
    fun selected(sel: TextSelection): List<Int> {
        readVersion
        return TextSelect.between(readOrder(sel.page), sel.start, sel.end)
    }

    /** تحديد كل كلمات الصفحة. */
    fun selectPage(page: Int) {
        val order = readOrder(page)
        if (order.isNotEmpty()) selection = TextSelection(page, order.first(), order.last())
    }

    fun selectionText(): String {
        val sel = selection ?: return ""
        val words = ocr[sel.page]?.words ?: return ""
        val idx = selected(sel)
        // نص الملف نفسه تالف وقُرئت الصفحة من صورتها: يُنسخ ما قُرئ
        if (ArabicLayer.suspicious(idx.mapNotNull { words.getOrNull(it) })) richPage(sel.page)?.let { r ->
            val t = runCatching { RichText.bare(RichText.build(r, words, idx)) }.getOrNull()
            if (!t.isNullOrBlank()) return t
        }
        return TextSelect.text(words, idx)
    }

    // ---------- التمييز الملتقط والملخصات ----------

    /** يضيف تمييزًا ملتقطًا (منطق الدمج في MarkMerge). */
    private fun addMark(page: Int, words: List<OcrWord>, idx: List<Int>, color: Color) {
        val res = MarkMerge.add(
            marks[page] ?: emptyList(), page, words, idx, color, System.currentTimeMillis(),
            inSummary = AppController.highlightToSummary && UiPrefs.summariesOn,
            build = { summaryText(page, words, it) },
            source = { summaryOf(page, words, it).second },
            reading = richPage(page)?.let { r -> runCatching { RichText.readingOrder(r, words) }.getOrNull() }
        ) { UUID.randomUUID().toString() } ?: return
        // قد يكتمل هذا بعد قراءة الصفحة في الخلفية أثناء حركة أخرى للمستخدم؛ لا نكسر لقطتها
        val nested = snapshot != null
        if (!nested) beginEdit()
        val oldIds = (marks[page] ?: emptyList()).map { it.id }.toSet()
        val newIds = res.marks.map { it.id }.toSet()
        marks = marks + (page to res.marks)
        // تمييزات دُمجت في تمييز جديد: مكانها في الخريطة الذهنية ينتقل إليه
        val removed = (oldIds - newIds).toList()
        val added = (newIds - oldIds).toList()
        if (removed.isNotEmpty() && added.size == 1 && !summaryEdits.map.isEmpty()) {
            summaryEdits = summaryEdits.copy(map = MindMap.migrate(summaryEdits.map, removed, added[0]))
        }
        if (!nested) endEdit()
        // الصفحة لم تُقرأ قراءة محسّنة بعد: يظهر التمييز فورًا، ثم يُستبدل نصه حين تنتهي قراءتها
        if (richPage(page) == null && !RichReader.unavailable) {
            val was = (oldIds - newIds).isNotEmpty()
            res.marks.filter { it.id in added || (was && it.id in waiting) }.forEach { waiting[it.id] = it.text }
            readRichNow(page)
        }
        res.message?.let { AppController.say(MsgKind.DONE, it) }
    }

    /**
     * يحوّل خط هايلايتر إلى تمييز ملتقط على النص. إن لم تكن الصفحة مقروءة بعد تُقرأ أولًا.
     * إن لم يوجد نص مقروء تحت الخط يُحفظ كتمييز حر عادي كي لا يضيع ما رسمه المستخدم.
     */
    fun snapHighlight(page: Int, pts: List<Pt>, color: Color, width: Float) {
        fun applyTo(words: List<OcrWord>?) {
            val idx = if (words == null) emptyList() else TextLayout.wordsUnder(words, pts, width)
            if (words != null && idx.isNotEmpty()) {
                addMark(page, words, idx, color)
            } else {
                val nested = snapshot != null
                if (!nested) beginEdit()
                addInk(page, Ink(pts, color, width, Tool.HIGHLIGHTER))
                if (!nested) endEdit()
                AppController.say(MsgKind.DONE, L("لا يوجد نص مقروء تحت التمييز، فحُفظ كتمييز حر", "No readable text under the highlight, so it was kept as a free highlight"))
            }
        }
        // القراءة المحفوظة قد تسبق ما كُتب بعدها؛ تُعاد قراءتها حينئذ (الأسطر الجديدة فقط تُقرأ فعلًا)
        val ready = ocr[page]?.takeIf { isFresh(it, annotations[page] ?: emptyList()) }?.let { markWords(page) }
        // لا نص تحت الخط في القراءة العادية، والمحسّنة لم تنتهِ بعد: تُقرأ الصفحة أولًا (عربية داخل صورة)
        val unseen = ready != null && TextLayout.wordsUnder(ready, pts, width).isEmpty() && richPage(page) == null &&
            !RichReader.unavailable && richKey(page) !in richFailed
        if (ready != null && !unseen) {
            applyTo(ready)
            return
        }
        val refAtStart = pdf?.pages?.getOrNull(page)
        // يظهر فورًا كما رُسم
        val shown = Ink(pts, color, width, Tool.HIGHLIGHTER)
        waitingMarks[page] = waitingMarks[page].orEmpty() + shown
        fun settle() {
            val left = waitingMarks[page].orEmpty().filter { it !== shown }
            if (left.isEmpty()) waitingMarks.remove(page) else waitingMarks[page] = left
        }
        AppController.scope.launch {
            pageBusy = page
            try {
                ocrPage(page)
                if (unseen) readRich(page)
            } finally {
                pageBusy = null
            }
            // إن أُضيفت صفحات أثناء القراءة تغيّر رقم الصفحة؛ نتجاهل التمييز بدل وضعه في صفحة خاطئة
            if (disposed) return@launch
            settle()
            if (refAtStart?.samePage(pdf?.pages?.getOrNull(page)) != true) return@launch
            applyTo(markWords(page))
        }
    }

    /** يميّز النص المحدد بالضغط المطوّل ويضيفه إلى الملخصات. */
    fun markSelection(color: Color) {
        val sel = selection ?: return
        val words = ocr[sel.page]?.words ?: return
        addMark(sel.page, words, selected(sel), color)
        selection = null
        AppController.say(MsgKind.DONE, 
            if (AppController.highlightToSummary && UiPrefs.summariesOn) L("أُضيف النص إلى الملخصات", "Text added to summaries") else L("مُيّز النص دون إضافته إلى الملخصات", "Text highlighted without adding it to summaries")
        )
    }

    /** كل التمييزات مرتبة حسب الصفحة ثم موضعها في الصفحة. */
    /** تمييزات الملخص فقط (بدون التمييز المخصص للصفحة وحدها). */
    fun allMarks(): List<TextMark> = MarkMerge.readingOrder(marks.values).filter { it.inSummary }

    fun updateMarkText(markId: String, text: String) {
        val page = marks.entries.firstOrNull { e -> e.value.any { it.id == markId } }?.key ?: return
        beginEdit()
        marks = marks + (page to (marks[page] ?: emptyList()).map { if (it.id == markId) it.copy(text = text) else it })
        endEdit()
    }

    /** راجع المستخدم رقمًا مشكوكًا فيه: يزول الخط من تحته ولا يعود (والتراجع يعيده). */
    fun clearDoubt(d: Doubt) {
        val text = marks.values.flatten().firstOrNull { it.id == d.mark }?.text ?: return
        var n = 0
        val at = text.indices.firstOrNull { text[it] == RichText.DOUBT && n++ == d.n } ?: return
        updateMarkText(d.mark, text.removeRange(at, at + 1))
    }

    fun addImageMark(m: TextMark) {
        beginEdit()
        marks = marks + (m.page to (marks[m.page] ?: emptyList()) + m)
        endEdit()
    }

    /** ملفات صور الملخص والمنسوخة التي لم يعد يستعملها شيء (بعد انتهاء التراجع). */
    private fun sweepImages() {
        val used = HashSet<String>()
        images.values.forEach { l -> l.forEach { used.add(it.file) } }
        marks.values.forEach { l -> l.forEach { m -> m.image?.let { used.add(it.file) } } }
        PageClipboard.clip?.takeIf { it.docId == id }?.images?.forEach { used.add(it.file) }
        AppController.repo.imagesDir(id).listFiles()?.forEach { f ->
            if ((f.name.startsWith(AreaImage.SUMMARY) || f.name.startsWith(AreaImage.CLIP)) && f.name !in used) f.delete()
        }
    }

    fun deleteMark(markId: String) {
        val page = marks.entries.firstOrNull { e -> e.value.any { it.id == markId } }?.key ?: return
        beginEdit()
        marks = marks + (page to (marks[page] ?: emptyList()).filter { it.id != markId })
        endEdit()
    }

    // ---------- تحرير الملخص ----------

    private fun changeEdits(f: (SummaryEdits) -> SummaryEdits) {
        val next = f(summaryEdits)
        if (next == summaryEdits) return
        beginEdit()
        summaryEdits = next
        endEdit()
    }

    /** kind: "h" عنوان، "p" نص عادي، null = كما يكتشفه البرنامج. */
    fun setBlockKind(key: String, kind: String?) = changeEdits { e ->
        e.copy(kinds = if (kind == null) e.kinds - key else e.kinds + (key to kind))
    }

    /** يحرك جزءًا خطوة لأعلى (-1) أو لأسفل (+1) في الترتيب المعروض حاليًا. */
    fun moveBlock(shown: List<String>, key: String, delta: Int) {
        val i = shown.indexOf(key)
        val j = i + delta
        if (i < 0 || j < 0 || j >= shown.size) return
        val next = shown.toMutableList()
        next[i] = shown[j]
        next[j] = key
        changeEdits { it.copy(order = next) }
    }

    /** يجمع أجزاء مختارة في جدول بعدد أعمدة cols (0 = كل نص صف). */
    fun makeTable(keys: List<String>, cols: Int) = makeTableImpl(keys, oneRow = false, cols = cols)

    /** يجمع أجزاء مختارة في جدول. الجداول التي كانت تضم أحدها تُدمج فيه. */
    fun makeTable(keys: List<String>, oneRow: Boolean) = makeTableImpl(keys, oneRow, 0)

    private fun makeTableImpl(keys: List<String>, oneRow: Boolean, cols: Int) {
        if (keys.isEmpty()) return
        changeEdits { e ->
            val expanded = ArrayList<String>()
            val absorbed = HashSet<String>()
            for (k in keys) {
                val g = if (k.startsWith("g:")) e.tables.firstOrNull { "g:" + it.id == k } else null
                if (g != null) {
                    expanded.addAll(g.keys)
                    absorbed.add(g.id)
                } else {
                    expanded.add(k)
                }
            }
            val group = TableGroup(UUID.randomUUID().toString(), expanded.distinct(), oneRow = oneRow, cols = cols)
            val gKey = "g:" + group.id
            // إن كان هناك ترتيب يدوي: الجدول يأخذ مكان أول عضو فيه
            val memberKeys = keys.toSet() + expanded
            val firstPos = e.order.indexOfFirst { it in memberKeys }
            val order = if (firstPos < 0) e.order else e.order.mapIndexedNotNull { i, k ->
                when {
                    i == firstPos -> gKey
                    k in memberKeys -> null
                    else -> k
                }
            }
            e.copy(
                tables = e.tables.filter { it.id !in absorbed && it.keys.none { k -> k in expanded } } + group,
                order = order
            )
        }
    }

    /** يحفظ محتوى جدول عدّله المستخدم في محرر الجدول (لجدول تلقائي أو جدول من صنعه). */
    fun saveTable(blockKey: String, rows: List<List<String>>, header: Boolean) = changeEdits { e ->
        if (blockKey.startsWith("g:")) {
            e.copy(tables = e.tables.map { g ->
                if ("g:" + g.id == blockKey) g.copy(rows = rows, header = header) else g
            })
        } else {
            val g = TableGroup(UUID.randomUUID().toString(), listOf(blockKey), rows = rows, header = header)
            e.copy(
                tables = e.tables + g,
                order = e.order.map { if (it == blockKey) "g:" + g.id else it }
            )
        }
    }

    /** يضم أجزاء أخرى إلى جدول موجود كصفوف جديدة. newRows = نصوصها كصفوف (لجدول معدَّل يدويًا). */
    fun addToTable(tableKey: String, keys: List<String>, newRows: List<List<String>>) = changeEdits { e0 ->
        // جداول من صنع المستخدم ضمن الاختيار: تُفك إلى أجزائها وتُحذف كجداول مستقلة
        val absorbed = HashSet<String>()
        val add = ArrayList<String>()
        for (k in keys) {
            if (k == tableKey) continue
            val g = if (k.startsWith("g:")) e0.tables.firstOrNull { "g:" + it.id == k } else null
            if (g != null) {
                absorbed.add(g.id)
                add.addAll(g.keys)
            } else {
                add.add(k)
            }
        }
        if (add.isEmpty()) return@changeEdits e0
        val e = e0.copy(tables = e0.tables.filter { it.id !in absorbed })
        val order = e.order.filter { it !in add && it.removePrefix("g:") !in absorbed }
        if (tableKey.startsWith("g:")) {
            e.copy(
                tables = e.tables.map { g ->
                    if ("g:" + g.id == tableKey) g.copy(
                        keys = (g.keys + add).distinct(),
                        rows = g.rows?.let { it + newRows }
                    ) else g
                },
                order = order
            )
        } else {
            val g = TableGroup(UUID.randomUUID().toString(), listOf(tableKey) + add)
            e.copy(tables = e.tables + g, order = order.map { if (it == tableKey) "g:" + g.id else it })
        }
    }

    fun removeTable(groupKey: String) = changeEdits { e ->
        e.copy(tables = e.tables.filter { "g:" + it.id != groupKey })
    }

    /** يعيد جزءًا واحدًا إلى ما اكتشفه البرنامج تلقائيًا. */
    fun resetBlock(key: String) = changeEdits { e ->
        e.copy(
            kinds = e.kinds - key,
            order = e.order - key,
            tables = e.tables.filter { "g:" + it.id != key }.map { g -> g.copy(keys = g.keys - key) }.filter { it.keys.isNotEmpty() }
        )
    }

    /** «استعادة التلقائي» للملخص لا تمسح الخريطة الذهنية. */
    fun resetSummaryEdits() = changeEdits { SummaryEdits(map = it.map) }

    // ---------- الخريطة الذهنية ----------

    /** تغيير يُتراجع عنه (أدوار النصوص وأسماؤها). */
    private fun changeMap(f: (MapEdits) -> MapEdits) = changeEdits { e -> e.copy(map = f(e.map)) }

    /** تغيير في العرض فقط (طيّ، شريط المسودة): يُحفظ دون أن يدخل التراجع. */
    private fun changeMapQuiet(f: (MapEdits) -> MapEdits) {
        val next = summaryEdits.copy(map = f(summaryEdits.map))
        if (next == summaryEdits) return
        summaryEdits = next
        persist()
    }

    private fun mapItems() = MindMap.allItems(allMarks(), summaryEdits.map)

    /** يضيف نصًا حرًا في الخريطة (غير مرتبط بالملخص). */
    fun mapAddFree(text: String, target: MapTarget) =
        changeMap { MindMap.addFree(it, allMarks(), text, target, UUID.randomUUID().toString()).first }

    /** يضع النصوص (بترتيبها) في المكان المختار على الخريطة. */
    fun mapPlace(keys: List<String>, target: MapTarget) = changeMap { MindMap.place(it, mapItems(), keys, target) }

    /** يحرك النص خطوة بين إخوته في الخريطة. */
    fun mapMove(key: String, delta: Int) = changeMap { MindMap.move(it, mapItems(), key, delta) }

    /** يحرك عدة نصوص إخوة معًا خطوة واحدة (بترتيبها)، في خطوة تراجع واحدة. */
    fun mapMoveMany(keys: List<String>, delta: Int) = changeMap { e0 ->
        keys.fold(e0) { e, k -> MindMap.move(e, MindMap.allItems(allMarks(), e), k, delta) }
    }

    /** يزيل عدة نصوص وما تحتها في خطوة تراجع واحدة؛ يعيد عدد ما أُزيل. */
    fun mapRemoveMany(keys: List<String>): Int {
        var n = 0
        changeMap { e0 ->
            keys.fold(e0) { e, k -> MindMap.remove(e, MindMap.allItems(allMarks(), e), k).also { n += it.second }.first }
        }
        return n
    }

    /** يزيل النص وما تحته من الخريطة؛ يعيد عدد ما أُزيل. */
    fun mapRemove(key: String): Int {
        var n = 0
        changeMap { e -> MindMap.remove(e, mapItems(), key).also { n = it.second }.first }
        return n
    }

    /** يعدّل نص العقدة في الخريطة فقط (يمكن التراجع عنه). */
    fun mapSetText(key: String, text: String) = changeMap { MindMap.setText(it, mapItems(), key, text) }

    fun mapToggleCollapsed(key: String) = changeMapQuiet { m ->
        m.copy(collapsed = if (key in m.collapsed) m.collapsed - key else m.collapsed + key)
    }

    fun mapSetCollapsed(keys: Set<String>) = changeMapQuiet { it.copy(collapsed = keys) }

    // ---------- تغيير خط الكتابة اليدوية ----------

    /** يستبدل خطوط الكتابة المحددة بمربع نص بخط من المكتبة (خطوة تراجع واحدة). */
    fun inkToTextBox(page: Int, strokes: List<Ink>, box: TextBox) {
        val gone = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Ink, Boolean>()).apply { addAll(strokes) }
        beginEdit()
        annotations = annotations + (page to (annotations[page] ?: emptyList()).filter { it !in gone })
        texts = texts + (page to ((texts[page] ?: emptyList()) + box))
        lassoSel = null
        selectedTextId = box.id
        endEdit()
    }

    /** التحويل التلقائي: الكتابة تصبح نصاً بالخط المختار دون تغيير التحديد (خطوة تراجع واحدة). */
    fun autoInkToText(page: Int, strokes: List<Ink>, box: TextBox) {
        val gone = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Ink, Boolean>()).apply { addAll(strokes) }
        beginEdit()
        annotations = annotations + (page to (annotations[page] ?: emptyList()).filter { it !in gone })
        texts = texts + (page to ((texts[page] ?: emptyList()) + box))
        endEdit()
    }

    /** يحذف خطوط الكتابة ويستبدل مربع نص موجود بنسخته المحدّثة (خطوة تراجع واحدة). */
    fun autoReplace(page: Int, strokes: List<Ink>, box: TextBox) {
        val gone = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Ink, Boolean>()).apply { addAll(strokes) }
        beginEdit()
        annotations = annotations + (page to (annotations[page] ?: emptyList()).filter { it !in gone })
        texts = texts + (page to (texts[page] ?: emptyList()).map { if (it.id == box.id) box else it })
        endEdit()
    }

    /** يستبدل خطوط كتابة بخطوط أخرى في الصفحة (خطوة تراجع واحدة): كتابة يد ← نفس الكلمات بخط آخر. */
    fun replaceInk(page: Int, remove: List<Ink>, add: List<Ink>) {
        val gone = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Ink, Boolean>()).apply { addAll(remove) }
        beginEdit()
        annotations = annotations + (page to ((annotations[page] ?: emptyList()).filter { it !in gone } + add))
        if (lassoSel?.strokes?.any { it in gone } == true) lassoSel = null
        endEdit()
    }

    /** يحرّك مربع نص رأسياً بدون خطوة تراجع (تصحيح موضع بعد التحويل مباشرة). */
    fun nudgeText(boxId: String, dy: Float) {
        val tb = textBox(boxId) ?: return
        texts = texts + (tb.page to (texts[tb.page] ?: emptyList()).map { if (it.id == boxId) it.copy(y = (it.y + dy).coerceAtLeast(0f)) else it })
        persist()
    }

    /** يعيد الكتابة اليدوية الأصلية بدل مربع النص. */
    fun textBoxToInk(boxId: String) {
        val tb = textBox(boxId) ?: return
        if (tb.ink.isEmpty()) return
        beginEdit()
        texts = texts + (tb.page to (texts[tb.page] ?: emptyList()).filter { it.id != boxId })
        annotations = annotations + (tb.page to ((annotations[tb.page] ?: emptyList()) + tb.ink))
        selectedTextId = null
        endEdit()
    }

    // ---------- مربعات النص ----------

    fun addTextBox(item: TextBox) {
        beginEdit()
        texts = texts + (item.page to ((texts[item.page] ?: emptyList()) + item))
        selectedTextId = item.id
        selectedImageId = null
        endEdit()
    }

    fun textBox(boxId: String?): TextBox? =
        if (boxId == null) null else texts.values.firstNotNullOfOrNull { l -> l.firstOrNull { it.id == boxId } }

    /** يعدّل مربع نص دون تسجيله في التراجع؛ يجب لفّها بـ beginEdit/endEdit. */
    fun updateTextBox(boxId: String, transform: (TextBox) -> TextBox) {
        val page = texts.entries.firstOrNull { e -> e.value.any { it.id == boxId } }?.key ?: return
        val list = texts[page] ?: return
        texts = texts + (page to list.map { if (it.id == boxId) transform(it) else it })
    }

    fun deleteTextBox(boxId: String) {
        val page = texts.entries.firstOrNull { e -> e.value.any { it.id == boxId } }?.key ?: return
        beginEdit()
        texts = texts + (page to (texts[page] ?: emptyList()).filter { it.id != boxId })
        if (selectedTextId == boxId) selectedTextId = null
        endEdit()
    }

    // ---------- البحث ----------

    private var tokens: List<String> = emptyList()
    /** بحث لم يجد شيئًا بعد: أول نتيجة تظهر يُنتقل إليها، ما لم يتحرك المستخدم. 0 = لا انتقال. */
    private var seekSince = 0L
    /** حرف واحد فقط: ينتظر البحث قليلًا قبل أن يبدأ (أو حتى حرف آخر، أو زر البحث). */
    var searchWaiting by mutableStateOf(false)
        private set
    private var waitJob: Job? = null
    private var scanJob: Job? = null
    /** صفحات تنتظر البحث فيها. */
    private val toScan = LinkedHashSet<Int>()

    /** نتائج البحث الجديد تحل محل السابقة، ثم تُضاف صفحات يصل نصها. الحساب كله خارج مسار الشاشة. */
    private fun scan(pages: Collection<Int>, base: Map<Int, List<SearchHit>>, first: (() -> Unit)?) {
        toScan.addAll(pages)
        val words = tokens
        scanJob = AppController.scope.launch {
            var have = base
            var then = first
            do {
                val part = toScan.map { it to ocr[it] }
                toScan.clear()
                val before = have
                val (map, list) = withContext(Dispatchers.Default) {
                    val out = java.util.TreeMap(before)
                    for ((p, o) in part) {
                        ensureActive()
                        val h = if (o == null) emptyList() else findWords(p, o.words, words)
                        if (h.isEmpty()) out.remove(p) else out[p] = h
                    }
                    out to ArrayList<SearchHit>(out.values.sumOf { it.size }).also { l -> out.values.forEach(l::addAll) }
                }
                if (disposed || !searchOpen) return@launch
                have = map
                val cur = hits.getOrNull(hitIndex)
                hitsByPage = map
                hits = list
                if (then != null) {
                    then()
                    then = null
                } else if (cur == null) hitIndex = 0
                else hitIndex = list.binarySearch(cur, compareBy({ it.page }, { it.start })).coerceAtLeast(0)
                if (seekSince > 0L && list.isNotEmpty()) {
                    if (lastScrollAt <= seekSince) hitNav++
                    seekSince = 0L
                }
            } while (toScan.isNotEmpty())
            scanJob = null
            checkSearching()
        }
    }

    /** نتائج صفحات وصل نصها للتو، دون إعادة البحث في غيرها. النتيجة الحالية تبقى هي نفسها. */
    private fun addHits(pages: Collection<Int>) {
        if (!searchOpen || tokens.isEmpty() || searchWaiting || pages.isEmpty()) return
        if (scanJob?.isActive == true) toScan.addAll(pages) else scan(pages, hitsByPage, null)
    }

    private fun stopSearch() {
        waitJob?.cancel()
        waitJob = null
        scanJob?.cancel()
        scanJob = null
        toScan.clear()
        searchWaiting = false
        seekSince = 0L
    }

    private fun clearHits() {
        hits = emptyList()
        hitsByPage = emptyMap()
    }

    private fun wordsOf(q: String) = q.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }

    /** ما يكتبه المستخدم: الحرف الأول وحده ينتظر، وما بعده يُبحث عنه مباشرة. */
    fun typeSearch(q: String) {
        val now = wordsOf(q)
        if (now.isNotEmpty() && now == tokens) { searchQuery = q; return }
        if (now.size != 1 || now[0].codePointCount(0, now[0].length) != 1) { runSearch(q); return }
        stopSearch()
        searchQuery = q
        tokens = now
        clearHits()
        hitIndex = 0
        searching = false
        searchWaiting = true
        waitJob = AppController.scope.launch {
            delay(FIRST_LETTER_WAIT)
            waitJob = null
            if (!disposed && searchOpen) runSearch(searchQuery)
        }
    }

    /**
     * نتائج ما قُرئ أولًا، ونتائج الباقي تُضاف تباعًا وهو يُقرأ ([searching]).
     * [fromPage]: الانتقال إلى أول نتيجة من هذه الصفحة.
     */
    fun runSearch(q: String, navigate: Boolean = true, fromPage: Int = -1) {
        stopSearch()
        searchQuery = q
        tokens = wordsOf(q)
        if (tokens.isEmpty()) {
            clearHits()
            hitIndex = 0
            searching = false
            return
        }
        searching = true
        scan(ocr.keys.toList(), emptyMap()) {
            if (fromPage >= 0) {
                hitIndex = hits.indexOfFirst { it.page >= fromPage }.coerceAtLeast(0)
                if (hits.isNotEmpty()) hitNav++
            } else if (navigate) {
                hitIndex = 0
                hitNav++
                if (hits.isEmpty()) seekSince = System.currentTimeMillis()
            } else if (hitIndex >= hits.size) {
                hitIndex = 0
            }
        }
        if (loadAllText() != null || nextUnread() != null) BackgroundReader.wake()
    }

    fun stepHit(delta: Int) {
        // زر البحث أو Enter أثناء انتظار الحرف الأول: يبدأ الآن
        if (searchWaiting) { runSearch(searchQuery); return }
        if (hits.isEmpty()) return
        hitIndex = (hitIndex + delta + hits.size) % hits.size
        hitNav++
    }

    fun closeSearch() {
        stopSearch()
        searchOpen = false
        searchQuery = ""
        tokens = emptyList()
        searching = false
        clearHits()
        hitIndex = 0
    }

    private var saveJob: Job? = null

    /**
     * يحفظ المستند بعد 1.5 ثانية من آخر تغيير (لا بعد كل خط)، فلا يُعاد تحويل المستند كله
     * إلى JSON أثناء الكتابة. الحفظ فوري عند إغلاق المستند وعند خروج التطبيق للخلفية (flushPersist).
     */
    fun persist() {
        scheduleInkRead()
        saveJob?.cancel()
        saveJob = AppController.scope.launch {
            delay(1500)
            saveJob = null
            saveNow()
        }
    }

    /** يحفظ الآن إن كان هناك حفظ منتظر. */
    fun flushPersist() {
        val j = saveJob ?: return
        saveJob = null
        j.cancel()
        saveNow()
    }

    /** يلغي الحفظ المنتظر (عند حذف المستند). */
    fun cancelPendingPersist() {
        saveJob?.cancel()
        saveJob = null
    }

    private fun saveNow() {
        val data = DocData(annotations, images, marks, texts, summaryEdits, customCards, starred, bookmarks, notes, tapes)
        AppController.scope.launch { AppController.repo.saveDocData(id, data) }
    }

    fun dispose() {
        finishInlineEdit()
        // أُغلق قبل أن تُقرأ صفحته: الهايلايتر يبقى كما رُسم
        if (!disposed && waitingMarks.isNotEmpty()) {
            beginEdit()
            waitingMarks.toMap().forEach { (p, l) -> l.forEach { addInk(p, it) } }
            endEdit()
        }
        waitingMarks.clear()
        flushPersist()
        if (!disposed && status is SessionStatus.Ready) runCatching { sweepImages() }
        if (!disposed) LastPage.save(this)
        disposed = true
        outlineJob?.cancel()
        openingPicture = null
        inkReadJob?.cancel()
        richJob?.cancel()
        val layer = textLayer
        val doc = pdf
        textLayer = null
        closedPdf = doc
        pdf = null
        // الإغلاق ينتظر الصفحة التي تُرسم أو تُقرأ الآن: لا ينتظرها الخيط الرئيسي (كان التطبيق يتوقف عن الاستجابة)
        layer?.stop()
        doc?.stop()
        if (layer != null || doc != null) AppController.scope.launch(Dispatchers.IO + NonCancellable) {
            layer?.close()
            doc?.close()
        }
    }
}

/** انتظار البحث بعد الحرف الأول وحده: موجود في أغلب الكلمات، ونادرًا ما يكون هو المطلوب. */
internal const val FIRST_LETTER_WAIT = 5_000L

/** مواضع [tokens] متتالية في كلمات الصفحة. */
internal fun findWords(page: Int, words: List<OcrWord>, tokens: List<String>): List<SearchHit> {
    val out = ArrayList<SearchHit>()
    var i = 0
    while (i + tokens.size <= words.size) {
        if (tokens.indices.all { words[i + it].text.contains(tokens[it], ignoreCase = true) }) {
            out.add(SearchHit(page, i, i + tokens.size - 1))
            i += tokens.size
        } else i++
    }
    return out
}
