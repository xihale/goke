package app.goke.focus

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.focus.FocusPhase
import app.goke.core.model.FocusMode
import app.goke.core.model.Source
import app.goke.notify.Notifications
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
        app.focusTimer.cancelActive()
        app.focusTimer.dismissBanner()
        notificationManager.cancelAll()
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
}
