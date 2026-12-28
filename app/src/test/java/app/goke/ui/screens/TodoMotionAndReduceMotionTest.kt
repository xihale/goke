package app.goke.ui.screens

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.change.Edits
import app.goke.core.model.Task
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.LocalTabVisible
import app.goke.ui.Tab
import app.goke.ui.rememberNav
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.LocalReduceMotion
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
class TodoMotionAndReduceMotionTest {
    @get:Rule val rule = createComposeRule()

    private val lightSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
        )

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val file = File("/tmp/$name.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Expected non-empty screenshot $name", file.exists() && file.length() > 5_000L)
    }

    private fun seedTasks(
        app: GokeApp,
        vararg tasks: Task,
    ) {
        runBlocking {
            app.repo.load()
            val nowMs = System.currentTimeMillis()
            val snap =
                app.repo.snapshot.value
                    .live()
            snap.tasks.forEach { t ->
                app.repo.commit(Edits.delete(app.repo.snapshot.value, t, "cleanup task", nowMs))
            }
            if (tasks.isNotEmpty()) {
                app.repo.commit(Edits.saveAll(app.repo.snapshot.value, tasks.toList(), "seed tasks", nowMs))
            }
        }
    }

    private fun setTodoScreen(
        app: GokeApp,
        reduceMotion: Boolean,
    ) {
        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODO)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalTabVisible provides remember { mutableStateOf(true) },
                    LocalReduceMotion provides reduceMotion,
                ) {
                    TodoScreen()
                }
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun motionTransitionsWorkForSubtasksMultiSelectSearchAndSections() {
        verifyTodoMotionFlows(reduceMotion = false, captureShots = true)
    }

    @Test
    fun reduceMotionSnapsAllTodoTransitionsCleanly() {
        verifyTodoMotionFlows(reduceMotion = true, captureShots = false)
    }

    private fun verifyTodoMotionFlows(
        reduceMotion: Boolean,
        captureShots: Boolean,
    ) {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val today = LocalDate.now().atStartOfDay()
        val parent = Task(id = "motion-parent", title = "准备算法实验", due = today, dueHasTime = false, updatedAt = 1L)
        val sub1 = Task(id = "motion-sub-1", title = "实现二分查找", parentId = parent.id, sortOrder = 1, updatedAt = 1L)
        val sub2 = Task(id = "motion-sub-2", title = "补充复杂度分析", parentId = parent.id, sortOrder = 2, updatedAt = 1L)
        val sibling = Task(id = "motion-sibling", title = "提交实验报告", due = today, dueHasTime = false, updatedAt = 2L)
        seedTasks(app, parent, sub1, sub2, sibling)

        setTodoScreen(app, reduceMotion = reduceMotion)

        rule.onNodeWithText("准备算法实验").assertIsDisplayed()
        rule.onNodeWithText("提交实验报告").assertIsDisplayed()
        if (captureShots) saveShot("todo_motion_normal")

        // 1. Expand & collapse subtasks via draw-phase chevron + AnimatedVisibility container
        val toggleSubtasksDesc = app.getString(R.string.todo_toggle_subtasks)
        rule.onNodeWithContentDescription(toggleSubtasksDesc).assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("实现二分查找").assertIsDisplayed()
        rule.onNodeWithText("补充复杂度分析").assertIsDisplayed()
        rule.onNode(hasSetTextAction()).assertIsDisplayed()
        if (captureShots) saveShot("todo_motion_subtasks_expanded")

        rule.onNodeWithContentDescription(toggleSubtasksDesc).performClick()
        rule.waitForIdle()
        rule.onNodeWithText("实现二分查找").assertDoesNotExist()

        // 2. Toggle inline search via MintContentSwap icon
        val searchDesc = app.getString(R.string.todo_search)
        val cancelDesc = app.getString(R.string.cancel)
        rule.onNodeWithContentDescription(searchDesc).assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription(cancelDesc).assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription(searchDesc).assertIsDisplayed()

        // 3. Enter & exit multi-select mode (TodoTopBar MintContentSwap + BulkBar AnimatedVisibility)
        rule.onNodeWithText("准备算法实验").performTouchInput { longClick() }
        rule.waitForIdle()
        rule.onNodeWithText(app.getString(R.string.todo_selected_count, 1)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.todo_select_all)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.add_subtask)).assertIsDisplayed()
        if (captureShots) saveShot("todo_motion_multiselect")

        rule.onNodeWithText(app.getString(R.string.cancel)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(app.getString(R.string.tab_todo)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.add_subtask)).assertDoesNotExist()

        // 4. Collapse & re-expand Today section header
        val todayBucket = app.getString(R.string.bucket_today)
        val expandedDesc = app.getString(R.string.state_expanded)
        val collapsedDesc = app.getString(R.string.state_collapsed)
        rule.onNode(hasText(todayBucket) and hasStateDescription(expandedDesc)).assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("准备算法实验").assertDoesNotExist()

        rule.onNode(hasText(todayBucket) and hasStateDescription(collapsedDesc)).assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("准备算法实验").assertIsDisplayed()
    }
}
