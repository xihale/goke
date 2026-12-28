package app.goke.widget

import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.util.SizeF
import android.widget.TextView
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.campus.HotWaterAdapter
import app.goke.core.model.Course
import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.PeriodTime
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.data.Settings
import app.goke.fireBroadcast
import app.goke.hotwater.HotWaterApiResult
import app.goke.hotwater.HotWaterConfig
import app.goke.hotwater.HotWaterOpResult
import app.goke.hotwater.HotWaterOrderPage
import app.goke.hotwater.HotWaterPhase
import app.goke.hotwater.HotWaterShowerRecord
import app.goke.hotwater.HotWaterState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetTickRoutingTest {
    private val app: SmokeTestApp get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        resetTestHooks()
    }

    @After
    fun tearDown() {
        resetTestHooks()
    }

    private fun resetTestHooks() {
        TodayWidgetProvider.onBuildRowsForTest = null
        NextWidgetProvider.onPickSummariesForTest = null
        ScheduleWidgetProvider.onBuildRowsForTest = null
        WeeklyTimetableWidgetProvider.onRenderForTest = null
        WeeklyTimetableWidgetProvider.onResolveLauncherPackagesForTest = null
        TodoWidgetProvider.onLoadRowsForTest = null
        ParcelWidgetProvider.onRowsForTest = null
        ExamWidgetProvider.onPickStateForTest = null
        FocusWidgetProvider.onRefreshAllForTest = null
        WidgetKit.onComputeStateSignatureForTest = null
        WidgetKit.onQueryActiveWidgetsForTest = null
        WidgetKit.onAsyncBroadcastFinishedForTest = null
        WidgetKit.invalidateActiveWidgetsCache()
    }

    private fun sampleSemester(day: LocalDate): Semester =
        Semester(
            id = "sem_tick",
            name = "2026 Fall",
            week1Monday = day.with(DayOfWeek.MONDAY),
            totalWeeks = 18,
            isCurrent = true,
            periods =
                listOf(
                    PeriodTime(1, LocalTime.of(8, 30), LocalTime.of(9, 15)),
                    PeriodTime(2, LocalTime.of(9, 20), LocalTime.of(10, 5)),
                ),
        )

    private fun pinAllSevenWidgets(mgr: AppWidgetManager): IntArray {
        val shadowMgr = Shadows.shadowOf(mgr)
        val ids =
            awaitAsyncBroadcast(count = 7) {
                val todayId = shadowMgr.createWidget(TodayWidgetProvider::class.java, R.layout.widget_today)
                val nextId = shadowMgr.createWidget(NextWidgetProvider::class.java, R.layout.widget_next)
                val schedId = shadowMgr.createWidget(ScheduleWidgetProvider::class.java, R.layout.widget_schedule)
                val weeklyId = shadowMgr.createWidget(WeeklyTimetableWidgetProvider::class.java, R.layout.widget_weekly_timetable)
                val todoId = shadowMgr.createWidget(TodoWidgetProvider::class.java, R.layout.widget_todo)
                val parcelId = shadowMgr.createWidget(ParcelWidgetProvider::class.java, R.layout.widget_parcel)
                val examId = shadowMgr.createWidget(ExamWidgetProvider::class.java, R.layout.widget_exam_wide)
                val countdownId = shadowMgr.createWidget(CountdownWidgetProvider::class.java, R.layout.widget_countdown_wide)
                val focusId = shadowMgr.createWidget(FocusWidgetProvider::class.java, R.layout.widget_focus)
                intArrayOf(todayId, nextId, schedId, weeklyId, todoId, parcelId, examId, countdownId, focusId)
            }
        val todayId = ids[0]
        val schedId = ids[2]

        // Configure mini options on Today and Schedule so onBuildRowsForTest fires on every refresh
        val miniOpts =
            Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 220)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 70)
            }
        awaitAsyncBroadcast(count = 2) {
            mgr.updateAppWidgetOptions(todayId, miniOpts)
            mgr.updateAppWidgetOptions(schedId, miniOpts)
        }
        return ids
    }

    private fun <T> awaitAsyncBroadcast(
        count: Int = 1,
        action: () -> T,
    ): T {
        val latch = CountDownLatch(count)
        WidgetKit.onAsyncBroadcastFinishedForTest = { _ -> latch.countDown() }
        return try {
            action().also {
                assertTrue("Async widget broadcast did not finish in time", latch.await(5, TimeUnit.SECONDS))
            }
        } finally {
            WidgetKit.onAsyncBroadcastFinishedForTest = null
        }
    }

    private fun scheduledTickIntent(): Intent {
        val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val alarms = Shadows.shadowOf(am)
        val alarm = requireNotNull(alarms.peekNextScheduledAlarm()) { "Expected a scheduled tick alarm" }
        return alarms.fireBroadcast(alarm)
    }

    private fun scheduledTargets(intent: Intent): Set<WidgetKit.WidgetTarget> =
        intent
            .getStringArrayExtra(WidgetTickReceiver.EXTRA_TARGETS)
            ?.map { WidgetKit.WidgetTarget.valueOf(it) }
            ?.toSet()
            .orEmpty()

    @Test
    fun syncTickAlarmAttachesOnlyOwningTargetsForCourseEventBlockExamAndMidnightBoundaries() {
        val day = LocalDate.of(2026, 9, 14) // Monday
        val sem = sampleSemester(day)
        val course =
            Course(
                id = "c1",
                semesterId = sem.id,
                name = "Algorithms",
                dayOfWeek = day.dayOfWeek.value,
                startPeriod = 1,
                endPeriod = 2,
                startTime = LocalTime.of(8, 30),
                endTime = LocalTime.of(10, 5),
                weeks = setOf(1),
            )
        val timedEvent =
            Event(
                id = "e1",
                title = "Seminar",
                start = day.atTime(11, 0),
                end = day.atTime(12, 0),
                allDay = false,
            )
        val blockTask =
            Task(
                id = "t_block",
                title = "Focus block",
                done = false,
                blockStart = day.atTime(14, 0),
                blockMinutes = 60,
            )
        val examTask =
            Task(
                id = "t_exam",
                title = "Midterm Exam",
                done = false,
                due = day.atTime(16, 0),
                dueHasTime = true,
                extra = mapOf("kind" to EventKind.EXAM.name),
            )
        val snap =
            Snapshot(
                semesters = listOf(sem),
                courses = listOf(course),
                events = listOf(timedEvent),
                tasks = listOf(blockTask, examTask),
            )

        val mgr = AppWidgetManager.getInstance(app)
        pinAllSevenWidgets(mgr)

        // 1. Course boundary (08:30): TODAY, NEXT, SCHEDULE, WEEKLY
        val courseTick = WidgetKit.syncTickAlarm(app, snap, Settings(), now = day.atTime(8, 0))
        assertEquals(day.atTime(8, 30), courseTick)
        val courseIntent = scheduledTickIntent()
        assertEquals(
            setOf(
                WidgetKit.WidgetTarget.TODAY,
                WidgetKit.WidgetTarget.NEXT,
                WidgetKit.WidgetTarget.SCHEDULE,
                WidgetKit.WidgetTarget.WEEKLY,
            ),
            scheduledTargets(courseIntent),
        )
        assertFalse(courseIntent.getBooleanExtra(WidgetTickReceiver.EXTRA_IS_ROLLOVER, true))
        assertEquals(day.toEpochDay(), courseIntent.getLongExtra(WidgetTickReceiver.EXTRA_SCHEDULED_EPOCH_DAY, -1L))

        // 2. Non-all-day event boundary (11:00): TODAY, NEXT only
        val eventTick = WidgetKit.syncTickAlarm(app, snap, Settings(), now = day.atTime(10, 10))
        assertEquals(day.atTime(11, 0), eventTick)
        val eventIntent = scheduledTickIntent()
        assertEquals(
            setOf(WidgetKit.WidgetTarget.TODAY, WidgetKit.WidgetTarget.NEXT),
            scheduledTargets(eventIntent),
        )
        assertFalse(eventIntent.getBooleanExtra(WidgetTickReceiver.EXTRA_IS_ROLLOVER, true))
        assertEquals(day.toEpochDay(), eventIntent.getLongExtra(WidgetTickReceiver.EXTRA_SCHEDULED_EPOCH_DAY, -1L))

        // 3. Unfinished task block boundary (14:00): TODAY, NEXT only
        val blockTick = WidgetKit.syncTickAlarm(app, snap, Settings(), now = day.atTime(12, 5))
        assertEquals(day.atTime(14, 0), blockTick)
        val blockIntent = scheduledTickIntent()
        assertEquals(
            setOf(WidgetKit.WidgetTarget.TODAY, WidgetKit.WidgetTarget.NEXT),
            scheduledTargets(blockIntent),
        )
        assertFalse(blockIntent.getBooleanExtra(WidgetTickReceiver.EXTRA_IS_ROLLOVER, true))
        assertEquals(day.toEpochDay(), blockIntent.getLongExtra(WidgetTickReceiver.EXTRA_SCHEDULED_EPOCH_DAY, -1L))

        // 4. Exam-only boundary (16:00): EXAM only
        val examTick = WidgetKit.syncTickAlarm(app, snap, Settings(), now = day.atTime(15, 5))
        assertEquals(day.atTime(16, 0), examTick)
        val examIntent = scheduledTickIntent()
        assertEquals(setOf(WidgetKit.WidgetTarget.EXAM), scheduledTargets(examIntent))
        assertFalse(examIntent.getBooleanExtra(WidgetTickReceiver.EXTRA_IS_ROLLOVER, true))
        assertEquals(day.toEpochDay(), examIntent.getLongExtra(WidgetTickReceiver.EXTRA_SCHEDULED_EPOCH_DAY, -1L))

        // 5. After all intra-day boundaries: midnight 00:01 rollover targets ALL active widgets
        val rolloverTick = WidgetKit.syncTickAlarm(app, snap, Settings(), now = day.atTime(19, 0))
        assertEquals(day.plusDays(1).atTime(0, 1), rolloverTick)
        val rolloverIntent = scheduledTickIntent()
        assertEquals(WidgetKit.activeTimeAwareWidgets(app), scheduledTargets(rolloverIntent))
        assertTrue(rolloverIntent.getBooleanExtra(WidgetTickReceiver.EXTRA_IS_ROLLOVER, false))
        assertEquals(
            day.plusDays(1).toEpochDay(),
            rolloverIntent.getLongExtra(WidgetTickReceiver.EXTRA_SCHEDULED_EPOCH_DAY, -1L),
        )
    }

    @Test
    fun widgetTickReceiverRebuildsOnlyTargetedProvidersAndFallsBackOnMissingExtrasOrMidnightDelay() {
        val today = LocalDate.now()
        val sem = sampleSemester(today)
        val snap = Snapshot(semesters = listOf(sem))
        runBlocking {
            app.repo.load()
            app.repo.replaceAll(snap)
        }

        val mgr = AppWidgetManager.getInstance(app)
        pinAllSevenWidgets(mgr)

        var todayCount = 0
        var nextCount = 0
        var schedCount = 0
        var weeklyCount = 0
        var todoCount = 0
        var parcelCount = 0
        var examCount = 0

        TodayWidgetProvider.onBuildRowsForTest = { todayCount++ }
        NextWidgetProvider.onPickSummariesForTest = { nextCount++ }
        ScheduleWidgetProvider.onBuildRowsForTest = { schedCount++ }
        WeeklyTimetableWidgetProvider.onRenderForTest = { _, _ -> weeklyCount++ }
        TodoWidgetProvider.onLoadRowsForTest = { todoCount++ }
        ParcelWidgetProvider.onRowsForTest = { parcelCount++ }
        ExamWidgetProvider.onPickStateForTest = { examCount++ }

        fun resetCounts() {
            todayCount = 0
            nextCount = 0
            schedCount = 0
            weeklyCount = 0
            todoCount = 0
            parcelCount = 0
            examCount = 0
        }

        val receiver = WidgetTickReceiver()

        // 1. Intra-day event/block tick -> rebuilds ONLY Today and Next
        val eventTickIntent =
            Intent(WidgetTickReceiver.ACTION_TICK)
                .putExtra(
                    WidgetTickReceiver.EXTRA_TARGETS,
                    arrayOf(WidgetKit.WidgetTarget.TODAY.name, WidgetKit.WidgetTarget.NEXT.name),
                ).putExtra(WidgetTickReceiver.EXTRA_IS_ROLLOVER, false)
                .putExtra(WidgetTickReceiver.EXTRA_SCHEDULED_EPOCH_DAY, today.toEpochDay())
        awaitAsyncBroadcast {
            receiver.onReceive(app, eventTickIntent)
        }
        assertEquals(1, todayCount)
        assertEquals(1, nextCount)
        assertEquals(0, schedCount)
        assertEquals(0, weeklyCount)
        assertEquals(0, todoCount)
        assertEquals(0, parcelCount)
        assertEquals(0, examCount)

        // 2. Intra-day exam tick -> rebuilds ONLY Exam
        resetCounts()
        val examTickIntent =
            Intent(WidgetTickReceiver.ACTION_TICK)
                .putExtra(WidgetTickReceiver.EXTRA_TARGETS, arrayOf(WidgetKit.WidgetTarget.EXAM.name))
                .putExtra(WidgetTickReceiver.EXTRA_IS_ROLLOVER, false)
                .putExtra(WidgetTickReceiver.EXTRA_SCHEDULED_EPOCH_DAY, today.toEpochDay())
        awaitAsyncBroadcast {
            receiver.onReceive(app, examTickIntent)
        }
        assertEquals(0, todayCount)
        assertEquals(0, nextCount)
        assertEquals(0, schedCount)
        assertEquals(0, weeklyCount)
        assertEquals(0, todoCount)
        assertEquals(0, parcelCount)
        assertEquals(1, examCount)

        // 3. Missing extras -> falls back to full rollover across all 7 providers
        resetCounts()
        awaitAsyncBroadcast {
            receiver.onReceive(app, Intent(WidgetTickReceiver.ACTION_TICK))
        }
        assertEquals(1, todayCount)
        assertEquals(1, nextCount)
        assertEquals(1, schedCount)
        assertEquals(1, weeklyCount)
        assertEquals(1, todoCount)
        assertEquals(1, parcelCount)
        assertEquals(1, examCount)

        // 4. Intra-day tick delayed past midnight -> escalates to full rollover across all 7 providers
        resetCounts()
        val delayedIntent =
            Intent(WidgetTickReceiver.ACTION_TICK)
                .putExtra(
                    WidgetTickReceiver.EXTRA_TARGETS,
                    arrayOf(WidgetKit.WidgetTarget.TODAY.name, WidgetKit.WidgetTarget.NEXT.name),
                ).putExtra(WidgetTickReceiver.EXTRA_IS_ROLLOVER, false)
                .putExtra(WidgetTickReceiver.EXTRA_SCHEDULED_EPOCH_DAY, today.minusDays(1).toEpochDay())
        awaitAsyncBroadcast {
            receiver.onReceive(app, delayedIntent)
        }
        assertEquals(1, todayCount)
        assertEquals(1, nextCount)
        assertEquals(1, schedCount)
        assertEquals(1, weeklyCount)
        assertEquals(1, todoCount)
        assertEquals(1, parcelCount)
        assertEquals(1, examCount)
    }

    @Test
    fun weeklyTimetableQueriesLaunchersOnceAcrossBucketsAndSkipsNonCurrentWeekOnIntradayTick() {
        val today = LocalDate.now()
        val sem = sampleSemester(today)
        val snap = Snapshot(semesters = listOf(sem))
        val st = Settings()
        runBlocking {
            app.repo.load()
            app.repo.replaceAll(snap)
        }

        val mgr = AppWidgetManager.getInstance(app)
        val shadowMgr = Shadows.shadowOf(mgr)
        val (currentWeekId, nextWeekId) =
            awaitAsyncBroadcast(count = 2) {
                shadowMgr.createWidget(WeeklyTimetableWidgetProvider::class.java, R.layout.widget_weekly_timetable) to
                    shadowMgr.createWidget(WeeklyTimetableWidgetProvider::class.java, R.layout.widget_weekly_timetable)
            }
        WeeklyTimetableWidgetProvider.writeWeekOffset(app, currentWeekId, 0)
        WeeklyTimetableWidgetProvider.writeWeekOffset(app, nextWeekId, 1)

        // 3 distinct layout buckets (compact minimap, medium grid, tall grid)
        val multiBucketOpts =
            Bundle().apply {
                putParcelableArrayList(
                    AppWidgetManager.OPTION_APPWIDGET_SIZES,
                    arrayListOf(SizeF(130f, 130f), SizeF(320f, 160f), SizeF(360f, 360f)),
                )
            }
        awaitAsyncBroadcast(count = 2) {
            mgr.updateAppWidgetOptions(currentWeekId, multiBucketOpts)
            mgr.updateAppWidgetOptions(nextWeekId, multiBucketOpts)
        }

        var launcherQueries = 0
        val renderedIds = mutableListOf<Pair<Int, Int>>()
        WeeklyTimetableWidgetProvider.onResolveLauncherPackagesForTest = { launcherQueries++ }
        WeeklyTimetableWidgetProvider.onRenderForTest = { id, offset -> renderedIds += id to offset }

        // Full refresh (data change / rollover): renders BOTH widgets across 3 buckets each, but queries launchers ONCE
        WeeklyTimetableWidgetProvider.refreshAll(app, snap, st, rescheduleTick = false, intradayTick = false)
        assertEquals("Launcher packages must be queried once per refresh pass", 1, launcherQueries)
        assertTrue(renderedIds.any { it.first == currentWeekId && it.second == 0 })
        assertTrue(renderedIds.any { it.first == nextWeekId && it.second == 1 })
        assertEquals(6, renderedIds.size)

        // Intra-day tick: skips weekOffset != 0 and still queries launchers ONCE
        launcherQueries = 0
        renderedIds.clear()
        WeeklyTimetableWidgetProvider.refreshAll(app, snap, st, rescheduleTick = false, intradayTick = true)
        assertEquals("Launcher packages must be queried once on intra-day refresh pass", 1, launcherQueries)
        assertTrue(renderedIds.all { it.first == currentWeekId && it.second == 0 })
        assertEquals(3, renderedIds.size)

        // Intra-day tick when all weekly widgets have weekOffset != 0: 0 renders and 0 launcher queries
        WeeklyTimetableWidgetProvider.writeWeekOffset(app, currentWeekId, -1)
        launcherQueries = 0
        renderedIds.clear()
        WeeklyTimetableWidgetProvider.refreshAll(app, snap, st, rescheduleTick = false, intradayTick = true)
        assertEquals(0, launcherQueries)
        assertTrue(renderedIds.isEmpty())
    }

    @Test
    fun intradayTicksSkipStateSignatureWhileRolloversAndDataChangesPersistIt() {
        val today = LocalDate.now()
        val snap = Snapshot(semesters = listOf(sampleSemester(today)))
        val st = Settings()
        runBlocking {
            app.repo.load()
            app.repo.replaceAll(snap)
        }

        awaitAsyncBroadcast {
            Shadows
                .shadowOf(AppWidgetManager.getInstance(app))
                .createWidget(TodayWidgetProvider::class.java, R.layout.widget_today)
        }

        val sigPrefs = app.getSharedPreferences(WidgetKit.SIG_PREFS_NAME, Context.MODE_PRIVATE)
        val sentinel = "sentinel-existing-signature"
        sigPrefs.edit { putString(WidgetKit.KEY_STATE_SIGNATURE, sentinel) }

        var computeCalls = 0
        WidgetKit.onComputeStateSignatureForTest = { computeCalls++ }

        val receiver = WidgetTickReceiver()

        // 1. Intra-day tick does NOT invoke computeStateSignature or overwrite goke_widget_state_sig
        val intradayIntent =
            Intent(WidgetTickReceiver.ACTION_TICK)
                .putExtra(
                    WidgetTickReceiver.EXTRA_TARGETS,
                    arrayOf(WidgetKit.WidgetTarget.TODAY.name, WidgetKit.WidgetTarget.NEXT.name),
                ).putExtra(WidgetTickReceiver.EXTRA_IS_ROLLOVER, false)
                .putExtra(WidgetTickReceiver.EXTRA_SCHEDULED_EPOCH_DAY, today.toEpochDay())
        awaitAsyncBroadcast {
            receiver.onReceive(app, intradayIntent)
        }
        assertEquals(0, computeCalls)
        assertEquals(sentinel, sigPrefs.getString(WidgetKit.KEY_STATE_SIGNATURE, null))

        // 2. Midnight rollover DOES invoke computeStateSignature and persists the digest
        val rolloverIntent =
            Intent(WidgetTickReceiver.ACTION_TICK)
                .putExtra(
                    WidgetTickReceiver.EXTRA_TARGETS,
                    WidgetKit.WidgetTarget.entries
                        .map { it.name }
                        .toTypedArray(),
                ).putExtra(WidgetTickReceiver.EXTRA_IS_ROLLOVER, true)
                .putExtra(WidgetTickReceiver.EXTRA_SCHEDULED_EPOCH_DAY, today.toEpochDay())
        awaitAsyncBroadcast {
            receiver.onReceive(app, rolloverIntent)
        }
        assertEquals(1, computeCalls)
        val rolloverSig = sigPrefs.getString(WidgetKit.KEY_STATE_SIGNATURE, null)
        assertNotNull(rolloverSig)
        assertNotEquals(sentinel, rolloverSig)

        // 3. Repository data change (default WidgetRefreshPlan) DOES invoke computeStateSignature and persists it
        computeCalls = 0
        sigPrefs.edit { putString(WidgetKit.KEY_STATE_SIGNATURE, sentinel) }
        val dataChangePlan =
            WidgetKit.WidgetRefreshPlan(
                targets = setOf(WidgetKit.WidgetTarget.TODAY),
                rescheduleTick = false,
            )
        WidgetKit.applyRefreshPlan(app, dataChangePlan, snap, st, now = LocalDateTime.now())
        assertEquals(1, computeCalls)
        assertNotEquals(sentinel, sigPrefs.getString(WidgetKit.KEY_STATE_SIGNATURE, null))
    }

    @Test
    fun syncTickAlarmSchedulesStandaloneHotWaterBoundariesWithoutSnapshotAndCancelsOnDisable() {
        val mgr = AppWidgetManager.getInstance(app)
        val shadowMgr = Shadows.shadowOf(mgr)
        shadowMgr.createWidget(HotWaterWidgetProvider::class.java, R.layout.widget_hotwater)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals(setOf(WidgetKit.WidgetTarget.HOT_WATER), WidgetKit.activeTimeAwareWidgets(app))

        val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAm = Shadows.shadowOf(am)
        val winterDay = LocalDate.of(2026, 12, 27)

        // 1. Before morning window start with snap == null -> schedules 07:00
        val startTick = WidgetKit.syncTickAlarm(app, snap = null, st = Settings(), now = winterDay.atTime(6, 30))
        assertEquals(winterDay.atTime(7, 0), startTick)
        val startIntent = scheduledTickIntent()
        assertEquals(setOf(WidgetKit.WidgetTarget.HOT_WATER), scheduledTargets(startIntent))
        assertFalse(startIntent.getBooleanExtra(WidgetTickReceiver.EXTRA_IS_ROLLOVER, true))

        // 2. Inside morning window -> schedules ending-soon boundary 08:10
        val endingTick = WidgetKit.syncTickAlarm(app, snap = null, st = Settings(), now = winterDay.atTime(7, 15))
        assertEquals(winterDay.atTime(8, 10), endingTick)
        assertEquals(setOf(WidgetKit.WidgetTarget.HOT_WATER), scheduledTargets(scheduledTickIntent()))

        // 3. Inside ending-soon window -> schedules window end 08:30
        val endTick = WidgetKit.syncTickAlarm(app, snap = null, st = Settings(), now = winterDay.atTime(8, 15))
        assertEquals(winterDay.atTime(8, 30), endTick)
        assertEquals(setOf(WidgetKit.WidgetTarget.HOT_WATER), scheduledTargets(scheduledTickIntent()))

        // 4. Late evening -> schedules midnight 00:00 end of evening window as rollover
        val midnightTick = WidgetKit.syncTickAlarm(app, snap = null, st = Settings(), now = winterDay.atTime(23, 45))
        assertEquals(winterDay.plusDays(1).atTime(0, 0), midnightTick)
        val midnightIntent = scheduledTickIntent()
        assertEquals(setOf(WidgetKit.WidgetTarget.HOT_WATER), scheduledTargets(midnightIntent))
        assertTrue(midnightIntent.getBooleanExtra(WidgetTickReceiver.EXTRA_IS_ROLLOVER, false))

        // 5. Disabling the last HotWater widget cancels the shared tick alarm
        HotWaterWidgetProvider().onDisabled(app)
        assertNull(shadowAm.peekNextScheduledAlarm())
    }

    @Test
    fun widgetTickReceiverHydratesHotWaterBeforeRebuildingOnColdStart() {
        runBlocking { app.repo.load() }
        val mgr = AppWidgetManager.getInstance(app)
        val shadowMgr = Shadows.shadowOf(mgr)
        val widgetId = shadowMgr.createWidget(HotWaterWidgetProvider::class.java, R.layout.widget_hotwater)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        mgr.updateAppWidgetOptions(
            widgetId,
            Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 240)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 72)
            },
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val gate = CompletableDeferred<Unit>()
        val boundState =
            HotWaterState(
                isBound = true,
                config = HotWaterConfig(houseName = "紫荆2号楼", dormitoryNo = "408"),
                phase = HotWaterPhase.IDLE,
                canUseAmount = 1234,
                lastCheckAt = 1_700_000_000_000L,
            )
        val fake = TickHydratingHotWaterAdapter(hydratedState = boundState, gate = gate)
        app.setHotWaterForTest(fake)

        try {
            val initialView = shadowMgr.getViewFor(widgetId)
            val tickIntent =
                Intent(WidgetTickReceiver.ACTION_TICK)
                    .putExtra(WidgetTickReceiver.EXTRA_TARGETS, arrayOf(WidgetKit.WidgetTarget.HOT_WATER.name))
                    .putExtra(WidgetTickReceiver.EXTRA_IS_ROLLOVER, false)
                    .putExtra(WidgetTickReceiver.EXTRA_SCHEDULED_EPOCH_DAY, LocalDate.now().toEpochDay())

            WidgetTickReceiver().onReceive(app, tickIntent)
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            assertEquals(1, fake.ensureHydratedCalls)
            assertEquals("Must not flash unbound widget before hydration finishes", initialView, shadowMgr.getViewFor(widgetId))

            gate.complete(Unit)
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val updated = shadowMgr.getViewFor(widgetId)
            assertEquals(
                app.getString(R.string.widget_hotwater_btn_open),
                updated.findViewById<TextView>(R.id.hw_action_label).text.toString(),
            )
            assertEquals("紫荆2号楼 408", updated.findViewById<TextView>(R.id.hw_room).text.toString())
        } finally {
            app.setHotWaterForTest(null)
        }
    }

    @Test
    fun planRefreshAndApplyRefreshPlanShortCircuitWhenNoWidgetsExist() {
        val today = LocalDate.now()
        val snap = Snapshot(semesters = listOf(sampleSemester(today)))
        val st = Settings()
        val now = today.atTime(9, 0)
        runBlocking {
            app.repo.load()
            app.repo.replaceAll(snap)
        }

        val sigPrefs = app.getSharedPreferences(WidgetKit.SIG_PREFS_NAME, Context.MODE_PRIVATE)
        val sentinel = "sentinel-no-widgets"
        sigPrefs.edit { putString(WidgetKit.KEY_STATE_SIGNATURE, sentinel) }

        var computeCalls = 0
        var activeQueryCalls = 0
        var todayRefreshes = 0
        var examRefreshes = 0
        var focusRefreshAllCalls = 0
        WidgetKit.onComputeStateSignatureForTest = { computeCalls++ }
        WidgetKit.onQueryActiveWidgetsForTest = { activeQueryCalls++ }
        TodayWidgetProvider.onBuildRowsForTest = { todayRefreshes++ }
        ExamWidgetProvider.onPickStateForTest = { examRefreshes++ }
        FocusWidgetProvider.onRefreshAllForTest = { focusRefreshAllCalls++ }

        assertFalse(WidgetKit.hasActiveWidgets(app))
        assertEquals(1, activeQueryCalls)

        val coldPlan = WidgetKit.planRefresh(app, null, snap, null, st, now)
        assertTrue("Cold-start planRefresh must return empty plan when zero widgets exist", coldPlan.isEmpty)
        assertEquals(0, computeCalls)
        assertEquals("planRefresh must reuse cached active widgets", 1, activeQueryCalls)

        WidgetKit.applyRefreshPlan(
            ctx = app,
            plan =
                WidgetKit.WidgetRefreshPlan(
                    targets = WidgetKit.WidgetTarget.entries.toSet(),
                    rescheduleTick = true,
                    persistSignature = true,
                ),
            snap = snap,
            st = st,
            now = now,
        )
        assertEquals(0, computeCalls)
        assertEquals(0, todayRefreshes)
        assertEquals(0, examRefreshes)
        assertEquals(0, focusRefreshAllCalls)
        assertEquals("applyRefreshPlan must reuse cached active widgets", 1, activeQueryCalls)
        assertEquals(sentinel, sigPrefs.getString(WidgetKit.KEY_STATE_SIGNATURE, null))

        val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        assertNull(Shadows.shadowOf(am).peekNextScheduledAlarm())
    }

    @Test
    fun activeWidgetsCacheInvalidatesOnWidgetAddAndDisable() {
        val today = LocalDate.now()
        val snap = Snapshot(semesters = listOf(sampleSemester(today)))
        val st = Settings()
        val now = today.atTime(9, 0)
        runBlocking {
            app.repo.load()
            app.repo.replaceAll(snap)
        }

        val mgr = AppWidgetManager.getInstance(app)
        val shadowMgr = Shadows.shadowOf(mgr)
        val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAm = Shadows.shadowOf(am)

        // Warm cache with zero widgets
        assertFalse(WidgetKit.hasActiveWidgets(app))

        // Pinning a widget fires onUpdate -> invalidates cache and schedules tick alarm
        awaitAsyncBroadcast {
            shadowMgr.createWidget(TodayWidgetProvider::class.java, R.layout.widget_today)
        }
        assertTrue(WidgetKit.hasActiveWidgets(app))
        assertEquals(setOf(WidgetKit.WidgetTarget.TODAY), WidgetKit.activeTimeAwareWidgets(app))
        assertNotNull(shadowAm.peekNextScheduledAlarm())

        // Disabling the last widget cancels the tick alarm and updates cache to empty
        TodayWidgetProvider().onDisabled(app)
        assertNull(shadowAm.peekNextScheduledAlarm())
        assertFalse(WidgetKit.hasActiveWidgets(app))

        var computeCalls = 0
        WidgetKit.onComputeStateSignatureForTest = { computeCalls++ }
        WidgetKit.applyRefreshPlan(
            ctx = app,
            plan = WidgetKit.WidgetRefreshPlan(targets = setOf(WidgetKit.WidgetTarget.TODAY), rescheduleTick = true),
            snap = snap,
            st = st,
            now = now,
        )
        assertEquals(0, computeCalls)
    }

    @Test
    fun applyRefreshPlanFiltersTargetsToActiveWidgetsAndSkipsDuplicateActiveQueries() {
        val today = LocalDate.now()
        val snap = Snapshot(semesters = listOf(sampleSemester(today)))
        val st = Settings()
        val now = today.atTime(9, 0)
        runBlocking {
            app.repo.load()
            app.repo.replaceAll(snap)
        }

        val mgr = AppWidgetManager.getInstance(app)
        val shadowMgr = Shadows.shadowOf(mgr)
        val todayId =
            awaitAsyncBroadcast {
                shadowMgr.createWidget(TodayWidgetProvider::class.java, R.layout.widget_today)
            }
        val miniOpts =
            Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 220)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 70)
            }
        awaitAsyncBroadcast(count = 1) {
            mgr.updateAppWidgetOptions(todayId, miniOpts)
        }

        // Warm cache once before measuring applyRefreshPlan
        assertEquals(setOf(WidgetKit.WidgetTarget.TODAY), WidgetKit.activeTimeAwareWidgets(app))

        var activeQueryCalls = 0
        var computeCalls = 0
        var todayCount = 0
        var nextCount = 0
        var schedCount = 0
        var examCount = 0
        var todoCount = 0
        var focusRefreshAllCalls = 0
        WidgetKit.onQueryActiveWidgetsForTest = { activeQueryCalls++ }
        WidgetKit.onComputeStateSignatureForTest = { computeCalls++ }
        TodayWidgetProvider.onBuildRowsForTest = { todayCount++ }
        NextWidgetProvider.onPickSummariesForTest = { nextCount++ }
        ScheduleWidgetProvider.onBuildRowsForTest = { schedCount++ }
        ExamWidgetProvider.onPickStateForTest = { examCount++ }
        TodoWidgetProvider.onLoadRowsForTest = { todoCount++ }
        FocusWidgetProvider.onRefreshAllForTest = { focusRefreshAllCalls++ }

        WidgetKit.applyRefreshPlan(
            ctx = app,
            plan =
                WidgetKit.WidgetRefreshPlan(
                    targets = WidgetKit.WidgetTarget.entries.toSet(),
                    rescheduleTick = true,
                    persistSignature = true,
                ),
            snap = snap,
            st = st,
            now = now,
        )

        assertEquals(1, todayCount)
        assertEquals(0, nextCount)
        assertEquals(0, schedCount)
        assertEquals(0, examCount)
        assertEquals(0, todoCount)
        assertEquals(0, focusRefreshAllCalls)
        assertEquals(1, computeCalls)
        assertEquals("applyRefreshPlan and syncTickAlarm must not issue duplicate active-widget queries", 0, activeQueryCalls)
        assertEquals(setOf(WidgetKit.WidgetTarget.TODAY), scheduledTargets(scheduledTickIntent()))
    }

    private class TickHydratingHotWaterAdapter(
        private val hydratedState: HotWaterState,
        private val gate: CompletableDeferred<Unit>,
    ) : HotWaterAdapter {
        private val _state = MutableStateFlow(HotWaterState())
        override val isSupported: Boolean = true
        override val state: StateFlow<HotWaterState> = _state
        var ensureHydratedCalls: Int = 0
            private set

        override fun hydrate() = Unit

        override suspend fun ensureHydrated() {
            ensureHydratedCalls++
            gate.await()
            _state.value = hydratedState
        }

        override suspend fun sendSmsCode(phone: String): HotWaterOpResult = HotWaterOpResult(ok = false, phase = _state.value.phase)

        override suspend fun loginWithPassword(
            phone: String,
            password: String,
        ): HotWaterOpResult = HotWaterOpResult(ok = false, phase = _state.value.phase)

        override suspend fun loginWithSms(
            phone: String,
            code: String,
        ): HotWaterOpResult = HotWaterOpResult(ok = false, phase = _state.value.phase)

        override suspend fun bindWithUserId(
            userId: String,
            uuid: String,
        ): HotWaterOpResult = HotWaterOpResult(ok = false, phase = _state.value.phase)

        override fun unbind() = Unit

        override fun updateArrearsConfig(
            enabled: Boolean,
            thresholdYuan: Int,
        ) = Unit

        override fun updateShowerNotifyEnabled(enabled: Boolean) = Unit

        override fun cachedShowerRecords(): List<HotWaterShowerRecord> = emptyList()

        override suspend fun refreshStatusAndCheckArrears(probeBle: Boolean): HotWaterOpResult = HotWaterOpResult(ok = false, phase = _state.value.phase)

        override suspend fun fetchOrders(
            all: Boolean,
            pageIndex: Int,
        ): HotWaterApiResult<HotWaterOrderPage> = HotWaterApiResult.Ok(HotWaterOrderPage(emptyList()))

        override suspend fun toggleValve(): HotWaterOpResult = HotWaterOpResult(ok = false, phase = _state.value.phase)
    }
}
