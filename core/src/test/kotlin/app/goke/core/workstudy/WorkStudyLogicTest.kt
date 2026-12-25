package app.goke.core.workstudy

import app.goke.core.campus.WorkStudyTimesheetItem
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.ExceptionType
import app.goke.core.model.PeriodTime
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.model.TaskList
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth

class WorkStudyLogicTest {
    private val periods =
        listOf(
            PeriodTime(1, LocalTime.of(8, 30), LocalTime.of(9, 15)),
            PeriodTime(2, LocalTime.of(9, 20), LocalTime.of(10, 5)),
            PeriodTime(3, LocalTime.of(10, 25), LocalTime.of(11, 10)),
            PeriodTime(4, LocalTime.of(11, 15), LocalTime.of(12, 0)),
            PeriodTime(5, LocalTime.of(13, 45), LocalTime.of(14, 30)),
            PeriodTime(6, LocalTime.of(14, 35), LocalTime.of(15, 20)),
            PeriodTime(7, LocalTime.of(15, 25), LocalTime.of(16, 5)),
        )

    private val sem =
        Semester(
            id = "s1",
            name = "2026秋",
            week1Monday = LocalDate.of(2026, 9, 7),
            totalWeeks = 20,
            periods = periods,
        )

    @Test
    fun summarizeSplitsWorkedAndEstimatedHoursRecognizesShiftKindAndRespectsCancel() {
        // 第 13 周：2026-11-30(周一) .. 2026-12-06(周日)
        // 周三 12/2 第 3-4 节 (10:25-12:00 = 95min) 使用具体岗位名 + EventKind.SHIFT
        // 周五 12/4 第 5-7 节 (13:45-16:05 = 140min) 兼容旧版名称「排班」
        val c1 =
            Course(
                id = "c-wed",
                semesterId = sem.id,
                name = "图书馆助理",
                dayOfWeek = 3,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(13, 14),
                source = Source.IMPORT,
                kind = EventKind.SHIFT,
            )
        val c2 =
            Course(
                id = "c-fri",
                semesterId = sem.id,
                name = "排班",
                dayOfWeek = 5,
                startPeriod = 5,
                endPeriod = 7,
                weeks = setOf(13),
                source = Source.IMPORT,
            )
        val cancelW14 =
            CourseException(
                id = "ex1",
                courseId = "c-wed",
                week = 14,
                type = ExceptionType.CANCEL,
            )
        val snap = Snapshot(semesters = listOf(sem), courses = listOf(c1, c2), exceptions = listOf(cancelW14))

        // 当前时间 12/3 12:00：12/2 已上工，12/4 尚未上工，12/9 已取消
        val now = LocalDateTime.of(2026, 12, 3, 12, 0)
        val literal = WorkStudyLogic.summarizeMonth(snap, YearMonth.of(2026, 12), hourlyWage = 24.0, onePeriodOneHour = false, now = now)
        assertEquals(2, literal.shifts.size)
        assertEquals(95.0 / 60.0, literal.workedHours, 1e-4)
        assertEquals(235.0 / 60.0, literal.totalHours, 1e-4)
        assertEquals((95.0 / 60.0) * 24.0, literal.workedWage, 1e-4)
        assertEquals((235.0 / 60.0) * 24.0, literal.estimatedWage, 1e-4)

        val oneHour = WorkStudyLogic.summarizeMonth(snap, YearMonth.of(2026, 12), hourlyWage = 24.0, onePeriodOneHour = true, now = now)
        assertEquals(2.0, oneHour.workedHours, 1e-4)
        assertEquals(5.0, oneHour.totalHours, 1e-4)
        assertEquals(48.0, oneHour.workedWage, 1e-4)
        assertEquals(120.0, oneHour.estimatedWage, 1e-4)
    }

    @Test
    fun planFromLocalShiftsExpandsSymmetricallyWhenOnePeriodOneHour() {
        val c =
            Course(
                id = "c-fri",
                semesterId = sem.id,
                name = "图书馆助理",
                dayOfWeek = 5,
                startPeriod = 5,
                endPeriod = 7,
                weeks = setOf(13),
                source = Source.IMPORT,
                kind = EventKind.SHIFT,
            )
        val snap = Snapshot(semesters = listOf(sem), courses = listOf(c))
        val summary = WorkStudyLogic.summarizeMonth(snap, YearMonth.of(2026, 12), hourlyWage = 23.7, onePeriodOneHour = true)

        // 13:45 - 16:05 (140m) 补齐到 3 小时 (180m) -> 前后各扩 20 分钟 -> 13:25 - 16:25
        val expanded = WorkStudyLogic.planFromLocalShifts(summary, onePeriodOneHour = true)
        assertEquals(1, expanded.size)
        assertEquals("2026-12-04", expanded[0].workDate)
        assertEquals(listOf("13:25 - 16:25"), expanded[0].timeSequence)
        assertEquals(3.0, expanded[0].hours, 1e-4)

        // 默认不扩充：按字面课表起止时间 13:45 - 16:05
        val literal = WorkStudyLogic.planFromLocalShifts(summary, onePeriodOneHour = false)
        assertEquals(listOf("13:45 - 16:05"), literal[0].timeSequence)
        assertEquals(140.0 / 60.0, literal[0].hours, 1e-4)
    }

    @Test
    fun planFromLocalShiftsExcludesFutureDatesAndExistingDatesWithoutSplittingSameDay() {
        val cWed =
            Course(
                id = "c-wed",
                semesterId = sem.id,
                name = "图书馆助理",
                dayOfWeek = 3,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(13),
                source = Source.IMPORT,
                kind = EventKind.SHIFT,
            )
        val cFriAm =
            Course(
                id = "c-fri-am",
                semesterId = sem.id,
                name = "图书馆助理",
                dayOfWeek = 5,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(13, 15),
                source = Source.IMPORT,
                kind = EventKind.SHIFT,
            )
        val cFriPm =
            Course(
                id = "c-fri-pm",
                semesterId = sem.id,
                name = "图书馆助理",
                dayOfWeek = 5,
                startPeriod = 5,
                endPeriod = 7,
                weeks = setOf(13),
                source = Source.IMPORT,
                kind = EventKind.SHIFT,
            )
        val snap = Snapshot(semesters = listOf(sem), courses = listOf(cWed, cFriAm, cFriPm))
        val summary = WorkStudyLogic.summarizeMonth(snap, YearMonth.of(2026, 12), hourlyWage = 23.7)

        val upToToday =
            WorkStudyLogic.planFromLocalShifts(
                summary = summary,
                existingDates = setOf("2026-12-02"),
                maxDate = LocalDate.of(2026, 12, 4),
            )
        assertEquals(1, upToToday.size)
        assertEquals("2026-12-04", upToToday[0].workDate)
        assertEquals(listOf("10:25 - 12:00", "13:45 - 16:05"), upToToday[0].timeSequence)

        val includeFuture =
            WorkStudyLogic.planFromLocalShifts(
                summary = summary,
                existingDates = setOf("2026-12-02"),
                maxDate = null,
            )
        assertEquals(listOf("2026-12-04", "2026-12-18"), includeFuture.map { it.workDate })
    }

    @Test
    fun diffAndPlanLocalToCloudSyncIsMonotonicAndEnforcesHoursGate() {
        val cWed =
            Course(
                id = "c-wed",
                semesterId = sem.id,
                name = "图书馆助理",
                dayOfWeek = 3,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(13),
                source = Source.IMPORT,
                kind = EventKind.SHIFT,
            )
        val cFriAm =
            Course(
                id = "c-fri-am",
                semesterId = sem.id,
                name = "图书馆助理",
                dayOfWeek = 5,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(13),
                source = Source.IMPORT,
                kind = EventKind.SHIFT,
            )
        val cFriPm =
            Course(
                id = "c-fri-pm",
                semesterId = sem.id,
                name = "图书馆助理",
                dayOfWeek = 5,
                startPeriod = 5,
                endPeriod = 7,
                weeks = setOf(13),
                source = Source.IMPORT,
                kind = EventKind.SHIFT,
            )
        val math =
            Course(
                id = "math",
                semesterId = sem.id,
                name = "高等数学",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(13),
                source = Source.IMPORT,
            )

        val base = Snapshot(semesters = listOf(sem), courses = listOf(cWed, cFriAm, cFriPm))
        assertTrue(WorkStudyLogic.diffLocalShiftSnapshots(base, base.copy(courses = base.courses + math)).isEmpty)

        val otherSem = sem.copy(id = "s2", name = "2027春", isCurrent = true)
        val switched = Snapshot(semesters = listOf(sem.copy(isCurrent = false), otherSem), courses = listOf(cWed))
        assertTrue(WorkStudyLogic.diffLocalShiftSnapshots(base, switched).isEmpty)

        // 请假取消周三唯一班：严格单调追加，绝不自动删除远端记录
        val cancelWed = CourseException("ex-w", "c-wed", 13, ExceptionType.CANCEL)
        val afterCancel = base.copy(exceptions = listOf(cancelWed))
        val cancelDelta = WorkStudyLogic.diffLocalShiftSnapshots(base, afterCancel)
        assertEquals(setOf(LocalDate.of(2026, 12, 2)), cancelDelta.emptiedDates)
        val remote =
            listOf(
                WorkStudyTimesheetItem("remote-wed", "j", "2026-12-02", listOf("10:25 - 12:00"), "well", 1.58),
                WorkStudyTimesheetItem("remote-fri", "j", "2026-12-04", listOf("10:25 - 12:00", "13:45 - 16:05"), "well", 3.92),
            )
        val cancelPlan =
            WorkStudyLogic.planLocalToCloudSync(
                snapshot = afterCancel,
                month = YearMonth.of(2026, 12),
                delta = cancelDelta,
                remoteItems = remote,
                hourlyWage = 23.7,
                today = LocalDate.of(2026, 12, 10),
            )
        assertTrue(cancelPlan.toDeleteIds.isEmpty())
        assertTrue(cancelPlan.toSubmit.isEmpty())

        // 新增周四 3 小时班（localTotal = 10h > remote 5.5h）：允许提交 2026-12-03
        val cAdd =
            Course(
                id = "c-thu",
                semesterId = sem.id,
                name = "图书馆助理",
                dayOfWeek = 4,
                startPeriod = 5,
                endPeriod = 7,
                weeks = setOf(13, 15),
                source = Source.IMPORT,
                kind = EventKind.SHIFT,
            )
        val afterAdd = base.copy(courses = base.courses + cAdd)
        val addDelta = WorkStudyLogic.diffLocalShiftSnapshots(base, afterAdd)
        val addPlan =
            WorkStudyLogic.planLocalToCloudSync(
                snapshot = afterAdd,
                month = YearMonth.of(2026, 12),
                delta = addDelta,
                remoteItems = remote,
                hourlyWage = 23.7,
                onePeriodOneHour = true,
                today = LocalDate.of(2026, 12, 10),
            )
        assertTrue(addPlan.toDeleteIds.isEmpty())
        assertEquals(1, addPlan.toSubmit.size)
        assertEquals("2026-12-03", addPlan.toSubmit[0].workDate)
        assertEquals(listOf("13:25 - 16:25"), addPlan.toSubmit[0].timeSequence)

        // 当远端总工时 >= 本地总工时时，严禁推送
        val blockedPlan =
            WorkStudyLogic.planLocalToCloudSync(
                snapshot = afterAdd,
                month = YearMonth.of(2026, 12),
                delta = addDelta,
                remoteItems = remote,
                hourlyWage = 23.7,
                onePeriodOneHour = true,
                today = LocalDate.of(2026, 12, 10),
                remoteTotalHours = 10.0,
            )
        assertTrue(blockedPlan.toSubmit.isEmpty())
    }

    @Test
    fun canPushToCloudAndCompareWithRemoteWorkCorrectly() {
        assertFalse(WorkStudyLogic.canPushToCloud(10.0, 10.0))
        assertFalse(WorkStudyLogic.canPushToCloud(9.5, 10.0))
        assertTrue(WorkStudyLogic.canPushToCloud(10.1, 10.0))

        val summary =
            WorkStudyMonthSummary(
                month = YearMonth.of(2026, 12),
                shifts = emptyList(),
                workedHours = 26.0,
                workedWage = 616.2,
                totalHours = 30.0,
                hourlyWage = 23.7,
                estimatedWage = 711.0,
            )
        val matchedWorked = WorkStudyLogic.compareWithRemote(summary, 26.0)
        assertTrue(matchedWorked.isMatched)
        assertEquals(26.0, matchedWorked.localHours, 1e-4)

        val matchedTotal = WorkStudyLogic.compareWithRemote(summary, 30.0)
        assertTrue(matchedTotal.isMatched)
        assertEquals(30.0, matchedTotal.localHours, 1e-4)

        val diff = WorkStudyLogic.compareWithRemote(summary, 22.0)
        assertEquals(false, diff.isMatched)
        assertEquals(22.0, diff.remoteHours, 1e-4)
        assertEquals(26.0, diff.localHours, 1e-4)
    }

    @Test
    fun diffLocalShiftSnapshotsReturnsEmptyWhenScheduleSliceReferencesUnchanged() {
        val shift =
            Course(
                id = "c-shift",
                semesterId = sem.id,
                name = "图书馆助理",
                dayOfWeek = 3,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(13),
                source = Source.IMPORT,
                kind = EventKind.SHIFT,
            )
        val base = Snapshot(semesters = listOf(sem), courses = listOf(shift))
        val afterNonScheduleEdits =
            base
                .put(Task(id = "t1", title = "写作业"))
                .put(TaskList(id = "l1", name = "学习"))
                .put(
                    Event(
                        id = "e1",
                        title = "社团例会",
                        start = LocalDateTime.of(2026, 12, 2, 19, 0),
                        end = LocalDateTime.of(2026, 12, 2, 20, 0),
                    ),
                )

        assertTrue(base.semesters === afterNonScheduleEdits.semesters)
        assertTrue(base.courses === afterNonScheduleEdits.courses)
        assertTrue(base.exceptions === afterNonScheduleEdits.exceptions)
        assertTrue(WorkStudyLogic.diffLocalShiftSnapshots(base, afterNonScheduleEdits).isEmpty)
        assertTrue(WorkStudyLogic.diffLocalShiftSnapshots(base, base).isEmpty)
    }
}
