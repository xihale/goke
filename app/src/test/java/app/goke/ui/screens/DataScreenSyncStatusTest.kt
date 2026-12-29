package app.goke.ui.screens

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.SmokeTestApp
import app.goke.calendar.CalendarSubscriptionManager
import app.goke.calendar.CalendarSubscriptionStore
import app.goke.calendar.CalendarSubscriptionStorePayload
import app.goke.calendar.CalendarSyncPrefs
import app.goke.calendar.CalendarSyncStore
import app.goke.calendar.SystemCalendarSync
import app.goke.core.subscription.CalendarSubscription
import app.goke.core.sync.WebDavClient
import app.goke.core.sync.WebDavHttpRequest
import app.goke.core.sync.WebDavHttpResponse
import app.goke.core.sync.WebDavTransport
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.data.WebDavCredentialVault
import app.goke.sync.WebDavSyncManager
import app.goke.sync.WebDavSyncStore
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.rememberNav
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class DataScreenSyncStatusTest {
    @get:Rule val rule = createComposeRule()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    private fun withSyncStates(
        webDavActive: Boolean = false,
        activeSubCount: Int = 0,
        calEnabled: Boolean = false,
        calIds: Set<Long> = emptySet(),
        block: () -> Unit,
    ) {
        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val calStore =
            CalendarSyncStore(app, "data_sync_cal_${UUID.randomUUID()}").apply {
                writePrefs(CalendarSyncPrefs(enabled = calEnabled, selectedCalendarIds = calIds))
            }
        val calManager = SystemCalendarSync(app, app.repo, app.settings, calStore, testScope)

        val subFile = File(ctx.cacheDir, "data_sync_subs_${UUID.randomUUID()}.json")
        val subStore =
            CalendarSubscriptionStore(subFile).apply {
                val subs =
                    (1..activeSubCount).map { idx ->
                        CalendarSubscription(
                            id = "sub-$idx",
                            title = "校历 $idx",
                            url = "https://example.com/cal-$idx.ics",
                            enabled = true,
                        )
                    }
                save(CalendarSubscriptionStorePayload(subscriptions = subs))
            }
        val subManager = CalendarSubscriptionManager(app, subStore, testScope)
        runBlocking { subManager.ensureLoaded() }

        val webDavStore = WebDavSyncStore(app).apply { clear() }
        val vault =
            object : WebDavCredentialVault {
                var pwd: String? = null
                var pass: String? = null

                override fun webDavPassword(): String? = pwd

                override fun setWebDavPassword(plain: String) {
                    pwd = plain.takeIf { it.isNotEmpty() }
                }

                override fun webDavPassphrase(): String? = pass

                override fun setWebDavPassphrase(plain: String) {
                    pass = plain.takeIf { it.isNotEmpty() }
                }

                override fun clearWebDavCredentials() {
                    pwd = null
                    pass = null
                }
            }
        val webDavManager =
            WebDavSyncManager(
                context = app,
                repo = app.repo,
                store = webDavStore,
                vault = vault,
                scope = testScope,
                client =
                    WebDavClient(
                        transport =
                            object : WebDavTransport {
                                override fun execute(request: WebDavHttpRequest) = WebDavHttpResponse(200)
                            },
                        clock = { 10_000L },
                    ),
                clock = { 10_000L },
            )
        if (webDavActive) {
            webDavManager.saveConfig(
                serverUrl = "https://dav.example.com",
                username = "alice",
                password = "secret-pass",
                remotePath = "/goke-sync",
                passphrase = "",
                allowInsecureHttp = false,
                enabled = true,
            )
        }

        try {
            app.setCalendarSyncForTest(calManager)
            app.setCalendarSubscriptionsForTest(subManager)
            app.setWebDavSyncForTest(webDavManager)
            block()
        } finally {
            app.setCalendarSyncForTest(null)
            app.setCalendarSubscriptionsForTest(null)
            app.setWebDavSyncForTest(null)
            webDavStore.clear()
            subFile.delete()
            testScope.cancel()
        }
    }

    private fun assertDataScreenMatchesSharedSummary(expected: String) {
        val lightSettings =
            Settings(
                themeSource = ThemeSource.CUSTOM,
                seedColor = 0xFF2B6CB0.toInt(),
                darkMode = DarkMode.LIGHT,
            )
        var summary = ""
        rule.setContent {
            val nav = rememberNav()
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                ) {
                    summary = calendarSyncStatusSummary()
                    DataScreen(onBack = {})
                }
            }
        }
        rule.waitForIdle()

        assertEquals(expected, summary)
        rule.onNodeWithText(expected).assertIsDisplayed()
    }

    @Test
    fun dataScreenShowsSubscriptionStatusWhenWebDavIsOff() {
        withSyncStates(webDavActive = false, activeSubCount = 2, calEnabled = false) {
            assertDataScreenMatchesSharedSummary("订阅 2 个")
        }
    }

    @Test
    fun dataScreenShowsSystemCalendarStatusWhenWebDavIsOff() {
        withSyncStates(webDavActive = false, activeSubCount = 0, calEnabled = true, calIds = setOf(1L, 2L)) {
            assertDataScreenMatchesSharedSummary("已开启 · 2 个账本")
        }
    }

    @Test
    fun dataScreenShowsCombinedStatusForAllActiveSyncChannels() {
        withSyncStates(webDavActive = true, activeSubCount = 1, calEnabled = true, calIds = setOf(1L, 2L)) {
            assertDataScreenMatchesSharedSummary("WebDAV · 订阅 1 · 日历 2")
        }
    }
}
