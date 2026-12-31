package com.hamishnotes.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime

/** ساعة الامتحان: العدّ في كل مرحلة، والمواعيد القديمة بلا ساعة، والحفظ والتسمية والنقل والحذف والتراجع. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExamTimeTest {
    private val c = AppController
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val prefs get() = ctx.getSharedPreferences("exam_test", 0)
    private val day = LocalDate.of(2027, 1, 5)
    private val exam = 14 * 60

    @Before fun setUp() {
        AppController::class.java.getDeclaredField("prefs").apply { isAccessible = true }.set(c, prefs)
        AppController::class.java.getDeclaredField("appContext").apply { isAccessible = true }.set(c, ctx)
        prefs.edit().clear().commit()
        I18n.use(ctx, "en")
        c.examDates.clear(); c.examTimes.clear(); c.folders.clear(); c.sections.clear(); c.library.clear()
    }

    @After fun tearDown() {
        c.examDates.clear(); c.examTimes.clear(); c.folders.clear(); c.sections.clear()
        I18n.use(ctx, "ar")
    }

    private fun left(at: LocalDateTime, minute: Int? = exam) = examLeft(day.toEpochDay(), minute, at)
    private fun at(d: Int, h: Int, m: Int, s: Int = 0) = LocalDateTime.of(2027, 1, d, h, m, s)

    @Test fun badgeGoesFromDaysToHoursToMinutesToDone() {
        fun badge(t: LocalDateTime) = left(t)?.let(::examShort)
        assertEquals("5d", badge(LocalDateTime.of(2026, 12, 31, 14, 0)))
        assertEquals("4d", badge(LocalDateTime.of(2026, 12, 31, 14, 1)))
        assertEquals("1d", badge(at(4, 14, 0)))
        assertEquals("23h", badge(at(4, 14, 1)))
        assertEquals("4h", badge(at(5, 9, 26)))
        assertEquals("1h", badge(at(5, 13, 0)))
        assertEquals("59m", badge(at(5, 13, 1)))
        assertEquals("25m", badge(at(5, 13, 35, 50)))
        assertEquals("1m", badge(at(5, 13, 59, 59)))
        assertEquals("Done", badge(at(5, 14, 0)))
        assertEquals("Done", badge(at(5, 23, 59)))
        assertNull(badge(at(6, 0, 0)))
    }

    @Test fun oldDatesWithoutTimeStayTodayAllDay() {
        assertEquals("5d", examShort(left(LocalDateTime.of(2026, 12, 31, 23, 59), null)!!))
        assertEquals("1d", examShort(left(at(4, 0, 0), null)!!))
        assertEquals("Today", examShort(left(at(5, 23, 59), null)!!))
        assertEquals("Exam today", examLabel(left(at(5, 23, 59), null)!!))
        assertNull(left(at(6, 0, 0), null))
    }

    @Test fun topicText() {
        assertEquals("Exam in 5 days 4 h", examLabel(left(LocalDateTime.of(2026, 12, 31, 10, 0))!!))
        assertEquals("Exam in 1 day", examLabel(left(at(4, 14, 0))!!))
        assertEquals("Exam in 4 h 34 min", examLabel(left(at(5, 9, 26))!!))
        assertEquals("Exam in 25 min", examLabel(left(at(5, 13, 35))!!))
        assertEquals("Exam done", examLabel(left(at(5, 15, 0))!!))
        val d = day.toEpochDay()
        assertEquals("Tue, 5 Jan · 14:00", examDateLabel(d, exam, at(1, 9, 0), true))
        assertEquals("Tomorrow · 9:00", examDateLabel(d, 540, at(4, 9, 0), true))
        assertEquals("Today · 2:00 PM", examDateLabel(d, exam, at(5, 9, 0), false))
        assertEquals("Exam done", examDateLabel(d, exam, at(5, 14, 0), true))
        assertEquals("Exam tomorrow", examDateLabel(d, null, at(4, 9, 0), true))
        assertEquals("Tue, 5 Jan", examDateLabel(d, null, at(1, 9, 0), true))
        assertEquals(listOf("12:05 AM", "12:00 PM", "11:55 PM"), listOf(5, 720, 1435).map { clockText(it, false) })
    }

    @Test fun nextExamSkipsTheOneThatStarted() {
        c.setExamDate("A", day.toEpochDay(), exam)
        c.setExamDate("B", day.toEpochDay(), 16 * 60)
        c.setExamDate("C", day.toEpochDay() + 1)
        assertEquals("A", nextExam(prefs, at(5, 13, 59))!!.subject)
        assertEquals("B", nextExam(prefs, at(5, 14, 0))!!.subject)
        assertEquals("C", nextExam(prefs, at(5, 16, 0))!!.subject)
        assertNull(nextExam(prefs, at(7, 0, 0)))
    }

    @Test fun timeFollowsTheTopic_andOldSavedDatesStillLoad() {
        c.folders.addAll(listOf("A", "B"))
        c.setExamDate("A", 30000, exam)
        assertEquals(exam, org.json.JSONObject(prefs.getString("exam_times", "{}")!!).getInt("A"))
        c.renameFolder("A", "Z")
        assertEquals(exam, c.examTimes["Z"]); assertNull(c.examTimes["A"])
        // تغيير التاريخ بلا ساعة يحذف الساعة
        c.setExamDate("Z", 30001); assertNull(c.examTimes["Z"]); assertEquals(30001L, c.examDates["Z"])
        c.setExamDate("Z", 30001, exam)
        c.moveFolder("Z", "B")
        assertTrue(c.examDates.isEmpty() && c.examTimes.isEmpty())
        assertEquals("{}", prefs.getString("exam_times", ""))
        c.setExamDate("B", 30002, 5)
        c.setExamDate("B", null)
        assertTrue(c.examTimes.isEmpty())
    }

    @Test fun undoingADeletedTopicBringsItsTimeBack() {
        c.folders.add("A")
        c.setExamDate("A", 30000, exam)
        val undo = AppController::class.java.getDeclaredMethod("folderSnapshot").apply { isAccessible = true }.invoke(c) as () -> Unit
        c.deleteFolder("A")
        assertTrue(c.examTimes.isEmpty())
        undo()
        assertEquals(exam, c.examTimes["A"]); assertEquals(30000L, c.examDates["A"])
    }
}
