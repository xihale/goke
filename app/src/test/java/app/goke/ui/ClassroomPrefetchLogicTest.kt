package app.goke.ui

import app.goke.ui.screens.ClassroomGridHelper
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClassroomPrefetchLogicTest {
    @Test
    fun prefetchAllowedOnlyWhenAllPreconditionsHold() {
        assertTrue(
            ClassroomGridHelper.shouldPrefetchNextWeekOccupancy(
                loggedIn = true,
                hasActiveBuilding = true,
                hasSelectedRoom = true,
                selectedWeek = 5,
                maxWeeks = 20,
                roomLoading = false,
                hasRoomError = false,
                hasCurrentWeekOccupancy = true,
                hasNextWeekOccupancy = false,
            ),
        )
    }

    @Test
    fun prefetchBlockedWhenNotLoggedIn() {
        assertFalse(
            ClassroomGridHelper.shouldPrefetchNextWeekOccupancy(
                loggedIn = false,
                hasActiveBuilding = true,
                hasSelectedRoom = true,
                selectedWeek = 5,
                maxWeeks = 20,
                roomLoading = false,
                hasRoomError = false,
                hasCurrentWeekOccupancy = true,
                hasNextWeekOccupancy = false,
            ),
        )
    }

    @Test
    fun prefetchBlockedWithoutActiveBuilding() {
        assertFalse(
            ClassroomGridHelper.shouldPrefetchNextWeekOccupancy(
                loggedIn = true,
                hasActiveBuilding = false,
                hasSelectedRoom = true,
                selectedWeek = 5,
                maxWeeks = 20,
                roomLoading = false,
                hasRoomError = false,
                hasCurrentWeekOccupancy = true,
                hasNextWeekOccupancy = false,
            ),
        )
    }

    @Test
    fun prefetchBlockedInFinderViewWithoutSelectedRoom() {
        assertFalse(
            ClassroomGridHelper.shouldPrefetchNextWeekOccupancy(
                loggedIn = true,
                hasActiveBuilding = true,
                hasSelectedRoom = false,
                selectedWeek = 5,
                maxWeeks = 20,
                roomLoading = false,
                hasRoomError = false,
                hasCurrentWeekOccupancy = true,
                hasNextWeekOccupancy = false,
            ),
        )
    }

    @Test
    fun prefetchBlockedAtOrBeyondMaxWeeks() {
        assertFalse(
            ClassroomGridHelper.shouldPrefetchNextWeekOccupancy(
                loggedIn = true,
                hasActiveBuilding = true,
                hasSelectedRoom = true,
                selectedWeek = 20,
                maxWeeks = 20,
                roomLoading = false,
                hasRoomError = false,
                hasCurrentWeekOccupancy = true,
                hasNextWeekOccupancy = false,
            ),
        )
        assertFalse(
            ClassroomGridHelper.shouldPrefetchNextWeekOccupancy(
                loggedIn = true,
                hasActiveBuilding = true,
                hasSelectedRoom = true,
                selectedWeek = 21,
                maxWeeks = 20,
                roomLoading = false,
                hasRoomError = false,
                hasCurrentWeekOccupancy = true,
                hasNextWeekOccupancy = false,
            ),
        )
    }

    @Test
    fun prefetchBlockedWhileRoomLoading() {
        assertFalse(
            ClassroomGridHelper.shouldPrefetchNextWeekOccupancy(
                loggedIn = true,
                hasActiveBuilding = true,
                hasSelectedRoom = true,
                selectedWeek = 5,
                maxWeeks = 20,
                roomLoading = true,
                hasRoomError = false,
                hasCurrentWeekOccupancy = true,
                hasNextWeekOccupancy = false,
            ),
        )
    }

    @Test
    fun prefetchBlockedWhenRoomErrorPresent() {
        assertFalse(
            ClassroomGridHelper.shouldPrefetchNextWeekOccupancy(
                loggedIn = true,
                hasActiveBuilding = true,
                hasSelectedRoom = true,
                selectedWeek = 5,
                maxWeeks = 20,
                roomLoading = false,
                hasRoomError = true,
                hasCurrentWeekOccupancy = true,
                hasNextWeekOccupancy = false,
            ),
        )
    }

    @Test
    fun prefetchBlockedUntilCurrentWeekOccupancyIsCached() {
        assertFalse(
            ClassroomGridHelper.shouldPrefetchNextWeekOccupancy(
                loggedIn = true,
                hasActiveBuilding = true,
                hasSelectedRoom = true,
                selectedWeek = 5,
                maxWeeks = 20,
                roomLoading = false,
                hasRoomError = false,
                hasCurrentWeekOccupancy = false,
                hasNextWeekOccupancy = false,
            ),
        )
    }

    @Test
    fun prefetchBlockedWhenNextWeekOccupancyAlreadyCached() {
        assertFalse(
            ClassroomGridHelper.shouldPrefetchNextWeekOccupancy(
                loggedIn = true,
                hasActiveBuilding = true,
                hasSelectedRoom = true,
                selectedWeek = 5,
                maxWeeks = 20,
                roomLoading = false,
                hasRoomError = false,
                hasCurrentWeekOccupancy = true,
                hasNextWeekOccupancy = true,
            ),
        )
    }

    @Test
    fun prefetchDelayWithinExpectedDwellRange() {
        assertTrue(ClassroomGridHelper.NEXT_WEEK_PREFETCH_DELAY_MS in 400L..500L)
    }
}
