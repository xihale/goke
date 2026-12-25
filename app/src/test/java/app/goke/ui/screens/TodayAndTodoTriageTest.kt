package app.goke.ui.screens

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Nav
import app.goke.ui.Tab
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
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class TodayAndTodoTriageTest {
    @get:Rule val rule = createComposeRule()

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val tmpFile = File("/tmp/$name.png")
        tmpFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Expected non-empty screenshot $name", tmpFile.exists() && tmpFile.length() > 5_000L)
    }

    private fun seedTasks(
        app: GokeApp,
        tasks: List<Task>,
    ) {
        runBlocking {
            val existing = app.repo.snapshot.value.tasks
            val changes =
                buildList<Change> {
                    existing.forEach { add(Change.Remove(it)) }
                    tasks.forEach { add(Change.Add(it)) }
                }
            if (changes.isNotEmpty()) {
                app.repo.commit(
                    ChangeSet("seed-triage-${System.nanoTime()}", "seed", Source.MANUAL, System.currentTimeMillis(), changes),
                    record = false,
                )
            }
        }
    }

    @Test
    fun todoSearchAutoExpandsLaterAndDoneAndRestoresCollapseOnClear() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val today = LocalDate.now()
        seedTasks(
            app,
            listOf(
                Task(id = "t-today", title = "整理课堂笔记", due = today.atStartOfDay(), dueHasTime = false),
                Task(id = "t-later", title = "期末复习计划", due = today.plusDays(14).atStartOfDay(), dueHasTime = false),
                Task(id = "t-done", title = "提交实验报告", due = today.minusDays(1).atStartOfDay(), done = true),
            ),
        )

        val lightSettings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)
        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODO)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    TodoScreen()
                }
            }
        }
        rule.waitForIdle()

        // Initially LATER and DONE are collapsed by default ("LATER,DONE")
        rule.onNodeWithText("整理课堂笔记").assertIsDisplayed()
        rule.onAllNodesWithText("期末复习计划").assertCountEquals(0)
        rule.onAllNodesWithText("提交实验报告").assertCountEquals(0)

        // Open search and query for LATER task -> auto-expands without manual header tap
        rule.onNodeWithContentDescription("搜索").performClick()
        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).performTextInput("复习")
        rule.waitForIdle()
        rule.onNodeWithText("期末复习计划").assertIsDisplayed()
        saveShot("android_todo_search_auto_expand")

        // Clear query and query for DONE task -> auto-expands DONE
        rule.onNodeWithContentDescription("清除").performClick()
        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).performTextInput("实验")
        rule.waitForIdle()
        rule.onNodeWithText("提交实验报告").assertIsDisplayed()

        // Clearing search query restores original collapsed state for LATER and DONE
        rule.onNodeWithContentDescription("清除").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("期末复习计划").assertCountEquals(0)
        rule.onAllNodesWithText("提交实验报告").assertCountEquals(0)
    }

    @Test
    fun todayOverdueTidyOpensMorningSheetInPlaceWithoutSwitchingTab() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val today = LocalDate.now()
        seedTasks(
            app,
            listOf(
                Task(id = "t-od-1", title = "逾期作业甲", due = today.minusDays(2).atStartOfDay(), dueHasTime = false),
                Task(id = "t-od-2", title = "逾期作业乙", due = today.minusDays(1).atStartOfDay(), dueHasTime = false),
            ),
        )

        lateinit var capturedNav: Nav
        val lightSettings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)
        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODAY)
            capturedNav = nav
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    TodayScreen()
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText("去整理").assertIsDisplayed().performClick()
        rule.waitForIdle()

        // Must stay on TODAY tab and present MorningSheet in place
        assertEquals(Tab.TODAY, capturedNav.tab)
        rule.onNodeWithText("全部改到今天").assertIsDisplayed()
        rule.onAllNodesWithText("逾期作业甲").onLast().assertIsDisplayed()
        rule.onAllNodesWithText("逾期作业乙").onLast().assertIsDisplayed()
        saveShot("android_today_morning_sheet")
    }

    @Test
    fun todayInlineRescheduleOpensRescheduleSheetForTaskBlockAndSingleOverdue() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val today = LocalDate.now()
        val blockStart = today.atTime(LocalTime.of(15, 0))
        seedTasks(
            app,
            listOf(
                Task(id = "t-single-od", title = "单条逾期任务", due = today.minusDays(1).atStartOfDay(), dueHasTime = false),
                Task(id = "t-today-task", title = "今日普通待办", due = today.atStartOfDay(), dueHasTime = false),
                Task(
                    id = "t-today-block",
                    title = "今日专注时间块",
                    due = today.atTime(LocalTime.of(16, 0)),
                    dueHasTime = true,
                    blockStart = blockStart,
                    blockMinutes = 60,
                ),
            ),
        )

        lateinit var capturedNav: Nav
        val lightSettings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)
        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODAY)
            capturedNav = nav
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    TodayScreen()
                }
            }
        }
        rule.waitForIdle()

        // All 3 pending rows (single overdue, pending task, pending block) expose a >= 48dp reschedule button
        val rescheduleButtons = rule.onAllNodesWithContentDescription("改期")
        rescheduleButtons.assertCountEquals(3)
        rescheduleButtons.onFirst().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        saveShot("android_today_inline_reschedule_rows")

        // Tap first reschedule button (single overdue) -> opens RescheduleSheet in place without navigating
        rescheduleButtons.onFirst().performClick()
        rule.waitForIdle()
        assertTrue("Expected no route push when opening RescheduleSheet", capturedNav.stack.isEmpty())
        rule.onNodeWithText("明天").assertIsDisplayed()
        rule.onNodeWithText("本周末").assertIsDisplayed()
        saveShot("android_today_reschedule_sheet")

        // Tap "明天" -> moves task to tomorrow atomically
        rule.onNodeWithText("明天").performClick()
        rule.waitForIdle()
        val updated =
            app.repo.snapshot.value.tasks
                .first { it.id == "t-single-od" }
        assertEquals(today.plusDays(1), updated.due?.toLocalDate())
    }

    @Test
    fun todoTagFilterPillHiddenWhenNoTagsAndFiltersAndClearsWhenPresent() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val today = LocalDate.now()
        seedTasks(
            app,
            listOf(
                Task(id = "t-no-tag", title = "无标签待办", due = today.atStartOfDay(), dueHasTime = false),
            ),
        )

        val lightSettings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)
        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODO)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    TodoScreen()
                }
            }
        }
        rule.waitForIdle()

        // Tag pill is hidden when workspace has zero tags
        rule.onAllNodesWithText("全部标签").assertCountEquals(0)

        // Seed tasks with tags -> tag pill appears
        seedTasks(
            app,
            listOf(
                Task(id = "t-math", title = "高数微积分作业", due = today.atStartOfDay(), dueHasTime = false, tags = listOf("高数", "期末")),
                Task(id = "t-lab", title = "物理实验报告", due = today.atStartOfDay(), dueHasTime = false, tags = listOf("实验")),
            ),
        )
        rule.waitForIdle()

        rule.onNodeWithText("全部标签").assertIsDisplayed().performClick()
        rule.waitForIdle()
        saveShot("android_todo_tag_tray_open")

        // Pick "高数" from the tag tray -> only matching task remains visible
        rule.onAllNodesWithText("高数").onFirst().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("高数微积分作业").assertIsDisplayed()
        rule.onAllNodesWithText("物理实验报告").assertCountEquals(0)
        saveShot("android_todo_tag_filtered")

        // Open search bar -> hint mentions @标签, combining with non-matching search shows EmptyState with clear filter
        rule.onNodeWithContentDescription("搜索").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("搜索标题、#清单、@标签").assertIsDisplayed()
        rule.onNode(hasSetTextAction()).performTextInput("不存在的词")
        rule.waitForIdle()
        // First "清除筛选" clears non-search tagFilter while preserving the search query
        rule.onNodeWithText("清除筛选").assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("全部标签").assertIsDisplayed()
        rule.onNodeWithText("不存在的词").assertIsDisplayed()

        // Second "清除筛选" (now search-only) clears the search query and restores both tasks
        rule.onNodeWithText("清除筛选").assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("高数微积分作业").assertIsDisplayed()
        rule.onNodeWithText("物理实验报告").assertIsDisplayed()
        rule.onNodeWithText("全部标签").assertIsDisplayed()
    }
}
