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
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.model.Event
import app.goke.core.model.Snapshot
import app.goke.core.sync.WebDavClient
import app.goke.core.sync.WebDavHttpRequest
import app.goke.core.sync.WebDavHttpResponse
import app.goke.core.sync.WebDavTransport
import app.goke.data.DarkMode
import app.goke.data.MintDb
import app.goke.data.Repository
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.data.WebDavCredentialVault
import app.goke.sync.RemoteBackupsState
import app.goke.sync.WebDavSyncManager
import app.goke.sync.WebDavSyncStore
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Nav
import app.goke.ui.Route
import app.goke.ui.components.EventDetailSheet
import app.goke.ui.rememberNav
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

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

    private fun withTestWebDavManager(
        transport: WebDavTransport,
        block: (GokeApp, WebDavSyncManager) -> Unit,
    ) {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val original = app.webDavSync
        val db = MintDb(app, name = "sync-hub-webdav-${UUID.randomUUID()}.db")
        val repo = Repository(db = db, clock = { 10_000L })
        val store = WebDavSyncStore(app)
        store.clear()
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
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val manager =
            WebDavSyncManager(
                context = app,
                repo = repo,
                store = store,
                vault = vault,
                scope = scope,
                client = WebDavClient(transport = transport, clock = { 10_000L }),
                clock = { 10_000L },
            )
        manager.saveConfig("https://dav.example.com", "student", "secret", "/goke-sync", "", false, true)
        app.setWebDavSyncForTest(manager)
        try {
            block(app, manager)
        } finally {
            app.setWebDavSyncForTest(original)
            store.clear()
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun webDavBackupsAutoLoadsOnExpandShowsLoadingThenVerifiedEmptyState() {
        val propfindCount = AtomicInteger(0)
        val propfindStarted = CountDownLatch(1)
        val allowFinish = CountDownLatch(1)
        val transport =
            object : WebDavTransport {
                override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                    if (request.method == "PROPFIND" && request.url.contains("/backups/")) {
                        propfindCount.incrementAndGet()
                        propfindStarted.countDown()
                        allowFinish.await(5, TimeUnit.SECONDS)
                        return WebDavHttpResponse(404)
                    }
                    return WebDavHttpResponse(200)
                }
            }

        try {
            withTestWebDavManager(transport) { app, manager ->
                mountScreen(app) {
                    CalendarSyncScreen(onBack = {})
                }
                rule.waitForIdle()
                assertEquals(0, propfindCount.get())

                rule.onNodeWithContentDescription(ctx.getString(R.string.webdav_expand_desc)).performClick()
                rule.waitUntil(5_000) {
                    propfindStarted.count == 0L && manager.state.value.backupsState is RemoteBackupsState.Loading
                }
                rule.waitForIdle()

                rule.onNodeWithText(ctx.getString(R.string.webdav_backups_loading)).performScrollTo().assertIsDisplayed()
                rule.onAllNodesWithText(ctx.getString(R.string.webdav_backups_empty)).assertCountEquals(0)

                allowFinish.countDown()
                rule.waitUntil(5_000) { manager.state.value.backupsState == RemoteBackupsState.Loaded(emptyList()) }
                rule.waitForIdle()

                rule.onNodeWithText(ctx.getString(R.string.webdav_backups_empty)).performScrollTo().assertIsDisplayed()
                assertEquals(1, propfindCount.get())

                // Collapsing and re-expanding does not trigger a duplicate auto-load once loaded
                rule.onNodeWithContentDescription(ctx.getString(R.string.webdav_collapse_desc)).performScrollTo().performClick()
                rule.waitForIdle()
                rule.onNodeWithContentDescription(ctx.getString(R.string.webdav_expand_desc)).performScrollTo().performClick()
                rule.waitForIdle()
                assertEquals(1, propfindCount.get())
            }
        } finally {
            allowFinish.countDown()
        }
    }

    @Test
    fun webDavBackupsListErrorShowsInCardBannerAndRetriesRefreshWithoutSyncNow() {
        val propfindCount = AtomicInteger(0)
        val snapshotGetCount = AtomicInteger(0)
        val backupName = "backup-20260105-090000.json"
        val transport =
            object : WebDavTransport {
                override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                    if (request.method == "PROPFIND" && request.url.contains("/backups/")) {
                        return if (propfindCount.incrementAndGet() == 1) {
                            WebDavHttpResponse(503)
                        } else {
                            WebDavHttpResponse(
                                207,
                                body =
                                    """
                                    <d:multistatus xmlns:d="DAV:">
                                      <d:response><d:href>/goke-sync/backups/$backupName</d:href></d:response>
                                    </d:multistatus>
                                    """.trimIndent().toByteArray(),
                            )
                        }
                    }
                    if (request.method == "GET" && request.url.contains("snapshot")) {
                        snapshotGetCount.incrementAndGet()
                    }
                    return WebDavHttpResponse(200)
                }
            }

        withTestWebDavManager(transport) { app, manager ->
            mountScreen(app) {
                CalendarSyncScreen(onBack = {})
            }
            rule.waitForIdle()

            rule.onNodeWithContentDescription(ctx.getString(R.string.webdav_expand_desc)).performClick()
            rule.waitUntil(5_000) { manager.state.value.backupsState is RemoteBackupsState.Error }
            rule.waitForIdle()

            val expectedBanner =
                ctx.getString(
                    R.string.webdav_backups_load_error_prefix,
                    ctx.getString(R.string.webdav_error_server, 503),
                )
            assertNull(manager.state.value.lastError)
            rule.onAllNodesWithText(ctx.getString(R.string.webdav_backups_empty)).assertCountEquals(0)
            rule.onNodeWithText(expectedBanner).performScrollTo().assertIsDisplayed()

            rule.onNodeWithText(ctx.getString(R.string.error_banner_retry)).performScrollTo().performClick()
            rule.waitUntil(5_000) { manager.state.value.backupsState is RemoteBackupsState.Loaded }
            rule.waitForIdle()

            rule.onNodeWithText(backupName).performScrollTo().assertIsDisplayed()
            assertEquals(2, propfindCount.get())
            assertEquals(0, snapshotGetCount.get())
            assertNull(manager.state.value.lastError)
        }
    }

    @Test
    fun webDavBackupRestoreFailureShowsInCardBannerAndRetryReopensConfirmDialog() {
        val backupName = "backup-20260106-180000.json"
        val backupGetCount = AtomicInteger(0)
        val snapshotGetCount = AtomicInteger(0)
        val transport =
            object : WebDavTransport {
                override fun execute(request: WebDavHttpRequest): WebDavHttpResponse =
                    when {
                        request.method == "PROPFIND" && request.url.contains("/backups/") -> {
                            WebDavHttpResponse(
                                207,
                                body =
                                    """
                                    <d:multistatus xmlns:d="DAV:">
                                      <d:response><d:href>/goke-sync/backups/$backupName</d:href></d:response>
                                    </d:multistatus>
                                    """.trimIndent().toByteArray(),
                            )
                        }

                        request.method == "GET" && request.url.endsWith("/backups/$backupName") -> {
                            backupGetCount.incrementAndGet()
                            WebDavHttpResponse(503)
                        }

                        request.method == "GET" && request.url.contains("snapshot") -> {
                            snapshotGetCount.incrementAndGet()
                            WebDavHttpResponse(404)
                        }

                        else -> {
                            WebDavHttpResponse(200)
                        }
                    }
            }

        withTestWebDavManager(transport) { app, manager ->
            mountScreen(app) {
                CalendarSyncScreen(onBack = {})
            }
            rule.waitForIdle()

            rule.onNodeWithContentDescription(ctx.getString(R.string.webdav_expand_desc)).performClick()
            rule.waitUntil(5_000) { manager.state.value.backupsState is RemoteBackupsState.Loaded }
            rule.waitForIdle()

            rule.onNodeWithText(backupName).performScrollTo().assertIsDisplayed()
            rule.onNodeWithText(ctx.getString(R.string.webdav_backup_restore)).performScrollTo().performClick()
            rule.waitForIdle()
            rule.onNodeWithText(ctx.getString(R.string.webdav_backup_restore_confirm)).performClick()
            rule.waitUntil(5_000) { manager.state.value.lastBackupRestoreError != null }
            rule.waitForIdle()

            val expectedBanner =
                ctx.getString(
                    R.string.webdav_backup_restore_error_prefix,
                    backupName,
                    ctx.getString(R.string.webdav_error_server, 503),
                )
            assertNull(manager.state.value.lastError)
            rule.onNodeWithText(expectedBanner).performScrollTo().assertIsDisplayed()
            rule.onNodeWithText(backupName).performScrollTo().assertIsDisplayed()
            assertEquals(1, backupGetCount.get())

            // Tapping Retry re-opens restore ConfirmDialog rather than calling syncNow() or immediately overwriting
            rule.onNodeWithText(ctx.getString(R.string.error_banner_retry)).performScrollTo().performClick()
            rule.waitForIdle()

            val expectedTimestamp =
                Instant
                    .ofEpochMilli(requireNotNull(WebDavClient.parseBackupTimestampMillis(backupName)))
                    .atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
            rule.onNodeWithText(ctx.getString(R.string.webdav_backup_restore_title)).assertIsDisplayed()
            rule
                .onNodeWithText(ctx.getString(R.string.webdav_backup_restore_body_with_time, backupName, expectedTimestamp))
                .assertIsDisplayed()
            assertEquals(1, backupGetCount.get())
            assertEquals(0, snapshotGetCount.get())
        }
    }
}
