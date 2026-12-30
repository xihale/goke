package app.goke.ui.components

import app.goke.core.model.Semester
import app.goke.core.time.SemesterCalendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.math.abs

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

    @Test
    fun weekToXFloatAndXToWeekFloatInterpolateAndHandleDegenerateBounds() {
        val startX = 20f
        val endX = 220f
        assertEquals(20f, WeekTrackMath.weekToXFloat(1f, startX, endX, 1f, 11f), 1e-4f)
        assertEquals(70f, WeekTrackMath.weekToXFloat(3.5f, startX, endX, 1f, 11f), 1e-4f)
        assertEquals(220f, WeekTrackMath.weekToXFloat(11f, startX, endX, 1f, 11f), 1e-4f)
        // Extrapolates smoothly left of minWeek for gliding past-week ticks
        assertEquals(0f, WeekTrackMath.weekToXFloat(0f, startX, endX, 1f, 11f), 1e-4f)
        // Degenerate minWeek >= maxWeek returns midpoint
        assertEquals(120f, WeekTrackMath.weekToXFloat(5f, startX, endX, 5f, 5f), 1e-4f)

        assertEquals(1f, WeekTrackMath.xToWeekFloat(0f, startX, endX, 1, 11), 1e-4f)
        assertEquals(3.5f, WeekTrackMath.xToWeekFloat(70f, startX, endX, 1, 11), 1e-4f)
        assertEquals(11f, WeekTrackMath.xToWeekFloat(300f, startX, endX, 1, 11), 1e-4f)
        assertEquals(4f, WeekTrackMath.xToWeekFloat(100f, startX, endX, 4, 4), 1e-4f)
        assertEquals(1f, WeekTrackMath.xToWeekFloat(100f, 20f, 20f, 1, 11), 1e-4f)
    }

    @Test
    fun applyMagneticDetentClingsNearTicksIsMonotonicAndClampsBounds() {
        // Exact integer ticks and half-week midpoints are fixed points
        for (w in 1..10) {
            assertEquals(w.toFloat(), WeekTrackMath.applyMagneticDetent(w.toFloat(), 1, 10), 1e-5f)
            if (w < 10) {
                assertEquals(w + 0.5f, WeekTrackMath.applyMagneticDetent(w + 0.5f, 1, 10), 1e-5f)
            }
        }

        // Clings toward nearest integer tick in (0, 0.5) and (-0.5, 0)
        val pulledDown = WeekTrackMath.applyMagneticDetent(4.2f, 1, 10, strength = 0.28f)
        assertTrue("Expected magnetic pull toward 4, got $pulledDown", pulledDown > 4f && pulledDown < 4.2f)
        val pulledUp = WeekTrackMath.applyMagneticDetent(3.8f, 1, 10, strength = 0.28f)
        assertTrue("Expected magnetic pull toward 4, got $pulledUp", pulledUp > 3.8f && pulledUp < 4f)

        // Strictly monotonic across [1, 10]
        var prev = WeekTrackMath.applyMagneticDetent(1f, 1, 10, strength = 0.35f)
        for (step in 1..450) {
            val raw = 1f + step * 0.02f
            val cur = WeekTrackMath.applyMagneticDetent(raw, 1, 10, strength = 0.35f)
            assertTrue("Expected monotonic increase at $raw: $cur > $prev", cur > prev)
            prev = cur
        }

        // Clamps out-of-range values and handles degenerate range
        assertEquals(1f, WeekTrackMath.applyMagneticDetent(-3f, 1, 10), 1e-5f)
        assertEquals(10f, WeekTrackMath.applyMagneticDetent(15f, 1, 10), 1e-5f)
        assertEquals(5f, WeekTrackMath.applyMagneticDetent(7.3f, 5, 5), 1e-5f)
        assertEquals(4.25f, WeekTrackMath.applyMagneticDetent(4.25f, 1, 10, strength = 0f), 1e-5f)
    }

    @Test
    fun rubberBandOffsetIsZeroInsideSymmetricAndAsymptoticallyBounded() {
        val minX = 20f
        val maxX = 220f
        val limit = 10f

        assertEquals(0f, WeekTrackMath.rubberBandOffset(minX, minX, maxX, limit), 1e-5f)
        assertEquals(0f, WeekTrackMath.rubberBandOffset(120f, minX, maxX, limit), 1e-5f)
        assertEquals(0f, WeekTrackMath.rubberBandOffset(maxX, minX, maxX, limit), 1e-5f)
        assertEquals(0f, WeekTrackMath.rubberBandOffset(0f, minX, maxX, 0f), 1e-5f)

        val left15 = WeekTrackMath.rubberBandOffset(minX - 15f, minX, maxX, limit)
        val right15 = WeekTrackMath.rubberBandOffset(maxX + 15f, minX, maxX, limit)
        assertTrue(left15 < 0f && left15 > -limit)
        assertEquals(-left15, right15, 1e-5f)

        val right60 = WeekTrackMath.rubberBandOffset(maxX + 60f, minX, maxX, limit)
        assertTrue("Expected larger overshoot for larger drag", right60 > right15 && right60 < limit)

        val extreme = WeekTrackMath.rubberBandOffset(maxX + 10_000f, minX, maxX, limit)
        assertTrue("Expected bounded overshoot, got $extreme", abs(extreme) <= limit + 1e-5f)

        // Under reduced motion, edge overshoot is strictly 0f even far beyond track bounds.
        assertEquals(0f, WeekTrackMath.rubberBandOffset(minX - 50f, minX, maxX, limit, reduceMotion = true), 1e-5f)
        assertEquals(0f, WeekTrackMath.rubberBandOffset(maxX + 50f, minX, maxX, limit, reduceMotion = true), 1e-5f)
        assertEquals(0f, WeekTrackMath.rubberBandOffset(120f, minX, maxX, limit, reduceMotion = true), 1e-5f)
    }

    @Test
    fun hitTestEndpointIgnoresOffscreenHandlesAndSelectsClosestHandle() {
        val startX = 20f
        val endX = 220f
        val segments = listOf(1..6, 8..10)

        // With visible range 4..10, seg 1..6's start handle (week 1) is offscreen and ignored
        val offscreenX = WeekTrackMath.weekToX(1, startX, endX, 4, 10)
        assertNull(WeekTrackMath.hitTestEndpoint(offscreenX, segments, startX, endX, 4, 10, 25f))

        // Between 1..6 end (week 6) and 8..10 start (week 8), picks whichever is closer
        val week6X = WeekTrackMath.weekToX(6, startX, endX, 4, 10)
        val week8X = WeekTrackMath.weekToX(8, startX, endX, 4, 10)
        assertEquals(
            1..6 to false,
            WeekTrackMath.hitTestEndpoint(week6X + 5f, segments, startX, endX, 4, 10, 40f),
        )
        assertEquals(
            8..10 to true,
            WeekTrackMath.hitTestEndpoint(week8X - 5f, segments, startX, endX, 4, 10, 40f),
        )
    }
}
