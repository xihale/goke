package app.goke.sync

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.provider.CalendarContract
import androidx.test.core.app.ApplicationProvider
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import app.goke.GokeApp
import app.goke.SmokeTestApp
import app.goke.calendar.CalendarSubscriptionManager
import app.goke.calendar.CalendarSubscriptionStore
import app.goke.calendar.CalendarSyncPrefs
import app.goke.calendar.CalendarSyncResult
import app.goke.calendar.CalendarSyncStore
import app.goke.calendar.FakeCalendarProvider
import app.goke.calendar.IcsFeedClient
import app.goke.calendar.IcsFetchErrorCode
import app.goke.calendar.IcsFetchResult
import app.goke.calendar.SystemCalendarSync
import app.goke.core.change.Edits
import app.goke.core.model.Attachment
import app.goke.core.model.Task
import app.goke.core.subscription.SubscriptionRefreshInterval
import app.goke.core.sync.WebDavClient
import app.goke.core.sync.WebDavHttpRequest
import app.goke.core.sync.WebDavHttpResponse
import app.goke.core.sync.WebDavTransport
import app.goke.core.util.Ids
import app.goke.data.MintDb
import app.goke.data.Repository
import app.goke.data.WebDavCredentialVault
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
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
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
        assertEquals(TimeUnit.SECONDS.toMillis(60), contentWork.constraints.contentTriggerUpdateDelayMillis)
        assertEquals(TimeUnit.MINUTES.toMillis(15), contentWork.constraints.contentTriggerMaxDelayMillis)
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
        assertEquals(TimeUnit.HOURS.toMillis(1), periodicity.flexIntervalMillis)
    }

    @Test
    fun followCalendarMigratesExisting15MinuteWorkViaUpdate() {
        val sp = app.getSharedPreferences(PeriodicSync.GUARD_PREFS_NAME, Context.MODE_PRIVATE)
        sp
            .edit()
            .remove(PeriodicSync.KEY_CAL_SYNC_ENABLED)
            .remove(PeriodicSync.KEY_CAL_SCHEDULE_VERSION)
            .commit()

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

        assertTrue(PeriodicSync.followCalendar(app, enabled = true))

        val afterInfos = workManager.getWorkInfosForUniqueWork(PeriodicSync.CAL_WORK_NAME).get()
        assertEquals(1, afterInfos.size)
        val after = afterInfos.single()
        assertEquals(before.id, after.id)
        assertEquals(WorkInfo.State.ENQUEUED, after.state)
        assertEquals(TimeUnit.HOURS.toMillis(6), after.periodicityInfo!!.repeatIntervalMillis)
        assertEquals(TimeUnit.HOURS.toMillis(1), after.periodicityInfo!!.flexIntervalMillis)
        assertTrue(after.constraints.requiresBatteryNotLow())
        assertEquals(PeriodicSync.CAL_SCHEDULE_VERSION, sp.getInt(PeriodicSync.KEY_CAL_SCHEDULE_VERSION, 0))
    }

    @Test
    fun followCalendarMigratesLegacyNoFlexWorkOnceAndSkipsIdempotentUpdates() {
        val sp = app.getSharedPreferences(PeriodicSync.GUARD_PREFS_NAME, Context.MODE_PRIVATE)
        sp
            .edit()
            .remove(PeriodicSync.KEY_CAL_SYNC_ENABLED)
            .remove(PeriodicSync.KEY_CAL_SCHEDULE_VERSION)
            .commit()

        val legacyNoFlex =
            PeriodicWorkRequestBuilder<CalendarSyncWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
                .build()
        workManager
            .enqueueUniquePeriodicWork(PeriodicSync.CAL_WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, legacyNoFlex)
            .result
            .get()
        val before = workManager.getWorkInfosForUniqueWork(PeriodicSync.CAL_WORK_NAME).get().single()
        assertEquals(TimeUnit.HOURS.toMillis(6), before.periodicityInfo!!.flexIntervalMillis)

        // First call migrates legacy 6h no-flex work to 6h/1h flex and persists guard state + version
        assertTrue(PeriodicSync.followCalendar(app, enabled = true))
        val migrated = workManager.getWorkInfosForUniqueWork(PeriodicSync.CAL_WORK_NAME).get().single()
        assertEquals(before.id, migrated.id)
        assertEquals(TimeUnit.HOURS.toMillis(6), migrated.periodicityInfo!!.repeatIntervalMillis)
        assertEquals(TimeUnit.HOURS.toMillis(1), migrated.periodicityInfo!!.flexIntervalMillis)
        assertTrue(sp.getBoolean(PeriodicSync.KEY_CAL_SYNC_ENABLED, false))
        assertEquals(PeriodicSync.CAL_SCHEDULE_VERSION, sp.getInt(PeriodicSync.KEY_CAL_SCHEDULE_VERSION, 0))

        // Repeat call with enabled = true skips WorkManager completely
        val probeReq =
            PeriodicWorkRequestBuilder<CalendarSyncWorker>(2, TimeUnit.HOURS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
                .build()
        workManager
            .enqueueUniquePeriodicWork(PeriodicSync.CAL_WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, probeReq)
            .result
            .get()
        assertFalse(PeriodicSync.followCalendar(app, enabled = true))
        val afterIdempotent = workManager.getWorkInfosForUniqueWork(PeriodicSync.CAL_WORK_NAME).get().single()
        assertEquals(TimeUnit.HOURS.toMillis(2), afterIdempotent.periodicityInfo!!.repeatIntervalMillis)

        // If schedule version is stale, enabled = true still migrates via UPDATE
        sp.edit().putInt(PeriodicSync.KEY_CAL_SCHEDULE_VERSION, 1).commit()
        assertTrue(PeriodicSync.followCalendar(app, enabled = true))
        val remigrated = workManager.getWorkInfosForUniqueWork(PeriodicSync.CAL_WORK_NAME).get().single()
        assertEquals(TimeUnit.HOURS.toMillis(6), remigrated.periodicityInfo!!.repeatIntervalMillis)
        assertEquals(TimeUnit.HOURS.toMillis(1), remigrated.periodicityInfo!!.flexIntervalMillis)

        // Toggling off cancels work, persists false, and suppresses repeat cancellations
        assertTrue(PeriodicSync.followCalendar(app, enabled = false))
        assertFalse(sp.getBoolean(PeriodicSync.KEY_CAL_SYNC_ENABLED, true))
        assertTrue(workManager.getWorkInfosForUniqueWork(PeriodicSync.CAL_WORK_NAME).get().all { it.state == WorkInfo.State.CANCELLED })
        assertFalse(PeriodicSync.followCalendar(app, enabled = false))

        // Toggling back on re-enqueues work with 1h flex
        assertTrue(PeriodicSync.followCalendar(app, enabled = true))
        val reenabled = workManager.getWorkInfosForUniqueWork(PeriodicSync.CAL_WORK_NAME).get().single()
        assertEquals(WorkInfo.State.ENQUEUED, reenabled.state)
        assertEquals(TimeUnit.HOURS.toMillis(1), reenabled.periodicityInfo!!.flexIntervalMillis)
    }

    @Test
    fun followCalendarMigratesContentTriggerDelaysViaReplace() {
        val sp = app.getSharedPreferences(PeriodicSync.GUARD_PREFS_NAME, Context.MODE_PRIVATE)
        sp
            .edit()
            .putBoolean(PeriodicSync.KEY_CAL_SYNC_ENABLED, true)
            .putInt(PeriodicSync.KEY_CAL_SCHEDULE_VERSION, 2)
            .commit()

        val legacyContentConstraints =
            Constraints
                .Builder()
                .addContentUriTrigger(CalendarContract.Events.CONTENT_URI, true)
                .setRequiresBatteryNotLow(true)
                .setTriggerContentUpdateDelay(5, TimeUnit.SECONDS)
                .setTriggerContentMaxDelay(1, TimeUnit.MINUTES)
                .build()
        val legacyContentRequest =
            OneTimeWorkRequestBuilder<CalendarSyncWorker>()
                .setConstraints(legacyContentConstraints)
                .setInputData(workDataOf(PeriodicSync.KEY_CONTENT_TRIGGERED to true))
                .build()
        workManager
            .enqueueUniqueWork(PeriodicSync.CAL_CONTENT_WORK_NAME, ExistingWorkPolicy.REPLACE, legacyContentRequest)
            .result
            .get()

        val before = workManager.getWorkInfosForUniqueWork(PeriodicSync.CAL_CONTENT_WORK_NAME).get().single()
        assertEquals(TimeUnit.SECONDS.toMillis(5), before.constraints.contentTriggerUpdateDelayMillis)
        assertEquals(TimeUnit.MINUTES.toMillis(1), before.constraints.contentTriggerMaxDelayMillis)

        assertTrue(PeriodicSync.followCalendar(app, enabled = true))

        val afterInfos = workManager.getWorkInfosForUniqueWork(PeriodicSync.CAL_CONTENT_WORK_NAME).get()
        val activeAfter = afterInfos.single { it.state == WorkInfo.State.ENQUEUED }
        assertEquals(TimeUnit.SECONDS.toMillis(60), activeAfter.constraints.contentTriggerUpdateDelayMillis)
        assertEquals(TimeUnit.MINUTES.toMillis(15), activeAfter.constraints.contentTriggerMaxDelayMillis)
        assertEquals(PeriodicSync.CAL_SCHEDULE_VERSION, sp.getInt(PeriodicSync.KEY_CAL_SCHEDULE_VERSION, 0))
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
                assertEquals(CalendarSyncResult.Synced(1), sync1.syncNow())
                val deadline = store1.readSuppressWorkerUntil()
                assertTrue(deadline > nowMs.get())

                // Simulate process restart with a fresh CalendarSyncStore and SystemCalendarSync
                val restartedStore = CalendarSyncStore(app, prefsName)
                val restartedSync = SystemCalendarSync(app, app.repo, app.settings, restartedStore, testScope, clock = { nowMs.get() })
                app.setCalendarSyncForTest(restartedSync)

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
                app.setCalendarSyncForTest(null)
                testScope.cancel()
            }
        }

    @Test
    fun contentTriggeredWorkerPreFiltersUnselectedCalendarsCloudWriteBacksAndRunsOnWatchedEdits(): Unit =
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
            provider.addCalendar(id = 99L, displayName = "Other App Calendar", writable = true)

            val nowMs = AtomicLong(System.currentTimeMillis())
            val prefsName = "cal_worker_prefilter_${UUID.randomUUID()}"
            val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

            try {
                val startMillis = nowMs.get() + TimeUnit.HOURS.toMillis(3)
                val watchedUri =
                    provider.insert(
                        CalendarContract.Events.CONTENT_URI,
                        ContentValues().apply {
                            put(CalendarContract.Events.CALENDAR_ID, 1L)
                            put(CalendarContract.Events.TITLE, "Watched Seminar")
                            put(CalendarContract.Events.DTSTART, startMillis)
                            put(CalendarContract.Events.DTEND, startMillis + TimeUnit.HOURS.toMillis(1))
                            put(CalendarContract.Events.ALL_DAY, 0)
                        },
                    )!!
                val watchedEventId = ContentUris.parseId(watchedUri)

                val store = CalendarSyncStore(app, prefsName)
                store.writePrefs(
                    CalendarSyncPrefs(
                        enabled = true,
                        selectedCalendarIds = setOf(1L),
                        primaryCalendarId = 1L,
                        exportCourses = false,
                    ),
                )
                val sync = SystemCalendarSync(app, app.repo, app.settings, store, testScope, clock = { nowMs.get() })
                app.setCalendarSyncForTest(sync)

                // Initial sync pulls watched event and persists baseline watermark
                assertEquals(CalendarSyncResult.Synced(1), sync.syncNow())
                assertTrue(
                    app.repo.snapshot.value.tasks
                        .any { it.title == "Watched Seminar" },
                )
                nowMs.addAndGet(SystemCalendarSync.SELF_WRITE_SUPPRESSION_WINDOW_MS + 1_000L)

                // 1) Edit on unselected calendar with specific triggeredContentUris -> skips syncNow() and re-arms
                val unselectedUri =
                    provider.insert(
                        CalendarContract.Events.CONTENT_URI,
                        ContentValues().apply {
                            put(CalendarContract.Events.CALENDAR_ID, 99L)
                            put(CalendarContract.Events.TITLE, "Unselected Noise")
                            put(CalendarContract.Events.DTSTART, startMillis)
                            put(CalendarContract.Events.DTEND, startMillis + TimeUnit.HOURS.toMillis(1))
                            put(CalendarContract.Events.ALL_DAY, 0)
                        },
                    )!!
                provider.resetCounters()
                workManager.cancelUniqueWork(PeriodicSync.CAL_CONTENT_WORK_NAME).result.get()
                workManager.pruneWork().result.get()

                val unselectedUriWorker =
                    TestListenableWorkerBuilder<CalendarSyncWorker>(app)
                        .setInputData(workDataOf(PeriodicSync.KEY_CONTENT_TRIGGERED to true))
                        .setTriggeredContentUris(listOf(unselectedUri))
                        .build()
                assertEquals(ListenableWorker.Result.success(), unselectedUriWorker.doWork())
                assertEquals(0, provider.calendarQueryCalls.get())
                assertEquals(0, provider.reminderQueryCalls.get())
                assertEquals(1, provider.eventQueryCalls.get())
                assertEquals(1, workManager.getWorkInfosForUniqueWork(PeriodicSync.CAL_CONTENT_WORK_NAME).get().size)

                // 2) Edit on unselected calendar with generic URI -> skips syncNow() via watermark and re-arms
                provider.resetCounters()
                workManager.cancelUniqueWork(PeriodicSync.CAL_CONTENT_WORK_NAME).result.get()
                workManager.pruneWork().result.get()

                val unselectedGenericWorker =
                    TestListenableWorkerBuilder<CalendarSyncWorker>(app)
                        .setInputData(workDataOf(PeriodicSync.KEY_CONTENT_TRIGGERED to true))
                        .setTriggeredContentUris(listOf(CalendarContract.Events.CONTENT_URI))
                        .build()
                assertEquals(ListenableWorker.Result.success(), unselectedGenericWorker.doWork())
                assertEquals(0, provider.calendarQueryCalls.get())
                assertEquals(0, provider.reminderQueryCalls.get())
                assertEquals(1, provider.eventQueryCalls.get())
                assertEquals(1, workManager.getWorkInfosForUniqueWork(PeriodicSync.CAL_CONTENT_WORK_NAME).get().size)

                // 3) Delayed cloud sync metadata write-back (_sync_id, DIRTY) on watched event -> skips syncNow() and re-arms
                provider.update(
                    watchedUri,
                    ContentValues().apply {
                        put(CalendarContract.Events._SYNC_ID, "cloud-sync-42")
                        put(CalendarContract.Events.DIRTY, 0)
                    },
                    null,
                    null,
                )
                provider.resetCounters()
                workManager.cancelUniqueWork(PeriodicSync.CAL_CONTENT_WORK_NAME).result.get()
                workManager.pruneWork().result.get()

                val cloudWriteBackWorker =
                    TestListenableWorkerBuilder<CalendarSyncWorker>(app)
                        .setInputData(workDataOf(PeriodicSync.KEY_CONTENT_TRIGGERED to true))
                        .setTriggeredContentUris(listOf(watchedUri))
                        .build()
                assertEquals(ListenableWorker.Result.success(), cloudWriteBackWorker.doWork())
                assertEquals(0, provider.calendarQueryCalls.get())
                assertEquals(0, provider.reminderQueryCalls.get())
                assertEquals(1, workManager.getWorkInfosForUniqueWork(PeriodicSync.CAL_CONTENT_WORK_NAME).get().size)

                // 4) Real edit on watched calendar event -> runs full syncNow() and pulls updated title
                provider.update(
                    ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, watchedEventId),
                    ContentValues().apply {
                        put(CalendarContract.Events.TITLE, "Watched Seminar Updated")
                    },
                    null,
                    null,
                )
                provider.resetCounters()
                workManager.cancelUniqueWork(PeriodicSync.CAL_CONTENT_WORK_NAME).result.get()
                workManager.pruneWork().result.get()

                val realEditWorker =
                    TestListenableWorkerBuilder<CalendarSyncWorker>(app)
                        .setInputData(workDataOf(PeriodicSync.KEY_CONTENT_TRIGGERED to true))
                        .setTriggeredContentUris(listOf(watchedUri))
                        .build()
                assertEquals(ListenableWorker.Result.success(), realEditWorker.doWork())
                assertTrue("Expected full syncNow() calendar query", provider.calendarQueryCalls.get() > 0)
                assertTrue("Expected full syncNow() reminder query", provider.reminderQueryCalls.get() > 0)
                assertTrue(
                    app.repo.snapshot.value.tasks
                        .any { it.title == "Watched Seminar Updated" },
                )
                assertEquals(1, workManager.getWorkInfosForUniqueWork(PeriodicSync.CAL_CONTENT_WORK_NAME).get().size)

                // 5) Periodic 6-hour fallback worker still runs full syncNow() even when watermark matches
                provider.resetCounters()
                workManager.cancelUniqueWork(PeriodicSync.CAL_CONTENT_WORK_NAME).result.get()
                workManager.pruneWork().result.get()

                val fallbackWorker = TestListenableWorkerBuilder<CalendarSyncWorker>(app).build()
                assertEquals(ListenableWorker.Result.success(), fallbackWorker.doWork())
                assertTrue("Expected fallback worker to run full syncNow()", provider.calendarQueryCalls.get() > 0)
                assertTrue("Expected fallback worker to query reminders", provider.reminderQueryCalls.get() > 0)
                assertTrue(workManager.getWorkInfosForUniqueWork(PeriodicSync.CAL_CONTENT_WORK_NAME).get().isEmpty())
            } finally {
                app.setCalendarSyncForTest(null)
                testScope.cancel()
            }
        }

    @Test
    fun calendarSyncWorkerRetriesRetryableFailureAndStopsAfterMaxAttemptsOrSecurityException(): Unit =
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

            val store = CalendarSyncStore(app, "cal_worker_retry_${UUID.randomUUID()}")
            store.writePrefs(
                CalendarSyncPrefs(
                    enabled = true,
                    selectedCalendarIds = setOf(1L),
                    primaryCalendarId = 1L,
                    exportCourses = false,
                ),
            )
            val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            val sync = SystemCalendarSync(app, app.repo, app.settings, store, testScope)
            app.setCalendarSyncForTest(sync)
            try {
                // 1) Transient provider exception on attempt 0 -> Result.retry()
                provider.failEventQueryWith = { IllegalStateException("transient provider error") }
                val firstAttempt =
                    TestListenableWorkerBuilder<CalendarSyncWorker>(app)
                        .setRunAttemptCount(0)
                        .build()
                assertEquals(ListenableWorker.Result.retry(), firstAttempt.doWork())

                // 2) Same failure once MAX_RETRY_ATTEMPTS reached -> Result.success()
                val exhaustedAttempt =
                    TestListenableWorkerBuilder<CalendarSyncWorker>(app)
                        .setRunAttemptCount(CalendarSyncWorker.MAX_RETRY_ATTEMPTS)
                        .build()
                assertEquals(ListenableWorker.Result.success(), exhaustedAttempt.doWork())

                // 3) SecurityException is not retried -> Result.success()
                provider.failEventQueryWith = { SecurityException("calendar permission revoked") }
                val securityFailure =
                    TestListenableWorkerBuilder<CalendarSyncWorker>(app)
                        .setRunAttemptCount(0)
                        .build()
                assertEquals(ListenableWorker.Result.success(), securityFailure.doWork())
            } finally {
                app.setCalendarSyncForTest(null)
                testScope.cancel()
            }
        }

    @Test
    fun followSubscriptionsSchedulesAdaptiveFlexIntervalsAndCancelsWhenNull() {
        val sp = app.getSharedPreferences(PeriodicSync.GUARD_PREFS_NAME, Context.MODE_PRIVATE)
        sp.edit().remove(PeriodicSync.KEY_SUB_SYNC_INTERVAL_HOURS).commit()

        assertTrue(PeriodicSync.followSubscriptions(app, 6))
        val info6 = workManager.getWorkInfosForUniqueWork(PeriodicSync.SUB_WORK_NAME).get().single()
        assertEquals(WorkInfo.State.ENQUEUED, info6.state)
        assertEquals(NetworkType.CONNECTED, info6.constraints.requiredNetworkType)
        assertTrue(info6.constraints.requiresBatteryNotLow())
        assertEquals(TimeUnit.HOURS.toMillis(6), info6.periodicityInfo!!.repeatIntervalMillis)
        assertEquals(TimeUnit.HOURS.toMillis(1), info6.periodicityInfo!!.flexIntervalMillis)

        assertTrue(PeriodicSync.followSubscriptions(app, 12))
        val info12 = workManager.getWorkInfosForUniqueWork(PeriodicSync.SUB_WORK_NAME).get().single()
        assertEquals(WorkInfo.State.ENQUEUED, info12.state)
        assertEquals(TimeUnit.HOURS.toMillis(12), info12.periodicityInfo!!.repeatIntervalMillis)
        assertEquals(TimeUnit.HOURS.toMillis(3), info12.periodicityInfo!!.flexIntervalMillis)

        assertTrue(PeriodicSync.followSubscriptions(app, 24))
        val info24 = workManager.getWorkInfosForUniqueWork(PeriodicSync.SUB_WORK_NAME).get().single()
        assertEquals(WorkInfo.State.ENQUEUED, info24.state)
        assertEquals(TimeUnit.HOURS.toMillis(24), info24.periodicityInfo!!.repeatIntervalMillis)
        assertEquals(TimeUnit.HOURS.toMillis(6), info24.periodicityInfo!!.flexIntervalMillis)

        assertTrue(PeriodicSync.followSubscriptions(app, null))
        val cancelled = workManager.getWorkInfosForUniqueWork(PeriodicSync.SUB_WORK_NAME).get()
        assertTrue(cancelled.all { it.state == WorkInfo.State.CANCELLED })
    }

    @Test
    fun followSubscriptionsMigratesLegacyWorkOnceAndSkipsIdempotentUpdates() {
        val sp = app.getSharedPreferences(PeriodicSync.GUARD_PREFS_NAME, Context.MODE_PRIVATE)
        sp.edit().remove(PeriodicSync.KEY_SUB_SYNC_INTERVAL_HOURS).commit()

        val legacyReq =
            PeriodicWorkRequestBuilder<CalendarSubscriptionWorker>(6, TimeUnit.HOURS)
                .setConstraints(
                    Constraints
                        .Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .setRequiresBatteryNotLow(true)
                        .build(),
                ).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build()
        workManager
            .enqueueUniquePeriodicWork(PeriodicSync.SUB_WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, legacyReq)
            .result
            .get()
        val before = workManager.getWorkInfosForUniqueWork(PeriodicSync.SUB_WORK_NAME).get().single()
        assertEquals(TimeUnit.HOURS.toMillis(6), before.periodicityInfo!!.flexIntervalMillis)

        // First call migrates legacy 6h no-flex work to 6h with 1h flex and persists preference
        assertTrue(PeriodicSync.followSubscriptions(app, 6))
        val after = workManager.getWorkInfosForUniqueWork(PeriodicSync.SUB_WORK_NAME).get().single()
        assertEquals(before.id, after.id)
        assertEquals(TimeUnit.HOURS.toMillis(6), after.periodicityInfo!!.repeatIntervalMillis)
        assertEquals(TimeUnit.HOURS.toMillis(1), after.periodicityInfo!!.flexIntervalMillis)
        assertEquals(6, sp.getInt(PeriodicSync.KEY_SUB_SYNC_INTERVAL_HOURS, -1))

        // Repeat call with same interval is suppressed
        assertFalse(PeriodicSync.followSubscriptions(app, 6))

        // Cancelling persists disabled sentinel and suppresses repeat cancellations
        assertTrue(PeriodicSync.followSubscriptions(app, null))
        assertEquals(0, sp.getInt(PeriodicSync.KEY_SUB_SYNC_INTERVAL_HOURS, -1))
        assertFalse(PeriodicSync.followSubscriptions(app, null))
    }

    @Test
    fun calendarSubscriptionWorkerRetriesFailedFeedsAndBoundsAttempts(): Unit =
        runBlocking {
            val tempDir = Files.createTempDirectory("goke-sub-worker-test").toFile()
            val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            val nowMs = AtomicLong(1_760_000_000_000L)
            val fetchCalls = AtomicInteger(0)
            var fetchResultProvider: () -> IcsFetchResult = {
                IcsFetchResult.Error(IcsFetchErrorCode.HTTP_STATUS, "503")
            }
            val fakeClient =
                object : IcsFeedClient {
                    override fun fetch(
                        url: String,
                        etag: String?,
                        lastModified: String?,
                        allowInsecureHttp: Boolean,
                    ): IcsFetchResult {
                        fetchCalls.incrementAndGet()
                        return fetchResultProvider()
                    }
                }
            val sampleIcs =
                """
                BEGIN:VCALENDAR
                VERSION:2.0
                PRODID:-//Goke Test//EN
                BEGIN:VEVENT
                UID:retry-1@test
                SUMMARY:Retry Test
                DTSTART;VALUE=DATE:20261001
                DTEND;VALUE=DATE:20261002
                END:VEVENT
                END:VCALENDAR
                """.trimIndent()

            try {
                val manager =
                    CalendarSubscriptionManager(
                        context = null,
                        store = CalendarSubscriptionStore(File(tempDir, "calendar_subscriptions.json")),
                        scope = testScope,
                        client = fakeClient,
                        ioDispatcher = Dispatchers.Unconfined,
                        clock = { nowMs.get() },
                        zoneProvider = { ZoneId.of("Asia/Shanghai") },
                        onScheduleChanged = {},
                    )
                app.setCalendarSubscriptionsForTest(manager)

                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/holidays.ics",
                        title = "Holidays",
                        colorIndex = 0,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                        allowInsecureHttp = false,
                    ).getOrThrow()
                fetchCalls.set(0)

                // Make feed due for attempt 0
                nowMs.addAndGet(TimeUnit.HOURS.toMillis(12))
                val attempt0 =
                    TestListenableWorkerBuilder<CalendarSubscriptionWorker>(app)
                        .setRunAttemptCount(0)
                        .build()
                assertEquals(ListenableWorker.Result.retry(), attempt0.doWork())
                assertEquals(1, fetchCalls.get())

                // 15 minutes later (not due yet, but lastError != null): attempt 1 retries failed feed
                nowMs.addAndGet(TimeUnit.MINUTES.toMillis(15))
                val attempt1 =
                    TestListenableWorkerBuilder<CalendarSubscriptionWorker>(app)
                        .setRunAttemptCount(1)
                        .build()
                assertEquals(ListenableWorker.Result.retry(), attempt1.doWork())
                assertEquals(2, fetchCalls.get())

                val attempt2 =
                    TestListenableWorkerBuilder<CalendarSubscriptionWorker>(app)
                        .setRunAttemptCount(2)
                        .build()
                assertEquals(ListenableWorker.Result.retry(), attempt2.doWork())
                assertEquals(3, fetchCalls.get())

                // Attempt 3 hits MAX_RETRY_ATTEMPTS bound -> returns success instead of retrying forever
                val attempt3 =
                    TestListenableWorkerBuilder<CalendarSubscriptionWorker>(app)
                        .setRunAttemptCount(3)
                        .build()
                assertEquals(ListenableWorker.Result.success(), attempt3.doWork())
                assertEquals(4, fetchCalls.get())

                // Exceptions also retry while runAttemptCount < 3 and stop at 3
                fetchResultProvider = { throw IllegalStateException("boom") }
                val errAttempt0 =
                    TestListenableWorkerBuilder<CalendarSubscriptionWorker>(app)
                        .setRunAttemptCount(1)
                        .build()
                assertEquals(ListenableWorker.Result.retry(), errAttempt0.doWork())
                val errAttempt3 =
                    TestListenableWorkerBuilder<CalendarSubscriptionWorker>(app)
                        .setRunAttemptCount(3)
                        .build()
                assertEquals(ListenableWorker.Result.success(), errAttempt3.doWork())

                // When feed recovers on a retry attempt, worker returns success and clears lastError
                fetchResultProvider = { IcsFetchResult.Success(sampleIcs, etag = "\"v2\"", lastModified = null) }
                val recovered =
                    TestListenableWorkerBuilder<CalendarSubscriptionWorker>(app)
                        .setRunAttemptCount(1)
                        .build()
                assertEquals(ListenableWorker.Result.success(), recovered.doWork())
                assertEquals(
                    null,
                    manager.state.value.subscriptions
                        .single()
                        .lastError,
                )
            } finally {
                app.setCalendarSubscriptionsForTest(null)
                testScope.cancel()
                tempDir.deleteRecursively()
            }
        }

    @Test
    fun enqueueWebDavAttachmentSyncUsesUnmeteredConstraintsAndCancelsWhenWebDavDisabled() {
        PeriodicSync.followWebDav(app, enabled = true)
        PeriodicSync.enqueueWebDavAttachmentSync(app)

        val attachmentInfos = workManager.getWorkInfosForUniqueWork(PeriodicSync.WEBDAV_ATTACHMENT_WORK_NAME).get()
        assertEquals(1, attachmentInfos.size)
        val attachmentWork = attachmentInfos.single()
        assertEquals(WorkInfo.State.ENQUEUED, attachmentWork.state)
        assertEquals(NetworkType.UNMETERED, attachmentWork.constraints.requiredNetworkType)
        assertTrue(attachmentWork.constraints.requiresBatteryNotLow())

        // Periodic snapshot sync remains on NetworkType.CONNECTED
        val periodicWork = workManager.getWorkInfosForUniqueWork(PeriodicSync.WEBDAV_WORK_NAME).get().single()
        assertEquals(NetworkType.CONNECTED, periodicWork.constraints.requiredNetworkType)
        assertTrue(periodicWork.constraints.requiresBatteryNotLow())

        // Disabling WebDAV cancels both periodic snapshot work and pending attachment work
        PeriodicSync.followWebDav(app, enabled = false)
        assertTrue(
            workManager
                .getWorkInfosForUniqueWork(PeriodicSync.WEBDAV_WORK_NAME)
                .get()
                .all { it.state == WorkInfo.State.CANCELLED },
        )
        assertTrue(
            workManager
                .getWorkInfosForUniqueWork(PeriodicSync.WEBDAV_ATTACHMENT_WORK_NAME)
                .get()
                .all { it.state == WorkInfo.State.CANCELLED },
        )
    }

    @Test
    fun webDavSyncWorkerDoesNotReenqueueAttachmentWorkerAfterMissingRemoteReconciliation(): Unit =
        runBlocking {
            workManager.cancelUniqueWork(PeriodicSync.WEBDAV_ATTACHMENT_WORK_NAME).result.get()
            workManager.pruneWork().result.get()

            val db = MintDb(app, name = "periodic-missing-remote-${UUID.randomUUID()}.db")
            val nowMs = AtomicLong(30_000L)
            val repo = Repository(db = db, clock = { nowMs.get() })
            repo.load()

            val missingFile = "periodic-missing-${UUID.randomUUID()}.pdf"
            val task =
                Task(
                    id = "t-periodic-missing",
                    title = "Periodic Missing Attachment",
                    attachments =
                        listOf(
                            Attachment(
                                name = "Missing.pdf",
                                mime = "application/pdf",
                                file = missingFile,
                            ),
                        ),
                    updatedAt = 30_000L,
                )
            repo.commit(Edits.saveAll(repo.snapshot.value, listOf(task), "seed-missing", nowMs.get()))

            var snapshotBytes: ByteArray? = null
            val attachmentPropfindCount = AtomicInteger(0)
            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse =
                        when {
                            request.method == "PROPFIND" && request.url.contains("/attachments/") -> {
                                attachmentPropfindCount.incrementAndGet()
                                WebDavHttpResponse(
                                    207,
                                    emptyMap(),
                                    """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:"></d:multistatus>""".encodeToByteArray(),
                                )
                            }

                            request.method == "PROPFIND" -> {
                                WebDavHttpResponse(207)
                            }

                            request.method == "GET" && request.url.endsWith("/goke-sync.json") -> {
                                val bytes = snapshotBytes
                                when {
                                    bytes == null -> {
                                        WebDavHttpResponse(404)
                                    }

                                    request.headers["If-None-Match"] == "\"e1\"" -> {
                                        WebDavHttpResponse(304, mapOf("ETag" to "\"e1\""))
                                    }

                                    else -> {
                                        WebDavHttpResponse(200, mapOf("ETag" to "\"e1\""), bytes)
                                    }
                                }
                            }

                            request.method == "PUT" && request.url.endsWith("/goke-sync.json") -> {
                                snapshotBytes = request.body ?: ByteArray(0)
                                WebDavHttpResponse(204, mapOf("ETag" to "\"e1\""))
                            }

                            else -> {
                                WebDavHttpResponse(200)
                            }
                        }
                }

            val vault =
                object : WebDavCredentialVault {
                    private var pw: String? = null
                    private var pp: String? = null

                    override fun webDavPassword(): String? = pw

                    override fun setWebDavPassword(plain: String) {
                        pw = plain.takeIf { it.isNotEmpty() }
                    }

                    override fun webDavPassphrase(): String? = pp

                    override fun setWebDavPassphrase(plain: String) {
                        pp = plain.takeIf { it.isNotEmpty() }
                    }

                    override fun clearWebDavCredentials() {
                        pw = null
                        pp = null
                    }
                }
            val store = WebDavSyncStore(app)
            store.clear()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            try {
                val mgr =
                    WebDavSyncManager(
                        context = app,
                        repo = repo,
                        store = store,
                        vault = vault,
                        scope = scope,
                        client = WebDavClient(transport = transport, clock = { nowMs.get() }),
                        clock = { nowMs.get() },
                    )
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "periodic-secret", false, true)
                app.setWebDavSyncForTest(mgr)

                // 1. First periodic WebDavSyncWorker run enqueues WebDavAttachmentSyncWorker
                val syncWorker1 = TestListenableWorkerBuilder<WebDavSyncWorker>(app).build()
                assertEquals(ListenableWorker.Result.success(), syncWorker1.doWork())
                assertEquals(1, workManager.getWorkInfosForUniqueWork(PeriodicSync.WEBDAV_ATTACHMENT_WORK_NAME).get().size)

                // 2. WebDavAttachmentSyncWorker reconciles missing-remote attachment via one PROPFIND
                val attWorker = TestListenableWorkerBuilder<WebDavAttachmentSyncWorker>(app).build()
                assertEquals(ListenableWorker.Result.success(), attWorker.doWork())
                assertEquals(1, attachmentPropfindCount.get())
                assertEquals(setOf(missingFile), store.load().missingRemoteAttachments)

                // 3. Subsequent 6-hour WebDavSyncWorker run does NOT re-enqueue WebDavAttachmentSyncWorker
                workManager.cancelUniqueWork(PeriodicSync.WEBDAV_ATTACHMENT_WORK_NAME).result.get()
                workManager.pruneWork().result.get()
                nowMs.addAndGet(TimeUnit.HOURS.toMillis(6))
                val syncWorker2 = TestListenableWorkerBuilder<WebDavSyncWorker>(app).build()
                assertEquals(ListenableWorker.Result.success(), syncWorker2.doWork())
                assertTrue(workManager.getWorkInfosForUniqueWork(PeriodicSync.WEBDAV_ATTACHMENT_WORK_NAME).get().isEmpty())
                assertEquals(1, attachmentPropfindCount.get())
            } finally {
                app.setWebDavSyncForTest(null)
                scope.cancel()
                db.close()
            }
        }
}
