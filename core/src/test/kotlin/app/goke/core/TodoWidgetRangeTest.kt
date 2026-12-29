package app.goke.core

import app.goke.core.model.Task
import app.goke.core.todo.TaskLogic
import app.goke.core.todo.TodoWidgetFilter
import app.goke.core.todo.TodoWidgetListScope
import app.goke.core.todo.TodoWidgetRange
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class TodoWidgetRangeTest {
    private fun task(
        id: String,
        due: LocalDateTime? = null,
        hasTime: Boolean = false,
        priority: Int = 0,
        sortOrder: Int = 0,
        done: Boolean = false,
        deletedAt: Long? = null,
        parentId: String? = null,
        startDate: LocalDate? = null,
        blockStart: LocalDateTime? = null,
        listId: String? = null,
        tags: List<String> = emptyList(),
    ) = Task(
        id = id,
        title = id,
        due = due,
        dueHasTime = hasTime,
        priority = priority,
        sortOrder = sortOrder,
        done = done,
        deletedAt = deletedAt,
        parentId = parentId,
        startDate = startDate,
        blockStart = blockStart,
        listId = listId,
        tags = tags,
    )

    @Test
    fun `filters overdue and calendar boundaries for today, week, and month`() {
        // 2026-10-21 周三；本周周日 = 2026-10-25；本月最后一天 = 2026-10-31
        val now = LocalDateTime.of(2026, 10, 21, 10, 0)
        val today = now.toLocalDate()
        val tasks =
            listOf(
                task("overdueDay", due = today.minusDays(2).atTime(23, 59)),
                task("overdueTime", due = today.atTime(9, 0), hasTime = true),
                task("today", due = today.atTime(18, 0), hasTime = true),
                task("startToday", startDate = today),
                task("blockToday", blockStart = today.atTime(14, 0)),
                task("sunday", due = LocalDate.of(2026, 10, 25).atTime(23, 59)),
                task("nextMonday", due = LocalDate.of(2026, 10, 26).atTime(23, 59)),
                task("monthEnd", due = LocalDate.of(2026, 10, 31).atTime(23, 59)),
                task("nextMonth", due = LocalDate.of(2026, 11, 1).atTime(23, 59)),
                task("inbox"),
                task("doneToday", due = today.atTime(12, 0), done = true),
                task("deletedToday", due = today.atTime(12, 0), deletedAt = 1L),
                task("subtaskToday", due = today.atTime(12, 0), parentId = "today"),
            )

        assertEquals(
            listOf("overdueDay", "overdueTime", "today", "startToday", "blockToday"),
            TaskLogic.forWidgetRange(tasks, TodoWidgetRange.TODAY, now).map { it.id },
        )
        assertEquals(
            listOf("overdueDay", "overdueTime", "today", "sunday", "startToday", "blockToday"),
            TaskLogic.forWidgetRange(tasks, TodoWidgetRange.THIS_WEEK, now).map { it.id },
        )
        assertEquals(
            listOf("overdueDay", "overdueTime", "today", "sunday", "nextMonday", "monthEnd", "startToday", "blockToday"),
            TaskLogic.forWidgetRange(tasks, TodoWidgetRange.THIS_MONTH, now).map { it.id },
        )
    }

    @Test
    fun `sunday week boundary matches today and leap february month end`() {
        // 周日：本周边界即当天
        val sundayNow = LocalDateTime.of(2026, 10, 25, 10, 0)
        val weekTasks =
            listOf(
                task("sun", due = LocalDate.of(2026, 10, 25).atTime(20, 0), hasTime = true),
                task("mon", due = LocalDate.of(2026, 10, 26).atTime(9, 0), hasTime = true),
            )
        assertEquals(
            listOf("sun"),
            TaskLogic.forWidgetRange(weekTasks, TodoWidgetRange.THIS_WEEK, sundayNow).map { it.id },
        )

        // 2028 年闰年 2 月有 29 天
        val leapFebNow = LocalDateTime.of(2028, 2, 20, 9, 0)
        val febTasks =
            listOf(
                task("feb29", due = LocalDate.of(2028, 2, 29).atTime(23, 59)),
                task("mar1", due = LocalDate.of(2028, 3, 1).atTime(23, 59)),
            )
        assertEquals(
            listOf("feb29"),
            TaskLogic.forWidgetRange(febTasks, TodoWidgetRange.THIS_MONTH, leapFebNow).map { it.id },
        )
    }

    @Test
    fun `sorts overdue first, then due ascending, then priority descending, then sortOrder`() {
        val now = LocalDateTime.of(2026, 10, 21, 10, 0)
        val today = now.toLocalDate()
        val sameDue = today.atTime(18, 0)
        val tasks =
            listOf(
                task("lowPrio", due = sameDue, hasTime = true, priority = 1, sortOrder = 0),
                task("highPrioLaterOrder", due = sameDue, hasTime = true, priority = 3, sortOrder = 2),
                task("highPrioFirstOrder", due = sameDue, hasTime = true, priority = 3, sortOrder = 1),
                task("earlierToday", due = today.atTime(12, 0), hasTime = true, priority = 0),
                task("overdueLow", due = today.minusDays(1).atTime(23, 59), priority = 0),
                task("noDueStart", startDate = today, priority = 3),
            )
        assertEquals(
            listOf("overdueLow", "earlierToday", "highPrioFirstOrder", "highPrioLaterOrder", "lowPrio", "noDueStart"),
            TaskLogic.forWidgetRange(tasks, TodoWidgetRange.TODAY, now).map { it.id },
        )
    }

    @Test
    fun `forWidgetFilter filters by list ID, Inbox including undated, and ALL scope including undated`() {
        val now = LocalDateTime.of(2026, 10, 21, 10, 0)
        val today = now.toLocalDate()
        val tasks =
            listOf(
                task("calcToday", due = today.atTime(18, 0), listId = "calc"),
                task("calcNextMonth", due = LocalDate.of(2026, 11, 5).atTime(18, 0), listId = "calc"),
                task("calcUndated", listId = "calc"),
                task("osToday", due = today.atTime(16, 0), listId = "os"),
                task("inboxToday", due = today.atTime(15, 0), listId = null),
                task("inboxNextMonth", due = LocalDate.of(2026, 11, 10).atTime(12, 0), listId = null),
                task("inboxUndatedHigh", listId = null, priority = 3),
                task("inboxUndatedLow", listId = null, priority = 1),
                task("doneInbox", listId = null, done = true),
            )

        // Specific list ID with TODAY scope excludes undated and other lists
        assertEquals(
            listOf("calcToday"),
            TaskLogic
                .forWidgetFilter(
                    tasks,
                    TodoWidgetFilter(
                        range = TodoWidgetRange.TODAY,
                        listScope = TodoWidgetListScope.Specific("calc"),
                    ),
                    now,
                ).map { it.id },
        )

        // Specific list ID with ALL scope includes dated (any date) and undated tasks in that list
        assertEquals(
            listOf("calcToday", "calcNextMonth", "calcUndated"),
            TaskLogic
                .forWidgetFilter(
                    tasks,
                    TodoWidgetFilter(
                        range = TodoWidgetRange.ALL,
                        listScope = TodoWidgetListScope.Specific("calc"),
                    ),
                    now,
                ).map { it.id },
        )

        // Inbox scope with TODAY includes dated today + undated Inbox items (sorted with undated last, priority desc)
        assertEquals(
            listOf("inboxToday", "inboxUndatedHigh", "inboxUndatedLow"),
            TaskLogic
                .forWidgetFilter(
                    tasks,
                    TodoWidgetFilter(
                        range = TodoWidgetRange.TODAY,
                        listScope = TodoWidgetListScope.Inbox,
                    ),
                    now,
                ).map { it.id },
        )

        // ALL date scope across all lists includes undated tasks across all lists
        assertEquals(
            listOf(
                "inboxToday",
                "osToday",
                "calcToday",
                "calcNextMonth",
                "inboxNextMonth",
                "inboxUndatedHigh",
                "inboxUndatedLow",
                "calcUndated",
            ),
            TaskLogic
                .forWidgetFilter(
                    tasks,
                    TodoWidgetFilter(range = TodoWidgetRange.ALL),
                    now,
                ).map { it.id },
        )
    }

    @Test
    fun `forWidgetFilter matches tags case-insensitively, filters priority, and combines all criteria`() {
        val now = LocalDateTime.of(2026, 10, 21, 10, 0)
        val today = now.toLocalDate()
        val tasks =
            listOf(
                task("highExamCalc", due = today.atTime(18, 0), listId = "calc", tags = listOf(" Exam "), priority = 3),
                task("midExamCalc", due = today.atTime(17, 0), listId = "calc", tags = listOf("exam"), priority = 2),
                task("highExamOs", due = today.atTime(16, 0), listId = "os", tags = listOf("EXAM"), priority = 3),
                task("highLabCalc", due = today.atTime(15, 0), listId = "calc", tags = listOf("lab"), priority = 3),
                task("lowNoTag", due = today.atTime(14, 0), listId = "calc", priority = 1),
            )

        // Case-insensitive tag match across all lists
        assertEquals(
            listOf("highExamOs", "midExamCalc", "highExamCalc"),
            TaskLogic
                .forWidgetFilter(
                    tasks,
                    TodoWidgetFilter(range = TodoWidgetRange.TODAY, tag = "  eXaM "),
                    now,
                ).map { it.id },
        )

        // Minimum priority filtering
        assertEquals(
            listOf("highLabCalc", "highExamOs", "highExamCalc"),
            TaskLogic
                .forWidgetFilter(
                    tasks,
                    TodoWidgetFilter(range = TodoWidgetRange.TODAY, minPriority = 3),
                    now,
                ).map { it.id },
        )

        // Combined list + tag + minPriority filter
        assertEquals(
            listOf("highExamCalc"),
            TaskLogic
                .forWidgetFilter(
                    tasks,
                    TodoWidgetFilter(
                        range = TodoWidgetRange.TODAY,
                        listScope = TodoWidgetListScope.Specific("calc"),
                        tag = "exam",
                        minPriority = 3,
                    ),
                    now,
                ).map { it.id },
        )
    }
}
