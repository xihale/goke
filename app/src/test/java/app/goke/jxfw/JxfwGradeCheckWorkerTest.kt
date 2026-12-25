package app.goke.jxfw

import androidx.test.core.app.ApplicationProvider
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import app.goke.GokeApp
import app.goke.SmokeTestApp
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
class JxfwGradeCheckWorkerTest {
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()
    private val workManager get() = WorkManager.getInstance(app)

    @Test
    fun followEnabledSchedules24HourWorkWith4HourFlexAndBatteryConstraint() {
        JxfwGradeCheckWorker.follow(app, enabled = true)

        val infos = workManager.getWorkInfosForUniqueWork(JxfwGradeCheckWorker.WORK_NAME).get()
        assertEquals(1, infos.size)
        val work = infos.single()
        assertEquals(WorkInfo.State.ENQUEUED, work.state)
        assertEquals(NetworkType.CONNECTED, work.constraints.requiredNetworkType)
        assertTrue(work.constraints.requiresBatteryNotLow())
        val periodicity = work.periodicityInfo
        assertNotNull(periodicity)
        assertEquals(TimeUnit.HOURS.toMillis(24), periodicity!!.repeatIntervalMillis)
        assertEquals(TimeUnit.HOURS.toMillis(4), periodicity.flexIntervalMillis)
    }

    @Test
    fun followMigratesLegacyKeepWorkInPlaceViaUpdate() {
        val legacyConstraints =
            Constraints
                .Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
        val legacyRequest =
            PeriodicWorkRequestBuilder<JxfwGradeCheckWorker>(24, TimeUnit.HOURS)
                .setConstraints(legacyConstraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
                .build()
        workManager
            .enqueueUniquePeriodicWork(JxfwGradeCheckWorker.WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, legacyRequest)
            .result
            .get()

        val before = workManager.getWorkInfosForUniqueWork(JxfwGradeCheckWorker.WORK_NAME).get().single()
        assertEquals(NetworkType.CONNECTED, before.constraints.requiredNetworkType)
        assertFalse(before.constraints.requiresBatteryNotLow())
        assertEquals(TimeUnit.HOURS.toMillis(24), before.periodicityInfo!!.repeatIntervalMillis)
        assertEquals(TimeUnit.HOURS.toMillis(24), before.periodicityInfo!!.flexIntervalMillis)

        JxfwGradeCheckWorker.follow(app, enabled = true)

        val afterInfos = workManager.getWorkInfosForUniqueWork(JxfwGradeCheckWorker.WORK_NAME).get()
        assertEquals(1, afterInfos.size)
        val after = afterInfos.single()
        assertEquals(before.id, after.id)
        assertEquals(WorkInfo.State.ENQUEUED, after.state)
        assertEquals(NetworkType.CONNECTED, after.constraints.requiredNetworkType)
        assertTrue(after.constraints.requiresBatteryNotLow())
        assertEquals(TimeUnit.HOURS.toMillis(24), after.periodicityInfo!!.repeatIntervalMillis)
        assertEquals(TimeUnit.HOURS.toMillis(4), after.periodicityInfo!!.flexIntervalMillis)
    }

    @Test
    fun followDisabledCancelsUniqueWork() {
        JxfwGradeCheckWorker.follow(app, enabled = true)
        assertEquals(
            WorkInfo.State.ENQUEUED,
            workManager
                .getWorkInfosForUniqueWork(JxfwGradeCheckWorker.WORK_NAME)
                .get()
                .single()
                .state,
        )

        JxfwGradeCheckWorker.follow(app, enabled = false)

        val infos = workManager.getWorkInfosForUniqueWork(JxfwGradeCheckWorker.WORK_NAME).get()
        assertTrue(infos.all { it.state == WorkInfo.State.CANCELLED })
    }
}
