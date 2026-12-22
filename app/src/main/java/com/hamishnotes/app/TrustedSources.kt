package com.hamishnotes.app

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** صفحة من مصدر معتمد. rank: الأصغر أوثق. */
class SourceDoc(val title: String, val url: String, val text: String, val rank: Int)

/** مقطع من مصدر يتحدث عن الجملة نفسها. */
class Passage(val doc: SourceDoc, val text: String, val cover: Double)

/**
 * مقاطع من مصادر معتمدة على الإنترنت، باختيار المستخدم فقط: MedlinePlus وopenFDA وEurope PMC وويكيبيديا
 * (واجهات رسمية عامة بلا مفتاح). يُرسل إليها كلمات البحث وحدها.
 */
class TrustedSources(private val fetch: (String) -> String?) {
    private val memo = java.util.concurrent.ConcurrentHashMap<String, List<SourceDoc>>()

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun <T> safe(f: () -> List<T>): List<T> = runCatching(f).getOrDefault(emptyList())

    /** المصادر معًا، فلا ينتظر أحدها الآخر. */
    private fun together(vararg f: () -> List<SourceDoc>): List<SourceDoc> {
        val out = arrayOfNulls<List<SourceDoc>>(f.size)
        f.mapIndexed { i, g -> kotlin.concurrent.thread { out[i] = safe(g) } }.forEach { it.join() }
        return out.flatMap { it.orEmpty() }
    }

    /** صفحات المصادر لكلمات البحث. العربية من ويكيبيديا العربية (المصادر الطبية الثلاثة إنجليزية). */
    fun docs(query: List<String>): List<SourceDoc> {
        val q = query.joinToString(" ")
        if (query.isEmpty()) return emptyList()
        memo[q]?.let { return it }
        val r = if (arabic(q)) safe { wikipedia("ar", q) }
            else together({ medline(q) }, { fda(query) }, { wikipedia("en", q) }, { pmc(query) })
        // الجواب الفارغ قد يكون انقطاعًا، فلا يُحفظ
        if (r.isNotEmpty()) memo[q] = r
        return r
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
            SourceDoc("$name — FDA label", "https://dailymed.nlm.nih.gov/dailymed/drugInfo.cfm?setid=${o.optString("set_id")}", plain(text), if (" AND " in name.uppercase() || "," in name) 1 else 0) // المركّب بعد المفرد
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

    /** بداية كل صفحة اسمها هو المصطلح نفسه: فيها تعريفه. */
    fun intros(term: String): List<SourceDoc> = docs(terms(term).take(6)).filter { sameTopic(it.title.substringBefore(" — "), term) && it.rank < 2 }
        .map { d -> SourceDoc(d.title, d.url, sentences(d.text.take(3000)).filter { words(it) >= 5 && it.last() !in "?؟" }.take(6).joinToString(" "), d.rank) }

    /** أقرب مقطع في كل مصدر إلى كل جملة من النص: لا يُقبل إلا مقطع عن الموضوع نفسه. */
    fun passages(topic: String, text: String, min: Double = 0.5): List<Passage> {
        val head = terms(topic).filter { w -> w.none { it.isDigit() } }.distinct()
        val claims = sentences(text.replace("**", "")).map { terms(it).toSet() to it }.filter { it.first.size >= 2 }.take(12)
        if (claims.isEmpty()) return emptyList()
        // الكلمات الأطول أدل على الموضوع، بترتيبها في النص
        val all = (head + claims.flatMap { it.first }).filter { w -> w.none { it.isDigit() } }.distinct()
        val top = all.sortedByDescending { it.length }.take(6).toSet()
        val found = (docs(head.take(4)) + docs(all.filter { it in top })).distinctBy { it.url }
            .map { d -> d to sentences(d.text).filter { words(it) in 4..70 } }
        return claims.flatMap { (want, claim) ->
            found.filter { arabic(it.first.text.take(400)) == arabic(claim) }.mapNotNull { (d, ss) ->
                val one = ss.map { Passage(d, it, cover(want, it)) }.maxByOrNull { it.cover }
                // جملتان متتاليتان فقط إن كانتا معًا أوضح من أي جملة وحدها
                val two = ss.zipWithNext { a, b -> "$a $b" }.map { Passage(d, it, cover(want, it)) }.maxByOrNull { it.cover }
                (if (one != null && two != null && two.cover > one.cover + 0.15) two else one)?.takeIf { it.cover >= min }
            }.sortedWith(compareBy({ it.doc.rank }, { -it.cover })).take(2)
        }.distinctBy { it.text }
    }

    private fun arabic(s: String) = s.any { it in '\u0621'..'\u064A' }

    companion object {
        /** المصادر الحقيقية، وما جُلب يبقى حتى إغلاق التطبيق. */
        val live by lazy { TrustedSources(::http) }

        /** نسبة كلمات want الموجودة في الجملة (بصيغتها أو بجذع قريب). */
        fun cover(want: Set<String>, s: String): Double {
            val have = terms(s).toSet()
            val stems = have.filter { it.length >= 5 }.map { it.take(5) }.toSet()
            return want.count { it in have || it.length >= 6 && it.take(5) in stems }.toDouble() / want.size
        }

        /** اسم المقالة هو الموضوع نفسه، أو جزء منه («Epidemiology» لـ«Analytical Epidemiology»). */
        fun sameTopic(title: String, q: String): Boolean {
            val t = terms(title.substringBefore(" (")).toSet()
            return t.isNotEmpty() && cover(t, q) == 1.0
        }

        /** المصدر يتحدث عن النص المحدد: كلمات المصطلح في جملة منه، أو نصف كلمات النص الطويل. يستبعد نتيجة بحث لا علاقة لها به. */
        fun onTopic(source: String, q: String): Boolean {
            val want = terms(q).filter { w -> w.length >= 3 && w.none { it.isDigit() } }.toSet()
            if (want.isEmpty()) return true
            // مصطلح قصير: كلماته كلها في جملة واحدة، فكلمة عامة مثل «case» وحدها لا تكفي
            if (want.size <= 4) return sentences(source).any { cover(want, it) == 1.0 }
            return cover(want, source) >= 0.5
        }

        fun words(s: String) = s.split(' ', '\n').count { it.isNotEmpty() }

        private val marks = Regex("[\\u064B-\\u0652\\u0670\\u0640]")
        private val nonWord = Regex("[^\\p{L}\\p{N}_]+")
        fun norm(s: String): String = marks.replace(s.lowercase(), "").map {
            when (it) { 'أ', 'إ', 'آ', 'ٱ' -> 'ا'; 'ى' -> 'ي'; 'ة' -> 'ه'; else -> it }
        }.joinToString("").replace(nonWord, " ").trim()

        private val common = norm(
            "في من على إلى عن مع أن إن هو هي هذا هذه التي الذي ما كان كانت و أو ثم لا لم قد كل بين بعد قبل عند " +
                "the a an of in on to and or for is are was were by with as at from that this it its be what who when where which how"
        ).split(' ').toSet()
        private val prefixes = listOf("وال", "بال", "كال", "فال", "ال", "لل")

        /** الكلمات المهمة بترتيبها. */
        fun terms(s: String): List<String> = norm(s).split(' ').filter { it.length > 1 && it !in common }.map { w ->
            prefixes.firstOrNull { w.startsWith(it) && w.length - it.length >= 3 }?.let { w.substring(it.length) } ?: w
        }

        private val end = Regex("[.!?؟…]+[\"”»)]*(?=\\s|$)|\\n+|(?<=[\\u0621-\\u064A\"»)])\\.(?=[\\u0621-\\u064A])")
        private val abbr = Regex("(?:\\b(?:e\\.g|i\\.e|Dr|Mr|Mrs|Ms|St|vs|etc|Fig|No|U\\.S|Inc|al|approx)|\\b[A-Za-z]|(?<!\\p{L})[\\u0621-\\u064A]|\\d)$")

        /** جمل النص، دون القطع عند الاختصارات والأرقام. */
        fun sentences(t: String): List<String> {
            val out = ArrayList<String>()
            var st = 0
            for (m in end.findAll(t)) {
                val stop = m.range.last + 1
                if (m.value[0] == '.' && stop < t.length && t[stop] != '\n' && abbr.containsMatchIn(t.substring(st, m.range.first))) {
                    val year = t[m.range.first - 1].isDigit() && t.substring(stop).trimStart().firstOrNull()?.isLetter() == true
                    if (!year) continue
                }
                t.substring(st, stop).trim().let { if (it.isNotEmpty()) out.add(it) }
                st = stop
            }
            if (st < t.length) t.substring(st).trim().let { if (it.isNotEmpty()) out.add(it) }
            return out
        }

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
            c.setRequestProperty("User-Agent", "HamishPro/1.0 (Android study app)")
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
