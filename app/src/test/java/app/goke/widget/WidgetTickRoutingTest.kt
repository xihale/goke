package app.goke.widget

import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.SizeF
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.model.Course
import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.PeriodTime
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.data.Settings
import app.goke.fireBroadcast
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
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
        WidgetKit.onComputeStateSignatureForTest = null
        WidgetKit.onAsyncBroadcastFinishedForTest = null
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
        val todayId = shadowMgr.createWidget(TodayWidgetProvider::class.java, R.layout.widget_today)
        val nextId = shadowMgr.createWidget(NextWidgetProvider::class.java, R.layout.widget_next)
        val schedId = shadowMgr.createWidget(ScheduleWidgetProvider::class.java, R.layout.widget_schedule)
        val weeklyId = shadowMgr.createWidget(WeeklyTimetableWidgetProvider::class.java, R.layout.widget_weekly_timetable)
        val todoId = shadowMgr.createWidget(TodoWidgetProvider::class.java, R.layout.widget_todo)
        val parcelId = shadowMgr.createWidget(ParcelWidgetProvider::class.java, R.layout.widget_parcel)
        val examId = shadowMgr.createWidget(ExamWidgetProvider::class.java, R.layout.widget_exam_wide)
        val countdownId = shadowMgr.createWidget(CountdownWidgetProvider::class.java, R.layout.widget_countdown_wide)
        val focusId = shadowMgr.createWidget(FocusWidgetProvider::class.java, R.layout.widget_focus)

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
        return intArrayOf(todayId, nextId, schedId, weeklyId, todoId, parcelId, examId, countdownId, focusId)
    }

    private fun awaitAsyncBroadcast(
        count: Int = 1,
        action: () -> Unit,
    ) {
        val latch = CountDownLatch(count)
        WidgetKit.onAsyncBroadcastFinishedForTest = { latch.countDown() }
        try {
            action()
            assertTrue("Async widget broadcast did not finish in time", latch.await(5, TimeUnit.SECONDS))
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
        assertEquals(WidgetKit.WidgetTarget.entries.toSet(), scheduledTargets(rolloverIntent))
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
        receiver.onReceive(app, eventTickIntent)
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
        receiver.onReceive(app, examTickIntent)
        assertEquals(0, todayCount)
        assertEquals(0, nextCount)
        assertEquals(0, schedCount)
        assertEquals(0, weeklyCount)
        assertEquals(0, todoCount)
        assertEquals(0, parcelCount)
        assertEquals(1, examCount)

        // 3. Missing extras -> falls back to full rollover across all 7 providers
        resetCounts()
        receiver.onReceive(app, Intent(WidgetTickReceiver.ACTION_TICK))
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
        receiver.onReceive(app, delayedIntent)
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
        val currentWeekId = shadowMgr.createWidget(WeeklyTimetableWidgetProvider::class.java, R.layout.widget_weekly_timetable)
        val nextWeekId = shadowMgr.createWidget(WeeklyTimetableWidgetProvider::class.java, R.layout.widget_weekly_timetable)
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
        receiver.onReceive(app, intradayIntent)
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
        receiver.onReceive(app, rolloverIntent)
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
}
