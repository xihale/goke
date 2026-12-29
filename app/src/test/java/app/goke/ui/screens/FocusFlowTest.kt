package app.goke.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.down
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.moveTo
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.up
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.focus.FocusPhase
import app.goke.core.model.Course
import app.goke.core.model.FocusMode
import app.goke.core.model.FocusSession
import app.goke.core.model.FocusSessionStatus
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.data.CURRENT_TELEMETRY_NOTICE_VERSION
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.focus.CompletedFocusBanner
import app.goke.focus.FocusAmbientPlaybackState
import app.goke.focus.FocusAmbientSound
import app.goke.focus.FocusTimerUiState
import app.goke.ui.Actions
import app.goke.ui.GokeRoot
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.LocalRecompositionCounter
import app.goke.ui.Nav
import app.goke.ui.Route
import app.goke.ui.Tab
import app.goke.ui.rememberNav
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.LocalReduceMotion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class FocusFlowTest {
    @get:Rule val rule = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    @After
    fun tearDown() {
        app.focusTimer.cancelActive()
        app.focusTimer.dismissBanner()
    }

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val tmpFile = File("/tmp/$name.png")
        tmpFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Expected non-empty screenshot $name", tmpFile.exists() && tmpFile.length() > 5_000L)
    }

    private fun seedTasksAndClearSessions(tasks: List<Task>) {
        runBlocking {
            app.repo.load()
            val snap = app.repo.snapshot.value
            val changes =
                buildList<Change> {
                    snap.tasks.forEach { add(Change.Remove(it)) }
                    snap.focusSessions.forEach { add(Change.Remove(it)) }
                    tasks.forEach { add(Change.Add(it)) }
                }
            if (changes.isNotEmpty()) {
                app.repo.commit(
                    ChangeSet("seed-focus-${System.nanoTime()}", "seed", Source.MANUAL, System.currentTimeMillis(), changes),
                    record = false,
                )
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun backdateActiveTimerByMinutes(minutes: Int) {
        val field =
            app.focusTimer.javaClass
                .getDeclaredField("_state")
                .apply { isAccessible = true }
        val flow = field.get(app.focusTimer) as MutableStateFlow<FocusTimerUiState>
        val cur = flow.value
        val active = requireNotNull(cur.active)
        val deltaMs = minutes * 60_000L
        flow.value = cur.copy(active = active.copy(startedAtMs = active.startedAtMs - deltaMs))
    }

    @Suppress("UNCHECKED_CAST")
    private fun setFocusTimerNowMs(nowMs: Long) {
        val field =
            app.focusTimer.javaClass
                .getDeclaredField("_nowMs")
                .apply { isAccessible = true }
        val flow = field.get(app.focusTimer) as MutableStateFlow<Long>
        flow.value = nowMs
    }

    @Test
    fun rootFocusPillAppearsOutsideFocusTimerTogglesPauseNavigatesAndClears() {
        val today = LocalDate.now()
        val task = Task(id = "t-focus-pill", title = "整理数据结构笔记", due = today.atStartOfDay(), dueHasTime = false)
        seedTasksAndClearSessions(listOf(task))
        app.settings.update {
            it.copy(
                darkMode = DarkMode.LIGHT,
                telemetryNoticeVersion = CURRENT_TELEMETRY_NOTICE_VERSION,
            )
        }
        app.focusTimer.start(
            taskId = task.id,
            taskTitle = task.title,
            courseId = null,
            courseName = null,
            mode = FocusMode.POMODORO,
            workMinutes = 25,
        )

        lateinit var navRef: Nav
        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODAY)
            navRef = nav
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                GokeRoot(
                    app = app,
                    incoming = null,
                    initialTab = Tab.TODAY,
                    nav = nav,
                    onIncomingHandled = {},
                )
            }
        }
        rule.waitUntil(5_000) { app.repo.ready.value }
        rule.waitForIdle()

        // Floating pill is visible on Today tab
        rule.onNodeWithTag("focus_return_pill").assertIsDisplayed()
        saveShot("focus_root_return_pill")

        // Pause and resume in place via pill toggle button
        rule.onNodeWithTag("focus_return_pill_toggle").performClick()
        rule.waitForIdle()
        assertFalse(
            app.focusTimer.state.value.active!!
                .isRunning,
        )

        rule.onNodeWithTag("focus_return_pill_toggle").performClick()
        rule.waitForIdle()
        assertTrue(
            app.focusTimer.state.value.active!!
                .isRunning,
        )

        // Tapping the pill pushes Route.FocusTimer and hides the pill
        rule.onNodeWithTag("focus_return_pill").performClick()
        rule.waitForIdle()
        assertEquals(Route.FocusTimer(task.id), navRef.topEntry?.route)
        rule.onAllNodesWithTag("focus_return_pill").assertCountEquals(0)

        // Popping back shows the pill again
        rule.runOnIdle { navRef.pop() }
        rule.waitForIdle()
        rule.onNodeWithTag("focus_return_pill").assertIsDisplayed()

        // Discarding clears the pill immediately
        rule.runOnIdle { app.focusTimer.cancelActive() }
        rule.waitForIdle()
        rule.onAllNodesWithTag("focus_return_pill").assertCountEquals(0)
    }

    @Test
    fun gokeRootDoesNotRecomposeOnFocusTimerNowMsTicks() {
        val today = LocalDate.now()
        val task = Task(id = "t-root-recomp", title = "操作系统复习", due = today.atStartOfDay(), dueHasTime = false)
        seedTasksAndClearSessions(listOf(task))
        app.settings.update {
            it.copy(
                darkMode = DarkMode.LIGHT,
                telemetryNoticeVersion = CURRENT_TELEMETRY_NOTICE_VERSION,
            )
        }
        app.focusTimer.start(
            taskId = task.id,
            taskTitle = task.title,
            courseId = null,
            courseName = null,
            mode = FocusMode.POMODORO,
            workMinutes = 25,
        )
        val startedAtMs = requireNotNull(app.focusTimer.state.value.active).startedAtMs
        setFocusTimerNowMs(startedAtMs)

        val counts = mutableMapOf<String, Int>()
        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODAY)
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(
                    LocalRecompositionCounter provides { key ->
                        counts[key] = (counts[key] ?: 0) + 1
                    },
                ) {
                    GokeRoot(
                        app = app,
                        incoming = null,
                        initialTab = Tab.TODAY,
                        nav = nav,
                        onIncomingHandled = {},
                    )
                }
            }
        }
        rule.waitUntil(5_000) { app.repo.ready.value }
        rule.mainClock.advanceTimeBy(1_000L)
        rule.waitForIdle()

        rule.onNodeWithTag("focus_return_pill").assertIsDisplayed()
        rule.onNodeWithTag("focus_return_pill").assertContentDescriptionContains("25:00", substring = true)
        rule.onNodeWithText("25:00").assertIsDisplayed()
        val rootBaseline = counts["GokeRoot"] ?: 0
        val pillBaseline = counts["FocusReturnPill"] ?: 0
        val pillClockBaseline = counts["FocusReturnPillClockText"] ?: 0
        assertTrue("GokeRoot should have composed initially", rootBaseline > 0)
        assertTrue("FocusReturnPill should have composed initially", pillBaseline > 0)
        assertTrue("FocusReturnPillClockText should have composed initially", pillClockBaseline > 0)

        val expectedClocks = listOf("24:59", "24:58", "24:57")
        expectedClocks.forEachIndexed { idx, expectedText ->
            rule.runOnIdle { setFocusTimerNowMs(startedAtMs + (idx + 1) * 1_000L) }
            rule.waitForIdle()
            rule.onNodeWithText(expectedText).assertIsDisplayed()
            rule.onNodeWithTag("focus_return_pill").assertContentDescriptionContains(expectedText, substring = true)
        }

        assertEquals(
            "GokeRoot must not recompose across focus timer nowMs ticks",
            rootBaseline,
            counts["GokeRoot"] ?: 0,
        )
        assertEquals(
            "FocusReturnPill must not recompose across focus timer nowMs ticks",
            pillBaseline,
            counts["FocusReturnPill"] ?: 0,
        )
        assertTrue(
            "FocusReturnPillClockText should recompose on nowMs ticks",
            (counts["FocusReturnPillClockText"] ?: 0) >= pillClockBaseline + expectedClocks.size,
        )
    }

    @Test
    fun focusTimerScreenNonClockSectionsDoNotRecomposeOnNowMsTicks() {
        val task = Task(id = "t-screen-recomp", title = "计算机网络实验")
        seedTasksAndClearSessions(listOf(task))
        app.focusTimer.start(
            taskId = task.id,
            taskTitle = task.title,
            courseId = null,
            courseName = null,
            mode = FocusMode.POMODORO,
            workMinutes = 25,
        )
        val startedAtMs = requireNotNull(app.focusTimer.state.value.active).startedAtMs
        setFocusTimerNowMs(startedAtMs)

        val counts = mutableMapOf<String, Int>()
        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODO)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalRecompositionCounter provides { key ->
                        counts[key] = (counts[key] ?: 0) + 1
                    },
                ) {
                    FocusTimerScreen(taskId = task.id, onBack = {})
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText("25:00").assertIsDisplayed()
        val screenBaseline = counts["FocusTimerScreen"] ?: 0
        val readoutBaseline = counts["FocusTimerClockReadout"] ?: 0
        val ringBaseline = counts["FocusTimerProgressRing"] ?: 0
        val textBaseline = counts["FocusTimerClockText"] ?: 0
        assertTrue("FocusTimerScreen should have composed initially", screenBaseline > 0)
        assertTrue("FocusTimerClockReadout should have composed initially", readoutBaseline > 0)
        assertTrue("FocusTimerProgressRing should have composed initially", ringBaseline > 0)
        assertTrue("FocusTimerClockText should have composed initially", textBaseline > 0)

        val expectedClocks = listOf("24:59", "24:58", "24:57")
        expectedClocks.forEachIndexed { idx, expectedText ->
            rule.runOnIdle { setFocusTimerNowMs(startedAtMs + (idx + 1) * 1_000L) }
            rule.waitForIdle()
            rule.onNodeWithText(expectedText).assertIsDisplayed()
        }

        assertEquals(
            "FocusTimerScreen root must not recompose across nowMs ticks",
            screenBaseline,
            counts["FocusTimerScreen"] ?: 0,
        )
        assertEquals(
            "FocusTimerClockReadout container must not recompose across nowMs ticks",
            readoutBaseline,
            counts["FocusTimerClockReadout"] ?: 0,
        )
        assertEquals(
            "FocusTimerProgressRing must not recompose across nowMs ticks",
            ringBaseline,
            counts["FocusTimerProgressRing"] ?: 0,
        )
        assertTrue(
            "FocusTimerClockText should recompose on each nowMs tick",
            (counts["FocusTimerClockText"] ?: 0) >= textBaseline + expectedClocks.size,
        )

        // Open cancel confirmation dialog and verify ticks update dialog without recomposing FocusTimerScreen
        rule.onNodeWithTag("focus_cancel_btn").performClick()
        rule.waitForIdle()
        val screenWithDialog = counts["FocusTimerScreen"] ?: 0
        val dialogBaseline = counts["FocusCancelConfirmDialog"] ?: 0
        assertTrue("FocusCancelConfirmDialog should have composed when open", dialogBaseline > 0)

        rule.runOnIdle { setFocusTimerNowMs(startedAtMs + 4_000L) }
        rule.waitForIdle()
        assertEquals(
            "FocusTimerScreen must not recompose when cancel dialog ticks",
            screenWithDialog,
            counts["FocusTimerScreen"] ?: 0,
        )
        assertTrue(
            "FocusCancelConfirmDialog should recompose on nowMs tick",
            (counts["FocusCancelConfirmDialog"] ?: 0) > dialogBaseline,
        )
    }

    @Test
    fun cancelButtonOpensConfirmationDialogAndSupportsKeepSaveAndDiscard() {
        val task = Task(id = "t-cancel-guard", title = "线性代数习题")
        seedTasksAndClearSessions(listOf(task))
        app.focusTimer.start(
            taskId = task.id,
            taskTitle = task.title,
            courseId = null,
            courseName = null,
            mode = FocusMode.STOPWATCH,
        )
        backdateActiveTimerByMinutes(5)

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODO)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    FocusTimerScreen(taskId = task.id, onBack = {})
                }
            }
        }
        rule.waitForIdle()

        // First tap on cancel opens confirmation dialog without discarding
        rule.onNodeWithTag("focus_cancel_btn").performClick()
        rule.waitForIdle()
        assertNotNull(app.focusTimer.state.value.active)
        rule.onNodeWithTag("focus_cancel_dialog_keep").assertIsDisplayed()
        rule.onNodeWithTag("focus_cancel_dialog_save").assertIsDisplayed()
        rule.onNodeWithTag("focus_cancel_dialog_discard").assertIsDisplayed()
        saveShot("focus_cancel_confirm_dialog")

        // Keep focusing dismisses dialog and keeps active timer
        rule.onNodeWithTag("focus_cancel_dialog_keep").performClick()
        rule.waitForIdle()
        assertNotNull(app.focusTimer.state.value.active)
        rule.onAllNodesWithTag("focus_cancel_dialog_keep").assertCountEquals(0)

        // Stop and save persists the 5-minute session
        rule.onNodeWithTag("focus_cancel_btn").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("focus_cancel_dialog_save").performClick()
        rule.waitUntil(5_000) {
            app.focusTimer.state.value.active == null &&
                app.repo.snapshot.value
                    .live()
                    .focusSessions.size == 1
        }
        assertEquals(
            5,
            app.repo.snapshot.value
                .live()
                .focusSessions
                .single()
                .focusedMinutes,
        )

        // Start again and choose discard -> clears without adding another session
        rule.runOnIdle {
            app.focusTimer.start(
                taskId = task.id,
                taskTitle = task.title,
                courseId = null,
                courseName = null,
                mode = FocusMode.STOPWATCH,
            )
            backdateActiveTimerByMinutes(3)
        }
        rule.waitForIdle()
        rule.onNodeWithTag("focus_cancel_btn").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("focus_cancel_dialog_discard").performClick()
        rule.waitForIdle()
        assertNull(app.focusTimer.state.value.active)
        assertEquals(
            1,
            app.repo.snapshot.value
                .live()
                .focusSessions.size,
        )
    }

    @Test
    fun focusTimerEmptyStateAllowsPickingIncompleteTask() {
        val openTask = Task(id = "t-open-1", title = "完成算法实验")
        val doneTask = Task(id = "t-done-1", title = "已提交的作业", done = true)
        seedTasksAndClearSessions(listOf(openTask, doneTask))

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODO)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    FocusTimerScreen(taskId = null, onBack = {})
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithTag("focus_timer_pick_task_btn").assertIsDisplayed().performClick()
        rule.waitForIdle()

        rule.onNodeWithTag("focus_picker_task_${openTask.id}").assertIsDisplayed()
        rule.onAllNodesWithTag("focus_picker_task_${doneTask.id}").assertCountEquals(0)

        rule.onNodeWithTag("focus_picker_task_${openTask.id}").performClick()
        rule.waitForIdle()

        rule.onNodeWithText(openTask.title).assertIsDisplayed()
    }

    @Test
    fun focusStatsZeroSessionCardAllowsPickingTaskAndOpensTimer() {
        val openTask = Task(id = "t-stats-open", title = "复习操作系统")
        seedTasksAndClearSessions(listOf(openTask))

        lateinit var navRef: Nav
        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODO)
            navRef = nav
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    FocusStatsScreen(onBack = {})
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithTag("focus_stats_pick_task_btn").assertIsDisplayed()
        saveShot("focus_stats_empty_cta")
        rule.onNodeWithTag("focus_stats_pick_task_btn").performClick()
        rule.waitForIdle()

        rule.onNodeWithTag("focus_picker_task_${openTask.id}").assertIsDisplayed().performClick()
        rule.waitForIdle()

        assertEquals(Route.FocusTimer(openTask.id), navRef.topEntry?.route)
    }

    private fun seedFocusHistory(
        courses: List<Course>,
        tasks: List<Task>,
        sessions: List<FocusSession>,
    ) {
        runBlocking {
            app.repo.load()
            val snap = app.repo.snapshot.value
            val changes =
                buildList<Change> {
                    snap.courses.forEach { add(Change.Remove(it)) }
                    snap.tasks.forEach { add(Change.Remove(it)) }
                    snap.focusSessions.forEach { add(Change.Remove(it)) }
                    courses.forEach { add(Change.Add(it)) }
                    tasks.forEach { add(Change.Add(it)) }
                    sessions.forEach { add(Change.Add(it)) }
                }
            if (changes.isNotEmpty()) {
                app.repo.commit(
                    ChangeSet("seed-focus-history-${System.nanoTime()}", "seed", Source.MANUAL, System.currentTimeMillis(), changes),
                    record = false,
                )
            }
        }
    }

    @Test
    fun focusStatsLazyColumnVirtualizesLargeHistoryScrollsAndDeletes() {
        val courseMath =
            Course(
                id = "c-math",
                semesterId = "sem-1",
                name = "高等数学",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1, 2),
                colorIndex = 0,
            )
        val courseCs =
            Course(
                id = "c-cs",
                semesterId = "sem-1",
                name = "操作系统",
                dayOfWeek = 2,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(1, 2),
                colorIndex = 1,
            )
        val taskMath = Task(id = "t-math", title = "微积分习题", courseId = courseMath.id, estimateMinutes = 120)
        val taskCs = Task(id = "t-cs", title = "进程调度实验", courseId = courseCs.id, estimateMinutes = 180)
        val taskUnlinked = Task(id = "t-unlinked", title = "英语阅读打卡")

        val totalSessions = 120
        val nowMs = System.currentTimeMillis()
        val tasks = listOf(taskMath, taskCs, taskUnlinked)
        val sessions =
            (0 until totalSessions).map { idx ->
                val task = tasks[idx % tasks.size]
                val startedAt = nowMs - (idx + 1) * 3_600_000L
                FocusSession(
                    id = "s-$idx",
                    taskId = task.id,
                    courseId = task.courseId,
                    mode = if (idx % 2 == 0) FocusMode.POMODORO else FocusMode.STOPWATCH,
                    startedAt = startedAt,
                    endedAt = startedAt + 10 * 60_000L,
                    focusedMinutes = 10,
                    status = FocusSessionStatus.COMPLETED,
                )
            }
        seedFocusHistory(listOf(courseMath, courseCs), tasks, sessions)

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODO)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    FocusStatsScreen(onBack = {})
                }
            }
        }
        rule.waitForIdle()

        // Top metrics reflect all 120 sessions
        rule.onNodeWithText(app.getString(R.string.focus_stats_sessions_count, totalSessions)).assertIsDisplayed()
        saveShot("focus_stats_lazy_top")

        // Off-screen older timeline row is not composed initially
        val oldestId = "s-${totalSessions - 1}"
        rule.onNodeWithTag("focus_timeline_row_$oldestId").assertDoesNotExist()

        // Scrolling reaches the oldest timeline row
        rule.onNodeWithTag("focus_stats_list").performScrollToKey("session-$oldestId")
        rule.waitForIdle()
        rule.onNodeWithTag("focus_timeline_row_$oldestId").assertIsDisplayed()
        saveShot("focus_stats_lazy_scrolled")

        // Deleting a session updates repository state and top totals
        rule.onNodeWithTag("focus_timeline_delete_$oldestId").performClick()
        rule.waitUntil(5_000) {
            app.repo.snapshot.value
                .live()
                .focusSessions.size == totalSessions - 1
        }
        rule.waitForIdle()
        rule.onNodeWithTag("focus_timeline_row_$oldestId").assertDoesNotExist()

        rule.onNodeWithTag("focus_stats_list").performScrollToKey("metrics")
        rule.waitForIdle()
        rule.onNodeWithText(app.getString(R.string.focus_stats_sessions_count, totalSessions - 1)).assertIsDisplayed()
    }

    @Test
    fun todayScreenTaskRowLaunchesFocusTimer() {
        val today = LocalDate.now()
        val task = Task(id = "t-today-focus", title = "准备高数小测", due = today.atStartOfDay(), dueHasTime = false)
        seedTasksAndClearSessions(listOf(task))

        lateinit var navRef: Nav
        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODAY)
            navRef = nav
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    TodayScreen()
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithTag("task_focus_btn_${task.id}").assertIsDisplayed().performClick()
        rule.waitForIdle()

        assertEquals(Route.FocusTimer(task.id), navRef.topEntry?.route)
    }

    @Test
    fun settingsSearchResolvesFocusTimerAndFocusStatsRoutes() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val catalog = buildSettingsSearchCatalog(ctx)

        val timerZh = searchSettings("专注计时", catalog)
        assertTrue(timerZh.any { it.item.route == Route.FocusTimer() })

        val timerEn = searchSettings("pomodoro", catalog)
        assertTrue(timerEn.any { it.item.route == Route.FocusTimer() })

        val statsZh = searchSettings("专注统计", catalog)
        assertTrue(statsZh.any { it.item.route == Route.FocusStats })

        val statsEn = searchSettings("focus stats", catalog)
        assertTrue(statsEn.any { it.item.route == Route.FocusStats })
    }

    @Suppress("UNCHECKED_CAST")
    private fun setCompletedBanner(banner: CompletedFocusBanner?) {
        val field =
            app.focusTimer.javaClass
                .getDeclaredField("_state")
                .apply { isAccessible = true }
        val flow = field.get(app.focusTimer) as MutableStateFlow<FocusTimerUiState>
        flow.value = flow.value.copy(completedBanner = banner)
    }

    @Test
    fun focusTimerTransitionsAnimateIdleActiveBreakAndBannerStates() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val task = Task(id = "t-motion-flow", title = "撰写编译原理实验报告")
        seedTasksAndClearSessions(listOf(task))

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODO)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    FocusTimerScreen(taskId = task.id, onBack = {})
                }
            }
        }
        rule.waitForIdle()

        // Idle Pomodoro state: presets and start button visible
        rule.onNodeWithText(ctx.getString(R.string.focus_work_minutes)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.focus_start)).assertIsDisplayed()
        saveShot("focus_timer_idle")

        // Start Pomodoro -> presets collapse, active controls appear, progress ring advances
        rule.runOnIdle {
            app.focusTimer.start(
                taskId = task.id,
                taskTitle = task.title,
                courseId = null,
                courseName = null,
                mode = FocusMode.POMODORO,
                workMinutes = 25,
                breakMinutes = 5,
            )
            backdateActiveTimerByMinutes(10)
            app.focusTimer.refreshNow()
        }
        rule.waitForIdle()

        rule.onNodeWithTag("focus_cancel_btn").assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.focus_phase_work)).assertIsDisplayed()
        saveShot("focus_timer_active")

        // Completion banner enters and then dismisses cleanly
        rule.runOnIdle {
            app.focusTimer.cancelActive()
            setCompletedBanner(
                CompletedFocusBanner(
                    taskId = task.id,
                    taskTitle = task.title,
                    focusedMinutes = 25,
                    breakMinutes = 5,
                    fromBreak = false,
                ),
            )
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.focus_completed_title)).assertIsDisplayed()
        saveShot("focus_timer_banner")

        // Start break from banner -> switches ring color & phase label to break
        rule.onNodeWithText(ctx.getString(R.string.focus_start_break, 5)).performClick()
        rule.waitForIdle()
        assertEquals(
            FocusPhase.BREAK,
            app.focusTimer.state.value.active
                ?.phase,
        )
        rule.onNodeWithText(ctx.getString(R.string.focus_phase_break)).assertIsDisplayed()
    }

    @Test
    fun focusTimerReduceMotionSnapsTransitionsWithoutIntermediateFrames() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val task = Task(id = "t-reduce-motion", title = "概率论习题整理")
        seedTasksAndClearSessions(listOf(task))

        rule.mainClock.autoAdvance = false
        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODO)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalReduceMotion provides true,
                ) {
                    FocusTimerScreen(taskId = task.id, onBack = {})
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()

        rule.onNodeWithText(ctx.getString(R.string.focus_start)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.focus_work_minutes)).assertIsDisplayed()

        // Start timer -> under reduce motion, snaps immediately on next frame
        app.focusTimer.start(
            taskId = task.id,
            taskTitle = task.title,
            courseId = null,
            courseName = null,
            mode = FocusMode.POMODORO,
            workMinutes = 25,
            breakMinutes = 5,
        )
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()

        rule.onNodeWithTag("focus_cancel_btn").assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.focus_phase_work)).assertIsDisplayed()

        // Show completion banner -> snaps immediately on next frame
        app.focusTimer.cancelActive()
        setCompletedBanner(
            CompletedFocusBanner(
                taskId = task.id,
                taskTitle = task.title,
                focusedMinutes = 25,
                breakMinutes = 5,
                fromBreak = false,
            ),
        )
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()

        rule.onNodeWithText(ctx.getString(R.string.focus_completed_title)).assertIsDisplayed()

        // Dismiss banner -> snaps away immediately
        app.focusTimer.dismissBanner()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()

        rule.onNodeWithText(ctx.getString(R.string.focus_completed_title)).assertDoesNotExist()
    }

    @Test
    fun focusStatsEmptyStateGoTodoButtonNavigatesToTodoTab() {
        seedTasksAndClearSessions(emptyList())

        lateinit var navRef: Nav
        rule.setContent {
            val nav = remember { Nav(initialTab = Tab.ME).apply { push(Route.FocusStats) } }
            navRef = nav
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    FocusStatsScreen(onBack = {})
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithTag("focus_stats_go_todo_btn").assertIsDisplayed()
        saveShot("focus_stats_empty_with_todo_cta")
        rule.onNodeWithTag("focus_stats_go_todo_btn").performClick()
        rule.waitForIdle()

        assertEquals(Tab.TODO, navRef.tab)
        assertFalse("Navigating to Tab.TODO should clear pushed routes", navRef.onRoute)
    }

    @Test
    fun focusStatsSevenDayTrendChartGivesZeroAndNonZeroBarsIdenticalPlotHeights() {
        val task = Task(id = "t-trend-align", title = "数据结构刷题")
        val nowMs = System.currentTimeMillis()
        // Only today (index 6) has a session; days 0..5 have 0 minutes
        val session =
            FocusSession(
                id = "s-trend-today",
                taskId = task.id,
                courseId = null,
                mode = FocusMode.POMODORO,
                startedAt = nowMs - 30 * 60_000L,
                endedAt = nowMs - 5 * 60_000L,
                focusedMinutes = 25,
                status = FocusSessionStatus.COMPLETED,
            )
        seedFocusHistory(emptyList(), listOf(task), listOf(session))

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODO)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    FocusStatsScreen(onBack = {})
                }
            }
        }
        rule.waitForIdle()

        saveShot("focus_stats_trend_aligned")

        val zeroBarPlot = rule.onNodeWithTag("focus_stats_trend_plot_0").getBoundsInRoot()
        val nonZeroBarPlot = rule.onNodeWithTag("focus_stats_trend_plot_6").getBoundsInRoot()
        val zeroHeightDp = zeroBarPlot.bottom.value - zeroBarPlot.top.value
        val nonZeroHeightDp = nonZeroBarPlot.bottom.value - nonZeroBarPlot.top.value
        assertEquals(
            "0-minute and non-zero trend bars must share identical plot box height",
            nonZeroHeightDp,
            zeroHeightDp,
            0.5f,
        )
        assertEquals(
            "0-minute and non-zero trend bars must align on the same baseline",
            nonZeroBarPlot.bottom.value,
            zeroBarPlot.bottom.value,
            0.5f,
        )
    }

    @Test
    fun focusTimerSoundPickerOpensSelectsSoundscapeAndPersists() {
        val task = Task(id = "t-sound-ui", title = "高等数学复习")
        seedTasksAndClearSessions(listOf(task))
        app.settings.update {
            it.copy(
                darkMode = DarkMode.LIGHT,
                focusAmbientSound = FocusAmbientSound.OFF,
                focusAmbientVolume = 0.6f,
                focusAmbientMuteOnBreak = true,
            )
        }

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODO)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    FocusTimerScreen(taskId = task.id, onBack = {})
                }
            }
        }
        rule.waitForIdle()

        // Top bar sound picker button is visible and opens the MintBottomSheet
        rule.onNodeWithTag("focus_sound_picker_btn").assertIsDisplayed()
        saveShot("focus_timer_with_sound_btn")
        rule.onNodeWithTag("focus_sound_picker_btn").performClick()
        rule.waitForIdle()

        // Verify Off + all 5 soundscapes and volume slider are present
        for (sound in FocusAmbientSound.entries) {
            rule.onNodeWithTag("focus_sound_option_${sound.name}").assertExists()
        }
        val volumeSlider = rule.onNodeWithTag("focus_sound_volume_slider")
        volumeSlider.assertIsNotEnabled()

        // Select Soft Rain and persist to SettingsStore
        rule.onNodeWithTag("focus_sound_option_${FocusAmbientSound.SOFT_RAIN.name}").performClick()
        rule.waitForIdle()
        assertEquals(FocusAmbientSound.SOFT_RAIN, app.settings.value.focusAmbientSound)
        saveShot("focus_ambient_sound_sheet")

        val ctx = ApplicationProvider.getApplicationContext<Context>()
        volumeSlider.performSemanticsAction(SemanticsActions.SetProgress) { it(0.35f) }
        rule.waitForIdle()
        assertEquals(0.35f, app.settings.value.focusAmbientVolume, 0.001f)
        rule.onNodeWithText(ctx.getString(R.string.focus_sound_volume_percent, 35)).assertExists()

        // Toggle mute-on-break
        rule.onNodeWithText(ctx.getString(R.string.focus_sound_mute_on_break)).performClick()
        rule.waitForIdle()
        assertFalse(app.settings.value.focusAmbientMuteOnBreak)
    }

    @Test
    fun focusAmbientPlaybackStateShowsStandbyInterruptedResumeAndPreviewControls() {
        val task = Task(id = "t-sound-state", title = "操作系统复习")
        seedTasksAndClearSessions(listOf(task))
        app.settings.update {
            it.copy(
                darkMode = DarkMode.LIGHT,
                focusAmbientSound = FocusAmbientSound.SOFT_RAIN,
                focusAmbientVolume = 0.6f,
                focusAmbientMuteOnBreak = true,
            )
        }
        val ctx = ApplicationProvider.getApplicationContext<Context>()

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODO)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    FocusTimerScreen(taskId = task.id, onBack = {})
                }
            }
        }
        rule.waitForIdle()

        // 1. Idle with sound selected -> top-bar icon reflects standby (IDLE_DEFERRED), not playing
        rule.waitUntil(3_000) { app.focusAmbientAudio.playbackState.value == FocusAmbientPlaybackState.IDLE_DEFERRED }
        rule.waitForIdle()
        rule.onNodeWithContentDescription(ctx.getString(R.string.focus_sound_button_cd_standby)).assertIsDisplayed()

        // Open sheet while idle -> shows idle hint + Preview button
        rule.onNodeWithTag("focus_sound_picker_btn").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("focus_sound_status_banner").assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.focus_sound_status_idle)).assertIsDisplayed()
        rule.onNodeWithTag("focus_sound_preview_btn").assertIsDisplayed()
        saveShot("focus_ambient_sheet_idle_preview")

        // Activate preview -> transitions to PLAYING and shows Stop Preview
        rule.onNodeWithTag("focus_sound_preview_btn").performClick()
        rule.waitUntil(3_000) {
            app.focusAmbientAudio.isPreviewActive.value &&
                app.focusAmbientAudio.playbackState.value == FocusAmbientPlaybackState.PLAYING
        }
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.focus_sound_status_previewing)).assertIsDisplayed()
        saveShot("focus_ambient_sheet_previewing")

        // Stop preview button stops preview cleanly
        rule.onNodeWithTag("focus_sound_preview_btn").performClick()
        rule.waitUntil(3_000) {
            !app.focusAmbientAudio.isPreviewActive.value &&
                app.focusAmbientAudio.playbackState.value == FocusAmbientPlaybackState.IDLE_DEFERRED
        }
        rule.waitForIdle()

        // 2. Start focus session -> PLAYING, then simulate interruption -> INTERRUPTED
        app.focusTimer.start(
            taskId = task.id,
            taskTitle = task.title,
            courseId = null,
            courseName = null,
            mode = FocusMode.POMODORO,
            workMinutes = 25,
        )
        rule.waitUntil(3_000) { app.focusAmbientAudio.playbackState.value == FocusAmbientPlaybackState.PLAYING }
        rule.waitForIdle()

        app.focusAmbientAudio.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)
        rule.waitUntil(3_000) { app.focusAmbientAudio.playbackState.value == FocusAmbientPlaybackState.INTERRUPTED }
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.focus_sound_status_interrupted)).assertIsDisplayed()
        rule.onNodeWithTag("focus_sound_resume_btn").assertIsDisplayed()
        saveShot("focus_ambient_sheet_interrupted")

        // Tap Resume button -> restores PLAYING
        rule.onNodeWithTag("focus_sound_resume_btn").performClick()
        rule.waitUntil(3_000) { app.focusAmbientAudio.playbackState.value == FocusAmbientPlaybackState.PLAYING }
        rule.waitForIdle()
        rule.onNodeWithTag("focus_sound_resume_btn").assertDoesNotExist()

        // Interrupt again via becoming noisy, then re-tap already-selected SOFT_RAIN -> restores PLAYING
        app.focusAmbientAudio.onBecomingNoisy()
        rule.waitUntil(3_000) { app.focusAmbientAudio.playbackState.value == FocusAmbientPlaybackState.INTERRUPTED }
        rule.waitForIdle()
        rule.onNodeWithTag("focus_sound_option_${FocusAmbientSound.SOFT_RAIN.name}").performClick()
        rule.waitUntil(3_000) { app.focusAmbientAudio.playbackState.value == FocusAmbientPlaybackState.PLAYING }
        rule.waitForIdle()

        // 3. Switch to break phase with muteOnBreak = true -> MUTED_ON_BREAK hint shown
        app.focusTimer.cancelActive()
        app.focusTimer.start(
            taskId = task.id,
            taskTitle = task.title,
            courseId = null,
            courseName = null,
            mode = FocusMode.POMODORO,
            breakMinutes = 5,
            phase = FocusPhase.BREAK,
        )
        rule.waitUntil(3_000) { app.focusAmbientAudio.playbackState.value == FocusAmbientPlaybackState.MUTED_ON_BREAK }
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.focus_sound_status_muted_on_break)).assertIsDisplayed()
        saveShot("focus_ambient_sheet_muted_break")
    }

    @Test
    fun focusAmbientSoundSheetDismissalStopsActivePreviewViaDisposableEffect() {
        val task = Task(id = "t-sound-dismiss", title = "线性代数练习")
        seedTasksAndClearSessions(listOf(task))
        app.settings.update {
            it.copy(
                darkMode = DarkMode.LIGHT,
                focusAmbientSound = FocusAmbientSound.WHITE_NOISE,
                focusAmbientVolume = 0.5f,
                focusAmbientMuteOnBreak = true,
            )
        }
        val showSheet = MutableStateFlow(true)
        var stopPreviewCalls = 0

        rule.setContent {
            val visible by showSheet.collectAsStateWithLifecycle()
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                if (visible) {
                    FocusAmbientSoundSheet(
                        config = app.settings.value.focusAmbientConfig,
                        playbackState = FocusAmbientPlaybackState.PLAYING,
                        isPreviewActive = true,
                        onDismiss = { showSheet.value = false },
                        onSelectSound = {},
                        onVolumeChange = {},
                        onVolumeChangeFinished = {},
                        onMuteOnBreakChange = {},
                        onResumeFromInterruption = {},
                        onTogglePreview = { active ->
                            if (!active) {
                                stopPreviewCalls++
                                app.focusAmbientAudio.stopPreview()
                            } else {
                                app.focusAmbientAudio.startPreview()
                            }
                        },
                    )
                }
            }
        }
        rule.waitForIdle()

        app.focusAmbientAudio.startPreview()
        rule.waitUntil(3_000) { app.focusAmbientAudio.isPreviewActive.value }

        // Removing sheet from composition triggers DisposableEffect onDispose -> stopPreview()
        showSheet.value = false
        rule.waitUntil(3_000) { !app.focusAmbientAudio.isPreviewActive.value && stopPreviewCalls > 0 }
        assertEquals(FocusAmbientPlaybackState.IDLE_DEFERRED, app.focusAmbientAudio.playbackState.value)
    }

    @Test
    fun focusAmbientVolumeDragUpdatesLabelLocallyAndDefersSettingsWriteUntilRelease() {
        val task = Task(id = "t-sound-drag", title = "概率论习题")
        seedTasksAndClearSessions(listOf(task))
        app.settings.update {
            it.copy(
                darkMode = DarkMode.LIGHT,
                focusAmbientSound = FocusAmbientSound.SOFT_RAIN,
                focusAmbientVolume = 0.5f,
                focusAmbientMuteOnBreak = true,
            )
        }
        val ctx = ApplicationProvider.getApplicationContext<Context>()

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODO)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    FocusTimerScreen(taskId = task.id, onBack = {})
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithTag("focus_sound_picker_btn").performClick()
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.focus_sound_volume_percent, 50)).assertExists()

        // Drag slider rightward without lifting -> local label updates, SettingsStore remains unchanged
        val slider = rule.onNodeWithTag("focus_sound_volume_slider")
        slider.performTouchInput {
            down(center)
            moveTo(Offset(left + width * 0.85f, centerY))
        }
        rule.waitForIdle()
        assertEquals(0.5f, app.settings.value.focusAmbientVolume, 0.001f)
        rule.onNodeWithText(ctx.getString(R.string.focus_sound_volume_percent, 50)).assertDoesNotExist()

        // Release drag -> SettingsStore persists the final volume once
        slider.performTouchInput { up() }
        rule.waitForIdle()
        val persisted = app.settings.value.focusAmbientVolume
        assertTrue("Expected persisted volume > 0.7f after dragging right, got $persisted", persisted > 0.7f)
        val expectedPercent = (persisted * 100f).roundToInt().coerceIn(0, 100)
        rule.onNodeWithText(ctx.getString(R.string.focus_sound_volume_percent, expectedPercent)).assertExists()
    }

    @Test
    fun focusAmbientSoundSheetMidDragDismissalFlushesUncommittedVolume() {
        val task = Task(id = "t-sound-flush", title = "离散数学")
        seedTasksAndClearSessions(listOf(task))
        app.settings.update {
            it.copy(
                darkMode = DarkMode.LIGHT,
                focusAmbientSound = FocusAmbientSound.WHITE_NOISE,
                focusAmbientVolume = 0.5f,
                focusAmbientMuteOnBreak = true,
            )
        }
        val showSheet = MutableStateFlow(true)
        val liveVolumes = mutableListOf<Float>()
        val committedVolumes = mutableListOf<Float>()

        rule.setContent {
            val visible by showSheet.collectAsStateWithLifecycle()
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                if (visible) {
                    FocusAmbientSoundSheet(
                        config = app.settings.value.focusAmbientConfig,
                        playbackState = FocusAmbientPlaybackState.IDLE_DEFERRED,
                        isPreviewActive = false,
                        onDismiss = { showSheet.value = false },
                        onSelectSound = {},
                        onVolumeChange = { liveVolumes.add(it) },
                        onVolumeChangeFinished = { committedVolumes.add(it) },
                        onMuteOnBreakChange = {},
                        onResumeFromInterruption = {},
                        onTogglePreview = {},
                    )
                }
            }
        }
        rule.waitForIdle()

        // Start drag without releasing
        rule.onNodeWithTag("focus_sound_volume_slider").performTouchInput {
            down(center)
            moveTo(Offset(left + width * 0.2f, centerY))
        }
        rule.waitForIdle()
        assertTrue("Expected live volume callbacks during drag", liveVolumes.isNotEmpty())
        assertTrue("Expected no commit before drag ends", committedVolumes.isEmpty())

        // Dismiss sheet mid-drag -> DisposableEffect flushes pending volume
        showSheet.value = false
        rule.waitForIdle()
        assertEquals(1, committedVolumes.size)
        assertEquals(liveVolumes.last(), committedVolumes.single(), 0.001f)
    }

    @Test
    fun focusStatsDeleteLastSessionCrossfadesToEmptyState() {
        val course =
            Course(
                id = "c-motion-stats",
                semesterId = "sem-1",
                name = "数据结构",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1, 2),
                colorIndex = 0,
            )
        val task = Task(id = "t-motion-stats", title = "红黑树实现", courseId = course.id, estimateMinutes = 60)
        val nowMs = System.currentTimeMillis()
        val s1 =
            FocusSession(
                id = "s-motion-1",
                taskId = task.id,
                courseId = course.id,
                mode = FocusMode.POMODORO,
                startedAt = nowMs - 90 * 60_000L,
                endedAt = nowMs - 65 * 60_000L,
                focusedMinutes = 25,
                status = FocusSessionStatus.COMPLETED,
            )
        val s2 =
            FocusSession(
                id = "s-motion-2",
                taskId = task.id,
                courseId = course.id,
                mode = FocusMode.STOPWATCH,
                startedAt = nowMs - 40 * 60_000L,
                endedAt = nowMs - 20 * 60_000L,
                focusedMinutes = 20,
                status = FocusSessionStatus.COMPLETED,
            )
        seedFocusHistory(listOf(course), listOf(task), listOf(s1, s2))

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODO)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    FocusStatsScreen(onBack = {})
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(app.getString(R.string.focus_stats_sessions_count, 2)).assertIsDisplayed()
        rule.onNodeWithTag("focus_timeline_row_${s2.id}").assertIsDisplayed()
        saveShot("focus_stats_motion_populated")

        // Delete first session -> remaining session row slides into place and totals update
        rule.onNodeWithTag("focus_timeline_delete_${s2.id}").performClick()
        rule.waitUntil(5_000) {
            app.repo.snapshot.value
                .live()
                .focusSessions.size == 1
        }
        rule.waitForIdle()
        rule.onNodeWithTag("focus_timeline_row_${s2.id}").assertDoesNotExist()
        rule.onNodeWithTag("focus_timeline_row_${s1.id}").assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.focus_stats_sessions_count, 1)).assertIsDisplayed()

        // Delete last session -> MintContentSwap crossfades cleanly to EmptyState
        rule.onNodeWithTag("focus_timeline_delete_${s1.id}").performClick()
        rule.waitUntil(5_000) {
            app.repo.snapshot.value
                .live()
                .focusSessions
                .isEmpty()
        }
        rule.waitForIdle()
        rule.onNodeWithTag("focus_stats_pick_task_btn").assertIsDisplayed()
        rule.onNodeWithTag("focus_stats_go_todo_btn").assertIsDisplayed()
        saveShot("focus_stats_motion_empty")
    }

    @Test
    fun focusStatsReduceMotionSnapsSessionDeleteAndEmptyTransitionImmediately() {
        val task = Task(id = "t-stats-rm", title = "操作系统实验", estimateMinutes = 50)
        val nowMs = System.currentTimeMillis()
        val session =
            FocusSession(
                id = "s-stats-rm-1",
                taskId = task.id,
                courseId = null,
                mode = FocusMode.POMODORO,
                startedAt = nowMs - 30 * 60_000L,
                endedAt = nowMs - 5 * 60_000L,
                focusedMinutes = 25,
                status = FocusSessionStatus.COMPLETED,
            )
        seedFocusHistory(emptyList(), listOf(task), listOf(session))

        rule.mainClock.autoAdvance = false
        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODO)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalReduceMotion provides true,
                ) {
                    FocusStatsScreen(onBack = {})
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()

        rule.onNodeWithText(app.getString(R.string.focus_stats_sessions_count, 1)).assertIsDisplayed()
        rule.onNodeWithTag("focus_timeline_row_${session.id}").assertIsDisplayed()

        // Delete the sole session under reduce motion -> snaps to EmptyState immediately
        rule.onNodeWithTag("focus_timeline_delete_${session.id}").performClick()
        rule.waitUntil(5_000) {
            app.repo.snapshot.value
                .live()
                .focusSessions
                .isEmpty()
        }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()

        rule.onNodeWithTag("focus_stats_pick_task_btn").assertIsDisplayed()
        rule.onNodeWithTag("focus_timeline_row_${session.id}").assertDoesNotExist()
    }

    @Test
    fun focusReturnPillStaysPopulatedDuringExitAnimationAndUnmountsWhenFinished() {
        val today = LocalDate.now()
        val task = Task(id = "t-pill-exit", title = "数据库系统复习", due = today.atStartOfDay(), dueHasTime = false)
        seedTasksAndClearSessions(listOf(task))
        app.settings.update {
            it.copy(
                darkMode = DarkMode.LIGHT,
                telemetryNoticeVersion = CURRENT_TELEMETRY_NOTICE_VERSION,
            )
        }
        app.focusTimer.start(
            taskId = task.id,
            taskTitle = task.title,
            courseId = null,
            courseName = null,
            mode = FocusMode.POMODORO,
            workMinutes = 25,
        )

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODAY)
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                GokeRoot(
                    app = app,
                    incoming = null,
                    initialTab = Tab.TODAY,
                    nav = nav,
                    onIncomingHandled = {},
                )
            }
        }
        rule.waitUntil(5_000) { app.repo.ready.value }
        rule.waitForIdle()
        rule.onNodeWithTag("focus_return_pill").assertIsDisplayed()

        // Pause auto-advance before cancelling so we can inspect mid-exit animation frames.
        rule.mainClock.autoAdvance = false
        app.focusTimer.cancelActive()
        rule.mainClock.advanceTimeBy(32L)

        // Cached activeFocus & taskTitle keep the pill populated while exit animation runs.
        rule.onNodeWithTag("focus_return_pill").assertExists()
        rule.onNodeWithTag("focus_return_pill").assertContentDescriptionContains(task.title, substring = true)

        // Once the exit animation finishes, the pill unmounts cleanly.
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onAllNodesWithTag("focus_return_pill").assertCountEquals(0)
    }

    @Test
    fun focusAmbientStatusBannerStaysPopulatedDuringExitAnimationWhenSoundTurnedOff() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val task = Task(id = "t-banner-exit", title = "编译原理复习")
        seedTasksAndClearSessions(listOf(task))
        app.settings.update {
            it.copy(
                darkMode = DarkMode.LIGHT,
                focusAmbientSound = FocusAmbientSound.SOFT_RAIN,
                focusAmbientVolume = 0.6f,
                focusAmbientMuteOnBreak = true,
            )
        }

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODO)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    FocusTimerScreen(taskId = task.id, onBack = {})
                }
            }
        }
        rule.waitUntil(3_000) { app.focusAmbientAudio.playbackState.value == FocusAmbientPlaybackState.IDLE_DEFERRED }
        rule.waitForIdle()

        rule.onNodeWithTag("focus_sound_picker_btn").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("focus_sound_status_banner").assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.focus_sound_status_idle)).assertIsDisplayed()

        // Pause auto-advance before switching sound to OFF so we can inspect mid-exit frames.
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("focus_sound_option_${FocusAmbientSound.OFF.name}").performClick()
        rule.mainClock.advanceTimeBy(32L)

        // Cached banner kind keeps the banner populated during shrinkVertically + fadeOut.
        rule.onNodeWithTag("focus_sound_status_banner").assertExists()

        // Once exit completes, the banner unmounts cleanly.
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onAllNodesWithTag("focus_sound_status_banner").assertCountEquals(0)
    }

    @Test
    fun customDurationPickerAndCycleSettingsSheetPersistToSettings() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val task = Task(id = "t-pomodoro-cycle", title = "高等数学刷题")
        seedTasksAndClearSessions(listOf(task))
        app.settings.update {
            it.copy(
                darkMode = DarkMode.LIGHT,
                focusWorkMinutes = 25,
                focusBreakMinutes = 5,
                focusLongBreakMinutes = 15,
                focusLongBreakInterval = 4,
                focusAutoStartBreak = false,
                focusAutoStartNextWork = false,
            )
        }

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODO)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    FocusTimerScreen(taskId = task.id, onBack = {})
                }
            }
        }
        rule.waitForIdle()

        // 1. Open custom work duration dialog, validate bounds, and save 50 min
        rule.onNodeWithTag("focus_work_custom_btn").performClick()
        rule.waitForIdle()
        val minutesField = rule.onNodeWithContentDescription(ctx.getString(R.string.focus_custom_minutes_label))
        minutesField.performTextClearance()
        minutesField.performTextInput("200")
        rule.waitForIdle()
        rule.onNodeWithTag("focus_custom_minutes_confirm").assertIsNotEnabled()

        minutesField.performTextClearance()
        minutesField.performTextInput("50")
        rule.waitForIdle()
        rule.onNodeWithTag("focus_custom_minutes_confirm").performClick()
        rule.waitForIdle()
        assertEquals(50, app.settings.value.focusWorkMinutes)
        rule.onNodeWithText("50:00").assertIsDisplayed()
        saveShot("focus_custom_duration_idle")

        // 2. Open cycle settings bottom sheet, adjust interval & auto-start toggles, capture screenshot
        rule.onNodeWithTag("focus_cycle_summary_card").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("focus_cycle_settings_sheet").assertIsDisplayed()
        rule.onNodeWithTag("focus_interval_dec").performClick()
        rule.waitForIdle()
        assertEquals(3, app.settings.value.focusLongBreakInterval)
        rule.onNodeWithText(ctx.getString(R.string.focus_auto_start_break)).performClick()
        rule.waitForIdle()
        assertTrue(app.settings.value.focusAutoStartBreak)
        saveShot("focus_cycle_settings_sheet")
    }

    @Test
    fun breakCompletedBannerStartsNextWorkWithPreservedDurationAndCycleProgress() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val task = Task(id = "t-pomodoro-banner", title = "高等数学刷题")
        seedTasksAndClearSessions(listOf(task))
        app.settings.update {
            it.copy(
                darkMode = DarkMode.LIGHT,
                focusWorkMinutes = 50,
                focusBreakMinutes = 10,
                focusLongBreakMinutes = 20,
                focusLongBreakInterval = 3,
                focusAutoStartBreak = false,
                focusAutoStartNextWork = false,
            )
        }

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODO)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    FocusTimerScreen(taskId = task.id, onBack = {})
                }
            }
        }
        rule.waitForIdle()

        setCompletedBanner(
            CompletedFocusBanner(
                taskId = task.id,
                taskTitle = task.title,
                focusedMinutes = 0,
                breakMinutes = 10,
                fromBreak = true,
                workMinutes = 50,
                longBreakMinutes = 20,
                longBreakInterval = 3,
                completedPomodorosInCycle = 1,
                nextPhase = FocusPhase.WORK,
            ),
        )
        rule.waitForIdle()
        rule.onNodeWithTag("focus_banner_start_next_work").assertIsDisplayed()
        saveShot("focus_break_completed_banner")

        rule.onNodeWithTag("focus_banner_start_next_work").performClick()
        rule.waitForIdle()
        val active = requireNotNull(app.focusTimer.state.value.active)
        assertEquals(FocusPhase.WORK, active.phase)
        assertEquals(50, active.workMinutes)
        assertEquals(1, active.completedPomodorosInCycle)
        rule.onNodeWithTag("focus_cycle_progress").assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.focus_cycle_progress, 2, 3)).assertIsDisplayed()
        saveShot("focus_active_cycle_progress")
    }
}
