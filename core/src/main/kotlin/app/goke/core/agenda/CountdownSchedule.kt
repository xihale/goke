package app.goke.core.agenda

import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.Snapshot
import app.goke.core.recurrence.EventExpander
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** 倒数日中心筛选维度。 */
enum class CountdownFilter {
    ALL,
    CUSTOM,
    EXAM,
}

/** 统一倒数日条目：覆盖自定义倒数日（[EventKind.COUNTDOWN]）与考试日程（[EventKind.EXAM]）。 */
data class CountdownEntry(
    val event: Event,
    val targetDate: LocalDate,
    val daysRemaining: Long,
) {
    val id: String get() = event.id
    val title: String get() = event.title
    val kind: EventKind get() = event.kind
    val isCustom: Boolean get() = event.kind == EventKind.COUNTDOWN
    val isExam: Boolean get() = event.kind == EventKind.EXAM
    val isPinned: Boolean get() = event.important
    val isPast: Boolean get() = daysRemaining < 0L
    val isToday: Boolean get() = daysRemaining == 0L
    val category: String get() = event.category.trim()
    val colorIndex: Int get() = event.colorIndex
    val note: String get() = event.note.trim()
    val location: String get() = event.location.trim()
}

/** 统一倒数日聚合状态：置顶优先、未到期按最近日期升序、已结束按最近日期降序归档。 */
data class CountdownScheduleState(
    val upcoming: List<CountdownEntry> = emptyList(),
    val completed: List<CountdownEntry> = emptyList(),
) {
    val pinnedUpcoming: List<CountdownEntry>
        get() = upcoming.filter { it.isPinned }

    val unpinnedUpcoming: List<CountdownEntry>
        get() = upcoming.filterNot { it.isPinned }

    val nextMilestone: CountdownEntry?
        get() = upcoming.firstOrNull()

    val isEmpty: Boolean
        get() = upcoming.isEmpty() && completed.isEmpty()

    /** 按筛选维度返回子集，保持置顶优先与时间排序不变。 */
    fun filtered(filter: CountdownFilter): CountdownScheduleState =
        when (filter) {
            CountdownFilter.ALL -> {
                this
            }

            CountdownFilter.CUSTOM -> {
                CountdownScheduleState(
                    upcoming = upcoming.filter { it.isCustom },
                    completed = completed.filter { it.isCustom },
                )
            }

            CountdownFilter.EXAM -> {
                CountdownScheduleState(
                    upcoming = upcoming.filter { it.isExam },
                    completed = completed.filter { it.isExam },
                )
            }
        }

    /**
     * 解析小组件要展示的目标里程碑：
     * - [selectedEventId] 为空时自动追踪最近一条未结束里程碑；
     * - [selectedEventId] 命中未结束或已结束事件时直接展示该事件；
     * - [selectedEventId] 对应的事件已删除或不存在时，回退至最近一条未结束里程碑并标记 [CountdownWidgetResolution.fellBackFromMissingSelection]。
     */
    fun resolveWidgetTarget(selectedEventId: String?): CountdownWidgetResolution {
        if (selectedEventId.isNullOrBlank()) {
            return CountdownWidgetResolution(
                entry = nextMilestone,
                fellBackFromMissingSelection = false,
            )
        }
        val matched =
            upcoming.firstOrNull { it.id == selectedEventId }
                ?: completed.firstOrNull { it.id == selectedEventId }
        if (matched != null) {
            return CountdownWidgetResolution(
                entry = matched,
                fellBackFromMissingSelection = false,
            )
        }
        return CountdownWidgetResolution(
            entry = nextMilestone,
            fellBackFromMissingSelection = true,
        )
    }
}

/** 里程碑倒数小组件目标解析结果。 */
data class CountdownWidgetResolution(
    val entry: CountdownEntry?,
    val fellBackFromMissingSelection: Boolean,
)

/**
 * 共享倒数日聚合器：
 * 独立于 [ExamSchedule.build]，在不影响官方教务考试缓考/查分流程的前提下，
 * 统一收集活跃的 [EventKind.COUNTDOWN] 与 [EventKind.EXAM] 事件。
 */
object CountdownSchedule {
    /** 距离目标日期的日历日差值（今天为 0，未来为正，过去为负）。 */
    fun daysBetween(
        today: LocalDate,
        targetDate: LocalDate,
    ): Long = ChronoUnit.DAYS.between(today, targetDate)

    /** 汇总当前快照中所有未删除的倒数日与考试事件。 */
    fun build(
        snap: Snapshot,
        today: LocalDate = LocalDate.now(),
    ): CountdownScheduleState {
        val upcoming = ArrayList<CountdownEntry>()
        val completed = ArrayList<CountdownEntry>()

        for (event in snap.events) {
            if (event.deletedAt != null) continue
            if (event.kind != EventKind.COUNTDOWN && event.kind != EventKind.EXAM) continue
            val targetDate = resolveTargetDate(event, today)
            val days = daysBetween(today, targetDate)
            val entry = CountdownEntry(event = event, targetDate = targetDate, daysRemaining = days)
            if (days < 0L) {
                completed += entry
            } else {
                upcoming += entry
            }
        }

        upcoming.sortWith(
            compareByDescending<CountdownEntry> { it.isPinned }
                .thenBy { it.targetDate }
                .thenBy { it.title }
                .thenBy { it.id },
        )
        completed.sortWith(
            compareByDescending<CountdownEntry> { it.targetDate }
                .thenBy { it.title }
                .thenBy { it.id },
        )

        return CountdownScheduleState(
            upcoming = upcoming,
            completed = completed,
        )
    }

    private fun resolveTargetDate(
        event: Event,
        today: LocalDate,
    ): LocalDate {
        val baseDate = event.start.toLocalDate()
        if (event.recurrence == null || !baseDate.isBefore(today)) {
            return baseDate
        }
        val nextOcc =
            EventExpander
                .occurrences(listOf(event), today, today.plusYears(2))
                .minByOrNull { it.start.toLocalDate() }
        return nextOcc?.start?.toLocalDate() ?: baseDate
    }
}
