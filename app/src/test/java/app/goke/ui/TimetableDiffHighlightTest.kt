package app.goke.ui

import app.goke.core.agenda.CellKind
import app.goke.core.agenda.DiffKind
import app.goke.core.agenda.SyncDiffEntry
import app.goke.core.agenda.TimetableCell
import app.goke.core.model.Course
import app.goke.core.recurrence.CourseOccurrence
import app.goke.ui.screens.isDiffHighlightedCell
import app.goke.ui.screens.shouldAnimateDiffHighlight
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class TimetableDiffHighlightTest {
    private fun cell(
        kind: CellKind,
        courseId: String = "course-1",
        courseName: String = "Calculus",
    ): TimetableCell {
        val date = LocalDate.of(2026, 9, 7)
        val course =
            Course(
                id = courseId,
                semesterId = "sem-1",
                name = courseName,
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1),
            )
        val occ =
            CourseOccurrence(
                course = course,
                week = 1,
                date = date,
                startPeriod = 1,
                endPeriod = 2,
                start = LocalDateTime.of(2026, 9, 7, 8, 30),
                end = LocalDateTime.of(2026, 9, 7, 10, 5),
                room = "A101",
                rescheduled = false,
            )
        return TimetableCell(occ = occ, kind = kind)
    }

    @Test
    fun shouldAnimateDiffHighlightSkipsNormalAndEnablesDiffKinds() {
        assertFalse(shouldAnimateDiffHighlight(CellKind.NORMAL))
        assertTrue(shouldAnimateDiffHighlight(CellKind.ADDED))
        assertTrue(shouldAnimateDiffHighlight(CellKind.MODIFIED))
        assertTrue(shouldAnimateDiffHighlight(CellKind.REMOVED))
    }

    @Test
    fun isDiffHighlightedCellReturnsFalseWhenHighlightedEntryIsNull() {
        assertFalse(isDiffHighlightedCell(cell(CellKind.NORMAL), null))
        assertFalse(isDiffHighlightedCell(cell(CellKind.ADDED), null))
        assertFalse(isDiffHighlightedCell(cell(CellKind.MODIFIED), null))
        assertFalse(isDiffHighlightedCell(cell(CellKind.REMOVED), null))
    }

    @Test
    fun isDiffHighlightedCellNeverMatchesNormalCells() {
        val entry = SyncDiffEntry(id = "course-1", kind = DiffKind.MODIFIED, courseName = "Calculus")
        assertFalse(isDiffHighlightedCell(cell(CellKind.NORMAL, courseId = "course-1", courseName = "Calculus"), entry))
        assertFalse(isDiffHighlightedCell(cell(CellKind.NORMAL, courseId = "other", courseName = "Calculus"), entry))
        assertFalse(isDiffHighlightedCell(cell(CellKind.NORMAL, courseId = "course-1", courseName = "Other"), entry))
    }

    @Test
    fun isDiffHighlightedCellMatchesNonNormalCellsByIdOrCourseName() {
        val entry = SyncDiffEntry(id = "course-1", kind = DiffKind.ADDED, courseName = "Calculus")

        for (kind in listOf(CellKind.ADDED, CellKind.MODIFIED, CellKind.REMOVED)) {
            assertTrue(isDiffHighlightedCell(cell(kind, courseId = "course-1", courseName = "Different Name"), entry))
            assertTrue(isDiffHighlightedCell(cell(kind, courseId = "different-id", courseName = "Calculus"), entry))
            assertFalse(isDiffHighlightedCell(cell(kind, courseId = "different-id", courseName = "Different Name"), entry))
        }
    }
}
