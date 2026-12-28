package app.goke.ui.screens

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.data.Settings
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.LocalNowOverride
import app.goke.ui.LocalRecompositionCounter
import app.goke.ui.LocalTabVisible
import app.goke.ui.rememberNav
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi", application = SmokeTestApp::class)
class WidgetsScreenRecompositionTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun mountWidgetsScreen(
        app: GokeApp,
        nowState: MutableState<LocalDateTime>,
        counts: MutableMap<String, Int>,
    ) {
        runBlocking { app.repo.load() }
        val visibleState = mutableStateOf(true)
        rule.setContent {
            val nav = rememberNav()
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = Settings()) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalTabVisible provides visibleState,
                    LocalNowOverride provides nowState,
                    LocalRecompositionCounter provides { key ->
                        counts[key] = (counts[key] ?: 0) + 1
                    },
                ) {
                    WidgetsScreen(onBack = {})
                }
            }
        }
        rule.mainClock.advanceTimeBy(500L)
        rule.waitForIdle()
    }

    @Test
    fun widgetsScreenZeroRootAndItemBlockRecompositionOnThirtySecondTicks() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val fakeNow = mutableStateOf(LocalDateTime.of(LocalDate.of(2026, 9, 7), LocalTime.of(9, 1, 0)))
        val counts = mutableMapOf<String, Int>()

        mountWidgetsScreen(app, fakeNow, counts)

        val rootBaseline = counts["WidgetsScreen"] ?: 0
        val todayBlockBaseline = counts["WidgetItemBlock:TODAY"] ?: 0
        val todayPreviewBaseline = counts["TodayWidgetPreview"] ?: 0
        assertTrue("WidgetsScreen should compose initially", rootBaseline > 0)
        assertTrue("TODAY WidgetItemBlock should compose initially", todayBlockBaseline > 0)
        assertTrue("TodayWidgetPreview should compose initially", todayPreviewBaseline > 0)

        repeat(2) {
            fakeNow.value = fakeNow.value.plusSeconds(30)
            rule.waitForIdle()
        }

        assertEquals("WidgetsScreen root must not recompose on 30s ticks", rootBaseline, counts["WidgetsScreen"] ?: 0)
        assertEquals("WidgetItemBlock must not recompose on 30s ticks", todayBlockBaseline, counts["WidgetItemBlock:TODAY"] ?: 0)
        assertTrue("Time-dependent TodayWidgetPreview should recompose on ticks", (counts["TodayWidgetPreview"] ?: 0) > todayPreviewBaseline)
    }

    @Test
    fun weeklyWidgetPreviewRecomposesOnlyOnFiveMinuteBoundary() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val fakeNow = mutableStateOf(LocalDateTime.of(LocalDate.of(2026, 9, 7), LocalTime.of(9, 1, 0)))
        val counts = mutableMapOf<String, Int>()

        mountWidgetsScreen(app, fakeNow, counts)

        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(app.getString(R.string.widget_weekly_name)))
        rule.waitForIdle()

        val rootBaseline = counts["WidgetsScreen"] ?: 0
        val weeklyBlockBaseline = counts["WidgetItemBlock:WEEKLY"] ?: 0
        val weeklyPreviewBaseline = counts["WeeklyWidgetPreview"] ?: 0
        assertTrue("WeeklyWidgetPreview should compose after scrolling into view", weeklyPreviewBaseline > 0)

        // Ticks within the same 5-minute bucket (09:01:30, 09:04:30)
        fakeNow.value = LocalDateTime.of(LocalDate.of(2026, 9, 7), LocalTime.of(9, 1, 30))
        rule.waitForIdle()
        fakeNow.value = LocalDateTime.of(LocalDate.of(2026, 9, 7), LocalTime.of(9, 4, 30))
        rule.waitForIdle()

        assertEquals("WidgetsScreen root must not recompose on same-bucket ticks", rootBaseline, counts["WidgetsScreen"] ?: 0)
        assertEquals("WEEKLY WidgetItemBlock must not recompose on same-bucket ticks", weeklyBlockBaseline, counts["WidgetItemBlock:WEEKLY"] ?: 0)
        assertEquals("WeeklyWidgetPreview must not recompose within same 5-min bucket", weeklyPreviewBaseline, counts["WeeklyWidgetPreview"] ?: 0)

        // Crossing into the next 5-minute bucket (09:05:00) recomposes WeeklyWidgetPreview only
        fakeNow.value = LocalDateTime.of(LocalDate.of(2026, 9, 7), LocalTime.of(9, 5, 0))
        rule.waitForIdle()

        assertEquals("WidgetsScreen root must remain unchanged across 5-min boundary", rootBaseline, counts["WidgetsScreen"] ?: 0)
        assertEquals("WEEKLY WidgetItemBlock must remain unchanged across 5-min boundary", weeklyBlockBaseline, counts["WidgetItemBlock:WEEKLY"] ?: 0)
        assertTrue("WeeklyWidgetPreview must recompose when crossing 5-min bucket", (counts["WeeklyWidgetPreview"] ?: 0) > weeklyPreviewBaseline)
    }

    @Test
    fun countdownHotWaterAndFocusPreviewsIgnoreSameDayTicksAndOnlyCountdownUpdatesAtMidnight() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val baseDate = LocalDate.of(2026, 9, 7)
        val fakeNow = mutableStateOf(LocalDateTime.of(baseDate, LocalTime.of(9, 1, 0)))
        val counts = mutableMapOf<String, Int>()

        mountWidgetsScreen(app, fakeNow, counts)

        // Scroll to the bottom so COUNTDOWN, HOT_WATER, and FOCUS are composed
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(app.getString(R.string.widget_countdown_name)))
        rule.waitForIdle()
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(app.getString(R.string.widget_focus_name)))
        rule.waitForIdle()

        val rootBaseline = counts["WidgetsScreen"] ?: 0
        val countdownBaseline = counts["CountdownWidgetPreview"] ?: 0
        val hotWaterBaseline = counts["HotWaterWidgetPreview"] ?: 0
        val focusBaseline = counts["FocusWidgetPreview"] ?: 0
        assertTrue("CountdownWidgetPreview should have composed", countdownBaseline > 0)
        assertTrue("HotWaterWidgetPreview should have composed", hotWaterBaseline > 0)
        assertTrue("FocusWidgetPreview should have composed", focusBaseline > 0)

        // Same-day 30s ticks: none of root, COUNTDOWN, HOT_WATER, or FOCUS should recompose
        fakeNow.value = LocalDateTime.of(baseDate, LocalTime.of(9, 1, 30))
        rule.waitForIdle()
        fakeNow.value = LocalDateTime.of(baseDate, LocalTime.of(23, 59, 30))
        rule.waitForIdle()

        assertEquals("WidgetsScreen root must not recompose on same-day ticks", rootBaseline, counts["WidgetsScreen"] ?: 0)
        assertEquals("CountdownWidgetPreview must not recompose on same-day ticks", countdownBaseline, counts["CountdownWidgetPreview"] ?: 0)
        assertEquals("HotWaterWidgetPreview must not recompose on ticks", hotWaterBaseline, counts["HotWaterWidgetPreview"] ?: 0)
        assertEquals("FocusWidgetPreview must not recompose on ticks", focusBaseline, counts["FocusWidgetPreview"] ?: 0)

        // Midnight rollover: COUNTDOWN updates if still in view, while HOT_WATER and FOCUS stay unsubscribed
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(app.getString(R.string.widget_countdown_name)))
        rule.waitForIdle()
        val countdownBeforeMidnight = counts["CountdownWidgetPreview"] ?: 0
        val rootBeforeMidnight = counts["WidgetsScreen"] ?: 0
        val hotWaterBeforeMidnight = counts["HotWaterWidgetPreview"] ?: 0
        val focusBeforeMidnight = counts["FocusWidgetPreview"] ?: 0

        fakeNow.value = LocalDateTime.of(baseDate.plusDays(1), LocalTime.of(0, 0, 0))
        rule.waitForIdle()

        assertEquals("WidgetsScreen root must not recompose on midnight rollover", rootBeforeMidnight, counts["WidgetsScreen"] ?: 0)
        assertTrue("CountdownWidgetPreview must recompose on midnight rollover", (counts["CountdownWidgetPreview"] ?: 0) > countdownBeforeMidnight)
        assertEquals("HotWaterWidgetPreview must remain unsubscribed across midnight", hotWaterBeforeMidnight, counts["HotWaterWidgetPreview"] ?: 0)
        assertEquals("FocusWidgetPreview must remain unsubscribed across midnight", focusBeforeMidnight, counts["FocusWidgetPreview"] ?: 0)
    }
}
