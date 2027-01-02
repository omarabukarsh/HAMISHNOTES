package com.hamishnotes.app

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** تقييم البطاقات (صعب/جيد/سهل) في الصفحة والويدجت، وتصميم الويدجت الثابت لكل مقاس. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1000dp-h800dp")
class CardRateTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    // سياق التطبيق نفسه الذي تحفظ به الصفحة (يبقى بين اختبارات الصف)
    private val ctx: Context get() = AppController.appContext
    private val c = AppController

    @Before fun setUp() {
        c.initialize(rule.activity.applicationContext)
        val end = System.currentTimeMillis() + 10_000
        while (!c.libraryLoaded && System.currentTimeMillis() < end) { shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(5) }
        I18n.use(ctx, "en")
        clear()
        CardDeck.addLooseManyIds(listOf("Q1" to "A1", "Q2" to "A2", "Q3" to "A3"), "")
    }

    private fun clear() {
        CardDeck.removeLooseIds(CardDeck.loose.map { it.card.id }.toSet())
        WidgetData.prefs(ctx).edit().remove("wg_rev_done").remove("wg_rev_day").remove("wg_rev_id").remove("wg_rev_show").remove("wg_marks").commit()
        runBlocking { WidgetData.saveSrs(ctx, emptyMap()) }
    }

    @After fun back() { clear(); I18n.use(ctx, "ar") }

    private fun SemanticsNodeInteraction.press() { performSemanticsAction(SemanticsActions.OnClick); settle() }
    private fun settle() = repeat(25) { rule.waitForIdle(); rule.mainClock.advanceTimeBy(50); Thread.sleep(8) }
    private fun id(q: String) = CardDeck.loose.first { it.card.front == q }.card.id
    private fun hard(q: String) = runBlocking { CardDeck.collect(null) }.first { it.card.front == q }.starred
    private fun gone(t: String) = rule.onAllNodesWithText(t).fetchSemanticsNodes().isEmpty()

    @Test fun ratingShowsAfterFlipAndMovesOn() {
        rule.setContent { MyNotesTheme { CardsScreen(CardPlace.All) {} } }
        settle()
        assertTrue("لا أزرار قبل القلب", gone("Hard") && gone("Good") && gone("Easy"))
        val first = listOf("Q1", "Q2", "Q3").first { !gone(it) }
        rule.onNodeWithText(first).press()
        rule.onNodeWithText("Hard").press()
        assertTrue(hard(first))
        assertEquals(1, WidgetData.srs(ctx)[id(first)]!!.interval)
        assertEquals(1, WidgetData.reviewedToday(ctx))
        assertTrue("البطاقة التالية غير مقلوبة", gone("Hard"))
        rule.onNodeWithText("2 / 3").assertExists()
    }

    @Test fun easyTakesCardOutOfHard() {
        runBlocking { CardDeck.collect(null).forEach { CardDeck.toggleStar(it) } }
        rule.setContent { MyNotesTheme { CardsScreen(CardPlace.Hard) {} } }
        settle()
        val first = listOf("Q1", "Q2", "Q3").first { !gone(it) }
        rule.onNodeWithText(first).press()
        rule.onNodeWithText("Easy").press()
        assertFalse(hard(first))
        assertEquals(3, WidgetData.srs(ctx)[id(first)]!!.interval)
        rule.onNodeWithText("1 / 2").assertExists()
    }

    @Test @Config(sdk = [34], qualifiers = "w800dp-h380dp") fun longAnswerScrollsWithoutFlipping() {
        CardDeck.removeLooseIds(CardDeck.loose.map { it.card.id }.toSet())
        CardDeck.addLooseManyIds(listOf("Q1" to "Long answer\n".repeat(60)), "")
        rule.setContent { MyNotesTheme { CardsScreen(CardPlace.All) {} } }
        settle()
        rule.onNodeWithText("Q1").press()
        fun range() = rule.onNode(androidx.compose.ui.test.hasScrollAction() and androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasText("Long answer", substring = true)) and
            androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange), useUnmergedTree = true)
            .fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange]
        val hint = rule.onNodeWithText("Tap to flip back", useUnmergedTree = true)
        assertTrue("النص أطول من مساحته", range().maxValue() > 0f)
        // السحب من العبارة السفلية نفسها
        hint.performTouchInput { down(center); repeat(8) { moveBy(androidx.compose.ui.geometry.Offset(0f, -12f)) }; up() }
        settle()
        hint.assertExists()
        assertTrue("يُمرَّر النص: ${range().value()} من ${range().maxValue()}", range().value() > 0f)
        rule.onNodeWithText("Good").assertExists()
    }

    @Test fun widgetRatingIsShared() = runBlocking {
        val q = id("Q2")
        WidgetData.prefs(ctx).edit().putString("wg_rev_id", q).putBoolean("wg_rev_show", true).commit()
        CardReview.rate(ctx, q, 1)
        CardReview.keepMark(ctx, q, true)
        assertEquals(null, WidgetData.prefs(ctx).getString("wg_rev_id", null))
        assertFalse("تخرج من مستحقة اليوم", WidgetData.due(ctx).any { it.card.id == q })
        CardReview.applyMarks(ctx, CardDeck.collect(null))
        assertTrue(hard("Q2"))
        // تقييم بطاقة ليست مستحقة لا يزيد عدّاد اليوم
        CardReview.rate(ctx, q, 3)
        assertEquals(1, WidgetData.reviewedToday(ctx))
    }

    @Test fun eachSizeHasItsDesign() {
        fun face(w: Int, h: Int) = boardFor(w.toFloat(), h.toFloat()).board.face
        // التابلت ثم الهاتف
        assertEquals(listOf(Face.S, Face.W, Face.T, Face.L, Face.XL), listOf(125 to 89, 255 to 89, 125 to 186, 255 to 186, 255 to 280).map { face(it.first, it.second) })
        assertEquals(listOf(Face.S, Face.W, Face.T, Face.L, Face.XL), listOf(174 to 92, 358 to 92, 174 to 196, 358 to 196, 358 to 300).map { face(it.first, it.second) })
        // أجهزة بخانات أخرى قريبة، ولا يخرج التصميم عن مساحته أبدًا
        assertEquals(listOf(Face.S, Face.W, Face.T, Face.L), listOf(150 to 80, 330 to 85, 160 to 180, 330 to 180).map { face(it.first, it.second) })
        for (w in 80..700 step 10) for (h in 50..520 step 10) boardFor(w.toFloat(), h.toFloat()).let { assertTrue(it.board.w * it.k <= w + .1f && it.board.h * it.k <= h + .1f) }
    }
}
