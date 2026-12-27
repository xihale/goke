package app.goke.core.recurrence

import app.goke.core.model.Task
import app.goke.core.todo.TaskLogic
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/** 单个任务在日程/课表区间内的一次出现（锚点或未来的重复投影）。 */
data class TaskOccurrence(
    val task: Task,
    val blockStart: LocalDateTime?,
    val blockEnd: LocalDateTime?,
    val due: LocalDateTime?,
    val projected: Boolean,
)

/**
 * 待办重复规则展开：
 * - 仅对未完成（`!done`）、非「下节课前」（`!dueBeforeNextClass`）且配置了 `repeat` 的任务展开未来投影；
 * - 保持 `blockStart` 与 `due` 之间的跨天偏移量；
 * - 晚于锚点日期的出现标记为 `projected = true`，供调用方区分实时锚点与未来投影。
 */
object TaskExpander {
    fun occurrences(
        task: Task,
        from: LocalDate,
        to: LocalDate,
        defaultBlockMinutes: Int = 30,
        effectiveDue: LocalDateTime? = task.due,
    ): List<TaskOccurrence> {
        if (task.deletedAt != null || from.isAfter(to)) return emptyList()
        val baseBlockStart = task.blockStart
        val baseBlockEnd = baseBlockStart?.let { TaskLogic.blockEnd(task, defaultBlockMinutes) }
        val baseDue = effectiveDue
        val anchorDate = baseDue?.toLocalDate() ?: baseBlockStart?.toLocalDate() ?: return emptyList()

        fun buildOccurrence(
            shiftDays: Long,
            projected: Boolean,
        ): TaskOccurrence? {
            val occBlockStart = baseBlockStart?.plusDays(shiftDays)
            val occBlockEnd = baseBlockEnd?.plusDays(shiftDays)
            val occDue = baseDue?.plusDays(shiftDays)
            val blockInRange =
                occBlockStart != null &&
                    !occBlockStart.toLocalDate().isBefore(from) &&
                    !occBlockStart.toLocalDate().isAfter(to)
            val dueInRange =
                occDue != null &&
                    !occDue.toLocalDate().isBefore(from) &&
                    !occDue.toLocalDate().isAfter(to)
            if (!blockInRange && !dueInRange) return null
            return TaskOccurrence(
                task = task,
                blockStart = occBlockStart,
                blockEnd = occBlockEnd,
                due = occDue,
                projected = projected,
            )
        }

        val rule = task.repeat
        if (task.done || task.dueBeforeNextClass || rule == null) {
            return listOfNotNull(buildOccurrence(shiftDays = 0L, projected = false))
        }

        val dueOffset = baseDue?.let { ChronoUnit.DAYS.between(anchorDate, it.toLocalDate()) }
        val blockOffset = baseBlockStart?.let { ChronoUnit.DAYS.between(anchorDate, it.toLocalDate()) }
        val minOffset = minOf(dueOffset ?: 0L, blockOffset ?: 0L)
        val maxOffset = maxOf(dueOffset ?: 0L, blockOffset ?: 0L)
        val queryFrom = from.minusDays(maxOffset)
        val queryTo = to.minusDays(minOffset)

        val dates = LinkedHashSet<LocalDate>()
        if (!anchorDate.isBefore(queryFrom) && !anchorDate.isAfter(queryTo) && anchorDate !in rule.exDates) {
            dates += anchorDate
        }
        dates += RecurrenceEngine.dates(rule, anchorDate, queryFrom, queryTo)

        return dates
            .sorted()
            .mapNotNull { occDate ->
                val shiftDays = ChronoUnit.DAYS.between(anchorDate, occDate)
                buildOccurrence(shiftDays = shiftDays, projected = occDate.isAfter(anchorDate))
            }
    }
}
