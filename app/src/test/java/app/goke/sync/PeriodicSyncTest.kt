package app.goke.sync

import android.Manifest
import android.provider.CalendarContract
import androidx.test.core.app.ApplicationProvider
import androidx.work.BackoffPolicy
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import app.goke.GokeApp
import app.goke.SmokeTestApp
import app.goke.calendar.CalendarSyncPrefs
import app.goke.calendar.CalendarSyncStore
import app.goke.calendar.FakeCalendarProvider
import app.goke.calendar.SystemCalendarSync
import app.goke.core.change.Edits
import app.goke.core.model.Task
import app.goke.core.util.Ids
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class PeriodicSyncTest {
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()
    private val workManager get() = WorkManager.getInstance(app)

    @Test
    fun followCalendarEnabledSchedulesContentTriggerAnd6HourFallback() {
        PeriodicSync.followCalendar(app, enabled = true)

        val contentInfos = workManager.getWorkInfosForUniqueWork(PeriodicSync.CAL_CONTENT_WORK_NAME).get()
        assertEquals(1, contentInfos.size)
        val contentWork = contentInfos.single()
        assertEquals(WorkInfo.State.ENQUEUED, contentWork.state)
        assertTrue(contentWork.constraints.requiresBatteryNotLow())
        assertEquals(TimeUnit.SECONDS.toMillis(5), contentWork.constraints.contentTriggerUpdateDelayMillis)
        assertEquals(TimeUnit.MINUTES.toMillis(1), contentWork.constraints.contentTriggerMaxDelayMillis)
        val triggers = contentWork.constraints.contentUriTriggers
        assertEquals(1, triggers.size)
        val trigger = triggers.single()
        assertEquals(CalendarContract.Events.CONTENT_URI, trigger.uri)
        assertTrue(trigger.isTriggeredForDescendants)

        val periodicInfos = workManager.getWorkInfosForUniqueWork(PeriodicSync.CAL_WORK_NAME).get()
        assertEquals(1, periodicInfos.size)
        val periodicWork = periodicInfos.single()
        assertEquals(WorkInfo.State.ENQUEUED, periodicWork.state)
        assertTrue(periodicWork.constraints.requiresBatteryNotLow())
        assertTrue(periodicWork.constraints.contentUriTriggers.isEmpty())
        val periodicity = periodicWork.periodicityInfo
        assertNotNull(periodicity)
        assertEquals(TimeUnit.HOURS.toMillis(6), periodicity!!.repeatIntervalMillis)
    }

    @Test
    fun followCalendarMigratesExisting15MinuteWorkViaUpdate() {
        val legacyRequest =
            PeriodicWorkRequestBuilder<CalendarSyncWorker>(15, TimeUnit.MINUTES)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
                .build()
        workManager
            .enqueueUniquePeriodicWork(PeriodicSync.CAL_WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, legacyRequest)
            .result
            .get()

        val before = workManager.getWorkInfosForUniqueWork(PeriodicSync.CAL_WORK_NAME).get().single()
        assertEquals(TimeUnit.MINUTES.toMillis(15), before.periodicityInfo!!.repeatIntervalMillis)
        assertFalse(before.constraints.requiresBatteryNotLow())

        PeriodicSync.followCalendar(app, enabled = true)

        val afterInfos = workManager.getWorkInfosForUniqueWork(PeriodicSync.CAL_WORK_NAME).get()
        assertEquals(1, afterInfos.size)
        val after = afterInfos.single()
        assertEquals(before.id, after.id)
        assertEquals(WorkInfo.State.ENQUEUED, after.state)
        assertEquals(TimeUnit.HOURS.toMillis(6), after.periodicityInfo!!.repeatIntervalMillis)
        assertTrue(after.constraints.requiresBatteryNotLow())
    }

    @Test
    fun followCalendarDisabledCancelsBothUniqueWorks() {
        PeriodicSync.followCalendar(app, enabled = true)
        assertEquals(
            WorkInfo.State.ENQUEUED,
            workManager
                .getWorkInfosForUniqueWork(PeriodicSync.CAL_WORK_NAME)
                .get()
                .single()
                .state,
        )
        assertEquals(
            WorkInfo.State.ENQUEUED,
            workManager
                .getWorkInfosForUniqueWork(PeriodicSync.CAL_CONTENT_WORK_NAME)
                .get()
                .single()
                .state,
        )

        PeriodicSync.followCalendar(app, enabled = false)

        val periodicInfos = workManager.getWorkInfosForUniqueWork(PeriodicSync.CAL_WORK_NAME).get()
        val contentInfos = workManager.getWorkInfosForUniqueWork(PeriodicSync.CAL_CONTENT_WORK_NAME).get()
        assertTrue(periodicInfos.all { it.state == WorkInfo.State.CANCELLED })
        assertTrue(contentInfos.all { it.state == WorkInfo.State.CANCELLED })
    }

    @Test
    fun contentTriggeredWorkerRearmsContentTriggerOnlyWhenEnabledAndFlagged(): Unit =
        runBlocking {
            app.calendarSync.setEnabled(enabled = true, uiActive = false)
            // 清理 GokeApp 监听可能排入的任务，仅验证 Worker 自身重挂行为
            workManager.cancelUniqueWork(PeriodicSync.CAL_CONTENT_WORK_NAME).result.get()
            workManager.pruneWork().result.get()

            val fallbackWorker = TestListenableWorkerBuilder<CalendarSyncWorker>(app).build()
            assertEquals(ListenableWorker.Result.success(), fallbackWorker.doWork())
            assertTrue(workManager.getWorkInfosForUniqueWork(PeriodicSync.CAL_CONTENT_WORK_NAME).get().isEmpty())

            val contentWorker =
                TestListenableWorkerBuilder<CalendarSyncWorker>(app)
                    .setInputData(workDataOf(PeriodicSync.KEY_CONTENT_TRIGGERED to true))
                    .build()
            assertEquals(ListenableWorker.Result.success(), contentWorker.doWork())

            val rearmed = workManager.getWorkInfosForUniqueWork(PeriodicSync.CAL_CONTENT_WORK_NAME).get()
            assertEquals(1, rearmed.size)
            assertEquals(WorkInfo.State.ENQUEUED, rearmed.single().state)
            assertTrue(rearmed.single().constraints.requiresBatteryNotLow())
            assertEquals(
                CalendarContract.Events.CONTENT_URI,
                rearmed
                    .single()
                    .constraints.contentUriTriggers
                    .single()
                    .uri,
            )

            // 关闭同步后，即使携带 content_triggered 也不再重挂
            app.calendarSync.setEnabled(enabled = false, uiActive = false)
            workManager.cancelUniqueWork(PeriodicSync.CAL_CONTENT_WORK_NAME).result.get()
            workManager.pruneWork().result.get()

            val disabledWorker =
                TestListenableWorkerBuilder<CalendarSyncWorker>(app)
                    .setInputData(workDataOf(PeriodicSync.KEY_CONTENT_TRIGGERED to true))
                    .build()
            assertEquals(ListenableWorker.Result.success(), disabledWorker.doWork())
            assertTrue(workManager.getWorkInfosForUniqueWork(PeriodicSync.CAL_CONTENT_WORK_NAME).get().isEmpty())
        }

    @Test
    fun contentTriggeredWorkerSuppressesEchoAcrossRestartAndExecutesAfterExpiry(): Unit =
        runBlocking {
            app.repo.load()
            Shadows.shadowOf(app).grantPermissions(
                Manifest.permission.READ_CALENDAR,
                Manifest.permission.WRITE_CALENDAR,
            )
            val provider =
                Robolectric
                    .buildContentProvider(FakeCalendarProvider::class.java)
                    .create(CalendarContract.AUTHORITY)
                    .get()
            provider.addCalendar(id = 1L, displayName = "Goke", writable = true)

            val nowMs = AtomicLong(System.currentTimeMillis())
            val prefsName = "cal_worker_echo_${UUID.randomUUID()}"
            val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            val originalCalendarSync = app.calendarSync
            val calSyncField = GokeApp::class.java.getDeclaredField("calendarSync").apply { isAccessible = true }

            try {
                val task =
                    Task(
                        id = Ids.next(),
                        title = "Local Edit Echo Test",
                        due = LocalDate.now().plusDays(1).atTime(16, 0),
                        dueHasTime = true,
                    )
                app.repo.commit(Edits.saveAll(app.repo.snapshot.value, listOf(task), "seed-echo", nowMs.get()))

                val store1 = CalendarSyncStore(app, prefsName)
                store1.writePrefs(
                    CalendarSyncPrefs(
                        enabled = true,
                        selectedCalendarIds = setOf(1L),
                        primaryCalendarId = 1L,
                        exportCourses = false,
                    ),
                )
                val sync1 = SystemCalendarSync(app, app.repo, app.settings, store1, testScope, clock = { nowMs.get() })
                assertEquals(1, sync1.syncNow())
                val deadline = store1.readSuppressWorkerUntil()
                assertTrue(deadline > nowMs.get())

                // Simulate process restart with a fresh CalendarSyncStore and SystemCalendarSync
                val restartedStore = CalendarSyncStore(app, prefsName)
                val restartedSync = SystemCalendarSync(app, app.repo, app.settings, restartedStore, testScope, clock = { nowMs.get() })
                calSyncField.set(app, restartedSync)

                // 1) Content-triggered worker within suppression window (e.g. 5s later): skips syncNow() and re-arms CAL_CONTENT_WORK_NAME
                nowMs.addAndGet(5_000L)
                provider.resetCounters()
                workManager.cancelUniqueWork(PeriodicSync.CAL_CONTENT_WORK_NAME).result.get()
                workManager.pruneWork().result.get()

                val suppressedWorker =
                    TestListenableWorkerBuilder<CalendarSyncWorker>(app)
                        .setInputData(workDataOf(PeriodicSync.KEY_CONTENT_TRIGGERED to true))
                        .build()
                assertEquals(ListenableWorker.Result.success(), suppressedWorker.doWork())
                assertEquals(0, provider.queryCalls.get())
                assertEquals(0, provider.applyBatchCalls.get())
                val rearmedAfterSkip = workManager.getWorkInfosForUniqueWork(PeriodicSync.CAL_CONTENT_WORK_NAME).get()
                assertEquals(1, rearmedAfterSkip.size)
                assertEquals(WorkInfo.State.ENQUEUED, rearmedAfterSkip.single().state)

                // 2) Periodic fallback worker (no KEY_CONTENT_TRIGGERED) during active suppression window: executes syncNow() and does NOT re-arm
                provider.resetCounters()
                workManager.cancelUniqueWork(PeriodicSync.CAL_CONTENT_WORK_NAME).result.get()
                workManager.pruneWork().result.get()

                val fallbackWorker = TestListenableWorkerBuilder<CalendarSyncWorker>(app).build()
                assertEquals(ListenableWorker.Result.success(), fallbackWorker.doWork())
                assertTrue("Expected fallback worker to execute syncNow()", provider.queryCalls.get() > 0)
                assertTrue(workManager.getWorkInfosForUniqueWork(PeriodicSync.CAL_CONTENT_WORK_NAME).get().isEmpty())

                // 3) Content-triggered worker after suppression deadline expires: executes syncNow() and re-arms CAL_CONTENT_WORK_NAME
                nowMs.set(deadline + 1L)
                provider.resetCounters()
                workManager.cancelUniqueWork(PeriodicSync.CAL_CONTENT_WORK_NAME).result.get()
                workManager.pruneWork().result.get()

                val expiredWorker =
                    TestListenableWorkerBuilder<CalendarSyncWorker>(app)
                        .setInputData(workDataOf(PeriodicSync.KEY_CONTENT_TRIGGERED to true))
                        .build()
                assertEquals(ListenableWorker.Result.success(), expiredWorker.doWork())
                assertTrue("Expected expired content worker to execute syncNow()", provider.queryCalls.get() > 0)
                val rearmedAfterExpiry = workManager.getWorkInfosForUniqueWork(PeriodicSync.CAL_CONTENT_WORK_NAME).get()
                assertEquals(1, rearmedAfterExpiry.size)
                assertEquals(WorkInfo.State.ENQUEUED, rearmedAfterExpiry.single().state)
            } finally {
                calSyncField.set(app, originalCalendarSync)
                testScope.cancel()
            }
        }
}
