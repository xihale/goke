package app.goke.notify

import android.app.Notification
import androidx.test.core.app.ApplicationProvider
import app.goke.SmokeTestApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
    private fun sampleState(phase: LiveClassPhase): LiveClassState {
        val day = LocalDate.of(2026, 3, 2)
        return LiveClassState(
            phase = phase,
            courseId = "c1",
            courseName = "高等数学",
            room = "A101",
            teacher = "林老师",
            startPeriod = 1,
            endPeriod = 2,
            start = LocalDateTime.of(day, LocalTime.of(8, 0)),
            end = LocalDateTime.of(day, LocalTime.of(9, 40)),
            isExam = false,
            remainingMinutes = 40,
            elapsedMinutes = if (phase == LiveClassPhase.IN_PROGRESS) 60 else 0,
            totalMinutes = 100,
        )
    }

    @Test
    fun buildPromotedNotificationUsesCompatExtrasWithoutPlatformApi37Method() {
        val ctx = ApplicationProvider.getApplicationContext<SmokeTestApp>()
        val notification =
            LiveClassNotifier.buildPromotedNotification(
                ctx = ctx,
                state = sampleState(LiveClassPhase.IN_PROGRESS),
                zoneId = ZoneId.of("Asia/Shanghai"),
            )

        assertNotNull(notification)
        assertTrue((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertTrue(notification.extras.getBoolean("android.requestPromotedOngoing"))
        assertTrue(!notification.extras.getString("android.shortCriticalText").isNullOrBlank())
        assertEquals(Notification.CATEGORY_PROGRESS, notification.category)
    }

    @Test
    fun buildPromotedNotificationUpcomingSetsPromotedExtra() {
        val ctx = ApplicationProvider.getApplicationContext<SmokeTestApp>()
        val notification =
            LiveClassNotifier.buildPromotedNotification(
                ctx = ctx,
                state = sampleState(LiveClassPhase.UPCOMING),
                zoneId = ZoneId.of("Asia/Shanghai"),
            )

        assertNotNull(notification)
        assertTrue(notification.extras.getBoolean("android.requestPromotedOngoing"))
    }

    @Test
    fun buildCompatNotificationSetsOngoingProgressCategory() {
        val ctx = ApplicationProvider.getApplicationContext<SmokeTestApp>()
        val notification =
            LiveClassNotifier.buildCompatNotification(
                ctx = ctx,
                state = sampleState(LiveClassPhase.IN_PROGRESS),
                zoneId = ZoneId.of("Asia/Shanghai"),
            )

        assertNotNull(notification)
        assertTrue((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertEquals(Notification.CATEGORY_PROGRESS, notification.category)
    }
}
