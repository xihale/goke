package app.goke.core

import app.goke.core.agenda.ExamSchedule
import app.goke.core.agenda.ExamStatus
import app.goke.core.jxfw.JxfwGrade
import app.goke.core.model.Course
import app.goke.core.model.EventKind
import app.goke.core.model.GdutPeriods
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class ExamScheduleTest {
    private val sem =
        Semester(
            id = "sem1",
            name = "2026 秋",
            week1Monday = LocalDate.of(2026, 8, 31),
            totalWeeks = 20,
            periods = GdutPeriods.default,
            isCurrent = true,
        )

    private fun examCourse(
        id: String,
        name: String,
        week: Int,
        dow: Int = 1,
        start: LocalTime = LocalTime.of(14, 0),
        end: LocalTime = LocalTime.of(16, 0),
        room: String = "教5-103",
        note: String = "大学城校区 · 座位号 12",
    ) = Course(
        id = id,
        semesterId = sem.id,
        name = name,
        room = room,
        dayOfWeek = dow,
        startPeriod = 5,
        endPeriod = 6,
        weeks = setOf(week),
        note = note,
        kind = EventKind.EXAM,
        startTime = start,
        endTime = end,
    )

    @Test
    fun groupsUpcomingInProgressAndFinishedCorrectly() {
        val snap =
            Snapshot(
                semesters = listOf(sem),
                courses =
                    listOf(
                        // Week 1 Mon = 2026-08-31 (finished)
                        examCourse("e1", "考试：高等数学", week = 1),
                        // Week 2 Mon = 2026-09-07 (in progress at 15:00)
                        examCourse("e2", "考试：线性代数", week = 2),
                        // Week 3 Mon = 2026-09-14 (upcoming)
                        examCourse("e3", "期末考试：数据结构", week = 3),
                        // Non-exam course should be ignored
                        Course(
                            id = "c1",
                            semesterId = sem.id,
                            name = "体育",
                            dayOfWeek = 1,
                            startPeriod = 1,
                            endPeriod = 2,
                            weeks = setOf(1, 2, 3),
                        ),
                    ),
            )

        val now = LocalDateTime.of(2026, 9, 7, 15, 0)
        val state = ExamSchedule.build(snap, now)

        assertEquals(2, state.upcoming.size)
        assertEquals(ExamStatus.IN_PROGRESS, state.upcoming[0].status)
        assertEquals("线性代数", state.upcoming[0].title)
        assertEquals(ExamStatus.UPCOMING, state.upcoming[1].status)
        assertEquals("数据结构", state.upcoming[1].title)
        assertEquals("期末", state.upcoming[1].badge)

        assertEquals(1, state.finished.size)
        assertEquals("高等数学", state.finished[0].title)
        assertEquals("12", state.finished[0].seat)
        assertTrue(state.deferred.isEmpty())
    }

    @Test
    fun handlesManualAndGradeDeferredExamsWithoutBreakingScheduledDeferredSitting() {
        val snap =
            Snapshot(
                semesters = listOf(sem),
                courses =
                    listOf(
                        // Original sitting in past, deferred in grades
                        examCourse("e1", "考试：高等数学", week = 1),
                        // Scheduled deferred sitting for another course in future -> stays UPCOMING with badge 缓考
                        examCourse("e2", "缓考：大学物理", week = 4, note = "大学城校区 · 缓考"),
                        // Normal past exam, manually marked deferred
                        examCourse("e3", "考试：概率论", week = 2),
                    ),
            )
        val grades =
            listOf(
                JxfwGrade(term = "202601", code = "M1", name = "高等数学", status = "缓考"),
                JxfwGrade(term = "202502", code = "P1", name = "大学物理", status = "缓考"),
            )

        val now = LocalDateTime.of(2026, 9, 10, 10, 0)
        val state =
            ExamSchedule.build(
                snap = snap,
                now = now,
                grades = grades,
                manualDeferredKeys = setOf("course:e3:2"),
            )

        assertEquals(1, state.upcoming.size)
        assertEquals("大学物理", state.upcoming[0].title)
        assertEquals("缓考", state.upcoming[0].badge)
        assertTrue(state.upcoming[0].isScheduledDeferredSitting)

        assertEquals(2, state.deferred.size)
        val math = state.deferred.first { it.title == "高等数学" }
        assertTrue(math.deferredByGrade)
        assertFalse(math.deferredManual)
        val prob = state.deferred.first { it.title == "概率论" }
        assertTrue(prob.deferredManual)

        assertTrue(state.finished.isEmpty())

        // Dismissing auto-deferred moves 高等数学 back to finished
        val dismissed =
            ExamSchedule.build(
                snap = snap,
                now = now,
                grades = grades,
                dismissedAutoDeferredKeys = setOf(math.key),
            )
        assertEquals(2, dismissed.finished.size)
        assertTrue(dismissed.deferred.isEmpty())
    }

    @Test
    fun ignoresSupersededDeferredGradeOncePassed() {
        val snap =
            Snapshot(
                semesters = listOf(sem),
                courses = listOf(examCourse("e1", "考试：高等数学", week = 1)),
            )
        val grades =
            listOf(
                JxfwGrade(term = "202502", code = "M1", name = "高等数学", credit = 4.0, status = "缓考"),
                JxfwGrade(term = "202601", code = "M1", name = "高等数学", credit = 4.0, score = "88", gpa = 3.8),
            )
        val state = ExamSchedule.build(snap, LocalDateTime.of(2026, 9, 10, 10, 0), grades = grades)
        assertTrue(state.deferred.isEmpty())
        assertEquals(1, state.finished.size)
    }
}
