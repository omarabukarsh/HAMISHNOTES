package com.hamishnotes.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** ضغطة على الرقم غير المؤكد تزيل خطه وحده، والضغطة بجانبه تفتح قائمة الجزء كالمعتاد. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h800dp")
class DoubtTapTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private lateinit var s: DocSession
    private val d = RichText.DOUBT

    @Before
    fun setUp() {
        s = DocSession(DocEntry("t", "t", DocType.PDF, "t.pdf", 0, 1, 0, 0, false, 0))
        for ((k, t) in listOf("Test | Range | Value\nPotassium | 3.5 - 5.1 | ${d}4.1\nSodium | 135 - 145 | 139", "${d}81 mg of aspirin every day").withIndex())
            s.addImageMark(TextMark("d$k", 0, listOf(MarkRect(0.1f, 0.2f + k * 0.3f, 0.9f, 0.4f + k * 0.3f)), Color.Yellow, t, 1L + k))
        rule.setContent {
            Column {
                for (b in Summary.view(s.allMarks(), true, s.summaryEdits)) BlockView(s, b, emptyList(), false, false, -1, {}, {}, {}, {}, {}, {}, {})
            }
        }
    }

    private fun left() = s.allMarks().map { m -> m.text.count { it == d } }
    private fun menus() = rule.onAllNodesWithText(L("تعديل النص", "Edit text")).fetchSemanticsNodes().size

    @Test
    fun tapOnTheNumberInATableClearsOnlyItsLine() {
        rule.onNodeWithText("4.1", useUnmergedTree = true).performTouchInput { click(center) }
        rule.waitForIdle()
        assertEquals(listOf(0, 1), left())
        assertEquals(0, menus())
        rule.runOnUiThread { s.undo() }
        assertEquals(listOf(1, 1), left())
    }

    @Test
    fun tapBesideTheNumberOpensTheMenu() {
        rule.onNodeWithText("139", useUnmergedTree = true).performTouchInput { click(center) }
        rule.waitForIdle()
        assertEquals(listOf(1, 1), left())
        assertEquals(1, menus())
    }

    @Test
    fun tapOnTheNumberInAParagraph() {
        rule.onNodeWithText("81 mg of aspirin every day", useUnmergedTree = true).performTouchInput { click(Offset(6f, centerY)) }
        rule.waitForIdle()
        assertEquals(listOf(1, 0), left())
        assertEquals(0, menus())
    }
}
