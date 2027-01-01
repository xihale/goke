package app.goke.notify

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.media.AudioManager
import android.media.session.MediaSession
import android.net.Uri
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.os.UserHandle
import android.provider.Telephony
import android.service.notification.StatusBarNotification
import android.service.quicksettings.TileService
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.test.core.app.ApplicationProvider
import app.goke.DeepLinks
import app.goke.GokeApp
import app.goke.MainActivity
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.agenda.Agenda
import app.goke.core.change.Edits
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.ExceptionType
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.show.ShowParser
import app.goke.data.Settings
import app.goke.links.AddTaskTileService
import app.goke.widget.TodoWidgetProvider
import app.goke.widget.WidgetOverlayActivity
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.shadows.ShadowNotificationManager
import org.robolectric.shadows.ShadowPowerManager
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter.from
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class NotifyFixesTest {
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    // The SDK 35 framework constructor accepts an override group key instead of the obsolete score.
    private fun buildSbn(
        pkg: String,
        notification: Notification,
        id: Int,
    ): StatusBarNotification =
        ReflectionHelpers.callConstructor(
            StatusBarNotification::class.java,
            from(String::class.java, pkg),
            from(String::class.java, pkg),
            from(Int::class.javaPrimitiveType, id),
            from(String::class.java, null),
            from(Int::class.javaPrimitiveType, 1000),
            from(Int::class.javaPrimitiveType, 1000),
            from(Notification::class.java, notification),
            from(UserHandle::class.java, Process.myUserHandle()),
            from(String::class.java, null),
            from(Long::class.javaPrimitiveType, System.currentTimeMillis()),
        )

    @Before
    fun setUp() {
        ParcelCapture.cancelPendingCatchUpForTest()
        ParcelCapture.resetResumeScanStateForTest()
        runBlocking {
            app.repo.load()
            app.repo.ensureDefaultSemester()
        }
        app
            .getSharedPreferences("mute", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        app
            .getSharedPreferences("snooze", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        CountingNotificationManagerShadow.reset()
        CountingPendingIntentShadow.reset()
    }

    @After
    fun tearDown() {
        ParcelCapture.cancelPendingCatchUpForTest()
        ParcelCapture.resetResumeScanStateForTest()
        app.uiActive.value = false
        // A cancelled inbox scan must resume on Main to release its mutex before Robolectric resets the looper.
        val jobs =
            app.scope.coroutineContext.job.children
                .toList()
        jobs.forEach { it.cancel() }
        awaitMainCondition { jobs.all { it.isCompleted } }
        assertTrue("Application jobs must finish cancellation before teardown", jobs.all { it.isCompleted })
    }

    @Test
    fun cancelMutesActuallyCancelsScheduledMuteAndUnmuteAlarms() {
        val now =
            LocalDateTime
                .now()
                .withHour(8)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
        val sem = app.repo.snapshot.value.currentSemester!!
        val course =
            Course(
                id = "c-mute-1",
                semesterId = sem.id,
                name = "编译原理",
                dayOfWeek = now.dayOfWeek.value,
                startPeriod = 3,
                endPeriod = 4,
                weeks = (1..20).toSet(),
            )
        val monday = now.toLocalDate().with(DayOfWeek.MONDAY)
        val sem2 = sem.copy(week1Monday = monday)
        runBlocking {
            app.repo.commit(Edits.saveAll(app.repo.snapshot.value, listOf(sem2, course), "seed", 1L))
        }
        val scheduler = ReminderScheduler(app)
        val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        runBlocking {
            scheduler.reschedule(app.repo.snapshot.value, app.settings.value.copy(autoMute = true), now)
        }
        val piMuteBefore =
            PendingIntent.getBroadcast(
                app,
                ReminderScheduler.MUTE_BASE,
                Intent(app, MuteReceiver::class.java).setAction(MuteReceiver.ACTION_MUTE),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
            )
        val piUnmuteBefore =
            PendingIntent.getBroadcast(
                app,
                ReminderScheduler.MUTE_BASE + 1,
                Intent(app, MuteReceiver::class.java).setAction(MuteReceiver.ACTION_UNMUTE),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
            )
        assertNotNull(piMuteBefore)
        assertNotNull(piUnmuteBefore)
        assertTrue(shadowOf(am).scheduledAlarms.isNotEmpty())

        // 关闭 autoMute 后再次排期：必须真正取消之前的 MUTE 与 UNMUTE PendingIntent
        runBlocking {
            scheduler.reschedule(app.repo.snapshot.value, app.settings.value.copy(autoMute = false), now)
        }
        val piMuteAfter =
            PendingIntent.getBroadcast(
                app,
                ReminderScheduler.MUTE_BASE,
                Intent(app, MuteReceiver::class.java).setAction(MuteReceiver.ACTION_MUTE),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
            )
        val piUnmuteAfter =
            PendingIntent.getBroadcast(
                app,
                ReminderScheduler.MUTE_BASE + 1,
                Intent(app, MuteReceiver::class.java).setAction(MuteReceiver.ACTION_UNMUTE),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
            )
        assertNull(piMuteAfter)
        assertNull(piUnmuteAfter)
    }

    @Test
    fun muteReceiverUsesAutomaticZenRuleOnApi29PlusAndUnmutesUnconditionally() {
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        shadowOf(nm).setNotificationPolicyAccessGranted(true)

        val receiver = MuteReceiver()
        receiver.onReceive(app, Intent(MuteReceiver.ACTION_MUTE))

        val ruleId = app.getSharedPreferences("mute", Context.MODE_PRIVATE).getString("zen_rule_id", null)
        assertNotNull(ruleId)
        assertEquals(1, nm.automaticZenRules.size)
        val rule = nm.getAutomaticZenRule(ruleId!!)
        assertNotNull(rule)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_NONE, rule!!.interruptionFilter)

        // 即使当前处于 PRIORITY 或用户手动取消了全局勿扰，下课广播也必须无条件执行而不卡死
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        receiver.onReceive(app, Intent(MuteReceiver.ACTION_UNMUTE))
        // 若不崩溃且能继续响应下一节课 MUTE 即通过（ShadowNotificationManager 对规则状态追踪有限）
        receiver.onReceive(app, Intent(MuteReceiver.ACTION_MUTE))
        assertEquals(ruleId, app.getSharedPreferences("mute", Context.MODE_PRIVATE).getString("zen_rule_id", null))
    }

    @Test
    fun parcelCaptureDeduplicatesAndDetectsRedactedNotification() {
        app.settings.update { it.copy(parcelEnabled = true) }

        assertTrue(ParcelCapture.isRedactedText("敏感通知内容已隐藏"))
        assertTrue(ParcelCapture.isRedactedText("Sensitive notification content hidden"))
        assertFalse(ParcelCapture.isRedactedText("【菜鸟驿站】取件码4-2-1086，请到东门菜鸟驿站领取"))

        val sample = "【菜鸟驿站】您的快递已到东门菜鸟驿站，凭取件码 4-2-1086 领取。"
        val added1 = runBlocking { ParcelCapture.ingest(app, sample) }
        val added2 = runBlocking { ParcelCapture.ingest(app, sample) }
        assertTrue(added1)
        assertFalse(added2)

        val parcelTasks =
            app.repo.snapshot.value.tasks
                .filter { it.source == Source.PARCEL && it.extra["code"] == "4-2-1086" }
        assertEquals(1, parcelTasks.size)
    }

    @Test
    fun courseNotificationOmitsKaikeAndFollowsShowTeacherDefault() {
        assertTrue(Settings().showTeacher)

        val now =
            LocalDateTime
                .now()
                .withHour(8)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
        val sem = app.repo.snapshot.value.currentSemester!!
        val monday = now.toLocalDate().with(DayOfWeek.MONDAY)
        val sem2 = sem.copy(week1Monday = monday)
        val course =
            Course(
                id = "c-notif-1",
                semesterId = sem.id,
                name = "操作系统",
                teacher = "张老师",
                room = "实4-407A",
                dayOfWeek = now.dayOfWeek.value,
                startPeriod = 5,
                endPeriod = 6,
                weeks = (1..20).toSet(),
                note = "第1周：第八章 假设检验\n带计算器",
            )
        runBlocking {
            app.repo.commit(Edits.saveAll(app.repo.snapshot.value, listOf(sem2, course), "seed", 1L))
        }

        val snap = app.repo.snapshot.value
        val withTeacher = ReminderScheduler.compute(app, snap, app.settings.value.copy(remindCourse = true, showTeacher = true), now)
        val r1 = withTeacher.first { it.title == "操作系统" }
        assertFalse(r1.text.contains("开课"))
        assertFalse(r1.text.contains("假设检验"))
        assertFalse(r1.text.contains("计算器"))
        assertTrue(r1.text.endsWith("· 实4-407A · 张老师"))

        val withoutTeacher = ReminderScheduler.compute(app, snap, app.settings.value.copy(remindCourse = true, showTeacher = false), now)
        val r2 = withoutTeacher.first { it.title == "操作系统" }
        assertFalse(r2.text.contains("开课"))
        assertFalse(r2.text.contains("张老师"))
        assertFalse(r2.text.contains("假设检验"))
        assertFalse(r2.text.contains("计算器"))
        assertTrue(r2.text.endsWith("· 实4-407A"))
    }

    @Test
    fun courseReminderTapOpensWidgetOverlayCoursePreview() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val now =
            LocalDateTime
                .now()
                .withHour(8)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
        val sem = app.repo.snapshot.value.currentSemester!!
        val monday = now.toLocalDate().with(DayOfWeek.MONDAY)
        val sem2 = sem.copy(week1Monday = monday)
        val course =
            Course(
                id = "c-overlay-1",
                semesterId = sem.id,
                name = "概率论与数理统计",
                teacher = "涂钰青",
                room = "教3-204",
                dayOfWeek = now.dayOfWeek.value,
                startPeriod = 5,
                endPeriod = 6,
                weeks = (1..20).toSet(),
                note = "第1周：第八章 假设检验",
            )
        runBlocking {
            app.repo.commit(Edits.saveAll(app.repo.snapshot.value, listOf(sem2, course), "seed", 1L))
        }

        val reminders =
            ReminderScheduler.compute(
                app,
                app.repo.snapshot.value,
                app.settings.value.copy(remindCourse = true),
                now,
            )
        val reminder = reminders.first { it.courseId == course.id }
        assertFalse(reminder.text.contains("假设检验"))
        assertEquals(now.toLocalDate(), reminder.courseDate)
        assertEquals(5, reminder.courseStartPeriod)
        assertEquals(6, reminder.courseEndPeriod)

        val notif =
            Notifications.buildReminderNotification(
                ctx = app,
                id = 5151,
                channel = Notifications.CHANNEL_REMINDER,
                title = reminder.title,
                text = reminder.text,
                courseId = reminder.courseId,
                courseDate = reminder.courseDate?.toString(),
                courseStartPeriod = reminder.courseStartPeriod,
                courseEndPeriod = reminder.courseEndPeriod,
            )

        val openIntent = shadowOf(notif.contentIntent).savedIntent
        assertEquals(WidgetOverlayActivity::class.java.name, openIntent.component?.className)
        assertEquals(WidgetOverlayActivity.MODE_COURSE, openIntent.getStringExtra(WidgetOverlayActivity.EXTRA_MODE))
        assertEquals(course.id, openIntent.getStringExtra(WidgetOverlayActivity.EXTRA_COURSE_ID))
        assertEquals(now.toLocalDate().toString(), openIntent.getStringExtra(WidgetOverlayActivity.EXTRA_DATE))
        assertEquals(5, openIntent.getIntExtra(WidgetOverlayActivity.EXTRA_START_PERIOD, -1))
        assertEquals(6, openIntent.getIntExtra(WidgetOverlayActivity.EXTRA_END_PERIOD, -1))
        assertEquals(5151, openIntent.getIntExtra(ReminderAlertService.EXTRA_STOP_ALERT_ID, 0))
    }

    @Test
    fun examCourseGeneratesImportantPersistentRemindersEvenWhenNormalCourseRemindOff() {
        val now =
            LocalDateTime
                .now()
                .withHour(8)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
        val sem = app.repo.snapshot.value.currentSemester!!
        val monday = now.toLocalDate().with(DayOfWeek.MONDAY)
        val sem2 = sem.copy(week1Monday = monday)
        val examCourse =
            Course(
                id = "c-exam-1",
                semesterId = sem.id,
                name = "大学物理实验",
                teacher = "牟中飞",
                room = "实4-403",
                dayOfWeek = now.dayOfWeek.value,
                startPeriod = 5,
                endPeriod = 7,
                weeks = setOf(1),
                note = "第1周：实验十一、期末实验考核",
                kind = EventKind.EXAM,
                remindPersistent = true,
            )
        val examTask =
            Task(
                id = "jxfw-exam/202601/E99",
                title = "考试：高等数学",
                note = "闭卷 · 教1-201 · 座位号 12",
                tags = listOf("考试"),
                priority = 3,
                startDate = now.toLocalDate().plusDays(1),
                due = now.toLocalDate().plusDays(1).atTime(11, 0),
                dueHasTime = true,
                blockStart = now.toLocalDate().plusDays(1).atTime(9, 0),
                blockMinutes = 120,
                remindPersistent = true,
                source = Source.IMPORT,
                extra = mapOf("kind" to EventKind.EXAM.name, "checkable" to "false", "location" to "教1-201"),
            )
        runBlocking {
            app.repo.commit(Edits.saveAll(app.repo.snapshot.value, listOf(sem2, examCourse, examTask), "seed", 1L))
        }

        val snap = app.repo.snapshot.value
        val st = app.settings.value.copy(remindCourse = false, remindExam = true, examRemindMinutesList = listOf(30, 1440), examRemindPersistent = true)
        val reminders = ReminderScheduler.compute(app, snap, st, now)

        val courseReminders = reminders.filter { it.courseId == examCourse.id }
        assertTrue(courseReminders.isNotEmpty())
        assertTrue(courseReminders.all { it.important })
        assertTrue(courseReminders.all { it.title.contains("考试") })
        assertTrue(courseReminders.any { it.text.contains("实验十一、期末实验考核") })
        assertTrue(courseReminders.any { it.persistent })

        val taskReminders = reminders.filter { it.taskId == examTask.id }
        assertTrue(taskReminders.isNotEmpty())
        assertTrue(taskReminders.all { it.important })
        assertTrue(taskReminders.any { it.text.contains("教1-201") })

        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val receiver = ReminderReceiver()
        val first = courseReminders.first { it.persistent }
        receiver.onReceive(
            app,
            Intent(app, ReminderReceiver::class.java)
                .putExtra(ReminderReceiver.EXTRA_TITLE, first.title)
                .putExtra(ReminderReceiver.EXTRA_TEXT, first.text)
                .putExtra(ReminderReceiver.EXTRA_ID, 777)
                .putExtra(ReminderReceiver.EXTRA_COURSE_ID, first.courseId)
                .putExtra(ReminderReceiver.EXTRA_COURSE_DATE, first.courseDate?.toString())
                .putExtra(ReminderReceiver.EXTRA_COURSE_START_PERIOD, first.courseStartPeriod)
                .putExtra(ReminderReceiver.EXTRA_COURSE_END_PERIOD, first.courseEndPeriod)
                .putExtra(ReminderReceiver.EXTRA_PERSISTENT, first.persistent)
                .putExtra(ReminderReceiver.EXTRA_IMPORTANT, first.important),
        )
        val serviceIntent = shadowOf(app).nextStartedService
        assertNotNull(serviceIntent)
        assertEquals(ReminderAlertService::class.java.name, serviceIntent.component?.className)
        assertEquals(ReminderAlertService.ACTION_START, serviceIntent.action)
        val serviceController = Robolectric.buildService(ReminderAlertService::class.java, serviceIntent).create().startCommand(0, 0)
        assertEquals(777, ReminderAlertService.activeNotifId)

        val posted = shadowOf(nm).getNotification(777)
        assertNotNull(posted)
        assertEquals(Notifications.CHANNEL_EXAM, posted!!.channelId)
        assertEquals(NotificationCompat.CATEGORY_ALARM, posted.category)
        assertTrue((posted.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertTrue((posted.flags and Notification.FLAG_AUTO_CANCEL) == 0)
        assertTrue(posted.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false))
        assertNotNull(posted.deleteIntent)
        assertEquals(app.getString(R.string.notif_action_stop), posted.actions[0].title)
        assertTrue(posted.actions.any { it.title == app.getString(R.string.notif_action_stop) })
        val postedOpenIntent = shadowOf(posted.contentIntent).savedIntent
        assertEquals(WidgetOverlayActivity::class.java.name, postedOpenIntent.component?.className)
        assertEquals(examCourse.id, postedOpenIntent.getStringExtra(WidgetOverlayActivity.EXTRA_COURSE_ID))
        assertEquals(first.courseDate?.toString(), postedOpenIntent.getStringExtra(WidgetOverlayActivity.EXTRA_DATE))
        assertEquals(first.courseStartPeriod, postedOpenIntent.getIntExtra(WidgetOverlayActivity.EXTRA_START_PERIOD, -1))
        assertEquals(first.courseEndPeriod, postedOpenIntent.getIntExtra(WidgetOverlayActivity.EXTRA_END_PERIOD, -1))
        assertEquals(777, postedOpenIntent.getIntExtra(ReminderAlertService.EXTRA_STOP_ALERT_ID, 0))

        TaskActionReceiver().onReceive(
            app,
            Intent(app, TaskActionReceiver::class.java)
                .setAction(TaskActionReceiver.ACTION_DISMISS)
                .putExtra(TaskActionReceiver.EXTRA_NOTIFICATION_ID, 777),
        )
        assertEquals(0, ReminderAlertService.activeNotifId)
        assertNull(shadowOf(nm).getNotification(777))
        serviceController.destroy()
    }

    @Test
    fun ordinaryReminderUsesAudibleChannelAndPersistentStopClearsTaskAlert() {
        Notifications.resetAlertCooldownForTest()
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Notifications.ensureChannels(app)

        val reminderChannel = nm.getNotificationChannel(Notifications.CHANNEL_REMINDER)
        assertNotNull(reminderChannel)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, reminderChannel!!.importance)
        assertEquals(Notifications.normalChimeUri(app), reminderChannel.sound)
        assertTrue(reminderChannel.shouldVibrate())

        val digestChannel = nm.getNotificationChannel(Notifications.CHANNEL_DIGEST)
        assertNotNull(digestChannel)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, digestChannel!!.importance)
        assertEquals(Notifications.digestChimeUri(app), digestChannel.sound)

        val examChannel = nm.getNotificationChannel(Notifications.CHANNEL_EXAM)
        assertNotNull(examChannel)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, examChannel!!.importance)
        assertEquals(Notifications.urgentChimeUri(app), examChannel.sound)
        assertTrue(examChannel.shouldVibrate())
        assertFalse(examChannel.canBypassDnd())

        runBlocking {
            app.repo.commit(
                Edits.saveAll(
                    app.repo.snapshot.value,
                    listOf(
                        Task(id = "t-ordinary-1", title = "普通待办提醒"),
                        Task(id = "t-ordinary-2", title = "普通待办提醒 2"),
                    ),
                    "seed ordinary tasks",
                    1L,
                ),
            )
        }
        ReminderReceiver().onReceive(
            app,
            Intent(app, ReminderReceiver::class.java)
                .putExtra(ReminderReceiver.EXTRA_TITLE, "普通待办提醒")
                .putExtra(ReminderReceiver.EXTRA_TEXT, "待办到时间了")
                .putExtra(ReminderReceiver.EXTRA_ID, 888)
                .putExtra(ReminderReceiver.EXTRA_TASK_ID, "t-ordinary-1")
                .putExtra(ReminderReceiver.EXTRA_PERSISTENT, false)
                .putExtra(ReminderReceiver.EXTRA_IMPORTANT, false),
        )
        assertNull(shadowOf(app).nextStartedService)
        val ordinary = shadowOf(nm).getNotification(888)
        assertNotNull(ordinary)
        assertEquals(Notifications.CHANNEL_REMINDER, ordinary!!.channelId)
        assertEquals(NotificationCompat.CATEGORY_REMINDER, ordinary.category)
        assertEquals(2, ordinary.actions.size)

        // 连续 3 秒内的第二条普通提醒自动静默避让，避免重叠刺耳
        ReminderReceiver().onReceive(
            app,
            Intent(app, ReminderReceiver::class.java)
                .putExtra(ReminderReceiver.EXTRA_TITLE, "普通待办提醒 2")
                .putExtra(ReminderReceiver.EXTRA_TEXT, "待办到时间了")
                .putExtra(ReminderReceiver.EXTRA_ID, 889)
                .putExtra(ReminderReceiver.EXTRA_TASK_ID, "t-ordinary-2")
                .putExtra(ReminderReceiver.EXTRA_PERSISTENT, false)
                .putExtra(ReminderReceiver.EXTRA_IMPORTANT, false),
        )
        val burstSecond = shadowOf(nm).getNotification(889)
        assertNotNull(burstSecond)
        assertEquals(Notification.GROUP_ALERT_SUMMARY, burstSecond!!.groupAlertBehavior)
        assertFalse(NotificationCompat.isGroupSummary(burstSecond))

        // 每日摘要走独立温和渠道，且不受普通提醒退避影响
        Notifications.resetAlertCooldownForTest()
        ReminderReceiver().onReceive(
            app,
            Intent(app, ReminderReceiver::class.java)
                .putExtra(ReminderReceiver.EXTRA_TITLE, "今日安排")
                .putExtra(ReminderReceiver.EXTRA_TEXT, "今天 2 节课 · 1 项待办")
                .putExtra(ReminderReceiver.EXTRA_ID, 890)
                .putExtra(ReminderReceiver.EXTRA_DIGEST, true),
        )
        val digestNotif = shadowOf(nm).getNotification(890)
        assertNotNull(digestNotif)
        assertEquals(Notifications.CHANNEL_DIGEST, digestNotif!!.channelId)
    }

    @Test
    fun smartAlertRampAdaptsToHeadphonesForegroundAndQuietHours() {
        val headphones =
            ReminderAlertService.computeRampProfile(
                important = true,
                headphonesConnected = true,
                quietHours = false,
                inForeground = false,
            )
        assertTrue(headphones.maxVolume <= 0.55f)
        assertTrue(headphones.startVolume < headphones.maxVolume)

        val foreground =
            ReminderAlertService.computeRampProfile(
                important = false,
                headphonesConnected = false,
                quietHours = false,
                inForeground = true,
            )
        assertTrue(foreground.maxVolume <= 0.6f)

        val night =
            ReminderAlertService.computeRampProfile(
                important = false,
                headphonesConnected = false,
                quietHours = true,
                inForeground = false,
            )
        val dayExam =
            ReminderAlertService.computeRampProfile(
                important = true,
                headphonesConnected = false,
                quietHours = false,
                inForeground = false,
            )
        assertTrue(night.startVolume < dayExam.startVolume)
        assertTrue(night.rampDurationMs > dayExam.rampDurationMs)
        assertEquals(1.0f, dayExam.maxVolume, 0.001f)
    }

    @Test
    fun examReminderDefaultsAndAlertSafeguardsRespectSilentAndDnd() {
        val defaults = Settings()
        assertFalse(defaults.examRemindPersistent)
        assertEquals(listOf(60, 1440), defaults.examRemindMinutesList)
        assertEquals(listOf(60, 1440), defaults.effectiveExamRemindMinutes)

        assertEquals(
            ReminderAlertService.AlertOutput(playAudio = false, vibrate = false),
            ReminderAlertService.resolveAlertOutput(
                interruptionFilter = NotificationManager.INTERRUPTION_FILTER_NONE,
                ringerMode = AudioManager.RINGER_MODE_NORMAL,
                inCall = false,
            ),
        )
        assertEquals(
            ReminderAlertService.AlertOutput(playAudio = false, vibrate = false),
            ReminderAlertService.resolveAlertOutput(
                interruptionFilter = NotificationManager.INTERRUPTION_FILTER_PRIORITY,
                ringerMode = AudioManager.RINGER_MODE_NORMAL,
                inCall = false,
            ),
        )
        assertEquals(
            ReminderAlertService.AlertOutput(playAudio = false, vibrate = false),
            ReminderAlertService.resolveAlertOutput(
                interruptionFilter = NotificationManager.INTERRUPTION_FILTER_ALL,
                ringerMode = AudioManager.RINGER_MODE_SILENT,
                inCall = false,
            ),
        )
        assertEquals(
            ReminderAlertService.AlertOutput(playAudio = false, vibrate = true),
            ReminderAlertService.resolveAlertOutput(
                interruptionFilter = NotificationManager.INTERRUPTION_FILTER_ALL,
                ringerMode = AudioManager.RINGER_MODE_VIBRATE,
                inCall = false,
            ),
        )
        assertEquals(
            ReminderAlertService.AlertOutput(playAudio = false, vibrate = true),
            ReminderAlertService.resolveAlertOutput(
                interruptionFilter = NotificationManager.INTERRUPTION_FILTER_ALL,
                ringerMode = AudioManager.RINGER_MODE_NORMAL,
                inCall = true,
            ),
        )
        assertEquals(
            ReminderAlertService.AlertOutput(playAudio = true, vibrate = true),
            ReminderAlertService.resolveAlertOutput(
                interruptionFilter = NotificationManager.INTERRUPTION_FILTER_ALL,
                ringerMode = AudioManager.RINGER_MODE_NORMAL,
                inCall = false,
            ),
        )
    }

    @Test
    fun normalCourseMutesToVibrateWhileExamMutesToSilentWithoutVibration() {
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        shadowOf(nm).setNotificationPolicyAccessGranted(true)
        am.ringerMode = AudioManager.RINGER_MODE_NORMAL

        val receiver = MuteReceiver()
        // 普通课程：静音但保持震动
        receiver.onReceive(
            app,
            Intent(MuteReceiver.ACTION_MUTE).putExtra(MuteReceiver.EXTRA_MODE, MuteReceiver.MODE_VIBRATE),
        )
        assertEquals(AudioManager.RINGER_MODE_VIBRATE, am.ringerMode)

        // 下课恢复正常响铃
        receiver.onReceive(app, Intent(MuteReceiver.ACTION_UNMUTE))
        assertEquals(AudioManager.RINGER_MODE_NORMAL, am.ringerMode)

        // 考试：完全静音（连震动都关闭）并启用 ZenRule
        receiver.onReceive(
            app,
            Intent(MuteReceiver.ACTION_MUTE).putExtra(MuteReceiver.EXTRA_MODE, MuteReceiver.MODE_SILENT),
        )
        assertEquals(AudioManager.RINGER_MODE_SILENT, am.ringerMode)
        val ruleId = app.getSharedPreferences("mute", Context.MODE_PRIVATE).getString("zen_rule_id", null)
        assertNotNull(ruleId)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_NONE, nm.getAutomaticZenRule(ruleId!!)?.interruptionFilter)

        // 考试结束恢复原响铃模式
        receiver.onReceive(app, Intent(MuteReceiver.ACTION_UNMUTE))
        assertEquals(AudioManager.RINGER_MODE_NORMAL, am.ringerMode)
    }

    @Test
    fun computeMuteSlotsDistinguishesCourseVibrateAndExamSilentAndPrioritizesExamOnOverlap() {
        val now =
            LocalDateTime
                .now()
                .withHour(8)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
        val sem = app.repo.snapshot.value.currentSemester!!
        val monday = now.toLocalDate().with(DayOfWeek.MONDAY)
        val sem2 = sem.copy(week1Monday = monday)
        val normalCourse =
            Course(
                id = "c-normal-mute",
                semesterId = sem.id,
                name = "大学物理",
                dayOfWeek = now.dayOfWeek.value,
                startPeriod = 1,
                endPeriod = 4,
                weeks = setOf(1),
                kind = EventKind.NORMAL,
            )
        val examBlock =
            Task(
                id = "jxfw-exam/202601/E55",
                title = "考试：大学物理",
                tags = listOf("考试"),
                startDate = now.toLocalDate(),
                due = now.toLocalDate().atTime(11, 0),
                dueHasTime = true,
                blockStart = now.toLocalDate().atTime(9, 0),
                blockMinutes = 120,
                source = Source.IMPORT,
                extra = mapOf("kind" to EventKind.EXAM.name, "checkable" to "false"),
            )
        runBlocking {
            app.repo.commit(Edits.saveAll(app.repo.snapshot.value, listOf(sem2, normalCourse, examBlock), "seed", 1L))
        }
        val snap = app.repo.snapshot.value
        val days = Agenda.range(snap, now.toLocalDate(), now.toLocalDate().plusDays(1), 30, includeDoneTasks = false)
        val slots = ReminderScheduler.computeMuteSlots(days, app.settings.value.copy(autoMute = true), now)

        assertEquals(3, slots.size)
        assertEquals(ReminderScheduler.MuteSlot(now.toLocalDate().atTime(8, 30), now.toLocalDate().atTime(9, 0), silent = false), slots[0])
        assertEquals(ReminderScheduler.MuteSlot(now.toLocalDate().atTime(9, 0), now.toLocalDate().atTime(11, 0), silent = true), slots[1])
        assertEquals(ReminderScheduler.MuteSlot(now.toLocalDate().atTime(11, 0), now.toLocalDate().atTime(12, 0), silent = false), slots[2])
    }

    @Test
    fun parcelListenerExtractsInboxAndMessagingStyleCandidates() {
        app.settings.update { it.copy(parcelEnabled = true) }

        val inboxNotif =
            NotificationCompat
                .Builder(app, Notifications.CHANNEL_PARCEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("信息")
                .setContentText("2 条新信息")
                .setStyle(
                    NotificationCompat
                        .InboxStyle()
                        .addLine("验证码 123456")
                        .addLine("【菜鸟驿站】取件码 7-1-3021，请到南门菜鸟驿站领取。"),
                ).build()
        val inboxCandidates = ParcelListenerService.extractCandidates(inboxNotif)
        assertTrue(runBlocking { ParcelCapture.ingestCandidates(app, inboxCandidates) })

        val msgPerson = Person.Builder().setName("菜鸟驿站").build()
        val msgNotif =
            NotificationCompat
                .Builder(app, Notifications.CHANNEL_PARCEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setStyle(
                    NotificationCompat
                        .MessagingStyle(msgPerson)
                        .addMessage("敏感通知内容已隐藏", System.currentTimeMillis(), msgPerson)
                        .addMessage("您的快递已到西门菜鸟驿站，凭取件码 8-3-9012 领取。", System.currentTimeMillis(), msgPerson),
                ).build()
        val msgCandidates = ParcelListenerService.extractCandidates(msgNotif)
        assertTrue(runBlocking { ParcelCapture.ingestCandidates(app, msgCandidates) })
        assertTrue(ParcelCapture.redactedDetected.value)

        val tasks =
            app.repo.snapshot.value.tasks
                .filter { it.source == Source.PARCEL }
        assertTrue(tasks.any { it.extra["code"] == "7-1-3021" })
        assertTrue(tasks.any { it.extra["code"] == "8-3-9012" })
    }

    @Test
    fun parcelScanRecentSmsInboxCatchesMissedSmsAndDoesNotResurrectDoneTask() {
        app.settings.update { it.copy(parcelEnabled = true) }
        app
            .getSharedPreferences("parcel_sms_scan", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        shadowOf(app).grantPermissions(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)

        val nowMs = System.currentTimeMillis()
        val smsBody = "【菜鸟驿站】您的快递已到东门菜鸟驿站，凭取件码 5-4-2288 领取。"
        val provider =
            object : ContentProvider() {
                override fun onCreate(): Boolean = true

                override fun query(
                    uri: Uri,
                    projection: Array<out String>?,
                    selection: String?,
                    selectionArgs: Array<out String>?,
                    sortOrder: String?,
                ): Cursor {
                    val cursor = MatrixCursor(arrayOf(Telephony.Sms._ID, Telephony.Sms.BODY, Telephony.Sms.DATE))
                    cursor.addRow(arrayOf<Any>(101L, smsBody, nowMs - 5_000L))
                    return cursor
                }

                override fun getType(uri: Uri): String? = null

                override fun insert(
                    uri: Uri,
                    values: ContentValues?,
                ): Uri? = null

                override fun delete(
                    uri: Uri,
                    selection: String?,
                    selectionArgs: Array<out String>?,
                ): Int = 0

                override fun update(
                    uri: Uri,
                    values: ContentValues?,
                    selection: String?,
                    selectionArgs: Array<out String>?,
                ): Int = 0
            }
        ShadowContentResolver.registerProviderInternal("sms", provider)

        val captured1 = runBlocking { withTimeout(5_000L) { ParcelCapture.scanRecentSmsInbox(app) } }
        assertEquals(1, captured1)
        val created =
            app.repo.snapshot.value.tasks
                .firstOrNull { it.source == Source.PARCEL && it.extra["code"] == "5-4-2288" }
        assertNotNull(created)

        // 标记已完成并清空扫描游标：再次扫描同一条短信也不能复活已完成待办
        runBlocking {
            app.repo.commit(Edits.save(app.repo.snapshot.value, created!!.copy(done = true), "done", nowMs))
        }
        app
            .getSharedPreferences("parcel_sms_scan", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()

        val captured2 = runBlocking { withTimeout(5_000L) { ParcelCapture.scanRecentSmsInbox(app) } }
        assertEquals(0, captured2)
        val allMatches =
            app.repo.snapshot.value.tasks
                .filter { it.source == Source.PARCEL && it.extra["code"] == "5-4-2288" }
        assertEquals(1, allMatches.size)
        assertTrue(allMatches.single().done)
    }

    @Test
    fun parcelListenerSkipsNonActionableNotificationsWithoutWakeLockOrParsing() {
        app.settings.update { it.copy(parcelEnabled = true, showSmsEnabled = true) }
        ShadowPowerManager.reset()
        val acquires = AtomicInteger(0)
        val active = AtomicInteger(0)
        val maxConcurrent = AtomicInteger(0)
        ParcelCapture.onWakeLockEventForTest = { acquired ->
            if (acquired) {
                acquires.incrementAndGet()
                val cur = active.incrementAndGet()
                maxConcurrent.accumulateAndGet(cur, ::maxOf)
            } else {
                active.decrementAndGet()
            }
        }
        val service = Robolectric.buildService(ParcelListenerService::class.java).create().get()
        try {
            val parcelText = "【菜鸟驿站】您的快递已到南门菜鸟驿站，凭取件码 9-9-9999 领取。"
            val baseBuilder = {
                NotificationCompat
                    .Builder(app, Notifications.CHANNEL_PARCEL)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle("菜鸟驿站")
                    .setContentText(parcelText)
            }

            val skippedCases =
                listOf(
                    // Self package
                    buildSbn(app.packageName, baseBuilder().build(), 1),
                    // Ongoing
                    buildSbn("com.other.app", baseBuilder().setOngoing(true).build(), 2),
                    // Foreground service
                    buildSbn(
                        "com.other.app",
                        baseBuilder().build().apply { flags = flags or Notification.FLAG_FOREGROUND_SERVICE },
                        3,
                    ),
                    // Group summary
                    buildSbn("com.other.app", baseBuilder().setGroup("g").setGroupSummary(true).build(), 4),
                    // Determinate progress
                    buildSbn("com.other.app", baseBuilder().setProgress(100, 40, false).build(), 5),
                    // Indeterminate progress
                    buildSbn("com.other.app", baseBuilder().setProgress(0, 0, true).build(), 6),
                    // Media transport category
                    buildSbn("com.other.music", baseBuilder().setCategory(Notification.CATEGORY_TRANSPORT).build(), 7),
                    // Media session extra
                    buildSbn(
                        "com.other.music",
                        baseBuilder().build().apply { extras.putString(Notification.EXTRA_MEDIA_SESSION, "session") },
                        8,
                    ),
                    // Call, navigation, and system categories
                    buildSbn("com.other.phone", baseBuilder().setCategory(Notification.CATEGORY_CALL).build(), 9),
                    buildSbn("com.other.maps", baseBuilder().setCategory(Notification.CATEGORY_NAVIGATION).build(), 10),
                    buildSbn("android", baseBuilder().setCategory(Notification.CATEGORY_SYSTEM).build(), 11),
                    buildSbn("android", baseBuilder().setCategory(Notification.CATEGORY_SERVICE).build(), 12),
                    buildSbn("android", baseBuilder().setCategory(Notification.CATEGORY_STATUS).build(), 13),
                )

            for (sbn in skippedCases) {
                assertTrue("expected sbn id=${sbn.id} to be skipped", ParcelListenerService.shouldSkipNotification(sbn, app.packageName))
                service.onNotificationPosted(sbn)
            }
            shadowOf(app.mainLooper).idle()
            Thread.sleep(50)
            shadowOf(app.mainLooper).idle()

            assertEquals(0, acquires.get())
            assertNull(ShadowPowerManager.getLatestWakeLock())
            assertTrue(
                app.repo.snapshot.value.tasks
                    .none { it.source == Source.PARCEL && it.extra["code"] == "9-9-9999" },
            )

            // Normal actionable notification still captures with a single non-nested WakeLock
            val actionable =
                buildSbn(
                    "com.android.mms",
                    NotificationCompat
                        .Builder(app, Notifications.CHANNEL_PARCEL)
                        .setSmallIcon(R.drawable.ic_notification)
                        .setCategory(Notification.CATEGORY_MESSAGE)
                        .setContentTitle("信息")
                        .setContentText("【菜鸟驿站】您的快递已到北门菜鸟驿站，凭取件码 3-2-1045 领取。")
                        .build(),
                    14,
                )
            assertFalse(ParcelListenerService.shouldSkipNotification(actionable, app.packageName))
            service.onNotificationPosted(actionable)
            awaitMainCondition {
                app.repo.snapshot.value.tasks
                    .any { it.source == Source.PARCEL && it.extra["code"] == "3-2-1045" } &&
                    active.get() == 0
            }
            assertTrue(
                app.repo.snapshot.value.tasks
                    .any { it.source == Source.PARCEL && it.extra["code"] == "3-2-1045" },
            )
            assertEquals(1, acquires.get())
            assertEquals(1, maxConcurrent.get())
            assertEquals(0, active.get())
        } finally {
            ParcelCapture.onWakeLockEventForTest = null
            service.onDestroy()
        }
    }

    @Test
    fun parcelListenerOffloadsMessagingStyleExtractionToDefaultDispatcherAndSkipsWhenDisabled() {
        val service = Robolectric.buildService(ParcelListenerService::class.java).create().get()
        try {
            val extractCalls = AtomicInteger(0)
            val ranOnMainThread = AtomicBoolean(true)
            val extractedThreadName = AtomicReference<String>()
            val latch = CountDownLatch(1)

            // When both parcelEnabled and showSmsEnabled are false, onNotificationPosted skips extraction completely
            app.settings.update { it.copy(parcelEnabled = false, showSmsEnabled = false) }
            ParcelListenerService.candidateExtractorForTest = { notif ->
                extractCalls.incrementAndGet()
                ParcelListenerService.extractCandidates(notif)
            }
            val msgPerson = Person.Builder().setName("菜鸟驿站").build()
            val msgNotif =
                NotificationCompat
                    .Builder(app, Notifications.CHANNEL_PARCEL)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setStyle(
                        NotificationCompat
                            .MessagingStyle(msgPerson)
                            .addMessage("您的快递已到南门菜鸟驿站，凭取件码 7-7-7711 领取。", System.currentTimeMillis(), msgPerson),
                    ).build()
            val sbn = buildSbn("com.tencent.mm", msgNotif, 601)
            service.onNotificationPosted(sbn)
            shadowOf(app.mainLooper).idle()
            Thread.sleep(50)
            assertEquals(0, extractCalls.get())

            // When enabled, extraction runs off the main thread on Dispatchers.Default and still captures MessagingStyle
            app.settings.update { it.copy(parcelEnabled = true, showSmsEnabled = false) }
            ParcelListenerService.candidateExtractorForTest = { notif ->
                extractCalls.incrementAndGet()
                ranOnMainThread.set(Looper.myLooper() == Looper.getMainLooper())
                extractedThreadName.set(Thread.currentThread().name)
                try {
                    ParcelListenerService.extractCandidates(notif)
                } finally {
                    latch.countDown()
                }
            }
            service.onNotificationPosted(sbn)
            assertTrue("Expected candidate extraction to run asynchronously", latch.await(5, TimeUnit.SECONDS))
            assertFalse(
                "Candidate extraction must run off main thread, thread=${extractedThreadName.get()}",
                ranOnMainThread.get(),
            )
            assertEquals(1, extractCalls.get())
            awaitMainCondition {
                app.repo.snapshot.value.tasks
                    .any { it.source == Source.PARCEL && it.extra["code"] == "7-7-7711" }
            }
        } finally {
            ParcelListenerService.candidateExtractorForTest = null
            service.onDestroy()
        }
    }

    @Test
    fun parcelCaptureExitsCandidateLoopEarlyOnceEnabledParsersMatch() {
        app.settings.update { it.copy(parcelEnabled = true, showSmsEnabled = false) }
        val parcelOnly =
            runBlocking {
                ParcelCapture.ingestCandidatesWithResult(
                    app,
                    listOf(
                        "【菜鸟驿站】您的快递已到西门菜鸟驿站，凭取件码 4-5-6789 领取。",
                        "敏感通知内容已隐藏",
                    ),
                )
            }
        assertTrue(parcelOnly.captured)
        assertFalse("Loop should exit before scanning trailing redacted candidate", parcelOnly.redactedDetected)

        // When both parsers are enabled, loop continues until both match, then exits before trailing redacted candidate
        app.settings.update { it.copy(parcelEnabled = true, showSmsEnabled = true) }
        val bothEnabled =
            runBlocking {
                ParcelCapture.ingestCandidatesWithResult(
                    app,
                    listOf(
                        "【菜鸟驿站】您的快递已到东门菜鸟驿站，凭取件码 4-5-6790 领取。",
                        "【秀动】演出将于12-25 20:30开演，进入票夹查看门票：https://t.showstart.com/L/earlyexit",
                        "敏感通知内容已隐藏",
                    ),
                )
            }
        assertTrue(bothEnabled.captured)
        assertFalse("Loop should exit once both parcel and show parsers have matched", bothEnabled.redactedDetected)
        assertTrue(
            app.repo.snapshot.value.tasks
                .any { it.source == Source.PARCEL && it.extra["code"] == "4-5-6790" },
        )
        assertTrue(
            app.repo.snapshot.value.tasks
                .any { it.isShow && it.extra["ticketUrl"] == "https://t.showstart.com/L/earlyexit" },
        )

        // Non-matching chat + redacted still reports redactedDetected=true
        val redactedOnly =
            runBlocking {
                ParcelCapture.ingestCandidatesWithResult(
                    app,
                    listOf("普通聊天消息，今晚吃什么？", "敏感通知内容已隐藏"),
                )
            }
        assertFalse(redactedOnly.captured)
        assertTrue(redactedOnly.redactedDetected)
    }

    @Test
    fun parcelCaptureCachesSystemRedactedMessageLookup() {
        val resolverCalls = AtomicInteger(0)
        ParcelCapture.resetSystemRedactedMessageCacheForTest {
            resolverCalls.incrementAndGet()
            "Hidden sensitive alert"
        }
        try {
            assertTrue(ParcelCapture.isRedactedText("Hidden sensitive alert"))
            assertTrue(ParcelCapture.isRedactedText("Prefix Hidden sensitive alert suffix"))
            assertFalse(ParcelCapture.isRedactedText("普通快递通知"))
            assertTrue(ParcelCapture.isRedactedText("敏感通知内容已隐藏"))
            assertEquals(1, resolverCalls.get())
        } finally {
            ParcelCapture.resetSystemRedactedMessageCacheForTest()
        }
    }

    @Test
    fun parcelCaptureWakeLockIsMatchGatedAndNeverNested() {
        app.settings.update { it.copy(parcelEnabled = true, showSmsEnabled = true) }
        app
            .getSharedPreferences("parcel_sms_scan", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        shadowOf(app).grantPermissions(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)
        ShadowPowerManager.reset()

        val acquires = AtomicInteger(0)
        val active = AtomicInteger(0)
        val maxConcurrent = AtomicInteger(0)
        ParcelCapture.onWakeLockEventForTest = { acquired ->
            if (acquired) {
                acquires.incrementAndGet()
                val cur = active.incrementAndGet()
                maxConcurrent.accumulateAndGet(cur, ::maxOf)
            } else {
                active.decrementAndGet()
            }
        }
        try {
            // Non-matching candidate does not acquire any WakeLock
            val nonMatch = runBlocking { ParcelCapture.ingestCandidates(app, listOf("普通聊天消息，今晚吃什么？")) }
            assertFalse(nonMatch)
            assertEquals(0, acquires.get())
            assertNull(ShadowPowerManager.getLatestWakeLock())

            // Matching candidate acquires exactly 1 non-nested WakeLock
            val matched =
                runBlocking {
                    ParcelCapture.ingestCandidates(app, listOf("【菜鸟驿站】您的快递已到东门菜鸟驿站，凭取件码 6-1-7788 领取。"))
                }
            assertTrue(matched)
            assertEquals(1, acquires.get())
            assertEquals(1, maxConcurrent.get())
            assertEquals(0, active.get())

            // scheduleInboxCatchUp -> scanRecentSmsInbox -> ingestCandidates acquires at most 1 non-nested WakeLock
            acquires.set(0)
            maxConcurrent.set(0)
            val nowMs = System.currentTimeMillis()
            val smsBody = "【菜鸟驿站】您的快递已到西门菜鸟驿站，凭取件码 6-2-8899 领取。"
            ShadowContentResolver.registerProviderInternal(
                "sms",
                object : ContentProvider() {
                    override fun onCreate(): Boolean = true

                    override fun query(
                        uri: Uri,
                        projection: Array<out String>?,
                        selection: String?,
                        selectionArgs: Array<out String>?,
                        sortOrder: String?,
                    ): Cursor =
                        MatrixCursor(arrayOf(Telephony.Sms._ID, Telephony.Sms.BODY, Telephony.Sms.DATE)).apply {
                            addRow(arrayOf<Any>(201L, smsBody, nowMs - 2_000L))
                        }

                    override fun getType(uri: Uri): String? = null

                    override fun insert(
                        uri: Uri,
                        values: ContentValues?,
                    ): Uri? = null

                    override fun delete(
                        uri: Uri,
                        selection: String?,
                        selectionArgs: Array<out String>?,
                    ): Int = 0

                    override fun update(
                        uri: Uri,
                        values: ContentValues?,
                        selection: String?,
                        selectionArgs: Array<out String>?,
                    ): Int = 0
                },
            )
            val catchUpJob = ParcelCapture.launchInboxCatchUp(app)
            assertNotNull(catchUpJob)
            awaitMainCondition { !catchUpJob!!.isActive }
            assertTrue(
                app.repo.snapshot.value.tasks
                    .any { it.source == Source.PARCEL && it.extra["code"] == "6-2-8899" },
            )
            assertEquals(1, acquires.get())
            assertEquals(1, maxConcurrent.get())
            assertEquals(0, active.get())
        } finally {
            ParcelCapture.onWakeLockEventForTest = null
        }
    }

    @Test
    fun parcelScanResumeRespects60sCooldownAndSkipsWakeLockInForeground() {
        app.settings.update { it.copy(parcelEnabled = true, showSmsEnabled = true) }
        app
            .getSharedPreferences("parcel_sms_scan", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        shadowOf(app).grantPermissions(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)
        ShadowPowerManager.reset()

        val nowMs = AtomicLong(1_000_000L)
        val queryCalls = AtomicInteger(0)
        val wakeLockAcquires = AtomicInteger(0)
        ParcelCapture.clockForTest = { nowMs.get() }
        ParcelCapture.onWakeLockEventForTest = { acquired ->
            if (acquired) wakeLockAcquires.incrementAndGet()
        }
        ShadowContentResolver.registerProviderInternal(
            "sms",
            object : ContentProvider() {
                override fun onCreate(): Boolean = true

                override fun query(
                    uri: Uri,
                    projection: Array<out String>?,
                    selection: String?,
                    selectionArgs: Array<out String>?,
                    sortOrder: String?,
                ): Cursor {
                    queryCalls.incrementAndGet()
                    return MatrixCursor(arrayOf(Telephony.Sms._ID, Telephony.Sms.BODY, Telephony.Sms.DATE))
                }

                override fun getType(uri: Uri): String? = null

                override fun insert(
                    uri: Uri,
                    values: ContentValues?,
                ): Uri? = null

                override fun delete(
                    uri: Uri,
                    selection: String?,
                    selectionArgs: Array<out String>?,
                ): Int = 0

                override fun update(
                    uri: Uri,
                    values: ContentValues?,
                    selection: String?,
                    selectionArgs: Array<out String>?,
                ): Int = 0
            },
        )
        try {
            // Foreground resume scan runs and skips WakeLock when holdWakeLock = false
            runBlocking {
                ParcelCapture.scanRecentSmsInbox(app, respectResumeCooldown = true, holdWakeLock = false)
            }
            assertEquals(1, queryCalls.get())
            assertEquals(0, wakeLockAcquires.get())

            // Second resume scan 30s later (within 60s cooldown) is skipped
            nowMs.addAndGet(30_000L)
            runBlocking {
                ParcelCapture.scanRecentSmsInbox(app, respectResumeCooldown = true, holdWakeLock = false)
            }
            assertEquals(1, queryCalls.get())
            assertEquals(0, wakeLockAcquires.get())

            // Direct non-resume caller bypasses cooldown, and skips WakeLock when uiActive is true
            app.uiActive.value = true
            runBlocking {
                ParcelCapture.scanRecentSmsInbox(app, respectResumeCooldown = false, holdWakeLock = true)
            }
            assertEquals(2, queryCalls.get())
            assertEquals(0, wakeLockAcquires.get())

            // After 60s elapse, foreground resume scan runs again without WakeLock
            nowMs.addAndGet(ParcelCapture.FOREGROUND_RESUME_COOLDOWN_MS)
            runBlocking {
                ParcelCapture.scanRecentSmsInbox(app, respectResumeCooldown = true, holdWakeLock = false)
            }
            assertEquals(3, queryCalls.get())
            assertEquals(0, wakeLockAcquires.get())

            // Clock skew backwards (elapsed < 0) does not stall resume scan
            nowMs.addAndGet(-5_000L)
            runBlocking {
                ParcelCapture.scanRecentSmsInbox(app, respectResumeCooldown = true, holdWakeLock = false)
            }
            assertEquals(4, queryCalls.get())
            assertEquals(0, wakeLockAcquires.get())

            // Background caller (uiActive = false, holdWakeLock = true) still acquires WakeLock
            app.uiActive.value = false
            runBlocking {
                ParcelCapture.scanRecentSmsInbox(app, respectResumeCooldown = false, holdWakeLock = true)
            }
            assertEquals(5, queryCalls.get())
            assertEquals(1, wakeLockAcquires.get())
        } finally {
            app.uiActive.value = false
            ParcelCapture.onWakeLockEventForTest = null
            ParcelCapture.resetResumeScanStateForTest()
        }
    }

    @Test
    fun parcelListenerUnlockCatchUpIsDemandDrivenAndPermissionGated() {
        app.settings.update { it.copy(parcelEnabled = true) }
        app
            .getSharedPreferences("parcel_sms_scan", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()

        val queryCount = AtomicInteger(0)
        ShadowContentResolver.registerProviderInternal(
            "sms",
            object : ContentProvider() {
                override fun onCreate(): Boolean = true

                override fun query(
                    uri: Uri,
                    projection: Array<out String>?,
                    selection: String?,
                    selectionArgs: Array<out String>?,
                    sortOrder: String?,
                ): Cursor {
                    queryCount.incrementAndGet()
                    return MatrixCursor(arrayOf(Telephony.Sms._ID, Telephony.Sms.BODY, Telephony.Sms.DATE))
                }

                override fun getType(uri: Uri): String? = null

                override fun insert(
                    uri: Uri,
                    values: ContentValues?,
                ): Uri? = null

                override fun delete(
                    uri: Uri,
                    selection: String?,
                    selectionArgs: Array<out String>?,
                ): Int = 0

                override fun update(
                    uri: Uri,
                    values: ContentValues?,
                    selection: String?,
                    selectionArgs: Array<out String>?,
                ): Int = 0
            },
        )

        var fakeElapsed = 100_000L
        ParcelListenerService.elapsedRealtimeProvider = { fakeElapsed }
        val service = Robolectric.buildService(ParcelListenerService::class.java).create().get()
        try {
            // Without READ_SMS: no unlock/screen receiver registered and no inbox scan
            shadowOf(app).denyPermissions(Manifest.permission.READ_SMS)
            service.onListenerConnected()
            shadowOf(app.mainLooper).idle()
            val receiversWithoutPerm = shadowOf(app).registeredReceivers
            assertTrue(receiversWithoutPerm.none { it.intentFilter.hasAction(Intent.ACTION_SCREEN_ON) })
            assertTrue(receiversWithoutPerm.none { it.intentFilter.hasAction(Intent.ACTION_USER_PRESENT) })
            assertEquals(0, queryCount.get())

            // Reconnect with READ_SMS granted
            service.onListenerDisconnected()
            shadowOf(app).grantPermissions(Manifest.permission.READ_SMS)
            service.onListenerConnected()
            shadowOf(app.mainLooper).idle()

            val receiversWithPerm = shadowOf(app).registeredReceivers
            assertTrue(
                "ParcelListenerService must never register ACTION_SCREEN_ON",
                receiversWithPerm.none { it.intentFilter.hasAction(Intent.ACTION_SCREEN_ON) },
            )

            val unlockWrapper =
                receiversWithPerm.firstOrNull { it.intentFilter.hasAction(Intent.ACTION_USER_PRESENT) }
            assertNotNull("Build with READ_SMS should register ACTION_USER_PRESENT", unlockWrapper)

            // Wait for initial onListenerConnected scan to finish, then reset counter
            awaitMainCondition { queryCount.get() >= 1 }
            queryCount.set(0)

            // Routine unlock without redacted alert or fallback interval does not query inbox
            unlockWrapper!!.broadcastReceiver.onReceive(service, Intent(Intent.ACTION_USER_PRESENT))
            shadowOf(app.mainLooper).idle()
            Thread.sleep(50)
            shadowOf(app.mainLooper).idle()
            assertEquals(0, queryCount.get())

            // Observe a redacted notification -> marks pending catch-up
            val redactedNotif =
                NotificationCompat
                    .Builder(app, Notifications.CHANNEL_PARCEL)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle("信息")
                    .setContentText("敏感通知内容已隐藏")
                    .build()
            val redactedSbn = buildSbn("com.android.mms", redactedNotif, 501)
            service.onNotificationPosted(redactedSbn)
            awaitMainCondition { queryCount.get() >= 1 }
            ParcelCapture.cancelPendingCatchUpForTest()
            queryCount.set(0)

            // First unlock after redacted alert triggers one inbox catch-up
            fakeElapsed += 10_000L
            unlockWrapper.broadcastReceiver.onReceive(service, Intent(Intent.ACTION_USER_PRESENT))
            awaitMainCondition { queryCount.get() >= 1 }
            assertEquals(1, queryCount.get())

            // Subsequent unlock without new redacted alert does not query inbox
            fakeElapsed += 10_000L
            unlockWrapper.broadcastReceiver.onReceive(service, Intent(Intent.ACTION_USER_PRESENT))
            shadowOf(app.mainLooper).idle()
            Thread.sleep(50)
            shadowOf(app.mainLooper).idle()
            assertEquals(1, queryCount.get())

            // After long fallback interval elapses, unlock triggers one fallback scan
            fakeElapsed += ParcelListenerService.UNLOCK_FALLBACK_INTERVAL_MS
            unlockWrapper.broadcastReceiver.onReceive(service, Intent(Intent.ACTION_USER_PRESENT))
            awaitMainCondition { queryCount.get() >= 2 }
            assertEquals(2, queryCount.get())
        } finally {
            ParcelCapture.cancelPendingCatchUpForTest()
            ParcelListenerService.elapsedRealtimeProvider = SystemClock::elapsedRealtime
            service.onDestroy()
        }
    }

    @Test
    fun parcelScanRecentSmsInboxSkipsPrefWritesWhenEmptyAfterInit() {
        app.settings.update { it.copy(parcelEnabled = true) }
        val sp = app.getSharedPreferences("parcel_sms_scan", Context.MODE_PRIVATE)
        sp.edit().clear().commit()
        shadowOf(app).grantPermissions(Manifest.permission.READ_SMS)

        var currentRows: List<Triple<Long, String, Long>> = emptyList()
        ShadowContentResolver.registerProviderInternal(
            "sms",
            object : ContentProvider() {
                override fun onCreate(): Boolean = true

                override fun query(
                    uri: Uri,
                    projection: Array<out String>?,
                    selection: String?,
                    selectionArgs: Array<out String>?,
                    sortOrder: String?,
                ): Cursor =
                    MatrixCursor(arrayOf(Telephony.Sms._ID, Telephony.Sms.BODY, Telephony.Sms.DATE)).apply {
                        for ((id, body, date) in currentRows) {
                            addRow(arrayOf<Any>(id, body, date))
                        }
                    }

                override fun getType(uri: Uri): String? = null

                override fun insert(
                    uri: Uri,
                    values: ContentValues?,
                ): Uri? = null

                override fun delete(
                    uri: Uri,
                    selection: String?,
                    selectionArgs: Array<out String>?,
                ): Int = 0

                override fun update(
                    uri: Uri,
                    values: ContentValues?,
                    selection: String?,
                    selectionArgs: Array<out String>?,
                ): Int = 0
            },
        )

        val prefWriteCount = AtomicInteger(0)
        val listener =
            android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
                prefWriteCount.incrementAndGet()
            }
        sp.registerOnSharedPreferenceChangeListener(listener)
        try {
            // Initial scan initializes watermark
            assertEquals(0, runBlocking { ParcelCapture.scanRecentSmsInbox(app) })
            shadowOf(app.mainLooper).idle()
            assertTrue(sp.getLong("last_scan_ms", 0L) > 0L)
            assertTrue(prefWriteCount.get() > 0)

            // Subsequent empty scan performs zero SharedPreferences writes
            val fixedWatermark = System.currentTimeMillis() - 120_000L
            sp
                .edit()
                .putLong("last_scan_ms", fixedWatermark)
                .putString("seen_ids", "301")
                .commit()
            shadowOf(app.mainLooper).idle()
            prefWriteCount.set(0)

            assertEquals(0, runBlocking { ParcelCapture.scanRecentSmsInbox(app) })
            shadowOf(app.mainLooper).idle()
            assertEquals(0, prefWriteCount.get())
            assertEquals(fixedWatermark, sp.getLong("last_scan_ms", 0L))

            // Scan returning only already-seen IDs also performs zero SharedPreferences writes
            currentRows = listOf(Triple(301L, "【菜鸟驿站】取件码 1-2-3456，请到东门菜鸟驿站领取。", System.currentTimeMillis() - 5_000L))
            assertEquals(0, runBlocking { ParcelCapture.scanRecentSmsInbox(app) })
            shadowOf(app.mainLooper).idle()
            assertEquals(0, prefWriteCount.get())
            assertEquals(fixedWatermark, sp.getLong("last_scan_ms", 0L))

            // Scan with a new unseen SMS row updates SharedPreferences
            currentRows = listOf(Triple(302L, "【菜鸟驿站】取件码 4-5-6789，请到东门菜鸟驿站领取。", System.currentTimeMillis() - 1_000L))
            assertEquals(1, runBlocking { ParcelCapture.scanRecentSmsInbox(app) })
            shadowOf(app.mainLooper).idle()
            assertTrue(prefWriteCount.get() > 0)
            assertTrue(sp.getLong("last_scan_ms", 0L) > fixedWatermark)
            assertTrue(sp.getString("seen_ids", "").orEmpty().contains("302"))
        } finally {
            sp.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }

    private fun awaitMainCondition(
        timeoutMs: Long = 2_000L,
        condition: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            shadowOf(app.mainLooper).idle()
            Thread.sleep(10)
        }
        shadowOf(app.mainLooper).idle()
    }

    @Test
    fun completedOrDeletedTaskReminderIsDroppedByReceiver() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val doneTask = Task(id = "t-done-guard", title = "已完成的待办", done = true)
        val droppedTask = Task(id = "t-dropped-guard", title = "已放弃的待办", done = true, dropped = true)
        val deletedTask = Task(id = "t-deleted-guard", title = "已删除的待办")
        runBlocking {
            app.repo.commit(
                Edits.saveAll(
                    app.repo.snapshot.value,
                    listOf(doneTask, droppedTask, deletedTask),
                    "seed closed tasks",
                    1L,
                ),
            )
            app.repo.commit(Edits.delete(app.repo.snapshot.value, deletedTask, "delete task", 2L))
        }

        for ((idx, taskId) in listOf(doneTask.id, droppedTask.id, deletedTask.id, "t-nonexistent").withIndex()) {
            val notifId = 9100 + idx
            ReminderReceiver().onReceive(
                app,
                Intent(app, ReminderReceiver::class.java)
                    .putExtra(ReminderReceiver.EXTRA_TITLE, "不应弹出")
                    .putExtra(ReminderReceiver.EXTRA_TEXT, "待办到时间了")
                    .putExtra(ReminderReceiver.EXTRA_ID, notifId)
                    .putExtra(ReminderReceiver.EXTRA_TASK_ID, taskId)
                    .putExtra(ReminderReceiver.EXTRA_PERSISTENT, true)
                    .putExtra(ReminderReceiver.EXTRA_IMPORTANT, false),
            )
            assertNull("closed task $taskId must not post notification", shadowOf(nm).getNotification(notifId))
            assertNull("closed task $taskId must not start alert service", shadowOf(app).nextStartedService)
        }
    }

    @Test
    fun completingSnoozedTaskCancelsSnoozeAlarmEvenWhenScheduleUnchanged() {
        val now = LocalDateTime.of(2026, 11, 29, 15, 0, 0)
        // 待办截止时间早于 now，因此无论完成前后都不在未来排期列表里（schedule == lastSchedule）
        val task =
            Task(
                id = "t-snooze-done",
                title = "写周报",
                due = now.minusMinutes(10),
                dueHasTime = true,
                remindMinutes = 0,
            )
        runBlocking {
            app.repo.commit(Edits.save(app.repo.snapshot.value, task, "seed snooze task", 1L))
        }
        val scheduler = ReminderScheduler(app)
        runBlocking {
            scheduler.reschedule(app.repo.snapshot.value, app.settings.value, now)
        }

        SnoozePlanner.scheduleSnooze(
            ctx = app,
            taskId = task.id,
            notifId = 5151,
            title = task.title,
            text = "待办到时间了",
            persistent = false,
            important = false,
            triggerAt = now.plusMinutes(30),
            targetAt = task.due,
        )
        val snoozeIntent = Intent(app, ReminderReceiver::class.java).setData(Uri.parse("goke://snooze/${Uri.encode(task.id)}"))
        assertNotNull(
            PendingIntent.getBroadcast(
                app,
                task.id.hashCode(),
                snoozeIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
            ),
        )

        runBlocking {
            app.repo.commit(Edits.toggleTask(app.repo.snapshot.value, task, true, 2L, now, task.title))
            scheduler.reschedule(app.repo.snapshot.value, app.settings.value, now)
        }
        assertNull(
            PendingIntent.getBroadcast(
                app,
                task.id.hashCode(),
                snoozeIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
            ),
        )
    }

    @Test
    fun shiftCourseGetsExamLevelImportantRemindersEvenWhenNormalCourseRemindersOff() {
        val now = LocalDateTime.of(2026, 9, 7, 8, 0)
        val sem =
            app.repo.snapshot.value.currentSemester!!
                .copy(week1Monday = LocalDate.of(2026, 9, 7))
        val shiftCourse =
            Course(
                id = "c-shift",
                semesterId = sem.id,
                name = "图书馆助理",
                dayOfWeek = now.dayOfWeek.value,
                startPeriod = 5,
                endPeriod = 7,
                weeks = setOf(1),
                kind = EventKind.SHIFT,
                source = Source.IMPORT,
            )
        val normalCourse =
            Course(
                id = "c-normal",
                semesterId = sem.id,
                name = "高等数学",
                dayOfWeek = now.dayOfWeek.value,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(1),
                kind = EventKind.NORMAL,
                source = Source.IMPORT,
            )
        runBlocking {
            app.repo.commit(Edits.saveAll(app.repo.snapshot.value, listOf(sem, shiftCourse, normalCourse), "seed shift", 1L))
        }

        val st =
            app.settings.value.copy(
                remindCourse = false,
                remindExam = true,
                courseRemindMinutesList = listOf(15),
                examRemindMinutesList = listOf(60, 1440),
                examRemindPersistent = true,
            )
        val reminders = ReminderScheduler.compute(app, app.repo.snapshot.value, st, now)

        assertTrue(reminders.none { it.courseId == normalCourse.id })
        val shiftReminders = reminders.filter { it.courseId == shiftCourse.id }
        assertEquals(1, shiftReminders.size)
        val period5Start = sem.periods.first { it.index == 5 }.start
        assertEquals(now.toLocalDate().atTime(period5Start).minusMinutes(15), shiftReminders.single().triggerAt)
        assertTrue(shiftReminders.all { it.important })
        assertTrue(shiftReminders.all { it.title == "图书馆助理" })
        assertTrue(shiftReminders.any { it.persistent })
    }

    @Test
    fun shiftCourseAndEventDoNotFireAtExamLeadTimesLike24HoursBefore() {
        // 周一 08:00：排班在周二第 5-7 节，默认考试提醒为 [60, 1440]（含提前 24 小时），课程提醒为 [15]
        val monday = LocalDate.of(2026, 9, 7)
        val now = monday.atTime(8, 0)
        val sem =
            app.repo.snapshot.value.currentSemester!!
                .copy(week1Monday = monday)
        val shiftCourse =
            Course(
                id = "c-shift-tue",
                semesterId = sem.id,
                name = "勤工俭学",
                dayOfWeek = DayOfWeek.TUESDAY.value,
                startPeriod = 5,
                endPeriod = 7,
                weeks = setOf(1),
                kind = EventKind.SHIFT,
                source = Source.IMPORT,
            )
        val shiftEvent =
            Event(
                id = "e-shift-wed",
                title = "临时值班",
                start = monday.plusDays(2).atTime(14, 0),
                end = monday.plusDays(2).atTime(16, 0),
                kind = EventKind.SHIFT,
                source = Source.MANUAL,
            )
        runBlocking {
            app.repo.commit(Edits.saveAll(app.repo.snapshot.value, listOf(sem, shiftCourse, shiftEvent), "seed shifts", 1L))
        }

        val st =
            app.settings.value.copy(
                remindCourse = false,
                remindExam = true,
                courseRemindMinutesList = listOf(15),
                examRemindMinutesList = listOf(60, 1440),
            )
        val reminders = ReminderScheduler.compute(app, app.repo.snapshot.value, st, now)

        val courseShiftReminders = reminders.filter { it.courseId == shiftCourse.id }
        val period5Start = sem.periods.first { it.index == 5 }.start
        val tuesdayStart = monday.plusDays(1).atTime(period5Start)
        assertEquals(
            "Shift course must only fire at course lead time (15m before), never 60m or 24h earlier",
            listOf(tuesdayStart.minusMinutes(15)),
            courseShiftReminders.map { it.triggerAt },
        )

        val eventShiftReminders = reminders.filter { it.key.startsWith("e${shiftEvent.id}") }
        assertEquals(
            "Shift event must only fire at course lead time (15m before), never 60m or 24h earlier",
            listOf(shiftEvent.start.minusMinutes(15)),
            eventShiftReminders.map { it.triggerAt },
        )
    }

    @Test
    fun cancelledDeletedOrRescheduledShiftReminderIsDroppedByReceiver() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val monday = LocalDate.of(2026, 9, 7)
        val sem =
            app.repo.snapshot.value.currentSemester!!
                .copy(week1Monday = monday)

        val cancelledShift =
            Course(
                id = "c-shift-cancelled",
                semesterId = sem.id,
                name = "图书馆助理",
                dayOfWeek = DayOfWeek.MONDAY.value,
                startPeriod = 5,
                endPeriod = 6,
                weeks = setOf(1, 2),
                kind = EventKind.SHIFT,
                source = Source.IMPORT,
            )
        val cancelEx =
            CourseException(
                id = "ex-cancel-shift",
                courseId = cancelledShift.id,
                week = 1,
                type = ExceptionType.CANCEL,
            )
        val movedShift =
            Course(
                id = "c-shift-moved",
                semesterId = sem.id,
                name = "实验室助理",
                dayOfWeek = DayOfWeek.MONDAY.value,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(1),
                kind = EventKind.SHIFT,
                source = Source.IMPORT,
            )
        val moveEx =
            CourseException(
                id = "ex-move-shift",
                courseId = movedShift.id,
                week = 1,
                type = ExceptionType.RESCHEDULE,
                newDayOfWeek = DayOfWeek.WEDNESDAY.value,
                newStartPeriod = 7,
                newEndPeriod = 8,
            )
        val activeShift =
            Course(
                id = "c-shift-active",
                semesterId = sem.id,
                name = "机房值班",
                dayOfWeek = DayOfWeek.MONDAY.value,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1),
                kind = EventKind.SHIFT,
                source = Source.IMPORT,
            )
        runBlocking {
            app.repo.commit(
                Edits.saveAll(
                    app.repo.snapshot.value,
                    listOf(sem, cancelledShift, cancelEx, movedShift, moveEx, activeShift),
                    "seed shift states",
                    1L,
                ),
            )
        }

        val receiver = ReminderReceiver()
        // 1. 请假取消的班次：旧闹钟触发时必须拦截
        receiver.onReceive(
            app,
            Intent(app, ReminderReceiver::class.java)
                .putExtra(ReminderReceiver.EXTRA_TITLE, cancelledShift.name)
                .putExtra(ReminderReceiver.EXTRA_TEXT, "14:00")
                .putExtra(ReminderReceiver.EXTRA_ID, 9201)
                .putExtra(ReminderReceiver.EXTRA_COURSE_ID, cancelledShift.id)
                .putExtra(ReminderReceiver.EXTRA_COURSE_DATE, monday.toString())
                .putExtra(ReminderReceiver.EXTRA_COURSE_START_PERIOD, 5)
                .putExtra(ReminderReceiver.EXTRA_COURSE_END_PERIOD, 6)
                .putExtra(ReminderReceiver.EXTRA_IMPORTANT, true),
        )
        assertNull("cancelled shift must not post notification", shadowOf(nm).getNotification(9201))

        // 2. 已调班的旧时间槽：必须拦截
        receiver.onReceive(
            app,
            Intent(app, ReminderReceiver::class.java)
                .putExtra(ReminderReceiver.EXTRA_TITLE, movedShift.name)
                .putExtra(ReminderReceiver.EXTRA_TEXT, "10:25")
                .putExtra(ReminderReceiver.EXTRA_ID, 9202)
                .putExtra(ReminderReceiver.EXTRA_COURSE_ID, movedShift.id)
                .putExtra(ReminderReceiver.EXTRA_COURSE_DATE, monday.toString())
                .putExtra(ReminderReceiver.EXTRA_COURSE_START_PERIOD, 3)
                .putExtra(ReminderReceiver.EXTRA_COURSE_END_PERIOD, 4)
                .putExtra(ReminderReceiver.EXTRA_IMPORTANT, true),
        )
        assertNull("rescheduled shift old slot must not post notification", shadowOf(nm).getNotification(9202))

        // 3. 已删除/不存在的排班：必须拦截
        receiver.onReceive(
            app,
            Intent(app, ReminderReceiver::class.java)
                .putExtra(ReminderReceiver.EXTRA_TITLE, "已删排班")
                .putExtra(ReminderReceiver.EXTRA_TEXT, "14:00")
                .putExtra(ReminderReceiver.EXTRA_ID, 9203)
                .putExtra(ReminderReceiver.EXTRA_COURSE_ID, "c-shift-deleted")
                .putExtra(ReminderReceiver.EXTRA_COURSE_DATE, monday.toString())
                .putExtra(ReminderReceiver.EXTRA_COURSE_START_PERIOD, 5)
                .putExtra(ReminderReceiver.EXTRA_COURSE_END_PERIOD, 6)
                .putExtra(ReminderReceiver.EXTRA_IMPORTANT, true),
        )
        assertNull("deleted shift must not post notification", shadowOf(nm).getNotification(9203))

        // 4. 仍在生效的排班：正常弹出
        receiver.onReceive(
            app,
            Intent(app, ReminderReceiver::class.java)
                .putExtra(ReminderReceiver.EXTRA_TITLE, activeShift.name)
                .putExtra(ReminderReceiver.EXTRA_TEXT, "08:00")
                .putExtra(ReminderReceiver.EXTRA_ID, 9204)
                .putExtra(ReminderReceiver.EXTRA_COURSE_ID, activeShift.id)
                .putExtra(ReminderReceiver.EXTRA_COURSE_DATE, monday.toString())
                .putExtra(ReminderReceiver.EXTRA_COURSE_START_PERIOD, 1)
                .putExtra(ReminderReceiver.EXTRA_COURSE_END_PERIOD, 2)
                .putExtra(ReminderReceiver.EXTRA_IMPORTANT, true),
        )
        assertNotNull("active shift must post notification", shadowOf(nm).getNotification(9204))
    }

    @Test
    fun showSmsCaptureCreatesImportantScheduleAndDeduplicates() {
        app.settings.update { it.copy(showSmsEnabled = true) }

        val sample = "【秀动】演出将于12-25 20:30开演，进入票夹查看门票：https://t.showstart.com/L/1HgzVO"
        val added1 = runBlocking { ParcelCapture.ingest(app, sample) }
        val added2 = runBlocking { ParcelCapture.ingest(app, sample) }
        assertTrue(added1)
        assertFalse(added2)

        val showTasks =
            app.repo.snapshot.value
                .live()
                .tasks
                .filter { it.isShow }
        assertEquals(1, showTasks.size)
        val task = showTasks.single()
        assertEquals("秀动演出", task.title)
        assertNotNull(task.blockStart)
        assertEquals(20, task.blockStart!!.hour)
        assertEquals(30, task.blockStart!!.minute)
        assertEquals(ShowTasks.DEFAULT_DURATION_MINUTES, task.blockMinutes)
        assertEquals(listOf(90, 180, 1440), task.effectiveRemindMinutes)
        assertTrue(task.remindPersistent)
        assertTrue(task.isImportant)
        assertEquals(3, task.priority)
        assertEquals("https://t.showstart.com/L/1HgzVO", task.extra["ticketUrl"])
    }

    @Test
    fun showScheduleGeneratesImportantPersistentRemindersAtOneDayThreeHoursAndNinetyMinutes() {
        val now = LocalDateTime.of(2026, 12, 23, 10, 0)
        val info =
            ShowParser.parse(
                "【秀动】演出将于12-25 20:30开演，进入票夹查看门票：https://t.showstart.com/L/1HgzVO",
                now,
            )!!
        val task = ShowTasks.build(app, info)
        val snap = Snapshot(tasks = listOf(task))
        val st = Settings(showSmsEnabled = true, remindTask = false, remindEvent = false)
        val days = Agenda.range(snap, now.toLocalDate(), now.toLocalDate().plusDays(4), st.defaultBlockMinutes, includeDoneTasks = false)

        val reminders = ReminderScheduler.compute(app, days, snap, st, now).filter { it.taskId == task.id }
        assertEquals(3, reminders.size)
        assertEquals(
            listOf(
                info.start.minusMinutes(1440),
                info.start.minusMinutes(180),
                info.start.minusMinutes(90),
            ),
            reminders.map { it.triggerAt },
        )
        assertTrue(reminders.all { it.important && it.persistent })
    }

    @Test
    fun shouldDismissOnVolumeChangeMatchesVolumeDownRules() {
        assertTrue(
            ReminderAlertService.shouldDismissOnVolumeChange(
                streamType = AudioManager.STREAM_ALARM,
                newVolume = 3,
                prevVolume = 4,
                minVolume = 1,
                audioPlaying = true,
            ),
        )
        assertTrue(
            ReminderAlertService.shouldDismissOnVolumeChange(
                streamType = AudioManager.STREAM_ALARM,
                newVolume = 1,
                prevVolume = 1,
                minVolume = 1,
                audioPlaying = true,
            ),
        )
        assertFalse(
            ReminderAlertService.shouldDismissOnVolumeChange(
                streamType = AudioManager.STREAM_ALARM,
                newVolume = 5,
                prevVolume = 4,
                minVolume = 1,
                audioPlaying = true,
            ),
        )
        assertTrue(
            ReminderAlertService.shouldDismissOnVolumeChange(
                streamType = AudioManager.STREAM_MUSIC,
                newVolume = 4,
                prevVolume = 5,
                minVolume = 0,
                audioPlaying = true,
            ),
        )
        assertTrue(
            ReminderAlertService.shouldDismissOnVolumeChange(
                streamType = AudioManager.STREAM_RING,
                newVolume = 2,
                prevVolume = 3,
                minVolume = 0,
                audioPlaying = false,
            ),
        )
        assertTrue(
            ReminderAlertService.shouldDismissOnVolumeChange(
                streamType = AudioManager.STREAM_RING,
                newVolume = 3,
                prevVolume = 4,
                minVolume = 0,
                audioPlaying = true,
            ),
        )
        assertTrue(
            ReminderAlertService.shouldDismissOnVolumeChange(
                streamType = AudioManager.STREAM_NOTIFICATION,
                newVolume = 3,
                prevVolume = 4,
                minVolume = 0,
                audioPlaying = true,
            ),
        )
    }

    @Test
    fun volumeDismissWatcherDetectsContentObserverDecreaseAndRestoresVolume() {
        val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.setStreamVolume(AudioManager.STREAM_ALARM, 5, 0)
        var triggerCount = 0
        val watcher =
            VolumeDismissWatcher(
                context = app,
                isAudioPlaying = { true },
                onVolumeDown = {
                    triggerCount++
                    true
                },
            )
        watcher.start()

        // 模拟部分 ROM 拦截 VOLUME_CHANGED_ACTION，仅通过 ContentObserver 检测到音量下降并自动还原
        am.setStreamVolume(AudioManager.STREAM_ALARM, 4, 0)
        watcher.checkObservedVolumes()
        assertEquals(1, triggerCount)
        assertEquals(5, am.getStreamVolume(AudioManager.STREAM_ALARM))

        // 音量未变化（例如亮度等其他设置触发 onChange）不应误触发
        watcher.checkObservedVolumes()
        assertEquals(1, triggerCount)

        // 广播缺少 EXTRA_PREV_VOLUME_STREAM_VALUE 时回退到缓存快照并还原音量
        app.sendBroadcast(
            Intent(ReminderAlertService.ACTION_VOLUME_CHANGED)
                .putExtra(ReminderAlertService.EXTRA_VOLUME_STREAM_TYPE, AudioManager.STREAM_ALARM)
                .putExtra(ReminderAlertService.EXTRA_VOLUME_STREAM_VALUE, 3),
        )
        shadowOf(app.mainLooper).idle()
        assertEquals(2, triggerCount)
        assertEquals(5, am.getStreamVolume(AudioManager.STREAM_ALARM))

        // 音量上升不触发
        app.sendBroadcast(
            Intent(ReminderAlertService.ACTION_VOLUME_CHANGED)
                .putExtra(ReminderAlertService.EXTRA_VOLUME_STREAM_TYPE, AudioManager.STREAM_ALARM)
                .putExtra(ReminderAlertService.EXTRA_VOLUME_STREAM_VALUE, 6),
        )
        shadowOf(app.mainLooper).idle()
        assertEquals(2, triggerCount)

        watcher.stop()
    }

    @Test
    fun isDismissKeyCodeAcceptsVolumeDownAndMediaPauseKeys() {
        assertTrue(Notifications.isDismissKeyCode(android.view.KeyEvent.KEYCODE_VOLUME_DOWN))
        assertTrue(Notifications.isDismissKeyCode(android.view.KeyEvent.KEYCODE_MEDIA_PAUSE))
        assertTrue(Notifications.isDismissKeyCode(android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        assertTrue(Notifications.isDismissKeyCode(android.view.KeyEvent.KEYCODE_MEDIA_STOP))
        assertTrue(Notifications.isDismissKeyCode(android.view.KeyEvent.KEYCODE_HEADSETHOOK))
        assertFalse(Notifications.isDismissKeyCode(android.view.KeyEvent.KEYCODE_VOLUME_UP))
        assertFalse(Notifications.isDismissKeyCode(android.view.KeyEvent.KEYCODE_BACK))
    }

    @Test
    fun volumeDownBroadcastDismissesActiveReminderAlertAndIgnoresVolumeUp() {
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.setStreamVolume(AudioManager.STREAM_ALARM, 5, 0)
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Notifications.ensureChannels(app)
        val serviceIntent =
            Intent(app, ReminderAlertService::class.java)
                .setAction(ReminderAlertService.ACTION_START)
                .putExtra(ReminderReceiver.EXTRA_ID, 888)
                .putExtra(ReminderReceiver.EXTRA_TITLE, "闹钟提醒")
                .putExtra(ReminderReceiver.EXTRA_TEXT, "测试")
        val controller = Robolectric.buildService(ReminderAlertService::class.java, serviceIntent).create().startCommand(0, 0)
        assertEquals(888, ReminderAlertService.activeNotifId)

        // 音量加不关闭提醒
        app.sendBroadcast(
            Intent(ReminderAlertService.ACTION_VOLUME_CHANGED)
                .putExtra(ReminderAlertService.EXTRA_VOLUME_STREAM_TYPE, AudioManager.STREAM_ALARM)
                .putExtra(ReminderAlertService.EXTRA_PREV_VOLUME_STREAM_VALUE, 5)
                .putExtra(ReminderAlertService.EXTRA_VOLUME_STREAM_VALUE, 6),
        )
        shadowOf(app.mainLooper).idle()
        assertEquals(888, ReminderAlertService.activeNotifId)

        // 音量减快速关闭提醒、清除通知并还原音量
        app.sendBroadcast(
            Intent(ReminderAlertService.ACTION_VOLUME_CHANGED)
                .putExtra(ReminderAlertService.EXTRA_VOLUME_STREAM_TYPE, AudioManager.STREAM_ALARM)
                .putExtra(ReminderAlertService.EXTRA_PREV_VOLUME_STREAM_VALUE, 5)
                .putExtra(ReminderAlertService.EXTRA_VOLUME_STREAM_VALUE, 4),
        )
        shadowOf(app.mainLooper).idle()
        assertEquals(0, ReminderAlertService.activeNotifId)
        assertNull(shadowOf(nm).getNotification(888))
        assertEquals(5, am.getStreamVolume(AudioManager.STREAM_ALARM))
        controller.destroy()
    }

    @Test
    @Config(
        sdk = [35],
        application = SmokeTestApp::class,
        shadows = [CountingNotificationManagerShadow::class, CountingPendingIntentShadow::class],
    )
    fun coldStartWith500HistoricalClosedTasksSkipsInactiveCancellations() {
        val now = LocalDateTime.of(2026, 12, 1, 9, 0, 0)
        val historicalClosed =
            (1..500).map { i ->
                when (i % 3) {
                    0 -> Task(id = "hist-done-$i", title = "已完成 $i", done = true, remindPersistent = true)
                    1 -> Task(id = "hist-drop-$i", title = "已放弃 $i", done = true, dropped = true, remindPersistent = true)
                    else -> Task(id = "hist-del-$i", title = "已删除 $i", deletedAt = 1000L + i, remindPersistent = true)
                }
            }
        val snap = Snapshot(tasks = historicalClosed)
        val scheduler = ReminderScheduler(app)

        CountingNotificationManagerShadow.reset()
        CountingPendingIntentShadow.reset()

        runBlocking {
            scheduler.reschedule(snap, Settings(), now)
        }

        assertEquals(1, CountingNotificationManagerShadow.activeNotificationsCalls)
        assertEquals(0, CountingNotificationManagerShadow.cancelCalls)
        assertEquals(0, CountingPendingIntentShadow.snoozeNoCreateCalls)
    }

    @Test
    @Config(
        sdk = [35],
        application = SmokeTestApp::class,
        shadows = [CountingNotificationManagerShadow::class, CountingPendingIntentShadow::class],
    )
    fun coldStartCancelsActiveClosedNotificationAndSnoozeAndMidSessionStopsImmediately() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Notifications.ensureChannels(app)
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val now = LocalDateTime.of(2026, 12, 1, 9, 0, 0)

        val historicalClosed =
            (1..500).map { i ->
                Task(id = "hist-$i", title = "历史待办 $i", done = true, remindPersistent = true)
            }
        val closedWithNotif = Task(id = "closed-with-notif", title = "残留通知", done = true, remindPersistent = true)
        val closedWithSnooze = Task(id = "closed-with-snooze", title = "残留稍后", done = true, remindPersistent = false)
        val openPersistent =
            Task(
                id = "open-persistent",
                title = "进行中持续提醒",
                due = now.minusMinutes(5),
                dueHasTime = true,
                remindMinutes = 0,
                remindPersistent = true,
            )

        // 模拟冷启动前已存在的残留通知与已持久化的稍后提醒闹钟
        val staleNotifId = ReminderScheduler.persistentNotifId(closedWithNotif.id, false)
        Notifications.post(
            ctx = app,
            id = staleNotifId,
            channel = Notifications.CHANNEL_REMINDER,
            title = closedWithNotif.title,
            text = "待办到时间了",
            taskId = closedWithNotif.id,
        )
        assertNotNull(shadowOf(nm).getNotification(staleNotifId))

        SnoozePlanner.scheduleSnooze(
            ctx = app,
            taskId = closedWithSnooze.id,
            notifId = 0,
            title = closedWithSnooze.title,
            text = "待办到时间了",
            persistent = false,
            important = false,
            triggerAt = now.plusMinutes(30),
        )
        assertTrue(closedWithSnooze.id in SnoozePlanner.activeSnoozeTaskIds(app))

        val snap1 = Snapshot(tasks = historicalClosed + listOf(closedWithNotif, closedWithSnooze, openPersistent))
        val scheduler = ReminderScheduler(app)

        CountingNotificationManagerShadow.reset()
        CountingPendingIntentShadow.reset()

        runBlocking {
            scheduler.reschedule(snap1, Settings(), now)
        }

        // 冷启动仅查询 1 次 activeNotifications，仅取消 1 条活跃通知与 1 条持久化稍后闹钟
        assertEquals(1, CountingNotificationManagerShadow.activeNotificationsCalls)
        assertEquals(1, CountingNotificationManagerShadow.cancelCalls)
        assertEquals(1, CountingPendingIntentShadow.snoozeNoCreateCalls)
        assertNull(shadowOf(nm).getNotification(staleNotifId))
        assertFalse(closedWithSnooze.id in SnoozePlanner.activeSnoozeTaskIds(app))
        val closedSnoozeIntent =
            Intent(app, ReminderReceiver::class.java).setData(Uri.parse("goke://snooze/${Uri.encode(closedWithSnooze.id)}"))
        assertNull(
            PendingIntent.getBroadcast(
                app,
                closedWithSnooze.id.hashCode(),
                closedSnoozeIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
            ),
        )

        // 会话中：进行中的待办触发通知并安排稍后提醒，随后被标记完成，必须立刻停掉通知与稍后闹钟且不重查 activeNotifications
        val openNotifId = ReminderScheduler.persistentNotifId(openPersistent.id, false)
        Notifications.post(
            ctx = app,
            id = openNotifId,
            channel = Notifications.CHANNEL_REMINDER,
            title = openPersistent.title,
            text = "待办到时间了",
            taskId = openPersistent.id,
        )
        SnoozePlanner.scheduleSnooze(
            ctx = app,
            taskId = openPersistent.id,
            notifId = 0,
            title = openPersistent.title,
            text = "待办到时间了",
            persistent = true,
            important = false,
            triggerAt = now.plusMinutes(20),
        )

        CountingNotificationManagerShadow.reset()
        CountingPendingIntentShadow.reset()

        val snap2 = Snapshot(tasks = historicalClosed + listOf(closedWithNotif, closedWithSnooze, openPersistent.copy(done = true)))
        runBlocking {
            scheduler.reschedule(snap2, Settings(), now)
        }

        assertEquals(0, CountingNotificationManagerShadow.activeNotificationsCalls)
        assertEquals(2, CountingNotificationManagerShadow.cancelCalls)
        assertEquals(1, CountingPendingIntentShadow.snoozeNoCreateCalls)
        assertNull(shadowOf(nm).getNotification(openNotifId))
        assertFalse(openPersistent.id in SnoozePlanner.activeSnoozeTaskIds(app))
        val openSnoozeIntent =
            Intent(app, ReminderReceiver::class.java).setData(Uri.parse("goke://snooze/${Uri.encode(openPersistent.id)}"))
        assertNull(
            PendingIntent.getBroadcast(
                app,
                openPersistent.id.hashCode(),
                openSnoozeIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
            ),
        )
    }

    @Test
    @Config(
        sdk = [35],
        application = SmokeTestApp::class,
        shadows = [CountingNotificationManagerShadow::class],
    )
    fun coldStartFallsBackToCancellingWhenActiveNotificationsThrows() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Notifications.ensureChannels(app)
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val now = LocalDateTime.of(2026, 12, 1, 9, 0, 0)

        val closedTask = Task(id = "closed-fallback", title = "回退清理", done = true, remindPersistent = true)
        val notifId = ReminderScheduler.persistentNotifId(closedTask.id, false)
        Notifications.post(
            ctx = app,
            id = notifId,
            channel = Notifications.CHANNEL_REMINDER,
            title = closedTask.title,
            text = "待办到时间了",
            taskId = closedTask.id,
        )
        assertNotNull(shadowOf(nm).getNotification(notifId))

        CountingNotificationManagerShadow.reset()
        CountingNotificationManagerShadow.throwOnActiveNotifications = true

        val scheduler = ReminderScheduler(app)
        runBlocking {
            scheduler.reschedule(Snapshot(tasks = listOf(closedTask)), Settings(), now)
        }

        assertEquals(1, CountingNotificationManagerShadow.activeNotificationsCalls)
        assertEquals(2, CountingNotificationManagerShadow.cancelCalls)
        assertNull(shadowOf(nm).getNotification(notifId))
    }

    @Implements(NotificationManager::class)
    class CountingNotificationManagerShadow : ShadowNotificationManager() {
        @Implementation
        override fun cancel(
            tag: String?,
            id: Int,
        ) {
            cancelCalls += 1
            super.cancel(tag, id)
        }

        @Implementation
        override fun getActiveNotifications(): Array<StatusBarNotification> {
            activeNotificationsCalls += 1
            if (throwOnActiveNotifications) {
                throw RuntimeException("simulated NotificationManager.getActiveNotifications failure")
            }
            return super.getActiveNotifications()
        }

        companion object {
            @JvmStatic
            var cancelCalls: Int = 0

            @JvmStatic
            var activeNotificationsCalls: Int = 0

            @JvmStatic
            var throwOnActiveNotifications: Boolean = false

            fun reset() {
                cancelCalls = 0
                activeNotificationsCalls = 0
                throwOnActiveNotifications = false
            }
        }
    }

    @Test
    fun volumeDownBroadcastDismissesCourseExamAndDigestRemindersAndKeepsOtherChannels() {
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Notifications.ensureChannels(app)
        Notifications.resetAlertCooldownForTest()
        Notifications.resetVolumeDismissForTest(app)

        // 其他渠道通知（如取件码通知）不应被音量加误关
        Notifications.post(
            ctx = app,
            id = 9100,
            channel = Notifications.CHANNEL_PARCEL,
            title = "取件码 1-2-3456",
            text = "菜鸟驿站",
        )
        Notifications.post(
            ctx = app,
            id = 9101,
            channel = Notifications.CHANNEL_REMINDER,
            title = "高等数学",
            text = "08:30 · A101",
            courseId = "c-math",
        )
        Notifications.post(
            ctx = app,
            id = 9102,
            channel = Notifications.CHANNEL_EXAM,
            title = "考试：线性代数",
            text = "14:00 · B202",
            important = true,
        )
        Notifications.post(
            ctx = app,
            id = 9103,
            channel = Notifications.CHANNEL_DIGEST,
            title = "今日安排",
            text = "3 节课 · 2 待办",
        )
        assertNotNull(shadowOf(nm).getNotification(9100))
        assertNotNull(shadowOf(nm).getNotification(9101))
        assertNotNull(shadowOf(nm).getNotification(9102))
        assertNotNull(shadowOf(nm).getNotification(9103))

        // 音量加不关闭提醒
        app.sendBroadcast(
            Intent(ReminderAlertService.ACTION_VOLUME_CHANGED)
                .putExtra(ReminderAlertService.EXTRA_VOLUME_STREAM_TYPE, AudioManager.STREAM_RING)
                .putExtra(ReminderAlertService.EXTRA_PREV_VOLUME_STREAM_VALUE, 4)
                .putExtra(ReminderAlertService.EXTRA_VOLUME_STREAM_VALUE, 5),
        )
        shadowOf(app.mainLooper).idle()
        assertNotNull(shadowOf(nm).getNotification(9100))
        assertNotNull(shadowOf(nm).getNotification(9101))
        assertNotNull(shadowOf(nm).getNotification(9102))
        assertNotNull(shadowOf(nm).getNotification(9103))

        // 音量减关闭所有活跃提醒，但保留其他渠道通知
        app.sendBroadcast(
            Intent(ReminderAlertService.ACTION_VOLUME_CHANGED)
                .putExtra(ReminderAlertService.EXTRA_VOLUME_STREAM_TYPE, AudioManager.STREAM_RING)
                .putExtra(ReminderAlertService.EXTRA_PREV_VOLUME_STREAM_VALUE, 5)
                .putExtra(ReminderAlertService.EXTRA_VOLUME_STREAM_VALUE, 4),
        )
        shadowOf(app.mainLooper).idle()
        assertNull(shadowOf(nm).getNotification(9101))
        assertNull(shadowOf(nm).getNotification(9102))
        assertNull(shadowOf(nm).getNotification(9103))
        assertNotNull(shadowOf(nm).getNotification(9100))

        // 无活跃提醒时返回 false，避免吞掉正常音量减按键
        assertFalse(Notifications.dismissActiveReminders(app))
        Notifications.resetVolumeDismissForTest(app)
    }

    @Test
    fun dismissActiveRemindersReturnsTrueForCourseReminderAndFalseWhenEmpty() {
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Notifications.ensureChannels(app)
        Notifications.resetAlertCooldownForTest()
        Notifications.resetVolumeDismissForTest(app)

        assertFalse(Notifications.dismissActiveReminders(app))

        Notifications.post(
            ctx = app,
            id = 9201,
            channel = Notifications.CHANNEL_REMINDER,
            title = "大学物理",
            text = "10:00 · C303",
            courseId = "c-phys",
        )
        assertNotNull(shadowOf(nm).getNotification(9201))
        assertTrue(Notifications.dismissActiveReminders(app))
        assertNull(shadowOf(nm).getNotification(9201))
        assertFalse(Notifications.dismissActiveReminders(app))
    }

    @Test
    fun customPerCourseReminderOffsetsFireWhenGlobalTogglesAreOff() {
        val now =
            LocalDateTime
                .now()
                .withHour(8)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
        val sem = app.repo.snapshot.value.currentSemester!!
        val monday = now.toLocalDate().with(DayOfWeek.MONDAY)
        val sem2 = sem.copy(week1Monday = monday)
        val normalCustom =
            Course(
                id = "c-custom-normal",
                semesterId = sem.id,
                name = "数据结构",
                room = "教1-101",
                dayOfWeek = now.dayOfWeek.value,
                startPeriod = 5,
                endPeriod = 6,
                weeks = setOf(1),
                remindMinutes = 0,
                remindMinutesList = listOf(10),
                remindPersistent = true,
            )
        val examCustom =
            Course(
                id = "c-custom-exam",
                semesterId = sem.id,
                name = "编译原理",
                room = "教2-202",
                dayOfWeek = now.dayOfWeek.value,
                startPeriod = 5,
                endPeriod = 6,
                weeks = setOf(1),
                kind = EventKind.EXAM,
                remindMinutesList = listOf(45),
                remindPersistent = true,
            )
        val shiftCustom =
            Course(
                id = "c-custom-shift",
                semesterId = sem.id,
                name = "图书馆值班",
                room = "图书馆二楼",
                dayOfWeek = now.dayOfWeek.value,
                startPeriod = 5,
                endPeriod = 6,
                weeks = setOf(1),
                kind = EventKind.SHIFT,
                remindMinutesList = listOf(20),
                remindPersistent = true,
            )
        runBlocking {
            app.repo.commit(
                Edits.saveAll(
                    app.repo.snapshot.value,
                    listOf(sem2, normalCustom, examCustom, shiftCustom),
                    "seed custom per-course reminders",
                    1L,
                ),
            )
        }

        val snap = app.repo.snapshot.value
        val st =
            app.settings.value.copy(
                remindCourse = false,
                remindExam = false,
                examRemindPersistent = false,
            )
        val reminders = ReminderScheduler.compute(app, snap, st, now)
        val period5Start = sem2.periods.first { it.index == 5 }.start
        val courseStart = now.toLocalDate().atTime(period5Start)

        val normalReminders = reminders.filter { it.courseId == normalCustom.id }
        assertEquals(
            listOf(courseStart.minusMinutes(10), courseStart),
            normalReminders.map { it.triggerAt },
        )
        assertTrue(normalReminders.all { it.persistent })
        assertTrue(normalReminders.none { it.important })

        val examReminders = reminders.filter { it.courseId == examCustom.id }
        assertEquals(listOf(courseStart.minusMinutes(45)), examReminders.map { it.triggerAt })
        assertTrue(examReminders.all { it.persistent })
        assertTrue(examReminders.all { it.important })

        val shiftReminders = reminders.filter { it.courseId == shiftCustom.id }
        assertEquals(listOf(courseStart.minusMinutes(20)), shiftReminders.map { it.triggerAt })
        assertTrue(shiftReminders.all { it.persistent })
        assertTrue(shiftReminders.all { it.important })
    }

    @Test
    fun coursesWithoutCustomOffsetsFollowGlobalReminderTogglesAndDefaults() {
        val now =
            LocalDateTime
                .now()
                .withHour(8)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
        val sem = app.repo.snapshot.value.currentSemester!!
        val monday = now.toLocalDate().with(DayOfWeek.MONDAY)
        val sem2 = sem.copy(week1Monday = monday)
        val normalDefault =
            Course(
                id = "c-default-normal",
                semesterId = sem.id,
                name = "高等数学",
                dayOfWeek = now.dayOfWeek.value,
                startPeriod = 5,
                endPeriod = 6,
                weeks = setOf(1),
            )
        val examDefault =
            Course(
                id = "c-default-exam",
                semesterId = sem.id,
                name = "线性代数",
                dayOfWeek = now.dayOfWeek.value,
                startPeriod = 5,
                endPeriod = 6,
                weeks = setOf(1),
                kind = EventKind.EXAM,
            )
        val shiftDefault =
            Course(
                id = "c-default-shift",
                semesterId = sem.id,
                name = "实验室值班",
                dayOfWeek = now.dayOfWeek.value,
                startPeriod = 5,
                endPeriod = 6,
                weeks = setOf(1),
                kind = EventKind.SHIFT,
            )
        runBlocking {
            app.repo.commit(
                Edits.saveAll(
                    app.repo.snapshot.value,
                    listOf(sem2, normalDefault, examDefault, shiftDefault),
                    "seed default courses",
                    1L,
                ),
            )
        }

        val snap = app.repo.snapshot.value
        val allOff =
            app.settings.value.copy(
                remindCourse = false,
                remindExam = false,
            )
        val offReminders = ReminderScheduler.compute(app, snap, allOff, now)
        assertTrue(offReminders.none { it.courseId == normalDefault.id })
        assertTrue(offReminders.none { it.courseId == examDefault.id })
        assertTrue(offReminders.none { it.courseId == shiftDefault.id })

        val allOn =
            app.settings.value.copy(
                remindCourse = true,
                courseRemindMinutesList = listOf(15, 30),
                remindExam = true,
                examRemindMinutesList = listOf(60),
            )
        val onReminders = ReminderScheduler.compute(app, snap, allOn, now)
        val period5Start = sem2.periods.first { it.index == 5 }.start
        val courseStart = now.toLocalDate().atTime(period5Start)

        assertEquals(
            listOf(courseStart.minusMinutes(30), courseStart.minusMinutes(15)),
            onReminders.filter { it.courseId == normalDefault.id }.map { it.triggerAt },
        )
        assertEquals(
            listOf(courseStart.minusMinutes(60)),
            onReminders.filter { it.courseId == examDefault.id }.map { it.triggerAt },
        )
        assertEquals(
            listOf(courseStart.minusMinutes(30), courseStart.minusMinutes(15)),
            onReminders.filter { it.courseId == shiftDefault.id }.map { it.triggerAt },
        )
    }

    @Test
    fun dueBeforeNextClassTaskUsesCourseDefaultRemindMinutesAtClassStart() {
        val now =
            LocalDateTime
                .now()
                .withHour(8)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
        val sem = app.repo.snapshot.value.currentSemester!!
        val monday = now.toLocalDate().with(DayOfWeek.MONDAY)
        val sem2 = sem.copy(week1Monday = monday)
        val course =
            Course(
                id = "c-task-default-remind",
                semesterId = sem.id,
                name = "助管值班",
                dayOfWeek = now.dayOfWeek.value,
                startPeriod = 5,
                endPeriod = 6,
                weeks = setOf(1),
            )
        val linkedTask =
            Task(
                id = "t-before-class-default-remind",
                title = "快递",
                courseId = course.id,
                dueBeforeNextClass = true,
            )
        val customTask =
            Task(
                id = "t-before-class-custom-remind",
                title = "带材料",
                courseId = course.id,
                dueBeforeNextClass = true,
                remindMinutes = 30,
                remindMinutesList = listOf(30),
            )
        val disabledTask =
            Task(
                id = "t-before-class-disabled-remind",
                title = "不用提醒",
                courseId = course.id,
                dueBeforeNextClass = true,
                extra = mapOf(Task.EXTRA_REMIND_DISABLED to "true"),
            )
        runBlocking {
            app.repo.commit(
                Edits.saveAll(
                    app.repo.snapshot.value,
                    listOf(sem2, course, linkedTask, customTask, disabledTask),
                    "seed course-linked tasks",
                    1L,
                ),
            )
        }

        val snap = app.repo.snapshot.value
        val st =
            app.settings.value.copy(
                remindCourse = false,
                remindTask = true,
                courseRemindMinutes = 15,
                courseRemindMinutesList = listOf(15),
            )
        val reminders = ReminderScheduler.compute(app, snap, st, now)
        val period5Start = sem2.periods.first { it.index == 5 }.start
        val courseStart = now.toLocalDate().atTime(period5Start)

        assertEquals(
            listOf(courseStart.minusMinutes(15)),
            reminders.filter { it.taskId == linkedTask.id }.map { it.triggerAt },
        )
        assertEquals(
            listOf(courseStart.minusMinutes(30)),
            reminders.filter { it.taskId == customTask.id }.map { it.triggerAt },
        )
        assertTrue(reminders.none { it.taskId == disabledTask.id })
    }

    @Test
    fun reminderAlertMediaButtonExtractionHandlesValidMissingAndMalformedExtras() {
        val dismissKey = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_HEADSETHOOK)
        val dismissIntent = Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, dismissKey)
        assertEquals(dismissKey, ReminderAlertService.extractMediaButtonKeyEvent(dismissIntent))
        assertTrue(ReminderAlertService.shouldDismissOnMediaButtonEvent(dismissIntent))

        val missingExtraIntent = Intent(Intent.ACTION_MEDIA_BUTTON)
        assertNull(ReminderAlertService.extractMediaButtonKeyEvent(missingExtraIntent))
        assertFalse(ReminderAlertService.shouldDismissOnMediaButtonEvent(missingExtraIntent))

        val wrongTypeIntent = Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, "not-a-key-event")
        assertNull(ReminderAlertService.extractMediaButtonKeyEvent(wrongTypeIntent))
        assertFalse(ReminderAlertService.shouldDismissOnMediaButtonEvent(wrongTypeIntent))

        val keyUpIntent = Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_HEADSETHOOK))
        assertFalse(ReminderAlertService.shouldDismissOnMediaButtonEvent(keyUpIntent))

        val nonDismissIntent = Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP))
        assertFalse(ReminderAlertService.shouldDismissOnMediaButtonEvent(nonDismissIntent))
    }

    @Implements(TileService::class)
    class CapturingTileServiceShadow {
        companion object {
            var lastPendingIntent: PendingIntent? = null

            fun reset() {
                lastPendingIntent = null
            }
        }

        @Implementation
        fun startActivityAndCollapse(pendingIntent: PendingIntent) {
            lastPendingIntent = pendingIntent
        }
    }

    @Test
    @Config(
        sdk = [35],
        application = SmokeTestApp::class,
        shadows = [CapturingTileServiceShadow::class],
    )
    fun addTaskTileServiceOnClickLaunchesAddTaskDeepLinkWithImmutablePendingIntent() {
        CapturingTileServiceShadow.reset()
        val tileService = Robolectric.buildService(AddTaskTileService::class.java).create().get()

        tileService.onClick()

        val pi = CapturingTileServiceShadow.lastPendingIntent
        assertNotNull(pi)
        val shadowPi = shadowOf(pi!!)
        assertTrue((shadowPi.flags and PendingIntent.FLAG_IMMUTABLE) != 0)
        assertTrue((shadowPi.flags and PendingIntent.FLAG_UPDATE_CURRENT) != 0)
        val savedIntent = shadowPi.savedIntent
        assertEquals(Intent.ACTION_VIEW, savedIntent.action)
        assertEquals(DeepLinks.addUri(), savedIntent.data)
        assertEquals(MainActivity::class.java.name, savedIntent.component?.className)
        assertTrue((savedIntent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
    }

    @Test
    fun insistentReminderInDndOrSilentSkipsAlertServiceAndPostsSilentDismissibleCard() {
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(nm).setNotificationPolicyAccessGranted(true)
        Notifications.ensureChannels(app)
        Notifications.resetAlertCooldownForTest()
        Notifications.resetVolumeDismissForTest(app)

        runBlocking {
            app.repo.commit(
                Edits.saveAll(
                    app.repo.snapshot.value,
                    listOf(Task(id = "t-muted-insistent", title = "静音持续提醒", remindPersistent = true)),
                    "seed muted insistent task",
                    1L,
                ),
            )
        }

        val scenarios =
            listOf(
                Triple(NotificationManager.INTERRUPTION_FILTER_NONE, AudioManager.RINGER_MODE_NORMAL, 9301),
                Triple(NotificationManager.INTERRUPTION_FILTER_PRIORITY, AudioManager.RINGER_MODE_NORMAL, 9302),
                Triple(NotificationManager.INTERRUPTION_FILTER_ALL, AudioManager.RINGER_MODE_SILENT, 9303),
            )
        try {
            for ((filter, ringerMode, notifId) in scenarios) {
                nm.setInterruptionFilter(filter)
                am.ringerMode = ringerMode
                Notifications.resetVolumeDismissForTest(app)

                ReminderReceiver().onReceive(
                    app,
                    Intent(app, ReminderReceiver::class.java)
                        .putExtra(ReminderReceiver.EXTRA_TITLE, "静音持续提醒")
                        .putExtra(ReminderReceiver.EXTRA_TEXT, "待办到时间了")
                        .putExtra(ReminderReceiver.EXTRA_ID, notifId)
                        .putExtra(ReminderReceiver.EXTRA_TASK_ID, "t-muted-insistent")
                        .putExtra(ReminderReceiver.EXTRA_PERSISTENT, true)
                        .putExtra(ReminderReceiver.EXTRA_IMPORTANT, false),
                )

                assertNull("ReminderAlertService should not start when muted (filter=$filter, ringer=$ringerMode)", shadowOf(app).nextStartedService)
                assertEquals(0, ReminderAlertService.activeNotifId)

                val posted = shadowOf(nm).getNotification(notifId)
                assertNotNull(posted)
                assertEquals(Notifications.CHANNEL_REMINDER, posted!!.channelId)
                assertTrue((posted.flags and Notification.FLAG_INSISTENT) == 0)
                assertTrue((posted.flags and Notification.FLAG_ONGOING_EVENT) == 0)
                assertTrue((posted.flags and Notification.FLAG_AUTO_CANCEL) != 0)
                assertEquals(Notification.GROUP_ALERT_SUMMARY, posted.groupAlertBehavior)
                assertFalse(NotificationCompat.isGroupSummary(posted))
                assertTrue(posted.actions.any { it.title == app.getString(R.string.notif_action_done) })
                assertTrue(posted.actions.any { it.title == app.getString(R.string.notif_action_snooze) })
                assertFalse(posted.actions.any { it.title == app.getString(R.string.notif_action_stop) })

                val openIntent = shadowOf(posted.contentIntent).savedIntent
                assertEquals(WidgetOverlayActivity::class.java.name, openIntent.component?.className)
                assertEquals("t-muted-insistent", openIntent.getStringExtra(TodoWidgetProvider.EXTRA_TASK_ID))
                assertTrue(openIntent.getBooleanExtra(ReminderReceiver.EXTRA_PERSISTENT, false))

                val watcher = ReflectionHelpers.getField<VolumeDismissWatcher?>(Notifications, "volumeDismissWatcher")
                assertNull("VolumeDismissWatcher should not register for muted fallback card", watcher)
            }
        } finally {
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
            am.ringerMode = AudioManager.RINGER_MODE_NORMAL
            Notifications.resetVolumeDismissForTest(app)
        }
    }

    @Test
    fun insistentReminderInVibrateOrNormalStartsAlertService() {
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(nm).setNotificationPolicyAccessGranted(true)
        Notifications.ensureChannels(app)

        runBlocking {
            app.repo.commit(
                Edits.saveAll(
                    app.repo.snapshot.value,
                    listOf(Task(id = "t-active-insistent", title = "正常持续提醒", remindPersistent = true)),
                    "seed active insistent task",
                    1L,
                ),
            )
        }

        try {
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
            for (ringerMode in listOf(AudioManager.RINGER_MODE_VIBRATE, AudioManager.RINGER_MODE_NORMAL)) {
                am.ringerMode = ringerMode
                ReminderReceiver().onReceive(
                    app,
                    Intent(app, ReminderReceiver::class.java)
                        .putExtra(ReminderReceiver.EXTRA_TITLE, "正常持续提醒")
                        .putExtra(ReminderReceiver.EXTRA_TEXT, "待办到时间了")
                        .putExtra(ReminderReceiver.EXTRA_ID, 9310 + ringerMode)
                        .putExtra(ReminderReceiver.EXTRA_TASK_ID, "t-active-insistent")
                        .putExtra(ReminderReceiver.EXTRA_PERSISTENT, true)
                        .putExtra(ReminderReceiver.EXTRA_IMPORTANT, false),
                )

                val serviceIntent = shadowOf(app).nextStartedService
                assertNotNull("ReminderAlertService should start for ringerMode=$ringerMode", serviceIntent)
                assertEquals(ReminderAlertService::class.java.name, serviceIntent!!.component?.className)
                assertEquals(ReminderAlertService.ACTION_START, serviceIntent.action)
            }
        } finally {
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
            am.ringerMode = AudioManager.RINGER_MODE_NORMAL
        }
    }

    @Test
    fun reminderAlertServiceStopsEarlyWithoutWakeLockOrMediaSessionWhenMuted() {
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(nm).setNotificationPolicyAccessGranted(true)
        Notifications.ensureChannels(app)

        try {
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
            am.ringerMode = AudioManager.RINGER_MODE_NORMAL

            val serviceIntent =
                Intent(app, ReminderAlertService::class.java)
                    .setAction(ReminderAlertService.ACTION_START)
                    .putExtra(ReminderReceiver.EXTRA_ID, 9320)
                    .putExtra(ReminderReceiver.EXTRA_TITLE, "竞态静音提醒")
                    .putExtra(ReminderReceiver.EXTRA_TEXT, "勿扰模式下直接触发")
                    .putExtra(ReminderReceiver.EXTRA_TASK_ID, "t-race-muted")
            val controller = Robolectric.buildService(ReminderAlertService::class.java, serviceIntent).create().startCommand(0, 0)
            val service = controller.get()
            val shadowService = shadowOf(service)

            assertEquals(0, ReminderAlertService.activeNotifId)
            assertNull(ReflectionHelpers.getField<PowerManager.WakeLock?>(service, "wakeLock"))
            assertNull(ReflectionHelpers.getField<MediaSession?>(service, "mediaSession"))
            assertNull(ReflectionHelpers.getField<VolumeDismissWatcher?>(service, "volumeWatcher"))
            assertTrue(shadowService.isForegroundStopped)
            assertFalse(shadowService.notificationShouldRemoved)
            assertTrue(shadowService.isStoppedBySelf)

            val posted = shadowOf(nm).getNotification(9320)
            assertNotNull(posted)
            assertTrue((posted!!.flags and Notification.FLAG_INSISTENT) == 0)
            assertTrue((posted.flags and Notification.FLAG_ONGOING_EVENT) == 0)
            assertTrue((posted.flags and Notification.FLAG_AUTO_CANCEL) != 0)
            assertEquals(Notification.GROUP_ALERT_SUMMARY, posted.groupAlertBehavior)
            assertFalse(NotificationCompat.isGroupSummary(posted))

            controller.destroy()
            assertFalse(shadowService.notificationShouldRemoved)
        } finally {
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
            am.ringerMode = AudioManager.RINGER_MODE_NORMAL
        }
    }
}
