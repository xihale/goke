package app.goke.sync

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
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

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
}
