package app.goke.ui.screens

import android.content.Context
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Course
import app.goke.core.model.GdutPeriods
import app.goke.core.model.PeriodTime
import app.goke.core.model.Semester
import app.goke.core.model.Source
import app.goke.data.Settings
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Nav
import app.goke.ui.Route
import app.goke.ui.Tab
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import java.time.LocalDate
import java.time.LocalTime

/** 校验编辑课表 / 节次设置 / 课表切换抽屉按目标 semesterId 透传与防误改主课表守卫。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xxhdpi", application = SmokeTestApp::class)
class EditTimetableSemesterRoutingTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    private fun seedSemesters(
        primary: Semester,
        vararg others: Semester,
        courses: List<Course> = emptyList(),
    ) = runBlocking {
        app.repo.load()
        val existing =
            app.repo.snapshot.value
                .live()
        val clearChanges =
            existing.courses.map { Change.Remove(it) } + existing.semesters.map { Change.Remove(it) }
        if (clearChanges.isNotEmpty()) {
            app.repo.commit(
                ChangeSet(
                    id = "clear-${System.nanoTime()}",
                    description = "clear",
                    source = Source.MANUAL,
                    createdAt = 50L,
                    changes = clearChanges,
                ),
            )
        }
        val allSemesters = listOf(primary) + others
        val cs =
            ChangeSet(
                id = "seed-${System.nanoTime()}",
                description = "seed",
                source = Source.MANUAL,
                createdAt = 100L,
                changes = allSemesters.map { Change.Add(it) } + courses.map { Change.Add(it) },
            )
        app.repo.commit(cs)
    }

    private fun testActions(nav: Nav) = Actions(app, rule.activity.lifecycleScopeOrMain(), nav)

    @Test
    fun `PeriodsScreen 按参考课表 semesterId 加载展示名称徽标且退出仅写入参考课表`() {
        val primaryPeriods = GdutPeriods.default.take(4)
        val refPeriods =
            listOf(
                PeriodTime(1, LocalTime.of(8, 0), LocalTime.of(8, 45)),
                PeriodTime(2, LocalTime.of(8, 55), LocalTime.of(9, 40)),
            )
        val primary =
            Semester(
                id = "sem-primary",
                name = "2026 主课表",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 18,
                periods = primaryPeriods,
                isCurrent = true,
                isReference = false,
                updatedAt = 10L,
            )
        val ref =
            Semester(
                id = "sem-ref",
                name = "室友参考课表",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 16,
                periods = refPeriods,
                isCurrent = false,
                isReference = true,
                updatedAt = 10L,
            )
        seedSemesters(primary, ref)

        val nav = Nav(initialTab = Tab.TIMETABLE)
        var showPeriods by mutableStateOf(true)

        rule.setContent {
            val scope = rememberCoroutineScope()
            val actions = remember(nav) { Actions(app, scope, nav) }
            CompositionLocalProvider(
                LocalApp provides app,
                LocalNav provides nav,
                LocalActions provides actions,
            ) {
                GokeTheme(Settings()) {
                    if (showPeriods) {
                        PeriodsScreen(onBack = { showPeriods = false }, semesterId = ref.id)
                    }
                }
            }
        }

        rule.onNodeWithText(ref.name).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.timetable_badge_reference)).assertIsDisplayed()
        rule.onNodeWithText("08:00").assertIsDisplayed()

        // 添加一节课并退出页面触发 DisposableEffect 自动保存
        rule.onNodeWithText(ctx.getString(R.string.add_period)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.period_n, 3)).assertIsDisplayed()
        rule.onNodeWithContentDescription(ctx.getString(R.string.back)).performClick()
        rule.waitForIdle()

        rule.waitUntil(5_000) {
            val liveRef =
                app.repo.snapshot.value
                    .live()
                    .semesters
                    .firstOrNull { it.id == ref.id }
            liveRef?.periods?.size == 3
        }

        val liveSnap =
            app.repo.snapshot.value
                .live()
        assertEquals(primaryPeriods, liveSnap.semesters.first { it.id == primary.id }.periods)
        assertEquals(
            3,
            liveSnap.semesters
                .first { it.id == ref.id }
                .periods.size,
        )
    }

    @Test
    fun `EditTimetableScreen 按参考课表 semesterId 加载并向嵌套路由透传该 semesterId`() {
        val primary =
            Semester(
                id = "sem-primary-edit",
                name = "主课表学期",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 18,
                isCurrent = true,
                isReference = false,
                updatedAt = 10L,
            )
        val ref =
            Semester(
                id = "sem-ref-edit",
                name = "搭子课表",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 16,
                isCurrent = false,
                isReference = true,
                updatedAt = 10L,
            )
        val primaryCourse =
            Course(
                id = "c-primary",
                semesterId = primary.id,
                name = "高等数学",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1, 2),
                updatedAt = 10L,
            )
        val refCourse =
            Course(
                id = "c-ref",
                semesterId = ref.id,
                name = "线性代数",
                dayOfWeek = 2,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(1, 2),
                updatedAt = 10L,
            )
        seedSemesters(primary, ref, courses = listOf(primaryCourse, refCourse))

        val nav = Nav(initialTab = Tab.TIMETABLE)
        val actions = testActions(nav)

        rule.setContent {
            CompositionLocalProvider(
                LocalApp provides app,
                LocalNav provides nav,
                LocalActions provides actions,
            ) {
                GokeTheme(Settings()) {
                    EditTimetableScreen(onBack = {}, semesterId = ref.id)
                }
            }
        }

        // 展示参考课表徽标与该课表课程，不展示主课表课程、教务同步卡和全局切换学期入口
        rule.onNodeWithText(ctx.getString(R.string.timetable_badge_reference)).assertIsDisplayed()
        rule.onNodeWithText("线性代数").assertIsDisplayed()
        rule.onAllNodesWithText("高等数学").assertCountEquals(0)
        rule.onAllNodesWithText(ctx.getString(R.string.jxfw_card_title)).assertCountEquals(0)
        rule.onAllNodesWithText(ctx.getString(R.string.semester_switch_title)).assertCountEquals(0)

        // 点击节次时间 -> 透传 Route.Periods(semesterId = ref.id)
        rule.onNodeWithText(ctx.getString(R.string.semester_schedule_label)).performClick()
        rule.waitForIdle()
        assertEquals(Route.Periods(semesterId = ref.id), nav.topEntry?.route)

        // 点击新建课程 -> 透传 Route.CourseEdit(null, semesterId = ref.id)
        rule.onNodeWithText(ctx.getString(R.string.new_course)).performClick()
        rule.waitForIdle()
        assertEquals(Route.CourseEdit(id = null, semesterId = ref.id), nav.topEntry?.route)

        // 点击导入课表文件 -> 透传 Route.Import(null, targetSemesterId = ref.id)
        rule.onNodeWithText(ctx.getString(R.string.import_timetable_file)).performClick()
        rule.waitForIdle()
        assertEquals(Route.Import(uri = null, targetSemesterId = ref.id), nav.topEntry?.route)
    }

    @Test
    fun `EditTimetableScreen 编辑往期非主课表隐藏教务同步卡与全局切换并透传 targetSemesterId`() {
        val primary =
            Semester(
                id = "sem-sec-primary",
                name = "2026 春主课表",
                week1Monday = LocalDate.of(2026, 3, 2),
                totalWeeks = 18,
                isCurrent = true,
                isReference = false,
                updatedAt = 10L,
            )
        val secondary =
            Semester(
                id = "sem-sec-archive",
                name = "2025 秋往期课表",
                week1Monday = LocalDate.of(2025, 9, 1),
                totalWeeks = 18,
                isCurrent = false,
                isReference = false,
                updatedAt = 10L,
            )
        seedSemesters(primary, secondary)

        val nav = Nav(initialTab = Tab.TIMETABLE)
        val actions = testActions(nav)

        rule.setContent {
            CompositionLocalProvider(
                LocalApp provides app,
                LocalNav provides nav,
                LocalActions provides actions,
            ) {
                GokeTheme(Settings()) {
                    EditTimetableScreen(onBack = {}, semesterId = secondary.id)
                }
            }
        }

        rule.onNodeWithText(ctx.getString(R.string.timetable_badge_archive)).assertIsDisplayed()
        // 非主课表（非参考课表）仍展示绑定自身学期的教务同步卡片，但隐藏全局学期切换入口。
        rule.onNodeWithText(ctx.getString(R.string.jxfw_card_title)).assertIsDisplayed()
        rule.onAllNodesWithText(ctx.getString(R.string.semester_switch_title)).assertCountEquals(0)

        rule.onNodeWithText(ctx.getString(R.string.import_timetable_file)).performClick()
        rule.waitForIdle()
        assertEquals(Route.Import(uri = null, targetSemesterId = secondary.id), nav.topEntry?.route)
    }

    @Test
    fun `EditTimetableScreen 切换主课表需二次确认且确认后更新当前编辑目标`() {
        val primary =
            Semester(
                id = "sem-sw-confirm-primary",
                name = "2026 春主课表",
                week1Monday = LocalDate.of(2026, 3, 2),
                totalWeeks = 18,
                isCurrent = true,
                isReference = false,
                updatedAt = 10L,
            )
        val secondary =
            Semester(
                id = "sem-sw-confirm-secondary",
                name = "2026 秋备用课表",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 18,
                isCurrent = false,
                isReference = false,
                updatedAt = 10L,
            )
        val ref =
            Semester(
                id = "sem-sw-confirm-ref",
                name = "室友参考课表",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 16,
                isCurrent = false,
                isReference = true,
                updatedAt = 10L,
            )
        seedSemesters(primary, secondary, ref)

        val nav = Nav(initialTab = Tab.TIMETABLE)
        val actions = testActions(nav)

        rule.setContent {
            CompositionLocalProvider(
                LocalApp provides app,
                LocalNav provides nav,
                LocalActions provides actions,
            ) {
                GokeTheme(Settings()) {
                    EditTimetableScreen(onBack = {}, semesterId = primary.id)
                }
            }
        }

        // 主课表应保留教务同步卡与切换学期入口
        rule.onNodeWithText(ctx.getString(R.string.jxfw_card_title)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.semester_switch_title)).assertIsDisplayed()

        // 打开切换弹窗并点击参考课表 -> 不应弹出确认框也不应修改 isCurrent
        rule.onNodeWithText(ctx.getString(R.string.semester_switch_title)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(ref.name).performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText(ctx.getString(R.string.semester_switch_confirm_title)).assertCountEquals(0)
        assertEquals(
            primary.id,
            app.repo.snapshot.value
                .live()
                .currentSemester
                ?.id,
        )

        // 点击备用个人学期 -> 弹出确认框，取消后不修改 isCurrent
        rule.onNodeWithText(secondary.name).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.semester_switch_confirm_title)).assertIsDisplayed()
        assertEquals(
            primary.id,
            app.repo.snapshot.value
                .live()
                .currentSemester
                ?.id,
        )
        rule.onNodeWithText(ctx.getString(R.string.cancel)).performClick()
        rule.waitForIdle()
        assertEquals(
            primary.id,
            app.repo.snapshot.value
                .live()
                .currentSemester
                ?.id,
        )

        // 再次选择并确认 -> 修改 isCurrent 且编辑页切到新主课表，不再钉死在旧学期
        rule.onNodeWithText(ctx.getString(R.string.semester_switch_title)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(secondary.name).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.semester_switch_confirm_action)).performClick()
        rule.waitForIdle()

        rule.waitUntil(5_000) {
            app.repo.snapshot.value
                .live()
                .currentSemester
                ?.id == secondary.id
        }
        assertEquals(
            secondary.id,
            app.repo.snapshot.value
                .live()
                .currentSemester
                ?.id,
        )
        rule.onNodeWithText(ctx.getString(R.string.semester_schedule_label)).performClick()
        rule.waitForIdle()
        assertEquals(Route.Periods(semesterId = secondary.id), nav.topEntry?.route)
    }

    @Test
    fun `TimetableSwitcherSheet 每一行包括单主课表与参考课表都提供编辑入口`() {
        val primary =
            Semester(
                id = "sem-sw-primary",
                name = "主课表",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 18,
                isCurrent = true,
                isReference = false,
                updatedAt = 10L,
            )
        val ref =
            Semester(
                id = "sem-sw-ref",
                name = "参考课表A",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 16,
                isCurrent = false,
                isReference = true,
                updatedAt = 10L,
            )
        seedSemesters(primary, ref)

        val nav = Nav(initialTab = Tab.TIMETABLE)
        val actions = testActions(nav)
        val editedTargets = mutableListOf<String>()
        val switcherSnap =
            app.repo.snapshot.value
                .live()

        rule.setContent {
            CompositionLocalProvider(
                LocalApp provides app,
                LocalNav provides nav,
                LocalActions provides actions,
            ) {
                GokeTheme(Settings()) {
                    TimetableSwitcherSheet(
                        visible = true,
                        snap = switcherSnap,
                        primarySemester = primary,
                        viewedSemester = primary,
                        onSelect = {},
                        onCreatedAndSelect = {},
                        onEditSemester = { editedTargets += it.id },
                        onDismiss = {},
                    )
                }
            }
        }

        // 两行都应展示更多菜单按钮
        val moreButtons = rule.onAllNodesWithContentDescription(ctx.getString(R.string.more_options))
        moreButtons.assertCountEquals(2)

        // 打开第二行（参考课表）菜单并点击「编辑课表」
        moreButtons[1].performClick()
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.edit_timetable)).performClick()
        rule.waitForIdle()

        assertEquals(listOf(ref.id), editedTargets)
    }

    @Test
    fun `目标课表在编辑期间被删除时自动关闭且不误改主课表`() {
        val primaryPeriods = GdutPeriods.default.take(4)
        val refPeriods = GdutPeriods.default.take(2)
        val primary =
            Semester(
                id = "sem-del-primary",
                name = "主课表",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 18,
                periods = primaryPeriods,
                isCurrent = true,
                isReference = false,
                updatedAt = 10L,
            )
        val ref =
            Semester(
                id = "sem-del-ref",
                name = "待删除参考课表",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 16,
                periods = refPeriods,
                isCurrent = false,
                isReference = true,
                updatedAt = 10L,
            )
        seedSemesters(primary, ref)

        val nav = Nav(initialTab = Tab.TIMETABLE)
        val actions = testActions(nav)
        var backedOut by mutableStateOf(false)

        rule.setContent {
            CompositionLocalProvider(
                LocalApp provides app,
                LocalNav provides nav,
                LocalActions provides actions,
            ) {
                GokeTheme(Settings()) {
                    if (!backedOut) {
                        PeriodsScreen(onBack = { backedOut = true }, semesterId = ref.id)
                    }
                }
            }
        }

        // 先在编辑态添加一节
        rule.onNodeWithText(ctx.getString(R.string.add_period)).performClick()
        rule.waitForIdle()

        // 外部删除目标参考课表
        runBlocking {
            app.repo.commit(
                ChangeSet(
                    id = "delete-ref",
                    description = "delete",
                    source = Source.MANUAL,
                    createdAt = 200L,
                    changes = listOf(Change.Remove(ref)),
                ),
            )
        }

        rule.waitUntil(5_000) { backedOut }
        assertTrue(backedOut)

        // 主课表未受污染，参考课表仍保持已删除状态
        val liveSnap =
            app.repo.snapshot.value
                .live()
        assertEquals(primaryPeriods, liveSnap.semesters.first { it.id == primary.id }.periods)
        assertTrue(liveSnap.semesters.none { it.id == ref.id })
    }

    @Test
    fun `无参打开 EditTimetableScreen 保持默认加载主课表`() {
        val primary =
            Semester(
                id = "sem-default-primary",
                name = "默认主课表",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 18,
                isCurrent = true,
                isReference = false,
                updatedAt = 10L,
            )
        val ref =
            Semester(
                id = "sem-default-ref",
                name = "默认参考课表",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 16,
                isCurrent = false,
                isReference = true,
                updatedAt = 10L,
            )
        seedSemesters(primary, ref)

        val nav = Nav(initialTab = Tab.TIMETABLE)
        val actions = testActions(nav)

        rule.setContent {
            CompositionLocalProvider(
                LocalApp provides app,
                LocalNav provides nav,
                LocalActions provides actions,
            ) {
                GokeTheme(Settings()) {
                    EditTimetableScreen(onBack = {})
                }
            }
        }

        // 主课表不显示参考课表徽标，且点击节次时间透传主课表 ID
        rule.onAllNodesWithText(ctx.getString(R.string.timetable_badge_reference)).assertCountEquals(0)
        rule.onNodeWithText(ctx.getString(R.string.semester_schedule_label)).performClick()
        rule.waitForIdle()
        assertEquals(Route.Periods(semesterId = primary.id), nav.topEntry?.route)
    }

    @Test
    fun `EditTimetableScreen 名称清空后退出仍保存其余修改并保留原名称弹提示`() {
        ShadowToast.reset()
        val primary =
            Semester(
                id = "sem-blank-exit",
                name = "2026 秋主课表",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 18,
                isCurrent = true,
                isReference = false,
                updatedAt = 10L,
            )
        seedSemesters(primary)

        val nav = Nav(initialTab = Tab.TIMETABLE)
        val actions = testActions(nav)
        var showEdit by mutableStateOf(true)

        rule.setContent {
            CompositionLocalProvider(
                LocalApp provides app,
                LocalNav provides nav,
                LocalActions provides actions,
            ) {
                GokeTheme(Settings()) {
                    if (showEdit) {
                        EditTimetableScreen(onBack = { showEdit = false }, semesterId = primary.id)
                    }
                }
            }
        }

        rule.onNodeWithText(primary.name).performTextClearance()
        rule.onNodeWithText("+").performClick()
        rule.waitForIdle()

        rule.onNodeWithContentDescription(ctx.getString(R.string.back)).performClick()
        rule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()

        rule.waitUntil(5_000) {
            app.repo.snapshot.value
                .live()
                .semesters
                .firstOrNull { it.id == primary.id }
                ?.totalWeeks == 19
        }

        val saved =
            app.repo.snapshot.value
                .live()
                .semesters
                .first { it.id == primary.id }
        assertEquals(primary.name, saved.name)
        assertEquals(19, saved.totalWeeks)
        assertEquals(ctx.getString(R.string.semester_name_kept_previous_toast), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `EditTimetableScreen 名称清空后切换主课表仍刷新保存其余修改并保留原名称`() {
        ShadowToast.reset()
        val primary =
            Semester(
                id = "sem-blank-switch-primary",
                name = "2026 春主课表",
                week1Monday = LocalDate.of(2026, 3, 2),
                totalWeeks = 18,
                isCurrent = true,
                isReference = false,
                updatedAt = 10L,
            )
        val secondary =
            Semester(
                id = "sem-blank-switch-secondary",
                name = "2026 秋备用课表",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 16,
                isCurrent = false,
                isReference = false,
                updatedAt = 10L,
            )
        seedSemesters(primary, secondary)

        val nav = Nav(initialTab = Tab.TIMETABLE)
        val actions = testActions(nav)

        rule.setContent {
            CompositionLocalProvider(
                LocalApp provides app,
                LocalNav provides nav,
                LocalActions provides actions,
            ) {
                GokeTheme(Settings()) {
                    EditTimetableScreen(onBack = {}, semesterId = primary.id)
                }
            }
        }

        rule.onNode(hasSetTextAction()).performTextClearance()
        rule.onNodeWithText("+").performClick()
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.semester_switch_title)).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText(secondary.name).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.semester_switch_confirm_action)).performClick()
        rule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()

        rule.waitUntil(5_000) {
            val live =
                app.repo.snapshot.value
                    .live()
            live.currentSemester?.id == secondary.id &&
                live.semesters.firstOrNull { it.id == primary.id }?.totalWeeks == 19
        }

        val liveSnap =
            app.repo.snapshot.value
                .live()
        val updatedPrimary = liveSnap.semesters.first { it.id == primary.id }
        assertEquals(primary.name, updatedPrimary.name)
        assertEquals(19, updatedPrimary.totalWeeks)
        assertEquals(ctx.getString(R.string.semester_name_kept_previous_toast), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `EditTimetableScreen 名称清空后复制到下学期仍刷新保存其余修改并保留原名称`() {
        ShadowToast.reset()
        val primary =
            Semester(
                id = "sem-blank-copy-primary",
                name = "2026 春主课表",
                week1Monday = LocalDate.of(2026, 3, 2),
                totalWeeks = 18,
                isCurrent = true,
                isReference = false,
                updatedAt = 10L,
            )
        seedSemesters(primary)

        val nav = Nav(initialTab = Tab.TIMETABLE)
        val actions = testActions(nav)

        rule.setContent {
            CompositionLocalProvider(
                LocalApp provides app,
                LocalNav provides nav,
                LocalActions provides actions,
            ) {
                GokeTheme(Settings()) {
                    EditTimetableScreen(onBack = {}, semesterId = primary.id)
                }
            }
        }

        rule.onNode(hasSetTextAction()).performTextClearance()
        rule.onNodeWithText("+").performClick()
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.copy_next_semester)).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onAllNodes(hasSetTextAction())[1].performTextInput("2026 秋新学期")
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.ok)).performClick()
        rule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()

        rule.waitUntil(5_000) {
            val live =
                app.repo.snapshot.value
                    .live()
            live.semesters.size == 2 &&
                live.semesters.firstOrNull { it.id == primary.id }?.totalWeeks == 19
        }

        val liveSnap =
            app.repo.snapshot.value
                .live()
        val updatedPrimary = liveSnap.semesters.first { it.id == primary.id }
        assertEquals(primary.name, updatedPrimary.name)
        assertEquals(19, updatedPrimary.totalWeeks)
        assertEquals(ctx.getString(R.string.semester_name_kept_previous_toast), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `PeriodsScreen 末节结束于 23_15 时新增节次钳制到 23_59 并正常保存`() {
        val latePeriods =
            listOf(
                PeriodTime(1, LocalTime.of(22, 30), LocalTime.of(23, 15)),
            )
        val sem =
            Semester(
                id = "sem-late-clamp",
                name = "深夜课表",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 18,
                periods = latePeriods,
                isCurrent = true,
                updatedAt = 10L,
            )
        seedSemesters(sem)

        val nav = Nav(initialTab = Tab.TIMETABLE)
        val actions = testActions(nav)
        var showPeriods by mutableStateOf(true)

        rule.setContent {
            CompositionLocalProvider(
                LocalApp provides app,
                LocalNav provides nav,
                LocalActions provides actions,
            ) {
                GokeTheme(Settings()) {
                    if (showPeriods) {
                        PeriodsScreen(onBack = { showPeriods = false }, semesterId = sem.id)
                    }
                }
            }
        }

        rule.onNodeWithText(ctx.getString(R.string.add_period)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText("23:20").assertIsDisplayed()
        rule.onNodeWithText("23:59").assertIsDisplayed()

        rule.onNodeWithContentDescription(ctx.getString(R.string.back)).performClick()
        rule.waitForIdle()

        rule.waitUntil(5_000) {
            app.repo.snapshot.value
                .live()
                .semesters
                .firstOrNull { it.id == sem.id }
                ?.periods
                ?.size == 2
        }

        val savedPeriods =
            app.repo.snapshot.value
                .live()
                .semesters
                .first { it.id == sem.id }
                .periods
        assertEquals(PeriodTime(2, LocalTime.of(23, 20), LocalTime.of(23, 59)), savedPeriods[1])
    }

    @Test
    fun `PeriodsScreen 末节结束于 23_55 时阻止跨午夜新增并提示用户`() {
        ShadowToast.reset()
        val boundaryPeriods =
            listOf(
                PeriodTime(1, LocalTime.of(23, 0), LocalTime.of(23, 55)),
            )
        val sem =
            Semester(
                id = "sem-late-block",
                name = "午夜边界课表",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 18,
                periods = boundaryPeriods,
                isCurrent = true,
                updatedAt = 10L,
            )
        seedSemesters(sem)

        val nav = Nav(initialTab = Tab.TIMETABLE)
        val actions = testActions(nav)

        rule.setContent {
            CompositionLocalProvider(
                LocalApp provides app,
                LocalNav provides nav,
                LocalActions provides actions,
            ) {
                GokeTheme(Settings()) {
                    PeriodsScreen(onBack = {}, semesterId = sem.id)
                }
            }
        }

        rule.onNodeWithText(ctx.getString(R.string.add_period)).performClick()
        rule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()

        rule.onAllNodesWithText(ctx.getString(R.string.period_n, 2)).assertCountEquals(0)
        assertEquals(ctx.getString(R.string.period_add_midnight_limit), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `PeriodsScreen 退出自动保存拦截含非法时段的节次列表并弹提示`() {
        ShadowToast.reset()
        val invalidSeed =
            listOf(
                PeriodTime(1, LocalTime.of(23, 30), LocalTime.of(0, 15)),
                PeriodTime(2, LocalTime.of(8, 0), LocalTime.of(8, 45)),
            )
        val sem =
            Semester(
                id = "sem-invalid-exit",
                name = "非法节次课表",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 18,
                periods = invalidSeed,
                isCurrent = true,
                updatedAt = 10L,
            )
        seedSemesters(sem)

        val nav = Nav(initialTab = Tab.TIMETABLE)
        val actions = testActions(nav)
        var showPeriods by mutableStateOf(true)

        rule.setContent {
            CompositionLocalProvider(
                LocalApp provides app,
                LocalNav provides nav,
                LocalActions provides actions,
            ) {
                GokeTheme(Settings()) {
                    if (showPeriods) {
                        PeriodsScreen(onBack = { showPeriods = false }, semesterId = sem.id)
                    }
                }
            }
        }

        // 删除最后一节使 next != s.periods，但剩余列表仍含 start >= end 的非法条目
        rule.onNodeWithText(ctx.getString(R.string.remove_last_period)).performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription(ctx.getString(R.string.back)).performClick()
        rule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(ctx.getString(R.string.period_time_invalid), ShadowToast.getTextOfLatestToast())
        assertEquals(
            invalidSeed,
            app.repo.snapshot.value
                .live()
                .semesters
                .first { it.id == sem.id }
                .periods,
        )
    }

    @Test
    fun `TimetableSwitcherSheet 按时间倒序排列并将将来非主课表标记为将来`() {
        val today = LocalDate.now()
        val past =
            Semester(
                id = "sem-sort-past",
                name = "过去学期",
                week1Monday = today.minusMonths(6),
                totalWeeks = 18,
                isCurrent = false,
                isReference = false,
                updatedAt = 10L,
            )
        val primary =
            Semester(
                id = "sem-sort-primary",
                name = "当前主课表",
                week1Monday = today.minusWeeks(2),
                totalWeeks = 18,
                isCurrent = true,
                isReference = false,
                updatedAt = 10L,
            )
        val future =
            Semester(
                id = "sem-sort-future",
                name = "下学期课表",
                week1Monday = today.plusMonths(2),
                totalWeeks = 18,
                isCurrent = false,
                isReference = false,
                updatedAt = 10L,
            )
        val futureRef =
            Semester(
                id = "sem-sort-future-ref",
                name = "下学期参考",
                week1Monday = today.plusMonths(3),
                totalWeeks = 18,
                isCurrent = false,
                isReference = true,
                updatedAt = 10L,
            )
        assertEquals(R.string.timetable_badge_upcoming, nonPrimarySemesterBadgeRes(future, today))
        assertEquals(R.string.timetable_badge_archive, nonPrimarySemesterBadgeRes(past, today))
        assertEquals(R.string.timetable_badge_reference, nonPrimarySemesterBadgeRes(futureRef, today))

        seedSemesters(past, primary, future)

        val nav = Nav(initialTab = Tab.TIMETABLE)
        val actions = testActions(nav)
        val editedTargets = mutableListOf<String>()
        val switcherSnap =
            app.repo.snapshot.value
                .live()

        rule.setContent {
            CompositionLocalProvider(
                LocalApp provides app,
                LocalNav provides nav,
                LocalActions provides actions,
            ) {
                GokeTheme(Settings()) {
                    TimetableSwitcherSheet(
                        visible = true,
                        snap = switcherSnap,
                        primarySemester = primary,
                        viewedSemester = primary,
                        onSelect = {},
                        onCreatedAndSelect = {},
                        onEditSemester = { editedTargets += it.id },
                        onDismiss = {},
                    )
                }
            }
        }

        rule.onNodeWithText(ctx.getString(R.string.timetable_badge_upcoming)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.timetable_badge_archive)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.timetable_badge_primary)).assertIsDisplayed()

        // 验证第一行是时间最晚的将来课表
        val moreButtons = rule.onAllNodesWithContentDescription(ctx.getString(R.string.more_options))
        moreButtons.assertCountEquals(3)
        moreButtons[0].performClick()
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.edit_timetable)).performClick()
        rule.waitForIdle()
        assertEquals(listOf(future.id), editedTargets)
    }

    private fun ComponentActivity.lifecycleScopeOrMain() = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main)
}
