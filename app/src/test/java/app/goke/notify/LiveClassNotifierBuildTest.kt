package app.goke.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.ContextWrapper
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.model.Course
import app.goke.core.model.PeriodTime
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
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
}
