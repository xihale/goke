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

    @Test
    fun timetableStyleAndLanWebReflectTopLevelMeSections() {
        val styleSpec = SETTINGS_SEARCH_SPECS.firstOrNull { it.id == "timetable_card_style" }
        assertNotNull(styleSpec)
        assertEquals(Route.TimetableStyle, styleSpec!!.route)
        assertEquals(R.string.me_section_settings, styleSpec.sectionRes)
        assertEquals(true, styleSpec.isTopLevel)

        val lanWebSpec = SETTINGS_SEARCH_SPECS.firstOrNull { it.id == "lan_web" }
        assertNotNull(lanWebSpec)
        assertEquals(Route.LanWeb, lanWebSpec!!.route)
        assertEquals(R.string.me_section_data_connect, lanWebSpec.sectionRes)
        assertEquals(true, lanWebSpec.isTopLevel)
    }
}
