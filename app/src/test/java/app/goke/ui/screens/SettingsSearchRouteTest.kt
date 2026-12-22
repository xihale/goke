package app.goke.ui.screens

import app.goke.R
import app.goke.ui.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class SettingsSearchRouteTest {
    @Test
    fun showTeacherRoutesToTimetableStyle() {
        val spec = SETTINGS_SEARCH_SPECS.firstOrNull { it.id == "show_teacher" }
        assertNotNull(spec)
        assertEquals(Route.TimetableStyle, spec!!.route)
        assertEquals(R.string.timetable_card_style, spec.sectionRes)
    }

    @Test
    fun weekStartsMondayRemainsRoutedToPreferences() {
        val spec = SETTINGS_SEARCH_SPECS.firstOrNull { it.id == "week_starts_monday" }
        assertNotNull(spec)
        assertEquals(Route.Preferences, spec!!.route)
    }
}
