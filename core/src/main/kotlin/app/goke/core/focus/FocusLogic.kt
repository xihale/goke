package app.goke.core.focus

import app.goke.core.model.FocusMode
import app.goke.core.model.FocusSession
import app.goke.core.model.FocusSessionStatus
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.util.IdGenerator
import app.goke.core.util.Ids
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

@Serializable
enum class FocusPhase {
    WORK,
    BREAK,
    LONG_BREAK,
    ;

    val isBreak: Boolean
        get() = this == BREAK || this == LONG_BREAK
}

/**
 * Wall-clock focus timer state so backgrounding, screen lock, and tab throttling
 * never introduce timer drift.
 */
data class FocusTimerState(
    val taskId: String,
    val courseId: String? = null,
    val mode: FocusMode = FocusMode.POMODORO,
    val phase: FocusPhase = FocusPhase.WORK,
    val workMinutes: Int = DEFAULT_WORK_MINUTES,
    val breakMinutes: Int = DEFAULT_BREAK_MINUTES,
    val startedAtMs: Long,
    val accumulatedPausedMs: Long = 0L,
    val pausedAtMs: Long? = null,
    val longBreakMinutes: Int = DEFAULT_LONG_BREAK_MINUTES,
    val longBreakInterval: Int = DEFAULT_LONG_BREAK_INTERVAL,
    val completedPomodorosInCycle: Int = 0,
    val autoStartBreak: Boolean = false,
    val autoStartNextWork: Boolean = false,
) {
    val isRunning: Boolean
        get() = pausedAtMs == null

    val normalizedLongBreakInterval: Int
        get() = longBreakInterval.coerceIn(MIN_LONG_BREAK_INTERVAL, MAX_LONG_BREAK_INTERVAL)

    val normalizedCompletedInCycle: Int
        get() = completedPomodorosInCycle.coerceAtLeast(0)

    val currentCycleStep: Int
        get() =
            if (phase.isBreak) {
                normalizedCompletedInCycle.coerceIn(1, normalizedLongBreakInterval)
            } else {
                (normalizedCompletedInCycle + 1).coerceAtMost(normalizedLongBreakInterval)
            }

    val targetDurationMs: Long
        get() =
            when (phase) {
                FocusPhase.WORK -> workMinutes.coerceIn(MIN_WORK_MINUTES, MAX_WORK_MINUTES) * 60_000L
                FocusPhase.BREAK -> breakMinutes.coerceIn(MIN_BREAK_MINUTES, MAX_BREAK_MINUTES) * 60_000L
                FocusPhase.LONG_BREAK -> longBreakMinutes.coerceIn(MIN_BREAK_MINUTES, MAX_BREAK_MINUTES) * 60_000L
            }

    fun nextBreakPhaseAfterWork(): FocusPhase {
        val nextCompleted = normalizedCompletedInCycle + 1
        return if (nextCompleted >= normalizedLongBreakInterval) FocusPhase.LONG_BREAK else FocusPhase.BREAK
    }

    fun nextPhaseState(nowMs: Long): FocusTimerState =
        when (phase) {
            FocusPhase.WORK -> {
                val nextCompleted = normalizedCompletedInCycle + 1
                val nextPhase =
                    if (nextCompleted >= normalizedLongBreakInterval) {
                        FocusPhase.LONG_BREAK
                    } else {
                        FocusPhase.BREAK
                    }
                copy(
                    phase = nextPhase,
                    completedPomodorosInCycle = nextCompleted,
                    startedAtMs = nowMs,
                    accumulatedPausedMs = 0L,
                    pausedAtMs = null,
                )
            }

            FocusPhase.BREAK -> {
                copy(
                    phase = FocusPhase.WORK,
                    completedPomodorosInCycle = normalizedCompletedInCycle,
                    startedAtMs = nowMs,
                    accumulatedPausedMs = 0L,
                    pausedAtMs = null,
                )
            }

            FocusPhase.LONG_BREAK -> {
                copy(
                    phase = FocusPhase.WORK,
                    completedPomodorosInCycle = 0,
                    startedAtMs = nowMs,
                    accumulatedPausedMs = 0L,
                    pausedAtMs = null,
                )
            }
        }

    fun elapsedMs(nowMs: Long): Long {
        val effectiveNow = pausedAtMs ?: nowMs
        return (effectiveNow - startedAtMs - accumulatedPausedMs).coerceAtLeast(0L)
    }

    fun remainingMs(nowMs: Long): Long =
        when (mode) {
            FocusMode.POMODORO -> (targetDurationMs - elapsedMs(nowMs)).coerceAtLeast(0L)
            FocusMode.STOPWATCH -> 0L
        }

    fun progress(nowMs: Long): Float =
        when (mode) {
            FocusMode.POMODORO -> {
                val target = targetDurationMs
                if (target <= 0L) 1f else (elapsedMs(nowMs).toFloat() / target.toFloat()).coerceIn(0f, 1f)
            }

            FocusMode.STOPWATCH -> {
                val cycleMs = 60 * 60_000L
                ((elapsedMs(nowMs) % cycleMs).toFloat() / cycleMs.toFloat()).coerceIn(0f, 1f)
            }
        }

    fun isFinished(nowMs: Long): Boolean = mode == FocusMode.POMODORO && remainingMs(nowMs) <= 0L

    fun expectedFinishAtMs(): Long? {
        if (mode != FocusMode.POMODORO || pausedAtMs != null) return null
        return startedAtMs + accumulatedPausedMs + targetDurationMs
    }

    fun pause(nowMs: Long): FocusTimerState =
        if (pausedAtMs != null) {
            this
        } else {
            copy(pausedAtMs = nowMs.coerceAtLeast(startedAtMs))
        }

    fun resume(nowMs: Long): FocusTimerState {
        val pausedAt = pausedAtMs ?: return this
        val delta = (nowMs - pausedAt).coerceAtLeast(0L)
        return copy(
            accumulatedPausedMs = accumulatedPausedMs + delta,
            pausedAtMs = null,
        )
    }

    /**
     * Converts a finished or manually stopped WORK session into a [FocusSession].
     * Sessions shorter than 1 minute (< 60_000 ms) are discarded (returns null) unless
     * [includeCancelled] is true, in which case they are marked [FocusSessionStatus.CANCELLED]
     * so accidental taps never pollute Focus Statistics.
     */
    fun toFocusSession(
        nowMs: Long,
        ids: IdGenerator = Ids,
        includeCancelled: Boolean = false,
    ): FocusSession? {
        if (phase != FocusPhase.WORK) return null
        val elapsed = elapsedMs(nowMs)
        val clampedElapsed =
            if (mode == FocusMode.POMODORO) {
                elapsed.coerceAtMost(targetDurationMs)
            } else {
                elapsed
            }
        val minutes = (clampedElapsed / 60_000L).toInt()
        if (minutes < MIN_RECORDED_MINUTES) {
            if (!includeCancelled) return null
            return FocusSession(
                id = ids.next(),
                taskId = taskId,
                courseId = courseId,
                mode = mode,
                startedAt = startedAtMs,
                endedAt = nowMs.coerceAtLeast(startedAtMs),
                focusedMinutes = 0,
                status = FocusSessionStatus.CANCELLED,
                updatedAt = nowMs,
            )
        }
        return FocusSession(
            id = ids.next(),
            taskId = taskId,
            courseId = courseId,
            mode = mode,
            startedAt = startedAtMs,
            endedAt = nowMs.coerceAtLeast(startedAtMs),
            focusedMinutes = minutes,
            status = FocusSessionStatus.COMPLETED,
            updatedAt = nowMs,
        )
    }

    companion object {
        const val DEFAULT_WORK_MINUTES = 25
        const val DEFAULT_BREAK_MINUTES = 5
        const val DEFAULT_LONG_BREAK_MINUTES = 15
        const val DEFAULT_LONG_BREAK_INTERVAL = 4
        const val MIN_WORK_MINUTES = 1
        const val MAX_WORK_MINUTES = 180
        const val MIN_BREAK_MINUTES = 1
        const val MAX_BREAK_MINUTES = 60
        const val MIN_LONG_BREAK_INTERVAL = 2
        const val MAX_LONG_BREAK_INTERVAL = 8
        const val MIN_RECORDED_MINUTES = 1
    }
}

enum class FocusRange { WEEK, MONTH, SEMESTER, ALL }

enum class FocusSessionValidationError {
    MISSING_TASK,
    INVALID_DURATION,
    FUTURE_TIMESTAMP,
}

sealed interface FocusSessionBuildResult {
    data class Valid(
        val session: FocusSession,
    ) : FocusSessionBuildResult

    data class Invalid(
        val error: FocusSessionValidationError,
    ) : FocusSessionBuildResult
}

data class DailyFocusPoint(
    val date: LocalDate,
    val focusedMinutes: Int,
    val sessionCount: Int,
)

data class FocusTrendBucket(
    val startDate: LocalDate,
    val endDate: LocalDate,
    val focusedMinutes: Int,
    val sessionCount: Int,
)

enum class FocusTaskLinkState {
    LINKED,
    QUICK_FOCUS,
    DELETED_TASK,
}

data class TaskFocusSummary(
    val taskId: String,
    val taskTitle: String,
    val courseId: String?,
    val courseName: String?,
    val estimateMinutes: Int?,
    val focusedMinutes: Int,
    val sessionCount: Int,
    val done: Boolean,
    val taskLinkState: FocusTaskLinkState =
        when {
            taskId.isBlank() -> FocusTaskLinkState.QUICK_FOCUS
            taskTitle.isNotBlank() -> FocusTaskLinkState.LINKED
            else -> FocusTaskLinkState.DELETED_TASK
        },
)

data class CourseFocusSummary(
    val courseId: String?,
    val courseName: String?,
    val colorIndex: Int?,
    val focusedMinutes: Int,
    val sessionCount: Int,
)

data class FocusTimelineEntry(
    val session: FocusSession,
    val taskTitle: String?,
    val courseName: String?,
    val taskLinkState: FocusTaskLinkState =
        when {
            session.taskId.isBlank() -> FocusTaskLinkState.QUICK_FOCUS
            !taskTitle.isNullOrBlank() -> FocusTaskLinkState.LINKED
            else -> FocusTaskLinkState.DELETED_TASK
        },
)

data class TodayFocusTotals(
    val todayMinutes: Int,
    val todaySessions: Int,
)

data class FocusAnalyticsSummary(
    val todayMinutes: Int,
    val todaySessions: Int,
    val weekMinutes: Int,
    val totalMinutes: Int,
    val totalSessions: Int,
    val dailyTrend: List<DailyFocusPoint>,
    val taskSummaries: List<TaskFocusSummary>,
    val courseSummaries: List<CourseFocusSummary>,
    val timeline: List<FocusTimelineEntry>,
    val range: FocusRange = FocusRange.WEEK,
    val periodMinutes: Int = weekMinutes,
    val periodSessions: Int = totalSessions,
    val trendBuckets: List<FocusTrendBucket> =
        dailyTrend.map {
            FocusTrendBucket(
                startDate = it.date,
                endDate = it.date,
                focusedMinutes = it.focusedMinutes,
                sessionCount = it.sessionCount,
            )
        },
)

object FocusAnalytics {
    const val MIN_MANUAL_MINUTES = 1
    const val MAX_MANUAL_MINUTES = 480
    private const val MONTH_RANGE_DAYS = 30
    private const val FALLBACK_SEMESTER_DAYS = 120
    private const val MULTI_DAY_BUCKET_COUNT = 6

    /**
     * Validates and constructs a manual or edited [FocusSession], ensuring duration is within
     * 1..480 minutes, timestamps are not in the future, and `endedAt` matches `startedAt + focusedMinutes`.
     */
    fun buildManualSession(
        taskId: String?,
        courseId: String?,
        mode: FocusMode,
        date: LocalDate,
        startTime: LocalTime,
        focusedMinutes: Int,
        note: String?,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        existing: FocusSession? = null,
        ids: IdGenerator = Ids,
    ): FocusSessionBuildResult {
        val cleanTaskId = taskId?.trim().orEmpty()
        if (focusedMinutes !in MIN_MANUAL_MINUTES..MAX_MANUAL_MINUTES) {
            return FocusSessionBuildResult.Invalid(FocusSessionValidationError.INVALID_DURATION)
        }
        val startedAt =
            LocalDateTime
                .of(date, startTime)
                .atZone(zone)
                .toInstant()
                .toEpochMilli()
        val endedAt = startedAt + focusedMinutes * 60_000L
        if (startedAt > nowMs || endedAt > nowMs) {
            return FocusSessionBuildResult.Invalid(FocusSessionValidationError.FUTURE_TIMESTAMP)
        }
        val cleanNote = note?.trim()?.takeIf { it.isNotEmpty() }
        val session =
            if (existing != null) {
                existing.copy(
                    taskId = cleanTaskId,
                    courseId = courseId,
                    mode = mode,
                    startedAt = startedAt,
                    endedAt = endedAt,
                    focusedMinutes = focusedMinutes,
                    status = FocusSessionStatus.COMPLETED,
                    updatedAt = nowMs,
                    deletedAt = null,
                    note = cleanNote,
                )
            } else {
                FocusSession(
                    id = ids.next(),
                    taskId = cleanTaskId,
                    courseId = courseId,
                    mode = mode,
                    startedAt = startedAt,
                    endedAt = endedAt,
                    focusedMinutes = focusedMinutes,
                    status = FocusSessionStatus.COMPLETED,
                    updatedAt = nowMs,
                    note = cleanNote,
                )
            }
        return FocusSessionBuildResult.Valid(session)
    }

    /** Returns completed focused minutes keyed by taskId (excluding deleted and <1m cancelled sessions). */
    fun focusedMinutesByTask(snapshot: Snapshot): Map<String, Int> {
        val out = HashMap<String, Int>()
        for (s in snapshot.focusSessions) {
            if (s.deletedAt != null) continue
            if (s.status != FocusSessionStatus.COMPLETED || s.focusedMinutes < FocusTimerState.MIN_RECORDED_MINUTES) continue
            out[s.taskId] = (out[s.taskId] ?: 0) + s.focusedMinutes
        }
        return out
    }

    /** Computes today's completed focus minutes and session count in a single linear pass. */
    fun todayTotals(
        snapshot: Snapshot,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): TodayFocusTotals {
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        var todayMinutes = 0
        var todaySessions = 0
        for (s in snapshot.focusSessions) {
            if (s.deletedAt != null) continue
            if (s.status != FocusSessionStatus.COMPLETED || s.focusedMinutes < FocusTimerState.MIN_RECORDED_MINUTES) continue
            val sessionDate = Instant.ofEpochMilli(s.startedAt).atZone(zone).toLocalDate()
            if (sessionDate == today) {
                todayMinutes += s.focusedMinutes
                todaySessions += 1
            }
        }
        return TodayFocusTotals(
            todayMinutes = todayMinutes,
            todaySessions = todaySessions,
        )
    }

    /** Aggregates focus trends, per-task actual vs estimateMinutes, per-course breakdown, and session timeline. */
    fun summarize(
        snapshot: Snapshot,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        trendDays: Int = 7,
        range: FocusRange = FocusRange.WEEK,
    ): FocusAnalyticsSummary {
        val live = snapshot.live()
        val tasksById = live.tasks.associateBy { it.id }
        val coursesById = live.courses.associateBy { it.id }

        val completed =
            live.focusSessions
                .filter { it.status == FocusSessionStatus.COMPLETED && it.focusedMinutes >= FocusTimerState.MIN_RECORDED_MINUTES }
                .sortedByDescending { it.startedAt }

        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val daysCount = trendDays.coerceAtLeast(1)
        val trendDates = (daysCount - 1 downTo 0).map { today.minusDays(it.toLong()) }
        val trendMinutes = HashMap<LocalDate, Int>(daysCount)
        val trendCounts = HashMap<LocalDate, Int>(daysCount)

        val dateRange = resolveDateWindow(range, today, daysCount, live.currentSemester)

        var todayMinutes = 0
        var todaySessions = 0
        var totalMinutes = 0
        var periodMinutes = 0

        val inRangeSessions = ArrayList<Pair<FocusSession, LocalDate>>(completed.size)
        val taskAgg = LinkedHashMap<String, Pair<Int, Int>>()
        val courseAgg = LinkedHashMap<String?, Pair<Int, Int>>()

        for (s in completed) {
            totalMinutes += s.focusedMinutes
            val sessionDate = Instant.ofEpochMilli(s.startedAt).atZone(zone).toLocalDate()
            if (sessionDate == today) {
                todayMinutes += s.focusedMinutes
                todaySessions += 1
            }
            trendMinutes[sessionDate] = (trendMinutes[sessionDate] ?: 0) + s.focusedMinutes
            trendCounts[sessionDate] = (trendCounts[sessionDate] ?: 0) + 1

            val included =
                if (dateRange == null) {
                    true
                } else {
                    !sessionDate.isBefore(dateRange.first) && !sessionDate.isAfter(dateRange.second)
                }
            if (included) {
                inRangeSessions += s to sessionDate
                periodMinutes += s.focusedMinutes

                val normalizedTaskId = s.taskId.trim()
                val prevTask = taskAgg[normalizedTaskId]
                taskAgg[normalizedTaskId] = ((prevTask?.first ?: 0) + s.focusedMinutes) to ((prevTask?.second ?: 0) + 1)

                val resolvedCourseId = s.courseId ?: tasksById[normalizedTaskId]?.courseId
                val prevCourse = courseAgg[resolvedCourseId]
                courseAgg[resolvedCourseId] = ((prevCourse?.first ?: 0) + s.focusedMinutes) to ((prevCourse?.second ?: 0) + 1)
            }
        }

        val dailyTrend =
            trendDates.map { date ->
                DailyFocusPoint(
                    date = date,
                    focusedMinutes = trendMinutes[date] ?: 0,
                    sessionCount = trendCounts[date] ?: 0,
                )
            }
        val weekMinutes = dailyTrend.sumOf { it.focusedMinutes }

        val trendBuckets =
            buildTrendBuckets(
                range = range,
                today = today,
                dailyTrend = dailyTrend,
                dateWindow = dateRange,
                inRangeSessions = inRangeSessions,
            )

        val taskSummaries =
            taskAgg.entries
                .map { (taskId, pair) ->
                    val task = taskId.takeIf { it.isNotBlank() }?.let { tasksById[it] }
                    val cid = task?.courseId ?: inRangeSessions.firstOrNull { it.first.taskId.trim() == taskId }?.first?.courseId
                    val linkState =
                        when {
                            taskId.isBlank() -> FocusTaskLinkState.QUICK_FOCUS
                            task != null -> FocusTaskLinkState.LINKED
                            else -> FocusTaskLinkState.DELETED_TASK
                        }
                    TaskFocusSummary(
                        taskId = taskId,
                        taskTitle = task?.title.orEmpty(),
                        courseId = cid,
                        courseName = cid?.let { coursesById[it]?.name },
                        estimateMinutes = task?.estimateMinutes,
                        focusedMinutes = pair.first,
                        sessionCount = pair.second,
                        done = task?.done ?: false,
                        taskLinkState = linkState,
                    )
                }.sortedByDescending { it.focusedMinutes }

        val courseSummaries =
            courseAgg.entries
                .map { (courseId, pair) ->
                    val course = courseId?.let { coursesById[it] }
                    CourseFocusSummary(
                        courseId = courseId,
                        courseName = course?.name,
                        colorIndex = course?.colorIndex,
                        focusedMinutes = pair.first,
                        sessionCount = pair.second,
                    )
                }.sortedByDescending { it.focusedMinutes }

        val timeline =
            inRangeSessions.map { (s, _) ->
                val normalizedTaskId = s.taskId.trim()
                val task = normalizedTaskId.takeIf { it.isNotBlank() }?.let { tasksById[it] }
                val cid = s.courseId ?: task?.courseId
                val linkState =
                    when {
                        normalizedTaskId.isBlank() -> FocusTaskLinkState.QUICK_FOCUS
                        task != null -> FocusTaskLinkState.LINKED
                        else -> FocusTaskLinkState.DELETED_TASK
                    }
                FocusTimelineEntry(
                    session = s,
                    taskTitle = task?.title,
                    courseName = cid?.let { coursesById[it]?.name },
                    taskLinkState = linkState,
                )
            }

        return FocusAnalyticsSummary(
            todayMinutes = todayMinutes,
            todaySessions = todaySessions,
            weekMinutes = weekMinutes,
            totalMinutes = totalMinutes,
            totalSessions = completed.size,
            dailyTrend = dailyTrend,
            taskSummaries = taskSummaries,
            courseSummaries = courseSummaries,
            timeline = timeline,
            range = range,
            periodMinutes = periodMinutes,
            periodSessions = inRangeSessions.size,
            trendBuckets = trendBuckets,
        )
    }

    private fun resolveDateWindow(
        range: FocusRange,
        today: LocalDate,
        weekDays: Int,
        currentSemester: Semester?,
    ): Pair<LocalDate, LocalDate>? =
        when (range) {
            FocusRange.WEEK -> {
                today.minusDays((weekDays - 1).toLong()) to today
            }

            FocusRange.MONTH -> {
                today.minusDays((MONTH_RANGE_DAYS - 1).toLong()) to today
            }

            FocusRange.SEMESTER -> {
                if (currentSemester != null) {
                    val start = currentSemester.week1Monday
                    val weeks = currentSemester.totalWeeks.coerceAtLeast(1).toLong()
                    val end = start.plusWeeks(weeks).minusDays(1)
                    start to end
                } else {
                    today.minusDays((FALLBACK_SEMESTER_DAYS - 1).toLong()) to today
                }
            }

            FocusRange.ALL -> {
                null
            }
        }

    private fun buildTrendBuckets(
        range: FocusRange,
        today: LocalDate,
        dailyTrend: List<DailyFocusPoint>,
        dateWindow: Pair<LocalDate, LocalDate>?,
        inRangeSessions: List<Pair<FocusSession, LocalDate>>,
    ): List<FocusTrendBucket> {
        if (range == FocusRange.WEEK) {
            return dailyTrend.map {
                FocusTrendBucket(
                    startDate = it.date,
                    endDate = it.date,
                    focusedMinutes = it.focusedMinutes,
                    sessionCount = it.sessionCount,
                )
            }
        }
        val (start, end) =
            when {
                dateWindow != null -> {
                    dateWindow
                }

                inRangeSessions.isEmpty() -> {
                    return dailyTrend.map {
                        FocusTrendBucket(
                            startDate = it.date,
                            endDate = it.date,
                            focusedMinutes = 0,
                            sessionCount = 0,
                        )
                    }
                }

                else -> {
                    val minDate = inRangeSessions.minOf { it.second }
                    val maxDate = maxOf(today, inRangeSessions.maxOf { it.second })
                    minDate to maxDate
                }
            }
        val totalDays = (ChronoUnit.DAYS.between(start, end) + 1).coerceAtLeast(1)
        if (totalDays <= 7L) {
            val bucketStart = end.minusDays(6)
            val bounds =
                (0 until 7).map { offset ->
                    val d = bucketStart.plusDays(offset.toLong())
                    d to d
                }
            return aggregateIntoBuckets(bounds, inRangeSessions)
        }
        val bucketCount = MULTI_DAY_BUCKET_COUNT.coerceAtMost(totalDays.toInt())
        val bounds =
            (0 until bucketCount).map { i ->
                val fromOffset = (i * totalDays) / bucketCount
                val toOffset = (((i + 1) * totalDays) / bucketCount - 1).coerceAtLeast(fromOffset)
                start.plusDays(fromOffset) to start.plusDays(toOffset)
            }
        return aggregateIntoBuckets(bounds, inRangeSessions)
    }

    private fun aggregateIntoBuckets(
        bounds: List<Pair<LocalDate, LocalDate>>,
        sessions: List<Pair<FocusSession, LocalDate>>,
    ): List<FocusTrendBucket> {
        val minutes = IntArray(bounds.size)
        val counts = IntArray(bounds.size)
        for ((session, date) in sessions) {
            val idx = bounds.indexOfFirst { (s, e) -> !date.isBefore(s) && !date.isAfter(e) }
            if (idx >= 0) {
                minutes[idx] += session.focusedMinutes
                counts[idx] += 1
            }
        }
        return bounds.mapIndexed { idx, (s, e) ->
            FocusTrendBucket(
                startDate = s,
                endDate = e,
                focusedMinutes = minutes[idx],
                sessionCount = counts[idx],
            )
        }
    }
}
