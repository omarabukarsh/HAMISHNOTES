package com.hamishnotes.app

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** صفحة من مصدر معتمد. rank: الأصغر أوثق. */
class SourceDoc(val title: String, val url: String, val text: String, val rank: Int)

/** مقطع من مصدر يتحدث عن الجملة نفسها. */
class Passage(val doc: SourceDoc, val text: String, val cover: Double)

enum class Verdict { OK, WRONG, UNKNOWN }

/** نتيجة التحقق من نقطة: حكمها، ونص المصدر ورابطه، والتصحيح المقترح (الجزء الخطأ ← الصحيح). */
data class StudyCheck(val point: String, val verdict: Verdict, val quote: String = "", val title: String = "", val url: String = "", val old: String = "", val new: String = "")

/**
 * التحقق من النقاط بمصادر معتمدة على الإنترنت، باختيار المستخدم فقط.
 * المصادر واجهات رسمية عامة: MedlinePlus وopenFDA وEurope PMC وويكيبيديا. يُرسل إليها كلمات البحث وحدها.
 * الحكم للنموذج على الجهاز، والكود لا يقبل حكمًا إلا إن كان المقطع عن الموضوع نفسه.
 */
class SourceCheck(get: (String) -> String?) {
    /** وصل رد من مصدر واحد على الأقل. */
    var reached = false
        private set
    private val fetch: (String) -> String? = { u -> get(u)?.also { reached = true } }
    private val memo = HashMap<String, List<SourceDoc>>()

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun <T> safe(f: () -> List<T>): List<T> = runCatching(f).getOrDefault(emptyList())

    /** صفحات المصادر لكلمات البحث. العربية من ويكيبيديا العربية (المصادر الطبية الثلاثة إنجليزية). */
    fun docs(query: List<String>): List<SourceDoc> {
        val q = query.joinToString(" ")
        if (query.isEmpty()) return emptyList()
        return memo.getOrPut(q) {
            if (q.any { it in '\u0621'..'\u064A' }) safe { wikipedia("ar", q) }
            else safe { medline(q) } + safe { fda(query) } + safe { wikipedia("en", q) } + safe { pmc(query) }
        }
    }

    private fun medline(q: String): List<SourceDoc> {
        val x = fetch("https://wsearch.nlm.nih.gov/ws/query?db=healthTopics&retmax=2&term=${enc(q)}") ?: return emptyList()
        return Regex("(?s)<document [^>]*url=\"([^\"]+)\"[^>]*>(.*?)</document>").findAll(x).mapNotNull { m ->
            fun field(n: String) = Regex("(?s)<content name=\"$n\">(.*?)</content>").find(m.groupValues[2])?.groupValues?.get(1)?.let { plain(plain(it, false)) }
            SourceDoc((field("title") ?: return@mapNotNull null) + " — MedlinePlus (NIH)", m.groupValues[1], field("FullSummary") ?: return@mapNotNull null, 0)
        }.toList()
    }

    private fun fda(query: List<String>): List<SourceDoc> {
        val names = query.filter { it.length >= 5 }.take(6)
        if (names.isEmpty()) return emptyList()
        val s = fetch("https://api.fda.gov/drug/label.json?limit=2&search=" + enc("openfda.product_type:\"HUMAN PRESCRIPTION DRUG\" AND openfda.generic_name:(${names.joinToString(" ")})")) ?: return emptyList()
        val r = JSONObject(s).getJSONArray("results")
        return List(r.length()) { r.getJSONObject(it) }.map { o ->
            val text = listOf(
                "indications_and_usage", "dosage_and_administration", "contraindications", "warnings_and_cautions", "warnings", "boxed_warning", "adverse_reactions",
                "drug_interactions", "use_in_specific_populations", "clinical_pharmacology", "mechanism_of_action", "pharmacokinetics", "description"
            ).mapNotNull { k -> o.optJSONArray(k)?.optString(0)?.take(12_000) }.joinToString("\n")
            val name = o.optJSONObject("openfda")?.optJSONArray("generic_name")?.optString(0).orEmpty()
            SourceDoc("$name — FDA label", "https://dailymed.nlm.nih.gov/dailymed/drugInfo.cfm?setid=${o.optString("set_id")}", plain(text), 0)
        }
    }

    private fun wikipedia(lang: String, q: String): List<SourceDoc> {
        val s = fetch("https://$lang.wikipedia.org/w/api.php?action=query&list=search&srlimit=2&format=json&srsearch=${enc(q)}") ?: return emptyList()
        val hits = JSONObject(s).getJSONObject("query").getJSONArray("search")
        return List(hits.length()) { hits.getJSONObject(it) }.mapNotNull { h ->
            val id = h.getInt("pageid")
            val t = fetch("https://$lang.wikipedia.org/w/api.php?action=query&prop=extracts&explaintext=1&format=json&pageids=$id") ?: return@mapNotNull null
            val x = JSONObject(t).getJSONObject("query").getJSONObject("pages").getJSONObject("$id").optString("extract")
            if (x.isBlank()) null else SourceDoc(h.getString("title") + " — Wikipedia", "https://$lang.wikipedia.org/?curid=$id", x.take(60_000), 1)
        }
    }

    private fun pmc(query: List<String>): List<SourceDoc> {
        val s = fetch("https://www.ebi.ac.uk/europepmc/webservices/rest/search?format=json&resultType=core&pageSize=4&query=" + enc("PUB_TYPE:\"Review\" AND " + query.take(6).joinToString(" AND "))) ?: return emptyList()
        val r = JSONObject(s).getJSONObject("resultList").getJSONArray("result")
        return List(r.length()) { r.getJSONObject(it) }.mapNotNull { o ->
            val a = plain(o.optString("abstractText"))
            if (a.length < 100) null else SourceDoc(plain(o.optString("title")).trimEnd('.') + " — Europe PMC", "https://europepmc.org/article/${o.optString("source")}/${o.optString("id")}", a, 2)
        }
    }

    /** أقرب المقاطع إلى الجملة: كلماتها المهمة موجودة فيها. */
    fun passages(topic: String, claim: String, min: Double = 0.55): List<Passage> {
        val c = StudyGen.terms(claim)
        val words = (StudyGen.terms(topic) + c).filter { w -> w.none { it.isDigit() } }.distinct()
        // الكلمات الأطول أدل على الموضوع، بترتيبها في الجملة
        val top = words.sortedByDescending { it.length }.take(6).toSet()
        val found = (docs(words.filter { it in top }) + docs(StudyGen.terms(topic).take(4))).distinctBy { it.url }
        val want = c.toSet()
        if (want.size < 2) return emptyList()
        val ar = claim.any { it in '\u0621'..'\u064A' }
        return found.filter { d -> d.text.take(400).any { it in '\u0621'..'\u064A' } == ar }.mapNotNull { d ->
            val ss = StudyGen.sentences(d.text).filter { StudyGen.words(it) in 4..70 }
            ss.indices.map { i ->
                val one = cover(want, ss[i])
                val two = if (i + 1 < ss.size) cover(want, ss[i] + " " + ss[i + 1]) else 0.0
                if (two > one + 0.15) Passage(d, ss[i] + " " + ss[i + 1], two) else Passage(d, ss[i], one)
            }.maxByOrNull { it.cover }?.takeIf { it.cover >= min }
        }.sortedWith(compareBy({ it.doc.rank }, { -it.cover }))
    }

    private fun cover(want: Set<String>, s: String): Double {
        val have = StudyGen.terms(s).toSet()
        val stems = have.filter { it.length >= 5 }.map { it.take(5) }.toSet()
        return want.count { it in have || it.length >= 6 && it.take(5) in stems }.toDouble() / want.size
    }

    /** يحكم على نقطة واحدة. لا «خطأ» إن وافقها مصدر آخر، ولا «صحيح» إن كان فيها رقم لم يذكره المصدر. */
    fun check(lm: StudyLm, topic: String, point: String): StudyCheck {
        var wrong: Passage? = null
        for (p in passages(topic, point).take(3)) {
            when (lm.ask(StudyGen.prompt("check", p.text) + "\n>> " + point, 20).trim()) {
                "yes" -> if (StudyGen.numbersFrom(point, p.text)) return StudyCheck(point, Verdict.OK, p.text, p.doc.title, p.doc.url)
                "no" -> if (wrong == null) wrong = p
            }
        }
        val w = wrong ?: return StudyCheck(point, Verdict.UNKNOWN)
        val (old, new) = suggest(point, w.text)
        return StudyCheck(point, Verdict.WRONG, w.text, w.doc.title, w.doc.url, old, new)
    }

    companion object {
        private val num = Regex("(?<![\\p{L}\\p{N}])\\p{Nd}+(?:[.,٫]\\p{Nd}+)?")

        /** تصحيح صغير آمن: رقم واحد خالف رقمًا واحدًا في المصدر. وإلا فلا اقتراح، ويقرأ المستخدم نص المصدر. */
        fun suggest(point: String, source: String): Pair<String, String> {
            val a = num.findAll(point).map { it.value }.distinct().toList()
            val b = num.findAll(source).map { it.value }.distinct().toList()
            val bad = a.filter { it !in b }
            val good = b.filter { it !in a }
            return if (bad.size == 1 && good.size == 1) bad[0] to good[0] else "" to ""
        }

        /** يستبدل الرقم كاملًا لا جزءًا من رقم أطول. */
        fun replace(text: String, old: String, new: String): String =
            if (old.isEmpty()) text else Regex("(?<![\\p{Nd}.,])" + Regex.escape(old) + "(?![\\p{Nd}]|[.,]\\p{Nd})").replace(text, Regex.escapeReplacement(new))

        private val entity = Regex("&(#x?[0-9a-fA-F]+|\\w+);")
        private val names = mapOf("lt" to "<", "gt" to ">", "amp" to "&", "quot" to "\"", "apos" to "'", "nbsp" to " ")

        /** نص بلا وسوم HTML. */
        fun plain(html: String, tags: Boolean = true): String {
            val s = if (tags) html.replace(Regex("(?i)</?(p|li|ul|ol|br|h\\d|div)[^>]*>"), "\n").replace(Regex("</?[a-zA-Z][^>]*>"), "") else html
            return entity.replace(s) { m ->
                val e = m.groupValues[1]
                when {
                    e.startsWith("#x") -> e.drop(2).toIntOrNull(16)?.let { String(Character.toChars(it)) }
                    e.startsWith("#") -> e.drop(1).toIntOrNull()?.let { String(Character.toChars(it)) }
                    else -> names[e]
                } ?: " "
            }.replace(Regex("[ \\t\\u00a0]+"), " ").replace(Regex("\\s*\\n\\s*"), "\n").trim()
        }

        /** طلب GET بمهلة قصيرة وحد للحجم. */
        fun http(url: String): String? = try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 7000
            c.readTimeout = 10_000
            c.setRequestProperty("User-Agent", "HamishNotes/1.0 (Android study app)")
            try {
                if (c.responseCode != 200) null else c.inputStream.use { i ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(16_384)
                    while (out.size() < 3_000_000) {
                        val n = i.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                    }
                    out.toString("UTF-8")
                }
            } finally {
                c.disconnect()
            }
        } catch (t: java.io.IOException) {
            null
        }
    }
}
