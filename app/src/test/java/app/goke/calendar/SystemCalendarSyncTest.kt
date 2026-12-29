package app.goke.calendar

import android.Manifest
import android.content.ContentProvider
import android.content.ContentProviderOperation
import android.content.ContentProviderResult
import android.content.ContentUris
import android.content.ContentValues
import android.content.OperationApplicationException
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.RemoteException
import android.provider.CalendarContract
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.change.Edits
import app.goke.core.model.Course
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.sync.CalendarTaskLink
import app.goke.core.sync.CourseExportLink
import app.goke.core.util.Ids
import app.goke.core.util.MintJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class SystemCalendarSyncTest {
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()
    private lateinit var provider: FakeCalendarProvider
    private lateinit var testScope: CoroutineScope

    @Before
    fun setUp() {
        Shadows.shadowOf(app).grantPermissions(
            Manifest.permission.READ_CALENDAR,
            Manifest.permission.WRITE_CALENDAR,
        )
        provider =
            Robolectric
                .buildContentProvider(FakeCalendarProvider::class.java)
                .create(CalendarContract.AUTHORITY)
                .get()
        provider.addCalendar(id = 1L, displayName = "Goke", writable = true)
        provider.addCalendar(id = 2L, displayName = "ReadOnly", writable = false)
        testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    }

    @After
    fun tearDown() {
        testScope.cancel()
    }

    @Test
    fun semesterCourseExportUsesChunkedApplyBatchAndSkipsReminderDeleteOnInsert() =
        runBlocking {
            app.repo.load()
            app.repo.ensureDefaultSemester()
            val today = LocalDate.now()
            val snap0 = app.repo.snapshot.value
            val sem0 = snap0.currentSemester!!
            val sem = sem0.copy(week1Monday = today.with(DayOfWeek.MONDAY), totalWeeks = 16)
            val ts = System.currentTimeMillis()
            app.repo.commit(ChangeSet("sem", "sem", Source.MANUAL, ts, listOf(Change.Modify(sem0, sem))))

            // 10 courses * 16 weeks = 160 occurrences, each with 1 reminder (320 batch ops total)
            val courses =
                (0 until 10).map { idx ->
                    val day = (idx % 5) + 1
                    val startPeriod = (idx / 5) * 2 + 1
                    Course(
                        id = "course_$idx",
                        semesterId = sem.id,
                        name = "Course $idx",
                        room = "Room $idx",
                        teacher = "Teacher $idx",
                        dayOfWeek = day,
                        startPeriod = startPeriod,
                        endPeriod = startPeriod + 1,
                        weeks = (1..16).toSet(),
                        remindMinutes = 15,
                    )
                }
            app.repo.commit(Edits.saveAll(app.repo.snapshot.value, courses, "seed-courses", ts))

            val store = CalendarSyncStore(app, "cal_batch_export_${UUID.randomUUID()}")
            store.writePrefs(
                CalendarSyncPrefs(
                    enabled = true,
                    selectedCalendarIds = setOf(1L),
                    primaryCalendarId = 1L,
                    exportCourses = true,
                ),
            )
            val sync = SystemCalendarSync(app, app.repo, app.settings, store, testScope)

            val changed = sync.syncNow()

            assertEquals(CalendarSyncResult.Synced(160), changed)
            assertEquals(160, store.loadCourseLinks().size)
            assertEquals(160, provider.events.size)
            assertEquals(160, provider.reminders.size)
            assertTrue(provider.reminders.values.all { it == listOf(15) })

            // 160 events * 2 ops = 320 ops -> ceil(320 / 100) = 4 applyBatch calls (<= 8), 0 direct single-item writes
            assertEquals(4, provider.applyBatchCalls.get())
            assertTrue("Expected <= 8 applyBatch calls, got ${provider.applyBatchCalls.get()}", provider.applyBatchCalls.get() <= 8)
            assertEquals(0, provider.directInsertCalls.get())
            assertEquals(0, provider.directUpdateCalls.get())
            assertEquals(0, provider.directDeleteCalls.get())
            assertEquals(0, provider.batchReminderDeleteOps.get())
            assertTrue(provider.batchMaxChunkOps.get() <= SystemCalendarSync.MAX_BATCH_OPS)
            assertEquals(160, provider.batchEventYieldAllowedOps.get())
        }

    @Test
    fun updateOnlyWritesRemindersWhenNormalizedRemindersDiffer() =
        runBlocking {
            app.repo.load()
            app.repo.ensureDefaultSemester()
            val today = LocalDate.now()
            val snap0 = app.repo.snapshot.value
            val sem0 = snap0.currentSemester!!
            val sem = sem0.copy(week1Monday = today.with(DayOfWeek.MONDAY), totalWeeks = 1)
            val ts = System.currentTimeMillis()
            app.repo.commit(ChangeSet("sem", "sem", Source.MANUAL, ts, listOf(Change.Modify(sem0, sem))))

            val course =
                Course(
                    id = "course_upd",
                    semesterId = sem.id,
                    name = "Linear Algebra",
                    room = "B101",
                    dayOfWeek = 1,
                    startPeriod = 1,
                    endPeriod = 2,
                    weeks = setOf(1),
                    remindMinutes = 10,
                )
            app.repo.commit(Edits.saveAll(app.repo.snapshot.value, listOf(course), "seed-course", ts))

            val store = CalendarSyncStore(app, "cal_update_rem_${UUID.randomUUID()}")
            store.writePrefs(
                CalendarSyncPrefs(
                    enabled = true,
                    selectedCalendarIds = setOf(1L),
                    primaryCalendarId = 1L,
                    exportCourses = true,
                ),
            )
            val sync = SystemCalendarSync(app, app.repo, app.settings, store, testScope)
            assertEquals(CalendarSyncResult.Synced(1), sync.syncNow())
            provider.resetCounters()

            // Update course room only (reminders unchanged: [10]) -> no reminder ops in batch
            val sameRemCourse = course.copy(room = "B202")
            app.repo.commit(ChangeSet("upd1", "upd1", Source.MANUAL, ts + 1, listOf(Change.Modify(course, sameRemCourse))))
            assertEquals(CalendarSyncResult.Synced(1), sync.syncNow())
            assertEquals(1, provider.applyBatchCalls.get())
            assertEquals(0, provider.batchReminderDeleteOps.get())
            assertEquals(0, provider.batchReminderInsertOps.get())
            assertEquals(listOf(10), provider.reminders.values.single())

            provider.resetCounters()

            // Update reminders [10] -> [5, 20] -> batch includes 1 reminder delete + 2 reminder inserts
            val changedRemCourse = sameRemCourse.copy(remindMinutes = 5, remindMinutesList = listOf(5, 20))
            app.repo.commit(ChangeSet("upd2", "upd2", Source.MANUAL, ts + 2, listOf(Change.Modify(sameRemCourse, changedRemCourse))))
            assertEquals(CalendarSyncResult.Synced(1), sync.syncNow())
            assertEquals(1, provider.applyBatchCalls.get())
            assertEquals(1, provider.batchReminderDeleteOps.get())
            assertEquals(2, provider.batchReminderInsertOps.get())
            assertEquals(listOf(5, 20), provider.reminders.values.single())
        }

    @Test
    fun bidirectionalTaskSyncUsesApplyBatchAndPreservesTaskLinks() =
        runBlocking {
            app.repo.load()
            val today = LocalDate.now()
            val ts = System.currentTimeMillis()
            val task1 =
                Task(
                    id = Ids.next(),
                    title = "Submit OS Lab",
                    due = today.plusDays(1).atTime(18, 0),
                    dueHasTime = true,
                    remindMinutes = 30,
                )
            val task2 =
                Task(
                    id = Ids.next(),
                    title = "Prepare Presentation",
                    due = today.plusDays(2).atTime(10, 0),
                    dueHasTime = true,
                    remindMinutes = 15,
                )
            app.repo.commit(Edits.saveAll(app.repo.snapshot.value, listOf(task1, task2), "seed-tasks", ts))

            val store = CalendarSyncStore(app, "cal_bidir_${UUID.randomUUID()}")
            store.writePrefs(
                CalendarSyncPrefs(
                    enabled = true,
                    selectedCalendarIds = setOf(1L, 2L),
                    primaryCalendarId = 1L,
                    exportCourses = false,
                ),
            )
            val sync = SystemCalendarSync(app, app.repo, app.settings, store, testScope)

            // Initial insert of 2 tasks in one batch
            val changed1 = sync.syncNow()
            assertEquals(CalendarSyncResult.Synced(2), changed1)
            assertEquals(1, provider.applyBatchCalls.get())
            assertEquals(0, provider.directInsertCalls.get())
            assertEquals(2, store.loadTaskLinks().size)

            // Second run with no changes -> 0 writes (eventHash read-back matched!)
            provider.resetCounters()
            assertEquals(CalendarSyncResult.Synced(0), sync.syncNow())
            assertEquals(0, provider.applyBatchCalls.get())

            // Modify task1 and delete task2 -> 1 batch with 1 delete + 1 update
            val currentSnap = app.repo.snapshot.value
            val liveT1 = currentSnap.tasks.first { it.id == task1.id }
            val liveT2 = currentSnap.tasks.first { it.id == task2.id }
            app.repo.commit(
                ChangeSet(
                    "mod-del",
                    "mod-del",
                    Source.MANUAL,
                    ts + 1000,
                    listOf(
                        Change.Modify(liveT1, liveT1.copy(title = "Submit OS Lab v2")),
                        Change.Remove(liveT2),
                    ),
                ),
            )
            val changed2 = sync.syncNow()
            assertEquals(CalendarSyncResult.Synced(2), changed2)
            assertEquals(1, provider.applyBatchCalls.get())
            assertEquals(0, provider.directUpdateCalls.get())
            assertEquals(0, provider.directDeleteCalls.get())
            assertEquals(1, store.loadTaskLinks().size)
            assertEquals(task1.id, store.loadTaskLinks().single().taskId)
        }

    @Test
    fun chunkFailureFallsBackToPerItemWritesAndPreservesLinks() =
        runBlocking {
            app.repo.load()
            app.repo.ensureDefaultSemester()
            val today = LocalDate.now()
            val snap0 = app.repo.snapshot.value
            val sem0 = snap0.currentSemester!!
            val sem = sem0.copy(week1Monday = today.with(DayOfWeek.MONDAY), totalWeeks = 16)
            val ts = System.currentTimeMillis()
            app.repo.commit(ChangeSet("sem", "sem", Source.MANUAL, ts, listOf(Change.Modify(sem0, sem))))

            // 8 courses * 16 weeks = 128 occurrences (256 ops -> 3 chunks: 50, 50, 28 items)
            val courses =
                (0 until 8).map { idx ->
                    Course(
                        id = "fb_course_$idx",
                        semesterId = sem.id,
                        name = "Fallback Course $idx",
                        dayOfWeek = (idx % 5) + 1,
                        startPeriod = (idx / 5) * 2 + 1,
                        endPeriod = (idx / 5) * 2 + 2,
                        weeks = (1..16).toSet(),
                        remindMinutes = 10,
                    )
                }
            val task =
                Task(
                    id = "fb_task_1",
                    title = "Fallback Task",
                    due = today.plusDays(1).atTime(15, 0),
                    dueHasTime = true,
                    remindMinutes = 20,
                )
            app.repo.commit(Edits.saveAll(app.repo.snapshot.value, courses + task, "seed-fallback", ts))

            // Fail batch call #1 (task batch) with RuntimeException, #3 (2nd course chunk) with OperationApplicationException,
            // and #4 (3rd course chunk) with RemoteException
            provider.failBatchOnCalls[1] = { RuntimeException("Simulated OEM provider error") }
            provider.failBatchOnCalls[3] = { OperationApplicationException("Simulated chunk failure") }
            provider.failBatchOnCalls[4] = { RemoteException("Simulated binder failure") }

            val store = CalendarSyncStore(app, "cal_fallback_${UUID.randomUUID()}")
            store.writePrefs(
                CalendarSyncPrefs(
                    enabled = true,
                    selectedCalendarIds = setOf(1L),
                    primaryCalendarId = 1L,
                    exportCourses = true,
                ),
            )
            val sync = SystemCalendarSync(app, app.repo, app.settings, store, testScope)

            val changed = sync.syncNow()

            assertEquals(CalendarSyncResult.Synced(129), changed)
            assertEquals(1, store.loadTaskLinks().size)
            assertEquals(128, store.loadCourseLinks().size)
            assertEquals(129, provider.events.size)
            // 1 task batch + 3 course batches = 4 applyBatch attempts
            assertEquals(4, provider.applyBatchCalls.get())
            // Fallback executed per-item inserts for 1 task (2 inserts) + chunk 2 (50 * 2) + chunk 3 (28 * 2) = 158 direct inserts
            assertEquals(158, provider.directInsertCalls.get())
        }

    @Test
    fun requestSyncDoesZeroJsonDecodesAndSyncNowDecodesCourseLinksOnce() =
        runBlocking {
            app.repo.load()
            val prefsName = "cal_decode_count_${UUID.randomUUID()}"
            val seedCourseLinks = listOf(CourseExportLink("c1:w1:2026-09-07:1-2", 1L, 999L, "h1"))
            app
                .getSharedPreferences(prefsName, android.content.Context.MODE_PRIVATE)
                .edit()
                .putString("course_links", MintJson.encodeToString(ListSerializer(CourseExportLink.serializer()), seedCourseLinks))
                .commit()

            val courseDecodes = AtomicInteger(0)
            val store =
                CalendarSyncStore(
                    context = app,
                    prefsName = prefsName,
                    courseLinksDecoder = { raw ->
                        courseDecodes.incrementAndGet()
                        MintJson.decodeFromString(ListSerializer(CourseExportLink.serializer()), raw)
                    },
                )
            store.writePrefs(
                CalendarSyncPrefs(
                    enabled = false,
                    selectedCalendarIds = setOf(1L),
                    primaryCalendarId = 1L,
                    exportCourses = false,
                ),
            )

            // Use a scope that won't execute immediately when requestSync schedules delay
            val lazyScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val sync = SystemCalendarSync(app, app.repo, app.settings, store, lazyScope)
                sync.requestSync(delayMs = 60_000L)
                // Main-thread requestSync must not decode JSON
                assertEquals(0, courseDecodes.get())

                // First syncNow() decodes course_links once on cold start
                sync.syncNow()
                assertEquals(1, courseDecodes.get())

                // Subsequent syncNow() hits cache (0 additional decodes)
                sync.syncNow()
                assertEquals(1, courseDecodes.get())
            } finally {
                lazyScope.cancel()
            }
        }

    @Test
    fun noopSyncWithinThrottleWindowPerformsZeroPrefsWritesWhileUpdatingInMemoryLastSyncAt() =
        runBlocking {
            app.repo.load()
            val today = LocalDate.now()
            val nowMs = AtomicLong(System.currentTimeMillis())
            val task =
                Task(
                    id = Ids.next(),
                    title = "Idle Sync Check",
                    due = today.plusDays(1).atTime(14, 0),
                    dueHasTime = true,
                    remindMinutes = 15,
                )
            app.repo.commit(Edits.saveAll(app.repo.snapshot.value, listOf(task), "seed-idle", nowMs.get()))

            val prefsName = "cal_noop_sync_${UUID.randomUUID()}"
            val countingSp = CountingSharedPreferences(app.getSharedPreferences(prefsName, android.content.Context.MODE_PRIVATE))
            val taskEncodes = AtomicInteger(0)
            val courseEncodes = AtomicInteger(0)
            val store =
                CalendarSyncStore(
                    sp = countingSp,
                    taskLinksEncoder = { links ->
                        taskEncodes.incrementAndGet()
                        MintJson.encodeToString(ListSerializer(CalendarTaskLink.serializer()), links)
                    },
                    courseLinksEncoder = { links ->
                        courseEncodes.incrementAndGet()
                        MintJson.encodeToString(ListSerializer(CourseExportLink.serializer()), links)
                    },
                )
            store.writePrefs(
                CalendarSyncPrefs(
                    enabled = true,
                    selectedCalendarIds = setOf(1L),
                    primaryCalendarId = 1L,
                    exportCourses = false,
                ),
            )
            val sync = SystemCalendarSync(app, app.repo, app.settings, store, testScope, clock = { nowMs.get() })

            // Initial sync writes 1 remote event, persists links, suppression deadline, and lastSyncAt
            val t0 = nowMs.get()
            assertEquals(CalendarSyncResult.Synced(1), sync.syncNow())
            assertEquals(t0 + SystemCalendarSync.SELF_WRITE_SUPPRESSION_WINDOW_MS, store.readSuppressWorkerUntil())
            assertEquals(t0, store.readPrefs().lastSyncAt)
            assertEquals(t0, sync.state.value.prefs.lastSyncAt)

            // Advance 5 seconds (within throttle window): no-op sync must perform 0 SP writes and 0 JSON encodes
            countingSp.resetCounts()
            taskEncodes.set(0)
            courseEncodes.set(0)
            val t1 = t0 + 5_000L
            nowMs.set(t1)

            assertEquals(CalendarSyncResult.Synced(0), sync.syncNow())
            assertEquals(0, countingSp.applyCalls.get())
            assertEquals(0, countingSp.commitCalls.get())
            assertEquals(0, taskEncodes.get())
            assertEquals(0, courseEncodes.get())
            // In-memory state.prefs.lastSyncAt updated for SyncScreen, while persisted lastSyncAt stays at t0
            assertEquals(t1, sync.state.value.prefs.lastSyncAt)
            assertEquals(t0, store.readPrefs().lastSyncAt)

            // Advance past LAST_SYNC_PERSIST_INTERVAL_MS: no-op sync persists updated lastSyncAt without re-encoding links
            val t2 = t0 + SystemCalendarSync.LAST_SYNC_PERSIST_INTERVAL_MS
            nowMs.set(t2)
            assertEquals(CalendarSyncResult.Synced(0), sync.syncNow())
            assertEquals(1, countingSp.applyCalls.get())
            assertEquals(0, taskEncodes.get())
            assertEquals(0, courseEncodes.get())
            assertEquals(t2, store.readPrefs().lastSyncAt)
            assertEquals(t2, sync.state.value.prefs.lastSyncAt)
        }

    @Test
    fun suppressionDeadlineRecordedOnlyOnRemoteWritesAndSurvivesRestart() =
        runBlocking {
            app.repo.load()
            val nowMs = AtomicLong(System.currentTimeMillis())
            val prefsName = "cal_suppress_sync_${UUID.randomUUID()}"

            // Seed an external calendar event (no local tasks) so syncNow pulls it without remote writes
            val startMillis = nowMs.get() + 3_600_000L
            val extValues =
                ContentValues().apply {
                    put(CalendarContract.Events.CALENDAR_ID, 1L)
                    put(CalendarContract.Events.TITLE, "External Dentist")
                    put(CalendarContract.Events.DTSTART, startMillis)
                    put(CalendarContract.Events.DTEND, startMillis + 3_600_000L)
                    put(CalendarContract.Events.ALL_DAY, 0)
                }
            provider.insert(CalendarContract.Events.CONTENT_URI, extValues)
            provider.resetCounters()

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

            // Pull-only sync: changedCount == 1 (local commit), 0 remote writes -> must NOT set suppression deadline
            assertEquals(CalendarSyncResult.Synced(1), sync.syncNow())
            assertEquals(0, provider.applyBatchCalls.get())
            assertEquals(0L, store.readSuppressWorkerUntil())
            assertFalse(sync.isWithinSelfWriteSuppressionWindow())

            // Now add a local task -> triggers remote write -> sets persisted suppression deadline
            val localTask =
                Task(
                    id = Ids.next(),
                    title = "Local Homework",
                    due = LocalDate.now().plusDays(1).atTime(20, 0),
                    dueHasTime = true,
                )
            app.repo.commit(Edits.saveAll(app.repo.snapshot.value, listOf(localTask), "add-local", nowMs.get()))

            val writeTime = nowMs.get() + 1_000L
            nowMs.set(writeTime)
            assertEquals(CalendarSyncResult.Synced(1), sync.syncNow())
            assertEquals(1, provider.applyBatchCalls.get())
            val expectedDeadline = writeTime + SystemCalendarSync.SELF_WRITE_SUPPRESSION_WINDOW_MS
            assertEquals(expectedDeadline, store.readSuppressWorkerUntil())

            // Simulate process restart with fresh store & SystemCalendarSync instance
            val restartedStore = CalendarSyncStore(app, prefsName)
            val restartedSync = SystemCalendarSync(app, app.repo, app.settings, restartedStore, testScope, clock = { nowMs.get() })
            assertTrue(restartedSync.isWithinSelfWriteSuppressionWindow())

            nowMs.set(expectedDeadline - 1L)
            assertTrue(restartedSync.isWithinSelfWriteSuppressionWindow())

            nowMs.set(expectedDeadline)
            assertFalse(restartedSync.isWithinSelfWriteSuppressionWindow())
        }

    @Test
    fun foregroundResumeRespects60sCooldownWithZeroJsonDecodesAndHandlesClockSkew() =
        runBlocking {
            app.repo.load()
            val nowMs = AtomicLong(2_000_000L)
            val prefsName = "cal_resume_cooldown_${UUID.randomUUID()}"
            val seedCourseLinks = listOf(CourseExportLink("c1:w1:2026-09-07:1-2", 1L, 999L, "h1"))
            app
                .getSharedPreferences(prefsName, android.content.Context.MODE_PRIVATE)
                .edit()
                .putString("course_links", MintJson.encodeToString(ListSerializer(CourseExportLink.serializer()), seedCourseLinks))
                .commit()

            val courseDecodes = AtomicInteger(0)
            val taskDecodes = AtomicInteger(0)
            val store =
                CalendarSyncStore(
                    context = app,
                    prefsName = prefsName,
                    courseLinksDecoder = { raw ->
                        courseDecodes.incrementAndGet()
                        MintJson.decodeFromString(ListSerializer(CourseExportLink.serializer()), raw)
                    },
                    taskLinksDecoder = { raw ->
                        taskDecodes.incrementAndGet()
                        MintJson.decodeFromString(ListSerializer(CalendarTaskLink.serializer()), raw)
                    },
                )
            store.writePrefs(
                CalendarSyncPrefs(
                    enabled = true,
                    selectedCalendarIds = setOf(1L),
                    primaryCalendarId = 1L,
                    exportCourses = false,
                ),
            )

            val sync = SystemCalendarSync(app, app.repo, app.settings, store, testScope, clock = { nowMs.get() })

            // Initial sync succeeds and records lastSyncAt = 2_000_000L
            sync.syncNow()
            val queriesAfterInitial = provider.queryCalls.get()
            assertTrue(queriesAfterInitial > 0)
            val courseDecodesAfterInitial = courseDecodes.get()
            val taskDecodesAfterInitial = taskDecodes.get()

            // Foreground resume 30s later (within 60s cooldown) is skipped with 0 queries and 0 JSON decodes
            nowMs.addAndGet(30_000L)
            sync.requestSync(delayMs = 0L, respectResumeCooldown = true)
            sync.awaitPendingSync()
            assertEquals(queriesAfterInitial, provider.queryCalls.get())
            assertEquals(courseDecodesAfterInitial, courseDecodes.get())
            assertEquals(taskDecodesAfterInitial, taskDecodes.get())

            // Non-resume requestSync (e.g., ContentObserver / local edit) still runs during cooldown
            sync.requestSync(delayMs = 0L, respectResumeCooldown = false)
            sync.awaitPendingSync()
            val queriesAfterNonResume = provider.queryCalls.get()
            assertTrue(queriesAfterNonResume > queriesAfterInitial)

            // Foreground resume at +60s after last sync runs
            nowMs.addAndGet(SystemCalendarSync.FOREGROUND_RESUME_COOLDOWN_MS)
            sync.requestSync(delayMs = 0L, respectResumeCooldown = true)
            sync.awaitPendingSync()
            val queriesAfterCooldown = provider.queryCalls.get()
            assertTrue(queriesAfterCooldown > queriesAfterNonResume)

            // Clock skew backwards (elapsed < 0) does not stall resume sync
            nowMs.addAndGet(-5_000L)
            sync.requestSync(delayMs = 0L, respectResumeCooldown = true)
            sync.awaitPendingSync()
            assertTrue(provider.queryCalls.get() > queriesAfterCooldown)

            // Main-thread requestSync with respectResumeCooldown = true performs zero JSON decodes on a fresh instance
            val freshDecodes = AtomicInteger(0)
            val freshStore =
                CalendarSyncStore(
                    context = app,
                    prefsName = prefsName,
                    courseLinksDecoder = { raw ->
                        freshDecodes.incrementAndGet()
                        MintJson.decodeFromString(ListSerializer(CourseExportLink.serializer()), raw)
                    },
                )
            freshStore.writePrefs(
                CalendarSyncPrefs(
                    enabled = true,
                    selectedCalendarIds = setOf(1L),
                    primaryCalendarId = 1L,
                    exportCourses = false,
                    lastSyncAt = nowMs.get(),
                ),
            )
            val lazyScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val freshSync = SystemCalendarSync(app, app.repo, app.settings, freshStore, lazyScope, clock = { nowMs.get() })
                freshSync.requestSync(delayMs = 60_000L, respectResumeCooldown = true)
                assertEquals(0, freshDecodes.get())
            } finally {
                lazyScope.cancel()
            }

            // Failed syncNow() (leaving lastSyncAt == null) still records lastAttemptAt and throttles resume within 60s
            val failPrefsName = "cal_resume_fail_${UUID.randomUUID()}"
            app
                .getSharedPreferences(failPrefsName, android.content.Context.MODE_PRIVATE)
                .edit()
                .putString(
                    "task_links",
                    MintJson.encodeToString(
                        ListSerializer(CalendarTaskLink.serializer()),
                        listOf(CalendarTaskLink("missing-task", 1L, 888L, "th", "eh", 1L)),
                    ),
                ).commit()
            val failStore =
                CalendarSyncStore(
                    context = app,
                    prefsName = failPrefsName,
                    taskLinksEncoder = { throw IllegalStateException("simulated encode failure") },
                )
            failStore.writePrefs(
                CalendarSyncPrefs(
                    enabled = true,
                    selectedCalendarIds = setOf(1L),
                    primaryCalendarId = 1L,
                    exportCourses = false,
                ),
            )
            val failSync = SystemCalendarSync(app, app.repo, app.settings, failStore, testScope, clock = { nowMs.get() })
            provider.resetCounters()
            val failResult = failSync.syncNow()
            assertTrue(failResult is CalendarSyncResult.Failed)
            assertEquals("simulated encode failure", (failResult as CalendarSyncResult.Failed).message)
            val queriesAfterFailure = provider.queryCalls.get()
            assertTrue(queriesAfterFailure > 0)
            assertEquals(null, failSync.state.value.prefs.lastSyncAt)

            nowMs.addAndGet(30_000L)
            failSync.requestSync(delayMs = 0L, respectResumeCooldown = true)
            failSync.awaitPendingSync()
            assertEquals(queriesAfterFailure, provider.queryCalls.get())
        }

    @Test
    fun hasWatchedCalendarChangesPreFiltersUnselectedEditsCloudWriteBacksAndConfigChanges() =
        runBlocking {
            app.repo.load()
            provider.addCalendar(id = 3L, displayName = "Unselected", writable = true)
            assertEquals(60_000L, SystemCalendarSync.SELF_WRITE_SUPPRESSION_WINDOW_MS)

            val nowMs = AtomicLong(System.currentTimeMillis())
            val startMillis = nowMs.get() + 3_600_000L
            val watchedUri =
                provider.insert(
                    CalendarContract.Events.CONTENT_URI,
                    ContentValues().apply {
                        put(CalendarContract.Events.CALENDAR_ID, 1L)
                        put(CalendarContract.Events.TITLE, "Watched Event")
                        put(CalendarContract.Events.DTSTART, startMillis)
                        put(CalendarContract.Events.DTEND, startMillis + 3_600_000L)
                        put(CalendarContract.Events.ALL_DAY, 0)
                    },
                )!!

            val store = CalendarSyncStore(app, "cal_prefilter_${UUID.randomUUID()}")
            store.writePrefs(
                CalendarSyncPrefs(
                    enabled = true,
                    selectedCalendarIds = setOf(1L),
                    primaryCalendarId = 1L,
                    exportCourses = false,
                ),
            )
            val sync = SystemCalendarSync(app, app.repo, app.settings, store, testScope, clock = { nowMs.get() })

            // 1) No stored watermark yet -> falls through to full syncNow()
            assertEquals(null, store.readSyncWatermark())
            assertTrue(sync.hasWatchedCalendarChanges())

            // Run syncNow() -> saves watermark
            assertEquals(CalendarSyncResult.Synced(1), sync.syncNow())
            assertTrue(store.readSyncWatermark() != null)

            // 2) No changes -> watermark matches, 0 calendar/reminder queries
            provider.resetCounters()
            assertFalse(sync.hasWatchedCalendarChanges())
            assertEquals(0, provider.calendarQueryCalls.get())
            assertEquals(0, provider.reminderQueryCalls.get())
            assertEquals(1, provider.eventQueryCalls.get())

            // 3) Unselected calendar edit -> fast-path skip with specific URI and watermark skip with generic URI
            val unselectedUri =
                provider.insert(
                    CalendarContract.Events.CONTENT_URI,
                    ContentValues().apply {
                        put(CalendarContract.Events.CALENDAR_ID, 3L)
                        put(CalendarContract.Events.TITLE, "Other Calendar Event")
                        put(CalendarContract.Events.DTSTART, startMillis)
                        put(CalendarContract.Events.DTEND, startMillis + 3_600_000L)
                        put(CalendarContract.Events.ALL_DAY, 0)
                    },
                )!!
            provider.resetCounters()
            assertFalse(sync.hasWatchedCalendarChanges(listOf(unselectedUri)))
            assertEquals(0, provider.calendarQueryCalls.get())
            assertEquals(0, provider.reminderQueryCalls.get())
            assertEquals(1, provider.eventQueryCalls.get())

            provider.resetCounters()
            assertFalse(sync.hasWatchedCalendarChanges(listOf(CalendarContract.Events.CONTENT_URI)))
            assertEquals(0, provider.calendarQueryCalls.get())
            assertEquals(0, provider.reminderQueryCalls.get())

            // 4) Cloud sync metadata write-back (_sync_id, DIRTY) on watched event -> watermark still matches
            provider.update(
                watchedUri,
                ContentValues().apply {
                    put(CalendarContract.Events._SYNC_ID, "sync-meta-999")
                    put(CalendarContract.Events.DIRTY, 0)
                },
                null,
                null,
            )
            provider.resetCounters()
            assertFalse(sync.hasWatchedCalendarChanges(listOf(watchedUri)))
            assertEquals(0, provider.calendarQueryCalls.get())
            assertEquals(0, provider.reminderQueryCalls.get())

            // 5) Real edit on watched event -> watermark differs
            provider.update(
                watchedUri,
                ContentValues().apply {
                    put(CalendarContract.Events.TITLE, "Watched Event Edited")
                },
                null,
                null,
            )
            provider.resetCounters()
            assertTrue(sync.hasWatchedCalendarChanges(listOf(watchedUri)))
            assertEquals(0, provider.reminderQueryCalls.get())

            // Full syncNow() updates stored watermark
            assertEquals(CalendarSyncResult.Synced(1), sync.syncNow())
            assertFalse(sync.hasWatchedCalendarChanges())

            // 6) Changing selectedCalendarIds or exportCourses forces fallthrough to full syncNow()
            store.writePrefs(store.readPrefs().copy(selectedCalendarIds = setOf(1L, 3L)))
            assertTrue(sync.hasWatchedCalendarChanges())
            sync.syncNow()
            assertFalse(sync.hasWatchedCalendarChanges())

            store.writePrefs(store.readPrefs().copy(exportCourses = true))
            assertTrue(sync.hasWatchedCalendarChanges())
            sync.syncNow()
            assertFalse(sync.hasWatchedCalendarChanges())
        }

    @Test
    fun syncNowReturnsTypedSkippedAndFailedResultsOnDisabledPermissionsAndProviderErrors() =
        runBlocking {
            app.repo.load()
            val store = CalendarSyncStore(app, "cal_typed_res_${UUID.randomUUID()}")
            store.writePrefs(
                CalendarSyncPrefs(
                    enabled = false,
                    selectedCalendarIds = setOf(1L),
                    primaryCalendarId = 1L,
                    exportCourses = false,
                ),
            )
            val sync = SystemCalendarSync(app, app.repo, app.settings, store, testScope)

            // 1) Disabled -> Skipped(DISABLED)
            assertEquals(CalendarSyncResult.Skipped(CalendarSyncSkipReason.DISABLED), sync.syncNow())

            // 2) Missing permissions -> Skipped(MISSING_PERMISSIONS)
            store.writePrefs(store.readPrefs().copy(enabled = true))
            Shadows.shadowOf(app).denyPermissions(
                Manifest.permission.READ_CALENDAR,
                Manifest.permission.WRITE_CALENDAR,
            )
            assertEquals(CalendarSyncResult.Skipped(CalendarSyncSkipReason.MISSING_PERMISSIONS), sync.syncNow())

            // 3) CalendarContract query throws -> Failed with message, cause, and lastError updated
            Shadows.shadowOf(app).grantPermissions(
                Manifest.permission.READ_CALENDAR,
                Manifest.permission.WRITE_CALENDAR,
            )
            provider.failEventQueryWith = { IllegalStateException("provider query boom") }
            val queryFailed = sync.syncNow()
            assertTrue("Expected Failed on query throw, got $queryFailed", queryFailed is CalendarSyncResult.Failed)
            queryFailed as CalendarSyncResult.Failed
            assertEquals("provider query boom", queryFailed.message)
            assertTrue(queryFailed.cause is IllegalStateException)
            assertEquals("provider query boom", sync.state.value.lastError)
            assertFalse(sync.state.value.syncing)

            // 4) CalendarContract batch + fallback write throws -> Failed
            provider.failEventQueryWith = null
            val task =
                Task(
                    id = Ids.next(),
                    title = "Write Failure Task",
                    due = LocalDate.now().plusDays(1).atTime(11, 0),
                    dueHasTime = true,
                )
            app.repo.commit(Edits.saveAll(app.repo.snapshot.value, listOf(task), "seed-write-fail", System.currentTimeMillis()))
            provider.failBatchOnCalls[1] = { RuntimeException("batch fail") }
            provider.failEventInsertWith = { SecurityException("calendar write denied") }
            val writeFailed = sync.syncNow()
            assertTrue("Expected Failed on write throw, got $writeFailed", writeFailed is CalendarSyncResult.Failed)
            writeFailed as CalendarSyncResult.Failed
            assertEquals("calendar write denied", writeFailed.message)
            assertTrue(writeFailed.cause is SecurityException)
            assertEquals("calendar write denied", sync.state.value.lastError)
            assertFalse(sync.state.value.syncing)
        }

    @Test
    fun ensureLocalCalendarReturnsTypedCreatedAlreadyExistsAndFailedResults() =
        runBlocking {
            app.repo.load()
            provider.calendars.clear()
            provider.addCalendar(id = 10L, displayName = "Cloud", writable = true, accountName = "user@example.com", accountType = "com.google")

            val store = CalendarSyncStore(app, "cal_local_res_${UUID.randomUUID()}")
            val sync = SystemCalendarSync(app, app.repo, app.settings, store, testScope)

            // 1) Missing permissions -> Failed(MISSING_PERMISSIONS)
            Shadows.shadowOf(app).denyPermissions(
                Manifest.permission.READ_CALENDAR,
                Manifest.permission.WRITE_CALENDAR,
            )
            assertEquals(
                LocalCalendarResult.Failed(LocalCalendarFailureReason.MISSING_PERMISSIONS),
                sync.ensureLocalCalendar(),
            )

            Shadows.shadowOf(app).grantPermissions(
                Manifest.permission.READ_CALENDAR,
                Manifest.permission.WRITE_CALENDAR,
            )

            // 2) Provider returns null on OEM ROM -> Failed(INSERT_REJECTED)
            provider.allowCalendarInsert = false
            assertEquals(
                LocalCalendarResult.Failed(LocalCalendarFailureReason.INSERT_REJECTED),
                sync.ensureLocalCalendar(),
            )

            // 3) Provider throws -> Failed(PROVIDER_ERROR, cause)
            provider.allowCalendarInsert = true
            provider.failCalendarInsertWith = { IllegalStateException("oem insert blocked") }
            val errRes = sync.ensureLocalCalendar()
            assertTrue(errRes is LocalCalendarResult.Failed)
            errRes as LocalCalendarResult.Failed
            assertEquals(LocalCalendarFailureReason.PROVIDER_ERROR, errRes.reason)
            assertTrue(errRes.cause is IllegalStateException)

            // 4) Insert succeeds -> Created(id)
            provider.failCalendarInsertWith = null
            val created = sync.ensureLocalCalendar()
            assertTrue("Expected Created, got $created", created is LocalCalendarResult.Created)
            val createdId = (created as LocalCalendarResult.Created).calendarId
            assertTrue(createdId in sync.state.value.prefs.selectedCalendarIds)

            // 5) Calling again -> AlreadyExists(id)
            assertEquals(LocalCalendarResult.AlreadyExists(createdId), sync.ensureLocalCalendar())
        }
}

class FakeCalendarProvider : ContentProvider() {
    data class CalRow(
        val id: Long,
        val displayName: String,
        val writable: Boolean,
        val accountName: String = SystemCalendarSync.LOCAL_ACCOUNT_NAME,
        val accountType: String = CalendarContract.ACCOUNT_TYPE_LOCAL,
    )

    data class EventRow(
        val id: Long,
        val values: ContentValues,
    )

    val calendars = LinkedHashMap<Long, CalRow>()
    val events = LinkedHashMap<Long, EventRow>()
    val reminders = LinkedHashMap<Long, MutableList<Int>>()

    val applyBatchCalls = AtomicInteger(0)
    val queryCalls = AtomicInteger(0)
    val calendarQueryCalls = AtomicInteger(0)
    val eventQueryCalls = AtomicInteger(0)
    val reminderQueryCalls = AtomicInteger(0)
    val directInsertCalls = AtomicInteger(0)
    val directUpdateCalls = AtomicInteger(0)
    val directDeleteCalls = AtomicInteger(0)
    val batchMaxChunkOps = AtomicInteger(0)
    val batchEventYieldAllowedOps = AtomicInteger(0)
    val batchReminderDeleteOps = AtomicInteger(0)
    val batchReminderInsertOps = AtomicInteger(0)

    val failBatchOnCalls = mutableMapOf<Int, () -> Throwable>()
    var failEventQueryWith: (() -> Throwable)? = null
    var failEventInsertWith: (() -> Throwable)? = null
    var failCalendarInsertWith: (() -> Throwable)? = null
    var allowCalendarInsert: Boolean = true

    private val nextCalendarId = AtomicLong(100L)
    private val nextEventId = AtomicLong(1000L)
    private val nextReminderId = AtomicLong(1L)
    private val inBatch = ThreadLocal.withInitial { false }

    fun addCalendar(
        id: Long,
        displayName: String,
        writable: Boolean,
        accountName: String = SystemCalendarSync.LOCAL_ACCOUNT_NAME,
        accountType: String = CalendarContract.ACCOUNT_TYPE_LOCAL,
    ) {
        calendars[id] = CalRow(id, displayName, writable, accountName, accountType)
    }

    fun resetCounters() {
        applyBatchCalls.set(0)
        queryCalls.set(0)
        calendarQueryCalls.set(0)
        eventQueryCalls.set(0)
        reminderQueryCalls.set(0)
        directInsertCalls.set(0)
        directUpdateCalls.set(0)
        directDeleteCalls.set(0)
        batchMaxChunkOps.set(0)
        batchEventYieldAllowedOps.set(0)
        batchReminderDeleteOps.set(0)
        batchReminderInsertOps.set(0)
    }

    override fun onCreate(): Boolean = true

    override fun applyBatch(operations: ArrayList<ContentProviderOperation>): Array<ContentProviderResult> {
        val callNum = applyBatchCalls.incrementAndGet()
        batchMaxChunkOps.accumulateAndGet(operations.size, ::maxOf)
        for (op in operations) {
            val isEventsUri = op.uri.toString().startsWith(CalendarContract.Events.CONTENT_URI.toString())
            val isRemindersUri = op.uri.toString().startsWith(CalendarContract.Reminders.CONTENT_URI.toString())
            if (isEventsUri && op.isYieldAllowed) {
                batchEventYieldAllowedOps.incrementAndGet()
            }
            if (isRemindersUri && op.isDelete) {
                batchReminderDeleteOps.incrementAndGet()
            }
            if (isRemindersUri && op.isInsert) {
                batchReminderInsertOps.incrementAndGet()
            }
        }
        failBatchOnCalls[callNum]?.let { factory ->
            when (val err = factory()) {
                is OperationApplicationException -> throw err
                is RemoteException -> throw err
                is RuntimeException -> throw err
                else -> throw RuntimeException(err)
            }
        }
        inBatch.set(true)
        return try {
            super.applyBatch(operations)
        } finally {
            inBatch.set(false)
        }
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        queryCalls.incrementAndGet()
        val cols = projection ?: emptyArray()
        val cursor = MatrixCursor(cols)
        when {
            uri == CalendarContract.Calendars.CONTENT_URI -> {
                calendarQueryCalls.incrementAndGet()
                for (cal in calendars.values) {
                    val row =
                        cols.map { col ->
                            when (col) {
                                CalendarContract.Calendars._ID -> {
                                    cal.id
                                }

                                CalendarContract.Calendars.CALENDAR_DISPLAY_NAME -> {
                                    cal.displayName
                                }

                                CalendarContract.Calendars.ACCOUNT_NAME -> {
                                    cal.accountName
                                }

                                CalendarContract.Calendars.ACCOUNT_TYPE -> {
                                    cal.accountType
                                }

                                CalendarContract.Calendars.CALENDAR_COLOR -> {
                                    0xFF2B6CB0.toInt()
                                }

                                CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL -> {
                                    if (cal.writable) CalendarContract.Calendars.CAL_ACCESS_OWNER else CalendarContract.Calendars.CAL_ACCESS_READ
                                }

                                else -> {
                                    null
                                }
                            }
                        }
                    cursor.addRow(row)
                }
            }

            uri == CalendarContract.Events.CONTENT_URI -> {
                eventQueryCalls.incrementAndGet()
                failEventQueryWith?.let { throw it() }
                val filterIds =
                    if (selection != null && selection.startsWith("${CalendarContract.Events._ID} IN")) {
                        selectionArgs?.mapNotNull { it.toLongOrNull() }?.toSet()
                    } else {
                        null
                    }
                val filterCalendarIds =
                    if (selection != null && selection.startsWith("${CalendarContract.Events.CALENDAR_ID} IN (")) {
                        val inClauseEnd = selection.indexOf(')')
                        val placeholderCount =
                            if (inClauseEnd > 0) {
                                selection.substring(0, inClauseEnd).count { it == '?' }
                            } else {
                                0
                            }
                        selectionArgs
                            ?.take(placeholderCount)
                            ?.mapNotNull { it.toLongOrNull() }
                            ?.toSet()
                    } else {
                        null
                    }
                for (ev in events.values) {
                    if (filterIds != null && ev.id !in filterIds) continue
                    val evCalId = ev.values.getAsLong(CalendarContract.Events.CALENDAR_ID)
                    if (filterCalendarIds != null && (evCalId == null || evCalId !in filterCalendarIds)) continue
                    val row =
                        cols.map { col ->
                            when (col) {
                                CalendarContract.Events._ID -> ev.id
                                CalendarContract.Events.DELETED -> ev.values.getAsInteger(CalendarContract.Events.DELETED) ?: 0
                                else -> ev.values.get(col)
                            }
                        }
                    cursor.addRow(row)
                }
            }

            uri == CalendarContract.Reminders.CONTENT_URI -> {
                reminderQueryCalls.incrementAndGet()
                val filterIds = selectionArgs?.mapNotNull { it.toLongOrNull() }?.toSet()
                for ((eventId, mins) in reminders) {
                    if (filterIds != null && eventId !in filterIds) continue
                    for (min in mins) {
                        val row =
                            cols.map { col ->
                                when (col) {
                                    CalendarContract.Reminders.EVENT_ID -> eventId
                                    CalendarContract.Reminders.MINUTES -> min
                                    else -> null
                                }
                            }
                        cursor.addRow(row)
                    }
                }
            }
        }
        return cursor
    }

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ): Uri? {
        if (inBatch.get() != true) directInsertCalls.incrementAndGet()
        val cv = ContentValues(values)
        return when {
            uri.path == CalendarContract.Calendars.CONTENT_URI.path -> {
                failCalendarInsertWith?.let { throw it() }
                if (!allowCalendarInsert) return null
                val id = nextCalendarId.incrementAndGet()
                calendars[id] =
                    CalRow(
                        id = id,
                        displayName = cv.getAsString(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME).orEmpty(),
                        writable = true,
                        accountName = cv.getAsString(CalendarContract.Calendars.ACCOUNT_NAME).orEmpty(),
                        accountType = cv.getAsString(CalendarContract.Calendars.ACCOUNT_TYPE).orEmpty(),
                    )
                ContentUris.withAppendedId(CalendarContract.Calendars.CONTENT_URI, id)
            }

            uri == CalendarContract.Events.CONTENT_URI -> {
                failEventInsertWith?.let { throw it() }
                val id = nextEventId.incrementAndGet()
                events[id] = EventRow(id, cv)
                ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id)
            }

            uri == CalendarContract.Reminders.CONTENT_URI -> {
                val eventId = cv.getAsLong(CalendarContract.Reminders.EVENT_ID) ?: return null
                val minutes = cv.getAsInteger(CalendarContract.Reminders.MINUTES) ?: return null
                reminders.getOrPut(eventId) { mutableListOf() }.add(minutes)
                ContentUris.withAppendedId(CalendarContract.Reminders.CONTENT_URI, nextReminderId.incrementAndGet())
            }

            else -> {
                null
            }
        }
    }

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int {
        if (inBatch.get() != true) directUpdateCalls.incrementAndGet()
        if (uri.toString().startsWith(CalendarContract.Events.CONTENT_URI.toString())) {
            val id = runCatching { ContentUris.parseId(uri) }.getOrNull() ?: return 0
            val existing = events[id]
            if (existing != null) {
                val merged = ContentValues(existing.values)
                if (values != null) {
                    merged.putAll(values)
                }
                events[id] = EventRow(id, merged)
                return 1
            }
        }
        return 0
    }

    override fun delete(
        uri: Uri,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int {
        if (inBatch.get() != true) directDeleteCalls.incrementAndGet()
        return when {
            uri.toString().startsWith(CalendarContract.Events.CONTENT_URI.toString()) -> {
                val id = runCatching { ContentUris.parseId(uri) }.getOrNull() ?: return 0
                reminders.remove(id)
                if (events.remove(id) != null) 1 else 0
            }

            uri == CalendarContract.Reminders.CONTENT_URI -> {
                val eventId = selectionArgs?.firstOrNull()?.toLongOrNull() ?: return 0
                val removed = reminders.remove(eventId)?.size ?: 0
                removed
            }

            else -> {
                0
            }
        }
    }

    override fun getType(uri: Uri): String? = null
}
