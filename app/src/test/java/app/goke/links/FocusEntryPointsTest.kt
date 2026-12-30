package app.goke.links

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.test.core.app.ApplicationProvider
import app.goke.DeepLinks
import app.goke.MainActivity
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.focus.FocusPhase
import app.goke.core.model.FocusMode
import app.goke.focus.FocusTimerManager
import app.goke.focus.FocusTimerStore
import app.goke.focus.PersistedFocusTimer
import app.goke.widget.FocusWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowTileService

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [35],
    application = SmokeTestApp::class,
    shadows = [FocusEntryPointsTest.CapturingTileServiceShadow::class],
)
class FocusEntryPointsTest {
    private val app: SmokeTestApp get() = ApplicationProvider.getApplicationContext()

    @Implements(TileService::class)
    class CapturingTileServiceShadow : ShadowTileService() {
        companion object {
            var lastPendingIntent: PendingIntent? = null
            val requestedComponents = mutableListOf<ComponentName>()

            fun reset() {
                lastPendingIntent = null
                requestedComponents.clear()
            }

            @JvmStatic
            @Implementation
            fun requestListeningState(
                context: Context,
                component: ComponentName,
            ) {
                requestedComponents += component
            }
        }

        @Implementation
        fun startActivityAndCollapse(pendingIntent: PendingIntent) {
            lastPendingIntent = pendingIntent
        }
    }

    @Before
    fun setUp() {
        CapturingTileServiceShadow.reset()
        FocusTileService.clock = System::currentTimeMillis
        FocusTimerStore(app).clear()
    }

    @After
    fun tearDown() {
        FocusTileService.clock = System::currentTimeMillis
        FocusTimerStore(app).clear()
        CapturingTileServiceShadow.reset()
    }

    @Test
    fun publishShortcutsIncludesAddTaskTodayAndFocus() {
        DeepLinks.publishShortcuts(app)

        val shortcuts = ShortcutManagerCompat.getDynamicShortcuts(app)
        assertEquals(listOf("add_task", "today", "focus"), shortcuts.map { it.id })

        val focusShortcut = shortcuts.first { it.id == "focus" }
        assertEquals(app.getString(R.string.shortcut_focus), focusShortcut.shortLabel)
        assertEquals(Intent.ACTION_VIEW, focusShortcut.intent.action)
        assertEquals(DeepLinks.focusTimerUri(), focusShortcut.intent.data)
        assertEquals(MainActivity::class.java.name, focusShortcut.intent.component?.className)
    }

    @Test
    fun focusTileServiceOnStartListeningReflectsIdleWorkBreakPausedAndExpiredStates() {
        val nowMs = 1_700_000_000_000L
        FocusTileService.clock = { nowMs }
        val store = FocusTimerStore(app)
        val tileService = Robolectric.buildService(FocusTileService::class.java).create().get()

        // Idle
        tileService.onStartListening()
        assertEquals(Tile.STATE_INACTIVE, tileService.qsTile.state)
        assertNull(tileService.qsTile.subtitle)

        // Active work
        store.save(
            PersistedFocusTimer(
                taskId = "task-1",
                mode = FocusMode.POMODORO,
                phase = FocusPhase.WORK,
                workMinutes = 25,
                breakMinutes = 5,
                startedAtMs = nowMs - 60_000L,
            ),
        )
        tileService.onStartListening()
        assertEquals(Tile.STATE_ACTIVE, tileService.qsTile.state)
        assertEquals(app.getString(R.string.focus_phase_work), tileService.qsTile.subtitle)

        // Active break
        store.save(
            PersistedFocusTimer(
                taskId = "task-1",
                mode = FocusMode.POMODORO,
                phase = FocusPhase.BREAK,
                workMinutes = 25,
                breakMinutes = 5,
                startedAtMs = nowMs - 60_000L,
            ),
        )
        tileService.onStartListening()
        assertEquals(Tile.STATE_ACTIVE, tileService.qsTile.state)
        assertEquals(app.getString(R.string.focus_phase_break), tileService.qsTile.subtitle)

        // Active long break
        store.save(
            PersistedFocusTimer(
                taskId = "task-1",
                mode = FocusMode.POMODORO,
                phase = FocusPhase.LONG_BREAK,
                workMinutes = 25,
                breakMinutes = 5,
                longBreakMinutes = 15,
                startedAtMs = nowMs - 60_000L,
            ),
        )
        tileService.onStartListening()
        assertEquals(Tile.STATE_ACTIVE, tileService.qsTile.state)
        assertEquals(app.getString(R.string.focus_phase_long_break), tileService.qsTile.subtitle)

        // Paused
        store.save(
            PersistedFocusTimer(
                taskId = "task-1",
                mode = FocusMode.POMODORO,
                phase = FocusPhase.WORK,
                workMinutes = 25,
                breakMinutes = 5,
                startedAtMs = nowMs - 120_000L,
                pausedAtMs = nowMs - 30_000L,
            ),
        )
        tileService.onStartListening()
        assertEquals(Tile.STATE_ACTIVE, tileService.qsTile.state)
        assertEquals(app.getString(R.string.focus_tile_paused), tileService.qsTile.subtitle)

        // Expired Pomodoro after process death
        store.save(
            PersistedFocusTimer(
                taskId = "task-1",
                mode = FocusMode.POMODORO,
                phase = FocusPhase.WORK,
                workMinutes = 25,
                breakMinutes = 5,
                startedAtMs = nowMs - 30 * 60_000L,
            ),
        )
        tileService.onStartListening()
        assertEquals(Tile.STATE_INACTIVE, tileService.qsTile.state)
        assertNull(tileService.qsTile.subtitle)
    }

    @Test
    fun focusTileServiceOnClickLaunchesFocusDeepLinkForIdleAndActiveTask() {
        val nowMs = 1_700_000_000_000L
        FocusTileService.clock = { nowMs }
        val store = FocusTimerStore(app)
        val tileService = Robolectric.buildService(FocusTileService::class.java).create().get()

        // Idle click -> focusTimerUri(null)
        tileService.onClick()
        val idlePi = CapturingTileServiceShadow.lastPendingIntent
        assertNotNull(idlePi)
        val shadowIdlePi = shadowOf(idlePi!!)
        assertTrue((shadowIdlePi.flags and PendingIntent.FLAG_IMMUTABLE) != 0)
        assertTrue((shadowIdlePi.flags and PendingIntent.FLAG_UPDATE_CURRENT) != 0)
        assertEquals(Intent.ACTION_VIEW, shadowIdlePi.savedIntent.action)
        assertEquals(DeepLinks.focusTimerUri(), shadowIdlePi.savedIntent.data)
        assertEquals(MainActivity::class.java.name, shadowIdlePi.savedIntent.component?.className)
        assertTrue((shadowIdlePi.savedIntent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)

        // Active click -> focusTimerUri(activeTaskId)
        CapturingTileServiceShadow.reset()
        store.save(
            PersistedFocusTimer(
                taskId = "task-42",
                mode = FocusMode.STOPWATCH,
                phase = FocusPhase.WORK,
                startedAtMs = nowMs - 10_000L,
            ),
        )
        tileService.onClick()
        val activePi = CapturingTileServiceShadow.lastPendingIntent
        assertNotNull(activePi)
        val shadowActivePi = shadowOf(activePi!!)
        assertEquals(Intent.ACTION_VIEW, shadowActivePi.savedIntent.action)
        assertEquals(DeepLinks.focusTimerUri("task-42"), shadowActivePi.savedIntent.data)
        assertEquals(MainActivity::class.java.name, shadowActivePi.savedIntent.component?.className)
    }

    @Test
    fun focusTimerManagerRequestsFocusTileListeningStateOnTransitions() =
        runBlocking {
            app.repo.load()
            FocusWidgetProvider.onRefreshAllForTest = {}
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            try {
                val manager =
                    FocusTimerManager(
                        context = app,
                        repo = app.repo,
                        scope = scope,
                        clock = { 1_700_000_000_000L },
                    )
                manager.start(
                    taskId = "task-99",
                    taskTitle = "Focus tile sync",
                    courseId = null,
                    courseName = null,
                    mode = FocusMode.POMODORO,
                )
                manager.awaitPendingWidgetRefresh()
                assertTrue(
                    CapturingTileServiceShadow.requestedComponents.contains(
                        ComponentName(app, FocusTileService::class.java),
                    ),
                )

                CapturingTileServiceShadow.reset()
                manager.togglePauseResume()
                manager.awaitPendingWidgetRefresh()
                assertTrue(
                    CapturingTileServiceShadow.requestedComponents.contains(
                        ComponentName(app, FocusTileService::class.java),
                    ),
                )

                CapturingTileServiceShadow.reset()
                manager.cancelActive()
                manager.awaitPendingWidgetRefresh()
                assertTrue(
                    CapturingTileServiceShadow.requestedComponents.contains(
                        ComponentName(app, FocusTileService::class.java),
                    ),
                )
            } finally {
                scope.cancel()
                FocusWidgetProvider.onRefreshAllForTest = null
            }
        }

    @Test
    fun addTaskTileServiceOnTileAddedRequestsListeningState() {
        val tileService = Robolectric.buildService(AddTaskTileService::class.java).create().get()

        tileService.onTileAdded()

        assertEquals(
            listOf(ComponentName(app, AddTaskTileService::class.java)),
            CapturingTileServiceShadow.requestedComponents,
        )
    }

    @Test
    fun focusTileServiceOnTileAddedRequestsListeningState() {
        val tileService = Robolectric.buildService(FocusTileService::class.java).create().get()

        tileService.onTileAdded()

        assertEquals(
            listOf(ComponentName(app, FocusTileService::class.java)),
            CapturingTileServiceShadow.requestedComponents,
        )
    }

    @Test
    fun manifestDeclaresFocusTileServiceWithQsTileFilterAndPermission() {
        val intent = Intent(TileService.ACTION_QS_TILE).setPackage(app.packageName)
        val services = app.packageManager.queryIntentServices(intent, PackageManager.GET_META_DATA)
        val addTaskService = services.firstOrNull { it.serviceInfo.name == AddTaskTileService::class.java.name }
        val focusService = services.firstOrNull { it.serviceInfo.name == FocusTileService::class.java.name }

        assertNotNull(addTaskService)
        assertEquals(android.Manifest.permission.BIND_QUICK_SETTINGS_TILE, addTaskService!!.serviceInfo.permission)
        assertTrue(addTaskService.serviceInfo.exported)
        assertTrue(addTaskService.serviceInfo.metaData?.getBoolean(TileService.META_DATA_ACTIVE_TILE) == true)

        assertNotNull(focusService)
        assertEquals(android.Manifest.permission.BIND_QUICK_SETTINGS_TILE, focusService!!.serviceInfo.permission)
        assertTrue(focusService.serviceInfo.exported)
        assertTrue(focusService.serviceInfo.metaData?.getBoolean(TileService.META_DATA_ACTIVE_TILE) == true)
    }
}
