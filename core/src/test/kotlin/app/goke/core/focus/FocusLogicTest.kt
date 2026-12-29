package app.goke.core.focus

import app.goke.core.model.Course
import app.goke.core.model.FocusMode
import app.goke.core.model.FocusSession
import app.goke.core.model.FocusSessionStatus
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
}
