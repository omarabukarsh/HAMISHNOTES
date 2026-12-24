package com.hamishnotes.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** نافذة الترجمة: ما يعدّله المستخدم لا يضيع، والتنزيل والأخطاء، واختيار اللغتين. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h740dp")
class TranslateTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @After fun back() = I18n.use(rule.activity, "ar")

    private class Fake(var ready: Set<String> = setOf("en", "ar", "fr"), var lang: String? = "en") : TranslateEngine {
        override val languages = listOf("en", "ar", "fr", "de", "tr")
        var calls = 0
        var broken = false
        var offline = false
        var gate: CompletableDeferred<Unit>? = null
        override suspend fun detect(text: String) = lang
        override suspend fun downloaded() = ready
        override suspend fun download(lang: String) {
            gate?.await()
            if (offline) throw java.io.IOException("offline")
            ready = ready + lang
        }
        override suspend fun translate(text: String, from: String, to: String): String {
            calls++
            if (broken) error("x")
            return "$to:$text"
        }
    }

    private fun TestScope.state(e: Fake, text: String = "cell", chosen: String = "ar", allowed: () -> Boolean = { true }) =
        TranslateState(text, this as CoroutineScope, e, chosen, "ar", allowed).also { advanceUntilIdle() }

    @Test fun editingTheTextUpdatesTheTranslationAfterAPause() = runTest {
        val e = Fake(); val s = state(e)
        assertEquals("ar:cell", s.out!!.text); assertEquals("en", s.from); assertTrue(s.canCopy); assertFalse(s.canRestore)
        s.editSource("cells"); s.editSource("cells a")
        advanceTimeBy(300)
        assertEquals("ar:cell", s.out!!.text); assertFalse(s.canCopy); assertTrue(s.canRestore)
        advanceUntilIdle()
        assertEquals("ar:cells a", s.out!!.text); assertEquals(2, e.calls)
        s.restore(); advanceUntilIdle()
        assertEquals("cell", s.source); assertEquals("ar:cell", s.out!!.text)
        s.editSource("  "); advanceUntilIdle()
        assertNull(s.out); assertFalse(s.canCopy); assertFalse(s.busy)
    }

    @Test fun myEditIsKeptUntilIAskAgain() = runTest {
        val s = state(Fake())
        s.editOut("خلية"); assertTrue(s.out!!.edited); assertFalse(s.outdated)
        s.editSource("cells"); advanceUntilIdle()
        assertEquals("خلية", s.out!!.text); assertTrue(s.outdated); assertTrue(s.canCopy)
        s.again(); advanceUntilIdle()
        assertEquals("ar:cells", s.out!!.text); assertFalse(s.outdated); assertEquals("خلية", s.replaced!!.text)
        s.undo()
        assertEquals("خلية", s.out!!.text); assertTrue(s.outdated); assertNull(s.replaced)
    }

    @Test fun typingInTheTranslationWinsOverARunningUpdate() = runTest {
        val s = state(Fake())
        s.editSource("cells"); s.editOut("تعديلي"); advanceUntilIdle()
        assertEquals("تعديلي", s.out!!.text); assertFalse(s.busy)
    }

    @Test fun everyLanguageKeepsItsEdit() = runTest {
        val s = state(Fake())
        s.editOut("تعديلي"); s.pickTo("fr"); advanceUntilIdle()
        assertEquals("fr:cell", s.out!!.text)
        s.pickTo("ar"); advanceUntilIdle()
        assertEquals("تعديلي", s.out!!.text)
        // لغتا النص والترجمة لا تتطابقان
        s.pickFrom("ar"); advanceUntilIdle()
        assertEquals("ar", s.from); assertEquals("en", s.to); assertEquals("en:cell", s.out!!.text)
    }

    @Test fun downloadFailureAndRetry() = runTest {
        val e = Fake(ready = setOf("en")).apply { offline = true }
        val s = state(e)
        assertEquals(TranslateState.Problem.DOWNLOAD, s.problem); assertNull(s.downloading); assertFalse(s.busy)
        e.offline = false; e.gate = CompletableDeferred()
        s.retry(); advanceUntilIdle()
        assertEquals("ar", s.downloading); assertNull(s.problem)
        e.gate!!.complete(Unit); advanceUntilIdle()
        assertNull(s.downloading); assertEquals("ar:cell", s.out!!.text)
        e.broken = true; s.editSource("x"); advanceUntilIdle()
        assertEquals(TranslateState.Problem.TRANSLATE, s.problem); assertFalse(s.canCopy)
        e.broken = false; s.retry(); advanceUntilIdle()
        assertEquals("ar:x", s.out!!.text); assertNull(s.problem)
    }

    @Test fun unknownLanguageAndPremium() = runTest {
        val e = Fake(lang = null); val s = state(e)
        assertEquals(TranslateState.Problem.NEED_LANGUAGE, s.problem)
        s.pickFrom("fr"); advanceUntilIdle()
        assertEquals("ar:cell", s.out!!.text)
        val p = state(Fake()) { false }
        assertEquals(TranslateState.Problem.PREMIUM, p.problem); assertNull(p.out)
    }

    @Test fun pickingLanguages() {
        val known = listOf("en", "ar", "fr", "de", "no", "fa", "ru")
        fun pick(t: String, vararg g: Pair<String, Float>) = Translate.pickLanguage(t, g.toList(), known)
        assertEquals("en", pick("ACE", "ro" to 0.9f)); assertEquals("en", pick("mitral valve", "it" to 0.9f))
        assertEquals("fr", pick("le traitement de la maladie", "fr" to 0.98f))
        assertEquals("no", pick("behandling av sykdommen", "nb" to 0.95f))
        assertEquals("ar", pick("علاج المرض", "ur" to 0.4f)); assertEquals("fa", pick("درمان بیماری قلبی است", "fa" to 0.95f))
        assertNull(pick("123 - 4")); assertNull(pick("Ωμέγα", "el" to 0.99f)); assertEquals("ru", pick("клетка", "ru" to 0.7f))
        // العربية كما كانت لمن يستعمل العربية أو الإنجليزية، ولبقية اللغات لغته
        assertEquals("ar", Translate.defaultTarget("ar")); assertEquals("ar", Translate.defaultTarget("en")); assertEquals("de", Translate.defaultTarget("de"))
        assertEquals("ar", Translate.targetFor("en", "ar", "ar")); assertEquals("en", Translate.targetFor("ar", "ar", "ar"))
        assertEquals("tr", Translate.targetFor("en", "en", "tr")); assertEquals("ar", Translate.targetFor("en", "en", "en"))
    }

    @Test fun languageList() {
        I18n.use(rule.activity, "en")
        val all = listOf("fr", "de", "ar", "tr")
        assertEquals(listOf("tr", "ar", "fr", "de"), languageRows(all, "tr", "", null))
        assertEquals(listOf("de"), languageRows(all, "tr", "deu", null)); assertEquals(listOf("de"), languageRows(all, null, "GERM", null))
        assertEquals(listOf("ar", "fr"), languageRows(all, null, "", setOf("ar", "fr")))
        assertTrue(languageRows(all, null, "zzz", null).isEmpty())
    }

    @Test fun windowFitsASmallScreenInGerman() {
        I18n.use(rule.activity, "de")
        val e = Fake(ready = setOf("en", "de"))
        val long = "The mitral valve lies between the left atrium and the left ventricle. ".repeat(20)
        rule.setContent {
            Box(Modifier.fillMaxSize()) {
                val scope = androidx.compose.runtime.rememberCoroutineScope()
                val s = androidx.compose.runtime.remember { TranslateState(long, scope, e, "de", "de") }
                TranslateCard(s, e) { }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("Übersetzung kopieren").assertIsDisplayed()
        val b = rule.onNodeWithText("Übersetzung kopieren").getBoundsInRoot()
        assertTrue("$b", b.bottom <= 740.dp && b.right <= 360.dp)
        rule.onNodeWithText("Übersetzt von Google", substring = true).assertExists()
        rule.onNodeWithContentDescription(L("إلى", "To")).performTextReplacement("mein Text")
        rule.onNodeWithText("mein Text").assertIsDisplayed()
        rule.onNodeWithContentDescription(L("من", "From")).performTextReplacement("short")
        rule.waitForIdle()
        rule.onNodeWithText("mein Text").assertIsDisplayed()
        rule.onNodeWithText(L("ترجم من جديد", "Translate again")).performClick()
        rule.waitForIdle()
        rule.onNodeWithText("de:short").assertIsDisplayed()
        rule.onNodeWithText(L("تراجع", "Undo")).performClick()
        rule.onNodeWithText("mein Text").assertIsDisplayed()
        rule.onNodeWithText(L("استعادة النص", "Restore text")).assertIsDisplayed()
    }
}
