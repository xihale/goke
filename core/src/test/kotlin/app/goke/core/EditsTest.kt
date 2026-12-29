package app.goke.core

import app.goke.core.change.Change
import app.goke.core.change.Edits
import app.goke.core.change.apply
import app.goke.core.change.undo
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.ExceptionType
import app.goke.core.model.Freq
import app.goke.core.model.Habit
import app.goke.core.model.HabitCheckIn
import app.goke.core.model.Recurrence
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.core.model.TaskList
import app.goke.core.util.SequentialIds
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EditsTest {
    private val sem = Semester("s", "学期", LocalDate.of(2026, 8, 31))
    private val c = Course("c1", "s", "高数", dayOfWeek = 1, startPeriod = 1, endPeriod = 2, weeks = setOf(1, 2, 3))
    private val ex = CourseException("e1", "c1", 2, ExceptionType.CANCEL)
    private val list = TaskList("l1", "清单")
    private val parent = Task("t1", "父", listId = "l1")
    private val sub = Task("t2", "子", parentId = "t1")
    private val snap = Snapshot(listOf(sem), listOf(c), listOf(ex), emptyList(), listOf(parent, sub), listOf(list))
    private val ids = SequentialIds("x")

    @Test fun saveChoosesAddOrModify() {
        assertIs<Change.Add>(Edits.save(snap, c.copy(id = "new"), "新增", 1, ids).changes.single())
        assertIs<Change.Modify>(Edits.save(snap, c.copy(name = "改"), "修改", 1, ids).changes.single())
    }

    @Test fun deleteCourseCascadesExceptionsAndUndoRestores() {
        val cs = Edits.delete(snap, c, "删除", 5, ids)
        assertEquals(2, cs.removeCount)
        val after = snap.apply(cs, 5).live()
        assertTrue(after.courses.isEmpty() && after.exceptions.isEmpty())
        val back = after.let { snap.apply(cs, 5).undo(cs, 6).live() }
        assertEquals(1, back.courses.size)
        assertEquals(1, back.exceptions.size)
    }

    @Test fun deleteTaskRemovesSubtasks() {
        val cs = Edits.delete(snap, parent, "删除", 5, ids)
        assertTrue(
            snap
                .apply(cs, 5)
                .live()
                .tasks
                .isEmpty(),
        )
    }

    @Test fun deleteListKeepsTasks() {
        val cs = Edits.delete(snap, list, "删除", 5, ids)
        val after = snap.apply(cs, 5).live()
        assertTrue(after.lists.isEmpty())
        assertNull(after.tasks.first { it.id == "t1" }.listId)
    }

    @Test fun repeatingTaskGeneratesNext() {
        val rep = Task("r", "每周", due = LocalDateTime.of(2026, 9, 7, 9, 0), dueHasTime = true, repeat = Recurrence(Freq.WEEKLY))
        val s = snap.put(rep)
        val cs = Edits.toggleTask(s, rep, true, 100, LocalDateTime.of(2026, 9, 7, 10, 0), "完成", ids)
        assertEquals(2, cs.changes.size)
        val a = s.apply(cs, 100).live().tasks
        assertTrue(a.first { it.id == "r" }.done)
        assertTrue(a.any { it.id != "r" && it.title == "每周" && !it.done && it.due!!.toLocalDate() == LocalDate.of(2026, 9, 14) })
    }

    @Test fun copyToNextSemester() {
        val cs = Edits.copyToNextSemester(snap, sem, "下学期", LocalDate.of(2027, 2, 22), 9, "复制", ids)
        val a = snap.apply(cs, 9).live()
        assertEquals(2, a.semesters.size)
        assertEquals("下学期", a.currentSemester!!.name)
        assertEquals(2, a.courses.size)
        assertTrue(a.courses.any { it.semesterId == a.currentSemester!!.id })
    }

    @Test fun topLevelTrashHidesCourseExceptionAndHabitCheckIn() {
        val habit = Habit("h1", "背单词", startDate = LocalDate.of(2026, 9, 1))
        val checkIn1 = HabitCheckIn("ci1", "h1", LocalDate.of(2026, 9, 1))
        val checkIn2 = HabitCheckIn("ci2", "h1", LocalDate.of(2026, 9, 2))
        val withHabit = snap.putAll(listOf(habit, checkIn1, checkIn2))

        val afterCourseDelete = withHabit.apply(Edits.delete(withHabit, c, "删课", 10, ids), 10)
        val afterTaskDelete = afterCourseDelete.apply(Edits.delete(afterCourseDelete, parent, "删任务", 20, ids), 20)
        val afterHabitDelete = afterTaskDelete.apply(Edits.delete(afterTaskDelete, habit, "删习惯", 30, ids), 30)

        val topLevel = Edits.topLevelTrash(afterHabitDelete)
        assertTrue(topLevel.none { it is CourseException })
        assertTrue(topLevel.none { it is HabitCheckIn })
        assertEquals(listOf("h1", "t1", "t2", "c1"), topLevel.map { it.id })
    }

    @Test fun trashedDependentsResolvesHabitCourseAndTaskChildren() {
        val habit1 = Habit("h1", "跑步", startDate = LocalDate.of(2026, 9, 1))
        val habit2 = Habit("h2", "阅读", startDate = LocalDate.of(2026, 9, 1))
        val h1Deleted1 = HabitCheckIn("ci1", "h1", LocalDate.of(2026, 9, 1), deletedAt = 30)
        val h1Deleted2 = HabitCheckIn("ci2", "h1", LocalDate.of(2026, 9, 2), deletedAt = 30)
        val h1Live = HabitCheckIn("ci3", "h1", LocalDate.of(2026, 9, 3), deletedAt = null)
        val h2Deleted = HabitCheckIn("ci4", "h2", LocalDate.of(2026, 9, 1), deletedAt = 30)

        val trashedSnap =
            Snapshot(
                semesters = listOf(sem),
                courses = listOf(c.copy(deletedAt = 10)),
                exceptions = listOf(ex.copy(deletedAt = 10), CourseException("e2", "c1", 3, ExceptionType.CANCEL, deletedAt = null)),
                tasks = listOf(parent.copy(deletedAt = 20), sub.copy(deletedAt = 20), Task("t3", "活子", parentId = "t1", deletedAt = null)),
                habits = listOf(habit1.copy(deletedAt = 30), habit2.copy(deletedAt = 30)),
                habitCheckIns = listOf(h1Deleted1, h1Deleted2, h1Live, h2Deleted),
            )

        assertEquals(setOf("ci1", "ci2"), Edits.trashedDependents(trashedSnap, habit1.copy(deletedAt = 30)).map { it.id }.toSet())
        assertEquals(setOf("e1"), Edits.trashedDependents(trashedSnap, c.copy(deletedAt = 10)).map { it.id }.toSet())
        assertEquals(setOf("t2"), Edits.trashedDependents(trashedSnap, parent.copy(deletedAt = 20)).map { it.id }.toSet())
        assertTrue(Edits.trashedDependents(trashedSnap, list.copy(deletedAt = 40)).isEmpty())
    }

    @Test fun habitDeleteRestoreAndPurgeLeaveZeroOrphanedCheckIns() {
        val habit = Habit("h1", "喝水", startDate = LocalDate.of(2026, 9, 1))
        val ci1 = HabitCheckIn("ci1", "h1", LocalDate.of(2026, 9, 1))
        val ci2 = HabitCheckIn("ci2", "h1", LocalDate.of(2026, 9, 2))
        val initial = snap.putAll(listOf(habit, ci1, ci2))

        val deleted = initial.apply(Edits.delete(initial, habit, "删习惯", 100, ids), 100)
        assertTrue(deleted.live().habits.isEmpty())
        assertTrue(deleted.live().habitCheckIns.isEmpty())
        assertEquals(listOf("h1"), Edits.topLevelTrash(deleted).map { it.id })

        val deletedHabit = deleted.find("h1")!!
        val restoredRecords = Edits.trashCascadeRecords(deleted, deletedHabit).map { it.withMeta(200, null) }
        val restored = deleted.putAll(restoredRecords)
        assertEquals(listOf("h1"), restored.live().habits.map { it.id })
        assertEquals(
            setOf("ci1", "ci2"),
            restored
                .live()
                .habitCheckIns
                .map { it.id }
                .toSet(),
        )
        assertTrue(Edits.topLevelTrash(restored).isEmpty())

        val deletedAgain = restored.apply(Edits.delete(restored, restored.habits.single(), "再删习惯", 300, ids), 300)
        val purged = deletedAgain.purgeAll(Edits.trashCascadeRecords(deletedAgain, deletedAgain.find("h1")!!))
        assertTrue(purged.habits.isEmpty())
        assertTrue(purged.habitCheckIns.isEmpty())
        assertTrue(Edits.topLevelTrash(purged).isEmpty())
    }
}
