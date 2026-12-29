package app.goke.core

import app.goke.core.model.Course
import app.goke.core.model.Task
import app.goke.core.model.TaskList
import app.goke.core.recurrence.CourseOccurrenceIndex
import app.goke.core.todo.Bucket
import app.goke.core.todo.TaskLogic
import app.goke.core.todo.TodoGroupBy
import app.goke.core.todo.TodoSectionKind
import app.goke.core.todo.TodoSortBy
import app.goke.core.todo.TodoSortDirection
import java.time.LocalDateTime
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TodoViewOptionsTest {
    // 2026-10-23 周五
    private val now = LocalDateTime.of(2026, 10, 23, 9, 0)
    private val today = now.toLocalDate()
    private val sem = TestUtil.semester

    private fun task(
        id: String,
        title: String = id,
        priority: Int = 0,
        listId: String? = null,
        courseId: String? = null,
        due: LocalDateTime? = null,
        dueHasTime: Boolean = false,
        dueBeforeNextClass: Boolean = false,
        sortOrder: Int = 0,
        done: Boolean = false,
        doneAt: Long? = null,
        parentId: String? = null,
        deletedAt: Long? = null,
    ) = Task(
        id = id,
        title = title,
        priority = priority,
        listId = listId,
        courseId = courseId,
        due = due,
        dueHasTime = dueHasTime,
        dueBeforeNextClass = dueBeforeNextClass,
        sortOrder = sortOrder,
        done = done,
        doneAt = doneAt,
        parentId = parentId,
        deletedAt = deletedAt,
    )

    @Test
    fun `timeline remains backward compatible with default sections`() {
        val tasks =
            listOf(
                task("late", due = today.minusDays(1).atTime(23, 59), priority = 1, sortOrder = 2),
                task("today-a", due = today.atTime(18, 0), dueHasTime = true, priority = 1, sortOrder = 3),
                task("today-b", due = today.atTime(18, 0), dueHasTime = true, priority = 3, sortOrder = 1),
                task("tomorrow", due = today.plusDays(1).atTime(23, 59)),
                task("week", due = today.plusDays(2).atTime(23, 59)),
                task("later", due = today.plusDays(10).atTime(23, 59)),
                task("inbox", sortOrder = 1),
                task("done-old", done = true, doneAt = 100L),
                task("done-new", done = true, doneAt = 500L),
                task("sub", parentId = "today-a"),
                task("deleted", deletedAt = 1L),
            )
        val timeline = TaskLogic.timeline(tasks, now)
        val sections = TaskLogic.sections(tasks, now)

        assertEquals(timeline.map { it.bucket }, sections.map { it.bucket })
        assertEquals(timeline.map { it.tasks.map(Task::id) }, sections.map { it.tasks.map(Task::id) })
        assertEquals(listOf("today-b", "today-a"), sections.first { it.bucket == Bucket.TODAY }.tasks.map(Task::id))
        assertEquals(listOf("done-new", "done-old"), sections.last().tasks.map(Task::id))
    }

    @Test
    fun `group by priority orders high to none and keeps done trailing`() {
        val tasks =
            listOf(
                task("p0", priority = 0, sortOrder = 1),
                task("p2", priority = 2, sortOrder = 2),
                task("p3", priority = 3, sortOrder = 3),
                task("p1", priority = 1, sortOrder = 4),
                task("done-high", priority = 3, done = true, doneAt = 200L),
                task("done-low", priority = 0, done = true, doneAt = 400L),
            )
        val sections =
            TaskLogic.sections(
                tasks = tasks,
                now = now,
                groupBy = TodoGroupBy.PRIORITY,
                sortBy = TodoSortBy.CREATED_ORDER,
            )
        assertEquals(
            listOf("priority:3", "priority:2", "priority:1", "priority:0", "DONE"),
            sections.map { it.key },
        )
        assertEquals(
            listOf(
                TodoSectionKind.PRIORITY,
                TodoSectionKind.PRIORITY,
                TodoSectionKind.PRIORITY,
                TodoSectionKind.PRIORITY,
                TodoSectionKind.DONE,
            ),
            sections.map { it.kind },
        )
        assertEquals(listOf("p3"), sections[0].tasks.map(Task::id))
        assertEquals(listOf("p2"), sections[1].tasks.map(Task::id))
        assertEquals(listOf("p1"), sections[2].tasks.map(Task::id))
        assertEquals(listOf("p0"), sections[3].tasks.map(Task::id))
        assertEquals(listOf("done-low", "done-high"), sections[4].tasks.map(Task::id))
    }

    @Test
    fun `group by list orders by list sort and puts unlinked or deleted lists in unlisted`() {
        val lists =
            listOf(
                TaskList(id = "l-b", name = "生活", sort = 2),
                TaskList(id = "l-a", name = "学习", sort = 1),
                TaskList(id = "l-del", name = "已删", sort = 0, deletedAt = 10L),
            )
        val tasks =
            listOf(
                task("t-life", listId = "l-b", sortOrder = 1),
                task("t-study", listId = "l-a", sortOrder = 2),
                task("t-none", listId = null, sortOrder = 3),
                task("t-del-list", listId = "l-del", sortOrder = 4),
                task("t-missing-list", listId = "l-unknown", sortOrder = 5),
                task("t-done", listId = "l-a", done = true, doneAt = 100L),
            )
        val sections =
            TaskLogic.sections(
                tasks = tasks,
                now = now,
                groupBy = TodoGroupBy.LIST,
                sortBy = TodoSortBy.CREATED_ORDER,
                lists = lists,
            )
        assertEquals(listOf("list:l-a", "list:l-b", "list:unlisted", "DONE"), sections.map { it.key })
        assertEquals(listOf("学习", "生活", null, null), sections.map { it.label })
        assertEquals(listOf("t-study"), sections[0].tasks.map(Task::id))
        assertEquals(listOf("t-life"), sections[1].tasks.map(Task::id))
        assertEquals(listOf("t-none", "t-del-list", "t-missing-list"), sections[2].tasks.map(Task::id))
        assertEquals(listOf("t-done"), sections[3].tasks.map(Task::id))
    }

    @Test
    fun `group by course merges same-semester multi-slot courses by trimmed name`() {
        val courses =
            listOf(
                Course("c-math-1", sem.id, " 高等数学 ", dayOfWeek = 1, startPeriod = 1, endPeriod = 2, weeks = setOf(1)),
                Course("c-math-2", sem.id, "高等数学", dayOfWeek = 3, startPeriod = 3, endPeriod = 4, weeks = setOf(1)),
                Course("c-math-other-sem", "sem-2", "高等数学", dayOfWeek = 2, startPeriod = 1, endPeriod = 2, weeks = setOf(1)),
                Course("c-phys", sem.id, "大学物理", dayOfWeek = 4, startPeriod = 1, endPeriod = 2, weeks = setOf(1)),
                Course("c-del", sem.id, "已删课程", dayOfWeek = 5, startPeriod = 1, endPeriod = 2, weeks = setOf(1), deletedAt = 99L),
            )
        val tasks =
            listOf(
                task("t-math-slot1", courseId = "c-math-1", priority = 1, sortOrder = 2),
                task("t-math-slot2", courseId = "c-math-2", priority = 3, sortOrder = 1),
                task("t-math-sem2", courseId = "c-math-other-sem", priority = 2, sortOrder = 3),
                task("t-phys", courseId = "c-phys", priority = 2, sortOrder = 4),
                task("t-no-course", courseId = null, priority = 0, sortOrder = 5),
                task("t-del-course", courseId = "c-del", priority = 0, sortOrder = 6),
                task("t-done", courseId = "c-math-1", done = true, doneAt = 300L),
            )
        val sections =
            TaskLogic.sections(
                tasks = tasks,
                now = now,
                groupBy = TodoGroupBy.COURSE,
                sortBy = TodoSortBy.PRIORITY,
                courses = courses,
                locale = Locale.SIMPLIFIED_CHINESE,
            )
        val courseSections = sections.filter { it.kind == TodoSectionKind.COURSE }
        assertEquals(3, courseSections.size)
        val mergedMath = courseSections.first { it.courseId == "c-math-1" }
        assertEquals("高等数学", mergedMath.label)
        assertEquals(listOf("t-math-slot2", "t-math-slot1"), mergedMath.tasks.map(Task::id))

        val otherSemMath = courseSections.first { it.courseId == "c-math-other-sem" }
        assertEquals(listOf("t-math-sem2"), otherSemMath.tasks.map(Task::id))

        val noCourse = sections.first { it.kind == TodoSectionKind.NO_COURSE }
        assertEquals("course:none", noCourse.key)
        assertEquals(listOf("t-no-course", "t-del-course"), noCourse.tasks.map(Task::id))

        assertEquals(TodoSectionKind.DONE, sections.last().kind)
        assertEquals(listOf("t-done"), sections.last().tasks.map(Task::id))
    }

    @Test
    fun `group by none creates single active section plus trailing done`() {
        val tasks =
            listOf(
                task("low", priority = 1, due = today.atTime(10, 0)),
                task("high", priority = 3, due = today.plusDays(5).atTime(10, 0)),
                task("done-1", done = true, doneAt = 10L),
                task("done-2", done = true, doneAt = 50L),
            )
        val sections =
            TaskLogic.sections(
                tasks = tasks,
                now = now,
                groupBy = TodoGroupBy.NONE,
                sortBy = TodoSortBy.PRIORITY,
            )
        assertEquals(listOf(TodoSectionKind.ALL_ACTIVE, TodoSectionKind.DONE), sections.map { it.kind })
        assertEquals(listOf("high", "low"), sections[0].tasks.map(Task::id))
        assertEquals(listOf("done-2", "done-1"), sections[1].tasks.map(Task::id))
    }

    @Test
    fun `sort by effective due date respects dueOf and deterministic tie-breakers`() {
        // 2026-08-31 is week 1 Monday; week 9 Monday is 2026-10-26 08:30 (period 1)
        val course = Course("c1", sem.id, "高数", dayOfWeek = 1, startPeriod = 1, endPeriod = 2, weeks = setOf(9))
        val index = CourseOccurrenceIndex(sem, listOf(course), emptyList())
        val tNextClass = task("next-class", courseId = "c1", dueBeforeNextClass = true, priority = 1, sortOrder = 1)
        val tLater = task("later", due = LocalDateTime.of(2026, 10, 27, 12, 0), priority = 3, sortOrder = 2)
        val tNoDueHigh = task("no-due-high", priority = 3, sortOrder = 5)
        val tNoDueLow = task("no-due-low", priority = 1, sortOrder = 1)

        val asc =
            TaskLogic.sections(
                tasks = listOf(tLater, tNoDueLow, tNextClass, tNoDueHigh),
                now = now,
                groupBy = TodoGroupBy.NONE,
                sortBy = TodoSortBy.DUE_DATE,
                sortDirection = TodoSortDirection.ASC,
                dueOf = { TaskLogic.effectiveDue(it, index, now) },
            )
        assertEquals(
            listOf("next-class", "later", "no-due-high", "no-due-low"),
            asc.single().tasks.map(Task::id),
        )

        val desc =
            TaskLogic.sections(
                tasks = listOf(tLater, tNoDueLow, tNextClass, tNoDueHigh),
                now = now,
                groupBy = TodoGroupBy.NONE,
                sortBy = TodoSortBy.DUE_DATE,
                sortDirection = TodoSortDirection.DESC,
                dueOf = { TaskLogic.effectiveDue(it, index, now) },
            )
        // Null dues stay at bottom even in DESC
        assertEquals(
            listOf("later", "next-class", "no-due-high", "no-due-low"),
            desc.single().tasks.map(Task::id),
        )
    }

    @Test
    fun `sort by title is locale-aware case-insensitive with deterministic tie-breakers`() {
        val tasks =
            listOf(
                task("t-b", title = "banana", sortOrder = 1),
                task("t-A2", title = "Apple", sortOrder = 2),
                task("t-a1", title = "apple", sortOrder = 1),
                task("t-C", title = "Cherry", sortOrder = 3),
            )
        val asc =
            TaskLogic.sections(
                tasks = tasks,
                now = now,
                groupBy = TodoGroupBy.NONE,
                sortBy = TodoSortBy.TITLE,
                sortDirection = TodoSortDirection.ASC,
                locale = Locale.US,
            )
        assertEquals(listOf("t-a1", "t-A2", "t-b", "t-C"), asc.single().tasks.map(Task::id))

        val desc =
            TaskLogic.sections(
                tasks = tasks,
                now = now,
                groupBy = TodoGroupBy.NONE,
                sortBy = TodoSortBy.TITLE,
                sortDirection = TodoSortDirection.DESC,
                locale = Locale.US,
            )
        assertEquals(listOf("t-C", "t-b", "t-a1", "t-A2"), desc.single().tasks.map(Task::id))
    }

    @Test
    fun `sort by created order uses sortOrder with id tie-breaker`() {
        val tasks =
            listOf(
                task("id-b", sortOrder = 10),
                task("id-a", sortOrder = 10),
                task("id-first", sortOrder = 1),
                task("id-last", sortOrder = 20),
            )
        val asc =
            TaskLogic.sections(
                tasks = tasks,
                now = now,
                groupBy = TodoGroupBy.NONE,
                sortBy = TodoSortBy.CREATED_ORDER,
                sortDirection = TodoSortDirection.ASC,
            )
        assertEquals(listOf("id-first", "id-a", "id-b", "id-last"), asc.single().tasks.map(Task::id))

        val desc =
            TaskLogic.sections(
                tasks = tasks,
                now = now,
                groupBy = TodoGroupBy.NONE,
                sortBy = TodoSortBy.CREATED_ORDER,
                sortDirection = TodoSortDirection.DESC,
            )
        assertEquals(listOf("id-last", "id-a", "id-b", "id-first"), desc.single().tasks.map(Task::id))
    }

    @Test
    fun `default sort directions match expected UX defaults`() {
        assertEquals(TodoSortDirection.ASC, TodoSortBy.DUE_DATE.defaultDirection)
        assertEquals(TodoSortDirection.DESC, TodoSortBy.PRIORITY.defaultDirection)
        assertEquals(TodoSortDirection.ASC, TodoSortBy.TITLE.defaultDirection)
        assertEquals(TodoSortDirection.ASC, TodoSortBy.CREATED_ORDER.defaultDirection)
        assertTrue(TaskLogic.sections(emptyList(), now).isEmpty())
    }
}
