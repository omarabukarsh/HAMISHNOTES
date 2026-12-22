package com.hamishnotes.app

import android.Manifest
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** تسجيل فعلي من زر الميكروفون إلى الاستماع والحذف، بلقطات في الوضعين وباللغتين. */
@RunWith(AndroidJUnit4::class)
class RecordingDeviceTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val c = AppController
    private val dir get() = File(DeviceFiles.reportDir(), "recording").apply { mkdirs() }
    private val english = I18n.english
    private val theme = ThemeState.theme
    private var opened: String? = null

    @Before
    fun grant() {
        InstrumentationRegistry.getInstrumentation().uiAutomation
            .apply {
                grantRuntimePermission(DeviceFiles.target.packageName, Manifest.permission.RECORD_AUDIO)
                grantRuntimePermission(DeviceFiles.target.packageName, Manifest.permission.POST_NOTIFICATIONS)
            }
    }

    @After
    fun remove() {
        rule.runOnUiThread {
            AudioNotes.stop()
            AudioNotes.stopPlayback()
            c.stopPomodoro()
            Premium.endTest()
            I18n.english = english
            ThemeState.theme = theme
            c.library.firstOrNull { it.id == opened }?.let { c.delete(it) }
        }
    }

    private fun shots(name: String) {
        for (en in listOf(false, true)) for (t in listOf(AppTheme.LIGHT, AppTheme.NAVY)) {
            rule.runOnUiThread { I18n.english = en; ThemeState.theme = t }
            rule.waitForIdle()
            SystemClock.sleep(900)
            InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()?.let { b ->
                File(dir, "$name-${if (en) "en" else "ar"}-${if (t == AppTheme.LIGHT) "light" else "dark"}.png")
                    .outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        rule.runOnUiThread { I18n.english = true; ThemeState.theme = AppTheme.LIGHT }
        rule.waitForIdle()
    }

    private fun open(): DocSession {
        // التسجيل من مزايا Premium، والمجاني لا يتسع لملف رابع بعد الاختبارات الأخرى
        rule.runOnUiThread { c.skipLogin(); Premium.activateTest(); I18n.english = true }
        rule.waitUntil(20_000) { c.libraryLoaded }
        val f = File(DeviceFiles.target.cacheDir, "recording.pdf").also { DeviceFiles.pdf().copyTo(it, overwrite = true) }
        val before = rule.runOnUiThread { c.library.map { it.id }.toSet() }
        rule.runOnUiThread { c.importDocuments(listOf(Uri.fromFile(f))) }
        rule.waitUntil(30_000) { c.library.any { it.id !in before } }
        val id = rule.runOnUiThread { c.library.first { it.id !in before }.id }
        opened = id
        rule.runOnUiThread { c.openDocument(id) }
        rule.waitUntil(30_000) { c.tabs.firstOrNull { it.id == id }?.status is SessionStatus.Ready }
        return rule.runOnUiThread { c.tabs.first { it.id == id } }
    }

    private fun waitText(t: String) = rule.waitUntil(10_000) { rule.onAllNodesWithText(t).fetchSemanticsNodes().isNotEmpty() }
    private fun waitIcon(t: String) = rule.waitUntil(10_000) { rule.onAllNodesWithContentDescription(t).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun recordFoldStopListenDelete() {
        val s = open()
        rule.runOnUiThread { c.insertBarOpen = true }
        waitIcon("Lecture recording")
        assertFalse(c.recordNoticeSeen)
        // أول مرة: التنبيه، ثم التسجيل مباشرة
        rule.onNodeWithContentDescription("Lecture recording").performScrollTo().performClick()
        waitText("Start recording")
        assertNull(AudioNotes.recordingDoc)
        shots("1-notice")
        rule.onNodeWithText("Start recording").performClick()
        waitText("Stop & save")
        assertEquals(s.id, AudioNotes.recordingDoc)
        assertTrue(c.recordNoticeSeen)
        SystemClock.sleep(2500)
        shots("2-recording")
        File(dir, "levels.txt").writeText(rule.runOnUiThread { AudioNotes.levels.joinToString() })

        // مع المؤقت: لا تغطي إحداهما الأخرى
        rule.runOnUiThread { c.askNotifications = null; c.setPomoOption("pomo_overlay", false); c.startPomodoro() }
        shots("3-with-timer")
        rule.runOnUiThread { c.stopPomodoro() }

        // الطي والفتح بالضغط
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Collapse recording window").performClick()
        waitIcon("Open recording window")
        shots("4-folded")
        rule.onNodeWithContentDescription("Open recording window").performTouchInput { down(center); up() }
        waitText("Stop & save")

        // السحب إلى أسفل
        val box = rule.onNodeWithText("Recording").fetchSemanticsNode().boundsInRoot
        rule.onRoot().performTouchInput { down(box.center) }
        for (k in 1..15) {
            rule.onRoot().performTouchInput { moveTo(box.center + Offset(0f, 25f * k)) }
            rule.waitForIdle()
        }
        rule.onRoot().performTouchInput { up() }
        rule.waitForIdle()
        val moved = rule.onNodeWithText("Recording").fetchSemanticsNode().boundsInRoot.top - box.top
        assertTrue("moved=$moved", moved > 200f)
        assertFalse(RecordingWindowState.collapsed)

        // في المكتبة: تبقى ظاهرة باسم المستند
        rule.runOnUiThread { RecordingWindowState.pos = null; c.activate(null) }
        waitText("Stop & save")
        shots("5-library")
        rule.runOnUiThread { c.activate(s.id) }
        waitText("Stop & save")
        rule.onNodeWithText("Stop & save").performClick()
        rule.waitUntil(5_000) { AudioNotes.recordingDoc == null }
        val rec = rule.runOnUiThread { AudioNotes.list(s.id) }.single()
        assertTrue("${rec.durationMs}", rec.durationMs > 2000)

        // الثانية بلا تنبيه
        rule.runOnUiThread { c.insertBarOpen = true }
        waitIcon("Lecture recording")
        rule.onNodeWithContentDescription("Lecture recording").performScrollTo().performClick()
        waitText("Stop & save")
        rule.onNodeWithText("Stop & save").performClick()

        // الاستماع
        rule.runOnUiThread { AudioNotes.play(rec, 0L) }
        waitIcon("Pause")
        rule.onNodeWithContentDescription("Pause").performClick()
        waitIcon("Resume")
        shots("6-listening")
        rule.onNodeWithContentDescription("Stop listening").performClick()
        assertNull(AudioNotes.playing)
    }

    private fun shell(cmd: String) {
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd).use { fd ->
            java.io.FileInputStream(fd.fileDescriptor).use { it.readBytes() }
        }
    }

    /** مقاس جهاز لوحي بالعرض: النافذة تحت شريط القلم، ومع المؤقت تحته. */
    @Test
    fun tabletShots() {
        try {
            shell("wm size 2000x1314")
            shell("wm density 240")
            SystemClock.sleep(3000)
            val s = open()
            rule.runOnUiThread { RecordingWindowState.pos = null; RecordingWindowState.collapsed = false; AudioNotes.start(s.id) }
            waitText("Stop & save")
            SystemClock.sleep(2000)
            shots("7-tablet-recording")
            rule.runOnUiThread { c.setPomoOption("pomo_overlay", false); c.startPomodoro() }
            shots("8-tablet-timer")
            rule.runOnUiThread { c.stopPomodoro(); AudioNotes.stop() }
            val rec = rule.runOnUiThread { AudioNotes.list(s.id) }.single()
            rule.runOnUiThread { AudioNotes.play(rec, 0L); AudioNotes.togglePause() }
            shots("9-tablet-listening")
        } finally {
            shell("wm size 1080x2280")
            shell("wm density 420")
            SystemClock.sleep(2000)
        }
    }
}
