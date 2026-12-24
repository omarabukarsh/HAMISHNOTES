package com.hamishnotes.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** لغات الواجهة: الترجمات كاملة ومتغيراتها سليمة، واختيار اللغة أول مرة، والمفرد والجمع. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class I18nTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val codes = I18n.all.map { it.code } - listOf("ar", "en")

    @After fun back() = I18n.use(ctx, "ar")

    private fun table(code: String): Map<String, String> {
        val o = JSONObject(File("src/main/assets/i18n/$code.json").readText())
        return o.keys().asSequence().associateWith { o.getString(it) }
    }

    /** نهاية نص يبدأ عند i، مع القوالب ${…} وما فيها من نصوص. */
    private fun literalEnd(s: String, i: Int): Int {
        if (s.startsWith("\"\"\"", i)) return s.indexOf("\"\"\"", i + 3) + 3
        var j = i + 1
        while (s[j] != '"') {
            if (s[j] == '\\') { j += 2; continue }
            if (s.startsWith("\${", j)) {
                var d = 1
                j += 2
                while (d > 0) {
                    if (s[j] == '"') { j = literalEnd(s, j); continue }
                    if (s[j] == '{') d++
                    if (s[j] == '}') d--
                    j++
                }
                continue
            }
            j++
        }
        return j + 1
    }

    private fun args(s: String, from: Int): List<String> {
        val out = ArrayList<String>()
        var d = 0
        var st = from
        var i = from
        while (true) {
            when (s[i]) {
                '"' -> { i = literalEnd(s, i); continue }
                '(', '[', '{' -> d++
                ')', ']', '}' -> { if (d == 0) { out.add(s.substring(st, i).trim()); return out.filter { it.isNotEmpty() } }; d-- }
                ',' -> if (d == 0) { out.add(s.substring(st, i).trim()); st = i + 1 }
            }
            i++
        }
    }

    /** كل النداءات L(عربي، إنجليزي، قيم…) في الكود. */
    private fun calls(): List<Pair<String, List<String>>> = File("src/main/java/com/hamishnotes/app").listFiles()!!.filter { it.extension == "kt" && it.name != "I18n.kt" }.flatMap { f ->
        val s = f.readText()
        Regex("(?<![\\w.])L\\(").findAll(s).map { f.name to args(s, it.range.last + 1) }.toList()
    }

    private fun plain(lit: String) = lit.substring(1, lit.length - 1).replace(Regex("\\\\(.)")) { if (it.groupValues[1] == "n") "\n" else it.groupValues[1] }
    private val slot = Regex("\\{(\\d)(\\|[^}]*)?\\}")
    private fun slots(t: String) = slot.findAll(t).map { it.groupValues[1] }.toSet()

    @Test fun everyTextIsTranslated() {
        val all = calls()
        assertTrue(all.size > 1500)
        val tables = codes.associateWith { table(it) }
        // نص الموافقة على السياسات يبقى بالإنجليزية كالسياسات نفسها، وكذلك النصوص الطويلة ("""…""")
        val english = all.filter { it.second.size >= 2 && it.second[1].startsWith("\"") && !it.second[1].startsWith("\"\"\"") }
        val missing = sortedSetOf<String>()
        for ((file, a) in english) {
            assertFalse("$file: variable inside the key ${a[1]}", Regex("(?<!\\\\)\\$[{a-zA-Z]").containsMatchIn(a[1]))
            val key = plain(a[1])
            if (key.none { it.isLetter() }) continue
            assertEquals("$file: ${a[1]}", slots(key).size, a.size - 2)
            for ((c, t) in tables) if (key !in t) missing.add("$c: $key")
        }
        assertEquals("$missing", codes.size * 2, missing.size)
        assertTrue("$missing", missing.all { it.endsWith("We updated our Privacy Policy and Terms") || it.endsWith("means you accept it.") })
    }

    @Test fun variablesSurviveTranslation() {
        for (c in codes) for ((k, v) in table(c)) {
            val en = k.substringBefore('¦')
            assertEquals("$c: $k", slots(en), slots(v))
            assertEquals("$c: $k", en.first() == ' ', v.first() == ' ')
            assertEquals("$c: $k", en.last() == ' ', v.last() == ' ')
            assertFalse("$c: $k", I18n.fill(v, arrayOf("2", "2", "2")).contains(Regex("[{}]")))
        }
        assertEquals(1, codes.map { table(it).keys }.toSet().size)
    }

    @Test fun languageStart() {
        val p = ctx.getSharedPreferences("t1", 0)
        assertEquals("en", I18n.first(false, "en"))
        assertEquals("id", I18n.first(false, "in"))
        assertEquals("de", I18n.first(false, "de"))
        assertEquals("en", I18n.first(false, "ja"))
        assertEquals("ar", I18n.first(true, "de"))
        assertNull(I18n.saved(p))
        // الاختيار القديم يبقى
        p.edit().putBoolean("lang_en", true).commit()
        I18n.load(ctx, p); assertEquals("en", I18n.lang)
        p.edit().putBoolean("lang_en", false).commit()
        assertEquals("ar", I18n.saved(p))
        p.edit().putString("lang", "fr").commit()
        I18n.load(ctx, p); assertEquals("fr", I18n.lang)
        // من استعمل التطبيق ولم يغيّر اللغة قط تبقى له العربية
        val q = ctx.getSharedPreferences("t2", 0).also { it.edit().putInt("x", 1).commit() }
        I18n.load(ctx, q); assertEquals("ar", I18n.lang); assertEquals("ar", q.getString("lang", null))
        I18n.use(ctx, "xx"); assertEquals("en", I18n.lang)
    }

    @Test fun textsAndPlurals() {
        fun days(n: Int) = L("$n يوم", "{1} {1|day|days}", n)
        assertEquals("3 يوم", L("3 يوم", "{1} days", 3))
        for ((c, one, two) in listOf(Triple("de", "1 Tag", "2 Tage"), Triple("fr", "1 jour", "2 jours"), Triple("tr", "1 gün", "2 gün"), Triple("id", "1 hari", "2 hari"))) {
            I18n.use(ctx, c)
            assertTrue(I18n.english)
            assertEquals("$c ${days(1)}", one.split(" ")[1], L("يوم", "{1|day|days}", 1))
            assertEquals(two.split(" ")[1], L("أيام", "{1|day|days}", 2))
        }
        I18n.use(ctx, "fr")
        assertEquals("jour", L("يوم", "{1|day|days}", 0))
        assertEquals("Copier", L("نسخ", "Copy"))
        assertEquals("not translated 5", L("ما", "not translated {1}", 5))
        // معنيان لنص إنجليزي واحد
        assertEquals("Terminer", L("إنهاء", "End"))
        assertEquals("Fin", L("للنهاية", "End"))
        // قيمة فيها أقواس لا تُفسَّر
        assertEquals("a {1} b", I18n.fill("{1}", arrayOf("a {1} b")))
        assertEquals("Français", I18n.nameOf("fr")); assertEquals("Deutsch", I18n.nativeOf("de"))
        I18n.use(ctx, "ar"); assertFalse(I18n.english)
    }

    @Test fun widgetNamesInEveryLanguage() {
        val names = Regex("name=\"(\\w+)\"")
        fun keys(d: String) = names.findAll(File("src/main/res/$d/wg_strings.xml").readText()).map { it.groupValues[1] }.toSet()
        for (d in codes.map { if (it == "id") "values-in" else "values-$it" }) assertEquals(d, keys("values"), keys(d))
    }
}
