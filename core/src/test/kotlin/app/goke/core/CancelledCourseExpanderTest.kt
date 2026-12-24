package app.goke.core

import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.EventKind
import app.goke.core.model.ExceptionType
import app.goke.core.recurrence.CourseExpander
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CancelledCourseExpanderTest {
    private val sem = TestUtil.semester

    @Test
    fun `cancelledInWeek returns active cancel exceptions without affecting active occurrences`() {
        val regular =
            Course(
                id = "c-reg",
                semesterId = sem.id,
                name = "高等数学",
                room = "教3-201",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1, 2, 3),
            )
        val exam =
            Course(
                id = "c-exam",
                semesterId = sem.id,
                name = "离散数学期中",
                room = "教2-105",
                dayOfWeek = 3,
                startPeriod = 5,
                endPeriod = 6,
                weeks = setOf(2),
                kind = EventKind.EXAM,
            )
        val shift =
            Course(
                id = "c-shift",
                semesterId = sem.id,
                name = "图书馆值班",
                room = "图书馆二楼",
                dayOfWeek = 2,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(2),
                kind = EventKind.SHIFT,
            )
        val otherSem =
            Course(
                id = "c-other",
                semesterId = "other-sem",
                name = "其他学期课程",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(2),
            )
        val exceptions =
            listOf(
                CourseException(id = "ex-exam", courseId = exam.id, week = 2, type = ExceptionType.CANCEL),
                CourseException(id = "ex-shift", courseId = shift.id, week = 2, type = ExceptionType.CANCEL),
                CourseException(
                    id = "ex-resched",
                    courseId = regular.id,
                    week = 2,
                    type = ExceptionType.RESCHEDULE,
                    newWeek = 2,
                    newDayOfWeek = 5,
                    newStartPeriod = 7,
                    newEndPeriod = 8,
                ),
                CourseException(
                    id = "ex-deleted",
                    courseId = regular.id,
                    week = 1,
                    type = ExceptionType.CANCEL,
                    deletedAt = 1234L,
                ),
                CourseException(id = "ex-other-sem", courseId = otherSem.id, week = 2, type = ExceptionType.CANCEL),
            )
        val courses = listOf(regular, exam, shift, otherSem)

        val cancelledWeek2 = CourseExpander.cancelledInWeek(sem, courses, exceptions, week = 2)
        assertEquals(listOf("c-shift", "c-exam"), cancelledWeek2.map { it.course.id })
        assertEquals(listOf("ex-shift", "ex-exam"), cancelledWeek2.map { it.exception.id })
        assertEquals("图书馆二楼", cancelledWeek2[0].room)
        assertEquals(3, cancelledWeek2[0].startPeriod)
        assertEquals(4, cancelledWeek2[0].endPeriod)

        // Deleted CANCEL exception is ignored
        assertTrue(CourseExpander.cancelledInWeek(sem, courses, exceptions, week = 1).isEmpty())

        // Active occurrence expansion must remain active-only (excludes cancelled exam and shift)
        val activeWeek2 = CourseExpander.occurrencesInWeek(sem, courses, exceptions, week = 2)
        assertEquals(listOf("c-reg"), activeWeek2.map { it.course.id })
        assertTrue(activeWeek2.single().rescheduled)
    }

    @Test
    fun `cancelledInWeek excludes courses not scheduled in target week or soft deleted`() {
        val deletedCourse =
            Course(
                id = "c-del",
                semesterId = sem.id,
                name = "已删课程",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(2),
                deletedAt = 999L,
            )
        val unscheduledCourse =
            Course(
                id = "c-unsched",
                semesterId = sem.id,
                name = "非本周课程",
                dayOfWeek = 1,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(1, 3),
            )
        val exceptions =
            listOf(
                CourseException(id = "ex-del", courseId = deletedCourse.id, week = 2, type = ExceptionType.CANCEL),
                CourseException(id = "ex-unsched", courseId = unscheduledCourse.id, week = 2, type = ExceptionType.CANCEL),
            )

        assertTrue(CourseExpander.cancelledInWeek(sem, listOf(deletedCourse, unscheduledCourse), exceptions, week = 2).isEmpty())
    }
}
