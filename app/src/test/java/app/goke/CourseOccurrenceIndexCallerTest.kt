package app.goke

import androidx.test.core.app.ApplicationProvider
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.ExceptionType
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.recurrence.CourseExpander
import app.goke.core.todo.TaskLogic
import app.goke.core.todo.TodoWidgetRange
import app.goke.notify.LiveClassNotifier
import app.goke.notify.SnoozePlanner
import app.goke.ui.screens.buildTodoRowModel
import app.goke.ui.screens.todoIndexOf
import app.goke.widget.ParcelWidgetProvider
import app.goke.widget.TodoWidgetProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class CourseOccurrenceIndexCallerTest {
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()
    private val sem = Semester("sem1", "2026秋", LocalDate.of(2026, 8, 31), totalWeeks = 20, isCurrent = true)
    private val now = LocalDateTime.of(2026, 9, 7, 8, 15)

    private fun measureExpansions(block: () -> Unit): Int = CourseExpander.measureExpansions(block)

    private fun buildDataset(
        courseCount: Int = 40,
        exceptionCount: Int = 20,
        taskCount: Int = 40,
        parcelTasks: Boolean = false,
    ): Snapshot {
        val weeks = (1..16).toSet()
        val courses =
            (0 until courseCount).map { i ->
                val dow = (i % 5) + 1
                val sp = ((i / 5) % 4) * 2 + 1
                Course(
                    id = "c-$i",
                    semesterId = sem.id,
                    name = "Course $i",
                    room = "R-$i",
                    dayOfWeek = dow,
                    startPeriod = sp,
                    endPeriod = sp + 1,
                    weeks = weeks,
                )
            }
        val exceptions =
            (0 until exceptionCount).map { i ->
                CourseException(
                    id = "ex-$i",
                    courseId = "c-$i",
                    week = 4,
                    type = ExceptionType.CANCEL,
                )
            }
        val tasks =
            (0 until taskCount).map { i ->
                Task(
                    id = "t-$i",
                    title = if (parcelTasks) "菜鸟驿站取件码 12-3-${1000 + i}" else "HW $i",
                    courseId = "c-$i",
                    due = now.plusHours(1),
                    dueBeforeNextClass = true,
                    sortOrder = i,
                    source = if (parcelTasks) Source.PARCEL else Source.MANUAL,
                    extra = if (parcelTasks) mapOf("code" to "12-3-${1000 + i}") else emptyMap(),
                )
            }
        return Snapshot(
            semesters = listOf(sem),
            courses = courses,
            exceptions = exceptions,
            tasks = tasks,
        )
    }

    @Test
    fun `TodoWidgetProvider buildRows expands each course-week at most once per Snapshot`() {
        val snap = buildDataset()
        val expansions =
            measureExpansions {
                val (rows1, count1) = TodoWidgetProvider.buildRows(app, snap, now, TodoWidgetRange.TODAY)
                val (rows2, count2) = TodoWidgetProvider.buildRows(app, snap, now, TodoWidgetRange.TODAY)
                assertEquals(40, count1)
                assertEquals(40, count2)
                assertEquals(rows1, rows2)
                assertTrue(rows1.all { it.due != null })
            }
        assertEquals(40 * 16, expansions)
    }

    @Test
    fun `ParcelWidgetProvider buildRows expands each course-week at most once per Snapshot`() {
        val snap = buildDataset(parcelTasks = true)
        val expansions =
            measureExpansions {
                val rows1 = ParcelWidgetProvider.buildRows(app, snap, now)
                val rows2 = ParcelWidgetProvider.buildRows(app, snap, now)
                assertEquals(30, rows1.size)
                assertEquals(rows1, rows2)
                assertTrue(rows1.all { it.due != null })
            }
        assertEquals(40 * 16, expansions)
    }

    @Test
    fun `todoIndexOf and buildTodoRowModel expand each course-week at most once per Snapshot`() {
        val snap = buildDataset()
        val expansions =
            measureExpansions {
                val idx1 = todoIndexOf(snap, now)
                val idx2 = todoIndexOf(snap, now)
                assertEquals(40, idx1.due.size)
                assertEquals(idx1.due, idx2.due)
                for (t in snap.tasks) {
                    val expected = TaskLogic.effectiveDue(t, snap.courseOccurrenceIndex, now)
                    assertEquals(expected, idx1.due[t.id])
                    val model = buildTodoRowModel(t, snap, now, idx1, context = app)
                    assertNotNull(model.dueText)
                }
            }
        assertEquals(40 * 16, expansions)
    }

    @Test
    fun `LiveClassNotifier evaluate reuses Snapshot courseOccurrenceIndex across repeated calls`() {
        val snap = buildDataset()
        val expansions =
            measureExpansions {
                repeat(4) { step ->
                    val eval = LiveClassNotifier.evaluate(snap, now.plusMinutes(step.toLong()))
                    assertNotNull(eval.state)
                    assertTrue(eval.state!!.pendingTaskCount > 0)
                }
            }
        // 1 index build (40*16 = 640) + 4 single-day window scans (<= 40 per call); unindexed would be >= 4*640 = 2560
        assertTrue(
            "Expected LiveClassNotifier.evaluate to reuse cached index, got $expansions expansions",
            expansions <= 40 * 16 + 4 * 40,
        )
    }

    @Test
    fun `SnoozePlanner resolveTargetAt expands each course-week at most once across tasks on Snapshot`() {
        val snap = buildDataset()
        val expansions =
            measureExpansions {
                for (t in snap.tasks) {
                    val target = SnoozePlanner.resolveTargetAt(t, snap, now)
                    assertEquals(TaskLogic.effectiveDue(t, snap.courseOccurrenceIndex, now), target)
                }
            }
        assertEquals(40 * 16, expansions)
    }
}
