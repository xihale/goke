package app.goke.notify

import android.app.Notification
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import app.goke.R
import app.goke.SmokeTestApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class LiveClassNotifierBuildTest {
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
    fun buildPromotedNotificationUsesCleanTitleNoSubTextAndStyledProgress() {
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
        assertNull(notification.extras.getCharSequence(Notification.EXTRA_SUB_TEXT))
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
    fun buildCompatNotificationUpcomingOmitsProgressBarAndBigTextWhenNoNextCourse() {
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
        assertEquals(0, notification.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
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
}
