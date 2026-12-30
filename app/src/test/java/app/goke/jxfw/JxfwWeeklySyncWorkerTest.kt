package app.goke.jxfw

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.work.BackoffPolicy
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import app.goke.GokeApp
import app.goke.SmokeTestApp
import app.goke.core.campus.JxfwAdapter
import app.goke.core.jxfw.JxfwPlan
import app.goke.sync.PeriodicSync
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        val sp = app.getSharedPreferences(PeriodicSync.GUARD_PREFS_NAME, Context.MODE_PRIVATE)
        sp
            .edit()
            .remove(JxfwWeeklySyncWorker.KEY_GUARD_ENABLED)
            .remove(JxfwWeeklySyncWorker.KEY_SCHEDULE_VERSION)
            .commit()
        val zone = ZoneId.of("Asia/Shanghai")
        val now = ZonedDateTime.of(2026, 4, 19, 20, 0, 0, 0, zone)

        assertTrue(JxfwWeeklySyncWorker.follow(app, enabled = true, now = now))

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
        assertEquals(TimeUnit.HOURS.toMillis(12), periodicity.flexIntervalMillis)
        assertTrue(sp.getBoolean(JxfwWeeklySyncWorker.KEY_GUARD_ENABLED, false))
        assertEquals(
            JxfwWeeklySyncWorker.SCHEDULE_VERSION,
            sp.getInt(JxfwWeeklySyncWorker.KEY_SCHEDULE_VERSION, 0),
        )

        // Repeat call with unchanged enabled state skips WorkManager and preserves the existing work item
        val later = ZonedDateTime.of(2026, 4, 20, 9, 0, 0, 0, zone)
        assertFalse(JxfwWeeklySyncWorker.follow(app, enabled = true, now = later))
        val afterInfos = workManager.getWorkInfosForUniqueWork(JxfwWeeklySyncWorker.WORK_NAME).get()
        assertEquals(1, afterInfos.size)
        assertEquals(work.id, afterInfos.single().id)
    }

    @Test
    fun followDisabledCancelsUniqueWork() {
        val sp = app.getSharedPreferences(PeriodicSync.GUARD_PREFS_NAME, Context.MODE_PRIVATE)
        sp
            .edit()
            .remove(JxfwWeeklySyncWorker.KEY_GUARD_ENABLED)
            .remove(JxfwWeeklySyncWorker.KEY_SCHEDULE_VERSION)
            .commit()

        assertTrue(JxfwWeeklySyncWorker.follow(app, enabled = true))
        assertEquals(
            WorkInfo.State.ENQUEUED,
            workManager
                .getWorkInfosForUniqueWork(JxfwWeeklySyncWorker.WORK_NAME)
                .get()
                .single()
                .state,
        )

        assertTrue(JxfwWeeklySyncWorker.follow(app, enabled = false))

        val infos = workManager.getWorkInfosForUniqueWork(JxfwWeeklySyncWorker.WORK_NAME).get()
        assertTrue(infos.all { it.state == WorkInfo.State.CANCELLED })
        assertFalse(sp.getBoolean(JxfwWeeklySyncWorker.KEY_GUARD_ENABLED, true))
        assertFalse(JxfwWeeklySyncWorker.follow(app, enabled = false))
    }

    @Test
    fun followDisabledFirstCallPersistsGuardAndSkipsSubsequentCalls() {
        val sp = app.getSharedPreferences(PeriodicSync.GUARD_PREFS_NAME, Context.MODE_PRIVATE)
        sp
            .edit()
            .remove(JxfwWeeklySyncWorker.KEY_GUARD_ENABLED)
            .remove(JxfwWeeklySyncWorker.KEY_SCHEDULE_VERSION)
            .commit()

        assertTrue(JxfwWeeklySyncWorker.follow(app, enabled = false))
        assertTrue(sp.contains(JxfwWeeklySyncWorker.KEY_GUARD_ENABLED))
        assertFalse(sp.getBoolean(JxfwWeeklySyncWorker.KEY_GUARD_ENABLED, true))
        assertFalse(JxfwWeeklySyncWorker.follow(app, enabled = false))
    }

    @Test
    fun followMigratesLegacyNoFlexWorkViaUpdateAndSkipsIdempotentCalls() {
        val sp = app.getSharedPreferences(PeriodicSync.GUARD_PREFS_NAME, Context.MODE_PRIVATE)
        sp
            .edit()
            .remove(JxfwWeeklySyncWorker.KEY_GUARD_ENABLED)
            .remove(JxfwWeeklySyncWorker.KEY_SCHEDULE_VERSION)
            .commit()

        val legacyNoFlex =
            PeriodicWorkRequestBuilder<JxfwWeeklySyncWorker>(7, TimeUnit.DAYS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
                .build()
        workManager
            .enqueueUniquePeriodicWork(JxfwWeeklySyncWorker.WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, legacyNoFlex)
            .result
            .get()
        val before = workManager.getWorkInfosForUniqueWork(JxfwWeeklySyncWorker.WORK_NAME).get().single()
        assertEquals(TimeUnit.DAYS.toMillis(7), before.periodicityInfo!!.flexIntervalMillis)

        val zone = ZoneId.of("Asia/Shanghai")
        val now = ZonedDateTime.of(2026, 4, 19, 20, 0, 0, 0, zone)

        // First guarded call migrates existing 7-day no-flex work to 7-day / 12-hour flex via UPDATE
        assertTrue(JxfwWeeklySyncWorker.follow(app, enabled = true, now = now))
        val migrated = workManager.getWorkInfosForUniqueWork(JxfwWeeklySyncWorker.WORK_NAME).get().single()
        assertEquals(before.id, migrated.id)
        assertEquals(WorkInfo.State.ENQUEUED, migrated.state)
        assertEquals(TimeUnit.DAYS.toMillis(7), migrated.periodicityInfo!!.repeatIntervalMillis)
        assertEquals(TimeUnit.HOURS.toMillis(12), migrated.periodicityInfo!!.flexIntervalMillis)
        assertTrue(sp.getBoolean(JxfwWeeklySyncWorker.KEY_GUARD_ENABLED, false))
        assertEquals(
            JxfwWeeklySyncWorker.SCHEDULE_VERSION,
            sp.getInt(JxfwWeeklySyncWorker.KEY_SCHEDULE_VERSION, 0),
        )

        // Repeat call with enabled = true skips WorkManager completely
        val probeReq =
            PeriodicWorkRequestBuilder<JxfwWeeklySyncWorker>(2, TimeUnit.HOURS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
                .build()
        workManager
            .enqueueUniquePeriodicWork(JxfwWeeklySyncWorker.WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, probeReq)
            .result
            .get()
        assertFalse(JxfwWeeklySyncWorker.follow(app, enabled = true, now = now))
        val afterIdempotent = workManager.getWorkInfosForUniqueWork(JxfwWeeklySyncWorker.WORK_NAME).get().single()
        assertEquals(TimeUnit.HOURS.toMillis(2), afterIdempotent.periodicityInfo!!.repeatIntervalMillis)

        // Stale schedule version with enabled = true still migrates via UPDATE
        sp.edit().putInt(JxfwWeeklySyncWorker.KEY_SCHEDULE_VERSION, 0).commit()
        assertTrue(JxfwWeeklySyncWorker.follow(app, enabled = true, now = now))
        val remigrated = workManager.getWorkInfosForUniqueWork(JxfwWeeklySyncWorker.WORK_NAME).get().single()
        assertEquals(TimeUnit.DAYS.toMillis(7), remigrated.periodicityInfo!!.repeatIntervalMillis)
        assertEquals(TimeUnit.HOURS.toMillis(12), remigrated.periodicityInfo!!.flexIntervalMillis)
        assertEquals(
            JxfwWeeklySyncWorker.SCHEDULE_VERSION,
            sp.getInt(JxfwWeeklySyncWorker.KEY_SCHEDULE_VERSION, 0),
        )

        // Toggling off cancels work and suppresses repeat cancellations; toggling back on re-enqueues with 12h flex
        assertTrue(JxfwWeeklySyncWorker.follow(app, enabled = false, now = now))
        assertFalse(JxfwWeeklySyncWorker.follow(app, enabled = false, now = now))
        assertTrue(JxfwWeeklySyncWorker.follow(app, enabled = true, now = now))
        val reenabled = workManager.getWorkInfosForUniqueWork(JxfwWeeklySyncWorker.WORK_NAME).get().single()
        assertEquals(WorkInfo.State.ENQUEUED, reenabled.state)
        assertEquals(TimeUnit.DAYS.toMillis(7), reenabled.periodicityInfo!!.repeatIntervalMillis)
        assertEquals(TimeUnit.HOURS.toMillis(12), reenabled.periodicityInfo!!.flexIntervalMillis)
    }

    @Test
    fun cancelLegacyAlarmCancelsPendingIntentAndAlarmManagerEntryOnce() {
        val sp = app.getSharedPreferences(PeriodicSync.GUARD_PREFS_NAME, Context.MODE_PRIVATE)
        sp.edit().remove(JxfwWeeklySyncWorker.KEY_LEGACY_ALARM_CANCELLED).commit()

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

        assertTrue(JxfwWeeklySyncWorker.cancelLegacyAlarm(app))

        assertTrue(legacyAlarm !in shadowAm.scheduledAlarms)
        val afterPi =
            PendingIntent.getBroadcast(
                app,
                JxfwWeeklySyncWorker.LEGACY_ALARM_CODE,
                legacyIntent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            )
        assertNull(afterPi)
        assertTrue(sp.getBoolean(JxfwWeeklySyncWorker.KEY_LEGACY_ALARM_CANCELLED, false))

        // Subsequent calls return false immediately and skip AlarmManager/PendingIntent IPC
        val probePi =
            PendingIntent.getBroadcast(
                app,
                JxfwWeeklySyncWorker.LEGACY_ALARM_CODE,
                legacyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )!!
        val beforeProbe = shadowAm.scheduledAlarms.toSet()
        am.setInexactRepeating(
            AlarmManager.RTC_WAKEUP,
            System.currentTimeMillis() + TimeUnit.HOURS.toMillis(1),
            AlarmManager.INTERVAL_DAY * 7,
            probePi,
        )
        val probeAlarm = (shadowAm.scheduledAlarms - beforeProbe).single()

        assertFalse(JxfwWeeklySyncWorker.cancelLegacyAlarm(app))
        assertTrue(probeAlarm in shadowAm.scheduledAlarms)
        assertNotNull(
            PendingIntent.getBroadcast(
                app,
                JxfwWeeklySyncWorker.LEGACY_ALARM_CODE,
                legacyIntent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            ),
        )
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
        val original = app.jxfw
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
        app.setJxfwForTest(fake)
        try {
            block()
        } finally {
            app.setJxfwForTest(null)
        }
    }
}
