package app.goke.ui

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.SmokeTestApp
import app.goke.core.todo.TaskLogic
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.screens.TodoEditScreen
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class TodoEditDraftSubtasksTest {
    @get:Rule val rule = createComposeRule()

    private val checklistButtonMatcher = hasContentDescription("添加子任务") and !hasSetTextAction()
    private val subtaskInputMatcher = hasContentDescription("添加子任务") and hasSetTextAction()

    private fun saveShot(path: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val file = File(path)
        file.parentFile?.mkdirs()
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun mountNewTodoEdit(
        app: GokeApp,
        onBack: () -> Unit = {},
    ) {
        runBlocking { app.repo.load() }
        val settings =
            Settings(
                themeSource = ThemeSource.CUSTOM,
                seedColor = 0xFF2B6CB0.toInt(),
                darkMode = DarkMode.LIGHT,
            )
        rule.setContent {
            val nav = rememberNav()
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = settings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                ) {
                    TodoEditScreen(
                        id = null,
                        onBack = onBack,
                    )
                }
            }
        }
    }

    @Test
    fun newTaskShowsChecklistAppendsDraftSubtasksKeepingFocusAndHidesInShiftMode() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        mountNewTodoEdit(app)

        rule.waitForIdle()
        rule.onNode(checklistButtonMatcher).assertIsDisplayed()
        rule.onNode(checklistButtonMatcher).performClick()
        rule.waitForIdle()

        rule.onNode(subtaskInputMatcher).assertIsDisplayed()
        rule.onNode(subtaskInputMatcher).performClick()
        rule.onNode(subtaskInputMatcher).performTextInput("第一步")
        rule.onNode(subtaskInputMatcher).performImeAction()
        rule.waitForIdle()

        rule.onNode(hasText("第一步") and hasSetTextAction()).assertIsDisplayed()
        rule.onNode(subtaskInputMatcher).assertIsFocused()

        rule.onNode(subtaskInputMatcher).performTextInput("第二步")
        rule.onNode(subtaskInputMatcher).performImeAction()
        rule.waitForIdle()

        rule.onNode(hasText("第二步") and hasSetTextAction()).assertIsDisplayed()
        rule.onNode(subtaskInputMatcher).assertIsFocused()

        saveShot("/tmp/android_draft_subtasks.png")

        // Switching to shift mode must hide the checklist toggle and panel
        if (app.repo.snapshot.value.currentSemester != null) {
            rule.onNodeWithContentDescription("转为勤工俭学排班").performClick()
            rule.waitForIdle()
            rule.onNode(checklistButtonMatcher).assertDoesNotExist()
        }
    }

    @Test
    fun newTaskSavesDraftAndPendingSubtasksAtomicallyAndUndoRevertsAll() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        var backedOut = false
        mountNewTodoEdit(app, onBack = { backedOut = true })

        rule.waitForIdle()
        rule.onNodeWithContentDescription("准备做什么？").performTextInput("筹备项目汇报")
        rule.onNode(checklistButtonMatcher).performClick()
        rule.waitForIdle()

        // Add first draft subtask via IME Done
        rule.onNode(subtaskInputMatcher).performClick()
        rule.onNode(subtaskInputMatcher).performTextInput("整理数据")
        rule.onNode(subtaskInputMatcher).performImeAction()
        rule.waitForIdle()

        // Add second draft subtask via Add button
        rule.onNode(subtaskInputMatcher).performTextInput("制作 PPT")
        rule.waitForIdle()
        rule.onNodeWithText("添加").performClick()
        rule.waitForIdle()

        // Inline edit second draft subtask title
        val secondRow = rule.onNode(hasText("制作 PPT") and hasSetTextAction())
        secondRow.performClick()
        secondRow.performTextReplacement("制作演示文稿")
        rule.onNode(hasText("制作演示文稿") and hasSetTextAction()).performImeAction()
        rule.waitForIdle()

        // Leave a third subtask pending in newSub input
        rule.onNode(subtaskInputMatcher).performClick()
        rule.onNode(subtaskInputMatcher).performTextInput("彩排演讲")
        rule.waitForIdle()

        // Save atomically
        rule.onNodeWithText("确定").performClick()
        rule.waitForIdle()
        assertTrue("Expected onBack after commit", backedOut)

        rule.waitUntil(5_000) {
            app.repo.snapshot.value.tasks
                .any { it.deletedAt == null && it.parentId == null && it.title == "筹备项目汇报" }
        }
        val tasks = app.repo.snapshot.value.tasks
        val parent = tasks.firstOrNull { it.deletedAt == null && it.parentId == null && it.title == "筹备项目汇报" }
        assertNotNull("Expected parent task to be saved", parent)
        val subs = TaskLogic.subtasks(tasks, parent!!.id)
        assertEquals(listOf("整理数据", "制作演示文稿", "彩排演讲"), subs.map { it.title })
        assertEquals(listOf(1, 2, 3), subs.map { it.sortOrder })

        // Single Undo must revert parent and all subtasks completely
        val undone =
            runBlocking {
                app.repo.ensureHistoryLoaded()
                val opId =
                    app.repo.history.value
                        .first()
                        .id
                app.repo.undo(opId)
            }
        assertTrue("Expected single ChangeSet undo to succeed", undone)
        val afterUndo = app.repo.snapshot.value.tasks
        assertTrue(
            "Expected parent task to be reverted by single Undo",
            afterUndo.none { it.id == parent.id && it.deletedAt == null },
        )
        assertTrue(
            "Expected all subtasks to be reverted by single Undo",
            TaskLogic.subtasks(afterUndo, parent.id).isEmpty(),
        )
    }

    @Test
    fun backOnNewTaskWithDraftSubtasksPromptsDiscardAndWritesNothing() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        var backedOut = false
        mountNewTodoEdit(app, onBack = { backedOut = true })

        rule.waitForIdle()
        val initialCount =
            app.repo.snapshot.value.tasks
                .count { it.deletedAt == null }

        // Leave title blank, add only a draft subtask
        rule.onNode(checklistButtonMatcher).performClick()
        rule.waitForIdle()
        rule.onNode(subtaskInputMatcher).performClick()
        rule.onNode(subtaskInputMatcher).performTextInput("草稿子任务")
        rule.onNode(subtaskInputMatcher).performImeAction()
        rule.waitForIdle()

        // Press Back -> must show discard confirmation dialog
        rule.onNodeWithContentDescription("返回").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("放弃未保存的修改？").assertIsDisplayed()

        // Confirm discard -> exits cleanly without writing any records
        rule.onNodeWithText("放弃修改").performClick()
        rule.waitForIdle()
        assertTrue("Expected onBack after confirming discard", backedOut)
        assertEquals(
            initialCount,
            app.repo.snapshot.value.tasks
                .count { it.deletedAt == null },
        )
    }
}
