package app.goke.ui.screens

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.campus.WorkStudyAdapter
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Course
import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.Habit
import app.goke.core.model.PeriodTime
import app.goke.core.model.Semester
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.data.Settings
import app.goke.ui.LocalApp
import app.goke.ui.LocalRecompositionCounter
import app.goke.ui.LocalTabVisible
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi", application = SmokeTestApp::class)
class MeNavRowsGatingTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun mountRows(
        app: GokeApp,
        visibleState: MutableState<Boolean>,
        counts: MutableMap<String, Int>,
    ) {
        runBlocking { app.repo.load() }
        rule.setContent {
            GokeTheme(settings = Settings()) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalTabVisible provides visibleState,
                    LocalRecompositionCounter provides { key ->
                        counts[key] = (counts[key] ?: 0) + 1
                    },
                ) {
                    Column {
                        ExamsNavRow(onOpen = {})
                        CountdownsNavRow(onOpen = {})
                        WorkStudyNavRow(onOpen = {})
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun offscreenSnapshotMutationsSkipRowRecompositionAndRefreshWhenVisible() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val visibleState = mutableStateOf(true)
        val counts = mutableMapOf<String, Int>()

        mountRows(app, visibleState, counts)

        assertTrue("ExamsNavRow should compose initially", (counts["ExamsNavRow"] ?: 0) > 0)
        assertTrue("CountdownsNavRow should compose initially", (counts["CountdownsNavRow"] ?: 0) > 0)
        assertTrue("WorkStudyNavRow should compose initially", (counts["WorkStudyNavRow"] ?: 0) > 0)

        // Hide Tab.ME and settle.
        visibleState.value = false
        rule.waitForIdle()

        val examsRowAtHide = counts["ExamsNavRow"] ?: 0
        val examsComputeAtHide = counts["ExamsNavRowCompute"] ?: 0
        val countdownsRowAtHide = counts["CountdownsNavRow"] ?: 0
        val countdownsComputeAtHide = counts["CountdownsNavRowCompute"] ?: 0
        val workStudyRowAtHide = counts["WorkStudyNavRow"] ?: 0
        val workStudyComputeAtHide = counts["WorkStudyNavRowCompute"] ?: 0

        // Mutate Snapshot across semesters, courses, and events while Tab.ME is hidden.
        val now = LocalDateTime.now()
        val today = now.toLocalDate()
        val workedDate = if (today.dayOfMonth > 1) today.minusDays(1) else today
        val shiftStart = if (today.dayOfMonth > 1) LocalTime.of(8, 0) else LocalTime.of(0, 0)
        val shiftEnd =
            if (today.dayOfMonth > 1) {
                LocalTime.of(10, 0)
            } else {
                now.toLocalTime().minusMinutes(1).coerceAtLeast(LocalTime.of(0, 1))
            }
        val expectedHours = Duration.between(shiftStart, shiftEnd).toMinutes() / 60.0
        val week1Monday = workedDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val ts = System.currentTimeMillis()
        val semId = "sem-me-gating-$ts"

        runBlocking {
            app.repo.commit(
                ChangeSet(
                    "cs-me-gating-offscreen-$ts",
                    "me-gating-offscreen",
                    Source.MANUAL,
                    ts,
                    listOf(
                        Change.Add(
                            Semester(
                                id = semId,
                                name = "Test Semester",
                                week1Monday = week1Monday,
                                totalWeeks = 20,
                                periods = listOf(PeriodTime(1, shiftStart, shiftEnd)),
                                isCurrent = true,
                                updatedAt = ts,
                            ),
                        ),
                        Change.Add(
                            Course(
                                id = "shift-$ts",
                                semesterId = semId,
                                name = "Library Shift",
                                dayOfWeek = workedDate.dayOfWeek.value,
                                startPeriod = 1,
                                endPeriod = 1,
                                weeks = setOf(1),
                                kind = EventKind.SHIFT,
                                updatedAt = ts,
                            ),
                        ),
                        Change.Add(
                            Event(
                                id = "exam-event-$ts",
                                title = "Calculus Final",
                                start = now.plusDays(2),
                                end = now.plusDays(2).plusHours(2),
                                kind = EventKind.EXAM,
                                updatedAt = ts,
                            ),
                        ),
                        Change.Add(
                            Event(
                                id = "countdown-event-$ts",
                                title = "Winter Break",
                                start = today.plusDays(5).atStartOfDay(),
                                end = today.plusDays(5).atTime(23, 59),
                                allDay = true,
                                kind = EventKind.COUNTDOWN,
                                updatedAt = ts,
                            ),
                        ),
                    ),
                ),
            )
        }
        rule.mainClock.advanceTimeBy(1_000L)
        rule.waitForIdle()

        assertEquals("ExamsNavRow must not recompose offscreen", examsRowAtHide, counts["ExamsNavRow"] ?: 0)
        assertEquals("ExamsNavRow must not recompute offscreen", examsComputeAtHide, counts["ExamsNavRowCompute"] ?: 0)
        assertEquals("CountdownsNavRow must not recompose offscreen", countdownsRowAtHide, counts["CountdownsNavRow"] ?: 0)
        assertEquals("CountdownsNavRow must not recompute offscreen", countdownsComputeAtHide, counts["CountdownsNavRowCompute"] ?: 0)
        assertEquals("WorkStudyNavRow must not recompose offscreen", workStudyRowAtHide, counts["WorkStudyNavRow"] ?: 0)
        assertEquals("WorkStudyNavRow must not recompute offscreen", workStudyComputeAtHide, counts["WorkStudyNavRowCompute"] ?: 0)

        // Show Tab.ME: liveSnapshot() catches up immediately and refreshes all three badges.
        visibleState.value = true
        rule.waitForIdle()

        assertTrue("ExamsNavRow should recompose when visible", (counts["ExamsNavRow"] ?: 0) > examsRowAtHide)
        assertTrue("ExamsNavRow should recompute when visible", (counts["ExamsNavRowCompute"] ?: 0) > examsComputeAtHide)
        assertTrue("CountdownsNavRow should recompose when visible", (counts["CountdownsNavRow"] ?: 0) > countdownsRowAtHide)
        assertTrue("CountdownsNavRow should recompute when visible", (counts["CountdownsNavRowCompute"] ?: 0) > countdownsComputeAtHide)
        assertTrue("WorkStudyNavRow should recompose when visible", (counts["WorkStudyNavRow"] ?: 0) > workStudyRowAtHide)
        assertTrue("WorkStudyNavRow should recompute when visible", (counts["WorkStudyNavRowCompute"] ?: 0) > workStudyComputeAtHide)

        rule.onNodeWithText(app.getString(R.string.exams_nav_upcoming, 1)).assertIsDisplayed()
        // Both COUNTDOWN and EXAM events are counted by CountdownSchedule.build.
        rule.onNodeWithText(app.getString(R.string.countdowns_nav_count, 2)).assertIsDisplayed()
        rule
            .onNodeWithText(app.getString(R.string.work_study_nav_summary, formatWorkStudyHours(expectedHours)))
            .assertIsDisplayed()
    }

    @Test
    fun visibleRowsSkipRecomputationOnUnrelatedSnapshotEdits() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val visibleState = mutableStateOf(true)
        val counts = mutableMapOf<String, Int>()

        mountRows(app, visibleState, counts)

        val examsCompute0 = counts["ExamsNavRowCompute"] ?: 0
        val countdownsCompute0 = counts["CountdownsNavRowCompute"] ?: 0
        val workStudyCompute0 = counts["WorkStudyNavRowCompute"] ?: 0

        // 1. Adding a Habit changes Snapshot.habits only: none of the three rows consume habits.
        val ts1 = System.currentTimeMillis()
        runBlocking {
            app.repo.commit(
                ChangeSet(
                    "cs-unrelated-habit-$ts1",
                    "unrelated-habit",
                    Source.MANUAL,
                    ts1,
                    listOf(Change.Add(Habit(id = "habit-$ts1", name = "Drink Water", updatedAt = ts1))),
                ),
            )
        }
        rule.waitForIdle()

        assertEquals("ExamsNavRow must skip recomputation on habit edit", examsCompute0, counts["ExamsNavRowCompute"] ?: 0)
        assertEquals("CountdownsNavRow must skip recomputation on habit edit", countdownsCompute0, counts["CountdownsNavRowCompute"] ?: 0)
        assertEquals("WorkStudyNavRow must skip recomputation on habit edit", workStudyCompute0, counts["WorkStudyNavRowCompute"] ?: 0)

        // 2. Adding a Task changes Snapshot.tasks only: CountdownsNavRow and WorkStudyNavRow must skip recomputation.
        val ts2 = ts1 + 1
        runBlocking {
            app.repo.commit(
                ChangeSet(
                    "cs-unrelated-task-$ts2",
                    "unrelated-task",
                    Source.MANUAL,
                    ts2,
                    listOf(Change.Add(Task(id = "task-$ts2", title = "Read Notes", updatedAt = ts2))),
                ),
            )
        }
        rule.waitForIdle()

        assertTrue("ExamsNavRow consumes snap.tasks and should recompute", (counts["ExamsNavRowCompute"] ?: 0) > examsCompute0)
        assertEquals("CountdownsNavRow must skip recomputation on task edit", countdownsCompute0, counts["CountdownsNavRowCompute"] ?: 0)
        assertEquals("WorkStudyNavRow must skip recomputation on task edit", workStudyCompute0, counts["WorkStudyNavRowCompute"] ?: 0)

        // 3. Adding a countdown Event changes Snapshot.events only: WorkStudyNavRow must skip recomputation.
        val examsComputeAfterTask = counts["ExamsNavRowCompute"] ?: 0
        val ts3 = ts2 + 1
        val targetDate = LocalDate.now().plusDays(10)
        runBlocking {
            app.repo.commit(
                ChangeSet(
                    "cs-countdown-event-$ts3",
                    "countdown-event",
                    Source.MANUAL,
                    ts3,
                    listOf(
                        Change.Add(
                            Event(
                                id = "countdown-$ts3",
                                title = "Project Demo",
                                start = targetDate.atStartOfDay(),
                                end = targetDate.atTime(23, 59),
                                allDay = true,
                                kind = EventKind.COUNTDOWN,
                                updatedAt = ts3,
                            ),
                        ),
                    ),
                ),
            )
        }
        rule.waitForIdle()

        assertTrue("ExamsNavRow consumes snap.events and should recompute", (counts["ExamsNavRowCompute"] ?: 0) > examsComputeAfterTask)
        assertTrue("CountdownsNavRow consumes snap.events and should recompute", (counts["CountdownsNavRowCompute"] ?: 0) > countdownsCompute0)
        assertEquals("WorkStudyNavRow must skip recomputation on event edit", workStudyCompute0, counts["WorkStudyNavRowCompute"] ?: 0)
        rule.onNodeWithText(app.getString(R.string.countdowns_nav_count, 1)).assertIsDisplayed()
    }

    @Test
    fun offscreenSettingsMutationsSkipWorkStudyAndRepairNavRowsAndGateHydrate() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        runBlocking { app.repo.load() }
        val initialWage = app.settings.value.workStudyHourlyWage
        val initialRepairPrefs = app.settings.value.repairDraftPrefs
        val hydrateCalls = AtomicInteger(0)
        val delegate = app.workStudy
        val recordingWorkStudy =
            object : WorkStudyAdapter by delegate {
                override val isSupported: Boolean = true

                override fun hydrate() {
                    hydrateCalls.incrementAndGet()
                }
            }
        app.setWorkStudyForTest(recordingWorkStudy)

        val visibleState = mutableStateOf(false)
        val counts = mutableMapOf<String, Int>()
        try {
            rule.setContent {
                GokeTheme(settings = Settings()) {
                    CompositionLocalProvider(
                        LocalApp provides app,
                        LocalTabVisible provides visibleState,
                        LocalRecompositionCounter provides { key ->
                            counts[key] = (counts[key] ?: 0) + 1
                        },
                    ) {
                        Column {
                            WorkStudyNavRow(onOpen = {})
                            ErkeNavRow(onOpen = {})
                            RepairNavRow(onOpen = {})
                        }
                    }
                }
            }
            rule.waitForIdle()

            assertEquals("WorkStudyNavRow must not hydrate while tab is hidden", 0, hydrateCalls.get())
            val workStudyRowAtHide = counts["WorkStudyNavRow"] ?: 0
            val repairRowAtHide = counts["RepairNavRow"] ?: 0

            app.settings.update {
                it.copy(
                    workStudyHourlyWage = initialWage + 5f,
                    repairDraftPrefs =
                        it.repairDraftPrefs.copy(
                            locallyCompletedOrderIds = it.repairDraftPrefs.locallyCompletedOrderIds + "order-gating-test",
                        ),
                )
            }
            rule.mainClock.advanceTimeBy(1_000L)
            rule.waitForIdle()

            assertEquals("WorkStudyNavRow must not recompose offscreen on settings update", workStudyRowAtHide, counts["WorkStudyNavRow"] ?: 0)
            assertEquals("RepairNavRow must not recompose offscreen on settings update", repairRowAtHide, counts["RepairNavRow"] ?: 0)
            assertEquals("WorkStudyNavRow must still not hydrate while hidden", 0, hydrateCalls.get())

            visibleState.value = true
            rule.waitForIdle()

            assertTrue("WorkStudyNavRow must hydrate once visible", hydrateCalls.get() > 0)
            assertTrue("WorkStudyNavRow should recompose when visible", (counts["WorkStudyNavRow"] ?: 0) > workStudyRowAtHide)
            assertTrue("RepairNavRow should recompose when visible", (counts["RepairNavRow"] ?: 0) > repairRowAtHide)
        } finally {
            app.setWorkStudyForTest(null)
            app.settings.update {
                it.copy(
                    workStudyHourlyWage = initialWage,
                    repairDraftPrefs = initialRepairPrefs,
                )
            }
        }
    }
}
