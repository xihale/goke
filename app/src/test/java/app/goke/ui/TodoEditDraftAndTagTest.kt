package app.goke.ui

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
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
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.model.TaskList
import app.goke.core.todo.QuickAdd
import app.goke.core.todo.QuickToken
import app.goke.core.todo.QuickTokenKind
import app.goke.core.util.Ids
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.screens.QuickAddSheet
import app.goke.ui.screens.TodoEditScreen
import app.goke.ui.screens.appendTagIfAbsent
import app.goke.ui.screens.normalizeTag
import app.goke.ui.screens.resolveCommittedTitle
import app.goke.ui.screens.toggleTag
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class TodoEditDraftAndTagTest {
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

    @Test
    fun tagNormalizationAndCommittedTitleHelpersFollowQuickAddRules() {
        assertEquals("study", normalizeTag("  @@study  "))
        assertEquals("高数", normalizeTag("@高数，"))
        assertNull(normalizeTag("  @@@  "))
        assertEquals("study", normalizeTag("@study!#"))

        assertEquals(listOf("study"), appendTagIfAbsent(emptyList(), "@study"))
        assertEquals(listOf("study"), appendTagIfAbsent(listOf("study"), "STUDY"))
        assertEquals(listOf("study", "exam"), appendTagIfAbsent(listOf("study"), "@exam"))

        assertEquals(emptyList<String>(), toggleTag(listOf("study"), "Study"))
        assertEquals(listOf("study"), toggleTag(emptyList(), "@study"))

        val now = LocalDateTime.of(2026, 5, 10, 9, 0)
        val parsed = QuickAdd.parse("明天 14:00 交实验报告 提前15分钟提醒", now)
        assertEquals(
            "交实验报告",
            resolveCommittedTitle("明天 14:00 交实验报告 提前15分钟提醒", parsed.tokens, stripWhen = true, stripRemind = true),
        )

        val onlyToken = QuickAdd.parse("明天", now)
        assertEquals(
            "明天",
            resolveCommittedTitle("明天", onlyToken.tokens, stripWhen = true, stripRemind = false),
        )

        val dismissed = QuickAdd.parse("明天 交作业", now, ignoredTokens = setOf(QuickToken("明天", QuickTokenKind.DATE)))
        assertEquals(
            "明天 交作业",
            resolveCommittedTitle("明天 交作业", dismissed.tokens, stripWhen = false, stripRemind = false),
        )
    }

    @Test
    fun quickAddExpandTransfersFullDraftAndSavesPendingListAtomically() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        runBlocking { app.repo.load() }

        lateinit var capturedNav: Nav
        val now = LocalDateTime.of(2026, 5, 10, 9, 0)
        var dismissed = false

        rule.setContent {
            val nav = rememberNav()
            capturedNav = nav
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            val nowState = remember { mutableStateOf(now) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalTabVisible provides remember { mutableStateOf(true) },
                ) {
                    val topRoute = nav.topEntry?.route
                    if (topRoute is Route.TodoEdit) {
                        TodoEditScreen(
                            id = topRoute.id,
                            dateArg = topRoute.date,
                            startArg = topRoute.start,
                            endArg = topRoute.end,
                            textDraft = topRoute.text,
                            courseArg = topRoute.courseId,
                            courseWeekArg = topRoute.courseWeek,
                            extraDatesArg = topRoute.extraDates,
                            noteDraft = topRoute.note,
                            locationArg = topRoute.location,
                            listArg = topRoute.listId,
                            remindArg = topRoute.remindMinutes,
                            remindListArg = topRoute.remindList,
                            remindPersistentArg = topRoute.remindPersistent,
                            repeatFreqArg = topRoute.repeatFreq,
                            repeatIntervalArg = topRoute.repeatInterval,
                            repeatUntilArg = topRoute.repeatUntil,
                            repeatByDaysArg = topRoute.repeatByDays,
                            repeatByMonthsArg = topRoute.repeatByMonths,
                            ignoredTokensArg = topRoute.ignoredTokens,
                            priorityArg = topRoute.priority,
                            tagsArg = topRoute.tags,
                            pendingListNameArg = topRoute.pendingListName,
                            onBack = { nav.pop() },
                        )
                    } else {
                        QuickAddSheet(
                            snap = liveSnapshot(),
                            nowState = nowState,
                            listFilter = null,
                            defaultBucket = null,
                            focusSignal = 1,
                            visible = !dismissed,
                            onDismiss = { dismissed = true },
                        )
                    }
                }
            }
        }

        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).performTextInput("明天 14:00 交作业 !高 @study #NewList 提前15分钟提醒")
        rule.waitForIdle()

        // Expand into TodoEditScreen
        rule.onNodeWithContentDescription("详细编辑").performClick()
        rule.waitForIdle()

        val route = capturedNav.topEntry?.route as? Route.TodoEdit
        assertNotNull("Expected Route.TodoEdit pushed", route)
        assertEquals("交作业", route!!.text)
        assertEquals(3, route.priority)
        assertEquals(listOf("study"), route.tags)
        assertEquals("NewList", route.pendingListName)
        assertNull(route.listId)
        assertEquals("2026-05-11", route.date)
        assertEquals("2026-05-11T14:00", route.start)
        assertEquals("15", route.remindList)

        // NewList must NOT be created before save
        assertTrue(
            "Pending list must not be created before save",
            app.repo.snapshot.value.lists
                .none { it.name == "NewList" },
        )

        // Verify TodoEditScreen displays clean title, tag chip, and pending list badge
        rule.onNode(hasText("交作业") and hasSetTextAction()).assertIsDisplayed()
        rule.onNodeWithText("@study").assertIsDisplayed()
        rule.onNodeWithText("#NewList").assertIsDisplayed()
        saveShot("/tmp/todo_edit_expanded_draft.png")

        // Save -> creates NewList and task atomically in one ChangeSet
        rule.onNodeWithText("确定").performClick()
        rule.waitForIdle()

        rule.waitUntil(5_000) {
            app.repo.snapshot.value.tasks
                .any { it.deletedAt == null && it.title == "交作业" }
        }
        val snap = app.repo.snapshot.value
        val createdList = snap.lists.firstOrNull { it.deletedAt == null && it.name == "NewList" }
        assertNotNull("Expected NewList to be created on save", createdList)
        val createdTask = snap.tasks.firstOrNull { it.deletedAt == null && it.title == "交作业" }
        assertNotNull("Expected task to be created on save", createdTask)
        assertEquals(createdList!!.id, createdTask!!.listId)
        assertEquals(3, createdTask.priority)
        assertEquals(listOf("study"), createdTask.tags)
        assertTrue(createdTask.dueHasTime)
        assertEquals(14, createdTask.due?.hour)
        assertEquals(listOf(15), createdTask.effectiveRemindMinutes)

        // Single Undo reverts BOTH NewList and the task
        val undone =
            runBlocking {
                app.repo.undo()
            }
        assertTrue("Expected single ChangeSet undo to succeed", undone)
        val afterUndo = app.repo.snapshot.value
        assertTrue(afterUndo.lists.none { it.id == createdList.id && it.deletedAt == null })
        assertTrue(afterUndo.tasks.none { it.id == createdTask.id && it.deletedAt == null })
    }

    @Test
    fun discardingExpandedDraftCreatesNeitherTaskNorPendingList() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        runBlocking { app.repo.load() }
        var backedOut = false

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
                        id = null,
                        textDraft = "临时任务",
                        priorityArg = 3,
                        tagsArg = listOf("study"),
                        pendingListNameArg = "OrphanList",
                        onBack = { backedOut = true },
                    )
                }
            }
        }

        rule.waitForIdle()
        rule.onNodeWithContentDescription("返回").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("放弃未保存的修改？").assertIsDisplayed()
        rule.onNodeWithText("放弃修改").performClick()
        rule.waitForIdle()

        assertTrue(backedOut)
        assertTrue(
            app.repo.snapshot.value.tasks
                .none { it.deletedAt == null && it.title == "临时任务" },
        )
        assertTrue(
            app.repo.snapshot.value.lists
                .none { it.deletedAt == null && it.name == "OrphanList" },
        )
    }

    @Test
    fun selectingInboxClearsPendingListNameAndDoesNotCreateListOnSave() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        runBlocking { app.repo.load() }
        var backedOut = false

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
                        id = null,
                        textDraft = "改回收集箱",
                        pendingListNameArg = "UnusedList",
                        onBack = { backedOut = true },
                    )
                }
            }
        }

        rule.waitForIdle()
        rule.onNodeWithText("#UnusedList").assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("收集箱").performClick()
        rule.waitForIdle()

        rule.onNodeWithText("收集箱").assertIsDisplayed()
        rule.onNodeWithText("确定").performClick()
        rule.waitForIdle()
        assertTrue(backedOut)

        rule.waitUntil(5_000) {
            app.repo.snapshot.value.tasks
                .any { it.deletedAt == null && it.title == "改回收集箱" }
        }
        val task =
            app.repo.snapshot.value.tasks
                .first { it.deletedAt == null && it.title == "改回收集箱" }
        assertNull(task.listId)
        assertTrue(
            app.repo.snapshot.value.lists
                .none { it.deletedAt == null && it.name == "UnusedList" },
        )
    }

    @Test
    fun existingTaskShowsTagsAllowsEditingPromptsDiscardAndPersists() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        runBlocking {
            app.repo.load()
            val ms = System.currentTimeMillis()
            val existingTask =
                Task(
                    id = "existing-tag-task",
                    title = "复习高数",
                    tags = listOf("old"),
                    sortOrder = 1,
                    updatedAt = ms,
                )
            val workspaceTask =
                Task(
                    id = "workspace-tag-task",
                    title = "写周报",
                    tags = listOf("work"),
                    sortOrder = 2,
                    updatedAt = ms,
                )
            app.repo.commit(
                ChangeSet(
                    Ids.next(),
                    "seed",
                    Source.MANUAL,
                    ms,
                    listOf(Change.Add(existingTask), Change.Add(workspaceTask)),
                ),
            )
        }

        var backedOut = false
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
                        id = "existing-tag-task",
                        onBack = { backedOut = true },
                    )
                }
            }
        }

        rule.waitForIdle()
        rule.onNodeWithText("@old").assertIsDisplayed()

        // Open tag panel
        rule.onNodeWithContentDescription("标签").performClick()
        rule.waitForIdle()
        saveShot("/tmp/todo_edit_tag_panel.png")

        // Toggle workspace tag @work
        rule.onNodeWithText("@work").performClick()
        rule.waitForIdle()

        // Add new tag with leading @@ and verify case-insensitive dedup
        val tagInput = hasContentDescription("添加标签") and hasSetTextAction()
        rule.onNode(tagInput).performClick()
        rule.onNode(tagInput).performTextInput("@@Study")
        rule.onNode(tagInput).performImeAction()
        rule.waitForIdle()

        rule.onNode(tagInput).performTextInput("study")
        rule.onNode(tagInput).performImeAction()
        rule.waitForIdle()

        // Remove @old via active chip
        rule.onNodeWithContentDescription("移除标签 old").performClick()
        rule.waitForIdle()

        // Back must prompt discard because tags changed
        rule.onNodeWithContentDescription("返回").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("放弃未保存的修改？").assertIsDisplayed()
        rule.onNodeWithText("取消").performClick()
        rule.waitForIdle()

        // Save tag changes
        rule.onNodeWithText("确定").performClick()
        rule.waitForIdle()
        assertTrue(backedOut)

        rule.waitUntil(5_000) {
            app.repo.snapshot.value.tasks
                .firstOrNull { it.id == "existing-tag-task" }
                ?.tags == listOf("work", "Study")
        }
    }

    @Test
    fun typingDateAndRemindTokensInTodoEditStripsTokensOnSaveUnlessBodyEmpty() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        runBlocking { app.repo.load() }
        var backedOut = false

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
                        id = null,
                        onBack = { backedOut = true },
                    )
                }
            }
        }

        rule.waitForIdle()
        rule.onNodeWithContentDescription("准备做什么？").performTextInput("明天 提前15分钟提醒 交实验报告")
        rule.waitForIdle()
        rule.onNodeWithText("确定").performClick()
        rule.waitForIdle()
        assertTrue(backedOut)

        rule.waitUntil(5_000) {
            app.repo.snapshot.value.tasks
                .any { it.deletedAt == null && it.title == "交实验报告" }
        }
        val saved =
            app.repo.snapshot.value.tasks
                .first { it.deletedAt == null && it.title == "交实验报告" }
        assertNotNull(saved.due)
        assertEquals(listOf(15), saved.effectiveRemindMinutes)
    }

    @Test
    fun newTodoWithOnlyNotePromptsDiscardOnBack() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        runBlocking { app.repo.load() }
        var backedOut = false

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
                        id = null,
                        onBack = { backedOut = true },
                    )
                }
            }
        }

        rule.waitForIdle()
        rule.onNodeWithContentDescription("备注").performTextInput("记得带实验报告")
        rule.waitForIdle()
        rule.onNodeWithContentDescription("返回").performClick()
        rule.waitForIdle()

        assertFalse(backedOut)
        rule.onNodeWithText("放弃未保存的修改？").assertIsDisplayed()
        rule.onNodeWithText("放弃修改").performClick()
        rule.waitForIdle()

        assertTrue(backedOut)
    }

    @Test
    fun newTodoWithOnlyLocationPromptsDiscardOnBack() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        runBlocking { app.repo.load() }
        var backedOut = false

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
                        id = null,
                        onBack = { backedOut = true },
                    )
                }
            }
        }

        rule.waitForIdle()
        rule.onNodeWithContentDescription("地点").performTextInput("图书馆三楼")
        rule.waitForIdle()
        rule.onNodeWithContentDescription("返回").performClick()
        rule.waitForIdle()

        assertFalse(backedOut)
        rule.onNodeWithText("放弃未保存的修改？").assertIsDisplayed()
        rule.onNodeWithText("放弃修改").performClick()
        rule.waitForIdle()

        assertTrue(backedOut)
    }

    @Test
    fun newTodoWithWhitespaceOnlyNoteAndLocationExitsImmediatelyOnBack() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        runBlocking { app.repo.load() }
        var backedOut = false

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
                        id = null,
                        onBack = { backedOut = true },
                    )
                }
            }
        }

        rule.waitForIdle()
        rule.onNodeWithContentDescription("地点").performTextInput("   ")
        rule.onNodeWithContentDescription("备注").performTextInput(" \n\t ")
        rule.waitForIdle()
        rule.onNodeWithContentDescription("返回").performClick()
        rule.waitForIdle()

        assertTrue(backedOut)
        rule.onNodeWithText("放弃未保存的修改？").assertDoesNotExist()
    }

    @Test
    fun newTodoWithPrefilledNoteOrLocationPromptsDiscardOnBack() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        runBlocking { app.repo.load() }
        var backedOut = false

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
                        id = null,
                        noteDraft = "草稿备注",
                        locationArg = "教三 201",
                        onBack = { backedOut = true },
                    )
                }
            }
        }

        rule.waitForIdle()
        rule.onNodeWithContentDescription("返回").performClick()
        rule.waitForIdle()

        assertFalse(backedOut)
        rule.onNodeWithText("放弃未保存的修改？").assertIsDisplayed()
        rule.onNodeWithText("放弃修改").performClick()
        rule.waitForIdle()

        assertTrue(backedOut)
    }
}
