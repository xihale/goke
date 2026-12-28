package app.goke.ui.screens

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Course
import app.goke.core.model.EventKind
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.util.Ids
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.rememberNav
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class MintEditorScreenTest {
    @get:Rule val rule = createComposeRule()

    private val lightSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
        )

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val tmpFile = File("/tmp/$name.png")
        tmpFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun todoEditExistingUsesTopBarConfirmDirtyBackGuardAndDeleteConfirmDialog() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val taskId = Ids.next()
        runBlocking {
            app.repo.load()
            val ts = System.currentTimeMillis()
            val task =
                Task(
                    id = taskId,
                    title = "高数作业",
                    source = Source.MANUAL,
                    updatedAt = ts,
                )
            app.repo.commit(
                ChangeSet("seed-todo-edit-$ts", "seed", Source.MANUAL, ts, listOf(Change.Add(task))),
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
                    TodoEditScreen(id = taskId, onBack = { backedOut = true })
                }
            }
        }

        rule.waitForIdle()
        // Top-bar confirm button is present and disabled when clean
        rule.onNodeWithText("确定").assertIsDisplayed().assertIsNotEnabled()
        saveShot("todo_edit_unified_topbar")

        // Edit title -> confirm becomes enabled
        rule.onNodeWithContentDescription("准备做什么？").performTextInput(" 第二章")
        rule.waitForIdle()
        rule.onNodeWithText("确定").assertIsEnabled()

        // Pressing Back when dirty opens discard confirmation dialog instead of auto-saving
        rule.onNodeWithContentDescription("返回").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("放弃未保存的修改？").assertIsDisplayed()
        assertFalse("Should not exit before confirming discard", backedOut)
        // Cancel discard to stay on editor
        rule.onNodeWithText("取消").performClick()
        rule.waitForIdle()

        // Delete opens confirmation dialog before committing removal
        rule.onNodeWithContentDescription("更多选项").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("删除").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("删除待办「高数作业」？").assertIsDisplayed()
        saveShot("todo_edit_delete_confirm")

        // Task is still alive before confirming delete
        assertTrue(
            app.repo.snapshot.value.tasks
                .any { it.id == taskId && it.deletedAt == null },
        )

        // Confirm delete
        rule.onNodeWithText("删除").performClick()
        rule.waitForIdle()
        assertTrue("Expected onBack after confirming delete", backedOut)
        rule.waitUntil(5_000) {
            app.repo.snapshot.value.tasks
                .none { it.id == taskId && it.deletedAt == null }
        }
    }

    @Test
    fun createSemesterUsesTopBarConfirmAndGuardsDirtyBack() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        runBlocking {
            app.repo.load()
            val snap = app.repo.snapshot.value
            val ts = System.currentTimeMillis()
            val removals = snap.semesters.filter { it.deletedAt == null }.map { Change.Remove(it) }
            if (removals.isNotEmpty()) {
                app.repo.commit(ChangeSet("clear-sems-$ts", "clear", Source.MANUAL, ts, removals))
            }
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
                    EditTimetableScreen(onBack = { backedOut = true })
                }
            }
        }

        rule.waitForIdle()
        rule.onNodeWithText("创建学期").assertIsDisplayed().assertIsEnabled()
        saveShot("create_semester_unified")

        // Modify semester name -> makes form dirty
        rule.onNodeWithText(app.getString(R.string.semester_create_default_name)).performTextInput(" 补充")
        rule.waitForIdle()

        // Back prompts discard confirmation
        rule.onNodeWithContentDescription("返回").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("放弃未保存的修改？").assertIsDisplayed()
        assertFalse(backedOut)

        // Confirm discard
        rule.onNodeWithText("放弃修改").performClick()
        rule.waitForIdle()
        assertTrue(backedOut)
    }

    @Test
    fun courseSlotGridPickerGuardsDirtyBackAndConfirmsWithTextButton() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        runBlocking {
            app.repo.load()
            app.repo.ensureDefaultSemester()
        }
        val sem = app.repo.snapshot.value.currentSemester!!
        val initial =
            listOf(
                SlotDraft(
                    id = "s1",
                    base = null,
                    dayOfWeek = 1,
                    startPeriod = 1,
                    endPeriod = 2,
                    weeks = setOf(1, 2),
                    room = "",
                ),
            )
        var dismissed = false
        var confirmedCount = -1

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CourseSlotGridPicker(
                    courseName = "数据结构",
                    kind = EventKind.NORMAL,
                    colorIndex = 0,
                    sem = sem,
                    currentWeek = 1,
                    initialFocusWeek = 1,
                    existingOtherCourses = emptyList(),
                    initialSlots = initial,
                    defaultRoom = "",
                    defaultTeacher = "",
                    defaultRemindMinutes = null,
                    defaultRemindList = emptyList(),
                    onConfirm = { confirmedCount = it.size },
                    onDismiss = { dismissed = true },
                )
            }
        }

        rule.waitForIdle()
        rule.onNodeWithText(app.getString(R.string.slot_picker_confirm_count, 1)).assertIsDisplayed().assertIsEnabled()
        saveShot("slot_grid_picker_unified")

        // Clean back dismisses immediately without discard prompt
        rule.onNodeWithContentDescription("返回").performClick()
        rule.waitForIdle()
        assertTrue("Clean back should dismiss immediately", dismissed)
        assertEquals(-1, confirmedCount)
    }

    @Test
    fun courseSlotGridPicker_rendersCustomColorAndReferenceCourses() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        runBlocking {
            app.repo.load()
            app.repo.ensureDefaultSemester()
        }
        val sem = app.repo.snapshot.value.currentSemester!!
        val otherCourse =
            Course(
                id = "c_other",
                semesterId = sem.id,
                name = "线性代数",
                dayOfWeek = 2,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(1, 2),
                colorIndex = 1,
                customColor = 0xFF9354C9.toInt(),
            )
        val initial =
            listOf(
                SlotDraft(
                    id = "s1",
                    base = null,
                    dayOfWeek = 1,
                    startPeriod = 1,
                    endPeriod = 2,
                    weeks = setOf(1, 2),
                    room = "",
                ),
            )

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CourseSlotGridPicker(
                    courseName = "数据结构",
                    kind = EventKind.NORMAL,
                    colorIndex = 0,
                    customColor = 0xFFE55353.toInt(),
                    sem = sem,
                    currentWeek = 1,
                    initialFocusWeek = 1,
                    existingOtherCourses = listOf(otherCourse),
                    initialSlots = initial,
                    defaultRoom = "",
                    defaultTeacher = "",
                    defaultRemindMinutes = null,
                    defaultRemindList = emptyList(),
                    onConfirm = {},
                    onDismiss = {},
                )
            }
        }

        rule.waitForIdle()
        rule.onNodeWithText("数据结构").assertIsDisplayed()
        rule.onNodeWithText("线性代数").assertIsDisplayed()
        saveShot("slot_grid_picker_custom_color")
    }
}
