package app.goke.ui

import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.SmokeTestApp
import app.goke.core.change.Edits
import app.goke.core.model.Freq
import app.goke.core.model.Recurrence
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.core.model.TaskList
import app.goke.core.model.TaskTemplate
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class TaskTemplateFlowTest {
    @get:Rule val rule = createComposeRule()

    private val testSettings =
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

    private fun waitForRepo(predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (!predicate() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        assertTrue("Timed out waiting for repository state", predicate())
    }

    @Test
    fun todoEditOverflowSavesTemplateWithSubtasksAndDuplicatesTaskAtomically() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val list = TaskList(id = "list-lab", name = "物理实验")
        val parent =
            Task(
                id = "task-lab-1",
                title = "光学实验报告",
                note = "附原始数据表",
                listId = list.id,
                tags = listOf("实验"),
                priority = 2,
                estimateMinutes = 90,
                done = true,
                doneAt = 1_000L,
                due = LocalDateTime.of(2026, 11, 2, 18, 0),
                dueHasTime = true,
                important = true,
            )
        val sub1 = Task(id = "sub-1", title = "预习原理", parentId = parent.id, sortOrder = 1, done = true, doneAt = 900L)
        val sub2 = Task(id = "sub-2", title = "分析误差", parentId = parent.id, sortOrder = 2, done = false)
        runBlocking {
            app.repo.load()
            app.repo.replaceAll(Snapshot(lists = listOf(list), tasks = listOf(parent, sub1, sub2)))
        }

        var navigatedBack = false
        rule.setContent {
            val nav = rememberNav()
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = testSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                ) {
                    TodoEditScreen(
                        id = parent.id,
                        onBack = { navigatedBack = true },
                    )
                }
            }
        }

        rule.waitForIdle()
        // Open overflow menu -> Save as template
        rule.onNodeWithContentDescription("更多选项").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("保存为模板").assertIsDisplayed().performClick()
        rule.waitForIdle()

        saveShot("/tmp/todo_edit_save_template.png")

        rule.onNodeWithText("保存").performClick()
        waitForRepo {
            app.repo.snapshot.value
                .live()
                .taskTemplates.size == 1
        }

        val savedTpl =
            app.repo.snapshot.value
                .live()
                .taskTemplates
                .single()
        assertEquals("光学实验报告", savedTpl.name)
        assertEquals("光学实验报告", savedTpl.title)
        assertEquals("附原始数据表", savedTpl.note)
        assertEquals(list.id, savedTpl.listId)
        assertEquals(listOf("实验"), savedTpl.tags)
        assertEquals(2, savedTpl.priority)
        assertEquals(90, savedTpl.estimateMinutes)
        assertTrue(savedTpl.important)
        assertEquals(listOf("预习原理", "分析误差"), savedTpl.subtaskTitles)

        // Open overflow menu -> Duplicate task
        rule.waitForIdle()
        rule.onNodeWithContentDescription("更多选项").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("复制任务").assertIsDisplayed().performClick()
        waitForRepo {
            app.repo.snapshot.value
                .live()
                .tasks
                .count { it.parentId == null } == 2
        }

        assertTrue(navigatedBack)
        val live =
            app.repo.snapshot.value
                .live()
        val copyParent = live.tasks.first { it.parentId == null && it.id != parent.id }
        assertFalse(copyParent.done)
        assertNull(copyParent.doneAt)
        val copySubs = TaskLogic.subtasks(live.tasks, copyParent.id)
        assertEquals(listOf("预习原理", "分析误差"), copySubs.map { it.title })
        assertTrue(copySubs.all { !it.done })
    }

    @Test
    fun quickAddTemplatePickerInstantiatesAtomicallyAndSupportsSingleStepUndo() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val tpl =
            TaskTemplate(
                id = "tpl-physics",
                name = "物理实验周报",
                title = "物理实验周报",
                tags = listOf("物理"),
                priority = 2,
                subtaskTitles = listOf("整理数据", "绘制图表", "提交PDF"),
                updatedAt = 2_000L,
            )
        runBlocking {
            app.repo.load()
            app.repo.replaceAll(Snapshot(taskTemplates = listOf(tpl)))
        }

        val visible = mutableStateOf(true)
        rule.setContent {
            val nav = rememberNav()
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            val snap by app.repo.snapshot.collectAsStateWithLifecycle()
            val nowState = remember { mutableStateOf(LocalDateTime.of(2026, 11, 2, 10, 0)) }
            GokeTheme(settings = testSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalTabVisible provides remember { mutableStateOf(true) },
                ) {
                    QuickAddSheet(
                        snap = snap.live(),
                        nowState = nowState,
                        listFilter = null,
                        defaultBucket = null,
                        focusSignal = 0,
                        visible = visible.value,
                        onDismiss = { visible.value = false },
                    )
                }
            }
        }

        rule.waitForIdle()
        rule.onNodeWithContentDescription("从模板添加").assertIsDisplayed().performClick()
        rule.waitForIdle()

        rule.onNodeWithText("物理实验周报").assertIsDisplayed()
        saveShot("/tmp/quick_add_template_picker.png")

        rule.onNodeWithText("物理实验周报").performClick()
        waitForRepo {
            app.repo.snapshot.value
                .live()
                .tasks.size == 4
        }

        val live =
            app.repo.snapshot.value
                .live()
        val createdParent = live.tasks.first { it.parentId == null }
        assertEquals("物理实验周报", createdParent.title)
        assertEquals(listOf("整理数据", "绘制图表", "提交PDF"), TaskLogic.subtasks(live.tasks, createdParent.id).map { it.title })

        val undone = runBlocking { app.repo.undo() }
        assertTrue(undone)
        assertTrue(
            app.repo.snapshot.value
                .live()
                .tasks
                .isEmpty(),
        )
    }

    @Test
    fun todoScreenTemplateLibraryInstantiatesRenamesDeletesToTrashAndRestores() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val savedTpl =
            TaskTemplate(
                id = "tpl-my-1",
                name = "高数作业清单",
                title = "高数作业",
                subtaskTitles = listOf("看讲义", "做习题"),
                updatedAt = 5_000L,
            )
        runBlocking {
            app.repo.load()
            app.repo.replaceAll(Snapshot(taskTemplates = listOf(savedTpl)))
        }

        lateinit var capturedNav: Nav
        lateinit var capturedActions: Actions
        rule.setContent {
            val nav = rememberNav()
            capturedNav = nav
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            capturedActions = actions
            GokeTheme(settings = testSettings) {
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
        rule.onNodeWithContentDescription("更多选项").assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("任务模板").assertIsDisplayed().performClick()
        rule.waitForIdle()

        rule.onNodeWithText("高数作业清单").assertIsDisplayed()
        rule.onNodeWithText("实验报告").assertIsDisplayed()
        saveShot("/tmp/todo_template_library.png")

        // Rename saved template -> syncs both name and title
        rule.onAllNodesWithContentDescription("重命名")[0].performClick()
        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).performTextReplacement("高数周作业")
        rule.onNodeWithText("保存").performClick()
        waitForRepo {
            app.repo.snapshot.value
                .live()
                .taskTemplates
                .firstOrNull()
                ?.let { it.name == "高数周作业" && it.title == "高数周作业" } == true
        }

        // Instantiating renamed template creates task with updated title
        rule.waitForIdle()
        rule.onNodeWithText("高数周作业").performClick()
        waitForRepo {
            app.repo.snapshot.value
                .live()
                .tasks
                .any { it.parentId == null && it.title == "高数周作业" }
        }

        // Reopen template library to test delete confirmation
        rule.waitForIdle()
        rule.onNodeWithContentDescription("更多选项").assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("任务模板").assertIsDisplayed().performClick()
        rule.waitForIdle()

        // Tap delete -> opens ConfirmDialog; canceling keeps template intact
        rule.onAllNodesWithContentDescription("删除")[0].performClick()
        rule.waitForIdle()
        rule.onNodeWithText("删除模板？").assertIsDisplayed()
        saveShot("/tmp/todo_template_delete_confirm.png")
        rule.onNodeWithText("取消").performClick()
        rule.waitForIdle()
        assertEquals(
            1,
            app.repo.snapshot.value
                .live()
                .taskTemplates.size,
        )

        // Tap delete again -> confirm soft-deletes template and closes sheet so UndoButton can show
        rule.onAllNodesWithContentDescription("删除")[0].performClick()
        rule.waitForIdle()
        rule.onNodeWithText("删除模板？").assertIsDisplayed()
        rule.onNodeWithText("删除").performClick()
        waitForRepo {
            app.repo.snapshot.value
                .live()
                .taskTemplates
                .isEmpty()
        }
        rule.waitForIdle()
        assertFalse("Template library sheet should close so UndoButton is visible", capturedNav.sheetOpen)
        assertNotNull("Undo prompt should be active for 3-second UndoButton", capturedActions.undo)

        val trashed =
            app.repo.snapshot.value
                .find(savedTpl.id) as? TaskTemplate
        assertNotNull(trashed)
        assertNotNull(trashed!!.deletedAt)

        // Restore cleanly via Repository.restoreFromTrash
        runBlocking { app.repo.restoreFromTrash(listOf(trashed)) }
        val restored =
            app.repo.snapshot.value
                .live()
                .taskTemplates
                .single()
        assertEquals("高数周作业", restored.name)
        assertEquals("高数周作业", restored.title)
        assertNull(restored.deletedAt)

        // Reopen library sheet and instantiate starter template directly
        rule.waitForIdle()
        rule.onNodeWithContentDescription("更多选项").assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("任务模板").assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("实验报告").performClick()
        waitForRepo {
            app.repo.snapshot.value
                .live()
                .tasks
                .any { it.parentId == null && it.title == "实验报告" }
        }
        val created =
            app.repo.snapshot.value
                .live()
                .tasks
                .first { it.parentId == null && it.title == "实验报告" }
        assertEquals(
            4,
            TaskLogic
                .subtasks(
                    app.repo.snapshot.value
                        .live()
                        .tasks,
                    created.id,
                ).size,
        )

        // Reload from SQLite WAL confirms persistence across restarts
        runBlocking { app.repo.load() }
        assertEquals(
            1,
            app.repo.snapshot.value
                .live()
                .taskTemplates.size,
        )
        assertEquals(
            "高数周作业",
            app.repo.snapshot.value
                .live()
                .taskTemplates
                .single()
                .name,
        )
    }

    @Test
    fun quickAddTemplatePickerMergesActiveDraftFieldsAndSupportsSingleStepUndo() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val tpl =
            TaskTemplate(
                id = "tpl-physics-merge",
                name = "物理实验周报",
                title = "物理实验周报",
                note = "附原始数据",
                tags = listOf("物理"),
                priority = 1,
                estimateMinutes = 60,
                subtaskTitles = listOf("整理数据", "绘制图表", "提交PDF"),
                updatedAt = 2_000L,
            )
        runBlocking {
            app.repo.load()
            app.repo.replaceAll(Snapshot(taskTemplates = listOf(tpl)))
        }

        val visible = mutableStateOf(true)
        rule.setContent {
            val nav = rememberNav()
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            val snap by app.repo.snapshot.collectAsStateWithLifecycle()
            val nowState = remember { mutableStateOf(LocalDateTime.of(2026, 11, 2, 10, 0)) }
            GokeTheme(settings = testSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalTabVisible provides remember { mutableStateOf(true) },
                ) {
                    QuickAddSheet(
                        snap = snap.live(),
                        nowState = nowState,
                        listFilter = null,
                        defaultBucket = null,
                        focusSignal = 0,
                        visible = visible.value,
                        onDismiss = { visible.value = false },
                    )
                }
            }
        }

        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).performTextInput("光学实验3 明天 14:00 @光学 !高 提前15分钟提醒")
        rule.waitForIdle()
        rule.onNodeWithContentDescription("从模板添加").assertIsDisplayed().performClick()
        rule.waitForIdle()

        rule.onNodeWithText("物理实验周报").assertIsDisplayed().performClick()
        waitForRepo {
            app.repo.snapshot.value
                .live()
                .tasks.size == 4
        }

        val live =
            app.repo.snapshot.value
                .live()
        val createdParent = live.tasks.first { it.parentId == null }
        assertEquals("光学实验3", createdParent.title)
        assertEquals("附原始数据", createdParent.note)
        assertEquals(LocalDateTime.of(2026, 11, 3, 14, 0), createdParent.due)
        assertTrue(createdParent.dueHasTime)
        assertEquals(3, createdParent.priority)
        assertEquals(listOf("物理", "光学"), createdParent.tags)
        assertEquals(listOf(15), createdParent.effectiveRemindMinutes)
        assertEquals(60, createdParent.estimateMinutes)
        assertEquals(listOf("整理数据", "绘制图表", "提交PDF"), TaskLogic.subtasks(live.tasks, createdParent.id).map { it.title })

        val undone = runBlocking { app.repo.undo() }
        assertTrue(undone)
        assertTrue(
            app.repo.snapshot.value
                .live()
                .tasks
                .isEmpty(),
        )
    }

    @Test
    fun todoEditDuplicatePreservesUnsavedScheduleRecurrenceAndExtraFields() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val parent =
            Task(
                id = "task-dup-live",
                title = "电动力学习题",
                due = LocalDateTime.of(2026, 11, 2, 18, 0),
                dueHasTime = true,
                repeat = Recurrence(freq = Freq.WEEKLY, interval = 1),
                extra = mapOf("location" to "旧教室", Task.EXTRA_COURSE_WEEK to "5"),
            )
        runBlocking {
            app.repo.load()
            app.repo.replaceAll(Snapshot(tasks = listOf(parent)))
        }

        var navigatedBack = false
        rule.setContent {
            val nav = rememberNav()
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = testSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                ) {
                    TodoEditScreen(
                        id = parent.id,
                        onBack = { navigatedBack = true },
                    )
                }
            }
        }

        rule.waitForIdle()
        // Modify location without saving first
        rule.onNode(hasSetTextAction() and hasText("旧教室")).performTextReplacement("理教 305")
        rule.waitForIdle()

        // Duplicate directly from overflow menu without prior save
        rule.onNodeWithContentDescription("更多选项").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("复制任务").assertIsDisplayed().performClick()
        waitForRepo {
            app.repo.snapshot.value
                .live()
                .tasks
                .count { it.parentId == null } == 2
        }

        assertTrue(navigatedBack)
        val live =
            app.repo.snapshot.value
                .live()
        val copyParent = live.tasks.first { it.parentId == null && it.id != parent.id }
        assertEquals(LocalDateTime.of(2026, 11, 2, 18, 0), copyParent.due)
        assertTrue(copyParent.dueHasTime)
        assertEquals(Recurrence(freq = Freq.WEEKLY, interval = 1), copyParent.repeat)
        assertEquals("理教 305", copyParent.extra["location"])
        // Original task was not saved, so its location remains unchanged
        val original = live.tasks.first { it.id == parent.id }
        assertEquals("旧教室", original.extra["location"])
    }
}
