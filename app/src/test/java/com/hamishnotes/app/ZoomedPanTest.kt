package com.hamishnotes.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** الصفحة المكبّرة: السحب لليسار يعمل فورًا حتى لو كانت الصفحات تنزلق بعد سحب سريع. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h1000dp")
class ZoomedPanTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val list = LazyListState()
    private var panned = 0f
    /** الصفحة تمسك الإصبع كما يحدث عند سحب صورة. */
    private var grabs = false

    @Before
    fun setUp() {
        val touch = PageTouch()
        rule.setContent {
            Box(
                Modifier.fillMaxSize().testTag("area").zoomAndPan(
                    zoomed = { true }, busy = { false }, gliding = { list.isScrollInProgress }, touch = touch,
                    onPinch = { _, _, _ -> }, onPinchEnd = {}, onPanX = { panned += it }
                )
            ) {
                LazyColumn(state = list, modifier = Modifier.fillMaxSize()) {
                    items(40) {
                        Box(Modifier.watchPageTouch(touch)) {
                            Box(Modifier.fillMaxWidth().height(900.dp).pointerInput(Unit) {
                                awaitEachGesture {
                                    val d = awaitFirstDown(requireUnconsumed = false)
                                    if (!grabs) return@awaitEachGesture
                                    d.consume()
                                    while (true) {
                                        val ch = awaitPointerEvent().changes.first()
                                        if (!ch.pressed) break
                                        if ((ch.position - d.position).getDistance() >= viewConfiguration.touchSlop) ch.consume()
                                    }
                                }
                            })
                        }
                    }
                }
            }
        }
    }

    /** سحب سريع للأعلى ثم إفلات، والصفحات ما زالت تنزلق. */
    private fun flick() {
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("area").performTouchInput {
            down(Offset(400f, 800f))
            repeat(6) { moveBy(Offset(0f, -90f), 10) }
            up()
        }
        rule.mainClock.advanceTimeBy(64)
        assertTrue("الصفحات تنزلق", list.isScrollInProgress)
    }

    private fun left() {
        rule.onNodeWithTag("area").performTouchInput {
            down(Offset(600f, 500f))
            repeat(10) { moveBy(Offset(-30f, 0f), 16) }
            up()
        }
        rule.mainClock.advanceTimeBy(64)
    }

    @Test
    fun leftDragWorksWhenStill() {
        left()
        assertTrue("$panned", panned < -200f)
    }

    @Test
    fun leftDragWorksWhilePagesGlide() {
        flick()
        panned = 0f
        left()
        assertTrue("$panned", panned < -200f)
    }

    @Test
    fun draggingAnImageDoesNotMoveThePage() {
        grabs = true
        left()
        assertEquals(0f, panned, 0.01f)
    }

    @Test
    fun draggingAnImageWhilePagesGlideDoesNotMoveThePage() {
        flick()
        panned = 0f
        grabs = true
        left()
        assertEquals(0f, panned, 0.01f)
    }
}
