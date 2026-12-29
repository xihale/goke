package app.goke.ui.screens

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.provider.CalendarContract
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.calendar.CalendarSyncPrefs
import app.goke.calendar.CalendarSyncStore
import app.goke.calendar.FakeCalendarProvider
import app.goke.calendar.SystemCalendarSync
import app.goke.data.Settings
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Nav
import app.goke.ui.components.CALENDAR_PERMISSIONS
import app.goke.ui.components.buildAppDetailsSettingsIntent
import app.goke.ui.components.findActivity
import app.goke.ui.components.isCalendarPermissionPermanentlyDenied
import app.goke.ui.rememberNav
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowToast
import java.util.UUID
import android.provider.Settings as AndroidSettings

/** 系统日历同步失败反馈、本地日历创建失败反馈与永久拒绝权限跳转设置的单测。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xxhdpi", application = SmokeTestApp::class)
class CalendarSyncFeedbackAndPermissionTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    @Test
    fun findActivityUnwrapsContextWrapperAndReturnsNullForApplicationContext() {
        assertNull(app.findActivity())
        assertSame(rule.activity, rule.activity.findActivity())
        val wrapped = ContextWrapper(ContextWrapper(rule.activity))
        assertSame(rule.activity, wrapped.findActivity())
    }

    @Test
    fun buildAppDetailsSettingsIntentTargetsCurrentPackage() {
        val intent = buildAppDetailsSettingsIntent(app)
        assertEquals(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, intent.action)
        assertEquals("package:${app.packageName}", intent.dataString)
    }

    @Test
    fun isCalendarPermissionPermanentlyDeniedHandlesAllRationaleTransitions() {
        val perms = CALENDAR_PERMISSIONS.toList()
        val bothDenied = perms.associateWith { false }

        // First denial: rationale becomes true -> can still ask again
        assertFalse(
            isCalendarPermissionPermanentlyDenied(
                permissions = perms,
                results = bothDenied,
                preRequestRationale = perms.associateWith { false },
                postRequestRationale = perms.associateWith { true },
            ),
        )

        // Second denial ("Don't ask again"): rationale transitions true -> false -> permanent denial
        assertTrue(
            isCalendarPermissionPermanentlyDenied(
                permissions = perms,
                results = bothDenied,
                preRequestRationale = perms.associateWith { true },
                postRequestRationale = perms.associateWith { false },
            ),
        )

        // Already permanently denied: rationale false -> false -> permanent denial
        assertTrue(
            isCalendarPermissionPermanentlyDenied(
                permissions = perms,
                results = bothDenied,
                preRequestRationale = perms.associateWith { false },
                postRequestRationale = perms.associateWith { false },
            ),
        )

        // Cancelled / empty result -> not treated as permanent denial
        assertFalse(
            isCalendarPermissionPermanentlyDenied(
                permissions = perms,
                results = emptyMap(),
                preRequestRationale = perms.associateWith { false },
                postRequestRationale = perms.associateWith { false },
            ),
        )
    }

    @Test
    fun syncScreenSuppressesSuccessToastOnSyncFailureAndShowsErrorBannerWithWorkingRetry() {
        ShadowToast.reset()
        Shadows.shadowOf(app).grantPermissions(
            Manifest.permission.READ_CALENDAR,
            Manifest.permission.WRITE_CALENDAR,
        )
        val provider =
            Robolectric
                .buildContentProvider(FakeCalendarProvider::class.java)
                .create(CalendarContract.AUTHORITY)
                .get()
        provider.addCalendar(id = 1L, displayName = "Goke", writable = true)
        provider.failEventQueryWith = { IllegalStateException("provider sync failure") }

        val store = CalendarSyncStore(app, "cal_ui_fail_${UUID.randomUUID()}")
        store.writePrefs(
            CalendarSyncPrefs(
                enabled = true,
                selectedCalendarIds = setOf(1L),
                primaryCalendarId = 1L,
                exportCourses = false,
            ),
        )
        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sync = SystemCalendarSync(app, app.repo, app.settings, store, testScope)
        app.setCalendarSyncForTest(sync)
        try {
            rule.setContent {
                val nav = rememberNav()
                val actions = Actions(app, app.scope, nav)
                GokeTheme(Settings()) {
                    CompositionLocalProvider(
                        LocalApp provides app,
                        LocalNav provides nav,
                        LocalActions provides actions,
                    ) {
                        CalendarSyncScreen(onBack = {})
                    }
                }
            }
            rule.waitForIdle()

            // Tap Sync now -> fails; must NOT show cal_sync_done_toast and must show error banner + Retry
            rule
                .onNodeWithText(ctx.getString(R.string.sync_now))
                .performScrollTo()
                .performSemanticsAction(SemanticsActions.OnClick)
            rule.waitUntil(5_000) { sync.state.value.lastError != null && !sync.state.value.syncing }
            rule.waitForIdle()
            ShadowLooper.idleMainLooper()

            assertNull(ShadowToast.getTextOfLatestToast())
            rule.onNodeWithText(ctx.getString(R.string.error_banner_retry)).assertIsDisplayed()

            // Tap Retry while still failing -> still must NOT show cal_sync_done_toast
            val queriesBeforeRetry = provider.eventQueryCalls.get()
            rule
                .onNodeWithText(ctx.getString(R.string.error_banner_retry))
                .performScrollTo()
                .performSemanticsAction(SemanticsActions.OnClick)
            rule.waitUntil(5_000) {
                provider.eventQueryCalls.get() > queriesBeforeRetry &&
                    sync.state.value.lastError != null &&
                    !sync.state.value.syncing
            }
            rule.waitForIdle()
            ShadowLooper.idleMainLooper()
            assertNull(ShadowToast.getTextOfLatestToast())

            // Trigger pull-to-refresh / screen refresh while still failing -> still must NOT show cal_sync_done_toast
            val queriesBeforeRefresh = provider.eventQueryCalls.get()
            rule
                .onNodeWithContentDescription(ctx.getString(R.string.refresh))
                .performSemanticsAction(SemanticsActions.OnClick)
            rule.waitUntil(5_000) {
                provider.eventQueryCalls.get() > queriesBeforeRefresh &&
                    sync.state.value.lastError != null &&
                    !sync.state.value.syncing
            }
            rule.waitForIdle()
            ShadowLooper.idleMainLooper()
            assertNull(ShadowToast.getTextOfLatestToast())

            // Clear failure and tap Retry -> succeeds and emits cal_sync_done_toast
            provider.failEventQueryWith = null
            rule
                .onNodeWithText(ctx.getString(R.string.error_banner_retry))
                .performScrollTo()
                .performSemanticsAction(SemanticsActions.OnClick)
            rule.waitUntil(5_000) { sync.state.value.lastError == null && !sync.state.value.syncing }
            rule.waitForIdle()
            ShadowLooper.idleMainLooper()

            assertEquals(ctx.getString(R.string.cal_sync_done_toast, 0), ShadowToast.getTextOfLatestToast())
        } finally {
            app.setCalendarSyncForTest(null)
            testScope.cancel()
        }
    }

    @Test
    fun syncScreenShowsLocalizedFailureToastWhenLocalCalendarCreationFails() {
        ShadowToast.reset()
        Shadows.shadowOf(app).grantPermissions(
            Manifest.permission.READ_CALENDAR,
            Manifest.permission.WRITE_CALENDAR,
        )
        val provider =
            Robolectric
                .buildContentProvider(FakeCalendarProvider::class.java)
                .create(CalendarContract.AUTHORITY)
                .get()
        provider.addCalendar(
            id = 10L,
            displayName = "Cloud",
            writable = true,
            accountName = "user@example.com",
            accountType = "com.google",
        )
        provider.allowCalendarInsert = false

        val store = CalendarSyncStore(app, "cal_ui_local_fail_${UUID.randomUUID()}")
        store.writePrefs(
            CalendarSyncPrefs(
                enabled = true,
                selectedCalendarIds = setOf(10L),
                primaryCalendarId = 10L,
                exportCourses = false,
            ),
        )
        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sync = SystemCalendarSync(app, app.repo, app.settings, store, testScope)
        app.setCalendarSyncForTest(sync)
        try {
            rule.setContent {
                val nav = rememberNav()
                val actions = Actions(app, app.scope, nav)
                GokeTheme(Settings()) {
                    CompositionLocalProvider(
                        LocalApp provides app,
                        LocalNav provides nav,
                        LocalActions provides actions,
                    ) {
                        CalendarSyncScreen(onBack = {})
                    }
                }
            }
            rule.waitForIdle()

            rule
                .onNodeWithText(ctx.getString(R.string.cal_sync_create_local))
                .performScrollTo()
                .performSemanticsAction(SemanticsActions.OnClick)
            rule.waitUntil(5_000) {
                ShadowLooper.idleMainLooper()
                ShadowToast.getTextOfLatestToast() != null
            }

            assertEquals(ctx.getString(R.string.cal_sync_local_create_failed), ShadowToast.getTextOfLatestToast())
            assertNotEquals(ctx.getString(R.string.cal_sync_local_created), ShadowToast.getTextOfLatestToast())
        } finally {
            app.setCalendarSyncForTest(null)
            testScope.cancel()
        }
    }

    @Test
    fun syncScreenGrantOpensAppDetailsSettingsOnPermanentDenial() {
        ShadowToast.reset()
        Shadows.shadowOf(app).denyPermissions(
            Manifest.permission.READ_CALENDAR,
            Manifest.permission.WRITE_CALENDAR,
        )
        val fakeRegistryOwner =
            object : ActivityResultRegistryOwner {
                override val activityResultRegistry: ActivityResultRegistry =
                    object : ActivityResultRegistry() {
                        override fun <I, O> onLaunch(
                            requestCode: Int,
                            contract: ActivityResultContract<I, O>,
                            input: I,
                            options: ActivityOptionsCompat?,
                        ) {
                            dispatchResult(
                                requestCode,
                                mapOf(
                                    Manifest.permission.READ_CALENDAR to false,
                                    Manifest.permission.WRITE_CALENDAR to false,
                                ),
                            )
                        }
                    }
            }

        rule.setContent {
            val nav = rememberNav()
            val actions = Actions(app, app.scope, nav)
            GokeTheme(Settings()) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalNav provides nav,
                    LocalActions provides actions,
                    androidx.activity.compose.LocalActivityResultRegistryOwner provides fakeRegistryOwner,
                ) {
                    CalendarSyncScreen(onBack = {})
                }
            }
        }
        rule.waitForIdle()

        rule
            .onNodeWithText(ctx.getString(R.string.cal_sync_grant))
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        ShadowLooper.idleMainLooper()

        val startedIntent = Shadows.shadowOf(rule.activity).nextStartedActivity
        assertEquals(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, startedIntent?.action)
        assertEquals("package:${app.packageName}", startedIntent?.dataString)
        assertEquals(ctx.getString(R.string.cal_sync_perm_open_settings_toast), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun reliabilityScreenCalendarPermissionRowOpensAppDetailsSettingsOnPermanentDenial() {
        ShadowToast.reset()
        Shadows.shadowOf(app).denyPermissions(
            Manifest.permission.READ_CALENDAR,
            Manifest.permission.WRITE_CALENDAR,
        )
        val fakeRegistryOwner =
            object : ActivityResultRegistryOwner {
                override val activityResultRegistry: ActivityResultRegistry =
                    object : ActivityResultRegistry() {
                        override fun <I, O> onLaunch(
                            requestCode: Int,
                            contract: ActivityResultContract<I, O>,
                            input: I,
                            options: ActivityOptionsCompat?,
                        ) {
                            dispatchResult(
                                requestCode,
                                mapOf(
                                    Manifest.permission.READ_CALENDAR to false,
                                    Manifest.permission.WRITE_CALENDAR to false,
                                ),
                            )
                        }
                    }
            }

        rule.setContent {
            val nav = rememberNav()
            val actions = Actions(app, app.scope, nav)
            GokeTheme(Settings()) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalNav provides nav,
                    LocalActions provides actions,
                    androidx.activity.compose.LocalActivityResultRegistryOwner provides fakeRegistryOwner,
                ) {
                    ReliabilityScreen(onBack = {})
                }
            }
        }
        rule.waitForIdle()

        rule
            .onNodeWithText(ctx.getString(R.string.reliability_calendar_perm))
            .performScrollTo()
        rule
            .onAllNodesWithText(ctx.getString(R.string.reliability_fix))
            .onLast()
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        ShadowLooper.idleMainLooper()

        val startedIntent = Shadows.shadowOf(rule.activity).nextStartedActivity
        assertEquals(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, startedIntent?.action)
        assertEquals("package:${app.packageName}", startedIntent?.dataString)
        assertEquals(ctx.getString(R.string.cal_sync_perm_open_settings_toast), ShadowToast.getTextOfLatestToast())
    }
}
