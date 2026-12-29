package app.goke.core.focus

import app.goke.core.model.Course
import app.goke.core.model.FocusMode
import app.goke.core.model.FocusSession
import app.goke.core.model.FocusSessionStatus
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.core.sync.SyncCodec
import app.goke.core.sync.WireRecord
import app.goke.core.util.IdGenerator
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

class FocusLogicTest {
    private val fixedIds = IdGenerator { "fs-1" }

    @Test
    fun `wall clock timer stays accurate across pause and backgrounding`() {
        val start = 1_700_000_000_000L
        var timer =
            FocusTimerState(
                taskId = "t1",
                courseId = "c1",
                mode = FocusMode.POMODORO,
                workMinutes = 25,
                breakMinutes = 5,
                startedAtMs = start,
            )

        // 10 minutes elapsed while app was backgrounded/locked
        val t1 = start + 10 * 60_000L
        assertEquals(10 * 60_000L, timer.elapsedMs(t1))
        assertEquals(15 * 60_000L, timer.remainingMs(t1))
        assertFalse(timer.isFinished(t1))

        // Pause for 4 minutes
        timer = timer.pause(t1)
        val t2 = t1 + 4 * 60_000L
        assertEquals(10 * 60_000L, timer.elapsedMs(t2))
        assertEquals(15 * 60_000L, timer.remainingMs(t2))

        // Resume and run another 15 minutes -> hits 25 minutes exactly
        timer = timer.resume(t2)
        val t3 = t2 + 15 * 60_000L
        assertEquals(25 * 60_000L, timer.elapsedMs(t3))
        assertEquals(0L, timer.remainingMs(t3))
        assertTrue(timer.isFinished(t3))

        val session = timer.toFocusSession(t3, fixedIds)
        assertNotNull(session)
        assertEquals(25, session!!.focusedMinutes)
        assertEquals(FocusSessionStatus.COMPLETED, session.status)
        assertEquals("t1", session.taskId)
        assertEquals("c1", session.courseId)
    }

    @Test
    fun `sessions shorter than one minute are discarded or marked cancelled`() {
        val start = 1_700_000_000_000L
        val timer =
            FocusTimerState(
                taskId = "t1",
                mode = FocusMode.STOPWATCH,
                startedAtMs = start,
            )
        val after45s = start + 45_000L

        assertNull(timer.toFocusSession(after45s, fixedIds, includeCancelled = false))

        val cancelled = timer.toFocusSession(after45s, fixedIds, includeCancelled = true)
        assertNotNull(cancelled)
        assertEquals(FocusSessionStatus.CANCELLED, cancelled!!.status)
        assertEquals(0, cancelled.focusedMinutes)
    }

    @Test
    fun `sync codec round trips focus session and skips unknown record types`() {
        val session =
            FocusSession(
                id = "fs-sync-1",
                taskId = "task-42",
                courseId = "course-7",
                mode = FocusMode.STOPWATCH,
                startedAt = 1_700_000_000_000L,
                endedAt = 1_700_001_800_000L,
                focusedMinutes = 30,
                status = FocusSessionStatus.COMPLETED,
                updatedAt = 1_700_001_800_000L,
            )

        val wire = SyncCodec.encode(session)
        assertEquals("FocusSession", wire.kind)
        assertEquals("fs-sync-1", wire.id)
        val decoded = SyncCodec.decode(wire)
        assertEquals(session, decoded)

        // Forward compatibility: unknown future wire record safely decodes to null
        val unknownWire =
            WireRecord(
                id = "future-1",
                kind = "FutureRecord",
                data =
                    buildJsonObject {
                        put("_t", "futureRecord")
                        put("id", "future-1")
                        put("updatedAt", 1_700_000_000_000L)
                    },
                updatedAt = 1_700_000_000_000L,
            )
        assertNull(SyncCodec.decode(unknownWire))
    }

    @Test
    fun `analytics summarizes daily trend per task estimate and per course totals`() {
        val zone = ZoneOffset.UTC
        val today = LocalDate.of(2026, 10, 15)
        val nowMs = today.atTime(18, 0).toInstant(zone).toEpochMilli()
        val yesterdayMs =
            today
                .minusDays(1)
                .atTime(14, 0)
                .toInstant(zone)
                .toEpochMilli()

        val course =
            Course(
                id = "c-math",
                semesterId = "sem-1",
                name = "高等数学",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1, 2),
                colorIndex = 2,
            )
        val task1 =
            Task(
                id = "t-hw",
                title = "微积分作业",
                courseId = "c-math",
                estimateMinutes = 60,
            )
        val task2 =
            Task(
                id = "t-lab",
                title = "实验报告",
                estimateMinutes = 90,
            )
        val sessions =
            listOf(
                FocusSession(
                    id = "s1",
                    taskId = "t-hw",
                    courseId = "c-math",
                    mode = FocusMode.POMODORO,
                    startedAt = nowMs - 30 * 60_000L,
                    endedAt = nowMs - 5 * 60_000L,
                    focusedMinutes = 25,
                    status = FocusSessionStatus.COMPLETED,
                ),
                FocusSession(
                    id = "s2",
                    taskId = "t-hw",
                    courseId = "c-math",
                    mode = FocusMode.STOPWATCH,
                    startedAt = yesterdayMs,
                    endedAt = yesterdayMs + 20 * 60_000L,
                    focusedMinutes = 20,
                    status = FocusSessionStatus.COMPLETED,
                ),
                FocusSession(
                    id = "s3",
                    taskId = "t-lab",
                    courseId = null,
                    mode = FocusMode.STOPWATCH,
                    startedAt = nowMs - 60 * 60_000L,
                    endedAt = nowMs - 30 * 60_000L,
                    focusedMinutes = 30,
                    status = FocusSessionStatus.COMPLETED,
                ),
                // Cancelled <1m session must be excluded from statistics
                FocusSession(
                    id = "s-cancelled",
                    taskId = "t-hw",
                    courseId = "c-math",
                    mode = FocusMode.POMODORO,
                    startedAt = nowMs - 10_000L,
                    endedAt = nowMs,
                    focusedMinutes = 0,
                    status = FocusSessionStatus.CANCELLED,
                ),
            )

        val snap = Snapshot(courses = listOf(course), tasks = listOf(task1, task2), focusSessions = sessions)
        val summary = FocusAnalytics.summarize(snap, nowMs, zone, trendDays = 7)

        assertEquals(55, summary.todayMinutes)
        assertEquals(2, summary.todaySessions)
        assertEquals(75, summary.weekMinutes)
        assertEquals(3, summary.totalSessions)
        assertEquals(7, summary.dailyTrend.size)
        assertEquals(55, summary.dailyTrend.last().focusedMinutes)
        assertEquals(20, summary.dailyTrend[summary.dailyTrend.size - 2].focusedMinutes)

        assertEquals(2, summary.taskSummaries.size)
        val hwSummary = summary.taskSummaries.first { it.taskId == "t-hw" }
        assertEquals(45, hwSummary.focusedMinutes)
        assertEquals(60, hwSummary.estimateMinutes)
        assertEquals("高等数学", hwSummary.courseName)

        assertEquals(2, summary.courseSummaries.size)
        val mathCourse = summary.courseSummaries.first { it.courseId == "c-math" }
        assertEquals(45, mathCourse.focusedMinutes)

        assertEquals(3, summary.timeline.size)
        assertEquals(
            "s1",
            summary.timeline
                .first()
                .session.id,
        )
        assertEquals(
            Instant.ofEpochMilli(yesterdayMs).toEpochMilli(),
            summary.timeline
                .last()
                .session.startedAt,
        )
    }

    @Test
    fun `todayTotals matches summarize while skipping deleted cancelled and sub-minute sessions`() {
        val zone = ZoneOffset.UTC
        val today = LocalDate.of(2026, 10, 15)
        val nowMs = today.atTime(18, 0).toInstant(zone).toEpochMilli()
        val yesterdayMs =
            today
                .minusDays(1)
                .atTime(22, 0)
                .toInstant(zone)
                .toEpochMilli()

        val sessions =
            listOf(
                FocusSession(
                    id = "s-today-1",
                    taskId = "t1",
                    mode = FocusMode.POMODORO,
                    startedAt = nowMs - 40 * 60_000L,
                    endedAt = nowMs - 15 * 60_000L,
                    focusedMinutes = 25,
                    status = FocusSessionStatus.COMPLETED,
                ),
                FocusSession(
                    id = "s-today-2",
                    taskId = "t2",
                    mode = FocusMode.STOPWATCH,
                    startedAt = nowMs - 15 * 60_000L,
                    endedAt = nowMs,
                    focusedMinutes = 15,
                    status = FocusSessionStatus.COMPLETED,
                ),
                FocusSession(
                    id = "s-yesterday",
                    taskId = "t1",
                    mode = FocusMode.POMODORO,
                    startedAt = yesterdayMs,
                    endedAt = yesterdayMs + 30 * 60_000L,
                    focusedMinutes = 30,
                    status = FocusSessionStatus.COMPLETED,
                ),
                FocusSession(
                    id = "s-deleted",
                    taskId = "t1",
                    mode = FocusMode.POMODORO,
                    startedAt = nowMs - 50 * 60_000L,
                    endedAt = nowMs - 25 * 60_000L,
                    focusedMinutes = 25,
                    status = FocusSessionStatus.COMPLETED,
                    deletedAt = nowMs,
                ),
                FocusSession(
                    id = "s-cancelled",
                    taskId = "t1",
                    mode = FocusMode.POMODORO,
                    startedAt = nowMs - 10 * 60_000L,
                    endedAt = nowMs - 5 * 60_000L,
                    focusedMinutes = 5,
                    status = FocusSessionStatus.CANCELLED,
                ),
                FocusSession(
                    id = "s-sub-minute",
                    taskId = "t1",
                    mode = FocusMode.STOPWATCH,
                    startedAt = nowMs - 30_000L,
                    endedAt = nowMs,
                    focusedMinutes = 0,
                    status = FocusSessionStatus.COMPLETED,
                ),
            )
        val snap = Snapshot(focusSessions = sessions)
        val summary = FocusAnalytics.summarize(snap, nowMs, zone, trendDays = 7)
        val totals = FocusAnalytics.todayTotals(snap, nowMs, zone)

        assertEquals(summary.todayMinutes, totals.todayMinutes)
        assertEquals(summary.todaySessions, totals.todaySessions)
        assertEquals(40, totals.todayMinutes)
        assertEquals(2, totals.todaySessions)

        val emptyTotals = FocusAnalytics.todayTotals(Snapshot(), nowMs, zone)
        assertEquals(TodayFocusTotals(todayMinutes = 0, todaySessions = 0), emptyTotals)
    }

    @Test
    fun `long break phase and pomodoro cycle transitions increment and reset accurately`() {
        assertFalse(FocusPhase.WORK.isBreak)
        assertTrue(FocusPhase.BREAK.isBreak)
        assertTrue(FocusPhase.LONG_BREAK.isBreak)

        val start = 1_700_000_000_000L
        var state =
            FocusTimerState(
                taskId = "t-cycle",
                mode = FocusMode.POMODORO,
                phase = FocusPhase.WORK,
                workMinutes = 50,
                breakMinutes = 10,
                longBreakMinutes = 20,
                longBreakInterval = 4,
                startedAtMs = start,
            )

        assertEquals(1, state.currentCycleStep)
        assertEquals(50 * 60_000L, state.targetDurationMs)

        // Complete 3 work + short break rounds
        for (round in 1..3) {
            val afterWork = state.nextPhaseState(start + round * 60_000L)
            assertEquals(FocusPhase.BREAK, afterWork.phase)
            assertEquals(round, afterWork.completedPomodorosInCycle)
            assertEquals(round, afterWork.currentCycleStep)
            assertEquals(10 * 60_000L, afterWork.targetDurationMs)
            assertNull(afterWork.toFocusSession(afterWork.startedAtMs + 10 * 60_000L, fixedIds))

            state = afterWork.nextPhaseState(afterWork.startedAtMs + 10 * 60_000L)
            assertEquals(FocusPhase.WORK, state.phase)
            assertEquals(round, state.completedPomodorosInCycle)
            assertEquals(round + 1, state.currentCycleStep)
        }

        // 4th work completion triggers LONG_BREAK
        val longBreak = state.nextPhaseState(start + 500_000L)
        assertEquals(FocusPhase.LONG_BREAK, longBreak.phase)
        assertEquals(4, longBreak.completedPomodorosInCycle)
        assertEquals(4, longBreak.currentCycleStep)
        assertEquals(20 * 60_000L, longBreak.targetDurationMs)
        assertNull(longBreak.toFocusSession(longBreak.startedAtMs + 20 * 60_000L, fixedIds))

        // Completing LONG_BREAK resets cycle counter to 0 for next work phase
        val nextCycleWork = longBreak.nextPhaseState(longBreak.startedAtMs + 20 * 60_000L)
        assertEquals(FocusPhase.WORK, nextCycleWork.phase)
        assertEquals(0, nextCycleWork.completedPomodorosInCycle)
        assertEquals(1, nextCycleWork.currentCycleStep)
        assertEquals(50, nextCycleWork.workMinutes)
    }

    @Test
    fun `focus session note round trips and legacy payload without note decodes to null`() {
        val withNote =
            FocusSession(
                id = "fs-note-1",
                taskId = "task-1",
                courseId = "course-1",
                mode = FocusMode.POMODORO,
                startedAt = 1_700_000_000_000L,
                endedAt = 1_700_002_700_000L,
                focusedMinutes = 45,
                status = FocusSessionStatus.COMPLETED,
                updatedAt = 1_700_002_700_000L,
                note = "完成第3章习题与错题复盘",
            )
        val decodedWithNote = SyncCodec.decode(SyncCodec.encode(withNote)) as? FocusSession
        assertEquals(withNote, decodedWithNote)
        assertEquals("完成第3章习题与错题复盘", decodedWithNote?.note)

        val legacyWire =
            WireRecord(
                id = "fs-legacy-1",
                kind = "FocusSession",
                data =
                    buildJsonObject {
                        put("_t", "focusSession")
                        put("id", "fs-legacy-1")
                        put("taskId", "task-legacy")
                        put("mode", "POMODORO")
                        put("startedAt", 1_700_000_000_000L)
                        put("endedAt", 1_700_001_500_000L)
                        put("focusedMinutes", 25)
                        put("status", "COMPLETED")
                        put("updatedAt", 1_700_001_500_000L)
                    },
                updatedAt = 1_700_001_500_000L,
            )
        val decodedLegacy = SyncCodec.decode(legacyWire) as? FocusSession
        assertNotNull(decodedLegacy)
        assertEquals("fs-legacy-1", decodedLegacy!!.id)
        assertNull(decodedLegacy.note)
    }

    @Test
    fun `summarize filters totals trend buckets courses tasks and timeline across ranges`() {
        val zone = ZoneOffset.UTC
        val today = LocalDate.of(2026, 11, 20)
        val nowMs = today.atTime(18, 0).toInstant(zone).toEpochMilli()

        val semester =
            Semester(
                id = "sem-fall",
                name = "2026 秋",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 18,
                isCurrent = true,
            )
        val cMath = Course(id = "c-math", semesterId = semester.id, name = "高等数学", dayOfWeek = 1, startPeriod = 1, endPeriod = 2, weeks = setOf(1))
        val cCs = Course(id = "c-cs", semesterId = semester.id, name = "操作系统", dayOfWeek = 2, startPeriod = 3, endPeriod = 4, weeks = setOf(1))
        val tWeek = Task(id = "t-week", title = "本周作业", courseId = cMath.id, estimateMinutes = 60)
        val tMonth = Task(id = "t-month", title = "月内实验", courseId = cCs.id, estimateMinutes = 90)
        val tSem = Task(id = "t-sem", title = "期中复习", courseId = cMath.id, estimateMinutes = 120)
        val tOld = Task(id = "t-old", title = "上学期整理", courseId = cCs.id)

        fun sessionAt(
            id: String,
            task: Task,
            daysAgo: Long,
            minutes: Int,
        ): FocusSession {
            val start =
                today
                    .minusDays(daysAgo)
                    .atTime(10, 0)
                    .toInstant(zone)
                    .toEpochMilli()
            return FocusSession(
                id = id,
                taskId = task.id,
                courseId = task.courseId,
                mode = FocusMode.POMODORO,
                startedAt = start,
                endedAt = start + minutes * 60_000L,
                focusedMinutes = minutes,
                status = FocusSessionStatus.COMPLETED,
            )
        }

        val snap =
            Snapshot(
                semesters = listOf(semester),
                courses = listOf(cMath, cCs),
                tasks = listOf(tWeek, tMonth, tSem, tOld),
                focusSessions =
                    listOf(
                        sessionAt("s-week", tWeek, daysAgo = 2, minutes = 25),
                        sessionAt("s-month", tMonth, daysAgo = 15, minutes = 40),
                        sessionAt("s-sem", tSem, daysAgo = 50, minutes = 55),
                        sessionAt("s-old", tOld, daysAgo = 150, minutes = 30),
                    ),
            )

        val weekSummary = FocusAnalytics.summarize(snap, nowMs, zone, range = FocusRange.WEEK)
        assertEquals(FocusRange.WEEK, weekSummary.range)
        assertEquals(25, weekSummary.periodMinutes)
        assertEquals(1, weekSummary.periodSessions)
        assertEquals(150, weekSummary.totalMinutes)
        assertEquals(4, weekSummary.totalSessions)
        assertEquals(7, weekSummary.trendBuckets.size)
        assertEquals(25, weekSummary.trendBuckets.sumOf { it.focusedMinutes })
        assertEquals(listOf("s-week"), weekSummary.timeline.map { it.session.id })
        assertEquals(listOf("c-math"), weekSummary.courseSummaries.map { it.courseId })
        assertEquals(listOf("t-week"), weekSummary.taskSummaries.map { it.taskId })

        val monthSummary = FocusAnalytics.summarize(snap, nowMs, zone, range = FocusRange.MONTH)
        assertEquals(65, monthSummary.periodMinutes)
        assertEquals(2, monthSummary.periodSessions)
        assertEquals(65, monthSummary.trendBuckets.sumOf { it.focusedMinutes })
        assertEquals(listOf("s-week", "s-month"), monthSummary.timeline.map { it.session.id })
        assertEquals(2, monthSummary.courseSummaries.size)
        assertEquals(2, monthSummary.taskSummaries.size)

        val semSummary = FocusAnalytics.summarize(snap, nowMs, zone, range = FocusRange.SEMESTER)
        assertEquals(120, semSummary.periodMinutes)
        assertEquals(3, semSummary.periodSessions)
        assertEquals(120, semSummary.trendBuckets.sumOf { it.focusedMinutes })
        assertEquals(listOf("s-week", "s-month", "s-sem"), semSummary.timeline.map { it.session.id })
        assertEquals(80, semSummary.courseSummaries.first { it.courseId == "c-math" }.focusedMinutes)

        val allSummary = FocusAnalytics.summarize(snap, nowMs, zone, range = FocusRange.ALL)
        assertEquals(150, allSummary.periodMinutes)
        assertEquals(4, allSummary.periodSessions)
        assertEquals(150, allSummary.trendBuckets.sumOf { it.focusedMinutes })
        assertEquals(listOf("s-week", "s-month", "s-sem", "s-old"), allSummary.timeline.map { it.session.id })
    }

    @Test
    fun `summarize classifies linked tasks quick focus sessions and deleted tasks distinctly`() {
        val zone = ZoneOffset.UTC
        val today = LocalDate.of(2026, 11, 20)
        val nowMs = today.atTime(18, 0).toInstant(zone).toEpochMilli()

        val liveTask = Task(id = "t-live", title = "高等数学作业", estimateMinutes = 60)
        val sessions =
            listOf(
                FocusSession(
                    id = "s-quick",
                    taskId = "",
                    mode = FocusMode.POMODORO,
                    startedAt = nowMs - 25 * 60_000L,
                    endedAt = nowMs,
                    focusedMinutes = 25,
                    status = FocusSessionStatus.COMPLETED,
                ),
                FocusSession(
                    id = "s-deleted",
                    taskId = "t-removed",
                    mode = FocusMode.STOPWATCH,
                    startedAt = nowMs - 60 * 60_000L,
                    endedAt = nowMs - 40 * 60_000L,
                    focusedMinutes = 20,
                    status = FocusSessionStatus.COMPLETED,
                ),
                FocusSession(
                    id = "s-live",
                    taskId = liveTask.id,
                    mode = FocusMode.POMODORO,
                    startedAt = nowMs - 100 * 60_000L,
                    endedAt = nowMs - 65 * 60_000L,
                    focusedMinutes = 35,
                    status = FocusSessionStatus.COMPLETED,
                ),
            )
        val snap = Snapshot(tasks = listOf(liveTask), focusSessions = sessions)
        val summary = FocusAnalytics.summarize(snap, nowMs, zone, range = FocusRange.WEEK)

        assertEquals(3, summary.taskSummaries.size)
        val liveSummary = summary.taskSummaries.first { it.taskId == liveTask.id }
        assertEquals(FocusTaskLinkState.LINKED, liveSummary.taskLinkState)
        assertEquals("高等数学作业", liveSummary.taskTitle)

        val quickSummary = summary.taskSummaries.first { it.taskId == "" }
        assertEquals(FocusTaskLinkState.QUICK_FOCUS, quickSummary.taskLinkState)
        assertEquals("", quickSummary.taskTitle)
        assertEquals(25, quickSummary.focusedMinutes)

        val deletedSummary = summary.taskSummaries.first { it.taskId == "t-removed" }
        assertEquals(FocusTaskLinkState.DELETED_TASK, deletedSummary.taskLinkState)
        assertEquals("", deletedSummary.taskTitle)
        assertEquals(20, deletedSummary.focusedMinutes)

        val timelineById = summary.timeline.associateBy { it.session.id }
        assertEquals(FocusTaskLinkState.QUICK_FOCUS, timelineById.getValue("s-quick").taskLinkState)
        assertNull(timelineById.getValue("s-quick").taskTitle)
        assertEquals(FocusTaskLinkState.DELETED_TASK, timelineById.getValue("s-deleted").taskLinkState)
        assertNull(timelineById.getValue("s-deleted").taskTitle)
        assertEquals(FocusTaskLinkState.LINKED, timelineById.getValue("s-live").taskLinkState)
        assertEquals("高等数学作业", timelineById.getValue("s-live").taskTitle)
    }

    @Test
    fun `buildManualSession validates inputs computes endedAt and supports in-place editing`() {
        val zone = ZoneOffset.UTC
        val today = LocalDate.of(2026, 11, 20)
        val nowMs = today.atTime(16, 0).toInstant(zone).toEpochMilli()

        // Blank or null taskId normalizes to "" for Quick Focus sessions
        val blankTaskRes =
            FocusAnalytics.buildManualSession(
                taskId = " ",
                courseId = null,
                mode = FocusMode.POMODORO,
                date = today,
                startTime = LocalTime.of(14, 0),
                focusedMinutes = 30,
                note = "自由学习",
                nowMs = nowMs,
                zone = zone,
                ids = fixedIds,
            )
        assertTrue(blankTaskRes is FocusSessionBuildResult.Valid)
        val quickFromBlank = (blankTaskRes as FocusSessionBuildResult.Valid).session
        assertEquals("", quickFromBlank.taskId)
        assertEquals(30, quickFromBlank.focusedMinutes)
        assertEquals("自由学习", quickFromBlank.note)

        val nullTaskRes =
            FocusAnalytics.buildManualSession(
                taskId = null,
                courseId = null,
                mode = FocusMode.STOPWATCH,
                date = today,
                startTime = LocalTime.of(13, 0),
                focusedMinutes = 20,
                note = null,
                nowMs = nowMs,
                zone = zone,
                ids = fixedIds,
            )
        assertTrue(nullTaskRes is FocusSessionBuildResult.Valid)
        assertEquals("", (nullTaskRes as FocusSessionBuildResult.Valid).session.taskId)

        // Duration below 1 or above 480
        assertEquals(
            FocusSessionBuildResult.Invalid(FocusSessionValidationError.INVALID_DURATION),
            FocusAnalytics.buildManualSession(
                taskId = "t1",
                courseId = null,
                mode = FocusMode.POMODORO,
                date = today,
                startTime = LocalTime.of(14, 0),
                focusedMinutes = 0,
                note = null,
                nowMs = nowMs,
                zone = zone,
            ),
        )
        assertEquals(
            FocusSessionBuildResult.Invalid(FocusSessionValidationError.INVALID_DURATION),
            FocusAnalytics.buildManualSession(
                taskId = "t1",
                courseId = null,
                mode = FocusMode.POMODORO,
                date = today,
                startTime = LocalTime.of(6, 0),
                focusedMinutes = 481,
                note = null,
                nowMs = nowMs,
                zone = zone,
            ),
        )

        // Future start or end timestamp rejected
        assertEquals(
            FocusSessionBuildResult.Invalid(FocusSessionValidationError.FUTURE_TIMESTAMP),
            FocusAnalytics.buildManualSession(
                taskId = "t1",
                courseId = null,
                mode = FocusMode.STOPWATCH,
                date = today,
                startTime = LocalTime.of(15, 45),
                focusedMinutes = 30,
                note = null,
                nowMs = nowMs,
                zone = zone,
            ),
        )

        // Valid creation trims note and computes endedAt = startedAt + focusedMinutes
        val createdRes =
            FocusAnalytics.buildManualSession(
                taskId = "t1",
                courseId = "c1",
                mode = FocusMode.POMODORO,
                date = today,
                startTime = LocalTime.of(14, 15),
                focusedMinutes = 45,
                note = "  刷完第 4 章  ",
                nowMs = nowMs,
                zone = zone,
                ids = fixedIds,
            )
        assertTrue(createdRes is FocusSessionBuildResult.Valid)
        val created = (createdRes as FocusSessionBuildResult.Valid).session
        assertEquals("fs-1", created.id)
        assertEquals(45, created.focusedMinutes)
        assertEquals(created.startedAt + 45 * 60_000L, created.endedAt)
        assertEquals("刷完第 4 章", created.note)

        // Editing preserves id, supports unlinking to Quick Focus (""), and normalizes blank note to null
        val editedRes =
            FocusAnalytics.buildManualSession(
                taskId = "",
                courseId = "c2",
                mode = FocusMode.STOPWATCH,
                date = today,
                startTime = LocalTime.of(13, 0),
                focusedMinutes = 60,
                note = "   ",
                nowMs = nowMs,
                zone = zone,
                existing = created,
            )
        assertTrue(editedRes is FocusSessionBuildResult.Valid)
        val edited = (editedRes as FocusSessionBuildResult.Valid).session
        assertEquals("fs-1", edited.id)
        assertEquals("", edited.taskId)
        assertEquals("c2", edited.courseId)
        assertEquals(FocusMode.STOPWATCH, edited.mode)
        assertEquals(60, edited.focusedMinutes)
        assertEquals(edited.startedAt + 60 * 60_000L, edited.endedAt)
        assertNull(edited.note)
    }
}
