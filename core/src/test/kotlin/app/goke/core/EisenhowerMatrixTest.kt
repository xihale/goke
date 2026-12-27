package app.goke.core

import app.goke.core.change.Change
import app.goke.core.change.Edits
import app.goke.core.model.EventKind
import app.goke.core.model.Task
import app.goke.core.todo.MatrixQuadrant
import app.goke.core.todo.TaskLogic
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class EisenhowerMatrixTest {
    private val now = LocalDateTime.of(2026, 5, 10, 14, 0)
    private val today: LocalDate = now.toLocalDate()

    private fun task(
        id: String,
        title: String = id,
        priority: Int = 0,
        important: Boolean = false,
        due: LocalDateTime? = null,
        dueHasTime: Boolean = false,
        startDate: LocalDate? = null,
        done: Boolean = false,
        dropped: Boolean = false,
        parentId: String? = null,
        sortOrder: Int = 0,
        extra: Map<String, String> = emptyMap(),
    ): Task =
        Task(
            id = id,
            title = title,
            priority = priority,
            important = important,
            due = due,
            dueHasTime = dueHasTime,
            startDate = startDate,
            done = done,
            dropped = dropped,
            parentId = parentId,
            sortOrder = sortOrder,
            extra = extra,
        )

    @Test
    fun `classifies overdue, today, tomorrow, later, inbox, high-priority, and isImportant tasks`() {
        val overdueHigh = task("overdue-high", priority = 3, due = LocalDateTime.of(today.minusDays(1), LocalTime.of(23, 59)))
        val todayImportant = task("today-important", priority = 0, important = true, due = LocalDateTime.of(today, LocalTime.of(23, 59)))
        val tomorrowMedium = task("tomorrow-medium", priority = 2, due = LocalDateTime.of(today.plusDays(1), LocalTime.of(23, 59)))
        val laterImportant = task("later-important", priority = 2, due = LocalDateTime.of(today.plusDays(5), LocalTime.of(23, 59)))
        val inboxImportant = task("inbox-important", priority = 0, important = true)
        val todayLow = task("today-low", priority = 1, due = LocalDateTime.of(today, LocalTime.of(23, 59)))
        val tomorrowNone = task("tomorrow-none", priority = 0, due = LocalDateTime.of(today.plusDays(1), LocalTime.of(18, 0)), dueHasTime = true)
        val laterLow = task("later-low", priority = 1, due = LocalDateTime.of(today.plusDays(3), LocalTime.of(23, 59)))
        val inboxNone = task("inbox-none", priority = 0)
        val examLater = task("exam-later", priority = 0, due = LocalDateTime.of(today.plusDays(6), LocalTime.of(9, 0)), extra = mapOf("kind" to EventKind.EXAM.name))

        assertEquals(MatrixQuadrant.Q1, TaskLogic.quadrantOf(overdueHigh, overdueHigh.due, now))
        assertEquals(MatrixQuadrant.Q1, TaskLogic.quadrantOf(todayImportant, todayImportant.due, now))
        assertEquals(MatrixQuadrant.Q1, TaskLogic.quadrantOf(tomorrowMedium, tomorrowMedium.due, now))

        assertEquals(MatrixQuadrant.Q2, TaskLogic.quadrantOf(laterImportant, laterImportant.due, now))
        assertEquals(MatrixQuadrant.Q2, TaskLogic.quadrantOf(inboxImportant, inboxImportant.due, now))
        assertEquals(MatrixQuadrant.Q2, TaskLogic.quadrantOf(examLater, examLater.due, now))

        assertEquals(MatrixQuadrant.Q3, TaskLogic.quadrantOf(todayLow, todayLow.due, now))
        assertEquals(MatrixQuadrant.Q3, TaskLogic.quadrantOf(tomorrowNone, tomorrowNone.due, now))

        assertEquals(MatrixQuadrant.Q4, TaskLogic.quadrantOf(laterLow, laterLow.due, now))
        assertEquals(MatrixQuadrant.Q4, TaskLogic.quadrantOf(inboxNone, inboxNone.due, now))
    }

    @Test
    fun `eisenhowerMatrix excludes completed, dropped, and subtask items and sorts open items`() {
        val openQ1Early = task("q1-early", priority = 2, due = LocalDateTime.of(today, LocalTime.of(10, 0)), dueHasTime = true)
        val openQ1Late = task("q1-late", priority = 3, due = LocalDateTime.of(today.plusDays(1), LocalTime.of(23, 59)))
        val doneQ1 = task("q1-done", priority = 3, due = LocalDateTime.of(today, LocalTime.of(23, 59)), done = true)
        val droppedQ1 = task("q1-dropped", priority = 3, due = LocalDateTime.of(today, LocalTime.of(23, 59)), done = true, dropped = true)
        val subtaskQ1 = task("q1-sub", priority = 3, due = LocalDateTime.of(today, LocalTime.of(23, 59)), parentId = "q1-early")
        val openQ4 = task("q4-inbox")

        val sections = TaskLogic.eisenhowerMatrix(listOf(openQ1Late, openQ1Early, doneQ1, droppedQ1, subtaskQ1, openQ4), now)
        assertEquals(4, sections.size)
        assertEquals(listOf("q1-early", "q1-late"), sections.first { it.quadrant == MatrixQuadrant.Q1 }.tasks.map { it.id })
        assertTrue(sections.first { it.quadrant == MatrixQuadrant.Q2 }.tasks.isEmpty())
        assertTrue(sections.first { it.quadrant == MatrixQuadrant.Q3 }.tasks.isEmpty())
        assertEquals(listOf("q4-inbox"), sections.first { it.quadrant == MatrixQuadrant.Q4 }.tasks.map { it.id })
    }

    @Test
    fun `moving between any pair of quadrants places task in target quadrant`() {
        val seeds =
            mapOf(
                MatrixQuadrant.Q1 to task("seed-q1", priority = 3, important = true, due = LocalDateTime.of(today, LocalTime.of(23, 59))),
                MatrixQuadrant.Q2 to task("seed-q2", priority = 2, important = true, due = LocalDateTime.of(today.plusDays(7), LocalTime.of(23, 59))),
                MatrixQuadrant.Q3 to task("seed-q3", priority = 1, important = false, due = LocalDateTime.of(today, LocalTime.of(23, 59))),
                MatrixQuadrant.Q4 to task("seed-q4", priority = 0, important = false, due = null),
            )

        for ((sourceQuadrant, seed) in seeds) {
            assertEquals(sourceQuadrant, TaskLogic.quadrantOf(seed, seed.due, now))
            for (target in MatrixQuadrant.entries) {
                val moved = TaskLogic.movedToQuadrant(seed, target, seed.due, now, nowMillis = 12345L)
                assertEquals(
                    target,
                    TaskLogic.quadrantOf(moved, moved.due, now),
                    "Moving from $sourceQuadrant to $target should classify as $target",
                )
            }
        }
    }

    @Test
    fun `moving an exam task preserves exam marker and never strips kind EXAM`() {
        val exam =
            task(
                id = "exam-1",
                title = "高等数学期末考试",
                priority = 3,
                due = LocalDateTime.of(today, LocalTime.of(9, 0)),
                dueHasTime = true,
                extra = mapOf("kind" to EventKind.EXAM.name, "location" to "教A-101"),
            )

        val cs = Edits.moveToQuadrant(exam, MatrixQuadrant.Q4, exam.due, now, now = 999L, description = "move exam")
        val modified = (cs.changes.single() as Change.Modify).after as Task
        assertTrue(modified.isExam)
        assertEquals(EventKind.EXAM.name, modified.extra["kind"])
        assertEquals("教A-101", modified.extra["location"])
        assertNull(modified.due)

        val movedToQ2 = TaskLogic.movedToQuadrant(exam, MatrixQuadrant.Q2, exam.due, now, nowMillis = 1000L)
        assertTrue(movedToQ2.isExam)
        assertNotNull(movedToQ2.due)
        assertEquals(MatrixQuadrant.Q2, TaskLogic.quadrantOf(movedToQ2, movedToQ2.due, now))
        assertFalse(TaskLogic.isMatrixUrgent(movedToQ2, movedToQ2.due, now))
    }
}
