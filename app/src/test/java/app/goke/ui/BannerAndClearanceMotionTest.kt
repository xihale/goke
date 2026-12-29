package app.goke.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.agenda.DiffKind
import app.goke.core.agenda.SyncDiffEntry
import app.goke.core.agenda.SyncDiffReport
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Course
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.util.Ids
import app.goke.data.CURRENT_TELEMETRY_NOTICE_VERSION
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.screens.TimetableScreen
import app.goke.ui.screens.TodayScreen
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.LocalReduceMotion
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class BannerAndClearanceMotionTest {
    @get:Rule val rule = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    private val lightSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
        )

    @After
    fun tearDown() {
        rule.mainClock.autoAdvance = true
        app.advanced.discard()
        app.advanced.clearSyncDiffPreview()
    }

    private fun seedSemesterAndData(
        courses: List<Course> = emptyList(),
        tasks: List<Task> = emptyList(),
    ): String =
        runBlocking {
            app.repo.load()
            app.repo.ensureDefaultSemester()
            val snap = app.repo.snapshot.value
            val sem = requireNotNull(snap.currentSemester)
            val changes =
                buildList<Change> {
                    snap.courses.forEach { add(Change.Remove(it)) }
                    snap.tasks.forEach { add(Change.Remove(it)) }
                    courses.forEach { add(Change.Add(it.copy(semesterId = sem.id))) }
                    tasks.forEach { add(Change.Add(it)) }
                }
            if (changes.isNotEmpty()) {
                app.repo.commit(
                    ChangeSet("seed-motion-${System.nanoTime()}", "seed", Source.MANUAL, System.currentTimeMillis(), changes),
                    record = false,
                )
            }
            sem.id
        }

    @Test
    fun timetablePreviewBannerStaysMountedDuringExitAndIgnoresStaleClicks() {
        val semId =
            seedSemesterAndData(
                courses =
                    listOf(
                        Course(
                            id = "c-base",
                            semesterId = "placeholder",
                            name = "高等数学",
                            dayOfWeek = 1,
                            startPeriod = 1,
                            endPeriod = 2,
                            weeks = (1..16).toSet(),
                            source = Source.MANUAL,
                        ),
                    ),
            )
        val previewCourse =
            Course(
                id = Ids.next(),
                semesterId = semId,
                name = "线性代数",
                dayOfWeek = 2,
                startPeriod = 3,
                endPeriod = 4,
                weeks = (1..16).toSet(),
                source = Source.MANUAL,
            )
        val previewDesc = "课表预览变更"
        val previewChangeSet =
            ChangeSet(
                "cs-preview-motion",
                previewDesc,
                Source.MANUAL,
                System.currentTimeMillis(),
                listOf(Change.Add(previewCourse)),
            )

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TIMETABLE)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalReduceMotion provides false,
                ) {
                    TimetableScreen()
                }
            }
        }
        rule.waitForIdle()

        rule.runOnIdle { app.advanced.stagePreview(previewChangeSet) }
        rule.waitForIdle()
        rule.onNodeWithText(previewDesc).assertIsDisplayed()

        // Pause clock, dismiss preview, and verify banner stays mounted mid-exit
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { app.advanced.discard() }
        rule.mainClock.advanceTimeBy(48L)
        rule.onNodeWithText(previewDesc).assertExists()

        // Clicking apply during exit must be ignored so no stale commit happens
        val courseCountBefore = app.repo.snapshot.value.courses.size
        rule.onNodeWithText(app.getString(R.string.apply_changes)).performClick()
        rule.mainClock.advanceTimeBy(800L)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()

        rule.onAllNodesWithText(previewDesc).assertCountEquals(0)
        assertTrue(
            "Stale click during PreviewBanner exit should not commit courses",
            app.repo.snapshot.value.courses.size == courseCountBefore,
        )
    }

    @Test
    fun timetableSyncDiffStripStaysMountedDuringExitAndIgnoresStaleDetailClick() {
        val semId =
            seedSemesterAndData(
                courses =
                    listOf(
                        Course(
                            id = "c-sync-base",
                            semesterId = "placeholder",
                            name = "大学物理",
                            dayOfWeek = 1,
                            startPeriod = 1,
                            endPeriod = 2,
                            weeks = (1..16).toSet(),
                            source = Source.MANUAL,
                        ),
                    ),
            )
        val snap = app.repo.snapshot.value
        val report =
            SyncDiffReport(
                entries =
                    listOf(
                        SyncDiffEntry(
                            id = "diff-1",
                            kind = DiffKind.ADDED,
                            courseName = "数据结构",
                            weeks = setOf(1, 2),
                        ),
                    ),
            )

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TIMETABLE)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalReduceMotion provides false,
                ) {
                    TimetableScreen()
                }
            }
        }
        rule.waitForIdle()

        rule.runOnIdle { app.advanced.stageSyncDiffPreview(before = snap, after = snap, report = report, semesterId = semId) }
        rule.waitForIdle()
        val detailLabel = app.getString(R.string.sync_diff_view_detail)
        rule.onNodeWithText(detailLabel).assertIsDisplayed()

        // Pause clock, clear sync diff, and verify strip stays mounted mid-exit
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { app.advanced.clearSyncDiffPreview() }
        rule.mainClock.advanceTimeBy(48L)
        rule.onNodeWithText(detailLabel).assertExists()

        // Clicking detail during exit must not open the diff detail sheet
        rule.onNodeWithText(detailLabel).performClick()
        rule.mainClock.advanceTimeBy(800L)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()

        rule.onAllNodesWithText(detailLabel).assertCountEquals(0)
        rule.onAllNodesWithText("数据结构").assertCountEquals(0)
    }

    @Test
    fun timetableReschedulePickBannerStaysMountedDuringExit() {
        val courseName = "编译原理"
        seedSemesterAndData(
            courses =
                listOf(
                    Course(
                        id = "c-reschedule-base",
                        semesterId = "placeholder",
                        name = courseName,
                        dayOfWeek = 1,
                        startPeriod = 1,
                        endPeriod = 2,
                        weeks = (1..20).toSet(),
                        source = Source.MANUAL,
                    ),
                ),
        )

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TIMETABLE)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalReduceMotion provides false,
                ) {
                    TimetableScreen()
                }
            }
        }
        rule.waitForIdle()

        // Tap the course card to open CourseSheet, then enter reschedule-pick mode
        rule.onNodeWithText(courseName).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(app.getString(R.string.reschedule)).performClick()
        rule.waitForIdle()

        val bannerText = app.getString(R.string.reschedule_pick_banner, courseName)
        val cancelLabel = app.getString(R.string.cancel)
        rule.onNodeWithText(bannerText).assertIsDisplayed()

        // Pause clock, cancel reschedule pick, and verify banner stays mounted mid-exit
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText(cancelLabel).performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(48L)
        rule.onNodeWithText(bannerText).assertExists()

        // Clicking cancel again during exit should remain safe and no-op
        rule.onNodeWithText(cancelLabel).performClick()
        rule.mainClock.advanceTimeBy(800L)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()

        rule.onAllNodesWithText(bannerText).assertCountEquals(0)
    }

    @Test
    fun todayCompletedSectionAnimatesVisibilityOnToggle() {
        val today = LocalDate.now()
        val doneTitle = "已完成的微积分作业"
        seedSemesterAndData(
            tasks =
                listOf(
                    Task(
                        id = "t-done-today",
                        title = doneTitle,
                        due = today.atStartOfDay(),
                        dueHasTime = false,
                        done = true,
                    ),
                ),
        )

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODAY)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalReduceMotion provides false,
                ) {
                    TodayScreen()
                }
            }
        }
        rule.waitForIdle()

        val doneHeader = app.getString(R.string.bucket_done)
        val collapsedDesc = app.getString(R.string.state_collapsed)
        val expandedDesc = app.getString(R.string.state_expanded)
        rule.onNodeWithText(doneHeader).assertIsDisplayed().assert(hasStateDescription(collapsedDesc))
        rule.onAllNodesWithText(doneTitle).assertCountEquals(0)

        // Expand completed section
        rule.onNodeWithText(doneHeader).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(doneHeader).assert(hasStateDescription(expandedDesc))
        rule.onNodeWithText(doneTitle).assertIsDisplayed()

        // Collapse completed section: flattened LazyColumn itemsIndexed uses Modifier.animateItem
        // whose disappearing graphics layer fades out after semantics unmount, while the header
        // stateDescription and chevron rotation animate cleanly across frames.
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText(doneHeader).performClick()
        rule.mainClock.advanceTimeBy(48L)
        rule.onNodeWithText(doneHeader).assert(hasStateDescription(collapsedDesc))

        // Advance past exit animation and verify it settles cleanly
        rule.mainClock.advanceTimeBy(800L)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onAllNodesWithText(doneTitle).assertCountEquals(0)
    }

    @Test
    fun undoButtonAnimatesBottomClearanceOnRoutePushAndPop() {
        val today = LocalDate.now()
        val taskTitle = "测试撤销按钮偏移"
        seedSemesterAndData(
            tasks =
                listOf(
                    Task(
                        id = "t-undo-motion",
                        title = taskTitle,
                        due = today.atStartOfDay(),
                        dueHasTime = false,
                        done = false,
                    ),
                ),
        )
        app.settings.update {
            it.copy(
                darkMode = DarkMode.LIGHT,
                telemetryNoticeVersion = CURRENT_TELEMETRY_NOTICE_VERSION,
            )
        }

        lateinit var navRef: Nav
        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODAY)
            navRef = nav
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides false) {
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
        rule.waitForIdle()

        // Toggle task to show UndoButton on root tab (!onRoute)
        val undoDesc = app.getString(R.string.undo)
        rule.onNode(isToggleable()).performClick()
        rule.waitUntil(5_000) {
            rule.onAllNodesWithContentDescription(undoDesc, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()

        val undoNode = rule.onNodeWithContentDescription(undoDesc, substring = true)
        undoNode.assertIsDisplayed()
        val rootTabBottom = undoNode.getBoundsInRoot().bottom

        // Push a sub-route and verify UndoButton smoothly interpolates downward instead of snapping
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { Snapshot.withMutableSnapshot { navRef.push(Route.Appearance) } }
        assertTrue("Expected navRef.onRoute to be true after push", navRef.onRoute)
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(64L)
        val midPushBottom = undoNode.getBoundsInRoot().bottom

        rule.mainClock.advanceTimeBy(600L)
        val onRouteBottom = undoNode.getBoundsInRoot().bottom

        assertTrue(
            "Expected UndoButton to move down on route push (rootTab=$rootTabBottom, onRoute=$onRouteBottom)",
            onRouteBottom > rootTabBottom,
        )
        assertTrue(
            "Expected UndoButton to be mid-transition at 64ms (rootTab=$rootTabBottom, mid=$midPushBottom, onRoute=$onRouteBottom)",
            midPushBottom > rootTabBottom && midPushBottom < onRouteBottom,
        )

        // Pop the route and verify UndoButton animates smoothly back up to NavClearance
        rule.runOnUiThread { Snapshot.withMutableSnapshot { navRef.pop() } }
        assertTrue("Expected navRef.onRoute to be false after pop", !navRef.onRoute)
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(64L)
        val midPopBottom = undoNode.getBoundsInRoot().bottom
        assertTrue(
            "Expected UndoButton to be mid-transition on pop (rootTab=$rootTabBottom, midPop=$midPopBottom, onRoute=$onRouteBottom)",
            midPopBottom < onRouteBottom && midPopBottom > rootTabBottom,
        )

        rule.mainClock.advanceTimeBy(600L)
        val restoredBottom = undoNode.getBoundsInRoot().bottom
        assertTrue(
            "Expected UndoButton to return near root tab clearance after pop (restored=$restoredBottom, rootTab=$rootTabBottom)",
            kotlin.math.abs(restoredBottom.value - rootTabBottom.value) < 1f,
        )
    }
}
