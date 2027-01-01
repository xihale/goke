package app.goke.focus

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.focus.FocusPhase
import app.goke.core.focus.FocusTimerState
import app.goke.core.model.FocusMode
import app.goke.core.model.Source
import app.goke.core.util.IdGenerator
import app.goke.notify.BootReceiver
import app.goke.notify.Notifications
import app.goke.widget.FocusWidgetProvider
import app.goke.widget.WidgetKit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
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
import org.robolectric.util.ReflectionHelpers
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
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
        WidgetKit.asyncBroadcastDispatcher = Dispatchers.IO
        FocusWidgetProvider.onRefreshAllForTest = null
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
        assertFalse("Ticker must stay stopped when zero UI consumers are registered", manager.isTickerActive)

        val unregister = manager.registerUiConsumer(FocusTickCadence.SECOND)
        assertTrue("Ticker should be active while UI is foregrounded with a consumer", manager.isTickerActive)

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

        // Unregistering the last UI consumer suspends the ticker even while foregrounded
        unregister()
        assertFalse("Ticker must stop when all UI consumers unregister", manager.isTickerActive)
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

        val unregister = manager.registerUiConsumer(FocusTickCadence.SECOND)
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
        unregister()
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
        val unregister = manager.registerUiConsumer(FocusTickCadence.SECOND)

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
        unregister()
    }

    @Test
    fun minuteCadenceAlignsToBoundaryClampsFinalMinuteAndUpgradesToSecond() {
        val now = AtomicLong(3_000_000L)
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
                minuteTickIntervalMs = 60_000L,
            )

        manager.start(
            taskId = "task-cadence",
            taskTitle = "Cadence test",
            courseId = null,
            courseName = null,
            mode = FocusMode.POMODORO,
            workMinutes = 25,
        )
        assertFalse("Ticker must remain suspended with zero consumers", manager.isTickerActive)
        assertNull(manager.activeTickCadence)

        // Advance clock while zero consumers are registered -> nowMs stays stale until registration
        now.addAndGet(15_000L)
        assertEquals(3_000_000L, manager.nowMs.value)

        // Register minute consumer -> immediate refreshNow() and minute-aligned delay
        val unregisterMinute = manager.registerUiConsumer(FocusTickCadence.MINUTE)
        assertEquals("registerUiConsumer must refresh nowMs immediately", 3_015_000L, manager.nowMs.value)
        assertTrue(manager.isTickerActive)
        assertEquals(FocusTickCadence.MINUTE, manager.activeTickCadence)

        val active = requireNotNull(manager.state.value.active)
        assertEquals(
            "Minute cadence should align to next minute boundary",
            45_000L,
            manager.nextTickDelayMs(active, 3_015_000L, FocusTickCadence.MINUTE),
        )
        val finishAt = requireNotNull(active.expectedFinishAtMs())
        assertEquals(
            "Final minute delay must clamp to expectedFinishAtMs",
            25_000L,
            manager.nextTickDelayMs(active, finishAt - 25_000L, FocusTickCadence.MINUTE),
        )

        // Upgrade to 1-second consumer -> ticks at 1-second cadence
        val unregisterSecond = manager.registerUiConsumer(FocusTickCadence.SECOND)
        assertEquals(FocusTickCadence.SECOND, manager.activeTickCadence)
        now.addAndGet(1_000L)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25))
        assertEquals("Upgraded SECOND consumer should advance nowMs on 1 Hz tick", now.get(), manager.nowMs.value)

        // Unregistering SECOND consumer downgrades back to MINUTE while pill remains visible
        unregisterSecond()
        assertEquals(FocusTickCadence.MINUTE, manager.activeTickCadence)
        assertTrue(manager.isTickerActive)

        // Unregistering MINUTE consumer suspends ticker completely (idempotent on repeat call)
        unregisterMinute()
        unregisterMinute()
        assertNull(manager.activeTickCadence)
        assertFalse(manager.isTickerActive)
    }

    @Test
    fun finishAlarmCompletesSessionWhileTickerIsStoppedWithZeroConsumers() =
        runBlocking {
            val now = AtomicLong(4_000_000L)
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
                taskId = "task-alarm-no-consumer",
                taskTitle = "Hidden pill alarm",
                courseId = null,
                courseName = null,
                mode = FocusMode.POMODORO,
                workMinutes = 5,
            )
            assertFalse("Ticker must remain stopped with zero consumers even when foregrounded", manager.isTickerActive)
            assertEquals(4_000_000L + 5 * 60_000L, alarms.activeAlarmAtMs)

            now.addAndGet(5 * 60_000L + 100L)
            manager.onFinishAlarm()

            assertNull("Active timer should clear on alarm completion", manager.state.value.active)
            assertNull("Completion alarm should cancel after completion", alarms.activeAlarmAtMs)
            val banner = manager.state.value.completedBanner
            assertNotNull("Completed banner should be populated", banner)
            assertEquals("task-alarm-no-consumer", banner?.taskId)
            assertEquals(5, banner?.focusedMinutes)
            val persisted =
                app.repo.snapshot.value.focusSessions
                    .filter { it.taskId == "task-alarm-no-consumer" }
            assertEquals(1, persisted.size)
            assertEquals(5, persisted.first().focusedMinutes)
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
            while (
                (
                    manager.state.value.active != null ||
                        app.repo.snapshot.value.focusSessions
                            .isEmpty()
                ) &&
                System.currentTimeMillis() < deadline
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
        val stateFlow = ReflectionHelpers.getField<MutableStateFlow<FocusTimerUiState>>(app.focusTimer, "_state")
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
        am.cancelAll()
        val scheduler = AlarmManagerFocusAlarmScheduler(app)
        val triggerAt = System.currentTimeMillis() + 60_000L

        // Exact alarm permitted
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        scheduler.schedule(triggerAt)
        val exactAlarm = requireNotNull(shadowAm.peekNextScheduledAlarm())
        assertEquals(triggerAt, exactAlarm.triggerAtMs)
        assertTrue(exactAlarm.isAllowWhileIdle)

        // Exact alarm denied -> falls back to inexact allowWhileIdle
        val laterTriggerAt = triggerAt + 30_000L
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        scheduler.schedule(laterTriggerAt)
        val inexactAlarm = requireNotNull(shadowAm.peekNextScheduledAlarm())
        assertEquals(laterTriggerAt, inexactAlarm.triggerAtMs)
        assertTrue(inexactAlarm.isAllowWhileIdle)

        // Cancel clears the alarm
        scheduler.cancel()
        assertNull("Expected alarm to be cancelled", shadowAm.peekNextScheduledAlarm())
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    @Test
    fun storePersistsStartPauseResumeClearAndHandlesCorruptJson() {
        val sp = app.getSharedPreferences("focus_timer_store_test", Context.MODE_PRIVATE)
        sp.edit().clear().commit()
        val store = FocusTimerStore(sp)
        val now = AtomicLong(30_000_000L)
        val alarms = FakeAlarmScheduler()
        val manager =
            FocusTimerManager(
                context = app,
                repo = app.repo,
                scope = newScope(),
                uiActive = MutableStateFlow(false),
                alarmScheduler = alarms,
                store = store,
                clock = now::get,
                ids = SequentialIds(),
            )

        assertNull(store.load())

        // Start persists active state, taskTitle, and courseName
        manager.start(
            taskId = "task-persist",
            taskTitle = "Operating Systems",
            courseId = "course-os",
            courseName = "CS301",
            mode = FocusMode.POMODORO,
            workMinutes = 25,
            breakMinutes = 5,
        )
        val started = requireNotNull(store.load())
        assertEquals("task-persist", started.taskId)
        assertEquals("Operating Systems", started.taskTitle)
        assertEquals("CS301", started.courseName)
        assertNull(started.pausedAtMs)
        assertEquals(0L, started.accumulatedPausedMs)

        // Pause persists pausedAtMs
        now.addAndGet(5 * 60_000L)
        manager.togglePauseResume()
        val paused = requireNotNull(store.load())
        assertEquals(now.get(), paused.pausedAtMs)

        // Resume persists accumulatedPausedMs and clears pausedAtMs
        now.addAndGet(2 * 60_000L)
        manager.togglePauseResume()
        val resumed = requireNotNull(store.load())
        assertNull(resumed.pausedAtMs)
        assertEquals(2 * 60_000L, resumed.accumulatedPausedMs)

        // Clear removes persisted state
        manager.cancelActive()
        assertNull(store.load())

        // Corrupt JSON is cleared gracefully and returns null
        sp.edit().putString(FocusTimerStore.KEY_ACTIVE_SESSION, "{not-valid-json").commit()
        assertNull(store.load())
        assertFalse(store.hasActive())
    }

    @Test
    fun restoreRecoversActiveSessionAndFinalizesOverduePomodoroOnce() =
        runBlocking {
            val sp = app.getSharedPreferences("focus_timer_restore_test", Context.MODE_PRIVATE)
            sp.edit().clear().commit()
            val store = FocusTimerStore(sp)
            val now = AtomicLong(40_000_000L)
            val alarms1 = FakeAlarmScheduler()
            val manager1 =
                FocusTimerManager(
                    context = app,
                    repo = app.repo,
                    scope = newScope(),
                    uiActive = MutableStateFlow(false),
                    alarmScheduler = alarms1,
                    store = store,
                    clock = now::get,
                    ids = SequentialIds(),
                )
            manager1.start(
                taskId = "task-restore-active",
                taskTitle = "Compiler Design",
                courseId = "c-comp",
                courseName = "Compilers",
                mode = FocusMode.POMODORO,
                workMinutes = 25,
            )

            // Simulate cold start with a fresh manager 10 minutes later (still active)
            now.addAndGet(10 * 60_000L)
            val alarms2 = FakeAlarmScheduler()
            val manager2 =
                FocusTimerManager(
                    context = app,
                    repo = app.repo,
                    scope = newScope(),
                    uiActive = MutableStateFlow(false),
                    alarmScheduler = alarms2,
                    store = store,
                    clock = now::get,
                    ids = SequentialIds(),
                )
            manager2.restore(allowStartForegroundService = false)
            assertEquals(
                "task-restore-active",
                manager2.state.value.active
                    ?.taskId,
            )
            assertEquals("Compiler Design", manager2.state.value.taskTitle)
            assertEquals("Compilers", manager2.state.value.courseName)
            assertEquals(40_000_000L + 25 * 60_000L, alarms2.activeAlarmAtMs)

            // Simulate another cold start after Pomodoro has expired (overdue)
            now.addAndGet(20 * 60_000L)
            val alarms3 = FakeAlarmScheduler()
            val scope3 = CoroutineScope(SupervisorJob() + Dispatchers.Default).also { scopes += it }
            val manager3 =
                FocusTimerManager(
                    context = app,
                    repo = app.repo,
                    scope = scope3,
                    uiActive = MutableStateFlow(false),
                    alarmScheduler = alarms3,
                    store = store,
                    clock = now::get,
                    ids = SequentialIds(),
                )
            // Concurrent restore calls must only persist once
            listOf(
                async(Dispatchers.Default) { manager3.restore(allowStartForegroundService = false) },
                async(Dispatchers.Default) { manager3.restore(allowStartForegroundService = false) },
            ).awaitAll()

            assertNull("Overdue Pomodoro must be cleared after restore", manager3.state.value.active)
            assertNull("Persisted store must be cleared after overdue completion", store.load())
            assertNull("Alarm must be cancelled after overdue completion", alarms3.activeAlarmAtMs)
            val sessions =
                app.repo.snapshot.value.focusSessions
                    .filter { it.taskId == "task-restore-active" }
            assertEquals("Overdue Pomodoro must persist exactly once", 1, sessions.size)
            assertEquals(25, sessions.single().focusedMinutes)
        }

    @Test
    fun coldStartFinishReceiverRestoresPersistedPomodoroSavesOnceAndPostsAlert() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancelAll()

        // Ensure in-memory state is empty (simulating process kill) while SharedPreferences holds an overdue Pomodoro
        app.focusTimer.cancelActive()
        val overdueStart = System.currentTimeMillis() - 3 * 60_000L
        FocusTimerStore(app).save(
            state =
                FocusTimerState(
                    taskId = "task-cold-alarm",
                    mode = FocusMode.POMODORO,
                    phase = FocusPhase.WORK,
                    workMinutes = 2,
                    startedAtMs = overdueStart,
                ),
            taskTitle = "Cold alarm task",
            courseName = null,
        )
        assertNull(app.focusTimer.state.value.active)

        val receiver = FocusTimerFinishReceiver()
        val intent = Intent(app, FocusTimerFinishReceiver::class.java).setAction(FocusTimerFinishReceiver.ACTION_FOCUS_FINISHED)
        receiver.onReceive(app, intent)

        assertTrue(shadowOf(receiver).wentAsync())
        val deadline = System.currentTimeMillis() + 3_000L
        while (app.repo.snapshot.value.focusSessions
                .none { it.taskId == "task-cold-alarm" } && System.currentTimeMillis() < deadline
        ) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10L)
        }
        shadowOf(Looper.getMainLooper()).idle()

        val saved =
            app.repo.snapshot.value.focusSessions
                .filter { it.taskId == "task-cold-alarm" }
        assertEquals(1, saved.size)
        assertEquals(2, saved.single().focusedMinutes)
        assertNull(FocusTimerStore(app).load())
        assertNotNull(
            "Expected completion alert notification",
            shadowOf(nm).getNotification(Notifications.NOTIFY_FOCUS_ALERT_ID),
        )
    }

    @Test
    fun bootReceiverRestoresActiveTimerReschedulesAlarmWithoutStartingFgsOnSdk35() {
        val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAm = shadowOf(am)
        am.cancelAll()

        app.focusTimer.cancelActive()
        shadowOf(app).clearStartedServices()

        val startedAt = System.currentTimeMillis() - 2 * 60_000L
        val expectedFinish = startedAt + 25 * 60_000L
        FocusTimerStore(app).save(
            state =
                FocusTimerState(
                    taskId = "task-boot-restore",
                    mode = FocusMode.POMODORO,
                    phase = FocusPhase.WORK,
                    workMinutes = 25,
                    startedAtMs = startedAt,
                ),
            taskTitle = "Reboot study",
            courseName = "Math",
        )

        val receiver = BootReceiver()
        receiver.onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertTrue(shadowOf(receiver).wentAsync())

        val deadline = System.currentTimeMillis() + 3_000L
        while (app.focusTimer.state.value.active == null && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10L)
        }
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(
            "task-boot-restore",
            app.focusTimer.state.value.active
                ?.taskId,
        )
        assertTrue(
            "BootReceiver must reschedule the Pomodoro completion alarm",
            shadowAm.scheduledAlarms.any { it.triggerAtMs == expectedFinish },
        )
        // On SDK 35 (Android 15), BootReceiver must not start FocusTimerService as a dataSync FGS
        var startedFocusService = false
        while (true) {
            val nextService = shadowOf(app).nextStartedService ?: break
            if (nextService.component?.className == FocusTimerService::class.java.name) {
                startedFocusService = true
            }
        }
        assertFalse("BootReceiver must not start FocusTimerService on Android 15+", startedFocusService)
    }

    @Test
    fun unlinkedQuickStartSessionPersistsEmptyTaskIdAndDiscardsUnderOneMinute() =
        runBlocking {
            val now = AtomicLong(10_000_000L)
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

            // 1. Short unlinked session (< 1 min) is discarded cleanly
            manager.start(
                taskId = "",
                taskTitle = app.getString(R.string.focus_quick_session_title),
                courseId = null,
                courseName = null,
                mode = FocusMode.POMODORO,
                workMinutes = 25,
            )
            now.addAndGet(45_000L)
            val discarded = manager.stopAndSave()
            assertNull(discarded)
            assertTrue(
                app.repo.snapshot.value
                    .live()
                    .focusSessions
                    .isEmpty(),
            )

            // 2. Unlinked session >= 1 min persists with non-null empty taskId
            manager.start(
                taskId = "",
                taskTitle = app.getString(R.string.focus_quick_session_title),
                courseId = null,
                courseName = null,
                mode = FocusMode.POMODORO,
                workMinutes = 25,
            )
            now.addAndGet(10 * 60_000L)
            val saved = manager.stopAndSave()
            assertNotNull(saved)
            assertEquals("", saved!!.taskId)
            assertEquals(10, saved.focusedMinutes)
            val persisted =
                app.repo.snapshot.value
                    .live()
                    .focusSessions
            assertEquals(1, persisted.size)
            assertEquals("", persisted.first().taskId)
            assertEquals(10, persisted.first().focusedMinutes)
        }

    @Test
    fun widgetRefreshesRunOffMainThreadCoalesceRapidTapsAndDoNotHoldCompletionLock() =
        runBlocking {
            val now = AtomicLong(50_000_000L)
            val alarms = FakeAlarmScheduler()
            val manager =
                FocusTimerManager(
                    context = app,
                    repo = app.repo,
                    scope = newScope(),
                    uiActive = MutableStateFlow(false),
                    alarmScheduler = alarms,
                    clock = now::get,
                    ids = SequentialIds(),
                )
            val completionLock = ReflectionHelpers.getField<Any>(manager, "completionLock")
            shadowOf(AppWidgetManager.getInstance(app)).createWidget(FocusWidgetProvider::class.java, R.layout.widget_focus)

            val executor = Executors.newSingleThreadExecutor()
            WidgetKit.asyncBroadcastDispatcher = executor.asCoroutineDispatcher()
            try {
                data class RefreshObservation(
                    val rescheduleTick: Boolean,
                    val onMainThread: Boolean,
                    val holdsCompletionLock: Boolean,
                )

                val observations = mutableListOf<RefreshObservation>()
                FocusWidgetProvider.onRefreshAllForTest = { rescheduleTick ->
                    synchronized(observations) {
                        observations +=
                            RefreshObservation(
                                rescheduleTick = rescheduleTick,
                                onMainThread = Looper.getMainLooper().isCurrentThread,
                                holdsCompletionLock = Thread.holdsLock(completionLock),
                            )
                    }
                }

                // 1. Gate the worker thread and perform 4 rapid interactive state changes
                val gate = CountDownLatch(1)
                executor.submit { gate.await(5, TimeUnit.SECONDS) }

                manager.start(
                    taskId = "t-rapid",
                    taskTitle = "Rapid taps",
                    courseId = null,
                    courseName = null,
                    mode = FocusMode.POMODORO,
                    workMinutes = 25,
                )
                now.addAndGet(10_000L)
                manager.togglePauseResume()
                now.addAndGet(10_000L)
                manager.togglePauseResume()
                manager.cancelActive()

                synchronized(observations) {
                    assertEquals("Interactive focus taps must not refresh widgets synchronously on main thread", 0, observations.size)
                }

                gate.countDown()
                manager.awaitPendingWidgetRefresh()

                synchronized(observations) {
                    assertEquals("4 rapid overlapping taps should coalesce into a single refresh", 1, observations.size)
                    val obs = observations.single()
                    assertFalse("FocusTimerManager widget refresh must pass rescheduleTick = false", obs.rescheduleTick)
                    assertFalse("FocusTimerManager widget refresh must run off main thread", obs.onMainThread)
                    assertFalse("completionLock must not be held during widget refresh", obs.holdsCompletionLock)
                    observations.clear()
                }

                // 2. stopAndSave refreshes off main thread and outside completionLock
                manager.start(
                    taskId = "t-stop",
                    taskTitle = "Stop test",
                    courseId = null,
                    courseName = null,
                    mode = FocusMode.POMODORO,
                    workMinutes = 25,
                )
                manager.awaitPendingWidgetRefresh()
                synchronized(observations) { observations.clear() }

                now.addAndGet(2 * 60_000L)
                manager.stopAndSave()
                manager.awaitPendingWidgetRefresh()

                synchronized(observations) {
                    assertEquals(1, observations.size)
                    val obs = observations.single()
                    assertFalse(obs.rescheduleTick)
                    assertFalse(obs.onMainThread)
                    assertFalse(obs.holdsCompletionLock)
                    observations.clear()
                }

                // 3. handlePomodoroFinished (via onFinishAlarm) refreshes off main thread and outside completionLock
                manager.start(
                    taskId = "t-finish",
                    taskTitle = "Finish test",
                    courseId = null,
                    courseName = null,
                    mode = FocusMode.POMODORO,
                    workMinutes = 1,
                )
                manager.awaitPendingWidgetRefresh()
                synchronized(observations) { observations.clear() }

                now.addAndGet(2 * 60_000L)
                manager.onFinishAlarm()
                manager.awaitPendingWidgetRefresh()

                synchronized(observations) {
                    assertEquals(1, observations.size)
                    val obs = observations.single()
                    assertFalse(obs.rescheduleTick)
                    assertFalse(obs.onMainThread)
                    assertFalse(obs.holdsCompletionLock)
                }
            } finally {
                executor.shutdownNow()
            }
        }

    @Test
    fun legacyPersistedFocusTimerJsonDeserializesWithBackwardCompatibleDefaults() {
        val sp = app.getSharedPreferences("focus_timer_legacy_compat", Context.MODE_PRIVATE)
        sp.edit().clear().commit()
        val legacyJson =
            """{"taskId":"t-legacy","mode":"POMODORO","phase":"WORK","workMinutes":45,"breakMinutes":10,"startedAtMs":1700000000000,"taskTitle":"Legacy Task"}"""
        sp.edit().putString(FocusTimerStore.KEY_ACTIVE_SESSION, legacyJson).commit()

        val store = FocusTimerStore(sp)
        val loaded = store.load()
        assertNotNull("Legacy PersistedFocusTimer JSON must deserialize cleanly", loaded)
        val timer = loaded!!.toTimerState()
        assertEquals("t-legacy", timer.taskId)
        assertEquals(45, timer.workMinutes)
        assertEquals(10, timer.breakMinutes)
        assertEquals(FocusTimerState.DEFAULT_LONG_BREAK_MINUTES, timer.longBreakMinutes)
        assertEquals(FocusTimerState.DEFAULT_LONG_BREAK_INTERVAL, timer.longBreakInterval)
        assertEquals(0, timer.completedPomodorosInCycle)
        assertFalse(timer.autoStartBreak)
        assertFalse(timer.autoStartNextWork)
    }

    @Test
    fun manualBannerActionsPreserveCustomWorkMinutesAndCycleStateThroughLongBreak() =
        runBlocking {
            val now = AtomicLong(20_000_000L)
            val alarms = FakeAlarmScheduler()
            val manager =
                FocusTimerManager(
                    context = app,
                    repo = app.repo,
                    scope = newScope(),
                    alarmScheduler = alarms,
                    clock = now::get,
                    ids = SequentialIds(),
                )

            manager.start(
                taskId = "t-manual",
                taskTitle = "Custom study",
                courseId = null,
                courseName = null,
                mode = FocusMode.POMODORO,
                workMinutes = 45,
                breakMinutes = 10,
                longBreakMinutes = 20,
                longBreakInterval = 2,
                autoStartBreak = false,
                autoStartNextWork = false,
            )

            // Work #1 finishes -> banner offers 10m short break and preserves 45m work
            now.addAndGet(45 * 60_000L)
            manager.onFinishAlarm()
            val banner1 = manager.state.value.completedBanner
            assertNotNull(banner1)
            assertFalse(banner1!!.fromBreak)
            assertEquals(45, banner1.workMinutes)
            assertEquals(FocusPhase.BREAK, banner1.nextPhase)
            assertEquals(10, banner1.nextBreakMinutes)
            assertEquals(1, banner1.completedPomodorosInCycle)

            // Start short break from banner -> preserves workMinutes=45 and cycle=1
            manager.startBreakFromBanner()
            val shortBreak = manager.state.value.active
            assertNotNull(shortBreak)
            assertEquals(FocusPhase.BREAK, shortBreak!!.phase)
            assertEquals(45, shortBreak.workMinutes)
            assertEquals(10, shortBreak.breakMinutes)
            assertEquals(20, shortBreak.longBreakMinutes)
            assertEquals(1, shortBreak.completedPomodorosInCycle)

            // Short break finishes -> banner offers next 45m work session
            now.addAndGet(10 * 60_000L)
            manager.onFinishAlarm()
            val breakBanner = manager.state.value.completedBanner
            assertNotNull(breakBanner)
            assertTrue(breakBanner!!.fromBreak)
            assertFalse(breakBanner.fromLongBreak)
            assertEquals(45, breakBanner.workMinutes)
            assertEquals(1, breakBanner.completedPomodorosInCycle)

            // Start next work from banner -> preserves 45m work and cycle=1
            manager.startNextWorkFromBanner()
            val work2 = manager.state.value.active
            assertNotNull(work2)
            assertEquals(FocusPhase.WORK, work2!!.phase)
            assertEquals(45, work2.workMinutes)
            assertEquals(1, work2.completedPomodorosInCycle)

            // Work #2 finishes -> hits interval=2 -> banner offers 20m LONG_BREAK
            now.addAndGet(45 * 60_000L)
            manager.onFinishAlarm()
            val banner2 = manager.state.value.completedBanner
            assertNotNull(banner2)
            assertEquals(FocusPhase.LONG_BREAK, banner2!!.nextPhase)
            assertEquals(20, banner2.nextBreakMinutes)
            assertEquals(2, banner2.completedPomodorosInCycle)

            manager.startBreakFromBanner()
            val longBreak = manager.state.value.active
            assertNotNull(longBreak)
            assertEquals(FocusPhase.LONG_BREAK, longBreak!!.phase)
            assertEquals(45, longBreak.workMinutes)
            assertEquals(20 * 60_000L, longBreak.targetDurationMs)

            // Long break finishes -> resets cycle counter to 0 on next work
            now.addAndGet(20 * 60_000L)
            manager.onFinishAlarm()
            val longBreakBanner = manager.state.value.completedBanner
            assertNotNull(longBreakBanner)
            assertTrue(longBreakBanner!!.fromBreak)
            assertTrue(longBreakBanner.fromLongBreak)
            assertEquals(0, longBreakBanner.completedPomodorosInCycle)

            manager.startNextWorkFromBanner()
            val work3 = manager.state.value.active
            assertNotNull(work3)
            assertEquals(FocusPhase.WORK, work3!!.phase)
            assertEquals(45, work3.workMinutes)
            assertEquals(0, work3.completedPomodorosInCycle)
        }

    @Test
    fun autoCycleTransitionsThroughShortAndLongBreaksAndSchedulesNextAlarm() =
        runBlocking {
            val now = AtomicLong(30_000_000L)
            val alarms = FakeAlarmScheduler()
            val sp = app.getSharedPreferences("focus_timer_auto_cycle", Context.MODE_PRIVATE)
            sp.edit().clear().commit()
            val store = FocusTimerStore(sp)
            val manager =
                FocusTimerManager(
                    context = app,
                    repo = app.repo,
                    scope = newScope(),
                    alarmScheduler = alarms,
                    store = store,
                    clock = now::get,
                    ids = SequentialIds(),
                )

            manager.start(
                taskId = "t-auto",
                taskTitle = "Auto block",
                courseId = null,
                courseName = null,
                mode = FocusMode.POMODORO,
                workMinutes = 50,
                breakMinutes = 10,
                longBreakMinutes = 20,
                longBreakInterval = 2,
                autoStartBreak = true,
                autoStartNextWork = true,
            )

            // Work #1 finishes -> persists 1 session, auto-starts 10m BREAK, schedules break alarm
            now.addAndGet(50 * 60_000L)
            manager.onFinishAlarm()
            val afterWork1 = manager.state.value.active
            assertNotNull(afterWork1)
            assertEquals(FocusPhase.BREAK, afterWork1!!.phase)
            assertEquals(1, afterWork1.completedPomodorosInCycle)
            assertEquals(now.get() + 10 * 60_000L, alarms.activeAlarmAtMs)
            assertEquals(
                1,
                app.repo.snapshot.value.focusSessions
                    .count { it.taskId == "t-auto" },
            )

            // Short break finishes -> auto-starts Work #2 (50m)
            now.addAndGet(10 * 60_000L)
            manager.onFinishAlarm()
            val afterBreak1 = manager.state.value.active
            assertNotNull(afterBreak1)
            assertEquals(FocusPhase.WORK, afterBreak1!!.phase)
            assertEquals(1, afterBreak1.completedPomodorosInCycle)
            assertEquals(50, afterBreak1.workMinutes)
            assertEquals(now.get() + 50 * 60_000L, alarms.activeAlarmAtMs)

            // Work #2 finishes -> persists 2nd session, auto-starts 20m LONG_BREAK
            now.addAndGet(50 * 60_000L)
            manager.onFinishAlarm()
            val afterWork2 = manager.state.value.active
            assertNotNull(afterWork2)
            assertEquals(FocusPhase.LONG_BREAK, afterWork2!!.phase)
            assertEquals(2, afterWork2.completedPomodorosInCycle)
            assertEquals(now.get() + 20 * 60_000L, alarms.activeAlarmAtMs)
            assertEquals(
                2,
                app.repo.snapshot.value.focusSessions
                    .count { it.taskId == "t-auto" },
            )

            // Long break finishes -> resets cycle to 0 and auto-starts Work #3
            now.addAndGet(20 * 60_000L)
            manager.onFinishAlarm()
            val afterLongBreak = manager.state.value.active
            assertNotNull(afterLongBreak)
            assertEquals(FocusPhase.WORK, afterLongBreak!!.phase)
            assertEquals(0, afterLongBreak.completedPomodorosInCycle)
            assertEquals(now.get() + 50 * 60_000L, alarms.activeAlarmAtMs)
            assertEquals(
                2,
                app.repo.snapshot.value.focusSessions
                    .count { it.taskId == "t-auto" },
            )
        }

    @Test
    fun overdueRestoreOrFinishAlarmDoesNotAutoStartOrFabricateSessions() =
        runBlocking {
            val start = 40_000_000L
            val now = AtomicLong(start + 120 * 60_000L) // 2 hours later (95 min overdue)
            val alarms = FakeAlarmScheduler()
            val sp = app.getSharedPreferences("focus_timer_overdue_guard", Context.MODE_PRIVATE)
            sp.edit().clear().commit()
            val store = FocusTimerStore(sp)
            store.save(
                FocusTimerState(
                    taskId = "t-overdue-auto",
                    mode = FocusMode.POMODORO,
                    phase = FocusPhase.WORK,
                    workMinutes = 25,
                    breakMinutes = 5,
                    longBreakMinutes = 15,
                    longBreakInterval = 2,
                    autoStartBreak = true,
                    autoStartNextWork = true,
                    startedAtMs = start,
                ),
                taskTitle = "Overdue session",
                courseName = null,
            )

            val manager =
                FocusTimerManager(
                    context = app,
                    repo = app.repo,
                    scope = newScope(),
                    alarmScheduler = alarms,
                    store = store,
                    clock = now::get,
                    ids = SequentialIds(),
                )

            manager.onFinishAlarm()

            val sessions =
                app.repo.snapshot.value.focusSessions
                    .filter { it.taskId == "t-overdue-auto" }
            assertEquals("Must save exactly the single completed work session", 1, sessions.size)
            assertEquals(25, sessions.single().focusedMinutes)
            assertNull("Must not auto-start a new phase when waking up long overdue", manager.state.value.active)
            assertNotNull("Should surface completion banner for manual continuation", manager.state.value.completedBanner)
            assertNull("No new alarm should be scheduled after overdue finalization", alarms.activeAlarmAtMs)
        }

    @Test
    fun skipBreakTransitionsShortAndLongBreaksToWorkPreservingCycleAndUpdatingDependents() =
        runBlocking {
            val now = AtomicLong(60_000_000L)
            val alarms = FakeAlarmScheduler()
            val sp = app.getSharedPreferences("focus_timer_skip_break", Context.MODE_PRIVATE)
            sp.edit().clear().commit()
            val store = FocusTimerStore(sp)
            val syncedAudioStates = mutableListOf<FocusTimerState?>()
            val ambientAudio =
                object : FocusAmbientAudio by NoOpFocusAmbientAudio {
                    override fun syncTimerState(active: FocusTimerState?) {
                        syncedAudioStates += active
                    }
                }
            val manager =
                FocusTimerManager(
                    context = app,
                    repo = app.repo,
                    scope = newScope(),
                    uiActive = MutableStateFlow(true),
                    alarmScheduler = alarms,
                    store = store,
                    clock = now::get,
                    ids = SequentialIds(),
                    ambientAudio = ambientAudio,
                )

            // Idle -> skipBreak is a no-op
            assertFalse(manager.skipBreak())

            // Active WORK -> skipBreak is a no-op
            manager.start(
                taskId = "t-skip-break",
                taskTitle = "Skip break study",
                courseId = null,
                courseName = null,
                mode = FocusMode.POMODORO,
                workMinutes = 25,
                breakMinutes = 5,
                longBreakMinutes = 15,
                longBreakInterval = 4,
                phase = FocusPhase.WORK,
                completedPomodorosInCycle = 1,
            )
            assertFalse(manager.skipBreak())
            assertEquals(
                FocusPhase.WORK,
                manager.state.value.active
                    ?.phase,
            )

            // 1. Short break (paused) -> skipBreak transitions to running WORK, preserves cycle count=2
            manager.start(
                taskId = "t-skip-break",
                taskTitle = "Skip break study",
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
            now.addAndGet(60_000L)
            manager.togglePauseResume()
            assertFalse(requireNotNull(manager.state.value.active).isRunning)
            syncedAudioStates.clear()
            shadowOf(app).clearStartedServices()

            now.addAndGet(30_000L)
            assertTrue(manager.skipBreak())
            val afterShortSkip = requireNotNull(manager.state.value.active)
            assertEquals(FocusPhase.WORK, afterShortSkip.phase)
            assertTrue(afterShortSkip.isRunning)
            assertEquals(2, afterShortSkip.completedPomodorosInCycle)
            assertEquals(now.get(), afterShortSkip.startedAtMs)
            assertEquals(now.get() + 25 * 60_000L, alarms.activeAlarmAtMs)
            assertEquals(FocusPhase.WORK, store.load()?.phase)
            assertEquals(2, store.load()?.completedPomodorosInCycle)
            assertEquals(listOf(afterShortSkip), syncedAudioStates)
            assertTrue(
                "skipBreak must update FocusTimerService",
                shadowOf(app).nextStartedService?.action == FocusTimerService.ACTION_START_OR_UPDATE,
            )
            assertTrue(
                "skipBreak must not persist a FocusSession",
                app.repo.snapshot.value.focusSessions
                    .isEmpty(),
            )

            // 2. Long break -> skipBreak transitions to WORK and resets completedPomodorosInCycle to 0
            manager.start(
                taskId = "t-skip-break",
                taskTitle = "Skip break study",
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
            now.addAndGet(120_000L)
            assertTrue(manager.skipBreak())
            val afterLongSkip = requireNotNull(manager.state.value.active)
            assertEquals(FocusPhase.WORK, afterLongSkip.phase)
            assertTrue(afterLongSkip.isRunning)
            assertEquals(0, afterLongSkip.completedPomodorosInCycle)
            assertEquals(now.get() + 25 * 60_000L, alarms.activeAlarmAtMs)
            assertEquals(0, store.load()?.completedPomodorosInCycle)
            assertTrue(
                "skipBreak must not persist a FocusSession",
                app.repo.snapshot.value.focusSessions
                    .isEmpty(),
            )
            manager.awaitPendingWidgetRefresh()
        }

    @Test
    fun pausedTimerStopsServicePostsRegularNotificationAndDoesNotRestartOnUiActiveOrRestore() =
        runBlocking {
            shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
            val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancelAll()

            val sp = app.getSharedPreferences("focus_timer_paused_demote", Context.MODE_PRIVATE)
            sp.edit().clear().commit()
            val store = FocusTimerStore(sp)
            val now = AtomicLong(70_000_000L)
            val uiActive = MutableStateFlow(true)
            val alarms = FakeAlarmScheduler()
            val manager =
                FocusTimerManager(
                    context = app,
                    repo = app.repo,
                    scope = newScope(),
                    uiActive = uiActive,
                    alarmScheduler = alarms,
                    store = store,
                    clock = now::get,
                    ids = SequentialIds(),
                )

            manager.start(
                taskId = "task-pause-mgr",
                taskTitle = "Database Systems",
                courseId = null,
                courseName = null,
                mode = FocusMode.POMODORO,
                workMinutes = 25,
            )
            shadowOf(app).clearStartedServices()

            // 1. Pause stops FocusTimerService and posts regular paused notification without starting FGS
            now.addAndGet(60_000L)
            manager.togglePauseResume()
            assertFalse(requireNotNull(manager.state.value.active).isRunning)
            assertNull(
                "Pausing must not start FocusTimerService",
                shadowOf(app).nextStartedService,
            )
            assertEquals(
                "Pausing must stop FocusTimerService",
                FocusTimerService::class.java.name,
                shadowOf(app).nextStoppedService?.component?.className,
            )
            assertNotNull(
                "Pausing must post a regular paused notification",
                shadowOf(nm).getNotification(Notifications.NOTIFY_FOCUS_TIMER_ID),
            )

            // 2. Returning to foreground (uiActive false -> true) with paused timer must NOT start FGS
            shadowOf(app).clearStartedServices()
            uiActive.value = false
            uiActive.value = true
            assertNull(
                "uiActive foreground return with a paused timer must not start FocusTimerService",
                shadowOf(app).nextStartedService,
            )

            // 3. Restoring a paused timer with allowStartForegroundService = true must NOT start FGS
            shadowOf(app).clearStartedServices()
            val restoredManager =
                FocusTimerManager(
                    context = app,
                    repo = app.repo,
                    scope = newScope(),
                    uiActive = MutableStateFlow(false),
                    alarmScheduler = FakeAlarmScheduler(),
                    store = store,
                    clock = now::get,
                    ids = SequentialIds(),
                )
            restoredManager.restore(allowStartForegroundService = true)
            assertFalse(requireNotNull(restoredManager.state.value.active).isRunning)
            assertNull(
                "restore() with a paused timer must not start FocusTimerService",
                shadowOf(app).nextStartedService,
            )
            assertNotNull(
                "restore() with a paused timer must keep the regular paused notification",
                shadowOf(nm).getNotification(Notifications.NOTIFY_FOCUS_TIMER_ID),
            )
            manager.awaitPendingWidgetRefresh()
            restoredManager.awaitPendingWidgetRefresh()
        }
}
