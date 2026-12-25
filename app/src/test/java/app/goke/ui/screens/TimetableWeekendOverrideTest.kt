package app.goke.ui.screens

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Semester
import app.goke.core.model.Source
import app.goke.data.Settings
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Nav
import app.goke.ui.Tab
import app.goke.ui.theme.GokeTheme
import app.goke.ui.weekdayShort
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** 校验课表周末覆盖在网格、编辑页与快捷设置中的完整闭环。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xxhdpi", application = SmokeTestApp::class)
class TimetableWeekendOverrideTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    private fun seedSemesters(vararg semesters: Semester) =
        runBlocking {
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
            app.repo.commit(
                ChangeSet(
                    id = "seed-${System.nanoTime()}",
                    description = "seed",
                    source = Source.MANUAL,
                    createdAt = 100L,
                    changes = semesters.map { Change.Add(it) },
                ),
            )
        }

    @Test
    fun `EditTimetableScreen 修改标识色与周末覆盖在退出时自动保存`() {
        val primary =
            Semester(
                id = "sem-edit-override",
                name = "2026 春季",
                week1Monday = LocalDate.of(2026, 3, 2),
                totalWeeks = 18,
                isCurrent = true,
                accentColorIndex = null,
                showWeekendOverride = null,
                updatedAt = 10L,
            )
        seedSemesters(primary)

        val nav = Nav(initialTab = Tab.TIMETABLE)
        var showEdit by mutableStateOf(true)

        rule.setContent {
            val scope = rememberCoroutineScope()
            val actions = remember(nav) { Actions(app, scope, nav) }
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

        rule.onNodeWithTag("accent_color_3").performScrollTo().performClick()
        rule.onNodeWithText(ctx.getString(R.string.timetable_weekend_hide)).performScrollTo().performClick()
        rule.waitForIdle()

        rule.onNodeWithContentDescription(ctx.getString(R.string.back)).performClick()
        rule.waitForIdle()

        rule.waitUntil(5_000) {
            val saved =
                app.repo.snapshot.value
                    .live()
                    .semesters
                    .firstOrNull { it.id == primary.id }
            saved?.accentColorIndex == 3 && saved.showWeekendOverride == false
        }

        val saved =
            app.repo.snapshot.value
                .live()
                .semesters
                .first { it.id == primary.id }
        assertEquals(3, saved.accentColorIndex)
        assertEquals(false, saved.showWeekendOverride)
    }

    @Test
    fun `EditTimetableScreen 复制到下学期前先刷新标识色与周末覆盖`() {
        val primary =
            Semester(
                id = "sem-copy-override",
                name = "2026 春季",
                week1Monday = LocalDate.of(2026, 3, 2),
                totalWeeks = 18,
                isCurrent = true,
                accentColorIndex = null,
                showWeekendOverride = null,
                updatedAt = 10L,
            )
        seedSemesters(primary)

        val nav = Nav(initialTab = Tab.TIMETABLE)

        rule.setContent {
            val scope = rememberCoroutineScope()
            val actions = remember(nav) { Actions(app, scope, nav) }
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

        rule.onNodeWithTag("accent_color_5").performScrollTo().performClick()
        rule.onNodeWithText(ctx.getString(R.string.timetable_weekend_show)).performScrollTo().performClick()
        rule.onNodeWithText(ctx.getString(R.string.copy_next_semester)).performScrollTo().performClick()
        rule.waitForIdle()

        rule.onAllNodes(hasSetTextAction()).onLast().performTextInput("2026 秋季")
        rule.onNodeWithText(ctx.getString(R.string.ok)).performClick()
        rule.waitForIdle()

        rule.waitUntil(5_000) {
            val live =
                app.repo.snapshot.value
                    .live()
            live.semesters.any { it.name == "2026 秋季" } &&
                live.semesters.firstOrNull { it.id == primary.id }?.accentColorIndex == 5
        }

        val saved =
            app.repo.snapshot.value
                .live()
                .semesters
                .first { it.id == primary.id }
        assertEquals(5, saved.accentColorIndex)
        assertEquals(true, saved.showWeekendOverride)
    }

    @Test
    fun `TimetableQuickSettingsSheet 无覆盖时显示全局状态且不展示覆盖提示`() {
        val toggled = mutableListOf<Boolean>()
        rule.setContent {
            GokeTheme(Settings(showWeekend = true)) {
                TimetableQuickSettingsSheet(
                    visible = true,
                    settings = Settings(showWeekend = true),
                    weekendOverride = null,
                    onToggleWeekend = { toggled += it },
                    onResetWeekendOverride = {},
                    onToggleTeacher = {},
                    onToggleWeekStartsMonday = {},
                    onOpenStyle = {},
                    onOpenPeriods = {},
                    onOpenEditTimetable = {},
                    onDismiss = {},
                )
            }
        }

        rule.onNodeWithText(ctx.getString(R.string.timetable_show_weekend)).assertIsDisplayed()
        rule.onAllNodesWithText(ctx.getString(R.string.timetable_weekend_override_active_hint)).assertCountEquals(0)
        rule.onAllNodesWithText(ctx.getString(R.string.timetable_weekend_reset_to_global)).assertCountEquals(0)

        val switches = rule.onAllNodes(isToggleable())
        switches[0].assertIsOn()
        switches[0].performClick()
        rule.waitForIdle()
        assertEquals(listOf(false), toggled)
    }

    @Test
    fun `TimetableQuickSettingsSheet 有覆盖时显示有效状态并支持切换与恢复全局`() {
        val toggled = mutableListOf<Boolean>()
        var resetCalled = false

        rule.setContent {
            GokeTheme(Settings(showWeekend = true)) {
                TimetableQuickSettingsSheet(
                    visible = true,
                    settings = Settings(showWeekend = true),
                    weekendOverride = false,
                    onToggleWeekend = { toggled += it },
                    onResetWeekendOverride = { resetCalled = true },
                    onToggleTeacher = {},
                    onToggleWeekStartsMonday = {},
                    onOpenStyle = {},
                    onOpenPeriods = {},
                    onOpenEditTimetable = {},
                    onDismiss = {},
                )
            }
        }

        rule.onNodeWithText(ctx.getString(R.string.timetable_weekend_override_active_hint)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.timetable_weekend_reset_to_global)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.timetable_weekend_global_on)).assertIsDisplayed()

        // 全局为 true，但单课表覆盖为 false，开关应反映有效值 false
        val switches = rule.onAllNodes(isToggleable())
        switches[0].assertIsOff()
        switches[0].performClick()
        rule.waitForIdle()
        assertEquals(listOf(true), toggled)

        rule.onNodeWithText(ctx.getString(R.string.timetable_weekend_reset_to_global)).performClick()
        rule.waitForIdle()
        assertTrue(resetCalled)
    }

    @Test
    fun `TimetableScreen 网格遵循 showWeekendOverride 且快捷设置即时生效与恢复全局`() {
        val primary =
            Semester(
                id = "sem-grid-override",
                name = "覆盖测试学期",
                week1Monday = LocalDate.now().with(java.time.DayOfWeek.MONDAY),
                totalWeeks = 18,
                isCurrent = true,
                showWeekendOverride = false,
                updatedAt = 10L,
            )
        seedSemesters(primary)
        app.settings.update { it.copy(showWeekend = true) }

        val nav = Nav(initialTab = Tab.TIMETABLE)

        rule.setContent {
            val scope = rememberCoroutineScope()
            val actions = remember(nav) { Actions(app, scope, nav) }
            CompositionLocalProvider(
                LocalApp provides app,
                LocalNav provides nav,
                LocalActions provides actions,
            ) {
                GokeTheme(Settings(showWeekend = true)) {
                    TimetableScreen()
                }
            }
        }

        val satLabel = ctx.weekdayShort(6)
        val sunLabel = ctx.weekdayShort(7)

        // 全局 showWeekend = true，但学期 showWeekendOverride = false，网格应隐藏周六/周日
        rule.onAllNodesWithText(satLabel).assertCountEquals(0)
        rule.onAllNodesWithText(sunLabel).assertCountEquals(0)

        // 打开快捷设置：显示覆盖提示，点击开关将覆盖改为 true -> 网格立即出现周六/周日，全局仍为 true
        rule.onNodeWithContentDescription(ctx.getString(R.string.timetable_quick_settings)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.timetable_weekend_override_active_hint)).assertIsDisplayed()
        rule.onAllNodes(isToggleable())[0].performClick()
        rule.waitForIdle()

        rule.waitUntil(5_000) {
            app.repo.snapshot.value
                .live()
                .semesters
                .firstOrNull { it.id == primary.id }
                ?.showWeekendOverride == true
        }
        assertTrue(rule.onAllNodesWithText(satLabel).fetchSemanticsNodes().isNotEmpty())
        assertTrue(app.settings.flow.value.showWeekend)

        // 点击「恢复跟随全局」-> showWeekendOverride 恢复为 null，网格跟随全局 showWeekend
        rule.onNodeWithText(ctx.getString(R.string.timetable_weekend_reset_to_global)).performClick()
        rule.waitForIdle()

        rule.waitUntil(5_000) {
            app.repo.snapshot.value
                .live()
                .semesters
                .firstOrNull { it.id == primary.id }
                ?.showWeekendOverride == null
        }
        assertNull(
            app.repo.snapshot.value
                .live()
                .semesters
                .first { it.id == primary.id }
                .showWeekendOverride,
        )
    }
}
