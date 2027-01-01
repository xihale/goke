package app.goke.notify

import android.app.AlarmManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.goke.SmokeTestApp
import app.goke.core.model.Course
import app.goke.core.model.EventKind
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.data.Settings
import app.goke.fireBroadcast
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class, shadows = [CountingPendingIntentShadow::class])
class ReminderSchedulerSplitReconcileTest {
    private val ctx: Context
        get() = ApplicationProvider.getApplicationContext()

    private val semester =
        Semester(
            id = "sem-split-1",
            name = "2026-2",
            week1Monday = LocalDate.of(2026, 3, 2), // Monday, Week 1
            totalWeeks = 18,
            isCurrent = true,
        )

    private val today = LocalDate.of(2026, 3, 2)
    private val now = LocalDateTime.of(today, LocalTime.of(7, 0))

    private fun baseSettings(autoMute: Boolean = true) =
        Settings(
            remindCourse = false,
            remindExam = false,
            remindTask = true,
            remindEvent = false,
            dailyDigest = false,
            eveningDigest = false,
            autoMute = autoMute,
        )

    private fun course(
        id: String,
        startHour: Int,
        startMinute: Int,
        endHour: Int,
        endMinute: Int,
        kind: EventKind = EventKind.NORMAL,
    ) = Course(
        id = id,
        semesterId = semester.id,
        name = "Course $id",
        kind = kind,
        dayOfWeek = 1,
        startPeriod = 1,
        endPeriod = 2,
        startTime = LocalTime.of(startHour, startMinute),
        endTime = LocalTime.of(endHour, endMinute),
        weeks = setOf(1),
    )

    private fun task(
        id: String,
        title: String,
        hour: Int,
        minute: Int = 0,
    ) = Task(
        id = id,
        title = title,
        due = LocalDateTime.of(today, LocalTime.of(hour, minute)),
        dueHasTime = true,
        remindMinutes = 15,
    )

    @Before
    fun setUp() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        ReminderScheduler.clearPersistedSignature(ctx)
        CountingPendingIntentShadow.reset()
    }

    @Test
    fun warmReminderEditWithActiveMutesSkipsAllMuteCallsAndUpdatesOnlyChangedSlot() =
        runBlocking {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val shadowAm = shadowOf(am)
            val c1 = course("c1", 9, 0, 10, 40)
            val c2 = course("c2", 14, 0, 15, 40)
            val t1 = task("t1", "Task 1", 10, 0)
            val t2 = task("t2", "Task 2", 12, 0)
            val t3 = task("t3", "Task 3", 16, 0)
            val snap1 = Snapshot(semesters = listOf(semester), courses = listOf(c1, c2), tasks = listOf(t1, t2, t3))
            val st = baseSettings(autoMute = true)

            val scheduler = ReminderScheduler(ctx, bootCountProvider = { 10 })
            scheduler.reschedule(snap1, st, now)

            // Initial cold start schedules 3 reminders + 4 mute alarms (2 start + 2 end)
            assertEquals(3 + 4, shadowAm.scheduledAlarms.size)

            CountingPendingIntentShadow.reset()

            // Edit only t2 in place (same chronological index 1)
            val t2Edited = t2.copy(title = "Task 2 Updated", due = LocalDateTime.of(today, LocalTime.of(12, 30)))
            val snap2 = snap1.copy(tasks = listOf(t1, t2Edited, t3))
            scheduler.reschedule(snap2, st, now)

            // Zero mute calls, zero reminder cancellations, only slot 1 updated
            assertTrue(CountingPendingIntentShadow.muteNoCreateCodes.isEmpty())
            assertTrue(CountingPendingIntentShadow.muteUpdateCodes.isEmpty())
            assertTrue(CountingPendingIntentShadow.reminderNoCreateCodes.isEmpty())
            assertEquals(listOf(1), CountingPendingIntentShadow.reminderUpdateCodes)

            // Verify AlarmManager holds 3 reminders (with updated t2) and all 4 mute alarms intact
            val delivered = shadowAm.scheduledAlarms.map { it to shadowAm.fireBroadcast(it) }
            val reminderIntents = delivered.filter { (_, intent) -> intent.getStringExtra(ReminderReceiver.EXTRA_TASK_ID) != null }
            val muteIntents =
                delivered.filter { (_, intent) ->
                    intent.action == MuteReceiver.ACTION_MUTE || intent.action == MuteReceiver.ACTION_UNMUTE
                }
            assertEquals(3, reminderIntents.size)
            assertEquals(4, muteIntents.size)
            val t2Entry = reminderIntents.single { (_, intent) -> intent.getStringExtra(ReminderReceiver.EXTRA_TASK_ID) == "t2" }
            assertEquals("Task 2 Updated", t2Entry.second.getStringExtra(ReminderReceiver.EXTRA_TITLE))
            val expectedTriggerMs =
                LocalDateTime
                    .of(today, LocalTime.of(12, 15))
                    .atZone(ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli()
            assertEquals(expectedTriggerMs, t2Entry.first.triggerAtMs)
        }

    @Test
    fun warmReminderShrinkCancelsOnlyTrailingSlotsWithoutFullRangeScan() =
        runBlocking {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val shadowAm = shadowOf(am)
            val tasks =
                listOf(
                    task("t1", "Task 1", 9, 0),
                    task("t2", "Task 2", 10, 0),
                    task("t3", "Task 3", 11, 0),
                    task("t4", "Task 4", 12, 0),
                    task("t5", "Task 5", 13, 0),
                )
            val st = baseSettings(autoMute = false)
            val scheduler = ReminderScheduler(ctx, bootCountProvider = { 10 })
            scheduler.reschedule(Snapshot(semesters = listOf(semester), tasks = tasks), st, now)
            assertEquals(5, shadowAm.scheduledAlarms.size)

            CountingPendingIntentShadow.reset()

            // Shrink from 5 reminders down to 2 (keep t1 and t2 unchanged)
            scheduler.reschedule(Snapshot(semesters = listOf(semester), tasks = tasks.take(2)), st, now)

            // Only trailing indices 2, 3, 4 are cancelled; slots 0 and 1 are untouched; zero full 0 until MAX scan
            assertEquals(listOf(2, 3, 4), CountingPendingIntentShadow.reminderNoCreateCodes)
            assertTrue(CountingPendingIntentShadow.reminderUpdateCodes.isEmpty())
            assertTrue(CountingPendingIntentShadow.muteNoCreateCodes.isEmpty())
            assertTrue(CountingPendingIntentShadow.muteUpdateCodes.isEmpty())
            assertEquals(2, shadowAm.scheduledAlarms.size)
        }

    @Test
    fun warmMuteReconciliationUpdatesOnlyChangedBoundariesIncludingAdjacentSlots() =
        runBlocking {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val shadowAm = shadowOf(am)
            val c1 = course("c1", 9, 0, 10, 40, kind = EventKind.NORMAL)
            val c2 = course("c2", 14, 0, 15, 40, kind = EventKind.NORMAL)
            val t1 = task("t1", "Task 1", 12, 0)
            val st = baseSettings(autoMute = true)
            val scheduler = ReminderScheduler(ctx, bootCountProvider = { 10 })

            scheduler.reschedule(Snapshot(semesters = listOf(semester), courses = listOf(c1, c2), tasks = listOf(t1)), st, now)
            assertEquals(1 + 4, shadowAm.scheduledAlarms.size)

            // 1. Flip c1 to exam (silent = true) -> only slot 0 start (MUTE_BASE + 0) updates; slot 0 end and slot 1 untouched
            CountingPendingIntentShadow.reset()
            val c1Exam = c1.copy(kind = EventKind.EXAM)
            scheduler.reschedule(Snapshot(semesters = listOf(semester), courses = listOf(c1Exam, c2), tasks = listOf(t1)), st, now)

            assertTrue(CountingPendingIntentShadow.reminderNoCreateCodes.isEmpty())
            assertTrue(CountingPendingIntentShadow.reminderUpdateCodes.isEmpty())
            assertTrue(CountingPendingIntentShadow.muteNoCreateCodes.isEmpty())
            assertEquals(listOf(ReminderScheduler.MUTE_BASE), CountingPendingIntentShadow.muteUpdateCodes)

            // 2. Move c2 to be adjacent to c1Exam (10:40 - 12:00):
            //    - slot 0 end (MUTE_BASE + 1) becomes suppressed by hasAdjacentNext -> cancelled
            //    - slot 0 start (MUTE_BASE + 0) unchanged -> untouched
            //    - slot 1 start (MUTE_BASE + 2) and end (MUTE_BASE + 3) updated
            CountingPendingIntentShadow.reset()
            val c2Adjacent = c2.copy(startTime = LocalTime.of(10, 40), endTime = LocalTime.of(12, 0))
            scheduler.reschedule(Snapshot(semesters = listOf(semester), courses = listOf(c1Exam, c2Adjacent), tasks = listOf(t1)), st, now)

            assertEquals(listOf(ReminderScheduler.MUTE_BASE + 1), CountingPendingIntentShadow.muteNoCreateCodes)
            assertEquals(listOf(ReminderScheduler.MUTE_BASE + 2, ReminderScheduler.MUTE_BASE + 3), CountingPendingIntentShadow.muteUpdateCodes)
            assertEquals(1 + 3, shadowAm.scheduledAlarms.size)

            // 3. Remove c2Adjacent -> slot 0 end (MUTE_BASE + 1) restored, slot 1 start & end cancelled
            CountingPendingIntentShadow.reset()
            scheduler.reschedule(Snapshot(semesters = listOf(semester), courses = listOf(c1Exam), tasks = listOf(t1)), st, now)

            assertEquals(listOf(ReminderScheduler.MUTE_BASE + 1), CountingPendingIntentShadow.muteUpdateCodes)
            assertEquals(listOf(ReminderScheduler.MUTE_BASE + 2, ReminderScheduler.MUTE_BASE + 3), CountingPendingIntentShadow.muteNoCreateCodes)
            assertEquals(1 + 2, shadowAm.scheduledAlarms.size)
        }

    @Test
    fun coldStartWithChangedRemindersAndUnchangedMutesSkipsCancelMutes() =
        runBlocking {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val shadowAm = shadowOf(am)
            val c1 = course("c1", 9, 0, 10, 40)
            val t1 = task("t1", "Task 1", 11, 0)
            val st = baseSettings(autoMute = true)

            // Initial cold start populates both split signatures
            ReminderScheduler(ctx, bootCountProvider = { 10 }).reschedule(
                Snapshot(semesters = listOf(semester), courses = listOf(c1), tasks = listOf(t1)),
                st,
                now,
            )
            assertEquals(1 + 2, shadowAm.scheduledAlarms.size)

            CountingPendingIntentShadow.reset()

            // Simulate process restart with changed task reminder but identical course mute slots
            val t2 = task("t2", "Task 2", 13, 0)
            ReminderScheduler(ctx, bootCountProvider = { 10 }).reschedule(
                Snapshot(semesters = listOf(semester), courses = listOf(c1), tasks = listOf(t1, t2)),
                st,
                now,
            )

            // Reminder domain does cold-start full cancelAll() + register, while mute domain does ZERO calls
            assertEquals(ReminderScheduler.MAX, CountingPendingIntentShadow.reminderNoCreateCodes.size)
            assertEquals(listOf(0, 1), CountingPendingIntentShadow.reminderUpdateCodes)
            assertTrue(CountingPendingIntentShadow.muteNoCreateCodes.isEmpty())
            assertTrue(CountingPendingIntentShadow.muteUpdateCodes.isEmpty())
            // Existing 2 mute alarms remain scheduled alongside the 2 new reminder alarms
            assertEquals(2 + 2, shadowAm.scheduledAlarms.size)
        }

    @Test
    fun legacySignatureUpgradeAndClearPersistedSignatureForceFullRescheduleForBothDomains() =
        runBlocking {
            val c1 = course("c1", 9, 0, 10, 40)
            val t1 = task("t1", "Task 1", 11, 0)
            val snap = Snapshot(semesters = listOf(semester), courses = listOf(c1), tasks = listOf(t1))
            val st = baseSettings(autoMute = true)
            val sp = ctx.getSharedPreferences(ReminderScheduler.SIG_PREFS_NAME, Context.MODE_PRIVATE)

            // Seed only legacy combined signature (simulating pre-split install)
            sp
                .edit()
                .clear()
                .putString(ReminderScheduler.KEY_SIGNATURE, "legacy-v3-digest")
                .commit()

            CountingPendingIntentShadow.reset()
            val scheduler = ReminderScheduler(ctx, bootCountProvider = { 10 })
            scheduler.reschedule(snap, st, now)

            // Both domains must perform full cold-start cleanup and registration
            assertEquals(ReminderScheduler.MAX, CountingPendingIntentShadow.reminderNoCreateCodes.size)
            assertEquals(listOf(0), CountingPendingIntentShadow.reminderUpdateCodes)
            assertEquals(2 * ReminderScheduler.MAX_MUTE_PAIRS, CountingPendingIntentShadow.muteNoCreateCodes.size)
            assertEquals(listOf(ReminderScheduler.MUTE_BASE, ReminderScheduler.MUTE_BASE + 1), CountingPendingIntentShadow.muteUpdateCodes)

            assertNull(sp.getString(ReminderScheduler.KEY_SIGNATURE, null))
            assertNotNull(sp.getString(ReminderScheduler.KEY_REMINDER_SIGNATURE, null))
            assertNotNull(sp.getString(ReminderScheduler.KEY_MUTE_SIGNATURE, null))

            // Calling clearPersistedSignature() clears both in-memory and persisted state
            scheduler.clearPersistedSignature()
            assertNull(sp.getString(ReminderScheduler.KEY_SIGNATURE, null))
            assertNull(sp.getString(ReminderScheduler.KEY_REMINDER_SIGNATURE, null))
            assertNull(sp.getString(ReminderScheduler.KEY_MUTE_SIGNATURE, null))

            CountingPendingIntentShadow.reset()
            scheduler.reschedule(snap, st, now)

            assertEquals(ReminderScheduler.MAX, CountingPendingIntentShadow.reminderNoCreateCodes.size)
            assertEquals(listOf(0), CountingPendingIntentShadow.reminderUpdateCodes)
            assertEquals(2 * ReminderScheduler.MAX_MUTE_PAIRS, CountingPendingIntentShadow.muteNoCreateCodes.size)
            assertEquals(listOf(ReminderScheduler.MUTE_BASE, ReminderScheduler.MUTE_BASE + 1), CountingPendingIntentShadow.muteUpdateCodes)
        }
}
