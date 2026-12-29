package app.goke.core.change

import app.goke.core.model.PeriodTime
import app.goke.core.model.Semester
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime

class TimetableEditGuardsTest {
    private val baseSemester =
        Semester(
            id = "sem-1",
            name = "2026 秋季学期",
            week1Monday = LocalDate.of(2026, 8, 31),
            totalWeeks = 18,
            accentColorIndex = null,
            showWeekendOverride = null,
        )

    @Test
    fun `resolveSemesterDraft keeps previous non-blank name and saves other modified fields`() {
        val draft =
            SemesterEditDraft(
                name = "   ",
                week1Monday = LocalDate.of(2026, 9, 9), // Wednesday -> normalized to Monday 2026-09-07
                totalWeeks = 20,
                accentColorIndex = 3,
                showWeekendOverride = true,
            )

        val resolution = TimetableEditGuards.resolveSemesterDraft(baseSemester, draft)

        assertTrue(resolution.keptPreviousName)
        val updated = resolution.updated
        assertNotNull(updated)
        assertEquals(baseSemester.name, updated!!.name)
        assertEquals(LocalDate.of(2026, 9, 7), updated.week1Monday)
        assertEquals(20, updated.totalWeeks)
        assertEquals(3, updated.accentColorIndex)
        assertEquals(true, updated.showWeekendOverride)
    }

    @Test
    fun `resolveSemesterDraft reports keptPreviousName without committing when only name is cleared`() {
        val draft =
            SemesterEditDraft(
                name = "",
                week1Monday = baseSemester.week1Monday,
                totalWeeks = baseSemester.totalWeeks,
                accentColorIndex = baseSemester.accentColorIndex,
                showWeekendOverride = baseSemester.showWeekendOverride,
            )

        val resolution = TimetableEditGuards.resolveSemesterDraft(baseSemester, draft)

        assertTrue(resolution.keptPreviousName)
        assertNull(resolution.updated)
    }

    @Test
    fun `resolveSemesterDraft does not commit when both persisted and draft names are blank`() {
        val blankPersisted = baseSemester.copy(name = "  ")
        val draft =
            SemesterEditDraft(
                name = "",
                week1Monday = baseSemester.week1Monday,
                totalWeeks = 20,
                accentColorIndex = 1,
                showWeekendOverride = false,
            )

        val resolution = TimetableEditGuards.resolveSemesterDraft(blankPersisted, draft)

        assertFalse(resolution.keptPreviousName)
        assertNull(resolution.updated)
    }

    @Test
    fun `resolveSemesterDraft trims non-blank name and skips no-op edits`() {
        val unchanged =
            SemesterEditDraft(
                name = "  ${baseSemester.name}  ",
                week1Monday = LocalDate.of(2026, 9, 2), // same week -> Monday 2026-08-31
                totalWeeks = baseSemester.totalWeeks,
                accentColorIndex = baseSemester.accentColorIndex,
                showWeekendOverride = baseSemester.showWeekendOverride,
            )
        val unchangedRes = TimetableEditGuards.resolveSemesterDraft(baseSemester, unchanged)
        assertFalse(unchangedRes.keptPreviousName)
        assertNull(unchangedRes.updated)

        val renamed = unchanged.copy(name = "  2026 秋（新版）  ")
        val renamedRes = TimetableEditGuards.resolveSemesterDraft(baseSemester, renamed)
        assertFalse(renamedRes.keptPreviousName)
        assertEquals("2026 秋（新版）", renamedRes.updated?.name)
    }

    @Test
    fun `nextPeriodCandidate computes normal period and clamps late-night end to 23_59`() {
        val morning = listOf(PeriodTime(1, LocalTime.of(8, 0), LocalTime.of(8, 45)))
        assertEquals(
            PeriodTime(2, LocalTime.of(8, 50), LocalTime.of(9, 35)),
            TimetableEditGuards.nextPeriodCandidate(morning),
        )

        val boundary2309 = listOf(PeriodTime(11, LocalTime.of(22, 24), LocalTime.of(23, 9)))
        assertEquals(
            PeriodTime(12, LocalTime.of(23, 14), LocalTime.of(23, 59)),
            TimetableEditGuards.nextPeriodCandidate(boundary2309),
        )

        val late2315 = listOf(PeriodTime(12, LocalTime.of(22, 30), LocalTime.of(23, 15)))
        val candidate2315 = TimetableEditGuards.nextPeriodCandidate(late2315)
        assertEquals(PeriodTime(13, LocalTime.of(23, 20), LocalTime.of(23, 59)), candidate2315)
        assertTrue(candidate2315!!.start.isBefore(candidate2315.end))

        val oneMinuteLeft = listOf(PeriodTime(12, LocalTime.of(23, 0), LocalTime.of(23, 53)))
        assertEquals(
            PeriodTime(13, LocalTime.of(23, 58), LocalTime.of(23, 59)),
            TimetableEditGuards.nextPeriodCandidate(oneMinuteLeft),
        )
    }

    @Test
    fun `nextPeriodCandidate returns null when no valid slot remains before midnight or list is empty`() {
        assertNull(TimetableEditGuards.nextPeriodCandidate(emptyList()))
        assertNull(TimetableEditGuards.nextPeriodCandidate(listOf(PeriodTime(12, LocalTime.of(23, 0), LocalTime.of(23, 54)))))
        assertNull(TimetableEditGuards.nextPeriodCandidate(listOf(PeriodTime(12, LocalTime.of(23, 0), LocalTime.of(23, 55)))))
        assertNull(TimetableEditGuards.nextPeriodCandidate(listOf(PeriodTime(12, LocalTime.of(23, 0), LocalTime.of(23, 59)))))
    }

    @Test
    fun `areValidPeriods requires non-empty list with start strictly before end`() {
        assertFalse(TimetableEditGuards.areValidPeriods(emptyList()))
        assertTrue(
            TimetableEditGuards.areValidPeriods(
                listOf(
                    PeriodTime(1, LocalTime.of(8, 0), LocalTime.of(8, 45)),
                    PeriodTime(2, LocalTime.of(23, 20), LocalTime.of(23, 59)),
                ),
            ),
        )
        assertFalse(
            TimetableEditGuards.areValidPeriods(
                listOf(
                    PeriodTime(1, LocalTime.of(8, 0), LocalTime.of(8, 45)),
                    PeriodTime(2, LocalTime.of(10, 0), LocalTime.of(10, 0)),
                ),
            ),
        )
        assertFalse(
            TimetableEditGuards.areValidPeriods(
                listOf(
                    PeriodTime(1, LocalTime.of(8, 0), LocalTime.of(8, 45)),
                    PeriodTime(2, LocalTime.of(23, 20), LocalTime.of(0, 5)),
                ),
            ),
        )
    }
}
