package app.goke.core.agenda

import app.goke.core.model.Course
import app.goke.core.model.Event
import app.goke.core.model.Task
import app.goke.core.recurrence.CourseOccurrence
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class TimelineLayoutTest {
    private val date = LocalDate.of(2026, 12, 22)

    private fun courseItem(
        id: String,
        startHour: Int,
        startMin: Int,
        endHour: Int,
        endMin: Int,
        onDate: LocalDate = date,
    ): CourseItem {
        val course = Course(id = id, semesterId = "s1", name = "Course $id", dayOfWeek = 2, startPeriod = 1, endPeriod = 2, weeks = setOf(1))
        val occ =
            CourseOccurrence(
                course = course,
                date = onDate,
                week = 1,
                originalWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                start = LocalDateTime.of(onDate, LocalTime.of(startHour, startMin)),
                end = LocalDateTime.of(onDate, LocalTime.of(endHour, endMin)),
                room = "A101",
                rescheduled = false,
            )
        return CourseItem(occ)
    }

    private fun blockItem(
        id: String,
        startHour: Int,
        startMin: Int,
        minutes: Int,
    ): BlockItem {
        val start = LocalDateTime.of(date, LocalTime.of(startHour, startMin))
        val task = Task(id = id, title = "Task $id", blockStart = start, blockMinutes = minutes)
        return BlockItem(task, start, start.plusMinutes(minutes.toLong()))
    }

    @Test
    fun `overlapping items receive distinct sub-columns in the same cluster`() {
        val c1 = courseItem("c1", 9, 0, 10, 30)
        val b1 = blockItem("b1", 9, 30, 60)
        val b2 = blockItem("b2", 10, 0, 60)
        val later = blockItem("b3", 14, 0, 60)

        val layout = TimelineLayout.layoutDay(date, listOf(c1, b1, b2, later))
        assertTrue(layout.allDayItems.isEmpty())
        assertEquals(4, layout.timedItems.size)

        val byId =
            layout.timedItems.associateBy {
                when (val i = it.item) {
                    is CourseItem -> i.occ.course.id
                    is BlockItem -> i.task.id
                    else -> ""
                }
            }
        // c1 (9:00-10:30), b1 (9:30-10:30), b2 (10:00-11:00) all overlap at 10:00 -> 3 columns
        assertEquals(3, byId["c1"]!!.columnCount)
        assertEquals(3, byId["b1"]!!.columnCount)
        assertEquals(3, byId["b2"]!!.columnCount)
        assertEquals(setOf(0, 1, 2), setOf(byId["c1"]!!.columnIndex, byId["b1"]!!.columnIndex, byId["b2"]!!.columnIndex))

        // later (14:00-15:00) is in its own cluster -> 1 full-width column
        assertEquals(1, byId["b3"]!!.columnCount)
        assertEquals(0, byId["b3"]!!.columnIndex)
    }

    @Test
    fun `all-day events and untimed tasks partition into allDayItems`() {
        val allDayEvent =
            EventItem(
                event = Event(id = "e1", title = "Holiday", start = date.atStartOfDay(), end = date.atStartOfDay(), allDay = true),
                start = date.atStartOfDay(),
                end = date.atStartOfDay(),
                allDay = true,
            )
        val untimedTask = TaskItem(Task(id = "t1", title = "Read chapter"), date.atTime(LocalTime.MAX), hasTime = false)
        val timedEvent =
            EventItem(
                event = Event(id = "e2", title = "Lab", start = date.atTime(14, 0), end = date.atTime(15, 30), allDay = false),
                start = date.atTime(14, 0),
                end = date.atTime(15, 30),
                allDay = false,
            )

        val layout = TimelineLayout.layoutDay(date, listOf(allDayEvent, untimedTask, timedEvent))
        assertEquals(2, layout.allDayItems.size)
        assertEquals(1, layout.timedItems.size)
        assertEquals(14 * 60, layout.timedItems.first().startMinute)
        assertEquals(15 * 60 + 30, layout.timedItems.first().endMinute)
    }

    @Test
    fun `unscheduledTasks filters out done, subtasks, and already-blocked tasks`() {
        val now = LocalDateTime.of(date, LocalTime.of(10, 0))
        val tasks =
            listOf(
                Task(id = "today-due", title = "Due today", due = date.atTime(18, 0), dueHasTime = true),
                Task(id = "overdue", title = "Overdue", due = date.minusDays(1).atStartOfDay()),
                Task(id = "inbox", title = "Inbox item"),
                Task(id = "scheduled", title = "Already blocked", blockStart = date.atTime(14, 0), blockMinutes = 45),
                Task(id = "done", title = "Completed", done = true),
                Task(id = "sub", title = "Subtask", parentId = "inbox"),
                Task(id = "future", title = "Next week", due = date.plusDays(5).atStartOfDay()),
            )

        val todayList = TimelineLayout.unscheduledTasks(tasks, UnscheduledFilter.TODAY, now)
        assertEquals(listOf("overdue", "today-due"), todayList.map { it.id })

        val inboxList = TimelineLayout.unscheduledTasks(tasks, UnscheduledFilter.INBOX, now)
        assertEquals(listOf("inbox"), inboxList.map { it.id })

        val allList = TimelineLayout.unscheduledTasks(tasks, UnscheduledFilter.ALL, now)
        assertEquals(listOf("overdue", "today-due", "future", "inbox"), allList.map { it.id })
    }

    @Test
    fun `snapping and duration bounds clamp cleanly to 15-minute increments`() {
        assertEquals(14 * 60 + 30, TimelineLayout.snapMinutes(14 * 60 + 23))
        assertEquals(14 * 60 + 15, TimelineLayout.snapMinutes(14 * 60 + 22))
        assertEquals(23 * 60, TimelineLayout.snapStartForDuration(23 * 60 + 45, durationMinutes = 60))
        assertEquals(15, TimelineLayout.snapDuration(5))
        assertEquals(90, TimelineLayout.snapDuration(84))
        assertEquals(45, TimelineLayout.defaultBlockDuration(Task(id = "t", title = "T", estimateMinutes = 45), 30))
        assertEquals(30, TimelineLayout.defaultBlockDuration(Task(id = "t", title = "T"), 30))
    }

    @Test
    fun `initialScrollMinute uses current hour when today is visible and first course otherwise`() {
        val now = LocalDateTime.of(date, LocalTime.of(11, 20))
        val todayLayout = TimelineLayout.layoutDay(date, listOf(courseItem("c1", 8, 0, 9, 30)))
        assertEquals(10 * 60, TimelineLayout.initialScrollMinute(listOf(todayLayout), date, now))

        val tomorrow = date.plusDays(1)
        val tomorrowLayout = TimelineLayout.layoutDay(tomorrow, listOf(courseItem("c2", 9, 0, 10, 30, onDate = tomorrow)))
        assertEquals(8 * 60 + 30, TimelineLayout.initialScrollMinute(listOf(tomorrowLayout), date, now))

        val emptyTomorrow = TimelineLayout.layoutDay(tomorrow, emptyList())
        assertEquals(TimelineLayout.DEFAULT_SCROLL_MINUTE, TimelineLayout.initialScrollMinute(listOf(emptyTomorrow), date, now))
    }
}
