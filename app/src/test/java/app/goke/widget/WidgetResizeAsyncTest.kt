package app.goke.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.util.SizeF
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.model.Course
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.todo.TodoWidgetRange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetResizeAsyncTest {
    private lateinit var app: SmokeTestApp

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        WidgetKit.coldStartHydrationTimeoutMs = WidgetKit.COLD_START_HYDRATION_TIMEOUT_MS
        WidgetKit.onColdStartHydrationFinishedForTest = null
        WidgetKit.asyncBroadcastDispatcher = Dispatchers.IO
        WidgetKit.onAsyncBroadcastFinishedForTest = null
    }

    @After
    fun tearDown() {
        WidgetKit.coldStartHydrationTimeoutMs = WidgetKit.COLD_START_HYDRATION_TIMEOUT_MS
        WidgetKit.onColdStartHydrationFinishedForTest = null
        WidgetKit.asyncBroadcastDispatcher = Dispatchers.IO
        WidgetKit.onAsyncBroadcastFinishedForTest = null
        NextWidgetProvider.onPickSummariesForTest = null
        TodayWidgetProvider.onBuildRowsForTest = null
        ScheduleWidgetProvider.onBuildRowsForTest = null
        WeeklyTimetableWidgetProvider.onRenderForTest = null
        ParcelWidgetProvider.onRowsForTest = null
        TodoWidgetProvider.onLoadRowsForTest = null
        FocusWidgetProvider.onComputeTodayTotalsForTest = null
        readyFlow().value = true
    }

    @Test
    fun allSevenProvidersCallGoAsyncAndDoNotBlockMainThreadOnWarmStart() =
        runBlocking {
            val today = LocalDate.now()
            seedSnapshot(snapshotWithCourse(today, LocalTime.of(23, 50), LocalTime.of(23, 59)))
            readyFlow().value = true

            val mgr = AppWidgetManager.getInstance(app)
            val shadowMgr = shadowOf(mgr)

            val providers: List<Pair<AppWidgetProvider, Int>> =
                listOf(
                    WeeklyTimetableWidgetProvider() to shadowMgr.createWidget(WeeklyTimetableWidgetProvider::class.java, R.layout.widget_weekly_timetable),
                    ExamWidgetProvider() to shadowMgr.createWidget(ExamWidgetProvider::class.java, R.layout.widget_exam_compact),
                    TodayWidgetProvider() to shadowMgr.createWidget(TodayWidgetProvider::class.java, R.layout.widget_today_mini),
                    ScheduleWidgetProvider() to shadowMgr.createWidget(ScheduleWidgetProvider::class.java, R.layout.widget_schedule_mini),
                    NextWidgetProvider() to shadowMgr.createWidget(NextWidgetProvider::class.java, R.layout.widget_next),
                    ParcelWidgetProvider() to shadowMgr.createWidget(ParcelWidgetProvider::class.java, R.layout.widget_parcel_mini),
                    TodoWidgetProvider() to shadowMgr.createWidget(TodoWidgetProvider::class.java, R.layout.widget_todo_mini),
                    FocusWidgetProvider() to shadowMgr.createWidget(FocusWidgetProvider::class.java, R.layout.widget_focus),
                )

            val executor = Executors.newSingleThreadExecutor()
            WidgetKit.asyncBroadcastDispatcher = executor.asCoroutineDispatcher()
            try {
                for ((provider, widgetId) in providers) {
                    val gate = CountDownLatch(1)
                    val finished = CountDownLatch(1)
                    val finishedOnMain = AtomicBoolean(true)
                    // Block the single worker thread so any synchronous execution on the main thread is immediately detected.
                    executor.submit { gate.await(5, TimeUnit.SECONDS) }

                    WidgetKit.onAsyncBroadcastFinishedForTest = { receiver ->
                        // 只归属本次 provider 的广播：前序测试遗留的后台广播可能晚到，不得干扰断言。
                        if (receiver === provider) {
                            finishedOnMain.set(Looper.getMainLooper().isCurrentThread)
                            finished.countDown()
                        }
                    }

                    val opts = miniOptions()
                    provider.onAppWidgetOptionsChanged(app, mgr, widgetId, opts)

                    assertTrue(
                        "${provider.javaClass.simpleName}.onAppWidgetOptionsChanged must call goAsync() on warm start",
                        shadowOf(provider).wentAsync(),
                    )
                    assertEquals(
                        "${provider.javaClass.simpleName}.onAppWidgetOptionsChanged must not run synchronously on the main thread",
                        1L,
                        finished.count,
                    )

                    gate.countDown()
                    assertTrue(
                        "${provider.javaClass.simpleName} async resize must complete",
                        finished.await(5, TimeUnit.SECONDS),
                    )
                    assertFalse(
                        "${provider.javaClass.simpleName} async resize must execute off the main thread",
                        finishedOnMain.get(),
                    )
                    assertNotNull(shadowMgr.getViewFor(widgetId))
                }
            } finally {
                executor.shutdownNow()
            }
        }

    @Test
    fun hookCallbackRunsOffMainThreadAndNeverBeforeOptionsChangedReturns() =
        runBlocking {
            val today = LocalDate.now()
            seedSnapshot(snapshotWithCourse(today, LocalTime.of(23, 50), LocalTime.of(23, 59)))
            readyFlow().value = true

            val mgr = AppWidgetManager.getInstance(app)
            val shadowMgr = shadowOf(mgr)
            val nextId = shadowMgr.createWidget(NextWidgetProvider::class.java, R.layout.widget_next)
            val todoId = shadowMgr.createWidget(TodoWidgetProvider::class.java, R.layout.widget_todo)
            TodoWidgetPrefs.setRange(app, todoId, TodoWidgetRange.TODAY)

            val executor = Executors.newSingleThreadExecutor()
            WidgetKit.asyncBroadcastDispatcher = executor.asCoroutineDispatcher()
            try {
                val gate = CountDownLatch(1)
                val finished = CountDownLatch(1)
                val hookCalled = AtomicBoolean(false)
                val hookThread = AtomicReference<Thread?>(null)
                val mainThread = Thread.currentThread()

                executor.submit { gate.await(5, TimeUnit.SECONDS) }
                NextWidgetProvider.onPickSummariesForTest = {
                    hookCalled.set(true)
                    hookThread.set(Thread.currentThread())
                }

                val provider = NextWidgetProvider()
                WidgetKit.onAsyncBroadcastFinishedForTest = { receiver ->
                    if (receiver === provider) finished.countDown()
                }
                provider.onAppWidgetOptionsChanged(app, mgr, nextId, miniOptions())

                assertFalse("pickSummaries must not execute synchronously on main thread", hookCalled.get())
                gate.countDown()
                assertTrue(finished.await(5, TimeUnit.SECONDS))
                assertTrue("pickSummaries must run in background", hookCalled.get())
                assertTrue("pickSummaries must run off main thread", hookThread.get() !== mainThread)
            } finally {
                executor.shutdownNow()
            }
        }

    @Test
    fun mutatingCallerOptionsBundleAfterReturnDoesNotRaceWithBackgroundRender() =
        runBlocking {
            val today = LocalDate.now()
            seedSnapshot(snapshotWithCourse(today, LocalTime.of(23, 50), LocalTime.of(23, 59)))
            readyFlow().value = true

            val mgr = AppWidgetManager.getInstance(app)
            val shadowMgr = shadowOf(mgr)
            val id = shadowMgr.createWidget(NextWidgetProvider::class.java, R.layout.widget_next)

            val executor = Executors.newSingleThreadExecutor()
            WidgetKit.asyncBroadcastDispatcher = executor.asCoroutineDispatcher()
            try {
                val gate = CountDownLatch(1)
                val finished = CountDownLatch(1)
                executor.submit { gate.await(5, TimeUnit.SECONDS) }
                val provider = NextWidgetProvider()
                WidgetKit.onAsyncBroadcastFinishedForTest = { receiver ->
                    if (receiver === provider) finished.countDown()
                }

                // Start with wide multi-row options, then immediately mutate caller bundle to 1x1 ultra-compact.
                val mutableOptions =
                    Bundle().apply {
                        putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 300)
                        putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 300)
                        putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 240)
                        putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 240)
                    }

                provider.onAppWidgetOptionsChanged(app, mgr, id, mutableOptions)

                // Mutate caller's bundle before background worker reads it.
                mutableOptions.clear()
                mutableOptions.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 60)
                mutableOptions.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 60)
                mutableOptions.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 60)
                mutableOptions.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 60)

                gate.countDown()
                assertTrue(finished.await(5, TimeUnit.SECONDS))

                // Wide multi-row layout has next_title; ultra-compact vertical strip / mini would differ.
                val view = shadowMgr.getViewFor(id)
                assertEquals("Algorithms", view.findViewById<TextView>(R.id.next_title)?.text?.toString())
            } finally {
                executor.shutdownNow()
            }
        }

    @Test
    fun coldStartOptionsChangedWaitsForRepoReadyAndRendersPopulatedData() =
        runBlocking {
            val today = LocalDate.now()
            seedSnapshot(snapshotWithCourse(today, LocalTime.of(23, 50), LocalTime.of(23, 59)))

            val mgr = AppWidgetManager.getInstance(app)
            val shadowMgr = shadowOf(mgr)
            val initDone = CountDownLatch(1)
            WidgetKit.onAsyncBroadcastFinishedForTest = { _ -> initDone.countDown() }
            val id = shadowMgr.createWidget(NextWidgetProvider::class.java, R.layout.widget_next)
            assertTrue("Initial createWidget broadcasts must complete", initDone.await(5, TimeUnit.SECONDS))
            WidgetKit.onAsyncBroadcastFinishedForTest = null

            var pickCalls = 0
            NextWidgetProvider.onPickSummariesForTest = { pickCalls++ }
            val finished = CountDownLatch(1)
            val provider = NextWidgetProvider()
            WidgetKit.onAsyncBroadcastFinishedForTest = { receiver ->
                if (receiver === provider) finished.countDown()
            }

            val ready = readyFlow()
            ready.value = false

            provider.onAppWidgetOptionsChanged(app, mgr, id, miniOptions())

            assertTrue("onAppWidgetOptionsChanged must call goAsync() on cold start", shadowOf(provider).wentAsync())
            Thread.sleep(60)
            assertEquals("Must not render empty placeholder before repo is ready", 0, pickCalls)
            assertEquals("PendingResult must stay open while waiting for repo hydration", 1L, finished.count)

            ready.value = true
            assertTrue("Async resize must finish after repo becomes ready", finished.await(5, TimeUnit.SECONDS))
            assertEquals(1, pickCalls)

            val view = shadowMgr.getViewFor(id)
            assertEquals("Algorithms", view.findViewById<TextView>(R.id.next_title)?.text?.toString())
        }

    @Test
    fun coldStartOptionsChangedTimeoutFinishesPendingResultCleanly() =
        runBlocking {
            app.repo.load()
            val mgr = AppWidgetManager.getInstance(app)
            val shadowMgr = shadowOf(mgr)
            val id = shadowMgr.createWidget(WeeklyTimetableWidgetProvider::class.java, R.layout.widget_weekly_timetable)

            val finished = CountDownLatch(1)
            val provider = WeeklyTimetableWidgetProvider()
            WidgetKit.onAsyncBroadcastFinishedForTest = { receiver ->
                if (receiver === provider) finished.countDown()
            }
            WidgetKit.coldStartHydrationTimeoutMs = 80L
            readyFlow().value = false
            provider.onAppWidgetOptionsChanged(app, mgr, id, miniOptions())

            assertTrue("onAppWidgetOptionsChanged must call goAsync() on cold start", shadowOf(provider).wentAsync())
            assertTrue(
                "PendingResult must be finished on timeout without leaking",
                finished.await(2, TimeUnit.SECONDS),
            )
        }

    @Test
    fun exceptionInAsyncBlockStillFinishesPendingResult() =
        runBlocking {
            app.repo.load()
            readyFlow().value = true

            val finished = CountDownLatch(1)
            val provider = NextWidgetProvider()
            WidgetKit.onAsyncBroadcastFinishedForTest = { receiver ->
                if (receiver === provider) finished.countDown()
            }

            WidgetKit.runAsyncAfterRepoReady(provider, app) { _, _, _ ->
                error("simulated render failure")
            }

            assertTrue(shadowOf(provider).wentAsync())
            assertTrue(
                "PendingResult must still finish when render block throws",
                finished.await(5, TimeUnit.SECONDS),
            )
        }

    @Test
    fun mainThreadDurationDropsToDispatchOverheadOnlyComparedToSynchronousRender() =
        runBlocking {
            val today = LocalDate.now()
            seedSnapshot(snapshotWithCourse(today, LocalTime.of(9, 0), LocalTime.of(10, 35)))
            readyFlow().value = true

            val snap = app.repo.snapshot.value
            val st = app.settings.value
            val mgr = AppWidgetManager.getInstance(app)
            val shadowMgr = shadowOf(mgr)
            val widgetId = shadowMgr.createWidget(WeeklyTimetableWidgetProvider::class.java, R.layout.widget_weekly_timetable)
            val multiBucketSizes =
                Bundle().apply {
                    putParcelableArrayList(
                        AppWidgetManager.OPTION_APPWIDGET_SIZES,
                        arrayListOf(
                            SizeF(150f, 150f),
                            SizeF(220f, 180f),
                            SizeF(300f, 260f),
                        ),
                    )
                }

            fun runSynchronousBefore() {
                val now = LocalDateTime.now()
                val offset = WeeklyTimetableWidgetProvider.readWeekOffset(app, widgetId)
                mgr.updateAppWidget(
                    widgetId,
                    WidgetKit.buildResponsive(app, multiBucketSizes) { size ->
                        WeeklyTimetableWidgetProvider.build(app, widgetId, snap, st, now = now, size = size, weekOffset = offset)
                    },
                )
            }

            // Warmup both paths
            runSynchronousBefore()
            val warmupLatch = CountDownLatch(1)
            WidgetKit.onAsyncBroadcastFinishedForTest = { _ -> warmupLatch.countDown() }
            WeeklyTimetableWidgetProvider().onAppWidgetOptionsChanged(app, mgr, widgetId, multiBucketSizes)
            assertTrue(warmupLatch.await(5, TimeUnit.SECONDS))

            val iterations = 5
            val syncStart = System.nanoTime()
            repeat(iterations) { runSynchronousBefore() }
            val syncMainThreadNanos = System.nanoTime() - syncStart

            val asyncDone = CountDownLatch(iterations)
            WidgetKit.onAsyncBroadcastFinishedForTest = { _ -> asyncDone.countDown() }
            val asyncMainThreadStart = System.nanoTime()
            repeat(iterations) {
                WeeklyTimetableWidgetProvider().onAppWidgetOptionsChanged(app, mgr, widgetId, multiBucketSizes)
            }
            val asyncMainThreadNanos = System.nanoTime() - asyncMainThreadStart
            assertTrue("All async resizes must finish", asyncDone.await(15, TimeUnit.SECONDS))

            val beforeMs = syncMainThreadNanos / 1_000_000.0
            val afterMs = asyncMainThreadNanos / 1_000_000.0
            println(
                "WeeklyTimetableWidgetProvider.onAppWidgetOptionsChanged main-thread timing ($iterations iters, 3 buckets): " +
                    "before(sync)=${"%.2f".format(beforeMs)}ms, after(goAsync)=${"%.2f".format(afterMs)}ms, " +
                    "speedup=${"%.2f".format(beforeMs / afterMs.coerceAtLeast(0.01))}x",
            )
            assertTrue(
                "Expected async main-thread dispatch (${afterMs}ms) to be faster than synchronous render (${beforeMs}ms)",
                asyncMainThreadNanos < syncMainThreadNanos,
            )
        }

    @Test
    fun warmOnUpdateCallsGoAsyncAndRunsOffMainThreadForAllSixRepoProviders() =
        runBlocking {
            val today = LocalDate.now()
            seedSnapshot(snapshotWithCourse(today, LocalTime.of(23, 50), LocalTime.of(23, 59)))
            readyFlow().value = true

            val mgr = AppWidgetManager.getInstance(app)
            val shadowMgr = shadowOf(mgr)
            val initDone = CountDownLatch(6)
            WidgetKit.onAsyncBroadcastFinishedForTest = { _ -> initDone.countDown() }
            val providers: List<Pair<AppWidgetProvider, Int>> =
                listOf(
                    WeeklyTimetableWidgetProvider() to shadowMgr.createWidget(WeeklyTimetableWidgetProvider::class.java, R.layout.widget_weekly_timetable),
                    TodayWidgetProvider() to shadowMgr.createWidget(TodayWidgetProvider::class.java, R.layout.widget_today_mini),
                    ScheduleWidgetProvider() to shadowMgr.createWidget(ScheduleWidgetProvider::class.java, R.layout.widget_schedule_mini),
                    NextWidgetProvider() to shadowMgr.createWidget(NextWidgetProvider::class.java, R.layout.widget_next),
                    ExamWidgetProvider() to shadowMgr.createWidget(ExamWidgetProvider::class.java, R.layout.widget_exam_compact),
                    CountdownWidgetProvider() to shadowMgr.createWidget(CountdownWidgetProvider::class.java, R.layout.widget_countdown_wide),
                )
            assertTrue("Initial createWidget broadcasts must complete", initDone.await(5, TimeUnit.SECONDS))
            WidgetKit.onAsyncBroadcastFinishedForTest = null

            val executor = Executors.newSingleThreadExecutor()
            WidgetKit.asyncBroadcastDispatcher = executor.asCoroutineDispatcher()
            try {
                for ((provider, widgetId) in providers) {
                    val gate = CountDownLatch(1)
                    val finished = CountDownLatch(1)
                    val finishedOnMain = AtomicBoolean(true)
                    executor.submit { gate.await(5, TimeUnit.SECONDS) }

                    WidgetKit.onAsyncBroadcastFinishedForTest = { receiver ->
                        if (receiver === provider) {
                            finishedOnMain.set(Looper.getMainLooper().isCurrentThread)
                            finished.countDown()
                        }
                    }

                    provider.onUpdate(app, mgr, intArrayOf(widgetId))

                    assertTrue(
                        "${provider.javaClass.simpleName}.onUpdate must call goAsync() on warm start",
                        shadowOf(provider).wentAsync(),
                    )
                    assertEquals(
                        "${provider.javaClass.simpleName}.onUpdate must not run synchronously on the main thread",
                        1L,
                        finished.count,
                    )

                    gate.countDown()
                    assertTrue(
                        "${provider.javaClass.simpleName}.onUpdate async broadcast must complete",
                        finished.await(5, TimeUnit.SECONDS),
                    )
                    assertFalse(
                        "${provider.javaClass.simpleName}.onUpdate must execute off the main thread",
                        finishedOnMain.get(),
                    )
                    assertNotNull(shadowMgr.getViewFor(widgetId))
                }
            } finally {
                executor.shutdownNow()
            }
        }

    @Test
    fun warmWeeklyWeekSwitchBroadcastsCallGoAsyncRunOffMainThreadAndSerializeRapidTaps() =
        runBlocking {
            val today = LocalDate.now()
            seedSnapshot(snapshotWithCourse(today, LocalTime.of(9, 0), LocalTime.of(10, 35)))
            readyFlow().value = true

            val mgr = AppWidgetManager.getInstance(app)
            val shadowMgr = shadowOf(mgr)
            val initDone = CountDownLatch(1)
            WidgetKit.onAsyncBroadcastFinishedForTest = { finishedReceiver ->
                if (finishedReceiver is WeeklyTimetableWidgetProvider) initDone.countDown()
            }
            val widgetId = shadowMgr.createWidget(WeeklyTimetableWidgetProvider::class.java, R.layout.widget_weekly_timetable)
            assertTrue("Initial createWidget broadcast must complete", initDone.await(5, TimeUnit.SECONDS))
            WidgetKit.onAsyncBroadcastFinishedForTest = null
            WeeklyTimetableWidgetProvider.writeWeekOffset(app, widgetId, 0)

            val executor = Executors.newSingleThreadExecutor()
            WidgetKit.asyncBroadcastDispatcher = executor.asCoroutineDispatcher()
            try {
                val gate = CountDownLatch(1)
                val finished = CountDownLatch(1)
                val finishedOnMain = AtomicBoolean(true)
                val rendered = AtomicBoolean(false)
                val renderThread = AtomicReference<Thread?>(null)
                val mainThread = Thread.currentThread()

                executor.submit { gate.await(5, TimeUnit.SECONDS) }
                WeeklyTimetableWidgetProvider.onRenderForTest = { id, _ ->
                    if (id == widgetId) {
                        rendered.set(true)
                        renderThread.set(Thread.currentThread())
                    }
                }

                val receiver = WidgetActionReceiver()
                WidgetKit.onAsyncBroadcastFinishedForTest = { finishedReceiver ->
                    if (finishedReceiver === receiver) {
                        finishedOnMain.set(Looper.getMainLooper().isCurrentThread)
                        finished.countDown()
                    }
                }

                receiver.onReceive(
                    app,
                    Intent(app, WidgetActionReceiver::class.java)
                        .setAction(WeeklyTimetableWidgetProvider.ACTION_NEXT_WEEK)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId),
                )

                assertTrue("Weekly week-switch broadcast must call goAsync() on warm start", shadowOf(receiver).wentAsync())
                assertEquals("Weekly week-switch must not complete synchronously on main thread", 1L, finished.count)
                assertFalse("Weekly render must not execute synchronously on main thread", rendered.get())

                gate.countDown()
                assertTrue("Weekly week-switch async broadcast must complete", finished.await(5, TimeUnit.SECONDS))
                assertFalse("Weekly week-switch must finish off main thread", finishedOnMain.get())
                assertTrue("Weekly render must run in background", rendered.get())
                assertTrue("Weekly render must run off main thread", renderThread.get() !== mainThread)
                assertEquals(1, WeeklyTimetableWidgetProvider.readWeekOffset(app, widgetId))
            } finally {
                executor.shutdownNow()
            }

            // Rapid taps on multi-threaded Dispatchers.IO must serialize without losing increments.
            WidgetKit.asyncBroadcastDispatcher = Dispatchers.IO
            val tapCount = 3
            val rapidReceivers = List(tapCount) { WidgetActionReceiver() }
            val rapidFinished = CountDownLatch(tapCount)
            WidgetKit.onAsyncBroadcastFinishedForTest = { finishedReceiver ->
                if (rapidReceivers.any { it === finishedReceiver }) rapidFinished.countDown()
            }
            for (r in rapidReceivers) {
                r.onReceive(
                    app,
                    Intent(app, WidgetActionReceiver::class.java)
                        .setAction(WeeklyTimetableWidgetProvider.ACTION_NEXT_WEEK)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId),
                )
            }
            assertTrue("Rapid weekly taps must all complete", rapidFinished.await(10, TimeUnit.SECONDS))
            assertEquals(1 + tapCount, WeeklyTimetableWidgetProvider.readWeekOffset(app, widgetId))
        }

    @Test
    fun warmWidgetTickReceiverCallsGoAsyncAndRunsOffMainThread() =
        runBlocking {
            val today = LocalDate.now()
            seedSnapshot(snapshotWithCourse(today, LocalTime.of(23, 50), LocalTime.of(23, 59)))
            readyFlow().value = true

            val mgr = AppWidgetManager.getInstance(app)
            val shadowMgr = shadowOf(mgr)
            val initDone = CountDownLatch(1)
            WidgetKit.onAsyncBroadcastFinishedForTest = { finishedReceiver ->
                if (finishedReceiver is NextWidgetProvider) initDone.countDown()
            }
            shadowMgr.createWidget(NextWidgetProvider::class.java, R.layout.widget_next)
            assertTrue("Initial createWidget onUpdate must complete", initDone.await(5, TimeUnit.SECONDS))
            WidgetKit.onAsyncBroadcastFinishedForTest = null

            val executor = Executors.newSingleThreadExecutor()
            WidgetKit.asyncBroadcastDispatcher = executor.asCoroutineDispatcher()
            try {
                val gate = CountDownLatch(1)
                val finished = CountDownLatch(1)
                val finishedOnMain = AtomicBoolean(true)
                val hookCalled = AtomicBoolean(false)
                val hookThread = AtomicReference<Thread?>(null)
                val mainThread = Thread.currentThread()

                executor.submit { gate.await(5, TimeUnit.SECONDS) }
                NextWidgetProvider.onPickSummariesForTest = {
                    hookCalled.set(true)
                    hookThread.set(Thread.currentThread())
                }

                val receiver = WidgetTickReceiver()
                WidgetKit.onAsyncBroadcastFinishedForTest = { finishedReceiver ->
                    if (finishedReceiver === receiver) {
                        finishedOnMain.set(Looper.getMainLooper().isCurrentThread)
                        finished.countDown()
                    }
                }

                val tickIntent =
                    Intent(WidgetTickReceiver.ACTION_TICK)
                        .putExtra(WidgetTickReceiver.EXTRA_TARGETS, arrayOf(WidgetKit.WidgetTarget.NEXT.name))
                        .putExtra(WidgetTickReceiver.EXTRA_IS_ROLLOVER, false)
                        .putExtra(WidgetTickReceiver.EXTRA_SCHEDULED_EPOCH_DAY, today.toEpochDay())

                receiver.onReceive(app, tickIntent)

                assertTrue("WidgetTickReceiver.onReceive must call goAsync() on warm start", shadowOf(receiver).wentAsync())
                assertEquals("WidgetTickReceiver.onReceive must not complete synchronously on main thread", 1L, finished.count)
                assertFalse("WidgetTickReceiver refresh must not run synchronously on main thread", hookCalled.get())

                gate.countDown()
                assertTrue("WidgetTickReceiver async broadcast must complete", finished.await(5, TimeUnit.SECONDS))
                assertFalse("WidgetTickReceiver must finish off main thread", finishedOnMain.get())
                assertTrue("WidgetTickReceiver refresh must run in background", hookCalled.get())
                assertTrue("WidgetTickReceiver refresh must run off main thread", hookThread.get() !== mainThread)
            } finally {
                executor.shutdownNow()
            }
        }

    private fun miniOptions(): Bundle =
        Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 220)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 70)
        }

    private fun snapshotWithCourse(
        day: LocalDate,
        start: LocalTime,
        end: LocalTime,
    ): Snapshot {
        val sem =
            Semester(
                id = "sem-resize",
                name = "2026 Fall",
                week1Monday = day.with(DayOfWeek.MONDAY),
                totalWeeks = 18,
                isCurrent = true,
            )
        val course =
            Course(
                id = "c-resize",
                semesterId = sem.id,
                name = "Algorithms",
                dayOfWeek = day.dayOfWeek.value,
                startPeriod = 1,
                endPeriod = 2,
                startTime = start,
                endTime = end,
                weeks = setOf(1),
            )
        return Snapshot(semesters = listOf(sem), courses = listOf(course))
    }

    private suspend fun seedSnapshot(snap: Snapshot) {
        app.repo.load()
        val snapField =
            app.repo.javaClass
                .getDeclaredField("_snapshot")
                .apply { isAccessible = true }

        @Suppress("UNCHECKED_CAST")
        val snapFlow = snapField.get(app.repo) as MutableStateFlow<Snapshot>
        snapFlow.value = snap
    }

    private fun readyFlow(): MutableStateFlow<Boolean> {
        val readyField =
            app.repo.javaClass
                .getDeclaredField("_ready")
                .apply { isAccessible = true }

        @Suppress("UNCHECKED_CAST")
        return readyField.get(app.repo) as MutableStateFlow<Boolean>
    }
}
