package app.goke.ui.components

import app.goke.core.model.Semester
import app.goke.core.time.SemesterCalendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class WeekTrackMathTest {
    private fun calendarStarting(
        week1Monday: LocalDate,
        totalWeeks: Int = 20,
    ): SemesterCalendar =
        SemesterCalendar(
            Semester(
                id = "sem-1",
                name = "2026-2027-1",
                week1Monday = week1Monday,
                totalWeeks = totalWeeks,
            ),
        )

    @Test
    fun weeksToSegmentsHandlesEmptyPointsLinesAndUnsortedInput() {
        assertEquals(emptyList<IntRange>(), WeekTrackMath.weeksToSegments(emptySet()))
        assertEquals(listOf(5..5), WeekTrackMath.weeksToSegments(setOf(5)))
        assertEquals(
            listOf(1..1, 3..5, 8..8, 10..12),
            WeekTrackMath.weeksToSegments(setOf(12, 3, 1, 5, 10, 4, 8, 11)),
        )
    }

    @Test
    fun toggleWeekPointAddsAndRemovesSingleWeek() {
        val added = WeekTrackMath.toggleWeekPoint(setOf(3, 4), 7)
        assertEquals(setOf(3, 4, 7), added)

        val removed = WeekTrackMath.toggleWeekPoint(added, 4)
        assertEquals(setOf(3, 7), removed)
    }

    @Test
    fun applyDragRangeAddsAndRemovesInBothDirections() {
        val base = setOf(2, 10)
        assertEquals(
            setOf(2, 4, 5, 6, 10),
            WeekTrackMath.applyDragRange(base, startWeek = 4, endWeek = 6, adding = true),
        )
        assertEquals(
            setOf(2, 4, 5, 6, 10),
            WeekTrackMath.applyDragRange(base, startWeek = 6, endWeek = 4, adding = true),
        )

        val full = (1..8).toSet()
        assertEquals(
            setOf(1, 2, 6, 7, 8),
            WeekTrackMath.applyDragRange(full, startWeek = 5, endWeek = 3, adding = false),
        )
    }

    @Test
    fun adjustSegmentEndpointShrinksExtendsAndMergesWithNeighbors() {
        val base = setOf(2, 5, 6, 7, 10, 11)
        val seg = 5..7

        // Shrink start down to 1 week
        assertEquals(
            setOf(2, 7, 10, 11),
            WeekTrackMath.adjustSegmentEndpoint(base, seg, draggingStart = true, targetWeek = 7),
        )
        // Clamping past opposite endpoint still shrinks cleanly to 1 week
        assertEquals(
            setOf(2, 7, 10, 11),
            WeekTrackMath.adjustSegmentEndpoint(base, seg, draggingStart = true, targetWeek = 9),
        )
        assertEquals(
            setOf(2, 5, 10, 11),
            WeekTrackMath.adjustSegmentEndpoint(base, seg, draggingStart = false, targetWeek = 3),
        )

        // Extend start to merge with left neighbor (2)
        val mergedLeft = WeekTrackMath.adjustSegmentEndpoint(base, seg, draggingStart = true, targetWeek = 3)
        assertEquals(setOf(2, 3, 4, 5, 6, 7, 10, 11), mergedLeft)
        assertEquals(listOf(2..7, 10..11), WeekTrackMath.weeksToSegments(mergedLeft))

        // Extend end to merge with right neighbor (10..11)
        val mergedRight = WeekTrackMath.adjustSegmentEndpoint(base, seg, draggingStart = false, targetWeek = 9)
        assertEquals(setOf(2, 5, 6, 7, 8, 9, 10, 11), mergedRight)
        assertEquals(listOf(2..2, 5..11), WeekTrackMath.weeksToSegments(mergedRight))
    }

    @Test
    fun weeksUntilMonthEndIncludesRemainingWeeksInSameYearMonth() {
        // Week 1 Monday = 2026-08-31 -> Week 16 Monday = 2026-12-14
        val cal = calendarStarting(LocalDate.of(2026, 8, 31), totalWeeks = 20)
        val anchorDate = LocalDate.of(2026, 12, 14) // Monday, week 16

        // Mondays in Dec 2026 from Dec 14: Dec 14 (w16), Dec 21 (w17), Dec 28 (w18); w19 is Jan 4 2027
        assertEquals(
            setOf(16, 17, 18),
            WeekTrackMath.weeksUntilMonthEnd(cal, anchorDate, totalWeeks = 20),
        )

        // Respects totalWeeks cap
        assertEquals(
            setOf(16, 17),
            WeekTrackMath.weeksUntilMonthEnd(cal, anchorDate, totalWeeks = 17),
        )

        // Last week of month still always includes anchorWeek
        val lastMondayOfDec = LocalDate.of(2026, 12, 28) // week 18
        assertEquals(
            setOf(18),
            WeekTrackMath.weeksUntilMonthEnd(cal, lastMondayOfDec, totalWeeks = 20),
        )
    }

    @Test
    fun weeksUntilMonthEndHandlesOutOfBoundsAnchorDate() {
        val cal = calendarStarting(LocalDate.of(2026, 8, 31), totalWeeks = 20)
        // Before semester start -> anchorWeek clamps to 1 and is always included
        val beforeStart = LocalDate.of(2026, 8, 10)
        assertEquals(
            setOf(1),
            WeekTrackMath.weeksUntilMonthEnd(cal, beforeStart, totalWeeks = 20),
        )
        assertEquals(
            emptySet<Int>(),
            WeekTrackMath.weeksUntilMonthEnd(cal, beforeStart, totalWeeks = 0),
        )
    }

    @Test
    fun coordinateMappingAndEndpointHitTestWorkAccurately() {
        val startX = 20f
        val endX = 220f
        assertEquals(1, WeekTrackMath.xToWeek(0f, startX, endX, 1, 11))
        assertEquals(6, WeekTrackMath.xToWeek(120f, startX, endX, 1, 11))
        assertEquals(11, WeekTrackMath.xToWeek(260f, startX, endX, 1, 11))

        val segments = listOf(2..2, 5..9)
        val segStartX = WeekTrackMath.weekToX(5, startX, endX, 1, 11)
        val segEndX = WeekTrackMath.weekToX(9, startX, endX, 1, 11)

        assertEquals(5..9 to true, WeekTrackMath.hitTestEndpoint(segStartX + 4f, segments, startX, endX, 1, 11, 20f))
        assertEquals(5..9 to false, WeekTrackMath.hitTestEndpoint(segEndX - 4f, segments, startX, endX, 1, 11, 20f))
        // Single-week point does not register as multi-week endpoint handle
        val pointX = WeekTrackMath.weekToX(2, startX, endX, 1, 11)
        assertNull(WeekTrackMath.hitTestEndpoint(pointX, segments, startX, endX, 1, 11, 20f))
    }
}
