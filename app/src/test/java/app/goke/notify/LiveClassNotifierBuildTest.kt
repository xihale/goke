package app.goke.notify

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Looper
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import app.goke.MainActivity
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.change.Edits
import app.goke.core.model.Course
import app.goke.core.model.PeriodTime
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class LiveClassNotifierBuildTest {
    @Before
    fun resetNotifierState() {
        LiveClassNotifier.resetPostedStateForTest()
    }

    @After
    fun cleanupNotifierState() {
        LiveClassNotifier.resetPostedStateForTest()
    }

    private fun sampleState(
        phase: LiveClassPhase,
        room: String = "A101",
        nextCourseName: String? = null,
        nextCourseRoom: String? = null,
        pendingTaskCount: Int = 0,
    ): LiveClassState {
        val day = LocalDate.of(2026, 3, 2)
        return LiveClassState(
            phase = phase,
            courseId = "c1",
            courseName = "高等数学",
            room = room,
            teacher = "林老师",
            startPeriod = 1,
            endPeriod = 2,
            start = LocalDateTime.of(day, LocalTime.of(8, 0)),
            end = LocalDateTime.of(day, LocalTime.of(9, 40)),
            isExam = false,
            remainingMinutes = if (phase == LiveClassPhase.IN_PROGRESS) 40 else 15,
            elapsedMinutes = if (phase == LiveClassPhase.IN_PROGRESS) 60 else 0,
            totalMinutes = 100,
            nextCourseName = nextCourseName,
            nextCourseRoom = nextCourseRoom,
            pendingTaskCount = pendingTaskCount,
        )
    }

    @Test
    fun buildPromotedNotificationUsesCleanTitleSubTextAndStyledProgress() {
        val ctx = ApplicationProvider.getApplicationContext<SmokeTestApp>()
        val zone = ZoneId.of("Asia/Shanghai")
        val state =
            sampleState(
                phase = LiveClassPhase.IN_PROGRESS,
                nextCourseName = "线性代数",
                nextCourseRoom = "B202",
            )
        val expectedTargetMillis =
            state.end
                .atZone(zone)
                .toInstant()
                .toEpochMilli()
        val notification =
            LiveClassNotifier.buildPromotedNotification(
                ctx = ctx,
                state = state,
                zoneId = zone,
            )

        assertNotNull(notification)
        assertTrue((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertTrue(notification.extras.getBoolean("android.requestPromotedOngoing"))
        val shortText = notification.extras.getString("android.shortCriticalText")
        assertEquals("剩40分", shortText)
        assertTrue(shortText!!.length <= 7)
        assertEquals(Notification.CATEGORY_PROGRESS, notification.category)
        assertEquals("高等数学", notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        assertEquals("下节：线性代数 · B202", notification.extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString())
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
        assertEquals(expectedTargetMillis, notification.`when`)
        assertNull(notification.extras.getString(OemIslandAdapter.EXTRA_MIUI_FOCUS_PARAM))
        assertEquals(
            "上课中 · A101 · 08:00–09:40",
            notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
        )
        assertEquals(ContextCompat.getColor(ctx, R.color.widget_accent), notification.color)
        assertEquals(60, notification.extras.getInt("android.progress"))
        @Suppress("DEPRECATION")
        assertNull(notification.contentView)
    }

    @Test
    fun buildPromotedNotificationUpcomingFormatsCleanBodyWithoutRoomWhenBlank() {
        val ctx = ApplicationProvider.getApplicationContext<SmokeTestApp>()
        val zone = ZoneId.of("Asia/Shanghai")
        val state = sampleState(phase = LiveClassPhase.UPCOMING, room = "")
        val expectedTargetMillis =
            state.start
                .atZone(zone)
                .toInstant()
                .toEpochMilli()
        val notification =
            LiveClassNotifier.buildPromotedNotification(
                ctx = ctx,
                state = state,
                zoneId = zone,
            )

        assertNotNull(notification)
        assertTrue(notification.extras.getBoolean("android.requestPromotedOngoing"))
        assertEquals("高等数学", notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        assertNull(notification.extras.getCharSequence(Notification.EXTRA_SUB_TEXT))
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
        assertEquals(expectedTargetMillis, notification.`when`)
        assertNull(notification.extras.getString(OemIslandAdapter.EXTRA_MIUI_FOCUS_PARAM))
        assertEquals(
            "即将上课 · 08:00",
            notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
        )
        assertEquals("15分后", notification.extras.getString("android.shortCriticalText"))
        assertEquals(15, notification.extras.getInt("android.progress"))
    }

    @Test
    fun buildCompatNotificationUsesBrandAccentNoSubTextAndBigTextForNextCourse() {
        val ctx = ApplicationProvider.getApplicationContext<SmokeTestApp>()
        val zone = ZoneId.of("Asia/Shanghai")
        val state =
            sampleState(
                phase = LiveClassPhase.IN_PROGRESS,
                nextCourseName = "线性代数",
                nextCourseRoom = "B202",
            )
        val expectedTargetMillis =
            state.end
                .atZone(zone)
                .toInstant()
                .toEpochMilli()
        val notification =
            LiveClassNotifier.buildCompatNotification(
                ctx = ctx,
                state = state,
                zoneId = zone,
            )

        assertNotNull(notification)
        assertTrue((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertEquals(Notification.CATEGORY_PROGRESS, notification.category)
        assertEquals(ContextCompat.getColor(ctx, R.color.widget_accent), notification.color)
        assertEquals("高等数学", notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        assertNull(notification.extras.getCharSequence(Notification.EXTRA_SUB_TEXT))
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
        assertEquals(expectedTargetMillis, notification.`when`)
        assertNull(notification.extras.getString(OemIslandAdapter.EXTRA_MIUI_FOCUS_PARAM))
        assertEquals(
            "上课中 · A101 · 08:00–09:40",
            notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
        )
        assertEquals(
            "上课中 · A101 · 08:00–09:40\n下节：线性代数 · B202",
            notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
        )
        assertEquals(60, notification.extras.getInt(Notification.EXTRA_PROGRESS))
        assertEquals(100, notification.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
    }

    @Test
    fun buildCompatNotificationUpcomingUsesReverseProgressBarAndOmitsBigTextWhenNoNextCourse() {
        val ctx = ApplicationProvider.getApplicationContext<SmokeTestApp>()
        val zone = ZoneId.of("Asia/Shanghai")
        val state = sampleState(phase = LiveClassPhase.UPCOMING)
        val expectedTargetMillis =
            state.start
                .atZone(zone)
                .toInstant()
                .toEpochMilli()
        val notification =
            LiveClassNotifier.buildCompatNotification(
                ctx = ctx,
                state = state,
                zoneId = zone,
            )

        assertEquals("高等数学", notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        assertNull(notification.extras.getCharSequence(Notification.EXTRA_SUB_TEXT))
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
        assertEquals(expectedTargetMillis, notification.`when`)
        assertNull(notification.extras.getString(OemIslandAdapter.EXTRA_MIUI_FOCUS_PARAM))
        assertEquals(
            "即将上课 · A101 · 08:00",
            notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
        )
        assertNull(notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT))
        assertEquals(15, notification.extras.getInt(Notification.EXTRA_PROGRESS))
        assertEquals(30, notification.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
    }

    @Test
    fun buildNotificationsSetExactTimeoutAfterToPreventNegativeCountdown() {
        val ctx = ApplicationProvider.getApplicationContext<SmokeTestApp>()
        val zone = ZoneId.of("Asia/Shanghai")
        val inProgress = sampleState(phase = LiveClassPhase.IN_PROGRESS)
        val nowInProgressMillis =
            LocalDateTime
                .of(2026, 3, 2, 9, 0)
                .atZone(zone)
                .toInstant()
                .toEpochMilli()
        val expectedInProgressTimeout = 40L * 60L * 1000L

        val promoted =
            LiveClassNotifier.buildPromotedNotification(
                ctx = ctx,
                state = inProgress,
                zoneId = zone,
                nowEpochMillis = nowInProgressMillis,
            )
        val compat =
            LiveClassNotifier.buildCompatNotification(
                ctx = ctx,
                state = inProgress,
                zoneId = zone,
                nowEpochMillis = nowInProgressMillis,
            )

        assertEquals(expectedInProgressTimeout, promoted.timeoutAfter)
        assertEquals(expectedInProgressTimeout, compat.timeoutAfter)

        val pastNowMillis =
            inProgress.end
                .plusMinutes(5)
                .atZone(zone)
                .toInstant()
                .toEpochMilli()
        val expiredCompat =
            LiveClassNotifier.buildCompatNotification(
                ctx = ctx,
                state = inProgress,
                zoneId = zone,
                nowEpochMillis = pastNowMillis,
            )
        assertEquals(LiveClassNotifier.MIN_TIMEOUT_MILLIS, expiredCompat.timeoutAfter)
    }

    @Test
    fun refreshDeduplicatesUnchangedClassAndTaskEditsButRepostsOnPhaseOrCourseChange() =
        runBlocking {
            val ctx = ApplicationProvider.getApplicationContext<SmokeTestApp>()
            Shadows.shadowOf(ctx).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
            val nm = ctx.getSystemService(NotificationManager::class.java)!!
            val shadowNm = Shadows.shadowOf(nm)
            val day = LocalDate.of(2026, 3, 2)
            val zone = ZoneId.of("Asia/Shanghai")

            fun snapWith(
                room: String = "A101",
                tasks: List<Task> = emptyList(),
            ): Snapshot =
                Snapshot(
                    semesters =
                        listOf(
                            Semester(
                                id = "sem-1",
                                name = "2026 Spring",
                                week1Monday = day,
                                totalWeeks = 16,
                                periods =
                                    listOf(
                                        PeriodTime(1, LocalTime.of(8, 0), LocalTime.of(8, 45)),
                                        PeriodTime(2, LocalTime.of(8, 55), LocalTime.of(9, 40)),
                                    ),
                                isCurrent = true,
                            ),
                        ),
                    courses =
                        listOf(
                            Course(
                                id = "c1",
                                semesterId = "sem-1",
                                name = "高等数学",
                                teacher = "林老师",
                                room = room,
                                dayOfWeek = 1,
                                startPeriod = 1,
                                endPeriod = 2,
                                weeks = setOf(1),
                            ),
                        ),
                    tasks = tasks,
                )

            // 1. 首次进入课前窗口：应发出通知
            val upcomingTime1 = LocalDateTime.of(day, LocalTime.of(7, 45))
            LiveClassNotifier.refresh(ctx, snapWith(), enabled = true, now = upcomingTime1, zoneId = zone)
            val firstNotif = shadowNm.getNotification(LiveClassNotifier.NOTIFY_LIVE_CLASS_ID)
            assertNotNull(firstNotif)

            // 2. 同一 5% 反向进度档位内（07:45 -> 15/30 = 50%），新增待办不应重复 notify()
            val upcomingTimeSameBucket = LocalDateTime.of(day, LocalTime.of(7, 45))
            LiveClassNotifier.refresh(
                ctx,
                snapWith(tasks = listOf(Task(id = "t1", title = "作业", courseId = "c1"))),
                enabled = true,
                now = upcomingTimeSameBucket,
                zoneId = zone,
            )
            assertSame(firstNotif, shadowNm.getNotification(LiveClassNotifier.NOTIFY_LIVE_CLASS_ID))

            // 3. 跨过反向进度档位并修改教室：应重新 notify() 并倒减进度
            val upcomingTime2 = LocalDateTime.of(day, LocalTime.of(7, 50))
            LiveClassNotifier.refresh(ctx, snapWith(room = "B202"), enabled = true, now = upcomingTime2, zoneId = zone)
            val roomUpdatedNotif = shadowNm.getNotification(LiveClassNotifier.NOTIFY_LIVE_CLASS_ID)
            assertNotSame(firstNotif, roomUpdatedNotif)
            assertEquals(10, roomUpdatedNotif!!.extras.getInt(Notification.EXTRA_PROGRESS))
            assertEquals(30, roomUpdatedNotif.extras.getInt(Notification.EXTRA_PROGRESS_MAX))

            // 4. 阶段从「即将上课」切换到「上课中」：应重新 notify()
            val inProgressTime = LocalDateTime.of(day, LocalTime.of(8, 5))
            LiveClassNotifier.refresh(ctx, snapWith(room = "B202"), enabled = true, now = inProgressTime, zoneId = zone)
            val inProgressNotif = shadowNm.getNotification(LiveClassNotifier.NOTIFY_LIVE_CLASS_ID)
            assertNotSame(roomUpdatedNotif, inProgressNotif)
            assertEquals(5, inProgressNotif!!.extras.getInt(Notification.EXTRA_PROGRESS))

            // 4b. 同一 5% 进度档位内（08:06 -> 6%）：不应重复 notify()
            val sameBucketTime = LocalDateTime.of(day, LocalTime.of(8, 6))
            LiveClassNotifier.refresh(ctx, snapWith(room = "B202"), enabled = true, now = sameBucketTime, zoneId = zone)
            assertSame(inProgressNotif, shadowNm.getNotification(LiveClassNotifier.NOTIFY_LIVE_CLASS_ID))

            // 4c. 跨过下一个 5% 进度档位（08:10 -> 10%）：应重新 notify() 并推进进度条
            val nextBucketTime = LocalDateTime.of(day, LocalTime.of(8, 10))
            LiveClassNotifier.refresh(ctx, snapWith(room = "B202"), enabled = true, now = nextBucketTime, zoneId = zone)
            val nextBucketNotif = shadowNm.getNotification(LiveClassNotifier.NOTIFY_LIVE_CLASS_ID)
            assertNotSame(inProgressNotif, nextBucketNotif)
            assertEquals(10, nextBucketNotif!!.extras.getInt(Notification.EXTRA_PROGRESS))

            // 5. 关闭开关再重新打开：应撤回后再发出
            LiveClassNotifier.refresh(ctx, snapWith(room = "B202"), enabled = false, now = nextBucketTime, zoneId = zone)
            assertNull(shadowNm.getNotification(LiveClassNotifier.NOTIFY_LIVE_CLASS_ID))
            LiveClassNotifier.refresh(ctx, snapWith(room = "B202"), enabled = true, now = nextBucketTime, zoneId = zone)
            assertNotNull(shadowNm.getNotification(LiveClassNotifier.NOTIFY_LIVE_CLASS_ID))
        }

    @Test
    fun refreshExecutesOffCallerThreadByDefault() =
        runBlocking {
            val baseCtx = ApplicationProvider.getApplicationContext<SmokeTestApp>()
            Shadows.shadowOf(baseCtx).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
            val callerThread = Thread.currentThread()
            val observedThread = AtomicReference<Thread?>(null)
            val trackingCtx =
                object : ContextWrapper(baseCtx) {
                    override fun getSystemService(name: String): Any? {
                        observedThread.compareAndSet(null, Thread.currentThread())
                        return super.getSystemService(name)
                    }
                }
            val day = LocalDate.of(2026, 3, 2)
            val zone = ZoneId.of("Asia/Shanghai")
            val snap =
                Snapshot(
                    semesters =
                        listOf(
                            Semester(
                                id = "sem-1",
                                name = "2026 Spring",
                                week1Monday = day,
                                totalWeeks = 16,
                                periods =
                                    listOf(
                                        PeriodTime(1, LocalTime.of(8, 0), LocalTime.of(8, 45)),
                                        PeriodTime(2, LocalTime.of(8, 55), LocalTime.of(9, 40)),
                                    ),
                                isCurrent = true,
                            ),
                        ),
                    courses =
                        listOf(
                            Course(
                                id = "c1",
                                semesterId = "sem-1",
                                name = "高等数学",
                                teacher = "林老师",
                                room = "A101",
                                dayOfWeek = 1,
                                startPeriod = 1,
                                endPeriod = 2,
                                weeks = setOf(1),
                            ),
                        ),
                )

            val state =
                LiveClassNotifier.refresh(
                    ctx = trackingCtx,
                    snap = snap,
                    enabled = true,
                    now = LocalDateTime.of(day, LocalTime.of(7, 45)),
                    zoneId = zone,
                )

            assertNotNull(state)
            assertNotNull(observedThread.get())
            assertNotEquals(callerThread, observedThread.get())
        }

    @Test
    fun postQuickAddSkipsRepostWhenAlreadyActive() {
        val ctx = ApplicationProvider.getApplicationContext<SmokeTestApp>()
        Shadows.shadowOf(ctx).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val nm = ctx.getSystemService(NotificationManager::class.java)!!
        val shadowNm = Shadows.shadowOf(nm)

        Notifications.postQuickAdd(ctx)
        val first = shadowNm.getNotification(Notifications.NOTIFY_QUICK_ID)
        assertNotNull(first)

        Notifications.postQuickAdd(ctx)
        assertSame(first, shadowNm.getNotification(Notifications.NOTIFY_QUICK_ID))
    }

    @Test
    fun refreshSchedulesRtcWakeupOnlyForPhaseBoundariesAndNonWakingRtcForProgress() =
        runBlocking {
            val ctx = ApplicationProvider.getApplicationContext<SmokeTestApp>()
            Shadows.shadowOf(ctx).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val shadowAm = Shadows.shadowOf(am)
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
            Shadows.shadowOf(pm).setIsInteractive(true)

            val day = LocalDate.of(2026, 3, 2)
            val zone = ZoneId.of("Asia/Shanghai")
            val snap = singleClassSnapshot(day)

            // 1. Idle before lead window (07:00): only 1 RTC_WAKEUP at leadStart (07:30), 0 progress RTC alarms, no receiver
            LiveClassNotifier.refresh(ctx, snap, enabled = true, now = LocalDateTime.of(day, LocalTime.of(7, 0)), zoneId = zone)
            val idleAlarms = shadowAm.scheduledAlarms
            assertEquals(1, idleAlarms.size)
            assertEquals(AlarmManager.RTC_WAKEUP, idleAlarms[0].type)
            assertEquals(LiveClassNotifier.ACTION_REFRESH, Shadows.shadowOf(idleAlarms[0].operation).savedIntent.action)
            assertEquals(
                LocalDateTime
                    .of(day, LocalTime.of(7, 30))
                    .atZone(zone)
                    .toInstant()
                    .toEpochMilli() + 1_000L,
                idleAlarms[0].triggerAtTime,
            )
            assertFalse(LiveClassNotifier.isScreenStateReceiverRegistered())

            // 2. UPCOMING at 07:45 while interactive: 1 RTC_WAKEUP at occ.start (08:00), 1 non-waking RTC at 07:50
            LiveClassNotifier.refresh(ctx, snap, enabled = true, now = LocalDateTime.of(day, LocalTime.of(7, 45)), zoneId = zone)
            val upcomingAlarms = shadowAm.scheduledAlarms
            val upcomingWakeups = upcomingAlarms.filter { it.type == AlarmManager.RTC_WAKEUP }
            val upcomingProgress = upcomingAlarms.filter { it.type == AlarmManager.RTC }
            assertEquals(1, upcomingWakeups.size)
            assertEquals(LiveClassNotifier.ACTION_REFRESH, Shadows.shadowOf(upcomingWakeups[0].operation).savedIntent.action)
            assertEquals(
                LocalDateTime
                    .of(day, LocalTime.of(8, 0))
                    .atZone(zone)
                    .toInstant()
                    .toEpochMilli() + 1_000L,
                upcomingWakeups[0].triggerAtTime,
            )
            assertEquals(1, upcomingProgress.size)
            assertEquals(LiveClassNotifier.ACTION_REFRESH_PROGRESS, Shadows.shadowOf(upcomingProgress[0].operation).savedIntent.action)
            assertEquals(
                LocalDateTime
                    .of(day, LocalTime.of(7, 50))
                    .atZone(zone)
                    .toInstant()
                    .toEpochMilli() + 1_000L,
                upcomingProgress[0].triggerAtTime,
            )
            assertTrue(LiveClassNotifier.isScreenStateReceiverRegistered())

            // 3. IN_PROGRESS at 08:30 while interactive: 1 RTC_WAKEUP at occ.end (09:40), 1 non-waking RTC at 08:40
            LiveClassNotifier.refresh(ctx, snap, enabled = true, now = LocalDateTime.of(day, LocalTime.of(8, 30)), zoneId = zone)
            val inProgressAlarms = shadowAm.scheduledAlarms
            val inProgressWakeups = inProgressAlarms.filter { it.type == AlarmManager.RTC_WAKEUP }
            val inProgressRtc = inProgressAlarms.filter { it.type == AlarmManager.RTC }
            assertEquals(1, inProgressWakeups.size)
            assertEquals(
                LocalDateTime
                    .of(day, LocalTime.of(9, 40))
                    .atZone(zone)
                    .toInstant()
                    .toEpochMilli() + 1_000L,
                inProgressWakeups[0].triggerAtTime,
            )
            assertEquals(1, inProgressRtc.size)
            assertEquals(
                LocalDateTime
                    .of(day, LocalTime.of(8, 40))
                    .atZone(zone)
                    .toInstant()
                    .toEpochMilli() + 1_000L,
                inProgressRtc[0].triggerAtTime,
            )

            // 4. IN_PROGRESS final bucket at 09:35: 1 RTC_WAKEUP at occ.end (09:40), 0 progress RTC alarms
            LiveClassNotifier.refresh(ctx, snap, enabled = true, now = LocalDateTime.of(day, LocalTime.of(9, 35)), zoneId = zone)
            val finalAlarms = shadowAm.scheduledAlarms
            assertEquals(1, finalAlarms.size)
            assertEquals(AlarmManager.RTC_WAKEUP, finalAlarms[0].type)
            assertEquals(
                LocalDateTime
                    .of(day, LocalTime.of(9, 40))
                    .atZone(zone)
                    .toInstant()
                    .toEpochMilli() + 1_000L,
                finalAlarms[0].triggerAtTime,
            )
        }

    @Test
    fun turningScreenOffCancelsNonWakingProgressAlarmAndKeepsPhaseBoundaryAlarm() =
        runBlocking {
            val ctx = ApplicationProvider.getApplicationContext<SmokeTestApp>()
            Shadows.shadowOf(ctx).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val shadowAm = Shadows.shadowOf(am)
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
            Shadows.shadowOf(pm).setIsInteractive(true)

            val day = LocalDate.of(2026, 3, 2)
            val zone = ZoneId.of("Asia/Shanghai")
            val snap = singleClassSnapshot(day)

            LiveClassNotifier.refresh(ctx, snap, enabled = true, now = LocalDateTime.of(day, LocalTime.of(8, 20)), zoneId = zone)
            assertEquals(2, shadowAm.scheduledAlarms.size)
            assertEquals(1, shadowAm.scheduledAlarms.count { it.type == AlarmManager.RTC_WAKEUP })
            assertEquals(1, shadowAm.scheduledAlarms.count { it.type == AlarmManager.RTC })

            // Screen turns off -> dynamic receiver cancels non-waking RTC progress alarm, keeps RTC_WAKEUP phase alarm
            Shadows.shadowOf(pm).setIsInteractive(false)
            ctx.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            assertEquals(1, shadowAm.scheduledAlarms.size)
            assertEquals(AlarmManager.RTC_WAKEUP, shadowAm.scheduledAlarms[0].type)
            assertEquals(LiveClassNotifier.ACTION_REFRESH, Shadows.shadowOf(shadowAm.scheduledAlarms[0].operation).savedIntent.action)

            // Refresh while non-interactive still keeps only the phase-boundary RTC_WAKEUP alarm
            LiveClassNotifier.refresh(ctx, snap, enabled = true, now = LocalDateTime.of(day, LocalTime.of(8, 30)), zoneId = zone)
            assertEquals(1, shadowAm.scheduledAlarms.size)
            assertEquals(AlarmManager.RTC_WAKEUP, shadowAm.scheduledAlarms[0].type)
            assertEquals(
                LocalDateTime
                    .of(day, LocalTime.of(9, 40))
                    .atZone(zone)
                    .toInstant()
                    .toEpochMilli() + 1_000L,
                shadowAm.scheduledAlarms[0].triggerAtTime,
            )
        }

    @Test
    fun screenOnAndMainActivityResumeRefreshProgressAndShortCriticalText() =
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<SmokeTestApp>()
            Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
            val nm = app.getSystemService(NotificationManager::class.java)!!
            val shadowNm = Shadows.shadowOf(nm)
            val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val shadowAm = Shadows.shadowOf(am)
            val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
            @Suppress("DEPRECATION")
            Shadows.shadowOf(pm).setIsInteractive(true)

            val day = LocalDate.of(2026, 3, 2)
            val zone = ZoneId.of("Asia/Shanghai")
            if (!app.repo.ready.value) {
                app.repo.ready.first { it }
            }
            val existingSem =
                app.repo.snapshot.value
                    .live()
                    .currentSemester
            val sem =
                (
                    existingSem ?: Semester(
                        id = "sem-live-screen",
                        name = "2026 Spring",
                        week1Monday = day,
                        totalWeeks = 16,
                        periods = emptyList(),
                        isCurrent = true,
                    )
                ).copy(
                    week1Monday = day,
                    totalWeeks = 16,
                    periods =
                        listOf(
                            PeriodTime(1, LocalTime.of(8, 0), LocalTime.of(8, 45)),
                            PeriodTime(2, LocalTime.of(8, 55), LocalTime.of(9, 40)),
                        ),
                    isCurrent = true,
                )
            val course =
                Course(
                    id = "c-live-screen",
                    semesterId = sem.id,
                    name = "高等数学",
                    teacher = "林老师",
                    room = "A101",
                    dayOfWeek = 1,
                    startPeriod = 1,
                    endPeriod = 2,
                    weeks = setOf(1),
                )
            app.repo.commit(Edits.saveAll(app.repo.snapshot.value, listOf(sem, course), "seed-live-class", 1L))
            app.settings.update { it.copy(liveClassEnabled = true) }

            var fakeNow = LocalDateTime.of(day, LocalTime.of(8, 5))
            LiveClassNotifier.clockNow = { fakeNow }
            LiveClassNotifier.clockZone = { zone }

            // Initial refresh at 08:05 (5% elapsed, 95 min remaining)
            val initialState = LiveClassNotifier.refresh(app, app.repo.snapshot.value, enabled = true)
            assertNotNull(initialState)
            val initialNotif = shadowNm.getNotification(LiveClassNotifier.NOTIFY_LIVE_CLASS_ID)
            assertNotNull(initialNotif)
            assertEquals(5, initialNotif!!.extras.getInt(Notification.EXTRA_PROGRESS))
            assertEquals(
                "剩95分",
                LiveClassNotifier.buildPromotedNotification(app, initialState!!, zone).extras.getString("android.shortCriticalText"),
            )

            // Turn screen off -> progress alarm cancelled
            @Suppress("DEPRECATION")
            Shadows.shadowOf(pm).setIsInteractive(false)
            app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(0, shadowAm.scheduledAlarms.count { it.type == AlarmManager.RTC })

            // Advance clock to 08:30 (30% elapsed, 70 min remaining) and turn screen on
            fakeNow = LocalDateTime.of(day, LocalTime.of(8, 30))
            @Suppress("DEPRECATION")
            Shadows.shadowOf(pm).setIsInteractive(true)
            app.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON))
            awaitCondition {
                shadowNm.getNotification(LiveClassNotifier.NOTIFY_LIVE_CLASS_ID)?.extras?.getInt(Notification.EXTRA_PROGRESS) == 30
            }
            val screenOnNotif = shadowNm.getNotification(LiveClassNotifier.NOTIFY_LIVE_CLASS_ID)!!
            assertEquals(30, screenOnNotif.extras.getInt(Notification.EXTRA_PROGRESS))
            val screenOnState = LiveClassNotifier.resolve(app.repo.snapshot.value, fakeNow)!!
            assertEquals(
                "剩70分",
                LiveClassNotifier.buildPromotedNotification(app, screenOnState, zone).extras.getString("android.shortCriticalText"),
            )
            assertEquals(1, shadowAm.scheduledAlarms.count { it.type == AlarmManager.RTC })

            // Advance clock to 08:40 (40% elapsed, 60 min remaining) and deliver ACTION_USER_PRESENT
            fakeNow = LocalDateTime.of(day, LocalTime.of(8, 40))
            app.sendBroadcast(Intent(Intent.ACTION_USER_PRESENT))
            awaitCondition {
                shadowNm.getNotification(LiveClassNotifier.NOTIFY_LIVE_CLASS_ID)?.extras?.getInt(Notification.EXTRA_PROGRESS) == 40
            }
            val userPresentState = LiveClassNotifier.resolve(app.repo.snapshot.value, fakeNow)!!
            assertEquals(
                "剩60分",
                LiveClassNotifier.buildPromotedNotification(app, userPresentState, zone).extras.getString("android.shortCriticalText"),
            )

            // Advance clock to 08:50 (50% elapsed, 50 min remaining) and resume MainActivity
            fakeNow = LocalDateTime.of(day, LocalTime.of(8, 50))
            val controller =
                Robolectric
                    .buildActivity(MainActivity::class.java)
                    .create()
                    .start()
                    .resume()
            awaitCondition {
                shadowNm.getNotification(LiveClassNotifier.NOTIFY_LIVE_CLASS_ID)?.extras?.getInt(Notification.EXTRA_PROGRESS) == 50
            }
            val resumedNotif = shadowNm.getNotification(LiveClassNotifier.NOTIFY_LIVE_CLASS_ID)!!
            assertEquals(50, resumedNotif.extras.getInt(Notification.EXTRA_PROGRESS))
            val resumedState = LiveClassNotifier.resolve(app.repo.snapshot.value, fakeNow)!!
            assertEquals(
                "剩50分",
                LiveClassNotifier.buildPromotedNotification(app, resumedState, zone).extras.getString("android.shortCriticalText"),
            )
            controller.pause().stop().destroy()
            Unit
        }

    @Test
    fun dismissAndDisabledCancelBothAlarmsAndUnregisterScreenStateReceiver() =
        runBlocking {
            val ctx = ApplicationProvider.getApplicationContext<SmokeTestApp>()
            Shadows.shadowOf(ctx).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
            val nm = ctx.getSystemService(NotificationManager::class.java)!!
            val shadowNm = Shadows.shadowOf(nm)
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val shadowAm = Shadows.shadowOf(am)
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
            Shadows.shadowOf(pm).setIsInteractive(true)

            val day = LocalDate.of(2026, 3, 2)
            val zone = ZoneId.of("Asia/Shanghai")
            val snap = singleClassSnapshot(day)
            val now = LocalDateTime.of(day, LocalTime.of(8, 20))

            // Active notification registers receiver and schedules both phase-boundary and progress alarms
            LiveClassNotifier.refresh(ctx, snap, enabled = true, now = now, zoneId = zone)
            assertNotNull(shadowNm.getNotification(LiveClassNotifier.NOTIFY_LIVE_CLASS_ID))
            assertEquals(2, shadowAm.scheduledAlarms.size)
            assertTrue(LiveClassNotifier.isScreenStateReceiverRegistered())

            // dismiss() cancels notification, both alarms, and unregisters screen-state receiver
            LiveClassNotifier.dismiss(ctx)
            assertNull(shadowNm.getNotification(LiveClassNotifier.NOTIFY_LIVE_CLASS_ID))
            assertEquals(0, shadowAm.scheduledAlarms.size)
            assertFalse(LiveClassNotifier.isScreenStateReceiverRegistered())

            // Re-activate then disable via enabled = false
            LiveClassNotifier.refresh(ctx, snap, enabled = true, now = now, zoneId = zone)
            assertEquals(2, shadowAm.scheduledAlarms.size)
            assertTrue(LiveClassNotifier.isScreenStateReceiverRegistered())

            LiveClassNotifier.refresh(ctx, snap, enabled = false, now = now, zoneId = zone)
            assertNull(shadowNm.getNotification(LiveClassNotifier.NOTIFY_LIVE_CLASS_ID))
            assertEquals(0, shadowAm.scheduledAlarms.size)
            assertFalse(LiveClassNotifier.isScreenStateReceiverRegistered())
        }

    private fun singleClassSnapshot(day: LocalDate): Snapshot =
        Snapshot(
            semesters =
                listOf(
                    Semester(
                        id = "sem-1",
                        name = "2026 Spring",
                        week1Monday = day,
                        totalWeeks = 16,
                        periods =
                            listOf(
                                PeriodTime(1, LocalTime.of(8, 0), LocalTime.of(8, 45)),
                                PeriodTime(2, LocalTime.of(8, 55), LocalTime.of(9, 40)),
                            ),
                        isCurrent = true,
                    ),
                ),
            courses =
                listOf(
                    Course(
                        id = "c1",
                        semesterId = "sem-1",
                        name = "高等数学",
                        teacher = "林老师",
                        room = "A101",
                        dayOfWeek = 1,
                        startPeriod = 1,
                        endPeriod = 2,
                        weeks = setOf(1),
                    ),
                ),
        )

    private fun awaitCondition(
        timeoutMs: Long = 3_000L,
        predicate: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (predicate()) return
            Thread.sleep(20L)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Condition was not satisfied within ${timeoutMs}ms", predicate())
    }
}
