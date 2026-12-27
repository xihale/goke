package app.goke.core

import app.goke.core.agenda.Agenda
import app.goke.core.agenda.BlockItem
import app.goke.core.agenda.CourseItem
import app.goke.core.agenda.EventItem
import app.goke.core.agenda.TaskItem
import app.goke.core.model.Course
import app.goke.core.model.Event
import app.goke.core.model.Freq
import app.goke.core.model.GdutPeriods
import app.goke.core.model.Recurrence
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.core.recurrence.TaskExpander
import app.goke.core.time.SemesterCalendar
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AgendaTest {
    private val sem = Semester("s", "学期", LocalDate.of(2026, 8, 31))

    // 周一 1-2 节 (8:30)，第 1-3 周
    private val c = Course("c1", "s", "高数", dayOfWeek = 1, startPeriod = 1, endPeriod = 2, weeks = setOf(1, 2, 3))
    private val mon = LocalDate.of(2026, 8, 31)

    @Test fun mixedDayIsOrdered() {
        val snap =
            Snapshot(
                semesters = listOf(sem),
                courses = listOf(c),
                events =
                    listOf(
                        Event("e1", "社团例会", LocalDateTime.of(2026, 8, 31, 20, 0), LocalDateTime.of(2026, 8, 31, 21, 0)),
                        Event("e2", "校庆", mon.atStartOfDay(), mon.atStartOfDay(), allDay = true),
                    ),
                tasks =
                    listOf(
                        Task("t1", "交作业", due = LocalDateTime.of(2026, 8, 31, 23, 59)),
                        Task("t2", "写报告", blockStart = LocalDateTime.of(2026, 8, 31, 16, 30), blockMinutes = 60),
                        Task("t3", "已完成", due = LocalDateTime.of(2026, 8, 31, 0, 0), done = true),
                    ),
            )
        val items = Agenda.forDay(snap, mon)
        assertIs<EventItem>(items[0]) // 全天排最前
        assertTrue((items[0] as EventItem).allDay)
        assertIs<CourseItem>(items[1])
        assertIs<BlockItem>(items[2])
        assertIs<EventItem>(items[3])
        assertTrue(items.drop(4).all { it is TaskItem })
        assertEquals(6, items.size)
    }

    @Test fun multiDayEventSpansDays() {
        val e = Event("e", "实训", mon.atStartOfDay(), mon.plusDays(2).atStartOfDay(), allDay = true)
        val m = Agenda.range(Snapshot(semesters = listOf(sem), events = listOf(e)), mon, mon.plusDays(6))
        assertEquals(setOf(mon, mon.plusDays(1), mon.plusDays(2)), m.keys)
    }

    @Test fun marksCountOpenTasksOnly() {
        val snap =
            Snapshot(
                semesters = listOf(sem),
                courses = listOf(c),
                tasks = listOf(Task("a", "a", due = mon.atTime(9, 0), dueHasTime = true), Task("b", "b", due = mon.atTime(9, 0), done = true)),
            )
        val mk = Agenda.marks(snap, mon, mon)[mon]!!
        assertEquals(1, mk.courses)
        assertEquals(1, mk.tasks)
    }

    @Test fun blockWithCrossDayOrDistinctTimedDuePreservesTaskItem() {
        val crossDay =
            Task(
                id = "t1",
                title = "写论文",
                blockStart = mon.atTime(14, 0),
                blockMinutes = 60,
                due = mon.plusDays(2).atTime(23, 59),
                dueHasTime = false,
            )
        val sameDayDistinct =
            Task(
                id = "t2",
                title = "交实验报告",
                blockStart = mon.atTime(10, 0),
                blockMinutes = 60,
                due = mon.atTime(20, 0),
                dueHasTime = true,
            )
        val sameDayBlockEnd =
            Task(
                id = "t3",
                title = "开会",
                blockStart = mon.atTime(16, 0),
                blockMinutes = 60,
                due = mon.atTime(17, 0),
                dueHasTime = true,
            )
        val snap = Snapshot(tasks = listOf(crossDay, sameDayDistinct, sameDayBlockEnd))
        val m = Agenda.range(snap, mon, mon.plusDays(2))

        val monItems = m[mon].orEmpty()
        assertEquals(3, monItems.count { it is BlockItem })
        val monTasks = monItems.filterIsInstance<TaskItem>()
        assertEquals(listOf("t2"), monTasks.map { it.task.id })
        assertEquals(mon.atTime(20, 0), monTasks.single().due)
        assertTrue(monTasks.single().hasTime)
        assertEquals(3, Agenda.marks(snap, mon, mon)[mon]!!.tasks)

        val wedItems = m[mon.plusDays(2)].orEmpty()
        assertEquals(1, wedItems.size)
        val wedTask = assertIs<TaskItem>(wedItems.single())
        assertEquals("t1", wedTask.task.id)
    }

    @Test fun recurringTaskDueAndBlockExpandAcrossFutureDates() {
        val weeklyDue =
            Task(
                id = "r-due",
                title = "每周周报",
                due = mon.atTime(18, 0),
                dueHasTime = true,
                repeat = Recurrence(Freq.WEEKLY),
            )
        val weeklyBlock =
            Task(
                id = "r-block",
                title = "每周例会",
                blockStart = mon.plusDays(1).atTime(14, 0),
                blockMinutes = 60,
                due = mon.plusDays(1).atTime(15, 0),
                dueHasTime = true,
                repeat = Recurrence(Freq.WEEKLY),
            )
        val snap = Snapshot(tasks = listOf(weeklyDue, weeklyBlock))
        val range = Agenda.range(snap, mon, mon.plusDays(15))

        val week1Due = assertIs<TaskItem>(range[mon]!!.single())
        assertEquals("r-due", week1Due.task.id)
        assertEquals(mon.atTime(18, 0), week1Due.due)
        assertFalse(week1Due.projected)

        val week2Due = assertIs<TaskItem>(range[mon.plusDays(7)]!!.single())
        assertEquals("r-due", week2Due.task.id)
        assertEquals(mon.plusDays(7).atTime(18, 0), week2Due.due)
        assertTrue(week2Due.projected)

        val week3Due = assertIs<TaskItem>(Agenda.forDay(snap, mon.plusDays(14)).single())
        assertEquals("r-due", week3Due.task.id)
        assertEquals(mon.plusDays(14).atTime(18, 0), week3Due.due)
        assertTrue(week3Due.projected)

        // Same-day block covering due emits only BlockItem, projected on future weeks
        val week1Block = assertIs<BlockItem>(range[mon.plusDays(1)]!!.single())
        assertEquals("r-block", week1Block.task.id)
        assertFalse(week1Block.projected)

        val week2Block = assertIs<BlockItem>(range[mon.plusDays(8)]!!.single())
        assertEquals("r-block", week2Block.task.id)
        assertEquals(mon.plusDays(8).atTime(14, 0), week2Block.start)
        assertEquals(mon.plusDays(8).atTime(15, 0), week2Block.end)
        assertTrue(week2Block.projected)

        val week3Block = assertIs<BlockItem>(Agenda.forDay(snap, mon.plusDays(15)).single())
        assertEquals("r-block", week3Block.task.id)
        assertTrue(week3Block.projected)
    }

    @Test fun recurringTaskPreservesCrossDayBlockToDueOffset() {
        val crossDayRecurring =
            Task(
                id = "r-cross",
                title = "每周实验",
                blockStart = mon.atTime(10, 0),
                blockMinutes = 90,
                due = mon.plusDays(2).atTime(23, 59),
                dueHasTime = false,
                repeat = Recurrence(Freq.WEEKLY),
            )
        val snap = Snapshot(tasks = listOf(crossDayRecurring))

        // Single-day query on next week's block day (anchor is Wednesday, block is Monday)
        val nextMonItems = Agenda.forDay(snap, mon.plusDays(7))
        val nextMonBlock = assertIs<BlockItem>(nextMonItems.single())
        assertEquals("r-cross", nextMonBlock.task.id)
        assertEquals(mon.plusDays(7).atTime(10, 0), nextMonBlock.start)
        assertEquals(mon.plusDays(7).atTime(11, 30), nextMonBlock.end)
        assertTrue(nextMonBlock.projected)

        // Single-day query on next week's due day
        val nextWedItems = Agenda.forDay(snap, mon.plusDays(9))
        val nextWedTask = assertIs<TaskItem>(nextWedItems.single())
        assertEquals("r-cross", nextWedTask.task.id)
        assertEquals(mon.plusDays(9).atTime(23, 59), nextWedTask.due)
        assertTrue(nextWedTask.projected)

        // Anchor week items are not projected
        val anchorMonBlock = assertIs<BlockItem>(Agenda.forDay(snap, mon).single())
        assertFalse(anchorMonBlock.projected)
        val anchorWedTask = assertIs<TaskItem>(Agenda.forDay(snap, mon.plusDays(2)).single())
        assertFalse(anchorWedTask.projected)
    }

    @Test fun completedAndDueBeforeNextClassTasksDoNotExpandIntoFuture() {
        val completedRecurring =
            Task(
                id = "done-rec",
                title = "已完成重复",
                due = mon.atTime(12, 0),
                dueHasTime = true,
                done = true,
                repeat = Recurrence(Freq.WEEKLY),
            )
        val beforeClassRecurring =
            Task(
                id = "class-rec",
                title = "下节课前交",
                courseId = "c1",
                dueBeforeNextClass = true,
                repeat = Recurrence(Freq.WEEKLY),
            )
        val snap = Snapshot(semesters = listOf(sem), courses = listOf(c), tasks = listOf(completedRecurring, beforeClassRecurring))
        val range = Agenda.range(snap, mon, mon.plusDays(14))

        // Completed recurring task only appears on anchor day, never on future weeks
        assertEquals(1, range[mon].orEmpty().filterIsInstance<TaskItem>().count { it.task.id == "done-rec" })
        assertEquals(0, range[mon.plusDays(7)].orEmpty().filterIsInstance<TaskItem>().count { it.task.id == "done-rec" })
        assertEquals(0, range[mon.plusDays(14)].orEmpty().filterIsInstance<TaskItem>().count { it.task.id == "done-rec" })

        // dueBeforeNextClass task does not expand into synthetic future occurrences
        val classRecItems =
            range.values
                .flatten()
                .filterIsInstance<TaskItem>()
                .filter { it.task.id == "class-rec" }
        assertEquals(1, classRecItems.size)
        assertFalse(classRecItems.single().projected)

        // Direct TaskExpander check
        assertTrue(TaskExpander.occurrences(completedRecurring, mon.plusDays(1), mon.plusDays(14)).isEmpty())
    }
}
