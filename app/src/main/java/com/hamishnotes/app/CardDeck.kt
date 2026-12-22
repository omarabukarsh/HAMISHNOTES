package com.hamishnotes.app

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** بطاقة بلا ملف (من «جديد» أو من «كل البطاقات»)، ولها مادة اختيارية. */
data class LooseCard(val card: Card, val folder: String = "")

/**
 * بطاقة في مجموعة مراجعة تجمع عدة مصادر: مستند (docId) أو بلا ملف (docId = null).
 * folder = مادة المصدر؛ فارغ = بلا مادة.
 */
data class DeckCard(val card: Card, val docId: String?, val source: String, val folder: String, val starred: Boolean, val path: String = folder)

/**
 * كل البطاقات في التطبيق: بطاقات المستندات (داخل بيانات كل مستند) والبطاقات بلا ملف (هنا).
 * التعديل والحذف والنجمة تُحفظ في مكان البطاقة الأصلي.
 */
object CardDeck {
    private lateinit var sp: SharedPreferences
    val loose = mutableStateListOf<LooseCard>()
    var looseStarred by mutableStateOf<Set<String>>(emptySet()); private set
    /** نافذة مراجعة مفتوحة من المكتبة: ALL لكل البطاقات، وإلا اسم المادة. null = مغلقة. */
    var openDeck by mutableStateOf<String?>(null)
    const val ALL = "\u0000all"
    /** نافذة «استيراد بطاقات» من قائمة «جديد»: المادة المقترحة، null = مغلقة. */
    var importFor by mutableStateOf<String?>(null)

    /** يزيد مع كل تغيير، فتعيد نوافذ المراجعة جمع البطاقات. */
    var version by mutableStateOf(0); private set

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("hamish_cards", Context.MODE_PRIVATE)
        loose.clear()
        try {
            val arr = JSONArray(sp.getString("loose", "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val c = Card(o.getString("id"), o.optString("f"), o.optString("b"))
                if (c.front.isNotBlank()) loose.add(LooseCard(c, o.optString("folder", "")))
            }
            val st = JSONArray(sp.getString("starred", "[]") ?: "[]")
            looseStarred = (0 until st.length()).map { st.getString(it) }.toSet()
        } catch (e: Throwable) {
        }
    }

    private fun save() {
        if (!::sp.isInitialized) return
        val arr = JSONArray()
        loose.forEach { l ->
            arr.put(JSONObject().put("id", l.card.id).put("f", l.card.front).put("b", l.card.back).put("folder", l.folder))
        }
        sp.edit().putString("loose", arr.toString()).putString("starred", JSONArray(looseStarred.toList()).toString()).apply()
        version++
        Widgets.refresh(AppController.appContext, Widgets.Group.CARDS)
    }

    fun addLoose(front: String, back: String, folder: String): Boolean {
        val f = front.trim()
        val b = back.trim()
        if (f.isEmpty() || b.isEmpty()) return false
        loose.add(LooseCard(Card("l:" + UUID.randomUUID().toString(), f, b), folder))
        save()
        return true
    }

    /** يضيف عدة بطاقات دفعة واحدة (استيراد)، ويتخطى المكرر في المادة نفسها. يعيد عدد ما أُضيف. */
    fun addLooseMany(cards: List<Pair<String, String>>, folder: String): Int = addLooseManyIds(cards, folder).size

    /** مثل addLooseMany لكن يعيد معرّفات البطاقات المضافة (للتراجع). */
    fun addLooseManyIds(cards: List<Pair<String, String>>, folder: String): List<String> {
        val seen = HashSet<String>()
        loose.filter { it.folder == folder }.forEach { seen.add(it.card.front.trim() + "\u0000" + it.card.back.trim()) }
        val ids = ArrayList<String>()
        cards.forEach { (front, back) ->
            val f = front.trim()
            val b = back.trim()
            if (f.isNotEmpty() && b.isNotEmpty() && seen.add(f + "\u0000" + b)) {
                val id = "l:" + UUID.randomUUID().toString()
                loose.add(LooseCard(Card(id, f, b), folder))
                ids.add(id)
            }
        }
        if (ids.isNotEmpty()) save()
        return ids
    }

    /** يحذف بطاقات بلا ملف بمعرّفاتها، ويعيدها مع مواضعها (لإرجاعها بالتراجع). */
    fun removeLooseIds(ids: Set<String>): List<Pair<Int, LooseCard>> {
        if (ids.isEmpty()) return emptyList()
        val removed = loose.withIndex().filter { it.value.card.id in ids }.map { it.index to it.value }
        if (removed.isEmpty()) return removed
        loose.removeAll { it.card.id in ids }
        save()
        return removed
    }

    /** يعيد بطاقات حُذفت إلى مواضعها. */
    fun restoreLoose(removed: List<Pair<Int, LooseCard>>) {
        if (removed.isEmpty()) return
        removed.sortedBy { it.first }.forEach { (i, l) ->
            if (loose.none { it.card.id == l.card.id }) loose.add(i.coerceIn(0, loose.size), l)
        }
        save()
    }

    private fun norm(s: String) = s.lowercase().replace(Regex("\\s+"), " ").trim()

    /**
     * بطاقات قديمة في المادة صُنعت من النص نفسه لكن مكسورة (استيراد سابق قسمها في غير مكانها):
     * نصها (السؤال ثم الجواب) جزء من الملف، وليست مطابقة لبطاقة صحيحة منه.
     */
    fun brokenFrom(raw: String, cards: List<Pair<String, String>>, folder: String): List<LooseCard> {
        val stream = norm(raw.replace("|", " ").replace(Regex("(?i)<br\\s*/?>"), " "))
        if (stream.isEmpty()) return emptyList()
        val good = cards.map { it.first.trim() + "\u0000" + it.second.trim() }.toHashSet()
        return loose.filter { l ->
            l.folder == folder && (l.card.front.trim() + "\u0000" + l.card.back.trim()) !in good &&
                norm(l.card.front + " " + l.card.back).let { it.length >= 12 && stream.contains(it) }
        }
    }

    /** كم بطاقة من القائمة موجودة بالفعل في المادة. */
    fun countExisting(cards: List<Pair<String, String>>, folder: String): Int {
        val have = loose.filter { it.folder == folder }.map { it.card.front.trim() + "\u0000" + it.card.back.trim() }.toHashSet()
        return cards.count { (f, b) -> (f.trim() + "\u0000" + b.trim()) in have }
    }

    /** مسارات المجلدات تغيّرت (إعادة تسمية أو نقل): m تعيد المسار الجديد أو null إن لم يتغيّر. */
    fun remapFolders(m: (String) -> String?) {
        var changed = false
        for (i in loose.indices) m(loose[i].folder)?.let {
            loose[i] = loose[i].copy(folder = it)
            changed = true
        }
        if (changed) save()
    }

    /** مواد البطاقات بلا ملف بالترتيب (لإرجاعها عند التراجع عن حذف مادة). */
    fun looseFolders(): List<Pair<String, String>> = loose.map { it.card.id to it.folder }

    fun restoreLooseFolders(snap: List<Pair<String, String>>) {
        val m = snap.toMap()
        var changed = false
        for (i in loose.indices) m[loose[i].card.id]?.let { f ->
            if (loose[i].folder != f) {
                loose[i] = loose[i].copy(folder = f)
                changed = true
            }
        }
        if (changed) save()
    }

    /** المادة أُعيدت تسميتها أو حُذفت (new = "" للحذف). */
    fun onFolderRenamed(old: String, new: String) {
        var changed = false
        for (i in loose.indices) if (loose[i].folder == old) {
            loose[i] = loose[i].copy(folder = new)
            changed = true
        }
        if (changed) save()
    }

    /** يجمع البطاقات: folder = null للكل، وإلا بطاقات هذه المادة فقط (مستنداتها وبطاقاتها بلا ملف). */
    suspend fun collect(folder: String?): List<DeckCard> {
        val c = AppController
        val out = ArrayList<DeckCard>()
        val docs = c.library.toList().filter { (folder == null || inFolder(it.folder, folder)) && !it.isMap }
        for (e in docs) {
            // المستند المقفل لا تظهر بطاقاته حتى يُفتح قفله
            if (e.locked && e.id !in c.unlocked) continue
            val open = c.tabs.firstOrNull { it.id == e.id && it.status is SessionStatus.Ready }
            val (cards, starred) = if (open != null) open.customCards to open.starred
            else withContext(Dispatchers.IO) {
                try {
                    c.repo.loadDocData(e.id).let { it.cards to it.starred }
                } catch (t: Throwable) {
                    emptyList<Card>() to emptySet()
                }
            }
            cards.forEach { out.add(DeckCard(it, e.id, e.name, subjectOf(e.folder), it.id in starred, e.folder)) }
        }
        loose.toList().filter { folder == null || inFolder(it.folder, folder) }.forEach {
            out.add(DeckCard(it.card, null, L("بلا ملف", "No file"), subjectOf(it.folder), it.card.id in looseStarred, it.folder))
        }
        return out
    }

    /** تغيّرت بطاقات مستند مفتوح من خارج هذا الملف: تعيد نوافذ المراجعة الجمع. */
    fun touch() { version++ }

    /**
     * يضيف بطاقات داخل مستند فتصبح من بطاقات الملف (مفتوحًا كان أو مغلقًا)، ويتخطى المكرر فيه.
     * يعيد معرّفات ما أُضيف (للتراجع).
     */
    suspend fun addToDoc(docId: String, cards: List<Pair<String, String>>): List<String> {
        val c = AppController
        fun fresh(have: List<Card>): List<Card> {
            val seen = have.map { it.front.trim() + "\u0000" + it.back.trim() }.toHashSet()
            return cards.mapNotNull { (front, back) ->
                val f = front.trim()
                val b = back.trim()
                if (f.isNotEmpty() && b.isNotEmpty() && seen.add(f + "\u0000" + b)) Card("u:" + UUID.randomUUID().toString(), f, b) else null
            }
        }
        val s = openSession(docId)
        val added = if (s != null) {
            val add = fresh(s.customCards)
            if (add.isNotEmpty()) {
                s.customCards = s.customCards + add
                s.persist()
            }
            add
        } else withContext(Dispatchers.IO) {
            try {
                val d = c.repo.loadDocData(docId)
                val add = fresh(d.cards)
                if (add.isNotEmpty()) c.repo.saveDocData(docId, d.with(cards = d.cards + add))
                add
            } catch (t: Throwable) {
                android.util.Log.e("CardDeck", "add cards failed in $docId", t)
                emptyList()
            }
        }
        if (added.isNotEmpty()) {
            version++
            Widgets.refresh(c.appContext, Widgets.Group.CARDS)
        }
        return added.map { it.id }
    }

    /** كم بطاقة من القائمة موجودة بالفعل في المستند. */
    suspend fun countExistingInDoc(docId: String, cards: List<Pair<String, String>>): Int {
        val have = (openSession(docId)?.customCards ?: withContext(Dispatchers.IO) {
            try { AppController.repo.loadDocData(docId).cards } catch (t: Throwable) { emptyList() }
        }).map { it.front.trim() + "\u0000" + it.back.trim() }.toHashSet()
        return cards.count { (f, b) -> (f.trim() + "\u0000" + b.trim()) in have }
    }

    /** يحذف بطاقات بمعرّفاتها من مستند (تراجع عن إضافة). */
    suspend fun removeFromDoc(docId: String, ids: Set<String>) {
        if (ids.isEmpty()) return
        val s = openSession(docId)
        if (s != null) {
            s.customCards = s.customCards.filter { it.id !in ids }
            s.starred = s.starred - ids
            s.persist()
        } else editDoc(docId) { d -> d.with(cards = d.cards.filter { it.id !in ids }, starred = d.starred - ids) }
        version++
        Widgets.refresh(AppController.appContext, Widgets.Group.CARDS)
    }

    /** يعدّل بيانات مستند غير مفتوح ويحفظها. */
    private suspend fun editDoc(docId: String, f: (DocData) -> DocData) {
        val c = AppController
        val open = c.tabs.firstOrNull { it.id == docId && it.status is SessionStatus.Ready }
        if (open != null) return
        withContext(Dispatchers.IO) {
            val d = c.repo.loadDocData(docId)
            c.repo.saveDocData(docId, f(d))
        }
    }

    private fun DocData.with(cards: List<Card> = this.cards, starred: Set<String> = this.starred) =
        DocData(ink, images, marks, texts, edits, cards, starred, bookmarks, notes, tapes, mindNotes)

    private fun openSession(docId: String) =
        AppController.tabs.firstOrNull { it.id == docId && it.status is SessionStatus.Ready }

    suspend fun update(dc: DeckCard, front: String, back: String) {
        val f = front.trim()
        val b = back.trim()
        if (f.isEmpty() || b.isEmpty()) return
        val id = dc.docId
        if (id == null) {
            val i = loose.indexOfFirst { it.card.id == dc.card.id }
            if (i >= 0) loose[i] = loose[i].copy(card = loose[i].card.copy(front = f, back = b))
            save()
            return
        }
        openSession(id)?.let { it.updateCustomCard(dc.card.id, f, b); version++; return }
        // بطاقة ذكاء عدّلها المستخدم صارت بطاقته (لا تستبدلها إعادة الصنع)
        val nid = if (dc.card.id.startsWith("ai:")) "u:" + dc.card.id else dc.card.id
        editDoc(id) { d ->
            d.with(
                cards = d.cards.map { if (it.id == dc.card.id) it.copy(id = nid, front = f, back = b) else it },
                starred = if (dc.card.id in d.starred) d.starred - dc.card.id + nid else d.starred
            )
        }
        version++
    }

    suspend fun delete(dc: DeckCard) {
        val id = dc.docId
        if (id == null) {
            loose.removeAll { it.card.id == dc.card.id }
            looseStarred = looseStarred - dc.card.id
            save()
            return
        }
        openSession(id)?.let { it.deleteCustomCard(dc.card.id); version++; return }
        editDoc(id) { d -> d.with(cards = d.cards.filter { it.id != dc.card.id }, starred = d.starred - dc.card.id) }
        version++
    }

    /** ما حُذف دفعة واحدة، بمواضعه ونجومه، لإرجاعه بالتراجع. */
    class Removed(
        val loose: List<Pair<Int, LooseCard>>,
        val looseStars: Set<String>,
        val docs: Map<String, Pair<List<Pair<Int, Card>>, Set<String>>>
    ) {
        val count get() = loose.size + docs.values.sumOf { it.first.size }
    }

    /** يحذف هذه البطاقات من أماكنها (بلا ملف أو داخل مستنداتها) ويعيد ما حُذف للتراجع. */
    suspend fun deleteCards(cards: List<DeckCard>): Removed {
        val looseIds = cards.filter { it.docId == null }.map { it.card.id }.toSet()
        val looseStars = looseStarred.intersect(looseIds)
        val removedLoose = loose.withIndex().filter { it.value.card.id in looseIds }.map { it.index to it.value }
        if (removedLoose.isNotEmpty() || looseStars.isNotEmpty()) {
            loose.removeAll { it.card.id in looseIds }
            looseStarred = looseStarred - looseIds
            save()
        }
        val docs = LinkedHashMap<String, Pair<List<Pair<Int, Card>>, Set<String>>>()
        cards.filter { it.docId != null }.groupBy { it.docId!! }.forEach { (id, list) ->
            val ids = list.map { it.card.id }.toSet()
            val s = openSession(id)
            if (s != null) {
                val gone = s.customCards.withIndex().filter { it.value.id in ids }.map { it.index to it.value }
                val stars = s.starred.intersect(ids)
                if (gone.isNotEmpty()) {
                    s.customCards = s.customCards.filter { it.id !in ids }
                    s.starred = s.starred - ids
                    s.persist()
                    docs[id] = gone to stars
                }
            } else withContext(Dispatchers.IO) {
                try {
                    val d = AppController.repo.loadDocData(id)
                    val gone = d.cards.withIndex().filter { it.value.id in ids }.map { it.index to it.value }
                    if (gone.isNotEmpty()) {
                        AppController.repo.saveDocData(id, d.with(cards = d.cards.filter { it.id !in ids }, starred = d.starred - ids))
                        docs[id] = gone to d.starred.intersect(ids)
                    }
                } catch (t: Throwable) {
                    android.util.Log.e("CardDeck", "delete cards failed in $id", t)
                }
            }
        }
        if (docs.isNotEmpty()) {
            version++
            Widgets.refresh(AppController.appContext, Widgets.Group.CARDS)
        }
        return Removed(removedLoose, looseStars, docs)
    }

    /** يعيد ما حذفته deleteCards إلى مواضعه بنجومه. */
    suspend fun restore(r: Removed) {
        if (r.loose.isNotEmpty() || r.looseStars.isNotEmpty()) {
            r.loose.sortedBy { it.first }.forEach { (i, l) ->
                if (loose.none { it.card.id == l.card.id }) loose.add(i.coerceIn(0, loose.size), l)
            }
            looseStarred = looseStarred + r.looseStars
            save()
        }
        r.docs.forEach { (id, v) ->
            val (gone, stars) = v
            fun put(list: List<Card>): List<Card> {
                val out = list.toMutableList()
                gone.sortedBy { it.first }.forEach { (i, card) -> if (out.none { it.id == card.id }) out.add(i.coerceIn(0, out.size), card) }
                return out
            }
            val s = openSession(id)
            if (s != null) {
                s.customCards = put(s.customCards)
                s.starred = s.starred + stars
                s.persist()
            } else withContext(Dispatchers.IO) {
                try {
                    val d = AppController.repo.loadDocData(id)
                    AppController.repo.saveDocData(id, d.with(cards = put(d.cards), starred = d.starred + stars))
                } catch (t: Throwable) {
                    android.util.Log.e("CardDeck", "restore cards failed in $id", t)
                }
            }
        }
        if (r.docs.isNotEmpty()) {
            version++
            Widgets.refresh(AppController.appContext, Widgets.Group.CARDS)
        }
    }

    /** يحذف ويعرض لوحة «تراجع» لمدة 10 ثوانٍ (تظهر حتى لو أُخفيت رسائل التأكيد). */
    suspend fun deleteWithUndo(cards: List<DeckCard>, text: (Int) -> String) {
        val r = deleteCards(cards)
        if (r.count == 0) return
        val scope = AppController.scope
        UndoBar.show(text(r.count), L("اضغط «تراجع» لإرجاعها", "Tap Undo to bring it back"), onUndo = { scope.launch { restore(r) } })
    }

    suspend fun toggleStar(dc: DeckCard) {
        val id = dc.docId
        if (id == null) {
            looseStarred = if (dc.card.id in looseStarred) looseStarred - dc.card.id else looseStarred + dc.card.id
            save()
            return
        }
        openSession(id)?.let { it.toggleStar(dc.card.id); version++; return }
        editDoc(id) { d -> d.with(starred = if (dc.card.id in d.starred) d.starred - dc.card.id else d.starred + dc.card.id) }
        version++
    }
}
