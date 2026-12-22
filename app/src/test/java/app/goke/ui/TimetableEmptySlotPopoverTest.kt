package app.goke.ui

import app.goke.core.model.PeriodTime
import app.goke.core.model.Semester
import app.goke.core.time.SemesterCalendar
import app.goke.ui.screens.SelectedEmptySlot
import app.goke.ui.screens.emptySlotCourseRoute
import app.goke.ui.screens.emptySlotTodoRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class TimetableEmptySlotPopoverTest {
    private val periods =
        listOf(
            PeriodTime(1, LocalTime.of(8, 30), LocalTime.of(9, 15)),
            PeriodTime(2, LocalTime.of(9, 20), LocalTime.of(10, 5)),
            PeriodTime(3, LocalTime.of(10, 25), LocalTime.of(11, 10)),
        )

    private val semester =
        Semester(
            id = "sem-1",
            name = "2026 秋季",
            week1Monday = LocalDate.of(2026, 9, 7),
            totalWeeks = 18,
            periods = periods,
        )

    private val cal = SemesterCalendar(semester)

    @Test
    fun emptySlotCourseRoutePopulatesDowPeriodAndWeek() {
        val slot = SelectedEmptySlot(week = 3, dow = 4, period = 2)
        val route = emptySlotCourseRoute(slot)
        assertNull(route.id)
        assertEquals(4, route.initialDow)
        assertEquals(2, route.initialPeriod)
        assertEquals(3, route.initialWeek)
    }

    @Test
    fun emptySlotTodoRoutePopulatesDateStartAndEnd() {
        val slot = SelectedEmptySlot(week = 2, dow = 3, period = 2)
        val route = emptySlotTodoRoute(slot, cal, periods)
        val expectedDate = LocalDate.of(2026, 9, 16)
        assertEquals(expectedDate.toString(), route?.date)
        assertEquals(expectedDate.atTime(9, 20).toString(), route?.start)
        assertEquals(expectedDate.atTime(10, 5).toString(), route?.end)
        assertNull(route?.id)
    }

    @Test
    fun emptySlotTodoRouteReturnsNullForUnknownPeriod() {
        val slot = SelectedEmptySlot(week = 1, dow = 1, period = 99)
        assertNull(emptySlotTodoRoute(slot, cal, periods))
    }
}
