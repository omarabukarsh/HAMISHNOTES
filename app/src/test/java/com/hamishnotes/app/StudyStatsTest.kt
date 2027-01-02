package com.hamishnotes.app

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** إحصاءات الدراسة: الحساب، وفترات المؤقت وتعديلها، وعدّ الوقت والجهاز نائم، وصفحة الشهر. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-xhdpi")
class StudyStatsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val c = AppController
    private val min = 60_000L
    private val day: LocalDate = LocalDate.of(2026, 3, 10)

    private fun put(name: String, v: Any?) = c::class.java.getDeclaredField(name).run { isAccessible = true; set(c, v) }
    private fun lang(l: String) = I18n::class.java.getDeclaredMethod("setLang", String::class.java).run { isAccessible = true; invoke(I18n, l) }
    @Suppress("UNCHECKED_CAST")
    private fun premium(on: Boolean) {
        (Premium::class.java.getDeclaredField("active\$delegate").apply { isAccessible = true }.get(Premium) as androidx.compose.runtime.MutableState<Boolean>).value = on
    }

    private fun doc(id: String, folder: String) = DocEntry(id, id, DocType.PDF, "$id.pdf", 0, 1, 0L, 1000L, false, 0, folder = folder)
    private fun at(d: LocalDate, h: Int, m: Int = 0) = d.atTime(h, m).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Before
    fun setUp() {
        val ctx = rule.activity.applicationContext
        put("appContext", ctx); put("repo", LibraryRepository(ctx)); put("prefs", ctx.getSharedPreferences("stats", 0))
        clear()
        c.folders.addAll(listOf("PH", "PT"))
        c.library.addAll(listOf(doc("a", "PH"), doc("b", "PH/Week 1"), doc("x", "PT"), doc("loose", "")))
        c::class.java.getDeclaredMethod("setLibraryLoaded", Boolean::class.java).run { isAccessible = true; invoke(c, true) }
        // اختبار سابق ربما ترك مستندًا مفتوحًا
        put("focusTo", 0L)
        @Suppress("UNCHECKED_CAST")
        (c::class.java.getDeclaredField("activeId\$delegate").apply { isAccessible = true }.get(c) as androidx.compose.runtime.MutableState<Any?>).value = null
        c.setPomodoro(25, 5); c.setGoal(60)
        premium(true); lang("en")
    }

    @After
    fun tearDown() { clear(); premium(false); lang("ar") }

    private fun clear() {
        c.stopPomodoro(); c.statsOpen = false
        c.library.clear(); c.folders.clear(); c.sections.clear(); c.tabs.clear(); c.stats.clear(); c.periods.clear(); c.examDates.clear()
        c.libraryFolder = null; c.libraryFilter = LibraryFilter.ALL; c.allLooseOnly = true; c.subjectShowAll = false
    }

    private fun log() = StudyLog(c.stats.toMap(), c.library.toList(), 25)

    // ---------- الحساب ----------

    @Test fun aDayIsSplitByTopic() {
        c.stats["$day"] = 100 * min; c.stats["$day|a"] = 20 * min; c.stats["$day|b"] = 10 * min
        c.stats["focus|$day|PT"] = 50 * min; c.stats["pomo|$day"] = 2
        val r = log().report(day, 60 * min)
        assertEquals(listOf("PT", "PH", ""), r.topics.map { it.subject })
        assertEquals(listOf(50 * min, 30 * min, 20 * min), r.topics.map { it.total })   // الأخير وقت مستند حُذف
        assertEquals(listOf("a" to 20 * min, "b" to 10 * min), r.topics[1].docs)
        assertEquals(50 * min, r.focus); assertEquals(2L, r.sessions); assertEquals(2, r.files)
        assertEquals(1, r.goalDays); assertEquals(1, r.studyDays)
    }

    @Test fun severalDaysAddUpAndCountAFileOnce() {
        val d2 = day.plusDays(3)
        c.stats["$day"] = 30 * min; c.stats["$day|a"] = 30 * min
        c.stats["$d2"] = 90 * min; c.stats["$d2|a"] = 90 * min
        val r = log().report(listOf(day, day.plusDays(1), d2), 60 * min)
        assertEquals(120 * min, r.total); assertEquals(60 * min, r.average)
        assertEquals(1, r.files); assertEquals(2, r.studyDays); assertEquals(1, r.goalDays)
    }

    @Test fun hoursJoinReadingAndTimer() {
        c.stats["hour|$day|9|a"] = 12 * min; c.stats["$day|a"] = 12 * min
        val h = log().hours(day, listOf(FocusPeriod(at(day, 9, 50), at(day, 10, 20), "PT"), FocusPeriod(at(day, 23, 30), at(day.plusDays(1), 1), "PH")))
        assertEquals(listOf("PH" to 12 * min, "PT" to 10 * min), h[9].topics)
        assertEquals(listOf("a" to 12 * min), h[9].docs)
        assertEquals(20 * min, h[10].total); assertEquals(30 * min, h[23].total)
        assertEquals(0L, h[0].total)
        val next = log().hours(day.plusDays(1), listOf(FocusPeriod(at(day, 23, 30), at(day.plusDays(1), 1), "PH")))
        assertEquals(60 * min, next[0].total)
        // وقت الساعات لا يُحسب مرة ثانية في اليوم
        assertEquals(1, log().report(day, 60 * min).files)
    }

    @Test fun graphShowsAtLeastEightHours() {
        fun range(vararg used: Int) = hourRange((0..23).map { HourUse(it, if (it in used) listOf("" to 5 * min) else emptyList(), emptyList()) })
        assertEquals(16..23, range(20, 23)); assertEquals(0..7, range(1)); assertEquals(6..22, range(6, 22)); assertEquals(8, range(12).count())
    }

    @Test fun smallRingPartsNeverTouchTheirNeighbours() {
        for (shares in listOf(listOf(.97f, .03f), listOf(.9f, .05f, .03f, .02f), List(40) { 1f / 40 })) {
            val s = ringSweeps(shares, 18f)
            assertEquals(360f, s.sum(), 0.1f)
            assertTrue("$s", s.all { it >= minOf(18f, 360f / shares.size) - 0.01f })
        }
        assertEquals(216f, ringSweeps(listOf(.6f, .4f), 18f)[0], 0.01f)
    }

    @Test fun readingIsSavedWithItsHour() {
        c::class.java.getDeclaredMethod("addStudy", String::class.java, Long::class.java).run { isAccessible = true; invoke(c, "a", 5 * min) }
        val today = LocalDate.now()
        assertEquals(5 * min, c.stats["$today|a"])
        assertEquals(5 * min, log().hours(today, emptyList()).sumOf { it.total })
    }

    // ---------- الفترات ----------

    @Test fun addEditAndDeleteKeepTotalsRight() {
        c.addPeriod(at(day, 9), at(day, 11), "PH")
        assertEquals(120 * min, c.stats["focus|$day|PH"]); assertEquals(120 * min, c.stats["$day"])
        c.editPeriod(c.periods.single(), at(day, 9), at(day, 9, 30), "PT")
        assertEquals(null, c.stats["focus|$day|PH"]); assertEquals(30 * min, c.stats["focus|$day|PT"]); assertEquals(30 * min, c.stats["$day"])
        c.deletePeriod(c.periods.single())
        assertEquals(0L, c.stats["$day"]); assertTrue(c.periods.isEmpty())
    }

    @Test fun aPeriodOverMidnightCountsForBothDays() {
        c.addPeriod(at(day, 23, 30), at(day.plusDays(1), 0, 20), "PH")
        assertEquals(30 * min, c.stats["$day"]); assertEquals(20 * min, c.stats["${day.plusDays(1)}"])
        c.deletePeriod(c.periods.single())
        assertEquals(0L, c.stats["$day"]); assertEquals(0L, c.stats["${day.plusDays(1)}"])
    }

    @Test fun periodsAreSavedAndLoaded() {
        val repo = LibraryRepository(rule.activity.applicationContext)
        val list = listOf(FocusPeriod(at(day, 9), at(day, 10), "PH"), FocusPeriod(at(day, 12), at(day, 13), ""))
        kotlinx.coroutines.runBlocking {
            repo.savePeriods(list)
            assertEquals(list, LibraryRepository(rule.activity.applicationContext).loadPeriods())
        }
    }

    @Test fun timesMoveInFiveMinuteSteps() {
        assertEquals(listOf(550, 555, 545), listOf(stepFive(547, true), stepFive(550, true), stepFive(550, false)))
        assertEquals(545, stepFive(547, false))
    }

    // ---------- المؤقت والجهاز نائم ----------

    @Test fun sleepingThroughTheSessionStillCountsAllOfIt() {
        c.startPomodoro(); c.choosePomoSubject("PH")
        val end = c.pomoEndsAtMs
        c.catchUpPomodoro(end + 2 * min)   // استيقظ الجهاز بعد النهاية بدقيقتين
        val counted = c.stats.filterKeys { it.startsWith("focus|") && it.endsWith("|PH") }.values.sum()
        assertTrue("$counted", counted in (25 * min - 2000)..(25 * min))
        assertEquals(1L, c.stats.filterKeys { it.startsWith("pomo|") }.values.sum())
        assertEquals(2, c.pomoPhase)
        assertEquals(end + 5 * min, c.pomoEndsAtMs)   // الراحة من وقت النهاية لا من وقت الاستيقاظ
    }

    @Test fun sleepingThroughSessionAndBreakLandsInTheNextSession() {
        c.startPomodoro(); c.choosePomoSubject("PH")
        val end = c.pomoEndsAtMs
        c.catchUpPomodoro(end + 8 * min)
        assertEquals(1, c.pomoPhase); assertEquals(2, c.pomoSession)
        assertEquals(end + 30 * min, c.pomoEndsAtMs)
        assertEquals(1L, c.stats.filterKeys { it.startsWith("pomo|") }.values.sum())
    }

    @Test fun pausedTimeIsNotCounted() {
        c.startPomodoro(); c.pausePomodoro()
        val was = c.stats.filterKeys { it.startsWith("focus|") }.values.sum()
        c.catchUpPomodoro(System.currentTimeMillis() + 60 * min)
        assertEquals(1, c.pomoPhase)
        assertEquals(was, c.stats.filterKeys { it.startsWith("focus|") }.values.sum())
    }

    // ---------- القراءة والمؤقت معًا ----------

    private fun read(id: String, from: Long, to: Long) =
        c::class.java.getDeclaredMethod("countReading", String::class.java, Long::class.java, Long::class.java).run { isAccessible = true; invoke(c, id, from, to) }
    private fun total() = c.stats.filterKeys { '|' !in it }.values.sum()
    private fun focus() = c.stats.filterKeys { it.startsWith("focus|") }.values.sum()

    @Test fun readingDuringTheTimerCountsOnce() {
        c.startPomodoro()
        val end = c.pomoEndsAtMs
        val start = end - 25 * min
        for (i in 1..99) read("a", start + (i - 1) * 15_000L, start + i * 15_000L)   // عداد القراءة كل 15 ثانية
        assertEquals(0L, c.stats.filterKeys { it.endsWith("|a") }.values.sum())
        c.catchUpPomodoro(end + 1000)
        assertEquals(focus(), total())
        assertTrue("${total()}", total() in (25 * min - 2000)..(25 * min))
        assertEquals(1, log().report(LocalDate.now(), 60 * min).files)   // والملف يبقى ضمن الملفات المفتوحة
    }

    @Test fun theTickAcrossTheEndOfASessionCountsOnlyTheRest() {
        c.startPomodoro()
        val end = c.pomoEndsAtMs
        c.catchUpPomodoro(end + 1000)
        val was = total()
        read("a", end - 11_000, end + 4_000)   // 11 ثانية منها عدّها المؤقت
        assertEquals(was + 4_000, total())
        read("a", end + 4_000, end + 19_000)   // الراحة: قراءة عادية
        assertEquals(was + 19_000, total())
    }

    @Test fun pausingTheTimerDoesNotCountItsLastSecondsTwice() {
        c.startPomodoro()
        put("focusFrom", System.currentTimeMillis() - 10_000)
        c.pausePomodoro()
        val now = System.currentTimeMillis()
        val was = total()
        assertTrue("$was", was in 10_000L..12_000L)
        read("a", now - 10_000, now)
        assertTrue("${total() - was}", total() - was < 500)
        read("a", now, now + 15_000)
        assertTrue("${total() - was}", total() - was in 15_000L..15_500L)
    }

    // ---------- الصفحة ----------

    private val last: LocalDate get() = LocalDate.now().minusMonths(1)
    private fun dated(d: LocalDate) = d.format(DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH))
    private fun cell(d: LocalDate) = rule.onNode(SemanticsMatcher("day $d") { n ->
        n.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it == dated(d) || it.startsWith(dated(d) + ",") } == true
    } and hasClickAction())

    /** الرسم الخفيف في الاختبارات لا يوصل اللمس عبر زوايا الصفحة المستديرة، فيُستدعى الزر مباشرة. */
    private fun SemanticsNodeInteraction.press() {
        performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
    }

    private fun library() {
        rule.setContent { MyNotesTheme { Box(Modifier.fillMaxSize()) { LibraryScreen(); StatsHost() } } }
        rule.waitForIdle()
    }

    private fun openPage(twoDays: Boolean = true) {
        if (twoDays) for (n in listOf(5, 12)) c.addPeriod(at(last.withDayOfMonth(n), 9), at(last.withDayOfMonth(n), 10), if (n == 5) "PH" else "PT")
        library()
        rule.onAllNodesWithText("Study stats").onFirst().performClick(); rule.waitForIdle()
        assertTrue(c.statsOpen)
        rule.onNodeWithContentDescription("Previous month").press()
    }

    private fun esc() {
        rule.runOnUiThread { KeyShortcuts.handle(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE)) }
        rule.waitForIdle()
    }

    @Test fun cardOpensThePageAndEscStepsBack() {
        openPage()
        cell(last.withDayOfMonth(5)).press()
        rule.onNodeWithText("Add study time").assertIsDisplayed()
        cell(last.withDayOfMonth(12)).assertDoesNotExist()   // لا يظهر إلا اليوم المختار
        esc(); assertTrue(c.statsOpen)
        cell(last.withDayOfMonth(12)).assertExists()
        esc(); assertFalse(c.statsOpen)
    }

    @Test fun aPeriodIsDeletedFromItsDay() {
        openPage()
        val d = last.withDayOfMonth(5)
        cell(d).press()
        rule.onAllNodesWithContentDescription("Edit").onFirst().press()
        rule.onNodeWithText("Delete").press()
        assertEquals(0L, c.stats["$d"] ?: 0L)
        assertEquals(1, c.periods.size)
    }

    @Test fun aLongDayIsFoldedAndAnHourShowsItsPeriods() {
        val d = last.withDayOfMonth(20)
        for (h in 8..15) c.addPeriod(at(d, h, 10), at(d, h, 35), "PH")
        openPage()
        cell(d).press()
        rule.onNodeWithText("8 focus times").assertExists()
        rule.onAllNodesWithContentDescription("Edit").assertCountEquals(0)
        rule.onNode(hasContentDescription("9 AM, 25 min") and hasClickAction()).press()
        rule.onAllNodesWithContentDescription("Edit").assertCountEquals(1)
        rule.onNodeWithText("9:10 AM to 9:35 AM").assertExists()
        rule.onNode(hasContentDescription("9 AM, 25 min") and hasClickAction()).press()
        rule.onNodeWithText("8 focus times").press()
        rule.onAllNodesWithContentDescription("Edit").assertCountEquals(8)
    }

    private fun topics(n: Int) = (1..n).forEach { i ->
        c.folders.add("T$i")
        val s = at(last.withDayOfMonth(4), 2 * i)
        c.addPeriod(s, s + (70 - 5 * i) * min, "T$i")
    }

    /** صف الموضوع في التقرير (الاسم مع وقته)، لا بطاقته في المكتبة خلف الصفحة. */
    private fun row(i: Int) = rule.onAllNodes(hasText("T$i") and hasText(formatReading((70 - 5 * i) * min))).fetchSemanticsNodes().isNotEmpty()

    @Test fun moreThanSixTopicsFoldIntoOneRow() {
        topics(8)
        openPage(twoDays = false)
        assertTrue(row(5)); assertFalse(row(6))
        rule.onNodeWithText("3 more topics").assertExists()
        rule.onNode(hasText("3 more topics") and hasText("1 h 45 min")).assertExists()   // 40 + 35 + 30
        rule.onNodeWithText("3 more topics").press()
        (1..8).forEach { assertTrue("T$it", row(it)) }
        rule.onNodeWithText("Show less").press()
        assertFalse(row(8))
    }

    @Test fun sixTopicsAreAllShown() {
        topics(6)
        openPage(twoDays = false)
        (1..6).forEach { assertTrue("T$it", row(it)) }
        assertFalse(shown("Show less"))
    }

    @Test fun selectedDaysMakeOneReport() {
        openPage()
        rule.onNodeWithText("Select days").press()
        cell(last.withDayOfMonth(5)).press(); cell(last.withDayOfMonth(12)).press()
        rule.onAllNodesWithText("2 days").onFirst().assertIsDisplayed()
        assertTrue(rule.onAllNodesWithText("2 h").fetchSemanticsNodes().isNotEmpty())
        rule.onNodeWithText("Clear").press()
        rule.onNodeWithText("Select days").assertExists()
    }

    // ---------- زر «الكل» ----------

    private val switch = SemanticsMatcher.keyIsDefined(SemanticsProperties.ToggleableState)
    private fun shown(name: String) = rule.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty()

    @Test fun allButtonStartsOffAndShowsEveryFileWhenOn() {
        library()
        val all = rule.onNode(hasText("All 4") and switch)
        all.assertIsOff()
        assertTrue(shown("loose")); assertFalse(shown("a"))
        all.performClick(); rule.waitForIdle()
        all.assertIsOn()
        assertTrue(shown("loose")); assertTrue(shown("a")); assertTrue(shown("b")); assertTrue(shown("x"))
    }

    @Test fun allButtonInsideATopic() {
        c.sections.add("PH/Week 1"); c.libraryFolder = "PH"
        library()
        val all = rule.onNode(hasText("All 2") and switch)
        all.assertIsOff()
        assertTrue(shown("a")); assertFalse(shown("b"))
        all.performClick(); rule.waitForIdle()
        assertTrue(shown("a")); assertTrue(shown("b"))
    }

    @Test fun openingATopicStartsAtItsTop() {
        repeat(80) { c.library.add(doc("n$it", if (it < 40) "" else "PH")) }
        c.sections.add("PH/Week 1")
        library()
        rule.onNode(androidx.compose.ui.test.hasScrollToIndexAction() and androidx.compose.ui.test.hasAnyDescendant(hasText("loose") or hasText("Documents")))
            .performScrollToIndex(30)
        rule.runOnUiThread { c.libraryFolder = "PH" }; rule.waitForIdle()
        rule.onAllNodesWithText("Week 1").onFirst().assertIsDisplayed()
        rule.onNode(hasText("All 42") and switch).assertIsDisplayed()
    }
}
