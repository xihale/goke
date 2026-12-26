package app.goke.focus

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.focus.FocusPhase
import app.goke.core.model.FocusMode
import app.goke.core.model.Source
import app.goke.core.util.IdGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(application = SmokeTestApp::class, sdk = [35])
class FocusTimerManagerTest {
    private val app: SmokeTestApp get() = ApplicationProvider.getApplicationContext()
    private val scopes = mutableListOf<CoroutineScope>()

    private class FakeAlarmScheduler : FocusAlarmScheduler {
        val scheduledAt = mutableListOf<Long>()
        var cancelCount = 0
        var activeAlarmAtMs: Long? = null

        override fun schedule(triggerAtMs: Long) {
            scheduledAt += triggerAtMs
            activeAlarmAtMs = triggerAtMs
        }

        override fun cancel() {
            cancelCount += 1
            activeAlarmAtMs = null
        }
    }

    private class SequentialIds : IdGenerator {
        private val counter = AtomicInteger(0)

        override fun next(): String = "focus-test-id-${counter.incrementAndGet()}"
    }

    @Before
    fun setUp() {
        runBlocking {
            app.repo.load()
            val snap = app.repo.snapshot.value
            val removals = snap.focusSessions.map { Change.Remove(it) }
            if (removals.isNotEmpty()) {
                app.repo.commit(
                    ChangeSet("clear-focus-${System.nanoTime()}", "test-clear", Source.MANUAL, 1_000L, removals),
                    record = false,
                )
            }
        }
        app.focusTimer.cancelActive()
        app.focusTimer.dismissBanner()
        AlarmManagerFocusAlarmScheduler(app).cancel()
    }

    @After
    fun tearDown() {
        scopes.forEach { it.cancel() }
        scopes.clear()
        app.focusTimer.cancelActive()
        app.focusTimer.dismissBanner()
        AlarmManagerFocusAlarmScheduler(app).cancel()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun newScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { scopes += it }

    @Test
    fun tickerStopsWhenUiBecomesInactiveAndRestartsOnForeground() {
        val now = AtomicLong(1_000_000L)
        val uiActive = MutableStateFlow(true)
        val alarms = FakeAlarmScheduler()
        val manager =
            FocusTimerManager(
                context = app,
                repo = app.repo,
                scope = newScope(),
                uiActive = uiActive,
                alarmScheduler = alarms,
                clock = now::get,
                ids = SequentialIds(),
                tickIntervalMs = 20L,
            )

        manager.start(
            taskId = "task-1",
            taskTitle = "Read paper",
            courseId = null,
            courseName = null,
            mode = FocusMode.POMODORO,
            workMinutes = 25,
        )
        assertTrue("Ticker should be active while UI is foregrounded", manager.isTickerActive)

        // Move app to background -> ticker cancels immediately
        uiActive.value = false
        assertFalse("Ticker must stop immediately when uiActive becomes false", manager.isTickerActive)

        // Advancing clock while backgrounded should not trigger ticker updates
        val frozenNow = manager.nowMs.value
        now.addAndGet(5_000L)
        Thread.sleep(60L)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("nowMs should not advance from background ticker", frozenNow, manager.nowMs.value)

        // Returning to foreground refreshes immediately and restarts ticker
        uiActive.value = true
        assertEquals("Returning to foreground should refresh nowMs immediately", now.get(), manager.nowMs.value)
        assertTrue("Ticker should restart when uiActive becomes true", manager.isTickerActive)
    }

    @Test
    fun tickerUpdatesNowMsWithoutEmittingState() {
        val now = AtomicLong(1_500_000L)
        val uiActive = MutableStateFlow(true)
        val alarms = FakeAlarmScheduler()
        val scope = newScope()
        val manager =
            FocusTimerManager(
                context = app,
                repo = app.repo,
                scope = scope,
                uiActive = uiActive,
                alarmScheduler = alarms,
                clock = now::get,
                ids = SequentialIds(),
                tickIntervalMs = 20L,
            )

        manager.start(
            taskId = "task-tick-split",
            taskTitle = "Steady session",
            courseId = null,
            courseName = null,
            mode = FocusMode.POMODORO,
            workMinutes = 25,
        )
        assertEquals(now.get(), manager.nowMs.value)

        val stateEmissionsAfterStart = AtomicInteger(0)
        val collector =
            scope.launch {
                manager.state.drop(1).collect {
                    stateEmissionsAfterStart.incrementAndGet()
                }
            }

        repeat(3) {
            now.addAndGet(1_000L)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25))
            assertEquals("nowMs should advance on each tick", now.get(), manager.nowMs.value)
        }

        assertEquals(
            "Structural state must not emit during 1 Hz ticks",
            0,
            stateEmissionsAfterStart.get(),
        )
        collector.cancel()
    }

    @Test
    fun startAndResumeDoNotStartTickerWhileUiInactive() {
        val now = AtomicLong(2_000_000L)
        val uiActive = MutableStateFlow(false)
        val alarms = FakeAlarmScheduler()
        val manager =
            FocusTimerManager(
                context = app,
                repo = app.repo,
                scope = newScope(),
                uiActive = uiActive,
                alarmScheduler = alarms,
                clock = now::get,
                ids = SequentialIds(),
                tickIntervalMs = 20L,
            )

        manager.start(
            taskId = "task-bg",
            taskTitle = "Background start",
            courseId = null,
            courseName = null,
            mode = FocusMode.POMODORO,
            workMinutes = 10,
        )
        assertFalse("start() must not start ticker when uiActive is false", manager.isTickerActive)
        assertEquals(now.get() + 10 * 60_000L, alarms.activeAlarmAtMs)

        // Pause and resume while still backgrounded (e.g. via notification action)
        now.addAndGet(60_000L)
        manager.togglePauseResume()
        assertFalse(manager.isTickerActive)
        assertNull("Pause must cancel completion alarm", alarms.activeAlarmAtMs)

        now.addAndGet(30_000L)
        manager.togglePauseResume()
        assertFalse("Resume must not start ticker when uiActive is false", manager.isTickerActive)
        assertEquals(2_000_000L + 30_000L + 10 * 60_000L, alarms.activeAlarmAtMs)
    }

    @Test
    fun completionAlarmScheduledAndCancelledAcrossLifecycleAndModes() =
        runBlocking {
            val now = AtomicLong(5_000_000L)
            val uiActive = MutableStateFlow(false)
            val alarms = FakeAlarmScheduler()
            val manager =
                FocusTimerManager(
                    context = app,
                    repo = app.repo,
                    scope = newScope(),
                    uiActive = uiActive,
                    alarmScheduler = alarms,
                    clock = now::get,
                    ids = SequentialIds(),
                )

            // 1. Start Pomodoro -> schedules alarm at expectedFinishAtMs
            manager.start(
                taskId = "task-alarm",
                taskTitle = "Algorithms",
                courseId = null,
                courseName = null,
                mode = FocusMode.POMODORO,
                workMinutes = 25,
            )
            assertEquals(5_000_000L + 25 * 60_000L, alarms.activeAlarmAtMs)

            // 2. Pause -> cancels alarm
            now.addAndGet(5 * 60_000L)
            manager.togglePauseResume()
            assertNull(alarms.activeAlarmAtMs)

            // 3. Resume -> reschedules alarm shifted by pause duration
            now.addAndGet(2 * 60_000L)
            manager.togglePauseResume()
            assertEquals(5_000_000L + 2 * 60_000L + 25 * 60_000L, alarms.activeAlarmAtMs)

            // 4. Stop and save -> cancels alarm
            manager.stopAndSave()
            assertNull(alarms.activeAlarmAtMs)

            // 5. Start Pomodoro then switch to Stopwatch -> cancels alarm and does not schedule one
            manager.start(
                taskId = "task-alarm",
                taskTitle = "Algorithms",
                courseId = null,
                courseName = null,
                mode = FocusMode.POMODORO,
                workMinutes = 15,
            )
            assertNotNull(alarms.activeAlarmAtMs)
            val scheduledBeforeStopwatch = alarms.scheduledAt.size
            manager.start(
                taskId = "task-alarm",
                taskTitle = "Algorithms",
                courseId = null,
                courseName = null,
                mode = FocusMode.STOPWATCH,
            )
            assertNull("Stopwatch start must cancel any prior completion alarm", alarms.activeAlarmAtMs)
            assertEquals("Stopwatch mode must not schedule a completion alarm", scheduledBeforeStopwatch, alarms.scheduledAt.size)

            // 6. Start Pomodoro then cancelActive -> cancels alarm
            manager.start(
                taskId = "task-alarm",
                taskTitle = "Algorithms",
                courseId = null,
                courseName = null,
                mode = FocusMode.POMODORO,
                workMinutes = 10,
            )
            assertNotNull(alarms.activeAlarmAtMs)
            manager.cancelActive()
            assertNull(alarms.activeAlarmAtMs)
        }

    @Test
    fun concurrentAlarmAndResumeCompleteSessionExactlyOnce() =
        runBlocking {
            val now = AtomicLong(10_000_000L)
            val uiActive = MutableStateFlow(false)
            val alarms = FakeAlarmScheduler()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default).also { scopes += it }
            val manager =
                FocusTimerManager(
                    context = app,
                    repo = app.repo,
                    scope = scope,
                    uiActive = uiActive,
                    alarmScheduler = alarms,
                    clock = now::get,
                    ids = SequentialIds(),
                )

            manager.start(
                taskId = "task-once",
                taskTitle = "Write tests",
                courseId = null,
                courseName = null,
                mode = FocusMode.POMODORO,
                workMinutes = 5,
                breakMinutes = 5,
                phase = FocusPhase.WORK,
            )

            // Advance clock past Pomodoro finish while backgrounded
            now.addAndGet(5 * 60_000L + 500L)

            // Concurrently fire alarm and foreground resume refresh
            val jobs =
                listOf(
                    async(Dispatchers.Default) { manager.onFinishAlarm() },
                    async(Dispatchers.Default) { manager.onFinishAlarm() },
                    async(Dispatchers.Default) { manager.refreshNow() },
                    async(Dispatchers.Default) { uiActive.value = true },
                )
            jobs.awaitAll()
            // Wait briefly for any launched refreshNow coroutine to finish
            val deadline = System.currentTimeMillis() + 2_000L
            while (app.repo.snapshot.value.focusSessions
                    .isEmpty() && System.currentTimeMillis() < deadline
            ) {
                Thread.sleep(10L)
            }

            assertNull("Active timer should be cleared after completion", manager.state.value.active)
            assertNull("Completion alarm should be cancelled after completion", alarms.activeAlarmAtMs)
            val banner = manager.state.value.completedBanner
            assertNotNull("Completed banner should be shown", banner)
            assertEquals("task-once", banner?.taskId)
            assertEquals(5, banner?.focusedMinutes)
            val persisted =
                app.repo.snapshot.value.focusSessions
                    .filter { it.taskId == "task-once" }
            assertEquals("Session must be persisted exactly once", 1, persisted.size)
            assertEquals(5, persisted.first().focusedMinutes)
        }

    @Test
    fun earlyAlarmWakeupReschedulesAndStaleAlarmIsNoOp() =
        runBlocking {
            val now = AtomicLong(20_000_000L)
            val uiActive = MutableStateFlow(false)
            val alarms = FakeAlarmScheduler()
            val manager =
                FocusTimerManager(
                    context = app,
                    repo = app.repo,
                    scope = newScope(),
                    uiActive = uiActive,
                    alarmScheduler = alarms,
                    clock = now::get,
                    ids = SequentialIds(),
                )

            manager.start(
                taskId = "task-early",
                taskTitle = "Early wakeup",
                courseId = null,
                courseName = null,
                mode = FocusMode.POMODORO,
                workMinutes = 25,
            )
            val expectedFinish = 20_000_000L + 25 * 60_000L
            assertEquals(1, alarms.scheduledAt.size)

            // Alarm wakes up 10 minutes early
            now.addAndGet(15 * 60_000L)
            manager.onFinishAlarm()
            assertNotNull("Session must remain active on early alarm", manager.state.value.active)
            assertEquals(now.get(), manager.nowMs.value)
            assertEquals("Early alarm should reschedule for expectedFinishAtMs", expectedFinish, alarms.activeAlarmAtMs)
            assertEquals(2, alarms.scheduledAt.size)
            assertTrue(
                app.repo.snapshot.value.focusSessions
                    .isEmpty(),
            )

            // Cancel session then deliver stale alarm -> no-op
            manager.cancelActive()
            val cancelsAfterStop = alarms.cancelCount
            manager.onFinishAlarm()
            assertNull(manager.state.value.active)
            assertNull(manager.state.value.completedBanner)
            assertEquals(cancelsAfterStop, alarms.cancelCount)
            assertTrue(
                app.repo.snapshot.value.focusSessions
                    .isEmpty(),
            )
        }

    @Test
    fun finishReceiverUsesGoAsyncToCompletePomodoro() {
        app.focusTimer.start(
            taskId = "task-receiver",
            taskTitle = "Receiver completion",
            courseId = null,
            courseName = null,
            mode = FocusMode.POMODORO,
            workMinutes = 1,
        )

        // Backdate startedAtMs by 2 minutes so the active Pomodoro is finished
        @Suppress("UNCHECKED_CAST")
        val stateField =
            app.focusTimer.javaClass
                .getDeclaredField("_state")
                .apply { isAccessible = true }
        val stateFlow = stateField.get(app.focusTimer) as MutableStateFlow<FocusTimerUiState>
        val cur = stateFlow.value
        val active = requireNotNull(cur.active)
        stateFlow.value = cur.copy(active = active.copy(startedAtMs = active.startedAtMs - 2 * 60_000L))

        val receiver = FocusTimerFinishReceiver()
        val intent = Intent(app, FocusTimerFinishReceiver::class.java).setAction(FocusTimerFinishReceiver.ACTION_FOCUS_FINISHED)
        receiver.onReceive(app, intent)

        assertTrue("Receiver should use goAsync()", shadowOf(receiver).wentAsync())
        shadowOf(Looper.getMainLooper()).idle()

        val deadline = System.currentTimeMillis() + 2_000L
        while (app.focusTimer.state.value.active != null && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10L)
        }
        assertNull("Receiver should complete and clear active Pomodoro", app.focusTimer.state.value.active)
        val saved =
            app.repo.snapshot.value.focusSessions
                .filter { it.taskId == "task-receiver" }
        assertEquals(1, saved.size)
    }

    @Test
    fun alarmManagerSchedulerSupportsExactInexactFallbackAndCancel() {
        val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAm = shadowOf(am)
        shadowAm.scheduledAlarms.forEach { it.operation?.let(am::cancel) }
        val scheduler = AlarmManagerFocusAlarmScheduler(app)
        val triggerAt = System.currentTimeMillis() + 60_000L

        // Exact alarm permitted
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        scheduler.schedule(triggerAt)
        val exactAlarm = requireNotNull(shadowAm.nextScheduledAlarm)
        assertEquals(triggerAt, exactAlarm.triggerAtTime)
        assertTrue(exactAlarm.allowWhileIdle)

        // Exact alarm denied -> falls back to inexact allowWhileIdle
        val laterTriggerAt = triggerAt + 30_000L
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        scheduler.schedule(laterTriggerAt)
        val inexactAlarm = requireNotNull(shadowAm.nextScheduledAlarm)
        assertEquals(laterTriggerAt, inexactAlarm.triggerAtTime)
        assertTrue(inexactAlarm.allowWhileIdle)

        // Cancel clears the alarm
        scheduler.cancel()
        assertNull("Expected alarm to be cancelled", shadowAm.nextScheduledAlarm)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }
}
