package app.goke.ui.screens

import android.graphics.Bitmap
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.habit.HabitHeatmapDay
import app.goke.core.habit.YearlyHabitHeatmap
import app.goke.core.model.Snapshot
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
import app.goke.widget.HabitHeatmapRenderer
import app.goke.widget.WeeklyTimetableRenderer
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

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

    private fun fakeWeeklyRenderResult(
        ctx: android.content.Context,
        settings: Settings,
        displayedWeek: Int?,
        dateRangeText: String?,
        createdBitmaps: MutableList<Bitmap>? = null,
    ): WeeklyTimetableRenderer.RenderResult {
        val bmp = createBitmap(16, 16)
        createdBitmaps?.add(bmp)
        return WeeklyTimetableRenderer.RenderResult(
            bitmap = bmp,
            mode = WeeklyTimetableRenderer.LayoutMode.TALL_GRID,
            displayedWeek = displayedWeek,
            dateRangeText = dateRangeText,
            visibleDays = listOf(1, 2, 3, 4, 5),
            placements = emptyList(),
            palette = WeeklyTimetableRenderer.resolvePalette(ctx, settings, hasWallpaper = false),
        )
    }

    @Test
    fun weeklyWidgetPreviewRendersOnBackgroundDispatcherWithPlaceholder() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val nowState = mutableStateOf(LocalDateTime.of(LocalDate.of(2026, 9, 7), LocalTime.of(9, 1, 0)))
        val settings = Settings()
        val snap = Snapshot()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val ranOnMainThread = AtomicBoolean(true)
        val createdBitmaps = CopyOnWriteArrayList<Bitmap>()
        val bgDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

        try {
            rule.setContent {
                GokeTheme(settings = settings) {
                    WeeklyWidgetPreview(
                        snap = snap,
                        st = settings,
                        nowState = nowState,
                        renderDispatcher = bgDispatcher,
                        renderTimetable = { ctx, _, st, _, _, _ ->
                            ranOnMainThread.set(Looper.myLooper() == Looper.getMainLooper())
                            started.countDown()
                            assertTrue("Timed out waiting to release initial render", release.await(5, TimeUnit.SECONDS))
                            fakeWeeklyRenderResult(
                                ctx = ctx,
                                settings = st,
                                displayedWeek = 3,
                                dateRangeText = "9/7 - 9/13",
                                createdBitmaps = createdBitmaps,
                            )
                        },
                    )
                }
            }

            assertTrue("Background render should start", started.await(5, TimeUnit.SECONDS))
            assertFalse("WeeklyWidgetPreview must render off the main thread", ranOnMainThread.get())
            rule.onNodeWithContentDescription(app.getString(R.string.widget_weekly_name)).assertDoesNotExist()
            rule.onNodeWithText(app.getString(R.string.widget_weekly_name)).assertIsDisplayed()

            release.countDown()
            rule.waitUntil(5_000L) {
                rule.onAllNodesWithContentDescription(app.getString(R.string.widget_weekly_name)).fetchSemanticsNodes().isNotEmpty()
            }

            rule.onNodeWithText(app.getString(R.string.week_n, 3)).assertIsDisplayed()
            rule.onNodeWithText("9/7 - 9/13").assertIsDisplayed()
            assertEquals(1, createdBitmaps.size)
            assertFalse("Active bitmap must remain unrecycled", createdBitmaps[0].isRecycled)
        } finally {
            release.countDown()
            bgDispatcher.close()
        }
    }

    @Test
    fun weeklyWidgetPreviewRetainsStaleBitmapDuringRerenderAndDisposesOldBitmap() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val nowState = mutableStateOf(LocalDateTime.of(LocalDate.of(2026, 9, 7), LocalTime.of(9, 1, 0)))
        val settingsState = mutableStateOf(Settings())
        val snap = Snapshot()
        val renderCalls = AtomicInteger(0)
        val secondStarted = CountDownLatch(1)
        val secondRelease = CountDownLatch(1)
        val createdBitmaps = CopyOnWriteArrayList<Bitmap>()
        val bgDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

        try {
            rule.setContent {
                val st = settingsState.value
                GokeTheme(settings = st) {
                    WeeklyWidgetPreview(
                        snap = snap,
                        st = st,
                        nowState = nowState,
                        renderDispatcher = bgDispatcher,
                        renderTimetable = { ctx, _, renderSettings, _, _, _ ->
                            val call = renderCalls.incrementAndGet()
                            if (call == 2) {
                                secondStarted.countDown()
                                assertTrue("Timed out waiting to release second render", secondRelease.await(5, TimeUnit.SECONDS))
                            }
                            fakeWeeklyRenderResult(
                                ctx = ctx,
                                settings = renderSettings,
                                displayedWeek = call,
                                dateRangeText = "W$call",
                                createdBitmaps = createdBitmaps,
                            )
                        },
                    )
                }
            }

            rule.waitUntil(5_000L) {
                rule.onAllNodesWithText(app.getString(R.string.week_n, 1)).fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(1, createdBitmaps.size)
            assertFalse("Initial bitmap must not be recycled while displayed", createdBitmaps[0].isRecycled)

            // Trigger a settings change; second render pauses while first bitmap should stay visible
            settingsState.value = settingsState.value.copy(showWeekend = !settingsState.value.showWeekend)
            rule.waitForIdle()
            assertTrue("Second render should start on settings change", secondStarted.await(5, TimeUnit.SECONDS))

            rule.onNodeWithContentDescription(app.getString(R.string.widget_weekly_name)).assertIsDisplayed()
            rule.onNodeWithText(app.getString(R.string.week_n, 1)).assertIsDisplayed()
            assertFalse("Stale bitmap must remain unrecycled while re-rendering", createdBitmaps[0].isRecycled)

            secondRelease.countDown()
            rule.waitUntil(5_000L) {
                rule.onAllNodesWithText(app.getString(R.string.week_n, 2)).fetchSemanticsNodes().isNotEmpty()
            }
            rule.waitForIdle()

            assertEquals(2, createdBitmaps.size)
            assertTrue("Previous bitmap must be recycled once Image switches to new bitmap", createdBitmaps[0].isRecycled)
            assertFalse("New active bitmap must remain unrecycled", createdBitmaps[1].isRecycled)
        } finally {
            secondRelease.countDown()
            bgDispatcher.close()
        }
    }

    @Test
    fun weeklyWidgetPreviewGatesBackgroundRenderByFiveMinuteBucket() {
        val nowState = mutableStateOf(LocalDateTime.of(LocalDate.of(2026, 9, 7), LocalTime.of(9, 1, 0)))
        val settings = Settings()
        val snap = Snapshot()
        val renderCalls = AtomicInteger(0)
        val bgDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

        try {
            rule.setContent {
                GokeTheme(settings = settings) {
                    WeeklyWidgetPreview(
                        snap = snap,
                        st = settings,
                        nowState = nowState,
                        renderDispatcher = bgDispatcher,
                        renderTimetable = { ctx, _, st, _, _, _ ->
                            val call = renderCalls.incrementAndGet()
                            fakeWeeklyRenderResult(
                                ctx = ctx,
                                settings = st,
                                displayedWeek = call,
                                dateRangeText = null,
                            )
                        },
                    )
                }
            }

            rule.waitForIdle()
            rule.waitUntil(5_000L) { renderCalls.get() == 1 }
            rule.waitForIdle()

            // Ticks within the same 5-minute bucket must not trigger a background render
            nowState.value = LocalDateTime.of(LocalDate.of(2026, 9, 7), LocalTime.of(9, 1, 30))
            rule.waitForIdle()
            nowState.value = LocalDateTime.of(LocalDate.of(2026, 9, 7), LocalTime.of(9, 4, 59))
            rule.waitForIdle()
            assertEquals("Same 5-minute bucket must not re-render", 1, renderCalls.get())

            // Crossing into the next 5-minute bucket triggers a new background render
            nowState.value = LocalDateTime.of(LocalDate.of(2026, 9, 7), LocalTime.of(9, 5, 0))
            rule.waitForIdle()
            rule.waitUntil(5_000L) { renderCalls.get() == 2 }
            assertEquals(2, renderCalls.get())
        } finally {
            bgDispatcher.close()
        }
    }

    @Test
    fun weeklyWidgetPreviewRecyclesCancelledAndDisposedBitmaps() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val nowState = mutableStateOf(LocalDateTime.of(LocalDate.of(2026, 9, 7), LocalTime.of(9, 1, 0)))
        val settingsState = mutableStateOf(Settings())
        val mounted = mutableStateOf(true)
        val snap = Snapshot()
        val renderCalls = AtomicInteger(0)
        val supersededStarted = CountDownLatch(1)
        val supersededRelease = CountDownLatch(1)
        val disposedStarted = CountDownLatch(1)
        val disposedRelease = CountDownLatch(1)
        val createdBitmaps = CopyOnWriteArrayList<Bitmap>()
        val bgDispatcher = Executors.newFixedThreadPool(2).asCoroutineDispatcher()

        try {
            rule.setContent {
                val st = settingsState.value
                GokeTheme(settings = st) {
                    if (mounted.value) {
                        WeeklyWidgetPreview(
                            snap = snap,
                            st = st,
                            nowState = nowState,
                            renderDispatcher = bgDispatcher,
                            renderTimetable = { ctx, _, renderSettings, _, _, _ ->
                                val call = renderCalls.incrementAndGet()
                                when (call) {
                                    2 -> {
                                        supersededStarted.countDown()
                                        assertTrue("Timed out waiting to release superseded render", supersededRelease.await(5, TimeUnit.SECONDS))
                                    }

                                    4 -> {
                                        disposedStarted.countDown()
                                        assertTrue("Timed out waiting to release disposed render", disposedRelease.await(5, TimeUnit.SECONDS))
                                    }
                                }
                                fakeWeeklyRenderResult(
                                    ctx = ctx,
                                    settings = renderSettings,
                                    displayedWeek = call,
                                    dateRangeText = "W$call",
                                    createdBitmaps = createdBitmaps,
                                )
                            },
                        )
                    }
                }
            }

            // 1. Initial render completes
            rule.waitUntil(5_000L) {
                rule.onAllNodesWithText(app.getString(R.string.week_n, 1)).fetchSemanticsNodes().isNotEmpty()
            }
            val initialBmp = createdBitmaps[0]
            assertFalse(initialBmp.isRecycled)

            // 2. Rapid settings toggle supersedes render #2 with render #3
            settingsState.value = settingsState.value.copy(showWeekend = false)
            rule.waitForIdle()
            assertTrue("Render #2 should start", supersededStarted.await(5, TimeUnit.SECONDS))
            settingsState.value = settingsState.value.copy(weekStartsMonday = false)
            rule.waitForIdle()

            rule.waitUntil(5_000L) {
                rule.onAllNodesWithText(app.getString(R.string.week_n, 3)).fetchSemanticsNodes().isNotEmpty()
            }
            rule.waitForIdle()
            assertTrue("Initial bitmap should be recycled after render #3 replaces it", initialBmp.isRecycled)
            val activeBmp = createdBitmaps.last()
            assertFalse("Active render #3 bitmap must remain unrecycled", activeBmp.isRecycled)

            // Unblock cancelled render #2 and verify its late bitmap is recycled immediately
            val countBeforeSuperseded = createdBitmaps.size
            supersededRelease.countDown()
            rule.waitUntil(5_000L) {
                createdBitmaps.size > countBeforeSuperseded && createdBitmaps[countBeforeSuperseded].isRecycled
            }
            assertTrue("Cancelled superseded render bitmap must be recycled", createdBitmaps[countBeforeSuperseded].isRecycled)
            assertFalse("Active bitmap must remain unrecycled after superseded cleanup", activeBmp.isRecycled)

            // 3. Start render #4 and leave composition before it completes
            settingsState.value = settingsState.value.copy(amoledBlack = true)
            rule.waitForIdle()
            assertTrue("Render #4 should start", disposedStarted.await(5, TimeUnit.SECONDS))
            mounted.value = false
            rule.waitForIdle()
            assertTrue("Displayed bitmap must be recycled on DisposableEffect disposal", activeBmp.isRecycled)

            val countBeforeDisposed = createdBitmaps.size
            disposedRelease.countDown()
            rule.waitUntil(5_000L) {
                createdBitmaps.size > countBeforeDisposed && createdBitmaps[countBeforeDisposed].isRecycled
            }
            assertTrue("Cancelled render bitmap after leaving composition must be recycled", createdBitmaps[countBeforeDisposed].isRecycled)
        } finally {
            supersededRelease.countDown()
            disposedRelease.countDown()
            bgDispatcher.close()
        }
    }

    @Test
    fun habitPreviewsIgnoreSameDayThirtySecondTicksAndUpdateAtMidnight() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val baseDate = LocalDate.of(2026, 9, 7)
        val fakeNow = mutableStateOf(LocalDateTime.of(baseDate, LocalTime.of(9, 1, 0)))
        val counts = mutableMapOf<String, Int>()

        mountWidgetsScreen(app, fakeNow, counts)

        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(app.getString(R.string.widget_habit_today_name)))
        rule.waitForIdle()
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(app.getString(R.string.widget_habit_heatmap_name)))
        rule.waitForIdle()

        val rootBaseline = counts["WidgetsScreen"] ?: 0
        val habitTodayBaseline = counts["HabitTodayWidgetPreview"] ?: 0
        val habitHeatmapBaseline = counts["HabitHeatmapWidgetPreview"] ?: 0
        assertTrue("HabitTodayWidgetPreview should have composed", habitTodayBaseline > 0)
        assertTrue("HabitHeatmapWidgetPreview should have composed", habitHeatmapBaseline > 0)

        // Same-day 30s ticks must not recompose either habit preview
        fakeNow.value = LocalDateTime.of(baseDate, LocalTime.of(9, 1, 30))
        rule.waitForIdle()
        fakeNow.value = LocalDateTime.of(baseDate, LocalTime.of(23, 59, 30))
        rule.waitForIdle()

        assertEquals("WidgetsScreen root must not recompose on same-day ticks", rootBaseline, counts["WidgetsScreen"] ?: 0)
        assertEquals("HabitTodayWidgetPreview must not recompose on same-day 30s ticks", habitTodayBaseline, counts["HabitTodayWidgetPreview"] ?: 0)
        assertEquals("HabitHeatmapWidgetPreview must not recompose on same-day 30s ticks", habitHeatmapBaseline, counts["HabitHeatmapWidgetPreview"] ?: 0)

        // Midnight rollover recomposes both habit previews
        fakeNow.value = LocalDateTime.of(baseDate.plusDays(1), LocalTime.of(0, 0, 0))
        rule.waitForIdle()

        assertEquals("WidgetsScreen root must not recompose on midnight rollover", rootBaseline, counts["WidgetsScreen"] ?: 0)
        assertTrue("HabitTodayWidgetPreview must recompose on midnight rollover", (counts["HabitTodayWidgetPreview"] ?: 0) > habitTodayBaseline)
        assertTrue("HabitHeatmapWidgetPreview must recompose on midnight rollover", (counts["HabitHeatmapWidgetPreview"] ?: 0) > habitHeatmapBaseline)
    }

    private fun fakeHabitHeatmapResult(
        date: LocalDate,
        activeDays: Int,
        totalCompleted: Int,
        createdBitmaps: MutableList<Bitmap>? = null,
    ): HabitHeatmapRenderer.RenderedHeatmap {
        val bmp = createBitmap(16, 16)
        createdBitmaps?.add(bmp)
        return HabitHeatmapRenderer.RenderedHeatmap(
            bitmap = bmp,
            heatmap =
                YearlyHabitHeatmap(
                    startDate = date.minusDays(6),
                    endDate = date,
                    days = listOf(HabitHeatmapDay(date = date, intensityLevel = 3, achievedCount = 1, totalAmount = 1)),
                    activeDays = activeDays,
                    totalCompleted = totalCompleted,
                ),
        )
    }

    @Test
    fun habitHeatmapWidgetPreviewRendersOffMainThreadAndRecyclesSupersededAndDisposedBitmaps() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val nowState = mutableStateOf(LocalDateTime.of(LocalDate.of(2026, 9, 7), LocalTime.of(9, 1, 0)))
        val settingsState = mutableStateOf(Settings())
        val mounted = mutableStateOf(true)
        val snap = Snapshot()
        val renderCalls = AtomicInteger(0)
        val firstStarted = CountDownLatch(1)
        val firstRelease = CountDownLatch(1)
        val ranOnMainThread = AtomicBoolean(true)
        val createdBitmaps = CopyOnWriteArrayList<Bitmap>()
        val bgDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

        try {
            rule.setContent {
                val st = settingsState.value
                GokeTheme(settings = st) {
                    if (mounted.value) {
                        HabitHeatmapWidgetPreview(
                            snap = snap,
                            st = st,
                            nowState = nowState,
                            renderDispatcher = bgDispatcher,
                            renderHeatmap = { _, _, _, date, _ ->
                                val call = renderCalls.incrementAndGet()
                                if (call == 1) {
                                    ranOnMainThread.set(Looper.myLooper() == Looper.getMainLooper())
                                    firstStarted.countDown()
                                    assertTrue("Timed out waiting to release initial heatmap render", firstRelease.await(5, TimeUnit.SECONDS))
                                }
                                fakeHabitHeatmapResult(
                                    date = date,
                                    activeDays = call,
                                    totalCompleted = call * 2,
                                    createdBitmaps = createdBitmaps,
                                )
                            },
                        )
                    }
                }
            }

            assertTrue("Background heatmap render should start", firstStarted.await(5, TimeUnit.SECONDS))
            assertFalse("HabitHeatmapWidgetPreview must render off the main thread", ranOnMainThread.get())
            rule.onNodeWithContentDescription(app.getString(R.string.widget_habit_heatmap_name)).assertDoesNotExist()
            rule.onNodeWithText(app.getString(R.string.widget_habit_heatmap_name)).assertIsDisplayed()

            firstRelease.countDown()
            rule.waitUntil(5_000L) {
                rule.onAllNodesWithContentDescription(app.getString(R.string.widget_habit_heatmap_name)).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText(app.getString(R.string.widget_habit_heatmap_summary, 1, 2)).assertIsDisplayed()
            assertEquals(1, createdBitmaps.size)
            assertFalse("Active bitmap must remain unrecycled", createdBitmaps[0].isRecycled)

            // Same-day 30s tick must not trigger a new render
            nowState.value = LocalDateTime.of(LocalDate.of(2026, 9, 7), LocalTime.of(9, 1, 30))
            rule.waitForIdle()
            assertEquals("Same-day tick must not re-render heatmap", 1, renderCalls.get())

            // Theme change triggers re-render and recycles previous bitmap
            settingsState.value = settingsState.value.copy(themeScopeWidgets = !settingsState.value.themeScopeWidgets)
            rule.waitUntil(5_000L) {
                rule.onAllNodesWithText(app.getString(R.string.widget_habit_heatmap_summary, 2, 4)).fetchSemanticsNodes().isNotEmpty()
            }
            rule.waitForIdle()
            assertEquals(2, createdBitmaps.size)
            assertTrue("Superseded bitmap must be recycled", createdBitmaps[0].isRecycled)
            assertFalse("New active bitmap must remain unrecycled", createdBitmaps[1].isRecycled)

            // Disposal recycles the currently displayed bitmap
            mounted.value = false
            rule.waitForIdle()
            assertTrue("Displayed bitmap must be recycled on disposal", createdBitmaps[1].isRecycled)
        } finally {
            firstRelease.countDown()
            bgDispatcher.close()
        }
    }
}
