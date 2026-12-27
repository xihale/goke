package app.goke.core.agenda

import app.goke.core.model.Event
import app.goke.core.model.PeriodTime
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.core.recurrence.CourseExpander
import app.goke.core.recurrence.CourseOccurrence
import app.goke.core.recurrence.EventExpander
import app.goke.core.recurrence.TaskExpander
import app.goke.core.subscription.SubscribedEvent
import app.goke.core.todo.TaskLogic
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** 某一天里要展示的条目：课程、日程、待办（截止 / 排入的时间块）。 */
sealed interface AgendaItem {
    /** 排序时刻；全天事项排最前，无具体时间的待办排最后。 */
    val sortKey: LocalDateTime
    val rank: Int
}

data class CourseItem(
    val occ: CourseOccurrence,
) : AgendaItem {
    override val sortKey get() = occ.start
    override val rank get() = 1
}

data class EventItem(
    val event: Event,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val allDay: Boolean,
    val readOnly: Boolean = false,
    val subscriptionId: String? = null,
    val subscriptionTitle: String? = null,
) : AgendaItem {
    override val sortKey get() = if (allDay) start.toLocalDate().atStartOfDay() else start
    override val rank get() = if (allDay) 0 else 1
}

/** 当天截止的待办（若带具体时间则按时间排，否则排到末尾）。 */
data class TaskItem(
    val task: Task,
    val due: LocalDateTime,
    val hasTime: Boolean,
    val projected: Boolean = false,
) : AgendaItem {
    override val sortKey get() = if (hasTime) due else due.toLocalDate().atTime(LocalTime.MAX)
    override val rank get() = if (hasTime) 1 else 2
}

/** 排入日历的待办时间块（虚线块）。 */
data class BlockItem(
    val task: Task,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val projected: Boolean = false,
) : AgendaItem {
    override val sortKey get() = start
    override val rank get() = 1
}

data class DayMarks(
    val courses: Int,
    val events: Int,
    val tasks: Int,
) {
    val total get() = courses + events + tasks
}

object Agenda {
    /** 展开 [from, to] 范围每天的条目。传入的快照应已过滤删除项（内部也会过滤）。 */
    fun range(
        snapshot: Snapshot,
        from: LocalDate,
        to: LocalDate,
        defaultBlockMinutes: Int = 30,
        includeDoneTasks: Boolean = true,
        subscribedEvents: List<SubscribedEvent> = emptyList(),
    ): Map<LocalDate, List<AgendaItem>> {
        val s = snapshot.live()
        val out = HashMap<LocalDate, MutableList<AgendaItem>>()

        fun add(
            d: LocalDate,
            item: AgendaItem,
        ) {
            if (d.isBefore(from) || d.isAfter(to)) return
            out.getOrPut(d) { mutableListOf() }.add(item)
        }
        val sem = s.currentSemester
        if (sem != null) {
            for (o in CourseExpander.occurrences(sem, s.courses, s.exceptions, from, to)) add(o.date, CourseItem(o))
        }
        for (o in EventExpander.occurrences(s.events, from, to)) {
            val all = o.event.allDay
            var d = o.start.toLocalDate()
            val last =
                if (all) {
                    o.end.toLocalDate()
                } else if (o.end.toLocalTime() == LocalTime.MIDNIGHT && o.end.isAfter(o.start)) {
                    o.end.toLocalDate().minusDays(1)
                } else {
                    o.end.toLocalDate()
                }
            while (!d.isAfter(last) && !d.isAfter(to)) {
                add(d, EventItem(o.event, o.start, o.end, all))
                d = d.plusDays(1)
            }
        }
        if (subscribedEvents.isNotEmpty()) {
            val metaByEventId = subscribedEvents.associateBy { it.event.id }
            val subEventList = subscribedEvents.map { it.event }
            for (o in EventExpander.occurrences(subEventList, from, to)) {
                val meta = metaByEventId[o.event.id]
                val all = o.event.allDay
                var d = o.start.toLocalDate()
                val last =
                    if (all) {
                        o.end.toLocalDate()
                    } else if (o.end.toLocalTime() == LocalTime.MIDNIGHT && o.end.isAfter(o.start)) {
                        o.end.toLocalDate().minusDays(1)
                    } else {
                        o.end.toLocalDate()
                    }
                while (!d.isAfter(last) && !d.isAfter(to)) {
                    add(
                        d,
                        EventItem(
                            event = o.event,
                            start = o.start,
                            end = o.end,
                            allDay = all,
                            readOnly = true,
                            subscriptionId = meta?.subscriptionId,
                            subscriptionTitle = meta?.subscriptionTitle,
                        ),
                    )
                    d = d.plusDays(1)
                }
            }
        }
        val fromStart = from.atStartOfDay()
        for (t in TaskLogic.topLevel(s.tasks)) {
            if (t.done && !includeDoneTasks) continue
            val effectiveDue =
                if (t.dueBeforeNextClass && t.courseId != null && sem != null) {
                    TaskLogic.effectiveDue(t, snapshot.courseOccurrenceIndex, fromStart)
                } else {
                    t.due
                }
            for (occ in TaskExpander.occurrences(t, from, to, defaultBlockMinutes, effectiveDue)) {
                val occBlockStart = occ.blockStart
                val occBlockEnd = occ.blockEnd
                if (occBlockStart != null && occBlockEnd != null) {
                    add(occBlockStart.toLocalDate(), BlockItem(t, occBlockStart, occBlockEnd, projected = occ.projected))
                }
                val occDue = occ.due
                if (occDue != null) {
                    // 同一天且仅用于表达时间块自身起止（或无具体时刻）的截止不重复占位；跨天截止或同天独立时刻截止保留 TaskItem
                    val sameDayBlockCoversDue =
                        occBlockStart != null &&
                            occDue.toLocalDate() == occBlockStart.toLocalDate() &&
                            (!(t.dueHasTime || t.dueBeforeNextClass) || occDue == occBlockStart || occDue == occBlockEnd)
                    if (!sameDayBlockCoversDue) {
                        add(occDue.toLocalDate(), TaskItem(t, occDue, t.dueHasTime || t.dueBeforeNextClass, projected = occ.projected))
                    }
                }
            }
        }
        return out.mapValues { (_, v) -> v.sortedWith(compareBy({ it.rank.takeIf { r -> r == 0 } ?: 1 }, { it.sortKey }, { it.rank })) }
    }

    fun forDay(
        snapshot: Snapshot,
        date: LocalDate,
        defaultBlockMinutes: Int = 30,
        subscribedEvents: List<SubscribedEvent> = emptyList(),
    ): List<AgendaItem> = range(snapshot, date, date, defaultBlockMinutes, subscribedEvents = subscribedEvents)[date].orEmpty()

    /**
     * 待办时间块落到课表的哪几行（返回节次编号）。时间落在作息之外时吸附到最近一节，
     * 让「排进日历的任务」在课表上始终看得见。
     */
    fun blockRows(
        periods: List<PeriodTime>,
        start: LocalTime,
        end: LocalTime,
    ): IntRange? {
        if (periods.isEmpty()) return null
        val sorted = periods.sortedBy { it.index }
        val first = sorted.indexOfFirst { start < it.end }.let { if (it >= 0) it else sorted.lastIndex }
        val last =
            if (end < start) {
                sorted.lastIndex
            } else {
                sorted.indexOfLast { end > it.start }.coerceIn(first, sorted.lastIndex)
            }
        return sorted[first].index..sorted[last].index
    }

    fun marks(
        snapshot: Snapshot,
        from: LocalDate,
        to: LocalDate,
        subscribedEvents: List<SubscribedEvent> = emptyList(),
    ): Map<LocalDate, DayMarks> =
        range(snapshot, from, to, subscribedEvents = subscribedEvents).mapValues { (_, items) ->
            val openTaskIds =
                items
                    .mapNotNull {
                        when {
                            it is TaskItem && !it.task.done -> it.task.id
                            it is BlockItem && !it.task.done -> it.task.id
                            else -> null
                        }
                    }.toSet()
            DayMarks(
                items.count { it is CourseItem },
                items.count { it is EventItem },
                openTaskIds.size,
            )
        }
}
