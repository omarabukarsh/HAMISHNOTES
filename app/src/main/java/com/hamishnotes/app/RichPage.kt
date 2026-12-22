package com.hamishnotes.app

import org.json.JSONArray
import org.json.JSONObject

/**
 * القراءة المحسّنة لصفحة: كلماتها مع معرفة السطر والجزء (عنوان، فقرة، بند، جدول، معادلة) والأسهم بين النصوص.
 * تُستعمل للملخصات فقط؛ البحث والنسخ والتحديد تبقى على قراءة OcrPage كما هي.
 * الإحداثيات بنفس نظام OcrWord (نسبةً لعرض الصفحة).
 */
data class RichWord(
    val text: String,
    val l: Float, val t: Float, val r: Float, val b: Float,
    val line: Int,
    val block: Int,
    /** موضع الكلمة في الجدول؛ -1 = ليست في جدول. العمود 0 هو أول عمود في اتجاه القراءة. */
    val row: Int = -1,
    val col: Int = -1,
    /** معادلة كاملة ككلمة واحدة. */
    val formula: Boolean = false,
    /** رقم لم تتفق عليه القراءات: يحتاج نظرة من المستخدم. */
    val doubt: Boolean = false
) {
    val cx: Float get() = (l + r) / 2f
    val cy: Float get() = (t + b) / 2f
}

/** P فقرة، H عنوان، L بند قائمة، T جدول، F معادلة في سطر وحدها. الترتيب في القائمة هو ترتيب القراءة. */
enum class RichKind { P, H, L, T, F }

/** سهم من نص (أرقام أسطره) إلى نص. */
data class RichLink(val from: List<Int>, val to: List<Int>, val both: Boolean = false)

data class RichPage(
    val words: List<RichWord>,
    val blocks: List<RichKind>,
    val links: List<RichLink>,
    val version: Int
) {
    /** بصمة القراءة: تتغير إن تغيّر تقسيم الصفحة. */
    val print: Int get() = words.size * 31 + blocks.joinToString("") { it.name }.hashCode()

    fun toJson(): String {
        val ws = JSONArray()
        for (w in words) ws.put(
            JSONArray().put(w.text).put(w.l.toDouble()).put(w.t.toDouble()).put(w.r.toDouble()).put(w.b.toDouble())
                .put(w.line).put(w.block).put(w.row).put(w.col).put((if (w.formula) 1 else 0) + (if (w.doubt) 2 else 0))
        )
        val ls = JSONArray()
        for (k in links) ls.put(JSONArray().put(JSONArray(k.from)).put(JSONArray(k.to)).put(if (k.both) 1 else 0))
        return JSONObject().put("v", version).put("w", ws).put("k", blocks.joinToString("") { it.name }).put("a", ls).toString()
    }

    companion object {
        /** يتغير عند تحسين القارئ نفسه، فتُعاد قراءة ما حُفظ بنسخة أقدم. */
        const val READER = 6

        fun fromJson(s: String): RichPage {
            val o = JSONObject(s)
            val ws = o.getJSONArray("w")
            val words = List(ws.length()) { i ->
                val a = ws.getJSONArray(i)
                RichWord(
                    a.getString(0), a.getDouble(1).toFloat(), a.getDouble(2).toFloat(), a.getDouble(3).toFloat(),
                    a.getDouble(4).toFloat(), a.getInt(5), a.getInt(6), a.getInt(7), a.getInt(8),
                    a.getInt(9) and 1 == 1, a.getInt(9) and 2 == 2
                )
            }
            fun ints(a: JSONArray) = List(a.length()) { a.getInt(it) }
            val ls = o.getJSONArray("a")
            val links = List(ls.length()) { i ->
                val a = ls.getJSONArray(i)
                RichLink(ints(a.getJSONArray(0)), ints(a.getJSONArray(1)), a.getInt(2) == 1)
            }
            return RichPage(words, o.getString("k").map { RichKind.valueOf(it.toString()) }, links, o.getInt("v"))
        }
    }
}
