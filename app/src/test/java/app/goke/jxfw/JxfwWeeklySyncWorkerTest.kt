package app.goke.jxfw

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import app.goke.GokeApp
import app.goke.SmokeTestApp
import app.goke.core.campus.JxfwAdapter
import app.goke.core.jxfw.JxfwPlan
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class JxfwWeeklySyncWorkerTest {
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()
    private val workManager get() = WorkManager.getInstance(app)

    @Test
    fun computeInitialDelayTargetsNextSunday2100() {
        val zone = ZoneId.of("Asia/Shanghai")

        // 2026-04-15 is Wednesday 10:00 -> next Sunday 2026-04-19 21:00 (4 days + 11 hours)
        val wednesday = ZonedDateTime.of(2026, 4, 15, 10, 0, 0, 0, zone)
        assertEquals(
            TimeUnit.DAYS.toMillis(4) + TimeUnit.HOURS.toMillis(11),
            JxfwWeeklySyncWorker.computeInitialDelayMillis(wednesday),
        )

        // Sunday 20:30 -> same day 21:00 (30 minutes)
        val sundayBefore = ZonedDateTime.of(2026, 4, 19, 20, 30, 0, 0, zone)
        assertEquals(
            TimeUnit.MINUTES.toMillis(30),
            JxfwWeeklySyncWorker.computeInitialDelayMillis(sundayBefore),
        )

        // Sunday 21:00 exact -> 0 ms
        val sundayExact = ZonedDateTime.of(2026, 4, 19, 21, 0, 0, 0, zone)
        assertEquals(
            0L,
            JxfwWeeklySyncWorker.computeInitialDelayMillis(sundayExact),
        )

        // Sunday 21:01 -> next Sunday 21:00 (7 days - 1 minute)
        val sundayAfter = ZonedDateTime.of(2026, 4, 19, 21, 1, 0, 0, zone)
        assertEquals(
            TimeUnit.DAYS.toMillis(7) - TimeUnit.MINUTES.toMillis(1),
            JxfwWeeklySyncWorker.computeInitialDelayMillis(sundayAfter),
        )
    }

    @Test
    fun followEnabledSchedules7DayConstrainedWorkAndKeepsExisting() {
        val zone = ZoneId.of("Asia/Shanghai")
        val now = ZonedDateTime.of(2026, 4, 19, 20, 0, 0, 0, zone)

        JxfwWeeklySyncWorker.follow(app, enabled = true, now = now)

        val infos = workManager.getWorkInfosForUniqueWork(JxfwWeeklySyncWorker.WORK_NAME).get()
        assertEquals(1, infos.size)
        val work = infos.single()
        assertEquals(WorkInfo.State.ENQUEUED, work.state)
        assertEquals(NetworkType.CONNECTED, work.constraints.requiredNetworkType)
        assertTrue(work.constraints.requiresBatteryNotLow())
        assertEquals(TimeUnit.HOURS.toMillis(1), work.initialDelayMillis)
        val periodicity = work.periodicityInfo
        assertNotNull(periodicity)
        assertEquals(TimeUnit.DAYS.toMillis(7), periodicity!!.repeatIntervalMillis)

        // Re-enabling uses KEEP policy and preserves the existing work item
        val later = ZonedDateTime.of(2026, 4, 20, 9, 0, 0, 0, zone)
        JxfwWeeklySyncWorker.follow(app, enabled = true, now = later)
        val afterInfos = workManager.getWorkInfosForUniqueWork(JxfwWeeklySyncWorker.WORK_NAME).get()
        assertEquals(1, afterInfos.size)
        assertEquals(work.id, afterInfos.single().id)
    }

    @Test
    fun followDisabledCancelsUniqueWork() {
        JxfwWeeklySyncWorker.follow(app, enabled = true)
        assertEquals(
            WorkInfo.State.ENQUEUED,
            workManager
                .getWorkInfosForUniqueWork(JxfwWeeklySyncWorker.WORK_NAME)
                .get()
                .single()
                .state,
        )

        JxfwWeeklySyncWorker.follow(app, enabled = false)

        val infos = workManager.getWorkInfosForUniqueWork(JxfwWeeklySyncWorker.WORK_NAME).get()
        assertTrue(infos.all { it.state == WorkInfo.State.CANCELLED })
    }

    @Test
    fun cancelLegacyAlarmCancelsPendingIntentAndAlarmManagerEntry() {
        val am = app.getSystemService(AlarmManager::class.java)!!
        val shadowAm = shadowOf(am)
        val legacyIntent = Intent().setComponent(ComponentName(app, JxfwWeeklySyncWorker.LEGACY_RECEIVER_CLASS))
        val legacyPi =
            PendingIntent.getBroadcast(
                app,
                JxfwWeeklySyncWorker.LEGACY_ALARM_CODE,
                legacyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )!!
        val previousAlarms = shadowAm.scheduledAlarms.toSet()
        am.setInexactRepeating(
            AlarmManager.RTC_WAKEUP,
            System.currentTimeMillis() + TimeUnit.HOURS.toMillis(1),
            AlarmManager.INTERVAL_DAY * 7,
            legacyPi,
        )
        val legacyAlarm = (shadowAm.scheduledAlarms - previousAlarms).single()

        JxfwWeeklySyncWorker.cancelLegacyAlarm(app)

        assertTrue(legacyAlarm !in shadowAm.scheduledAlarms)
        val afterPi =
            PendingIntent.getBroadcast(
                app,
                JxfwWeeklySyncWorker.LEGACY_ALARM_CODE,
                legacyIntent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            )
        assertNull(afterPi)

        // Calling again when no legacy alarm exists is a safe no-op
        JxfwWeeklySyncWorker.cancelLegacyAlarm(app)
    }

    @Test
    fun doWorkSkipsWhenUnsupportedLoggedOutOrAutoSyncOff(): Unit =
        runBlocking {
            app.repo.load()
            val cases =
                listOf(
                    Triple(false, "student", true),
                    Triple(true, null, true),
                    Triple(true, "student", false),
                )
            for ((supported, username, autoSync) in cases) {
                var hydrateCalls = 0
                var weeklySyncCalls = 0
                withFakeJxfw(
                    isSupported = supported,
                    state = JxfwState(username = username, autoSync = autoSync),
                    onHydrate = { hydrateCalls++ },
                    onWeeklySync = {
                        weeklySyncCalls++
                        null
                    },
                ) {
                    val worker = TestListenableWorkerBuilder<JxfwWeeklySyncWorker>(app).build()
                    assertEquals(ListenableWorker.Result.success(), worker.doWork())
                    assertEquals(1, hydrateCalls)
                    assertEquals(0, weeklySyncCalls)
                }
            }
        }

    @Test
    fun doWorkRunsWeeklySyncWithAutoTrueWhenEligible(): Unit =
        runBlocking {
            app.repo.load()
            var hydrateCalls = 0
            val autoArgs = mutableListOf<Boolean>()
            withFakeJxfw(
                isSupported = true,
                state = JxfwState(username = "student", autoSync = true),
                onHydrate = { hydrateCalls++ },
                onWeeklySync = { auto ->
                    autoArgs += auto
                    null
                },
            ) {
                val worker = TestListenableWorkerBuilder<JxfwWeeklySyncWorker>(app).build()
                assertEquals(ListenableWorker.Result.success(), worker.doWork())
                assertEquals(1, hydrateCalls)
                assertEquals(listOf(true), autoArgs)
            }
        }

    @Test
    fun doWorkRetriesOnlyNetworkErrorsBelowMaxAttempts(): Unit =
        runBlocking {
            app.repo.load()
            val retryCases =
                listOf(
                    Triple(JxfwException.Kind.NETWORK, 0, ListenableWorker.Result.retry()),
                    Triple(JxfwException.Kind.NETWORK, 1, ListenableWorker.Result.retry()),
                    Triple(JxfwException.Kind.NETWORK, 2, ListenableWorker.Result.success()),
                    Triple(JxfwException.Kind.CREDENTIALS, 0, ListenableWorker.Result.success()),
                    Triple(JxfwException.Kind.CAPTCHA, 0, ListenableWorker.Result.success()),
                    Triple(JxfwException.Kind.SMS, 0, ListenableWorker.Result.success()),
                )
            for ((kind, attemptCount, expected) in retryCases) {
                withFakeJxfw(
                    isSupported = true,
                    state = JxfwState(username = "student", autoSync = true),
                    onWeeklySync = { throw JxfwException("err-$kind", kind) },
                ) {
                    val worker =
                        TestListenableWorkerBuilder<JxfwWeeklySyncWorker>(app)
                            .setRunAttemptCount(attemptCount)
                            .build()
                    assertEquals("kind=$kind attempt=$attemptCount", expected, worker.doWork())
                }
            }
        }

    private suspend fun withFakeJxfw(
        isSupported: Boolean,
        state: JxfwState,
        onHydrate: () -> Unit = {},
        onWeeklySync: suspend (Boolean) -> JxfwPlan?,
        block: suspend () -> Unit,
    ) {
        val field = GokeApp::class.java.getDeclaredField("jxfw").apply { isAccessible = true }
        val original = field.get(app) as JxfwAdapter
        val stateFlow = MutableStateFlow(state)
        val fake =
            object : JxfwAdapter by original {
                override val isSupported: Boolean = isSupported
                override val state: StateFlow<JxfwState> = stateFlow

                override fun hydrate() {
                    onHydrate()
                }

                override suspend fun weeklySync(auto: Boolean): JxfwPlan? = onWeeklySync(auto)
            }
        field.set(app, fake)
        try {
            block()
        } finally {
            field.set(app, original)
        }
    }
}
