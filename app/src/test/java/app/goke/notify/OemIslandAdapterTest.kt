package app.goke.notify

import android.graphics.drawable.Icon
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import app.goke.R
import app.goke.SmokeTestApp
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class OemIslandAdapterTest {
    private fun sampleState(
        phase: LiveClassPhase,
        room: String = "教一 201",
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
        )
    }

    @Test
    fun isHyperOsDetectsXiaomiSubBrandsAndRejectsOtherOems() {
        assertTrue(OemIslandAdapter.isHyperOs(brand = "Xiaomi", manufacturer = "Xiaomi"))
        assertTrue(OemIslandAdapter.isHyperOs(brand = "Redmi", manufacturer = "Xiaomi"))
        assertTrue(OemIslandAdapter.isHyperOs(brand = "POCO", manufacturer = "Xiaomi"))
        assertFalse(OemIslandAdapter.isHyperOs(brand = "google", manufacturer = "Google"))
        assertFalse(OemIslandAdapter.isHyperOs(brand = "OPPO", manufacturer = "OPPO"))
    }

    @Test
    fun canShowHyperOsFocusGatesOnBrandAndProbeSafely() {
        val ctx = ApplicationProvider.getApplicationContext<SmokeTestApp>()
        assertFalse(
            OemIslandAdapter.canShowHyperOsFocus(
                context = ctx,
                brand = "google",
                manufacturer = "Google",
                probe = { true },
            ),
        )
        assertFalse(
            OemIslandAdapter.canShowHyperOsFocus(
                context = ctx,
                brand = "Xiaomi",
                manufacturer = "Xiaomi",
                probe = { false },
            ),
        )
        assertFalse(
            OemIslandAdapter.canShowHyperOsFocus(
                context = ctx,
                brand = "Xiaomi",
                manufacturer = "Xiaomi",
                probe = { error("provider unavailable") },
            ),
        )
        assertTrue(
            OemIslandAdapter.canShowHyperOsFocus(
                context = ctx,
                brand = "Redmi",
                manufacturer = "Xiaomi",
                probe = { true },
            ),
        )
    }

    @Test
    fun applyHyperOsExtrasSkipsInjectionWhenNotPermitted() {
        val ctx = ApplicationProvider.getApplicationContext<SmokeTestApp>()
        val builder = NotificationCompat.Builder(ctx, LiveClassNotifier.CHANNEL_LIVE_CLASS)
        val accent = ContextCompat.getColor(ctx, R.color.widget_accent)

        val state = sampleState(LiveClassPhase.IN_PROGRESS)
        val zone = ZoneId.of("Asia/Shanghai")
        val targetMillis =
            state.end
                .atZone(zone)
                .toInstant()
                .toEpochMilli()
        val nowMillis =
            LocalDateTime
                .of(2026, 3, 2, 9, 0)
                .atZone(zone)
                .toInstant()
                .toEpochMilli()

        val injected =
            OemIslandAdapter.applyHyperOsExtras(
                ctx = ctx,
                builder = builder,
                state = state,
                accentColor = accent,
                targetEpochMillis = targetMillis,
                nowEpochMillis = nowMillis,
                brand = "Xiaomi",
                manufacturer = "Xiaomi",
                probe = { false },
            )

        assertFalse(injected)
        val notification = builder.build()
        assertNull(notification.extras.getString(OemIslandAdapter.EXTRA_MIUI_FOCUS_PARAM))
        assertNull(notification.extras.getBundle(OemIslandAdapter.EXTRA_MIUI_FOCUS_PICS))
    }

    @Test
    fun applyHyperOsExtrasInjectsInProgressParamV2IslandAndPics() {
        val ctx = ApplicationProvider.getApplicationContext<SmokeTestApp>()
        val builder = NotificationCompat.Builder(ctx, LiveClassNotifier.CHANNEL_LIVE_CLASS)
        val accent = ContextCompat.getColor(ctx, R.color.widget_accent)

        val state = sampleState(LiveClassPhase.IN_PROGRESS)
        val zone = ZoneId.of("Asia/Shanghai")
        val targetMillis =
            state.end
                .atZone(zone)
                .toInstant()
                .toEpochMilli()
        val nowMillis =
            LocalDateTime
                .of(2026, 3, 2, 9, 0)
                .atZone(zone)
                .toInstant()
                .toEpochMilli()
        val remainingMillis = targetMillis - nowMillis

        val injected =
            OemIslandAdapter.applyHyperOsExtras(
                ctx = ctx,
                builder = builder,
                state = state,
                accentColor = accent,
                targetEpochMillis = targetMillis,
                nowEpochMillis = nowMillis,
                brand = "Xiaomi",
                manufacturer = "Xiaomi",
                probe = { true },
            )

        assertTrue(injected)
        val notification = builder.build()
        val rawJson = notification.extras.getString(OemIslandAdapter.EXTRA_MIUI_FOCUS_PARAM)
        assertNotNull(rawJson)

        val root = JSONObject(rawJson!!)
        val paramV2 = root.getJSONObject("param_v2")
        assertEquals(3, paramV2.getInt("protocol"))
        assertEquals(OemIslandAdapter.BUSINESS_LIVE_CLASS, paramV2.getString("business"))
        assertFalse(paramV2.getBoolean("enableFloat"))
        assertFalse(paramV2.getBoolean("islandFirstFloat"))
        assertTrue(paramV2.getBoolean("isShowNotification"))
        assertTrue(paramV2.getBoolean("reopen"))
        assertTrue(paramV2.getBoolean("updatable"))
        assertEquals("live_class_c1", paramV2.getString("orderId"))
        assertEquals("高等数学 · 教一 201", paramV2.getString("ticker"))
        assertEquals(OemIslandAdapter.PIC_KEY_APP, paramV2.getString("tickerPic"))

        val baseInfo = paramV2.getJSONObject("baseInfo")
        assertEquals(2, baseInfo.getInt("type"))
        assertEquals("高等数学", baseInfo.getString("title"))
        assertEquals("教一 201 · 剩40分", baseInfo.getString("content"))
        assertEquals("第 1–2 节", baseInfo.getString("subTitle"))
        assertEquals("08:00–09:40", baseInfo.getString("subContent"))

        val hintInfo = paramV2.getJSONObject("hintInfo")
        assertEquals(1, hintInfo.getInt("type"))
        assertEquals("09:40 下课", hintInfo.getString("title"))
        assertEquals(-1, hintInfo.getJSONObject("timerInfo").getInt("timerType"))
        assertEquals(targetMillis, hintInfo.getJSONObject("timerInfo").getLong("timerWhen"))

        val expectedHex = String.format(Locale.ROOT, "#%06X", 0xFFFFFF and accent)
        val progressInfo = paramV2.getJSONObject("progressInfo")
        assertEquals(60, progressInfo.getInt("progress"))
        assertEquals(expectedHex, progressInfo.getString("colorProgress"))
        assertFalse(progressInfo.has("isCCW"))

        val paramIsland = paramV2.getJSONObject("param_island")
        assertEquals(1, paramIsland.getInt("islandProperty"))
        assertEquals(2, paramIsland.getInt("islandPriority"))
        assertEquals(2400, paramIsland.getInt("islandTimeout"))
        assertFalse(paramIsland.getBoolean("dismissIsland"))
        assertTrue(paramIsland.getBoolean("needCloseAnimation"))
        assertEquals(expectedHex, paramIsland.getString("highlightColor"))

        val smallIsland = paramIsland.getJSONObject("smallIslandArea")
        assertFalse(smallIsland.has("picInfo"))
        val combinePicInfo = smallIsland.getJSONObject("combinePicInfo")
        assertEquals(OemIslandAdapter.PIC_KEY_APP, combinePicInfo.getJSONObject("picInfo").getString("pic"))
        val circularProgress = combinePicInfo.getJSONObject("progressInfo")
        assertEquals(60, circularProgress.getInt("progress"))
        assertEquals(expectedHex, circularProgress.getString("colorReach"))
        assertFalse(circularProgress.getBoolean("isCCW"))

        val bigIsland = paramIsland.getJSONObject("bigIslandArea")
        assertEquals(
            "高等数学",
            bigIsland.getJSONObject("imageTextInfoLeft").getJSONObject("textInfo").getString("title"),
        )
        assertEquals(
            "教一 201",
            bigIsland.getJSONObject("imageTextInfoLeft").getJSONObject("textInfo").getString("content"),
        )
        assertFalse(bigIsland.has("textInfo"))
        val sameWidthDigitInfo = bigIsland.getJSONObject("sameWidthDigitInfo")
        assertTrue(sameWidthDigitInfo.getBoolean("showHighlightColor"))
        val timerInfo = sameWidthDigitInfo.getJSONObject("timerInfo")
        assertEquals(-1, timerInfo.getInt("timerType"))
        assertEquals(targetMillis, timerInfo.getLong("timerWhen"))
        assertEquals(remainingMillis, timerInfo.getLong("timerTotal"))
        assertEquals(nowMillis, timerInfo.getLong("timerSystemCurrent"))

        val pics = notification.extras.getBundle(OemIslandAdapter.EXTRA_MIUI_FOCUS_PICS)
        assertNotNull(pics)
        @Suppress("DEPRECATION")
        val icon = pics!!.getParcelable<Icon>(OemIslandAdapter.PIC_KEY_APP)
        assertNotNull(icon)
    }

    @Test
    fun buildHyperOsFocusParamJsonUpcomingShowsReverseProgressInfoAndLiveTimer() {
        val ctx = ApplicationProvider.getApplicationContext<SmokeTestApp>()
        val accent = ContextCompat.getColor(ctx, R.color.widget_accent)
        val state = sampleState(LiveClassPhase.UPCOMING, room = "")
        val zone = ZoneId.of("Asia/Shanghai")
        val targetMillis =
            state.start
                .atZone(zone)
                .toInstant()
                .toEpochMilli()
        val nowMillis =
            LocalDateTime
                .of(2026, 3, 2, 7, 45)
                .atZone(zone)
                .toInstant()
                .toEpochMilli()
        val remainingMillis = targetMillis - nowMillis

        val rawJson =
            OemIslandAdapter.buildHyperOsFocusParamJson(
                ctx = ctx,
                state = state,
                accentColor = accent,
                targetEpochMillis = targetMillis,
                nowEpochMillis = nowMillis,
            )

        val paramV2 = JSONObject(rawJson).getJSONObject("param_v2")
        assertEquals(3, paramV2.getInt("protocol"))
        assertEquals(OemIslandAdapter.BUSINESS_LIVE_CLASS, paramV2.getString("business"))
        assertEquals("live_class_c1", paramV2.getString("orderId"))
        val expectedHex = String.format(Locale.ROOT, "#%06X", 0xFFFFFF and accent)
        val progressInfo = paramV2.getJSONObject("progressInfo")
        assertEquals(50, progressInfo.getInt("progress"))
        assertEquals(expectedHex, progressInfo.getString("colorProgress"))
        assertEquals("08:00 上课", paramV2.getJSONObject("hintInfo").getString("title"))

        val paramIsland = paramV2.getJSONObject("param_island")
        assertEquals(2, paramIsland.getInt("islandPriority"))
        assertEquals(900, paramIsland.getInt("islandTimeout"))
        val smallIsland = paramIsland.getJSONObject("smallIslandArea")
        assertFalse(smallIsland.has("picInfo"))
        val combinePicInfo = smallIsland.getJSONObject("combinePicInfo")
        assertEquals(OemIslandAdapter.PIC_KEY_APP, combinePicInfo.getJSONObject("picInfo").getString("pic"))
        val circularProgress = combinePicInfo.getJSONObject("progressInfo")
        assertEquals(50, circularProgress.getInt("progress"))
        assertEquals(expectedHex, circularProgress.getString("colorReach"))
        assertFalse(circularProgress.getBoolean("isCCW"))

        val bigIsland = paramIsland.getJSONObject("bigIslandArea")
        assertEquals(
            "即将上课",
            bigIsland.getJSONObject("imageTextInfoLeft").getJSONObject("textInfo").getString("content"),
        )
        assertFalse(bigIsland.has("textInfo"))
        val timerInfo = bigIsland.getJSONObject("sameWidthDigitInfo").getJSONObject("timerInfo")
        assertEquals(-1, timerInfo.getInt("timerType"))
        assertEquals(targetMillis, timerInfo.getLong("timerWhen"))
        assertEquals(remainingMillis, timerInfo.getLong("timerTotal"))
        assertEquals(nowMillis, timerInfo.getLong("timerSystemCurrent"))
    }

    @Test
    fun buildHyperOsFocusParamJsonClampsIslandTimeoutBounds() {
        val ctx = ApplicationProvider.getApplicationContext<SmokeTestApp>()
        val accent = ContextCompat.getColor(ctx, R.color.widget_accent)
        val state = sampleState(LiveClassPhase.UPCOMING)
        val nowMillis = 1_700_000_000_000L

        val shortJson =
            OemIslandAdapter.buildHyperOsFocusParamJson(
                ctx = ctx,
                state = state,
                accentColor = accent,
                targetEpochMillis = nowMillis + 10_000L,
                nowEpochMillis = nowMillis,
            )
        assertEquals(
            60,
            JSONObject(shortJson).getJSONObject("param_v2").getJSONObject("param_island").getInt("islandTimeout"),
        )

        val longJson =
            OemIslandAdapter.buildHyperOsFocusParamJson(
                ctx = ctx,
                state = state,
                accentColor = accent,
                targetEpochMillis = nowMillis + 20_000_000L,
                nowEpochMillis = nowMillis,
            )
        assertEquals(
            14_400,
            JSONObject(longJson).getJSONObject("param_v2").getJSONObject("param_island").getInt("islandTimeout"),
        )
    }

    @Test
    fun detectCapabilityReflectsHyperOsAndSdkLevel() {
        val ctx = ApplicationProvider.getApplicationContext<SmokeTestApp>()
        assertEquals(
            OemLiveCapability.HYPER_OS_FOCUS_ENABLED,
            OemIslandAdapter.detectCapability(
                context = ctx,
                sdkInt = 35,
                brand = "Xiaomi",
                manufacturer = "Xiaomi",
                probe = { true },
            ),
        )
        assertEquals(
            OemLiveCapability.HYPER_OS_FOCUS_RESTRICTED,
            OemIslandAdapter.detectCapability(
                context = ctx,
                sdkInt = 35,
                brand = "Xiaomi",
                manufacturer = "Xiaomi",
                probe = { false },
            ),
        )
        assertEquals(
            OemLiveCapability.STANDARD_ONGOING,
            OemIslandAdapter.detectCapability(
                context = ctx,
                sdkInt = 35,
                brand = "google",
                manufacturer = "Google",
                probe = { false },
            ),
        )
    }

    @Test
    fun applyHyperOsAlertExtrasSkipsInjectionWhenNotPermitted() {
        val ctx = ApplicationProvider.getApplicationContext<SmokeTestApp>()
        val builder =
            NotificationCompat
                .Builder(ctx, "test_channel")
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("高数考试")
        val injected =
            OemIslandAdapter.applyHyperOsAlertExtras(
                ctx = ctx,
                builder = builder,
                notifId = 888,
                title = "高数考试",
                text = "教1-201",
                important = true,
                accentColor = 0xFFB23E50.toInt(),
                autoStopAtMs = 1_700_000_045_000L,
                nowEpochMillis = 1_700_000_000_000L,
                brand = "Xiaomi",
                manufacturer = "Xiaomi",
                probe = { false },
            )
        assertFalse(injected)
        val notification = builder.build()
        assertNull(notification.extras.getString(OemIslandAdapter.EXTRA_MIUI_FOCUS_PARAM))
        assertNull(notification.extras.getBundle(OemIslandAdapter.EXTRA_MIUI_FOCUS_PICS))
    }

    @Test
    fun applyHyperOsAlertExtrasInjectsFloatingIslandWithCountdownAndClampsTimeout() {
        val ctx = ApplicationProvider.getApplicationContext<SmokeTestApp>()
        val nowMillis = 1_700_000_000_000L
        val autoStopAtMs = nowMillis + 45_000L
        val builder =
            NotificationCompat
                .Builder(ctx, "test_channel")
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("高数考试")
        val injected =
            OemIslandAdapter.applyHyperOsAlertExtras(
                ctx = ctx,
                builder = builder,
                notifId = 888,
                title = "高数考试",
                text = "教1-201",
                important = true,
                accentColor = 0xFFB23E50.toInt(),
                autoStopAtMs = autoStopAtMs,
                nowEpochMillis = nowMillis,
                brand = "Redmi",
                manufacturer = "Xiaomi",
                probe = { true },
            )
        assertTrue(injected)
        val notification = builder.build()
        val rawParam = notification.extras.getString(OemIslandAdapter.EXTRA_MIUI_FOCUS_PARAM)
        assertNotNull(rawParam)
        val pics = notification.extras.getBundle(OemIslandAdapter.EXTRA_MIUI_FOCUS_PICS)
        assertNotNull(pics)

        val paramV2 = JSONObject(rawParam!!).getJSONObject("param_v2")
        assertEquals(3, paramV2.getInt("protocol"))
        assertEquals(OemIslandAdapter.BUSINESS_REMINDER_ALERT, paramV2.getString("business"))
        assertEquals("reminder_alert_888", paramV2.getString("orderId"))
        assertTrue(paramV2.getBoolean("enableFloat"))
        assertTrue(paramV2.getBoolean("islandFirstFloat"))
        assertEquals("高数考试", paramV2.getJSONObject("baseInfo").getString("title"))
        assertEquals("教1-201", paramV2.getJSONObject("baseInfo").getString("content"))
        assertEquals(
            ctx.getString(R.string.reminder_alert_island_important),
            paramV2.getJSONObject("baseInfo").getString("subTitle"),
        )

        val paramIsland = paramV2.getJSONObject("param_island")
        assertEquals(45, paramIsland.getInt("islandTimeout"))
        assertEquals("#B23E50", paramIsland.getString("highlightColor"))
        val bigIsland = paramIsland.getJSONObject("bigIslandArea")
        val timerInfo = bigIsland.getJSONObject("sameWidthDigitInfo").getJSONObject("timerInfo")
        assertEquals(-1, timerInfo.getInt("timerType"))
        assertEquals(autoStopAtMs, timerInfo.getLong("timerWhen"))
        assertEquals(45_000L, timerInfo.getLong("timerTotal"))

        val shortJson =
            OemIslandAdapter.buildHyperOsAlertParamJson(
                ctx = ctx,
                notifId = 889,
                title = "喝水",
                text = "",
                important = false,
                accentColor = 0xFF2B6CB0.toInt(),
                autoStopAtMs = nowMillis + 5_000L,
                nowEpochMillis = nowMillis,
            )
        assertEquals(
            30,
            JSONObject(shortJson).getJSONObject("param_v2").getJSONObject("param_island").getInt("islandTimeout"),
        )
        val noTimerJson =
            OemIslandAdapter.buildHyperOsAlertParamJson(
                ctx = ctx,
                notifId = 890,
                title = "喝水",
                text = "",
                important = false,
                accentColor = 0xFF2B6CB0.toInt(),
                autoStopAtMs = null,
                nowEpochMillis = nowMillis,
            )
        val noTimerV2 = JSONObject(noTimerJson).getJSONObject("param_v2")
        assertEquals(60, noTimerV2.getJSONObject("param_island").getInt("islandTimeout"))
        assertFalse(noTimerV2.getJSONObject("param_island").getJSONObject("bigIslandArea").has("sameWidthDigitInfo"))
        assertEquals(
            ctx.getString(R.string.reminder_alert_island_short),
            noTimerV2
                .getJSONObject("param_island")
                .getJSONObject("bigIslandArea")
                .getJSONObject("textInfo")
                .getString("title"),
        )
    }
}
