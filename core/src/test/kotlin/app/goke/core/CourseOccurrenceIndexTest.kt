package app.goke.core

import app.goke.core.agenda.Agenda
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.EventKind
import app.goke.core.model.ExceptionType
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.core.recurrence.CourseExpander
import app.goke.core.recurrence.CourseOccurrenceIndex
import app.goke.core.todo.TaskLogic
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CourseOccurrenceIndexTest {
    private val sem = Semester("sem1", "2026秋", LocalDate.of(2026, 8, 31), totalWeeks = 20)
    private val otherSem = Semester("sem2", "2027春", LocalDate.of(2027, 3, 1), totalWeeks = 20)

    private inline fun measureExpansions(block: () -> Unit): Int {
        val counter = AtomicInteger(0)
        CourseExpander.expandOneCounter.set(counter)
        try {
            block()
        } finally {
            CourseExpander.expandOneCounter.remove()
        }
        return counter.get()
    }

    @Test
    fun `index matches uncached CourseExpander for regular, multi-slot, cancelled, rescheduled, custom-time and exam-promoted courses`() {
        val mon =
            Course(
                id = "c-mon",
                semesterId = sem.id,
                name = "高等数学",
                room = "教1-101",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = (1..16).toSet(),
            )
        val wed =
            Course(
                id = "c-wed",
                semesterId = sem.id,
                name = " 高等数学 ",
                room = "教1-202",
                dayOfWeek = 3,
                startPeriod = 3,
                endPeriod = 4,
                weeks = (1..16).toSet(),
            )
        val examSameName =
            Course(
                id = "c-exam",
                semesterId = sem.id,
                name = "高等数学",
                room = "",
                dayOfWeek = 3,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(8),
                kind = EventKind.EXAM,
            )
        val customClock =
            Course(
                id = "c-custom",
                semesterId = sem.id,
                name = "实验课",
                room = "实验楼-401",
                dayOfWeek = 5,
                startPeriod = 5,
                endPeriod = 6,
                weeks = setOf(1, 2, 3, 4),
                startTime = LocalTime.of(14, 15),
                endTime = LocalTime.of(16, 45),
            )
        val deletedCourse =
            Course(
                id = "c-del",
                semesterId = sem.id,
                name = "高等数学",
                dayOfWeek = 2,
                startPeriod = 1,
                endPeriod = 2,
                weeks = (1..16).toSet(),
                deletedAt = 100L,
            )
        val otherSemCourse =
            Course(
                id = "c-other",
                semesterId = otherSem.id,
                name = "高等数学",
                dayOfWeek = 2,
                startPeriod = 1,
                endPeriod = 2,
                weeks = (1..16).toSet(),
            )

        val exceptions =
            listOf(
                CourseException("ex-cancel", mon.id, week = 2, type = ExceptionType.CANCEL),
                CourseException(
                    id = "ex-move-in",
                    courseId = wed.id,
                    week = 5,
                    type = ExceptionType.RESCHEDULE,
                    newWeek = 2,
                    newDayOfWeek = 4,
                    newStartPeriod = 7,
                    newEndPeriod = 8,
                    newRoom = "教3-301",
                ),
                CourseException(
                    id = "ex-move-out",
                    courseId = customClock.id,
                    week = 4,
                    type = ExceptionType.RESCHEDULE,
                    newWeek = 21,
                    newDayOfWeek = 1,
                    newRoom = "补课室",
                ),
                CourseException("ex-deleted", mon.id, week = 3, type = ExceptionType.CANCEL, deletedAt = 200L),
            )

        val courses = listOf(mon, wed, examSameName, customClock, deletedCourse, otherSemCourse)
        val index = CourseOccurrenceIndex(sem, courses, exceptions)

        // Verify occurrence(courseId, originalWeek) parity
        for (c in courses) {
            for (w in listOf(1, 2, 3, 4, 5, 8, 16, 20)) {
                assertEquals(
                    CourseExpander.occurrence(sem, courses, exceptions, c.id, w),
                    index.occurrence(c.id, w),
                    "occurrence mismatch for ${c.id} week $w",
                )
            }
        }

        // Verify nextOccurrence(courseId, after) parity across key timestamps including exam week & post-semester
        val timestamps =
            listOf(
                LocalDateTime.of(2026, 8, 30, 12, 0),
                LocalDateTime.of(2026, 9, 1, 10, 0),
                LocalDateTime.of(2026, 9, 7, 8, 0),
                LocalDateTime.of(2026, 9, 10, 8, 0),
                LocalDateTime.of(2026, 10, 21, 9, 0), // Week 8 exam day for 高等数学
                LocalDateTime.of(2026, 9, 18, 15, 0), // Week 3 custom clock
                LocalDateTime.of(2026, 9, 25, 17, 0), // After week 4 custom clock (rescheduled to week 21 > totalWeeks)
                LocalDateTime.of(2027, 2, 1, 0, 0),
            )
        for (cid in listOf(mon.id, wed.id, examSameName.id, customClock.id, deletedCourse.id, otherSemCourse.id, "missing")) {
            for (ts in timestamps) {
                assertEquals(
                    CourseExpander.nextOccurrence(sem, courses, exceptions, cid, ts),
                    index.nextOccurrence(cid, ts),
                    "nextOccurrence mismatch for $cid after $ts",
                )
            }
        }

        // Verify exam promotion inherited room from suppressed regular occurrence
        val examOcc = index.nextOccurrence(mon.id, LocalDateTime.of(2026, 10, 21, 9, 0))
        assertNotNull(examOcc)
        assertEquals(examSameName.id, examOcc.course.id)
        assertEquals("教1-202", examOcc.room)

        // Verify week-range clamping still includes outside rescheduled exception moved into week 2
        val week2Occs = CourseExpander.occurrencesInWeek(sem, courses, exceptions, 2)
        assertTrue(week2Occs.any { it.course.id == wed.id && it.originalWeek == 5 && it.week == 2 && it.room == "教3-301" })
        assertTrue(week2Occs.none { it.course.id == mon.id && it.originalWeek == 2 })

        // Verify out-of-semester rescheduled session is returned by occurrence() but excluded by nextOccurrence()
        assertNotNull(index.occurrence(customClock.id, 4))
        assertNull(index.nextOccurrence(customClock.id, LocalDateTime.of(2026, 9, 25, 17, 0)))
    }

    @Test
    fun `timeline evaluates dueOf at most once per top-level task`() {
        val now = LocalDateTime.of(2026, 9, 7, 10, 0)
        val tasks =
            (1..20).map { i ->
                Task(
                    id = "t-$i",
                    title = "Task $i",
                    due = now.plusHours(i.toLong()),
                    dueHasTime = true,
                    priority = i % 4,
                    sortOrder = 20 - i,
                )
            } +
                Task(id = "t-sub", title = "Sub", parentId = "t-1", due = now.plusHours(1))

        val calls = HashMap<String, Int>()
        val sections =
            TaskLogic.timeline(tasks, now) { task ->
                calls[task.id] = (calls[task.id] ?: 0) + 1
                task.due
            }

        assertEquals(20, calls.size)
        assertTrue(calls.values.all { it == 1 }, "Expected dueOf called once per top-level task, got: $calls")
        assertTrue(sections.isNotEmpty())
    }

    @Test
    fun `bounded expansion count for 40 courses and 40 linked tasks in one scheduling pass`() {
        val weeks = (1..16).toSet()
        val courses =
            (0 until 40).map { i ->
                val dow = (i % 5) + 1
                val sp = ((i / 5) % 4) * 2 + 1
                Course(
                    id = "c-$i",
                    semesterId = sem.id,
                    name = "Course ${i % 20}",
                    room = "R-$i",
                    dayOfWeek = dow,
                    startPeriod = sp,
                    endPeriod = sp + 1,
                    weeks = weeks,
                )
            }
        val tasks =
            (0 until 40).map { i ->
                Task(
                    id = "t-$i",
                    title = "HW $i",
                    courseId = "c-$i",
                    dueBeforeNextClass = true,
                    sortOrder = i,
                )
            }
        val snap = Snapshot(semesters = listOf(sem), courses = courses, tasks = tasks)
        val from = LocalDate.of(2026, 9, 7)
        val to = from.plusDays(7)
        val now = LocalDateTime.of(2026, 9, 7, 8, 0)

        // 1. Single indexed pass: 1 index build + 40 effectiveDue + 40 tasksByOccurrence + 40 forOccurrence
        val indexedExpansions =
            measureExpansions {
                val index = CourseOccurrenceIndex(sem, courses, emptyList())
                val dues = tasks.map { TaskLogic.effectiveDue(it, index, now) }
                assertTrue(dues.all { it != null })
                val grouped = TaskLogic.tasksByOccurrence(tasks, index, now)
                assertTrue(grouped.isNotEmpty())
                val sampleOcc = index.nextOccurrence("c-0", now)!!
                val rel = TaskLogic.forOccurrence(tasks, index, sampleOcc, now)
                assertTrue(rel.isNotEmpty())
            }
        assertEquals(40 * 16, indexedExpansions, "Indexed pass should expand each course-week exactly once")

        // 2. Unindexed TaskLogic.forOccurrence still builds at most 1 index per call (not O(T * C * W))
        val sampleOcc = CourseExpander.nextOccurrence(sem, courses, emptyList(), "c-0", now)!!
        val forOccExpansions =
            measureExpansions {
                val rel = TaskLogic.forOccurrence(tasks, sem, courses, emptyList(), sampleOcc, now)
                assertTrue(rel.isNotEmpty())
            }
        assertEquals(40 * 16, forOccExpansions, "TaskLogic.forOccurrence must not re-expand per task")

        // 3. Agenda.range expands clamped [from, to] window + at most 1 full-semester index for all 40 tasks
        val agendaExpansions =
            measureExpansions {
                val range = Agenda.range(snap, from, to, includeDoneTasks = false)
                assertTrue(range.isNotEmpty())
            }
        assertTrue(
            agendaExpansions <= 40 * 16 + 40 * 2,
            "Agenda.range expansions ($agendaExpansions) exceeded bounded budget",
        )
    }
}
