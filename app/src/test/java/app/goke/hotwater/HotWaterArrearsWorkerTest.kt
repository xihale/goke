package app.goke.hotwater

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import app.goke.GokeApp
import app.goke.SmokeTestApp
import app.goke.core.campus.HotWaterAdapter
import app.goke.sync.PeriodicSync
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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
class HotWaterArrearsWorkerTest {
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()
    private val workManager get() = WorkManager.getInstance(app)

    @Test
    fun followEnabledSchedules6HourWorkWith1HourFlexAndBatteryConstraint() {
        HotWaterArrearsWorker.follow(app, enabled = true)

        val infos = workManager.getWorkInfosForUniqueWork(HotWaterArrearsWorker.WORK_NAME).get()
        assertEquals(1, infos.size)
        val work = infos.single()
        assertEquals(WorkInfo.State.ENQUEUED, work.state)
        assertEquals(NetworkType.CONNECTED, work.constraints.requiredNetworkType)
        assertTrue(work.constraints.requiresBatteryNotLow())
        val periodicity = work.periodicityInfo
        assertNotNull(periodicity)
        assertEquals(TimeUnit.HOURS.toMillis(6), periodicity!!.repeatIntervalMillis)
        assertEquals(TimeUnit.HOURS.toMillis(1), periodicity.flexIntervalMillis)
    }

    @Test
    fun followMigratesLegacyKeepWorkInPlaceViaUpdate() {
        val legacyConstraints =
            Constraints
                .Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
        val legacyRequest =
            PeriodicWorkRequestBuilder<HotWaterArrearsWorker>(6, TimeUnit.HOURS)
                .setConstraints(legacyConstraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build()
        workManager
            .enqueueUniquePeriodicWork(HotWaterArrearsWorker.WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, legacyRequest)
            .result
            .get()

        val before = workManager.getWorkInfosForUniqueWork(HotWaterArrearsWorker.WORK_NAME).get().single()
        assertEquals(NetworkType.CONNECTED, before.constraints.requiredNetworkType)
        assertFalse(before.constraints.requiresBatteryNotLow())
        assertEquals(TimeUnit.HOURS.toMillis(6), before.periodicityInfo!!.repeatIntervalMillis)
        assertEquals(TimeUnit.HOURS.toMillis(6), before.periodicityInfo!!.flexIntervalMillis)

        HotWaterArrearsWorker.follow(app, enabled = true)

        val afterInfos = workManager.getWorkInfosForUniqueWork(HotWaterArrearsWorker.WORK_NAME).get()
        assertEquals(1, afterInfos.size)
        val after = afterInfos.single()
        assertEquals(before.id, after.id)
        assertEquals(WorkInfo.State.ENQUEUED, after.state)
        assertEquals(NetworkType.CONNECTED, after.constraints.requiredNetworkType)
        assertTrue(after.constraints.requiresBatteryNotLow())
        assertEquals(TimeUnit.HOURS.toMillis(6), after.periodicityInfo!!.repeatIntervalMillis)
        assertEquals(TimeUnit.HOURS.toMillis(1), after.periodicityInfo!!.flexIntervalMillis)
    }

    @Test
    fun followDisabledCancelsUniqueWork() {
        HotWaterArrearsWorker.follow(app, enabled = true)
        assertEquals(
            WorkInfo.State.ENQUEUED,
            workManager
                .getWorkInfosForUniqueWork(HotWaterArrearsWorker.WORK_NAME)
                .get()
                .single()
                .state,
        )

        HotWaterArrearsWorker.follow(app, enabled = false)

        val infos = workManager.getWorkInfosForUniqueWork(HotWaterArrearsWorker.WORK_NAME).get()
        assertTrue(infos.all { it.state == WorkInfo.State.CANCELLED })
    }

    @Test
    fun followSkipsIdempotentCallsAndReactsToTransitions() {
        val sp = app.getSharedPreferences(PeriodicSync.GUARD_PREFS_NAME, Context.MODE_PRIVATE)
        sp.edit().remove(HotWaterArrearsWorker.KEY_GUARD_ENABLED).commit()

        assertTrue(HotWaterArrearsWorker.follow(app, enabled = false))
        assertFalse(sp.getBoolean(HotWaterArrearsWorker.KEY_GUARD_ENABLED, true))
        assertFalse(HotWaterArrearsWorker.follow(app, enabled = false))

        assertTrue(HotWaterArrearsWorker.follow(app, enabled = true))
        assertTrue(sp.getBoolean(HotWaterArrearsWorker.KEY_GUARD_ENABLED, false))

        val probeReq =
            PeriodicWorkRequestBuilder<HotWaterArrearsWorker>(2, TimeUnit.HOURS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build()
        workManager
            .enqueueUniquePeriodicWork(HotWaterArrearsWorker.WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, probeReq)
            .result
            .get()
        assertFalse(HotWaterArrearsWorker.follow(app, enabled = true))
        val afterIdempotent = workManager.getWorkInfosForUniqueWork(HotWaterArrearsWorker.WORK_NAME).get().single()
        assertEquals(TimeUnit.HOURS.toMillis(2), afterIdempotent.periodicityInfo!!.repeatIntervalMillis)

        assertTrue(HotWaterArrearsWorker.follow(app, enabled = false))
        assertTrue(workManager.getWorkInfosForUniqueWork(HotWaterArrearsWorker.WORK_NAME).get().all { it.state == WorkInfo.State.CANCELLED })
        assertFalse(HotWaterArrearsWorker.follow(app, enabled = false))

        assertTrue(HotWaterArrearsWorker.follow(app, enabled = true))
        val reenabled = workManager.getWorkInfosForUniqueWork(HotWaterArrearsWorker.WORK_NAME).get().single()
        assertEquals(WorkInfo.State.ENQUEUED, reenabled.state)
        assertEquals(TimeUnit.HOURS.toMillis(6), reenabled.periodicityInfo!!.repeatIntervalMillis)
        assertEquals(TimeUnit.HOURS.toMillis(1), reenabled.periodicityInfo!!.flexIntervalMillis)
    }

    @Test
    fun doWorkRetriesNetworkErrorBelowCapAndReturnsSuccessAtOrAboveCap(): Unit =
        runBlocking {
            val original = app.hotWater
            val fake =
                StubHotWaterAdapter(
                    initialState =
                        HotWaterState(
                            isBound = true,
                            config = HotWaterConfig(arrearsTodoEnabled = true),
                            phase = HotWaterPhase.IDLE,
                        ),
                    refreshResult =
                        HotWaterOpResult(
                            ok = false,
                            phase = HotWaterPhase.ERROR,
                            errorCode = HotWaterErrorCode.NETWORK_ERROR,
                        ),
                )
            setHotWater(app, fake)
            try {
                assertEquals(
                    ListenableWorker.Result.retry(),
                    TestListenableWorkerBuilder<HotWaterArrearsWorker>(app)
                        .setRunAttemptCount(0)
                        .build()
                        .doWork(),
                )
                assertEquals(
                    ListenableWorker.Result.retry(),
                    TestListenableWorkerBuilder<HotWaterArrearsWorker>(app)
                        .setRunAttemptCount(1)
                        .build()
                        .doWork(),
                )
                assertEquals(
                    ListenableWorker.Result.success(),
                    TestListenableWorkerBuilder<HotWaterArrearsWorker>(app)
                        .setRunAttemptCount(2)
                        .build()
                        .doWork(),
                )
                assertEquals(
                    ListenableWorker.Result.success(),
                    TestListenableWorkerBuilder<HotWaterArrearsWorker>(app)
                        .setRunAttemptCount(3)
                        .build()
                        .doWork(),
                )
                assertEquals(4, fake.balanceRefreshCalls)
                assertEquals(0, fake.statusRefreshCalls)
            } finally {
                setHotWater(app, original)
            }
        }

    @Test
    fun doWorkCallsBalanceOnlyRefreshAndSkipsStatusRefresh(): Unit =
        runBlocking {
            val original = app.hotWater
            val fake =
                StubHotWaterAdapter(
                    initialState =
                        HotWaterState(
                            isBound = true,
                            config = HotWaterConfig(arrearsTodoEnabled = true),
                            phase = HotWaterPhase.IDLE,
                        ),
                    refreshResult = HotWaterOpResult(ok = true, phase = HotWaterPhase.IDLE),
                )
            setHotWater(app, fake)
            try {
                assertEquals(
                    ListenableWorker.Result.success(),
                    TestListenableWorkerBuilder<HotWaterArrearsWorker>(app)
                        .setRunAttemptCount(0)
                        .build()
                        .doWork(),
                )
                assertEquals(1, fake.balanceRefreshCalls)
                assertEquals(0, fake.statusRefreshCalls)
            } finally {
                setHotWater(app, original)
            }
        }

    @Test
    fun doWorkReturnsSuccessWithoutRetryOnNonNetworkError(): Unit =
        runBlocking {
            val original = app.hotWater
            val fake =
                StubHotWaterAdapter(
                    initialState =
                        HotWaterState(
                            isBound = true,
                            config = HotWaterConfig(arrearsTodoEnabled = true),
                            phase = HotWaterPhase.IDLE,
                        ),
                    refreshResult =
                        HotWaterOpResult(
                            ok = false,
                            phase = HotWaterPhase.ERROR,
                            errorCode = HotWaterErrorCode.AUTH_FAILED,
                        ),
                )
            setHotWater(app, fake)
            try {
                assertEquals(
                    ListenableWorker.Result.success(),
                    TestListenableWorkerBuilder<HotWaterArrearsWorker>(app)
                        .setRunAttemptCount(0)
                        .build()
                        .doWork(),
                )
                assertEquals(1, fake.balanceRefreshCalls)
                assertEquals(0, fake.statusRefreshCalls)
            } finally {
                setHotWater(app, original)
            }
        }

    private fun setHotWater(
        app: GokeApp,
        adapter: HotWaterAdapter,
    ) {
        GokeApp::class.java
            .getDeclaredField("hotWater")
            .apply { isAccessible = true }
            .set(app, adapter)
    }

    private class StubHotWaterAdapter(
        initialState: HotWaterState,
        private val refreshResult: HotWaterOpResult,
    ) : HotWaterAdapter {
        private val _state = MutableStateFlow(initialState)
        override val isSupported: Boolean = true
        override val state: StateFlow<HotWaterState> = _state

        override fun hydrate() = Unit

        override suspend fun ensureHydrated() = Unit

        override suspend fun sendSmsCode(phone: String): HotWaterOpResult = HotWaterOpResult(ok = false, phase = HotWaterPhase.ERROR, errorCode = HotWaterErrorCode.UNSUPPORTED)

        override suspend fun loginWithPassword(
            phone: String,
            password: String,
        ): HotWaterOpResult = HotWaterOpResult(ok = false, phase = HotWaterPhase.ERROR, errorCode = HotWaterErrorCode.UNSUPPORTED)

        override suspend fun loginWithSms(
            phone: String,
            code: String,
        ): HotWaterOpResult = HotWaterOpResult(ok = false, phase = HotWaterPhase.ERROR, errorCode = HotWaterErrorCode.UNSUPPORTED)

        override suspend fun bindWithUserId(
            userId: String,
            uuid: String,
        ): HotWaterOpResult = HotWaterOpResult(ok = false, phase = HotWaterPhase.ERROR, errorCode = HotWaterErrorCode.UNSUPPORTED)

        override fun unbind() = Unit

        override fun updateArrearsConfig(
            enabled: Boolean,
            thresholdYuan: Int,
        ) = Unit

        override fun updateShowerNotifyEnabled(enabled: Boolean) = Unit

        override fun cachedShowerRecords(): List<HotWaterShowerRecord> = emptyList()

        var statusRefreshCalls = 0
            private set
        var balanceRefreshCalls = 0
            private set

        override suspend fun refreshStatusAndCheckArrears(probeBle: Boolean): HotWaterOpResult {
            statusRefreshCalls++
            return refreshResult
        }

        override suspend fun refreshBalanceAndCheckArrears(): HotWaterOpResult {
            balanceRefreshCalls++
            return refreshResult
        }

        override suspend fun fetchOrders(
            all: Boolean,
            pageIndex: Int,
        ): HotWaterApiResult<HotWaterOrderPage> = HotWaterApiResult.Err(HotWaterErrorCode.UNSUPPORTED)

        override suspend fun toggleValve(): HotWaterOpResult = HotWaterOpResult(ok = false, phase = HotWaterPhase.ERROR, errorCode = HotWaterErrorCode.UNSUPPORTED)
    }
}
