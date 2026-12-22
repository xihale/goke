package app.goke.core.agenda

import app.goke.core.model.Task
import app.goke.core.todo.TaskLogic
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Filter options for the collapsible unscheduled todo drawer in Day / 3-Day timeline modes. */
enum class UnscheduledFilter {
    TODAY,
    INBOX,
    ALL,
}

/** A timed agenda item positioned on a 24-hour day column with side-by-side overlap sub-column metadata. */
data class TimelinePositionedItem(
    val item: AgendaItem,
    val startMinute: Int,
    val endMinute: Int,
    val columnIndex: Int,
    val columnCount: Int,
) {
    val durationMinutes: Int get() = (endMinute - startMinute).coerceAtLeast(TimelineLayout.MIN_VISUAL_MINUTES)
}

/** Partitioned and laid-out timeline representation for a single calendar day. */
data class TimelineDayLayout(
    val date: LocalDate,
    val allDayItems: List<AgendaItem>,
    val timedItems: List<TimelinePositionedItem>,
)

/**
 * Pure layout, overlap-column assignment, 15-minute snapping, and unscheduled-task filtering
 * for Day and 3-Day vertical timeline views.
 */
object TimelineLayout {
    const val MINUTES_PER_DAY = 24 * 60
    const val SNAP_STEP_MINUTES = 15
    const val MIN_VISUAL_MINUTES = 15
    const val MIN_BLOCK_MINUTES = 15
    const val MAX_BLOCK_MINUTES = 12 * 60
    const val DEFAULT_SCROLL_MINUTE = 8 * 60

    /**
     * Filters open top-level tasks without a scheduled `blockStart` for the unscheduled drawer.
     * Sorted by overdue first, due ascending (nulls last), priority descending, then sortOrder ascending.
     */
    fun unscheduledTasks(
        tasks: List<Task>,
        filter: UnscheduledFilter,
        now: LocalDateTime,
    ): List<Task> {
        val today = now.toLocalDate()
        val openUnscheduled =
            TaskLogic
                .topLevel(tasks)
                .filter { !it.done && it.blockStart == null }
        val filtered =
            when (filter) {
                UnscheduledFilter.TODAY -> {
                    openUnscheduled.filter { t ->
                        TaskLogic.isOverdue(t, now) ||
                            TaskLogic.dueDate(t) == today ||
                            t.startDate == today
                    }
                }

                UnscheduledFilter.INBOX -> {
                    openUnscheduled.filter { t ->
                        t.due == null && t.startDate == null
                    }
                }

                UnscheduledFilter.ALL -> {
                    openUnscheduled
                }
            }
        return filtered.sortedWith(
            compareBy<Task>(
                { !TaskLogic.isOverdue(it, now) },
                { it.due == null },
                { it.due },
                { -it.priority },
                { it.sortOrder },
            ),
        )
    }

    /**
     * Partitions a day's [AgendaItem] list into all-day items and overlap-resolved timed blocks.
     *
     * - All-day events and untimed/unblocked due [TaskItem]s go into [TimelineDayLayout.allDayItems].
     * - [CourseItem], timed [EventItem], and [BlockItem] go into [TimelineDayLayout.timedItems],
     *   clamped to `[0, 1440]` for [date] and laid out in non-overlapping sub-columns within each
     *   overlapping cluster.
     */
    fun layoutDay(
        date: LocalDate,
        items: List<AgendaItem>,
    ): TimelineDayLayout {
        val allDay = mutableListOf<AgendaItem>()
        val rawTimed = mutableListOf<RawTimedItem>()

        for (item in items) {
            when (item) {
                is CourseItem -> {
                    val range = clampToDayMinutes(date, item.occ.start, item.occ.end)
                    rawTimed.add(RawTimedItem(item, range.first, range.second))
                }

                is EventItem -> {
                    if (item.allDay) {
                        allDay.add(item)
                    } else {
                        val range = clampToDayMinutes(date, item.start, item.end)
                        rawTimed.add(RawTimedItem(item, range.first, range.second))
                    }
                }

                is BlockItem -> {
                    val range = clampToDayMinutes(date, item.start, item.end)
                    rawTimed.add(RawTimedItem(item, range.first, range.second))
                }

                is TaskItem -> {
                    allDay.add(item)
                }
            }
        }

        val positioned = assignOverlapColumns(rawTimed)
        return TimelineDayLayout(
            date = date,
            allDayItems = allDay,
            timedItems = positioned,
        )
    }

    /** Snaps a minute-of-day value to the nearest [step]-minute increment within `[minMinute, maxMinute]`. */
    fun snapMinutes(
        rawMinutes: Int,
        step: Int = SNAP_STEP_MINUTES,
        minMinute: Int = 0,
        maxMinute: Int = MINUTES_PER_DAY - SNAP_STEP_MINUTES,
    ): Int {
        val safeStep = step.coerceAtLeast(1)
        val snapped = (rawMinutes.toFloat() / safeStep).roundToInt() * safeStep
        val upper = max(minMinute, maxMinute)
        return snapped.coerceIn(minMinute, upper)
    }

    /** Snaps a block start minute so a block of [durationMinutes] fits cleanly inside `[0, 1440]`. */
    fun snapStartForDuration(
        rawMinutes: Int,
        durationMinutes: Int,
        step: Int = SNAP_STEP_MINUTES,
    ): Int {
        val clampedDuration = durationMinutes.coerceIn(MIN_BLOCK_MINUTES, MINUTES_PER_DAY)
        val maxStart = (MINUTES_PER_DAY - clampedDuration).coerceAtLeast(0)
        return snapMinutes(rawMinutes, step = step, minMinute = 0, maxMinute = maxStart)
    }

    /** Snaps a resized block duration in [step]-minute increments within `[minDuration, maxDuration]`. */
    fun snapDuration(
        rawMinutes: Int,
        step: Int = SNAP_STEP_MINUTES,
        minDuration: Int = MIN_BLOCK_MINUTES,
        maxDuration: Int = MAX_BLOCK_MINUTES,
    ): Int {
        val safeStep = step.coerceAtLeast(1)
        val snapped = (rawMinutes.toFloat() / safeStep).roundToInt() * safeStep
        val upper = max(minDuration, maxDuration)
        return snapped.coerceIn(minDuration, upper)
    }

    /** Resolves the initial block duration when scheduling [task] via drag or tap-to-place. */
    fun defaultBlockDuration(
        task: Task,
        defaultBlockMinutes: Int = 30,
    ): Int {
        val raw = task.blockMinutes ?: task.estimateMinutes ?: defaultBlockMinutes
        return snapDuration(raw, step = SNAP_STEP_MINUTES, minDuration = MIN_BLOCK_MINUTES, maxDuration = MAX_BLOCK_MINUTES)
    }

    /** Converts a target [date] and minute-of-day into a [LocalDateTime]. */
    fun dateTimeAtMinute(
        date: LocalDate,
        minuteOfDay: Int,
    ): LocalDateTime {
        val clamped = minuteOfDay.coerceIn(0, MINUTES_PER_DAY - 1)
        return LocalDateTime.of(date, LocalTime.of(clamped / 60, clamped % 60))
    }

    /**
     * Computes the initial scroll minute-of-day when opening Day or 3-Day mode:
     * - If [today] is visible, scrolls to one hour before the current time (clamped >= 0).
     * - Otherwise scrolls to 30 minutes before the earliest timed course/event/block across [layouts],
     *   falling back to 08:00 ([DEFAULT_SCROLL_MINUTE]).
     */
    fun initialScrollMinute(
        layouts: List<TimelineDayLayout>,
        today: LocalDate,
        now: LocalDateTime,
    ): Int {
        val includesToday = layouts.any { it.date == today }
        if (includesToday) {
            return ((now.hour - 1).coerceAtLeast(0)) * 60
        }
        val earliestCourse =
            layouts
                .asSequence()
                .flatMap { it.timedItems.asSequence() }
                .filter { it.item is CourseItem }
                .minOfOrNull { it.startMinute }
        val earliestAny =
            earliestCourse
                ?: layouts
                    .asSequence()
                    .flatMap { it.timedItems.asSequence() }
                    .minOfOrNull { it.startMinute }
        return if (earliestAny != null) {
            (earliestAny - 30).coerceIn(0, 20 * 60)
        } else {
            DEFAULT_SCROLL_MINUTE
        }
    }

    private data class RawTimedItem(
        val item: AgendaItem,
        val startMinute: Int,
        val endMinute: Int,
    )

    private fun clampToDayMinutes(
        date: LocalDate,
        start: LocalDateTime,
        end: LocalDateTime,
    ): Pair<Int, Int> {
        val dayStart = date.atStartOfDay()
        val rawStart =
            ChronoUnit.MINUTES
                .between(dayStart, start)
                .toInt()
                .coerceIn(0, MINUTES_PER_DAY - MIN_VISUAL_MINUTES)
        val rawEnd =
            ChronoUnit.MINUTES
                .between(dayStart, end)
                .toInt()
                .coerceIn(0, MINUTES_PER_DAY)
        val effectiveEnd = max(rawStart + MIN_VISUAL_MINUTES, rawEnd).coerceAtMost(MINUTES_PER_DAY)
        val effectiveStart = min(rawStart, effectiveEnd - MIN_VISUAL_MINUTES).coerceAtLeast(0)
        return effectiveStart to effectiveEnd
    }

    private fun assignOverlapColumns(rawItems: List<RawTimedItem>): List<TimelinePositionedItem> {
        if (rawItems.isEmpty()) return emptyList()
        val sorted =
            rawItems.sortedWith(
                compareBy<RawTimedItem>({ it.startMinute }, { -it.endMinute }),
            )

        val result = ArrayList<TimelinePositionedItem>(sorted.size)
        val cluster = mutableListOf<RawTimedItem>()
        var clusterMaxEnd = -1

        fun flushCluster() {
            if (cluster.isEmpty()) return
            val columnEnds = mutableListOf<Int>()
            val assigned = ArrayList<Pair<RawTimedItem, Int>>(cluster.size)
            for (entry in cluster) {
                var placedCol = -1
                for (c in columnEnds.indices) {
                    if (columnEnds[c] <= entry.startMinute) {
                        placedCol = c
                        columnEnds[c] = entry.endMinute
                        break
                    }
                }
                if (placedCol < 0) {
                    placedCol = columnEnds.size
                    columnEnds.add(entry.endMinute)
                }
                assigned.add(entry to placedCol)
            }
            val totalCols = columnEnds.size.coerceAtLeast(1)
            for ((entry, col) in assigned) {
                result.add(
                    TimelinePositionedItem(
                        item = entry.item,
                        startMinute = entry.startMinute,
                        endMinute = entry.endMinute,
                        columnIndex = col,
                        columnCount = totalCols,
                    ),
                )
            }
            cluster.clear()
        }

        for (entry in sorted) {
            if (cluster.isEmpty()) {
                cluster.add(entry)
                clusterMaxEnd = entry.endMinute
            } else if (entry.startMinute < clusterMaxEnd) {
                cluster.add(entry)
                clusterMaxEnd = max(clusterMaxEnd, entry.endMinute)
            } else {
                flushCluster()
                cluster.add(entry)
                clusterMaxEnd = entry.endMinute
            }
        }
        flushCluster()
        return result
    }
}
