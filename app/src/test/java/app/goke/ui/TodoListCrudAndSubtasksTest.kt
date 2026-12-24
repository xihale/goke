package app.goke.ui

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.SmokeTestApp
import app.goke.core.change.Edits
import app.goke.core.model.Task
import app.goke.core.todo.TaskLogic
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.screens.QuickAddSheet
import app.goke.ui.screens.TodoEditScreen
import app.goke.ui.screens.TodoScreen
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class TodoListCrudAndSubtasksTest {
    @get:Rule val rule = createComposeRule()

    private val lightSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
        )

    private fun saveShot(path: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val file = File(path)
        file.parentFile?.mkdirs()
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun clearListsAndSeedTasks(
        app: GokeApp,
        vararg tasks: Task,
    ) {
        runBlocking {
            app.repo.load()
            val nowMs = System.currentTimeMillis()
            val snap =
                app.repo.snapshot.value
                    .live()
            snap.lists.forEach { l ->
                app.repo.commit(Edits.delete(app.repo.snapshot.value, l, "cleanup list", nowMs))
            }
            snap.tasks.forEach { t ->
                app.repo.commit(Edits.delete(app.repo.snapshot.value, t, "cleanup task", nowMs))
            }
            if (tasks.isNotEmpty()) {
                app.repo.commit(Edits.saveAll(app.repo.snapshot.value, tasks.toList(), "seed tasks", nowMs))
            }
        }
    }

    @Test
    fun todoScreenZeroListsSupportsCreateFilterRenameDeleteAndUndo() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val seedTask = Task(id = "task-list-1", title = "完成高数习题", updatedAt = 1L)
        clearListsAndSeedTasks(app, seedTask)

        rule.setContent {
            val nav = rememberNav()
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalTabVisible provides remember { mutableStateOf(true) },
                ) {
                    TodoScreen()
                }
            }
        }
        rule.waitForIdle()

        // Filter pill is visible even with zero custom lists
        rule.onNodeWithText("全部清单").assertIsDisplayed()
        rule.onNodeWithText("全部清单").performClick()
        rule.waitForIdle()

        // Create list: blank/whitespace rejected, leading/trailing spaces trimmed
        rule.onNodeWithText("+ 新清单").assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("创建").assertIsNotEnabled()
        val dialogInput = rule.onNode(hasSetTextAction())
        dialogInput.performTextInput("   ")
        rule.waitForIdle()
        rule.onNodeWithText("创建").assertIsNotEnabled()
        dialogInput.performTextReplacement("  作业  ")
        rule.waitForIdle()
        rule.onNodeWithText("创建").assertIsEnabled().performClick()
        rule.waitForIdle()

        rule.waitUntil(5_000) {
            app.repo.snapshot.value
                .live()
                .lists
                .any { it.name == "作业" }
        }
        val createdList =
            app.repo.snapshot.value
                .live()
                .lists
                .first { it.name == "作业" }

        // Assign task to created list so we can verify filter + delete moves back to Inbox
        runBlocking {
            app.repo.commit(
                Edits.save(
                    app.repo.snapshot.value,
                    seedTask.copy(listId = createdList.id, updatedAt = System.currentTimeMillis()),
                    "assign list",
                    System.currentTimeMillis(),
                ),
            )
        }
        rule.waitForIdle()

        // Select the created list in the tray
        rule.onAllNodesWithText("作业")[0].assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("完成高数习题").assertIsDisplayed()

        // Reopen tray to verify inline Rename and Delete actions for the active list
        rule.onAllNodesWithText("作业")[0].performClick()
        rule.waitForIdle()
        rule.onNodeWithText("重命名").assertIsDisplayed()
        rule.onNodeWithText("删除").assertIsDisplayed()
        saveShot("/tmp/android_todo_list_tray.png")

        // Rename active list
        rule.onNodeWithText("重命名").performClick()
        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).performTextReplacement("  高数作业  ")
        rule.waitForIdle()
        rule.onNodeWithText("保存").assertIsEnabled().performClick()
        rule.waitForIdle()
        rule.waitUntil(5_000) {
            app.repo.snapshot.value
                .live()
                .lists
                .any { it.id == createdList.id && it.name == "高数作业" }
        }

        // Delete active list with confirmation -> resets filter to All lists and moves tasks to Inbox
        rule.onNodeWithText("删除").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("删除清单「高数作业」？").assertIsDisplayed()
        rule.onNodeWithText("该清单中的待办将移回收集箱，不会丢失。").assertIsDisplayed()
        rule.onNodeWithText("删除清单").performClick()
        rule.waitForIdle()

        rule.waitUntil(5_000) {
            app.repo.snapshot.value
                .live()
                .lists
                .none { it.id == createdList.id }
        }
        val movedTask =
            app.repo.snapshot.value
                .live()
                .tasks
                .first { it.id == seedTask.id }
        assertNull("Expected deleted list task to move back to Inbox", movedTask.listId)
        rule.onAllNodesWithText("全部清单")[0].assertIsDisplayed()

        // Single-step undo restores list and task assignment
        val undone =
            runBlocking {
                app.repo.ensureHistoryLoaded()
                app.repo.undo(
                    app.repo.history.value
                        .first()
                        .id,
                )
            }
        assertTrue("Expected single-step undo of list deletion to succeed", undone)
        val restoredList =
            app.repo.snapshot.value
                .live()
                .lists
                .firstOrNull { it.id == createdList.id }
        assertNotNull("Expected list to be restored on undo", restoredList)
        assertEquals("高数作业", restoredList?.name)
        val restoredTask =
            app.repo.snapshot.value
                .live()
                .tasks
                .first { it.id == seedTask.id }
        assertEquals(createdList.id, restoredTask.listId)
    }

    @Test
    fun todoEditScreenAutoOpensExistingSubtasksShowsBadgeAndCreatesNewList() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val parent = Task(id = "parent-edit-1", title = "准备期中复习", updatedAt = 1L)
        val sub1 = Task(id = "sub-edit-1", title = "复习第一章", parentId = parent.id, sortOrder = 1, updatedAt = 1L)
        val sub2 = Task(id = "sub-edit-2", title = "做课后习题", parentId = parent.id, sortOrder = 2, updatedAt = 1L)
        clearListsAndSeedTasks(app, parent, sub1, sub2)

        rule.setContent {
            val nav = rememberNav()
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                ) {
                    TodoEditScreen(
                        id = parent.id,
                        onBack = {},
                    )
                }
            }
        }
        rule.waitForIdle()

        // Subtasks auto-open immediately without extra taps, and count badge "2" is shown
        rule.onNode(hasText("复习第一章") and hasSetTextAction()).assertIsDisplayed()
        rule.onNode(hasText("做课后习题") and hasSetTextAction()).assertIsDisplayed()
        rule.onNodeWithText("2").assertIsDisplayed()
        saveShot("/tmp/android_todo_edit_subtasks_open.png")

        // Open BarPanel.LIST and create a new list directly
        rule.onNodeWithText("收集箱").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("+ 新清单").assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNode(hasSetTextAction() and hasText("清单名称")).performTextInput("实验")
        rule.waitForIdle()
        rule.onNodeWithText("创建").assertIsEnabled().performClick()
        rule.waitForIdle()

        rule.waitUntil(5_000) {
            app.repo.snapshot.value
                .live()
                .lists
                .any { it.name == "实验" }
        }
        // New list is immediately selected on the task editor bottom bar
        rule.onNodeWithText("实验").assertIsDisplayed()
    }

    @Test
    fun quickAddNewListDialogCreatesAndSelectsList() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        clearListsAndSeedTasks(app)

        rule.setContent {
            val nav = rememberNav()
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            val nowState = remember { mutableStateOf(LocalDateTime.of(2026, 4, 20, 10, 0)) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalTabVisible provides remember { mutableStateOf(true) },
                ) {
                    val snap = liveSnapshot()
                    QuickAddSheet(
                        snap = snap,
                        nowState = nowState,
                        listFilter = null,
                        defaultBucket = null,
                        focusSignal = 0,
                        visible = true,
                        onDismiss = {},
                    )
                }
            }
        }
        rule.waitForIdle()

        // Open QuickPanel.LIST and tap "+ 新清单"
        rule.onNodeWithText("收集箱").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("+ 新清单").assertIsDisplayed().performClick()
        rule.waitForIdle()

        // Create list in dialog
        rule.onNodeWithText("新建清单").assertIsDisplayed()
        val dialogFields = rule.onAllNodes(hasSetTextAction())
        dialogFields[dialogFields.fetchSemanticsNodes().lastIndex].performTextInput("读书")
        rule.waitForIdle()
        rule.onNodeWithText("创建").assertIsEnabled().performClick()
        rule.waitForIdle()

        rule.waitUntil(5_000) {
            app.repo.snapshot.value
                .live()
                .lists
                .any { it.name == "读书" }
        }
        val createdList =
            app.repo.snapshot.value
                .live()
                .lists
                .first { it.name == "读书" }

        // Enter task title and submit -> task is assigned to the newly created list
        rule.onAllNodes(hasSetTextAction())[0].performTextInput("读完第三章")
        rule.waitForIdle()
        rule.onNodeWithContentDescription("确定").performClick()
        rule.waitForIdle()

        rule.waitUntil(5_000) {
            app.repo.snapshot.value
                .live()
                .tasks
                .any { it.title == "读完第三章" }
        }
        val createdTask =
            app.repo.snapshot.value
                .live()
                .tasks
                .first { it.title == "读完第三章" }
        assertEquals(createdList.id, createdTask.listId)
    }

    @Test
    fun todoScreenZeroSubtaskQuickActionExpandsFocusesAndPersistsSubtask() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val parent = Task(id = "parent-inline-1", title = "准备组会", updatedAt = 1L)
        clearListsAndSeedTasks(app, parent)

        rule.setContent {
            val nav = rememberNav()
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalTabVisible provides remember { mutableStateOf(true) },
                ) {
                    TodoScreen()
                }
            }
        }
        rule.waitForIdle()

        // Zero-subtask row has no permanent expand chevron
        rule.onNodeWithText("准备组会").assertIsDisplayed()
        rule.onNode(hasContentDescription("展开或收起子任务")).assertDoesNotExist()

        // Long-press active row -> BulkBar exposes "添加子任务" quick action
        rule.onNodeWithText("准备组会").performTouchInput { longClick() }
        rule.waitForIdle()
        rule.onNodeWithText("添加子任务").assertIsDisplayed().performClick()
        rule.waitForIdle()

        // Row expands and focuses the inline subtask input
        val inlineInput = rule.onNode(hasSetTextAction())
        inlineInput.assertIsDisplayed()
        inlineInput.assertIsFocused()
        saveShot("/tmp/android_todo_inline_first_subtask.png")

        // Submit first subtask inline -> persisted under parent
        inlineInput.performTextInput("整理实验数据")
        inlineInput.performImeAction()
        rule.waitForIdle()

        rule.waitUntil(5_000) {
            TaskLogic
                .subtasks(
                    app.repo.snapshot.value
                        .live()
                        .tasks,
                    parent.id,
                ).any { it.title == "整理实验数据" }
        }
        val subs =
            TaskLogic.subtasks(
                app.repo.snapshot.value
                    .live()
                    .tasks,
                parent.id,
            )
        assertEquals(listOf("整理实验数据"), subs.map { it.title })
        assertEquals(parent.id, subs.first().parentId)
    }
}
