package app.goke.widget

import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.model.Course
import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.data.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class WidgetColdStartHydrationTest {
    private lateinit var app: SmokeTestApp

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        WidgetKit.coldStartHydrationTimeoutMs = WidgetKit.COLD_START_HYDRATION_TIMEOUT_MS
        WidgetKit.onColdStartHydrationFinishedForTest = null
        WidgetKit.onAsyncBroadcastFinishedForTest = null
    }

    @After
    fun tearDown() {
        WidgetKit.coldStartHydrationTimeoutMs = WidgetKit.COLD_START_HYDRATION_TIMEOUT_MS
        WidgetKit.onColdStartHydrationFinishedForTest = null
        WidgetKit.onAsyncBroadcastFinishedForTest = null
        ScheduleWidgetProvider.onBuildRowsForTest = null
        TodayWidgetProvider.onBuildRowsForTest = null
        NextWidgetProvider.onPickSummariesForTest = null
        readyFlow().value = true
    }

    @Test
    fun syncTickAlarmWithNullSnapshotDoesNotOverwriteTodayBoundaryAlarm() {
        val day = LocalDate.of(2026, 9, 14)
        val now = day.atTime(8, 0)
        val snap = snapshotWithCourse(day, LocalTime.of(9, 0), LocalTime.of(10, 35))
        val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAm = shadowOf(am)
        val shadowMgr = shadowOf(AppWidgetManager.getInstance(app))

        awaitAsyncBroadcast {
            shadowMgr.createWidget(ScheduleWidgetProvider::class.java, R.layout.widget_schedule)
        }
        val expectedBoundary = day.atTime(9, 0)
        val scheduled = WidgetKit.syncTickAlarm(app, snap, Settings(), now)
        assertEquals(expectedBoundary, scheduled)
        assertEquals(1, shadowAm.scheduledAlarms.size)
        val expectedMillis = expectedBoundary.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals(expectedMillis, shadowAm.peekNextScheduledAlarm()!!.triggerAtMs)

        // Calling syncTickAlarm with snap = null must NOT overwrite the 09:00 alarm with tomorrow 00:01
        assertNull(WidgetKit.syncTickAlarm(app, null, Settings(), now))
        assertEquals(1, shadowAm.scheduledAlarms.size)
        assertEquals(expectedMillis, shadowAm.peekNextScheduledAlarm()!!.triggerAtMs)
    }

    @Test
    fun widgetTickReceiverColdStartHydratesViaGoAsyncAndSchedulesTodayBoundary() =
        runBlocking {
            val today = LocalDate.now()
            val futureStart = LocalTime.of(23, 50)
            val futureEnd = LocalTime.of(23, 59)
            seedSnapshot(snapshotWithCourse(today, futureStart, futureEnd))

            val mgr = AppWidgetManager.getInstance(app)
            val shadowMgr = shadowOf(mgr)
            val nextId = awaitAsyncBroadcast { shadowMgr.createWidget(NextWidgetProvider::class.java, R.layout.widget_next) }
            val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val shadowAm = shadowOf(am)
            am.cancelAll()

            val receiver = WidgetTickReceiver()
            val finished = AtomicBoolean(false)
            WidgetKit.onAsyncBroadcastFinishedForTest = { finishedReceiver ->
                if (finishedReceiver === receiver) finished.set(true)
            }

            val ready = readyFlow()
            ready.value = false

            receiver.onReceive(app, Intent(WidgetTickReceiver.ACTION_TICK))

            assertTrue("WidgetTickReceiver.onReceive must call goAsync() on cold start", shadowOf(receiver).wentAsync())
            Thread.sleep(60)
            assertFalse("PendingResult must stay open while waiting for repo hydration", finished.get())
            assertTrue("No alarm should be scheduled before hydration completes", shadowAm.scheduledAlarms.isEmpty())

            // Complete hydration
            ready.value = true
            waitUntil { finished.get() }
            waitUntil { shadowAm.scheduledAlarms.isNotEmpty() }

            val view = shadowMgr.getViewFor(nextId)
            val title =
                view
                    .findViewById<TextView>(R.id.next_title)
                    ?.text
                    ?.toString()
                    .orEmpty()
            assertEquals("Algorithms", title)

            val expectedTrigger = expectedTodayBoundaryMillis(today, futureStart, futureEnd)
            assertEquals(expectedTrigger, shadowAm.peekNextScheduledAlarm()!!.triggerAtMs)
        }

    @Test
    fun widgetTickReceiverColdStartTimeoutFinishesPendingResultWithoutSchedulingTomorrowAlarm() =
        runBlocking {
            app.repo.load()
            val shadowMgr = shadowOf(AppWidgetManager.getInstance(app))
            awaitAsyncBroadcast {
                shadowMgr.createWidget(ScheduleWidgetProvider::class.java, R.layout.widget_schedule)
            }
            val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val shadowAm = shadowOf(am)
            am.cancelAll()

            val receiver = WidgetTickReceiver()
            val finished = AtomicBoolean(false)
            WidgetKit.onAsyncBroadcastFinishedForTest = { finishedReceiver ->
                if (finishedReceiver === receiver) finished.set(true)
            }
            WidgetKit.coldStartHydrationTimeoutMs = 80L
            readyFlow().value = false

            receiver.onReceive(app, Intent(WidgetTickReceiver.ACTION_TICK))

            assertTrue("WidgetTickReceiver.onReceive must call goAsync() on cold start", shadowOf(receiver).wentAsync())
            waitUntil(timeoutMs = 2_000L) { finished.get() }
            assertTrue("Timeout must not schedule a tomorrow 00:01 alarm", shadowAm.scheduledAlarms.isEmpty())
        }

    @Test
    fun scheduleWidgetProviderColdStartHydratesWithoutFlashingEmptyOrSchedulingTomorrowAlarm() =
        runBlocking {
            val today = LocalDate.now()
            val futureStart = LocalTime.of(23, 50)
            val futureEnd = LocalTime.of(23, 59)
            seedSnapshot(snapshotWithCourse(today, futureStart, futureEnd))

            val mgr = AppWidgetManager.getInstance(app)
            val shadowMgr = shadowOf(mgr)
            val id = awaitAsyncBroadcast { shadowMgr.createWidget(ScheduleWidgetProvider::class.java, R.layout.widget_schedule_mini) }
            awaitAsyncBroadcast {
                mgr.updateAppWidgetOptions(id, miniOptions())
            }

            val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val shadowAm = shadowOf(am)
            am.cancelAll()

            val provider = ScheduleWidgetProvider()
            var buildCalls = 0
            ScheduleWidgetProvider.onBuildRowsForTest = { buildCalls++ }
            val finished = AtomicBoolean(false)
            WidgetKit.onAsyncBroadcastFinishedForTest = { finishedReceiver ->
                if (finishedReceiver === provider) finished.set(true)
            }

            val ready = readyFlow()
            ready.value = false

            provider.onUpdate(app, mgr, intArrayOf(id))

            assertTrue("ScheduleWidgetProvider.onUpdate must call goAsync() on cold start", shadowOf(provider).wentAsync())
            Thread.sleep(60)
            assertEquals("Must not build/push views before hydration", 0, buildCalls)
            assertTrue("Must not schedule tomorrow 00:01 alarm before hydration", shadowAm.scheduledAlarms.isEmpty())
            assertFalse(finished.get())

            ready.value = true
            waitUntil { finished.get() }

            assertEquals(1, buildCalls)
            val view = shadowMgr.getViewFor(id)
            assertEquals("Algorithms", view.findViewById<TextView>(R.id.sched_mini_title)?.text?.toString())
            assertEquals(expectedTodayBoundaryMillis(today, futureStart, futureEnd), shadowAm.peekNextScheduledAlarm()!!.triggerAtMs)
        }

    @Test
    fun nextWidgetProviderColdStartHydratesWithoutFlashingEmptyOrSchedulingTomorrowAlarm() =
        runBlocking {
            val today = LocalDate.now()
            val futureStart = LocalTime.of(23, 50)
            val futureEnd = LocalTime.of(23, 59)
            seedSnapshot(snapshotWithCourse(today, futureStart, futureEnd))

            val mgr = AppWidgetManager.getInstance(app)
            val shadowMgr = shadowOf(mgr)
            val id = awaitAsyncBroadcast { shadowMgr.createWidget(NextWidgetProvider::class.java, R.layout.widget_next) }
            val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val shadowAm = shadowOf(am)
            am.cancelAll()

            val provider = NextWidgetProvider()
            var pickCalls = 0
            NextWidgetProvider.onPickSummariesForTest = { pickCalls++ }
            val finished = AtomicBoolean(false)
            WidgetKit.onAsyncBroadcastFinishedForTest = { finishedReceiver ->
                if (finishedReceiver === provider) finished.set(true)
            }

            val ready = readyFlow()
            ready.value = false

            provider.onUpdate(app, mgr, intArrayOf(id))

            assertTrue("NextWidgetProvider.onUpdate must call goAsync() on cold start", shadowOf(provider).wentAsync())
            Thread.sleep(60)
            assertEquals("Must not pick summaries with null snapshot before hydration", 0, pickCalls)
            assertTrue("Must not schedule tomorrow 00:01 alarm before hydration", shadowAm.scheduledAlarms.isEmpty())
            assertFalse(finished.get())

            ready.value = true
            waitUntil { finished.get() }

            assertEquals(1, pickCalls)
            val view = shadowMgr.getViewFor(id)
            assertEquals("Algorithms", view.findViewById<TextView>(R.id.next_title)?.text?.toString())
            assertEquals(expectedTodayBoundaryMillis(today, futureStart, futureEnd), shadowAm.peekNextScheduledAlarm()!!.triggerAtMs)
        }

    @Test
    fun todayWidgetProviderColdStartHydratesWithoutFlashingEmptyOrSchedulingTomorrowAlarm() =
        runBlocking {
            val today = LocalDate.now()
            val futureStart = LocalTime.of(23, 50)
            val futureEnd = LocalTime.of(23, 59)
            seedSnapshot(snapshotWithCourse(today, futureStart, futureEnd))

            val mgr = AppWidgetManager.getInstance(app)
            val shadowMgr = shadowOf(mgr)
            val id = awaitAsyncBroadcast { shadowMgr.createWidget(TodayWidgetProvider::class.java, R.layout.widget_today_mini) }
            awaitAsyncBroadcast {
                mgr.updateAppWidgetOptions(id, miniOptions())
            }

            val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val shadowAm = shadowOf(am)
            am.cancelAll()

            val provider = TodayWidgetProvider()
            var buildCalls = 0
            TodayWidgetProvider.onBuildRowsForTest = { buildCalls++ }
            val finished = AtomicBoolean(false)
            WidgetKit.onAsyncBroadcastFinishedForTest = { finishedReceiver ->
                if (finishedReceiver === provider) finished.set(true)
            }

            val ready = readyFlow()
            ready.value = false

            provider.onUpdate(app, mgr, intArrayOf(id))

            assertTrue("TodayWidgetProvider.onUpdate must call goAsync() on cold start", shadowOf(provider).wentAsync())
            Thread.sleep(60)
            assertEquals("Must not build/push views before hydration", 0, buildCalls)
            assertTrue("Must not schedule tomorrow 00:01 alarm before hydration", shadowAm.scheduledAlarms.isEmpty())
            assertFalse(finished.get())

            ready.value = true
            waitUntil { finished.get() }

            assertEquals(1, buildCalls)
            val view = shadowMgr.getViewFor(id)
            assertEquals("Algorithms", view.findViewById<TextView>(R.id.today_mini_title)?.text?.toString())
            assertEquals(expectedTodayBoundaryMillis(today, futureStart, futureEnd), shadowAm.peekNextScheduledAlarm()!!.triggerAtMs)
        }

    @Test
    fun examWidgetProviderOptionsChangedColdStartHydratesViaGoAsyncAndRendersRealExam() =
        runBlocking {
            val today = LocalDate.now()
            seedSnapshot(snapshotWithUpcomingExam(today))

            val mgr = AppWidgetManager.getInstance(app)
            val shadowMgr = shadowOf(mgr)
            val id = awaitAsyncBroadcast { shadowMgr.createWidget(ExamWidgetProvider::class.java, R.layout.widget_exam_wide) }

            val finished = CountDownLatch(1)
            val provider = ExamWidgetProvider()
            WidgetKit.onAsyncBroadcastFinishedForTest = { receiver ->
                if (receiver === provider) finished.countDown()
            }

            val ready = readyFlow()
            ready.value = false

            val wideOptions =
                Bundle().apply {
                    putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 320)
                    putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 320)
                    putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 180)
                    putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 180)
                }

            provider.onAppWidgetOptionsChanged(app, mgr, id, wideOptions)

            assertTrue("ExamWidgetProvider.onAppWidgetOptionsChanged must call goAsync() on cold start", shadowOf(provider).wentAsync())
            Thread.sleep(60)
            assertEquals("PendingResult must stay open while waiting for repo hydration", 1L, finished.count)

            ready.value = true
            assertTrue("Async resize must finish after repo becomes ready", finished.await(5, TimeUnit.SECONDS))

            val view = shadowMgr.getViewFor(id)
            assertEquals(View.VISIBLE, view.findViewById<View>(R.id.exam_content_group).visibility)
            assertEquals(View.GONE, view.findViewById<View>(R.id.exam_empty_group).visibility)
            assertEquals("高等数学", view.findViewById<TextView>(R.id.exam_title)?.text?.toString())
        }

    @Test
    fun examWidgetProviderOptionsChangedColdStartTimeoutPreservesPreviousExamView() =
        runBlocking {
            val today = LocalDate.now()
            val snap = snapshotWithUpcomingExam(today)
            seedSnapshot(snap)
            readyFlow().value = true

            val mgr = AppWidgetManager.getInstance(app)
            val shadowMgr = shadowOf(mgr)
            val id = awaitAsyncBroadcast { shadowMgr.createWidget(ExamWidgetProvider::class.java, R.layout.widget_exam_wide) }

            val wideOptions =
                Bundle().apply {
                    putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 320)
                    putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 320)
                    putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 180)
                    putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 180)
                }
            // Pre-populate the widget with a real exam view before simulating a cold-start timeout
            mgr.updateAppWidget(
                id,
                ExamWidgetProvider.build(app, snap, Settings(), size = WidgetKit.sizeClassFor(320, 180)),
            )
            assertEquals(
                "高等数学",
                shadowMgr
                    .getViewFor(id)
                    .findViewById<TextView>(R.id.exam_title)
                    ?.text
                    ?.toString(),
            )

            val finished = CountDownLatch(1)
            val provider = ExamWidgetProvider()
            WidgetKit.onAsyncBroadcastFinishedForTest = { receiver ->
                if (receiver === provider) finished.countDown()
            }
            WidgetKit.coldStartHydrationTimeoutMs = 80L
            readyFlow().value = false
            provider.onAppWidgetOptionsChanged(app, mgr, id, wideOptions)

            assertTrue("ExamWidgetProvider.onAppWidgetOptionsChanged must call goAsync() on cold start", shadowOf(provider).wentAsync())
            assertTrue("PendingResult must finish cleanly on timeout", finished.await(2, TimeUnit.SECONDS))

            val view = shadowMgr.getViewFor(id)
            assertEquals(View.VISIBLE, view.findViewById<View>(R.id.exam_content_group).visibility)
            assertEquals(View.GONE, view.findViewById<View>(R.id.exam_empty_group).visibility)
            assertEquals("高等数学", view.findViewById<TextView>(R.id.exam_title)?.text?.toString())
        }

    private fun expectedTodayBoundaryMillis(
        today: LocalDate,
        start: LocalTime,
        end: LocalTime,
    ): Long {
        val now = LocalDateTime.now()
        val target =
            when {
                today.atTime(start).isAfter(now) -> today.atTime(start)
                today.atTime(end).isAfter(now) -> today.atTime(end)
                else -> today.plusDays(1).atStartOfDay().plusMinutes(1)
            }
        return target.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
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
                id = "sem-cold",
                name = "2026 Fall",
                week1Monday = day.with(DayOfWeek.MONDAY),
                totalWeeks = 18,
                isCurrent = true,
            )
        val course =
            Course(
                id = "c-cold",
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

    private fun snapshotWithUpcomingExam(today: LocalDate): Snapshot {
        val exam =
            Event(
                id = "e-cold-exam",
                title = "考试：高等数学",
                start = today.plusDays(3).atTime(9, 0),
                end = today.plusDays(3).atTime(11, 0),
                location = "教3-208",
                note = "座位号 15",
                kind = EventKind.EXAM,
                source = Source.MANUAL,
            )
        return Snapshot(events = listOf(exam))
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

    private fun <T> awaitAsyncBroadcast(action: () -> T): T {
        val latch = CountDownLatch(1)
        WidgetKit.onAsyncBroadcastFinishedForTest = { _ -> latch.countDown() }
        return try {
            action().also {
                assertTrue("Async widget broadcast did not finish in time", latch.await(5, TimeUnit.SECONDS))
            }
        } finally {
            WidgetKit.onAsyncBroadcastFinishedForTest = null
        }
    }

    private fun waitUntil(
        timeoutMs: Long = 5_000L,
        condition: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(15)
        }
        assertTrue("Condition not met within ${timeoutMs}ms", condition())
    }
}
