package app.goke.notify

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.goke.SmokeTestApp
import app.goke.core.model.Course
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.data.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class ReminderSchedulerDigestTest {
    private val ctx: Context
        get() = ApplicationProvider.getApplicationContext()

    private val semester =
        Semester(
            id = "sem-1",
            name = "2026-2",
            week1Monday = LocalDate.of(2026, 3, 2), // Monday, Week 1
            totalWeeks = 18,
            isCurrent = true,
        )

    @Test
    fun morningAndEveningDigestsIncludeFirstClassRoomAndTaskCounts() {
        val monCourse =
            Course(
                id = "c-mon",
                semesterId = "sem-1",
                name = "线性代数",
                room = "教1-101",
                dayOfWeek = 1, // Mon 2026-03-02
                startPeriod = 1,
                endPeriod = 2,
                startTime = LocalTime.of(8, 30),
                endTime = LocalTime.of(10, 5),
                weeks = setOf(1),
            )
        val tueEarlyCourse =
            Course(
                id = "c-tue-1",
                semesterId = "sem-1",
                name = "高等数学",
                room = "教3-201",
                dayOfWeek = 2, // Tue 2026-03-03
                startPeriod = 1,
                endPeriod = 2,
                startTime = LocalTime.of(8, 0),
                endTime = LocalTime.of(9, 40),
                weeks = setOf(1),
            )
        val tueLateCourse =
            Course(
                id = "c-tue-2",
                semesterId = "sem-1",
                name = "大学物理",
                room = "教2-305",
                dayOfWeek = 2, // Tue 2026-03-03
                startPeriod = 3,
                endPeriod = 4,
                startTime = LocalTime.of(10, 0),
                endTime = LocalTime.of(11, 40),
                weeks = setOf(1),
            )
        val tueTask1 =
            Task(
                id = "t-1",
                title = "高数作业",
                due = LocalDateTime.of(2026, 3, 3, 22, 0),
                dueHasTime = true,
            )
        val tueTask2 =
            Task(
                id = "t-2",
                title = "物理预习",
                due = LocalDateTime.of(2026, 3, 3, 23, 0),
                dueHasTime = true,
            )
        val tueDoneTask =
            Task(
                id = "t-done",
                title = "已完成任务",
                due = LocalDateTime.of(2026, 3, 3, 23, 0),
                dueHasTime = true,
                done = true,
            )

        val snap =
            Snapshot(
                semesters = listOf(semester),
                courses = listOf(monCourse, tueLateCourse, tueEarlyCourse),
                tasks = listOf(tueTask1, tueTask2, tueDoneTask),
            )
        val st =
            Settings(
                remindCourse = false,
                remindExam = false,
                remindTask = false,
                remindEvent = false,
                dailyDigest = true,
                digestHour = 7,
                digestMinute = 30,
                eveningDigest = true,
                eveningDigestHour = 21,
                eveningDigestMinute = 0,
            )
        val now = LocalDateTime.of(2026, 3, 2, 7, 0)

        val reminders = ReminderScheduler.compute(ctx, snap, st, now)

        val monMorning = reminders.firstOrNull { it.key == "digest2026-03-02" }
        assertNotNull(monMorning)
        assertTrue(monMorning!!.digest)
        assertNull(monMorning.digestDate)
        assertEquals(LocalDateTime.of(2026, 3, 2, 7, 30), monMorning.triggerAt)
        assertEquals("今天 1 节课 · 首节 08:30 线性代数 @ 教1-101 · 0 项待办", monMorning.text)

        val monEvening = reminders.firstOrNull { it.key == "evening_digest2026-03-02" }
        assertNotNull(monEvening)
        assertTrue(monEvening!!.digest)
        assertEquals(LocalDate.of(2026, 3, 3), monEvening.digestDate)
        assertEquals(LocalDateTime.of(2026, 3, 2, 21, 0), monEvening.triggerAt)
        assertEquals("明日预告", monEvening.title)
        assertEquals("明天 2 节课 · 首节 08:00 高等数学 @ 教3-201 · 2 项待办", monEvening.text)

        // Wednesday 2026-03-04 has zero classes and zero tasks -> Tuesday evening preview must be skipped
        val tueEvening = reminders.firstOrNull { it.key == "evening_digest2026-03-03" }
        assertNull(tueEvening)
    }

    @Test
    fun digestOmitsAtRoomWhenRoomIsBlankAndSupportsTasksOnly() {
        val noRoomCourse =
            Course(
                id = "c-noroom",
                semesterId = "sem-1",
                name = "形势与政策",
                room = "   ",
                dayOfWeek = 2, // Tue 2026-03-03
                startPeriod = 1,
                endPeriod = 2,
                startTime = LocalTime.of(8, 30),
                endTime = LocalTime.of(10, 5),
                weeks = setOf(1),
            )
        val wedTask =
            Task(
                id = "t-wed",
                title = "提交实验报告",
                due = LocalDateTime.of(2026, 3, 4, 18, 0),
                dueHasTime = true,
            )
        val snap =
            Snapshot(
                semesters = listOf(semester),
                courses = listOf(noRoomCourse),
                tasks = listOf(wedTask),
            )
        val st =
            Settings(
                remindCourse = false,
                remindExam = false,
                remindTask = false,
                remindEvent = false,
                dailyDigest = false,
                eveningDigest = true,
                eveningDigestHour = 21,
                eveningDigestMinute = 15,
            )
        val now = LocalDateTime.of(2026, 3, 2, 12, 0)

        val reminders = ReminderScheduler.compute(ctx, snap, st, now)

        val monEvening = reminders.firstOrNull { it.key == "evening_digest2026-03-02" }
        assertNotNull(monEvening)
        assertEquals(LocalDateTime.of(2026, 3, 2, 21, 15), monEvening!!.triggerAt)
        assertEquals("明天 1 节课 · 首节 08:30 形势与政策 · 0 项待办", monEvening.text)
        assertFalse(monEvening.text.contains("@"))

        val tueEvening = reminders.firstOrNull { it.key == "evening_digest2026-03-03" }
        assertNotNull(tueEvening)
        assertEquals("明天 0 节课 · 1 项待办", tueEvening!!.text)
    }

    @Test
    fun disablingOneDigestKeepsOtherDigestAndCourseReminders() {
        val course =
            Course(
                id = "c-1",
                semesterId = "sem-1",
                name = "数据结构",
                room = "教4-102",
                dayOfWeek = 2, // Tue 2026-03-03
                startPeriod = 1,
                endPeriod = 2,
                startTime = LocalTime.of(8, 0),
                endTime = LocalTime.of(9, 40),
                weeks = setOf(1),
                remindMinutes = 15,
            )
        val snap = Snapshot(semesters = listOf(semester), courses = listOf(course))
        val now = LocalDateTime.of(2026, 3, 2, 6, 0)

        val eveningOnly =
            Settings(
                remindCourse = true,
                dailyDigest = false,
                eveningDigest = true,
            )
        val eveningReminders = ReminderScheduler.compute(ctx, snap, eveningOnly, now)
        assertTrue(eveningReminders.none { it.key.startsWith("digest") })
        assertTrue(eveningReminders.any { it.key == "evening_digest2026-03-02" })
        assertTrue(eveningReminders.any { it.courseId == "c-1" })

        val morningOnly =
            Settings(
                remindCourse = true,
                dailyDigest = true,
                eveningDigest = false,
            )
        val morningReminders = ReminderScheduler.compute(ctx, snap, morningOnly, now)
        assertTrue(morningReminders.none { it.key.startsWith("evening_digest") })
        assertTrue(morningReminders.any { it.key == "digest2026-03-03" })
        assertTrue(morningReminders.any { it.courseId == "c-1" })
    }
}
