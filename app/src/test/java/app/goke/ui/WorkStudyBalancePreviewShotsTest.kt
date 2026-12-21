package app.goke.ui

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.campus.WorkStudyAdapter
import app.goke.core.campus.WorkStudyBrief
import app.goke.core.campus.WorkStudyMonthCache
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
import app.goke.core.workstudy.WorkStudyBalancePlanner
import app.goke.core.workstudy.WorkStudyCarryInInfo
import app.goke.core.workstudy.WorkStudyLogic
import app.goke.core.workstudy.WorkStudyPolicy
import app.goke.core.workstudy.WorkStudyPreviewLabels
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.screens.TimetableScreen
import app.goke.ui.screens.WorkStudyScreen
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class WorkStudyBalancePreviewShotsTest {
    @get:Rule val rule = createComposeRule()

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/shots").apply { mkdirs() }
        val file = File(dir, "$name.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Expected non-empty screenshot $name", file.exists() && file.length() > 10_000L)
    }

    private fun installMockWorkStudy(
        app: GokeApp,
        month: YearMonth = YearMonth.of(2026, 12),
    ) {
        val nowMs = System.currentTimeMillis()
        val monthStr = month.toString()
        val remoteItems =
            listOf(
                WorkStudyTimesheetItem("r-1", "job-demo", "2026-12-01", listOf("14:00 - 18:00"), "well", 4.0),
                WorkStudyTimesheetItem("r-2", "job-demo", "2026-12-07", listOf("14:00 - 18:00"), "well", 4.0),
            )
        val brief = WorkStudyBrief(workDays = 2, hourlyWage = 23.7, workingHours = 8.0, wage = 189.6)
        val cache = WorkStudyMonthCache(month = monthStr, items = remoteItems, brief = brief, lastSyncAt = nowMs)
        val mockAdapter =
            object : WorkStudyAdapter {
                override val isSupported: Boolean = true
                private val _state =
                    MutableStateFlow(
                        WorkStudyState(
                            month = monthStr,
                            jobApplicationId = "job-demo",
                            jobName = "图书馆助理",
                            items = remoteItems,
                            brief = brief,
                            phase = WorkStudyPhase.IDLE,
                            lastSyncAt = nowMs,
                            cachedMonths = mapOf(monthStr to cache),
                        ),
                    )
                override val state: StateFlow<WorkStudyState> = _state.asStateFlow()

                override fun hydrate() = Unit

                override fun refresh(
                    month: String,
                    jobApplicationId: String,
                ) = Unit

                override suspend fun fetchMonth(
                    month: String,
                    jobApplicationId: String,
                    updateActiveState: Boolean,
                ): Result<List<WorkStudyTimesheetItem>> = Result.success(remoteItems)

                override fun submitEntries(
                    month: String,
                    jobApplicationId: String,
                    entries: List<PlannedTimesheetEntry>,
                    localTotalHours: Double,
                    onDone: (Result<Int>) -> Unit,
                ) = onDone(Result.success(entries.size))

                override fun deleteEntry(
                    month: String,
                    jobApplicationId: String,
                    id: String,
                    onDone: (Result<Unit>) -> Unit,
                ) = onDone(Result.success(Unit))

                override fun clearError() = Unit
            }
        val field = GokeApp::class.java.getDeclaredField("workStudy")
        field.isAccessible = true
        field.set(app, mockAdapter)
    }

    private fun seedMockSchedule(app: GokeApp) {
        val periods =
            listOf(
                PeriodTime(1, LocalTime.of(8, 30), LocalTime.of(9, 30)),
                PeriodTime(2, LocalTime.of(9, 30), LocalTime.of(10, 30)),
                PeriodTime(3, LocalTime.of(10, 30), LocalTime.of(11, 30)),
                PeriodTime(4, LocalTime.of(11, 30), LocalTime.of(12, 30)),
                PeriodTime(5, LocalTime.of(14, 0), LocalTime.of(15, 0)),
                PeriodTime(6, LocalTime.of(15, 0), LocalTime.of(16, 0)),
                PeriodTime(7, LocalTime.of(16, 0), LocalTime.of(17, 0)),
                PeriodTime(8, LocalTime.of(17, 0), LocalTime.of(18, 0)),
            )
        runBlocking {
            app.repo.load()
            val snap0 = app.repo.snapshot.value
            val sem0 = snap0.currentSemester!!
            val sem =
                sem0.copy(
                    name = "2026秋",
                    week1Monday = LocalDate.of(2026, 9, 7),
                    totalWeeks = 20,
                    periods = periods,
                )
            val ts = System.currentTimeMillis()
            val courses =
                listOf(
                    // 11月超额 34h -> 2h 自动结转至 12月（待用户显式开启）
                    Course(id = "nov-mon", semesterId = sem.id, name = "图书馆助理", room = "图书馆", dayOfWeek = 1, startPeriod = 5, endPeriod = 8, weeks = setOf(9, 10, 11, 12), colorIndex = 2, source = Source.IMPORT, updatedAt = ts, kind = EventKind.SHIFT),
                    Course(id = "nov-wed", semesterId = sem.id, name = "图书馆助理", room = "图书馆", dayOfWeek = 3, startPeriod = 5, endPeriod = 8, weeks = setOf(9, 10, 11, 12), colorIndex = 2, source = Source.IMPORT, updatedAt = ts, kind = EventKind.SHIFT),
                    Course(id = "nov-fri", semesterId = sem.id, name = "图书馆助理", room = "图书馆", dayOfWeek = 5, startPeriod = 1, endPeriod = 2, weeks = setOf(12), colorIndex = 2, source = Source.IMPORT, updatedAt = ts, kind = EventKind.SHIFT),
                    // 12月第13周 (11/30-12/6)：周二4h + 周三4h + 周四2h = 10h（超周上限 2h -> 削峰）
                    Course(id = "dec-w13-tue", semesterId = sem.id, name = "图书馆助理", room = "工学馆", dayOfWeek = 2, startPeriod = 5, endPeriod = 8, weeks = setOf(13), colorIndex = 2, source = Source.IMPORT, updatedAt = ts, kind = EventKind.SHIFT),
                    Course(id = "dec-w13-wed", semesterId = sem.id, name = "图书馆助理", room = "工学馆", dayOfWeek = 3, startPeriod = 5, endPeriod = 8, weeks = setOf(13), colorIndex = 2, source = Source.IMPORT, updatedAt = ts, kind = EventKind.SHIFT),
                    Course(id = "dec-w13-thu", semesterId = sem.id, name = "图书馆助理", room = "工学馆", dayOfWeek = 4, startPeriod = 1, endPeriod = 2, weeks = setOf(13), colorIndex = 2, source = Source.IMPORT, updatedAt = ts, kind = EventKind.SHIFT),
                    // 12月第14-16周：每周 8h（共24h）+ 第17周2h -> 全月 36h（超月上限 4h -> 询问是否结转至1月）
                    Course(id = "dec-mon", semesterId = sem.id, name = "图书馆助理", room = "图书馆", dayOfWeek = 1, startPeriod = 5, endPeriod = 8, weeks = setOf(14, 15, 16), colorIndex = 2, source = Source.IMPORT, updatedAt = ts, kind = EventKind.SHIFT),
                    Course(id = "dec-wed", semesterId = sem.id, name = "图书馆助理", room = "图书馆", dayOfWeek = 3, startPeriod = 5, endPeriod = 8, weeks = setOf(14, 15, 16), colorIndex = 2, source = Source.IMPORT, updatedAt = ts, kind = EventKind.SHIFT),
                    Course(id = "dec-w17-mon", semesterId = sem.id, name = "图书馆助理", room = "图书馆", dayOfWeek = 1, startPeriod = 1, endPeriod = 2, weeks = setOf(17), colorIndex = 2, source = Source.IMPORT, updatedAt = ts, kind = EventKind.SHIFT),
                    // 常规课程（填谷时会自动避让）
                    Course(id = "cls-math", semesterId = sem.id, name = "高等数学", room = "教2-101", dayOfWeek = 1, startPeriod = 1, endPeriod = 2, weeks = setOf(13, 14, 15, 16, 17), colorIndex = 0, source = Source.IMPORT, updatedAt = ts, kind = EventKind.NORMAL),
                    Course(id = "cls-phys", semesterId = sem.id, name = "大学物理", room = "教3-204", dayOfWeek = 2, startPeriod = 1, endPeriod = 2, weeks = setOf(13, 14, 15, 16, 17), colorIndex = 1, source = Source.IMPORT, updatedAt = ts, kind = EventKind.NORMAL),
                    Course(id = "cls-ds", semesterId = sem.id, name = "数据结构", room = "实验楼305", dayOfWeek = 5, startPeriod = 5, endPeriod = 6, weeks = setOf(13, 14, 15, 16, 17), colorIndex = 3, source = Source.IMPORT, updatedAt = ts, kind = EventKind.NORMAL),
                )
            app.repo.commit(
                ChangeSet(
                    "seed-ws-balance-$ts",
                    "seed",
                    Source.MANUAL,
                    ts,
                    listOf(Change.Modify(sem0, sem)) + courses.map { Change.Add(it) },
                ),
            )
            app.settings.update {
                it.copy(
                    workStudyBalanceEnabled = true,
                    workStudyWeeklyCapHours = 8f,
                    workStudyMonthlyCapHours = 32f,
                    workStudyHourlyWage = 23.7f,
                    workStudyCarryoverJson = "",
                    darkMode = DarkMode.LIGHT,
                )
            }
        }
    }

    @Test
    fun renderWorkStudyMainAndPushSheetLight() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        seedMockSchedule(app)
        installMockWorkStudy(app)

        val lightSettings = Settings(themeSource = ThemeSource.PRESET, preset = "mint", darkMode = DarkMode.LIGHT, workStudyBalanceEnabled = true)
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
        saveShot("ws_balance_main_light")

        // 展开报送确认抽屉并截图
        rule.onNodeWithText("报送本月工时").performClick()
        rule.waitForIdle()
        saveShot("ws_balance_push_sheet_light")
    }

    @Test
    fun renderWorkStudyMainDark() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        seedMockSchedule(app)
        installMockWorkStudy(app)

        val darkSettings = Settings(themeSource = ThemeSource.PRESET, preset = "mint", darkMode = DarkMode.DARK, amoledBlack = false, workStudyBalanceEnabled = true)
        rule.setContent {
            val nav = rememberNav()
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = darkSettings) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    WorkStudyScreen(onBack = {})
                }
            }
        }
        rule.waitForIdle()
        saveShot("ws_balance_main_dark")
    }

    @Test
    fun renderTimetableBalancePreviewLight() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        seedMockSchedule(app)
        installMockWorkStudy(app)

        // 演示：12月第13周 10h（削峰 2h）填谷至第14周空余日（+2h），同时演示 11月结转 2h 纳入预览
        val snap = app.repo.snapshot.value
        val month = YearMonth.of(2026, 12)
        val summary = WorkStudyLogic.summarizeMonth(snap, month, hourlyWage = 23.7)
        val carryIn =
            listOf(
                WorkStudyCarryInInfo(
                    sourceMonth = YearMonth.of(2026, 11),
                    minutes = 120,
                    isRecorded = false,
                ),
            )
        // 用 18h 场景确保第13周削峰 2h 后能直观看到绿色新增填谷块落在第14/15周
        val liteSnap =
            snap.copy(
                courses = snap.courses.filterNot { it.id == "dec-mon" || it.id == "dec-wed" },
            )
        val liteSummary = WorkStudyLogic.summarizeMonth(liteSnap, month, hourlyWage = 23.7)
        val plan =
            WorkStudyBalancePlanner.planMonth(
                snapshot = liteSnap,
                summary = liteSummary,
                carryIn = carryIn,
                policy = WorkStudyPolicy(),
            )
        val labels =
            WorkStudyPreviewLabels(
                shavedOutName = app.getString(R.string.work_study_preview_shaved),
                keptAfterShaveTemplate = app.getString(R.string.work_study_preview_kept_fmt),
                valleyFillTemplate = app.getString(R.string.work_study_preview_fill_fmt),
                carryInTemplate = app.getString(R.string.work_study_preview_carry_fmt),
                fromMonthTemplate = app.getString(R.string.work_study_preview_from_month_fmt),
                fromDateTemplate = app.getString(R.string.work_study_preview_from_date_fmt),
            )
        val preview = WorkStudyBalancePlanner.buildTimetablePreview(liteSnap, liteSummary, plan, labels)
        app.advanced.stageSyncDiffPreview(preview.before, preview.after, preview.report)

        val lightSettings = Settings(themeSource = ThemeSource.PRESET, preset = "mint", darkMode = DarkMode.LIGHT)
        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TIMETABLE)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    TimetableScreen()
                }
            }
        }
        rule.waitForIdle()
        saveShot("ws_balance_timetable_preview_light")

        // 也截取「查看明细」弹窗效果，展示可点击跳转各周的调剂列表
        rule.onNodeWithText("查看明细").performClick()
        rule.waitForIdle()
        saveShot("ws_balance_timetable_detail_light")
    }
}
