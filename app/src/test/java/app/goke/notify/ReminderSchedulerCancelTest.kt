package app.goke.notify

import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.EventKind
import app.goke.core.model.ExceptionType
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.data.Settings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class ReminderSchedulerCancelTest {
    private val semester =
        Semester(
            id = "sem-1",
            name = "2026-2",
            week1Monday = LocalDate.of(2026, 3, 2), // Monday, Week 1
            totalWeeks = 18,
            isCurrent = true,
        )

    private val shiftCourse =
        Course(
            id = "shift-1",
            semesterId = "sem-1",
            name = "Shift",
            kind = EventKind.SHIFT,
            dayOfWeek = 3, // Wednesday
            startPeriod = 1,
            endPeriod = 2,
            startTime = LocalTime.of(8, 30),
            endTime = LocalTime.of(10, 5),
            weeks = setOf(1, 2, 3),
            remindMinutes = 15,
        )

    @Test
    fun cancelledShiftProducesExactNotificationIds() {
        val cancelWeek1 =
            CourseException(
                id = "ex-1",
                courseId = shiftCourse.id,
                week = 1,
                type = ExceptionType.CANCEL,
            )
        val snap =
            Snapshot(
                semesters = listOf(semester),
                courses = listOf(shiftCourse),
                exceptions = listOf(cancelWeek1),
            )
        val st = Settings(courseRemindMinutes = 10)
        val now = LocalDateTime.of(2026, 3, 4, 8, 20) // Week 1 Wednesday

        val ids = ReminderScheduler.cancelledCourseReminderIds(snap, st, now)
        val expectedStart = LocalDateTime.of(2026, 3, 4, 8, 30)
        assertTrue(ids.contains("c${shiftCourse.id}$expectedStart:15".hashCode()))
        for (m in st.effectiveCourseRemindMinutes) {
            assertTrue(ids.contains("c${shiftCourse.id}$expectedStart:$m".hashCode()))
        }
        for (m in st.effectiveExamRemindMinutes) {
            assertTrue(ids.contains("c${shiftCourse.id}$expectedStart:$m".hashCode()))
        }

        // Week 2 (not cancelled) must not be included
        val week2Start = LocalDateTime.of(2026, 3, 11, 8, 30)
        assertFalse(ids.contains("c${shiftCourse.id}$week2Start:15".hashCode()))
    }

    @Test
    fun deletedShiftCourseProducesNotificationIdsInWindow() {
        val deletedShift = shiftCourse.copy(deletedAt = 1_700_000_000_000L)
        val snap =
            Snapshot(
                semesters = listOf(semester),
                courses = listOf(deletedShift),
            )
        val st = Settings(courseRemindMinutes = 10)
        val now = LocalDateTime.of(2026, 3, 4, 8, 20)

        val ids = ReminderScheduler.cancelledCourseReminderIds(snap, st, now)
        val expectedStart = LocalDateTime.of(2026, 3, 4, 8, 30)
        assertTrue(ids.contains("c${shiftCourse.id}$expectedStart:15".hashCode()))
    }

    @Test
    fun activeShiftProducesNoCancelledIds() {
        val snap =
            Snapshot(
                semesters = listOf(semester),
                courses = listOf(shiftCourse),
            )
        val st = Settings(courseRemindMinutes = 10)
        val now = LocalDateTime.of(2026, 3, 4, 8, 20)

        val ids = ReminderScheduler.cancelledCourseReminderIds(snap, st, now)
        assertTrue(ids.isEmpty())
    }
}
