package app.goke.ui.screens

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.model.TaskList
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Tab
import app.goke.ui.rememberNav
import app.goke.ui.theme.GokeTheme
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class TodoSearchQuickAddAndFilterClearTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val tmpFile = File("/tmp/$name.png")
        tmpFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Expected non-empty screenshot $name", tmpFile.exists() && tmpFile.length() > 5_000L)
    }

    private fun seedTodoData(
        app: GokeApp,
        tasks: List<Task>,
        lists: List<TaskList> = emptyList(),
    ) {
        runBlocking {
            val snap = app.repo.snapshot.value
            val changes =
                buildList<Change> {
                    snap.tasks.forEach { add(Change.Remove(it)) }
                    snap.lists.forEach { add(Change.Remove(it)) }
                    lists.forEach { add(Change.Add(it)) }
                    tasks.forEach { add(Change.Add(it)) }
                }
            if (changes.isNotEmpty()) {
                app.repo.commit(
                    ChangeSet("seed-search-${System.nanoTime()}", "seed", Source.MANUAL, System.currentTimeMillis(), changes),
                    record = false,
                )
            }
        }
    }

    private fun setTodoContent(app: GokeApp) {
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
    }

    private fun pressBack() {
        rule.runOnUiThread {
            rule.activity.onBackPressedDispatcher.onBackPressed()
        }
        rule.waitForIdle()
    }

    @Test
    fun emptyStateAddButtonDuringSearchOpensQuickAddAndSingleBackExitsSearch() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val today = LocalDate.now()
        seedTodoData(
            app,
            tasks = listOf(Task(id = "t-1", title = "整理课堂笔记", due = today.atStartOfDay(), dueHasTime = false)),
        )
        setTodoContent(app)

        // Open search and enter a query with zero matches
        rule.onNodeWithContentDescription("搜索").performClick()
        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).performTextInput("不存在的任务")
        rule.waitForIdle()
        rule.onNodeWithText("没有符合条件的待办").assertIsDisplayed()

        // Tap empty-state secondary add button -> QuickAddSheet opens immediately
        rule.onNodeWithText("新建待办").assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("确定").assertIsDisplayed()
        saveShot("android_todo_search_quick_add_empty")

        // First Back press closes QuickAddSheet and returns to active search
        pressBack()
        rule.onAllNodesWithContentDescription("确定").assertCountEquals(0)
        rule.onNodeWithText("不存在的任务").assertIsDisplayed()

        // Next Back press exits search immediately with zero silent no-ops
        pressBack()
        rule.onAllNodesWithText("不存在的任务").assertCountEquals(0)
        rule.onNodeWithText("整理课堂笔记").assertIsDisplayed()
    }

    @Test
    fun sectionHeaderAddButtonDuringSearchOpensQuickAddAndSingleBackExitsSearch() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val today = LocalDate.now()
        seedTodoData(
            app,
            tasks = listOf(Task(id = "t-1", title = "整理课堂笔记", due = today.atStartOfDay(), dueHasTime = false)),
        )
        setTodoContent(app)

        // Open search and match TODAY section
        rule.onNodeWithContentDescription("搜索").performClick()
        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).performTextInput("笔记")
        rule.waitForIdle()
        rule.onNodeWithText("整理课堂笔记").assertIsDisplayed()

        // Tap SectionHeader "+" button -> QuickAddSheet opens immediately
        rule.onAllNodesWithContentDescription("添加到这一组").onFirst().performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("确定").assertIsDisplayed()
        saveShot("android_todo_search_quick_add_section")

        // First Back press closes QuickAddSheet
        pressBack()
        rule.onAllNodesWithContentDescription("确定").assertCountEquals(0)
        rule.onNodeWithText("笔记").assertIsDisplayed()

        // Second Back press exits search immediately
        pressBack()
        rule.onAllNodesWithText("笔记").assertCountEquals(0)
        rule.onNodeWithContentDescription("搜索").assertIsDisplayed()
    }

    @Test
    fun clearFiltersFromNarrowedEmptySearchPreservesQueryAndRevealsMatches() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val today = LocalDate.now()
        val studyList = TaskList(id = "list-study", name = "学习", sort = 0)
        val lifeList = TaskList(id = "list-life", name = "生活", sort = 1)
        seedTodoData(
            app,
            lists = listOf(studyList, lifeList),
            tasks =
                listOf(
                    Task(id = "t-math", title = "高数作业", listId = studyList.id, due = today.atStartOfDay(), dueHasTime = false),
                    Task(id = "t-buy", title = "买牛奶", listId = lifeList.id, due = today.atStartOfDay(), dueHasTime = false),
                ),
        )
        setTodoContent(app)

        // Filter to "生活" list
        rule.onNodeWithText("全部清单").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("生活").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("买牛奶").assertIsDisplayed()
        rule.onAllNodesWithText("高数作业").assertCountEquals(0)

        // Search for "高数" while "生活" list filter is active -> empty results
        rule.onNodeWithContentDescription("搜索").performClick()
        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).performTextInput("高数")
        rule.waitForIdle()
        rule.onNodeWithText("没有符合条件的待办").assertIsDisplayed()
        saveShot("android_todo_search_narrowed_empty")

        // Tap "清除筛选" -> clears list filter, keeps search query "高数", reveals "高数作业"
        rule.onNodeWithText("清除筛选").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("全部清单").assertIsDisplayed()
        rule.onNodeWithText("高数").assertIsDisplayed()
        rule.onNodeWithText("高数作业").assertIsDisplayed()
        rule.onAllNodesWithText("买牛奶").assertCountEquals(0)
        saveShot("android_todo_search_after_clear_filters")
    }

    @Test
    fun clearFiltersFromSearchOnlyEmptyStateClearsQueryAndExitsSearch() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val today = LocalDate.now()
        seedTodoData(
            app,
            tasks = listOf(Task(id = "t-1", title = "整理课堂笔记", due = today.atStartOfDay(), dueHasTime = false)),
        )
        setTodoContent(app)

        // Search with no list/priority filter active -> empty results
        rule.onNodeWithContentDescription("搜索").performClick()
        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).performTextInput("不存在")
        rule.waitForIdle()
        rule.onNodeWithText("没有符合条件的待办").assertIsDisplayed()

        // Tap "清除筛选" -> clears query and exits search as before
        rule.onNodeWithText("清除筛选").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("不存在").assertCountEquals(0)
        rule.onNodeWithContentDescription("搜索").assertIsDisplayed()
        rule.onNodeWithText("整理课堂笔记").assertIsDisplayed()
    }
}
