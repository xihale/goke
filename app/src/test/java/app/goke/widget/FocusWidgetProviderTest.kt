package app.goke.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.Looper
import android.util.SizeF
import android.view.View
import android.widget.Chronometer
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.goke.DeepLink
import app.goke.DeepLinks
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.focus.FocusPhase
import app.goke.core.focus.FocusTimerState
import app.goke.core.model.FocusMode
import app.goke.core.model.FocusSession
import app.goke.core.model.FocusSessionStatus
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.focus.FocusTimerUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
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
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class FocusWidgetProviderTest {
    private val app: SmokeTestApp get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        runBlocking {
            app.repo.load()
            val snap = app.repo.snapshot.value
            val removals = snap.focusSessions.map { Change.Remove(it) }
            if (removals.isNotEmpty()) {
                app.repo.commit(
                    ChangeSet("clear-focus-widget-${System.nanoTime()}", "test-clear", Source.MANUAL, 1_000L, removals),
                    record = false,
                )
            }
        }
        app.focusTimer.cancelActive()
        app.focusTimer.dismissBanner()
        WidgetKit.asyncBroadcastDispatcher = Dispatchers.Unconfined
    }

    @After
    fun tearDown() {
        app.focusTimer.cancelActive()
        app.focusTimer.dismissBanner()
        WidgetKit.asyncBroadcastDispatcher = Dispatchers.IO
        WidgetKit.onAsyncBroadcastFinishedForTest = null
        FocusWidgetProvider.onComputeTodayTotalsForTest = null
        FocusWidgetProvider.onRefreshAllForTest = null
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun renderWidget(
        shotName: String?,
        rv: RemoteViews,
        widthDp: Int,
        heightDp: Int,
    ): View {
        val density = app.resources.displayMetrics.density
        val wPx = (widthDp * density).toInt()
        val hPx = (heightDp * density).toInt()
        val host = FrameLayout(app)
        val view = rv.apply(app, host)
        host.addView(view, FrameLayout.LayoutParams(wPx, hPx))
        host.measure(
            View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(hPx, View.MeasureSpec.EXACTLY),
        )
        host.layout(0, 0, wPx, hPx)
        if (shotName != null) {
            val bmp = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            host.draw(canvas)
            val dir = File("build/shots").apply { mkdirs() }
            File(dir, "$shotName.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return view
    }

    @Test
    fun idleWidgetRendersDailyFocusTotalsAndEmptyState() {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.of(2026, 9, 14)
        val nowWallMs =
            today
                .atTime(15, 0)
                .atZone(zone)
                .toInstant()
                .toEpochMilli()
        val yesterdayMs =
            today
                .minusDays(1)
                .atTime(20, 0)
                .atZone(zone)
                .toInstant()
                .toEpochMilli()

        val emptyRv =
            FocusWidgetProvider.build(
                ctx = app,
                snap = Snapshot(),
                st = Settings(),
                uiState = FocusTimerUiState(),
                nowWallMs = nowWallMs,
                nowElapsedRealtimeMs = 50_000L,
                size = WidgetKit.sizeClassFor(220, 90),
            )
        val emptyView = renderWidget(null, emptyRv, 220, 90)
        assertEquals(View.VISIBLE, emptyView.findViewById<View>(R.id.focus_time_text).visibility)
        assertEquals(View.GONE, emptyView.findViewById<View>(R.id.focus_chronometer).visibility)
        assertEquals(View.VISIBLE, emptyView.findViewById<View>(R.id.focus_action_start).visibility)
        assertEquals(View.GONE, emptyView.findViewById<View>(R.id.focus_active_controls).visibility)
        assertEquals(app.getString(R.string.focus_minutes_short, 0), emptyView.findViewById<TextView>(R.id.focus_time_text).text.toString())
        assertEquals(app.getString(R.string.widget_focus_today_empty), emptyView.findViewById<TextView>(R.id.focus_subtitle).text.toString())

        val sessions =
            listOf(
                FocusSession(
                    id = "fs-1",
                    taskId = "t-1",
                    mode = FocusMode.POMODORO,
                    startedAt = nowWallMs - 3_600_000L,
                    endedAt = nowWallMs - 2_100_000L,
                    focusedMinutes = 25,
                    status = FocusSessionStatus.COMPLETED,
                ),
                FocusSession(
                    id = "fs-2",
                    taskId = "",
                    mode = FocusMode.POMODORO,
                    startedAt = nowWallMs - 1_500_000L,
                    endedAt = nowWallMs - 300_000L,
                    focusedMinutes = 20,
                    status = FocusSessionStatus.COMPLETED,
                ),
                FocusSession(
                    id = "fs-yesterday",
                    taskId = "t-1",
                    mode = FocusMode.POMODORO,
                    startedAt = yesterdayMs,
                    endedAt = yesterdayMs + 1_800_000L,
                    focusedMinutes = 30,
                    status = FocusSessionStatus.COMPLETED,
                ),
            )
        val snap = Snapshot(focusSessions = sessions)
        val populatedRv =
            FocusWidgetProvider.build(
                ctx = app,
                snap = snap,
                st = Settings(),
                uiState = FocusTimerUiState(),
                nowWallMs = nowWallMs,
                nowElapsedRealtimeMs = 50_000L,
                size = WidgetKit.sizeClassFor(260, 96),
            )
        val view = renderWidget("widget_focus_idle", populatedRv, 260, 96)
        assertEquals(app.getString(R.string.focus_minutes_short, 45), view.findViewById<TextView>(R.id.focus_time_text).text.toString())
        assertEquals(
            app.getString(R.string.widget_focus_today_summary, 2, 45),
            view.findViewById<TextView>(R.id.focus_subtitle).text.toString(),
        )
    }

    @Test
    fun runningPomodoroConvertsExpectedFinishAtMsToElapsedRealtimeChronometerBase() {
        val nowWallMs = 1_700_000_000_000L
        val nowElapsedMs = 820_000L
        val active =
            FocusTimerState(
                taskId = "",
                mode = FocusMode.POMODORO,
                phase = FocusPhase.WORK,
                workMinutes = 25,
                breakMinutes = 5,
                startedAtMs = nowWallMs - 5 * 60_000L, // 20 min remaining
            )
        val expectedBase = nowElapsedMs + 20 * 60_000L
        assertEquals(expectedBase, FocusWidgetProvider.chronometerBaseElapsedRealtime(active, nowWallMs, nowElapsedMs))

        val liveElapsedMs = android.os.SystemClock.elapsedRealtime()
        val liveExpectedBase = liveElapsedMs + 20 * 60_000L
        val rv =
            FocusWidgetProvider.build(
                ctx = app,
                snap = Snapshot(),
                st = Settings(),
                uiState = FocusTimerUiState(active = active, taskTitle = "自由专注"),
                nowWallMs = nowWallMs,
                nowElapsedRealtimeMs = liveElapsedMs,
                size = WidgetKit.sizeClassFor(260, 96),
            )
        val view = renderWidget("widget_focus_running", rv, 260, 96)
        val chrono = view.findViewById<Chronometer>(R.id.focus_chronometer)
        assertEquals(View.VISIBLE, chrono.visibility)
        assertEquals(View.GONE, view.findViewById<View>(R.id.focus_time_text).visibility)
        assertEquals(liveExpectedBase, chrono.base)
        assertTrue(chrono.isCountDown)
        assertEquals(View.GONE, view.findViewById<View>(R.id.focus_action_start).visibility)
        assertEquals(View.VISIBLE, view.findViewById<View>(R.id.focus_active_controls).visibility)
        assertEquals(app.getString(R.string.focus_phase_work), view.findViewById<TextView>(R.id.focus_status).text.toString())

        // Stopwatch mode uses count-up chronometer base = nowElapsed - elapsed
        val stopwatch = active.copy(mode = FocusMode.STOPWATCH)
        val expectedStopwatchBase = nowElapsedMs - 5 * 60_000L
        assertEquals(expectedStopwatchBase, FocusWidgetProvider.chronometerBaseElapsedRealtime(stopwatch, nowWallMs, nowElapsedMs))

        // Long break phase shows dedicated long-break label
        val longBreak =
            active.copy(
                phase = FocusPhase.LONG_BREAK,
                longBreakMinutes = 20,
            )
        val longBreakRv =
            FocusWidgetProvider.build(
                ctx = app,
                snap = Snapshot(),
                st = Settings(),
                uiState = FocusTimerUiState(active = longBreak, taskTitle = "数据结构实验"),
                nowWallMs = nowWallMs,
                nowElapsedRealtimeMs = nowElapsedMs,
                size = WidgetKit.sizeClassFor(260, 96),
            )
        val longBreakView = renderWidget("widget_focus_long_break", longBreakRv, 260, 96)
        assertEquals(
            app.getString(R.string.focus_phase_long_break),
            longBreakView.findViewById<TextView>(R.id.focus_status).text.toString(),
        )
    }

    @Test
    fun pausedSessionRendersStaticRemainingTimeAndCompactLayout() {
        val nowWallMs = 1_700_000_000_000L
        val nowElapsedMs = 500_000L
        val paused =
            FocusTimerState(
                taskId = "t-math",
                mode = FocusMode.POMODORO,
                phase = FocusPhase.WORK,
                workMinutes = 25,
                breakMinutes = 5,
                startedAtMs = nowWallMs - 10 * 60_000L,
                pausedAtMs = nowWallMs - 2 * 60_000L, // 8m elapsed -> 17:00 remaining
            )
        assertNull(FocusWidgetProvider.chronometerBaseElapsedRealtime(paused, nowWallMs, nowElapsedMs))

        val rv =
            FocusWidgetProvider.build(
                ctx = app,
                snap = Snapshot(),
                st = Settings(),
                uiState = FocusTimerUiState(active = paused, taskTitle = "高等数学复习"),
                nowWallMs = nowWallMs,
                nowElapsedRealtimeMs = nowElapsedMs,
                size = WidgetKit.sizeClassFor(260, 96),
            )
        val view = renderWidget("widget_focus_paused", rv, 260, 96)
        assertEquals(View.GONE, view.findViewById<View>(R.id.focus_chronometer).visibility)
        assertEquals(View.VISIBLE, view.findViewById<View>(R.id.focus_time_text).visibility)
        assertEquals("17:00", view.findViewById<TextView>(R.id.focus_time_text).text.toString())
        assertEquals(app.getString(R.string.focus_pause), view.findViewById<TextView>(R.id.focus_status).text.toString())
        assertEquals("高等数学复习", view.findViewById<TextView>(R.id.focus_subtitle).text.toString())

        // Compact 1x1 layout also inflates cleanly
        val compactRv =
            FocusWidgetProvider.build(
                ctx = app,
                snap = Snapshot(),
                st = Settings(),
                uiState = FocusTimerUiState(active = paused, taskTitle = "高等数学复习"),
                nowWallMs = nowWallMs,
                nowElapsedRealtimeMs = nowElapsedMs,
                size = WidgetKit.sizeClassFor(88, 88),
            )
        val compactView = renderWidget("widget_focus_compact", compactRv, 88, 88)
        assertEquals("17:00", compactView.findViewById<TextView>(R.id.focus_time_text).text.toString())
        assertEquals(View.GONE, compactView.findViewById<View>(R.id.focus_subtitle).visibility)
    }

    @Test
    fun broadcastActionsStartPauseResumeAndStopFocusSession() {
        val receiver = WidgetActionReceiver()

        fun sendAction(action: String) {
            val latch = CountDownLatch(1)
            WidgetKit.onAsyncBroadcastFinishedForTest = { _ -> latch.countDown() }
            receiver.onReceive(app, Intent(app, WidgetActionReceiver::class.java).setAction(action))
            assertTrue("Broadcast $action timed out", latch.await(5, TimeUnit.SECONDS))
            WidgetKit.onAsyncBroadcastFinishedForTest = null
        }

        // 1. Start quick unlinked Pomodoro
        sendAction(FocusWidgetProvider.ACTION_START)
        val started = app.focusTimer.state.value.active
        assertNotNull(started)
        assertEquals("", started!!.taskId)
        assertEquals(FocusMode.POMODORO, started.mode)
        assertTrue(started.isRunning)
        assertEquals(app.getString(R.string.focus_quick_session_title), app.focusTimer.state.value.taskTitle)

        // 2. Pause
        sendAction(FocusWidgetProvider.ACTION_TOGGLE_PAUSE)
        assertFalse(
            app.focusTimer.state.value.active!!
                .isRunning,
        )

        // 3. Resume
        sendAction(FocusWidgetProvider.ACTION_TOGGLE_PAUSE)
        assertTrue(
            app.focusTimer.state.value.active!!
                .isRunning,
        )

        // 4. Stop (< 1m session is discarded cleanly without polluting focusSessions)
        sendAction(FocusWidgetProvider.ACTION_STOP)
        assertNull(app.focusTimer.state.value.active)
        assertTrue(
            app.repo.snapshot.value
                .live()
                .focusSessions
                .isEmpty(),
        )
    }

    @Test
    fun buttonPendingIntentsTargetWidgetActionReceiverAndExportedProviderIgnoresCustomActions() {
        val shadowApp = shadowOf(app)
        val idleRv =
            FocusWidgetProvider.build(
                ctx = app,
                snap = Snapshot(),
                st = Settings(),
                uiState = FocusTimerUiState(),
                size = WidgetKit.sizeClassFor(260, 96),
            )
        val idleView = renderWidget(null, idleRv, 260, 96)

        shadowApp.clearBroadcastIntents()
        idleView.findViewById<View>(R.id.focus_action_start).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val startIntent = shadowApp.broadcastIntents.firstOrNull { it.action == FocusWidgetProvider.ACTION_START }
        assertNotNull("Expected start button to broadcast ACTION_START", startIntent)
        assertEquals(WidgetActionReceiver::class.java.name, startIntent?.component?.className)

        val active = app.focusTimer.state.value.active
        assertNotNull(active)
        val runningRv =
            FocusWidgetProvider.build(
                ctx = app,
                snap = Snapshot(),
                st = Settings(),
                uiState = FocusTimerUiState(active = active, taskTitle = "自由专注"),
                size = WidgetKit.sizeClassFor(260, 96),
            )
        val runningView = renderWidget(null, runningRv, 260, 96)

        shadowApp.clearBroadcastIntents()
        runningView.findViewById<View>(R.id.focus_action_toggle).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val pauseIntent = shadowApp.broadcastIntents.firstOrNull { it.action == FocusWidgetProvider.ACTION_TOGGLE_PAUSE }
        assertNotNull("Expected toggle button to broadcast ACTION_TOGGLE_PAUSE", pauseIntent)
        assertEquals(WidgetActionReceiver::class.java.name, pauseIntent?.component?.className)

        shadowApp.clearBroadcastIntents()
        runningView.findViewById<View>(R.id.focus_action_stop).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val stopIntent = shadowApp.broadcastIntents.firstOrNull { it.action == FocusWidgetProvider.ACTION_STOP }
        assertNotNull("Expected stop button to broadcast ACTION_STOP", stopIntent)
        assertEquals(WidgetActionReceiver::class.java.name, stopIntent?.component?.className)
        assertNull(app.focusTimer.state.value.active)

        // Exported FocusWidgetProvider ignores custom focus actions
        val provider = FocusWidgetProvider()
        provider.onReceive(app, Intent(app, FocusWidgetProvider::class.java).setAction(FocusWidgetProvider.ACTION_START))
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(app.focusTimer.state.value.active)
    }

    @Test
    fun widgetBodyTapOpensFocusTimerDeepLinkAndWidgetKitPlansFocusRefreshes() {
        val baseSnap = Snapshot()
        val nowMs = Instant.now().toEpochMilli()
        val withSession =
            baseSnap.copy(
                focusSessions =
                    listOf(
                        FocusSession(
                            id = "fs-plan-1",
                            taskId = "",
                            mode = FocusMode.POMODORO,
                            startedAt = nowMs - 600_000L,
                            endedAt = nowMs,
                            focusedMinutes = 10,
                        ),
                    ),
            )
        val baseSettings = Settings()

        // FocusSession change targets only FOCUS
        val sessionPlan = WidgetKit.planRefresh(baseSnap, withSession, baseSettings, baseSettings)
        assertEquals(setOf(WidgetKit.WidgetTarget.FOCUS), sessionPlan.targets)
        assertFalse(sessionPlan.rescheduleTick)

        // Theme scope toggle and custom seed color changes include FOCUS
        val themeScopePlan =
            WidgetKit.planRefresh(
                baseSnap,
                baseSnap,
                baseSettings,
                baseSettings.copy(themeScopeWidgets = !baseSettings.themeScopeWidgets),
            )
        assertTrue(WidgetKit.WidgetTarget.FOCUS in themeScopePlan.targets)

        val enabledSettings = baseSettings.copy(themeScopeWidgets = true, themeSource = ThemeSource.CUSTOM, seedColor = 0xFF2B6CB0.toInt())
        val seedPlan =
            WidgetKit.planRefresh(
                baseSnap,
                baseSnap,
                enabledSettings,
                enabledSettings.copy(seedColor = 0xFF1F7A6E.toInt()),
            )
        assertTrue(WidgetKit.WidgetTarget.FOCUS in seedPlan.targets)

        // Active time-aware widgets includes FOCUS when pinned (for midnight rollover)
        val mgr = AppWidgetManager.getInstance(app)
        shadowOf(mgr).createWidget(FocusWidgetProvider::class.java, R.layout.widget_focus)
        assertTrue(WidgetKit.WidgetTarget.FOCUS in WidgetKit.activeTimeAwareWidgets(app))

        // Deep link URI parses back to FocusTimer
        assertEquals(DeepLink.FocusTimer(null), DeepLinks.parseUri(DeepLinks.focusTimerUri(null)))
        assertEquals(DeepLink.FocusTimer("t-1"), DeepLinks.parseUri(DeepLinks.focusTimerUri("t-1")))
    }

    @Test
    fun onUpdateRunsOffMainThreadOnWarmStartAndComputesTodayTotalsOnceAcrossBuckets() {
        val mgr = AppWidgetManager.getInstance(app)
        val shadowMgr = shadowOf(mgr)
        val id1 = shadowMgr.createWidget(FocusWidgetProvider::class.java, R.layout.widget_focus)
        val id2 = shadowMgr.createWidget(FocusWidgetProvider::class.java, R.layout.widget_focus)
        val multiBucketOptions =
            Bundle().apply {
                putParcelableArrayList(
                    AppWidgetManager.OPTION_APPWIDGET_SIZES,
                    arrayListOf(
                        SizeF(88f, 88f),
                        SizeF(150f, 90f),
                        SizeF(260f, 160f),
                    ),
                )
            }
        mgr.updateAppWidgetOptions(id1, multiBucketOptions)
        mgr.updateAppWidgetOptions(id2, multiBucketOptions)

        val executor = Executors.newSingleThreadExecutor()
        WidgetKit.asyncBroadcastDispatcher = executor.asCoroutineDispatcher()
        try {
            val gate = CountDownLatch(1)
            val finished = CountDownLatch(1)
            val finishedOnMain = AtomicBoolean(true)
            val totalsCalls = AtomicInteger(0)
            executor.submit { gate.await(5, TimeUnit.SECONDS) }

            FocusWidgetProvider.onComputeTodayTotalsForTest = { totalsCalls.incrementAndGet() }

            val provider = FocusWidgetProvider()
            WidgetKit.onAsyncBroadcastFinishedForTest = { receiver ->
                if (receiver === provider) {
                    finishedOnMain.set(Looper.getMainLooper().isCurrentThread)
                    finished.countDown()
                }
            }
            provider.onUpdate(app, mgr, intArrayOf(id1, id2))

            assertTrue("onUpdate must call goAsync() on warm start", shadowOf(provider).wentAsync())
            assertEquals("onUpdate must not run synchronously on the main thread", 1L, finished.count)
            assertEquals("todayTotals must not run synchronously on the main thread", 0, totalsCalls.get())

            gate.countDown()
            assertTrue("Async onUpdate must complete", finished.await(5, TimeUnit.SECONDS))
            assertFalse("Async onUpdate must execute off the main thread", finishedOnMain.get())
            assertEquals("todayTotals must be computed once per refresh across all widgets and buckets", 1, totalsCalls.get())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun refreshAllSkipsTodayTotalsWhenActiveTimerExists() {
        val mgr = AppWidgetManager.getInstance(app)
        shadowOf(mgr).createWidget(FocusWidgetProvider::class.java, R.layout.widget_focus)
        app.focusTimer.start(
            taskId = "t-active",
            taskTitle = "Focus session",
            courseId = null,
            courseName = null,
            mode = FocusMode.POMODORO,
            workMinutes = 25,
        )

        val totalsCalls = AtomicInteger(0)
        FocusWidgetProvider.onComputeTodayTotalsForTest = { totalsCalls.incrementAndGet() }
        FocusWidgetProvider.refreshAll(app, rescheduleTick = false)
        assertEquals("Active timer widget render must not scan todayTotals", 0, totalsCalls.get())
    }

    @Test
    fun broadcastActionTriggersSingleWidgetRefreshWithoutDoubleIpc() {
        val mgr = AppWidgetManager.getInstance(app)
        shadowOf(mgr).createWidget(FocusWidgetProvider::class.java, R.layout.widget_focus)
        val receiver = WidgetActionReceiver()
        val refreshFlags = mutableListOf<Boolean>()
        FocusWidgetProvider.onRefreshAllForTest = { rescheduleTick ->
            synchronized(refreshFlags) { refreshFlags += rescheduleTick }
        }

        fun sendAndAssertSingleRefresh(action: String) {
            synchronized(refreshFlags) { refreshFlags.clear() }
            val latch = CountDownLatch(1)
            WidgetKit.onAsyncBroadcastFinishedForTest = { _ -> latch.countDown() }
            receiver.onReceive(app, Intent(app, WidgetActionReceiver::class.java).setAction(action))
            assertTrue("Broadcast $action timed out", latch.await(5, TimeUnit.SECONDS))
            WidgetKit.onAsyncBroadcastFinishedForTest = null
            synchronized(refreshFlags) {
                assertEquals("Action $action must trigger exactly one widget refresh", 1, refreshFlags.size)
                assertFalse("Action $action must not reschedule tick alarm", refreshFlags.single())
            }
        }

        sendAndAssertSingleRefresh(FocusWidgetProvider.ACTION_START)
        sendAndAssertSingleRefresh(FocusWidgetProvider.ACTION_TOGGLE_PAUSE)
        sendAndAssertSingleRefresh(FocusWidgetProvider.ACTION_STOP)
    }
}
