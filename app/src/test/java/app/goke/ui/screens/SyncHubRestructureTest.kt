package app.goke.ui.screens

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.model.Event
import app.goke.core.model.Snapshot
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Nav
import app.goke.ui.Route
import app.goke.ui.components.EventDetailSheet
import app.goke.ui.rememberNav
import app.goke.ui.theme.GokeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class SyncHubRestructureTest {
    @get:Rule val rule = createComposeRule()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    private fun mountScreen(
        app: GokeApp,
        onNavReady: (Nav) -> Unit = {},
        content: @androidx.compose.runtime.Composable () -> Unit,
    ) {
        val lightSettings =
            Settings(
                themeSource = ThemeSource.CUSTOM,
                seedColor = 0xFF2B6CB0.toInt(),
                darkMode = DarkMode.LIGHT,
            )
        rule.setContent {
            val nav = rememberNav()
            onNavReady(nav)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                ) {
                    content()
                }
            }
        }
    }

    @Test
    fun settingsSearchIndexesSubscriptionKeywordsAndRenamedTitle() {
        assertEquals("同步与日历", ctx.getString(R.string.cal_sync_title))

        val catalog = buildSettingsSearchCatalog(ctx)
        for (query in listOf("订阅", "ICS", "webcal", "URL", "校历", "同步与日历")) {
            val matches = searchSettings(query, catalog)
            assertTrue(
                "Expected query '$query' to match Route.CalendarSync",
                matches.any { it.item.route == Route.CalendarSync },
            )
        }
    }

    @Test
    fun calendarSyncStatusSummaryIncludesActiveIcsSubscriptions() {
        var subOnly = ""
        var combined = ""
        var offState = ""
        rule.setContent {
            subOnly = formatCalendarSyncStatus(webDavActive = false, activeSubCount = 2, calEnabled = false, calCount = 0)
            combined = formatCalendarSyncStatus(webDavActive = true, activeSubCount = 2, calEnabled = true, calCount = 1)
            offState = formatCalendarSyncStatus(webDavActive = false, activeSubCount = 0, calEnabled = false, calCount = 0)
        }
        rule.waitForIdle()

        assertEquals("订阅 2 个", subOnly)
        assertEquals("WebDAV · 订阅 2 · 日历 1", combined)
        assertEquals("未开启", offState)
    }

    @Test
    fun calendarSyncScreenCollapsesWebDavByDefaultAndExpandsOnTap() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        mountScreen(app) {
            CalendarSyncScreen(onBack = {})
        }
        rule.waitForIdle()

        // All three modules are visible above the fold while WebDAV credential inputs stay collapsed.
        rule.onNodeWithText(ctx.getString(R.string.cal_sync_title)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.webdav_section)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.cal_sub_section)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.cal_sync_section)).assertIsDisplayed()
        rule.onAllNodesWithText(ctx.getString(R.string.webdav_server_url)).assertCountEquals(0)

        // Tapping the WebDAV summary card expands full credential inputs.
        rule.onNodeWithContentDescription(ctx.getString(R.string.webdav_expand_desc)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.webdav_server_url)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.webdav_username)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.webdav_passphrase)).assertIsDisplayed()
    }

    @Test
    fun dataScreenProvidesCloudSyncCrossLinkToCalendarSync() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        var capturedNav: Nav? = null
        mountScreen(app, onNavReady = { capturedNav = it }) {
            DataScreen(onBack = {})
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.data_section_cloud_sync)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.cal_sync_title)).assertIsDisplayed().performClick()
        rule.waitForIdle()

        assertEquals(Route.CalendarSync, capturedNav?.stack?.lastOrNull()?.route)
    }

    @Test
    fun calendarScreenHeaderButtonOpensCalendarSync() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        var capturedNav: Nav? = null
        mountScreen(app, onNavReady = { capturedNav = it }) {
            CalendarScreen()
        }
        rule.waitForIdle()

        rule.onNodeWithContentDescription(ctx.getString(R.string.cal_sub_manage_action)).assertIsDisplayed().performClick()
        rule.waitForIdle()

        assertEquals(Route.CalendarSync, capturedNav?.stack?.lastOrNull()?.route)
    }

    @Test
    fun readOnlyEventDetailSheetOffersManageSubscriptionsAction() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        var managed = false
        val subEvent =
            Event(
                id = "sub-ev-1",
                title = "校历：期中考试周",
                start = LocalDateTime.of(2026, 11, 2, 9, 0),
                end = LocalDateTime.of(2026, 11, 2, 10, 0),
                allDay = false,
            )
        mountScreen(app) {
            EventDetailSheet(
                event = subEvent,
                snap = Snapshot(),
                onDismiss = {},
                readOnly = true,
                subscriptionTitle = "校历订阅",
                onManageSubscriptions = { managed = true },
            )
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.cal_sub_manage_action)).assertIsDisplayed().performClick()
        rule.waitForIdle()

        assertTrue(managed)
    }
}
