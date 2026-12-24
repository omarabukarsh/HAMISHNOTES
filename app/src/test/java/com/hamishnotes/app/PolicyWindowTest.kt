package com.hamishnotes.app

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** نافذة السياسات: لا يضيع سطر من النص عند تقسيمه، ونص التطبيق هو نص PRIVACY_POLICY.md وTERMS.md نفسه. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w864dp-h1200dp")
class PolicyWindowTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    /** حروف النص وأرقامه فقط، دون علامات التنسيق والمسافات وحالة الأحرف. */
    private fun bare(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    private fun shown(d: PolicyDoc) = bare(
        d.updated + (listOfNotNull(d.summary) + d.sections).joinToString("") { s ->
            s.number + s.title + s.lines.joinToString("") { (it.label ?: "") + it.text }
        }
    )

    private fun fromMd(file: String): List<String> = File("../$file").readText().split("\n---\n").map { half ->
        bare(half.lines().filterNot { it.startsWith("# ") || it.startsWith("App:") || it.startsWith("التطبيق:") || it.startsWith("Web version:") || it.startsWith("النسخة على الويب:") }
            .joinToString("\n"))
    }

    @Test fun everyLineInArabic() = checkText()

    @Test fun everyLineOfThePublishedPoliciesIsInTheWindow_english() {
        I18n.use(androidx.test.core.app.ApplicationProvider.getApplicationContext(), "en")
        try { checkText() } finally { I18n.use(androidx.test.core.app.ApplicationProvider.getApplicationContext(), "ar") }
    }

    private fun checkText() {
        val p = parsePolicy(privacyText()); val t = parsePolicy(termsText())
        assertEquals(12, p.sections.size)
        assertTrue(p.summary!!.lines.size == 4)
        assertEquals(15, t.sections.size)
        assertTrue("privacy text", shown(p) in fromMd("PRIVACY_POLICY.md"))
        assertTrue("terms text", shown(t) in fromMd("TERMS.md"))
        assertTrue(("24" in p.updated) && ("24" in t.updated))
        assertEquals("2026-12-24", PolicyNotice.VERSION)
        (p.sections + t.sections).forEach { assertTrue(it.title, it.lines.isNotEmpty()) }
        // لا تظهر علامات تنسيق خام
        assertTrue((p.sections + t.sections).flatMap { it.lines }.none { "**" in it.text || "**" in (it.label ?: "") })
    }

    @Test fun everyComponentKeepsItsLicense() {
        assertEquals(28, ossItems.size)
        assertEquals(OssItem.Kind.entries.toSet(), ossItems.map { it.kind }.toSet())
        assertEquals(2, ossItems.count { it.kind == OssItem.Kind.MODEL })
        ossItems.mapNotNull { it.asset }.forEach { assertTrue(it, File("src/main/assets/licenses/$it").length() > 200) }
        assertEquals("Google", ossItems.single { it.asset == null }.badge)
    }

    @Test fun sectionsOpenAndTabsSwitch() {
        rule.setContent { PolicyWindow(PolicyTab.PRIVACY) {} }
        rule.waitForIdle()
        val p = parsePolicy(privacyText())
        rule.onNodeWithText(p.summary!!.title).assertIsDisplayed()
        val first = p.sections[0]
        rule.onNodeWithText(first.lines[0].text).assertDoesNotExist()
        rule.onNodeWithText(first.title).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(first.lines[0].text).assertExists()
        rule.onNodeWithText(L("الشروط", "Terms")).performClick()
        rule.waitForIdle()
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(parsePolicy(termsText()).sections.last().title))
        rule.onNodeWithText(L("التراخيص", "Licenses")).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(L("تراخيص المكتبات المفتوحة", "Open-source licenses")).assertIsDisplayed()
        rule.onNodeWithText("OpenCV").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Apache License 2.0").assertExists()
    }

    @Test @Config(sdk = [34], qualifiers = "w360dp-h640dp")
    fun opensOnASmallPhone() {
        rule.setContent { TermsDialog {} }
        rule.waitForIdle()
        rule.onNodeWithText(parsePolicy(termsText()).sections[0].title).assertIsDisplayed()
        rule.onNodeWithText(L("التراخيص", "Licenses")).assertIsDisplayed()
    }
}
