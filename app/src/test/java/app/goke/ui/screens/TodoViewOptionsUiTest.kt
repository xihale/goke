package app.goke.ui.screens

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Course
import app.goke.core.model.Semester
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.model.TaskList
import app.goke.core.todo.TodoGroupBy
import app.goke.core.todo.TodoSortBy
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.SettingsStore
import app.goke.data.ThemeSource
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Tab
import app.goke.ui.rememberNav
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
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
class TodoViewOptionsUiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun resetSettings() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        app.settings.update {
            it.copy(
                todoGroupBy = TodoGroupBy.DATE,
                todoSortBy = TodoSortBy.DUE_DATE,
            )
        }
    }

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
        semesters: List<Semester> = emptyList(),
        courses: List<Course> = emptyList(),
    ) {
        runBlocking {
            val snap = app.repo.snapshot.value
            val changes =
                buildList<Change> {
                    snap.tasks.forEach { add(Change.Remove(it)) }
                    snap.lists.forEach { add(Change.Remove(it)) }
                    snap.courses.forEach { add(Change.Remove(it)) }
                    snap.semesters.forEach { add(Change.Remove(it)) }
                    semesters.forEach { add(Change.Add(it)) }
                    courses.forEach { add(Change.Add(it)) }
                    lists.forEach { add(Change.Add(it)) }
                    tasks.forEach { add(Change.Add(it)) }
                }
            if (changes.isNotEmpty()) {
                app.repo.commit(
                    ChangeSet("seed-view-options-${System.nanoTime()}", "seed", Source.MANUAL, System.currentTimeMillis(), changes),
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
    fun settingsStorePersistsAndRecoversTodoViewOptionsAcrossReload() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val sp = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        sp.edit(commit = true) { clear() }

        val initial = SettingsStore(ctx)
        assertEquals(TodoGroupBy.DATE, initial.value.todoGroupBy)
        assertEquals(TodoSortBy.DUE_DATE, initial.value.todoSortBy)

        initial.update {
            it.copy(
                todoGroupBy = TodoGroupBy.COURSE,
                todoSortBy = TodoSortBy.PRIORITY,
            )
        }
        val reloaded = SettingsStore(ctx).value
        assertEquals(TodoGroupBy.COURSE, reloaded.todoGroupBy)
        assertEquals(TodoSortBy.PRIORITY, reloaded.todoSortBy)

        // Corrupted enum values fall back safely to defaults
        sp.edit(commit = true) {
            putString("todoGroupBy", "UNKNOWN_GROUP")
            putString("todoSortBy", "UNKNOWN_SORT")
        }
        val recovered = SettingsStore(ctx).value
        assertEquals(TodoGroupBy.DATE, recovered.todoGroupBy)
        assertEquals(TodoSortBy.DUE_DATE, recovered.todoSortBy)
    }

    @Test
    fun switchGroupByCourseAndSortByPriorityThenFlatQueueAndResetToDefault() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val today = LocalDate.now()
        val sem = Semester(id = "sem-1", name = "2026秋", week1Monday = today.minusDays(14), totalWeeks = 18)
        val mathSlot1 = Course(id = "c-math-1", semesterId = sem.id, name = "高等数学", dayOfWeek = 1, startPeriod = 1, endPeriod = 2, weeks = setOf(1, 2, 3))
        val mathSlot2 = Course(id = "c-math-2", semesterId = sem.id, name = " 高等数学 ", dayOfWeek = 3, startPeriod = 3, endPeriod = 4, weeks = setOf(1, 2, 3))
        val studyList = TaskList(id = "l-study", name = "学习", sort = 0)
        val lifeList = TaskList(id = "l-life", name = "生活", sort = 1)

        seedTodoData(
            app = app,
            semesters = listOf(sem),
            courses = listOf(mathSlot1, mathSlot2),
            lists = listOf(studyList, lifeList),
            tasks =
                listOf(
                    Task(
                        id = "t-late-1",
                        title = "补交习题册",
                        courseId = mathSlot1.id,
                        listId = studyList.id,
                        priority = 1,
                        due = today.minusDays(2).atTime(23, 59),
                        sortOrder = 1,
                    ),
                    Task(
                        id = "t-late-2",
                        title = "复习期中重点",
                        courseId = mathSlot2.id,
                        listId = studyList.id,
                        priority = 3,
                        due = today.minusDays(1).atTime(23, 59),
                        sortOrder = 2,
                    ),
                    Task(
                        id = "t-life",
                        title = "买笔记本",
                        listId = lifeList.id,
                        priority = 2,
                        due = today.atTime(23, 59),
                        sortOrder = 3,
                    ),
                    Task(
                        id = "t-done",
                        title = "已提交实验报告",
                        listId = studyList.id,
                        done = true,
                        doneAt = 1000L,
                        sortOrder = 4,
                    ),
                ),
        )
        setTodoContent(app)

        // Default view shows date buckets + overdue tidy action + default "视图" pill
        rule.onNodeWithText("已逾期").assertIsDisplayed()
        rule.onNodeWithText("整理一下").assertIsDisplayed()
        rule.onNodeWithText("视图").assertIsDisplayed().performClick()
        rule.waitForIdle()

        rule.onNodeWithText("视图选项").assertIsDisplayed()
        saveShot("todo_view_options_sheet")

        // Switch to Group by Course + Sort by Priority
        rule.onNodeWithText("按课程").performClick()
        rule.onNodeWithText("优先级").performClick()
        rule.waitForIdle()
        pressBack()

        // Active indicator pill reflects custom group + sort
        rule.onNodeWithText("按课程 · 优先级").assertIsDisplayed()
        // Merged course header and No Course header are displayed; date-only actions are hidden
        rule.onNodeWithText("高等数学").assertIsDisplayed()
        rule.onNodeWithText("无关联课程").assertIsDisplayed()
        rule.onAllNodesWithText("已逾期").assertCountEquals(0)
        rule.onAllNodesWithText("整理一下").assertCountEquals(0)
        rule.onAllNodesWithContentDescription("添加到这一组").assertCountEquals(0)
        saveShot("todo_group_course_sort_priority")

        // Non-date section header collapses and expands cleanly
        rule.onNodeWithText("高等数学").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("复习期中重点").assertCountEquals(0)
        rule.onNodeWithText("高等数学").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("复习期中重点").assertIsDisplayed()

        // Filters still apply cleanly on top of custom view options
        rule.onNodeWithText("全部清单").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("生活").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("买笔记本").assertIsDisplayed()
        rule.onAllNodesWithText("复习期中重点").assertCountEquals(0)
        // Clear list filter
        rule.onNodeWithText("生活").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("全部清单").performClick()
        rule.waitForIdle()

        // Switch to Group by None (flat priority queue)
        rule.onNodeWithText("按课程 · 优先级").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("不分组").performClick()
        rule.waitForIdle()
        pressBack()

        rule.onNodeWithText("不分组 · 优先级").assertIsDisplayed()
        rule.onNodeWithText("复习期中重点").assertIsDisplayed()
        rule.onNodeWithText("买笔记本").assertIsDisplayed()
        rule.onNodeWithText("已完成").assertIsDisplayed()
        rule.onAllNodesWithText("高等数学").assertCountEquals(0)
        saveShot("todo_group_none_flat")

        // Reset to Default restores original date timeline
        rule.onNodeWithText("不分组 · 优先级").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("恢复默认").assertIsDisplayed().performClick()
        rule.waitForIdle()
        pressBack()

        rule.onNodeWithText("视图").assertIsDisplayed()
        rule.onNodeWithText("已逾期").assertIsDisplayed()
        rule.onNodeWithText("整理一下").assertIsDisplayed()
        assertEquals(TodoGroupBy.DATE, app.settings.value.todoGroupBy)
        assertEquals(TodoSortBy.DUE_DATE, app.settings.value.todoSortBy)
    }

    @Test
    fun viewOptionsSheetExposesRadioSemanticsResetAnd48dpTouchTargets() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        setTodoContent(app)

        rule.onNodeWithText("视图").assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("视图选项").assertIsDisplayed()

        val radioRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
        val groupLabels = listOf("按日期", "按优先级", "按清单", "按课程", "不分组")
        val sortLabels = listOf("截止时间", "优先级", "标题", "创建顺序")

        groupLabels.forEach { label ->
            val node = rule.onNodeWithText(label).performScrollTo()
            node.assert(radioRole)
            node.assertHeightIsAtLeast(48.dp)
            if (label == "按日期") {
                node.assertIsSelected()
            } else {
                node.assertIsNotSelected()
            }
        }

        sortLabels.forEach { label ->
            val node = rule.onNodeWithText(label).performScrollTo()
            node.assert(radioRole)
            node.assertHeightIsAtLeast(48.dp)
            if (label == "截止时间") {
                node.assertIsSelected()
            } else {
                node.assertIsNotSelected()
            }
        }

        rule.onNodeWithText("按清单").performScrollTo().performClick()
        rule.onNodeWithText("标题").performScrollTo().performClick()
        rule.waitForIdle()

        rule.onNodeWithText("按清单").performScrollTo().assertIsSelected()
        rule.onNodeWithText("按日期").performScrollTo().assertIsNotSelected()
        rule.onNodeWithText("标题").performScrollTo().assertIsSelected()
        rule.onNodeWithText("截止时间").performScrollTo().assertIsNotSelected()

        rule
            .onNodeWithText("恢复默认")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        rule.waitForIdle()

        rule.onNodeWithText("按日期").performScrollTo().assertIsSelected()
        rule.onNodeWithText("截止时间").performScrollTo().assertIsSelected()
        assertEquals(TodoGroupBy.DATE, app.settings.value.todoGroupBy)
        assertEquals(TodoSortBy.DUE_DATE, app.settings.value.todoSortBy)
    }
}
