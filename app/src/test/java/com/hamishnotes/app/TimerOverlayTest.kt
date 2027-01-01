package com.hamishnotes.app

import android.content.Context
import android.graphics.Rect
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** نافذة المؤقت تُقاس بالشاشة كلها، ولو كانت نافذة التطبيق ضيقة (تقسيم الشاشة). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-land-mdpi")
class TimerOverlayTest {
    @Test fun narrowAppWindowDoesNotNarrowTheScreen() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val wc = ctx.resources.configuration.javaClass.getField("windowConfiguration").get(ctx.resources.configuration)!!
        val full = Rect(0, 0, 1280, 800)
        val set = { name: String, r: Rect -> wc.javaClass.getMethod(name, Rect::class.java).invoke(wc, r) }
        set("setMaxBounds", full)
        set("setBounds", Rect(0, 0, 430, 800))
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        assertEquals("شرط الاختبار: نافذة التطبيق ضيقة", 430, wm.currentWindowMetrics.bounds.width())
        assertEquals(full, TimerOverlay.bounds(ctx))
    }
}
