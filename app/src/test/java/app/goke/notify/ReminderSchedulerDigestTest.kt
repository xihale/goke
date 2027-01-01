package app.goke.notify

import android.app.AlarmManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.goke.SmokeTestApp
import app.goke.core.agenda.BlockItem
import app.goke.core.agenda.TaskItem
import app.goke.core.model.Course
import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.core.subscription.SubscribedEvent
import app.goke.data.Settings
import app.goke.fireBroadcast
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
class ReminderSchedulerDigestTest {
    private val ctx: Context
        get() = ApplicationProvider.getApplicationContext()

    private val semester =
        Semester(
            id = "sem-1",
            name = "2026-2",
            week1Monday = LocalDate.of(2026, 3, 2), // Monday, Week 1
            totalWeeks = 18,
            isCurrent = true,
        )

    @Test
    fun morningAndEveningDigestsIncludeFirstClassRoomAndTaskCounts() {
        val monCourse =
            Course(
                id = "c-mon",
                semesterId = "sem-1",
                name = "线性代数",
                room = "教1-101",
                dayOfWeek = 1, // Mon 2026-03-02
                startPeriod = 1,
                endPeriod = 2,
                startTime = LocalTime.of(8, 30),
                endTime = LocalTime.of(10, 5),
                weeks = setOf(1),
            )
        val tueEarlyCourse =
            Course(
                id = "c-tue-1",
                semesterId = "sem-1",
                name = "高等数学",
                room = "教3-201",
                dayOfWeek = 2, // Tue 2026-03-03
                startPeriod = 1,
                endPeriod = 2,
                startTime = LocalTime.of(8, 0),
                endTime = LocalTime.of(9, 40),
                weeks = setOf(1),
            )
        val tueLateCourse =
            Course(
                id = "c-tue-2",
                semesterId = "sem-1",
                name = "大学物理",
                room = "教2-305",
                dayOfWeek = 2, // Tue 2026-03-03
                startPeriod = 3,
                endPeriod = 4,
                startTime = LocalTime.of(10, 0),
                endTime = LocalTime.of(11, 40),
                weeks = setOf(1),
            )
        val tueTask1 =
            Task(
                id = "t-1",
                title = "高数作业",
                due = LocalDateTime.of(2026, 3, 3, 22, 0),
                dueHasTime = true,
            )
        val tueTask2 =
            Task(
                id = "t-2",
                title = "物理预习",
                due = LocalDateTime.of(2026, 3, 3, 23, 0),
                dueHasTime = true,
            )
        val tueDoneTask =
            Task(
                id = "t-done",
                title = "已完成任务",
                due = LocalDateTime.of(2026, 3, 3, 23, 0),
                dueHasTime = true,
                done = true,
            )

        val snap =
            Snapshot(
                semesters = listOf(semester),
                courses = listOf(monCourse, tueLateCourse, tueEarlyCourse),
                tasks = listOf(tueTask1, tueTask2, tueDoneTask),
            )
        val st =
            Settings(
                remindCourse = false,
                remindExam = false,
                remindTask = false,
                remindEvent = false,
                dailyDigest = true,
                digestHour = 7,
                digestMinute = 30,
                eveningDigest = true,
                eveningDigestHour = 21,
                eveningDigestMinute = 0,
            )
        val now = LocalDateTime.of(2026, 3, 2, 7, 0)

        val reminders = ReminderScheduler.compute(ctx, snap, st, now)

        val monMorning = reminders.firstOrNull { it.key == "digest2026-03-02" }
        assertNotNull(monMorning)
        assertTrue(monMorning!!.digest)
        assertNull(monMorning.digestDate)
        assertEquals(LocalDateTime.of(2026, 3, 2, 7, 30), monMorning.triggerAt)
        assertEquals("今天 1 节课 · 首节 08:30 线性代数 @ 教1-101", monMorning.text)

        val monEvening = reminders.firstOrNull { it.key == "evening_digest2026-03-02" }
        assertNotNull(monEvening)
        assertTrue(monEvening!!.digest)
        assertEquals(LocalDate.of(2026, 3, 3), monEvening.digestDate)
        assertEquals(LocalDateTime.of(2026, 3, 2, 21, 0), monEvening.triggerAt)
        assertEquals("明日预告", monEvening.title)
        assertEquals("明天 2 节课 · 首节 08:00 高等数学 @ 教3-201 · 2 项待办", monEvening.text)

        // Wednesday 2026-03-04 has zero classes and zero tasks -> Tuesday evening preview must be skipped
        val tueEvening = reminders.firstOrNull { it.key == "evening_digest2026-03-03" }
        assertNull(tueEvening)
    }

    @Test
    fun digestOmitsAtRoomWhenRoomIsBlankAndSupportsTasksOnly() {
        val noRoomCourse =
            Course(
                id = "c-noroom",
                semesterId = "sem-1",
                name = "形势与政策",
                room = "   ",
                dayOfWeek = 2, // Tue 2026-03-03
                startPeriod = 1,
                endPeriod = 2,
                startTime = LocalTime.of(8, 30),
                endTime = LocalTime.of(10, 5),
                weeks = setOf(1),
            )
        val wedTask =
            Task(
                id = "t-wed",
                title = "提交实验报告",
                due = LocalDateTime.of(2026, 3, 4, 18, 0),
                dueHasTime = true,
            )
        val snap =
            Snapshot(
                semesters = listOf(semester),
                courses = listOf(noRoomCourse),
                tasks = listOf(wedTask),
            )
        val st =
            Settings(
                remindCourse = false,
                remindExam = false,
                remindTask = false,
                remindEvent = false,
                dailyDigest = false,
                eveningDigest = true,
                eveningDigestHour = 21,
                eveningDigestMinute = 15,
            )
        val now = LocalDateTime.of(2026, 3, 2, 12, 0)

        val reminders = ReminderScheduler.compute(ctx, snap, st, now)

        val monEvening = reminders.firstOrNull { it.key == "evening_digest2026-03-02" }
        assertNotNull(monEvening)
        assertEquals(LocalDateTime.of(2026, 3, 2, 21, 15), monEvening!!.triggerAt)
        assertEquals("明天 1 节课 · 首节 08:30 形势与政策", monEvening.text)
        assertFalse(monEvening.text.contains("@"))

        val tueEvening = reminders.firstOrNull { it.key == "evening_digest2026-03-03" }
        assertNotNull(tueEvening)
        assertEquals("明天 1 项待办", tueEvening!!.text)
    }

    @Test
    fun disablingOneDigestKeepsOtherDigestAndCourseReminders() {
        val course =
            Course(
                id = "c-1",
                semesterId = "sem-1",
                name = "数据结构",
                room = "教4-102",
                dayOfWeek = 2, // Tue 2026-03-03
                startPeriod = 1,
                endPeriod = 2,
                startTime = LocalTime.of(8, 0),
                endTime = LocalTime.of(9, 40),
                weeks = setOf(1),
                remindMinutes = 15,
            )
        val snap = Snapshot(semesters = listOf(semester), courses = listOf(course))
        val now = LocalDateTime.of(2026, 3, 2, 6, 0)

        val eveningOnly =
            Settings(
                remindCourse = true,
                dailyDigest = false,
                eveningDigest = true,
            )
        val eveningReminders = ReminderScheduler.compute(ctx, snap, eveningOnly, now)
        assertTrue(eveningReminders.none { it.key.startsWith("digest") })
        assertTrue(eveningReminders.any { it.key == "evening_digest2026-03-02" })
        assertTrue(eveningReminders.any { it.courseId == "c-1" })

        val morningOnly =
            Settings(
                remindCourse = true,
                dailyDigest = true,
                eveningDigest = false,
            )
        val morningReminders = ReminderScheduler.compute(ctx, snap, morningOnly, now)
        assertTrue(morningReminders.none { it.key.startsWith("evening_digest") })
        assertTrue(morningReminders.any { it.key == "digest2026-03-03" })
        assertTrue(morningReminders.any { it.courseId == "c-1" })
    }

    @Test
    fun rescheduleSchedulesDigestsWithWindowedAlarmsAndKeepsExactCourseAlarms() =
        runBlocking {
            val course =
                Course(
                    id = "c-window-1",
                    semesterId = "sem-1",
                    name = "数据结构",
                    room = "教4-102",
                    dayOfWeek = 2, // Tue 2026-03-03
                    startPeriod = 1,
                    endPeriod = 2,
                    startTime = LocalTime.of(8, 0),
                    endTime = LocalTime.of(9, 40),
                    weeks = setOf(1),
                    remindMinutes = 15,
                )
            val snap = Snapshot(semesters = listOf(semester), courses = listOf(course))
            val st =
                Settings(
                    remindCourse = true,
                    remindExam = false,
                    remindTask = false,
                    remindEvent = false,
                    dailyDigest = true,
                    digestHour = 7,
                    digestMinute = 30,
                    eveningDigest = true,
                    eveningDigestHour = 21,
                    eveningDigestMinute = 0,
                )
            val now = LocalDateTime.of(2026, 3, 2, 6, 0)
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val shadowAm = shadowOf(am)
            ShadowAlarmManager.setCanScheduleExactAlarms(true)
            ReminderScheduler.clearPersistedSignature(ctx)

            val scheduler = ReminderScheduler(ctx)
            scheduler.reschedule(snap, st, now)

            val scheduled = shadowAm.scheduledAlarms
            assertTrue(scheduled.isNotEmpty())

            val delivered = scheduled.associateWith { shadowAm.fireBroadcast(it) }
            val digestAlarms = delivered.filterValues { it.getBooleanExtra(ReminderReceiver.EXTRA_DIGEST, false) }.keys
            val courseAlarms = delivered.filterValues { it.getStringExtra(ReminderReceiver.EXTRA_COURSE_ID) == "c-window-1" }.keys

            assertEquals(2, digestAlarms.size)
            for (alarm in digestAlarms) {
                assertEquals(AlarmManager.RTC_WAKEUP, alarm.getType())
                assertFalse(alarm.isAllowWhileIdle)
                assertEquals(ReminderScheduler.DIGEST_ALARM_WINDOW_MILLIS, alarm.windowLengthMs)
            }

            assertEquals(1, courseAlarms.size)
            val courseAlarm = courseAlarms.single()
            assertEquals(AlarmManager.RTC_WAKEUP, courseAlarm.getType())
            assertTrue(courseAlarm.isAllowWhileIdle)
            assertEquals(ShadowAlarmManager.WINDOW_EXACT, courseAlarm.windowLengthMs)

            // When exact alarms are not permitted, digests still use windowed Doze-respecting alarms
            // while non-digest reminders fall back to setAndAllowWhileIdle.
            ShadowAlarmManager.setCanScheduleExactAlarms(false)
            scheduler.reschedule(snap, st, now)

            val fallback = shadowAm.scheduledAlarms.associateWith { shadowAm.fireBroadcast(it) }
            val fallbackDigestAlarms = fallback.filterValues { it.getBooleanExtra(ReminderReceiver.EXTRA_DIGEST, false) }.keys
            val fallbackCourseAlarms = fallback.filterValues { it.getStringExtra(ReminderReceiver.EXTRA_COURSE_ID) == "c-window-1" }.keys

            assertEquals(2, fallbackDigestAlarms.size)
            for (alarm in fallbackDigestAlarms) {
                assertEquals(AlarmManager.RTC_WAKEUP, alarm.getType())
                assertFalse(alarm.isAllowWhileIdle)
                assertEquals(ReminderScheduler.DIGEST_ALARM_WINDOW_MILLIS, alarm.windowLengthMs)
            }

            assertEquals(1, fallbackCourseAlarms.size)
            assertTrue(fallbackCourseAlarms.single().isAllowWhileIdle)
            assertEquals(ShadowAlarmManager.WINDOW_HEURISTIC, fallbackCourseAlarms.single().windowLengthMs)
        }

    @Test
    fun rescheduleReRegistersAlarmsWhenSignatureVersionChangesFromV1ToV2() =
        runBlocking {
            val course =
                Course(
                    id = "c-sig-1",
                    semesterId = "sem-1",
                    name = "计算机网络",
                    room = "教2-105",
                    dayOfWeek = 2, // Tue 2026-03-03
                    startPeriod = 1,
                    endPeriod = 2,
                    startTime = LocalTime.of(8, 0),
                    endTime = LocalTime.of(9, 40),
                    weeks = setOf(1),
                    remindMinutes = 15,
                )
            val snap = Snapshot(semesters = listOf(semester), courses = listOf(course))
            val st =
                Settings(
                    remindCourse = true,
                    remindExam = false,
                    remindTask = false,
                    remindEvent = false,
                    dailyDigest = true,
                    digestHour = 7,
                    digestMinute = 30,
                    eveningDigest = false,
                )
            val now = LocalDateTime.of(2026, 3, 2, 6, 0)
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val shadowAm = shadowOf(am)
            ShadowAlarmManager.setCanScheduleExactAlarms(true)

            val reminders = ReminderScheduler.compute(ctx, snap, st, now)
            val zone = ZoneId.systemDefault()
            val v1Signature = computeLegacyV1Signature(reminders, canExact = true, zoneId = zone.id, bootCount = 7)

            val sp = ctx.getSharedPreferences(ReminderScheduler.SIG_PREFS_NAME, Context.MODE_PRIVATE)
            sp
                .edit()
                .putString(ReminderScheduler.KEY_SIGNATURE, v1Signature)
                .commit()

            // Fresh scheduler with persisted legacy v1 signature must NOT skip re-registration after upgrade to split v4
            ReminderScheduler(ctx, bootCountProvider = { 7 }).reschedule(snap, st, now)

            val persistedReminderSignature = sp.getString(ReminderScheduler.KEY_REMINDER_SIGNATURE, null)
            assertNotNull(persistedReminderSignature)
            assertNotEquals(v1Signature, persistedReminderSignature)
            assertNotNull(sp.getString(ReminderScheduler.KEY_MUTE_SIGNATURE, null))
            assertEquals(null, sp.getString(ReminderScheduler.KEY_SIGNATURE, null))
            assertTrue(shadowAm.scheduledAlarms.isNotEmpty())
            val digestAlarms =
                shadowAm.scheduledAlarms.filter {
                    shadowAm.fireBroadcast(it).getBooleanExtra(ReminderReceiver.EXTRA_DIGEST, false)
                }
            assertEquals(1, digestAlarms.size)
            assertFalse(digestAlarms.single().isAllowWhileIdle)
            assertEquals(ReminderScheduler.DIGEST_ALARM_WINDOW_MILLIS, digestAlarms.single().windowLengthMs)

            // Subsequent fresh scheduler seeing the matching v2 signature skips re-registration
            assertTrue(shadowAm.scheduledAlarms.isEmpty())
            ReminderScheduler(ctx, bootCountProvider = { 7 }).reschedule(snap, st, now)
            assertTrue(shadowAm.scheduledAlarms.isEmpty())
        }

    @Test
    fun examOnlyDaySchedulesMorningAndEveningDigestsWithTimeTitleAndLocation() {
        val examEvent =
            Event(
                id = "ev-exam-1",
                title = "高等数学期末考试",
                start = LocalDateTime.of(2026, 3, 3, 9, 0),
                end = LocalDateTime.of(2026, 3, 3, 11, 0),
                location = "教3-201",
                kind = EventKind.EXAM,
            )
        val snap = Snapshot(semesters = listOf(semester), events = listOf(examEvent))
        val st =
            Settings(
                remindCourse = false,
                remindExam = false,
                remindTask = false,
                remindEvent = false,
                dailyDigest = true,
                digestHour = 7,
                digestMinute = 30,
                eveningDigest = true,
                eveningDigestHour = 21,
                eveningDigestMinute = 0,
            )
        val now = LocalDateTime.of(2026, 3, 2, 6, 0)

        val reminders = ReminderScheduler.compute(ctx, snap, st, now)

        val monEvening = reminders.firstOrNull { it.key == "evening_digest2026-03-02" }
        assertNotNull(monEvening)
        assertEquals(LocalDate.of(2026, 3, 3), monEvening!!.digestDate)
        assertEquals("明天 1 场考试 · 首场 09:00 高等数学期末考试 @ 教3-201", monEvening.text)

        val tueMorning = reminders.firstOrNull { it.key == "digest2026-03-03" }
        assertNotNull(tueMorning)
        assertEquals("今天 1 场考试 · 首场 09:00 高等数学期末考试 @ 教3-201", tueMorning!!.text)
    }

    @Test
    fun manualAndAllDayEventsScheduleDigestsWithExpectedLeadDetails() {
        val timedEvent =
            Event(
                id = "ev-manual-1",
                title = "社团招新宣讲",
                start = LocalDateTime.of(2026, 3, 3, 14, 30),
                end = LocalDateTime.of(2026, 3, 3, 16, 0),
                location = "学生活动中心",
                kind = EventKind.NORMAL,
            )
        val allDayEvent =
            Event(
                id = "ev-allday-1",
                title = "校园开放日",
                start = LocalDateTime.of(2026, 3, 4, 0, 0),
                end = LocalDateTime.of(2026, 3, 4, 23, 59),
                allDay = true,
                location = "   ",
                kind = EventKind.NORMAL,
            )
        val snap = Snapshot(semesters = listOf(semester), events = listOf(timedEvent, allDayEvent))
        val st =
            Settings(
                remindCourse = false,
                remindExam = false,
                remindTask = false,
                remindEvent = false,
                dailyDigest = true,
                digestHour = 7,
                digestMinute = 30,
                eveningDigest = true,
                eveningDigestHour = 21,
                eveningDigestMinute = 0,
            )
        val now = LocalDateTime.of(2026, 3, 2, 6, 0)

        val reminders = ReminderScheduler.compute(ctx, snap, st, now)

        val monEvening = reminders.firstOrNull { it.key == "evening_digest2026-03-02" }
        assertNotNull(monEvening)
        assertEquals("明天 1 项日程 · 首项 14:30 社团招新宣讲 @ 学生活动中心", monEvening!!.text)

        val tueMorning = reminders.firstOrNull { it.key == "digest2026-03-03" }
        assertNotNull(tueMorning)
        assertEquals("今天 1 项日程 · 首项 14:30 社团招新宣讲 @ 学生活动中心", tueMorning!!.text)

        val tueEvening = reminders.firstOrNull { it.key == "evening_digest2026-03-03" }
        assertNotNull(tueEvening)
        assertEquals("明天 1 项日程 · 首项 全天 校园开放日", tueEvening!!.text)
        assertFalse(tueEvening.text.contains("@"))

        val wedMorning = reminders.firstOrNull { it.key == "digest2026-03-04" }
        assertNotNull(wedMorning)
        assertEquals("今天 1 项日程 · 首项 全天 校园开放日", wedMorning!!.text)
    }

    @Test
    fun subscribedEventSchedulesDigestsInComputeAndReschedule() =
        runBlocking {
            val subscribed =
                listOf(
                    SubscribedEvent(
                        subscriptionId = "sub-1",
                        subscriptionTitle = "学院通知",
                        event =
                            Event(
                                id = "sub-ev-1",
                                title = "学术报告会",
                                start = LocalDateTime.of(2026, 3, 3, 15, 0),
                                end = LocalDateTime.of(2026, 3, 3, 17, 0),
                                location = "图书馆报告厅",
                                kind = EventKind.NORMAL,
                            ),
                    ),
                )
            val snap = Snapshot(semesters = listOf(semester))
            val st =
                Settings(
                    remindCourse = false,
                    remindExam = false,
                    remindTask = false,
                    remindEvent = false,
                    dailyDigest = true,
                    digestHour = 7,
                    digestMinute = 30,
                    eveningDigest = true,
                    eveningDigestHour = 21,
                    eveningDigestMinute = 0,
                )
            val now = LocalDateTime.of(2026, 3, 2, 6, 0)

            val withoutSub = ReminderScheduler.compute(ctx, snap, st, now)
            assertTrue(withoutSub.isEmpty())

            val withSub = ReminderScheduler.compute(ctx, snap, st, now, subscribedEvents = subscribed)
            val monEvening = withSub.firstOrNull { it.key == "evening_digest2026-03-02" }
            val tueMorning = withSub.firstOrNull { it.key == "digest2026-03-03" }
            assertNotNull(monEvening)
            assertNotNull(tueMorning)
            assertEquals("明天 1 项日程 · 首项 15:00 学术报告会 @ 图书馆报告厅", monEvening!!.text)
            assertEquals("今天 1 项日程 · 首项 15:00 学术报告会 @ 图书馆报告厅", tueMorning!!.text)

            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val shadowAm = shadowOf(am)
            ReminderScheduler.clearPersistedSignature(ctx)
            val scheduler = ReminderScheduler(ctx)
            scheduler.reschedule(snap, st, now, subscribedEvents = emptyList())
            assertTrue(shadowAm.scheduledAlarms.isEmpty())

            scheduler.reschedule(snap, st, now, subscribedEvents = subscribed)
            val digestAlarms =
                shadowAm.scheduledAlarms.filter {
                    shadowAm.fireBroadcast(it).getBooleanExtra(ReminderReceiver.EXTRA_DIGEST, false)
                }
            assertEquals(2, digestAlarms.size)
        }

    @Test
    fun mixedDayDeduplicatesExamsAndTasksAndPrioritizesEarliestExam() {
        val regularCourse =
            Course(
                id = "c-reg",
                semesterId = "sem-1",
                name = "大学英语",
                room = "教1-202",
                dayOfWeek = 2, // Tue 2026-03-03
                startPeriod = 1,
                endPeriod = 2,
                startTime = LocalTime.of(8, 0),
                endTime = LocalTime.of(9, 40),
                weeks = setOf(1),
            )
        val examCourse =
            Course(
                id = "c-exam",
                semesterId = "sem-1",
                name = "线性代数期中",
                room = "教2-301",
                dayOfWeek = 2, // Tue 2026-03-03
                startPeriod = 5,
                endPeriod = 6,
                startTime = LocalTime.of(14, 0),
                endTime = LocalTime.of(16, 0),
                weeks = setOf(1),
                kind = EventKind.EXAM,
            )
        val manualEvent =
            Event(
                id = "ev-1",
                title = "班会",
                start = LocalDateTime.of(2026, 3, 3, 19, 0),
                end = LocalDateTime.of(2026, 3, 3, 20, 0),
                location = "教4-101",
                kind = EventKind.NORMAL,
            )
        val examTask =
            Task(
                id = "jxfw-exam/1",
                title = "大学物理测验",
                due = LocalDateTime.of(2026, 3, 3, 10, 30),
                dueHasTime = true,
                blockStart = LocalDateTime.of(2026, 3, 3, 10, 0),
                blockMinutes = 90,
                extra = mapOf("kind" to EventKind.EXAM.name, "location" to "教5-105"),
            )
        val openRegularTask =
            Task(
                id = "t-open",
                title = "提交实验报告",
                due = LocalDateTime.of(2026, 3, 3, 22, 0),
                dueHasTime = true,
                blockStart = LocalDateTime.of(2026, 3, 3, 20, 30),
                blockMinutes = 45,
            )
        val droppedTask =
            Task(
                id = "t-dropped",
                title = "已放弃待办",
                due = LocalDateTime.of(2026, 3, 3, 23, 0),
                dueHasTime = true,
                done = false,
                dropped = true,
            )
        val doneExamTask =
            Task(
                id = "t-done-exam",
                title = "已完成考试",
                due = LocalDateTime.of(2026, 3, 3, 8, 30),
                dueHasTime = true,
                done = true,
                extra = mapOf("kind" to EventKind.EXAM.name),
            )

        val snap =
            Snapshot(
                semesters = listOf(semester),
                courses = listOf(regularCourse, examCourse),
                events = listOf(manualEvent),
                tasks = listOf(examTask, openRegularTask, droppedTask, doneExamTask),
            )
        val st =
            Settings(
                remindCourse = false,
                remindExam = false,
                remindTask = false,
                remindEvent = false,
                dailyDigest = true,
                eveningDigest = true,
            )
        val now = LocalDateTime.of(2026, 3, 2, 6, 0)

        val reminders = ReminderScheduler.compute(ctx, snap, st, now)
        val monEvening = reminders.firstOrNull { it.key == "evening_digest2026-03-02" }
        assertNotNull(monEvening)
        // 2 exams (examCourse + deduplicated examTask), 1 regular course, 1 event, 1 open regular task
        // Lead must be earliest exam (10:00 大学物理测验 @ 教5-105), even though regularCourse starts at 08:00
        assertEquals(
            "明天 2 场考试 · 1 节课 · 1 项日程 · 首场 10:00 大学物理测验 @ 教5-105 · 1 项待办",
            monEvening!!.text,
        )
    }

    @Test
    fun formatDigestSummaryReturnsNullOnEmptyOrOnlyClosedTasks() {
        val doneTask =
            Task(
                id = "t-done",
                title = "已完成",
                due = LocalDateTime.of(2026, 3, 3, 18, 0),
                dueHasTime = true,
                done = true,
            )
        val droppedTask =
            Task(
                id = "t-drop",
                title = "已放弃",
                due = LocalDateTime.of(2026, 3, 3, 19, 0),
                dueHasTime = true,
                done = false,
                dropped = true,
            )
        assertNull(ReminderScheduler.formatDigestSummary(ctx, emptyList(), isEvening = false))
        assertNull(
            ReminderScheduler.formatDigestSummary(
                ctx,
                listOf(
                    TaskItem(doneTask, doneTask.due!!, hasTime = true),
                    TaskItem(droppedTask, droppedTask.due!!, hasTime = true),
                    BlockItem(droppedTask, droppedTask.due!!, droppedTask.due!!.plusMinutes(30)),
                ),
                isEvening = true,
            ),
        )
    }

    @Test
    fun computeEmitsExpectedRemindersForTaskAndBlockItems() {
        val date = LocalDate.of(2026, 3, 3)
        val now = LocalDateTime.of(2026, 3, 3, 5, 0)
        val timedDue = LocalDateTime.of(2026, 3, 3, 18, 0)
        val allDayDue = LocalDateTime.of(2026, 3, 3, 23, 59)
        val examBlockStart = LocalDateTime.of(2026, 3, 3, 14, 0)
        val regularBlockStart = LocalDateTime.of(2026, 3, 3, 16, 0)

        val timedTask =
            Task(
                id = "t-timed",
                title = "提交作业",
                due = timedDue,
                dueHasTime = true,
                remindMinutes = 15,
                remindPersistent = true,
            )
        val allDayExamTask =
            Task(
                id = "t-allday-exam",
                title = "数据结构考试",
                due = allDayDue,
                dueHasTime = false,
                remindMinutesList = listOf(30, 180),
                extra = mapOf("kind" to EventKind.EXAM.name, "location" to "教1-202"),
            )
        val examBlockTask =
            Task(
                id = "b-exam",
                title = "操作系统测验",
                blockStart = examBlockStart,
                blockMinutes = 90,
                remindMinutesList = listOf(30, 180),
                extra = mapOf("kind" to EventKind.EXAM.name, "location" to "教2-303"),
            )
        val regularBlockTask =
            Task(
                id = "b-regular",
                title = "复习计网",
                blockStart = regularBlockStart,
                blockMinutes = 60,
                remindMinutes = 15,
                remindPersistent = true,
            )
        val projectedTask =
            Task(
                id = "t-proj",
                title = "重复预测待办",
                due = LocalDateTime.of(2026, 3, 3, 19, 0),
                dueHasTime = true,
                remindMinutes = 10,
            )
        val doneTask =
            Task(
                id = "t-done",
                title = "已完成待办",
                due = LocalDateTime.of(2026, 3, 3, 20, 0),
                dueHasTime = true,
                done = true,
                remindMinutes = 10,
            )
        val droppedTask =
            Task(
                id = "t-dropped",
                title = "已放弃待办",
                due = LocalDateTime.of(2026, 3, 3, 21, 0),
                dueHasTime = true,
                dropped = true,
                remindMinutes = 10,
            )

        val days =
            mapOf(
                date to
                    listOf(
                        TaskItem(timedTask, timedDue, hasTime = true),
                        TaskItem(allDayExamTask, allDayDue, hasTime = false),
                        BlockItem(examBlockTask, examBlockStart, examBlockStart.plusMinutes(90)),
                        BlockItem(regularBlockTask, regularBlockStart, regularBlockStart.plusMinutes(60)),
                        TaskItem(projectedTask, projectedTask.due!!, hasTime = true, projected = true),
                        BlockItem(projectedTask, LocalDateTime.of(2026, 3, 3, 19, 30), LocalDateTime.of(2026, 3, 3, 20, 0), projected = true),
                        TaskItem(doneTask, doneTask.due!!, hasTime = true),
                        BlockItem(droppedTask, droppedTask.due!!, droppedTask.due!!.plusMinutes(30)),
                    ),
            )
        val st =
            Settings(
                remindCourse = false,
                remindEvent = false,
                remindTask = true,
                remindExam = true,
                examRemindPersistent = true,
                dailyDigest = false,
                eveningDigest = false,
            )

        val reminders = ReminderScheduler.compute(ctx, days, Snapshot(), st, now)
        val byKey = reminders.associateBy { it.key }
        assertEquals(
            setOf(
                "tt-timed$timedDue:15",
                "tt-allday-exam$allDayDue:30",
                "tt-allday-exam$allDayDue:180",
                "bb-exam$examBlockStart:30",
                "bb-exam$examBlockStart:180",
                "bb-regular$regularBlockStart:15",
            ),
            byKey.keys,
        )

        val timedReminder = byKey.getValue("tt-timed$timedDue:15")
        assertEquals(timedDue.minusMinutes(15), timedReminder.triggerAt)
        assertEquals(timedDue, timedReminder.targetAt)
        assertTrue(timedReminder.persistent)
        assertFalse(timedReminder.important)

        val allDayBase = date.atTime(LocalTime.of(9, 0))
        val allDayShort = byKey.getValue("tt-allday-exam$allDayDue:30")
        assertEquals(allDayBase.minusMinutes(30), allDayShort.triggerAt)
        assertEquals(allDayBase, allDayShort.targetAt)
        assertTrue(allDayShort.persistent)
        assertTrue(allDayShort.important)
        assertEquals("教1-202", allDayShort.text)

        val allDayLong = byKey.getValue("tt-allday-exam$allDayDue:180")
        assertEquals(allDayBase.minusMinutes(180), allDayLong.triggerAt)
        assertEquals(allDayBase, allDayLong.targetAt)
        assertFalse(allDayLong.persistent)
        assertTrue(allDayLong.important)
        assertEquals("教1-202", allDayLong.text)

        val examBlockShort = byKey.getValue("bb-exam$examBlockStart:30")
        assertEquals(examBlockStart.minusMinutes(30), examBlockShort.triggerAt)
        assertEquals(examBlockStart, examBlockShort.targetAt)
        assertTrue(examBlockShort.persistent)
        assertTrue(examBlockShort.important)
        assertEquals("14:00 · 教2-303", examBlockShort.text)

        val examBlockLong = byKey.getValue("bb-exam$examBlockStart:180")
        assertEquals(examBlockStart.minusMinutes(180), examBlockLong.triggerAt)
        assertEquals(examBlockStart, examBlockLong.targetAt)
        assertFalse(examBlockLong.persistent)
        assertTrue(examBlockLong.important)
        assertEquals("14:00 · 教2-303", examBlockLong.text)

        val regularBlock = byKey.getValue("bb-regular$regularBlockStart:15")
        assertEquals(regularBlockStart.minusMinutes(15), regularBlock.triggerAt)
        assertEquals(regularBlockStart, regularBlock.targetAt)
        assertTrue(regularBlock.persistent)
        assertFalse(regularBlock.important)
    }

    private fun computeLegacyV1Signature(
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

        feed("v1")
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
