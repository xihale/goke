package app.goke.core

import app.goke.core.agenda.CellKind
import app.goke.core.agenda.DiffKind
import app.goke.core.agenda.TimetableDiff
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.jxfw.JxfwSync
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.EventKind
import app.goke.core.model.ExceptionType
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TimetableDiffTest {
    private val sem = Semester("s", "学期", LocalDate.of(2026, 8, 31))
    private val a = Course("a", "s", "高数", room = "A1", dayOfWeek = 1, startPeriod = 1, endPeriod = 2, weeks = setOf(1))
    private val b = Course("b", "s", "英语", room = "B1", dayOfWeek = 2, startPeriod = 3, endPeriod = 4, weeks = setOf(1))
    private val before = Snapshot(listOf(sem), listOf(a, b))

    @Test fun noPreviewAllNormal() {
        assertEquals(listOf(CellKind.NORMAL, CellKind.NORMAL), TimetableDiff.week(before, null, 1).map { it.kind })
    }

    @Test fun addModifyRemove() {
        val after = Snapshot(listOf(sem), listOf(a.copy(room = "A2"), Course("n", "s", "体育", dayOfWeek = 5, startPeriod = 1, endPeriod = 2, weeks = setOf(1))))
        val cells = TimetableDiff.week(before, after, 1)
        val kinds = cells.groupBy { it.kind }.mapValues { it.value.map { c -> c.occ.course.name } }
        // 原地改教室不叠加 REMOVED，仅保留单张 MODIFIED
        assertEquals(listOf("英语"), kinds[CellKind.REMOVED])
        assertEquals(listOf("高数"), kinds[CellKind.MODIFIED])
        assertEquals(listOf("体育"), kinds[CellKind.ADDED])
    }

    @Test fun moveSlotShowsRemovedOldAndModifiedNew() {
        val after = Snapshot(listOf(sem), listOf(a.copy(dayOfWeek = 3, startPeriod = 5, endPeriod = 6), b))
        val cells = TimetableDiff.week(before, after, 1)
        val kinds = cells.groupBy { it.kind }.mapValues { it.value.map { c -> c.occ.course.name } }
        assertEquals(listOf("英语"), kinds[CellKind.NORMAL])
        assertEquals(listOf("高数"), kinds[CellKind.REMOVED])
        assertEquals(listOf("高数"), kinds[CellKind.MODIFIED])
    }

    @Test fun structuredFromChangeSetCapturesFieldDiffsAndExceptions() {
        val addedCourse = Course("c", "s", "大学物理", room = "教2-101", dayOfWeek = 3, startPeriod = 5, endPeriod = 6, weeks = setOf(2, 3))
        val modifiedA = a.copy(room = "教1-305", weeks = setOf(1, 2))
        val cancelEx = CourseException("ex1", "a", week = 2, type = ExceptionType.CANCEL)
        val reschedEx = CourseException("ex2", "c", week = 3, type = ExceptionType.RESCHEDULE, newDayOfWeek = 4, newStartPeriod = 7, newEndPeriod = 8, newRoom = "实验楼101")
        val cs =
            ChangeSet(
                id = "cs1",
                description = "教务同步",
                source = Source.IMPORT,
                createdAt = 1000L,
                changes =
                    listOf(
                        Change.Add(addedCourse),
                        Change.Modify(a, modifiedA),
                        Change.Remove(b),
                        Change.Add(cancelEx),
                        Change.Add(reschedEx),
                    ),
            )

        val report = TimetableDiff.fromChangeSet(before, cs)
        assertFalse(report.isEmpty)
        assertEquals(1, report.addedCount)
        assertEquals(2, report.modifiedCount) // modifiedA + reschedEx
        assertEquals(2, report.removedCount) // removed b + cancelEx
        assertEquals(listOf(1, 2, 3), report.affectedWeeks)
        assertEquals("新增 1 项 · 修改 2 项 · 删除 2 项", report.notificationSummary())

        val modEntry = report.entries.first { it.id == "mod:a" }
        assertEquals(DiffKind.MODIFIED, modEntry.kind)
        assertEquals(listOf("教室", "周次"), modEntry.fieldDiffs.map { it.field })
        assertEquals("A1", modEntry.fieldDiffs[0].before)
        assertEquals("教1-305", modEntry.fieldDiffs[0].after)

        val reschedEntry = report.entries.first { it.id == "ex-resched:ex2" }
        assertEquals(DiffKind.MODIFIED, reschedEntry.kind)
        assertTrue(reschedEntry.fieldDiffs.any { it.field == "时间" && it.after.contains("周四") })
        assertTrue(reschedEntry.fieldDiffs.any { it.field == "教室" && it.after == "实验楼101" })
    }

    @Test fun academicFieldDiffIgnoresColorAndReminderOnlyChanges() {
        val colorOnly = a.copy(colorIndex = 5, remindMinutes = 15, remindMinutesList = listOf(15))
        assertFalse(JxfwSync.hasAcademicFieldDiff(a, colorOnly))
        assertTrue(JxfwSync.hasAcademicFieldDiff(a, a.copy(room = "A2")))
        assertTrue(JxfwSync.hasAcademicFieldDiff(a, a.copy(startTime = LocalTime.of(8, 30))))
    }

    @Test fun reconcileAcademicCoursesOverwritesDeletesAndProtectsUserModifiedAndTombstones() {
        val normal =
            Course(
                id = "${JxfwSync.COURSE_PREFIX}202601/normal",
                semesterId = sem.id,
                name = "高等数学",
                room = "旧教室",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1, 2),
                colorIndex = 4,
                remindMinutes = 10,
                source = Source.IMPORT,
            )
        val userEdited =
            Course(
                id = "${JxfwSync.COURSE_PREFIX}202601/edited",
                semesterId = sem.id,
                name = "用户改过的高数",
                room = "自选教室",
                dayOfWeek = 2,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(1, 2),
                source = Source.IMPORT,
                userModified = true,
            )
        val userEditedMissing =
            Course(
                id = "${JxfwSync.COURSE_PREFIX}202601/edited-missing",
                semesterId = sem.id,
                name = "教务删了但用户调整过",
                dayOfWeek = 3,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1),
                source = Source.IMPORT,
                userModified = true,
            )
        val staleCourse =
            Course(
                id = "${JxfwSync.COURSE_PREFIX}202601/stale",
                semesterId = sem.id,
                name = "退选课程",
                dayOfWeek = 4,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1),
                source = Source.IMPORT,
            )
        val staleEx = CourseException("ex-stale", staleCourse.id, week = 1, type = ExceptionType.CANCEL)
        val tombstone =
            Course(
                id = "${JxfwSync.COURSE_PREFIX}202601/tomb",
                semesterId = sem.id,
                name = "已删课",
                dayOfWeek = 5,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1),
                source = Source.IMPORT,
                deletedAt = 500L,
            )
        val snap = Snapshot(listOf(sem), listOf(normal, userEdited, userEditedMissing, staleCourse, tombstone), listOf(staleEx))

        val want =
            listOf(
                normal.copy(room = "新教室", colorIndex = 0, remindMinutes = null),
                userEdited.copy(room = "教务新教室"),
                tombstone.copy(deletedAt = null),
            )
        val changes =
            JxfwSync.reconcileAcademicCourses(
                snap = snap,
                semesterId = sem.id,
                scopePrefix = "${JxfwSync.COURSE_PREFIX}202601/",
                wantCourses = want,
            )

        // normal overwritten (preserving colorIndex=4, remindMinutes=10)
        val mod = changes.filterIsInstance<Change.Modify>().single()
        val afterNormal = mod.after as Course
        assertEquals("新教室", afterNormal.room)
        assertEquals(4, afterNormal.colorIndex)
        assertEquals(10, afterNormal.remindMinutes)

        // staleCourse & its exception removed; userEdited, userEditedMissing, tombstone untouched
        val removedIds = changes.filterIsInstance<Change.Remove>().map { it.before.id }.toSet()
        assertEquals(setOf(staleCourse.id, staleEx.id), removedIds)
        assertTrue(changes.filterIsInstance<Change.Add>().isEmpty())
    }

    @Test fun reconcileAcademicExamsDeletesRemovedExamsWhenEmptyListReturned() {
        val exam1 =
            Course(
                id = "${JxfwSync.EXAM_COURSE_PREFIX}202601/EX1",
                semesterId = sem.id,
                name = "考试：高数",
                dayOfWeek = 6,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(16),
                source = Source.IMPORT,
                kind = EventKind.EXAM,
            )
        val editedExam =
            Course(
                id = "${JxfwSync.EXAM_COURSE_PREFIX}202601/EX2",
                semesterId = sem.id,
                name = "考试：英语（自调）",
                dayOfWeek = 7,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(16),
                source = Source.IMPORT,
                kind = EventKind.EXAM,
                userModified = true,
            )
        val snap = Snapshot(listOf(sem), listOf(exam1, editedExam))
        val changes =
            JxfwSync.reconcileAcademicCourses(
                snap = snap,
                semesterId = sem.id,
                scopePrefix = "${JxfwSync.EXAM_COURSE_PREFIX}202601/",
                wantCourses = emptyList(),
            )
        val removedIds = changes.filterIsInstance<Change.Remove>().map { it.before.id }
        assertEquals(listOf(exam1.id), removedIds)
    }
}
