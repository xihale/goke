package app.goke.focus

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.goke.BuildConfig
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.focus.FocusPhase
import app.goke.core.model.FocusMode
import app.goke.core.model.Source
import app.goke.notify.Notifications
import app.goke.sync.PeriodicSync
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

@RunWith(RobolectricTestRunner::class)
@Config(application = SmokeTestApp::class, sdk = [35])
class FocusTimerServiceTest {
    private val app: SmokeTestApp get() = ApplicationProvider.getApplicationContext()

    private val notificationManager: NotificationManager
        get() = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    @Before
    fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        runBlocking {
            app.repo.load()
            val snap = app.repo.snapshot.value
            val removals = snap.focusSessions.map { Change.Remove(it) }
            if (removals.isNotEmpty()) {
                app.repo.commit(
                    ChangeSet("clear-focus-svc-${System.nanoTime()}", "test-clear", Source.MANUAL, 1_000L, removals),
                    record = false,
                )
            }
        }
        app.focusTimer.cancelActive()
        app.focusTimer.dismissBanner()
        notificationManager.cancelAll()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @After
    fun tearDown() {
        app.focusAmbientAudio.updateConfig(FocusAmbientConfig(sound = FocusAmbientSound.OFF))
        app.focusTimer.cancelActive()
        app.focusTimer.dismissBanner()
        notificationManager.cancelAll()
        Notifications.resetChannelGuardForTest()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Suppress("UNCHECKED_CAST")
    private fun backdateActiveTimerByMs(deltaMs: Long) {
        val field =
            app.focusTimer.javaClass
                .getDeclaredField("_state")
                .apply { isAccessible = true }
        val flow = field.get(app.focusTimer) as MutableStateFlow<FocusTimerUiState>
        val cur = flow.value
        val active = requireNotNull(cur.active)
        flow.value = cur.copy(active = active.copy(startedAtMs = active.startedAtMs - deltaMs))
    }

    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 3_000L
        while (!condition() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10L)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun startOrUpdateReturnsStartStickyWhileActive() {
        app.focusTimer.start(
            taskId = "task-sticky",
            taskTitle = "Read OS paper",
            courseId = null,
            courseName = null,
            mode = FocusMode.POMODORO,
            workMinutes = 25,
        )
        val controller = Robolectric.buildService(FocusTimerService::class.java).create()
        val service = controller.get()
        val result =
            service.onStartCommand(
                Intent(app, FocusTimerService::class.java).setAction(FocusTimerService.ACTION_START_OR_UPDATE),
                0,
                1,
            )
        assertEquals(Service.START_STICKY, result)
    }

    @Test
    fun actionStopSavesWorkSessionOverOneMinuteAndPostsSavedNotification() {
        app.focusTimer.start(
            taskId = "task-save-notif",
            taskTitle = "Linear Algebra",
            courseId = null,
            courseName = null,
            mode = FocusMode.STOPWATCH,
        )
        backdateActiveTimerByMs(3 * 60_000L)

        val controller = Robolectric.buildService(FocusTimerService::class.java).create()
        val service = controller.get()
        val result =
            service.onStartCommand(
                Intent(app, FocusTimerService::class.java).setAction(FocusTimerService.ACTION_STOP),
                0,
                2,
            )
        assertEquals(Service.START_NOT_STICKY, result)

        waitUntil {
            app.focusTimer.state.value.active == null &&
                app.repo.snapshot.value.focusSessions
                    .any { it.taskId == "task-save-notif" } &&
                shadowOf(notificationManager).getNotification(Notifications.NOTIFY_FOCUS_STATUS_ID) != null
        }

        val savedSessions =
            app.repo.snapshot.value.focusSessions
                .filter { it.taskId == "task-save-notif" }
        assertEquals(1, savedSessions.size)
        assertEquals(3, savedSessions.single().focusedMinutes)

        val statusNotif = shadowOf(notificationManager).getNotification(Notifications.NOTIFY_FOCUS_STATUS_ID)
        assertTrue("Expected saved feedback notification", statusNotif != null)
        val text = statusNotif?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        assertEquals(app.getString(R.string.focus_saved_toast, 3), text)
        assertTrue("Service should stop itself after awaiting stopAndSave", shadowOf(service).isStoppedBySelf)
    }

    @Test
    fun actionStopDiscardsShortWorkSessionAndPostsDiscardNotification() {
        app.focusTimer.start(
            taskId = "task-short-notif",
            taskTitle = "Quick check",
            courseId = null,
            courseName = null,
            mode = FocusMode.STOPWATCH,
        )
        backdateActiveTimerByMs(20_000L)

        val controller = Robolectric.buildService(FocusTimerService::class.java).create()
        val service = controller.get()
        service.onStartCommand(
            Intent(app, FocusTimerService::class.java).setAction(FocusTimerService.ACTION_STOP),
            0,
            3,
        )

        waitUntil {
            app.focusTimer.state.value.active == null &&
                shadowOf(notificationManager).getNotification(Notifications.NOTIFY_FOCUS_STATUS_ID) != null
        }

        assertTrue(
            "Sessions under 1 minute must be discarded",
            app.repo.snapshot.value.focusSessions
                .none { it.taskId == "task-short-notif" },
        )
        val statusNotif = shadowOf(notificationManager).getNotification(Notifications.NOTIFY_FOCUS_STATUS_ID)
        val text = statusNotif?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        assertEquals(app.getString(R.string.focus_short_discarded), text)
        assertTrue(shadowOf(service).isStoppedBySelf)
    }

    @Test
    fun actionStopOnBreakPhaseSkipsFeedbackNotification() {
        app.focusTimer.start(
            taskId = "task-break-notif",
            taskTitle = "Short break",
            courseId = null,
            courseName = null,
            mode = FocusMode.POMODORO,
            workMinutes = 25,
            breakMinutes = 5,
            phase = FocusPhase.BREAK,
        )
        backdateActiveTimerByMs(2 * 60_000L)

        val controller = Robolectric.buildService(FocusTimerService::class.java).create()
        val service = controller.get()
        service.onStartCommand(
            Intent(app, FocusTimerService::class.java).setAction(FocusTimerService.ACTION_STOP),
            0,
            4,
        )

        waitUntil {
            app.focusTimer.state.value.active == null && shadowOf(service).isStoppedBySelf
        }

        assertTrue(
            "Break sessions must not persist a FocusSession",
            app.repo.snapshot.value.focusSessions
                .none { it.taskId == "task-break-notif" },
        )
        assertNull(
            "Stopping a break must not post saved/discarded feedback",
            shadowOf(notificationManager).getNotification(Notifications.NOTIFY_FOCUS_STATUS_ID),
        )
    }

    @Test
    fun longBreakPhaseUsesLongBreakNotificationSubtitle() {
        app.focusTimer.start(
            taskId = "task-long-break-notif",
            taskTitle = "Long break study",
            courseId = null,
            courseName = null,
            mode = FocusMode.POMODORO,
            workMinutes = 50,
            breakMinutes = 10,
            longBreakMinutes = 20,
            phase = FocusPhase.LONG_BREAK,
        )

        val controller = Robolectric.buildService(FocusTimerService::class.java).create()
        val service = controller.get()
        service.onStartCommand(
            Intent(app, FocusTimerService::class.java).setAction(FocusTimerService.ACTION_START_OR_UPDATE),
            0,
            5,
        )

        val fgNotif = shadowOf(service).lastForegroundNotification
        assertNotNull(fgNotif)
        val text = fgNotif?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        assertEquals(app.getString(R.string.focus_notif_running_long_break, "Long break study"), text)
        val actions = fgNotif?.actions.orEmpty()
        assertEquals(2, actions.size)
        assertEquals(app.getString(R.string.focus_skip_break), actions[1].title?.toString())
        assertEquals(
            FocusTimerService.ACTION_SKIP_BREAK,
            shadowOf(actions[1].actionIntent).savedIntent?.action,
        )
    }

    @Test
    fun actionSkipBreakTransitionsShortBreakToWorkAndUpdatesNotificationWithoutStoppingService() {
        app.focusTimer.start(
            taskId = "task-skip-break-svc",
            taskTitle = "Operating Systems",
            courseId = null,
            courseName = null,
            mode = FocusMode.POMODORO,
            workMinutes = 25,
            breakMinutes = 5,
            longBreakMinutes = 15,
            longBreakInterval = 4,
            phase = FocusPhase.BREAK,
            completedPomodorosInCycle = 2,
        )

        val controller = Robolectric.buildService(FocusTimerService::class.java).create()
        val service = controller.get()
        val result =
            service.onStartCommand(
                Intent(app, FocusTimerService::class.java).setAction(FocusTimerService.ACTION_SKIP_BREAK),
                0,
                6,
            )

        assertEquals(Service.START_STICKY, result)
        assertFalse("Service must stay running after skipping break", shadowOf(service).isStoppedBySelf)
        val active = requireNotNull(app.focusTimer.state.value.active)
        assertEquals(FocusPhase.WORK, active.phase)
        assertEquals(2, active.completedPomodorosInCycle)
        assertTrue(
            "Skipping break must not persist a FocusSession",
            app.repo.snapshot.value.focusSessions
                .isEmpty(),
        )
        assertNull(
            "Skipping break must not post stop feedback notification",
            shadowOf(notificationManager).getNotification(Notifications.NOTIFY_FOCUS_STATUS_ID),
        )

        val fgNotif = shadowOf(service).lastForegroundNotification
        assertNotNull(fgNotif)
        val text = fgNotif?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        assertEquals(app.getString(R.string.focus_notif_running_pomodoro, "Operating Systems"), text)
        val actions = fgNotif?.actions.orEmpty()
        assertEquals(2, actions.size)
        assertEquals(app.getString(R.string.focus_notif_stop), actions[1].title?.toString())
        assertEquals(
            FocusTimerService.ACTION_STOP,
            shadowOf(actions[1].actionIntent).savedIntent?.action,
        )
    }

    @Test
    fun actionSkipBreakOnLongBreakResetsCycleAndUpdatesNotification() {
        app.focusTimer.start(
            taskId = "task-skip-long-break-svc",
            taskTitle = "Algorithms",
            courseId = null,
            courseName = null,
            mode = FocusMode.POMODORO,
            workMinutes = 25,
            breakMinutes = 5,
            longBreakMinutes = 15,
            longBreakInterval = 4,
            phase = FocusPhase.LONG_BREAK,
            completedPomodorosInCycle = 4,
        )

        val controller = Robolectric.buildService(FocusTimerService::class.java).create()
        val service = controller.get()
        val result =
            service.onStartCommand(
                Intent(app, FocusTimerService::class.java).setAction(FocusTimerService.ACTION_SKIP_BREAK),
                0,
                7,
            )

        assertEquals(Service.START_STICKY, result)
        assertFalse(shadowOf(service).isStoppedBySelf)
        val active = requireNotNull(app.focusTimer.state.value.active)
        assertEquals(FocusPhase.WORK, active.phase)
        assertEquals(0, active.completedPomodorosInCycle)
    }

    @Test
    fun pausingRunningTimerDetachesForegroundPostsPausedNotificationAndPreservesItOnDestroy() {
        app.focusTimer.start(
            taskId = "task-pause-demote",
            taskTitle = "Compiler Lab",
            courseId = null,
            courseName = null,
            mode = FocusMode.POMODORO,
            workMinutes = 25,
        )

        val controller = Robolectric.buildService(FocusTimerService::class.java).create()
        val service = controller.get()
        assertEquals(
            Service.START_STICKY,
            service.onStartCommand(
                Intent(app, FocusTimerService::class.java).setAction(FocusTimerService.ACTION_START_OR_UPDATE),
                0,
                10,
            ),
        )

        val pauseResult =
            service.onStartCommand(
                Intent(app, FocusTimerService::class.java).setAction(FocusTimerService.ACTION_TOGGLE_PAUSE),
                0,
                11,
            )

        assertEquals(Service.START_NOT_STICKY, pauseResult)
        assertTrue("Paused timer must stop FocusTimerService", shadowOf(service).isStoppedBySelf)
        assertTrue("Paused timer must detach foreground state", shadowOf(service).isForegroundStopped)
        assertFalse(
            "Paused timer must detach without removing notification",
            shadowOf(service).notificationShouldRemoved,
        )
        assertFalse(requireNotNull(app.focusTimer.state.value.active).isRunning)

        val pausedNotif = shadowOf(notificationManager).getNotification(Notifications.NOTIFY_FOCUS_TIMER_ID)
        assertNotNull("Paused regular notification must be posted", pausedNotif)
        assertEquals(
            app.getString(R.string.focus_notif_paused, "Compiler Lab"),
            pausedNotif?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
        )
        val actions = pausedNotif?.actions.orEmpty()
        assertEquals(2, actions.size)
        assertEquals(app.getString(R.string.focus_resume), actions[0].title?.toString())
        assertTrue("Resume action must use BroadcastReceiver PendingIntent", actions[0].actionIntent.isBroadcast)
        assertEquals(FocusTimerService.ACTION_TOGGLE_PAUSE, shadowOf(actions[0].actionIntent).savedIntent?.action)
        assertEquals(app.getString(R.string.focus_notif_stop), actions[1].title?.toString())
        assertTrue("Stop action must use BroadcastReceiver PendingIntent", actions[1].actionIntent.isBroadcast)
        assertEquals(FocusTimerService.ACTION_STOP, shadowOf(actions[1].actionIntent).savedIntent?.action)

        // Destroying the service while paused must NOT cancel the regular notification
        controller.destroy()
        assertNotNull(
            "onDestroy must preserve NOTIFY_FOCUS_TIMER_ID while a paused session is active",
            shadowOf(notificationManager).getNotification(Notifications.NOTIFY_FOCUS_TIMER_ID),
        )
    }

    @Test
    fun actionReceiverStopOnPausedTimerSavesSessionAndCancelsNotificationWithoutStartingService() {
        app.focusTimer.start(
            taskId = "task-paused-stop",
            taskTitle = "Discrete Math",
            courseId = null,
            courseName = null,
            mode = FocusMode.STOPWATCH,
        )
        backdateActiveTimerByMs(2 * 60_000L)
        app.focusTimer.togglePauseResume()
        assertFalse(requireNotNull(app.focusTimer.state.value.active).isRunning)
        assertNotNull(
            "Pausing must post regular paused notification",
            shadowOf(notificationManager).getNotification(Notifications.NOTIFY_FOCUS_TIMER_ID),
        )
        shadowOf(app).clearStartedServices()

        val receiver = FocusTimerActionReceiver()
        receiver.onReceive(
            app,
            Intent(app, FocusTimerActionReceiver::class.java).setAction(FocusTimerService.ACTION_STOP),
        )

        waitUntil {
            app.focusTimer.state.value.active == null &&
                app.repo.snapshot.value.focusSessions
                    .any { it.taskId == "task-paused-stop" }
        }

        val saved =
            app.repo.snapshot.value.focusSessions
                .filter { it.taskId == "task-paused-stop" }
        assertEquals(1, saved.size)
        assertEquals(2, saved.single().focusedMinutes)
        assertNull(
            "Stopping a paused timer must cancel NOTIFY_FOCUS_TIMER_ID",
            shadowOf(notificationManager).getNotification(Notifications.NOTIFY_FOCUS_TIMER_ID),
        )
        var startedFocusService = false
        while (true) {
            val next = shadowOf(app).nextStartedService ?: break
            if (next.component?.className == FocusTimerService::class.java.name) {
                startedFocusService = true
            }
        }
        assertFalse("Tapping Stop while paused must not start FocusTimerService", startedFocusService)
    }

    @Test
    fun actionReceiverResumeOnPausedTimerTransitionsToRunningAndStartsService() {
        app.focusTimer.start(
            taskId = "task-paused-resume",
            taskTitle = "Networks",
            courseId = null,
            courseName = null,
            mode = FocusMode.POMODORO,
            workMinutes = 25,
        )
        app.focusTimer.togglePauseResume()
        assertFalse(requireNotNull(app.focusTimer.state.value.active).isRunning)
        shadowOf(app).clearStartedServices()

        val receiver = FocusTimerActionReceiver()
        receiver.onReceive(
            app,
            Intent(app, FocusTimerActionReceiver::class.java).setAction(FocusTimerService.ACTION_TOGGLE_PAUSE),
        )

        assertTrue("Resuming from paused notification must set isRunning=true", requireNotNull(app.focusTimer.state.value.active).isRunning)
        val started = shadowOf(app).nextStartedService
        assertEquals(FocusTimerService::class.java.name, started?.component?.className)
        assertEquals(FocusTimerService.ACTION_START_OR_UPDATE, started?.action)
    }

    @Test
    fun fgsTypeNarrowsToDataSyncWhenSilentAndAddsMediaPlaybackWhenAmbientPlays() {
        app.focusAmbientAudio.updateConfig(FocusAmbientConfig(sound = FocusAmbientSound.OFF))
        app.focusTimer.start(
            taskId = "task-fgs-type",
            taskTitle = "Silent study",
            courseId = null,
            courseName = null,
            mode = FocusMode.POMODORO,
            workMinutes = 25,
        )

        val controller = Robolectric.buildService(FocusTimerService::class.java).create()
        val service = controller.get()

        // 1. Ambient OFF -> DATA_SYNC only
        service.onStartCommand(
            Intent(app, FocusTimerService::class.java).setAction(FocusTimerService.ACTION_START_OR_UPDATE),
            0,
            20,
        )
        assertEquals(
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            service.foregroundServiceType,
        )

        // 2. Enable ambient sound -> DATA_SYNC | MEDIA_PLAYBACK
        app.focusAmbientAudio.updateConfig(FocusAmbientConfig(sound = FocusAmbientSound.SOFT_RAIN, volume = 0.6f))
        service.onStartCommand(
            Intent(app, FocusTimerService::class.java).setAction(FocusTimerService.ACTION_START_OR_UPDATE),
            0,
            21,
        )
        assertEquals(
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            service.foregroundServiceType,
        )

        // 3. Disable ambient sound -> narrows back to DATA_SYNC only
        app.focusAmbientAudio.updateConfig(FocusAmbientConfig(sound = FocusAmbientSound.OFF))
        service.onStartCommand(
            Intent(app, FocusTimerService::class.java).setAction(FocusTimerService.ACTION_START_OR_UPDATE),
            0,
            22,
        )
        assertEquals(
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            service.foregroundServiceType,
        )
    }

    @Test
    fun onTimeoutDetachesForegroundCallsStopSelfAndPreservesNotificationAndAlarm() {
        val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancelAll()
        app.focusTimer.start(
            taskId = "task-timeout",
            taskTitle = "Long study",
            courseId = null,
            courseName = null,
            mode = FocusMode.POMODORO,
            workMinutes = 25,
        )
        val expectedFinish =
            requireNotNull(
                app.focusTimer.state.value.active
                    ?.expectedFinishAtMs(),
            )
        assertTrue(
            "Completion alarm should be scheduled before timeout",
            shadowOf(am).scheduledAlarms.any { it.triggerAtMs == expectedFinish },
        )

        val controller = Robolectric.buildService(FocusTimerService::class.java).create()
        val service = controller.get()
        service.onStartCommand(
            Intent(app, FocusTimerService::class.java).setAction(FocusTimerService.ACTION_START_OR_UPDATE),
            0,
            30,
        )

        service.onTimeout(30, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)

        assertTrue("onTimeout must detach foreground execution", shadowOf(service).isForegroundStopped)
        assertFalse("onTimeout must detach without removing notification", shadowOf(service).notificationShouldRemoved)
        assertTrue("onTimeout must call stopSelf", shadowOf(service).isStoppedBySelf)
        assertNotNull(
            "onTimeout must keep active notification visible",
            shadowOf(notificationManager).getNotification(Notifications.NOTIFY_FOCUS_TIMER_ID),
        )

        controller.destroy()
        assertNotNull(
            "onDestroy after timeout must preserve active timer notification",
            shadowOf(notificationManager).getNotification(Notifications.NOTIFY_FOCUS_TIMER_ID),
        )
        assertTrue(
            "onTimeout must not cancel the Pomodoro completion alarm",
            shadowOf(am).scheduledAlarms.any { it.triggerAtMs == expectedFinish },
        )

        // Verify API 34 single-arg overload also stops self cleanly
        val controller34 = Robolectric.buildService(FocusTimerService::class.java).create()
        val service34 = controller34.get()
        service34.onTimeout(31)
        assertTrue(shadowOf(service34).isStoppedBySelf)
    }

    @Test
    fun repeatedOnStartCommandDoesNotRecreateChannelsAfterInitialVersionGuardedRun() {
        val guardPrefs = app.getSharedPreferences(PeriodicSync.GUARD_PREFS_NAME, Context.MODE_PRIVATE)
        guardPrefs.edit().remove(GokeApp.KEY_CHANNELS_VERSION_CODE).commit()
        Notifications.resetChannelGuardForTest()
        notificationManager.deleteNotificationChannel(Notifications.CHANNEL_FOCUS_TIMER)

        app.focusTimer.start(
            taskId = "task-channel-guard",
            taskTitle = "Channel guard test",
            courseId = null,
            courseName = null,
            mode = FocusMode.POMODORO,
            workMinutes = 25,
        )

        val controller = Robolectric.buildService(FocusTimerService::class.java).create()
        val service = controller.get()

        // First command creates channels and records BuildConfig.VERSION_CODE
        service.onStartCommand(
            Intent(app, FocusTimerService::class.java).setAction(FocusTimerService.ACTION_START_OR_UPDATE),
            0,
            40,
        )
        assertNotNull(notificationManager.getNotificationChannel(Notifications.CHANNEL_FOCUS_TIMER))
        assertEquals(BuildConfig.VERSION_CODE, guardPrefs.getInt(GokeApp.KEY_CHANNELS_VERSION_CODE, -1))

        // Delete channel manually to observe whether subsequent calls repeat channel creation IPCs
        notificationManager.deleteNotificationChannel(Notifications.CHANNEL_FOCUS_TIMER)
        assertNull(notificationManager.getNotificationChannel(Notifications.CHANNEL_FOCUS_TIMER))

        // Second command in same process hits process-level guard -> does not recreate
        service.onStartCommand(
            Intent(app, FocusTimerService::class.java).setAction(FocusTimerService.ACTION_START_OR_UPDATE),
            0,
            41,
        )
        assertNull(
            "Repeated onStartCommand must not recreate channels in same process",
            notificationManager.getNotificationChannel(Notifications.CHANNEL_FOCUS_TIMER),
        )

        // Reset in-memory guard to simulate new process with same VERSION_CODE in SharedPreferences
        Notifications.resetChannelGuardForTest()
        service.onStartCommand(
            Intent(app, FocusTimerService::class.java).setAction(FocusTimerService.ACTION_START_OR_UPDATE),
            0,
            42,
        )
        assertNull(
            "SharedPreferences VERSION_CODE guard must skip channel recreation across process restarts",
            notificationManager.getNotificationChannel(Notifications.CHANNEL_FOCUS_TIMER),
        )

        // Explicit force = true repairs channels
        Notifications.ensureChannels(app, force = true)
        assertNotNull(
            "force = true must recreate channels for manual repair",
            notificationManager.getNotificationChannel(Notifications.CHANNEL_FOCUS_TIMER),
        )
    }
}
