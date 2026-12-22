package com.hamishnotes.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** شريط القلم بالطول: لا تغطيه نافذة التراجع، وثلاثة ألوان ظاهرة، وشريط الأقلام المفضلة بحجمه نفسه. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w864dp-h1200dp")
class PenBarLayoutTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val c = AppController
    private val undo = mutableStateOf(116)

    @Before fun setUp() {
        val f = AppController::class.java.getDeclaredField("prefs").apply { isAccessible = true }
        f.set(AppController, ApplicationProvider.getApplicationContext<android.content.Context>()
            .getSharedPreferences("pen_bar_test", 0))
        c.presets.clear()
        c.favPensOpen = false
        c.selectTool(Tool.BALLPOINT)
        c.setColor(c.penPalette[0])
    }

    private fun show() {
        rule.setContent {
            Box(Modifier.fillMaxSize().background(Color.Gray)) {
                CompositionLocalProvider(LocalOnFloatingBar provides true, LocalUndoSpace provides undo) { PenBar() }
            }
        }
        rule.waitForIdle()
    }

    private fun tag(t: String): SemanticsNodeInteraction = rule.onNodeWithTag(t, useUnmergedTree = true)
    private fun near(a: Float, b: Float) = assertEquals(a, b, 1.1f)

    @Test fun barStartsAfterTheUndoWindow_andFitsInPortrait() {
        show()
        val b = tag("penBar").getUnclippedBoundsInRoot()
        assertTrue("left ${b.left}", b.left >= 115.5.dp)
        assertTrue("right ${b.right}", b.right <= 852.5.dp)
        // كل ما في الشريط يتسع بالطول: زر الإخفاء داخله
        val hide = rule.onNodeWithContentDescription(L("إخفاء شريط الأقلام", "Hide pen bar"), useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("hide ${hide.right} bar ${b.right}", hide.right <= b.right)
    }

    @Test fun barIsCenteredWhenUndoIsHidden() {
        undo.value = 0
        show()
        val b = tag("penBar").getUnclippedBoundsInRoot()
        near(432f, (b.left + b.right).value / 2)
    }

    @Test fun favoritesBarHasTheSameSizeAsThePenBar() {
        show()
        rule.onAllNodesWithTag("favBar", useUnmergedTree = true).fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }
        rule.onNodeWithContentDescription(L("أقلامي المفضلة", "Favorite pens"), useUnmergedTree = true).performClick()
        rule.waitForIdle()
        val a = tag("penBar").getUnclippedBoundsInRoot()
        val f = tag("favBar").getUnclippedBoundsInRoot()
        near(a.left.value, f.left.value); near(a.right.value, f.right.value)
        near((a.bottom - a.top).value, (f.bottom - f.top).value)
        near(a.bottom.value + 8, f.top.value)
    }

    @Test fun saveApplyAndRemoveAFavorite() {
        c.favPensOpen = true
        show()
        val save = rule.onNodeWithContentDescription(L("حفظ القلم الحالي", "Save current pen"), useUnmergedTree = true)
        save.performClick(); save.performClick()
        rule.waitForIdle()
        assertEquals(1, c.presets.size)
        c.selectTool(Tool.HIGHLIGHTER)
        rule.waitForIdle()
        val pen = tag("favPen0")
        pen.performClick()
        rule.waitForIdle()
        assertEquals(Tool.BALLPOINT, c.tool)
        assertEquals(c.penPalette[0], c.colorFor(Tool.BALLPOINT))
        pen.performTouchInput { longClick() }
        rule.waitForIdle()
        assertTrue(c.presets.isEmpty())
    }

    @Test fun aFullListKeepsTheOldestPen() {
        repeat(12) { c.presets.add(AppController.PenPreset(Tool.PENCIL, c.penPalette[1].toArgb() + it, 1)) }
        val first = c.presets[0]
        c.addPreset()
        assertEquals(12, c.presets.size)
        assertTrue(c.presets[0] === first)
    }

    @Test fun threeColorsShow_andTheChosenOneScrollsIntoView() {
        show()
        val strip = tag("colorStrip").getUnclippedBoundsInRoot()
        near(161f, (strip.right - strip.left).value)
        fun inside(i: Int) = tag("barColor$i").getUnclippedBoundsInRoot().let { it.left >= strip.left - 1.dp && it.right <= strip.right + 1.dp }
        assertTrue(inside(0) && inside(1) && inside(2))
        assertFalse(inside(3))
        c.setColor(c.penPalette.last())
        rule.waitForIdle()
        assertTrue("chosen color is visible", inside(c.penPalette.lastIndex))
        assertFalse(inside(0))
    }

    @Test fun darkInkStaysVisibleOnTheDarkBar() {
        assertEquals(Color(0xFFF2F2F2), inkOnBar(Color.Black, light = false))
        assertEquals(Color.Black, inkOnBar(Color.Black, light = true))
        assertEquals(Color(0xFF1565C0), inkOnBar(Color(0xFF1565C0), light = false))
        assertEquals(Color(0xFF9AA3B2), inkOnBar(Color.White, light = true))
    }
}
