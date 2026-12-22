package app.goke.ui.screens

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.goke.SmokeTestApp
import app.goke.ui.Route
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class SettingsSearchConsolidationTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `transcript, mcp, lan web, timetable style, and developer tools resolve to expected routes`() {
        val catalog = buildSettingsSearchCatalog(ctx)

        val transcriptMatches = searchSettings("成绩单直查", catalog)
        assertTrue(transcriptMatches.any { it.item.route == Route.Grades })

        val transcriptEnMatches = searchSettings("transcript", catalog)
        assertTrue(transcriptEnMatches.any { it.item.route == Route.Grades })

        val mcpMatches = searchSettings("mcp", catalog)
        assertTrue(mcpMatches.any { it.item.route == Route.Mcp })

        val lanWebMatches = searchSettings("lan", catalog)
        assertTrue(lanWebMatches.any { it.item.route == Route.LanWeb })

        val timetableStyleMatches = searchSettings("课表样式", catalog)
        assertTrue(timetableStyleMatches.any { it.item.route == Route.TimetableStyle })

        val devToolsMatches = searchSettings("开发者工具", catalog)
        assertTrue(devToolsMatches.any { it.item.route == Route.DeveloperTools })
    }
}
