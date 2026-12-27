package app.goke.notify

import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.DayScheduleOverride
import app.goke.core.model.DayScheduleOverrideMode
import app.goke.core.model.EventKind
import app.goke.core.model.ExceptionType
import app.goke.core.model.GdutPeriods
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.data.Settings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class ReminderSchedulerDayOverrideTest {
    @Test
    fun cancelledCourseReminderIds_includesDayOverrideSourceDateAndRespectsPrecedence() {
        val week1Monday = LocalDate.of(2026, 9, 7)
        val wedWeek1 = LocalDate.of(2026, 9, 9) // Wed
        val satWeek1 = LocalDate.of(2026, 9, 12) // Sat
        val thuWeek1 = LocalDate.of(2026, 9, 10) // Thu

        val sem =
            Semester(
                id = "sem-1",
                name = "2026秋",
                week1Monday = week1Monday,
                totalWeeks = 18,
                periods = GdutPeriods.default,
                dayOverrides =
                    listOf(
                        DayScheduleOverride(
                            id = "ov-move",
                            mode = DayScheduleOverrideMode.MOVE,
                            sourceDate = wedWeek1,
                            targetDate = satWeek1,
                        ),
                        DayScheduleOverride(
                            id = "ov-cancel",
                            mode = DayScheduleOverrideMode.CANCEL,
                            sourceDate = thuWeek1,
                        ),
                    ),
            )

        val wedRegular =
            Course(
                id = "c-wed",
                semesterId = "sem-1",
                name = "高数",
                dayOfWeek = 3,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1),
                remindMinutes = 15,
            )
        val wedExam =
            Course(
                id = "c-exam",
                semesterId = "sem-1",
                name = "测验",
                dayOfWeek = 3,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(1),
                kind = EventKind.EXAM,
                remindMinutes = 15,
            )
        val thuRegular =
            Course(
                id = "c-thu",
                semesterId = "sem-1",
                name = "大物",
                dayOfWeek = 4,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1),
                remindMinutes = 15,
            )

        val snap =
            Snapshot(
                semesters = listOf(sem),
                courses = listOf(wedRegular, wedExam, thuRegular),
                exceptions = listOf(CourseException("ex-none", "other", 1, ExceptionType.CANCEL)),
            )
        val settings = Settings(courseRemindMinutesList = listOf(15))
        val now = LocalDateTime.of(2026, 9, 8, 9, 0)

        val ids = ReminderScheduler.cancelledCourseReminderIds(snap, settings, now)

        val p1Start = GdutPeriods.default.first { it.index == 1 }.start
        val p3Start = GdutPeriods.default.first { it.index == 3 }.start
        val wedId = "cc-wed${wedWeek1.atTime(p1Start)}:15".hashCode()
        val thuId = "cc-thu${thuWeek1.atTime(p1Start)}:15".hashCode()
        val examId = "cc-exam${wedWeek1.atTime(p3Start)}:15".hashCode()

        assertTrue("Moved regular course source-date alarm should be cancelled", wedId in ids)
        assertTrue("Cancelled regular course source-date alarm should be cancelled", thuId in ids)
        assertFalse("Excluded exam should not be cancelled by default day override", examId in ids)
    }
}
