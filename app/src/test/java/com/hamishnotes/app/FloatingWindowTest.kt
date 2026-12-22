package com.hamishnotes.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** النافذة العائمة المشتركة (المؤقت والتسجيل): سحب والتصاق وطيّ، ومتى تظهر نافذة التسجيل. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h1000dp-mdpi")
class FloatingWindowTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private class State : FloatingWindowState {
        override var pos by mutableStateOf<Offset?>(null)
        override var collapsed by mutableStateOf(false)
    }

    private val st = State()

    private fun show() {
        rule.setContent {
            Box(Modifier.fillMaxSize()) {
                FloatingWindow(
                    st, Color.Red,
                    start = { area, w -> Offset(area.width - w.width - 16.dp.toPx(), 72.dp.toPx()) },
                    chip = { Box(Modifier.size(100.dp, 40.dp).testTag("chip")) },
                    panel = { Box(Modifier.size(290.dp, 150.dp).testTag("panel")) }
                )
            }
        }
        rule.waitForIdle()
    }

    /** يسحب خطوة خطوة، والنافذة تلحق الإصبع بين الخطوات كما على الجهاز. */
    private fun drag(dx: Float, dy: Float, tag: String = "panel") {
        val b = rule.onNodeWithTag(tag).getUnclippedBoundsInRoot()
        val from = Offset((b.left.value + b.right.value) / 2f, b.top.value + 20f)
        rule.onRoot().performTouchInput { down(from) }
        for (k in 1..20) {
            rule.onRoot().performTouchInput { moveTo(from + Offset(dx, dy) * (k / 20f)) }
            rule.waitForIdle()
        }
        rule.onRoot().performTouchInput { up() }
        rule.waitForIdle()
    }

    private fun left(tag: String) = rule.onNodeWithTag(tag).getUnclippedBoundsInRoot().left.value
    private fun top(tag: String) = rule.onNodeWithTag(tag).getUnclippedBoundsInRoot().top.value

    @Test fun startsInItsPlaceAndSnapsToTheNearestSide() {
        show()
        assertEquals(494f, left("panel"), 1f)
        assertEquals(72f, top("panel"), 1f)
        drag(-350f, 200f)
        assertEquals(16f, left("panel"), 1f)
        assertFalse(st.collapsed)
    }

    /** السحبة الثانية تبدأ من مكان النافذة الآن، لا من مكانها الأول. */
    @Test fun secondDragContinuesFromWhereItIs() {
        show()
        drag(-20f, 300f)
        val y = top("panel")
        assertTrue("y=$y", y > 320f)
        drag(-20f, 100f)
        assertTrue("y=${top("panel")} بعد $y", top("panel") > y + 60f)
    }

    @Test fun touchingTheEdgeFoldsAndTheChipStaysInside() {
        show()
        drag(150f, 100f)
        assertTrue(st.collapsed)
        assertEquals(700f, left("chip"), 1f)
        rule.runOnIdle { st.collapsed = false }
        rule.waitForIdle()
        assertEquals(510f, left("panel"), 1f)
    }

    @Test fun recordingWindowShowsOnceInSplitView() {
        assertFalse(showsRecording("a", null, "a", null))
        assertTrue(showsRecording("a", "x", "a", null))
        // مستند التسجيل ظاهر: فيه وحده
        assertTrue(showsRecording("b", "b", "a", "b"))
        assertFalse(showsRecording("a", "b", "a", "b"))
        // مستند التسجيل غير ظاهر: في الأول وحده
        assertTrue(showsRecording("a", "x", "a", "b"))
        assertFalse(showsRecording("b", "x", "a", "b"))
    }

    @Test fun soundLevelCoversQuietAndLoud() {
        assertEquals(0f, soundLevel(0), 0f)
        assertEquals(1f, soundLevel(32767), 0.001f)
        assertTrue(soundLevel(330) in 0.1f..0.3f)
        assertTrue(soundLevel(3300) in 0.5f..0.7f)
    }
}
