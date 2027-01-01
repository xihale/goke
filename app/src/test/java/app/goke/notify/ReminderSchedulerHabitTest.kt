package app.goke.notify

import android.app.AlarmManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.goke.SmokeTestApp
import app.goke.core.model.Course
import app.goke.core.model.EventKind
import app.goke.core.model.Habit
import app.goke.core.model.HabitScheduleType
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.data.Settings
import app.goke.fireBroadcast
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class ReminderSchedulerHabitTest {
    private val ctx: Context
        get() = ApplicationProvider.getApplicationContext()

    private val semester =
        Semester(
            id = "sem-habit-1",
            name = "2026-2",
            week1Monday = LocalDate.of(2026, 3, 2), // Monday, Week 1
            totalWeeks = 18,
            isCurrent = true,
        )

    @Test
    fun rescheduleSchedulesHabitsWithWindowedAlarmsAndPreservesExtras() =
        runBlocking {
            val today = LocalDate.of(2026, 3, 2)
            val now = LocalDateTime.of(today, LocalTime.of(7, 0))
            val habit =
                Habit(
                    id = "hab-window-1",
                    name = "Drink Water",
                    scheduleType = HabitScheduleType.WEEKDAYS,
                    weekdays = setOf(1), // Monday only -> 2026-03-02 and 2026-03-09
                    reminderTimes = listOf(LocalTime.of(9, 0)),
                )
            val course =
                Course(
                    id = "c-exact-1",
                    semesterId = semester.id,
                    name = "Data Structures",
                    room = "Room 101",
                    dayOfWeek = 1,
                    startPeriod = 1,
                    endPeriod = 2,
                    startTime = LocalTime.of(10, 0),
                    endTime = LocalTime.of(11, 40),
                    weeks = setOf(1),
                    remindMinutes = 15,
                )
            val snap = Snapshot(semesters = listOf(semester), courses = listOf(course), habits = listOf(habit))
            val st =
                Settings(
                    remindCourse = true,
                    remindExam = false,
                    remindTask = true,
                    remindEvent = false,
                    dailyDigest = false,
                    eveningDigest = false,
                )

            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val shadowAm = shadowOf(am)
            ShadowAlarmManager.setCanScheduleExactAlarms(true)
            ReminderScheduler.clearPersistedSignature(ctx)

            val scheduler = ReminderScheduler(ctx)
            scheduler.reschedule(snap, st, now)

            val delivered = shadowAm.scheduledAlarms.associateWith { shadowAm.fireBroadcast(it) }
            val habitEntries = delivered.filterValues { it.getStringExtra(ReminderReceiver.EXTRA_HABIT_ID) == habit.id }
            val courseEntries = delivered.filterValues { it.getStringExtra(ReminderReceiver.EXTRA_COURSE_ID) == course.id }

            assertEquals(2, habitEntries.size)
            for ((alarm, intent) in habitEntries) {
                assertEquals(AlarmManager.RTC_WAKEUP, alarm.getType())
                assertFalse(alarm.isAllowWhileIdle)
                assertEquals(ReminderScheduler.HABIT_ALARM_WINDOW_MILLIS, alarm.windowLengthMs)
                assertEquals(habit.id, intent.getStringExtra(ReminderReceiver.EXTRA_HABIT_ID))
                assertNotNull(intent.getStringExtra(ReminderReceiver.EXTRA_HABIT_DATE))
                assertEquals(habit.name, intent.getStringExtra(ReminderReceiver.EXTRA_TITLE))
                assertFalse(intent.getBooleanExtra(ReminderReceiver.EXTRA_DIGEST, true))
                assertFalse(intent.getBooleanExtra(ReminderReceiver.EXTRA_IMPORTANT, true))
            }
            assertEquals(
                setOf("2026-03-02", "2026-03-09"),
                habitEntries.values.map { it.getStringExtra(ReminderReceiver.EXTRA_HABIT_DATE) }.toSet(),
            )

            assertEquals(1, courseEntries.size)
            val courseAlarm = courseEntries.keys.single()
            assertEquals(AlarmManager.RTC_WAKEUP, courseAlarm.getType())
            assertTrue(courseAlarm.isAllowWhileIdle)
            assertEquals(ShadowAlarmManager.WINDOW_EXACT, courseAlarm.windowLengthMs)

            // When exact alarms are not permitted, habit reminders still use setWindow
            // while non-windowed reminders fall back to setAndAllowWhileIdle.
            ShadowAlarmManager.setCanScheduleExactAlarms(false)
            scheduler.reschedule(snap, st, now)

            val fallback = shadowAm.scheduledAlarms.associateWith { shadowAm.fireBroadcast(it) }
            val fallbackHabits = fallback.filterValues { it.getStringExtra(ReminderReceiver.EXTRA_HABIT_ID) == habit.id }
            val fallbackCourses = fallback.filterValues { it.getStringExtra(ReminderReceiver.EXTRA_COURSE_ID) == course.id }

            assertEquals(2, fallbackHabits.size)
            for (alarm in fallbackHabits.keys) {
                assertEquals(AlarmManager.RTC_WAKEUP, alarm.getType())
                assertFalse(alarm.isAllowWhileIdle)
                assertEquals(ReminderScheduler.HABIT_ALARM_WINDOW_MILLIS, alarm.windowLengthMs)
            }

            assertEquals(1, fallbackCourses.size)
            assertTrue(fallbackCourses.keys.single().isAllowWhileIdle)
            assertEquals(ShadowAlarmManager.WINDOW_HEURISTIC, fallbackCourses.keys.single().windowLengthMs)
        }

    @Test
    fun reschedulePreventsHabitsFromEvictingTimeSensitiveRemindersUnderMaxCap() =
        runBlocking {
            val today = LocalDate.of(2026, 3, 2)
            val now = LocalDateTime.of(today, LocalTime.of(6, 0))

            // 5 important exam tasks + 35 regular tasks = 40 time-sensitive reminders (all later than the habits)
            val examTasks =
                (1..5).map { idx ->
                    Task(
                        id = "exam-$idx",
                        title = "Exam $idx",
                        due = LocalDateTime.of(today.plusDays(2), LocalTime.of(9 + idx, 0)),
                        dueHasTime = true,
                        remindMinutes = 30,
                        extra = mapOf("kind" to EventKind.EXAM.name),
                    )
                }
            val regularTasks =
                (1..35).map { idx ->
                    val dayOffset = 1L + ((idx - 1) / 10)
                    val hour = 9 + ((idx - 1) % 10)
                    Task(
                        id = "task-$idx",
                        title = "Task $idx",
                        due = LocalDateTime.of(today.plusDays(dayOffset), LocalTime.of(hour, 30)),
                        dueHasTime = true,
                        remindMinutes = 15,
                    )
                }
            // Earlier habit reminders that would have evicted later tasks under old nonDigestOnes logic
            val earlyHabit =
                Habit(
                    id = "hab-early",
                    name = "Early Habit",
                    scheduleType = HabitScheduleType.DAILY,
                    reminderTimes = listOf(LocalTime.of(7, 0), LocalTime.of(7, 30)),
                )

            val snap = Snapshot(semesters = listOf(semester), tasks = examTasks + regularTasks, habits = listOf(earlyHabit))
            val st =
                Settings(
                    remindCourse = false,
                    remindExam = true,
                    remindTask = true,
                    remindEvent = false,
                    dailyDigest = false,
                    eveningDigest = false,
                )

            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val shadowAm = shadowOf(am)
            ShadowAlarmManager.setCanScheduleExactAlarms(true)
            ReminderScheduler.clearPersistedSignature(ctx)

            val scheduler = ReminderScheduler(ctx)
            scheduler.reschedule(snap, st, now)

            val delivered = shadowAm.scheduledAlarms.map { shadowAm.fireBroadcast(it) }
            assertEquals(ReminderScheduler.MAX, delivered.size)
            assertEquals(0, delivered.count { it.getStringExtra(ReminderReceiver.EXTRA_HABIT_ID) != null })
            assertEquals(5, delivered.count { it.getBooleanExtra(ReminderReceiver.EXTRA_IMPORTANT, false) })
            assertEquals(
                (examTasks + regularTasks).map { it.id }.toSet(),
                delivered.mapNotNull { it.getStringExtra(ReminderReceiver.EXTRA_TASK_ID) }.toSet(),
            )
        }

    @Test
    fun rescheduleSharesRemainingSlotsChronologicallyBetweenHabitsAndDigests() =
        runBlocking {
            val today = LocalDate.of(2026, 3, 2)
            val now = LocalDateTime.of(today, LocalTime.of(6, 0))

            // 36 regular tasks -> leaves 4 remaining slots under MAX = 40
            val regularTasks =
                (1..36).map { idx ->
                    val dayOffset = 2L + ((idx - 1) / 10)
                    val hour = 9 + ((idx - 1) % 10)
                    Task(
                        id = "task-rem-$idx",
                        title = "Task $idx",
                        due = LocalDateTime.of(today.plusDays(dayOffset), LocalTime.of(hour, 30)),
                        dueHasTime = true,
                        remindMinutes = 15,
                    )
                }
            // Daily habit at 08:00 (after 07:30 morning digest, before 21:00 evening digest)
            val habit =
                Habit(
                    id = "hab-chron",
                    name = "Morning Stretch",
                    scheduleType = HabitScheduleType.DAILY,
                    reminderTimes = listOf(LocalTime.of(8, 0)),
                )
            // Courses on Mon..Wed so digests are non-empty on 2026-03-02, 2026-03-03, 2026-03-04
            val courses =
                listOf(1, 2, 3).map { dow ->
                    Course(
                        id = "c-dig-$dow",
                        semesterId = semester.id,
                        name = "Course $dow",
                        dayOfWeek = dow,
                        startPeriod = 1,
                        endPeriod = 2,
                        startTime = LocalTime.of(10, 0),
                        endTime = LocalTime.of(11, 40),
                        weeks = setOf(1),
                    )
                }

            val snap = Snapshot(semesters = listOf(semester), courses = courses, tasks = regularTasks, habits = listOf(habit))
            val st =
                Settings(
                    remindCourse = false,
                    remindExam = false,
                    remindTask = true,
                    remindEvent = false,
                    dailyDigest = true,
                    digestHour = 7,
                    digestMinute = 30,
                    eveningDigest = true,
                    eveningDigestHour = 21,
                    eveningDigestMinute = 0,
                )

            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val shadowAm = shadowOf(am)
            ShadowAlarmManager.setCanScheduleExactAlarms(true)
            ReminderScheduler.clearPersistedSignature(ctx)

            val scheduler = ReminderScheduler(ctx)
            scheduler.reschedule(snap, st, now)

            val delivered = shadowAm.scheduledAlarms.map { it to shadowAm.fireBroadcast(it) }
            assertEquals(ReminderScheduler.MAX, delivered.size)

            val taskIds = delivered.mapNotNull { (_, intent) -> intent.getStringExtra(ReminderReceiver.EXTRA_TASK_ID) }.toSet()
            assertEquals(regularTasks.map { it.id }.toSet(), taskIds)

            // Remaining 4 windowed slots in chronological order:
            // 1. 2026-03-02 07:30 morning digest
            // 2. 2026-03-02 08:00 habit
            // 3. 2026-03-02 21:00 evening digest
            // 4. 2026-03-03 07:30 morning digest
            val windowed =
                delivered
                    .filter { (_, intent) ->
                        intent.getBooleanExtra(ReminderReceiver.EXTRA_DIGEST, false) ||
                            intent.getStringExtra(ReminderReceiver.EXTRA_HABIT_ID) != null
                    }.sortedBy { (alarm, _) -> alarm.triggerAtMs }

            assertEquals(4, windowed.size)
            assertTrue(windowed[0].second.getBooleanExtra(ReminderReceiver.EXTRA_DIGEST, false))
            assertEquals(habit.id, windowed[1].second.getStringExtra(ReminderReceiver.EXTRA_HABIT_ID))
            assertEquals("2026-03-02", windowed[1].second.getStringExtra(ReminderReceiver.EXTRA_HABIT_DATE))
            assertTrue(windowed[2].second.getBooleanExtra(ReminderReceiver.EXTRA_DIGEST, false))
            assertTrue(windowed[3].second.getBooleanExtra(ReminderReceiver.EXTRA_DIGEST, false))
            for ((alarm, _) in windowed) {
                assertFalse(alarm.isAllowWhileIdle)
            }
        }

    @Test
    fun rescheduleReRegistersHabitAlarmsWhenSignatureVersionChangesFromV2ToV3() =
        runBlocking {
            val today = LocalDate.of(2026, 3, 2)
            val now = LocalDateTime.of(today, LocalTime.of(7, 0))
            val habit =
                Habit(
                    id = "hab-sig-1",
                    name = "Read Book",
                    scheduleType = HabitScheduleType.WEEKDAYS,
                    weekdays = setOf(1),
                    reminderTimes = listOf(LocalTime.of(9, 0)),
                )
            val snap = Snapshot(semesters = listOf(semester), habits = listOf(habit))
            val st =
                Settings(
                    remindCourse = false,
                    remindExam = false,
                    remindTask = true,
                    remindEvent = false,
                    dailyDigest = false,
                    eveningDigest = false,
                )

            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val shadowAm = shadowOf(am)
            ShadowAlarmManager.setCanScheduleExactAlarms(true)

            val reminders = ReminderScheduler.compute(ctx, snap, st, now)
            val zone = ZoneId.systemDefault()
            val v2Signature = computeLegacyV2Signature(reminders, canExact = true, zoneId = zone.id, bootCount = 7)

            val sp = ctx.getSharedPreferences(ReminderScheduler.SIG_PREFS_NAME, Context.MODE_PRIVATE)
            sp
                .edit()
                .putString(ReminderScheduler.KEY_SIGNATURE, v2Signature)
                .commit()

            // Fresh scheduler with persisted legacy v2 signature must NOT skip re-registration after upgrade to split v4
            ReminderScheduler(ctx, bootCountProvider = { 7 }).reschedule(snap, st, now)

            val persistedReminderSignature = sp.getString(ReminderScheduler.KEY_REMINDER_SIGNATURE, null)
            assertNotNull(persistedReminderSignature)
            assertNotEquals(v2Signature, persistedReminderSignature)
            assertNotNull(sp.getString(ReminderScheduler.KEY_MUTE_SIGNATURE, null))
            assertEquals(null, sp.getString(ReminderScheduler.KEY_SIGNATURE, null))
            assertTrue(shadowAm.scheduledAlarms.isNotEmpty())
            val habitAlarms =
                shadowAm.scheduledAlarms.filter {
                    shadowAm.fireBroadcast(it).getStringExtra(ReminderReceiver.EXTRA_HABIT_ID) == habit.id
                }
            assertEquals(2, habitAlarms.size)
            for (alarm in habitAlarms) {
                assertFalse(alarm.isAllowWhileIdle)
                assertEquals(ReminderScheduler.HABIT_ALARM_WINDOW_MILLIS, alarm.windowLengthMs)
            }

            // Subsequent fresh scheduler seeing the matching v3 signature skips re-registration
            assertTrue(shadowAm.scheduledAlarms.isEmpty())
            ReminderScheduler(ctx, bootCountProvider = { 7 }).reschedule(snap, st, now)
            assertTrue(shadowAm.scheduledAlarms.isEmpty())
        }

    private fun computeLegacyV2Signature(
        reminders: List<Reminder>,
        canExact: Boolean,
        zoneId: String,
        bootCount: Int,
    ): String {
        val md = MessageDigest.getInstance("SHA-256")

        fun feed(value: String?) {
            val bytes = (value ?: "\u0000").toByteArray(Charsets.UTF_8)
            md.update(bytes)
            md.update(0x1F)
        }

        feed("v2")
        feed(bootCount.toString())
        feed(zoneId)
        feed(if (canExact) "1" else "0")
        feed(reminders.size.toString())
        for (r in reminders) {
            feed(r.triggerAt.toString())
            feed(r.title)
            feed(r.text)
            feed(r.key)
            feed(r.taskId)
            feed(if (r.persistent) "1" else "0")
            feed(if (r.important) "1" else "0")
            feed(r.courseId)
            feed(r.courseDate?.toString())
            feed(r.courseStartPeriod?.toString())
            feed(r.courseEndPeriod?.toString())
            feed(if (r.digest) "1" else "0")
            feed(r.digestDate?.toString())
            feed(r.targetAt?.toString())
            md.update(0x1E)
        }
        feed("0")
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
