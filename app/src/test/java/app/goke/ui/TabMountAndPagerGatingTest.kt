package app.goke.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Semester
import app.goke.core.model.Source
import app.goke.data.Settings
import app.goke.ui.components.rememberLiquidGlassBackdrop
import app.goke.ui.screens.CalendarScreen
import app.goke.ui.screens.TimetableScreen
import app.goke.ui.screens.TodayScreen
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.LocalPowerSaveMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi", application = SmokeTestApp::class)
class TabMountAndPagerGatingTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun seedSemester(app: GokeApp) {
        runBlocking {
            app.repo.load()
            val ts = System.currentTimeMillis()
            val today = LocalDate.now()
            val week1Monday = today.minusWeeks(2).with(DayOfWeek.MONDAY)
            val sem =
                Semester(
                    id = "sem-tab-gating-$ts",
                    name = "2026-2027-1",
                    week1Monday = week1Monday,
                    totalWeeks = 16,
                    isCurrent = true,
                    updatedAt = ts,
                )
            app.repo.commit(
                ChangeSet("cs-sem-gating-$ts", "seed", Source.MANUAL, ts, listOf(Change.Add(sem))),
                record = false,
            )
        }
    }

    private fun countOf(
        counts: ConcurrentHashMap<String, AtomicInteger>,
        key: String,
    ): Int = counts[key]?.get() ?: 0

    private fun keysWithPrefix(
        counts: ConcurrentHashMap<String, AtomicInteger>,
        prefix: String,
    ): Set<String> = counts.keys.filter { it.startsWith(prefix) }.toSet()

    @Test
    fun coldStartTabsMountsOnlyInitialTabAndHiddenVisitedTabSkipsSettingsRecomposition() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        seedSemester(app)
        val initialShowTeacher = app.settings.value.showTeacher
        val counts = ConcurrentHashMap<String, AtomicInteger>()
        lateinit var navRef: Nav

        rule.setContent {
            val nav = remember { Nav(initialTab = Tab.TIMETABLE) }
            navRef = nav
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            val motion = remember { RouteStackMotion(initialEntry = null) }
            val backdrop = rememberLiquidGlassBackdrop()
            GokeTheme(settings = Settings()) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalPowerSaveMode provides false,
                    LocalRecompositionCounter provides { key ->
                        counts.computeIfAbsent(key) { AtomicInteger(0) }.incrementAndGet()
                    },
                ) {
                    Tabs(
                        nav = nav,
                        onRoute = false,
                        undoVisible = false,
                        motion = motion,
                        backdrop = backdrop,
                    )
                }
            }
        }
        rule.waitForIdle()

        try {
            assertTrue("Initial TIMETABLE tab must mount", countOf(counts, "TimetableScreen") > 0)
            assertEquals("TODAY must not mount on cold start", 0, countOf(counts, "TodayScreen"))
            assertEquals("CALENDAR must not mount on cold start", 0, countOf(counts, "CalendarScreen"))
            assertEquals("TODO must not mount on cold start", 0, countOf(counts, "TodoScreen"))
            assertEquals("ME must not mount on cold start", 0, countOf(counts, "SettingsScreen"))

            // Advance past the old 500ms and 2,000ms prewarm windows: unvisited tabs must stay unmounted.
            rule.mainClock.advanceTimeBy(500L)
            rule.waitForIdle()
            rule.mainClock.advanceTimeBy(2_000L)
            rule.waitForIdle()

            assertEquals("TODAY must stay unmounted after 2500ms", 0, countOf(counts, "TodayScreen"))
            assertEquals("CALENDAR must stay unmounted after 2500ms", 0, countOf(counts, "CalendarScreen"))
            assertEquals("TODO must stay unmounted after 2500ms", 0, countOf(counts, "TodoScreen"))
            assertEquals("ME must stay unmounted after 2500ms", 0, countOf(counts, "SettingsScreen"))

            // Select TODAY: mounts on demand while other unvisited tabs remain unmounted.
            rule.runOnIdle { navRef.select(Tab.TODAY) }
            rule.waitForIdle()

            assertTrue("TODAY must mount when selected", countOf(counts, "TodayScreen") > 0)
            assertEquals("CALENDAR must still stay unmounted", 0, countOf(counts, "CalendarScreen"))
            assertEquals("TODO must still stay unmounted", 0, countOf(counts, "TodoScreen"))
            assertEquals("ME must still stay unmounted", 0, countOf(counts, "SettingsScreen"))

            // Switch back to TIMETABLE: TODAY stays mounted in tree but hidden.
            rule.runOnIdle { navRef.select(Tab.TIMETABLE) }
            rule.waitForIdle()
            val todayCountAtHide = countOf(counts, "TodayScreen")

            // Mutate settings while TODAY is hidden: TODAY must record zero recompositions.
            app.settings.update { it.copy(showTeacher = !initialShowTeacher) }
            rule.mainClock.advanceTimeBy(500L)
            rule.waitForIdle()

            assertEquals(
                "Hidden visited TODAY tab must trigger zero recompositions on settings change",
                todayCountAtHide,
                countOf(counts, "TodayScreen"),
            )

            // Switch back to TODAY: catches up immediately with the updated settings.
            rule.runOnIdle { navRef.select(Tab.TODAY) }
            rule.waitForIdle()

            assertTrue(
                "TODAY tab should recompose on first visible frame after offscreen settings update",
                countOf(counts, "TodayScreen") > todayCountAtHide,
            )
        } finally {
            app.settings.update { it.copy(showTeacher = initialShowTeacher) }
        }
    }

    @Test
    fun todayScreenGatesBeyondViewportOnVisibilityAndPowerSaveMode() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        seedSemester(app)
        val visibleState = mutableStateOf(false)
        val powerSaveState = mutableStateOf(false)
        val counts = ConcurrentHashMap<String, AtomicInteger>()

        rule.setContent {
            val nav = remember { Nav(initialTab = Tab.TODAY) }
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            val powerSave by powerSaveState
            GokeTheme(settings = Settings()) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalTabVisible provides visibleState,
                    LocalPowerSaveMode provides powerSave,
                    LocalRecompositionCounter provides { key ->
                        counts.computeIfAbsent(key) { AtomicInteger(0) }.incrementAndGet()
                    },
                ) {
                    TodayScreen()
                }
            }
        }
        rule.waitForIdle()

        // Hidden: beyondViewport stays 0 even after 2,000ms.
        rule.mainClock.advanceTimeBy(2_000L)
        rule.waitForIdle()
        assertEquals("TodayScreen must not promote beyondViewport while hidden", 0, countOf(counts, "TodayBeyondViewport:1"))
        assertEquals("TodayScreen should compose only 1 page while hidden", 1, keysWithPrefix(counts, "TodayDayPage:").size)

        // Visible + Power Save Mode: beyondViewport still stays 0.
        powerSaveState.value = true
        visibleState.value = true
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(2_000L)
        rule.waitForIdle()
        assertEquals("TodayScreen must not promote beyondViewport in Power Save Mode", 0, countOf(counts, "TodayBeyondViewport:1"))
        assertEquals("TodayScreen should compose only 1 page in Power Save Mode", 1, keysWithPrefix(counts, "TodayDayPage:").size)

        // Visible + Normal power mode: promotes to 1 after 350ms settle delay.
        powerSaveState.value = false
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(400L)
        rule.waitForIdle()
        assertTrue("TodayScreen should promote beyondViewport to 1 when visible in normal mode", countOf(counts, "TodayBeyondViewport:1") > 0)
        assertEquals("TodayScreen should compose 3 pages when beyondViewport == 1", 3, keysWithPrefix(counts, "TodayDayPage:").size)

        // Hide tab: beyondViewport resets to 0.
        val zeroBeforeHide = countOf(counts, "TodayBeyondViewport:0")
        visibleState.value = false
        rule.waitForIdle()
        assertTrue("TodayScreen must reset beyondViewport to 0 when hidden", countOf(counts, "TodayBeyondViewport:0") > zeroBeforeHide)

        // Show again + promote, then enable Power Save Mode: resets to 0.
        visibleState.value = true
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(400L)
        rule.waitForIdle()
        val zeroBeforePowerSave = countOf(counts, "TodayBeyondViewport:0")
        powerSaveState.value = true
        rule.waitForIdle()
        assertTrue("TodayScreen must reset beyondViewport to 0 when Power Save Mode turns on", countOf(counts, "TodayBeyondViewport:0") > zeroBeforePowerSave)
    }

    @Test
    fun calendarScreenGatesBeyondViewportAndPrefetchOnVisibilityAndPowerSaveMode() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        seedSemester(app)
        val visibleState = mutableStateOf(false)
        val powerSaveState = mutableStateOf(false)
        val counts = ConcurrentHashMap<String, AtomicInteger>()

        rule.setContent {
            val nav = remember { Nav(initialTab = Tab.CALENDAR) }
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            val powerSave by powerSaveState
            GokeTheme(settings = Settings()) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalTabVisible provides visibleState,
                    LocalPowerSaveMode provides powerSave,
                    LocalRecompositionCounter provides { key ->
                        counts.computeIfAbsent(key) { AtomicInteger(0) }.incrementAndGet()
                    },
                ) {
                    CalendarScreen()
                }
            }
        }
        rule.waitForIdle()

        // Hidden: beyondViewport stays 0 and PrefetchOffsets does not execute.
        rule.mainClock.advanceTimeBy(2_000L)
        rule.waitForIdle()
        assertEquals("CalendarScreen must not promote beyondViewport while hidden", 0, countOf(counts, "CalendarBeyondViewport:1"))
        assertEquals("CalendarScreen must not prefetch months while hidden", 0, keysWithPrefix(counts, "CalendarPrefetch:").size)
        assertEquals("CalendarScreen should compose only 1 MonthPage while hidden", 1, keysWithPrefix(counts, "MonthPage:").size)

        // Visible + Power Save Mode: beyondViewport stays 0 and PrefetchOffsets does not execute.
        powerSaveState.value = true
        visibleState.value = true
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(2_000L)
        rule.waitForIdle()
        assertEquals("CalendarScreen must not promote beyondViewport in Power Save Mode", 0, countOf(counts, "CalendarBeyondViewport:1"))
        assertEquals("CalendarScreen must not prefetch months in Power Save Mode", 0, keysWithPrefix(counts, "CalendarPrefetch:").size)
        assertEquals("CalendarScreen should compose only 1 MonthPage in Power Save Mode", 1, keysWithPrefix(counts, "MonthPage:").size)

        // Visible + Normal power mode: promotes to 1 after 350ms and runs 6-month prefetch on Dispatchers.Default.
        powerSaveState.value = false
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(400L)
        rule.waitForIdle()
        rule.waitUntil(timeoutMillis = 5_000L) {
            keysWithPrefix(counts, "CalendarPrefetch:").size == 6
        }
        assertTrue("CalendarScreen should promote beyondViewport to 1 when visible in normal mode", countOf(counts, "CalendarBeyondViewport:1") > 0)
        assertEquals("CalendarScreen should compose 3 MonthPages when beyondViewport == 1", 3, keysWithPrefix(counts, "MonthPage:").size)
        assertEquals("CalendarScreen should prefetch 6 neighboring months when visible in normal mode", 6, keysWithPrefix(counts, "CalendarPrefetch:").size)

        // Hide tab: beyondViewport resets to 0.
        val zeroBeforeHide = countOf(counts, "CalendarBeyondViewport:0")
        visibleState.value = false
        rule.waitForIdle()
        assertTrue("CalendarScreen must reset beyondViewport to 0 when hidden", countOf(counts, "CalendarBeyondViewport:0") > zeroBeforeHide)

        // Show again + promote, then enable Power Save Mode: resets to 0.
        visibleState.value = true
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(400L)
        rule.waitForIdle()
        val zeroBeforePowerSave = countOf(counts, "CalendarBeyondViewport:0")
        powerSaveState.value = true
        rule.waitForIdle()
        assertTrue(
            "CalendarScreen must reset beyondViewport to 0 when Power Save Mode turns on",
            countOf(counts, "CalendarBeyondViewport:0") > zeroBeforePowerSave,
        )
    }

    @Test
    fun timetableScreenGatesBeyondViewportOnVisibilityAndPowerSaveMode() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        seedSemester(app)
        val visibleState = mutableStateOf(false)
        val powerSaveState = mutableStateOf(false)
        val counts = ConcurrentHashMap<String, AtomicInteger>()

        rule.setContent {
            val nav = remember { Nav(initialTab = Tab.TIMETABLE) }
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            val powerSave by powerSaveState
            GokeTheme(settings = Settings()) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalTabVisible provides visibleState,
                    LocalPowerSaveMode provides powerSave,
                    LocalRecompositionCounter provides { key ->
                        counts.computeIfAbsent(key) { AtomicInteger(0) }.incrementAndGet()
                    },
                ) {
                    TimetableScreen(renderWallpaper = false)
                }
            }
        }
        rule.waitForIdle()

        // Hidden: beyondViewport stays 0 even after 2,000ms.
        rule.mainClock.advanceTimeBy(2_000L)
        rule.waitForIdle()
        assertEquals("TimetableScreen must not promote beyondViewport while hidden", 0, countOf(counts, "TimetableBeyondViewport:1"))
        assertEquals("TimetableScreen should compose only 1 WeekGrid while hidden", 1, keysWithPrefix(counts, "WeekGrid:").size)

        // Visible + Power Save Mode: beyondViewport still stays 0.
        powerSaveState.value = true
        visibleState.value = true
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(2_000L)
        rule.waitForIdle()
        assertEquals("TimetableScreen must not promote beyondViewport in Power Save Mode", 0, countOf(counts, "TimetableBeyondViewport:1"))
        assertEquals("TimetableScreen should compose only 1 WeekGrid in Power Save Mode", 1, keysWithPrefix(counts, "WeekGrid:").size)

        // Visible + Normal power mode: promotes to 1 after 600ms settle delay.
        powerSaveState.value = false
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(650L)
        rule.waitForIdle()
        assertTrue(
            "TimetableScreen should promote beyondViewport to 1 when visible in normal mode",
            countOf(counts, "TimetableBeyondViewport:1") > 0,
        )
        assertEquals("TimetableScreen should compose 3 WeekGrids when beyondViewport == 1", 3, keysWithPrefix(counts, "WeekGrid:").size)

        // Hide tab: beyondViewport resets to 0.
        val zeroBeforeHide = countOf(counts, "TimetableBeyondViewport:0")
        visibleState.value = false
        rule.waitForIdle()
        assertTrue("TimetableScreen must reset beyondViewport to 0 when hidden", countOf(counts, "TimetableBeyondViewport:0") > zeroBeforeHide)

        // Show again + promote, then enable Power Save Mode: resets to 0.
        visibleState.value = true
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(650L)
        rule.waitForIdle()
        val zeroBeforePowerSave = countOf(counts, "TimetableBeyondViewport:0")
        powerSaveState.value = true
        rule.waitForIdle()
        assertTrue(
            "TimetableScreen must reset beyondViewport to 0 when Power Save Mode turns on",
            countOf(counts, "TimetableBeyondViewport:0") > zeroBeforePowerSave,
        )
    }
}
