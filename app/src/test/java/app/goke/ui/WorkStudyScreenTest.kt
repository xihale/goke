package app.goke.ui

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.campus.JxfwAdapter
import app.goke.core.campus.WorkStudyAdapter
import app.goke.core.campus.WorkStudyPhase
import app.goke.core.campus.WorkStudyState
import app.goke.core.campus.WorkStudyTimesheetItem
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Course
import app.goke.core.model.EventKind
import app.goke.core.model.PeriodTime
import app.goke.core.model.Source
import app.goke.core.workstudy.PlannedTimesheetEntry
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.jxfw.JxfwState
import app.goke.ui.screens.WorkStudyScreen
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class WorkStudyScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    private fun withAdapters(
        jxfw: JxfwAdapter,
        workStudy: WorkStudyAdapter,
        block: () -> Unit,
    ) {
        app.setJxfwForTest(jxfw)
        app.setWorkStudyForTest(workStudy)
        try {
            block()
        } finally {
            app.setJxfwForTest(null)
            app.setWorkStudyForTest(null)
        }
    }

    private fun fakeJxfw(loggedIn: Boolean): Pair<JxfwAdapter, MutableStateFlow<JxfwState>> {
        val flow =
            MutableStateFlow(
                JxfwState(
                    username = if (loggedIn) "3125000001" else null,
                ),
            )
        val adapter =
            object : JxfwAdapter by app.jxfw {
                override val isSupported: Boolean = true
                override val state: StateFlow<JxfwState> = flow.asStateFlow()
            }
        return adapter to flow
    }

    private fun fakeWorkStudy(
        initialState: WorkStudyState,
        onRefresh: (month: String, jobId: String) -> Unit = { _, _ -> },
    ): Pair<WorkStudyAdapter, MutableStateFlow<WorkStudyState>> {
        val flow = MutableStateFlow(initialState)
        val adapter =
            object : WorkStudyAdapter {
                override val isSupported: Boolean = true
                override val state: StateFlow<WorkStudyState> = flow.asStateFlow()

                override fun hydrate() = Unit

                override fun refresh(
                    month: String,
                    jobApplicationId: String,
                ) {
                    onRefresh(month, jobApplicationId)
                }

                override suspend fun fetchMonth(
                    month: String,
                    jobApplicationId: String,
                    updateActiveState: Boolean,
                ): Result<List<WorkStudyTimesheetItem>> = Result.success(emptyList())

                override fun submitEntries(
                    month: String,
                    jobApplicationId: String,
                    entries: List<PlannedTimesheetEntry>,
                    localTotalHours: Double,
                    onDone: (Result<Int>) -> Unit,
                ) = onDone(Result.success(0))

                override fun deleteEntry(
                    month: String,
                    jobApplicationId: String,
                    id: String,
                    onDone: (Result<Unit>) -> Unit,
                ) = onDone(Result.success(Unit))

                override fun clearError() = Unit
            }
        return adapter to flow
    }

    private fun seedCurrentMonthShift() {
        val today = LocalDate.now()
        val week1Monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val periods =
            listOf(
                PeriodTime(1, LocalTime.of(8, 30), LocalTime.of(9, 30)),
                PeriodTime(2, LocalTime.of(9, 30), LocalTime.of(10, 30)),
                PeriodTime(3, LocalTime.of(14, 0), LocalTime.of(15, 0)),
                PeriodTime(4, LocalTime.of(15, 0), LocalTime.of(16, 0)),
            )
        runBlocking {
            app.repo.load()
            app.repo.ensureDefaultSemester()
            val snap0 = app.repo.snapshot.value
            val sem0 = snap0.currentSemester!!
            val sem = sem0.copy(name = "2026秋", week1Monday = week1Monday, totalWeeks = 20, periods = periods)
            val ts = System.currentTimeMillis()
            val shift =
                Course(
                    id = "ws-shift-1",
                    semesterId = sem.id,
                    name = "图书馆助理",
                    room = "工学馆",
                    dayOfWeek = today.dayOfWeek.value,
                    startPeriod = 3,
                    endPeriod = 4,
                    weeks = setOf(1),
                    colorIndex = 2,
                    source = Source.IMPORT,
                    updatedAt = ts,
                    kind = EventKind.SHIFT,
                )
            app.repo.commit(
                ChangeSet(
                    id = "seed-ws-shift-$ts",
                    description = "seed",
                    source = Source.MANUAL,
                    createdAt = ts,
                    changes = listOf(Change.Modify(sem0, sem), Change.Add(shift)),
                ),
            )
        }
    }

    @Test
    fun `已有排班时顶部仍展示导入排班按钮并可打开导入抽屉`() {
        seedCurrentMonthShift()
        val (jxfw, _) = fakeJxfw(loggedIn = true)
        val (ws, _) = fakeWorkStudy(WorkStudyState(phase = WorkStudyPhase.IDLE))

        withAdapters(jxfw, ws) {
            val lightSettings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)
            rule.setContent {
                val nav = rememberNav()
                val scope = rememberCoroutineScope()
                val actions = remember { Actions(app, scope, nav) }
                GokeTheme(settings = lightSettings) {
                    CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                        WorkStudyScreen(onBack = {})
                    }
                }
            }
            rule.waitForIdle()

            rule.onNodeWithText(ctx.getString(R.string.work_study_shifts_section)).assertIsDisplayed()
            rule.onNodeWithContentDescription(ctx.getString(R.string.work_study_refresh_action)).assertIsDisplayed()
            rule.onNodeWithContentDescription(ctx.getString(R.string.more_options)).assertIsDisplayed()

            rule.onNodeWithContentDescription(ctx.getString(R.string.more_options)).performClick()
            rule.waitForIdle()
            rule.onNodeWithText(ctx.getString(R.string.work_study_settings_action)).assertIsDisplayed()
            rule.onNodeWithText(ctx.getString(R.string.work_study_import_shifts)).assertIsDisplayed()

            rule.onNodeWithText(ctx.getString(R.string.work_study_import_shifts)).performClick()
            rule.waitForIdle()
            rule.onNodeWithText(ctx.getString(R.string.shift_pick_file)).assertIsDisplayed()
        }
    }

    @Test
    fun `未登录时展示去登录按钮并跳转仅登录模式，返回后自动刷新云端工时`() {
        val refreshedMonths = mutableListOf<String>()
        val (jxfw, jxfwFlow) = fakeJxfw(loggedIn = false)
        val (ws, _) =
            fakeWorkStudy(
                initialState = WorkStudyState(phase = WorkStudyPhase.IDLE),
                onRefresh = { month, _ -> refreshedMonths += month },
            )

        withAdapters(jxfw, ws) {
            val nav = Nav(initialTab = Tab.ME)
            var isTop by mutableStateOf(true)
            val lightSettings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)
            rule.setContent {
                val scope = rememberCoroutineScope()
                val actions = remember { Actions(app, scope, nav) }
                GokeTheme(settings = lightSettings) {
                    CompositionLocalProvider(
                        LocalApp provides app,
                        LocalActions provides actions,
                        LocalNav provides nav,
                        LocalRouteIsTop provides isTop,
                    ) {
                        WorkStudyScreen(onBack = {})
                    }
                }
            }
            rule.waitForIdle()

            assertTrue("Signed-out launch should not trigger refresh", refreshedMonths.isEmpty())
            rule.onNodeWithText(ctx.getString(R.string.work_study_cloud_need_login)).assertIsDisplayed()
            rule.onNodeWithText(ctx.getString(R.string.work_study_go_login)).assertIsDisplayed()

            rule.onNodeWithText(ctx.getString(R.string.work_study_go_login)).performClick()
            rule.waitForIdle()
            assertEquals(Route.Jxfw(returnToCaller = true), nav.topEntry?.route)

            // 模拟从教务登录页认证成功返回
            isTop = false
            rule.waitForIdle()
            jxfwFlow.value = JxfwState(username = "3125000001")
            nav.jxfwAuthTick++
            rule.waitForIdle()
            assertTrue("Should wait until WorkStudyScreen is top again", refreshedMonths.isEmpty())

            isTop = true
            rule.waitForIdle()
            assertEquals(1, refreshedMonths.size)
        }
    }

    @Test
    fun `已登录遇到网络错误时展示重试按钮而非静态文本`() {
        val refreshedMonths = mutableListOf<String>()
        val (jxfw, _) = fakeJxfw(loggedIn = true)
        val (ws, _) =
            fakeWorkStudy(
                initialState =
                    WorkStudyState(
                        phase = WorkStudyPhase.ERROR,
                        message = "Unable to resolve host",
                    ),
                onRefresh = { month, _ -> refreshedMonths += month },
            )

        withAdapters(jxfw, ws) {
            val lightSettings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)
            rule.setContent {
                val nav = rememberNav()
                val scope = rememberCoroutineScope()
                val actions = remember { Actions(app, scope, nav) }
                GokeTheme(settings = lightSettings) {
                    CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                        WorkStudyScreen(onBack = {})
                    }
                }
            }
            rule.waitForIdle()
            refreshedMonths.clear()

            rule.onNodeWithText(ctx.getString(R.string.work_study_cloud_offline_empty)).assertIsDisplayed()
            rule.onNodeWithText(ctx.getString(R.string.error_banner_retry)).assertIsDisplayed()

            rule.onNodeWithText(ctx.getString(R.string.error_banner_retry)).performClick()
            rule.waitForIdle()
            assertEquals(1, refreshedMonths.size)
        }
    }

    @Test
    fun `报送抽屉遇到网络异常时映射文案且不展示重新登录按钮`() {
        seedCurrentMonthShift()
        val raw = "java.net.UnknownHostException: Unable to resolve host \"xsgl.gdut.edu.cn\""
        val (jxfw, _) = fakeJxfw(loggedIn = true)
        val (ws, _) =
            fakeWorkStudy(
                initialState =
                    WorkStudyState(
                        phase = WorkStudyPhase.ERROR,
                        message = raw,
                    ),
            )

        withAdapters(jxfw, ws) {
            val nav = Nav(initialTab = Tab.ME)
            val lightSettings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)
            rule.setContent {
                val scope = rememberCoroutineScope()
                val actions = remember { Actions(app, scope, nav) }
                GokeTheme(settings = lightSettings) {
                    CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                        WorkStudyScreen(onBack = {})
                    }
                }
            }
            rule.waitForIdle()

            rule.onNodeWithText(ctx.getString(R.string.work_study_push)).performClick()
            rule.waitForIdle()

            rule.onNodeWithText(ctx.getString(R.string.error_banner_network)).assertIsDisplayed()
            rule.onAllNodesWithText("UnknownHostException", substring = true).assertCountEquals(0)
            rule.onNodeWithText(ctx.getString(R.string.work_study_push_retry)).assertIsDisplayed()
            rule.onAllNodesWithText(ctx.getString(R.string.error_banner_relogin)).assertCountEquals(0)
        }
    }

    @Test
    fun `报送抽屉遇到会话过期异常时映射文案并展示重新登录按钮`() {
        seedCurrentMonthShift()
        val raw = "HTTP 401 Unauthorized: session expired"
        val (jxfw, _) = fakeJxfw(loggedIn = true)
        val (ws, _) =
            fakeWorkStudy(
                initialState =
                    WorkStudyState(
                        phase = WorkStudyPhase.ERROR,
                        message = raw,
                    ),
            )

        withAdapters(jxfw, ws) {
            val nav = Nav(initialTab = Tab.ME)
            val lightSettings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)
            rule.setContent {
                val scope = rememberCoroutineScope()
                val actions = remember { Actions(app, scope, nav) }
                GokeTheme(settings = lightSettings) {
                    CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                        WorkStudyScreen(onBack = {})
                    }
                }
            }
            rule.waitForIdle()

            rule.onNodeWithText(ctx.getString(R.string.work_study_push)).performClick()
            rule.waitForIdle()

            rule.onNodeWithText(ctx.getString(R.string.error_banner_session_expired)).assertIsDisplayed()
            rule.onAllNodesWithText("Unauthorized", substring = true).assertCountEquals(0)
            rule.onNodeWithText(ctx.getString(R.string.error_banner_relogin)).assertIsDisplayed()

            rule.onNodeWithText(ctx.getString(R.string.error_banner_relogin)).performClick()
            rule.waitForIdle()
            assertEquals(Route.Jxfw(returnToCaller = true), nav.topEntry?.route)
        }
    }
}
