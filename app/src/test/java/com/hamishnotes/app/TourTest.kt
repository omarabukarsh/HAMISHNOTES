package com.hamishnotes.app

import android.content.Context
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** جولة أول تشغيل، وعناوين قائمة الأدوات، وبحث «عرض مستند بجانبه». */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TourTest {
    private val prefs get() = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("tour_test", 0)

    @After fun back() = AppTour.skip()

    @Test fun someoneWhoAlreadyUsesTheAppSeesNoTour() {
        AppTour.load(prefs)
        assertEquals(AppTour.Stage.NONE, AppTour.stage)
    }

    @Test fun twoStages_andTheSecondWaitsAfterARestart() {
        AppTour.load(prefs)
        AppTour.begin()
        assertEquals(-1, AppTour.step)
        AppTour.next(1); assertEquals(0, AppTour.step)
        AppTour.next(2); assertEquals(1, AppTour.step)
        AppTour.next(2)
        assertEquals(AppTour.Stage.DOCUMENT, AppTour.stage)
        AppTour.load(prefs)
        assertEquals(AppTour.Stage.DOCUMENT, AppTour.stage); assertEquals(0, AppTour.step)
        AppTour.next(4); AppTour.back(); assertEquals(0, AppTour.step)
        repeat(4) { AppTour.next(4) }
        AppTour.load(prefs)
        assertEquals(AppTour.Stage.NONE, AppTour.stage)
    }

    @Test fun skippingEndsItForGood() {
        AppTour.load(prefs); AppTour.begin(); AppTour.skip(); AppTour.load(prefs)
        assertEquals(AppTour.Stage.NONE, AppTour.stage)
    }

    @Test fun cardNeverLeavesTheScreenNorCoversTheSpot() {
        for (screen in listOf(IntSize(1280, 800), IntSize(800, 1280), IntSize(390, 800))) {
            val card = IntSize(minOf(344, screen.width - 28), 170)
            val w = screen.width.toFloat(); val h = screen.height.toFloat()
            for (spot in listOf(Rect(w - 150, 20f, w - 30, 70f), Rect(10f, h * 0.4f, 200f, h * 0.6f), Rect(10f, h - 90, w - 10, h - 20), Rect(4f, 4f, w - 4, 60f))) {
                val p = placeTour(screen, card, spot, 18, 14)
                val r = Rect(p.x.toFloat(), p.y.toFloat(), p.x + card.width.toFloat(), p.y + card.height.toFloat())
                assertTrue("$screen $spot $r", r.left >= 0 && r.top >= 0 && r.right <= w && r.bottom <= h)
                assertTrue("$screen $spot covers", !r.overlaps(spot))
            }
        }
    }

    @Test fun toolListHasThreeHeadingsInOrder() {
        val all = ToolCatalog.tour
        assertEquals(33, all.size)
        assertEquals(listOf(0, 5, 26), all.indices.filter { ToolCatalog.headingAt(it) != null })
        assertTrue(all.none { it.id in listOf("zoom", "snap", "nosummary") })
        assertTrue(all.take(5).all { it.essential } && all.drop(5).none { it.essential })
        assertNull(ToolCatalog.headingAt(1))
    }

    @Test fun splitSearchByNameOrTopic_newestFirst_withoutLockedOrCurrent() {
        fun d(id: String, name: String, at: Long, folder: String = "", locked: Boolean = false) =
            DocEntry(id, name, DocType.PDF, "$id.pdf", 0, 1, 0L, at, false, 0, folder = folder, locked = locked)
        val lib = listOf(d("1", "Heart notes", 1, "Anatomy"), d("2", "Drugs", 3, "Pharmacology"), d("3", "Heart drugs", 2), d("4", "Heart secret", 9, locked = true), d("5", "Open", 8))
        assertEquals(listOf("2", "3", "1"), splitChoices(lib, "5", " ").map { it.id })
        assertEquals(listOf("3", "1"), splitChoices(lib, "5", "HEART").map { it.id })
        assertEquals(listOf("1"), splitChoices(lib, "5", "anat").map { it.id })
        assertEquals(listOf("1"), splitChoices(lib, "5", "notes anat").map { it.id })
        assertTrue(splitChoices(lib, "5", "zzz").isEmpty())
    }
}
